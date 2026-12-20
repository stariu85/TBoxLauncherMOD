package vad.dashing.tbox.ui.launcher

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.annotation.StringRes
import kotlinx.coroutines.flow.MutableStateFlow
import vad.dashing.tbox.R
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject

enum class TopShadeTileType {
    CAR_CONTROL,
    SYSTEM_TOGGLE,
    TELEMETRY,
    SHORTCUT,
    CUSTOM_WIDGET,
}

data class TopShadeTileSpec(
    val id: String,
    val title: String,
    val type: TopShadeTileType,
    val actionKey: String,
    val iconResName: String? = null,
    val spanX: Int = 1,
    val spanY: Int = 1,
    val col: Int = -1,
    val row: Int = -1,
)

@StringRes
internal fun topShadeTileTitleResource(actionKey: String): Int? = when (actionKey) {
    "brightness" -> R.string.top_shade_tile_brightness
    "vol_media" -> R.string.top_shade_tile_vol_media
    "vol_phone" -> R.string.top_shade_tile_vol_phone
    "vol_navi" -> R.string.top_shade_tile_vol_navi
    "vol_voice" -> R.string.top_shade_tile_vol_voice
    "headrest_speaker" -> R.string.top_shade_tile_headrest_speaker
    "dcl_log" -> R.string.top_shade_tile_dcl_log
    "radio_app" -> R.string.top_shade_tile_radio_app
    "car_dialer" -> R.string.top_shade_tile_car_dialer
    "theme" -> R.string.top_shade_tile_theme
    "wifi" -> R.string.top_shade_tile_wifi
    "screen_off" -> R.string.top_shade_tile_screen_off
    "reboot_hu" -> R.string.top_shade_tile_reboot_hu
    "avm_camera" -> R.string.top_shade_tile_avm_camera
    "mirror_fold" -> R.string.top_shade_tile_mirror_fold
    "headlights" -> R.string.top_shade_tile_headlights
    "trunk_door" -> R.string.top_shade_tile_trunk_door
    "windows" -> R.string.top_shade_tile_windows
    "seat_memory_1" -> R.string.top_shade_tile_seat_memory_1
    "seat_memory_2" -> R.string.top_shade_tile_seat_memory_2
    "seat_memory_3" -> R.string.top_shade_tile_seat_memory_3
    "seat_memory_4" -> R.string.top_shade_tile_seat_memory_4
    "seat_memory_5" -> R.string.top_shade_tile_seat_memory_5
    "seat_memory_6" -> R.string.top_shade_tile_seat_memory_6
    "seat_adjust" -> R.string.top_shade_tile_seat_adjust
    "passenger_seat_adjust" -> R.string.top_shade_tile_passenger_seat_adjust
    "seat_mirror_settings" -> R.string.top_shade_tile_seat_mirror_settings
    "acc" -> R.string.top_shade_tile_acc
    "ngp" -> R.string.top_shade_tile_ngp
    "adas_dist" -> R.string.top_shade_tile_adas_dist
    "smart_acc" -> R.string.top_shade_tile_smart_acc
    "ldw" -> R.string.top_shade_tile_ldw
    "lka" -> R.string.top_shade_tile_lka
    "fcw" -> R.string.top_shade_tile_fcw
    "bsd" -> R.string.top_shade_tile_bsd
    "dow" -> R.string.top_shade_tile_dow
    "parking_radar" -> R.string.top_shade_tile_parking_radar
    "esc_off" -> R.string.top_shade_tile_esc_off
    "hdc" -> R.string.top_shade_tile_hdc
    "avh" -> R.string.top_shade_tile_avh
    "hma" -> R.string.top_shade_tile_hma
    "rear_fog" -> R.string.top_shade_tile_rear_fog
    "wiper_maintenance" -> R.string.top_shade_tile_wiper_maintenance
    "wiper_sensitivity" -> R.string.top_shade_tile_wiper_sensitivity
    "drive_mode" -> R.string.top_shade_tile_drive_mode
    "hvac_power" -> R.string.top_shade_tile_hvac_power
    "hvac_ac" -> R.string.top_shade_tile_hvac_ac
    "hvac_custom_mode" -> R.string.top_shade_tile_hvac_custom_mode
    "hvac_auto" -> R.string.top_shade_tile_hvac_auto
    "hvac_sync" -> R.string.top_shade_tile_hvac_sync
    "temp_driver" -> R.string.top_shade_tile_temp_driver
    "temp_pass" -> R.string.top_shade_tile_temp_pass
    "hvac_heater_level" -> R.string.top_shade_tile_hvac_heater_level
    "hvac_pm25" -> R.string.top_shade_tile_hvac_pm25
    "hvac_fan_speed" -> R.string.top_shade_tile_hvac_fan_speed
    "hvac_fan_direction" -> R.string.top_shade_tile_hvac_fan_direction
    "seat_heat_left" -> R.string.top_shade_tile_seat_heat_left
    "seat_vent_left" -> R.string.top_shade_tile_seat_vent_left
    "seat_heat_right" -> R.string.top_shade_tile_seat_heat_right
    "seat_vent_right" -> R.string.top_shade_tile_seat_vent_right
    "seat_heat_rear_left" -> R.string.top_shade_tile_seat_heat_rear_left
    "seat_heat_rear_right" -> R.string.top_shade_tile_seat_heat_rear_right
    "hvac_recirc", "recirc" -> R.string.top_shade_tile_hvac_recirc
    "steering_heat" -> R.string.top_shade_tile_steering_heat
    "windscreen_heat" -> R.string.top_shade_tile_windscreen_heat
    "front_defrost" -> R.string.top_shade_tile_front_defrost
    "rear_defrost" -> R.string.top_shade_tile_rear_defrost
    "acc_autobrake" -> R.string.top_shade_tile_acc_autobrake
    "door_autolock" -> R.string.top_shade_tile_door_autolock
    "door_ignoff_unlock" -> R.string.top_shade_tile_door_ignoff_unlock
    "mirror_autofold" -> R.string.top_shade_tile_mirror_autofold
    "mirror_reverse_turn" -> R.string.top_shade_tile_mirror_reverse_turn
    "welcome_lamp" -> R.string.top_shade_tile_welcome_lamp
    "wireless_charging" -> R.string.top_shade_tile_wireless_charging
    "car_wash_mode" -> R.string.top_shade_tile_car_wash_mode
    "welcome_seat" -> R.string.top_shade_tile_welcome_seat
    "window_autoclose" -> R.string.top_shade_tile_window_autoclose
    "las" -> R.string.top_shade_tile_las
    "homelight_delay" -> R.string.top_shade_tile_homelight_delay
    "driver_unlock_mode" -> R.string.top_shade_tile_driver_unlock_mode
    "engine_battery" -> R.string.top_shade_engine_battery
    "tpms_info" -> R.string.top_shade_tire_pressure
    else -> null
}

