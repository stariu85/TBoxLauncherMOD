package vad.dashing.tbox.ui.launcher

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import vad.dashing.tbox.R
import kotlin.math.roundToInt

@Composable
internal fun NewSettingsAutomationsSection(
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val revision by LauncherAppConfigStore.automationsRevisionFlow.collectAsStateWithLifecycle()
    val autoOffEnabled = remember(context, revision) {
        LauncherAppConfigStore.automationRecircAutoOffEnabled(context)
    }
    val delaySeconds = remember(context, revision) {
        LauncherAppConfigStore.automationRecircAutoOffDelaySeconds(context)
    }
    var sliderSeconds by remember(context, revision) {
        mutableFloatStateOf(delaySeconds.toFloat())
    }
    val delayMin = AUTOMATION_RECIRC_AUTO_OFF_DELAY_MIN_SECONDS
    val delayMax = AUTOMATION_RECIRC_AUTO_OFF_DELAY_MAX_SECONDS
    val driveModeEnabled = remember(context, revision) {
        LauncherAppConfigStore.automationDriveModeSpeedEnabled(context)
    }
    val driveModeOnlyEcoNor = remember(context, revision) {
        LauncherAppConfigStore.automationDriveModeOnlyEcoNor(context)
    }
    val (savedEcoSpeed, savedNorSpeed) = remember(context, revision) {
        LauncherAppConfigStore.automationDriveModeSpeedThresholds(context)
    }
    var ecoSpeed by remember(context, revision) { mutableIntStateOf(savedEcoSpeed) }
    var norSpeed by remember(context, revision) { mutableIntStateOf(savedNorSpeed) }
    val gasPedalEnabled = remember(context, revision) {
        LauncherAppConfigStore.automationGasPedalSportEnabled(context)
    }
    val gasPedalOnlyEcoNor = remember(context, revision) {
        LauncherAppConfigStore.automationGasPedalOnlyEcoNor(context)
    }
    val (savedSportPercent, savedNorPercent) = remember(context, revision) {
        LauncherAppConfigStore.automationGasPedalThresholds(context)
    }
    var sportPercent by remember(context, revision) { mutableIntStateOf(savedSportPercent) }
    var norPercent by remember(context, revision) { mutableIntStateOf(savedNorPercent) }
    val gasPedalDelaySeconds = remember(context, revision) {
        LauncherAppConfigStore.automationGasPedalNorDelaySeconds(context)
    }
    var gasPedalDelaySlider by remember(context, revision) {
        mutableFloatStateOf(gasPedalDelaySeconds.toFloat())
    }
    val parkingRadarStopEnabled = remember(context, revision) {
        LauncherAppConfigStore.automationParkingRadarStopEnabled(context)
    }
    val seatHeatStepDownEnabled = remember(context, revision) {
        LauncherAppConfigStore.automationSeatHeatStepDownEnabled(context)
    }
    val seatHeatTo2Saved = remember(context, revision) {
        LauncherAppConfigStore.automationSeatHeatStepDownTo2Minutes(context)
    }
    val seatHeatTo1Saved = remember(context, revision) {
        LauncherAppConfigStore.automationSeatHeatStepDownTo1Minutes(context)
    }
    val seatHeatToOffSaved = remember(context, revision) {
        LauncherAppConfigStore.automationSeatHeatStepDownToOffMinutes(context)
    }
    var seatHeatTo2Slider by remember(context, revision) {
        mutableFloatStateOf(seatHeatTo2Saved.toFloat())
    }
    var seatHeatTo1Slider by remember(context, revision) {
        mutableFloatStateOf(seatHeatTo1Saved.toFloat())
    }
    var seatHeatToOffSlider by remember(context, revision) {
        mutableFloatStateOf(seatHeatToOffSaved.toFloat())
    }
    val seatHeatMinMinutes = AUTOMATION_SEAT_HEAT_STEP_DOWN_MIN_MINUTES
    val seatHeatMaxMinutes = AUTOMATION_SEAT_HEAT_STEP_DOWN_MAX_MINUTES
    val startupHeatEnabled = remember(context, revision) {
        LauncherAppConfigStore.automationStartupHeatEnabled(context)
    }
    val startupHeatWindscreenEnabled = remember(context, revision) {
        LauncherAppConfigStore.automationStartupHeatWindscreenEnabled(context)
    }
    val startupHeatWindscreenDefrostEnabled = remember(context, revision) {
        LauncherAppConfigStore.automationStartupHeatWindscreenDefrostEnabled(context)
    }
    val startupHeatRearMirrorsEnabled = remember(context, revision) {
        LauncherAppConfigStore.automationStartupHeatRearMirrorsEnabled(context)
    }
    val startupHeatSteeringWheelEnabled = remember(context, revision) {
        LauncherAppConfigStore.automationStartupHeatSteeringWheelEnabled(context)
    }
    val startupHeatSeatFlEnabled = remember(context, revision) {
        LauncherAppConfigStore.automationStartupHeatSeatFlEnabled(context)
    }
    val startupHeatSeatFrEnabled = remember(context, revision) {
        LauncherAppConfigStore.automationStartupHeatSeatFrEnabled(context)
    }
    val startupHeatSeatRlEnabled = remember(context, revision) {
        LauncherAppConfigStore.automationStartupHeatSeatRlEnabled(context)
    }
    val startupHeatSeatRrEnabled = remember(context, revision) {
        LauncherAppConfigStore.automationStartupHeatSeatRrEnabled(context)
    }
    val startupHeatSeatOutsideSaved = remember(context, revision) {
        LauncherAppConfigStore.automationStartupHeatSeatOutsideTempC(context)
    }
    val startupHeatSeatUseInsideTemp = remember(context, revision) {
        LauncherAppConfigStore.automationStartupHeatSeatUseInsideTemp(context)
    }
    val startupHeatSeatInsideSaved = remember(context, revision) {
        LauncherAppConfigStore.automationStartupHeatSeatInsideTempC(context)
    }
    val startupHeatGlassOutsideSaved = remember(context, revision) {
        LauncherAppConfigStore.automationStartupHeatGlassOutsideTempC(context)
    }
    var startupHeatSeatOutsideSlider by remember(context, revision) {
        mutableFloatStateOf(startupHeatSeatOutsideSaved.toFloat())
    }
    var startupHeatSeatInsideSlider by remember(context, revision) {
        mutableFloatStateOf(startupHeatSeatInsideSaved.toFloat())
    }
    var startupHeatGlassOutsideSlider by remember(context, revision) {
        mutableFloatStateOf(startupHeatGlassOutsideSaved.toFloat())
    }
    val anyStartupGlassEnabled = startupHeatWindscreenEnabled ||
        startupHeatWindscreenDefrostEnabled ||
        startupHeatRearMirrorsEnabled
    val anyStartupSeatGroupEnabled = startupHeatSteeringWheelEnabled ||
        startupHeatSeatFlEnabled ||
        startupHeatSeatFrEnabled ||
        startupHeatSeatRlEnabled ||
        startupHeatSeatRrEnabled
    val sunshadeOpenOnDriveEnabled = remember(context, revision) {
        LauncherAppConfigStore.automationSunshadeOpenOnDriveEnabled(context)
    }
    val brightScreenOnCameraEnabled = remember(context, revision) {
        LauncherAppConfigStore.automationBrightScreenOnCameraEnabled(context)
    }
    val pm25FilterEnabled = remember(context, revision) {
        LauncherAppConfigStore.automationPm25FilterEnabled(context)
    }
    val (savedPm25Off, savedPm25On) = remember(context, revision) {
        LauncherAppConfigStore.automationPm25FilterThresholds(context)
    }
    var pm25OffThreshold by remember(context, revision) { mutableIntStateOf(savedPm25Off) }
    var pm25OnThreshold by remember(context, revision) { mutableIntStateOf(savedPm25On) }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(NewSettingsDesign.ContentSectionSpacing),
    ) {
        NewSettingsSectionCard {
            NewSettingsToggleRow(
                label = stringResource(R.string.new_settings_automation_recirc_auto_off_title),
                description = stringResource(R.string.new_settings_automation_recirc_auto_off_desc),
                active = autoOffEnabled,
                onClick = {
                    LauncherAppConfigStore.setAutomationRecircAutoOffEnabled(
                        context,
                        !autoOffEnabled,
                    )
                },
            )
            if (autoOffEnabled) {
                NewSettingsSliderRow(
                    label = stringResource(R.string.new_settings_automation_recirc_auto_off_delay_title),
                    value = sliderSeconds,
                    valueText = stringResource(
                        R.string.new_settings_automation_delay_value,
                        sliderSeconds.roundToInt(),
                    ),
                    valueRange = delayMin.toFloat()..delayMax.toFloat(),
                    steps = delayMax - delayMin - 1,
                    description = stringResource(
                        R.string.new_settings_automation_recirc_auto_off_delay_desc,
                    ),
                    onValueChange = { value ->
                        sliderSeconds = value.roundToInt()
                            .coerceIn(delayMin, delayMax)
                            .toFloat()
                    },
                    onValueChangeFinished = {
                        LauncherAppConfigStore.setAutomationRecircAutoOffDelaySeconds(
                            context,
                            sliderSeconds.roundToInt(),
                        )
                    },
                )
            }
        }
        NewSettingsSectionCard {
            NewSettingsToggleRow(
                label = stringResource(R.string.new_settings_automation_drive_mode_title),
                description = stringResource(R.string.new_settings_automation_drive_mode_desc),
                active = driveModeEnabled,
                onClick = {
                    LauncherAppConfigStore.setAutomationDriveModeSpeedEnabled(
                        context,
                        !driveModeEnabled,
                    )
                },
            )
            if (driveModeEnabled) {
                NewSettingsToggleRow(
                    label = stringResource(
                        R.string.new_settings_automation_drive_mode_only_eco_nor_title,
                    ),
                    description = stringResource(
                        R.string.new_settings_automation_drive_mode_only_eco_nor_desc,
                    ),
                    active = driveModeOnlyEcoNor,
                    onClick = {
                        LauncherAppConfigStore.setAutomationDriveModeOnlyEcoNor(
                            context,
                            !driveModeOnlyEcoNor,
                        )
                    },
                )
                NewSettingsSliderRow(
                    label = stringResource(R.string.new_settings_automation_drive_mode_nor_title),
                    value = norSpeed.toFloat(),
                    valueText = stringResource(
                        R.string.new_settings_automation_speed_value,
                        norSpeed,
                    ),
                    valueRange = AUTOMATION_DRIVE_MODE_NOR_SPEED_MIN_KMH.toFloat()..
                        AUTOMATION_DRIVE_MODE_SPEED_MAX_KMH.toFloat(),
                    steps = AUTOMATION_DRIVE_MODE_SPEED_MAX_KMH -
                        AUTOMATION_DRIVE_MODE_NOR_SPEED_MIN_KMH - 1,
                    description = stringResource(
                        R.string.new_settings_automation_drive_mode_nor_desc,
                    ),
                    onValueChange = { value ->
                        val floor = (ecoSpeed + 1)
                            .coerceAtLeast(AUTOMATION_DRIVE_MODE_NOR_SPEED_MIN_KMH)
                        norSpeed = value.roundToInt()
                            .coerceIn(floor, AUTOMATION_DRIVE_MODE_SPEED_MAX_KMH)
                    },
                    onValueChangeFinished = {
                        LauncherAppConfigStore.setAutomationDriveModeSpeedThresholds(
                            context,
                            ecoSpeed,
                            norSpeed,
                        )
                    },
                )
                NewSettingsSliderRow(
                    label = stringResource(R.string.new_settings_automation_drive_mode_eco_title),
                    value = ecoSpeed.toFloat(),
                    valueText = stringResource(
                        R.string.new_settings_automation_speed_value,
                        ecoSpeed,
                    ),
                    valueRange = AUTOMATION_DRIVE_MODE_ECO_SPEED_MIN_KMH.toFloat()..
                        AUTOMATION_DRIVE_MODE_SPEED_MAX_KMH.toFloat(),
                    steps = AUTOMATION_DRIVE_MODE_SPEED_MAX_KMH -
                        AUTOMATION_DRIVE_MODE_ECO_SPEED_MIN_KMH - 1,
                    description = stringResource(
                        R.string.new_settings_automation_drive_mode_eco_desc,
                    ),
                    onValueChange = { value ->
                        val ceiling = (norSpeed - 1)
                            .coerceAtMost(AUTOMATION_DRIVE_MODE_SPEED_MAX_KMH)
                            .coerceAtLeast(AUTOMATION_DRIVE_MODE_ECO_SPEED_MIN_KMH)
                        ecoSpeed = value.roundToInt()
                            .coerceIn(AUTOMATION_DRIVE_MODE_ECO_SPEED_MIN_KMH, ceiling)
                    },
                    onValueChangeFinished = {
                        LauncherAppConfigStore.setAutomationDriveModeSpeedThresholds(
                            context,
                            ecoSpeed,
                            norSpeed,
                        )
                    },
                )
            }
        }
        NewSettingsSectionCard {
            NewSettingsToggleRow(
                label = stringResource(R.string.new_settings_automation_gas_pedal_title),
                description = stringResource(R.string.new_settings_automation_gas_pedal_desc),
                active = gasPedalEnabled,
                onClick = {
                    LauncherAppConfigStore.setAutomationGasPedalSportEnabled(
                        context,
                        !gasPedalEnabled,
                    )
                },
            )
            if (gasPedalEnabled) {
                NewSettingsToggleRow(
                    label = stringResource(
                        R.string.new_settings_automation_gas_pedal_only_eco_nor_title,
                    ),
                    description = stringResource(
                        R.string.new_settings_automation_gas_pedal_only_eco_nor_desc,
                    ),
                    active = gasPedalOnlyEcoNor,
                    onClick = {
                        LauncherAppConfigStore.setAutomationGasPedalOnlyEcoNor(
                            context,
                            !gasPedalOnlyEcoNor,
                        )
                    },
                )
                NewSettingsSliderRow(
                    label = stringResource(R.string.new_settings_automation_gas_pedal_sport_title),
                    value = sportPercent.toFloat(),
                    valueText = stringResource(
                        R.string.new_settings_automation_percent_value,
                        sportPercent,
                    ),
                    valueRange = AUTOMATION_GAS_PEDAL_THRESHOLD_MIN_PERCENT.toFloat()..
                        AUTOMATION_GAS_PEDAL_THRESHOLD_MAX_PERCENT.toFloat(),
                    steps = AUTOMATION_GAS_PEDAL_THRESHOLD_MAX_PERCENT -
                        AUTOMATION_GAS_PEDAL_THRESHOLD_MIN_PERCENT - 1,
                    description = stringResource(
                        R.string.new_settings_automation_gas_pedal_sport_desc,
                    ),
                    onValueChange = { value ->
                        val floor = (norPercent + 1)
                            .coerceAtLeast(AUTOMATION_GAS_PEDAL_THRESHOLD_MIN_PERCENT)
                        sportPercent = value.roundToInt()
                            .coerceIn(floor, AUTOMATION_GAS_PEDAL_THRESHOLD_MAX_PERCENT)
                    },
                    onValueChangeFinished = {
                        LauncherAppConfigStore.setAutomationGasPedalThresholds(
                            context,
                            sportPercent,
                            norPercent,
                        )
                    },
                )
                NewSettingsSliderRow(
                    label = stringResource(R.string.new_settings_automation_gas_pedal_nor_title),
                    value = norPercent.toFloat(),
                    valueText = stringResource(
                        R.string.new_settings_automation_percent_value,
                        norPercent,
                    ),
                    valueRange = AUTOMATION_GAS_PEDAL_THRESHOLD_MIN_PERCENT.toFloat()..
                        AUTOMATION_GAS_PEDAL_THRESHOLD_MAX_PERCENT.toFloat(),
                    steps = AUTOMATION_GAS_PEDAL_THRESHOLD_MAX_PERCENT -
                        AUTOMATION_GAS_PEDAL_THRESHOLD_MIN_PERCENT - 1,
                    description = stringResource(
                        R.string.new_settings_automation_gas_pedal_nor_desc,
                    ),
                    onValueChange = { value ->
                        val ceiling = (sportPercent - 1)
                            .coerceAtMost(AUTOMATION_GAS_PEDAL_THRESHOLD_MAX_PERCENT)
                            .coerceAtLeast(AUTOMATION_GAS_PEDAL_THRESHOLD_MIN_PERCENT)
                        norPercent = value.roundToInt()
                            .coerceIn(AUTOMATION_GAS_PEDAL_THRESHOLD_MIN_PERCENT, ceiling)
                    },
                    onValueChangeFinished = {
                        LauncherAppConfigStore.setAutomationGasPedalThresholds(
                            context,
                            sportPercent,
                            norPercent,
                        )
                    },
                )
                NewSettingsSliderRow(
                    label = stringResource(R.string.new_settings_automation_gas_pedal_delay_title),
                    value = gasPedalDelaySlider,
                    valueText = stringResource(
                        R.string.new_settings_automation_delay_value,
                        gasPedalDelaySlider.roundToInt(),
                    ),
                    valueRange = AUTOMATION_GAS_PEDAL_NOR_DELAY_MIN_SECONDS.toFloat()..
                        AUTOMATION_GAS_PEDAL_NOR_DELAY_MAX_SECONDS.toFloat(),
                    steps = AUTOMATION_GAS_PEDAL_NOR_DELAY_MAX_SECONDS -
                        AUTOMATION_GAS_PEDAL_NOR_DELAY_MIN_SECONDS - 1,
                    description = stringResource(
                        R.string.new_settings_automation_gas_pedal_delay_desc,
                    ),
                    onValueChange = { value ->
                        gasPedalDelaySlider = value.roundToInt()
                            .coerceIn(
                                AUTOMATION_GAS_PEDAL_NOR_DELAY_MIN_SECONDS,
                                AUTOMATION_GAS_PEDAL_NOR_DELAY_MAX_SECONDS,
                            )
                            .toFloat()
                    },
                    onValueChangeFinished = {
                        LauncherAppConfigStore.setAutomationGasPedalNorDelaySeconds(
                            context,
                            gasPedalDelaySlider.roundToInt(),
                        )
                    },
                )
            }
        }
        NewSettingsSectionCard {
            NewSettingsToggleRow(
                label = stringResource(R.string.new_settings_automation_parking_radar_title),
                description = stringResource(R.string.new_settings_automation_parking_radar_desc),
                active = parkingRadarStopEnabled,
                onClick = {
                    LauncherAppConfigStore.setAutomationParkingRadarStopEnabled(
                        context,
                        !parkingRadarStopEnabled,
                    )
                },
            )
        }
        NewSettingsSectionCard {
            NewSettingsToggleRow(
                label = stringResource(R.string.new_settings_automation_seat_heat_title),
                description = stringResource(R.string.new_settings_automation_seat_heat_desc),
                active = seatHeatStepDownEnabled,
                onClick = {
                    LauncherAppConfigStore.setAutomationSeatHeatStepDownEnabled(
                        context,
                        !seatHeatStepDownEnabled,
                    )
                },
            )
            if (seatHeatStepDownEnabled) {
                NewSettingsSliderRow(
                    label = stringResource(R.string.new_settings_automation_seat_heat_to_2_title),
                    value = seatHeatTo2Slider,
                    valueText = stringResource(
                        R.string.new_settings_automation_minutes_value,
                        seatHeatTo2Slider.roundToInt(),
                    ),
                    valueRange = seatHeatMinMinutes.toFloat()..seatHeatMaxMinutes.toFloat(),
                    steps = seatHeatMaxMinutes - seatHeatMinMinutes - 1,
                    description = stringResource(
                        R.string.new_settings_automation_seat_heat_to_2_desc,
                    ),
                    onValueChange = { value ->
                        seatHeatTo2Slider = value.roundToInt()
                            .coerceIn(seatHeatMinMinutes, seatHeatMaxMinutes)
                            .toFloat()
                    },
                    onValueChangeFinished = {
                        LauncherAppConfigStore.setAutomationSeatHeatStepDownTo2Minutes(
                            context,
                            seatHeatTo2Slider.roundToInt(),
                        )
                    },
                )
                NewSettingsSliderRow(
                    label = stringResource(R.string.new_settings_automation_seat_heat_to_1_title),
                    value = seatHeatTo1Slider,
                    valueText = stringResource(
                        R.string.new_settings_automation_minutes_value,
                        seatHeatTo1Slider.roundToInt(),
                    ),
                    valueRange = seatHeatMinMinutes.toFloat()..seatHeatMaxMinutes.toFloat(),
                    steps = seatHeatMaxMinutes - seatHeatMinMinutes - 1,
                    description = stringResource(
                        R.string.new_settings_automation_seat_heat_to_1_desc,
                    ),
                    onValueChange = { value ->
                        seatHeatTo1Slider = value.roundToInt()
                            .coerceIn(seatHeatMinMinutes, seatHeatMaxMinutes)
                            .toFloat()
                    },
                    onValueChangeFinished = {
                        LauncherAppConfigStore.setAutomationSeatHeatStepDownTo1Minutes(
                            context,
                            seatHeatTo1Slider.roundToInt(),
                        )
                    },
                )
                NewSettingsSliderRow(
                    label = stringResource(R.string.new_settings_automation_seat_heat_to_off_title),
                    value = seatHeatToOffSlider,
                    valueText = stringResource(
                        R.string.new_settings_automation_minutes_value,
                        seatHeatToOffSlider.roundToInt(),
                    ),
                    valueRange = seatHeatMinMinutes.toFloat()..seatHeatMaxMinutes.toFloat(),
                    steps = seatHeatMaxMinutes - seatHeatMinMinutes - 1,
                    description = stringResource(
                        R.string.new_settings_automation_seat_heat_to_off_desc,
                    ),
                    onValueChange = { value ->
                        seatHeatToOffSlider = value.roundToInt()
                            .coerceIn(seatHeatMinMinutes, seatHeatMaxMinutes)
                            .toFloat()
                    },
                    onValueChangeFinished = {
                        LauncherAppConfigStore.setAutomationSeatHeatStepDownToOffMinutes(
                            context,
                            seatHeatToOffSlider.roundToInt(),
                        )
                    },
                )
            }
        }
        NewSettingsSectionCard {
            NewSettingsToggleRow(
                label = stringResource(R.string.new_settings_automation_startup_heat_title),
                description = stringResource(R.string.new_settings_automation_startup_heat_desc),
                active = startupHeatEnabled,
                onClick = {
                    LauncherAppConfigStore.setAutomationStartupHeatEnabled(
                        context,
                        !startupHeatEnabled,
                    )
                },
            )
            if (startupHeatEnabled) {
                NewSettingsToggleRow(
                    label = stringResource(
                        R.string.new_settings_automation_startup_heat_windscreen_title,
                    ),
                    description = stringResource(
                        R.string.new_settings_automation_startup_heat_windscreen_desc,
                    ),
                    active = startupHeatWindscreenEnabled,
                    onClick = {
                        LauncherAppConfigStore.setAutomationStartupHeatWindscreenEnabled(
                            context,
                            !startupHeatWindscreenEnabled,
                        )
                    },
                )
                NewSettingsToggleRow(
                    label = stringResource(
                        R.string.new_settings_automation_startup_heat_windscreen_defrost_title,
                    ),
                    description = stringResource(
                        R.string.new_settings_automation_startup_heat_windscreen_defrost_desc,
                    ),
                    active = startupHeatWindscreenDefrostEnabled,
                    onClick = {
                        LauncherAppConfigStore.setAutomationStartupHeatWindscreenDefrostEnabled(
                            context,
                            !startupHeatWindscreenDefrostEnabled,
                        )
                    },
                )
                NewSettingsToggleRow(
                    label = stringResource(
                        R.string.new_settings_automation_startup_heat_rear_mirrors_title,
                    ),
                    description = stringResource(
                        R.string.new_settings_automation_startup_heat_rear_mirrors_desc,
                    ),
                    active = startupHeatRearMirrorsEnabled,
                    onClick = {
                        LauncherAppConfigStore.setAutomationStartupHeatRearMirrorsEnabled(
                            context,
                            !startupHeatRearMirrorsEnabled,
                        )
                    },
                )
                if (anyStartupGlassEnabled) {
                    NewSettingsSliderRow(
                        label = stringResource(
                            R.string.new_settings_automation_startup_heat_glass_outside_temp_title,
                        ),
                        value = startupHeatGlassOutsideSlider,
                        valueText = stringResource(
                            R.string.new_settings_automation_temp_c_value,
                            startupHeatGlassOutsideSlider.roundToInt(),
                        ),
                        valueRange = AUTOMATION_STARTUP_HEAT_GLASS_TEMP_MIN_C.toFloat()..
                            AUTOMATION_STARTUP_HEAT_GLASS_TEMP_MAX_C.toFloat(),
                        steps = AUTOMATION_STARTUP_HEAT_GLASS_TEMP_MAX_C -
                            AUTOMATION_STARTUP_HEAT_GLASS_TEMP_MIN_C - 1,
                        description = stringResource(
                            R.string.new_settings_automation_startup_heat_glass_outside_temp_desc,
                        ),
                        onValueChange = { value ->
                            startupHeatGlassOutsideSlider = value.roundToInt()
                                .coerceIn(
                                    AUTOMATION_STARTUP_HEAT_GLASS_TEMP_MIN_C,
                                    AUTOMATION_STARTUP_HEAT_GLASS_TEMP_MAX_C,
                                )
                                .toFloat()
                        },
                        onValueChangeFinished = {
                            LauncherAppConfigStore.setAutomationStartupHeatGlassOutsideTempC(
                                context,
                                startupHeatGlassOutsideSlider.roundToInt(),
                            )
                        },
                    )
                }
                NewSettingsToggleRow(
                    label = stringResource(
                        R.string.new_settings_automation_startup_heat_steering_title,
                    ),
                    description = stringResource(
                        R.string.new_settings_automation_startup_heat_steering_desc,
                    ),
                    active = startupHeatSteeringWheelEnabled,
                    onClick = {
                        LauncherAppConfigStore.setAutomationStartupHeatSteeringWheelEnabled(
                            context,
                            !startupHeatSteeringWheelEnabled,
                        )
                    },
                )
                NewSettingsToggleRow(
                    label = stringResource(
                        R.string.new_settings_automation_startup_heat_seat_fl_title,
                    ),
                    description = stringResource(
                        R.string.new_settings_automation_startup_heat_seat_desc,
                    ),
                    active = startupHeatSeatFlEnabled,
                    onClick = {
                        LauncherAppConfigStore.setAutomationStartupHeatSeatFlEnabled(
                            context,
                            !startupHeatSeatFlEnabled,
                        )
                    },
                )
                NewSettingsToggleRow(
                    label = stringResource(
                        R.string.new_settings_automation_startup_heat_seat_fr_title,
                    ),
                    description = stringResource(
                        R.string.new_settings_automation_startup_heat_seat_desc,
                    ),
                    active = startupHeatSeatFrEnabled,
                    onClick = {
                        LauncherAppConfigStore.setAutomationStartupHeatSeatFrEnabled(
                            context,
                            !startupHeatSeatFrEnabled,
                        )
                    },
                )
                NewSettingsToggleRow(
                    label = stringResource(
                        R.string.new_settings_automation_startup_heat_seat_rl_title,
                    ),
                    description = stringResource(
                        R.string.new_settings_automation_startup_heat_seat_desc,
                    ),
                    active = startupHeatSeatRlEnabled,
                    onClick = {
                        LauncherAppConfigStore.setAutomationStartupHeatSeatRlEnabled(
                            context,
                            !startupHeatSeatRlEnabled,
                        )
                    },
                )
                NewSettingsToggleRow(
                    label = stringResource(
                        R.string.new_settings_automation_startup_heat_seat_rr_title,
                    ),
                    description = stringResource(
                        R.string.new_settings_automation_startup_heat_seat_desc,
                    ),
                    active = startupHeatSeatRrEnabled,
                    onClick = {
                        LauncherAppConfigStore.setAutomationStartupHeatSeatRrEnabled(
                            context,
                            !startupHeatSeatRrEnabled,
                        )
                    },
                )
                if (anyStartupSeatGroupEnabled) {
                    NewSettingsSliderRow(
                        label = stringResource(
                            R.string.new_settings_automation_startup_heat_seat_outside_temp_title,
                        ),
                        value = startupHeatSeatOutsideSlider,
                        valueText = stringResource(
                            R.string.new_settings_automation_temp_c_value,
                            startupHeatSeatOutsideSlider.roundToInt(),
                        ),
                        valueRange = AUTOMATION_STARTUP_HEAT_SEAT_TEMP_MIN_C.toFloat()..
                            AUTOMATION_STARTUP_HEAT_SEAT_TEMP_MAX_C.toFloat(),
                        steps = AUTOMATION_STARTUP_HEAT_SEAT_TEMP_MAX_C -
                            AUTOMATION_STARTUP_HEAT_SEAT_TEMP_MIN_C - 1,
                        description = stringResource(
                            R.string.new_settings_automation_startup_heat_seat_outside_temp_desc,
                        ),
                        onValueChange = { value ->
                            startupHeatSeatOutsideSlider = value.roundToInt()
                                .coerceIn(
                                    AUTOMATION_STARTUP_HEAT_SEAT_TEMP_MIN_C,
                                    AUTOMATION_STARTUP_HEAT_SEAT_TEMP_MAX_C,
                                )
                                .toFloat()
                        },
                        onValueChangeFinished = {
                            LauncherAppConfigStore.setAutomationStartupHeatSeatOutsideTempC(
                                context,
                                startupHeatSeatOutsideSlider.roundToInt(),
                            )
                        },
                    )
                    NewSettingsToggleRow(
                        label = stringResource(
                            R.string.new_settings_automation_startup_heat_seat_use_inside_temp_title,
                        ),
                        description = stringResource(
                            R.string.new_settings_automation_startup_heat_seat_use_inside_temp_desc,
                        ),
                        active = startupHeatSeatUseInsideTemp,
                        onClick = {
                            LauncherAppConfigStore.setAutomationStartupHeatSeatUseInsideTemp(
                                context,
                                !startupHeatSeatUseInsideTemp,
                            )
                        },
                    )
                    if (startupHeatSeatUseInsideTemp) {
                        NewSettingsSliderRow(
                            label = stringResource(
                                R.string.new_settings_automation_startup_heat_seat_inside_temp_title,
                            ),
                            value = startupHeatSeatInsideSlider,
                            valueText = stringResource(
                                R.string.new_settings_automation_temp_c_value,
                                startupHeatSeatInsideSlider.roundToInt(),
                            ),
                            valueRange = AUTOMATION_STARTUP_HEAT_SEAT_TEMP_MIN_C.toFloat()..
                                AUTOMATION_STARTUP_HEAT_SEAT_TEMP_MAX_C.toFloat(),
                            steps = AUTOMATION_STARTUP_HEAT_SEAT_TEMP_MAX_C -
                                AUTOMATION_STARTUP_HEAT_SEAT_TEMP_MIN_C - 1,
                            description = stringResource(
                                R.string.new_settings_automation_startup_heat_seat_inside_temp_desc,
                            ),
                            onValueChange = { value ->
                                startupHeatSeatInsideSlider = value.roundToInt()
                                    .coerceIn(
                                        AUTOMATION_STARTUP_HEAT_SEAT_TEMP_MIN_C,
                                        AUTOMATION_STARTUP_HEAT_SEAT_TEMP_MAX_C,
                                    )
                                    .toFloat()
                            },
                            onValueChangeFinished = {
                                LauncherAppConfigStore.setAutomationStartupHeatSeatInsideTempC(
                                    context,
                                    startupHeatSeatInsideSlider.roundToInt(),
                                )
                            },
                        )
                    }
                }
            }
        }
        NewSettingsSectionCard {
            NewSettingsToggleRow(
                label = stringResource(R.string.new_settings_automation_sunshade_on_drive_title),
                description = stringResource(R.string.new_settings_automation_sunshade_on_drive_desc),
                active = sunshadeOpenOnDriveEnabled,
                onClick = {
                    LauncherAppConfigStore.setAutomationSunshadeOpenOnDriveEnabled(
                        context,
                        !sunshadeOpenOnDriveEnabled,
                    )
                },
            )
        }
        NewSettingsSectionCard {
            NewSettingsToggleRow(
                label = stringResource(R.string.new_settings_automation_bright_screen_on_camera_title),
                description = stringResource(R.string.new_settings_automation_bright_screen_on_camera_desc),
                active = brightScreenOnCameraEnabled,
                onClick = {
                    LauncherAppConfigStore.setAutomationBrightScreenOnCameraEnabled(
                        context,
                        !brightScreenOnCameraEnabled,
                    )
                },
            )
        }
        NewSettingsSectionCard {
            NewSettingsToggleRow(
                label = stringResource(R.string.new_settings_automation_pm25_filter_title),
                description = stringResource(R.string.new_settings_automation_pm25_filter_desc),
                active = pm25FilterEnabled,
                onClick = {
                    LauncherAppConfigStore.setAutomationPm25FilterEnabled(
                        context,
                        !pm25FilterEnabled,
                    )
                },
            )
            if (pm25FilterEnabled) {
                NewSettingsSliderRow(
                    label = stringResource(R.string.new_settings_automation_pm25_filter_on_title),
                    value = pm25OnThreshold.toFloat(),
                    valueText = stringResource(
                        R.string.new_settings_automation_pm25_value,
                        pm25OnThreshold,
                    ),
                    valueRange = AUTOMATION_PM25_FILTER_MIN.toFloat()..
                        AUTOMATION_PM25_FILTER_MAX.toFloat(),
                    steps = AUTOMATION_PM25_FILTER_MAX - AUTOMATION_PM25_FILTER_MIN - 1,
                    description = stringResource(R.string.new_settings_automation_pm25_filter_on_desc),
                    onValueChange = { value ->
                        val floor = (pm25OffThreshold + 1)
                            .coerceAtMost(AUTOMATION_PM25_FILTER_MAX)
                        pm25OnThreshold = value.roundToInt()
                            .coerceIn(floor, AUTOMATION_PM25_FILTER_MAX)
                    },
                    onValueChangeFinished = {
                        LauncherAppConfigStore.setAutomationPm25FilterThresholds(
                            context,
                            pm25OffThreshold,
                            pm25OnThreshold,
                        )
                    },
                )
                NewSettingsSliderRow(
                    label = stringResource(R.string.new_settings_automation_pm25_filter_off_title),
                    value = pm25OffThreshold.toFloat(),
                    valueText = stringResource(
                        R.string.new_settings_automation_pm25_value,
                        pm25OffThreshold,
                    ),
                    valueRange = AUTOMATION_PM25_FILTER_MIN.toFloat()..
                        AUTOMATION_PM25_FILTER_MAX.toFloat(),
                    steps = AUTOMATION_PM25_FILTER_MAX - AUTOMATION_PM25_FILTER_MIN - 1,
                    description = stringResource(R.string.new_settings_automation_pm25_filter_off_desc),
                    onValueChange = { value ->
                        val ceiling = (pm25OnThreshold - 1)
                            .coerceAtLeast(AUTOMATION_PM25_FILTER_MIN)
                        pm25OffThreshold = value.roundToInt()
                            .coerceIn(AUTOMATION_PM25_FILTER_MIN, ceiling)
                    },
                    onValueChangeFinished = {
                        LauncherAppConfigStore.setAutomationPm25FilterThresholds(
                            context,
                            pm25OffThreshold,
                            pm25OnThreshold,
                        )
                    },
                )
            }
        }
    }
}
