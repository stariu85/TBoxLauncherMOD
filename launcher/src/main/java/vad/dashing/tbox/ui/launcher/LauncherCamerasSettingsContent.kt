package vad.dashing.tbox.ui.launcher

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import vad.dashing.tbox.R
import vad.dashing.tbox.camd.CamdCameraRepository
import vad.dashing.tbox.camd.CamdConnectionStatus
import vad.dashing.tbox.camd.CamdPreset
import vad.dashing.tbox.camd.CamdSocketClient
import vad.dashing.tbox.mbcan.TurnSignalSide

@Composable
fun LauncherCamerasSettingsContent(
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var isChecking by remember { mutableStateOf(false) }

    val camdConfigRevision by LauncherAppConfigStore.camdConfigRevisionFlow.collectAsStateWithLifecycle()
    val gearboxTypeRevision by LauncherAppConfigStore.gearboxTypeRevisionFlow.collectAsStateWithLifecycle()
    val isManualGearbox = remember(context, gearboxTypeRevision) {
        LauncherAppConfigStore.isManualGearbox(context)
    }
    val disableStockAvm = remember(context, camdConfigRevision) {
        LauncherAppConfigStore.camdDisableStockAvm(context)
    }
    val stockAvmMinSpeed = remember(context, camdConfigRevision) {
        LauncherAppConfigStore.camdStockAvmSideCamerasMinSpeed(context)
    }
    val reverseCameras = remember(context, camdConfigRevision) {
        LauncherAppConfigStore.camdReverseCameras(context)
    }
    val pdcCameras = remember(context, camdConfigRevision) {
        LauncherAppConfigStore.camdPdcCameras(context)
    }
    val turnSignalCameras = remember(context, camdConfigRevision) {
        LauncherAppConfigStore.camdTurnSignalCameras(context)
    }
    val shapeCircle = remember(context, camdConfigRevision) {
        LauncherAppConfigStore.camdSideCamerasShapeCircle(context)
    }
    val rectCorners = remember(context, camdConfigRevision) {
        LauncherAppConfigStore.camdSideCamerasRectCorners(context)
    }
    val leftPreset = remember(context, camdConfigRevision) {
        LauncherAppConfigStore.camdTurnSignalLeftPreset(context)
    }
    val rightPreset = remember(context, camdConfigRevision) {
        LauncherAppConfigStore.camdTurnSignalRightPreset(context)
    }
    val sizeAdjustment = remember(context, camdConfigRevision) {
        LauncherAppConfigStore.camdSideCamerasSizeAdjustment(context)
    }
    val autoDisableStockAvm = remember(context, camdConfigRevision) {
        LauncherAppConfigStore.camdAutoDisableStockAvm(context)
    }
    val autoAvmOnSpeed = remember(context, camdConfigRevision, gearboxTypeRevision) {
        LauncherAppConfigStore.camdAutoAvmOnSpeed(context)
    }
    val autoAvmOffSpeed = remember(context, camdConfigRevision, gearboxTypeRevision) {
        LauncherAppConfigStore.camdAutoAvmOffSpeed(context)
    }
    val lowSpeedSideCameras = remember(context, camdConfigRevision) {
        LauncherAppConfigStore.camdLowSpeedSideCameras(context)
    }
    val lowSpeedThreshold = remember(context, camdConfigRevision) {
        LauncherAppConfigStore.camdLowSpeedThreshold(context)
    }
    val lowSpeedTrigger = remember(context, camdConfigRevision) {
        LauncherAppConfigStore.camdLowSpeedSideTrigger(context)
    }
    val lowSpeedWidthPercent = remember(context, camdConfigRevision) {
        LauncherAppConfigStore.camdLowSpeedSideWidthPercent(context)
    }
    val lowSpeedLeftPreset = remember(context, camdConfigRevision) {
        LauncherAppConfigStore.camdLowSpeedLeftPreset(context)
    }
    val lowSpeedRightPreset = remember(context, camdConfigRevision) {
        LauncherAppConfigStore.camdLowSpeedRightPreset(context)
    }
    val lowSpeedSteerOffAngle = remember(context, camdConfigRevision) {
        LauncherAppConfigStore.camdLowSpeedSteerOffAngle(context)
    }
    val lowSpeedSteerOnAngle = remember(context, camdConfigRevision) {
        LauncherAppConfigStore.camdLowSpeedSteerOnAngle(context)
    }
    val widgetLrLeftPreset = remember(context, camdConfigRevision) {
        LauncherAppConfigStore.camdWidgetLrLeftPreset(context)
    }
    val widgetLrRightPreset = remember(context, camdConfigRevision) {
        LauncherAppConfigStore.camdWidgetLrRightPreset(context)
    }
    val widgetUdTopPreset = remember(context, camdConfigRevision) {
        LauncherAppConfigStore.camdWidgetUdTopPreset(context)
    }
    val widgetUdBottomPreset = remember(context, camdConfigRevision) {
        LauncherAppConfigStore.camdWidgetUdBottomPreset(context)
    }
    val recorderEnabled = remember(context, camdConfigRevision) {
        LauncherAppConfigStore.camdRecorderEnabled(context)
    }
    val recorderAutoOffBySpeed = remember(context, camdConfigRevision) {
        LauncherAppConfigStore.camdRecorderAutoOffBySpeed(context)
    }

    val status by CamdCameraRepository.status.collectAsStateWithLifecycle()
    var isTogglingManualAvm by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        CamdCameraRepository.refreshStatus(context)
        CamdCameraRepository.startSideCamerasMonitor(context)
    }

    LaunchedEffect(status, isTogglingManualAvm) {
        if (isTogglingManualAvm) return@LaunchedEffect
        val s = status
        if (s is CamdConnectionStatus.Connected) {
            if (s.keepAvm != disableStockAvm) {
                LauncherAppConfigStore.setCamdDisableStockAvm(context, s.keepAvm)
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Camd Service Status Block
        val statusBg = LauncherColors.CardDarkElevated
        val statusTitle = stringResource(R.string.camd_status_title)

        val (statusText, statusColor) = when (val s = status) {
            is CamdConnectionStatus.NotInstalled -> {
                stringResource(R.string.camd_status_not_installed) to Color(0xFFF59E0B)
            }
            is CamdConnectionStatus.Connected -> {
                val detail = if (s.openWindows.isNotEmpty()) {
                    " (окна: ${s.openWindows.joinToString()})"
                } else {
                    ""
                }
                val avmDetail = if (s.keepAvm) " • Штатная AVM выключена" else " • Штатная AVM активна"
                val recDetail = when {
                    s.recSos -> " • Регистратор: SOS!"
                    s.recActive -> " • Регистратор: запись (${s.recSegSeconds ?: 180}с)"
                    s.recEnabled -> " • Регистратор: включен"
                    else -> ""
                }
                val presetsDetail = if (s.presets.isNotEmpty()) " • Пресетов: ${s.presets.size}" else ""
                "${stringResource(R.string.camd_status_connected)}$detail$avmDetail$recDetail$presetsDetail" to Color(0xFF10B981)
            }
            is CamdConnectionStatus.NoConnection -> {
                stringResource(R.string.camd_status_no_connection, s.errorMessage) to Color(0xFFEF4444)
            }
        }

        var isSosTriggering by remember { mutableStateOf(false) }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(statusBg)
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = statusTitle,
                    color = LauncherColors.TextPrimary,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                )
                if (isChecking) {
                    CircularProgressIndicator(
                        modifier = Modifier.padding(end = 8.dp),
                        color = LauncherColors.AccentCyan,
                        strokeWidth = 2.dp,
                    )
                } else {
                    OutlinedButton(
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
                    ) {
                        Text(
                            text = stringResource(R.string.camd_status_check_button),
                            fontSize = 13.sp,
                            color = LauncherColors.AccentCyan,
                        )
                    }
                }
            }

            Text(
                text = statusText,
                color = statusColor,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
            )

            val connectedStatus = status as? CamdConnectionStatus.Connected
            if (connectedStatus != null && (connectedStatus.recActive || connectedStatus.recEnabled)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                isSosTriggering = true
                                CamdCameraRepository.triggerRecorderSos(context)
                                delay(1500L)
                                isSosTriggering = false
                            }
                        },
                        enabled = !isSosTriggering && !connectedStatus.recSos,
                    ) {
                        Text(
                            text = if (connectedStatus.recSos) "SOS выполняется..." else "REC SOS (Аварийное сохранение)",
                            fontSize = 13.sp,
                            color = Color(0xFFEF4444),
                        )
                    }
                }
            }
        }

        val isInstalled = status !is CamdConnectionStatus.NotInstalled

        // Video Recorder Section
        LauncherSettingsToggleRow(
            label = stringResource(R.string.camd_recorder_title),
            active = recorderEnabled,
            enabled = isInstalled,
            onClick = if (isInstalled) {
                {
                    val next = !recorderEnabled
                    LauncherAppConfigStore.setCamdRecorderEnabled(context, next)
                    scope.launch {
                        CamdCameraRepository.setRecorderEnabled(context, next)
                    }
                }
            } else null,
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.camd_recorder_desc),
                color = if (isInstalled) LauncherColors.TextSecondary else LauncherColors.TextMuted,
                fontSize = 13.sp,
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 8.dp),
            )
            OutlinedButton(
                onClick = {
                    closeVehicleSettingsOverlay(context)
                    launchLauncherApp(context, CamdSocketClient.CAMD_PACKAGE_NAME)
                },
                enabled = isInstalled,
            ) {
                Text(
                    text = stringResource(R.string.camd_open_app_button),
                    fontSize = 13.sp,
                    color = if (isInstalled) LauncherColors.AccentCyan else LauncherColors.TextMuted,
                )
            }
        }

        if (recorderEnabled) {
            Spacer(modifier = Modifier.height(4.dp))

            LauncherSettingsToggleRow(
                label = stringResource(R.string.camd_recorder_auto_off_title),
                active = recorderAutoOffBySpeed,
                enabled = isInstalled,
                onClick = if (isInstalled) {
                    {
                        val next = !recorderAutoOffBySpeed
                        LauncherAppConfigStore.setCamdRecorderAutoOffBySpeed(context, next)
                    }
                } else null,
            )

            Text(
                text = stringResource(R.string.camd_recorder_auto_off_desc),
                color = if (isInstalled) LauncherColors.TextSecondary else LauncherColors.TextMuted,
                fontSize = 13.sp,
                modifier = Modifier.padding(horizontal = 12.dp),
            )
        }

        Spacer(modifier = Modifier.height(6.dp))

        // Option 1: "Выключить штатную систему 360"
        val canToggleManualAvm = isInstalled && !autoDisableStockAvm
        LauncherSettingsToggleRow(
            label = stringResource(R.string.camd_disable_stock_avm_title),
            active = disableStockAvm,
            enabled = canToggleManualAvm,
            onClick = if (canToggleManualAvm) {
                {
                    val next = !disableStockAvm
                    isTogglingManualAvm = true
                    LauncherAppConfigStore.setCamdDisableStockAvm(context, next)
                    scope.launch {
                        try {
                            CamdCameraRepository.setHoldStockAvm(context, next)
                        } finally {
                            isTogglingManualAvm = false
                        }
                    }
                }
            } else null,
        )

        Text(
            text = stringResource(R.string.camd_disable_stock_avm_desc),
            color = if (canToggleManualAvm) LauncherColors.TextSecondary else LauncherColors.TextMuted,
            fontSize = 13.sp,
            modifier = Modifier.padding(horizontal = 12.dp),
        )

        val isStockAvmEnabled = isInstalled && !disableStockAvm
        var stockAvmMinSpeedSlider by remember(stockAvmMinSpeed) { mutableStateOf(stockAvmMinSpeed.toFloat()) }

        Spacer(modifier = Modifier.height(4.dp))

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.camd_stock_avm_min_speed_title),
                    color = if (isStockAvmEnabled) LauncherColors.TextPrimary else LauncherColors.TextMuted,
                    fontSize = 15.sp,
                )
                Text(
                    text = "${stockAvmMinSpeedSlider.roundToInt()} км/ч",
                    color = if (isStockAvmEnabled) LauncherColors.AccentCyan else LauncherColors.TextMuted,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Text(
                text = stringResource(R.string.camd_stock_avm_min_speed_desc),
                color = if (isStockAvmEnabled) LauncherColors.TextSecondary else LauncherColors.TextMuted,
                fontSize = 12.sp,
            )
            Slider(
                value = stockAvmMinSpeedSlider,
                onValueChange = { next ->
                    stockAvmMinSpeedSlider = next
                },
                onValueChangeFinished = {
                    LauncherAppConfigStore.setCamdStockAvmSideCamerasMinSpeed(context, stockAvmMinSpeedSlider.roundToInt())
                },
                valueRange = 1f..30f,
                steps = 28,
                enabled = isStockAvmEnabled,
                colors = SliderDefaults.colors(
                    thumbColor = LauncherColors.AccentCyan,
                    activeTrackColor = LauncherColors.AccentCyan,
                    inactiveTrackColor = LauncherColors.TextMuted,
                    disabledThumbColor = LauncherColors.TextMuted,
                    disabledActiveTrackColor = LauncherColors.TextMuted,
                    disabledInactiveTrackColor = LauncherColors.TextMuted.copy(alpha = 0.3f),
                ),
            )
        }

        if (isInstalled && disableStockAvm) {
            Spacer(modifier = Modifier.height(4.dp))

            LauncherSettingsToggleRow(
                label = stringResource(R.string.camd_reverse_cameras_title),
                active = reverseCameras,
                enabled = true,
                onClick = {
                    val next = !reverseCameras
                    LauncherAppConfigStore.setCamdReverseCameras(context, next)
                },
            )

            Text(
                text = stringResource(R.string.camd_reverse_cameras_desc),
                color = LauncherColors.TextSecondary,
                fontSize = 13.sp,
                modifier = Modifier.padding(horizontal = 12.dp),
            )

            Spacer(modifier = Modifier.height(10.dp))

            LauncherSettingsToggleRow(
                label = stringResource(R.string.camd_pdc_cameras_title),
                active = pdcCameras,
                enabled = true,
                onClick = {
                    val next = !pdcCameras
                    LauncherAppConfigStore.setCamdPdcCameras(context, next)
                },
            )

            Text(
                text = stringResource(R.string.camd_pdc_cameras_desc),
                color = LauncherColors.TextSecondary,
                fontSize = 13.sp,
                modifier = Modifier.padding(horizontal = 12.dp),
            )
        }

        Spacer(modifier = Modifier.height(4.dp))

        // Option 1.1: "Автоматическое выключение штатной AVM"
        LauncherSettingsToggleRow(
            label = stringResource(R.string.camd_auto_disable_stock_avm_title),
            active = autoDisableStockAvm,
            enabled = isInstalled,
            onClick = if (isInstalled) {
                {
                    val next = !autoDisableStockAvm
                    LauncherAppConfigStore.setCamdAutoDisableStockAvm(context, next)
                }
            } else null,
        )

        Text(
            text = stringResource(R.string.camd_auto_disable_stock_avm_desc),
            color = if (isInstalled) LauncherColors.TextSecondary else LauncherColors.TextMuted,
            fontSize = 13.sp,
            modifier = Modifier.padding(horizontal = 12.dp),
        )

        // Dual-thumb scale for auto AVM speed thresholds (activation & deactivation)
        val isAutoAvmActive = isInstalled && autoDisableStockAvm
        val minAutoAvmOnSpeed = if (isManualGearbox) 1 else 0
        var autoAvmSpeedRange by remember(autoAvmOnSpeed, autoAvmOffSpeed, minAutoAvmOnSpeed) {
            mutableStateOf(
                clampAutoAvmSpeedRange(
                    rawStart = autoAvmOnSpeed.toFloat(),
                    rawEnd = autoAvmOffSpeed.toFloat(),
                    currentOn = autoAvmOnSpeed,
                    minOnSpeed = minAutoAvmOnSpeed,
                )
            )
        }
        Spacer(modifier = Modifier.height(2.dp))

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val onSpeedLabel = if (!isManualGearbox && autoAvmSpeedRange.first == 0) {
                    stringResource(R.string.camd_auto_avm_on_speed_reverse_label)
                } else {
                    stringResource(R.string.camd_auto_avm_on_speed_label, autoAvmSpeedRange.first)
                }
                Text(
                    text = onSpeedLabel,
                    color = if (isAutoAvmActive) LauncherColors.AccentCyan else LauncherColors.TextMuted,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = stringResource(R.string.camd_auto_avm_off_speed_label, autoAvmSpeedRange.second),
                    color = if (isAutoAvmActive) LauncherColors.AccentCyan else LauncherColors.TextMuted,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Text(
                text = stringResource(
                    if (isManualGearbox) {
                        R.string.camd_auto_avm_speeds_desc_manual
                    } else {
                        R.string.camd_auto_avm_speeds_desc
                    }
                ),
                color = if (isAutoAvmActive) LauncherColors.TextSecondary else LauncherColors.TextMuted,
                fontSize = 12.sp,
            )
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
                    LauncherAppConfigStore.setCamdAutoAvmSpeeds(context, autoAvmSpeedRange.first, autoAvmSpeedRange.second)
                },
                valueRange = minAutoAvmOnSpeed.toFloat()..30f,
                steps = if (isManualGearbox) 28 else 29,
                enabled = isAutoAvmActive,
                colors = SliderDefaults.colors(
                    thumbColor = LauncherColors.AccentCyan,
                    activeTrackColor = LauncherColors.AccentCyan,
                    inactiveTrackColor = LauncherColors.TextMuted,
                    disabledThumbColor = LauncherColors.TextMuted,
                    disabledActiveTrackColor = LauncherColors.TextMuted.copy(alpha = 0.4f),
                    disabledInactiveTrackColor = LauncherColors.TextMuted.copy(alpha = 0.2f),
                ),
            )
        }

        Spacer(modifier = Modifier.height(4.dp))

        // Option 2: "Включение боковых камер по поворотникам"
        val canEnableTurnSignals = isInstalled
        LauncherSettingsToggleRow(
            label = stringResource(R.string.camd_turn_signals_title),
            active = turnSignalCameras,
            enabled = canEnableTurnSignals,
            onClick = if (canEnableTurnSignals) {
                {
                    val next = !turnSignalCameras
                    LauncherAppConfigStore.setCamdTurnSignalCameras(context, next)
                }
            } else null,
        )

        Text(
            text = stringResource(R.string.camd_turn_signals_desc),
            color = if (canEnableTurnSignals) LauncherColors.TextSecondary else LauncherColors.TextMuted,
            fontSize = 13.sp,
            modifier = Modifier.padding(horizontal = 12.dp),
        )

        // Sub-options for turn signal side cameras (shape & presets)
        if (canEnableTurnSignals && turnSignalCameras) {
            Spacer(modifier = Modifier.height(4.dp))

            // Option 2.1: Circular shape for side cameras (shape=circle)
            LauncherSettingsToggleRow(
                label = stringResource(R.string.camd_side_cameras_shape_circle_title),
                active = shapeCircle,
                enabled = true,
                onClick = {
                    val next = !shapeCircle
                    LauncherAppConfigStore.setCamdSideCamerasShapeCircle(context, next)
                },
            )

            Text(
                text = stringResource(R.string.camd_side_cameras_shape_circle_desc),
                color = LauncherColors.TextSecondary,
                fontSize = 13.sp,
                modifier = Modifier.padding(horizontal = 12.dp),
            )

            Spacer(modifier = Modifier.height(4.dp))

            // Option 2.2: Rectangular video in corners (3x4, 4 - width)
            LauncherSettingsToggleRow(
                label = stringResource(R.string.camd_side_cameras_rect_corners_title),
                active = rectCorners,
                enabled = true,
                onClick = {
                    val next = !rectCorners
                    LauncherAppConfigStore.setCamdSideCamerasRectCorners(context, next)
                },
            )

            Text(
                text = stringResource(R.string.camd_side_cameras_rect_corners_desc),
                color = LauncherColors.TextSecondary,
                fontSize = 13.sp,
                modifier = Modifier.padding(horizontal = 12.dp),
            )

            if (shapeCircle || rectCorners) {
                Spacer(modifier = Modifier.height(4.dp))
                var sizeAdjustmentSlider by remember(sizeAdjustment) { mutableStateOf(sizeAdjustment.toFloat()) }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.camd_side_cameras_size_adjustment_title),
                            color = LauncherColors.TextPrimary,
                            fontSize = 15.sp,
                        )
                        val displaySize = sizeAdjustmentSlider.roundToInt()
                        val formattedPercent = if (displaySize > 0) "+$displaySize%" else "$displaySize%"
                        Text(
                            text = formattedPercent,
                            color = LauncherColors.AccentCyan,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    Text(
                        text = stringResource(R.string.camd_side_cameras_size_adjustment_desc),
                        color = LauncherColors.TextMuted,
                        fontSize = 12.sp,
                    )
                    Slider(
                        value = sizeAdjustmentSlider,
                        onValueChange = { next ->
                            sizeAdjustmentSlider = next
                        },
                        onValueChangeFinished = {
                            LauncherAppConfigStore.setCamdSideCamerasSizeAdjustment(context, sizeAdjustmentSlider.roundToInt())
                        },
                        valueRange = -50f..100f,
                        steps = 29,
                        colors = SliderDefaults.colors(
                            thumbColor = LauncherColors.AccentCyan,
                            activeTrackColor = LauncherColors.AccentCyan,
                            inactiveTrackColor = LauncherColors.TextMuted,
                        ),
                    )
                }
            }

            // Option 2.3: Preset selection for Left Camera & Right Camera (all broadcast presets)
            val connectedStatus = status as? CamdConnectionStatus.Connected
            val availablePresets = connectedStatus?.presets.orEmpty()
            val defaultPresetLabel = stringResource(R.string.camd_preset_default)

            CamdPresetSelectorRow(
                label = stringResource(R.string.camd_turn_signal_preset_left_title),
                currentPreset = leftPreset,
                availablePresets = availablePresets,
                defaultPresetLabel = defaultPresetLabel,
                onSelectPreset = { preset ->
                    LauncherAppConfigStore.setCamdTurnSignalLeftPreset(context, preset)
                },
            )

            CamdPresetSelectorRow(
                label = stringResource(R.string.camd_turn_signal_preset_right_title),
                currentPreset = rightPreset,
                availablePresets = availablePresets,
                defaultPresetLabel = defaultPresetLabel,
                onSelectPreset = { preset ->
                    LauncherAppConfigStore.setCamdTurnSignalRightPreset(context, preset)
                },
            )
        }

        Spacer(modifier = Modifier.height(4.dp))

        // Option 3: "Боковые камеры на малой скорости при поворотах"
        LauncherSettingsToggleRow(
            label = stringResource(R.string.camd_low_speed_side_cameras_title),
            active = lowSpeedSideCameras,
            enabled = isInstalled,
            onClick = if (isInstalled) {
                {
                    val next = !lowSpeedSideCameras
                    LauncherAppConfigStore.setCamdLowSpeedSideCameras(context, next)
                }
            } else null,
        )

        Text(
            text = stringResource(R.string.camd_low_speed_side_cameras_desc),
            color = if (isInstalled) LauncherColors.TextSecondary else LauncherColors.TextMuted,
            fontSize = 13.sp,
            modifier = Modifier.padding(horizontal = 12.dp),
        )

        if (isInstalled && lowSpeedSideCameras) {
            Spacer(modifier = Modifier.height(4.dp))

            // Sub-option 3.1: Trigger condition (turn signals, steering 30 deg, both)
            val triggerOptions = listOf(
                CAMD_LOW_SPEED_TRIGGER_TURN_SIGNALS to stringResource(R.string.camd_low_speed_trigger_turn_signals),
                CAMD_LOW_SPEED_TRIGGER_STEERING to stringResource(R.string.camd_low_speed_trigger_steering),
                CAMD_LOW_SPEED_TRIGGER_BOTH to stringResource(R.string.camd_low_speed_trigger_both),
            )
            val currentTriggerLabel = triggerOptions.firstOrNull { it.first == lowSpeedTrigger }?.second
                ?: stringResource(R.string.camd_low_speed_trigger_both)

            LauncherSettingsValueRow(
                label = stringResource(R.string.camd_low_speed_trigger_title),
                value = currentTriggerLabel,
                onClick = {
                    val currentIdx = triggerOptions.indexOfFirst { it.first == lowSpeedTrigger }.takeIf { it >= 0 } ?: 0
                    val nextIdx = (currentIdx + 1) % triggerOptions.size
                    LauncherAppConfigStore.setCamdLowSpeedSideTrigger(context, triggerOptions[nextIdx].first)
                },
            )

            // Steering wheel activation/deactivation angle dual-thumb slider
            val isSteerTriggerActive = isInstalled && lowSpeedSideCameras &&
                (lowSpeedTrigger == CAMD_LOW_SPEED_TRIGGER_STEERING || lowSpeedTrigger == CAMD_LOW_SPEED_TRIGGER_BOTH)
            var steerAngleRange by remember(lowSpeedSteerOffAngle, lowSpeedSteerOnAngle) {
                mutableStateOf(lowSpeedSteerOffAngle to lowSpeedSteerOnAngle)
            }

            Spacer(modifier = Modifier.height(2.dp))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.camd_low_speed_steer_off_angle_label, steerAngleRange.first),
                        color = if (isSteerTriggerActive) LauncherColors.AccentCyan else LauncherColors.TextMuted,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = stringResource(R.string.camd_low_speed_steer_on_angle_label, steerAngleRange.second),
                        color = if (isSteerTriggerActive) LauncherColors.AccentCyan else LauncherColors.TextMuted,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Text(
                    text = stringResource(R.string.camd_low_speed_steer_angles_desc),
                    color = if (isSteerTriggerActive) LauncherColors.TextSecondary else LauncherColors.TextMuted,
                    fontSize = 12.sp,
                )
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
                        LauncherAppConfigStore.setCamdLowSpeedSteerAngles(context, steerAngleRange.first, steerAngleRange.second)
                    },
                    valueRange = 5f..90f,
                    steps = 16,
                    enabled = isSteerTriggerActive,
                    colors = SliderDefaults.colors(
                        thumbColor = LauncherColors.AccentCyan,
                        activeTrackColor = LauncherColors.AccentCyan,
                        inactiveTrackColor = LauncherColors.TextMuted,
                        disabledThumbColor = LauncherColors.TextMuted,
                        disabledActiveTrackColor = LauncherColors.TextMuted.copy(alpha = 0.4f),
                        disabledInactiveTrackColor = LauncherColors.TextMuted.copy(alpha = 0.2f),
                    ),
                )
            }

            Spacer(modifier = Modifier.height(4.dp))

            // Sub-option 3.2: Speed threshold slider (1..30 km/h)
            var lowSpeedThresholdSlider by remember(lowSpeedThreshold) { mutableStateOf(lowSpeedThreshold.toFloat()) }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.camd_low_speed_threshold_title),
                        color = LauncherColors.TextPrimary,
                        fontSize = 15.sp,
                    )
                    Text(
                        text = "${lowSpeedThresholdSlider.roundToInt()} км/ч",
                        color = LauncherColors.AccentCyan,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Text(
                    text = stringResource(R.string.camd_low_speed_threshold_desc),
                    color = LauncherColors.TextMuted,
                    fontSize = 12.sp,
                )
                Slider(
                    value = lowSpeedThresholdSlider,
                    onValueChange = { next ->
                        lowSpeedThresholdSlider = next
                    },
                    onValueChangeFinished = {
                        LauncherAppConfigStore.setCamdLowSpeedThreshold(context, lowSpeedThresholdSlider.roundToInt())
                    },
                    valueRange = 1f..30f,
                    steps = 28,
                    colors = SliderDefaults.colors(
                        thumbColor = LauncherColors.AccentCyan,
                        activeTrackColor = LauncherColors.AccentCyan,
                        inactiveTrackColor = LauncherColors.TextMuted,
                    ),
                )
            }

            Spacer(modifier = Modifier.height(4.dp))

            // Sub-option 3.3: Width adjustment slider (10%..50%, step 5%)
            var lowSpeedWidthSlider by remember(lowSpeedWidthPercent) { mutableStateOf(lowSpeedWidthPercent.toFloat()) }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.camd_low_speed_width_title),
                        color = LauncherColors.TextPrimary,
                        fontSize = 15.sp,
                    )
                    Text(
                        text = "${(lowSpeedWidthSlider / 5f).roundToInt() * 5}%",
                        color = LauncherColors.AccentCyan,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Text(
                    text = stringResource(R.string.camd_low_speed_width_desc),
                    color = LauncherColors.TextMuted,
                    fontSize = 12.sp,
                )
                Slider(
                    value = lowSpeedWidthSlider,
                    onValueChange = { next ->
                        lowSpeedWidthSlider = next
                    },
                    onValueChangeFinished = {
                        val rounded5 = (lowSpeedWidthSlider / 5f).roundToInt() * 5
                        LauncherAppConfigStore.setCamdLowSpeedSideWidthPercent(context, rounded5)
                    },
                    valueRange = 10f..50f,
                    steps = 7,
                    colors = SliderDefaults.colors(
                        thumbColor = LauncherColors.AccentCyan,
                        activeTrackColor = LauncherColors.AccentCyan,
                        inactiveTrackColor = LauncherColors.TextMuted,
                    ),
                )
            }

            // Sub-option 3.4: Preset selection for Left and Right low-speed cameras
            val connectedStatus = status as? CamdConnectionStatus.Connected
            val availablePresets = connectedStatus?.presets.orEmpty()
            val defaultPresetLabel = stringResource(R.string.camd_preset_default)

            CamdPresetSelectorRow(
                label = stringResource(R.string.camd_low_speed_preset_left_title),
                currentPreset = lowSpeedLeftPreset,
                availablePresets = availablePresets,
                defaultPresetLabel = defaultPresetLabel,
                onSelectPreset = { preset ->
                    LauncherAppConfigStore.setCamdLowSpeedLeftPreset(context, preset)
                },
            )

            CamdPresetSelectorRow(
                label = stringResource(R.string.camd_low_speed_preset_right_title),
                currentPreset = lowSpeedRightPreset,
                availablePresets = availablePresets,
                defaultPresetLabel = defaultPresetLabel,
                onSelectPreset = { preset ->
                    LauncherAppConfigStore.setCamdLowSpeedRightPreset(context, preset)
                },
            )
        }

        if (isInstalled) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.camd_widget_title),
                color = LauncherColors.TextSecondary,
                fontSize = 13.sp,
                modifier = Modifier.padding(horizontal = 12.dp),
            )
            Spacer(modifier = Modifier.height(4.dp))

            val connectedStatus = status as? CamdConnectionStatus.Connected
            val availablePresets = connectedStatus?.presets.orEmpty()
            val defaultPresetLabel = stringResource(R.string.camd_preset_default)

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(LauncherColors.CardDarkElevated)
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                // Section: Кнопка «Право / Лево»
                Text(
                    text = stringResource(R.string.camd_widget_lr_section_title),
                    color = LauncherColors.AccentCyan,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                )

                CamdPresetSelectorRow(
                    label = stringResource(R.string.camd_widget_lr_left_preset_title),
                    currentPreset = widgetLrLeftPreset,
                    availablePresets = availablePresets,
                    defaultPresetLabel = defaultPresetLabel,
                    onSelectPreset = { preset ->
                        LauncherAppConfigStore.setCamdWidgetLrLeftPreset(context, preset)
                    },
                )

                CamdPresetSelectorRow(
                    label = stringResource(R.string.camd_widget_lr_right_preset_title),
                    currentPreset = widgetLrRightPreset,
                    availablePresets = availablePresets,
                    defaultPresetLabel = defaultPresetLabel,
                    onSelectPreset = { preset ->
                        LauncherAppConfigStore.setCamdWidgetLrRightPreset(context, preset)
                    },
                )

                Spacer(modifier = Modifier.height(4.dp))

                // Section: Кнопка «Верх / Низ»
                Text(
                    text = stringResource(R.string.camd_widget_ud_section_title),
                    color = LauncherColors.AccentCyan,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                )

                CamdPresetSelectorRow(
                    label = stringResource(R.string.camd_widget_ud_top_preset_title),
                    currentPreset = widgetUdTopPreset,
                    availablePresets = availablePresets,
                    defaultPresetLabel = defaultPresetLabel,
                    onSelectPreset = { preset ->
                        LauncherAppConfigStore.setCamdWidgetUdTopPreset(context, preset)
                    },
                )

                CamdPresetSelectorRow(
                    label = stringResource(R.string.camd_widget_ud_bottom_preset_title),
                    currentPreset = widgetUdBottomPreset,
                    availablePresets = availablePresets,
                    defaultPresetLabel = defaultPresetLabel,
                    onSelectPreset = { preset ->
                        LauncherAppConfigStore.setCamdWidgetUdBottomPreset(context, preset)
                    },
                )

                Spacer(modifier = Modifier.height(2.dp))

                Text(
                    text = stringResource(R.string.camd_widget_360_info),
                    color = LauncherColors.TextSecondary,
                    fontSize = 12.sp,
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        // Test action buttons
        val activeCamera by CamdCameraRepository.activeTurnSignalCamera.collectAsStateWithLifecycle()
        val activeSide by CamdCameraRepository.activeTurnSignalSideFlow.collectAsStateWithLifecycle()

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OutlinedButton(
                modifier = Modifier.weight(1f),
                onClick = {
                    CamdCameraRepository.toggleDesktopCameras(context)
                },
                enabled = isInstalled,
            ) {
                Text(
                    text = stringResource(R.string.camd_test_desktop_cameras_btn),
                    fontSize = 13.sp,
                    color = if (isInstalled) LauncherColors.AccentCyan else LauncherColors.TextMuted,
                )
            }
            OutlinedButton(
                modifier = Modifier.weight(1f),
                onClick = {
                    scope.launch {
                        CamdCameraRepository.closeAll(context)
                    }
                },
                enabled = isInstalled,
            ) {
                Text(
                    text = stringResource(R.string.camd_close_all_cameras_btn),
                    fontSize = 13.sp,
                    color = if (isInstalled) LauncherColors.TextPrimary else LauncherColors.TextMuted,
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val isLeftActive = activeSide == TurnSignalSide.Left || activeCamera == CamdCameraRepository.CAMERA_ID_LEFT
            OutlinedButton(
                modifier = Modifier.weight(1f),
                onClick = {
                    CamdCameraRepository.testSideCamera(context, CamdCameraRepository.CAMERA_ID_LEFT)
                },
                enabled = isInstalled,
            ) {
                Text(
                    text = stringResource(R.string.camd_test_side_left_btn),
                    fontSize = 13.sp,
                    color = if (isLeftActive) Color(0xFF10B981) else if (isInstalled) LauncherColors.AccentCyan else LauncherColors.TextMuted,
                )
            }

            val isRightActive = activeSide == TurnSignalSide.Right || activeCamera == CamdCameraRepository.CAMERA_ID_RIGHT
            OutlinedButton(
                modifier = Modifier.weight(1f),
                onClick = {
                    CamdCameraRepository.testSideCamera(context, CamdCameraRepository.CAMERA_ID_RIGHT)
                },
                enabled = isInstalled,
            ) {
                Text(
                    text = stringResource(R.string.camd_test_side_right_btn),
                    fontSize = 13.sp,
                    color = if (isRightActive) Color(0xFF10B981) else if (isInstalled) LauncherColors.AccentCyan else LauncherColors.TextMuted,
                )
            }
        }

        Spacer(modifier = Modifier.height(4.dp))

        val resetPresetsToastText = stringResource(R.string.camd_reset_presets_default_toast)
        OutlinedButton(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            onClick = {
                LauncherAppConfigStore.resetCamdCameraPresetsToDefaults(context)
                Toast.makeText(context, resetPresetsToastText, Toast.LENGTH_SHORT).show()
            },
            enabled = isInstalled,
        ) {
            Text(
                text = stringResource(R.string.camd_reset_presets_default_btn),
                fontSize = 13.sp,
                color = if (isInstalled) LauncherColors.AccentCyan else LauncherColors.TextMuted,
            )
        }
    }
}

