package vad.dashing.tbox.ui.launcher

import java.util.concurrent.atomic.AtomicLong
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import vad.dashing.tbox.BackgroundService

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
    fun programWindowDefaultsTo2x3AndSupportsGridResizeAndMove() {
        val window = LauncherHomeItem.ProgramWindow(
            windowId = "window-1",
            packageName = "pkg.maps",
            col = 1,
            row = 1,
        )
        assertEquals(2, homeItemSpanX(window, gridColumns = 4))
        assertEquals(3, homeItemSpanY(window))
        assertEquals(
            listOf(1 to 1, 2 to 1, 1 to 2, 2 to 2, 1 to 3, 2 to 3),
            homeItemOccupiedCells2D(window, gridColumns = 4),
        )

        val resized = resizeHomeItem2D(
            items = listOf(window),
            item = window,
            newSpanX = 3,
            newSpanY = 2,
            gridColumns = 4,
        ).filterIsInstance<LauncherHomeItem.ProgramWindow>().single()
        assertEquals(3, resized.spanX)
        assertEquals(2, resized.spanY)

        val moved = moveHomeItem2D(
            items = listOf(window),
            item = window,
            targetCol = 2,
            targetRow = 3,
            gridColumns = 4,
        ).filterIsInstance<LauncherHomeItem.ProgramWindow>().single()
        assertEquals(2, moved.col)
        assertEquals(3, moved.row)
        assertEquals(3 * 4 + 2, moved.slotIndex)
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

    @Test
    fun resolveHomePageSwipeTarget_requiresLongSwipeAndClampsBounds() {
        val threshold = 200f
        // Short swipes stay on the same page
        assertEquals(1, resolveHomePageSwipeTarget(currentPage = 1, pageCount = 3, totalDragX = -199f, longSwipeThresholdPx = threshold))
        assertEquals(1, resolveHomePageSwipeTarget(currentPage = 1, pageCount = 3, totalDragX = 199f, longSwipeThresholdPx = threshold))
        // Long swipes advance/go back by one page
        assertEquals(2, resolveHomePageSwipeTarget(currentPage = 1, pageCount = 3, totalDragX = -200f, longSwipeThresholdPx = threshold))
        assertEquals(0, resolveHomePageSwipeTarget(currentPage = 1, pageCount = 3, totalDragX = 200f, longSwipeThresholdPx = threshold))
        // Clamps at first and last page
        assertEquals(0, resolveHomePageSwipeTarget(currentPage = 0, pageCount = 3, totalDragX = 500f, longSwipeThresholdPx = threshold))
        assertEquals(2, resolveHomePageSwipeTarget(currentPage = 2, pageCount = 3, totalDragX = -500f, longSwipeThresholdPx = threshold))
    }

    @Test
    fun multiPageDesktopStorageKeysPreservePageZeroLegacyKeys() {
        assertEquals(3, HOME_PAGE_COUNT)
        assertEquals(0, LauncherAppConfigStore.normalizeHomePage(-5))
        assertEquals(0, LauncherAppConfigStore.normalizeHomePage(0))
        assertEquals(1, LauncherAppConfigStore.normalizeHomePage(1))
        assertEquals(2, LauncherAppConfigStore.normalizeHomePage(2))
        assertEquals(2, LauncherAppConfigStore.normalizeHomePage(9))

        assertEquals("home_items_json", LauncherHomeStore.homeItemsKeyForPage(0))
        assertEquals("home_items_json_page_1", LauncherHomeStore.homeItemsKeyForPage(1))
        assertEquals("home_items_json_page_2", LauncherHomeStore.homeItemsKeyForPage(2))

        assertEquals("home_grid_columns", LauncherAppConfigStore.gridColumnsKeyForPage(0))
        assertEquals("home_grid_columns_page_1", LauncherAppConfigStore.gridColumnsKeyForPage(1))
        assertEquals("home_grid_columns_page_2", LauncherAppConfigStore.gridColumnsKeyForPage(2))

        assertEquals("home_grid_rows", LauncherAppConfigStore.gridRowsKeyForPage(0))
        assertEquals("home_grid_rows_page_1", LauncherAppConfigStore.gridRowsKeyForPage(1))
        assertEquals("home_grid_rows_page_2", LauncherAppConfigStore.gridRowsKeyForPage(2))

        assertEquals("home_grid_cell_spacing", LauncherAppConfigStore.gridCellSpacingKeyForPage(0))
        assertEquals("home_grid_cell_spacing_page_1", LauncherAppConfigStore.gridCellSpacingKeyForPage(1))
        assertEquals("home_grid_cell_spacing_page_2", LauncherAppConfigStore.gridCellSpacingKeyForPage(2))

        assertEquals("home_icon_scale", LauncherAppConfigStore.homeIconScaleKeyForPage(0))
        assertEquals("home_icon_scale_page_1", LauncherAppConfigStore.homeIconScaleKeyForPage(1))
        assertEquals("home_icon_scale_page_2", LauncherAppConfigStore.homeIconScaleKeyForPage(2))
    }

    @Test
    fun desktopAutoPageSwitchingFollowsParkDriveReturnCycleAndPreservesManualSwipe() {
        val rules = CustomAdasSmartRules(
            enabled = true,
            parkStartPageIndex = 0,
            drivePageIndex = 1,
            parkReturnPageIndex = 2,
            preserveManualSwipe = true,
        )

        // Disabled rule is a no-op
        val disabled = resolveSmartAdasPanelPage(
            rules = rules.copy(enabled = false),
            pageCount = HOME_PAGE_COUNT,
            activeGear = 'D',
            wasInDrive = false,
            previousPhase = null,
            currentPage = 2,
            manuallySwipedInPhase = false,
        )
        assertEquals(2, disabled.targetPage)
        assertFalse(disabled.didAutoSwitch)

        // Initial P before trip -> parkStart (0)
        val initialPark = resolveSmartAdasPanelPage(
            rules = rules,
            pageCount = HOME_PAGE_COUNT,
            activeGear = 'P',
            wasInDrive = false,
            previousPhase = null,
            currentPage = 2,
            manuallySwipedInPhase = false,
        )
        assertEquals(0, initialPark.targetPage)
        assertFalse(initialPark.nextWasInDrive)
        assertEquals(SmartAdasGearPhase.PARK_IDLE, initialPark.nextPhase)
        assertTrue(initialPark.didAutoSwitch)

        // Manual swipe while staying in P is preserved
        val manualInPark = resolveSmartAdasPanelPage(
            rules = rules,
            pageCount = HOME_PAGE_COUNT,
            activeGear = 'P',
            wasInDrive = initialPark.nextWasInDrive,
            previousPhase = initialPark.nextPhase,
            currentPage = 2,
            manuallySwipedInPhase = true,
        )
        assertEquals(2, manualInPark.targetPage)
        assertFalse(manualInPark.didAutoSwitch)

        // P -> D overrides manual swipe and switches to drive (1)
        val toDrive = resolveSmartAdasPanelPage(
            rules = rules,
            pageCount = HOME_PAGE_COUNT,
            activeGear = 'D',
            wasInDrive = manualInPark.nextWasInDrive,
            previousPhase = manualInPark.nextPhase,
            currentPage = 2,
            manuallySwipedInPhase = true,
        )
        assertEquals(1, toDrive.targetPage)
        assertTrue(toDrive.nextWasInDrive)
        assertEquals(SmartAdasGearPhase.DRIVE, toDrive.nextPhase)
        assertTrue(toDrive.didAutoSwitch)

        // D -> R keeps wasInDrive = true without forcing a switch
        val toReverse = resolveSmartAdasPanelPage(
            rules = rules,
            pageCount = HOME_PAGE_COUNT,
            activeGear = 'R',
            wasInDrive = toDrive.nextWasInDrive,
            previousPhase = toDrive.nextPhase,
            currentPage = 1,
            manuallySwipedInPhase = false,
        )
        assertEquals(1, toReverse.targetPage)
        assertTrue(toReverse.nextWasInDrive)
        assertFalse(toReverse.didAutoSwitch)

        // D/R -> P after trip switches to parkReturn (2) and resets wasInDrive
        val toParkReturn = resolveSmartAdasPanelPage(
            rules = rules,
            pageCount = HOME_PAGE_COUNT,
            activeGear = 'P',
            wasInDrive = toReverse.nextWasInDrive,
            previousPhase = toReverse.nextPhase,
            currentPage = 1,
            manuallySwipedInPhase = false,
        )
        assertEquals(2, toParkReturn.targetPage)
        assertFalse(toParkReturn.nextWasInDrive)
        assertEquals(SmartAdasGearPhase.PARK_IDLE, toParkReturn.nextPhase)
        assertTrue(toParkReturn.didAutoSwitch)

        // Out-of-bounds page indices clamp to 0..2
        val clamped = resolveSmartAdasPanelPage(
            rules = rules.copy(drivePageIndex = 9),
            pageCount = HOME_PAGE_COUNT,
            activeGear = 'D',
            wasInDrive = false,
            previousPhase = SmartAdasGearPhase.PARK_IDLE,
            currentPage = 0,
            manuallySwipedInPhase = false,
        )
        assertEquals(2, clamped.targetPage)
    }

    @Test
    fun nextHomePageCyclesForwardAndWrapsAround() {
        assertEquals(1, LauncherAppConfigStore.nextHomePage(0, pageCount = 3))
        assertEquals(2, LauncherAppConfigStore.nextHomePage(1, pageCount = 3))
        assertEquals(0, LauncherAppConfigStore.nextHomePage(2, pageCount = 3))
        // Clamps out-of-range values before wrapping
        assertEquals(1, LauncherAppConfigStore.nextHomePage(-1, pageCount = 3))
        assertEquals(0, LauncherAppConfigStore.nextHomePage(9, pageCount = 3))
        // Single page stays on 0
        assertEquals(0, LauncherAppConfigStore.nextHomePage(0, pageCount = 1))
    }

    @Test
    fun homeWheelPageModesNormalizeAndCycleSelectedPages() {
        assertEquals(HOME_WHEEL_PAGES_1_2_3, LauncherAppConfigStore.normalizeHomeWheelPages(null))
        assertEquals(HOME_WHEEL_PAGES_1_2_3, LauncherAppConfigStore.normalizeHomeWheelPages("invalid"))
        assertEquals(HOME_WHEEL_PAGES_1_2, LauncherAppConfigStore.normalizeHomeWheelPages("1-2"))
        assertEquals(HOME_WHEEL_PAGES_1_3, LauncherAppConfigStore.normalizeHomeWheelPages("1-3"))
        assertEquals(HOME_WHEEL_PAGES_2_3, LauncherAppConfigStore.normalizeHomeWheelPages("2-3"))

        assertEquals(listOf(0, 1, 2), LauncherAppConfigStore.homeWheelPageIndices(HOME_WHEEL_PAGES_1_2_3))
        assertEquals(listOf(0, 1), LauncherAppConfigStore.homeWheelPageIndices(HOME_WHEEL_PAGES_1_2))
        assertEquals(listOf(0, 2), LauncherAppConfigStore.homeWheelPageIndices(HOME_WHEEL_PAGES_1_3))
        assertEquals(listOf(1, 2), LauncherAppConfigStore.homeWheelPageIndices(HOME_WHEEL_PAGES_2_3))

        // 1 - 2
        val p12 = LauncherAppConfigStore.homeWheelPageIndices(HOME_WHEEL_PAGES_1_2)
        assertEquals(1, LauncherAppConfigStore.nextHomePage(0, allowedPages = p12))
        assertEquals(0, LauncherAppConfigStore.nextHomePage(1, allowedPages = p12))
        assertEquals(0, LauncherAppConfigStore.nextHomePage(2, allowedPages = p12))

        // 1 - 3
        val p13 = LauncherAppConfigStore.homeWheelPageIndices(HOME_WHEEL_PAGES_1_3)
        assertEquals(2, LauncherAppConfigStore.nextHomePage(0, allowedPages = p13))
        assertEquals(0, LauncherAppConfigStore.nextHomePage(1, allowedPages = p13))
        assertEquals(0, LauncherAppConfigStore.nextHomePage(2, allowedPages = p13))

        // 2 - 3
        val p23 = LauncherAppConfigStore.homeWheelPageIndices(HOME_WHEEL_PAGES_2_3)
        assertEquals(1, LauncherAppConfigStore.nextHomePage(0, allowedPages = p23))
        assertEquals(2, LauncherAppConfigStore.nextHomePage(1, allowedPages = p23))
        assertEquals(1, LauncherAppConfigStore.nextHomePage(2, allowedPages = p23))
    }

    @Test
    fun leftWheelPressFilterAndDebounce() {
        assertTrue(BackgroundService.isLeftWheelPress(keyCode = 33, keyAction = 0))
        // Release event is ignored
        assertFalse(BackgroundService.isLeftWheelPress(keyCode = 33, keyAction = 1))
        // Other steering wheel keys are ignored
        assertFalse(BackgroundService.isLeftWheelPress(keyCode = 29, keyAction = 0))
        assertFalse(BackgroundService.isLeftWheelPress(keyCode = 30, keyAction = 0))
        assertFalse(BackgroundService.isLeftWheelPress(keyCode = 28, keyAction = 0))

        val lastElapsed = AtomicLong(-1L)
        assertTrue(BackgroundService.acceptLeftWheelPress(lastElapsed, nowElapsedMs = 1_000L, debounceMs = 120L))
        assertFalse(BackgroundService.acceptLeftWheelPress(lastElapsed, nowElapsedMs = 1_050L, debounceMs = 120L))
        assertFalse(BackgroundService.acceptLeftWheelPress(lastElapsed, nowElapsedMs = 1_119L, debounceMs = 120L))
        assertTrue(BackgroundService.acceptLeftWheelPress(lastElapsed, nowElapsedMs = 1_120L, debounceMs = 120L))
    }

    @Test
    fun rightWheelBottomPressFilterAndDebounce() {
        assertTrue(BackgroundService.isRightWheelBottomPress(keyCode = 582, keyAction = 0))
        // Release event is ignored
        assertFalse(BackgroundService.isRightWheelBottomPress(keyCode = 582, keyAction = 1))
        // Other steering wheel keys are ignored
        assertFalse(BackgroundService.isRightWheelBottomPress(keyCode = 33, keyAction = 0))
        assertFalse(BackgroundService.isRightWheelBottomPress(keyCode = 29, keyAction = 0))
        assertFalse(BackgroundService.isRightWheelBottomPress(keyCode = 30, keyAction = 0))
        assertFalse(BackgroundService.isRightWheelBottomPress(keyCode = 28, keyAction = 0))
        assertFalse(BackgroundService.isRightWheelBottomPress(keyCode = 587, keyAction = 0))

        val lastElapsed = AtomicLong(-1L)
        assertTrue(BackgroundService.acceptHardKeyPress(lastElapsed, nowElapsedMs = 1_000L, debounceMs = 120L))
        assertFalse(BackgroundService.acceptHardKeyPress(lastElapsed, nowElapsedMs = 1_050L, debounceMs = 120L))
        assertFalse(BackgroundService.acceptHardKeyPress(lastElapsed, nowElapsedMs = 1_119L, debounceMs = 120L))
        assertTrue(BackgroundService.acceptHardKeyPress(lastElapsed, nowElapsedMs = 1_120L, debounceMs = 120L))
    }

    @Test
    fun rightWheelRadioSeekFilterRequiresRadioAudioSourceAndAndroid9() {
        assertEquals(false, BackgroundService.resolveRadioWheelSeekDirection(keyCode = 163, keyAction = 0))
        assertEquals(true, BackgroundService.resolveRadioWheelSeekDirection(keyCode = 165, keyAction = 0))
        // Release events are ignored
        assertEquals(null, BackgroundService.resolveRadioWheelSeekDirection(keyCode = 163, keyAction = 1))
        assertEquals(null, BackgroundService.resolveRadioWheelSeekDirection(keyCode = 165, keyAction = 1))
        // Unrelated steering wheel keys are ignored
        assertEquals(null, BackgroundService.resolveRadioWheelSeekDirection(keyCode = 33, keyAction = 0))
        assertEquals(null, BackgroundService.resolveRadioWheelSeekDirection(keyCode = 582, keyAction = 0))

        assertTrue(
            BackgroundService.shouldInterceptRadioWheelSeek(
                headUnitCanMode = vad.dashing.tbox.HeadUnitCanMode.Android9MbCan,
                audioSource = com.mengbo.mbCan.defines.MBAudioSource.eAUDIO_SOURCE_RADIO.value,
            ),
        )
        assertFalse(
            BackgroundService.shouldInterceptRadioWheelSeek(
                headUnitCanMode = vad.dashing.tbox.HeadUnitCanMode.Android9MbCan,
                audioSource = com.mengbo.mbCan.defines.MBAudioSource.eAUDIO_SOURCE_MEDIA.value,
            ),
        )
        assertFalse(
            BackgroundService.shouldInterceptRadioWheelSeek(
                headUnitCanMode = vad.dashing.tbox.HeadUnitCanMode.Android9MbCan,
                audioSource = com.mengbo.mbCan.defines.MBAudioSource.eAUDIO_SOURCE_NULL.value,
            ),
        )
        assertFalse(
            BackgroundService.shouldInterceptRadioWheelSeek(
                headUnitCanMode = vad.dashing.tbox.HeadUnitCanMode.Android9MbCan,
                audioSource = null,
            ),
        )
        assertFalse(
            BackgroundService.shouldInterceptRadioWheelSeek(
                headUnitCanMode = vad.dashing.tbox.HeadUnitCanMode.Android10Vhal,
                audioSource = com.mengbo.mbCan.defines.MBAudioSource.eAUDIO_SOURCE_RADIO.value,
            ),
        )
    }

    @Test
    fun desktopGridNeverAddsOverflowRowsBeyondConfiguredGridRows() {
        val geom = computeDesktopGridGeometry(
            availWidthPx = 1000f,
            availHeightPx = 600f,
            gridColumns = 6,
            gridRows = 4,
            maxOccupiedRowEnd = 9,
            colGapPx = 6f,
            rowGapPx = 6f,
        )
        assertEquals(4, geom.totalRows)
        assertEquals(600f, geom.canvasHeightPx, 0.01f)
    }

    @Test
    fun widgetPlacementShrinksMinimallyWithinGridAndRejectsWhenMinSizeDoesNotFit() {
        // Fill rows 0..1 completely and leave only a 3x2 pocket on rows 2..3 (cols 0..2) in a 6x4 grid
        val occupied = mutableListOf<LauncherHomeItem>()
        for (r in 0 until 2) {
            for (c in 0 until 6) {
                occupied += LauncherHomeItem.App("pkg.$r.$c", slotIndex = r * 6 + c)
            }
        }
        for (r in 2 until 4) {
            for (c in 3 until 6) {
                occupied += LauncherHomeItem.App("pkg.$r.$c", slotIndex = r * 6 + c)
            }
        }

        // Default 4x2 widget shrinks minimally to 3x2 inside the 4-row grid (never overflows to row 4)
        val shrunk = findWidgetPlacement2D(
            items = occupied,
            desiredSpanX = 4,
            desiredSpanY = 2,
            gridColumns = 6,
            gridRows = 4,
            constraint = CustomWidgetSizeConstraint(),
        )
        assertEquals(HomeWidgetPlacement(col = 0, row = 2, spanX = 3, spanY = 2), shrunk)

        // Constraint with minSpanX = 4 cannot fit into the 3x2 pocket -> returns null
        val rejected = findWidgetPlacement2D(
            items = occupied,
            desiredSpanX = 4,
            desiredSpanY = 2,
            gridColumns = 6,
            gridRows = 4,
            constraint = CustomWidgetSizeConstraint(minSpanX = 4, maxSpanX = 6, minSpanY = 1, maxSpanY = 2),
        )
        assertEquals(null, rejected)

        // Single 1x1 slot rejects ODOMETER-like constraint (minSpanX = 2, minSpanY = 1, maxSpanY = 1)
        val onlyOneCell = occupied.toMutableList()
        for (r in 2 until 4) {
            for (c in 0 until 3) {
                if (!(r == 3 && c == 2)) {
                    onlyOneCell += LauncherHomeItem.App("pkg.fill.$r.$c", slotIndex = r * 6 + c)
                }
            }
        }
        val odometerRejected = findWidgetPlacement2D(
            items = onlyOneCell,
            desiredSpanX = 3,
            desiredSpanY = 1,
            gridColumns = 6,
            gridRows = 4,
            constraint = CustomWidgetSizeConstraint(minSpanX = 2, maxSpanX = 6, minSpanY = 1, maxSpanY = 1),
        )
        assertEquals(null, odometerRejected)

        // Freeform 2x2 widget shrinks to 1x1 when only one cell remains
        val freeformShrunkTo1x1 = findWidgetPlacement2D(
            items = onlyOneCell,
            desiredSpanX = 2,
            desiredSpanY = 2,
            gridColumns = 6,
            gridRows = 4,
            constraint = CustomWidgetSizeConstraint(),
        )
        assertEquals(HomeWidgetPlacement(col = 2, row = 3, spanX = 1, spanY = 1), freeformShrunkTo1x1)

        // Move/drag rejects moving below configured maxRows
        val movable = LauncherHomeItem.CustomWidget("w", col = 0, row = 0, spanX = 1, spanY = 2, slotIndex = 0)
        assertFalse(canMoveHomeItem2D(listOf(movable), movable, targetCol = 0, targetRow = 3, gridColumns = 6, maxRows = 4))
        assertEquals(listOf(movable), moveHomeItem2D(listOf(movable), movable, targetCol = 0, targetRow = 3, gridColumns = 6, maxRows = 4))
        assertTrue(canMoveHomeItem2D(listOf(movable), movable, targetCol = 0, targetRow = 2, gridColumns = 6, maxRows = 4))
    }

    @Test
    fun widgetPlacementCandidatesRespectAllowedSizesAndGridLimits() {
        val vsConstraint = CustomWidgetSizeConstraint(
            allowedSizes = listOf(1 to 1, 2 to 1),
            minSpanX = 1,
            maxSpanX = 2,
            minSpanY = 1,
            maxSpanY = 1,
        )
        assertEquals(
            listOf(2 to 1, 1 to 1),
            buildWidgetPlacementCandidates(2, 1, gridColumns = 6, gridRows = 4, constraint = vsConstraint),
        )
        assertEquals(
            listOf(1 to 1),
            buildWidgetPlacementCandidates(2, 1, gridColumns = 1, gridRows = 4, constraint = vsConstraint),
        )
        assertEquals(
            emptyList<Pair<Int, Int>>(),
            buildWidgetPlacementCandidates(
                desiredSpanX = 3,
                desiredSpanY = 1,
                gridColumns = 1,
                gridRows = 4,
                constraint = CustomWidgetSizeConstraint(minSpanX = 2, maxSpanX = 6, minSpanY = 1, maxSpanY = 1),
            ),
        )
    }

    @Test
    fun programWindowVerticalBoundsFilterRemovesOnlyOverflowingWindows() {
        val fitsAtTop = LauncherHomeItem.ProgramWindow("w1", "pkg.a", col = 0, row = 0, spanX = 2, spanY = 3, slotIndex = 0)
        val fitsAtBottom = LauncherHomeItem.ProgramWindow("w2", "pkg.b", col = 2, row = 3, spanX = 2, spanY = 3, slotIndex = 20)
        val overflowsBottom = LauncherHomeItem.ProgramWindow("w3", "pkg.c", col = 4, row = 4, spanX = 2, spanY = 3, slotIndex = 28)
        val completelyBelow = LauncherHomeItem.ProgramWindow("w4", "pkg.d", col = 0, row = 6, spanX = 2, spanY = 2, slotIndex = 36)
        val negativeRow = LauncherHomeItem.ProgramWindow("w5", "pkg.e", col = 0, row = -1, spanX = 2, spanY = 2, slotIndex = 0)
        val regularApp = LauncherHomeItem.App("pkg.app", slotIndex = 60)

        assertTrue(programWindowFitsVertically(fitsAtTop, gridRows = 6))
        assertTrue(programWindowFitsVertically(fitsAtBottom, gridRows = 6))
        assertFalse(programWindowFitsVertically(overflowsBottom, gridRows = 6))
        assertFalse(programWindowFitsVertically(completelyBelow, gridRows = 6))
        assertFalse(programWindowFitsVertically(negativeRow, gridRows = 6))

        val (kept, removed) = removeOutOfBoundsProgramWindows(
            items = listOf(fitsAtTop, fitsAtBottom, overflowsBottom, completelyBelow, negativeRow, regularApp),
            gridRows = 6,
        )
        assertEquals(listOf(fitsAtTop, fitsAtBottom, regularApp), kept)
        assertEquals(listOf(overflowsBottom, completelyBelow, negativeRow), removed)
    }
}
