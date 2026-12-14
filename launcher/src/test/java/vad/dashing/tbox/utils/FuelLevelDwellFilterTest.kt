package vad.dashing.tbox.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FuelLevelDwellFilterTest {
    @Test
    fun emitsOnlyAfterFifteenStableSeconds() {
        val filter = FuelLevelDwellFilter()

        assertNull(filter.addValue(50u, 0L))
        assertNull(filter.addValue(50u, 14_999L))
        assertEquals(50u, filter.addValue(50u, 15_000L))
    }

    @Test
    fun valueChangeRestartsDwell() {
        val filter = FuelLevelDwellFilter()

        assertNull(filter.addValue(50u, 0L))
        assertNull(filter.addValue(49u, 14_000L))
        assertNull(filter.addValue(49u, 28_999L))
        assertEquals(49u, filter.addValue(49u, 29_000L))
    }

    @Test
    fun resetRequiresNewStableInterval() {
        val filter = FuelLevelDwellFilter()
        filter.addValue(50u, 0L)
        assertEquals(50u, filter.addValue(50u, 15_000L))

        filter.reset()

        assertNull(filter.addValue(50u, 16_000L))
        assertEquals(50u, filter.addValue(50u, 31_000L))
    }
}
