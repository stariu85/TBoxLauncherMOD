package vad.dashing.tbox.trip

/**
 * Snapshot of the current/auto trip in the shape shown by the "Trip report" custom widget.
 * All values are already resolved (including unit-independent values); formatting is left to
 * the widget and the PeterCockroaches exporter so both show exactly the same text.
 */
data class TripReportData(
    val startTimeMs: Long = 0L,
    val endTimeMs: Long = 0L,
    val odometerStartKm: Int? = null,
    val distanceKm: Float = 0f,
    val movingDurationSeconds: Long = 0L,
    val idleDurationSeconds: Long = 0L,
    val engineRunningDurationSeconds: Long = 0L,
    val parkingDurationSeconds: Long = 0L,
    val totalDurationSeconds: Long = 0L,
    val engineStartCount: Int = 0,
    val maxSpeedKmh: Float? = null,
    val maxEngineTempC: Float? = null,
    val minOutsideTempC: Float? = null,
    val maxOutsideTempC: Float? = null,
    val movingAverageSpeedKmh: Float? = null,
    val averageSpeedKmh: Float? = null,
    val fuelConsumedLiters: Float? = null,
    val fuelConsumptionL100Km: Float? = null,
    val refueledLiters: Float = 0f,
    val refueledCostRub: Float = 0f,
    val refuelCount: Int = 0,
)
