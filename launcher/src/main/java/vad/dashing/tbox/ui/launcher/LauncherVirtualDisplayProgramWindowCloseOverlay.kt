package vad.dashing.tbox.ui.launcher

import android.content.Context
import android.graphics.PixelFormat
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import vad.dashing.tbox.LauncherHomeActivity
import vad.dashing.tbox.LauncherHomeActivityHolder
import vad.dashing.tbox.R
import kotlin.math.roundToInt

/**
 * Small close button for a desktop program window. It is a TYPE_APPLICATION_OVERLAY window:
 * the VD SurfaceView uses setZOrderOnTop(true), so an ordinary Compose child would be covered
 * by the application surface. It appears on window opening, hides after five seconds without
 * touch activity (the same inactivity policy as the split/free-window handles) and reappears
 * on the next touch inside the window.
 */
internal object LauncherVirtualDisplayProgramWindowCloseOverlay {
    private const val TAG = "VdProgramWindowClose"
    private const val INACTIVITY_HIDE_DELAY_MS = 5_000L
    private const val WINDOW_SIZE_DP = 32f
    private const val PAINT_SIZE_DP = 26f
    private const val EDGE_MARGIN_DP = 6f

    private data class Entry(
        val windowId: String,
        val generation: Long,
        var activity: LauncherHomeActivity,
        var bounds: Rect,
        var useDarkTheme: Boolean,
    ) {
        val window = ManagedComposeOverlayWindow("VdProgramWindowClose_${windowId.take(12)}")
    }

    private val entries = linkedMapOf<String, Entry>()
    private val closingGenerations = mutableMapOf<String, Long>()
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var lastInteractionAtMs = 0L

    private val hideRunnable = Runnable {
        entries.values.forEach { it.window.hide() }
    }

    fun updateWindow(
        context: Context,
        windowId: String,
        generation: Long,
        bounds: Rect,
        useDarkTheme: Boolean,
    ) {
        if (bounds.isEmpty) {
            hideForWindow(windowId)
            return
        }
        val closingGeneration = closingGenerations[windowId]
        if (closingGeneration != null) {
            if (closingGeneration == generation) return
            closingGenerations.remove(windowId)
        }
        val activity = LauncherHomeActivityHolder.instance
            ?: (context as? LauncherHomeActivity)
            ?: return
        val existing = entries[windowId]
        if (existing == null || existing.generation != generation) {
            existing?.window?.hide()
            val entry = Entry(
                windowId = windowId,
                generation = generation,
                activity = activity,
                bounds = Rect(bounds),
                useDarkTheme = useDarkTheme,
            )
            entries[windowId] = entry
            if (showEntry(entry)) {
                revealAndScheduleHide()
            } else {
                entries.remove(windowId)
            }
            return
        }
        existing.activity = activity
        existing.bounds = Rect(bounds)
        existing.useDarkTheme = useDarkTheme
        if (existing.window.isShowing) {
            updateEntryLayout(existing)
        }
        // Do not call showEntry() here: an update after the inactivity hide must not undo it.
    }

    fun hideForWindow(windowId: String) {
        val entry = entries.remove(windowId) ?: return
        entry.window.hide()
        if (entries.isEmpty()) {
            mainHandler.removeCallbacks(hideRunnable)
            lastInteractionAtMs = 0L
        }
    }

    fun hideAll() {
        mainHandler.removeCallbacks(hideRunnable)
        entries.values.forEach { it.window.hide() }
        entries.clear()
        closingGenerations.clear()
        lastInteractionAtMs = 0L
    }

    fun onUserInteraction(actionMasked: Int = MotionEvent.ACTION_DOWN) {
        if (entries.isEmpty()) return
        val now = SystemClock.uptimeMillis()
        if (!shouldResetSplitHandleInactivityTimer(
                actionMasked = actionMasked,
                currentlyVisible = entries.values.any { it.window.isShowing },
                elapsedSinceLastInteractionMs = now - lastInteractionAtMs,
            )
        ) {
            return
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            revealAndScheduleHide(now)
        } else {
            mainHandler.post {
                if (entries.isNotEmpty()) revealAndScheduleHide(SystemClock.uptimeMillis())
            }
        }
    }

    private fun revealAndScheduleHide(nowMs: Long = SystemClock.uptimeMillis()) {
        if (entries.isEmpty()) return
        lastInteractionAtMs = nowMs
        mainHandler.removeCallbacks(hideRunnable)
        entries.values.forEach { entry ->
            if (!entry.window.isShowing) showEntry(entry)
        }
        mainHandler.postDelayed(hideRunnable, INACTIVITY_HIDE_DELAY_MS)
    }

