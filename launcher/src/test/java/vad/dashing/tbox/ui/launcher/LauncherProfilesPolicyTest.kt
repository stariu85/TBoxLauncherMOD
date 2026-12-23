package vad.dashing.tbox.ui.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import vad.dashing.tbox.mbcan.AmbientLightDomain
import vad.dashing.tbox.mbcan.CarSettingsAudioDomain
import vad.dashing.tbox.mbcan.MbCanCommand
import vad.dashing.tbox.mbcan.MbCanKnownAudioPropertyId
import vad.dashing.tbox.mbcan.MbCanKnownVehiclePropertyId
import vad.dashing.tbox.mbcan.MbCanSignal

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
    fun applyCarSettingsOnBootDefaultsToFalseAndGatesBootReconciliation() {
        val defaultProfile = LauncherProfile(
            index = 1,
            fullName = "",
            shortName = "",
            iconIndex = 0,
            memorySlot = 0,
        )
        assertFalse(defaultProfile.applyCarSettingsOnBoot)
        assertFalse(shouldReconcileCarSettingsOnBoot(defaultProfile))
        assertFalse(shouldReconcileCarSettingsOnBoot(null))

        val enabledProfile = defaultProfile.copy(applyCarSettingsOnBoot = true)
        assertTrue(shouldReconcileCarSettingsOnBoot(enabledProfile))
    }

    @Test
    fun profileContentGroupsCoverAllNineGroupsWithZeroOverlap() {
        assertEquals(
            listOf(
                "wallpapers",
                "theme",
                "bottom_bar",
                "top_bar",
                "shade",
                "adas_panel",
                "home",
                "vehicle_params",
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
            "media_radio_switch_station_on_start",
            "tire_pressure_low_threshold",
            "tire_pressure_show_hundredths",
            "home_items_json",
            "home_grid_columns",
            "hidden_packages",
            "dock_packages",
            "autostart_item_key",
            "launcher_gearbox_type",
            "gearbox_type_is_6dct",
            "cruise_control_type",
            "head_unit_android_version",
            "ccs_pulse_off_ms",
            "fuel_price_rub",
            "fuel_tank_capacity_liters",
            "ignore_idle_fuel",
            "tire_low_temp_alert_enabled",
            "ambient_drive_mode_link",
            CarProfilePrefKeys.DRIVE_MODE,
            CarProfilePrefKeys.DRIVE_MODE_6DCT_WET,
            CarProfilePrefKeys.EPS_MODE,
            CarProfilePrefKeys.ESC_OFF,
            CarProfilePrefKeys.AVH,
            CarProfilePrefKeys.ATMO_BRIGHTNESS,
            CarProfilePrefKeys.AUDIO_EQ_MODE,
            CarProfilePrefKeys.HU_BRIGHTNESS,
            "car_paint_id",
            "camd_recorder_enabled",
            "edge_gestures_enabled",
            "exp_virtual_display_mode",
            "fullscreen_packages",
        )

        for (key in sampleKeys) {
            val matchingGroups = LauncherProfileContentGroup.entries.filter { group ->
                profileGroupManagesKey(group, key)
            }
            assertEquals("Key $key must belong to exactly one group", 1, matchingGroups.size)
        }
    }

    @Test
    fun themeVehicleAndSettingsGroupsManageExpectedKeys() {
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

        val vehicleAppConfigKeys = listOf(
            "launcher_gearbox_type",
            "gearbox_type_is_6dct",
            "cruise_control_type",
            "head_unit_android_version",
            "ccs_pulse_off_ms",
            "fuel_price_rub",
            "fuel_tank_capacity_liters",
            "ignore_idle_fuel",
            "tire_low_temp_alert_enabled",
            "ambient_drive_mode_link",
        )
        for (key in vehicleAppConfigKeys) {
            assertEquals(LauncherProfileContentGroup.VEHICLE_PARAMS, resolveAppConfigGroupForKey(key))
            assertFalse(profileGroupManagesKey(LauncherProfileContentGroup.ADAS_PANEL, key))
            assertFalse(profileGroupManagesKey(LauncherProfileContentGroup.SETTINGS, key))
        }
        assertEquals(LauncherProfileContentGroup.VEHICLE_PARAMS, resolveDataStoreGroupForKey("head_unit_can_mode"))
        assertFalse(profileGroupHandlesDataStoreKey(LauncherProfileContentGroup.SETTINGS, "head_unit_can_mode"))
        assertEquals(LauncherProfileContentGroup.ADAS_PANEL, resolveAppConfigGroupForKey("tire_pressure_low_threshold"))
        assertEquals(LauncherProfileContentGroup.ADAS_PANEL, resolveAppConfigGroupForKey("tire_pressure_show_hundredths"))

        assertEquals(LauncherProfileContentGroup.SETTINGS, resolveAppConfigGroupForKey("car_paint_id"))
        assertEquals(LauncherProfileContentGroup.SETTINGS, resolveAppConfigGroupForKey("camd_recorder_enabled"))
        assertEquals(LauncherProfileContentGroup.SETTINGS, resolveAppConfigGroupForKey("edge_gestures_enabled"))
        assertEquals(LauncherProfileContentGroup.SETTINGS, resolveThemePrefsGroupForKey("winter_theme_enabled"))
        assertEquals(LauncherProfileContentGroup.SETTINGS, resolveThemePrefsGroupForKey("rain_theme_enabled"))
        assertEquals(LauncherProfileContentGroup.SETTINGS, resolveThemePrefsGroupForKey("auto_weather_rain_snow_enabled"))
        assertEquals(LauncherProfileContentGroup.SETTINGS, resolveDataStoreGroupForKey("ui_click_sounds_enabled"))
    }

    @Test
    fun globalCustomWidgetsPanelsAndRuntimeKeysAreExcludedFromAllProfileGroups() {
        val excludedAppConfigKeys = listOf(
            "adas_custom_panels_json",
            "home_current_page",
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

    @Test
    fun carProfileKeysBelongExclusivelyToVehicleParamsGroup() {
        val carKeys = listOf(
            CarProfilePrefKeys.DRIVE_MODE,
            CarProfilePrefKeys.DRIVE_MODE_6DCT_WET,
            CarProfilePrefKeys.EPS_MODE,
            CarProfilePrefKeys.ESC_OFF,
            CarProfilePrefKeys.AVH,
            CarProfilePrefKeys.SLA,
            CarProfilePrefKeys.AUTO_UNLOCK,
            CarProfilePrefKeys.ATMO_MODE,
            CarProfilePrefKeys.ATMO_COLOR,
            CarProfilePrefKeys.HVAC_CUSTOM,
            CarProfilePrefKeys.HUD_HEIGHT,
            CarProfilePrefKeys.AUDIO_HEADREST,
            CarProfilePrefKeys.AUDIO_EQ_MODE,
            CarProfilePrefKeys.HU_AUTO_BRIGHTNESS,
            CarProfilePrefKeys.HU_BRIGHTNESS,
        )
        for (key in carKeys) {
            assertEquals(LauncherProfileContentGroup.VEHICLE_PARAMS, resolveAppConfigGroupForKey(key))
            assertFalse(profileGroupManagesKey(LauncherProfileContentGroup.SETTINGS, key))
            assertFalse(profileGroupManagesKey(LauncherProfileContentGroup.THEME, key))
            assertFalse(profileGroupManagesKey(LauncherProfileContentGroup.ADAS_PANEL, key))
        }
    }

    @Test
    fun vehicleProfileRecordsSafeSettingsAndIgnoresSafetyOrTransientControls() {
        // Drive mode & chassis
        assertEquals(
            CarProfilePrefKeys.DRIVE_MODE to 3,
            resolveRecordedEntryForCanCommand(
                command = MbCanCommand.SetProperty(MbCanKnownVehiclePropertyId.VEHICLE_DRIVEMODE, 3),
                appliedValue = 3,
                isAndroid10 = false,
            ),
        )
        assertEquals(
            CarProfilePrefKeys.DRIVE_MODE_6DCT_WET to 2,
            resolveRecordedEntryForCanCommand(
                command = MbCanCommand.SetProperty(MbCanKnownVehiclePropertyId.VEHICLE_DRIVEMODE_6DCT_WET, 2),
                appliedValue = 2,
                isAndroid10 = true,
            ),
        )

        // Normal binary (on=2, off=1) & inverted binary DOOR_IGNOFF_UNLOCK (on=1, off=2)
        assertEquals(
            CarProfilePrefKeys.AVH to true,
            resolveRecordedEntryForCanCommand(
                command = MbCanCommand.ToggleProperty(MbCanKnownVehiclePropertyId.AVH_SWITCH),
                appliedValue = 2,
                isAndroid10 = false,
            ),
        )
        assertEquals(
            CarProfilePrefKeys.AUTO_UNLOCK to true,
            resolveRecordedEntryForCanCommand(
                command = MbCanCommand.ToggleProperty(MbCanKnownVehiclePropertyId.DOOR_IGNOFF_UNLOCK),
                appliedValue = 1,
                isAndroid10 = true,
            ),
        )
        assertEquals(
            CarProfilePrefKeys.AUTO_UNLOCK to false,
            resolveRecordedEntryForCanCommand(
                command = MbCanCommand.SetProperty(MbCanKnownVehiclePropertyId.DOOR_IGNOFF_UNLOCK, 2),
                appliedValue = 2,
                isAndroid10 = false,
            ),
        )

        // Ambient light A9 vs A10 canonical normalization
        assertEquals(
            CarProfilePrefKeys.ATMO_BRIGHTNESS to 5,
            resolveRecordedEntryForCanCommand(
                command = MbCanCommand.SetProperty(MbCanKnownVehiclePropertyId.ATMO_LIGHT_BRIGHTNESS, 5),
                appliedValue = 5,
                isAndroid10 = false,
            ),
        )
        assertEquals(
            CarProfilePrefKeys.ATMO_BRIGHTNESS to 5,
            resolveRecordedEntryForCanCommand(
                command = MbCanCommand.SetProperty(MbCanKnownVehiclePropertyId.ATMO_LIGHT_BRIGHTNESS, 4),
                appliedValue = 4,
                isAndroid10 = true,
            ),
        )
        assertEquals(
            CarProfilePrefKeys.ATMO_64COLOUR to 12,
            resolveRecordedEntryForCanCommand(
                command = MbCanCommand.SetProperty(MbCanKnownVehiclePropertyId.SET_64COLOUR, 13),
                appliedValue = 13,
                isAndroid10 = true,
            ),
        )
        assertEquals(
            CarProfilePrefKeys.ATMO_MUSIC to true,
            resolveRecordedEntryForCanCommand(
                command = MbCanCommand.SetProperty(
                    MbCanKnownVehiclePropertyId.MUSICAL_RHYTHM,
                    AmbientLightDomain.SWITCH_A10_ON,
                ),
                appliedValue = AmbientLightDomain.SWITCH_A10_ON,
                isAndroid10 = true,
            ),
        )

        // FCW & Audio
        assertEquals(
            CarProfilePrefKeys.FCW to true,
            resolveRecordedEntryForCanCommand(
                command = MbCanCommand.SetFcwEnabled(true),
                appliedValue = 2,
                isAndroid10 = false,
            ),
        )
        assertEquals(
            CarProfilePrefKeys.AUDIO_EQ_BASS to -4,
            resolveRecordedEntryForCanCommand(
                command = MbCanCommand.SetAudioProperty(MbCanKnownAudioPropertyId.EQ_BAND_BASS, -4),
                appliedValue = -4,
                isAndroid10 = false,
            ),
        )

        // ESC OFF is included in vehicle profile settings
        assertEquals(
            CarProfilePrefKeys.ESC_OFF to true,
            resolveRecordedEntryForCanCommand(
                command = MbCanCommand.ToggleProperty(MbCanKnownVehiclePropertyId.ESC_OFF_SWITCH),
                appliedValue = 2,
                isAndroid10 = false,
            ),
        )
        assertEquals(
            CarProfilePrefKeys.ESC_OFF to false,
            resolveRecordedEntryForCanCommand(
                command = MbCanCommand.SetProperty(MbCanKnownVehiclePropertyId.ESC_OFF_SWITCH, 1),
                appliedValue = 1,
                isAndroid10 = true,
            ),
        )

        // Safety-critical / transient commands MUST NOT be recorded
        val excludedCommands = listOf(
            MbCanCommand.ToggleProperty(MbCanKnownVehiclePropertyId.HDC_SWITCH) to 2,
            MbCanCommand.SetProperty(MbCanKnownVehiclePropertyId.LIGHT_CONTROL, 3) to 3,
            MbCanCommand.ToggleProperty(MbCanKnownVehiclePropertyId.REAR_FOG_LIGHT) to 2,
            MbCanCommand.ToggleProperty(MbCanKnownVehiclePropertyId.WIPER_MAINTENANCE_SWITCH) to 2,
            MbCanCommand.SetProperty(MbCanKnownVehiclePropertyId.WINDOW_FL_POS, 50) to 50,
            MbCanCommand.SetProperty(MbCanKnownVehiclePropertyId.SUNROOF_CONTROL, 1) to 1,
            MbCanCommand.ToggleProperty(MbCanKnownVehiclePropertyId.HVAC_POWER) to 2,
            MbCanCommand.ToggleProperty(MbCanKnownVehiclePropertyId.STEERING_WHEEL_HEAT_SWITCH) to 2,
            MbCanCommand.ToggleProperty(MbCanKnownVehiclePropertyId.FRONT_WINDSCREEN_HEAT_SWITCH) to 2,
        )
        for ((cmd, applied) in excludedCommands) {
            assertNull(
                "Command $cmd must NOT be saved in vehicle profile",
                resolveRecordedEntryForCanCommand(cmd, appliedValue = applied, isAndroid10 = false),
            )
        }
    }

    @Test
    fun vehicleProfileApplyPlanRespectsDependenciesPlatformAndGearbox() {
        val saved = mapOf<String, Any?>(
            CarProfilePrefKeys.DRIVE_MODE to 3,
            CarProfilePrefKeys.DRIVE_MODE_6DCT_WET to 2,
            CarProfilePrefKeys.AUTO_UNLOCK to true,
            CarProfilePrefKeys.ATMO_MODE to AmbientLightDomain.MODE_FORCE,
            CarProfilePrefKeys.ATMO_BRIGHTNESS to 6,
            CarProfilePrefKeys.ATMO_COLOR to AmbientLightDomain.COLOR_RED,
            CarProfilePrefKeys.ATMO_64COLOUR to 10,
            CarProfilePrefKeys.ATMO_MUSIC to true,
            CarProfilePrefKeys.FRAGRANCE_SWITCH to true,
            CarProfilePrefKeys.FRAGRANCE_SMELL to 2,
            CarProfilePrefKeys.ICM_BRIGHTNESS_MODE to 0, // Auto
            CarProfilePrefKeys.ICM_MANUAL_BRIGHTNESS to 5,
            CarProfilePrefKeys.AUDIO_EQ_MODE to 1, // Preset (not custom)
            CarProfilePrefKeys.AUDIO_EQ_BASS to 4,
            CarProfilePrefKeys.AUDIO_VOLUME_SPEED to 3,
            CarProfilePrefKeys.AUDIO_HEADREST to 1,
            CarProfilePrefKeys.HU_AUTO_BRIGHTNESS to true,
            CarProfilePrefKeys.HU_BRIGHTNESS to 7,
        )

        // Android 9, DCT gearbox, ambient drive mode link OFF
        val a9Plan = buildVehicleProfileApplyPlan(
            savedValues = saved,
            isAndroid10 = false,
            isManualGearbox = false,
            ambientDriveModeLinkEnabled = false,
        )
        assertEquals(
            listOf(
                VehiclePlatformApplyAction.SetHeadrestMode(1),
                VehiclePlatformApplyAction.SetHuAutoBrightness(true),
            ),
            a9Plan.platformActions,
        )
        val a9Commands = a9Plan.canActions.filterIsInstance<VehicleCanApplyAction.ExecuteCommand>().map { it.command }
        assertTrue(MbCanCommand.SetProperty(MbCanKnownVehiclePropertyId.VEHICLE_DRIVEMODE, 3) in a9Commands)
        assertTrue(MbCanCommand.SetProperty(MbCanKnownVehiclePropertyId.VEHICLE_DRIVEMODE_6DCT_WET, 2) in a9Commands)
        // Inverted binary AUTO_UNLOCK=true -> raw 1
        assertTrue(MbCanCommand.SetProperty(MbCanKnownVehiclePropertyId.DOOR_IGNOFF_UNLOCK, 1) in a9Commands)
        // ATMO_MODE applied before ATMO_BRIGHTNESS and ATMO_COLOR
        val atmoModeIdx = a9Commands.indexOf(
            MbCanCommand.SetProperty(MbCanKnownVehiclePropertyId.ATMO_LIGHT_BRIGHT, AmbientLightDomain.MODE_FORCE),
        )
        val atmoBrightIdx = a9Commands.indexOf(
            MbCanCommand.SetProperty(MbCanKnownVehiclePropertyId.ATMO_LIGHT_BRIGHTNESS, 6),
        )
        val atmoColorIdx = a9Commands.indexOf(
            MbCanCommand.SetProperty(MbCanKnownVehiclePropertyId.ATMO_LIGHT_COLOR, AmbientLightDomain.COLOR_RED),
        )
        assertTrue(atmoModeIdx >= 0 && atmoModeIdx < atmoBrightIdx && atmoModeIdx < atmoColorIdx)
        // Auto ICM skips manual ICM brightness; preset EQ skips custom EQ band
        assertFalse(a9Commands.any { it is MbCanCommand.SetProperty && it.propertyId == MbCanKnownVehiclePropertyId.ICM_BRIGHTNESS_MANUAL })
        assertFalse(a9Commands.any { it is MbCanCommand.SetAudioProperty && it.propertyId == MbCanKnownAudioPropertyId.EQ_BAND_BASS })
        assertTrue(MbCanCommand.SetProperty(MbCanKnownVehiclePropertyId.FRAGRANCE_SMELL, 2) in a9Commands)

        // Android 10, manual gearbox, ambient drive mode link ON
        val a10Plan = buildVehicleProfileApplyPlan(
            savedValues = saved,
            isAndroid10 = true,
            isManualGearbox = true,
            ambientDriveModeLinkEnabled = true,
        )
        val a10Commands = a10Plan.canActions.filterIsInstance<VehicleCanApplyAction.ExecuteCommand>().map { it.command }
        // Manual gearbox skips 6DCT wet drive mode
        assertFalse(a10Commands.any { it is MbCanCommand.SetProperty && it.propertyId == MbCanKnownVehiclePropertyId.VEHICLE_DRIVEMODE_6DCT_WET })
        // Ambient drive mode link ON skips ATMO_LIGHT_COLOR
        assertFalse(a10Commands.any { it is MbCanCommand.SetProperty && it.propertyId == MbCanKnownVehiclePropertyId.ATMO_LIGHT_COLOR })
        // A10 encodes ambient brightness (6 -> 5), 64colour (10 -> 11), music switch (true -> 1)
        assertTrue(MbCanCommand.SetProperty(MbCanKnownVehiclePropertyId.ATMO_LIGHT_BRIGHTNESS, 5) in a10Commands)
        assertTrue(MbCanCommand.SetProperty(MbCanKnownVehiclePropertyId.SET_64COLOUR, 11) in a10Commands)
        assertTrue(
            MbCanCommand.SetProperty(
                MbCanKnownVehiclePropertyId.MUSICAL_RHYTHM,
                AmbientLightDomain.SWITCH_A10_ON,
            ) in a10Commands,
        )
        // A10 skips A9-only fragrance and EQ settings, keeps volume speed
        assertFalse(a10Commands.any { it is MbCanCommand.SetProperty && it.propertyId == MbCanKnownVehiclePropertyId.FRAGRANCE_SWITCH })
        assertFalse(a10Commands.any { it is MbCanCommand.SetAudioProperty && it.propertyId == MbCanKnownAudioPropertyId.EQ_MODE })
        assertTrue(MbCanCommand.SetAudioProperty(MbCanKnownAudioPropertyId.VOLUME_SPEED, 3) in a10Commands)

        // Custom EQ mode + manual HU brightness should include bands & brightness
        val customPlan = buildVehicleProfileApplyPlan(
            savedValues = mapOf(
                CarProfilePrefKeys.AUDIO_EQ_MODE to CarSettingsAudioDomain.EQ_MODE_CUSTOM,
                CarProfilePrefKeys.AUDIO_EQ_BASS to 3,
                CarProfilePrefKeys.HU_AUTO_BRIGHTNESS to false,
                CarProfilePrefKeys.HU_BRIGHTNESS to 7,
            ),
            isAndroid10 = false,
            isManualGearbox = false,
            ambientDriveModeLinkEnabled = false,
        )
        assertEquals(
            listOf(
                VehiclePlatformApplyAction.SetHuAutoBrightness(false),
                VehiclePlatformApplyAction.SetHuBrightness(7),
            ),
            customPlan.platformActions,
        )
        val customCommands = customPlan.canActions.filterIsInstance<VehicleCanApplyAction.ExecuteCommand>().map { it.command }
        assertTrue(MbCanCommand.SetAudioProperty(MbCanKnownAudioPropertyId.EQ_BAND_BASS, 3) in customCommands)
    }

    @Test
    fun vehicleProfileDiffSendsOnlyChangedOrMismatchedCanSettings() {
        val targetSaved = mapOf<String, Any?>(
            CarProfilePrefKeys.DRIVE_MODE to 3,
            CarProfilePrefKeys.ESC_OFF to true,
            CarProfilePrefKeys.AVH to true,
            CarProfilePrefKeys.AUTO_LOCK to true,
            CarProfilePrefKeys.WELCOME_SEAT to true,
            CarProfilePrefKeys.HU_BRIGHTNESS to 6,
        )
        val previousSaved = mapOf<String, Any?>(
            CarProfilePrefKeys.DRIVE_MODE to 1, // changed in profile (1 -> 3)
            CarProfilePrefKeys.ESC_OFF to true, // unchanged in profile, but live mismatches
            CarProfilePrefKeys.AVH to true,     // unchanged and matches live
            CarProfilePrefKeys.AUTO_LOCK to true, // unchanged, live unknown -> must be skipped
            CarProfilePrefKeys.WELCOME_SEAT to false, // changed (false -> true), live unknown -> must be sent
            CarProfilePrefKeys.HU_BRIGHTNESS to 6, // matches live -> skipped
        )
        val live = mapOf<String, Any?>(
            CarProfilePrefKeys.DRIVE_MODE to 1,
            CarProfilePrefKeys.ESC_OFF to false,
            CarProfilePrefKeys.AVH to true,
            CarProfilePrefKeys.HU_BRIGHTNESS to 6,
        )

        val switchPlan = buildVehicleProfileApplyPlan(
            savedValues = targetSaved,
            isAndroid10 = false,
            isManualGearbox = false,
            ambientDriveModeLinkEnabled = false,
            liveValues = live,
            previousSavedValues = previousSaved,
            onlyWhenLiveKnownAndMismatched = false,
        )
        assertTrue(switchPlan.platformActions.isEmpty())
        val switchCommands = switchPlan.canActions.filterIsInstance<VehicleCanApplyAction.ExecuteCommand>().map { it.command }
        assertEquals(
            listOf(
                MbCanCommand.SetProperty(MbCanKnownVehiclePropertyId.VEHICLE_DRIVEMODE, 3),
                MbCanCommand.SetProperty(MbCanKnownVehiclePropertyId.ESC_OFF_SWITCH, 2),
                MbCanCommand.SetProperty(MbCanKnownVehiclePropertyId.WELCOME_SEAT, 2),
            ),
            switchCommands,
        )
    }

    @Test
    fun bootReconciliationSendsOnlyKnownLiveMismatchesLikeEscReset() {
        val saved = mapOf<String, Any?>(
            CarProfilePrefKeys.DRIVE_MODE to 3,
            CarProfilePrefKeys.ESC_OFF to true,
            CarProfilePrefKeys.AVH to true,
            CarProfilePrefKeys.AUTO_LOCK to true, // live unknown -> must NOT be sent at boot
        )
        val liveAtBoot = mapOf<String, Any?>(
            CarProfilePrefKeys.DRIVE_MODE to 3,  // already matches
            CarProfilePrefKeys.ESC_OFF to false, // car re-enabled ESC after ignition off -> mismatch!
            CarProfilePrefKeys.AVH to true,      // already matches
        )

        val bootPlan = buildVehicleProfileApplyPlan(
            savedValues = saved,
            isAndroid10 = false,
            isManualGearbox = false,
            ambientDriveModeLinkEnabled = false,
            liveValues = liveAtBoot,
            previousSavedValues = null,
            onlyWhenLiveKnownAndMismatched = true,
        )
        val bootCommands = bootPlan.canActions.filterIsInstance<VehicleCanApplyAction.ExecuteCommand>().map { it.command }
        assertEquals(
            listOf(MbCanCommand.SetProperty(MbCanKnownVehiclePropertyId.ESC_OFF_SWITCH, 2)),
            bootCommands,
        )

        // When everything matches live CAN, 0 commands are sent
        val matchedPlan = buildVehicleProfileApplyPlan(
            savedValues = saved,
            isAndroid10 = false,
            isManualGearbox = false,
            ambientDriveModeLinkEnabled = false,
            liveValues = liveAtBoot + (CarProfilePrefKeys.ESC_OFF to true),
            onlyWhenLiveKnownAndMismatched = true,
        )
        assertTrue(matchedPlan.canActions.isEmpty())
        assertTrue(matchedPlan.platformActions.isEmpty())

        // Signal collector requests only signals for saved keys and filters A9-only on A10
        assertEquals(
            setOf(MbCanSignal.CarSettingsVehicleParams, MbCanSignal.EspOffSwitch, MbCanSignal.AudioEqMode),
            collectRequiredCanSignals(
                mapOf(
                    CarProfilePrefKeys.DRIVE_MODE to 3,
                    CarProfilePrefKeys.ESC_OFF to true,
                    CarProfilePrefKeys.AUDIO_EQ_MODE to 1,
                ),
                isAndroid10 = false,
            ),
        )
        assertEquals(
            setOf(MbCanSignal.CarSettingsVehicleParams, MbCanSignal.EspOffSwitch),
            collectRequiredCanSignals(
                mapOf(
                    CarProfilePrefKeys.DRIVE_MODE to 3,
                    CarProfilePrefKeys.ESC_OFF to true,
                    CarProfilePrefKeys.AUDIO_EQ_MODE to 1,
                ),
                isAndroid10 = true,
            ),
        )
    }

    @Test
    fun rapidProfileSwitchGuardBlocksWhileSwitchingOrSaving() {
        assertTrue(canStartProfileSwitch(isSwitchInProgress = false, isStoreBusy = false))
        assertFalse(canStartProfileSwitch(isSwitchInProgress = true, isStoreBusy = false))
        assertFalse(canStartProfileSwitch(isSwitchInProgress = false, isStoreBusy = true))
        assertFalse(canStartProfileSwitch(isSwitchInProgress = true, isStoreBusy = true))
    }
}
