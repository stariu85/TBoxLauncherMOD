package vad.dashing.tbox.ui.launcher

import androidx.annotation.StringRes
import vad.dashing.tbox.R
import vad.dashing.tbox.mbcan.MbCanSignal
import kotlin.math.roundToInt

internal const val APP_WIDGET_SCALE_MIN = 0.70f
internal const val APP_WIDGET_SCALE_MAX = 2.00f
internal const val APP_WIDGET_SCALE_STEP = 0.05f
internal const val APP_WIDGET_DPI_AUTO = 0
internal const val APP_WIDGET_DPI_MIN = 120
internal const val APP_WIDGET_DPI_MAX = 480
internal const val APP_WIDGET_DPI_STEP = 20
internal val APP_WIDGET_DPI_PRESETS = listOf(APP_WIDGET_DPI_AUTO, 160, 200, 240, 280, 320, 400, 480)

internal const val BUILTIN_MEDIA_PLAYER_WIDGET_ID = "builtin_media_player"
internal const val BUILTIN_TRIP_TRACK_WIDGET_ID = "builtin_trip_track"
internal const val BUILTIN_VEHICLE_STATUS_WIDGET_ID = "builtin_vehicle_status"
internal const val BUILTIN_ODOMETER_WIDGET_ID = "builtin_odometer"
internal const val BUILTIN_FUEL_WIDGET_ID = "builtin_fuel"
internal const val BUILTIN_TEMPERATURE_WIDGET_ID = "builtin_temperature"
internal const val BUILTIN_SETTINGS_WIDGET_ID = "builtin_settings"
internal val STANDARD_DESKTOP_BUILTIN_WIDGET_IDS: Set<String> = setOf(
    BUILTIN_VEHICLE_STATUS_WIDGET_ID,
    BUILTIN_ODOMETER_WIDGET_ID,
    BUILTIN_FUEL_WIDGET_ID,
    BUILTIN_TEMPERATURE_WIDGET_ID,
    BUILTIN_SETTINGS_WIDGET_ID,
)
internal const val MEDIA_PLAYER_WIDGET_SCALE_MIN = 1.0f
internal const val MEDIA_PLAYER_WIDGET_SCALE_MAX = 2.0f
internal const val STANDARD_WIDGET_TEXT_SCALE_MIN = 0.60f
internal const val STANDARD_WIDGET_TEXT_SCALE_MAX = 2.00f
internal const val STANDARD_WIDGET_TEXT_SCALE_DEFAULT = 1.00f

internal enum class CustomWidgetKind {
    TELEMETRY,
    CONTROLS,
    HYBRID,
    LIST,
    APP_WIDGET,
    MEDIA_PLAYER,
    TRIP_TRACK,
    CAMD_CAMERA,
    VEHICLE_STATUS,
    ODOMETER,
    FUEL,
    TEMPERATURE,
    SETTINGS,
}

internal fun CustomWidgetKind.isStandardDesktopBuiltIn(): Boolean =
    this == CustomWidgetKind.VEHICLE_STATUS ||
        this == CustomWidgetKind.ODOMETER ||
        this == CustomWidgetKind.FUEL ||
        this == CustomWidgetKind.TEMPERATURE ||
        this == CustomWidgetKind.SETTINGS

internal enum class WidgetResizeAxis {
    HORIZONTAL,
    VERTICAL,
    BOTH,
}

internal data class CustomWidgetSizeConstraint(
    val allowedSizes: List<Pair<Int, Int>>? = null,
    val minSpanX: Int = 1,
    val maxSpanX: Int = GRID_COLUMNS_MAX,
    val minSpanY: Int = 1,
    val maxSpanY: Int = GRID_ROWS_MAX,
) {
    fun canResizeHorizontal(): Boolean {
        val list = allowedSizes
        return if (list != null) {
            list.map { it.first }.distinct().size > 1
        } else {
            maxSpanX > minSpanX
        }
    }

    fun canResizeVertical(): Boolean {
        val list = allowedSizes
        return if (list != null) {
            list.map { it.second }.distinct().size > 1
        } else {
            maxSpanY > minSpanY
        }
    }

    fun isAllowed(spanX: Int, spanY: Int): Boolean {
        val list = allowedSizes
        return if (list != null) {
            (spanX to spanY) in list
        } else {
            spanX in minSpanX..maxSpanX && spanY in minSpanY..maxSpanY
        }
    }
}

internal enum class CustomWidgetBlockType {
    METRIC,
    ACTION,
    TPMS_QUAD,
    CLOCK_DATE,
    MACRO,
}

/**
 * Блоки, которые можно добавлять в виджет-список: только данные, без кнопок и макросов.
 */
internal fun CustomWidgetBlockType.isAllowedInListWidget(): Boolean =
    this == CustomWidgetBlockType.METRIC || this == CustomWidgetBlockType.CLOCK_DATE

/**
 * Делит блоки списка на колонки сверху вниз, по возможности равномерно.
 * Количество колонок ограничено числом блоков, чтобы не рисовать пустые колонки.
 */
internal fun distributeListWidgetBlocks(
    blocks: List<CustomWidgetBlockSpec>,
    columns: Int,
): List<List<CustomWidgetBlockSpec>> {
    if (blocks.isEmpty()) return emptyList()
    val columnCount = columns.coerceIn(1, blocks.size)
    val baseSize = blocks.size / columnCount
    val extra = blocks.size % columnCount
    var offset = 0
    return buildList {
        repeat(columnCount) { columnIndex ->
            val size = baseSize + if (columnIndex < extra) 1 else 0
            add(blocks.subList(offset, offset + size))
            offset += size
        }
    }
}

internal enum class CustomWidgetBlockStyle {
    AUTO,
    COMPACT,
    VALUE_LARGE,
    PROGRESS,
    PILL_BUTTON,
    SLIDER,
}

internal enum class CustomWidgetBgMode {
    THEME_GLASS,
    DARK_SOLID,
    TRANSPARENT,
    ACCENT_TINT,
}

internal enum class CustomWidgetMetricCategory(@param:StringRes val titleRes: Int) {
    TRIP_AUTO(R.string.widget_metric_cat_trip_auto),
    TRIP_MANUAL_TOTAL(R.string.widget_metric_cat_trip_b_total),
    DYNAMICS(R.string.widget_metric_cat_dynamics),
    FUEL(R.string.widget_metric_cat_fuel),
    TEMPS_CLIMATE(R.string.widget_metric_cat_temps_climate),
    TIRES_SYSTEM(R.string.widget_metric_cat_tires_system),
    TRIP_REPORT(R.string.widget_metric_cat_trip_report),
}

internal enum class TripReportResetMode {
    MANUAL,
    END_OF_DAY,
    END_OF_MONTH,
}

internal data class CustomWidgetBlockSpec(
    val id: String,
    val type: CustomWidgetBlockType,
    val key: String,
    val customLabel: String = "",
    val colSpan: Int = 1,
    val style: CustomWidgetBlockStyle = CustomWidgetBlockStyle.AUTO,
    val macroActions: List<String> = emptyList(),
)

