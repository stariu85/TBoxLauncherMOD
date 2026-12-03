package vad.dashing.tbox.ui.launcher

import androidx.media3.common.MimeTypes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LauncherWallpaperTranscoderTest {

    @Test
    fun targetHeight_usesMeasuredDesktopBounds() {
        assertEquals(
            947,
            computeWallpaperVideoTargetHeight(
                topHeaderBottomPx = 51,
                bottomBarTopPx = 998,
                screenHeightPx = 1080,
                fallbackTopPx = 40,
                fallbackBottomPx = 65,
            ),
        )
    }

    @Test
    fun targetHeight_usesConfiguredBarsWhenMeasurementsAreUnavailable() {
        assertEquals(
            975,
            computeWallpaperVideoTargetHeight(
                topHeaderBottomPx = 0,
                bottomBarTopPx = 0,
                screenHeightPx = 1080,
                fallbackTopPx = 40,
                fallbackBottomPx = 65,
            ),
        )
    }

    @Test
    fun targetHeight_neverReturnsUnsupportedNonPositiveHeight() {
        assertEquals(
            2,
            computeWallpaperVideoTargetHeight(
                topHeaderBottomPx = 0,
                bottomBarTopPx = 0,
                screenHeightPx = 80,
                fallbackTopPx = 40,
                fallbackBottomPx = 65,
            ),
        )
    }

    @Test
    fun transcodeSpec_fitsInside1080pWithoutUpscalingAcrossAspectRatios() {
        // Unknown source falls back to 1920x1080
        assertEquals(
            WallpaperVideoTranscodeSpec(
                targetWidthPx = 1920,
                targetHeightPx = 1080,
                keepSourceResolution = false,
            ),
            resolveWallpaperVideoTranscodeSpec(
                floatingUiEnabled = true,
                topHeaderBottomPx = 51,
                bottomBarTopPx = 998,
                screenHeightPx = 1080,
                fallbackTopPx = 40,
                fallbackBottomPx = 65,
            ),
        )

        // Exact 1920x1080 stays 1920x1080
        assertEquals(
            WallpaperVideoTranscodeSpec(
                targetWidthPx = 1920,
                targetHeightPx = 1080,
                keepSourceResolution = true,
            ),
            resolveWallpaperVideoTranscodeSpec(
                floatingUiEnabled = true,
                topHeaderBottomPx = 51,
                bottomBarTopPx = 998,
                screenHeightPx = 1080,
                fallbackTopPx = 40,
                fallbackBottomPx = 65,
                sourceWidthPx = 1920,
                sourceHeightPx = 1080,
            ),
        )

        // Ultrawide 2560x1080 -> width 1920 with proportional height 810
        assertEquals(
            WallpaperVideoTranscodeSpec(
                targetWidthPx = 1920,
                targetHeightPx = 810,
                keepSourceResolution = false,
            ),
            resolveWallpaperVideoTranscodeSpec(
                floatingUiEnabled = true,
                topHeaderBottomPx = 51,
                bottomBarTopPx = 998,
                screenHeightPx = 1080,
                fallbackTopPx = 40,
                fallbackBottomPx = 65,
                sourceWidthPx = 2560,
                sourceHeightPx = 1080,
            ),
        )

        // 4K 3840x2160 -> width 1920 with proportional height 1080
        assertEquals(
            WallpaperVideoTranscodeSpec(
                targetWidthPx = 1920,
                targetHeightPx = 1080,
                keepSourceResolution = false,
            ),
            resolveWallpaperVideoTranscodeSpec(
                floatingUiEnabled = true,
                topHeaderBottomPx = 51,
                bottomBarTopPx = 998,
                screenHeightPx = 1080,
                fallbackTopPx = 40,
                fallbackBottomPx = 65,
                sourceWidthPx = 3840,
                sourceHeightPx = 2160,
            ),
        )

        // 16:10 1920x1200 -> fits height 1080 with proportional width 1728 (never exceeds 1080p)
        assertEquals(
            WallpaperVideoTranscodeSpec(
                targetWidthPx = 1728,
                targetHeightPx = 1080,
                keepSourceResolution = false,
            ),
            resolveWallpaperVideoTranscodeSpec(
                floatingUiEnabled = true,
                topHeaderBottomPx = 51,
                bottomBarTopPx = 998,
                screenHeightPx = 1080,
                fallbackTopPx = 40,
                fallbackBottomPx = 65,
                sourceWidthPx = 1920,
                sourceHeightPx = 1200,
            ),
        )

        // Vertical 9:16 1080x1920 -> downscaled to 608x1080 (never upscaled to 1920x3414)
        assertEquals(
            WallpaperVideoTranscodeSpec(
                targetWidthPx = 608,
                targetHeightPx = 1080,
                keepSourceResolution = false,
            ),
            resolveWallpaperVideoTranscodeSpec(
                floatingUiEnabled = true,
                topHeaderBottomPx = 51,
                bottomBarTopPx = 998,
                screenHeightPx = 1080,
                fallbackTopPx = 40,
                fallbackBottomPx = 65,
                sourceWidthPx = 1080,
                sourceHeightPx = 1920,
            ),
        )

        // Smaller on all sides -> keep even dimensions as-is; odd dimensions align down to even
        assertEquals(
            WallpaperVideoTranscodeSpec(
                targetWidthPx = 1280,
                targetHeightPx = 720,
                keepSourceResolution = true,
            ),
            resolveWallpaperVideoTranscodeSpec(
                floatingUiEnabled = true,
                topHeaderBottomPx = 51,
                bottomBarTopPx = 998,
                screenHeightPx = 1080,
                fallbackTopPx = 40,
                fallbackBottomPx = 65,
                sourceWidthPx = 1280,
                sourceHeightPx = 720,
            ),
        )
        assertEquals(
            WallpaperVideoTranscodeSpec(
                targetWidthPx = 800,
                targetHeightPx = 600,
                keepSourceResolution = false,
            ),
            resolveWallpaperVideoTranscodeSpec(
                floatingUiEnabled = true,
                topHeaderBottomPx = 51,
                bottomBarTopPx = 998,
                screenHeightPx = 1080,
                fallbackTopPx = 40,
                fallbackBottomPx = 65,
                sourceWidthPx = 801,
                sourceHeightPx = 601,
            ),
        )
    }

    @Test
    fun transcodeSpec_isIdenticalForClassicAndModernStyles() {
        val sampleSources = listOf(
            null to null,
            1920 to 1080,
            3840 to 1600,
            1080 to 1920,
            1280 to 720,
        )
        for ((w, h) in sampleSources) {
            val classic = resolveWallpaperVideoTranscodeSpec(
                floatingUiEnabled = false,
                topHeaderBottomPx = 51,
                bottomBarTopPx = 998,
                screenHeightPx = 1080,
                fallbackTopPx = 40,
                fallbackBottomPx = 65,
                sourceWidthPx = w,
                sourceHeightPx = h,
            )
            val modern = resolveWallpaperVideoTranscodeSpec(
                floatingUiEnabled = true,
                topHeaderBottomPx = 51,
                bottomBarTopPx = 998,
                screenHeightPx = 1080,
                fallbackTopPx = 40,
                fallbackBottomPx = 65,
                sourceWidthPx = w,
                sourceHeightPx = h,
            )
            assertEquals("Mismatch for source ${w}x$h", modern, classic)
        }
    }

    @Test
    fun safeAlignedFallbackSpec_alignsTo16AndFitsWithin1920x1072() {
        assertEquals(
            WallpaperVideoTranscodeSpec(
                targetWidthPx = 1920,
                targetHeightPx = 1072,
                keepSourceResolution = false,
            ),
            buildSafeAlignedTranscodeSpec(
                WallpaperVideoTranscodeSpec(targetWidthPx = 1920, targetHeightPx = 1080, keepSourceResolution = true),
                sourceWidthPx = 1920,
                sourceHeightPx = 1080,
            ),
        )
        assertEquals(
            WallpaperVideoTranscodeSpec(
                targetWidthPx = 1920,
                targetHeightPx = 800,
                keepSourceResolution = false,
            ),
            buildSafeAlignedTranscodeSpec(
                WallpaperVideoTranscodeSpec(targetWidthPx = 1920, targetHeightPx = 810, keepSourceResolution = false),
            ),
        )
        assertEquals(
            WallpaperVideoTranscodeSpec(
                targetWidthPx = 592,
                targetHeightPx = 1072,
                keepSourceResolution = false,
            ),
            buildSafeAlignedTranscodeSpec(
                WallpaperVideoTranscodeSpec(targetWidthPx = 1920, targetHeightPx = 3414, keepSourceResolution = false),
            ),
        )
    }

    @Test
    fun targetBitrate_scalesWithResolutionAndStaysWithinBounds() {
        assertEquals(WALLPAPER_VIDEO_MAX_BITRATE_BPS, computeWallpaperVideoTargetBitrateBps(1920, 1080))
        assertEquals(WALLPAPER_VIDEO_MIN_BITRATE_BPS, computeWallpaperVideoTargetBitrateBps(640, 360))
        val bitrate720p = computeWallpaperVideoTargetBitrateBps(1280, 720)
        assertTrue(bitrate720p in WALLPAPER_VIDEO_MIN_BITRATE_BPS..WALLPAPER_VIDEO_MAX_BITRATE_BPS)
    }

    @Test
    fun shouldForceReencode_detectsNonCompatibleOrHeavySources() {
        val cleanH264 = WallpaperVideoSourceInfo(
            width = 1920,
            height = 1080,
            frameRate = 30f,
            isHdr = false,
            mime = MimeTypes.VIDEO_H264,
            bitrateBps = 6_000_000,
            isHighBitDepth = false,
        )
        assertFalse(shouldForceWallpaperVideoReencode(cleanH264))
        assertTrue(shouldForceWallpaperVideoReencode(null))
        assertTrue(shouldForceWallpaperVideoReencode(cleanH264.copy(mime = MimeTypes.VIDEO_H265)))
        assertTrue(shouldForceWallpaperVideoReencode(cleanH264.copy(isHdr = true)))
        assertTrue(shouldForceWallpaperVideoReencode(cleanH264.copy(isHighBitDepth = true)))
        assertTrue(shouldForceWallpaperVideoReencode(cleanH264.copy(frameRate = 60f)))
        assertTrue(shouldForceWallpaperVideoReencode(cleanH264.copy(bitrateBps = 25_000_000)))
        assertTrue(shouldForceWallpaperVideoReencode(cleanH264.copy(bitrateBps = 0)))
    }

    @Test
    fun attemptPlan_keeps30FpsCapOnFallbacksBeforeNocapFallback() {
        val spec = WallpaperVideoTranscodeSpec(1920, 1080, keepSourceResolution = false)
        val source60fps = WallpaperVideoSourceInfo(
            width = 3840,
            height = 2160,
            frameRate = 60f,
            isHdr = false,
            mime = MimeTypes.VIDEO_H265,
            bitrateBps = 20_000_000,
        )
        val plan60 = buildWallpaperTranscodeAttemptPlan(spec, source60fps)
        assertEquals(
            listOf("primary", "hardware_safe", "hardware_safe_nocap", "software_h264", "software_h264_nocap"),
            plan60.map { it.name },
        )
        assertTrue(plan60[0].capFrameRate)
        assertTrue(plan60[1].capFrameRate)
        assertFalse(plan60[2].capFrameRate)
        assertTrue(plan60[3].capFrameRate)
        assertFalse(plan60[4].capFrameRate)
        assertTrue(plan60.all { it.forceHdrToSdr })

        val source30fps = source60fps.copy(frameRate = 30f)
        val plan30 = buildWallpaperTranscodeAttemptPlan(spec, source30fps)
        assertEquals(
            listOf("primary", "hardware_safe", "software_h264"),
            plan30.map { it.name },
        )
        assertTrue(plan30.none { it.capFrameRate })
    }

    @Test
    fun floatingWallpaperScaleMode_fillsEntireScreenWithoutBars() {
        // Wider than 16:9 (1920x810 or 1280x540) -> FILL_HEIGHT
        assertEquals(
            WallpaperScaleMode.FILL_HEIGHT,
            resolveFloatingWallpaperScaleModeForDimensions(1920, 810, 1920, 1080),
        )
        assertEquals(
            WallpaperScaleMode.FILL_HEIGHT,
            resolveFloatingWallpaperScaleModeForDimensions(1280, 540, 1920, 1080),
        )
        // Exact 16:9 (1280x720) -> FILL_HEIGHT
        assertEquals(
            WallpaperScaleMode.FILL_HEIGHT,
            resolveFloatingWallpaperScaleModeForDimensions(1280, 720, 1920, 1080),
        )
        // Taller than 16:9 (800x600 or 1920x1200) -> FILL_WIDTH
        assertEquals(
            WallpaperScaleMode.FILL_WIDTH,
            resolveFloatingWallpaperScaleModeForDimensions(800, 600, 1920, 1080),
        )
        assertEquals(
            WallpaperScaleMode.FILL_WIDTH,
            resolveFloatingWallpaperScaleModeForDimensions(1920, 1200, 1920, 1080),
        )
    }

    @Test
    fun candidate_usesTranscodedFileOnlyAfterSuccessfulExportAndValidation() {
        assertEquals(
            WallpaperVideoCandidate.TRANSCODED,
            selectWallpaperVideoCandidate(exportSucceeded = true, outputValid = true),
        )
        assertEquals(
            WallpaperVideoCandidate.ORIGINAL,
            selectWallpaperVideoCandidate(exportSucceeded = false, outputValid = false),
        )
        assertEquals(
            WallpaperVideoCandidate.ORIGINAL,
            selectWallpaperVideoCandidate(exportSucceeded = true, outputValid = false),
        )
        assertEquals(
            WallpaperVideoCandidate.ORIGINAL,
            selectWallpaperVideoCandidate(exportSucceeded = false, outputValid = true),
        )
    }
}
