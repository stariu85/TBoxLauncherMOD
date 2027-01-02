package vad.dashing.tbox.camd

import android.content.Context
import android.graphics.Rect
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import vad.dashing.tbox.CanDataRepository
import vad.dashing.tbox.mbcan.MbCanSignal
import vad.dashing.tbox.mbcan.TurnSignalSide
import vad.dashing.tbox.mbcan.TurnSignalsLatch
import vad.dashing.tbox.mbcan.UniversalCanRepository
import vad.dashing.tbox.ui.launcher.CAMD_LOW_SPEED_TRIGGER_BOTH
import vad.dashing.tbox.ui.launcher.CAMD_LOW_SPEED_TRIGGER_STEERING
import vad.dashing.tbox.ui.launcher.CAMD_LOW_SPEED_TRIGGER_TURN_SIGNALS
import vad.dashing.tbox.ui.launcher.LauncherActiveAppTracker
import vad.dashing.tbox.ui.launcher.LauncherAdasRepository
import vad.dashing.tbox.ui.launcher.LauncherAppConfigStore
import vad.dashing.tbox.ui.launcher.LauncherAppLaunchMode
import vad.dashing.tbox.ui.launcher.LauncherAvmRepository
import vad.dashing.tbox.ui.launcher.LauncherCar3DModelTrigger
import vad.dashing.tbox.ui.launcher.LauncherEmbeddedBoundsState
import vad.dashing.tbox.ui.launcher.LauncherPdcZones
import vad.dashing.tbox.ui.launcher.hasPhysicalPdcObstacle
import java.io.File
import java.util.Locale

/**
 * Normalized window coordinates (0.0..1.0 fraction of display).
 * Per spec §3 & §9:
 * - Minimum side 0.05 (5%)
 * - x + w <= 1.02
 * - y + h <= 1.02
 */
data class CamdWindowBounds(
    val x: Float,
    val y: Float,
    val w: Float,
    val h: Float,
) {
    fun normalized(): CamdWindowBounds {
        val clampedW = w.coerceIn(0.05f, 1.0f)
        val clampedH = h.coerceIn(0.05f, 1.0f)
        val clampedX = x.coerceIn(0f, (1.02f - clampedW).coerceAtLeast(0f))
        val clampedY = y.coerceIn(0f, (1.02f - clampedH).coerceAtLeast(0f))
        return CamdWindowBounds(clampedX, clampedY, clampedW, clampedH)
    }
}

/**
 * Crop rectangle inside sensor frame (0.0..1.0 fraction).
 * Per spec §3: min side 0.05, cx + cw <= 1.02, cy + ch <= 1.02.
 * Requires Camd >= 0.4.0.
 */
data class CamdCrop(
    val cx: Float,
    val cy: Float,
    val cw: Float,
    val ch: Float,
) {
    fun normalized(): CamdCrop {
        val clampedW = cw.coerceIn(0.05f, 1.0f)
        val clampedH = ch.coerceIn(0.05f, 1.0f)
        val clampedX = cx.coerceIn(0f, (1.02f - clampedW).coerceAtLeast(0f))
        val clampedY = cy.coerceIn(0f, (1.02f - clampedH).coerceAtLeast(0f))
        return CamdCrop(clampedX, clampedY, clampedW, clampedH)
    }
}

/**
 * Bounds of circular or rectangular side camera windows in corner desktop coordinates.
 */
data class SideCameraWindowBounds(
    val xPx: Float,
    val yPx: Float,
    val widthPx: Float,
    val heightPx: Float,
    val isCircle: Boolean,
)

/**
 * Operating mode for the floating camera widget.
 */
enum class CamdWidgetCameraMode {
    NONE,
    LEFT_RIGHT,
    UP_DOWN,
    ALL_360,
}

enum class CamdCameraDirection(
    val id: String,
    val rawCameraId: Int,
) {
    FRONT("front", CamdCameraRepository.CAMERA_ID_FRONT),
    REAR("rear", CamdCameraRepository.CAMERA_ID_REAR),
    LEFT("left", CamdCameraRepository.CAMERA_ID_LEFT),
    RIGHT("right", CamdCameraRepository.CAMERA_ID_RIGHT);

    companion object {
        fun fromId(raw: String?): CamdCameraDirection? =
            when (raw?.trim()?.lowercase(Locale.US)) {
                "front", "forward", "ahead" -> FRONT
                "rear", "back", "behind" -> REAR
                "left" -> LEFT
                "right" -> RIGHT
                else -> null
            }
    }
}

sealed class CamdDirectionSnapshotResult {
    class Success(
        val jpegBytes: ByteArray,
        val shot: CamdShot,
        val direction: CamdCameraDirection,
        val source: String,
    ) : CamdDirectionSnapshotResult()

    data class Error(
        val errorCode: String,
        val detail: String,
    ) : CamdDirectionSnapshotResult()
}

/**
 * Manages high-level camera operations via Camd:
 * - 4-camera desktop view (Left, Right, Front, Rear)
 * - Turn-signal ADAS side camera display (Left #4, Right #5)
 * - Preset and circular shape support (Camd >= 0.5.0)
 * - Status monitoring and toggles
 */
object CamdCameraRepository {
    private const val TAG = "CamdCameraRepository"

    const val CAMERA_ID_CABIN = 0
    const val CAMERA_ID_OMS = 1
    const val CAMERA_ID_DMS = 3
    const val CAMERA_ID_LEFT = 4
    const val CAMERA_ID_RIGHT = 5
    const val CAMERA_ID_FRONT = 8
    const val CAMERA_ID_REAR = 9

    // Stock AVM views (camd >= 0.8.0, vendor mesh calibration /vendor/etc/mbhal/avm/...)
    const val CAMERA_ID_STOCK_FRONT = 40
    const val CAMERA_ID_STOCK_RIGHT = 41
    const val CAMERA_ID_STOCK_REAR = 42
    const val CAMERA_ID_STOCK_LEFT = 43
    const val CAMERA_ID_STOCK_WIDE_FRONT = 44
    const val CAMERA_ID_STOCK_WIDE_REAR = 45

    val RAW_CAMERA_IDS = listOf(
        CAMERA_ID_CABIN,
        CAMERA_ID_OMS,
        CAMERA_ID_DMS,
        CAMERA_ID_LEFT,
        CAMERA_ID_RIGHT,
        CAMERA_ID_FRONT,
        CAMERA_ID_REAR,
    )

    val STOCK_AVM_CAMERA_IDS = listOf(
        CAMERA_ID_STOCK_FRONT,
        CAMERA_ID_STOCK_RIGHT,
        CAMERA_ID_STOCK_REAR,
        CAMERA_ID_STOCK_LEFT,
        CAMERA_ID_STOCK_WIDE_FRONT,
        CAMERA_ID_STOCK_WIDE_REAR,
    )

    val ALL_KNOWN_CAMERA_IDS = RAW_CAMERA_IDS + STOCK_AVM_CAMERA_IDS

    fun getPhysicalCameraId(id: Int): Int = when (id) {
        CAMERA_ID_STOCK_FRONT, CAMERA_ID_STOCK_WIDE_FRONT -> CAMERA_ID_FRONT
        CAMERA_ID_STOCK_RIGHT -> CAMERA_ID_RIGHT
        CAMERA_ID_STOCK_REAR, CAMERA_ID_STOCK_WIDE_REAR -> CAMERA_ID_REAR
        CAMERA_ID_STOCK_LEFT -> CAMERA_ID_LEFT
        else -> id
    }

    fun isStockAvmCameraId(id: Int): Boolean = id in 40..45

    fun isSurroundCamera(id: Int): Boolean = when (id) {
        CAMERA_ID_LEFT, CAMERA_ID_RIGHT, CAMERA_ID_FRONT, CAMERA_ID_REAR,
        CAMERA_ID_STOCK_FRONT, CAMERA_ID_STOCK_RIGHT, CAMERA_ID_STOCK_REAR,
        CAMERA_ID_STOCK_LEFT, CAMERA_ID_STOCK_WIDE_FRONT, CAMERA_ID_STOCK_WIDE_REAR -> true
        else -> false
    }

    private val scope = CoroutineScope(
        SupervisorJob() + vad.dashing.tbox.ui.launcher.LauncherCpuAffinity.lightPollersDispatcher,
    )

    private val _status = MutableStateFlow<CamdConnectionStatus>(CamdConnectionStatus.NotInstalled)
    val status: StateFlow<CamdConnectionStatus> = _status.asStateFlow()

    private val _isDesktopCamerasOpen = MutableStateFlow(false)
    val isDesktopCamerasOpen: StateFlow<Boolean> = _isDesktopCamerasOpen.asStateFlow()

    private val _isReverseCamerasOpen = MutableStateFlow(false)
    val isReverseCamerasOpen: StateFlow<Boolean> = _isReverseCamerasOpen.asStateFlow()

    private val _activeWidgetCameraMode = MutableStateFlow(CamdWidgetCameraMode.NONE)
    val activeWidgetCameraMode: StateFlow<CamdWidgetCameraMode> = _activeWidgetCameraMode.asStateFlow()

    private val _activeTurnSignalCamera = MutableStateFlow<Int?>(null)
    val activeTurnSignalCamera: StateFlow<Int?> = _activeTurnSignalCamera.asStateFlow()

    private val _activeTurnSignalSide = MutableStateFlow<TurnSignalSide?>(null)
    val activeTurnSignalSideFlow: StateFlow<TurnSignalSide?> = _activeTurnSignalSide.asStateFlow()
    val activeTurnSignalSide: TurnSignalSide?
        get() = _activeTurnSignalSide.value

    private val _activeTurnSignalIsLowSpeed = MutableStateFlow(false)
    val activeTurnSignalIsLowSpeed: StateFlow<Boolean> = _activeTurnSignalIsLowSpeed.asStateFlow()

    private val _isCornerTurnSignalOpening = MutableStateFlow(false)
    val isCornerTurnSignalOpening: StateFlow<Boolean> = _isCornerTurnSignalOpening.asStateFlow()

    @Volatile
    private var cameraWindowCloseMutationSeq: Long = 0L

    @Volatile
    private var appContext: Context? = null

    private val turnSignalsLatch = TurnSignalsLatch(
        scope = scope,
        holdMs = TurnSignalsLatch.HOLD_MS,
        onSideChanged = {
            val ctx = appContext
            if (ctx != null) {
                evaluateSideCameraState(ctx)
            }
        },
    )

    @Volatile private var desktopOperationJob: Job? = null
    @Volatile private var manualTestSideCameraJob: Job? = null
    @Volatile private var reverseCamerasJob: Job? = null
    const val STEER_OFF_HOLD_MS = 3000L
    const val PDC_OFF_DELAY_MS = 3000L
    const val STOCK_AVM_MIN_SPEED_OPEN_HYSTERESIS_KMH = 1.0f
    private const val STATUS_POLL_INTERVAL_MS = 2500L
    private const val STATUS_POLL_NOT_INSTALLED_INTERVAL_MS = 10_000L
    private const val DVR_REQUEST_DEDUP_MS = 5_000L
    private const val DVR_FAILURE_RETRY_MS = 1_500L
    private const val AUTO_AVM_DVR_START_DELAY_MS = 2_000L

    @Volatile private var autoAvmJob: Job? = null
    @Volatile private var sideCamerasMonitorJob: Job? = null
    @Volatile private var configSignalsJob: Job? = null
    @Volatile private var statusPollingJob: Job? = null
    @Volatile private var steerOffJob: Job? = null
    @Volatile private var pdcOffJob: Job? = null
    @Volatile
    private var _activeIsLowSpeed: Boolean = false
    @Volatile
    private var reverseCamerasTriggered: Boolean = false
    @Volatile
    private var pdcCamerasTriggered: Boolean = false
    @Volatile
    private var activeReverseCameraLayout: ReverseCameraLayout = ReverseCameraLayout.NONE
    @Volatile
    private var pendingReverseCameraLayout: ReverseCameraLayout = ReverseCameraLayout.NONE
    @Volatile
    private var currentSteerSide: TurnSignalSide? = null
    @Volatile
    private var lastAutoAvmHoldOff: Boolean? = null
    @Volatile
    private var pendingAutoAvmHoldOff: Boolean? = null
    @Volatile
    private var lastAutoAvmSignals: Set<MbCanSignal>? = null
    @Volatile
    private var avmVerificationJob: Job? = null
    @Volatile
    private var dvrRetryJob: Job? = null
    @Volatile
    private var dvrStartDelayJob: Job? = null
    @Volatile
    private var dvrStartAllowedAtMs: Long = 0L
    @Volatile
    private var lastRequestedRecording: Boolean? = null
    @Volatile
    private var lastRequestedRecordingAtMs: Long = 0L
    @Volatile
    private var lastRequestedRecordingSucceeded: Boolean = false
    @Volatile
    private var lastLogged360State: String? = null
    @Volatile
    private var lastSuppressedForStockAvm: Boolean = false
    @Volatile
    private var lastStatusLogSnapshot: CamdStatusLogSnapshot? = null
    @Volatile
    private var lastLoggedStatusSessionId: Long = 0L
    @Volatile
    private var lastKeepAvmSyncAttemptHoldOff: Boolean? = null
    @Volatile
    private var lastKeepAvmSyncAttemptAtMs: Long = 0L
    private val autoAvmDecisionMutex = Mutex()
    private val dvrCommandMutex = Mutex()
    private val cameraOperationMutex = Mutex()
    private val statusRefreshMutex = Mutex()

    private val sideCameraReconciler: CamdSideCameraReconciler = CamdSideCameraReconciler(
        scope = scope,
        canStillOpen = { target ->
            val ctx = appContext
            ctx != null && canOpenSideCameraNow(ctx, target)
        },
        openCamera = { target ->
            val ctx = appContext
            if (ctx == null) {
                null
            } else {
                val isCorner = !target.isLowSpeed &&
                    (LauncherAppConfigStore.camdSideCamerasShapeCircle(ctx) ||
                        LauncherAppConfigStore.camdSideCamerasRectCorners(ctx))
                if (isCorner) {
                    _isCornerTurnSignalOpening.value = true
                }
                var opened: Int? = null
                try {
                    val logicalCamId = if (target.side == TurnSignalSide.Left) CAMERA_ID_LEFT else CAMERA_ID_RIGHT
                    opened = openTurnSignalSideCamera(
                        context = ctx,
                        cameraId = logicalCamId,
                        isLowSpeed = target.isLowSpeed,
                        preSendCheck = {
                            sideCameraReconciler.currentDesiredTarget() == target &&
                                canOpenSideCameraNow(ctx, target)
                        },
                    )
                    opened
                } finally {
                    if (opened == null) {
                        _isCornerTurnSignalOpening.value = false
                    }
                }
            }
        },
        closeCamera = { inputId ->
            val ctx = appContext
            if (ctx != null) {
                closeCamera(ctx, inputId, clearSideState = false)
            }
        },
        onAppliedStateChanged = { applied ->
            _activeTurnSignalCamera.value = applied?.inputId
            _activeTurnSignalSide.value = applied?.side
            val lowSpeed = applied?.isLowSpeed ?: false
            _activeIsLowSpeed = lowSpeed
            _activeTurnSignalIsLowSpeed.value = lowSpeed
            _isCornerTurnSignalOpening.value = false
        },
        onClosedToIdle = {
            val ctx = appContext
            if (ctx != null) {
                flushPendingAutoAvmIfIdle(ctx)
            }
        },
    )

    fun startSideCamerasMonitor(context: Context) {
        val appCtx = context.applicationContext
        appContext = appCtx
        LauncherAvmRepository.startObserving(appCtx)
        startAutoAvmMonitor(appCtx)
        startStatusPolling(appCtx)
        if (configSignalsJob?.isActive != true) {
            configSignalsJob = scope.launch {
                LauncherAppConfigStore.camdConfigRevisionFlow.collect {
                    updateSideCameraCanSignals(appCtx)
                }
            }
        }
        if (sideCamerasMonitorJob?.isActive == true) return

        sideCamerasMonitorJob = scope.launch {
            val combinedSignals = combine(
                UniversalCanRepository.carSpeedState,
                CanDataRepository.steerAngle,
                turnSignalsLatch.latchedSide,
            ) { speed, steerAngle, latchedTurn -> Triple(speed, steerAngle, latchedTurn) }

            combine(
                LauncherAppConfigStore.camdConfigRevisionFlow,
                combinedSignals,
                LauncherAvmRepository.isAvmActive,
                _activeWidgetCameraMode,
                _isDesktopCamerasOpen,
            ) { _, (speed, steerAngle, latchedTurn), _, _, _ ->
                Triple(speed, steerAngle, latchedTurn)
            }.collect { (_, steerAngle, _) ->
                updateSteerSideAndEvaluate(appCtx, steerAngle)
            }
        }
    }

    private suspend fun updateSteerSideAndEvaluate(context: Context, steerAngle: Float?) {
        val angle = steerAngle
        if (angle != null && angle.isFinite()) {
            val onAngle = LauncherAppConfigStore.camdLowSpeedSteerOnAngle(context).toFloat()
            val offAngle = LauncherAppConfigStore.camdLowSpeedSteerOffAngle(context).toFloat()
            when {
                angle >= onAngle -> {
                    steerOffJob?.cancel()
                    steerOffJob = null
                    currentSteerSide = TurnSignalSide.Left
                }
                angle <= -onAngle -> {
                    steerOffJob?.cancel()
                    steerOffJob = null
                    currentSteerSide = TurnSignalSide.Right
                }
                currentSteerSide == TurnSignalSide.Left -> {
                    if (angle < offAngle) {
                        if (steerOffJob?.isActive != true) {
                            steerOffJob = scope.launch {
                                delay(STEER_OFF_HOLD_MS)
                                if (!isActive) return@launch
                                currentSteerSide = null
                                steerOffJob = null
                                evaluateSideCameraState(context)
                            }
                        }
                    } else {
                        steerOffJob?.cancel()
                        steerOffJob = null
                    }
                }
                currentSteerSide == TurnSignalSide.Right -> {
                    if (angle > -offAngle) {
                        if (steerOffJob?.isActive != true) {
                            steerOffJob = scope.launch {
                                delay(STEER_OFF_HOLD_MS)
                                if (!isActive) return@launch
                                currentSteerSide = null
                                steerOffJob = null
                                evaluateSideCameraState(context)
                            }
                        }
                    } else {
                        steerOffJob?.cancel()
                        steerOffJob = null
                    }
                }
            }
        } else {
            steerOffJob?.cancel()
            steerOffJob = null
            currentSteerSide = null
        }

        evaluateSideCameraState(context)
    }

