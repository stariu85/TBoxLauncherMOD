package vad.dashing.tbox.ui.launcher

import android.content.pm.ApplicationInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import vad.dashing.dclwm.Protocol
import vad.dashing.dclwm.WindowTask

class LauncherVirtualDisplayPolicyTest {

    @Test
    fun uiStateVisibilityFlags_matchLayoutMode() {
        val hidden = VirtualDisplayUiState(mode = VirtualDisplayLayoutMode.HIDDEN)
        assertFalse(hidden.hasAnyVisible)
        assertFalse(hidden.isPrimaryVisible)
        assertFalse(hidden.isSecondaryVisible)

        val embedded = VirtualDisplayUiState(
            mode = VirtualDisplayLayoutMode.EMBEDDED,
            primaryPackage = "ru.yandex.yandexnavi",
        )
        assertTrue(embedded.hasAnyVisible)
        assertTrue(embedded.isPrimaryVisible)
        assertFalse(embedded.isSecondaryVisible)

        val fullWidth = VirtualDisplayUiState(
            mode = VirtualDisplayLayoutMode.FULL_WIDTH,
            primaryPackage = "ru.yandex.yandexnavi",
        )
        assertTrue(fullWidth.hasAnyVisible)
        assertTrue(fullWidth.isPrimaryVisible)
        assertFalse(fullWidth.isSecondaryVisible)

        val split = VirtualDisplayUiState(
            mode = VirtualDisplayLayoutMode.SPLIT,
            splitLeftRatio = 0.6f,
            primaryPackage = "ru.yandex.yandexnavi",
            secondaryPackage = "com.vk.vkvideo",
        )
        assertTrue(split.hasAnyVisible)
        assertTrue(split.isPrimaryVisible)
        assertTrue(split.isSecondaryVisible)
    }

    @Test
    fun normalizeVirtualDisplayDimension_clampsMinimumAndPreservesOddSizes() {
        assertEquals(200, normalizeVirtualDisplayDimension(0))
        assertEquals(200, normalizeVirtualDisplayDimension(-50))
        assertEquals(200, normalizeVirtualDisplayDimension(199))
        assertEquals(200, normalizeVirtualDisplayDimension(200))
        assertEquals(201, normalizeVirtualDisplayDimension(201))
        assertEquals(1577, normalizeVirtualDisplayDimension(1577))
        assertEquals(949, normalizeVirtualDisplayDimension(949))
        assertEquals(1920, normalizeVirtualDisplayDimension(1920))
    }

    @Test
    fun avmRestore_returnsSameLayoutOnlyOverHiddenCurrentState() {
        val split = VirtualDisplayUiState(
            mode = VirtualDisplayLayoutMode.SPLIT,
            splitLeftRatio = 0.65f,
            primaryPackage = "ru.yandex.yandexnavi",
            secondaryPackage = "com.vk.vkvideo",
            revision = 4L,
        )

        val restored = resolveVirtualDisplayStateAfterAvm(
            savedState = split,
            currentState = split.copy(mode = VirtualDisplayLayoutMode.HIDDEN),
            revision = 9L,
        )

        assertEquals(VirtualDisplayLayoutMode.SPLIT, restored?.mode)
        assertEquals(0.65f, restored?.splitLeftRatio)
        assertEquals("ru.yandex.yandexnavi", restored?.primaryPackage)
        assertEquals("com.vk.vkvideo", restored?.secondaryPackage)
        assertEquals(9L, restored?.revision)

        assertNull(
            resolveVirtualDisplayStateAfterAvm(
                savedState = null,
                currentState = VirtualDisplayUiState(),
                revision = 10L,
            ),
        )
        assertNull(
            resolveVirtualDisplayStateAfterAvm(
                savedState = split,
                currentState = VirtualDisplayUiState(
                    mode = VirtualDisplayLayoutMode.EMBEDDED,
                    primaryPackage = "com.example.newapp",
                ),
                revision = 11L,
            ),
        )
    }

    @Test
    fun settingsRestore_preservesLiveLayoutsAndFallsBackWhenSecondaryClosed() {
        val split = VirtualDisplayUiState(
            mode = VirtualDisplayLayoutMode.SPLIT,
            splitLeftRatio = 0.6f,
            primaryPackage = "ru.yandex.yandexnavi",
            secondaryPackage = "com.vk.vkvideo",
            primarySlot = VirtualDisplaySlot.PRIMARY,
            secondarySlot = VirtualDisplaySlot.APP_2,
            revision = 4L,
        )

        val restoredSplit = resolveVirtualDisplayStateAfterSettings(
            savedState = split,
            currentState = split.copy(mode = VirtualDisplayLayoutMode.HIDDEN),
            slotPackages = mapOf(
                VirtualDisplaySlot.PRIMARY to listOf("ru.yandex.yandexnavi"),
                VirtualDisplaySlot.APP_2 to listOf("com.vk.vkvideo"),
            ),
            revision = 12L,
        )
        assertEquals(VirtualDisplayLayoutMode.SPLIT, restoredSplit?.mode)
        assertEquals("ru.yandex.yandexnavi", restoredSplit?.primaryPackage)
        assertEquals("com.vk.vkvideo", restoredSplit?.secondaryPackage)
        assertEquals(12L, restoredSplit?.revision)

        val fallbackSingle = resolveVirtualDisplayStateAfterSettings(
            savedState = split,
            currentState = split.copy(mode = VirtualDisplayLayoutMode.HIDDEN),
            slotPackages = mapOf(
                VirtualDisplaySlot.PRIMARY to listOf("ru.yandex.yandexnavi"),
                VirtualDisplaySlot.APP_2 to emptyList(),
            ),
            revision = 13L,
        )
        assertEquals(VirtualDisplayLayoutMode.EMBEDDED, fallbackSingle?.mode)
        assertEquals("ru.yandex.yandexnavi", fallbackSingle?.primaryPackage)
        assertNull(fallbackSingle?.secondaryPackage)

        assertNull(
            resolveVirtualDisplayStateAfterSettings(
                savedState = split,
                currentState = split.copy(mode = VirtualDisplayLayoutMode.HIDDEN),
                slotPackages = mapOf(
                    VirtualDisplaySlot.PRIMARY to emptyList(),
                    VirtualDisplaySlot.APP_2 to listOf("com.vk.vkvideo"),
                ),
                revision = 14L,
            ),
        )
    }

    @Test
    fun splitSwap_exchangesAppsAndPreservesTheirWidths() {
        val split = VirtualDisplayUiState(
            mode = VirtualDisplayLayoutMode.SPLIT,
            splitLeftRatio = 0.65f,
            primaryPackage = "ru.yandex.yandexnavi",
            secondaryPackage = "com.vk.vkvideo",
            primarySlot = VirtualDisplaySlot.APP_2,
            secondarySlot = VirtualDisplaySlot.APP_3,
            revision = 4L,
        )

        val swapped = resolveVirtualDisplaySplitSwap(split, revision = 9L)!!

        assertEquals(0.35f, swapped.splitLeftRatio, 0.0001f)
        assertEquals("com.vk.vkvideo", swapped.primaryPackage)
        assertEquals("ru.yandex.yandexnavi", swapped.secondaryPackage)
        assertEquals(VirtualDisplaySlot.APP_3, swapped.primarySlot)
        assertEquals(VirtualDisplaySlot.APP_2, swapped.secondarySlot)
        assertEquals(9L, swapped.revision)
        assertEquals(0.65f, 1f - swapped.splitLeftRatio, 0.0001f)
        assertNull(resolveVirtualDisplaySplitSwap(split.copy(mode = VirtualDisplayLayoutMode.EMBEDDED), 10L))
        assertNull(resolveVirtualDisplaySplitSwap(split.copy(splitPickerVisible = true), 11L))
    }

    @Test
    fun experimentalVirtualDisplayDpi_supportsGlobalAndPerAppValues() {
        assertEquals(listOf(120, 160, 200, 240), EXPERIMENTAL_VIRTUAL_DISPLAY_DPIS)
        assertEquals(160, DEFAULT_EXPERIMENTAL_VIRTUAL_DISPLAY_DPI)
        EXPERIMENTAL_VIRTUAL_DISPLAY_DPIS.forEach { dpi ->
            assertEquals(dpi, normalizeExperimentalVirtualDisplayDpi(dpi))
        }
        assertEquals(160, normalizeExperimentalVirtualDisplayDpi(100))
        assertEquals(160, normalizeExperimentalVirtualDisplayDpi(320))
        assertEquals(
            160,
            resolveExperimentalVirtualDisplayDpi(globalDpi = 240, perAppDpi = 160, usePerAppDpi = true),
        )
        assertEquals(
            240,
            resolveExperimentalVirtualDisplayDpi(globalDpi = 240, perAppDpi = 160, usePerAppDpi = false),
        )
        assertEquals(
            200,
            resolveExperimentalVirtualDisplayDpi(globalDpi = 200, perAppDpi = null, usePerAppDpi = true),
        )
        assertEquals(
            200,
            resolveExperimentalVirtualDisplayDpi(globalDpi = 200, perAppDpi = 100, usePerAppDpi = true),
        )
    }

