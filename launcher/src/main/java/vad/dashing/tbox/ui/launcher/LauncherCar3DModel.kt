package vad.dashing.tbox.ui.launcher

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Display
import android.view.Surface
import android.view.TextureView
import android.view.WindowManager
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.viewinterop.AndroidView
import vad.dashing.tbox.LauncherWindowState
import vad.dashing.tbox.ui.rememberPlaySystemClickSound
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.android.filament.Engine
import com.google.android.filament.Renderer
import com.google.android.filament.SwapChain
import com.google.android.filament.View as FilamentView
import com.google.android.filament.View.BlendMode
import com.google.android.filament.Viewport
import com.google.android.filament.android.DisplayHelper
import com.google.android.filament.android.UiHelper
import dev.romainguy.kotlin.math.Float3
import dev.romainguy.kotlin.math.Quaternion
import io.github.sceneview.EngineDestroyQueue
import io.github.sceneview.RenderQuality
import io.github.sceneview.SceneNodeManager
import io.github.sceneview.applyRenderQuality
import io.github.sceneview.drainFramePipeline
import io.github.sceneview.loaders.ModelLoader
import io.github.sceneview.math.Position
import io.github.sceneview.math.Rotation
import io.github.sceneview.math.Scale
import io.github.sceneview.model.ModelInstance
import io.github.sceneview.node.CameraNode
import io.github.sceneview.node.ModelNode
import io.github.sceneview.node.Node
import io.github.sceneview.rememberCameraNode
import io.github.sceneview.rememberCollisionSystem
import io.github.sceneview.rememberEngine
import io.github.sceneview.rememberEnvironment
import io.github.sceneview.rememberEnvironmentLoader
import io.github.sceneview.rememberFillLightNode
import io.github.sceneview.rememberMainLightNode
import io.github.sceneview.rememberModelLoader
import io.github.sceneview.rememberRenderer
import io.github.sceneview.rememberScene
import io.github.sceneview.rememberView
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import vad.dashing.tbox.DclLogRecorder
import vad.dashing.tbox.LauncherHomeActivityHolder
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs
import kotlin.math.exp

// Calibrated against the GLB's authored forward axis so the nose points to screen top.
private const val MODEL_YAW_DEG = 0f
private const val SETTINGS_YAW_DEG = -90f

object LauncherCar3DModelTrigger {
    private val _homePressedEvent = MutableStateFlow(0L)
    val homePressedEvent: StateFlow<Long> = _homePressedEvent.asStateFlow()

    private val _backPressedEvent = MutableStateFlow(0L)
    val backPressedEvent: StateFlow<Long> = _backPressedEvent.asStateFlow()

    private val _previousAppPressedEvent = MutableStateFlow(0L)
    val previousAppPressedEvent: StateFlow<Long> = _previousAppPressedEvent.asStateFlow()

    private val _quickSettingsClosedEvent = MutableStateFlow(0L)
    val quickSettingsClosedEvent: StateFlow<Long> = _quickSettingsClosedEvent.asStateFlow()

    private val _reverseCamerasClosedEvent = MutableStateFlow(0L)
    val reverseCamerasClosedEvent: StateFlow<Long> = _reverseCamerasClosedEvent.asStateFlow()

    private val _paintChangedEvent = MutableStateFlow(0L)
    val paintChangedEvent: StateFlow<Long> = _paintChangedEvent.asStateFlow()

    private val _topShadeOpen = MutableStateFlow(false)
    val topShadeOpen: StateFlow<Boolean> = _topShadeOpen.asStateFlow()

    private val _topShadeClosedEvent = MutableStateFlow(0L)
    val topShadeClosedEvent: StateFlow<Long> = _topShadeClosedEvent.asStateFlow()

    fun notifyHomePressed() {
        _homePressedEvent.value = SystemClock.uptimeMillis()
    }

    fun notifyBackPressed() {
        _backPressedEvent.value = SystemClock.uptimeMillis()
    }

    fun notifyPreviousAppPressed() {
        _previousAppPressedEvent.value = SystemClock.uptimeMillis()
    }

    fun notifyQuickSettingsClosed() {
        _quickSettingsClosedEvent.value = SystemClock.uptimeMillis()
    }

    fun notifyReverseCamerasClosed() {
        _reverseCamerasClosedEvent.value = SystemClock.uptimeMillis()
    }

    fun notifyPaintChanged() {
        _paintChangedEvent.value = SystemClock.uptimeMillis()
    }

    private val _parkEngagedEvent = MutableStateFlow(0L)
    val parkEngagedEvent: StateFlow<Long> = _parkEngagedEvent.asStateFlow()

    fun notifyParkEngaged() {
        _parkEngagedEvent.value = SystemClock.uptimeMillis()
    }

    private val _settingsOrbitEvent = MutableStateFlow(0L)
    val settingsOrbitEvent: StateFlow<Long> = _settingsOrbitEvent.asStateFlow()

    fun notifySettingsOrbit() {
        _settingsOrbitEvent.value = SystemClock.uptimeMillis()
    }

    private val _windowReturnedEvent = MutableStateFlow(0L)
    val windowReturnedEvent: StateFlow<Long> = _windowReturnedEvent.asStateFlow()

    fun notifyWindowReturned() {
        _windowReturnedEvent.value = SystemClock.uptimeMillis()
    }

    private val _startupTopViewDone = MutableStateFlow(false)
    val startupTopViewDone: StateFlow<Boolean> = _startupTopViewDone.asStateFlow()

    fun notifyStartupTopViewDone() {
        _startupTopViewDone.value = true
    }

    fun resetStartupTopView() {
        _startupTopViewDone.value = false
    }

    fun setTopShadeOpen(open: Boolean) {
        if (_topShadeOpen.value && !open) {
            _topShadeClosedEvent.value = SystemClock.uptimeMillis()
        }
        _topShadeOpen.value = open
    }
}

private val TOP_CAMERA_POS = Float3(0f, 4.2f, 0.70f)
private val TOP_CAMERA_TARGET = Float3(0f, 0f, 0f)
/** Raised by +15° in elevation pitch to align the car perspective with the road canvas. */
private val DRIVE_CAMERA_POS = Float3(0f, 2.20f, 2.85f)
private val DRIVE_CAMERA_TARGET = Float3(0f, 0.20f, -2.2f)
/** Settings camera keeps the whole car in frame and clear of the near clipping plane. */
private val SETTINGS_CAMERA_POS = Float3(1.15f, 1.05f, 2.55f)
private val SETTINGS_CAMERA_TARGET = Float3(0.12f, 0.18f, 0f)

private const val BASE_MODEL_SCALE = 0.378f
private const val PREPARED_FRAMES_WARMUP = 15
internal const val CAR_3D_VIEW_TRANSITION_DURATION_MS = 1000
internal const val CAR_3D_VIEW_TRANSITION_DURATION_SEC = CAR_3D_VIEW_TRANSITION_DURATION_MS / 1000f
internal const val CAR_3D_FORWARD_FLIP_TRANSITION_DURATION_MS = 1500
internal const val CAR_3D_DRIVE_AWAY_TRANSITION_DURATION_MS = 2000
internal const val DRIVE_AWAY_EXIT_END = 0.38f
internal const val DRIVE_AWAY_ROAD_FADE_START = 0.36f
internal const val DRIVE_AWAY_ROAD_FADE_END = 0.56f
internal const val DRIVE_AWAY_ENTER_START = 0.56f

internal fun resolveCar3dPtoDTransitionDurationMs(animMode: Int): Int = when (animMode) {
    CAR_TRANSITION_ANIM_FORWARD_FLIP -> CAR_3D_FORWARD_FLIP_TRANSITION_DURATION_MS
    CAR_TRANSITION_ANIM_DRIVE_AWAY -> CAR_3D_DRIVE_AWAY_TRANSITION_DURATION_MS
    else -> CAR_3D_VIEW_TRANSITION_DURATION_MS
}
internal const val CAR_3D_TOP_VIEW_HOLD_MS = 2_000L
internal const val CAR_3D_TRANSITION_TICK_DIVISOR = 1 // 30 FPS (2 VSYNC ticks at 60 Hz, synced with road)
internal const val CAR_3D_WAKEUP_TICK_DIVISOR = 2 // 15 FPS (4 VSYNC ticks at 60 Hz, synced with PDC)
internal const val CAR_3D_STATIC_TICK_DIVISOR = 30 // ~1 FPS steady-state idle rendering when visible
internal const val CAR_3D_FRAME_STALL_TIMEOUT_NS = 5_000_000_000L // 5s stall guard (5 missed 1-FPS ticks)
internal const val CAR_3D_INITIAL_START_STALL_TIMEOUT_MS = 10_000L // cold start allowance before first frame
internal const val CAR_3D_RESUME_STALL_TIMEOUT_MS = 3_000L // fast recovery after returning from fullscreen/pause
private const val DYNAMIC_GRACE_PERIOD_NS = 2_000_000_000L // 2 seconds grace period

internal fun resolveCar3dNeverStartedStallTimeoutMs(modelReady: Boolean): Long =
    if (modelReady) CAR_3D_RESUME_STALL_TIMEOUT_MS else CAR_3D_INITIAL_START_STALL_TIMEOUT_MS

internal fun hasDoorOrTrunkStateChanged(
    current: LauncherCarRigState,
    previous: LauncherCarRigState,
): Boolean =
    current.doorFlOpen != previous.doorFlOpen ||
        current.doorFrOpen != previous.doorFrOpen ||
        current.doorRlOpen != previous.doorRlOpen ||
        current.doorRrOpen != previous.doorRrOpen ||
        current.tailgateOpen != previous.tailgateOpen

internal fun resolveCar3dTickDivisor(
    isCameraSwitching: Boolean,
    isInitializing: Boolean,
    isDynamic: Boolean,
    isBodyAnimating: Boolean = false,
): Int = when {
    isCameraSwitching || isInitializing || isBodyAnimating -> CAR_3D_TRANSITION_TICK_DIVISOR
    isDynamic -> CAR_3D_WAKEUP_TICK_DIVISOR
    else -> CAR_3D_STATIC_TICK_DIVISOR
}

internal fun shouldPauseCar3dScene(
    topShadeOpen: Boolean,
    isActiveAppFullscreen: Boolean,
    hiddenForExternalApp: Boolean,
    surfaceCovered: Boolean,
    isAvmActive: Boolean,
    carHidden: Boolean,
    isPaintChangeRecent: Boolean,
    isParkEngageRecent: Boolean,
    pauseRender: Boolean = false,
    neverFreezeRender: Boolean = false,
): Boolean {
    if (isAvmActive && !isPaintChangeRecent && !isParkEngageRecent) return true
    if (neverFreezeRender) return false
    val isHiddenByExternalApp = isActiveAppFullscreen || hiddenForExternalApp || surfaceCovered
    return pauseRender ||
        topShadeOpen ||
        isHiddenByExternalApp ||
        (carHidden && !isPaintChangeRecent && !isParkEngageRecent)
}

internal fun shouldWatchdogResumeDesyncedScene(
    hostStarted: Boolean,
    sceneResumed: Boolean,
    shouldPause: Boolean,
    neverFreezeRender: Boolean = false,
): Boolean = (hostStarted || neverFreezeRender) && !sceneResumed && !shouldPause

internal fun shouldPauseAdasSceneOnHostEvent(
    event: Lifecycle.Event,
    neverPauseOnHostStop: Boolean,
): Boolean = !neverPauseOnHostStop && event == Lifecycle.Event.ON_STOP

internal fun canResumeAdasSceneForHostState(
    hostState: Lifecycle.State,
    neverPauseOnHostStop: Boolean,
): Boolean {
    if (hostState == Lifecycle.State.DESTROYED) return false
    return neverPauseOnHostStop || hostState.isAtLeast(Lifecycle.State.STARTED)
}

internal data class Car3dMountStartParams(
    val startInTopView: Boolean,
    val initialDriveBlend: Float,
    val pendingTopViewResetConfirm: Boolean,
)

