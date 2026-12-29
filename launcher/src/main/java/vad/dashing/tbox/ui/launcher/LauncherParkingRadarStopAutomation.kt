package vad.dashing.tbox.ui.launcher

import android.content.Context
import android.os.SystemClock
import android.util.Log
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import vad.dashing.tbox.CanDataRepository
import vad.dashing.tbox.DclLogRecorder
import vad.dashing.tbox.HeadUnitCanMode
import vad.dashing.tbox.mbcan.Android10VhalRepository
import vad.dashing.tbox.mbcan.MbCanAvailability
import vad.dashing.tbox.mbcan.MbCanBinaryState
import vad.dashing.tbox.mbcan.MbCanKnownVehiclePropertyId
import vad.dashing.tbox.mbcan.MbCanRepository
import vad.dashing.tbox.mbcan.MbCanSignal
import vad.dashing.tbox.mbcan.UniversalCanRepository
import vad.dashing.tbox.ui.sendSetMbCanProperty

internal const val PARKING_RADAR_STOP_SPEED_THRESHOLD_KMH = 0.5f
internal const val PARKING_RADAR_RESUME_SPEED_THRESHOLD_KMH = 1.5f
internal const val PARKING_RADAR_MAX_TURN_ON_SPEED_KMH = 20.0f
internal const val PARKING_RADAR_MAX_ATTEMPTS_PER_TRANSITION = 2
internal const val PARKING_RADAR_RETRY_COOLDOWN_MS = 3_000L

internal enum class ParkingRadarStopAction {
    NONE,
    TURN_ON,
    TURN_OFF,
}

internal enum class ParkingRadarMotionPhase {
    UNKNOWN,
    STOPPED,
    MOVING,
}

/**
 * Speeds at or below [PARKING_RADAR_STOP_SPEED_THRESHOLD_KMH] are treated as a stop.
 * Above it and up to [PARKING_RADAR_MAX_TURN_ON_SPEED_KMH] the parking radar can be turned on;
 * at higher speeds the stock ECU keeps parking radar disabled and ignores TURN_ON requests.
 */
internal fun resolveParkingRadarStopAction(
    speedKmh: Float?,
    radarState: MbCanBinaryState,
): ParkingRadarStopAction {
    if (speedKmh == null || !speedKmh.isFinite()) {
        return ParkingRadarStopAction.NONE
    }
    val absSpeed = abs(speedKmh)
    val isMoving = absSpeed > PARKING_RADAR_STOP_SPEED_THRESHOLD_KMH
    return if (isMoving) {
        if (absSpeed > PARKING_RADAR_MAX_TURN_ON_SPEED_KMH || radarState is MbCanBinaryState.On) {
            ParkingRadarStopAction.NONE
        } else {
            ParkingRadarStopAction.TURN_ON
        }
    } else {
        if (radarState is MbCanBinaryState.Off) {
            ParkingRadarStopAction.NONE
        } else {
            ParkingRadarStopAction.TURN_OFF
        }
    }
}

/**
 * Stateful transition controller for [LauncherParkingRadarStopAutomation].
 *
 * Uses hysteresis ([stopThresholdKmh] / [resumeThresholdKmh]), enforces an upper speed cutoff
 * ([maxTurnOnSpeedKmh]), and bounds retries per phase transition ([maxAttemptsPerTransition]) so
 * driving at cruising speeds where the ECU keeps parking radar off never causes repeated CAN
 * commands or polling bursts.
 */
