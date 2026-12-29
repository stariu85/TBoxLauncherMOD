package vad.dashing.tbox.ui.launcher

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import vad.dashing.tbox.CanDataViewModel

/**
 * ADAS sub-panel (accessible by swiping left from Speed Presets) containing:
 * 1. "DIST" button: cycles distance/time gap (1->2->3) with 3 stacked V-chevrons icon.
 * 2. "Умный ACC" button: sets ACC cruise speed to (speed limit + offset). Automatically adapts on speed limit change.
 *    Hidden if "ACC speed by speed limit" setting is disabled.
 */
@Composable
internal fun LauncherSmartAccAndDistControl(
    canViewModel: CanDataViewModel,
    adas: LauncherAdasState,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current

    val enabledRevision by LauncherAppConfigStore.adasAccBySpeedLimitRevisionFlow.collectAsStateWithLifecycle()
    val offsetRevision by LauncherAppConfigStore.adasAccSpeedOffsetRevisionFlow.collectAsStateWithLifecycle()
    val adasAccBySpeedLimitEnabled = remember(context, enabledRevision) {
        LauncherAppConfigStore.adasAccBySpeedLimitEnabled(context)
    }
    val offset = remember(context, offsetRevision) {
        LauncherAppConfigStore.adasAccSpeedOffset(context)
    }

    val rawGap = adas.timeGapLevel ?: LauncherDevVehicleState.adasTimeGapLevel
    val displayChevronLevel = when (rawGap) {
        0 -> 3 // 0 -> 3 chevrons
        1 -> 2 // 1 -> 2 chevrons
        2 -> 1 // 2 -> 1 chevron
        else -> 3 - rawGap.coerceIn(0, 2)
    }

    val cruiseTypeRevision by LauncherAppConfigStore.cruiseTypeRevisionFlow.collectAsStateWithLifecycle()
    val isConventional = remember(context, cruiseTypeRevision) {
        LauncherAppConfigStore.isConventionalCruise(context)
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(60.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(60.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // --- BUTTON 1: DIST (Time Gap / Distance) - only for Adaptive Cruise ---
            if (!isConventional) {
                SmartPanelButton(
                    label = "DIST",
                    icon = {
                        ThreeChevronsIcon(
                            level = displayChevronLevel,
                            activeColor = LauncherColors.AccentCyan,
                        )
                    },
                    onClick = {
                        if (vad.dashing.tbox.assistant.AssistantTrainingRecorder.isRecording) {
                            vad.dashing.tbox.assistant.AssistantTrainingRecorder.record(
                                vad.dashing.tbox.assistant.LearnedAction.QuickControl("adas_dist", "DIST"),
                            )
                        }
                        val nextRaw = when (rawGap) {
                            0 -> 1
                            1 -> 2
                            2 -> 0
                            else -> 0
                        }
                        LauncherCruisePresetController.setTimeGap(context, nextRaw)
                    },
                    modifier = Modifier
                        .weight(1f)
                        .height(60.dp),
                )
            }

            // --- BUTTON 2: SMART ACC (Only for Adaptive Cruise here, as Conventional Cruise has it on main bar) ---
            if (!isConventional && adasAccBySpeedLimitEnabled) {
                SmartAccSpeedLimitButton(
                    adas = adas,
                    modifier = Modifier
                        .weight(1f)
                        .height(60.dp),
                    cornerRadius = rememberFloatingScaledCornerRadius(16.dp),
                )
            }
        }
    }
}

@Composable
internal fun SmartAccSpeedLimitButton(
    adas: LauncherAdasState,
    modifier: Modifier = Modifier,
    cornerRadius: androidx.compose.ui.unit.Dp = rememberFloatingScaledCornerRadius(16.dp),
) {
    val context = LocalContext.current

    val enabledRevision by LauncherAppConfigStore.adasAccBySpeedLimitRevisionFlow.collectAsStateWithLifecycle()
    val offsetRevision by LauncherAppConfigStore.adasAccSpeedOffsetRevisionFlow.collectAsStateWithLifecycle()
    val adasAccBySpeedLimitEnabled = remember(context, enabledRevision) {
        LauncherAppConfigStore.adasAccBySpeedLimitEnabled(context)
    }
    val offset = remember(context, offsetRevision) {
        LauncherAppConfigStore.adasAccSpeedOffset(context)
    }

    val classicSpeedLimitRevision by LauncherAppConfigStore.classicSpeedLimitRevisionFlow.collectAsStateWithLifecycle()
    val classicSpeedLimitVisible = remember(context, classicSpeedLimitRevision) {
        LauncherAppConfigStore.classicSpeedLimitVisible(context)
    }
    val navSpeedRevision by LauncherAppConfigStore.navSpeedRevisionFlow.collectAsStateWithLifecycle()
    val navSpeedVisible = remember(context, navSpeedRevision) {
        LauncherAppConfigStore.navSpeedVisible(context)
    }
    val tsrSystemRevision by LauncherAppConfigStore.tsrSystemRevisionFlow.collectAsStateWithLifecycle()
    val tsrSystemEnabled = remember(context, tsrSystemRevision) {
        LauncherAppConfigStore.tsrSystemEnabled(context)
    }

    val navState by YandexNavRepository.state.collectAsStateWithLifecycle()
    val rawYandexLimit = navState.speedLimit?.filter { it.isDigit() }?.toIntOrNull()
    val yandexLimit = if (navSpeedVisible) rawYandexLimit else null
    val rawCameraLimit = adas.speedLimitKmh ?: adas.tsr.speedLimitKmh.takeIf { adas.tsr.valid }

    val cameraLimit = if (tsrSystemEnabled && (classicSpeedLimitVisible || navSpeedVisible)) {
        if (yandexLimit != null) {
            // Suppress TSR camera sign recognition while Yandex Navigator limit is displayed
            null
        } else {
            // Use TSR camera sign recognition when Navigator limit is not active
            rawCameraLimit
        }
    } else null

    val effectiveSpeedLimit = yandexLimit ?: cameraLimit

    val isSmartActive by LauncherCruisePresetController.isSmartSpeedLimitActive.collectAsStateWithLifecycle()
    val isSmartDeactivating by LauncherCruisePresetController.isSmartAccDeactivating.collectAsStateWithLifecycle()
    val cruiseState by LauncherCruisePresetController.accCruiseState.collectAsStateWithLifecycle()

    var lastKnownSpeedLimit by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(effectiveSpeedLimit) {
        if (effectiveSpeedLimit != null) {
            lastKnownSpeedLimit = effectiveSpeedLimit
        }
    }

    val isCruiseActiveOrOverride = cruiseState == AccCruiseState.Active || cruiseState == AccCruiseState.Override
    val isCruiseEngaged = isCruiseActiveOrOverride || isSmartDeactivating

    // Auto-adapt ACC speed on speed limit change when Smart ACC is active
    var lastAppliedLimit by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(effectiveSpeedLimit, offset, isSmartActive, cruiseState) {
        val isConventional = LauncherAppConfigStore.isConventionalCruise(context)
        if (adasAccBySpeedLimitEnabled && cruiseState == AccCruiseState.Active && isSmartActive) {
            if (effectiveSpeedLimit != null && effectiveSpeedLimit != lastAppliedLimit) {
                if (isConventional && lastAppliedLimit == null) {
                    // When entering Active in Conventional Cruise, do not automatically force speed stepping
                    // from uninitialized state to prevent spamming pulses on stalk engage.
                    lastAppliedLimit = effectiveSpeedLimit
                } else {
                    lastAppliedLimit = effectiveSpeedLimit
                    val targetSpeed = effectiveSpeedLimit + offset
                    LauncherCruisePresetController.applySpeedLimitPreset(context, targetSpeed)
                }
            }
        } else if (!isSmartActive || (cruiseState != AccCruiseState.Active && cruiseState != AccCruiseState.Override)) {
            lastAppliedLimit = null
        }
    }

    val displayedLimit = effectiveSpeedLimit ?: (if (isSmartActive) lastKnownSpeedLimit else null)
    val hasLimit = displayedLimit != null || isSmartActive
    val isActive = isSmartActive && isCruiseEngaged

    SmartAccButton(
        speedLimit = displayedLimit,
        offset = offset,
        enabled = hasLimit,
        isActive = isActive,
        cornerRadius = cornerRadius,
        onClick = {
            if (vad.dashing.tbox.assistant.AssistantTrainingRecorder.isRecording) {
                vad.dashing.tbox.assistant.AssistantTrainingRecorder.record(
                    vad.dashing.tbox.assistant.LearnedAction.QuickControl(
                        "smart_acc",
                        if (displayedLimit != null) "$displayedLimit+$offset" else "S-ACC",
                    ),
                )
            }
            if (isSmartActive) {
                LauncherCruisePresetController.setSmartSpeedLimitActive(false)
            } else {
                val limit = displayedLimit ?: lastKnownSpeedLimit
                if (limit != null) {
                    val targetSpeed = limit + offset
                    LauncherCruisePresetController.applySpeedLimitPreset(context, targetSpeed)
                }
            }
        },
        modifier = modifier,
    )
}

@Composable
internal fun SmartAccButton(
    speedLimit: Int?,
    offset: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    isActive: Boolean = false,
    cornerRadius: androidx.compose.ui.unit.Dp = rememberFloatingScaledCornerRadius(16.dp),
) {
    val activeGreen = Color(0xFF10B981)
    val cardColor = rememberLeftPanelCardColor()
    val disabledAlpha = if (LocalFloatingOverlayButtonColor.current != null) {
        cardColor.alpha * 0.5f
    } else {
        0.5f
    }
    val bg = when {
        isActive -> cardColor
        enabled -> cardColor
        else -> cardColor.copy(alpha = disabledAlpha)
    }
    val border = if (isActive) activeGreen else Color.Transparent
    val textTint = when {
        isActive -> activeGreen
        enabled -> LauncherColors.LeftTextPrimary
        else -> Color.Gray
    }

    val offsetText = offset.toString()
    val limitText = speedLimit?.toString() ?: "--"

    // Both icons have 44.dp diameter following button curvature.
    // Identical font size for both icons; reduced to 14.sp if 3 digits to fit perfectly inside circle.
    val iconFontSize = if (limitText.length >= 3 || offsetText.length >= 3) 14.sp else 16.sp

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(cornerRadius))
            .background(bg)
            .then(
                if (isActive) {
                    Modifier.border(1.5.dp, border, RoundedCornerShape(cornerRadius))
                } else {
                    Modifier
                }
            )
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
        ) {
            // 1. Left Icon: Speed Limit Sign (Red Circle, 44.dp)
            if (enabled && speedLimit != null) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(Color.White)
                        .border(3.dp, Color(0xFFEF4444), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    @Suppress("DEPRECATION")
                    Text(
                        text = limitText,
                        color = Color.Black,
                        fontSize = iconFontSize,
                        fontWeight = FontWeight.ExtraBold,
                        textAlign = TextAlign.Center,
                        style = TextStyle(
                            platformStyle = PlatformTextStyle(includeFontPadding = false),
                            lineHeightStyle = LineHeightStyle(
                                alignment = LineHeightStyle.Alignment.Center,
                                trim = LineHeightStyle.Trim.Both,
                            ),
                        ),
                    )
                }
            } else {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(Color(0x20FFFFFF))
                        .border(2.5.dp, Color.Gray, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    @Suppress("DEPRECATION")
                    Text(
                        text = "--",
                        color = Color.Gray,
                        fontSize = iconFontSize,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                        style = TextStyle(
                            platformStyle = PlatformTextStyle(includeFontPadding = false),
                            lineHeightStyle = LineHeightStyle(
                                alignment = LineHeightStyle.Alignment.Center,
                                trim = LineHeightStyle.Trim.Both,
                            ),
                        ),
                    )
                }
            }

            // 2. Center Element: Plus Sign
            Text(
                text = "+",
                color = textTint,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            )

            // 3. Right Icon: Speed Offset Badge (Round White Border, 44.dp)
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(if (enabled) Color(0xFF1E293B) else Color(0x20FFFFFF))
                    .border(
                        width = 3.dp,
                        color = if (enabled) Color.White else Color.Gray,
                        shape = CircleShape,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                @Suppress("DEPRECATION")
                Text(
                    text = offsetText,
                    color = if (enabled) Color.White else Color.Gray,
                    fontSize = iconFontSize,
                    fontWeight = FontWeight.ExtraBold,
                    textAlign = TextAlign.Center,
                    style = TextStyle(
                        platformStyle = PlatformTextStyle(includeFontPadding = false),
                        lineHeightStyle = LineHeightStyle(
                            alignment = LineHeightStyle.Alignment.Center,
                            trim = LineHeightStyle.Trim.Both,
                        ),
                    ),
                )
            }
        }
    }
}