    @Test
    fun experimentalVirtualDisplayProgramWindowDpi_isSeparateFromShortcutDpi() {
        // A window override wins while the app shortcut keeps its own per-app value.
        assertEquals(
            120,
            resolveExperimentalVirtualDisplayProgramWindowDpi(
                globalDpi = 240,
                perAppDpi = 200,
                perWindowDpi = 120,
                usePerAppDpi = true,
            ),
        )
        assertEquals(
            200,
            resolveExperimentalVirtualDisplayDpi(
                globalDpi = 240,
                perAppDpi = 200,
                usePerAppDpi = true,
            ),
        )
        // Until a window value is set, the window keeps inheriting the app/global DPI.
        assertEquals(
            200,
            resolveExperimentalVirtualDisplayProgramWindowDpi(
                globalDpi = 240,
                perAppDpi = 200,
                perWindowDpi = null,
                usePerAppDpi = true,
            ),
        )
        // A window override also works when the app itself has no per-app override.
        assertEquals(
            120,
            resolveExperimentalVirtualDisplayProgramWindowDpi(
                globalDpi = 240,
                perAppDpi = null,
                perWindowDpi = 120,
                usePerAppDpi = true,
            ),
        )
        // Per-app DPI being disabled ignores both overrides; invalid values fall back.
        assertEquals(
            240,
            resolveExperimentalVirtualDisplayProgramWindowDpi(
                globalDpi = 240,
                perAppDpi = 200,
                perWindowDpi = 120,
                usePerAppDpi = false,
            ),
        )
        assertEquals(
            200,
            resolveExperimentalVirtualDisplayProgramWindowDpi(
                globalDpi = 240,
                perAppDpi = 200,
                perWindowDpi = 777,
                usePerAppDpi = true,
            ),
        )
    }

    @Test
    fun programWindowAutoLaunchRequiresStage3VisibleDesktopAndNoLiveSession() {
        assertTrue(
            shouldAutoLaunchProgramWindow(
                autoLaunchEnabled = true,
                launcherFullyLoaded = true,
                desktopVisible = true,
                hasSession = false,
            ),
        )
        assertFalse(
            shouldAutoLaunchProgramWindow(
                autoLaunchEnabled = false,
                launcherFullyLoaded = true,
                desktopVisible = true,
                hasSession = false,
            ),
        )
        assertFalse(
            shouldAutoLaunchProgramWindow(
                autoLaunchEnabled = true,
                launcherFullyLoaded = false,
                desktopVisible = true,
                hasSession = false,
            ),
        )
        assertFalse(
            shouldAutoLaunchProgramWindow(
                autoLaunchEnabled = true,
                launcherFullyLoaded = true,
                desktopVisible = false,
                hasSession = false,
            ),
        )
        assertFalse(
            shouldAutoLaunchProgramWindow(
                autoLaunchEnabled = true,
                launcherFullyLoaded = true,
                desktopVisible = true,
                hasSession = true,
            ),
        )
        assertFalse(
            shouldAutoLaunchProgramWindow(
                autoLaunchEnabled = true,
                launcherFullyLoaded = true,
                desktopVisible = true,
                hasSession = false,
                manuallyClosed = true,
            ),
        )
    }

    @Test
    fun programWindowAutoLaunchSpacingWaitsTwoSecondsBetweenLaunches() {
        assertEquals(5_000L, PROGRAM_WINDOW_AUTO_LAUNCH_INITIAL_DELAY_MS)
        assertEquals(2_000L, PROGRAM_WINDOW_AUTO_LAUNCH_STEP_DELAY_MS)
        assertEquals(0L, resolveProgramWindowAutoLaunchDelayMs(lastLaunchAtMs = null, nowElapsedMs = 10_000L))
        assertEquals(2_000L, resolveProgramWindowAutoLaunchDelayMs(lastLaunchAtMs = 10_000L, nowElapsedMs = 10_000L))
        assertEquals(1_250L, resolveProgramWindowAutoLaunchDelayMs(lastLaunchAtMs = 10_000L, nowElapsedMs = 10_750L))
        assertEquals(0L, resolveProgramWindowAutoLaunchDelayMs(lastLaunchAtMs = 10_000L, nowElapsedMs = 12_000L))
        assertEquals(0L, resolveProgramWindowAutoLaunchDelayMs(lastLaunchAtMs = 10_000L, nowElapsedMs = 15_000L))
    }

    @Test
    fun resolveVirtualDisplayGroup_splitsIntoNavigationPairAndFourOtherSlots() {
        assertEquals(
            listOf(VirtualDisplayGroup.NAVIGATION, VirtualDisplayGroup.OTHER),
            VirtualDisplayGroup.entries,
        )
        assertEquals(
            listOf(VirtualDisplaySlot.PRIMARY, VirtualDisplaySlot.SECONDARY),
            VirtualDisplayGroup.NAVIGATION.slots,
        )
        assertEquals(
            listOf(
                VirtualDisplaySlot.APP_2,
                VirtualDisplaySlot.APP_3,
                VirtualDisplaySlot.APP_4,
                VirtualDisplaySlot.APP_5,
            ),
            VirtualDisplayGroup.OTHER.slots,
        )

        assertEquals(VirtualDisplayGroup.NAVIGATION, resolveVirtualDisplayGroup("ru.yandex.yandexnavi"))
        assertEquals(VirtualDisplayGroup.NAVIGATION, resolveVirtualDisplayGroup("ru.dublgis.dgismobile"))
        assertEquals(VirtualDisplayGroup.NAVIGATION, resolveVirtualDisplayGroup("com.tencent.wecarnavi"))
        assertEquals(
            VirtualDisplayGroup.NAVIGATION,
            resolveVirtualDisplayGroup("com.custom.maps", appCategory = ApplicationInfo.CATEGORY_MAPS),
        )
        assertEquals(
            VirtualDisplayGroup.NAVIGATION,
            resolveVirtualDisplayGroup("com.custom.nav", hasMapsCategoryIntent = true),
        )

        assertEquals(VirtualDisplayGroup.OTHER, resolveVirtualDisplayGroup("ru.yandex.music"))
        assertEquals(VirtualDisplayGroup.OTHER, resolveVirtualDisplayGroup("com.vk.vkvideo"))
        assertEquals(VirtualDisplayGroup.OTHER, resolveVirtualDisplayGroup("com.google.android.youtube"))
        assertEquals(
            VirtualDisplayGroup.OTHER,
            resolveVirtualDisplayGroup("com.custom.audio", appCategory = ApplicationInfo.CATEGORY_AUDIO),
        )
        assertEquals(
            VirtualDisplayGroup.OTHER,
            resolveVirtualDisplayGroup("com.custom.video", appCategory = ApplicationInfo.CATEGORY_VIDEO),
        )
        assertEquals(VirtualDisplayGroup.OTHER, resolveVirtualDisplayGroup("org.telegram.messenger"))
        assertEquals(VirtualDisplayGroup.OTHER, resolveVirtualDisplayGroup("com.android.settings"))
    }