internal fun resolveCar3dMountStartParams(
    currentTransition: Float,
    cameraAnimEnabled: Boolean,
    startupTopViewDone: Boolean,
    inDriveGear: Boolean,
    steerPreview: Boolean,
    isHomeScene: Boolean,
): Car3dMountStartParams {
    val isTopViewByTrigger = cameraAnimEnabled && !startupTopViewDone
    val isTopViewByHomeMount = isHomeScene && cameraAnimEnabled && currentTransition <= 0.02f
    val startInTopView = isTopViewByTrigger || isTopViewByHomeMount
    val initialDriveBlend = if (
        currentTransition <= 0.02f &&
        !startInTopView &&
        (inDriveGear || steerPreview)
    ) {
        1f
    } else {
        0f
    }
    return Car3dMountStartParams(
        startInTopView = startInTopView,
        initialDriveBlend = initialDriveBlend,
        pendingTopViewResetConfirm = isTopViewByHomeMount && startupTopViewDone,
    )
}

internal fun shouldCompleteTopViewHold(
    cameraAnimEnabled: Boolean,
    nowMs: Long,
    renderCompletedTimeMs: Long,
    holdDurationMs: Long = CAR_3D_TOP_VIEW_HOLD_MS,
): Boolean {
    if (!cameraAnimEnabled) return true
    return renderCompletedTimeMs > 0L && (nowMs - renderCompletedTimeMs) >= holdDurationMs
}
// Settings uses the full SceneView bounds; visual size is controlled only here/camera.
private const val SETTINGS_MODEL_SCALE = 0.48f
private const val HOME_MODEL_X = 0f
private const val SETTINGS_MODEL_X = 0.14f
private const val HOME_MODEL_Y = -0.1f
private const val SETTINGS_MODEL_Y = -0.02f
private const val HOME_MODEL_Z = 0f
private const val SETTINGS_MODEL_Z = 0f

private fun quaternionFromAxisAngle(axis: Float3, angleDeg: Float): Quaternion {
    val r = Math.toRadians(angleDeg.toDouble()).toFloat()
    val halfSin = kotlin.math.sin(r * 0.5f)
    val halfCos = kotlin.math.cos(r * 0.5f)
    val len = kotlin.math.sqrt(axis.x * axis.x + axis.y * axis.y + axis.z * axis.z)
    val nx = if (len > 0f) axis.x / len else 0f
    val ny = if (len > 0f) axis.y / len else 0f
    val nz = if (len > 0f) axis.z / len else 0f
    return Quaternion(nx * halfSin, ny * halfSin, nz * halfSin, halfCos)
}

private fun multiplyQuaternions(q1: Quaternion, q2: Quaternion): Quaternion {
    return Quaternion(
        x = q1.w * q2.x + q1.x * q2.w + q1.y * q2.z - q1.z * q2.y,
        y = q1.w * q2.y - q1.x * q2.z + q1.y * q2.w + q1.z * q2.x,
        z = q1.w * q2.z + q1.x * q2.y - q1.y * q2.x + q1.z * q2.w,
        w = q1.w * q2.w - q1.x * q2.x - q1.y * q2.y - q1.z * q2.z,
    )
}

private const val FORWARD_FLIP_PIVOT_Y_LOCAL = 0.80f
private const val FORWARD_FLIP_JUMP_HEIGHT_WORLD = 0.28f

internal data class CarTransitionFlipTransform(
    val quaternion: Quaternion,
    val offsetY: Float = 0f,
    val offsetZ: Float = 0f,
)

internal fun resolveCarTransitionFlipTransform(
    animMode: Int,
    driveBlend: Float,
    baseQuaternion: Quaternion,
    modelScale: Float,
): CarTransitionFlipTransform {
    val clampedBlend = driveBlend.coerceIn(0f, 1f)
    if (animMode == CAR_TRANSITION_ANIM_CLASSIC || clampedBlend <= 0f || clampedBlend >= 1f) {
        return CarTransitionFlipTransform(quaternion = baseQuaternion)
    }
    return when (animMode) {
        CAR_TRANSITION_ANIM_SIDE_FLIP -> {
            val rollAngle = clampedBlend * 360f
            val qRoll = quaternionFromAxisAngle(Float3(0f, 0f, -1f), rollAngle)
            CarTransitionFlipTransform(
                quaternion = multiplyQuaternions(qRoll, baseQuaternion),
            )
        }
        CAR_TRANSITION_ANIM_FORWARD_FLIP -> {
            val pitchAngle = clampedBlend * 360f
            val pitchRad = Math.toRadians(pitchAngle.toDouble()).toFloat()
            val qPitch = quaternionFromAxisAngle(Float3(-1f, 0f, 0f), pitchAngle)
            val pivotY = FORWARD_FLIP_PIVOT_Y_LOCAL * modelScale
            val pivotOffsetY = pivotY * (1f - kotlin.math.cos(pitchRad))
            val pivotOffsetZ = pivotY * kotlin.math.sin(pitchRad)
            val jumpOffsetY = kotlin.math.sin(clampedBlend * kotlin.math.PI).toFloat() *
                FORWARD_FLIP_JUMP_HEIGHT_WORLD
            CarTransitionFlipTransform(
                quaternion = multiplyQuaternions(qPitch, baseQuaternion),
                offsetY = pivotOffsetY + jumpOffsetY,
                offsetZ = pivotOffsetZ,
            )
        }
        else -> CarTransitionFlipTransform(quaternion = baseQuaternion)
    }
}

private const val DRIVE_MODEL_TARGET_Z = -0.21f
private const val DRIVE_AWAY_TOP_EXIT_SCALE_NUMERATOR = 4.8f
private const val DRIVE_AWAY_TOP_EXIT_MARGIN_Z = 1.1f
private const val DRIVE_AWAY_ENTER_CAMERA_MARGIN_Z = 0.15f
private const val DRIVE_AWAY_HALF_LENGTH_LOCAL = 2.35f

internal data class CarDriveAwayFrame(
    val cameraDriveBlend: Float,
    val modelZ: Float,
    val hidden: Boolean,
)

internal fun resolveDriveAwayRoadAlpha(rawProgress: Float): Float {
    val p = rawProgress.coerceIn(0f, 1f)
    return when {
        p <= DRIVE_AWAY_ROAD_FADE_START -> 0f
        p >= DRIVE_AWAY_ROAD_FADE_END -> 1f
        else -> {
            val phase = (p - DRIVE_AWAY_ROAD_FADE_START) /
                (DRIVE_AWAY_ROAD_FADE_END - DRIVE_AWAY_ROAD_FADE_START)
            FastOutSlowInEasing.transform(phase.coerceIn(0f, 1f))
        }
    }
}

internal fun resolveCarDriveAwayFrame(
    rawProgress: Float,
    safeCustomScale: Float,
    safeCustomDriveScale: Float,
): CarDriveAwayFrame {
    val p = rawProgress.coerceIn(0f, 1f)
    val clampedScale = safeCustomScale.coerceAtLeast(CAR_MODEL_SCALE_MIN)
    val clampedDriveScale = safeCustomDriveScale.coerceIn(CAR_MODEL_DRIVE_SCALE_MIN, CAR_MODEL_DRIVE_SCALE_MAX)
    val driveHomeScale = BASE_MODEL_SCALE * clampedDriveScale
    val enterStartZ = DRIVE_CAMERA_POS.z + DRIVE_AWAY_ENTER_CAMERA_MARGIN_Z +
        DRIVE_AWAY_HALF_LENGTH_LOCAL * driveHomeScale
    return when {
        p <= DRIVE_AWAY_EXIT_END -> {
            val phaseP = (p / DRIVE_AWAY_EXIT_END).coerceIn(0f, 1f)
            val eased = FastOutLinearInEasing.transform(phaseP)
            val topExitZ = -(DRIVE_AWAY_TOP_EXIT_SCALE_NUMERATOR / clampedScale + DRIVE_AWAY_TOP_EXIT_MARGIN_Z)
            CarDriveAwayFrame(
                cameraDriveBlend = 0f,
                modelZ = lerp(HOME_MODEL_Z, topExitZ, eased),
                hidden = false,
            )
        }
        p < DRIVE_AWAY_ENTER_START -> {
            CarDriveAwayFrame(
                cameraDriveBlend = 1f,
                modelZ = enterStartZ,
                hidden = true,
            )
        }
        else -> {
            val phaseP = ((p - DRIVE_AWAY_ENTER_START) / (1f - DRIVE_AWAY_ENTER_START)).coerceIn(0f, 1f)
            val eased = LinearOutSlowInEasing.transform(phaseP)
            CarDriveAwayFrame(
                cameraDriveBlend = 1f,
                modelZ = lerp(enterStartZ, DRIVE_MODEL_TARGET_Z, eased),
                hidden = false,
            )
        }
    }
}

/**
 * Plain non-Compose holder for [ThrottledCarSceneView] `onFrame` loop state.
 * Mutating fields here does NOT invalidate Compose snapshot state.
 */
private class FrameLoopState(
    initialTransition: Float,
    initialSteeringDeg: Float,
    initialRigState: LauncherCarRigState,
    initialDriveBlend: Float = 0f,
    initialWasHoldingStartupTopView: Boolean = true,
    var pendingTopViewResetConfirm: Boolean = false,
    var isRestartTopViewHold: Boolean = false,
) {
    var wasCameraSwitching: Boolean = false
    var activePtoDFlipMode: Int = CAR_TRANSITION_ANIM_CLASSIC
    val isFlippingPtoD: Boolean
        get() = activePtoDFlipMode != CAR_TRANSITION_ANIM_CLASSIC
    @Volatile
    var lastFrameNs: Long = 0L
    @Volatile
    var lastResumedElapsedMs: Long = SystemClock.elapsedRealtime()
    var lastAnchorPublishNs: Long = 0L
    var lastXCheckNs: Long = 0L
    var dclLastLogNs: Long = 0L
    var dclLastPosX: Float = 0f
    var dclLastCamX: Float = 0f
    var lastDynamicNs: Long = 0L
    var firstRenderTimeMs: Long = 0L
    var renderCompletedTimeMs: Long = 0L
    var currentDriveBlend: Float = initialDriveBlend
    var lastTargetDriveBlend: Float = initialDriveBlend
    var lastFrameTransition: Float = initialTransition
    var wasHoldingStartupTopView: Boolean = initialWasHoldingStartupTopView
    var preparedFrames: Int = 0
    var renderedScale: Float = BASE_MODEL_SCALE
    var lastSteeringDeg: Float = initialSteeringDeg
    var lastRigState: LauncherCarRigState = initialRigState
}

