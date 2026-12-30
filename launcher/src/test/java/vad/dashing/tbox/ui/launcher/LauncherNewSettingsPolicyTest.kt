package vad.dashing.tbox.ui.launcher

import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mengbo.mbCan.defines.MBAudioSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import vad.dashing.dclwm.Protocol
import vad.dashing.tbox.BLUETOOTH_MEDIA_PACKAGE
import vad.dashing.tbox.HeadUnitCanMode
import vad.dashing.tbox.STOCK_RADIO_MEDIA_PACKAGE
import vad.dashing.tbox.SupportedMediaPlayer
import vad.dashing.tbox.canonicalMediaPlayerPackage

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
        val step1 = toggleNewSettingsFavoriteId(emptyList(), NEW_SETTING_LAUNCHER_WINDOW_MANAGER_MODE)
        assertEquals(listOf(NEW_SETTING_LAUNCHER_WINDOW_MANAGER_MODE), step1)

        val step2 = toggleNewSettingsFavoriteId(step1, "proto_launcher_home_toggle_1")
        assertEquals(listOf(NEW_SETTING_LAUNCHER_WINDOW_MANAGER_MODE, "proto_launcher_home_toggle_1"), step2)

        val step3 = toggleNewSettingsFavoriteId(step2, "proto_launcher_home_toggle_2")
        assertEquals(
            listOf(NEW_SETTING_LAUNCHER_WINDOW_MANAGER_MODE, "proto_launcher_home_toggle_1", "proto_launcher_home_toggle_2"),
            step3,
        )

        val removed = toggleNewSettingsFavoriteId(step3, "proto_launcher_home_toggle_1")
        assertEquals(listOf(NEW_SETTING_LAUNCHER_WINDOW_MANAGER_MODE, "proto_launcher_home_toggle_2"), removed)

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
            panelTransparencyPercent = FLOATING_PANEL_TRANSPARENCY_DEFAULT,
        )
        assertTrue(modernDefault.floatingUiEnabled)
        assertEquals(0.50f, modernDefault.panelSurfaceAlpha, 0.001f)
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
        assertTrue(isServiceNewSettingId(NEW_SETTING_SERVICE_EXP_ROAD_ANIMATION_FPS))
        assertTrue(isServiceNewSettingId(NEW_SETTING_SERVICE_EXP_APP_MANAGEMENT_ROOT_SVC))
        assertTrue(isServiceNewSettingId(NEW_SETTING_SERVICE_EXP_VD_MODE))
        assertTrue(isServiceNewSettingId(NEW_SETTING_SERVICE_EXP_PIN_3D_RENDER_CPU45))
        assertTrue(isServiceNewSettingId(NEW_SETTING_SERVICE_EXP_SAFE_MODE))
        assertTrue(isServiceNewSettingId(NEW_SETTING_SERVICE_EXP_WIPER_MAINT))
        assertTrue(isServiceNewSettingId(NEW_SETTING_SERVICE_SIM_ALL_INDICATORS))
        assertTrue(isServiceNewSettingId(NEW_SETTING_SERVICE_SIM_PDC_FRONT))
        assertTrue(isServiceNewSettingId(NEW_SETTING_SERVICE_SIM_RESET))
        assertFalse(isServiceNewSettingId("service_exp_floating_corners_gles"))
        assertFalse(isServiceNewSettingId("unknown_service_setting"))
    }

    @Test
    fun launcherSettingIdsAreRecognized() {
        assertFalse(isLauncherNewSettingId("launcher_new_settings_view"))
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
        assertTrue(isLauncherNewSettingId(NEW_SETTING_LAUNCHER_FLOATING_CORNERS_GLES))
        assertTrue(isLauncherNewSettingId(NEW_SETTING_LAUNCHER_PANEL_TRANSPARENCY_LIGHT))
        assertTrue(isLauncherNewSettingId(NEW_SETTING_LAUNCHER_CONTENT_SATURATION_LIGHT))
        assertTrue(isLauncherNewSettingId(NEW_SETTING_LAUNCHER_PANEL_TRANSPARENCY_DARK))
        assertTrue(isLauncherNewSettingId(NEW_SETTING_LAUNCHER_CONTENT_SATURATION_DARK))
        assertTrue(isLauncherNewSettingId(NEW_SETTING_LAUNCHER_WALLPAPER_ANIMATE_LIVE))
        assertTrue(isLauncherNewSettingId(NEW_SETTING_LAUNCHER_DARK_THEME))
        assertTrue(isLauncherNewSettingId(NEW_SETTING_LAUNCHER_AUTO_THEME_SYSTEM))
        assertTrue(isLauncherNewSettingId(NEW_SETTING_LAUNCHER_AUTO_THEME_SOLAR))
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
        assertTrue(isVehicleNewSettingId(NEW_SETTING_VEHICLE_HU_ANDROID_VERSION))
        assertTrue(isVehicleNewSettingId(NEW_SETTING_VEHICLE_FUEL_PRICE))
        assertTrue(isVehicleNewSettingId(NEW_SETTING_VEHICLE_FUEL_TANK_CAPACITY))
        assertTrue(isVehicleNewSettingId(NEW_SETTING_VEHICLE_IGNORE_IDLE_FUEL))
        assertTrue(isVehicleNewSettingId(NEW_SETTING_VEHICLE_TIRE_LOW_TEMP_ALERT))
        assertTrue(isVehicleNewSettingId(NEW_SETTING_VEHICLE_AUDIO_MEDIA_VOLUME))
        assertTrue(isVehicleNewSettingId(NEW_SETTING_VEHICLE_AUDIO_VOLUME_SPEED))
        assertTrue(isVehicleNewSettingId(NEW_SETTING_VEHICLE_CHASSIS_EPS_MODE))
        assertTrue(isVehicleNewSettingId(NEW_SETTING_VEHICLE_ADAS_FCW))
        assertTrue(isVehicleNewSettingId(NEW_SETTING_VEHICLE_LOCKS_AUTO_UNLOCK))
        assertTrue(isVehicleNewSettingId(NEW_SETTING_VEHICLE_LIGHTS_HEADLIGHT_MODE))
        assertTrue(isVehicleNewSettingId(NEW_SETTING_VEHICLE_AMBIENT_MODE))
        assertTrue(isVehicleNewSettingId(NEW_SETTING_VEHICLE_AMBIENT_DRIVE_LINK))
        assertTrue(isVehicleNewSettingId(NEW_SETTING_VEHICLE_WIPERS_MIRROR_AUTOFOLD))
        assertTrue(isVehicleNewSettingId(NEW_SETTING_VEHICLE_WINDOWS_SUNROOF))
        assertTrue(isVehicleNewSettingId(NEW_SETTING_VEHICLE_CLIMATE_CUSTOM_MODE))
        assertTrue(isVehicleNewSettingId(NEW_SETTING_VEHICLE_SCREENS_HU_BRIGHTNESS))
        assertTrue(carSettingsFavoritesNeedPlatformAudio(listOf(NEW_SETTING_VEHICLE_AUDIO_MEDIA_VOLUME)))
        assertFalse(carSettingsFavoritesNeedPlatformAudio(listOf(NEW_SETTING_VEHICLE_CHASSIS_EPS_MODE)))
        assertTrue(carSettingsFavoritesNeedHuScreens(listOf(NEW_SETTING_VEHICLE_SCREENS_HU_THEME)))
        assertFalse(carSettingsFavoritesNeedHuScreens(listOf(NEW_SETTING_VEHICLE_SCREENS_HUD_SWITCH)))
        assertTrue(carSettingsFavoritesNeedCan(listOf(NEW_SETTING_VEHICLE_CHASSIS_EPS_MODE)))
        assertFalse(carSettingsFavoritesNeedCan(listOf(NEW_SETTING_VEHICLE_AUDIO_MEDIA_VOLUME)))
        assertTrue(carSettingsAllVehicleMbCanSignals().isNotEmpty())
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
        assertTrue(isAdasZoneNewSettingId(NEW_SETTING_ADAS_ZONE_TRUNK_REQUIRE_PARK))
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
        assertTrue(isAdasZoneNewSettingId(NEW_SETTING_ADAS_ZONE_MEDIA_AUTOPLAY_ON_START))
        assertTrue(isAdasZoneNewSettingId(NEW_SETTING_ADAS_ZONE_MEDIA_AUTOPLAY_AFTER_ENGINE_START))
        assertTrue(isAdasZoneNewSettingId(NEW_SETTING_ADAS_ZONE_MEDIA_RADIO_SWITCH_STATION_ON_START))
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
        assertTrue(isAdasZoneNewSettingId(NEW_SETTING_ADAS_ZONE_COMPASS_TEXT_SCALE))
        assertTrue(isAdasZoneNewSettingId(NEW_SETTING_ADAS_ZONE_CLASSIC_SPEED_LIMIT_WIDGET))
        assertTrue(isAdasZoneNewSettingId(NEW_SETTING_ADAS_ZONE_SPEED_LIMIT_WARNING_SOUND))
        assertTrue(isAdasZoneNewSettingId(NEW_SETTING_ADAS_ZONE_SPEED_LIMIT_WARNING_SOUND_OFFSET))
        assertTrue(isAdasZoneNewSettingId(NEW_SETTING_ADAS_ZONE_SPEED_LIMIT_WARNING_SOUND_CHANNEL))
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
        assertTrue(isCamerasNewSettingId(NEW_SETTING_CAMERAS_REVERSE_REAR_ONLY))
        assertTrue(isCamerasNewSettingId(NEW_SETTING_CAMERAS_PDC_CAMERAS))
        assertTrue(isCamerasNewSettingId(NEW_SETTING_CAMERAS_AUTO_DISABLE_STOCK_AVM))
        assertTrue(isCamerasNewSettingId(NEW_SETTING_CAMERAS_AUTO_AVM_SPEEDS))
        assertTrue(isCamerasNewSettingId(NEW_SETTING_CAMERAS_RECORDER))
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

    @Test
    fun resolveInitialNewSettingsSelectionRestoresSavedCategoryAndTabWithFallbacks() {
        val categories = mapOf(
            "favorites" to NewSettingsCategory(id = "favorites", titleRes = 1),
            "adas_zone" to NewSettingsCategory(
                id = "adas_zone",
                titleRes = 2,
                subcategories = listOf(
                    NewSettingsSubcategory("general", 10, 11),
                    NewSettingsSubcategory("panels", 12, 13),
                    NewSettingsSubcategory("widgets", 14, 15),
                ),
            ),
            NEW_SETTINGS_CATEGORY_SERVICE_ID to NewSettingsCategory(
                id = NEW_SETTINGS_CATEGORY_SERVICE_ID,
                titleRes = 3,
                subcategories = listOf(
                    NewSettingsSubcategory(NEW_SETTINGS_SUBCATEGORY_SERVICE_EXPERIMENTAL_ID, 20, 21),
                    NewSettingsSubcategory(NEW_SETTINGS_SUBCATEGORY_SERVICE_SIMULATION_ID, 22, 23),
                    NewSettingsSubcategory(NEW_SETTINGS_SUBCATEGORY_SERVICE_LEGACY_ID, 24, 25),
                ),
            ),
        )
        val order = listOf("favorites", "adas_zone", NEW_SETTINGS_CATEGORY_SERVICE_ID)

        assertEquals(
            NewSettingsInitialSelection(categoryId = "adas_zone", tabIndex = 2),
            resolveInitialNewSettingsSelection(
                savedCategoryId = "adas_zone",
                savedSubcategoryId = "widgets",
                orderedCategoryIds = order,
                categoriesById = categories,
                serviceUnlocked = false,
            ),
        )

        // Unknown subcategory falls back to tab 0 inside the remembered category
        assertEquals(
            NewSettingsInitialSelection(categoryId = "adas_zone", tabIndex = 0),
            resolveInitialNewSettingsSelection(
                savedCategoryId = "adas_zone",
                savedSubcategoryId = "non_existent",
                orderedCategoryIds = order,
                categoriesById = categories,
                serviceUnlocked = false,
            ),
        )

        // Locked service category falls back to the top visible category
        assertEquals(
            NewSettingsInitialSelection(categoryId = "favorites", tabIndex = 0),
            resolveInitialNewSettingsSelection(
                savedCategoryId = NEW_SETTINGS_CATEGORY_SERVICE_ID,
                savedSubcategoryId = NEW_SETTINGS_SUBCATEGORY_SERVICE_LEGACY_ID,
                orderedCategoryIds = order,
                categoriesById = categories,
                serviceUnlocked = false,
            ),
        )

        // Unlocked service category restores both category and tab (including Legacy settings)
        assertEquals(
            NewSettingsInitialSelection(categoryId = NEW_SETTINGS_CATEGORY_SERVICE_ID, tabIndex = 2),
            resolveInitialNewSettingsSelection(
                savedCategoryId = NEW_SETTINGS_CATEGORY_SERVICE_ID,
                savedSubcategoryId = NEW_SETTINGS_SUBCATEGORY_SERVICE_LEGACY_ID,
                orderedCategoryIds = order,
                categoriesById = categories,
                serviceUnlocked = true,
            ),
        )
    }

    @Test
    fun selectClassicSavedTargetDetectsVisibleSingleSplitAndIgnoresMinimizedOrVdStacks() {
        val ownPkg = "ras.dashing.tbox.launcher"

        // Empty / parked off-screen / invisible / non-default-display stacks -> null
        assertNull(
            selectClassicSavedTarget(
                visibleStacks = listOf(
                    ClassicVisibleStackInfo(ownPkg, null, 1, ClassicWindowRect(0, 0, 1920, 1080), true, 5),
                    ClassicVisibleStackInfo(
                        "ru.yandex.yandexnavi",
                        null,
                        5,
                        ClassicWindowRect(Protocol.OFF_LEFT, Protocol.OFF_TOP, 2200, 2200),
                        true,
                        4,
                    ),
                    ClassicVisibleStackInfo(
                        "com.vk.vkvideo",
                        null,
                        5,
                        ClassicWindowRect(550, 51, 1920, 998),
                        false,
                        3,
                    ),
                    ClassicVisibleStackInfo(
                        "com.spotify.music",
                        null,
                        1,
                        ClassicWindowRect(0, 0, 1400, 900),
                        true,
                        6,
                        displayId = 2,
                    ),
                ),
                ownPackage = ownPkg,
            ),
        )

        // Single embedded app preserves exact bounds
        val embeddedBounds = ClassicWindowRect(550, 51, 1920, 998)
        assertEquals(
            ClassicSavedTarget.Single(
                packageName = "ru.yandex.yandexnavi",
                launchKind = ClassicSingleLaunchKind.EMBEDDED,
                bounds = embeddedBounds,
            ),
            selectClassicSavedTarget(
                visibleStacks = listOf(
                    ClassicVisibleStackInfo("ru.yandex.yandexnavi", null, 5, embeddedBounds, true, 4),
                    ClassicVisibleStackInfo(
                        "com.vk.vkvideo",
                        null,
                        5,
                        ClassicWindowRect(Protocol.OFF_LEFT, Protocol.OFF_TOP, 2200, 2200),
                        true,
                        3,
                    ),
                ),
                ownPackage = ownPkg,
            ),
        )

        // Full-width freeform app
        assertEquals(
            ClassicSavedTarget.Single(
                packageName = "com.vk.vkvideo",
                launchKind = ClassicSingleLaunchKind.FULL_WIDTH,
                bounds = null,
            ),
            selectClassicSavedTarget(
                visibleStacks = listOf(
                    ClassicVisibleStackInfo(
                        "com.vk.vkvideo",
                        null,
                        5,
                        ClassicWindowRect(0, 51, 1920, 998),
                        true,
                        5,
                    ),
                ),
                ownPackage = ownPkg,
            ),
        )

        // Fullscreen app
        assertEquals(
            ClassicSavedTarget.Single(
                packageName = "com.mxtech.videoplayer.ad",
                launchKind = ClassicSingleLaunchKind.FULLSCREEN,
                bounds = null,
            ),
            selectClassicSavedTarget(
                visibleStacks = listOf(
                    ClassicVisibleStackInfo(
                        "com.mxtech.videoplayer.ad",
                        null,
                        1,
                        ClassicWindowRect(0, 0, 1920, 1080),
                        true,
                        5,
                    ),
                ),
                ownPackage = ownPkg,
            ),
        )

        // Two side-by-side visible stacks -> Split with measured ratio
        val splitResult = selectClassicSavedTarget(
            visibleStacks = listOf(
                ClassicVisibleStackInfo(
                    "com.vk.vkvideo",
                    null,
                    5,
                    ClassicWindowRect(1235, 51, 1920, 998),
                    true,
                    6,
                ),
                ClassicVisibleStackInfo(
                    "ru.yandex.yandexnavi",
                    null,
                    5,
                    ClassicWindowRect(550, 51, 1235, 998),
                    true,
                    5,
                ),
            ),
            ownPackage = ownPkg,
        ) as ClassicSavedTarget.Split
        assertEquals("ru.yandex.yandexnavi", splitResult.leftPackage)
        assertEquals("com.vk.vkvideo", splitResult.rightPackage)
        assertEquals(0.5f, splitResult.leftRatio, 0.01f)

        // Fallback to tracked fullscreen app when stack list is unavailable while home is covered
        assertEquals(
            ClassicSavedTarget.Single(
                packageName = "com.example.fullscreen",
                launchKind = ClassicSingleLaunchKind.FULLSCREEN,
                bounds = null,
            ),
            selectClassicSavedTarget(
                visibleStacks = emptyList(),
                ownPackage = ownPkg,
                trackedActiveApp = ForeignAppTask(42, "com.example.fullscreen", null),
                trackedLaunchMode = LauncherAppLaunchMode.FULLSCREEN,
                trackedIsFullscreen = true,
                homeIsResumed = false,
            ),
        )
    }

    @Test
    fun mediaAutoplayEligibilityAndPlayerResolutionWorkAsExpected() {
        assertEquals(BLUETOOTH_MEDIA_PACKAGE, canonicalMediaPlayerPackage("com.android.bluetooth"))
        assertEquals(STOCK_RADIO_MEDIA_PACKAGE, canonicalMediaPlayerPackage("mbcan.stock.radio"))
        assertEquals(SupportedMediaPlayer.BLUETOOTH_PHONE, SupportedMediaPlayer.fromPackage(BLUETOOTH_MEDIA_PACKAGE))
        assertEquals(SupportedMediaPlayer.STOCK_RADIO, SupportedMediaPlayer.fromPackage(STOCK_RADIO_MEDIA_PACKAGE))

        assertTrue(
            isStartupAutoplayEligible(
                safeModeActive = false,
                miniPlayerVisible = true,
                autoplayEnabled = true,
                headUnitCanMode = HeadUnitCanMode.Android9MbCan,
            ),
        )
        assertFalse(
            isStartupAutoplayEligible(
                safeModeActive = true,
                miniPlayerVisible = true,
                autoplayEnabled = true,
                headUnitCanMode = HeadUnitCanMode.Android9MbCan,
            ),
        )
        assertFalse(
            isStartupAutoplayEligible(
                safeModeActive = false,
                miniPlayerVisible = false,
                autoplayEnabled = true,
                headUnitCanMode = HeadUnitCanMode.Android9MbCan,
            ),
        )
        assertFalse(
            isStartupAutoplayEligible(
                safeModeActive = false,
                miniPlayerVisible = true,
                autoplayEnabled = false,
                headUnitCanMode = HeadUnitCanMode.Android9MbCan,
            ),
        )
        assertFalse(
            isStartupAutoplayEligible(
                safeModeActive = false,
                miniPlayerVisible = true,
                autoplayEnabled = true,
                headUnitCanMode = HeadUnitCanMode.Android10Vhal,
            ),
        )
        // The built-in media widget has its own startup autoplay switch: it works
        // even when the ADAS player panel (and its autoplay switch) is disabled.
        assertTrue(
            isStartupAutoplayEligible(
                safeModeActive = false,
                miniPlayerVisible = false,
                autoplayEnabled = false,
                headUnitCanMode = HeadUnitCanMode.Android9MbCan,
                mediaWidgetAutoplayEnabled = true,
            ),
        )
        assertFalse(
            isStartupAutoplayEligible(
                safeModeActive = true,
                miniPlayerVisible = true,
                autoplayEnabled = false,
                headUnitCanMode = HeadUnitCanMode.Android9MbCan,
                mediaWidgetAutoplayEnabled = true,
            ),
        )
        assertFalse(
            isStartupAutoplayEligible(
                safeModeActive = false,
                miniPlayerVisible = false,
                autoplayEnabled = false,
                headUnitCanMode = HeadUnitCanMode.Android10Vhal,
                mediaWidgetAutoplayEnabled = true,
            ),
        )

        assertEquals(
            STOCK_RADIO_MEDIA_PACKAGE,
            resolveSelectedWidgetPlayerPackage(
                defaultMediaPackage = STOCK_RADIO_MEDIA_PACKAGE,
                selectedMediaPackages = setOf(BLUETOOTH_MEDIA_PACKAGE, STOCK_RADIO_MEDIA_PACKAGE),
            ),
        )
        assertEquals(
            BLUETOOTH_MEDIA_PACKAGE,
            resolveSelectedWidgetPlayerPackage(
                defaultMediaPackage = "ru.yandex.music",
                selectedMediaPackages = setOf(BLUETOOTH_MEDIA_PACKAGE),
            ),
        )
    }

    @Test
    fun stockRadioPlayingRequiresAndroid9MbCanStockRadioPackageAndRadioAudioSource() {
        assertTrue(
            isStockRadioPlaying(
                headUnitCanMode = HeadUnitCanMode.Android9MbCan,
                activePackage = STOCK_RADIO_MEDIA_PACKAGE,
                audioSource = MBAudioSource.eAUDIO_SOURCE_RADIO.value,
            ),
        )
        assertFalse(
            isStockRadioPlaying(
                headUnitCanMode = HeadUnitCanMode.Android9MbCan,
                activePackage = STOCK_RADIO_MEDIA_PACKAGE,
                audioSource = MBAudioSource.eAUDIO_SOURCE_MEDIA.value,
            ),
        )
        assertFalse(
            isStockRadioPlaying(
                headUnitCanMode = HeadUnitCanMode.Android9MbCan,
                activePackage = STOCK_RADIO_MEDIA_PACKAGE,
                audioSource = null,
            ),
        )
        assertFalse(
            isStockRadioPlaying(
                headUnitCanMode = HeadUnitCanMode.Android9MbCan,
                activePackage = BLUETOOTH_MEDIA_PACKAGE,
                audioSource = MBAudioSource.eAUDIO_SOURCE_RADIO.value,
            ),
        )
        assertFalse(
            isStockRadioPlaying(
                headUnitCanMode = HeadUnitCanMode.Android10Vhal,
                activePackage = STOCK_RADIO_MEDIA_PACKAGE,
                audioSource = MBAudioSource.eAUDIO_SOURCE_RADIO.value,
            ),
        )
    }

    @Test
    fun miniPlayerClickOpensRadioAppWhenRadioIconIsDisplayed() {
        assertEquals(
            MiniPlayerClickAction.OPEN_PICKER,
            resolveMiniPlayerClickAction(activePackage = "", radioPlaying = false),
        )
        assertEquals(
            MiniPlayerClickAction.SWITCH_TO_RADIO,
            resolveMiniPlayerClickAction(activePackage = STOCK_RADIO_MEDIA_PACKAGE, radioPlaying = false),
        )
        assertEquals(
            MiniPlayerClickAction.OPEN_RADIO_APP,
            resolveMiniPlayerClickAction(activePackage = STOCK_RADIO_MEDIA_PACKAGE, radioPlaying = true),
        )
        assertEquals(
            MiniPlayerClickAction.PLAY_PAUSE,
            resolveMiniPlayerClickAction(activePackage = BLUETOOTH_MEDIA_PACKAGE, radioPlaying = false),
        )
    }

    @Test
    fun radioMiniPlayerExpandsWithTransportControlsAndMapsSeekAndPauseCommands() {
        assertFalse(
            shouldShowExpandedMiniPlayer(
                stockRadioSelected = true,
                radioSessionExpanded = false,
                radioPlaying = false,
                title = "",
                isPlaying = false,
                hasAlbumArt = false,
            ),
        )
        assertTrue(
            shouldShowExpandedMiniPlayer(
                stockRadioSelected = true,
                radioSessionExpanded = false,
                radioPlaying = true,
                title = "",
                isPlaying = false,
                hasAlbumArt = false,
            ),
        )
        assertTrue(
            shouldShowExpandedMiniPlayer(
                stockRadioSelected = true,
                radioSessionExpanded = true,
                radioPlaying = false,
                title = "",
                isPlaying = false,
                hasAlbumArt = false,
            ),
        )
        assertFalse(
            shouldShowExpandedMiniPlayer(
                stockRadioSelected = false,
                radioSessionExpanded = true,
                radioPlaying = false,
                title = "",
                isPlaying = false,
                hasAlbumArt = false,
            ),
        )
        assertEquals(vad.dashing.tbox.mbcan.MbCanKnownRadioCmdType.SEEK_UP, radioSeekCommand(forward = true))
        assertEquals(vad.dashing.tbox.mbcan.MbCanKnownRadioCmdType.SEEK_DOWN, radioSeekCommand(forward = false))
        assertEquals(MBAudioSource.eAUDIO_SOURCE_MEDIA.value, radioPauseTargetAudioSource())
        assertTrue(
            shouldSwitchRadioStationOnStart(
                switchStationOnStart = true,
                headUnitCanMode = HeadUnitCanMode.Android9MbCan,
            ),
        )
        assertFalse(
            shouldSwitchRadioStationOnStart(
                switchStationOnStart = false,
                headUnitCanMode = HeadUnitCanMode.Android9MbCan,
            ),
        )
        assertFalse(
            shouldSwitchRadioStationOnStart(
                switchStationOnStart = true,
                headUnitCanMode = HeadUnitCanMode.Android10Vhal,
            ),
        )
        assertTrue(
            shouldSwitchRadioStationOnStart(
                switchStationOnStart = false,
                headUnitCanMode = HeadUnitCanMode.Android9MbCan,
                mediaWidgetSwitchStationOnStart = true,
            ),
        )
        assertFalse(
            shouldSwitchRadioStationOnStart(
                switchStationOnStart = false,
                headUnitCanMode = HeadUnitCanMode.Android10Vhal,
                mediaWidgetSwitchStationOnStart = true,
            ),
        )
        assertTrue(
            shouldSwitchRadioStationOnStartup(
                headUnitCanMode = HeadUnitCanMode.Android9MbCan,
                adasAutoplayActive = false,
                adasSwitchStationOnStart = false,
                widgetAutoplayActive = true,
                widgetSwitchStationOnStart = true,
            ),
        )
        assertFalse(
            shouldSwitchRadioStationOnStartup(
                headUnitCanMode = HeadUnitCanMode.Android9MbCan,
                adasAutoplayActive = true,
                adasSwitchStationOnStart = false,
                widgetAutoplayActive = false,
                widgetSwitchStationOnStart = true,
            ),
        )
        assertTrue(
            shouldSwitchRadioStationOnStartup(
                headUnitCanMode = HeadUnitCanMode.Android9MbCan,
                adasAutoplayActive = true,
                adasSwitchStationOnStart = true,
                widgetAutoplayActive = false,
                widgetSwitchStationOnStart = false,
            ),
        )
        assertFalse(
            shouldSwitchRadioStationOnStartup(
                headUnitCanMode = HeadUnitCanMode.Android10Vhal,
                adasAutoplayActive = true,
                adasSwitchStationOnStart = true,
                widgetAutoplayActive = true,
                widgetSwitchStationOnStart = true,
            ),
        )
    }

    @Test
    fun scopedMediaPlayerSelectionAndStartupAutoplayPlanStayIndependent() {
        assertEquals(
            "ru.yandex.music",
            resolveScopedDefaultMediaPackage(
                scopedStoredDefault = "ru.yandex.music",
                legacyDefault = STOCK_RADIO_MEDIA_PACKAGE,
            ),
        )
        assertEquals(
            STOCK_RADIO_MEDIA_PACKAGE,
            resolveScopedDefaultMediaPackage(
                scopedStoredDefault = " ",
                legacyDefault = STOCK_RADIO_MEDIA_PACKAGE,
            ),
        )
        assertEquals(
            LauncherAppConfigStore.DEFAULT_MEDIA_PACKAGE,
            resolveScopedDefaultMediaPackage(
                scopedStoredDefault = null,
                legacyDefault = "",
            ),
        )

        assertEquals(
            setOf("com.maxmpz.audioplayer"),
            resolveScopedSelectedMediaPackages(
                scopedStored = setOf("com.maxmpz.audioplayer", ""),
                legacyStored = setOf(STOCK_RADIO_MEDIA_PACKAGE),
                resolvedDefault = "com.maxmpz.audioplayer",
            ),
        )
        assertEquals(
            setOf(STOCK_RADIO_MEDIA_PACKAGE),
            resolveScopedSelectedMediaPackages(
                scopedStored = emptySet(),
                legacyStored = setOf(STOCK_RADIO_MEDIA_PACKAGE),
                resolvedDefault = BLUETOOTH_MEDIA_PACKAGE,
            ),
        )
        assertEquals(
            setOf(BLUETOOTH_MEDIA_PACKAGE),
            resolveScopedSelectedMediaPackages(
                scopedStored = null,
                legacyStored = null,
                resolvedDefault = BLUETOOTH_MEDIA_PACKAGE,
            ),
        )

        // Only desktop widget autoplay active -> targets desktop widget player and its radio flag.
        val widgetOnly = resolveStartupAutoplayPlan(
            headUnitCanMode = HeadUnitCanMode.Android9MbCan,
            adasAutoplayActive = false,
            adasDefaultPackage = "ru.yandex.music",
            adasSelectedPackages = setOf("ru.yandex.music"),
            adasSwitchStationOnStart = false,
            widgetAutoplayActive = true,
            widgetDefaultPackage = STOCK_RADIO_MEDIA_PACKAGE,
            widgetSelectedPackages = setOf(STOCK_RADIO_MEDIA_PACKAGE),
            widgetSwitchStationOnStart = true,
        )
        assertEquals(
            StartupAutoplayPlan(
                scope = MediaPlayerConfigScope.DESKTOP_WIDGET,
                targetPackage = STOCK_RADIO_MEDIA_PACKAGE,
                switchRadioStationOnStart = true,
            ),
            widgetOnly,
        )

        // Both active with different players -> ADAS wins and widget's radio flag does not apply.
        val bothDifferent = resolveStartupAutoplayPlan(
            headUnitCanMode = HeadUnitCanMode.Android9MbCan,
            adasAutoplayActive = true,
            adasDefaultPackage = STOCK_RADIO_MEDIA_PACKAGE,
            adasSelectedPackages = setOf(STOCK_RADIO_MEDIA_PACKAGE),
            adasSwitchStationOnStart = false,
            widgetAutoplayActive = true,
            widgetDefaultPackage = BLUETOOTH_MEDIA_PACKAGE,
            widgetSelectedPackages = setOf(BLUETOOTH_MEDIA_PACKAGE),
            widgetSwitchStationOnStart = true,
        )
        assertEquals(
            StartupAutoplayPlan(
                scope = MediaPlayerConfigScope.ADAS,
                targetPackage = STOCK_RADIO_MEDIA_PACKAGE,
                switchRadioStationOnStart = false,
            ),
            bothDifferent,
        )

        // Both active with the same radio player -> either radio switch flag applies.
        val bothSameRadio = resolveStartupAutoplayPlan(
            headUnitCanMode = HeadUnitCanMode.Android9MbCan,
            adasAutoplayActive = true,
            adasDefaultPackage = STOCK_RADIO_MEDIA_PACKAGE,
            adasSelectedPackages = setOf(STOCK_RADIO_MEDIA_PACKAGE),
            adasSwitchStationOnStart = false,
            widgetAutoplayActive = true,
            widgetDefaultPackage = STOCK_RADIO_MEDIA_PACKAGE,
            widgetSelectedPackages = setOf(STOCK_RADIO_MEDIA_PACKAGE),
            widgetSwitchStationOnStart = true,
        )
        assertEquals(
            StartupAutoplayPlan(
                scope = MediaPlayerConfigScope.ADAS,
                targetPackage = STOCK_RADIO_MEDIA_PACKAGE,
                switchRadioStationOnStart = true,
            ),
            bothSameRadio,
        )

        // Neither active -> null plan.
        assertEquals(
            null,
            resolveStartupAutoplayPlan(
                headUnitCanMode = HeadUnitCanMode.Android9MbCan,
                adasAutoplayActive = false,
                adasDefaultPackage = STOCK_RADIO_MEDIA_PACKAGE,
                adasSelectedPackages = setOf(STOCK_RADIO_MEDIA_PACKAGE),
                adasSwitchStationOnStart = true,
                widgetAutoplayActive = false,
                widgetDefaultPackage = BLUETOOTH_MEDIA_PACKAGE,
                widgetSelectedPackages = setOf(BLUETOOTH_MEDIA_PACKAGE),
                widgetSwitchStationOnStart = true,
            ),
        )
    }

    @Test
    fun mediaAutoplayAfterEngineStartPolicyAndGateWorkAsExpected() {
        assertFalse(
            shouldAutoplayAfterEngineStartOnStartup(
                adasAutoplayActive = false,
                adasAfterEngineStart = true,
                widgetAutoplayActive = false,
                widgetAfterEngineStart = true,
            ),
        )
        assertTrue(
            shouldAutoplayAfterEngineStartOnStartup(
                adasAutoplayActive = true,
                adasAfterEngineStart = true,
                widgetAutoplayActive = false,
                widgetAfterEngineStart = false,
            ),
        )
        assertTrue(
            shouldAutoplayAfterEngineStartOnStartup(
                adasAutoplayActive = false,
                adasAfterEngineStart = false,
                widgetAutoplayActive = true,
                widgetAfterEngineStart = true,
            ),
        )
        assertFalse(
            shouldAutoplayAfterEngineStartOnStartup(
                adasAutoplayActive = true,
                adasAfterEngineStart = false,
                widgetAutoplayActive = false,
                widgetAfterEngineStart = true,
            ),
        )

        // Engine already running on launcher ready -> wait 3 seconds after ready.
        val runningGate = StartupAutoplayEngineGate()
        assertEquals(
            StartupAutoplayEngineGateAction.WAIT_STARTUP_DELAY,
            runningGate.evaluate(rpm = 850f, elapsedSinceReadyMs = 0L),
        )
        assertFalse(runningGate.startedWithEngineOff)
        assertEquals(
            StartupAutoplayEngineGateAction.WAIT_STARTUP_DELAY,
            runningGate.evaluate(rpm = 850f, elapsedSinceReadyMs = 2_999L),
        )
        assertEquals(
            StartupAutoplayEngineGateAction.PLAY_NOW,
            runningGate.evaluate(rpm = 850f, elapsedSinceReadyMs = 3_000L),
        )

        // Engine off on launcher ready (rpm <= 100) -> wait until rpm > 100, then play immediately.
        val offGate = StartupAutoplayEngineGate()
        assertEquals(
            StartupAutoplayEngineGateAction.WAIT_ENGINE_START,
            offGate.evaluate(rpm = 0f, elapsedSinceReadyMs = 0L),
        )
        assertTrue(offGate.startedWithEngineOff)
        assertEquals(
            StartupAutoplayEngineGateAction.WAIT_ENGINE_START,
            offGate.evaluate(rpm = 100f, elapsedSinceReadyMs = 10_000L),
        )
        assertEquals(
            StartupAutoplayEngineGateAction.PLAY_NOW,
            offGate.evaluate(rpm = 101f, elapsedSinceReadyMs = 10_500L),
        )

        // Initial RPM missing/invalid -> waits for first valid sample.
        val lateRpmGate = StartupAutoplayEngineGate()
        assertEquals(
            StartupAutoplayEngineGateAction.WAIT_INITIAL_RPM,
            lateRpmGate.evaluate(rpm = null, elapsedSinceReadyMs = 500L),
        )
        assertEquals(
            StartupAutoplayEngineGateAction.WAIT_INITIAL_RPM,
            lateRpmGate.evaluate(rpm = Float.NaN, elapsedSinceReadyMs = 1_000L),
        )
        assertEquals(
            StartupAutoplayEngineGateAction.WAIT_INITIAL_RPM,
            lateRpmGate.evaluate(rpm = -5f, elapsedSinceReadyMs = 1_200L),
        )
        assertEquals(
            StartupAutoplayEngineGateAction.WAIT_STARTUP_DELAY,
            lateRpmGate.evaluate(rpm = 750f, elapsedSinceReadyMs = 1_500L),
        )
        assertFalse(lateRpmGate.startedWithEngineOff)

        // Late valid RPM > 100 arriving after 3s -> play immediately.
        val veryLateRunningGate = StartupAutoplayEngineGate()
        assertEquals(
            StartupAutoplayEngineGateAction.PLAY_NOW,
            veryLateRunningGate.evaluate(rpm = 900f, elapsedSinceReadyMs = 4_000L),
        )
        assertFalse(veryLateRunningGate.startedWithEngineOff)
    }

    @Test
    fun otherPlayerPlaybackStartStopsRadioOnlyOnNewPlayTransitions() {
        assertTrue(vad.dashing.tbox.isStockRadioControllerPackage(STOCK_RADIO_MEDIA_PACKAGE))
        assertTrue(vad.dashing.tbox.isStockRadioControllerPackage("com.wt.multimedia.local"))
        assertFalse(vad.dashing.tbox.isStockRadioControllerPackage("ru.yandex.music"))

        assertFalse(
            vad.dashing.tbox.shouldStopRadioOnSessionStates(
                previousPlayingByPackage = emptyMap(),
                currentPlayingByPackage = mapOf("ru.yandex.music" to true),
                notifyOnStart = false,
            ),
        )
        assertTrue(
            vad.dashing.tbox.shouldStopRadioOnSessionStates(
                previousPlayingByPackage = mapOf("ru.yandex.music" to false),
                currentPlayingByPackage = mapOf("ru.yandex.music" to true),
                notifyOnStart = true,
            ),
        )
        assertTrue(
            vad.dashing.tbox.shouldStopRadioOnSessionStates(
                previousPlayingByPackage = emptyMap(),
                currentPlayingByPackage = mapOf(BLUETOOTH_MEDIA_PACKAGE to true),
                notifyOnStart = true,
            ),
        )
        assertFalse(
            vad.dashing.tbox.shouldStopRadioOnSessionStates(
                previousPlayingByPackage = mapOf("ru.yandex.music" to true),
                currentPlayingByPackage = mapOf("ru.yandex.music" to true),
                notifyOnStart = true,
            ),
        )
        assertFalse(
            vad.dashing.tbox.shouldStopRadioOnSessionStates(
                previousPlayingByPackage = emptyMap(),
                currentPlayingByPackage = mapOf("com.wt.multimedia.local" to true),
                notifyOnStart = true,
            ),
        )
        assertEquals(
            listOf("ru.yandex.mobile.fmradio"),
            vad.dashing.tbox.findPackagesStartingPlayback(
                previousPlayingByPackage = mapOf("ru.yandex.mobile.fmradio" to false),
                currentPlayingByPackage = mapOf(
                    "ru.yandex.mobile.fmradio" to true,
                    "com.wt.multimedia.local" to true,
                ),
                notifyOnStart = true,
            ),
        )

        // Initial snapshot records baseline as-is.
        assertEquals(
            mapOf("ru.yandex.mobile.fmradio" to true),
            vad.dashing.tbox.advancePreviousPlayingSnapshot(
                previousPlayingByPackage = emptyMap(),
                currentPlayingByPackage = mapOf("ru.yandex.mobile.fmradio" to true),
                hasInitialSnapshot = false,
                notifyOnStart = false,
            ),
        )
        // Silent sync after initial snapshot must not swallow a new play transition.
        val afterSilentSync = vad.dashing.tbox.advancePreviousPlayingSnapshot(
            previousPlayingByPackage = mapOf(
                "ru.yandex.mobile.fmradio" to false,
                "ru.yandex.music" to true,
            ),
            currentPlayingByPackage = mapOf(
                "ru.yandex.mobile.fmradio" to true,
                "ru.yandex.music" to true,
                "com.wt.multimedia.local" to true,
            ),
            hasInitialSnapshot = true,
            notifyOnStart = false,
        )
        assertEquals(false, afterSilentSync["ru.yandex.mobile.fmradio"])
        assertEquals(true, afterSilentSync["ru.yandex.music"])
        assertEquals(true, afterSilentSync["com.wt.multimedia.local"])
        assertTrue(
            vad.dashing.tbox.shouldStopRadioOnSessionStates(
                previousPlayingByPackage = afterSilentSync,
                currentPlayingByPackage = mapOf("ru.yandex.mobile.fmradio" to true),
                notifyOnStart = true,
            ),
        )
        // Silent sync still records stops (true -> false) so later restarts are detected.
        assertEquals(
            mapOf("ru.yandex.mobile.fmradio" to false),
            vad.dashing.tbox.advancePreviousPlayingSnapshot(
                previousPlayingByPackage = mapOf("ru.yandex.mobile.fmradio" to true),
                currentPlayingByPackage = mapOf("ru.yandex.mobile.fmradio" to false),
                hasInitialSnapshot = true,
                notifyOnStart = false,
            ),
        )
        // Notifying sync commits the playing transition.
        assertEquals(
            mapOf("ru.yandex.mobile.fmradio" to true),
            vad.dashing.tbox.advancePreviousPlayingSnapshot(
                previousPlayingByPackage = afterSilentSync,
                currentPlayingByPackage = mapOf("ru.yandex.mobile.fmradio" to true),
                hasInitialSnapshot = true,
                notifyOnStart = true,
            ),
        )
    }

    @Test
    fun vehicleSubcategoriesPlaceSeatsRightAfterGeneral() {
        val ids = newSettingsVehicleSubcategoryIds()
        assertEquals(NEW_SETTINGS_SUBCATEGORY_VEHICLE_GENERAL_ID, ids.getOrNull(0))
        assertEquals(NEW_SETTINGS_SUBCATEGORY_VEHICLE_SEATS_ID, ids.getOrNull(1))
        assertEquals(NEW_SETTINGS_SUBCATEGORY_VEHICLE_TIRES_ID, ids.getOrNull(2))
    }

    @Test
    fun seatsTabUsesDoubleOverlayWidthWhenSpaceAllows() {
        assertEquals(480.dp, resolveNewSettingsSeatWidth(maxWidth = 1600.dp, maxHeight = 900.dp))
        assertEquals(322.dp, resolveNewSettingsSeatWidth(maxWidth = 900.dp, maxHeight = 900.dp))
        assertTrue(resolveNewSettingsSeatWidth(maxWidth = 1600.dp, maxHeight = 400.dp) < 480.dp)
    }

    @Test
    fun playbackStatePublishPolicyCoalescesProgressAndFlushesTransitions() {
        val initial = vad.dashing.tbox.CachedPlaybackState(
            positionMs = 1_000L,
            playbackSpeed = 1f,
            positionUpdateTimeMs = 10_000L,
            isPlaying = true,
            supportsLike = false,
        )
        assertTrue(vad.dashing.tbox.shouldPublishPlaybackStateImmediately(null, initial))
        assertFalse(vad.dashing.tbox.shouldSkipRedundantPlaybackStatePublish(null, initial))

        val identical = initial.copy()
        assertFalse(vad.dashing.tbox.shouldPublishPlaybackStateImmediately(initial, identical))
        assertTrue(vad.dashing.tbox.shouldSkipRedundantPlaybackStatePublish(initial, identical))

        val progressTick = initial.copy(positionMs = 1_200L, positionUpdateTimeMs = 10_200L)
        assertFalse(vad.dashing.tbox.shouldPublishPlaybackStateImmediately(initial, progressTick))
        assertFalse(vad.dashing.tbox.shouldSkipRedundantPlaybackStatePublish(initial, progressTick))

        val paused = initial.copy(isPlaying = false)
        assertTrue(vad.dashing.tbox.shouldPublishPlaybackStateImmediately(initial, paused))

        val likeChanged = initial.copy(supportsLike = true)
        assertTrue(vad.dashing.tbox.shouldPublishPlaybackStateImmediately(initial, likeChanged))

        val speedChanged = initial.copy(playbackSpeed = 1.5f)
        assertTrue(vad.dashing.tbox.shouldPublishPlaybackStateImmediately(initial, speedChanged))
    }

    @Test
    fun assistantCategory_ordersLocalOnlineNotificationsTrainingSubcategories() {
        val assistant = NEW_SETTINGS_CATEGORIES.first { it.id == NEW_SETTINGS_CATEGORY_ASSISTANT_ID }
        assertEquals(
            listOf(
                NEW_SETTINGS_SUBCATEGORY_ASSISTANT_GENERAL_ID,
                NEW_SETTINGS_SUBCATEGORY_ASSISTANT_ONLINE_ID,
                NEW_SETTINGS_SUBCATEGORY_ASSISTANT_NOTIFICATIONS_ID,
                NEW_SETTINGS_SUBCATEGORY_ASSISTANT_TRAINING_ID,
            ),
            assistant.subcategories.map { it.id },
        )
    }
}
