package vad.dashing.tbox.ui.launcher

import android.content.Context
import android.graphics.PixelFormat
import android.graphics.Rect
import android.os.Build
import android.os.SystemClock
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.MutableStateFlow
import vad.dashing.tbox.LauncherHomeActivity
import vad.dashing.tbox.LauncherHomeActivityHolder
import vad.dashing.tbox.ui.theme.TboxAppTheme
import kotlin.math.roundToInt

internal object LauncherVirtualDisplaySplitHandleOverlay {
    private const val DRAG_UPDATE_INTERVAL_MS = 33L

    private enum class HandleKind {
        LEFT,
        RIGHT,
        CENTER_LEFT,
        CENTER_RIGHT,
    }

    private class HandleState(val kind: HandleKind) {
        val window = ManagedComposeOverlayWindow("VdSplitHandle_$kind")
        @Volatile
        var dragging = false
    }

    private val handles = HandleKind.values().associateWith { HandleState(it) }
    private val gestureInProgress = MutableStateFlow(false)

    fun update(context: Context, state: VirtualDisplayUiState, hostBounds: Rect?) {
        if (handles.values.any { it.dragging }) {
            if (state.hasAnyVisible) return
            hide()
            return
        }
        val activity = LauncherHomeActivityHolder.instance ?: (context as? LauncherHomeActivity) ?: return
        if (!state.hasAnyVisible || hostBounds == null || hostBounds.width() < 400) {
            hide()
            return
        }

        val singleVisible = state.mode != VirtualDisplayLayoutMode.SPLIT && !state.primaryPackage.isNullOrBlank()
        val splitVisible = state.mode == VirtualDisplayLayoutMode.SPLIT &&
            !state.splitPickerVisible && !state.secondaryPackage.isNullOrBlank()
        if (!singleVisible && !splitVisible) {
            hide()
            return
        }

        val density = activity.resources.displayMetrics.density
        val widthPx = (32f * density).roundToInt()
        val heightPx = (180f * density).roundToInt()
        val insetPx = (8f * density).roundToInt()
        val gapPx = (2f * density).roundToInt()
        val y = hostBounds.centerY() - heightPx / 2

        if (singleVisible) {
            val leftX = (hostBounds.left + insetPx)
                .coerceAtMost((hostBounds.right - widthPx).coerceAtLeast(hostBounds.left))
            val rightX = (hostBounds.right - insetPx - widthPx)
                .coerceIn(hostBounds.left, (hostBounds.right - widthPx).coerceAtLeast(hostBounds.left))
            showOrUpdate(activity, HandleKind.LEFT, hostBounds, widthPx, heightPx, leftX, y)
            showOrUpdate(activity, HandleKind.RIGHT, hostBounds, widthPx, heightPx, rightX, y)
            hideHandle(HandleKind.CENTER_LEFT)
            hideHandle(HandleKind.CENTER_RIGHT)
        } else {
            hideHandle(HandleKind.LEFT)
            hideHandle(HandleKind.RIGHT)
            val boundaryX = hostBounds.left + (hostBounds.width() * state.splitLeftRatio).roundToInt()
            val leftX = (boundaryX - gapPx - widthPx)
                .coerceIn(hostBounds.left, (hostBounds.right - widthPx).coerceAtLeast(hostBounds.left))
            val rightX = (boundaryX + gapPx)
                .coerceIn(hostBounds.left, (hostBounds.right - widthPx).coerceAtLeast(hostBounds.left))
            showOrUpdate(activity, HandleKind.CENTER_LEFT, hostBounds, widthPx, heightPx, leftX, y)
            showOrUpdate(activity, HandleKind.CENTER_RIGHT, hostBounds, widthPx, heightPx, rightX, y)
        }
    }

