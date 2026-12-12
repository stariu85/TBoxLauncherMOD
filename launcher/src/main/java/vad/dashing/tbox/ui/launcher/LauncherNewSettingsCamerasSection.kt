package vad.dashing.tbox.ui.launcher

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import vad.dashing.tbox.R
import vad.dashing.tbox.camd.CamdCameraRepository
import vad.dashing.tbox.camd.CamdConnectionStatus
import vad.dashing.tbox.camd.CamdPreset
import vad.dashing.tbox.camd.CamdRecIndicatorState
import vad.dashing.tbox.camd.CamdSocketClient
import vad.dashing.tbox.ui.rememberWrappedOnClick

// --- Tab 1: General ---
internal const val NEW_SETTING_CAMERAS_STATUS = "cameras_status"
internal const val NEW_SETTING_CAMERAS_STOCK_AVM_ON_PARKING = "cameras_stock_avm_on_parking"
internal const val NEW_SETTING_CAMERAS_REVERSE_CAMERAS = "cameras_reverse_cameras"
internal const val NEW_SETTING_CAMERAS_REVERSE_REAR_ONLY = "cameras_reverse_rear_only"
internal const val NEW_SETTING_CAMERAS_PDC_CAMERAS = "cameras_pdc_cameras"
internal const val NEW_SETTING_CAMERAS_AUTO_DISABLE_STOCK_AVM = "cameras_auto_disable_stock_avm"
internal const val NEW_SETTING_CAMERAS_AUTO_AVM_SPEEDS = "cameras_auto_avm_speeds"
internal const val NEW_SETTING_CAMERAS_RECORDER = "cameras_recorder"
internal const val NEW_SETTING_CAMERAS_RECORDER_AUTO_OFF = "cameras_recorder_auto_off"

// --- Tab 2: Side cameras ---
internal const val NEW_SETTING_CAMERAS_STOCK_AVM_MIN_SPEED = "cameras_stock_avm_min_speed"
internal const val NEW_SETTING_CAMERAS_TURN_SIGNAL_CAMERAS = "cameras_turn_signal_cameras"
internal const val NEW_SETTING_CAMERAS_WINDOW_SHAPE = "cameras_window_shape"
internal const val NEW_SETTING_CAMERAS_CORNER_SIZE = "cameras_corner_size"
internal const val NEW_SETTING_CAMERAS_TURN_SIGNAL_LEFT_PRESET = "cameras_turn_signal_left_preset"
internal const val NEW_SETTING_CAMERAS_TURN_SIGNAL_RIGHT_PRESET = "cameras_turn_signal_right_preset"

internal const val NEW_SETTING_CAMERAS_LOW_SPEED_ENABLED = "cameras_low_speed_enabled"
internal const val NEW_SETTING_CAMERAS_LOW_SPEED_THRESHOLD = "cameras_low_speed_threshold"
internal const val NEW_SETTING_CAMERAS_LOW_SPEED_TRIGGER = "cameras_low_speed_trigger"
internal const val NEW_SETTING_CAMERAS_LOW_SPEED_STEER_ANGLES = "cameras_low_speed_steer_angles"
internal const val NEW_SETTING_CAMERAS_LOW_SPEED_WIDTH = "cameras_low_speed_width"
internal const val NEW_SETTING_CAMERAS_LOW_SPEED_LEFT_PRESET = "cameras_low_speed_left_preset"
internal const val NEW_SETTING_CAMERAS_LOW_SPEED_RIGHT_PRESET = "cameras_low_speed_right_preset"

internal const val NEW_SETTING_CAMERAS_WIDGET_LR_LEFT_PRESET = "cameras_widget_lr_left_preset"
internal const val NEW_SETTING_CAMERAS_WIDGET_LR_RIGHT_PRESET = "cameras_widget_lr_right_preset"
internal const val NEW_SETTING_CAMERAS_WIDGET_UD_TOP_PRESET = "cameras_widget_ud_top_preset"
internal const val NEW_SETTING_CAMERAS_WIDGET_UD_BOTTOM_PRESET = "cameras_widget_ud_bottom_preset"
internal const val NEW_SETTING_CAMERAS_RESET_PRESETS = "cameras_reset_presets"

private val CAMERAS_GENERAL_NEW_SETTING_IDS = setOf(
    NEW_SETTING_CAMERAS_STATUS,
    NEW_SETTING_CAMERAS_STOCK_AVM_ON_PARKING,
    NEW_SETTING_CAMERAS_REVERSE_CAMERAS,
    NEW_SETTING_CAMERAS_REVERSE_REAR_ONLY,
    NEW_SETTING_CAMERAS_PDC_CAMERAS,
    NEW_SETTING_CAMERAS_AUTO_DISABLE_STOCK_AVM,
    NEW_SETTING_CAMERAS_AUTO_AVM_SPEEDS,
    NEW_SETTING_CAMERAS_RECORDER,
    NEW_SETTING_CAMERAS_RECORDER_AUTO_OFF,
)

private val CAMERAS_SIDE_NEW_SETTING_IDS = setOf(
    NEW_SETTING_CAMERAS_STOCK_AVM_MIN_SPEED,
    NEW_SETTING_CAMERAS_TURN_SIGNAL_CAMERAS,
    NEW_SETTING_CAMERAS_WINDOW_SHAPE,
    NEW_SETTING_CAMERAS_CORNER_SIZE,
    NEW_SETTING_CAMERAS_TURN_SIGNAL_LEFT_PRESET,
    NEW_SETTING_CAMERAS_TURN_SIGNAL_RIGHT_PRESET,
    NEW_SETTING_CAMERAS_LOW_SPEED_ENABLED,
    NEW_SETTING_CAMERAS_LOW_SPEED_THRESHOLD,
    NEW_SETTING_CAMERAS_LOW_SPEED_TRIGGER,
    NEW_SETTING_CAMERAS_LOW_SPEED_STEER_ANGLES,
    NEW_SETTING_CAMERAS_LOW_SPEED_WIDTH,
    NEW_SETTING_CAMERAS_LOW_SPEED_LEFT_PRESET,
    NEW_SETTING_CAMERAS_LOW_SPEED_RIGHT_PRESET,
    NEW_SETTING_CAMERAS_WIDGET_LR_LEFT_PRESET,
    NEW_SETTING_CAMERAS_WIDGET_LR_RIGHT_PRESET,
    NEW_SETTING_CAMERAS_WIDGET_UD_TOP_PRESET,
    NEW_SETTING_CAMERAS_WIDGET_UD_BOTTOM_PRESET,
    NEW_SETTING_CAMERAS_RESET_PRESETS,
)

private val CAMERAS_NEW_SETTING_IDS = CAMERAS_GENERAL_NEW_SETTING_IDS + CAMERAS_SIDE_NEW_SETTING_IDS

internal fun isCamerasNewSettingId(settingId: String): Boolean =
    settingId in CAMERAS_NEW_SETTING_IDS

private enum class CamdSideCameraWindowShape {
    CIRCLE,
    RECTANGLE,
}

@Composable
private fun EnsureCamdStatusSync() {
    val context = LocalContext.current

    LaunchedEffect(Unit) {
        CamdCameraRepository.refreshStatus(context)
        CamdCameraRepository.startSideCamerasMonitor(context)
    }
}

