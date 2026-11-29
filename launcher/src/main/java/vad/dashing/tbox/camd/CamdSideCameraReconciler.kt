package vad.dashing.tbox.camd

import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.milliseconds
import vad.dashing.tbox.mbcan.TurnSignalSide

internal data class SideCameraTarget(
    val side: TurnSignalSide,
    val isLowSpeed: Boolean,
    val presetName: String?,
    val targetInputId: Int,
)

internal data class SideCameraDesired(
    val target: SideCameraTarget?,
    val immediateClose: Boolean = false,
)

internal data class SideCameraApplied(
    val side: TurnSignalSide,
    val isLowSpeed: Boolean,
    val presetName: String?,
    val inputId: Int,
)

/**
 * Single serialized desired-state reconciler for CAMD side cameras.
 *
 * Eliminates races between concurrent coroutines, socket I/O cancellation, and rapid
 * state transitions:
 * - Differentiated debounce:
 *   - 0 ms for priority immediate close (stock AVM active, reverse/park suppression, 360/widget active)
 *   - [openDebounceMs] when opening from idle (lets stock AVM `avm_state` arrive before `OPEN`)
 *   - [switchDebounceMs] when switching side/mode (coalesces rapid left <-> right flips)
 *   - [closeDebounceMs] for normal turn-signal/steering turn-off
 * - Never cancels an in-flight socket `OPEN`/`CLOSE`; once I/O finishes, converges on the latest
 *   desired state in a single step (preventing duplicate `CLOSE` / `CLOSE <id>`).
 * - Closes the previous window before `OPEN` when switching to a different input ID or a different
 *   preset (e.g. `dcl_left_blind_zone` -> `dcl_right_blind_zone`, both on input=9).
 * - Re-checks [canStillOpen] immediately before sending `OPEN`.
 */
