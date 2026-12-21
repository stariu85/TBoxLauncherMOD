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
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import vad.dashing.tbox.DclLogRecorder
import vad.dashing.tbox.mbcan.MbCanBinaryState
import vad.dashing.tbox.mbcan.MbCanKnownVehiclePropertyId
import vad.dashing.tbox.mbcan.UniversalCanRepository
import vad.dashing.tbox.ui.sendSetMbCanProperty

internal enum class RecirculationAutomationAction {
    NONE,
    TURN_OFF,
}

/**
 * Pure state machine for "auto-off recirculation".
 *
 * - An Off->On change that was caused by the launcher's own manual recirculation toggle is
 *   user-owned and is never turned off by the automation. The ownership is released once
 *   recirculation goes Off again, so the next automatically activated recirculation is
 *   handled normally.
 * - A manual toggle while On is a manual switch-off request: any pending automatic deadline
 *   is cancelled (an immediate Off state clears everything).
 * - An automatic On schedules [evaluate]'s deadline; reaching it yields [RecirculationAutomationAction.TURN_OFF].
 */
internal class RecirculationAutoOffStateMachine {
    private var lastKnownOn: Boolean? = null
    private var userOwnedOn: Boolean = false
    private var manualToggleAtMs: Long = 0L
    private var manualIntentWasOn: Boolean? = null
    private var dueAtMs: Long? = null

    val nextDeadlineElapsedMs: Long?
        get() = dueAtMs

    fun noteManualToggle(nowElapsedMs: Long, currentlyOn: Boolean?) {
        manualToggleAtMs = nowElapsedMs
        // The launcher only sends "toggle", so the current state tells us the command direction.
        manualIntentWasOn = when (currentlyOn) {
            true -> false
            false -> true
            null -> null
        }
        if (currentlyOn != null) lastKnownOn = currentlyOn
        if (currentlyOn == true) {
            // The user is switching recirculation off: the pending auto-off is no longer needed.
            userOwnedOn = false
            dueAtMs = null
        }
    }

    fun invalidateDeadline() {
        dueAtMs = null
    }

    fun evaluate(
        isOn: Boolean?,
        nowElapsedMs: Long,
        enabled: Boolean,
        delaySeconds: Int,
    ): RecirculationAutomationAction {
        if (isOn == null) {
            dueAtMs = null
            return RecirculationAutomationAction.NONE
        }
        val previous = lastKnownOn
        lastKnownOn = isOn
        if (!isOn) {
            userOwnedOn = false
            dueAtMs = null
            return RecirculationAutomationAction.NONE
        }
        val manualRecently = manualToggleAtMs > 0L &&
            nowElapsedMs >= manualToggleAtMs &&
            nowElapsedMs - manualToggleAtMs <= MANUAL_INTENT_WINDOW_MS
        if (previous != true && manualRecently && manualIntentWasOn != false) {
            userOwnedOn = true
        }
        if (!enabled || userOwnedOn) {
            dueAtMs = null
            return RecirculationAutomationAction.NONE
        }
        val currentDue = dueAtMs
        if (currentDue == null) {
            dueAtMs = nowElapsedMs +
                delaySeconds.coerceIn(
                    AUTOMATION_RECIRC_AUTO_OFF_DELAY_MIN_SECONDS,
                    AUTOMATION_RECIRC_AUTO_OFF_DELAY_MAX_SECONDS,
                ) * 1000L
            return RecirculationAutomationAction.NONE
        }
        if (nowElapsedMs >= currentDue) {
            dueAtMs = null
            return RecirculationAutomationAction.TURN_OFF
        }
        return RecirculationAutomationAction.NONE
    }

    private companion object {
        const val MANUAL_INTENT_WINDOW_MS = 2_500L
    }
}

/**
 * Runs the configured basic automations while the launcher process is alive.
 *
 * The first automation watches air recirculation using both a push path
 * ([UniversalCanRepository.hvacAirRecirculationState]) and the 5-second polling fallback.
 * Manual toggles are reported by [onManualToggleRequested] from every launcher UI path.
 */
internal object LauncherRecirculationAutomation {
    private const val TAG = "RecircAutomation"
    private const val POLL_INTERVAL_MS = 5_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val started = AtomicBoolean(false)
    private val lock = Any()
    private val stateMachine = RecirculationAutoOffStateMachine()

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var enabled: Boolean = false

