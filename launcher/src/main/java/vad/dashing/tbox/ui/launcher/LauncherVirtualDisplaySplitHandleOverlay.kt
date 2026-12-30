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
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.MutableStateFlow
import vad.dashing.tbox.LauncherHomeActivity
import vad.dashing.tbox.R
import vad.dashing.tbox.LauncherHomeActivityHolder
import vad.dashing.tbox.ui.theme.TboxAppTheme
import kotlin.math.roundToInt

internal const val SPLIT_HANDLE_INACTIVITY_HIDE_DELAY_MS = 5_000L

internal fun shouldResetSplitHandleInactivityTimer(
    actionMasked: Int,
    currentlyVisible: Boolean,
    elapsedSinceLastInteractionMs: Long,
    moveThrottleMs: Long = 500L,
): Boolean = when (actionMasked) {
    MotionEvent.ACTION_DOWN,
    MotionEvent.ACTION_POINTER_DOWN,
    MotionEvent.ACTION_UP,
    -> true
    MotionEvent.ACTION_MOVE -> !currentlyVisible || elapsedSinceLastInteractionMs >= moveThrottleMs
    else -> false
}

internal fun Modifier.notifySplitHandleInteraction(): Modifier =
    pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                when {
                    event.changes.any { it.changedToDownIgnoreConsumed() } -> {
                        LauncherVirtualDisplaySplitHandleOverlay.onUserInteraction(MotionEvent.ACTION_DOWN)
                    }
                    event.changes.any { it.changedToUpIgnoreConsumed() } -> {
                        LauncherVirtualDisplaySplitHandleOverlay.onUserInteraction(MotionEvent.ACTION_UP)
                    }
                    event.changes.any { it.pressed } -> {
                        LauncherVirtualDisplaySplitHandleOverlay.onUserInteraction(MotionEvent.ACTION_MOVE)
                    }
                }
            }
        }
    }

internal fun resolveSplitHandleVisualLeftRatio(state: VirtualDisplayUiState): Float =
    if (state.splitPickerVisible && state.splitPickerOnLeft) {
        1f - state.splitLeftRatio
    } else {
        state.splitLeftRatio
    }

internal fun computeSplitResizeRatioFromDrag(
    dragStartRatio: Float,
    accumulatedDx: Float,
    availableWidthPx: Float,
    pickerOnLeft: Boolean,
): Float {
    val delta = accumulatedDx / availableWidthPx.coerceAtLeast(1f)
    return if (pickerOnLeft) dragStartRatio - delta else dragStartRatio + delta
}

internal object LauncherVirtualDisplaySplitHandleOverlay {
    private const val DRAG_UPDATE_INTERVAL_MS = 33L
    private const val CHEVRON_FADE_IN_DURATION_MS = 250
    private const val CHEVRON_FADE_OUT_DURATION_MS = 350

    private enum class HandleKind {
        LEFT,
        RIGHT,
        CENTER_LEFT,
        CENTER_RIGHT,
        CENTER_BAR,
        SWAP,
    }

    private class HandleState(val kind: HandleKind) {
        val window = ManagedComposeOverlayWindow("VdSplitHandle_$kind")
        val availableWidthPxState = mutableFloatStateOf(1f)
        val floatingBarModeState = mutableStateOf(false)
        val barCenterInWindowPxState = mutableFloatStateOf(Float.NaN)
        @Volatile
        var dragging = false
    }

    private val handles = HandleKind.values().associateWith { HandleState(it) }
    private val gestureInProgress = MutableStateFlow(false)
    private val chevronsVisible = MutableStateFlow(true)
    private val mainHandler = Handler(Looper.getMainLooper())
    @Volatile
    private var lastInteractionAtMs = 0L
    private val hideChevronsRunnable = Runnable {
        if (handles.values.none { it.dragging }) {
            chevronsVisible.value = false
        }
    }

