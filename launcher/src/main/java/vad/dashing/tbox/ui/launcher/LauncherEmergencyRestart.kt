package vad.dashing.tbox.ui.launcher

import android.content.Context
import android.util.Log
import vad.dashing.tbox.DclLogRecorder
import vad.dashing.tbox.DiagFileLog
import vad.dashing.tbox.LauncherHomeActivityHolder
import vad.dashing.tbox.LauncherSafeMode
import vad.dashing.tbox.LauncherWindowState
import java.util.concurrent.atomic.AtomicBoolean

internal const val FLOATING_HOME_RESTART_HOLD_MS = 3_000L
internal const val FLOATING_HOME_RESTART_PROGRESS_DELAY_MS = 350L
internal const val EDGE_HOME_RESTART_SWIPE_COUNT = 3
internal const val EDGE_HOME_RESTART_WINDOW_MS = 2_000L

internal const val EDGE_GESTURE_SIDE_LEFT = 1
internal const val EDGE_GESTURE_SIDE_RIGHT = 2
internal const val EDGE_GESTURE_SIDE_BOTTOM = 3
internal const val EDGE_GESTURE_SIDE_TOP = 4

internal fun isEdgeHomeRestartSide(side: Int): Boolean =
    side == EDGE_GESTURE_SIDE_LEFT ||
        side == EDGE_GESTURE_SIDE_RIGHT ||
        side == EDGE_GESTURE_SIDE_BOTTOM

/**
 * Tracks repeated Home edge swipes per screen edge and reports when [requiredCount]
 * swipes happen on the same edge within [windowMs].
 */
internal class EdgeHomeSwipeRestartTracker(
    private val requiredCount: Int = EDGE_HOME_RESTART_SWIPE_COUNT,
    private val windowMs: Long = EDGE_HOME_RESTART_WINDOW_MS,
) {
    private val timestampsBySide = mutableMapOf<Int, ArrayDeque<Long>>()

    @Synchronized
    fun recordSwipe(side: Int, nowMs: Long): Boolean {
        val queue = timestampsBySide.getOrPut(side) { ArrayDeque() }
        val last = queue.lastOrNull()
        if (last != null && nowMs < last) {
            queue.clear()
        }
        while (queue.isNotEmpty() && nowMs - queue.first() > windowMs) {
            queue.removeFirst()
        }
        queue.addLast(nowMs)
        if (queue.size >= requiredCount) {
            queue.clear()
            return true
        }
        return false
    }

    @Synchronized
    fun reset(side: Int? = null) {
        if (side == null) {
            timestampsBySide.clear()
        } else {
            timestampsBySide.remove(side)
        }
    }
}

private const val EMERGENCY_RESTART_TAG = "LauncherEmergencyRestart"
private val emergencyRestartInProgress = AtomicBoolean(false)

/**
 * Performs a safe hard restart of the launcher process on explicit user recovery gesture:
 * - logs current UI/overlay flags for diagnostics;
 * - hides stuck blank/screen-off activities;
 * - clears Safe Mode failure counters so the restart does not trip crash-loop protection;
 * - restarts the launcher process via [LauncherSafeMode.restartLauncherProcess].
 */
internal fun triggerEmergencyLauncherRestart(
    context: Context,
    source: String,
): Boolean {
    if (!emergencyRestartInProgress.compareAndSet(false, true)) {
        Log.w(EMERGENCY_RESTART_TAG, "Emergency restart already in progress, ignoring source=$source")
        return false
    }

    val appCtx = context.applicationContext
    val hasSnapshot = runCatching {
        LauncherHomeSnapshotHolder.validSnapshotForCurrentTheme() != null
    }.getOrDefault(false)
    val avmBlankShowing = runCatching { LauncherAvmBlankActivity.isShowing() }.getOrDefault(false)
    val avmBlackShowing = runCatching { LauncherAvmBlackOverlayWindow.isShowing() }.getOrDefault(false)
    val screenOffShowing = runCatching { LauncherScreenOffActivity.isShowing() }.getOrDefault(false)
    val topShadeShowing = runCatching { LauncherTopShadeWindow.isShowing() }.getOrDefault(false)

    val diagMsg = "USER_FORCED_RESTART source=$source " +
        "started=${LauncherHomeActivityHolder.isStarted} " +
        "resumed=${LauncherHomeActivityHolder.isResumed} " +
        "firstDraw=${LauncherHomeActivityHolder.isFirstDrawComplete} " +
        "focused=${LauncherHomeActivityHolder.isWindowFocused} " +
        "hiddenForExternal=${LauncherWindowState.hiddenForExternalApp} " +
        "avmBlank=$avmBlankShowing " +
        "avmBlack=$avmBlackShowing " +
        "screenOff=$screenOffShowing " +
        "topShade=$topShadeShowing " +
        "hasSnapshot=$hasSnapshot"

    Log.w(EMERGENCY_RESTART_TAG, diagMsg)
    runCatching { DiagFileLog.w(EMERGENCY_RESTART_TAG, diagMsg) }
    runCatching { DclLogRecorder.log("RECOVERY", diagMsg) }

    runCatching { LauncherAvmBlankActivity.hide() }
    runCatching { LauncherScreenOffActivity.hide(appCtx) }
    runCatching { LauncherSafeMode.clearSafeModeFlagsForNormalBoot(appCtx) }
    runCatching { DclLogRecorder.flushSync(100L) }
    runCatching { DiagFileLog.flushSync() }

    LauncherSafeMode.restartLauncherProcess(appCtx)
    return true
}
