package vad.dashing.tbox.trip

internal enum class AverageFuelSource {
    FilteredPercent,
    CalibratedStandard,
    CalibratedActual,
}

internal data class AverageFuelSnapshot(
    val distanceKm: Float = 0f,
    val consumedLiters: Float = 0f,
    val idleFuelLiters: Double = 0.0,
    val lastFuelLiters: Float? = null,
    val lastFuelSource: AverageFuelSource? = null,
    val lastTankLiters: Float? = null,
    val lastOdometerKm: UInt? = null,
)

internal class AverageFuelAccumulator {
    private var distanceKm = 0f
    private var consumedLiters = 0f
    private var idleFuelLiters = 0.0
    private var lastFuelLiters: Float? = null
    private var lastFuelSource: AverageFuelSource? = null
    private var lastTankLiters: Float? = null
    private var lastOdometerKm: UInt? = null
    private var lastOdometerSampleMs = 0L
    private var hasOdometerSample = false
    private var requiresFuelRebase = true

    fun restore(snapshot: AverageFuelSnapshot) {
        distanceKm = snapshot.distanceKm.takeIf { it.isFinite() && it >= 0f } ?: 0f
        consumedLiters = snapshot.consumedLiters.takeIf { it.isFinite() && it >= 0f } ?: 0f
        idleFuelLiters = snapshot.idleFuelLiters.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0
        lastFuelLiters = snapshot.lastFuelLiters?.takeIf { it.isFinite() && it >= 0f }
        lastFuelSource = snapshot.lastFuelSource
        lastTankLiters = snapshot.lastTankLiters?.takeIf { it.isFinite() && it > 0f }
        lastOdometerKm = snapshot.lastOdometerKm
        lastOdometerSampleMs = 0L
        hasOdometerSample = false
        requiresFuelRebase = true
    }

    fun snapshot(): AverageFuelSnapshot = AverageFuelSnapshot(
        distanceKm = distanceKm,
        consumedLiters = consumedLiters,
        idleFuelLiters = idleFuelLiters,
        lastFuelLiters = lastFuelLiters,
        lastFuelSource = lastFuelSource,
        lastTankLiters = lastTankLiters,
        lastOdometerKm = lastOdometerKm,
    )

    fun reset() {
        distanceKm = 0f
        consumedLiters = 0f
        idleFuelLiters = 0.0
        lastFuelLiters = null
        lastFuelSource = null
        lastTankLiters = null
        lastOdometerKm = null
        lastOdometerSampleMs = 0L
        hasOdometerSample = false
        requiresFuelRebase = true
    }

    fun onFuelSample(
        litersNow: Float,
        baselinePercentNow: Float,
        tankLiters: Float,
        source: AverageFuelSource,
    ): Float {
        if (!litersNow.isFinite() || litersNow < 0f || !tankLiters.isFinite() || tankLiters <= 0f) return 0f
        val configurationChanged = lastFuelSource != source ||
            lastTankLiters == null ||
            kotlin.math.abs(lastTankLiters!! - tankLiters) > 0.01f
        var refueledThisStep = 0f
        if (!requiresFuelRebase && !configurationChanged) {
            val step = TripFuelAccounting.applyFuelCalibratedLitersStep(
                currentConsumedLiters = consumedLiters,
                lastCalibratedLiters = lastFuelLiters,
                litersNow = litersNow,
                baselinePercentNow = baselinePercentNow,
                tankLiters = tankLiters,
            )
            consumedLiters = step.consumedLiters
            refueledThisStep = step.refueledLitersThisStep
        }
        lastFuelLiters = litersNow
        lastFuelSource = source
        lastTankLiters = tankLiters
        requiresFuelRebase = false
        return refueledThisStep
    }

    fun onOdometerSample(newValue: UInt, nowElapsedMs: Long): Float {
        val previous = lastOdometerKm
        var acceptedDeltaKm = 0f
        if (hasOdometerSample && previous != null && newValue >= previous) {
            val deltaKm = (newValue - previous).toFloat()
            val sampleGapMs = nowElapsedMs - lastOdometerSampleMs
            if (deltaKm > 0f &&
                deltaKm <= MAX_ODOMETER_DELTA_KM &&
                sampleGapMs >= 0L &&
                sampleGapMs <= MAX_ODOMETER_GAP_MS
            ) {
                acceptedDeltaKm = deltaKm
                distanceKm += deltaKm
            }
        }
        lastOdometerKm = newValue
        lastOdometerSampleMs = nowElapsedMs
        hasOdometerSample = true
        return acceptedDeltaKm
    }

    fun addIdleFuel(deltaLiters: Double) {
        if (!deltaLiters.isFinite() || deltaLiters <= 0.0) return
        idleFuelLiters += deltaLiters
    }

    fun averageLitersPer100Km(ignoreIdleFuel: Boolean): Float? {
        if (distanceKm < MIN_AVERAGE_DISTANCE_KM) return null
        val effectiveFuel = if (ignoreIdleFuel) {
            (consumedLiters - idleFuelLiters).coerceAtLeast(0.0)
        } else {
            consumedLiters.toDouble()
        }
        if (effectiveFuel <= 0.0) return null
        val average = (effectiveFuel / distanceKm) * 100.0
        return average.toFloat().takeIf { it.isFinite() && it > 0f && it < 50f }
    }

    private companion object {
        const val MIN_AVERAGE_DISTANCE_KM = 5f
        const val MAX_ODOMETER_DELTA_KM = 5f
        const val MAX_ODOMETER_GAP_MS = 60_000L
    }
}
