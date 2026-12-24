package vad.dashing.tbox.ui.launcher

import android.content.Context
import android.util.Log

/**
 * Ensures that all default settings (from backup/factory defaults) are physically
 * written into SharedPreferences, even for parameters that were never touched by the user.
 *
 * Runs on every application startup. If a parameter is already present, it is left untouched.
 * If a parameter is missing, its default value is explicitly saved into SharedPreferences.
 */
object LauncherFirstInstallDefaults {
    private const val TAG = "FirstInstallDefaults"
    internal const val KEY_MIGRATION_RESET_EXP_CPU_AFFINITY_084 = "exp_cpu_affinity_reset_from_084_v1"
    internal val EXP_CPU_AFFINITY_KEYS_RESET_FROM_084 = listOf(
        "exp_pin_can_bus_cpu45",
        "exp_pin_render_thread_smart_cpu05",
        "exp_pin_service_bg_threads_cpu05",
        "exp_pin_light_pollers_cpu05",
    )
    internal const val KEY_MIGRATION_ENABLE_API28_RENDER_NODE_COMPAT_0842 =
        "exp_api28_render_node_compat_enable_from_08421_v1"
    internal const val KEY_EXP_ENABLE_API28_RENDER_NODE_COMPAT =
        "exp_enable_api28_render_node_compat"
    internal const val KEY_MIGRATION_ENABLE_HIDE_APPS_ON_HOME =
        "exp_hide_apps_on_home_enable_default_v1"
    internal const val KEY_EXP_HIDE_APPS_ON_HOME = "exp_hide_apps_on_home"
    internal const val KEY_EXP_HOME_MOVE_TASK_TO_BACK = "exp_home_move_task_to_back"
    internal const val KEY_EXP_HOME_WINDOWING_MODE = "exp_home_windowing_mode"
    internal const val KEY_MIGRATION_ENABLE_VIRTUAL_DISPLAY_DEFAULT =
        "exp_virtual_display_enable_default_v1"
    internal const val KEY_EXP_VIRTUAL_DISPLAY_MODE = "exp_virtual_display_mode"
    internal const val KEY_EXP_VIRTUAL_DISPLAY_ONE_APP_PER_DISPLAY =
        "exp_virtual_display_one_app_per_display"
    internal const val KEY_EXP_VIRTUAL_DISPLAY_SURFACE_VIEW = "exp_virtual_display_surface_view"
    internal const val KEY_EXP_VIRTUAL_DISPLAY_UNFOCUS_IME = "exp_virtual_display_unfocus_ime"
    internal const val KEY_MIGRATION_ENABLE_MODERN_INTERFACE_STYLE_DEFAULT =
        "exp_modern_interface_style_default_v1"
    internal const val KEY_MIGRATION_DESKTOP_TOP_WIDGETS_GRID =
        "desktop_top_widgets_grid_migration_v1"
    internal const val KEY_EXP_FLOATING_UI = "exp_floating_ui"
    internal const val KEY_FLOATING_UI_CARD_BORDER = "floating_ui_card_border"
    internal const val KEY_EXP_FLOATING_CORNERS_OVERLAY = "exp_floating_corners_overlay"
    internal const val KEY_EXP_FLOATING_CORNERS_GLES = "exp_floating_corners_gles"
    internal const val KEY_MIGRATION_DISABLE_LEGACY_YANDEX_NAV_WIDGETS =
        "legacy_yandex_nav_widgets_disable_v1"
    internal val LEGACY_YANDEX_NAV_WIDGET_VISIBLE_KEYS = listOf(
        "nav_bg_maneuver_visible",
        "nav_bg_traffic_light_visible",
        "nav_bg_next_turn_visible",
        "nav_bg_lanes_visible",
    )

    internal fun applyDisableLegacyYandexNavWidgetsMigration(
        getBoolean: (key: String, defaultValue: Boolean) -> Boolean,
        putBoolean: (key: String, value: Boolean) -> Unit,
    ): Boolean {
        if (getBoolean(KEY_MIGRATION_DISABLE_LEGACY_YANDEX_NAV_WIDGETS, false)) {
            return false
        }
        for (key in LEGACY_YANDEX_NAV_WIDGET_VISIBLE_KEYS) {
            putBoolean(key, false)
        }
        putBoolean(KEY_MIGRATION_DISABLE_LEGACY_YANDEX_NAV_WIDGETS, true)
        return true
    }

    internal fun applyExpCpuAffinityReset084Migration(
        getBoolean: (key: String, defaultValue: Boolean) -> Boolean,
        putBoolean: (key: String, value: Boolean) -> Unit,
    ): Boolean {
        if (getBoolean(KEY_MIGRATION_RESET_EXP_CPU_AFFINITY_084, false)) {
            return false
        }
        for (key in EXP_CPU_AFFINITY_KEYS_RESET_FROM_084) {
            putBoolean(key, false)
        }
        putBoolean(KEY_MIGRATION_RESET_EXP_CPU_AFFINITY_084, true)
        return true
    }

