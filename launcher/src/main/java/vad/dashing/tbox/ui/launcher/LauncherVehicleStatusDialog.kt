package vad.dashing.tbox.ui.launcher

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import vad.dashing.tbox.valueToString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import vad.dashing.tbox.CanDataRepository
import vad.dashing.tbox.R
import kotlin.math.roundToInt

internal object LauncherVehicleStatusDialogState {
    var isVisible by mutableStateOf(false)
        private set

    fun show(context: android.content.Context? = vad.dashing.tbox.LauncherHomeActivityHolder.instance) {
        if (vad.dashing.tbox.assistant.AssistantTrainingRecorder.isRecording) {
            vad.dashing.tbox.assistant.AssistantTrainingRecorder.record(
                vad.dashing.tbox.assistant.LearnedAction.OpenOverlay(
                    vad.dashing.tbox.assistant.LearnedAction.OVERLAY_VEHICLE_STATUS,
                ),
            )
        }
        if (context == null || !LauncherVehicleStatusOverlayWindow.show(context)) {
            isVisible = true
        }
    }

    fun hide() {
        isVisible = false
        LauncherVehicleStatusOverlayWindow.hide()
    }
}

internal enum class LauncherVehicleHealthStatus {
    Ok,       // Зелёный значок OK в кругу
    Warning,  // Жёлтый значок "восклицательный знак в треугольнике"
    Error,    // Красный значок Warning! в прямоугольной рамке
}

internal fun computeVehicleHealthStatus(
    alerts: List<LauncherVehicleAlert>,
    hasTireAttention: Boolean,
    hasTireTempAttention: Boolean = false,
    srrSystem: LauncherSrrSystemState,
    accMode: LauncherAdasAccMode,
    simShowAll: Boolean,
): LauncherVehicleHealthStatus {
    val hasCritical = simShowAll ||
            alerts.any { it.severity == LauncherAlertSeverity.Critical } ||
            hasTireAttention ||
            srrSystem == LauncherSrrSystemState.Fault

    if (hasCritical) return LauncherVehicleHealthStatus.Error

    val hasWarning = alerts.any { it.severity == LauncherAlertSeverity.Warning } ||
            hasTireTempAttention ||
            accMode == LauncherAdasAccMode.Fault

    if (hasWarning) return LauncherVehicleHealthStatus.Warning

    return LauncherVehicleHealthStatus.Ok
}

@Composable
internal fun rememberVehicleHealthStatus(): LauncherVehicleHealthStatus {
    val context = LocalContext.current
    val tirePressureConfigRevision by LauncherAppConfigStore.tirePressureConfigRevisionFlow.collectAsStateWithLifecycle()
    val tirePressureLowThreshold = remember(context, tirePressureConfigRevision) {
        LauncherAppConfigStore.tirePressureLowThreshold(context)
    }
    val allowLowTempAlert = remember(context, tirePressureConfigRevision) {
        LauncherAppConfigStore.tireLowTempAlertEnabled(context)
    }
    val alertsState by LauncherVehicleAlertsRepository.state.collectAsStateWithLifecycle()
    val adasState by LauncherAdasRepository.state.collectAsStateWithLifecycle()
    val tiresState by LauncherTireRepository.state.collectAsStateWithLifecycle()
    val wheelsPressure by CanDataRepository.wheelsPressure.collectAsStateWithLifecycle()
    val wheelsTemperature by CanDataRepository.wheelsTemperature.collectAsStateWithLifecycle()
    val effectiveTires = remember(tiresState, wheelsPressure, wheelsTemperature) {
        mergeTireStateWithCanData(tiresState, wheelsPressure, wheelsTemperature)
    }
    val simShowAll = LauncherDevVehicleState.showAllIndicators

    val alerts = if (simShowAll) alertsState.alerts else alertsState.alerts.filterNot { it.id.isBodyOpenAlert }
    val adas = LauncherDevVehicleState.adasStateOrNull() ?: adasState

    return remember(alerts, effectiveTires, tirePressureLowThreshold, allowLowTempAlert, adas, simShowAll) {
        computeVehicleHealthStatus(
            alerts = alerts,
            hasTireAttention = effectiveTires.hasLowPressure(tirePressureLowThreshold),
            hasTireTempAttention = allowLowTempAlert && effectiveTires.hasLowTemperature(),
            srrSystem = adas.srrSystem,
            accMode = adas.accMode,
            simShowAll = simShowAll,
        )
    }
}

internal data class LauncherVehicleStatusDetailItem(
    val title: String,
    val description: String,
    val severity: LauncherAlertSeverity,
)