internal fun TopShadeTileSpec.localizedTitle(context: Context): String =
    topShadeTileTitleResource(actionKey)?.let(context::getString) ?: title

internal data class TopShadeGridAxisMetrics(
    val cellSizePx: Float,
    val outerMarginPx: Float,
    val gapPx: Float,
)

internal fun calculateTopShadeGridAxisMetrics(
    availableSizePx: Float,
    cellCount: Int,
    maxCellCount: Int,
    baseGapPx: Float,
): TopShadeGridAxisMetrics {
    val cellSizePx = ((availableSizePx - (maxCellCount - 1) * baseGapPx) / maxCellCount).coerceAtLeast(10f)
    val outerMarginPx = ((availableSizePx - cellCount * cellSizePx - (cellCount - 1) * baseGapPx) / (cellCount + 1)).coerceAtLeast(0f)
    return TopShadeGridAxisMetrics(
        cellSizePx = cellSizePx,
        outerMarginPx = outerMarginPx,
        gapPx = baseGapPx + outerMarginPx,
    )
}

internal object LauncherTopShadeConfigStore {
    private const val TAG = "TopShadeConfigStore"
    private const val PREFS_NAME = "launcher_top_shade_prefs"
    private const val KEY_TILES_JSON = "top_shade_tiles_json"
    private const val KEY_FONT_SCALE_OFFSET = "top_shade_font_scale_offset"
    private const val KEY_ICON_SCALE_OFFSET = "top_shade_icon_scale_offset"
    private const val KEY_GRID_COLS = "top_shade_grid_cols"
    private const val KEY_GRID_ROWS = "top_shade_grid_rows"
    private const val KEY_CORNER_RADIUS_DP = "top_shade_corner_radius_dp"