    private suspend fun updateSideCameraCanSignals(context: Context) {
        val turnSignalCameras = LauncherAppConfigStore.camdTurnSignalCameras(context)
        val lowSpeedEnabled = LauncherAppConfigStore.camdLowSpeedSideCameras(context)
        val reverseCameras = LauncherAppConfigStore.camdDisableStockAvm(context) &&
            (LauncherAppConfigStore.camdReverseCameras(context) ||
                LauncherAppConfigStore.camdReverseRearOnlyCamera(context))
        val pdcCameras = LauncherAppConfigStore.camdDisableStockAvm(context) &&
            LauncherAppConfigStore.camdPdcCameras(context)
        val trigger = LauncherAppConfigStore.camdLowSpeedSideTrigger(context)

        val signals = mutableSetOf<MbCanSignal>()
        if (lowSpeedEnabled || turnSignalCameras || reverseCameras || pdcCameras) {
            signals.add(MbCanSignal.CarSpeed)
        }
        if (lowSpeedEnabled && (trigger == CAMD_LOW_SPEED_TRIGGER_STEERING || trigger == CAMD_LOW_SPEED_TRIGGER_BOTH)) {
            signals.add(MbCanSignal.SteeringAngle)
        }
        UniversalCanRepository.setSourceSignals("camd_side_cameras", signals)
    }

    private data class VehicleAvmInputs(
        val speed: Float?,
        val activeGear: Char?,
        val hasPdcObstacle: Boolean,
        val isAvmActive: Boolean,
    )

    private data class AutoAvmInputs(
        val configRevision: Int,
        val speed: Float?,
        val activeGear: Char?,
        val hasPdcObstacle: Boolean,
        val isAvmActive: Boolean,
        val dvrStatusKey: Int,
        val keepAvm: Boolean?,
    )

    fun startAutoAvmMonitor(context: Context) {
        val appCtx = context.applicationContext
        appContext = appCtx
        LauncherAvmRepository.startObserving(appCtx)
        if (autoAvmJob?.isActive == true) return

        val activeGearFlow = combine(
            CanDataRepository.gearBoxMode,
            CanDataRepository.gearBoxCurrentGear,
            CanDataRepository.isManualGearbox,
            UniversalCanRepository.huGearModeState,
            UniversalCanRepository.reverseGearSwitchState,
        ) { gearMode, currentGear, isManual, huGearMode, reverseSwitch ->
            vad.dashing.tbox.ui.launcher.LauncherDevVehicleState.gearSlotOverrideFlow.value
                ?: vad.dashing.tbox.ui.launcher.resolveActiveGearSlot(
                    gearBoxMode = gearMode,
                    gearBoxCurrentGear = currentGear,
                    isManualGearbox = isManual,
                    huGearMode = huGearMode,
                    reverseGearSwitch = reverseSwitch,
                )
        }.distinctUntilChanged()

        val pdcObstacleFlow = LauncherAdasRepository.state
            .map { adasLive ->
                val pdc = vad.dashing.tbox.ui.launcher.LauncherDevVehicleState.adasStateOrNull()?.pdc ?: adasLive.pdc
                hasPhysicalPdcObstacle(pdc)
            }
            .distinctUntilChanged()

        val vehicleStateFlow = combine(
            UniversalCanRepository.carSpeedState,
            activeGearFlow,
            pdcObstacleFlow,
            LauncherAvmRepository.isAvmActive,
        ) { speed, activeGear, hasPdcObstacle, isAvmActive ->
            VehicleAvmInputs(speed, activeGear, hasPdcObstacle, isAvmActive)
        }.distinctUntilChanged()

        val camdStatusFlow = _status
            .map { status ->
                val connected = status as? CamdConnectionStatus.Connected
                if (connected == null) {
                    -1 to null
                } else {
                    val dvrKey = (if (connected.recEnabled) 1 else 0) or (if (connected.recActive) 2 else 0)
                    dvrKey to connected.keepAvm
                }
            }
            .distinctUntilChanged()

        autoAvmJob = scope.launch {
            var lastAutoAvmGear: Char? = null
            var lastNonDvrInputs: Pair<Int, VehicleAvmInputs>? = null
            var lastDvrStatusKey = -1
            var lastKeepAvm: Boolean? = null
            combine(
                LauncherAppConfigStore.camdConfigRevisionFlow,
                vehicleStateFlow,
                camdStatusFlow,
            ) { configRevision, vehicle, (dvrStatusKey, keepAvm) ->
                AutoAvmInputs(
                    configRevision = configRevision,
                    speed = vehicle.speed,
                    activeGear = vehicle.activeGear,
                    hasPdcObstacle = vehicle.hasPdcObstacle,
                    isAvmActive = vehicle.isAvmActive,
                    dvrStatusKey = dvrStatusKey,
                    keepAvm = keepAvm,
                )
            }
            .distinctUntilChanged()
            .conflate()
            .collect { inputs ->
                val nonDvrKey = inputs.configRevision to VehicleAvmInputs(
                    speed = inputs.speed,
                    activeGear = inputs.activeGear,
                    hasPdcObstacle = inputs.hasPdcObstacle,
                    isAvmActive = inputs.isAvmActive,
                )
                val dvrJustStopped = lastDvrStatusKey != 0 && inputs.dvrStatusKey == 0
                val keepAvmChanged = inputs.keepAvm != null && inputs.keepAvm != lastKeepAvm
                lastDvrStatusKey = inputs.dvrStatusKey
                lastKeepAvm = inputs.keepAvm
                if (nonDvrKey != lastNonDvrInputs) {
                    lastNonDvrInputs = nonDvrKey
                    if (inputs.activeGear == 'P' && lastAutoAvmGear != null && lastAutoAvmGear != 'P') {
                        LauncherCar3DModelTrigger.notifyParkEngaged()
                    }
                    lastAutoAvmGear = inputs.activeGear
                    checkAutoAvmSpeed(appCtx, inputs.speed, inputs.activeGear)
                    check360CamerasWithObstacle(appCtx, inputs.speed, inputs.activeGear, inputs.hasPdcObstacle, inputs.isAvmActive)
                    evaluateSideCameraState(appCtx)
                    checkReverseAvmRetry(appCtx, inputs.activeGear, inputs.isAvmActive)
                } else if ((dvrJustStopped && avmVerificationJob?.isActive != true) || keepAvmChanged) {
                    checkAutoAvmSpeed(appCtx, inputs.speed, inputs.activeGear)
                }
                checkDvrAndAvmCoordination(appCtx)
            }
        }
    }

    internal fun resolveDvrTargetState(
        isDvrEnabled: Boolean,
        autoAvmEnabled: Boolean,
        autoAvmHoldOff: Boolean?,
        stockAvmOff: Boolean,
        isCurrentlyRecording: Boolean,
    ): DvrTargetState {
        if (!isDvrEnabled) {
            return DvrTargetState(
                targetRecording = false,
                scheduleAvmVerification = false,
            )
        }

        // Auto-AVM wants to show the stock 360 system. Stop the recorder first, then restore AVM.
        if (autoAvmEnabled && autoAvmHoldOff == false) {
            return DvrTargetState(
                targetRecording = false,
                scheduleAvmVerification = isCurrentlyRecording,
            )
        }

        // The recorder must not disable the stock AVM on its own: it only records while the
        // user (or Auto-AVM) has already disabled it.
        if (!stockAvmOff) {
            return DvrTargetState(
                targetRecording = false,
                scheduleAvmVerification = false,
            )
        }

        return DvrTargetState(
            targetRecording = true,
            scheduleAvmVerification = false,
        )
    }

    data class DvrTargetState(
        val targetRecording: Boolean,
        val scheduleAvmVerification: Boolean,
    )

    internal fun isDvrInTargetState(
        targetRecording: Boolean,
        recEnabled: Boolean,
        recActive: Boolean,
    ): Boolean {
        return if (targetRecording) {
            recActive
        } else {
            !recActive && !recEnabled
        }
    }

    internal fun shouldSkipDvrCommandByDedup(
        targetRecording: Boolean,
        lastRequestedRecording: Boolean?,
        lastRequestedAtMs: Long,
        lastRequestSucceeded: Boolean,
        nowMs: Long,
        successDedupMs: Long = DVR_REQUEST_DEDUP_MS,
        failureRetryMs: Long = DVR_FAILURE_RETRY_MS,
    ): Boolean {
        if (lastRequestedRecording != targetRecording) return false
        val elapsed = nowMs - lastRequestedAtMs
        if (elapsed < 0L) return false
        val windowMs = if (lastRequestSucceeded) successDedupMs else failureRetryMs
        return elapsed < windowMs
    }

    private fun isCamdCommandSuccessful(result: Result<String>): Boolean {
        val response = result.getOrNull() ?: return false
        return result.isSuccess && CamdSocketClient.isSuccessResponse(response)
    }

    private fun scheduleDvrRetry(context: Context) {
        if (dvrRetryJob?.isActive == true) return
        dvrRetryJob = scope.launch {
            delay(DVR_FAILURE_RETRY_MS)
            dvrRetryJob = null
            if (!isActive) return@launch
            checkDvrAndAvmCoordination(context)
        }
    }

    private fun scheduleDvrStartDelay(context: Context, delayMs: Long) {
        if (dvrStartDelayJob?.isActive == true) return
        dvrStartDelayJob = scope.launch {
            delay(delayMs)
            dvrStartDelayJob = null
            if (!isActive) return@launch
            checkDvrAndAvmCoordination(context)
        }
    }

    private fun cancelDvrStartDelay() {
        dvrStartDelayJob?.cancel()
        dvrStartDelayJob = null
        dvrStartAllowedAtMs = 0L
    }

    private suspend fun checkDvrAndAvmCoordination(context: Context) {
        val recorderEnabled = LauncherAppConfigStore.camdRecorderEnabled(context)
        if (!recorderEnabled) {
            avmVerificationJob?.cancel()
            avmVerificationJob = null
            dvrRetryJob?.cancel()
            dvrRetryJob = null
            cancelDvrStartDelay()
            lastRequestedRecording = null
            lastRequestedRecordingSucceeded = false
            return
        }

        if (!CamdSocketClient.isInstalled(context)) return

        dvrCommandMutex.withLock {
            val currentRecorderEnabled = LauncherAppConfigStore.camdRecorderEnabled(context)
            if (!currentRecorderEnabled) {
                avmVerificationJob?.cancel()
                avmVerificationJob = null
                dvrRetryJob?.cancel()
                dvrRetryJob = null
                cancelDvrStartDelay()
                lastRequestedRecording = null
                lastRequestedRecordingSucceeded = false
                return@withLock
            }

            val liveSpeed = UniversalCanRepository.carSpeedState.value
            val liveAvmActive = LauncherAvmRepository.isAvmActive.value
            val disableStockAvm = LauncherAppConfigStore.camdDisableStockAvm(context)
            val autoAvmEnabled = LauncherAppConfigStore.camdAutoDisableStockAvm(context)
            val onSpeed = LauncherAppConfigStore.camdAutoAvmOnSpeed(context)
            val offSpeed = LauncherAppConfigStore.camdAutoAvmOffSpeed(context)
            val activeGear = getCurrentActiveGear()

            val s = _status.value as? CamdConnectionStatus.Connected
            val recEnabled = s?.recEnabled == true
            val recActive = s?.recActive == true
            val isCurrentlyRecording = recActive || recEnabled
            val autoAvmHoldOff = if (autoAvmEnabled) {
                resolveAutoAvmHoldOff(liveSpeed, activeGear, onSpeed, offSpeed)
            } else {
                null
            }
            val stockAvmOff = disableStockAvm && !liveAvmActive

            val target = resolveDvrTargetState(
                isDvrEnabled = currentRecorderEnabled,
                autoAvmEnabled = autoAvmEnabled,
                autoAvmHoldOff = autoAvmHoldOff,
                stockAvmOff = stockAvmOff,
                isCurrentlyRecording = isCurrentlyRecording,
            )

            if (!target.targetRecording) {
                cancelDvrStartDelay()
            }

            if (target.targetRecording) {
                avmVerificationJob?.cancel()
                avmVerificationJob = null
            }

            if (isDvrInTargetState(target.targetRecording, recEnabled = recEnabled, recActive = recActive)) {
                dvrRetryJob?.cancel()
                dvrRetryJob = null
                if (target.targetRecording) {
                    cancelDvrStartDelay()
                }
                if (lastRequestedRecording != null) {
                    lastRequestedRecording = null
                    lastRequestedRecordingSucceeded = false
                }
                return@withLock
            }

            val now = SystemClock.elapsedRealtime()
            if (target.targetRecording && autoAvmEnabled) {
                if (dvrStartAllowedAtMs == 0L) {
                    dvrStartAllowedAtMs = now + AUTO_AVM_DVR_START_DELAY_MS
                }
                val remainingMs = dvrStartAllowedAtMs - now
                if (remainingMs > 0L) {
                    scheduleDvrStartDelay(context, remainingMs)
                    return@withLock
                }
            } else if (!autoAvmEnabled) {
                dvrStartAllowedAtMs = 0L
            }
            if (shouldSkipDvrCommandByDedup(
                    targetRecording = target.targetRecording,
                    lastRequestedRecording = lastRequestedRecording,
                    lastRequestedAtMs = lastRequestedRecordingAtMs,
                    lastRequestSucceeded = lastRequestedRecordingSucceeded,
                    nowMs = now,
                )
            ) {
                return@withLock
            }

            vad.dashing.tbox.DclLogRecorder.log(
                "CamdCameraRepository",
                "checkDvrAndAvmCoordination: targetRecording=${target.targetRecording} (recEnabled=$recEnabled, recActive=$recActive, isAvmActive=$liveAvmActive, speed=$liveSpeed)"
            )
            val deferStatusUntilAvmRestore = !target.targetRecording && target.scheduleAvmVerification
            val res = setRecorderEnabledLocked(
                context = context,
                enabled = target.targetRecording,
                updateUserPreference = false,
                refreshStatus = !deferStatusUntilAvmRestore,
            )
            if (isCamdCommandSuccessful(res)) {
                dvrRetryJob?.cancel()
                dvrRetryJob = null
                if (target.scheduleAvmVerification) {
                    scheduleAvmVerification(context)
                }
            } else if (res.isSuccess) {
                // Camd responded with an error (e.g. camera still releasing after AVM): retry shortly.
                scheduleDvrRetry(context)
            }
        }
    }

    private fun scheduleAvmVerification(context: Context) {
        if (avmVerificationJob?.isActive == true) return
        avmVerificationJob = scope.launch {
            runCamdAvmRestoreSequence(
                canRestore = { shouldRestoreStockAvm(context) },
                isRecorderStopped = {
                    val connected = _status.value as? CamdConnectionStatus.Connected
                    connected != null && !connected.recActive && !connected.recEnabled
                },
                sendAvmOff = {
                    vad.dashing.tbox.DclLogRecorder.log(
                        "CamdCameraRepository",
                        "AVM restore after REC OFF: sending AVM OFF"
                    )
                    setHoldStockAvm(context, holdOff = false, refreshStatus = false)
                    lastAutoAvmHoldOff = false
                    LauncherAppConfigStore.setCamdDisableStockAvm(context, false)
                },
                refreshStatus = {
                    refreshStatusNow(context, fetchPresets = false, forceLog = true)
                },
                shouldRetry = {
                    val connected = _status.value as? CamdConnectionStatus.Connected
                    shouldRestoreStockAvm(context) &&
                        (!LauncherAvmRepository.isAvmActive.value || connected?.keepAvm != false)
                },
                onRecorderStopWaitTimeout = {
                    val connected = _status.value as? CamdConnectionStatus.Connected
                    vad.dashing.tbox.DclLogRecorder.log(
                        "CamdCameraRepository",
                        "AVM restore deferred: recorder did not stop before timeout (connected=${connected != null}, recEnabled=${connected?.recEnabled}, recActive=${connected?.recActive})"
                    )
                },
            )
        }
    }

    private fun shouldRestoreStockAvm(context: Context): Boolean {
        if (!LauncherAppConfigStore.camdRecorderEnabled(context) ||
            !LauncherAppConfigStore.camdAutoDisableStockAvm(context)
        ) {
            return false
        }
        return resolveAutoAvmHoldOff(
            speed = UniversalCanRepository.carSpeedState.value,
            activeGear = getCurrentActiveGear(),
            onSpeed = LauncherAppConfigStore.camdAutoAvmOnSpeed(context),
            offSpeed = LauncherAppConfigStore.camdAutoAvmOffSpeed(context),
        ) == false
    }

    internal fun getCurrentActiveGear(): Char? {
        return vad.dashing.tbox.ui.launcher.LauncherDevVehicleState.gearSlotOverrideFlow.value
            ?: vad.dashing.tbox.ui.launcher.resolveActiveGearSlot(
                gearBoxMode = CanDataRepository.gearBoxMode.value,
                gearBoxCurrentGear = CanDataRepository.gearBoxCurrentGear.value,
                isManualGearbox = CanDataRepository.isManualGearbox.value,
                huGearMode = UniversalCanRepository.huGearModeState.value,
                reverseGearSwitch = UniversalCanRepository.reverseGearSwitchState.value,
            )
    }

    internal fun resolveAutoAvmHoldOff(
        speed: Float?,
        activeGear: Char?,
        onSpeed: Int,
        offSpeed: Int,
    ): Boolean? {
        if (onSpeed == 0) {
            // Mode "R": AVM is enabled only in reverse gear
            return if (activeGear == 'R') {
                false // Enable OEM AVM (AVM OFF)
            } else {
                true  // Disable OEM AVM (AVM ON)
            }
        }

        if (speed == null || !speed.isFinite() || speed < 0f) return null

        val onSpeedF = onSpeed.toFloat()
        val offSpeedF = offSpeed.toFloat()

        return when {
            speed > offSpeedF -> true
            speed < onSpeedF -> false
            else -> null
        }
    }

