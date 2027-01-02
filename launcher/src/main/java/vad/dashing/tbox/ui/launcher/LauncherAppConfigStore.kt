package vad.dashing.tbox.ui.launcher

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.mutableStateMapOf
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import vad.dashing.tbox.CanDataRepository
import vad.dashing.tbox.GearboxType
import vad.dashing.tbox.HeadUnitCanMode
import vad.dashing.tbox.api.DclUiStateNotifier
import vad.dashing.tbox.mbcan.MbCanCommand
import vad.dashing.tbox.mbcan.MbCanKnownVehiclePropertyId
import vad.dashing.tbox.mbcan.UniversalCanRepository
import vad.dashing.tbox.ui.LaunchableAppEntry

private const val PREFS = "tbox_launcher_app_config"
private const val KEY_HIDDEN = "hidden_packages"
private const val KEY_GRID = "grid_packages"
private const val KEY_DOCK = "dock_packages"
private const val KEY_CAR_PAINT = "car_paint_id"
private const val KEY_DEFAULT_MEDIA = "default_media_package"
private const val KEY_SELECTED_MEDIA_PACKAGES = "selected_media_packages"
private const val KEY_MEDIA_WIDGET_DEFAULT_PACKAGE = "media_widget_default_package"
private const val KEY_MEDIA_WIDGET_SELECTED_PACKAGES = "media_widget_selected_packages"

enum class MediaPlayerConfigScope {
    ADAS,
    DESKTOP_WIDGET,
}

internal fun resolveScopedDefaultMediaPackage(
    scopedStoredDefault: String?,
    legacyDefault: String?,
    fallbackDefault: String = LauncherAppConfigStore.DEFAULT_MEDIA_PACKAGE,
): String? =
    scopedStoredDefault?.takeIf { it.isNotBlank() }
        ?: legacyDefault?.takeIf { it.isNotBlank() }
        ?: fallbackDefault.takeIf { it.isNotBlank() }

internal fun resolveScopedSelectedMediaPackages(
    scopedStored: Set<String>?,
    legacyStored: Set<String>?,
    resolvedDefault: String?,
    fallbackDefault: String = LauncherAppConfigStore.DEFAULT_MEDIA_PACKAGE,
): Set<String> {
    val cleanedScoped = scopedStored?.filter { it.isNotBlank() }?.toSet()
    if (!cleanedScoped.isNullOrEmpty()) return cleanedScoped
    val cleanedLegacy = legacyStored?.filter { it.isNotBlank() }?.toSet()
    if (!cleanedLegacy.isNullOrEmpty()) return cleanedLegacy
    val defaultPkg = resolvedDefault?.takeIf { it.isNotBlank() } ?: fallbackDefault
    return setOf(defaultPkg)
}
private const val KEY_MEDIA_CARD_ALPHA = "media_card_alpha"
private const val KEY_MEDIA_CARD_HEIGHT_SCALE = "media_card_height_scale"
private const val KEY_MEDIA_MINI_PLAYER_VISIBLE = "media_mini_player_visible"
private const val KEY_MEDIA_AUTOPLAY_ON_START = "media_autoplay_on_start"
private const val KEY_MEDIA_AUTOPLAY_AFTER_ENGINE_START = "media_autoplay_after_engine_start"
private const val KEY_MEDIA_WIDGET_AUTOPLAY_ON_START = "media_widget_autoplay_on_start"
private const val KEY_MEDIA_WIDGET_AUTOPLAY_AFTER_ENGINE_START =
    "media_widget_autoplay_after_engine_start"
private const val KEY_MEDIA_WIDGET_RADIO_SWITCH_STATION_ON_START =
    "media_widget_radio_switch_station_on_start"
private const val KEY_MEDIA_RADIO_SWITCH_STATION_ON_START = "media_radio_switch_station_on_start"
private const val KEY_SHOW_PLAYER_NAME_IN_WIDGET = "show_player_name_in_widget"
private const val KEY_ENABLE_MEDIA_TEXT_ANIMATION = "enable_media_text_animation"
private const val KEY_EXPERIMENTAL_PLAYER_LAUNCH_MODE = "exp_player_launch_mode"
private const val KEY_EXPERIMENTAL_HIDE_APPS_ON_HOME = "exp_hide_apps_on_home"
private const val KEY_EXPERIMENTAL_HOME_MOVE_TASK_TO_BACK = "exp_home_move_task_to_back"
private const val KEY_EXPERIMENTAL_HOME_WINDOWING_MODE = "exp_home_windowing_mode"
private const val KEY_EXPERIMENTAL_PIN_3D_RENDER_CPU45 = "exp_pin_3d_render_cpu45"
private const val KEY_EXPERIMENTAL_PIN_CAN_BUS_CPU45 = "exp_pin_can_bus_cpu45"
private const val KEY_EXPERIMENTAL_PIN_RENDER_THREAD_ALWAYS_CPU05 = "exp_pin_render_thread_always_cpu05"
private const val KEY_EXPERIMENTAL_PIN_RENDER_THREAD_SMART_CPU05 = "exp_pin_render_thread_smart_cpu05"
private const val KEY_EXPERIMENTAL_PIN_SERVICE_BG_THREADS_CPU05 = "exp_pin_service_bg_threads_cpu05"
private const val KEY_EXPERIMENTAL_PIN_LIGHT_POLLERS_CPU05 = "exp_pin_light_pollers_cpu05"
private const val KEY_EXPERIMENTAL_ENABLE_API28_RENDER_NODE_COMPAT = "exp_enable_api28_render_node_compat"
private const val KEY_EXPERIMENTAL_LIVE_WALLPAPER_SURFACE_VIEW = "exp_live_wallpaper_surface_view"
private const val KEY_EXPERIMENTAL_NEVER_HIDE_LEFT_CAR_MODEL = "exp_never_hide_left_car_model"
private const val KEY_EXPERIMENTAL_CALL_AUDIO_ROUTE = "exp_call_audio_route_activation"
private const val KEY_EXPERIMENTAL_YANDEX_NAV_UI_OPTIMIZATION = "exp_yandex_nav_ui_optimization"
private const val KEY_EXPERIMENTAL_ROAD_ANIMATION_FPS = "exp_road_animation_fps"
private const val KEY_EXPERIMENTAL_VIRTUAL_DISPLAY_MODE = "exp_virtual_display_mode"
private const val KEY_EXPERIMENTAL_APP_MANAGEMENT_VIA_ROOT_SERVICE = "exp_app_management_via_root_service"
private const val KEY_EXPERIMENTAL_VIRTUAL_DISPLAY_ONE_APP_PER_DISPLAY = "exp_virtual_display_one_app_per_display"
private const val KEY_EXPERIMENTAL_VIRTUAL_DISPLAY_SURFACE_VIEW = "exp_virtual_display_surface_view"
private const val KEY_EXPERIMENTAL_VIRTUAL_DISPLAY_UNFOCUS_IME = "exp_virtual_display_unfocus_ime"
private const val KEY_EXPERIMENTAL_VIRTUAL_DISPLAY_DPI = "exp_virtual_display_dpi"
private const val KEY_EXPERIMENTAL_VIRTUAL_DISPLAY_APP_DPI_PREFIX = "exp_virtual_display_app_dpi_"
private const val KEY_EXPERIMENTAL_VIRTUAL_DISPLAY_PROGRAM_WINDOW_DPI_PREFIX =
    "exp_virtual_display_program_window_dpi_"
private const val KEY_EXPERIMENTAL_VIRTUAL_DISPLAY_APP_RESOLUTION_PREFIX =
    "exp_virtual_display_app_resolution_"
private const val KEY_EXPERIMENTAL_VIRTUAL_DISPLAY_PROGRAM_WINDOW_RESOLUTION_PREFIX =
    "exp_virtual_display_program_window_resolution_"
private const val KEY_EXPERIMENTAL_VIRTUAL_DISPLAY_PROGRAM_WINDOW_AUTO_LAUNCH_PREFIX =
    "exp_virtual_display_program_window_auto_launch_"
private const val KEY_EXPERIMENTAL_VIRTUAL_DISPLAY_PROGRAM_WINDOW_SHOW_ICON_PREFIX =
    "exp_virtual_display_program_window_show_icon_"
private const val KEY_EXPERIMENTAL_VIRTUAL_DISPLAY_PROGRAM_WINDOW_TRANSPARENT_BACKGROUND_PREFIX =
    "exp_virtual_display_program_window_transparent_background_"
private const val KEY_AUTOMATION_RECIRC_AUTO_OFF_ENABLED = "automation_recirc_auto_off_enabled"
private const val KEY_AUTOMATION_RECIRC_AUTO_OFF_DELAY_SECONDS =
    "automation_recirc_auto_off_delay_seconds"
internal const val AUTOMATION_RECIRC_AUTO_OFF_DELAY_MIN_SECONDS = 1
internal const val AUTOMATION_RECIRC_AUTO_OFF_DELAY_MAX_SECONDS = 10
internal const val AUTOMATION_RECIRC_AUTO_OFF_DELAY_DEFAULT_SECONDS = 3
private const val KEY_AUTOMATION_DRIVE_MODE_SPEED_ENABLED =
    "automation_drive_mode_speed_enabled"
private const val KEY_AUTOMATION_DRIVE_MODE_ECO_SPEED_KMH =
    "automation_drive_mode_eco_speed_kmh"
private const val KEY_AUTOMATION_DRIVE_MODE_NOR_SPEED_KMH =
    "automation_drive_mode_nor_speed_kmh"
private const val KEY_AUTOMATION_DRIVE_MODE_ONLY_ECO_NOR =
    "automation_drive_mode_only_eco_nor"
internal const val AUTOMATION_DRIVE_MODE_ECO_SPEED_MIN_KMH = 0
internal const val AUTOMATION_DRIVE_MODE_NOR_SPEED_MIN_KMH = 5
internal const val AUTOMATION_DRIVE_MODE_SPEED_MAX_KMH = 100
internal const val AUTOMATION_DRIVE_MODE_ECO_SPEED_DEFAULT_KMH = 5
internal const val AUTOMATION_DRIVE_MODE_NOR_SPEED_DEFAULT_KMH = 20
private const val KEY_AUTOMATION_GAS_PEDAL_SPORT_ENABLED =
    "automation_gas_pedal_sport_enabled"
private const val KEY_AUTOMATION_GAS_PEDAL_ONLY_ECO_NOR =
    "automation_gas_pedal_only_eco_nor"
private const val KEY_AUTOMATION_GAS_PEDAL_SPORT_THRESHOLD_PERCENT =
    "automation_gas_pedal_sport_threshold_percent"
private const val KEY_AUTOMATION_GAS_PEDAL_NOR_THRESHOLD_PERCENT =
    "automation_gas_pedal_nor_threshold_percent"
private const val KEY_AUTOMATION_GAS_PEDAL_NOR_DELAY_SECONDS =
    "automation_gas_pedal_nor_delay_seconds"
internal const val AUTOMATION_GAS_PEDAL_THRESHOLD_MIN_PERCENT = 0
internal const val AUTOMATION_GAS_PEDAL_THRESHOLD_MAX_PERCENT = 100
internal const val AUTOMATION_GAS_PEDAL_SPORT_THRESHOLD_DEFAULT_PERCENT = 70
internal const val AUTOMATION_GAS_PEDAL_NOR_THRESHOLD_DEFAULT_PERCENT = 20
internal const val AUTOMATION_GAS_PEDAL_NOR_DELAY_MIN_SECONDS = 0
internal const val AUTOMATION_GAS_PEDAL_NOR_DELAY_MAX_SECONDS = 10
internal const val AUTOMATION_GAS_PEDAL_NOR_DELAY_DEFAULT_SECONDS = 5
private const val KEY_AUTOMATION_PARKING_RADAR_STOP_ENABLED =
    "automation_parking_radar_stop_enabled"
private const val KEY_AUTOMATION_SEAT_HEAT_STEP_DOWN_ENABLED =
    "automation_seat_heat_step_down_enabled"
private const val KEY_AUTOMATION_SEAT_HEAT_STEP_DOWN_TO_2_MINUTES =
    "automation_seat_heat_step_down_to_2_minutes"
private const val KEY_AUTOMATION_SEAT_HEAT_STEP_DOWN_TO_1_MINUTES =
    "automation_seat_heat_step_down_to_1_minutes"
private const val KEY_AUTOMATION_SEAT_HEAT_STEP_DOWN_TO_OFF_MINUTES =
    "automation_seat_heat_step_down_to_off_minutes"
internal const val AUTOMATION_SEAT_HEAT_STEP_DOWN_MIN_MINUTES = 1
internal const val AUTOMATION_SEAT_HEAT_STEP_DOWN_MAX_MINUTES = 30
internal const val AUTOMATION_SEAT_HEAT_STEP_DOWN_TO_2_DEFAULT_MINUTES = 10
internal const val AUTOMATION_SEAT_HEAT_STEP_DOWN_TO_1_DEFAULT_MINUTES = 10
internal const val AUTOMATION_SEAT_HEAT_STEP_DOWN_TO_OFF_DEFAULT_MINUTES = 10
private const val KEY_AUTOMATION_STARTUP_HEAT_ENABLED =
    "automation_startup_heat_enabled"
private const val KEY_AUTOMATION_STARTUP_HEAT_WINDSCREEN_ENABLED =
    "automation_startup_heat_windscreen_enabled"
private const val KEY_AUTOMATION_STARTUP_HEAT_WINDSCREEN_DEFROST_ENABLED =
    "automation_startup_heat_windscreen_defrost_enabled"
private const val KEY_AUTOMATION_STARTUP_HEAT_REAR_MIRRORS_ENABLED =
    "automation_startup_heat_rear_mirrors_enabled"
private const val KEY_AUTOMATION_STARTUP_HEAT_STEERING_WHEEL_ENABLED =
    "automation_startup_heat_steering_wheel_enabled"
private const val KEY_AUTOMATION_STARTUP_HEAT_SEAT_FL_ENABLED =
    "automation_startup_heat_seat_fl_enabled"
private const val KEY_AUTOMATION_STARTUP_HEAT_SEAT_FR_ENABLED =
    "automation_startup_heat_seat_fr_enabled"
private const val KEY_AUTOMATION_STARTUP_HEAT_SEAT_RL_ENABLED =
    "automation_startup_heat_seat_rl_enabled"
private const val KEY_AUTOMATION_STARTUP_HEAT_SEAT_RR_ENABLED =
    "automation_startup_heat_seat_rr_enabled"
private const val KEY_AUTOMATION_STARTUP_HEAT_SEAT_OUTSIDE_TEMP_C =
    "automation_startup_heat_seat_outside_temp_c"
private const val KEY_AUTOMATION_STARTUP_HEAT_SEAT_USE_INSIDE_TEMP =
    "automation_startup_heat_seat_use_inside_temp"
private const val KEY_AUTOMATION_STARTUP_HEAT_SEAT_INSIDE_TEMP_C =
    "automation_startup_heat_seat_inside_temp_c"
private const val KEY_AUTOMATION_STARTUP_HEAT_GLASS_OUTSIDE_TEMP_C =
    "automation_startup_heat_glass_outside_temp_c"
internal const val AUTOMATION_STARTUP_HEAT_SEAT_TEMP_MIN_C = 0
internal const val AUTOMATION_STARTUP_HEAT_SEAT_TEMP_MAX_C = 20
internal const val AUTOMATION_STARTUP_HEAT_SEAT_OUTSIDE_TEMP_DEFAULT_C = 10
internal const val AUTOMATION_STARTUP_HEAT_SEAT_INSIDE_TEMP_DEFAULT_C = 15
internal const val AUTOMATION_STARTUP_HEAT_GLASS_TEMP_MIN_C = -10
internal const val AUTOMATION_STARTUP_HEAT_GLASS_TEMP_MAX_C = 10
internal const val AUTOMATION_STARTUP_HEAT_GLASS_OUTSIDE_TEMP_DEFAULT_C = 3
private const val KEY_AUTOMATION_SUNSHADE_OPEN_ON_DRIVE_ENABLED =
    "automation_sunshade_open_on_drive_enabled"
private const val KEY_AUTOMATION_BRIGHT_SCREEN_ON_CAMERA_ENABLED =
    "automation_bright_screen_on_camera_enabled"
private const val KEY_AUTOMATION_PM25_FILTER_ENABLED =
    "automation_pm25_filter_enabled"
private const val KEY_AUTOMATION_PM25_FILTER_OFF_THRESHOLD =
    "automation_pm25_filter_off_threshold"
private const val KEY_AUTOMATION_PM25_FILTER_ON_THRESHOLD =
    "automation_pm25_filter_on_threshold"
internal const val AUTOMATION_PM25_FILTER_MIN = 1
internal const val AUTOMATION_PM25_FILTER_MAX = 200
internal const val AUTOMATION_PM25_FILTER_OFF_DEFAULT = 25
internal const val AUTOMATION_PM25_FILTER_ON_DEFAULT = 50
private const val KEY_VIRTUAL_DISPLAY_FREE_WINDOW_BOUNDS_PREFIX = "virtual_display_free_window_bounds_"
private const val KEY_EXPERIMENTAL_FLOATING_UI = "exp_floating_ui"
private const val KEY_FLOATING_UI_PANEL_TRANSPARENCY = "floating_ui_panel_transparency"
private const val KEY_FLOATING_UI_PANEL_TRANSPARENCY_LIGHT = "floating_ui_panel_transparency_light"
private const val KEY_FLOATING_UI_PANEL_TRANSPARENCY_DARK = "floating_ui_panel_transparency_dark"
private const val KEY_CONTENT_SATURATION_LIGHT = "content_saturation_light"
private const val KEY_CONTENT_SATURATION_DARK = "content_saturation_dark"
private const val KEY_FLOATING_UI_CARD_BORDER = "floating_ui_card_border"
private const val KEY_FLOATING_UI_CORNER_RADIUS = "floating_ui_corner_radius"
private const val KEY_EXPERIMENTAL_FLOATING_CORNERS_OVERLAY = "exp_floating_corners_overlay"
private const val KEY_EXPERIMENTAL_FLOATING_CORNERS_GLES = "exp_floating_corners_gles"
private const val KEY_SCREEN_OFF_DATE_FORMAT_MODE = "screen_off_date_format_mode"
private const val KEY_SCREEN_OFF_CLOCK_STYLE = "screen_off_clock_style"
internal const val DEFAULT_EXPERIMENTAL_VIRTUAL_DISPLAY_DPI = 160
internal val EXPERIMENTAL_VIRTUAL_DISPLAY_DPIS = listOf(120, 160, 200, 240)

internal fun normalizeExperimentalVirtualDisplayDpi(dpi: Int): Int =
    if (dpi in EXPERIMENTAL_VIRTUAL_DISPLAY_DPIS) dpi else DEFAULT_EXPERIMENTAL_VIRTUAL_DISPLAY_DPI

internal const val DEFAULT_EXPERIMENTAL_ROAD_ANIMATION_FPS = 30
internal val EXPERIMENTAL_ROAD_ANIMATION_FPS_OPTIONS = listOf(15, 20, 30)

internal fun normalizeExperimentalRoadAnimationFps(fps: Int): Int =
    if (fps in EXPERIMENTAL_ROAD_ANIMATION_FPS_OPTIONS) fps else DEFAULT_EXPERIMENTAL_ROAD_ANIMATION_FPS

internal enum class WindowManagerMode {
    OVERLAY_LAYERS,
    VIRTUAL_DISPLAYS,
}

internal enum class InterfaceStyleMode {
    CLASSIC,
    MODERN,
}

internal const val CONTENT_SATURATION_MIN = -50
internal const val CONTENT_SATURATION_MAX = 50
internal const val CONTENT_SATURATION_DEFAULT = 0

internal fun normalizeContentSaturation(percent: Int): Int =
    percent.coerceIn(CONTENT_SATURATION_MIN, CONTENT_SATURATION_MAX)

internal fun resolveInterfaceStyleMode(floatingUiEnabled: Boolean): InterfaceStyleMode =
    if (floatingUiEnabled) {
        InterfaceStyleMode.MODERN
    } else {
        InterfaceStyleMode.CLASSIC
    }

internal fun applyInterfaceStyleModePrefs(
    mode: InterfaceStyleMode,
    putBoolean: (key: String, value: Boolean) -> Unit,
) {
    when (mode) {
        InterfaceStyleMode.CLASSIC -> {
            putBoolean(KEY_EXPERIMENTAL_FLOATING_UI, false)
        }
        InterfaceStyleMode.MODERN -> {
            putBoolean(KEY_EXPERIMENTAL_FLOATING_UI, true)
            putBoolean(KEY_EXPERIMENTAL_FLOATING_CORNERS_GLES, false)
            putBoolean(KEY_EXPERIMENTAL_FLOATING_CORNERS_OVERLAY, true)
            putBoolean(KEY_FLOATING_UI_CARD_BORDER, false)
        }
    }
}

internal enum class VirtualDisplayDpiScaleLabel {
    SMALL,
    MEDIUM,
    LARGE,
    EXTRA_LARGE,
}

internal fun resolveVirtualDisplayDpiScaleLabel(dpi: Int): VirtualDisplayDpiScaleLabel =
    when (normalizeExperimentalVirtualDisplayDpi(dpi)) {
        120 -> VirtualDisplayDpiScaleLabel.SMALL
        200 -> VirtualDisplayDpiScaleLabel.LARGE
        240 -> VirtualDisplayDpiScaleLabel.EXTRA_LARGE
        else -> VirtualDisplayDpiScaleLabel.MEDIUM
    }

internal fun resolveWindowManagerMode(virtualDisplayMode: Boolean): WindowManagerMode =
    if (virtualDisplayMode) {
        WindowManagerMode.VIRTUAL_DISPLAYS
    } else {
        WindowManagerMode.OVERLAY_LAYERS
    }

internal fun applyWindowManagerModePrefs(
    mode: WindowManagerMode,
    putBoolean: (key: String, value: Boolean) -> Unit,
) {
    when (mode) {
        WindowManagerMode.OVERLAY_LAYERS -> {
            putBoolean(KEY_EXPERIMENTAL_VIRTUAL_DISPLAY_MODE, false)
            putBoolean(KEY_EXPERIMENTAL_HIDE_APPS_ON_HOME, true)
            putBoolean(KEY_EXPERIMENTAL_HOME_MOVE_TASK_TO_BACK, false)
            putBoolean(KEY_EXPERIMENTAL_HOME_WINDOWING_MODE, false)
        }
        WindowManagerMode.VIRTUAL_DISPLAYS -> {
            putBoolean(KEY_EXPERIMENTAL_VIRTUAL_DISPLAY_MODE, true)
            putBoolean(KEY_EXPERIMENTAL_VIRTUAL_DISPLAY_SURFACE_VIEW, true)
            putBoolean(KEY_EXPERIMENTAL_VIRTUAL_DISPLAY_ONE_APP_PER_DISPLAY, true)
            putBoolean(KEY_EXPERIMENTAL_VIRTUAL_DISPLAY_UNFOCUS_IME, true)
        }
    }
}

internal fun resolveExperimentalVirtualDisplayDpi(
    globalDpi: Int,
    perAppDpi: Int?,
    usePerAppDpi: Boolean,
): Int = if (usePerAppDpi && perAppDpi != null && perAppDpi in EXPERIMENTAL_VIRTUAL_DISPLAY_DPIS) {
    perAppDpi
} else {
    normalizeExperimentalVirtualDisplayDpi(globalDpi)
}

/**
 * DPI for a desktop program-window widget. Its own value has priority; until it is set,
 * the widget keeps inheriting the app/global DPI used by ordinary app shortcuts.
 */
internal fun resolveExperimentalVirtualDisplayProgramWindowDpi(
    globalDpi: Int,
    perAppDpi: Int?,
    perWindowDpi: Int?,
    usePerAppDpi: Boolean,
): Int = if (usePerAppDpi && perWindowDpi != null &&
    perWindowDpi in EXPERIMENTAL_VIRTUAL_DISPLAY_DPIS
) {
    perWindowDpi
} else {
    resolveExperimentalVirtualDisplayDpi(globalDpi, perAppDpi, usePerAppDpi)
}

internal enum class VirtualDisplayResolutionOption(
    val storageValue: String,
    val widthPx: Int,
    val heightPx: Int,
) {
    AUTO("auto", 0, 0),
    RES_1280X720("1280x720", 1280, 720),
    RES_1600X900("1600x900", 1600, 900),
    RES_1920X1080("1920x1080", 1920, 1080),
    ;

    val isCustom: Boolean get() = widthPx > 0 && heightPx > 0
}

internal val EXPERIMENTAL_VIRTUAL_DISPLAY_RESOLUTIONS =
    VirtualDisplayResolutionOption.values().toList()

internal fun normalizeExperimentalVirtualDisplayResolution(
    rawValue: String?,
): VirtualDisplayResolutionOption =
    EXPERIMENTAL_VIRTUAL_DISPLAY_RESOLUTIONS.firstOrNull { it.storageValue == rawValue }
        ?: VirtualDisplayResolutionOption.AUTO

internal fun resolveExperimentalVirtualDisplayResolution(
    perAppValue: String?,
    usePerAppResolution: Boolean,
): VirtualDisplayResolutionOption = if (usePerAppResolution) {
    normalizeExperimentalVirtualDisplayResolution(perAppValue)
} else {
    VirtualDisplayResolutionOption.AUTO
}

internal fun resolveExperimentalVirtualDisplayProgramWindowResolution(
    perAppValue: String?,
    perWindowValue: String?,
    usePerAppResolution: Boolean,
): VirtualDisplayResolutionOption = when {
    !usePerAppResolution -> VirtualDisplayResolutionOption.AUTO
    !perWindowValue.isNullOrBlank() -> normalizeExperimentalVirtualDisplayResolution(perWindowValue)
    else -> normalizeExperimentalVirtualDisplayResolution(perAppValue)
}

internal fun resolveVirtualDisplayBufferSize(
    viewWidth: Int,
    viewHeight: Int,
    resolution: VirtualDisplayResolutionOption,
): Pair<Int, Int> {
    val safeViewW = normalizeVirtualDisplayDimension(viewWidth)
    val safeViewH = normalizeVirtualDisplayDimension(viewHeight)
    return if (resolution.isCustom) {
        normalizeVirtualDisplayDimension(resolution.widthPx) to
            normalizeVirtualDisplayDimension(resolution.heightPx)
    } else {
        safeViewW to safeViewH
    }
}

internal fun toggleNewSettingsFavoriteId(
    currentIds: List<String>,
    settingId: String,
): List<String> {
    val trimmed = settingId.trim()
    if (trimmed.isEmpty()) return currentIds
    return if (trimmed in currentIds) {
        currentIds.filterNot { it == trimmed }
    } else {
        currentIds + trimmed
    }
}

internal fun moveNewSettingsFavoriteId(
    currentIds: List<String>,
    fromIndex: Int,
    toIndex: Int,
): List<String> {
    if (fromIndex == toIndex) return currentIds
    if (fromIndex !in currentIds.indices || toIndex !in currentIds.indices) return currentIds
    val mutable = currentIds.toMutableList()
    val item = mutable.removeAt(fromIndex)
    mutable.add(toIndex, item)
    return mutable
}

internal fun resolveNewSettingsCategoryOrder(
    savedOrder: List<String>,
    defaultOrder: List<String>,
): List<String> {
    if (defaultOrder.isEmpty()) return emptyList()
    val allowed = defaultOrder.toSet()
    val normalizedSaved = savedOrder
        .map { it.trim() }
        .filter { it in allowed }
        .distinct()
    val remaining = defaultOrder.filterNot { it in normalizedSaved }
    return normalizedSaved + remaining
}

private const val KEY_NEW_SETTINGS_FAVORITES = "new_settings_favorites"
private const val KEY_NEW_SETTINGS_CATEGORY_ORDER = "new_settings_category_order"
private const val KEY_NEW_SETTINGS_LAST_CATEGORY_ID = "new_settings_last_category_id"
private const val KEY_NEW_SETTINGS_LAST_SUBCATEGORY_ID = "new_settings_last_subcategory_id"
private const val KEY_BOOT_LOG_ENABLED = "boot_log_enabled"
private const val KEY_SEAT_MIRROR_LAUNCH_MODE = "seat_mirror_launch_mode"
private const val KEY_DISABLE_MEDIA_CARD_COVER_COLOR = "disable_media_card_cover_color"
private const val KEY_DOCK_ICON_SCALE = "dock_icon_scale"
private const val KEY_TOP_BAR_HEIGHT = "top_bar_height_dp"
private const val KEY_TOP_BAR_LEFT_INDICATORS_VISIBLE = "top_bar_left_indicators_visible"
private const val KEY_IGNORE_IDLE_FUEL = "ignore_idle_fuel"
private const val KEY_TOP_BAR_ITEMS = "top_bar_items"
private const val KEY_TOP_BAR_RIGHT_ITEMS = "top_bar_right_items"
internal val DEFAULT_TOP_BAR_ITEMS = listOf(
    "headlights", "mirrors", "rear_fog", "hdc", "pdc", "avm",
    "spacer_small_1794639492605", "combined_temp", "air_quality",
    "spacer_small_1794639527728", "avg_fuel", "fuel", "trip_cost", "trip_distance",
    "spacer_small_1794639591091", "engine_temp", "voltage"
)
internal val DEFAULT_TOP_BAR_RIGHT_ITEMS = listOf("connectivity", "time", "date")
private const val KEY_BOTTOM_BAR_HEIGHT = "bottom_bar_height_dp"
private const val KEY_CAR_MODEL_SCALE = "car_model_scale"
private const val KEY_CAR_MODEL_DRIVE_SCALE = "car_model_drive_scale"
private const val KEY_CAR_MODEL_VISIBLE = "car_model_visible"
private const val KEY_SIDEBAR_WIDTH = "sidebar_width_dp"
private const val KEY_CAMERA_SWITCH_MODE = "camera_switch_mode"
private const val KEY_CAMERA_ANIMATION_ENABLED = "camera_animation_enabled"
private const val KEY_TRUNK_LONG_PRESS_ENABLED = "trunk_long_press_enabled"
private const val KEY_TRUNK_REQUIRE_PARK = "trunk_require_park"
internal const val DEFAULT_TRUNK_REQUIRE_PARK = true
private const val KEY_AVM_CAMERA_ACTION = "avm_camera_action"
private const val KEY_CAMD_USE_STOCK_AVM = "camd_use_stock_avm"
internal const val DEFAULT_CAMD_USE_STOCK_AVM = true
private const val KEY_CAMD_STOCK_AVM_SIDE_CAMERAS_MIN_SPEED = "camd_stock_avm_side_cam_min_speed"
internal const val DEFAULT_CAMD_STOCK_AVM_SIDE_CAMERAS_MIN_SPEED = 3
private const val KEY_CAMD_AUTO_DISABLE_STOCK_AVM = "camd_auto_disable_stock_avm"
internal const val DEFAULT_CAMD_AUTO_DISABLE_STOCK_AVM = true
private const val KEY_CAMD_AUTO_AVM_ON_SPEED = "camd_auto_avm_on_speed"
private const val KEY_CAMD_AUTO_AVM_OFF_SPEED = "camd_auto_avm_off_speed"
internal const val DEFAULT_CAMD_AUTO_AVM_ON_SPEED = 5
internal const val DEFAULT_CAMD_AUTO_AVM_OFF_SPEED = 20
private const val KEY_CAMD_REVERSE_CAMERAS = "camd_reverse_cameras"
private const val KEY_CAMD_REVERSE_REAR_ONLY_CAMERA = "camd_reverse_rear_only_camera"
private const val KEY_CAMD_PDC_CAMERAS = "camd_pdc_cameras"
private const val KEY_CAMD_TURN_SIGNAL_CAMERAS = "camd_turn_signal_cameras"
internal const val DEFAULT_CAMD_TURN_SIGNAL_CAMERAS = true
private const val KEY_CAMD_SIDE_CAMERAS_SHAPE_CIRCLE = "camd_side_cameras_shape_circle"
internal const val DEFAULT_CAMD_SIDE_CAMERAS_SHAPE_CIRCLE = true
private const val KEY_CAMD_SIDE_CAMERAS_RECT_CORNERS = "camd_side_cameras_rect_corners"
internal const val DEFAULT_CAMD_SIDE_CAMERAS_RECT_CORNERS = false
private const val KEY_CAMD_TURN_SIGNAL_LEFT_PRESET = "camd_turn_signal_left_preset"
private const val KEY_CAMD_TURN_SIGNAL_RIGHT_PRESET = "camd_turn_signal_right_preset"
private const val KEY_CAMD_SIDE_CAMERAS_SIZE_ADJUSTMENT = "camd_side_cameras_size_adjustment"
internal const val DEFAULT_CAMD_SIDE_CAMERAS_SIZE_ADJUSTMENT = 0
private const val KEY_CAMD_LOW_SPEED_SIDE_CAMERAS = "camd_low_speed_side_cameras"
internal const val DEFAULT_CAMD_LOW_SPEED_SIDE_CAMERAS = false
private const val KEY_CAMD_LOW_SPEED_THRESHOLD = "camd_low_speed_threshold"
private const val KEY_CAMD_LOW_SPEED_SIDE_TRIGGER = "camd_low_speed_side_trigger"
private const val KEY_CAMD_LOW_SPEED_SIDE_WIDTH_PERCENT = "camd_low_speed_side_width_percent"
private const val KEY_CAMD_LOW_SPEED_LEFT_PRESET = "camd_low_speed_left_preset"
private const val KEY_CAMD_LOW_SPEED_RIGHT_PRESET = "camd_low_speed_right_preset"
private const val KEY_CAMD_LOW_SPEED_STEER_OFF_ANGLE = "camd_low_speed_steer_off_angle"
private const val KEY_CAMD_LOW_SPEED_STEER_ON_ANGLE = "camd_low_speed_steer_on_angle"

private const val KEY_CAMD_WIDGET_ENABLED = "camd_widget_enabled"
private const val KEY_CAMD_WIDGET_X_RATIO = "camd_widget_x_ratio"
private const val KEY_CAMD_WIDGET_Y_RATIO = "camd_widget_y_ratio"
private const val KEY_CAMD_WIDGET_LR_LEFT_PRESET = "camd_widget_lr_left_preset"
private const val KEY_CAMD_WIDGET_LR_RIGHT_PRESET = "camd_widget_lr_right_preset"
private const val KEY_CAMD_WIDGET_UD_TOP_PRESET = "camd_widget_ud_top_preset"
private const val KEY_CAMD_WIDGET_UD_BOTTOM_PRESET = "camd_widget_ud_bottom_preset"

const val DEFAULT_CAMD_TURN_SIGNAL_LEFT_PRESET = "dcl_left_blind_zone"
const val DEFAULT_CAMD_TURN_SIGNAL_RIGHT_PRESET = "dcl_right_blind_zone"
const val DEFAULT_CAMD_LOW_SPEED_LEFT_PRESET = ""
const val DEFAULT_CAMD_LOW_SPEED_RIGHT_PRESET = ""
const val DEFAULT_CAMD_WIDGET_LR_LEFT_PRESET = "dcl_left_side"
const val DEFAULT_CAMD_WIDGET_LR_RIGHT_PRESET = "dcl_right_side"
const val DEFAULT_CAMD_WIDGET_UD_TOP_PRESET = "dcl_front"
const val DEFAULT_CAMD_WIDGET_UD_BOTTOM_PRESET = "dcl_rear"

private const val KEY_CAMD_RECORDER_ENABLED = "camd_recorder_enabled"

internal const val DEFAULT_CAMD_RECORDER_ENABLED = false

private const val DEFAULT_CAMD_WIDGET_X_RATIO = 0.82f
private const val DEFAULT_CAMD_WIDGET_Y_RATIO = 0.50f

const val CAMD_LOW_SPEED_TRIGGER_TURN_SIGNALS = "turn_signals"
const val CAMD_LOW_SPEED_TRIGGER_STEERING = "steering_wheel"
const val CAMD_LOW_SPEED_TRIGGER_BOTH = "both"

private const val DEFAULT_CAMD_LOW_SPEED_THRESHOLD = 20
private const val DEFAULT_CAMD_LOW_SPEED_SIDE_WIDTH_PERCENT = 30
private const val DEFAULT_CAMD_LOW_SPEED_STEER_OFF_ANGLE = 20
private const val DEFAULT_CAMD_LOW_SPEED_STEER_ON_ANGLE = 30
private const val KEY_PDC_VISUAL_MODE = "pdc_visual_mode"
private const val KEY_EDGE_GESTURES_ENABLED = "edge_gestures_enabled"
private const val KEY_EDGE_GESTURES_WIDTH = "edge_gestures_width_dp"
private const val KEY_EDGE_GESTURE_ACTION_LEFT = "edge_gesture_action_left"
private const val KEY_EDGE_GESTURE_ACTION_RIGHT = "edge_gesture_action_right"
private const val KEY_EDGE_GESTURE_ACTION_BOTTOM = "edge_gesture_action_bottom"
private const val KEY_EDGE_GESTURE_ACTION_TOP = "edge_gesture_action_top"

internal const val EDGE_GESTURE_ACTION_NONE = "none"
internal const val EDGE_GESTURE_ACTION_HOME = "home"
internal const val EDGE_GESTURE_ACTION_BACK = "back"
internal const val EDGE_GESTURE_ACTION_PREVIOUS_APP = "undo"
internal const val EDGE_GESTURE_ACTION_CLOSE_ALL = "close_all"
internal const val EDGE_GESTURE_ACTION_SHADE = "top_shade"
internal const val EDGE_GESTURE_ACTION_SCREEN_OFF = "screen_off"

const val PDC_VISUAL_ARCS = 0
const val PDC_VISUAL_CLASSIC = 1
const val PDC_VISUAL_OFF = 2
private const val KEY_NAV_BUTTONS_VISIBLE = "nav_buttons_visible"
private const val KEY_CLIMATE_VISIBLE = "climate_controls_visible"
private const val KEY_CLIMATE_SCALE = "climate_controls_scale"
private const val KEY_CLIMATE_CARD_BG_VISIBLE = "climate_card_bg_visible"
private const val KEY_CLIMATE_TEMP_COLOR_INDICATION = "climate_temp_color_indication"
private const val KEY_FLOATING_HOME_VISIBLE = "floating_home_visible"
private const val KEY_FLOATING_HOME_SIZE = "floating_home_size_dp"
private const val KEY_ADAS_DISTANCE_TEXT_SIZE = "adas_distance_text_size"
private const val KEY_ADAS_ICON_SCALE = "adas_icon_scale"
private const val KEY_ADAS_ACC_BY_SPEED_LIMIT_ENABLED = "adas_acc_by_speed_limit_enabled"
private const val KEY_ADAS_ACC_SPEED_OFFSET = "adas_acc_speed_offset"
private const val KEY_ADAS_DISTANCE_LABEL_OFFSET = "adas_distance_label_offset"
private const val KEY_ADAS_DISTANCE_LABEL_OFFSET_PERCENT = "adas_distance_label_offset_percent"
private const val KEY_ADAS_LEAD_CAR_MIN_DIST_OFFSET_PERCENT = "adas_lead_car_min_dist_offset_percent"
private const val KEY_ADAS_LEAD_CAR_MIN_DIST_GAP_DP = "adas_lead_car_min_dist_gap_dp"
const val DEFAULT_ADAS_LEAD_CAR_MIN_DIST_GAP_DP = 20f
const val CAR_TRANSITION_ANIM_CLASSIC = 0
const val CAR_TRANSITION_ANIM_SIDE_FLIP = 1
const val CAR_TRANSITION_ANIM_FORWARD_FLIP = 2
const val CAR_TRANSITION_ANIM_DRIVE_AWAY = 3
private const val KEY_BACKFLIP_ANIMATION_ENABLED = "backflip_animation_enabled"
private const val KEY_CAR_TRANSITION_ANIM_MODE = "car_model_transition_anim_mode"
private const val KEY_ADAS_PANEL_VISIBLE = "adas_panel_visible"
private const val KEY_ADAS_ALERTS_IN_LEFT_PANEL = "adas_alerts_in_left_panel"
private const val KEY_ADAS_BSD_ALERT_OVERLAY = "adas_bsd_alert_overlay_enabled"
private const val KEY_ADAS_COMPASS_WIDGET_ENABLED = "adas_compass_widget_enabled"
private const val KEY_ADAS_COMPASS_Y_RATIO = "adas_compass_y_ratio"
private const val KEY_ADAS_COMPASS_TEXT_SCALE_PERCENT = "adas_compass_text_scale_percent"
const val DEFAULT_ADAS_COMPASS_Y_RATIO = 0.38f
private const val KEY_SEAT_MEMORY_ADAS_PANEL_ENABLED = "seat_memory_adas_panel_enabled"
private const val KEY_SEAT_MEMORY_PRESET_1_NAME = "seat_memory_preset_1_name"
private const val KEY_SEAT_MEMORY_PRESET_2_NAME = "seat_memory_preset_2_name"
private const val KEY_SEAT_MEMORY_PRESET_3_NAME = "seat_memory_preset_3_name"
private const val KEY_SEAT_MEMORY_BUTTON_OFFSET_X = "seat_memory_button_offset_x_dp"
private const val KEY_SEAT_MEMORY_BUTTON_OFFSET_Y = "seat_memory_button_offset_y_dp"
private const val KEY_PASSENGER_SEAT_BUTTON_ENABLED = "passenger_seat_button_enabled"
private const val KEY_PASSENGER_SEAT_BUTTON_OFFSET_X = "passenger_seat_button_offset_x_dp"
private const val KEY_PASSENGER_SEAT_BUTTON_OFFSET_Y = "passenger_seat_button_offset_y_dp"
private const val KEY_SPEED_LIMIT_X_RATIO = "speed_limit_x_ratio"
private const val KEY_SPEED_LIMIT_Y_RATIO = "speed_limit_y_ratio"
private const val KEY_GEARBOX_TYPE_IS_6DCT = "gearbox_type_is_6dct"
private const val KEY_GEARBOX_TYPE = "launcher_gearbox_type"
private const val KEY_CRUISE_TYPE = "cruise_control_type"
private const val KEY_HEAD_UNIT_ANDROID_VERSION = "head_unit_android_version"
private const val KEY_INITIAL_VEHICLE_SETUP_COMPLETED = "initial_vehicle_setup_completed"
internal const val CRUISE_TYPE_ADAPTIVE = 0
internal const val CRUISE_TYPE_CONVENTIONAL = 1
private const val KEY_CRUISE_ENGAGE_ACTION = "cruise_engage_action"
internal const val CRUISE_ENGAGE_ACTION_NONE = 0
internal const val CRUISE_ENGAGE_ACTION_PRESETS = 1
internal const val CRUISE_ENGAGE_ACTION_SMART_ACC = 2
private const val KEY_FUEL_SHOWS_RANGE = "fuel_shows_range"
private const val KEY_FULLSCREEN = "fullscreen_packages"
private const val KEY_FULL_WIDTH = "full_width_packages"
private const val KEY_FREE_WINDOW = "free_window_packages"
private const val KEY_BOTTOM_SLOTS_UNIFIED = "bottom_slots_unified"
private const val KEY_DOCK_SECOND_ROW_ENABLED = "dock_second_row_enabled"
private const val KEY_DOCK_COLUMNS = "dock_columns"
private const val KEY_ASSIST_PRESETS_ACTIVE_TAB = "assist_presets_active_tab"
private const val KEY_HOME_CURRENT_PAGE = "home_current_page"
private const val KEY_HOME_AUTO_PAGE_SWITCH_ENABLED = "home_auto_page_switch_enabled"
private const val KEY_HOME_AUTO_PAGE_PARK_START = "home_auto_page_park_start"
private const val KEY_HOME_AUTO_PAGE_DRIVE = "home_auto_page_drive"
private const val KEY_HOME_AUTO_PAGE_PARK_RETURN = "home_auto_page_park_return"
private const val KEY_HOME_WHEEL_PAGE_SWITCH_ENABLED = "home_wheel_page_switch_enabled"
private const val KEY_HOME_WHEEL_PAGE_SWITCH_PAGES = "home_wheel_page_switch_pages"
private const val KEY_GRID_COLUMNS = "home_grid_columns"
private const val KEY_GRID_ROWS = "home_grid_rows"
private const val KEY_GRID_ROW_SPACING = "home_grid_row_spacing"
private const val KEY_GRID_CELL_SPACING = "home_grid_cell_spacing"
private const val KEY_HOME_ICON_SCALE = "home_icon_scale"
private const val KEY_WALLPAPER_DARK_URI = "wallpaper_dark_uri"
private const val KEY_WALLPAPER_LIGHT_URI = "wallpaper_light_uri"
private const val KEY_WALLPAPER_SCALE_MODE = "wallpaper_scale_mode"
private const val KEY_WALLPAPER_AMBILIGHT_MODE = "wallpaper_ambilight_mode"
private const val KEY_WALLPAPER_AMBILIGHT_ANIMATE_LIVE = "wallpaper_ambilight_animate_live"
private const val KEY_WALLPAPER_AMBILIGHT_ANIMATE_LIVE_FPS = "wallpaper_ambilight_animate_live_fps"

internal const val GRID_SLOTS_TOTAL_COUNT = 20

internal val DEFAULT_BOTTOM_SLOTS_UNIFIED: List<String?> = listOf(
    null,                  // Slot 0 (1st cell left): Reserved for floating Home button
    "all_apps",            // Slot 1
    "car_dialer",          // Slot 2
    null,                  // Slot 3
    "windscreen_heat",     // Slot 4
    "steering_heat",       // Slot 5
    "seat_heat_left",      // Slot 6
    "temp_driver",         // Slot 7
    null,                  // Slot 8 absorbed by temp_driver
    "hvac_auto",           // Slot 9
    "hvac_fan_speed",      // Slot 10
    "hvac_sync",           // Slot 11
    "temp_pass",           // Slot 12
    null,                  // Slot 13 absorbed by temp_pass
    "seat_heat_right",     // Slot 14
    "front_defrost",       // Slot 15
    "rear_defrost",        // Slot 16
    "hvac_fan_direction",  // Slot 17
    "recirc",              // Slot 18
    "hvac_pm25",           // Slot 19
)

internal const val DEFAULT_BOTTOM_SLOTS_PRESET_GENERAL =
    "null,null,audio_volume,temp_driver,home_nav,hvac_auto,hvac_fan_direction,temp_pass,null,hvac_fan_speed,seat_vent_left,steering_heat,windscreen_heat,hvac_pm25,front_defrost,rear_defrost,null,undo_nav,null,null"
internal const val DEFAULT_BOTTOM_SLOTS_PRESET_SUMMER =
    "null,undo_nav,null,temp_pass,null,seat_vent_left,null,null,hvac_ac,recirc,hvac_auto,hvac_fan_speed,hvac_fan_direction,null,null,null,null,seat_vent_right,temp_driver,null"
internal const val DEFAULT_BOTTOM_SLOTS_PRESET_WINTER =
    "null,null,audio_volume,temp_driver,null,hvac_auto,hvac_fan_direction,temp_pass,null,hvac_fan_speed,seat_vent_left,steering_heat,windscreen_heat,hvac_pm25,front_defrost,rear_defrost,null,undo_nav,null,null"

fun defaultBottomSlotsPreset(presetKey: String): String? = when (presetKey) {
    "general" -> DEFAULT_BOTTOM_SLOTS_PRESET_GENERAL
    "summer" -> DEFAULT_BOTTOM_SLOTS_PRESET_SUMMER
    "winter" -> DEFAULT_BOTTOM_SLOTS_PRESET_WINTER
    else -> null
}

enum class LauncherAppLaunchMode(val code: String) {
    EMBEDDED("embedded"),
    FULL_WIDTH("full_width"),
    FREE_WINDOW("free_window"),
    FULLSCREEN("fullscreen");

    companion object {
        fun fromCode(code: String?): LauncherAppLaunchMode = when (code) {
            FULL_WIDTH.code -> FULL_WIDTH
            FREE_WINDOW.code -> FREE_WINDOW
            FULLSCREEN.code -> FULLSCREEN
            else -> EMBEDDED
        }
    }
}

enum class ExperimentalPlayerLaunchMode(val code: String) {
    DISABLED("disabled"),
    MICRO_WINDOW("micro_window"),
    MEDIA_BROWSER_SERVICE("media_browser_service"),
    MEDIA_BUTTON_BROADCAST("media_button_broadcast"),
    NO_ANIMATION_RAPID_CLOSE("no_animation_rapid_close");

    companion object {
        fun fromCode(code: String?): ExperimentalPlayerLaunchMode =
            values().firstOrNull { it.code == code } ?: MEDIA_BUTTON_BROADCAST
    }
}

enum class SeatAndMirrorLaunchMode(val code: String) {
    EMBEDDED("embedded"),
    FULLSCREEN("fullscreen"),
    OVERLAY("overlay");

    companion object {
        fun fromCode(code: String?): SeatAndMirrorLaunchMode =
            entries.firstOrNull { it.code == code } ?: EMBEDDED
    }
}

enum class WallpaperScaleMode(val code: Int) {
    FILL_WIDTH(1),
    FILL_HEIGHT(2),
    FILL_BOUNDS(0),
    FILL_CROP(3);

    companion object {
        fun fromCode(code: Int): WallpaperScaleMode = when (code) {
            0 -> FILL_BOUNDS
            2 -> FILL_HEIGHT
            3 -> FILL_CROP
            else -> FILL_WIDTH
        }
    }
}

enum class WallpaperAmbilightMode(val code: Int) {
    OFF(0),
    EDGE_GRADIENT(1),
    BLURRED_WALLPAPER(2);

    companion object {
        fun fromCode(code: Int): WallpaperAmbilightMode = when (code) {
            1, 2 -> EDGE_GRADIENT
            else -> OFF
        }
    }
}

enum class LauncherTireBadgeShape(val code: String) {
    RECTANGLE("rectangle"),
    ROUND("round");

    companion object {
        fun fromCode(code: String?): LauncherTireBadgeShape = when (code) {
            RECTANGLE.code -> RECTANGLE
            else -> ROUND
        }
    }
}
internal val WALLPAPER_AMBILIGHT_LIVE_FPS_OPTIONS = listOf(4, 8, 15)
internal const val WALLPAPER_AMBILIGHT_LIVE_FPS_DEFAULT = 8

internal fun normalizeWallpaperAmbilightLiveFps(fps: Int): Int =
    WALLPAPER_AMBILIGHT_LIVE_FPS_OPTIONS.minByOrNull { kotlin.math.abs(it - fps) }
        ?: WALLPAPER_AMBILIGHT_LIVE_FPS_DEFAULT

internal fun wallpaperAmbilightSampleIntervalMs(fps: Int): Long =
    when (normalizeWallpaperAmbilightLiveFps(fps)) {
        4 -> 250L
        15 -> 67L
        else -> 125L
    }

internal const val MEDIA_CARD_ALPHA_DEFAULT = 0.79613615f
internal const val MEDIA_CARD_ALPHA_MIN = 0.40f
internal const val MEDIA_CARD_ALPHA_MAX = 1.00f
internal const val MEDIA_CARD_HEIGHT_SCALE_DEFAULT = 1.00f
internal const val MEDIA_CARD_HEIGHT_SCALE_MIN = 0.50f
internal const val MEDIA_CARD_HEIGHT_SCALE_MAX = 1.00f
internal const val NAV_BG_MINIMAP_TRANSPARENCY_DEFAULT = 30
internal const val NAV_BG_MINIMAP_TRANSPARENCY_MIN = 0
internal const val NAV_BG_MINIMAP_TRANSPARENCY_MAX = 100
internal const val NAV_BG_MINIMAP_HEIGHT_DEFAULT_DP = 180
internal const val NAV_BG_MINIMAP_HEIGHT_MIN_DP = 150
internal const val NAV_BG_MINIMAP_HEIGHT_MAX_DP = 600
internal const val NAV_BG_MINIMAP_HEIGHT_STEP_DP = 5
internal const val NAV_BG_MINIMAP_RESOLUTION_DEFAULT_PERCENT = 100
internal const val NAV_BG_MINIMAP_RESOLUTION_MIN_PERCENT = 50
internal const val NAV_BG_MINIMAP_RESOLUTION_MAX_PERCENT = 100
internal const val NAV_BG_MINIMAP_RESOLUTION_STEP_PERCENT = 5
internal const val NAV_BG_MINIMAP_FILTER_QUALITY_LOW = 0
internal const val NAV_BG_MINIMAP_FILTER_QUALITY_HIGH = 1
internal const val NAV_BG_MINIMAP_FILTER_QUALITY_DEFAULT = NAV_BG_MINIMAP_FILTER_QUALITY_LOW
internal const val NAV_BG_LANES_OR_TURN_SCALE_DEFAULT_PERCENT = 0
internal const val NAV_BG_LANES_OR_TURN_SCALE_MIN_PERCENT = -50
internal const val NAV_BG_LANES_OR_TURN_SCALE_MAX_PERCENT = 100
internal const val NAV_BG_LANES_OR_TURN_SCALE_STEP_PERCENT = 5
internal const val ADAS_COMPASS_TEXT_SCALE_DEFAULT_PERCENT = 0
internal const val ADAS_COMPASS_TEXT_SCALE_MIN_PERCENT = -50
internal const val ADAS_COMPASS_TEXT_SCALE_MAX_PERCENT = 50
internal const val ADAS_COMPASS_TEXT_SCALE_STEP_PERCENT = 5
internal const val DOCK_ICON_SCALE_DEFAULT = 1.00f
internal const val DOCK_ICON_SCALE_MIN = 1.00f
internal const val DOCK_ICON_SCALE_MAX = 2.00f
internal const val DOCK_COLUMNS_DEFAULT = 20
internal const val DOCK_COLUMNS_MIN = 10
internal const val DOCK_COLUMNS_MAX = 20
internal const val TOP_BAR_HEIGHT_DEFAULT = 40
internal const val TOP_BAR_HEIGHT_MIN = 28
internal const val TOP_BAR_HEIGHT_MAX = 72
internal const val BOTTOM_BAR_HEIGHT_DEFAULT = 65
internal const val BOTTOM_BAR_HEIGHT_MIN = 48
internal const val BOTTOM_BAR_HEIGHT_MAX = 110
internal const val FLOATING_HOME_SIZE_DEFAULT = 65
internal const val FLOATING_HOME_SIZE_MIN = 32
internal const val FLOATING_HOME_SIZE_MAX = 150
internal const val CAR_MODEL_SCALE_DEFAULT = 1.804931f
internal const val CAR_MODEL_SCALE_MIN = 1.00f
internal const val CAR_MODEL_SCALE_MAX = 2.50f
internal const val CAR_MODEL_DRIVE_SCALE_DEFAULT = 1.10f
internal const val CAR_MODEL_DRIVE_SCALE_MIN = 1.00f
internal const val CAR_MODEL_DRIVE_SCALE_MAX = 2.00f
internal const val SIDEBAR_WIDTH_DEFAULT = 300
internal const val SIDEBAR_WIDTH_MIN = 240
internal const val SIDEBAR_WIDTH_MAX = 400
internal const val CAMERA_SWITCH_MODE_PAS_AND_PARK = 0
internal const val CAMERA_SWITCH_MODE_DRIVE_AND_PARK = 1
internal const val CAMERA_SWITCH_MODE_DEFAULT = CAMERA_SWITCH_MODE_DRIVE_AND_PARK
internal const val AVM_CAMERA_ACTION_DO_NOTHING = 0
internal const val AVM_CAMERA_ACTION_CLOSE_APPS = 1
internal const val AVM_CAMERA_ACTION_MINIMIZE_APPS = 2
internal const val AVM_CAMERA_ACTION_DEFAULT = AVM_CAMERA_ACTION_MINIMIZE_APPS
internal const val ADAS_DISTANCE_TEXT_SIZE_DEFAULT = 25
internal const val ADAS_DISTANCE_TEXT_SIZE_MIN = 20
internal const val ADAS_DISTANCE_TEXT_SIZE_MAX = 40
internal const val ADAS_ICON_SCALE_DEFAULT = 100
internal const val ADAS_ICON_SCALE_MIN = 100
internal const val ADAS_ICON_SCALE_MAX = 200
internal const val ADAS_ACC_SPEED_OFFSET_DEFAULT = 20
internal const val ADAS_ACC_SPEED_OFFSET_MIN = 0
internal const val ADAS_ACC_SPEED_OFFSET_MAX = 20
internal const val SPEED_LIMIT_WARNING_SOUND_OFFSET_DEFAULT = 20
internal const val SPEED_LIMIT_WARNING_SOUND_OFFSET_MIN = 0
internal const val SPEED_LIMIT_WARNING_SOUND_OFFSET_MAX = 30
internal const val SPEED_LIMIT_WARNING_SOUND_CHANNEL_MEDIA = "media"
internal const val SPEED_LIMIT_WARNING_SOUND_CHANNEL_NAVIGATION = "navigation"
internal const val SPEED_LIMIT_WARNING_SOUND_CHANNEL_DEFAULT = SPEED_LIMIT_WARNING_SOUND_CHANNEL_MEDIA
internal const val ADAS_DISTANCE_LABEL_OFFSET_DEFAULT = 0.50f
internal const val ADAS_DISTANCE_LABEL_OFFSET_MIN = 0.00f
internal const val ADAS_DISTANCE_LABEL_OFFSET_MAX = 1.00f
internal const val CLIMATE_SCALE_DEFAULT = 1.3485069f
internal const val CLIMATE_SCALE_MIN = 1.05f
internal const val CLIMATE_SCALE_MAX = 1.70f
internal const val HOME_PAGE_COUNT = 3
internal const val HOME_PAGE_DEFAULT = 0
internal const val HOME_WHEEL_PAGES_1_2_3 = "1-2-3"
internal const val HOME_WHEEL_PAGES_1_2 = "1-2"
internal const val HOME_WHEEL_PAGES_1_3 = "1-3"
internal const val HOME_WHEEL_PAGES_2_3 = "2-3"
internal const val DEFAULT_HOME_WHEEL_PAGES = HOME_WHEEL_PAGES_1_2_3
internal const val GRID_COLUMNS_DEFAULT = 13
internal const val GRID_COLUMNS_MIN = 6
internal const val GRID_COLUMNS_MAX = 16
internal const val GRID_ROWS_DEFAULT = 8
internal const val GRID_ROWS_MIN = 4
internal const val GRID_ROWS_MAX = 14
internal const val GRID_ROW_SPACING_DEFAULT = 21
internal const val GRID_ROW_SPACING_MIN = 0
internal const val GRID_ROW_SPACING_MAX = 32
internal const val GRID_CELL_SPACING_DEFAULT = 20
internal const val GRID_CELL_SPACING_MIN = 8
internal const val GRID_CELL_SPACING_MAX = 60
internal const val HOME_ICON_SCALE_DEFAULT = 1.80f
internal const val HOME_ICON_SCALE_MIN = 0.60f
internal const val HOME_ICON_SCALE_MAX = 1.80f
internal val CRUISE_PRESET_DEFAULTS_KMH = listOf(80, 100, 110, 130)
internal const val CRUISE_PRESET_MIN_KMH = 30
internal const val CRUISE_PRESET_MAX_KMH = 160
internal const val CRUISE_PRESET_STEP_KMH = 1
private const val KEY_CRUISE_PRESETS = "cruise_presets_kmh"
private const val KEY_LAST_CRUISE_SPEED = "last_cruise_speed_kmh"
private const val KEY_CRUISE_PANEL_VISIBLE = "cruise_panel_visible"
private const val KEY_CRUISE_PANEL_POSITION = "cruise_panel_position"
private const val KEY_SWAP_TOP_BOTTOM_PANELS = "swap_top_bottom_panels"
private const val KEY_DRIVE_MODE_BAR_VISIBLE = "drive_mode_bar_visible"
private const val KEY_ASSIST_PANEL_VISIBLE = "assist_panel_visible"
private const val KEY_BODY_CONTROLS_PANEL_VISIBLE = "body_controls_panel_visible"
private const val KEY_CAMD_CONTROLS_PANEL_VISIBLE = "camd_controls_panel_visible"
private const val KEY_CAR_COLOR_PANEL_VISIBLE = "car_color_panel_visible"
private const val KEY_CLASSIC_SPEED_LIMIT_VISIBLE = "classic_speed_limit_visible"
private const val KEY_SPEED_LIMIT_WARNING_SOUND_ENABLED = "speed_limit_warning_sound_enabled"
private const val KEY_SPEED_LIMIT_WARNING_SOUND_OFFSET = "speed_limit_warning_sound_offset"
private const val KEY_SPEED_LIMIT_WARNING_SOUND_CHANNEL = "speed_limit_warning_sound_channel"
private const val KEY_TSR_SYSTEM_ENABLED = "tsr_system_enabled"
private const val KEY_NAV_MANEUVER_VISIBLE = "nav_maneuver_visible"
private const val KEY_NAV_STREET_VISIBLE = "nav_street_visible"
private const val KEY_NAV_SPEED_VISIBLE = "nav_speed_visible"
private const val KEY_NAV_TRAFFIC_LIGHT_VISIBLE = "nav_traffic_light_visible"
private const val KEY_NAV_TEXT_VISIBLE = "nav_text_visible"

private const val KEY_NAV_MANEUVER_X_RATIO = "nav_maneuver_x_ratio"
private const val KEY_NAV_MANEUVER_Y_RATIO = "nav_maneuver_y_ratio"
private const val KEY_NAV_STREET_X_RATIO = "nav_street_x_ratio"
private const val KEY_NAV_STREET_Y_RATIO = "nav_street_y_ratio"
private const val KEY_NAV_SPEED_X_RATIO = "nav_speed_x_ratio"
private const val KEY_NAV_SPEED_Y_RATIO = "nav_speed_y_ratio"
private const val KEY_NAV_TRAFFIC_LIGHT_X_RATIO = "nav_traffic_light_x_ratio"
private const val KEY_NAV_TRAFFIC_LIGHT_Y_RATIO = "nav_traffic_light_y_ratio"
private const val KEY_NAV_TEXT_X_RATIO = "nav_text_x_ratio"
private const val KEY_NAV_TEXT_Y_RATIO = "nav_text_y_ratio"
private const val KEY_NAV_TRAFFIC_LIGHT_SCALE = "nav_traffic_light_scale"
private const val KEY_NAV_BG_MANEUVER_VISIBLE = "nav_bg_maneuver_visible"
private const val KEY_NAV_BG_MANEUVER_X_RATIO = "nav_bg_maneuver_x_ratio"
private const val KEY_NAV_BG_MANEUVER_Y_RATIO = "nav_bg_maneuver_y_ratio"
private const val KEY_NAV_BG_ETA_VISIBLE = "nav_bg_eta_visible"
private const val KEY_NAV_BG_ETA_X_RATIO = "nav_bg_eta_x_ratio"
private const val KEY_NAV_BG_ETA_Y_RATIO = "nav_bg_eta_y_ratio"
private const val KEY_NAV_BG_LANES_VISIBLE = "nav_bg_lanes_visible"
private const val KEY_NAV_BG_LANES_X_RATIO = "nav_bg_lanes_x_ratio"
private const val KEY_NAV_BG_LANES_Y_RATIO = "nav_bg_lanes_y_ratio"
private const val KEY_NAV_BG_TRAFFIC_LIGHT_VISIBLE = "nav_bg_traffic_light_visible"
private const val KEY_NAV_BG_TRAFFIC_LIGHT_X_RATIO = "nav_bg_traffic_light_x_ratio"
private const val KEY_NAV_BG_TRAFFIC_LIGHT_Y_RATIO = "nav_bg_traffic_light_y_ratio"
private const val KEY_NAV_BG_MINIMAP_VISIBLE = "nav_bg_minimap_visible"
private const val KEY_NAV_BG_MINIMAP_X_RATIO = "nav_bg_minimap_x_ratio"
private const val KEY_NAV_BG_MINIMAP_Y_RATIO = "nav_bg_minimap_y_ratio"
private const val KEY_NAV_BG_MINIMAP_TRANSPARENCY = "nav_bg_minimap_transparency"
private const val KEY_NAV_BG_MINIMAP_HEIGHT_DP = "nav_bg_minimap_height_dp"
private const val KEY_NAV_BG_MINIMAP_3D_ENABLED = "nav_bg_minimap_3d_enabled"
private const val KEY_NAV_BG_MINIMAP_AUTO_ZOOM_ENABLED = "nav_bg_minimap_auto_zoom_enabled"
private const val KEY_NAV_BG_MINIMAP_HIDE_ON_ACC = "nav_bg_minimap_hide_on_acc"
private const val KEY_NAV_BG_MINIMAP_RESOLUTION_PERCENT = "nav_bg_minimap_resolution_percent"
private const val KEY_NAV_BG_MINIMAP_FILTER_QUALITY = "nav_bg_minimap_filter_quality"
private const val KEY_NAV_BG_NEXT_TURN_VISIBLE = "nav_bg_next_turn_visible"
private const val KEY_NAV_BG_NEXT_TURN_X_RATIO = "nav_bg_next_turn_x_ratio"
private const val KEY_NAV_BG_NEXT_TURN_Y_RATIO = "nav_bg_next_turn_y_ratio"
private const val KEY_NAV_BG_LANES_OR_TURN_VISIBLE = "nav_bg_lanes_or_turn_visible"
private const val KEY_NAV_BG_LANES_OR_TURN_X_RATIO = "nav_bg_lanes_or_turn_x_ratio"
private const val KEY_NAV_BG_LANES_OR_TURN_Y_RATIO = "nav_bg_lanes_or_turn_y_ratio"
private const val KEY_NAV_BG_LANES_OR_TURN_SCALE_PERCENT = "nav_bg_lanes_or_turn_scale_percent"
private const val KEY_NAV_HIDE_WIDGETS_ON_SCREEN = "nav_hide_widgets_on_screen"
private const val KEY_ACC_PRESETS_IN_QUICK_SETTINGS_VISIBLE = "acc_presets_in_quick_settings_visible"
private const val KEY_SMART_PANEL_ENABLED = "smart_panel_enabled"
private const val KEY_ADAS_TOP_PANELS = "adas_top_panels"
private const val KEY_ADAS_BOTTOM_PANELS = "adas_bottom_panels"
private const val KEY_DRIVE_MODE_GLOW_VISIBLE = "drive_mode_glow_visible"
private const val KEY_AMBIENT_DRIVE_MODE_LINK = "ambient_drive_mode_link"
private const val KEY_LAUNCHER_SETTINGS_ON_DOUBLE_TAP = "launcher_settings_on_double_tap"
private const val KEY_PANEL_SWIPE_LEFT_MAP = "panel_swipe_left_map"
private const val KEY_PANEL_SWIPE_RIGHT_MAP = "panel_swipe_right_map"
private const val KEY_ADAS_CUSTOM_PANELS_JSON = "adas_custom_panels_json"
const val HEADLIGHT_BEAMS_OFF = 0
const val HEADLIGHT_BEAMS_DARK_THEME = 1
const val HEADLIGHT_BEAMS_NIGHT_ONLY = 2

private const val KEY_HEADLIGHT_BEAMS_VISIBLE = "headlight_beams_visible"
private const val KEY_HEADLIGHT_BEAMS_MODE = "headlight_beams_mode"
private const val KEY_NGP_ENABLED = "ngp_enabled"
private const val KEY_TIME_GAP_LEVEL = "time_gap_level"
private const val KEY_CRUISE_INCREASE_INTERVAL = "cruise_increase_interval"
private const val KEY_CRUISE_DECREASE_INTERVAL = "cruise_decrease_interval"
private const val KEY_CCS_PULSE_OFF_MS = "ccs_pulse_off_ms"
internal const val CCS_PULSE_OFF_DEFAULT_MS = 250L
internal const val CCS_PULSE_MIN_MS = 50L
internal const val CCS_PULSE_MAX_MS = 1500L
private const val KEY_FUEL_PRICE = "fuel_price_rub"
internal const val FUEL_PRICE_DEFAULT = 75.0f
internal const val FUEL_PRICE_MIN = 60.0f
internal const val FUEL_PRICE_MAX = 150.0f
internal const val FUEL_PRICE_STEP = 0.1f
private const val KEY_FUEL_TANK_CAPACITY = "fuel_tank_capacity_liters"
internal const val FUEL_TANK_CAPACITY_DEFAULT = 57.0f
internal const val FUEL_TANK_CAPACITY_MIN = 40.0f
internal const val FUEL_TANK_CAPACITY_MAX = 70.0f
internal const val FUEL_TANK_CAPACITY_STEP = 1.0f
private const val KEY_TIRE_PRESSURE_ON_CAR_ENABLED = "tire_pressure_on_car_enabled"
private const val KEY_TIRE_PRESSURE_ONLY_LOW = "tire_pressure_only_low"
private const val KEY_TIRE_PRESSURE_ONLY_TOP_VIEW = "tire_pressure_only_top_view"
private const val KEY_TIRE_PRESSURE_LOW_THRESHOLD = "tire_pressure_low_threshold"
private const val KEY_TIRE_PRESSURE_ALWAYS_IN_SETTINGS = "tire_pressure_always_in_settings"
private const val KEY_TIRE_PRESSURE_INERTIA_ANIMATION_ENABLED = "tire_pressure_inertia_animation_enabled"
private const val KEY_TIRE_PRESSURE_BADGE_SHAPE = "tire_pressure_badge_shape"
private const val KEY_TIRE_PRESSURE_SHOW_HUNDREDTHS = "tire_pressure_show_hundredths"
private const val KEY_TIRE_PRESSURE_SHOW_TEMPERATURE = "tire_pressure_show_temperature"
private const val KEY_TIRE_LOW_TEMP_ALERT_ENABLED = "tire_low_temp_alert_enabled"
internal const val DEFAULT_TIRE_LOW_TEMP_ALERT_ENABLED = true
private const val KEY_SAVED_TIRE_PRESSURE_FL = "saved_tire_pressure_fl"
private const val KEY_SAVED_TIRE_PRESSURE_FR = "saved_tire_pressure_fr"
private const val KEY_SAVED_TIRE_PRESSURE_RL = "saved_tire_pressure_rl"
private const val KEY_SAVED_TIRE_PRESSURE_RR = "saved_tire_pressure_rr"
private const val KEY_SAVED_TIRE_TEMP_FL = "saved_tire_temp_fl"
private const val KEY_SAVED_TIRE_TEMP_FR = "saved_tire_temp_fr"
private const val KEY_SAVED_TIRE_TEMP_RL = "saved_tire_temp_rl"
private const val KEY_SAVED_TIRE_TEMP_RR = "saved_tire_temp_rr"
internal const val TIRE_PRESSURE_LOW_THRESHOLD_DEFAULT = 2.1f
internal const val TIRE_PRESSURE_LOW_THRESHOLD_MIN = 1.8f
internal const val TIRE_PRESSURE_LOW_THRESHOLD_MAX = 2.4f
internal const val GRID_SLOT_COUNT = 9
private const val DOCK_SLOT_COUNT = 4

private val DEFAULT_DOCK = listOf(
    "com.autopai.car.dialer",
    "com.wt.multimedia.platform3",
    "com.tencent.wecarnavi",
    "com.autopai.system.settings",
)

internal object LauncherAppConfigStore {
    private val allRevisionFlows = mutableListOf<MutableStateFlow<Int>>()

    private fun registeredRevisionFlow(): MutableStateFlow<Int> =
        MutableStateFlow<Int>(0).also { allRevisionFlows.add(it) }

    private val wallpaperRevision = registeredRevisionFlow()
    internal val wallpaperRevisionFlow: StateFlow<Int> = wallpaperRevision
    private val wallpaperDarkRevision = registeredRevisionFlow()
    internal val wallpaperDarkRevisionFlow: StateFlow<Int> = wallpaperDarkRevision
    private val wallpaperLightRevision = registeredRevisionFlow()
    internal val wallpaperLightRevisionFlow: StateFlow<Int> = wallpaperLightRevision

    fun wallpaperDarkUri(context: Context): String =
        prefs(context).getString(KEY_WALLPAPER_DARK_URI, "").orEmpty()

    fun setWallpaperDarkUri(context: Context, uri: String) {
        prefs(context).edit().putString(KEY_WALLPAPER_DARK_URI, uri).apply()
        wallpaperDarkRevision.update { it + 1 }
        wallpaperRevision.update { it + 1 }
        LauncherHomeSnapshotHolder.onWallpaperChanged(isDarkWallpaper = true)
        LauncherProfileSettingsStore.notifyWallpaperUpdated(context)
    }

    fun wallpaperLightUri(context: Context): String =
        prefs(context).getString(KEY_WALLPAPER_LIGHT_URI, "").orEmpty()

    fun setWallpaperLightUri(context: Context, uri: String) {
        prefs(context).edit().putString(KEY_WALLPAPER_LIGHT_URI, uri).apply()
        wallpaperLightRevision.update { it + 1 }
        wallpaperRevision.update { it + 1 }
        LauncherHomeSnapshotHolder.onWallpaperChanged(isDarkWallpaper = false)
        LauncherProfileSettingsStore.notifyWallpaperUpdated(context)
    }

    fun wallpaperScaleMode(context: Context): WallpaperScaleMode =
        WallpaperScaleMode.fromCode(prefs(context).getInt(KEY_WALLPAPER_SCALE_MODE, 1))

    fun setWallpaperScaleMode(context: Context, mode: WallpaperScaleMode) {
        prefs(context).edit().putInt(KEY_WALLPAPER_SCALE_MODE, mode.code).apply()
        wallpaperRevision.update { it + 1 }
        LauncherHomeSnapshotHolder.onWallpaperChanged(isDarkWallpaper = null)
    }

    private val wallpaperAmbilightRevision = registeredRevisionFlow()
    internal val wallpaperAmbilightRevisionFlow: StateFlow<Int> = wallpaperAmbilightRevision

    fun wallpaperAmbilightMode(context: Context): WallpaperAmbilightMode =
        WallpaperAmbilightMode.fromCode(prefs(context).getInt(KEY_WALLPAPER_AMBILIGHT_MODE, WallpaperAmbilightMode.OFF.code))

    fun setWallpaperAmbilightMode(context: Context, mode: WallpaperAmbilightMode) {
        prefs(context).edit().putInt(KEY_WALLPAPER_AMBILIGHT_MODE, mode.code).apply()
        wallpaperAmbilightRevision.update { it + 1 }
    }

    fun wallpaperAmbilightAnimateLive(context: Context): Boolean =
        prefs(context).getBoolean(KEY_WALLPAPER_AMBILIGHT_ANIMATE_LIVE, false)

    fun setWallpaperAmbilightAnimateLive(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_WALLPAPER_AMBILIGHT_ANIMATE_LIVE, enabled).apply()
        wallpaperAmbilightRevision.update { it + 1 }
    }

    fun wallpaperAmbilightAnimateLiveFps(context: Context): Int =
        normalizeWallpaperAmbilightLiveFps(
            prefs(context).getInt(
                KEY_WALLPAPER_AMBILIGHT_ANIMATE_LIVE_FPS,
                WALLPAPER_AMBILIGHT_LIVE_FPS_DEFAULT,
            ),
        )

    fun setWallpaperAmbilightAnimateLiveFps(context: Context, fps: Int) {
        val normalized = normalizeWallpaperAmbilightLiveFps(fps)
        prefs(context).edit().putInt(KEY_WALLPAPER_AMBILIGHT_ANIMATE_LIVE_FPS, normalized).apply()
        wallpaperAmbilightRevision.update { it + 1 }
    }

    private val mediaCardAlphaRevision = registeredRevisionFlow()
    internal val mediaCardAlphaRevisionFlow: StateFlow<Int> = mediaCardAlphaRevision
    private val mediaCardHeightScaleRevision = registeredRevisionFlow()
    internal val mediaCardHeightScaleRevisionFlow: StateFlow<Int> = mediaCardHeightScaleRevision
    private val mediaMiniPlayerRevision = registeredRevisionFlow()
    internal val mediaMiniPlayerRevisionFlow: StateFlow<Int> = mediaMiniPlayerRevision
    private val mediaAutoPlayOnStartRevision = registeredRevisionFlow()
    internal val mediaAutoPlayOnStartRevisionFlow: StateFlow<Int> = mediaAutoPlayOnStartRevision
    private val mediaAutoPlayAfterEngineStartRevision = registeredRevisionFlow()
    internal val mediaAutoPlayAfterEngineStartRevisionFlow: StateFlow<Int> =
        mediaAutoPlayAfterEngineStartRevision
    private val mediaWidgetAutoPlayOnStartRevision = registeredRevisionFlow()
    internal val mediaWidgetAutoPlayOnStartRevisionFlow: StateFlow<Int> =
        mediaWidgetAutoPlayOnStartRevision
    private val mediaWidgetAutoPlayAfterEngineStartRevision = registeredRevisionFlow()
    internal val mediaWidgetAutoPlayAfterEngineStartRevisionFlow: StateFlow<Int> =
        mediaWidgetAutoPlayAfterEngineStartRevision
    private val mediaWidgetRadioSwitchStationOnStartRevision = registeredRevisionFlow()
    internal val mediaWidgetRadioSwitchStationOnStartRevisionFlow: StateFlow<Int> =
        mediaWidgetRadioSwitchStationOnStartRevision
    private val mediaRadioSwitchStationOnStartRevision = registeredRevisionFlow()
    internal val mediaRadioSwitchStationOnStartRevisionFlow: StateFlow<Int> =
        mediaRadioSwitchStationOnStartRevision
    private val showPlayerNameInWidgetRevision = registeredRevisionFlow()
    internal val showPlayerNameInWidgetRevisionFlow: StateFlow<Int> = showPlayerNameInWidgetRevision
    private val enableMediaTextAnimationRevision = registeredRevisionFlow()
    internal val enableMediaTextAnimationRevisionFlow: StateFlow<Int> = enableMediaTextAnimationRevision
    private val selectedMediaPackagesRevision = registeredRevisionFlow()
    internal val selectedMediaPackagesRevisionFlow: StateFlow<Int> = selectedMediaPackagesRevision
    private val defaultMediaPackageRevision = registeredRevisionFlow()
    internal val defaultMediaPackageRevisionFlow: StateFlow<Int> = defaultMediaPackageRevision
    private val mediaWidgetSelectedMediaPackagesRevision = registeredRevisionFlow()
    internal val mediaWidgetSelectedMediaPackagesRevisionFlow: StateFlow<Int> =
        mediaWidgetSelectedMediaPackagesRevision
    private val mediaWidgetDefaultMediaPackageRevision = registeredRevisionFlow()
    internal val mediaWidgetDefaultMediaPackageRevisionFlow: StateFlow<Int> =
        mediaWidgetDefaultMediaPackageRevision
    private val experimentalPlayerLaunchModeRevision = registeredRevisionFlow()
    internal val experimentalPlayerLaunchModeRevisionFlow: StateFlow<Int> = experimentalPlayerLaunchModeRevision
    private val experimentalHideAppsOnHomeRevision = registeredRevisionFlow()
    internal val experimentalHideAppsOnHomeRevisionFlow: StateFlow<Int> = experimentalHideAppsOnHomeRevision
    private val experimentalHomeMoveTaskToBackRevision = registeredRevisionFlow()
    internal val experimentalHomeMoveTaskToBackRevisionFlow: StateFlow<Int> = experimentalHomeMoveTaskToBackRevision
    private val experimentalHomeWindowingModeRevision = registeredRevisionFlow()
    internal val experimentalHomeWindowingModeRevisionFlow: StateFlow<Int> = experimentalHomeWindowingModeRevision
    private val experimentalPin3dRenderCpu45Revision = registeredRevisionFlow()
    internal val experimentalPin3dRenderCpu45RevisionFlow: StateFlow<Int> = experimentalPin3dRenderCpu45Revision
    private val experimentalPinCanBusCpu45Revision = registeredRevisionFlow()
    internal val experimentalPinCanBusCpu45RevisionFlow: StateFlow<Int> = experimentalPinCanBusCpu45Revision
    private val experimentalPinRenderThreadRevision = registeredRevisionFlow()
    internal val experimentalPinRenderThreadRevisionFlow: StateFlow<Int> = experimentalPinRenderThreadRevision
    private val experimentalPinServiceBgThreadsCpu05Revision = registeredRevisionFlow()
    internal val experimentalPinServiceBgThreadsCpu05RevisionFlow: StateFlow<Int> = experimentalPinServiceBgThreadsCpu05Revision
    private val experimentalPinLightPollersCpu05Revision = registeredRevisionFlow()
    internal val experimentalPinLightPollersCpu05RevisionFlow: StateFlow<Int> = experimentalPinLightPollersCpu05Revision
    private val experimentalEnableApi28RenderNodeCompatRevision = registeredRevisionFlow()
    internal val experimentalEnableApi28RenderNodeCompatRevisionFlow: StateFlow<Int> =
        experimentalEnableApi28RenderNodeCompatRevision
    private val experimentalLiveWallpaperSurfaceViewRevision = registeredRevisionFlow()
    internal val experimentalLiveWallpaperSurfaceViewRevisionFlow: StateFlow<Int> =
        experimentalLiveWallpaperSurfaceViewRevision
    private val experimentalNeverHideLeftCarModelRevision = registeredRevisionFlow()
    internal val experimentalNeverHideLeftCarModelRevisionFlow: StateFlow<Int> =
        experimentalNeverHideLeftCarModelRevision
    private val experimentalCallAudioRouteRevision = registeredRevisionFlow()
    internal val experimentalCallAudioRouteRevisionFlow: StateFlow<Int> =
        experimentalCallAudioRouteRevision
    private val experimentalYandexNavUiOptimizationRevision = registeredRevisionFlow()
    internal val experimentalYandexNavUiOptimizationRevisionFlow: StateFlow<Int> =
        experimentalYandexNavUiOptimizationRevision
    private val experimentalRoadAnimationFpsRevision = registeredRevisionFlow()
    internal val experimentalRoadAnimationFpsRevisionFlow: StateFlow<Int> =
        experimentalRoadAnimationFpsRevision
    private val experimentalVirtualDisplayModeRevision = registeredRevisionFlow()
    internal val experimentalVirtualDisplayModeRevisionFlow: StateFlow<Int> =
        experimentalVirtualDisplayModeRevision
    private val experimentalAppManagementViaRootServiceRevision = registeredRevisionFlow()
    internal val experimentalAppManagementViaRootServiceRevisionFlow: StateFlow<Int> =
        experimentalAppManagementViaRootServiceRevision
    private val experimentalVirtualDisplayOneAppPerDisplayRevision = registeredRevisionFlow()
    internal val experimentalVirtualDisplayOneAppPerDisplayRevisionFlow: StateFlow<Int> =
        experimentalVirtualDisplayOneAppPerDisplayRevision
    private val experimentalVirtualDisplaySurfaceViewRevision = registeredRevisionFlow()
    internal val experimentalVirtualDisplaySurfaceViewRevisionFlow: StateFlow<Int> =
        experimentalVirtualDisplaySurfaceViewRevision
    private val experimentalVirtualDisplayUnfocusImeRevision = registeredRevisionFlow()
    internal val experimentalVirtualDisplayUnfocusImeRevisionFlow: StateFlow<Int> =
        experimentalVirtualDisplayUnfocusImeRevision
    private val experimentalVirtualDisplayDpiRevision = registeredRevisionFlow()
    internal val experimentalVirtualDisplayDpiRevisionFlow: StateFlow<Int> =
        experimentalVirtualDisplayDpiRevision
    private val experimentalVirtualDisplayAppDpiRevision = registeredRevisionFlow()
    internal val experimentalVirtualDisplayAppDpiRevisionFlow: StateFlow<Int> =
        experimentalVirtualDisplayAppDpiRevision
    private val experimentalVirtualDisplayProgramWindowDpiRevision = registeredRevisionFlow()
    internal val experimentalVirtualDisplayProgramWindowDpiRevisionFlow: StateFlow<Int> =
        experimentalVirtualDisplayProgramWindowDpiRevision
    private val experimentalVirtualDisplayAppResolutionRevision = registeredRevisionFlow()
    internal val experimentalVirtualDisplayAppResolutionRevisionFlow: StateFlow<Int> =
        experimentalVirtualDisplayAppResolutionRevision
    private val experimentalVirtualDisplayProgramWindowResolutionRevision = registeredRevisionFlow()
    internal val experimentalVirtualDisplayProgramWindowResolutionRevisionFlow: StateFlow<Int> =
        experimentalVirtualDisplayProgramWindowResolutionRevision
    private val experimentalVirtualDisplayProgramWindowAutoLaunchRevision = registeredRevisionFlow()
    internal val experimentalVirtualDisplayProgramWindowAutoLaunchRevisionFlow: StateFlow<Int> =
        experimentalVirtualDisplayProgramWindowAutoLaunchRevision
    private val experimentalVirtualDisplayProgramWindowShowIconRevision = registeredRevisionFlow()
    internal val experimentalVirtualDisplayProgramWindowShowIconRevisionFlow: StateFlow<Int> =
        experimentalVirtualDisplayProgramWindowShowIconRevision
    private val experimentalVirtualDisplayProgramWindowTransparentBackgroundRevision = registeredRevisionFlow()
    internal val experimentalVirtualDisplayProgramWindowTransparentBackgroundRevisionFlow: StateFlow<Int> =
        experimentalVirtualDisplayProgramWindowTransparentBackgroundRevision
    private val automationsRevision = registeredRevisionFlow()
    internal val automationsRevisionFlow: StateFlow<Int> = automationsRevision
    private val experimentalFloatingUiRevision = registeredRevisionFlow()
    internal val experimentalFloatingUiRevisionFlow: StateFlow<Int> =
        experimentalFloatingUiRevision
    private val floatingUiPanelTransparencyRevision = registeredRevisionFlow()
    internal val floatingUiPanelTransparencyRevisionFlow: StateFlow<Int> =
        floatingUiPanelTransparencyRevision
    private val contentSaturationRevision = registeredRevisionFlow()
    internal val contentSaturationRevisionFlow: StateFlow<Int> = contentSaturationRevision
    private val floatingUiCardBorderRevision = registeredRevisionFlow()
    internal val floatingUiCardBorderRevisionFlow: StateFlow<Int> =
        floatingUiCardBorderRevision
    private val floatingUiCornerRadiusRevision = registeredRevisionFlow()
    internal val floatingUiCornerRadiusRevisionFlow: StateFlow<Int> =
        floatingUiCornerRadiusRevision
    private val experimentalFloatingCornersOverlayRevision = registeredRevisionFlow()
    internal val experimentalFloatingCornersOverlayRevisionFlow: StateFlow<Int> =
        experimentalFloatingCornersOverlayRevision
    private val experimentalFloatingCornersGlesRevision = registeredRevisionFlow()
    internal val experimentalFloatingCornersGlesRevisionFlow: StateFlow<Int> =
        experimentalFloatingCornersGlesRevision
    private val useNewSettingsViewRevision = registeredRevisionFlow()
    internal val useNewSettingsViewRevisionFlow: StateFlow<Int> = useNewSettingsViewRevision
    private val newSettingsFavoritesRevision = registeredRevisionFlow()
    internal val newSettingsFavoritesRevisionFlow: StateFlow<Int> = newSettingsFavoritesRevision
    private val newSettingsCategoryOrderRevision = registeredRevisionFlow()
    internal val newSettingsCategoryOrderRevisionFlow: StateFlow<Int> = newSettingsCategoryOrderRevision
    private val bootLogRevision = registeredRevisionFlow()
    internal val bootLogRevisionFlow: StateFlow<Int> = bootLogRevision
    private val seatMirrorLaunchModeRevision = registeredRevisionFlow()
    internal val seatMirrorLaunchModeRevisionFlow: StateFlow<Int> = seatMirrorLaunchModeRevision
    private val disableMediaCardCoverColorRevision = registeredRevisionFlow()
    internal val disableMediaCardCoverColorRevisionFlow: StateFlow<Int> = disableMediaCardCoverColorRevision
    private val dockIconScaleRevision = registeredRevisionFlow()
    internal val dockIconScaleRevisionFlow: StateFlow<Int> = dockIconScaleRevision
    private val topBarHeightRevision = registeredRevisionFlow()
    internal val topBarHeightRevisionFlow: StateFlow<Int> = topBarHeightRevision
    private val topBarLeftIndicatorsRevision = registeredRevisionFlow()
    internal val topBarLeftIndicatorsRevisionFlow: StateFlow<Int> = topBarLeftIndicatorsRevision
    private val ignoreIdleFuelRevision = registeredRevisionFlow()
    internal val ignoreIdleFuelRevisionFlow: StateFlow<Int> = ignoreIdleFuelRevision
    private val topBarItemsRevision = registeredRevisionFlow()
    internal val topBarItemsRevisionFlow: StateFlow<Int> = topBarItemsRevision
    private val topBarIndicatorsBorderRevision = registeredRevisionFlow()
    internal val topBarIndicatorsBorderRevisionFlow: StateFlow<Int> = topBarIndicatorsBorderRevision
    private val topBarIndicatorsBackgroundRevision = registeredRevisionFlow()
    internal val topBarIndicatorsBackgroundRevisionFlow: StateFlow<Int> = topBarIndicatorsBackgroundRevision
    private val topBarTimeSignalBorderRevision = registeredRevisionFlow()
    internal val topBarTimeSignalBorderRevisionFlow: StateFlow<Int> = topBarTimeSignalBorderRevision
    private val topBarCellularNetworkTypeVisibleRevision = registeredRevisionFlow()
    internal val topBarCellularNetworkTypeVisibleRevisionFlow: StateFlow<Int> = topBarCellularNetworkTypeVisibleRevision
    private val bottomBarHeightRevision = registeredRevisionFlow()
    internal val bottomBarHeightRevisionFlow: StateFlow<Int> = bottomBarHeightRevision
    private val floatingHomeSizeRevision = registeredRevisionFlow()
    internal val floatingHomeSizeRevisionFlow: StateFlow<Int> = floatingHomeSizeRevision
    private val floatingHomeVisibleRevision = registeredRevisionFlow()
    internal val floatingHomeVisibleRevisionFlow: StateFlow<Int> = floatingHomeVisibleRevision
    private val carModelScaleRevision = registeredRevisionFlow()
    internal val carModelScaleRevisionFlow: StateFlow<Int> = carModelScaleRevision
    private val carModelDriveScaleRevision = registeredRevisionFlow()
    internal val carModelDriveScaleRevisionFlow: StateFlow<Int> = carModelDriveScaleRevision
    private val carModelVisibleRevision = registeredRevisionFlow()
    internal val carModelVisibleRevisionFlow: StateFlow<Int> = carModelVisibleRevision
    private val carPaintRevision = registeredRevisionFlow()
    internal val carPaintRevisionFlow: StateFlow<Int> = carPaintRevision
    private val sidebarWidthRevision = registeredRevisionFlow()
    internal val sidebarWidthRevisionFlow: StateFlow<Int> = sidebarWidthRevision
    private val cameraSwitchModeRevision = registeredRevisionFlow()
    internal val cameraSwitchModeRevisionFlow: StateFlow<Int> = cameraSwitchModeRevision
    private val cameraAnimationRevision = registeredRevisionFlow()
    internal val cameraAnimationRevisionFlow: StateFlow<Int> = cameraAnimationRevision
    private val trunkLongPressRevision = registeredRevisionFlow()
    internal val trunkLongPressRevisionFlow: StateFlow<Int> = trunkLongPressRevision
    private val trunkRequireParkRevision = registeredRevisionFlow()
    internal val trunkRequireParkRevisionFlow: StateFlow<Int> = trunkRequireParkRevision
    private val avmCameraActionRevision = registeredRevisionFlow()
    internal val avmCameraActionRevisionFlow: StateFlow<Int> = avmCameraActionRevision
    private val camdConfigRevision = registeredRevisionFlow()
    internal val camdConfigRevisionFlow: StateFlow<Int> = camdConfigRevision
    private val pdcVisualModeRevision = registeredRevisionFlow()
    internal val pdcVisualModeRevisionFlow: StateFlow<Int> = pdcVisualModeRevision
    private val navButtonsRevision = registeredRevisionFlow()
    internal val navButtonsRevisionFlow: StateFlow<Int> = navButtonsRevision
    private val adasDistanceTextSizeRevision = registeredRevisionFlow()
    internal val adasDistanceTextSizeRevisionFlow: StateFlow<Int> = adasDistanceTextSizeRevision
    private val adasIconScaleRevision = registeredRevisionFlow()
    internal val adasIconScaleRevisionFlow: StateFlow<Int> = adasIconScaleRevision
    private val adasAccBySpeedLimitRevision = registeredRevisionFlow()
    internal val adasAccBySpeedLimitRevisionFlow: StateFlow<Int> = adasAccBySpeedLimitRevision
    private val adasAccSpeedOffsetRevision = registeredRevisionFlow()
    internal val adasAccSpeedOffsetRevisionFlow: StateFlow<Int> = adasAccSpeedOffsetRevision
    private val adasDistanceLabelOffsetRevision = registeredRevisionFlow()
    internal val adasDistanceLabelOffsetRevisionFlow: StateFlow<Int> = adasDistanceLabelOffsetRevision
    private val adasDistanceLabelOffsetPercentRevision = registeredRevisionFlow()
    internal val adasDistanceLabelOffsetPercentRevisionFlow: StateFlow<Int> = adasDistanceLabelOffsetPercentRevision
    private val adasLeadCarMinDistOffsetPercentRevision = registeredRevisionFlow()
    internal val adasLeadCarMinDistOffsetPercentRevisionFlow: StateFlow<Int> = adasLeadCarMinDistOffsetPercentRevision
    private val adasLeadCarMinDistGapDpRevision = registeredRevisionFlow()
    internal val adasLeadCarMinDistGapDpRevisionFlow: StateFlow<Int> = adasLeadCarMinDistGapDpRevision
    private val adasPanelVisibleRevision = registeredRevisionFlow()
    internal val adasPanelVisibleRevisionFlow: StateFlow<Int> = adasPanelVisibleRevision
    private val backflipAnimationRevision = registeredRevisionFlow()
    internal val backflipAnimationRevisionFlow: StateFlow<Int> = backflipAnimationRevision
    private val adasAlertsPlacementRevision = registeredRevisionFlow()
    internal val adasAlertsPlacementRevisionFlow: StateFlow<Int> = adasAlertsPlacementRevision
    private val adasBsdAlertOverlayRevision = registeredRevisionFlow()
    internal val adasBsdAlertOverlayRevisionFlow: StateFlow<Int> = adasBsdAlertOverlayRevision
    private val adasCompassWidgetRevision = registeredRevisionFlow()
    internal val adasCompassWidgetRevisionFlow: StateFlow<Int> = adasCompassWidgetRevision
    private val adasCompassYRatioRevision = registeredRevisionFlow()
    internal val adasCompassYRatioRevisionFlow: StateFlow<Int> = adasCompassYRatioRevision
    private val adasCompassTextScaleRevision = registeredRevisionFlow()
    internal val adasCompassTextScaleRevisionFlow: StateFlow<Int> = adasCompassTextScaleRevision
    private val seatMemoryAdasPanelRevision = registeredRevisionFlow()
    internal val seatMemoryAdasPanelRevisionFlow: StateFlow<Int> = seatMemoryAdasPanelRevision
    private val seatMemoryButtonOffsetRevision = registeredRevisionFlow()
    internal val seatMemoryButtonOffsetRevisionFlow: StateFlow<Int> = seatMemoryButtonOffsetRevision
    private val passengerSeatButtonOffsetRevision = registeredRevisionFlow()
    internal val passengerSeatButtonOffsetRevisionFlow: StateFlow<Int> = passengerSeatButtonOffsetRevision
    private val speedLimitPositionRevision = registeredRevisionFlow()
    internal val speedLimitPositionRevisionFlow: StateFlow<Int> = speedLimitPositionRevision
    private val climateControlsRevision = registeredRevisionFlow()
    internal val climateControlsRevisionFlow: StateFlow<Int> = climateControlsRevision
    private val climateCardBgRevision = registeredRevisionFlow()
    internal val climateCardBgRevisionFlow: StateFlow<Int> = climateCardBgRevision
    private val climateTempColorIndicationRevision = registeredRevisionFlow()
    internal val climateTempColorIndicationRevisionFlow: StateFlow<Int> = climateTempColorIndicationRevision
    private val bottomSlotsRevision = registeredRevisionFlow()
    internal val bottomSlotsRevisionFlow: StateFlow<Int> = bottomSlotsRevision
    private val dockSecondRowRevision = registeredRevisionFlow()
    internal val dockSecondRowRevisionFlow: StateFlow<Int> = dockSecondRowRevision
    private val dockColumnsRevision = registeredRevisionFlow()
    internal val dockColumnsRevisionFlow: StateFlow<Int> = dockColumnsRevision
    private val tirePressureConfigRevision = registeredRevisionFlow()
    internal val tirePressureConfigRevisionFlow: StateFlow<Int> = tirePressureConfigRevision
    private val cruisePresetsRevision = registeredRevisionFlow()
    internal val cruisePresetsRevisionFlow: StateFlow<Int> = cruisePresetsRevision
    private val cruisePanelRevision = registeredRevisionFlow()
    internal val cruisePanelRevisionFlow: StateFlow<Int> = cruisePanelRevision
    private val cruisePanelPositionRevision = registeredRevisionFlow()
    internal val cruisePanelPositionRevisionFlow: StateFlow<Int> = cruisePanelPositionRevision
    private val swapTopBottomPanelsRevision = registeredRevisionFlow()
    internal val swapTopBottomPanelsRevisionFlow: StateFlow<Int> = swapTopBottomPanelsRevision
    private val driveModeBarRevision = registeredRevisionFlow()
    internal val driveModeBarRevisionFlow: StateFlow<Int> = driveModeBarRevision
    private val assistPanelRevision = registeredRevisionFlow()
    internal val assistPanelRevisionFlow: StateFlow<Int> = assistPanelRevision
    private val bodyControlsPanelRevision = registeredRevisionFlow()
    internal val bodyControlsPanelRevisionFlow: StateFlow<Int> = bodyControlsPanelRevision
    private val camdControlsPanelRevision = registeredRevisionFlow()
    internal val camdControlsPanelRevisionFlow: StateFlow<Int> = camdControlsPanelRevision
    private val carColorPanelRevision = registeredRevisionFlow()
    internal val carColorPanelRevisionFlow: StateFlow<Int> = carColorPanelRevision
    private val classicSpeedLimitRevision = registeredRevisionFlow()
    internal val classicSpeedLimitRevisionFlow: StateFlow<Int> = classicSpeedLimitRevision
    private val speedLimitWarningSoundRevision = registeredRevisionFlow()
    internal val speedLimitWarningSoundRevisionFlow: StateFlow<Int> = speedLimitWarningSoundRevision
    private val speedLimitWarningSoundOffsetRevision = registeredRevisionFlow()
    internal val speedLimitWarningSoundOffsetRevisionFlow: StateFlow<Int> =
        speedLimitWarningSoundOffsetRevision
    private val speedLimitWarningSoundChannelRevision = registeredRevisionFlow()
    internal val speedLimitWarningSoundChannelRevisionFlow: StateFlow<Int> =
        speedLimitWarningSoundChannelRevision
    private val tsrSystemRevision = registeredRevisionFlow()
    internal val tsrSystemRevisionFlow: StateFlow<Int> = tsrSystemRevision
    private val navManeuverRevision = registeredRevisionFlow()
    internal val navManeuverRevisionFlow: StateFlow<Int> = navManeuverRevision
    private val navStreetRevision = registeredRevisionFlow()
    internal val navStreetRevisionFlow: StateFlow<Int> = navStreetRevision
    private val navSpeedRevision = registeredRevisionFlow()
    internal val navSpeedRevisionFlow: StateFlow<Int> = navSpeedRevision
    private val navTrafficLightRevision = registeredRevisionFlow()
    internal val navTrafficLightRevisionFlow: StateFlow<Int> = navTrafficLightRevision
    private val navTextRevision = registeredRevisionFlow()
    internal val navTextRevisionFlow: StateFlow<Int> = navTextRevision


    private val navManeuverPositionRevision = registeredRevisionFlow()
    internal val navManeuverPositionRevisionFlow: StateFlow<Int> = navManeuverPositionRevision
    private val navStreetPositionRevision = registeredRevisionFlow()
    internal val navStreetPositionRevisionFlow: StateFlow<Int> = navStreetPositionRevision
    private val navSpeedPositionRevision = registeredRevisionFlow()
    internal val navSpeedPositionRevisionFlow: StateFlow<Int> = navSpeedPositionRevision
    private val navTrafficLightPositionRevision = registeredRevisionFlow()
    internal val navTrafficLightPositionRevisionFlow: StateFlow<Int> = navTrafficLightPositionRevision
    private val navTextPositionRevision = registeredRevisionFlow()
    internal val navTextPositionRevisionFlow: StateFlow<Int> = navTextPositionRevision
    private val navTrafficLightScaleRevision = registeredRevisionFlow()
    internal val navTrafficLightScaleRevisionFlow: StateFlow<Int> = navTrafficLightScaleRevision

    private val navBgManeuverRevision = registeredRevisionFlow()
    internal val navBgManeuverRevisionFlow: StateFlow<Int> = navBgManeuverRevision
    private val navBgManeuverPositionRevision = registeredRevisionFlow()
    internal val navBgManeuverPositionRevisionFlow: StateFlow<Int> = navBgManeuverPositionRevision

    private val navBgEtaRevision = registeredRevisionFlow()
    internal val navBgEtaRevisionFlow: StateFlow<Int> = navBgEtaRevision
    private val navBgEtaPositionRevision = registeredRevisionFlow()
    internal val navBgEtaPositionRevisionFlow: StateFlow<Int> = navBgEtaPositionRevision

    private val navBgLanesRevision = registeredRevisionFlow()
    internal val navBgLanesRevisionFlow: StateFlow<Int> = navBgLanesRevision
    private val navBgLanesPositionRevision = registeredRevisionFlow()
    internal val navBgLanesPositionRevisionFlow: StateFlow<Int> = navBgLanesPositionRevision

    private val navBgTrafficLightRevision = registeredRevisionFlow()
    internal val navBgTrafficLightRevisionFlow: StateFlow<Int> = navBgTrafficLightRevision
    private val navBgTrafficLightPositionRevision = registeredRevisionFlow()
    internal val navBgTrafficLightPositionRevisionFlow: StateFlow<Int> = navBgTrafficLightPositionRevision

    private val navBgMinimapRevision = registeredRevisionFlow()
    internal val navBgMinimapRevisionFlow: StateFlow<Int> = navBgMinimapRevision
    private val navBgMinimapPositionRevision = registeredRevisionFlow()
    internal val navBgMinimapPositionRevisionFlow: StateFlow<Int> = navBgMinimapPositionRevision

    private val navBgNextTurnRevision = registeredRevisionFlow()
    internal val navBgNextTurnRevisionFlow: StateFlow<Int> = navBgNextTurnRevision
    private val navBgNextTurnPositionRevision = registeredRevisionFlow()
    internal val navBgNextTurnPositionRevisionFlow: StateFlow<Int> = navBgNextTurnPositionRevision

    private val navBgLanesOrTurnRevision = registeredRevisionFlow()
    internal val navBgLanesOrTurnRevisionFlow: StateFlow<Int> = navBgLanesOrTurnRevision
    private val navBgLanesOrTurnPositionRevision = registeredRevisionFlow()
    internal val navBgLanesOrTurnPositionRevisionFlow: StateFlow<Int> = navBgLanesOrTurnPositionRevision

    private val navHideWidgetsOnScreenRevision = registeredRevisionFlow()
    internal val navHideWidgetsOnScreenRevisionFlow: StateFlow<Int> = navHideWidgetsOnScreenRevision
    private val accPresetsInQuickSettingsRevision = registeredRevisionFlow()
    internal val accPresetsInQuickSettingsRevisionFlow: StateFlow<Int> = accPresetsInQuickSettingsRevision
    private val smartPanelRevision = registeredRevisionFlow()
    internal val smartPanelRevisionFlow: StateFlow<Int> = smartPanelRevision
    private val assistPresetsTabRevision = registeredRevisionFlow()
    internal val assistPresetsTabRevisionFlow: StateFlow<Int> = assistPresetsTabRevision
    private val adasPanelsRevision = registeredRevisionFlow()
    internal val adasPanelsRevisionFlow: StateFlow<Int> = adasPanelsRevision
    private val driveModeGlowRevision = registeredRevisionFlow()
    internal val driveModeGlowRevisionFlow: StateFlow<Int> = driveModeGlowRevision
    private val ambientDriveModeLinkRevision = registeredRevisionFlow()
    internal val ambientDriveModeLinkRevisionFlow: StateFlow<Int> = ambientDriveModeLinkRevision
    private val gearboxTypeRevision = registeredRevisionFlow()
    internal val gearboxTypeRevisionFlow: StateFlow<Int> = gearboxTypeRevision
    private val cruiseTypeRevision = registeredRevisionFlow()
    internal val cruiseTypeRevisionFlow: StateFlow<Int> = cruiseTypeRevision
    private val headUnitCanModeRevision = registeredRevisionFlow()
    internal val headUnitCanModeRevisionFlow: StateFlow<Int> = headUnitCanModeRevision
    private val cruiseEngageActionRevision = registeredRevisionFlow()
    internal val cruiseEngageActionRevisionFlow: StateFlow<Int> = cruiseEngageActionRevision
    private val launcherSettingsOnDoubleTapRevision = registeredRevisionFlow()
    internal val launcherSettingsOnDoubleTapRevisionFlow: StateFlow<Int> = launcherSettingsOnDoubleTapRevision
    private val headlightBeamsRevision = registeredRevisionFlow()
    internal val headlightBeamsRevisionFlow: StateFlow<Int> = headlightBeamsRevision
    private val ngpRevision = registeredRevisionFlow()
    internal val ngpRevisionFlow: StateFlow<Int> = ngpRevision
    private val homeCurrentPageRevision = registeredRevisionFlow()
    internal val homeCurrentPageRevisionFlow: StateFlow<Int> = homeCurrentPageRevision
    private val homeAutoPageSwitchRevision = registeredRevisionFlow()
    internal val homeAutoPageSwitchRevisionFlow: StateFlow<Int> = homeAutoPageSwitchRevision
    private val homeWheelPageSwitchRevision = registeredRevisionFlow()
    internal val homeWheelPageSwitchRevisionFlow: StateFlow<Int> = homeWheelPageSwitchRevision
    private val gridColumnsRevision = registeredRevisionFlow()
    internal val gridColumnsRevisionFlow: StateFlow<Int> = gridColumnsRevision
    private val gridRowsRevision = registeredRevisionFlow()
    internal val gridRowsRevisionFlow: StateFlow<Int> = gridRowsRevision
    private val gridRowSpacingRevision = registeredRevisionFlow()
    internal val gridRowSpacingRevisionFlow: StateFlow<Int> = gridRowSpacingRevision
    private val gridCellSpacingRevision = registeredRevisionFlow()
    internal val gridCellSpacingRevisionFlow: StateFlow<Int> = gridCellSpacingRevision
    private val homeIconScaleRevision = registeredRevisionFlow()
    internal val homeIconScaleRevisionFlow: StateFlow<Int> = homeIconScaleRevision
    private val edgeGesturesRevision = registeredRevisionFlow()
    internal val edgeGesturesRevisionFlow: StateFlow<Int> = edgeGesturesRevision

    private const val KEY_QUICK_SETTINGS_TOP_PANELS = "quick_settings_top_panels"
    private const val KEY_QUICK_SETTINGS_BOTTOM_PANELS = "quick_settings_bottom_panels"
    private val quickSettingsPanelsRevision = registeredRevisionFlow()
    internal val quickSettingsPanelsRevisionFlow: StateFlow<Int> = quickSettingsPanelsRevision

    private const val KEY_ENABLED_ADAS_PANEL_IDS = "enabled_adas_panel_ids"
    private val enabledAdasPanelsRevision = registeredRevisionFlow()
    internal val enabledAdasPanelsRevisionFlow: StateFlow<Int> = enabledAdasPanelsRevision

    private val customAdasPanelsRevision = registeredRevisionFlow()
    internal val customAdasPanelsRevisionFlow: StateFlow<Int> = customAdasPanelsRevision

    val ALL_ADAS_PANEL_IDS = listOf(
        "assist",
        "acc_presets",
        "ngp_lka_ldw",
        "lanes",
        "drive_mode",
        "chassis",
        "radars",
        "lights",
        "body_controls",
        "wipers",
        "car_color",
        "camd_controls",
    )

    private val activeSubPanelsMap = mutableStateMapOf<String, String>()
    private val activeSubPanelsRevision = registeredRevisionFlow()
    internal val activeSubPanelsRevisionFlow: StateFlow<Int> = activeSubPanelsRevision

    fun setVisibleSubPanel(slotPanelId: String, visibleSubPanelId: String) {
        if (activeSubPanelsMap[slotPanelId] != visibleSubPanelId) {
            activeSubPanelsMap[slotPanelId] = visibleSubPanelId
            activeSubPanelsRevision.value++
        }
    }

    fun getVisibleSubPanel(slotPanelId: String): String {
        val canonicalSlot = when (slotPanelId) {
            "cameras", "camd_cameras", "camd_dvr" -> "camd_controls"
            "drive_mode_offroad" -> "drive_mode"
            "body_controls_trunk", "body_controls_seats", "body_controls_seat_memory" -> "body_controls"
            "presets" -> "assist"
            else -> slotPanelId
        }
        return activeSubPanelsMap[canonicalSlot] ?: defaultSubPanel(canonicalSlot)
    }

    fun defaultSubPanel(slotPanelId: String): String = when (slotPanelId) {
        "body_controls", "body_controls_seat_memory", "body_controls_trunk", "body_controls_seats" -> "body_controls_seat_memory"
        "assist", "presets" -> "assist"
        "drive_mode", "drive_mode_offroad" -> "drive_mode"
        "camd_controls", "cameras", "camd_cameras", "camd_dvr" -> "camd_cameras"
        else -> slotPanelId
    }

    val activeSubPanelsState: Map<String, String> get() = activeSubPanelsMap

    val DEFAULT_QUICK_SETTINGS_TOP_PANELS = listOf(
        "car_color", "drive_mode_offroad", "smart_control", "lanes", "chassis", "radars", "acc_presets", "ngp_lka_ldw"
    )
    val DEFAULT_QUICK_SETTINGS_BOTTOM_PANELS = listOf(
        "body_controls_seat_memory", "lights", "wipers", "body_controls_trunk", "body_controls_seats", "camd_cameras", "camd_dvr"
    )

    fun quickSettingsTopPanels(context: Context): List<String> {
        val raw = prefs(context).getString(KEY_QUICK_SETTINGS_TOP_PANELS, null)
        if (raw != null) {
            return raw.split(',').map { it.trim() }.filter { it.isNotBlank() }
        }
        return DEFAULT_QUICK_SETTINGS_TOP_PANELS
    }

    fun quickSettingsBottomPanels(context: Context): List<String> {
        val raw = prefs(context).getString(KEY_QUICK_SETTINGS_BOTTOM_PANELS, null)
        if (raw != null) {
            return raw.split(',').map { it.trim() }.filter { it.isNotBlank() }
        }
        return DEFAULT_QUICK_SETTINGS_BOTTOM_PANELS
    }

    fun setQuickSettingsPanelsLayout(context: Context, top: List<String>, bottom: List<String>) {
        val cleanTop = top.distinct()
        val cleanBottom = bottom.distinct().filter { it !in cleanTop }
        prefs(context).edit()
            .putString(KEY_QUICK_SETTINGS_TOP_PANELS, cleanTop.joinToString(","))
            .putString(KEY_QUICK_SETTINGS_BOTTOM_PANELS, cleanBottom.joinToString(","))
            .apply()
        quickSettingsPanelsRevision.value++
    }

    fun enabledAdasPanels(context: Context): Set<String> {
        val raw = prefs(context).getString(KEY_ENABLED_ADAS_PANEL_IDS, null)
        if (raw != null) {
            val list = raw.split(',').map { it.trim() }.filter { it.isNotBlank() }.toMutableSet()
            if (vad.dashing.tbox.camd.CamdSocketClient.isInstalled(context) && "camd_controls" !in list && !prefs(context).contains(KEY_CAMD_CONTROLS_PANEL_VISIBLE)) {
                list.add("camd_controls")
            }
            return list
        }
        val defaults = ALL_ADAS_PANEL_IDS.toMutableSet()
        if (!carColorPanelVisible(context)) {
            defaults.remove("car_color")
        }
        if (!camdControlsPanelVisible(context)) {
            defaults.remove("camd_controls")
        }
        customAdasPanels(context).forEach { panel ->
            if (panel.enabled) defaults.add(panel.id)
        }
        return defaults
    }

    fun isAdasPanelEnabled(context: Context, panelId: String): Boolean {
        return panelId in enabledAdasPanels(context)
    }

    fun setAdasPanelEnabled(context: Context, panelId: String, enabled: Boolean) {
        val current = enabledAdasPanels(context).toMutableSet()
        if (enabled) {
            current.add(panelId)
        } else {
            current.remove(panelId)
        }
        prefs(context).edit().putString(KEY_ENABLED_ADAS_PANEL_IDS, current.joinToString(",")).apply()
        enabledAdasPanelsRevision.value++

        when (panelId) {
            "car_color" -> setCarColorPanelVisible(context, enabled)
            "drive_mode" -> setDriveModeBarVisible(context, enabled)
            "body_controls" -> setBodyControlsPanelVisible(context, enabled)
            "assist" -> setAssistPanelVisible(context, enabled)
            "camd_controls" -> setCamdControlsPanelVisible(context, enabled)
        }

        fun canonicalFamily(id: String): String = when (id) {
            "body_controls_trunk", "body_controls_seats", "body_controls_seat_memory" -> "body_controls"
            "drive_mode_offroad" -> "drive_mode"
            "presets", "smart_control" -> "assist"
            "cameras", "camd_cameras", "camd_dvr" -> "camd_controls"
            else -> id
        }

        if (!enabled) {
            val top = adasTopPanels(context).filter { canonicalFamily(it) != panelId }
            val bottom = adasBottomPanels(context).filter { canonicalFamily(it) != panelId }
            setAdasPanelsLayout(context, top, bottom)

            val quickTop = quickSettingsTopPanels(context).filter { canonicalFamily(it) != panelId }
            val quickBottom = quickSettingsBottomPanels(context).filter { canonicalFamily(it) != panelId }
            setQuickSettingsPanelsLayout(context, quickTop, quickBottom)
        } else {
            val quickTop = quickSettingsTopPanels(context).toMutableList()
            val quickBottom = quickSettingsBottomPanels(context).toMutableList()
            if (panelId == "camd_controls") {
                if ("camd_cameras" !in quickTop && "camd_cameras" !in quickBottom) {
                    quickBottom.add("camd_cameras")
                }
                if ("camd_dvr" !in quickTop && "camd_dvr" !in quickBottom) {
                    quickBottom.add("camd_dvr")
                }
                setQuickSettingsPanelsLayout(context, quickTop, quickBottom)
            } else if (panelId !in quickTop && panelId !in quickBottom) {
                quickBottom.add(panelId)
                setQuickSettingsPanelsLayout(context, quickTop, quickBottom)
            }
        }
    }

    fun customAdasPanels(context: Context): List<CustomAdasPanelSpec> {
        val raw = prefs(context).getString(KEY_ADAS_CUSTOM_PANELS_JSON, null)
        return parseCustomAdasPanelsJson(raw)
    }

    fun customAdasPanel(context: Context, panelId: String): CustomAdasPanelSpec? =
        customAdasPanels(context).firstOrNull { it.id == panelId }

    fun saveCustomAdasPanels(context: Context, panels: List<CustomAdasPanelSpec>) {
        val json = encodeCustomAdasPanelsJson(panels)
        prefs(context).edit().putString(KEY_ADAS_CUSTOM_PANELS_JSON, json).apply()
        customAdasPanelsRevision.value++
    }

    fun upsertCustomAdasPanel(context: Context, spec: CustomAdasPanelSpec): CustomAdasPanelSpec? {
        val current = customAdasPanels(context).toMutableList()
        val now = System.currentTimeMillis()
        val normalized = normalizeCustomAdasPanelSpec(
            spec.copy(
                createdAtMs = if (spec.createdAtMs > 0L) spec.createdAtMs else now,
                updatedAtMs = now,
            ),
        )
        val idx = current.indexOfFirst { it.id == normalized.id }
        if (idx >= 0) {
            current[idx] = normalized
        } else {
            if (current.size >= MAX_CUSTOM_ADAS_PANELS) {
                return null
            }
            current.add(normalized)
            val enabledSet = enabledAdasPanels(context).toMutableSet()
            if (normalized.enabled) {
                enabledSet.add(normalized.id)
                prefs(context).edit().putString(KEY_ENABLED_ADAS_PANEL_IDS, enabledSet.joinToString(",")).apply()
                enabledAdasPanelsRevision.value++
            }
        }
        saveCustomAdasPanels(context, current)
        return normalized
    }

    fun deleteCustomAdasPanel(context: Context, panelId: String) {
        val current = customAdasPanels(context).filterNot { it.id == panelId }
        saveCustomAdasPanels(context, current)

        val enabledSet = enabledAdasPanels(context).toMutableSet()
        if (enabledSet.remove(panelId)) {
            prefs(context).edit().putString(KEY_ENABLED_ADAS_PANEL_IDS, enabledSet.joinToString(",")).apply()
            enabledAdasPanelsRevision.value++
        }

        val top = adasTopPanels(context).filter { it != panelId }
        val bottom = adasBottomPanels(context).filter { it != panelId }
        setAdasPanelsLayout(context, top, bottom)

        val quickTop = quickSettingsTopPanels(context).filter { it != panelId }
        val quickBottom = quickSettingsBottomPanels(context).filter { it != panelId }
        setQuickSettingsPanelsLayout(context, quickTop, quickBottom)
    }

    fun removeButtonReferencesFromCustomAdasPanels(context: Context, buttonId: String) {
        val current = customAdasPanels(context)
        if (current.isEmpty()) return
        var changed = false
        val updated = current.map { panel ->
            var panelChanged = false
            val filteredPages = panel.pages.mapNotNull { page ->
                if (buttonId !in page.buttons) {
                    page
                } else {
                    panelChanged = true
                    val nextButtons = page.buttons.filterNot { it == buttonId }
                    if (nextButtons.isEmpty()) null else page.copy(buttons = nextButtons)
                }
            }
            if (panelChanged) {
                changed = true
                normalizeCustomAdasPanelSpec(panel.copy(pages = filteredPages))
            } else {
                panel
            }
        }
        if (changed) {
            saveCustomAdasPanels(context, updated)
        }
    }

    fun customAdasPanelPlacement(context: Context, panelId: String): CustomAdasPanelPlacement {
        customAdasPanel(context, panelId) ?: return CustomAdasPanelPlacement.HIDDEN
        if (!isAdasPanelEnabled(context, panelId)) {
            return CustomAdasPanelPlacement.HIDDEN
        }
        if (panelId in adasTopPanels(context)) return CustomAdasPanelPlacement.TOP
        if (panelId in adasBottomPanels(context)) return CustomAdasPanelPlacement.BOTTOM
        return CustomAdasPanelPlacement.QUICK_MENU
    }

    /**
     * Updates placement for a custom ADAS panel.
     * Returns true if the requested placement succeeded, or false if ADAS screen reached its panel limit
     * and the panel was placed in Quick Menu instead.
     */
    fun setCustomAdasPanelPlacement(
        context: Context,
        panelId: String,
        placement: CustomAdasPanelPlacement,
    ): Boolean {
        customAdasPanel(context, panelId) ?: return false

        val shouldBeEnabled = placement != CustomAdasPanelPlacement.HIDDEN

        val enabledSet = enabledAdasPanels(context).toMutableSet()
        if (shouldBeEnabled) enabledSet.add(panelId) else enabledSet.remove(panelId)
        prefs(context).edit().putString(KEY_ENABLED_ADAS_PANEL_IDS, enabledSet.joinToString(",")).apply()
        enabledAdasPanelsRevision.value++

        val currentTop = adasTopPanels(context).filter { it != panelId }.toMutableList()
        val currentBottom = adasBottomPanels(context).filter { it != panelId }.toMutableList()
        val quickTop = quickSettingsTopPanels(context).filter { it != panelId }.toMutableList()
        val quickBottom = quickSettingsBottomPanels(context).filter { it != panelId }.toMutableList()

        return when (placement) {
            CustomAdasPanelPlacement.TOP, CustomAdasPanelPlacement.BOTTOM -> {
                val activeOnScreen = (currentTop + currentBottom).filter { id ->
                    when (id) {
                        "media_player" -> mediaMiniPlayerVisible(context)
                        "drive_mode" -> driveModeBarVisible(context)
                        "assist", "presets" -> assistPanelVisible(context)
                        "body_controls" -> bodyControlsPanelVisible(context)
                        "car_color" -> carColorPanelVisible(context)
                        "camd_controls" -> camdControlsPanelVisible(context) && vad.dashing.tbox.camd.CamdSocketClient.isInstalled(context)
                        "smart_panel" -> smartPanelEnabled(context)
                        else -> id in enabledSet
                    }
                }.distinct()
                val maxAllowed = if ("media_player" in activeOnScreen) 4 else 5
                if (activeOnScreen.size >= maxAllowed) {
                    if (panelId !in quickTop && panelId !in quickBottom) {
                        quickBottom.add(panelId)
                    }
                    setAdasPanelsLayout(context, currentTop, currentBottom)
                    setQuickSettingsPanelsLayout(context, quickTop, quickBottom)
                    false
                } else {
                    if (placement == CustomAdasPanelPlacement.TOP) {
                        currentTop.add(panelId)
                    } else {
                        currentBottom.add(0, panelId)
                    }
                    setAdasPanelsLayout(context, currentTop, currentBottom)
                    if (panelId !in quickTop && panelId !in quickBottom) {
                        quickBottom.add(panelId)
                        setQuickSettingsPanelsLayout(context, quickTop, quickBottom)
                    }
                    true
                }
            }
            CustomAdasPanelPlacement.QUICK_MENU -> {
                setAdasPanelsLayout(context, currentTop, currentBottom)
                if (panelId !in quickTop && panelId !in quickBottom) {
                    quickBottom.add(panelId)
                }
                setQuickSettingsPanelsLayout(context, quickTop, quickBottom)
                true
            }
            CustomAdasPanelPlacement.HIDDEN -> {
                setAdasPanelsLayout(context, currentTop, currentBottom)
                setQuickSettingsPanelsLayout(context, quickTop, quickBottom)
                true
            }
        }
    }

    private fun prefs(context: Context): SharedPreferences =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun edgeGesturesEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_EDGE_GESTURES_ENABLED, true)

    fun setEdgeGesturesEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_EDGE_GESTURES_ENABLED, enabled).apply()
        edgeGesturesRevision.value++
    }

    fun edgeGesturesWidthDp(context: Context): Int =
        prefs(context).getInt(KEY_EDGE_GESTURES_WIDTH, 15).coerceIn(5, 50)

    fun setEdgeGesturesWidthDp(context: Context, widthDp: Int) {
        prefs(context).edit().putInt(KEY_EDGE_GESTURES_WIDTH, widthDp.coerceIn(5, 50)).apply()
        edgeGesturesRevision.value++
    }

    fun edgeGestureActionLeft(context: Context): String =
        prefs(context).getString(KEY_EDGE_GESTURE_ACTION_LEFT, EDGE_GESTURE_ACTION_BACK) ?: EDGE_GESTURE_ACTION_BACK

    fun setEdgeGestureActionLeft(context: Context, action: String) {
        prefs(context).edit().putString(KEY_EDGE_GESTURE_ACTION_LEFT, action).apply()
        edgeGesturesRevision.value++
    }

    fun edgeGestureActionRight(context: Context): String =
        prefs(context).getString(KEY_EDGE_GESTURE_ACTION_RIGHT, EDGE_GESTURE_ACTION_CLOSE_ALL) ?: EDGE_GESTURE_ACTION_CLOSE_ALL

    fun setEdgeGestureActionRight(context: Context, action: String) {
        prefs(context).edit().putString(KEY_EDGE_GESTURE_ACTION_RIGHT, action).apply()
        edgeGesturesRevision.value++
    }

    fun edgeGestureActionBottom(context: Context): String =
        prefs(context).getString(KEY_EDGE_GESTURE_ACTION_BOTTOM, EDGE_GESTURE_ACTION_HOME) ?: EDGE_GESTURE_ACTION_HOME

    fun setEdgeGestureActionBottom(context: Context, action: String) {
        prefs(context).edit().putString(KEY_EDGE_GESTURE_ACTION_BOTTOM, action).apply()
        edgeGesturesRevision.value++
    }

    fun edgeGestureActionTop(context: Context): String =
        prefs(context).getString(KEY_EDGE_GESTURE_ACTION_TOP, EDGE_GESTURE_ACTION_SHADE) ?: EDGE_GESTURE_ACTION_SHADE

    fun setEdgeGestureActionTop(context: Context, action: String) {
        prefs(context).edit().putString(KEY_EDGE_GESTURE_ACTION_TOP, action).apply()
        edgeGesturesRevision.value++
    }

    fun carPaintId(context: Context): String {
        val raw = prefs(context).getString(KEY_CAR_PAINT, LauncherCarPaint.defaultId)
        return LauncherCarPaint.options.firstOrNull { it.id == raw }?.id ?: LauncherCarPaint.defaultId
    }

    fun setCarPaintId(context: Context, paintId: String) {
        prefs(context).edit().putString(KEY_CAR_PAINT, paintId).apply()
        carPaintRevision.value++
        LauncherCar3DModelTrigger.notifyPaintChanged()
    }

    internal const val DEFAULT_MEDIA_PACKAGE = "ru.yandex.music"

    private fun snapshotDesktopWidgetMediaPrefsIfMissing(
        sp: SharedPreferences,
        editor: SharedPreferences.Editor,
    ) {
        val legacyDefault = sp.getString(KEY_DEFAULT_MEDIA, DEFAULT_MEDIA_PACKAGE)
            ?.takeIf { it.isNotBlank() }
            ?: DEFAULT_MEDIA_PACKAGE
        if (sp.getString(KEY_MEDIA_WIDGET_DEFAULT_PACKAGE, null).isNullOrBlank()) {
            editor.putString(KEY_MEDIA_WIDGET_DEFAULT_PACKAGE, legacyDefault)
        }
        if (sp.getStringSet(KEY_MEDIA_WIDGET_SELECTED_PACKAGES, null).isNullOrEmpty()) {
            val legacySelected = sp.getStringSet(KEY_SELECTED_MEDIA_PACKAGES, null)
                ?.filter { it.isNotBlank() }
                ?.toSet()
                ?.takeIf { it.isNotEmpty() }
                ?: setOf(legacyDefault)
            editor.putStringSet(KEY_MEDIA_WIDGET_SELECTED_PACKAGES, HashSet(legacySelected))
        }
    }

    fun defaultMediaPackage(context: Context): String? =
        prefs(context).getString(KEY_DEFAULT_MEDIA, DEFAULT_MEDIA_PACKAGE)?.takeIf { it.isNotBlank() }

    fun setDefaultMediaPackage(context: Context, packageName: String) {
        val sp = prefs(context)
        val editor = sp.edit()
        snapshotDesktopWidgetMediaPrefsIfMissing(sp, editor)
        editor.putString(KEY_DEFAULT_MEDIA, packageName).apply()
        defaultMediaPackageRevision.value++
    }

    fun selectedMediaPackages(context: Context): Set<String> {
        val stored = prefs(context).getStringSet(KEY_SELECTED_MEDIA_PACKAGES, null)
        if (!stored.isNullOrEmpty()) {
            return stored.toSet()
        }
        val defaultPkg = defaultMediaPackage(context) ?: DEFAULT_MEDIA_PACKAGE
        return setOf(defaultPkg)
    }

    fun setSelectedMediaPackages(context: Context, packages: Set<String>) {
        val sp = prefs(context)
        val currentDefault = defaultMediaPackage(context)
        val nonNullPackages = packages.filter { it.isNotBlank() }.toSet()
        val toSave = if (nonNullPackages.isNotEmpty()) {
            nonNullPackages
        } else {
            setOf(currentDefault ?: DEFAULT_MEDIA_PACKAGE)
        }
        val editor = sp.edit()
        snapshotDesktopWidgetMediaPrefsIfMissing(sp, editor)
        editor.putStringSet(KEY_SELECTED_MEDIA_PACKAGES, HashSet(toSave))
        val defaultChanged = currentDefault == null || currentDefault !in toSave
        if (defaultChanged) {
            toSave.firstOrNull()?.let { editor.putString(KEY_DEFAULT_MEDIA, it) }
        }
        editor.apply()
        if (defaultChanged) {
            defaultMediaPackageRevision.value++
        }
        selectedMediaPackagesRevision.value++
    }

    fun mediaWidgetDefaultMediaPackage(context: Context): String? {
        val sp = prefs(context)
        return resolveScopedDefaultMediaPackage(
            scopedStoredDefault = sp.getString(KEY_MEDIA_WIDGET_DEFAULT_PACKAGE, null),
            legacyDefault = sp.getString(KEY_DEFAULT_MEDIA, DEFAULT_MEDIA_PACKAGE),
        )
    }

    fun setMediaWidgetDefaultMediaPackage(context: Context, packageName: String) {
        val sp = prefs(context)
        val editor = sp.edit()
        if (sp.getStringSet(KEY_MEDIA_WIDGET_SELECTED_PACKAGES, null).isNullOrEmpty()) {
            val legacySelected = selectedMediaPackages(context)
            editor.putStringSet(KEY_MEDIA_WIDGET_SELECTED_PACKAGES, HashSet(legacySelected))
        }
        editor.putString(KEY_MEDIA_WIDGET_DEFAULT_PACKAGE, packageName).apply()
        mediaWidgetDefaultMediaPackageRevision.value++
    }

    fun mediaWidgetSelectedMediaPackages(context: Context): Set<String> {
        val sp = prefs(context)
        val resolvedDefault = mediaWidgetDefaultMediaPackage(context)
        return resolveScopedSelectedMediaPackages(
            scopedStored = sp.getStringSet(KEY_MEDIA_WIDGET_SELECTED_PACKAGES, null),
            legacyStored = sp.getStringSet(KEY_SELECTED_MEDIA_PACKAGES, null),
            resolvedDefault = resolvedDefault,
        )
    }

    fun setMediaWidgetSelectedMediaPackages(context: Context, packages: Set<String>) {
        val sp = prefs(context)
        val currentDefault = mediaWidgetDefaultMediaPackage(context)
        val nonNullPackages = packages.filter { it.isNotBlank() }.toSet()
        val toSave = if (nonNullPackages.isNotEmpty()) {
            nonNullPackages
        } else {
            setOf(currentDefault ?: DEFAULT_MEDIA_PACKAGE)
        }
        val editor = sp.edit()
        editor.putStringSet(KEY_MEDIA_WIDGET_SELECTED_PACKAGES, HashSet(toSave))
        val nextDefault = if (currentDefault != null && currentDefault in toSave) {
            currentDefault
        } else {
            toSave.firstOrNull()
        }
        val defaultNeedsPersist = nextDefault != null && (
            nextDefault != currentDefault ||
                sp.getString(KEY_MEDIA_WIDGET_DEFAULT_PACKAGE, null).isNullOrBlank()
            )
        if (defaultNeedsPersist) {
            editor.putString(KEY_MEDIA_WIDGET_DEFAULT_PACKAGE, nextDefault)
        }
        editor.apply()
        if (defaultNeedsPersist) {
            mediaWidgetDefaultMediaPackageRevision.value++
        }
        mediaWidgetSelectedMediaPackagesRevision.value++
    }

    fun defaultMediaPackageRevisionFlow(scope: MediaPlayerConfigScope): StateFlow<Int> =
        when (scope) {
            MediaPlayerConfigScope.ADAS -> defaultMediaPackageRevisionFlow
            MediaPlayerConfigScope.DESKTOP_WIDGET -> mediaWidgetDefaultMediaPackageRevisionFlow
        }

    fun selectedMediaPackagesRevisionFlow(scope: MediaPlayerConfigScope): StateFlow<Int> =
        when (scope) {
            MediaPlayerConfigScope.ADAS -> selectedMediaPackagesRevisionFlow
            MediaPlayerConfigScope.DESKTOP_WIDGET -> mediaWidgetSelectedMediaPackagesRevisionFlow
        }

    fun defaultMediaPackage(context: Context, scope: MediaPlayerConfigScope): String? =
        when (scope) {
            MediaPlayerConfigScope.ADAS -> defaultMediaPackage(context)
            MediaPlayerConfigScope.DESKTOP_WIDGET -> mediaWidgetDefaultMediaPackage(context)
        }

    fun setDefaultMediaPackage(
        context: Context,
        scope: MediaPlayerConfigScope,
        packageName: String,
    ) {
        when (scope) {
            MediaPlayerConfigScope.ADAS -> setDefaultMediaPackage(context, packageName)
            MediaPlayerConfigScope.DESKTOP_WIDGET -> setMediaWidgetDefaultMediaPackage(context, packageName)
        }
    }

    fun selectedMediaPackages(context: Context, scope: MediaPlayerConfigScope): Set<String> =
        when (scope) {
            MediaPlayerConfigScope.ADAS -> selectedMediaPackages(context)
            MediaPlayerConfigScope.DESKTOP_WIDGET -> mediaWidgetSelectedMediaPackages(context)
        }

    fun setSelectedMediaPackages(
        context: Context,
        scope: MediaPlayerConfigScope,
        packages: Set<String>,
    ) {
        when (scope) {
            MediaPlayerConfigScope.ADAS -> setSelectedMediaPackages(context, packages)
            MediaPlayerConfigScope.DESKTOP_WIDGET -> setMediaWidgetSelectedMediaPackages(context, packages)
        }
    }

    fun mediaCardAlpha(context: Context): Float =
        prefs(context).getFloat(KEY_MEDIA_CARD_ALPHA, MEDIA_CARD_ALPHA_DEFAULT)
            .coerceIn(MEDIA_CARD_ALPHA_MIN, MEDIA_CARD_ALPHA_MAX)

    fun setMediaCardAlpha(context: Context, alpha: Float) {
        val next = alpha.coerceIn(MEDIA_CARD_ALPHA_MIN, MEDIA_CARD_ALPHA_MAX)
        prefs(context).edit().putFloat(KEY_MEDIA_CARD_ALPHA, next).apply()
        mediaCardAlphaRevision.value++
    }

    fun mediaCardHeightScale(context: Context): Float =
        prefs(context).getFloat(KEY_MEDIA_CARD_HEIGHT_SCALE, MEDIA_CARD_HEIGHT_SCALE_DEFAULT)
            .coerceIn(MEDIA_CARD_HEIGHT_SCALE_MIN, MEDIA_CARD_HEIGHT_SCALE_MAX)

    fun setMediaCardHeightScale(context: Context, scale: Float) {
        val next = scale.coerceIn(MEDIA_CARD_HEIGHT_SCALE_MIN, MEDIA_CARD_HEIGHT_SCALE_MAX)
        prefs(context).edit().putFloat(KEY_MEDIA_CARD_HEIGHT_SCALE, next).apply()
        mediaCardHeightScaleRevision.value++
    }

    fun mediaMiniPlayerVisible(context: Context): Boolean =
        prefs(context).getBoolean(KEY_MEDIA_MINI_PLAYER_VISIBLE, true)

    fun setMediaMiniPlayerVisible(context: Context, visible: Boolean) {
        prefs(context).edit().putBoolean(KEY_MEDIA_MINI_PLAYER_VISIBLE, visible).apply()
        mediaMiniPlayerRevision.value++
    }

    fun mediaAutoPlayOnStart(context: Context): Boolean =
        prefs(context).getBoolean(KEY_MEDIA_AUTOPLAY_ON_START, false)

    fun setMediaAutoPlayOnStart(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_MEDIA_AUTOPLAY_ON_START, enabled).apply()
        mediaAutoPlayOnStartRevision.value++
    }

    fun mediaAutoPlayAfterEngineStart(context: Context): Boolean =
        prefs(context).getBoolean(KEY_MEDIA_AUTOPLAY_AFTER_ENGINE_START, false)

    fun setMediaAutoPlayAfterEngineStart(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_MEDIA_AUTOPLAY_AFTER_ENGINE_START, enabled).apply()
        mediaAutoPlayAfterEngineStartRevision.value++
    }

    /** Startup autoplay configured in the built-in media player widget editor. */
    fun mediaWidgetAutoPlayOnStart(context: Context): Boolean =
        prefs(context).getBoolean(KEY_MEDIA_WIDGET_AUTOPLAY_ON_START, false)

    fun setMediaWidgetAutoPlayOnStart(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_MEDIA_WIDGET_AUTOPLAY_ON_START, enabled).apply()
        mediaWidgetAutoPlayOnStartRevision.value++
    }

    /** Wait for engine start before widget autoplay on startup. */
    fun mediaWidgetAutoPlayAfterEngineStart(context: Context): Boolean =
        prefs(context).getBoolean(KEY_MEDIA_WIDGET_AUTOPLAY_AFTER_ENGINE_START, false)

    fun setMediaWidgetAutoPlayAfterEngineStart(context: Context, enabled: Boolean) {
        prefs(context).edit()
            .putBoolean(KEY_MEDIA_WIDGET_AUTOPLAY_AFTER_ENGINE_START, enabled)
            .apply()
        mediaWidgetAutoPlayAfterEngineStartRevision.value++
    }

    /** Switch stock radio station on start configured in the built-in media player widget editor. */
    fun mediaWidgetRadioSwitchStationOnStart(context: Context): Boolean =
        prefs(context).getBoolean(KEY_MEDIA_WIDGET_RADIO_SWITCH_STATION_ON_START, false)

    fun setMediaWidgetRadioSwitchStationOnStart(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_MEDIA_WIDGET_RADIO_SWITCH_STATION_ON_START, enabled).apply()
        mediaWidgetRadioSwitchStationOnStartRevision.value++
    }

    fun mediaRadioSwitchStationOnStart(context: Context): Boolean =
        prefs(context).getBoolean(KEY_MEDIA_RADIO_SWITCH_STATION_ON_START, false)

    fun setMediaRadioSwitchStationOnStart(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_MEDIA_RADIO_SWITCH_STATION_ON_START, enabled).apply()
        mediaRadioSwitchStationOnStartRevision.value++
    }

    fun showPlayerNameInWidget(context: Context): Boolean =
        prefs(context).getBoolean(KEY_SHOW_PLAYER_NAME_IN_WIDGET, true)

    fun setShowPlayerNameInWidget(context: Context, show: Boolean) {
        prefs(context).edit().putBoolean(KEY_SHOW_PLAYER_NAME_IN_WIDGET, show).apply()
        showPlayerNameInWidgetRevision.value++
    }

    fun enableMediaTextAnimation(context: Context): Boolean =
        prefs(context).getBoolean(KEY_ENABLE_MEDIA_TEXT_ANIMATION, true)

    fun setEnableMediaTextAnimation(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_ENABLE_MEDIA_TEXT_ANIMATION, enabled).apply()
        enableMediaTextAnimationRevision.value++
    }

    fun experimentalPin3dRenderCpu45(context: Context): Boolean =
        prefs(context).getBoolean(KEY_EXPERIMENTAL_PIN_3D_RENDER_CPU45, false)

    fun setExperimentalPin3dRenderCpu45(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_EXPERIMENTAL_PIN_3D_RENDER_CPU45, enabled).apply()
        experimentalPin3dRenderCpu45Revision.value++
    }

    fun experimentalNeverHideLeftCarModel(context: Context): Boolean =
        prefs(context).getBoolean(KEY_EXPERIMENTAL_NEVER_HIDE_LEFT_CAR_MODEL, false)

    fun setExperimentalNeverHideLeftCarModel(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_EXPERIMENTAL_NEVER_HIDE_LEFT_CAR_MODEL, enabled).apply()
        experimentalNeverHideLeftCarModelRevision.value++
    }

    fun experimentalCallAudioRoute(context: Context): Boolean =
        prefs(context).getBoolean(KEY_EXPERIMENTAL_CALL_AUDIO_ROUTE, false)

    fun setExperimentalCallAudioRoute(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_EXPERIMENTAL_CALL_AUDIO_ROUTE, enabled).apply()
        experimentalCallAudioRouteRevision.value++
    }

    fun experimentalYandexNavUiOptimization(context: Context): Boolean =
        prefs(context).getBoolean(KEY_EXPERIMENTAL_YANDEX_NAV_UI_OPTIMIZATION, true)

    fun setExperimentalYandexNavUiOptimization(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_EXPERIMENTAL_YANDEX_NAV_UI_OPTIMIZATION, enabled).apply()
        experimentalYandexNavUiOptimizationRevision.value++
    }

    fun experimentalRoadAnimationFps(context: Context): Int =
        normalizeExperimentalRoadAnimationFps(
            prefs(context).getInt(
                KEY_EXPERIMENTAL_ROAD_ANIMATION_FPS,
                DEFAULT_EXPERIMENTAL_ROAD_ANIMATION_FPS,
            ),
        )

    fun setExperimentalRoadAnimationFps(context: Context, fps: Int) {
        val normalized = normalizeExperimentalRoadAnimationFps(fps)
        prefs(context).edit().putInt(KEY_EXPERIMENTAL_ROAD_ANIMATION_FPS, normalized).apply()
        experimentalRoadAnimationFpsRevision.value++
    }

    fun experimentalPinCanBusCpu45(context: Context): Boolean =
        prefs(context).getBoolean(KEY_EXPERIMENTAL_PIN_CAN_BUS_CPU45, false)

    fun setExperimentalPinCanBusCpu45(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_EXPERIMENTAL_PIN_CAN_BUS_CPU45, enabled).apply()
        experimentalPinCanBusCpu45Revision.value++
    }

    fun experimentalPinRenderThreadAlwaysCpu05(context: Context): Boolean =
        prefs(context).getBoolean(KEY_EXPERIMENTAL_PIN_RENDER_THREAD_ALWAYS_CPU05, false)

    fun setExperimentalPinRenderThreadAlwaysCpu05(context: Context, enabled: Boolean) {
        prefs(context).edit().apply {
            putBoolean(KEY_EXPERIMENTAL_PIN_RENDER_THREAD_ALWAYS_CPU05, enabled)
            if (enabled) {
                putBoolean(KEY_EXPERIMENTAL_PIN_RENDER_THREAD_SMART_CPU05, false)
            }
        }.apply()
        experimentalPinRenderThreadRevision.value++
    }

    fun experimentalPinRenderThreadSmartCpu05(context: Context): Boolean =
        !experimentalPinRenderThreadAlwaysCpu05(context) &&
            prefs(context).getBoolean(KEY_EXPERIMENTAL_PIN_RENDER_THREAD_SMART_CPU05, false)

    fun setExperimentalPinRenderThreadSmartCpu05(context: Context, enabled: Boolean) {
        prefs(context).edit().apply {
            putBoolean(KEY_EXPERIMENTAL_PIN_RENDER_THREAD_SMART_CPU05, enabled)
            if (enabled) {
                putBoolean(KEY_EXPERIMENTAL_PIN_RENDER_THREAD_ALWAYS_CPU05, false)
            }
        }.apply()
        experimentalPinRenderThreadRevision.value++
    }

    fun experimentalPinServiceBgThreadsCpu05(context: Context): Boolean =
        prefs(context).getBoolean(KEY_EXPERIMENTAL_PIN_SERVICE_BG_THREADS_CPU05, false)

    fun setExperimentalPinServiceBgThreadsCpu05(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_EXPERIMENTAL_PIN_SERVICE_BG_THREADS_CPU05, enabled).apply()
        experimentalPinServiceBgThreadsCpu05Revision.value++
    }

    fun experimentalPinLightPollersCpu05(context: Context): Boolean =
        prefs(context).getBoolean(KEY_EXPERIMENTAL_PIN_LIGHT_POLLERS_CPU05, false)

    fun setExperimentalPinLightPollersCpu05(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_EXPERIMENTAL_PIN_LIGHT_POLLERS_CPU05, enabled).apply()
        experimentalPinLightPollersCpu05Revision.value++
    }

    fun experimentalEnableApi28RenderNodeCompat(context: Context): Boolean =
        prefs(context).getBoolean(KEY_EXPERIMENTAL_ENABLE_API28_RENDER_NODE_COMPAT, true)

    fun setExperimentalEnableApi28RenderNodeCompat(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_EXPERIMENTAL_ENABLE_API28_RENDER_NODE_COMPAT, enabled).apply()
        experimentalEnableApi28RenderNodeCompatRevision.value++
    }

    fun experimentalLiveWallpaperSurfaceView(context: Context): Boolean =
        prefs(context).getBoolean(KEY_EXPERIMENTAL_LIVE_WALLPAPER_SURFACE_VIEW, true)

    fun setExperimentalLiveWallpaperSurfaceView(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_EXPERIMENTAL_LIVE_WALLPAPER_SURFACE_VIEW, enabled).apply()
        experimentalLiveWallpaperSurfaceViewRevision.update { it + 1 }
    }

    fun experimentalPlayerLaunchMode(context: Context): ExperimentalPlayerLaunchMode =
        ExperimentalPlayerLaunchMode.fromCode(prefs(context).getString(KEY_EXPERIMENTAL_PLAYER_LAUNCH_MODE, null))

    fun setExperimentalPlayerLaunchMode(context: Context, mode: ExperimentalPlayerLaunchMode) {
        prefs(context).edit().putString(KEY_EXPERIMENTAL_PLAYER_LAUNCH_MODE, mode.code).apply()
        experimentalPlayerLaunchModeRevision.value++
    }

    fun seatMirrorLaunchMode(context: Context): SeatAndMirrorLaunchMode =
        SeatAndMirrorLaunchMode.fromCode(prefs(context).getString(KEY_SEAT_MIRROR_LAUNCH_MODE, null))

    fun setSeatMirrorLaunchMode(context: Context, mode: SeatAndMirrorLaunchMode) {
        prefs(context).edit().putString(KEY_SEAT_MIRROR_LAUNCH_MODE, mode.code).apply()
        seatMirrorLaunchModeRevision.value++
    }

    fun experimentalHideAppsOnHome(context: Context): Boolean =
        prefs(context).getBoolean(KEY_EXPERIMENTAL_HIDE_APPS_ON_HOME, true)

    fun useNewSettingsView(@Suppress("UNUSED_PARAMETER") context: Context): Boolean = true

    fun newSettingsFavorites(context: Context): List<String> {
        val raw = prefs(context).getString(KEY_NEW_SETTINGS_FAVORITES, null) ?: return emptyList()
        if (raw.isBlank()) return emptyList()
        return raw.split('|')
            .map { id ->
                val trimmed = id.trim()
                if (trimmed == "service_exp_floating_corners_gles") {
                    "launcher_floating_corners_gles"
                } else {
                    trimmed
                }
            }
            .filter { it.isNotEmpty() }
            .distinct()
    }

    fun setNewSettingsFavorites(context: Context, ids: List<String>) {
        val cleaned = ids.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        prefs(context).edit().putString(KEY_NEW_SETTINGS_FAVORITES, cleaned.joinToString("|")).apply()
        newSettingsFavoritesRevision.value++
    }

    fun toggleNewSettingsFavorite(context: Context, settingId: String) {
        val updated = toggleNewSettingsFavoriteId(newSettingsFavorites(context), settingId)
        setNewSettingsFavorites(context, updated)
    }

    fun moveNewSettingsFavorite(context: Context, fromIndex: Int, toIndex: Int) {
        val updated = moveNewSettingsFavoriteId(newSettingsFavorites(context), fromIndex, toIndex)
        setNewSettingsFavorites(context, updated)
    }

    fun newSettingsCategoryOrder(context: Context): List<String> {
        val raw = prefs(context).getString(KEY_NEW_SETTINGS_CATEGORY_ORDER, null) ?: return emptyList()
        if (raw.isBlank()) return emptyList()
        return raw.split('|').map { it.trim() }.filter { it.isNotEmpty() }.distinct()
    }

    fun setNewSettingsCategoryOrder(context: Context, ids: List<String>) {
        val cleaned = ids.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        prefs(context).edit().putString(KEY_NEW_SETTINGS_CATEGORY_ORDER, cleaned.joinToString("|")).apply()
        newSettingsCategoryOrderRevision.value++
    }

    fun newSettingsLastCategoryId(context: Context): String? =
        prefs(context).getString(KEY_NEW_SETTINGS_LAST_CATEGORY_ID, null)?.trim()?.takeIf { it.isNotEmpty() }

    fun newSettingsLastSubcategoryId(context: Context): String? =
        prefs(context).getString(KEY_NEW_SETTINGS_LAST_SUBCATEGORY_ID, null)?.trim()?.takeIf { it.isNotEmpty() }

    fun setNewSettingsLastSelection(
        context: Context,
        categoryId: String,
        subcategoryId: String?,
    ) {
        val editor = prefs(context).edit()
            .putString(KEY_NEW_SETTINGS_LAST_CATEGORY_ID, categoryId.trim())
        val trimmedSub = subcategoryId?.trim()?.takeIf { it.isNotEmpty() }
        if (trimmedSub != null) {
            editor.putString(KEY_NEW_SETTINGS_LAST_SUBCATEGORY_ID, trimmedSub)
        } else {
            editor.remove(KEY_NEW_SETTINGS_LAST_SUBCATEGORY_ID)
        }
        editor.apply()
    }

    fun setExperimentalHideAppsOnHome(context: Context, enabled: Boolean) {
        val editor = prefs(context).edit().putBoolean(KEY_EXPERIMENTAL_HIDE_APPS_ON_HOME, enabled)
        if (enabled) {
            editor.putBoolean(KEY_EXPERIMENTAL_HOME_MOVE_TASK_TO_BACK, false)
            editor.putBoolean(KEY_EXPERIMENTAL_HOME_WINDOWING_MODE, false)
        }
        editor.apply()
        if (enabled) {
            experimentalHomeMoveTaskToBackRevision.update { it + 1 }
            experimentalHomeWindowingModeRevision.update { it + 1 }
        }
        experimentalHideAppsOnHomeRevision.update { it + 1 }
    }

    fun experimentalHomeMoveTaskToBack(context: Context): Boolean =
        prefs(context).getBoolean(KEY_EXPERIMENTAL_HOME_MOVE_TASK_TO_BACK, false)

    fun setExperimentalHomeMoveTaskToBack(context: Context, enabled: Boolean) {
        val editor = prefs(context).edit().putBoolean(KEY_EXPERIMENTAL_HOME_MOVE_TASK_TO_BACK, enabled)
        if (enabled) {
            editor.putBoolean(KEY_EXPERIMENTAL_HIDE_APPS_ON_HOME, false)
            editor.putBoolean(KEY_EXPERIMENTAL_HOME_WINDOWING_MODE, false)
        }
        editor.apply()
        if (enabled) {
            experimentalHideAppsOnHomeRevision.update { it + 1 }
            experimentalHomeWindowingModeRevision.update { it + 1 }
        }
        experimentalHomeMoveTaskToBackRevision.update { it + 1 }
    }

    fun experimentalHomeWindowingMode(context: Context): Boolean =
        prefs(context).getBoolean(KEY_EXPERIMENTAL_HOME_WINDOWING_MODE, false)

    fun setExperimentalHomeWindowingMode(context: Context, enabled: Boolean) {
        val editor = prefs(context).edit().putBoolean(KEY_EXPERIMENTAL_HOME_WINDOWING_MODE, enabled)
        if (enabled) {
            editor.putBoolean(KEY_EXPERIMENTAL_HIDE_APPS_ON_HOME, false)
            editor.putBoolean(KEY_EXPERIMENTAL_HOME_MOVE_TASK_TO_BACK, false)
        }
        editor.apply()
        if (enabled) {
            experimentalHideAppsOnHomeRevision.update { it + 1 }
            experimentalHomeMoveTaskToBackRevision.update { it + 1 }
        }
        experimentalHomeWindowingModeRevision.update { it + 1 }
    }

    fun windowManagerMode(context: Context): WindowManagerMode =
        resolveWindowManagerMode(experimentalVirtualDisplayMode(context))

    fun setWindowManagerMode(context: Context, mode: WindowManagerMode) {
        val wasVd = experimentalVirtualDisplayMode(context)
        val wasOneAppPerDisplay = experimentalVirtualDisplayOneAppPerDisplay(context)
        if (mode == WindowManagerMode.VIRTUAL_DISPLAYS) {
            LauncherAccessibilityHelper.ensureNavBackServiceEnabled(context)
            LauncherVirtualDisplayManager.resetFreeformFallback()
        }
        val editor = prefs(context).edit()
        applyWindowManagerModePrefs(mode) { key, value ->
            editor.putBoolean(key, value)
        }
        editor.apply()
        when (mode) {
            WindowManagerMode.OVERLAY_LAYERS -> {
                experimentalVirtualDisplayModeRevision.update { it + 1 }
                experimentalHideAppsOnHomeRevision.update { it + 1 }
                experimentalHomeMoveTaskToBackRevision.update { it + 1 }
                experimentalHomeWindowingModeRevision.update { it + 1 }
                if (wasVd) {
                    LauncherVirtualDisplayManager.releaseAll()
                }
                LauncherVirtualDisplayFocusController.syncHostWindowFocus(
                    context,
                    reason = "window_manager_overlay",
                )
            }
            WindowManagerMode.VIRTUAL_DISPLAYS -> {
                experimentalVirtualDisplayModeRevision.update { it + 1 }
                experimentalVirtualDisplaySurfaceViewRevision.update { it + 1 }
                experimentalVirtualDisplayOneAppPerDisplayRevision.update { it + 1 }
                experimentalVirtualDisplayUnfocusImeRevision.update { it + 1 }
                if (!wasOneAppPerDisplay) {
                    LauncherVirtualDisplayManager.releaseAll()
                }
                LauncherVirtualDisplayFocusController.syncHostWindowFocus(
                    context,
                    reason = "window_manager_virtual_displays",
                )
            }
        }
        startDclwmStorageWatcher(context.applicationContext)
    }

    fun experimentalVirtualDisplayMode(context: Context): Boolean =
        prefs(context).getBoolean(KEY_EXPERIMENTAL_VIRTUAL_DISPLAY_MODE, true)

    fun setExperimentalVirtualDisplayMode(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_EXPERIMENTAL_VIRTUAL_DISPLAY_MODE, enabled).apply()
        experimentalVirtualDisplayModeRevision.update { it + 1 }
    }

    fun experimentalAppManagementViaRootService(context: Context): Boolean =
        prefs(context).getBoolean(KEY_EXPERIMENTAL_APP_MANAGEMENT_VIA_ROOT_SERVICE, false)

    fun setExperimentalAppManagementViaRootService(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_EXPERIMENTAL_APP_MANAGEMENT_VIA_ROOT_SERVICE, enabled).apply()
        experimentalAppManagementViaRootServiceRevision.update { it + 1 }
        if (!enabled) {
            RootSvcWmBridge.invalidateCaps()
        }
    }

    fun experimentalVirtualDisplayOneAppPerDisplay(context: Context): Boolean =
        prefs(context).getBoolean(KEY_EXPERIMENTAL_VIRTUAL_DISPLAY_ONE_APP_PER_DISPLAY, true)

    fun setExperimentalVirtualDisplayOneAppPerDisplay(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_EXPERIMENTAL_VIRTUAL_DISPLAY_ONE_APP_PER_DISPLAY, enabled).apply()
        experimentalVirtualDisplayOneAppPerDisplayRevision.update { it + 1 }
    }

    fun experimentalVirtualDisplaySurfaceView(context: Context): Boolean =
        prefs(context).getBoolean(KEY_EXPERIMENTAL_VIRTUAL_DISPLAY_SURFACE_VIEW, true)

    fun setExperimentalVirtualDisplaySurfaceView(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_EXPERIMENTAL_VIRTUAL_DISPLAY_SURFACE_VIEW, enabled).apply()
        experimentalVirtualDisplaySurfaceViewRevision.update { it + 1 }
    }

    fun experimentalVirtualDisplayUnfocusIme(context: Context): Boolean =
        prefs(context).getBoolean(KEY_EXPERIMENTAL_VIRTUAL_DISPLAY_UNFOCUS_IME, true)

    fun setExperimentalVirtualDisplayUnfocusIme(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_EXPERIMENTAL_VIRTUAL_DISPLAY_UNFOCUS_IME, enabled).apply()
        experimentalVirtualDisplayUnfocusImeRevision.update { it + 1 }
        LauncherVirtualDisplayFocusController.syncHostWindowFocus(context, reason = "setting_changed:$enabled")
    }

    fun experimentalVirtualDisplayDpi(context: Context): Int {
        val value = prefs(context).getInt(
            KEY_EXPERIMENTAL_VIRTUAL_DISPLAY_DPI,
            DEFAULT_EXPERIMENTAL_VIRTUAL_DISPLAY_DPI,
        )
        return normalizeExperimentalVirtualDisplayDpi(value)
    }

    fun setExperimentalVirtualDisplayDpi(context: Context, dpi: Int) {
        val value = normalizeExperimentalVirtualDisplayDpi(dpi)
        prefs(context).edit().putInt(KEY_EXPERIMENTAL_VIRTUAL_DISPLAY_DPI, value).apply()
        experimentalVirtualDisplayDpiRevision.update { it + 1 }
    }

    fun experimentalVirtualDisplayDpi(context: Context, packageName: String): Int {
        val perAppDpi = if (packageName.isBlank()) {
            null
        } else {
            prefs(context).getInt(KEY_EXPERIMENTAL_VIRTUAL_DISPLAY_APP_DPI_PREFIX + packageName, -1)
                .takeIf { it != -1 }
        }
        return resolveExperimentalVirtualDisplayDpi(
            globalDpi = experimentalVirtualDisplayDpi(context),
            perAppDpi = perAppDpi,
            usePerAppDpi = experimentalVirtualDisplayOneAppPerDisplay(context),
        )
    }

    fun setExperimentalVirtualDisplayDpi(context: Context, packageName: String, dpi: Int) {
        if (packageName.isBlank()) return
        val value = normalizeExperimentalVirtualDisplayDpi(dpi)
        prefs(context).edit()
            .putInt(KEY_EXPERIMENTAL_VIRTUAL_DISPLAY_APP_DPI_PREFIX + packageName, value)
            .apply()
        experimentalVirtualDisplayAppDpiRevision.update { it + 1 }
    }

    fun experimentalVirtualDisplayProgramWindowDpi(
        context: Context,
        windowId: String,
        packageName: String,
    ): Int {
        val perWindowDpi = if (windowId.isBlank()) {
            null
        } else {
            prefs(context)
                .getInt(KEY_EXPERIMENTAL_VIRTUAL_DISPLAY_PROGRAM_WINDOW_DPI_PREFIX + windowId, -1)
                .takeIf { it != -1 }
        }
        val perAppDpi = if (packageName.isBlank()) {
            null
        } else {
            prefs(context)
                .getInt(KEY_EXPERIMENTAL_VIRTUAL_DISPLAY_APP_DPI_PREFIX + packageName, -1)
                .takeIf { it != -1 }
        }
        return resolveExperimentalVirtualDisplayProgramWindowDpi(
            globalDpi = experimentalVirtualDisplayDpi(context),
            perAppDpi = perAppDpi,
            perWindowDpi = perWindowDpi,
            usePerAppDpi = experimentalVirtualDisplayOneAppPerDisplay(context),
        )
    }

    fun setExperimentalVirtualDisplayProgramWindowDpi(
        context: Context,
        windowId: String,
        dpi: Int,
    ) {
        if (windowId.isBlank()) return
        val value = normalizeExperimentalVirtualDisplayDpi(dpi)
        prefs(context).edit()
            .putInt(KEY_EXPERIMENTAL_VIRTUAL_DISPLAY_PROGRAM_WINDOW_DPI_PREFIX + windowId, value)
            .apply()
        experimentalVirtualDisplayProgramWindowDpiRevision.update { it + 1 }
    }

    fun experimentalVirtualDisplayResolution(
        context: Context,
        packageName: String,
    ): VirtualDisplayResolutionOption {
        val perAppValue = if (packageName.isBlank()) {
            null
        } else {
            prefs(context).getString(KEY_EXPERIMENTAL_VIRTUAL_DISPLAY_APP_RESOLUTION_PREFIX + packageName, null)
        }
        return resolveExperimentalVirtualDisplayResolution(
            perAppValue = perAppValue,
            usePerAppResolution = experimentalVirtualDisplayOneAppPerDisplay(context),
        )
    }

    fun setExperimentalVirtualDisplayResolution(
        context: Context,
        packageName: String,
        resolution: VirtualDisplayResolutionOption,
    ) {
        if (packageName.isBlank()) return
        prefs(context).edit()
            .putString(
                KEY_EXPERIMENTAL_VIRTUAL_DISPLAY_APP_RESOLUTION_PREFIX + packageName,
                resolution.storageValue,
            )
            .apply()
        experimentalVirtualDisplayAppResolutionRevision.update { it + 1 }
    }

    fun experimentalVirtualDisplayProgramWindowResolution(
        context: Context,
        windowId: String,
        packageName: String,
    ): VirtualDisplayResolutionOption {
        val perWindowValue = if (windowId.isBlank()) {
            null
        } else {
            prefs(context)
                .getString(KEY_EXPERIMENTAL_VIRTUAL_DISPLAY_PROGRAM_WINDOW_RESOLUTION_PREFIX + windowId, null)
        }
        val perAppValue = if (packageName.isBlank()) {
            null
        } else {
            prefs(context)
                .getString(KEY_EXPERIMENTAL_VIRTUAL_DISPLAY_APP_RESOLUTION_PREFIX + packageName, null)
        }
        return resolveExperimentalVirtualDisplayProgramWindowResolution(
            perAppValue = perAppValue,
            perWindowValue = perWindowValue,
            usePerAppResolution = experimentalVirtualDisplayOneAppPerDisplay(context),
        )
    }

    fun setExperimentalVirtualDisplayProgramWindowResolution(
        context: Context,
        windowId: String,
        resolution: VirtualDisplayResolutionOption,
    ) {
        if (windowId.isBlank()) return
        prefs(context).edit()
            .putString(
                KEY_EXPERIMENTAL_VIRTUAL_DISPLAY_PROGRAM_WINDOW_RESOLUTION_PREFIX + windowId,
                resolution.storageValue,
            )
            .apply()
        experimentalVirtualDisplayProgramWindowResolutionRevision.update { it + 1 }
    }

    fun experimentalVirtualDisplayProgramWindowAutoLaunch(
        context: Context,
        windowId: String,
    ): Boolean {
        if (windowId.isBlank()) return false
        return prefs(context).getBoolean(
            KEY_EXPERIMENTAL_VIRTUAL_DISPLAY_PROGRAM_WINDOW_AUTO_LAUNCH_PREFIX + windowId,
            false,
        )
    }

    fun setExperimentalVirtualDisplayProgramWindowAutoLaunch(
        context: Context,
        windowId: String,
        enabled: Boolean,
    ) {
        if (windowId.isBlank()) return
        prefs(context).edit()
            .putBoolean(
                KEY_EXPERIMENTAL_VIRTUAL_DISPLAY_PROGRAM_WINDOW_AUTO_LAUNCH_PREFIX + windowId,
                enabled,
            )
            .apply()
        experimentalVirtualDisplayProgramWindowAutoLaunchRevision.update { it + 1 }
    }

    fun experimentalVirtualDisplayProgramWindowShowIcon(
        context: Context,
        windowId: String,
    ): Boolean {
        if (windowId.isBlank()) return false
        return prefs(context).getBoolean(
            KEY_EXPERIMENTAL_VIRTUAL_DISPLAY_PROGRAM_WINDOW_SHOW_ICON_PREFIX + windowId,
            false,
        )
    }

    fun setExperimentalVirtualDisplayProgramWindowShowIcon(
        context: Context,
        windowId: String,
        enabled: Boolean,
    ) {
        if (windowId.isBlank()) return
        prefs(context).edit()
            .putBoolean(
                KEY_EXPERIMENTAL_VIRTUAL_DISPLAY_PROGRAM_WINDOW_SHOW_ICON_PREFIX + windowId,
                enabled,
            )
            .apply()
        experimentalVirtualDisplayProgramWindowShowIconRevision.update { it + 1 }
    }

    fun experimentalVirtualDisplayProgramWindowTransparentBackground(
        context: Context,
        windowId: String,
    ): Boolean {
        if (windowId.isBlank()) return true
        return prefs(context).getBoolean(
            KEY_EXPERIMENTAL_VIRTUAL_DISPLAY_PROGRAM_WINDOW_TRANSPARENT_BACKGROUND_PREFIX + windowId,
            true,
        )
    }

    fun setExperimentalVirtualDisplayProgramWindowTransparentBackground(
        context: Context,
        windowId: String,
        enabled: Boolean,
    ) {
        if (windowId.isBlank()) return
        prefs(context).edit()
            .putBoolean(
                KEY_EXPERIMENTAL_VIRTUAL_DISPLAY_PROGRAM_WINDOW_TRANSPARENT_BACKGROUND_PREFIX +
                    windowId,
                enabled,
            )
            .apply()
        experimentalVirtualDisplayProgramWindowTransparentBackgroundRevision.update { it + 1 }
    }

    fun automationRecircAutoOffEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_AUTOMATION_RECIRC_AUTO_OFF_ENABLED, false)

    fun setAutomationRecircAutoOffEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit()
            .putBoolean(KEY_AUTOMATION_RECIRC_AUTO_OFF_ENABLED, enabled)
            .apply()
        automationsRevision.update { it + 1 }
    }

    fun automationRecircAutoOffDelaySeconds(context: Context): Int =
        prefs(context)
            .getInt(
                KEY_AUTOMATION_RECIRC_AUTO_OFF_DELAY_SECONDS,
                AUTOMATION_RECIRC_AUTO_OFF_DELAY_DEFAULT_SECONDS,
            )
            .coerceIn(
                AUTOMATION_RECIRC_AUTO_OFF_DELAY_MIN_SECONDS,
                AUTOMATION_RECIRC_AUTO_OFF_DELAY_MAX_SECONDS,
            )

    fun setAutomationRecircAutoOffDelaySeconds(context: Context, seconds: Int) {
        val clamped = seconds.coerceIn(
            AUTOMATION_RECIRC_AUTO_OFF_DELAY_MIN_SECONDS,
            AUTOMATION_RECIRC_AUTO_OFF_DELAY_MAX_SECONDS,
        )
        if (automationRecircAutoOffDelaySeconds(context) == clamped) return
        prefs(context).edit()
            .putInt(KEY_AUTOMATION_RECIRC_AUTO_OFF_DELAY_SECONDS, clamped)
            .apply()
        automationsRevision.update { it + 1 }
    }

    /**
     * Keeps the NOR threshold strictly above the ECO threshold: range limits are 5..100
     * for NOR and 0..100 for ECO. The returned pair is (ecoKmh, norKmh).
     */
    internal fun normalizeAutomationDriveModeSpeeds(
        ecoKmh: Int,
        norKmh: Int,
    ): Pair<Int, Int> {
        var eco = ecoKmh.coerceIn(
            AUTOMATION_DRIVE_MODE_ECO_SPEED_MIN_KMH,
            AUTOMATION_DRIVE_MODE_SPEED_MAX_KMH,
        )
        var nor = norKmh.coerceIn(
            AUTOMATION_DRIVE_MODE_NOR_SPEED_MIN_KMH,
            AUTOMATION_DRIVE_MODE_SPEED_MAX_KMH,
        )
        if (nor <= eco) {
            nor = (eco + 1).coerceAtMost(AUTOMATION_DRIVE_MODE_SPEED_MAX_KMH)
            if (nor <= eco) {
                eco = (nor - 1).coerceAtLeast(AUTOMATION_DRIVE_MODE_ECO_SPEED_MIN_KMH)
            }
        }
        return eco to nor
    }

    fun automationDriveModeSpeedEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_AUTOMATION_DRIVE_MODE_SPEED_ENABLED, false)

    fun setAutomationDriveModeSpeedEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit()
            .putBoolean(KEY_AUTOMATION_DRIVE_MODE_SPEED_ENABLED, enabled)
            .apply()
        automationsRevision.update { it + 1 }
    }

    fun automationDriveModeOnlyEcoNor(context: Context): Boolean =
        prefs(context).getBoolean(KEY_AUTOMATION_DRIVE_MODE_ONLY_ECO_NOR, true)

    fun setAutomationDriveModeOnlyEcoNor(context: Context, enabled: Boolean) {
        prefs(context).edit()
            .putBoolean(KEY_AUTOMATION_DRIVE_MODE_ONLY_ECO_NOR, enabled)
            .apply()
        automationsRevision.update { it + 1 }
    }

    fun automationDriveModeSpeedThresholds(context: Context): Pair<Int, Int> =
        normalizeAutomationDriveModeSpeeds(
            ecoKmh = prefs(context).getInt(
                KEY_AUTOMATION_DRIVE_MODE_ECO_SPEED_KMH,
                AUTOMATION_DRIVE_MODE_ECO_SPEED_DEFAULT_KMH,
            ),
            norKmh = prefs(context).getInt(
                KEY_AUTOMATION_DRIVE_MODE_NOR_SPEED_KMH,
                AUTOMATION_DRIVE_MODE_NOR_SPEED_DEFAULT_KMH,
            ),
        )

    fun setAutomationDriveModeSpeedThresholds(
        context: Context,
        ecoKmh: Int,
        norKmh: Int,
    ) {
        val (eco, nor) = normalizeAutomationDriveModeSpeeds(ecoKmh, norKmh)
        if (automationDriveModeSpeedThresholds(context) == eco to nor) return
        prefs(context).edit()
            .putInt(KEY_AUTOMATION_DRIVE_MODE_ECO_SPEED_KMH, eco)
            .putInt(KEY_AUTOMATION_DRIVE_MODE_NOR_SPEED_KMH, nor)
            .apply()
        automationsRevision.update { it + 1 }
    }

    /**
     * Keeps the SPORT pedal threshold strictly above the NOR threshold in percent.
     * Returns (sportThresholdPercent, norThresholdPercent).
     */
    internal fun normalizeAutomationGasPedalThresholds(
        sportPercent: Int,
        norPercent: Int,
    ): Pair<Int, Int> {
        var sport = sportPercent.coerceIn(
            AUTOMATION_GAS_PEDAL_THRESHOLD_MIN_PERCENT,
            AUTOMATION_GAS_PEDAL_THRESHOLD_MAX_PERCENT,
        )
        var nor = norPercent.coerceIn(
            AUTOMATION_GAS_PEDAL_THRESHOLD_MIN_PERCENT,
            AUTOMATION_GAS_PEDAL_THRESHOLD_MAX_PERCENT,
        )
        if (sport <= nor) {
            nor = (sport - 1).coerceAtLeast(AUTOMATION_GAS_PEDAL_THRESHOLD_MIN_PERCENT)
            if (nor >= sport) {
                sport = (nor + 1).coerceAtMost(AUTOMATION_GAS_PEDAL_THRESHOLD_MAX_PERCENT)
            }
        }
        return sport to nor
    }

    fun automationGasPedalSportEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_AUTOMATION_GAS_PEDAL_SPORT_ENABLED, false)

    fun setAutomationGasPedalSportEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit()
            .putBoolean(KEY_AUTOMATION_GAS_PEDAL_SPORT_ENABLED, enabled)
            .apply()
        automationsRevision.update { it + 1 }
    }

    fun automationGasPedalOnlyEcoNor(context: Context): Boolean =
        prefs(context).getBoolean(KEY_AUTOMATION_GAS_PEDAL_ONLY_ECO_NOR, true)

    fun setAutomationGasPedalOnlyEcoNor(context: Context, enabled: Boolean) {
        prefs(context).edit()
            .putBoolean(KEY_AUTOMATION_GAS_PEDAL_ONLY_ECO_NOR, enabled)
            .apply()
        automationsRevision.update { it + 1 }
    }

    fun automationGasPedalThresholds(context: Context): Pair<Int, Int> =
        normalizeAutomationGasPedalThresholds(
            sportPercent = prefs(context).getInt(
                KEY_AUTOMATION_GAS_PEDAL_SPORT_THRESHOLD_PERCENT,
                AUTOMATION_GAS_PEDAL_SPORT_THRESHOLD_DEFAULT_PERCENT,
            ),
            norPercent = prefs(context).getInt(
                KEY_AUTOMATION_GAS_PEDAL_NOR_THRESHOLD_PERCENT,
                AUTOMATION_GAS_PEDAL_NOR_THRESHOLD_DEFAULT_PERCENT,
            ),
        )

    fun setAutomationGasPedalThresholds(
        context: Context,
        sportPercent: Int,
        norPercent: Int,
    ) {
        val (sport, nor) = normalizeAutomationGasPedalThresholds(sportPercent, norPercent)
        if (automationGasPedalThresholds(context) == sport to nor) return
        prefs(context).edit()
            .putInt(KEY_AUTOMATION_GAS_PEDAL_SPORT_THRESHOLD_PERCENT, sport)
            .putInt(KEY_AUTOMATION_GAS_PEDAL_NOR_THRESHOLD_PERCENT, nor)
            .apply()
        automationsRevision.update { it + 1 }
    }

    fun automationGasPedalNorDelaySeconds(context: Context): Int =
        prefs(context)
            .getInt(
                KEY_AUTOMATION_GAS_PEDAL_NOR_DELAY_SECONDS,
                AUTOMATION_GAS_PEDAL_NOR_DELAY_DEFAULT_SECONDS,
            )
            .coerceIn(
                AUTOMATION_GAS_PEDAL_NOR_DELAY_MIN_SECONDS,
                AUTOMATION_GAS_PEDAL_NOR_DELAY_MAX_SECONDS,
            )

    fun setAutomationGasPedalNorDelaySeconds(context: Context, seconds: Int) {
        val clamped = seconds.coerceIn(
            AUTOMATION_GAS_PEDAL_NOR_DELAY_MIN_SECONDS,
            AUTOMATION_GAS_PEDAL_NOR_DELAY_MAX_SECONDS,
        )
        if (automationGasPedalNorDelaySeconds(context) == clamped) return
        prefs(context).edit()
            .putInt(KEY_AUTOMATION_GAS_PEDAL_NOR_DELAY_SECONDS, clamped)
            .apply()
        automationsRevision.update { it + 1 }
    }

    fun automationParkingRadarStopEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_AUTOMATION_PARKING_RADAR_STOP_ENABLED, false)

    fun setAutomationParkingRadarStopEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit()
            .putBoolean(KEY_AUTOMATION_PARKING_RADAR_STOP_ENABLED, enabled)
            .apply()
        automationsRevision.update { it + 1 }
    }

    fun automationSeatHeatStepDownEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_AUTOMATION_SEAT_HEAT_STEP_DOWN_ENABLED, false)

    fun setAutomationSeatHeatStepDownEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit()
            .putBoolean(KEY_AUTOMATION_SEAT_HEAT_STEP_DOWN_ENABLED, enabled)
            .apply()
        automationsRevision.update { it + 1 }
    }

    fun automationSeatHeatStepDownTo2Minutes(context: Context): Int =
        prefs(context)
            .getInt(
                KEY_AUTOMATION_SEAT_HEAT_STEP_DOWN_TO_2_MINUTES,
                AUTOMATION_SEAT_HEAT_STEP_DOWN_TO_2_DEFAULT_MINUTES,
            )
            .coerceIn(
                AUTOMATION_SEAT_HEAT_STEP_DOWN_MIN_MINUTES,
                AUTOMATION_SEAT_HEAT_STEP_DOWN_MAX_MINUTES,
            )

    fun setAutomationSeatHeatStepDownTo2Minutes(context: Context, minutes: Int) {
        val clamped = minutes.coerceIn(
            AUTOMATION_SEAT_HEAT_STEP_DOWN_MIN_MINUTES,
            AUTOMATION_SEAT_HEAT_STEP_DOWN_MAX_MINUTES,
        )
        if (automationSeatHeatStepDownTo2Minutes(context) == clamped) return
        prefs(context).edit()
            .putInt(KEY_AUTOMATION_SEAT_HEAT_STEP_DOWN_TO_2_MINUTES, clamped)
            .apply()
        automationsRevision.update { it + 1 }
    }

    fun automationSeatHeatStepDownTo1Minutes(context: Context): Int =
        prefs(context)
            .getInt(
                KEY_AUTOMATION_SEAT_HEAT_STEP_DOWN_TO_1_MINUTES,
                AUTOMATION_SEAT_HEAT_STEP_DOWN_TO_1_DEFAULT_MINUTES,
            )
            .coerceIn(
                AUTOMATION_SEAT_HEAT_STEP_DOWN_MIN_MINUTES,
                AUTOMATION_SEAT_HEAT_STEP_DOWN_MAX_MINUTES,
            )

    fun setAutomationSeatHeatStepDownTo1Minutes(context: Context, minutes: Int) {
        val clamped = minutes.coerceIn(
            AUTOMATION_SEAT_HEAT_STEP_DOWN_MIN_MINUTES,
            AUTOMATION_SEAT_HEAT_STEP_DOWN_MAX_MINUTES,
        )
        if (automationSeatHeatStepDownTo1Minutes(context) == clamped) return
        prefs(context).edit()
            .putInt(KEY_AUTOMATION_SEAT_HEAT_STEP_DOWN_TO_1_MINUTES, clamped)
            .apply()
        automationsRevision.update { it + 1 }
    }

    fun automationSeatHeatStepDownToOffMinutes(context: Context): Int =
        prefs(context)
            .getInt(
                KEY_AUTOMATION_SEAT_HEAT_STEP_DOWN_TO_OFF_MINUTES,
                AUTOMATION_SEAT_HEAT_STEP_DOWN_TO_OFF_DEFAULT_MINUTES,
            )
            .coerceIn(
                AUTOMATION_SEAT_HEAT_STEP_DOWN_MIN_MINUTES,
                AUTOMATION_SEAT_HEAT_STEP_DOWN_MAX_MINUTES,
            )

    fun setAutomationSeatHeatStepDownToOffMinutes(context: Context, minutes: Int) {
        val clamped = minutes.coerceIn(
            AUTOMATION_SEAT_HEAT_STEP_DOWN_MIN_MINUTES,
            AUTOMATION_SEAT_HEAT_STEP_DOWN_MAX_MINUTES,
        )
        if (automationSeatHeatStepDownToOffMinutes(context) == clamped) return
        prefs(context).edit()
            .putInt(KEY_AUTOMATION_SEAT_HEAT_STEP_DOWN_TO_OFF_MINUTES, clamped)
            .apply()
        automationsRevision.update { it + 1 }
    }

    fun automationStartupHeatEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_AUTOMATION_STARTUP_HEAT_ENABLED, false)

    fun setAutomationStartupHeatEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit()
            .putBoolean(KEY_AUTOMATION_STARTUP_HEAT_ENABLED, enabled)
            .apply()
        automationsRevision.update { it + 1 }
    }

    fun automationStartupHeatWindscreenEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_AUTOMATION_STARTUP_HEAT_WINDSCREEN_ENABLED, false)

    fun setAutomationStartupHeatWindscreenEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit()
            .putBoolean(KEY_AUTOMATION_STARTUP_HEAT_WINDSCREEN_ENABLED, enabled)
            .apply()
        automationsRevision.update { it + 1 }
    }

    fun automationStartupHeatWindscreenDefrostEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_AUTOMATION_STARTUP_HEAT_WINDSCREEN_DEFROST_ENABLED, false)

    fun setAutomationStartupHeatWindscreenDefrostEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit()
            .putBoolean(KEY_AUTOMATION_STARTUP_HEAT_WINDSCREEN_DEFROST_ENABLED, enabled)
            .apply()
        automationsRevision.update { it + 1 }
    }

    fun automationStartupHeatRearMirrorsEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_AUTOMATION_STARTUP_HEAT_REAR_MIRRORS_ENABLED, false)

    fun setAutomationStartupHeatRearMirrorsEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit()
            .putBoolean(KEY_AUTOMATION_STARTUP_HEAT_REAR_MIRRORS_ENABLED, enabled)
            .apply()
        automationsRevision.update { it + 1 }
    }

    fun automationStartupHeatSteeringWheelEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_AUTOMATION_STARTUP_HEAT_STEERING_WHEEL_ENABLED, false)

    fun setAutomationStartupHeatSteeringWheelEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit()
            .putBoolean(KEY_AUTOMATION_STARTUP_HEAT_STEERING_WHEEL_ENABLED, enabled)
            .apply()
        automationsRevision.update { it + 1 }
    }

    fun automationStartupHeatSeatFlEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_AUTOMATION_STARTUP_HEAT_SEAT_FL_ENABLED, false)

    fun setAutomationStartupHeatSeatFlEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit()
            .putBoolean(KEY_AUTOMATION_STARTUP_HEAT_SEAT_FL_ENABLED, enabled)
            .apply()
        automationsRevision.update { it + 1 }
    }

    fun automationStartupHeatSeatFrEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_AUTOMATION_STARTUP_HEAT_SEAT_FR_ENABLED, false)

    fun setAutomationStartupHeatSeatFrEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit()
            .putBoolean(KEY_AUTOMATION_STARTUP_HEAT_SEAT_FR_ENABLED, enabled)
            .apply()
        automationsRevision.update { it + 1 }
    }

    fun automationStartupHeatSeatRlEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_AUTOMATION_STARTUP_HEAT_SEAT_RL_ENABLED, false)

    fun setAutomationStartupHeatSeatRlEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit()
            .putBoolean(KEY_AUTOMATION_STARTUP_HEAT_SEAT_RL_ENABLED, enabled)
            .apply()
        automationsRevision.update { it + 1 }
    }

    fun automationStartupHeatSeatRrEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_AUTOMATION_STARTUP_HEAT_SEAT_RR_ENABLED, false)

    fun setAutomationStartupHeatSeatRrEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit()
            .putBoolean(KEY_AUTOMATION_STARTUP_HEAT_SEAT_RR_ENABLED, enabled)
            .apply()
        automationsRevision.update { it + 1 }
    }

    fun automationStartupHeatSeatOutsideTempC(context: Context): Int =
        prefs(context)
            .getInt(
                KEY_AUTOMATION_STARTUP_HEAT_SEAT_OUTSIDE_TEMP_C,
                AUTOMATION_STARTUP_HEAT_SEAT_OUTSIDE_TEMP_DEFAULT_C,
            )
            .coerceIn(
                AUTOMATION_STARTUP_HEAT_SEAT_TEMP_MIN_C,
                AUTOMATION_STARTUP_HEAT_SEAT_TEMP_MAX_C,
            )

    fun setAutomationStartupHeatSeatOutsideTempC(context: Context, tempC: Int) {
        val clamped = tempC.coerceIn(
            AUTOMATION_STARTUP_HEAT_SEAT_TEMP_MIN_C,
            AUTOMATION_STARTUP_HEAT_SEAT_TEMP_MAX_C,
        )
        if (automationStartupHeatSeatOutsideTempC(context) == clamped) return
        prefs(context).edit()
            .putInt(KEY_AUTOMATION_STARTUP_HEAT_SEAT_OUTSIDE_TEMP_C, clamped)
            .apply()
        automationsRevision.update { it + 1 }
    }

    fun automationStartupHeatSeatUseInsideTemp(context: Context): Boolean =
        prefs(context).getBoolean(KEY_AUTOMATION_STARTUP_HEAT_SEAT_USE_INSIDE_TEMP, true)

    fun setAutomationStartupHeatSeatUseInsideTemp(context: Context, enabled: Boolean) {
        prefs(context).edit()
            .putBoolean(KEY_AUTOMATION_STARTUP_HEAT_SEAT_USE_INSIDE_TEMP, enabled)
            .apply()
        automationsRevision.update { it + 1 }
    }

    fun automationStartupHeatSeatInsideTempC(context: Context): Int =
        prefs(context)
            .getInt(
                KEY_AUTOMATION_STARTUP_HEAT_SEAT_INSIDE_TEMP_C,
                AUTOMATION_STARTUP_HEAT_SEAT_INSIDE_TEMP_DEFAULT_C,
            )
            .coerceIn(
                AUTOMATION_STARTUP_HEAT_SEAT_TEMP_MIN_C,
                AUTOMATION_STARTUP_HEAT_SEAT_TEMP_MAX_C,
            )

    fun setAutomationStartupHeatSeatInsideTempC(context: Context, tempC: Int) {
        val clamped = tempC.coerceIn(
            AUTOMATION_STARTUP_HEAT_SEAT_TEMP_MIN_C,
            AUTOMATION_STARTUP_HEAT_SEAT_TEMP_MAX_C,
        )
        if (automationStartupHeatSeatInsideTempC(context) == clamped) return
        prefs(context).edit()
            .putInt(KEY_AUTOMATION_STARTUP_HEAT_SEAT_INSIDE_TEMP_C, clamped)
            .apply()
        automationsRevision.update { it + 1 }
    }

    fun automationStartupHeatGlassOutsideTempC(context: Context): Int =
        prefs(context)
            .getInt(
                KEY_AUTOMATION_STARTUP_HEAT_GLASS_OUTSIDE_TEMP_C,
                AUTOMATION_STARTUP_HEAT_GLASS_OUTSIDE_TEMP_DEFAULT_C,
            )
            .coerceIn(
                AUTOMATION_STARTUP_HEAT_GLASS_TEMP_MIN_C,
                AUTOMATION_STARTUP_HEAT_GLASS_TEMP_MAX_C,
            )

    fun setAutomationStartupHeatGlassOutsideTempC(context: Context, tempC: Int) {
        val clamped = tempC.coerceIn(
            AUTOMATION_STARTUP_HEAT_GLASS_TEMP_MIN_C,
            AUTOMATION_STARTUP_HEAT_GLASS_TEMP_MAX_C,
        )
        if (automationStartupHeatGlassOutsideTempC(context) == clamped) return
        prefs(context).edit()
            .putInt(KEY_AUTOMATION_STARTUP_HEAT_GLASS_OUTSIDE_TEMP_C, clamped)
            .apply()
        automationsRevision.update { it + 1 }
    }

    fun automationSunshadeOpenOnDriveEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_AUTOMATION_SUNSHADE_OPEN_ON_DRIVE_ENABLED, false)

    fun setAutomationSunshadeOpenOnDriveEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit()
            .putBoolean(KEY_AUTOMATION_SUNSHADE_OPEN_ON_DRIVE_ENABLED, enabled)
            .apply()
        automationsRevision.update { it + 1 }
    }

    fun automationBrightScreenOnCameraEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_AUTOMATION_BRIGHT_SCREEN_ON_CAMERA_ENABLED, false)

    fun setAutomationBrightScreenOnCameraEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit()
            .putBoolean(KEY_AUTOMATION_BRIGHT_SCREEN_ON_CAMERA_ENABLED, enabled)
            .apply()
        automationsRevision.update { it + 1 }
    }

    internal fun normalizeAutomationPm25FilterThresholds(
        offThreshold: Int,
        onThreshold: Int,
    ): Pair<Int, Int> {
        var off = offThreshold.coerceIn(AUTOMATION_PM25_FILTER_MIN, AUTOMATION_PM25_FILTER_MAX)
        var on = onThreshold.coerceIn(AUTOMATION_PM25_FILTER_MIN, AUTOMATION_PM25_FILTER_MAX)
        if (on <= off) {
            if (off < AUTOMATION_PM25_FILTER_MAX) {
                on = off + 1
            } else {
                off = AUTOMATION_PM25_FILTER_MAX - 1
                on = AUTOMATION_PM25_FILTER_MAX
            }
        }
        return off to on
    }

    fun automationPm25FilterEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_AUTOMATION_PM25_FILTER_ENABLED, false)

    fun setAutomationPm25FilterEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit()
            .putBoolean(KEY_AUTOMATION_PM25_FILTER_ENABLED, enabled)
            .apply()
        automationsRevision.update { it + 1 }
    }

    fun automationPm25FilterThresholds(context: Context): Pair<Int, Int> {
        val p = prefs(context)
        val rawOff = p.getInt(
            KEY_AUTOMATION_PM25_FILTER_OFF_THRESHOLD,
            AUTOMATION_PM25_FILTER_OFF_DEFAULT,
        )
        val rawOn = p.getInt(
            KEY_AUTOMATION_PM25_FILTER_ON_THRESHOLD,
            AUTOMATION_PM25_FILTER_ON_DEFAULT,
        )
        return normalizeAutomationPm25FilterThresholds(rawOff, rawOn)
    }

    fun setAutomationPm25FilterThresholds(
        context: Context,
        offThreshold: Int,
        onThreshold: Int,
    ) {
        val (off, on) = normalizeAutomationPm25FilterThresholds(offThreshold, onThreshold)
        prefs(context).edit()
            .putInt(KEY_AUTOMATION_PM25_FILTER_OFF_THRESHOLD, off)
            .putInt(KEY_AUTOMATION_PM25_FILTER_ON_THRESHOLD, on)
            .apply()
        automationsRevision.update { it + 1 }
    }

    fun interfaceStyleMode(context: Context): InterfaceStyleMode =
        resolveInterfaceStyleMode(experimentalFloatingUi(context))

    fun setInterfaceStyleMode(context: Context, mode: InterfaceStyleMode) {
        val editor = prefs(context).edit()
        applyInterfaceStyleModePrefs(mode) { key, value ->
            editor.putBoolean(key, value)
        }
        editor.apply()
        experimentalFloatingUiRevision.update { it + 1 }
        if (mode == InterfaceStyleMode.MODERN) {
            experimentalFloatingCornersGlesRevision.update { it + 1 }
            experimentalFloatingCornersOverlayRevision.update { it + 1 }
            floatingUiCardBorderRevision.update { it + 1 }
        }
    }

    fun experimentalFloatingUi(context: Context): Boolean =
        prefs(context).getBoolean(KEY_EXPERIMENTAL_FLOATING_UI, true)

    fun setExperimentalFloatingUi(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_EXPERIMENTAL_FLOATING_UI, enabled).apply()
        experimentalFloatingUiRevision.update { it + 1 }
    }

    private fun readFloatingPanelTransparency(context: Context, key: String): Int {
        val sharedPrefs = prefs(context)
        val themeSpecific = if (sharedPrefs.contains(key)) {
            sharedPrefs.getInt(key, FLOATING_PANEL_TRANSPARENCY_DEFAULT)
        } else {
            null
        }
        val legacy = if (sharedPrefs.contains(KEY_FLOATING_UI_PANEL_TRANSPARENCY)) {
            sharedPrefs.getInt(
                KEY_FLOATING_UI_PANEL_TRANSPARENCY,
                FLOATING_PANEL_TRANSPARENCY_DEFAULT,
            )
        } else {
            null
        }
        return resolveFloatingPanelTransparencyValue(
            themeSpecificValue = themeSpecific,
            legacyValue = legacy,
        )
    }

    fun floatingUiPanelTransparencyLight(context: Context): Int =
        readFloatingPanelTransparency(context, KEY_FLOATING_UI_PANEL_TRANSPARENCY_LIGHT)

    fun setFloatingUiPanelTransparencyLight(context: Context, percent: Int) {
        val clamped = normalizeFloatingPanelTransparency(percent)
        prefs(context).edit().putInt(KEY_FLOATING_UI_PANEL_TRANSPARENCY_LIGHT, clamped).apply()
        floatingUiPanelTransparencyRevision.update { it + 1 }
    }

    fun floatingUiPanelTransparencyDark(context: Context): Int =
        readFloatingPanelTransparency(context, KEY_FLOATING_UI_PANEL_TRANSPARENCY_DARK)

    fun setFloatingUiPanelTransparencyDark(context: Context, percent: Int) {
        val clamped = normalizeFloatingPanelTransparency(percent)
        prefs(context).edit().putInt(KEY_FLOATING_UI_PANEL_TRANSPARENCY_DARK, clamped).apply()
        floatingUiPanelTransparencyRevision.update { it + 1 }
    }

    fun floatingUiPanelTransparency(context: Context, isDarkTheme: Boolean): Int =
        if (isDarkTheme) {
            floatingUiPanelTransparencyDark(context)
        } else {
            floatingUiPanelTransparencyLight(context)
        }

    fun contentSaturationLight(context: Context): Int = normalizeContentSaturation(
        prefs(context).getInt(KEY_CONTENT_SATURATION_LIGHT, CONTENT_SATURATION_DEFAULT),
    )

    fun setContentSaturationLight(context: Context, percent: Int) {
        val clamped = normalizeContentSaturation(percent)
        prefs(context).edit().putInt(KEY_CONTENT_SATURATION_LIGHT, clamped).apply()
        LauncherThemeState.setContentSaturationLight(clamped)
        contentSaturationRevision.update { it + 1 }
    }

    fun contentSaturationDark(context: Context): Int = normalizeContentSaturation(
        prefs(context).getInt(KEY_CONTENT_SATURATION_DARK, CONTENT_SATURATION_DEFAULT),
    )

    fun setContentSaturationDark(context: Context, percent: Int) {
        val clamped = normalizeContentSaturation(percent)
        prefs(context).edit().putInt(KEY_CONTENT_SATURATION_DARK, clamped).apply()
        LauncherThemeState.setContentSaturationDark(clamped)
        contentSaturationRevision.update { it + 1 }
    }

    fun floatingUiCardBorder(context: Context): Boolean =
        prefs(context).getBoolean(KEY_FLOATING_UI_CARD_BORDER, false)

    fun setFloatingUiCardBorder(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_FLOATING_UI_CARD_BORDER, enabled).apply()
        floatingUiCardBorderRevision.update { it + 1 }
    }

    fun floatingUiCornerRadiusDp(context: Context): Int =
        normalizeFloatingCardCornerRadius(
            prefs(context).getInt(KEY_FLOATING_UI_CORNER_RADIUS, FLOATING_CARD_CORNER_RADIUS_DEFAULT),
        )

    fun setFloatingUiCornerRadiusDp(context: Context, radiusDp: Int) {
        val clamped = normalizeFloatingCardCornerRadius(radiusDp)
        prefs(context).edit().putInt(KEY_FLOATING_UI_CORNER_RADIUS, clamped).apply()
        floatingUiCornerRadiusRevision.update { it + 1 }
    }

    fun experimentalFloatingCornersOverlay(context: Context): Boolean =
        prefs(context).getBoolean(KEY_EXPERIMENTAL_FLOATING_CORNERS_OVERLAY, true)

    fun setExperimentalFloatingCornersOverlay(context: Context, enabled: Boolean) {
        val editor = prefs(context).edit()
            .putBoolean(KEY_EXPERIMENTAL_FLOATING_CORNERS_OVERLAY, enabled)
        if (enabled) {
            editor.putBoolean(KEY_EXPERIMENTAL_FLOATING_CORNERS_GLES, false)
        }
        editor.apply()
        experimentalFloatingCornersOverlayRevision.update { it + 1 }
        if (enabled) {
            experimentalFloatingCornersGlesRevision.update { it + 1 }
        }
    }

    fun experimentalFloatingCornersGles(context: Context): Boolean =
        prefs(context).getBoolean(KEY_EXPERIMENTAL_FLOATING_CORNERS_GLES, false)

    fun setExperimentalFloatingCornersGles(context: Context, enabled: Boolean) {
        val editor = prefs(context).edit()
            .putBoolean(KEY_EXPERIMENTAL_FLOATING_CORNERS_GLES, enabled)
        if (enabled) {
            editor.putBoolean(KEY_EXPERIMENTAL_FLOATING_CORNERS_OVERLAY, false)
        }
        editor.apply()
        experimentalFloatingCornersGlesRevision.update { it + 1 }
        if (enabled) {
            experimentalFloatingCornersOverlayRevision.update { it + 1 }
        }
    }

    fun isAnyDclwmRequired(context: Context): Boolean =
        experimentalHideAppsOnHome(context) ||
            experimentalHomeMoveTaskToBack(context) ||
            experimentalHomeWindowingMode(context) ||
            experimentalVirtualDisplayMode(context)

    fun bootLogEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_BOOT_LOG_ENABLED, false)

    fun setBootLogEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_BOOT_LOG_ENABLED, enabled).apply()
        bootLogRevision.value++
    }

    fun disableMediaCardCoverColor(context: Context): Boolean =
        prefs(context).getBoolean(KEY_DISABLE_MEDIA_CARD_COVER_COLOR, false)

    fun setDisableMediaCardCoverColor(context: Context, disabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_DISABLE_MEDIA_CARD_COVER_COLOR, disabled).apply()
        disableMediaCardCoverColorRevision.value++
    }

    fun dockIconScale(context: Context): Float =
        prefs(context).getFloat(KEY_DOCK_ICON_SCALE, DOCK_ICON_SCALE_DEFAULT)
            .coerceIn(DOCK_ICON_SCALE_MIN, DOCK_ICON_SCALE_MAX)

    fun setDockIconScale(context: Context, scale: Float) {
        val next = scale.coerceIn(DOCK_ICON_SCALE_MIN, DOCK_ICON_SCALE_MAX)
        prefs(context).edit().putFloat(KEY_DOCK_ICON_SCALE, next).apply()
        dockIconScaleRevision.value++
    }

    fun topBarHeightDp(context: Context): Int =
        prefs(context).getInt(KEY_TOP_BAR_HEIGHT, TOP_BAR_HEIGHT_DEFAULT)
            .coerceIn(TOP_BAR_HEIGHT_MIN, TOP_BAR_HEIGHT_MAX)

    fun setTopBarHeightDp(context: Context, heightDp: Int) {
        val next = heightDp.coerceIn(TOP_BAR_HEIGHT_MIN, TOP_BAR_HEIGHT_MAX)
        prefs(context).edit().putInt(KEY_TOP_BAR_HEIGHT, next).apply()
        topBarHeightRevision.value++
    }

    fun topBarLeftIndicatorsVisible(context: Context): Boolean =
        prefs(context).getBoolean(KEY_TOP_BAR_LEFT_INDICATORS_VISIBLE, true)

    fun setTopBarLeftIndicatorsVisible(context: Context, visible: Boolean) {
        prefs(context).edit().putBoolean(KEY_TOP_BAR_LEFT_INDICATORS_VISIBLE, visible).apply()
        topBarLeftIndicatorsRevision.value++
    }

    fun ignoreIdleFuel(context: Context): Boolean =
        prefs(context).getBoolean(KEY_IGNORE_IDLE_FUEL, false)

    fun setIgnoreIdleFuel(context: Context, ignore: Boolean) {
        prefs(context).edit().putBoolean(KEY_IGNORE_IDLE_FUEL, ignore).apply()
        ignoreIdleFuelRevision.value++
        CanDataRepository.onIgnoreIdleFuelSettingChanged()
    }

    private val topBarModemCellularVisibleRevision = registeredRevisionFlow()
    internal val topBarModemCellularVisibleRevisionFlow: StateFlow<Int> = topBarModemCellularVisibleRevision

    fun topBarCellularNetworkTypeVisible(context: Context): Boolean =
        prefs(context).getBoolean("top_bar_cellular_network_type_visible", true)

    fun setTopBarCellularNetworkTypeVisible(context: Context, visible: Boolean) {
        prefs(context).edit().putBoolean("top_bar_cellular_network_type_visible", visible).apply()
        topBarCellularNetworkTypeVisibleRevision.value++
    }

    fun topBarModemCellularVisible(context: Context): Boolean =
        prefs(context).getBoolean("top_bar_modem_cellular_visible", false)

    fun setTopBarModemCellularVisible(context: Context, visible: Boolean) {
        prefs(context).edit().putBoolean("top_bar_modem_cellular_visible", visible).apply()
        topBarModemCellularVisibleRevision.value++
    }

    fun topBarIndicatorsBorderEnabled(context: Context): Boolean =
        prefs(context).getBoolean("top_bar_indicators_border_enabled", true)

    fun setTopBarIndicatorsBorderEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean("top_bar_indicators_border_enabled", enabled).apply()
        topBarIndicatorsBorderRevision.value++
    }

    fun topBarIndicatorsBackgroundEnabled(context: Context): Boolean =
        prefs(context).getBoolean("top_bar_indicators_background_enabled", false)

    fun setTopBarIndicatorsBackgroundEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean("top_bar_indicators_background_enabled", enabled).apply()
        topBarIndicatorsBackgroundRevision.value++
    }

    fun topBarTimeSignalBorderEnabled(context: Context): Boolean =
        prefs(context).getBoolean("top_bar_time_signal_border_enabled", true)

    fun setTopBarTimeSignalBorderEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean("top_bar_time_signal_border_enabled", enabled).apply()
        topBarTimeSignalBorderRevision.value++
    }

    fun topBarItems(context: Context): List<String> {
        val raw = prefs(context).getString(KEY_TOP_BAR_ITEMS, null) ?: return DEFAULT_TOP_BAR_ITEMS
        if (raw.isBlank()) return emptyList()
        return raw.split('|').filter { it.isNotBlank() }
    }

    fun setTopBarItems(context: Context, items: List<String>) {
        val encoded = items.joinToString("|")
        prefs(context).edit().putString(KEY_TOP_BAR_ITEMS, encoded).apply()
        topBarItemsRevision.value++
    }

    fun topBarRightItems(context: Context): List<String> {
        val raw = prefs(context).getString(KEY_TOP_BAR_RIGHT_ITEMS, null) ?: return DEFAULT_TOP_BAR_RIGHT_ITEMS
        if (raw.isBlank()) return emptyList()
        val items = raw.split('|').filter { it.isNotBlank() }
        if (items == listOf("connectivity", "time", "date")) {
            return DEFAULT_TOP_BAR_RIGHT_ITEMS
        }
        return items
    }

    fun setTopBarRightItems(context: Context, items: List<String>) {
        val encoded = items.joinToString("|")
        prefs(context).edit().putString(KEY_TOP_BAR_RIGHT_ITEMS, encoded).apply()
        topBarItemsRevision.value++
    }

    fun addTopBarItem(context: Context, itemId: String, toRightSide: Boolean = false) {
        val currentLeft = topBarItems(context).toMutableList()
        val currentRight = topBarRightItems(context).toMutableList()

        val finalId = if (itemId == "spacer_small" || itemId.startsWith("spacer_small")) {
            "spacer_small_${System.currentTimeMillis()}"
        } else if (itemId == "spacer" || itemId.startsWith("spacer")) {
            "spacer_${System.currentTimeMillis()}"
        } else {
            if (currentLeft.contains(itemId) || currentRight.contains(itemId)) return
            itemId
        }

        if (toRightSide) {
            currentRight.add(finalId)
            setTopBarRightItems(context, currentRight)
        } else {
            currentLeft.add(finalId)
            setTopBarItems(context, currentLeft)
        }
    }

    fun removeTopBarItem(context: Context, itemId: String) {
        val currentLeft = topBarItems(context).toMutableList()
        val currentRight = topBarRightItems(context).toMutableList()

        if (currentLeft.remove(itemId)) {
            setTopBarItems(context, currentLeft)
        }
        if (currentRight.remove(itemId)) {
            setTopBarRightItems(context, currentRight)
        }
    }

    fun reorderTopBarItem(context: Context, fromIndex: Int, toIndex: Int, isRightSide: Boolean = false) {
        val current = (if (isRightSide) topBarRightItems(context) else topBarItems(context)).toMutableList()
        if (fromIndex !in current.indices || toIndex !in current.indices || fromIndex == toIndex) return
        val item = current.removeAt(fromIndex)
        current.add(toIndex, item)
        if (isRightSide) {
            setTopBarRightItems(context, current)
        } else {
            setTopBarItems(context, current)
        }
    }

    fun moveTopBarItemSide(context: Context, itemId: String, fromRightSide: Boolean, toRightSide: Boolean) {
        if (fromRightSide == toRightSide) return
        val currentLeft = topBarItems(context).toMutableList()
        val currentRight = topBarRightItems(context).toMutableList()

        if (fromRightSide) {
            if (currentRight.remove(itemId)) {
                if (!currentLeft.contains(itemId)) currentLeft.add(itemId)
                setTopBarItems(context, currentLeft)
                setTopBarRightItems(context, currentRight)
            }
        } else {
            if (currentLeft.remove(itemId)) {
                if (!currentRight.contains(itemId)) currentRight.add(itemId)
                setTopBarItems(context, currentLeft)
                setTopBarRightItems(context, currentRight)
            }
        }
    }

    fun bottomBarHeightDp(context: Context): Int =
        prefs(context).getInt(KEY_BOTTOM_BAR_HEIGHT, BOTTOM_BAR_HEIGHT_DEFAULT)
            .coerceIn(BOTTOM_BAR_HEIGHT_MIN, BOTTOM_BAR_HEIGHT_MAX)

    fun setBottomBarHeightDp(context: Context, heightDp: Int) {
        val next = heightDp.coerceIn(BOTTOM_BAR_HEIGHT_MIN, BOTTOM_BAR_HEIGHT_MAX)
        prefs(context).edit().putInt(KEY_BOTTOM_BAR_HEIGHT, next).apply()
        bottomBarHeightRevision.value++
    }

    fun floatingHomeSizeDp(context: Context): Int =
        prefs(context).getInt(KEY_FLOATING_HOME_SIZE, FLOATING_HOME_SIZE_DEFAULT)
            .coerceIn(FLOATING_HOME_SIZE_MIN, FLOATING_HOME_SIZE_MAX)

    fun setFloatingHomeSizeDp(context: Context, sizeDp: Int) {
        val next = sizeDp.coerceIn(FLOATING_HOME_SIZE_MIN, FLOATING_HOME_SIZE_MAX)
        prefs(context).edit().putInt(KEY_FLOATING_HOME_SIZE, next).apply()
        floatingHomeSizeRevision.value++
    }

    internal fun normalizeHomePage(page: Int): Int =
        page.coerceIn(0, HOME_PAGE_COUNT - 1)

    internal fun gridColumnsKeyForPage(page: Int): String =
        when (val normalized = normalizeHomePage(page)) {
            0 -> KEY_GRID_COLUMNS
            else -> "${KEY_GRID_COLUMNS}_page_$normalized"
        }

    internal fun gridRowsKeyForPage(page: Int): String =
        when (val normalized = normalizeHomePage(page)) {
            0 -> KEY_GRID_ROWS
            else -> "${KEY_GRID_ROWS}_page_$normalized"
        }

    internal fun gridCellSpacingKeyForPage(page: Int): String =
        when (val normalized = normalizeHomePage(page)) {
            0 -> KEY_GRID_CELL_SPACING
            else -> "${KEY_GRID_CELL_SPACING}_page_$normalized"
        }

    internal fun homeIconScaleKeyForPage(page: Int): String =
        when (val normalized = normalizeHomePage(page)) {
            0 -> KEY_HOME_ICON_SCALE
            else -> "${KEY_HOME_ICON_SCALE}_page_$normalized"
        }

    private val homePageLock = Any()

    internal fun normalizeHomeWheelPages(mode: String?): String = when (mode) {
        HOME_WHEEL_PAGES_1_2 -> HOME_WHEEL_PAGES_1_2
        HOME_WHEEL_PAGES_1_3 -> HOME_WHEEL_PAGES_1_3
        HOME_WHEEL_PAGES_2_3 -> HOME_WHEEL_PAGES_2_3
        else -> HOME_WHEEL_PAGES_1_2_3
    }

    internal fun homeWheelPageIndices(mode: String?): List<Int> = when (normalizeHomeWheelPages(mode)) {
        HOME_WHEEL_PAGES_1_2 -> listOf(0, 1)
        HOME_WHEEL_PAGES_1_3 -> listOf(0, 2)
        HOME_WHEEL_PAGES_2_3 -> listOf(1, 2)
        else -> listOf(0, 1, 2)
    }

    internal fun nextHomePage(
        currentPage: Int,
        pageCount: Int = HOME_PAGE_COUNT,
        allowedPages: List<Int>? = null,
    ): Int {
        if (pageCount <= 1) return 0
        val normalized = currentPage.coerceIn(0, pageCount - 1)
        val cycle = allowedPages
            ?.asSequence()
            ?.map { it.coerceIn(0, pageCount - 1) }
            ?.distinct()
            ?.sorted()
            ?.toList()
            .orEmpty()
        if (cycle.isEmpty()) return (normalized + 1) % pageCount
        val idx = cycle.indexOf(normalized)
        return if (idx >= 0) {
            cycle[(idx + 1) % cycle.size]
        } else {
            cycle.first()
        }
    }

    fun homeCurrentPage(context: Context): Int =
        normalizeHomePage(prefs(context).getInt(KEY_HOME_CURRENT_PAGE, HOME_PAGE_DEFAULT))

    fun setHomeCurrentPage(context: Context, page: Int) {
        val next = normalizeHomePage(page)
        val p = prefs(context)
        if (p.getInt(KEY_HOME_CURRENT_PAGE, HOME_PAGE_DEFAULT) == next) return
        // commit() ensures the last active desktop page survives sudden head-unit power loss.
        p.edit().putInt(KEY_HOME_CURRENT_PAGE, next).commit()
        homeCurrentPageRevision.update { it + 1 }
    }

    fun cycleHomeCurrentPage(context: Context): Int = synchronized(homePageLock) {
        val allowed = homeWheelPageIndices(homeWheelPageSwitchPages(context))
        val next = nextHomePage(homeCurrentPage(context), allowedPages = allowed)
        setHomeCurrentPage(context, next)
        next
    }

    fun homeWheelPageSwitchEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_HOME_WHEEL_PAGE_SWITCH_ENABLED, false)

    fun setHomeWheelPageSwitchEnabled(context: Context, enabled: Boolean) {
        val p = prefs(context)
        if (p.getBoolean(KEY_HOME_WHEEL_PAGE_SWITCH_ENABLED, false) == enabled) return
        p.edit().putBoolean(KEY_HOME_WHEEL_PAGE_SWITCH_ENABLED, enabled).apply()
        homeWheelPageSwitchRevision.update { it + 1 }
    }

    fun homeWheelPageSwitchPages(context: Context): String =
        normalizeHomeWheelPages(prefs(context).getString(KEY_HOME_WHEEL_PAGE_SWITCH_PAGES, DEFAULT_HOME_WHEEL_PAGES))

    fun setHomeWheelPageSwitchPages(context: Context, mode: String) {
        val next = normalizeHomeWheelPages(mode)
        val p = prefs(context)
        if (normalizeHomeWheelPages(p.getString(KEY_HOME_WHEEL_PAGE_SWITCH_PAGES, DEFAULT_HOME_WHEEL_PAGES)) == next) {
            return
        }
        p.edit().putString(KEY_HOME_WHEEL_PAGE_SWITCH_PAGES, next).apply()
        homeWheelPageSwitchRevision.update { it + 1 }
    }

    fun homeAutoPageSwitchEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_HOME_AUTO_PAGE_SWITCH_ENABLED, false)

    fun setHomeAutoPageSwitchEnabled(context: Context, enabled: Boolean) {
        val p = prefs(context)
        if (p.getBoolean(KEY_HOME_AUTO_PAGE_SWITCH_ENABLED, false) == enabled) return
        p.edit().putBoolean(KEY_HOME_AUTO_PAGE_SWITCH_ENABLED, enabled).apply()
        homeAutoPageSwitchRevision.value++
    }

    fun homeAutoPageParkStart(context: Context): Int =
        normalizeHomePage(prefs(context).getInt(KEY_HOME_AUTO_PAGE_PARK_START, HOME_PAGE_DEFAULT))

    fun setHomeAutoPageParkStart(context: Context, page: Int) {
        val next = normalizeHomePage(page)
        val p = prefs(context)
        if (p.getInt(KEY_HOME_AUTO_PAGE_PARK_START, HOME_PAGE_DEFAULT) == next) return
        p.edit().putInt(KEY_HOME_AUTO_PAGE_PARK_START, next).apply()
        homeAutoPageSwitchRevision.value++
    }

    fun homeAutoPageDrive(context: Context): Int =
        normalizeHomePage(prefs(context).getInt(KEY_HOME_AUTO_PAGE_DRIVE, HOME_PAGE_DEFAULT))

    fun setHomeAutoPageDrive(context: Context, page: Int) {
        val next = normalizeHomePage(page)
        val p = prefs(context)
        if (p.getInt(KEY_HOME_AUTO_PAGE_DRIVE, HOME_PAGE_DEFAULT) == next) return
        p.edit().putInt(KEY_HOME_AUTO_PAGE_DRIVE, next).apply()
        homeAutoPageSwitchRevision.value++
    }

    fun homeAutoPageParkReturn(context: Context): Int =
        normalizeHomePage(prefs(context).getInt(KEY_HOME_AUTO_PAGE_PARK_RETURN, HOME_PAGE_DEFAULT))

    fun setHomeAutoPageParkReturn(context: Context, page: Int) {
        val next = normalizeHomePage(page)
        val p = prefs(context)
        if (p.getInt(KEY_HOME_AUTO_PAGE_PARK_RETURN, HOME_PAGE_DEFAULT) == next) return
        p.edit().putInt(KEY_HOME_AUTO_PAGE_PARK_RETURN, next).apply()
        homeAutoPageSwitchRevision.value++
    }

    internal fun homeAutoPageRules(context: Context): CustomAdasSmartRules =
        CustomAdasSmartRules(
            enabled = homeAutoPageSwitchEnabled(context),
            parkStartPageIndex = homeAutoPageParkStart(context),
            drivePageIndex = homeAutoPageDrive(context),
            parkReturnPageIndex = homeAutoPageParkReturn(context),
            preserveManualSwipe = true,
        )

    fun gridColumns(context: Context, page: Int = homeCurrentPage(context)): Int =
        prefs(context).getInt(gridColumnsKeyForPage(page), GRID_COLUMNS_DEFAULT)
            .coerceIn(GRID_COLUMNS_MIN, GRID_COLUMNS_MAX)

    fun setGridColumns(context: Context, cols: Int, page: Int = homeCurrentPage(context)) {
        val next = cols.coerceIn(GRID_COLUMNS_MIN, GRID_COLUMNS_MAX)
        prefs(context).edit().putInt(gridColumnsKeyForPage(page), next).apply()
        gridColumnsRevision.value++
    }

    fun gridRows(context: Context, page: Int = homeCurrentPage(context)): Int =
        prefs(context).getInt(gridRowsKeyForPage(page), GRID_ROWS_DEFAULT)
            .coerceIn(GRID_ROWS_MIN, GRID_ROWS_MAX)

    fun setGridRows(context: Context, rows: Int, page: Int = homeCurrentPage(context)) {
        val normalizedPage = normalizeHomePage(page)
        val next = rows.coerceIn(GRID_ROWS_MIN, GRID_ROWS_MAX)
        prefs(context).edit().putInt(gridRowsKeyForPage(normalizedPage), next).apply()
        val removedWindows = LauncherHomeStore.removeProgramWindowsOutsideRows(
            context = context,
            gridRows = next,
            page = normalizedPage,
        )
        removedWindows.forEach { removed ->
            LauncherVirtualDisplayManager.closeProgramWindow(
                windowId = removed.windowId,
                dismissTask = true,
                markManualClose = false,
            )
        }
        gridRowsRevision.value++
    }

    fun gridRowSpacingDp(context: Context): Int =
        prefs(context).getInt(KEY_GRID_ROW_SPACING, GRID_ROW_SPACING_DEFAULT)
            .coerceIn(GRID_ROW_SPACING_MIN, GRID_ROW_SPACING_MAX)

    fun setGridRowSpacingDp(context: Context, spacingDp: Int) {
        val next = spacingDp.coerceIn(GRID_ROW_SPACING_MIN, GRID_ROW_SPACING_MAX)
        prefs(context).edit().putInt(KEY_GRID_ROW_SPACING, next).apply()
        gridRowSpacingRevision.value++
    }

    fun gridCellSpacingDp(context: Context, page: Int = homeCurrentPage(context)): Int =
        prefs(context).getInt(gridCellSpacingKeyForPage(page), GRID_CELL_SPACING_DEFAULT)
            .coerceIn(GRID_CELL_SPACING_MIN, GRID_CELL_SPACING_MAX)

    fun setGridCellSpacingDp(context: Context, spacingDp: Int, page: Int = homeCurrentPage(context)) {
        val next = spacingDp.coerceIn(GRID_CELL_SPACING_MIN, GRID_CELL_SPACING_MAX)
        prefs(context).edit().putInt(gridCellSpacingKeyForPage(page), next).apply()
        gridCellSpacingRevision.value++
    }

    fun homeIconScale(context: Context, page: Int = homeCurrentPage(context)): Float =
        prefs(context).getFloat(homeIconScaleKeyForPage(page), HOME_ICON_SCALE_DEFAULT)
            .coerceIn(HOME_ICON_SCALE_MIN, HOME_ICON_SCALE_MAX)

    fun setHomeIconScale(context: Context, scale: Float, page: Int = homeCurrentPage(context)) {
        val next = scale.coerceIn(HOME_ICON_SCALE_MIN, HOME_ICON_SCALE_MAX)
        prefs(context).edit().putFloat(homeIconScaleKeyForPage(page), next).apply()
        homeIconScaleRevision.value++
    }

    fun floatingHomeVisible(context: Context): Boolean =
        prefs(context).getBoolean(KEY_FLOATING_HOME_VISIBLE, true)

    fun setFloatingHomeVisible(context: Context, visible: Boolean) {
        prefs(context).edit().putBoolean(KEY_FLOATING_HOME_VISIBLE, visible).apply()
        if (visible) {
            LauncherOverlayBar.show(context)
            // Ensure the floating home slot is cleared if occupied, relocating within actual slots.size.
            val slots = bottomSlotsUnified(context).toMutableList()
            val homeSlot = floatingHomeSlotIndex(context)
            if (homeSlot in slots.indices && slots[homeSlot] != null) {
                val occupied = slots[homeSlot]
                slots[homeSlot] = null
                val freeIdx = slots.indices.firstOrNull { it != homeSlot && slots[it] == null }
                if (freeIdx != null) slots[freeIdx] = occupied
                setBottomSlotsUnified(context, slots)
            }
        } else {
            LauncherOverlayBar.hide()
        }
        floatingHomeVisibleRevision.update { it + 1 }
    }

    fun carModelScale(context: Context): Float =
        prefs(context).getFloat(KEY_CAR_MODEL_SCALE, CAR_MODEL_SCALE_DEFAULT)
            .coerceIn(CAR_MODEL_SCALE_MIN, CAR_MODEL_SCALE_MAX)

    fun setCarModelScale(context: Context, scale: Float) {
        val next = scale.coerceIn(CAR_MODEL_SCALE_MIN, CAR_MODEL_SCALE_MAX)
        prefs(context).edit().putFloat(KEY_CAR_MODEL_SCALE, next).apply()
        carModelScaleRevision.value++
    }

    fun carModelDriveScale(context: Context): Float =
        prefs(context).getFloat(KEY_CAR_MODEL_DRIVE_SCALE, CAR_MODEL_DRIVE_SCALE_DEFAULT)
            .coerceIn(CAR_MODEL_DRIVE_SCALE_MIN, CAR_MODEL_DRIVE_SCALE_MAX)

    fun setCarModelDriveScale(context: Context, scale: Float) {
        val next = scale.coerceIn(CAR_MODEL_DRIVE_SCALE_MIN, CAR_MODEL_DRIVE_SCALE_MAX)
        prefs(context).edit().putFloat(KEY_CAR_MODEL_DRIVE_SCALE, next).apply()
        carModelDriveScaleRevision.value++
    }

    fun carModelVisible(context: Context): Boolean =
        prefs(context).getBoolean(KEY_CAR_MODEL_VISIBLE, true)

    fun setCarModelVisible(context: Context, visible: Boolean) {
        prefs(context).edit().putBoolean(KEY_CAR_MODEL_VISIBLE, visible).apply()
        carModelVisibleRevision.value++
    }

    fun navButtonsVisible(context: Context): Boolean =
        prefs(context).getBoolean(KEY_NAV_BUTTONS_VISIBLE, false)

    fun setNavButtonsVisible(context: Context, visible: Boolean) {
        prefs(context).edit().putBoolean(KEY_NAV_BUTTONS_VISIBLE, visible).apply()
        val slots = bottomSlotsUnified(context).toMutableList()
        val reservedHomeSlot = if (floatingHomeVisible(context)) floatingHomeSlotIndex(context) else -1
        if (visible) {
            if ("home_nav" !in slots) {
                val firstEmpty = slots.indices.firstOrNull { it != reservedHomeSlot && slots[it] == null }
                if (firstEmpty != null) slots[firstEmpty] = "home_nav"
            }
            if ("back_nav" !in slots) {
                val secondEmpty = slots.indices.firstOrNull { it != reservedHomeSlot && slots[it] == null }
                if (secondEmpty != null) slots[secondEmpty] = "back_nav"
            }
        } else {
            for (i in slots.indices) {
                if (slots[i] == "home_nav" || slots[i] == "back_nav") {
                    slots[i] = null
                }
            }
        }
        setBottomSlotsUnified(context, slots)
        navButtonsRevision.update { it + 1 }
    }

    fun adasDistanceTextSize(context: Context): Int =
        prefs(context).getInt(KEY_ADAS_DISTANCE_TEXT_SIZE, ADAS_DISTANCE_TEXT_SIZE_DEFAULT)
            .coerceIn(ADAS_DISTANCE_TEXT_SIZE_MIN, ADAS_DISTANCE_TEXT_SIZE_MAX)

    fun setAdasDistanceTextSize(context: Context, sizeSp: Int) {
        val next = sizeSp.coerceIn(ADAS_DISTANCE_TEXT_SIZE_MIN, ADAS_DISTANCE_TEXT_SIZE_MAX)
        prefs(context).edit().putInt(KEY_ADAS_DISTANCE_TEXT_SIZE, next).apply()
        adasDistanceTextSizeRevision.value++
    }

    fun adasIconScale(context: Context): Int =
        prefs(context).getInt(KEY_ADAS_ICON_SCALE, ADAS_ICON_SCALE_DEFAULT)
            .coerceIn(ADAS_ICON_SCALE_MIN, ADAS_ICON_SCALE_MAX)

    fun setAdasIconScale(context: Context, scalePercent: Int) {
        val next = scalePercent.coerceIn(ADAS_ICON_SCALE_MIN, ADAS_ICON_SCALE_MAX)
        prefs(context).edit().putInt(KEY_ADAS_ICON_SCALE, next).apply()
        adasIconScaleRevision.value++
    }

    fun adasAccBySpeedLimitEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_ADAS_ACC_BY_SPEED_LIMIT_ENABLED, true)

    fun setAdasAccBySpeedLimitEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_ADAS_ACC_BY_SPEED_LIMIT_ENABLED, enabled).apply()
        adasAccBySpeedLimitRevision.value++
    }

    fun adasAccSpeedOffset(context: Context): Int =
        prefs(context).getInt(KEY_ADAS_ACC_SPEED_OFFSET, ADAS_ACC_SPEED_OFFSET_DEFAULT)
            .coerceIn(ADAS_ACC_SPEED_OFFSET_MIN, ADAS_ACC_SPEED_OFFSET_MAX)

    fun setAdasAccSpeedOffset(context: Context, offset: Int) {
        val next = offset.coerceIn(ADAS_ACC_SPEED_OFFSET_MIN, ADAS_ACC_SPEED_OFFSET_MAX)
        prefs(context).edit().putInt(KEY_ADAS_ACC_SPEED_OFFSET, next).apply()
        adasAccSpeedOffsetRevision.value++
    }

    fun adasDistanceLabelOffset(context: Context): Float =
        prefs(context).getFloat(KEY_ADAS_DISTANCE_LABEL_OFFSET, ADAS_DISTANCE_LABEL_OFFSET_DEFAULT)
            .coerceIn(ADAS_DISTANCE_LABEL_OFFSET_MIN, ADAS_DISTANCE_LABEL_OFFSET_MAX)

    fun setAdasDistanceLabelOffset(context: Context, offsetRatio: Float) {
        val next = offsetRatio.coerceIn(ADAS_DISTANCE_LABEL_OFFSET_MIN, ADAS_DISTANCE_LABEL_OFFSET_MAX)
        prefs(context).edit().putFloat(KEY_ADAS_DISTANCE_LABEL_OFFSET, next).apply()
        adasDistanceLabelOffsetRevision.value++
    }

    fun adasDistanceLabelOffsetPercent(context: Context): Float =
        prefs(context).getFloat(KEY_ADAS_DISTANCE_LABEL_OFFSET_PERCENT, 0f).coerceIn(-100f, 100f)

    fun setAdasDistanceLabelOffsetPercent(context: Context, offsetPercent: Float) {
        val next = offsetPercent.coerceIn(-100f, 100f)
        prefs(context).edit().putFloat(KEY_ADAS_DISTANCE_LABEL_OFFSET_PERCENT, next).apply()
        adasDistanceLabelOffsetPercentRevision.value++
    }

    fun adasLeadCarMinDistOffsetPercent(context: Context): Float =
        prefs(context).getFloat(KEY_ADAS_LEAD_CAR_MIN_DIST_OFFSET_PERCENT, 0f).coerceIn(-100f, 100f)

    fun setAdasLeadCarMinDistOffsetPercent(context: Context, offsetPercent: Float) {
        val next = offsetPercent.coerceIn(-100f, 100f)
        prefs(context).edit().putFloat(KEY_ADAS_LEAD_CAR_MIN_DIST_OFFSET_PERCENT, next).apply()
        adasLeadCarMinDistOffsetPercentRevision.value++
    }

    fun adasLeadCarMinDistGapDp(context: Context): Float {
        val prefs = prefs(context)
        if (prefs.contains(KEY_ADAS_LEAD_CAR_MIN_DIST_GAP_DP)) {
            return prefs.getFloat(KEY_ADAS_LEAD_CAR_MIN_DIST_GAP_DP, DEFAULT_ADAS_LEAD_CAR_MIN_DIST_GAP_DP).coerceIn(6f, 80f)
        }
        if (prefs.contains(KEY_ADAS_LEAD_CAR_MIN_DIST_OFFSET_PERCENT)) {
            val oldPercent = prefs.getFloat(KEY_ADAS_LEAD_CAR_MIN_DIST_OFFSET_PERCENT, 0f)
            return (DEFAULT_ADAS_LEAD_CAR_MIN_DIST_GAP_DP + oldPercent * 0.35f).coerceIn(6f, 80f)
        }
        return DEFAULT_ADAS_LEAD_CAR_MIN_DIST_GAP_DP
    }

    fun setAdasLeadCarMinDistGapDp(context: Context, gapDp: Float) {
        val next = gapDp.coerceIn(6f, 80f)
        prefs(context).edit().putFloat(KEY_ADAS_LEAD_CAR_MIN_DIST_GAP_DP, next).apply()
        adasLeadCarMinDistGapDpRevision.value++
    }

    fun adasPanelVisible(context: Context): Boolean =
        prefs(context).getBoolean(KEY_ADAS_PANEL_VISIBLE, true)

    fun setAdasPanelVisible(context: Context, visible: Boolean) {
        prefs(context).edit().putBoolean(KEY_ADAS_PANEL_VISIBLE, visible).apply()
        adasPanelVisibleRevision.value++
        DclUiStateNotifier.notifyUiStateChanged(context, immediate = true)
    }

    fun adasAlertsInLeftPanel(context: Context): Boolean = true

    fun setAdasAlertsInLeftPanel(context: Context, inLeftPanel: Boolean) {
        prefs(context).edit().putBoolean(KEY_ADAS_ALERTS_IN_LEFT_PANEL, true).apply()
        adasAlertsPlacementRevision.value++
    }

    fun adasBsdAlertOverlayEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_ADAS_BSD_ALERT_OVERLAY, true)

    fun setAdasBsdAlertOverlayEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_ADAS_BSD_ALERT_OVERLAY, enabled).apply()
        adasBsdAlertOverlayRevision.value++
    }

    fun adasCompassWidgetEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_ADAS_COMPASS_WIDGET_ENABLED, false)

    fun setAdasCompassWidgetEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_ADAS_COMPASS_WIDGET_ENABLED, enabled).apply()
        adasCompassWidgetRevision.value++
    }

    fun adasCompassYRatio(context: Context): Float =
        prefs(context).getFloat(KEY_ADAS_COMPASS_Y_RATIO, DEFAULT_ADAS_COMPASS_Y_RATIO).coerceIn(0.05f, 0.95f)

    fun setAdasCompassYRatio(context: Context, yRatio: Float) {
        prefs(context).edit().putFloat(KEY_ADAS_COMPASS_Y_RATIO, yRatio.coerceIn(0.05f, 0.95f)).apply()
        adasCompassYRatioRevision.value++
    }

    internal fun snapAdasCompassTextScalePercent(percent: Int): Int {
        val clamped = percent.coerceIn(
            ADAS_COMPASS_TEXT_SCALE_MIN_PERCENT,
            ADAS_COMPASS_TEXT_SCALE_MAX_PERCENT,
        )
        return ADAS_COMPASS_TEXT_SCALE_MIN_PERCENT +
            ((clamped - ADAS_COMPASS_TEXT_SCALE_MIN_PERCENT + ADAS_COMPASS_TEXT_SCALE_STEP_PERCENT / 2) /
                ADAS_COMPASS_TEXT_SCALE_STEP_PERCENT) * ADAS_COMPASS_TEXT_SCALE_STEP_PERCENT
    }

    fun adasCompassTextScalePercent(context: Context): Int =
        snapAdasCompassTextScalePercent(
            prefs(context).getInt(
                KEY_ADAS_COMPASS_TEXT_SCALE_PERCENT,
                ADAS_COMPASS_TEXT_SCALE_DEFAULT_PERCENT,
            ),
        )

    fun adasCompassTextScale(context: Context): Float =
        1f + adasCompassTextScalePercent(context) / 100f

    fun setAdasCompassTextScalePercent(context: Context, percent: Int) {
        val snapped = snapAdasCompassTextScalePercent(percent)
        prefs(context).edit().putInt(KEY_ADAS_COMPASS_TEXT_SCALE_PERCENT, snapped).apply()
        adasCompassTextScaleRevision.value++
    }

    fun seatMemoryAdasPanelEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_SEAT_MEMORY_ADAS_PANEL_ENABLED, true)

    fun setSeatMemoryAdasPanelEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_SEAT_MEMORY_ADAS_PANEL_ENABLED, enabled).apply()
        seatMemoryAdasPanelRevision.value++
    }

    fun seatMemoryPresetName(context: Context, slot: Int): String {
        val key = when (slot) {
            1 -> KEY_SEAT_MEMORY_PRESET_1_NAME
            2 -> KEY_SEAT_MEMORY_PRESET_2_NAME
            3 -> KEY_SEAT_MEMORY_PRESET_3_NAME
            else -> return "M$slot"
        }
        val defaultName = "M$slot"
        return prefs(context).getString(key, defaultName) ?: defaultName
    }

    fun setSeatMemoryPresetName(context: Context, slot: Int, name: String) {
        val key = when (slot) {
            1 -> KEY_SEAT_MEMORY_PRESET_1_NAME
            2 -> KEY_SEAT_MEMORY_PRESET_2_NAME
            3 -> KEY_SEAT_MEMORY_PRESET_3_NAME
            else -> return
        }
        val cleanName = name.trim().ifBlank { "M$slot" }
        prefs(context).edit().putString(key, cleanName).apply()
        seatMemoryAdasPanelRevision.value++
    }

    fun seatMemoryButtonOffsetX(context: Context): Float =
        prefs(context).getFloat(KEY_SEAT_MEMORY_BUTTON_OFFSET_X, 0f)

    fun seatMemoryButtonOffsetY(context: Context): Float =
        prefs(context).getFloat(KEY_SEAT_MEMORY_BUTTON_OFFSET_Y, 0f)

    fun setSeatMemoryButtonOffset(context: Context, xDp: Float, yDp: Float) {
        prefs(context).edit()
            .putFloat(KEY_SEAT_MEMORY_BUTTON_OFFSET_X, xDp)
            .putFloat(KEY_SEAT_MEMORY_BUTTON_OFFSET_Y, yDp)
            .apply()
        seatMemoryButtonOffsetRevision.value++
    }

    fun passengerSeatButtonEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_PASSENGER_SEAT_BUTTON_ENABLED, true)

    fun setPassengerSeatButtonEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_PASSENGER_SEAT_BUTTON_ENABLED, enabled).apply()
        passengerSeatButtonOffsetRevision.value++
    }

    fun passengerSeatButtonOffsetX(context: Context): Float =
        prefs(context).getFloat(KEY_PASSENGER_SEAT_BUTTON_OFFSET_X, 0f)

    fun passengerSeatButtonOffsetY(context: Context): Float =
        prefs(context).getFloat(KEY_PASSENGER_SEAT_BUTTON_OFFSET_Y, 0f)

    fun setPassengerSeatButtonOffset(context: Context, xDp: Float, yDp: Float) {
        prefs(context).edit()
            .putFloat(KEY_PASSENGER_SEAT_BUTTON_OFFSET_X, xDp)
            .putFloat(KEY_PASSENGER_SEAT_BUTTON_OFFSET_Y, yDp)
            .apply()
        passengerSeatButtonOffsetRevision.value++
    }

    fun tirePressureOnCarEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_TIRE_PRESSURE_ON_CAR_ENABLED, true)

    fun setTirePressureOnCarEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_TIRE_PRESSURE_ON_CAR_ENABLED, enabled).apply()
        tirePressureConfigRevision.value++
    }

    fun tirePressureOnlyLow(context: Context): Boolean =
        prefs(context).getBoolean(KEY_TIRE_PRESSURE_ONLY_LOW, false)

    fun setTirePressureOnlyLow(context: Context, onlyLow: Boolean) {
        prefs(context).edit().putBoolean(KEY_TIRE_PRESSURE_ONLY_LOW, onlyLow).apply()
        tirePressureConfigRevision.value++
    }

    fun tirePressureOnlyTopView(context: Context): Boolean =
        prefs(context).getBoolean(KEY_TIRE_PRESSURE_ONLY_TOP_VIEW, false)

    fun setTirePressureOnlyTopView(context: Context, onlyTopView: Boolean) {
        prefs(context).edit().putBoolean(KEY_TIRE_PRESSURE_ONLY_TOP_VIEW, onlyTopView).apply()
        tirePressureConfigRevision.value++
    }

    fun tirePressureLowThreshold(context: Context): Float =
        prefs(context).getFloat(KEY_TIRE_PRESSURE_LOW_THRESHOLD, TIRE_PRESSURE_LOW_THRESHOLD_DEFAULT)
            .coerceIn(TIRE_PRESSURE_LOW_THRESHOLD_MIN, TIRE_PRESSURE_LOW_THRESHOLD_MAX)

    fun setTirePressureLowThreshold(context: Context, threshold: Float) {
        val next = threshold.coerceIn(TIRE_PRESSURE_LOW_THRESHOLD_MIN, TIRE_PRESSURE_LOW_THRESHOLD_MAX)
        prefs(context).edit().putFloat(KEY_TIRE_PRESSURE_LOW_THRESHOLD, next).apply()
        tirePressureConfigRevision.value++
        LauncherVehicleAlertsRepository.refresh()
    }

    fun tirePressureAlwaysInSettings(context: Context): Boolean =
        prefs(context).getBoolean(KEY_TIRE_PRESSURE_ALWAYS_IN_SETTINGS, true)

    fun setTirePressureAlwaysInSettings(context: Context, always: Boolean) {
        prefs(context).edit().putBoolean(KEY_TIRE_PRESSURE_ALWAYS_IN_SETTINGS, always).apply()
        tirePressureConfigRevision.value++
    }

    fun tirePressureInertiaAnimationEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_TIRE_PRESSURE_INERTIA_ANIMATION_ENABLED, true)

    fun setTirePressureInertiaAnimationEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_TIRE_PRESSURE_INERTIA_ANIMATION_ENABLED, enabled).apply()
        tirePressureConfigRevision.value++
    }

    fun tirePressureBadgeShape(context: Context): LauncherTireBadgeShape =
        LauncherTireBadgeShape.fromCode(prefs(context).getString(KEY_TIRE_PRESSURE_BADGE_SHAPE, null))

    fun setTirePressureBadgeShape(context: Context, shape: LauncherTireBadgeShape) {
        prefs(context).edit().putString(KEY_TIRE_PRESSURE_BADGE_SHAPE, shape.code).apply()
        tirePressureConfigRevision.value++
    }

    fun tirePressurePersistEnabled(context: Context): Boolean = false

    fun tirePressureShowHundredths(context: Context): Boolean =
        prefs(context).getBoolean(KEY_TIRE_PRESSURE_SHOW_HUNDREDTHS, false)

    fun setTirePressureShowHundredths(context: Context, show: Boolean) {
        prefs(context).edit().putBoolean(KEY_TIRE_PRESSURE_SHOW_HUNDREDTHS, show).apply()
        tirePressureConfigRevision.value++
    }

    fun tirePressureShowTemperature(context: Context): Boolean =
        prefs(context).getBoolean(KEY_TIRE_PRESSURE_SHOW_TEMPERATURE, false)

    fun setTirePressureShowTemperature(context: Context, show: Boolean) {
        prefs(context).edit().putBoolean(KEY_TIRE_PRESSURE_SHOW_TEMPERATURE, show).apply()
        tirePressureConfigRevision.value++
    }

    fun tireLowTempAlertEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_TIRE_LOW_TEMP_ALERT_ENABLED, DEFAULT_TIRE_LOW_TEMP_ALERT_ENABLED)

    fun setTireLowTempAlertEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_TIRE_LOW_TEMP_ALERT_ENABLED, enabled).apply()
        tirePressureConfigRevision.value++
        LauncherVehicleAlertsRepository.refresh()
    }

    fun saveTirePressures(context: Context, state: LauncherTireState) {
        if (!tirePressurePersistEnabled(context)) return
        val edit = prefs(context).edit()
        state.fl.pressureBar?.let { edit.putFloat(KEY_SAVED_TIRE_PRESSURE_FL, it) }
        state.fr.pressureBar?.let { edit.putFloat(KEY_SAVED_TIRE_PRESSURE_FR, it) }
        state.rl.pressureBar?.let { edit.putFloat(KEY_SAVED_TIRE_PRESSURE_RL, it) }
        state.rr.pressureBar?.let { edit.putFloat(KEY_SAVED_TIRE_PRESSURE_RR, it) }
        state.fl.temperatureC?.let { edit.putInt(KEY_SAVED_TIRE_TEMP_FL, it) }
        state.fr.temperatureC?.let { edit.putInt(KEY_SAVED_TIRE_TEMP_FR, it) }
        state.rl.temperatureC?.let { edit.putInt(KEY_SAVED_TIRE_TEMP_RL, it) }
        state.rr.temperatureC?.let { edit.putInt(KEY_SAVED_TIRE_TEMP_RR, it) }
        edit.apply()
    }

    fun loadSavedTirePressures(context: Context): LauncherTireState? {
        if (!tirePressurePersistEnabled(context)) return null
        val p = prefs(context)
        fun sanitizeBar(bar: Float?): Float? {
            if (bar == null || !bar.isFinite() || bar <= 0f) return null
            return if (bar > 10f) bar / 36f else bar
        }
        val flP = sanitizeBar(if (p.contains(KEY_SAVED_TIRE_PRESSURE_FL)) p.getFloat(KEY_SAVED_TIRE_PRESSURE_FL, -1f) else null)
        val frP = sanitizeBar(if (p.contains(KEY_SAVED_TIRE_PRESSURE_FR)) p.getFloat(KEY_SAVED_TIRE_PRESSURE_FR, -1f) else null)
        val rlP = sanitizeBar(if (p.contains(KEY_SAVED_TIRE_PRESSURE_RL)) p.getFloat(KEY_SAVED_TIRE_PRESSURE_RL, -1f) else null)
        val rrP = sanitizeBar(if (p.contains(KEY_SAVED_TIRE_PRESSURE_RR)) p.getFloat(KEY_SAVED_TIRE_PRESSURE_RR, -1f) else null)

        val flT = if (p.contains(KEY_SAVED_TIRE_TEMP_FL)) p.getInt(KEY_SAVED_TIRE_TEMP_FL, -100).takeIf { it != -100 } else null
        val frT = if (p.contains(KEY_SAVED_TIRE_TEMP_FR)) p.getInt(KEY_SAVED_TIRE_TEMP_FR, -100).takeIf { it != -100 } else null
        val rlT = if (p.contains(KEY_SAVED_TIRE_TEMP_RL)) p.getInt(KEY_SAVED_TIRE_TEMP_RL, -100).takeIf { it != -100 } else null
        val rrT = if (p.contains(KEY_SAVED_TIRE_TEMP_RR)) p.getInt(KEY_SAVED_TIRE_TEMP_RR, -100).takeIf { it != -100 } else null

        if (flP == null && frP == null && rlP == null && rrP == null) return null

        return LauncherTireState(
            fl = LauncherTireWheelState(pressureBar = flP, temperatureC = flT, available = true),
            fr = LauncherTireWheelState(pressureBar = frP, temperatureC = frT, available = true),
            rl = LauncherTireWheelState(pressureBar = rlP, temperatureC = rlT, available = true),
            rr = LauncherTireWheelState(pressureBar = rrP, temperatureC = rrT, available = true),
        )
    }

    fun speedLimitXRatio(context: Context): Float =
        prefs(context).getFloat(KEY_SPEED_LIMIT_X_RATIO, 0.4962414f).coerceIn(0f, 1f)

    fun speedLimitYRatio(context: Context): Float =
        prefs(context).getFloat(KEY_SPEED_LIMIT_Y_RATIO, 0.2085478f).coerceIn(0f, 1f)

    fun setSpeedLimitPosition(context: Context, xRatio: Float, yRatio: Float) {
        prefs(context).edit()
            .putFloat(KEY_SPEED_LIMIT_X_RATIO, xRatio.coerceIn(0f, 1f))
            .putFloat(KEY_SPEED_LIMIT_Y_RATIO, yRatio.coerceIn(0f, 1f))
            .apply()
        speedLimitPositionRevision.value++
    }

    fun navManeuverXRatio(context: Context): Float =
        prefs(context).getFloat(KEY_NAV_MANEUVER_X_RATIO, 0.15f).coerceIn(0f, 1f)

    fun navManeuverYRatio(context: Context): Float =
        prefs(context).getFloat(KEY_NAV_MANEUVER_Y_RATIO, 0.20f).coerceIn(0f, 1f)

    fun setNavManeuverPosition(context: Context, xRatio: Float, yRatio: Float) {
        prefs(context).edit()
            .putFloat(KEY_NAV_MANEUVER_X_RATIO, xRatio.coerceIn(0f, 1f))
            .putFloat(KEY_NAV_MANEUVER_Y_RATIO, yRatio.coerceIn(0f, 1f))
            .apply()
        navManeuverPositionRevision.value++
    }

    fun navStreetXRatio(context: Context): Float =
        prefs(context).getFloat(KEY_NAV_STREET_X_RATIO, 0.50f).coerceIn(0f, 1f)

    fun navStreetYRatio(context: Context): Float =
        prefs(context).getFloat(KEY_NAV_STREET_Y_RATIO, 0.12f).coerceIn(0f, 1f)

    fun setNavStreetPosition(context: Context, xRatio: Float, yRatio: Float) {
        prefs(context).edit()
            .putFloat(KEY_NAV_STREET_X_RATIO, xRatio.coerceIn(0f, 1f))
            .putFloat(KEY_NAV_STREET_Y_RATIO, yRatio.coerceIn(0f, 1f))
            .apply()
        navStreetPositionRevision.value++
    }

    fun navSpeedXRatio(context: Context): Float =
        prefs(context).getFloat(KEY_NAV_SPEED_X_RATIO, 0.48231482f).coerceIn(0f, 1f)

    fun navSpeedYRatio(context: Context): Float =
        prefs(context).getFloat(KEY_NAV_SPEED_Y_RATIO, 0.21664971f).coerceIn(0f, 1f)

    fun setNavSpeedPosition(context: Context, xRatio: Float, yRatio: Float) {
        prefs(context).edit()
            .putFloat(KEY_NAV_SPEED_X_RATIO, xRatio.coerceIn(0f, 1f))
            .putFloat(KEY_NAV_SPEED_Y_RATIO, yRatio.coerceIn(0f, 1f))
            .apply()
        navSpeedPositionRevision.value++
    }

    fun navTrafficLightXRatio(context: Context): Float =
        prefs(context).getFloat(KEY_NAV_TRAFFIC_LIGHT_X_RATIO, 0.85f).coerceIn(0f, 1f)

    fun navTrafficLightYRatio(context: Context): Float =
        prefs(context).getFloat(KEY_NAV_TRAFFIC_LIGHT_Y_RATIO, 0.20f).coerceIn(0f, 1f)

    fun setNavTrafficLightPosition(context: Context, xRatio: Float, yRatio: Float) {
        prefs(context).edit()
            .putFloat(KEY_NAV_TRAFFIC_LIGHT_X_RATIO, xRatio.coerceIn(0f, 1f))
            .putFloat(KEY_NAV_TRAFFIC_LIGHT_Y_RATIO, yRatio.coerceIn(0f, 1f))
            .apply()
        navTrafficLightPositionRevision.value++
    }

    fun navTrafficLightScale(context: Context): Float =
        prefs(context).getFloat(KEY_NAV_TRAFFIC_LIGHT_SCALE, 1.5f).coerceIn(0.5f, 1.5f)

    fun setNavTrafficLightScale(context: Context, scale: Float) {
        prefs(context).edit().putFloat(KEY_NAV_TRAFFIC_LIGHT_SCALE, scale.coerceIn(0.5f, 1.5f)).apply()
        navTrafficLightScaleRevision.value++
    }

    fun navTextXRatio(context: Context): Float =
        prefs(context).getFloat(KEY_NAV_TEXT_X_RATIO, 0.50f).coerceIn(0f, 1f)

    fun navTextYRatio(context: Context): Float =
        prefs(context).getFloat(KEY_NAV_TEXT_Y_RATIO, 0.16f).coerceIn(0f, 1f)

    fun setNavTextPosition(context: Context, xRatio: Float, yRatio: Float) {
        prefs(context).edit()
            .putFloat(KEY_NAV_TEXT_X_RATIO, xRatio.coerceIn(0f, 1f))
            .putFloat(KEY_NAV_TEXT_Y_RATIO, yRatio.coerceIn(0f, 1f))
            .apply()
        navTextPositionRevision.value++
    }

    fun navBgManeuverXRatio(context: Context): Float =
        prefs(context).getFloat(KEY_NAV_BG_MANEUVER_X_RATIO, 0.22f).coerceIn(0f, 1f)

    fun navBgManeuverYRatio(context: Context): Float =
        prefs(context).getFloat(KEY_NAV_BG_MANEUVER_Y_RATIO, 0.16f).coerceIn(0f, 1f)

    fun setNavBgManeuverPosition(context: Context, xRatio: Float, yRatio: Float) {
        prefs(context).edit()
            .putFloat(KEY_NAV_BG_MANEUVER_X_RATIO, xRatio.coerceIn(0f, 1f))
            .putFloat(KEY_NAV_BG_MANEUVER_Y_RATIO, yRatio.coerceIn(0f, 1f))
            .apply()
        navBgManeuverPositionRevision.value++
    }

    fun navBgEtaXRatio(context: Context): Float =
        prefs(context).getFloat(KEY_NAV_BG_ETA_X_RATIO, 0.22f).coerceIn(0f, 1f)

    fun navBgEtaYRatio(context: Context): Float =
        prefs(context).getFloat(KEY_NAV_BG_ETA_Y_RATIO, 0.82f).coerceIn(0f, 1f)

    fun setNavBgEtaPosition(context: Context, xRatio: Float, yRatio: Float) {
        prefs(context).edit()
            .putFloat(KEY_NAV_BG_ETA_X_RATIO, xRatio.coerceIn(0f, 1f))
            .putFloat(KEY_NAV_BG_ETA_Y_RATIO, yRatio.coerceIn(0f, 1f))
            .apply()
        navBgEtaPositionRevision.value++
    }

    fun navBgLanesXRatio(context: Context): Float =
        prefs(context).getFloat(KEY_NAV_BG_LANES_X_RATIO, 0.50f).coerceIn(0f, 1f)

    fun navBgLanesYRatio(context: Context): Float =
        prefs(context).getFloat(KEY_NAV_BG_LANES_Y_RATIO, 0.28f).coerceIn(0f, 1f)

    fun setNavBgLanesPosition(context: Context, xRatio: Float, yRatio: Float) {
        prefs(context).edit()
            .putFloat(KEY_NAV_BG_LANES_X_RATIO, xRatio.coerceIn(0f, 1f))
            .putFloat(KEY_NAV_BG_LANES_Y_RATIO, yRatio.coerceIn(0f, 1f))
            .apply()
        navBgLanesPositionRevision.value++
    }

    fun navBgTrafficLightXRatio(context: Context): Float =
        prefs(context).getFloat(KEY_NAV_BG_TRAFFIC_LIGHT_X_RATIO, 0.85f).coerceIn(0f, 1f)

    fun navBgTrafficLightYRatio(context: Context): Float =
        prefs(context).getFloat(KEY_NAV_BG_TRAFFIC_LIGHT_Y_RATIO, 0.35f).coerceIn(0f, 1f)

    fun setNavBgTrafficLightPosition(context: Context, xRatio: Float, yRatio: Float) {
        prefs(context).edit()
            .putFloat(KEY_NAV_BG_TRAFFIC_LIGHT_X_RATIO, xRatio.coerceIn(0f, 1f))
            .putFloat(KEY_NAV_BG_TRAFFIC_LIGHT_Y_RATIO, yRatio.coerceIn(0f, 1f))
            .apply()
        navBgTrafficLightPositionRevision.value++
    }

    fun navBgMinimapXRatio(context: Context): Float =
        prefs(context).getFloat(KEY_NAV_BG_MINIMAP_X_RATIO, 0.50f).coerceIn(0f, 1f)

    fun navBgMinimapYRatio(context: Context): Float =
        prefs(context).getFloat(KEY_NAV_BG_MINIMAP_Y_RATIO, 0.65f).coerceIn(0f, 1f)

    fun setNavBgMinimapPosition(context: Context, xRatio: Float, yRatio: Float) {
        prefs(context).edit()
            .putFloat(KEY_NAV_BG_MINIMAP_X_RATIO, xRatio.coerceIn(0f, 1f))
            .putFloat(KEY_NAV_BG_MINIMAP_Y_RATIO, yRatio.coerceIn(0f, 1f))
            .apply()
        navBgMinimapPositionRevision.value++
    }

    fun navBgMinimapTransparency(context: Context): Int =
        prefs(context).getInt(KEY_NAV_BG_MINIMAP_TRANSPARENCY, NAV_BG_MINIMAP_TRANSPARENCY_DEFAULT)
            .coerceIn(NAV_BG_MINIMAP_TRANSPARENCY_MIN, NAV_BG_MINIMAP_TRANSPARENCY_MAX)

    fun setNavBgMinimapTransparency(context: Context, transparencyPercent: Int) {
        val next = transparencyPercent.coerceIn(
            NAV_BG_MINIMAP_TRANSPARENCY_MIN,
            NAV_BG_MINIMAP_TRANSPARENCY_MAX,
        )
        prefs(context).edit().putInt(KEY_NAV_BG_MINIMAP_TRANSPARENCY, next).apply()
        navBgMinimapRevision.value++
    }

    fun navBgMinimapHeightDp(context: Context): Int {
        val heightDp = prefs(context)
            .getInt(KEY_NAV_BG_MINIMAP_HEIGHT_DP, NAV_BG_MINIMAP_HEIGHT_DEFAULT_DP)
            .coerceIn(NAV_BG_MINIMAP_HEIGHT_MIN_DP, NAV_BG_MINIMAP_HEIGHT_MAX_DP)
        return NAV_BG_MINIMAP_HEIGHT_MIN_DP +
            ((heightDp - NAV_BG_MINIMAP_HEIGHT_MIN_DP + NAV_BG_MINIMAP_HEIGHT_STEP_DP / 2) /
                NAV_BG_MINIMAP_HEIGHT_STEP_DP) * NAV_BG_MINIMAP_HEIGHT_STEP_DP
    }

    fun setNavBgMinimapHeightDp(context: Context, heightDp: Int) {
        val clamped = heightDp.coerceIn(NAV_BG_MINIMAP_HEIGHT_MIN_DP, NAV_BG_MINIMAP_HEIGHT_MAX_DP)
        val next = NAV_BG_MINIMAP_HEIGHT_MIN_DP +
            ((clamped - NAV_BG_MINIMAP_HEIGHT_MIN_DP + NAV_BG_MINIMAP_HEIGHT_STEP_DP / 2) /
                NAV_BG_MINIMAP_HEIGHT_STEP_DP) * NAV_BG_MINIMAP_HEIGHT_STEP_DP
        prefs(context).edit().putInt(KEY_NAV_BG_MINIMAP_HEIGHT_DP, next).apply()
        navBgMinimapRevision.value++
    }

    fun navBgMinimap3dEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_NAV_BG_MINIMAP_3D_ENABLED, false)

    fun setNavBgMinimap3dEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_NAV_BG_MINIMAP_3D_ENABLED, enabled).apply()
        navBgMinimapRevision.value++
    }

    fun navBgMinimapAutoZoomEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_NAV_BG_MINIMAP_AUTO_ZOOM_ENABLED, false)

    fun setNavBgMinimapAutoZoomEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_NAV_BG_MINIMAP_AUTO_ZOOM_ENABLED, enabled).apply()
        navBgMinimapRevision.value++
    }

    fun navBgMinimapHideOnAccEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_NAV_BG_MINIMAP_HIDE_ON_ACC, false)

    fun setNavBgMinimapHideOnAccEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_NAV_BG_MINIMAP_HIDE_ON_ACC, enabled).apply()
        navBgMinimapRevision.value++
    }

    fun navBgMinimapResolutionPercent(context: Context): Int {
        val raw = prefs(context)
            .getInt(KEY_NAV_BG_MINIMAP_RESOLUTION_PERCENT, NAV_BG_MINIMAP_RESOLUTION_DEFAULT_PERCENT)
            .coerceIn(NAV_BG_MINIMAP_RESOLUTION_MIN_PERCENT, NAV_BG_MINIMAP_RESOLUTION_MAX_PERCENT)
        return NAV_BG_MINIMAP_RESOLUTION_MIN_PERCENT +
            ((raw - NAV_BG_MINIMAP_RESOLUTION_MIN_PERCENT + NAV_BG_MINIMAP_RESOLUTION_STEP_PERCENT / 2) /
                NAV_BG_MINIMAP_RESOLUTION_STEP_PERCENT) * NAV_BG_MINIMAP_RESOLUTION_STEP_PERCENT
    }

    fun setNavBgMinimapResolutionPercent(context: Context, percent: Int) {
        val clamped = percent.coerceIn(
            NAV_BG_MINIMAP_RESOLUTION_MIN_PERCENT,
            NAV_BG_MINIMAP_RESOLUTION_MAX_PERCENT,
        )
        val snapped = NAV_BG_MINIMAP_RESOLUTION_MIN_PERCENT +
            ((clamped - NAV_BG_MINIMAP_RESOLUTION_MIN_PERCENT + NAV_BG_MINIMAP_RESOLUTION_STEP_PERCENT / 2) /
                NAV_BG_MINIMAP_RESOLUTION_STEP_PERCENT) * NAV_BG_MINIMAP_RESOLUTION_STEP_PERCENT
        prefs(context).edit().putInt(KEY_NAV_BG_MINIMAP_RESOLUTION_PERCENT, snapped).apply()
        navBgMinimapRevision.value++
    }

    fun navBgMinimapFilterQuality(context: Context): Int {
        val raw = prefs(context).getInt(
            KEY_NAV_BG_MINIMAP_FILTER_QUALITY,
            NAV_BG_MINIMAP_FILTER_QUALITY_DEFAULT,
        )
        return if (raw == NAV_BG_MINIMAP_FILTER_QUALITY_LOW) {
            NAV_BG_MINIMAP_FILTER_QUALITY_LOW
        } else {
            NAV_BG_MINIMAP_FILTER_QUALITY_HIGH
        }
    }

    fun setNavBgMinimapFilterQuality(context: Context, quality: Int) {
        val normalized = if (quality == NAV_BG_MINIMAP_FILTER_QUALITY_LOW) {
            NAV_BG_MINIMAP_FILTER_QUALITY_LOW
        } else {
            NAV_BG_MINIMAP_FILTER_QUALITY_HIGH
        }
        prefs(context).edit().putInt(KEY_NAV_BG_MINIMAP_FILTER_QUALITY, normalized).apply()
        navBgMinimapRevision.value++
    }

    fun navBgNextTurnXRatio(context: Context): Float =
        prefs(context).getFloat(KEY_NAV_BG_NEXT_TURN_X_RATIO, 0.25f).coerceIn(0f, 1f)

    fun navBgNextTurnYRatio(context: Context): Float =
        prefs(context).getFloat(KEY_NAV_BG_NEXT_TURN_Y_RATIO, 0.28f).coerceIn(0f, 1f)

    fun setNavBgNextTurnPosition(context: Context, xRatio: Float, yRatio: Float) {
        prefs(context).edit()
            .putFloat(KEY_NAV_BG_NEXT_TURN_X_RATIO, xRatio.coerceIn(0f, 1f))
            .putFloat(KEY_NAV_BG_NEXT_TURN_Y_RATIO, yRatio.coerceIn(0f, 1f))
            .apply()
        navBgNextTurnPositionRevision.value++
    }

    fun navBgLanesOrTurnXRatio(context: Context): Float =
        prefs(context).getFloat(KEY_NAV_BG_LANES_OR_TURN_X_RATIO, 0.50f).coerceIn(0f, 1f)

    fun navBgLanesOrTurnYRatio(context: Context): Float =
        prefs(context).getFloat(KEY_NAV_BG_LANES_OR_TURN_Y_RATIO, 0.22f).coerceIn(0f, 1f)

    fun setNavBgLanesOrTurnPosition(context: Context, xRatio: Float, yRatio: Float) {
        prefs(context).edit()
            .putFloat(KEY_NAV_BG_LANES_OR_TURN_X_RATIO, xRatio.coerceIn(0f, 1f))
            .putFloat(KEY_NAV_BG_LANES_OR_TURN_Y_RATIO, yRatio.coerceIn(0f, 1f))
            .apply()
        navBgLanesOrTurnPositionRevision.value++
    }

    fun navBgLanesOrTurnScalePercent(context: Context): Int =
        prefs(context).getInt(
            KEY_NAV_BG_LANES_OR_TURN_SCALE_PERCENT,
            NAV_BG_LANES_OR_TURN_SCALE_DEFAULT_PERCENT,
        ).coerceIn(NAV_BG_LANES_OR_TURN_SCALE_MIN_PERCENT, NAV_BG_LANES_OR_TURN_SCALE_MAX_PERCENT)

    fun navBgLanesOrTurnScale(context: Context): Float =
        1f + navBgLanesOrTurnScalePercent(context) / 100f

    fun setNavBgLanesOrTurnScalePercent(context: Context, percent: Int) {
        val clamped = percent.coerceIn(
            NAV_BG_LANES_OR_TURN_SCALE_MIN_PERCENT,
            NAV_BG_LANES_OR_TURN_SCALE_MAX_PERCENT,
        )
        val snapped = NAV_BG_LANES_OR_TURN_SCALE_MIN_PERCENT +
            ((clamped - NAV_BG_LANES_OR_TURN_SCALE_MIN_PERCENT + NAV_BG_LANES_OR_TURN_SCALE_STEP_PERCENT / 2) /
                NAV_BG_LANES_OR_TURN_SCALE_STEP_PERCENT) * NAV_BG_LANES_OR_TURN_SCALE_STEP_PERCENT
        prefs(context).edit().putInt(KEY_NAV_BG_LANES_OR_TURN_SCALE_PERCENT, snapped).apply()
        navBgLanesOrTurnRevision.value++
    }

    fun climateControlsVisible(context: Context): Boolean =
        prefs(context).getBoolean(KEY_CLIMATE_VISIBLE, true)

    fun setClimateControlsVisible(context: Context, visible: Boolean) {
        prefs(context).edit().putBoolean(KEY_CLIMATE_VISIBLE, visible).apply()
        climateControlsRevision.value++
    }

    fun climateControlsScale(context: Context): Float =
        prefs(context).getFloat(KEY_CLIMATE_SCALE, CLIMATE_SCALE_DEFAULT)
            .coerceIn(CLIMATE_SCALE_MIN, CLIMATE_SCALE_MAX)

    fun setClimateControlsScale(context: Context, scale: Float) {
        val next = scale.coerceIn(CLIMATE_SCALE_MIN, CLIMATE_SCALE_MAX)
        prefs(context).edit().putFloat(KEY_CLIMATE_SCALE, next).apply()
        climateControlsRevision.value++
    }

    fun climateCardBgVisible(context: Context): Boolean =
        prefs(context).getBoolean(KEY_CLIMATE_CARD_BG_VISIBLE, false)

    fun setClimateCardBgVisible(context: Context, visible: Boolean) {
        prefs(context).edit().putBoolean(KEY_CLIMATE_CARD_BG_VISIBLE, visible).apply()
        climateCardBgRevision.value++
    }

    fun climateTempColorIndication(context: Context): Boolean =
        prefs(context).getBoolean(KEY_CLIMATE_TEMP_COLOR_INDICATION, true)

    fun setClimateTempColorIndication(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_CLIMATE_TEMP_COLOR_INDICATION, enabled).apply()
        climateTempColorIndicationRevision.value++
    }

    fun dockSecondRowEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_DOCK_SECOND_ROW_ENABLED, false)

    fun setDockSecondRowEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_DOCK_SECOND_ROW_ENABLED, enabled).apply()
        dockSecondRowRevision.value++
        bottomSlotsRevision.value++
    }

    fun dockColumns(context: Context): Int =
        prefs(context).getInt(KEY_DOCK_COLUMNS, DOCK_COLUMNS_DEFAULT)
            .coerceIn(DOCK_COLUMNS_MIN, DOCK_COLUMNS_MAX)

    fun setDockColumns(context: Context, columns: Int) {
        val next = columns.coerceIn(DOCK_COLUMNS_MIN, DOCK_COLUMNS_MAX)
        prefs(context).edit().putInt(KEY_DOCK_COLUMNS, next).apply()
        dockColumnsRevision.value++
        bottomSlotsRevision.value++
    }

    fun floatingHomeSlotIndex(context: Context): Int {
        val cols = dockColumns(context)
        return if (dockSecondRowEnabled(context)) cols else 0
    }

    fun bottomSlotsUnified(context: Context): List<String?> {
        val raw = prefs(context).getString(KEY_BOTTOM_SLOTS_UNIFIED, null)
        val secondRow = dockSecondRowEnabled(context)
        val cols = dockColumns(context)
        val totalCount = if (secondRow) cols * 2 else cols
        if (raw.isNullOrBlank()) {
            val list = DEFAULT_BOTTOM_SLOTS_UNIFIED.toMutableList()
            while (list.size < totalCount) list.add(null)
            if (floatingHomeVisible(context)) {
                val homeSlot = floatingHomeSlotIndex(context)
                if (homeSlot < list.size) list[homeSlot] = null
            }
            return list.take(totalCount)
        }
        var list = raw.split(',').map { if (it.trim() == "null" || it.isBlank()) null else it.trim() }.toMutableList()
        if (list.size < totalCount) {
            while (list.size < totalCount) list.add(null)
        } else if (list.size > totalCount && !secondRow) {
            list = list.take(totalCount).toMutableList()
        }
        if (floatingHomeVisible(context)) {
            val homeSlot = floatingHomeSlotIndex(context)
            if (homeSlot < list.size) list[homeSlot] = null
        }
        return list
    }

    fun setBottomSlotsUnified(context: Context, slots: List<String?>) {
        val raw = slots.joinToString(",") { it ?: "null" }
        prefs(context).edit().putString(KEY_BOTTOM_SLOTS_UNIFIED, raw).apply()
        bottomSlotsRevision.value++
    }

    fun saveBottomSlotsPreset(context: Context, presetKey: String) {
        val currentSlots = bottomSlotsUnified(context)
        val raw = currentSlots.joinToString(",") { it ?: "null" }
        prefs(context).edit().putString("bottom_slots_preset_$presetKey", raw).apply()
        bottomSlotsRevision.value++
    }

    fun hasBottomSlotsPreset(context: Context, presetKey: String): Boolean {
        val raw = prefs(context).getString("bottom_slots_preset_$presetKey", null)
        if (!raw.isNullOrBlank()) return true
        return defaultBottomSlotsPreset(presetKey) != null
    }

    fun applyBottomSlotsPreset(context: Context, presetKey: String): Boolean {
        val raw = prefs(context).getString("bottom_slots_preset_$presetKey", null)
            ?: defaultBottomSlotsPreset(presetKey)
        if (raw.isNullOrBlank()) return false
        val secondRow = dockSecondRowEnabled(context)
        val cols = dockColumns(context)
        val totalCount = if (secondRow) cols * 2 else cols
        var list = raw.split(',').map { if (it.trim() == "null" || it.isBlank()) null else it.trim() }.toMutableList()
        if (list.size < totalCount) {
            while (list.size < totalCount) list.add(null)
        } else if (list.size > totalCount && !secondRow) {
            list = list.take(totalCount).toMutableList()
        }
        setBottomSlotsUnified(context, list)
        return true
    }

    fun setButtonInUnifiedSlot(context: Context, slotIndex: Int, buttonId: String?) {
        val slots = bottomSlotsUnified(context).toMutableList()
        val secondRow = dockSecondRowEnabled(context)
        val cols = dockColumns(context)
        val totalCount = if (secondRow) cols * 2 else cols
        val homeSlotBlocked = floatingHomeVisible(context)
        val reservedSlot = floatingHomeSlotIndex(context)
        if (slotIndex in 0 until totalCount && (!homeSlotBlocked || slotIndex != reservedSlot)) {
            while (slots.size <= slotIndex) slots.add(null)
            slots[slotIndex] = buttonId
            val span = if (buttonId == "temp_driver" || buttonId == "temp_pass" || buttonId == "hvac_heater_level" || buttonId == "audio_volume" || buttonId == "screen_brightness") 2 else 1
            if (span > 1 && slotIndex + 1 < totalCount) {
                while (slots.size <= slotIndex + 1) slots.add(null)
                slots[slotIndex + 1] = null
            }
            setBottomSlotsUnified(context, slots)
        }
    }

    fun reorderUnifiedSlot(
        context: Context,
        itemId: String,
        currentIndex: Int,
        targetIndex: Int,
    ) {
        val slots = bottomSlotsUnified(context).toMutableList()
        val floatingHomeOn = floatingHomeVisible(context)
        val reservedSlot = floatingHomeSlotIndex(context)
        val secondRow = dockSecondRowEnabled(context)
        val cols = dockColumns(context)
        val totalCount = if (secondRow) cols * 2 else cols
        val itemSpan = if (itemId == "temp_driver" || itemId == "temp_pass" || itemId == "hvac_heater_level" || itemId == "audio_volume" || itemId == "screen_brightness") 2 else 1
        val maxTarget = if (itemSpan > 1) totalCount - 2 else totalCount - 1
        var validTarget = targetIndex.coerceIn(0, maxTarget)
        if (floatingHomeOn && validTarget == reservedSlot) {
            validTarget = if (reservedSlot == 0) 1 else if (reservedSlot == cols) cols + 1 else validTarget
        }
        if (validTarget == currentIndex) return

        while (slots.size <= maxOf(currentIndex, validTarget)) slots.add(null)

        val targetOld = slots[validTarget]
        slots[currentIndex] = targetOld
        slots[validTarget] = itemId

        if (itemSpan > 1 && validTarget + 1 < totalCount) {
            val absorbedOld = slots.getOrNull(validTarget + 1)
            while (slots.size <= validTarget + 1) slots.add(null)
            slots[validTarget + 1] = null
            if (absorbedOld != null && slots[currentIndex] == null) {
                slots[currentIndex] = absorbedOld
            }
        }

        if (floatingHomeOn) {
            if (reservedSlot < slots.size) {
                slots[reservedSlot] = null
            }
        }

        setBottomSlotsUnified(context, slots)
    }

    fun resetBottomSlotsToDefault(context: Context) {
        prefs(context).edit()
            .remove(KEY_BOTTOM_SLOTS_UNIFIED)
            .remove("bottom_slots_left")
            .remove("bottom_slots_right")
            .apply()
        bottomSlotsRevision.value++
    }

    fun sidebarWidthDp(context: Context): Int =
        prefs(context).getInt(KEY_SIDEBAR_WIDTH, SIDEBAR_WIDTH_DEFAULT)
            .coerceIn(SIDEBAR_WIDTH_MIN, SIDEBAR_WIDTH_MAX)

    fun setSidebarWidthDp(context: Context, widthDp: Int) {
        val next = widthDp.coerceIn(SIDEBAR_WIDTH_MIN, SIDEBAR_WIDTH_MAX)
        prefs(context).edit().putInt(KEY_SIDEBAR_WIDTH, next).apply()
        sidebarWidthRevision.value++
    }

    fun cameraSwitchMode(context: Context): Int =
        prefs(context).getInt(KEY_CAMERA_SWITCH_MODE, CAMERA_SWITCH_MODE_DEFAULT)
            .coerceIn(0, 1)

    fun setCameraSwitchMode(context: Context, mode: Int) {
        val next = mode.coerceIn(0, 1)
        prefs(context).edit().putInt(KEY_CAMERA_SWITCH_MODE, next).apply()
        cameraSwitchModeRevision.value++
    }

    @Suppress("UNUSED_PARAMETER")
    fun cameraAnimationEnabled(context: Context): Boolean = true

    fun setCameraAnimationEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_CAMERA_ANIMATION_ENABLED, enabled).apply()
        cameraAnimationRevision.value++
    }

    fun carTransitionAnimationMode(context: Context): Int {
        val prefs = prefs(context)
        if (prefs.contains(KEY_CAR_TRANSITION_ANIM_MODE)) {
            return prefs.getInt(KEY_CAR_TRANSITION_ANIM_MODE, CAR_TRANSITION_ANIM_CLASSIC)
                .coerceIn(CAR_TRANSITION_ANIM_CLASSIC, CAR_TRANSITION_ANIM_DRIVE_AWAY)
        }
        return if (prefs.getBoolean(KEY_BACKFLIP_ANIMATION_ENABLED, false)) {
            CAR_TRANSITION_ANIM_SIDE_FLIP
        } else {
            CAR_TRANSITION_ANIM_CLASSIC
        }
    }

    fun setCarTransitionAnimationMode(context: Context, mode: Int) {
        val valid = mode.coerceIn(CAR_TRANSITION_ANIM_CLASSIC, CAR_TRANSITION_ANIM_DRIVE_AWAY)
        prefs(context).edit().putInt(KEY_CAR_TRANSITION_ANIM_MODE, valid).apply()
        backflipAnimationRevision.value++
    }

    fun backflipAnimationEnabled(context: Context): Boolean =
        carTransitionAnimationMode(context) != CAR_TRANSITION_ANIM_CLASSIC

    fun setBackflipAnimationEnabled(context: Context, enabled: Boolean) {
        setCarTransitionAnimationMode(
            context,
            if (enabled) CAR_TRANSITION_ANIM_SIDE_FLIP else CAR_TRANSITION_ANIM_CLASSIC,
        )
    }

    fun trunkLongPressEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_TRUNK_LONG_PRESS_ENABLED, true)

    fun setTrunkLongPressEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_TRUNK_LONG_PRESS_ENABLED, enabled).apply()
        trunkLongPressRevision.value++
    }

    fun trunkRequirePark(context: Context): Boolean =
        prefs(context).getBoolean(KEY_TRUNK_REQUIRE_PARK, DEFAULT_TRUNK_REQUIRE_PARK)

    fun setTrunkRequirePark(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_TRUNK_REQUIRE_PARK, enabled).apply()
        trunkRequireParkRevision.value++
    }

    fun avmCameraAction(context: Context): Int =
        prefs(context).getInt(KEY_AVM_CAMERA_ACTION, AVM_CAMERA_ACTION_DEFAULT)
            .coerceIn(0, 2)

    fun setAvmCameraAction(context: Context, action: Int) {
        val next = action.coerceIn(0, 2)
        prefs(context).edit().putInt(KEY_AVM_CAMERA_ACTION, next).apply()
        avmCameraActionRevision.value++
    }

    fun camdUseStockAvm(context: Context): Boolean =
        prefs(context).getBoolean(KEY_CAMD_USE_STOCK_AVM, DEFAULT_CAMD_USE_STOCK_AVM)

    fun setCamdUseStockAvm(context: Context, useStock: Boolean) {
        if (camdUseStockAvm(context) != useStock) {
            prefs(context).edit().putBoolean(KEY_CAMD_USE_STOCK_AVM, useStock).apply()
            camdConfigRevision.value++
        }
    }

    fun camdDisableStockAvm(context: Context): Boolean =
        !camdUseStockAvm(context)

    fun setCamdDisableStockAvm(context: Context, disableStock: Boolean) {
        setCamdUseStockAvm(context, !disableStock)
    }

    fun camdStockAvmSideCamerasMinSpeed(context: Context): Int {
        val sp = prefs(context)
        val v = sp.getInt(KEY_CAMD_STOCK_AVM_SIDE_CAMERAS_MIN_SPEED, DEFAULT_CAMD_STOCK_AVM_SIDE_CAMERAS_MIN_SPEED)
        return v.coerceIn(1, 30)
    }

    fun setCamdStockAvmSideCamerasMinSpeed(context: Context, speed: Int) {
        val next = speed.coerceIn(1, 30)
        prefs(context).edit().putInt(KEY_CAMD_STOCK_AVM_SIDE_CAMERAS_MIN_SPEED, next).apply()
        camdConfigRevision.value++
    }

    fun camdAutoDisableStockAvm(context: Context): Boolean =
        prefs(context).getBoolean(KEY_CAMD_AUTO_DISABLE_STOCK_AVM, DEFAULT_CAMD_AUTO_DISABLE_STOCK_AVM)

    fun setCamdAutoDisableStockAvm(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_CAMD_AUTO_DISABLE_STOCK_AVM, enabled).apply()
        camdConfigRevision.value++
    }

    fun camdAutoAvmOnSpeed(context: Context): Int {
        val sp = prefs(context)
        val minOnSpeed = if (isManualGearbox(context)) 1 else 0
        val onSpd = sp.getInt(KEY_CAMD_AUTO_AVM_ON_SPEED, DEFAULT_CAMD_AUTO_AVM_ON_SPEED)
        return onSpd.coerceIn(minOnSpeed, 29)
    }

    fun camdAutoAvmOffSpeed(context: Context): Int {
        val sp = prefs(context)
        val offSpd = sp.getInt(KEY_CAMD_AUTO_AVM_OFF_SPEED, DEFAULT_CAMD_AUTO_AVM_OFF_SPEED)
        val onSpd = camdAutoAvmOnSpeed(context)
        return offSpd.coerceIn((onSpd + 1).coerceAtLeast(1), 30)
    }

    fun setCamdAutoAvmSpeeds(context: Context, onSpeed: Int, offSpeed: Int) {
        val minOnSpeed = if (isManualGearbox(context)) 1 else 0
        val validOn = onSpeed.coerceIn(minOnSpeed, 29)
        val validOff = offSpeed.coerceIn((validOn + 1).coerceAtLeast(minOnSpeed + 1), 30)
        prefs(context).edit()
            .putInt(KEY_CAMD_AUTO_AVM_ON_SPEED, validOn)
            .putInt(KEY_CAMD_AUTO_AVM_OFF_SPEED, validOff)
            .apply()
        camdConfigRevision.value++
    }

    fun camdReverseCameras(context: Context): Boolean =
        prefs(context).getBoolean(KEY_CAMD_REVERSE_CAMERAS, false)

    fun setCamdReverseCameras(context: Context, enabled: Boolean) {
        val editor = prefs(context).edit().putBoolean(KEY_CAMD_REVERSE_CAMERAS, enabled)
        if (enabled) {
            editor.putBoolean(KEY_CAMD_REVERSE_REAR_ONLY_CAMERA, false)
        }
        editor.apply()
        camdConfigRevision.value++
    }

    fun camdReverseRearOnlyCamera(context: Context): Boolean =
        prefs(context).getBoolean(KEY_CAMD_REVERSE_REAR_ONLY_CAMERA, false)

    fun setCamdReverseRearOnlyCamera(context: Context, enabled: Boolean) {
        val editor = prefs(context).edit().putBoolean(KEY_CAMD_REVERSE_REAR_ONLY_CAMERA, enabled)
        if (enabled) {
            editor.putBoolean(KEY_CAMD_REVERSE_CAMERAS, false)
        }
        editor.apply()
        camdConfigRevision.value++
    }

    fun camdPdcCameras(context: Context): Boolean =
        prefs(context).getBoolean(KEY_CAMD_PDC_CAMERAS, false)

    fun setCamdPdcCameras(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_CAMD_PDC_CAMERAS, enabled).apply()
        camdConfigRevision.value++
    }

    fun camdTurnSignalCameras(context: Context): Boolean =
        prefs(context).getBoolean(KEY_CAMD_TURN_SIGNAL_CAMERAS, DEFAULT_CAMD_TURN_SIGNAL_CAMERAS)

    fun setCamdTurnSignalCameras(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_CAMD_TURN_SIGNAL_CAMERAS, enabled).apply()
        camdConfigRevision.value++
    }

    fun camdSideCamerasShapeCircle(context: Context): Boolean =
        prefs(context).getBoolean(KEY_CAMD_SIDE_CAMERAS_SHAPE_CIRCLE, DEFAULT_CAMD_SIDE_CAMERAS_SHAPE_CIRCLE)

    fun setCamdSideCamerasShapeCircle(context: Context, enabled: Boolean) {
        val editor = prefs(context).edit().putBoolean(KEY_CAMD_SIDE_CAMERAS_SHAPE_CIRCLE, enabled)
        if (enabled) {
            editor.putBoolean(KEY_CAMD_SIDE_CAMERAS_RECT_CORNERS, false)
        }
        editor.apply()
        camdConfigRevision.value++
    }

    fun camdSideCamerasRectCorners(context: Context): Boolean =
        prefs(context).getBoolean(KEY_CAMD_SIDE_CAMERAS_RECT_CORNERS, DEFAULT_CAMD_SIDE_CAMERAS_RECT_CORNERS)

    fun setCamdSideCamerasRectCorners(context: Context, enabled: Boolean) {
        val editor = prefs(context).edit().putBoolean(KEY_CAMD_SIDE_CAMERAS_RECT_CORNERS, enabled)
        if (enabled) {
            editor.putBoolean(KEY_CAMD_SIDE_CAMERAS_SHAPE_CIRCLE, false)
        }
        editor.apply()
        camdConfigRevision.value++
    }

    fun camdTurnSignalLeftPreset(context: Context): String =
        prefs(context).getString(KEY_CAMD_TURN_SIGNAL_LEFT_PRESET, DEFAULT_CAMD_TURN_SIGNAL_LEFT_PRESET)
            ?: DEFAULT_CAMD_TURN_SIGNAL_LEFT_PRESET

    fun setCamdTurnSignalLeftPreset(context: Context, preset: String) {
        prefs(context).edit().putString(KEY_CAMD_TURN_SIGNAL_LEFT_PRESET, preset).apply()
        camdConfigRevision.value++
    }

    fun camdTurnSignalRightPreset(context: Context): String =
        prefs(context).getString(KEY_CAMD_TURN_SIGNAL_RIGHT_PRESET, DEFAULT_CAMD_TURN_SIGNAL_RIGHT_PRESET)
            ?: DEFAULT_CAMD_TURN_SIGNAL_RIGHT_PRESET

    fun setCamdTurnSignalRightPreset(context: Context, preset: String) {
        prefs(context).edit().putString(KEY_CAMD_TURN_SIGNAL_RIGHT_PRESET, preset).apply()
        camdConfigRevision.value++
    }

    fun camdSideCamerasSizeAdjustment(context: Context): Int =
        prefs(context).getInt(KEY_CAMD_SIDE_CAMERAS_SIZE_ADJUSTMENT, DEFAULT_CAMD_SIDE_CAMERAS_SIZE_ADJUSTMENT)

    fun setCamdSideCamerasSizeAdjustment(context: Context, percent: Int) {
        prefs(context).edit().putInt(KEY_CAMD_SIDE_CAMERAS_SIZE_ADJUSTMENT, percent.coerceIn(-50, 100)).apply()
        camdConfigRevision.value++
    }

    fun camdLowSpeedSideCameras(context: Context): Boolean =
        prefs(context).getBoolean(KEY_CAMD_LOW_SPEED_SIDE_CAMERAS, DEFAULT_CAMD_LOW_SPEED_SIDE_CAMERAS)

    fun setCamdLowSpeedSideCameras(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_CAMD_LOW_SPEED_SIDE_CAMERAS, enabled).apply()
        camdConfigRevision.value++
    }

    fun camdLowSpeedThreshold(context: Context): Int =
        prefs(context).getInt(KEY_CAMD_LOW_SPEED_THRESHOLD, DEFAULT_CAMD_LOW_SPEED_THRESHOLD).coerceIn(1, 30)

    fun setCamdLowSpeedThreshold(context: Context, speed: Int) {
        prefs(context).edit().putInt(KEY_CAMD_LOW_SPEED_THRESHOLD, speed.coerceIn(1, 30)).apply()
        camdConfigRevision.value++
    }

    fun camdLowSpeedSideTrigger(context: Context): String =
        prefs(context).getString(KEY_CAMD_LOW_SPEED_SIDE_TRIGGER, CAMD_LOW_SPEED_TRIGGER_BOTH) ?: CAMD_LOW_SPEED_TRIGGER_BOTH

    fun setCamdLowSpeedSideTrigger(context: Context, trigger: String) {
        prefs(context).edit().putString(KEY_CAMD_LOW_SPEED_SIDE_TRIGGER, trigger).apply()
        camdConfigRevision.value++
    }

    fun camdLowSpeedSideWidthPercent(context: Context): Int =
        prefs(context).getInt(KEY_CAMD_LOW_SPEED_SIDE_WIDTH_PERCENT, DEFAULT_CAMD_LOW_SPEED_SIDE_WIDTH_PERCENT).coerceIn(10, 50)

    fun setCamdLowSpeedSideWidthPercent(context: Context, percent: Int) {
        prefs(context).edit().putInt(KEY_CAMD_LOW_SPEED_SIDE_WIDTH_PERCENT, percent.coerceIn(10, 50)).apply()
        camdConfigRevision.value++
    }

    fun camdLowSpeedLeftPreset(context: Context): String =
        prefs(context).getString(KEY_CAMD_LOW_SPEED_LEFT_PRESET, DEFAULT_CAMD_LOW_SPEED_LEFT_PRESET)
            ?: DEFAULT_CAMD_LOW_SPEED_LEFT_PRESET

    fun setCamdLowSpeedLeftPreset(context: Context, preset: String) {
        prefs(context).edit().putString(KEY_CAMD_LOW_SPEED_LEFT_PRESET, preset).apply()
        camdConfigRevision.value++
    }

    fun camdLowSpeedRightPreset(context: Context): String =
        prefs(context).getString(KEY_CAMD_LOW_SPEED_RIGHT_PRESET, DEFAULT_CAMD_LOW_SPEED_RIGHT_PRESET)
            ?: DEFAULT_CAMD_LOW_SPEED_RIGHT_PRESET

    fun setCamdLowSpeedRightPreset(context: Context, preset: String) {
        prefs(context).edit().putString(KEY_CAMD_LOW_SPEED_RIGHT_PRESET, preset).apply()
        camdConfigRevision.value++
    }

    fun camdLowSpeedSteerOffAngle(context: Context): Int {
        val sp = prefs(context)
        val offAngle = sp.getInt(KEY_CAMD_LOW_SPEED_STEER_OFF_ANGLE, DEFAULT_CAMD_LOW_SPEED_STEER_OFF_ANGLE)
        return (offAngle / 5 * 5).coerceIn(5, 85)
    }

    fun camdLowSpeedSteerOnAngle(context: Context): Int {
        val sp = prefs(context)
        val onAngle = sp.getInt(KEY_CAMD_LOW_SPEED_STEER_ON_ANGLE, DEFAULT_CAMD_LOW_SPEED_STEER_ON_ANGLE)
        val offAngle = camdLowSpeedSteerOffAngle(context)
        return (onAngle / 5 * 5).coerceIn(offAngle + 5, 90)
    }

    fun setCamdLowSpeedSteerAngles(context: Context, offAngle: Int, onAngle: Int) {
        val validOff = (offAngle / 5 * 5).coerceIn(5, 85)
        val validOn = (onAngle / 5 * 5).coerceIn(validOff + 5, 90)
        prefs(context).edit()
            .putInt(KEY_CAMD_LOW_SPEED_STEER_OFF_ANGLE, validOff)
            .putInt(KEY_CAMD_LOW_SPEED_STEER_ON_ANGLE, validOn)
            .apply()
        camdConfigRevision.value++
    }

    fun camdWidgetEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_CAMD_WIDGET_ENABLED, false)

    fun setCamdWidgetEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_CAMD_WIDGET_ENABLED, enabled).apply()
        camdConfigRevision.value++
    }

    fun camdWidgetXRatio(context: Context): Float =
        prefs(context).getFloat(KEY_CAMD_WIDGET_X_RATIO, DEFAULT_CAMD_WIDGET_X_RATIO).coerceIn(0.05f, 0.95f)

    fun camdWidgetYRatio(context: Context): Float =
        prefs(context).getFloat(KEY_CAMD_WIDGET_Y_RATIO, DEFAULT_CAMD_WIDGET_Y_RATIO).coerceIn(0.05f, 0.95f)

    fun setCamdWidgetPosition(context: Context, xRatio: Float, yRatio: Float) {
        prefs(context).edit()
            .putFloat(KEY_CAMD_WIDGET_X_RATIO, xRatio.coerceIn(0.05f, 0.95f))
            .putFloat(KEY_CAMD_WIDGET_Y_RATIO, yRatio.coerceIn(0.05f, 0.95f))
            .apply()
        camdConfigRevision.value++
    }

    fun camdWidgetLrLeftPreset(context: Context): String =
        prefs(context).getString(KEY_CAMD_WIDGET_LR_LEFT_PRESET, DEFAULT_CAMD_WIDGET_LR_LEFT_PRESET)
            ?: DEFAULT_CAMD_WIDGET_LR_LEFT_PRESET

    fun setCamdWidgetLrLeftPreset(context: Context, preset: String) {
        prefs(context).edit().putString(KEY_CAMD_WIDGET_LR_LEFT_PRESET, preset).apply()
        camdConfigRevision.value++
    }

    fun camdWidgetLrRightPreset(context: Context): String =
        prefs(context).getString(KEY_CAMD_WIDGET_LR_RIGHT_PRESET, DEFAULT_CAMD_WIDGET_LR_RIGHT_PRESET)
            ?: DEFAULT_CAMD_WIDGET_LR_RIGHT_PRESET

    fun setCamdWidgetLrRightPreset(context: Context, preset: String) {
        prefs(context).edit().putString(KEY_CAMD_WIDGET_LR_RIGHT_PRESET, preset).apply()
        camdConfigRevision.value++
    }

    fun camdWidgetUdTopPreset(context: Context): String =
        prefs(context).getString(KEY_CAMD_WIDGET_UD_TOP_PRESET, DEFAULT_CAMD_WIDGET_UD_TOP_PRESET)
            ?: DEFAULT_CAMD_WIDGET_UD_TOP_PRESET

    fun setCamdWidgetUdTopPreset(context: Context, preset: String) {
        prefs(context).edit().putString(KEY_CAMD_WIDGET_UD_TOP_PRESET, preset).apply()
        camdConfigRevision.value++
    }

    fun camdWidgetUdBottomPreset(context: Context): String =
        prefs(context).getString(KEY_CAMD_WIDGET_UD_BOTTOM_PRESET, DEFAULT_CAMD_WIDGET_UD_BOTTOM_PRESET)
            ?: DEFAULT_CAMD_WIDGET_UD_BOTTOM_PRESET

    fun setCamdWidgetUdBottomPreset(context: Context, preset: String) {
        prefs(context).edit().putString(KEY_CAMD_WIDGET_UD_BOTTOM_PRESET, preset).apply()
        camdConfigRevision.value++
    }

    fun resetCamdCameraPresetsToDefaults(context: Context) {
        prefs(context).edit()
            .putString(KEY_CAMD_TURN_SIGNAL_LEFT_PRESET, DEFAULT_CAMD_TURN_SIGNAL_LEFT_PRESET)
            .putString(KEY_CAMD_TURN_SIGNAL_RIGHT_PRESET, DEFAULT_CAMD_TURN_SIGNAL_RIGHT_PRESET)
            .putString(KEY_CAMD_LOW_SPEED_LEFT_PRESET, DEFAULT_CAMD_LOW_SPEED_LEFT_PRESET)
            .putString(KEY_CAMD_LOW_SPEED_RIGHT_PRESET, DEFAULT_CAMD_LOW_SPEED_RIGHT_PRESET)
            .putString(KEY_CAMD_WIDGET_LR_LEFT_PRESET, DEFAULT_CAMD_WIDGET_LR_LEFT_PRESET)
            .putString(KEY_CAMD_WIDGET_LR_RIGHT_PRESET, DEFAULT_CAMD_WIDGET_LR_RIGHT_PRESET)
            .putString(KEY_CAMD_WIDGET_UD_TOP_PRESET, DEFAULT_CAMD_WIDGET_UD_TOP_PRESET)
            .putString(KEY_CAMD_WIDGET_UD_BOTTOM_PRESET, DEFAULT_CAMD_WIDGET_UD_BOTTOM_PRESET)
            .apply()
        camdConfigRevision.value++
    }

    fun camdRecorderEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_CAMD_RECORDER_ENABLED, DEFAULT_CAMD_RECORDER_ENABLED)

    fun setCamdRecorderEnabled(context: Context, enabled: Boolean) {
        if (camdRecorderEnabled(context) != enabled) {
            prefs(context).edit().putBoolean(KEY_CAMD_RECORDER_ENABLED, enabled).apply()
            camdConfigRevision.value++
        }
    }

    fun pdcVisualMode(context: Context): Int =
        prefs(context).getInt(KEY_PDC_VISUAL_MODE, PDC_VISUAL_ARCS)
            .coerceIn(PDC_VISUAL_ARCS, PDC_VISUAL_OFF)

    fun setPdcVisualMode(context: Context, mode: Int) {
        val next = mode.coerceIn(PDC_VISUAL_ARCS, PDC_VISUAL_OFF)
        prefs(context).edit().putInt(KEY_PDC_VISUAL_MODE, next).apply()
        pdcVisualModeRevision.value++
    }

    fun fuelShowsRange(context: Context): Boolean =
        prefs(context).getBoolean(KEY_FUEL_SHOWS_RANGE, true)

    fun setFuelShowsRange(context: Context, showRange: Boolean) {
        prefs(context).edit().putBoolean(KEY_FUEL_SHOWS_RANGE, showRange).apply()
    }

    fun cruisePresetsKmh(context: Context): List<Int> {
        val parsed = prefs(context).getString(KEY_CRUISE_PRESETS, null)
            ?.split(',')
            ?.mapNotNull { it.trim().toIntOrNull()?.coerceIn(CRUISE_PRESET_MIN_KMH, CRUISE_PRESET_MAX_KMH) }
        return when {
            parsed != null && parsed.size == 4 -> parsed
            parsed != null && parsed.size == 3 -> parsed + listOf(60)
            else -> CRUISE_PRESET_DEFAULTS_KMH
        }
    }

    fun setCruisePresetKmh(context: Context, index: Int, kmh: Int) {
        val next = cruisePresetsKmh(context).toMutableList()
        if (index !in next.indices) return
        next[index] = kmh.coerceIn(CRUISE_PRESET_MIN_KMH, CRUISE_PRESET_MAX_KMH)
        prefs(context).edit().putString(KEY_CRUISE_PRESETS, next.joinToString(",")).apply()
        cruisePresetsRevision.value++
    }

    fun lastCruiseSpeedKmh(context: Context): Int {
        val saved = prefs(context).getInt(KEY_LAST_CRUISE_SPEED, 120)
        if (saved in CRUISE_PRESET_MIN_KMH..CRUISE_PRESET_MAX_KMH) {
            return saved
        }
        return cruisePresetsKmh(context).firstOrNull() ?: 120
    }

    fun setLastCruiseSpeedKmh(context: Context, kmh: Int) {
        val validKmh = kmh.coerceIn(CRUISE_PRESET_MIN_KMH, CRUISE_PRESET_MAX_KMH)
        prefs(context).edit().putInt(KEY_LAST_CRUISE_SPEED, validKmh).apply()
        cruisePresetsRevision.value++
    }

    fun cruisePanelVisible(context: Context): Boolean =
        prefs(context).getBoolean(KEY_CRUISE_PANEL_VISIBLE, true)

    fun setCruisePanelVisible(context: Context, visible: Boolean) {
        prefs(context).edit().putBoolean(KEY_CRUISE_PANEL_VISIBLE, visible).apply()
        cruisePanelRevision.value++
    }

    fun cruisePanelPosition(context: Context): String =
        prefs(context).getString(KEY_CRUISE_PANEL_POSITION, "top") ?: "top"

    fun setCruisePanelPosition(context: Context, position: String) {
        prefs(context).edit().putString(KEY_CRUISE_PANEL_POSITION, position).apply()
        cruisePanelPositionRevision.value++
    }

    fun swapTopBottomPanels(context: Context): Boolean =
        prefs(context).getBoolean(KEY_SWAP_TOP_BOTTOM_PANELS, false)

    fun setSwapTopBottomPanels(context: Context, swap: Boolean) {
        prefs(context).edit().putBoolean(KEY_SWAP_TOP_BOTTOM_PANELS, swap).apply()
        swapTopBottomPanelsRevision.value++
    }

    fun driveModeBarVisible(context: Context): Boolean =
        prefs(context).getBoolean(KEY_DRIVE_MODE_BAR_VISIBLE, true)

    fun setDriveModeBarVisible(context: Context, visible: Boolean) {
        prefs(context).edit().putBoolean(KEY_DRIVE_MODE_BAR_VISIBLE, visible).apply()
        driveModeBarRevision.value++
    }

    fun assistPanelVisible(context: Context): Boolean =
        prefs(context).getBoolean(KEY_ASSIST_PANEL_VISIBLE, true)

    fun setAssistPanelVisible(context: Context, visible: Boolean) {
        prefs(context).edit().putBoolean(KEY_ASSIST_PANEL_VISIBLE, visible).apply()
        assistPanelRevision.value++
    }

    fun bodyControlsPanelVisible(context: Context): Boolean =
        prefs(context).getBoolean(KEY_BODY_CONTROLS_PANEL_VISIBLE, false)

    fun setBodyControlsPanelVisible(context: Context, visible: Boolean) {
        prefs(context).edit().putBoolean(KEY_BODY_CONTROLS_PANEL_VISIBLE, visible).apply()
        bodyControlsPanelRevision.value++
    }

    fun camdControlsPanelVisible(context: Context): Boolean =
        prefs(context).getBoolean(KEY_CAMD_CONTROLS_PANEL_VISIBLE, false)

    fun setCamdControlsPanelVisible(context: Context, visible: Boolean) {
        prefs(context).edit().putBoolean(KEY_CAMD_CONTROLS_PANEL_VISIBLE, visible).apply()
        camdControlsPanelRevision.value++
    }

    fun carColorPanelVisible(context: Context): Boolean =
        prefs(context).getBoolean(KEY_CAR_COLOR_PANEL_VISIBLE, true)

    fun setCarColorPanelVisible(context: Context, visible: Boolean) {
        prefs(context).edit().putBoolean(KEY_CAR_COLOR_PANEL_VISIBLE, visible).apply()
        carColorPanelRevision.value++
    }

    fun classicSpeedLimitVisible(context: Context): Boolean =
        prefs(context).getBoolean(KEY_CLASSIC_SPEED_LIMIT_VISIBLE, false)

    fun setClassicSpeedLimitVisible(context: Context, visible: Boolean) {
        val editor = prefs(context).edit().putBoolean(KEY_CLASSIC_SPEED_LIMIT_VISIBLE, visible)
        if (visible) {
            editor.putBoolean(KEY_NAV_SPEED_VISIBLE, false)
        }
        editor.apply()
        classicSpeedLimitRevision.value++
        if (visible) {
            navSpeedRevision.value++
        }
    }

    fun speedLimitWarningSoundEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_SPEED_LIMIT_WARNING_SOUND_ENABLED, false)

    fun setSpeedLimitWarningSoundEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_SPEED_LIMIT_WARNING_SOUND_ENABLED, enabled).apply()
        speedLimitWarningSoundRevision.value++
    }

    internal fun clampSpeedLimitWarningSoundOffset(offset: Int): Int =
        offset.coerceIn(SPEED_LIMIT_WARNING_SOUND_OFFSET_MIN, SPEED_LIMIT_WARNING_SOUND_OFFSET_MAX)

    fun speedLimitWarningSoundOffset(context: Context): Int =
        clampSpeedLimitWarningSoundOffset(
            prefs(context).getInt(
                KEY_SPEED_LIMIT_WARNING_SOUND_OFFSET,
                SPEED_LIMIT_WARNING_SOUND_OFFSET_DEFAULT,
            ),
        )

    fun setSpeedLimitWarningSoundOffset(context: Context, offset: Int) {
        val next = clampSpeedLimitWarningSoundOffset(offset)
        prefs(context).edit().putInt(KEY_SPEED_LIMIT_WARNING_SOUND_OFFSET, next).apply()
        speedLimitWarningSoundOffsetRevision.value++
    }

    internal fun normalizeSpeedLimitWarningSoundChannel(raw: String?): String =
        when (raw) {
            SPEED_LIMIT_WARNING_SOUND_CHANNEL_NAVIGATION ->
                SPEED_LIMIT_WARNING_SOUND_CHANNEL_NAVIGATION
            else -> SPEED_LIMIT_WARNING_SOUND_CHANNEL_MEDIA
        }

    fun speedLimitWarningSoundChannel(context: Context): String =
        normalizeSpeedLimitWarningSoundChannel(
            prefs(context).getString(
                KEY_SPEED_LIMIT_WARNING_SOUND_CHANNEL,
                SPEED_LIMIT_WARNING_SOUND_CHANNEL_DEFAULT,
            ),
        )

    fun setSpeedLimitWarningSoundChannel(context: Context, channel: String) {
        val next = normalizeSpeedLimitWarningSoundChannel(channel)
        prefs(context).edit().putString(KEY_SPEED_LIMIT_WARNING_SOUND_CHANNEL, next).apply()
        speedLimitWarningSoundChannelRevision.value++
    }

    fun tsrSystemEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_TSR_SYSTEM_ENABLED, true)

    fun setTsrSystemEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_TSR_SYSTEM_ENABLED, enabled).apply()
        tsrSystemRevision.value++
        val targetValue = if (enabled) 2 else 1
        UniversalCanRepository.launchExecute(
            MbCanCommand.SetProperty(
                MbCanKnownVehiclePropertyId.TSR_SWITCH,
                targetValue
            )
        )
    }

    fun navManeuverVisible(context: Context): Boolean =
        prefs(context).getBoolean(KEY_NAV_MANEUVER_VISIBLE, false)

    fun setNavManeuverVisible(context: Context, visible: Boolean) {
        prefs(context).edit().putBoolean(KEY_NAV_MANEUVER_VISIBLE, visible).apply()
        navManeuverRevision.value++
    }

    fun navStreetVisible(context: Context): Boolean =
        prefs(context).getBoolean(KEY_NAV_STREET_VISIBLE, false)

    fun setNavStreetVisible(context: Context, visible: Boolean) {
        prefs(context).edit().putBoolean(KEY_NAV_STREET_VISIBLE, visible).apply()
        navStreetRevision.value++
    }

    fun navSpeedVisible(context: Context): Boolean =
        prefs(context).getBoolean(KEY_NAV_SPEED_VISIBLE, false)

    fun setNavSpeedVisible(context: Context, visible: Boolean) {
        val editor = prefs(context).edit().putBoolean(KEY_NAV_SPEED_VISIBLE, visible)
        if (visible) {
            editor.putBoolean(KEY_CLASSIC_SPEED_LIMIT_VISIBLE, false)
        }
        editor.apply()
        navSpeedRevision.value++
        if (visible) {
            classicSpeedLimitRevision.value++
        }
    }

    fun navTrafficLightVisible(context: Context): Boolean =
        prefs(context).getBoolean(KEY_NAV_TRAFFIC_LIGHT_VISIBLE, false)

    fun setNavTrafficLightVisible(context: Context, visible: Boolean) {
        prefs(context).edit().putBoolean(KEY_NAV_TRAFFIC_LIGHT_VISIBLE, visible).apply()
        navTrafficLightRevision.value++
    }

    fun navTextVisible(context: Context): Boolean =
        prefs(context).getBoolean(KEY_NAV_TEXT_VISIBLE, false)

    fun setNavTextVisible(context: Context, visible: Boolean) {
        prefs(context).edit().putBoolean(KEY_NAV_TEXT_VISIBLE, visible).apply()
        navTextRevision.value++
    }

    fun navBgManeuverVisible(context: Context): Boolean =
        prefs(context).getBoolean(KEY_NAV_BG_MANEUVER_VISIBLE, false)

    fun setNavBgManeuverVisible(context: Context, visible: Boolean) {
        prefs(context).edit().putBoolean(KEY_NAV_BG_MANEUVER_VISIBLE, visible).apply()
        navBgManeuverRevision.value++
    }

    fun navBgEtaVisible(context: Context): Boolean =
        prefs(context).getBoolean(KEY_NAV_BG_ETA_VISIBLE, false)

    fun setNavBgEtaVisible(context: Context, visible: Boolean) {
        prefs(context).edit().putBoolean(KEY_NAV_BG_ETA_VISIBLE, visible).apply()
        navBgEtaRevision.value++
    }

    fun navBgLanesVisible(context: Context): Boolean =
        prefs(context).getBoolean(KEY_NAV_BG_LANES_VISIBLE, false)

    fun setNavBgLanesVisible(context: Context, visible: Boolean) {
        prefs(context).edit().putBoolean(KEY_NAV_BG_LANES_VISIBLE, visible).apply()
        navBgLanesRevision.value++
    }

    fun navBgTrafficLightVisible(context: Context): Boolean =
        prefs(context).getBoolean(KEY_NAV_BG_TRAFFIC_LIGHT_VISIBLE, false)

    fun setNavBgTrafficLightVisible(context: Context, visible: Boolean) {
        prefs(context).edit().putBoolean(KEY_NAV_BG_TRAFFIC_LIGHT_VISIBLE, visible).apply()
        navBgTrafficLightRevision.value++
    }

    fun navBgMinimapVisible(context: Context): Boolean =
        prefs(context).getBoolean(KEY_NAV_BG_MINIMAP_VISIBLE, false)

    fun setNavBgMinimapVisible(context: Context, visible: Boolean) {
        prefs(context).edit().putBoolean(KEY_NAV_BG_MINIMAP_VISIBLE, visible).apply()
        navBgMinimapRevision.value++
    }

    fun navBgNextTurnVisible(context: Context): Boolean =
        prefs(context).getBoolean(KEY_NAV_BG_NEXT_TURN_VISIBLE, false)

    fun setNavBgNextTurnVisible(context: Context, visible: Boolean) {
        prefs(context).edit().putBoolean(KEY_NAV_BG_NEXT_TURN_VISIBLE, visible).apply()
        navBgNextTurnRevision.value++
    }

    fun navBgLanesOrTurnVisible(context: Context): Boolean =
        prefs(context).getBoolean(KEY_NAV_BG_LANES_OR_TURN_VISIBLE, false)

    fun setNavBgLanesOrTurnVisible(context: Context, visible: Boolean) {
        prefs(context).edit().putBoolean(KEY_NAV_BG_LANES_OR_TURN_VISIBLE, visible).apply()
        navBgLanesOrTurnRevision.value++
    }

    fun navHideWidgetsOnScreen(context: Context): Boolean =
        prefs(context).getBoolean(KEY_NAV_HIDE_WIDGETS_ON_SCREEN, false)

    fun setNavHideWidgetsOnScreen(context: Context, hide: Boolean) {
        prefs(context).edit().putBoolean(KEY_NAV_HIDE_WIDGETS_ON_SCREEN, hide).apply()
        navHideWidgetsOnScreenRevision.value++
    }



    fun accPresetsInQuickSettingsVisible(context: Context): Boolean =
        prefs(context).getBoolean(KEY_ACC_PRESETS_IN_QUICK_SETTINGS_VISIBLE, false)

    fun setAccPresetsInQuickSettingsVisible(context: Context, visible: Boolean) {
        prefs(context).edit().putBoolean(KEY_ACC_PRESETS_IN_QUICK_SETTINGS_VISIBLE, visible).apply()
        accPresetsInQuickSettingsRevision.value++
    }

    fun smartPanelEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_SMART_PANEL_ENABLED, false)

    fun setSmartPanelEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_SMART_PANEL_ENABLED, enabled).apply()
        smartPanelRevision.value++
    }

    fun assistPresetsActiveTab(context: Context): String =
        prefs(context).getString(KEY_ASSIST_PRESETS_ACTIVE_TAB, "assist") ?: "assist"

    fun setAssistPresetsActiveTab(context: Context, tab: String) {
        prefs(context).edit().putString(KEY_ASSIST_PRESETS_ACTIVE_TAB, tab).apply()
        assistPresetsTabRevision.value++
    }

    fun adasTopPanels(context: Context): List<String> {
        val raw = prefs(context).getString(KEY_ADAS_TOP_PANELS, null)
        val list = if (raw != null) {
            raw.split(',').map { it.trim() }.filter { it.isNotBlank() }
                .map { if (it == "presets") "assist" else it }.distinct().toMutableList()
        } else {
            mutableListOf("drive_mode", "assist")
        }
        return list
    }

    fun adasBottomPanels(context: Context): List<String> {
        val raw = prefs(context).getString(KEY_ADAS_BOTTOM_PANELS, null)
        val list = if (raw != null) {
            raw.split(',').map { it.trim() }.filter { it.isNotBlank() }
        } else {
            listOf("media_player")
        }
        val mapped = list.map { if (it == "presets") "assist" else it }.distinct().toMutableList()
        val top = adasTopPanels(context)
        if (mediaMiniPlayerVisible(context) && "media_player" !in top && "media_player" !in mapped) {
            mapped.add(0, "media_player")
        }
        if (bodyControlsPanelVisible(context) && "body_controls" !in top && "body_controls" !in mapped) {
            mapped.add("body_controls")
        }
        if (camdControlsPanelVisible(context) && vad.dashing.tbox.camd.CamdSocketClient.isInstalled(context) && "camd_controls" !in top && "camd_controls" !in mapped) {
            mapped.add("camd_controls")
        }
        return mapped.filter { it !in top }
    }

    fun setAdasPanelsLayout(context: Context, top: List<String>, bottom: List<String>) {
        val cleanTop = top.map { if (it == "presets") "assist" else it }.distinct()
        val cleanBottom = bottom.map { if (it == "presets") "assist" else it }.distinct().filter { it !in cleanTop }
        prefs(context).edit()
            .putString(KEY_ADAS_TOP_PANELS, cleanTop.joinToString(","))
            .putString(KEY_ADAS_BOTTOM_PANELS, cleanBottom.joinToString(","))
            .apply()
        adasPanelsRevision.value++
    }

    fun resetAdasPanelsLayout(context: Context) {
        prefs(context).edit()
            .remove(KEY_ADAS_TOP_PANELS)
            .remove(KEY_ADAS_BOTTOM_PANELS)
            .remove(KEY_QUICK_SETTINGS_TOP_PANELS)
            .remove(KEY_QUICK_SETTINGS_BOTTOM_PANELS)
            .remove(KEY_ENABLED_ADAS_PANEL_IDS)
            .remove(KEY_CAMD_CONTROLS_PANEL_VISIBLE)
            .apply()
        adasPanelsRevision.value++
        quickSettingsPanelsRevision.value++
        enabledAdasPanelsRevision.value++
        camdControlsPanelRevision.value++
    }

    fun driveModeGlowVisible(context: Context): Boolean =
        prefs(context).getBoolean(KEY_DRIVE_MODE_GLOW_VISIBLE, true)

    fun setDriveModeGlowVisible(context: Context, visible: Boolean) {
        prefs(context).edit().putBoolean(KEY_DRIVE_MODE_GLOW_VISIBLE, visible).apply()
        driveModeGlowRevision.value++
    }

    fun ambientDriveModeLinkEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_AMBIENT_DRIVE_MODE_LINK, false)

    fun setAmbientDriveModeLinkEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_AMBIENT_DRIVE_MODE_LINK, enabled).apply()
        ambientDriveModeLinkRevision.value++
    }

    fun gearboxType(context: Context): GearboxType {
        val prefs = prefs(context)
        return if (prefs.contains(KEY_GEARBOX_TYPE)) {
            GearboxType.fromCode(prefs.getString(KEY_GEARBOX_TYPE, null))
        } else if (prefs.contains(KEY_GEARBOX_TYPE_IS_6DCT)) {
            if (prefs.getBoolean(KEY_GEARBOX_TYPE_IS_6DCT, false)) GearboxType.DCT_6 else GearboxType.DCT_7
        } else {
            CanDataRepository.gearboxTypeBySystemConfig()
        }
    }

    fun setGearboxType(context: Context, type: GearboxType) {
        val sp = prefs(context)
        val editor = sp.edit()
            .putString(KEY_GEARBOX_TYPE, type.code)
            .putBoolean(KEY_GEARBOX_TYPE_IS_6DCT, type == GearboxType.DCT_6)
        var camdChanged = false
        if (type == GearboxType.MANUAL) {
            val currentOn = sp.getInt(KEY_CAMD_AUTO_AVM_ON_SPEED, DEFAULT_CAMD_AUTO_AVM_ON_SPEED)
            if (currentOn < 1) {
                val currentOff = sp.getInt(KEY_CAMD_AUTO_AVM_OFF_SPEED, DEFAULT_CAMD_AUTO_AVM_OFF_SPEED)
                editor.putInt(KEY_CAMD_AUTO_AVM_ON_SPEED, 1)
                if (currentOff < 2) {
                    editor.putInt(KEY_CAMD_AUTO_AVM_OFF_SPEED, 2)
                }
                camdChanged = true
            }
        }
        editor.apply()
        gearboxTypeRevision.value++
        cruiseTypeRevision.value++
        if (camdChanged) {
            camdConfigRevision.value++
        }
        CanDataRepository.setGearboxType(type)
    }

    fun is6DctGearbox(context: Context): Boolean = gearboxType(context) == GearboxType.DCT_6

    fun isManualGearbox(context: Context): Boolean = gearboxType(context) == GearboxType.MANUAL

    fun set6DctGearbox(context: Context, is6Dct: Boolean) {
        setGearboxType(context, if (is6Dct) GearboxType.DCT_6 else GearboxType.DCT_7)
    }

    fun cruiseType(context: Context): Int =
        prefs(context).getInt(KEY_CRUISE_TYPE, CRUISE_TYPE_ADAPTIVE)

    fun setCruiseType(context: Context, type: Int) {
        prefs(context).edit().putInt(KEY_CRUISE_TYPE, type).apply()
        cruiseTypeRevision.value++
    }

    fun headUnitCanMode(context: Context): HeadUnitCanMode =
        HeadUnitCanMode.fromStorageValue(
            prefs(context).getString(KEY_HEAD_UNIT_ANDROID_VERSION, null),
        )

    fun setHeadUnitCanMode(context: Context, mode: HeadUnitCanMode) {
        prefs(context).edit().putString(KEY_HEAD_UNIT_ANDROID_VERSION, mode.storageValue).apply()
        headUnitCanModeRevision.value++
    }

    fun initialVehicleSetupRequired(context: Context): Boolean {
        val packageInfo = runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0)
        }.getOrNull() ?: return false
        return LauncherInitialVehicleSetupPolicy.shouldShow(
            firstInstallTimeMs = packageInfo.firstInstallTime,
            lastUpdateTimeMs = packageInfo.lastUpdateTime,
            setupCompleted = prefs(context).getBoolean(KEY_INITIAL_VEHICLE_SETUP_COMPLETED, false),
        )
    }

    fun completeInitialVehicleSetup(
        context: Context,
        gearboxType: GearboxType,
        cruiseType: Int,
    ) {
        setGearboxType(context, gearboxType)
        setCruiseType(context, cruiseType)
        prefs(context).edit().putBoolean(KEY_INITIAL_VEHICLE_SETUP_COMPLETED, true).apply()
    }

    fun isConventionalCruise(context: Context): Boolean =
        isManualGearbox(context) || cruiseType(context) == CRUISE_TYPE_CONVENTIONAL

    fun cruiseEngageAction(context: Context): Int =
        prefs(context).getInt(KEY_CRUISE_ENGAGE_ACTION, CRUISE_ENGAGE_ACTION_PRESETS)

    fun setCruiseEngageAction(context: Context, action: Int) {
        prefs(context).edit().putInt(KEY_CRUISE_ENGAGE_ACTION, action).apply()
        cruiseEngageActionRevision.value++
    }

    fun launcherSettingsOnDoubleTap(context: Context): Boolean =
        prefs(context).getBoolean(KEY_LAUNCHER_SETTINGS_ON_DOUBLE_TAP, true)

    fun setLauncherSettingsOnDoubleTap(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_LAUNCHER_SETTINGS_ON_DOUBLE_TAP, enabled).apply()
        launcherSettingsOnDoubleTapRevision.value++
    }

    fun headlightBeamsVisible(context: Context): Boolean =
        headlightBeamsMode(context) != HEADLIGHT_BEAMS_OFF

    fun headlightBeamsMode(context: Context): Int {
        val prefs = prefs(context)
        if (prefs.contains(KEY_HEADLIGHT_BEAMS_MODE)) {
            return prefs.getInt(KEY_HEADLIGHT_BEAMS_MODE, HEADLIGHT_BEAMS_NIGHT_ONLY).coerceIn(0, 2)
        }
        val legacy = prefs.getBoolean(KEY_HEADLIGHT_BEAMS_VISIBLE, true)
        return if (legacy) HEADLIGHT_BEAMS_NIGHT_ONLY else HEADLIGHT_BEAMS_OFF
    }

    fun setHeadlightBeamsMode(context: Context, mode: Int) {
        val valid = mode.coerceIn(0, 2)
        prefs(context).edit().putInt(KEY_HEADLIGHT_BEAMS_MODE, valid).apply()
        headlightBeamsRevision.value++
    }

    fun setHeadlightBeamsVisible(context: Context, visible: Boolean) {
        setHeadlightBeamsMode(context, if (visible) HEADLIGHT_BEAMS_DARK_THEME else HEADLIGHT_BEAMS_OFF)
    }

    fun ngpEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_NGP_ENABLED, false)

    fun setNgpEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_NGP_ENABLED, enabled).apply()
        ngpRevision.value++
    }

    fun timeGapLevel(context: Context): Int =
        prefs(context).getInt(KEY_TIME_GAP_LEVEL, 1).coerceIn(1, 3)

    fun setTimeGapLevel(context: Context, level: Int) {
        val valid = level.coerceIn(1, 3)
        if (timeGapLevel(context) == valid) return
        prefs(context).edit().putInt(KEY_TIME_GAP_LEVEL, valid).apply()
        cruisePresetsRevision.value++
    }

    fun cruiseIncreaseIntervalMs(context: Context): Long =
        prefs(context).getLong(KEY_CRUISE_INCREASE_INTERVAL, 50L).coerceIn(50L, 1500L)

    fun setCruiseIncreaseIntervalMs(context: Context, intervalMs: Long) {
        val valid = intervalMs.coerceIn(50L, 1500L)
        if (cruiseIncreaseIntervalMs(context) == valid) return
        prefs(context).edit().putLong(KEY_CRUISE_INCREASE_INTERVAL, valid).apply()
        cruisePresetsRevision.value++
    }

    fun cruiseDecreaseIntervalMs(context: Context): Long =
        prefs(context).getLong(KEY_CRUISE_DECREASE_INTERVAL, 50L).coerceIn(50L, 1500L)

    fun setCruiseDecreaseIntervalMs(context: Context, intervalMs: Long) {
        val valid = intervalMs.coerceIn(50L, 1500L)
        if (cruiseDecreaseIntervalMs(context) == valid) return
        prefs(context).edit().putLong(KEY_CRUISE_DECREASE_INTERVAL, valid).apply()
        cruisePresetsRevision.value++
    }

    fun ccsPulseOffMs(context: Context): Long =
        prefs(context).getLong(KEY_CCS_PULSE_OFF_MS, CCS_PULSE_OFF_DEFAULT_MS)
            .coerceIn(CCS_PULSE_MIN_MS, CCS_PULSE_MAX_MS)

    fun setCcsPulseOffMs(context: Context, durationMs: Long) {
        val valid = durationMs.coerceIn(CCS_PULSE_MIN_MS, CCS_PULSE_MAX_MS)
        if (ccsPulseOffMs(context) == valid) return
        prefs(context).edit().putLong(KEY_CCS_PULSE_OFF_MS, valid).apply()
        cruisePresetsRevision.value++
    }

    fun fuelPriceRub(context: Context): Float =
        prefs(context).getFloat(KEY_FUEL_PRICE, FUEL_PRICE_DEFAULT).coerceIn(FUEL_PRICE_MIN, FUEL_PRICE_MAX)

    fun setFuelPriceRub(context: Context, price: Float) {
        val rounded = kotlin.math.round(price * 10f) / 10f
        val clamped = rounded.coerceIn(FUEL_PRICE_MIN, FUEL_PRICE_MAX)
        prefs(context).edit().putFloat(KEY_FUEL_PRICE, clamped).apply()
        cruisePresetsRevision.value++
    }

    fun fuelTankCapacityLiters(context: Context): Float =
        prefs(context).getFloat(KEY_FUEL_TANK_CAPACITY, FUEL_TANK_CAPACITY_DEFAULT).coerceIn(FUEL_TANK_CAPACITY_MIN, FUEL_TANK_CAPACITY_MAX)

    fun setFuelTankCapacityLiters(context: Context, capacity: Float) {
        val rounded = kotlin.math.round(capacity)
        val clamped = rounded.coerceIn(FUEL_TANK_CAPACITY_MIN, FUEL_TANK_CAPACITY_MAX)
        prefs(context).edit().putFloat(KEY_FUEL_TANK_CAPACITY, clamped).apply()
        cruisePresetsRevision.value++
        vad.dashing.tbox.CanDataRepository.onFuelTankCapacityChanged()
    }

    fun isFullscreenLaunch(context: Context, packageName: String): Boolean =
        appLaunchMode(context, packageName) == LauncherAppLaunchMode.FULLSCREEN

    fun fullscreenPackages(context: Context): Set<String> =
        prefs(context).getStringSet(KEY_FULLSCREEN, emptySet()).orEmpty()

    val DEFAULT_FULL_WIDTH_PACKAGES = setOf("com.android.settings")

    const val STOCK_AVM_PACKAGE = "com.mengbo.avm"

    val FORCED_FULLSCREEN_PACKAGES = setOf(STOCK_AVM_PACKAGE)

    fun isForcedFullscreenPackage(packageName: String): Boolean =
        packageName in FORCED_FULLSCREEN_PACKAGES

    fun fullWidthPackages(context: Context): Set<String> =
        prefs(context).getStringSet(KEY_FULL_WIDTH, DEFAULT_FULL_WIDTH_PACKAGES).orEmpty()

    fun appLaunchMode(context: Context, packageName: String): LauncherAppLaunchMode {
        if (packageName.isBlank()) return LauncherAppLaunchMode.EMBEDDED
        if (isForcedFullscreenPackage(packageName)) return LauncherAppLaunchMode.FULLSCREEN
        if (packageName in fullscreenPackages(context)) return LauncherAppLaunchMode.FULLSCREEN
        if (packageName in freeWindowPackages(context)) return LauncherAppLaunchMode.FREE_WINDOW
        if (packageName in fullWidthPackages(context)) return LauncherAppLaunchMode.FULL_WIDTH
        return LauncherAppLaunchMode.EMBEDDED
    }

    fun freeWindowPackages(context: Context): Set<String> =
        prefs(context).getStringSet(KEY_FREE_WINDOW, emptySet()).orEmpty()

    fun setAppLaunchMode(context: Context, packageName: String, mode: LauncherAppLaunchMode) {
        if (packageName.isBlank() || isForcedFullscreenPackage(packageName)) return
        val full = fullscreenPackages(context).toMutableSet()
        val fw = fullWidthPackages(context).toMutableSet()
        val free = freeWindowPackages(context).toMutableSet()
        when (mode) {
            LauncherAppLaunchMode.FULLSCREEN -> {
                full.add(packageName)
                fw.remove(packageName)
                free.remove(packageName)
            }
            LauncherAppLaunchMode.FULL_WIDTH -> {
                fw.add(packageName)
                full.remove(packageName)
                free.remove(packageName)
            }
            LauncherAppLaunchMode.FREE_WINDOW -> {
                free.add(packageName)
                full.remove(packageName)
                fw.remove(packageName)
            }
            LauncherAppLaunchMode.EMBEDDED -> {
                full.remove(packageName)
                fw.remove(packageName)
                free.remove(packageName)
            }
        }
        prefs(context).edit()
            .putStringSet(KEY_FULLSCREEN, full)
            .putStringSet(KEY_FULL_WIDTH, fw)
            .putStringSet(KEY_FREE_WINDOW, free)
            .apply()
    }

    fun virtualDisplayFreeWindowBounds(
        context: Context,
        packageName: String,
    ): VirtualDisplayWindowBounds? {
        if (packageName.isBlank()) return null
        return decodeFreeWindowBounds(
            prefs(context).getString(
                KEY_VIRTUAL_DISPLAY_FREE_WINDOW_BOUNDS_PREFIX + packageName,
                null,
            ),
        )
    }

    fun setVirtualDisplayFreeWindowBounds(
        context: Context,
        packageName: String,
        bounds: VirtualDisplayWindowBounds?,
    ) {
        if (packageName.isBlank()) return
        val editor = prefs(context).edit()
        val key = KEY_VIRTUAL_DISPLAY_FREE_WINDOW_BOUNDS_PREFIX + packageName
        if (bounds == null) {
            editor.remove(key)
        } else {
            editor.putString(key, encodeFreeWindowBounds(bounds))
        }
        editor.apply()
    }

    fun setFullscreenLaunch(context: Context, packageName: String, enabled: Boolean) {
        setAppLaunchMode(
            context,
            packageName,
            if (enabled) LauncherAppLaunchMode.FULLSCREEN else LauncherAppLaunchMode.EMBEDDED,
        )
    }

    fun hiddenPackages(@Suppress("UNUSED_PARAMETER") context: Context): Set<String> = emptySet()

    private val hiddenPackagesRevision = registeredRevisionFlow()
    internal val hiddenPackagesRevisionFlow: StateFlow<Int> = hiddenPackagesRevision

    fun setHiddenPackages(context: Context, packages: Set<String>) {
        prefs(context).edit().putStringSet(KEY_HIDDEN, packages).apply()
        hiddenPackagesRevision.value++
    }

    fun hidePackage(context: Context, packageName: String) {
        val next = hiddenPackages(context).toMutableSet()
        next.add(packageName)
        setHiddenPackages(context, next)
    }

    fun showPackage(context: Context, packageName: String) {
        val next = hiddenPackages(context).toMutableSet()
        next.remove(packageName)
        setHiddenPackages(context, next)
    }

    fun unhideAllPackages(context: Context) {
        setHiddenPackages(context, emptySet())
    }

    fun gridPackages(context: Context): List<String> =
        decodeSlots(prefs(context).getString(KEY_GRID, null), GRID_SLOT_COUNT)

    fun dockPackages(context: Context): List<String> =
        decodeSlots(prefs(context).getString(KEY_DOCK, null), DOCK_SLOT_COUNT)
            .mapIndexed { index, pkg ->
                pkg.ifBlank { DEFAULT_DOCK.getOrElse(index) { "" } }
            }

    fun setGridSlot(context: Context, slotIndex: Int, packageName: String) {
        if (slotIndex !in 0 until GRID_SLOT_COUNT) return
        val slots = gridPackages(context).toMutableList()
        slots[slotIndex] = packageName
        prefs(context).edit().putString(KEY_GRID, encodeSlots(slots)).apply()
    }

    fun setDockSlot(context: Context, slotIndex: Int, packageName: String) {
        if (slotIndex !in 0 until DOCK_SLOT_COUNT) return
        val slots = dockPackages(context).toMutableList()
        slots[slotIndex] = packageName
        prefs(context).edit().putString(KEY_DOCK, encodeSlots(slots)).apply()
    }

    fun clearGridSlot(context: Context, slotIndex: Int) {
        setGridSlot(context, slotIndex, "")
    }

    fun gridSlotEntries(
        allVisible: List<LaunchableAppEntry>,
        pinned: List<String>,
    ): List<LaunchableAppEntry?> {
        val byPackage = allVisible.associateBy { it.packageName }
        return pinned.map { pkg ->
            if (pkg.isBlank()) null else byPackage[pkg]
        }
    }

    fun filterVisible(
        entries: List<LaunchableAppEntry>,
        hidden: Set<String>,
    ): List<LaunchableAppEntry> = entries.filter { it.packageName !in hidden }

    fun resolveGridApps(
        allVisible: List<LaunchableAppEntry>,
        pinned: List<String>,
        priority: List<String>,
    ): List<LaunchableAppEntry> {
        val byPackage = allVisible.associateBy { it.packageName }
        val result = mutableListOf<LaunchableAppEntry>()
        val used = mutableSetOf<String>()

        for (pkg in pinned) {
            if (pkg.isBlank()) continue
            byPackage[pkg]?.let {
                result.add(it)
                used.add(pkg)
            }
        }

        val fillOrder = LauncherOemAppSort.sortEntries(allVisible, priority)
        for (entry in fillOrder) {
            if (result.size >= GRID_SLOT_COUNT) break
            if (entry.packageName in used) continue
            result.add(entry)
            used.add(entry.packageName)
        }
        return result.take(GRID_SLOT_COUNT)
    }

    fun notifyAllRevisionsChanged() {
        allRevisionFlows.forEach { flow -> flow.update { it + 1 } }
    }

    private fun decodeSlots(raw: String?, count: Int): List<String> {
        val parsed = raw?.split('|').orEmpty()
        return List(count) { index -> parsed.getOrElse(index) { "" } }
    }

    private fun encodeSlots(slots: List<String>): String =
        slots.joinToString("|")

    fun panelSwipeLeft(context: Context, panelId: String): String? {
        val mapStr = prefs(context).getString(KEY_PANEL_SWIPE_LEFT_MAP, "") ?: ""
        return mapStr.split(',').firstOrNull { it.startsWith("$panelId:") }?.substringAfter(":")
    }

    fun setPanelSwipeLeft(context: Context, panelId: String, targetId: String) {
        val mapStr = prefs(context).getString(KEY_PANEL_SWIPE_LEFT_MAP, "") ?: ""
        val list = mapStr.split(',').filter { it.isNotBlank() && !it.startsWith("$panelId:") }.toMutableList()
        list.add("$panelId:$targetId")
        prefs(context).edit().putString(KEY_PANEL_SWIPE_LEFT_MAP, list.joinToString(",")).apply()
        adasPanelsRevision.value++
    }

    fun panelSwipeRight(context: Context, panelId: String): String? {
        val mapStr = prefs(context).getString(KEY_PANEL_SWIPE_RIGHT_MAP, "") ?: ""
        return mapStr.split(',').firstOrNull { it.startsWith("$panelId:") }?.substringAfter(":")
    }

    fun setPanelSwipeRight(context: Context, panelId: String, targetId: String) {
        val mapStr = prefs(context).getString(KEY_PANEL_SWIPE_RIGHT_MAP, "") ?: ""
        val list = mapStr.split(',').filter { it.isNotBlank() && !it.startsWith("$panelId:") }.toMutableList()
        list.add("$panelId:$targetId")
        prefs(context).edit().putString(KEY_PANEL_SWIPE_RIGHT_MAP, list.joinToString(",")).apply()
        adasPanelsRevision.value++
    }

    internal fun screenOffDateFormatMode(context: Context): ScreenOffDateFormatMode =
        ScreenOffDateFormatMode.fromCode(
            prefs(context).getInt(KEY_SCREEN_OFF_DATE_FORMAT_MODE, ScreenOffDateFormatMode.WEEKDAY_DATE_WORDS.code),
        )

    internal fun setScreenOffDateFormatMode(context: Context, mode: ScreenOffDateFormatMode) {
        prefs(context).edit().putInt(KEY_SCREEN_OFF_DATE_FORMAT_MODE, mode.code).apply()
    }

    internal fun screenOffClockStyle(context: Context): ScreenOffClockStyle =
        ScreenOffClockStyle.fromCode(
            prefs(context).getInt(KEY_SCREEN_OFF_CLOCK_STYLE, ScreenOffClockStyle.DIGITAL_CLASSIC.code),
        )

    internal fun setScreenOffClockStyle(context: Context, style: ScreenOffClockStyle) {
        prefs(context).edit().putInt(KEY_SCREEN_OFF_CLOCK_STYLE, style.code).apply()
    }
}

internal fun isTrunkOpenAllowed(activeGear: Char?, requirePark: Boolean): Boolean =
    !requirePark || activeGear == 'P'

internal fun isTrunkOpenAllowed(context: Context, activeGear: Char?): Boolean =
    isTrunkOpenAllowed(
        activeGear = activeGear,
        requirePark = LauncherAppConfigStore.trunkRequirePark(context),
    )

internal fun isTrunkOpenAllowed(context: Context): Boolean {
    if (!LauncherAppConfigStore.trunkRequirePark(context)) return true
    val activeGear = LauncherDevVehicleState.gearSlotOverride
        ?: resolveActiveGearSlot(
            gearBoxMode = CanDataRepository.gearBoxMode.value,
            gearBoxCurrentGear = CanDataRepository.gearBoxCurrentGear.value,
            isManualGearbox = CanDataRepository.isManualGearbox.value,
            huGearMode = UniversalCanRepository.huGearModeState.value,
            reverseGearSwitch = UniversalCanRepository.reverseGearSwitchState.value,
        )
    return isTrunkOpenAllowed(activeGear = activeGear, requirePark = true)
}