internal data class CustomWidgetSpec(
    val id: String,
    val name: String,
    val kind: CustomWidgetKind,
    val defaultSpanX: Int = 2,
    val defaultSpanY: Int = 2,
    val internalCols: Int = 2,
    val internalRows: Int = 2,
    val showHeader: Boolean = true,
    val bgMode: CustomWidgetBgMode = CustomWidgetBgMode.THEME_GLASS,
    /** Legacy per-widget radius kept for data compatibility; rendering uses the interface radius. */
    val cornerRadiusDp: Int = 18,
    val paddingDp: Int = 8,
    val fontScale: Float = 1.0f,
    val iconScale: Float = 1.0f,
    val showBorder: Boolean = true,
    val blocks: List<CustomWidgetBlockSpec> = emptyList(),
    val appWidgetId: Int = -1,
    val appWidgetProviderPackage: String = "",
    val appWidgetProviderClass: String = "",
    val appWidgetScale: Float = 1.0f,
    val appWidgetDpi: Int = APP_WIDGET_DPI_AUTO,
    val tripReportResetMode: TripReportResetMode = TripReportResetMode.MANUAL,
    val saveTrackOnTripEnd: Boolean = false,
    val camdPreset: String = "",
    val camdShowVideoButton: Boolean = false,
    val camdShowPhotoButton: Boolean = false,
    val camdVideoDurationMinutes: Int = vad.dashing.tbox.camd.CAMD_WIDGET_DEFAULT_VIDEO_DURATION_MIN,
    val createdAtMs: Long = 0L,
    val updatedAtMs: Long = 0L,
) {
    fun supportsTopShade(): Boolean = kind != CustomWidgetKind.APP_WIDGET

    fun isBuiltIn(): Boolean =
        kind == CustomWidgetKind.MEDIA_PLAYER ||
            kind == CustomWidgetKind.TRIP_TRACK ||
            kind.isStandardDesktopBuiltIn() ||
            id == BUILTIN_MEDIA_PLAYER_WIDGET_ID ||
            id == BUILTIN_TRIP_TRACK_WIDGET_ID ||
            id in STANDARD_DESKTOP_BUILTIN_WIDGET_IDS

    fun isEditable(): Boolean = true

    fun isDeletable(): Boolean = !isBuiltIn()

    fun isDuplicatable(): Boolean = kind != CustomWidgetKind.APP_WIDGET && !isBuiltIn()

    fun sizeConstraint(): CustomWidgetSizeConstraint = when (kind) {
        CustomWidgetKind.VEHICLE_STATUS -> CustomWidgetSizeConstraint(
            allowedSizes = listOf(1 to 1, 2 to 1),
            minSpanX = 1,
            maxSpanX = 2,
            minSpanY = 1,
            maxSpanY = 1,
        )
        CustomWidgetKind.ODOMETER,
        CustomWidgetKind.FUEL,
        CustomWidgetKind.TEMPERATURE,
        -> CustomWidgetSizeConstraint(
            allowedSizes = null,
            minSpanX = 2,
            maxSpanX = 6,
            minSpanY = 1,
            maxSpanY = 1,
        )
        CustomWidgetKind.SETTINGS -> CustomWidgetSizeConstraint()
        else -> CustomWidgetSizeConstraint()
    }

    fun previewSpanPresets(): List<Pair<Int, Int>> = when (kind) {
        CustomWidgetKind.VEHICLE_STATUS -> listOf(1 to 1, 2 to 1)
        CustomWidgetKind.ODOMETER,
        CustomWidgetKind.FUEL,
        CustomWidgetKind.TEMPERATURE,
        -> listOf(2 to 1, 3 to 1, 4 to 1)
        CustomWidgetKind.SETTINGS -> listOf(1 to 1, 2 to 1, 3 to 1, 4 to 1, 2 to 2, 3 to 3)
        else -> listOf(1 to 1, 2 to 1, 2 to 2, 3 to 2, 4 to 2, 4 to 3, 4 to 4)
    }
}

internal fun resolveCornerSafeHorizontalPaddingDp(
    cornerRadiusDp: Float,
    baseHorizontalPaddingDp: Float,
    verticalPaddingDp: Float,
    maxHeightDp: Float? = null,
): Float {
    val clampedRadius = if (maxHeightDp != null && maxHeightDp > 0f) {
        cornerRadiusDp.coerceIn(0f, maxHeightDp / 2f)
    } else {
        cornerRadiusDp.coerceAtLeast(0f)
    }
    if (clampedRadius <= verticalPaddingDp) {
        return baseHorizontalPaddingDp
    }
    val dy = clampedRadius - verticalPaddingDp
    val cornerInset = clampedRadius - kotlin.math.sqrt(
        (clampedRadius * clampedRadius - dy * dy).coerceAtLeast(0f),
    )
    return maxOf(baseHorizontalPaddingDp, cornerInset + 4f)
}

internal fun resolveConstrainedWidgetResizeSpan(
    spec: CustomWidgetSpec?,
    currentSpanX: Int,
    currentSpanY: Int,
    desiredSpanX: Int,
    desiredSpanY: Int,
    maxAvailableSpanX: Int,
    maxAvailableSpanY: Int,
    axis: WidgetResizeAxis,
): Pair<Int, Int> {
    val safeMaxX = maxAvailableSpanX.coerceAtLeast(1)
    val safeMaxY = maxAvailableSpanY.coerceAtLeast(1)
    val constraint = spec?.sizeConstraint() ?: CustomWidgetSizeConstraint()
    val allowed = constraint.allowedSizes
    if (allowed != null) {
        val candidates = allowed.filter { (sx, sy) -> sx <= safeMaxX && sy <= safeMaxY }
        if (candidates.isEmpty()) return currentSpanX.coerceAtMost(safeMaxX) to currentSpanY.coerceAtMost(safeMaxY)
        val clampedDesiredX = desiredSpanX.coerceIn(constraint.minSpanX, safeMaxX)
        val clampedDesiredY = desiredSpanY.coerceIn(constraint.minSpanY, safeMaxY)
        return when (axis) {
            WidgetResizeAxis.HORIZONTAL -> {
                val band = if (currentSpanY == 1) {
                    candidates.filter { it.second == 1 }.ifEmpty { candidates }
                } else {
                    candidates.filter { it.second >= 2 }.ifEmpty { candidates }
                }
                band.minWith(
                    compareBy<Pair<Int, Int>>(
                        { kotlin.math.abs(it.first - clampedDesiredX) },
                        { kotlin.math.abs(it.second - currentSpanY) },
                    ),
                )
            }
            WidgetResizeAxis.VERTICAL -> {
                candidates.minWith(
                    compareBy<Pair<Int, Int>>(
                        { kotlin.math.abs(it.second - clampedDesiredY) },
                        { kotlin.math.abs(it.first - currentSpanX) },
                    ),
                )
            }
            WidgetResizeAxis.BOTH -> {
                candidates.minWith(
                    compareBy<Pair<Int, Int>>(
                        {
                            val dx = it.first - clampedDesiredX
                            val dy = it.second - clampedDesiredY
                            dx * dx + dy * dy
                        },
                        { kotlin.math.abs(it.second - clampedDesiredY) },
                    ),
                )
            }
        }
    }

    val effectiveMaxX = minOf(constraint.maxSpanX, safeMaxX)
    val effectiveMaxY = minOf(constraint.maxSpanY, safeMaxY)
    val effectiveMinX = minOf(constraint.minSpanX, effectiveMaxX)
    val effectiveMinY = minOf(constraint.minSpanY, effectiveMaxY)
    val nextX = when (axis) {
        WidgetResizeAxis.VERTICAL -> currentSpanX.coerceIn(effectiveMinX, effectiveMaxX)
        else -> desiredSpanX.coerceIn(effectiveMinX, effectiveMaxX)
    }
    val nextY = when (axis) {
        WidgetResizeAxis.HORIZONTAL -> currentSpanY.coerceIn(effectiveMinY, effectiveMaxY)
        else -> desiredSpanY.coerceIn(effectiveMinY, effectiveMaxY)
    }
    return nextX to nextY
}

