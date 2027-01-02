package vad.dashing.tbox.ui.launcher

import android.content.Context
import android.util.Log
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import vad.dashing.tbox.CanDataRepository
import vad.dashing.tbox.DclLogRecorder
import vad.dashing.tbox.mbcan.Android10VhalRepository
import vad.dashing.tbox.mbcan.MbCanBinaryState
import vad.dashing.tbox.mbcan.MbCanCommand
import vad.dashing.tbox.mbcan.MbCanKnownVehiclePropertyId
import vad.dashing.tbox.mbcan.MbCanRepository
import vad.dashing.tbox.mbcan.MbCanSignal
import vad.dashing.tbox.mbcan.UniversalCanRepository

internal enum class Pm25FilterTarget {
    NONE,
    ON,
    OFF,
}

/**
 * Selects the PM2.5 filter target for the cabin air quality thresholds.
 * The thresholds are exclusive: ON above [onThreshold] and OFF below [offThreshold];
 * the band between them (including both threshold values) leaves the filter unchanged.
 */
internal fun resolvePm25FilterTarget(
    insidePm25: Int?,
    offThreshold: Int,
    onThreshold: Int,
): Pm25FilterTarget {
    if (insidePm25 == null || insidePm25 <= 0) return Pm25FilterTarget.NONE
    if (offThreshold >= onThreshold) return Pm25FilterTarget.NONE
    return when {
        insidePm25 > onThreshold -> Pm25FilterTarget.ON
        insidePm25 < offThreshold -> Pm25FilterTarget.OFF
        else -> Pm25FilterTarget.NONE
    }
}

/**
 * Edge-triggered wrapper around [resolvePm25FilterTarget].
 *
 * The first valid observation after creation or [reset] applies the current air quality band once.
 * After that, a target is returned only when entering the ON band or the OFF band.
 * Invalid readings (`null` or `<= 0`) keep the last known band.
 */
internal class Pm25FilterStateMachine {
    private var lastTarget: Pm25FilterTarget? = null

    fun reset() {
        lastTarget = null
    }

    fun evaluate(
        insidePm25: Int?,
        offThreshold: Int,
        onThreshold: Int,
    ): Pm25FilterTarget {
        if (insidePm25 == null || insidePm25 <= 0) {
            return Pm25FilterTarget.NONE
        }
        if (offThreshold >= onThreshold) {
            lastTarget = Pm25FilterTarget.NONE
            return Pm25FilterTarget.NONE
        }
        val target = resolvePm25FilterTarget(insidePm25, offThreshold, onThreshold)
        val previous = lastTarget
        lastTarget = target
        if (target == Pm25FilterTarget.NONE || target == previous) {
            return Pm25FilterTarget.NONE
        }
        return target
    }
}

internal fun pm25FilterCommandValueFor(target: Pm25FilterTarget): Int? =
    when (target) {
        Pm25FilterTarget.ON -> 2
        Pm25FilterTarget.OFF -> 1
        Pm25FilterTarget.NONE -> null
    }

/**
 * Cabin PM2.5 filter automation. Started from [vad.dashing.tbox.LauncherApplication].
 * Event-driven: registers [MbCanSignal.HvacPm25] and observes [CanDataRepository.insideAirQuality]
 * only while enabled. Controls [MbCanKnownVehiclePropertyId.HVAC_AQS] (same property as the PM2.5
 * purification dock/shade buttons).
 */
internal object LauncherPm25FilterAutomation {
    private const val TAG = "Pm25FilterAutomation"
    private const val SOURCE_INTEREST_ID = "automation_pm25_filter"
    private val REQUIRED_SIGNALS = setOf(MbCanSignal.HvacPm25)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val started = AtomicBoolean(false)
    private val lock = Any()
    private val stateMachine = Pm25FilterStateMachine()
    private var observerJob: Job? = null

    @Volatile
    private var enabled: Boolean = false

