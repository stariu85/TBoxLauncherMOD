package vad.dashing.tbox.ui.launcher

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import vad.dashing.tbox.CanDataViewModel
import vad.dashing.tbox.MIRROR_FOLD_SWITCH_VALUE_FOLD
import vad.dashing.tbox.MirrorFoldLastCommandStore
import vad.dashing.tbox.R
import vad.dashing.tbox.ui.sendOpenCloseTrunk
import vad.dashing.tbox.ui.sendToggleMirrorFold

private val ButtonHeight = 60.dp

/**
 * Vehicle Body Controls Panel at the bottom of the ADAS zone:
 * Page 0:
 *   1. Trunk Button (long-click opens/closes trunk if gear is 'P', else warns "Переключите передачу в P")
 *   2. Windows Button (single tap to close all, double tap to open all, sent sequentially with 1s delay)
 * Page 2 (Swipe Left):
 *   1. Driver Seat Adjustment Button (opens DriverSeatOverlayWindow)
 *   2. Stock Seat & Mirror Adjustment Settings Button (opens RearviewMirrorAngleAdjustmentDialogActivity)
 *   3. Passenger Seat Adjustment Button (opens PassengerSeatOverlayWindow)
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LauncherVehicleBodyControlsBar(
    activeGear: Char?,
    onShowTrunkParkWarning: () -> Unit,
    modifier: Modifier = Modifier,
    reportSubPanel: Boolean = true,
    initialPage: Int = 1,
) {
    val profiles = rememberLauncherProfiles()
    val memoryController = rememberSeatMemoryProfileController()
    val pagerState = rememberPagerState(initialPage = initialPage) { 4 }
    LaunchedEffect(initialPage) {
        if (pagerState.currentPage != initialPage) {
            pagerState.scrollToPage(initialPage)
        }
    }
    LaunchedEffect(pagerState.currentPage, reportSubPanel) {
        if (reportSubPanel) {
            val visibleSub = when (pagerState.currentPage) {
                0 -> "body_controls_trunk"
                1, 2 -> "body_controls_seat_memory"
                3 -> "body_controls_seats"
                else -> "body_controls_seat_memory"
            }
            LauncherAppConfigStore.setVisibleSubPanel("body_controls", visibleSub)
        }
    }

    HorizontalPager(
        state = pagerState,
        modifier = modifier
            .fillMaxWidth()
            .height(ButtonHeight),
    ) { page ->
        when (page) {
            0 -> {
                // Page 0 (Swipe Right from Central): Trunk & Windows buttons
                LauncherTrunkWindowsMirrorFoldBar(
                    activeGear = activeGear,
                    onShowTrunkParkWarning = onShowTrunkParkWarning,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            1 -> {
                // Page 1 (Central): Driver profiles DRV1..DRV3
                LauncherSeatMemoryPresetsPage(
                    pageIndex = 0,
                    profiles = profiles,
                    memoryController = memoryController,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            2 -> {
                // Page 2 (Swipe Left from profiles): Driver profiles DRV4..DRV6
                LauncherSeatMemoryPresetsPage(
                    pageIndex = 1,
                    profiles = profiles,
                    memoryController = memoryController,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            else -> {
                // Page 3 (Swipe Left again): Driver seat, stock settings, and passenger seat buttons
                LauncherSeatAdjustmentButtonsRow(
                    cornerRadius = rememberFloatingScaledCornerRadius(16.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
internal fun LauncherSeatAdjustmentButtonsRow(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = rememberFloatingScaledCornerRadius(16.dp),
) {
    val context = LocalContext.current
    val cardColor = rememberLeftPanelCardColor()
    val buttonShape = RoundedCornerShape(cornerRadius)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(ButtonHeight),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Button 1 (Weight 1f): Driver Seat Adjustment Button
        Box(
            modifier = Modifier
                .weight(1f)
                .height(ButtonHeight)
                .clip(buttonShape)
                .background(cardColor)
                .clickable { DriverSeatOverlayWindow.show(context) },
            contentAlignment = Alignment.Center,
        ) {
            Image(
                painter = painterResource(R.drawable.ic_seat_memory_btn),
                contentDescription = "Регулировка водительского сиденья",
                modifier = Modifier
                    .size(32.dp)
                    .graphicsLayer { scaleX = -1f },
                colorFilter = ColorFilter.tint(LauncherColors.LeftTextPrimary),
            )
        }

        // Button 2 (Weight 1f): Stock Seat & Mirror Settings Button
        Box(
            modifier = Modifier
                .weight(1f)
                .height(ButtonHeight)
                .clip(buttonShape)
                .background(cardColor)
                .clickable { launchMirrorAdjustSettingsEmbedded(context) },
            contentAlignment = Alignment.Center,
        ) {
            Image(
                painter = painterResource(R.drawable.ic_settings_sliders),
                contentDescription = "Настройки",
                modifier = Modifier.size(28.dp),
                colorFilter = ColorFilter.tint(LauncherColors.LeftTextPrimary),
            )
        }

        // Button 3 (Weight 1f): Passenger Seat Adjustment Button
        Box(
            modifier = Modifier
                .weight(1f)
                .height(ButtonHeight)
                .clip(buttonShape)
                .background(cardColor)
                .clickable { PassengerSeatOverlayWindow.show(context) },
            contentAlignment = Alignment.Center,
        ) {
            Image(
                painter = painterResource(R.drawable.ic_seat_memory_btn),
                contentDescription = "Регулировка пассажирского сиденья",
                modifier = Modifier.size(32.dp),
                colorFilter = ColorFilter.tint(LauncherColors.LeftTextPrimary),
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LauncherSeatMemoryPresetsBar(
    modifier: Modifier = Modifier,
) {
    val profiles = rememberLauncherProfiles()
    val memoryController = rememberSeatMemoryProfileController()
    val pagerState = rememberPagerState(initialPage = 0) { 2 }

    HorizontalPager(
        state = pagerState,
        modifier = modifier
            .fillMaxWidth()
            .height(ButtonHeight),
    ) { page ->
        LauncherSeatMemoryPresetsPage(
            pageIndex = page,
            profiles = profiles,
            memoryController = memoryController,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
internal fun LauncherSeatMemoryPresetsPage(
    pageIndex: Int,
    profiles: List<LauncherProfile>,
    memoryController: SeatMemoryProfileController,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val cardColor = rememberLeftPanelCardColor()
    val activeGreen = Color(0xFF10B981)
    val activeProfileIndex = rememberActiveLauncherProfileIndex()
    val isProfileBusy by LauncherProfileSwitchCoordinator.isBusyFlow.collectAsStateWithLifecycle()
    val pageProfiles = profiles.drop(pageIndex * 3).take(3)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(ButtonHeight),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        pageProfiles.forEach { profile ->
            val isActive = activeProfileIndex == profile.index
            val bg = if (isActive) activeGreen.copy(alpha = 0.25f) else cardColor
            val border = if (isActive) activeGreen else Color.Transparent
            val shortName = resolveProfileShortName(profile.shortName, profile.index)
            val fullName = resolveProfileFullName(context, profile.fullName, profile.index)

            val profileShape = RoundedCornerShape(rememberFloatingScaledCornerRadius(16.dp))
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(ButtonHeight)
                    .alpha(if (isProfileBusy) 0.55f else 1f)
                    .clip(profileShape)
                    .background(bg)
                    .then(
                        if (isActive) {
                            Modifier.border(1.5.dp, border, profileShape)
                        } else {
                            Modifier
                        }
                    )
                    .clickable(enabled = !isProfileBusy) {
                        memoryController.applyProfile(profile, fullName)
                    },
                contentAlignment = Alignment.Center,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Image(
                        painter = painterResource(
                            LauncherProfilesStore.iconResFor(profile.iconIndex)
                        ),
                        contentDescription = shortName,
                        modifier = Modifier.size(22.dp),
                        colorFilter = ColorFilter.tint(LauncherColors.LeftTextPrimary),
                    )
                    Text(
                        text = shortName,
                        color = LauncherColors.LeftTextPrimary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LauncherTrunkWindowsMirrorFoldBar(
    activeGear: Char?,
    onShowTrunkParkWarning: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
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

    val cardColor = rememberLeftPanelCardColor()
    val barButtonShape = RoundedCornerShape(rememberFloatingScaledCornerRadius(16.dp))
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(ButtonHeight),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Slot 1: Trunk Button (Long press to open/close trunk)
        Box(
            modifier = Modifier
                .weight(1f)
                .height(ButtonHeight)
                .clip(barButtonShape)
                .background(cardColor)
                .combinedClickable(
                    onClick = {
                        if (!isTrunkOpenAllowed(context, activeGear)) {
                            onShowTrunkParkWarning()
                        }
                    },
                    onLongClick = {
                        if (isTrunkOpenAllowed(context, activeGear)) {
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
                modifier = Modifier.size(40.dp),
                colorFilter = ColorFilter.tint(LauncherColors.LeftTextPrimary),
            )
        }

        // Slot 2: Windows Button (Single tap to close all, double tap to open all)
        val activeGreen = Color(0xFF10B981)
        val windowsBg = if (isOperatingWindows) activeGreen.copy(alpha = 0.25f) else cardColor
        val windowsBorder = if (isOperatingWindows) activeGreen else Color.Transparent

        Box(
            modifier = Modifier
                .weight(1f)
                .height(ButtonHeight)
                .clip(barButtonShape)
                .background(windowsBg)
                .then(
                    if (isOperatingWindows) {
                        Modifier.border(1.5.dp, windowsBorder, barButtonShape)
                    } else {
                        Modifier
                    }
                )
                .pointerInput(Unit) {
                    detectTapGestures(
                        onTap = {
                            triggerWindowsCommand(0)
                        },
                        onDoubleTap = {
                            triggerWindowsCommand(100)
                        },
                    )
                },
            contentAlignment = Alignment.Center,
        ) {
            Image(
                painter = painterResource(R.drawable.ic_car_window),
                contentDescription = "Окна",
                modifier = Modifier.size(36.dp),
                colorFilter = ColorFilter.tint(
                    if (isOperatingWindows) activeGreen else LauncherColors.LeftTextPrimary,
                ),
            )
        }

        // Slot 3: Mirror Folding Button
        val mirrorFoldVal = MirrorFoldLastCommandStore.readLastValue()
        val isMirrorFolded = mirrorFoldVal == MIRROR_FOLD_SWITCH_VALUE_FOLD
        val mirrorBg = if (isMirrorFolded) activeGreen.copy(alpha = 0.25f) else cardColor
        val mirrorBorder = if (isMirrorFolded) activeGreen else Color.Transparent

        Box(
            modifier = Modifier
                .weight(1f)
                .height(ButtonHeight)
                .clip(barButtonShape)
                .background(mirrorBg)
                .then(
                    if (isMirrorFolded) {
                        Modifier.border(1.5.dp, mirrorBorder, barButtonShape)
                    } else {
                        Modifier
                    }
                )
                .clickable {
                    sendToggleMirrorFold(context)
                },
            contentAlignment = Alignment.Center,
        ) {
            Image(
                painter = painterResource(R.drawable.ic_launcher_mirror),
                contentDescription = "Складывание зеркал",
                modifier = Modifier.size(36.dp),
                colorFilter = ColorFilter.tint(
                    if (isMirrorFolded) activeGreen else LauncherColors.LeftTextPrimary,
                ),
            )
        }
    }
}

private enum class SmartPanelView {
    SeatPresets,   // Driver Seat Memory Presets (DRV1, DRV2, DRV3)
    CruiseControl, // ACC Speed Presets
    TrunkWindows,  // Trunk, Windows & Mirror Fold
}

@Composable
fun LauncherSmartPanel(
    activeGear: Char?,
    canViewModel: CanDataViewModel,
    adas: LauncherAdasState,
    onShowTrunkParkWarning: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var wasInDrive by remember { mutableStateOf(activeGear == 'D' || activeGear == 'M') }
    var currentView by remember {
        mutableStateOf(
            if (activeGear == 'D' || activeGear == 'M') SmartPanelView.CruiseControl else SmartPanelView.SeatPresets
        )
    }

    LaunchedEffect(activeGear) {
        if (activeGear == 'D' || activeGear == 'M') {
            wasInDrive = true
            currentView = SmartPanelView.CruiseControl
        } else if (activeGear == 'P') {
            if (wasInDrive) {
                currentView = SmartPanelView.TrunkWindows
            }
            wasInDrive = false
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(ButtonHeight),
        contentAlignment = Alignment.Center,
    ) {
        SyncedAnimatedContent(
            targetState = currentView,
            durationMillis = 220,
            tickDivisor = 1,
            keepFullRate = true,
        ) { view ->
            when (view) {
                SmartPanelView.SeatPresets -> {
                    LauncherVehicleBodyControlsBar(
                        activeGear = activeGear,
                        onShowTrunkParkWarning = onShowTrunkParkWarning,
                        initialPage = 1,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                SmartPanelView.CruiseControl -> {
                    LauncherAssistAndPresetsPanel(
                        canViewModel = canViewModel,
                        adas = adas,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                SmartPanelView.TrunkWindows -> {
                    LauncherVehicleBodyControlsBar(
                        activeGear = activeGear,
                        onShowTrunkParkWarning = onShowTrunkParkWarning,
                        initialPage = 0,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}
