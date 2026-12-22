package vad.dashing.tbox.ui.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LauncherAppWidgetThrottleTest {

    @Test
    fun policy_defersWhileDetachedAndAppliesFirstAttachedImmediately() {
        val policy = AppWidgetUpdateThrottlePolicy(
            normalMinIntervalMs = 250L,
            stormMinIntervalMs = 600L,
            stormWindowMs = 1_000L,
            stormThresholdPerWindow = 8,
        )

        assertEquals(
            AppWidgetUpdateDecision.DeferUntilAttached,
            policy.decide(nowMs = 100L, isAttached = false),
        )
        assertEquals(
            AppWidgetUpdateDecision.ApplyNow,
            policy.decide(nowMs = 120L, isAttached = true),
        )
    }

    @Test
    fun policy_throttlesRapidUpdatesWithNormalIntervalThenAppliesAfterInterval() {
        val policy = AppWidgetUpdateThrottlePolicy(
            normalMinIntervalMs = 250L,
            stormMinIntervalMs = 600L,
            stormWindowMs = 1_000L,
            stormThresholdPerWindow = 8,
        )

        assertEquals(
            AppWidgetUpdateDecision.ApplyNow,
            policy.decide(nowMs = 1_000L, isAttached = true),
        )
        assertEquals(
            AppWidgetUpdateDecision.Delay(170L),
            policy.decide(nowMs = 1_080L, isAttached = true),
        )
        assertEquals(
            AppWidgetUpdateDecision.ApplyNow,
            policy.decide(nowMs = 1_250L, isAttached = true),
        )
    }

    @Test
    fun policy_widensIntervalToStormIntervalDuringBurstAndRecoversAfterQuietWindow() {
        val policy = AppWidgetUpdateThrottlePolicy(
            normalMinIntervalMs = 250L,
            stormMinIntervalMs = 600L,
            stormWindowMs = 1_000L,
            stormThresholdPerWindow = 8,
        )

        assertEquals(
            AppWidgetUpdateDecision.ApplyNow,
            policy.decide(nowMs = 1_000L, isAttached = true),
        )
        // Updates 2..7 stay within normal interval (250ms).
        for (i in 2..7) {
            val decision = policy.decide(nowMs = 1_000L + i * 20L, isAttached = true)
            assertTrue(decision is AppWidgetUpdateDecision.Delay)
        }

        // Update 8 crosses storm threshold -> interval widens to 600ms from lastApplied (1000ms).
        assertEquals(
            AppWidgetUpdateDecision.Delay(400L),
            policy.decide(nowMs = 1_200L, isAttached = true),
        )
        // Even after 300ms (>250ms normal), storm interval still delays until 600ms.
        assertEquals(
            AppWidgetUpdateDecision.Delay(300L),
            policy.decide(nowMs = 1_300L, isAttached = true),
        )
        // Flushing at 1_600ms marks applied.
        policy.markApplied(1_600L)

        // Next window (>1000ms after windowStart=1000) resets burst counter back to normal interval.
        assertEquals(
            AppWidgetUpdateDecision.ApplyNow,
            policy.decide(nowMs = 2_100L, isAttached = true),
        )
        assertEquals(
            AppWidgetUpdateDecision.Delay(150L),
            policy.decide(nowMs = 2_200L, isAttached = true),
        )
    }
}