    internal const val KEEP_AVM_RESYNC_COOLDOWN_MS = 5_000L

    internal data class AutoAvmDecision(
        val applyHoldOff: Boolean?,
        val nextPendingHoldOff: Boolean?,
        val nextLastAppliedHoldOff: Boolean?,
        val deferred: Boolean,
        val isKeepAvmResync: Boolean = false,
    )

    internal fun resolveAutoAvmTransition(
        speed: Float?,
        activeGear: Char?,
        onSpeed: Int,
        offSpeed: Int,
        lastAppliedHoldOff: Boolean?,
        pendingHoldOff: Boolean?,
        isCameraActive: Boolean,
        actualKeepAvm: Boolean? = null,
    ): AutoAvmDecision {
        val resolved = resolveAutoAvmHoldOff(speed, activeGear, onSpeed, offSpeed)
        val effectiveTarget = resolved ?: pendingHoldOff

        if (effectiveTarget == null) {
            return AutoAvmDecision(
                applyHoldOff = null,
                nextPendingHoldOff = null,
                nextLastAppliedHoldOff = lastAppliedHoldOff,
                deferred = false,
            )
        }

        val isResync = effectiveTarget == lastAppliedHoldOff
        val keepAvmMismatch = actualKeepAvm != null && actualKeepAvm != effectiveTarget
        if (isResync && !keepAvmMismatch) {
            return AutoAvmDecision(
                applyHoldOff = null,
                nextPendingHoldOff = null,
                nextLastAppliedHoldOff = lastAppliedHoldOff,
                deferred = false,
            )
        }

        // In explicit "R-only" mode (onSpeed == 0), shifting into R gear should enable stock AVM
        // immediately rather than waiting on a latched turn-signal camera. For speed thresholds
        // (slowing below onSpeed or accelerating above offSpeed), defer while any CAMD camera is active.
        val isReverseOnlyGearTrigger = onSpeed == 0 && activeGear == 'R' && !effectiveTarget
        if (isCameraActive && !isReverseOnlyGearTrigger) {
            return AutoAvmDecision(
                applyHoldOff = null,
                nextPendingHoldOff = effectiveTarget,
                nextLastAppliedHoldOff = lastAppliedHoldOff,
                deferred = true,
            )
        }

        return AutoAvmDecision(
            applyHoldOff = effectiveTarget,
            nextPendingHoldOff = null,
            nextLastAppliedHoldOff = effectiveTarget,
            deferred = false,
            isKeepAvmResync = isResync,
        )
    }

    internal fun resolveKeepAvmDesyncTarget(
        desiredHoldOff: Boolean,
        actualKeepAvm: Boolean?,
        isCameraActive: Boolean,
        isRecorderBlockingAvmRestore: Boolean,
        nowMs: Long,
        lastAttemptHoldOff: Boolean?,
        lastAttemptAtMs: Long,
        cooldownMs: Long = KEEP_AVM_RESYNC_COOLDOWN_MS,
    ): Boolean? {
        if (actualKeepAvm == null || actualKeepAvm == desiredHoldOff) return null
        if (isCameraActive) return null
        if (!desiredHoldOff && isRecorderBlockingAvmRestore) return null
        if (lastAttemptHoldOff == desiredHoldOff &&
            lastAttemptAtMs > 0L &&
            (nowMs - lastAttemptAtMs) in 0 until cooldownMs
        ) {
            return null
        }
        return desiredHoldOff
    }

    private fun isRecorderBlockingStockAvmRestore(
        context: Context,
        connected: CamdConnectionStatus.Connected?,
    ): Boolean {
        if (!LauncherAppConfigStore.camdRecorderEnabled(context)) return false
        val isRecording = connected?.let { it.recEnabled || it.recActive } ?: (lastRequestedRecording == true)
        return isRecording ||
            avmVerificationJob?.isActive == true ||
            (dvrCommandMutex.isLocked && lastRequestedRecording != false)
    }

    private suspend fun syncKeepAvmWithConfigLocked(
        context: Context,
        reason: String,
    ) {
        if (!CamdSocketClient.isInstalled(context)) return
        if (cameraOperationMutex.isLocked) return
        val connected = _status.value as? CamdConnectionStatus.Connected ?: return
        val desiredHoldOff = LauncherAppConfigStore.camdDisableStockAvm(context)
        val nowMs = SystemClock.elapsedRealtime()
        val target = resolveKeepAvmDesyncTarget(
            desiredHoldOff = desiredHoldOff,
            actualKeepAvm = connected.keepAvm,
            isCameraActive = isCamdCameraActiveForAutoAvmDeferral(),
            isRecorderBlockingAvmRestore = isRecorderBlockingStockAvmRestore(context, connected),
            nowMs = nowMs,
            lastAttemptHoldOff = lastKeepAvmSyncAttemptHoldOff,
            lastAttemptAtMs = lastKeepAvmSyncAttemptAtMs,
        ) ?: return

        lastKeepAvmSyncAttemptHoldOff = target
        lastKeepAvmSyncAttemptAtMs = nowMs
        vad.dashing.tbox.DclLogRecorder.log(
            "CAMD_AUTO_AVM",
            "Keep-AVM desync ($reason): camd keep_avm=${if (connected.keepAvm) 1 else 0}, desired=${if (target) 1 else 0} -> sending ${if (target) "AVM ON" else "AVM OFF"}",
        )
        setHoldStockAvm(context, target)
    }

    private fun isCamdCameraActiveForAutoAvmDeferral(): Boolean =
        _isDesktopCamerasOpen.value ||
            _activeWidgetCameraMode.value != CamdWidgetCameraMode.NONE ||
            _isReverseCamerasOpen.value ||
            _activeTurnSignalCamera.value != null ||
            _activeTurnSignalSide.value != null ||
            sideCameraReconciler.hasActiveOrPendingCamera()

    private suspend fun flushPendingAutoAvmIfIdle(context: Context) {
        if (pendingAutoAvmHoldOff == null) return
        if (isCamdCameraActiveForAutoAvmDeferral()) return
        checkAutoAvmSpeed(
            context = context,
            speed = UniversalCanRepository.carSpeedState.value,
            activeGear = getCurrentActiveGear(),
        )
    }

    private suspend fun checkAutoAvmSpeed(context: Context, speed: Float?, activeGear: Char?) = autoAvmDecisionMutex.withLock {
        val enabled = LauncherAppConfigStore.camdAutoDisableStockAvm(context)
        if (!enabled) {
            if (lastAutoAvmHoldOff != null || pendingAutoAvmHoldOff != null || lastAutoAvmSignals != null) {
                lastAutoAvmHoldOff = null
                pendingAutoAvmHoldOff = null
                lastAutoAvmSignals = null
                UniversalCanRepository.setSourceSignals("camd_auto_avm", emptySet())
            }
            syncKeepAvmWithConfigLocked(context, reason = "manual_config")
            return@withLock
        }

        val onSpeed = LauncherAppConfigStore.camdAutoAvmOnSpeed(context)
        val offSpeed = LauncherAppConfigStore.camdAutoAvmOffSpeed(context)

        val signals = if (onSpeed == 0) {
            emptySet()
        } else {
            setOf(MbCanSignal.CarSpeed)
        }
        if (lastAutoAvmSignals != signals) {
            lastAutoAvmSignals = signals
            UniversalCanRepository.setSourceSignals("camd_auto_avm", signals)
        }

        if (!CamdSocketClient.isInstalled(context)) return@withLock

        val connected = _status.value as? CamdConnectionStatus.Connected

        // > offSpeed: disable OEM AVM (holdOff = true, command "AVM ON")
        // < onSpeed (or gear == 'R' if onSpeed == 0): enable OEM AVM (holdOff = false, command "AVM OFF")
        val cameraActive = isCamdCameraActiveForAutoAvmDeferral()
        val decision = resolveAutoAvmTransition(
            speed = speed,
            activeGear = activeGear,
            onSpeed = onSpeed,
            offSpeed = offSpeed,
            lastAppliedHoldOff = lastAutoAvmHoldOff,
            pendingHoldOff = pendingAutoAvmHoldOff,
            isCameraActive = cameraActive,
            actualKeepAvm = connected?.keepAvm,
        )

        if (decision.deferred) {
            if (pendingAutoAvmHoldOff != decision.nextPendingHoldOff) {
                pendingAutoAvmHoldOff = decision.nextPendingHoldOff
                vad.dashing.tbox.DclLogRecorder.log(
                    "CAMD_AUTO_AVM",
                    "Deferred targetHoldOff=${decision.nextPendingHoldOff} until camera closes (speed=$speed km/h gear=$activeGear on<$onSpeed off>$offSpeed)"
                )
            }
            return@withLock
        }

        pendingAutoAvmHoldOff = decision.nextPendingHoldOff
        val targetHoldOff = decision.applyHoldOff
        if (targetHoldOff == null) {
            syncKeepAvmWithConfigLocked(context, reason = "hysteresis_config")
            return@withLock
        }

        val nowMs = SystemClock.elapsedRealtime()
        if (decision.isKeepAvmResync &&
            lastKeepAvmSyncAttemptHoldOff == targetHoldOff &&
            lastKeepAvmSyncAttemptAtMs > 0L &&
            (nowMs - lastKeepAvmSyncAttemptAtMs) in 0 until KEEP_AVM_RESYNC_COOLDOWN_MS
        ) {
            return@withLock
        }

        if (targetHoldOff == false && isRecorderBlockingStockAvmRestore(context, connected)) {
            vad.dashing.tbox.DclLogRecorder.log(
                "CAMD_AUTO_AVM",
                "Deferring AVM OFF until recorder stops (speed=$speed km/h gear=$activeGear)"
            )
            return@withLock
        }

        lastKeepAvmSyncAttemptHoldOff = targetHoldOff
        lastKeepAvmSyncAttemptAtMs = nowMs
        vad.dashing.tbox.DclLogRecorder.log(
            "CAMD_AUTO_AVM",
            if (decision.isKeepAvmResync) {
                "Keep-AVM resync: camd keep_avm=${if (connected?.keepAvm == true) 1 else 0}, speed=$speed km/h gear=$activeGear (on<$onSpeed, off>$offSpeed) -> targetHoldOff=$targetHoldOff"
            } else {
                "Speed=$speed km/h gear=$activeGear (on<$onSpeed, off>$offSpeed) -> targetHoldOff=$targetHoldOff"
            }
        )
        val res = setHoldStockAvm(context, targetHoldOff)
        if (isCamdCommandSuccessful(res)) {
            lastAutoAvmHoldOff = decision.nextLastAppliedHoldOff
        } else {
            vad.dashing.tbox.DclLogRecorder.log(
                "CAMD_AUTO_AVM",
                "Failed to apply targetHoldOff=$targetHoldOff (res=$res)",
            )
        }
        LauncherAppConfigStore.setCamdDisableStockAvm(context, targetHoldOff)
    }

    /**
     * Periodically polls `camd` via `STATUS` so external changes (e.g. toggling DVR recording
     * directly inside `vad.dashing.camd` or from another client) are reflected in DCL UI.
     */
    fun startStatusPolling(context: Context) {
        val appCtx = context.applicationContext
        appContext = appCtx
        if (statusPollingJob?.isActive == true) return

        statusPollingJob = scope.launch {
            while (isActive) {
                if (!CamdSocketClient.isInstalled(appCtx)) {
                    applyStatusUpdate(CamdConnectionStatus.NotInstalled, forceLog = false)
                    delay(STATUS_POLL_NOT_INSTALLED_INTERVAL_MS)
                    continue
                }
                refreshStatusInternal(
                    context = appCtx,
                    fetchPresets = _status.value !is CamdConnectionStatus.Connected,
                    forceLog = false,
                )
                if (LauncherAppConfigStore.camdRecorderEnabled(appCtx)) {
                    checkDvrAndAvmCoordination(appCtx)
                }
                delay(STATUS_POLL_INTERVAL_MS)
            }
        }
    }

    suspend fun refreshStatusNow(
        context: Context,
        fetchPresets: Boolean = true,
        forceLog: Boolean = true,
    ) {
        val appCtx = context.applicationContext
        appContext = appCtx
        refreshStatusInternal(
            context = appCtx,
            fetchPresets = fetchPresets,
            forceLog = forceLog,
        )
    }

    fun refreshStatus(
        context: Context,
        fetchPresets: Boolean = true,
        forceLog: Boolean = true,
    ) {
        val appCtx = context.applicationContext
        appContext = appCtx
        scope.launch {
            refreshStatusInternal(
                context = appCtx,
                fetchPresets = fetchPresets,
                forceLog = forceLog,
            )
        }
    }

    private const val PASSIVE_STATUS_REFRESH_COOLDOWN_MS = 1_500L
    private const val PASSIVE_PRESETS_REFRESH_COOLDOWN_MS = 15_000L

    @Volatile
    private var lastStatusRefreshCompletedAtMs: Long = 0L

    @Volatile
    private var lastPresetsFetchedAtMs: Long = 0L

    internal fun shouldSkipPassiveStatusRefresh(
        forceLog: Boolean,
        isConnected: Boolean,
        nowMs: Long,
        lastRefreshMs: Long,
        cooldownMs: Long = PASSIVE_STATUS_REFRESH_COOLDOWN_MS,
    ): Boolean {
        if (forceLog || !isConnected || lastRefreshMs <= 0L) return false
        return (nowMs - lastRefreshMs) in 0 until cooldownMs
    }

    internal fun shouldFetchPresetsForRefresh(
        requestedFetchPresets: Boolean,
        forceLog: Boolean,
        hasCachedPresets: Boolean,
        nowMs: Long,
        lastPresetsMs: Long,
        cooldownMs: Long = PASSIVE_PRESETS_REFRESH_COOLDOWN_MS,
    ): Boolean {
        if (!requestedFetchPresets) return false
        if (forceLog || !hasCachedPresets || lastPresetsMs <= 0L) return true
        return (nowMs - lastPresetsMs) >= cooldownMs || nowMs < lastPresetsMs
    }

    private suspend fun refreshStatusInternal(
        context: Context,
        fetchPresets: Boolean,
        forceLog: Boolean,
    ) {
        statusRefreshMutex.withLock {
            val nowMs = SystemClock.elapsedRealtime()
            val prevConnected = _status.value as? CamdConnectionStatus.Connected
            if (shouldSkipPassiveStatusRefresh(
                    forceLog = forceLog,
                    isConnected = prevConnected != null,
                    nowMs = nowMs,
                    lastRefreshMs = lastStatusRefreshCompletedAtMs,
                )
            ) {
                return
            }
            val existingPresets = prevConnected?.presets.orEmpty()
            val effectiveFetchPresets = shouldFetchPresetsForRefresh(
                requestedFetchPresets = fetchPresets,
                forceLog = forceLog,
                hasCachedPresets = existingPresets.isNotEmpty(),
                nowMs = nowMs,
                lastPresetsMs = lastPresetsFetchedAtMs,
            )
            val closeMutationSeqBefore = cameraWindowCloseMutationSeq
            val s = CamdSocketClient.checkStatus(
                context = context,
                fetchPresets = effectiveFetchPresets,
                existingPresets = existingPresets,
                logToRecorder = forceLog,
            )
            val finishedAtMs = SystemClock.elapsedRealtime()
            lastStatusRefreshCompletedAtMs = finishedAtMs
            if (effectiveFetchPresets && s is CamdConnectionStatus.Connected && s.presets.isNotEmpty()) {
                lastPresetsFetchedAtMs = finishedAtMs
            }
            applyStatusUpdate(
                s = s,
                forceLog = forceLog,
                preserveOpenWindowsIfStale = closeMutationSeqBefore != cameraWindowCloseMutationSeq,
            )
        }
    }

    internal data class CamdStatusLogSnapshot(
        val kind: String,
        val avmState: String? = null,
        val keepAvm: Boolean? = null,
        val recEnabled: Boolean? = null,
        val recActive: Boolean? = null,
        val recSos: Boolean? = null,
        val openWindows: List<Int> = emptyList(),
        val errorMessage: String? = null,
    )

    internal fun buildStatusLogSnapshot(status: CamdConnectionStatus): CamdStatusLogSnapshot =
        when (status) {
            CamdConnectionStatus.NotInstalled -> CamdStatusLogSnapshot(kind = "NotInstalled")
            is CamdConnectionStatus.NoConnection -> CamdStatusLogSnapshot(
                kind = "NoConnection",
                errorMessage = status.errorMessage,
            )
            is CamdConnectionStatus.Connected -> CamdStatusLogSnapshot(
                kind = "Connected",
                avmState = status.avmState,
                keepAvm = status.keepAvm,
                recEnabled = status.recEnabled,
                recActive = status.recActive,
                recSos = status.recSos,
                openWindows = status.openWindows,
            )
        }

    internal fun formatCamdStatusLogLine(status: CamdConnectionStatus): String =
        when (status) {
            CamdConnectionStatus.NotInstalled -> "NotInstalled"
            is CamdConnectionStatus.NoConnection -> "NoConnection(error=${status.errorMessage})"
            is CamdConnectionStatus.Connected -> {
                val keepAvmFlag = if (status.keepAvm) 1 else 0
                val recEnabledFlag = if (status.recEnabled) 1 else 0
                val recActiveFlag = if (status.recActive) 1 else 0
                val recSosFlag = if (status.recSos) 1 else 0
                "Connected(avm=${status.avmState}, keep_avm=$keepAvmFlag, " +
                    "rec_enabled=$recEnabledFlag, rec_active=$recActiveFlag, rec_sos=$recSosFlag, " +
                    "open=${status.openWindows}, presets=${status.presets.size})"
            }
        }

    internal fun shouldLogStatusUpdate(
        prevSnapshot: CamdStatusLogSnapshot?,
        nextSnapshot: CamdStatusLogSnapshot,
        forceLog: Boolean,
        activeLogSessionId: Long,
        lastLoggedSessionId: Long,
    ): Boolean {
        if (forceLog) return true
        if (prevSnapshot != nextSnapshot) return true
        return activeLogSessionId > 0L && activeLogSessionId != lastLoggedSessionId
    }