    @Test
    fun groupSingleLaunch_alternatesScreensAndCyclesFourOtherDisplays() {
        val slotPackages = mutableMapOf<VirtualDisplaySlot, List<String>>()
        val lastAllocated = mutableMapOf<VirtualDisplayGroup, VirtualDisplaySlot>()

        val nav1 = selectVirtualDisplaySlotForGroupSingleLaunch(
            slotPackages = slotPackages,
            lastAllocatedSlot = lastAllocated[VirtualDisplayGroup.NAVIGATION],
            packageName = "ru.yandex.yandexnavi",
            group = VirtualDisplayGroup.NAVIGATION,
        )!!
        assertEquals(VirtualDisplaySlot.PRIMARY, nav1.slot)
        assertTrue(nav1.newlyAllocated)
        slotPackages[nav1.slot] = listOf("ru.yandex.yandexnavi")
        lastAllocated[VirtualDisplayGroup.NAVIGATION] = nav1.slot

        val nav2 = selectVirtualDisplaySlotForGroupSingleLaunch(
            slotPackages = slotPackages,
            lastAllocatedSlot = lastAllocated[VirtualDisplayGroup.NAVIGATION],
            packageName = "ru.dublgis.dgismobile",
            group = VirtualDisplayGroup.NAVIGATION,
        )!!
        assertEquals(VirtualDisplaySlot.SECONDARY, nav2.slot)
        assertTrue(nav2.newlyAllocated)
        slotPackages[nav2.slot] = listOf("ru.dublgis.dgismobile")
        lastAllocated[VirtualDisplayGroup.NAVIGATION] = nav2.slot

        // 3rd app in same group launches on first display without closing nav1
        val nav3 = selectVirtualDisplaySlotForGroupSingleLaunch(
            slotPackages = slotPackages,
            lastAllocatedSlot = lastAllocated[VirtualDisplayGroup.NAVIGATION],
            packageName = "com.google.android.apps.maps",
            group = VirtualDisplayGroup.NAVIGATION,
        )!!
        assertEquals(VirtualDisplaySlot.PRIMARY, nav3.slot)
        assertTrue(nav3.newlyAllocated)
        slotPackages[nav3.slot] = listOf("ru.yandex.yandexnavi", "com.google.android.apps.maps")
        lastAllocated[VirtualDisplayGroup.NAVIGATION] = nav3.slot

        // Re-launching nav1 reuses PRIMARY without advancing group alternation
        val nav1Reopen = selectVirtualDisplaySlotForGroupSingleLaunch(
            slotPackages = slotPackages,
            lastAllocatedSlot = lastAllocated[VirtualDisplayGroup.NAVIGATION],
            packageName = "ru.yandex.yandexnavi",
            group = VirtualDisplayGroup.NAVIGATION,
        )!!
        assertEquals(VirtualDisplaySlot.PRIMARY, nav1Reopen.slot)
        assertFalse(nav1Reopen.newlyAllocated)

        // 4th app in same group alternates to SECONDARY
        val nav4 = selectVirtualDisplaySlotForGroupSingleLaunch(
            slotPackages = slotPackages,
            lastAllocatedSlot = lastAllocated[VirtualDisplayGroup.NAVIGATION],
            packageName = "com.waze",
            group = VirtualDisplayGroup.NAVIGATION,
        )!!
        assertEquals(VirtualDisplaySlot.SECONDARY, nav4.slot)
        assertTrue(nav4.newlyAllocated)

        // Non-navigation apps allocate across all 4 OTHER displays (APP_2..APP_5) and then wrap to APP_2
        val otherApps = listOf(
            "ru.yandex.music" to VirtualDisplaySlot.APP_2,
            "org.telegram.messenger" to VirtualDisplaySlot.APP_3,
            "com.vk.vkvideo" to VirtualDisplaySlot.APP_4,
            "com.android.settings" to VirtualDisplaySlot.APP_5,
        )
        otherApps.forEach { (pkg, expectedSlot) ->
            val alloc = selectVirtualDisplaySlotForGroupSingleLaunch(
                slotPackages = slotPackages,
                lastAllocatedSlot = lastAllocated[VirtualDisplayGroup.OTHER],
                packageName = pkg,
                group = VirtualDisplayGroup.OTHER,
            )!!
            assertEquals(expectedSlot, alloc.slot)
            assertTrue(alloc.newlyAllocated)
            slotPackages[alloc.slot] = listOf(pkg)
            lastAllocated[VirtualDisplayGroup.OTHER] = alloc.slot
        }

        // 5th non-navigation app wraps back to APP_2 without closing ru.yandex.music
        val other5 = selectVirtualDisplaySlotForGroupSingleLaunch(
            slotPackages = slotPackages,
            lastAllocatedSlot = lastAllocated[VirtualDisplayGroup.OTHER],
            packageName = "com.google.android.youtube",
            group = VirtualDisplayGroup.OTHER,
        )!!
        assertEquals(VirtualDisplaySlot.APP_2, other5.slot)
        assertTrue(other5.newlyAllocated)
        slotPackages[other5.slot] = listOf("ru.yandex.music", "com.google.android.youtube")
        lastAllocated[VirtualDisplayGroup.OTHER] = other5.slot

        // Re-opening telegram reuses APP_3 without advancing OTHER cycle
        val otherReopen = selectVirtualDisplaySlotForGroupSingleLaunch(
            slotPackages = slotPackages,
            lastAllocatedSlot = lastAllocated[VirtualDisplayGroup.OTHER],
            packageName = "org.telegram.messenger",
            group = VirtualDisplayGroup.OTHER,
        )!!
        assertEquals(VirtualDisplaySlot.APP_3, otherReopen.slot)
        assertFalse(otherReopen.newlyAllocated)

        // 6th non-navigation app advances to APP_3
        val other6 = selectVirtualDisplaySlotForGroupSingleLaunch(
            slotPackages = slotPackages,
            lastAllocatedSlot = lastAllocated[VirtualDisplayGroup.OTHER],
            packageName = "ru.kinopoisk",
            group = VirtualDisplayGroup.OTHER,
        )!!
        assertEquals(VirtualDisplaySlot.APP_3, other6.slot)
        assertTrue(other6.newlyAllocated)
    }

    @Test
    fun groupSplit_movesSecondAppFromSharedDisplayToNeighborInSameGroup() {
        val slotPackages = mapOf(
            VirtualDisplaySlot.PRIMARY to listOf("ru.yandex.yandexnavi", "com.google.android.apps.maps"),
            VirtualDisplaySlot.SECONDARY to listOf("ru.dublgis.dgismobile"),
            VirtualDisplaySlot.APP_2 to listOf("com.vk.vkvideo", "org.telegram.messenger"),
            VirtualDisplaySlot.APP_3 to listOf("ru.yandex.music"),
        )
        val lastAllocated = mapOf(
            VirtualDisplayGroup.NAVIGATION to VirtualDisplaySlot.PRIMARY,
            VirtualDisplayGroup.OTHER to VirtualDisplaySlot.APP_3,
        )

        // Splitting two apps currently sharing PRIMARY (right picker / preset): second moves to SECONDARY
        val rightSplit = selectVirtualDisplaySlotsForGroupSplit(
            slotPackages = slotPackages,
            lastAllocatedByGroup = lastAllocated,
            activePackagesBySlot = mapOf(VirtualDisplaySlot.PRIMARY to "com.google.android.apps.maps"),
            leftPackage = "com.google.android.apps.maps",
            rightPackage = "ru.yandex.yandexnavi",
            leftGroup = VirtualDisplayGroup.NAVIGATION,
            rightGroup = VirtualDisplayGroup.NAVIGATION,
        )!!
        assertEquals(VirtualDisplaySlot.PRIMARY, rightSplit.leftSlot)
        assertEquals(VirtualDisplaySlot.SECONDARY, rightSplit.rightSlot)
        assertEquals(VirtualDisplaySlot.PRIMARY, rightSplit.movedPackageFromSlot)
        assertEquals("ru.yandex.yandexnavi", rightSplit.movedPackage)

        // Splitting from left picker while Maps is active on PRIMARY: picked background app (Navi) moves to SECONDARY
        val leftPickerSplit = selectVirtualDisplaySlotsForGroupSplit(
            slotPackages = slotPackages,
            lastAllocatedByGroup = lastAllocated,
            activePackagesBySlot = mapOf(VirtualDisplaySlot.PRIMARY to "com.google.android.apps.maps"),
            leftPackage = "ru.yandex.yandexnavi",
            rightPackage = "com.google.android.apps.maps",
            leftGroup = VirtualDisplayGroup.NAVIGATION,
            rightGroup = VirtualDisplayGroup.NAVIGATION,
        )!!
        assertEquals(VirtualDisplaySlot.SECONDARY, leftPickerSplit.leftSlot)
        assertEquals(VirtualDisplaySlot.PRIMARY, leftPickerSplit.rightSlot)
        assertEquals(VirtualDisplaySlot.PRIMARY, leftPickerSplit.movedPackageFromSlot)
        assertEquals("ru.yandex.yandexnavi", leftPickerSplit.movedPackage)

        // Splitting two OTHER apps sharing APP_2 moves the second app to an empty OTHER slot (APP_4)
        val otherSharedSplit = selectVirtualDisplaySlotsForGroupSplit(
            slotPackages = slotPackages,
            lastAllocatedByGroup = lastAllocated,
            activePackagesBySlot = mapOf(VirtualDisplaySlot.APP_2 to "com.vk.vkvideo"),
            leftPackage = "com.vk.vkvideo",
            rightPackage = "org.telegram.messenger",
            leftGroup = VirtualDisplayGroup.OTHER,
            rightGroup = VirtualDisplayGroup.OTHER,
        )!!
        assertEquals(VirtualDisplaySlot.APP_2, otherSharedSplit.leftSlot)
        assertEquals(VirtualDisplaySlot.APP_4, otherSharedSplit.rightSlot)
        assertEquals(VirtualDisplaySlot.APP_2, otherSharedSplit.movedPackageFromSlot)
        assertEquals("org.telegram.messenger", otherSharedSplit.movedPackage)

        // Cross-group split keeps each app in its own group's displays without moving across groups
        val crossGroupSplit = selectVirtualDisplaySlotsForGroupSplit(
            slotPackages = slotPackages,
            lastAllocatedByGroup = lastAllocated,
            activePackagesBySlot = mapOf(
                VirtualDisplaySlot.PRIMARY to "com.google.android.apps.maps",
                VirtualDisplaySlot.APP_2 to "com.vk.vkvideo",
            ),
            leftPackage = "com.google.android.apps.maps",
            rightPackage = "com.vk.vkvideo",
            leftGroup = VirtualDisplayGroup.NAVIGATION,
            rightGroup = VirtualDisplayGroup.OTHER,
        )!!
        assertEquals(VirtualDisplaySlot.PRIMARY, crossGroupSplit.leftSlot)
        assertEquals(VirtualDisplaySlot.APP_2, crossGroupSplit.rightSlot)
        assertNull(crossGroupSplit.movedPackage)
    }

