package vad.dashing.tbox.phone

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect as AndroidRect
import android.graphics.RectF
import android.graphics.SweepGradient
import android.graphics.Typeface
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.text.TextPaint
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.Toast
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import vad.dashing.tbox.R
import vad.dashing.tbox.assistant.AssistantOrchestrator
import vad.dashing.tbox.ui.MyLifecycleOwner
import vad.dashing.tbox.ui.ProvideUiClickSounds
import vad.dashing.tbox.ui.launcher.LauncherActiveAmbilightState
import vad.dashing.tbox.ui.launcher.LauncherAmbilightUiState
import vad.dashing.tbox.ui.launcher.LauncherAppConfigStore
import vad.dashing.tbox.ui.launcher.LauncherColors
import vad.dashing.tbox.ui.launcher.LauncherEmbeddedBoundsState
import vad.dashing.tbox.ui.launcher.LauncherThemeState
import vad.dashing.tbox.ui.launcher.calculateNewSettingsOverlayBounds
import vad.dashing.tbox.ui.launcher.floatingDesktopCardSurface
import vad.dashing.tbox.ui.theme.TboxAppTheme
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.roundToInt

internal data class IncomingCallBubbleUiState(
    val callSnapshot: PhoneCallSnapshot = PhoneCallSnapshot(),
    val callerName: String? = null,
    val assistantStatus: String? = null,
)

private class BubbleGlowState {
    var darkTheme: Boolean = true
    var lastAlpha: Float = -1f
    var lastDark: Boolean = true
    val alphaLevels = IntArray(GLOW_STEPS)
    var sweepGradient: SweepGradient? = null
    val matrix = Matrix()
    val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    val rect = RectF()

    companion object {
        const val GLOW_STEPS = 18
    }
}

private class BubbleCardBounds {
    var bounds: Rect? = null
}

internal data class BubbleXRange(
    val minX: Int,
    val maxX: Int,
    val centeredX: Int,
)

internal fun calculateIncomingCallBubbleXRange(
    usableLeft: Int,
    usableRight: Int,
    screenWidthPx: Int,
    windowWidthPx: Int,
    marginHPx: Int,
): BubbleXRange {
    val usableWidth = (usableRight - usableLeft).coerceAtLeast(0)
    val safeScreenWidth = screenWidthPx.coerceAtLeast(usableRight)
    return if (windowWidthPx <= usableWidth + marginHPx * 2) {
        val minX = usableLeft - marginHPx
        val maxX = (usableRight - windowWidthPx + marginHPx).coerceAtLeast(minX)
        val centered = ((usableLeft + usableRight) / 2 - windowWidthPx / 2).coerceIn(minX, maxX)
        BubbleXRange(minX = minX, maxX = maxX, centeredX = centered)
    } else {
        val minX = -marginHPx
        val maxX = (safeScreenWidth - windowWidthPx + marginHPx).coerceAtLeast(minX)
        val centered = (safeScreenWidth / 2 - windowWidthPx / 2).coerceIn(minX, maxX)
        BubbleXRange(minX = minX, maxX = maxX, centeredX = centered)
    }
}

internal fun calculateIncomingCallBubbleCardWidthPx(
    minWidthPx: Int,
    maxWidthPx: Int,
    nonTextWidthPx: Int,
    maxTextWidthPx: Int,
    slackPx: Int,
): Int {
    val safeMin = minWidthPx.coerceAtMost(maxWidthPx)
    return (nonTextWidthPx + maxTextWidthPx + slackPx).coerceIn(safeMin, maxWidthPx)
}

internal fun shouldWrapCallerNameByWords(
    text: String,
    singleLineWidthPx: Int,
    longestWordWidthPx: Int,
    maxTextWidthPx: Int,
): Boolean {
    if (singleLineWidthPx <= maxTextWidthPx) return false
    val words = text.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    return words.size > 1 && longestWordWidthPx <= maxTextWidthPx
}

internal object IncomingCallOverlayWindow {
    private const val TAG = "IncomingCallOverlay"
    private const val HIDE_ANIM_MS = 220L
    private const val MARGIN_H_DP = 28f
    private const val MARGIN_TOP_DP = 48f
    private const val CORNER_RADIUS_DP = 36f
    private const val TOP_OFFSET_DP = 16f
    private const val CARD_WIDTH_SLACK_DP = 16f
    private const val TIMER_GAP_DP = 12f

    private const val INCOMING_BUTTON_DP = 128f
    private const val INCOMING_ICON_DP = 60f
    private const val INCOMING_NAME_SP = 46f
    private const val INCOMING_NUMBER_SP = 32f
    private const val INCOMING_STATUS_SP = 24f

    private const val CALL_BUTTON_DP = 64f
    private const val CALL_ICON_DP = 30f
    private const val CALL_MIC_ICON_DP = 28f
    private const val CALL_NAME_SP = 23f
    private const val CALL_TIMER_SP = 20f
    private const val CALL_NUMBER_SP = 16f