    private fun applyStatusUpdate(
        s: CamdConnectionStatus,
        forceLog: Boolean,
        preserveOpenWindowsIfStale: Boolean = false,
    ) {
        val effectiveStatus = if (preserveOpenWindowsIfStale && s is CamdConnectionStatus.Connected) {
            val currentOpenWindows = (_status.value as? CamdConnectionStatus.Connected)?.openWindows.orEmpty()
            s.copy(openWindows = currentOpenWindows)
        } else {
            s
        }
        val prev = _status.value
        if (effectiveStatus != prev) {
            _status.value = effectiveStatus
        }
        val prevSnapshot = lastStatusLogSnapshot
        val nextSnapshot = buildStatusLogSnapshot(effectiveStatus)
        val activeLogSessionId = vad.dashing.tbox.DclLogRecorder.currentSessionId()
        val snapshotChanged = prevSnapshot != nextSnapshot
        if (shouldLogStatusUpdate(
                prevSnapshot = prevSnapshot,
                nextSnapshot = nextSnapshot,
                forceLog = forceLog,
                activeLogSessionId = activeLogSessionId,
                lastLoggedSessionId = lastLoggedStatusSessionId,
            )
        ) {
            val reason = when {
                snapshotChanged -> "changed"
                activeLogSessionId > 0L && activeLogSessionId != lastLoggedStatusSessionId -> "session_snapshot"
                else -> "refresh"
            }
            vad.dashing.tbox.DclLogRecorder.log(
                "CAMD_STATUS",
                "$reason ${formatCamdStatusLogLine(effectiveStatus)}",
            )
            if (activeLogSessionId > 0L) {
                lastLoggedStatusSessionId = activeLogSessionId
            }
        }
        lastStatusLogSnapshot = nextSnapshot
        if (effectiveStatus is CamdConnectionStatus.Connected) {
            val physicalWindows = effectiveStatus.openWindows.map { getPhysicalCameraId(it) }
            val hasAllFour = listOf(CAMERA_ID_LEFT, CAMERA_ID_RIGHT, CAMERA_ID_FRONT, CAMERA_ID_REAR)
                .all { it in physicalWindows }
            _isDesktopCamerasOpen.value = hasAllFour
        }
    }

    private fun markWindowsClosedLocked(closedId: Int?) {
        cameraWindowCloseMutationSeq++
        val current = _status.value as? CamdConnectionStatus.Connected ?: return
        if (current.openWindows.isEmpty()) return
        val nextWindows = if (closedId == null) {
            emptyList()
        } else {
            current.openWindows.filterNot { it == closedId }
        }
        if (nextWindows != current.openWindows) {
            _status.value = current.copy(openWindows = nextWindows)
        }
    }

    suspend fun setHoldStockAvm(
        context: Context,
        holdOff: Boolean,
        refreshStatus: Boolean = true,
    ): Result<String> {
        lastKeepAvmSyncAttemptHoldOff = holdOff
        lastKeepAvmSyncAttemptAtMs = SystemClock.elapsedRealtime()
        val res = cameraOperationMutex.withLock {
            CamdSocketClient.setAvmHold(context, holdOff)
        }
        if (isCamdCommandSuccessful(res) && vad.dashing.tbox.assistant.AssistantTrainingRecorder.isRecording) {
            vad.dashing.tbox.assistant.AssistantTrainingRecorder.record(
                vad.dashing.tbox.assistant.LearnedAction.CameraAction(
                    if (holdOff) {
                        vad.dashing.tbox.assistant.LearnedAction.CAMERA_AVM_HOLD
                    } else {
                        vad.dashing.tbox.assistant.LearnedAction.CAMERA_AVM_RELEASE
                    },
                ),
            )
        }
        if (isCamdCommandSuccessful(res) && LauncherAppConfigStore.camdAutoDisableStockAvm(context)) {
            lastAutoAvmHoldOff = holdOff
            pendingAutoAvmHoldOff = null
        }
        if (refreshStatus) {
            refreshStatusNow(context, fetchPresets = false, forceLog = true)
        }
        return res
    }

    suspend fun setRecorderEnabled(
        context: Context,
        enabled: Boolean,
        updateUserPreference: Boolean = true,
    ): Result<String> {
        if (updateUserPreference && vad.dashing.tbox.assistant.AssistantTrainingRecorder.isRecording) {
            vad.dashing.tbox.assistant.AssistantTrainingRecorder.record(
                vad.dashing.tbox.assistant.LearnedAction.CameraAction(
                    if (enabled) {
                        vad.dashing.tbox.assistant.LearnedAction.CAMERA_REC_ON
                    } else {
                        vad.dashing.tbox.assistant.LearnedAction.CAMERA_REC_OFF
                    },
                ),
            )
        }
        val result = dvrCommandMutex.withLock {
            if (updateUserPreference) {
                LauncherAppConfigStore.setCamdRecorderEnabled(context, enabled)
            }
            if (!enabled) {
                avmVerificationJob?.cancel()
                avmVerificationJob = null
                dvrRetryJob?.cancel()
                dvrRetryJob = null
                cancelDvrStartDelay()
                return@withLock setRecorderEnabledLocked(
                    context = context,
                    enabled = false,
                    updateUserPreference = false,
                    refreshStatus = true,
                )
            }
            dvrRetryJob?.cancel()
            dvrRetryJob = null
            dvrStartAllowedAtMs = 0L
            Result.success("OK pending")
        }
        if (!enabled) {
            checkAutoAvmSpeed(
                context = context,
                speed = UniversalCanRepository.carSpeedState.value,
                activeGear = getCurrentActiveGear(),
            )
        } else {
            checkDvrAndAvmCoordination(context)
        }
        return result
    }

    private suspend fun setRecorderEnabledLocked(
        context: Context,
        enabled: Boolean,
        updateUserPreference: Boolean,
        refreshStatus: Boolean = true,
    ): Result<String> {
        if (updateUserPreference) {
            LauncherAppConfigStore.setCamdRecorderEnabled(context, enabled)
        }
        val res = CamdSocketClient.setRecorder(context, enabled)
        val succeeded = isCamdCommandSuccessful(res)
        lastRequestedRecording = enabled
        lastRequestedRecordingAtMs = SystemClock.elapsedRealtime()
        lastRequestedRecordingSucceeded = succeeded
        if (refreshStatus) {
            refreshStatusNow(context, fetchPresets = false, forceLog = true)
        }
        return res
    }

    suspend fun triggerRecorderSos(context: Context): Result<String> {
        val res = CamdSocketClient.triggerRecorderSos(context)
        if (res.isSuccess && vad.dashing.tbox.assistant.AssistantTrainingRecorder.isRecording) {
            vad.dashing.tbox.assistant.AssistantTrainingRecorder.record(
                vad.dashing.tbox.assistant.LearnedAction.CameraAction(
                    vad.dashing.tbox.assistant.LearnedAction.CAMERA_REC_SOS,
                ),
            )
        }
        refreshStatus(context)
        return res
    }

    fun check360Cameras(
        context: Context,
        speed: Float?,
        activeGear: Char?,
        pdc: LauncherPdcZones,
        isAvmActive: Boolean,
    ) {
        check360CamerasWithObstacle(
            context = context,
            speed = speed,
            activeGear = activeGear,
            hasObstacle = hasPhysicalPdcObstacle(pdc),
            isAvmActive = isAvmActive,
        )
    }

    internal enum class ReverseCameraLayout {
        NONE,
        ALL_360,
        REAR_ONLY,
    }

    internal data class RearOnlyReverseCommandPlan(
        val primaryCmd: String,
        val fallbackCmd: String?,
    )

    internal fun resolveReverseCameraLayout(
        reverseCamerasTriggered: Boolean,
        pdcCamerasTriggered: Boolean,
        reverseRearOnlyEnabled: Boolean,
    ): ReverseCameraLayout {
        return when {
            reverseCamerasTriggered && reverseRearOnlyEnabled -> ReverseCameraLayout.REAR_ONLY
            reverseCamerasTriggered || pdcCamerasTriggered -> ReverseCameraLayout.ALL_360
            else -> ReverseCameraLayout.NONE
        }
    }

    private fun check360CamerasWithObstacle(
        context: Context,
        speed: Float?,
        activeGear: Char?,
        hasObstacle: Boolean,
        isAvmActive: Boolean,
    ) {
        val disableStockAvm = LauncherAppConfigStore.camdDisableStockAvm(context)
        val reverseCamerasEnabled = LauncherAppConfigStore.camdReverseCameras(context)
        val reverseRearOnlyEnabled = LauncherAppConfigStore.camdReverseRearOnlyCamera(context)
        val reverseAnyEnabled = reverseCamerasEnabled || reverseRearOnlyEnabled
        val pdcCamerasEnabled = LauncherAppConfigStore.camdPdcCameras(context)
        val isInstalled = CamdSocketClient.isInstalled(context)

        if (!isInstalled || !disableStockAvm || isAvmActive) {
            pdcOffJob?.cancel()
            pdcOffJob = null
            reverseCamerasTriggered = false
            pdcCamerasTriggered = false
            lastLogged360State = null
            apply360CamerasState(context, ReverseCameraLayout.NONE)
            return
        }

        if (pdcCamerasEnabled) {
            LauncherAdasRepository.ensureActive()
        }

        reverseCamerasTriggered = resolveReverseCamerasTarget(
            currentTriggered = reverseCamerasTriggered,
            activeGear = activeGear,
            speed = speed,
            enabled = reverseAnyEnabled,
        )

        val pdcState = resolvePdcCamerasState(
            currentPdcTriggered = pdcCamerasTriggered,
            hasObstacle = hasObstacle,
            activeGear = activeGear,
            enabled = pdcCamerasEnabled,
        )

        if (pdcState.cancelTurnOff) {
            pdcOffJob?.cancel()
            pdcOffJob = null
        }

        pdcCamerasTriggered = pdcState.pdcTriggered

        if (pdcState.shouldScheduleTurnOff) {
            if (pdcOffJob?.isActive != true) {
                pdcOffJob = scope.launch {
                    delay(PDC_OFF_DELAY_MS)
                    if (!isActive) return@launch
                    pdcOffJob = null
                    pdcCamerasTriggered = false
                    val targetLayout = resolveReverseCameraLayout(
                        reverseCamerasTriggered = reverseCamerasTriggered,
                        pdcCamerasTriggered = false,
                        reverseRearOnlyEnabled = LauncherAppConfigStore.camdReverseRearOnlyCamera(context),
                    )
                    apply360CamerasState(context, targetLayout)
                    evaluateSideCameraState(context)
                }
            }
        }

        val targetLayout = resolveReverseCameraLayout(
            reverseCamerasTriggered = reverseCamerasTriggered,
            pdcCamerasTriggered = pdcCamerasTriggered,
            reverseRearOnlyEnabled = reverseRearOnlyEnabled,
        )
        val logKey = "$targetLayout:$reverseCamerasTriggered:$pdcCamerasTriggered:$activeGear"
        if (logKey != lastLogged360State) {
            lastLogged360State = logKey
            vad.dashing.tbox.DclLogRecorder.log(
                "CamdCameraRepository",
                "check360Cameras: targetLayout=$targetLayout (revTriggered=$reverseCamerasTriggered, pdcTriggered=$pdcCamerasTriggered, rearOnly=$reverseRearOnlyEnabled, gear=$activeGear, speed=$speed)"
            )
        }
        apply360CamerasState(context, targetLayout)
    }

    data class PdcCameraTransition(
        val pdcTriggered: Boolean,
        val shouldScheduleTurnOff: Boolean,
        val cancelTurnOff: Boolean,
    )

    internal fun resolvePdcCamerasState(
        currentPdcTriggered: Boolean,
        hasObstacle: Boolean,
        activeGear: Char?,
        enabled: Boolean,
    ): PdcCameraTransition {
        if (!enabled) {
            return PdcCameraTransition(
                pdcTriggered = false,
                shouldScheduleTurnOff = false,
                cancelTurnOff = true,
            )
        }

        if (hasObstacle) {
            return PdcCameraTransition(
                pdcTriggered = true,
                shouldScheduleTurnOff = false,
                cancelTurnOff = true,
            )
        }

        if (currentPdcTriggered) {
            if (activeGear == 'R') {
                return PdcCameraTransition(
                    pdcTriggered = true,
                    shouldScheduleTurnOff = false,
                    cancelTurnOff = true,
                )
            }
            return PdcCameraTransition(
                pdcTriggered = true,
                shouldScheduleTurnOff = true,
                cancelTurnOff = false,
            )
        }

        return PdcCameraTransition(
            pdcTriggered = false,
            shouldScheduleTurnOff = false,
            cancelTurnOff = false,
        )
    }

    internal val REVERSE_AVM_RETRY_DELAYS_MS = longArrayOf(1_500L, 3_000L, 5_000L)
    internal const val REVERSE_AVM_AFTER_AVM_OFF_SETTLE_MS = 400L

    @Volatile private var reverseAvmRetryJob: Job? = null
    @Volatile private var reverseAvmRetryExhaustedInCurrentReverse: Boolean = false
    internal var stockAvmLauncher: ((Context) -> Unit)? = null

    internal fun launchStockAvm(context: Context) {
        val custom = stockAvmLauncher
        if (custom != null) {
            custom.invoke(context)
            return
        }
        val targetCtx = vad.dashing.tbox.LauncherHomeActivityHolder.instance ?: context.applicationContext
        scope.launch(Dispatchers.Main.immediate) {
            try {
                vad.dashing.tbox.ui.launcher.launchLauncherAppFullscreen(targetCtx, "com.mengbo.avm")
            } catch (t: Throwable) {
                Log.e(TAG, "Failed to launch stock AVM com.mengbo.avm", t)
            }
        }
    }

    internal fun isStockAvmDisabledForSideCameras(
        disableStockAvm: Boolean,
        autoDisableStockAvm: Boolean,
    ): Boolean = disableStockAvm && !autoDisableStockAvm

    internal fun shouldCloseCamerasForStockAvm(
        disableStockAvm: Boolean,
        activeGear: Char?,
        speed: Float?,
        minSpeed: Float = 1f,
        minSpeedHysteresisKmh: Float = 0f,
    ): Boolean {
        if (disableStockAvm) return false
        val isBlockedGear = activeGear == 'R' || activeGear == 'P'
        val effectiveMinSpeed = if (minSpeed > 0f) minSpeed + minSpeedHysteresisKmh else minSpeed
        val isBelowMinSpeed = speed == null || speed < effectiveMinSpeed
        return isBlockedGear || isBelowMinSpeed
    }

    internal fun shouldTriggerReverseAvmRetry(
        disableStockAvm: Boolean,
        activeGear: Char?,
        isAvmActive: Boolean,
    ): Boolean {
        return activeGear == 'R' && !disableStockAvm && !isAvmActive
    }

    private suspend fun ensureCamdStockAvmReleasedForReverse(context: Context): Boolean {
        if (!CamdSocketClient.isInstalled(context)) return false
        var connected = _status.value as? CamdConnectionStatus.Connected
        if (connected == null) {
            refreshStatusNow(context, fetchPresets = false, forceLog = false)
            connected = _status.value as? CamdConnectionStatus.Connected
        }
        if (connected?.keepAvm != true) return false

        if (connected.recEnabled || connected.recActive) {
            vad.dashing.tbox.DclLogRecorder.log(
                "CAMD_CAMERA",
                "R gear active while camd DVR is active (rec_enabled=${connected.recEnabled}, rec_active=${connected.recActive}) -> stopping REC before AVM OFF",
            )
            setRecorderEnabled(context, enabled = false, updateUserPreference = false)
        }
        vad.dashing.tbox.DclLogRecorder.log(
            "CAMD_CAMERA",
            "R gear active while camd keep_avm=1 -> sending AVM OFF before launching stock AVM",
        )
        val res = setHoldStockAvm(context, holdOff = false, refreshStatus = true)
        return isCamdCommandSuccessful(res)
    }

    /**
     * Runs a bounded backoff sequence to invoke stock AVM while reverse gear is active and
     * stock AVM has not yet activated. Returns `true` if all retry attempts were exhausted
     * while [shouldContinue] still held.
     */
    internal suspend fun runReverseAvmRetrySequence(
        retryDelaysMs: LongArray = REVERSE_AVM_RETRY_DELAYS_MS,
        afterAvmOffSettleMs: Long = REVERSE_AVM_AFTER_AVM_OFF_SETTLE_MS,
        shouldContinue: () -> Boolean,
        ensureStockAvmReleased: suspend () -> Boolean,
        invokeStockAvm: (attempt: Int, totalAttempts: Int, delayMs: Long) -> Unit,
        onExhausted: (totalAttempts: Int) -> Unit = {},
        delayFn: suspend (Long) -> Unit = { delay(it) },
    ): Boolean {
        if (!shouldContinue()) return false
        // If camd is holding stock AVM off (keep_avm=1), release it immediately so OEM AVM can
        // open on its own before the first retry delay elapses.
        ensureStockAvmReleased()
        if (!shouldContinue()) return false

        for ((index, waitMs) in retryDelaysMs.withIndex()) {
            if (!shouldContinue()) return false
            delayFn(waitMs)
            if (!shouldContinue()) return false
            val releasedNow = ensureStockAvmReleased()
            if (releasedNow) {
                delayFn(afterAvmOffSettleMs)
                if (!shouldContinue()) return false
            }
            invokeStockAvm(index + 1, retryDelaysMs.size, waitMs)
        }

        if (shouldContinue()) {
            onExhausted(retryDelaysMs.size)
            return true
        }
        return false
    }