internal val LauncherAlertId.detailDescriptionRes: Int
    get() = when (this) {
        LauncherAlertId.SeatBeltDriver -> R.string.launcher_alert_seatbelt_driver_desc
        LauncherAlertId.SeatBeltPassenger -> R.string.launcher_alert_seatbelt_passenger_desc
        LauncherAlertId.SeatBeltRearLeft -> R.string.launcher_alert_seatbelt_rl_desc
        LauncherAlertId.SeatBeltRearMid -> R.string.launcher_alert_seatbelt_rm_desc
        LauncherAlertId.SeatBeltRearRight -> R.string.launcher_alert_seatbelt_rr_desc
        LauncherAlertId.DoorDriver -> R.string.launcher_alert_door_fl_desc
        LauncherAlertId.DoorPassenger -> R.string.launcher_alert_door_fr_desc
        LauncherAlertId.DoorRearLeft -> R.string.launcher_alert_door_rl_desc
        LauncherAlertId.DoorRearRight -> R.string.launcher_alert_door_rr_desc
        LauncherAlertId.HoodOpen -> R.string.launcher_alert_hood_desc
        LauncherAlertId.TrunkOpen -> R.string.launcher_alert_trunk_desc
        LauncherAlertId.TirePressure -> R.string.launcher_alert_tire_desc
        LauncherAlertId.TireTemperature -> R.string.launcher_alert_tire_temperature_desc
        LauncherAlertId.LowFuel -> R.string.launcher_alert_fuel_desc
        LauncherAlertId.Speeding -> R.string.launcher_alert_speeding_desc
        LauncherAlertId.HighTemperature -> R.string.launcher_alert_high_temp_desc
        LauncherAlertId.PressBrake -> R.string.launcher_alert_press_brake_desc
        LauncherAlertId.SysFault -> R.string.launcher_alert_sys_fault_desc
        LauncherAlertId.BattFault -> R.string.launcher_alert_batt_fault_desc
        LauncherAlertId.ChargeFault -> R.string.launcher_alert_charge_fault_desc
        LauncherAlertId.HvFaultStop -> R.string.launcher_alert_hv_fault_desc
        LauncherAlertId.PowerModeFail -> R.string.launcher_alert_power_mode_desc
        LauncherAlertId.LowBatterySoc -> R.string.launcher_alert_low_soc_desc
        LauncherAlertId.KeyBatteryLow -> R.string.launcher_alert_key_battery_desc
    }