    internal fun applyApi28RenderNodeCompatEnable0842Migration(
        getBoolean: (key: String, defaultValue: Boolean) -> Boolean,
        putBoolean: (key: String, value: Boolean) -> Unit,
    ): Boolean {
        if (getBoolean(KEY_MIGRATION_ENABLE_API28_RENDER_NODE_COMPAT_0842, false)) {
            return false
        }
        putBoolean(KEY_EXP_ENABLE_API28_RENDER_NODE_COMPAT, true)
        putBoolean(KEY_MIGRATION_ENABLE_API28_RENDER_NODE_COMPAT_0842, true)
        return true
    }

    internal fun applyHideAppsOnHomeEnableMigration(
        getBoolean: (key: String, defaultValue: Boolean) -> Boolean,
        putBoolean: (key: String, value: Boolean) -> Unit,
    ): Boolean {
        if (getBoolean(KEY_MIGRATION_ENABLE_HIDE_APPS_ON_HOME, false)) {
            return false
        }
        if (!getBoolean(KEY_EXP_HIDE_APPS_ON_HOME, false)) {
            putBoolean(KEY_EXP_HIDE_APPS_ON_HOME, true)
            putBoolean(KEY_EXP_HOME_MOVE_TASK_TO_BACK, false)
            putBoolean(KEY_EXP_HOME_WINDOWING_MODE, false)
        }
        putBoolean(KEY_MIGRATION_ENABLE_HIDE_APPS_ON_HOME, true)
        return true
    }

    internal fun applyVirtualDisplayDefaultEnableMigration(
        getBoolean: (key: String, defaultValue: Boolean) -> Boolean,
        putBoolean: (key: String, value: Boolean) -> Unit,
    ): Boolean {
        if (getBoolean(KEY_MIGRATION_ENABLE_VIRTUAL_DISPLAY_DEFAULT, false)) {
            return false
        }
        putBoolean(KEY_EXP_VIRTUAL_DISPLAY_MODE, true)
        putBoolean(KEY_EXP_VIRTUAL_DISPLAY_SURFACE_VIEW, true)
        putBoolean(KEY_EXP_VIRTUAL_DISPLAY_ONE_APP_PER_DISPLAY, true)
        putBoolean(KEY_EXP_VIRTUAL_DISPLAY_UNFOCUS_IME, true)
        putBoolean(KEY_MIGRATION_ENABLE_VIRTUAL_DISPLAY_DEFAULT, true)
        return true
    }

    internal fun applyModernInterfaceStyleDefaultMigration(
        getBoolean: (key: String, defaultValue: Boolean) -> Boolean,
        putBoolean: (key: String, value: Boolean) -> Unit,
    ): Boolean {
        if (getBoolean(KEY_MIGRATION_ENABLE_MODERN_INTERFACE_STYLE_DEFAULT, false)) {
            return false
        }
        putBoolean(KEY_EXP_FLOATING_UI, true)
        putBoolean(KEY_EXP_FLOATING_CORNERS_GLES, false)
        putBoolean(KEY_EXP_FLOATING_CORNERS_OVERLAY, true)
        putBoolean(KEY_FLOATING_UI_CARD_BORDER, false)
        putBoolean(KEY_MIGRATION_ENABLE_MODERN_INTERFACE_STYLE_DEFAULT, true)
        return true
    }

    internal data class DesktopTopWidgetsMigrationResult(
        val newCols: Int,
        val newRows: Int,
        val items: List<LauncherHomeItem>,
        val autostartKey: String?,
        val migrated: Boolean,
    )

    internal fun migrateHomeItemsForDesktopTopWidgets(
        existingItems: List<LauncherHomeItem>,
        oldCols: Int,
        oldRows: Int,
        oldAutostartKey: String?,
    ): DesktopTopWidgetsMigrationResult {
        val safeOldCols = oldCols.coerceAtLeast(1)
        val safeOldRows = oldRows.coerceAtLeast(1)
        val alreadyHasTopWidgets = existingItems.any { item ->
            item is LauncherHomeItem.CustomWidget && item.widgetId in STANDARD_DESKTOP_BUILTIN_WIDGET_IDS
        }
        if (alreadyHasTopWidgets) {
            return DesktopTopWidgetsMigrationResult(
                newCols = safeOldCols,
                newRows = safeOldRows,
                items = existingItems,
                autostartKey = oldAutostartKey,
                migrated = false,
            )
        }
        val newCols = (safeOldCols + 1).coerceIn(GRID_COLUMNS_MIN, GRID_COLUMNS_MAX)
        val newRows = (safeOldRows + 1).coerceIn(GRID_ROWS_MIN, GRID_ROWS_MAX)
        val topWidgets = buildDefaultTopWidgetsForGrid(newCols)
        val topRowShift = ((topWidgets.maxOfOrNull { it.row + it.spanY } ?: 1)).coerceAtLeast(1)
        var newAutostartKey: String? = oldAutostartKey
        val shiftedItems = existingItems.map { item ->
            val oldCol = homeItemCol(item, safeOldCols)
            val oldRow = homeItemRow(item, safeOldCols)
            val sx = homeItemSpanX(item, newCols)
            val safeCol = oldCol.coerceIn(0, (newCols - sx).coerceAtLeast(0))
            val shifted = item.withColRow(safeCol, oldRow + topRowShift, newCols)
            if (oldAutostartKey != null && item.key == oldAutostartKey) {
                newAutostartKey = shifted.key
            }
            shifted
        }
        return DesktopTopWidgetsMigrationResult(
            newCols = newCols,
            newRows = newRows,
            items = topWidgets + shiftedItems,
            autostartKey = newAutostartKey,
            migrated = true,
        )
    }