    internal fun checkReverseAvmRetry(context: Context, activeGear: Char?, isAvmActive: Boolean) {
        val disableStockAvm = LauncherAppConfigStore.camdDisableStockAvm(context)
        if (!shouldTriggerReverseAvmRetry(disableStockAvm, activeGear, isAvmActive)) {
            reverseAvmRetryExhaustedInCurrentReverse = false
            reverseAvmRetryJob?.cancel()
            reverseAvmRetryJob = null
            return
        }

        if (reverseAvmRetryExhaustedInCurrentReverse || reverseAvmRetryJob?.isActive == true) return

        reverseAvmRetryJob = scope.launch {
            val shouldContinueNow = {
                isActive && shouldTriggerReverseAvmRetry(
                    disableStockAvm = LauncherAppConfigStore.camdDisableStockAvm(context),
                    activeGear = getCurrentActiveGear(),
                    isAvmActive = LauncherAvmRepository.isAvmActive.value,
                )
            }

            val hadActiveCameras = hasActiveCameras() ||
                sideCameraReconciler.hasActiveOrPendingWork() ||
                manualTestSideCameraJob?.isActive == true ||
                desktopOperationJob?.isActive == true ||
                reverseCamerasJob?.isActive == true

            if (hadActiveCameras) {
                closeAll(context)
                if (shouldContinueNow()) {
                    val releasedNow = ensureCamdStockAvmReleasedForReverse(context)
                    if (releasedNow) {
                        delay(REVERSE_AVM_AFTER_AVM_OFF_SETTLE_MS)
                    }
                    if (shouldContinueNow()) {
                        vad.dashing.tbox.DclLogRecorder.log(
                            "CAMD_CAMERA",
                            "Cameras closed in R gear, invoking stock AVM immediately",
                        )
                        launchStockAvm(context)
                    }
                }
            }

            val exhausted = runReverseAvmRetrySequence(
                shouldContinue = shouldContinueNow,
                ensureStockAvmReleased = { ensureCamdStockAvmReleasedForReverse(context) },
                invokeStockAvm = { attempt, totalAttempts, waitMs ->
                    vad.dashing.tbox.DclLogRecorder.log(
                        "CAMD_CAMERA",
                        "R gear active but stock AVM not active -> retrying stock AVM call (attempt $attempt/$totalAttempts after ${waitMs}ms)",
                    )
                    launchStockAvm(context)
                },
                onExhausted = { totalAttempts ->
                    vad.dashing.tbox.DclLogRecorder.log(
                        "CAMD_CAMERA",
                        "R gear stock AVM retry limit reached ($totalAttempts attempts); pausing retries until next R transition",
                    )
                },
            )
            if (exhausted) {
                reverseAvmRetryExhaustedInCurrentReverse = true
            }
        }
    }

    internal fun checkReverseGearCameras(context: Context, speed: Float?, activeGear: Char?) {
        vad.dashing.tbox.DclLogRecorder.log(
            "CamdCameraRepository",
            "checkReverseGearCameras: speed=$speed activeGear=$activeGear"
        )
        val pdc = vad.dashing.tbox.ui.launcher.LauncherDevVehicleState.adasStateOrNull()?.pdc
            ?: LauncherAdasRepository.state.value.pdc
        val isAvmActive = LauncherAvmRepository.isAvmActive.value
        check360Cameras(context, speed, activeGear, pdc, isAvmActive)
        checkReverseAvmRetry(context, activeGear, isAvmActive)
    }

    internal fun resolveReverseCamerasTarget(
        currentTriggered: Boolean,
        activeGear: Char?,
        speed: Float?,
        enabled: Boolean,
    ): Boolean {
        if (!enabled) return false

        if (activeGear == 'R') {
            return true
        }

        if (currentTriggered) {
            if (activeGear == 'P') {
                return false
            }
            val s = speed ?: 0f
            return s < 15f
        }

        return false
    }

    private fun apply360CamerasState(context: Context, targetLayout: ReverseCameraLayout) {
        if (targetLayout == ReverseCameraLayout.NONE) {
            if (_isReverseCamerasOpen.value || reverseCamerasJob?.isActive == true) {
                pendingReverseCameraLayout = ReverseCameraLayout.NONE
                reverseCamerasJob?.cancel()
                reverseCamerasJob = scope.launch {
                    closeReverseCameras(context)
                }
            }
            return
        }

        if (_isReverseCamerasOpen.value &&
            activeReverseCameraLayout == targetLayout &&
            reverseCamerasJob?.isActive != true
        ) {
            return
        }
        if (reverseCamerasJob?.isActive == true && pendingReverseCameraLayout == targetLayout) {
            return
        }

        vad.dashing.tbox.DclLogRecorder.log(
            "CamdCameraRepository",
            "apply360CamerasState: targetLayout=$targetLayout activeLayout=$activeReverseCameraLayout currentOpen=${_isReverseCamerasOpen.value}"
        )

        val needsCloseBeforeOpen = _isReverseCamerasOpen.value ||
            (reverseCamerasJob?.isActive == true && pendingReverseCameraLayout != targetLayout)
        if (reverseCamerasJob?.isActive == true) {
            reverseCamerasJob?.cancel()
        }
        pendingReverseCameraLayout = targetLayout

        sideCameraReconciler.clearDesired(immediateClose = true)
        manualTestSideCameraJob?.cancel()
        val active = _activeTurnSignalCamera.value
        _activeTurnSignalCamera.value = null
        _activeTurnSignalSide.value = null
        _activeIsLowSpeed = false
        _activeTurnSignalIsLowSpeed.value = false
        _isCornerTurnSignalOpening.value = false

        reverseCamerasJob = scope.launch {
            if (active != null) {
                closeCamera(context, active, clearSideState = true)
                sideCameraReconciler.onExternalClosedAll()
            } else if (needsCloseBeforeOpen) {
                closeReverseCamerasForSwitch(context)
            }
            openReverseCameras(context, targetLayout)
        }
    }

    private suspend fun closeReverseCamerasForSwitch(context: Context) = cameraOperationMutex.withLock {
        vad.dashing.tbox.DclLogRecorder.log("CamdCameraRepository", "closeReverseCamerasForSwitch: sending CLOSE")
        val res = CamdSocketClient.sendCommand("CLOSE")
        if (res.isFailure) {
            CamdSocketClient.sendCommandWithWakeup(context, "CLOSE")
        }
        markWindowsClosedLocked(null)
        _isReverseCamerasOpen.value = false
        activeReverseCameraLayout = ReverseCameraLayout.NONE
    }

    private suspend fun openReverseCameras(
        context: Context,
        layout: ReverseCameraLayout,
    ) = cameraOperationMutex.withLock {
        val screen = LauncherEmbeddedBoundsState.screenBounds
        val dispW = (screen?.width()?.takeIf { it > 0 } ?: 1920).toFloat()
        val dispH = (screen?.height()?.takeIf { it > 0 } ?: 1080).toFloat()

        val appRect = LauncherEmbeddedBoundsState.fullWidthBounds()
            ?: LauncherEmbeddedBoundsState.embeddedBounds()
            ?: Rect(0, 51, 1920, 998)

        var successCount = 0
        when (layout) {
            ReverseCameraLayout.REAR_ONLY -> {
                val plan = buildRearOnlyReverseCommandPlan(context, appRect, dispW, dispH)
                vad.dashing.tbox.DclLogRecorder.log(
                    "CamdCameraRepository",
                    "openReverseCameras(REAR_ONLY): primary='${plan.primaryCmd}' fallback='${plan.fallbackCmd}' bounds=$appRect"
                )
                val res = CamdSocketClient.sendCommandWithWakeup(context, plan.primaryCmd)
                val responseText = res.getOrNull().orEmpty()
                val primarySuccess = res.isSuccess && CamdSocketClient.isSuccessResponse(responseText)
                vad.dashing.tbox.DclLogRecorder.log(
                    "CamdCameraRepository",
                    "openReverseCameras(REAR_ONLY): cmd='${plan.primaryCmd}' success=$primarySuccess resp='$responseText' err=${res.exceptionOrNull()?.message}"
                )
                if (primarySuccess) {
                    successCount = 1
                } else {
                    Log.w(TAG, "Failed reverse rear-only command '${plan.primaryCmd}': $responseText err=${res.exceptionOrNull()?.message}")
                    val fallback = plan.fallbackCmd
                    if (fallback != null) {
                        val fbRes = CamdSocketClient.sendCommand(fallback)
                        val fbText = fbRes.getOrNull().orEmpty()
                        val fbSuccess = fbRes.isSuccess && CamdSocketClient.isSuccessResponse(fbText)
                        vad.dashing.tbox.DclLogRecorder.log(
                            "CamdCameraRepository",
                            "openReverseCameras(REAR_ONLY): fallback='$fallback' success=$fbSuccess resp='$fbText' err=${fbRes.exceptionOrNull()?.message}"
                        )
                        if (fbSuccess) {
                            successCount = 1
                        }
                    }
                }
            }
            ReverseCameraLayout.ALL_360 -> {
                val commands = build360CameraCommands(context, appRect, dispW, dispH)
                vad.dashing.tbox.DclLogRecorder.log(
                    "CamdCameraRepository",
                    "openReverseCameras(ALL_360): commands=$commands bounds=$appRect"
                )
                if (commands.isEmpty()) {
                    _isReverseCamerasOpen.value = false
                    activeReverseCameraLayout = ReverseCameraLayout.NONE
                    pendingReverseCameraLayout = ReverseCameraLayout.NONE
                    return@withLock
                }

                for ((idx, cmd) in commands.withIndex()) {
                    val res = if (idx == 0) {
                        CamdSocketClient.sendCommandWithWakeup(context, cmd)
                    } else {
                        CamdSocketClient.sendCommand(cmd)
                    }
                    val responseText = res.getOrNull().orEmpty()
                    val isSuccess = res.isSuccess && CamdSocketClient.isSuccessResponse(responseText)
                    vad.dashing.tbox.DclLogRecorder.log(
                        "CamdCameraRepository",
                        "openReverseCameras: cmd='$cmd' success=$isSuccess resp='$responseText' err=${res.exceptionOrNull()?.message}"
                    )
                    if (isSuccess) {
                        successCount++
                    } else {
                        Log.w(TAG, "Failed reverse camera command '$cmd': $responseText err=${res.exceptionOrNull()?.message}")
                    }
                }
            }
            ReverseCameraLayout.NONE -> Unit
        }

        _isReverseCamerasOpen.value = (successCount > 0)
        activeReverseCameraLayout = if (successCount > 0) layout else ReverseCameraLayout.NONE
        pendingReverseCameraLayout = ReverseCameraLayout.NONE
    }

    private suspend fun closeReverseCameras(context: Context) {
        cameraOperationMutex.withLock {
            vad.dashing.tbox.DclLogRecorder.log("CamdCameraRepository", "closeReverseCameras: sending CLOSE")
            val res = CamdSocketClient.sendCommand("CLOSE")
            if (res.isFailure) {
                CamdSocketClient.sendCommandWithWakeup(context, "CLOSE")
            }
            markWindowsClosedLocked(null)
            _isReverseCamerasOpen.value = false
            activeReverseCameraLayout = ReverseCameraLayout.NONE
            pendingReverseCameraLayout = ReverseCameraLayout.NONE
            LauncherCar3DModelTrigger.notifyReverseCamerasClosed()
        }
        flushPendingAutoAvmIfIdle(context)
    }

    internal fun buildRearOnlyReverseCommandPlan(
        context: Context,
        appRect: Rect,
        dispW: Float,
        dispH: Float,
    ): RearOnlyReverseCommandPlan {
        val connectedPresets = (_status.value as? CamdConnectionStatus.Connected)?.presets
        val udBottomPreset = LauncherAppConfigStore.camdWidgetUdBottomPreset(context)
        return resolveRearOnlyReverseCommandPlan(
            presetName = udBottomPreset,
            connectedPresets = connectedPresets,
            leftEdge = appRect.left.toFloat(),
            topEdge = appRect.top.toFloat(),
            rightEdge = appRect.right.toFloat(),
            bottomEdge = appRect.bottom.toFloat(),
            dispW = dispW,
            dispH = dispH,
        )
    }

    internal fun resolveRearOnlyReverseCommandPlan(
        presetName: String,
        connectedPresets: List<CamdPreset>?,
        leftEdge: Float,
        topEdge: Float,
        rightEdge: Float,
        bottomEdge: Float,
        dispW: Float,
        dispH: Float,
    ): RearOnlyReverseCommandPlan {
        val safeDispW = dispW.coerceAtLeast(1f)
        val safeDispH = dispH.coerceAtLeast(1f)
        val x = leftEdge / safeDispW
        val y = topEdge / safeDispH
        val w = (rightEdge - leftEdge) / safeDispW
        val h = (bottomEdge - topEdge) / safeDispH

        val trimmed = presetName.trim()
        val numId = trimmed.toIntOrNull()
        val fallbackCmd = formatCmd(CAMERA_ID_REAR, x, y, w, h)
        return when {
            numId != null -> RearOnlyReverseCommandPlan(
                primaryCmd = formatCmd(numId, x, y, w, h),
                fallbackCmd = null,
            )
            trimmed.isNotEmpty() && (connectedPresets == null || connectedPresets.any { it.name == trimmed }) -> {
                RearOnlyReverseCommandPlan(
                    primaryCmd = formatPresetCmd(trimmed, x, y, w, h),
                    fallbackCmd = fallbackCmd,
                )
            }
            else -> RearOnlyReverseCommandPlan(
                primaryCmd = fallbackCmd,
                fallbackCmd = null,
            )
        }
    }

    internal fun build360CameraCommands(
        context: Context,
        appRect: Rect,
        dispW: Float,
        dispH: Float,
    ): List<String> {
        val leftEdge = appRect.left.toFloat()
        val rightEdge = appRect.right.toFloat()
        val topEdge = appRect.top.toFloat()
        val bottomEdge = appRect.bottom.toFloat()

        val appWidth = rightEdge - leftEdge
        val appHeight = bottomEdge - topEdge

        val connectedPresets = (_status.value as? CamdConnectionStatus.Connected)?.presets

        val lrLeftPreset = LauncherAppConfigStore.camdWidgetLrLeftPreset(context).trim()
        val lrRightPreset = LauncherAppConfigStore.camdWidgetLrRightPreset(context).trim()
        val udTopPreset = LauncherAppConfigStore.camdWidgetUdTopPreset(context).trim()
        val udBottomPreset = LauncherAppConfigStore.camdWidgetUdBottomPreset(context).trim()

        fun buildCameraCommand(presetName: String, fallbackCamId: Int, x: Float, y: Float, w: Float, h: Float): String {
            val numId = presetName.toIntOrNull()
            return when {
                numId != null -> formatCmd(numId, x, y, w, h)
                presetName.isNotEmpty() && connectedPresets?.any { it.name == presetName } == true ->
                    formatPresetCmd(presetName, x, y, w, h)
                else -> formatCmd(fallbackCamId, x, y, w, h)
            }
        }

        val colLeftX1 = leftEdge
        val colLeftX2 = leftEdge + appWidth * 0.25f

        val colRightX1 = rightEdge - appWidth * 0.25f
        val colRightX2 = rightEdge

        val colMidX1 = colLeftX2
        val colMidX2 = colRightX1
        val midY = topEdge + (appHeight / 2f)

        val leftX = colLeftX1 / dispW
        val leftY = topEdge / dispH
        val leftW = (colLeftX2 - colLeftX1) / dispW
        val leftH = appHeight / dispH

        val rightX = colRightX1 / dispW
        val rightY = topEdge / dispH
        val rightW = (colRightX2 - colRightX1) / dispW
        val rightH = appHeight / dispH

        val frontX = colMidX1 / dispW
        val frontY = topEdge / dispH
        val frontW = (colMidX2 - colMidX1) / dispW
        val frontH = (midY - topEdge) / dispH

        val rearX = colMidX1 / dispW
        val rearY = midY / dispH
        val rearW = (colMidX2 - colMidX1) / dispW
        val rearH = (bottomEdge - midY) / dispH

        val leftCmd = buildCameraCommand(lrLeftPreset, CAMERA_ID_LEFT, leftX, leftY, leftW, leftH)
        val rightCmd = buildCameraCommand(lrRightPreset, CAMERA_ID_RIGHT, rightX, rightY, rightW, rightH)
        val frontCmd = buildCameraCommand(udTopPreset, CAMERA_ID_FRONT, frontX, frontY, frontW, frontH)
        val rearCmd = buildCameraCommand(udBottomPreset, CAMERA_ID_REAR, rearX, rearY, rearW, rearH)

        return listOf(leftCmd, rightCmd, frontCmd, rearCmd)
    }

    /**
     * Toggles 4 desktop cameras in the desktop / app window area:
     * - Left camera (#4) on the left
     * - Right camera (#5) on the right
     * - Front (#8) & Rear (#9) in the middle up to half height
     */
    fun toggleDesktopCameras(context: Context) {
        val installed = CamdSocketClient.isInstalled(context)
        if (vad.dashing.tbox.assistant.AssistantTrainingRecorder.isRecording) {
            vad.dashing.tbox.assistant.AssistantTrainingRecorder.record(
                vad.dashing.tbox.assistant.LearnedAction.CameraAction(
                    if (_isDesktopCamerasOpen.value) {
                        vad.dashing.tbox.assistant.LearnedAction.CAMERA_CLOSE_ALL
                    } else {
                        vad.dashing.tbox.assistant.LearnedAction.CAMERA_DESKTOP_TOGGLE
                    },
                ),
            )
        }
        vad.dashing.tbox.DclLogRecorder.log(
            "CamdCameraRepository",
            "toggleDesktopCameras: isDesktopOpen=${_isDesktopCamerasOpen.value} isInstalled=$installed"
        )
        desktopOperationJob?.cancel()
        desktopOperationJob = scope.launch {
            if (_isDesktopCamerasOpen.value) {
                closeAll(context)
                _isDesktopCamerasOpen.value = false
            } else {
                openDesktopCameras(context)
            }
        }
    }

    fun hasActiveCameras(): Boolean =
        _isDesktopCamerasOpen.value ||
            _activeWidgetCameraMode.value != CamdWidgetCameraMode.NONE ||
            _isReverseCamerasOpen.value ||
            _activeTurnSignalCamera.value != null ||
            _activeTurnSignalSide.value != null ||
            sideCameraReconciler.hasActiveOrPendingCamera() ||
            ((_status.value as? CamdConnectionStatus.Connected)?.openWindows?.isNotEmpty() == true)

