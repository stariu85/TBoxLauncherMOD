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
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import vad.dashing.tbox.LauncherHomeActivity
import vad.dashing.tbox.LauncherHomeActivityHolder
import vad.dashing.tbox.R
import kotlin.math.roundToInt

/**
 * Window controls for a desktop program window: a close cross in the top-left corner and an
 * "open in the work area" square in the top-right corner. They live in TYPE_APPLICATION_OVERLAY
 * windows because the VD SurfaceView uses setZOrderOnTop(true), so ordinary Compose children
 * would be covered by the application surface. They appear when the window opens, hide after
 * five seconds without touch activity and reappear on the next touch inside the window.
 */
internal object LauncherVirtualDisplayProgramWindowCloseOverlay {
    private const val TAG = "VdProgramWindowClose"
    private const val INACTIVITY_HIDE_DELAY_MS = 5_000L

    private class Entry(
        val windowId: String,
        val generation: Long,
        var activity: LauncherHomeActivity,
        var bounds: Rect,
        var useDarkTheme: Boolean,
    ) {
        val closeWindow = ManagedComposeOverlayWindow("VdProgramWindowClose_${windowId.take(12)}")
        val expandWindow = ManagedComposeOverlayWindow("VdProgramWindowExpand_${windowId.take(12)}")

        val isShowing: Boolean
            get() = closeWindow.isShowing || expandWindow.isShowing

        fun hide() {
            closeWindow.hide()
            expandWindow.hide()
        }
    }

    private val entries = linkedMapOf<String, Entry>()
    private val closingGenerations = mutableMapOf<String, Long>()
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var lastInteractionAtMs = 0L

    @Volatile
    private var desktopPageScrolling = false

