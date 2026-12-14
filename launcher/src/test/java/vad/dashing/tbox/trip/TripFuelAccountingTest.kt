package vad.dashing.tbox.trip

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TripFuelAccountingTest {
    private val tank = 57f

    @Test
    fun firstSample_noConsumption() {
        val result = TripFuelAccounting.applyFuelCalibratedLitersStep(
            currentConsumedLiters = 0f,
            lastCalibratedLiters = null,
            litersNow = 28.5f,
            baselinePercentNow = 50f,
            tankLiters = tank,
        )

        assertEquals(0f, result.consumedLiters, 1e-4f)
        assertEquals(28.5f, result.baselineCalibratedLiters, 1e-4f)
        assertFalse(result.refuelDetected)
    }

    @Test
    fun refuel_largeRise_noConsumption() {
        val result = TripFuelAccounting.applyFuelCalibratedLitersStep(
            currentConsumedLiters = 1f,
            lastCalibratedLiters = 17.1f,
            litersNow = 45.6f,
            baselinePercentNow = 80f,
            tankLiters = tank,
        )

        assertEquals(1f, result.consumedLiters, 1e-4f)
        assertTrue(result.refuelDetected)
        assertEquals(28.5f, result.refueledLitersThisStep, 1e-3f)
    }

    @Test
    fun noise_smallDropIgnored() {
        val result = TripFuelAccounting.applyFuelCalibratedLitersStep(
            currentConsumedLiters = 2f,
            lastCalibratedLiters = 28.5f,
            litersNow = 28.45f,
            baselinePercentNow = 49.9f,
            tankLiters = tank,
        )

        assertEquals(2f, result.consumedLiters, 1e-4f)
        assertFalse(result.refuelDetected)
    }

    @Test
    fun consume_dropAccumulates() {
        val result = TripFuelAccounting.applyFuelCalibratedLitersStep(
            currentConsumedLiters = 2f,
            lastCalibratedLiters = 28.5f,
            litersNow = 25.65f,
            baselinePercentNow = 45f,
            tankLiters = tank,
        )

        assertEquals(4.85f, result.consumedLiters, 1e-3f)
        assertFalse(result.refuelDetected)
    }

    @Test
    fun refuel_largeRise_detectionDisabled_notFlagged() {
        val result = TripFuelAccounting.applyFuelCalibratedLitersStep(
            currentConsumedLiters = 1f,
            lastCalibratedLiters = 17.1f,
            litersNow = 45.6f,
            baselinePercentNow = 80f,
            tankLiters = tank,
            detectRefuels = false,
        )

        assertEquals(1f, result.consumedLiters, 1e-4f)
        assertFalse(result.refuelDetected)
    }
}
