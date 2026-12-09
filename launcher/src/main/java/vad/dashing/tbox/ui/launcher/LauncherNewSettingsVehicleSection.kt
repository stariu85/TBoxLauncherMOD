package vad.dashing.tbox.ui.launcher

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import vad.dashing.tbox.CanDataViewModel
import vad.dashing.tbox.GearboxType
import vad.dashing.tbox.HeadUnitCanMode
import vad.dashing.tbox.R
import vad.dashing.tbox.SettingsManager
import vad.dashing.tbox.mbcan.UniversalCanRepository
import vad.dashing.tbox.valueToString
import kotlin.math.roundToInt

internal const val NEW_SETTING_VEHICLE_GEARBOX_TYPE = "vehicle_gearbox_type"
internal const val NEW_SETTING_VEHICLE_CRUISE_TYPE = "vehicle_cruise_type"
internal const val NEW_SETTING_VEHICLE_CCS_PULSE_OFF_MS = "vehicle_ccs_pulse_off_ms"
internal const val NEW_SETTING_VEHICLE_HU_ANDROID_VERSION = "vehicle_hu_android_version"
internal const val NEW_SETTING_VEHICLE_FUEL_PRICE = "vehicle_fuel_price"
internal const val NEW_SETTING_VEHICLE_FUEL_TANK_CAPACITY = "vehicle_fuel_tank_capacity"
internal const val NEW_SETTING_VEHICLE_IGNORE_IDLE_FUEL = "vehicle_ignore_idle_fuel"
internal const val NEW_SETTING_VEHICLE_TIRE_LOW_TEMP_ALERT = "vehicle_tire_low_temp_alert"

private val VEHICLE_NEW_SETTING_IDS = setOf(
    NEW_SETTING_VEHICLE_GEARBOX_TYPE,
    NEW_SETTING_VEHICLE_CRUISE_TYPE,
    NEW_SETTING_VEHICLE_CCS_PULSE_OFF_MS,
    NEW_SETTING_VEHICLE_HU_ANDROID_VERSION,
    NEW_SETTING_VEHICLE_FUEL_PRICE,
    NEW_SETTING_VEHICLE_FUEL_TANK_CAPACITY,
    NEW_SETTING_VEHICLE_IGNORE_IDLE_FUEL,
    NEW_SETTING_VEHICLE_TIRE_LOW_TEMP_ALERT,
)

internal fun isVehicleNewSettingId(settingId: String): Boolean =
    (settingId in VEHICLE_NEW_SETTING_IDS) || isVehicleCarSettingsNewSettingId(settingId)

@Composable
internal fun NewSettingsVehicleGeneralSection() {
    val context = LocalContext.current
    val cruiseTypeRevision by LauncherAppConfigStore.cruiseTypeRevisionFlow
        .collectAsStateWithLifecycle()
    val isConventional = remember(context, cruiseTypeRevision) {
        LauncherAppConfigStore.isConventionalCruise(context)
    }

    NewSettingsSectionCard {
        RenderVehicleNewSetting(
            settingId = NEW_SETTING_VEHICLE_GEARBOX_TYPE,
            showLocationContext = false,
        )
        RenderVehicleNewSetting(
            settingId = NEW_SETTING_VEHICLE_CRUISE_TYPE,
            showLocationContext = false,
        )
        RenderVehicleNewSetting(
            settingId = NEW_SETTING_VEHICLE_HU_ANDROID_VERSION,
            showLocationContext = false,
        )
        AnimatedVisibility(visible = isConventional) {
            Column(modifier = Modifier.fillMaxWidth()) {
                RenderVehicleNewSetting(
                    settingId = NEW_SETTING_VEHICLE_CCS_PULSE_OFF_MS,
                    showLocationContext = false,
                )
            }
        }
        RenderVehicleNewSetting(
            settingId = NEW_SETTING_VEHICLE_FUEL_PRICE,
            showLocationContext = false,
        )
        RenderVehicleNewSetting(
            settingId = NEW_SETTING_VEHICLE_FUEL_TANK_CAPACITY,
            showLocationContext = false,
        )
        RenderVehicleNewSetting(
            settingId = NEW_SETTING_VEHICLE_IGNORE_IDLE_FUEL,
            showLocationContext = false,
        )
    }
}