    @Test
    fun interactiveSplitRatio_clampsPreviewToExistingAppMinimum() {
        assertEquals(0.95f, normalizeInteractiveSplitRatio(1.1f), 0.0001f)
        assertEquals(0.2f, normalizeInteractiveSplitRatio(0.1f), 0.0001f)
        assertEquals(0.6f, normalizeInteractiveSplitRatio(0.6f), 0.0001f)
        assertFalse(shouldCommitInteractiveSplit(0.8f))
        assertTrue(shouldCommitInteractiveSplit(0.75f))
        assertTrue(shouldCommitInteractiveSplit(0.6f))
    }

    @Test
    fun splitPickerCenterHandle_mirrorsPositionAndDragWhenPickerOnLeft() {
        val rightPickerState = VirtualDisplayUiState(
            mode = VirtualDisplayLayoutMode.SPLIT,
            primaryPackage = "ru.yandex.yandexnavi",
            splitLeftRatio = 0.6f,
            splitPickerVisible = true,
            splitPickerOnLeft = false,
        )
        val leftPickerState = rightPickerState.copy(splitPickerOnLeft = true)

        assertEquals(0.6f, resolveSplitHandleVisualLeftRatio(rightPickerState), 0.0001f)
        assertEquals(0.4f, resolveSplitHandleVisualLeftRatio(leftPickerState), 0.0001f)

        assertEquals(
            0.7f,
            computeSplitResizeRatioFromDrag(
                dragStartRatio = 0.6f,
                accumulatedDx = 100f,
                availableWidthPx = 1000f,
                pickerOnLeft = false,
            ),
            0.0001f,
        )
        assertEquals(
            0.5f,
            computeSplitResizeRatioFromDrag(
                dragStartRatio = 0.6f,
                accumulatedDx = 100f,
                availableWidthPx = 1000f,
                pickerOnLeft = true,
            ),
            0.0001f,
        )
        assertEquals(
            0.85f,
            computeSplitResizeRatioFromDrag(
                dragStartRatio = 0.6f,
                accumulatedDx = -250f,
                availableWidthPx = 1000f,
                pickerOnLeft = true,
            ),
            0.0001f,
        )
    }

    @Test
    fun splitResizeBeyondMinimum_collapsesTheSmallerDisplay() {
        assertEquals(VirtualDisplaySplitCollapse.PRIMARY, resolveVirtualDisplaySplitCollapse(0.19f))
        assertEquals(VirtualDisplaySplitCollapse.NONE, resolveVirtualDisplaySplitCollapse(0.2f))
        assertEquals(VirtualDisplaySplitCollapse.NONE, resolveVirtualDisplaySplitCollapse(0.8f))
        assertEquals(VirtualDisplaySplitCollapse.SECONDARY, resolveVirtualDisplaySplitCollapse(0.81f))
    }

    @Test
    fun virtualDisplayPickerPackages_sortByFrequencyThenRecency() {
        val sorted = sortVirtualDisplayPickerPackages(
            packages = listOf("com.example.a", "com.example.b", "com.example.c", "com.example.d"),
            launchCounts = mapOf(
                "com.example.a" to 2,
                "com.example.b" to 5,
                "com.example.c" to 5,
            ),
            recentPackages = listOf("com.example.c", "com.example.a", "com.example.b"),
        )

        assertEquals(
            listOf("com.example.c", "com.example.b", "com.example.a", "com.example.d"),
            sorted,
        )
    }

    @Test
    fun removePackageFromMultiAppSlot_promotesFallbackWithoutClosingDisplay() {
        val embedded = VirtualDisplayUiState(
            mode = VirtualDisplayLayoutMode.EMBEDDED,
            primaryPackage = "com.example.top",
            primarySlot = VirtualDisplaySlot.PRIMARY,
        )
        val promoted = virtualDisplayStateAfterPackageRemoved(
            state = embedded,
            slot = VirtualDisplaySlot.PRIMARY,
            removedPackage = "com.example.top",
            fallbackPackage = "com.example.under",
            revision = 4L,
        )
        assertEquals(VirtualDisplayLayoutMode.EMBEDDED, promoted.mode)
        assertEquals(VirtualDisplaySlot.PRIMARY, promoted.primarySlot)
        assertEquals("com.example.under", promoted.primaryPackage)

        val split = VirtualDisplayUiState(
            mode = VirtualDisplayLayoutMode.SPLIT,
            primaryPackage = "com.example.a",
            secondaryPackage = "com.example.b",
            primarySlot = VirtualDisplaySlot.PRIMARY,
            secondarySlot = VirtualDisplaySlot.APP_2,
        )
        val splitPromoted = virtualDisplayStateAfterPackageRemoved(
            state = split,
            slot = VirtualDisplaySlot.APP_2,
            removedPackage = "com.example.b",
            fallbackPackage = "com.example.b_under",
            revision = 5L,
        )
        assertEquals(VirtualDisplayLayoutMode.SPLIT, splitPromoted.mode)
        assertEquals("com.example.a", splitPromoted.primaryPackage)
        assertEquals("com.example.b_under", splitPromoted.secondaryPackage)
    }

    @Test
    fun releaseVisibleSplitSlot_keepsSurvivorAndLastReleaseHidesState() {
        val split = VirtualDisplayUiState(
            mode = VirtualDisplayLayoutMode.SPLIT,
            primaryPackage = "com.example.a",
            secondaryPackage = "com.example.b",
            primarySlot = VirtualDisplaySlot.APP_2,
            secondarySlot = VirtualDisplaySlot.APP_3,
        )
        val survivor = virtualDisplayStateAfterRelease(
            state = split,
            releasedSlot = VirtualDisplaySlot.APP_2,
            releasedPackage = "com.example.a",
            revision = 2L,
        )
        assertEquals(VirtualDisplayLayoutMode.EMBEDDED, survivor.mode)
        assertEquals(VirtualDisplaySlot.APP_3, survivor.primarySlot)
        assertEquals("com.example.b", survivor.primaryPackage)
        assertNull(survivor.secondaryPackage)

        val hidden = virtualDisplayStateAfterRelease(
            state = survivor,
            releasedSlot = VirtualDisplaySlot.APP_3,
            releasedPackage = "com.example.b",
            revision = 3L,
        )
        assertEquals(VirtualDisplayLayoutMode.HIDDEN, hidden.mode)
        assertNull(hidden.primaryPackage)
    }

    @Test
    fun previousTarget_usesLastOnHomeAndDifferentCurrentInApp() {
        val a = LaunchedTarget.SingleApp("com.example.a")
        val b = LaunchedTarget.SingleApp("com.example.b")
        val split = LaunchedTarget.SplitPreset(
            leftPackage = "com.example.c",
            rightPackage = "com.example.d",
        )
        val history = listOf(a, b, split)
        assertEquals(split, selectPreviousLaunchTarget(history, currentTarget = null, isHomeActive = true))
        assertEquals(b, selectPreviousLaunchTarget(history, currentTarget = split, isHomeActive = false))
        assertEquals(b, selectPreviousLaunchTarget(history, currentTarget = null, isHomeActive = false))
        assertEquals(a, selectPreviousLaunchTarget(listOf(a), currentTarget = a, isHomeActive = false))
        assertNull(selectPreviousLaunchTarget(emptyList(), currentTarget = null, isHomeActive = true))
    }

