package vad.dashing.tbox.ui.launcher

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
    fun perAppSlotAllocation_reusesPackageAndAllocatesDistinctDisplays() {
        val empty = VirtualDisplaySlot.values().associateWith { null as String? }
        assertEquals(VirtualDisplaySlot.PRIMARY, selectVirtualDisplaySlotForPackage(empty, "com.example.a"))

        val assigned = empty + mapOf(
            VirtualDisplaySlot.PRIMARY to "com.example.a",
            VirtualDisplaySlot.SECONDARY to "com.example.b",
        )
        assertEquals(VirtualDisplaySlot.PRIMARY, selectVirtualDisplaySlotForPackage(assigned, "com.example.a"))
        assertEquals(VirtualDisplaySlot.APP_2, selectVirtualDisplaySlotForPackage(assigned, "com.example.c"))
        assertEquals(
            VirtualDisplaySlot.APP_2,
            selectVirtualDisplaySlotForPackage(
                assignments = assigned,
                packageName = "com.example.c",
                excludedSlots = setOf(VirtualDisplaySlot.PRIMARY),
            ),
        )

        val full = VirtualDisplaySlot.values().associateWith { "com.example.${it.ordinal}" }
        assertNull(selectVirtualDisplaySlotForPackage(full, "com.example.new"))
    }

    @Test
    fun oneAppPerDisplay_limitIsSixAndEvictionPrefersOldestRegularApp() {
        assertEquals(6, VirtualDisplaySlot.values().size)
        val assignments = mapOf(
            VirtualDisplaySlot.PRIMARY to "ru.yandex.yandexnavi",
            VirtualDisplaySlot.SECONDARY to "com.example.first_regular",
            VirtualDisplaySlot.APP_2 to "com.vk.vkvideo",
            VirtualDisplaySlot.APP_3 to "com.example.second_regular",
            VirtualDisplaySlot.APP_4 to "com.example.third_regular",
            VirtualDisplaySlot.APP_5 to "com.example.new",
        )
        val launchOrders = VirtualDisplaySlot.values().associateWith { it.ordinal + 1L }
        val protectedPackages = setOf("ru.yandex.yandexnavi", "com.vk.vkvideo")

        assertEquals(
            VirtualDisplaySlot.SECONDARY,
            selectVirtualDisplaySlotForEviction(
                assignments = assignments,
                launchOrders = launchOrders,
                launchedSlot = VirtualDisplaySlot.APP_5,
                protectedPackages = protectedPackages,
            ),
        )

        assertEquals(
            VirtualDisplaySlot.APP_3,
            selectVirtualDisplaySlotForEviction(
                assignments = assignments + (VirtualDisplaySlot.SECONDARY to "com.example.next"),
                launchOrders = launchOrders + (VirtualDisplaySlot.SECONDARY to 7L),
                launchedSlot = VirtualDisplaySlot.SECONDARY,
                protectedPackages = protectedPackages,
            ),
        )
        assertNull(
            selectVirtualDisplaySlotForEviction(
                assignments = assignments + (VirtualDisplaySlot.APP_5 to null),
                launchOrders = launchOrders,
                launchedSlot = VirtualDisplaySlot.APP_4,
                protectedPackages = protectedPackages,
            ),
        )
    }

    @Test
    fun oneAppPerDisplay_evictsOldestProtectedAppWhenNoRegularCandidatesRemain() {
        val assignments = VirtualDisplaySlot.values().associateWith { "com.example.protected_${it.ordinal}" }
        val launchOrders = VirtualDisplaySlot.values().associateWith { 10L - it.ordinal }

        assertEquals(
            VirtualDisplaySlot.APP_4,
            selectVirtualDisplaySlotForEviction(
                assignments = assignments,
                launchOrders = launchOrders,
                launchedSlot = VirtualDisplaySlot.APP_5,
                protectedPackages = assignments.values.toSet(),
            ),
        )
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
        assertEquals(9, Protocol.VERSION)
        assertEquals(8, Protocol.VD_TX_RELEASE_SLOT)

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