    const val GRID_COLS = 12
    const val GRID_ROWS = 12
    const val GRID_SIZE_MIN = 6

    const val CORNER_RADIUS_DEFAULT = 30
    const val CORNER_RADIUS_MIN = 4
    const val CORNER_RADIUS_MAX = 80

    private val tilesRevision = MutableStateFlow(0)
    val tilesRevisionFlow: StateFlow<Int> = tilesRevision

    private val appearanceRevision = MutableStateFlow(0)
    val appearanceRevisionFlow: StateFlow<Int> = appearanceRevision

    internal fun notifyProfileApplied() {
        tilesRevision.value++
        appearanceRevision.value++
    }

    fun getFontScaleOffset(context: Context): Float =
        prefs(context).getFloat(KEY_FONT_SCALE_OFFSET, 29.96199f).coerceIn(-50f, 50f)

    fun setFontScaleOffset(context: Context, offset: Float) {
        val clamped = offset.coerceIn(-50f, 50f)
        prefs(context).edit().putFloat(KEY_FONT_SCALE_OFFSET, clamped).apply()
        appearanceRevision.value++
    }

    fun getIconScaleOffset(context: Context): Float =
        prefs(context).getFloat(KEY_ICON_SCALE_OFFSET, -16.528717f).coerceIn(-50f, 50f)

    fun setIconScaleOffset(context: Context, offset: Float) {
        val clamped = offset.coerceIn(-50f, 50f)
        prefs(context).edit().putFloat(KEY_ICON_SCALE_OFFSET, clamped).apply()
        appearanceRevision.value++
    }

    fun fontScale(context: Context): Float =
        1.0f + (getFontScaleOffset(context) / 100f)

    fun iconScale(context: Context): Float =
        1.0f + (getIconScaleOffset(context) / 100f)

    fun getGridCols(context: Context): Int =
        prefs(context).getInt(KEY_GRID_COLS, GRID_COLS).coerceIn(GRID_SIZE_MIN, GRID_COLS)

    fun setGridCols(context: Context, cols: Int) {
        prefs(context).edit().putInt(KEY_GRID_COLS, cols.coerceIn(GRID_SIZE_MIN, GRID_COLS)).apply()
        appearanceRevision.value++
    }

    fun getGridRows(context: Context): Int =
        prefs(context).getInt(KEY_GRID_ROWS, GRID_ROWS).coerceIn(GRID_SIZE_MIN, GRID_ROWS)

    fun setGridRows(context: Context, rows: Int) {
        prefs(context).edit().putInt(KEY_GRID_ROWS, rows.coerceIn(GRID_SIZE_MIN, GRID_ROWS)).apply()
        appearanceRevision.value++
    }

    fun getCornerRadiusDp(context: Context): Int =
        prefs(context).getInt(KEY_CORNER_RADIUS_DP, CORNER_RADIUS_DEFAULT)
            .coerceIn(CORNER_RADIUS_MIN, CORNER_RADIUS_MAX)

    fun setCornerRadiusDp(context: Context, radiusDp: Int) {
        val clamped = radiusDp.coerceIn(CORNER_RADIUS_MIN, CORNER_RADIUS_MAX)
        prefs(context).edit().putInt(KEY_CORNER_RADIUS_DP, clamped).apply()
        appearanceRevision.value++
    }

