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

internal enum class ParkingRadarStopAction {
    NONE,
    TURN_ON,
    TURN_OFF,
}

/**
 * Speeds at or below [PARKING_RADAR_STOP_SPEED_THRESHOLD_KMH] are treated as a stop.
 * Above it the parking radar must be on; at a stop it must be off.
 */
internal fun resolveParkingRadarStopAction(
    speedKmh: Float?,
    radarState: MbCanBinaryState,
): ParkingRadarStopAction {
    if (speedKmh == null || !speedKmh.isFinite()) {
        return ParkingRadarStopAction.NONE
    }
    val isMoving = abs(speedKmh) > PARKING_RADAR_STOP_SPEED_THRESHOLD_KMH
    return if (isMoving) {
        if (radarState is MbCanBinaryState.On) {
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
 * Automatically turns the parking radar off at a stop and back on when the car starts
 * moving (speed above the 0.5 km/h tolerance). Started from
 * [vad.dashing.tbox.LauncherApplication].
 *
 * Strictly event-driven: subscribes to speed, parking radar state, and CAN availability flows
 * and registers [MbCanSignal.CarSpeed] / [MbCanSignal.ParkingRadar] only while enabled.
 */
internal object LauncherParkingRadarStopAutomation {
    private const val TAG = "ParkingRadarAutomation"
    private const val SOURCE_INTEREST_ID = "automation_parking_radar_stop"
    private const val RETRY_COOLDOWN_MS = 3_000L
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

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var enabled: Boolean = false

    private var lastCommandAction: ParkingRadarStopAction = ParkingRadarStopAction.NONE
    private var lastCommandAtUptimeMs: Long = 0L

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
                lastCommandAction = ParkingRadarStopAction.NONE
                lastCommandAtUptimeMs = 0L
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
            val action = resolveParkingRadarStopAction(
                speedKmh = snapshot.speedKmh,
                radarState = snapshot.radarState,
            )
            if (action == ParkingRadarStopAction.NONE) {
                lastCommandAction = ParkingRadarStopAction.NONE
                return
            }
            val now = SystemClock.uptimeMillis()
            if (action == lastCommandAction && now - lastCommandAtUptimeMs < RETRY_COOLDOWN_MS) {
                return
            }
            lastCommandAction = action
            lastCommandAtUptimeMs = now
            actionToSend = action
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
        )
        Log.i(TAG, "parking radar -> $actionToSend speed=${snapshot.speedKmh}")
        DclLogRecorder.log("AUTOMATION", "parkingRadar $actionToSend speed=${snapshot.speedKmh}")
    }
}