internal fun clampMediaPlayerWidgetScale(scale: Float): Float {
    val finite = if (scale.isFinite()) scale else MEDIA_PLAYER_WIDGET_SCALE_MIN
    val clamped = finite.coerceIn(MEDIA_PLAYER_WIDGET_SCALE_MIN, MEDIA_PLAYER_WIDGET_SCALE_MAX)
    return (clamped * 100f).roundToInt() / 100f
}

internal fun clampStandardWidgetTextScale(scale: Float): Float {
    val finite = if (scale.isFinite()) scale else STANDARD_WIDGET_TEXT_SCALE_DEFAULT
    val clamped = finite.coerceIn(STANDARD_WIDGET_TEXT_SCALE_MIN, STANDARD_WIDGET_TEXT_SCALE_MAX)
    return (clamped * 100f).roundToInt() / 100f
}

internal fun mediaPlayerPercentToScale(percent: Int): Float =
    clampMediaPlayerWidgetScale(1.0f + percent.coerceIn(0, 100) / 100f)

internal fun mediaPlayerScaleToPercent(scale: Float): Int =
    ((clampMediaPlayerWidgetScale(scale) - 1.0f) * 100f).roundToInt().coerceIn(0, 100)

internal fun buildBuiltinMediaPlayerWidgetSpec(
    localizedName: String,
    textScale: Float = MEDIA_PLAYER_WIDGET_SCALE_MIN,
    controlsScale: Float = MEDIA_PLAYER_WIDGET_SCALE_MIN,
): CustomWidgetSpec =
    CustomWidgetSpec(
        id = BUILTIN_MEDIA_PLAYER_WIDGET_ID,
        name = localizedName,
        kind = CustomWidgetKind.MEDIA_PLAYER,
        defaultSpanX = 3,
        defaultSpanY = 2,
        internalCols = 1,
        internalRows = 1,
        showHeader = false,
        bgMode = CustomWidgetBgMode.THEME_GLASS,
        cornerRadiusDp = 16,
        paddingDp = 8,
        fontScale = clampMediaPlayerWidgetScale(textScale),
        iconScale = clampMediaPlayerWidgetScale(controlsScale),
        showBorder = true,
    )

internal fun buildBuiltinVehicleStatusWidgetSpec(
    localizedName: String,
    textScale: Float = STANDARD_WIDGET_TEXT_SCALE_DEFAULT,
): CustomWidgetSpec =
    CustomWidgetSpec(
        id = BUILTIN_VEHICLE_STATUS_WIDGET_ID,
        name = localizedName,
        kind = CustomWidgetKind.VEHICLE_STATUS,
        defaultSpanX = 1,
        defaultSpanY = 1,
        internalCols = 1,
        internalRows = 1,
        showHeader = false,
        bgMode = CustomWidgetBgMode.THEME_GLASS,
        cornerRadiusDp = 16,
        paddingDp = 8,
        fontScale = clampStandardWidgetTextScale(textScale),
        iconScale = 1.0f,
        showBorder = true,
    )

internal fun buildBuiltinOdometerWidgetSpec(
    localizedName: String,
    textScale: Float = STANDARD_WIDGET_TEXT_SCALE_DEFAULT,
): CustomWidgetSpec =
    CustomWidgetSpec(
        id = BUILTIN_ODOMETER_WIDGET_ID,
        name = localizedName,
        kind = CustomWidgetKind.ODOMETER,
        defaultSpanX = 3,
        defaultSpanY = 1,
        internalCols = 1,
        internalRows = 1,
        showHeader = false,
        bgMode = CustomWidgetBgMode.THEME_GLASS,
        cornerRadiusDp = 16,
        paddingDp = 8,
        fontScale = clampStandardWidgetTextScale(textScale),
        iconScale = 1.0f,
        showBorder = true,
    )

internal fun buildBuiltinFuelWidgetSpec(
    localizedName: String,
    textScale: Float = STANDARD_WIDGET_TEXT_SCALE_DEFAULT,
): CustomWidgetSpec =
    CustomWidgetSpec(
        id = BUILTIN_FUEL_WIDGET_ID,
        name = localizedName,
        kind = CustomWidgetKind.FUEL,
        defaultSpanX = 3,
        defaultSpanY = 1,
        internalCols = 1,
        internalRows = 1,
        showHeader = false,
        bgMode = CustomWidgetBgMode.THEME_GLASS,
        cornerRadiusDp = 16,
        paddingDp = 8,
        fontScale = clampStandardWidgetTextScale(textScale),
        iconScale = 1.0f,
        showBorder = true,
    )

internal fun buildBuiltinTemperatureWidgetSpec(
    localizedName: String,
    textScale: Float = STANDARD_WIDGET_TEXT_SCALE_DEFAULT,
): CustomWidgetSpec =
    CustomWidgetSpec(
        id = BUILTIN_TEMPERATURE_WIDGET_ID,
        name = localizedName,
        kind = CustomWidgetKind.TEMPERATURE,
        defaultSpanX = 3,
        defaultSpanY = 1,
        internalCols = 1,
        internalRows = 1,
        showHeader = false,
        bgMode = CustomWidgetBgMode.THEME_GLASS,
        cornerRadiusDp = 16,
        paddingDp = 8,
        fontScale = clampStandardWidgetTextScale(textScale),
        iconScale = 1.0f,
        showBorder = true,
    )

internal fun buildBuiltinSettingsWidgetSpec(
    localizedName: String,
    textScale: Float = STANDARD_WIDGET_TEXT_SCALE_DEFAULT,
): CustomWidgetSpec =
    CustomWidgetSpec(
        id = BUILTIN_SETTINGS_WIDGET_ID,
        name = localizedName,
        kind = CustomWidgetKind.SETTINGS,
        defaultSpanX = 3,
        defaultSpanY = 1,
        internalCols = 1,
        internalRows = 1,
        showHeader = false,
        bgMode = CustomWidgetBgMode.THEME_GLASS,
        cornerRadiusDp = 16,
        paddingDp = 8,
        fontScale = clampStandardWidgetTextScale(textScale),
        iconScale = 1.0f,
        showBorder = true,
    )

internal fun buildBuiltinTripTrackWidgetSpec(
    localizedName: String,
    saveTrackOnTripEnd: Boolean = false,
): CustomWidgetSpec =
    CustomWidgetSpec(
        id = BUILTIN_TRIP_TRACK_WIDGET_ID,
        name = localizedName,
        kind = CustomWidgetKind.TRIP_TRACK,
        defaultSpanX = 3,
        defaultSpanY = 2,
        internalCols = 1,
        internalRows = 1,
        showHeader = false,
        bgMode = CustomWidgetBgMode.THEME_GLASS,
        cornerRadiusDp = 16,
        paddingDp = 8,
        fontScale = 1.0f,
        iconScale = 1.0f,
        showBorder = true,
        saveTrackOnTripEnd = saveTrackOnTripEnd,
    )

internal data class CustomWidgetMetricDef(
    val key: String,
    val category: CustomWidgetMetricCategory,
    @param:StringRes val titleRes: Int,
    @param:StringRes val shortLabelRes: Int = titleRes,
    val supportsProgress: Boolean = false,
    val resetActionKey: String? = null,
    val requiredCanSignals: Set<MbCanSignal> = emptySet(),
)

