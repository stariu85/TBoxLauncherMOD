package vad.dashing.tbox.ui.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LauncherEmergencyRestartTest {

    @Test
    fun constants_matchExpectedThresholds() {
        assertEquals(3_000L, FLOATING_HOME_RESTART_HOLD_MS)
        assertEquals(3, EDGE_HOME_RESTART_SWIPE_COUNT)
        assertEquals(2_000L, EDGE_HOME_RESTART_WINDOW_MS)
    }

    @Test
    fun isEdgeHomeRestartSide_allowsOnlyLeftRightAndBottom() {
        assertTrue(isEdgeHomeRestartSide(EDGE_GESTURE_SIDE_LEFT))
        assertTrue(isEdgeHomeRestartSide(EDGE_GESTURE_SIDE_RIGHT))
        assertTrue(isEdgeHomeRestartSide(EDGE_GESTURE_SIDE_BOTTOM))
        assertFalse(isEdgeHomeRestartSide(EDGE_GESTURE_SIDE_TOP))
        assertFalse(isEdgeHomeRestartSide(0))
        assertFalse(isEdgeHomeRestartSide(99))
    }

    @Test
    fun recordSwipe_triggersOnThirdSwipeWithinWindowAndClearsQueue() {
        val tracker = EdgeHomeSwipeRestartTracker()

        assertFalse(tracker.recordSwipe(EDGE_GESTURE_SIDE_BOTTOM, nowMs = 1_000L))
        assertFalse(tracker.recordSwipe(EDGE_GESTURE_SIDE_BOTTOM, nowMs = 1_800L))
        assertTrue(tracker.recordSwipe(EDGE_GESTURE_SIDE_BOTTOM, nowMs = 3_000L))

        // Queue cleared after trigger: next two swipes do not immediately trigger again.
        assertFalse(tracker.recordSwipe(EDGE_GESTURE_SIDE_BOTTOM, nowMs = 3_200L))
        assertFalse(tracker.recordSwipe(EDGE_GESTURE_SIDE_BOTTOM, nowMs = 3_400L))
        assertTrue(tracker.recordSwipe(EDGE_GESTURE_SIDE_BOTTOM, nowMs = 3_600L))
    }

    @Test
    fun recordSwipe_slidesWindowWhenOldSwipeExpires() {
        val tracker = EdgeHomeSwipeRestartTracker()

        assertFalse(tracker.recordSwipe(EDGE_GESTURE_SIDE_LEFT, nowMs = 0L))
        assertFalse(tracker.recordSwipe(EDGE_GESTURE_SIDE_LEFT, nowMs = 1_000L))
        // 0L expired (> 2000ms ago relative to 2100L)
        assertFalse(tracker.recordSwipe(EDGE_GESTURE_SIDE_LEFT, nowMs = 2_100L))
        // Now 1000L, 2100L, 2900L all fall within 2000ms window
        assertTrue(tracker.recordSwipe(EDGE_GESTURE_SIDE_LEFT, nowMs = 2_900L))
    }

    @Test
    fun recordSwipe_tracksEdgesIndependently() {
        val tracker = EdgeHomeSwipeRestartTracker()

        assertFalse(tracker.recordSwipe(EDGE_GESTURE_SIDE_LEFT, nowMs = 100L))
        assertFalse(tracker.recordSwipe(EDGE_GESTURE_SIDE_RIGHT, nowMs = 200L))
        assertFalse(tracker.recordSwipe(EDGE_GESTURE_SIDE_BOTTOM, nowMs = 300L))
        assertFalse(tracker.recordSwipe(EDGE_GESTURE_SIDE_LEFT, nowMs = 400L))
        assertFalse(tracker.recordSwipe(EDGE_GESTURE_SIDE_RIGHT, nowMs = 500L))
        assertTrue(tracker.recordSwipe(EDGE_GESTURE_SIDE_LEFT, nowMs = 600L))
    }

    @Test
    fun recordSwipe_resetsOnClockRollbackAndExplicitReset() {
        val tracker = EdgeHomeSwipeRestartTracker()

        assertFalse(tracker.recordSwipe(EDGE_GESTURE_SIDE_RIGHT, nowMs = 5_000L))
        assertFalse(tracker.recordSwipe(EDGE_GESTURE_SIDE_RIGHT, nowMs = 5_500L))
        // Clock went backwards -> resets previous entries for this side
        assertFalse(tracker.recordSwipe(EDGE_GESTURE_SIDE_RIGHT, nowMs = 4_000L))
        assertFalse(tracker.recordSwipe(EDGE_GESTURE_SIDE_RIGHT, nowMs = 4_500L))
        tracker.reset(EDGE_GESTURE_SIDE_RIGHT)
        assertFalse(tracker.recordSwipe(EDGE_GESTURE_SIDE_RIGHT, nowMs = 4_700L))
        assertFalse(tracker.recordSwipe(EDGE_GESTURE_SIDE_RIGHT, nowMs = 4_800L))
        assertTrue(tracker.recordSwipe(EDGE_GESTURE_SIDE_RIGHT, nowMs = 4_900L))
    }
}
