package vad.dashing.tbox.camd

import kotlinx.coroutines.delay

internal suspend fun runCamdAvmRestoreSequence(
    canRestore: () -> Boolean,
    sendAvmOff: suspend () -> Unit,
    refreshStatus: suspend () -> Unit,
    shouldRetry: () -> Boolean,
    avmOffDelayMs: Long = 1_000L,
    statusDelayMs: Long = 1_500L,
    delayBlock: suspend (Long) -> Unit = { delay(it) },
) {
    delayBlock(avmOffDelayMs)
    if (!canRestore()) return

    sendAvmOff()
    delayBlock(statusDelayMs)
    refreshStatus()
    if (shouldRetry()) {
        sendAvmOff()
    }
}