    private val mainHandler = Handler(Looper.getMainLooper())
    private var windowManager: WindowManager? = null
    private var rootView: DraggableBubbleContainer? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var lifecycleOwner: MyLifecycleOwner? = null
    private val visibleState = mutableStateOf(false)
    private var showGeneration: Long = 0L
    private var pendingRemoveRunnable: Runnable? = null

    private var savedX: Int? = null
    private var savedY: Int? = null
    private var userDragged: Boolean = false

    private val _uiState = MutableStateFlow(IncomingCallBubbleUiState())
    val uiState: StateFlow<IncomingCallBubbleUiState> = _uiState.asStateFlow()

    fun isShowing(): Boolean = rootView != null && visibleState.value

    fun updateCallState(snapshot: PhoneCallSnapshot, callerName: String?) {
        _uiState.update { current ->
            current.copy(
                callSnapshot = snapshot,
                callerName = callerName,
            )
        }
    }

    fun updateAssistantStatus(status: String?) {
        _uiState.update { current ->
            current.copy(assistantStatus = status)
        }
    }

    fun show(context: Context) {
        val appContext = context.applicationContext
        mainHandler.post {
            showOnMain(appContext)
        }
    }

    fun hide() {
        mainHandler.post {
            hideOnMain()
        }
    }

    private fun hideOnMain() {
        if (rootView == null) return
        visibleState.value = false
        pendingRemoveRunnable?.let { mainHandler.removeCallbacks(it) }
        val gen = showGeneration
        val runnable = Runnable {
            if (showGeneration == gen && !visibleState.value) {
                removeWindowNow()
            }
        }
        pendingRemoveRunnable = runnable
        mainHandler.postDelayed(runnable, HIDE_ANIM_MS + 100L)
    }

    private fun removeWindowNow() {
        pendingRemoveRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingRemoveRunnable = null
        val view = rootView
        val wm = windowManager
        val owner = lifecycleOwner
        rootView = null
        windowManager = null
        layoutParams = null
        lifecycleOwner = null
        userDragged = false
        if (view != null && wm != null) {
            runCatching {
                wm.removeView(view)
            }.onFailure { err ->
                Log.w(TAG, "Failed to remove incoming call bubble: ${err.message}")
            }
        }
        if (owner != null) {
            runCatching { owner.destroyAndClear() }
        }
    }

    private fun showOnMain(context: Context) {
        if (!Settings.canDrawOverlays(context)) {
            Log.w(TAG, "SYSTEM_ALERT_WINDOW is not granted")
            return
        }
        pendingRemoveRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingRemoveRunnable = null

        if (rootView != null) {
            visibleState.value = true
            return
        }

        val wm = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return
        val density = context.resources.displayMetrics.density
        val usableBounds = calculateNewSettingsOverlayBounds(context)
        val screenWidthPx = context.resources.displayMetrics.widthPixels.coerceAtLeast(usableBounds.right)
        val marginHPx = (MARGIN_H_DP * density).roundToInt()
        val marginTopPx = (MARGIN_TOP_DP * density).roundToInt()
        val initialWindowWidthPx = estimateInitialWindowWidthPx(
            context = context,
            state = _uiState.value,
            usableBounds = usableBounds,
        )

        val defaultX = calculateIncomingCallBubbleXRange(
            usableLeft = usableBounds.left,
            usableRight = usableBounds.right,
            screenWidthPx = screenWidthPx,
            windowWidthPx = initialWindowWidthPx,
            marginHPx = marginHPx,
        ).centeredX
        val defaultY = (usableBounds.top + (TOP_OFFSET_DP * density).roundToInt() - marginTopPx)
            .coerceAtLeast(0)

        val initialX = if (userDragged && savedX != null) savedX!! else defaultX
        val initialY = if (userDragged && savedY != null) savedY!! else defaultY

        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val params = WindowManager.LayoutParams(
            initialWindowWidthPx,
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = initialX
            y = initialY
        }

        val owner = MyLifecycleOwner().apply {
            setCurrentState(Lifecycle.State.RESUMED)
        }
        val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
        val gen = ++showGeneration

        val container = DraggableBubbleContainer(context, touchSlop).apply {
            setViewTreeLifecycleOwner(owner)
            setViewTreeSavedStateRegistryOwner(owner)
            setViewTreeViewModelStoreOwner(owner)
        }

        val composeView = ComposeView(context).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            setViewTreeLifecycleOwner(owner)
            setViewTreeSavedStateRegistryOwner(owner)
            setViewTreeViewModelStoreOwner(owner)
            setContent {
                val isVisible by visibleState
                val state by uiState.collectAsStateWithLifecycle()
                ProvideUiClickSounds {
                    TboxAppTheme(theme = if (LauncherThemeState.darkTheme) 2 else 1) {
                        IncomingCallBubbleContent(
                            visible = isVisible,
                            state = state,
                            onDismissRequest = { hide() },
                            onHiddenAnimationEnd = {
                                if (showGeneration == gen && !visibleState.value) {
                                    removeWindowNow()
                                }
                            },
                        )
                    }
                }
            }
        }
        container.addView(composeView)

