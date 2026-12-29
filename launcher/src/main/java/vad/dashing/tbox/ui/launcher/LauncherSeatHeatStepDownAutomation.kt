package vad.dashing.tbox.ui.launcher

import android.content.Context
import android.os.SystemClock
import android.util.Log
import java.util.EnumMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import vad.dashing.tbox.DclLogRecorder
import vad.dashing.tbox.mbcan.MbCanSeatModeState
import vad.dashing.tbox.mbcan.MbCanSeatSlot
import vad.dashing.tbox.mbcan.MbCanSignal
import vad.dashing.tbox.mbcan.UniversalCanRepository
import vad.dashing.tbox.ui.sendSetMbCanProperty

internal const val SEAT_HEAT_MAX_LEVEL = 3
internal const val SEAT_HEAT_RAW_OFF = 1
internal const val SEAT_HEAT_RAW_LEVEL_1 = 2
internal const val SEAT_HEAT_RAW_LEVEL_2 = 3

internal data class SeatHeatStepDownConfig(
    val toLevel2Minutes: Int,
    val toLevel1Minutes: Int,
    val toOffMinutes: Int,
) {
    fun clamped(): SeatHeatStepDownConfig = copy(
        toLevel2Minutes = toLevel2Minutes.coerceIn(
            AUTOMATION_SEAT_HEAT_STEP_DOWN_MIN_MINUTES,
            AUTOMATION_SEAT_HEAT_STEP_DOWN_MAX_MINUTES,
        ),
        toLevel1Minutes = toLevel1Minutes.coerceIn(
            AUTOMATION_SEAT_HEAT_STEP_DOWN_MIN_MINUTES,
            AUTOMATION_SEAT_HEAT_STEP_DOWN_MAX_MINUTES,
        ),
        toOffMinutes = toOffMinutes.coerceIn(
            AUTOMATION_SEAT_HEAT_STEP_DOWN_MIN_MINUTES,
            AUTOMATION_SEAT_HEAT_STEP_DOWN_MAX_MINUTES,
        ),
    )
}

internal enum class SeatHeatStepDownStage {
    IDLE,
    WAIT_STEP_TO_2,
    WAIT_STEP_TO_1,
    WAIT_STEP_TO_OFF,
}

internal data class SeatHeatTimerCommand(
    val slot: MbCanSeatSlot,
    val stage: SeatHeatStepDownStage,
    val delayMs: Long,
    val generation: Long,
)

internal sealed interface SeatHeatStateTransition {
    data object NoChange : SeatHeatStateTransition
    data class CancelTimer(val slot: MbCanSeatSlot) : SeatHeatStateTransition
    data class ArmTimer(val timer: SeatHeatTimerCommand) : SeatHeatStateTransition
}

internal data class SeatHeatStepDownCommand(
    val slot: MbCanSeatSlot,
    val targetState: MbCanSeatModeState,
    val rawValue: Int,
    val nextTimer: SeatHeatTimerCommand?,
)

/**
 * Pure edge-triggered state machine for automatic seat heat step-down across all four seats
 * ([MbCanSeatSlot.FrontLeft], [MbCanSeatSlot.FrontRight], [MbCanSeatSlot.RearLeft],
 * [MbCanSeatSlot.RearRight]).
 *
 * - Never relies on periodic polling: reacts only to state emissions and one-shot timer completions.
 * - Entering [MbCanSeatModeState.Heat] with level [SEAT_HEAT_MAX_LEVEL] arms the stage
 *   [SeatHeatStepDownStage.WAIT_STEP_TO_2].
 * - Repeated identical emissions do not reset an active timer.
 * - When a step-down command is emitted, the expected target state is tracked for
 *   [COMMAND_ECHO_WINDOW_MS] so stale repeats of the previous state do not re-arm the cycle and
 *   the CAN echo of the new level does not cancel the next scheduled stage.
 * - Any external change away from the expected state cancels the active timer (or restarts the
 *   full sequence if set back to max heat).
 */
