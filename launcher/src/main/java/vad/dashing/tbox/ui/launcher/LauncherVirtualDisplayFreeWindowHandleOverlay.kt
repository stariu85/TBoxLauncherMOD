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
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.MutableStateFlow
import vad.dashing.tbox.LauncherHomeActivity
import vad.dashing.tbox.LauncherHomeActivityHolder
import vad.dashing.tbox.R
import vad.dashing.tbox.ui.theme.TboxAppTheme
import kotlin.math.roundToInt

/**
 * Window-manager handles for a free-window virtual display.
 *
 * They live in TRANSLUCENT, NOT_FOCUSABLE overlay windows (the VD SurfaceView itself is
 * rendered with setZOrderOnTop(true), so ordinary Compose children of the launcher would be
 * hidden behind the app). Touches outside these small windows are not intercepted and reach
 * either the app SurfaceView or the exposed launcher desktop.
 */
internal object LauncherVirtualDisplayFreeWindowHandleOverlay {
    private const val DRAG_UPDATE_INTERVAL_MS = 33L
    private const val FADE_IN_DURATION_MS = 250
    private const val FADE_OUT_DURATION_MS = 350

    private enum class HandleKind { MOVE, LEFT, RIGHT, BOTTOM, CLOSE, EXPAND }

    private data class HandleKey(val slot: VirtualDisplaySlot, val kind: HandleKind)

    private class HandleState(val key: HandleKey) {
        val slot: VirtualDisplaySlot get() = key.slot
        val kind: HandleKind get() = key.kind
        val window = ManagedComposeOverlayWindow("VdFreeWindow_${key.slot.name}_${key.kind.name}")
        @Volatile
        var dragging = false
    }

    private val handles = linkedMapOf<HandleKey, HandleState>()
    /** Slots whose close button was pressed: skip their handles until the state revision changes. */
    private val closingSlots = mutableMapOf<VirtualDisplaySlot, Long>()
    private val gestureInProgress = MutableStateFlow(false)
    private val handlesVisible = MutableStateFlow(true)
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var lastInteractionAtMs = 0L

    @Volatile
    private var lastShownSignature: String? = null

    private fun handleFor(slot: VirtualDisplaySlot, kind: HandleKind): HandleState {
        val key = HandleKey(slot, kind)
        return handles.getOrPut(key) { HandleState(key) }
    }

    private val hideHandlesRunnable = Runnable {
        if (handles.values.none { it.dragging }) {
            handlesVisible.value = false
        }
    }

    fun onUserInteraction(actionMasked: Int = MotionEvent.ACTION_DOWN) {
        if (!isAnyHandleShowing()) return
        val now = SystemClock.uptimeMillis()
        if (!shouldResetSplitHandleInactivityTimer(
                actionMasked = actionMasked,
                currentlyVisible = handlesVisible.value,
                elapsedSinceLastInteractionMs = now - lastInteractionAtMs,
            )
        ) {
            return
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            revealAndScheduleHide(now)
        } else {
            mainHandler.post {
                if (isAnyHandleShowing()) {
                    revealAndScheduleHide(SystemClock.uptimeMillis())
                }
            }
        }
    }

    private fun isAnyHandleShowing(): Boolean = handles.values.any { it.window.isShowing }

    private fun revealAndScheduleHide(nowMs: Long = SystemClock.uptimeMillis()) {
        lastInteractionAtMs = nowMs
        mainHandler.removeCallbacks(hideHandlesRunnable)
        handlesVisible.value = true
        mainHandler.postDelayed(hideHandlesRunnable, SPLIT_HANDLE_INACTIVITY_HIDE_DELAY_MS)
    }

    private data class WindowGeometry(
        val slot: VirtualDisplaySlot,
        val packageName: String,
        val bounds: Rect,
    )

