package vad.dashing.tbox.ui.launcher

import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LauncherNewSettingsPolicyTest {

    @Test
    fun overlayUsedOnlyWhenNewSettingsEnabledAndVirtualDisplayActiveOrEffective() {
        assertFalse(
            shouldOpenNewSettingsInOverlay(
                useNewSettingsView = false,
                virtualDisplayModeEffective = true,
                hasVisibleVirtualDisplays = true,
            ),
        )
        assertFalse(
            shouldOpenNewSettingsInOverlay(
                useNewSettingsView = true,
                virtualDisplayModeEffective = false,
                hasVisibleVirtualDisplays = false,
            ),
        )
        assertTrue(
            shouldOpenNewSettingsInOverlay(
                useNewSettingsView = true,
                virtualDisplayModeEffective = true,
                hasVisibleVirtualDisplays = false,
            ),
        )
        assertTrue(
            shouldOpenNewSettingsInOverlay(
                useNewSettingsView = true,
                virtualDisplayModeEffective = false,
                hasVisibleVirtualDisplays = true,
            ),
        )
    }

    @Test
    fun designTokensReflectTenPercentScaleReduction() {
        assertEquals(252.dp, NewSettingsDesign.SidebarWidth)
        assertEquals(52.dp, NewSettingsDesign.SidebarItemMinHeight)
        assertEquals(54.dp, NewSettingsDesign.ControlRowMinHeight)
        assertEquals(50.dp, NewSettingsDesign.SwitchWidth)
        assertEquals(29.dp, NewSettingsDesign.SwitchHeight)
        assertEquals(28.sp, NewSettingsDesign.ScreenTitleSize)
        assertEquals(25.sp, NewSettingsDesign.SubcategoryTitleSize)
        assertEquals(20.sp, NewSettingsDesign.CategoryTitleSize)
        assertEquals(20.sp, NewSettingsDesign.ControlLabelSize)
        assertEquals(18.sp, NewSettingsDesign.TabTitleSize)
        assertEquals(15.sp, NewSettingsDesign.HelperTextSize)
    }

    @Test
    fun toggleNewSettingsFavoriteIdAppendsAndRemovesPreservingOrder() {
        val step1 = toggleNewSettingsFavoriteId(emptyList(), "launcher_new_settings_view")
        assertEquals(listOf("launcher_new_settings_view"), step1)

        val step2 = toggleNewSettingsFavoriteId(step1, "proto_launcher_home_toggle_1")
        assertEquals(listOf("launcher_new_settings_view", "proto_launcher_home_toggle_1"), step2)

        val step3 = toggleNewSettingsFavoriteId(step2, "proto_launcher_home_toggle_2")
        assertEquals(
            listOf("launcher_new_settings_view", "proto_launcher_home_toggle_1", "proto_launcher_home_toggle_2"),
            step3,
        )

        val removed = toggleNewSettingsFavoriteId(step3, "proto_launcher_home_toggle_1")
        assertEquals(listOf("launcher_new_settings_view", "proto_launcher_home_toggle_2"), removed)

        val blankIgnored = toggleNewSettingsFavoriteId(removed, "   ")
        assertEquals(removed, blankIgnored)
    }

    @Test
    fun moveNewSettingsFavoriteIdReordersWithinBounds() {
        val initial = listOf("a", "b", "c", "d")
        assertEquals(listOf("b", "c", "a", "d"), moveNewSettingsFavoriteId(initial, 0, 2))
        assertEquals(listOf("d", "a", "b", "c"), moveNewSettingsFavoriteId(initial, 3, 0))
        assertEquals(initial, moveNewSettingsFavoriteId(initial, 1, 1))
        assertEquals(initial, moveNewSettingsFavoriteId(initial, -1, 2))
        assertEquals(initial, moveNewSettingsFavoriteId(initial, 1, 99))
    }

    @Test
    fun backdropTokensFollowPanelTransparencyOnlyWhenFloatingUiEnabled() {
        val classic = resolveNewSettingsBackdropTokens(
            floatingUiEnabled = false,
            panelTransparencyPercent = 70,
        )
        assertFalse(classic.floatingUiEnabled)
        assertEquals(1f, classic.panelSurfaceAlpha, 0.001f)
        assertEquals(1f, classic.surfaceAlpha, 0.001f)
        assertEquals(1f, classic.cardAlpha, 0.001f)
        assertEquals(1f, classic.elevatedAlpha, 0.001f)

        val modernDefault = resolveNewSettingsBackdropTokens(
            floatingUiEnabled = true,
            panelTransparencyPercent = 20,
        )
        assertTrue(modernDefault.floatingUiEnabled)
        assertEquals(0.80f, modernDefault.panelSurfaceAlpha, 0.001f)
        assertTrue(modernDefault.surfaceAlpha in 0.34f..0.85f)
        assertTrue(modernDefault.cardAlpha in 0.46f..0.90f)

        val modernHighTransparency = resolveNewSettingsBackdropTokens(
            floatingUiEnabled = true,
            panelTransparencyPercent = 80,
        )
        assertEquals(0.20f, modernHighTransparency.panelSurfaceAlpha, 0.001f)
        assertTrue(modernHighTransparency.surfaceAlpha < modernDefault.surfaceAlpha)
        assertTrue(modernHighTransparency.cardAlpha < modernDefault.cardAlpha)
    }

    @Test
    fun resolveNewSettingsCategoryOrderPreservesSavedAndAppendsNewDefaults() {
        val defaults = listOf("favorites", "launcher", "vehicle", "media", "appearance", "system")
        assertEquals(defaults, resolveNewSettingsCategoryOrder(emptyList(), defaults))
        assertEquals(
            listOf("vehicle", "favorites", "system", "launcher", "media", "appearance"),
            resolveNewSettingsCategoryOrder(
                savedOrder = listOf("vehicle", "unknown", "favorites", "vehicle", "system"),
                defaultOrder = defaults,
            ),
        )
    }

    @Test
    fun systemSettingIdsAreRecognized() {
        assertTrue(isSystemNewSettingId(NEW_SETTING_SYSTEM_REBOOT_HU))
        assertTrue(isSystemNewSettingId(NEW_SETTING_SYSTEM_AUTO_BACKUP))
        assertTrue(isSystemNewSettingId(NEW_SETTING_SYSTEM_BOOT_LOG))
        assertTrue(isSystemNewSettingId(NEW_SETTING_SYSTEM_CREATE_BACKUP))
        assertTrue(isSystemNewSettingId(NEW_SETTING_SYSTEM_RESTORE_BACKUP))
        assertTrue(isSystemNewSettingId(NEW_SETTING_SYSTEM_USB_MOUNT))
        assertTrue(isSystemNewSettingId(NEW_SETTING_SYSTEM_USB_REMOUNT))
        assertTrue(isSystemNewSettingId(NEW_SETTING_SYSTEM_SET_BLACK_WALLPAPER))
        assertTrue(isSystemNewSettingId(NEW_SETTING_SYSTEM_OPEN_WALLPAPER_SETTINGS))
        assertTrue(isSystemNewSettingId(NEW_SETTING_SYSTEM_UPDATE_CHECK))
        assertTrue(isSystemNewSettingId(NEW_SETTING_SYSTEM_UPDATE_CHANNEL))
        assertTrue(isSystemNewSettingId(NEW_SETTING_SYSTEM_CHECK_UPDATES_NOW))
        assertFalse(isSystemNewSettingId("unknown_system_setting"))
    }

    @Test
    fun serviceCategoryUnlocksAfterFiveVersionTapsAndIsFilteredWhenLocked() {
        assertFalse(shouldUnlockNewSettingsService(0))
        assertFalse(shouldUnlockNewSettingsService(4))
        assertTrue(shouldUnlockNewSettingsService(5))
        assertTrue(shouldUnlockNewSettingsService(7))

        val order = listOf("favorites", "launcher", "vehicle", NEW_SETTINGS_CATEGORY_SERVICE_ID, "system")
        assertEquals(
            listOf("favorites", "launcher", "vehicle", "system"),
            filterVisibleNewSettingsCategoryIds(order, serviceUnlocked = false),
        )
        assertEquals(
            order,
            filterVisibleNewSettingsCategoryIds(order, serviceUnlocked = true),
        )
    }

    @Test
    fun serviceSettingIdsAreRecognized() {
        assertTrue(isServiceNewSettingId(NEW_SETTING_SERVICE_EXP_VD_MODE))
        assertTrue(isServiceNewSettingId(NEW_SETTING_SERVICE_EXP_PIN_3D_RENDER_CPU45))
        assertTrue(isServiceNewSettingId(NEW_SETTING_SERVICE_EXP_SAFE_MODE))
        assertTrue(isServiceNewSettingId(NEW_SETTING_SERVICE_EXP_WIPER_MAINT))
        assertTrue(isServiceNewSettingId(NEW_SETTING_SERVICE_SIM_ALL_INDICATORS))
        assertTrue(isServiceNewSettingId(NEW_SETTING_SERVICE_SIM_PDC_FRONT))
        assertTrue(isServiceNewSettingId(NEW_SETTING_SERVICE_SIM_RESET))
        assertFalse(isServiceNewSettingId("unknown_service_setting"))
    }

    @Test
    fun launcherSettingIdsAreRecognized() {
        assertTrue(isLauncherNewSettingId(NEW_SETTING_LAUNCHER_USE_NEW_VIEW))
        assertTrue(isLauncherNewSettingId(NEW_SETTING_LAUNCHER_WINDOW_MANAGER_MODE))
        assertTrue(isLauncherNewSettingId(NEW_SETTING_LAUNCHER_FLOATING_HOME))
        assertTrue(isLauncherNewSettingId(NEW_SETTING_LAUNCHER_FLOATING_HOME_SIZE))
        assertTrue(isLauncherNewSettingId(NEW_SETTING_LAUNCHER_EDGE_GESTURES))
        assertTrue(isLauncherNewSettingId(NEW_SETTING_LAUNCHER_UI_CLICK_SOUNDS))
        assertTrue(isLauncherNewSettingId(NEW_SETTING_LAUNCHER_BOTTOM_BAR_HEIGHT))
        assertTrue(isLauncherNewSettingId(NEW_SETTING_LAUNCHER_TOP_BAR_HEIGHT))
        assertTrue(isLauncherNewSettingId(NEW_SETTING_LAUNCHER_CLIMATE_TEMP_COLOR_INDICATION))
        assertTrue(isLauncherNewSettingId(NEW_SETTING_LAUNCHER_CLIMATE_CONTROLS_SCALE))
        assertTrue(isLauncherNewSettingId(NEW_SETTING_LAUNCHER_DOCK_SECOND_ROW))
        assertTrue(isLauncherNewSettingId(NEW_SETTING_LAUNCHER_DOCK_COLUMNS))
        assertTrue(isLauncherNewSettingId(NEW_SETTING_LAUNCHER_INTERFACE_STYLE))
        assertTrue(isLauncherNewSettingId(NEW_SETTING_LAUNCHER_WALLPAPER_AMBILIGHT))
        assertTrue(isLauncherNewSettingId(NEW_SETTING_LAUNCHER_FLOATING_CORNERS))
        assertTrue(isLauncherNewSettingId(NEW_SETTING_LAUNCHER_PANEL_TRANSPARENCY_LIGHT))
        assertTrue(isLauncherNewSettingId(NEW_SETTING_LAUNCHER_PANEL_TRANSPARENCY_DARK))
        assertTrue(isLauncherNewSettingId(NEW_SETTING_LAUNCHER_WALLPAPER_ANIMATE_LIVE))
        assertTrue(isLauncherNewSettingId(NEW_SETTING_LAUNCHER_DARK_THEME))
        assertTrue(isLauncherNewSettingId(NEW_SETTING_LAUNCHER_AUTO_THEME_SYSTEM))
        assertTrue(isLauncherNewSettingId(NEW_SETTING_LAUNCHER_AUTO_THEME_SOLAR))
        assertTrue(isLauncherNewSettingId(NEW_SETTING_LAUNCHER_THEME_BUTTON_VISIBLE))
        assertFalse(isLauncherNewSettingId("unknown_launcher_setting"))
    }

    @Test
    fun wallpaperAmbilightLiveFpsNormalizesAndMapsToSampleIntervalMs() {
        assertEquals(8, WALLPAPER_AMBILIGHT_LIVE_FPS_DEFAULT)
        assertEquals(listOf(4, 8, 15), WALLPAPER_AMBILIGHT_LIVE_FPS_OPTIONS)

        assertEquals(4, normalizeWallpaperAmbilightLiveFps(1))
        assertEquals(4, normalizeWallpaperAmbilightLiveFps(4))
        assertEquals(8, normalizeWallpaperAmbilightLiveFps(7))
        assertEquals(8, normalizeWallpaperAmbilightLiveFps(8))
        assertEquals(15, normalizeWallpaperAmbilightLiveFps(12))
        assertEquals(15, normalizeWallpaperAmbilightLiveFps(30))

        assertEquals(250L, wallpaperAmbilightSampleIntervalMs(4))
        assertEquals(125L, wallpaperAmbilightSampleIntervalMs(8))
        assertEquals(67L, wallpaperAmbilightSampleIntervalMs(15))
    }

    @Test
    fun vehicleSettingIdsAreRecognized() {
        assertTrue(isVehicleNewSettingId(NEW_SETTING_VEHICLE_GEARBOX_TYPE))
        assertTrue(isVehicleNewSettingId(NEW_SETTING_VEHICLE_CRUISE_TYPE))
        assertTrue(isVehicleNewSettingId(NEW_SETTING_VEHICLE_CCS_PULSE_OFF_MS))
        assertTrue(isVehicleNewSettingId(NEW_SETTING_VEHICLE_FUEL_PRICE))
        assertTrue(isVehicleNewSettingId(NEW_SETTING_VEHICLE_FUEL_TANK_CAPACITY))
        assertTrue(isVehicleNewSettingId(NEW_SETTING_VEHICLE_IGNORE_IDLE_FUEL))
        assertTrue(isVehicleNewSettingId(NEW_SETTING_VEHICLE_TIRE_LOW_TEMP_ALERT))
        assertFalse(isVehicleNewSettingId("unknown_vehicle_setting"))
    }

    @Test
    fun adasZoneSettingIdsAreRecognized() {
        assertTrue(isAdasZoneNewSettingId(NEW_SETTING_ADAS_ZONE_PANEL_VISIBLE))
        assertTrue(isAdasZoneNewSettingId(NEW_SETTING_ADAS_ZONE_SIDEBAR_WIDTH))
        assertTrue(isAdasZoneNewSettingId(NEW_SETTING_ADAS_ZONE_CAR_MODEL_VISIBLE))
        assertTrue(isAdasZoneNewSettingId(NEW_SETTING_ADAS_ZONE_CAR_MODEL_SCALE))
        assertTrue(isAdasZoneNewSettingId(NEW_SETTING_ADAS_ZONE_CAR_MODEL_DRIVE_SCALE))
        assertTrue(isAdasZoneNewSettingId(NEW_SETTING_ADAS_ZONE_CAMERA_SWITCH_MODE))
        assertTrue(isAdasZoneNewSettingId(NEW_SETTING_ADAS_ZONE_TRUNK_LONG_PRESS))
        assertTrue(isAdasZoneNewSettingId(NEW_SETTING_ADAS_ZONE_PDC_VISUAL_MODE))
        assertTrue(isAdasZoneNewSettingId(NEW_SETTING_ADAS_ZONE_BACKFLIP_ANIM))
        assertTrue(isAdasZoneNewSettingId(NEW_SETTING_ADAS_ZONE_SETTINGS_DOUBLE_TAP))
        assertTrue(isAdasZoneNewSettingId(NEW_SETTING_ADAS_ZONE_DRIVE_MODE_GLOW))
        assertTrue(isAdasZoneNewSettingId(NEW_SETTING_ADAS_ZONE_HEADLIGHT_BEAMS))
        assertTrue(isAdasZoneNewSettingId(NEW_SETTING_ADAS_ZONE_CRUISE_PRESET_0))
        assertTrue(isAdasZoneNewSettingId(NEW_SETTING_ADAS_ZONE_WEATHER_SNOW))
        assertTrue(isAdasZoneNewSettingId(NEW_SETTING_ADAS_ZONE_WEATHER_SNOW_BELOW_ZERO))
        assertTrue(isAdasZoneNewSettingId(NEW_SETTING_ADAS_ZONE_WEATHER_RAIN))
        assertTrue(isAdasZoneNewSettingId(NEW_SETTING_ADAS_ZONE_WEATHER_AUTO))
        assertTrue(isAdasZoneNewSettingId(NEW_SETTING_ADAS_ZONE_PANELS_SELECTOR))
        assertTrue(isAdasZoneNewSettingId(NEW_SETTING_ADAS_ZONE_PLAYER_PANEL))
        assertTrue(isAdasZoneNewSettingId(NEW_SETTING_ADAS_ZONE_SHOW_PLAYER_NAME))
        assertTrue(isAdasZoneNewSettingId(NEW_SETTING_ADAS_ZONE_MEDIA_TEXT_ANIM))
        assertTrue(isAdasZoneNewSettingId(NEW_SETTING_ADAS_ZONE_DISABLE_COVER_COLOR))
        assertTrue(isAdasZoneNewSettingId(NEW_SETTING_ADAS_ZONE_MEDIA_CARD_OPACITY))
        assertTrue(isAdasZoneNewSettingId(NEW_SETTING_ADAS_ZONE_MEDIA_CARD_HEIGHT_SCALE))
        assertTrue(isAdasZoneNewSettingId(NEW_SETTING_ADAS_ZONE_SMART_PANEL))
        assertTrue(isAdasZoneNewSettingId(NEW_SETTING_ADAS_ZONE_ACC_PRESETS_IN_QUICK_SETTINGS))
        assertTrue(isAdasZoneNewSettingId(NEW_SETTING_ADAS_ZONE_ACC_BY_SPEED_LIMIT))
        assertTrue(isAdasZoneNewSettingId(NEW_SETTING_ADAS_ZONE_ACC_SPEED_OFFSET))
        assertTrue(isAdasZoneNewSettingId(NEW_SETTING_ADAS_ZONE_CRUISE_ENGAGE_ACTION))
        assertTrue(isAdasZoneNewSettingId(NEW_SETTING_ADAS_ZONE_RESET_PANELS_LAYOUT))
        assertTrue(isAdasZoneNewSettingId(NEW_SETTING_ADAS_ZONE_TSR_SYSTEM))
        assertTrue(isAdasZoneNewSettingId(NEW_SETTING_ADAS_ZONE_COMPASS_WIDGET))
        assertTrue(isAdasZoneNewSettingId(NEW_SETTING_ADAS_ZONE_CLASSIC_SPEED_LIMIT_WIDGET))
        assertTrue(isAdasZoneNewSettingId(NEW_SETTING_ADAS_ZONE_SPEED_LIMIT_WARNING_SOUND))
        assertTrue(isAdasZoneNewSettingId(NEW_SETTING_ADAS_ZONE_MONJARO_STUB_INSTALL))
        assertTrue(isAdasZoneNewSettingId(NEW_SETTING_ADAS_ZONE_NAV_HIDE_WIDGETS_ON_SCREEN))
        assertTrue(isAdasZoneNewSettingId(NEW_SETTING_ADAS_ZONE_NAV_BG_ETA))
        assertTrue(isAdasZoneNewSettingId(NEW_SETTING_ADAS_ZONE_NAV_SPEED))
        assertTrue(isAdasZoneNewSettingId(NEW_SETTING_ADAS_ZONE_NAV_TRAFFIC_LIGHT))
        assertTrue(isAdasZoneNewSettingId(NEW_SETTING_ADAS_ZONE_NAV_TRAFFIC_LIGHT_SCALE))
        assertTrue(isAdasZoneNewSettingId(NEW_SETTING_ADAS_ZONE_NAV_BG_LANES_OR_TURN))
        assertTrue(isAdasZoneNewSettingId(NEW_SETTING_ADAS_ZONE_NAV_BG_LANES_OR_TURN_SCALE))
        assertTrue(isAdasZoneNewSettingId(NEW_SETTING_ADAS_ZONE_NAV_BG_MINIMAP))
        assertTrue(isAdasZoneNewSettingId(NEW_SETTING_ADAS_ZONE_NAV_BG_MINIMAP_TRANSPARENCY))
        assertTrue(isAdasZoneNewSettingId(NEW_SETTING_ADAS_ZONE_NAV_BG_MINIMAP_HEIGHT))
        assertTrue(isAdasZoneNewSettingId(NEW_SETTING_ADAS_ZONE_NAV_BG_MINIMAP_RESOLUTION))
        assertTrue(isAdasZoneNewSettingId(NEW_SETTING_ADAS_ZONE_NAV_BG_MINIMAP_FILTER_QUALITY))
        assertTrue(isAdasZoneNewSettingId(NEW_SETTING_ADAS_ZONE_NAV_BG_MINIMAP_3D))
        assertTrue(isAdasZoneNewSettingId(NEW_SETTING_ADAS_ZONE_NAV_BG_MINIMAP_AUTO_ZOOM))
        assertTrue(isAdasZoneNewSettingId(NEW_SETTING_ADAS_ZONE_NAV_BG_MINIMAP_HIDE_ON_ACC))
        assertTrue(isAdasZoneNewSettingId(NEW_SETTING_ADAS_ZONE_TIRE_PRESSURE_ONLY_LOW))
        assertTrue(isAdasZoneNewSettingId(NEW_SETTING_ADAS_ZONE_TIRE_PRESSURE_THRESHOLD))
        assertTrue(isAdasZoneNewSettingId(NEW_SETTING_ADAS_ZONE_TIRE_PRESSURE_ONLY_TOP_VIEW))
        assertTrue(isAdasZoneNewSettingId(NEW_SETTING_ADAS_ZONE_TIRE_PRESSURE_ALWAYS_IN_SETTINGS))
        assertTrue(isAdasZoneNewSettingId(NEW_SETTING_ADAS_ZONE_TIRE_PRESSURE_SHOW_TEMPERATURE))
        assertTrue(isAdasZoneNewSettingId(NEW_SETTING_ADAS_ZONE_TIRE_PRESSURE_SHOW_HUNDREDTHS))
        assertTrue(isAdasZoneNewSettingId(NEW_SETTING_ADAS_ZONE_TIRE_PRESSURE_BADGE_SHAPE))
        assertTrue(isAdasZoneNewSettingId(NEW_SETTING_ADAS_ZONE_TIRE_PRESSURE_INERTIA_ANIMATION))
        assertFalse(isAdasZoneNewSettingId("unknown_adas_zone_setting"))
    }

    @Test
    fun connectivitySettingIdsAreRecognized() {
        assertTrue(isConnectivityNewSettingId(NEW_SETTING_CONNECTIVITY_WIFI))
        assertTrue(isConnectivityNewSettingId(NEW_SETTING_CONNECTIVITY_BLUETOOTH))
        assertFalse(isConnectivityNewSettingId("unknown_connectivity_setting"))
    }

    @Test
    fun camerasSettingIdsAreRecognized() {
        assertTrue(isCamerasNewSettingId(NEW_SETTING_CAMERAS_STATUS))
        assertTrue(isCamerasNewSettingId(NEW_SETTING_CAMERAS_STOCK_AVM_ON_PARKING))
        assertTrue(isCamerasNewSettingId(NEW_SETTING_CAMERAS_REVERSE_CAMERAS))
        assertTrue(isCamerasNewSettingId(NEW_SETTING_CAMERAS_PDC_CAMERAS))
        assertTrue(isCamerasNewSettingId(NEW_SETTING_CAMERAS_AUTO_DISABLE_STOCK_AVM))
        assertTrue(isCamerasNewSettingId(NEW_SETTING_CAMERAS_AUTO_AVM_SPEEDS))
        assertTrue(isCamerasNewSettingId(NEW_SETTING_CAMERAS_RECORDER))
        assertTrue(isCamerasNewSettingId(NEW_SETTING_CAMERAS_RECORDER_AUTO_OFF))
        assertTrue(isCamerasNewSettingId(NEW_SETTING_CAMERAS_STOCK_AVM_MIN_SPEED))
        assertTrue(isCamerasNewSettingId(NEW_SETTING_CAMERAS_TURN_SIGNAL_CAMERAS))
        assertTrue(isCamerasNewSettingId(NEW_SETTING_CAMERAS_WINDOW_SHAPE))
        assertTrue(isCamerasNewSettingId(NEW_SETTING_CAMERAS_CORNER_SIZE))
        assertTrue(isCamerasNewSettingId(NEW_SETTING_CAMERAS_TURN_SIGNAL_LEFT_PRESET))
        assertTrue(isCamerasNewSettingId(NEW_SETTING_CAMERAS_TURN_SIGNAL_RIGHT_PRESET))
        assertTrue(isCamerasNewSettingId(NEW_SETTING_CAMERAS_LOW_SPEED_ENABLED))
        assertTrue(isCamerasNewSettingId(NEW_SETTING_CAMERAS_LOW_SPEED_THRESHOLD))
        assertTrue(isCamerasNewSettingId(NEW_SETTING_CAMERAS_LOW_SPEED_TRIGGER))
        assertTrue(isCamerasNewSettingId(NEW_SETTING_CAMERAS_LOW_SPEED_STEER_ANGLES))
        assertTrue(isCamerasNewSettingId(NEW_SETTING_CAMERAS_LOW_SPEED_WIDTH))
        assertTrue(isCamerasNewSettingId(NEW_SETTING_CAMERAS_LOW_SPEED_LEFT_PRESET))
        assertTrue(isCamerasNewSettingId(NEW_SETTING_CAMERAS_LOW_SPEED_RIGHT_PRESET))
        assertTrue(isCamerasNewSettingId(NEW_SETTING_CAMERAS_WIDGET_LR_LEFT_PRESET))
        assertTrue(isCamerasNewSettingId(NEW_SETTING_CAMERAS_WIDGET_LR_RIGHT_PRESET))
        assertTrue(isCamerasNewSettingId(NEW_SETTING_CAMERAS_WIDGET_UD_TOP_PRESET))
        assertTrue(isCamerasNewSettingId(NEW_SETTING_CAMERAS_WIDGET_UD_BOTTOM_PRESET))
        assertTrue(isCamerasNewSettingId(NEW_SETTING_CAMERAS_RESET_PRESETS))
        assertFalse(isCamerasNewSettingId("unknown_cameras_setting"))
    }

    @Test
    fun resolveInitialNewSettingsCategoryIdSelectsTopVisibleCategory() {
        assertEquals(
            "launcher",
            resolveInitialNewSettingsCategoryId(
                orderedCategoryIds = listOf("launcher", "favorites", "cameras"),
                serviceUnlocked = false,
            ),
        )
        assertEquals(
            "cameras",
            resolveInitialNewSettingsCategoryId(
                orderedCategoryIds = listOf(NEW_SETTINGS_CATEGORY_SERVICE_ID, "cameras", "favorites"),
                serviceUnlocked = false,
            ),
        )
        assertEquals(
            NEW_SETTINGS_CATEGORY_SERVICE_ID,
            resolveInitialNewSettingsCategoryId(
                orderedCategoryIds = listOf(NEW_SETTINGS_CATEGORY_SERVICE_ID, "cameras", "favorites"),
                serviceUnlocked = true,
            ),
        )
        assertEquals(
            NEW_SETTINGS_CATEGORY_FAVORITES_ID,
            resolveInitialNewSettingsCategoryId(
                orderedCategoryIds = emptyList(),
                serviceUnlocked = false,
            ),
        )
    }
}
