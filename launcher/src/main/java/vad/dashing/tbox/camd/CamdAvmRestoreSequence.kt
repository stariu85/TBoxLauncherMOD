package vad.dashing.tbox.camd

import kotlinx.coroutines.delay

internal const val DEFAULT_AVM_OFF_DELAY_MS = 1_000L
internal const val DEFAULT_AVM_RECORDER_STOP_POLL_DELAY_MS = 500L
internal const val DEFAULT_AVM_RECORDER_STOP_MAX_POLLS = 10
internal const val DEFAULT_AVM_STATUS_DELAY_MS = 1_500L

internal suspend fun runCamdAvmRestoreSequence(
    canRestore: () -> Boolean,
    isRecorderStopped: () -> Boolean = { true },
    sendAvmOff: suspend () -> Unit,
    refreshStatus: suspend () -> Unit,
    shouldRetry: () -> Boolean,
    onRecorderStopWaitTimeout: () -> Unit = {},
    avmOffDelayMs: Long = DEFAULT_AVM_OFF_DELAY_MS,
    recorderStopPollDelayMs: Long = DEFAULT_AVM_RECORDER_STOP_POLL_DELAY_MS,
    maxRecorderStopPolls: Int = DEFAULT_AVM_RECORDER_STOP_MAX_POLLS,
    statusDelayMs: Long = DEFAULT_AVM_STATUS_DELAY_MS,
    delayBlock: suspend (Long) -> Unit = { delay(it) },
): Boolean {
    delayBlock(avmOffDelayMs)
    if (!canRestore()) return false

    var stopped = false
    for (attempt in 0..maxRecorderStopPolls) {
        refreshStatus()
        if (!canRestore()) return false
        if (isRecorderStopped()) {
            stopped = true
            break
        }
        if (attempt < maxRecorderStopPolls) {
            delayBlock(recorderStopPollDelayMs)
            if (!canRestore()) return false
        }
    }
    if (!stopped) {
        onRecorderStopWaitTimeout()
        return false
    }

    sendAvmOff()
    delayBlock(statusDelayMs)
    refreshStatus()
    if (shouldRetry()) {
        sendAvmOff()
    }
    return true
}
