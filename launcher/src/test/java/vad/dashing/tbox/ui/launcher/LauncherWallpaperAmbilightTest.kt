package vad.dashing.tbox.ui.launcher

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class LauncherWallpaperAmbilightTest {

    @Test
    fun modeFromCodeMapsValidAndFallbackValues() {
        assertEquals(WallpaperAmbilightMode.OFF, WallpaperAmbilightMode.fromCode(0))
        assertEquals(WallpaperAmbilightMode.EDGE_GRADIENT, WallpaperAmbilightMode.fromCode(1))
        // Legacy blurred mode code (2) gracefully migrates to EDGE_GRADIENT
        assertEquals(WallpaperAmbilightMode.EDGE_GRADIENT, WallpaperAmbilightMode.fromCode(2))
        assertEquals(WallpaperAmbilightMode.OFF, WallpaperAmbilightMode.fromCode(-1))
        assertEquals(WallpaperAmbilightMode.OFF, WallpaperAmbilightMode.fromCode(99))
    }

    @Test
    fun shouldShowWallpaperAmbilightAlwaysTurnsOffWhenAnyAppIsOpen() {
        // Off mode stays off
        assertFalse(
            shouldShowWallpaperAmbilight(
                mode = WallpaperAmbilightMode.OFF,
                isActivityStarted = true,
                hiddenForExternalApp = false,
                activeAppPackage = null,
                isActiveAppFullscreen = false,
                isWindowFocused = true,
            ),
        )

        // Embedded / desktop / full-width app turns Ambilight off
        assertFalse(
            shouldShowWallpaperAmbilight(
                mode = WallpaperAmbilightMode.EDGE_GRADIENT,
                isActivityStarted = true,
                hiddenForExternalApp = false,
                activeAppPackage = "ru.yandex.yandexnavi",
                isActiveAppFullscreen = false,
                isWindowFocused = false,
            ),
        )

        // Fullscreen app (hiddenForExternalApp) turns Ambilight off
        assertFalse(
            shouldShowWallpaperAmbilight(
                mode = WallpaperAmbilightMode.BLURRED_WALLPAPER,
                isActivityStarted = true,
                hiddenForExternalApp = true,
                activeAppPackage = null,
                isActiveAppFullscreen = false,
                isWindowFocused = false,
            ),
        )

        // Activity stopped by an external fullscreen app turns Ambilight off
        assertFalse(
            shouldShowWallpaperAmbilight(
                mode = WallpaperAmbilightMode.EDGE_GRADIENT,
                isActivityStarted = false,
                hiddenForExternalApp = false,
                activeAppPackage = null,
                isActiveAppFullscreen = false,
                isWindowFocused = false,
            ),
        )

        // Returning to Home from fullscreen app recovers Ambilight when focused and started
        assertTrue(
            shouldShowWallpaperAmbilight(
                mode = WallpaperAmbilightMode.BLURRED_WALLPAPER,
                isActivityStarted = true,
                hiddenForExternalApp = false,
                activeAppPackage = "com.example.video",
                isActiveAppFullscreen = true,
                isWindowFocused = true,
            ),
        )

        // Clean Home desktop turns Ambilight on
        assertTrue(
            shouldShowWallpaperAmbilight(
                mode = WallpaperAmbilightMode.BLURRED_WALLPAPER,
                isActivityStarted = true,
                hiddenForExternalApp = false,
                activeAppPackage = null,
                isActiveAppFullscreen = false,
                isWindowFocused = true,
            ),
        )

        // Visible Virtual Display keeps Ambilight off even when launcher has focus and tracker is null
        assertFalse(
            shouldShowWallpaperAmbilight(
                mode = WallpaperAmbilightMode.EDGE_GRADIENT,
                isActivityStarted = true,
                hiddenForExternalApp = false,
                hasVisibleVirtualDisplays = true,
                activeAppPackage = null,
                isActiveAppFullscreen = false,
                isWindowFocused = true,
            ),
        )
    }

    @Test
    fun visibleCropRectRespectsScaleModes() {
        val fillBounds = computeVisibleWallpaperCropRect(200, 100, 1.0f, WallpaperScaleMode.FILL_BOUNDS)
        assertEquals(WallpaperCropRect(0, 0, 200, 100), fillBounds)

        val fillHeight = computeVisibleWallpaperCropRect(200, 100, 1.0f, WallpaperScaleMode.FILL_HEIGHT)
        assertEquals(WallpaperCropRect(50, 0, 100, 100), fillHeight)

        val fillWidth = computeVisibleWallpaperCropRect(100, 200, 2.0f, WallpaperScaleMode.FILL_WIDTH)
        assertEquals(WallpaperCropRect(0, 75, 100, 50), fillWidth)
    }

    @Test
    fun tuneAmbilightColorPreservesDarkShadowsAndKeepsBrightColorsVivid() {
        val pureWhite = 0xFFFFFFFF.toInt()
        val pureBlack = 0xFF000000.toInt()
        val darkNavyShadow = 0xFF08101C.toInt()
        val deepBlue = 0xFF0A2463.toInt()
        val brightSkyBlue = 0xFF4696DC.toInt()
        val brightCyan = 0xFF00FFFF.toInt()

        val darkFromWhite = tuneAmbilightColorForTheme(pureWhite, isDarkTheme = true)
        assertTrue("Dark theme tint should keep white icons readable", darkFromWhite.red < 0.45f)

        // Near-black tinted shadow (#08101C) must STAY dark in dark theme, never inflated to bright blue
        val darkShadow = tuneAmbilightColorForTheme(darkNavyShadow, isDarkTheme = true)
        assertTrue("Dark shadow must stay dark in dark theme (got $darkShadow)", darkShadow.blue < 0.16f && darkShadow.red < 0.10f)

        // Deep saturated blue in dark theme should still be visibly blue
        val darkBlue = tuneAmbilightColorForTheme(deepBlue, isDarkTheme = true)
        assertTrue("Dark theme saturated blue should be visibly illuminated", darkBlue.blue > 0.35f)

        // Bright sky blue should glow vividly and be much brighter than dark shadow
        val darkSky = tuneAmbilightColorForTheme(brightSkyBlue, isDarkTheme = true)
        assertTrue("Bright sky should glow vividly in dark theme", darkSky.blue > 0.60f && darkSky.blue > darkShadow.blue * 3f)

        // Pure black in light theme must NEVER darken light panels (#E5E7EB ~ 0.90)
        val lightFromBlack = tuneAmbilightColorForTheme(pureBlack, isDarkTheme = false)
        assertTrue("Light theme black edge must stay bright neutral", lightFromBlack.red >= 0.88f)
        assertTrue("Light theme black edge must stay bright neutral", lightFromBlack.green >= 0.88f)
        assertTrue("Light theme black edge must stay bright neutral", lightFromBlack.blue >= 0.88f)

        // Colorful accents in light theme should be clearly vivid (strong chroma separation, not washed-out white)
        val lightCyan = tuneAmbilightColorForTheme(brightCyan, isDarkTheme = false)
        assertTrue("Light theme cyan should have vivid saturation", (lightCyan.blue - lightCyan.red) > 0.40f)
        assertTrue("Light theme cyan should stay bright enough for dark icons", lightCyan.green > 0.75f)

        val darkCyan = tuneAmbilightColorForTheme(brightCyan, isDarkTheme = true)
        assertTrue("Hue should be preserved", darkCyan.blue > darkCyan.red * 2f)
        assertTrue("Hue should be preserved", darkCyan.green > darkCyan.red * 2f)
    }

    @Test
    fun toneMapBlurredStripPreventsDarkeningInLightThemeAndLiftsColorInDarkTheme() {
        val lightPixels = intArrayOf(0xFF000000.toInt(), 0xFF102030.toInt())
        toneMapBlurredStripForThemeInPlace(lightPixels, isDarkTheme = false)
        val blackMappedR = (lightPixels[0] ushr 16) and 0xFF
        val blackMappedG = (lightPixels[0] ushr 8) and 0xFF
        val blackMappedB = lightPixels[0] and 0xFF
        assertTrue("Black pixel in light blurred strip must not darken panels", blackMappedR >= 220)
        assertTrue("Black pixel in light blurred strip must not darken panels", blackMappedG >= 220)
        assertTrue("Black pixel in light blurred strip must not darken panels", blackMappedB >= 220)

        val darkPixels = intArrayOf(0xFF08101C.toInt(), 0xFF0A2463.toInt())
        toneMapBlurredStripForThemeInPlace(darkPixels, isDarkTheme = true)
        val shadowBlue = darkPixels[0] and 0xFF
        val liftedBlue = darkPixels[1] and 0xFF
        assertTrue("Dark shadow pixel in dark blurred strip should remain dark", shadowBlue < 45)
        assertTrue("Saturated deep blue in dark blurred strip should glow visibly", liftedBlue >= 80)
    }

    @Test
    fun sampleEdgeSegmentColorsStaysLocalizedAndIgnoresCenterColor() {
        val w = 48
        val h = 32
        // Bright yellow center should NEVER bleed into red top, green bottom, or blue left edges
        val pixels = IntArray(w * h) { 0xFFFFFF00.toInt() }
        for (y in 0 until 5) {
            for (x in 0 until w) pixels[y * w + x] = if (x < w / 2) 0xFFE53935.toInt() else 0xFF1E88E5.toInt()
        }
        for (y in (h - 5) until h) {
            for (x in 0 until w) pixels[y * w + x] = 0xFF43A047.toInt()
        }
        for (y in 5 until (h - 5)) {
            for (x in 0 until 8) pixels[y * w + x] = 0xFF8E24AA.toInt()
        }

        val top = sampleEdgeSegmentColors(pixels, w, h, AmbilightEdge.TOP, segmentCount = 6, isDarkTheme = true)
        val bottom = sampleEdgeSegmentColors(pixels, w, h, AmbilightEdge.BOTTOM, segmentCount = 6, isDarkTheme = true)
        val left = sampleEdgeSegmentColors(pixels, w, h, AmbilightEdge.LEFT, segmentCount = 6, isDarkTheme = true)

        assertEquals(6, top.size)
        // Top bar must show red on the left half and blue on the right half (localized gradient)
        assertTrue("Top-left segment should be red-dominant", top[0].red > top[0].blue * 1.8f && top[0].red > top[0].green * 1.5f)
        assertTrue("Top-right segment should be blue-dominant", top[5].blue > top[5].red * 1.8f && top[5].blue > top[5].green * 1.5f)
        assertTrue("Bottom center should stay green, not yellow center", bottom[3].green > bottom[3].red * 1.5f)
        assertTrue("Left middle should stay purple, not yellow center", left[3].blue > left[3].green * 1.5f && left[3].red > left[3].green * 1.3f)
    }

    @Test
    fun sampleEdgeSegmentColorsRespectsBlackBorderRegionsWithoutPullingInnerColors() {
        val w = 48
        val h = 32
        // Outer 15% border is pure black while inner area is bright cyan/orange
        val pixels = IntArray(w * h) { 0xFF000000.toInt() }
        for (y in 5 until 10) {
            for (x in 0 until w) pixels[y * w + x] = 0xFF00D8FF.toInt()
        }
        for (y in (h - 10) until (h - 5)) {
            for (x in 0 until w) pixels[y * w + x] = 0xFFFF6D00.toInt()
        }

        val topDark = sampleEdgeSegmentColors(pixels, w, h, AmbilightEdge.TOP, segmentCount = 3, isDarkTheme = true)
        val bottomDark = sampleEdgeSegmentColors(pixels, w, h, AmbilightEdge.BOTTOM, segmentCount = 3, isDarkTheme = true)

        assertTrue("Black top edge must stay dark neutral, not pull inner cyan", topDark[1].blue < 0.20f && topDark[1].red < 0.20f)
        assertTrue("Black bottom edge must stay dark neutral, not pull inner orange", bottomDark[1].red < 0.20f && bottomDark[1].green < 0.20f)
    }

    @Test
    fun boxBlurSmoothsSharpBoundaryAndPreservesOpaqueAlpha() {
        val w = 16
        val h = 16
        val pixels = IntArray(w * h) { idx ->
            val x = idx % w
            if (x < w / 2) 0xFFFF0000.toInt() else 0xFF0000FF.toInt()
        }
        boxBlurArgbInPlace(pixels, w, h, radius = 2, passes = 2)

        val midPixel = pixels[(h / 2) * w + (w / 2)]
        val alpha = (midPixel ushr 24) and 0xFF
        val red = (midPixel ushr 16) and 0xFF
        val blue = midPixel and 0xFF
        assertEquals(0xFF, alpha)
        assertTrue("Boundary pixel should contain blurred red", red > 40)
        assertTrue("Boundary pixel should contain blurred blue", blue > 40)
    }

    @Test
    fun mirroredEdgeStripProducesValidDimensionsAndSeamContinuity() {
        val w = 24
        val h = 16
        val pixels = IntArray(w * h) { idx ->
            val x = idx % w
            val y = idx / w
            if (y < 4) 0xFFFF0000.toInt() else if (x < 6) 0xFF0000FF.toInt() else 0xFF00FF00.toInt()
        }

        val (topPx, topW, topH) = createMirroredEdgeStripArgb(
            srcPixels = pixels,
            srcWidth = w,
            srcHeight = h,
            edge = AmbilightEdge.TOP,
            stripDepth = 8,
            leftPanelFraction = 0.25f,
        )
        assertTrue(topW > w)
        assertEquals(8, topH)
        assertEquals(topW * topH, topPx.size)
        val seamPixel = topPx[(topH - 1) * topW + (topW - 2)]
        val red = (seamPixel ushr 16) and 0xFF
        val green = (seamPixel ushr 8) and 0xFF
        assertTrue("Top strip seam should reflect red top edge", red > green)

        val (leftPx, leftW, leftH) = createMirroredEdgeStripArgb(
            srcPixels = pixels,
            srcWidth = w,
            srcHeight = h,
            edge = AmbilightEdge.LEFT,
            stripDepth = 8,
            leftPanelFraction = 0.25f,
        )
        assertEquals(8, leftW)
        assertEquals(h, leftH)
        assertEquals(leftW * leftH, leftPx.size)
    }

    @Test
    fun liveFrameHelpersFilterBlackBuffersAndBlendSmoothly() {
        val allBlack = IntArray(64) { 0xFF000000.toInt() }
        val allTransparent = IntArray(64) { 0x00000000 }
        val visibleBlue = IntArray(64) { 0xFF0088FF.toInt() }
        val visibleRed = IntArray(64) { 0xFFFF0000.toInt() }

        assertFalse(hasVisibleFrameContent(allBlack))
        assertFalse(hasVisibleFrameContent(allTransparent))
        assertTrue(hasVisibleFrameContent(visibleBlue))

        val blended = blendPixelBuffers(visibleRed, visibleBlue, blendFactor = 0.5f)
        val r = (blended[0] ushr 16) and 0xFF
        val b = blended[0] and 0xFF
        assertTrue("Blended red channel should be near half", r in 115..140)
        assertTrue("Blended blue channel should be near half", b in 115..140)
    }

    @Test
    fun liveBridgePublishesAndClearsBySourceKey() {
        LiveWallpaperAmbilightBridge.clear()
        val keyA = LiveWallpaperAmbilightBridge.buildSourceKey("/a.mp4", 1, true, WallpaperAmbilightMode.EDGE_GRADIENT)
        val keyB = LiveWallpaperAmbilightBridge.buildSourceKey("/b.mp4", 1, true, WallpaperAmbilightMode.EDGE_GRADIENT)
        val sample = WallpaperAmbilightData(
            topEdgeColors = listOf(Color.Cyan),
            bottomEdgeColors = listOf(Color.Blue),
            leftEdgeColors = listOf(Color.Magenta),
            leftAverageColor = Color.Magenta,
            leftHorizonColor = Color.Magenta,
        )

        assertTrue(LiveWallpaperAmbilightBridge.publish(keyA, sample))
        assertEquals(keyA, LiveWallpaperAmbilightBridge.liveEntryFlow.value?.sourceKey)

        // Tiny sub-threshold jitter (ΔRGB < 4) for the same source must be skipped
        val tinyChange = sample.copy(
            topEdgeColors = listOf(Color(red = 2f / 255f, green = 1f, blue = 1f, alpha = 1f)),
        )
        assertFalse(
            "Sub-threshold ΔRGB < 4 must be skipped",
            LiveWallpaperAmbilightBridge.publish(keyA, tinyChange),
        )
        assertEquals(sample, LiveWallpaperAmbilightBridge.liveEntryFlow.value?.data)

        // Meaningful change (ΔRGB >= 4) must be published
        val meaningfulChange = sample.copy(
            topEdgeColors = listOf(Color(red = 10f / 255f, green = 1f, blue = 1f, alpha = 1f)),
        )
        assertTrue(
            "Meaningful ΔRGB >= 4 must be published",
            LiveWallpaperAmbilightBridge.publish(keyA, meaningfulChange),
        )
        assertEquals(meaningfulChange, LiveWallpaperAmbilightBridge.liveEntryFlow.value?.data)

        // Clearing a different key must not clear keyA
        LiveWallpaperAmbilightBridge.clear(keyB)
        assertTrue(LiveWallpaperAmbilightBridge.hasEntryFor(keyA))
        assertFalse(LiveWallpaperAmbilightBridge.hasEntryFor(keyB))
        assertEquals(keyA, LiveWallpaperAmbilightBridge.liveEntryFlow.value?.sourceKey)

        // Clearing matching key clears entry
        LiveWallpaperAmbilightBridge.clear(keyA)
        assertFalse(LiveWallpaperAmbilightBridge.hasEntryFor(keyA))
        assertNull(LiveWallpaperAmbilightBridge.liveEntryFlow.value)
    }

    @Test
    fun pausedLiveAmbilightPublishesOnlyWhenPausedWithoutRealBridgeEntry() {
        assertFalse(
            "Disabled mode must never publish paused preview",
            shouldPublishPausedLiveAmbilight(
                ambilightMode = WallpaperAmbilightMode.OFF,
                pausedOrFailed = true,
                hasRealBridgeEntry = false,
            ),
        )
        assertFalse(
            "Active unpaused playback must use live sampler, not paused preview",
            shouldPublishPausedLiveAmbilight(
                ambilightMode = WallpaperAmbilightMode.BLURRED_WALLPAPER,
                pausedOrFailed = false,
                hasRealBridgeEntry = false,
            ),
        )
        assertFalse(
            "Existing real bridge entry for current theme must not be overwritten on pause",
            shouldPublishPausedLiveAmbilight(
                ambilightMode = WallpaperAmbilightMode.BLURRED_WALLPAPER,
                pausedOrFailed = true,
                hasRealBridgeEntry = true,
            ),
        )
        assertTrue(
            "Theme switch while paused (no bridge entry yet) must publish paused preview",
            shouldPublishPausedLiveAmbilight(
                ambilightMode = WallpaperAmbilightMode.BLURRED_WALLPAPER,
                pausedOrFailed = true,
                hasRealBridgeEntry = false,
            ),
        )
    }

    @Test
    fun syncedAnimatorInterpolatesOn15FpsClockAndUnregistersWhenSettled() {
        val clock = LauncherSynced30FpsClock()
        val uiState = LauncherAmbilightUiState()
        uiState.modeState.value = WallpaperAmbilightMode.EDGE_GRADIENT
        val animator = AmbilightSyncedAnimator(uiState)
        animator.attach(clock)
        animator.setShouldShow(true, durationMillis = 200)

        val redFrame = WallpaperAmbilightData(
            topEdgeColors = List(AMBILIGHT_EDGE_SEGMENTS) { Color.Red },
            bottomEdgeColors = List(AMBILIGHT_EDGE_SEGMENTS) { Color.Red },
            leftEdgeColors = List(AMBILIGHT_EDGE_SEGMENTS) { Color.Red },
            leftAverageColor = Color.Red,
            leftHorizonColor = Color.Red,
        )
        // First frame snaps colors immediately and starts alpha fade-in on the shared clock at 15 FPS
        animator.applyTargetData(redFrame, fallbackColor = Color.Black, durationMillis = 300)
        assertEquals(1f, uiState.topEdgeColorStates[0].value.red, 0.01f)
        assertTrue("Clock should be active while alpha fades in", clock.hasActiveListeners)
        assertEquals(
            "Ambilight listener should run at 15 FPS (tickDivisor = 2)",
            VIRTUAL_ROAD_FRAME_INTERVAL_NS * PDC_CLOCK_TICK_DIVISOR,
            clock.effectiveIntervalNs,
        )

        // Advance alpha to completion using realistic ~15 FPS steps (67 ms x 6 = 402 ms > 360 ms)
        var stillActive = true
        repeat(6) { stillActive = animator.step(67_000_000L) }
        assertFalse("Alpha should finish after ~402 ms", stillActive)
        assertEquals(1f, uiState.alphaState.floatValue, 0.01f)

        // Retarget to blue -> smoothly interpolates at midpoint and settles at end
        val blueFrame = WallpaperAmbilightData(
            topEdgeColors = List(AMBILIGHT_EDGE_SEGMENTS) { Color.Blue },
            bottomEdgeColors = List(AMBILIGHT_EDGE_SEGMENTS) { Color.Blue },
            leftEdgeColors = List(AMBILIGHT_EDGE_SEGMENTS) { Color.Blue },
            leftAverageColor = Color.Blue,
            leftHorizonColor = Color.Blue,
        )
        animator.applyTargetData(blueFrame, fallbackColor = Color.Black, durationMillis = 300)
        assertTrue("Animator should be active after retargeting colors", animator.isAnimating)
        assertTrue("Shared clock should have listener attached", clock.hasActiveListeners)
        assertEquals(
            VIRTUAL_ROAD_FRAME_INTERVAL_NS * PDC_CLOCK_TICK_DIVISOR,
            clock.effectiveIntervalNs,
        )

        repeat(2) { stillActive = animator.step(67_000_000L) }
        assertTrue("Midpoint (~134 ms) should still be animating", stillActive)
        val midColor = uiState.topEdgeColorStates[0].value
        assertTrue("Midpoint should blend red and blue", midColor.red in 0.05f..0.95f && midColor.blue in 0.05f..0.95f)

        repeat(3) { stillActive = animator.step(67_000_000L) }
        assertFalse("Tween should settle after total ~335 ms", stillActive)
        assertEquals(1f, uiState.topEdgeColorStates[0].value.blue, 0.01f)
        assertEquals(0f, uiState.topEdgeColorStates[0].value.red, 0.01f)

        // Resetting for OFF clears state and unregisters clock listener
        animator.resetForOff()
        assertFalse("Clock should have zero listeners after OFF", clock.hasActiveListeners)
        assertEquals(0f, uiState.alphaState.floatValue, 0.001f)
        assertFalse(uiState.isVisuallyActive)
    }

    @Test
    fun floatingAdasBackdrop_computesBlurEvenWhenBarAmbilightOffAndVdsVisible() {
        assertEquals(
            WallpaperAmbilightMode.OFF,
            resolveAmbilightComputeMode(WallpaperAmbilightMode.OFF, floatingUiEnabled = false),
        )
        assertEquals(
            WallpaperAmbilightMode.BLURRED_WALLPAPER,
            resolveAmbilightComputeMode(WallpaperAmbilightMode.OFF, floatingUiEnabled = true),
        )
        assertEquals(
            WallpaperAmbilightMode.BLURRED_WALLPAPER,
            resolveAmbilightComputeMode(WallpaperAmbilightMode.EDGE_GRADIENT, floatingUiEnabled = true),
        )

        assertFalse(
            shouldShowFloatingAdasBackdrop(
                floatingUiEnabled = false,
                isActivityStarted = true,
                hiddenForExternalApp = false,
                activeAppPackage = null,
                isActiveAppFullscreen = false,
                isWindowFocused = true,
            ),
        )
        assertTrue(
            shouldShowFloatingAdasBackdrop(
                floatingUiEnabled = true,
                isActivityStarted = true,
                hiddenForExternalApp = false,
                activeAppPackage = null,
                isActiveAppFullscreen = false,
                isWindowFocused = true,
            ),
        )
        // Embedded / freeform / virtual-display app launch keeps panel transparency active
        assertTrue(
            shouldShowFloatingAdasBackdrop(
                floatingUiEnabled = true,
                isActivityStarted = true,
                hiddenForExternalApp = false,
                activeAppPackage = "ru.yandex.yandexnavi",
                isActiveAppFullscreen = false,
                isWindowFocused = false,
            ),
        )
        // Fullscreen external app also keeps floating backdrop enabled so panels never flash opaque
        assertTrue(
            shouldShowFloatingAdasBackdrop(
                floatingUiEnabled = true,
                isActivityStarted = true,
                hiddenForExternalApp = true,
                activeAppPackage = "com.example.video",
                isActiveAppFullscreen = true,
                isWindowFocused = false,
            ),
        )
    }

    @Test
    fun resolveFloatingPanelSurfaceAlpha_maps10To90PercentTransparencyAndClamps() {
        assertEquals(0.80f, resolveFloatingPanelSurfaceAlpha(20), 0.001f)
        assertEquals(0.90f, resolveFloatingPanelSurfaceAlpha(10), 0.001f)
        assertEquals(0.10f, resolveFloatingPanelSurfaceAlpha(90), 0.001f)
        assertEquals(0.90f, resolveFloatingPanelSurfaceAlpha(0), 0.001f)
        assertEquals(0.10f, resolveFloatingPanelSurfaceAlpha(100), 0.001f)
    }

    @Test
    fun resolveFloatingPanelTransparencyValue_usesThemeSpecificThenLegacyThenDefaultAndClamps() {
        assertEquals(35, resolveFloatingPanelTransparencyValue(themeSpecificValue = 35, legacyValue = 60))
        assertEquals(60, resolveFloatingPanelTransparencyValue(themeSpecificValue = null, legacyValue = 60))
        assertEquals(
            FLOATING_PANEL_TRANSPARENCY_DEFAULT,
            resolveFloatingPanelTransparencyValue(themeSpecificValue = null, legacyValue = null),
        )
        assertEquals(90, resolveFloatingPanelTransparencyValue(themeSpecificValue = 120, legacyValue = 20))
        assertEquals(10, resolveFloatingPanelTransparencyValue(themeSpecificValue = null, legacyValue = 0))
    }

    @Test
    fun resolveEffectiveWallpaperScaleMode_usesFillCropInFloatingUiOnly() {
        assertEquals(
            WallpaperScaleMode.FILL_WIDTH,
            resolveEffectiveWallpaperScaleMode(WallpaperScaleMode.FILL_WIDTH, floatingUiEnabled = false),
        )
        assertEquals(
            WallpaperScaleMode.FILL_BOUNDS,
            resolveEffectiveWallpaperScaleMode(WallpaperScaleMode.FILL_BOUNDS, floatingUiEnabled = false),
        )
        assertEquals(
            WallpaperScaleMode.FILL_CROP,
            resolveEffectiveWallpaperScaleMode(WallpaperScaleMode.FILL_WIDTH, floatingUiEnabled = true),
        )
        assertEquals(
            WallpaperScaleMode.FILL_CROP,
            resolveEffectiveWallpaperScaleMode(WallpaperScaleMode.FILL_BOUNDS, floatingUiEnabled = true),
        )
    }

    @Test
    fun visibleWallpaperCropRect_fillCrop_matchesWiderAndTallerAspectsWithoutStretch() {
        // 200x100 (2.0) in 1.0 viewport -> crops horizontally (like FILL_HEIGHT)
        val wider = computeVisibleWallpaperCropRect(200, 100, 1.0f, WallpaperScaleMode.FILL_CROP)
        assertEquals(WallpaperCropRect(left = 50, top = 0, width = 100, height = 100), wider)

        // 100x200 (0.5) in 2.0 viewport -> crops vertically (like FILL_WIDTH)
        val taller = computeVisibleWallpaperCropRect(100, 200, 2.0f, WallpaperScaleMode.FILL_CROP)
        assertEquals(WallpaperCropRect(left = 0, top = 75, width = 100, height = 50), taller)
    }

    @Test
    fun computeBlurredBackdropSrcRect_mapsPanelRectToNormalizedBitmapSlice() {
        // 96x54 full-screen blur bitmap over 1920x720 window
        val topBarSlice = computeBlurredBackdropSrcRect(
            bitmapWidth = 96,
            bitmapHeight = 54,
            panelLeftPx = 0f,
            panelTopPx = 0f,
            panelRightPx = 1920f,
            panelBottomPx = 40f,
            screenLeftPx = 0f,
            screenTopPx = 0f,
            screenRightPx = 1920f,
            screenBottomPx = 720f,
        )
        assertEquals(0, topBarSlice.srcOffset.x)
        assertEquals(0, topBarSlice.srcOffset.y)
        assertEquals(96, topBarSlice.srcSize.width)
        assertEquals(3, topBarSlice.srcSize.height)

        // ADAS card in left 30% middle band
        val leftCardSlice = computeBlurredBackdropSrcRect(
            bitmapWidth = 96,
            bitmapHeight = 54,
            panelLeftPx = 10f,
            panelTopPx = 50f,
            panelRightPx = 570f,
            panelBottomPx = 610f,
            screenLeftPx = 0f,
            screenTopPx = 0f,
            screenRightPx = 1920f,
            screenBottomPx = 720f,
        )
        assertEquals(0, leftCardSlice.srcOffset.x)
        assertEquals(3, leftCardSlice.srcOffset.y)
        assertEquals(29, leftCardSlice.srcSize.width)
        assertEquals(43, leftCardSlice.srcSize.height)
    }

    @Test
    fun floatingCardShadowConstants_areDoubledInSpreadAndHalvedInAlpha() {
        assertEquals(12f, FLOATING_CARD_SHADOW_SPREAD.value, 0.001f)
        assertEquals(0.15f, FLOATING_CARD_SHADOW_ALPHA_DARK, 0.001f)
        assertEquals(0.08f, FLOATING_CARD_SHADOW_ALPHA_LIGHT, 0.001f)
    }

    @Test
    fun resolveFloatingCornerRoundingMode_andRadius_respectFloatingUiAndMutuallyExclusiveModes() {
        assertEquals(
            FloatingCornerRoundingMode.NONE,
            resolveFloatingCornerRoundingMode(
                floatingUiEnabled = false,
                overlayMaskEnabled = true,
                glesShaderEnabled = false,
            ),
        )
        assertEquals(
            FloatingCornerRoundingMode.NONE,
            resolveFloatingCornerRoundingMode(
                floatingUiEnabled = false,
                overlayMaskEnabled = false,
                glesShaderEnabled = true,
            ),
        )
        assertEquals(
            FloatingCornerRoundingMode.NONE,
            resolveFloatingCornerRoundingMode(
                floatingUiEnabled = true,
                overlayMaskEnabled = false,
                glesShaderEnabled = false,
            ),
        )
        assertEquals(
            FloatingCornerRoundingMode.OVERLAY_MASK,
            resolveFloatingCornerRoundingMode(
                floatingUiEnabled = true,
                overlayMaskEnabled = true,
                glesShaderEnabled = false,
            ),
        )
        assertEquals(
            FloatingCornerRoundingMode.GLES_SHADER,
            resolveFloatingCornerRoundingMode(
                floatingUiEnabled = true,
                overlayMaskEnabled = false,
                glesShaderEnabled = true,
            ),
        )
        assertEquals(0f, resolveFloatingCornerRadiusDp(FloatingCornerRoundingMode.NONE).value, 0.001f)
        assertEquals(
            FLOATING_CARD_CORNER_RADIUS.value,
            resolveFloatingCornerRadiusDp(FloatingCornerRoundingMode.OVERLAY_MASK).value,
            0.001f,
        )
        assertEquals(
            FLOATING_CARD_CORNER_RADIUS.value,
            resolveFloatingCornerRadiusDp(FloatingCornerRoundingMode.GLES_SHADER).value,
            0.001f,
        )
        assertEquals(16, FLOATING_CARD_CORNER_RADIUS_DEFAULT)
        assertEquals(4, FLOATING_CARD_CORNER_RADIUS_MIN)
        assertEquals(30, FLOATING_CARD_CORNER_RADIUS_MAX)
        assertEquals(4, normalizeFloatingCardCornerRadius(1))
        assertEquals(24, normalizeFloatingCardCornerRadius(24))
        assertEquals(30, normalizeFloatingCardCornerRadius(99))
        assertEquals(0f, resolveFloatingCornerRadiusDp(FloatingCornerRoundingMode.NONE, 28).value, 0.001f)
        assertEquals(28f, resolveFloatingCornerRadiusDp(FloatingCornerRoundingMode.OVERLAY_MASK, 28).value, 0.001f)
        assertEquals(30f, resolveFloatingCornerRadiusDp(FloatingCornerRoundingMode.GLES_SHADER, 80).value, 0.001f)
    }

    @Test
    fun computeCornerMaskWallpaperTransform_alignsFullResFillCropAndPreCroppedBlur() {
        // 1920x1080 wallpaper displayed on 1920x720 screen -> scale=1.0, cropOffsetY=-180
        // Card window starts at (600, 50)
        val fullRes = computeCornerMaskWallpaperTransform(
            bitmapWidth = 1920,
            bitmapHeight = 1080,
            isPreCroppedToScreen = false,
            screenLeftPx = 0f,
            screenTopPx = 0f,
            screenWidthPx = 1920f,
            screenHeightPx = 720f,
            windowLeftPx = 600f,
            windowTopPx = 50f,
        )
        assertEquals(1f, fullRes.scaleX, 0.001f)
        assertEquals(1f, fullRes.scaleY, 0.001f)
        assertEquals(-600f, fullRes.translateX, 0.001f)
        assertEquals(-230f, fullRes.translateY, 0.001f)

        // 96x54 pre-cropped blur bitmap mapped onto 1920x720 screen -> scaleX=20, scaleY=13.333
        val preCropped = computeCornerMaskWallpaperTransform(
            bitmapWidth = 96,
            bitmapHeight = 54,
            isPreCroppedToScreen = true,
            screenLeftPx = 0f,
            screenTopPx = 0f,
            screenWidthPx = 1920f,
            screenHeightPx = 720f,
            windowLeftPx = 600f,
            windowTopPx = 50f,
        )
        assertEquals(20f, preCropped.scaleX, 0.001f)
        assertEquals(720f / 54f, preCropped.scaleY, 0.001f)
        assertEquals(-600f, preCropped.translateX, 0.001f)
        assertEquals(-50f, preCropped.translateY, 0.001f)
    }

    @Test
    fun resolveRightPanelTopWidgetBgColor_syncsWithFloatingTransparencyAndPreservesClassicFallback() {
        // Classic mode keeps original fixed alpha regardless of slider surfaceAlpha
        val classicDark = resolveRightPanelTopWidgetBgColor(
            floatingUiEnabled = false,
            isDarkTheme = true,
            surfaceAlpha = 0.20f,
        )
        assertEquals(0.40f, classicDark.alpha, 0.005f)
        val classicLight = resolveRightPanelTopWidgetBgColor(
            floatingUiEnabled = false,
            isDarkTheme = false,
            surfaceAlpha = 0.20f,
        )
        assertEquals(0.75f, classicLight.alpha, 0.005f)

        // Floating mode matches slider surfaceAlpha synchronously in both themes and clamps 0.10..0.90
        val floatingDark = resolveRightPanelTopWidgetBgColor(
            floatingUiEnabled = true,
            isDarkTheme = true,
            surfaceAlpha = 0.55f,
        )
        assertEquals(0.55f, floatingDark.alpha, 0.005f)
        val floatingLightMin = resolveRightPanelTopWidgetBgColor(
            floatingUiEnabled = true,
            isDarkTheme = false,
            surfaceAlpha = 0.01f,
        )
        assertEquals(0.10f, floatingLightMin.alpha, 0.005f)
        val floatingDarkMax = resolveRightPanelTopWidgetBgColor(
            floatingUiEnabled = true,
            isDarkTheme = true,
            surfaceAlpha = 1.0f,
        )
        assertEquals(0.90f, floatingDarkMax.alpha, 0.005f)

        // Settings card circular buttons also scale synchronously in floating mode
        val classicBtn = resolveRightPanelTopWidgetButtonBgColor(
            floatingUiEnabled = false,
            isDarkTheme = true,
            surfaceAlpha = 0.20f,
        )
        assertEquals(0.70f, classicBtn.alpha, 0.005f)
        val floatingBtnLow = resolveRightPanelTopWidgetButtonBgColor(
            floatingUiEnabled = true,
            isDarkTheme = false,
            surfaceAlpha = 0.10f,
        )
        assertEquals(0.112f, floatingBtnLow.alpha, 0.005f)

        assertTrue(resolveRightPanelTopWidgetBorderEnabled(floatingUiEnabled = false, cardBorderEnabled = false))
        assertTrue(resolveRightPanelTopWidgetBorderEnabled(floatingUiEnabled = true, cardBorderEnabled = true))
        assertFalse(resolveRightPanelTopWidgetBorderEnabled(floatingUiEnabled = true, cardBorderEnabled = false))
    }

    @Test
    fun shouldBlurDesktopWallpaperOnAppOpen_tracksVdAndExternalAppsAcrossStates() {
        // Desktop idle: no blur
        assertFalse(
            shouldBlurDesktopWallpaperOnAppOpen(
                hasVisibleVirtualDisplays = false,
                activeAppPackage = null,
                isActiveAppFullscreen = false,
                isWindowFocused = true,
                hiddenForExternalApp = false,
            ),
        )
        // Virtual display open: blur
        assertTrue(
            shouldBlurDesktopWallpaperOnAppOpen(
                hasVisibleVirtualDisplays = true,
                activeAppPackage = null,
                isActiveAppFullscreen = false,
                isWindowFocused = true,
                hiddenForExternalApp = false,
            ),
        )
        // Embedded/freeform app open: blur
        assertTrue(
            shouldBlurDesktopWallpaperOnAppOpen(
                hasVisibleVirtualDisplays = false,
                activeAppPackage = "ru.yandex.yandexnavi",
                isActiveAppFullscreen = false,
                isWindowFocused = false,
                hiddenForExternalApp = false,
            ),
        )
        // Fullscreen app open: blur; recovered to home focus: unblur
        assertTrue(
            shouldBlurDesktopWallpaperOnAppOpen(
                hasVisibleVirtualDisplays = false,
                activeAppPackage = "com.example.video",
                isActiveAppFullscreen = true,
                isWindowFocused = false,
                hiddenForExternalApp = true,
            ),
        )
        assertFalse(
            shouldBlurDesktopWallpaperOnAppOpen(
                hasVisibleVirtualDisplays = false,
                activeAppPackage = "com.example.video",
                isActiveAppFullscreen = true,
                isWindowFocused = true,
                hiddenForExternalApp = false,
            ),
        )
    }

    @Test
    fun computeSubtleWallpaperBlurSize_andPixelBlur_preserveAspectAndSoftenEdges() {
        assertEquals(480 to 180, computeSubtleWallpaperBlurSize(1920, 720))
        assertEquals(480 to 270, computeSubtleWallpaperBlurSize(1920, 1080))
        assertEquals(320 to 240, computeSubtleWallpaperBlurSize(320, 240))
        assertEquals(0 to 0, computeSubtleWallpaperBlurSize(0, 720))

        val w = 24
        val h = 12
        val pixels = IntArray(w * h) { idx ->
            val x = idx % w
            if (x < w / 2) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
        }
        applySubtleWallpaperBlurArgbInPlace(pixels, w, h)
        val seamPixel = pixels[6 * w + (w / 2)]
        val seamRed = (seamPixel ushr 16) and 0xFF
        assertTrue("Seam pixel should be blended gray, was red=$seamRed", seamRed in 40..215)
    }

    @Test
    fun interfaceStyleMode_resolvesAndAppliesClassicAndModernPrefs() {
        assertEquals(InterfaceStyleMode.CLASSIC, resolveInterfaceStyleMode(floatingUiEnabled = false))
        assertEquals(InterfaceStyleMode.MODERN, resolveInterfaceStyleMode(floatingUiEnabled = true))

        val prefs = mutableMapOf<String, Boolean>()
        applyInterfaceStyleModePrefs(InterfaceStyleMode.CLASSIC) { key, value ->
            prefs[key] = value
        }
        assertEquals(false, prefs["exp_floating_ui"])

        applyInterfaceStyleModePrefs(InterfaceStyleMode.MODERN) { key, value ->
            prefs[key] = value
        }
        assertEquals(true, prefs["exp_floating_ui"])
        assertEquals(false, prefs["exp_floating_corners_gles"])
        assertEquals(true, prefs["exp_floating_corners_overlay"])
        assertEquals(false, prefs["floating_ui_card_border"])
    }

    @Test
    fun resolveLeftPanelHorizonHaze_floatingUi_tracksPanelTransparency() {
        val baseBg = Color(0xFFF4F5F7)
        val horizonBlue = Color(0xFF38BDF8)
        val state = LauncherAmbilightUiState().apply {
            floatingUiEnabledState.value = true
            isDarkThemeState.value = false
            hasDataState.value = true
            leftHorizonColorState.value = horizonBlue
            floatingBackdropAlphaState.floatValue = 1f
            floatingSurfaceAlphaState.floatValue = resolveFloatingPanelSurfaceAlpha(10) // 0.90f
        }

        val (minTransColor, minTransAlpha) = resolveLeftPanelHorizonHaze(state, baseBg)
        assertEquals(0.45f, minTransAlpha, 0.005f)
        val expectedMinColor = lerp(baseBg, horizonBlue, 0.09f)
        assertEquals(expectedMinColor.red, minTransColor.red, 0.002f)
        assertEquals(expectedMinColor.green, minTransColor.green, 0.002f)
        assertEquals(expectedMinColor.blue, minTransColor.blue, 0.002f)

        state.floatingSurfaceAlphaState.floatValue = resolveFloatingPanelSurfaceAlpha(90) // 0.10f
        val (maxTransColor, maxTransAlpha) = resolveLeftPanelHorizonHaze(state, baseBg)
        assertEquals(0.05f, maxTransAlpha, 0.005f)
        val expectedMaxColor = lerp(baseBg, horizonBlue, 0.81f)
        assertEquals(expectedMaxColor.red, maxTransColor.red, 0.002f)
        assertEquals(expectedMaxColor.green, maxTransColor.green, 0.002f)
        assertEquals(expectedMaxColor.blue, maxTransColor.blue, 0.002f)

        state.floatingBackdropAlphaState.floatValue = 0f
        val (inactiveColor, inactiveAlpha) = resolveLeftPanelHorizonHaze(state, baseBg)
        assertEquals(baseBg, inactiveColor)
        assertEquals(1f, inactiveAlpha, 0.005f)
    }

    @Test
    fun hasSignificantAmbilightFrameDelta_skipsIdenticalFramesAndDetectsLocalOrAccumulatedChange() {
        val base = IntArray(100) { 0xFF102030.toInt() }
        assertTrue(hasSignificantAmbilightFrameDelta(null, base))
        assertFalse(hasSignificantAmbilightFrameDelta(base, base.copyOf()))

        val subChannelThreshold = base.copyOf()
        subChannelThreshold[0] = 0xFF152030.toInt() // one channel +5 (< 6)
        assertFalse(hasSignificantAmbilightFrameDelta(base, subChannelThreshold))

        val accumulated = base.copyOf()
        for (i in 0 until 30) accumulated[i] = 0xFF152030.toInt()
        assertTrue(hasSignificantAmbilightFrameDelta(base, accumulated))

        val localSpike = base.copyOf()
        localSpike[50] = 0xFF162030.toInt() // one channel +6
        assertTrue(hasSignificantAmbilightFrameDelta(base, localSpike))

        assertTrue(hasSignificantAmbilightFrameDelta(base, base.copyOf(50)))
    }

    @Test
    fun blendPixelBuffers_supportsInPlaceAccumulationAndOutputReuse() {
        val previous = intArrayOf(0xFF000000.toInt(), 0xFF102030.toInt())
        val current = intArrayOf(0xFF202020.toInt(), 0xFF304050.toInt())
        val expected = blendPixelBuffers(previous.copyOf(), current, blendFactor = 0.5f)

        val inPlacePrevious = previous.copyOf()
        val inPlaceResult = blendPixelBuffers(
            inPlacePrevious,
            current,
            blendFactor = 0.5f,
            outPixels = inPlacePrevious,
        )
        assertSame(inPlacePrevious, inPlaceResult)
        assertArrayEquals(expected, inPlaceResult)

        val copyTarget = IntArray(2)
        val copiedResult = blendPixelBuffers(null, current, outPixels = copyTarget)
        assertSame(copyTarget, copiedResult)
        assertArrayEquals(current, copiedResult)
    }

    @Test
    fun cropAndResizePixels_reusesCallerSuppliedOutputArray() {
        val srcW = 8
        val srcH = 6
        val src = IntArray(srcW * srcH) { it or 0xFF000000.toInt() }
        val crop = WallpaperCropRect(left = 1, top = 1, width = 4, height = 3)
        val expected = cropAndResizePixels(src, srcW, srcH, crop, dstWidth = 4, dstHeight = 4)

        val target = IntArray(16)
        val actual = cropAndResizePixels(
            src,
            srcW,
            srcH,
            crop,
            dstWidth = 4,
            dstHeight = 4,
            outPixels = target,
        )
        assertSame(target, actual)
        assertArrayEquals(expected, actual)
    }

    @Test
    fun liveAmbilightWorkspace_commitsPublishedPixelsForFrameDiff() {
        val workspace = LiveAmbilightWorkspace(workingWidth = 4, workingHeight = 3)
        assertFalse(workspace.hasPublishedPixels)

        val frame = IntArray(12) { 0xFF112233.toInt() + it }
        workspace.commitPublishedPixels(frame)
        assertTrue(workspace.hasPublishedPixels)
        assertArrayEquals(frame, workspace.lastPublishedPixels)

        val reusedScratch = workspace.ensureBlurScratch(12)
        assertSame(reusedScratch, workspace.ensureBlurScratch(8))
        val reusableTop = workspace.ensureTopStripBuffer(12)
        assertSame(reusableTop, workspace.ensureTopStripBuffer(4))
    }

    @Test
    fun resolveLiveAmbilightColorDuration_msSnapsOnlyLiveBlurFrames() {
        assertEquals(
            0,
            resolveLiveAmbilightColorDurationMs(
                isLiveFrame = true,
                mode = WallpaperAmbilightMode.BLURRED_WALLPAPER,
                floatingUiEnabled = false,
            ),
        )
        assertEquals(
            0,
            resolveLiveAmbilightColorDurationMs(
                isLiveFrame = true,
                mode = WallpaperAmbilightMode.EDGE_GRADIENT,
                floatingUiEnabled = true,
            ),
        )
        assertTrue(
            resolveLiveAmbilightColorDurationMs(
                isLiveFrame = false,
                mode = WallpaperAmbilightMode.BLURRED_WALLPAPER,
                floatingUiEnabled = true,
            ) > 0,
        )
        assertTrue(
            resolveLiveAmbilightColorDurationMs(
                isLiveFrame = true,
                mode = WallpaperAmbilightMode.EDGE_GRADIENT,
                floatingUiEnabled = false,
            ) > 0,
        )
    }

    @Test
    fun floatingUiOnlyKeys_areSeparateAndIgnoreUnusedClassicLeftFraction() {
        val classicSourceKey = LiveWallpaperAmbilightBridge.buildSourceKey(
            "/a.mp4", 1, true, WallpaperAmbilightMode.BLURRED_WALLPAPER,
            WallpaperScaleMode.FILL_CROP,
        )
        val floatingSourceKey = LiveWallpaperAmbilightBridge.buildSourceKey(
            "/a.mp4", 1, true, WallpaperAmbilightMode.BLURRED_WALLPAPER,
            WallpaperScaleMode.FILL_CROP,
            floatingUiOnly = true,
        )
        assertNotEquals(classicSourceKey, floatingSourceKey)

        val classicKey = buildWallpaperAmbilightCacheKey(
            activeWallpaperUri = "/a.mp4",
            isDarkTheme = true,
            scaleMode = WallpaperScaleMode.FILL_CROP,
            viewportAspect = 2f,
            leftPanelFraction = 0.30f,
            mode = WallpaperAmbilightMode.BLURRED_WALLPAPER,
        )
        val floatingKey = buildWallpaperAmbilightCacheKey(
            activeWallpaperUri = "/a.mp4",
            isDarkTheme = true,
            scaleMode = WallpaperScaleMode.FILL_CROP,
            viewportAspect = 2f,
            leftPanelFraction = 0.30f,
            mode = WallpaperAmbilightMode.BLURRED_WALLPAPER,
            floatingUiOnly = true,
        )
        assertNotEquals(classicKey, floatingKey)
        assertEquals(
            floatingKey,
            buildWallpaperAmbilightCacheKey(
                activeWallpaperUri = "/a.mp4",
                isDarkTheme = true,
                scaleMode = WallpaperScaleMode.FILL_CROP,
                viewportAspect = 2f,
                leftPanelFraction = 0.05f,
                mode = WallpaperAmbilightMode.BLURRED_WALLPAPER,
                floatingUiOnly = true,
            ),
        )
    }

    @Test
    fun liveBridgeMarksLiveFramesForImmediateColorApply() {
        LiveWallpaperAmbilightBridge.clear()
        val key = LiveWallpaperAmbilightBridge.buildSourceKey(
            "/live.mp4", 1, true, WallpaperAmbilightMode.BLURRED_WALLPAPER,
        )
        val sample = WallpaperAmbilightData(
            topEdgeColors = listOf(Color.Cyan),
            bottomEdgeColors = listOf(Color.Blue),
            leftEdgeColors = listOf(Color.Magenta),
            leftAverageColor = Color.Magenta,
            leftHorizonColor = Color.Magenta,
        )
        assertTrue(LiveWallpaperAmbilightBridge.publish(key, sample, isLiveFrame = true))
        assertEquals(true, LiveWallpaperAmbilightBridge.liveEntryFlow.value?.isLiveFrame)
        assertTrue((LiveWallpaperAmbilightBridge.liveEntryFlow.value?.sequence ?: 0L) > 0L)
        LiveWallpaperAmbilightBridge.clear(key)
    }
}
