package vad.dashing.tbox.ui.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LauncherLiveWallpaperTest {

    @Test
    fun detectMediaType_videoExtensionsAndMime() {
        assertEquals(WallpaperMediaType.VIDEO, detectWallpaperMediaType("/data/wallpapers/wallpaper_dark.mp4"))
        assertEquals(WallpaperMediaType.VIDEO, detectWallpaperMediaType("/data/wallpapers/wallpaper_dark.WEBM"))
        assertEquals(WallpaperMediaType.VIDEO, detectWallpaperMediaType("/data/wallpapers/wallpaper_dark.mkv"))
        assertEquals(WallpaperMediaType.VIDEO, detectWallpaperMediaType("/data/wallpapers/noext", mimeType = "video/mp4"))
    }

    @Test
    fun detectMediaType_gifAndAnimatedWebp() {
        assertEquals(WallpaperMediaType.ANIMATED_IMAGE, detectWallpaperMediaType("/data/wallpapers/wallpaper_dark.gif"))
        assertEquals(WallpaperMediaType.ANIMATED_IMAGE, detectWallpaperMediaType("/data/wallpapers/noext", mimeType = "image/gif"))

        // RIFF....WEBPVP8X....<flags=0x02>
        val animatedVp8x = ByteArray(24)
        "RIFF".toByteArray().copyInto(animatedVp8x, 0)
        "WEBP".toByteArray().copyInto(animatedVp8x, 8)
        "VP8X".toByteArray().copyInto(animatedVp8x, 12)
        animatedVp8x[20] = 0x02
        assertTrue(isAnimatedWebpHeader(animatedVp8x))
        assertEquals(
            WallpaperMediaType.ANIMATED_IMAGE,
            detectWallpaperMediaType("/data/wallpapers/wallpaper_dark.webp", headerBytes = animatedVp8x),
        )

        // Static WebP (VP8X without animation bit)
        val staticVp8x = animatedVp8x.copyOf()
        staticVp8x[20] = 0x10 // alpha bit only
        assertFalse(isAnimatedWebpHeader(staticVp8x))
        assertEquals(
            WallpaperMediaType.STATIC_IMAGE,
            detectWallpaperMediaType("/data/wallpapers/wallpaper_dark.webp", headerBytes = staticVp8x),
        )
    }

    @Test
    fun detectMediaType_staticImagesAndEmpty() {
        assertEquals(WallpaperMediaType.STATIC_IMAGE, detectWallpaperMediaType(""))
        assertEquals(WallpaperMediaType.STATIC_IMAGE, detectWallpaperMediaType("/data/wallpapers/wallpaper_dark.jpg"))
        assertEquals(WallpaperMediaType.STATIC_IMAGE, detectWallpaperMediaType("/data/wallpapers/wallpaper_light.png"))
    }

    @Test
    fun smartPause_playsOnCleanDesktop() {
        val paused = shouldPauseLiveWallpaper(
            isFirstDrawComplete = true,
            isActivityStarted = true,
            isWindowFocused = true,
            hiddenForExternalApp = false,
            activeAppPackage = null,
            isActiveAppFullscreen = false,
            isTopShadeOpen = false,
            isVehicleSettingsOpen = false,
            isVehicleSettingsOverlayShowing = false,
            isVehicleSettingsActivityOpen = false,
            isQuickSettingsOpen = false,
            isAvmActive = false,
            isCamdCameraActive = false,
        )
        assertFalse(paused)
    }

    @Test
    fun smartPause_playsInHideOffScreenHomeModeWhenStartedWithoutFocus() {
        // In Android 9 off-screen minimize (2000,2000) or dclwm fullscreen/moveTaskToBack races,
        // HOME is visible (STARTED) with activeAppPackage == null even when paused/unfocused.
        val paused = shouldPauseLiveWallpaper(
            isFirstDrawComplete = true,
            isActivityStarted = true,
            isWindowFocused = false,
            hiddenForExternalApp = false,
            activeAppPackage = null,
            isActiveAppFullscreen = false,
            isTopShadeOpen = false,
            isVehicleSettingsOpen = false,
            isVehicleSettingsOverlayShowing = false,
            isVehicleSettingsActivityOpen = false,
            isQuickSettingsOpen = false,
            isAvmActive = false,
            isCamdCameraActive = false,
        )
        assertFalse(paused)
    }

    @Test
    fun smartPause_pausesOnEveryCoveringCondition() {
        fun call(
            firstDraw: Boolean = true,
            started: Boolean = true,
            focused: Boolean = true,
            hidden: Boolean = false,
            pkg: String? = null,
            fullscreen: Boolean = false,
            shade: Boolean = false,
            vehSettings: Boolean = false,
            vehOverlay: Boolean = false,
            vehActivity: Boolean = false,
            quick: Boolean = false,
            avm: Boolean = false,
            camd: Boolean = false,
        ) = shouldPauseLiveWallpaper(
            isFirstDrawComplete = firstDraw,
            isActivityStarted = started,
            isWindowFocused = focused,
            hiddenForExternalApp = hidden,
            activeAppPackage = pkg,
            isActiveAppFullscreen = fullscreen,
            isTopShadeOpen = shade,
            isVehicleSettingsOpen = vehSettings,
            isVehicleSettingsOverlayShowing = vehOverlay,
            isVehicleSettingsActivityOpen = vehActivity,
            isQuickSettingsOpen = quick,
            isAvmActive = avm,
            isCamdCameraActive = camd,
        )

        assertTrue("before first draw", call(firstDraw = false))
        assertTrue("activity stopped", call(started = false))
        assertTrue("hidden for external app", call(hidden = true))
        assertTrue("embedded foreign app", call(pkg = "ru.yandex.yandexnavi", fullscreen = false, focused = true))
        assertTrue("fullscreen foreign app unfocused", call(pkg = "com.google.android.youtube", fullscreen = true, focused = false))
        assertTrue("top shade open", call(shade = true))
        assertTrue("vehicle settings open", call(vehSettings = true))
        assertTrue("vehicle settings overlay", call(vehOverlay = true))
        assertTrue("vehicle settings activity", call(vehActivity = true))
        assertTrue("quick settings", call(quick = true))
        assertTrue("AVM 360 active", call(avm = true))
        assertTrue("Camd camera active", call(camd = true))
    }

    @Test
    fun smartPause_resumesIfFullscreenAppExitedBackToFocusedHome() {
        val paused = shouldPauseLiveWallpaper(
            isFirstDrawComplete = true,
            isActivityStarted = true,
            isWindowFocused = true,
            hiddenForExternalApp = false,
            activeAppPackage = "com.google.android.youtube",
            isActiveAppFullscreen = true,
            isTopShadeOpen = false,
            isVehicleSettingsOpen = false,
            isVehicleSettingsOverlayShowing = false,
            isVehicleSettingsActivityOpen = false,
            isQuickSettingsOpen = false,
            isAvmActive = false,
            isCamdCameraActive = false,
        )
        assertFalse(paused)
    }

    @Test
    fun smartPause_pausesWhenVirtualDisplayIsVisibleEvenWithLauncherFocus() {
        val pausedWithTrackedApp = shouldPauseLiveWallpaper(
            isFirstDrawComplete = true,
            isActivityStarted = true,
            isWindowFocused = true,
            hiddenForExternalApp = false,
            hasVisibleVirtualDisplays = true,
            activeAppPackage = "ru.yandex.yandexnavi",
            isActiveAppFullscreen = false,
            isTopShadeOpen = false,
            isVehicleSettingsOpen = false,
            isVehicleSettingsOverlayShowing = false,
            isVehicleSettingsActivityOpen = false,
            isQuickSettingsOpen = false,
            isAvmActive = false,
            isCamdCameraActive = false,
        )
        assertTrue(pausedWithTrackedApp)

        val pausedWithoutTrackedApp = shouldPauseLiveWallpaper(
            isFirstDrawComplete = true,
            isActivityStarted = true,
            isWindowFocused = true,
            hiddenForExternalApp = false,
            hasVisibleVirtualDisplays = true,
            activeAppPackage = null,
            isActiveAppFullscreen = false,
            isTopShadeOpen = false,
            isVehicleSettingsOpen = false,
            isVehicleSettingsOverlayShowing = false,
            isVehicleSettingsActivityOpen = false,
            isQuickSettingsOpen = false,
            isAvmActive = false,
            isCamdCameraActive = false,
        )
        assertTrue(pausedWithoutTrackedApp)
    }

    @Test
    fun frameRateLimiter_caps60FpsAt30() {
        val limiter = VideoRenderFrameLimiter()
        val renderedFrames = (0 until 120).filter { frame ->
            limiter.shouldRender(frame * 1_000_000L / 60L)
        }

        assertEquals(30, VIDEO_TARGET_FPS)
        assertEquals(60, renderedFrames.size)
        assertTrue(renderedFrames.all { it % 2 == 0 })
    }

    @Test
    fun frameRateLimiter_preservesEveryFrameAtOrBelow30Fps() {
        for (sourceFps in listOf(24L, 30L)) {
            val limiter = VideoRenderFrameLimiter()
            val renderedFrames = (0 until sourceFps.toInt() * 2).count { frame ->
                limiter.shouldRender(frame * 1_000_000L / sourceFps)
            }
            assertEquals("sourceFps=$sourceFps", sourceFps.toInt() * 2, renderedFrames)
        }
    }

    @Test
    fun frameRateLimiter_resetAcceptsFirstFrameOfNextLoop() {
        val limiter = VideoRenderFrameLimiter()

        assertTrue(limiter.shouldRender(0L))
        assertFalse(limiter.shouldRender(16_667L))
        assertTrue(limiter.shouldRender(33_334L))
        limiter.reset()
        assertTrue(limiter.shouldRender(0L))
    }

    @Test
    fun videoTransformScale_matchesWallpaperScaleModes() {
        // View 1200x800 (1.5), Video 1920x1080 (16/9 = 1.7778)
        val fillHeight = computeVideoTransformScale(1200, 800, 1920, 1080, WallpaperScaleMode.FILL_HEIGHT)
        assertEquals((16f / 9f) / 1.5f, fillHeight.scaleX, 0.0001f)
        assertEquals(1f, fillHeight.scaleY, 0.0001f)

        val fillWidth = computeVideoTransformScale(1200, 800, 1920, 1080, WallpaperScaleMode.FILL_WIDTH)
        assertEquals(1f, fillWidth.scaleX, 0.0001f)
        assertEquals(1.5f / (16f / 9f), fillWidth.scaleY, 0.0001f)

        val fillBounds = computeVideoTransformScale(1200, 800, 1920, 1080, WallpaperScaleMode.FILL_BOUNDS)
        assertEquals(1f, fillBounds.scaleX, 0.0001f)
        assertEquals(1f, fillBounds.scaleY, 0.0001f)

        // Zero guard
        val zero = computeVideoTransformScale(0, 800, 1920, 1080, WallpaperScaleMode.FILL_HEIGHT)
        assertEquals(1f, zero.scaleX, 0.0001f)
        assertEquals(1f, zero.scaleY, 0.0001f)
    }

    @Test
    fun drawableMatrixParams_matchesWallpaperScaleModes() {
        // View 1200x800, Drawable 600x400 (same aspect 1.5)
        val fillHeight = computeDrawableMatrixParams(1200, 800, 600, 400, WallpaperScaleMode.FILL_HEIGHT)
        assertEquals(2f, fillHeight.scaleX, 0.0001f)
        assertEquals(2f, fillHeight.scaleY, 0.0001f)
        assertEquals(0f, fillHeight.translateX, 0.0001f)
        assertEquals(0f, fillHeight.translateY, 0.0001f)

        // View 1200x800, Drawable 1920x1080 -> FILL_WIDTH scales to width 1200, height 675, ty = (800-675)/2 = 62.5
        val fillWidth = computeDrawableMatrixParams(1200, 800, 1920, 1080, WallpaperScaleMode.FILL_WIDTH)
        assertEquals(1200f / 1920f, fillWidth.scaleX, 0.0001f)
        assertEquals(1200f / 1920f, fillWidth.scaleY, 0.0001f)
        assertEquals(0f, fillWidth.translateX, 0.0001f)
        assertEquals(62.5f, fillWidth.translateY, 0.0001f)

        val fillBounds = computeDrawableMatrixParams(1200, 800, 1920, 1080, WallpaperScaleMode.FILL_BOUNDS)
        assertEquals(1200f / 1920f, fillBounds.scaleX, 0.0001f)
        assertEquals(800f / 1080f, fillBounds.scaleY, 0.0001f)
        assertEquals(0f, fillBounds.translateX, 0.0001f)
        assertEquals(0f, fillBounds.translateY, 0.0001f)

        // View 1200x800 (1.5), Video 1920x1080 (16/9 = 1.7778) -> FILL_CROP picks FILL_HEIGHT
        val cropVideoWider = computeVideoTransformScale(1200, 800, 1920, 1080, WallpaperScaleMode.FILL_CROP)
        assertEquals((16f / 9f) / 1.5f, cropVideoWider.scaleX, 0.0001f)
        assertEquals(1f, cropVideoWider.scaleY, 0.0001f)

        // View 1920x720 (2.6667), Drawable 1920x1080 (1.7778) -> FILL_CROP scales to width (1.0), ty = (720-1080)/2 = -180
        val cropDrawableTaller = computeDrawableMatrixParams(1920, 720, 1920, 1080, WallpaperScaleMode.FILL_CROP)
        assertEquals(1f, cropDrawableTaller.scaleX, 0.0001f)
        assertEquals(1f, cropDrawableTaller.scaleY, 0.0001f)
        assertEquals(0f, cropDrawableTaller.translateX, 0.0001f)
        assertEquals(-180f, cropDrawableTaller.translateY, 0.0001f)
    }

    @Test
    fun resolveLiveVideoTextureVisibility_hidesTextureViewWhenPaused() {
        assertEquals(android.view.View.INVISIBLE, resolveLiveVideoTextureVisibility(paused = true))
        assertEquals(android.view.View.VISIBLE, resolveLiveVideoTextureVisibility(paused = false))
    }

    @Test
    fun nextLiveVideoSurfaceViewMountReady_waitsForFirstDrawAndWindowFocusAndUnmountsOnPause() {
        // Before first draw or without window focus on startup -> do not mount
        assertFalse(
            nextLiveVideoSurfaceViewMountReady(
                currentlyMounted = false,
                isFirstDrawComplete = false,
                isWindowFocused = true,
                effectivePaused = false,
            ),
        )
        assertFalse(
            nextLiveVideoSurfaceViewMountReady(
                currentlyMounted = false,
                isFirstDrawComplete = true,
                isWindowFocused = false,
                effectivePaused = false,
            ),
        )
        // Ready once first draw completed, window has focus, and not paused
        assertTrue(
            nextLiveVideoSurfaceViewMountReady(
                currentlyMounted = false,
                isFirstDrawComplete = true,
                isWindowFocused = true,
                effectivePaused = false,
            ),
        )
        // Transient focus loss while already mounted and not paused keeps SurfaceView mounted
        assertTrue(
            nextLiveVideoSurfaceViewMountReady(
                currentlyMounted = true,
                isFirstDrawComplete = true,
                isWindowFocused = false,
                effectivePaused = false,
            ),
        )
        // Pause immediately unmounts SurfaceView even when window is focused
        assertFalse(
            nextLiveVideoSurfaceViewMountReady(
                currentlyMounted = true,
                isFirstDrawComplete = true,
                isWindowFocused = true,
                effectivePaused = true,
            ),
        )
        // First draw loss also unmounts
        assertFalse(
            nextLiveVideoSurfaceViewMountReady(
                currentlyMounted = true,
                isFirstDrawComplete = false,
                isWindowFocused = true,
                effectivePaused = false,
            ),
        )
        // After HOME has focused once, remounting after an overlay closes must succeed even if
        // a desktop program window reclaimed focus before the resume debounce elapsed.
        assertTrue(
            nextLiveVideoSurfaceViewMountReady(
                currentlyMounted = false,
                isFirstDrawComplete = true,
                isWindowFocused = false,
                effectivePaused = false,
                allowWithoutFocus = true,
            ),
        )
        // Still waits for first draw and non-paused state even when allowWithoutFocus is true.
        assertFalse(
            nextLiveVideoSurfaceViewMountReady(
                currentlyMounted = false,
                isFirstDrawComplete = false,
                isWindowFocused = false,
                effectivePaused = false,
                allowWithoutFocus = true,
            ),
        )
        assertFalse(
            nextLiveVideoSurfaceViewMountReady(
                currentlyMounted = false,
                isFirstDrawComplete = true,
                isWindowFocused = false,
                effectivePaused = true,
                allowWithoutFocus = true,
            ),
        )
    }

    @Test
    fun shouldMountLiveVideoSurfaceView_requiresReadyNotFailedAndNotPaused() {
        assertTrue(shouldMountLiveVideoSurfaceView(playbackFailed = false, mountReady = true, effectivePaused = false))
        assertFalse(shouldMountLiveVideoSurfaceView(playbackFailed = true, mountReady = true, effectivePaused = false))
        assertFalse(shouldMountLiveVideoSurfaceView(playbackFailed = false, mountReady = false, effectivePaused = false))
        assertFalse(shouldMountLiveVideoSurfaceView(playbackFailed = false, mountReady = true, effectivePaused = true))
    }

    @Test
    fun resolveEffectiveLiveVideoPaused_pausesImmediatelyAndWaitsForResumeDebounce() {
        assertEquals(500L, LIVE_VIDEO_RESUME_DEBOUNCE_MS)
        assertTrue(resolveEffectiveLiveVideoPaused(paused = true, debouncedResumeReady = true))
        assertTrue(resolveEffectiveLiveVideoPaused(paused = true, debouncedResumeReady = false))
        assertTrue(resolveEffectiveLiveVideoPaused(paused = false, debouncedResumeReady = false))
        assertFalse(resolveEffectiveLiveVideoPaused(paused = false, debouncedResumeReady = true))
        assertFalse(
            resolveEffectiveLiveVideoPaused(
                paused = false,
                debouncedResumeReady = false,
                skipResumeDebounce = true,
            ),
        )
        assertTrue(
            resolveEffectiveLiveVideoPaused(
                paused = true,
                debouncedResumeReady = false,
                skipResumeDebounce = true,
            ),
        )
    }

    @Test
    fun virtualDisplayClose_skipsResumeDebounceWhileExternalAppKeepsIt() {
        assertEquals(0L, resolveLiveVideoResumeDelayMs(pausedByVirtualDisplay = true))
        assertEquals(LIVE_VIDEO_RESUME_DEBOUNCE_MS, resolveLiveVideoResumeDelayMs(pausedByVirtualDisplay = false))

        // VD opened -> marked as paused by VD
        val whileVdOpen = nextPausedByVirtualDisplay(
            currentlyPausedByVirtualDisplay = false,
            paused = true,
            hasVisibleVirtualDisplays = true,
            isActivityStarted = true,
            hiddenForExternalApp = false,
        )
        assertTrue(whileVdOpen)

        // Intermediate frame on VD close before activeAppPackage clears -> keeps VD flag
        val closingIntermediate = nextPausedByVirtualDisplay(
            currentlyPausedByVirtualDisplay = whileVdOpen,
            paused = true,
            hasVisibleVirtualDisplays = false,
            isActivityStarted = true,
            hiddenForExternalApp = false,
        )
        assertTrue(closingIntermediate)

        // Fullscreen external app takes over after VD -> resets VD flag so debounce applies on return
        val afterFullscreenTakeover = nextPausedByVirtualDisplay(
            currentlyPausedByVirtualDisplay = whileVdOpen,
            paused = true,
            hasVisibleVirtualDisplays = false,
            isActivityStarted = false,
            hiddenForExternalApp = false,
        )
        assertFalse(afterFullscreenTakeover)

        // Resumed -> resets VD flag
        val resumed = nextPausedByVirtualDisplay(
            currentlyPausedByVirtualDisplay = whileVdOpen,
            paused = false,
            hasVisibleVirtualDisplays = false,
            isActivityStarted = true,
            hiddenForExternalApp = false,
        )
        assertFalse(resumed)
    }

    @Test
    fun surfaceViewVideoLayout_matchesAllScaleModesWithoutBleedingOutsideContainer() {
        val fit = android.media.MediaCodec.VIDEO_SCALING_MODE_SCALE_TO_FIT
        val crop = android.media.MediaCodec.VIDEO_SCALING_MODE_SCALE_TO_FIT_WITH_CROPPING

        // FILL_CROP uses hardware center-crop at exact container bounds
        val fillCrop = computeSurfaceViewVideoLayout(1920, 720, 1920, 1080, WallpaperScaleMode.FILL_CROP)
        assertEquals(SurfaceViewVideoLayout(1920, 720, crop), fillCrop)

        // FILL_BOUNDS stretches to exact container bounds
        val fillBounds = computeSurfaceViewVideoLayout(1200, 800, 1920, 1080, WallpaperScaleMode.FILL_BOUNDS)
        assertEquals(SurfaceViewVideoLayout(1200, 800, fit), fillBounds)

        // FILL_HEIGHT with wider video crops horizontally inside exact container bounds
        val fillHeightWide = computeSurfaceViewVideoLayout(1200, 800, 1920, 1080, WallpaperScaleMode.FILL_HEIGHT)
        assertEquals(SurfaceViewVideoLayout(1200, 800, crop), fillHeightWide)

        // FILL_HEIGHT with narrower (portrait) video letterboxes horizontally inside container
        val fillHeightPortrait = computeSurfaceViewVideoLayout(1200, 800, 1080, 1920, WallpaperScaleMode.FILL_HEIGHT)
        assertEquals(SurfaceViewVideoLayout(450, 800, fit), fillHeightPortrait)
        assertTrue(fillHeightPortrait.widthPx <= 1200 && fillHeightPortrait.heightPx <= 800)

        // FILL_WIDTH with taller video (ultrawide container) crops vertically inside exact container bounds
        val fillWidthUltrawide = computeSurfaceViewVideoLayout(1920, 720, 1920, 1080, WallpaperScaleMode.FILL_WIDTH)
        assertEquals(SurfaceViewVideoLayout(1920, 720, crop), fillWidthUltrawide)

        // FILL_WIDTH with wider video letterboxes vertically inside container
        val fillWidthWide = computeSurfaceViewVideoLayout(1200, 800, 1920, 1080, WallpaperScaleMode.FILL_WIDTH)
        assertEquals(SurfaceViewVideoLayout(1200, 675, fit), fillWidthWide)
        assertTrue(fillWidthWide.widthPx <= 1200 && fillWidthWide.heightPx <= 800)

        // Unknown video dimensions before onPrepared default to crop for crop/fill modes, fit for FILL_BOUNDS
        assertEquals(
            SurfaceViewVideoLayout(1920, 1080, crop),
            computeSurfaceViewVideoLayout(1920, 1080, 0, 0, WallpaperScaleMode.FILL_CROP),
        )
        assertEquals(
            SurfaceViewVideoLayout(1920, 1080, fit),
            computeSurfaceViewVideoLayout(1920, 1080, 0, 0, WallpaperScaleMode.FILL_BOUNDS),
        )
    }

    @Test
    fun pixelCopySafetyGuard_disablesApi28AndBelowAndAllowsApi29Plus() {
        assertFalse(isPixelCopySafeOnApiLevel(28))
        assertFalse(isPixelCopySafeOnApiLevel(27))
        assertTrue(isPixelCopySafeOnApiLevel(29))
        assertTrue(isPixelCopySafeOnApiLevel(36))
    }

    @Test
    fun resolveLiveVideoUseSurfaceView_forcesTextureViewOnlyWhenLiveAmbilightActiveOnApi28() {
        // API 28 with live animated ambilight enabled -> must fall back to TextureView (no PixelCopy)
        assertFalse(
            resolveLiveVideoUseSurfaceView(
                surfaceViewSettingEnabled = true,
                ambilightMode = WallpaperAmbilightMode.EDGE_GRADIENT,
                ambilightAnimateLive = true,
                sdkInt = 28,
            ),
        )
        assertFalse(
            resolveLiveVideoUseSurfaceView(
                surfaceViewSettingEnabled = true,
                ambilightMode = WallpaperAmbilightMode.BLURRED_WALLPAPER,
                ambilightAnimateLive = true,
                sdkInt = 28,
            ),
        )
        // API 28 with static ambilight or ambilight OFF -> SurfaceView remains enabled
        assertTrue(
            resolveLiveVideoUseSurfaceView(
                surfaceViewSettingEnabled = true,
                ambilightMode = WallpaperAmbilightMode.EDGE_GRADIENT,
                ambilightAnimateLive = false,
                sdkInt = 28,
            ),
        )
        assertTrue(
            resolveLiveVideoUseSurfaceView(
                surfaceViewSettingEnabled = true,
                ambilightMode = WallpaperAmbilightMode.OFF,
                ambilightAnimateLive = true,
                sdkInt = 28,
            ),
        )
        // API 29+ with live animated ambilight -> SurfaceView allowed
        assertTrue(
            resolveLiveVideoUseSurfaceView(
                surfaceViewSettingEnabled = true,
                ambilightMode = WallpaperAmbilightMode.BLURRED_WALLPAPER,
                ambilightAnimateLive = true,
                sdkInt = 29,
            ),
        )
        // User explicitly disabled SurfaceView -> always false
        assertFalse(
            resolveLiveVideoUseSurfaceView(
                surfaceViewSettingEnabled = false,
                ambilightMode = WallpaperAmbilightMode.OFF,
                ambilightAnimateLive = false,
                sdkInt = 29,
            ),
        )
    }
}
