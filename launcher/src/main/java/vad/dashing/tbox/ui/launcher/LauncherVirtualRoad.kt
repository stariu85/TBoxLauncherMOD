package vad.dashing.tbox.ui.launcher

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import vad.dashing.tbox.CanDataRepository
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerEventTimeoutCancellationException
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import vad.dashing.tbox.LauncherWindowState
import vad.dashing.tbox.R
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt

internal const val WEATHER_PARTICLE_COLOR_MIN = 0
internal const val WEATHER_PARTICLE_COLOR_MAX = 100
internal const val WEATHER_PARTICLE_COLOR_DEFAULT = 25

private val DriveAwayRoadFadeEasing = Easing(::resolveDriveAwayRoadAlpha)

internal fun resolveWeatherParticleColor(
    position: Int,
    defaultColor: Color = Color(0xFF38BDF8),
): Color {
    val normalized = position.coerceIn(WEATHER_PARTICLE_COLOR_MIN, WEATHER_PARTICLE_COLOR_MAX)
    val segment = normalized / 25
    val start = when (segment) {
        0 -> Color(0xFF2563EB)
        1 -> defaultColor
        2 -> Color.White
        3 -> Color(0xFF9CA3AF)
        else -> Color(0xFF4B5563)
    }
    if (normalized % 25 == 0) return start
    val end = when (segment + 1) {
        1 -> defaultColor
        2 -> Color.White
        3 -> Color(0xFF9CA3AF)
        else -> Color(0xFF4B5563)
    }
    return lerp(start, end, (normalized % 25) / 25f)
}

private data class Snowflake(
    var x: Float,
    var y: Float,
    val speed: Float,
    val size: Float,
    val driftFreq: Float,
    val driftAmplitude: Float,
    val phase: Float,
)

private data class Raindrop(
    var x: Float,
    var y: Float,
    val speed: Float,
    val length: Float,
    val strokeWidth: Float,
    val alpha: Float,
)

private const val DASH_SPACING = 72f
internal const val VIRTUAL_ROAD_FRAME_INTERVAL_NS = 32_000_000L // ~30 FPS cap on 60 Hz display
internal const val VIRTUAL_ROAD_20_FPS_INTERVAL_NS = 48_000_000L // ~20 FPS cap on 60 Hz display

internal fun resolveRoadAnimationTickDivisor(targetFps: Int): Int = when (targetFps) {
    15 -> 2
    else -> 1
}

internal fun resolveRoadAnimationMinIntervalNs(targetFps: Int): Long = when (targetFps) {
    20 -> VIRTUAL_ROAD_20_FPS_INTERVAL_NS
    else -> 0L
}
private val ROAD_DASH_SIDES = floatArrayOf(-1f, 1f, -3f, 3f)
private val ROAD_DASH_WEIGHTS = floatArrayOf(1f, 1f, 0.55f, 0.55f)

internal class VirtualRoadDrawCache {
    val roadSurfacePath = Path()
    val accBeamPath = Path()
    val bsdLeftBeamPath = Path()
    val bsdRightBeamPath = Path()
    val stepPaths = Array(3) { Path() }
    val lanePaths = Array(2) { Path() }
    val cabinPath = Path()

    val labelPaint = Paint().apply {
        isAntiAlias = true
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT_BOLD
    }
    val thinStroke2 = Stroke(width = 2f)