/** Offline Filament 3D car (Dashing 720) with pivot rig, paint colors and drive camera. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LauncherCar3DModel(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    onDoubleClick: (() -> Unit)? = null,
    onTrunkClick: (() -> Unit)? = null,
    onTrunkLongClick: (() -> Unit)? = null,
    modelRevision: Int = 0,
    paintRevision: Int = 0,
    paintId: String = LauncherCarPaint.defaultId,
    rigState: LauncherCarRigState = LauncherCarRigState(),
    speedKmh: Float = 0f,
    steeringDeg: Float = 0f,
    steerPreview: Boolean = false,
    inDriveGear: Boolean = false,
    showRoad: Boolean = true,
    settingsView: Boolean = false,
    settingsProgress: Float = 1f,
    settingsUserYawDeg: Float = 0f,
    settingsUserScale: Float = 1f,
    settingsOrbit: LauncherSettingsOrbitState? = null,
    onWheelAnchorsChanged: (Map<LauncherWheelCorner, Offset>) -> Unit = {},
    onDoorAnchorsChanged: (Map<LauncherWheelCorner, Offset>) -> Unit = {},
    onPdcRingsChanged: (LauncherPdcRingFrame?) -> Unit = {},
    onHeadlightFrameChanged: (LauncherHeadlightFrame?) -> Unit = {},
    onBodyRigAvailabilityChanged: (Boolean) -> Unit = {},
    onCameraSwitchingChanged: (Boolean) -> Unit = {},
    onModelReadyChanged: (Boolean) -> Unit = {},
    customModelScale: Float = 1f,
    customModelDriveScale: Float = 1f,
    cameraSwitchMode: Int = CAMERA_SWITCH_MODE_DRIVE_AND_PARK,
    projectPdcRings: Boolean = false,
    projectHeadlights: Boolean = false,
    textureSurface: Boolean = true,
    transparentBackground: Boolean = false,
    isAvmActive: Boolean = false,
    carHidden: Boolean = false,
    pauseRender: Boolean = false,
    neverFreezeRender: Boolean = false,
    syncedClock: LauncherSynced30FpsClock? = null,
) {
    val activeSyncedClock = rememberSynced30FpsClock(syncedClock)
    val firstDrawComplete by LauncherHomeActivityHolder.firstDrawFlow.collectAsStateWithLifecycle()
    var filamentReady by remember { mutableStateOf(firstDrawComplete || settingsView) }

    LaunchedEffect(firstDrawComplete, settingsView) {
        if (settingsView || firstDrawComplete) {
            if (!filamentReady) {
                // Defer Filament engine startup and SurfaceView creation until after the initial
                // window draw pass has completed, avoiding WindowManager launch timeout (10s).
                delay(400L)
                filamentReady = true
            }
        }
    }

    Box(modifier = modifier) {
        if (showRoad) {
            LauncherVirtualRoad(
                speedKmh = speedKmh,
                steerAngleDeg = steeringDeg,
                steerPreview = steerPreview,
                inDriveGear = inDriveGear,
                syncedClock = activeSyncedClock,
                modifier = Modifier.fillMaxSize(),
            )
        }
        if (filamentReady) {
            LauncherCarFilamentModel(
                modifier = Modifier.fillMaxSize(),
                onClick = onClick,
                onLongClick = onLongClick,
                onDoubleClick = onDoubleClick,
                onTrunkClick = onTrunkClick,
                onTrunkLongClick = onTrunkLongClick,
                modelRevision = modelRevision,
                paintId = paintId,
                rigState = rigState,
                speedKmh = speedKmh,
                steeringDeg = steeringDeg,
                steerPreview = steerPreview,
                inDriveGear = inDriveGear,
                settingsProgress = settingsProgress,
                settingsUserYawDeg = settingsUserYawDeg,
                settingsUserScale = settingsUserScale,
                customModelScale = customModelScale,
                customModelDriveScale = customModelDriveScale,
                cameraSwitchMode = cameraSwitchMode,
                settingsOrbit = settingsOrbit,
                onWheelAnchorsChanged = onWheelAnchorsChanged,
                onDoorAnchorsChanged = onDoorAnchorsChanged,
                onPdcRingsChanged = onPdcRingsChanged,
                onHeadlightFrameChanged = onHeadlightFrameChanged,
                onBodyRigAvailabilityChanged = onBodyRigAvailabilityChanged,
                onCameraSwitchingChanged = onCameraSwitchingChanged,
                onModelReadyChanged = onModelReadyChanged,
                projectPdcRings = projectPdcRings,
                projectHeadlights = projectHeadlights,
                textureSurface = textureSurface,
                transparentBackground = transparentBackground,
                isAvmActive = isAvmActive,
                carHidden = carHidden,
                pauseRender = pauseRender,
                neverFreezeRender = neverFreezeRender,
                lowPowerPreview = settingsView || settingsProgress > 0.5f,
                syncedClock = activeSyncedClock,
            )
        }
    }
}

@Composable
private fun LauncherCarFilamentModel(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    onDoubleClick: (() -> Unit)? = null,
    onTrunkClick: (() -> Unit)? = null,
    onTrunkLongClick: (() -> Unit)? = null,
    modelRevision: Int,
    paintId: String,
    rigState: LauncherCarRigState,
    speedKmh: Float,
    steeringDeg: Float,
    steerPreview: Boolean,
    inDriveGear: Boolean,
    settingsProgress: Float,
    settingsUserYawDeg: Float,
    settingsUserScale: Float,
    customModelScale: Float = 1f,
    customModelDriveScale: Float = 1f,
    cameraSwitchMode: Int = CAMERA_SWITCH_MODE_DRIVE_AND_PARK,
    settingsOrbit: LauncherSettingsOrbitState?,
    onWheelAnchorsChanged: (Map<LauncherWheelCorner, Offset>) -> Unit,
    onDoorAnchorsChanged: (Map<LauncherWheelCorner, Offset>) -> Unit,
    onPdcRingsChanged: (LauncherPdcRingFrame?) -> Unit,
    onHeadlightFrameChanged: (LauncherHeadlightFrame?) -> Unit,
    onBodyRigAvailabilityChanged: (Boolean) -> Unit,
    onCameraSwitchingChanged: (Boolean) -> Unit = {},
    onModelReadyChanged: (Boolean) -> Unit = {},
    projectPdcRings: Boolean,
    projectHeadlights: Boolean,
    textureSurface: Boolean = true,
    transparentBackground: Boolean = false,
    isAvmActive: Boolean = false,
    carHidden: Boolean = false,
    pauseRender: Boolean = false,
    neverFreezeRender: Boolean = false,
    lowPowerPreview: Boolean = false,
    syncedClock: LauncherSynced30FpsClock,
) {
    val contentKey = modelRevision.hashCode()

    Box(modifier = modifier) {
        key(contentKey) {
            LauncherCarFilamentContent(
                modifier = Modifier.fillMaxSize(),
                modelRevision = modelRevision,
                onClick = onClick,
                onLongClick = onLongClick,
                onDoubleClick = onDoubleClick,
                onTrunkClick = onTrunkClick,
                onTrunkLongClick = onTrunkLongClick,
                paintId = paintId,
                rigState = rigState,
                speedKmh = speedKmh,
                steeringDeg = steeringDeg,
                steerPreview = steerPreview,
                inDriveGear = inDriveGear,
                settingsProgress = settingsProgress,
                settingsUserYawDeg = settingsUserYawDeg,
                settingsUserScale = settingsUserScale,
                customModelScale = customModelScale,
                customModelDriveScale = customModelDriveScale,
                cameraSwitchMode = cameraSwitchMode,
                settingsOrbit = settingsOrbit,
                onWheelAnchorsChanged = onWheelAnchorsChanged,
                onDoorAnchorsChanged = onDoorAnchorsChanged,
                onPdcRingsChanged = onPdcRingsChanged,
                onHeadlightFrameChanged = onHeadlightFrameChanged,
                onBodyRigAvailabilityChanged = onBodyRigAvailabilityChanged,
                onCameraSwitchingChanged = onCameraSwitchingChanged,
                onModelReadyChanged = onModelReadyChanged,
                projectPdcRings = projectPdcRings,
                projectHeadlights = projectHeadlights,
                textureSurface = textureSurface,
                transparentBackground = transparentBackground,
                isAvmActive = isAvmActive,
                carHidden = carHidden,
                pauseRender = pauseRender,
                neverFreezeRender = neverFreezeRender,
                lowPowerPreview = lowPowerPreview,
                syncedClock = syncedClock,
            )
        }
    }
}

@Composable
private fun LauncherCarFilamentContent(
    modifier: Modifier = Modifier,
    modelRevision: Int = 0,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    onDoubleClick: (() -> Unit)? = null,
    onTrunkClick: (() -> Unit)? = null,
    onTrunkLongClick: (() -> Unit)? = null,
    paintId: String,
    rigState: LauncherCarRigState,
    speedKmh: Float,
    steeringDeg: Float,
    steerPreview: Boolean,
    inDriveGear: Boolean,
    settingsProgress: Float,
    settingsUserYawDeg: Float,
    settingsUserScale: Float,
    customModelScale: Float = 1f,
    customModelDriveScale: Float = 1f,
    cameraSwitchMode: Int = CAMERA_SWITCH_MODE_DRIVE_AND_PARK,
    settingsOrbit: LauncherSettingsOrbitState?,
    onWheelAnchorsChanged: (Map<LauncherWheelCorner, Offset>) -> Unit,
    onDoorAnchorsChanged: (Map<LauncherWheelCorner, Offset>) -> Unit,
    onPdcRingsChanged: (LauncherPdcRingFrame?) -> Unit,
    onHeadlightFrameChanged: (LauncherHeadlightFrame?) -> Unit,
    onBodyRigAvailabilityChanged: (Boolean) -> Unit,
    onCameraSwitchingChanged: (Boolean) -> Unit = {},
    onModelReadyChanged: (Boolean) -> Unit = {},
    projectPdcRings: Boolean,
    projectHeadlights: Boolean,
    @Suppress("UNUSED_PARAMETER") textureSurface: Boolean = true,
    transparentBackground: Boolean = false,
    isAvmActive: Boolean = false,
    carHidden: Boolean = false,
    pauseRender: Boolean = false,
    neverFreezeRender: Boolean = false,
    lowPowerPreview: Boolean = false,
    syncedClock: LauncherSynced30FpsClock,
) {
    val context = LocalContext.current
    val playSound = rememberPlaySystemClickSound()
    val interactionModifier = if (onClick != null || onLongClick != null || onDoubleClick != null) {
        Modifier.combinedClickable(
            interactionSource = remember { MutableInteractionSource() },
            indication = null,
            onClick = {
                playSound()
                onClick?.invoke()
            },
            onLongClick = onLongClick?.let { lc ->
                {
                    playSound()
                    lc()
                }
            },
            onDoubleClick = onDoubleClick?.let { dc ->
                {
                    playSound()
                    dc()
                }
            },
        )
    } else {
        Modifier
    }
    val engine = rememberEngine()
    val pin3dRenderRevision by LauncherAppConfigStore.experimentalPin3dRenderCpu45RevisionFlow
        .collectAsStateWithLifecycle()
    val pin3dRenderCpu45 = remember(context, pin3dRenderRevision) {
        LauncherAppConfigStore.experimentalPin3dRenderCpu45(context)
    }
    LaunchedEffect(engine, pin3dRenderCpu45) {
        LauncherCpuAffinity.setPin3dRenderToCpu45(pin3dRenderCpu45)
        if (pin3dRenderCpu45) {
            delay(1_000L)
            LauncherCpuAffinity.reapply3dRenderAffinityIfEnabledAsync()
        }
    }
    val modelLoader = rememberModelLoader(engine)
    val cameraNode = rememberCameraNode(engine)
    val modelBuffer by produceState<java.nio.ByteBuffer?>(
        initialValue = LauncherCarModelCache.getCachedBufferOrNull(),
        context,
    ) {
        if (value == null) {
            value = runCatching { LauncherCarModelCache.awaitBuffer(context) }.getOrNull()
        }
    }
    val modelInstance = remember(modelLoader, modelBuffer) {
        val buf = modelBuffer ?: return@remember null
        val fromBuffer = runCatching {
            modelLoader.createModelInstance(buf.duplicate())
        }
        fromBuffer.getOrNull() ?: run {
            LauncherCarRenderTracker.onModelInstanceFallback(
                isHomeScene = !lowPowerPreview,
                error = fromBuffer.exceptionOrNull(),
            )
            modelLoader.createModelInstance(LAUNCHER_CAR_MODEL_ASSET)
        }
    }
    val currentTransition = settingsProgress.coerceIn(0f, 1f)

    val rigStateRef = rememberUpdatedState(
        rigState.copy(speedKmh = speedKmh, steeringDeg = steeringDeg),
    )
    val steeringDegRef = rememberUpdatedState(steeringDeg)
    val customModelScaleRef = rememberUpdatedState(customModelScale)
    val customModelDriveScaleRef = rememberUpdatedState(customModelDriveScale)
    val currentTransitionRef = rememberUpdatedState(currentTransition)
    val settingsUserYawRef = rememberUpdatedState(settingsUserYawDeg)
    val settingsUserScaleRef = rememberUpdatedState(settingsUserScale)
    val settingsOrbitRef = rememberUpdatedState(settingsOrbit)
    val anchorCallbackRef = rememberUpdatedState(onWheelAnchorsChanged)
    val doorAnchorCallbackRef = rememberUpdatedState(onDoorAnchorsChanged)
    val pdcRingsCallbackRef = rememberUpdatedState(onPdcRingsChanged)
    val headlightFrameCallbackRef = rememberUpdatedState(onHeadlightFrameChanged)
    val rigAvailabilityCallbackRef = rememberUpdatedState(onBodyRigAvailabilityChanged)
    val projectPdcRef = rememberUpdatedState(projectPdcRings)
    val projectHeadlightsRef = rememberUpdatedState(projectHeadlights)
    val isAvmRef = rememberUpdatedState(isAvmActive)
    val settingsProgressRef = rememberUpdatedState(settingsProgress)
    val cameraSwitchingCallbackRef = rememberUpdatedState(onCameraSwitchingChanged)
    val modelReadyCallbackRef = rememberUpdatedState(onModelReadyChanged)
    val backflipAnimationRevision by LauncherAppConfigStore.backflipAnimationRevisionFlow
        .collectAsStateWithLifecycle()
    val carTransitionAnimMode = remember(context, backflipAnimationRevision) {
        LauncherAppConfigStore.carTransitionAnimationMode(context)
    }
    val carTransitionAnimModeRef = rememberUpdatedState(carTransitionAnimMode)
    val overlayPublishHandler = remember { Handler(Looper.getMainLooper()) }
    val cameraAnimRevision by LauncherAppConfigStore.cameraAnimationRevisionFlow.collectAsStateWithLifecycle()
    val cameraAnimEnabled = remember(context, cameraAnimRevision) {
        LauncherAppConfigStore.cameraAnimationEnabled(context)
    }
    val cameraAnimEnabledRef = rememberUpdatedState(cameraAnimEnabled)
    val startupTopViewDone by LauncherCar3DModelTrigger.startupTopViewDone.collectAsStateWithLifecycle()
    val mountSession = remember(modelInstance, lowPowerPreview) {
        if (!lowPowerPreview && modelInstance != null) {
            LauncherCarRenderTracker.onHomeContentMounted(
                modelRevision = modelRevision,
                inDriveGear = inDriveGear,
                steerPreview = steerPreview,
            )
        } else {
            null
        }
    }
    if (mountSession != null) {
        DisposableEffect(mountSession) {
            if (LauncherCar3DModelTrigger.startupTopViewDone.value) {
                LauncherCar3DModelTrigger.resetStartupTopView()
            }
            onDispose {
                LauncherCarRenderTracker.onHomeContentDisposed(mountSession.sessionId)
            }
        }
    }
    val startParams = resolveCar3dMountStartParams(
        currentTransition = currentTransition,
        cameraAnimEnabled = cameraAnimEnabled,
        startupTopViewDone = startupTopViewDone,
        inDriveGear = inDriveGear,
        steerPreview = steerPreview,
        isHomeScene = !lowPowerPreview,
    )
    val frameState = remember(modelInstance) {
        FrameLoopState(
            initialTransition = settingsProgress.coerceIn(0f, 1f),
            initialSteeringDeg = steeringDeg,
            initialRigState = rigState,
            initialDriveBlend = startParams.initialDriveBlend,
            initialWasHoldingStartupTopView = startParams.startInTopView,
            pendingTopViewResetConfirm = startParams.pendingTopViewResetConfirm,
            isRestartTopViewHold = mountSession?.isRestart == true,
        )
    }
    var isDriveLayout by remember(modelInstance) { mutableStateOf(startParams.initialDriveBlend >= 0.5f) }
    var isCameraSwitchingState by remember(modelInstance) { mutableStateOf(false) }
    val inDriveGearRef = rememberUpdatedState(inDriveGear || steerPreview)
    val topShadeOpen by LauncherCar3DModelTrigger.topShadeOpen.collectAsStateWithLifecycle()
    val paintChangedEvent by LauncherCar3DModelTrigger.paintChangedEvent.collectAsStateWithLifecycle()
    val settingsOrbitEvent by LauncherCar3DModelTrigger.settingsOrbitEvent.collectAsStateWithLifecycle()
    val parkEngagedEvent by LauncherCar3DModelTrigger.parkEngagedEvent.collectAsStateWithLifecycle(
        minActiveState = Lifecycle.State.CREATED,
    )
    val isActiveAppFullscreen by LauncherActiveAppTracker.isFullscreenFlow.collectAsStateWithLifecycle()
    val hiddenForExternalApp by LauncherWindowState.hiddenForExternalAppFlow.collectAsStateWithLifecycle()
    val surfaceCoveredBy by LauncherCarSurfaceRecovery.coveredByFlow.collectAsStateWithLifecycle(
        minActiveState = Lifecycle.State.CREATED,
    )
    val surfaceCovered = surfaceCoveredBy != null
    val lifecycleOwner = LocalLifecycleOwner.current
    var hostStarted by remember(lifecycleOwner) {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
    }
    var hostStartNonce by remember(lifecycleOwner) {
        mutableIntStateOf(0)
    }

    val customSceneLifecycleOwner = remember(modelInstance, lifecycleOwner) {
        AdasSceneLifecycleOwner(
            hostLifecycle = lifecycleOwner.lifecycle,
            initialNeverPauseOnHostStop = neverFreezeRender,
        )
    }
    SideEffect {
        customSceneLifecycleOwner.neverPauseOnHostStop = neverFreezeRender
    }
    val customSceneLifecycleOwnerRef = rememberUpdatedState(customSceneLifecycleOwner)
    val neverFreezeRenderRef = rememberUpdatedState(neverFreezeRender)
    DisposableEffect(customSceneLifecycleOwner, frameState) {
        val sceneResumeObserver = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                frameState.lastFrameNs = 0L
                frameState.lastDynamicNs = 0L
                frameState.lastResumedElapsedMs = SystemClock.elapsedRealtime()
            }
        }
        customSceneLifecycleOwner.lifecycle.addObserver(sceneResumeObserver)
        onDispose {
            customSceneLifecycleOwner.lifecycle.removeObserver(sceneResumeObserver)
            customSceneLifecycleOwner.destroy()
        }
    }

    var modelReady by remember(modelInstance) { mutableStateOf(false) }
    var renderGeneration by remember(modelInstance) { mutableIntStateOf(0) }
    val modelAlpha by rememberSyncedFloatAsState(
        targetValue = if (modelReady) 1f else 0f,
        durationMillis = 1000,
        easing = FastOutSlowInEasing,
        tickDivisor = 1,
        sharedClock = syncedClock,
        keepFullRate = true,
    )
    LaunchedEffect(modelReady, renderGeneration) {
        if (modelReady) {
            // Model has started rendering. Wait for fade-in (1000ms) to complete so model is fully rendered.
            delay(1000L)
            frameState.renderCompletedTimeMs = SystemClock.uptimeMillis()
            overlayPublishHandler.post {
                modelReadyCallbackRef.value(true)
            }
        } else {
            frameState.renderCompletedTimeMs = 0L
            overlayPublishHandler.post {
                modelReadyCallbackRef.value(false)
            }
        }
    }

    val modelNodeRef = remember(modelInstance) {
        AtomicReference<ModelNode?>(null)
    }
    val paintMaterialsRef = remember { mutableStateOf<List<com.google.android.filament.MaterialInstance>>(emptyList()) }
    // TransformManager is read-only here (wheel anchors); body motion uses authored glTF clips.
    val rigController = remember(modelInstance, engine) {
        modelInstance?.let { LauncherCarRigController.bind(engine, it) }
    }
    val animationController = remember(modelInstance) {
        modelInstance?.let(LauncherCarAnimationController::bind)
    }

    // Camera switching or drive gear blend transition
    val rawTransition = settingsProgress.coerceIn(0f, 1f)
    val transition = if (rawTransition < 0.001f) 0f else rawTransition
    val isStartupTopViewActive = cameraAnimEnabled && !startupTopViewDone
    val targetDriveBlend = if (transition > 0.02f || isStartupTopViewActive) {
        0f
    } else if (inDriveGear || steerPreview) {
        1f
    } else {
        0f
    }
    var lastComposeTransition by remember(modelInstance) { mutableFloatStateOf(transition) }
    val isTransitionChanging = abs(transition - lastComposeTransition) > 0.001f
    LaunchedEffect(transition) {
        lastComposeTransition = transition
    }
    val cameraSwitching = isCameraSwitchingState ||
        abs(frameState.currentDriveBlend - targetDriveBlend) > 0.001f ||
        isTransitionChanging

    val startupUptimeMs = remember { SystemClock.uptimeMillis() }

    // Trigger 3: User orbit interaction
    val orbitInteracting = settingsOrbit?.interacting == true

    // Trigger 4: Initializing / loading
    val isInitializing = !modelReady

    LaunchedEffect(cameraAnimEnabled) {
        if (!cameraAnimEnabled && !LauncherCar3DModelTrigger.startupTopViewDone.value) {
            LauncherCar3DModelTrigger.notifyStartupTopViewDone()
        }
    }

    val shouldPauseSceneNow by rememberUpdatedState {
        val nowMs = SystemClock.uptimeMillis()
        val isPaintChangeRecent = paintChangedEvent > 0L && (nowMs - paintChangedEvent) < 2_000L
        val isParkEngageRecent = parkEngagedEvent > 0L && (nowMs - parkEngagedEvent) < 2_000L
        shouldPauseCar3dScene(
            topShadeOpen = topShadeOpen,
            isActiveAppFullscreen = isActiveAppFullscreen,
            hiddenForExternalApp = hiddenForExternalApp,
            surfaceCovered = surfaceCovered,
            isAvmActive = isAvmActive,
            carHidden = carHidden,
            isPaintChangeRecent = isPaintChangeRecent,
            isParkEngageRecent = isParkEngageRecent,
            pauseRender = pauseRender,
            neverFreezeRender = neverFreezeRender,
        )
    }

    LaunchedEffect(
        customSceneLifecycleOwner,
        hostStarted,
        hostStartNonce,
        isAvmActive,
        carHidden,
        pauseRender,
        neverFreezeRender,
        isActiveAppFullscreen,
        hiddenForExternalApp,
        surfaceCovered,
        topShadeOpen,
        paintChangedEvent,
        parkEngagedEvent,
    ) {
        if (!neverFreezeRender && !hostStarted) {
            customSceneLifecycleOwner.pauseScene()
            return@LaunchedEffect
        }
        val nowMs = SystemClock.uptimeMillis()
        val isPaintChangeRecent = paintChangedEvent > 0L && (nowMs - paintChangedEvent) < 2_000L
        val isParkEngageRecent = parkEngagedEvent > 0L && (nowMs - parkEngagedEvent) < 2_000L

        val shouldPause = shouldPauseCar3dScene(
            topShadeOpen = topShadeOpen,
            isActiveAppFullscreen = isActiveAppFullscreen,
            hiddenForExternalApp = hiddenForExternalApp,
            surfaceCovered = surfaceCovered,
            isAvmActive = isAvmActive,
            carHidden = carHidden,
            isPaintChangeRecent = isPaintChangeRecent,
            isParkEngageRecent = isParkEngageRecent,
            pauseRender = pauseRender,
            neverFreezeRender = neverFreezeRender,
        )

        if (shouldPause) {
            customSceneLifecycleOwner.pauseScene()
        } else {
            customSceneLifecycleOwner.resumeScene()
            if ((isParkEngageRecent || isPaintChangeRecent) && (isAvmActive || (!neverFreezeRender && carHidden))) {
                // Keep rendering active for the remaining 2s window when shifted to P or paint changed, then pause
                val parkRem = if (isParkEngageRecent) (2_000L - (nowMs - parkEngagedEvent)).coerceAtLeast(0L) else 0L
                val paintRem = if (isPaintChangeRecent) (2_000L - (nowMs - paintChangedEvent)).coerceAtLeast(0L) else 0L
                val remaining = maxOf(parkRem, paintRem)
                if (remaining > 0L) delay(remaining)
                customSceneLifecycleOwner.pauseScene()
            }
            // Otherwise stay resumed: onFrame automatically drops to CAR_3D_STATIC_TICK_DIVISOR (~1 FPS)
            // after DYNAMIC_GRACE_PERIOD_NS without freezing the visible 3D scene.
        }
    }

    DisposableEffect(lifecycleOwner, lowPowerPreview) {
        var wasHostPaused = false
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> {
                    hostStarted = false
                }
                Lifecycle.Event.ON_PAUSE -> {
                    if (!lowPowerPreview) {
                        wasHostPaused = true
                        LauncherCarSurfaceRecovery.onHomePaused()
                    }
                }
                Lifecycle.Event.ON_START -> {
                    hostStarted = true
                    hostStartNonce++
                    if (!shouldPauseSceneNow()) {
                        customSceneLifecycleOwnerRef.value.resumeScene()
                    }
                }
                Lifecycle.Event.ON_RESUME -> {
                    hostStarted = true
                    hostStartNonce++
                    if (!shouldPauseSceneNow()) {
                        customSceneLifecycleOwnerRef.value.resumeScene()
                    }
                    if (!lowPowerPreview) {
                        LauncherCarSurfaceRecovery.onHomeResumed()
                        if (wasHostPaused) {
                            wasHostPaused = false
                            LauncherCar3DModelTrigger.notifyWindowReturned()
                        }
                    }
                }
                else -> Unit
            }
        }
        hostStarted = lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            overlayPublishHandler.removeCallbacksAndMessages(null)
        }
    }

    if (!lowPowerPreview) {
        LaunchedEffect(modelInstance != null, customSceneLifecycleOwner) {
            if (modelInstance == null) return@LaunchedEffect
            frameState.lastFrameNs = 0L
            frameState.lastResumedElapsedMs = SystemClock.elapsedRealtime()
            while (isActive) {
                delay(1_000L)
                val hostIsStarted = lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
                val neverFreeze = neverFreezeRenderRef.value
                val resumed = customSceneLifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
                if (!resumed) {
                    if (shouldWatchdogResumeDesyncedScene(
                            hostStarted = hostIsStarted,
                            sceneResumed = false,
                            shouldPause = shouldPauseSceneNow(),
                            neverFreezeRender = neverFreeze,
                        )
                    ) {
                        DclLogRecorder.log(
                            "ModelRender",
                            "Watchdog: scene stuck in ${customSceneLifecycleOwner.lifecycle.currentState} while host is ${lifecycleOwner.lifecycle.currentState} (neverFreeze=$neverFreeze) and shouldPause=false -> resuming scene",
                        )
                        customSceneLifecycleOwner.resumeScene()
                    }
                    continue
                }
                if (!hostIsStarted) continue
                if (LauncherCarSurfaceRecovery.isCovered()) continue
                val last = frameState.lastFrameNs
                if (last == 0L) {
                    val neverStartedTimeoutMs = resolveCar3dNeverStartedStallTimeoutMs(modelReady)
                    val deltaMs = SystemClock.elapsedRealtime() - frameState.lastResumedElapsedMs
                    if (deltaMs > neverStartedTimeoutMs) {
                        LauncherCarSurfaceRecovery.onFramesStalled(
                            neverStarted = true,
                            stallDurationMs = deltaMs,
                            diagnostics = "modelReady=$modelReady ime=${LauncherNavAccessibilityService.isImeVisible()} " +
                                "host=${lifecycleOwner.lifecycle.currentState} " +
                                "scene=${customSceneLifecycleOwner.lifecycle.currentState}",
                        )
                    }
                } else {
                    val deltaNs = System.nanoTime() - last
                    if (deltaNs > CAR_3D_FRAME_STALL_TIMEOUT_NS) {
                        LauncherCarSurfaceRecovery.onFramesStalled(
                            stallDurationMs = deltaNs / 1_000_000L,
                            diagnostics = "modelReady=$modelReady ime=${LauncherNavAccessibilityService.isImeVisible()} " +
                                "host=${lifecycleOwner.lifecycle.currentState} " +
                                "scene=${customSceneLifecycleOwner.lifecycle.currentState}",
                        )
                    }
                }
            }
        }
    }

    LaunchedEffect(rigController, animationController) {
        val requiredBodyNodes = setOf(
            LauncherCarRigController.DOOR_FL,
            LauncherCarRigController.DOOR_FR,
            LauncherCarRigController.DOOR_RL,
            LauncherCarRigController.DOOR_RR,
            LauncherCarRigController.TAILGATE,
        )
        rigAvailabilityCallbackRef.value(
            animationController != null &&
                rigController != null &&
                rigController.missingNodes.none(requiredBodyNodes::contains),
        )
    }

    LaunchedEffect(modelInstance, paintId) {
        val instance = modelInstance ?: return@LaunchedEffect
        val materials = LauncherCarPaint.bindMaterials(instance)
        paintMaterialsRef.value = materials
        LauncherCarPaint.apply(materials, paintId)
    }

    DisposableEffect(Unit) {
        onDispose {
            cameraSwitchingCallbackRef.value(false)
            modelReadyCallbackRef.value(false)
        }
    }

    var wakeupNonce by remember(modelInstance) { mutableIntStateOf(0) }
    val composeBodyAnimating = hasDoorOrTrunkStateChanged(rigState, frameState.lastRigState) ||
        (animationController?.isAnimating == true)
    val composeDesiredTickDivisor = resolveCar3dTickDivisor(
        isCameraSwitching = cameraSwitching || orbitInteracting,
        isInitializing = isInitializing,
        isDynamic = true,
        isBodyAnimating = composeBodyAnimating,
    )
    LaunchedEffect(
        rigState,
        targetDriveBlend,
        cameraSwitching,
        orbitInteracting,
        isInitializing,
        paintId,
        customModelScale,
        customModelDriveScale,
        paintChangedEvent,
        settingsOrbitEvent,
        parkEngagedEvent,
        startupTopViewDone,
        pauseRender,
        neverFreezeRender,
    ) {
        wakeupNonce++
    }

    Box(modifier = modifier) {
        if (modelInstance != null) {
            val initialTransition = settingsProgress.coerceIn(0f, 1f)
            val safeCustomScale = customModelScale.coerceIn(CAR_MODEL_SCALE_MIN, CAR_MODEL_SCALE_MAX)
            val safeCustomDriveScale = customModelDriveScale.coerceIn(CAR_MODEL_DRIVE_SCALE_MIN, CAR_MODEL_DRIVE_SCALE_MAX)
            val initialDriveBlend = if (cameraAnimEnabled) {
                FastOutSlowInEasing.transform(frameState.currentDriveBlend.coerceIn(0f, 1f))
            } else {
                frameState.currentDriveBlend.coerceIn(0f, 1f)
            }
            val initialDriveScale = lerp(1f, safeCustomDriveScale, initialDriveBlend)
            val initialHomeScale = BASE_MODEL_SCALE * initialDriveScale
            val initialSettingsScale = SETTINGS_MODEL_SCALE * safeCustomScale
            val initialBaseScale = lerp(initialHomeScale, initialSettingsScale, initialTransition)
            val initialPinchScale = lerp(
                1f,
                settingsUserScale.coerceIn(
                    SETTINGS_USER_SCALE_MIN,
                    SETTINGS_USER_SCALE_MAX,
                ),
                initialTransition,
            )
            val initialTargetScale = initialBaseScale * initialPinchScale
            val initialTargetDriveModelX = 0f
            val initialDriveModelX = lerp(HOME_MODEL_X, initialTargetDriveModelX, initialDriveBlend)
            val initialDriveModelZ = lerp(HOME_MODEL_Z, -0.21f, initialDriveBlend)

            ThrottledCarSceneView(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = modelAlpha }
                    .pointerInteropFilter { false },
                lifecycle = customSceneLifecycleOwner.lifecycle,
                syncedClock = syncedClock,
                desiredTickDivisor = composeDesiredTickDivisor,
                wakeupNonce = wakeupNonce,
                keepRunningWhenStopped = neverFreezeRender,
                engine = engine,
                modelLoader = modelLoader,
                cameraNode = cameraNode,
                modelInstance = modelInstance,
                isOpaque = lowPowerPreview && !transparentBackground,
                isHomeScene = !lowPowerPreview,
                onSurfaceRecreated = if (mountSession != null) {
                    {
                        LauncherCarRenderTracker.onHomeSurfaceRecreated(
                            sessionId = mountSession.sessionId,
                            reason = "native_window_recreated",
                        )
                        LauncherCar3DModelTrigger.resetStartupTopView()
                        frameState.isRestartTopViewHold = true
                        frameState.preparedFrames = 0
                        frameState.currentDriveBlend = 0f
                        frameState.lastTargetDriveBlend = 0f
                        frameState.firstRenderTimeMs = 0L
                        frameState.renderCompletedTimeMs = 0L
                        frameState.wasHoldingStartupTopView = cameraAnimEnabledRef.value
                        frameState.activePtoDFlipMode = CAR_TRANSITION_ANIM_CLASSIC
                        frameState.pendingTopViewResetConfirm = false
                        modelNodeRef.get()?.isVisible = false
                        modelReady = false
                        renderGeneration++
                        isDriveLayout = false
                    }
                } else {
                    null
                },
                initialScale = Scale(if (initialTransition >= 0.99f) 0.001f else initialTargetScale),
                initialPosition = Position(
                    x = lerp(initialDriveModelX, SETTINGS_MODEL_X, initialTransition),
                    y = lerp(HOME_MODEL_Y, SETTINGS_MODEL_Y, initialTransition),
                    z = lerp(initialDriveModelZ, SETTINGS_MODEL_Z, initialTransition),
                ),
                initialRotation = Rotation(
                    y = lerp(
                        MODEL_YAW_DEG,
                        SETTINGS_YAW_DEG + settingsUserYawDeg,
                        initialTransition,
                    ),
                ),
                onModelNodeCreated = { createdNode ->
                    createdNode.isVisible = false
                    modelNodeRef.set(createdNode)
                    animationController?.resetToRestPose()
                },
                onFrame = { frameNs ->
                    var nextTickDivisor = if (!modelReady) {
                        CAR_3D_TRANSITION_TICK_DIVISOR
                    } else {
                        CAR_3D_WAKEUP_TICK_DIVISOR
                    }
                    runCatching {
                        val nowMs = SystemClock.uptimeMillis()
                        val paintChangedEventMs = LauncherCar3DModelTrigger.paintChangedEvent.value
                        val isPaintChangeRecent = (nowMs - paintChangedEventMs) < 2000L

                        if (frameState.lastDynamicNs == 0L) {
                            frameState.lastDynamicNs = frameNs
                        }

                        val currentRigState = rigStateRef.value
                        val currentSteering = steeringDegRef.value
                        val orbit = settingsOrbitRef.value
                        val rawTransition = settingsProgressRef.value.coerceIn(0f, 1f)
                        val transition = if (rawTransition < 0.001f) 0f else rawTransition

                        val topViewDoneNow = LauncherCar3DModelTrigger.startupTopViewDone.value
                        if (!topViewDoneNow) {
                            frameState.pendingTopViewResetConfirm = false
                        }
                        val isHoldingStartupTopView = cameraAnimEnabledRef.value &&
                            (!topViewDoneNow || frameState.pendingTopViewResetConfirm)
                        val exitedStartupTopView = frameState.wasHoldingStartupTopView && !isHoldingStartupTopView
                        frameState.wasHoldingStartupTopView = isHoldingStartupTopView

                        val targetDriveBlend = if (transition > 0.02f || isHoldingStartupTopView) {
                            0f
                        } else if (inDriveGearRef.value) {
                            1f
                        } else {
                            0f
                        }

                        // Trigger 1: Opening or closing any door, sunroof, or tailgate/trunk
                        val prevRig = frameState.lastRigState
                        val doorOrTrunkStateChanged = hasDoorOrTrunkStateChanged(currentRigState, prevRig)
                        val bodyStateChanged = doorOrTrunkStateChanged ||
                            (currentRigState.sunroofOpen != prevRig.sunroofOpen)

                        // Trigger 2: Camera view switching or settings transition/orbiting
                        val isOrbitActive = (orbit?.interacting == true) ||
                            (orbit != null && abs(orbit.yawVelocityDegPerSec) > 0.1f)
                        val transitionMoving = abs(transition - frameState.lastFrameTransition) > 0.001f
                        val isCameraSwitching = abs(frameState.currentDriveBlend - targetDriveBlend) > 0.001f ||
                            transitionMoving ||
                            isOrbitActive ||
                            frameState.isFlippingPtoD
                        frameState.lastFrameTransition = transition

                        val transitionJustStarted = !frameState.wasCameraSwitching && isCameraSwitching
                        if (transitionJustStarted) {
                            frameState.wasCameraSwitching = true
                            overlayPublishHandler.post {
                                isCameraSwitchingState = true
                                cameraSwitchingCallbackRef.value(true)
                            }
                        }

                        // Trigger 3: Initial frames before model is ready
                        val isInitializing = !modelReady

                        val settingsOrbitEventMs = LauncherCar3DModelTrigger.settingsOrbitEvent.value
                        val isOrbitRecentFrame = (nowMs - settingsOrbitEventMs) < 2000L
                        val parkEngagedEventMs = LauncherCar3DModelTrigger.parkEngagedEvent.value
                        val isParkEngageRecentFrame = (nowMs - parkEngagedEventMs) < 2000L
                        val isActionRecent = isPaintChangeRecent ||
                            isOrbitRecentFrame ||
                            isParkEngageRecentFrame

                        val isStartupRecent = (nowMs - startupUptimeMs) < 5000L

                        if (bodyStateChanged || isCameraSwitching || isInitializing || isActionRecent || isStartupRecent || isHoldingStartupTopView) {
                            frameState.lastDynamicNs = frameNs
                        }

                        val isDynamic = (frameNs - frameState.lastDynamicNs) < DYNAMIC_GRACE_PERIOD_NS

                        val dt = if (frameState.lastFrameNs == 0L) {
                            0.033f
                        } else {
                            ((frameNs - frameState.lastFrameNs) / 1_000_000_000f).coerceIn(0f, 0.1f)
                        }

                        if (!cameraAnimEnabledRef.value) {
                            if (targetDriveBlend != frameState.lastTargetDriveBlend) {
                                frameState.lastTargetDriveBlend = targetDriveBlend
                                frameState.currentDriveBlend = targetDriveBlend
                                modelReady = false
                                frameState.preparedFrames = 0
                            }
                            if (frameState.preparedFrames <= 1) {
                                frameState.currentDriveBlend = targetDriveBlend
                            }
                        } else {
                            val configuredAnimMode = carTransitionAnimModeRef.value
                            if (configuredAnimMode != CAR_TRANSITION_ANIM_CLASSIC &&
                                !exitedStartupTopView &&
                                !isHoldingStartupTopView &&
                                frameState.lastTargetDriveBlend == 0f &&
                                targetDriveBlend == 1f &&
                                transition <= 0.02f
                            ) {
                                frameState.activePtoDFlipMode = configuredAnimMode
                            }
                            frameState.lastTargetDriveBlend = targetDriveBlend
                            if (frameState.currentDriveBlend < targetDriveBlend) {
                                val transitionDurationSec =
                                    resolveCar3dPtoDTransitionDurationMs(frameState.activePtoDFlipMode) / 1000f
                                frameState.currentDriveBlend =
                                    (frameState.currentDriveBlend + dt / transitionDurationSec)
                                        .coerceAtMost(targetDriveBlend)
                            } else if (frameState.currentDriveBlend > targetDriveBlend) {
                                frameState.currentDriveBlend =
                                    (frameState.currentDriveBlend - dt / CAR_3D_VIEW_TRANSITION_DURATION_SEC)
                                        .coerceAtLeast(targetDriveBlend)
                            }
                            if (abs(frameState.currentDriveBlend - targetDriveBlend) < 0.001f) {
                                frameState.currentDriveBlend = targetDriveBlend
                                frameState.activePtoDFlipMode = CAR_TRANSITION_ANIM_CLASSIC
                            }
                        }
                        if (targetDriveBlend != 1f || transition > 0.02f) {
                            frameState.activePtoDFlipMode = CAR_TRANSITION_ANIM_CLASSIC
                        }

                        val nextDriveLayout = frameState.currentDriveBlend >= 0.5f
                        if (isDriveLayout != nextDriveLayout) {
                            isDriveLayout = nextDriveLayout
                        }

                        frameState.lastSteeringDeg = currentSteering
                        frameState.lastRigState = currentRigState
                        val node = modelNodeRef.get() ?: return@runCatching
                        frameState.lastFrameNs = frameNs
                        if (!lowPowerPreview) {
                            LauncherCarSurfaceRecovery.onFrameObserved()
                            mountSession?.let { LauncherCarRenderTracker.onHomeFrameObserved(it.sessionId) }
                        }

                        val safeCustomDriveScale = customModelDriveScaleRef.value.coerceIn(CAR_MODEL_DRIVE_SCALE_MIN, CAR_MODEL_DRIVE_SCALE_MAX)
                        val safeCustomScale = customModelScaleRef.value.coerceIn(CAR_MODEL_SCALE_MIN, CAR_MODEL_SCALE_MAX)
                        val isDriveAwayActive = frameState.activePtoDFlipMode == CAR_TRANSITION_ANIM_DRIVE_AWAY &&
                            transition <= 0.02f
                        val driveAwayFrame = if (isDriveAwayActive) {
                            resolveCarDriveAwayFrame(
                                rawProgress = frameState.currentDriveBlend,
                                safeCustomScale = safeCustomScale,
                                safeCustomDriveScale = safeCustomDriveScale,
                            )
                        } else {
                            null
                        }
                        val driveBlend = when {
                            driveAwayFrame != null -> driveAwayFrame.cameraDriveBlend
                            cameraAnimEnabledRef.value -> FastOutSlowInEasing.transform(frameState.currentDriveBlend.coerceIn(0f, 1f))
                            else -> frameState.currentDriveBlend.coerceIn(0f, 1f)
                        }
                        val driveScale = lerp(1f, safeCustomDriveScale, driveBlend)

                        val topCamPos = Float3(
                            TOP_CAMERA_POS.x,
                            TOP_CAMERA_POS.y / safeCustomScale,
                            TOP_CAMERA_POS.z / safeCustomScale,
                        )

                        // Continuous camera morph: top/drive ↔ settings (no body yaw while driving).
                        val drivePos = Float3(
                            lerp(topCamPos.x, DRIVE_CAMERA_POS.x, driveBlend),
                            lerp(topCamPos.y, DRIVE_CAMERA_POS.y, driveBlend),
                            lerp(topCamPos.z, DRIVE_CAMERA_POS.z, driveBlend),
                        )
                        val driveTargetPos = Float3(
                            lerp(TOP_CAMERA_TARGET.x, DRIVE_CAMERA_TARGET.x, driveBlend),
                            lerp(TOP_CAMERA_TARGET.y, DRIVE_CAMERA_TARGET.y, driveBlend),
                            lerp(TOP_CAMERA_TARGET.z, DRIVE_CAMERA_TARGET.z, driveBlend),
                        )
                        cameraNode.worldPosition = Position(
                            lerp(drivePos.x, SETTINGS_CAMERA_POS.x, transition),
                            lerp(drivePos.y, SETTINGS_CAMERA_POS.y, transition),
                            lerp(drivePos.z, SETTINGS_CAMERA_POS.z, transition),
                        )
                        val cameraTarget = Position(
                            lerp(driveTargetPos.x, SETTINGS_CAMERA_TARGET.x, transition),
                            lerp(driveTargetPos.y, SETTINGS_CAMERA_TARGET.y, transition),
                            lerp(driveTargetPos.z, SETTINGS_CAMERA_TARGET.z, transition),
                        )
                        cameraNode.lookAt(cameraTarget)
                        orbit?.tickFling(dt)
                        val userYaw = orbit?.yawDeg ?: settingsUserYawRef.value
                        val userScale = orbit?.scale ?: settingsUserScaleRef.value
                        val modelYaw = lerp(
                            MODEL_YAW_DEG,
                            SETTINGS_YAW_DEG + userYaw,
                            transition,
                        )

                        val homeScale = BASE_MODEL_SCALE * driveScale
                        val qBase = quaternionFromAxisAngle(Float3(0f, 1f, 0f), modelYaw)
                        val flipTransform = resolveCarTransitionFlipTransform(
                            animMode = frameState.activePtoDFlipMode,
                            driveBlend = driveBlend,
                            baseQuaternion = qBase,
                            modelScale = homeScale,
                        )
                        node.quaternion = flipTransform.quaternion
                        val targetDriveModelX = 0f
                        val driveModelX = lerp(HOME_MODEL_X, targetDriveModelX, driveBlend)
                        val driveModelY = HOME_MODEL_Y + flipTransform.offsetY
                        val driveModelZ = driveAwayFrame?.modelZ
                            ?: (lerp(HOME_MODEL_Z, DRIVE_MODEL_TARGET_Z, driveBlend) + flipTransform.offsetZ)
                        node.position = Position(
                            x = lerp(driveModelX, SETTINGS_MODEL_X, transition),
                            y = lerp(driveModelY, SETTINGS_MODEL_Y, transition),
                            z = lerp(driveModelZ, SETTINGS_MODEL_Z, transition),
                        )

                        // Centering watchdog: runs once per second (1_000_000_000 ns) when settings are closed
                        if (frameNs - frameState.lastXCheckNs >= 1_000_000_000L) {
                            frameState.lastXCheckNs = frameNs
                            if (transition < 0.001f) {
                                val expectedX = lerp(HOME_MODEL_X, targetDriveModelX, driveBlend)
                                var watchdogReset = false
                                if (abs(node.position.x - expectedX) > 0.005f) {
                                    DclLogRecorder.log("Watchdog", "Model X shifted to ${node.position.x}, resetting to $expectedX")
                                    node.position = Position(expectedX, node.position.y, node.position.z)
                                    watchdogReset = true
                                }
                                if (abs(cameraNode.worldPosition.x) > 0.005f) {
                                    DclLogRecorder.log("Watchdog", "Camera X shifted to ${cameraNode.worldPosition.x}, resetting to 0")
                                    cameraNode.worldPosition = Position(0f, cameraNode.worldPosition.y, cameraNode.worldPosition.z)
                                    watchdogReset = true
                                }
                                if (watchdogReset) {
                                    val vp = cameraNode.viewport
                                    val contentRootPos = node.parent?.position
                                    DclLogRecorder.logModelRender(
                                        transition = transition,
                                        driveBlend = driveBlend,
                                        modelX = node.position.x,
                                        modelY = node.position.y,
                                        modelZ = node.position.z,
                                        modelYaw = modelYaw,
                                        modelScale = frameState.renderedScale,
                                        cameraX = cameraNode.worldPosition.x,
                                        cameraY = cameraNode.worldPosition.y,
                                        cameraZ = cameraNode.worldPosition.z,
                                        targetX = cameraTarget.x,
                                        targetY = cameraTarget.y,
                                        targetZ = cameraTarget.z,
                                        viewportW = vp?.width ?: 0,
                                        viewportH = vp?.height ?: 0,
                                        customModelScale = safeCustomScale,
                                        userYaw = userYaw,
                                        userScale = userScale,
                                        isAvmActive = isAvmRef.value,
                                        watchdogTriggered = true,
                                        customModelDriveScale = safeCustomDriveScale,
                                        contentRootX = contentRootPos?.x ?: Float.NaN,
                                        contentRootY = contentRootPos?.y ?: Float.NaN,
                                        contentRootZ = contentRootPos?.z ?: Float.NaN,
                                    )
                                }
                            }
                        }

                        val viewport = cameraNode.viewport
                        val widthPx = viewport?.width ?: 0
                        val heightPx = viewport?.height ?: 0

                        val settingsScale = SETTINGS_MODEL_SCALE * safeCustomScale
                        val baseScale = lerp(homeScale, settingsScale, transition)
                        val pinchScale = lerp(
                            1f,
                            userScale.coerceIn(
                                SETTINGS_USER_SCALE_MIN,
                                SETTINGS_USER_SCALE_MAX,
                            ),
                            transition,
                        )
                        val targetScale = baseScale * pinchScale
                        if (!modelReady) {
                            frameState.renderedScale = targetScale
                            node.scale = Scale(frameState.renderedScale)
                            node.isVisible = false
                            frameState.preparedFrames++
                            val materialsReady = paintMaterialsRef.value.isNotEmpty() || frameState.preparedFrames >= 30
                            val animatorReady = animationController == null || animationController.isSettled || frameState.preparedFrames >= 20
                            if (frameState.preparedFrames >= PREPARED_FRAMES_WARMUP && materialsReady && animatorReady && widthPx > 0 && heightPx > 0) {
                                modelReady = true
                                node.isVisible = true
                                mountSession?.let { LauncherCarRenderTracker.onHomeModelReady(it.sessionId) }
                            }
                        } else {
                            val driveAwayHidden = driveAwayFrame?.hidden == true
                            node.isVisible = !driveAwayHidden
                            if (driveAwayHidden || abs(targetScale - frameState.renderedScale) < 0.0015f) {
                                frameState.renderedScale = targetScale
                            } else {
                                val scaleResponse = 1f - exp(-dt * 12f)
                                frameState.renderedScale += (targetScale - frameState.renderedScale) * scaleResponse
                            }
                            node.scale = Scale(frameState.renderedScale)
                        }

                        if (!lowPowerPreview && modelReady && widthPx > 0 && heightPx > 0) {
                            if (frameState.firstRenderTimeMs == 0L) {
                                frameState.firstRenderTimeMs = nowMs
                                DclLogRecorder.log("ModelRender", "First 3D model frame rendered in top view at nowMs=$nowMs")
                            }
                            if (!LauncherCar3DModelTrigger.startupTopViewDone.value && !frameState.pendingTopViewResetConfirm) {
                                if (shouldCompleteTopViewHold(
                                        cameraAnimEnabled = cameraAnimEnabledRef.value,
                                        nowMs = nowMs,
                                        renderCompletedTimeMs = frameState.renderCompletedTimeMs,
                                    )
                                ) {
                                    if (frameState.isRestartTopViewHold) {
                                        DclLogRecorder.log(
                                            "ModelRender",
                                            "Post-restart top view hold ${CAR_3D_TOP_VIEW_HOLD_MS}ms after render completion finished, transitioning view",
                                        )
                                        LauncherCarRenderTracker.onPostRestartTopViewCompleted(
                                            sessionId = mountSession?.sessionId ?: 0,
                                            holdAfterRenderMs = CAR_3D_TOP_VIEW_HOLD_MS,
                                        )
                                        frameState.isRestartTopViewHold = false
                                    } else {
                                        DclLogRecorder.log(
                                            "ModelRender",
                                            "Startup top view hold ${CAR_3D_TOP_VIEW_HOLD_MS}ms after render completion finished, transitioning view",
                                        )
                                    }
                                    LauncherCar3DModelTrigger.notifyStartupTopViewDone()
                                }
                            }
                        }

                        if (DclLogRecorder.isLoggingActive()) {
                            val posChanged = abs(node.position.x - frameState.dclLastPosX) > 0.002f || abs(cameraNode.worldPosition.x - frameState.dclLastCamX) > 0.002f
                            val timeElapsed = (frameNs - frameState.dclLastLogNs) >= 2_000_000_000L
                            if (posChanged || timeElapsed) {
                                frameState.dclLastLogNs = frameNs
                                frameState.dclLastPosX = node.position.x
                                frameState.dclLastCamX = cameraNode.worldPosition.x
                                val contentRootPos = node.parent?.position
                                DclLogRecorder.logModelRender(
                                    transition = transition,
                                    driveBlend = driveBlend,
                                    modelX = node.position.x,
                                    modelY = node.position.y,
                                    modelZ = node.position.z,
                                    modelYaw = modelYaw,
                                    modelScale = frameState.renderedScale,
                                    cameraX = cameraNode.worldPosition.x,
                                    cameraY = cameraNode.worldPosition.y,
                                    cameraZ = cameraNode.worldPosition.z,
                                    targetX = cameraTarget.x,
                                    targetY = cameraTarget.y,
                                    targetZ = cameraTarget.z,
                                    viewportW = widthPx,
                                    viewportH = heightPx,
                                    customModelScale = safeCustomScale,
                                    userYaw = userYaw,
                                    userScale = userScale,
                                    isAvmActive = isAvmRef.value,
                                    watchdogTriggered = false,
                                    customModelDriveScale = safeCustomDriveScale,
                                    contentRootX = contentRootPos?.x ?: Float.NaN,
                                    contentRootY = contentRootPos?.y ?: Float.NaN,
                                    contentRootZ = contentRootPos?.z ?: Float.NaN,
                                )
                            }
                        }

                        val bodyDt = if (doorOrTrunkStateChanged) dt.coerceAtMost(1f / 30f) else dt
                        animationController?.update(rigStateRef.value, bodyDt, modelReady = modelReady)
                        val isStillSwitching = abs(frameState.currentDriveBlend - targetDriveBlend) > 0.001f ||
                            transitionMoving ||
                            isOrbitActive ||
                            frameState.isFlippingPtoD
                        val transitionJustFinished = frameState.wasCameraSwitching && !isStillSwitching
                        frameState.wasCameraSwitching = isStillSwitching

                        if (transitionJustFinished) {
                            overlayPublishHandler.post {
                                isCameraSwitchingState = false
                                cameraSwitchingCallbackRef.value(false)
                            }
                        }

                        val isScaleAnimating = abs(targetScale - frameState.renderedScale) >= 0.0015f
                        val isBodyAnimatingNow = animationController?.isAnimating == true
                        nextTickDivisor = resolveCar3dTickDivisor(
                            isCameraSwitching = isStillSwitching,
                            isInitializing = !modelReady,
                            isDynamic = isDynamic || isScaleAnimating,
                            isBodyAnimating = isBodyAnimatingNow,
                        )

                        val publishNs = 1_000_000_000L // 1 second interval
                        if (!isStillSwitching && (transitionJustFinished || frameState.lastAnchorPublishNs == 0L || frameNs - frameState.lastAnchorPublishNs >= publishNs)) {
                            frameState.lastAnchorPublishNs = frameNs
                            val wheels = runCatching {
                                rigController?.projectWheelAnchors(
                                    cameraNode = cameraNode,
                                    viewportWidthPx = widthPx,
                                    viewportHeightPx = heightPx,
                                )
                            }.getOrNull()
                            val doors = runCatching {
                                rigController?.projectDoorAnchors(
                                    cameraNode = cameraNode,
                                    viewportWidthPx = widthPx,
                                    viewportHeightPx = heightPx,
                                )
                            }.getOrNull()
                            val pdc = if (projectPdcRef.value) {
                                runCatching {
                                    rigController?.projectPdcRings(
                                        cameraNode = cameraNode,
                                        viewportWidthPx = widthPx,
                                        viewportHeightPx = heightPx,
                                        driveBlend = driveBlend,
                                    )
                                }.getOrNull()
                            } else {
                                null
                            }
                            val headlights = if (projectHeadlightsRef.value && currentTransitionRef.value < 0.5f) {
                                runCatching {
                                    rigController?.projectHeadlightBeams(
                                        cameraNode = cameraNode,
                                        viewportWidthPx = widthPx,
                                        viewportHeightPx = heightPx,
                                        driveBlend = driveBlend,
                                    )
                                }.getOrNull()
                            } else {
                                null
                            }
                            overlayPublishHandler.post {
                                anchorCallbackRef.value(wheels.orEmpty())
                                doorAnchorCallbackRef.value(doors.orEmpty())
                                pdcRingsCallbackRef.value(pdc)
                                headlightFrameCallbackRef.value(headlights)
                            }
                        }
                    }.onFailure { err ->
                        LauncherCarRenderTracker.onFrameError(
                            sessionId = mountSession?.sessionId ?: 0,
                            isHomeScene = !lowPowerPreview,
                            error = err,
                        )
                    }
                    nextTickDivisor
                },
            )
        }
        if (onClick != null || onLongClick != null || onDoubleClick != null) {
            val tapDriveBlend = if (isDriveLayout) 1f else 0f
            val tapWidth = lerp(180.dp, 170.dp, tapDriveBlend)
            val tapHeight = lerp(180.dp, 210.dp, tapDriveBlend)
            val tapOffsetY = lerp((-35).dp, 115.dp, tapDriveBlend)

            Box(
                modifier = Modifier
                    .size(width = tapWidth, height = tapHeight)
                    .align(Alignment.Center)
                    .graphicsLayer {
                        translationY = tapOffsetY.toPx()
                    }
                    .then(interactionModifier),
            )
        }
        if (onTrunkClick != null || onTrunkLongClick != null) {
            if (!isDriveLayout) {
                val trunkWidth = 160.dp
                val trunkHeight = 90.dp
                val trunkOffsetY = 95.dp
                val trunkInteractionModifier = Modifier.combinedClickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {
                        if (onTrunkClick != null) {
                            playSound()
                            onTrunkClick.invoke()
                        }
                    },
                    onLongClick = onTrunkLongClick?.let { lc ->
                        {
                            playSound()
                            lc()
                        }
                    },
                    onDoubleClick = onDoubleClick?.let { dc ->
                        {
                            playSound()
                            dc()
                        }
                    },
                )

                Box(
                    modifier = Modifier
                        .size(width = trunkWidth, height = trunkHeight)
                        .align(Alignment.Center)
                        .graphicsLayer {
                            translationY = trunkOffsetY.toPx()
                        }
                        .then(trunkInteractionModifier),
                )
            }
        }
    }
}

private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

/**
 * Filament [TextureView] scene host backed by [LauncherSynced30FpsClock] instead of
 * SceneView's hardcoded 60 Hz `withFrameNanos` loop.
 *
 * This genuinely throttles Filament `Renderer.beginFrame`/`render`/`endFrame` and GPU
 * submission to 30 FPS during view transitions/warmup, 15 FPS during animations/wakeups,
 * ~1 FPS in steady-state idle when visible, and 0 FPS when paused (cameras/fullscreen/ON_STOP),
 * while staying phase-locked to the virtual road (30 FPS) and PDC overlay (15 FPS).
 */
