package vad.dashing.tbox.ui.launcher

import android.content.Context
import android.os.SystemClock
import android.util.Log
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import vad.dashing.tbox.CanDataRepository
import vad.dashing.tbox.DclLogRecorder
import vad.dashing.tbox.HeadUnitCanMode
import vad.dashing.tbox.mbcan.MbCanAvailability
import vad.dashing.tbox.mbcan.MbCanCommand
import vad.dashing.tbox.mbcan.MbCanKnownVehiclePropertyId
import vad.dashing.tbox.mbcan.MbCanRepository
import vad.dashing.tbox.mbcan.MbCanSignal
import vad.dashing.tbox.mbcan.UniversalCanRepository
import vad.dashing.tbox.resolveDriveModeDisplayLabel

internal enum class GasPedalSportAction {
    NONE,
    TURN_ON_SPORT,
    TURN_ON_NOR,
}

internal fun gasPedalCommandValuesFor(action: GasPedalSportAction): DriveModeCommandValues? =
    when (action) {
        GasPedalSportAction.TURN_ON_SPORT -> DriveModeCommandValues(standard = 1, wet6Dct = 0)
        GasPedalSportAction.TURN_ON_NOR -> DriveModeCommandValues(standard = 0, wet6Dct = 2)
        GasPedalSportAction.NONE -> null
    }

/**
 * Pure state machine for the "SPORT by accelerator pedal" automation.
 *
 * - SPORT is entered only from an allowed mode and only for a high pedal value.
 * - Once the automation has entered SPORT itself, a low pedal starts the NOR delay.
 *   SPORT found without automation ownership is a manual choice and is never
 *   switched back to NOR automatically.
 * - NOR is requested by a one-shot pedal release edge: the pedal must cross from
 *   at/above the lower threshold to below it. Holding the pedal below the threshold
 *   or selecting ECO again while the pedal is still low does not re-arm the edge.
 * - The "only ECO/NOR" guard applies to entering SPORT; an automatic SPORT is still
 *   allowed to return to NOR after the delay.
 * - A short grace period after a manual mode selection covers the CAN state update lag,
 *   so a manual SPORT selection is not immediately overwritten.
 */
internal class GasPedalSportStateMachine {
    private var autoSportOwned = false
    private var autoSportObserved = false
    private var sportCommandAtMs = 0L
    private var norDeadlineAtMs: Long? = null
    private var manualGraceUntilMs = 0L
    private var pedalAtOrAboveNorThreshold = false
    private var norReleasePending = false

    val nextNorDeadlineElapsedMs: Long?
        get() = norDeadlineAtMs

    fun noteManualDriveModeSelection(nowElapsedMs: Long) {
        autoSportOwned = false
        autoSportObserved = false
        norDeadlineAtMs = null
        norReleasePending = false
        manualGraceUntilMs = nowElapsedMs + MANUAL_SELECTION_GRACE_MS
    }