@Composable
internal fun SmartPanelButton(
    label: String,
    icon: @Composable () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    isActive: Boolean = false,
) {
    val activeGreen = Color(0xFF10B981)
    val cardColor = rememberLeftPanelCardColor()
    val disabledAlpha = if (LocalFloatingOverlayButtonColor.current != null) {
        cardColor.alpha * 0.5f
    } else {
        0.5f
    }
    val bg = when {
        isActive -> cardColor
        enabled -> cardColor
        else -> cardColor.copy(alpha = disabledAlpha)
    }
    val border = if (isActive) activeGreen else Color.Transparent
    val textTint = when {
        isActive -> activeGreen
        enabled -> LauncherColors.LeftTextPrimary
        else -> Color.Gray
    }

    val buttonShape = RoundedCornerShape(rememberFloatingScaledCornerRadius(16.dp))
    Box(
        modifier = modifier
            .clip(buttonShape)
            .background(bg)
            .then(
                if (isActive) {
                    Modifier.border(1.5.dp, border, buttonShape)
                } else {
                    Modifier
                }
            )
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            icon()
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                color = textTint,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

/**
 * 3 stacked V-chevrons icon indicating distance/time gap level (1, 2, or 3).
 * Level 1 = bottom chevron active
 * Level 2 = bottom 2 chevrons active
 * Level 3 = all 3 chevrons active
 */
@Composable
internal fun ThreeChevronsIcon(
    level: Int,
    activeColor: Color = LauncherColors.AccentCyan,
    inactiveColor: Color = Color(0x35FFFFFF),
    modifier: Modifier = Modifier,
) {
    val activeLevel = level.coerceIn(1, 3)
    Canvas(modifier = modifier.size(24.dp, 26.dp)) {
        val w = size.width
        val h = size.height
        val stepY = h / 3.2f

        for (i in 1..3) {
            // i = 1 is bottom, i = 2 is middle, i = 3 is top
            val isLit = i <= activeLevel
            val c = if (isLit) activeColor else inactiveColor
            val cy = h - (i - 0.45f) * stepY

            val path = Path().apply {
                moveTo(2f, cy + 3f)
                lineTo(w / 2f, cy - 3f)
                lineTo(w - 2f, cy + 3f)
            }
            drawPath(
                path = path,
                color = c,
                style = Stroke(width = 3f, cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
        }
    }
}