internal object CustomWidgetMetricCatalog {
    val metrics: List<CustomWidgetMetricDef> = listOf(
        // 1. Auto Trip
        CustomWidgetMetricDef("trip_auto_distance", CustomWidgetMetricCategory.TRIP_AUTO, R.string.widget_metric_trip_auto_distance, resetActionKey = "reset_trip_auto"),
        CustomWidgetMetricDef("trip_auto_duration", CustomWidgetMetricCategory.TRIP_AUTO, R.string.widget_metric_trip_auto_duration, resetActionKey = "reset_trip_auto"),
        CustomWidgetMetricDef("trip_auto_moving_time", CustomWidgetMetricCategory.TRIP_AUTO, R.string.widget_metric_trip_auto_moving_time),
        CustomWidgetMetricDef("trip_auto_idle_time", CustomWidgetMetricCategory.TRIP_AUTO, R.string.widget_metric_trip_auto_idle_time),
        CustomWidgetMetricDef("trip_auto_avg_speed", CustomWidgetMetricCategory.TRIP_AUTO, R.string.widget_metric_trip_auto_avg_speed),
        CustomWidgetMetricDef("trip_auto_moving_avg_speed", CustomWidgetMetricCategory.TRIP_AUTO, R.string.widget_metric_trip_auto_moving_avg_speed),
        CustomWidgetMetricDef("trip_auto_max_speed", CustomWidgetMetricCategory.TRIP_AUTO, R.string.widget_metric_trip_auto_max_speed),
        CustomWidgetMetricDef("trip_auto_avg_fuel", CustomWidgetMetricCategory.TRIP_AUTO, R.string.widget_metric_trip_auto_avg_fuel, supportsProgress = true),
        CustomWidgetMetricDef("trip_auto_fuel_consumed", CustomWidgetMetricCategory.TRIP_AUTO, R.string.widget_metric_trip_auto_fuel_consumed),
        CustomWidgetMetricDef("trip_auto_idle_fuel", CustomWidgetMetricCategory.TRIP_AUTO, R.string.widget_metric_trip_auto_idle_fuel),
        CustomWidgetMetricDef("trip_auto_cost", CustomWidgetMetricCategory.TRIP_AUTO, R.string.widget_metric_trip_auto_cost),
        CustomWidgetMetricDef("trip_auto_motor_hours", CustomWidgetMetricCategory.TRIP_AUTO, R.string.widget_metric_trip_auto_motor_hours),
        CustomWidgetMetricDef("trip_auto_max_rpm", CustomWidgetMetricCategory.TRIP_AUTO, R.string.widget_metric_trip_auto_max_rpm),
        CustomWidgetMetricDef("trip_auto_max_engine_temp", CustomWidgetMetricCategory.TRIP_AUTO, R.string.widget_metric_trip_auto_max_engine_temp),
        CustomWidgetMetricDef("trip_auto_max_gearbox_temp", CustomWidgetMetricCategory.TRIP_AUTO, R.string.widget_metric_trip_auto_max_gearbox_temp),
        CustomWidgetMetricDef("trip_auto_start_time", CustomWidgetMetricCategory.TRIP_AUTO, R.string.widget_metric_trip_auto_start_time),

        // 2. Manual Trip B & Total
        CustomWidgetMetricDef("trip_b_distance", CustomWidgetMetricCategory.TRIP_MANUAL_TOTAL, R.string.widget_metric_trip_b_distance, resetActionKey = "reset_trip_manual"),
        CustomWidgetMetricDef("trip_b_duration", CustomWidgetMetricCategory.TRIP_MANUAL_TOTAL, R.string.widget_metric_trip_b_duration, resetActionKey = "reset_trip_manual"),
        CustomWidgetMetricDef("trip_b_avg_speed", CustomWidgetMetricCategory.TRIP_MANUAL_TOTAL, R.string.widget_metric_trip_b_avg_speed),
        CustomWidgetMetricDef("trip_b_max_speed", CustomWidgetMetricCategory.TRIP_MANUAL_TOTAL, R.string.widget_metric_trip_b_max_speed),
        CustomWidgetMetricDef("trip_b_fuel_consumed", CustomWidgetMetricCategory.TRIP_MANUAL_TOTAL, R.string.widget_metric_trip_b_fuel_consumed),
        CustomWidgetMetricDef("trip_b_cost", CustomWidgetMetricCategory.TRIP_MANUAL_TOTAL, R.string.widget_metric_trip_b_cost),
        CustomWidgetMetricDef("odometer", CustomWidgetMetricCategory.TRIP_MANUAL_TOTAL, R.string.widget_metric_odometer),
        CustomWidgetMetricDef("to_maintenance", CustomWidgetMetricCategory.TRIP_MANUAL_TOTAL, R.string.widget_metric_to_maintenance, supportsProgress = true),
        CustomWidgetMetricDef("overall_avg_fuel", CustomWidgetMetricCategory.TRIP_MANUAL_TOTAL, R.string.widget_metric_overall_avg_fuel, supportsProgress = true, resetActionKey = "reset_avg_fuel"),
        CustomWidgetMetricDef("total_motor_hours", CustomWidgetMetricCategory.TRIP_MANUAL_TOTAL, R.string.widget_metric_total_motor_hours),

        // 3. Dynamics
        CustomWidgetMetricDef("speed", CustomWidgetMetricCategory.DYNAMICS, R.string.widget_metric_speed, supportsProgress = true, requiredCanSignals = setOf(MbCanSignal.CarSpeed)),
        CustomWidgetMetricDef("speed_accurate", CustomWidgetMetricCategory.DYNAMICS, R.string.widget_metric_speed_accurate, supportsProgress = true, requiredCanSignals = setOf(MbCanSignal.CarSpeed)),
        CustomWidgetMetricDef("rpm", CustomWidgetMetricCategory.DYNAMICS, R.string.widget_metric_rpm, supportsProgress = true, requiredCanSignals = setOf(MbCanSignal.EngineRpm)),
        CustomWidgetMetricDef("gear", CustomWidgetMetricCategory.DYNAMICS, R.string.widget_metric_gear),
        CustomWidgetMetricDef("drive_mode", CustomWidgetMetricCategory.DYNAMICS, R.string.widget_metric_drive_mode, requiredCanSignals = setOf(MbCanSignal.CarSettingsVehicleParams)),
        CustomWidgetMetricDef("steer_angle", CustomWidgetMetricCategory.DYNAMICS, R.string.widget_metric_steer_angle, requiredCanSignals = setOf(MbCanSignal.SteeringAngle)),
        CustomWidgetMetricDef("brake_force", CustomWidgetMetricCategory.DYNAMICS, R.string.widget_metric_brake_force, supportsProgress = true),
        CustomWidgetMetricDef("cruise_speed", CustomWidgetMetricCategory.DYNAMICS, R.string.widget_metric_cruise_speed),

        // 4. Fuel & Range
        CustomWidgetMetricDef("instant_fuel", CustomWidgetMetricCategory.FUEL, R.string.widget_metric_instant_fuel, supportsProgress = true),
        CustomWidgetMetricDef("range_km", CustomWidgetMetricCategory.FUEL, R.string.widget_metric_range_km, supportsProgress = true),
        CustomWidgetMetricDef("fuel_liters", CustomWidgetMetricCategory.FUEL, R.string.widget_metric_fuel_liters, supportsProgress = true),
        CustomWidgetMetricDef("fuel_percent", CustomWidgetMetricCategory.FUEL, R.string.widget_metric_fuel_percent, supportsProgress = true),
        CustomWidgetMetricDef("fuel_free_tank", CustomWidgetMetricCategory.FUEL, R.string.widget_metric_fuel_free_tank),

        // 5. Temps, Battery & Climate
        CustomWidgetMetricDef("battery_voltage", CustomWidgetMetricCategory.TEMPS_CLIMATE, R.string.widget_metric_battery_voltage, supportsProgress = true),
        CustomWidgetMetricDef("engine_temp", CustomWidgetMetricCategory.TEMPS_CLIMATE, R.string.widget_metric_engine_temp, supportsProgress = true, requiredCanSignals = setOf(MbCanSignal.EngineTemperature)),
        CustomWidgetMetricDef("gearbox_temp", CustomWidgetMetricCategory.TEMPS_CLIMATE, R.string.widget_metric_gearbox_temp, supportsProgress = true),
        CustomWidgetMetricDef("outside_temp", CustomWidgetMetricCategory.TEMPS_CLIMATE, R.string.widget_metric_outside_temp),
        CustomWidgetMetricDef("cabin_temp", CustomWidgetMetricCategory.TEMPS_CLIMATE, R.string.widget_metric_cabin_temp),
        CustomWidgetMetricDef("climate_driver_temp", CustomWidgetMetricCategory.TEMPS_CLIMATE, R.string.widget_metric_climate_driver_temp),
        CustomWidgetMetricDef("climate_pass_temp", CustomWidgetMetricCategory.TEMPS_CLIMATE, R.string.widget_metric_climate_pass_temp),
        CustomWidgetMetricDef("pm25_inside", CustomWidgetMetricCategory.TEMPS_CLIMATE, R.string.widget_metric_pm25_inside),
        CustomWidgetMetricDef("pm25_outside", CustomWidgetMetricCategory.TEMPS_CLIMATE, R.string.widget_metric_pm25_outside),

        // 6. Tires & System
        CustomWidgetMetricDef("tpms_fl", CustomWidgetMetricCategory.TIRES_SYSTEM, R.string.widget_metric_tpms_fl),
        CustomWidgetMetricDef("tpms_fr", CustomWidgetMetricCategory.TIRES_SYSTEM, R.string.widget_metric_tpms_fr),
        CustomWidgetMetricDef("tpms_rl", CustomWidgetMetricCategory.TIRES_SYSTEM, R.string.widget_metric_tpms_rl),
        CustomWidgetMetricDef("tpms_rr", CustomWidgetMetricCategory.TIRES_SYSTEM, R.string.widget_metric_tpms_rr),
        CustomWidgetMetricDef("tpms_max_temp", CustomWidgetMetricCategory.TIRES_SYSTEM, R.string.widget_metric_tpms_max_temp),
        CustomWidgetMetricDef("modem_signal", CustomWidgetMetricCategory.TIRES_SYSTEM, R.string.widget_metric_modem_signal),
        CustomWidgetMetricDef("gps_satellites", CustomWidgetMetricCategory.TIRES_SYSTEM, R.string.widget_metric_gps_satellites),
        CustomWidgetMetricDef("wpc_status", CustomWidgetMetricCategory.TIRES_SYSTEM, R.string.widget_metric_wpc_status, requiredCanSignals = setOf(MbCanSignal.WirelessChargingStatus)),
        CustomWidgetMetricDef("nav_eta", CustomWidgetMetricCategory.TIRES_SYSTEM, R.string.widget_metric_nav_eta),
        CustomWidgetMetricDef("nav_remaining_dist", CustomWidgetMetricCategory.TIRES_SYSTEM, R.string.widget_metric_nav_remaining_dist),

        // 7. Trip report (the detailed list shown by the "Trip report" template)
        CustomWidgetMetricDef("trip_report_start_time", CustomWidgetMetricCategory.TRIP_REPORT, R.string.trips_start_time),
        CustomWidgetMetricDef("trip_report_end_time", CustomWidgetMetricCategory.TRIP_REPORT, R.string.trips_end_time),
        CustomWidgetMetricDef("trip_report_odometer_start", CustomWidgetMetricCategory.TRIP_REPORT, R.string.trips_odometer_start),
        CustomWidgetMetricDef("trip_report_distance", CustomWidgetMetricCategory.TRIP_REPORT, R.string.trips_distance),
        CustomWidgetMetricDef("trip_report_moving_time", CustomWidgetMetricCategory.TRIP_REPORT, R.string.trips_moving_time),
        CustomWidgetMetricDef("trip_report_idle_time", CustomWidgetMetricCategory.TRIP_REPORT, R.string.trips_idle_time),
        CustomWidgetMetricDef("trip_report_engine_running_time", CustomWidgetMetricCategory.TRIP_REPORT, R.string.trips_engine_running_time),
        CustomWidgetMetricDef("trip_report_parking_time", CustomWidgetMetricCategory.TRIP_REPORT, R.string.trips_parking_time),
        CustomWidgetMetricDef("trip_report_total_time", CustomWidgetMetricCategory.TRIP_REPORT, R.string.trips_total_time),
        CustomWidgetMetricDef("trip_report_engine_start_count", CustomWidgetMetricCategory.TRIP_REPORT, R.string.trips_engine_start_count),
        CustomWidgetMetricDef("trip_report_max_speed", CustomWidgetMetricCategory.TRIP_REPORT, R.string.trips_max_speed),
        CustomWidgetMetricDef("trip_report_max_engine_temp", CustomWidgetMetricCategory.TRIP_REPORT, R.string.trips_max_engine_temp),
        CustomWidgetMetricDef("trip_report_min_outside_temp", CustomWidgetMetricCategory.TRIP_REPORT, R.string.trips_min_outside_temp),
        CustomWidgetMetricDef("trip_report_max_outside_temp", CustomWidgetMetricCategory.TRIP_REPORT, R.string.trips_max_outside_temp),
        CustomWidgetMetricDef("trip_report_avg_speed_moving", CustomWidgetMetricCategory.TRIP_REPORT, R.string.trips_avg_speed_moving),
        CustomWidgetMetricDef("trip_report_avg_speed", CustomWidgetMetricCategory.TRIP_REPORT, R.string.trips_avg_speed_trip),
        CustomWidgetMetricDef("trip_report_fuel_used", CustomWidgetMetricCategory.TRIP_REPORT, R.string.trips_fuel_used),
        CustomWidgetMetricDef("trip_report_fuel_consumption", CustomWidgetMetricCategory.TRIP_REPORT, R.string.trips_fuel_consumption_l_100km),
        CustomWidgetMetricDef("trip_report_fuel_refueled", CustomWidgetMetricCategory.TRIP_REPORT, R.string.trips_fuel_refueled),
        CustomWidgetMetricDef("trip_report_fuel_refueled_cost", CustomWidgetMetricCategory.TRIP_REPORT, R.string.trips_fuel_refueled_cost),
        CustomWidgetMetricDef("trip_report_refuel_count", CustomWidgetMetricCategory.TRIP_REPORT, R.string.trips_refuel_count),
    )