internal class SeatHeatStepDownStateMachine {
    private data class SeatTracker(
        var lastObserved: MbCanSeatModeState? = null,
        var stage: SeatHeatStepDownStage = SeatHeatStepDownStage.IDLE,
        var generation: Long = 0L,
        var awaitingTarget: MbCanSeatModeState? = null,
        var awaitingSinceMs: Long = 0L,
    )

    private val trackers = EnumMap<MbCanSeatSlot, SeatTracker>(MbCanSeatSlot::class.java)

    private fun trackerFor(slot: MbCanSeatSlot): SeatTracker =
        trackers.getOrPut(slot) { SeatTracker() }

    fun reset() {
        trackers.values.forEach { tracker ->
            tracker.lastObserved = null
            tracker.stage = SeatHeatStepDownStage.IDLE
            tracker.generation += 1L
            tracker.awaitingTarget = null
            tracker.awaitingSinceMs = 0L
        }
    }

    fun currentStage(slot: MbCanSeatSlot): SeatHeatStepDownStage =
        trackers[slot]?.stage ?: SeatHeatStepDownStage.IDLE

    fun onStateChanged(
        slot: MbCanSeatSlot,
        newState: MbCanSeatModeState,
        nowElapsedMs: Long,
        config: SeatHeatStepDownConfig,
    ): SeatHeatStateTransition {
        if (newState is MbCanSeatModeState.Unknown || newState is MbCanSeatModeState.Unavailable) {
            return SeatHeatStateTransition.NoChange
        }
        val tracker = trackerFor(slot)
        val awaiting = tracker.awaitingTarget
        if (awaiting != null) {
            val withinEchoWindow = nowElapsedMs >= tracker.awaitingSinceMs &&
                nowElapsedMs - tracker.awaitingSinceMs <= COMMAND_ECHO_WINDOW_MS
            if (!withinEchoWindow) {
                tracker.awaitingTarget = null
                if (isMaxSeatHeat(newState)) {
                    tracker.lastObserved = null
                } else if (newState == awaiting) {
                    tracker.lastObserved = newState
                    return SeatHeatStateTransition.NoChange
                }
            } else if (newState == awaiting) {
                tracker.awaitingTarget = null
                tracker.lastObserved = newState
                return SeatHeatStateTransition.NoChange
            } else if (newState == tracker.lastObserved) {
                // Stale CAN state before our step-down command has propagated.
                return SeatHeatStateTransition.NoChange
            } else {
                // User changed the seat to a different mode while awaiting echo.
                tracker.awaitingTarget = null
            }
        }

        val previous = tracker.lastObserved
        tracker.lastObserved = newState
        if (newState == previous) {
            return SeatHeatStateTransition.NoChange
        }

        val clampedConfig = config.clamped()
        if (isMaxSeatHeat(newState)) {
            tracker.stage = SeatHeatStepDownStage.WAIT_STEP_TO_2
            tracker.generation += 1L
            return SeatHeatStateTransition.ArmTimer(
                SeatHeatTimerCommand(
                    slot = slot,
                    stage = SeatHeatStepDownStage.WAIT_STEP_TO_2,
                    delayMs = clampedConfig.toLevel2Minutes * MINUTE_MS,
                    generation = tracker.generation,
                ),
            )
        }

        if (tracker.stage != SeatHeatStepDownStage.IDLE) {
            tracker.stage = SeatHeatStepDownStage.IDLE
            tracker.generation += 1L
            return SeatHeatStateTransition.CancelTimer(slot)
        }
        return SeatHeatStateTransition.NoChange
    }