        try {
            wm.addView(container, params)
            windowManager = wm
            rootView = container
            layoutParams = params
            lifecycleOwner = owner
            visibleState.value = true
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to add incoming call bubble: ${t.message}")
            runCatching { owner.destroyAndClear() }
        }
    }

    private fun updatePosition(context: Context, targetX: Float, targetY: Float) {
        val view = rootView ?: return
        val wm = windowManager ?: return
        val params = layoutParams ?: return
        if (!view.isAttachedToWindow) return

        val density = context.resources.displayMetrics.density
        val bounds = calculateNewSettingsOverlayBounds(context)
        val screenWidthPx = context.resources.displayMetrics.widthPixels.coerceAtLeast(bounds.right)
        val marginHPx = (MARGIN_H_DP * density).roundToInt()
        val marginTopPx = (MARGIN_TOP_DP * density).roundToInt()

        val xRange = calculateIncomingCallBubbleXRange(
            usableLeft = bounds.left,
            usableRight = bounds.right,
            screenWidthPx = screenWidthPx,
            windowWidthPx = view.width,
            marginHPx = marginHPx,
        )
        val minY = bounds.top - marginTopPx
        val maxY = (bounds.bottom - view.height + marginHPx).coerceAtLeast(minY)

        val clampedX = targetX.roundToInt().coerceIn(xRange.minX, xRange.maxX)
        val clampedY = targetY.roundToInt().coerceIn(minY, maxY)
        if (clampedX == params.x && clampedY == params.y) return

        params.x = clampedX
        params.y = clampedY
        savedX = clampedX
        savedY = clampedY
        userDragged = true
        runCatching {
            wm.updateViewLayout(view, params)
        }.onFailure { err ->
            Log.w(TAG, "Failed to drag incoming call bubble: ${err.message}")
        }
    }

    @SuppressLint("ViewConstructor")
    private class DraggableBubbleContainer(
        private val hostContext: Context,
        private val touchSlop: Int,
    ) : FrameLayout(hostContext) {
        private var startRawX = 0f
        private var startRawY = 0f
        private var startWindowX = 0
        private var startWindowY = 0
        private var dragging = false

        override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startRawX = ev.rawX
                    startRawY = ev.rawY
                    startWindowX = IncomingCallOverlayWindow.layoutParams?.x ?: 0
                    startWindowY = IncomingCallOverlayWindow.layoutParams?.y ?: 0
                    dragging = false
                }

                MotionEvent.ACTION_MOVE -> {
                    val dx = ev.rawX - startRawX
                    val dy = ev.rawY - startRawY
                    if (!dragging && hypot(dx.toDouble(), dy.toDouble()).toFloat() > touchSlop) {
                        dragging = true
                        val cancel = MotionEvent.obtain(ev)
                        cancel.action = MotionEvent.ACTION_CANCEL
                        super.dispatchTouchEvent(cancel)
                        cancel.recycle()
                    }
                    if (dragging) {
                        updatePosition(hostContext, startWindowX + dx, startWindowY + dy)
                        return true
                    }
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (dragging) {
                        dragging = false
                        return true
                    }
                }
            }
            return super.dispatchTouchEvent(ev)
        }
    }

    @Composable
    private fun IncomingCallBubbleContent(
        visible: Boolean,
        state: IncomingCallBubbleUiState,
        onDismissRequest: () -> Unit,
        onHiddenAnimationEnd: () -> Unit,
    ) {
        val context = LocalContext.current
        val rootViewRef = LocalView.current
        val scope = rememberCoroutineScope()
        val isDarkTheme = LauncherThemeState.darkTheme
        val floatingUiRevision by LauncherAppConfigStore.experimentalFloatingUiRevisionFlow
            .collectAsStateWithLifecycle()
        val floatingUiEnabled = remember(context, floatingUiRevision) {
            LauncherAppConfigStore.experimentalFloatingUi(context)
        }
        val cardBorderRevision by LauncherAppConfigStore.floatingUiCardBorderRevisionFlow
            .collectAsStateWithLifecycle()
        val cardBorderEnabled = remember(context, cardBorderRevision) {
            LauncherAppConfigStore.floatingUiCardBorder(context)
        }
        val ambilightState = LauncherActiveAmbilightState.currentState.value
            ?: LauncherAmbilightUiState.Disabled
        val callFailedText = stringResource(R.string.dialer_call_action_failed)

        val textPrimary = LauncherColors.TextPrimary
        val textSecondary = LauncherColors.TextSecondary
        val cardClassicBg = LauncherColors.SurfaceDark
        val cardClassicBorder = LauncherColors.SettingsBorder
        val glowColors = remember(isDarkTheme) {
            if (isDarkTheme) {
                listOf(Color(0xFF10B981), Color(0xFF34D399), Color(0xFF059669))
            } else {
                listOf(Color(0xFF059669), Color(0xFF10B981), Color(0xFF047857))
            }
        }
        val glowState = remember { BubbleGlowState() }
        val cardBounds = remember { BubbleCardBounds() }
        val screenCoords = remember { IntArray(2) }
        val shape = remember { RoundedCornerShape(CORNER_RADIUS_DP.dp) }

        val infinite = rememberInfiniteTransition(label = "incoming_call_glow")
        val rotation by infinite.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 3600, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "incoming_call_glow_angle",
        )
        val appearance = remember { Animatable(0f) }
        val glowIntensity = remember { Animatable(0f) }

        LaunchedEffect(visible) {
            if (visible) {
                launch {
                    appearance.animateTo(1f, tween(240))
                }
                glowIntensity.animateTo(1f, tween(320))
            } else {
                launch {
                    glowIntensity.animateTo(0f, tween(180))
                }
                appearance.animateTo(0f, tween(HIDE_ANIM_MS.toInt()))
                onHiddenAnimationEnd()
            }
        }

        val call = state.callSnapshot
        val isIncoming = call.callState == PhoneCallState.INCOMING
        var nowElapsedMs by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
        LaunchedEffect(call.callState, call.callStartedAtElapsedMs) {
            if (call.callState == PhoneCallState.ACTIVE && call.callStartedAtElapsedMs > 0L) {
                while (true) {
                    nowElapsedMs = SystemClock.elapsedRealtime()
                    delay(500L)
                }
            }
        }

        val statusLabel = when (call.callState) {
            PhoneCallState.ACTIVE -> if (call.callStartedAtElapsedMs > 0L) {
                CallerIdResolver.formatDuration(nowElapsedMs - call.callStartedAtElapsedMs)
            } else {
                stringResource(R.string.dialer_state_active)
            }
            PhoneCallState.DIALING -> stringResource(R.string.dialer_state_dialing)
            PhoneCallState.HELD -> stringResource(R.string.dialer_state_held)
            else -> ""
        }
        val assistantStatus = state.assistantStatus?.takeIf { it.isNotBlank() }

        val buttonSize = (if (isIncoming) INCOMING_BUTTON_DP else CALL_BUTTON_DP).dp
        val iconSize = (if (isIncoming) INCOMING_ICON_DP else CALL_ICON_DP).dp
        val nameFontSize = (if (isIncoming) INCOMING_NAME_SP else CALL_NAME_SP).sp
        val numberFontSize = (if (isIncoming) INCOMING_NUMBER_SP else CALL_NUMBER_SP).sp
        val cardPadH = (if (isIncoming) 32f else 22f).dp
        val cardPadV = (if (isIncoming) 22f else 14f).dp
        val buttonGap = (if (isIncoming) 20f else 12f).dp
        val buttonsToTextGap = (if (isIncoming) 28f else 16f).dp
        val localDensityObj = LocalDensity.current
        val localDensity = localDensityObj.density.coerceAtLeast(0.1f)
        val localFontScale = localDensityObj.fontScale
        val contentRowBounds by LauncherEmbeddedBoundsState.contentRowBoundsFlow
            .collectAsStateWithLifecycle()
        val leftPanelBounds by LauncherEmbeddedBoundsState.leftPanelBoundsFlow
            .collectAsStateWithLifecycle()
        val adasPanelRevision by LauncherAppConfigStore.adasPanelVisibleRevisionFlow
            .collectAsStateWithLifecycle()
        val sidebarWidthRevision by LauncherAppConfigStore.sidebarWidthRevisionFlow
            .collectAsStateWithLifecycle()
        val usableBounds = remember(
            context,
            contentRowBounds,
            leftPanelBounds,
            adasPanelRevision,
            sidebarWidthRevision,
        ) {
            calculateNewSettingsOverlayBounds(context)
        }
        val resources = LocalResources.current
        val screenWidthPx = remember(resources, usableBounds) {
            resources.displayMetrics.widthPixels.coerceAtLeast(usableBounds.right)
        }
        val marginHPx = with(localDensityObj) { MARGIN_H_DP.dp.roundToPx() }
        val maxCardWidthPx = (screenWidthPx - marginHPx * 2).coerceAtLeast(
            with(localDensityObj) { 340.dp.roundToPx() },
        )
        val minCardWidthPx = with(localDensityObj) {
            (if (isIncoming) 560f else 340f).dp.roundToPx()
        }.coerceAtMost(maxCardWidthPx)
        val nonTextWidthPx = with(localDensityObj) {
            (buttonSize * 2 + buttonGap + buttonsToTextGap + cardPadH * 2).roundToPx()
        }
        val slackPx = with(localDensityObj) { CARD_WIDTH_SLACK_DP.dp.roundToPx() }
        val timerGapPx = with(localDensityObj) { TIMER_GAP_DP.dp.roundToPx() }

        val callerNameText = state.callerName ?: stringResource(R.string.dialer_unknown_caller)
        val baseTextStyle = LocalTextStyle.current
        val nameTextStyle = remember(baseTextStyle, nameFontSize) {
            baseTextStyle.copy(
                fontSize = nameFontSize,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Start,
            )
        }
        val numberTextStyle = remember(baseTextStyle, numberFontSize) {
            baseTextStyle.copy(
                fontSize = numberFontSize,
                fontWeight = FontWeight.Normal,
            )
        }
        val statusTextStyle = remember(baseTextStyle) {
            baseTextStyle.copy(
                fontSize = INCOMING_STATUS_SP.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
        val timerTextStyle = remember(baseTextStyle) {
            baseTextStyle.copy(
                fontSize = CALL_TIMER_SP.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
        val textMeasurer = rememberTextMeasurer()

        val nameSingleLineWidthPx = remember(
            textMeasurer,
            callerNameText,
            nameTextStyle,
            localDensity,
            localFontScale,
        ) {
            textMeasurer.measure(
                text = AnnotatedString(callerNameText),
                style = nameTextStyle,
                maxLines = 1,
                softWrap = false,
            ).size.width
        }
        val longestNameWordWidthPx = remember(
            textMeasurer,
            callerNameText,
            nameTextStyle,
            localDensity,
            localFontScale,
        ) {
            callerNameText
                .trim()
                .split(Regex("\\s+"))
                .filter { it.isNotEmpty() }
                .maxOfOrNull { word ->
                    textMeasurer.measure(
                        text = AnnotatedString(word),
                        style = nameTextStyle,
                        maxLines = 1,
                        softWrap = false,
                    ).size.width
                } ?: nameSingleLineWidthPx
        }
        val timerSectionWidthPx = remember(
            textMeasurer,
            isIncoming,
            statusLabel,
            timerTextStyle,
            timerGapPx,
            localDensity,
            localFontScale,
        ) {
            if (!isIncoming && statusLabel.isNotBlank()) {
                val timerWidth = textMeasurer.measure(
                    text = AnnotatedString(statusLabel),
                    style = timerTextStyle,
                    maxLines = 1,
                    softWrap = false,
                ).size.width
                timerGapPx + timerWidth
            } else {
                0
            }
        }
        val numberWidthPx = remember(
            textMeasurer,
            call.number,
            numberTextStyle,
            localDensity,
            localFontScale,
        ) {
            if (call.number.isNotBlank()) {
                textMeasurer.measure(
                    text = AnnotatedString(call.number),
                    style = numberTextStyle,
                    maxLines = 1,
                    softWrap = false,
                ).size.width
            } else {
                0
            }
        }
        val assistantStatusWidthPx = remember(
            textMeasurer,
            isIncoming,
            assistantStatus,
            statusTextStyle,
            localDensity,
            localFontScale,
        ) {
            if (isIncoming && assistantStatus != null) {
                textMeasurer.measure(
                    text = AnnotatedString(assistantStatus),
                    style = statusTextStyle,
                    maxLines = 1,
                    softWrap = false,
                ).size.width
            } else {
                0
            }
        }

        val maxContentTextWidthPx = maxOf(
            nameSingleLineWidthPx + timerSectionWidthPx,
            numberWidthPx,
            assistantStatusWidthPx,
        )
        val cardWidthPx = calculateIncomingCallBubbleCardWidthPx(
            minWidthPx = minCardWidthPx,
            maxWidthPx = maxCardWidthPx,
            nonTextWidthPx = nonTextWidthPx,
            maxTextWidthPx = maxContentTextWidthPx,
            slackPx = slackPx,
        )
        val windowWidthPx = cardWidthPx + marginHPx * 2
        val cardWidthDp = with(localDensityObj) { cardWidthPx.toDp() }
        val availableColumnWidthPx = (cardWidthPx - nonTextWidthPx).coerceAtLeast(1)
        val availableNameWidthPx = (availableColumnWidthPx - timerSectionWidthPx).coerceAtLeast(1)
        val wrapNameByWords = shouldWrapCallerNameByWords(
            text = callerNameText,
            singleLineWidthPx = nameSingleLineWidthPx,
            longestWordWidthPx = longestNameWordWidthPx,
            maxTextWidthPx = availableNameWidthPx,
        )

        LaunchedEffect(visible, windowWidthPx, usableBounds, screenWidthPx, marginHPx) {
            if (visible) {
                updateWindowSizeAndPosition(
                    windowWidthPx = windowWidthPx,
                    usableBounds = usableBounds,
                    screenWidthPx = screenWidthPx,
                    marginHPx = marginHPx,
                )
            }
        }

        Box(
            modifier = Modifier
                .graphicsLayer {
                    val t = appearance.value
                    alpha = t
                    val scale = 0.94f + 0.06f * t
                    scaleX = scale
                    scaleY = scale
                    translationY = -20f * (1f - t)
                }
                .padding(
                    start = MARGIN_H_DP.dp,
                    top = MARGIN_TOP_DP.dp,
                    end = MARGIN_H_DP.dp,
                    bottom = MARGIN_H_DP.dp,
                ),
            contentAlignment = Alignment.TopCenter,
        ) {
            Box(
                modifier = Modifier
                    .onGloballyPositioned { coords ->
                        rootViewRef.getLocationOnScreen(screenCoords)
                        val pos = coords.localToRoot(Offset.Zero)
                        cardBounds.bounds = Rect(
                            offset = Offset(
                                screenCoords[0] + pos.x,
                                screenCoords[1] + pos.y,
                            ),
                            size = Size(
                                coords.size.width.toFloat(),
                                coords.size.height.toFloat(),
                            ),
                        )
                    }
                    .drawBehind {
                        val intensity = glowIntensity.value.coerceIn(0f, 1f)
                        if (intensity <= 0.001f || size.width <= 0f || size.height <= 0f) return@drawBehind
                        if (glowState.sweepGradient == null || glowState.darkTheme != isDarkTheme) {
                            val gradient = SweepGradient(
                                0f,
                                0f,
                                intArrayOf(
                                    glowColors[0].toArgb(),
                                    glowColors[1].toArgb(),
                                    glowColors[2].toArgb(),
                                    glowColors[0].toArgb(),
                                ),
                                floatArrayOf(0f, 0.333f, 0.667f, 1f),
                            )
                            glowState.sweepGradient = gradient
                            glowState.darkTheme = isDarkTheme
                            glowState.glowPaint.shader = gradient
                            glowState.ringPaint.shader = gradient
                        }
                        glowState.matrix.setRotate(rotation)
                        glowState.matrix.postTranslate(size.width / 2f, size.height / 2f)
                        glowState.sweepGradient?.setLocalMatrix(glowState.matrix)

                        if (glowState.lastAlpha != intensity || glowState.lastDark != isDarkTheme) {
                            val peak = (if (isDarkTheme) 0.8f else 0.72f) * intensity
                            for (i in 0 until BubbleGlowState.GLOW_STEPS) {
                                val t = (i + 1).toFloat() / BubbleGlowState.GLOW_STEPS.toFloat()
                                glowState.alphaLevels[i] = (peak * (1f - t) * (1f - t) * 42f)
                                    .roundToInt()
                                    .coerceIn(0, 255)
                            }
                            glowState.lastAlpha = intensity
                            glowState.lastDark = isDarkTheme
                        }

                        val strokePx = 3.dp.toPx()
                        val maxSpreadPx = 22.dp.toPx()
                        val radiusPx = CORNER_RADIUS_DP.dp.toPx()
                            .coerceAtMost(minOf(size.width, size.height) / 2f)
                        drawIntoCanvas { canvas ->
                            val nc = canvas.nativeCanvas
                            for (i in 0 until BubbleGlowState.GLOW_STEPS) {
                                val a = glowState.alphaLevels[i]
                                if (a <= 0) continue
                                val w = ((BubbleGlowState.GLOW_STEPS - i).toFloat() / BubbleGlowState.GLOW_STEPS) * maxSpreadPx
                                val expand = w / 2f
                                glowState.glowPaint.strokeWidth = w
                                glowState.glowPaint.alpha = a
                                glowState.rect.set(-expand, -expand, size.width + expand, size.height + expand)
                                nc.drawRoundRect(glowState.rect, radiusPx + expand, radiusPx + expand, glowState.glowPaint)
                            }
                            glowState.ringPaint.strokeWidth = strokePx
                            glowState.ringPaint.alpha = (intensity * 255f).roundToInt().coerceIn(0, 255)
                            glowState.rect.set(0f, 0f, size.width, size.height)
                            nc.drawRoundRect(glowState.rect, radiusPx, radiusPx, glowState.ringPaint)
                        }
                    }
                    .floatingDesktopCardSurface(
                        floatingUiEnabled = floatingUiEnabled,
                        isDarkTheme = isDarkTheme,
                        ambilightState = ambilightState,
                        cardBoundsProvider = { cardBounds.bounds },
                        cornerRadius = CORNER_RADIUS_DP.dp,
                        borderEnabled = cardBorderEnabled,
                        classicBackgroundColor = cardClassicBg,
                        classicBorderColor = cardClassicBorder,
                    )
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismissRequest,
                    )
                    .width(cardWidthDp)
                    .padding(horizontal = cardPadH, vertical = cardPadV),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(buttonsToTextGap),
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(buttonGap),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (isIncoming) {
                            CircleActionButton(
                                size = buttonSize,
                                background = Color(0xFF10B981),
                                onClick = {
                                    AssistantOrchestrator.cancelIncomingCallAnnouncement()
                                    scope.launch {
                                        val res = withContext(Dispatchers.IO) {
                                            PhoneCallStateRepository.answerCall(context)
                                        }
                                        if (res is PhoneCallControlResult.Failure) {
                                            Toast.makeText(context, res.message.ifBlank { callFailedText }, Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                },
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Phone,
                                    contentDescription = stringResource(R.string.dialer_answer_cd),
                                    tint = Color.White,
                                    modifier = Modifier.size(iconSize),
                                )
                            }
                            CircleActionButton(
                                size = buttonSize,
                                background = Color(0xFFEF4444),
                                onClick = {
                                    AssistantOrchestrator.cancelIncomingCallAnnouncement()
                                    scope.launch {
                                        val res = withContext(Dispatchers.IO) {
                                            PhoneCallStateRepository.rejectCall(context)
                                        }
                                        if (res is PhoneCallControlResult.Failure) {
                                            Toast.makeText(context, res.message.ifBlank { callFailedText }, Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                },
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Phone,
                                    contentDescription = stringResource(R.string.dialer_decline_cd),
                                    tint = Color.White,
                                    modifier = Modifier
                                        .size(iconSize)
                                        .rotate(135f),
                                )
                            }
                        } else {
                            val muteBg = when {
                                call.micMuted -> Color(0xFF10B981).copy(alpha = 0.35f)
                                isDarkTheme -> Color.White.copy(alpha = 0.16f)
                                else -> Color.Black.copy(alpha = 0.10f)
                            }
                            CircleActionButton(
                                size = buttonSize,
                                background = muteBg,
                                onClick = {
                                    scope.launch {
                                        withContext(Dispatchers.IO) {
                                            PhoneCallStateRepository.toggleMicMute(context)
                                        }
                                    }
                                },
                            ) {
                                MicIcon(
                                    muted = call.micMuted,
                                    tint = textPrimary,
                                    modifier = Modifier.size(CALL_MIC_ICON_DP.dp),
                                )
                            }
                            CircleActionButton(
                                size = buttonSize,
                                background = Color(0xFFEF4444),
                                onClick = {
                                    scope.launch {
                                        val res = withContext(Dispatchers.IO) {
                                            PhoneCallStateRepository.hangupCall(context)
                                        }
                                        if (res is PhoneCallControlResult.Failure) {
                                            Toast.makeText(context, res.message.ifBlank { callFailedText }, Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                },
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Phone,
                                    contentDescription = stringResource(R.string.dialer_hangup_cd),
                                    tint = Color.White,
                                    modifier = Modifier
                                        .size(iconSize)
                                        .rotate(135f),
                                )
                            }
                        }
                    }

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(if (isIncoming) 4.dp else 2.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(TIMER_GAP_DP.dp),
                        ) {
                            Text(
                                text = callerNameText,
                                style = nameTextStyle,
                                color = textPrimary,
                                maxLines = if (wrapNameByWords) 2 else 1,
                                softWrap = wrapNameByWords,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Start,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            if (!isIncoming && statusLabel.isNotBlank()) {
                                val accent = if (call.callState == PhoneCallState.ACTIVE) {
                                    Color(0xFF10B981)
                                } else {
                                    textSecondary
                                }
                                Text(
                                    text = statusLabel,
                                    style = timerTextStyle,
                                    color = accent,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }
                        if (call.number.isNotBlank()) {
                            Text(
                                text = call.number,
                                style = numberTextStyle,
                                color = textSecondary,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (isIncoming && assistantStatus != null) {
                            Text(
                                text = assistantStatus,
                                style = statusTextStyle,
                                color = Color(0xFF10B981),
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }

    private fun estimateInitialWindowWidthPx(
        context: Context,
        state: IncomingCallBubbleUiState,
        usableBounds: AndroidRect,
    ): Int {
        val metrics = context.resources.displayMetrics
        val density = metrics.density
        val marginHPx = (MARGIN_H_DP * density).roundToInt()
        val screenWidthPx = metrics.widthPixels.coerceAtLeast(usableBounds.right)
        val maxCardWidthPx = (screenWidthPx - marginHPx * 2).coerceAtLeast((340f * density).roundToInt())
        val isIncoming = state.callSnapshot.callState == PhoneCallState.INCOMING
        val minCardWidthPx = ((if (isIncoming) 560f else 340f) * density).roundToInt()
            .coerceAtMost(maxCardWidthPx)
        val buttonSizeDp = if (isIncoming) INCOMING_BUTTON_DP else CALL_BUTTON_DP
        val buttonGapDp = if (isIncoming) 20f else 12f
        val buttonsToTextGapDp = if (isIncoming) 28f else 16f
        val cardPadHDp = if (isIncoming) 32f else 22f
        val nonTextWidthPx = ((buttonSizeDp * 2f + buttonGapDp + buttonsToTextGapDp + cardPadHDp * 2f) * density)
            .roundToInt()
        val slackPx = (CARD_WIDTH_SLACK_DP * density).roundToInt()

        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG)
        fun measureSp(text: String, sizeSp: Float, bold: Boolean): Int {
            if (text.isEmpty()) return 0
            paint.typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            paint.textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sizeSp, metrics)
            return ceil(paint.measureText(text).toDouble()).toInt()
        }

        val callerName = state.callerName ?: context.getString(R.string.dialer_unknown_caller)
        val nameWidthPx = measureSp(callerName, if (isIncoming) INCOMING_NAME_SP else CALL_NAME_SP, bold = true)
        val timerWidthPx = if (!isIncoming) {
            val statusText = when (state.callSnapshot.callState) {
                PhoneCallState.ACTIVE -> if (state.callSnapshot.callStartedAtElapsedMs > 0L) "00:00" else context.getString(R.string.dialer_state_active)
                PhoneCallState.DIALING -> context.getString(R.string.dialer_state_dialing)
                PhoneCallState.HELD -> context.getString(R.string.dialer_state_held)
                else -> ""
            }
            if (statusText.isNotBlank()) {
                (TIMER_GAP_DP * density).roundToInt() + measureSp(statusText, CALL_TIMER_SP, bold = true)
            } else {
                0
            }
        } else {
            0
        }
        val numberWidthPx = measureSp(
            state.callSnapshot.number,
            if (isIncoming) INCOMING_NUMBER_SP else CALL_NUMBER_SP,
            bold = false,
        )
        val assistantStatusWidthPx = if (isIncoming && !state.assistantStatus.isNullOrBlank()) {
            measureSp(state.assistantStatus, INCOMING_STATUS_SP, bold = true)
        } else {
            0
        }
        val maxTextWidthPx = maxOf(nameWidthPx + timerWidthPx, numberWidthPx, assistantStatusWidthPx)
        val cardWidthPx = calculateIncomingCallBubbleCardWidthPx(
            minWidthPx = minCardWidthPx,
            maxWidthPx = maxCardWidthPx,
            nonTextWidthPx = nonTextWidthPx,
            maxTextWidthPx = maxTextWidthPx,
            slackPx = slackPx,
        )
        return cardWidthPx + marginHPx * 2
    }

    private fun updateWindowSizeAndPosition(
        windowWidthPx: Int,
        usableBounds: AndroidRect,
        screenWidthPx: Int,
        marginHPx: Int,
    ) {
        val view = rootView ?: return
        val wm = windowManager ?: return
        val params = layoutParams ?: return
        if (!view.isAttachedToWindow) return
        val xRange = calculateIncomingCallBubbleXRange(
            usableLeft = usableBounds.left,
            usableRight = usableBounds.right,
            screenWidthPx = screenWidthPx,
            windowWidthPx = windowWidthPx,
            marginHPx = marginHPx,
        )
        val nextX = if (userDragged) {
            params.x.coerceIn(xRange.minX, xRange.maxX)
        } else {
            xRange.centeredX
        }
        if (params.width == windowWidthPx && params.x == nextX) return
        params.width = windowWidthPx
        params.x = nextX
        if (userDragged) {
            savedX = nextX
        }
        runCatching { wm.updateViewLayout(view, params) }
            .onFailure { Log.w(TAG, "Failed to resize incoming call bubble: ${it.message}") }
    }

    @Composable
    private fun CircleActionButton(
        size: Dp,
        background: Color,
        onClick: () -> Unit,
        content: @Composable () -> Unit,
    ) {
        Box(
            modifier = Modifier
                .size(size)
                .clip(CircleShape)
                .background(background)
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            content()
        }
    }

    @Composable
    internal fun MicIcon(
        muted: Boolean,
        tint: Color,
        modifier: Modifier = Modifier,
    ) {
        Canvas(modifier = modifier) {
            val w = size.width
            val h = size.height
            val stroke = Stroke(width = w * 0.085f, cap = StrokeCap.Round)
            drawRoundRect(
                color = tint,
                topLeft = Offset(w * 0.34f, h * 0.14f),
                size = Size(w * 0.32f, h * 0.44f),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(w * 0.16f, w * 0.16f),
                style = stroke,
            )
            drawArc(
                color = tint,
                startAngle = 0f,
                sweepAngle = 180f,
                useCenter = false,
                topLeft = Offset(w * 0.22f, h * 0.30f),
                size = Size(w * 0.56f, h * 0.42f),
                style = stroke,
            )
            drawLine(
                color = tint,
                start = Offset(w * 0.50f, h * 0.72f),
                end = Offset(w * 0.50f, h * 0.88f),
                strokeWidth = stroke.width,
                cap = StrokeCap.Round,
            )
            drawLine(
                color = tint,
                start = Offset(w * 0.34f, h * 0.88f),
                end = Offset(w * 0.66f, h * 0.88f),
                strokeWidth = stroke.width,
                cap = StrokeCap.Round,
            )
            if (muted) {
                drawLine(
                    color = tint,
                    start = Offset(w * 0.16f, h * 0.16f),
                    end = Offset(w * 0.84f, h * 0.84f),
                    strokeWidth = w * 0.095f,
                    cap = StrokeCap.Round,
                )
            }
        }
    }
}