    private val byKey = metrics.associateBy { it.key }

    fun find(key: String): CustomWidgetMetricDef? = byKey[key]
}

internal data class CustomWidgetTemplateSpec(
    val templateId: String,
    @param:StringRes val nameRes: Int,
    @param:StringRes val descriptionRes: Int,
    val build: (id: String, localizedName: String, nowMs: Long) -> CustomWidgetSpec,
)

internal object CustomWidgetTemplates {
    val all: List<CustomWidgetTemplateSpec> = listOf(
        CustomWidgetTemplateSpec(
            templateId = "trip_pro",
            nameRes = R.string.widget_tpl_trip_pro_name,
            descriptionRes = R.string.widget_tpl_trip_pro_desc,
        ) { id, name, now ->
            CustomWidgetSpec(
                id = id,
                name = name,
                kind = CustomWidgetKind.TELEMETRY,
                defaultSpanX = 4,
                defaultSpanY = 2,
                internalCols = 3,
                internalRows = 3,
                blocks = listOf(
                    CustomWidgetBlockSpec("b1", CustomWidgetBlockType.METRIC, "trip_auto_distance", style = CustomWidgetBlockStyle.VALUE_LARGE),
                    CustomWidgetBlockSpec("b2", CustomWidgetBlockType.METRIC, "trip_auto_duration"),
                    CustomWidgetBlockSpec("b3", CustomWidgetBlockType.METRIC, "trip_auto_avg_speed"),
                    CustomWidgetBlockSpec("b4", CustomWidgetBlockType.METRIC, "trip_auto_moving_avg_speed"),
                    CustomWidgetBlockSpec("b5", CustomWidgetBlockType.METRIC, "trip_auto_max_speed"),
                    CustomWidgetBlockSpec("b6", CustomWidgetBlockType.METRIC, "trip_auto_avg_fuel"),
                    CustomWidgetBlockSpec("b7", CustomWidgetBlockType.METRIC, "trip_auto_fuel_consumed"),
                    CustomWidgetBlockSpec("b8", CustomWidgetBlockType.METRIC, "trip_auto_idle_time"),
                    CustomWidgetBlockSpec("b9", CustomWidgetBlockType.METRIC, "trip_auto_cost"),
                ),
                createdAtMs = now,
                updatedAtMs = now,
            )
        },
        CustomWidgetTemplateSpec(
            templateId = "trip_report",
            nameRes = R.string.widget_tpl_trip_report_name,
            descriptionRes = R.string.widget_tpl_trip_report_desc,
        ) { id, name, now ->
            CustomWidgetSpec(
                id = id,
                name = name,
                kind = CustomWidgetKind.LIST,
                defaultSpanX = 4,
                defaultSpanY = 6,
                internalCols = 1,
                internalRows = 6,
                showHeader = false,
                bgMode = CustomWidgetBgMode.THEME_GLASS,
                paddingDp = 6,
                blocks = listOf(
                    CustomWidgetBlockSpec("b1", CustomWidgetBlockType.METRIC, "trip_report_start_time"),
                    CustomWidgetBlockSpec("b2", CustomWidgetBlockType.METRIC, "trip_report_end_time"),
                    CustomWidgetBlockSpec("b3", CustomWidgetBlockType.METRIC, "trip_report_odometer_start"),
                    CustomWidgetBlockSpec("b4", CustomWidgetBlockType.METRIC, "trip_report_distance"),
                    CustomWidgetBlockSpec("b5", CustomWidgetBlockType.METRIC, "trip_report_moving_time"),
                    CustomWidgetBlockSpec("b6", CustomWidgetBlockType.METRIC, "trip_report_idle_time"),
                    CustomWidgetBlockSpec("b7", CustomWidgetBlockType.METRIC, "trip_report_engine_running_time"),
                    CustomWidgetBlockSpec("b8", CustomWidgetBlockType.METRIC, "trip_report_parking_time"),
                    CustomWidgetBlockSpec("b9", CustomWidgetBlockType.METRIC, "trip_report_total_time"),
                    CustomWidgetBlockSpec("b10", CustomWidgetBlockType.METRIC, "trip_report_engine_start_count"),
                    CustomWidgetBlockSpec("b11", CustomWidgetBlockType.METRIC, "trip_report_max_speed"),
                    CustomWidgetBlockSpec("b12", CustomWidgetBlockType.METRIC, "trip_report_max_engine_temp"),
                    CustomWidgetBlockSpec("b13", CustomWidgetBlockType.METRIC, "trip_report_min_outside_temp"),
                    CustomWidgetBlockSpec("b14", CustomWidgetBlockType.METRIC, "trip_report_max_outside_temp"),
                    CustomWidgetBlockSpec("b15", CustomWidgetBlockType.METRIC, "trip_report_avg_speed_moving"),
                    CustomWidgetBlockSpec("b16", CustomWidgetBlockType.METRIC, "trip_report_avg_speed"),
                    CustomWidgetBlockSpec("b17", CustomWidgetBlockType.METRIC, "trip_report_fuel_used"),
                    CustomWidgetBlockSpec("b18", CustomWidgetBlockType.METRIC, "trip_report_fuel_consumption"),
                    CustomWidgetBlockSpec("b19", CustomWidgetBlockType.METRIC, "trip_report_fuel_refueled"),
                    CustomWidgetBlockSpec("b20", CustomWidgetBlockType.METRIC, "trip_report_fuel_refueled_cost"),
                    CustomWidgetBlockSpec("b21", CustomWidgetBlockType.METRIC, "trip_report_refuel_count"),
                ),
                createdAtMs = now,
                updatedAtMs = now,
            )
        },
        CustomWidgetTemplateSpec(
            templateId = "manual_trip_b",
            nameRes = R.string.widget_tpl_trip_b_name,
            descriptionRes = R.string.widget_tpl_trip_b_desc,
        ) { id, name, now ->
            CustomWidgetSpec(
                id = id,
                name = name,
                kind = CustomWidgetKind.TELEMETRY,
                defaultSpanX = 3,
                defaultSpanY = 2,
                internalCols = 2,
                internalRows = 3,
                blocks = listOf(
                    CustomWidgetBlockSpec("b1", CustomWidgetBlockType.METRIC, "trip_b_distance", style = CustomWidgetBlockStyle.VALUE_LARGE),
                    CustomWidgetBlockSpec("b2", CustomWidgetBlockType.METRIC, "trip_b_duration"),
                    CustomWidgetBlockSpec("b3", CustomWidgetBlockType.METRIC, "trip_b_avg_speed"),
                    CustomWidgetBlockSpec("b4", CustomWidgetBlockType.METRIC, "trip_b_max_speed"),
                    CustomWidgetBlockSpec("b5", CustomWidgetBlockType.METRIC, "trip_b_fuel_consumed"),
                    CustomWidgetBlockSpec("b6", CustomWidgetBlockType.ACTION, "reset_trip_manual", style = CustomWidgetBlockStyle.PILL_BUTTON),
                ),
                createdAtMs = now,
                updatedAtMs = now,
            )
        },
        CustomWidgetTemplateSpec(
            templateId = "powertrain_tpms",
            nameRes = R.string.widget_tpl_powertrain_name,
            descriptionRes = R.string.widget_tpl_powertrain_desc,
        ) { id, name, now ->
            CustomWidgetSpec(
                id = id,
                name = name,
                kind = CustomWidgetKind.TELEMETRY,
                defaultSpanX = 3,
                defaultSpanY = 2,
                internalCols = 2,
                internalRows = 3,
                blocks = listOf(
                    CustomWidgetBlockSpec("b1", CustomWidgetBlockType.METRIC, "engine_temp", style = CustomWidgetBlockStyle.PROGRESS),
                    CustomWidgetBlockSpec("b2", CustomWidgetBlockType.METRIC, "gearbox_temp", style = CustomWidgetBlockStyle.PROGRESS),
                    CustomWidgetBlockSpec("b3", CustomWidgetBlockType.METRIC, "battery_voltage"),
                    CustomWidgetBlockSpec("b4", CustomWidgetBlockType.METRIC, "odometer"),
                    CustomWidgetBlockSpec("b5", CustomWidgetBlockType.TPMS_QUAD, "tpms_quad", colSpan = 2),
                ),
                createdAtMs = now,
                updatedAtMs = now,
            )
        },
        CustomWidgetTemplateSpec(
            templateId = "winter_comfort",
            nameRes = R.string.widget_tpl_winter_name,
            descriptionRes = R.string.widget_tpl_winter_desc,
        ) { id, name, now ->
            CustomWidgetSpec(
                id = id,
                name = name,
                kind = CustomWidgetKind.CONTROLS,
                defaultSpanX = 3,
                defaultSpanY = 2,
                internalCols = 3,
                internalRows = 2,
                blocks = listOf(
                    CustomWidgetBlockSpec("b1", CustomWidgetBlockType.ACTION, "steering_heat"),
                    CustomWidgetBlockSpec("b2", CustomWidgetBlockType.ACTION, "windscreen_heat"),
                    CustomWidgetBlockSpec("b3", CustomWidgetBlockType.ACTION, "front_defrost"),
                    CustomWidgetBlockSpec("b4", CustomWidgetBlockType.ACTION, "rear_defrost"),
                    CustomWidgetBlockSpec("b5", CustomWidgetBlockType.ACTION, "seat_heat_left"),
                    CustomWidgetBlockSpec("b6", CustomWidgetBlockType.ACTION, "seat_heat_right"),
                ),
                createdAtMs = now,
                updatedAtMs = now,
            )
        },
        CustomWidgetTemplateSpec(
            templateId = "adas_assist",
            nameRes = R.string.widget_tpl_adas_name,
            descriptionRes = R.string.widget_tpl_adas_desc,
        ) { id, name, now ->
            CustomWidgetSpec(
                id = id,
                name = name,
                kind = CustomWidgetKind.CONTROLS,
                defaultSpanX = 4,
                defaultSpanY = 2,
                internalCols = 4,
                internalRows = 2,
                blocks = listOf(
                    CustomWidgetBlockSpec("b1", CustomWidgetBlockType.ACTION, "acc"),
                    CustomWidgetBlockSpec("b2", CustomWidgetBlockType.ACTION, "ngp"),
                    CustomWidgetBlockSpec("b3", CustomWidgetBlockType.ACTION, "lka"),
                    CustomWidgetBlockSpec("b4", CustomWidgetBlockType.ACTION, "bsd"),
                    CustomWidgetBlockSpec("b5", CustomWidgetBlockType.ACTION, "dow"),
                    CustomWidgetBlockSpec("b6", CustomWidgetBlockType.ACTION, "fcw"),
                    CustomWidgetBlockSpec("b7", CustomWidgetBlockType.ACTION, "hma"),
                    CustomWidgetBlockSpec("b8", CustomWidgetBlockType.ACTION, "adas_dist"),
                ),
                createdAtMs = now,
                updatedAtMs = now,
            )
        },
        CustomWidgetTemplateSpec(
            templateId = "driver_hybrid",
            nameRes = R.string.widget_tpl_driver_hybrid_name,
            descriptionRes = R.string.widget_tpl_driver_hybrid_desc,
        ) { id, name, now ->
            CustomWidgetSpec(
                id = id,
                name = name,
                kind = CustomWidgetKind.HYBRID,
                defaultSpanX = 4,
                defaultSpanY = 2,
                internalCols = 3,
                internalRows = 2,
                blocks = listOf(
                    CustomWidgetBlockSpec("b1", CustomWidgetBlockType.METRIC, "trip_auto_distance"),
                    CustomWidgetBlockSpec("b2", CustomWidgetBlockType.METRIC, "instant_fuel"),
                    CustomWidgetBlockSpec("b3", CustomWidgetBlockType.METRIC, "battery_voltage"),
                    CustomWidgetBlockSpec("b4", CustomWidgetBlockType.ACTION, "headlights"),
                    CustomWidgetBlockSpec("b5", CustomWidgetBlockType.ACTION, "mirror_fold"),
                    CustomWidgetBlockSpec("b6", CustomWidgetBlockType.ACTION, "trunk_door"),
                ),
                createdAtMs = now,
                updatedAtMs = now,
            )
        },
        CustomWidgetTemplateSpec(
            templateId = "sliders_panel",
            nameRes = R.string.widget_tpl_sliders_name,
            descriptionRes = R.string.widget_tpl_sliders_desc,
        ) { id, name, now ->
            CustomWidgetSpec(
                id = id,
                name = name,
                kind = CustomWidgetKind.CONTROLS,
                defaultSpanX = 4,
                defaultSpanY = 2,
                internalCols = 2,
                internalRows = 2,
                blocks = listOf(
                    CustomWidgetBlockSpec("b1", CustomWidgetBlockType.ACTION, "brightness", style = CustomWidgetBlockStyle.SLIDER),
                    CustomWidgetBlockSpec("b2", CustomWidgetBlockType.ACTION, "vol_media", style = CustomWidgetBlockStyle.SLIDER),
                    CustomWidgetBlockSpec("b3", CustomWidgetBlockType.ACTION, "temp_driver", style = CustomWidgetBlockStyle.SLIDER),
                    CustomWidgetBlockSpec("b4", CustomWidgetBlockType.ACTION, "temp_pass", style = CustomWidgetBlockStyle.SLIDER),
                ),
                createdAtMs = now,
                updatedAtMs = now,
            )
        },
        CustomWidgetTemplateSpec(
            templateId = "seat_control",
            nameRes = R.string.widget_tpl_seat_control_name,
            descriptionRes = R.string.widget_tpl_seat_control_desc,
        ) { id, name, now ->
            CustomWidgetSpec(
                id = id,
                name = name,
                kind = CustomWidgetKind.CONTROLS,
                defaultSpanX = 4,
                defaultSpanY = 4,
                internalCols = 6,
                internalRows = 2,
                blocks = listOf(
                    CustomWidgetBlockSpec("b1", CustomWidgetBlockType.ACTION, "seat_adjust", colSpan = 3),
                    CustomWidgetBlockSpec("b2", CustomWidgetBlockType.ACTION, "passenger_seat_adjust", colSpan = 3),
                    CustomWidgetBlockSpec("b3", CustomWidgetBlockType.ACTION, "seat_memory_1", colSpan = 1),
                    CustomWidgetBlockSpec("b4", CustomWidgetBlockType.ACTION, "seat_memory_2", colSpan = 1),
                    CustomWidgetBlockSpec("b5", CustomWidgetBlockType.ACTION, "seat_memory_3", colSpan = 1),
                    CustomWidgetBlockSpec("b6", CustomWidgetBlockType.ACTION, "seat_memory_4", colSpan = 1),
                    CustomWidgetBlockSpec("b7", CustomWidgetBlockType.ACTION, "seat_memory_5", colSpan = 1),
                    CustomWidgetBlockSpec("b8", CustomWidgetBlockType.ACTION, "seat_memory_6", colSpan = 1),
                ),
                createdAtMs = now,
                updatedAtMs = now,
            )
        },
        CustomWidgetTemplateSpec(
            templateId = "camd_camera",
            nameRes = R.string.widget_tpl_camd_camera_name,
            descriptionRes = R.string.widget_tpl_camd_camera_desc,
        ) { id, name, now ->
            CustomWidgetSpec(
                id = id,
                name = name,
                kind = CustomWidgetKind.CAMD_CAMERA,
                defaultSpanX = 3,
                defaultSpanY = 2,
                internalCols = 1,
                internalRows = 1,
                showHeader = false,
                paddingDp = 4,
                blocks = listOf(
                    CustomWidgetBlockSpec("b1", CustomWidgetBlockType.METRIC, "camd_camera_view"),
                ),
                camdPreset = "",
                camdShowVideoButton = true,
                camdShowPhotoButton = true,
                camdVideoDurationMinutes = vad.dashing.tbox.camd.CAMD_WIDGET_DEFAULT_VIDEO_DURATION_MIN,
                createdAtMs = now,
                updatedAtMs = now,
            )
        },
    )
}