    /**
     * Closes any active Camd cameras (desktop 4-camera grid, side cameras, or test cameras).
     */
    fun closeAllIfOpen(context: Context) {
        if (!CamdSocketClient.isInstalled(context)) return
        if (hasActiveCameras() ||
            desktopOperationJob?.isActive == true ||
            sideCameraReconciler.hasActiveOrPendingWork() ||
            manualTestSideCameraJob?.isActive == true ||
            reverseCamerasJob?.isActive == true
        ) {
            vad.dashing.tbox.DclLogRecorder.log(
                "CamdCameraRepository",
                "closeAllIfOpen: closing cameras (active=${hasActiveCameras()})"
            )
            desktopOperationJob?.cancel()
            sideCameraReconciler.clearDesired(immediateClose = true)
            manualTestSideCameraJob?.cancel()
            reverseCamerasJob?.cancel()
            desktopOperationJob = scope.launch {
                closeAll(context)
            }
        }
    }

    /**
     * Closes desktop cameras if they are currently active.
     */
    fun closeDesktopCamerasIfOpen(context: Context) {
        closeAllIfOpen(context)
    }

    /**
     * Toggles cameras requested by the floating camera widget (Left/Right, Up/Down, 360).
     */
    fun toggleWidgetCameras(context: Context, mode: CamdWidgetCameraMode) {
        val appCtx = context.applicationContext
        appContext = appCtx
        val isInstalled = CamdSocketClient.isInstalled(appCtx)
        vad.dashing.tbox.DclLogRecorder.log(
            "CamdCameraRepository",
            "toggleWidgetCameras: mode=$mode activeMode=${_activeWidgetCameraMode.value} isInstalled=$isInstalled"
        )
        if (!isInstalled) return

        if (_activeWidgetCameraMode.value == mode) {
            if (vad.dashing.tbox.assistant.AssistantTrainingRecorder.isRecording) {
                vad.dashing.tbox.assistant.AssistantTrainingRecorder.record(
                    vad.dashing.tbox.assistant.LearnedAction.CameraAction(
                        vad.dashing.tbox.assistant.LearnedAction.CAMERA_CLOSE_ALL,
                    ),
                )
            }
            closeAllIfOpen(appCtx)
            return
        }
        if (vad.dashing.tbox.assistant.AssistantTrainingRecorder.isRecording) {
            val act = when (mode) {
                CamdWidgetCameraMode.ALL_360 -> vad.dashing.tbox.assistant.LearnedAction.CAMERA_WIDGET_ALL_360
                CamdWidgetCameraMode.LEFT_RIGHT -> vad.dashing.tbox.assistant.LearnedAction.CAMERA_WIDGET_LEFT_RIGHT
                CamdWidgetCameraMode.UP_DOWN -> vad.dashing.tbox.assistant.LearnedAction.CAMERA_WIDGET_UP_DOWN
                CamdWidgetCameraMode.NONE -> null
            }
            if (act != null) {
                vad.dashing.tbox.assistant.AssistantTrainingRecorder.record(
                    vad.dashing.tbox.assistant.LearnedAction.CameraAction(act),
                )
            }
        }

        desktopOperationJob?.cancel()
        sideCameraReconciler.clearDesired(immediateClose = true)
        manualTestSideCameraJob?.cancel()
        desktopOperationJob = scope.launch {
            closeAll(appCtx)
            openWidgetCameras(appCtx, mode)
            evaluateSideCameraState(appCtx)
        }
    }

    private suspend fun openWidgetCameras(context: Context, mode: CamdWidgetCameraMode) = cameraOperationMutex.withLock {
        val screen = LauncherEmbeddedBoundsState.screenBounds
        val dispW = (screen?.width()?.takeIf { it > 0 } ?: 1920).toFloat()
        val dispH = (screen?.height()?.takeIf { it > 0 } ?: 1080).toFloat()

        val appRect = LauncherEmbeddedBoundsState.embeddedBounds()
            ?: Rect(344, 51, 1920, 998)

        val leftEdge = appRect.left.toFloat()
        val rightEdge = appRect.right.toFloat()
        val topEdge = appRect.top.toFloat()
        val bottomEdge = appRect.bottom.toFloat()

        val appWidth = rightEdge - leftEdge
        val appHeight = bottomEdge - topEdge

        val connectedPresets = (_status.value as? CamdConnectionStatus.Connected)?.presets

        val lrLeftPreset = LauncherAppConfigStore.camdWidgetLrLeftPreset(context).trim()
        val lrRightPreset = LauncherAppConfigStore.camdWidgetLrRightPreset(context).trim()
        val udTopPreset = LauncherAppConfigStore.camdWidgetUdTopPreset(context).trim()
        val udBottomPreset = LauncherAppConfigStore.camdWidgetUdBottomPreset(context).trim()

        fun buildCameraCommand(presetName: String, fallbackCamId: Int, x: Float, y: Float, w: Float, h: Float): String {
            val numId = presetName.toIntOrNull()
            return when {
                numId != null -> formatCmd(numId, x, y, w, h)
                presetName.isNotEmpty() && connectedPresets?.any { it.name == presetName } == true ->
                    formatPresetCmd(presetName, x, y, w, h)
                else -> formatCmd(fallbackCamId, x, y, w, h)
            }
        }

        val commands = when (mode) {
            CamdWidgetCameraMode.LEFT_RIGHT -> {
                // Splits width exactly in half: left 50%, right 50%, full height
                val halfW = appWidth / 2f
                val leftX = leftEdge / dispW
                val leftY = topEdge / dispH
                val leftW = halfW / dispW
                val leftH = appHeight / dispH

                val rightX = (leftEdge + halfW) / dispW
                val rightY = topEdge / dispH
                val rightW = halfW / dispW
                val rightH = appHeight / dispH

                val leftCmd = buildCameraCommand(lrLeftPreset, CAMERA_ID_LEFT, leftX, leftY, leftW, leftH)
                val rightCmd = buildCameraCommand(lrRightPreset, CAMERA_ID_RIGHT, rightX, rightY, rightW, rightH)
                listOf(leftCmd, rightCmd)
            }
            CamdWidgetCameraMode.UP_DOWN -> {
                // Splits height exactly in half: front (top) 50%, rear (bottom) 50%, full width
                val halfH = appHeight / 2f
                val frontX = leftEdge / dispW
                val frontY = topEdge / dispH
                val frontW = appWidth / dispW
                val frontH = halfH / dispH

                val rearX = leftEdge / dispW
                val rearY = (topEdge + halfH) / dispH
                val rearW = appWidth / dispW
                val rearH = halfH / dispH

                val frontCmd = buildCameraCommand(udTopPreset, CAMERA_ID_FRONT, frontX, frontY, frontW, frontH)
                val rearCmd = buildCameraCommand(udBottomPreset, CAMERA_ID_REAR, rearX, rearY, rearW, rearH)
                listOf(frontCmd, rearCmd)
            }
            CamdWidgetCameraMode.ALL_360 -> {
                build360CameraCommands(context, appRect, dispW, dispH)
            }
            CamdWidgetCameraMode.NONE -> emptyList()
        }

        if (commands.isEmpty()) {
            vad.dashing.tbox.DclLogRecorder.log("CamdCameraRepository", "openWidgetCameras: mode=$mode has empty commands")
            _activeWidgetCameraMode.value = CamdWidgetCameraMode.NONE
            return@withLock
        }
        vad.dashing.tbox.DclLogRecorder.log("CamdCameraRepository", "openWidgetCameras: mode=$mode commands=$commands")

        var successCount = 0
        for ((idx, cmd) in commands.withIndex()) {
            val res = if (idx == 0) {
                CamdSocketClient.sendCommandWithWakeup(context, cmd)
            } else {
                CamdSocketClient.sendCommand(cmd)
            }
            val responseText = res.getOrNull().orEmpty()
            val isSuccess = res.isSuccess && CamdSocketClient.isSuccessResponse(responseText)
            vad.dashing.tbox.DclLogRecorder.log(
                "CamdCameraRepository",
                "openWidgetCameras: cmd='$cmd' success=$isSuccess resp='$responseText' err=${res.exceptionOrNull()?.message}"
            )
            if (isSuccess) {
                successCount++
            } else {
                Log.w(TAG, "Failed widget command '$cmd': $responseText err=${res.exceptionOrNull()?.message}")
            }
        }

        if (successCount > 0) {
            _activeWidgetCameraMode.value = mode
            _isDesktopCamerasOpen.value = (mode == CamdWidgetCameraMode.ALL_360)
        } else {
            _activeWidgetCameraMode.value = CamdWidgetCameraMode.NONE
        }
    }

    private suspend fun openDesktopCameras(context: Context) = cameraOperationMutex.withLock {
        val screen = LauncherEmbeddedBoundsState.screenBounds
        val dispW = (screen?.width()?.takeIf { it > 0 } ?: 1920).toFloat()
        val dispH = (screen?.height()?.takeIf { it > 0 } ?: 1080).toFloat()

        val appRect = LauncherEmbeddedBoundsState.embeddedBounds()
            ?: Rect(344, 51, 1920, 998)

        val leftEdge = appRect.left.toFloat()
        val rightEdge = appRect.right.toFloat()
        val topEdge = appRect.top.toFloat()
        val bottomEdge = appRect.bottom.toFloat()

        val appWidth = rightEdge - leftEdge
        val appHeight = bottomEdge - topEdge
        val midY = topEdge + (appHeight / 2f)

        // Geometry:
        // Left camera takes left 30% of app area
        val colLeftX1 = leftEdge
        val colLeftX2 = leftEdge + appWidth * 0.30f

        // Right camera takes right 30% of app area
        val colRightX1 = rightEdge - appWidth * 0.30f
        val colRightX2 = rightEdge

        // Middle column takes remaining 40%
        val colMidX1 = colLeftX2
        val colMidX2 = colRightX1

        // 1. Left Camera (#4)
        val leftX = colLeftX1 / dispW
        val leftY = topEdge / dispH
        val leftW = (colLeftX2 - colLeftX1) / dispW
        val leftH = appHeight / dispH

        // 2. Right Camera (#5)
        val rightX = colRightX1 / dispW
        val rightY = topEdge / dispH
        val rightW = (colRightX2 - colRightX1) / dispW
        val rightH = appHeight / dispH

        // 3. Front Camera (#8) - upper half of middle column
        val frontX = colMidX1 / dispW
        val frontY = topEdge / dispH
        val frontW = (colMidX2 - colMidX1) / dispW
        val frontH = (midY - topEdge) / dispH

        // 4. Rear Camera (#9) - lower half of middle column
        val rearX = colMidX1 / dispW
        val rearY = midY / dispH
        val rearW = (colMidX2 - colMidX1) / dispW
        val rearH = (bottomEdge - midY) / dispH

        val commands = listOf(
            formatCmd(CAMERA_ID_LEFT, leftX, leftY, leftW, leftH),
            formatCmd(CAMERA_ID_RIGHT, rightX, rightY, rightW, rightH),
            formatCmd(CAMERA_ID_FRONT, frontX, frontY, frontW, frontH),
            formatCmd(CAMERA_ID_REAR, rearX, rearY, rearW, rearH),
        )
        vad.dashing.tbox.DclLogRecorder.log(
            "CamdCameraRepository",
            "openDesktopCameras: commands=$commands bounds=$appRect"
        )

        var successCount = 0
        for ((idx, cmd) in commands.withIndex()) {
            val res = if (idx == 0) {
                // First command wakes up service if sleeping
                CamdSocketClient.sendCommandWithWakeup(context, cmd)
            } else {
                CamdSocketClient.sendCommand(cmd)
            }
            val responseText = res.getOrNull().orEmpty()
            val isSuccess = res.isSuccess && CamdSocketClient.isSuccessResponse(responseText)
            vad.dashing.tbox.DclLogRecorder.log(
                "CamdCameraRepository",
                "openDesktopCameras: cmd='$cmd' success=$isSuccess resp='$responseText' err=${res.exceptionOrNull()?.message}"
            )
            if (isSuccess) {
                successCount++
            } else {
                Log.w(TAG, "Failed command '$cmd': $responseText err=${res.exceptionOrNull()?.message}")
            }
        }

        _isDesktopCamerasOpen.value = (successCount > 0)
    }

    suspend fun closeAll(context: Context) {
        vad.dashing.tbox.DclLogRecorder.log("CamdCameraRepository", "closeAll")
        steerOffJob?.cancel()
        steerOffJob = null
        pdcOffJob?.cancel()
        pdcOffJob = null
        sideCameraReconciler.clearDesired(immediateClose = true)
        manualTestSideCameraJob?.cancel()
        reverseCamerasJob?.cancel()
        cameraOperationMutex.withLock {
            val res = CamdSocketClient.sendCommand("CLOSE")
            if (res.isFailure) {
                CamdSocketClient.sendCommandWithWakeup(context, "CLOSE")
            }
            markWindowsClosedLocked(null)
            _isDesktopCamerasOpen.value = false
            _activeWidgetCameraMode.value = CamdWidgetCameraMode.NONE
            _isReverseCamerasOpen.value = false
            activeReverseCameraLayout = ReverseCameraLayout.NONE
            pendingReverseCameraLayout = ReverseCameraLayout.NONE
            reverseCamerasTriggered = false
            pdcCamerasTriggered = false
            _activeIsLowSpeed = false
            _activeTurnSignalIsLowSpeed.value = false
            _isCornerTurnSignalOpening.value = false
            _activeTurnSignalCamera.value = null
            _activeTurnSignalSide.value = null
            sideCameraReconciler.onExternalClosedAll()
            turnSignalsLatch.reset()
            LauncherCar3DModelTrigger.notifyReverseCamerasClosed()
        }
        flushPendingAutoAvmIfIdle(context)
    }

    suspend fun closeCamera(context: Context, id: Int?, clearSideState: Boolean = true) {
        cameraOperationMutex.withLock {
            val cmd = if (id != null) "CLOSE $id" else "CLOSE"
            vad.dashing.tbox.DclLogRecorder.log("CamdCameraRepository", "closeCamera cmd='$cmd' id=$id")
            val res = CamdSocketClient.sendCommand(cmd)
            if (res.isFailure) {
                CamdSocketClient.sendCommandWithWakeup(context, cmd)
            }
            val fallbackTriggered = id != null && (res.isFailure || CamdSocketClient.isErrorResponse(res.getOrNull().orEmpty()))
            if (fallbackTriggered) {
                vad.dashing.tbox.DclLogRecorder.log("CamdCameraRepository", "closeCamera id=$id failed (${res.getOrNull()}), fallback to CLOSE")
                CamdSocketClient.sendCommandWithWakeup(context, "CLOSE")
            }
            markWindowsClosedLocked(if (id == null || fallbackTriggered) null else id)
            if (clearSideState) {
                if (id == null || fallbackTriggered) {
                    _isDesktopCamerasOpen.value = false
                    _activeTurnSignalCamera.value = null
                    _activeTurnSignalSide.value = null
                    _activeIsLowSpeed = false
                    _activeTurnSignalIsLowSpeed.value = false
                    _isCornerTurnSignalOpening.value = false
                } else {
                    if (_activeTurnSignalCamera.value == id) {
                        _activeTurnSignalCamera.value = null
                        _activeTurnSignalSide.value = null
                        _activeIsLowSpeed = false
                        _activeTurnSignalIsLowSpeed.value = false
                        _isCornerTurnSignalOpening.value = false
                    }
                }
            }
        }
        if (clearSideState) {
            flushPendingAutoAvmIfIdle(context)
        }
    }

    /**
     * Handles turn-light signals from mbCAN (type 2, eMBCAN_VEHICLE_TURNLIGHT):
     * If turn-signal cameras or low-speed side cameras option is enabled,
     * opens the corresponding side camera (#4 left, #5 right).
     * Uses [TurnSignalsLatch] with 2.5s hold time.
     */
    fun onTurnLightSignal(context: Context, leftLight: Byte, rightLight: Byte) {
        val appCtx = context.applicationContext
        appContext = appCtx

        if (sideCamerasMonitorJob?.isActive != true) {
            startSideCamerasMonitor(appCtx)
        }

        // Defer turn-signal and steering side cameras until launcher startup completes.
        if (!vad.dashing.tbox.LauncherHomeActivityHolder.isStartupComplete) {
            return
        }

        val turnSignalCameras = LauncherAppConfigStore.camdTurnSignalCameras(appCtx)
        val lowSpeedEnabled = LauncherAppConfigStore.camdLowSpeedSideCameras(appCtx)
        val trigger = LauncherAppConfigStore.camdLowSpeedSideTrigger(appCtx)

        val turnSignalsUsed = turnSignalCameras || (lowSpeedEnabled && trigger != CAMD_LOW_SPEED_TRIGGER_STEERING)

        if (!turnSignalsUsed) {
            turnSignalsLatch.reset()
            evaluateSideCameraState(appCtx)
            return
        }

        turnSignalsLatch.onRawTurnLights(leftLight.toInt(), rightLight.toInt())
    }

    fun onLauncherStartupComplete(context: Context) {
        val appCtx = context.applicationContext
        appContext = appCtx
        if (sideCamerasMonitorJob?.isActive != true) {
            startSideCamerasMonitor(appCtx)
        }
        evaluateSideCameraState(appCtx)
    }