    private fun showEntry(entry: Entry): Boolean {
        val metrics = entry.activity.resources.displayMetrics
        val (x, y, widthPx, heightPx) = computeGeometry(entry, metrics.density)
        val params = createParams(widthPx, heightPx, x, y)
        val shown = entry.window.show(
            context = entry.activity,
            params = params,
            viewModelStoreOwner = entry.activity,
            content = {
                ProgramWindowCloseButtonContent(
                    windowId = entry.windowId,
                    useDarkTheme = entry.useDarkTheme,
                )
            },
        )
        if (!shown) {
            android.util.Log.w(TAG, "Failed to show close button for window=${entry.windowId}")
        }
        return shown
    }

    private fun updateEntryLayout(entry: Entry) {
        val view = entry.window.composeView ?: return
        val params = view.layoutParams as? WindowManager.LayoutParams ?: return
        val metrics = entry.activity.resources.displayMetrics
        val (x, y, widthPx, heightPx) = computeGeometry(entry, metrics.density)
        if (params.x == x && params.y == y &&
            params.width == widthPx && params.height == heightPx
        ) {
            return
        }
        params.x = x
        params.y = y
        params.width = widthPx
        params.height = heightPx
        val wm = entry.activity.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        runCatching { wm.updateViewLayout(view, params) }
    }

    private fun computeGeometry(entry: Entry, density: Float): ButtonGeometry {
        val widthPx = (WINDOW_SIZE_DP * density).roundToInt().coerceAtLeast(1)
        val marginPx = (EDGE_MARGIN_DP * density).roundToInt().coerceAtLeast(0)
        val bounds = entry.bounds
        val x = (bounds.left + marginPx)
            .coerceAtMost((bounds.right - widthPx).coerceAtLeast(bounds.left))
        val y = (bounds.top + marginPx)
            .coerceAtMost((bounds.bottom - widthPx).coerceAtLeast(bounds.top))
        return ButtonGeometry(x, y, widthPx, widthPx)
    }

    private data class ButtonGeometry(
        val x: Int,
        val y: Int,
        val width: Int,
        val height: Int,
    )

    private fun createParams(
        widthPx: Int,
        heightPx: Int,
        x: Int,
        y: Int,
    ): WindowManager.LayoutParams {
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
        return WindowManager.LayoutParams(
            widthPx,
            heightPx,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            this.x = x
            this.y = y
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
        }
    }

    private fun closeFromButton(windowId: String) {
        val entry = entries.remove(windowId) ?: return
        closingGenerations[windowId] = entry.generation
        mainHandler.removeCallbacks(hideRunnable)
        entry.window.hide()
        if (entries.isEmpty()) {
            lastInteractionAtMs = 0L
        }
        LauncherVirtualDisplayManager.closeProgramWindow(windowId, dismissTask = true)
    }

    @Composable
    private fun ProgramWindowCloseButtonContent(
        windowId: String,
        useDarkTheme: Boolean,
    ) {
        val description = stringResource(R.string.program_window_close_app)
        val latestWindowId by rememberUpdatedState(windowId)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .semantics { contentDescription = description }
                .pointerInput(windowId) {
                    detectTapGestures {
                        closeFromButton(latestWindowId)
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(modifier = Modifier.size(PAINT_SIZE_DP.dp)) {
                val centerPoint = center
                val radius = size.minDimension / 2f
                drawCircle(
                    color = if (useDarkTheme) Color(0xD08A8F98) else Color(0xD0707680),
                    radius = radius,
                    center = centerPoint,
                )
                val arm = radius * 0.36f
                val stroke = 2.2.dp.toPx()
                drawLine(
                    color = Color.White,
                    start = Offset(centerPoint.x - arm, centerPoint.y - arm),
                    end = Offset(centerPoint.x + arm, centerPoint.y + arm),
                    strokeWidth = stroke,
                    cap = StrokeCap.Round,
                )
                drawLine(
                    color = Color.White,
                    start = Offset(centerPoint.x + arm, centerPoint.y - arm),
                    end = Offset(centerPoint.x - arm, centerPoint.y + arm),
                    strokeWidth = stroke,
                    cap = StrokeCap.Round,
                )
            }
        }
    }
}