internal fun isSeatAdjustActionKey(actionKey: String): Boolean =
    actionKey == "seat_adjust" || actionKey == "passenger_seat_adjust"

internal fun isSeatAdjustBlock(block: CustomWidgetBlockSpec): Boolean =
    block.type == CustomWidgetBlockType.ACTION && isSeatAdjustActionKey(block.key)

internal fun collectRequiredCanSignalsForWidget(spec: CustomWidgetSpec): Set<MbCanSignal> {
    if (spec.kind == CustomWidgetKind.APP_WIDGET ||
        spec.kind == CustomWidgetKind.MEDIA_PLAYER ||
        spec.kind == CustomWidgetKind.TRIP_TRACK ||
        spec.kind == CustomWidgetKind.CAMD_CAMERA ||
        spec.kind.isStandardDesktopBuiltIn()
    ) {
        return emptySet()
    }
    val signals = mutableSetOf<MbCanSignal>()
    spec.blocks.forEach { block ->
        when (block.type) {
            CustomWidgetBlockType.METRIC -> {
                CustomWidgetMetricCatalog.find(block.key)?.requiredCanSignals?.let(signals::addAll)
            }
            CustomWidgetBlockType.ACTION -> {
                signals.addAll(quickControlRequiredCanSignals(block.key))
            }
            CustomWidgetBlockType.MACRO -> {
                block.macroActions.forEach { action ->
                    signals.addAll(quickControlRequiredCanSignals(action))
                }
            }
            CustomWidgetBlockType.TPMS_QUAD, CustomWidgetBlockType.CLOCK_DATE -> Unit
        }
    }
    return signals
}