    private fun prefs(context: Context): SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    const val DEFAULT_TILES_JSON =
        "[{\"id\":\"brightness\",\"title\":\"Яркость\",\"type\":\"SYSTEM_TOGGLE\",\"actionKey\":\"brightness\",\"iconResName\":\"\",\"spanX\":4,\"spanY\":2,\"col\":0,\"row\":0},{\"id\":\"vol_media\",\"title\":\"Громкость Медиа\",\"type\":\"SYSTEM_TOGGLE\",\"actionKey\":\"vol_media\",\"iconResName\":\"\",\"spanX\":4,\"spanY\":2,\"col\":0,\"row\":2},{\"id\":\"vol_phone\",\"title\":\"Громкость Звонков\",\"type\":\"SYSTEM_TOGGLE\",\"actionKey\":\"vol_phone\",\"iconResName\":\"\",\"spanX\":4,\"spanY\":2,\"col\":4,\"row\":2},{\"id\":\"vol_navi\",\"title\":\"Громкость Навигации\",\"type\":\"SYSTEM_TOGGLE\",\"actionKey\":\"vol_navi\",\"iconResName\":\"\",\"spanX\":4,\"spanY\":2,\"col\":4,\"row\":0},{\"id\":\"opt_mirror_fold\",\"title\":\"Сложение зеркал\",\"type\":\"CAR_CONTROL\",\"actionKey\":\"mirror_fold\",\"iconResName\":\"ic_widget_mirror_fold\",\"spanX\":1,\"spanY\":2,\"col\":0,\"row\":8},{\"id\":\"opt_seat_memory_1\",\"title\":\"Память M1\",\"type\":\"CAR_CONTROL\",\"actionKey\":\"seat_memory_1\",\"iconResName\":\"ic_seat_memory_drv1\",\"spanX\":1,\"spanY\":2,\"col\":0,\"row\":6},{\"id\":\"opt_seat_memory_2\",\"title\":\"Память M2\",\"type\":\"CAR_CONTROL\",\"actionKey\":\"seat_memory_2\",\"iconResName\":\"ic_seat_memory_drv2\",\"spanX\":1,\"spanY\":2,\"col\":1,\"row\":6},{\"id\":\"opt_seat_adjust\",\"title\":\"Настройка сиденья\",\"type\":\"CAR_CONTROL\",\"actionKey\":\"seat_adjust\",\"iconResName\":\"ic_seat_memory_btn\",\"spanX\":1,\"spanY\":2,\"col\":2,\"row\":6},{\"id\":\"opt_wiper_maintenance\",\"title\":\"Сервис дворников\",\"type\":\"CAR_CONTROL\",\"actionKey\":\"wiper_maintenance\",\"iconResName\":\"ic_wiper\",\"spanX\":1,\"spanY\":2,\"col\":1,\"row\":8},{\"id\":\"opt_trunk\",\"title\":\"Багажник\",\"type\":\"CAR_CONTROL\",\"actionKey\":\"trunk_door\",\"iconResName\":\"ic_launcher_trunk\",\"spanX\":1,\"spanY\":2,\"col\":2,\"row\":8},{\"id\":\"opt_rear_fog\",\"title\":\"Задний ПТФ\",\"type\":\"CAR_CONTROL\",\"actionKey\":\"rear_fog\",\"iconResName\":\"ic_launcher_rear_fog\",\"spanX\":1,\"spanY\":2,\"col\":3,\"row\":8},{\"id\":\"opt_esc_off\",\"title\":\"ESP Стабилизация\",\"type\":\"CAR_CONTROL\",\"actionKey\":\"esc_off\",\"iconResName\":\"ic_esp_icon\",\"spanX\":1,\"spanY\":2,\"col\":0,\"row\":10},{\"id\":\"opt_parking_radar\",\"title\":\"Парктроник\",\"type\":\"CAR_CONTROL\",\"actionKey\":\"parking_radar\",\"iconResName\":\"ic_widget_parking_radar\",\"spanX\":1,\"spanY\":2,\"col\":2,\"row\":10},{\"id\":\"opt_pass_seat_adjust\",\"title\":\"Пасс. сиденье\",\"type\":\"CAR_CONTROL\",\"actionKey\":\"passenger_seat_adjust\",\"iconResName\":\"ic_seat_memory_btn\",\"spanX\":1,\"spanY\":2,\"col\":3,\"row\":6},{\"id\":\"opt_windows\",\"title\":\"Окна\",\"type\":\"CAR_CONTROL\",\"actionKey\":\"windows\",\"iconResName\":\"ic_widget_side_window\",\"spanX\":1,\"spanY\":2,\"col\":3,\"row\":10},{\"id\":\"opt_hdc\",\"title\":\"Спуск с горы HDC\",\"type\":\"CAR_CONTROL\",\"actionKey\":\"hdc\",\"iconResName\":\"ic_launcher_hdc\",\"spanX\":1,\"spanY\":2,\"col\":1,\"row\":10},{\"id\":\"opt_dcl_log\",\"title\":\"Запись лога (5 мин)\",\"type\":\"SYSTEM_TOGGLE\",\"actionKey\":\"dcl_log\",\"iconResName\":\"menu_icon_log\",\"spanX\":2,\"spanY\":2,\"col\":2,\"row\":4},{\"id\":\"opt_avm_camera\",\"title\":\"Камеры 360\",\"type\":\"CAR_CONTROL\",\"actionKey\":\"avm_camera\",\"iconResName\":\"ic_launcher_avm\",\"spanX\":2,\"spanY\":2,\"col\":0,\"row\":4}]"

