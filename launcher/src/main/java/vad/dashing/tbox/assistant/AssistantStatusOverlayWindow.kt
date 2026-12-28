package vad.dashing.tbox.assistant

import android.content.Context
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.SweepGradient
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.math.pow
import kotlin.math.roundToInt
import vad.dashing.tbox.ui.MyLifecycleOwner
import vad.dashing.tbox.ui.launcher.LauncherActiveAmbilightState
import vad.dashing.tbox.ui.launcher.LauncherAmbilightUiState
import vad.dashing.tbox.ui.launcher.LauncherAppConfigStore
import vad.dashing.tbox.ui.launcher.LauncherColors
import vad.dashing.tbox.ui.launcher.LauncherEmbeddedBoundsState
import vad.dashing.tbox.ui.launcher.LauncherThemeState
import vad.dashing.tbox.ui.launcher.drawFloatingFrostedGlassBackground
import vad.dashing.tbox.ui.launcher.floatingCardDecoration
import vad.dashing.tbox.ui.launcher.rememberSynced30FpsClock
import vad.dashing.tbox.ui.launcher.resolveFloatingPanelSurfaceAlpha

internal fun resolveAssistantBorderColors(isDarkTheme: Boolean): List<Color> =
    if (isDarkTheme) {
        listOf(
            Color(0xFF0BE4FF), // turquoise / cyan (DarkAccentCyan)
            Color(0xFF3B82F6), // blue (BaseAccentBlue)
            Color(0xFF10B981), // green (activeGreen)
        )
    } else {
        listOf(
            Color(0xFF06B6D4), // turquoise
            Color(0xFF2563EB), // blue (LightAccentBlue)
            Color(0xFF059669), // green (light activeGreen)
        )
    }

internal fun resolveAssistantBubbleSurfaceAlpha(panelTransparencyPercent: Int): Float =
    resolveFloatingPanelSurfaceAlpha(panelTransparencyPercent)

internal data class AssistantGlowLayer(
    val widthFraction: Float,
    val alphaInt: Int,
)

/**
 * Computes outward concentric stroke layers (drawn widest-first) whose combined SRC_OVER opacity
 * follows a smooth `peakAlpha * (1 - t)^falloffPower` curve down to 0 at the outer edge.
 */
internal fun buildAssistantGlowLayers(
    steps: Int = 18,
    peakAlpha: Float,
    falloffPower: Float = 2.2f,
): List<AssistantGlowLayer> {
    if (steps <= 0 || peakAlpha <= 0f) return emptyList()
    var prevCumulative = 0f
    val layers = ArrayList<AssistantGlowLayer>(steps)
    for (k in steps downTo 1) {
        val t = (k - 0.5f) / steps.toFloat()
        val target = (peakAlpha * (1f - t).toDouble().pow(falloffPower.toDouble()).toFloat())
            .coerceIn(0f, 0.999f)
        val delta = target - prevCumulative
        if (delta > 0.0005f) {
            val strokeAlpha = (delta / (1f - prevCumulative)).coerceIn(0f, 1f)
            val alphaInt = (strokeAlpha * 255f).roundToInt()
            if (alphaInt > 0) {
                layers.add(
                    AssistantGlowLayer(
                        widthFraction = k.toFloat() / steps.toFloat(),
                        alphaInt = alphaInt,
                    ),
                )
                prevCumulative = target
            }
        }
    }
    return layers
}

internal fun fillAssistantGlowLayerAlphas(
    outAlphas: IntArray,
    peakAlpha: Float,
    falloffPower: Float = 2.2f,
) {
    val steps = outAlphas.size
    if (steps <= 0 || peakAlpha <= 0f) {
        outAlphas.fill(0)
        return
    }
    var prevCumulative = 0f
    for (i in 0 until steps) {
        val k = steps - i
        val t = (k - 0.5f) / steps.toFloat()
        val target = (peakAlpha * (1f - t).toDouble().pow(falloffPower.toDouble()).toFloat())
            .coerceIn(0f, 0.999f)
        val delta = target - prevCumulative
        if (delta > 0.0005f) {
            val strokeAlpha = (delta / (1f - prevCumulative)).coerceIn(0f, 1f)
            val alphaInt = (strokeAlpha * 255f).roundToInt()
            if (alphaInt > 0) {
                outAlphas[i] = alphaInt
                prevCumulative = target
            } else {
                outAlphas[i] = 0
            }
        } else {
            outAlphas[i] = 0
        }
    }
}

internal data class AssistantBubbleMotion(
    val alpha: Float,
    val scale: Float,
    val translationYDp: Float,
)

internal fun resolveAssistantBubbleMotion(
    progress: Float,
    startScale: Float = 0.92f,
    slideOffsetDp: Float = 20f,
): AssistantBubbleMotion {
    val p = progress.coerceIn(0f, 1f)
    return AssistantBubbleMotion(
        alpha = p,
        scale = startScale + (1f - startScale) * p,
        translationYDp = -slideOffsetDp * (1f - p),
    )
}

internal data class AssistantOverlayWindowSize(
    val widthPx: Int,
    val heightPx: Int,
)