@Composable
internal fun rememberVehicleStatusDetailItems(): List<LauncherVehicleStatusDetailItem> {
    val context = LocalContext.current
    val tirePressureConfigRevision by LauncherAppConfigStore.tirePressureConfigRevisionFlow.collectAsStateWithLifecycle()
    val tirePressureShowHundredths = remember(context, tirePressureConfigRevision) {
        LauncherAppConfigStore.tirePressureShowHundredths(context)
    }
    val tirePressureLowThreshold = remember(context, tirePressureConfigRevision) {
        LauncherAppConfigStore.tirePressureLowThreshold(context)
    }
    val allowLowTempAlert = remember(context, tirePressureConfigRevision) {
        LauncherAppConfigStore.tireLowTempAlertEnabled(context)
    }
    val alertsState by LauncherVehicleAlertsRepository.state.collectAsStateWithLifecycle()
    val adasState by LauncherAdasRepository.state.collectAsStateWithLifecycle()
    val tiresState by LauncherTireRepository.state.collectAsStateWithLifecycle()
    val wheelsPressure by CanDataRepository.wheelsPressure.collectAsStateWithLifecycle()
    val wheelsTemperature by CanDataRepository.wheelsTemperature.collectAsStateWithLifecycle()
    val effectiveTires = remember(tiresState, wheelsPressure, wheelsTemperature) {
        mergeTireStateWithCanData(tiresState, wheelsPressure, wheelsTemperature)
    }
    val simShowAll = LauncherDevVehicleState.showAllIndicators

    val alerts = if (simShowAll) alertsState.alerts else alertsState.alerts.filterNot { it.id.isBodyOpenAlert }
    val adas = LauncherDevVehicleState.adasStateOrNull() ?: adasState

    return buildList {
        alerts.forEach { alert ->
            add(
                LauncherVehicleStatusDetailItem(
                    title = stringResource(alert.id.labelRes),
                    description = stringResource(alert.id.detailDescriptionRes),
                    severity = alert.severity,
                )
            )
        }

        val corners = listOf(
            stringResource(R.string.launcher_vehicle_status_tire_fl) to effectiveTires.fl,
            stringResource(R.string.launcher_vehicle_status_tire_fr) to effectiveTires.fr,
            stringResource(R.string.launcher_vehicle_status_tire_rl) to effectiveTires.rl,
            stringResource(R.string.launcher_vehicle_status_tire_rr) to effectiveTires.rr,
        )
        val lowPressureCorners = corners.filter { it.second.isLowPressure(tirePressureLowThreshold) }
        lowPressureCorners.forEach { (cornerName, wheel) ->
            val accuracy = if (tirePressureShowHundredths) 2 else 1
            val press = wheel.pressureBar?.let { "${valueToString(it, accuracy)} bar" } ?: "—"
            add(
                LauncherVehicleStatusDetailItem(
                    title = stringResource(R.string.launcher_vehicle_status_tire_low_pressure_title, cornerName),
                    description = stringResource(
                        R.string.launcher_vehicle_status_tire_low_pressure_desc,
                        press,
                        valueToString(tirePressureLowThreshold, 1),
                    ),
                    severity = LauncherAlertSeverity.Critical,
                )
            )
        }

        if (allowLowTempAlert) {
            val lowTempCorners = corners.filter { it.second.isLowTemperature() }
            lowTempCorners.forEach { (cornerName, wheel) ->
                val tempStr = wheel.temperatureC?.let { "$it°C" } ?: "—"
                add(
                    LauncherVehicleStatusDetailItem(
                        title = stringResource(R.string.launcher_vehicle_status_tire_low_temp_title, cornerName),
                        description = stringResource(
                            R.string.launcher_vehicle_status_tire_low_temp_desc,
                            tempStr,
                        ),
                        severity = LauncherAlertSeverity.Warning,
                    )
                )
            }
        }

        if (adas.srrSystem == LauncherSrrSystemState.Fault) {
            add(
                LauncherVehicleStatusDetailItem(
                    title = stringResource(R.string.launcher_vehicle_status_srr_fault_title),
                    description = stringResource(R.string.launcher_vehicle_status_srr_fault_desc),
                    severity = LauncherAlertSeverity.Critical,
                )
            )
        }

        if (adas.accMode == LauncherAdasAccMode.Fault) {
            add(
                LauncherVehicleStatusDetailItem(
                    title = stringResource(R.string.launcher_vehicle_status_radar_fault_title),
                    description = stringResource(R.string.launcher_vehicle_status_radar_fault_desc),
                    severity = LauncherAlertSeverity.Warning,
                )
            )
        }
    }
}

@Composable
internal fun LauncherVehicleStatusDialog(
    onDismissRequest: () -> Unit,
) {
    val items = rememberVehicleStatusDetailItems()
    val status = rememberVehicleHealthStatus()

    LauncherDarkAlertDialog(
        onDismissRequest = onDismissRequest,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.launcher_vehicle_status_dialog_title),
                    color = LauncherColors.TextPrimary,
                    fontSize = 34.sp,
                    fontWeight = FontWeight.Bold,
                )
                when (status) {
                    LauncherVehicleHealthStatus.Ok -> {
                        Text(
                            text = "Good",
                            color = Color(0xFF9CA3AF),
                            fontSize = 26.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    LauncherVehicleHealthStatus.Warning -> {
                        Text(
                            text = "Warning",
                            color = Color(0xFFF59E0B),
                            fontSize = 26.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    LauncherVehicleHealthStatus.Error -> {
                        Text(
                            text = "Error",
                            color = Color(0xFFEF4444),
                            fontSize = 26.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 500.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                if (items.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 30.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(60.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xFF22C55E).copy(alpha = 0.16f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = "✓",
                                    color = Color(0xFF22C55E),
                                    fontSize = 40.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                            Text(
                                text = stringResource(R.string.launcher_vehicle_status_all_good),
                                color = LauncherColors.TextPrimary,
                                fontSize = 30.sp,
                                fontWeight = FontWeight.SemiBold,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                } else {
                    items.forEach { item ->
                        val tint = when (item.severity) {
                            LauncherAlertSeverity.Critical -> Color(0xFFEF4444)
                            LauncherAlertSeverity.Warning -> Color(0xFFF59E0B)
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(LauncherColors.SurfaceDark)
                                .padding(16.dp),
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(tint.copy(alpha = 0.16f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Warning,
                                    contentDescription = null,
                                    modifier = Modifier.size(22.dp),
                                    tint = tint,
                                )
                            }
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = item.title,
                                    color = tint,
                                    fontSize = 28.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    text = item.description,
                                    color = LauncherColors.TextPrimary,
                                    fontSize = 24.sp,
                                    fontWeight = FontWeight.Normal,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismissRequest) {
                Text(
                    stringResource(R.string.action_close),
                    color = LauncherColors.AccentCyan,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        },
    )
}
