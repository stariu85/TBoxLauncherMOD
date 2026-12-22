package vad.dashing.tbox.ui.launcher

import android.os.SystemClock
import android.util.Log
import vad.dashing.tbox.DclLogRecorder

internal data class BurstReport(
    val key: String,
    val countInWindow: Int,
    val elapsedMs: Long,
    val windowCompleted: Boolean,
)

/**
 * Pure, low-allocation fixed-window burst detector.
 *
 * Returns a [BurstReport] only when a key reaches [thresholdPerWindow] within [windowMs],
 * hits coarse milestone counts (100, 500, 1000, 2000, ...) inside the same window,
 * or rolls over a completed window whose total exceeded the last reported milestone.
 * Below [thresholdPerWindow], returns `null` so normal traffic produces zero log output.
 */
internal class BurstRateTracker(
    private val windowMs: Long = 1_000L,
    private val thresholdPerWindow: Int = 10,
    private val maxKeys: Int = 128,
) {
    private class Entry(
        var windowStartMs: Long,
        var count: Int = 0,
        var lastReportedCount: Int = 0,
        var lastSeenMs: Long = windowStartMs,
    )

    private val entries = HashMap<String, Entry>()

    fun record(key: String, nowMs: Long): BurstReport? {
        var entry = entries[key]
        if (entry == null) {
            if (entries.size >= maxKeys) {
                evictOldest()
            }
            entry = Entry(
                windowStartMs = nowMs,
                count = 1,
                lastReportedCount = 0,
                lastSeenMs = nowMs,
            )
            entries[key] = entry
            return if (1 >= thresholdPerWindow) {
                entry.lastReportedCount = 1
                BurstReport(
                    key = key,
                    countInWindow = 1,
                    elapsedMs = 0L,
                    windowCompleted = false,
                )
            } else {
                null
            }
        }

        val elapsed = nowMs - entry.windowStartMs
        if (elapsed < 0L || elapsed >= windowMs) {
            val completedReport = if (
                entry.count >= thresholdPerWindow &&
                entry.count > entry.lastReportedCount
            ) {
                BurstReport(
                    key = key,
                    countInWindow = entry.count,
                    elapsedMs = elapsed.coerceAtLeast(0L),
                    windowCompleted = true,
                )
            } else {
                null
            }
            entry.windowStartMs = nowMs
            entry.count = 1
            entry.lastReportedCount = 0
            entry.lastSeenMs = nowMs
            return completedReport
        }

        entry.count += 1
        entry.lastSeenMs = nowMs
        val count = entry.count
        if (count == thresholdPerWindow || isMilestoneCount(count, thresholdPerWindow)) {
            entry.lastReportedCount = count
            return BurstReport(
                key = key,
                countInWindow = count,
                elapsedMs = elapsed,
                windowCompleted = false,
            )
        }
        return null
    }

    fun reset() {
        entries.clear()
    }

    private fun isMilestoneCount(count: Int, threshold: Int): Boolean {
        if (count <= threshold) return false
        return count == 100 || count == 500 || count % 1_000 == 0
    }

    private fun evictOldest() {
        var oldestKey: String? = null
        var oldestMs = Long.MAX_VALUE
        for ((k, v) in entries) {
            if (v.lastSeenMs < oldestMs) {
                oldestMs = v.lastSeenMs
                oldestKey = k
            }
        }
        if (oldestKey != null) {
            entries.remove(oldestKey)
        }
    }
}

/**
 * Lightweight, silent-by-default monitor that flags Binder/callback bursts
 * (AppWidget updates, MediaSession callbacks, NotificationListener, Accessibility events,
 * LauncherVdPauseActivity lifecycle loops) when a source exceeds 10 events/second.
 */
internal object LauncherBinderStormMonitor {
    private const val TAG = "BinderStorm"
    private val lock = Any()
    private val tracker = BurstRateTracker(
        windowMs = 1_000L,
        thresholdPerWindow = 10,
        maxKeys = 128,
    )

    fun record(sourceKey: String, detail: String = "") {
        val nowMs = SystemClock.elapsedRealtime()
        val report = synchronized(lock) {
            tracker.record(sourceKey, nowMs)
        } ?: return
        val suffix = if (detail.isNotEmpty()) " $detail" else ""
        val kind = if (report.windowCompleted) "window" else "burst"
        val msg = "BURST($kind) source=${report.key} count=${report.countInWindow} elapsedMs=${report.elapsedMs}$suffix"
        Log.w(TAG, msg)
        DclLogRecorder.log("BINDER_STORM", msg)
    }
}