internal fun computeAssistantOverlayWindowSize(
    screenWidthPx: Int,
    screenHeightPx: Int,
    topOffsetPx: Int,
    density: Float,
    fontScale: Float,
    maxBubbleWidthDp: Float = 1280f,
    shadowPaddingDp: Float = 28f,
    slideOffsetDp: Float = 20f,
    maxMultilineRows: Int = 12,
    multilineLineHeightSp: Float = 32f,
    transcriptLineHeightSp: Float = 34f,
    contentSpacingDp: Float = 4f,
    bubbleVerticalPaddingDp: Float = 28f,
): AssistantOverlayWindowSize {
    val safeDensity = density.coerceAtLeast(0.5f)
    val safeFontScale = fontScale.coerceAtLeast(1f)
    val shadowPadPx = (shadowPaddingDp * safeDensity).roundToInt()
    val slideOffsetPx = (slideOffsetDp * safeDensity).roundToInt()
    val desiredWidthPx = (maxBubbleWidthDp * safeDensity).roundToInt() + shadowPadPx * 2
    val widthPx = desiredWidthPx
        .coerceAtMost(screenWidthPx.coerceAtLeast(1))
        .coerceAtLeast(1)

    val maxTextHeightPx = (maxMultilineRows * multilineLineHeightSp * safeFontScale * safeDensity).roundToInt()
    val transcriptHeightPx = ((contentSpacingDp + transcriptLineHeightSp * safeFontScale) * safeDensity).roundToInt()
    val bubblePaddingPx = (bubbleVerticalPaddingDp * 2f * safeDensity).roundToInt()
    val desiredHeightPx = maxTextHeightPx + transcriptHeightPx + bubblePaddingPx + shadowPadPx * 2 + slideOffsetPx
    val availableHeightPx = (screenHeightPx - topOffsetPx).coerceAtLeast(1)
    val heightPx = desiredHeightPx.coerceAtMost(availableHeightPx).coerceAtLeast(1)

    return AssistantOverlayWindowSize(widthPx = widthPx, heightPx = heightPx)
}

/**
 * Non-blocking frosted-glass status pill shown at the top over launcher/apps while the voice
 * assistant is active. Follows system light/dark theme, general panel transparency settings,
 * and renders an animated turquoise/blue/green iridescent border.
 *
 * The visual window uses a fixed size with [WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE] so
 * `animateContentSize` never triggers frame-by-frame `WindowManager.relayoutWindow()` /
 * `CENTER_HORIZONTAL` shifts (which flicker on translucent overlays). A separate invisible
 * touch-target window tracks the bubble bounds for tap-to-dismiss while letting touches outside
 * the bubble pass through to underlying apps.
 */
internal object AssistantStatusOverlayWindow {
    private const val TAG = "AssistantOverlay"
    private const val MIN_BUBBLE_WIDTH_DP = 480f
    private const val MAX_BUBBLE_WIDTH_DP = 1280f
    private const val TOP_MARGIN_BELOW_STATUS_BAR_DP = 20f
    private const val SHADOW_PADDING_DP = 28f
    private const val SLIDE_OFFSET_DP = 20f
    private const val START_SCALE = 0.92f
    private const val ENTER_DURATION_MS = 260
    private const val EXIT_DURATION_MS = 180
    private const val GLOW_ENTER_DURATION_MS = 260
    private const val GLOW_EXIT_DURATION_MS = 180
    private const val EXIT_SAFETY_TIMEOUT_MS = 400L
    private const val CONTENT_SIZE_DURATION_MS = 220
    private const val TOUCH_BOUNDS_UPDATE_DELAY_MS = 80L
    private const val GLOW_WIDTH_DP = 24f
    private const val GLOW_STEPS = 18
    private const val GLOW_FALLOFF_POWER = 2.2f
    private const val DARK_GLOW_PEAK_ALPHA = 0.80f
    private const val LIGHT_GLOW_PEAK_ALPHA = 0.72f
    private const val BORDER_CYCLE_MS = 4_000f

    private val mainHandler = Handler(Looper.getMainLooper())
    private var windowManager: WindowManager? = null
    private var composeView: ComposeView? = null
    private var touchView: FrameLayout? = null
    private var touchLayoutParams: WindowManager.LayoutParams? = null
    private var lifecycleOwner: MyLifecycleOwner? = null
    private val isVisibleState = mutableStateOf(false)
    private var windowGeneration: Long = 0L
    private var safetyRemoveRunnable: Runnable? = null
    private var externalAutoHideRunnable: Runnable? = null
    private var touchBoundsUpdateRunnable: Runnable? = null
    private var lastAppliedTouchBounds: Rect? = null
    private var pendingTouchBounds: Rect? = null
    private var currentPhoneChoices: List<AssistantPhoneChoice> = emptyList()
    private val choiceBoundsMap: MutableMap<String, Rect> = LinkedHashMap()
    private var touchAppContext: Context? = null

    internal data class ExternalBubbleState(
        val ownerPackage: String,
        val stage: AssistantStage,
        val text: String,
        val transcript: String,
    )

