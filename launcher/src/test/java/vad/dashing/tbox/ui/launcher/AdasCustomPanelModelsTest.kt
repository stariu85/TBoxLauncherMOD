package vad.dashing.tbox.ui.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdasCustomPanelModelsTest {

    @Test
    fun atomicButtonCatalogHasUniqueIdsAndCoversStaticCategories() {
        val ids = AdasAtomicButtonId.entries.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
        AdasButtonCategory.entries
            .filterNot { it == AdasButtonCategory.CONTACTS }
            .forEach { category ->
                assertTrue(
                    "Category $category should contain at least one button",
                    AdasAtomicButtonId.entries.any { it.category == category },
                )
            }
        assertTrue(AdasAtomicButtonId.find("acc") == AdasAtomicButtonId.ACC)
        assertTrue(AdasAtomicButtonId.find("cam_360")?.requiresCamd == true)
        assertTrue(isCustomAdasButtonId("acc"))
        assertTrue(isCustomAdasButtonId("dest_preset:dst_1"))
        assertTrue(isCustomAdasButtonId("phone_dial:ph_1"))
        assertFalse(isCustomAdasButtonId("dest_preset:"))
        assertFalse(isCustomAdasButtonId("phone_dial:"))
        assertFalse(isCustomAdasButtonId("unknown_btn"))
    }

    @Test
    fun normalizePanelPreservesContactPresetButtons() {
        val spec = CustomAdasPanelSpec(
            id = "custom_contacts",
            name = "Contacts",
            pages = listOf(
                CustomAdasPanelPageSpec(
                    id = "p_0",
                    buttons = listOf("dest_preset:dst_home", "phone_dial:ph_1", "acc", "unknown_btn"),
                ),
            ),
        )
        val normalized = normalizeCustomAdasPanelSpec(spec)
        assertEquals(
            listOf("dest_preset:dst_home", "phone_dial:ph_1", "acc"),
            normalized.pages.single().buttons,
        )
    }

    @Test
    fun normalizePanelsListCapsAtFiveAndDeduplicatesIds() {
        val raw = listOf(
            CustomAdasPanelSpec(id = "custom_1", name = "First"),
            CustomAdasPanelSpec(id = "custom_1", name = "Duplicate"),
            CustomAdasPanelSpec(id = "custom_2", name = "Second"),
            CustomAdasPanelSpec(id = "custom_3", name = "Third"),
            CustomAdasPanelSpec(id = "custom_4", name = "Fourth"),
            CustomAdasPanelSpec(id = "custom_5", name = "Fifth"),
            CustomAdasPanelSpec(id = "custom_6", name = "SixthExceedsLimit"),
        )
        val normalized = normalizeCustomAdasPanelsList(raw)
        assertEquals(MAX_CUSTOM_ADAS_PANELS, normalized.size)
        assertEquals(5, normalized.size)
        assertEquals(
            listOf("custom_1", "custom_2", "custom_3", "custom_4", "custom_5"),
            normalized.map { it.id },
        )
    }

    @Test
    fun normalizePanelClampsPagesButtonsAndSmartRuleIndices() {
        val tooManyPages = (0 until 8).map { idx ->
            CustomAdasPanelPageSpec(
                id = "p_$idx",
                buttons = listOf("acc", "unknown_btn", "ngp", "dist", "bsd", "dow"),
            )
        }
        val dirty = CustomAdasPanelSpec(
            id = "my_panel",
            name = "   ",
            defaultPageIndex = 99,
            pages = tooManyPages,
            smartRules = CustomAdasSmartRules(
                enabled = true,
                parkStartPageIndex = -3,
                drivePageIndex = 42,
                parkReturnPageIndex = 10,
            ),
        )
        val normalized = normalizeCustomAdasPanelSpec(dirty)
        assertTrue(isCustomAdasPanelId(normalized.id))
        assertEquals("Панель", normalized.name)
        assertEquals(MAX_CUSTOM_ADAS_PANEL_PAGES, normalized.pages.size)
        assertEquals(4, normalized.defaultPageIndex)
        normalized.pages.forEach { page ->
            assertEquals(MAX_CUSTOM_ADAS_PANEL_BUTTONS, page.buttons.size)
            assertFalse("unknown_btn" in page.buttons)
        }
        assertEquals(0, normalized.smartRules.parkStartPageIndex)
        assertEquals(4, normalized.smartRules.drivePageIndex)
        assertEquals(4, normalized.smartRules.parkReturnPageIndex)
    }

    @Test
    fun templatesBuildValidNormalizedSpecs() {
        CustomAdasPanelTemplate.entries.forEach { template ->
            val spec = buildCustomAdasPanelFromTemplate(template, "Test ${template.name}", 1_000L)
            assertTrue(isCustomAdasPanelId(spec.id))
            assertTrue(spec.pages.isNotEmpty())
            assertTrue(spec.pages.size <= MAX_CUSTOM_ADAS_PANEL_PAGES)
            spec.pages.forEach { page ->
                assertTrue(page.buttons.size in MIN_CUSTOM_ADAS_PANEL_BUTTONS..MAX_CUSTOM_ADAS_PANEL_BUTTONS)
                page.buttons.forEach { btn ->
                    assertTrue(AdasAtomicButtonId.find(btn) != null)
                }
            }
        }
        val smartSpec = buildCustomAdasPanelFromTemplate(CustomAdasPanelTemplate.SMART_TRIP_PDP, "Smart", 1_000L)
        assertTrue(smartSpec.smartRules.enabled)
        assertEquals(3, smartSpec.pages.size)
        assertEquals(0, smartSpec.smartRules.parkStartPageIndex)
        assertEquals(1, smartSpec.smartRules.drivePageIndex)
        assertEquals(2, smartSpec.smartRules.parkReturnPageIndex)
    }

    @Test
    fun smartStateMachineHandlesFullPdpCycleAndIgnoresReverse() {
        val rules = CustomAdasSmartRules(
            enabled = true,
            parkStartPageIndex = 0,
            drivePageIndex = 1,
            parkReturnPageIndex = 2,
            preserveManualSwipe = true,
        )

        // 1. Initial state in Park -> page 0 (startup)
        val t1 = resolveSmartAdasPanelPage(
            rules = rules,
            pageCount = 3,
            activeGear = 'P',
            wasInDrive = false,
            previousPhase = null,
            currentPage = 0,
            manuallySwipedInPhase = false,
        )
        assertEquals(0, t1.targetPage)
        assertFalse(t1.nextWasInDrive)
        assertEquals(SmartAdasGearPhase.PARK_IDLE, t1.nextPhase)

        // 2. Shift to Reverse before driving -> stays on page 0, wasInDrive still false
        val t2 = resolveSmartAdasPanelPage(
            rules = rules,
            pageCount = 3,
            activeGear = 'R',
            wasInDrive = t1.nextWasInDrive,
            previousPhase = t1.nextPhase,
            currentPage = t1.targetPage,
            manuallySwipedInPhase = false,
        )
        assertEquals(0, t2.targetPage)
        assertFalse(t2.nextWasInDrive)
        assertEquals(SmartAdasGearPhase.REVERSE, t2.nextPhase)

        // 3. Shift to Drive -> switches to page 1, wasInDrive = true
        val t3 = resolveSmartAdasPanelPage(
            rules = rules,
            pageCount = 3,
            activeGear = 'D',
            wasInDrive = t2.nextWasInDrive,
            previousPhase = t2.nextPhase,
            currentPage = t2.targetPage,
            manuallySwipedInPhase = false,
        )
        assertEquals(1, t3.targetPage)
        assertTrue(t3.nextWasInDrive)
        assertEquals(SmartAdasGearPhase.DRIVE, t3.nextPhase)

        // 4. User manually swipes to page 2 while still in Drive -> preserved
        val t4Manual = resolveSmartAdasPanelPage(
            rules = rules,
            pageCount = 3,
            activeGear = 'M',
            wasInDrive = t3.nextWasInDrive,
            previousPhase = t3.nextPhase,
            currentPage = 2,
            manuallySwipedInPhase = true,
        )
        assertEquals(2, t4Manual.targetPage)
        assertTrue(t4Manual.nextWasInDrive)

        // 5. Shift to Reverse during parking maneuver -> stays on current page, keeps wasInDrive = true
        val t5Reverse = resolveSmartAdasPanelPage(
            rules = rules,
            pageCount = 3,
            activeGear = 'R',
            wasInDrive = t4Manual.nextWasInDrive,
            previousPhase = t4Manual.nextPhase,
            currentPage = 1,
            manuallySwipedInPhase = false,
        )
        assertEquals(1, t5Reverse.targetPage)
        assertTrue(t5Reverse.nextWasInDrive)

        // 6. Shift to Park after Drive -> switches to parkReturnPageIndex (2) and resets wasInDrive
        val t6ParkReturn = resolveSmartAdasPanelPage(
            rules = rules,
            pageCount = 3,
            activeGear = 'P',
            wasInDrive = t5Reverse.nextWasInDrive,
            previousPhase = t5Reverse.nextPhase,
            currentPage = t5Reverse.targetPage,
            manuallySwipedInPhase = false,
        )
        assertEquals(2, t6ParkReturn.targetPage)
        assertFalse(t6ParkReturn.nextWasInDrive)
        assertEquals(SmartAdasGearPhase.PARK_IDLE, t6ParkReturn.nextPhase)
    }
}