    val DEFAULT_TILES = listOf(
        TopShadeTileSpec("brightness", "Яркость", TopShadeTileType.SYSTEM_TOGGLE, "brightness", null, 4, 2, 0, 0),
        TopShadeTileSpec("vol_media", "Громкость Медиа", TopShadeTileType.SYSTEM_TOGGLE, "vol_media", null, 4, 2, 0, 2),
        TopShadeTileSpec("vol_phone", "Громкость Звонков", TopShadeTileType.SYSTEM_TOGGLE, "vol_phone", null, 4, 2, 4, 2),
        TopShadeTileSpec("vol_navi", "Громкость Навигации", TopShadeTileType.SYSTEM_TOGGLE, "vol_navi", null, 4, 2, 4, 0),
        TopShadeTileSpec("opt_mirror_fold", "Сложение зеркал", TopShadeTileType.CAR_CONTROL, "mirror_fold", "ic_widget_mirror_fold", 1, 2, 0, 8),
        TopShadeTileSpec("opt_seat_memory_1", "Память M1", TopShadeTileType.CAR_CONTROL, "seat_memory_1", "ic_seat_memory_drv1", 1, 2, 0, 6),
        TopShadeTileSpec("opt_seat_memory_2", "Память M2", TopShadeTileType.CAR_CONTROL, "seat_memory_2", "ic_seat_memory_drv2", 1, 2, 1, 6),
        TopShadeTileSpec("opt_seat_adjust", "Настройка сиденья", TopShadeTileType.CAR_CONTROL, "seat_adjust", "ic_seat_memory_btn", 1, 2, 2, 6),
        TopShadeTileSpec("opt_wiper_maintenance", "Сервис дворников", TopShadeTileType.CAR_CONTROL, "wiper_maintenance", "ic_wiper", 1, 2, 1, 8),
        TopShadeTileSpec("opt_trunk", "Багажник", TopShadeTileType.CAR_CONTROL, "trunk_door", "ic_launcher_trunk", 1, 2, 2, 8),
        TopShadeTileSpec("opt_rear_fog", "Задний ПТФ", TopShadeTileType.CAR_CONTROL, "rear_fog", "ic_launcher_rear_fog", 1, 2, 3, 8),
        TopShadeTileSpec("opt_esc_off", "ESP Стабилизация", TopShadeTileType.CAR_CONTROL, "esc_off", "ic_esp_icon", 1, 2, 0, 10),
        TopShadeTileSpec("opt_parking_radar", "Парктроник", TopShadeTileType.CAR_CONTROL, "parking_radar", "ic_widget_parking_radar", 1, 2, 2, 10),
        TopShadeTileSpec("opt_pass_seat_adjust", "Пасс. сиденье", TopShadeTileType.CAR_CONTROL, "passenger_seat_adjust", "ic_seat_memory_btn", 1, 2, 3, 6),
        TopShadeTileSpec("opt_windows", "Окна", TopShadeTileType.CAR_CONTROL, "windows", "ic_widget_side_window", 1, 2, 3, 10),
        TopShadeTileSpec("opt_hdc", "Спуск с горы HDC", TopShadeTileType.CAR_CONTROL, "hdc", "ic_launcher_hdc", 1, 2, 1, 10),
        TopShadeTileSpec("opt_dcl_log", "Запись лога (5 мин)", TopShadeTileType.SYSTEM_TOGGLE, "dcl_log", "menu_icon_log", 2, 2, 2, 4),
        TopShadeTileSpec("opt_avm_camera", "Камеры 360", TopShadeTileType.CAR_CONTROL, "avm_camera", "ic_launcher_avm", 2, 2, 0, 4),
    )