    internal sealed interface ExternalBubbleActionResult {
        data object Shown : ExternalBubbleActionResult
        data object OverlayPermissionMissing : ExternalBubbleActionResult
        data class BusyByInternal(val stage: AssistantStage) : ExternalBubbleActionResult
        data class BusyByOther(val ownerPackage: String) : ExternalBubbleActionResult
        data class Hidden(val wasVisible: Boolean) : ExternalBubbleActionResult
    }

    internal data class BubbleSnapshot(
        val visible: Boolean,
        val overlayPermissionGranted: Boolean,
        val mode: String,
        val ownerPackage: String,
        val stage: AssistantStage,
        val busyByInternal: Boolean,
    )

    private val externalState = MutableStateFlow<ExternalBubbleState?>(null)

    @Volatile
    private var isShowingFlag: Boolean = false

    fun getBubbleSnapshot(context: Context): BubbleSnapshot {
        val appContext = context.applicationContext
        val internal = AssistantOrchestrator.state.value
        val external = externalState.value
        val visible = isShowingFlag
        val mode = when {
            visible && internal.isBusy -> "internal"
            visible && external != null -> "external"
            visible -> "internal"
            else -> "none"
        }
        val owner = when (mode) {
            "internal" -> appContext.packageName
            "external" -> external?.ownerPackage.orEmpty()
            else -> ""
        }
        val stage = when (mode) {
            "external" -> external?.stage ?: AssistantStage.IDLE
            "internal" -> internal.stage
            else -> AssistantStage.IDLE
        }
        return BubbleSnapshot(
            visible = visible,
            overlayPermissionGranted = Settings.canDrawOverlays(appContext),
            mode = mode,
            ownerPackage = owner,
            stage = stage,
            busyByInternal = internal.isBusy,
        )
    }

    fun show(context: Context) {
        val appContext = context.applicationContext
        mainHandler.post {
            cancelExternalAutoHide()
            externalState.value = null
            showWindowOnMain(appContext)
        }
    }

    fun showExternal(
        context: Context,
        ownerPackage: String,
        stage: AssistantStage,
        text: String,
        transcript: String,
        autoHideMs: Int,
    ): ExternalBubbleActionResult {
        val appContext = context.applicationContext
        if (!Settings.canDrawOverlays(appContext)) {
            return ExternalBubbleActionResult.OverlayPermissionMissing
        }
        val internal = AssistantOrchestrator.state.value
        if (internal.isBusy) {
            return ExternalBubbleActionResult.BusyByInternal(internal.stage)
        }
        externalState.value = ExternalBubbleState(
            ownerPackage = ownerPackage,
            stage = stage,
            text = text,
            transcript = transcript,
        )
        mainHandler.post {
            // Re-check internal priority on main thread before showing.
            if (AssistantOrchestrator.state.value.isBusy) {
                cancelExternalAutoHide()
                if (externalState.value?.ownerPackage == ownerPackage) {
                    externalState.value = null
                }
                return@post
            }
            cancelExternalAutoHide()
            showWindowOnMain(appContext)
            if (autoHideMs > 0) {
                val expectedOwner = ownerPackage
                val runnable = Runnable {
                    val current = externalState.value ?: return@Runnable
                    if (current.ownerPackage == expectedOwner && !AssistantOrchestrator.state.value.isBusy) {
                        externalState.value = null
                        hideWindowOnMain()
                    }
                }
                externalAutoHideRunnable = runnable
                mainHandler.postDelayed(runnable, autoHideMs.toLong())
            }
        }
        return ExternalBubbleActionResult.Shown
    }

    fun hideExternal(
        ownerPackage: String,
        allowAnyOwner: Boolean = false,
    ): ExternalBubbleActionResult {
        val current = externalState.value ?: return ExternalBubbleActionResult.Hidden(wasVisible = false)
        if (!allowAnyOwner && current.ownerPackage != ownerPackage) {
            return ExternalBubbleActionResult.BusyByOther(current.ownerPackage)
        }
        externalState.value = null
        mainHandler.post {
            cancelExternalAutoHide()
            if (!AssistantOrchestrator.state.value.isBusy) {
                hideWindowOnMain()
            }
        }
        return ExternalBubbleActionResult.Hidden(wasVisible = true)
    }