@Composable
private fun ThrottledCarSceneView(
    modifier: Modifier = Modifier,
    lifecycle: Lifecycle,
    syncedClock: LauncherSynced30FpsClock,
    desiredTickDivisor: Int,
    wakeupNonce: Int,
    keepRunningWhenStopped: Boolean = false,
    engine: Engine,
    modelLoader: ModelLoader,
    cameraNode: CameraNode,
    modelInstance: ModelInstance,
    isOpaque: Boolean,
    isHomeScene: Boolean = false,
    onSurfaceRecreated: (() -> Unit)? = null,
    initialScale: Scale,
    initialPosition: Position,
    initialRotation: Rotation,
    onModelNodeCreated: (ModelNode) -> Unit,
    onFrame: (frameTimeNanos: Long) -> Int,
) {
    if (LocalInspectionMode.current) {
        Box(modifier = modifier)
        return
    }

    val context = LocalContext.current
    val environmentLoader = rememberEnvironmentLoader(engine)
    val view = rememberView(engine)
    val renderer = rememberRenderer(engine)
    val scene = rememberScene(engine)
    val environment = rememberEnvironment(environmentLoader, isOpaque = isOpaque)
    val mainLightNode = rememberMainLightNode(engine)
    val fillLightNode = rememberFillLightNode(engine)
    val collisionSystem = rememberCollisionSystem(view)
    val nodeManager = remember(scene, collisionSystem) { SceneNodeManager(scene, collisionSystem) }

    SideEffect {
        scene.indirectLight = environment.indirectLight
        scene.skybox = environment.skybox
        view.scene = scene
        view.camera = cameraNode.camera
        cameraNode.collisionSystem = collisionSystem
        cameraNode.setView(view)
        view.blendMode = if (isOpaque) BlendMode.OPAQUE else BlendMode.TRANSLUCENT
    }

    LaunchedEffect(view) {
        view.applyRenderQuality(RenderQuality.Performance)
        view.dynamicResolutionOptions = view.dynamicResolutionOptions.apply {
            enabled = false
        }
    }

    LaunchedEffect(renderer, isOpaque) {
        renderer.clearOptions = Renderer.ClearOptions().apply {
            clear = true
            clearColor = doubleArrayOf(0.0, 0.0, 0.0, if (isOpaque) 1.0 else 0.0)
        }
    }

    DisposableEffect(cameraNode) {
        nodeManager.addNode(cameraNode)
        onDispose { nodeManager.removeNode(cameraNode) }
    }
    DisposableEffect(mainLightNode) {
        nodeManager.addNode(mainLightNode)
        onDispose { nodeManager.removeNode(mainLightNode) }
    }
    DisposableEffect(fillLightNode) {
        nodeManager.addNode(fillLightNode)
        onDispose { nodeManager.removeNode(fillLightNode) }
    }

    val contentRoot = remember(engine) { Node(engine) }
    DisposableEffect(contentRoot) {
        nodeManager.addNode(contentRoot)
        onDispose { nodeManager.removeNode(contentRoot) }
    }

    @Suppress("DEPRECATION")
    val display = remember(context) {
        (context.getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay
    }
    val sceneRenderer = remember(engine, view, renderer, isHomeScene) {
        CarTextureSceneRenderer(engine, view, renderer, isHomeScene)
    }
    SideEffect {
        sceneRenderer.onSurfaceResized = { _, _ ->
            cameraNode.updateProjection()
        }
        sceneRenderer.onSurfaceReady = { _ ->
            syncedClock.wakeNow()
        }
        sceneRenderer.onSurfaceRecreated = onSurfaceRecreated
    }
    DisposableEffect(sceneRenderer) {
        onDispose { sceneRenderer.destroy() }
    }

    val modelNode = remember(engine, modelInstance) {
        ModelNode(
            modelInstance = modelInstance,
            autoAnimate = false,
        ).apply {
            scale = initialScale
            position = initialPosition
            rotation = initialRotation
            onModelNodeCreated(this)
        }
    }
    DisposableEffect(modelNode, contentRoot, nodeManager) {
        modelNode.parent = contentRoot
        onDispose {
            if (modelNode.parent == contentRoot) modelNode.parent = null
            nodeManager.removeNode(modelNode)
            modelNode.destroy()
        }
    }

    var isResumed by remember(lifecycle) {
        mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }
    DisposableEffect(lifecycle) {
        val observer = object : DefaultLifecycleObserver {
            override fun onResume(owner: LifecycleOwner) {
                isResumed = true
            }
            override fun onPause(owner: LifecycleOwner) {
                isResumed = false
            }
        }
        lifecycle.addObserver(observer)
        isResumed = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        onDispose {
            lifecycle.removeObserver(observer)
        }
    }

    val currentOnFrame = rememberUpdatedState(onFrame)
    val desiredDivisorRef = rememberUpdatedState(desiredTickDivisor)
    val handleRef = remember { AtomicReference<LauncherSynced30FpsClock.ListenerHandle?>(null) }
    val appliedDivisorRef = remember { AtomicInteger(desiredTickDivisor) }

    LaunchedEffect(desiredTickDivisor, wakeupNonce) {
        val handle = handleRef.get() ?: return@LaunchedEffect
        if (desiredTickDivisor < appliedDivisorRef.get()) {
            appliedDivisorRef.set(desiredTickDivisor)
            handle.setTickDivisor(desiredTickDivisor)
        }
    }

    DisposableEffect(syncedClock, sceneRenderer, modelNode, isResumed, keepRunningWhenStopped) {
        if (!isResumed) {
            handleRef.set(null)
            return@DisposableEffect onDispose {}
        }
        val startDivisor = desiredDivisorRef.value
        appliedDivisorRef.set(startDivisor)
        val handle = syncedClock.registerListenerWithHandle(
            tickDivisor = startDivisor,
            keepRunningWhenStopped = keepRunningWhenStopped,
            keepFullRateForRoad = true,
        ) { frameTimeNanos, _ ->
            var nextDivisor = desiredDivisorRef.value
            sceneRenderer.renderFrame(frameTimeNanos) {
                modelLoader.updateLoad()
                modelNode.onFrame(frameTimeNanos)
                nextDivisor = currentOnFrame.value(frameTimeNanos)
            }
            if (appliedDivisorRef.getAndSet(nextDivisor) != nextDivisor) {
                handleRef.get()?.setTickDivisor(nextDivisor)
            }
        }
        handleRef.set(handle)
        onDispose {
            handleRef.compareAndSet(handle, null)
            handle.unregister()
        }
    }

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            TextureView(ctx).also { tv ->
                sceneRenderer.attachToTextureView(tv, isOpaque, ctx, display)
            }
        },
        update = {},
    )
}

