package vad.dashing.tbox.ui.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LauncherVirtualDisplayFreeWindowPolicyTest {

    private val minWidth = 200
    private val minHeight = 150

    @Test
    fun defaultBoundsFillWholeWorkArea() {
        assertEquals(
            VirtualDisplayWindowBounds(0, 0, 1000, 600),
            resolveFreeWindowBounds(
                bounds = null,
                workWidth = 1000,
                workHeight = 600,
                minWidth = minWidth,
                minHeight = minHeight,
            ),
        )
        assertNull(resolveFreeWindowBounds(null, 0, 600, minWidth, minHeight))
    }

    @Test
    fun minimumSizeUsesEffectiveLauncherDensityButNeverDropsBelowVdMinimum() {
        assertEquals(640 to 440, resolveFreeWindowMinSizePx(2f))
        assertEquals(200 to 200, resolveFreeWindowMinSizePx(0.2f))
    }

    @Test
    fun savedBoundsAreClampedToWorkAreaAndMinimumSize() {
        val clamped = clampFreeWindowBounds(
            bounds = VirtualDisplayWindowBounds(900, 550, 1300, 900),
            workWidth = 1000,
            workHeight = 600,
            minWidth = minWidth,
            minHeight = minHeight,
        )
        assertEquals(VirtualDisplayWindowBounds(600, 250, 1000, 600), clamped)

        val tooSmall = clampFreeWindowBounds(
            bounds = VirtualDisplayWindowBounds(10, 20, 30, 40),
            workWidth = 1000,
            workHeight = 600,
            minWidth = minWidth,
            minHeight = minHeight,
        )
        assertEquals(VirtualDisplayWindowBounds(10, 20, 210, 170), tooSmall)

        val tooBig = clampFreeWindowBounds(
            bounds = VirtualDisplayWindowBounds(-50, -50, 1500, 1000),
            workWidth = 1000,
            workHeight = 600,
            minWidth = minWidth,
            minHeight = minHeight,
        )
        assertEquals(VirtualDisplayWindowBounds(0, 0, 1000, 600), tooBig)
    }

    @Test
    fun moveKeepsSizeAndStaysInsideWorkArea() {
        val start = VirtualDisplayWindowBounds(100, 50, 600, 400)
        val moved = transformFreeWindowBounds(
            start = start,
            transform = FreeWindowTransform.MOVE,
            dx = 900,
            dy = 900,
            workWidth = 1000,
            workHeight = 600,
            minWidth = minWidth,
            minHeight = minHeight,
        )
        assertEquals(VirtualDisplayWindowBounds(500, 250, 1000, 600), moved)
        assertEquals(500, moved.width)
        assertEquals(350, moved.height)

        val topLeft = transformFreeWindowBounds(
            start = start,
            transform = FreeWindowTransform.MOVE,
            dx = -900,
            dy = -900,
            workWidth = 1000,
            workHeight = 600,
            minWidth = minWidth,
            minHeight = minHeight,
        )
        assertEquals(VirtualDisplayWindowBounds(0, 0, 500, 350), topLeft)
    }

    @Test
    fun leftRightAndBottomEdgesResizeAndRespectMinimum() {
        val start = VirtualDisplayWindowBounds(100, 50, 600, 400)

        assertEquals(
            VirtualDisplayWindowBounds(400, 50, 600, 400),
            transformFreeWindowBounds(
                start = start,
                transform = FreeWindowTransform.LEFT,
                dx = 1000,
                dy = 0,
                workWidth = 1000,
                workHeight = 600,
                minWidth = minWidth,
                minHeight = minHeight,
            ),
        )
        assertEquals(
            VirtualDisplayWindowBounds(0, 50, 600, 400),
            transformFreeWindowBounds(
                start = start,
                transform = FreeWindowTransform.LEFT,
                dx = -1000,
                dy = 0,
                workWidth = 1000,
                workHeight = 600,
                minWidth = minWidth,
                minHeight = minHeight,
            ),
        )
        assertEquals(
            VirtualDisplayWindowBounds(100, 50, 1000, 400),
            transformFreeWindowBounds(
                start = start,
                transform = FreeWindowTransform.RIGHT,
                dx = 1000,
                dy = 0,
                workWidth = 1000,
                workHeight = 600,
                minWidth = minWidth,
                minHeight = minHeight,
            ),
        )
        assertEquals(
            VirtualDisplayWindowBounds(100, 50, 300, 400),
            transformFreeWindowBounds(
                start = start,
                transform = FreeWindowTransform.RIGHT,
                dx = -1000,
                dy = 0,
                workWidth = 1000,
                workHeight = 600,
                minWidth = minWidth,
                minHeight = minHeight,
            ),
        )
        assertEquals(
            VirtualDisplayWindowBounds(100, 50, 600, 600),
            transformFreeWindowBounds(
                start = start,
                transform = FreeWindowTransform.BOTTOM,
                dx = 0,
                dy = 1000,
                workWidth = 1000,
                workHeight = 600,
                minWidth = minWidth,
                minHeight = minHeight,
            ),
        )
        assertEquals(
            VirtualDisplayWindowBounds(100, 50, 600, 200),
            transformFreeWindowBounds(
                start = start,
                transform = FreeWindowTransform.BOTTOM,
                dx = 0,
                dy = -1000,
                workWidth = 1000,
                workHeight = 600,
                minWidth = minWidth,
                minHeight = minHeight,
            ),
        )
    }

    @Test
    fun desktopIsExposedOnlyForShrunkFreeWindowWithMeasuredWorkArea() {
        val fullState = VirtualDisplayUiState(
            mode = VirtualDisplayLayoutMode.FREE_WINDOW,
            freeWindowWorkWidth = 1000,
            freeWindowWorkHeight = 600,
        )
        assertFalse(fullState.isFreeWindowDesktopExposed)

        val shrunk = fullState.copy(
            freeWindowBounds = VirtualDisplayWindowBounds(0, 0, 600, 600),
        )
        assertTrue(shrunk.isFreeWindowDesktopExposed)

        val explicitFull = fullState.copy(
            freeWindowBounds = VirtualDisplayWindowBounds(0, 0, 1000, 600),
        )
        assertFalse(explicitFull.isFreeWindowDesktopExposed)
        assertFalse(shrunk.copy(mode = VirtualDisplayLayoutMode.EMBEDDED).isFreeWindowDesktopExposed)
        assertFalse(
            VirtualDisplayUiState(
                mode = VirtualDisplayLayoutMode.FREE_WINDOW,
                freeWindowBounds = VirtualDisplayWindowBounds(0, 0, 600, 600),
            ).isFreeWindowDesktopExposed,
        )
    }

    @Test
    fun boundsSerializationRoundTripsAndRejectsBrokenValues() {
        val bounds = VirtualDisplayWindowBounds(12, 34, 560, 480)
        assertEquals(bounds, decodeFreeWindowBounds(encodeFreeWindowBounds(bounds)))
        assertNull(decodeFreeWindowBounds(null))
        assertNull(decodeFreeWindowBounds(""))
        assertNull(decodeFreeWindowBounds("1,2,3"))
        assertNull(decodeFreeWindowBounds("1,2,3,four"))
        assertNull(decodeFreeWindowBounds("-1,2,300,400"))
        assertNull(decodeFreeWindowBounds("300,200,300,400"))
        assertNull(decodeFreeWindowBounds("300,200,100,400"))
    }

    @Test
    fun freeWindowLaunchModeAndVdMappingRoundTrip() {
        assertEquals(
            LauncherAppLaunchMode.FREE_WINDOW,
            LauncherAppLaunchMode.fromCode("free_window"),
        )
        assertEquals(
            VirtualDisplayLayoutMode.FREE_WINDOW,
            LauncherAppLaunchMode.FREE_WINDOW.toVirtualDisplayLayoutMode(),
        )
        assertEquals(
            LauncherAppLaunchMode.FREE_WINDOW,
            VirtualDisplayLayoutMode.FREE_WINDOW.toLauncherAppLaunchMode(),
        )
        assertEquals(
            VirtualDisplayLayoutMode.SPLIT.toLauncherAppLaunchMode(),
            LauncherAppLaunchMode.EMBEDDED,
        )
    }

    @Test
    fun exposedFreeWindowKeepsDesktopAnimationAndLiveWallpaperRunning() {
        val animation = shouldAnimateRightPanel(
            isFirstDrawComplete = true,
            isActivityStarted = true,
            isWindowFocused = true,
            hiddenForExternalApp = false,
            hasVisibleVirtualDisplays = true,
            freeWindowDesktopActive = true,
            activeAppPackage = "ru.yandex.yandexnavi",
            isActiveAppFullscreen = false,
            isTopShadeOpen = false,
            isVehicleSettingsOpen = false,
            isVehicleSettingsOverlayShowing = false,
            isQuickSettingsOpen = false,
            isAvmActive = false,
            isCamdCameraActive = false,
        )
        assertTrue(animation)
        assertFalse(
            shouldPauseLiveWallpaper(
                isFirstDrawComplete = true,
                isActivityStarted = true,
                isWindowFocused = true,
                hiddenForExternalApp = false,
                hasVisibleVirtualDisplays = true,
                freeWindowDesktopActive = true,
                activeAppPackage = "ru.yandex.yandexnavi",
                isActiveAppFullscreen = false,
                isTopShadeOpen = false,
                isVehicleSettingsOpen = false,
                isVehicleSettingsOverlayShowing = false,
                isQuickSettingsOpen = false,
                isAvmActive = false,
                isCamdCameraActive = false,
            ),
        )
        assertFalse(
            shouldBlurDesktopWallpaperOnAppOpen(
                hasVisibleVirtualDisplays = true,
                activeAppPackage = "ru.yandex.yandexnavi",
                isActiveAppFullscreen = false,
                isWindowFocused = true,
                freeWindowDesktopActive = true,
            ),
        )
        assertTrue(
            shouldShowWallpaperAmbilight(
                mode = WallpaperAmbilightMode.EDGE_GRADIENT,
                isActivityStarted = true,
                hiddenForExternalApp = false,
                hasVisibleVirtualDisplays = true,
                freeWindowDesktopActive = true,
                activeAppPackage = "ru.yandex.yandexnavi",
                isActiveAppFullscreen = false,
                isWindowFocused = true,
            ),
        )
    }

    @Test
    fun exposedFreeWindowStillPausesForOverlaysAndCameras() {
        fun animate(
            shade: Boolean = false,
            settings: Boolean = false,
            avm: Boolean = false,
        ) = shouldAnimateRightPanel(
            isFirstDrawComplete = true,
            isActivityStarted = true,
            isWindowFocused = true,
            hiddenForExternalApp = false,
            hasVisibleVirtualDisplays = true,
            freeWindowDesktopActive = true,
            activeAppPackage = "ru.yandex.yandexnavi",
            isActiveAppFullscreen = false,
            isTopShadeOpen = shade,
            isVehicleSettingsOpen = settings,
            isVehicleSettingsOverlayShowing = false,
            isQuickSettingsOpen = false,
            isAvmActive = avm,
            isCamdCameraActive = false,
        )
        assertFalse(animate(shade = true))
        assertFalse(animate(settings = true))
        assertFalse(animate(avm = true))
        assertFalse(
            shouldShowWallpaperAmbilight(
                mode = WallpaperAmbilightMode.EDGE_GRADIENT,
                isActivityStarted = false,
                hiddenForExternalApp = false,
                hasVisibleVirtualDisplays = true,
                freeWindowDesktopActive = true,
                activeAppPackage = "ru.yandex.yandexnavi",
                isActiveAppFullscreen = false,
                isWindowFocused = true,
            ),
        )
    }

    @Test
    fun floatingDesktopContentIsShownWhenFreeWindowLeavesItExposed() {
        val coveredFreeWindow = VirtualDisplayUiState(
            mode = VirtualDisplayLayoutMode.FREE_WINDOW,
            freeWindowWorkWidth = 1000,
            freeWindowWorkHeight = 600,
        )
        val exposedFreeWindow = coveredFreeWindow.copy(
            freeWindowBounds = VirtualDisplayWindowBounds(0, 0, 600, 600),
        )
        assertTrue(shouldHideDesktopContentForVisibleVd(true, coveredFreeWindow))
        assertFalse(shouldHideDesktopContentForVisibleVd(true, exposedFreeWindow))
        assertFalse(shouldHideDesktopContentForVisibleVd(false, coveredFreeWindow))
        assertTrue(
            shouldHideDesktopContentForVisibleVd(
                true,
                coveredFreeWindow.copy(mode = VirtualDisplayLayoutMode.EMBEDDED),
            ),
        )
    }

    @Test
    fun retainedFreeWindowsKeepOnlyTwoNewestSmallAndOtherApps() {
        val small = VirtualDisplayWindowBounds(100, 100, 500, 400)
        val state = VirtualDisplayUiState(
            mode = VirtualDisplayLayoutMode.FREE_WINDOW,
            primaryPackage = "c",
            primarySlot = VirtualDisplaySlot.APP_3,
            freeWindowBounds = small,
            freeWindowWorkWidth = 1000,
            freeWindowWorkHeight = 600,
            additionalFreeWindows = listOf(
                VirtualDisplayFreeWindowEntry("a", VirtualDisplaySlot.PRIMARY, small),
                VirtualDisplayFreeWindowEntry("b", VirtualDisplaySlot.SECONDARY, small),
            ),
        )

        assertEquals(
            listOf("b", "c"),
            retainedFreeWindowsForNextLaunch(state, "d").map { it.packageName },
        )
        assertEquals(
            listOf("a", "c"),
            retainedFreeWindowsForNextLaunch(state, "b").map { it.packageName },
        )

        val fullPrimary = state.copy(freeWindowBounds = null)
        assertEquals(
            listOf("a", "b"),
            retainedFreeWindowsForNextLaunch(fullPrimary, "d").map { it.packageName },
        )
        assertTrue(retainedFreeWindowsForNextLaunch(state.copy(mode = VirtualDisplayLayoutMode.HIDDEN), "d").isEmpty())
    }

    @Test
    fun freeWindowSlotSelectionReusesExistingSlotsAndAvoidsRetainedWindows() {
        val packages = mapOf(
            VirtualDisplaySlot.PRIMARY to listOf("a"),
            VirtualDisplaySlot.SECONDARY to listOf("b"),
            VirtualDisplaySlot.APP_2 to emptyList<String>(),
            VirtualDisplaySlot.APP_3 to listOf("c"),
        )
        val group = VirtualDisplayGroup.NAVIGATION
        assertEquals(
            VirtualDisplaySlot.PRIMARY,
            selectFreeWindowSlotForLaunch(
                slotPackages = packages,
                lastAllocatedSlot = VirtualDisplaySlot.SECONDARY,
                packageName = "a",
                preferredGroup = group,
                reservedSlots = setOf(VirtualDisplaySlot.SECONDARY, VirtualDisplaySlot.APP_2),
            ),
        )
        assertEquals(
            VirtualDisplaySlot.APP_2,
            selectFreeWindowSlotForLaunch(
                slotPackages = packages,
                lastAllocatedSlot = VirtualDisplaySlot.SECONDARY,
                packageName = "d",
                preferredGroup = group,
                reservedSlots = setOf(VirtualDisplaySlot.PRIMARY, VirtualDisplaySlot.SECONDARY),
            ),
        )
        assertEquals(
            VirtualDisplaySlot.APP_5,
            selectFreeWindowSlotForLaunch(
                slotPackages = packages,
                lastAllocatedSlot = VirtualDisplaySlot.APP_4,
                packageName = "d",
                preferredGroup = group,
                reservedSlots = setOf(
                    VirtualDisplaySlot.PRIMARY,
                    VirtualDisplaySlot.SECONDARY,
                    VirtualDisplaySlot.APP_2,
                    VirtualDisplaySlot.APP_3,
                    VirtualDisplaySlot.APP_4,
                ),
            ),
        )
        assertNull(
            selectFreeWindowSlotForLaunch(
                slotPackages = emptyMap(),
                lastAllocatedSlot = null,
                packageName = "d",
                preferredGroup = group,
                reservedSlots = VirtualDisplaySlot.values().toSet(),
            ),
        )
    }

    @Test
    fun programWindowSlotsCanBeExcludedFromMainVdAllocation() {
        val emptyPackages = VirtualDisplaySlot.values().associateWith { emptyList<String>() }
        val excluded = setOf(
            VirtualDisplaySlot.PRIMARY,
            VirtualDisplaySlot.SECONDARY,
            VirtualDisplaySlot.APP_2,
            VirtualDisplaySlot.APP_3,
            VirtualDisplaySlot.APP_4,
        )
        val otherAlloc = selectVirtualDisplaySlotForGroupSingleLaunch(
            slotPackages = emptyPackages,
            lastAllocatedSlot = null,
            packageName = "pkg.other",
            group = VirtualDisplayGroup.OTHER,
            excludedSlots = excluded,
        )
        assertEquals(VirtualDisplaySlot.APP_5, otherAlloc?.slot)

        val navDepleted = selectVirtualDisplaySlotForGroupSingleLaunch(
            slotPackages = emptyPackages,
            lastAllocatedSlot = null,
            packageName = "pkg.nav",
            group = VirtualDisplayGroup.NAVIGATION,
            excludedSlots = setOf(VirtualDisplaySlot.PRIMARY, VirtualDisplaySlot.SECONDARY),
        )
        assertNull(navDepleted)
    }

    @Test
    fun freeWindowUnionCoverageControlsDesktopExposure() {
        val left = VirtualDisplayWindowBounds(0, 0, 500, 600)
        val right = VirtualDisplayWindowBounds(500, 0, 1000, 600)
        assertTrue(isWorkAreaCoveredByFreeWindows(1000, 600, listOf(null)))
        assertTrue(isWorkAreaCoveredByFreeWindows(1000, 600, listOf(left, right)))
        assertFalse(
            isWorkAreaCoveredByFreeWindows(
                1000,
                600,
                listOf(left, VirtualDisplayWindowBounds(600, 0, 1000, 600)),
            ),
        )
        assertFalse(isWorkAreaCoveredByFreeWindows(1000, 600, emptyList()))

        val state = VirtualDisplayUiState(
            mode = VirtualDisplayLayoutMode.FREE_WINDOW,
            primaryPackage = "primary",
            primarySlot = VirtualDisplaySlot.APP_3,
            freeWindowBounds = VirtualDisplayWindowBounds(0, 300, 1000, 600),
            freeWindowWorkWidth = 1000,
            freeWindowWorkHeight = 600,
            additionalFreeWindows = listOf(
                VirtualDisplayFreeWindowEntry(
                    "extra",
                    VirtualDisplaySlot.PRIMARY,
                    VirtualDisplayWindowBounds(0, 0, 1000, 300),
                ),
            ),
        )
        // The primary window itself is small, but an extra window below it covers the rest.
        assertFalse(state.isFreeWindowDesktopExposed)
        assertEquals(
            setOf(VirtualDisplaySlot.APP_3, VirtualDisplaySlot.PRIMARY),
            state.visibleVirtualDisplaySlots(),
        )
    }

    @Test
    fun updatesAndReleasesWorkOnBothAdditionalAndPrimaryFreeWindows() {
        val boundsA = VirtualDisplayWindowBounds(100, 100, 500, 400)
        val boundsB = VirtualDisplayWindowBounds(200, 120, 600, 450)
        val state = VirtualDisplayUiState(
            mode = VirtualDisplayLayoutMode.FREE_WINDOW,
            primaryPackage = "c",
            primarySlot = VirtualDisplaySlot.APP_3,
            freeWindowBounds = boundsB,
            freeWindowWorkWidth = 1000,
            freeWindowWorkHeight = 600,
            additionalFreeWindows = listOf(
                VirtualDisplayFreeWindowEntry("a", VirtualDisplaySlot.PRIMARY, boundsA),
                VirtualDisplayFreeWindowEntry("b", VirtualDisplaySlot.SECONDARY, boundsA),
            ),
        )

        val moved = VirtualDisplayWindowBounds(300, 200, 700, 500)
        val updated = state.withFreeWindowBounds(VirtualDisplaySlot.SECONDARY, moved, revision = 8L)
        assertEquals(moved, updated.additionalFreeWindows[1].bounds)
        assertEquals(boundsB, updated.freeWindowBounds)
        assertEquals(8L, updated.revision)
        assertEquals(
            setOf("a", "b", "c"),
            updated.visibleFreeWindowEntries().map { it.packageName }.toSet(),
        )

        val withoutExtra = virtualDisplayStateAfterRelease(
            state = state,
            releasedSlot = VirtualDisplaySlot.SECONDARY,
            releasedPackage = "b",
            revision = 9L,
        )
        assertEquals(listOf("a"), withoutExtra.additionalFreeWindows.map { it.packageName })
        assertEquals("c", withoutExtra.primaryPackage)

        val promoted = virtualDisplayStateAfterRelease(
            state = state,
            releasedSlot = VirtualDisplaySlot.APP_3,
            releasedPackage = "c",
            revision = 10L,
        )
        assertEquals("b", promoted.primaryPackage)
        assertEquals(VirtualDisplaySlot.SECONDARY, promoted.primarySlot)
        assertEquals(boundsA, promoted.freeWindowBounds)
        assertEquals(listOf("a"), promoted.additionalFreeWindows.map { it.packageName })

        val hidden = virtualDisplayStateAfterFreeWindowSlotsEmptied(
            state = promoted,
            emptySlots = setOf(VirtualDisplaySlot.SECONDARY, VirtualDisplaySlot.PRIMARY),
            revision = 11L,
        )
        assertEquals(VirtualDisplayLayoutMode.HIDDEN, hidden.mode)
    }

    @Test
    fun packageRemovalDropsMatchingExtraAndKeepsRemainingWindows() {
        val bounds = VirtualDisplayWindowBounds(100, 100, 500, 400)
        val state = VirtualDisplayUiState(
            mode = VirtualDisplayLayoutMode.FREE_WINDOW,
            primaryPackage = "c",
            primarySlot = VirtualDisplaySlot.APP_3,
            freeWindowBounds = bounds,
            freeWindowWorkWidth = 1000,
            freeWindowWorkHeight = 600,
            additionalFreeWindows = listOf(
                VirtualDisplayFreeWindowEntry("a", VirtualDisplaySlot.PRIMARY, bounds),
                VirtualDisplayFreeWindowEntry("b", VirtualDisplaySlot.SECONDARY, bounds),
            ),
        )

        val extraRemoved = virtualDisplayStateAfterPackageRemoved(
            state = state,
            slot = VirtualDisplaySlot.SECONDARY,
            removedPackage = "b",
            fallbackPackage = "b2",
            revision = 12L,
        )
        assertEquals("c", extraRemoved.primaryPackage)
        assertEquals(listOf("a"), extraRemoved.additionalFreeWindows.map { it.packageName })

        val primaryFallback = virtualDisplayStateAfterPackageRemoved(
            state = state,
            slot = VirtualDisplaySlot.APP_3,
            removedPackage = "c",
            fallbackPackage = "c2",
            revision = 13L,
        )
        assertEquals("c2", primaryFallback.primaryPackage)
        assertEquals(listOf("a", "b"), primaryFallback.additionalFreeWindows.map { it.packageName })
        assertEquals(bounds, primaryFallback.freeWindowBounds)
    }

    @Test
    fun expandingAFreeWindowTurnsThatSlotIntoTheWorkAreaLayout() {
        val bounds = VirtualDisplayWindowBounds(100, 100, 500, 400)
        val state = VirtualDisplayUiState(
            mode = VirtualDisplayLayoutMode.FREE_WINDOW,
            primaryPackage = "c",
            primarySlot = VirtualDisplaySlot.APP_3,
            freeWindowBounds = bounds,
            freeWindowWorkWidth = 1000,
            freeWindowWorkHeight = 600,
            additionalFreeWindows = listOf(
                VirtualDisplayFreeWindowEntry("a", VirtualDisplaySlot.PRIMARY, bounds),
                VirtualDisplayFreeWindowEntry("b", VirtualDisplaySlot.SECONDARY, bounds),
            ),
        )

        val expanded = virtualDisplayStateAfterFreeWindowExpanded(
            state = state,
            slot = VirtualDisplaySlot.SECONDARY,
            revision = 14L,
        )
        requireNotNull(expanded)
        assertEquals(VirtualDisplayLayoutMode.EMBEDDED, expanded.mode)
        assertEquals("b", expanded.primaryPackage)
        assertEquals(VirtualDisplaySlot.SECONDARY, expanded.primarySlot)
        assertEquals(setOf(VirtualDisplaySlot.SECONDARY), expanded.visibleVirtualDisplaySlots())
        assertTrue(expanded.additionalFreeWindows.isEmpty())
        assertEquals(0, expanded.freeWindowWorkWidth)
        assertEquals(14L, expanded.revision)

        assertNull(
            virtualDisplayStateAfterFreeWindowExpanded(
                state = state,
                slot = VirtualDisplaySlot.APP_4,
                revision = 15L,
            ),
        )
        assertNull(
            virtualDisplayStateAfterFreeWindowExpanded(
                state = state.copy(mode = VirtualDisplayLayoutMode.EMBEDDED),
                slot = VirtualDisplaySlot.SECONDARY,
                revision = 16L,
            ),
        )
    }

    @Test
    fun expandingAProgramWindowReusesItsSlotInTheWorkAreaLayout() {
        val session = VirtualDisplayProgramWindowSession(
            windowId = "window-1",
            packageName = "nav.app",
            slot = VirtualDisplaySlot.APP_5,
            pageIndex = 1,
        )

        val expanded = virtualDisplayStateAfterProgramWindowExpanded(
            session = session,
            revision = 21L,
        )
        assertEquals(VirtualDisplayLayoutMode.EMBEDDED, expanded.mode)
        assertEquals("nav.app", expanded.primaryPackage)
        assertEquals(VirtualDisplaySlot.APP_5, expanded.primarySlot)
        assertEquals(setOf(VirtualDisplaySlot.APP_5), expanded.visibleVirtualDisplaySlots())
        assertEquals(21L, expanded.revision)
    }

    @Test
    fun settlingDesktopPageSuspendsOnlyAwayPageProgramWindows() {
        fun session(id: String, page: Int, pageSuspended: Boolean = false) =
            VirtualDisplayProgramWindowSession(
                windowId = id,
                packageName = "pkg.$id",
                slot = VirtualDisplaySlot.APP_3,
                pageIndex = page,
                pageSuspended = pageSuspended,
            )

        val sessions = mapOf(
            "a" to session("a", 0),
            "b" to session("b", 1, pageSuspended = true),
            "c" to session("c", 1),
            "d" to session("d", 2),
        )
        val plan = resolveProgramWindowPageSettle(sessions, pageIndex = 1)
        assertTrue(plan.hasResumableSessions)
        assertEquals(
            setOf("a", "d"),
            plan.newlySuspendedSessions.map { it.windowId }.toSet(),
        )
        assertTrue(plan.sessions.getValue("a").suspended)
        assertTrue(plan.sessions.getValue("d").suspended)
        // The page reason is cleared for the returning page; the caller then validates its task.
        assertFalse(plan.sessions.getValue("b").pageSuspended)
        assertFalse(plan.sessions.getValue("b").suspended)
        assertFalse(plan.sessions.getValue("c").suspended)

        // Settling the same page without previously hidden widgets does not schedule a resume.
        val ownPage = resolveProgramWindowPageSettle(sessions.filterKeys { it == "c" }, pageIndex = 1)
        assertFalse(ownPage.hasResumableSessions)
        assertTrue(ownPage.newlySuspendedSessions.isEmpty())
        assertFalse(ownPage.sessions.getValue("c").suspended)

        val returning = resolveProgramWindowPageSettle(sessions.filterKeys { it == "b" }, pageIndex = 1)
        assertTrue(returning.hasResumableSessions)
        assertTrue(returning.newlySuspendedSessions.isEmpty())
    }

    @Test
    fun mainAppCoverSuspendsProgramWindowIndependentlyOfItsPage() {
        val session = VirtualDisplayProgramWindowSession(
            windowId = "window",
            packageName = "nav.app",
            slot = VirtualDisplaySlot.APP_3,
            pageIndex = 1,
        )
        val covered = session.copy(coveredByMainApp = true)
        val pageAway = session.copy(pageSuspended = true)

        assertFalse(session.suspended)
        assertTrue(covered.suspended)
        assertFalse(covered.pageSuspended)
        assertTrue(pageAway.suspended)
        assertTrue(pageAway.copy(coveredByMainApp = true).suspended)

        // A page settle only clears the page reason; the main-app coverage stays in place.
        val plan = resolveProgramWindowPageSettle(
            sessions = mapOf("window" to covered),
            pageIndex = 1,
        )
        assertFalse(plan.hasResumableSessions)
        assertTrue(plan.sessions.getValue("window").coveredByMainApp)
        assertTrue(plan.sessions.getValue("window").suspended)
    }

    @Test
    fun appLaunchModeMenu_hidesFreeWindowByDefaultWhileKeepingImplementation() {
        assertEquals(
            listOf(
                LauncherAppLaunchMode.EMBEDDED,
                LauncherAppLaunchMode.FULL_WIDTH,
                LauncherAppLaunchMode.FULLSCREEN,
            ),
            visibleAppLaunchModes(),
        )
        assertEquals(
            listOf(
                LauncherAppLaunchMode.EMBEDDED,
                LauncherAppLaunchMode.FULL_WIDTH,
                LauncherAppLaunchMode.FREE_WINDOW,
                LauncherAppLaunchMode.FULLSCREEN,
            ),
            visibleAppLaunchModes(includeFreeWindow = true),
        )
    }

    @Test
    fun overlayCoverSuspendsProgramWindowIndependentlyOfPageAndMainApp() {
        val session = VirtualDisplayProgramWindowSession(
            windowId = "window",
            packageName = "nav.app",
            slot = VirtualDisplaySlot.PRIMARY,
            pageIndex = 0,
        )
        assertFalse(session.suspended)

        val overlayCovered = session.copy(coveredByOverlay = true)
        assertTrue(overlayCovered.suspended)
        assertFalse(overlayCovered.pageSuspended)
        assertFalse(overlayCovered.coveredByMainApp)

        val plan = resolveProgramWindowPageSettle(
            sessions = mapOf("window" to overlayCovered),
            pageIndex = 0,
        )
        assertTrue(plan.sessions.getValue("window").coveredByOverlay)
        assertTrue(plan.sessions.getValue("window").suspended)
    }

    @Test
    fun shouldPauseProgramWindowsForOverlay_triggersOnSettingsShadeSystemOverlayCamerasOrStoppedHome() {
        fun eval(
            isAnyLauncherOverlayOpen: Boolean = false,
            hasSavedStateForSettings: Boolean = false,
            isSystemOverlayVisible: Boolean = false,
            isAvmActive: Boolean = false,
            isAvmBlankShowing: Boolean = false,
            isScreenOffShowing: Boolean = false,
            isCamdCameraActive: Boolean = false,
            isHomeActivityStarted: Boolean = true,
            hiddenForExternalApp: Boolean = false,
        ): Boolean = shouldPauseProgramWindowsForOverlay(
            isAnyLauncherOverlayOpen = isAnyLauncherOverlayOpen,
            hasSavedStateForSettings = hasSavedStateForSettings,
            isSystemOverlayVisible = isSystemOverlayVisible,
            isAvmActive = isAvmActive,
            isAvmBlankShowing = isAvmBlankShowing,
            isScreenOffShowing = isScreenOffShowing,
            isCamdCameraActive = isCamdCameraActive,
            isHomeActivityStarted = isHomeActivityStarted,
            hiddenForExternalApp = hiddenForExternalApp,
        )

        assertFalse(eval())
        assertTrue(eval(isAnyLauncherOverlayOpen = true))
        assertTrue(eval(hasSavedStateForSettings = true))
        assertTrue(eval(isSystemOverlayVisible = true))
        assertTrue(eval(isAvmActive = true))
        assertTrue(eval(isAvmBlankShowing = true))
        assertTrue(eval(isScreenOffShowing = true))
        assertTrue(eval(isCamdCameraActive = true))
        assertTrue(eval(isHomeActivityStarted = false))
        assertTrue(eval(hiddenForExternalApp = true))
    }

    @Test
    fun isSystemOverlayWindowCoveringDesktop_detectsSystemShadeAndIgnoresStatusBarAndOwnPackage() {
        val ownPkg = "ras.dashing.tbox.launcher"
        // Expanded Android notification shade (TYPE_SYSTEM, focused, fullscreen)
        assertTrue(
            isSystemOverlayWindowCoveringDesktop(
                type = android.view.accessibility.AccessibilityWindowInfo.TYPE_SYSTEM,
                isFocused = true,
                isActive = true,
                packageName = "com.android.systemui",
                ownPackage = ownPkg,
                left = 0,
                top = 0,
                right = 1920,
                bottom = 1080,
            ),
        )
        // Thin status bar is ignored even if active
        assertFalse(
            isSystemOverlayWindowCoveringDesktop(
                type = android.view.accessibility.AccessibilityWindowInfo.TYPE_SYSTEM,
                isFocused = false,
                isActive = true,
                packageName = "com.android.systemui",
                ownPackage = ownPkg,
                left = 0,
                top = 0,
                right = 1920,
                bottom = 60,
            ),
        )
        // Own package overlay is tracked via isAnyLauncherOverlayOpen, not system overlay detector
        assertFalse(
            isSystemOverlayWindowCoveringDesktop(
                type = android.view.accessibility.AccessibilityWindowInfo.TYPE_SYSTEM,
                isFocused = true,
                isActive = true,
                packageName = ownPkg,
                ownPackage = ownPkg,
                left = 0,
                top = 0,
                right = 1920,
                bottom = 1080,
            ),
        )
        // Regular app window is not treated as a system overlay
        assertFalse(
            isSystemOverlayWindowCoveringDesktop(
                type = android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION,
                isFocused = true,
                isActive = true,
                packageName = "ru.yandex.yandexnavi",
                ownPackage = ownPkg,
                left = 377,
                top = 57,
                right = 1920,
                bottom = 1006,
            ),
        )
    }
}
