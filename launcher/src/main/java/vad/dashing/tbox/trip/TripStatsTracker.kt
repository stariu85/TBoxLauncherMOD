package vad.dashing.tbox.trip

internal data class TripStatsSnapshot(
    val tripStartTimeMs: Long = 0L,
    val tripMovingDurationMs: Long = 0L,
    val tripIdleDurationMs: Long = 0L,
    val tripMaxSpeedKmh: Float? = null,
    val tripMaxRpm: Float? = null,
    val tripMaxEngineTemp: Float? = null,
    val tripMaxGearboxTemp: Int? = null,
    val tripStartOverallFuelLiters: Float = 0f,
    val tripStartOverallIdleFuelLiters: Double = 0.0,
    val manualTripStartTimeMs: Long = 0L,
    val manualTripMovingDurationMs: Long = 0L,
    val manualTripIdleDurationMs: Long = 0L,
    val manualTripMaxSpeedKmh: Float? = null,
    val manualTripStartOverallFuelLiters: Float = 0f,
    val manualTripStartOverallIdleFuelLiters: Double = 0.0,
    val tripEndTimeMs: Long = 0L,
    val tripEngineRunningDurationMs: Long = 0L,
    val tripEngineStartCount: Int = 0,
    val tripMinOutsideTempC: Float? = null,
    val tripMaxOutsideTempC: Float? = null,
    val tripRefueledLiters: Float = 0f,
    val tripRefuelCount: Int = 0,
)

internal class TripStatsTracker(nowWallMs: Long = System.currentTimeMillis()) {
    private var tripStartTimeMs: Long = nowWallMs
    private var tripMovingDurationMs: Long = 0L
    private var tripIdleDurationMs: Long = 0L
    private var tripMaxSpeedKmh: Float? = null
    private var tripMaxRpm: Float? = null
    private var tripMaxEngineTemp: Float? = null
    private var tripMaxGearboxTemp: Int? = null
    private var tripStartOverallFuelLiters: Float = 0f
    private var tripStartOverallIdleFuelLiters: Double = 0.0
    private var tripEndTimeMs: Long = 0L
    private var tripEngineRunningDurationMs: Long = 0L
    private var tripEngineStartCount: Int = 0
    private var tripMinOutsideTempC: Float? = null
    private var tripMaxOutsideTempC: Float? = null
    private var tripRefueledLiters: Float = 0f
    private var tripRefuelCount: Int = 0

    private var manualTripStartTimeMs: Long = nowWallMs
    private var manualTripMovingDurationMs: Long = 0L
    private var manualTripIdleDurationMs: Long = 0L
    private var manualTripMaxSpeedKmh: Float? = null
    private var manualTripStartOverallFuelLiters: Float = 0f
    private var manualTripStartOverallIdleFuelLiters: Double = 0.0

    private var lastSampleElapsedMs: Long = 0L

    fun restore(snapshot: TripStatsSnapshot, fallbackNowWallMs: Long) {
        tripStartTimeMs = snapshot.tripStartTimeMs.takeIf { it > 0L } ?: fallbackNowWallMs
        tripMovingDurationMs = snapshot.tripMovingDurationMs.coerceAtLeast(0L)
        tripIdleDurationMs = snapshot.tripIdleDurationMs.coerceAtLeast(0L)
        tripMaxSpeedKmh = snapshot.tripMaxSpeedKmh?.takeIf { it.isFinite() && it >= 0f }
        tripMaxRpm = snapshot.tripMaxRpm?.takeIf { it.isFinite() && it >= 0f }
        tripMaxEngineTemp = snapshot.tripMaxEngineTemp?.takeIf { it.isFinite() }
        tripMaxGearboxTemp = snapshot.tripMaxGearboxTemp
        tripStartOverallFuelLiters = snapshot.tripStartOverallFuelLiters.takeIf { it.isFinite() && it >= 0f } ?: 0f
        tripStartOverallIdleFuelLiters = snapshot.tripStartOverallIdleFuelLiters.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0
        tripEndTimeMs = snapshot.tripEndTimeMs.coerceAtLeast(0L)
        tripEngineRunningDurationMs = snapshot.tripEngineRunningDurationMs.coerceAtLeast(0L)
        tripEngineStartCount = snapshot.tripEngineStartCount.coerceAtLeast(0)
        tripMinOutsideTempC = snapshot.tripMinOutsideTempC?.takeIf { it.isFinite() }
        tripMaxOutsideTempC = snapshot.tripMaxOutsideTempC?.takeIf { it.isFinite() }
        tripRefueledLiters = snapshot.tripRefueledLiters.takeIf { it.isFinite() && it >= 0f } ?: 0f
        tripRefuelCount = snapshot.tripRefuelCount.coerceAtLeast(0)

        manualTripStartTimeMs = snapshot.manualTripStartTimeMs.takeIf { it > 0L } ?: tripStartTimeMs
        manualTripMovingDurationMs = snapshot.manualTripMovingDurationMs.coerceAtLeast(0L)
        manualTripIdleDurationMs = snapshot.manualTripIdleDurationMs.coerceAtLeast(0L)
        manualTripMaxSpeedKmh = snapshot.manualTripMaxSpeedKmh?.takeIf { it.isFinite() && it >= 0f }
        manualTripStartOverallFuelLiters = snapshot.manualTripStartOverallFuelLiters.takeIf { it.isFinite() && it >= 0f } ?: 0f
        manualTripStartOverallIdleFuelLiters = snapshot.manualTripStartOverallIdleFuelLiters.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0
        lastSampleElapsedMs = 0L
    }

