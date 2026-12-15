package vad.dashing.tbox.ui.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LauncherHomeGrid2DTest {

    @Test
    fun widget2x2OccupiedCellsAndCollisionDetection() {
        val widget = LauncherHomeItem.CustomWidget(
            widgetId = "w1",
            col = 1,
            row = 1,
            spanX = 2,
            spanY = 2,
            slotIndex = 1 * 4 + 1,
        )
        val cells = homeItemOccupiedCells2D(widget, gridColumns = 4)
        assertEquals(listOf(1 to 1, 2 to 1, 1 to 2, 2 to 2), cells)

        val items = listOf(widget)
        assertFalse(canPlaceHomeItem2D(col = 2, row = 2, spanX = 1, spanY = 1, gridColumns = 4, items = items))
        assertTrue(canPlaceHomeItem2D(col = 0, row = 0, spanX = 1, spanY = 1, gridColumns = 4, items = items))
        assertFalse(canPlaceHomeItem2D(col = 3, row = 0, spanX = 2, spanY = 1, gridColumns = 4, items = items))
    }

    @Test
    fun findAvailableAreaRespectsMultiCellWidgets() {
        val widget = LauncherHomeItem.CustomWidget(widgetId = "w1", col = 0, row = 0, spanX = 2, spanY = 2, slotIndex = 0)
        val app = LauncherHomeItem.App("pkg.a", slotIndex = 2)
        val items = listOf(widget, app)

        val area2x2 = findAvailableArea2D(items, spanX = 2, spanY = 2, gridColumns = 4)
        assertNotNull(area2x2)
        // Row 0 cols 0..2 are occupied (0..1 by widget, 2 by app), so 2x2 can't fit on row 0, col 2..3 -> fits at col 2, row 1!
        assertEquals(2 to 1, area2x2)
    }

    @Test
    fun moveHomeItem2DHandlesFreeMoveSingleSwapAndMultiOverlapRejection() {
        val widget = LauncherHomeItem.CustomWidget(widgetId = "w1", col = 0, row = 0, spanX = 2, spanY = 2, slotIndex = 0)
        val appA = LauncherHomeItem.App("pkg.a", slotIndex = 2) // col 2, row 0
        val appB = LauncherHomeItem.App("pkg.b", slotIndex = 6) // col 2, row 1
        val appFree = LauncherHomeItem.App("pkg.free", slotIndex = 3) // col 3, row 0

        val items = listOf(widget, appA, appB, appFree)

        // Trying to move 2x2 widget onto col 1 (overlapping both appA and appB) must be rejected
        assertFalse(canMoveHomeItem2D(items, widget, targetCol = 1, targetRow = 0, gridColumns = 4))
        assertEquals(items, moveHomeItem2D(items, widget, targetCol = 1, targetRow = 0, gridColumns = 4))

        // Moving 2x2 widget to empty (0, 2) succeeds
        assertTrue(canMoveHomeItem2D(items, widget, targetCol = 0, targetRow = 2, gridColumns = 4))
        val moved = moveHomeItem2D(items, widget, targetCol = 0, targetRow = 2, gridColumns = 4)
        val movedWidget = moved.filterIsInstance<LauncherHomeItem.CustomWidget>().single()
        assertEquals(0, movedWidget.col)
        assertEquals(2, movedWidget.row)
        assertEquals(8, movedWidget.slotIndex)

        // Swapping two 1x1 apps
        val swapped = moveHomeItem2D(items, appA, targetCol = 3, targetRow = 0, gridColumns = 4)
        assertEquals(3, swapped.filterIsInstance<LauncherHomeItem.App>().first { it.packageName == "pkg.a" }.slotIndex)
        assertEquals(2, swapped.filterIsInstance<LauncherHomeItem.App>().first { it.packageName == "pkg.free" }.slotIndex)
    }

    @Test
    fun resizeHomeItem2DRespectsCollisionsAndBounds() {
        val widget = LauncherHomeItem.CustomWidget(widgetId = "w1", col = 0, row = 0, spanX = 2, spanY = 1, slotIndex = 0)
        val blocker = LauncherHomeItem.App("pkg.block", slotIndex = 2) // col 2, row 0
        val items = listOf(widget, blocker)

        // Expanding width into blocker (col 2, row 0) must be rejected
        val rejectedX = resizeHomeItem2D(items, widget, newSpanX = 3, newSpanY = 1, gridColumns = 4)
        assertEquals(items, rejectedX)

        // Expanding height downward where row 1 is free must succeed
        val expandedY = resizeHomeItem2D(items, widget, newSpanX = 2, newSpanY = 3, gridColumns = 4)
        val resized = expandedY.filterIsInstance<LauncherHomeItem.CustomWidget>().single()
        assertEquals(2, resized.spanX)
        assertEquals(3, resized.spanY)
    }
}