    fun update(
        context: Context,
        state: VirtualDisplayUiState,
        workAreaBounds: Rect?,
    ) {
        val draggingHandles = handles.values.filter { it.dragging }
        if (draggingHandles.isNotEmpty()) {
            val visibleSlots = state.visibleVirtualDisplaySlots()
            if (state.mode != VirtualDisplayLayoutMode.FREE_WINDOW ||
                !state.hasAnyVisible ||
                draggingHandles.any { it.slot !in visibleSlots }
            ) {
                hide()
            }
            return
        }
        val activity = LauncherHomeActivityHolder.instance
            ?: (context as? LauncherHomeActivity)
            ?: return
        val allEntries = state.visibleFreeWindowEntries()
        val primaryIsFull = state.freeWindowBounds == null ||
            isFreeWindowFullBounds(
                state.freeWindowBounds,
                state.freeWindowWorkWidth,
                state.freeWindowWorkHeight,
            )
        // A newly launched full-size primary covers older small windows. Do not draw their
        // handles on top of its SurfaceView until the primary is shrunk to reveal them.
        val entries = if (primaryIsFull) {
            allEntries.filter { it.slot == state.primarySlot }
        } else {
            allEntries
        }
        closingSlots.entries.removeAll { it.value != state.revision }
        if (state.mode != VirtualDisplayLayoutMode.FREE_WINDOW ||
            !state.hasAnyVisible ||
            entries.isEmpty() ||
            workAreaBounds == null ||
            workAreaBounds.width() <= 0 ||
            workAreaBounds.height() <= 0
        ) {
            if (state.mode != VirtualDisplayLayoutMode.FREE_WINDOW) {
                closingSlots.clear()
            }
            hide()
            return
        }

        val density = activity.resources.displayMetrics.density
        val (minWidth, minHeight) = resolveFreeWindowMinSizePx(
            density * LauncherDevScaleState.scale,
        )
        val workWidth = state.freeWindowWorkWidth.takeIf { it > 0 } ?: workAreaBounds.width()
        val workHeight = state.freeWindowWorkHeight.takeIf { it > 0 } ?: workAreaBounds.height()
        val windows = entries.mapNotNull { entry ->
            if (entry.slot in closingSlots) return@mapNotNull null
            if (entry.packageName.isBlank()) return@mapNotNull null
            val localBounds = resolveFreeWindowBounds(
                bounds = entry.bounds,
                workWidth = workWidth,
                workHeight = workHeight,
                minWidth = minWidth,
                minHeight = minHeight,
            ) ?: return@mapNotNull null
            WindowGeometry(
                slot = entry.slot,
                packageName = entry.packageName,
                bounds = Rect(
                    workAreaBounds.left + localBounds.left,
                    workAreaBounds.top + localBounds.top,
                    workAreaBounds.left + localBounds.right,
                    workAreaBounds.top + localBounds.bottom,
                ),
            )
        }
        if (windows.isEmpty()) {
            hide()
            return
        }

        val activeKeys = buildSet {
            windows.forEach { window ->
                HandleKind.values().forEach { kind -> add(HandleKey(window.slot, kind)) }
            }
        }
        handles.keys.filterNot { it in activeKeys }.forEach { key ->
            handles[key]?.let { handle ->
                handle.dragging = false
                handle.window.hide()
            }
        }

        val hadAny = isAnyHandleShowing()
        windows.forEach { window -> showHandlesForWindow(activity, window, density) }
        val signature = windows.joinToString("|") {
            "${it.slot.ordinal}:${it.packageName}"
        }
        if (!hadAny || lastShownSignature != signature) {
            lastShownSignature = signature
            revealAndScheduleHide()
        }
    }

