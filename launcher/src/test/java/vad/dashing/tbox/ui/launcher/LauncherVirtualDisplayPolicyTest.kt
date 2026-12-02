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
    fun resolveVirtualDisplayGroup_splitsIntoNavigationMediaAndOtherPairs() {
        assertEquals(
            Pair(VirtualDisplaySlot.PRIMARY, VirtualDisplaySlot.SECONDARY),
            VirtualDisplayGroup.NAVIGATION.firstSlot to VirtualDisplayGroup.NAVIGATION.secondSlot,
        )
        assertEquals(
            Pair(VirtualDisplaySlot.APP_2, VirtualDisplaySlot.APP_3),
            VirtualDisplayGroup.MEDIA.firstSlot to VirtualDisplayGroup.MEDIA.secondSlot,
        )
        assertEquals(
            Pair(VirtualDisplaySlot.APP_4, VirtualDisplaySlot.APP_5),
            VirtualDisplayGroup.OTHER.firstSlot to VirtualDisplayGroup.OTHER.secondSlot,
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

        assertEquals(VirtualDisplayGroup.MEDIA, resolveVirtualDisplayGroup("ru.yandex.music"))
        assertEquals(VirtualDisplayGroup.MEDIA, resolveVirtualDisplayGroup("com.vk.vkvideo"))
        assertEquals(VirtualDisplayGroup.MEDIA, resolveVirtualDisplayGroup("com.google.android.youtube"))
        assertEquals(
            VirtualDisplayGroup.MEDIA,
            resolveVirtualDisplayGroup("com.custom.audio", appCategory = ApplicationInfo.CATEGORY_AUDIO),
        )
        assertEquals(
            VirtualDisplayGroup.MEDIA,
            resolveVirtualDisplayGroup("com.custom.video", appCategory = ApplicationInfo.CATEGORY_VIDEO),
        )
        assertEquals(
            VirtualDisplayGroup.MEDIA,
            resolveVirtualDisplayGroup("com.custom.player", hasMusicCategoryIntent = true),
        )
        assertEquals(
            VirtualDisplayGroup.MEDIA,
            resolveVirtualDisplayGroup("com.custom.radio", hasMediaBrowserService = true),
        )
        assertEquals(
            VirtualDisplayGroup.MEDIA,
            resolveVirtualDisplayGroup("com.custom.picked", isConfiguredMediaPackage = true),
        )

        assertEquals(VirtualDisplayGroup.OTHER, resolveVirtualDisplayGroup("org.telegram.messenger"))
        assertEquals(VirtualDisplayGroup.OTHER, resolveVirtualDisplayGroup("com.android.settings"))
    }

    @Test
    fun groupSingleLaunch_alternatesScreensAndKeepsThirdAppWithFirst() {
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

        // Media & Other groups allocate independently in their own pairs
        val media1 = selectVirtualDisplaySlotForGroupSingleLaunch(
            slotPackages = slotPackages,
            lastAllocatedSlot = lastAllocated[VirtualDisplayGroup.MEDIA],
            packageName = "ru.yandex.music",
            group = VirtualDisplayGroup.MEDIA,
        )!!
        assertEquals(VirtualDisplaySlot.APP_2, media1.slot)

        val other1 = selectVirtualDisplaySlotForGroupSingleLaunch(
            slotPackages = slotPackages,
            lastAllocatedSlot = lastAllocated[VirtualDisplayGroup.OTHER],
            packageName = "org.telegram.messenger",
            group = VirtualDisplayGroup.OTHER,
        )!!
        assertEquals(VirtualDisplaySlot.APP_4, other1.slot)
    }

    @Test
    fun groupSplit_movesSecondAppFromSharedDisplayToNeighborInSameGroup() {
        val slotPackages = mapOf(
            VirtualDisplaySlot.PRIMARY to listOf("ru.yandex.yandexnavi", "com.google.android.apps.maps"),
            VirtualDisplaySlot.SECONDARY to listOf("ru.dublgis.dgismobile"),
            VirtualDisplaySlot.APP_2 to listOf("com.vk.vkvideo"),
        )
        val lastAllocated = mapOf(
            VirtualDisplayGroup.NAVIGATION to VirtualDisplaySlot.PRIMARY,
            VirtualDisplayGroup.MEDIA to VirtualDisplaySlot.APP_2,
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
            rightGroup = VirtualDisplayGroup.MEDIA,
        )!!
        assertEquals(VirtualDisplaySlot.PRIMARY, crossGroupSplit.leftSlot)
        assertEquals(VirtualDisplaySlot.APP_2, crossGroupSplit.rightSlot)
        assertNull(crossGroupSplit.movedPackage)
    }

    @Test
    fun interactiveSplitRatio_clampsPreviewAndRequiresEnoughSpaceForPicker() {
        assertEquals(0.95f, normalizeInteractiveSplitRatio(1.1f), 0.0001f)
        assertEquals(0.35f, normalizeInteractiveSplitRatio(0.1f), 0.0001f)
        assertEquals(0.6f, normalizeInteractiveSplitRatio(0.6f), 0.0001f)
        assertFalse(shouldCommitInteractiveSplit(0.8f))
        assertTrue(shouldCommitInteractiveSplit(0.75f))
        assertTrue(shouldCommitInteractiveSplit(0.6f))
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
    fun dclwmProtocolAndWindowTask_supportVirtualDisplayIds() {
        assertEquals(13, Protocol.VERSION)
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
}
