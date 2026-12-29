package vad.dashing.tbox.ui.launcher

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import vad.dashing.tbox.CanDataViewModel
import vad.dashing.tbox.MIRROR_FOLD_SWITCH_VALUE_FOLD
import vad.dashing.tbox.MirrorFoldLastCommandStore
import vad.dashing.tbox.R
import vad.dashing.tbox.assistant.AssistantTrainingRecorder
import vad.dashing.tbox.assistant.LearnedAction
import vad.dashing.tbox.camd.CamdCameraRepository
import vad.dashing.tbox.camd.CamdConnectionStatus
import vad.dashing.tbox.camd.CamdRecIndicatorState
import vad.dashing.tbox.camd.CamdWidgetCameraMode
import vad.dashing.tbox.mbcan.CcsRememberedSetpoint
import vad.dashing.tbox.mbcan.MbCanBinaryState
import vad.dashing.tbox.mbcan.MbCanCommand
import vad.dashing.tbox.mbcan.MbCanKnownVehiclePropertyId
import vad.dashing.tbox.mbcan.UniversalCanRepository
import vad.dashing.tbox.phone.dialPhoneNumberOrRequestPermission
import vad.dashing.tbox.resolveDriveModeDisplayLabel
import vad.dashing.tbox.ui.LIGHT_CONTROL_AUTO
import vad.dashing.tbox.ui.LIGHT_CONTROL_LOW_BEAM
import vad.dashing.tbox.ui.LIGHT_CONTROL_OFF
import vad.dashing.tbox.ui.LIGHT_CONTROL_POSITION
import vad.dashing.tbox.ui.sendCycleFcw
import vad.dashing.tbox.ui.sendOpenCloseTrunk
import vad.dashing.tbox.ui.sendSetMbCanProperty
import vad.dashing.tbox.ui.sendToggleMirrorFold
import vad.dashing.tbox.ui.sendToggleParkingRadar
import vad.dashing.tbox.ui.sendToggleRearFogLight
import vad.dashing.tbox.ui.sendToggleWiperMaintenance
import vad.dashing.tbox.ui.theme.tboxCaption
import kotlin.math.abs