    private fun showHandlesForWindow(
        activity: LauncherHomeActivity,
        window: WindowGeometry,
        density: Float,
    ) {
        val bounds = window.bounds
        val moveWidthPx = (72f * density).roundToInt()
        val moveHeightPx = (30f * density).roundToInt()
        val moveInsetPx = (4f * density).roundToInt()
        val moveX = (bounds.centerX() - moveWidthPx / 2).coerceIn(
            bounds.left,
            (bounds.right - moveWidthPx).coerceAtLeast(bounds.left),
        )
        val moveY = (bounds.top + moveInsetPx).coerceIn(
            bounds.top,
            (bounds.bottom - moveHeightPx).coerceAtLeast(bounds.top),
        )
        showOrUpdate(
            activity, handleFor(window.slot, HandleKind.MOVE), moveWidthPx, moveHeightPx, moveX, moveY,
        )

        val sideWidthPx = (36f * density).roundToInt().coerceAtMost(bounds.width())
        val sideHeightPx = (140f * density).roundToInt().coerceAtMost(bounds.height())
        val sideY = bounds.top + (bounds.height() - sideHeightPx) / 2
        showOrUpdate(
            activity, handleFor(window.slot, HandleKind.LEFT), sideWidthPx, sideHeightPx, bounds.left, sideY,
        )
        showOrUpdate(
            activity,
            handleFor(window.slot, HandleKind.RIGHT),
            sideWidthPx,
            sideHeightPx,
            bounds.right - sideWidthPx,
            sideY,
        )

        val bottomWidthPx = (112f * density).roundToInt().coerceAtMost(bounds.width())
        val bottomHeightPx = (32f * density).roundToInt().coerceAtMost(bounds.height())
        val bottomX = bounds.centerX() - bottomWidthPx / 2
        showOrUpdate(
            activity,
            handleFor(window.slot, HandleKind.BOTTOM),
            bottomWidthPx,
            bottomHeightPx,
            bottomX,
            bounds.bottom - bottomHeightPx,
        )

        val controlSizePx = (VIRTUAL_DISPLAY_WINDOW_CONTROL_WINDOW_DP * density)
            .roundToInt()
            .coerceAtLeast(1)
        val controlMarginPx = (VIRTUAL_DISPLAY_WINDOW_CONTROL_MARGIN_DP * density)
            .roundToInt()
            .coerceAtLeast(0)
        val controlMaxX = (bounds.right - controlSizePx).coerceAtLeast(bounds.left)
        val controlMaxY = (bounds.bottom - controlSizePx).coerceAtLeast(bounds.top)
        val closeX = (bounds.left + controlMarginPx).coerceIn(bounds.left, controlMaxX)
        val expandX = (bounds.right - controlMarginPx - controlSizePx)
            .coerceIn(bounds.left, controlMaxX)
        val controlY = (bounds.top + controlMarginPx).coerceIn(bounds.top, controlMaxY)
        showOrUpdate(
            activity,
            handleFor(window.slot, HandleKind.CLOSE),
            controlSizePx,
            controlSizePx,
            closeX,
            controlY,
        )
        showOrUpdate(
            activity,
            handleFor(window.slot, HandleKind.EXPAND),
            controlSizePx,
            controlSizePx,
            expandX,
            controlY,
        )
    }

    fun hide() {
        val wasDragging = handles.values.any { it.dragging }
        mainHandler.removeCallbacks(hideHandlesRunnable)
        gestureInProgress.value = false
        handlesVisible.value = true
        lastInteractionAtMs = 0L
        lastShownSignature = null
        handles.values.forEach { handle ->
            handle.dragging = false
            handle.window.hide()
        }
        if (wasDragging) {
            LauncherVirtualDisplayManager.abortFreeWindowTransform()
        }
    }

    private fun closeFreeWindowFromButton(slot: VirtualDisplaySlot) {
        val state = LauncherVirtualDisplayManager.uiState.value
        if (state.mode != VirtualDisplayLayoutMode.FREE_WINDOW) return
        if (state.freeWindowEntryForSlot(slot) == null) return
        closingSlots[slot] = state.revision
        hideSlotHandles(slot)
        LauncherVirtualDisplayManager.closeFreeWindow(slot)
    }

    private fun expandFreeWindowToWorkArea(slot: VirtualDisplaySlot) {
        if (!LauncherVirtualDisplayManager.openFreeWindowInWorkArea(slot)) return
        hide()
    }

    private fun hideSlotHandles(slot: VirtualDisplaySlot) {
        HandleKind.values().forEach { kind ->
            val handle = handles[HandleKey(slot, kind)] ?: return@forEach
            handle.dragging = false
            handle.window.hide()
        }
        if (handles.values.none { it.window.isShowing }) {
            mainHandler.removeCallbacks(hideHandlesRunnable)
        }
    }

    fun bringToFront() {
        val activity = LauncherHomeActivityHolder.instance ?: return
        val wm = activity.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        handles.values.forEach { handle ->
            if (handle.dragging) return@forEach
            val view = handle.window.composeView ?: return@forEach
            val params = view.layoutParams as? WindowManager.LayoutParams ?: return@forEach
            runCatching {
                wm.removeViewImmediate(view)
                wm.addView(view, params)
            }
        }
    }

    private fun showOrUpdate(
        activity: LauncherHomeActivity,
        handle: HandleState,
        widthPx: Int,
        heightPx: Int,
        x: Int,
        y: Int,
    ) {
        if (handle.window.isShowing) {
            val view = handle.window.composeView ?: return
            val current = view.layoutParams as? WindowManager.LayoutParams ?: return
            if (current.x != x || current.y != y || current.width != widthPx || current.height != heightPx) {
                current.x = x
                current.y = y
                current.width = widthPx
                current.height = heightPx
                val wm = activity.getSystemService(Context.WINDOW_SERVICE) as WindowManager
                runCatching { wm.updateViewLayout(view, current) }
            }
            return
        }
        handle.window.show(
            context = activity,
            params = createParams(widthPx, heightPx, x, y),
            viewModelStoreOwner = activity,
            content = {
                TboxAppTheme(theme = if (LauncherThemeState.darkTheme) 2 else 1) {
                    FreeWindowHandleContent(handle)
                }
            },
        )
    }