internal class CamdSideCameraReconciler(
    private val scope: CoroutineScope,
    private val openDebounceMs: Long = DEFAULT_OPEN_DEBOUNCE_MS,
    private val switchDebounceMs: Long = DEFAULT_SWITCH_DEBOUNCE_MS,
    private val closeDebounceMs: Long = DEFAULT_CLOSE_DEBOUNCE_MS,
    private val nowMs: () -> Long = {
        try {
            SystemClock.elapsedRealtime()
        } catch (_: Throwable) {
            System.currentTimeMillis()
        }
    },
    private val canStillOpen: (SideCameraTarget) -> Boolean,
    private val openCamera: suspend (SideCameraTarget) -> Int?,
    private val closeCamera: suspend (Int) -> Unit,
    private val onAppliedStateChanged: (SideCameraApplied?) -> Unit,
    private val onClosedToIdle: suspend () -> Unit = {},
) {
    private sealed interface Step {
        data object WaitForSignal : Step
        data class Debounce(val waitMs: Long) : Step
        data class Execute(
            val desired: SideCameraDesired,
            val applied: SideCameraApplied?,
        ) : Step
    }

    private val stateLock = Any()
    private var desired: SideCameraDesired = SideCameraDesired(target = null, immediateClose = false)
    private var desiredUpdatedAtMs: Long = 0L
    private var applied: SideCameraApplied? = null
    private var lastFailedTarget: SideCameraTarget? = null
    private var inFlight: Boolean = false
    private var externalCloseEpoch: Long = 0L
    private var workerJob: Job? = null

    private val wakeChannel = Channel<Unit>(Channel.CONFLATED)

    fun submit(newDesired: SideCameraDesired) {
        val shouldWake = synchronized(stateLock) {
            val targetChanged = desired.target != newDesired.target
            val escalatedToImmediate =
                newDesired.target == null && newDesired.immediateClose && !desired.immediateClose
            if (!targetChanged && !escalatedToImmediate) {
                false
            } else {
                desired = newDesired
                desiredUpdatedAtMs = nowMs()
                if (targetChanged) {
                    lastFailedTarget = null
                }
                ensureWorkerStartedLocked()
                true
            }
        }
        if (shouldWake) {
            wakeChannel.trySend(Unit)
        }
    }

    fun clearDesired(immediateClose: Boolean = true) {
        submit(SideCameraDesired(target = null, immediateClose = immediateClose))
    }

    /**
     * Called under cameraOperationMutex after an external `CLOSE` / `closeAll` closes all windows.
     */
    fun onExternalClosedAll() {
        synchronized(stateLock) {
            externalCloseEpoch++
            applied = null
            lastFailedTarget = null
            desired = SideCameraDesired(target = null, immediateClose = true)
            desiredUpdatedAtMs = nowMs()
        }
        onAppliedStateChanged(null)
        wakeChannel.trySend(Unit)
    }

    fun currentDesiredTarget(): SideCameraTarget? = synchronized(stateLock) { desired.target }

    fun currentApplied(): SideCameraApplied? = synchronized(stateLock) { applied }

    fun hasActiveOrPendingCamera(): Boolean = synchronized(stateLock) {
        applied != null || desired.target != null
    }

    fun hasActiveOrPendingWork(): Boolean = synchronized(stateLock) {
        applied != null || desired.target != null || inFlight
    }

    private fun ensureWorkerStartedLocked() {
        if (workerJob?.isActive == true) return
        workerJob = scope.launch {
            runLoop()
        }
    }

    private suspend fun runLoop() {
        while (scope.isActive) {
            val step = synchronized(stateLock) {
                val d = desired
                val a = applied
                val target = d.target
                if (matches(a, target) || (target != null && target == lastFailedTarget)) {
                    Step.WaitForSignal
                } else {
                    val debounceMs = computeDebounceMs(
                        applied = a,
                        desired = d,
                        openDebounceMs = openDebounceMs,
                        switchDebounceMs = switchDebounceMs,
                        closeDebounceMs = closeDebounceMs,
                    )
                    val elapsed = (nowMs() - desiredUpdatedAtMs).coerceAtLeast(0L)
                    val remaining = debounceMs - elapsed
                    if (remaining > 0L) {
                        Step.Debounce(remaining)
                    } else {
                        inFlight = true
                        Step.Execute(d, a)
                    }
                }
            }

            when (step) {
                Step.WaitForSignal -> {
                    wakeChannel.receive()
                }
                is Step.Debounce -> {
                    withTimeoutOrNull(step.waitMs.milliseconds) {
                        wakeChannel.receive()
                    }
                }
                is Step.Execute -> {
                    val notifyClosedToIdle = try {
                        executeStep(step.desired, step.applied)
                    } finally {
                        synchronized(stateLock) {
                            inFlight = false
                        }
                    }
                    if (notifyClosedToIdle) {
                        onClosedToIdle()
                    }
                }
            }
        }
    }

    private suspend fun executeStep(
        stepDesired: SideCameraDesired,
        stepApplied: SideCameraApplied?,
    ): Boolean {
        val target = stepDesired.target
        if (target == null) {
            if (stepApplied != null) {
                closeCamera(stepApplied.inputId)
                synchronized(stateLock) {
                    applied = null
                }
                onAppliedStateChanged(null)
                return synchronized(stateLock) { desired.target == null }
            }
            return false
        }

        // Pre-open re-check: abort if desired changed or suppression became active during debounce.
        val stillWanted = synchronized(stateLock) { desired.target == target }
        if (!stillWanted || !canStillOpen(target)) {
            if (stepApplied != null) {
                closeCamera(stepApplied.inputId)
                synchronized(stateLock) {
                    applied = null
                    if (desired.target == target) {
                        desired = SideCameraDesired(target = null, immediateClose = true)
                        desiredUpdatedAtMs = nowMs()
                    }
                }
                onAppliedStateChanged(null)
                return synchronized(stateLock) { desired.target == null }
            }
            synchronized(stateLock) {
                if (desired.target == target) {
                    desired = SideCameraDesired(target = null, immediateClose = true)
                    desiredUpdatedAtMs = nowMs()
                }
            }
            return false
        }

        // Close previous window whenever switching to a different input ID OR a different preset
        // (e.g. dcl_left_blind_zone -> dcl_right_blind_zone both use input=9, so camd must reopen
        // the window rather than merely moving the old crop via `state=moved`).
        if (stepApplied != null &&
            (stepApplied.inputId != target.targetInputId || stepApplied.presetName != target.presetName)
        ) {
            closeCamera(stepApplied.inputId)
            synchronized(stateLock) {
                applied = null
            }
            onAppliedStateChanged(null)

            val stillWantedAfterClose = synchronized(stateLock) { desired.target == target }
            if (!stillWantedAfterClose || !canStillOpen(target)) {
                if (!stillWantedAfterClose) {
                    return synchronized(stateLock) { desired.target == null }
                }
                synchronized(stateLock) {
                    if (desired.target == target) {
                        desired = SideCameraDesired(target = null, immediateClose = true)
                        desiredUpdatedAtMs = nowMs()
                    }
                }
                return true
            }
        }

        val epochBeforeOpen = synchronized(stateLock) { externalCloseEpoch }
        val openedInputId = openCamera(target)
        if (openedInputId != null) {
            val newApplied = SideCameraApplied(
                side = target.side,
                isLowSpeed = target.isLowSpeed,
                presetName = target.presetName,
                inputId = openedInputId,
            )
            val closedExternally = synchronized(stateLock) {
                if (externalCloseEpoch != epochBeforeOpen) {
                    true
                } else {
                    applied = newApplied
                    lastFailedTarget = null
                    false
                }
            }
            if (!closedExternally) {
                onAppliedStateChanged(newApplied)
            }
        } else {
            synchronized(stateLock) {
                if (desired.target == target) {
                    lastFailedTarget = target
                }
            }
        }
        return false
    }

    companion object {
        const val DEFAULT_OPEN_DEBOUNCE_MS = 140L
        const val DEFAULT_SWITCH_DEBOUNCE_MS = 160L
        const val DEFAULT_CLOSE_DEBOUNCE_MS = 50L

        internal fun matches(applied: SideCameraApplied?, target: SideCameraTarget?): Boolean {
            if (target == null) return applied == null
            return applied != null &&
                applied.side == target.side &&
                applied.isLowSpeed == target.isLowSpeed &&
                applied.presetName == target.presetName
        }

        internal fun computeDebounceMs(
            applied: SideCameraApplied?,
            desired: SideCameraDesired,
            openDebounceMs: Long = DEFAULT_OPEN_DEBOUNCE_MS,
            switchDebounceMs: Long = DEFAULT_SWITCH_DEBOUNCE_MS,
            closeDebounceMs: Long = DEFAULT_CLOSE_DEBOUNCE_MS,
        ): Long {
            val target = desired.target
            return when {
                target == null -> if (desired.immediateClose) 0L else closeDebounceMs
                applied == null -> openDebounceMs
                else -> switchDebounceMs
            }
        }
    }
}