    fun hide() {
        gestureInProgress.value = false
        handles.values.forEach { handle ->
            handle.dragging = false
            handle.window.hide()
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

    private fun hideHandle(kind: HandleKind) {
        val handle = handles.getValue(kind)
        handle.dragging = false
        handle.window.hide()
    }

    private fun showOrUpdate(
        activity: LauncherHomeActivity,
        kind: HandleKind,
        hostBounds: Rect,
        widthPx: Int,
        heightPx: Int,
        x: Int,
        y: Int,
    ) {
        val handle = handles.getValue(kind)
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
                TboxAppTheme(theme = 2) {
                    SplitHandleContent(handle, activity, hostBounds.width().toFloat())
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
    private fun SplitHandleContent(handle: HandleState, context: Context, availableWidthPx: Float) {
        val kind = handle.kind
        val gestureActive by gestureInProgress.collectAsStateWithLifecycle()
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(availableWidthPx, kind) {
                    var accumulatedDx = 0f
                    var ratio = 1f
                    var dragStartRatio = ratio
                    var lastUpdateAtMs = 0L
                    detectHorizontalDragGestures(
                        onDragStart = {
                            val started = when (kind) {
                                HandleKind.LEFT -> LauncherVirtualDisplayManager.beginInteractiveSplit(
                                    context,
                                    pickerOnLeft = true,
                                )
                                HandleKind.RIGHT -> LauncherVirtualDisplayManager.beginInteractiveSplit(
                                    context,
                                    pickerOnLeft = false,
                                )
                                HandleKind.CENTER_LEFT, HandleKind.CENTER_RIGHT ->
                                    LauncherVirtualDisplayManager.beginVisibleSplitResize()
                            }
                            handle.dragging = started && handles.values.none { it !== handle && it.dragging }
                            gestureInProgress.value = handle.dragging
                            accumulatedDx = 0f
                            dragStartRatio = LauncherVirtualDisplayManager.uiState.value.splitLeftRatio
                            ratio = if (kind == HandleKind.LEFT || kind == HandleKind.RIGHT) 1f else dragStartRatio
                            lastUpdateAtMs = 0L
                        },
                        onDragEnd = {
                            if (!handle.dragging) return@detectHorizontalDragGestures
                            if (kind == HandleKind.LEFT || kind == HandleKind.RIGHT) {
                                applyRatio(kind, ratio)
                                LauncherVirtualDisplayManager.finishInteractiveSplit(
                                    commit = shouldCommitInteractiveSplit(ratio),
                                )
                            } else {
                                LauncherVirtualDisplayManager.finishVisibleSplitResize(ratio)
                            }
                            handle.dragging = false
                            gestureInProgress.value = false
                            handle.window.hide()
                        },
                        onDragCancel = {
                            if (handle.dragging) {
                                if (kind == HandleKind.LEFT || kind == HandleKind.RIGHT) {
                                    LauncherVirtualDisplayManager.cancelInteractiveSplit()
                                } else {
                                    LauncherVirtualDisplayManager.cancelVisibleSplitResize(dragStartRatio)
                                }
                            }
                            handle.dragging = false
                            gestureInProgress.value = false
                            handle.window.hide()
                        },
                        onHorizontalDrag = { change, dragAmount ->
                            if (!handle.dragging) return@detectHorizontalDragGestures
                            change.consume()
                            accumulatedDx += dragAmount
                            ratio = when (kind) {
                                HandleKind.LEFT -> normalizeInteractiveSplitRatio(1f - accumulatedDx / availableWidthPx)
                                HandleKind.RIGHT -> normalizeInteractiveSplitRatio(1f + accumulatedDx / availableWidthPx)
                                HandleKind.CENTER_LEFT, HandleKind.CENTER_RIGHT ->
                                    dragStartRatio + accumulatedDx / availableWidthPx
                            }
                            val now = SystemClock.uptimeMillis()
                            if (now - lastUpdateAtMs >= DRAG_UPDATE_INTERVAL_MS) {
                                applyRatio(kind, ratio)
                                lastUpdateAtMs = now
                            }
                        },
                    )
                },
            contentAlignment = when (kind) {
                HandleKind.LEFT, HandleKind.CENTER_RIGHT -> Alignment.CenterStart
                HandleKind.RIGHT, HandleKind.CENTER_LEFT -> Alignment.CenterEnd
            },
        ) {
            if (!gestureActive) {
                Icon(
                    imageVector = when (kind) {
                        HandleKind.LEFT, HandleKind.CENTER_RIGHT -> Icons.AutoMirrored.Filled.KeyboardArrowRight
                        HandleKind.RIGHT, HandleKind.CENTER_LEFT -> Icons.AutoMirrored.Filled.KeyboardArrowLeft
                    },
                    contentDescription = null,
                    modifier = Modifier
                        .width(32.dp)
                        .height(160.dp),
                    tint = Color.White.copy(alpha = 0.5f),
                )
            }
        }
    }

    private fun applyRatio(kind: HandleKind, ratio: Float) {
        if (kind == HandleKind.LEFT || kind == HandleKind.RIGHT) {
            LauncherVirtualDisplayManager.updateInteractiveSplitRatio(ratio)
        } else {
            LauncherVirtualDisplayManager.updateVisibleSplitRatio(ratio)
        }
    }
}