    @Volatile
    private var offThreshold: Int = AUTOMATION_PM25_FILTER_OFF_DEFAULT

    @Volatile
    private var onThreshold: Int = AUTOMATION_PM25_FILTER_ON_DEFAULT

    fun start(context: Context) {
        if (!started.compareAndSet(false, true)) return
        val appCtx = context.applicationContext
        applyCurrentSettings(appCtx)

        scope.launch {
            LauncherAppConfigStore.automationsRevisionFlow.collect {
                applyCurrentSettings(appCtx)
            }
        }
    }

    private fun applyCurrentSettings(context: Context) {
        val nextEnabled = LauncherAppConfigStore.automationPm25FilterEnabled(context)
        val nextThresholds = LauncherAppConfigStore.automationPm25FilterThresholds(context)
        val shouldStart: Boolean
        val shouldStop: Boolean
        val thresholdsChanged: Boolean
        synchronized(lock) {
            val wasEnabled = enabled
            val prevThresholds = offThreshold to onThreshold
            enabled = nextEnabled
            offThreshold = nextThresholds.first
            onThreshold = nextThresholds.second
            shouldStart = !wasEnabled && nextEnabled
            shouldStop = wasEnabled && !nextEnabled
            thresholdsChanged = wasEnabled && nextThresholds != prevThresholds
            if (shouldStop) {
                observerJob?.cancel()
                observerJob = null
                stateMachine.reset()
            }
        }

        if (shouldStart) {
            registerSourceInterest(REQUIRED_SIGNALS)
            startObserver()
        } else if (shouldStop) {
            registerSourceInterest(emptySet())
        } else if (thresholdsChanged) {
            scope.launch {
                runCatching { evaluateInsidePm25(CanDataRepository.insideAirQuality.value?.toInt()) }
                    .onFailure { err -> Log.w(TAG, "evaluate failed: ${err.message}", err) }
            }
        }
    }

    private fun registerSourceInterest(signals: Set<MbCanSignal>) {
        scope.launch {
            runCatching {
                UniversalCanRepository.setSourceSignals(SOURCE_INTEREST_ID, signals)
            }.onFailure { err ->
                Log.w(TAG, "setSourceSignals failed: ${err.message}", err)
            }
        }
    }

    private fun startObserver() {
        synchronized(lock) {
            if (!enabled) return
            observerJob?.cancel()
            observerJob = scope.launch {
                CanDataRepository.insideAirQuality
                    .collect { insidePm25 ->
                        runCatching { evaluateInsidePm25(insidePm25?.toInt()) }
                            .onFailure { err -> Log.w(TAG, "evaluate failed: ${err.message}", err) }
                    }
            }
        }
    }

    private suspend fun evaluateInsidePm25(insidePm25: Int?) {
        val target: Pm25FilterTarget
        val off: Int
        val on: Int
        synchronized(lock) {
            if (!enabled) return
            off = offThreshold
            on = onThreshold
            target = stateMachine.evaluate(insidePm25, off, on)
        }
        val targetValue = pm25FilterCommandValueFor(target) ?: return
        val targetState = if (target == Pm25FilterTarget.ON) {
            MbCanBinaryState.On
        } else {
            MbCanBinaryState.Off
        }
        if (UniversalCanRepository.hvacPm25State.value == targetState) return

        val result = UniversalCanRepository.execute(
            MbCanCommand.SetProperty(MbCanKnownVehiclePropertyId.HVAC_AQS, targetValue),
        )
        if (result.success) {
            MbCanRepository.updateHvacPm25StateFromCan(targetState)
            Android10VhalRepository.updateHvacPm25StateFromCan(targetState)
        }
        Log.i(
            TAG,
            "pm25 filter -> $target insidePm25=$insidePm25 off=$off on=$on success=${result.success}",
        )
        DclLogRecorder.log(
            "AUTOMATION",
            "pm25Filter $target insidePm25=$insidePm25 off=$off on=$on success=${result.success}",
        )
    }
}
