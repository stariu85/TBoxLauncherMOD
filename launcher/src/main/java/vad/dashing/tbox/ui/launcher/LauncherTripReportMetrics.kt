package vad.dashing.tbox.ui.launcher

import android.content.Context
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import vad.dashing.tbox.R
import vad.dashing.tbox.trip.TripReportData

internal val TRIP_REPORT_METRIC_KEYS: Set<String> = setOf(
    "trip_report_start_time",
    "trip_report_end_time",
    "trip_report_odometer_start",
    "trip_report_distance",
    "trip_report_moving_time",
    "trip_report_idle_time",
    "trip_report_engine_running_time",
    "trip_report_parking_time",
    "trip_report_total_time",
    "trip_report_engine_start_count",
    "trip_report_max_speed",
    "trip_report_max_engine_temp",
    "trip_report_min_outside_temp",
    "trip_report_max_outside_temp",
    "trip_report_avg_speed_moving",
    "trip_report_avg_speed",
    "trip_report_fuel_used",
    "trip_report_fuel_consumption",
    "trip_report_fuel_refueled",
    "trip_report_fuel_refueled_cost",
    "trip_report_refuel_count",
)

internal fun formatTripReportDateTime(timeMs: Long): String {
    if (timeMs <= 0L) return "--"
    return SimpleDateFormat("dd.MM.yyyy HH:mm:ss", Locale.getDefault()).format(Date(timeMs))
}

private fun formatTripReportDuration(context: Context, totalSeconds: Long): String {
    val safe = totalSeconds.coerceAtLeast(0L)
    val hours = safe / 3600L
    val minutes = (safe % 3600L) / 60L
    val seconds = safe % 60L
    return when {
        hours > 0L -> context.getString(
            R.string.trips_format_hours_minutes_seconds,
            hours,
            minutes,
            seconds,
        )
        minutes > 0L -> context.getString(
            R.string.trips_format_minutes_seconds,
            minutes,
            seconds,
        )
        else -> context.getString(R.string.trips_format_seconds_only, seconds)
    }
}

private fun formatTripDecimal(value: Float, decimals: Int, unit: String): String =
    String.format(Locale.getDefault(), "%.${decimals}f %s", value, unit)

/**
 * Formats one value of the "Trip report" list widget. Returns null when the value is not
 * available yet; the widget renders that as "--".
 */
internal fun formatTripReportMetric(
    context: Context,
    key: String,
    report: TripReportData,
): String? {
    val km = context.getString(R.string.unit_km)
    val kmh = context.getString(R.string.unit_kmh)
    val l100 = context.getString(R.string.unit_l_100km)
    val liters = context.getString(R.string.unit_liter)
    val ruble = context.getString(R.string.unit_ruble)
    return when (key) {
        "trip_report_start_time" -> formatTripReportDateTime(report.startTimeMs)
        "trip_report_end_time" ->
            report.endTimeMs.takeIf { it > 0L }?.let(::formatTripReportDateTime)
        "trip_report_odometer_start" ->
            report.odometerStartKm?.let { "$it $km" }
        "trip_report_distance" -> formatTripDecimal(report.distanceKm, 1, km)
        "trip_report_moving_time" ->
            formatTripReportDuration(context, report.movingDurationSeconds)
        "trip_report_idle_time" ->
            formatTripReportDuration(context, report.idleDurationSeconds)
        "trip_report_engine_running_time" ->
            formatTripReportDuration(context, report.engineRunningDurationSeconds)
        "trip_report_parking_time" ->
            formatTripReportDuration(context, report.parkingDurationSeconds)
        "trip_report_total_time" ->
            formatTripReportDuration(context, report.totalDurationSeconds)
        "trip_report_engine_start_count" -> report.engineStartCount.toString()
        "trip_report_max_speed" ->
            report.maxSpeedKmh?.let { formatTripDecimal(it, 1, kmh) }
        "trip_report_max_engine_temp" ->
            report.maxEngineTempC?.let { formatTripDecimal(it, 1, "°C") }
        "trip_report_min_outside_temp" ->
            report.minOutsideTempC?.let { formatTripDecimal(it, 1, "°C") }
        "trip_report_max_outside_temp" ->
            report.maxOutsideTempC?.let { formatTripDecimal(it, 1, "°C") }
        "trip_report_avg_speed_moving" ->
            report.movingAverageSpeedKmh?.let { formatTripDecimal(it, 1, kmh) }
        "trip_report_avg_speed" ->
            report.averageSpeedKmh?.let { formatTripDecimal(it, 1, kmh) }
        "trip_report_fuel_used" ->
            report.fuelConsumedLiters?.let { formatTripDecimal(it, 1, liters) }
        "trip_report_fuel_consumption" ->
            report.fuelConsumptionL100Km?.let { formatTripDecimal(it, 1, l100) }
        "trip_report_fuel_refueled" ->
            formatTripDecimal(report.refueledLiters, 1, liters)
        "trip_report_fuel_refueled_cost" ->
            formatTripDecimal(report.refueledCostRub, 2, ruble)
        "trip_report_refuel_count" -> report.refuelCount.toString()
        else -> null
    }
}