    internal fun applyDesktopTopWidgetsGridMigration(
        getBoolean: (key: String, defaultValue: Boolean) -> Boolean,
        putBoolean: (key: String, value: Boolean) -> Unit,
        getInt: (key: String, defaultValue: Int) -> Int,
        putInt: (key: String, value: Int) -> Unit,
        getString: (key: String, defaultValue: String?) -> String?,
        putString: (key: String, value: String) -> Unit,
        hadExistingHomeConfig: Boolean,
    ): Boolean {
        if (getBoolean(KEY_MIGRATION_DESKTOP_TOP_WIDGETS_GRID, false)) {
            return false
        }
        if (!hadExistingHomeConfig) {
            putBoolean(KEY_MIGRATION_DESKTOP_TOP_WIDGETS_GRID, true)
            return true
        }
        val oldCols = getInt("home_grid_columns", 12).coerceAtLeast(1)
        val oldRows = getInt("home_grid_rows", 10).coerceAtLeast(1)
        val rawItems = getString("home_items_json", null)
        val existingItems = if (!rawItems.isNullOrBlank()) {
            LauncherHomeStore.parseItems(rawItems)
        } else {
            emptyList()
        }
        val oldAutostartKey = getString("autostart_item_key", null)?.takeIf { it.isNotBlank() }
        val result = migrateHomeItemsForDesktopTopWidgets(
            existingItems = existingItems,
            oldCols = oldCols,
            oldRows = oldRows,
            oldAutostartKey = oldAutostartKey,
        )
        if (result.migrated) {
            putInt("home_grid_columns", result.newCols)
            putInt("home_grid_rows", result.newRows)
            putString("home_items_json", LauncherHomeStore.encodeItems(result.items))
            val updatedAutostartKey = result.autostartKey
            if (updatedAutostartKey != null && updatedAutostartKey != oldAutostartKey) {
                putString("autostart_item_key", updatedAutostartKey)
            }
        }
        putBoolean(KEY_MIGRATION_DESKTOP_TOP_WIDGETS_GRID, true)
        return true
    }

    /**
     * Runs the one-time API 28 RenderNode compat default-enable migration early
     * (e.g. from [Api28RenderNodeCompat.installIfNeeded] in Application.attachBaseContext)
     * so users upgrading from 0.8.421 get it enabled immediately on the first launch.
     */
    fun ensureApi28RenderNodeCompatMigration(context: Context) {
        runCatching {
            val appConfig = context.getSharedPreferences("tbox_launcher_app_config", Context.MODE_PRIVATE)
            val appEditor = appConfig.edit()
            if (applyApi28RenderNodeCompatEnable0842Migration(
                    getBoolean = { key, defaultValue -> appConfig.getBoolean(key, defaultValue) },
                    putBoolean = { key, value -> appEditor.putBoolean(key, value) },
                )
            ) {
                appEditor.commit()
            }
        }.onFailure { error ->
            Log.w(TAG, "Failed to apply API 28 RenderNode compat migration", error)
        }
    }

    fun applyIfNeeded(context: Context) {
        try {
            seedMissingDefaults(context)
            Log.i(TAG, "All default settings ensured in SharedPreferences.")
        } catch (e: Exception) {
            Log.w(TAG, "Failed to apply default settings", e)
        }
    }

