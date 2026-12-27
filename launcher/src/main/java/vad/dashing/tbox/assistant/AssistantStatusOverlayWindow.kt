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
import android.view.WindowManager
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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

/**
 * Non-blocking frosted-glass status pill shown at the top over launcher/apps while the voice
 * assistant is active. Follows system light/dark theme, general panel transparency settings,
 * and renders an animated turquoise/blue/green iridescent border.
 */
internal object AssistantStatusOverlayWindow {
    private const val TAG = "AssistantOverlay"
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
    private const val GLOW_WIDTH_DP = 24f
    private const val GLOW_STEPS = 18
    private const val GLOW_FALLOFF_POWER = 2.2f
    private const val DARK_GLOW_PEAK_ALPHA = 0.80f
    private const val LIGHT_GLOW_PEAK_ALPHA = 0.72f
    private const val BORDER_CYCLE_MS = 4_000f

    private val mainHandler = Handler(Looper.getMainLooper())
    private var windowManager: WindowManager? = null
    private var composeView: ComposeView? = null
    private var lifecycleOwner: MyLifecycleOwner? = null
    private val isVisibleState = mutableStateOf(false)
    private var windowGeneration: Long = 0L
    private var safetyRemoveRunnable: Runnable? = null

    fun show(context: Context) {
        val appContext = context.applicationContext
        mainHandler.post {
            cancelSafetyRemove()
            if (composeView != null) {
                isVisibleState.value = true
                return@post
            }
            if (!Settings.canDrawOverlays(appContext)) {
                isVisibleState.value = false
                return@post
            }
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
                            onExitFinished = {
                                mainHandler.post { removeOverlayIfCurrent(generation) }
                            },
                            onDismiss = { AssistantOrchestrator.cancel() },
                        )
                    }
                }

                val density = appContext.resources.displayMetrics.density
                val shadowPaddingPx = (SHADOW_PADDING_DP * density).roundToInt()
                val slideOffsetPx = (SLIDE_OFFSET_DP * density).roundToInt()
                val topOffsetPx = (
                    resolveStatusBarBottomPx(appContext) +
                        (TOP_MARGIN_BELOW_STATUS_BAR_DP * density).roundToInt() -
                        shadowPaddingPx -
                        slideOffsetPx
                    ).coerceAtLeast(0)

                val params = WindowManager.LayoutParams(
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                    PixelFormat.TRANSLUCENT,
                ).apply {
                    gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                    y = topOffsetPx
                }
                wm.addView(view, params)
                windowManager = wm
                composeView = view
                lifecycleOwner = owner
            }.onFailure { error ->
                isVisibleState.value = false
                Log.w(TAG, "Failed to show assistant overlay", error)
            }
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
            if (composeView == null) {
                isVisibleState.value = false
                return@post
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
    }

    private fun cancelSafetyRemove() {
        safetyRemoveRunnable?.let { mainHandler.removeCallbacks(it) }
        safetyRemoveRunnable = null
    }

    private fun removeOverlayIfCurrent(generation: Long) {
        if (generation != windowGeneration || isVisibleState.value) return
        cancelSafetyRemove()
        val view = composeView ?: return
        val wm = windowManager
        composeView = null
        windowManager = null
        runCatching { wm?.removeView(view) }
        runCatching {
            lifecycleOwner?.destroyAndClear()
        }
        lifecycleOwner = null
    }

    @Composable
    private fun AssistantStatusPill(
        isVisible: Boolean,
        onExitFinished: () -> Unit,
        onDismiss: () -> Unit,
    ) {
        val context = LocalContext.current
        val view = LocalView.current
        val state by AssistantOrchestrator.state.collectAsStateWithLifecycle()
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
                var width: Float = -1f
                var height: Float = -1f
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

        val accent = when (state.stage) {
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

        var bubbleScreenBounds by remember { mutableStateOf<Rect?>(null) }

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
                        val loc = IntArray(2)
                        view.getLocationOnScreen(loc)
                        bubbleScreenBounds = Rect(
                            left = loc[0] + rootBounds.left,
                            top = loc[1] + rootBounds.top,
                            right = loc[0] + rootBounds.right,
                            bottom = loc[1] + rootBounds.bottom,
                        )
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
                        if (borderShaderState.gradient == null ||
                            borderShaderState.width != w ||
                            borderShaderState.height != h ||
                            borderShaderState.dark != isDark
                        ) {
                            val ints = intArrayOf(
                                borderColors[0].toArgb(),
                                borderColors[1].toArgb(),
                                borderColors[2].toArgb(),
                                borderColors[0].toArgb(),
                            )
                            val positions = floatArrayOf(0f, 0.333f, 0.667f, 1f)
                            val grad = SweepGradient(cx, cy, ints, positions)
                            borderShaderState.gradient = grad
                            borderShaderState.width = w
                            borderShaderState.height = h
                            borderShaderState.dark = isDark
                            borderShaderState.glowPaint.shader = grad
                            borderShaderState.strokePaint.shader = grad
                        }

                        val grad = borderShaderState.gradient ?: return@drawWithContent
                        borderShaderState.matrix.setRotate(angle, cx, cy)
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
                            panelBounds = bubbleScreenBounds,
                            screenBounds = ambilightState.screenBoundsState.value,
                            targetSurfaceAlpha = surfaceAlpha,
                        )
                    }
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismiss,
                    )
                    .animateContentSize(
                        animationSpec = tween(
                            durationMillis = CONTENT_SIZE_DURATION_MS,
                            easing = FastOutSlowInEasing,
                        ),
                    )
                    .widthIn(min = 480.dp, max = 1280.dp)
                    .padding(horizontal = 40.dp, vertical = 28.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Start,
            ) {
                if (state.stage == AssistantStage.LOADING_MODELS ||
                    state.stage == AssistantStage.TRANSCRIBING ||
                    state.stage == AssistantStage.THINKING ||
                    state.stage == AssistantStage.EXECUTING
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
                    val isMultiline = state.statusText.contains('\n')
                    Text(
                        text = state.statusText.ifBlank { "Ассистент" },
                        color = primaryTextColor,
                        fontSize = if (isMultiline) 26.sp else 36.sp,
                        lineHeight = if (isMultiline) 32.sp else 42.sp,
                        fontWeight = if (isMultiline) FontWeight.Medium else FontWeight.SemiBold,
                        maxLines = if (isMultiline) 12 else 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (state.lastTranscript.isNotBlank() && state.stage != AssistantStage.LISTENING) {
                        Text(
                            text = "«${state.lastTranscript}»",
                            color = secondaryTextColor,
                            fontSize = 26.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}