    fun onTimerFired(
        slot: MbCanSeatSlot,
        expectedStage: SeatHeatStepDownStage,
        expectedGeneration: Long,
        nowElapsedMs: Long,
        config: SeatHeatStepDownConfig,
    ): SeatHeatStepDownCommand? {
        val tracker = trackerFor(slot)
        if (tracker.stage != expectedStage || tracker.generation != expectedGeneration) {
            return null
        }
        val clampedConfig = config.clamped()
        return when (expectedStage) {
            SeatHeatStepDownStage.WAIT_STEP_TO_2 -> {
                val target = MbCanSeatModeState.Heat(2)
                tracker.awaitingTarget = target
                tracker.awaitingSinceMs = nowElapsedMs
                tracker.stage = SeatHeatStepDownStage.WAIT_STEP_TO_1
                tracker.generation += 1L
                SeatHeatStepDownCommand(
                    slot = slot,
                    targetState = target,
                    rawValue = SEAT_HEAT_RAW_LEVEL_2,
                    nextTimer = SeatHeatTimerCommand(
                        slot = slot,
                        stage = SeatHeatStepDownStage.WAIT_STEP_TO_1,
                        delayMs = clampedConfig.toLevel1Minutes * MINUTE_MS,
                        generation = tracker.generation,
                    ),
                )
            }
            SeatHeatStepDownStage.WAIT_STEP_TO_1 -> {
                val target = MbCanSeatModeState.Heat(1)
                tracker.awaitingTarget = target
                tracker.awaitingSinceMs = nowElapsedMs
                tracker.stage = SeatHeatStepDownStage.WAIT_STEP_TO_OFF
                tracker.generation += 1L
                SeatHeatStepDownCommand(
                    slot = slot,
                    targetState = target,
                    rawValue = SEAT_HEAT_RAW_LEVEL_1,
                    nextTimer = SeatHeatTimerCommand(
                        slot = slot,
                        stage = SeatHeatStepDownStage.WAIT_STEP_TO_OFF,
                        delayMs = clampedConfig.toOffMinutes * MINUTE_MS,
                        generation = tracker.generation,
                    ),
                )
            }
            SeatHeatStepDownStage.WAIT_STEP_TO_OFF -> {
                val target = MbCanSeatModeState.Off
                tracker.awaitingTarget = target
                tracker.awaitingSinceMs = nowElapsedMs
                tracker.stage = SeatHeatStepDownStage.IDLE
                tracker.generation += 1L
                SeatHeatStepDownCommand(
                    slot = slot,
                    targetState = target,
                    rawValue = SEAT_HEAT_RAW_OFF,
                    nextTimer = null,
                )
            }
            SeatHeatStepDownStage.IDLE -> null
        }
    }

    internal companion object {
        const val MINUTE_MS = 60_000L
        const val COMMAND_ECHO_WINDOW_MS = 5_000L

        fun isMaxSeatHeat(state: MbCanSeatModeState): Boolean =
            state is MbCanSeatModeState.Heat && state.level == SEAT_HEAT_MAX_LEVEL
    }
}

/**
 * Event-driven runtime for automatic seat heat step-down.
 *
 * Subscribes to the four seat mode [StateFlow]s only while the automation is enabled.
 * There is no polling loop: timers are created strictly on threshold-crossing transitions
 * into max seat heat and on completion of each step-down stage.
 */
internal object LauncherSeatHeatStepDownAutomation {
    private const val TAG = "SeatHeatStepDown"
    private const val SOURCE_INTEREST_ID = "automation_seat_heat_step_down"

