package vad.dashing.tbox.trip

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class TripStatsTrackerTest {

    @Test
    fun motionSamplesAccumulateMovingIdleAndMaxMetrics() {
        val tracker = TripStatsTracker(nowWallMs = 1_000_000L)

        // Initial sample establishes lastSampleElapsedMs
        tracker.onMotionSample(nowElapsedMs = 10_000L, isEngineRunning = true, speedKmh = 0f, rpm = 800f)
        // 4 seconds idling
        tracker.onMotionSample(nowElapsedMs = 14_000L, isEngineRunning = true, speedKmh = 0.5f, rpm = 850f)
        // 6 seconds moving
        tracker.onMotionSample(nowElapsedMs = 20_000L, isEngineRunning = true, speedKmh = 82.5f, rpm = 3200f)
        // 5 seconds moving faster
        tracker.onMotionSample(nowElapsedMs = 25_000L, isEngineRunning = true, speedKmh = 110.0f, rpm = 4100f)
        // Gap > MAX_SAMPLE_GAP_MS (10s) must be ignored for duration accumulation
        tracker.onMotionSample(nowElapsedMs = 45_000L, isEngineRunning = true, speedKmh = 50.0f, rpm = 2000f)

        assertEquals(11L, tracker.tripMovingDurationSeconds())
        assertEquals(4L, tracker.tripIdleDurationSeconds())
        assertEquals(110.0f, tracker.tripMaxSpeedKmh()!!, 0.01f)
        assertEquals(4100f, tracker.tripMaxRpm()!!, 0.01f)

        assertEquals(11L, tracker.manualTripMovingDurationSeconds())
        assertEquals(4L, tracker.manualTripIdleDurationSeconds())
        assertEquals(110.0f, tracker.manualTripMaxSpeedKmh()!!, 0.01f)
    }

    @Test
    fun temperatureMaxTrackingIgnoresOutliers() {
        val tracker = TripStatsTracker(nowWallMs = 1_000_000L)

        tracker.onEngineTemperatureSample(75f)
        tracker.onEngineTemperatureSample(92f)
        tracker.onEngineTemperatureSample(88f)
        tracker.onEngineTemperatureSample(999f) // out of -50..200

        tracker.onGearboxTemperatureSample(60)
        tracker.onGearboxTemperatureSample(84)
        tracker.onGearboxTemperatureSample(79)
        tracker.onGearboxTemperatureSample(-99) // out of -50..250

        assertEquals(92f, tracker.tripMaxEngineTemp()!!, 0.01f)
        assertEquals(84, tracker.tripMaxGearboxTemp())
    }

    @Test
    fun tripAndManualTripResetIndependently() {
        val tracker = TripStatsTracker(nowWallMs = 1_000_000L)
        tracker.onMotionSample(nowElapsedMs = 1_000L, isEngineRunning = true, speedKmh = 60f, rpm = 2500f)
        tracker.onMotionSample(nowElapsedMs = 6_000L, isEngineRunning = true, speedKmh = 95f, rpm = 3600f)
        tracker.onEngineTemperatureSample(90f)
        tracker.onGearboxTemperatureSample(75)

        // Reset auto trip only
        tracker.resetTrip(
            nowWallMs = 2_000_000L,
            overallConsumedFuelLiters = 50f,
            overallIdleFuelLiters = 5.0,
        )

        assertEquals(2_000_000L, tracker.tripStartTimeMs())
        assertEquals(0L, tracker.tripMovingDurationSeconds())
        assertNull(tracker.tripMaxSpeedKmh())
        assertNull(tracker.tripMaxRpm())
        assertNull(tracker.tripMaxEngineTemp())
        assertNull(tracker.tripMaxGearboxTemp())

        // Manual trip keeps accumulated stats
        assertEquals(5L, tracker.manualTripMovingDurationSeconds())
        assertEquals(95f, tracker.manualTripMaxSpeedKmh()!!, 0.01f)

        // Fuel delta since auto trip reset
        val tripFuel = tracker.tripFuelConsumedLiters(
            overallConsumedFuelLiters = 54.5f,
            overallIdleFuelLiters = 5.5,
            ignoreIdleFuel = true,
            tripDistanceKm = 40f,
            overallAvgFuelL100km = 9.0f,
        )
        assertNotNull(tripFuel)
        assertEquals(4.0f, tripFuel!!, 0.01f)

        val avgFuel = tracker.tripAverageFuelL100km(
            overallConsumedFuelLiters = 54.5f,
            overallIdleFuelLiters = 5.5,
            ignoreIdleFuel = true,
            tripDistanceKm = 40f,
            overallAvgFuelL100km = 9.0f,
        )
        assertEquals(10.0f, avgFuel!!, 0.01f)

        // Reset manual trip
        tracker.resetManualTrip(
            nowWallMs = 3_000_000L,
            overallConsumedFuelLiters = 54.5f,
            overallIdleFuelLiters = 5.5,
        )
        assertEquals(0L, tracker.manualTripMovingDurationSeconds())
        assertEquals(60L, tracker.manualTripDurationSeconds(3_060_000L))
        assertNull(tracker.manualTripMaxSpeedKmh())
    }

    @Test
    fun averageSpeedCalculationAndSnapshotRoundTrip() {
        assertNull(TripStatsTracker.averageSpeedKmh(distanceKm = 0.01f, durationSeconds = 100L))
        assertNull(TripStatsTracker.averageSpeedKmh(distanceKm = 10f, durationSeconds = 2L))
        assertEquals(60f, TripStatsTracker.averageSpeedKmh(distanceKm = 30f, durationSeconds = 1800L)!!, 0.01f)

        val original = TripStatsTracker(nowWallMs = 1_234_000L)
        original.onMotionSample(1_000L, isEngineRunning = true, speedKmh = 72f, rpm = 2200f)
        original.onMotionSample(5_000L, isEngineRunning = true, speedKmh = 80f, rpm = 2600f)
        original.onEngineTemperatureSample(89f)
        original.onGearboxTemperatureSample(71)

        val restored = TripStatsTracker()
        restored.restore(original.snapshot(), fallbackNowWallMs = 999L)
        assertEquals(original.snapshot(), restored.snapshot())
    }

    @Test
    fun tripReportHooksTrackEngineStartsStopsOutsideTemperatureAndRefuels() {
        val tracker = TripStatsTracker(nowWallMs = 1_000_000L)
        tracker.onEngineStarted()
        tracker.onMotionSample(1_000L, isEngineRunning = true, speedKmh = 0f, rpm = 800f)
        tracker.onMotionSample(3_000L, isEngineRunning = true, speedKmh = 0f, rpm = 800f)
        tracker.onMotionSample(5_000L, isEngineRunning = true, speedKmh = 30f, rpm = 1500f)
        tracker.onEngineStopped(5_000_000L)
        tracker.onOutsideTemperatureSample(18f)
        tracker.onOutsideTemperatureSample(20.5f)
        tracker.onOutsideTemperatureSample(17.25f)
        tracker.onOutsideTemperatureSample(999f)
        tracker.onRefuel(10f)
        tracker.onRefuel(5.5f)
        tracker.onRefuel(-1f)

        assertEquals(1, tracker.tripEngineStartCount())
        assertEquals(5_000_000L, tracker.tripEndTimeMs())
        assertEquals(4L, tracker.tripEngineRunningDurationSeconds())
        assertEquals(17.25f, tracker.tripMinOutsideTempC()!!, 0.001f)
        assertEquals(20.5f, tracker.tripMaxOutsideTempC()!!, 0.001f)
        assertEquals(15.5f, tracker.tripRefueledLiters(), 0.001f)
        assertEquals(2, tracker.tripRefuelCount())

        val restored = TripStatsTracker()
        restored.restore(tracker.snapshot(), fallbackNowWallMs = 999L)
        assertEquals(tracker.snapshot(), restored.snapshot())

        // A new engine start clears the completed-trip timestamp and counts the new start.
        tracker.onEngineStarted()
        assertEquals(2, tracker.tripEngineStartCount())
        assertEquals(0L, tracker.tripEndTimeMs())

        // Resetting a trip while the engine is already running includes that start.
        tracker.resetTrip(
            nowWallMs = 2_000_000L,
            overallConsumedFuelLiters = 50f,
            overallIdleFuelLiters = 5.0,
            engineRunningAtReset = true,
        )
        assertEquals(1, tracker.tripEngineStartCount())
        assertEquals(0f, tracker.tripRefueledLiters(), 0.001f)
        assertEquals(0, tracker.tripRefuelCount())
        assertNull(tracker.tripMinOutsideTempC())
        assertNull(tracker.tripMaxOutsideTempC())
        assertEquals(0L, tracker.tripEndTimeMs())
    }
}