    private val hideRunnable = Runnable {
        entries.values.forEach { it.hide() }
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
            existing?.hide()
            val entry = Entry(
                windowId = windowId,
                generation = generation,
                activity = activity,
                bounds = Rect(bounds),
                useDarkTheme = useDarkTheme,
            )
            entries[windowId] = entry
            if (!desktopPageScrolling) {
                if (showEntry(entry)) {
                    revealAndScheduleHide()
                } else {
                    entries.remove(windowId)
                }
            }
            return
        }
        existing.activity = activity
        existing.bounds = Rect(bounds)
        existing.useDarkTheme = useDarkTheme
        if (existing.isShowing) {
            updateEntryLayout(existing)
        }
        // Do not call showEntry() here: an update after the inactivity hide must not undo it.
    }

    fun hideForWindow(windowId: String) {
        val entry = entries.remove(windowId) ?: return
        entry.hide()
        if (entries.isEmpty()) {
            mainHandler.removeCallbacks(hideRunnable)
            lastInteractionAtMs = 0L
        }
    }

    fun setDesktopPageScrolling(scrolling: Boolean) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            applyDesktopPageScrolling(scrolling)
        } else {
            mainHandler.post { applyDesktopPageScrolling(scrolling) }
        }
    }

    private fun applyDesktopPageScrolling(scrolling: Boolean) {
        if (desktopPageScrolling == scrolling) return
        desktopPageScrolling = scrolling
        if (scrolling) {
            mainHandler.removeCallbacks(hideRunnable)
            entries.values.forEach { it.hide() }
        }
    }

    fun hideAll() {
        desktopPageScrolling = false
        mainHandler.removeCallbacks(hideRunnable)
        entries.values.forEach { it.hide() }
        entries.clear()
        closingGenerations.clear()
        lastInteractionAtMs = 0L
    }

    fun onUserInteraction(actionMasked: Int = MotionEvent.ACTION_DOWN) {
        if (desktopPageScrolling || entries.isEmpty()) return
        val now = SystemClock.uptimeMillis()
        if (!shouldResetSplitHandleInactivityTimer(
                actionMasked = actionMasked,
                currentlyVisible = entries.values.any { it.isShowing },
                elapsedSinceLastInteractionMs = now - lastInteractionAtMs,
            )
        ) {
            return
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            revealAndScheduleHide(now)
        } else {
            mainHandler.post {
                if (!desktopPageScrolling && entries.isNotEmpty()) {
                    revealAndScheduleHide(SystemClock.uptimeMillis())
                }
            }
        }
    }

    private fun revealAndScheduleHide(nowMs: Long = SystemClock.uptimeMillis()) {
        if (desktopPageScrolling || entries.isEmpty()) return
        lastInteractionAtMs = nowMs
        mainHandler.removeCallbacks(hideRunnable)
        entries.values.forEach { entry ->
            if (!entry.isShowing) showEntry(entry)
        }
        mainHandler.postDelayed(hideRunnable, INACTIVITY_HIDE_DELAY_MS)
    }

    private fun showEntry(entry: Entry): Boolean {
        val density = entry.activity.resources.displayMetrics.density
        val closeGeometry = computeGeometry(entry.bounds, density, alignEnd = false)
        val expandGeometry = computeGeometry(entry.bounds, density, alignEnd = true)
        val closeShown = entry.closeWindow.show(
            context = entry.activity,
            params = createParams(closeGeometry),
            viewModelStoreOwner = entry.activity,
            content = {
                ProgramWindowControlContent(
                    windowId = entry.windowId,
                    control = VirtualDisplayWindowControl.CLOSE,
                    useDarkTheme = entry.useDarkTheme,
                )
            },
        )
        val expandShown = closeShown && entry.expandWindow.show(
            context = entry.activity,
            params = createParams(expandGeometry),
            viewModelStoreOwner = entry.activity,
            content = {
                ProgramWindowControlContent(
                    windowId = entry.windowId,
                    control = VirtualDisplayWindowControl.OPEN_IN_WORK_AREA,
                    useDarkTheme = entry.useDarkTheme,
                )
            },
        )
        if (!closeShown || !expandShown) {
            android.util.Log.w(TAG, "Failed to show controls for window=${entry.windowId}")
            entry.hide()
        }
        return closeShown && expandShown
    }

    private fun updateEntryLayout(entry: Entry) {
        val density = entry.activity.resources.displayMetrics.density
        updateWindowLayout(
            entry.closeWindow,
            computeGeometry(entry.bounds, density, alignEnd = false),
        )
        updateWindowLayout(
            entry.expandWindow,
            computeGeometry(entry.bounds, density, alignEnd = true),
        )
    }

    private fun updateWindowLayout(
        window: ManagedComposeOverlayWindow,
        geometry: ButtonGeometry,
    ) {
        val view = window.composeView ?: return
        val params = view.layoutParams as? WindowManager.LayoutParams ?: return
        if (params.x == geometry.x && params.y == geometry.y &&
            params.width == geometry.width && params.height == geometry.height
        ) {
            return
        }
        params.x = geometry.x
        params.y = geometry.y
        params.width = geometry.width
        params.height = geometry.height
        val wm = view.context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        runCatching { wm.updateViewLayout(view, params) }
    }

    private fun computeGeometry(
        bounds: Rect,
        density: Float,
        alignEnd: Boolean,
    ): ButtonGeometry {
        val widthPx = (VIRTUAL_DISPLAY_WINDOW_CONTROL_WINDOW_DP * density)
            .roundToInt()
            .coerceAtLeast(1)
        val marginPx = (VIRTUAL_DISPLAY_WINDOW_CONTROL_MARGIN_DP * density)
            .roundToInt()
            .coerceAtLeast(0)
        val maxX = (bounds.right - widthPx).coerceAtLeast(bounds.left)
        val x = if (alignEnd) {
            (bounds.right - marginPx - widthPx).coerceIn(bounds.left, maxX)
        } else {
            (bounds.left + marginPx).coerceIn(bounds.left, maxX)
        }
        val maxY = (bounds.bottom - widthPx).coerceAtLeast(bounds.top)
        val y = (bounds.top + marginPx).coerceIn(bounds.top, maxY)
        return ButtonGeometry(x, y, widthPx, widthPx)
    }

    private data class ButtonGeometry(
        val x: Int,
        val y: Int,
        val width: Int,
        val height: Int,
    )

    private fun createParams(geometry: ButtonGeometry): WindowManager.LayoutParams {
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
        return WindowManager.LayoutParams(
            geometry.width,
            geometry.height,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = geometry.x
            y = geometry.y
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
        }
    }

    private fun closeFromButton(windowId: String) {
        val entry = entries.remove(windowId) ?: return
        closingGenerations[windowId] = entry.generation
        mainHandler.removeCallbacks(hideRunnable)
        entry.hide()
        if (entries.isEmpty()) {
            lastInteractionAtMs = 0L
        }
        LauncherVirtualDisplayManager.closeProgramWindow(windowId, dismissTask = true)
    }

    private fun expandFromButton(windowId: String) {
        val entry = entries[windowId] ?: return
        if (!LauncherVirtualDisplayManager.openProgramWindowInWorkArea(windowId)) {
            android.util.Log.w(TAG, "Could not open program window in work area window=$windowId")
            return
        }
        closingGenerations[windowId] = entry.generation
        entries.remove(windowId)
        mainHandler.removeCallbacks(hideRunnable)
        entry.hide()
        if (entries.isEmpty()) {
            lastInteractionAtMs = 0L
        }
    }

    @Composable
    private fun ProgramWindowControlContent(
        windowId: String,
        control: VirtualDisplayWindowControl,
        useDarkTheme: Boolean,
    ) {
        val description = stringResource(
            when (control) {
                VirtualDisplayWindowControl.CLOSE -> R.string.program_window_close_app
                VirtualDisplayWindowControl.OPEN_IN_WORK_AREA ->
                    R.string.program_window_open_in_work_area
            },
        )
        VirtualDisplayWindowControlButton(
            control = control,
            useDarkTheme = useDarkTheme,
            description = description,
            onClick = {
                when (control) {
                    VirtualDisplayWindowControl.CLOSE -> closeFromButton(windowId)
                    VirtualDisplayWindowControl.OPEN_IN_WORK_AREA -> expandFromButton(windowId)
                }
            },
        )
    }
}