@Composable
internal fun NewSettingsVehicleTiresSection(
    canViewModel: CanDataViewModel,
) {
    val context = LocalContext.current
    val tiresReal by LauncherTireRepository.state.collectAsStateWithLifecycle()
    val wheelsPressure by canViewModel.wheelsPressure.collectAsStateWithLifecycle()
    val wheelsTemperature by canViewModel.wheelsTemperature.collectAsStateWithLifecycle()
    val mergedTires = remember(tiresReal, wheelsPressure, wheelsTemperature) {
        mergeTireStateWithCanData(tiresReal, wheelsPressure, wheelsTemperature)
    }
    val effectiveTires = LauncherDevVehicleState.tireStateOrNull() ?: mergedTires

    val tirePressureConfigRevision by LauncherAppConfigStore.tirePressureConfigRevisionFlow
        .collectAsStateWithLifecycle()
    val showHundredths = remember(context, tirePressureConfigRevision) {
        LauncherAppConfigStore.tirePressureShowHundredths(context)
    }

    // Read-only wheel telemetry rows: FL, FR, RL, RR
    NewSettingsSectionCard(compact = true) {
        NewSettingsVehicleWheelRow(
            label = stringResource(R.string.launcher_vs_wheel_fl),
            wheel = effectiveTires.fl,
            showHundredths = showHundredths,
        )
        NewSettingsVehicleWheelRow(
            label = stringResource(R.string.launcher_vs_wheel_fr),
            wheel = effectiveTires.fr,
            showHundredths = showHundredths,
        )
        NewSettingsVehicleWheelRow(
            label = stringResource(R.string.launcher_vs_wheel_rl),
            wheel = effectiveTires.rl,
            showHundredths = showHundredths,
        )
        NewSettingsVehicleWheelRow(
            label = stringResource(R.string.launcher_vs_wheel_rr),
            wheel = effectiveTires.rr,
            showHundredths = showHundredths,
        )
    }

    // 7. Low tire temperature alert
    NewSettingsSectionCard(compact = true) {
        RenderVehicleNewSetting(
            settingId = NEW_SETTING_VEHICLE_TIRE_LOW_TEMP_ALERT,
            showLocationContext = false,
        )
    }
}

@Composable
private fun NewSettingsVehicleWheelRow(
    label: String,
    wheel: LauncherTireWheelState,
    showHundredths: Boolean,
) {
    val dash = stringResource(R.string.launcher_vs_value_unknown)
    val pressureAccuracy = if (showHundredths) 2 else 1
    val pressureText = if (wheel.calibrating) {
        dash
    } else {
        wheel.pressureBar?.let { "${valueToString(it, pressureAccuracy)} bar" } ?: dash
    }
    val tempText = wheel.temperatureC?.let { "$it°" } ?: dash
    NewSettingsValueRow(
        label = label,
        value = "$pressureText · $tempText",
    )
}

