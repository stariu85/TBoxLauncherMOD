package vad.dashing.tbox.ui.launcher

import java.io.File
import kotlin.math.roundToInt

/**
 * Average CPU load across **all physical cores** (0..100%).
 *
 * The aggregate `cpu ` line of `/proc/stat` effectively averages only over cores whose counters
 * advance. On SM6150 Qualcomm `core_ctl` isolates / offlines idle cores (typically CPU 4–5), and
 * offline cores either disappear from `/proc/stat` or keep frozen counters, so the aggregate
 * percentage is inflated (e.g. 6 busy cores out of 8 would show 100%).
 *
 * This sampler reads per-core `cpuN` lines and divides the total busy time by
 * `windowTicks × totalCores`, where:
 * - `windowTicks` is the largest per-core tick delta in the sampling window (≈ wall-clock ticks);
 * - `totalCores` is the number of physically present cores (`/sys/devices/system/cpu/present`),
 *   independent of how many are online right now.
 *
 * Isolated, offline or missing cores are therefore counted as 100% idle.
 */
internal class LauncherCpuUsageSampler(
    private val statReader: () -> List<String>? = ::readProcStatCpuLines,
    private val totalCoresProvider: () -> Int = ::resolveTotalCpuCoreCount,
    private val loadAvgReader: () -> Float? = ::readLoadAvg1m,
) {
    private var previous: Map<Int, CpuCoreTicks>? = null
    private val totalCores: Int by lazy { runCatching(totalCoresProvider).getOrDefault(1).coerceAtLeast(1) }

    /**
     * Returns the average load over all cores since the previous call, or `null` when only a
     * baseline sample was taken (first call or right after `/proc/stat` became readable again).
     */
    fun sample(): Int? {
        val current = runCatching { statReader() }.getOrNull()
            ?.let(::parsePerCoreCpuTicks)
            .orEmpty()
        if (current.isEmpty()) {
            previous = null
            val load = runCatching { loadAvgReader() }.getOrNull()
            return loadAvgUsagePercent(load, totalCores)
        }
        val prev = previous
        previous = current
        if (prev == null) return null
        val cores = maxOf(totalCores, (current.keys.maxOrNull() ?: -1) + 1)
        return computeAllCoresUsagePercent(prev, current, cores)
    }
}

internal data class CpuCoreTicks(val busy: Long, val idle: Long)

private val WHITESPACE = "\\s+".toRegex()

/** Parses per-core `cpuN ...` lines of `/proc/stat` (the aggregate `cpu ` line is ignored). */
internal fun parsePerCoreCpuTicks(lines: List<String>): Map<Int, CpuCoreTicks> {
    val result = HashMap<Int, CpuCoreTicks>()
    for (line in lines) {
        if (line.length < 4 || !line.startsWith("cpu") || !line[3].isDigit()) continue
        val toks = line.trim().split(WHITESPACE)
        if (toks.size < 5) continue
        val index = toks[0].removePrefix("cpu").toIntOrNull() ?: continue
        fun field(i: Int): Long = toks.getOrNull(i)?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L
        val user = field(1)
        val nice = field(2)
        val system = field(3)
        val idle = field(4)
        val iowait = field(5)
        val irq = field(6)
        val softirq = field(7)
        val steal = field(8)
        result[index] = CpuCoreTicks(
            busy = user + nice + system + irq + softirq + steal,
            idle = idle + iowait,
        )
    }
    return result
}

/**
 * Computes the average load (0..100) over [totalCores] cores between two per-core snapshots.
 * Cores absent from either snapshot, or with frozen / reset counters, contribute zero busy time.
 */
internal fun computeAllCoresUsagePercent(
    prev: Map<Int, CpuCoreTicks>,
    curr: Map<Int, CpuCoreTicks>,
    totalCores: Int,
): Int? {
    var windowTicks = 0L
    val busyDeltas = ArrayList<Long>(curr.size)
    for ((index, now) in curr) {
        val before = prev[index] ?: continue
        // Negative deltas happen after hotplug counter resets or iowait going backwards.
        val busyDelta = (now.busy - before.busy).coerceAtLeast(0L)
        val idleDelta = (now.idle - before.idle).coerceAtLeast(0L)
        val totalDelta = busyDelta + idleDelta
        if (totalDelta > windowTicks) windowTicks = totalDelta
        busyDeltas += busyDelta
    }
    if (windowTicks <= 0L) return null
    val busySum = busyDeltas.sumOf { it.coerceAtMost(windowTicks) }
    val capacity = windowTicks * totalCores.coerceAtLeast(1)
    return (busySum * 100.0 / capacity).roundToInt().coerceIn(0, 100)
}

/** Fallback when `/proc/stat` is unreadable: 1-minute load average divided by all cores. */
internal fun loadAvgUsagePercent(loadAvg1m: Float?, totalCores: Int): Int? {
    val load = loadAvg1m ?: return null
    return ((load / totalCores.coerceAtLeast(1)) * 100f).roundToInt().coerceIn(0, 100)
}

/** Counts cores in a sysfs CPU list such as `0-7`, `0-3,6-7` or `0`. */
internal fun parseCpuRangeCount(spec: String): Int {
    var count = 0
    for (part in spec.trim().split(',')) {
        val p = part.trim()
        if (p.isEmpty()) continue
        val bounds = p.split('-')
        val start = bounds[0].trim().toIntOrNull() ?: return 0
        val end = bounds.getOrNull(1)?.trim()?.toIntOrNull() ?: start
        if (end < start) return 0
        count += end - start + 1
    }
    return count
}

internal fun topBarCpuDisplayPercent(usagePercent: Int, averageByCores: Boolean): Int =
    if (averageByCores) usagePercent / 8 else usagePercent

private fun readProcStatCpuLines(): List<String>? {
    val file = File("/proc/stat")
    if (!file.canRead()) return null
    return file.useLines { lines -> lines.takeWhile { it.startsWith("cpu") }.toList() }
}

private fun readLoadAvg1m(): Float? {
    val file = File("/proc/loadavg")
    if (!file.canRead()) return null
    return file.readText().trim().split(WHITESPACE).firstOrNull()?.toFloatOrNull()
}

private fun resolveTotalCpuCoreCount(): Int {
    val fromSysfs = listOf("present", "possible").firstNotNullOfOrNull { name ->
        runCatching { File("/sys/devices/system/cpu/$name").readText() }
            .getOrNull()
            ?.let(::parseCpuRangeCount)
            ?.takeIf { it > 0 }
    } ?: 0
    return maxOf(fromSysfs, Runtime.getRuntime().availableProcessors(), 1)
}
