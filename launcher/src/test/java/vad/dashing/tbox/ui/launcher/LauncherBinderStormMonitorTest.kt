package vad.dashing.tbox.ui.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LauncherBinderStormMonitorTest {

    @Test
    fun tracker_staysSilentBelowThreshold() {
        val tracker = BurstRateTracker(windowMs = 1_000L, thresholdPerWindow = 10)
        for (i in 0 until 9) {
            assertNull(tracker.record("appwidget:1:ru.yandex.music", nowMs = i * 50L))
        }
        // Next window resets without emitting any report for the quiet window.
        assertNull(tracker.record("appwidget:1:ru.yandex.music", nowMs = 1_100L))
    }

    @Test
    fun tracker_reportsOnThresholdMilestonesAndWindowRollover() {
        val tracker = BurstRateTracker(windowMs = 1_000L, thresholdPerWindow = 10)
        for (i in 1..9) {
            assertNull(tracker.record("notif:ru.yandex.music", nowMs = i * 5L))
        }

        val atThreshold = tracker.record("notif:ru.yandex.music", nowMs = 50L)
        assertNotNull(atThreshold)
        assertEquals("notif:ru.yandex.music", atThreshold!!.key)
        assertEquals(10, atThreshold.countInWindow)
        assertFalse(atThreshold.windowCompleted)

        // Counts 11..99 stay quiet inside the same window.
        for (i in 11..99) {
            assertNull(tracker.record("notif:ru.yandex.music", nowMs = 50L + i))
        }

        val atHundred = tracker.record("notif:ru.yandex.music", nowMs = 200L)
        assertNotNull(atHundred)
        assertEquals(100, atHundred!!.countInWindow)
        assertFalse(atHundred.windowCompleted)

        // Additional calls before window rollover are summarized on rollover.
        for (i in 101..137) {
            assertNull(tracker.record("notif:ru.yandex.music", nowMs = 300L + i))
        }
        val onRollover = tracker.record("notif:ru.yandex.music", nowMs = 1_200L)
        assertNotNull(onRollover)
        assertEquals(137, onRollover!!.countInWindow)
        assertTrue(onRollover.windowCompleted)

        // Subsequent quiet traffic in the new window remains silent.
        assertNull(tracker.record("notif:ru.yandex.music", nowMs = 1_300L))
    }

    @Test
    fun tracker_evictsOldestKeyWhenMaxKeysReached() {
        val tracker = BurstRateTracker(windowMs = 1_000L, thresholdPerWindow = 2, maxKeys = 2)
        assertNull(tracker.record("k1", nowMs = 10L))
        assertNull(tracker.record("k2", nowMs = 20L))
        // Adding k3 evicts k1 (oldest lastSeenMs = 10).
        assertNull(tracker.record("k3", nowMs = 30L))
        // k2 is still tracked -> second call hits threshold=2.
        val k2Report = tracker.record("k2", nowMs = 40L)
        assertNotNull(k2Report)
        assertEquals(2, k2Report!!.countInWindow)
        // k1 was evicted -> starts fresh at count=1.
        assertNull(tracker.record("k1", nowMs = 50L))
    }
}
