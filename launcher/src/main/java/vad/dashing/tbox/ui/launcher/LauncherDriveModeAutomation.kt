package vad.dashing.tbox.ui.launcher

import android.content.Context
import android.util.Log
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import vad.dashing.tbox.CanDataRepository
import vad.dashing.tbox.DclLogRecorder
import vad.dashing.tbox.mbcan.MbCanCommand
import vad.dashing.tbox.mbcan.MbCanKnownVehiclePropertyId
import vad.dashing.tbox.mbcan.UniversalCanRepository
import vad.dashing.tbox.resolveDriveModeDisplayLabel

internal enum class SpeedDriveModeTarget {
    NONE,
    ECO,
    NOR,
}

internal data class DriveModeCommandValues(
    val standard: Int,
    val wet6Dct: Int,
)

/**
 * Selects the mode target for the speed thresholds. The thresholds are exclusive:
 * NOR starts above its threshold and ECO starts below its threshold; the band between them
 * (as well as the threshold values themselves) leaves the current mode unchanged.
 */
internal fun resolveSpeedDriveModeTarget(
    speedKmh: Float?,
    ecoThresholdKmh: Int,
    norThresholdKmh: Int,
): SpeedDriveModeTarget {
    if (speedKmh == null || !speedKmh.isFinite() || speedKmh < 0f) {
        return SpeedDriveModeTarget.NONE
    }
    if (ecoThresholdKmh >= norThresholdKmh) return SpeedDriveModeTarget.NONE
    return when {
        speedKmh > norThresholdKmh -> SpeedDriveModeTarget.NOR
        speedKmh < ecoThresholdKmh -> SpeedDriveModeTarget.ECO
        else -> SpeedDriveModeTarget.NONE
    }
}

/**
 * Edge-triggered wrapper around [resolveSpeedDriveModeTarget].
 *
 * The first valid observation after creation or [reset] applies the current speed band once.
 * After that, a target is returned only when the band changes: entering the NOR band returns
 * [SpeedDriveModeTarget.NOR], entering the ECO band returns [SpeedDriveModeTarget.ECO].
 * Staying in the same band, the hysteresis band, and invalid readings return NONE; invalid
 * readings keep the last known band.
 */
internal class SpeedDriveModeStateMachine {
    private var lastTarget: SpeedDriveModeTarget? = null

    fun reset() {
        lastTarget = null
    }

    fun evaluate(
        speedKmh: Float?,
        ecoThresholdKmh: Int,
        norThresholdKmh: Int,
    ): SpeedDriveModeTarget {
        if (speedKmh == null || !speedKmh.isFinite() || speedKmh < 0f) {
            return SpeedDriveModeTarget.NONE
        }
        if (ecoThresholdKmh >= norThresholdKmh) {
            lastTarget = SpeedDriveModeTarget.NONE
            return SpeedDriveModeTarget.NONE
        }
        val target = resolveSpeedDriveModeTarget(speedKmh, ecoThresholdKmh, norThresholdKmh)
        val previous = lastTarget
        lastTarget = target
        if (target == SpeedDriveModeTarget.NONE || target == previous) {
            return SpeedDriveModeTarget.NONE
        }
        return target
    }
}

internal fun driveModeCommandValuesFor(target: SpeedDriveModeTarget): DriveModeCommandValues? =
    when (target) {
        SpeedDriveModeTarget.NOR -> DriveModeCommandValues(standard = 0, wet6Dct = 2)
        SpeedDriveModeTarget.ECO -> DriveModeCommandValues(standard = 2, wet6Dct = 1)
        SpeedDriveModeTarget.NONE -> null
    }

/** With the "only ECO/NOR" guard enabled, any other manually selected mode is left alone. */
internal fun isDriveModeSwitchAllowedByMode(
    currentModeLabel: String,
    onlyEcoNor: Boolean,
): Boolean = !onlyEcoNor ||
    currentModeLabel.equals("ECO", ignoreCase = true) ||
    currentModeLabel.equals("NOR", ignoreCase = true)

/**
 * Speed-based NOR/ECO drive-mode automation. Started from [vad.dashing.tbox.LauncherApplication].
 * The state is evaluated once per second. A CAN command is sent only for a fresh crossing of a
 * speed threshold (or the first observation after enabling) when the current mode differs.
 */
internal object LauncherDriveModeAutomation {
    private const val TAG = "DriveModeAutomation"
    private const val POLL_INTERVAL_MS = 1_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val started = AtomicBoolean(false)
    private val stateMachine = SpeedDriveModeStateMachine()

    @Volatile
    private var appContext: Context? = null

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

    private suspend fun evaluateOnce() {
        val context = appContext ?: return
        if (!LauncherAppConfigStore.automationDriveModeSpeedEnabled(context)) {
            stateMachine.reset()
            return
        }
        val (ecoThreshold, norThreshold) =
            LauncherAppConfigStore.automationDriveModeSpeedThresholds(context)
        val speed = CanDataRepository.carSpeedAccurate.value
            ?: CanDataRepository.carSpeed.value
            ?: UniversalCanRepository.carSpeedState.value
        val target = stateMachine.evaluate(speed, ecoThreshold, norThreshold)
        if (target == SpeedDriveModeTarget.NONE) return

        val currentModeLabel = resolveDriveModeDisplayLabel(
            driveModeRaw = UniversalCanRepository.carSettingsDriveMode.value,
            driveModeWetRaw = UniversalCanRepository.carSettingsDriveMode6dctWet.value,
            gearBoxDriveMode = CanDataRepository.gearBoxDriveMode.value,
            is6DCT = CanDataRepository.is6DctGearbox.value,
        )
        if (currentModeLabel == target.name) return
        val onlyEcoNor = LauncherAppConfigStore.automationDriveModeOnlyEcoNor(context)
        if (!isDriveModeSwitchAllowedByMode(currentModeLabel, onlyEcoNor)) return

        val command = driveModeCommandValuesFor(target) ?: return
        UniversalCanRepository.execute(
            MbCanCommand.SetProperty(
                MbCanKnownVehiclePropertyId.VEHICLE_DRIVEMODE,
                command.standard,
            ),
        )
        if (!CanDataRepository.isManualGearbox.value) {
            UniversalCanRepository.execute(
                MbCanCommand.SetProperty(
                    MbCanKnownVehiclePropertyId.VEHICLE_DRIVEMODE_6DCT_WET,
                    command.wet6Dct,
                ),
            )
        }
        Log.i(
            TAG,
            "speed mode -> $target speed=$speed eco=$ecoThreshold nor=$norThreshold",
        )
        DclLogRecorder.log(
            "AUTOMATION",
            "driveMode $target speed=$speed eco=$ecoThreshold nor=$norThreshold",
        )
    }
}