    private fun showWindowOnMain(appContext: Context) {
        cancelSafetyRemove()
        if (composeView != null) {
            isShowingFlag = true
            isVisibleState.value = true
            restoreTouchTargetIfNeeded()
            return
        }
        if (!Settings.canDrawOverlays(appContext)) {
            isShowingFlag = false
            isVisibleState.value = false
            return
        }
        isShowingFlag = true
        isVisibleState.value = true
        val generation = ++windowGeneration
        runCatching {
            val wm = appContext.getSystemService(Context.WINDOW_SERVICE) as WindowManager
            val owner = MyLifecycleOwner()
            owner.setCurrentState(Lifecycle.State.RESUMED)

            val view = ComposeView(appContext).apply {
                setViewTreeLifecycleOwner(owner)
                setViewTreeSavedStateRegistryOwner(owner)
                setContent {
                    val visible by isVisibleState
                    AssistantStatusPill(
                        isVisible = visible,
                        onBubbleBoundsChanged = { bounds ->
                            scheduleTouchTargetUpdate(generation, bounds)
                        },
                        onPhoneChoicesChanged = { choices ->
                            updatePhoneChoices(generation, choices)
                        },
                        onPhoneChoiceBoundsChanged = { choiceId, bounds ->
                            updatePhoneChoiceBounds(generation, choiceId, bounds)
                        },
                        onExitFinished = {
                            mainHandler.post { removeOverlayIfCurrent(generation) }
                        },
                    )
                }
            }

            val metrics = appContext.resources.displayMetrics
            val density = metrics.density
            val fontScale = appContext.resources.configuration.fontScale
            val shadowPaddingPx = (SHADOW_PADDING_DP * density).roundToInt()
            val slideOffsetPx = (SLIDE_OFFSET_DP * density).roundToInt()
            val topOffsetPx = (
                resolveStatusBarBottomPx(appContext) +
                    (TOP_MARGIN_BELOW_STATUS_BAR_DP * density).roundToInt() -
                    shadowPaddingPx -
                    slideOffsetPx
                ).coerceAtLeast(0)
            val windowSize = computeAssistantOverlayWindowSize(
                screenWidthPx = metrics.widthPixels,
                screenHeightPx = metrics.heightPixels,
                topOffsetPx = topOffsetPx,
                density = density,
                fontScale = fontScale,
                maxBubbleWidthDp = MAX_BUBBLE_WIDTH_DP,
                shadowPaddingDp = SHADOW_PADDING_DP,
                slideOffsetDp = SLIDE_OFFSET_DP,
            )

            val params = WindowManager.LayoutParams(
                windowSize.widthPx,
                windowSize.heightPx,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                PixelFormat.TRANSLUCENT,
            ).apply {
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                y = topOffsetPx
            }
            wm.addView(view, params)
            windowManager = wm
            composeView = view
            lifecycleOwner = owner

            val tapView = FrameLayout(appContext).apply {
                setWillNotDraw(true)
                isClickable = true
                setOnClickListener {
                    if (externalState.value != null && !AssistantOrchestrator.state.value.isBusy) {
                        cancelExternalAutoHide()
                        externalState.value = null
                        hideWindowOnMain()
                    } else {
                        AssistantOrchestrator.cancel()
                    }
                }
            }
            val tapParams = WindowManager.LayoutParams(
                0,
                0,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT,
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                x = 0
                y = 0
            }
            runCatching {
                wm.addView(tapView, tapParams)
                touchView = tapView
                touchLayoutParams = tapParams
                touchAppContext = appContext
            }.onFailure { error ->
                Log.w(TAG, "Failed to add assistant touch target overlay", error)
            }
        }.onFailure { error ->
            isShowingFlag = false
            isVisibleState.value = false
            Log.w(TAG, "Failed to show assistant overlay", error)
        }
    }

    private fun resolveStatusBarBottomPx(context: Context): Int {
        val measured = LauncherEmbeddedBoundsState.topHeaderBottomPx
        if (measured > 0) return measured
        val density = context.resources.displayMetrics.density
        val configuredPx = (LauncherAppConfigStore.topBarHeightDp(context) * density).roundToInt()
        return if (configuredPx > 0) configuredPx else (51 * density).roundToInt()
    }

    fun hide() {
        mainHandler.post {
            // Avoid letting a delayed internal auto-hide dismiss a newly shown external bubble.
            if (externalState.value != null) return@post
            hideWindowOnMain()
        }
    }

    private fun hideWindowOnMain() {
        collapseTouchTarget()
        isShowingFlag = false
        if (composeView == null) {
            isVisibleState.value = false
            return
        }
        isVisibleState.value = false
        val generation = windowGeneration
        cancelSafetyRemove()
        val runnable = Runnable { removeOverlayIfCurrent(generation) }
        safetyRemoveRunnable = runnable
        mainHandler.postDelayed(
            runnable,
            (GLOW_EXIT_DURATION_MS + EXIT_DURATION_MS).toLong() + EXIT_SAFETY_TIMEOUT_MS,
        )
    }

    private fun cancelExternalAutoHide() {
        externalAutoHideRunnable?.let { mainHandler.removeCallbacks(it) }
        externalAutoHideRunnable = null
    }

    private fun scheduleTouchTargetUpdate(generation: Long, bounds: Rect) {
        pendingTouchBounds = bounds
        if (generation != windowGeneration || !isVisibleState.value) return
        if (lastAppliedTouchBounds == null) {
            applyTouchTargetBounds(bounds)
            return
        }
        cancelTouchBoundsUpdate()
        val runnable = Runnable {
            if (generation != windowGeneration || !isVisibleState.value) return@Runnable
            pendingTouchBounds?.let { applyTouchTargetBounds(it) }
        }
        touchBoundsUpdateRunnable = runnable
        mainHandler.postDelayed(runnable, TOUCH_BOUNDS_UPDATE_DELAY_MS)
    }

