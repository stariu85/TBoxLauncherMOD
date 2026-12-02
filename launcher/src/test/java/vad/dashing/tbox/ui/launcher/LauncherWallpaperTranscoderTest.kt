package vad.dashing.tbox.ui.launcher

import org.junit.Assert.assertEquals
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
    fun transcodeSpec_floatingUi_handlesExactMatchProportionalAndSmallerSources() {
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

        // Exact 1920x1080 stays 1920x1080 without cropping/scaling Presentation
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

        // 16:10 1920x1200 -> width 1920 with proportional height 1200
        assertEquals(
            WallpaperVideoTranscodeSpec(
                targetWidthPx = 1920,
                targetHeightPx = 1200,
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

        // Smaller on all sides -> keep resolution as-is (aligned to even if odd)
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
                keepSourceResolution = true,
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
    fun transcodeSpec_nonFloatingUi_usesEvenAlignedDesktopHeight() {
        assertEquals(
            WallpaperVideoTranscodeSpec(
                targetWidthPx = null,
                targetHeightPx = 946,
                keepSourceResolution = false,
            ),
            resolveWallpaperVideoTranscodeSpec(
                floatingUiEnabled = false,
                topHeaderBottomPx = 51,
                bottomBarTopPx = 998,
                screenHeightPx = 1080,
                fallbackTopPx = 40,
                fallbackBottomPx = 65,
                sourceWidthPx = 1920,
                sourceHeightPx = 1080,
            ),
        )
    }

    @Test
    fun safeAlignedFallbackSpec_alignsTo16AndCapsLongSide() {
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
                targetWidthPx = 1072,
                targetHeightPx = 1920,
                keepSourceResolution = false,
            ),
            buildSafeAlignedTranscodeSpec(
                WallpaperVideoTranscodeSpec(targetWidthPx = 1920, targetHeightPx = 3414, keepSourceResolution = false),
            ),
        )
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