internal fun clampAppWidgetScale(scale: Float): Float {
    val finite = if (scale.isFinite()) scale else 1.0f
    val clamped = finite.coerceIn(APP_WIDGET_SCALE_MIN, APP_WIDGET_SCALE_MAX)
    return (clamped * 100f).roundToInt() / 100f
}

internal fun clampAppWidgetDpi(dpi: Int): Int {
    if (dpi <= 0) return APP_WIDGET_DPI_AUTO
    return dpi.coerceIn(APP_WIDGET_DPI_MIN, APP_WIDGET_DPI_MAX)
}

internal data class AppWidgetHostLayoutSpec(
    val resolvedDpi: Int,
    val dpiFactor: Float,
    val hostWidthPx: Int,
    val hostHeightPx: Int,
    val reportWidthDp: Int,
    val reportHeightDp: Int,
    val totalScale: Float,
)

internal fun computeAppWidgetHostLayout(
    containerWidthPx: Int,
    containerHeightPx: Int,
    systemDensity: Float,
    systemDensityDpi: Int,
    appWidgetDpi: Int,
    appWidgetScale: Float,
): AppWidgetHostLayoutSpec {
    val safeSystemDpi = systemDensityDpi.coerceAtLeast(120)
    val safeSystemDensity = systemDensity.takeIf { it.isFinite() && it > 0.1f } ?: (safeSystemDpi / 160f)
    val clampedDpi = clampAppWidgetDpi(appWidgetDpi)
    val resolvedDpi = if (clampedDpi == APP_WIDGET_DPI_AUTO) safeSystemDpi else clampedDpi
    val dpiFactor = (resolvedDpi.toFloat() / safeSystemDpi.toFloat()).coerceIn(0.25f, 6.0f)
    val targetDensity = safeSystemDensity * dpiFactor
    val safeContainerW = containerWidthPx.coerceAtLeast(1)
    val safeContainerH = containerHeightPx.coerceAtLeast(1)
    val hostWidthPx = (safeContainerW / dpiFactor).roundToInt().coerceAtLeast(1)
    val hostHeightPx = (safeContainerH / dpiFactor).roundToInt().coerceAtLeast(1)
    val reportWidthDp = (safeContainerW / targetDensity).roundToInt().coerceAtLeast(40)
    val reportHeightDp = (safeContainerH / targetDensity).roundToInt().coerceAtLeast(40)
    val totalScale = dpiFactor * clampAppWidgetScale(appWidgetScale)
    return AppWidgetHostLayoutSpec(
        resolvedDpi = resolvedDpi,
        dpiFactor = dpiFactor,
        hostWidthPx = hostWidthPx,
        hostHeightPx = hostHeightPx,
        reportWidthDp = reportWidthDp,
        reportHeightDp = reportHeightDp,
        totalScale = totalScale,
    )
}