    fun onUserInteraction(actionMasked: Int = MotionEvent.ACTION_DOWN) {
        if (!isAnyHandleShowing()) return
        val now = SystemClock.uptimeMillis()
        if (!shouldResetSplitHandleInactivityTimer(
                actionMasked = actionMasked,
                currentlyVisible = chevronsVisible.value,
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
        mainHandler.removeCallbacks(hideChevronsRunnable)
        chevronsVisible.value = true
        mainHandler.postDelayed(hideChevronsRunnable, SPLIT_HANDLE_INACTIVITY_HIDE_DELAY_MS)
    }

    fun update(
        context: Context,
        state: VirtualDisplayUiState,
        hostBounds: Rect?,
        splitGapPx: Int = 0,
        floatingUiEnabled: Boolean = false,
        screenBounds: Rect? = null,
        floatingHalfGapPx: Int = 0,
    ) {
        if (handles.values.any { it.dragging }) {
            if (state.hasAnyVisible) return
            hide()
            return
        }
        if (state.mode == VirtualDisplayLayoutMode.FREE_WINDOW) {
            hide()
            return
        }
        val activity = LauncherHomeActivityHolder.instance ?: (context as? LauncherHomeActivity) ?: return
        if (!state.hasAnyVisible || hostBounds == null || hostBounds.width() < 400) {
            hide()
            return
        }

        val singleVisible = state.mode != VirtualDisplayLayoutMode.SPLIT && !state.primaryPackage.isNullOrBlank()
        val splitAppsVisible = state.mode == VirtualDisplayLayoutMode.SPLIT &&
            !state.splitPickerVisible && !state.secondaryPackage.isNullOrBlank()
        val splitPickerVisible = state.mode == VirtualDisplayLayoutMode.SPLIT &&
            state.splitPickerVisible && !state.primaryPackage.isNullOrBlank()
        val splitHandlesVisible = splitAppsVisible || splitPickerVisible
        if (!singleVisible && !splitHandlesVisible) {
            hide()
            return
        }

        val hadSingle = handles.getValue(HandleKind.LEFT).window.isShowing ||
            handles.getValue(HandleKind.RIGHT).window.isShowing
        val hadSplit = handles.getValue(HandleKind.CENTER_LEFT).window.isShowing ||
            handles.getValue(HandleKind.CENTER_RIGHT).window.isShowing ||
            handles.getValue(HandleKind.CENTER_BAR).window.isShowing ||
            handles.getValue(HandleKind.SWAP).window.isShowing
        if ((singleVisible && !hadSingle) || (splitHandlesVisible && !hadSplit)) {
            revealAndScheduleHide()
        }

        val density = activity.resources.displayMetrics.density
        val widthPx = (32f * density).roundToInt()
        val heightPx = (180f * density).roundToInt()
        val insetPx = (8f * density).roundToInt()
        val gapPx = (2f * density).roundToInt()
        val resolvedFloatingHalfGapPx = if (floatingHalfGapPx > 0) {
            floatingHalfGapPx
        } else {
            (FLOATING_CARD_HALF_GAP.value * density).roundToInt()
        }

        if (singleVisible) {
            hideHandle(HandleKind.SWAP)
            hideHandle(HandleKind.CENTER_LEFT)
            hideHandle(HandleKind.CENTER_RIGHT)
            hideHandle(HandleKind.CENTER_BAR)
            if (floatingUiEnabled && screenBounds != null) {
                val pos = computeFloatingSingleHandlePositions(
                    displayBounds = hostBounds,
                    screenBounds = screenBounds,
                    gapHalfPx = resolvedFloatingHalfGapPx,
                    handleWidthPx = widthPx,
                    handleHeightPx = heightPx,
                )
                showOrUpdate(
                    activity = activity,
                    kind = HandleKind.LEFT,
                    availableWidthPx = pos.availableWidthPx,
                    floatingBarMode = true,
                    barCenterInWindowPx = pos.leftBarCenterInWindowPx,
                    widthPx = widthPx,
                    heightPx = heightPx,
                    x = pos.leftWindowX,
                    y = pos.y,
                )
                showOrUpdate(
                    activity = activity,
                    kind = HandleKind.RIGHT,
                    availableWidthPx = pos.availableWidthPx,
                    floatingBarMode = true,
                    barCenterInWindowPx = pos.rightBarCenterInWindowPx,
                    widthPx = widthPx,
                    heightPx = heightPx,
                    x = pos.rightWindowX,
                    y = pos.y,
                )
            } else {
                val pos = computeSingleSplitHandlePositions(
                    hostBounds = hostBounds,
                    insetPx = insetPx,
                    handleWidthPx = widthPx,
                    handleHeightPx = heightPx,
                )
                showOrUpdate(
                    activity = activity,
                    kind = HandleKind.LEFT,
                    availableWidthPx = pos.availableWidthPx,
                    floatingBarMode = false,
                    barCenterInWindowPx = Float.NaN,
                    widthPx = widthPx,
                    heightPx = heightPx,
                    x = pos.leftX,
                    y = pos.y,
                )
                showOrUpdate(
                    activity = activity,
                    kind = HandleKind.RIGHT,
                    availableWidthPx = pos.availableWidthPx,
                    floatingBarMode = false,
                    barCenterInWindowPx = Float.NaN,
                    widthPx = widthPx,
                    heightPx = heightPx,
                    x = pos.rightX,
                    y = pos.y,
                )
            }
        } else {
            hideHandle(HandleKind.LEFT)
            hideHandle(HandleKind.RIGHT)
            val visualSplitLeftRatio = resolveSplitHandleVisualLeftRatio(state)
            if (floatingUiEnabled) {
                hideHandle(HandleKind.CENTER_LEFT)
                hideHandle(HandleKind.CENTER_RIGHT)
                val pos = computeFloatingCenterHandlePosition(
                    displayBounds = hostBounds,
                    splitLeftRatio = visualSplitLeftRatio,
                    splitGapPx = splitGapPx,
                    handleWidthPx = widthPx,
                    handleHeightPx = heightPx,
                )
                showOrUpdate(
                    activity = activity,
                    kind = HandleKind.CENTER_BAR,
                    availableWidthPx = pos.availableWidthPx,
                    floatingBarMode = true,
                    barCenterInWindowPx = pos.barCenterInWindowPx,
                    widthPx = widthPx,
                    heightPx = heightPx,
                    x = pos.windowX,
                    y = pos.y,
                )
            } else {
                hideHandle(HandleKind.CENTER_BAR)
                val pos = computeSplitHandlePositions(
                    hostBounds = hostBounds,
                    splitLeftRatio = visualSplitLeftRatio,
                    splitGapPx = splitGapPx,
                    edgeGapPx = gapPx,
                    handleWidthPx = widthPx,
                    handleHeightPx = heightPx,
                )
                showOrUpdate(
                    activity = activity,
                    kind = HandleKind.CENTER_LEFT,
                    availableWidthPx = pos.availableWidthPx,
                    floatingBarMode = false,
                    barCenterInWindowPx = Float.NaN,
                    widthPx = widthPx,
                    heightPx = heightPx,
                    x = pos.leftX,
                    y = pos.y,
                )
                showOrUpdate(
                    activity = activity,
                    kind = HandleKind.CENTER_RIGHT,
                    availableWidthPx = pos.availableWidthPx,
                    floatingBarMode = false,
                    barCenterInWindowPx = Float.NaN,
                    widthPx = widthPx,
                    heightPx = heightPx,
                    x = pos.rightX,
                    y = pos.y,
                )
            }
            if (splitPickerVisible) {
                hideHandle(HandleKind.SWAP)
            } else {
                val swapSizePx = (60f * density).roundToInt()
                val swapTopInsetPx = (8f * density).roundToInt()
                val swapPos = computeFloatingCenterHandlePosition(
                    displayBounds = hostBounds,
                    splitLeftRatio = visualSplitLeftRatio,
                    splitGapPx = splitGapPx,
                    handleWidthPx = swapSizePx,
                    handleHeightPx = swapSizePx,
                )
                val swapY = (hostBounds.top + swapTopInsetPx).coerceIn(
                    hostBounds.top,
                    (hostBounds.bottom - swapSizePx).coerceAtLeast(hostBounds.top),
                )
                showOrUpdate(
                    activity = activity,
                    kind = HandleKind.SWAP,
                    availableWidthPx = swapPos.availableWidthPx,
                    floatingBarMode = false,
                    barCenterInWindowPx = Float.NaN,
                    widthPx = swapSizePx,
                    heightPx = swapSizePx,
                    x = swapPos.windowX,
                    y = swapY,
                )
            }
        }
    }

    fun hide() {
        mainHandler.removeCallbacks(hideChevronsRunnable)
        gestureInProgress.value = false
        chevronsVisible.value = true
        lastInteractionAtMs = 0L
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
        availableWidthPx: Float,
        floatingBarMode: Boolean,
        barCenterInWindowPx: Float,
        widthPx: Int,
        heightPx: Int,
        x: Int,
        y: Int,
    ) {
        val handle = handles.getValue(kind)
        handle.availableWidthPxState.floatValue = availableWidthPx.coerceAtLeast(1f)
        handle.floatingBarModeState.value = floatingBarMode
        handle.barCenterInWindowPxState.floatValue = barCenterInWindowPx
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
                    if (kind == HandleKind.SWAP) {
                        SwapSplitDisplaysContent()
                    } else {
                        SplitHandleContent(handle, activity)
                    }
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
    private fun SplitHandleContent(handle: HandleState, context: Context) {
        val kind = handle.kind
        val availableWidthPx = handle.availableWidthPxState.floatValue
        val gestureActive by gestureInProgress.collectAsStateWithLifecycle()
        val chevronsShown by chevronsVisible.collectAsStateWithLifecycle()
        val chevronAlpha by rememberSyncedFloatAsState(
            targetValue = if (chevronsShown) 1f else 0f,
            durationMillis = if (chevronsShown) CHEVRON_FADE_IN_DURATION_MS else CHEVRON_FADE_OUT_DURATION_MS,
            tickDivisor = 1,
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .notifySplitHandleInteraction()
                .pointerInput(availableWidthPx, kind) {
                    var accumulatedDx = 0f
                    var ratio = 1f
                    var dragStartRatio = ratio
                    var dragPickerOnLeft = false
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
                                HandleKind.CENTER_LEFT,
                                HandleKind.CENTER_RIGHT,
                                HandleKind.CENTER_BAR,
                                -> LauncherVirtualDisplayManager.beginVisibleSplitResize()
                                HandleKind.SWAP -> false
                            }
                            handle.dragging = started && handles.values.none { it !== handle && it.dragging }
                            gestureInProgress.value = handle.dragging
                            onUserInteraction(MotionEvent.ACTION_DOWN)
                            accumulatedDx = 0f
                            val currentState = LauncherVirtualDisplayManager.uiState.value
                            dragStartRatio = currentState.splitLeftRatio
                            dragPickerOnLeft = currentState.splitPickerVisible && currentState.splitPickerOnLeft
                            ratio = if (kind == HandleKind.LEFT || kind == HandleKind.RIGHT) 1f else dragStartRatio
                            lastUpdateAtMs = 0L
                        },
                        onDragEnd = {
                            if (!handle.dragging) return@detectHorizontalDragGestures
                            handle.dragging = false
                            gestureInProgress.value = false
                            handle.window.hide()
                            if (kind == HandleKind.LEFT || kind == HandleKind.RIGHT) {
                                applyRatio(kind, ratio)
                                LauncherVirtualDisplayManager.finishInteractiveSplit(
                                    commit = shouldCommitInteractiveSplit(ratio),
                                )
                            } else {
                                LauncherVirtualDisplayManager.finishVisibleSplitResize(ratio)
                            }
                            onUserInteraction(MotionEvent.ACTION_UP)
                        },
                        onDragCancel = {
                            val wasDragging = handle.dragging
                            handle.dragging = false
                            gestureInProgress.value = false
                            handle.window.hide()
                            if (wasDragging) {
                                if (kind == HandleKind.LEFT || kind == HandleKind.RIGHT) {
                                    LauncherVirtualDisplayManager.cancelInteractiveSplit()
                                } else {
                                    LauncherVirtualDisplayManager.cancelVisibleSplitResize(dragStartRatio)
                                }
                            }
                            onUserInteraction(MotionEvent.ACTION_UP)
                        },
                        onHorizontalDrag = { change, dragAmount ->
                            if (!handle.dragging) return@detectHorizontalDragGestures
                            change.consume()
                            accumulatedDx += dragAmount
                            ratio = when (kind) {
                                HandleKind.LEFT -> normalizeInteractiveSplitRatio(1f - accumulatedDx / availableWidthPx)
                                HandleKind.RIGHT -> normalizeInteractiveSplitRatio(1f + accumulatedDx / availableWidthPx)
                                HandleKind.CENTER_LEFT,
                                HandleKind.CENTER_RIGHT,
                                HandleKind.CENTER_BAR,
                                -> computeSplitResizeRatioFromDrag(
                                    dragStartRatio = dragStartRatio,
                                    accumulatedDx = accumulatedDx,
                                    availableWidthPx = availableWidthPx,
                                    pickerOnLeft = dragPickerOnLeft,
                                )
                                HandleKind.SWAP -> dragStartRatio
                            }
                            val now = SystemClock.uptimeMillis()
                            if (now - lastUpdateAtMs >= DRAG_UPDATE_INTERVAL_MS) {
                                applyRatio(kind, ratio)
                                lastUpdateAtMs = now
                            }
                        },
                    )
                },
        ) {
            if (!gestureActive && chevronAlpha > 0.005f) {
                val baseColor = splitHandleChevronColor(LauncherThemeState.darkTheme)
                val chevronColor = baseColor.copy(alpha = baseColor.alpha * chevronAlpha)
                if (handle.floatingBarModeState.value) {
                    SplitHandleGrabBar(
                        color = chevronColor,
                        centerXOverridePx = handle.barCenterInWindowPxState.floatValue,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    val pointsRight = kind == HandleKind.LEFT || kind == HandleKind.CENTER_RIGHT
                    SplitHandleChevron(
                        pointsRight = pointsRight,
                        color = chevronColor,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
    }

    @Composable
    private fun SwapSplitDisplaysContent() {
        val gestureActive by gestureInProgress.collectAsStateWithLifecycle()
        val chevronsShown by chevronsVisible.collectAsStateWithLifecycle()
        val chevronAlpha by rememberSyncedFloatAsState(
            targetValue = if (chevronsShown) 1f else 0f,
            durationMillis = if (chevronsShown) CHEVRON_FADE_IN_DURATION_MS else CHEVRON_FADE_OUT_DURATION_MS,
            tickDivisor = 1,
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clickable {
                    onUserInteraction(MotionEvent.ACTION_DOWN)
                    LauncherVirtualDisplayManager.swapVisibleSplitDisplays()
                    onUserInteraction(MotionEvent.ACTION_UP)
                },
        ) {
            if (!gestureActive && chevronAlpha > 0.005f) {
                val baseColor = splitHandleChevronColor(LauncherThemeState.darkTheme)
                Image(
                    painter = painterResource(R.drawable.ic_swap_horizontal_circle),
                    contentDescription = stringResource(R.string.launcher_vd_swap_split_displays),
                    colorFilter = ColorFilter.tint(baseColor.copy(alpha = baseColor.alpha * chevronAlpha)),
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }

    @Composable
    private fun SplitHandleGrabBar(
        color: Color,
        centerXOverridePx: Float,
        modifier: Modifier = Modifier,
    ) {
        Canvas(modifier = modifier) {
            val barWidthPx = 4.dp.toPx()
            val barHeightPx = 68.dp.toPx().coerceAtMost(size.height)
            val centerX = if (centerXOverridePx.isFinite()) {
                centerXOverridePx.coerceIn(barWidthPx / 2f, (size.width - barWidthPx / 2f).coerceAtLeast(barWidthPx / 2f))
            } else {
                size.width / 2f
            }
            val top = (size.height - barHeightPx) / 2f
            val left = centerX - barWidthPx / 2f
            val radius = barWidthPx / 2f
            drawRoundRect(
                color = color,
                topLeft = Offset(left, top),
                size = Size(barWidthPx, barHeightPx),
                cornerRadius = CornerRadius(radius, radius),
            )
        }
    }

    @Composable
    private fun SplitHandleChevron(
        pointsRight: Boolean,
        color: Color,
        modifier: Modifier = Modifier,
    ) {
        Canvas(modifier = modifier) {
            val strokePx = 3.dp.toPx()
            val halfStroke = strokePx / 2f
            val bottomY = (size.height - halfStroke).coerceAtLeast(halfStroke)
            val centerY = size.height / 2f
            val halfSpanX = 4.5.dp.toPx().coerceAtMost((size.width - strokePx).coerceAtLeast(0f) / 2f)
            val centerX = size.width / 2f
            val startX = if (pointsRight) centerX - halfSpanX else centerX + halfSpanX
            val tipX = if (pointsRight) centerX + halfSpanX else centerX - halfSpanX
            val path = Path().apply {
                moveTo(startX, halfStroke)
                lineTo(tipX, centerY)
                lineTo(startX, bottomY)
            }
            drawPath(
                path = path,
                color = color,
                style = Stroke(
                    width = strokePx,
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round,
                ),
            )
        }
    }

    private fun splitHandleChevronColor(darkTheme: Boolean): Color {
        return if (darkTheme) {
            Color(0xFFD1D5DB).copy(alpha = 0.8f)
        } else {
            Color(0xFF00BCD4).copy(alpha = 0.85f)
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