    private fun applyTouchTargetBounds(bounds: Rect) {
        val tv = touchView ?: return
        val tp = touchLayoutParams ?: return
        val wm = windowManager ?: return
        val left = bounds.left.roundToInt()
        val top = bounds.top.roundToInt()
        val width = (bounds.right - bounds.left).roundToInt().coerceAtLeast(0)
        val height = (bounds.bottom - bounds.top).roundToInt().coerceAtLeast(0)
        if (width <= 0 || height <= 0) return
        val unchanged = lastAppliedTouchBounds != null &&
            tp.x == left &&
            tp.y == top &&
            tp.width == width &&
            tp.height == height &&
            tv.visibility == View.VISIBLE
        if (!unchanged) {
            tp.x = left
            tp.y = top
            tp.width = width
            tp.height = height
            tv.visibility = View.VISIBLE
            lastAppliedTouchBounds = bounds
            runCatching { wm.updateViewLayout(tv, tp) }
        }
        rebuildChoiceTouchViews()
    }

    private fun updatePhoneChoices(generation: Long, choices: List<AssistantPhoneChoice>) {
        if (generation != windowGeneration) return
        currentPhoneChoices = choices
        val activeIds = choices.mapTo(HashSet()) { it.id }
        choiceBoundsMap.keys.retainAll(activeIds)
        rebuildChoiceTouchViews()
    }

    private fun updatePhoneChoiceBounds(generation: Long, choiceId: String, bounds: Rect) {
        if (generation != windowGeneration) return
        if (choiceBoundsMap[choiceId] == bounds) return
        choiceBoundsMap[choiceId] = bounds
        rebuildChoiceTouchViews()
    }

    private fun rebuildChoiceTouchViews() {
        val tv = touchView ?: return
        val appCtx = touchAppContext ?: return
        val bubble = lastAppliedTouchBounds
        tv.removeAllViews()
        if (bubble == null || currentPhoneChoices.isEmpty() || tv.visibility != View.VISIBLE) {
            return
        }
        for (choice in currentPhoneChoices) {
            val rect = choiceBoundsMap[choice.id] ?: continue
            val w = (rect.right - rect.left).roundToInt().coerceAtLeast(0)
            val h = (rect.bottom - rect.top).roundToInt().coerceAtLeast(0)
            if (w <= 0 || h <= 0) continue
            val lp = FrameLayout.LayoutParams(w, h).apply {
                leftMargin = (rect.left - bubble.left).roundToInt()
                topMargin = (rect.top - bubble.top).roundToInt()
            }
            val target = View(appCtx).apply {
                setWillNotDraw(true)
                isClickable = true
                contentDescription = "${choice.label} ${choice.phoneNumber}"
                setOnClickListener {
                    AssistantOrchestrator.selectPhoneChoice(appCtx, choice)
                }
            }
            tv.addView(target, lp)
        }
    }

    private fun restoreTouchTargetIfNeeded() {
        val bounds = pendingTouchBounds ?: lastAppliedTouchBounds ?: return
        applyTouchTargetBounds(bounds)
    }

    private fun collapseTouchTarget() {
        cancelTouchBoundsUpdate()
        val tv = touchView ?: return
        val tp = touchLayoutParams ?: return
        val wm = windowManager ?: return
        tv.removeAllViews()
        if (tv.visibility == View.GONE && tp.width == 0 && tp.height == 0) return
        tp.width = 0
        tp.height = 0
        tv.visibility = View.GONE
        runCatching { wm.updateViewLayout(tv, tp) }
    }

    private fun cancelTouchBoundsUpdate() {
        touchBoundsUpdateRunnable?.let { mainHandler.removeCallbacks(it) }
        touchBoundsUpdateRunnable = null
    }

    private fun cancelSafetyRemove() {
        safetyRemoveRunnable?.let { mainHandler.removeCallbacks(it) }
        safetyRemoveRunnable = null
    }

    private fun removeOverlayIfCurrent(generation: Long) {
        if (generation != windowGeneration || isVisibleState.value) return
        cancelSafetyRemove()
        cancelTouchBoundsUpdate()
        val view = composeView
        val tapView = touchView
        val wm = windowManager
        composeView = null
        touchView = null
        touchLayoutParams = null
        touchAppContext = null
        windowManager = null
        lastAppliedTouchBounds = null
        pendingTouchBounds = null
        currentPhoneChoices = emptyList()
        choiceBoundsMap.clear()
        if (tapView != null) {
            tapView.removeAllViews()
            runCatching { wm?.removeView(tapView) }
        }
        if (view != null) {
            runCatching { wm?.removeView(view) }
        }
        runCatching {
            lifecycleOwner?.destroyAndClear()
        }
        lifecycleOwner = null
    }

