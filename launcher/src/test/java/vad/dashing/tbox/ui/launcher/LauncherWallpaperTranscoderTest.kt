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