@Composable
internal fun NewSettingsCamerasGeneralSection() {
    val context = LocalContext.current
    val camdConfigRevision by LauncherAppConfigStore.camdConfigRevisionFlow
        .collectAsStateWithLifecycle()
    val disableStockAvm = remember(context, camdConfigRevision) {
        LauncherAppConfigStore.camdDisableStockAvm(context)
    }
    val autoDisableStockAvm = remember(context, camdConfigRevision) {
        LauncherAppConfigStore.camdAutoDisableStockAvm(context)
    }
    val recorderEnabled = remember(context, camdConfigRevision) {
        LauncherAppConfigStore.camdRecorderEnabled(context)
    }
    val recorderAutoOffBySpeed = remember(context, camdConfigRevision) {
        LauncherAppConfigStore.camdRecorderAutoOffBySpeed(context)
    }
    val status by CamdCameraRepository.status.collectAsStateWithLifecycle()
    val isInstalled = status !is CamdConnectionStatus.NotInstalled

    EnsureCamdStatusSync()

    // 1. Camd service status
    RenderCamerasNewSetting(
        settingId = NEW_SETTING_CAMERAS_STATUS,
        showLocationContext = false,
    )

    // 4 (renamed + inverted), 6, 7, 8, 9 (if 8 or auto-DVR enabled)
    NewSettingsSectionCard(compact = true) {
        RenderStockAvmOnParkingSetting(showLocationContext = false)
        AnimatedVisibility(visible = isInstalled && disableStockAvm) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(NewSettingsDesign.CardRowListSpacing),
            ) {
                RenderCamerasNewSetting(
                    settingId = NEW_SETTING_CAMERAS_REVERSE_CAMERAS,
                    showLocationContext = false,
                )
                RenderCamerasNewSetting(
                    settingId = NEW_SETTING_CAMERAS_REVERSE_REAR_ONLY,
                    showLocationContext = false,
                )
                RenderCamerasNewSetting(
                    settingId = NEW_SETTING_CAMERAS_PDC_CAMERAS,
                    showLocationContext = false,
                )
            }
        }
        RenderCamerasNewSetting(
            settingId = NEW_SETTING_CAMERAS_AUTO_DISABLE_STOCK_AVM,
            showLocationContext = false,
        )
        AnimatedVisibility(visible = autoDisableStockAvm || (recorderEnabled && recorderAutoOffBySpeed)) {
            RenderCamerasNewSetting(
                settingId = NEW_SETTING_CAMERAS_AUTO_AVM_SPEEDS,
                showLocationContext = false,
            )
        }
    }

    // 2, 3. Dashcam (DVR) & auto-off
    NewSettingsSectionCard(compact = true) {
        RenderCamerasNewSetting(
            settingId = NEW_SETTING_CAMERAS_RECORDER,
            showLocationContext = false,
        )
        AnimatedVisibility(visible = recorderEnabled && !autoDisableStockAvm) {
            RenderCamerasNewSetting(
                settingId = NEW_SETTING_CAMERAS_RECORDER_AUTO_OFF,
                showLocationContext = false,
            )
        }
    }
}

@Composable
internal fun NewSettingsCamerasSideSection() {
    val context = LocalContext.current
    val camdConfigRevision by LauncherAppConfigStore.camdConfigRevisionFlow
        .collectAsStateWithLifecycle()
    val turnSignalCameras = remember(context, camdConfigRevision) {
        LauncherAppConfigStore.camdTurnSignalCameras(context)
    }
    val shapeCircle = remember(context, camdConfigRevision) {
        LauncherAppConfigStore.camdSideCamerasShapeCircle(context)
    }
    val rectCorners = remember(context, camdConfigRevision) {
        LauncherAppConfigStore.camdSideCamerasRectCorners(context)
    }
    val lowSpeedSideCameras = remember(context, camdConfigRevision) {
        LauncherAppConfigStore.camdLowSpeedSideCameras(context)
    }
    val status by CamdCameraRepository.status.collectAsStateWithLifecycle()
    val isInstalled = status !is CamdConnectionStatus.NotInstalled

    EnsureCamdStatusSync()

    // 5. Speed threshold for side cameras when OEM AVM is active
    NewSettingsSectionCard(compact = true) {
        RenderCamerasNewSetting(
            settingId = NEW_SETTING_CAMERAS_STOCK_AVM_MIN_SPEED,
            showLocationContext = false,
        )
    }

    // Subsection: Turn signal cameras (10, 11+12, 13, 14, 15)
    NewSettingsSubsectionHeader(
        title = stringResource(R.string.new_settings_cameras_turn_signal_group),
    )

    NewSettingsSectionCard(compact = true) {
        RenderCamerasNewSetting(
            settingId = NEW_SETTING_CAMERAS_TURN_SIGNAL_CAMERAS,
            showLocationContext = false,
        )
        AnimatedVisibility(visible = isInstalled && turnSignalCameras) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(NewSettingsDesign.CardRowListSpacing),
            ) {
                RenderCamerasNewSetting(
                    settingId = NEW_SETTING_CAMERAS_WINDOW_SHAPE,
                    showLocationContext = false,
                )
                AnimatedVisibility(visible = shapeCircle || rectCorners) {
                    RenderCamerasNewSetting(
                        settingId = NEW_SETTING_CAMERAS_CORNER_SIZE,
                        showLocationContext = false,
                    )
                }
                RenderCamerasNewSetting(
                    settingId = NEW_SETTING_CAMERAS_TURN_SIGNAL_LEFT_PRESET,
                    showLocationContext = false,
                )
                RenderCamerasNewSetting(
                    settingId = NEW_SETTING_CAMERAS_TURN_SIGNAL_RIGHT_PRESET,
                    showLocationContext = false,
                )
            }
        }
    }

    // Subsection: Low-speed maneuvering cameras (16, 19, 17, 18, 20, 21, 22)
    NewSettingsSubsectionHeader(
        title = stringResource(R.string.new_settings_cameras_low_speed_group),
    )

    NewSettingsSectionCard(compact = true) {
        RenderCamerasNewSetting(
            settingId = NEW_SETTING_CAMERAS_LOW_SPEED_ENABLED,
            showLocationContext = false,
        )
        AnimatedVisibility(visible = isInstalled && lowSpeedSideCameras) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(NewSettingsDesign.CardRowListSpacing),
            ) {
                RenderCamerasNewSetting(
                    settingId = NEW_SETTING_CAMERAS_LOW_SPEED_THRESHOLD,
                    showLocationContext = false,
                )
                RenderCamerasNewSetting(
                    settingId = NEW_SETTING_CAMERAS_LOW_SPEED_TRIGGER,
                    showLocationContext = false,
                )
                RenderCamerasNewSetting(
                    settingId = NEW_SETTING_CAMERAS_LOW_SPEED_STEER_ANGLES,
                    showLocationContext = false,
                )
                RenderCamerasNewSetting(
                    settingId = NEW_SETTING_CAMERAS_LOW_SPEED_WIDTH,
                    showLocationContext = false,
                )
                RenderCamerasNewSetting(
                    settingId = NEW_SETTING_CAMERAS_LOW_SPEED_LEFT_PRESET,
                    showLocationContext = false,
                )
                RenderCamerasNewSetting(
                    settingId = NEW_SETTING_CAMERAS_LOW_SPEED_RIGHT_PRESET,
                    showLocationContext = false,
                )
            }
        }
    }

    // Subsection: Dock camera button and presets (23, 24, 25, 26, 31)
    NewSettingsSubsectionHeader(
        title = stringResource(R.string.new_settings_cameras_dock_presets_group),
    )

    NewSettingsSectionCard(compact = true) {
        RenderCamerasNewSetting(
            settingId = NEW_SETTING_CAMERAS_WIDGET_LR_LEFT_PRESET,
            showLocationContext = false,
        )
        RenderCamerasNewSetting(
            settingId = NEW_SETTING_CAMERAS_WIDGET_LR_RIGHT_PRESET,
            showLocationContext = false,
        )
        RenderCamerasNewSetting(
            settingId = NEW_SETTING_CAMERAS_WIDGET_UD_TOP_PRESET,
            showLocationContext = false,
        )
        RenderCamerasNewSetting(
            settingId = NEW_SETTING_CAMERAS_WIDGET_UD_BOTTOM_PRESET,
            showLocationContext = false,
        )
        NewSettingsHelperText(
            text = stringResource(R.string.camd_widget_360_info),
            color = NewSettingsDesign.TextSecondaryColor,
        )
        RenderCamerasNewSetting(
            settingId = NEW_SETTING_CAMERAS_RESET_PRESETS,
            showLocationContext = false,
        )
    }
}

