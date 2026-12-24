package vad.dashing.tbox.ui.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class YandexNavWindowTrackerTest {

    @Before
    fun setUp() {
        YandexNavWindowTracker.setWindowOpenForTest(false)
    }

    @Test
    fun isYandexNavigationPackage_correctlyIdentifiesNavigationPackages() {
        assertTrue(isYandexNavigationPackage("ru.yandex.yandexnavi"))
        assertTrue(isYandexNavigationPackage("ru.yandex.yandexmaps"))
        assertTrue(isYandexNavigationPackage("ru.yandex.mobile.navigator"))
        assertTrue(isYandexNavigationPackage("com.yandex.navi"))
        assertTrue(isYandexNavigationPackage("ru.yandex.navi"))
        assertTrue(isYandexNavigationPackage("ru.yandex.autonavi"))
        assertTrue(isYandexNavigationPackage("ru.yandex.yandexnavi.sandbox"))
    }

    @Test
    fun isYandexNavigationPackage_rejectsNonNavigationPackages() {
        assertFalse(isYandexNavigationPackage("ru.yandex.music"))
        assertFalse(isYandexNavigationPackage("ru.yandex.radio"))
        assertFalse(isYandexNavigationPackage("ru.yandex.disk"))
        assertFalse(isYandexNavigationPackage("ru.yandex.weather"))
        assertFalse(isYandexNavigationPackage("vad.dashing.tbox"))
        assertFalse(isYandexNavigationPackage("com.android.settings"))
        assertFalse(isYandexNavigationPackage(""))
        assertFalse(isYandexNavigationPackage(null))
    }

    @Test
    fun resolveEffectiveNavSpeedLimit_showsLimitWhenYandexWindowOpen() {
        // Yandex limit preferred
        assertEquals("60", resolveEffectiveNavSpeedLimit(isYandexWindowOpen = true, yandexLimit = "60", cameraLimit = "90"))
        // Camera fallback if yandex limit null
        assertEquals("90", resolveEffectiveNavSpeedLimit(isYandexWindowOpen = true, yandexLimit = null, cameraLimit = "90"))
        // Null if no limits available
        assertNull(resolveEffectiveNavSpeedLimit(isYandexWindowOpen = true, yandexLimit = null, cameraLimit = null))
    }

    @Test
    fun resolveEffectiveNavSpeedLimit_hidesOnlyYandexLimitWhenWindowClosed() {
        assertEquals("90", resolveEffectiveNavSpeedLimit(isYandexWindowOpen = false, yandexLimit = "60", cameraLimit = "90"))
        assertNull(resolveEffectiveNavSpeedLimit(isYandexWindowOpen = false, yandexLimit = "80", cameraLimit = null))
        assertEquals("90", resolveEffectiveNavSpeedLimit(isYandexWindowOpen = false, yandexLimit = null, cameraLimit = "90"))
        assertNull(resolveEffectiveNavSpeedLimit(isYandexWindowOpen = false, yandexLimit = null, cameraLimit = null))
    }

    @Test
    fun minimap_requiresOpenNavigatorAndLastBitmap() {
        assertFalse(shouldShowNavMinimap(isYandexWindowOpen = false, hasBitmap = false))
        assertFalse(shouldShowNavMinimap(isYandexWindowOpen = false, hasBitmap = true))
        assertFalse(shouldShowNavMinimap(isYandexWindowOpen = true, hasBitmap = false))
        assertTrue(shouldShowNavMinimap(isYandexWindowOpen = true, hasBitmap = true))
    }

    @Test
    fun tracker_transitionsStateOnLifecycleEvents() {
        assertFalse(YandexNavWindowTracker.isWindowOpen.value)

        // Launch Yandex Navi -> opened
        YandexNavWindowTracker.onAppLaunched("ru.yandex.yandexnavi")
        assertTrue(YandexNavWindowTracker.isWindowOpen.value)

        // Press Home -> window is moved off-screen beyond screen boundary -> STILL OPEN!
        YandexNavWindowTracker.onHomePressed()
        assertTrue(YandexNavWindowTracker.isWindowOpen.value)

        // Minimized off-screen via dclwm -> STILL OPEN!
        YandexNavWindowTracker.onWindowMinimized("ru.yandex.yandexnavi")
        assertTrue(YandexNavWindowTracker.isWindowOpen.value)

        // Freeform window removed/closed -> closed
        YandexNavWindowTracker.onFreeformRemoved("ru.yandex.yandexnavi")
        assertFalse(YandexNavWindowTracker.isWindowOpen.value)

        // Launch Yandex Maps -> opened
        YandexNavWindowTracker.onAppLaunched("ru.yandex.yandexmaps")
        assertTrue(YandexNavWindowTracker.isWindowOpen.value)

        // Explicitly close app -> closed
        YandexNavWindowTracker.onAppClosed("ru.yandex.yandexmaps")
        assertFalse(YandexNavWindowTracker.isWindowOpen.value)
    }

    @Test
    fun tracker_offScreenParkedWindowIsNotConsideredClosed() {
        // Window parked at (2000, 2000) beyond screen edges is physically off-screen
        assertFalse(isWindowBoundsOnScreen(left = 2000, top = 2000, right = 2200, bottom = 2200, visible = true))

        // But in window tracker, parking off-screen or minimizing beyond screen boundary does NOT close the window
        YandexNavWindowTracker.onAppLaunched("ru.yandex.yandexnavi")
        assertTrue(YandexNavWindowTracker.isWindowOpen.value)

        YandexNavWindowTracker.onWindowMinimized("ru.yandex.yandexnavi")
        assertTrue(YandexNavWindowTracker.isWindowOpen.value)

        YandexNavWindowTracker.onHomePressed()
        assertTrue(YandexNavWindowTracker.isWindowOpen.value)
    }

    @Test
    fun isWindowBoundsOnScreen_detectsOffScreenParkedWindows() {
        // dclwm parked off-screen window (2000, 2000 - 2200, 2200)
        assertFalse(isWindowBoundsOnScreen(left = 2000, top = 2000, right = 2200, bottom = 2200, visible = true))

        // Off-screen right edge
        assertFalse(isWindowBoundsOnScreen(left = 1920, top = 50, right = 2500, bottom = 900, visible = true))

        // Off-screen bottom edge
        assertFalse(isWindowBoundsOnScreen(left = 344, top = 1080, right = 1920, bottom = 2000, visible = true))

        // Normal embedded window on screen
        assertTrue(isWindowBoundsOnScreen(left = 344, top = 51, right = 1920, bottom = 998, visible = true))

        // Normal fullscreen window on screen
        assertTrue(isWindowBoundsOnScreen(left = 0, top = 0, right = 1920, bottom = 1080, visible = true))

        // Invisible window
        assertFalse(isWindowBoundsOnScreen(left = 344, top = 51, right = 1920, bottom = 998, visible = false))
    }

    @Test
    fun tracker_tracksOnScreenSeparatelyFromOpenState() {
        assertFalse(YandexNavWindowTracker.isWindowOpen.value)
        assertFalse(YandexNavWindowTracker.isWindowOnScreen.value)

        // Launch Yandex Navi -> open AND on screen
        YandexNavWindowTracker.onAppLaunched("ru.yandex.yandexnavi")
        assertTrue(YandexNavWindowTracker.isWindowOpen.value)
        assertTrue(YandexNavWindowTracker.isWindowOnScreen.value)

        // Minimized off-screen -> STILL open, but NOT on screen
        YandexNavWindowTracker.onWindowMinimized("ru.yandex.yandexnavi")
        assertTrue(YandexNavWindowTracker.isWindowOpen.value)
        assertFalse(YandexNavWindowTracker.isWindowOnScreen.value)

        // Re-launched -> open AND back on screen
        YandexNavWindowTracker.onAppLaunched("ru.yandex.yandexnavi")
        assertTrue(YandexNavWindowTracker.isWindowOpen.value)
        assertTrue(YandexNavWindowTracker.isWindowOnScreen.value)

        // Home pressed -> STILL open, NOT on screen
        YandexNavWindowTracker.onHomePressed()
        assertTrue(YandexNavWindowTracker.isWindowOpen.value)
        assertFalse(YandexNavWindowTracker.isWindowOnScreen.value)

        // Closed -> neither open nor on screen
        YandexNavWindowTracker.onAppClosed("ru.yandex.yandexnavi")
        assertFalse(YandexNavWindowTracker.isWindowOpen.value)
        assertFalse(YandexNavWindowTracker.isWindowOnScreen.value)
    }

    @Test
    fun isYandexWindowVisibleOnScreen_handlesEmbeddedSplitOffscreenAndBackgroundCases() {
        val launcher = TrackedWindowRect("ras.dashing.tbox.launcher", 0, 0, 1920, 1080, visible = true, isLauncher = true)
        val yandexEmbedded = TrackedWindowRect("ru.yandex.yandexnavi", 344, 51, 1920, 998, visible = true)
        val yandexParked = TrackedWindowRect("ru.yandex.yandexnavi", 2000, 2000, 2200, 2200, visible = true)
        val yandexHidden = TrackedWindowRect("ru.yandex.yandexnavi", 344, 51, 1920, 998, visible = false)
        val yandexSplitLeft = TrackedWindowRect("ru.yandex.yandexnavi", 344, 51, 1132, 998, visible = true)
        val musicSplitRight = TrackedWindowRect("ru.yandex.music", 1132, 51, 1920, 998, visible = true)
        val musicCoveringEmbedded = TrackedWindowRect("ru.yandex.music", 344, 51, 1920, 998, visible = true)

        // Embedded on desktop above launcher -> on screen
        assertTrue(isYandexWindowVisibleOnScreen(listOf(yandexEmbedded, launcher)))

        // Split screen side-by-side -> on screen
        assertTrue(isYandexWindowVisibleOnScreen(listOf(musicSplitRight, yandexSplitLeft, launcher)))

        // Parked off-screen at (2000, 2000) -> NOT on screen
        assertFalse(isYandexWindowVisibleOnScreen(listOf(yandexParked, launcher)))
        assertFalse(isYandexWindowVisibleOnScreen(listOf(launcher, yandexParked)))

        // Moved to back (visible = false) -> NOT on screen
        assertFalse(isYandexWindowVisibleOnScreen(listOf(launcher, yandexHidden)))

        // Behind foreground fullscreen launcher -> NOT on screen
        assertFalse(isYandexWindowVisibleOnScreen(listOf(launcher, yandexEmbedded)))

        // Covered by another app in the same embedded rect -> NOT on screen
        assertFalse(isYandexWindowVisibleOnScreen(listOf(musicCoveringEmbedded, yandexEmbedded, launcher)))

        // No Yandex task -> NOT on screen
        assertFalse(isYandexWindowVisibleOnScreen(listOf(launcher)))
    }

    @Test
    fun isYandexNavigationOnVirtualDisplay_tracksOnlyVisibleNavigationDisplays() {
        val navigator = "ru.yandex.yandexnavi"
        val music = "ru.yandex.music"

        assertFalse(
            isYandexNavigationOnVirtualDisplay(
                VirtualDisplayUiState(
                    mode = VirtualDisplayLayoutMode.HIDDEN,
                    primaryPackage = navigator,
                ),
            ),
        )
        assertTrue(
            isYandexNavigationOnVirtualDisplay(
                VirtualDisplayUiState(
                    mode = VirtualDisplayLayoutMode.EMBEDDED,
                    primaryPackage = navigator,
                ),
            ),
        )
        assertFalse(
            isYandexNavigationOnVirtualDisplay(
                VirtualDisplayUiState(
                    mode = VirtualDisplayLayoutMode.FULL_WIDTH,
                    primaryPackage = music,
                ),
            ),
        )
        assertTrue(
            isYandexNavigationOnVirtualDisplay(
                VirtualDisplayUiState(
                    mode = VirtualDisplayLayoutMode.SPLIT,
                    primaryPackage = music,
                    secondaryPackage = navigator,
                ),
            ),
        )
        assertFalse(
            isYandexNavigationOnVirtualDisplay(
                VirtualDisplayUiState(
                    mode = VirtualDisplayLayoutMode.SPLIT,
                    primaryPackage = music,
                    secondaryPackage = "com.vk.vkvideo",
                ),
            ),
        )
        assertTrue(
            isYandexNavigationOnVirtualDisplay(
                VirtualDisplayUiState(
                    mode = VirtualDisplayLayoutMode.FREE_WINDOW,
                    primaryPackage = music,
                    additionalFreeWindows = listOf(
                        VirtualDisplayFreeWindowEntry(
                            packageName = navigator,
                            slot = VirtualDisplaySlot.APP_2,
                            bounds = VirtualDisplayWindowBounds(0, 0, 400, 300),
                        ),
                    ),
                ),
            ),
        )
    }

    @Test
    fun shouldHideYandexNavWidgets_onlyHidesWhenToggleEnabledAndNavOnScreen() {
        assertFalse(shouldHideYandexNavWidgets(hideWhenOnScreenEnabled = false, isYandexWindowOnScreen = false))
        assertFalse(shouldHideYandexNavWidgets(hideWhenOnScreenEnabled = false, isYandexWindowOnScreen = true))
        assertFalse(shouldHideYandexNavWidgets(hideWhenOnScreenEnabled = true, isYandexWindowOnScreen = false))
        assertTrue(shouldHideYandexNavWidgets(hideWhenOnScreenEnabled = true, isYandexWindowOnScreen = true))
    }

    @Test
    fun programWindowNavigatorHidesWidgetsOnlyOnItsVisiblePage() {
        val navigator = VirtualDisplayProgramWindowSession(
            windowId = "nav-window",
            packageName = "ru.yandex.yandexnavi",
            slot = VirtualDisplaySlot.APP_3,
            pageIndex = 1,
        )
        val music = VirtualDisplayProgramWindowSession(
            windowId = "music-window",
            packageName = "ru.yandex.music",
            slot = VirtualDisplaySlot.APP_4,
            pageIndex = 1,
        )
        val pageAway = navigator.copy(pageSuspended = true)
        val coveredByMainApp = navigator.copy(coveredByMainApp = true)
        val coveredByOverlay = navigator.copy(coveredByOverlay = true)

        assertTrue(isYandexNavigationInProgramWindow(listOf(navigator)))
        assertFalse(isYandexNavigationInProgramWindow(listOf(pageAway)))
        assertFalse(isYandexNavigationInProgramWindow(listOf(coveredByMainApp)))
        assertFalse(isYandexNavigationInProgramWindow(listOf(coveredByOverlay)))
        assertFalse(isYandexNavigationInProgramWindow(listOf(music)))
        assertFalse(isYandexNavigationInProgramWindow(emptyList()))

        // With the option enabled, the minimap is hidden on the navigator's page and comes
        // back as soon as that widget's page is scrolled away.
        assertTrue(
            shouldHideYandexNavWidgets(
                hideWhenOnScreenEnabled = true,
                isYandexWindowOnScreen = isYandexNavigationInProgramWindow(listOf(navigator)),
            ),
        )
        assertFalse(
            shouldHideYandexNavWidgets(
                hideWhenOnScreenEnabled = true,
                isYandexWindowOnScreen = isYandexNavigationInProgramWindow(listOf(pageAway)),
            ),
        )
        assertFalse(
            shouldHideYandexNavWidgets(
                hideWhenOnScreenEnabled = true,
                isYandexWindowOnScreen = isYandexNavigationInProgramWindow(listOf(coveredByMainApp)),
            ),
        )
    }

    @Test
    fun shouldShowYandexBroadcastWidget_hidesWhenNavigatorClosed() {
        // Navigator completely closed -> always hidden regardless of stale data
        assertFalse(shouldShowYandexBroadcastWidget(isYandexWindowOpen = false, hasData = true))
        assertFalse(shouldShowYandexBroadcastWidget(isYandexWindowOpen = false, hasData = false))

        // Navigator running (on screen or in background/off-screen) -> visible only when data exists
        assertTrue(shouldShowYandexBroadcastWidget(isYandexWindowOpen = true, hasData = true))
        assertFalse(shouldShowYandexBroadcastWidget(isYandexWindowOpen = true, hasData = false))
    }

    @Test
    fun resolveMinimapTapAction_routesBetweenWidgetPageAndWorkArea() {
        val widgetNavPage2 = VirtualDisplayProgramWindowSession(
            windowId = "navi-widget",
            packageName = "ru.yandex.yandexnavi",
            slot = VirtualDisplaySlot.APP_3,
            pageIndex = 1,
            pageSuspended = true,
            generation = 10L,
            openedInProgramWindow = true,
        )
        val adoptedNavPage2 = widgetNavPage2.copy(openedInProgramWindow = false)
        val musicWidget = widgetNavPage2.copy(
            windowId = "music-widget",
            packageName = "ru.yandex.music",
        )

        // Widget navigator on another page while desktop is exposed -> switch to its page
        assertEquals(
            MinimapTapAction.SwitchToProgramWindowPage(pageIndex = 1),
            resolveMinimapTapAction(
                programWindowSessions = listOf(widgetNavPage2),
                currentPage = 0,
                workAreaCoveredByOtherApp = false,
            ),
        )

        // Another app covers the work area while widget navigator ran on page 2 -> hide & switch
        assertEquals(
            MinimapTapAction.HideWorkAreaAndShowProgramWindowPage(pageIndex = 1),
            resolveMinimapTapAction(
                programWindowSessions = listOf(widgetNavPage2.copy(coveredByMainApp = true)),
                currentPage = 0,
                workAreaCoveredByOtherApp = true,
            ),
        )
        assertEquals(
            MinimapTapAction.HideWorkAreaAndShowProgramWindowPage(pageIndex = 1),
            resolveMinimapTapAction(
                programWindowSessions = listOf(widgetNavPage2.copy(pageSuspended = false, coveredByMainApp = true)),
                currentPage = 1,
                workAreaCoveredByOtherApp = true,
            ),
        )

        // Already on the widget page and nothing covers work area -> open in full work area
        assertEquals(
            MinimapTapAction.OpenYandexNavInWorkArea,
            resolveMinimapTapAction(
                programWindowSessions = listOf(widgetNavPage2.copy(pageSuspended = false)),
                currentPage = 1,
                workAreaCoveredByOtherApp = false,
            ),
        )

        // Navigator launched in work area and minimized (no session, or adopted into widget on Home)
        // -> open in full work area
        assertEquals(
            MinimapTapAction.OpenYandexNavInWorkArea,
            resolveMinimapTapAction(
                programWindowSessions = emptyList(),
                currentPage = 0,
                workAreaCoveredByOtherApp = false,
            ),
        )
        assertEquals(
            MinimapTapAction.OpenYandexNavInWorkArea,
            resolveMinimapTapAction(
                programWindowSessions = listOf(adoptedNavPage2),
                currentPage = 0,
                workAreaCoveredByOtherApp = false,
            ),
        )
        assertEquals(
            MinimapTapAction.OpenYandexNavInWorkArea,
            resolveMinimapTapAction(
                programWindowSessions = listOf(adoptedNavPage2.copy(coveredByMainApp = true)),
                currentPage = 0,
                workAreaCoveredByOtherApp = true,
            ),
        )

        // Non-navigation widget is ignored
        assertEquals(
            MinimapTapAction.OpenYandexNavInWorkArea,
            resolveMinimapTapAction(
                programWindowSessions = listOf(musicWidget),
                currentPage = 0,
                workAreaCoveredByOtherApp = false,
            ),
        )
    }

    @Test
    fun isWorkAreaCoveredByOtherApp_distinguishesVdAndNonVdModes() {
        val emptyVd = VirtualDisplayUiState()
        val otherEmbeddedVd = VirtualDisplayUiState(
            mode = VirtualDisplayLayoutMode.EMBEDDED,
            primaryPackage = "com.google.android.youtube",
        )
        val navEmbeddedVd = VirtualDisplayUiState(
            mode = VirtualDisplayLayoutMode.EMBEDDED,
            primaryPackage = "ru.yandex.yandexnavi",
        )
        val otherFreeWindowVd = VirtualDisplayUiState(
            mode = VirtualDisplayLayoutMode.FREE_WINDOW,
            primaryPackage = "com.google.android.youtube",
            freeWindowWorkWidth = 1000,
            freeWindowWorkHeight = 600,
            freeWindowBounds = VirtualDisplayWindowBounds(left = 0, top = 0, right = 500, bottom = 600),
        )

        assertTrue(
            isWorkAreaCoveredByOtherApp(
                vdState = otherEmbeddedVd,
                isVirtualDisplayMode = true,
                hasActiveTrackedApp = true,
                activeTrackedPackage = "com.google.android.youtube",
            ),
        )
        assertFalse(
            isWorkAreaCoveredByOtherApp(
                vdState = navEmbeddedVd,
                isVirtualDisplayMode = true,
                hasActiveTrackedApp = true,
                activeTrackedPackage = "ru.yandex.yandexnavi",
            ),
        )
        assertFalse(
            isWorkAreaCoveredByOtherApp(
                vdState = otherFreeWindowVd,
                isVirtualDisplayMode = true,
                hasActiveTrackedApp = true,
                activeTrackedPackage = "com.google.android.youtube",
            ),
        )
        assertFalse(
            isWorkAreaCoveredByOtherApp(
                vdState = emptyVd,
                isVirtualDisplayMode = true,
                hasActiveTrackedApp = true,
                activeTrackedPackage = "com.google.android.youtube",
            ),
        )
        assertTrue(
            isWorkAreaCoveredByOtherApp(
                vdState = emptyVd,
                isVirtualDisplayMode = true,
                hasActiveTrackedApp = true,
                activeTrackedPackage = "com.google.android.youtube",
                hiddenForExternalApp = true,
            ),
        )
        assertTrue(
            isWorkAreaCoveredByOtherApp(
                vdState = emptyVd,
                isVirtualDisplayMode = false,
                hasActiveTrackedApp = true,
                activeTrackedPackage = "com.google.android.youtube",
            ),
        )
    }
}