    @Test
    fun resolveAvailableUndoTarget_keepsFullscreenTargetsInOneAppPerDisplayMode() {
        val vdApp = LaunchedTarget.SingleApp("com.example.vd")
        val deadVdApp = LaunchedTarget.SingleApp("com.example.dead")
        val fullscreenApp = LaunchedTarget.SingleApp("com.example.full")
        val adHocFullscreenApp = LaunchedTarget.SingleApp("com.example.adhoc")
        val split = LaunchedTarget.SplitPreset(
            leftPackage = "com.example.vd",
            rightPackage = "com.example.vd2",
        )
        val liveResolver: (LaunchedTarget) -> LaunchedTarget? = { target ->
            when (target) {
                vdApp, split -> target
                else -> null
            }
        }

        assertEquals(
            vdApp,
            resolveAvailableUndoTarget(
                target = vdApp,
                oneAppPerDisplay = true,
                activeFullscreenPackage = null,
                isFullscreenPackage = { it == fullscreenApp.packageName },
                resolveVirtualDisplayTarget = liveResolver,
            ),
        )
        assertNull(
            resolveAvailableUndoTarget(
                target = deadVdApp,
                oneAppPerDisplay = true,
                activeFullscreenPackage = null,
                isFullscreenPackage = { it == fullscreenApp.packageName },
                resolveVirtualDisplayTarget = liveResolver,
            ),
        )
        assertEquals(
            fullscreenApp,
            resolveAvailableUndoTarget(
                target = fullscreenApp,
                oneAppPerDisplay = true,
                activeFullscreenPackage = null,
                isFullscreenPackage = { it == fullscreenApp.packageName },
                resolveVirtualDisplayTarget = liveResolver,
            ),
        )
        assertEquals(
            adHocFullscreenApp,
            resolveAvailableUndoTarget(
                target = adHocFullscreenApp,
                oneAppPerDisplay = true,
                activeFullscreenPackage = adHocFullscreenApp.packageName,
                isFullscreenPackage = { false },
                resolveVirtualDisplayTarget = liveResolver,
            ),
        )
        assertEquals(
            split,
            resolveAvailableUndoTarget(
                target = split,
                oneAppPerDisplay = true,
                activeFullscreenPackage = fullscreenApp.packageName,
                isFullscreenPackage = { false },
                resolveVirtualDisplayTarget = liveResolver,
            ),
        )
    }

    @Test
    fun resolveUndoLaunchState_treatsActiveFullscreenAppAsInAppInVdMode() {
        val vdApp = LaunchedTarget.SingleApp("com.example.vd")
        val fullApp = LaunchedTarget.SingleApp("com.example.full")
        val split = LaunchedTarget.SplitPreset(
            leftPackage = "com.example.c",
            rightPackage = "com.example.d",
        )

        val stateFromFullscreen = resolveUndoLaunchState(
            settingsWereOpen = false,
            oneAppPerDisplay = true,
            hasVisibleVirtualDisplays = false,
            visibleVirtualDisplayTarget = null,
            activeFullscreenPackage = fullApp.packageName,
            hasActiveTrackedApp = true,
            fallbackCurrentTarget = fullApp,
        )
        assertFalse(stateFromFullscreen.isHomeActive)
        assertEquals(fullApp, stateFromFullscreen.currentTarget)
        assertEquals(
            vdApp,
            selectPreviousLaunchTarget(
                history = listOf(vdApp, fullApp),
                currentTarget = stateFromFullscreen.currentTarget,
                isHomeActive = stateFromFullscreen.isHomeActive,
            ),
        )
        assertEquals(
            split,
            selectPreviousLaunchTarget(
                history = listOf(split, fullApp),
                currentTarget = stateFromFullscreen.currentTarget,
                isHomeActive = stateFromFullscreen.isHomeActive,
            ),
        )

        val stateOnHome = resolveUndoLaunchState(
            settingsWereOpen = false,
            oneAppPerDisplay = true,
            hasVisibleVirtualDisplays = false,
            visibleVirtualDisplayTarget = null,
            activeFullscreenPackage = null,
            hasActiveTrackedApp = false,
            fallbackCurrentTarget = fullApp,
        )
        assertTrue(stateOnHome.isHomeActive)
        assertNull(stateOnHome.currentTarget)
        assertEquals(
            fullApp,
            selectPreviousLaunchTarget(
                history = listOf(vdApp, fullApp),
                currentTarget = stateOnHome.currentTarget,
                isHomeActive = stateOnHome.isHomeActive,
            ),
        )

        val stateFromSettingsOverFullscreen = resolveUndoLaunchState(
            settingsWereOpen = true,
            oneAppPerDisplay = true,
            hasVisibleVirtualDisplays = false,
            visibleVirtualDisplayTarget = null,
            activeFullscreenPackage = fullApp.packageName,
            hasActiveTrackedApp = true,
            fallbackCurrentTarget = fullApp,
        )
        assertTrue(stateFromSettingsOverFullscreen.isHomeActive)
    }

    @Test
    fun shouldBringHostToFrontForVirtualDisplay_detectsCoveredHost() {
        assertFalse(
            shouldBringHostToFrontForVirtualDisplay(
                isHostResumed = true,
                hiddenForExternalApp = false,
                isTrackedFullscreen = false,
            ),
        )
        assertTrue(
            shouldBringHostToFrontForVirtualDisplay(
                isHostResumed = false,
                hiddenForExternalApp = false,
                isTrackedFullscreen = false,
            ),
        )
        assertTrue(
            shouldBringHostToFrontForVirtualDisplay(
                isHostResumed = true,
                hiddenForExternalApp = true,
                isTrackedFullscreen = false,
            ),
        )
        assertTrue(
            shouldBringHostToFrontForVirtualDisplay(
                isHostResumed = false,
                hiddenForExternalApp = true,
                isTrackedFullscreen = true,
            ),
        )
        assertFalse(
            shouldBringHostToFrontForVirtualDisplay(
                isHostResumed = false,
                hiddenForExternalApp = true,
                isTrackedFullscreen = true,
                isAvmBlankShowing = true,
            ),
        )
    }

    @Test
    fun reduceLaunchHistoryUpdate_recordsExplicitSingleAppFromSplitForPreviousApp() {
        val navi = LaunchedTarget.SingleApp("ru.yandex.yandexnavi")
        val music = LaunchedTarget.SingleApp("ru.yandex.music")
        val split = LaunchedTarget.SplitPreset(
            leftPackage = navi.packageName,
            rightPackage = music.packageName,
        )
        val third = LaunchedTarget.SingleApp("com.example.third")

        val afterSplit = reduceLaunchHistoryUpdate(
            history = emptyList(),
            target = split,
            isExplicit = true,
            nowUptimeMs = 1_000L,
            lastSplitLaunchMs = 0L,
        )!!
        assertEquals(listOf(split), afterSplit.updatedHistory)

        // Implicit LastAppTracker callbacks right after launching split must be ignored.
        assertNull(
            reduceLaunchHistoryUpdate(
                history = afterSplit.updatedHistory,
                target = navi,
                isExplicit = false,
                nowUptimeMs = 1_100L,
                lastSplitLaunchMs = 1_000L,
            ),
        )
        assertNull(
            reduceLaunchHistoryUpdate(
                history = afterSplit.updatedHistory,
                target = music,
                isExplicit = false,
                nowUptimeMs = 1_100L,
                lastSplitLaunchMs = 1_000L,
            ),
        )

        // Explicit launch of Navi after split MUST be recorded.
        val afterExplicitNavi = reduceLaunchHistoryUpdate(
            history = afterSplit.updatedHistory,
            target = navi,
            isExplicit = true,
            nowUptimeMs = 1_200L,
            lastSplitLaunchMs = 1_000L,
        )!!
        assertEquals(listOf(split, navi), afterExplicitNavi.updatedHistory)

        val afterThird = reduceLaunchHistoryUpdate(
            history = afterExplicitNavi.updatedHistory,
            target = third,
            isExplicit = true,
            nowUptimeMs = 5_000L,
            lastSplitLaunchMs = 1_000L,
        )!!
        assertEquals(listOf(split, navi, third), afterThird.updatedHistory)
        assertEquals(
            navi,
            selectPreviousLaunchTarget(
                history = afterThird.updatedHistory,
                currentTarget = third,
                isHomeActive = false,
            ),
        )
    }

    @Test
    fun dclwmProtocolAndWindowTask_supportVirtualDisplayIds() {
        assertEquals(16, Protocol.VERSION)
        assertEquals(8, Protocol.VD_TX_RELEASE_SLOT)
        assertEquals(9, Protocol.VD_TX_FOCUS_DISPLAY)

        val defaultTask = WindowTask(
            1, 2, "com.example.a", "Main", "fullscreen",
            0, 0, 1920, 1080, 0, 0, 1920, 1080, true,
        )
        assertEquals(0, defaultTask.displayId)

        val vdTask = WindowTask(
            3, 4, "com.example.b", "Main", "fullscreen",
            0, 0, 1400, 900, 0, 0, 1400, 900, true, 7,
        )
        assertEquals(7, vdTask.displayId)
        assertTrue(vdTask.format().contains("display=7"))
    }