internal class ParkingRadarStopController(
    private val stopThresholdKmh: Float = PARKING_RADAR_STOP_SPEED_THRESHOLD_KMH,
    private val resumeThresholdKmh: Float = PARKING_RADAR_RESUME_SPEED_THRESHOLD_KMH,
    private val maxTurnOnSpeedKmh: Float = PARKING_RADAR_MAX_TURN_ON_SPEED_KMH,
    private val maxAttemptsPerTransition: Int = PARKING_RADAR_MAX_ATTEMPTS_PER_TRANSITION,
    private val retryCooldownMs: Long = PARKING_RADAR_RETRY_COOLDOWN_MS,
) {
    private var phase: ParkingRadarMotionPhase = ParkingRadarMotionPhase.UNKNOWN
    private var attemptsInPhase: Int = 0
    private var phaseSettled: Boolean = false
    private var lastCommandAction: ParkingRadarStopAction = ParkingRadarStopAction.NONE
    private var lastCommandAtUptimeMs: Long = 0L

    fun reset() {
        phase = ParkingRadarMotionPhase.UNKNOWN
        attemptsInPhase = 0
        phaseSettled = false
        lastCommandAction = ParkingRadarStopAction.NONE
        lastCommandAtUptimeMs = 0L
    }

    fun evaluate(
        speedKmh: Float?,
        radarState: MbCanBinaryState,
        nowUptimeMs: Long,
    ): ParkingRadarStopAction {
        if (speedKmh == null || !speedKmh.isFinite()) {
            return ParkingRadarStopAction.NONE
        }
        val absSpeed = abs(speedKmh)
        val nextPhase = when (phase) {
            ParkingRadarMotionPhase.UNKNOWN ->
                if (absSpeed <= stopThresholdKmh) {
                    ParkingRadarMotionPhase.STOPPED
                } else {
                    ParkingRadarMotionPhase.MOVING
                }
            ParkingRadarMotionPhase.STOPPED ->
                if (absSpeed >= resumeThresholdKmh) {
                    ParkingRadarMotionPhase.MOVING
                } else {
                    ParkingRadarMotionPhase.STOPPED
                }
            ParkingRadarMotionPhase.MOVING ->
                if (absSpeed <= stopThresholdKmh) {
                    ParkingRadarMotionPhase.STOPPED
                } else {
                    ParkingRadarMotionPhase.MOVING
                }
        }

        if (nextPhase != phase) {
            phase = nextPhase
            attemptsInPhase = 0
            phaseSettled = nextPhase == ParkingRadarMotionPhase.MOVING && absSpeed > maxTurnOnSpeedKmh
            lastCommandAction = ParkingRadarStopAction.NONE
            lastCommandAtUptimeMs = 0L
        }

        return when (phase) {
            ParkingRadarMotionPhase.STOPPED -> {
                if (radarState is MbCanBinaryState.Off) {
                    phaseSettled = true
                    lastCommandAction = ParkingRadarStopAction.NONE
                    return ParkingRadarStopAction.NONE
                }
                if (phaseSettled || attemptsInPhase >= maxAttemptsPerTransition) {
                    return ParkingRadarStopAction.NONE
                }
                if (lastCommandAction == ParkingRadarStopAction.TURN_OFF &&
                    nowUptimeMs - lastCommandAtUptimeMs < retryCooldownMs
                ) {
                    return ParkingRadarStopAction.NONE
                }
                attemptsInPhase += 1
                lastCommandAction = ParkingRadarStopAction.TURN_OFF
                lastCommandAtUptimeMs = nowUptimeMs
                ParkingRadarStopAction.TURN_OFF
            }
            ParkingRadarMotionPhase.MOVING -> {
                if (radarState is MbCanBinaryState.On || absSpeed > maxTurnOnSpeedKmh) {
                    phaseSettled = true
                    lastCommandAction = ParkingRadarStopAction.NONE
                    return ParkingRadarStopAction.NONE
                }
                if (phaseSettled || attemptsInPhase >= maxAttemptsPerTransition) {
                    return ParkingRadarStopAction.NONE
                }
                if (lastCommandAction == ParkingRadarStopAction.TURN_ON &&
                    nowUptimeMs - lastCommandAtUptimeMs < retryCooldownMs
                ) {
                    return ParkingRadarStopAction.NONE
                }
                attemptsInPhase += 1
                lastCommandAction = ParkingRadarStopAction.TURN_ON
                lastCommandAtUptimeMs = nowUptimeMs
                ParkingRadarStopAction.TURN_ON
            }
            ParkingRadarMotionPhase.UNKNOWN -> ParkingRadarStopAction.NONE
        }
    }
}

/**
 * Automatically turns the parking radar off at a stop and back on when the car starts
 * moving (with hysteresis and an upper speed cutoff). Started from
 * [vad.dashing.tbox.LauncherApplication].
 *
 * Strictly event-driven: subscribes to speed, parking radar state, and CAN availability flows
 * and registers [MbCanSignal.CarSpeed] / [MbCanSignal.ParkingRadar] only while enabled.
 */
internal object LauncherParkingRadarStopAutomation {
    private const val TAG = "ParkingRadarAutomation"
    private const val SOURCE_INTEREST_ID = "automation_parking_radar_stop"
    private val REQUIRED_SIGNALS = setOf(
        MbCanSignal.CarSpeed,
        MbCanSignal.ParkingRadar,
    )