    fun getTiles(context: Context): List<TopShadeTileSpec> {
        val jsonStr = prefs(context).getString(KEY_TILES_JSON, null)

        val loaded = if (jsonStr.isNull_or_blank()) {
            DEFAULT_TILES
        } else {
            try {
                val jsonArray = JSONArray(jsonStr)
                val list = mutableListOf<TopShadeTileSpec>()
                for (i in 0 until jsonArray.length()) {
                    val obj = jsonArray.getJSONObject(i)
                    val typeStr = obj.optString("type", TopShadeTileType.CAR_CONTROL.name)
                    val type = runCatching { TopShadeTileType.valueOf(typeStr) }.getOrDefault(TopShadeTileType.CAR_CONTROL)

                    val rawActionKey = obj.getString("actionKey")
                    val actionKey = if (rawActionKey == "volume") "vol_media" else rawActionKey

                    list.add(
                        TopShadeTileSpec(
                            id = obj.getString("id"),
                            title = obj.getString("title"),
                            type = type,
                            actionKey = actionKey,
                            iconResName = obj.optString("iconResName", "").takeIf { it.isNotBlank() },
                            spanX = obj.optInt("spanX", 1),
                            spanY = obj.optInt("spanY", 1),
                            col = obj.optInt("col", -1),
                            row = obj.optInt("row", -1),
                        )
                    )
                }
                if (list.isEmpty()) DEFAULT_TILES else list
            } catch (e: Exception) {
                Log.e(TAG, "Failed to parse top shade tiles JSON", e)
                DEFAULT_TILES
            }
        }
        return ensureValidGridCoordinates(loaded, GRID_COLS, GRID_ROWS).map { tile ->
            when {
                tile.type == TopShadeTileType.CUSTOM_WIDGET -> {
                    val widgetId = LauncherCustomWidgetStore.widgetIdFromTopShadeActionKey(tile.actionKey)
                    val widgetName = widgetId?.let { LauncherCustomWidgetStore.getWidget(context, it)?.name }
                    tile.copy(title = widgetName ?: tile.title)
                }
                destinationPresetIdFromActionKey(tile.actionKey) != null -> {
                    val presetId = destinationPresetIdFromActionKey(tile.actionKey)
                    val presetTitle = presetId?.let { LauncherDestinationPresetStore.getPreset(context, it)?.title }
                    tile.copy(title = presetTitle ?: tile.title)
                }
                phonePresetIdFromActionKey(tile.actionKey) != null -> {
                    val presetId = phonePresetIdFromActionKey(tile.actionKey)
                    val presetName = presetId?.let { LauncherPhonePresetStore.getPreset(context, it)?.name }
                    tile.copy(title = presetName ?: tile.title)
                }
                else -> {
                    tile.copy(title = tile.localizedTitle(context))
                }
            }
        }
    }

    fun removeActionKeyReferences(context: Context, actionKey: String) {
        if (actionKey.isBlank()) return
        val current = getTiles(context)
        val filtered = current.filterNot { it.actionKey == actionKey }
        if (filtered.size != current.size) {
            setTiles(context, filtered)
        }
    }

    fun setTiles(context: Context, tiles: List<TopShadeTileSpec>) {
        try {
            val jsonArray = JSONArray()
            for (tile in tiles) {
                val obj = JSONObject().apply {
                    put("id", tile.id)
                    put("title", tile.title)
                    put("type", tile.type.name)
                    put("actionKey", tile.actionKey)
                    put("iconResName", tile.iconResName ?: "")
                    put("spanX", tile.spanX)
                    put("spanY", tile.spanY)
                    put("col", tile.col)
                    put("row", tile.row)
                }
                jsonArray.put(obj)
            }
            prefs(context).edit().putString(KEY_TILES_JSON, jsonArray.toString()).apply()
            tilesRevision.value++
        } catch (e: Exception) {
            Log.e(TAG, "Failed to save top shade tiles JSON", e)
        }
    }