    fun snapshot(): TripStatsSnapshot = TripStatsSnapshot(
        tripStartTimeMs = tripStartTimeMs,
        tripMovingDurationMs = tripMovingDurationMs,
        tripIdleDurationMs = tripIdleDurationMs,
        tripMaxSpeedKmh = tripMaxSpeedKmh,
        tripMaxRpm = tripMaxRpm,
        tripMaxEngineTemp = tripMaxEngineTemp,
        tripMaxGearboxTemp = tripMaxGearboxTemp,
        tripStartOverallFuelLiters = tripStartOverallFuelLiters,
        tripStartOverallIdleFuelLiters = tripStartOverallIdleFuelLiters,
        tripEndTimeMs = tripEndTimeMs,
        tripEngineRunningDurationMs = tripEngineRunningDurationMs,
        tripEngineStartCount = tripEngineStartCount,
        tripMinOutsideTempC = tripMinOutsideTempC,
        tripMaxOutsideTempC = tripMaxOutsideTempC,
        tripRefueledLiters = tripRefueledLiters,
        tripRefuelCount = tripRefuelCount,
        manualTripStartTimeMs = manualTripStartTimeMs,
        manualTripMovingDurationMs = manualTripMovingDurationMs,
        manualTripIdleDurationMs = manualTripIdleDurationMs,
        manualTripMaxSpeedKmh = manualTripMaxSpeedKmh,
        manualTripStartOverallFuelLiters = manualTripStartOverallFuelLiters,
        manualTripStartOverallIdleFuelLiters = manualTripStartOverallIdleFuelLiters,
    )

    fun resetTrip(
        nowWallMs: Long,
        overallConsumedFuelLiters: Float,
        overallIdleFuelLiters: Double,
        engineRunningAtReset: Boolean = false,
    ) {
        tripStartTimeMs = nowWallMs
        tripMovingDurationMs = 0L
        tripIdleDurationMs = 0L
        tripMaxSpeedKmh = null
        tripMaxRpm = null
        tripMaxEngineTemp = null
        tripMaxGearboxTemp = null
        tripStartOverallFuelLiters = overallConsumedFuelLiters.coerceAtLeast(0f)
        tripStartOverallIdleFuelLiters = overallIdleFuelLiters.coerceAtLeast(0.0)
        tripEndTimeMs = 0L
        tripEngineRunningDurationMs = 0L
        tripEngineStartCount = if (engineRunningAtReset) 1 else 0
        tripMinOutsideTempC = null
        tripMaxOutsideTempC = null
        tripRefueledLiters = 0f
        tripRefuelCount = 0
    }

    fun resetManualTrip(
        nowWallMs: Long,
        overallConsumedFuelLiters: Float,
        overallIdleFuelLiters: Double,
    ) {
        manualTripStartTimeMs = nowWallMs
        manualTripMovingDurationMs = 0L
        manualTripIdleDurationMs = 0L
        manualTripMaxSpeedKmh = null
        manualTripStartOverallFuelLiters = overallConsumedFuelLiters.coerceAtLeast(0f)
        manualTripStartOverallIdleFuelLiters = overallIdleFuelLiters.coerceAtLeast(0.0)
    }

