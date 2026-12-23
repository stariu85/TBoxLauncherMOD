package vad.dashing.tbox.ui.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LauncherVdPauseControllerTest {

    @Test
    fun tracker_ignoresDefaultAndNegativeDisplayIds() {
        val tracker = VdPauseStateTracker()

        assertFalse(tracker.addReason(0, VdPauseReason.HIDDEN))
        assertFalse(tracker.addReason(-1, VdPauseReason.AVM))
        assertFalse(tracker.shouldStayPaused(0))
        assertFalse(tracker.shouldStayPaused(-1))
        assertTrue(tracker.pausedDisplayIds().isEmpty())
    }

    @Test
    fun tracker_avmResumeOnlyResumesOnScreenDisplaysAndKeepsHiddenDisplaysPaused() {
        val tracker = VdPauseStateTracker()

        // Off-screen background display 5 is paused when hidden
        assertTrue(tracker.addReason(5, VdPauseReason.HIDDEN))
        // On-screen display 2 is paused when 360 AVM starts
        assertTrue(tracker.addReason(2, VdPauseReason.AVM))
        // Adding a second reason on display 5 must not trigger a duplicate launch
        assertFalse(tracker.addReason(5, VdPauseReason.AVM))

        assertTrue(tracker.shouldStayPaused(2))
        assertTrue(tracker.shouldStayPaused(5))
        assertEquals(setOf(2, 5), tracker.pausedDisplayIds(VdPauseReason.AVM))
        assertEquals(setOf(5), tracker.pausedDisplayIds(VdPauseReason.HIDDEN))

        // Exiting 360 AVM releases only display 2; display 5 remains paused (HIDDEN)
        val resumedOnAvmExit = tracker.removeAllForReason(VdPauseReason.AVM)
        assertEquals(setOf(2), resumedOnAvmExit)
        assertFalse(tracker.shouldStayPaused(2))
        assertTrue(tracker.shouldStayPaused(5))
        assertTrue(tracker.isPausedForReason(5, VdPauseReason.HIDDEN))
        assertFalse(tracker.isPausedForReason(5, VdPauseReason.AVM))
    }

    @Test
    fun tracker_reopeningHiddenDisplayClearsAllReasonsImmediately() {
        val tracker = VdPauseStateTracker()

        assertTrue(tracker.addReason(3, VdPauseReason.HIDDEN))
        assertFalse(tracker.addReason(3, VdPauseReason.AVM))
        assertTrue(tracker.shouldStayPaused(3))

        // Re-opening display 3 passes reason = null to clear every pause reason immediately
        assertTrue(tracker.removeReason(3, reason = null))
        assertFalse(tracker.shouldStayPaused(3))
        assertFalse(tracker.removeReason(3, reason = null))
    }

    @Test
    fun tracker_clearDisplayAndClearAllDropState() {
        val tracker = VdPauseStateTracker()
        tracker.addReason(2, VdPauseReason.AVM)
        tracker.addReason(4, VdPauseReason.HIDDEN)

        assertTrue(tracker.clearDisplay(2))
        assertFalse(tracker.shouldStayPaused(2))
        assertTrue(tracker.shouldStayPaused(4))

        assertEquals(setOf(4), tracker.clearAll())
        assertTrue(tracker.pausedDisplayIds().isEmpty())
    }

    @Test
    fun tracker_screenOffPauseAndResumePreservesHiddenAndAvmReasons() {
        val tracker = VdPauseStateTracker()

        assertTrue(tracker.addReason(5, VdPauseReason.HIDDEN))
        assertTrue(tracker.addReason(2, VdPauseReason.SCREEN_OFF))
        assertFalse(tracker.addReason(5, VdPauseReason.SCREEN_OFF))
        assertTrue(tracker.addReason(3, VdPauseReason.AVM))
        assertFalse(tracker.addReason(3, VdPauseReason.SCREEN_OFF))

        val resumedAfterScreenOff = tracker.removeAllForReason(VdPauseReason.SCREEN_OFF)
        assertEquals(setOf(2), resumedAfterScreenOff)
        assertFalse(tracker.shouldStayPaused(2))
        assertTrue(tracker.shouldStayPaused(3))
        assertTrue(tracker.shouldStayPaused(5))
        assertTrue(tracker.isPausedForReason(3, VdPauseReason.AVM))
        assertTrue(tracker.isPausedForReason(5, VdPauseReason.HIDDEN))
    }

    @Test
    @Suppress("DEPRECATION")
    fun pauseActivityWindowFlags_disableFocusAndTouchOnSecondaryDisplays() {
        val flags = vdPauseActivityWindowFlags()
        assertTrue((flags and android.view.WindowManager.LayoutParams.FLAG_FULLSCREEN) != 0)
        assertTrue((flags and android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE) != 0)
        assertTrue((flags and android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE) != 0)
    }

    @Test
    fun tintOverlayArgb_clampsAlphaAndCompositesWhiteFrostOverBaseColor() {
        val darkOverlay = computeVdPauseTintOverlayArgb(
            baseColorArgb = 0xFF1A1C22.toInt(),
            isDarkTheme = true,
            targetSurfaceAlpha = FLOATING_GLASS_SURFACE_ALPHA,
        )
        val darkAlpha = (darkOverlay ushr 24) and 0xFF
        val darkRed = (darkOverlay ushr 16) and 0xFF
        // Dark frost adds a subtle white veil over #1A1C22 while keeping alpha in translucent range.
        assertTrue(darkAlpha in 150..230)
        assertTrue(darkRed > 0x1A)

        val lightMinOverlay = computeVdPauseTintOverlayArgb(
            baseColorArgb = 0xFFFFFFFF.toInt(),
            isDarkTheme = false,
            targetSurfaceAlpha = 0.0f, // clamped to 0.10f
        )
        val lightMinAlpha = (lightMinOverlay ushr 24) and 0xFF
        assertTrue(lightMinAlpha in 25..40)
        assertEquals(0xFF, (lightMinOverlay ushr 16) and 0xFF)
    }

    @Test
    fun tracker_overlayCoveredStacksIndependentlyWithMainVdAndPageHidden() {
        val tracker = VdPauseStateTracker()

        // ProgramWindow is visible, then settings/shade overlay opens.
        assertTrue(tracker.addReason(5, VdPauseReason.OVERLAY_COVERED))
        assertTrue(tracker.shouldStayPaused(5))

        // Main VD also opens underneath settings -> already paused, no second launch.
        assertFalse(tracker.addReason(5, VdPauseReason.MAIN_VD_VISIBLE))

        // Closing settings removes OVERLAY_COVERED but keeps MAIN_VD_VISIBLE paused.
        assertFalse(tracker.removeReason(5, VdPauseReason.OVERLAY_COVERED))
        assertTrue(tracker.shouldStayPaused(5))
        assertTrue(tracker.isPausedForReason(5, VdPauseReason.MAIN_VD_VISIBLE))

        // Returning to desktop clears MAIN_VD_VISIBLE and resumes the ProgramWindow.
        assertTrue(tracker.removeReason(5, VdPauseReason.MAIN_VD_VISIBLE))
        assertFalse(tracker.shouldStayPaused(5))
    }
}
