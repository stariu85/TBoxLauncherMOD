package vad.dashing.tbox.ui.launcher

import android.os.Build
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LauncherVirtualRoadSurfaceTest {

    @Test
    fun shouldUseRoadSurfaceView_requiresFlagAndApi26OrHigher() {
        assertFalse(shouldUseRoadSurfaceView(useSurfaceView = false, sdkInt = Build.VERSION_CODES.P))
        assertFalse(shouldUseRoadSurfaceView(useSurfaceView = true, sdkInt = Build.VERSION_CODES.N_MR1))
        assertTrue(shouldUseRoadSurfaceView(useSurfaceView = true, sdkInt = Build.VERSION_CODES.O))
        assertTrue(shouldUseRoadSurfaceView(useSurfaceView = true, sdkInt = Build.VERSION_CODES.P))
    }

    @Test
    fun shouldClearRoadSurfaceBeforeDraw_clearsForRoundedCornersOrTranslucentFallback() {
        // Classic opaque rectangular mode does not need transparent clear.
        assertFalse(
            shouldClearRoadSurfaceBeforeDraw(
                cornerRadiusPx = 0f,
                floatingUiEnabled = false,
                hasBlurBitmap = false,
                backdropAlpha = 0f,
            ),
        )
        // Rounded floating card must clear the 4 outer corner triangles to transparent.
        assertTrue(
            shouldClearRoadSurfaceBeforeDraw(
                cornerRadiusPx = 24f,
                floatingUiEnabled = true,
                hasBlurBitmap = true,
                backdropAlpha = 1f,
            ),
        )
        // Floating rectangular card with opaque pre-tinted blur bitmap does not need clear.
        assertFalse(
            shouldClearRoadSurfaceBeforeDraw(
                cornerRadiusPx = 0f,
                floatingUiEnabled = true,
                hasBlurBitmap = true,
                backdropAlpha = 1f,
            ),
        )
        // Floating rectangular card without blur bitmap draws semi-transparent tint, so it must clear.
        assertTrue(
            shouldClearRoadSurfaceBeforeDraw(
                cornerRadiusPx = 0f,
                floatingUiEnabled = true,
                hasBlurBitmap = false,
                backdropAlpha = 0.8f,
            ),
        )
    }

    @Test
    fun shouldTickVirtualRoad_staysIdleWhenHiddenInParkEvenWithWeatherOrBsd() {
        assertFalse(
            shouldTickVirtualRoad(
                driveBlend = 0f,
                speedKmh = 80f,
                weatherActive = true,
                bsdPulseActive = true,
            ),
        )
        assertFalse(
            shouldTickVirtualRoad(
                driveBlend = 0.01f,
                speedKmh = 80f,
                weatherActive = true,
                bsdPulseActive = true,
            ),
        )
    }

    @Test
    fun shouldTickVirtualRoad_ticksOnlyWhenVisibleAndAnimating() {
        // Stationary in Drive with no weather and no BSD pulse -> 0 FPS.
        assertFalse(
            shouldTickVirtualRoad(
                driveBlend = 1f,
                speedKmh = 0f,
                weatherActive = false,
                bsdPulseActive = false,
            ),
        )
        // Moving in Drive -> 30 FPS.
        assertTrue(
            shouldTickVirtualRoad(
                driveBlend = 1f,
                speedKmh = 12f,
                weatherActive = false,
                bsdPulseActive = false,
            ),
        )
        // Stationary in Drive with snow/rain -> ticks for weather particles.
        assertTrue(
            shouldTickVirtualRoad(
                driveBlend = 1f,
                speedKmh = 0f,
                weatherActive = true,
                bsdPulseActive = false,
            ),
        )
        // Stationary in Drive with active BSD pulse -> ticks for BSD beam pulse.
        assertTrue(
            shouldTickVirtualRoad(
                driveBlend = 1f,
                speedKmh = 0f,
                weatherActive = false,
                bsdPulseActive = true,
            ),
        )
    }

    @Test
    fun computeVirtualRoadBsdPulse_matchesInactiveAndHalfPeriodBounds() {
        assertEquals(1f, computeVirtualRoadBsdPulse(bsdPulseActive = false, elapsedMs = 200f), 0.0001f)
        assertEquals(
            ROAD_BSD_PULSE_MIN,
            computeVirtualRoadBsdPulse(bsdPulseActive = true, elapsedMs = 0f),
            0.0001f,
        )
        assertEquals(
            ROAD_BSD_PULSE_MAX,
            computeVirtualRoadBsdPulse(bsdPulseActive = true, elapsedMs = ROAD_BSD_PULSE_DURATION_MS.toFloat()),
            0.0001f,
        )
        assertEquals(
            ROAD_BSD_PULSE_MIN,
            computeVirtualRoadBsdPulse(bsdPulseActive = true, elapsedMs = ROAD_BSD_PULSE_DURATION_MS * 2f),
            0.0001f,
        )
    }

    @Test
    fun advanceRoadPhase_wrapsCleanlyWithinDashSpacing() {
        val next = advanceRoadPhase(currentPhase = 60f, speedKmh = 100f, dtSec = 0.1f)
        assertEquals(6f, next, 0.001f)
    }

    @Test
    fun shouldSkipComposeLeftPanelBackdrop_requiresVisibleRoadAndPostedSurfaceFrame() {
        assertFalse(shouldSkipComposeLeftPanelBackdrop(effectiveRoadVisible = false, roadSurfaceReady = false))
        assertFalse(shouldSkipComposeLeftPanelBackdrop(effectiveRoadVisible = false, roadSurfaceReady = true))
        assertFalse(shouldSkipComposeLeftPanelBackdrop(effectiveRoadVisible = true, roadSurfaceReady = false))
        assertTrue(shouldSkipComposeLeftPanelBackdrop(effectiveRoadVisible = true, roadSurfaceReady = true))
    }

    @Test
    fun readLeftPanelBackdropRenderSignature_detectsAmbilightAndBoundsChanges() {
        val state = LauncherAmbilightUiState()
        val initial = readLeftPanelBackdropRenderSignature(state)
        assertEquals(initial, readLeftPanelBackdropRenderSignature(state))

        state.floatingUiEnabledState.value = true
        val afterFloating = readLeftPanelBackdropRenderSignature(state)
        assertNotEquals(initial, afterFloating)

        state.floatingBackdropAlphaState.floatValue = 0.75f
        val afterAlpha = readLeftPanelBackdropRenderSignature(state)
        assertNotEquals(afterFloating, afterAlpha)

        state.leftCardBoundsState.value = Rect(12f, 60f, 412f, 700f)
        val afterBounds = readLeftPanelBackdropRenderSignature(state)
        assertNotEquals(afterAlpha, afterBounds)

        state.leftHorizonColorState.value = Color(0xFF334155)
        val afterHorizonColor = readLeftPanelBackdropRenderSignature(state)
        assertNotEquals(afterBounds, afterHorizonColor)

        state.blurRevisionState.intValue += 1
        val afterBlurRevision = readLeftPanelBackdropRenderSignature(state)
        assertNotEquals(afterHorizonColor, afterBlurRevision)

        // Floating mode ignores the unused classic edge colors, so changing them must not force
        // the floating left-panel SurfaceView to redraw.
        state.leftEdgeColorStates[2].value = Color(0xFF1E3A8A)
        assertEquals(afterBlurRevision, readLeftPanelBackdropRenderSignature(state))

        // Classic EDGE_GRADIENT mode tracks the left strip colors again.
        val classic = LauncherAmbilightUiState().apply {
            modeState.value = WallpaperAmbilightMode.EDGE_GRADIENT
        }
        val classicInitial = readLeftPanelBackdropRenderSignature(classic)
        classic.leftEdgeColorStates[2].value = Color(0xFF1E3A8A)
        assertNotEquals(classicInitial, readLeftPanelBackdropRenderSignature(classic))
    }
}
