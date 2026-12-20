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

    @Test
    fun resizeHomeItem2DRespectsStandardWidgetSizeConstraint() {
        val vehicleStatusWidget = LauncherHomeItem.CustomWidget(
            widgetId = BUILTIN_VEHICLE_STATUS_WIDGET_ID,
            col = 0,
            row = 0,
            spanX = 1,
            spanY = 1,
            slotIndex = 0,
        )
        val vehicleStatusSpec = buildBuiltinVehicleStatusWidgetSpec("Vehicle status")
        val vsItems = listOf(vehicleStatusWidget)
        // 3x2 snaps to 2x1 for Vehicle status (only 1x1 / 2x1 allowed)
        val snappedVs = resizeHomeItem2D(vsItems, vehicleStatusWidget, newSpanX = 3, newSpanY = 2, gridColumns = 13, spec = vehicleStatusSpec)
            .filterIsInstance<LauncherHomeItem.CustomWidget>()
            .single()
        assertEquals(2, snappedVs.spanX)
        assertEquals(1, snappedVs.spanY)
        val resizedVs2x1 = resizeHomeItem2D(vsItems, vehicleStatusWidget, newSpanX = 2, newSpanY = 1, gridColumns = 13, spec = vehicleStatusSpec)
            .filterIsInstance<LauncherHomeItem.CustomWidget>()
            .single()
        assertEquals(2, resizedVs2x1.spanX)
        assertEquals(1, resizedVs2x1.spanY)

        // Settings widget is freely resizable
        val settingsWidget = LauncherHomeItem.CustomWidget(
            widgetId = BUILTIN_SETTINGS_WIDGET_ID,
            col = 0,
            row = 0,
            spanX = 3,
            spanY = 1,
            slotIndex = 0,
        )
        val settingsSpec = buildBuiltinSettingsWidgetSpec("Settings")
        val settingsItems = listOf(settingsWidget)

        val resized2x1 = resizeHomeItem2D(settingsItems, settingsWidget, newSpanX = 2, newSpanY = 1, gridColumns = 13, spec = settingsSpec)
            .filterIsInstance<LauncherHomeItem.CustomWidget>()
            .single()
        assertEquals(2, resized2x1.spanX)
        assertEquals(1, resized2x1.spanY)

        val resized4x2 = resizeHomeItem2D(settingsItems, settingsWidget, newSpanX = 4, newSpanY = 2, gridColumns = 13, spec = settingsSpec)
            .filterIsInstance<LauncherHomeItem.CustomWidget>()
            .single()
        assertEquals(4, resized4x2.spanX)
        assertEquals(2, resized4x2.spanY)

        val resized1x4 = resizeHomeItem2D(settingsItems, settingsWidget, newSpanX = 1, newSpanY = 4, gridColumns = 13, spec = settingsSpec)
            .filterIsInstance<LauncherHomeItem.CustomWidget>()
            .single()
        assertEquals(1, resized1x4.spanX)
        assertEquals(4, resized1x4.spanY)
    }

    @Test
    fun proportionalGridCellsFillAvailableBoundsWithEqualSteps() {
        val availWidth = 1000f
        val availHeight = 600f
        val cols = 6
        val rows = 4
        val gap = 6f

        val geom = computeDesktopGridGeometry(
            availWidthPx = availWidth,
            availHeightPx = availHeight,
            gridColumns = cols,
            gridRows = rows,
            maxOccupiedRowEnd = rows,
            colGapPx = gap,
            rowGapPx = gap,
        )
        assertEquals(availHeight, geom.canvasHeightPx, 0.01f)

        val cellLefts = (0 until cols).map { c -> c * (geom.cellWidthPx + gap) }
        assertEquals(0f, cellLefts.first(), 0.01f)
        assertEquals(availWidth, cellLefts.last() + geom.cellWidthPx, 0.01f)
        val expectedStepX = geom.cellWidthPx + gap
        for (i in 1 until cellLefts.size) {
            assertEquals(expectedStepX, cellLefts[i] - cellLefts[i - 1], 0.01f)
        }

        val cellTops = (0 until rows).map { r -> r * (geom.cellHeightPx + gap) }
        assertEquals(0f, cellTops.first(), 0.01f)
        assertEquals(availHeight, cellTops.last() + geom.cellHeightPx, 0.01f)
        val expectedStepY = geom.cellHeightPx + gap
        for (i in 1 until cellTops.size) {
            assertEquals(expectedStepY, cellTops[i] - cellTops[i - 1], 0.01f)
        }
    }

    @Test
    fun desktopTopWidgetsMigrationShiftsExistingItemsAndInsertsFiveTopWidgetsOnce() {
        val existingItems = listOf(
            LauncherHomeItem.App(packageName = "pkg.nav", slotIndex = 0),
            LauncherHomeItem.CustomWidget(
                widgetId = "w1",
                col = 2,
                row = 1,
                spanX = 3,
                spanY = 2,
                slotIndex = 1 * 12 + 2,
            ),
        )

        val result = LauncherFirstInstallDefaults.migrateHomeItemsForDesktopTopWidgets(
            existingItems = existingItems,
            oldCols = 12,
            oldRows = 10,
            oldAutostartKey = "app:pkg.nav@0",
        )
        assertTrue(result.migrated)
        assertEquals(13, result.newCols)
        assertEquals(11, result.newRows)
        assertEquals("app:pkg.nav@13", result.autostartKey)

        val topRowWidgets = result.items.filterIsInstance<LauncherHomeItem.CustomWidget>().filter { it.row == 0 }
        assertEquals(5, topRowWidgets.size)
        assertEquals(STANDARD_DESKTOP_BUILTIN_WIDGET_IDS, topRowWidgets.map { it.widgetId }.toSet())

        val shiftedApp = result.items.filterIsInstance<LauncherHomeItem.App>().single()
        assertEquals(13, shiftedApp.slotIndex) // col 0, row 1 in 13-col grid

        val shiftedWidget = result.items.filterIsInstance<LauncherHomeItem.CustomWidget>().first { it.widgetId == "w1" }
        assertEquals(2, shiftedWidget.col)
        assertEquals(2, shiftedWidget.row)
        assertEquals(2 * 13 + 2, shiftedWidget.slotIndex)

        // Running again on already-migrated items is a no-op
        val secondRun = LauncherFirstInstallDefaults.migrateHomeItemsForDesktopTopWidgets(
            existingItems = result.items,
            oldCols = result.newCols,
            oldRows = result.newRows,
            oldAutostartKey = result.autostartKey,
        )
        assertFalse(secondRun.migrated)
        assertEquals(result.items, secondRun.items)
    }
}
