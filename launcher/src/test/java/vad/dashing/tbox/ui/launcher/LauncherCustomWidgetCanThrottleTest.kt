package vad.dashing.tbox.ui.launcher

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class LauncherCustomWidgetCanThrottleTest {

    @Test
    fun computePhaseLockedThrottleDelayMs_emitsImmediatelyOnFirstAndAfterQuietPeriod() {
        assertEquals(
            0L,
            computePhaseLockedThrottleDelayMs(
                nowMs = 1_234L,
                lastEmitMs = Long.MIN_VALUE,
                intervalMs = 1_000L,
            ),
        )
        assertEquals(
            0L,
            computePhaseLockedThrottleDelayMs(
                nowMs = 2_500L,
                lastEmitMs = 1_500L,
                intervalMs = 1_000L,
            ),
        )
        assertEquals(
            0L,
            computePhaseLockedThrottleDelayMs(
                nowMs = 5_000L,
                lastEmitMs = 1_500L,
                intervalMs = 1_000L,
            ),
        )
    }

    @Test
    fun computePhaseLockedThrottleDelayMs_alignsMultipleBlocksToShared1SecondBoundary() {
        // Two blocks that emitted at different times within [1000..1500) align onto t=2000ms.
        val blockADelay = computePhaseLockedThrottleDelayMs(
            nowMs = 1_150L,
            lastEmitMs = 1_100L,
            intervalMs = 1_000L,
        )
        val blockBDelay = computePhaseLockedThrottleDelayMs(
            nowMs = 1_450L,
            lastEmitMs = 1_400L,
            intervalMs = 1_000L,
        )
        assertEquals(2_000L, 1_150L + blockADelay)
        assertEquals(2_000L, 1_450L + blockBDelay)

        // An emit very close to the boundary (1950ms) skips 2000ms (< 500ms away) and targets 3000ms.
        val nearBoundaryDelay = computePhaseLockedThrottleDelayMs(
            nowMs = 1_960L,
            lastEmitMs = 1_950L,
            intervalMs = 1_000L,
        )
        assertEquals(3_000L, 1_960L + nearBoundaryDelay)

        // Steady state: emitted at 2000ms, update at 2050ms -> waits 950ms until 3000ms.
        assertEquals(
            950L,
            computePhaseLockedThrottleDelayMs(
                nowMs = 2_050L,
                lastEmitMs = 2_000L,
                intervalMs = 1_000L,
            ),
        )
    }

    @Test
    fun throttlePhaseLockedLatest_coalescesBurstAndDeliversLatestValueAt1Fps() = runBlocking {
        var fakeNowMs = 1_000L
        val source = MutableStateFlow<Float?>(0f)
        val emitted = mutableListOf<Pair<Long, Float?>>()
        var pendingResume: (() -> Unit)? = null

        val collectorJob = launch {
            source.throttlePhaseLockedLatest(
                intervalMs = CUSTOM_WIDGET_HIGH_FREQ_CAN_INTERVAL_MS,
                nowMs = { fakeNowMs },
                delayFn = { waitMs ->
                    kotlinx.coroutines.suspendCancellableCoroutine<Unit> { cont ->
                        pendingResume = {
                            fakeNowMs += waitMs
                            cont.resumeWith(Result.success(Unit))
                        }
                    }
                },
            ).collect { value ->
                emitted += fakeNowMs to value
            }
        }

        // Initial value emitted immediately at t=1000ms.
        kotlinx.coroutines.yield()
        assertEquals(listOf(1_000L to 0f), emitted)

        // Burst of 20 updates inside the same second (t=1050ms..1900ms) -> coalesced.
        fakeNowMs = 1_050L
        source.value = 10f
        kotlinx.coroutines.yield()
        assertEquals(1, emitted.size)
        for (speed in 11..42) {
            source.value = speed.toFloat()
        }
        kotlinx.coroutines.yield()
        assertEquals(1, emitted.size)

        // Release the 1-second boundary wait -> delivers the latest value (42f) at t=2000ms.
        pendingResume?.invoke()
        pendingResume = null
        kotlinx.coroutines.yield()
        assertEquals(listOf(1_000L to 0f, 2_000L to 42f), emitted)

        // No further changes -> no new wait scheduled.
        assertEquals(null, pendingResume)

        collectorJob.cancel()
    }
}
