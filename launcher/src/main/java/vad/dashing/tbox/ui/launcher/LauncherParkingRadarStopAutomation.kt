package vad.dashing.tbox.ui.launcher

import android.content.Context
import android.os.SystemClock
import android.util.Log
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import vad.dashing.tbox.CanDataRepository
import vad.dashing.tbox.DclLogRecorder
import vad.dashing.tbox.HeadUnitCanMode
import vad.dashing.tbox.mbcan.Android10VhalRepository
import vad.dashing.tbox.mbcan.MbCanAvailability
import vad.dashing.tbox.mbcan.MbCanBinaryState
import vad.dashing.tbox.mbcan.MbCanKnownVehiclePropertyId
import vad.dashing.tbox.mbcan.MbCanRepository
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
 */
internal object LauncherParkingRadarStopAutomation {
    private const val TAG = "ParkingRadarAutomation"
    private const val POLL_INTERVAL_MS = 1_000L
    private const val RETRY_COOLDOWN_MS = 3_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val started = AtomicBoolean(false)

    @Volatile
    private var appContext: Context? = null

    private var lastCommandAction: ParkingRadarStopAction = ParkingRadarStopAction.NONE
    private var lastCommandAtUptimeMs: Long = 0L

    fun start(context: Context) {
        if (!started.compareAndSet(false, true)) return
        appContext = context.applicationContext
        scope.launch {
            while (isActive) {
                runCatching { evaluateOnce() }
                    .onFailure { err -> Log.w(TAG, "evaluate failed: ${err.message}", err) }
                delay(POLL_INTERVAL_MS)
            }
        }
    }

    private fun isActiveCanAvailable(): Boolean =
        when (UniversalCanRepository.mode.value) {
            HeadUnitCanMode.Android9MbCan ->
                MbCanRepository.availability.value is MbCanAvailability.Available
            HeadUnitCanMode.Android10Vhal ->
                Android10VhalRepository.availability.value is MbCanAvailability.Available
        }

    private fun evaluateOnce() {
        val context = appContext ?: return
        if (!LauncherAppConfigStore.automationParkingRadarStopEnabled(context)) {
            lastCommandAction = ParkingRadarStopAction.NONE
            lastCommandAtUptimeMs = 0L
            return
        }
        if (!isActiveCanAvailable()) return

        val speed = CanDataRepository.carSpeedAccurate.value
            ?: CanDataRepository.carSpeed.value
            ?: UniversalCanRepository.carSpeedState.value
        val action = resolveParkingRadarStopAction(
            speedKmh = speed,
            radarState = UniversalCanRepository.parkingRadarState.value,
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
        val value = when (action) {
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
        Log.i(TAG, "parking radar -> $action speed=$speed")
        DclLogRecorder.log("AUTOMATION", "parkingRadar $action speed=$speed")
    }
}