    @Test
    fun shouldLauncherWindowBeNotFocusable_respectsInAppToggleImeAndOverlays() {
        assertTrue(
            shouldLauncherWindowBeNotFocusable(
                LauncherWindowFocusInput(
                    inAppViewOnDefaultDisplay = true,
                    unfocusInVdModeEnabled = false,
                    hasVisibleVirtualDisplays = false,
                    isInteractiveSplitPickerVisible = true,
                    isImeVisible = true,
                    isAnyLauncherOverlayOpen = true,
                    isAvmBlankShowing = true,
                ),
            ),
        )

        assertFalse(
            shouldLauncherWindowBeNotFocusable(
                LauncherWindowFocusInput(
                    inAppViewOnDefaultDisplay = false,
                    unfocusInVdModeEnabled = false,
                    hasVisibleVirtualDisplays = true,
                    isInteractiveSplitPickerVisible = false,
                    isImeVisible = false,
                    isAnyLauncherOverlayOpen = false,
                    isAvmBlankShowing = false,
                ),
            ),
        )

        assertFalse(
            shouldLauncherWindowBeNotFocusable(
                LauncherWindowFocusInput(
                    inAppViewOnDefaultDisplay = false,
                    unfocusInVdModeEnabled = true,
                    hasVisibleVirtualDisplays = false,
                    isInteractiveSplitPickerVisible = false,
                    isImeVisible = false,
                    isAnyLauncherOverlayOpen = false,
                    isAvmBlankShowing = false,
                ),
            ),
        )

        assertTrue(
            shouldLauncherWindowBeNotFocusable(
                LauncherWindowFocusInput(
                    inAppViewOnDefaultDisplay = false,
                    unfocusInVdModeEnabled = true,
                    hasVisibleVirtualDisplays = true,
                    isInteractiveSplitPickerVisible = false,
                    isImeVisible = false,
                    isAnyLauncherOverlayOpen = false,
                    isAvmBlankShowing = false,
                ),
            ),
        )

        assertFalse(
            shouldLauncherWindowBeNotFocusable(
                LauncherWindowFocusInput(
                    inAppViewOnDefaultDisplay = false,
                    unfocusInVdModeEnabled = true,
                    hasVisibleVirtualDisplays = true,
                    isInteractiveSplitPickerVisible = false,
                    isImeVisible = true,
                    isAnyLauncherOverlayOpen = false,
                    isAvmBlankShowing = false,
                ),
            ),
        )

        assertFalse(
            shouldLauncherWindowBeNotFocusable(
                LauncherWindowFocusInput(
                    inAppViewOnDefaultDisplay = false,
                    unfocusInVdModeEnabled = true,
                    hasVisibleVirtualDisplays = true,
                    isInteractiveSplitPickerVisible = false,
                    isImeVisible = false,
                    isAnyLauncherOverlayOpen = true,
                    isAvmBlankShowing = false,
                ),
            ),
        )

        assertFalse(
            shouldLauncherWindowBeNotFocusable(
                LauncherWindowFocusInput(
                    inAppViewOnDefaultDisplay = false,
                    unfocusInVdModeEnabled = true,
                    hasVisibleVirtualDisplays = true,
                    isInteractiveSplitPickerVisible = true,
                    isImeVisible = false,
                    isAnyLauncherOverlayOpen = false,
                    isAvmBlankShowing = false,
                ),
            ),
        )

        assertFalse(
            shouldLauncherWindowBeNotFocusable(
                LauncherWindowFocusInput(
                    inAppViewOnDefaultDisplay = false,
                    unfocusInVdModeEnabled = true,
                    hasVisibleVirtualDisplays = true,
                    isInteractiveSplitPickerVisible = false,
                    isImeVisible = false,
                    isAnyLauncherOverlayOpen = false,
                    isAvmBlankShowing = true,
                ),
            ),
        )
    }

    @Test
    fun shouldPreserveVdFocusOnHostFocusGain_onlyWhenToggleVdAndImeOrOverlayActive() {
        assertFalse(
            shouldPreserveVdFocusOnHostFocusGain(
                unfocusInVdModeEnabled = false,
                hasVisibleVirtualDisplays = true,
                isImeVisible = true,
                isAnyLauncherOverlayOpen = true,
            ),
        )
        assertFalse(
            shouldPreserveVdFocusOnHostFocusGain(
                unfocusInVdModeEnabled = true,
                hasVisibleVirtualDisplays = false,
                isImeVisible = true,
                isAnyLauncherOverlayOpen = false,
            ),
        )
        assertFalse(
            shouldPreserveVdFocusOnHostFocusGain(
                unfocusInVdModeEnabled = true,
                hasVisibleVirtualDisplays = true,
                isImeVisible = false,
                isAnyLauncherOverlayOpen = false,
            ),
        )
        assertTrue(
            shouldPreserveVdFocusOnHostFocusGain(
                unfocusInVdModeEnabled = true,
                hasVisibleVirtualDisplays = true,
                isImeVisible = true,
                isAnyLauncherOverlayOpen = false,
            ),
        )
        assertTrue(
            shouldPreserveVdFocusOnHostFocusGain(
                unfocusInVdModeEnabled = true,
                hasVisibleVirtualDisplays = true,
                isImeVisible = false,
                isAnyLauncherOverlayOpen = true,
            ),
        )
    }

    @Test
    fun shouldReFocusVdOnHostWindowSync_retriesRepeatedHomeResume() {
        assertTrue(
            shouldReFocusVdOnHostWindowSync(
                unfocusImeEnabled = true,
                vdVisible = true,
                desiredNotFocusable = true,
                wasNotFocusable = true,
                reason = "home_on_resume",
            ),
        )
        assertFalse(
            shouldReFocusVdOnHostWindowSync(
                unfocusImeEnabled = true,
                vdVisible = true,
                desiredNotFocusable = true,
                wasNotFocusable = true,
                reason = "ime_hidden",
            ),
        )
        assertTrue(
            shouldReFocusVdOnHostWindowSync(
                unfocusImeEnabled = true,
                vdVisible = true,
                desiredNotFocusable = true,
                wasNotFocusable = false,
                reason = "ime_hidden",
            ),
        )
        assertFalse(
            shouldReFocusVdOnHostWindowSync(
                unfocusImeEnabled = true,
                vdVisible = true,
                desiredNotFocusable = false,
                wasNotFocusable = true,
                reason = "home_on_resume",
            ),
        )
        assertFalse(
            shouldReFocusVdOnHostWindowSync(
                unfocusImeEnabled = false,
                vdVisible = true,
                desiredNotFocusable = true,
                wasNotFocusable = true,
                reason = "home_on_resume",
            ),
        )
    }

    @Test
    fun shouldRequestDisplayFocusOnTouch_retriesInvalidatedCache() {
        assertFalse(
            shouldRequestDisplayFocusOnTouch(
                slotChanged = false,
                lastFocusedDisplayId = 7,
                displayId = 7,
            ),
        )
        assertTrue(
            shouldRequestDisplayFocusOnTouch(
                slotChanged = false,
                lastFocusedDisplayId = -1,
                displayId = 7,
            ),
        )
        assertTrue(
            shouldRequestDisplayFocusOnTouch(
                slotChanged = false,
                lastFocusedDisplayId = 8,
                displayId = 7,
            ),
        )
        assertTrue(
            shouldRequestDisplayFocusOnTouch(
                slotChanged = true,
                lastFocusedDisplayId = 7,
                displayId = 7,
            ),
        )
    }

    @Test
    fun resolveEffectiveVirtualDisplayMode_respectsFallbackState() {
        assertFalse(resolveEffectiveVirtualDisplayMode(settingEnabled = false, freeformFallbackActive = false))
        assertFalse(resolveEffectiveVirtualDisplayMode(settingEnabled = false, freeformFallbackActive = true))
        assertTrue(resolveEffectiveVirtualDisplayMode(settingEnabled = true, freeformFallbackActive = false))
        assertFalse(resolveEffectiveVirtualDisplayMode(settingEnabled = true, freeformFallbackActive = true))
    }

    @Test
    fun shouldShowLimitedModeWarning_deduplicatesPassiveAndLaunchToasts() {
        assertTrue(
            shouldShowLimitedModeWarning(
                fromLaunch = false,
                launchWarningShown = false,
                passiveWarningShownAtMs = 0L,
                nowMs = 1_000L,
            ),
        )
        assertFalse(
            shouldShowLimitedModeWarning(
                fromLaunch = false,
                launchWarningShown = false,
                passiveWarningShownAtMs = 1_000L,
                nowMs = 12_000L,
            ),
        )
        assertFalse(
            shouldShowLimitedModeWarning(
                fromLaunch = true,
                launchWarningShown = false,
                passiveWarningShownAtMs = 1_000L,
                nowMs = 5_000L,
            ),
        )
        assertTrue(
            shouldShowLimitedModeWarning(
                fromLaunch = true,
                launchWarningShown = false,
                passiveWarningShownAtMs = 1_000L,
                nowMs = 9_500L,
            ),
        )
        assertFalse(
            shouldShowLimitedModeWarning(
                fromLaunch = true,
                launchWarningShown = true,
                passiveWarningShownAtMs = 0L,
                nowMs = 20_000L,
            ),
        )
        assertTrue(
            shouldShowLimitedModeWarning(
                fromLaunch = true,
                launchWarningShown = false,
                passiveWarningShownAtMs = 0L,
                nowMs = 2_000L,
            ),
        )
    }