@Composable
private fun CamdPresetSelectorRow(
    label: String,
    currentPreset: String,
    availablePresets: List<CamdPreset>,
    defaultPresetLabel: String,
    onSelectPreset: (String) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }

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

    Box(modifier = Modifier.fillMaxWidth()) {
        LauncherSettingsValueRow(
            label = label,
            value = currentLabel,
            onClick = { expanded = true },
        )
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier
                .background(LauncherColors.CardDark)
                .heightIn(max = 380.dp),
        ) {
            options.forEach { (presetKey, presetLabel) ->
                val isSelected = presetKey == currentPreset
                DropdownMenuItem(
                    text = {
                        Text(
                            text = presetLabel,
                            color = if (isSelected) LauncherColors.AccentCyan else LauncherColors.TextPrimary,
                            fontSize = 15.sp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                        )
                    },
                    trailingIcon = if (isSelected) {
                        {
                            Icon(
                                imageVector = Icons.Filled.Check,
                                contentDescription = null,
                                tint = LauncherColors.AccentCyan,
                            )
                        }
                    } else {
                        null
                    },
                    modifier = if (isSelected) {
                        Modifier.background(LauncherColors.AccentCyan.copy(alpha = 0.14f))
                    } else {
                        Modifier
                    },
                    onClick = {
                        expanded = false
                        onSelectPreset(presetKey)
                    },
                )
            }
        }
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