    fun onOverallAccumulatorReset() {
        tripStartOverallFuelLiters = 0f
        tripStartOverallIdleFuelLiters = 0.0
        manualTripStartOverallFuelLiters = 0f
        manualTripStartOverallIdleFuelLiters = 0.0
    }

    fun onMotionSample(
        nowElapsedMs: Long,
        isEngineRunning: Boolean,
        speedKmh: Float?,
        rpm: Float?,
    ) {
        if (lastSampleElapsedMs > 0L) {
            val deltaMs = nowElapsedMs - lastSampleElapsedMs
            if (deltaMs in 1L..MAX_SAMPLE_GAP_MS) {
                val moving = speedKmh != null && speedKmh.isFinite() && speedKmh >= 1.0f
                if (moving) {
                    tripMovingDurationMs += deltaMs
                    manualTripMovingDurationMs += deltaMs
                } else if (isEngineRunning) {
                    tripIdleDurationMs += deltaMs
                    manualTripIdleDurationMs += deltaMs
                }
                if (isEngineRunning) {
                    tripEngineRunningDurationMs += deltaMs
                }
            }
        }
        lastSampleElapsedMs = nowElapsedMs

        if (speedKmh != null && speedKmh.isFinite() && speedKmh in 0f..350f) {
            val currentTripMax = tripMaxSpeedKmh
            if (currentTripMax == null || speedKmh > currentTripMax) {
                tripMaxSpeedKmh = speedKmh
            }
            val currentManualMax = manualTripMaxSpeedKmh
            if (currentManualMax == null || speedKmh > currentManualMax) {
                manualTripMaxSpeedKmh = speedKmh
            }
        }
        if (rpm != null && rpm.isFinite() && rpm in 0f..12_000f) {
            val currentMaxRpm = tripMaxRpm
            if (currentMaxRpm == null || rpm > currentMaxRpm) {
                tripMaxRpm = rpm
            }
        }
    }

    fun onEngineTemperatureSample(tempC: Float) {
        if (!tempC.isFinite() || tempC !in -50f..200f) return
        val current = tripMaxEngineTemp
        if (current == null || tempC > current) {
            tripMaxEngineTemp = tempC
        }
    }

    fun onGearboxTemperatureSample(tempC: Int) {
        if (tempC !in -50..250) return
        val current = tripMaxGearboxTemp
        if (current == null || tempC > current) {
            tripMaxGearboxTemp = tempC
        }
    }

    fun onEngineStarted() {
        tripEngineStartCount += 1
        tripEndTimeMs = 0L
    }

    fun onEngineStopped(nowWallMs: Long) {
        tripEndTimeMs = nowWallMs.coerceAtLeast(0L)
    }

    fun onOutsideTemperatureSample(tempC: Float) {
        if (!tempC.isFinite() || tempC !in -60f..70f) return
        val min = tripMinOutsideTempC
        if (min == null || tempC < min) tripMinOutsideTempC = tempC
        val max = tripMaxOutsideTempC
        if (max == null || tempC > max) tripMaxOutsideTempC = tempC
    }

    fun onRefuel(liters: Float) {
        if (!liters.isFinite() || liters <= 0f) return
        tripRefueledLiters += liters
        tripRefuelCount += 1
    }

    fun tripStartTimeMs(): Long = tripStartTimeMs
    fun tripMovingDurationSeconds(): Long = tripMovingDurationMs / 1000L
    fun tripIdleDurationSeconds(): Long = tripIdleDurationMs / 1000L
    fun tripMaxSpeedKmh(): Float? = tripMaxSpeedKmh
    fun tripMaxRpm(): Float? = tripMaxRpm
    fun tripMaxEngineTemp(): Float? = tripMaxEngineTemp
    fun tripMaxGearboxTemp(): Int? = tripMaxGearboxTemp
    fun tripEndTimeMs(): Long = tripEndTimeMs
    fun tripEngineRunningDurationSeconds(): Long = tripEngineRunningDurationMs / 1000L
    fun tripEngineStartCount(): Int = tripEngineStartCount
    fun tripMinOutsideTempC(): Float? = tripMinOutsideTempC
    fun tripMaxOutsideTempC(): Float? = tripMaxOutsideTempC
    fun tripRefueledLiters(): Float = tripRefueledLiters
    fun tripRefuelCount(): Int = tripRefuelCount