    @Test
    fun splitHandleInactivityTimer_resetsOnTapAndThrottlesMove() {
        assertEquals(5_000L, SPLIT_HANDLE_INACTIVITY_HIDE_DELAY_MS)
        assertTrue(
            shouldResetSplitHandleInactivityTimer(
                actionMasked = android.view.MotionEvent.ACTION_DOWN,
                currentlyVisible = false,
                elapsedSinceLastInteractionMs = 0L,
            ),
        )
        assertTrue(
            shouldResetSplitHandleInactivityTimer(
                actionMasked = android.view.MotionEvent.ACTION_UP,
                currentlyVisible = true,
                elapsedSinceLastInteractionMs = 10L,
            ),
        )
        assertTrue(
            shouldResetSplitHandleInactivityTimer(
                actionMasked = android.view.MotionEvent.ACTION_MOVE,
                currentlyVisible = false,
                elapsedSinceLastInteractionMs = 10L,
            ),
        )
        assertFalse(
            shouldResetSplitHandleInactivityTimer(
                actionMasked = android.view.MotionEvent.ACTION_MOVE,
                currentlyVisible = true,
                elapsedSinceLastInteractionMs = 100L,
            ),
        )
        assertTrue(
            shouldResetSplitHandleInactivityTimer(
                actionMasked = android.view.MotionEvent.ACTION_MOVE,
                currentlyVisible = true,
                elapsedSinceLastInteractionMs = 600L,
            ),
        )
    }

    @Test
    fun resolveFloatingVdPadding_appliesMarginsAndSplitGapsOnlyWhenEnabled() {
        val disabledSplit = resolveFloatingVdPadding(
            floatingUiEnabled = false,
            mode = VirtualDisplayLayoutMode.SPLIT,
            adasPanelVisible = true,
        )
        assertEquals(0f, disabledSplit.startDp.value, 0.001f)
        assertEquals(0f, disabledSplit.topDp.value, 0.001f)
        assertEquals(0f, disabledSplit.endDp.value, 0.001f)
        assertEquals(0f, disabledSplit.bottomDp.value, 0.001f)
        assertEquals(0f, disabledSplit.splitGapDp.value, 0.001f)

        val embeddedWithAdas = resolveFloatingVdPadding(
            floatingUiEnabled = true,
            mode = VirtualDisplayLayoutMode.EMBEDDED,
            adasPanelVisible = true,
        )
        assertEquals(6f, embeddedWithAdas.startDp.value, 0.001f)
        assertEquals(12f, embeddedWithAdas.topDp.value, 0.001f)
        assertEquals(12f, embeddedWithAdas.endDp.value, 0.001f)
        assertEquals(12f, embeddedWithAdas.bottomDp.value, 0.001f)
        assertEquals(0f, embeddedWithAdas.splitGapDp.value, 0.001f)

        val splitWithAdas = resolveFloatingVdPadding(
            floatingUiEnabled = true,
            mode = VirtualDisplayLayoutMode.SPLIT,
            adasPanelVisible = true,
        )
        assertEquals(6f, splitWithAdas.startDp.value, 0.001f)
        assertEquals(12f, splitWithAdas.splitGapDp.value, 0.001f)

        val fullWidth = resolveFloatingVdPadding(
            floatingUiEnabled = true,
            mode = VirtualDisplayLayoutMode.FULL_WIDTH,
            adasPanelVisible = true,
        )
        assertEquals(12f, fullWidth.startDp.value, 0.001f)
        assertEquals(0f, fullWidth.splitGapDp.value, 0.001f)

        val embeddedNoAdas = resolveFloatingVdPadding(
            floatingUiEnabled = true,
            mode = VirtualDisplayLayoutMode.EMBEDDED,
            adasPanelVisible = false,
        )
        assertEquals(12f, embeddedNoAdas.startDp.value, 0.001f)
    }

    @Test
    fun floatingVdDisplayBoundsAndSplitHandlePositions_accountForMarginsAndGap() {
        val host = FloatingBoundsPx(left = 0, top = 50, right = 1920, bottom = 990)
        val display = computeVdDisplayBoundsPx(
            hostBounds = host,
            startPaddingPx = 560,
            innerStartPx = 5,
            innerTopPx = 10,
            innerEndPx = 10,
            innerBottomPx = 10,
        )!!
        assertEquals(FloatingBoundsPx(left = 565, top = 60, right = 1910, bottom = 980), display)

        val singleHandles = computeSingleSplitHandlePositionsPx(
            hostBounds = display,
            insetPx = 8,
            handleWidthPx = 32,
            handleHeightPx = 180,
        )
        assertEquals(573, singleHandles.leftX)
        assertEquals(1870, singleHandles.rightX)
        assertEquals(430, singleHandles.y)
        assertEquals(1345f, singleHandles.availableWidthPx, 0.01f)

        // 1345 total width, 15px split gap -> 1330px panes total width, 50% ratio = 665px left pane
        // leftPaneRightX = 565 + 665 = 1230, rightPaneLeftX = 1245
        val splitHandles = computeSplitHandlePositionsPx(
            hostBounds = display,
            splitLeftRatio = 0.5f,
            splitGapPx = 15,
            edgeGapPx = 2,
            handleWidthPx = 32,
            handleHeightPx = 180,
        )
        assertEquals(1230 - 2 - 32, splitHandles.leftX)
        assertEquals(1245 + 2, splitHandles.rightX)
        assertEquals(1330f, splitHandles.availableWidthPx, 0.01f)
    }

    @Test
    fun floatingGrabBarPositions_centerInGapsAndClampTouchWindowWithinScreen() {
        val display = FloatingBoundsPx(left = 565, top = 60, right = 1910, bottom = 980)

        // Single mode: left gap center at 565 - 5 = 560, right margin center at 1910 + 5 = 1915.
        // Touch window width = 32px -> right window clamped to 1920 - 32 = 1888,
        // while visual grab bar center inside that window stays at 1915 - 1888 = 27f.
        val singleBars = computeFloatingSingleHandlePositionsPx(
            displayBounds = display,
            screenLeftPx = 0,
            screenRightPx = 1920,
            gapHalfPx = 5,
            handleWidthPx = 32,
            handleHeightPx = 180,
        )
        assertEquals(560 - 16, singleBars.leftWindowX)
        assertEquals(16f, singleBars.leftBarCenterInWindowPx, 0.01f)
        assertEquals(1888, singleBars.rightWindowX)
        assertEquals(27f, singleBars.rightBarCenterInWindowPx, 0.01f)
        assertEquals(430, singleBars.y)
        assertEquals(1345f, singleBars.availableWidthPx, 0.01f)

        // Split mode: 1345px display, 10px split gap -> 1335px panes, 50% ratio = 668px left pane
        // Gap spans [565 + 668 = 1233 .. 1243], center = 1238, windowX = 1238 - 16 = 1222
        val centerBar = computeFloatingCenterHandlePositionPx(
            displayBounds = display,
            splitLeftRatio = 0.5f,
            splitGapPx = 10,
            handleWidthPx = 32,
            handleHeightPx = 180,
        )
        assertEquals(1238 - 16, centerBar.windowX)
        assertEquals(16f, centerBar.barCenterInWindowPx, 0.01f)
        assertEquals(430, centerBar.y)
        assertEquals(1335f, centerBar.availableWidthPx, 0.01f)
    }

    @Test
    fun resolveVirtualDisplayDpiScaleLabel_mapsSupportedDpisToWordLabels() {
        assertEquals(VirtualDisplayDpiScaleLabel.SMALL, resolveVirtualDisplayDpiScaleLabel(120))
        assertEquals(VirtualDisplayDpiScaleLabel.MEDIUM, resolveVirtualDisplayDpiScaleLabel(160))
        assertEquals(VirtualDisplayDpiScaleLabel.LARGE, resolveVirtualDisplayDpiScaleLabel(200))
        assertEquals(VirtualDisplayDpiScaleLabel.EXTRA_LARGE, resolveVirtualDisplayDpiScaleLabel(240))
        assertEquals(VirtualDisplayDpiScaleLabel.MEDIUM, resolveVirtualDisplayDpiScaleLabel(999))
    }

    @Test
    fun windowManagerModePrefs_switchesBetweenOverlayLayersAndVirtualDisplays() {
        assertEquals(WindowManagerMode.VIRTUAL_DISPLAYS, resolveWindowManagerMode(true))
        assertEquals(WindowManagerMode.OVERLAY_LAYERS, resolveWindowManagerMode(false))

        val prefs = mutableMapOf<String, Boolean>()
        applyWindowManagerModePrefs(WindowManagerMode.VIRTUAL_DISPLAYS) { key, value ->
            prefs[key] = value
        }
        assertEquals(true, prefs["exp_virtual_display_mode"])
        assertEquals(true, prefs["exp_virtual_display_surface_view"])
        assertEquals(true, prefs["exp_virtual_display_one_app_per_display"])
        assertEquals(true, prefs["exp_virtual_display_unfocus_ime"])

        prefs["exp_home_move_task_to_back"] = true
        prefs["exp_home_windowing_mode"] = true
        applyWindowManagerModePrefs(WindowManagerMode.OVERLAY_LAYERS) { key, value ->
            prefs[key] = value
        }
        assertEquals(false, prefs["exp_virtual_display_mode"])
        assertEquals(true, prefs["exp_hide_apps_on_home"])
        assertEquals(false, prefs["exp_home_move_task_to_back"])
        assertEquals(false, prefs["exp_home_windowing_mode"])
    }