    @Composable
    private fun AssistantStatusPill(
        isVisible: Boolean,
        onBubbleBoundsChanged: (Rect) -> Unit,
        onPhoneChoicesChanged: (List<AssistantPhoneChoice>) -> Unit,
        onPhoneChoiceBoundsChanged: (String, Rect) -> Unit,
        onExitFinished: () -> Unit,
    ) {
        val context = LocalContext.current
        val view = LocalView.current
        val internalState by AssistantOrchestrator.state.collectAsStateWithLifecycle()
        val externalBubble by externalState.collectAsStateWithLifecycle()
        val useExternal = !internalState.isBusy && externalBubble != null
        val displayStage = if (useExternal) externalBubble!!.stage else internalState.stage
        val displayText = if (useExternal) externalBubble!!.text else internalState.statusText
        val displayTranscript = if (useExternal) externalBubble!!.transcript else internalState.lastTranscript
        val displayPhoneChoices = if (useExternal) emptyList() else internalState.phoneChoices
        LaunchedEffect(displayPhoneChoices) {
            onPhoneChoicesChanged(displayPhoneChoices)
        }
        val isDark = LauncherThemeState.darkTheme
        val transparencyRevision by LauncherAppConfigStore.floatingUiPanelTransparencyRevisionFlow
            .collectAsStateWithLifecycle()
        val panelTransparencyPercent = remember(context, isDark, transparencyRevision) {
            LauncherAppConfigStore.floatingUiPanelTransparency(context, isDark)
        }
        val surfaceAlpha = remember(panelTransparencyPercent) {
            resolveAssistantBubbleSurfaceAlpha(panelTransparencyPercent)
        }
        val ambilightState = LauncherActiveAmbilightState.currentState.value
            ?: LauncherAmbilightUiState.Disabled
        val baseColor = LauncherColors.LeftPanelBg
        val primaryTextColor = LauncherColors.TextPrimary
        val secondaryTextColor = LauncherColors.TextSecondary
        val borderColors = remember(isDark) { resolveAssistantBorderColors(isDark) }
        val cornerRadius = 36.dp
        val shape = remember { RoundedCornerShape(cornerRadius) }

        val clock = rememberSynced30FpsClock()
        val borderPhaseState = remember { mutableFloatStateOf(0f) }
        DisposableEffect(clock) {
            var elapsedMs = 0f
            val unregister = clock.registerListener(tickDivisor = 1) { _, deltaNs ->
                val dtMs = (deltaNs / 1_000_000f).coerceIn(0f, 100f)
                elapsedMs = (elapsedMs + dtMs) % BORDER_CYCLE_MS
                borderPhaseState.floatValue = (elapsedMs / BORDER_CYCLE_MS) * 360f
            }
            onDispose { unregister() }
        }

        val borderShaderState = remember {
            object {
                var dark: Boolean = true
                var lastGlowAlpha: Float = -1f
                var lastGlowDark: Boolean = true
                val glowAlphas = IntArray(GLOW_STEPS)
                var gradient: SweepGradient? = null
                val matrix = Matrix()
                val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                }
                val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                }
            }
        }

        val accent = when (displayStage) {
            AssistantStage.LISTENING -> borderColors[0]
            AssistantStage.TRANSCRIBING,
            AssistantStage.THINKING,
            AssistantStage.EXECUTING,
            AssistantStage.LOADING_MODELS,
            -> Color(0xFFF59E0B)
            AssistantStage.RESULT -> borderColors[2]
            AssistantStage.ERROR -> Color(0xFFEF4444)
            AssistantStage.IDLE -> LauncherColors.TextMuted
        }

        val visibilityProgress = remember { Animatable(0f) }
        val glowProgress = remember { Animatable(0f) }
        LaunchedEffect(isVisible) {
            if (isVisible) {
                val enterRemainingMs = (ENTER_DURATION_MS * (1f - visibilityProgress.value)).roundToInt()
                if (enterRemainingMs > 0) {
                    visibilityProgress.animateTo(
                        targetValue = 1f,
                        animationSpec = tween(
                            durationMillis = enterRemainingMs,
                            easing = FastOutSlowInEasing,
                        ),
                    )
                } else {
                    visibilityProgress.snapTo(1f)
                }
                val glowEnterRemainingMs = (GLOW_ENTER_DURATION_MS * (1f - glowProgress.value)).roundToInt()
                if (glowEnterRemainingMs > 0) {
                    glowProgress.animateTo(
                        targetValue = 1f,
                        animationSpec = tween(
                            durationMillis = glowEnterRemainingMs,
                            easing = FastOutSlowInEasing,
                        ),
                    )
                } else {
                    glowProgress.snapTo(1f)
                }
            } else {
                val glowExitRemainingMs = (GLOW_EXIT_DURATION_MS * glowProgress.value).roundToInt()
                if (glowExitRemainingMs > 0) {
                    glowProgress.animateTo(
                        targetValue = 0f,
                        animationSpec = tween(
                            durationMillis = glowExitRemainingMs,
                            easing = FastOutLinearInEasing,
                        ),
                    )
                } else {
                    glowProgress.snapTo(0f)
                }
                val exitRemainingMs = (EXIT_DURATION_MS * visibilityProgress.value).roundToInt()
                if (exitRemainingMs > 0) {
                    visibilityProgress.animateTo(
                        targetValue = 0f,
                        animationSpec = tween(
                            durationMillis = exitRemainingMs,
                            easing = FastOutLinearInEasing,
                        ),
                    )
                } else {
                    visibilityProgress.snapTo(0f)
                }
                onExitFinished()
            }
        }

        val bubbleBoundsHolder = remember {
            object {
                var value: Rect? = null
            }
        }
        val windowLocation = remember { IntArray(2) }

        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.TopCenter,
        ) {
            // Apply graphicsLayer on the padded outer Box so the offscreen alpha layer covers the
            // full drop shadow, border, and glow without clipping out the straight shadow edges
            // (which otherwise leaves dark arc artifacts in the rounded corner gaps during fade).
            Box(
                modifier = Modifier
                    .graphicsLayer {
                        val motion = resolveAssistantBubbleMotion(
                            progress = visibilityProgress.value,
                            startScale = START_SCALE,
                            slideOffsetDp = SLIDE_OFFSET_DP,
                        )
                        alpha = motion.alpha
                        scaleX = motion.scale
                        scaleY = motion.scale
                        translationY = motion.translationYDp.dp.toPx()
                        clip = false
                    }
                    .padding(
                        start = SHADOW_PADDING_DP.dp,
                        top = (SHADOW_PADDING_DP + SLIDE_OFFSET_DP).dp,
                        end = SHADOW_PADDING_DP.dp,
                        bottom = SHADOW_PADDING_DP.dp,
                    ),
            ) {
                Row(
                    modifier = Modifier
                        .onGloballyPositioned { coordinates ->
                            val rootBounds = coordinates.boundsInRoot()
                            view.getLocationOnScreen(windowLocation)
                            val nextBounds = Rect(
                                left = windowLocation[0] + rootBounds.left,
                                top = windowLocation[1] + rootBounds.top,
                                right = windowLocation[0] + rootBounds.right,
                                bottom = windowLocation[1] + rootBounds.bottom,
                            )
                            if (bubbleBoundsHolder.value != nextBounds) {
                                bubbleBoundsHolder.value = nextBounds
                                onBubbleBoundsChanged(nextBounds)
                            }
                        }
                        .floatingCardDecoration(
                            isDarkTheme = isDark,
                            cardBackgroundColor = Color.Transparent,
                            borderEnabled = false,
                            cornerRadius = cornerRadius,
                        )
                        .drawWithContent {
                            drawContent()
                            val w = size.width
                            val h = size.height
                            if (w <= 0f || h <= 0f) return@drawWithContent

                            val cx = w / 2f
                            val cy = h / 2f
                            val angle = borderPhaseState.floatValue
                            if (borderShaderState.gradient == null || borderShaderState.dark != isDark) {
                                val ints = intArrayOf(
                                    borderColors[0].toArgb(),
                                    borderColors[1].toArgb(),
                                    borderColors[2].toArgb(),
                                    borderColors[0].toArgb(),
                                )
                                val positions = floatArrayOf(0f, 0.333f, 0.667f, 1f)
                                val grad = SweepGradient(0f, 0f, ints, positions)
                                borderShaderState.gradient = grad
                                borderShaderState.dark = isDark
                                borderShaderState.glowPaint.shader = grad
                                borderShaderState.strokePaint.shader = grad
                            }

                            val grad = borderShaderState.gradient ?: return@drawWithContent
                            borderShaderState.matrix.setRotate(angle)
                            borderShaderState.matrix.postTranslate(cx, cy)
                            grad.setLocalMatrix(borderShaderState.matrix)

                            val borderStrokePx = 3.dp.toPx()
                            val maxGlowPx = GLOW_WIDTH_DP.dp.toPx()
                            val cornerPx = cornerRadius.toPx().coerceIn(0f, minOf(w, h) / 2f)

                            val glowPaint = borderShaderState.glowPaint
                            val strokePaint = borderShaderState.strokePaint
                            val glowAlpha = glowProgress.value.coerceIn(0f, 1f)
                            if (glowAlpha > 0.001f &&
                                (borderShaderState.lastGlowAlpha != glowAlpha || borderShaderState.lastGlowDark != isDark)
                            ) {
                                val basePeak = if (isDark) DARK_GLOW_PEAK_ALPHA else LIGHT_GLOW_PEAK_ALPHA
                                fillAssistantGlowLayerAlphas(
                                    outAlphas = borderShaderState.glowAlphas,
                                    peakAlpha = basePeak * glowAlpha,
                                    falloffPower = GLOW_FALLOFF_POWER,
                                )
                                borderShaderState.lastGlowAlpha = glowAlpha
                                borderShaderState.lastGlowDark = isDark
                            }

                            drawIntoCanvas { canvas ->
                                val nc = canvas.nativeCanvas
                                // Offset each stroke outward by half its width so the inner edge sits
                                // strictly at 0 (bubble boundary) — zero inner glow over frosted glass.
                                fun drawOutwardStroke(paint: Paint, strokePx: Float, alphaInt: Int) {
                                    val d = strokePx / 2f
                                    paint.strokeWidth = strokePx
                                    paint.alpha = alphaInt
                                    nc.drawRoundRect(
                                        -d,
                                        -d,
                                        w + d,
                                        h + d,
                                        cornerPx + d,
                                        cornerPx + d,
                                        paint,
                                    )
                                }

                                if (glowAlpha > 0.001f) {
                                    val alphas = borderShaderState.glowAlphas
                                    for (i in 0 until GLOW_STEPS) {
                                        val alphaInt = alphas[i]
                                        if (alphaInt > 0) {
                                            val widthFraction = (GLOW_STEPS - i).toFloat() / GLOW_STEPS.toFloat()
                                            drawOutwardStroke(
                                                glowPaint,
                                                maxGlowPx * widthFraction,
                                                alphaInt,
                                            )
                                        }
                                    }
                                }
                                drawOutwardStroke(
                                    strokePaint,
                                    borderStrokePx,
                                    ((if (isDark) 1.0f else 0.96f) * 255f).roundToInt(),
                                )
                            }
                        }
                        .clip(shape)
                        .drawBehind {
                            ambilightState.observeBlurRevisionForDraw()
                            val blurBitmap = ambilightState.fullScreenBlurBitmapState.value
                            val liveBackdropAlpha = ambilightState.floatingBackdropAlphaState.floatValue
                            val effectiveBackdropAlpha = if (blurBitmap != null && liveBackdropAlpha > 0.005f) {
                                liveBackdropAlpha
                            } else {
                                1f
                            }
                            drawFloatingFrostedGlassBackground(
                                blurBitmap = blurBitmap,
                                backdropAlpha = effectiveBackdropAlpha,
                                baseColor = baseColor,
                                isDarkTheme = isDark,
                                panelBounds = bubbleBoundsHolder.value,
                                screenBounds = ambilightState.screenBoundsState.value,
                                targetSurfaceAlpha = surfaceAlpha,
                            )
                        }
                        .animateContentSize(
                            animationSpec = tween(
                                durationMillis = CONTENT_SIZE_DURATION_MS,
                                easing = FastOutSlowInEasing,
                            ),
                        )
                        .widthIn(min = MIN_BUBBLE_WIDTH_DP.dp, max = MAX_BUBBLE_WIDTH_DP.dp)
                        .padding(horizontal = 40.dp, vertical = 28.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Start,
                ) {
                    if (displayStage == AssistantStage.LOADING_MODELS ||
                        displayStage == AssistantStage.TRANSCRIBING ||
                        displayStage == AssistantStage.THINKING ||
                        displayStage == AssistantStage.EXECUTING
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(44.dp),
                            color = accent,
                            strokeWidth = 5.dp,
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(accent),
                        )
                    }
                    Spacer(modifier = Modifier.width(28.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        val isMultiline = displayText.contains('\n')
                        Text(
                            text = displayText.ifBlank { "Ассистент" },
                            color = primaryTextColor,
                            fontSize = if (isMultiline) 26.sp else 36.sp,
                            lineHeight = if (isMultiline) 32.sp else 42.sp,
                            fontWeight = if (isMultiline) FontWeight.Medium else FontWeight.SemiBold,
                            maxLines = if (isMultiline) 12 else 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (displayTranscript.isNotBlank() && displayStage != AssistantStage.LISTENING) {
                            Text(
                                text = "«$displayTranscript»",
                                color = secondaryTextColor,
                                fontSize = 26.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (displayPhoneChoices.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(8.dp))
                            val rows = remember(displayPhoneChoices) {
                                if (displayPhoneChoices.size >= 4) {
                                    displayPhoneChoices.chunked(2)
                                } else {
                                    displayPhoneChoices.map { listOf(it) }
                                }
                            }
                            Column(
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.widthIn(min = 420.dp, max = 960.dp),
                            ) {
                                rows.forEach { rowChoices ->
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        rowChoices.forEach { choice ->
                                            val displayLabel = choice.label.takeIf { it.contains(" · ") }
                                                ?: choice.phoneNumber
                                            Row(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .onGloballyPositioned { coords ->
                                                        view.getLocationOnScreen(windowLocation)
                                                        val b = coords.boundsInRoot()
                                                        onPhoneChoiceBoundsChanged(
                                                            choice.id,
                                                            Rect(
                                                                left = windowLocation[0] + b.left,
                                                                top = windowLocation[1] + b.top,
                                                                right = windowLocation[0] + b.right,
                                                                bottom = windowLocation[1] + b.bottom,
                                                            ),
                                                        )
                                                    }
                                                    .clip(RoundedCornerShape(14.dp))
                                                    .background(accent.copy(alpha = if (isDark) 0.22f else 0.14f))
                                                    .border(
                                                        width = 1.5.dp,
                                                        color = accent.copy(alpha = if (isDark) 0.65f else 0.55f),
                                                        shape = RoundedCornerShape(14.dp),
                                                    )
                                                    .padding(horizontal = 18.dp, vertical = 12.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Filled.Phone,
                                                    contentDescription = null,
                                                    tint = accent,
                                                    modifier = Modifier.size(24.dp),
                                                )
                                                Text(
                                                    text = displayLabel,
                                                    color = primaryTextColor,
                                                    fontSize = 24.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                        }
                                        if (rows.any { it.size == 2 } && rowChoices.size == 1) {
                                            Spacer(modifier = Modifier.weight(1f))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
