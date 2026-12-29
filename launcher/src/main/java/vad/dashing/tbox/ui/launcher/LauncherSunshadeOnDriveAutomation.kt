package vad.dashing.tbox.ui.launcher

import android.content.Context
import android.util.Log
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import vad.dashing.tbox.CanDataRepository
import vad.dashing.tbox.DclLogRecorder
import vad.dashing.tbox.mbcan.BodyComfortDomain
import vad.dashing.tbox.mbcan.MbCanKnownVehiclePropertyId
import vad.dashing.tbox.mbcan.MbCanSignal
import vad.dashing.tbox.mbcan.UniversalCanRepository
import vad.dashing.tbox.ui.sendSetMbCanProperty

internal const val SUNSHADE_FULL_OPEN_PERCENT = 100

/**
 * Pure edge-triggered state machine for "Open sunshade on D".
 *
 * Returns `true` strictly on a transition into Drive (`'D'`) from Park/Reverse/Neutral
 * (`'P'`, `'R'`, `'N'`). The initial reading, duplicate `'D'` emissions, `'M' -> 'D'`, and
 * missing (`null`) readings do not trigger an open command.
 */
internal class SunshadeOnDriveStateMachine {
    private var lastKnownGear: Char? = null

    fun reset() {
        lastKnownGear = null
    }

    fun onGearChanged(gear: Char?): Boolean {
        if (gear == null) return false
        val previous = lastKnownGear
        lastKnownGear = gear
        return gear == 'D' && previous in NON_DRIVE_START_GEARS
    }

    private companion object {
        val NON_DRIVE_START_GEARS = setOf('P', 'R', 'N')
    }
}

/**
 * Event-driven runtime that fully opens the sunroof sunshade (100%) when shifting into D.
 * Subscribes to gearbox flows and registers `MbCanSignal.BodyComfort` only while enabled.
 */
internal object LauncherSunshadeOnDriveAutomation {
    private const val TAG = "SunshadeOnDrive"
    private const val SOURCE_INTEREST_ID = "automation_sunshade_on_drive"
    private val REQUIRED_SIGNALS = setOf(MbCanSignal.BodyComfort)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val started = AtomicBoolean(false)
    private val lock = Any()
    private val stateMachine = SunshadeOnDriveStateMachine()
    private var gearObserverJob: Job? = null

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var enabled: Boolean = false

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

    private fun applyCurrentSettings(context: Context) {
        val nextEnabled = LauncherAppConfigStore.automationSunshadeOpenOnDriveEnabled(context)
        val shouldStart: Boolean
        val shouldStop: Boolean
        synchronized(lock) {
            val wasEnabled = enabled
            enabled = nextEnabled
            shouldStart = !wasEnabled && nextEnabled
            shouldStop = wasEnabled && !nextEnabled
            if (shouldStop) {
                gearObserverJob?.cancel()
                gearObserverJob = null
                stateMachine.reset()
            }
        }

        if (shouldStart) {
            registerSourceInterest(REQUIRED_SIGNALS)
            startGearObserver()
        } else if (shouldStop) {
            registerSourceInterest(emptySet())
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

    private fun startGearObserver() {
        synchronized(lock) {
            if (!enabled) return
            gearObserverJob?.cancel()
            gearObserverJob = scope.launch {
                combine(
                    CanDataRepository.gearBoxMode,
                    CanDataRepository.gearBoxCurrentGear,
                    LauncherDevVehicleState.gearSlotOverrideFlow,
                    CanDataRepository.isManualGearbox,
                    combine(
                        UniversalCanRepository.huGearModeState,
                        UniversalCanRepository.reverseGearSwitchState,
                        ::Pair,
                    ),
                ) { mode, currentGear, override, isManual, (huGear, revSw) ->
                    override ?: resolveActiveGearSlot(
                        gearBoxMode = mode,
                        gearBoxCurrentGear = currentGear,
                        isManualGearbox = isManual,
                        huGearMode = huGear,
                        reverseGearSwitch = revSw,
                    )
                }
                    .distinctUntilChanged()
                    .collect { gear ->
                        onGear(gear)
                    }
            }
        }
    }

    private fun onGear(gear: Char?) {
        val shouldOpen = synchronized(lock) {
            if (!enabled) return
            stateMachine.onGearChanged(gear)
        }
        if (!shouldOpen) return

        val currentShade = UniversalCanRepository.bodyComfortRaw.value.sunshade
        if (currentShade == SUNSHADE_FULL_OPEN_PERCENT) return

        val context = appContext ?: return
        val writeValue = BodyComfortDomain.percentToWrite(SUNSHADE_FULL_OPEN_PERCENT)
        sendSetMbCanProperty(
            context,
            MbCanKnownVehiclePropertyId.SUNSHADE_POS,
            writeValue,
            recordForTraining = false,
        )
        Log.i(TAG, "gear -> D: opening sunshade to 100% (write=$writeValue prev=$currentShade)")
        DclLogRecorder.log("AUTOMATION", "sunshadeOpenOnD write=$writeValue prev=$currentShade")
    }
}