    @Test
    fun taskMonitorPollInterval_isFastWhileVdVisible() {
        assertEquals(800L, resolveTaskMonitorPollIntervalMs(hasVisibleDisplays = true))
        assertEquals(3_000L, resolveTaskMonitorPollIntervalMs(hasVisibleDisplays = false))
        assertEquals(listOf(250L, 350L, 500L), VD_POST_BACK_RECONCILE_DELAYS_MS)
    }

    @Test
    fun classifySlotTasksOnDisplay_detectsEmptyVisibleVd() {
        val pkg = "com.mengbo.acsettings"
        val slotPackages = setOf(pkg)

        assertEquals(
            VisibleSlotTaskStatus.SKIP,
            classifySlotTasksOnDisplay(displayId = 8, slotPackages = slotPackages, tasks = emptyList()),
        )
        assertEquals(
            VisibleSlotTaskStatus.SKIP,
            classifySlotTasksOnDisplay(
                displayId = 0,
                slotPackages = slotPackages,
                tasks = listOf(vdTask(1, pkg, visible = true, displayId = 0)),
            ),
        )

        val visible = listOf(
            vdTask(1815, pkg, visible = false, displayId = 8),
            vdTask(1821, pkg, visible = true, displayId = 8),
        )
        assertEquals(
            VisibleSlotTaskStatus.HAS_VISIBLE_TASK,
            classifySlotTasksOnDisplay(8, slotPackages, visible),
        )

        val backgroundOnly = listOf(
            vdTask(1815, pkg, visible = false, displayId = 8),
            vdTask(10, "ras.dashing.tbox.launcher", visible = true, displayId = 0, activity = ".LauncherHomeActivity"),
        )
        assertEquals(
            VisibleSlotTaskStatus.BACKGROUND_TASK_ONLY,
            classifySlotTasksOnDisplay(8, slotPackages, backgroundOnly),
        )

        val noTasks = listOf(
            vdTask(10, "ras.dashing.tbox.launcher", visible = true, displayId = 0, activity = ".LauncherHomeActivity"),
            vdTask(
                11,
                "ras.dashing.tbox.launcher",
                visible = true,
                displayId = 8,
                activity = "vad.dashing.tbox.ui.launcher.LauncherVdPauseActivity",
            ),
        )
        assertEquals(
            VisibleSlotTaskStatus.NO_TASKS_ANYWHERE,
            classifySlotTasksOnDisplay(8, slotPackages, noTasks),
        )

        // A foreign activity started by the hosted app on the same VD keeps the display alive.
        val foreignOnDisplay = listOf(
            vdTask(10, "ras.dashing.tbox.launcher", visible = true, displayId = 0, activity = ".LauncherHomeActivity"),
            vdTask(20, "com.android.permissioncontroller", visible = true, displayId = 8),
        )
        assertEquals(
            VisibleSlotTaskStatus.HAS_VISIBLE_TASK,
            classifySlotTasksOnDisplay(8, slotPackages, foreignOnDisplay),
        )

        // The slot package moved to another display: the VD itself is empty.
        val elsewhere = listOf(vdTask(30, pkg, visible = true, displayId = 0))
        assertEquals(
            VisibleSlotTaskStatus.BACKGROUND_TASK_ONLY,
            classifySlotTasksOnDisplay(8, slotPackages, elsewhere),
        )
    }

    @Test
    fun tasksForPackageOnDisplayFiltersAllMatchingTasks() {
        val targetPkg = "ru.yandex.yandexnavi"
        val tasks = listOf(
            vdTask(101, targetPkg, visible = true, displayId = 40),
            vdTask(102, targetPkg, visible = false, displayId = 40),
            vdTask(103, targetPkg, visible = true, displayId = 0),
            vdTask(104, "vad.dashing.tbox", visible = true, displayId = 40),
        )

        assertEquals(
            listOf(101, 102),
            tasksForPackageOnDisplay(tasks, targetPkg, displayId = 40).map { it.id },
        )
        assertEquals(
            emptyList<Int>(),
            tasksForPackageOnDisplay(tasks, targetPkg, displayId = 0).map { it.id },
        )
        assertEquals(
            emptyList<Int>(),
            tasksForPackageOnDisplay(tasks, "", displayId = 40).map { it.id },
        )
    }

    @Test
    fun adoptedVirtualDisplayUsesShorterEmptyUnobservedGrace() {
        val regularGrace = resolveVisibleEmptyUnobservedGraceMs(isAdoptedFromDefaultDisplay = false)
        val adoptedGrace = resolveVisibleEmptyUnobservedGraceMs(isAdoptedFromDefaultDisplay = true)
        assertEquals(VD_VISIBLE_EMPTY_UNOBSERVED_GRACE_MS, regularGrace)
        assertEquals(VD_VISIBLE_EMPTY_ADOPTED_GRACE_MS, adoptedGrace)
        assertTrue(adoptedGrace < regularGrace)
    }

    @Test
    fun experimentalVirtualDisplayResolution_normalizesAndResolvesAppAndWindowOverrides() {
        assertEquals(
            VirtualDisplayResolutionOption.AUTO,
            normalizeExperimentalVirtualDisplayResolution(null),
        )
        assertEquals(
            VirtualDisplayResolutionOption.AUTO,
            normalizeExperimentalVirtualDisplayResolution("unknown"),
        )
        assertEquals(
            VirtualDisplayResolutionOption.RES_1280X720,
            normalizeExperimentalVirtualDisplayResolution("1280x720"),
        )
        assertEquals(
            VirtualDisplayResolutionOption.RES_1600X900,
            normalizeExperimentalVirtualDisplayResolution("1600x900"),
        )
        assertEquals(
            VirtualDisplayResolutionOption.RES_1920X1080,
            normalizeExperimentalVirtualDisplayResolution("1920x1080"),
        )

        assertEquals(
            VirtualDisplayResolutionOption.AUTO,
            resolveExperimentalVirtualDisplayResolution("1920x1080", usePerAppResolution = false),
        )
        assertEquals(
            VirtualDisplayResolutionOption.RES_1920X1080,
            resolveExperimentalVirtualDisplayResolution("1920x1080", usePerAppResolution = true),
        )
        assertEquals(
            VirtualDisplayResolutionOption.AUTO,
            resolveExperimentalVirtualDisplayResolution(null, usePerAppResolution = true),
        )

        // Program window inherits app resolution when not set, and can explicitly override back to AUTO.
        assertEquals(
            VirtualDisplayResolutionOption.RES_1920X1080,
            resolveExperimentalVirtualDisplayProgramWindowResolution(
                perAppValue = "1920x1080",
                perWindowValue = null,
                usePerAppResolution = true,
            ),
        )
        assertEquals(
            VirtualDisplayResolutionOption.RES_1280X720,
            resolveExperimentalVirtualDisplayProgramWindowResolution(
                perAppValue = "1920x1080",
                perWindowValue = "1280x720",
                usePerAppResolution = true,
            ),
        )
        assertEquals(
            VirtualDisplayResolutionOption.AUTO,
            resolveExperimentalVirtualDisplayProgramWindowResolution(
                perAppValue = "1920x1080",
                perWindowValue = "auto",
                usePerAppResolution = true,
            ),
        )
        assertEquals(
            VirtualDisplayResolutionOption.AUTO,
            resolveExperimentalVirtualDisplayProgramWindowResolution(
                perAppValue = "1920x1080",
                perWindowValue = "1280x720",
                usePerAppResolution = false,
            ),
        )

        assertEquals(
            1555 to 932,
            resolveVirtualDisplayBufferSize(1555, 932, VirtualDisplayResolutionOption.AUTO),
        )
        assertEquals(
            1920 to 1080,
            resolveVirtualDisplayBufferSize(1555, 932, VirtualDisplayResolutionOption.RES_1920X1080),
        )
        assertEquals(
            1280 to 720,
            resolveVirtualDisplayBufferSize(1555, 932, VirtualDisplayResolutionOption.RES_1280X720),
        )
        assertEquals(
            200 to 200,
            resolveVirtualDisplayBufferSize(100, 100, VirtualDisplayResolutionOption.AUTO),
        )
    }

    private fun vdTask(
        id: Int,
        pkg: String,
        visible: Boolean,
        displayId: Int,
        activity: String = ".MainActivity",
    ): WindowTask = WindowTask(
        id,
        id,
        pkg,
        activity,
        "fullscreen",
        0,
        0,
        100,
        100,
        0,
        0,
        100,
        100,
        visible,
        displayId,
    )
}