    fun evaluate(
        modeLabel: String,
        pedalPercent: Float?,
        nowElapsedMs: Long,
        enabled: Boolean,
        sportThresholdPercent: Int,
        norThresholdPercent: Int,
        norDelaySeconds: Int,
        onlyEcoNor: Boolean,
    ): GasPedalSportAction {
        if (!enabled) {
            autoSportOwned = false
            autoSportObserved = false
            sportCommandAtMs = 0L
            norDeadlineAtMs = null
            pedalAtOrAboveNorThreshold = false
            norReleasePending = false
            return GasPedalSportAction.NONE
        }
        if (pedalPercent == null || !pedalPercent.isFinite()) {
            norDeadlineAtMs = null
            return GasPedalSportAction.NONE
        }

        // NOR is requested by a one-shot release edge: the pedal must cross from
        // at/above the lower threshold to below it. The pending edge is consumed by
        // the NOR command (or by a manual mode selection); holding the pedal below
        // the threshold does not re-arm it. It survives the SPORT observation lag.
        val pedalBelowNorThreshold = pedalPercent < norThresholdPercent
        if (pedalBelowNorThreshold) {
            if (pedalAtOrAboveNorThreshold) norReleasePending = true
        } else {
            norReleasePending = false
        }
        pedalAtOrAboveNorThreshold = !pedalBelowNorThreshold

        if (nowElapsedMs < manualGraceUntilMs) {
            norDeadlineAtMs = null
            return GasPedalSportAction.NONE
        }

        if (autoSportOwned) {
            if (modeLabel == SPORT_MODE_LABEL) {
                autoSportObserved = true
            } else if (!autoSportObserved) {
                if (nowElapsedMs - sportCommandAtMs < SPORT_COMMAND_TIMEOUT_MS) {
                    norDeadlineAtMs = null
                    return GasPedalSportAction.NONE
                }
                autoSportOwned = false
            } else {
                // The automation's SPORT has ended (a successful NOR or any other mode change).
                autoSportOwned = false
                autoSportObserved = false
            }
        }

        if (modeLabel == SPORT_MODE_LABEL) {
            if (!autoSportOwned) {
                // SPORT was selected manually: never switch it back to NOR automatically.
                norDeadlineAtMs = null
                norReleasePending = false
                return GasPedalSportAction.NONE
            }
            return evaluateNorRelease(
                pedalBelowNorThreshold = pedalBelowNorThreshold,
                nowElapsedMs = nowElapsedMs,
                norDelaySeconds = norDelaySeconds,
            )
        }

        if (!isDriveModeSwitchAllowedByMode(modeLabel, onlyEcoNor)) {
            norDeadlineAtMs = null
            norReleasePending = false
            return GasPedalSportAction.NONE
        }

        if (pedalPercent > sportThresholdPercent) {
            norDeadlineAtMs = null
            autoSportOwned = true
            autoSportObserved = false
            sportCommandAtMs = nowElapsedMs
            return GasPedalSportAction.TURN_ON_SPORT
        }

        if (pedalBelowNorThreshold && modeLabel != "NOR") {
            return evaluateNorRelease(
                pedalBelowNorThreshold = pedalBelowNorThreshold,
                nowElapsedMs = nowElapsedMs,
                norDelaySeconds = norDelaySeconds,
            )
        }

        norDeadlineAtMs = null
        norReleasePending = false
        return GasPedalSportAction.NONE
    }

    private fun evaluateNorRelease(
        pedalBelowNorThreshold: Boolean,
        nowElapsedMs: Long,
        norDelaySeconds: Int,
    ): GasPedalSportAction {
        if (!pedalBelowNorThreshold) {
            norDeadlineAtMs = null
            norReleasePending = false
            return GasPedalSportAction.NONE
        }
        val due = norDeadlineAtMs ?: if (norReleasePending) {
            (
                nowElapsedMs + norDelaySeconds.coerceIn(
                    AUTOMATION_GAS_PEDAL_NOR_DELAY_MIN_SECONDS,
                    AUTOMATION_GAS_PEDAL_NOR_DELAY_MAX_SECONDS,
                ) * 1000L
                ).also { norDeadlineAtMs = it }
        } else {
            // The release edge has already been consumed; wait for the pedal to rise back.
            return GasPedalSportAction.NONE
        }
        if (nowElapsedMs >= due) {
            norDeadlineAtMs = null
            norReleasePending = false
            return GasPedalSportAction.TURN_ON_NOR
        }
        return GasPedalSportAction.NONE
    }

    private companion object {
        const val SPORT_MODE_LABEL = "SPT"
        const val MANUAL_SELECTION_GRACE_MS = 2_000L
        const val SPORT_COMMAND_TIMEOUT_MS = 3_000L
    }
}

/**
 * Strictly event-driven runtime for the accelerator-pedal driven SPORT/NOR automation.
 *
 * The accelerator value comes from mbCAN `MBCanVehicleGaspedStatus`
 * ([CanDataRepository.gasPedalPositionPercent]); the Android 10 VHAL path has no such
 * signal, so the automation does nothing there. Subscribes to input flows and registers
 * [MbCanSignal.CarSettingsVehicleParams] only while enabled, using a single one-shot timer
 * only while waiting for the NOR release delay.
 */
internal object LauncherGasPedalSportAutomation {
    private const val TAG = "GasPedalSportAutomation"
    private const val SOURCE_INTEREST_ID = "automation_gas_pedal_sport"
    private val REQUIRED_SIGNALS = setOf(MbCanSignal.CarSettingsVehicleParams)

