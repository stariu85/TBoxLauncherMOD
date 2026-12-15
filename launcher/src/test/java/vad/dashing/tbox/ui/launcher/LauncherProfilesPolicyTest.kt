package vad.dashing.tbox.ui.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LauncherProfilesPolicyTest {

    @Test
    fun shortNameIsLimitedToFourCharacters() {
        assertEquals(4, LAUNCHER_PROFILE_SHORT_NAME_MAX_LENGTH)
        assertEquals("ABCD", limitProfileShortName("ABCDE"))
        assertEquals("AB", limitProfileShortName("AB"))
    }

    @Test
    fun blankShortNameFallsBackToDrvIndex() {
        assertEquals("DRV1", resolveProfileShortName("", 1))
        assertEquals("DRV6", resolveProfileShortName("   ", 6))
    }

    @Test
    fun shortNameIsTrimmedToFourCharacters() {
        assertEquals("AB", resolveProfileShortName("  AB  ", 2))
        assertEquals("ABCD", resolveProfileShortName(" ABCDE ", 2))
        assertEquals("Аня", resolveProfileShortName("Аня", 3))
    }

    @Test
    fun profileSubcategoryIdsAreStable() {
        assertEquals("profile_1", newSettingsProfileSubcategoryId(1))
        assertEquals("profile_6", newSettingsProfileSubcategoryId(6))
    }

    @Test
    fun profileIconPickerHasAllUniqueIconsAndShowsNewIconsFirst() {
        val iconIds = LauncherProfilesStore.profileIconResIds
        assertEquals(77, iconIds.size)
        assertEquals(77, iconIds.distinct().size)

        val pickerOrder = LauncherProfilesStore.profileIconPickerOrder
        assertEquals(77, pickerOrder.size)
        assertEquals(77, pickerOrder.distinct().size)
        assertEquals((40 until 77).toList() + (0 until 40).toList(), pickerOrder)
    }

    @Test
    fun memorySlotSupportsNoMemorySelection() {
        assertEquals(0, LAUNCHER_PROFILE_MEMORY_NONE)
        assertEquals(0, normalizeProfileMemorySlot(0))
        assertEquals(0, normalizeProfileMemorySlot(-5))
        assertEquals(1, normalizeProfileMemorySlot(1))
        assertEquals(6, normalizeProfileMemorySlot(6))
        assertEquals(6, normalizeProfileMemorySlot(42))
    }

    @Test
    fun bootHelpersSelectWelcomeProfiles() {
        val profiles = listOf(
            LauncherProfile(
                index = 1,
                fullName = "",
                shortName = "",
                iconIndex = 0,
                memorySlot = 1,
                showInBootPicker = true,
            ),
            LauncherProfile(
                index = 2,
                fullName = "",
                shortName = "",
                iconIndex = 1,
                memorySlot = 2,
                showInBootPicker = false,
            ),
            LauncherProfile(
                index = 3,
                fullName = "",
                shortName = "",
                iconIndex = 2,
                memorySlot = 0,
                showInBootPicker = true,
            ),
        )

        assertEquals(listOf(1, 3), bootWelcomeProfiles(profiles).map { it.index })
        assertEquals(emptyList<Int>(), bootWelcomeProfiles(emptyList()).map { it.index })
    }

    @Test
    fun profileContentGroupsCoverExpectedSettings() {
        assertEquals(
            listOf("wallpapers", "bottom_bar", "top_bar", "shade", "adas_panel", "home"),
            LauncherProfileContentGroup.entries.map { it.key },
        )

        assertTrue(profileGroupManagesKey(LauncherProfileContentGroup.WALLPAPERS, "wallpaper_dark_uri"))
        assertTrue(profileGroupManagesKey(LauncherProfileContentGroup.WALLPAPERS, "wallpaper_scale_mode"))

        assertTrue(profileGroupManagesKey(LauncherProfileContentGroup.BOTTOM_BAR, "bottom_slots_unified"))
        assertTrue(profileGroupManagesKey(LauncherProfileContentGroup.BOTTOM_BAR, "bottom_slots_preset_general"))
        assertTrue(profileGroupManagesKey(LauncherProfileContentGroup.BOTTOM_BAR, "bottom_bar_height_dp"))
        assertTrue(profileGroupManagesKey(LauncherProfileContentGroup.BOTTOM_BAR, "dock_columns"))
        assertTrue(profileGroupManagesKey(LauncherProfileContentGroup.BOTTOM_BAR, "climate_controls_scale"))

        assertTrue(profileGroupManagesKey(LauncherProfileContentGroup.TOP_BAR, "top_bar_items"))
        assertTrue(profileGroupManagesKey(LauncherProfileContentGroup.TOP_BAR, "top_bar_height_dp"))
        assertTrue(profileGroupManagesKey(LauncherProfileContentGroup.TOP_BAR, "top_bar_indicators_border_enabled"))
        assertFalse(profileGroupHandlesExtraPrefs(LauncherProfileContentGroup.TOP_BAR, "launcher_top_shade_prefs"))

        assertTrue(profileGroupHandlesExtraPrefs(LauncherProfileContentGroup.SHADE, "launcher_top_shade_prefs"))

        assertTrue(profileGroupManagesKey(LauncherProfileContentGroup.ADAS_PANEL, "adas_panel_visible"))
        assertTrue(profileGroupManagesKey(LauncherProfileContentGroup.ADAS_PANEL, "adas_top_panels"))
        assertTrue(profileGroupManagesKey(LauncherProfileContentGroup.ADAS_PANEL, "quick_settings_top_panels"))
        assertTrue(profileGroupManagesKey(LauncherProfileContentGroup.ADAS_PANEL, "sidebar_width_dp"))
        assertTrue(profileGroupManagesKey(LauncherProfileContentGroup.ADAS_PANEL, "panel_swipe_left_map"))
        assertTrue(profileGroupManagesKey(LauncherProfileContentGroup.ADAS_PANEL, "nav_bg_minimap_x_ratio"))
        assertTrue(profileGroupManagesKey(LauncherProfileContentGroup.ADAS_PANEL, "media_card_alpha"))
        assertTrue(profileGroupManagesKey(LauncherProfileContentGroup.ADAS_PANEL, "floating_ui_panel_transparency_dark"))
        assertFalse(profileGroupManagesKey(LauncherProfileContentGroup.ADAS_PANEL, "nav_buttons_visible"))

        assertTrue(profileGroupManagesKey(LauncherProfileContentGroup.HOME, "home_items_json"))
        assertTrue(profileGroupManagesKey(LauncherProfileContentGroup.HOME, "home_grid_columns"))
        assertTrue(profileGroupManagesKey(LauncherProfileContentGroup.HOME, "hidden_packages"))
        assertTrue(profileGroupManagesKey(LauncherProfileContentGroup.HOME, "autostart_item_key"))
    }
}