    private data class ParkingRadarInputSnapshot(
        val canAvailable: Boolean,
        val speedKmh: Float?,
        val radarState: MbCanBinaryState,
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val started = AtomicBoolean(false)
    private val lock = Any()
    private var observerJob: Job? = null
    private val controller = ParkingRadarStopController()

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var enabled: Boolean = false

    fun start(context: Context) {
        if (!started.compareAndSet(false, true)) return
        val appCtx = context.applicationContext
        appContext = appCtx
        applyCurrentSettings(appCtx)

        scope.launch {
            LauncherAppConfigStore.automationsRevisionFlow.collect {
                applyCurrentSettings(appCtx)
            }
        }
    }

    private fun applyCurrentSettings(context: Context) {
        val nextEnabled = LauncherAppConfigStore.automationParkingRadarStopEnabled(context)
        val shouldStart: Boolean
        val shouldStop: Boolean
        synchronized(lock) {
            val wasEnabled = enabled
            enabled = nextEnabled
            shouldStart = !wasEnabled && nextEnabled
            shouldStop = wasEnabled && !nextEnabled
            if (shouldStop) {
                observerJob?.cancel()
                observerJob = null
                controller.reset()
            }
        }

        if (shouldStart) {
            registerSourceInterest(REQUIRED_SIGNALS)
            startObserver()
        } else if (shouldStop) {
            registerSourceInterest(emptySet())
        }
    }

    private fun registerSourceInterest(signals: Set<MbCanSignal>) {
        scope.launch {
            runCatching {
                UniversalCanRepository.setSourceSignals(SOURCE_INTEREST_ID, signals)
            }.onFailure { err ->
                Log.w(TAG, "setSourceSignals failed: ${err.message}", err)
            }
        }
    }

    private fun startObserver() {
        synchronized(lock) {
            if (!enabled) return
            observerJob?.cancel()
            val canAvailableFlow = combine(
                UniversalCanRepository.mode,
                MbCanRepository.availability,
                Android10VhalRepository.availability,
            ) { mode, mbAvail, vhalAvail ->
                when (mode) {
                    HeadUnitCanMode.Android9MbCan -> mbAvail is MbCanAvailability.Available
                    HeadUnitCanMode.Android10Vhal -> vhalAvail is MbCanAvailability.Available
                }
            }
            val speedFlow = combine(
                CanDataRepository.carSpeedAccurate,
                CanDataRepository.carSpeed,
                UniversalCanRepository.carSpeedState,
            ) { accurate, speed, hu ->
                accurate ?: speed ?: hu
            }
            observerJob = scope.launch {
                combine(
                    canAvailableFlow,
                    speedFlow,
                    UniversalCanRepository.parkingRadarState,
                ) { canAvailable, speed, radarState ->
                    ParkingRadarInputSnapshot(
                        canAvailable = canAvailable,
                        speedKmh = speed,
                        radarState = radarState,
                    )
                }
                    .distinctUntilChanged()
                    .collect { snapshot ->
                        runCatching { evaluateSnapshot(snapshot) }
                            .onFailure { err -> Log.w(TAG, "evaluate failed: ${err.message}", err) }
                    }
            }
        }
    }

    private fun evaluateSnapshot(snapshot: ParkingRadarInputSnapshot) {
        if (!snapshot.canAvailable) return
        val context = appContext ?: return
        val actionToSend: ParkingRadarStopAction
        synchronized(lock) {
            if (!enabled) return
            actionToSend = controller.evaluate(
                speedKmh = snapshot.speedKmh,
                radarState = snapshot.radarState,
                nowUptimeMs = SystemClock.uptimeMillis(),
            )
            if (actionToSend == ParkingRadarStopAction.NONE) return
        }

        val value = when (actionToSend) {
            ParkingRadarStopAction.TURN_ON ->
                MbCanKnownVehiclePropertyId.PARKING_RADAR_SWITCH_VALUE_ON
            ParkingRadarStopAction.TURN_OFF ->
                MbCanKnownVehiclePropertyId.PARKING_RADAR_SWITCH_VALUE_OFF
            ParkingRadarStopAction.NONE -> return
        }
        sendSetMbCanProperty(
            context,
            MbCanKnownVehiclePropertyId.PARKING_RADAR_SWITCH,
            value,
            recordForTraining = false,
        )
        Log.i(TAG, "parking radar -> $actionToSend speed=${snapshot.speedKmh}")
        DclLogRecorder.log("AUTOMATION", "parkingRadar $actionToSend speed=${snapshot.speedKmh}")
    }
}