    fun manualTripDurationSeconds(nowWallMs: Long): Long =
        ((nowWallMs - manualTripStartTimeMs) / 1000L).coerceAtLeast(0L)

    fun manualTripMovingDurationSeconds(): Long = manualTripMovingDurationMs / 1000L
    fun manualTripIdleDurationSeconds(): Long = manualTripIdleDurationMs / 1000L
    fun manualTripMaxSpeedKmh(): Float? = manualTripMaxSpeedKmh

    fun tripIdleFuelLiters(overallIdleFuelLiters: Double): Float =
        (overallIdleFuelLiters - tripStartOverallIdleFuelLiters).coerceAtLeast(0.0).toFloat()

    fun tripFuelConsumedLiters(
        overallConsumedFuelLiters: Float,
        overallIdleFuelLiters: Double,
        ignoreIdleFuel: Boolean,
        tripDistanceKm: Float,
        overallAvgFuelL100km: Float?,
    ): Float? {
        val rawDelta = (overallConsumedFuelLiters - tripStartOverallFuelLiters).coerceAtLeast(0f)
        val idleDelta = (overallIdleFuelLiters - tripStartOverallIdleFuelLiters).coerceAtLeast(0.0).toFloat()
        val effectiveDirect = if (ignoreIdleFuel) {
            (rawDelta - idleDelta).coerceAtLeast(0f)
        } else {
            rawDelta
        }
        if (effectiveDirect > 0.05f) return effectiveDirect
        if (tripDistanceKm >= 0.2f && overallAvgFuelL100km != null && overallAvgFuelL100km > 0f) {
            return (overallAvgFuelL100km / 100f) * tripDistanceKm
        }
        return if (tripDistanceKm > 0f || rawDelta > 0f) effectiveDirect else null
    }

    fun tripAverageFuelL100km(
        overallConsumedFuelLiters: Float,
        overallIdleFuelLiters: Double,
        ignoreIdleFuel: Boolean,
        tripDistanceKm: Float,
        overallAvgFuelL100km: Float?,
    ): Float? {
        if (tripDistanceKm >= 1.0f) {
            val rawDelta = (overallConsumedFuelLiters - tripStartOverallFuelLiters).coerceAtLeast(0f)
            val idleDelta = (overallIdleFuelLiters - tripStartOverallIdleFuelLiters).coerceAtLeast(0.0).toFloat()
            val effectiveDirect = if (ignoreIdleFuel) {
                (rawDelta - idleDelta).coerceAtLeast(0f)
            } else {
                rawDelta
            }
            if (effectiveDirect > 0.1f) {
                val avg = (effectiveDirect / tripDistanceKm) * 100f
                if (avg.isFinite() && avg in 0.5f..50f) return avg
            }
        }
        return overallAvgFuelL100km
    }

    fun manualTripFuelConsumedLiters(
        overallConsumedFuelLiters: Float,
        overallIdleFuelLiters: Double,
        ignoreIdleFuel: Boolean,
        manualTripDistanceKm: Float,
        overallAvgFuelL100km: Float?,
    ): Float? {
        val rawDelta = (overallConsumedFuelLiters - manualTripStartOverallFuelLiters).coerceAtLeast(0f)
        val idleDelta = (overallIdleFuelLiters - manualTripStartOverallIdleFuelLiters).coerceAtLeast(0.0).toFloat()
        val effectiveDirect = if (ignoreIdleFuel) {
            (rawDelta - idleDelta).coerceAtLeast(0f)
        } else {
            rawDelta
        }
        if (effectiveDirect > 0.05f) return effectiveDirect
        if (manualTripDistanceKm >= 0.2f && overallAvgFuelL100km != null && overallAvgFuelL100km > 0f) {
            return (overallAvgFuelL100km / 100f) * manualTripDistanceKm
        }
        return if (manualTripDistanceKm > 0f || rawDelta > 0f) effectiveDirect else null
    }

    companion object {
        private const val MAX_SAMPLE_GAP_MS = 10_000L

        fun averageSpeedKmh(distanceKm: Float?, durationSeconds: Long?): Float? {
            if (distanceKm == null || durationSeconds == null) return null
            if (!distanceKm.isFinite() || distanceKm < 0.05f || durationSeconds < 5L) return null
            val speed = distanceKm / (durationSeconds.toFloat() / 3600f)
            return speed.takeIf { it.isFinite() && it in 0f..350f }
        }
    }
}
