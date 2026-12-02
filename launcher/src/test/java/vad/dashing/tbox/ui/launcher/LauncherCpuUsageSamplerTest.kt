package vad.dashing.tbox.ui.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LauncherCpuUsageSamplerTest {

    private fun ticks(vararg busyIdle: Pair<Long, Long>): Map<Int, CpuCoreTicks> =
        busyIdle.mapIndexed { i, (b, idle) -> i to CpuCoreTicks(b, idle) }.toMap()

    @Test
    fun allCoresOnline_averagesOverAllCores() {
        val prev = ticks(*Array(8) { 0L to 0L })
        // 4 cores fully busy, 4 idle over 100 ticks -> 50%
        val curr = ticks(*Array(8) { i -> if (i < 4) 100L to 0L else 0L to 100L })
        assertEquals(50, computeAllCoresUsagePercent(prev, curr, 8))
    }

    @Test
    fun isolatedCoresWithFrozenCounters_countAsIdle() {
        val prev = ticks(*Array(8) { 0L to 0L })
        // CPU 0-5 fully busy, CPU 6-7 frozen (isolated/offline) -> 6/8 = 75%
        val curr = ticks(*Array(8) { i -> if (i < 6) 100L to 0L else 0L to 0L })
        assertEquals(75, computeAllCoresUsagePercent(prev, curr, 8))
    }

    @Test
    fun offlineCoresMissingFromProcStat_countAsIdle() {
        val prev = ticks(*Array(6) { 0L to 0L })
        val curr = ticks(*Array(6) { 100L to 0L })
        // Only 6 lines in /proc/stat, but 8 physical cores -> 75%, not 100%
        assertEquals(75, computeAllCoresUsagePercent(prev, curr, 8))
    }

    @Test
    fun counterResetAfterHotplug_isTreatedAsIdle() {
        val prev = ticks(50L to 50L, 500L to 500L)
        val curr = ticks(100L to 100L, 10L to 10L)
        // core0: 50 busy of 100; core1 reset -> 0 busy. 50 / (100 * 2) = 25%
        assertEquals(25, computeAllCoresUsagePercent(prev, curr, 2))
    }

    @Test
    fun noTicksElapsed_returnsNull() {
        val snap = ticks(10L to 10L)
        assertNull(computeAllCoresUsagePercent(snap, snap, 8))
    }

    @Test
    fun parsePerCoreCpuTicks_ignoresAggregateLine() {
        val parsed = parsePerCoreCpuTicks(
            listOf(
                "cpu  1000 0 1000 8000 0 0 0 0 0 0",
                "cpu0 10 1 2 100 3 4 5 6 0 0",
                "cpu7 1 0 0 9 0 0 0 0",
            ),
        )
        assertEquals(setOf(0, 7), parsed.keys)
        assertEquals(CpuCoreTicks(busy = 10 + 1 + 2 + 4 + 5 + 6, idle = 103), parsed[0])
        assertEquals(CpuCoreTicks(busy = 1, idle = 9), parsed[7])
    }

    @Test
    fun parseCpuRangeCount_handlesSysfsFormats() {
        assertEquals(8, parseCpuRangeCount("0-7\n"))
        assertEquals(6, parseCpuRangeCount("0-3,6-7"))
        assertEquals(1, parseCpuRangeCount("0"))
        assertEquals(0, parseCpuRangeCount("garbage"))
    }

    @Test
    fun loadAvgFallback_dividesByAllCores() {
        assertEquals(25, loadAvgUsagePercent(2.0f, 8))
        assertNull(loadAvgUsagePercent(null, 8))
    }

    @Test
    fun topBarCpuDisplayPercent_optionallyDividesByEight() {
        assertEquals(84, topBarCpuDisplayPercent(84, averageByCores = false))
        assertEquals(10, topBarCpuDisplayPercent(84, averageByCores = true))
    }

    @Test
    fun sampler_firstCallIsBaseline_thenUsesTotalCoreCount() {
        var lines = listOf("cpu0 0 0 0 0", "cpu1 0 0 0 0")
        val sampler = LauncherCpuUsageSampler(
            statReader = { lines },
            totalCoresProvider = { 8 },
            loadAvgReader = { null },
        )
        assertNull(sampler.sample())
        lines = listOf("cpu0 100 0 0 0", "cpu1 100 0 0 0")
        // 2 online cores fully busy out of 8 physical -> 25%
        assertEquals(25, sampler.sample())
    }

    @Test
    fun sampler_fallsBackToLoadAvgWhenProcStatUnreadable() {
        val sampler = LauncherCpuUsageSampler(
            statReader = { null },
            totalCoresProvider = { 8 },
            loadAvgReader = { 4.0f },
        )
        assertEquals(50, sampler.sample())
    }
}
