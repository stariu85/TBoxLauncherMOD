package vad.dashing.tbox.ui.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LauncherProfilesPolicyTest {

    @Test
    fun primaryProfileIsFirstAndDefaultMemorySlotIsNone() {
        assertEquals(1, LAUNCHER_PRIMARY_PROFILE_INDEX)
        assertEquals(0, LAUNCHER_PROFILE_MEMORY_NONE)
    }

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
    fun profileContentGroupsCoverAllEightGroupsWithZeroOverlap() {
        assertEquals(
            listOf(
                "wallpapers",
                "theme",
                "bottom_bar",
                "top_bar",
                "shade",
                "adas_panel",
                "home",
                "settings",
            ),
            LauncherProfileContentGroup.entries.map { it.key },
        )

        val sampleKeys = listOf(
            "wallpaper_dark_uri",
            "wallpaper_light_uri",
            "wallpaper_scale_mode",
            "exp_floating_ui",
            "floating_ui_card_border",
            "exp_floating_corners_overlay",
            "exp_floating_corners_gles",
            "floating_ui_panel_transparency_light",
            "floating_ui_panel_transparency_dark",
            "content_saturation_light",
            "content_saturation_dark",
            "wallpaper_ambilight_mode",
            "wallpaper_ambilight_animate_live",
            "wallpaper_ambilight_animate_live_fps",
            "bottom_slots_unified",
            "bottom_slots_preset_general",
            "bottom_bar_height_dp",
            "dock_columns",
            "climate_controls_scale",
            "nav_buttons_visible",
            "top_bar_items",
            "top_bar_height_dp",
            "top_bar_indicators_border_enabled",
            "adas_panel_visible",
            "adas_top_panels",
            "quick_settings_top_panels",
            "sidebar_width_dp",
            "panel_swipe_left_map",
            "nav_bg_minimap_x_ratio",
            "media_card_alpha",
            "home_items_json",
            "home_grid_columns",
            "hidden_packages",
            "dock_packages",
            "autostart_item_key",
            "car_paint_id",
            "camd_recorder_enabled",
            "edge_gestures_enabled",
            "exp_virtual_display_mode",
            "fullscreen_packages",
            "launcher_gearbox_type",
            "fuel_tank_capacity_liters",
        )

        for (key in sampleKeys) {
            val matchingGroups = LauncherProfileContentGroup.entries.filter { group ->
                profileGroupManagesKey(group, key)
            }
            assertEquals("Key $key must belong to exactly one group", 1, matchingGroups.size)
        }
    }

    @Test
    fun themeAndSettingsGroupsManageExpectedKeys() {
        assertEquals(LauncherProfileContentGroup.WALLPAPERS, resolveAppConfigGroupForKey("wallpaper_dark_uri"))
        assertEquals(LauncherProfileContentGroup.WALLPAPERS, resolveAppConfigGroupForKey("wallpaper_scale_mode"))

        assertEquals(LauncherProfileContentGroup.THEME, resolveAppConfigGroupForKey("exp_floating_ui"))
        assertEquals(LauncherProfileContentGroup.THEME, resolveAppConfigGroupForKey("floating_ui_panel_transparency_dark"))
        assertEquals(LauncherProfileContentGroup.THEME, resolveAppConfigGroupForKey("floating_ui_panel_transparency_light"))
        assertEquals(LauncherProfileContentGroup.THEME, resolveAppConfigGroupForKey("wallpaper_ambilight_mode"))
        assertEquals(LauncherProfileContentGroup.THEME, resolveThemePrefsGroupForKey("dark_theme"))
        assertEquals(LauncherProfileContentGroup.THEME, resolveThemePrefsGroupForKey("auto_theme_system_enabled"))
        assertEquals(LauncherProfileContentGroup.THEME, resolveThemePrefsGroupForKey("auto_theme_solar_enabled"))
        assertEquals(LauncherProfileContentGroup.THEME, resolveThemePrefsGroupForKey("theme_button_visible"))
        assertEquals(LauncherProfileContentGroup.THEME, resolveDataStoreGroupForKey("current_theme"))

        assertEquals(LauncherProfileContentGroup.HOME, resolveAppConfigGroupForKey("dock_packages"))
        assertFalse(profileGroupManagesKey(LauncherProfileContentGroup.BOTTOM_BAR, "dock_packages"))

        assertTrue(profileGroupHandlesExtraPrefs(LauncherProfileContentGroup.SHADE, "launcher_top_shade_prefs"))
        assertTrue(profileGroupHandlesExtraPrefs(LauncherProfileContentGroup.HOME, "tbox_launcher_split_presets"))
        assertFalse(profileGroupHandlesExtraPrefs(LauncherProfileContentGroup.TOP_BAR, "launcher_top_shade_prefs"))

        assertEquals(LauncherProfileContentGroup.SETTINGS, resolveAppConfigGroupForKey("car_paint_id"))
        assertEquals(LauncherProfileContentGroup.SETTINGS, resolveAppConfigGroupForKey("camd_recorder_enabled"))
        assertEquals(LauncherProfileContentGroup.SETTINGS, resolveAppConfigGroupForKey("edge_gestures_enabled"))
        assertEquals(LauncherProfileContentGroup.SETTINGS, resolveThemePrefsGroupForKey("winter_theme_enabled"))
        assertEquals(LauncherProfileContentGroup.SETTINGS, resolveThemePrefsGroupForKey("rain_theme_enabled"))
        assertEquals(LauncherProfileContentGroup.SETTINGS, resolveThemePrefsGroupForKey("auto_weather_rain_snow_enabled"))
        assertEquals(LauncherProfileContentGroup.SETTINGS, resolveDataStoreGroupForKey("ui_click_sounds_enabled"))
        assertEquals(LauncherProfileContentGroup.SETTINGS, resolveDataStoreGroupForKey("head_unit_can_mode"))
    }

    @Test
    fun globalCustomWidgetsPanelsAndRuntimeKeysAreExcludedFromAllProfileGroups() {
        val excludedAppConfigKeys = listOf(
            "adas_custom_panels_json",
            "new_settings_last_category_id",
            "new_settings_last_subcategory_id",
            "initial_vehicle_setup_completed",
            "last_cruise_speed_kmh",
            "saved_tire_pressure_fl",
            "saved_tire_temp_rr",
            "exp_virtual_display_enable_default_v1",
        )
        for (key in excludedAppConfigKeys) {
            assertNull("Key $key must be excluded from profile groups", resolveAppConfigGroupForKey(key))
            for (group in LauncherProfileContentGroup.entries) {
                assertFalse(profileGroupManagesKey(group, key))
            }
        }

        for (group in LauncherProfileContentGroup.entries) {
            assertFalse(
                "Custom widgets prefs must sync globally and never belong to ${group.key}",
                profileGroupHandlesExtraPrefs(group, LauncherCustomWidgetStore.PREFS_NAME),
            )
            assertFalse(
                "Destination presets prefs must remain global and never belong to ${group.key}",
                profileGroupHandlesExtraPrefs(group, LauncherDestinationPresetStore.PREFS_NAME),
            )
            assertFalse(
                "Phone presets prefs must remain global and never belong to ${group.key}",
                profileGroupHandlesExtraPrefs(group, LauncherPhonePresetStore.PREFS_NAME),
            )
        }

        assertNull(resolveDataStoreGroupForKey("tbm_api_token"))
        assertNull(resolveDataStoreGroupForKey("launcher_app_icon_revision"))
    }

    @Test
    fun syncMutationOutcomeAndAutoThemeDarkFilterWorkAsExpected() {
        assertEquals(
            ProfileSyncMutationOutcome.PROPAGATE_FROM_PRIMARY,
            resolveProfileSyncMutationOutcome(activeProfileIndex = 1, isChildGroupSynced = false),
        )
        assertEquals(
            ProfileSyncMutationOutcome.DISABLE_CHILD_SYNC,
            resolveProfileSyncMutationOutcome(activeProfileIndex = 2, isChildGroupSynced = true),
        )
        assertEquals(
            ProfileSyncMutationOutcome.KEEP_CHILD_UNSYNCED,
            resolveProfileSyncMutationOutcome(activeProfileIndex = 2, isChildGroupSynced = false),
        )

        assertTrue(shouldIgnoreAutoThemeDarkChange("dark_theme", autoThemeSystemEnabled = true, autoThemeSolarEnabled = false))
        assertTrue(shouldIgnoreAutoThemeDarkChange("current_theme", autoThemeSystemEnabled = false, autoThemeSolarEnabled = true))
        assertFalse(shouldIgnoreAutoThemeDarkChange("dark_theme", autoThemeSystemEnabled = false, autoThemeSolarEnabled = false))
        assertFalse(shouldIgnoreAutoThemeDarkChange("theme_button_visible", autoThemeSystemEnabled = true, autoThemeSolarEnabled = false))
    }
}