    @Volatile
    private var delaySeconds: Int =
        AUTOMATION_RECIRC_AUTO_OFF_DELAY_DEFAULT_SECONDS

    private var timerJob: Job? = null

    fun start(context: Context) {
        if (!started.compareAndSet(false, true)) return
        val appCtx = context.applicationContext
        appContext = appCtx
        refreshSettings(appCtx)

        scope.launch {
            UniversalCanRepository.hvacAirRecirculationState.collect { state ->
                onRecirculationState(
                    when (state) {
                        is MbCanBinaryState.On -> true
                        is MbCanBinaryState.Off -> false
                        else -> null
                    },
                )
            }
        }
        scope.launch {
            LauncherAppConfigStore.automationsRevisionFlow.collect {
                refreshSettings(appCtx)
                onSettingsChanged()
            }
        }
        // Run one evaluation immediately and arm the polling timer.
        onSettingsChanged()
    }

    /**
     * Called by every launcher control that lets the user toggle recirculation. Must be called
     * before sending the CAN command, so the following On state can be attributed to the user.
     */
    fun onManualToggleRequested() {
        if (!started.get()) return
        val now = SystemClock.uptimeMillis()
        val currentlyOn = currentRecirculationOn()
        synchronized(lock) {
            stateMachine.noteManualToggle(now, currentlyOn)
            evaluateLocked(currentlyOn, now)
        }
    }

    private fun refreshSettings(context: Context) {
        enabled = LauncherAppConfigStore.automationRecircAutoOffEnabled(context)
        delaySeconds = LauncherAppConfigStore.automationRecircAutoOffDelaySeconds(context)
    }

    private fun currentRecirculationOn(): Boolean? =
        when (UniversalCanRepository.hvacAirRecirculationState.value) {
            is MbCanBinaryState.On -> true
            is MbCanBinaryState.Off -> false
            else -> null
        }

    private fun onRecirculationState(isOn: Boolean?) {
        val now = SystemClock.uptimeMillis()
        val action = synchronized(lock) { evaluateLocked(isOn, now) }
        if (action == RecirculationAutomationAction.TURN_OFF) turnOffRecirculation()
    }

    private fun onSettingsChanged() {
        val now = SystemClock.uptimeMillis()
        val action = synchronized(lock) {
            stateMachine.invalidateDeadline()
            evaluateLocked(currentRecirculationOn(), now)
        }
        if (action == RecirculationAutomationAction.TURN_OFF) turnOffRecirculation()
    }

    /** Caller must hold [lock]. */
    private fun evaluateLocked(isOn: Boolean?, nowElapsedMs: Long): RecirculationAutomationAction {
        val action = stateMachine.evaluate(isOn, nowElapsedMs, enabled, delaySeconds)
        scheduleNextLocked(nowElapsedMs)
        return action
    }

    /** Caller must hold [lock]. */
    private fun scheduleNextLocked(nowElapsedMs: Long) {
        timerJob?.cancel()
        val deadline = stateMachine.nextDeadlineElapsedMs
        val waitMs = if (deadline != null) {
            (deadline - nowElapsedMs).coerceAtLeast(1L)
        } else {
            POLL_INTERVAL_MS
        }
        timerJob = scope.launch {
            delay(waitMs)
            onTimerTick()
        }
    }

    private fun onTimerTick() {
        appContext?.let(::refreshSettings)
        val now = SystemClock.uptimeMillis()
        val action = synchronized(lock) {
            evaluateLocked(currentRecirculationOn(), now)
        }
        if (action == RecirculationAutomationAction.TURN_OFF) turnOffRecirculation()
    }

    private fun turnOffRecirculation() {
        val context = appContext ?: return
        Log.i(TAG, "Turning off recirculation after automatic activation")
        DclLogRecorder.log("AUTOMATION", "auto recirculation off delay=${delaySeconds}s")
        sendSetMbCanProperty(
            context,
            MbCanKnownVehiclePropertyId.HVAC_AIR_RECIRCULATION,
            MbCanKnownVehiclePropertyId.HVAC_AIR_RECIRCULATION_VALUE_OFF,
        )
    }
}