/**
 * Replaces the active Filament [SwapChain] by destroying the previous instance BEFORE creating
 * a new one. Filament's [UiHelper] calls `onNativeWindowChanged(surface)` on every
 * `TextureView.onSurfaceTextureSizeChanged()` with the exact same [Surface]; on Android 9 EGL,
 * creating a second `EGLSurface` before destroying/flushing the old one fails with `already connected`
 * and freezes the `TextureView` on the last rendered frame.
 */
internal inline fun <T> replaceCarSceneSwapChain(
    swapChainRef: AtomicReference<T?>,
    destroyOld: (T) -> Unit,
    createNew: () -> T,
): T {
    swapChainRef.getAndSet(null)?.let(destroyOld)
    val next = createNew()
    swapChainRef.set(next)
    return next
}

private class CarTextureSceneRenderer(
    private val engine: Engine,
    private val view: FilamentView,
    private val renderer: Renderer,
    private val isHomeScene: Boolean,
) {
    private val swapChainRef = AtomicReference<SwapChain?>(null)
    private val uiHelper = UiHelper(UiHelper.ContextErrorPolicy.DONT_CHECK)
    private var displayHelper: DisplayHelper? = null
    private var display: Display? = null
    private var hasAttachedWindow = false
    private var detachedSinceLastAttach = false

    var onSurfaceResized: ((width: Int, height: Int) -> Unit)? = null
    var onSurfaceReady: ((viewHeight: () -> Int) -> Unit)? = null
    var onSurfaceDestroyed: (() -> Unit)? = null
    var onSurfaceRecreated: (() -> Unit)? = null

    fun attachToTextureView(
        textureView: TextureView,
        isOpaque: Boolean,
        context: Context,
        display: Display,
    ) {
        this.display = display
        this.displayHelper = DisplayHelper(context)
        textureView.isOpaque = isOpaque
        uiHelper.isOpaque = isOpaque
        uiHelper.renderCallback = makeRendererCallback(viewHeight = { textureView.height })
        uiHelper.attachTo(textureView)
    }

    fun renderFrame(frameTimeNanos: Long, onBeforeRender: () -> Unit) {
        val sc = swapChainRef.get() ?: return
        onBeforeRender()
        if (renderer.beginFrame(sc, frameTimeNanos)) {
            renderer.render(view)
            renderer.endFrame()
        }
        EngineDestroyQueue.of(engine).drain()
    }

    fun destroy() {
        uiHelper.detach()
        swapChainRef.getAndSet(null)?.let { old ->
            runCatching { engine.destroySwapChain(old) }
        }
        runCatching { engine.flushAndWait() }
        displayHelper?.detach()
        displayHelper = null
        display = null
    }

    private fun makeRendererCallback(viewHeight: () -> Int) = object : UiHelper.RendererCallback {
        override fun onNativeWindowChanged(surface: Surface) {
            val isRecreation = hasAttachedWindow && detachedSinceLastAttach
            hasAttachedWindow = true
            detachedSinceLastAttach = false

            runCatching {
                replaceCarSceneSwapChain(
                    swapChainRef = swapChainRef,
                    destroyOld = { old ->
                        runCatching { engine.destroySwapChain(old) }
                        engine.flushAndWait()
                    },
                    createNew = {
                        engine.createSwapChain(surface, uiHelper.swapChainFlags)
                    },
                )
            }.onFailure { err ->
                LauncherCarRenderTracker.onSwapChainError(isHomeScene = isHomeScene, error = err)
                return
            }
            displayHelper?.let { dh ->
                display?.let { d -> dh.attach(renderer, d) }
            }
            if (isRecreation) {
                onSurfaceRecreated?.invoke()
            }
            onSurfaceReady?.invoke(viewHeight)
        }

        override fun onDetachedFromSurface() {
            detachedSinceLastAttach = true
            onSurfaceDestroyed?.invoke()
            swapChainRef.getAndSet(null)?.let { old ->
                runCatching { engine.destroySwapChain(old) }
            }
            engine.flushAndWait()
            displayHelper?.detach()
        }

        override fun onResized(width: Int, height: Int) {
            view.viewport = Viewport(0, 0, width, height)
            onSurfaceResized?.invoke(width, height)
            engine.drainFramePipeline()
        }
    }
}