    private val SEAT_SIGNALS = setOf(
        MbCanSignal.FrontLeftSeatMode,
        MbCanSignal.FrontRightSeatMode,
        MbCanSignal.RearLeftSeatMode,
        MbCanSignal.RearRightSeatMode,
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val started = AtomicBoolean(false)
    private val lock = Any()
    private val stateMachine = SeatHeatStepDownStateMachine()
    private val timerJobs = EnumMap<MbCanSeatSlot, Job>(MbCanSeatSlot::class.java)
    private val collectorJobs = mutableListOf<Job>()

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var enabled: Boolean = false

    @Volatile
    private var config: SeatHeatStepDownConfig = SeatHeatStepDownConfig(
        toLevel2Minutes = AUTOMATION_SEAT_HEAT_STEP_DOWN_TO_2_DEFAULT_MINUTES,
        toLevel1Minutes = AUTOMATION_SEAT_HEAT_STEP_DOWN_TO_1_DEFAULT_MINUTES,
        toOffMinutes = AUTOMATION_SEAT_HEAT_STEP_DOWN_TO_OFF_DEFAULT_MINUTES,
    )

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
        val nextEnabled = LauncherAppConfigStore.automationSeatHeatStepDownEnabled(context)
        val nextConfig = SeatHeatStepDownConfig(
            toLevel2Minutes = LauncherAppConfigStore.automationSeatHeatStepDownTo2Minutes(context),
            toLevel1Minutes = LauncherAppConfigStore.automationSeatHeatStepDownTo1Minutes(context),
            toOffMinutes = LauncherAppConfigStore.automationSeatHeatStepDownToOffMinutes(context),
        ).clamped()

        val startCollectors: Boolean
        val stopCollectors: Boolean
        synchronized(lock) {
            val wasEnabled = enabled
            enabled = nextEnabled
            config = nextConfig
            startCollectors = !wasEnabled && nextEnabled
            stopCollectors = wasEnabled && !nextEnabled
            if (stopCollectors) {
                cancelAllLocked()
                stateMachine.reset()
            }
        }

        if (startCollectors) {
            registerSourceInterest(SEAT_SIGNALS)
            startSeatCollectors()
        } else if (stopCollectors) {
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

    private fun startSeatCollectors() {
        val pairs: List<Pair<MbCanSeatSlot, StateFlow<MbCanSeatModeState>>> = listOf(
            MbCanSeatSlot.FrontLeft to UniversalCanRepository.frontLeftSeatModeState,
            MbCanSeatSlot.FrontRight to UniversalCanRepository.frontRightSeatModeState,
            MbCanSeatSlot.RearLeft to UniversalCanRepository.rearLeftSeatModeState,
            MbCanSeatSlot.RearRight to UniversalCanRepository.rearRightSeatModeState,
        )
        synchronized(lock) {
            if (!enabled) return
            collectorJobs.forEach { it.cancel() }
            collectorJobs.clear()
            pairs.forEach { (slot, flow) ->
                val job = scope.launch {
                    flow.collect { state ->
                        onSeatState(slot, state)
                    }
                }
                collectorJobs.add(job)
            }
        }
    }

    private fun onSeatState(slot: MbCanSeatSlot, state: MbCanSeatModeState) {
        val now = SystemClock.uptimeMillis()
        synchronized(lock) {
            if (!enabled) return
            when (val transition = stateMachine.onStateChanged(slot, state, now, config)) {
                SeatHeatStateTransition.NoChange -> Unit
                is SeatHeatStateTransition.CancelTimer -> {
                    timerJobs.remove(transition.slot)?.cancel()
                }
                is SeatHeatStateTransition.ArmTimer -> {
                    scheduleTimerLocked(transition.timer)
                }
            }
        }
    }

    /** Caller must hold [lock]. */
    private fun scheduleTimerLocked(timer: SeatHeatTimerCommand) {
        timerJobs.remove(timer.slot)?.cancel()
        val job = scope.launch {
            delay(timer.delayMs.coerceAtLeast(1L))
            onTimerCompleted(timer)
        }
        timerJobs[timer.slot] = job
    }

    private fun onTimerCompleted(timer: SeatHeatTimerCommand) {
        val now = SystemClock.uptimeMillis()
        val command = synchronized(lock) {
            if (!enabled) return
            val result = stateMachine.onTimerFired(
                slot = timer.slot,
                expectedStage = timer.stage,
                expectedGeneration = timer.generation,
                nowElapsedMs = now,
                config = config,
            ) ?: return
            val next = result.nextTimer
            if (next != null) {
                scheduleTimerLocked(next)
            } else {
                timerJobs.remove(timer.slot)
            }
            result
        }

        val context = appContext ?: return
        sendSetMbCanProperty(
            context,
            command.slot.propertyId,
            command.rawValue,
            recordForTraining = false,
        )
        Log.i(TAG, "seat=${command.slot} -> ${command.targetState} (raw=${command.rawValue})")
        DclLogRecorder.log(
            "AUTOMATION",
            "seatHeatStepDown slot=${command.slot} target=${command.targetState} raw=${command.rawValue}",
        )
    }

    /** Caller must hold [lock]. */
    private fun cancelAllLocked() {
        collectorJobs.forEach { it.cancel() }
        collectorJobs.clear()
        timerJobs.values.forEach { it.cancel() }
        timerJobs.clear()
    }
}
