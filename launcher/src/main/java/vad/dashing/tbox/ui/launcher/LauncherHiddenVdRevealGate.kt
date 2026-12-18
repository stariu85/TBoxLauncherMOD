package vad.dashing.tbox.ui.launcher

import android.content.Context
import android.os.SystemClock
import android.util.Log
import vad.dashing.tbox.DclLogRecorder
import java.util.concurrent.ConcurrentHashMap

/**
 * Remembers that a non-Activity AppWidget callback was just sent for a package.
 * If that callback actually starts an Activity (for example tapping the widget cover/core),
 * the accessibility window-state event confirms it and the hidden VD slot can be revealed.
 * Play/Pause/Next/Like callbacks do not create a window, so they never trigger the reveal.
 */
internal object LauncherHiddenVdRevealGate {
    private const val TAG = "WidgetHiddenVdReveal"
    private const val WATCH_WINDOW_MS = 5_000L

    private val pendingUntilMs = ConcurrentHashMap<String, Long>()

    fun arm(packageName: String) {
        if (packageName.isBlank()) return
        pendingUntilMs[packageName] = SystemClock.elapsedRealtime() + WATCH_WINDOW_MS
    }

    fun onWindowStateChanged(
        context: Context,
        packageName: String,
        className: String?,
    ) {
        if (packageName.isBlank()) return
        val deadline = pendingUntilMs[packageName] ?: return
        if (SystemClock.elapsedRealtime() > deadline) {
            pendingUntilMs.remove(packageName)
            return
        }
        pendingUntilMs.remove(packageName)
        val revealed = LauncherVirtualDisplayManager.revealHiddenDisplayForPackage(
            context = context,
            packageName = packageName,
        )
        if (revealed) {
            Log.w(TAG, "revealed hidden VD after widget activity launch pkg=$packageName class=$className")
            DclLogRecorder.log(
                "VD",
                "widgetReveal pkg=$packageName class=$className",
            )
        }
    }
}