/**
 * Custom [LifecycleOwner] for the 3D SceneView.
 * Allows independent pause/resume control based on custom vehicle and camera triggers,
 * preventing rendering freezes when external freeform apps take focus.
 */
internal class AdasSceneLifecycleOwner(
    private val hostLifecycle: Lifecycle,
    initialNeverPauseOnHostStop: Boolean = false,
) : LifecycleOwner {
    private val registry = LifecycleRegistry(this)
    override val lifecycle: Lifecycle get() = registry
    @Volatile
    var neverPauseOnHostStop: Boolean = initialNeverPauseOnHostStop

    private val hostObserver = LifecycleEventObserver { _, event ->
        when {
            shouldPauseAdasSceneOnHostEvent(event, neverPauseOnHostStop) -> {
                pauseScene()
            }
            event == Lifecycle.Event.ON_DESTROY -> {
                if (registry.currentState != Lifecycle.State.DESTROYED) {
                    registry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
                }
            }
            else -> Unit
        }
    }

    init {
        if (hostLifecycle.currentState != Lifecycle.State.DESTROYED) {
            registry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
            registry.handleLifecycleEvent(Lifecycle.Event.ON_START)
            if (canResumeAdasSceneForHostState(hostLifecycle.currentState, neverPauseOnHostStop)) {
                registry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
            }
            hostLifecycle.addObserver(hostObserver)
        }
    }

    fun resumeScene() {
        if (!canResumeAdasSceneForHostState(hostLifecycle.currentState, neverPauseOnHostStop)) return
        if (registry.currentState != Lifecycle.State.RESUMED) {
            registry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
        }
    }

    fun pauseScene() {
        if (registry.currentState == Lifecycle.State.RESUMED) {
            registry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
        }
    }

    fun destroy() {
        hostLifecycle.removeObserver(hostObserver)
        if (registry.currentState != Lifecycle.State.DESTROYED) {
            registry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        }
    }
}