    fun seedMissingDefaults(context: Context) {
        // 1. tbox_launcher_app_config
        val appConfig = context.getSharedPreferences("tbox_launcher_app_config", Context.MODE_PRIVATE)
        val appEditor = appConfig.edit()
        var appChanged = false
        val hadExistingHomeConfig = appConfig.contains("home_items_json") || appConfig.contains("home_grid_columns")
        val isFirstInstall = runCatching {
            val packageInfo = context.packageManager.getPackageInfo(context.packageName, 0)
            packageInfo.firstInstallTime == packageInfo.lastUpdateTime
        }.getOrDefault(false)

        fun putIfMissing(key: String, value: Boolean) {
            if (!appConfig.contains(key)) {
                appEditor.putBoolean(key, value)
                appChanged = true
            }
        }
        fun putIfMissing(key: String, value: Int) {
            if (!appConfig.contains(key)) {
                appEditor.putInt(key, value)
                appChanged = true
            }
        }
        fun putIfMissing(key: String, value: Long) {
            if (!appConfig.contains(key)) {
                appEditor.putLong(key, value)
                appChanged = true
            }
        }
        fun putIfMissing(key: String, value: Float) {
            if (!appConfig.contains(key)) {
                appEditor.putFloat(key, value)
                appChanged = true
            }
        }
        fun putIfMissing(key: String, value: String) {
            if (!appConfig.contains(key)) {
                appEditor.putString(key, value)
                appChanged = true
            }
        }
        fun putIfMissing(key: String, value: Set<String>) {
            if (!appConfig.contains(key)) {
                appEditor.putStringSet(key, value)
                appChanged = true
            }
        }

        putIfMissing("swap_top_bottom_panels", false)
        putIfMissing("wallpaper_scale_mode", 1)
        putIfMissing("climate_controls_scale", 1.3485069f)
        putIfMissing("car_paint_id", "cheqi04")
        putIfMissing("fullscreen_packages", emptySet())
        putIfMissing("camera_switch_mode", 1)
        putIfMissing("home_grid_rows", GRID_ROWS_DEFAULT)
        putIfMissing("tire_pressure_badge_shape", "round")
        putIfMissing("default_media_package", "ru.yandex.music")
        putIfMissing("adas_lead_car_min_dist_gap_dp", 20f)
        putIfMissing("headlight_beams_mode", 2)
        putIfMissing("pdc_visual_mode", 0)
        putIfMissing("assist_panel_visible", true)
        putIfMissing("cruise_increase_interval", 50L)
        putIfMissing("nav_speed_y_ratio", 0.21664971f)
        putIfMissing("cruise_panel_visible", true)
        putIfMissing("tire_pressure_on_car_enabled", true)
        putIfMissing("tire_pressure_always_in_settings", true)
        putIfMissing("nav_traffic_light_visible", !isFirstInstall)
        putIfMissing("nav_bg_maneuver_visible", false)
        putIfMissing("nav_bg_maneuver_x_ratio", 0.22f)
        putIfMissing("nav_bg_maneuver_y_ratio", 0.16f)
        putIfMissing("nav_bg_eta_visible", !isFirstInstall)
        putIfMissing("nav_bg_eta_x_ratio", 0.22f)
        putIfMissing("nav_bg_eta_y_ratio", 0.82f)
        putIfMissing("nav_bg_lanes_visible", false)
        putIfMissing("nav_bg_lanes_x_ratio", 0.50f)
        putIfMissing("nav_bg_lanes_y_ratio", 0.28f)
        putIfMissing("nav_bg_traffic_light_visible", false)
        putIfMissing("nav_bg_traffic_light_x_ratio", 0.85f)
        putIfMissing("nav_bg_traffic_light_y_ratio", 0.35f)
        putIfMissing("nav_bg_next_turn_visible", false)
        putIfMissing("nav_bg_lanes_or_turn_visible", false)
        putIfMissing("nav_bg_minimap_visible", false)
        putIfMissing(
            "nav_bg_minimap_filter_quality",
            if (isFirstInstall) NAV_BG_MINIMAP_FILTER_QUALITY_LOW else NAV_BG_MINIMAP_FILTER_QUALITY_HIGH,
        )
        putIfMissing("body_controls_panel_visible", false)
        putIfMissing("camd_controls_panel_visible", !isFirstInstall)
        putIfMissing("quick_settings_top_panels", "car_color,drive_mode_offroad,smart_control,lanes,chassis,radars")
        putIfMissing("top_bar_left_indicators_visible", true)
        putIfMissing("disable_media_card_cover_color", false)
        putIfMissing("adas_top_panels", "drive_mode,assist")
        putIfMissing("edge_gestures_width_dp", 15)
        putIfMissing("bottom_slots_unified", "null,all_apps,car_dialer,null,windscreen_heat,steering_heat,seat_heat_left,temp_driver,null,hvac_auto,hvac_fan_speed,hvac_sync,temp_pass,null,seat_heat_right,front_defrost,rear_defrost,hvac_fan_direction,recirc,hvac_pm25")
        putIfMissing("drive_mode_bar_visible", true)
        putIfMissing("speed_limit_x_ratio", 0.49624139f)
        putIfMissing("edge_gesture_action_bottom", "home")
        putIfMissing("bottom_slots_preset_general", DEFAULT_BOTTOM_SLOTS_PRESET_GENERAL)
        putIfMissing("adas_acc_speed_offset", 20)
        putIfMissing("exp_player_launch_mode", "media_button_broadcast")
        putIfMissing("nav_speed_x_ratio", 0.48231483f)
        putIfMissing("home_icon_scale", HOME_ICON_SCALE_DEFAULT)
        putIfMissing("media_mini_player_visible", true)
        putIfMissing("adas_bsd_alert_overlay_enabled", true)
        putIfMissing("ngp_enabled", false)
        putIfMissing("close_player_after_playback", true)
        putIfMissing("adas_alerts_in_left_panel", true)
        putIfMissing("cruise_presets_kmh", "80,100,110,130")
        putIfMissing("floating_home_size_dp", 65)
        putIfMissing("quick_settings_bottom_panels", "body_controls_seat_memory,lights,wipers,body_controls_trunk,body_controls_seats,camd_cameras,camd_dvr")
        putIfMissing("nav_traffic_light_scale", 1.5f)
        putIfMissing("speed_limit_y_ratio", 0.20854779f)
        putIfMissing("media_card_alpha", 0.79613614f)
        putIfMissing("bottom_slots_preset_summer", DEFAULT_BOTTOM_SLOTS_PRESET_SUMMER)
        putIfMissing("adas_distance_text_size", 25)
        putIfMissing("sidebar_width_dp", 300)
        putIfMissing("car_model_drive_scale", 1.1f)
        putIfMissing("climate_temp_color_indication", true)
        putIfMissing("nav_speed_visible", !isFirstInstall)
        putIfMissing("time_gap_level", 1)
        putIfMissing("car_color_panel_visible", true)
        putIfMissing("last_cruise_speed_kmh", 120)
        putIfMissing("tire_pressure_only_low", false)
        putIfMissing("fuel_shows_range", true)
        putIfMissing("cruise_panel_position", "top")
        putIfMissing("home_grid_row_spacing", 21)
        putIfMissing("home_current_page", HOME_PAGE_DEFAULT)
        putIfMissing("home_auto_page_switch_enabled", false)
        putIfMissing("home_auto_page_park_start", HOME_PAGE_DEFAULT)
        putIfMissing("home_auto_page_drive", HOME_PAGE_DEFAULT)
        putIfMissing("home_auto_page_park_return", HOME_PAGE_DEFAULT)
        putIfMissing("home_wheel_page_switch_enabled", false)
        putIfMissing("home_wheel_page_switch_pages", DEFAULT_HOME_WHEEL_PAGES)
        putIfMissing("home_grid_cell_spacing", GRID_CELL_SPACING_DEFAULT)
        putIfMissing("home_items_json", LauncherHomeStore.DEFAULT_HOME_ITEMS_RAW)
        putIfMissing("bottom_bar_height_dp", 65)
        putIfMissing("trunk_long_press_enabled", true)
        putIfMissing("trunk_require_park", DEFAULT_TRUNK_REQUIRE_PARK)
        putIfMissing("top_bar_height_dp", 40)
        putIfMissing("adas_bottom_panels", "media_player")
        putIfMissing("tire_pressure_low_threshold", 2.1f)
        putIfMissing("bottom_slots_preset_winter", DEFAULT_BOTTOM_SLOTS_PRESET_WINTER)
        putIfMissing("home_grid_columns", GRID_COLUMNS_DEFAULT)
        putIfMissing("floating_home_visible", true)
        putIfMissing("top_bar_modem_cellular_visible", false)
        putIfMissing("nav_buttons_visible", false)
        putIfMissing("top_bar_indicators_border_enabled", true)
        putIfMissing("top_bar_indicators_background_enabled", false)
        putIfMissing("cruise_decrease_interval", 50L)
        putIfMissing("car_model_visible", true)
        putIfMissing("dcl_logs_enabled", false)
        putIfMissing("boot_log_enabled", false)
        putIfMissing("adas_panel_visible", true)
        putIfMissing("acc_presets_in_quick_settings_visible", false)
        putIfMissing(
            "top_bar_items",
            if (isFirstInstall) {
                DEFAULT_TOP_BAR_ITEMS.joinToString("|")
            } else {
                "headlights|trunk|mirrors|rear_fog|hdc|pdc|avm|spacer_small_1794639492605|gps|combined_temp|air_quality|spacer_small_1794639527728|avg_fuel|instant_fuel|fuel|trip_cost|trip_distance|spacer_small_1794639591091|engine_temp|gearbox_temp|voltage|spacer_small_1794639626549|vehicle_status|maintenance"
            },
        )
        putIfMissing(
            "top_bar_right_items",
            if (isFirstInstall) {
                DEFAULT_TOP_BAR_RIGHT_ITEMS.joinToString("|")
            } else {
                "camd_rec|connectivity|time|date"
            },
        )
        putIfMissing("full_width_packages", LauncherAppConfigStore.DEFAULT_FULL_WIDTH_PACKAGES)
        putIfMissing("edge_gesture_action_right", "close_all")
        putIfMissing("launcher_settings_on_double_tap", true)
        putIfMissing("climate_controls_visible", true)
        putIfMissing("adas_acc_by_speed_limit_enabled", true)
        putIfMissing("climate_card_bg_visible", false)
        putIfMissing("car_model_scale", 1.8049309f)
        putIfMissing("avm_camera_action", 2)
        putIfMissing("assist_presets_active_tab", "assist")
        putIfMissing("media_card_height_scale", 1.0f)
        putIfMissing("speed_limit_in_center", true)

        putIfMissing("edge_gestures_enabled", true)
        putIfMissing("edge_gesture_action_left", "back")
        putIfMissing("edge_gesture_action_top", "shade")
        putIfMissing("show_player_name_in_widget", true)
        putIfMissing("enable_media_text_animation", true)
        putIfMissing("seat_mirror_launch_mode", "standard")
        putIfMissing("exp_hide_apps_on_home", true)
        putIfMissing("exp_home_move_task_to_back", false)
        putIfMissing("exp_home_windowing_mode", false)
        putIfMissing("exp_pin_3d_render_cpu45", false)
        putIfMissing("exp_pin_can_bus_cpu45", false)
        putIfMissing("exp_pin_render_thread_always_cpu05", false)
        putIfMissing("exp_pin_render_thread_smart_cpu05", false)
        putIfMissing("exp_pin_service_bg_threads_cpu05", false)
        putIfMissing("exp_pin_light_pollers_cpu05", false)
        putIfMissing("exp_enable_api28_render_node_compat", true)
        putIfMissing("exp_live_wallpaper_surface_view", true)
        putIfMissing("exp_never_hide_left_car_model", false)
        putIfMissing("exp_virtual_display_mode", true)
        putIfMissing("exp_virtual_display_one_app_per_display", true)
        putIfMissing("exp_virtual_display_surface_view", true)
        putIfMissing("exp_virtual_display_unfocus_ime", true)
        putIfMissing("exp_virtual_display_dpi", 160)
        putIfMissing("exp_floating_ui", true)
        putIfMissing("floating_ui_panel_transparency_light", FLOATING_PANEL_TRANSPARENCY_DEFAULT)
        putIfMissing("floating_ui_panel_transparency_dark", FLOATING_PANEL_TRANSPARENCY_DEFAULT)
        putIfMissing("content_saturation_light", CONTENT_SATURATION_DEFAULT)
        putIfMissing("content_saturation_dark", CONTENT_SATURATION_DEFAULT)
        putIfMissing("floating_ui_card_border", false)
        putIfMissing("floating_ui_corner_radius", FLOATING_CARD_CORNER_RADIUS_DEFAULT)
        putIfMissing("exp_floating_corners_overlay", true)
        putIfMissing("exp_floating_corners_gles", false)
        putIfMissing("wallpaper_ambilight_animate_live", false)
        putIfMissing("wallpaper_ambilight_animate_live_fps", WALLPAPER_AMBILIGHT_LIVE_FPS_DEFAULT)
        putIfMissing("dock_icon_scale", 1.0f)
        putIfMissing("top_bar_cellular_network_type_visible", true)
        putIfMissing("top_bar_time_signal_border_enabled", true)
        putIfMissing("camera_animation_enabled", true)
        putIfMissing("camd_use_stock_avm", DEFAULT_CAMD_USE_STOCK_AVM)
        putIfMissing("camd_auto_disable_stock_avm", DEFAULT_CAMD_AUTO_DISABLE_STOCK_AVM)
        putIfMissing("camd_auto_avm_on_speed", DEFAULT_CAMD_AUTO_AVM_ON_SPEED)
        putIfMissing("camd_auto_avm_off_speed", DEFAULT_CAMD_AUTO_AVM_OFF_SPEED)
        putIfMissing("camd_recorder_enabled", DEFAULT_CAMD_RECORDER_ENABLED)
        putIfMissing("camd_stock_avm_side_cam_min_speed", DEFAULT_CAMD_STOCK_AVM_SIDE_CAMERAS_MIN_SPEED)
        putIfMissing("camd_turn_signal_cameras", DEFAULT_CAMD_TURN_SIGNAL_CAMERAS)
        putIfMissing("camd_side_cameras_shape_circle", DEFAULT_CAMD_SIDE_CAMERAS_SHAPE_CIRCLE)
        putIfMissing("camd_side_cameras_rect_corners", DEFAULT_CAMD_SIDE_CAMERAS_RECT_CORNERS)
        putIfMissing("camd_side_cameras_size_adjustment", DEFAULT_CAMD_SIDE_CAMERAS_SIZE_ADJUSTMENT)
        putIfMissing("camd_low_speed_side_cameras", DEFAULT_CAMD_LOW_SPEED_SIDE_CAMERAS)
        putIfMissing("camd_turn_signal_left_preset", DEFAULT_CAMD_TURN_SIGNAL_LEFT_PRESET)
        putIfMissing("camd_turn_signal_right_preset", DEFAULT_CAMD_TURN_SIGNAL_RIGHT_PRESET)
        putIfMissing("camd_low_speed_left_preset", DEFAULT_CAMD_LOW_SPEED_LEFT_PRESET)
        putIfMissing("camd_low_speed_right_preset", DEFAULT_CAMD_LOW_SPEED_RIGHT_PRESET)
        putIfMissing("camd_widget_lr_left_preset", DEFAULT_CAMD_WIDGET_LR_LEFT_PRESET)
        putIfMissing("camd_widget_lr_right_preset", DEFAULT_CAMD_WIDGET_LR_RIGHT_PRESET)
        putIfMissing("camd_widget_ud_top_preset", DEFAULT_CAMD_WIDGET_UD_TOP_PRESET)
        putIfMissing("camd_widget_ud_bottom_preset", DEFAULT_CAMD_WIDGET_UD_BOTTOM_PRESET)
        putIfMissing("adas_icon_scale", 100)
        putIfMissing("adas_distance_label_offset", 0f)
        putIfMissing("seat_memory_adas_panel_enabled", true)
        putIfMissing("theme_button_offset_x_dp", 0f)
        putIfMissing("theme_button_offset_y_dp", 0f)
        putIfMissing("seat_memory_button_offset_x_dp", 0f)
        putIfMissing("seat_memory_button_offset_y_dp", 0f)
        putIfMissing("passenger_seat_button_enabled", true)
        putIfMissing("passenger_seat_button_offset_x_dp", 0f)
        putIfMissing("passenger_seat_button_offset_y_dp", 0f)
        putIfMissing("tire_pressure_only_top_view", false)
        putIfMissing("tire_pressure_inertia_animation_enabled", true)
        putIfMissing("tire_pressure_show_hundredths", false)
        putIfMissing("tire_pressure_show_temperature", false)
        putIfMissing("nav_maneuver_x_ratio", 0.15f)
        putIfMissing("nav_maneuver_y_ratio", 0.20f)
        putIfMissing("nav_street_x_ratio", 0.50f)
        putIfMissing("nav_street_y_ratio", 0.12f)
        putIfMissing("nav_traffic_light_x_ratio", 0.85f)
        putIfMissing("nav_traffic_light_y_ratio", 0.20f)
        putIfMissing("nav_text_x_ratio", 0.50f)
        putIfMissing("nav_text_y_ratio", 0.16f)
        putIfMissing("dock_second_row_enabled", false)
        putIfMissing("dock_columns", 20)
        putIfMissing("classic_speed_limit_visible", false)
        putIfMissing("speed_limit_warning_sound_enabled", false)
        putIfMissing("speed_limit_warning_sound_offset", SPEED_LIMIT_WARNING_SOUND_OFFSET_DEFAULT)
        putIfMissing("speed_limit_warning_sound_channel", SPEED_LIMIT_WARNING_SOUND_CHANNEL_DEFAULT)
        putIfMissing("tsr_system_enabled", true)
        putIfMissing("nav_maneuver_visible", false)
        putIfMissing("nav_street_visible", false)
        putIfMissing("nav_text_visible", false)
        putIfMissing("smart_panel_enabled", false)
        putIfMissing("drive_mode_glow_visible", true)
        putIfMissing("gearbox_type_is_6dct", false)
        putIfMissing("launcher_gearbox_type", "7dct")
        putIfMissing("cruise_control_type", 0)
        putIfMissing("cruise_engage_action", 0)
        putIfMissing("fuel_price_rub", 55.0f)
        putIfMissing("fuel_tank_capacity_liters", 57.0f)

        // Mutual exclusivity: if both were left enabled by previous defaults,
        // prioritize nav_speed_visible and disable classic_speed_limit_visible.
        if (appConfig.contains("classic_speed_limit_visible") &&
            appConfig.contains("nav_speed_visible") &&
            appConfig.getBoolean("classic_speed_limit_visible", false) &&
            appConfig.getBoolean("nav_speed_visible", false)
        ) {
            appEditor.putBoolean("classic_speed_limit_visible", false)
            appChanged = true
        }

        // One-time migration for users upgrading from 0.8.4 where these 4 experimental
        // CPU affinity toggles were enabled by default: force them back off once while
        // still allowing users to manually re-enable them later.
        if (applyExpCpuAffinityReset084Migration(
                getBoolean = { key, defaultValue -> appConfig.getBoolean(key, defaultValue) },
                putBoolean = { key, value -> appEditor.putBoolean(key, value) },
            )
        ) {
            appChanged = true
        }

        // One-time migration for users upgrading from 0.8.421 where Api28RenderNodeCompat
        // was seeded as false by default: force it back on once while still allowing users
        // to manually disable it later.
        if (applyApi28RenderNodeCompatEnable0842Migration(
                getBoolean = { key, defaultValue -> appConfig.getBoolean(key, defaultValue) },
                putBoolean = { key, value -> appEditor.putBoolean(key, value) },
            )
        ) {
            appChanged = true
        }

        // One-time migration to enable "Hide apps on Home" by default on update if it was off,
        // while clearing the two mutually exclusive experimental Home modes and preserving
        // any later manual changes by the user.
        if (applyHideAppsOnHomeEnableMigration(
                getBoolean = { key, defaultValue -> appConfig.getBoolean(key, defaultValue) },
                putBoolean = { key, value -> appEditor.putBoolean(key, value) },
            )
        ) {
            appChanged = true
        }

        // One-time migration to enable Virtual Display mode (SurfaceView, 2+4 layout, IME focus tracking)
        // by default while preserving any subsequent user choice (e.g., switching to Overlay layers).
        if (applyVirtualDisplayDefaultEnableMigration(
                getBoolean = { key, defaultValue -> appConfig.getBoolean(key, defaultValue) },
                putBoolean = { key, value -> appEditor.putBoolean(key, value) },
            )
        ) {
            appChanged = true
        }

        // One-time migration to enable Modern interface style (floating cards, overlay corner rounding,
        // borders off) by default while preserving any subsequent user choice (e.g., Classic style).
        if (applyModernInterfaceStyleDefaultMigration(
                getBoolean = { key, defaultValue -> appConfig.getBoolean(key, defaultValue) },
                putBoolean = { key, value -> appEditor.putBoolean(key, value) },
            )
        ) {
            appChanged = true
        }

        // One-time migration moving the 5 fixed top desktop widgets into row 0 of the desktop grid
        // and adding +1 column / +1 row so existing icons shift cleanly one row down.
        if (applyDesktopTopWidgetsGridMigration(
                getBoolean = { key, defaultValue -> appConfig.getBoolean(key, defaultValue) },
                putBoolean = { key, value -> appEditor.putBoolean(key, value) },
                getInt = { key, defaultValue -> appConfig.getInt(key, defaultValue) },
                putInt = { key, value -> appEditor.putInt(key, value) },
                getString = { key, defaultValue -> appConfig.getString(key, defaultValue) },
                putString = { key, value -> appEditor.putString(key, value) },
                hadExistingHomeConfig = hadExistingHomeConfig,
            )
        ) {
            appChanged = true
        }

        // One-time migration turning off all legacy Yandex Navigator widget toggles
        // under Service -> Legacy settings (users can still re-enable them manually later).
        if (applyDisableLegacyYandexNavWidgetsMigration(
                getBoolean = { key, defaultValue -> appConfig.getBoolean(key, defaultValue) },
                putBoolean = { key, value -> appEditor.putBoolean(key, value) },
            )
        ) {
            appChanged = true
        }

        if (appChanged) {
            appEditor.commit()
        }

        // 2. tbox_launcher_theme
        val themePrefs = context.getSharedPreferences("tbox_launcher_theme", Context.MODE_PRIVATE)
        val themeEditor = themePrefs.edit()
        var themeChanged = false
        fun putThemeIfMissing(key: String, value: Boolean) {
            if (!themePrefs.contains(key)) { themeEditor.putBoolean(key, value); themeChanged = true }
        }
        fun putThemeIfMissing(key: String, value: Float) {
            if (!themePrefs.contains(key)) { themeEditor.putFloat(key, value); themeChanged = true }
        }
        fun putThemeIfMissing(key: String, value: Int) {
            if (!themePrefs.contains(key)) { themeEditor.putInt(key, value); themeChanged = true }
        }
        putThemeIfMissing("auto_theme_solar_enabled", true)
        putThemeIfMissing("last_known_lon", 37.629051f)
        putThemeIfMissing("auto_theme_system_enabled", false)
        putThemeIfMissing("winter_theme_temp_zero_enabled", true)
        putThemeIfMissing("rain_theme_enabled", false)
        putThemeIfMissing("weather_particle_color_position", WEATHER_PARTICLE_COLOR_DEFAULT)
        putThemeIfMissing("auto_weather_rain_snow_enabled", true)
        putThemeIfMissing("theme_button_visible", false)
        putThemeIfMissing("last_known_lat", 55.629299f)
        putThemeIfMissing("dark_theme", false)
        putThemeIfMissing("auto_theme_headlights_enabled", true)
        if (themeChanged) {
            themeEditor.commit()
        }

        // 3. tbox_launcher_split_presets
        val splitPrefs = context.getSharedPreferences("tbox_launcher_split_presets", Context.MODE_PRIVATE)
        if (!splitPrefs.contains("presets_json")) {
            splitPrefs.edit().putString("presets_json", LauncherSplitPresetStore.DEFAULT_PRESETS_JSON).commit()
        }

        // 4. tbox_mirror_fold_store
        val mirrorPrefs = context.getSharedPreferences("tbox_mirror_fold_store", Context.MODE_PRIVATE)
        if (!mirrorPrefs.contains("last_fold_value")) {
            mirrorPrefs.edit().putInt("last_fold_value", 1).commit()
        }

        // 5. launcher_top_shade_prefs
        val topShadePrefs = context.getSharedPreferences("launcher_top_shade_prefs", Context.MODE_PRIVATE)
        val topShadeEditor = topShadePrefs.edit()
        var topShadeChanged = false
        if (!topShadePrefs.contains("top_shade_tiles_json")) {
            topShadeEditor.putString("top_shade_tiles_json", LauncherTopShadeConfigStore.DEFAULT_TILES_JSON)
            topShadeChanged = true
        }
        if (!topShadePrefs.contains("top_shade_icon_scale_offset")) {
            topShadeEditor.putFloat("top_shade_icon_scale_offset", -16.528717f)
            topShadeChanged = true
        }
        if (!topShadePrefs.contains("top_shade_font_scale_offset")) {
            topShadeEditor.putFloat("top_shade_font_scale_offset", 29.96199f)
            topShadeChanged = true
        }
        if (!topShadePrefs.contains("top_shade_corner_radius_dp")) {
            topShadeEditor.putInt("top_shade_corner_radius_dp", LauncherTopShadeConfigStore.CORNER_RADIUS_DEFAULT)
            topShadeChanged = true
        }
        if (topShadeChanged) {
            topShadeEditor.commit()
        }

        // 6. tbox_launcher_state
        val statePrefs = context.getSharedPreferences("tbox_launcher_state", Context.MODE_PRIVATE)
        val stateEditor = statePrefs.edit()
        var stateChanged = false
        if (!statePrefs.contains("last_app_label")) {
            stateEditor.putString("last_app_label", "Yandex Navi")
            stateChanged = true
        }
        if (!statePrefs.contains("last_app_package")) {
            stateEditor.putString("last_app_package", "ru.yandex.yandexnavi")
            stateChanged = true
        }
        if (stateChanged) {
            stateEditor.commit()
        }

        // 7. tbox_launcher_history
        val historyPrefs = context.getSharedPreferences("tbox_launcher_history", Context.MODE_PRIVATE)
        if (!historyPrefs.contains("history_json")) {
            historyPrefs.edit().putString("history_json", "[{\"type\":\"app\",\"package\":\"ru.yandex.yandexnavi\",\"activity\":\"ru.yandex.yandexnavi.core.NavigatorActivity\"}]").commit()
        }
    }
}
