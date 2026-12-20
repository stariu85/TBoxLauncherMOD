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

    @Test
    fun findFirstAvailableTopShadeCellSkipsOccupiedRegions() {
        val tiles = listOf(
            TopShadeTileSpec(
                id = "a",
                title = "A",
                type = TopShadeTileType.CAR_CONTROL,
                actionKey = "acc",
                spanX = 4,
                spanY = 2,
                col = 0,
                row = 0,
            ),
            TopShadeTileSpec(
                id = "b",
                title = "B",
                type = TopShadeTileType.CAR_CONTROL,
                actionKey = "ngp",
                spanX = 2,
                spanY = 2,
                col = 4,
                row = 0,
            ),
        )

        val found = findFirstAvailableTopShadeCell(tiles, spanX = 3, spanY = 2, numCols = 8, numRows = 8)
        assertEquals(0 to 2, found)
    }

    @Test
    fun resizeTopShadeTileClampsToGridLimits() {
        val tiles = listOf(
            TopShadeTileSpec(
                id = "cw_1",
                title = "Custom",
                type = TopShadeTileType.CUSTOM_WIDGET,
                actionKey = "custom_widget:w1",
                spanX = 2,
                spanY = 2,
                col = 5,
                row = 4,
            ),
        )

        val resized = resizeTopShadeTile(
            tiles = tiles,
            tileId = "cw_1",
            newSpanX = 10,
            newSpanY = 10,
            numCols = 8,
            numRows = 6,
        ).single()

        assertEquals(3, resized.spanX)
        assertEquals(2, resized.spanY)
    }

    @Test
    fun cornerRadiusDefaultsMatchCurrentShapeAndBounds() {
        assertEquals(4, LauncherTopShadeConfigStore.CORNER_RADIUS_MIN)
        assertEquals(80, LauncherTopShadeConfigStore.CORNER_RADIUS_MAX)
        assertEquals(30, LauncherTopShadeConfigStore.CORNER_RADIUS_DEFAULT)
    }
}