private val CustomAdasPanelHeight = 60.dp

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun LauncherCustomAdasPanelBar(
    spec: CustomAdasPanelSpec,
    activeGear: Char?,
    canViewModel: CanDataViewModel,
    adas: LauncherAdasState,
    onShowTrunkParkWarning: () -> Unit,
    modifier: Modifier = Modifier,
    reportSubPanel: Boolean = true,
) {
    val pages = spec.pages
    if (pages.isEmpty()) return

    val initialPage = if (spec.smartRules.enabled) {
        when (resolveSmartAdasGearPhase(activeGear)) {
            SmartAdasGearPhase.DRIVE -> spec.smartRules.drivePageIndex
            else -> spec.smartRules.parkStartPageIndex
        }.coerceIn(0, pages.lastIndex)
    } else {
        spec.defaultPageIndex.coerceIn(0, pages.lastIndex)
    }

    val pagerState = rememberPagerState(initialPage = initialPage) { pages.size }
    var wasInDrive by remember(spec.id) {
        mutableStateOf(resolveSmartAdasGearPhase(activeGear) == SmartAdasGearPhase.DRIVE)
    }
    var previousPhase by remember(spec.id) { mutableStateOf<SmartAdasGearPhase?>(null) }
    var manuallySwipedInPhase by remember(spec.id) { mutableStateOf(false) }
    var lastAutoTargetPage by remember(spec.id) { mutableIntStateOf(initialPage) }

    LaunchedEffect(pagerState.currentPage, pagerState.isScrollInProgress) {
        if (!pagerState.isScrollInProgress && pagerState.currentPage != lastAutoTargetPage) {
            manuallySwipedInPhase = true
        }
    }

    LaunchedEffect(activeGear, spec.smartRules, pages.size) {
        val transition = resolveSmartAdasPanelPage(
            rules = spec.smartRules,
            pageCount = pages.size,
            activeGear = activeGear,
            wasInDrive = wasInDrive,
            previousPhase = previousPhase,
            currentPage = pagerState.currentPage,
            manuallySwipedInPhase = manuallySwipedInPhase,
        )
        val phaseChanged = previousPhase != null && previousPhase != transition.nextPhase
        if (phaseChanged) {
            manuallySwipedInPhase = false
        }
        wasInDrive = transition.nextWasInDrive
        previousPhase = transition.nextPhase

        if (transition.targetPage != pagerState.currentPage) {
            lastAutoTargetPage = transition.targetPage
            pagerState.animateScrollToPage(transition.targetPage)
        }
    }

    LaunchedEffect(pagerState.currentPage, reportSubPanel, spec.id) {
        if (reportSubPanel) {
            LauncherAppConfigStore.setVisibleSubPanel(spec.id, "${spec.id}:p${pagerState.currentPage}")
        }
    }

    if (pages.size == 1) {
        CustomAdasPanelPageRow(
            buttons = pages[0].buttons,
            activeGear = activeGear,
            canViewModel = canViewModel,
            adas = adas,
            onShowTrunkParkWarning = onShowTrunkParkWarning,
            modifier = modifier.fillMaxWidth(),
        )
    } else {
        HorizontalPager(
            state = pagerState,
            modifier = modifier
                .fillMaxWidth()
                .height(CustomAdasPanelHeight),
        ) { pageIdx ->
            CustomAdasPanelPageRow(
                buttons = pages[pageIdx].buttons,
                activeGear = activeGear,
                canViewModel = canViewModel,
                adas = adas,
                onShowTrunkParkWarning = onShowTrunkParkWarning,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@Composable
internal fun CustomAdasPanelPageRow(
    buttons: List<String>,
    activeGear: Char?,
    canViewModel: CanDataViewModel,
    adas: LauncherAdasState,
    onShowTrunkParkWarning: () -> Unit,
    modifier: Modifier = Modifier,
    previewMode: Boolean = false,
    selectedSlotIndex: Int? = null,
    onSlotSelected: ((Int) -> Unit)? = null,
) {
    val cleanButtons = buttons.take(MAX_CUSTOM_ADAS_PANEL_BUTTONS)
    val buttonCount = cleanButtons.size.coerceAtLeast(1)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(CustomAdasPanelHeight),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        cleanButtons.forEachIndexed { index, buttonIdStr ->
            val atom = AdasAtomicButtonId.find(buttonIdStr)
            val destPresetId = destinationPresetIdFromActionKey(buttonIdStr)
            val phonePresetId = phonePresetIdFromActionKey(buttonIdStr)
            val isSelected = previewMode && selectedSlotIndex == index
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(CustomAdasPanelHeight)
                    .then(
                        if (isSelected) {
                            Modifier.border(
                                2.dp,
                                NewSettingsDesign.AccentColor,
                                RoundedCornerShape(rememberFloatingScaledCornerRadius(16.dp)),
                            )
                        } else {
                            Modifier
                        }
                    ),
            ) {
                when {
                    atom != null -> {
                        AdasAtomicButtonView(
                            atom = atom,
                            buttonCount = buttonCount,
                            activeGear = activeGear,
                            canViewModel = canViewModel,
                            adas = adas,
                            onShowTrunkParkWarning = onShowTrunkParkWarning,
                            previewMode = previewMode,
                            onPreviewClick = if (previewMode) {
                                { onSlotSelected?.invoke(index) }
                            } else {
                                null
                            },
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    destPresetId != null || phonePresetId != null -> {
                        AdasContactButtonView(
                            destPresetId = destPresetId,
                            phonePresetId = phonePresetId,
                            buttonCount = buttonCount,
                            previewMode = previewMode,
                            onPreviewClick = if (previewMode) {
                                { onSlotSelected?.invoke(index) }
                            } else {
                                null
                            },
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AdasContactButtonView(
    destPresetId: String?,
    phonePresetId: String?,
    buttonCount: Int,
    previewMode: Boolean,
    onPreviewClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val cardColor = rememberLeftPanelCardColor()
    val destRev by LauncherDestinationPresetStore.revisionFlow.collectAsStateWithLifecycle()
    val phoneRev by LauncherPhonePresetStore.revisionFlow.collectAsStateWithLifecycle()
    val destPreset = remember(context, destPresetId, destRev) {
        destPresetId?.let { LauncherDestinationPresetStore.getPreset(context, it) }
    }
    val phonePreset = remember(context, phonePresetId, phoneRev) {
        phonePresetId?.let { LauncherPhonePresetStore.getPreset(context, it) }
    }
    val isDark = LauncherThemeState.darkTheme
    val contentColor = when {
        destPreset != null -> destinationContentColor(destPreset.colorHue, isDark)
        phonePreset != null -> destinationContentColor(phonePreset.colorHue, isDark)
        else -> LauncherColors.LeftTextPrimary
    }
    val iconRes = when {
        destPreset != null -> destinationIconRes(destPreset.iconName)
        phonePreset != null -> phoneIconRes(phonePreset.iconName)
        destPresetId != null -> R.drawable.ic_destination_house
        else -> R.drawable.ic_widget_phone
    }
    val label = destPreset?.title ?: phonePreset?.name ?: "—"
    val subtitle = if (phonePreset != null && phonePreset.showNumber && phonePreset.number.isNotBlank()) {
        phonePreset.number
    } else {
        null
    }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(rememberFloatingScaledCornerRadius(16.dp)))
            .background(cardColor)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {
                    if (previewMode) {
                        onPreviewClick?.invoke()
                    } else if (destPreset != null) {
                        if (AssistantTrainingRecorder.isRecording) {
                            AssistantTrainingRecorder.record(
                                LearnedAction.QuickControl(
                                    destinationPresetActionKey(destPreset.id),
                                    destPreset.title,
                                ),
                            )
                        }
                        launchDestinationShortcut(
                            context = context,
                            rawUrl = destPreset.url,
                            openInProgramWindow = destPreset.openInProgramWindow,
                        )
                    } else if (phonePreset != null) {
                        if (AssistantTrainingRecorder.isRecording) {
                            AssistantTrainingRecorder.record(
                                LearnedAction.QuickControl(
                                    phonePresetActionKey(phonePreset.id),
                                    phonePreset.name,
                                ),
                            )
                        }
                        dialPhoneNumberOrRequestPermission(context, phonePreset.number)
                    }
                },
            )
            .padding(horizontal = if (buttonCount >= 4) 4.dp else 8.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (buttonCount <= 2) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                Icon(
                    painter = painterResource(id = iconRes),
                    contentDescription = label,
                    tint = contentColor,
                    modifier = Modifier.size(24.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Column(
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.Start,
                ) {
                    Text(
                        text = label,
                        color = contentColor,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!subtitle.isNullOrBlank()) {
                        Text(
                            text = subtitle,
                            color = contentColor.copy(alpha = 0.78f),
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        } else {
            val compact4 = buttonCount >= 4
            val labelFontSize = if (compact4) 11.sp else 12.5.sp
            val subtitleFontSize = if (compact4) 9.sp else 10.sp
            val tightTextStyle = TextStyle(
                platformStyle = PlatformTextStyle(includeFontPadding = false),
                lineHeightStyle = LineHeightStyle(
                    alignment = LineHeightStyle.Alignment.Center,
                    trim = LineHeightStyle.Trim.Both,
                ),
            )
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Icon(
                    painter = painterResource(id = iconRes),
                    contentDescription = label,
                    tint = contentColor,
                    modifier = Modifier.size(if (compact4) 19.dp else 22.dp),
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = label,
                    color = contentColor,
                    fontSize = labelFontSize,
                    lineHeight = labelFontSize * 1.15f,
                    fontWeight = FontWeight.SemiBold,
                    style = tightTextStyle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!subtitle.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(1.dp))
                    Text(
                        text = subtitle,
                        color = contentColor.copy(alpha = 0.78f),
                        fontSize = subtitleFontSize,
                        lineHeight = subtitleFontSize * 1.15f,
                        style = tightTextStyle,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun AdasAtomicButtonView(
    atom: AdasAtomicButtonId,
    buttonCount: Int,
    activeGear: Char?,
    canViewModel: CanDataViewModel,
    adas: LauncherAdasState,
    onShowTrunkParkWarning: () -> Unit,
    modifier: Modifier = Modifier,
    previewMode: Boolean = false,
    onPreviewClick: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val cardColor = rememberLeftPanelCardColor()
    val buttonCornerRadius = rememberFloatingScaledCornerRadius(16.dp)
    val buttonShape = RoundedCornerShape(buttonCornerRadius)
    val activeGreen = Color(0xFF10B981)

    val wrapAction: (() -> Unit) -> () -> Unit = { action ->
        if (previewMode) {
            { onPreviewClick?.invoke() }
        } else {
            action
        }
    }

    val compact4 = buttonCount >= 4
    val compact3 = buttonCount >= 3
    val chipIconSize = if (compact4) 18.dp else 22.dp

    when (atom) {
        AdasAtomicButtonId.ACC -> {
            val tboxCruise by canViewModel.cruiseSetSpeed.collectAsStateWithLifecycle()
            val cruiseTypeRevision by LauncherAppConfigStore.cruiseTypeRevisionFlow.collectAsStateWithLifecycle()
            val isConventional = remember(context, cruiseTypeRevision) {
                LauncherAppConfigStore.isConventionalCruise(context)
            }
            val cruiseState by LauncherCruisePresetController.accCruiseState.collectAsStateWithLifecycle()
            val ccsSetpoint by CcsRememberedSetpoint.kmh.collectAsStateWithLifecycle()
            val accDisplaySpeed = if (isConventional) {
                ccsSetpoint?.takeIf { it > 0 }
            } else {
                adas.accSetSpeedKmh ?: tboxCruise?.toInt()?.takeIf { it > 0 }
            }
            val accState = when {
                LauncherDevVehicleState.simulateEnabled -> {
                    if (LauncherDevVehicleState.adasCruiseActive) AssistChipState.Active else AssistChipState.Off
                }
                cruiseState == AccCruiseState.Active || cruiseState == AccCruiseState.Override -> AssistChipState.Active
                cruiseState == AccCruiseState.Standby -> AssistChipState.Standby
                else -> AssistChipState.Off
            }
            val accLabel = if (accState != AssistChipState.Off && accDisplaySpeed != null && accDisplaySpeed > 0) {
                accDisplaySpeed.toString()
            } else if (isConventional) {
                if (compact4) "CRS" else "CRUISE"
            } else {
                "ACC"
            }
            AssistButtonChip(
                label = accLabel,
                iconRes = if (compact4) null else R.drawable.ic_launcher_cruise,
                state = accState,
                onClick = wrapAction {
                    if (AssistantTrainingRecorder.isRecording) {
                        AssistantTrainingRecorder.record(LearnedAction.QuickControl("acc", accLabel))
                    }
                    LauncherCruisePresetController.launchStatusSingleTap(context)
                },
                iconSize = chipIconSize,
                fontSize = if (compact4) 16.sp else 19.sp,
                modifier = modifier,
            )
        }

        AdasAtomicButtonId.NGP -> {
            val tjaIcaState by UniversalCanRepository.tjaIcaState.collectAsStateWithLifecycle()
            val ngpState = when {
                LauncherDevVehicleState.simulateEnabled -> {
                    if (LauncherDevVehicleState.adasLanesActive) AssistChipState.Active else AssistChipState.Off
                }
                tjaIcaState is MbCanBinaryState.Unavailable -> AssistChipState.Unavailable
                adas.tja == LauncherAdasAssistIcon.Active -> AssistChipState.Active
                tjaIcaState is MbCanBinaryState.On || adas.tja == LauncherAdasAssistIcon.Dark -> AssistChipState.Standby
                else -> AssistChipState.Off
            }
            val ngpLabel = stringResource(R.string.launcher_cruise_ngp_title)
            AssistButtonChip(
                label = ngpLabel,
                iconRes = if (compact4) null else R.drawable.ic_adas_steering_wheel,
                state = ngpState,
                onClick = wrapAction {
                    if (ngpState != AssistChipState.Unavailable) {
                        if (AssistantTrainingRecorder.isRecording) {
                            AssistantTrainingRecorder.record(
                                LearnedAction.QuickControl("ngp", ngpLabel),
                            )
                        }
                        LauncherCruisePresetController.launchNgpWithSetMinus(context)
                    }
                },
                iconSize = chipIconSize,
                fontSize = if (compact4) 16.sp else 19.sp,
                modifier = modifier,
            )
        }

        AdasAtomicButtonId.SMART_ACC -> {
            if (!compact3 && !previewMode) {
                SmartAccSpeedLimitButton(
                    adas = adas,
                    modifier = modifier,
                    cornerRadius = buttonCornerRadius,
                )
            } else {
                val offsetRev by LauncherAppConfigStore.adasAccSpeedOffsetRevisionFlow.collectAsStateWithLifecycle()
                val offset = remember(context, offsetRev) { LauncherAppConfigStore.adasAccSpeedOffset(context) }
                val navState by YandexNavRepository.state.collectAsStateWithLifecycle()
                val yandexLimit = navState.speedLimit?.filter { it.isDigit() }?.toIntOrNull()
                val cameraLimit = adas.speedLimitKmh ?: adas.tsr.speedLimitKmh.takeIf { adas.tsr.valid }
                val limit = yandexLimit ?: cameraLimit
                val isSmartActive by LauncherCruisePresetController.isSmartSpeedLimitActive.collectAsStateWithLifecycle()
                val cruiseState by LauncherCruisePresetController.accCruiseState.collectAsStateWithLifecycle()
                val isActive = isSmartActive && (cruiseState == AccCruiseState.Active || cruiseState == AccCruiseState.Override)
                val label = if (limit != null) "${limit}+${offset}" else "S-ACC"
                AssistColoredChip(
                    label = label,
                    activeColor = if (isActive) activeGreen else null,
                    onClick = wrapAction {
                        if (AssistantTrainingRecorder.isRecording) {
                            AssistantTrainingRecorder.record(LearnedAction.QuickControl("smart_acc", label))
                        }
                        if (isSmartActive) {
                            LauncherCruisePresetController.setSmartSpeedLimitActive(false)
                        } else if (limit != null) {
                            LauncherCruisePresetController.applySpeedLimitPreset(context, limit + offset)
                        }
                    },
                    fontSize = if (compact4) 14.sp else 16.sp,
                    modifier = modifier,
                )
            }
        }

        AdasAtomicButtonId.DIST -> {
            val rawGap = adas.timeGapLevel ?: LauncherDevVehicleState.adasTimeGapLevel
            val displayChevronLevel = when (rawGap) {
                0 -> 3
                1 -> 2
                2 -> 1
                else -> 3 - rawGap.coerceIn(0, 2)
            }
            val onDistClick = wrapAction {
                if (AssistantTrainingRecorder.isRecording) {
                    AssistantTrainingRecorder.record(LearnedAction.QuickControl("adas_dist", "DIST"))
                }
                val nextRaw = when (rawGap) {
                    0 -> 1
                    1 -> 2
                    2 -> 0
                    else -> 0
                }
                LauncherCruisePresetController.setTimeGap(context, nextRaw)
            }
            if (!compact4) {
                SmartPanelButton(
                    label = "DIST",
                    icon = {
                        ThreeChevronsIcon(
                            level = displayChevronLevel,
                            activeColor = LauncherColors.AccentCyan,
                        )
                    },
                    onClick = onDistClick,
                    modifier = modifier,
                )
            } else {
                Box(
                    modifier = modifier
                        .clip(buttonShape)
                        .background(cardColor)
                        .clickable(onClick = onDistClick),
                    contentAlignment = Alignment.Center,
                ) {
                    ThreeChevronsIcon(
                        level = displayChevronLevel,
                        activeColor = LauncherColors.AccentCyan,
                    )
                }
            }
        }

        AdasAtomicButtonId.PRESET_1,
        AdasAtomicButtonId.PRESET_2,
        AdasAtomicButtonId.PRESET_3,
        AdasAtomicButtonId.PRESET_4,
        -> {
            val presetIdx = when (atom) {
                AdasAtomicButtonId.PRESET_1 -> 0
                AdasAtomicButtonId.PRESET_2 -> 1
                AdasAtomicButtonId.PRESET_3 -> 2
                else -> 3
            }
            val presetsRev by LauncherAppConfigStore.cruisePresetsRevisionFlow.collectAsStateWithLifecycle()
            val presets = remember(context, presetsRev) { LauncherAppConfigStore.cruisePresetsKmh(context) }
            val kmh = presets.getOrElse(presetIdx) { 60 + presetIdx * 20 }
            val tboxCruise by canViewModel.cruiseSetSpeed.collectAsStateWithLifecycle()
            val cruiseState by LauncherCruisePresetController.accCruiseState.collectAsStateWithLifecycle()
            val ccsSetpoint by CcsRememberedSetpoint.kmh.collectAsStateWithLifecycle()
            val cruiseTypeRev by LauncherAppConfigStore.cruiseTypeRevisionFlow.collectAsStateWithLifecycle()
            val isConventional = remember(context, cruiseTypeRev) {
                LauncherAppConfigStore.isConventionalCruise(context)
            }
            val adjustingTarget by LauncherCruisePresetController.adjustingTargetSpeed.collectAsStateWithLifecycle()
            val activeSpeed = when {
                LauncherDevVehicleState.simulateEnabled -> LauncherAppConfigStore.lastCruiseSpeedKmh(context)
                isConventional -> ccsSetpoint?.takeIf { it > 0 } ?: tboxCruise?.toInt()?.takeIf { it > 0 }
                else -> adas.accSetSpeedKmh ?: tboxCruise?.toInt()?.takeIf { it > 0 }
            }
            val accActive = cruiseState != AccCruiseState.Off
            val inRange = activeSpeed != null && activeSpeed >= kmh - 2 && activeSpeed <= kmh + 12
            val isSelected = adjustingTarget == kmh || (accActive && inRange)

            RectangularPresetChip(
                label = kmh.toString(),
                isSelected = isSelected,
                onClick = wrapAction {
                    LauncherCruisePresetController.launchEngageToTarget(context, kmh)
                },
                onLongClick = wrapAction {
                    LauncherCruisePresetController.launchFullOff(context)
                },
                modifier = modifier,
            )
        }

        AdasAtomicButtonId.LDW,
        AdasAtomicButtonId.LKA,
        -> {
            val targetMode = if (atom == AdasAtomicButtonId.LDW) 1 else 2
            val vehicleControls = rememberLauncherVehicleControlSnapshot(enabled = !previewMode)
            val currentLasMode = vehicleControls.lasMode ?: adas.lasMode
            val currentLasSensitivity = vehicleControls.lasSensitivity
            var tapCount by remember { mutableIntStateOf(0) }
            var fallbackJob by remember { mutableStateOf<Job?>(null) }

            LaunchedEffect(currentLasMode) {
                if (currentLasMode != targetMode) tapCount = 0
            }

            val isActive = currentLasMode == targetMode
            val color = when {
                !isActive -> null
                currentLasSensitivity == 1 -> Color(0xFFF97316)
                else -> activeGreen
            }
            AssistColoredChip(
                label = atom.shortLabel,
                iconRes = if (compact4) null else R.drawable.ic_adas_lka,
                activeColor = color,
                onClick = wrapAction {
                    if (!isActive) {
                        val wasOtherOff = currentLasMode != (if (targetMode == 1) 2 else 1)
                        sendSetMbCanProperty(context, MbCanKnownVehiclePropertyId.LAS_MODE_SELECTION, targetMode)
                        sendSetMbCanProperty(context, MbCanKnownVehiclePropertyId.LDW_SWITCH, 2)
                        tapCount = 1
                        if (wasOtherOff) {
                            fallbackJob?.cancel()
                            fallbackJob = scope.launch {
                                delay(1000L)
                                if (LauncherVehicleControlRepository.snapshot.value.lasSensitivity == null) {
                                    sendSetMbCanProperty(context, MbCanKnownVehiclePropertyId.LAS_SENSITIVITY_LEVEL, 0)
                                }
                            }
                        }
                    } else {
                        fallbackJob?.cancel()
                        val nextTap = tapCount + 1
                        if (nextTap >= 3) {
                            sendSetMbCanProperty(context, MbCanKnownVehiclePropertyId.LAS_MODE_SELECTION, 3)
                            sendSetMbCanProperty(context, MbCanKnownVehiclePropertyId.LDW_SWITCH, 1)
                            tapCount = 0
                        } else {
                            val currentSens = currentLasSensitivity ?: 0
                            val nextSens = if (currentSens >= 1) 0 else 1
                            sendSetMbCanProperty(context, MbCanKnownVehiclePropertyId.LAS_SENSITIVITY_LEVEL, nextSens)
                            tapCount = nextTap
                        }
                    }
                },
                iconSize = chipIconSize,
                fontSize = if (compact4) 16.sp else 19.sp,
                modifier = modifier,
            )
        }

        AdasAtomicButtonId.FCW -> {
            val vehicleControls = rememberLauncherVehicleControlSnapshot(enabled = !previewMode)
            val isFcwActive = vehicleControls.fcw ?: adas.fcwActive
            val currentFcwOption = vehicleControls.fcwOption
            val fcwColor = when {
                !isFcwActive -> null
                currentFcwOption == 1 -> activeGreen
                currentFcwOption == 2 -> Color(0xFF3B82F6)
                currentFcwOption == 3 -> Color(0xFFEF4444)
                else -> activeGreen
            }
            AssistColoredChip(
                label = "FCW",
                iconRes = if (compact4) null else R.drawable.ic_fcw_arcs,
                activeColor = fcwColor,
                onClick = wrapAction { sendCycleFcw(context, isFcwActive, currentFcwOption) },
                iconSize = chipIconSize,
                fontSize = if (compact4) 16.sp else 19.sp,
                modifier = modifier,
            )
        }

        AdasAtomicButtonId.BSD -> {
            val vehicleControls = rememberLauncherVehicleControlSnapshot(enabled = !previewMode)
            var simBsd by remember { mutableStateOf(false) }
            val active = vehicleControls.bsd ?: simBsd
            AssistColoredChip(
                label = "BSD",
                iconRes = if (compact4) null else R.drawable.ic_bsd_blindspot,
                activeColor = if (active) activeGreen else null,
                onClick = wrapAction {
                    val next = !active
                    simBsd = next
                    sendSetMbCanProperty(context, MbCanKnownVehiclePropertyId.BSD_SWITCH, if (next) 2 else 1)
                },
                iconSize = chipIconSize,
                fontSize = if (compact4) 16.sp else 19.sp,
                modifier = modifier,
            )
        }

        AdasAtomicButtonId.DOW -> {
            val vehicleControls = rememberLauncherVehicleControlSnapshot(enabled = !previewMode)
            var simDow by remember { mutableStateOf(false) }
            val active = vehicleControls.dow ?: simDow
            AssistColoredChip(
                label = "DOW",
                iconRes = if (compact4) null else R.drawable.ic_dow_door,
                activeColor = if (active) activeGreen else null,
                onClick = wrapAction {
                    val next = !active
                    simDow = next
                    sendSetMbCanProperty(context, MbCanKnownVehiclePropertyId.DOW_SWITCH, if (next) 2 else 1)
                },
                iconSize = chipIconSize,
                fontSize = if (compact4) 16.sp else 19.sp,
                modifier = modifier,
            )
        }

        AdasAtomicButtonId.RAD -> {
            val vehicleControls = rememberLauncherVehicleControlSnapshot(enabled = !previewMode)
            val active = vehicleControls.parkingRadar == true
            AssistColoredChip(
                label = "RAD",
                iconRes = if (compact4) null else R.drawable.ic_widget_parking_radar,
                activeColor = if (active) activeGreen else null,
                onClick = wrapAction { sendToggleParkingRadar(context) },
                iconSize = chipIconSize,
                fontSize = if (compact4) 16.sp else 19.sp,
                modifier = modifier,
            )
        }

        AdasAtomicButtonId.GEAR_INDICATOR -> {
            val gearBoxMode by canViewModel.gearBoxMode.collectAsStateWithLifecycle()
            val gearBoxCurrentGear by canViewModel.gearBoxCurrentGear.collectAsStateWithLifecycle()
            val isManualGearbox by canViewModel.isManualGearbox.collectAsStateWithLifecycle()
            val huGearMode by UniversalCanRepository.huGearModeState.collectAsStateWithLifecycle()
            val reverseGearSwitch by UniversalCanRepository.reverseGearSwitchState.collectAsStateWithLifecycle()
            val parsedGear = LauncherDevVehicleState.gearSlotOverride
                ?: resolveActiveGearSlot(
                    gearBoxMode = gearBoxMode,
                    gearBoxCurrentGear = gearBoxCurrentGear,
                    isManualGearbox = isManualGearbox,
                    huGearMode = huGearMode,
                    reverseGearSwitch = reverseGearSwitch,
                )
            var latchedGear by remember { mutableStateOf<Char?>(null) }
            SideEffect {
                if (parsedGear != null) latchedGear = parsedGear
            }
            val resolvedGear = parsedGear ?: latchedGear ?: activeGear
            Box(
                modifier = modifier.then(
                    if (previewMode) Modifier.clickable { onPreviewClick?.invoke() } else Modifier,
                ),
            ) {
                GearIndicatorChip(
                    activeGear = resolvedGear,
                    currentGearNum = gearBoxCurrentGear,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }

        AdasAtomicButtonId.DRIVE_ECO,
        AdasAtomicButtonId.DRIVE_NOR,
        AdasAtomicButtonId.DRIVE_SPT,
        AdasAtomicButtonId.DRIVE_SNOW,
        AdasAtomicButtonId.DRIVE_MUD,
        AdasAtomicButtonId.DRIVE_SAND,
        -> {
            val driveModeRaw by UniversalCanRepository.carSettingsDriveMode.collectAsStateWithLifecycle()
            val driveModeWetRaw by UniversalCanRepository.carSettingsDriveMode6dctWet.collectAsStateWithLifecycle()
            val gearBoxDriveMode by canViewModel.gearBoxDriveMode.collectAsStateWithLifecycle()
            val is6Dct by canViewModel.is6DctGearbox.collectAsStateWithLifecycle()
            val isManual by canViewModel.isManualGearbox.collectAsStateWithLifecycle()
            val resolvedLabel = remember(driveModeRaw, driveModeWetRaw, gearBoxDriveMode, is6Dct) {
                resolveDriveModeDisplayLabel(
                    driveModeRaw = driveModeRaw,
                    driveModeWetRaw = driveModeWetRaw,
                    gearBoxDriveMode = gearBoxDriveMode,
                    is6DCT = is6Dct,
                ).uppercase()
            }
            val (code, activeColor) = when (atom) {
                AdasAtomicButtonId.DRIVE_ECO -> "ECO" to Color(0xFF16A34A)
                AdasAtomicButtonId.DRIVE_NOR -> "NOR" to Color(0xFF3B82F6)
                AdasAtomicButtonId.DRIVE_SPT -> "SPT" to Color(0xFFEF4444)
                AdasAtomicButtonId.DRIVE_SNOW -> "SNOW" to Color(0xFF38BDF8)
                AdasAtomicButtonId.DRIVE_MUD -> "MUD" to Color(0xFFF97316)
                else -> "SAND" to Color(0xFFEAB308)
            }
            val selected = when (code) {
                "NOR" -> resolvedLabel == "NOR" || resolvedLabel == "NORMAL" || resolvedLabel == "COMFORT"
                "SPT" -> resolvedLabel == "SPT" || resolvedLabel == "SPORT"
                "SNOW" -> resolvedLabel == "SNOW" || resolvedLabel == "СНЕГ"
                "MUD" -> resolvedLabel == "MUD" || resolvedLabel == "ГРЯЗЬ"
                "SAND" -> resolvedLabel == "SAND" || resolvedLabel == "ПЕСОК"
                else -> resolvedLabel == code
            }
            DriveModeChip(
                label = code,
                selected = selected,
                activeColor = activeColor,
                onClick = wrapAction {
                    LauncherGasPedalSportAutomation.onManualDriveModeSelection()
                    scope.launch {
                        val (stdValue, wetValue) = when (code) {
                            "ECO" -> 2 to 1
                            "NOR" -> 0 to 2
                            "SPT" -> 1 to 0
                            "SNOW" -> 3 to 2
                            "MUD" -> 4 to 2
                            "SAND" -> 5 to 2
                            else -> 0 to 2
                        }
                        UniversalCanRepository.execute(
                            MbCanCommand.SetProperty(MbCanKnownVehiclePropertyId.VEHICLE_DRIVEMODE, stdValue),
                        )
                        if (!isManual) {
                            UniversalCanRepository.execute(
                                MbCanCommand.SetProperty(MbCanKnownVehiclePropertyId.VEHICLE_DRIVEMODE_6DCT_WET, wetValue),
                            )
                        }
                    }
                },
                modifier = modifier,
            )
        }

        AdasAtomicButtonId.ESC -> {
            val vehicleControls = rememberLauncherVehicleControlSnapshot(enabled = !previewMode)
            var simEscOff by remember { mutableStateOf(false) }
            val isEscOff = vehicleControls.escOff ?: simEscOff
            val escColor = if (isEscOff) Color(0xFFEF4444) else activeGreen
            AssistColoredChip(
                label = "ESC",
                iconRes = if (compact4) null else R.drawable.ic_esp_icon,
                activeColor = escColor,
                onClick = wrapAction {
                    val nextEscOff = !isEscOff
                    simEscOff = nextEscOff
                    sendSetMbCanProperty(
                        context,
                        MbCanKnownVehiclePropertyId.ESC_OFF_SWITCH,
                        if (nextEscOff) 2 else 1,
                    )
                },
                iconSize = chipIconSize,
                fontSize = if (compact4) 16.sp else 19.sp,
                modifier = modifier,
            )
        }

        AdasAtomicButtonId.HDC -> {
            val vehicleControls = rememberLauncherVehicleControlSnapshot(enabled = !previewMode)
            var simHdc by remember { mutableStateOf(false) }
            val active = vehicleControls.hdc ?: simHdc
            AssistColoredChip(
                label = "HDC",
                iconRes = if (compact4) null else R.drawable.ic_launcher_hdc,
                activeColor = if (active) activeGreen else null,
                onClick = wrapAction {
                    val next = !active
                    simHdc = next
                    sendSetMbCanProperty(context, MbCanKnownVehiclePropertyId.HDC_SWITCH, if (next) 2 else 1)
                },
                iconSize = chipIconSize,
                fontSize = if (compact4) 16.sp else 19.sp,
                modifier = modifier,
            )
        }

        AdasAtomicButtonId.HOLD -> {
            val vehicleControls = rememberLauncherVehicleControlSnapshot(enabled = !previewMode)
            var simHold by remember { mutableStateOf(false) }
            val active = vehicleControls.avh ?: simHold
            AssistColoredChip(
                label = "HLD",
                iconRes = if (compact4) null else R.drawable.ic_hold_brake,
                activeColor = if (active) activeGreen else null,
                onClick = wrapAction {
                    val next = !active
                    simHold = next
                    sendSetMbCanProperty(context, MbCanKnownVehiclePropertyId.AVH_SWITCH, if (next) 2 else 1)
                },
                iconSize = chipIconSize,
                fontSize = if (compact4) 16.sp else 19.sp,
                modifier = modifier,
            )
        }

        AdasAtomicButtonId.LIGHTS_CYCLE -> {
            val vehicleControls = rememberLauncherVehicleControlSnapshot(enabled = !previewMode)
            var simLightRaw by remember { mutableIntStateOf(LIGHT_CONTROL_AUTO) }
            val currentLightRaw = vehicleControls.lightControlRaw ?: simLightRaw
            val (lightIcon, lightColor) = when (currentLightRaw) {
                LIGHT_CONTROL_AUTO -> R.drawable.ic_headlights_auto to activeGreen
                LIGHT_CONTROL_POSITION -> R.drawable.ic_headlights_position to Color(0xFF06B6D4)
                LIGHT_CONTROL_LOW_BEAM -> R.drawable.ic_headlights_low_beam to Color(0xFF3B82F6)
                else -> R.drawable.ic_headlights_off to null
            }
            AssistColoredChip(
                label = "",
                iconRes = lightIcon,
                activeColor = lightColor,
                onClick = wrapAction {
                    val nextRaw = when (currentLightRaw) {
                        LIGHT_CONTROL_AUTO -> LIGHT_CONTROL_POSITION
                        LIGHT_CONTROL_POSITION -> LIGHT_CONTROL_LOW_BEAM
                        LIGHT_CONTROL_LOW_BEAM -> LIGHT_CONTROL_OFF
                        else -> LIGHT_CONTROL_AUTO
                    }
                    simLightRaw = nextRaw
                    sendSetMbCanProperty(context, MbCanKnownVehiclePropertyId.LIGHT_CONTROL, nextRaw)
                },
                iconSize = if (compact4) 32.dp else 40.dp,
                modifier = modifier,
            )
        }

        AdasAtomicButtonId.HMA -> {
            val vehicleControls = rememberLauncherVehicleControlSnapshot(enabled = !previewMode)
            var simHma by remember { mutableStateOf<Boolean?>(null) }
            val isHmaActive = simHma ?: vehicleControls.hmaOn ?: (adas.hma == LauncherAdasAssistIcon.Active)
            AssistColoredChip(
                label = "",
                iconRes = R.drawable.ic_high_beam_auto,
                activeColor = if (isHmaActive) activeGreen else null,
                onClick = wrapAction {
                    val next = !isHmaActive
                    simHma = next
                    sendSetMbCanProperty(context, MbCanKnownVehiclePropertyId.HMA_SWITCH, if (next) 2 else 1)
                },
                iconSize = if (compact4) 32.dp else 40.dp,
                modifier = modifier,
            )
        }

        AdasAtomicButtonId.REAR_FOG -> {
            val vehicleControls = rememberLauncherVehicleControlSnapshot(enabled = !previewMode)
            var simRearFog by remember { mutableStateOf(false) }
            val isRearFogActive = vehicleControls.rearFogLight ?: simRearFog
            AssistColoredChip(
                label = "",
                iconRes = R.drawable.ic_launcher_rear_fog,
                activeColor = if (isRearFogActive) Color(0xFFF97316) else null,
                onClick = wrapAction {
                    simRearFog = !isRearFogActive
                    sendToggleRearFogLight(context)
                },
                iconSize = if (compact4) 32.dp else 40.dp,
                modifier = modifier,
            )
        }

        AdasAtomicButtonId.WIPER_SERVICE -> {
            val wiperMaintenance by UniversalCanRepository.wiperMaintenanceState.collectAsStateWithLifecycle()
            val isMaintenanceActive = wiperMaintenance is MbCanBinaryState.On
            AssistColoredChip(
                label = if (compact4) "" else "Сервис",
                iconRes = R.drawable.ic_wiper,
                activeColor = if (isMaintenanceActive) LauncherColors.AccentCyan else null,
                onClick = wrapAction { sendToggleWiperMaintenance(context) },
                iconSize = if (compact4) 28.dp else 22.dp,
                fontSize = 15.sp,
                modifier = modifier,
            )
        }

        AdasAtomicButtonId.WIPER_AUTO -> {
            val vehicleControls = rememberLauncherVehicleControlSnapshot(enabled = !previewMode)
            var simSensitivity by remember { mutableIntStateOf(1) }
            val currentSens = vehicleControls.wiperSensitivity ?: simSensitivity
            val sensitivityColor = when (currentSens) {
                1 -> Color(0xFFEF4444)
                2 -> Color(0xFFEAB308)
                3 -> Color(0xFF3B82F6)
                4 -> Color(0xFF22C55E)
                else -> Color(0xFFEF4444)
            }
            AssistColoredChip(
                label = if (compact4) "$currentSens" else "Авто $currentSens",
                iconRes = R.drawable.ic_windshield,
                activeColor = sensitivityColor,
                onClick = wrapAction {
                    val nextSens = if (currentSens >= 4) 1 else currentSens + 1
                    simSensitivity = nextSens
                    sendSetMbCanProperty(context, MbCanKnownVehiclePropertyId.WIPER_SENSITIVITY, nextSens)
                },
                iconSize = if (compact4) 18.dp else 22.dp,
                fontSize = if (compact4) 15.sp else 16.sp,
                modifier = modifier,
            )
        }

        AdasAtomicButtonId.TRUNK -> {
            Box(
                modifier = modifier
                    .clip(buttonShape)
                    .background(cardColor)
                    .combinedClickable(
                        onClick = {
                            if (previewMode) {
                                onPreviewClick?.invoke()
                            } else if (!isTrunkOpenAllowed(context, activeGear)) {
                                onShowTrunkParkWarning()
                            }
                        },
                        onLongClick = {
                            if (previewMode) {
                                onPreviewClick?.invoke()
                            } else if (isTrunkOpenAllowed(context, activeGear)) {
                                sendOpenCloseTrunk(context)
                            } else {
                                onShowTrunkParkWarning()
                            }
                        },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    painter = painterResource(R.drawable.ic_launcher_trunk),
                    contentDescription = "Багажник",
                    modifier = Modifier.size(if (compact4) 32.dp else 40.dp),
                    colorFilter = ColorFilter.tint(LauncherColors.LeftTextPrimary),
                )
            }
        }

        AdasAtomicButtonId.WINDOWS -> {
            var windowJob by remember { mutableStateOf<Job?>(null) }
            var isOperatingWindows by remember { mutableStateOf(false) }
            fun triggerWindowsCommand(targetPercent: Int) {
                windowJob?.cancel()
                windowJob = scope.launch {
                    isOperatingWindows = true
                    try {
                        sendSequentialWindowCommands(targetPercent)
                    } finally {
                        isOperatingWindows = false
                    }
                }
            }
            val windowsBg = if (isOperatingWindows) activeGreen.copy(alpha = 0.25f) else cardColor
            Box(
                modifier = modifier
                    .clip(buttonShape)
                    .background(windowsBg)
                    .then(
                        if (isOperatingWindows) {
                            Modifier.border(1.5.dp, activeGreen, buttonShape)
                        } else {
                            Modifier
                        }
                    )
                    .pointerInput(previewMode) {
                        detectTapGestures(
                            onTap = {
                                if (previewMode) {
                                    onPreviewClick?.invoke()
                                } else {
                                    triggerWindowsCommand(0)
                                }
                            },
                            onDoubleTap = {
                                if (previewMode) {
                                    onPreviewClick?.invoke()
                                } else {
                                    triggerWindowsCommand(100)
                                }
                            },
                        )
                    },
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    painter = painterResource(R.drawable.ic_car_window),
                    contentDescription = "Окна",
                    modifier = Modifier.size(if (compact4) 30.dp else 36.dp),
                    colorFilter = ColorFilter.tint(
                        if (isOperatingWindows) activeGreen else LauncherColors.LeftTextPrimary,
                    ),
                )
            }
        }

        AdasAtomicButtonId.MIRRORS_FOLD -> {
            val isMirrorFolded = MirrorFoldLastCommandStore.readLastValue() == MIRROR_FOLD_SWITCH_VALUE_FOLD
            val mirrorBg = if (isMirrorFolded) activeGreen.copy(alpha = 0.25f) else cardColor
            Box(
                modifier = modifier
                    .clip(buttonShape)
                    .background(mirrorBg)
                    .then(
                        if (isMirrorFolded) {
                            Modifier.border(1.5.dp, activeGreen, buttonShape)
                        } else {
                            Modifier
                        }
                    )
                    .clickable(onClick = wrapAction { sendToggleMirrorFold(context) }),
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    painter = painterResource(R.drawable.ic_launcher_mirror),
                    contentDescription = "Складывание зеркал",
                    modifier = Modifier.size(if (compact4) 30.dp else 36.dp),
                    colorFilter = ColorFilter.tint(
                        if (isMirrorFolded) activeGreen else LauncherColors.LeftTextPrimary,
                    ),
                )
            }
        }

        AdasAtomicButtonId.SEAT_DRIVER -> {
            Box(
                modifier = modifier
                    .clip(buttonShape)
                    .background(cardColor)
                    .clickable(onClick = wrapAction { DriverSeatOverlayWindow.show(context) }),
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    painter = painterResource(R.drawable.ic_seat_memory_btn),
                    contentDescription = "Водительское сиденье",
                    modifier = Modifier
                        .size(if (compact4) 28.dp else 32.dp)
                        .graphicsLayer { scaleX = -1f },
                    colorFilter = ColorFilter.tint(LauncherColors.LeftTextPrimary),
                )
            }
        }

        AdasAtomicButtonId.SEAT_PASSENGER -> {
            Box(
                modifier = modifier
                    .clip(buttonShape)
                    .background(cardColor)
                    .clickable(onClick = wrapAction { PassengerSeatOverlayWindow.show(context) }),
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    painter = painterResource(R.drawable.ic_seat_memory_btn),
                    contentDescription = "Пассажирское сиденье",
                    modifier = Modifier.size(if (compact4) 28.dp else 32.dp),
                    colorFilter = ColorFilter.tint(LauncherColors.LeftTextPrimary),
                )
            }
        }

        AdasAtomicButtonId.SEAT_SETTINGS -> {
            Box(
                modifier = modifier
                    .clip(buttonShape)
                    .background(cardColor)
                    .clickable(onClick = wrapAction { launchMirrorAdjustSettingsEmbedded(context) }),
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    painter = painterResource(R.drawable.ic_settings_sliders),
                    contentDescription = "Настройки сидений и зеркал",
                    modifier = Modifier.size(if (compact4) 24.dp else 28.dp),
                    colorFilter = ColorFilter.tint(LauncherColors.LeftTextPrimary),
                )
            }
        }

        AdasAtomicButtonId.DRV_1,
        AdasAtomicButtonId.DRV_2,
        AdasAtomicButtonId.DRV_3,
        AdasAtomicButtonId.DRV_4,
        AdasAtomicButtonId.DRV_5,
        AdasAtomicButtonId.DRV_6,
        -> {
            val profileIdx = when (atom) {
                AdasAtomicButtonId.DRV_1 -> 1
                AdasAtomicButtonId.DRV_2 -> 2
                AdasAtomicButtonId.DRV_3 -> 3
                AdasAtomicButtonId.DRV_4 -> 4
                AdasAtomicButtonId.DRV_5 -> 5
                else -> 6
            }
            val profiles = rememberLauncherProfiles()
            val activeProfileIndex = rememberActiveLauncherProfileIndex()
            val isProfileBusy by LauncherProfileSwitchCoordinator.isBusyFlow.collectAsStateWithLifecycle()
            val memoryController = rememberSeatMemoryProfileController()
            val profile = profiles.firstOrNull { it.index == profileIdx }
                ?: LauncherProfile(
                    index = profileIdx,
                    fullName = "",
                    shortName = "",
                    iconIndex = 0,
                    memorySlot = LAUNCHER_PROFILE_MEMORY_NONE,
                )
            val isActive = activeProfileIndex == profile.index
            val bg = if (isActive) activeGreen.copy(alpha = 0.25f) else cardColor
            val shortName = resolveProfileShortName(profile.shortName, profile.index)
            val fullName = resolveProfileFullName(context, profile.fullName, profile.index)
            Box(
                modifier = modifier
                    .alpha(if (isProfileBusy) 0.55f else 1f)
                    .clip(buttonShape)
                    .background(bg)
                    .then(
                        if (isActive) {
                            Modifier.border(1.5.dp, activeGreen, buttonShape)
                        } else {
                            Modifier
                        }
                    )
                    .clickable(
                        enabled = !isProfileBusy,
                        onClick = wrapAction { memoryController.applyProfile(profile, fullName) },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(if (compact4) 2.dp else 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Image(
                        painter = painterResource(LauncherProfilesStore.iconResFor(profile.iconIndex)),
                        contentDescription = shortName,
                        modifier = Modifier.size(if (compact4) 17.dp else 22.dp),
                        colorFilter = ColorFilter.tint(LauncherColors.LeftTextPrimary),
                    )
                    Text(
                        text = shortName,
                        color = LauncherColors.LeftTextPrimary,
                        fontWeight = FontWeight.Bold,
                        fontSize = if (compact4) 12.sp else 15.sp,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Clip,
                    )
                }
            }
        }

        AdasAtomicButtonId.CAM_LEFT_RIGHT,
        AdasAtomicButtonId.CAM_FRONT_REAR,
        AdasAtomicButtonId.CAM_360,
        -> {
            val (camMode, iconRes) = when (atom) {
                AdasAtomicButtonId.CAM_LEFT_RIGHT -> CamdWidgetCameraMode.LEFT_RIGHT to R.drawable.ic_camd_widget_left_right
                AdasAtomicButtonId.CAM_FRONT_REAR -> CamdWidgetCameraMode.UP_DOWN to R.drawable.ic_camd_widget_up_down
                else -> CamdWidgetCameraMode.ALL_360 to R.drawable.ic_camd_widget_360
            }
            val activeMode by CamdCameraRepository.activeWidgetCameraMode.collectAsStateWithLifecycle()
            val isActive = activeMode == camMode
            val bgColor = if (isActive) Color(0xFF0284C7).copy(alpha = 0.28f) else cardColor
            val borderColor = if (isActive) Color(0xFF38BDF8) else Color.Transparent
            val tintColor = if (isActive) Color(0xFF38BDF8) else LauncherColors.LeftTextPrimary
            Box(
                modifier = modifier
                    .clip(buttonShape)
                    .background(bgColor)
                    .border(
                        width = if (isActive) 1.5.dp else 0.dp,
                        color = borderColor,
                        shape = buttonShape,
                    )
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = wrapAction { CamdCameraRepository.toggleWidgetCameras(context, camMode) },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    painter = painterResource(iconRes),
                    contentDescription = atom.shortLabel,
                    modifier = Modifier.size(if (compact4) 30.dp else 36.dp),
                    colorFilter = ColorFilter.tint(tintColor),
                )
            }
        }

        AdasAtomicButtonId.DVR_REC -> {
            if (!previewMode) {
                LaunchedEffect(context) { CamdCameraRepository.startStatusPolling(context) }
            }
            val status by CamdCameraRepository.status.collectAsStateWithLifecycle()
            val recState = status.resolveRecIndicatorState()
            val isRecorderOn = recState != CamdRecIndicatorState.OFF
            val recAccentColor = when (recState) {
                CamdRecIndicatorState.ACTIVE -> Color(0xFFEF4444)
                CamdRecIndicatorState.STANDBY -> LauncherColors.AccentBlue
                CamdRecIndicatorState.OFF -> Color.Transparent
            }
            val recBg = if (isRecorderOn) recAccentColor.copy(alpha = 0.22f) else cardColor
            val recIconRes = when (recState) {
                CamdRecIndicatorState.ACTIVE -> R.drawable.ic_camd_rec_active
                CamdRecIndicatorState.STANDBY -> R.drawable.ic_camd_rec_standby
                CamdRecIndicatorState.OFF -> R.drawable.ic_camd_rec_idle
            }
            val recTextColor = when (recState) {
                CamdRecIndicatorState.ACTIVE -> Color(0xFFEF4444)
                CamdRecIndicatorState.STANDBY -> LauncherColors.AccentBlue
                CamdRecIndicatorState.OFF -> LauncherColors.LeftTextPrimary
            }
            Box(
                modifier = modifier
                    .clip(buttonShape)
                    .background(recBg)
                    .border(
                        width = if (isRecorderOn) 1.5.dp else 0.dp,
                        color = recAccentColor,
                        shape = buttonShape,
                    )
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = wrapAction {
                            scope.launch { CamdCameraRepository.setRecorderEnabled(context, !isRecorderOn) }
                        },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Image(
                        painter = painterResource(recIconRes),
                        contentDescription = "REC",
                        modifier = Modifier.size(if (compact4) 18.dp else 24.dp),
                    )
                    Spacer(modifier = Modifier.width(if (compact4) 4.dp else 8.dp))
                    Text(
                        text = "REC",
                        color = recTextColor,
                        fontSize = if (compact4) 14.sp else 19.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }

        AdasAtomicButtonId.DVR_SOS -> {
            val status by CamdCameraRepository.status.collectAsStateWithLifecycle()
            val connected = status as? CamdConnectionStatus.Connected
            val isSosOngoing = connected?.recSos == true
            var localSosSaving by remember { mutableStateOf(false) }
            val showSosActive = isSosOngoing || localSosSaving
            val sosBg = if (showSosActive) Color(0xFFEF4444).copy(alpha = 0.22f) else cardColor
            val sosBorder = if (showSosActive) Color(0xFFEF4444) else Color.Transparent
            val sosIconTint = if (showSosActive) Color(0xFFEF4444) else LauncherColors.LeftTextPrimary
            Box(
                modifier = modifier
                    .clip(buttonShape)
                    .background(sosBg)
                    .border(
                        width = if (showSosActive) 1.5.dp else 0.dp,
                        color = sosBorder,
                        shape = buttonShape,
                    )
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        enabled = previewMode || !showSosActive,
                        onClick = wrapAction {
                            scope.launch {
                                localSosSaving = true
                                CamdCameraRepository.triggerRecorderSos(context)
                                delay(2000L)
                                localSosSaving = false
                            }
                        },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Image(
                        painter = painterResource(R.drawable.ic_camd_sos),
                        contentDescription = "SOS",
                        modifier = Modifier.size(if (compact4) 18.dp else 24.dp),
                        colorFilter = ColorFilter.tint(sosIconTint),
                    )
                    Spacer(modifier = Modifier.width(if (compact4) 4.dp else 8.dp))
                    Text(
                        text = if (showSosActive) "SOS..." else "SOS",
                        color = if (showSosActive) Color(0xFFEF4444) else LauncherColors.LeftTextPrimary,
                        fontSize = if (compact4) 14.sp else 19.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
    }
}

/**
 * Compact preview miniature for settings selector and catalog cards.
 */
@Composable
internal fun CustomAdasPanelMiniature(
    spec: CustomAdasPanelSpec,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val destRev by LauncherDestinationPresetStore.revisionFlow.collectAsStateWithLifecycle()
    val phoneRev by LauncherPhonePresetStore.revisionFlow.collectAsStateWithLifecycle()
    val destPresets = remember(context, destRev) {
        LauncherDestinationPresetStore.loadPresets(context).associateBy { it.id }
    }
    val phonePresets = remember(context, phoneRev) {
        LauncherPhonePresetStore.loadPresets(context).associateBy { it.id }
    }
    val firstPage = spec.pages.getOrNull(spec.defaultPageIndex.coerceIn(0, (spec.pages.size - 1).coerceAtLeast(0)))
        ?: spec.pages.firstOrNull()
    val buttons = firstPage?.buttons.orEmpty().take(MAX_CUSTOM_ADAS_PANEL_BUTTONS)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(22.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        buttons.forEach { btnId ->
            val atom = AdasAtomicButtonId.find(btnId)
            val destPreset = destinationPresetIdFromActionKey(btnId)?.let { destPresets[it] }
            val phonePreset = phonePresetIdFromActionKey(btnId)?.let { phonePresets[it] }
            val label = when {
                atom != null -> atom.shortLabel
                destPreset != null -> destPreset.title
                phonePreset != null -> phonePreset.name
                else -> btnId
            }
            val accent = when {
                destPreset != null -> destinationContentColor(destPreset.colorHue, LauncherThemeState.darkTheme)
                phonePreset != null -> destinationContentColor(phonePreset.colorHue, LauncherThemeState.darkTheme)
                atom == AdasAtomicButtonId.ACC ||
                    atom == AdasAtomicButtonId.NGP ||
                    atom == AdasAtomicButtonId.SMART_ACC ->
                    if (LauncherThemeState.darkTheme) Color(0xFF10B981) else Color(0xFF059669)
                atom == AdasAtomicButtonId.DVR_REC ||
                    atom == AdasAtomicButtonId.DVR_SOS ->
                    NewSettingsDesign.DangerColor
                atom == AdasAtomicButtonId.CAM_360 ->
                    NewSettingsDesign.AccentColor
                else -> NewSettingsDesign.TextPrimaryColor
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(22.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(NewSettingsDesign.resolvedCardElevatedColor())
                    .padding(horizontal = 2.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    color = accent,
                    fontSize = 6.5.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Clip,
                )
            }
        }
    }
}
