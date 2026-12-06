package vad.dashing.tbox.ui.launcher

import org.junit.Assert.assertEquals
import org.junit.Test

class LauncherTopShadeGridTest {

    @Test
    fun defaultGridKeepsOriginalCellSizeAndGap() {
        assertEquals(6, LauncherTopShadeConfigStore.GRID_SIZE_MIN)

        val metrics = calculateTopShadeGridAxisMetrics(
            availableSizePx = 1266f,
            cellCount = 12,
            maxCellCount = 12,
            baseGapPx = 6f,
        )

        assertEquals(100f, metrics.cellSizePx, 0.001f)
        assertEquals(0f, metrics.outerMarginPx, 0.001f)
        assertEquals(6f, metrics.gapPx, 0.001f)
    }

    @Test
    fun reducedGridKeepsCellSizeAndFillsAvailableSpace() {
        val defaultMetrics = calculateTopShadeGridAxisMetrics(1266f, 12, 12, 6f)
        val reducedMetrics = calculateTopShadeGridAxisMetrics(1266f, 6, 12, 6f)

        assertEquals(defaultMetrics.cellSizePx, reducedMetrics.cellSizePx, 0.001f)
        val occupiedSize = 2 * reducedMetrics.outerMarginPx +
            6 * reducedMetrics.cellSizePx +
            5 * reducedMetrics.gapPx
        assertEquals(1266f, occupiedSize, 0.001f)
    }

    @Test
    fun reducedGridKeepsTileSizeAndClampsPosition() {
        val tile = TopShadeTileSpec(
            id = "wide",
            title = "Wide",
            type = TopShadeTileType.SYSTEM_TOGGLE,
            actionKey = "brightness",
            spanX = 4,
            spanY = 2,
            col = 8,
            row = 10,
        )

        val fitted = LauncherTopShadeConfigStore.ensureValidGridCoordinates(listOf(tile), 6, 6).single()

        assertEquals(4, fitted.spanX)
        assertEquals(2, fitted.spanY)
        assertEquals(0, fitted.col)
        assertEquals(0, fitted.row)
    }
}