internal fun normalizeCustomWidgetSpec(spec: CustomWidgetSpec): CustomWidgetSpec {
    val cols = spec.internalCols.coerceIn(1, 6)
    val rows = spec.internalRows.coerceIn(1, 6)
    val spanX = spec.defaultSpanX.coerceIn(1, GRID_COLUMNS_MAX)
    val spanY = spec.defaultSpanY.coerceIn(1, GRID_ROWS_MAX)
    val normalizedBlocks = spec.blocks.map { block ->
        block.copy(colSpan = block.colSpan.coerceIn(1, cols))
    }
    val isMediaPlayer = spec.kind == CustomWidgetKind.MEDIA_PLAYER
    val isStandardBuiltIn = spec.kind.isStandardDesktopBuiltIn()
    return spec.copy(
        defaultSpanX = spanX,
        defaultSpanY = spanY,
        internalCols = cols,
        internalRows = rows,
        cornerRadiusDp = spec.cornerRadiusDp.coerceIn(0, 32),
        paddingDp = spec.paddingDp.coerceIn(2, 20),
        fontScale = when {
            isMediaPlayer -> clampMediaPlayerWidgetScale(spec.fontScale)
            isStandardBuiltIn -> clampStandardWidgetTextScale(spec.fontScale)
            else -> spec.fontScale.coerceIn(0.6f, 1.8f)
        },
        iconScale = if (isMediaPlayer) {
            clampMediaPlayerWidgetScale(spec.iconScale)
        } else {
            spec.iconScale.coerceIn(0.6f, 1.8f)
        },
        appWidgetScale = clampAppWidgetScale(spec.appWidgetScale),
        appWidgetDpi = clampAppWidgetDpi(spec.appWidgetDpi),
        camdVideoDurationMinutes = vad.dashing.tbox.camd.clampCamdWidgetVideoDurationMinutes(
            spec.camdVideoDurationMinutes,
        ),
        blocks = if (spec.kind == CustomWidgetKind.LIST) {
            normalizedBlocks
                .filter { it.type.isAllowedInListWidget() }
                .map { it.copy(colSpan = 1, style = CustomWidgetBlockStyle.AUTO) }
        } else {
            normalizedBlocks
        },
    )
}