    private fun createParams(widthPx: Int, heightPx: Int, x: Int, y: Int): WindowManager.LayoutParams {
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

    @Composable
    private fun FreeWindowHandleContent(handle: HandleState) {
        val context = LocalContext.current
        val kind = handle.kind
        val gestureActive by gestureInProgress.collectAsStateWithLifecycle()
        val visible by handlesVisible.collectAsStateWithLifecycle()
        val alpha by rememberSyncedFloatAsState(
            targetValue = if (visible || gestureActive) 1f else 0f,
            durationMillis = if (visible) FADE_IN_DURATION_MS else FADE_OUT_DURATION_MS,
            tickDivisor = 1,
        )
        if (kind == HandleKind.CLOSE || kind == HandleKind.EXPAND) {
            val description = stringResource(
                if (kind == HandleKind.CLOSE) {
                    R.string.program_window_close_app
                } else {
                    R.string.program_window_open_in_work_area
                },
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .alpha(alpha),
                contentAlignment = Alignment.Center,
            ) {
                VirtualDisplayWindowControlButton(
                    control = if (kind == HandleKind.CLOSE) {
                        VirtualDisplayWindowControl.CLOSE
                    } else {
                        VirtualDisplayWindowControl.OPEN_IN_WORK_AREA
                    },
                    useDarkTheme = LauncherThemeState.darkTheme,
                    description = description,
                    onClick = {
                        if (!visible) {
                            onUserInteraction(MotionEvent.ACTION_DOWN)
                        } else if (kind == HandleKind.CLOSE) {
                            closeFreeWindowFromButton(handle.slot)
                        } else {
                            expandFreeWindowToWorkArea(handle.slot)
                        }
                    },
                )
            }
            return
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(handle, kind) {
                    var startBounds: VirtualDisplayWindowBounds? = null
                    var workWidth = 0
                    var workHeight = 0
                    var minWidthPx = 200
                    var minHeightPx = 200
                    var accumulatedX = 0f
                    var accumulatedY = 0f
                    var lastPreviewAtMs = 0L
                    val density = context.resources.displayMetrics.density
                    val (scaledMinWidthPx, scaledMinHeightPx) = resolveFreeWindowMinSizePx(
                        density * LauncherDevScaleState.scale,
                    )

                    fun transformed(): VirtualDisplayWindowBounds? {
                        val start = startBounds ?: return null
                        return transformFreeWindowBounds(
                            start = start,
                            transform = kind.toTransform(),
                            dx = accumulatedX.roundToInt(),
                            dy = accumulatedY.roundToInt(),
                            workWidth = workWidth,
                            workHeight = workHeight,
                            minWidth = minWidthPx,
                            minHeight = minHeightPx,
                        )
                    }

                    detectDragGestures(
                        onDragStart = {
                            val current = LauncherVirtualDisplayManager.uiState.value
                            if (current.mode != VirtualDisplayLayoutMode.FREE_WINDOW) {
                                return@detectDragGestures
                            }
                            val entry = current.freeWindowEntryForSlot(handle.slot)
                                ?: return@detectDragGestures
                            workWidth = current.freeWindowWorkWidth
                            workHeight = current.freeWindowWorkHeight
                            minWidthPx = scaledMinWidthPx
                            minHeightPx = scaledMinHeightPx
                            val start = resolveFreeWindowBounds(
                                bounds = entry.bounds,
                                workWidth = workWidth,
                                workHeight = workHeight,
                                minWidth = minWidthPx,
                                minHeight = minHeightPx,
                            ) ?: return@detectDragGestures
                            if (!LauncherVirtualDisplayManager.beginFreeWindowTransform(handle.slot)) {
                                return@detectDragGestures
                            }
                            startBounds = start
                            accumulatedX = 0f
                            accumulatedY = 0f
                            lastPreviewAtMs = 0L
                            handle.dragging = true
                            gestureInProgress.value = true
                            onUserInteraction(MotionEvent.ACTION_DOWN)
                        },
                        onDrag = { change, dragAmount ->
                            if (!handle.dragging || startBounds == null) return@detectDragGestures
                            change.consume()
                            accumulatedX += dragAmount.x
                            accumulatedY += dragAmount.y
                            val now = SystemClock.uptimeMillis()
                            if (lastPreviewAtMs == 0L || now - lastPreviewAtMs >= DRAG_UPDATE_INTERVAL_MS) {
                                transformed()?.let { bounds ->
                                    LauncherVirtualDisplayManager.previewFreeWindowBounds(handle.slot, bounds)
                                }
                                lastPreviewAtMs = now
                            }
                        },
                        onDragEnd = {
                            if (handle.dragging) {
                                transformed()?.let { bounds ->
                                    LauncherVirtualDisplayManager.finishFreeWindowTransform(handle.slot, bounds)
                                }
                                handle.dragging = false
                                startBounds = null
                                gestureInProgress.value = false
                                onUserInteraction(MotionEvent.ACTION_UP)
                            }
                        },
                        onDragCancel = {
                            if (handle.dragging) {
                                startBounds?.let { bounds ->
                                    LauncherVirtualDisplayManager.cancelFreeWindowTransform(handle.slot, bounds)
                                }
                                handle.dragging = false
                                startBounds = null
                                gestureInProgress.value = false
                                onUserInteraction(MotionEvent.ACTION_UP)
                            }
                        },
                    )
                },
        ) {
            if (!gestureActive && alpha > 0.005f) {
                val color = freeWindowHandleColor(LauncherThemeState.darkTheme).copy(
                    alpha = freeWindowHandleColor(LauncherThemeState.darkTheme).alpha * alpha,
                )
                when (kind) {
                    HandleKind.MOVE -> ThreeDotsHandle(color = color, modifier = Modifier.fillMaxSize())
                    HandleKind.LEFT, HandleKind.RIGHT -> VerticalGrabHandle(
                        color = color,
                        modifier = Modifier.fillMaxSize(),
                    )
                    HandleKind.BOTTOM -> HorizontalGrabHandle(
                        color = color,
                        modifier = Modifier.fillMaxSize(),
                    )
                    HandleKind.CLOSE, HandleKind.EXPAND -> Unit
                }
            }
        }
    }

    @Composable
    private fun ThreeDotsHandle(color: Color, modifier: Modifier = Modifier) {
        Canvas(modifier = modifier) {
            val radiusPx = 2.3.dp.toPx()
            val spacingPx = 7.dp.toPx()
            val center = Offset(size.width / 2f, size.height / 2f)
            for (index in -1..1) {
                drawCircle(
                    color = color,
                    radius = radiusPx,
                    center = Offset(center.x + index * spacingPx, center.y),
                )
            }
        }
    }

    @Composable
    private fun VerticalGrabHandle(color: Color, modifier: Modifier = Modifier) {
        Canvas(modifier = modifier) {
            val widthPx = 4.dp.toPx()
            val heightPx = 56.dp.toPx().coerceAtMost(size.height)
            val left = (size.width - widthPx) / 2f
            val top = (size.height - heightPx) / 2f
            drawRoundRect(
                color = color,
                topLeft = Offset(left, top),
                size = Size(widthPx, heightPx),
                cornerRadius = CornerRadius(widthPx / 2f, widthPx / 2f),
            )
        }
    }

    @Composable
    private fun HorizontalGrabHandle(color: Color, modifier: Modifier = Modifier) {
        Canvas(modifier = modifier) {
            val widthPx = 64.dp.toPx().coerceAtMost(size.width)
            val heightPx = 4.dp.toPx()
            val left = (size.width - widthPx) / 2f
            val top = (size.height - heightPx) / 2f
            drawRoundRect(
                color = color,
                topLeft = Offset(left, top),
                size = Size(widthPx, heightPx),
                cornerRadius = CornerRadius(heightPx / 2f, heightPx / 2f),
            )
        }
    }

    private fun HandleKind.toTransform(): FreeWindowTransform = when (this) {
        HandleKind.MOVE -> FreeWindowTransform.MOVE
        HandleKind.LEFT -> FreeWindowTransform.LEFT
        HandleKind.RIGHT -> FreeWindowTransform.RIGHT
        HandleKind.BOTTOM -> FreeWindowTransform.BOTTOM
        HandleKind.CLOSE, HandleKind.EXPAND ->
            error("$this is not a free-window transform handle")
    }

    private fun freeWindowHandleColor(darkTheme: Boolean): Color = if (darkTheme) {
        Color(0xFFD1D5DB).copy(alpha = 0.8f)
    } else {
        Color(0xFF00BCD4).copy(alpha = 0.85f)
    }
}
