package vad.dashing.tbox.trip

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AverageFuelAccumulatorTest {
    @Test
    fun restart_firstFuelAndOdometerSamplesOnlyRebase() {
        val original = AverageFuelAccumulator()
        original.onFuelSample(40f, 70f, 57f, AverageFuelSource.FilteredPercent)
        original.onOdometerSample(1_000u, 0L)

        val restored = AverageFuelAccumulator()
        restored.restore(original.snapshot())
        restored.onFuelSample(39f, 68f, 57f, AverageFuelSource.FilteredPercent)
        val acceptedDistance = restored.onOdometerSample(1_001u, 1_000L)

        assertEquals(0f, acceptedDistance, 1e-4f)
        assertEquals(0f, restored.snapshot().consumedLiters, 1e-4f)
        assertEquals(0f, restored.snapshot().distanceKm, 1e-4f)
        assertEquals(39f, restored.snapshot().lastFuelLiters!!, 1e-4f)
    }

    @Test
    fun tankChange_rebasesWithoutConsumption() {
        val accumulator = AverageFuelAccumulator()
        accumulator.onFuelSample(28.5f, 50f, 57f, AverageFuelSource.FilteredPercent)
        accumulator.onFuelSample(20f, 50f, 40f, AverageFuelSource.FilteredPercent)

        assertEquals(0f, accumulator.snapshot().consumedLiters, 1e-4f)
        assertEquals(20f, accumulator.snapshot().lastFuelLiters!!, 1e-4f)
    }

    @Test
    fun sourceChange_rebasesWithoutConsumption() {
        val accumulator = AverageFuelAccumulator()
        accumulator.onFuelSample(28.5f, 50f, 57f, AverageFuelSource.FilteredPercent)
        accumulator.onFuelSample(27f, 50f, 57f, AverageFuelSource.CalibratedStandard)

        assertEquals(0f, accumulator.snapshot().consumedLiters, 1e-4f)
        assertEquals(27f, accumulator.snapshot().lastFuelLiters!!, 1e-4f)
    }

    @Test
    fun odometerJumpAndGap_doNotAddDistance() {
        val accumulator = AverageFuelAccumulator()
        assertEquals(0f, accumulator.onOdometerSample(1_000u, 0L), 1e-4f)
        assertEquals(0f, accumulator.onOdometerSample(1_500u, 1_000L), 1e-4f)
        assertEquals(1f, accumulator.onOdometerSample(1_501u, 2_000L), 1e-4f)
        assertEquals(0f, accumulator.onOdometerSample(1_502u, 70_000L), 1e-4f)
        assertEquals(0f, accumulator.onOdometerSample(1_400u, 71_000L), 1e-4f)

        assertEquals(1f, accumulator.snapshot().distanceKm, 1e-4f)
        assertEquals(1_400u, accumulator.snapshot().lastOdometerKm)
    }

    @Test
    fun average_isHeldUntilFiveKilometers() {
        val accumulator = AverageFuelAccumulator()
        accumulator.onFuelSample(28.5f, 50f, 57f, AverageFuelSource.FilteredPercent)
        accumulator.onFuelSample(27.93f, 49f, 57f, AverageFuelSource.FilteredPercent)
        accumulator.onOdometerSample(1_000u, 0L)
        repeat(4) { index ->
            accumulator.onOdometerSample((1_001 + index).toUInt(), (index + 1).toLong() * 1_000L)
        }

        assertNull(accumulator.averageLitersPer100Km(ignoreIdleFuel = false))
        accumulator.onOdometerSample(1_005u, 5_000L)
        assertEquals(11.4f, accumulator.averageLitersPer100Km(false)!!, 1e-3f)
    }

    @Test
    fun normalScenario_eightLitersPerHundredKilometers() {
        val accumulator = AverageFuelAccumulator()
        accumulator.onFuelSample(50f, 87.7f, 57f, AverageFuelSource.CalibratedStandard)
        accumulator.onFuelSample(42f, 73.7f, 57f, AverageFuelSource.CalibratedStandard)
        accumulator.onOdometerSample(2_000u, 0L)
        repeat(100) { index ->
            accumulator.onOdometerSample((2_001 + index).toUInt(), (index + 1).toLong() * 1_000L)
        }

        assertEquals(8f, accumulator.averageLitersPer100Km(false)!!, 1e-3f)
    }
}
