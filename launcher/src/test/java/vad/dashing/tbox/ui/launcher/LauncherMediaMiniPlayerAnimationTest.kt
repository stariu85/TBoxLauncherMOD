package vad.dashing.tbox.ui.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LauncherMediaMiniPlayerAnimationTest {

    @Test
    fun rotationThrottle_skipsFramesBelow15FpsSharedClockInterval() {
        assertEquals(PDC_CLOCK_TICK_DIVISOR, ROTATING_PLAYER_NAME_CLOCK_TICK_DIVISOR)
        assertEquals(64_000_000L, ROTATING_PLAYER_NAME_FRAME_INTERVAL_NS)
        assertNull(advanceRotatingPlayerNameAngle(currentAngleDeg = 10f, deltaNs = 0L))
        assertNull(advanceRotatingPlayerNameAngle(currentAngleDeg = 10f, deltaNs = 16_666_666L))
        assertNull(advanceRotatingPlayerNameAngle(currentAngleDeg = 10f, deltaNs = 50_000_000L))
        assertNull(advanceRotatingPlayerNameAngle(currentAngleDeg = 10f, deltaNs = 63_999_999L))
    }

    @Test
    fun rotationThrottle_advancesAtConfiguredAngularSpeedAndWrapsAt360() {
        val next = advanceRotatingPlayerNameAngle(
            currentAngleDeg = 0f,
            deltaNs = ROTATING_PLAYER_NAME_FRAME_INTERVAL_NS, // 0.064 s (15 FPS)
        )
        assertNotNull(next)
        val expectedStep = 0.064f * (360f / 45f)
        assertEquals(expectedStep, next!!, 1e-4f)

        val wrapped = advanceRotatingPlayerNameAngle(
            currentAngleDeg = 359.7f,
            deltaNs = ROTATING_PLAYER_NAME_FRAME_INTERVAL_NS,
        )
        assertNotNull(wrapped)
        assertEquals((359.7f + expectedStep) % 360f, wrapped!!, 1e-4f)
    }

    @Test
    fun rotationThrottle_clampsLargeDeltaToAvoidJumpAfterPause() {
        val clamped = advanceRotatingPlayerNameAngle(
            currentAngleDeg = 42f,
            deltaNs = 5_000_000_000L, // 5 s pause spike
        )
        assertNotNull(clamped)
        val expected = 42f + ROTATING_PLAYER_NAME_MAX_DT_SEC * ROTATING_PLAYER_NAME_DEGREES_PER_SEC
        assertEquals(expected, clamped!!, 1e-4f)
    }

    @Test
    fun shouldRunMediaMarquee_requiresBothAnimationAllowedAndPlaying() {
        assertTrue(shouldRunMediaMarquee(animate = true, isPlaying = true))
        assertFalse(shouldRunMediaMarquee(animate = false, isPlaying = true))
        assertFalse(shouldRunMediaMarquee(animate = true, isPlaying = false))
        assertFalse(shouldRunMediaMarquee(animate = false, isPlaying = false))
    }

    @Test
    fun resolveMediaPlayerWidgetLayoutMode_mapsWideSquareAndVerticalGeometry() {
        // Default 3x2 widget sizes on desktop/shade remain STANDARD (ADAS look)
        assertEquals(MediaPlayerWidgetLayoutMode.STANDARD, resolveMediaPlayerWidgetLayoutMode(308f, 171f))
        assertEquals(MediaPlayerWidgetLayoutMode.STANDARD, resolveMediaPlayerWidgetLayoutMode(248f, 171f))
        assertEquals(MediaPlayerWidgetLayoutMode.STANDARD, resolveMediaPlayerWidgetLayoutMode(300f, 140f))

        // Square or near-square shapes switch to SQUARE (full-bleed cover art)
        assertEquals(MediaPlayerWidgetLayoutMode.SQUARE, resolveMediaPlayerWidgetLayoutMode(200f, 200f))
        assertEquals(MediaPlayerWidgetLayoutMode.SQUARE, resolveMediaPlayerWidgetLayoutMode(204f, 171f))
        assertEquals(MediaPlayerWidgetLayoutMode.SQUARE, resolveMediaPlayerWidgetLayoutMode(308f, 267f))
        assertEquals(MediaPlayerWidgetLayoutMode.SQUARE, resolveMediaPlayerWidgetLayoutMode(248f, 267f))

        // Tall vertical shapes switch to VERTICAL (top full-width cover with 8dp margins, text below)
        assertEquals(MediaPlayerWidgetLayoutMode.VERTICAL, resolveMediaPlayerWidgetLayoutMode(204f, 267f))
        assertEquals(MediaPlayerWidgetLayoutMode.VERTICAL, resolveMediaPlayerWidgetLayoutMode(308f, 363f))
        assertEquals(MediaPlayerWidgetLayoutMode.VERTICAL, resolveMediaPlayerWidgetLayoutMode(140f, 300f))

        // Degenerate dimensions safely fall back to STANDARD
        assertEquals(MediaPlayerWidgetLayoutMode.STANDARD, resolveMediaPlayerWidgetLayoutMode(0f, 200f))
        assertEquals(MediaPlayerWidgetLayoutMode.STANDARD, resolveMediaPlayerWidgetLayoutMode(Float.NaN, 200f))
    }

    @Test
    fun shouldApplyInternalMediaCardSurface_disabledWhenExternalCardSurfaceIsUsed() {
        assertTrue(shouldApplyInternalMediaCardSurface(useExternalCardSurface = false))
        assertFalse(shouldApplyInternalMediaCardSurface(useExternalCardSurface = true))
    }

    @Test
    fun shouldAnimateDesktopMediaPlayerWidget_requiresActivePageAndNonEditAndRightPanelAllowed() {
        assertTrue(
            shouldAnimateDesktopMediaPlayerWidget(
                isDragOrEditMode = false,
                isPageActive = true,
                rightPanelShouldAnimate = true,
            ),
        )
        assertFalse(
            shouldAnimateDesktopMediaPlayerWidget(
                isDragOrEditMode = true,
                isPageActive = true,
                rightPanelShouldAnimate = true,
            ),
        )
        assertFalse(
            shouldAnimateDesktopMediaPlayerWidget(
                isDragOrEditMode = false,
                isPageActive = false,
                rightPanelShouldAnimate = true,
            ),
        )
        assertFalse(
            shouldAnimateDesktopMediaPlayerWidget(
                isDragOrEditMode = false,
                isPageActive = true,
                rightPanelShouldAnimate = false,
            ),
        )
    }

    @Test
    fun mediaMarqueeTickDivisor_runsAt15FpsOnSharedClock() {
        assertEquals(PDC_CLOCK_TICK_DIVISOR, MEDIA_MARQUEE_TICK_DIVISOR)
        assertEquals(2, MEDIA_MARQUEE_TICK_DIVISOR)
    }
}