    private var cachedStrokeDensity = -1f
    var stepActiveStroke: Stroke = Stroke(width = 6.75f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        private set
    var stepInactiveStroke: Stroke = Stroke(width = 3f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        private set
    var warningLaneStroke: Stroke = Stroke(width = 5.25f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        private set
    var lkaLaneStroke: Stroke = Stroke(width = 4.5f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        private set

    fun ensureStrokes(density: Float) {
        if (cachedStrokeDensity == density) return
        cachedStrokeDensity = density
        stepActiveStroke = Stroke(width = 4.5f * density, cap = StrokeCap.Round, join = StrokeJoin.Round)
        stepInactiveStroke = Stroke(width = 2.0f * density, cap = StrokeCap.Round, join = StrokeJoin.Round)
        warningLaneStroke = Stroke(width = 3.5f * density, cap = StrokeCap.Round, join = StrokeJoin.Round)
        lkaLaneStroke = Stroke(width = 3.0f * density, cap = StrokeCap.Round, join = StrokeJoin.Round)
    }

    private var surfaceHorizonY = Float.NaN
    private var surfaceHeight = Float.NaN
    private var surfaceDark = false
    private var surfaceBrush: Brush? = null

    fun roadSurfaceBrush(horizonY: Float, canvasHeight: Float, dark: Boolean): Brush {
        val existing = surfaceBrush
        if (existing != null && surfaceHorizonY == horizonY && surfaceHeight == canvasHeight && surfaceDark == dark) {
            return existing
        }
        val startColor = if (dark) Color(0xFF1B2634).copy(alpha = 0f) else Color(0xFFE2E8F0).copy(alpha = 0f)
        val midColor = if (dark) Color(0xFF1B2634).copy(alpha = 0.55f) else Color(0xFFCBD5E1).copy(alpha = 0.35f)
        val endColor = if (dark) Color(0xFF232F3E).copy(alpha = 0.92f) else Color(0xFFD1D5DB).copy(alpha = 0.65f)
        return Brush.verticalGradient(
            0f to startColor,
            0.35f to midColor,
            1f to endColor,
            startY = horizonY,
            endY = canvasHeight,
        ).also {
            surfaceHorizonY = horizonY
            surfaceHeight = canvasHeight
            surfaceDark = dark
            surfaceBrush = it
        }
    }

    private var hazeHorizonY = Float.NaN
    private var hazeHeight = Float.NaN
    private var hazeBgArgb = 0
    private var hazeAlphaScale = Float.NaN
    private var hazeBrush: Brush? = null

    fun horizonHazeBrush(
        horizonY: Float,
        canvasHeight: Float,
        bg: Color,
        alphaScale: Float = 1f,
    ): Brush {
        val bgArgb = bg.toArgb()
        val clampedScale = alphaScale.coerceIn(0f, 1f)
        val existing = hazeBrush
        if (existing != null &&
            hazeHorizonY == horizonY &&
            hazeHeight == canvasHeight &&
            hazeBgArgb == bgArgb &&
            hazeAlphaScale == clampedScale
        ) {
            return existing
        }
        val hazeTop = horizonY - canvasHeight * 0.08f
        val hazeBottom = (horizonY + (canvasHeight - horizonY) * 0.34f).coerceAtLeast(hazeTop + 1f)
        return Brush.verticalGradient(
            0f to bg.copy(alpha = 0f),
            0.22f to bg.copy(alpha = bg.alpha * clampedScale),
            0.56f to bg.copy(alpha = bg.alpha * 0.64f * clampedScale),
            1f to bg.copy(alpha = 0f),
            startY = hazeTop,
            endY = hazeBottom,
        ).also {
            hazeHorizonY = horizonY
            hazeHeight = canvasHeight
            hazeBgArgb = bgArgb
            hazeAlphaScale = clampedScale
            hazeBrush = it
        }
    }

    private var laneStartY = Float.NaN
    private var laneEndY = Float.NaN
    private var warningLaneBrushCache: Brush? = null
    private var lkaLaneBrushCache: Brush? = null

    fun laneBrush(isWarning: Boolean, startY: Float, endY: Float): Brush {
        if (laneStartY != startY || laneEndY != endY) {
            laneStartY = startY
            laneEndY = endY
            warningLaneBrushCache = null
            lkaLaneBrushCache = null
        }
        return if (isWarning) {
            warningLaneBrushCache ?: createLaneBrush(
                color = Color(0xFFEF4444),
                maxAlpha = 0.95f,
                coreFade = true,
                startY = startY,
                endY = endY,
            ).also { warningLaneBrushCache = it }
        } else {
            lkaLaneBrushCache ?: createLaneBrush(
                color = LkaBlueCore,
                maxAlpha = 0.95f,
                coreFade = true,
                startY = startY,
                endY = endY,
            ).also { lkaLaneBrushCache = it }
        }
    }

    private var accStartY = Float.NaN
    private var accEndY = Float.NaN
    private var accTintArgb = 0
    private var accBrushCache: Brush? = null

    fun accBeamBrush(tint: Color, startY: Float, endY: Float): Brush {
        val argb = tint.toArgb()
        val existing = accBrushCache
        if (existing != null && accStartY == startY && accEndY == endY && accTintArgb == argb) {
            return existing
        }
        return Brush.verticalGradient(
            0.00f to tint.copy(alpha = 0f),
            0.20f to tint.copy(alpha = 0.08f),
            0.50f to tint.copy(alpha = 0.22f),
            0.80f to tint.copy(alpha = 0.08f),
            1.00f to tint.copy(alpha = 0f),
            startY = startY,
            endY = endY,
        ).also {
            accStartY = startY
            accEndY = endY
            accTintArgb = argb
            accBrushCache = it
        }
    }

    private var bsdStartY = Float.NaN
    private var bsdEndY = Float.NaN
    private var bsdAlertBrushCache: Brush? = null
    private var bsdCautionBrushCache: Brush? = null

    fun bsdBeamBrush(isAlert: Boolean, startY: Float, endY: Float): Brush {
        if (bsdStartY != startY || bsdEndY != endY) {
            bsdStartY = startY
            bsdEndY = endY
            bsdAlertBrushCache = null
            bsdCautionBrushCache = null
        }
        return if (isAlert) {
            bsdAlertBrushCache ?: run {
                val tint = Color(0xFFFF1744)
                val maxAlpha = 0.65f
                Brush.verticalGradient(
                    0.00f to tint.copy(alpha = 0f),
                    0.20f to tint.copy(alpha = maxAlpha * 0.35f),
                    0.55f to tint.copy(alpha = maxAlpha),
                    0.85f to tint.copy(alpha = maxAlpha * 0.55f),
                    1.00f to tint.copy(alpha = 0f),
                    startY = startY,
                    endY = endY,
                ).also { bsdAlertBrushCache = it }
            }
        } else {
            bsdCautionBrushCache ?: run {
                val tint = Color(0xFFFFAB00)
                val maxAlpha = 0.52f
                Brush.verticalGradient(
                    0.00f to tint.copy(alpha = 0f),
                    0.20f to tint.copy(alpha = maxAlpha * 0.35f),
                    0.55f to tint.copy(alpha = maxAlpha),
                    0.85f to tint.copy(alpha = maxAlpha * 0.55f),
                    1.00f to tint.copy(alpha = 0f),
                    startY = startY,
                    endY = endY,
                ).also { bsdCautionBrushCache = it }
            }
        }
    }
}

@Composable
fun LauncherVirtualRoad(
    speedKmh: Float,
    steerAngleDeg: Float,
    adas: LauncherAdasState = LauncherAdasState(),
    modifier: Modifier = Modifier,
    steerPreview: Boolean = false,
    /** Show road only in Drive (D), not when the engine merely starts. */
    inDriveGear: Boolean = false,
    isSnow: Boolean = false,
    syncedClock: LauncherSynced30FpsClock? = null,
    horizonHazeColor: Color = LauncherColors.LeftPanelBg,
    horizonHazeAlphaScale: Float = 1f,
    horizonHazeProvider: (() -> Pair<Color, Float>)? = null,
) {
    val bsdLeftActive = inDriveGear && adas.rearThreats.bsdLeft != LauncherRearThreatLevel.Off
    val bsdRightActive = inDriveGear && adas.rearThreats.bsdRight != LauncherRearThreatLevel.Off

    val activeClock = rememberSynced30FpsClock(syncedClock)
    val currentSteerDeg by rememberUpdatedState(steerAngleDeg)

    val bsdLeftProgress by rememberSyncedFloatAsState(
        targetValue = if (bsdLeftActive) 1f else 0f,
        durationMillis = 400,
        easing = FastOutSlowInEasing,
        tickDivisor = 1,
        sharedClock = activeClock,
    )

    val bsdRightProgress by rememberSyncedFloatAsState(
        targetValue = if (bsdRightActive) 1f else 0f,
        durationMillis = 400,
        easing = FastOutSlowInEasing,
        tickDivisor = 1,
        sharedClock = activeClock,
    )

    val currentSpeedKmh by rememberUpdatedState(speedKmh)

    val outsideTemp by CanDataRepository.outsideTemperature.collectAsStateWithLifecycle()
    val winterEnabled = LauncherThemeState.winterThemeEnabled
    val winterTempEnabled = LauncherThemeState.winterThemeTempBelowZeroEnabled
    val tempBelowZero = outsideTemp != null && outsideTemp!! < 0f

    val autoWeatherType by LauncherAutoWeatherManager.autoWeatherType.collectAsStateWithLifecycle()

    val manualSnow = isSnow || winterEnabled || (winterTempEnabled && tempBelowZero)
    val manualRain = LauncherThemeState.rainThemeEnabled

    val effectiveIsSnow = manualSnow || (!manualRain && autoWeatherType == AutoWeatherType.Snow)
    val effectiveIsRain = (!effectiveIsSnow) && (manualRain || autoWeatherType == AutoWeatherType.Rain)

    val currentEffectiveIsSnow by rememberUpdatedState(effectiveIsSnow)
    val currentEffectiveIsRain by rememberUpdatedState(effectiveIsRain)

    val context = LocalContext.current

    val snowflakes = remember {
        val rng = kotlin.random.Random(1337)
        List(40) {
            Snowflake(
                x = rng.nextFloat(),
                y = rng.nextFloat() * 0.5f,
                speed = 0.12f + rng.nextFloat() * 0.25f,
                size = 2f + rng.nextFloat() * 3.5f,
                driftFreq = 1f + rng.nextFloat() * 2f,
                driftAmplitude = 0.015f + rng.nextFloat() * 0.02f,
                phase = rng.nextFloat() * 6.28f,
            )
        }
    }

    val raindrops = remember {
        val rng = kotlin.random.Random(4242)
        List(60) {
            Raindrop(
                x = rng.nextFloat(),
                y = rng.nextFloat() * 0.55f,
                speed = 0.85f + rng.nextFloat() * 0.90f,
                length = 14f + rng.nextFloat() * 16f,
                strokeWidth = 1.2f + rng.nextFloat() * 1.0f,
                alpha = 0.45f + rng.nextFloat() * 0.45f,
            )
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    var isLifecycleStarted by remember(lifecycleOwner) {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, _ ->
            isLifecycleStarted = lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val hiddenForExternalApp by LauncherWindowState.hiddenForExternalAppFlow
        .collectAsStateWithLifecycle(minActiveState = Lifecycle.State.CREATED)
    val canAnimate = isLifecycleStarted && !hiddenForExternalApp

    val weatherActive = effectiveIsSnow || effectiveIsRain
    val weatherPhaseState = remember { mutableFloatStateOf(0f) }

    val transitionAnimRevision by LauncherAppConfigStore.backflipAnimationRevisionFlow
        .collectAsStateWithLifecycle()
    val carTransitionAnimMode = remember(context, transitionAnimRevision) {
        LauncherAppConfigStore.carTransitionAnimationMode(context)
    }
    val startupTopViewDone by LauncherCar3DModelTrigger.startupTopViewDone
        .collectAsStateWithLifecycle()
    val driveTarget = when {
        inDriveGear -> 1f
        steerPreview -> 1f
        else -> 0f
    }
    val useCustomPtoDDuration = driveTarget >= 0.5f && startupTopViewDone
    val useDriveAwayRoadFade = useCustomPtoDDuration &&
        carTransitionAnimMode == CAR_TRANSITION_ANIM_DRIVE_AWAY
    val driveBlend by rememberSyncedFloatAsState(
        targetValue = driveTarget,
        durationMillis = if (useCustomPtoDDuration) {
            resolveCar3dPtoDTransitionDurationMs(carTransitionAnimMode)
        } else {
            CAR_3D_VIEW_TRANSITION_DURATION_MS
        },
        easing = if (useDriveAwayRoadFade) DriveAwayRoadFadeEasing else FastOutSlowInEasing,
        tickDivisor = 1,
        sharedClock = activeClock,
    )

    val roadFpsRevision by LauncherAppConfigStore.experimentalRoadAnimationFpsRevisionFlow
        .collectAsStateWithLifecycle()
    val roadAnimationFps = remember(context, roadFpsRevision) {
        LauncherAppConfigStore.experimentalRoadAnimationFps(context)
    }

    val roadPhaseState = remember { mutableFloatStateOf(0f) }
    val currentDriveBlend by rememberUpdatedState(driveBlend)
    val isRoadAnimating = currentSpeedKmh > 0.5f && currentDriveBlend > 0.02f
    val currentWeatherActive by rememberUpdatedState(weatherActive)
    val currentRoadAnimating by rememberUpdatedState(isRoadAnimating)
    val isVirtualRoadTicking = weatherActive || isRoadAnimating
    val roadTickDivisor = if (isRoadAnimating) resolveRoadAnimationTickDivisor(roadAnimationFps) else 1
    val roadMinIntervalNs = if (isRoadAnimating) resolveRoadAnimationMinIntervalNs(roadAnimationFps) else 0L

    DisposableEffect(activeClock, isVirtualRoadTicking, canAnimate, roadTickDivisor, roadMinIntervalNs) {
        if (!isVirtualRoadTicking || !canAnimate) {
            return@DisposableEffect onDispose {}
        }
        val unregister = activeClock.registerListener(
            tickDivisor = roadTickDivisor,
            keepFullRateForRoad = true,
            minIntervalNs = roadMinIntervalNs,
        ) { frameNs, deltaNs ->
            val dtSec = (deltaNs / 1_000_000_000f).coerceIn(0f, 0.1f)
            val spd = currentSpeedKmh

            if (currentWeatherActive) {
                val steer = currentSteerDeg

                if (currentEffectiveIsSnow) {
                    val speedMultiplier = when {
                        spd <= 0f -> 0.15f
                        spd <= 100f -> 0.15f + (spd / 100f) * 0.85f
                        spd <= 150f -> 1.0f + ((spd - 100f) / 50f) * 0.5f
                        else -> 1.5f
                    }
                    // Turning left (steer < 0) -> drift right (steerDrift > 0)
                    val steerDrift = (-steer * 0.0006f) * (spd.coerceAtLeast(5f) / 50f + 0.4f)

                    snowflakes.forEach { flake ->
                        flake.y += flake.speed * speedMultiplier * dtSec
                        flake.x += (steerDrift + kotlin.math.sin(frameNs / 300_000_000f * flake.driftFreq + flake.phase) * flake.driftAmplitude) * dtSec
                        if (flake.y > 0.5f) {
                            flake.y = 0f
                            flake.x = kotlin.random.Random.nextFloat()
                        }
                        if (flake.x < 0f) flake.x += 1f
                        if (flake.x > 1f) flake.x -= 1f
                    }
                }

                if (currentEffectiveIsRain) {
                    val speedMultiplier = when {
                        spd <= 0f -> 0.45f
                        spd <= 100f -> 0.45f + (spd / 100f) * 0.95f
                        else -> 1.4f + ((spd - 100f) / 100f) * 0.6f
                    }
                    val steerDrift = (-steer * 0.0010f) * (spd.coerceAtLeast(5f) / 50f + 0.4f)

                    raindrops.forEach { drop ->
                        drop.y += drop.speed * speedMultiplier * dtSec
                        drop.x += steerDrift * dtSec
                        if (drop.y > 0.55f) {
                            drop.y = 0f
                            drop.x = kotlin.random.Random.nextFloat()
                        }
                        if (drop.x < 0f) drop.x += 1f
                        if (drop.x > 1f) drop.x -= 1f
                    }
                }

                weatherPhaseState.floatValue += dtSec
            }

            if (currentRoadAnimating) {
                val current = roadPhaseState.floatValue
                roadPhaseState.floatValue = (current + spd * 1.8f * dtSec) % DASH_SPACING
            }
        }
        onDispose { unregister() }
    }

    val density = LocalDensity.current.density
    val presetsRevision by LauncherAppConfigStore.cruisePresetsRevisionFlow.collectAsStateWithLifecycle()
    val storedTimeGap = remember(context, presetsRevision) {
        LauncherAppConfigStore.timeGapLevel(context)
    }
    val textSizeRevision by LauncherAppConfigStore.adasDistanceTextSizeRevisionFlow.collectAsStateWithLifecycle()
    val distanceTextSizeSp = remember(context, textSizeRevision) {
        LauncherAppConfigStore.adasDistanceTextSize(context)
    }
    val carGapRev by LauncherAppConfigStore.adasLeadCarMinDistGapDpRevisionFlow.collectAsStateWithLifecycle()
    val leadCarMinDistGapDp = remember(context, carGapRev) {
        LauncherAppConfigStore.adasLeadCarMinDistGapDp(context)
    }

    val leadSprites = rememberLeadObjectSprites()
    val leadVisual = rememberLeadObjectVisual(adas, activeClock)
    val lanesActive = adas.leftLane != LauncherAdasLaneVisualization.Hidden ||
        adas.rightLane != LauncherAdasLaneVisualization.Hidden
    val isCruiseActive = adas.accActive || adas.accStandby || adas.accOverride || ((adas.accSetSpeedKmh ?: 0) > 0)

    val laneAnimProgress by rememberSyncedFloatAsState(
        targetValue = if (lanesActive) 1f else 0f,
        durationMillis = 1000,
        easing = FastOutSlowInEasing,
        tickDivisor = 1,
        sharedClock = activeClock,
    )

    val cruiseBeamProgress by rememberSyncedFloatAsState(
        targetValue = if (isCruiseActive) 1f else 0f,
        durationMillis = 1000,
        easing = FastOutSlowInEasing,
        tickDivisor = 1,
        sharedClock = activeClock,
    )

    val bsdPulseActive = driveBlend > 0.01f && (bsdLeftActive || bsdRightActive)
    val bsdPulseState = rememberSyncedPulseState(
        active = bsdPulseActive,
        initialValue = 0.35f,
        targetValue = 0.95f,
        durationMillis = 650,
        easing = FastOutSlowInEasing,
        tickDivisor = 1,
        sharedClock = activeClock,
    )
    val bsdPulseProvider: () -> Float = remember(bsdPulseState, bsdPulseActive) {
        if (bsdPulseActive) {
            { bsdPulseState.value }
        } else {
            { 1f }
        }
    }

    val drawCache = remember { VirtualRoadDrawCache() }

    if (driveBlend <= 0.01f) return
    Canvas(
        modifier = modifier
            .fillMaxSize()
            .then(
                if (driveBlend < 0.999f) {
                    Modifier.graphicsLayer { alpha = driveBlend }
                } else {
                    Modifier
                },
            ),
    ) {
        val currentWeatherPhase = weatherPhaseState.floatValue
        currentWeatherPhase.let {}
        val resolvedHaze = horizonHazeProvider?.invoke()
        drawVirtualRoad(
            roadPhase = roadPhaseState.floatValue,
            speedKmh = speedKmh,
            adas = adas,
            leadSprites = leadSprites,
            leadVisual = leadVisual,
            distanceTextSizeSp = distanceTextSizeSp,
            leadCarMinDistGapDp = leadCarMinDistGapDp,
            density = density,
            storedTimeGap = storedTimeGap,
            laneProgress = laneAnimProgress,
            beamProgress = cruiseBeamProgress,
            bsdPulse = bsdPulseProvider(),
            bsdLeftProgress = bsdLeftProgress,
            bsdRightProgress = bsdRightProgress,
            isSnow = effectiveIsSnow,
            snowflakes = snowflakes,
            isRain = effectiveIsRain,
            raindrops = raindrops,
            steerAngleDeg = currentSteerDeg,
            horizonHazeColor = resolvedHaze?.first ?: horizonHazeColor,
            horizonHazeAlphaScale = resolvedHaze?.second ?: horizonHazeAlphaScale,
            drawCache = drawCache,
        )
    }
}

@Composable
internal fun LauncherEggRaceCarsLayer(
    cars: List<LauncherEggRaceCar>,
    sprites: RaceOncomingSprites,
    modifier: Modifier = Modifier,
    minDepth: Float = 0f,
    maxDepth: Float = 1f,
) {
    val visible = cars.filter { it.depth >= minDepth && it.depth < maxDepth }
    if (visible.isEmpty()) return
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val horizonY = h * 0.24f
        val vanishX = w / 2f
        fun halfWidthAt(t: Float): Float =
            (w * 0.14f) * (1f - t).pow(1.25f) + (w * 1.10f) * t.pow(1.05f)
        fun laneOffsetAt(t: Float): Float = halfWidthAt(t) * 0.30f
        fun yAt(t: Float): Float = horizonY + (h - horizonY) * t
        fun centerXAt(t: Float): Float = vanishX
        drawRaceCars(
            cars = visible,
            sprites = sprites,
            centerXAt = ::centerXAt,
            laneOffsetAt = ::laneOffsetAt,
            halfWidthAt = ::halfWidthAt,
            yAt = ::yAt,
        )
    }
}


internal class RaceOncomingSprites(
    val left: List<ImageBitmap>,
    val center: List<ImageBitmap>,
    val right: List<ImageBitmap>,
) {
    fun forLane(lane: Int, paintIndex: Int): ImageBitmap {
        val pack = when {
            lane < 0 -> left
            lane > 0 -> right
            else -> center
        }
        return pack[paintIndex.mod(pack.size)]
    }
}

private fun Drawable.toImageBitmap(): ImageBitmap {
    if (this is BitmapDrawable && bitmap != null) {
        return bitmap.asImageBitmap()
    }
    val w = intrinsicWidth.takeIf { it > 0 } ?: 128
    val h = intrinsicHeight.takeIf { it > 0 } ?: 128
    val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(bitmap)
    setBounds(0, 0, w, h)
    draw(canvas)
    return bitmap.asImageBitmap()
}

@Composable
private fun rememberRoadSprite(id: Int): ImageBitmap {
    val context = LocalContext.current
    return remember(id, context) {
        runCatching {
            val drawable = ContextCompat.getDrawable(context, id)
                ?: return@remember ImageBitmap(1, 1)
            drawable.toImageBitmap()
        }.getOrElse {
            ImageBitmap(1, 1)
        }
    }
}

private data class LeadObjectSprites(
    val car: ImageBitmap,
    val truck: ImageBitmap,
    val motorcycle: ImageBitmap,
    val bicycle: ImageBitmap,
    val pedestrian: ImageBitmap,
    val unknown: ImageBitmap,
) {
    fun forType(type: LauncherAdasFrontObjectType): ImageBitmap? = when (type) {
        LauncherAdasFrontObjectType.Car -> car
        LauncherAdasFrontObjectType.Truck, LauncherAdasFrontObjectType.Bus -> truck
        LauncherAdasFrontObjectType.Motorcycle -> motorcycle
        LauncherAdasFrontObjectType.Bicycle -> bicycle
        LauncherAdasFrontObjectType.Pedestrian -> pedestrian
        LauncherAdasFrontObjectType.Unknown -> unknown
        else -> null
    }
}

private data class LeadObjectVisual(
    val type: LauncherAdasFrontObjectType,
    val distanceM: Int,
    val alpha: Float,
)

@Composable
private fun rememberLeadObjectVisual(
    adas: LauncherAdasState,
    syncedClock: LauncherSynced30FpsClock,
): LeadObjectVisual? {
    val targetType = adas.frontObject.takeIf { it.valid }?.type
        ?.takeUnless { it == LauncherAdasFrontObjectType.None }
    val targetDistance = adas.frontObject.displayDistanceM
    var shownType by remember { mutableStateOf(targetType) }
    var lastDistance by remember { mutableStateOf(targetDistance ?: 35) }
    var targetAlpha by remember { mutableFloatStateOf(if (targetType != null) 1f else 0f) }
    var fadeDurationMs by remember { mutableIntStateOf(320) }

    val alphaValue by rememberSyncedFloatAsState(
        targetValue = targetAlpha,
        durationMillis = fadeDurationMs,
        easing = FastOutSlowInEasing,
        tickDivisor = 1,
        sharedClock = syncedClock,
    )

    SideEffect {
        if (targetDistance != null) lastDistance = targetDistance
    }

    LaunchedEffect(targetType, alphaValue <= 0.01f) {
        val current = shownType
        when {
            targetType != null && current == targetType -> {
                fadeDurationMs = 280
                targetAlpha = 1f
            }
            targetType != null && current == null -> {
                shownType = targetType
                fadeDurationMs = 320
                targetAlpha = 1f
            }
            targetType != null -> {
                if (alphaValue <= 0.01f) {
                    shownType = targetType
                    fadeDurationMs = 320
                    targetAlpha = 1f
                } else {
                    fadeDurationMs = 160
                    targetAlpha = 0f
                }
            }
            current != null -> {
                if (alphaValue <= 0.01f) {
                    shownType = null
                } else {
                    fadeDurationMs = 220
                    targetAlpha = 0f
                }
            }
        }
    }

    val type = shownType ?: return null
    if (alphaValue < 0.01f) return null
    return LeadObjectVisual(type = type, distanceM = lastDistance, alpha = alphaValue)
}

@Composable
private fun rememberLeadObjectSprites(): LeadObjectSprites {
    val dark = LauncherThemeState.darkTheme
    return LeadObjectSprites(
        car = rememberRoadSprite(
            if (dark) R.drawable.ic_adas_lead_car_dark else R.drawable.ic_adas_lead_car,
        ),
        truck = rememberRoadSprite(
            if (dark) R.drawable.ic_adas_lead_truck_dark else R.drawable.ic_adas_lead_truck,
        ),
        motorcycle = rememberRoadSprite(
            if (dark) R.drawable.ic_adas_lead_moto_dark else R.drawable.ic_adas_lead_moto,
        ),
        bicycle = rememberRoadSprite(
            if (dark) R.drawable.ic_adas_lead_bicycle_dark else R.drawable.ic_adas_lead_bicycle,
        ),
        pedestrian = rememberRoadSprite(
            if (dark) R.drawable.ic_adas_lead_pedestrian_dark else R.drawable.ic_adas_lead_pedestrian,
        ),
        unknown = rememberRoadSprite(R.drawable.ic_adas_lead_ufo),
    )
}

@Composable
internal fun rememberRaceOncomingSprites(): RaceOncomingSprites {
    val res = LocalResources.current
    return remember(res) {
        fun load(id: Int) = ImageBitmap.imageResource(res, id)
        RaceOncomingSprites(
            left = listOf(
                load(R.drawable.race_oncoming_l_cheqi01),
                load(R.drawable.race_oncoming_l_cheqi02),
                load(R.drawable.race_oncoming_l_cheqi03),
                load(R.drawable.race_oncoming_l_cheqi04),
                load(R.drawable.race_oncoming_l_cheqi05),
                load(R.drawable.race_oncoming_l_cheqi06),
            ),
            center = listOf(
                load(R.drawable.race_oncoming_c_cheqi01),
                load(R.drawable.race_oncoming_c_cheqi02),
                load(R.drawable.race_oncoming_c_cheqi03),
                load(R.drawable.race_oncoming_c_cheqi04),
                load(R.drawable.race_oncoming_c_cheqi05),
                load(R.drawable.race_oncoming_c_cheqi06),
            ),
            right = listOf(
                load(R.drawable.race_oncoming_r_cheqi01),
                load(R.drawable.race_oncoming_r_cheqi02),
                load(R.drawable.race_oncoming_r_cheqi03),
                load(R.drawable.race_oncoming_r_cheqi04),
                load(R.drawable.race_oncoming_r_cheqi05),
                load(R.drawable.race_oncoming_r_cheqi06),
            ),
        )
    }
}

private fun DrawScope.drawRoadCarSprite(
    image: ImageBitmap,
    cx: Float,
    cy: Float,
    destW: Float,
    flipX: Boolean = false,
    alpha: Float = 1f,
    /** 1 = sprite bottom sits on [cy]; lower values sink the car into the road. */
    ground: Float = 0.88f,
) {
    val aspect = image.height.toFloat() / image.width.toFloat()
    val w = destW.coerceAtLeast(2f)
    val h = (w * aspect).coerceAtLeast(2f)
    translate(cx, cy) {
        scale(if (flipX) -1f else 1f, 1f, pivot = Offset.Zero) {
            drawImage(
                image = image,
                dstOffset = IntOffset((-w / 2f).roundToInt(), (-h * ground).roundToInt()),
                dstSize = IntSize(w.roundToInt(), h.roundToInt()),
                alpha = alpha,
                filterQuality = FilterQuality.Medium,
            )
        }
    }
}

private fun DrawScope.drawVirtualRoad(
    roadPhase: Float,
    speedKmh: Float,
    adas: LauncherAdasState,
    leadSprites: LeadObjectSprites,
    leadVisual: LeadObjectVisual?,
    distanceTextSizeSp: Int = ADAS_DISTANCE_TEXT_SIZE_DEFAULT,
    leadCarMinDistGapDp: Float = DEFAULT_ADAS_LEAD_CAR_MIN_DIST_GAP_DP,
    density: Float = 1.5f,
    storedTimeGap: Int = 2,
    laneProgress: Float = 1f,
    beamProgress: Float = 1f,
    bsdPulse: Float = 1f,
    bsdLeftProgress: Float = 0f,
    bsdRightProgress: Float = 0f,
    isSnow: Boolean = false,
    snowflakes: List<Snowflake> = emptyList(),
    isRain: Boolean = false,
    raindrops: List<Raindrop> = emptyList(),
    steerAngleDeg: Float = 0f,
    horizonHazeColor: Color = LauncherColors.LeftPanelBg,
    horizonHazeAlphaScale: Float = 1f,
    drawCache: VirtualRoadDrawCache? = null,
) {
    val w = size.width
    val h = size.height
    val horizonY = h * 0.24f - 40f * density
    // Keep road straight — car body no longer yaws with steering in drive mode.
    val vanishX = w / 2f
    // Cap ego lane geometry at reference panel width 240dp so the car model and lane lines stay calibrated.
    val roadW = w.coerceAtMost(240f * density)
    fun halfWidthAt(t: Float): Float =
        (w * 0.14f) * (1f - t).pow(1.25f) + (w * 1.10f) * t.pow(1.05f)
    // Ego (center) lane half-width — ACC beam and LKA sit on this strip.
    fun laneOffsetAt(t: Float): Float =
        ((roadW * 0.14f) * (1f - t).pow(1.25f) + (roadW * 1.10f) * t.pow(1.05f)) * 0.30f
    fun yAt(t: Float): Float = horizonY + (h - horizonY) * t
    fun centerXAt(t: Float): Float = vanishX

    drawCache?.ensureStrokes(density)

    drawRoadSurface(
        horizonY = horizonY,
        centerXAt = ::centerXAt,
        halfWidthAt = ::halfWidthAt,
        yAt = ::yAt,
        drawCache = drawCache,
    )

    drawAdasLaneAssist(
        adas = adas,
        laneProgress = laneProgress,
        centerXAt = ::centerXAt,
        laneOffsetAt = ::laneOffsetAt,
        yAt = ::yAt,
        drawCache = drawCache,
    )

    val phase = roadPhase % DASH_SPACING
    var y = horizonY + phase

    while (y < h) {
        val t = ((y - horizonY) / (h - horizonY)).coerceIn(0f, 1f)
        val dashLen = (22f + t * 40f).coerceAtLeast(16f)
        val nextT = (((y + dashLen) - horizonY) / (h - horizonY)).coerceIn(0f, 1f)
        // Stronger in the mid-road, dissolving into the horizon haze and
        // fading out again at the bottom edge (under the player).
        val fade = distanceFade(t) * bottomEdgeFade(t)
        // Ego lane borders plus the two neighbouring lanes, as on a real HMI.
        for (i in ROAD_DASH_SIDES.indices) {
            val side = ROAD_DASH_SIDES[i]
            val weight = ROAD_DASH_WEIGHTS[i]
            val x1 = centerXAt(t) + side * laneOffsetAt(t)
            val x2 = centerXAt(nextT) + side * laneOffsetAt(nextT)
            if (x1 < -w * 0.7f || x1 > w * 1.7f) continue
            val isEgoLane = abs(side) in 0.5f..2.0f
            val baseAlpha = if (isEgoLane && laneProgress > 0f) 0.85f else 0.50f

            val laneState = when {
                side < -0.5f && side > -2.0f -> adas.leftLane
                side > 0.5f && side < 2.0f -> adas.rightLane
                else -> LauncherAdasLaneVisualization.Hidden
            }
            val inactiveDashColor = Color(0xFF9CA3AF)
            val lkaActive = adas.lkaStatusCode == 2

            val activeAdasLane = isEgoLane && laneState != LauncherAdasLaneVisualization.Hidden
            val dashFade = if (activeAdasLane) adasLaneFade(t) else fade
            val alpha = baseAlpha * dashFade * weight
            if (alpha < 0.02f) continue

            val baseDashColor = when {
                !isEgoLane -> inactiveDashColor
                laneState == LauncherAdasLaneVisualization.Warning -> Color(0xFFEF4444)
                laneState != LauncherAdasLaneVisualization.Hidden -> if (lkaActive) LkaBlueCore else LdwBrightGreen
                else -> inactiveDashColor
            }

            val isGreenLane = activeAdasLane && !lkaActive && laneState != LauncherAdasLaneVisualization.Warning

            if (isGreenLane) {
                // Clean green dash matching exact 3D perspective road dash (no outer glow)
                drawLine(
                    color = LdwBrightGreen.copy(alpha = 0.95f * alpha),
                    start = Offset(x1, y),
                    end = Offset(x2, y + dashLen),
                    strokeWidth = (2.2f + 2.2f * t) * (if (laneProgress > 0f) 1.25f else 1.0f),
                    cap = StrokeCap.Round,
                )
            } else {
                drawLine(
                    color = baseDashColor.copy(alpha = alpha),
                    start = Offset(x1, y),
                    end = Offset(x2, y + dashLen),
                    strokeWidth = (1.6f + 1.6f * t) * (if (isEgoLane && laneProgress > 0f) 1.25f else 1.0f),
                )
            }
        }
        y += DASH_SPACING * (0.55f + 0.85f * t)
    }

    drawBsdBeam(
        threats = adas.rearThreats,
        pulse = bsdPulse,
        leftProgress = bsdLeftProgress,
        rightProgress = bsdRightProgress,
        centerXAt = ::centerXAt,
        laneOffsetAt = ::laneOffsetAt,
        yAt = ::yAt,
        drawCache = drawCache,
    )

    val now = android.os.SystemClock.uptimeMillis()
    val showDistanceSteps = beamProgress > 0.05f && (adas.timeGapFlashUntilMs > now)
    val rawTimeGap = adas.timeGapLevel
    val mappedTimeGap = when (rawTimeGap) {
        0 -> 1
        1 -> 2
        2 -> 3
        else -> rawTimeGap
    }
    val timeGapLevel = (mappedTimeGap?.takeIf { it in 1..3 } ?: storedTimeGap).coerceIn(1, 3)

    fun leadCarDepth(distanceM: Int): Float {
        val egoCarBumperY = yAt(0.51f) + 20.dp.toPx()
        val minGapPx = (leadCarMinDistGapDp * density).coerceAtLeast(4f * density)
        val nearY = egoCarBumperY - minGapPx
        val nearDepth = ((nearY - horizonY) / (h - horizonY)).coerceIn(0.33f, 0.58f)
        val farDepth = 0.315f
        val clampedDist = distanceM.coerceIn(1, 120)
        val t = (clampedDist - 1f) / 119f // 0 at 1m, 1 at 120m
        val normT = t.pow(0.75f)
        return (nearDepth - (nearDepth - farDepth) * normT).coerceIn(farDepth, nearDepth)
    }

    val frontDistance = leadVisual?.distanceM ?: adas.frontObject.displayDistanceM
    if (leadVisual != null) {
        val targetLeadDepth = leadCarDepth(leadVisual.distanceM)
        if (beamProgress > 0.005f) {
            drawAccBeam(
                objectDistanceM = frontDistance,
                beamProgress = beamProgress,
                centerXAt = ::centerXAt,
                laneOffsetAt = ::laneOffsetAt,
                yAt = ::yAt,
                alert = adas.fcwActive || adas.distanceWarning,
                leadTargetDepth = targetLeadDepth,
                drawCache = drawCache,
            )
        }
        if (showDistanceSteps) {
            drawAccDistanceSteps(
                activeLevel = timeGapLevel,
                targetDepth = targetLeadDepth,
                centerXAt = ::centerXAt,
                laneOffsetAt = ::laneOffsetAt,
                yAt = ::yAt,
                tint = if (adas.fcwActive || adas.distanceWarning) Color(0xFFEF4444) else LauncherColors.AccentCyan,
                drawCache = drawCache,
            )
        }
        drawFrontObject(
            adas = adas,
            type = leadVisual.type,
            distanceM = leadVisual.distanceM,
            depth = targetLeadDepth,
            objectAlpha = leadVisual.alpha,
            leadSprites = leadSprites,
            centerXAt = ::centerXAt,
            halfWidthAt = ::halfWidthAt,
            yAt = ::yAt,
            distanceTextSizeSp = distanceTextSizeSp,
            drawCache = drawCache,
        )
    } else {
        if (beamProgress > 0.005f) {
            // No target ahead — stretch the ACC path to the horizon.
            drawAccBeam(
                objectDistanceM = null,
                beamProgress = beamProgress,
                toHorizon = true,
                centerXAt = ::centerXAt,
                laneOffsetAt = ::laneOffsetAt,
                yAt = ::yAt,
                alert = false,
                drawCache = drawCache,
            )
        }
        if (showDistanceSteps) {
            drawAccDistanceSteps(
                activeLevel = timeGapLevel,
                centerXAt = ::centerXAt,
                laneOffsetAt = ::laneOffsetAt,
                yAt = ::yAt,
                tint = LauncherColors.AccentCyan,
                drawCache = drawCache,
            )
        }
    }

    drawHorizonHaze(
        horizonY = horizonY,
        canvasHeight = h,
        bg = horizonHazeColor,
        alphaScale = horizonHazeAlphaScale,
        drawCache = drawCache,
    )
    drawSnowflakes(isSnow = isSnow, snowflakes = snowflakes)
    drawRaindrops(
        isRain = isRain,
        raindrops = raindrops,
        steerAngleDeg = steerAngleDeg,
        speedKmh = speedKmh,
    )
}

private fun DrawScope.drawRaindrops(
    isRain: Boolean,
    raindrops: List<Raindrop>,
    steerAngleDeg: Float,
    speedKmh: Float,
) {
    if (!isRain || raindrops.isEmpty()) return
    val w = size.width
    val h = size.height
    val dark = LauncherThemeState.darkTheme
    val defaultRainColor = if (dark) Color(0xFFC0E0FF) else Color(0xFF38BDF8)
    val rainColor = resolveWeatherParticleColor(
        LauncherThemeState.weatherParticleColorPosition,
        defaultRainColor,
    )

    val speedMult = when {
        speedKmh <= 0f -> 1.0f
        speedKmh <= 100f -> 1.0f + (speedKmh / 100f) * 0.6f
        else -> 1.6f
    }
    val slantX = (-steerAngleDeg * 0.035f).coerceIn(-12f, 12f)

    raindrops.forEach { drop ->
        val startX = drop.x * w
        val startY = drop.y * h
        val relY = drop.y / 0.55f
        val alpha = (1f - relY).coerceIn(0f, 1f) * drop.alpha
        if (alpha > 0.02f) {
            val length = drop.length * speedMult
            val endX = startX + slantX
            val endY = startY + length
            drawLine(
                color = rainColor.copy(alpha = alpha * (if (dark) 0.85f else 0.75f)),
                start = Offset(startX, startY),
                end = Offset(endX, endY),
                strokeWidth = drop.strokeWidth,
                cap = StrokeCap.Round,
            )
        }
    }
}

private fun DrawScope.drawSnowflakes(
    isSnow: Boolean,
    snowflakes: List<Snowflake>,
) {
    if (!isSnow || snowflakes.isEmpty()) return
    val w = size.width
    val h = size.height
    val dark = LauncherThemeState.darkTheme
    val defaultSnowflakeColor = if (dark) Color.White else Color(0xFF38BDF8)
    val snowflakeColor = resolveWeatherParticleColor(
        LauncherThemeState.weatherParticleColorPosition,
        defaultSnowflakeColor,
    )

    snowflakes.forEach { flake ->
        val cx = flake.x * w
        val cy = flake.y * h
        val relY = flake.y / 0.5f // 0 at top, 1 at middle
        val alpha = (1f - relY).coerceIn(0f, 1f)
        if (alpha > 0.01f) {
            drawCircle(
                color = snowflakeColor.copy(alpha = alpha * (if (dark) 0.9f else 0.85f)),
                radius = flake.size,
                center = Offset(cx, cy),
            )
        }
    }
}

/**
 * Distance falloff for everything painted on the road: full strength near ego,
 * dissolving into the haze towards the horizon.
 */
private fun distanceFade(t: Float): Float = (t.coerceIn(0f, 1f)).pow(0.62f)

/** Dissolve lane dashes in the last third so they do not hit the panel edge. */
private fun bottomEdgeFade(t: Float): Float {
    val start = 0.62f
    if (t <= start) return 1f
    val u = ((t - start) / (1f - start)).coerceIn(0f, 1f)
    return (1f - u).pow(1.45f)
}

/**
 * Fade profile for active ADAS lane lines (green LDW dashes, blue LKA lines, red warning lines):
 * Peaks in brightness near the 3D car model (t ≈ 0.60..0.70), and smoothly drops off to 0
 * towards both top (horizon t <= 0.10) and bottom (t >= 0.95) ends of the road visualization.
 */
private fun adasLaneFade(t: Float): Float {
    val topFade = ((t - 0.10f) / 0.52f).coerceIn(0f, 1f)
    val smoothTop = topFade * topFade * (3f - 2f * topFade)

    val bottomFade = ((0.96f - t) / 0.31f).coerceIn(0f, 1f)
    val smoothBottom = bottomFade * bottomFade * (3f - 2f * bottomFade)

    return smoothTop * smoothBottom
}

/** Asphalt wedge from the horizon down to ego, dark and fading out with distance. */
private fun DrawScope.drawRoadSurface(
    horizonY: Float,
    centerXAt: (Float) -> Float,
    halfWidthAt: (Float) -> Float,
    yAt: (Float) -> Float,
    drawCache: VirtualRoadDrawCache? = null,
) {
    val surface = (drawCache?.roadSurfacePath ?: Path()).apply {
        reset()
        moveTo(centerXAt(0f) - halfWidthAt(0f), yAt(0f))
        lineTo(centerXAt(0f) + halfWidthAt(0f), yAt(0f))
        for (i in 1..10) {
            val t = i / 10f
            lineTo(centerXAt(t) + halfWidthAt(t), yAt(t))
        }
        for (i in 10 downTo 1) {
            val t = i / 10f
            lineTo(centerXAt(t) - halfWidthAt(t), yAt(t))
        }
        close()
    }
    val dark = LauncherThemeState.darkTheme
    val brush = drawCache?.roadSurfaceBrush(horizonY, size.height, dark) ?: run {
        val startColor = if (dark) Color(0xFF1B2634).copy(alpha = 0f) else Color(0xFFE2E8F0).copy(alpha = 0f)
        val midColor = if (dark) Color(0xFF1B2634).copy(alpha = 0.55f) else Color(0xFFCBD5E1).copy(alpha = 0.35f)
        val endColor = if (dark) Color(0xFF232F3E).copy(alpha = 0.92f) else Color(0xFFD1D5DB).copy(alpha = 0.65f)
        Brush.verticalGradient(
            0f to startColor,
            0.35f to midColor,
            1f to endColor,
            startY = horizonY,
            endY = size.height,
        )
    }

    drawPath(
        path = surface,
        brush = brush,
    )
}

/** Fog band at the horizon that swallows the road and the markings. */
private fun DrawScope.drawHorizonHaze(
    horizonY: Float,
    canvasHeight: Float,
    bg: Color = LauncherColors.LeftPanelBg,
    alphaScale: Float = 1f,
    drawCache: VirtualRoadDrawCache? = null,
) {
    val clampedScale = alphaScale.coerceIn(0f, 1f)
    if (clampedScale <= 0.005f) return
    val hazeTop = horizonY - canvasHeight * 0.08f
    val hazeBottom = (horizonY + (canvasHeight - horizonY) * 0.34f).coerceAtLeast(hazeTop + 1f)
    val brush = drawCache?.horizonHazeBrush(horizonY, canvasHeight, bg, clampedScale) ?: Brush.verticalGradient(
        0f to bg.copy(alpha = 0f),
        0.22f to bg.copy(alpha = bg.alpha * clampedScale),
        0.56f to bg.copy(alpha = bg.alpha * 0.64f * clampedScale),
        1f to bg.copy(alpha = 0f),
        startY = hazeTop,
        endY = hazeBottom,
    )
    drawRect(
        brush = brush,
        topLeft = Offset(0f, hazeTop),
        size = Size(size.width, hazeBottom - hazeTop),
    )
}

/**
 * BSD adjacent lane glowing beam: a glowing corridor beam along the lane to the right or left
 * of the car model, drawn in the same style as [drawAccBeam].
 */
private fun DrawScope.drawBsdBeam(
    threats: LauncherRearThreats,
    pulse: Float,
    leftProgress: Float,
    rightProgress: Float,
    centerXAt: (Float) -> Float,
    laneOffsetAt: (Float) -> Float,
    yAt: (Float) -> Float,
    drawCache: VirtualRoadDrawCache? = null,
) {
    if (leftProgress < 0.005f && rightProgress < 0.005f) return

    val farDepth = 0.62f // Start of BSD beam at 62% from horizon
    val nearDepth = 1.00f
    val startY = yAt(farDepth)
    val endY = yAt(nearDepth)

    for (sideIdx in 0..1) {
        val level = if (sideIdx == 0) threats.bsdLeft else threats.bsdRight
        val side = if (sideIdx == 0) -1f else 1f
        val progress = if (sideIdx == 0) leftProgress else rightProgress
        val cachedPath = if (sideIdx == 0) drawCache?.bsdLeftBeamPath else drawCache?.bsdRightBeamPath
        if (progress < 0.005f) continue

        val isAlert = level == LauncherRearThreatLevel.Alert
        val farCenter = centerXAt(farDepth) + side * 2.0f * laneOffsetAt(farDepth)
        val farHalf = laneOffsetAt(farDepth) * 0.85f

        val nearCenter = centerXAt(nearDepth) + side * 2.0f * laneOffsetAt(nearDepth)
        val nearHalf = laneOffsetAt(nearDepth) * 0.85f

        val beam = (cachedPath ?: Path()).apply {
            reset()
            moveTo(farCenter - farHalf, startY)
            lineTo(farCenter + farHalf, startY)
            lineTo(nearCenter + nearHalf, endY)
            lineTo(nearCenter - nearHalf, endY)
            close()
        }

        val pulseFactor = if (isAlert) pulse.coerceIn(0.25f, 1f) else 1.0f
        val effectiveAlpha = (progress.coerceIn(0f, 1f) * pulseFactor).coerceIn(0f, 1f)
        val brush = drawCache?.bsdBeamBrush(isAlert, startY, endY) ?: run {
            val tint = if (isAlert) Color(0xFFFF1744) else Color(0xFFFFAB00)
            val maxAlpha = if (isAlert) 0.65f else 0.52f
            Brush.verticalGradient(
                0.00f to tint.copy(alpha = 0f),
                0.20f to tint.copy(alpha = maxAlpha * 0.35f),
                0.55f to tint.copy(alpha = maxAlpha),
                0.85f to tint.copy(alpha = maxAlpha * 0.55f),
                1.00f to tint.copy(alpha = 0f),
                startY = startY,
                endY = endY,
            )
        }

        drawPath(
            path = beam,
            brush = brush,
            alpha = effectiveAlpha,
        )
    }
}

/** ACC following beam: a glowing wedge from ego up to the tracked target,
 *  confined to the center (ego) lane — not the outer road shoulders. */
private fun DrawScope.drawAccBeam(
    objectDistanceM: Int?,
    beamProgress: Float = 1f,
    centerXAt: (Float) -> Float,
    laneOffsetAt: (Float) -> Float,
    yAt: (Float) -> Float,
    alert: Boolean,
    toHorizon: Boolean = false,
    leadTargetDepth: Float? = null,
    drawCache: VirtualRoadDrawCache? = null,
) {
    if (beamProgress < 0.005f) return

    val fullTargetDepth = if (toHorizon || objectDistanceM == null) {
        0.05f
    } else {
        leadTargetDepth ?: distanceToRoadDepth(objectDistanceM)
    }
    // Start in front of the 3D car's front bumper on the road ahead.
    val egoDepth = 0.72f
    val animatedTargetDepth = egoDepth - (egoDepth - fullTargetDepth) * beamProgress.coerceIn(0f, 1f)

    val nearHalf = laneOffsetAt(egoDepth) * 0.85f
    val farHalf = laneOffsetAt(animatedTargetDepth) * 0.85f
    val startY = yAt(animatedTargetDepth)
    val endY = yAt(egoDepth)
    val beam = (drawCache?.accBeamPath ?: Path()).apply {
        reset()
        moveTo(centerXAt(egoDepth) - nearHalf, endY)
        lineTo(centerXAt(animatedTargetDepth) - farHalf, startY)
        lineTo(centerXAt(animatedTargetDepth) + farHalf, startY)
        lineTo(centerXAt(egoDepth) + nearHalf, endY)
        close()
    }
    val tint = if (alert) Color(0xFFEF4444) else LauncherColors.AccentCyan
    val alphaFactor = beamProgress.coerceIn(0f, 1f)
    val brush = drawCache?.accBeamBrush(tint, startY, endY) ?: Brush.verticalGradient(
        0.00f to tint.copy(alpha = 0f),
        0.20f to tint.copy(alpha = 0.08f),
        0.50f to tint.copy(alpha = 0.22f),
        0.80f to tint.copy(alpha = 0.08f),
        1.00f to tint.copy(alpha = 0f),
        startY = startY,
        endY = endY,
    )
    drawPath(
        path = beam,
        brush = brush,
        alpha = alphaFactor,
    )
}

private fun DrawScope.drawAccDistanceSteps(
    activeLevel: Int,
    targetDepth: Float? = null,
    centerXAt: (Float) -> Float,
    laneOffsetAt: (Float) -> Float,
    yAt: (Float) -> Float,
    tint: Color,
    drawCache: VirtualRoadDrawCache? = null,
) {
    // 3 steps in front of the car on the road ahead (1 = Near/Близко, 2 = Mid/Средне, 3 = Far/Далеко)
    val egoDepth = 0.72f
    val d0: Float
    val d1: Float
    val d2: Float
    if (targetDepth != null) {
        val startD = (egoDepth - 0.16f).coerceAtMost(0.54f)
        val endD = (targetDepth + 0.04f).coerceAtMost(startD - 0.06f)
        d0 = startD
        d1 = startD - (startD - endD) * 0.5f
        d2 = endD
    } else {
        d0 = 0.46f
        d1 = 0.38f
        d2 = 0.30f
    }
    val cachedStepPaths = drawCache?.stepPaths
    val activeStroke = drawCache?.stepActiveStroke ?: Stroke(
        width = 4.5.dp.toPx(),
        cap = StrokeCap.Round,
        join = StrokeJoin.Round,
    )
    val inactiveStroke = drawCache?.stepInactiveStroke ?: Stroke(
        width = 2.0.dp.toPx(),
        cap = StrokeCap.Round,
        join = StrokeJoin.Round,
    )
    for (idx in 0..2) {
        val t = when (idx) {
            0 -> d0
            1 -> d1
            else -> d2
        }
        val stepNumber = idx + 1
        val isActive = stepNumber <= (4 - activeLevel)
        val y = yAt(t) - 20.dp.toPx()
        val cx = centerXAt(t)
        val halfW = laneOffsetAt(t) * 0.72f
        val chevronH = 8.dp.toPx() * (0.6f + t * 0.4f)
        val stepPath = (cachedStepPaths?.getOrNull(idx) ?: Path()).apply {
            reset()
            moveTo(cx - halfW, y + chevronH)
            lineTo(cx, y)
            lineTo(cx + halfW, y + chevronH)
        }
        drawPath(
            path = stepPath,
            color = if (isActive) tint.copy(alpha = 0.90f) else tint.copy(alpha = 0.20f),
            style = if (isActive) activeStroke else inactiveStroke,
        )
    }
}

private val LdwBrightGreen = Color(0xFF22C55E)
private val LkaBlueCore = Color(0xFF3B82F6)

private fun createLaneBrush(
    color: Color,
    maxAlpha: Float,
    coreFade: Boolean,
    startY: Float,
    endY: Float,
): Brush {
    val topZero = if (coreFade) 0.16f else 0.10f
    val topStart = if (coreFade) 0.35f else 0.30f
    val topMid = if (coreFade) 0.52f else 0.48f
    val peakStart = 0.60f
    val peakEnd = 0.70f
    val bottomMid = if (coreFade) 0.78f else 0.82f
    val bottomZero = if (coreFade) 0.88f else 0.94f

    return Brush.verticalGradient(
        0.00f to color.copy(alpha = 0f),
        topZero to color.copy(alpha = 0f),
        topStart to color.copy(alpha = maxAlpha * 0.22f),
        topMid to color.copy(alpha = maxAlpha * 0.70f),
        peakStart to color.copy(alpha = maxAlpha),
        peakEnd to color.copy(alpha = maxAlpha),
        bottomMid to color.copy(alpha = maxAlpha * 0.45f),
        bottomZero to color.copy(alpha = 0f),
        1.00f to color.copy(alpha = 0f),
        startY = startY,
        endY = endY,
    )
}

private fun DrawScope.drawAdasLaneAssist(
    adas: LauncherAdasState,
    laneProgress: Float,
    centerXAt: (Float) -> Float,
    laneOffsetAt: (Float) -> Float,
    yAt: (Float) -> Float,
    drawCache: VirtualRoadDrawCache? = null,
) {
    if (laneProgress < 0.01f) return

    val minT = (1f - laneProgress).coerceIn(0f, 1f)
    val alphaFactor = laneProgress.coerceIn(0f, 1f)
    val startY = yAt(0f)
    val endY = yAt(1f)
    val cachedLanePaths = drawCache?.lanePaths

    for (laneIdx in 0..1) {
        val lane = if (laneIdx == 0) adas.leftLane else adas.rightLane
        val side = if (laneIdx == 0) -1f else 1f
        if (lane == LauncherAdasLaneVisualization.Hidden) continue
        val isWarning = lane == LauncherAdasLaneVisualization.Warning
        if (!isWarning && adas.lkaStatusCode != 2) continue

        val lanePath = (cachedLanePaths?.getOrNull(laneIdx) ?: Path()).apply {
            reset()
        }
        val steps = 16
        for (i in 0..steps) {
            val fraction = i / steps.toFloat()
            val t = 1f - (1f - minT) * fraction
            val px = centerXAt(t) + side * laneOffsetAt(t)
            val py = yAt(t)
            if (i == 0) {
                lanePath.moveTo(px, py)
            } else {
                lanePath.lineTo(px, py)
            }
        }

        if (isWarning) {
            val lineBrush = drawCache?.laneBrush(isWarning = true, startY = startY, endY = endY)
                ?: createLaneBrush(
                    color = Color(0xFFEF4444),
                    maxAlpha = 0.95f,
                    coreFade = true,
                    startY = startY,
                    endY = endY,
                )
            drawPath(
                path = lanePath,
                brush = lineBrush,
                alpha = alphaFactor,
                style = drawCache?.warningLaneStroke ?: Stroke(width = 3.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
        } else if (adas.lkaStatusCode == 2) {
            // TJA / ICA / LKA active: Clean Solid Blue line with gradient fade towards ends (no outer glow)
            val lineBrush = drawCache?.laneBrush(isWarning = false, startY = startY, endY = endY)
                ?: createLaneBrush(
                    color = LkaBlueCore,
                    maxAlpha = 0.95f,
                    coreFade = true,
                    startY = startY,
                    endY = endY,
                )
            drawPath(
                path = lanePath,
                brush = lineBrush,
                alpha = alphaFactor,
                style = drawCache?.lkaLaneStroke ?: Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
        }
        // For green lane tracking (LDW / lasMode = 1), green dashes are rendered
        // directly on the 3D perspective road surface dashes in drawRoadSurface()
        // for 100% exact alignment and movement with road perspective.
    }
}

private fun DrawScope.drawRaceCars(
    cars: List<LauncherEggRaceCar>,
    sprites: RaceOncomingSprites,
    centerXAt: (Float) -> Float,
    laneOffsetAt: (Float) -> Float,
    halfWidthAt: (Float) -> Float,
    yAt: (Float) -> Float,
) {
    cars.sortedBy { it.depth }.forEach { car ->
        val t = car.depth.coerceIn(0.02f, 0.90f)
        val cx = centerXAt(t) + car.lane * 2f * laneOffsetAt(t)
        val cy = yAt(t)
        val roadHalf = halfWidthAt(t)
        val approach = (t / 0.48f).coerceIn(0f, 1f)
        val destW = roadHalf * (0.38f + 0.22f * approach)
        drawRoadCarSprite(
            image = sprites.forLane(car.lane, car.paintIndex),
            cx = cx,
            cy = cy,
            destW = destW,
        )
    }
}

private fun DrawScope.drawFrontObject(
    adas: LauncherAdasState,
    type: LauncherAdasFrontObjectType,
    distanceM: Int,
    depth: Float,
    objectAlpha: Float,
    leadSprites: LeadObjectSprites,
    centerXAt: (Float) -> Float,
    halfWidthAt: (Float) -> Float,
    yAt: (Float) -> Float,
    distanceTextSizeSp: Int = ADAS_DISTANCE_TEXT_SIZE_DEFAULT,
    drawCache: VirtualRoadDrawCache? = null,
) {
    val fogFade = distanceFade(depth)
    val effectiveAlpha = objectAlpha * fogFade.coerceIn(0.15f, 1f)
    if (effectiveAlpha < 0.01f) return

    val alert = adas.fcwActive || adas.distanceWarning || adas.aebHint || adas.accTakeOver
    val distanceColor = if (alert) Color(0xFFEF4444) else LauncherColors.AccentCyan
    val labelColor = distanceColor.copy(alpha = effectiveAlpha)

    val text = "${distanceM} м"
    val baseSizeSp = distanceTextSizeSp.toFloat()
    val paint = (drawCache?.labelPaint ?: Paint().apply {
        isAntiAlias = true
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT_BOLD
    }).apply {
        color = labelColor.toArgb()
        textSize = (baseSizeSp * 1.0f).coerceIn(12f, 50f)
        setShadowLayer(6f, 0f, 2f, android.graphics.Color.argb((0xA0 * effectiveAlpha).toInt(), 0, 0, 0))
    }

    val textHeight = abs(paint.ascent()) + paint.descent()

    val cx = centerXAt(depth)
    val cy = yAt(depth)

    val egoCarBumperY = yAt(0.51f) + 20.dp.toPx() // Front bumper of 3D ego car model on screen

    val roadHalf = halfWidthAt(depth)
    val baseColor = if (alert) Color(0xFFEF4444) else LauncherColors.AccentCyan
    val fillColor = baseColor.copy(alpha = (if (alert) 0.58f else 0.40f) * effectiveAlpha)
    val strokeColor = baseColor.copy(alpha = 0.92f * effectiveAlpha)

    val sprite = leadSprites.forType(type)
    if (sprite != null) {
        val destW = leadSpriteWidth(type, roadHalf, LauncherThemeState.darkTheme)
        val destH = destW * sprite.height / sprite.width.toFloat()
        if (alert) {
            drawOval(
                color = Color(0xFFEF4444).copy(alpha = 0.32f * effectiveAlpha),
                topLeft = Offset(cx - destW * 0.52f, cy - destH * 0.08f),
                size = Size(destW * 1.04f, destH * 0.18f),
            )
        }
        drawRoadCarSprite(
            image = sprite,
            cx = cx,
            cy = cy,
            destW = destW,
            alpha = effectiveAlpha,
            ground = 1f,
        )
    } else {
        val (objW, objH) = objectSizeForType(type, roadHalf)
        when (type) {
            LauncherAdasFrontObjectType.Bicycle ->
                drawLeadBicycleBody(cx = cx, cy = cy, objW = objW, objH = objH * 1.10f)
            LauncherAdasFrontObjectType.Bus ->
                drawLeadBusBody(cx = cx, cy = cy, objW = objW * 1.15f, objH = objH * 1.20f)
            else -> drawFrontObjectSilhouette(
                type = type,
                cx = cx,
                cy = cy,
                objW = objW,
                objH = objH,
                fill = fillColor,
                stroke = strokeColor,
                cachedCabinPath = drawCache?.cabinPath,
                thinStroke = drawCache?.thinStroke2 ?: Stroke(2f),
            )
        }
    }

    val leadCarBottomY = cy
    val labelCy = (leadCarBottomY + egoCarBumperY) / 2f
    val labelCx = cx

    drawContext.canvas.nativeCanvas.drawText(
        text,
        labelCx,
        labelCy + (textHeight / 2f) - paint.descent(),
        paint,
    )
}

private fun DrawScope.drawLeadBicycleBody(cx: Float, cy: Float, objW: Float, objH: Float) {
    val w = objW
    val h = objH
    val wheelW = w * 0.36f
    val wheelH = h * 0.20f
    drawOval(Color(0xFF14161A), Offset(cx - wheelW / 2f, cy - wheelH * 0.50f), Size(wheelW, wheelH))
    drawOval(
        Color(0xFF9AA3AE),
        Offset(cx - wheelW * 0.18f, cy - wheelH * 0.22f),
        Size(wheelW * 0.36f, wheelH * 0.36f),
        style = Stroke(width = 2f),
    )
    drawLine(
        color = Color(0xFFD7DCE4),
        start = Offset(cx, cy - h * 0.18f),
        end = Offset(cx, cy - h * 0.78f),
        strokeWidth = 2.2f,
    )
    drawLine(
        color = Color(0xFFD7DCE4),
        start = Offset(cx - w * 0.28f, cy - h * 0.72f),
        end = Offset(cx + w * 0.28f, cy - h * 0.72f),
        strokeWidth = 2.2f,
    )
    drawCircle(Color(0xFF2A3340), radius = w * 0.13f, center = Offset(cx, cy - h * 0.90f))
}

private fun DrawScope.drawLeadBusBody(cx: Float, cy: Float, objW: Float, objH: Float) {
    val w = objW
    val h = objH
    drawOval(
        color = Color.Black.copy(alpha = 0.30f),
        topLeft = Offset(cx - w * 0.56f, cy - h * 0.04f),
        size = Size(w * 1.12f, h * 0.13f),
    )
    drawRoundRect(
        color = Color(0xFFD5C35A),
        topLeft = Offset(cx - w * 0.48f, cy - h * 1.02f),
        size = Size(w * 0.96f, h * 0.96f),
        cornerRadius = CornerRadius(w * 0.08f, w * 0.08f),
    )
    drawRoundRect(
        color = Color(0xFF2A3340),
        topLeft = Offset(cx - w * 0.36f, cy - h * 0.88f),
        size = Size(w * 0.72f, h * 0.20f),
        cornerRadius = CornerRadius(4f, 4f),
    )
    drawRoundRect(
        color = Color(0xFFC43B44),
        topLeft = Offset(cx - w * 0.40f, cy - h * 0.26f),
        size = Size(w * 0.80f, h * 0.07f),
        cornerRadius = CornerRadius(h * 0.03f, h * 0.03f),
    )
}

private fun DrawScope.drawFrontObjectSilhouette(
    type: LauncherAdasFrontObjectType,
    cx: Float,
    cy: Float,
    objW: Float,
    objH: Float,
    fill: Color,
    stroke: Color,
    cachedCabinPath: Path? = null,
    thinStroke: Stroke = Stroke(2f),
) {
    when (type) {
        LauncherAdasFrontObjectType.Bus -> {
            // Tall coach with window strip.
            val body = Size(objW, objH)
            val topLeft = Offset(cx - objW / 2f, cy - objH)
            drawRoundRect(fill, topLeft, body, CornerRadius(objW * 0.12f, objW * 0.12f))
            drawRoundRect(stroke, topLeft, body, CornerRadius(objW * 0.12f, objW * 0.12f), thinStroke)
            val winY = cy - objH * 0.72f
            drawRoundRect(
                color = stroke.copy(alpha = 0.55f),
                topLeft = Offset(cx - objW * 0.38f, winY),
                size = Size(objW * 0.76f, objH * 0.18f),
                cornerRadius = CornerRadius(3f, 3f),
            )
        }
        LauncherAdasFrontObjectType.Truck -> {
            // Cab + cargo box.
            val cabW = objW * 0.55f
            val cabH = objH * 0.55f
            val boxW = objW
            val boxH = objH * 0.72f
            drawRoundRect(
                fill,
                Offset(cx - boxW / 2f, cy - boxH),
                Size(boxW, boxH),
                CornerRadius(objW * 0.08f, objW * 0.08f),
            )
            drawRoundRect(
                fill,
                Offset(cx - cabW / 2f, cy - objH),
                Size(cabW, cabH),
                CornerRadius(objW * 0.10f, objW * 0.10f),
            )
            drawRoundRect(
                stroke,
                Offset(cx - boxW / 2f, cy - boxH),
                Size(boxW, boxH),
                CornerRadius(objW * 0.08f, objW * 0.08f),
                thinStroke,
            )
            drawRoundRect(
                stroke,
                Offset(cx - cabW / 2f, cy - objH),
                Size(cabW, cabH),
                CornerRadius(objW * 0.10f, objW * 0.10f),
                thinStroke,
            )
        }
        LauncherAdasFrontObjectType.Car -> {
            // Sedan: body + cabin trapezoid.
            val bodyH = objH * 0.55f
            val cabinH = objH * 0.48f
            drawRoundRect(
                fill,
                Offset(cx - objW / 2f, cy - bodyH),
                Size(objW, bodyH),
                CornerRadius(objW * 0.22f, objW * 0.22f),
            )
            val cabinPath = (cachedCabinPath ?: Path()).apply {
                reset()
                moveTo(cx - objW * 0.28f, cy - bodyH)
                lineTo(cx - objW * 0.18f, cy - bodyH - cabinH)
                lineTo(cx + objW * 0.18f, cy - bodyH - cabinH)
                lineTo(cx + objW * 0.28f, cy - bodyH)
                close()
            }
            drawPath(cabinPath, color = fill)
            drawPath(cabinPath, color = stroke, style = thinStroke)
            drawRoundRect(
                stroke,
                Offset(cx - objW / 2f, cy - bodyH),
                Size(objW, bodyH),
                CornerRadius(objW * 0.22f, objW * 0.22f),
                thinStroke,
            )
        }
        LauncherAdasFrontObjectType.Motorcycle, LauncherAdasFrontObjectType.Bicycle -> {
            val wheelR = objW * 0.16f
            drawCircle(fill, wheelR, Offset(cx - objW * 0.28f, cy - wheelR))
            drawCircle(fill, wheelR, Offset(cx + objW * 0.28f, cy - wheelR))
            drawCircle(stroke, wheelR, Offset(cx - objW * 0.28f, cy - wheelR), style = thinStroke)
            drawCircle(stroke, wheelR, Offset(cx + objW * 0.28f, cy - wheelR), style = thinStroke)
            drawLine(
                color = stroke,
                start = Offset(cx - objW * 0.28f, cy - wheelR * 1.6f),
                end = Offset(cx + objW * 0.28f, cy - wheelR * 1.6f),
                strokeWidth = 2.5f,
            )
            drawCircle(stroke, objW * 0.12f, Offset(cx, cy - objH * 0.85f))
        }
        LauncherAdasFrontObjectType.Pedestrian -> {
            drawCircle(fill, objW * 0.22f, Offset(cx, cy - objH * 0.82f))
            drawCircle(stroke, objW * 0.22f, Offset(cx, cy - objH * 0.82f), style = thinStroke)
            drawLine(
                color = stroke,
                start = Offset(cx, cy - objH * 0.60f),
                end = Offset(cx, cy - objH * 0.18f),
                strokeWidth = 2.5f,
            )
            drawLine(
                color = stroke,
                start = Offset(cx - objW * 0.28f, cy - objH * 0.45f),
                end = Offset(cx + objW * 0.28f, cy - objH * 0.45f),
                strokeWidth = 2.2f,
            )
            drawLine(
                color = stroke,
                start = Offset(cx, cy - objH * 0.18f),
                end = Offset(cx - objW * 0.22f, cy),
                strokeWidth = 2.2f,
            )
            drawLine(
                color = stroke,
                start = Offset(cx, cy - objH * 0.18f),
                end = Offset(cx + objW * 0.22f, cy),
                strokeWidth = 2.2f,
            )
        }
        else -> {
            val topLeft = Offset(cx - objW / 2f, cy - objH)
            drawRoundRect(fill, topLeft, Size(objW, objH), CornerRadius(objW * 0.18f, objW * 0.18f))
            drawRoundRect(
                stroke,
                topLeft,
                Size(objW, objH),
                CornerRadius(objW * 0.18f, objW * 0.18f),
                thinStroke,
            )
        }
    }
}

/** Round speed limit sign in the 3D area (not on the full-panel road canvas / header). */
@Composable
fun LauncherSpeedLimitOverlay(
    adas: LauncherAdasState,
    onDragStart: () -> Unit = {},
    onDrag: (Offset) -> Unit = {},
    onDragEnd: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val classicSpeedLimitRevision by LauncherAppConfigStore.classicSpeedLimitRevisionFlow.collectAsStateWithLifecycle()
    val classicSpeedLimitVisible = remember(context, classicSpeedLimitRevision) {
        LauncherAppConfigStore.classicSpeedLimitVisible(context)
    }
    val tsrSystemRevision by LauncherAppConfigStore.tsrSystemRevisionFlow.collectAsStateWithLifecycle()
    val tsrSystemEnabled = remember(context, tsrSystemRevision) {
        LauncherAppConfigStore.tsrSystemEnabled(context)
    }

    val navSpeedRevision by LauncherAppConfigStore.navSpeedRevisionFlow.collectAsStateWithLifecycle()
    val navSpeedVisible = remember(context, navSpeedRevision) {
        LauncherAppConfigStore.navSpeedVisible(context)
    }
    val navState by YandexNavRepository.state.collectAsStateWithLifecycle()
    val hasYandexLimit = navSpeedVisible && navState.speedLimit?.filter { it.isDigit() }?.isNotEmpty() == true

    if (!classicSpeedLimitVisible || !tsrSystemEnabled || hasYandexLimit) return

    val limit = adas.speedLimitKmh ?: adas.tsr.speedLimitKmh.takeIf { adas.tsr.valid }
    if (limit == null) return

    val enabledRevision by LauncherAppConfigStore.adasAccBySpeedLimitRevisionFlow.collectAsStateWithLifecycle()
    val offsetRevision by LauncherAppConfigStore.adasAccSpeedOffsetRevisionFlow.collectAsStateWithLifecycle()
    val enabled = remember(context, enabledRevision) {
        LauncherAppConfigStore.adasAccBySpeedLimitEnabled(context)
    }
    val offset = remember(context, offsetRevision) {
        LauncherAppConfigStore.adasAccSpeedOffset(context)
    }

    val isExceeded by remember(limit, offset) {
        CanDataRepository.carSpeed
            .map { ((it ?: 0f).roundToInt().coerceAtLeast(0)) > (limit + offset) }
            .distinctUntilChanged()
    }.collectAsStateWithLifecycle(
        initialValue = ((CanDataRepository.carSpeed.value ?: 0f).roundToInt().coerceAtLeast(0)) > (limit + offset),
    )

    val warningSoundRevision by LauncherAppConfigStore.speedLimitWarningSoundRevisionFlow.collectAsStateWithLifecycle()
    val warningSoundEnabled = remember(context, warningSoundRevision) {
        LauncherAppConfigStore.speedLimitWarningSoundEnabled(context)
    }
    val warningSoundOffsetRevision by LauncherAppConfigStore.speedLimitWarningSoundOffsetRevisionFlow.collectAsStateWithLifecycle()
    val warningSoundOffset = remember(context, warningSoundOffsetRevision) {
        LauncherAppConfigStore.speedLimitWarningSoundOffset(context)
    }
    val isWarningSoundExceeded by remember(limit, warningSoundOffset) {
        CanDataRepository.carSpeed
            .map { ((it ?: 0f).roundToInt().coerceAtLeast(0)) > (limit + warningSoundOffset) }
            .distinctUntilChanged()
    }.collectAsStateWithLifecycle(
        initialValue = ((CanDataRepository.carSpeed.value ?: 0f).roundToInt().coerceAtLeast(0)) > (limit + warningSoundOffset),
    )

    LaunchedEffect(Unit) {
        SpeedWarningAudioPlayer.init(context)
    }

    DisposableEffect(Unit) {
        onDispose {
            SpeedWarningAudioPlayer.stop()
        }
    }

    val isBlinkingRed by rememberSyncedBlinkPatternState(
        active = isExceeded,
        onDurationMs = 200,
        offDurationMs = 200,
        burstCount = 5,
        pauseDurationMs = 1000,
        tickDivisor = 1,
    )

    LaunchedEffect(isWarningSoundExceeded, warningSoundEnabled) {
        if (isWarningSoundExceeded && warningSoundEnabled) {
            while (isActive) {
                SpeedWarningAudioPlayer.play(context)
                delay(4000L)
                delay(8000L)
            }
        } else {
            SpeedWarningAudioPlayer.stop()
        }
    }

    val isSmartActive by LauncherCruisePresetController.isSmartSpeedLimitActive.collectAsStateWithLifecycle()
    val isSmartDeactivating by LauncherCruisePresetController.isSmartAccDeactivating.collectAsStateWithLifecycle()
    val cruiseState by LauncherCruisePresetController.accCruiseState.collectAsStateWithLifecycle()
    val isCruiseActiveOrOverride = cruiseState == AccCruiseState.Active || cruiseState == AccCruiseState.Override
    val showSmartUi = enabled && isSmartActive && (isCruiseActiveOrOverride || isSmartDeactivating)

    var isDragging by remember { mutableStateOf(false) }

    val currentOnDragStart by rememberUpdatedState(onDragStart)
    val currentOnDrag by rememberUpdatedState(onDrag)
    val currentOnDragEnd by rememberUpdatedState(onDragEnd)
    val currentEnabled by rememberUpdatedState(enabled)
    val currentIsSmartActive by rememberUpdatedState(isSmartActive)
    val currentLimit by rememberUpdatedState(limit)
    val currentOffset by rememberUpdatedState(offset)
    val signTextPaint = remember {
        Paint().apply {
            isAntiAlias = true
            textAlign = Paint.Align.CENTER
            typeface = Typeface.DEFAULT_BOLD
        }
    }

    Box(
        modifier = modifier
            .graphicsLayer {
                if (isDragging) {
                    scaleX = 1.18f
                    scaleY = 1.18f
                    alpha = 0.85f
                }
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)

                    val longPressSucceeded = try {
                        withTimeout(2000L) {
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (!change.pressed) {
                                    return@withTimeout false
                                }
                                if ((change.position - down.position).getDistance() > viewConfiguration.touchSlop) {
                                    return@withTimeout false
                                }
                            }
                            false
                        }
                    } catch (e: PointerEventTimeoutCancellationException) {
                        true
                    }

                    if (longPressSucceeded) {
                        isDragging = true
                        currentOnDragStart()
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) break
                            val dragAmount = change.positionChange()
                            if (dragAmount != Offset.Zero) {
                                change.consume()
                                currentOnDrag(dragAmount)
                            }
                        }
                        isDragging = false
                        currentOnDragEnd()
                    } else if (!isDragging) {
                        if (currentEnabled) {
                            if (currentIsSmartActive) {
                                LauncherCruisePresetController.setSmartSpeedLimitActive(false)
                            } else {
                                val targetSpeed = currentLimit + currentOffset
                                LauncherCruisePresetController.applySpeedLimitPreset(context, targetSpeed)
                            }
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.size(48.dp)) {
            drawSpeedLimitSign(
                limitKmh = limit,
                warning = adas.speedLimitWarning,
                accent = if (adas.speedLimitWarning) Color(0xFFEF4444) else Color(0xFFE11D48),
                active = showSmartUi,
                isBlinkingRed = isBlinkingRed,
                textPaint = signTextPaint,
            )
        }
        if (showSmartUi) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .offset(x = (-2).dp, y = (-2).dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(LauncherColors.AccentCyan)
                    .padding(horizontal = 3.dp, vertical = 2.dp),
            ) {
                Text(
                    text = "+$offset",
                    color = Color.Black,
                    fontSize = 9.sp,
                    lineHeight = 9.sp,
                    fontWeight = FontWeight.Bold,
                    style = TextStyle(
                        platformStyle = PlatformTextStyle(includeFontPadding = false),
                    ),
                )
            }
        }
    }
}

internal fun DrawScope.drawSpeedLimitSign(
    limitKmh: Int,
    warning: Boolean,
    accent: Color = if (warning) Color(0xFFEF4444) else Color(0xFFE11D48),
    active: Boolean = false,
    isBlinkingRed: Boolean = false,
    textPaint: Paint? = null,
) {
    val cx = size.width / 2f
    val cy = size.height / 2f
    val radius = minOf(cx, cy) - (if (active) 5f else 3f)
    val circleColor = if (isBlinkingRed) Color(0xFFEF4444).copy(alpha = 0.7f) else Color.White.copy(alpha = 0.7f)
    val ringColor = if (isBlinkingRed) Color.White else accent

    drawCircle(color = circleColor, radius = radius, center = Offset(cx, cy))
    drawCircle(
        color = ringColor,
        radius = radius,
        center = Offset(cx, cy),
        style = Stroke(width = 9f),
    )
    if (active) {
        drawCircle(
            color = LauncherColors.AccentCyan,
            radius = minOf(cx, cy) - 1.5f,
            center = Offset(cx, cy),
            style = Stroke(width = 3f),
        )
    }
    val textColorArgb = if (isBlinkingRed) Color.White.toArgb() else Color(0xFF111827).toArgb()
    val paint = (textPaint ?: Paint().apply {
        isAntiAlias = true
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT_BOLD
    }).apply {
        color = textColorArgb
        textSize = radius * 0.95f
    }
    drawContext.canvas.nativeCanvas.drawText(
        limitKmh.toString(),
        cx,
        cy - (paint.ascent() + paint.descent()) / 2f,
        paint,
    )
}

private fun leadSpriteWidth(
    type: LauncherAdasFrontObjectType,
    roadHalf: Float,
    darkTheme: Boolean,
): Float {
    val base = roadHalf * 0.60f
    return when (type) {
        LauncherAdasFrontObjectType.Truck -> base * 1.16f
        LauncherAdasFrontObjectType.Motorcycle -> roadHalf * 0.57f
        LauncherAdasFrontObjectType.Pedestrian -> roadHalf * 0.46f
        LauncherAdasFrontObjectType.Car -> base * if (darkTheme) 0.65025f else 0.92769f
        else -> base
    }
}

private fun objectSizeForType(type: LauncherAdasFrontObjectType, roadHalf: Float): Pair<Float, Float> {
    // Scaled against the (now much wider) road, so a lead car keeps a plausible size.
    val base = roadHalf * 0.26f
    return when (type) {
        LauncherAdasFrontObjectType.Bus ->
            base * 1.15f to base * 1.55f
        LauncherAdasFrontObjectType.Truck ->
            base * 1.05f to base * 1.45f
        LauncherAdasFrontObjectType.Car ->
            base * 0.95f to base * 0.95f
        LauncherAdasFrontObjectType.Motorcycle, LauncherAdasFrontObjectType.Bicycle ->
            base * 0.62f to base * 0.90f
        LauncherAdasFrontObjectType.Pedestrian ->
            base * 0.45f to base * 1.05f
        else -> base * 0.80f to base * 0.95f
    }
}