    private data class GasPedalInputSnapshot(
        val canAvailable: Boolean,
        val pedalPercent: Float?,
        val modeLabel: String,
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val started = AtomicBoolean(false)
    private val lock = Any()
    private val stateMachine = GasPedalSportStateMachine()
    private var observerJob: Job? = null
    private var timerJob: Job? = null

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var enabled: Boolean = false

    @Volatile
    private var sportThreshold: Int = 0

    @Volatile
    private var norThreshold: Int = 0

    @Volatile
    private var norDelaySeconds: Int = AUTOMATION_GAS_PEDAL_NOR_DELAY_DEFAULT_SECONDS

    @Volatile
    private var onlyEcoNor: Boolean = true

    fun start(context: Context) {
        if (!started.compareAndSet(false, true)) return
        val appCtx = context.applicationContext
        appContext = appCtx
        applyCurrentSettings(appCtx)

        scope.launch {
            LauncherAppConfigStore.automationsRevisionFlow.collect {
                applyCurrentSettings(appCtx)
            }
        }
    }

    /**
     * Must be called by every launcher drive-mode selector before sending its CAN command.
     * Clears automatic SPORT ownership; a following manual SPORT stays manual.
     */
    fun onManualDriveModeSelection() {
        if (!started.get()) return
        val now = SystemClock.uptimeMillis()
        synchronized(lock) {
            stateMachine.noteManualDriveModeSelection(now)
            timerJob?.cancel()
            timerJob = null
        }
    }

    private fun applyCurrentSettings(context: Context) {
        val nextEnabled = LauncherAppConfigStore.automationGasPedalSportEnabled(context)
        val nextThresholds = LauncherAppConfigStore.automationGasPedalThresholds(context)
        val nextNorDelay = LauncherAppConfigStore.automationGasPedalNorDelaySeconds(context)
        val nextOnlyEcoNor = LauncherAppConfigStore.automationGasPedalOnlyEcoNor(context)
        val shouldStart: Boolean
        val shouldStop: Boolean
        val settingsChanged: Boolean
        synchronized(lock) {
            val wasEnabled = enabled
            settingsChanged = wasEnabled && (
                sportThreshold != nextThresholds.first ||
                    norThreshold != nextThresholds.second ||
                    norDelaySeconds != nextNorDelay ||
                    onlyEcoNor != nextOnlyEcoNor
                )
            enabled = nextEnabled
            sportThreshold = nextThresholds.first
            norThreshold = nextThresholds.second
            norDelaySeconds = nextNorDelay
            onlyEcoNor = nextOnlyEcoNor
            shouldStart = !wasEnabled && nextEnabled
            shouldStop = wasEnabled && !nextEnabled
            if (shouldStop) {
                observerJob?.cancel()
                observerJob = null
                timerJob?.cancel()
                timerJob = null
                stateMachine.evaluate(
                    modeLabel = "",
                    pedalPercent = null,
                    nowElapsedMs = SystemClock.uptimeMillis(),
                    enabled = false,
                    sportThresholdPercent = 0,
                    norThresholdPercent = 0,
                    norDelaySeconds = 0,
                    onlyEcoNor = true,
                )
            }
        }

        if (shouldStart) {
            registerSourceInterest(REQUIRED_SIGNALS)
            startObserver()
        } else if (shouldStop) {
            registerSourceInterest(emptySet())
        } else if (settingsChanged) {
            scope.launch {
                runCatching { evaluateCurrentState() }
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
            val canAvailableFlow = combine(
                UniversalCanRepository.mode,
                MbCanRepository.availability,
            ) { mode, avail ->
                mode == HeadUnitCanMode.Android9MbCan && avail is MbCanAvailability.Available
            }
            val driveModeLabelFlow = combine(
                UniversalCanRepository.carSettingsDriveMode,
                UniversalCanRepository.carSettingsDriveMode6dctWet,
                CanDataRepository.gearBoxDriveMode,
                CanDataRepository.is6DctGearbox,
            ) { driveModeRaw, driveModeWetRaw, gearBoxDriveMode, is6DCT ->
                resolveDriveModeDisplayLabel(
                    driveModeRaw = driveModeRaw,
                    driveModeWetRaw = driveModeWetRaw,
                    gearBoxDriveMode = gearBoxDriveMode,
                    is6DCT = is6DCT,
                )
            }
            observerJob = scope.launch {
                combine(
                    canAvailableFlow,
                    CanDataRepository.gasPedalPositionPercent,
                    driveModeLabelFlow,
                ) { canAvailable, pedalPercent, modeLabel ->
                    GasPedalInputSnapshot(
                        canAvailable = canAvailable,
                        pedalPercent = pedalPercent,
                        modeLabel = modeLabel,
                    )
                }
                    .distinctUntilChanged()
                    .collect { snapshot ->
                        runCatching { evaluateSnapshot(snapshot) }
                            .onFailure { err -> Log.w(TAG, "evaluate failed: ${err.message}", err) }
                    }
            }
        }
    }

    private fun currentSnapshot(): GasPedalInputSnapshot {
        val canAvailable = UniversalCanRepository.mode.value == HeadUnitCanMode.Android9MbCan &&
            MbCanRepository.availability.value is MbCanAvailability.Available
        val modeLabel = resolveDriveModeDisplayLabel(
            driveModeRaw = UniversalCanRepository.carSettingsDriveMode.value,
            driveModeWetRaw = UniversalCanRepository.carSettingsDriveMode6dctWet.value,
            gearBoxDriveMode = CanDataRepository.gearBoxDriveMode.value,
            is6DCT = CanDataRepository.is6DctGearbox.value,
        )
        return GasPedalInputSnapshot(
            canAvailable = canAvailable,
            pedalPercent = CanDataRepository.gasPedalPositionPercent.value,
            modeLabel = modeLabel,
        )
    }

    private suspend fun evaluateCurrentState() {
        evaluateSnapshot(currentSnapshot())
    }

    private suspend fun evaluateSnapshot(snapshot: GasPedalInputSnapshot) {
        if (!snapshot.canAvailable) {
            synchronized(lock) {
                timerJob?.cancel()
                timerJob = null
            }
            return
        }

        val action: GasPedalSportAction
        val sport: Int
        val nor: Int
        val delaySec: Int
        synchronized(lock) {
            if (!enabled) return
            sport = sportThreshold
            nor = norThreshold
            delaySec = norDelaySeconds
            val now = SystemClock.uptimeMillis()
            action = stateMachine.evaluate(
                modeLabel = snapshot.modeLabel,
                pedalPercent = snapshot.pedalPercent,
                nowElapsedMs = now,
                enabled = true,
                sportThresholdPercent = sport,
                norThresholdPercent = nor,
                norDelaySeconds = delaySec,
                onlyEcoNor = onlyEcoNor,
            )
            scheduleNorTimerLocked(now)
        }
        if (action == GasPedalSportAction.NONE) return
        val command = gasPedalCommandValuesFor(action) ?: return
        UniversalCanRepository.execute(
            MbCanCommand.SetProperty(
                MbCanKnownVehiclePropertyId.VEHICLE_DRIVEMODE,
                command.standard,
            ),
        )
        if (!CanDataRepository.isManualGearbox.value) {
            UniversalCanRepository.execute(
                MbCanCommand.SetProperty(
                    MbCanKnownVehiclePropertyId.VEHICLE_DRIVEMODE_6DCT_WET,
                    command.wet6Dct,
                ),
            )
        }
        Log.i(
            TAG,
            "pedal mode -> $action pedal=${snapshot.pedalPercent} " +
                "mode=${snapshot.modeLabel} sport=$sport nor=$nor delay=$delaySec",
        )
        DclLogRecorder.log(
            "AUTOMATION",
            "pedalSport $action pedal=${snapshot.pedalPercent} " +
                "mode=${snapshot.modeLabel} sport=$sport nor=$nor delay=$delaySec",
        )
    }

    /** Caller must hold [lock]. */
    private fun scheduleNorTimerLocked(nowElapsedMs: Long) {
        timerJob?.cancel()
        timerJob = null
        val deadline = stateMachine.nextNorDeadlineElapsedMs ?: return
        val waitMs = (deadline - nowElapsedMs).coerceAtLeast(1L)
        timerJob = scope.launch {
            delay(waitMs)
            runCatching { evaluateCurrentState() }
                .onFailure { err -> Log.w(TAG, "timer evaluate failed: ${err.message}", err) }
        }
    }
}