    fun addCustomWidget(context: Context, spec: CustomWidgetSpec): Boolean {
        if (!spec.supportsTopShade()) return false
        val numCols = getGridCols(context)
        val numRows = getGridRows(context)
        val current = getTiles(context)
        val desiredX = spec.defaultSpanX.coerceIn(1, numCols)
        val desiredY = spec.defaultSpanY.coerceIn(1, numRows)
        val area = findFirstAvailableTopShadeCell(current, desiredX, desiredY, numCols, numRows)
            ?: findFirstAvailableTopShadeCell(current, 2.coerceAtMost(numCols), 2.coerceAtMost(numRows), numCols, numRows)
            ?: findFirstAvailableTopShadeCell(current, 1, 1, numCols, numRows)
            ?: return false
        val (placedSpanX, placedSpanY) = if (
            findFirstAvailableTopShadeCell(current, desiredX, desiredY, numCols, numRows) == area
        ) {
            desiredX to desiredY
        } else if (
            findFirstAvailableTopShadeCell(current, 2.coerceAtMost(numCols), 2.coerceAtMost(numRows), numCols, numRows) == area
        ) {
            2.coerceAtMost(numCols) to 2.coerceAtMost(numRows)
        } else {
            1 to 1
        }
        val newTile = TopShadeTileSpec(
            id = "cw_${spec.id}_${System.currentTimeMillis()}",
            title = spec.name,
            type = TopShadeTileType.CUSTOM_WIDGET,
            actionKey = LauncherCustomWidgetStore.topShadeActionKeyForWidget(spec.id),
            spanX = placedSpanX,
            spanY = placedSpanY,
            col = area.first,
            row = area.second,
        )
        setTiles(context, current + newTile)
        return true
    }

    fun resetToDefault(context: Context) {
        prefs(context).edit()
            .remove(KEY_TILES_JSON)
            .remove(KEY_FONT_SCALE_OFFSET)
            .remove(KEY_ICON_SCALE_OFFSET)
            .remove(KEY_GRID_COLS)
            .remove(KEY_GRID_ROWS)
            .apply()
        tilesRevision.value++
        appearanceRevision.value++
    }

    internal fun ensureValidGridCoordinates(
        tiles: List<TopShadeTileSpec>,
        numCols: Int,
        numRows: Int,
    ): List<TopShadeTileSpec> {
        var currentRow = 0
        var currentCol = 0

        return tiles.map { tile ->
            val clampedSpanX = tile.spanX.coerceAtLeast(1)
            val clampedSpanY = tile.spanY.coerceAtLeast(1)

            if (tile.col >= 0 && tile.row >= 0 &&
                tile.col + clampedSpanX <= numCols &&
                tile.row + clampedSpanY <= numRows
            ) {
                tile.copy(spanX = clampedSpanX, spanY = clampedSpanY)
            } else {
                if (currentCol + clampedSpanX > numCols) {
                    currentCol = 0
                    currentRow++
                }
                val assignedRow = currentRow.coerceAtMost((numRows - clampedSpanY).coerceAtLeast(0))
                val assignedCol = currentCol.coerceAtMost((numCols - clampedSpanX).coerceAtLeast(0))
                val assigned = tile.copy(col = assignedCol, row = assignedRow, spanX = clampedSpanX, spanY = clampedSpanY)
                currentCol += clampedSpanX
                if (currentCol >= numCols) {
                    currentCol = 0
                    currentRow++
                }
                assigned
            }
        }
    }

    private fun String?.isNull_or_blank(): Boolean = this == null || this.trim().isEmpty()
}

internal fun findFirstAvailableTopShadeCell(
    tiles: List<TopShadeTileSpec>,
    spanX: Int,
    spanY: Int,
    numCols: Int,
    numRows: Int,
): Pair<Int, Int>? {
    if (spanX < 1 || spanY < 1 || spanX > numCols || spanY > numRows) return null
    for (r in 0..(numRows - spanY)) {
        for (c in 0..(numCols - spanX)) {
            val collides = tiles.any { tile ->
                val tx = tile.col
                val ty = tile.row
                if (tx < 0 || ty < 0) return@any false
                c < tx + tile.spanX &&
                    c + spanX > tx &&
                    r < ty + tile.spanY &&
                    r + spanY > ty
            }
            if (!collides) return c to r
        }
    }
    return null
}

internal fun resizeTopShadeTile(
    tiles: List<TopShadeTileSpec>,
    tileId: String,
    newSpanX: Int,
    newSpanY: Int,
    numCols: Int,
    numRows: Int,
): List<TopShadeTileSpec> {
    val target = tiles.firstOrNull { it.id == tileId } ?: return tiles
    val col = target.col.coerceAtLeast(0)
    val row = target.row.coerceAtLeast(0)
    val sx = newSpanX.coerceIn(1, (numCols - col).coerceAtLeast(1))
    val sy = newSpanY.coerceIn(1, (numRows - row).coerceAtLeast(1))
    if (sx == target.spanX && sy == target.spanY) return tiles
    return tiles.map { tile ->
        if (tile.id == tileId) tile.copy(spanX = sx, spanY = sy) else tile
    }
}