@Composable
internal fun RenderVehicleNewSetting(
    settingId: String,
    showLocationContext: Boolean,
) {
    if (isVehicleCarSettingsNewSettingId(settingId)) {
        RenderVehicleCarSettingsNewSetting(
            settingId = settingId,
            showLocationContext = showLocationContext,
        )
        return
    }
    val context = LocalContext.current
    val subcategoryRes = when (settingId) {
        NEW_SETTING_VEHICLE_TIRE_LOW_TEMP_ALERT -> R.string.new_settings_sub_vehicle_tires
        else -> R.string.new_settings_sub_vehicle_general
    }
    val locationPrefix = "${stringResource(R.string.new_settings_category_vehicle)} • ${stringResource(subcategoryRes)}"

    fun descWithLocation(base: String? = null): String? = when {
        !showLocationContext -> base
        base.isNullOrBlank() -> locationPrefix
        else -> "$locationPrefix\n$base"
    }

    when (settingId) {
        NEW_SETTING_VEHICLE_GEARBOX_TYPE -> {
            val gearboxTypeRevision by LauncherAppConfigStore.gearboxTypeRevisionFlow
                .collectAsStateWithLifecycle()
            val gearboxType = remember(context, gearboxTypeRevision) {
                LauncherAppConfigStore.gearboxType(context)
            }
            val options = listOf(
                NewSettingsOption(
                    value = GearboxType.DCT_7,
                    label = stringResource(R.string.new_settings_vehicle_gearbox_7dct),
                ),
                NewSettingsOption(
                    value = GearboxType.DCT_6,
                    label = stringResource(R.string.new_settings_vehicle_gearbox_6dct),
                ),
                NewSettingsOption(
                    value = GearboxType.MANUAL,
                    label = stringResource(R.string.new_settings_vehicle_gearbox_manual),
                ),
            )
            NewSettingsOptionGroup(
                title = stringResource(R.string.launcher_gearbox_type_title),
                description = descWithLocation(stringResource(R.string.launcher_gearbox_type_desc)),
                options = options,
                selectedValue = gearboxType,
                settingId = settingId,
                onSelect = { nextType ->
                    LauncherAppConfigStore.setGearboxType(context, nextType)
                },
            )
        }

        NEW_SETTING_VEHICLE_CRUISE_TYPE -> {
            val cruiseTypeRevision by LauncherAppConfigStore.cruiseTypeRevisionFlow
                .collectAsStateWithLifecycle()
            val isConventional = remember(context, cruiseTypeRevision) {
                LauncherAppConfigStore.isConventionalCruise(context)
            }
            val selectedCruiseType = if (isConventional) {
                CRUISE_TYPE_CONVENTIONAL
            } else {
                CRUISE_TYPE_ADAPTIVE
            }
            val options = listOf(
                NewSettingsOption(
                    value = CRUISE_TYPE_ADAPTIVE,
                    label = stringResource(R.string.launcher_cruise_type_adaptive),
                ),
                NewSettingsOption(
                    value = CRUISE_TYPE_CONVENTIONAL,
                    label = stringResource(R.string.launcher_cruise_type_conventional),
                ),
            )
            NewSettingsOptionGroup(
                title = stringResource(R.string.launcher_cruise_type_title),
                description = descWithLocation(stringResource(R.string.launcher_cruise_type_desc)),
                options = options,
                selectedValue = selectedCruiseType,
                settingId = settingId,
                onSelect = { nextType ->
                    LauncherAppConfigStore.setCruiseType(context, nextType)
                },
            )
        }

        NEW_SETTING_VEHICLE_HU_ANDROID_VERSION -> {
            val huAndroidRevision by LauncherAppConfigStore.headUnitCanModeRevisionFlow
                .collectAsStateWithLifecycle()
            val selectedMode = remember(context, huAndroidRevision) {
                LauncherAppConfigStore.headUnitCanMode(context)
            }
            val coroutineScope = rememberCoroutineScope()
            val options = listOf(
                NewSettingsOption(
                    value = HeadUnitCanMode.Android9MbCan,
                    label = stringResource(R.string.launcher_hu_android_version_9),
                ),
                NewSettingsOption(
                    value = HeadUnitCanMode.Android10Vhal,
                    label = stringResource(R.string.launcher_hu_android_version_10),
                ),
            )
            NewSettingsOptionGroup(
                title = stringResource(R.string.launcher_hu_android_version_title),
                description = descWithLocation(stringResource(R.string.launcher_hu_android_version_desc)),
                options = options,
                selectedValue = selectedMode,
                settingId = settingId,
                onSelect = { nextMode ->
                    LauncherAppConfigStore.setHeadUnitCanMode(context, nextMode)
                    coroutineScope.launch {
                        runCatching { SettingsManager(context).saveHeadUnitCanMode(nextMode) }
                        UniversalCanRepository.setMode(nextMode)
                    }
                },
            )
        }

        NEW_SETTING_VEHICLE_CCS_PULSE_OFF_MS -> {
            val rev by LauncherAppConfigStore.cruisePresetsRevisionFlow
                .collectAsStateWithLifecycle()
            val ccsPulseOffMs = remember(context, rev) {
                LauncherAppConfigStore.ccsPulseOffMs(context)
            }
            NewSettingsSliderRow(
                label = stringResource(R.string.launcher_ccs_pulse_timing_title),
                value = ccsPulseOffMs.toFloat(),
                valueText = "${ccsPulseOffMs}ms",
                valueRange = 50f..1500f,
                steps = ((1500 - 50) / 25) - 1,
                description = descWithLocation(stringResource(R.string.launcher_ccs_pulse_timing_desc)),
                settingId = settingId,
                onValueChange = { raw ->
                    val snapped = ((raw / 25f).roundToInt() * 25).coerceIn(50, 1500).toLong()
                    LauncherAppConfigStore.setCcsPulseOffMs(context, snapped)
                },
            )
        }

        NEW_SETTING_VEHICLE_FUEL_PRICE -> {
            val rev by LauncherAppConfigStore.cruisePresetsRevisionFlow
                .collectAsStateWithLifecycle()
            val fuelPrice = remember(context, rev) {
                LauncherAppConfigStore.fuelPriceRub(context)
            }
            NewSettingsSliderRow(
                label = stringResource(R.string.launcher_fuel_price_title),
                value = fuelPrice,
                valueText = "${valueToString(fuelPrice, 1)} ${stringResource(R.string.unit_ruble)}",
                valueRange = FUEL_PRICE_MIN..FUEL_PRICE_MAX,
                description = descWithLocation(stringResource(R.string.launcher_fuel_price_desc)),
                settingId = settingId,
                onValueChange = { raw ->
                    val rounded = ((raw * 10f).roundToInt() / 10f)
                        .coerceIn(FUEL_PRICE_MIN, FUEL_PRICE_MAX)
                    LauncherAppConfigStore.setFuelPriceRub(context, rounded)
                },
            )
        }

        NEW_SETTING_VEHICLE_FUEL_TANK_CAPACITY -> {
            val rev by LauncherAppConfigStore.cruisePresetsRevisionFlow
                .collectAsStateWithLifecycle()
            val capacity = remember(context, rev) {
                LauncherAppConfigStore.fuelTankCapacityLiters(context)
            }
            NewSettingsSliderRow(
                label = stringResource(R.string.launcher_fuel_tank_capacity_title),
                value = capacity,
                valueText = "${capacity.roundToInt()} ${stringResource(R.string.unit_liter)}",
                valueRange = FUEL_TANK_CAPACITY_MIN..FUEL_TANK_CAPACITY_MAX,
                description = descWithLocation(stringResource(R.string.launcher_fuel_tank_capacity_desc)),
                settingId = settingId,
                onValueChange = { raw ->
                    val rounded = raw.roundToInt().toFloat()
                        .coerceIn(FUEL_TANK_CAPACITY_MIN, FUEL_TANK_CAPACITY_MAX)
                    LauncherAppConfigStore.setFuelTankCapacityLiters(context, rounded)
                },
            )
        }

        NEW_SETTING_VEHICLE_IGNORE_IDLE_FUEL -> {
            val revision by LauncherAppConfigStore.ignoreIdleFuelRevisionFlow
                .collectAsStateWithLifecycle()
            val ignore = remember(context, revision) {
                LauncherAppConfigStore.ignoreIdleFuel(context)
            }
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_ignore_idle_fuel_title),
                description = descWithLocation(
                    stringResource(R.string.launcher_ignore_idle_fuel_desc),
                ),
                active = ignore,
                settingId = settingId,
                onClick = {
                    LauncherAppConfigStore.setIgnoreIdleFuel(context, !ignore)
                },
            )
        }

        NEW_SETTING_VEHICLE_TIRE_LOW_TEMP_ALERT -> {
            val revision by LauncherAppConfigStore.tirePressureConfigRevisionFlow
                .collectAsStateWithLifecycle()
            val enabled = remember(context, revision) {
                LauncherAppConfigStore.tireLowTempAlertEnabled(context)
            }
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_vs_tire_low_temp_alert),
                description = descWithLocation(),
                active = enabled,
                settingId = settingId,
                onClick = {
                    LauncherAppConfigStore.setTireLowTempAlertEnabled(context, !enabled)
                },
            )
        }
    }
}