    fun evaluateSideCameraState(context: Context) {
        if (!vad.dashing.tbox.LauncherHomeActivityHolder.isStartupComplete) return

        val speed = UniversalCanRepository.carSpeedState.value ?: 0f
        val disableStockAvm = LauncherAppConfigStore.camdDisableStockAvm(context)
        val autoDisableStockAvm = LauncherAppConfigStore.camdAutoDisableStockAvm(context)
        val disableStockAvmForSideCameras = isStockAvmDisabledForSideCameras(disableStockAvm, autoDisableStockAvm)
        val activeGear = getCurrentActiveGear()
        val isReverseGear = activeGear == 'R'
        val isAvmActive = LauncherAvmRepository.isAvmActive.value
        val minSpeed = LauncherAppConfigStore.camdStockAvmSideCamerasMinSpeed(context).toFloat()

        checkReverseAvmRetry(context, activeGear, isAvmActive)

        val hasOpenSideCamera = _activeTurnSignalCamera.value != null || _activeTurnSignalSide.value != null
        val openHysteresisKmh = if (hasOpenSideCamera) 0f else STOCK_AVM_MIN_SPEED_OPEN_HYSTERESIS_KMH

        if (shouldCloseCamerasForStockAvm(disableStockAvmForSideCameras, activeGear, speed, minSpeed, minSpeedHysteresisKmh = openHysteresisKmh)) {
            if (!lastSuppressedForStockAvm) {
                lastSuppressedForStockAvm = true
                vad.dashing.tbox.DclLogRecorder.log(
                    "CamdCameraRepository",
                    "evaluateSideCameraState: suppressed by shouldCloseCamerasForStockAvm (disableStockAvm=$disableStockAvm, autoDisableStockAvm=$autoDisableStockAvm, activeGear=$activeGear, speed=$speed, minSpeed=$minSpeed, openHyst=$openHysteresisKmh)"
                )
            }
            sideCameraReconciler.clearDesired(immediateClose = true)
            val hasNonSideOrOpenCamera = _isDesktopCamerasOpen.value ||
                _activeWidgetCameraMode.value != CamdWidgetCameraMode.NONE ||
                _isReverseCamerasOpen.value ||
                desktopOperationJob?.isActive == true ||
                reverseCamerasJob?.isActive == true ||
                manualTestSideCameraJob?.isActive == true
            if (!disableStockAvm && hasNonSideOrOpenCamera) {
                closeAllIfOpen(context)
            }
            return
        }
        lastSuppressedForStockAvm = false

        val turnSignalCameras = LauncherAppConfigStore.camdTurnSignalCameras(context)
        val lowSpeedEnabled = LauncherAppConfigStore.camdLowSpeedSideCameras(context)

        if (!turnSignalCameras && !lowSpeedEnabled) {
            sideCameraReconciler.clearDesired(immediateClose = true)
            return
        }

        val lowSpeedThreshold = LauncherAppConfigStore.camdLowSpeedThreshold(context).toFloat()

        val turnSignalSide = turnSignalsLatch.latchedSide.value
        val steerSide = currentSteerSide
        val triggerMode = LauncherAppConfigStore.camdLowSpeedSideTrigger(context)
        val isReverseActive = _isReverseCamerasOpen.value || reverseCamerasTriggered || pdcCamerasTriggered
        val isWidgetActive = _activeWidgetCameraMode.value != CamdWidgetCameraMode.NONE || _isDesktopCamerasOpen.value
        val reverseCamerasEnabled = LauncherAppConfigStore.camdReverseCameras(context) ||
            LauncherAppConfigStore.camdReverseRearOnlyCamera(context)
        val invertSteerOnReverse = disableStockAvm && !reverseCamerasEnabled

        val effectiveActiveSide = _activeTurnSignalSide.value ?: sideCameraReconciler.currentDesiredTarget()?.side
        val effectiveActiveIsLowSpeed = if (_activeTurnSignalSide.value != null) {
            _activeIsLowSpeed
        } else {
            sideCameraReconciler.currentDesiredTarget()?.isLowSpeed ?: false
        }
        val effectiveMinSpeed = if (minSpeed > 0f) minSpeed + openHysteresisKmh else minSpeed

        val (targetSide, targetIsLowSpeed) = resolveTargetSideCamera(
            speed = speed,
            lowSpeedThreshold = lowSpeedThreshold,
            lowSpeedEnabled = lowSpeedEnabled,
            turnSignalCamerasEnabled = turnSignalCameras,
            triggerMode = triggerMode,
            turnSignalSide = turnSignalSide,
            steerSide = steerSide,
            activeSide = effectiveActiveSide,
            activeIsLowSpeed = effectiveActiveIsLowSpeed,
            isAvmActive = isAvmActive,
            isReverseActive = isReverseActive,
            isReverseGear = isReverseGear,
            invertSteerOnReverse = invertSteerOnReverse,
            isWidgetActive = isWidgetActive,
            disableStockAvm = disableStockAvmForSideCameras,
            activeGear = activeGear,
            minSpeed = effectiveMinSpeed,
        )

        val immediateClose = isAvmActive || isReverseActive || isWidgetActive
        applyTargetSideCamera(context, targetSide, targetIsLowSpeed, immediateClose = immediateClose)
    }

    internal fun resolveTargetSideCamera(
        speed: Float,
        lowSpeedThreshold: Float,
        lowSpeedEnabled: Boolean,
        turnSignalCamerasEnabled: Boolean,
        triggerMode: String,
        turnSignalSide: TurnSignalSide?,
        steerSide: TurnSignalSide?,
        activeSide: TurnSignalSide?,
        activeIsLowSpeed: Boolean,
        isAvmActive: Boolean = false,
        isReverseActive: Boolean = false,
        isReverseGear: Boolean = false,
        invertSteerOnReverse: Boolean = false,
        isWidgetActive: Boolean = false,
        disableStockAvm: Boolean = invertSteerOnReverse,
        activeGear: Char? = if (isReverseGear) 'R' else null,
        minSpeed: Float = 1f,
    ): Pair<TurnSignalSide?, Boolean> {
        if (isAvmActive || isReverseActive || isWidgetActive) {
            return null to false
        }

        // When stock OEM AVM is enabled (!disableStockAvm):
        // 1. In gears R or P, side cameras must close / not activate
        // 2. Below minSpeed, side cameras must close / not activate
        if (shouldCloseCamerasForStockAvm(disableStockAvm, activeGear, speed, minSpeed)) {
            return null to false
        }

        // If blind-spot camera is currently active and turn signal is still active on the same side,
        // do not interrupt/switch it to low-speed camera when speed drops.
        if (turnSignalCamerasEnabled && activeSide != null && !activeIsLowSpeed && turnSignalSide == activeSide) {
            return activeSide to false
        }

        val isLowSpeed = speed < lowSpeedThreshold

        val effectiveSteerSide = if (isReverseGear && invertSteerOnReverse) {
            when (steerSide) {
                TurnSignalSide.Left -> TurnSignalSide.Right
                TurnSignalSide.Right -> TurnSignalSide.Left
                else -> null
            }
        } else {
            steerSide
        }

        return if (lowSpeedEnabled && isLowSpeed) {
            val side = when (triggerMode) {
                CAMD_LOW_SPEED_TRIGGER_TURN_SIGNALS -> turnSignalSide
                CAMD_LOW_SPEED_TRIGGER_STEERING -> effectiveSteerSide
                CAMD_LOW_SPEED_TRIGGER_BOTH -> {
                    if (isReverseGear && effectiveSteerSide != null) {
                        effectiveSteerSide
                    } else {
                        turnSignalSide ?: effectiveSteerSide
                    }
                }
                else -> {
                    if (isReverseGear && effectiveSteerSide != null) {
                        effectiveSteerSide
                    } else {
                        turnSignalSide ?: effectiveSteerSide
                    }
                }
            }
            if (side != null) side to true else null to false
        } else if (turnSignalCamerasEnabled) {
            if (turnSignalSide != null) turnSignalSide to false else null to false
        } else {
            null to false
        }
    }

    private fun resolveSideCameraPresetAndInput(
        context: Context,
        side: TurnSignalSide,
        isLowSpeed: Boolean,
    ): Pair<String?, Int> {
        val logicalCamId = if (side == TurnSignalSide.Left) CAMERA_ID_LEFT else CAMERA_ID_RIGHT
        val presetName = if (isLowSpeed) {
            when (logicalCamId) {
                CAMERA_ID_LEFT -> LauncherAppConfigStore.camdLowSpeedLeftPreset(context).ifBlank { null }
                CAMERA_ID_RIGHT -> LauncherAppConfigStore.camdLowSpeedRightPreset(context).ifBlank { null }
                else -> null
            }
        } else {
            when (logicalCamId) {
                CAMERA_ID_LEFT -> LauncherAppConfigStore.camdTurnSignalLeftPreset(context).ifBlank { null }
                CAMERA_ID_RIGHT -> LauncherAppConfigStore.camdTurnSignalRightPreset(context).ifBlank { null }
                else -> null
            }
        }
        val targetInputId = if (!presetName.isNullOrBlank()) {
            presetName.toIntOrNull()
                ?: (_status.value as? CamdConnectionStatus.Connected)
                    ?.presets
                    ?.firstOrNull { it.name == presetName }
                    ?.cameraId
                ?: logicalCamId
        } else {
            logicalCamId
        }
        return presetName to targetInputId
    }

    private fun canOpenSideCameraNow(context: Context, target: SideCameraTarget): Boolean {
        if (!vad.dashing.tbox.LauncherHomeActivityHolder.isStartupComplete) return false
        if (LauncherAvmRepository.isAvmActive.value) return false
        val isReverseActive = _isReverseCamerasOpen.value || reverseCamerasTriggered || pdcCamerasTriggered
        if (isReverseActive) return false
        val isWidgetActive = _activeWidgetCameraMode.value != CamdWidgetCameraMode.NONE || _isDesktopCamerasOpen.value
        if (isWidgetActive) return false

        val disableStockAvm = LauncherAppConfigStore.camdDisableStockAvm(context)
        val autoDisableStockAvm = LauncherAppConfigStore.camdAutoDisableStockAvm(context)
        val disableStockAvmForSideCameras = isStockAvmDisabledForSideCameras(disableStockAvm, autoDisableStockAvm)
        val activeGear = getCurrentActiveGear()
        val speed = UniversalCanRepository.carSpeedState.value ?: 0f
        val minSpeed = LauncherAppConfigStore.camdStockAvmSideCamerasMinSpeed(context).toFloat()
        val hasOpenSideCamera = _activeTurnSignalCamera.value != null || _activeTurnSignalSide.value != null
        val openHysteresisKmh = if (hasOpenSideCamera) 0f else STOCK_AVM_MIN_SPEED_OPEN_HYSTERESIS_KMH
        if (shouldCloseCamerasForStockAvm(disableStockAvmForSideCameras, activeGear, speed, minSpeed, minSpeedHysteresisKmh = openHysteresisKmh)) {
            return false
        }

        val turnSignalCameras = LauncherAppConfigStore.camdTurnSignalCameras(context)
        val lowSpeedEnabled = LauncherAppConfigStore.camdLowSpeedSideCameras(context)
        return if (target.isLowSpeed) lowSpeedEnabled else turnSignalCameras
    }

    private fun applyTargetSideCamera(
        context: Context,
        targetSide: TurnSignalSide?,
        isLowSpeed: Boolean,
        immediateClose: Boolean = false,
    ) {
        val target = if (targetSide != null) {
            val (presetName, targetInputId) = resolveSideCameraPresetAndInput(context, targetSide, isLowSpeed)
            SideCameraTarget(
                side = targetSide,
                isLowSpeed = isLowSpeed,
                presetName = presetName,
                targetInputId = targetInputId,
            )
        } else {
            null
        }

        val prevDesired = sideCameraReconciler.currentDesiredTarget()
        if (prevDesired != target || (target == null && immediateClose && sideCameraReconciler.hasActiveOrPendingCamera())) {
            vad.dashing.tbox.DclLogRecorder.log(
                "CamdCameraRepository",
                "applyTargetSideCamera target=$targetSide isLowSpeed=$isLowSpeed input=${target?.targetInputId} immediateClose=$immediateClose active=${_activeTurnSignalSide.value} activeLow=$_activeIsLowSpeed"
            )
        }
        sideCameraReconciler.submit(SideCameraDesired(target = target, immediateClose = immediateClose))
    }

    /**
     * Toggles a side camera test on/off.
     */
    fun testSideCamera(context: Context, cameraId: Int) {
        val side = if (cameraId == CAMERA_ID_LEFT) TurnSignalSide.Left else TurnSignalSide.Right
        val lowSpeed = LauncherAppConfigStore.camdLowSpeedSideCameras(context)
        vad.dashing.tbox.DclLogRecorder.log(
            "CamdCameraRepository",
            "testSideCamera: cameraId=$cameraId side=$side lowSpeed=$lowSpeed activeSide=${_activeTurnSignalSide.value} activeCam=${_activeTurnSignalCamera.value}"
        )
        sideCameraReconciler.clearDesired(immediateClose = true)
        manualTestSideCameraJob?.cancel()
        manualTestSideCameraJob = scope.launch {
            if (_activeTurnSignalSide.value == side) {
                val current = _activeTurnSignalCamera.value
                _activeTurnSignalCamera.value = null
                _activeTurnSignalSide.value = null
                _activeIsLowSpeed = false
                _activeTurnSignalIsLowSpeed.value = false
                _isCornerTurnSignalOpening.value = false
                if (current != null) {
                    closeCamera(context, current)
                } else {
                    closeCamera(context, null)
                }
                sideCameraReconciler.onExternalClosedAll()
            } else {
                val current = _activeTurnSignalCamera.value
                if (current != null) {
                    closeCamera(context, current, clearSideState = false)
                    _activeTurnSignalCamera.value = null
                }
                val isCorner = !lowSpeed &&
                    (LauncherAppConfigStore.camdSideCamerasShapeCircle(context) ||
                        LauncherAppConfigStore.camdSideCamerasRectCorners(context))
                if (isCorner) {
                    _isCornerTurnSignalOpening.value = true
                }
                try {
                    _activeTurnSignalSide.value = side
                    _activeIsLowSpeed = lowSpeed
                    _activeTurnSignalIsLowSpeed.value = lowSpeed
                    val openedCamId = openTurnSignalSideCamera(context, cameraId, isLowSpeed = lowSpeed)
                    _activeTurnSignalCamera.value = openedCamId
                    _activeTurnSignalSide.value = if (openedCamId != null) side else null
                    if (openedCamId == null) {
                        _activeIsLowSpeed = false
                        _activeTurnSignalIsLowSpeed.value = false
                    }
                } finally {
                    _isCornerTurnSignalOpening.value = false
                }
            }
        }
    }