@Composable
internal fun RenderCamerasNewSetting(
    settingId: String,
    showLocationContext: Boolean,
) {
    if (showLocationContext) {
        EnsureCamdStatusSync()
    }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val subcategoryRes = if (settingId in CAMERAS_GENERAL_NEW_SETTING_IDS) {
        R.string.new_settings_sub_cameras_general
    } else {
        R.string.new_settings_sub_cameras_side
    }
    val locationPrefix =
        "${stringResource(R.string.new_settings_category_cameras)} • ${stringResource(subcategoryRes)}"

    fun descWithLocation(base: String? = null): String? = when {
        !showLocationContext -> base
        base.isNullOrBlank() -> locationPrefix
        else -> "$locationPrefix\n$base"
    }

    val camdConfigRevision by LauncherAppConfigStore.camdConfigRevisionFlow
        .collectAsStateWithLifecycle()
    val gearboxTypeRevision by LauncherAppConfigStore.gearboxTypeRevisionFlow
        .collectAsStateWithLifecycle()
    val status by CamdCameraRepository.status.collectAsStateWithLifecycle()
    val isInstalled = status !is CamdConnectionStatus.NotInstalled
    val connectedStatus = status as? CamdConnectionStatus.Connected
    val availablePresets = connectedStatus?.presets.orEmpty()
    val defaultPresetLabel = stringResource(R.string.camd_preset_default)

    when (settingId) {
        // 1. Camd service status
        NEW_SETTING_CAMERAS_STATUS -> {
            var isChecking by remember { mutableStateOf(false) }
            var isSosTriggering by remember { mutableStateOf(false) }
            val greenColor = if (LauncherThemeState.darkTheme) {
                Color(0xFF10B981)
            } else {
                Color(0xFF059669)
            }
            val (statusText, statusColor) = when (val s = status) {
                is CamdConnectionStatus.NotInstalled -> {
                    stringResource(R.string.camd_status_not_installed) to NewSettingsDesign.WarningColor
                }
                is CamdConnectionStatus.Connected -> {
                    val detail = if (s.openWindows.isNotEmpty()) {
                        stringResource(R.string.camd_status_windows_detail, s.openWindows.joinToString())
                    } else {
                        ""
                    }
                    val avmDetail = if (s.keepAvm) {
                        stringResource(R.string.camd_status_avm_off)
                    } else {
                        stringResource(R.string.camd_status_avm_on)
                    }
                    val recDetail = when {
                        s.recSos -> stringResource(R.string.camd_status_rec_sos)
                        s.recActive -> stringResource(
                            R.string.camd_status_rec_active,
                            s.recSegSeconds ?: 180,
                        )
                        s.recEnabled -> stringResource(R.string.camd_status_rec_enabled)
                        else -> ""
                    }
                    val presetsDetail = if (s.presets.isNotEmpty()) {
                        stringResource(R.string.camd_status_presets_detail, s.presets.size)
                    } else {
                        ""
                    }
                    "${stringResource(R.string.camd_status_connected)}$detail$avmDetail$recDetail$presetsDetail" to greenColor
                }
                is CamdConnectionStatus.NoConnection -> {
                    stringResource(R.string.camd_status_no_connection, s.errorMessage) to NewSettingsDesign.DangerColor
                }
            }
            val (resolvedFavorite, resolvedToggleFavorite) = rememberResolvedFavoriteProps(
                settingId = settingId,
                isFavoriteOverride = null,
                onToggleFavoriteOverride = null,
            )
            NewSettingsSectionCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    NewSettingsControlTitle(
                        text = stringResource(R.string.camd_status_title),
                        color = NewSettingsDesign.TextPrimaryColor,
                        isFavorite = resolvedFavorite,
                        onToggleFavorite = resolvedToggleFavorite,
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = NewSettingsDesign.ControlLabelEndPadding),
                    )
                    if (isChecking) {
                        CircularProgressIndicator(
                            color = NewSettingsDesign.AccentColor,
                            strokeWidth = 2.dp,
                        )
                    }
                }
                if (showLocationContext) {
                    NewSettingsHelperText(text = locationPrefix)
                }
                Text(
                    text = statusText,
                    color = statusColor,
                    fontSize = NewSettingsDesign.HelperTextSize,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(horizontal = NewSettingsDesign.HelperTextPaddingHorizontal),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(NewSettingsDesign.OptionGroupSpacing),
                ) {
                    NewSettingsActionButton(
                        label = stringResource(
                            if (isChecking) R.string.camd_status_checking
                            else R.string.camd_status_check_button,
                        ),
                        style = NewSettingsButtonStyle.Secondary,
                        enabled = !isChecking,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            scope.launch {
                                isChecking = true
                                try {
                                    CamdSocketClient.wakeUpService(context)
                                    CamdCameraRepository.refreshStatusNow(context)
                                } finally {
                                    isChecking = false
                                }
                            }
                        },
                    )
                    if (connectedStatus != null && (connectedStatus.recActive || connectedStatus.recEnabled)) {
                        NewSettingsActionButton(
                            label = stringResource(
                                if (connectedStatus.recSos) R.string.camd_rec_sos_active_button
                                else R.string.camd_rec_sos_button,
                            ),
                            style = NewSettingsButtonStyle.Danger,
                            enabled = !isSosTriggering && !connectedStatus.recSos,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                scope.launch {
                                    isSosTriggering = true
                                    CamdCameraRepository.triggerRecorderSos(context)
                                    delay(1500L)
                                    isSosTriggering = false
                                }
                            },
                        )
                    }
                }
            }
        }

        // 4. Stock 360 system on parking (renamed & inverted)
        NEW_SETTING_CAMERAS_STOCK_AVM_ON_PARKING -> {
            RenderStockAvmOnParkingSetting(showLocationContext = showLocationContext)
        }

        // 6. Enable cameras on R
        NEW_SETTING_CAMERAS_REVERSE_CAMERAS -> {
            val disableStockAvm = remember(context, camdConfigRevision) {
                LauncherAppConfigStore.camdDisableStockAvm(context)
            }
            val reverseCameras = remember(context, camdConfigRevision) {
                LauncherAppConfigStore.camdReverseCameras(context)
            }
            val enabled = isInstalled && disableStockAvm
            NewSettingsToggleRow(
                label = stringResource(R.string.camd_reverse_cameras_title),
                description = descWithLocation(stringResource(R.string.camd_reverse_cameras_desc)),
                active = reverseCameras,
                enabled = enabled,
                settingId = settingId,
                onClick = if (enabled) {
                    {
                        LauncherAppConfigStore.setCamdReverseCameras(context, !reverseCameras)
                    }
                } else null,
            )
        }

        // 6b. Enable rear camera only on R
        NEW_SETTING_CAMERAS_REVERSE_REAR_ONLY -> {
            val disableStockAvm = remember(context, camdConfigRevision) {
                LauncherAppConfigStore.camdDisableStockAvm(context)
            }
            val reverseRearOnlyCamera = remember(context, camdConfigRevision) {
                LauncherAppConfigStore.camdReverseRearOnlyCamera(context)
            }
            val enabled = isInstalled && disableStockAvm
            NewSettingsToggleRow(
                label = stringResource(R.string.camd_reverse_rear_only_title),
                description = descWithLocation(stringResource(R.string.camd_reverse_rear_only_desc)),
                active = reverseRearOnlyCamera,
                enabled = enabled,
                settingId = settingId,
                onClick = if (enabled) {
                    {
                        LauncherAppConfigStore.setCamdReverseRearOnlyCamera(context, !reverseRearOnlyCamera)
                    }
                } else null,
            )
        }

        // 7. Enable cameras on PDC
        NEW_SETTING_CAMERAS_PDC_CAMERAS -> {
            val disableStockAvm = remember(context, camdConfigRevision) {
                LauncherAppConfigStore.camdDisableStockAvm(context)
            }
            val pdcCameras = remember(context, camdConfigRevision) {
                LauncherAppConfigStore.camdPdcCameras(context)
            }
            val enabled = isInstalled && disableStockAvm
            NewSettingsToggleRow(
                label = stringResource(R.string.camd_pdc_cameras_title),
                description = descWithLocation(stringResource(R.string.camd_pdc_cameras_desc)),
                active = pdcCameras,
                enabled = enabled,
                settingId = settingId,
                onClick = if (enabled) {
                    {
                        LauncherAppConfigStore.setCamdPdcCameras(context, !pdcCameras)
                    }
                } else null,
            )
        }

        // 8. Auto disable stock AVM
        NEW_SETTING_CAMERAS_AUTO_DISABLE_STOCK_AVM -> {
            val autoDisableStockAvm = remember(context, camdConfigRevision) {
                LauncherAppConfigStore.camdAutoDisableStockAvm(context)
            }
            val disableStockAvm = remember(context, camdConfigRevision) {
                LauncherAppConfigStore.camdDisableStockAvm(context)
            }
            val recorderEnabled = remember(context, camdConfigRevision) {
                LauncherAppConfigStore.camdRecorderEnabled(context)
            }
            NewSettingsToggleRow(
                label = stringResource(R.string.camd_auto_disable_stock_avm_title),
                description = descWithLocation(stringResource(R.string.camd_auto_disable_stock_avm_desc)),
                active = autoDisableStockAvm,
                enabled = isInstalled,
                settingId = settingId,
                onClick = if (isInstalled) {
                    {
                        val nextAutoDisable = !autoDisableStockAvm
                        LauncherAppConfigStore.setCamdAutoDisableStockAvm(context, nextAutoDisable)
                        if (!nextAutoDisable && !disableStockAvm && recorderEnabled) {
                            scope.launch {
                                CamdCameraRepository.setRecorderEnabled(context, false)
                            }
                        }
                    }
                } else null,
            )
        }

        // 9. Auto AVM activation / deactivation speeds
        NEW_SETTING_CAMERAS_AUTO_AVM_SPEEDS -> {
            val isManualGearbox = remember(context, gearboxTypeRevision) {
                LauncherAppConfigStore.isManualGearbox(context)
            }
            val autoDisableStockAvm = remember(context, camdConfigRevision) {
                LauncherAppConfigStore.camdAutoDisableStockAvm(context)
            }
            val recorderEnabled = remember(context, camdConfigRevision) {
                LauncherAppConfigStore.camdRecorderEnabled(context)
            }
            val recorderAutoOffBySpeed = remember(context, camdConfigRevision) {
                LauncherAppConfigStore.camdRecorderAutoOffBySpeed(context)
            }
            val autoAvmOnSpeed = remember(context, camdConfigRevision, gearboxTypeRevision) {
                LauncherAppConfigStore.camdAutoAvmOnSpeed(context)
            }
            val autoAvmOffSpeed = remember(context, camdConfigRevision, gearboxTypeRevision) {
                LauncherAppConfigStore.camdAutoAvmOffSpeed(context)
            }
            val isAutoAvmActive = isInstalled &&
                (autoDisableStockAvm || (recorderEnabled && recorderAutoOffBySpeed))
            val minAutoAvmOnSpeed = if (isManualGearbox) 1 else 0
            var autoAvmSpeedRange by remember(autoAvmOnSpeed, autoAvmOffSpeed, minAutoAvmOnSpeed) {
                mutableStateOf(
                    clampAutoAvmSpeedRange(
                        rawStart = autoAvmOnSpeed.toFloat(),
                        rawEnd = autoAvmOffSpeed.toFloat(),
                        currentOn = autoAvmOnSpeed,
                        minOnSpeed = minAutoAvmOnSpeed,
                    ),
                )
            }
            val (resolvedFavorite, resolvedToggleFavorite) = rememberResolvedFavoriteProps(
                settingId = settingId,
                isFavoriteOverride = null,
                onToggleFavoriteOverride = null,
            )
            val onSpeedLabel = if (!isManualGearbox && autoAvmSpeedRange.first == 0) {
                stringResource(R.string.camd_auto_avm_on_speed_reverse_label)
            } else {
                stringResource(R.string.camd_auto_avm_on_speed_label, autoAvmSpeedRange.first)
            }
            val offSpeedLabel = stringResource(
                R.string.camd_auto_avm_off_speed_label,
                autoAvmSpeedRange.second,
            )
            val descText = stringResource(
                if (isManualGearbox) {
                    R.string.camd_auto_avm_speeds_desc_manual
                } else {
                    R.string.camd_auto_avm_speeds_desc
                },
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        horizontal = NewSettingsDesign.ControlRowPaddingHorizontal,
                        vertical = NewSettingsDesign.ControlRowPaddingVertical,
                    ),
                verticalArrangement = Arrangement.spacedBy(NewSettingsDesign.CardRowListSpacing),
            ) {
                NewSettingsControlTitle(
                    text = stringResource(R.string.new_settings_cameras_auto_avm_speeds_title),
                    color = if (isAutoAvmActive) {
                        NewSettingsDesign.TextPrimaryColor
                    } else {
                        NewSettingsDesign.TextMutedColor
                    },
                    isFavorite = resolvedFavorite,
                    onToggleFavorite = resolvedToggleFavorite,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = onSpeedLabel,
                        color = if (isAutoAvmActive) {
                            NewSettingsDesign.AccentColor
                        } else {
                            NewSettingsDesign.TextMutedColor
                        },
                        fontSize = NewSettingsDesign.HelperTextSize,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = offSpeedLabel,
                        color = if (isAutoAvmActive) {
                            NewSettingsDesign.AccentColor
                        } else {
                            NewSettingsDesign.TextMutedColor
                        },
                        fontSize = NewSettingsDesign.HelperTextSize,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                RangeSlider(
                    value = autoAvmSpeedRange.first.toFloat()..autoAvmSpeedRange.second.toFloat(),
                    onValueChange = { range ->
                        autoAvmSpeedRange = clampAutoAvmSpeedRange(
                            rawStart = range.start,
                            rawEnd = range.endInclusive,
                            currentOn = autoAvmSpeedRange.first,
                            minOnSpeed = minAutoAvmOnSpeed,
                        )
                    },
                    onValueChangeFinished = {
                        LauncherAppConfigStore.setCamdAutoAvmSpeeds(
                            context,
                            autoAvmSpeedRange.first,
                            autoAvmSpeedRange.second,
                        )
                    },
                    valueRange = minAutoAvmOnSpeed.toFloat()..30f,
                    steps = if (isManualGearbox) 28 else 29,
                    enabled = isAutoAvmActive,
                    colors = SliderDefaults.colors(
                        thumbColor = NewSettingsDesign.AccentColor,
                        activeTrackColor = NewSettingsDesign.AccentColor,
                        inactiveTrackColor = NewSettingsDesign.TextMutedColor.copy(alpha = 0.35f),
                        disabledThumbColor = NewSettingsDesign.TextMutedColor,
                        disabledActiveTrackColor = NewSettingsDesign.TextMutedColor.copy(alpha = 0.4f),
                        disabledInactiveTrackColor = NewSettingsDesign.TextMutedColor.copy(alpha = 0.2f),
                    ),
                )
                descWithLocation(descText)?.let { text ->
                    Text(
                        text = text,
                        color = NewSettingsDesign.TextMutedColor,
                        fontSize = NewSettingsDesign.HelperTextSize,
                    )
                }
            }
        }

        // 2. Dashcam (DVR) + Open camd button
        NEW_SETTING_CAMERAS_RECORDER -> {
            val disableStockAvm = remember(context, camdConfigRevision) {
                LauncherAppConfigStore.camdDisableStockAvm(context)
            }
            val autoDisableStockAvm = remember(context, camdConfigRevision) {
                LauncherAppConfigStore.camdAutoDisableStockAvm(context)
            }
            val recorderEnabled = remember(context, camdConfigRevision) {
                LauncherAppConfigStore.camdRecorderEnabled(context)
            }
            val recorderAutoOffBySpeed = remember(context, camdConfigRevision) {
                LauncherAppConfigStore.camdRecorderAutoOffBySpeed(context)
            }
            val blockedByStockAvm = !disableStockAvm && !autoDisableStockAvm
            val recorderToggleEnabled = isInstalled && !blockedByStockAvm
            val recState = status.resolveRecIndicatorState()
            val recorderStatusDesc = when {
                blockedByStockAvm ->
                    stringResource(R.string.camd_recorder_blocked_by_stock_avm_desc)
                else -> {
                    val liveStatusText = when {
                        connectedStatus?.recSos == true ->
                            stringResource(R.string.camd_recorder_status_sos_desc)
                        recState == CamdRecIndicatorState.ACTIVE ->
                            stringResource(
                                R.string.camd_recorder_status_active_desc,
                                connectedStatus?.recSegSeconds ?: 180,
                            )
                        recState == CamdRecIndicatorState.STANDBY ->
                            stringResource(R.string.camd_recorder_status_standby_desc)
                        recorderEnabled && (recorderAutoOffBySpeed || autoDisableStockAvm) ->
                            stringResource(R.string.camd_recorder_status_waiting_speed_desc)
                        else -> null
                    }
                    if (autoDisableStockAvm) {
                        val hintText = stringResource(R.string.camd_recorder_auto_avm_hint_desc)
                        if (liveStatusText != null) "$liveStatusText\n$hintText" else hintText
                    } else {
                        liveStatusText ?: stringResource(R.string.camd_recorder_desc)
                    }
                }
            }
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(NewSettingsDesign.CardRowListSpacing),
            ) {
                NewSettingsToggleRow(
                    label = stringResource(R.string.camd_recorder_title),
                    description = descWithLocation(recorderStatusDesc),
                    active = recorderEnabled && !blockedByStockAvm,
                    enabled = recorderToggleEnabled,
                    settingId = settingId,
                    onClick = if (recorderToggleEnabled) {
                        {
                            val next = !recorderEnabled
                            scope.launch {
                                CamdCameraRepository.setRecorderEnabled(context, next)
                            }
                        }
                    } else null,
                )
                Box(
                    modifier = Modifier.padding(
                        horizontal = NewSettingsDesign.ControlRowPaddingHorizontal,
                        vertical = NewSettingsDesign.ControlRowPaddingVertical,
                    ),
                ) {
                    NewSettingsActionButton(
                        label = stringResource(R.string.camd_open_app_button),
                        style = NewSettingsButtonStyle.Secondary,
                        enabled = isInstalled,
                        onClick = {
                            closeVehicleSettingsOverlay(context, restoreHiddenApps = false)
                            launchLauncherApp(context, CamdSocketClient.CAMD_PACKAGE_NAME)
                        },
                    )
                }
            }
        }

        // 3. Automatic dashcam recording
        NEW_SETTING_CAMERAS_RECORDER_AUTO_OFF -> {
            val disableStockAvm = remember(context, camdConfigRevision) {
                LauncherAppConfigStore.camdDisableStockAvm(context)
            }
            val autoDisableStockAvm = remember(context, camdConfigRevision) {
                LauncherAppConfigStore.camdAutoDisableStockAvm(context)
            }
            val recorderAutoOffBySpeed = remember(context, camdConfigRevision) {
                LauncherAppConfigStore.camdRecorderAutoOffBySpeed(context)
            }
            val isManualGearbox = remember(context, gearboxTypeRevision) {
                LauncherAppConfigStore.isManualGearbox(context)
            }
            val autoAvmOnSpeed = remember(context, camdConfigRevision, gearboxTypeRevision) {
                LauncherAppConfigStore.camdAutoAvmOnSpeed(context)
            }
            val blockedByStockAvm = !disableStockAvm && !autoDisableStockAvm
            val canToggleAutoOff = isInstalled && !autoDisableStockAvm && !blockedByStockAvm
            val autoOffDesc = when {
                blockedByStockAvm ->
                    stringResource(R.string.camd_recorder_blocked_by_stock_avm_desc)
                autoDisableStockAvm ->
                    stringResource(R.string.camd_recorder_auto_avm_hint_desc)
                !isManualGearbox && autoAvmOnSpeed == 0 ->
                    stringResource(R.string.camd_recorder_auto_off_reverse_desc)
                else ->
                    stringResource(R.string.camd_recorder_auto_off_speed_desc, autoAvmOnSpeed)
            }
            NewSettingsToggleRow(
                label = stringResource(R.string.camd_recorder_auto_off_title),
                description = descWithLocation(autoOffDesc),
                active = (recorderAutoOffBySpeed || autoDisableStockAvm) && !blockedByStockAvm,
                enabled = canToggleAutoOff,
                settingId = settingId,
                onClick = if (canToggleAutoOff) {
                    {
                        LauncherAppConfigStore.setCamdRecorderAutoOffBySpeed(
                            context,
                            !recorderAutoOffBySpeed,
                        )
                    }
                } else null,
            )
        }

        // 5. Speed below which side cameras do not activate
        NEW_SETTING_CAMERAS_STOCK_AVM_MIN_SPEED -> {
            val disableStockAvm = remember(context, camdConfigRevision) {
                LauncherAppConfigStore.camdDisableStockAvm(context)
            }
            val stockAvmMinSpeed = remember(context, camdConfigRevision) {
                LauncherAppConfigStore.camdStockAvmSideCamerasMinSpeed(context)
            }
            val isStockAvmEnabled = isInstalled && !disableStockAvm
            var stockAvmMinSpeedSlider by remember(stockAvmMinSpeed) {
                mutableFloatStateOf(stockAvmMinSpeed.toFloat())
            }
            NewSettingsSliderRow(
                label = stringResource(R.string.camd_stock_avm_min_speed_title),
                value = stockAvmMinSpeedSlider,
                valueText = "${stockAvmMinSpeedSlider.roundToInt()} ${stringResource(R.string.unit_kmh)}",
                valueRange = 1f..30f,
                steps = 28,
                enabled = isStockAvmEnabled,
                description = descWithLocation(stringResource(R.string.camd_stock_avm_min_speed_desc)),
                settingId = settingId,
                onValueChange = { stockAvmMinSpeedSlider = it },
                onValueChangeFinished = {
                    LauncherAppConfigStore.setCamdStockAvmSideCamerasMinSpeed(
                        context,
                        stockAvmMinSpeedSlider.roundToInt(),
                    )
                },
            )
        }

        // 10. Enable side cameras on turn signals
        NEW_SETTING_CAMERAS_TURN_SIGNAL_CAMERAS -> {
            val turnSignalCameras = remember(context, camdConfigRevision) {
                LauncherAppConfigStore.camdTurnSignalCameras(context)
            }
            NewSettingsToggleRow(
                label = stringResource(R.string.camd_turn_signals_title),
                description = descWithLocation(stringResource(R.string.camd_turn_signals_desc)),
                active = turnSignalCameras,
                enabled = isInstalled,
                settingId = settingId,
                onClick = if (isInstalled) {
                    {
                        LauncherAppConfigStore.setCamdTurnSignalCameras(context, !turnSignalCameras)
                    }
                } else null,
            )
        }

        // 11 + 12. Camera window shape (Circle / Rectangle, tap again to clear)
        NEW_SETTING_CAMERAS_WINDOW_SHAPE -> {
            val shapeCircle = remember(context, camdConfigRevision) {
                LauncherAppConfigStore.camdSideCamerasShapeCircle(context)
            }
            val rectCorners = remember(context, camdConfigRevision) {
                LauncherAppConfigStore.camdSideCamerasRectCorners(context)
            }
            val selectedShape: CamdSideCameraWindowShape? = when {
                shapeCircle -> CamdSideCameraWindowShape.CIRCLE
                rectCorners -> CamdSideCameraWindowShape.RECTANGLE
                else -> null
            }
            val options = listOf(
                NewSettingsOption(
                    value = CamdSideCameraWindowShape.CIRCLE as CamdSideCameraWindowShape?,
                    label = stringResource(R.string.new_settings_cameras_shape_circle),
                    enabled = isInstalled,
                ),
                NewSettingsOption(
                    value = CamdSideCameraWindowShape.RECTANGLE as CamdSideCameraWindowShape?,
                    label = stringResource(R.string.new_settings_cameras_shape_rect),
                    enabled = isInstalled,
                ),
            )
            NewSettingsOptionGroup(
                title = stringResource(R.string.new_settings_cameras_window_shape_title),
                description = descWithLocation(stringResource(R.string.new_settings_cameras_window_shape_desc)),
                options = options,
                selectedValue = selectedShape,
                singleRowSegmented = true,
                settingId = settingId,
                onSelect = { chosen ->
                    when (chosen) {
                        CamdSideCameraWindowShape.CIRCLE -> {
                            LauncherAppConfigStore.setCamdSideCamerasShapeCircle(context, !shapeCircle)
                        }
                        CamdSideCameraWindowShape.RECTANGLE -> {
                            LauncherAppConfigStore.setCamdSideCamerasRectCorners(context, !rectCorners)
                        }
                        null -> Unit
                    }
                },
            )
        }

        // 13. Turn signal window size
        NEW_SETTING_CAMERAS_CORNER_SIZE -> {
            val sizeAdjustment = remember(context, camdConfigRevision) {
                LauncherAppConfigStore.camdSideCamerasSizeAdjustment(context)
            }
            val shapeCircle = remember(context, camdConfigRevision) {
                LauncherAppConfigStore.camdSideCamerasShapeCircle(context)
            }
            val rectCorners = remember(context, camdConfigRevision) {
                LauncherAppConfigStore.camdSideCamerasRectCorners(context)
            }
            var sizeAdjustmentSlider by remember(sizeAdjustment) {
                mutableFloatStateOf(sizeAdjustment.toFloat())
            }
            val displaySize = sizeAdjustmentSlider.roundToInt()
            val formattedPercent = if (displaySize > 0) "+$displaySize%" else "$displaySize%"
            NewSettingsSliderRow(
                label = stringResource(R.string.new_settings_cameras_corner_size_title),
                value = sizeAdjustmentSlider,
                valueText = formattedPercent,
                valueRange = -50f..100f,
                steps = 29,
                enabled = isInstalled && (shapeCircle || rectCorners),
                description = descWithLocation(
                    stringResource(R.string.camd_side_cameras_size_adjustment_desc),
                ),
                settingId = settingId,
                onValueChange = { sizeAdjustmentSlider = it },
                onValueChangeFinished = {
                    LauncherAppConfigStore.setCamdSideCamerasSizeAdjustment(
                        context,
                        sizeAdjustmentSlider.roundToInt(),
                    )
                },
            )
        }

        // 14. Left turn-signal camera preset
        NEW_SETTING_CAMERAS_TURN_SIGNAL_LEFT_PRESET -> {
            val leftPreset = remember(context, camdConfigRevision) {
                LauncherAppConfigStore.camdTurnSignalLeftPreset(context)
            }
            NewSettingsCamdPresetSelectorRow(
                label = stringResource(R.string.camd_turn_signal_preset_left_title),
                currentPreset = leftPreset,
                availablePresets = availablePresets,
                defaultPresetLabel = defaultPresetLabel,
                description = descWithLocation(),
                enabled = isInstalled,
                settingId = settingId,
                onSelectPreset = { preset ->
                    LauncherAppConfigStore.setCamdTurnSignalLeftPreset(context, preset)
                },
            )
        }

        // 15. Right turn-signal camera preset
        NEW_SETTING_CAMERAS_TURN_SIGNAL_RIGHT_PRESET -> {
            val rightPreset = remember(context, camdConfigRevision) {
                LauncherAppConfigStore.camdTurnSignalRightPreset(context)
            }
            NewSettingsCamdPresetSelectorRow(
                label = stringResource(R.string.camd_turn_signal_preset_right_title),
                currentPreset = rightPreset,
                availablePresets = availablePresets,
                defaultPresetLabel = defaultPresetLabel,
                description = descWithLocation(),
                enabled = isInstalled,
                settingId = settingId,
                onSelectPreset = { preset ->
                    LauncherAppConfigStore.setCamdTurnSignalRightPreset(context, preset)
                },
            )
        }

        // 16. Low-speed side cameras when turning
        NEW_SETTING_CAMERAS_LOW_SPEED_ENABLED -> {
            val lowSpeedSideCameras = remember(context, camdConfigRevision) {
                LauncherAppConfigStore.camdLowSpeedSideCameras(context)
            }
            NewSettingsToggleRow(
                label = stringResource(R.string.camd_low_speed_side_cameras_title),
                description = descWithLocation(stringResource(R.string.camd_low_speed_side_cameras_desc)),
                active = lowSpeedSideCameras,
                enabled = isInstalled,
                settingId = settingId,
                onClick = if (isInstalled) {
                    {
                        LauncherAppConfigStore.setCamdLowSpeedSideCameras(
                            context,
                            !lowSpeedSideCameras,
                        )
                    }
                } else null,
            )
        }

        // 19. Low speed threshold
        NEW_SETTING_CAMERAS_LOW_SPEED_THRESHOLD -> {
            val lowSpeedSideCameras = remember(context, camdConfigRevision) {
                LauncherAppConfigStore.camdLowSpeedSideCameras(context)
            }
            val lowSpeedThreshold = remember(context, camdConfigRevision) {
                LauncherAppConfigStore.camdLowSpeedThreshold(context)
            }
            var lowSpeedThresholdSlider by remember(lowSpeedThreshold) {
                mutableFloatStateOf(lowSpeedThreshold.toFloat())
            }
            NewSettingsSliderRow(
                label = stringResource(R.string.camd_low_speed_threshold_title),
                value = lowSpeedThresholdSlider,
                valueText = "${lowSpeedThresholdSlider.roundToInt()} ${stringResource(R.string.unit_kmh)}",
                valueRange = 1f..30f,
                steps = 28,
                enabled = isInstalled && lowSpeedSideCameras,
                description = descWithLocation(stringResource(R.string.camd_low_speed_threshold_desc)),
                settingId = settingId,
                onValueChange = { lowSpeedThresholdSlider = it },
                onValueChangeFinished = {
                    LauncherAppConfigStore.setCamdLowSpeedThreshold(
                        context,
                        lowSpeedThresholdSlider.roundToInt(),
                    )
                },
            )
        }

        // 17. Low-speed trigger condition
        NEW_SETTING_CAMERAS_LOW_SPEED_TRIGGER -> {
            val lowSpeedSideCameras = remember(context, camdConfigRevision) {
                LauncherAppConfigStore.camdLowSpeedSideCameras(context)
            }
            val lowSpeedTrigger = remember(context, camdConfigRevision) {
                LauncherAppConfigStore.camdLowSpeedSideTrigger(context)
            }
            val enabled = isInstalled && lowSpeedSideCameras
            val triggerOptions = listOf(
                NewSettingsOption(
                    value = CAMD_LOW_SPEED_TRIGGER_TURN_SIGNALS,
                    label = stringResource(R.string.camd_low_speed_trigger_turn_signals),
                    enabled = enabled,
                ),
                NewSettingsOption(
                    value = CAMD_LOW_SPEED_TRIGGER_STEERING,
                    label = stringResource(R.string.camd_low_speed_trigger_steering),
                    enabled = enabled,
                ),
                NewSettingsOption(
                    value = CAMD_LOW_SPEED_TRIGGER_BOTH,
                    label = stringResource(R.string.camd_low_speed_trigger_both),
                    enabled = enabled,
                ),
            )
            NewSettingsOptionGroup(
                title = stringResource(R.string.camd_low_speed_trigger_title),
                description = descWithLocation(),
                options = triggerOptions,
                selectedValue = lowSpeedTrigger,
                singleRowSegmented = false,
                settingId = settingId,
                onSelect = { chosen ->
                    LauncherAppConfigStore.setCamdLowSpeedSideTrigger(context, chosen)
                },
            )
        }

        // 18. Steering wheel angles for cameras
        NEW_SETTING_CAMERAS_LOW_SPEED_STEER_ANGLES -> {
            val lowSpeedSideCameras = remember(context, camdConfigRevision) {
                LauncherAppConfigStore.camdLowSpeedSideCameras(context)
            }
            val lowSpeedTrigger = remember(context, camdConfigRevision) {
                LauncherAppConfigStore.camdLowSpeedSideTrigger(context)
            }
            val lowSpeedSteerOffAngle = remember(context, camdConfigRevision) {
                LauncherAppConfigStore.camdLowSpeedSteerOffAngle(context)
            }
            val lowSpeedSteerOnAngle = remember(context, camdConfigRevision) {
                LauncherAppConfigStore.camdLowSpeedSteerOnAngle(context)
            }
            val isSteerTriggerActive = isInstalled && lowSpeedSideCameras &&
                (lowSpeedTrigger == CAMD_LOW_SPEED_TRIGGER_STEERING ||
                    lowSpeedTrigger == CAMD_LOW_SPEED_TRIGGER_BOTH)
            var steerAngleRange by remember(lowSpeedSteerOffAngle, lowSpeedSteerOnAngle) {
                mutableStateOf(lowSpeedSteerOffAngle to lowSpeedSteerOnAngle)
            }
            val (resolvedFavorite, resolvedToggleFavorite) = rememberResolvedFavoriteProps(
                settingId = settingId,
                isFavoriteOverride = null,
                onToggleFavoriteOverride = null,
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        horizontal = NewSettingsDesign.ControlRowPaddingHorizontal,
                        vertical = NewSettingsDesign.ControlRowPaddingVertical,
                    ),
                verticalArrangement = Arrangement.spacedBy(NewSettingsDesign.CardRowListSpacing),
            ) {
                NewSettingsControlTitle(
                    text = stringResource(R.string.camd_low_speed_steer_angles_title),
                    color = if (isSteerTriggerActive) {
                        NewSettingsDesign.TextPrimaryColor
                    } else {
                        NewSettingsDesign.TextMutedColor
                    },
                    isFavorite = resolvedFavorite,
                    onToggleFavorite = resolvedToggleFavorite,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(
                            R.string.camd_low_speed_steer_off_angle_label,
                            steerAngleRange.first,
                        ),
                        color = if (isSteerTriggerActive) {
                            NewSettingsDesign.AccentColor
                        } else {
                            NewSettingsDesign.TextMutedColor
                        },
                        fontSize = NewSettingsDesign.HelperTextSize,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = stringResource(
                            R.string.camd_low_speed_steer_on_angle_label,
                            steerAngleRange.second,
                        ),
                        color = if (isSteerTriggerActive) {
                            NewSettingsDesign.AccentColor
                        } else {
                            NewSettingsDesign.TextMutedColor
                        },
                        fontSize = NewSettingsDesign.HelperTextSize,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                RangeSlider(
                    value = steerAngleRange.first.toFloat()..steerAngleRange.second.toFloat(),
                    onValueChange = { range ->
                        val rawOff = (range.start / 5f).roundToInt() * 5
                        val rawOn = (range.endInclusive / 5f).roundToInt() * 5
                        var newOff = rawOff.coerceIn(5, 85)
                        var newOn = rawOn.coerceIn(10, 90)
                        if (newOn - newOff < 5) {
                            if (newOff != steerAngleRange.first) {
                                newOff = (newOn - 5).coerceAtLeast(5)
                            } else {
                                newOn = (newOff + 5).coerceAtMost(90)
                            }
                        }
                        if (newOn <= newOff) {
                            if (newOff <= 85) newOn = newOff + 5 else newOff = newOn - 5
                        }
                        steerAngleRange = newOff to newOn
                    },
                    onValueChangeFinished = {
                        LauncherAppConfigStore.setCamdLowSpeedSteerAngles(
                            context,
                            steerAngleRange.first,
                            steerAngleRange.second,
                        )
                    },
                    valueRange = 5f..90f,
                    steps = 16,
                    enabled = isSteerTriggerActive,
                    colors = SliderDefaults.colors(
                        thumbColor = NewSettingsDesign.AccentColor,
                        activeTrackColor = NewSettingsDesign.AccentColor,
                        inactiveTrackColor = NewSettingsDesign.TextMutedColor.copy(alpha = 0.35f),
                        disabledThumbColor = NewSettingsDesign.TextMutedColor,
                        disabledActiveTrackColor = NewSettingsDesign.TextMutedColor.copy(alpha = 0.4f),
                        disabledInactiveTrackColor = NewSettingsDesign.TextMutedColor.copy(alpha = 0.2f),
                    ),
                )
                descWithLocation(stringResource(R.string.camd_low_speed_steer_angles_desc))?.let { text ->
                    Text(
                        text = text,
                        color = NewSettingsDesign.TextMutedColor,
                        fontSize = NewSettingsDesign.HelperTextSize,
                    )
                }
            }
        }

        // 20. Low-speed window width percent
        NEW_SETTING_CAMERAS_LOW_SPEED_WIDTH -> {
            val lowSpeedSideCameras = remember(context, camdConfigRevision) {
                LauncherAppConfigStore.camdLowSpeedSideCameras(context)
            }
            val lowSpeedWidthPercent = remember(context, camdConfigRevision) {
                LauncherAppConfigStore.camdLowSpeedSideWidthPercent(context)
            }
            var lowSpeedWidthSlider by remember(lowSpeedWidthPercent) {
                mutableFloatStateOf(lowSpeedWidthPercent.toFloat())
            }
            NewSettingsSliderRow(
                label = stringResource(R.string.camd_low_speed_width_title),
                value = lowSpeedWidthSlider,
                valueText = "${(lowSpeedWidthSlider / 5f).roundToInt() * 5}%",
                valueRange = 10f..50f,
                steps = 7,
                enabled = isInstalled && lowSpeedSideCameras,
                description = descWithLocation(stringResource(R.string.camd_low_speed_width_desc)),
                settingId = settingId,
                onValueChange = { lowSpeedWidthSlider = it },
                onValueChangeFinished = {
                    val rounded5 = (lowSpeedWidthSlider / 5f).roundToInt() * 5
                    LauncherAppConfigStore.setCamdLowSpeedSideWidthPercent(context, rounded5)
                },
            )
        }

        // 21. Left low-speed preset
        NEW_SETTING_CAMERAS_LOW_SPEED_LEFT_PRESET -> {
            val lowSpeedSideCameras = remember(context, camdConfigRevision) {
                LauncherAppConfigStore.camdLowSpeedSideCameras(context)
            }
            val lowSpeedLeftPreset = remember(context, camdConfigRevision) {
                LauncherAppConfigStore.camdLowSpeedLeftPreset(context)
            }
            NewSettingsCamdPresetSelectorRow(
                label = stringResource(R.string.camd_low_speed_preset_left_title),
                currentPreset = lowSpeedLeftPreset,
                availablePresets = availablePresets,
                defaultPresetLabel = defaultPresetLabel,
                description = descWithLocation(),
                enabled = isInstalled && lowSpeedSideCameras,
                settingId = settingId,
                onSelectPreset = { preset ->
                    LauncherAppConfigStore.setCamdLowSpeedLeftPreset(context, preset)
                },
            )
        }

        // 22. Right low-speed preset
        NEW_SETTING_CAMERAS_LOW_SPEED_RIGHT_PRESET -> {
            val lowSpeedSideCameras = remember(context, camdConfigRevision) {
                LauncherAppConfigStore.camdLowSpeedSideCameras(context)
            }
            val lowSpeedRightPreset = remember(context, camdConfigRevision) {
                LauncherAppConfigStore.camdLowSpeedRightPreset(context)
            }
            NewSettingsCamdPresetSelectorRow(
                label = stringResource(R.string.camd_low_speed_preset_right_title),
                currentPreset = lowSpeedRightPreset,
                availablePresets = availablePresets,
                defaultPresetLabel = defaultPresetLabel,
                description = descWithLocation(),
                enabled = isInstalled && lowSpeedSideCameras,
                settingId = settingId,
                onSelectPreset = { preset ->
                    LauncherAppConfigStore.setCamdLowSpeedRightPreset(context, preset)
                },
            )
        }

        // 23. Dock / widget left camera preset
        NEW_SETTING_CAMERAS_WIDGET_LR_LEFT_PRESET -> {
            val widgetLrLeftPreset = remember(context, camdConfigRevision) {
                LauncherAppConfigStore.camdWidgetLrLeftPreset(context)
            }
            NewSettingsCamdPresetSelectorRow(
                label = stringResource(R.string.camd_widget_lr_left_preset_title),
                currentPreset = widgetLrLeftPreset,
                availablePresets = availablePresets,
                defaultPresetLabel = defaultPresetLabel,
                description = descWithLocation(),
                enabled = isInstalled,
                settingId = settingId,
                onSelectPreset = { preset ->
                    LauncherAppConfigStore.setCamdWidgetLrLeftPreset(context, preset)
                },
            )
        }

        // 24. Dock / widget right camera preset
        NEW_SETTING_CAMERAS_WIDGET_LR_RIGHT_PRESET -> {
            val widgetLrRightPreset = remember(context, camdConfigRevision) {
                LauncherAppConfigStore.camdWidgetLrRightPreset(context)
            }
            NewSettingsCamdPresetSelectorRow(
                label = stringResource(R.string.camd_widget_lr_right_preset_title),
                currentPreset = widgetLrRightPreset,
                availablePresets = availablePresets,
                defaultPresetLabel = defaultPresetLabel,
                description = descWithLocation(),
                enabled = isInstalled,
                settingId = settingId,
                onSelectPreset = { preset ->
                    LauncherAppConfigStore.setCamdWidgetLrRightPreset(context, preset)
                },
            )
        }

        // 25. Dock / widget front camera preset
        NEW_SETTING_CAMERAS_WIDGET_UD_TOP_PRESET -> {
            val widgetUdTopPreset = remember(context, camdConfigRevision) {
                LauncherAppConfigStore.camdWidgetUdTopPreset(context)
            }
            NewSettingsCamdPresetSelectorRow(
                label = stringResource(R.string.camd_widget_ud_top_preset_title),
                currentPreset = widgetUdTopPreset,
                availablePresets = availablePresets,
                defaultPresetLabel = defaultPresetLabel,
                description = descWithLocation(),
                enabled = isInstalled,
                settingId = settingId,
                onSelectPreset = { preset ->
                    LauncherAppConfigStore.setCamdWidgetUdTopPreset(context, preset)
                },
            )
        }

        // 26. Dock / widget rear camera preset
        NEW_SETTING_CAMERAS_WIDGET_UD_BOTTOM_PRESET -> {
            val widgetUdBottomPreset = remember(context, camdConfigRevision) {
                LauncherAppConfigStore.camdWidgetUdBottomPreset(context)
            }
            NewSettingsCamdPresetSelectorRow(
                label = stringResource(R.string.camd_widget_ud_bottom_preset_title),
                currentPreset = widgetUdBottomPreset,
                availablePresets = availablePresets,
                defaultPresetLabel = defaultPresetLabel,
                description = descWithLocation(),
                enabled = isInstalled,
                settingId = settingId,
                onSelectPreset = { preset ->
                    LauncherAppConfigStore.setCamdWidgetUdBottomPreset(context, preset)
                },
            )
        }

        // 31. Reset camera presets to defaults
        NEW_SETTING_CAMERAS_RESET_PRESETS -> {
            val resetPresetsToastText = stringResource(R.string.camd_reset_presets_default_toast)
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(NewSettingsDesign.CardRowListSpacing),
            ) {
                if (showLocationContext) {
                    NewSettingsHelperText(text = locationPrefix)
                }
                Box(
                    modifier = Modifier.padding(
                        horizontal = NewSettingsDesign.ControlRowPaddingHorizontal,
                        vertical = NewSettingsDesign.ControlRowPaddingVertical,
                    ),
                ) {
                    NewSettingsActionButton(
                        label = stringResource(R.string.camd_reset_presets_default_btn),
                        style = NewSettingsButtonStyle.Secondary,
                        enabled = isInstalled,
                        settingId = settingId,
                        onClick = {
                            LauncherAppConfigStore.resetCamdCameraPresetsToDefaults(context)
                            Toast.makeText(context, resetPresetsToastText, Toast.LENGTH_SHORT).show()
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun RenderStockAvmOnParkingSetting(
    showLocationContext: Boolean,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val camdConfigRevision by LauncherAppConfigStore.camdConfigRevisionFlow
        .collectAsStateWithLifecycle()
    val disableStockAvm = remember(context, camdConfigRevision) {
        LauncherAppConfigStore.camdDisableStockAvm(context)
    }
    val autoDisableStockAvm = remember(context, camdConfigRevision) {
        LauncherAppConfigStore.camdAutoDisableStockAvm(context)
    }
    val recorderEnabled = remember(context, camdConfigRevision) {
        LauncherAppConfigStore.camdRecorderEnabled(context)
    }
    val recorderAutoOffBySpeed = remember(context, camdConfigRevision) {
        LauncherAppConfigStore.camdRecorderAutoOffBySpeed(context)
    }
    val dvrForcesAvmOff = recorderEnabled && !recorderAutoOffBySpeed && !autoDisableStockAvm
    val status by CamdCameraRepository.status.collectAsStateWithLifecycle()
    val isInstalled = status !is CamdConnectionStatus.NotInstalled
    val canToggleManualAvm = isInstalled && !autoDisableStockAvm && !dvrForcesAvmOff

    val locationPrefix =
        "${stringResource(R.string.new_settings_category_cameras)} • ${stringResource(R.string.new_settings_sub_cameras_general)}"
    val baseDesc = if (dvrForcesAvmOff) {
        "${stringResource(R.string.new_settings_cameras_stock_avm_desc)}\n${stringResource(R.string.new_settings_cameras_stock_avm_blocked_by_dvr_desc)}"
    } else {
        stringResource(R.string.new_settings_cameras_stock_avm_desc)
    }
    val description = if (showLocationContext) "$locationPrefix\n$baseDesc" else baseDesc

    NewSettingsToggleRow(
        label = stringResource(R.string.new_settings_cameras_stock_avm_title),
        description = description,
        active = !disableStockAvm,
        enabled = canToggleManualAvm,
        settingId = NEW_SETTING_CAMERAS_STOCK_AVM_ON_PARKING,
        onClick = if (canToggleManualAvm) {
            {
                val nextDisableStock = !disableStockAvm
                LauncherAppConfigStore.setCamdDisableStockAvm(context, nextDisableStock)
                scope.launch {
                    if (!nextDisableStock && recorderEnabled) {
                        CamdCameraRepository.setRecorderEnabled(context, false)
                    }
                    CamdCameraRepository.setHoldStockAvm(context, nextDisableStock)
                }
            }
        } else null,
    )
}

@Composable
private fun NewSettingsCamdPresetSelectorRow(
    label: String,
    currentPreset: String,
    availablePresets: List<CamdPreset>,
    defaultPresetLabel: String,
    onSelectPreset: (String) -> Unit,
    description: String? = null,
    enabled: Boolean = true,
    settingId: String? = null,
) {
    var showPickerDialog by remember { mutableStateOf(false) }

    val options = remember(availablePresets, currentPreset, defaultPresetLabel) {
        buildList {
            add("" to defaultPresetLabel)
            val seen = HashSet<String>()
            seen.add("")
            availablePresets.forEach { preset ->
                if (seen.add(preset.name)) {
                    add(preset.name to "${preset.name} (#${preset.cameraId})")
                }
            }
            if (currentPreset.isNotBlank() && seen.add(currentPreset)) {
                add(currentPreset to currentPreset)
            }
        }
    }

    val currentLabel = remember(currentPreset, options, defaultPresetLabel) {
        options.firstOrNull { it.first == currentPreset }?.second ?: defaultPresetLabel
    }

    NewSettingsValueRow(
        label = label,
        value = currentLabel,
        description = description,
        accentValue = currentPreset.isNotBlank() && enabled,
        settingId = settingId,
        onClick = if (enabled) {
            { showPickerDialog = true }
        } else null,
    )

    if (showPickerDialog) {
        LauncherDarkAlertDialog(
            onDismissRequest = { showPickerDialog = false },
            title = {
                Text(
                    text = label,
                    color = NewSettingsDesign.TextPrimaryColor,
                    fontSize = NewSettingsDesign.BannerTitleSize,
                    fontWeight = FontWeight.Bold,
                )
            },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(NewSettingsDesign.CardRowListSpacing),
                ) {
                    options.forEach { (presetKey, presetLabel) ->
                        val isSelected = presetKey == currentPreset
                        val wrappedSelectClick = rememberWrappedOnClick {
                            showPickerDialog = false
                            onSelectPreset(presetKey)
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(NewSettingsDesign.ControlRowCornerRadius))
                                .background(
                                    if (isSelected) NewSettingsDesign.SelectedTintColor
                                    else NewSettingsDesign.resolvedSurfaceColor(),
                                )
                                .clickable(onClick = wrappedSelectClick)
                                .padding(
                                    horizontal = NewSettingsDesign.ControlRowPaddingHorizontal,
                                    vertical = NewSettingsDesign.ControlRowPaddingVertical,
                                ),
                        ) {
                            Text(
                                text = presetLabel,
                                color = if (isSelected) {
                                    NewSettingsDesign.AccentColor
                                } else {
                                    NewSettingsDesign.TextPrimaryColor
                                },
                                fontSize = NewSettingsDesign.OptionChipTextSize,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = rememberWrappedOnClick { showPickerDialog = false },
                ) {
                    Text(
                        text = stringResource(R.string.action_close),
                        color = NewSettingsDesign.AccentColor,
                    )
                }
            },
        )
    }
}

internal fun clampAutoAvmSpeedRange(
    rawStart: Float,
    rawEnd: Float,
    currentOn: Int,
    minOnSpeed: Int = 0,
): Pair<Int, Int> {
    val safeMinOn = minOnSpeed.coerceIn(0, 29)
    val safeMinOff = (safeMinOn + 1).coerceAtMost(30)
    var newOn = rawStart.roundToInt().coerceIn(safeMinOn, 29)
    var newOff = rawEnd.roundToInt().coerceIn(safeMinOff, 30)
    if (newOff - newOn < 1) {
        if (newOn != currentOn) {
            newOn = (newOff - 1).coerceAtLeast(safeMinOn)
        } else {
            newOff = (newOn + 1).coerceAtMost(30)
        }
    }
    if (newOff <= newOn) {
        if (newOn < 30) newOff = newOn + 1 else newOn = (newOff - 1).coerceAtLeast(safeMinOn)
    }
    return newOn to newOff
}