    private suspend fun openTurnSignalSideCamera(
        context: Context,
        cameraId: Int,
        isLowSpeed: Boolean = false,
        preSendCheck: (() -> Boolean)? = null,
    ): Int? = cameraOperationMutex.withLock {
        if (preSendCheck != null && !preSendCheck()) {
            vad.dashing.tbox.DclLogRecorder.log(
                "CamdCameraRepository",
                "openTurnSignalSideCamera: aborted by preSendCheck (cameraId=$cameraId isLowSpeed=$isLowSpeed)"
            )
            return@withLock null
        }
        val screen = LauncherEmbeddedBoundsState.screenBounds
        val dispW = (screen?.width()?.takeIf { it > 0 } ?: 1920).toFloat()
        val dispH = (screen?.height()?.takeIf { it > 0 } ?: 1080).toFloat()
        if (dispW <= 0f || dispH <= 0f) return@withLock null

        val shapeCircle: Boolean
        val effectiveShapeCircle: Boolean
        val presetName: String?
        val targetCameraId: Int
        val x: Float
        val y: Float
        val w: Float
        val h: Float

        if (isLowSpeed) {
            shapeCircle = false
            effectiveShapeCircle = false
            presetName = when (cameraId) {
                CAMERA_ID_LEFT -> LauncherAppConfigStore.camdLowSpeedLeftPreset(context).ifBlank { null }
                CAMERA_ID_RIGHT -> LauncherAppConfigStore.camdLowSpeedRightPreset(context).ifBlank { null }
                else -> null
            }
            targetCameraId = if (!presetName.isNullOrBlank()) {
                val connectedPresets = (_status.value as? CamdConnectionStatus.Connected)?.presets
                connectedPresets?.firstOrNull { it.name == presetName }?.cameraId ?: cameraId
            } else {
                cameraId
            }

            val widthPercent = LauncherAppConfigStore.camdLowSpeedSideWidthPercent(context).coerceIn(10, 50)

            val hasActiveApp = LauncherActiveAppTracker.hasActiveApp()
            val activePkg = LauncherActiveAppTracker.activeAppPackage().orEmpty()
            val trackerMode = LauncherActiveAppTracker.launchMode()

            val isFullscreen = hasActiveApp && (
                LauncherActiveAppTracker.isFullscreen() ||
                trackerMode == LauncherAppLaunchMode.FULLSCREEN ||
                (activePkg.isNotBlank() && LauncherAppConfigStore.appLaunchMode(context, activePkg) == LauncherAppLaunchMode.FULLSCREEN)
            )

            val isFullWidth = !isFullscreen && (
                (hasActiveApp && (
                    LauncherActiveAppTracker.isFullWidth() ||
                    trackerMode == LauncherAppLaunchMode.FULL_WIDTH ||
                    (activePkg.isNotBlank() && LauncherAppConfigStore.appLaunchMode(context, activePkg) == LauncherAppLaunchMode.FULL_WIDTH)
                )) ||
                LauncherEmbeddedBoundsState.leftPanelBounds == null
            )

            val rectW: Float
            val rectH: Float
            val xPx: Float
            val yPx: Float

            if (isFullscreen) {
                // При открытом окне на фоне в режиме фуллскрин - окна камер показывай на всю высоту экрана по краям экрана, ширину окон бери от ширины экрана
                rectW = dispW * (widthPercent / 100f)
                rectH = dispH
                yPx = 0f
                xPx = if (cameraId == CAMERA_ID_RIGHT) {
                    dispW - rectW
                } else {
                    0f
                }
            } else if (isFullWidth) {
                // Если текущее приложение на экране открыто на всю ширину - то левую камеру запускать в окне прижатым к левому краю экрана (правое запускать как и в обычном режиме). Ширину окон бери от ширины экрана.
                val desktopRect = LauncherEmbeddedBoundsState.fullWidthBounds()
                    ?: LauncherEmbeddedBoundsState.embeddedBounds()
                    ?: LauncherEmbeddedBoundsState.contentRowBounds
                    ?: Rect(0, 51, 1920, 998)
                val desktopHeight = (desktopRect.bottom - desktopRect.top).toFloat().coerceAtLeast(100f)

                rectW = dispW * (widthPercent / 100f)
                rectH = desktopHeight
                yPx = desktopRect.top.toFloat()
                xPx = if (cameraId == CAMERA_ID_RIGHT) {
                    dispW - rectW
                } else {
                    0f
                }
            } else {
                // Обычный режим (рабочий стол с левой панелью ADAS или приложение в правой зоне)
                val desktopRect = LauncherEmbeddedBoundsState.embeddedBounds()
                    ?: LauncherEmbeddedBoundsState.contentRowBounds
                    ?: Rect(344, 51, 1920, 998)

                val desktopWidth = (desktopRect.right - desktopRect.left).toFloat().coerceAtLeast(100f)
                val desktopHeight = (desktopRect.bottom - desktopRect.top).toFloat().coerceAtLeast(100f)

                rectW = desktopWidth * (widthPercent / 100f)
                rectH = desktopHeight
                yPx = desktopRect.top.toFloat()
                xPx = if (cameraId == CAMERA_ID_RIGHT) {
                    desktopRect.right.toFloat() - rectW
                } else {
                    desktopRect.left.toFloat()
                }
            }

            x = xPx / dispW
            y = yPx / dispH
            w = rectW / dispW
            h = rectH / dispH
        } else {
            shapeCircle = LauncherAppConfigStore.camdSideCamerasShapeCircle(context)
            val rectCorners = LauncherAppConfigStore.camdSideCamerasRectCorners(context)
            effectiveShapeCircle = shapeCircle && !rectCorners

            presetName = when (cameraId) {
                CAMERA_ID_LEFT -> LauncherAppConfigStore.camdTurnSignalLeftPreset(context).ifBlank { null }
                CAMERA_ID_RIGHT -> LauncherAppConfigStore.camdTurnSignalRightPreset(context).ifBlank { null }
                else -> null
            }

            targetCameraId = if (!presetName.isNullOrBlank()) {
                val connectedPresets = (_status.value as? CamdConnectionStatus.Connected)?.presets
                connectedPresets?.firstOrNull { it.name == presetName }?.cameraId ?: cameraId
            } else {
                cameraId
            }

            if (effectiveShapeCircle || rectCorners) {
                val windowBounds = calculateSideCameraWindowBounds(
                    context = context,
                    isRightSide = (cameraId == CAMERA_ID_RIGHT),
                    shapeCircleOverride = shapeCircle,
                    rectCornersOverride = rectCorners,
                )

                if (windowBounds != null) {
                    x = windowBounds.xPx / dispW
                    y = windowBounds.yPx / dispH
                    w = windowBounds.widthPx / dispW
                    h = windowBounds.heightPx / dispH
                } else {
                    val adasRect = LauncherEmbeddedBoundsState.leftPanelBounds
                        ?: Rect(0, 51, 344, 998)

                    x = adasRect.left.toFloat() / dispW
                    y = adasRect.top.toFloat() / dispH
                    w = adasRect.width().toFloat() / dispW
                    h = adasRect.height().toFloat() / dispH
                }
            } else {
                val adasRect = LauncherEmbeddedBoundsState.leftPanelBounds
                    ?: Rect(0, 51, 344, 998)

                x = adasRect.left.toFloat() / dispW
                y = adasRect.top.toFloat() / dispH
                w = adasRect.width().toFloat() / dispW
                h = adasRect.height().toFloat() / dispH
            }
        }

        if (!x.isFinite() || !y.isFinite() || !w.isFinite() || !h.isFinite()) return null

        val isNumericPreset = presetName?.toIntOrNull() != null
        val cmd = if (!presetName.isNullOrBlank() && !isNumericPreset) {
            formatPresetCmd(presetName, x, y, w, h, shapeCircle = effectiveShapeCircle)
        } else {
            formatCmd(targetCameraId, x, y, w, h, shapeCircle = effectiveShapeCircle)
        }

        vad.dashing.tbox.DclLogRecorder.log(
            "CamdCameraRepository",
            "openTurnSignalSideCamera: cameraId=$cameraId isLowSpeed=$isLowSpeed presetName='$presetName' targetCameraId=$targetCameraId cmd='$cmd'"
        )

        val res = CamdSocketClient.sendCommandWithWakeup(context, cmd)
        val responseText = res.getOrNull().orEmpty()
        val isSuccess = res.isSuccess && CamdSocketClient.isSuccessResponse(responseText)
        vad.dashing.tbox.DclLogRecorder.log(
            "CamdCameraRepository",
            "openTurnSignalSideCamera: result success=$isSuccess resp='$responseText' err=${res.exceptionOrNull()?.message}"
        )
        if (!res.isSuccess || CamdSocketClient.isErrorResponse(responseText)) {
            Log.w(TAG, "openTurnSignalSideCamera command failed: $responseText err=${res.exceptionOrNull()?.message}")
            // Fallback: if preset failed with ERR unknown_preset (when connected), retry with raw camera
            if (res.isSuccess && !presetName.isNullOrBlank()) {
                val fallbackCmd = formatCmd(cameraId, x, y, w, h, shapeCircle = effectiveShapeCircle)
                vad.dashing.tbox.DclLogRecorder.log(
                    "CamdCameraRepository",
                    "openTurnSignalSideCamera: preset failed, retrying fallback raw cameraId=$cameraId fallbackCmd='$fallbackCmd'"
                )
                val fallbackRes = CamdSocketClient.sendCommand(fallbackCmd)
                val fallbackText = fallbackRes.getOrNull().orEmpty()
                vad.dashing.tbox.DclLogRecorder.log(
                    "CamdCameraRepository",
                    "openTurnSignalSideCamera: fallback result resp='$fallbackText' err=${fallbackRes.exceptionOrNull()?.message}"
                )
                if (!fallbackRes.isSuccess || CamdSocketClient.isErrorResponse(fallbackText)) {
                    return null
                }
                return cameraId
            }
            return null
        }
        return targetCameraId
    }

    /**
     * Pure math function to calculate pixel bounds for circular or rectangular side camera windows.
     */
    fun computeSideCameraWindowBounds(
        desktopLeft: Float,
        desktopTop: Float,
        desktopRight: Float,
        desktopBottom: Float,
        density: Float,
        isRightSide: Boolean,
        shapeCircle: Boolean,
        rectCorners: Boolean,
        sizeAdjustment: Int = 0,
    ): SideCameraWindowBounds? {
        if (!shapeCircle && !rectCorners) return null
        val isCircle = shapeCircle && !rectCorners

        val desktopHeight = (desktopBottom - desktopTop).coerceAtLeast(100f)
        val baseDiameter = desktopHeight / 3f
        val margin = 30f * density

        val yPx = desktopTop + margin
        val rectW: Float
        val rectH: Float

        if (rectCorners) {
            rectW = baseDiameter * 1.30f * 1.40f
            rectH = rectW * (3f / 4f)
        } else {
            val circleDiameter = baseDiameter * 1.30f * 1.30f
            rectW = circleDiameter
            rectH = circleDiameter
        }

        val scaleMultiplier = (1f + sizeAdjustment / 100f).coerceIn(0.5f, 2.0f)
        val adjustedW = rectW * scaleMultiplier
        val adjustedH = rectH * scaleMultiplier

        val xPx = if (isRightSide) {
            desktopRight - margin - adjustedW
        } else {
            desktopLeft + margin
        }

        return SideCameraWindowBounds(
            xPx = xPx,
            yPx = yPx,
            widthPx = adjustedW,
            heightPx = adjustedH,
            isCircle = isCircle,
        )
    }

    /**
     * Calculates pixel bounds of the side camera window using current display metrics and config.
     */
    fun calculateSideCameraWindowBounds(
        context: Context,
        isRightSide: Boolean,
        customDesktopRect: Rect? = null,
        shapeCircleOverride: Boolean? = null,
        rectCornersOverride: Boolean? = null,
        sizeAdjustmentOverride: Int? = null,
    ): SideCameraWindowBounds? {
        val shapeCircle = shapeCircleOverride ?: LauncherAppConfigStore.camdSideCamerasShapeCircle(context)
        val rectCorners = rectCornersOverride ?: LauncherAppConfigStore.camdSideCamerasRectCorners(context)
        if (!shapeCircle && !rectCorners) return null

        val desktopRect = customDesktopRect
            ?: LauncherEmbeddedBoundsState.embeddedBounds()
            ?: LauncherEmbeddedBoundsState.contentRowBounds
            ?: Rect(344, 51, 1920, 998)

        val density = context.resources.displayMetrics.density
        val sizeAdjustment = sizeAdjustmentOverride ?: LauncherAppConfigStore.camdSideCamerasSizeAdjustment(context)

        return computeSideCameraWindowBounds(
            desktopLeft = desktopRect.left.toFloat(),
            desktopTop = desktopRect.top.toFloat(),
            desktopRight = desktopRect.right.toFloat(),
            desktopBottom = desktopRect.bottom.toFloat(),
            density = density,
            isRightSide = isRightSide,
            shapeCircle = shapeCircle,
            rectCorners = rectCorners,
            sizeAdjustment = sizeAdjustment,
        )
    }

    /**
     * Whether BSD ALERT warnings should blink the camera window outline instead of screen edge stripes.
     * True if Camd is installed, turn signal cameras are enabled, and cameras are in circles or rectangles.
     */
    fun shouldBlinkCameraWindowBorder(
        isCamdInstalled: Boolean,
        turnSignalCameras: Boolean,
        shapeCircle: Boolean,
        rectCorners: Boolean,
    ): Boolean {
        return isCamdInstalled && turnSignalCameras && (shapeCircle || rectCorners)
    }

    /**
     * Formats OPEN command according to DCL_CAMD_CAMERA_API_FOR_VENDOR_RU §3.1:
     * OPEN <id> <x> <y> <w> <h> [rotation [flipH [flipV]]] [crop=cx,cy,cw,ch] [shape=circle]
     * - id: int (0, 1, 3, 4, 5, 8, 9)
     * - x, y, w, h: float 0..1, min side 0.05, x+w <= 1.02, y+h <= 1.02
     * - rotation: 0, 90, 180, 270 (clockwise, default 0)
     * - flipH: 0 or 1 (horizontal mirror after rotation, default 0)
     * - flipV: 0 or 1 (vertical mirror, default 0)
     * - crop=cx,cy,cw,ch: optional named token (min side 0.05, cx+cw <= 1.02)
     * - shape=circle: optional named token for circular window
     * Note: Per-camera fisheye correction and keystone tilt are handled internally by camd shader.
     */
    fun formatCmd(
        id: Int,
        x: Float,
        y: Float,
        w: Float,
        h: Float,
        rotation: Int = getCameraRotation(id),
        flipH: Int = getCameraFlipH(id),
        flipV: Int = getCameraFlipV(id),
        crop: CamdCrop? = null,
        shapeCircle: Boolean = false,
    ): String {
        val bounds = CamdWindowBounds(x, y, w, h).normalized()
        val sb = StringBuilder()
        sb.append(String.format(Locale.US, "OPEN %d %.4f %.4f %.4f %.4f", id, bounds.x, bounds.y, bounds.w, bounds.h))

        val normRotation = ((rotation % 360) + 360) % 360
        val hasFlip = (flipH != 0 || flipV != 0)
        if (hasFlip) {
            // Per spec §3.1: if flip is used, rotation token is MANDATORY
            sb.append(String.format(Locale.US, " %d %d %d", normRotation, flipH, flipV))
        } else if (normRotation != 0) {
            sb.append(String.format(Locale.US, " %d", normRotation))
        }

        if (crop != null) {
            val normCrop = crop.normalized()
            sb.append(String.format(Locale.US, " crop=%.4f,%.4f,%.4f,%.4f", normCrop.cx, normCrop.cy, normCrop.cw, normCrop.ch))
        }

        if (shapeCircle) {
            sb.append(" shape=circle")
        }

        return sb.toString()
    }

    /**
     * Formats preset OPEN command according to DCL_CAMD_CAMERA_API_FOR_VENDOR_RU §3.1:
     * OPEN preset=<name> <x> <y> <w> <h> [shape=circle]
     * Positional tokens: exactly 4 coordinates (x, y, w, h).
     * Cannot mix preset= with rotation/flip/crop=.
     */
    fun formatPresetCmd(
        presetName: String,
        x: Float,
        y: Float,
        w: Float,
        h: Float,
        shapeCircle: Boolean = false,
    ): String {
        val bounds = CamdWindowBounds(x, y, w, h).normalized()
        val sb = StringBuilder()
        sb.append(String.format(Locale.US, "OPEN preset=%s %.4f %.4f %.4f %.4f", presetName.trim(), bounds.x, bounds.y, bounds.w, bounds.h))
        if (shapeCircle) {
            sb.append(" shape=circle")
        }
        return sb.toString()
    }

    fun getCameraRotation(cameraId: Int): Int = 0

    fun getCameraFlipH(cameraId: Int): Int = 0

    fun getCameraFlipV(cameraId: Int): Int = 0

    private const val MAX_SNAP_READ_BYTES = 8L * 1024L * 1024L

    /**
     * Captures a single JPEG snapshot for the given direction via `camd` `SNAP` (camd >= 0.9.24).
     * Prefers the configured DCL widget preset (so orientation/crop match the car's view) and
     * falls back to the raw camera ID if the preset is unknown or stock calibration is missing.
     * Frees the temporary file via `SNAP FREE <req>` as soon as bytes are read.
     */
    suspend fun captureDirectionSnapshot(
        context: Context,
        direction: CamdCameraDirection,
    ): CamdDirectionSnapshotResult = withContext(Dispatchers.IO) {
        val appCtx = context.applicationContext
        if (!CamdSocketClient.isInstalled(appCtx)) {
            return@withContext CamdDirectionSnapshotResult.Error(
                errorCode = "not_installed",
                detail = "Пакет ${CamdSocketClient.CAMD_PACKAGE_NAME} не установлен",
            )
        }

        val configuredPreset = when (direction) {
            CamdCameraDirection.FRONT -> LauncherAppConfigStore.camdWidgetUdTopPreset(appCtx).trim()
            CamdCameraDirection.REAR -> LauncherAppConfigStore.camdWidgetUdBottomPreset(appCtx).trim()
            CamdCameraDirection.LEFT -> LauncherAppConfigStore.camdWidgetLrLeftPreset(appCtx).trim()
            CamdCameraDirection.RIGHT -> LauncherAppConfigStore.camdWidgetLrRightPreset(appCtx).trim()
        }
        val numericPresetId = configuredPreset.toIntOrNull()
        val usePreset = configuredPreset.isNotEmpty() && numericPresetId == null
        val fallbackRawId = numericPresetId ?: direction.rawCameraId

        val firstSource = if (usePreset) "preset=$configuredPreset" else "id=$fallbackRawId"
        val firstNetResult = if (usePreset) {
            CamdSocketClient.snapPreset(appCtx, configuredPreset)
        } else {
            CamdSocketClient.snapCamera(appCtx, fallbackRawId)
        }

        var usedSource = firstSource
        var snapResult = firstNetResult.getOrElse { err ->
            return@withContext CamdDirectionSnapshotResult.Error(
                errorCode = "connection_failed",
                detail = err.message ?: "Нет связи с camd",
            )
        }

        if (usePreset && snapResult is CamdSnapResult.Error &&
            (snapResult.errorCode == "unknown_preset" || snapResult.errorCode == "stock_cal_missing")
        ) {
            vad.dashing.tbox.DclLogRecorder.log(
                TAG,
                "captureDirectionSnapshot: $firstSource failed (${snapResult.errorCode}), falling back to raw id=${direction.rawCameraId}",
            )
            usedSource = "id=${direction.rawCameraId}"
            snapResult = CamdSocketClient.snapCamera(appCtx, direction.rawCameraId).getOrElse { err ->
                return@withContext CamdDirectionSnapshotResult.Error(
                    errorCode = "connection_failed",
                    detail = err.message ?: "Нет связи с camd",
                )
            }
        }

        val reqId: Int?
        val shot: CamdShot
        when (snapResult) {
            is CamdSnapResult.Shot -> {
                reqId = snapResult.reqId
                shot = snapResult.shots.firstOrNull()
                    ?: return@withContext CamdDirectionSnapshotResult.Error(
                        errorCode = "no_shots",
                        detail = "Пустой ответ SNAP",
                    )
            }
            is CamdSnapResult.Partial -> {
                reqId = snapResult.reqId
                shot = snapResult.shots.firstOrNull()
                    ?: run {
                        if (reqId != null) {
                            runCatching { CamdSocketClient.freeSnap(reqId) }
                        }
                        return@withContext CamdDirectionSnapshotResult.Error(
                            errorCode = snapResult.errorCode,
                            detail = snapResult.rawResponse,
                        )
                    }
            }
            is CamdSnapResult.Error -> {
                return@withContext CamdDirectionSnapshotResult.Error(
                    errorCode = snapResult.errorCode,
                    detail = snapResult.rawResponse,
                )
            }
        }

        try {
            val file = File(shot.path)
            if (!file.isFile || !file.canRead()) {
                return@withContext CamdDirectionSnapshotResult.Error(
                    errorCode = "read_failed",
                    detail = "Не удалось прочитать файл снимка: ${shot.path}",
                )
            }
            val length = file.length()
            if (length <= 0L || length > MAX_SNAP_READ_BYTES) {
                return@withContext CamdDirectionSnapshotResult.Error(
                    errorCode = "read_failed",
                    detail = "Некорректный размер файла снимка: $length байт",
                )
            }
            val bytes = file.readBytes()
            if (bytes.isEmpty()) {
                return@withContext CamdDirectionSnapshotResult.Error(
                    errorCode = "read_failed",
                    detail = "Файл снимка пуст",
                )
            }
            vad.dashing.tbox.DclLogRecorder.log(
                TAG,
                "captureDirectionSnapshot: dir=${direction.id} src=$usedSource ${shot.width}x${shot.height} ${bytes.size}B req=$reqId",
            )
            CamdDirectionSnapshotResult.Success(
                jpegBytes = bytes,
                shot = shot,
                direction = direction,
                source = usedSource,
            )
        } catch (t: Throwable) {
            Log.w(TAG, "captureDirectionSnapshot: failed to read ${shot.path}", t)
            CamdDirectionSnapshotResult.Error(
                errorCode = "read_failed",
                detail = t.message ?: t.javaClass.simpleName,
            )
        } finally {
            if (reqId != null) {
                withContext(NonCancellable) {
                    runCatching { CamdSocketClient.freeSnap(reqId) }
                }
            }
        }
    }
}
