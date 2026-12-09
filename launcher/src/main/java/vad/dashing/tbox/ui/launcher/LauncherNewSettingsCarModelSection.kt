package vad.dashing.tbox.ui.launcher

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import vad.dashing.tbox.BackgroundService
import vad.dashing.tbox.CanDataViewModel
import vad.dashing.tbox.R
import vad.dashing.tbox.TboxViewModel
import vad.dashing.tbox.mbcan.MbCanEngineFacade
import vad.dashing.tbox.ui.rememberWrappedOnClick
import kotlin.math.abs
import kotlin.math.roundToInt

private const val NEW_SETTINGS_WINDOW_SWIPE_FULL_RANGE_PX = 220f

private data class NewSettingsWindowGestureFeedback(
    val corner: LauncherWheelCorner,
    val percent: Int,
    val committed: Boolean,
)

private fun LauncherWheelCorner.newSettingsWindowIndex(): Int = when (this) {
    LauncherWheelCorner.FL -> 0
    LauncherWheelCorner.FR -> 1
    LauncherWheelCorner.RL -> 2
    LauncherWheelCorner.RR -> 3
}

/**
 * Interactive 3D car model section for [LauncherNewSettingsScreen].
 * Mirrors the right pane of the legacy vehicle settings (3D car orbit/zoom,
 * tire pressure badges, door badges fallback, swipe window controls, and hidden
 * simulation unlock), rendered directly on the transparent new settings surface
 * without a separate backdrop box behind the car.
 */
@Composable
internal fun NewSettingsCarModelSection(
    canViewModel: CanDataViewModel,
    tboxViewModel: TboxViewModel,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val tboxConnected by tboxViewModel.tboxConnected.collectAsStateWithLifecycle()

    val paintRevision by LauncherAppConfigStore.carPaintRevisionFlow.collectAsStateWithLifecycle()
    val paintId = remember(context, paintRevision) {
        LauncherAppConfigStore.carPaintId(context)
    }

    val settingsOrbit = remember { LauncherSettingsOrbitState() }
    var wheelAnchors by remember { mutableStateOf<Map<LauncherWheelCorner, Offset>>(emptyMap()) }
    var doorAnchors by remember { mutableStateOf<Map<LauncherWheelCorner, Offset>>(emptyMap()) }
    var windowFeedback by remember { mutableStateOf<NewSettingsWindowGestureFeedback?>(null) }
    var bodyRigAvailable by remember { mutableStateOf(false) }
    var isModelMounted by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        LauncherVehicleBodyRepository.ensurePolling()
        // Defer mounting slightly so section crossfade settles smoothly.
        delay(150L)
        isModelMounted = true
    }

    val vehicleBody by LauncherVehicleBodyRepository.state.collectAsStateWithLifecycle()
    val tiresReal by LauncherTireRepository.state.collectAsStateWithLifecycle()
    val tirePressureConfigRevision by LauncherAppConfigStore.tirePressureConfigRevisionFlow
        .collectAsStateWithLifecycle()
    val tirePressureAlwaysInSettings = remember(context, tirePressureConfigRevision) {
        LauncherAppConfigStore.tirePressureAlwaysInSettings(context)
    }
    val tirePressureOnlyLow = remember(context, tirePressureConfigRevision) {
        LauncherAppConfigStore.tirePressureOnlyLow(context)
    }
    val tirePressureLowThreshold = remember(context, tirePressureConfigRevision) {
        LauncherAppConfigStore.tirePressureLowThreshold(context)
    }
    val tirePressureInertiaEnabled = remember(context, tirePressureConfigRevision) {
        LauncherAppConfigStore.tirePressureInertiaAnimationEnabled(context)
    }
    val tirePressureBadgeShape = remember(context, tirePressureConfigRevision) {
        LauncherAppConfigStore.tirePressureBadgeShape(context)
    }
    val tirePressureShowHundredths = remember(context, tirePressureConfigRevision) {
        LauncherAppConfigStore.tirePressureShowHundredths(context)
    }
    val tirePressureShowTemperature = remember(context, tirePressureConfigRevision) {
        LauncherAppConfigStore.tirePressureShowTemperature(context)
    }
    val tireLowTempAlertEnabled = remember(context, tirePressureConfigRevision) {
        LauncherAppConfigStore.tireLowTempAlertEnabled(context)
    }

    val simulate = LauncherDevVehicleState.simulateEnabled
    val effectiveBody = if (simulate) LauncherDevVehicleState.bodyState() else vehicleBody
    val wheelsPressure by canViewModel.wheelsPressure.collectAsStateWithLifecycle()
    val wheelsTemperature by canViewModel.wheelsTemperature.collectAsStateWithLifecycle()
    val mergedTires = remember(tiresReal, wheelsPressure, wheelsTemperature) {
        mergeTireStateWithCanData(tiresReal, wheelsPressure, wheelsTemperature)
    }
    val effectiveTires = LauncherDevVehicleState.tireStateOrNull() ?: mergedTires
    val motion = rememberLauncherVehicleMotion(tboxConnected, canViewModel)
    val steer = rememberLauncherVisualSteer(motion)
    val rig = LauncherCarRigState(
        doorFlOpen = effectiveBody.doorFlOpen,
        doorFrOpen = effectiveBody.doorFrOpen,
        doorRlOpen = effectiveBody.doorRlOpen,
        doorRrOpen = effectiveBody.doorRrOpen,
        tailgateOpen = effectiveBody.tailgateOpen,
        speedKmh = motion.speedKmh,
        steeringDeg = steer,
    )

    val setWindowPosition: (LauncherWheelCorner, Int) -> Unit = { corner, position ->
        context.applicationContext.startService(
            Intent(context.applicationContext, BackgroundService::class.java).apply {
                action = BackgroundService.ACTION_MBCAN_COMMAND
                putExtra(
                    BackgroundService.EXTRA_MBCAN_COMMAND_TYPE,
                    BackgroundService.MBCAN_COMMAND_SET_WINDOW,
                )
                putExtra(BackgroundService.EXTRA_MBCAN_PROPERTY_ID, corner.newSettingsWindowIndex())
                putExtra(BackgroundService.EXTRA_MBCAN_VALUE, position)
            },
        )
    }

    LaunchedEffect(windowFeedback) {
        val feedback = windowFeedback ?: return@LaunchedEffect
        if (!feedback.committed) return@LaunchedEffect
        delay(1_500L)
        if (windowFeedback == feedback) windowFeedback = null
    }

    val modelGestureModifier = Modifier
        .fillMaxSize()
        .pointerInput(settingsOrbit) {
            awaitEachGesture {
                val firstDown = awaitFirstDown(requireUnconsumed = false)
                settingsOrbit.beginInteraction()
                LauncherCar3DModelTrigger.notifySettingsOrbit()
                val velocityTracker = VelocityTracker()
                velocityTracker.addPosition(firstDown.uptimeMillis, firstDown.position)
                val selectedWindow = doorAnchors.minByOrNull { (_, anchor) ->
                    val dx = anchor.x - firstDown.position.x
                    val dy = anchor.y - firstDown.position.y
                    dx * dx + dy * dy
                }?.takeIf { (_, anchor) ->
                    val dx = anchor.x - firstDown.position.x
                    val dy = anchor.y - firstDown.position.y
                    dx * dx + dy * dy <= 140f * 140f
                }?.key
                val startWindowPercent = selectedWindow?.let { corner ->
                    MbCanEngineFacade.readWindowPosition(corner.newSettingsWindowIndex())
                }
                var multiTouchSeen = false
                var totalPan = Offset.Zero
                var windowSwipe = false
                var rotationSwipe = selectedWindow == null
                try {
                    do {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val pressedPointers = event.changes.count { it.pressed }
                        when {
                            pressedPointers >= 2 -> {
                                multiTouchSeen = true
                                windowSwipe = false
                                rotationSwipe = false
                                windowFeedback = null
                                val zoom = event.calculateZoom()
                                settingsOrbit.multiplyScale(zoom)
                                LauncherCar3DModelTrigger.notifySettingsOrbit()
                            }

                            pressedPointers == 1 && !multiTouchSeen -> {
                                val pan = event.calculatePan()
                                totalPan += pan
                                event.changes.forEach { change ->
                                    if (change.pressed) {
                                        velocityTracker.addPosition(
                                            change.uptimeMillis,
                                            change.position,
                                        )
                                    }
                                }
                                if (selectedWindow != null && !windowSwipe && !rotationSwipe) {
                                    if (abs(totalPan.y) > 12f && abs(totalPan.y) > abs(totalPan.x) * 1.2f) {
                                        windowSwipe = true
                                    } else if (abs(totalPan.x) > 12f && abs(totalPan.x) > abs(totalPan.y) * 1.2f) {
                                        rotationSwipe = true
                                        windowFeedback = null
                                    }
                                }
                                if (selectedWindow != null && windowSwipe) {
                                    val start = startWindowPercent
                                        ?: if (totalPan.y >= 0f) 0 else 100
                                    val target = (
                                        start + totalPan.y / NEW_SETTINGS_WINDOW_SWIPE_FULL_RANGE_PX * 100f
                                        ).roundToInt().coerceIn(0, 100)
                                    windowFeedback = NewSettingsWindowGestureFeedback(
                                        corner = selectedWindow,
                                        percent = target,
                                        committed = false,
                                    )
                                }
                                if (rotationSwipe) {
                                    settingsOrbit.addYaw(pan.x / SETTINGS_YAW_PX_PER_DEG)
                                    LauncherCar3DModelTrigger.notifySettingsOrbit()
                                }
                            }
                        }

                        event.changes.forEach { change ->
                            if (change.positionChanged()) change.consume()
                        }
                    } while (event.changes.any { it.pressed })
                } finally {
                    settingsOrbit.endInteraction()
                    if (rotationSwipe) {
                        settingsOrbit.applyFlingFromPxVelocity(velocityTracker.calculateVelocity().x)
                        LauncherCar3DModelTrigger.notifySettingsOrbit()
                    }
                }
                if (
                    selectedWindow != null &&
                    windowSwipe &&
                    !multiTouchSeen &&
                    abs(totalPan.y) >= 25f
                ) {
                    val target = windowFeedback?.percent ?: startWindowPercent
                    if (target != null) {
                        setWindowPosition(
                            selectedWindow,
                            target,
                        )
                        windowFeedback = NewSettingsWindowGestureFeedback(
                            corner = selectedWindow,
                            percent = target,
                            committed = true,
                        )
                    }
                } else if (windowFeedback?.committed != true) {
                    windowFeedback = null
                }
            }
        }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(NewSettingsDesign.ContentSectionSpacing),
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentAlignment = Alignment.Center,
        ) {
            if (isModelMounted) {
                LauncherCar3DModel(
                    rigState = rig,
                    speedKmh = motion.speedKmh,
                    steeringDeg = steer,
                    steerPreview = motion.steerPreviewActive,
                    modelRevision = 0,
                    paintRevision = paintRevision,
                    paintId = paintId,
                    showRoad = false,
                    settingsView = true,
                    settingsProgress = 1f,
                    settingsOrbit = settingsOrbit,
                    onWheelAnchorsChanged = { wheelAnchors = it },
                    onDoorAnchorsChanged = { doorAnchors = it },
                    onBodyRigAvailabilityChanged = { bodyRigAvailable = it },
                    // Keep TextureView compositing + transparent clearColor so tire badges and
                    // the new settings translucent backdrop remain visible behind/above the model.
                    textureSurface = true,
                    transparentBackground = true,
                    modifier = Modifier.fillMaxSize(),
                )
            }

            val showBadgesInSettings = tirePressureAlwaysInSettings ||
                effectiveTires.hasAttention(tirePressureLowThreshold, tireLowTempAlertEnabled)
            val showAllInSettings = tirePressureAlwaysInSettings || !tirePressureOnlyLow

            if (showBadgesInSettings) {
                LauncherTireBadges(
                    state = effectiveTires,
                    wheelAnchorsPx = wheelAnchors,
                    showAll = showAllInSettings,
                    lowPressureThreshold = tirePressureLowThreshold,
                    allowLowTempNotification = tireLowTempAlertEnabled,
                    speedKmh = motion.speedKmh,
                    steerAngleDeg = steer,
                    isRearView = true,
                    inertiaEnabled = tirePressureInertiaEnabled,
                    badgeShape = tirePressureBadgeShape,
                    showHundredths = tirePressureShowHundredths,
                    showTemperature = tirePressureShowTemperature,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            if (!bodyRigAvailable) {
                LauncherDoorBadges(
                    body = effectiveBody,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            windowFeedback?.let { feedback ->
                LauncherNewSettingsWindowGestureFeedback(
                    feedback = feedback,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 16.dp),
                )
            }
            // Dedicated topmost touch layer keeps SceneView from intercepting pinch/orbit/window swipes.
            Box(modifier = modelGestureModifier)
        }

        NewSettingsCarColorPickerBar(
            selectedPaintId = paintId,
            onSelectPaint = { optionId ->
                LauncherAppConfigStore.setCarPaintId(context, optionId)
            },
        )
    }
}

@Composable
private fun NewSettingsCarColorPickerBar(
    selectedPaintId: String,
    onSelectPaint: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(NewSettingsDesign.CardCornerRadius))
            .background(NewSettingsDesign.resolvedCardColor())
            .padding(
                horizontal = NewSettingsDesign.CardPadding,
                vertical = 10.dp,
            ),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(R.string.launcher_paint_picker_title),
            color = NewSettingsDesign.TextPrimaryColor,
            fontSize = NewSettingsDesign.ControlLabelSize,
            fontWeight = FontWeight.Medium,
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LauncherCarPaint.options.forEach { option ->
                val selected = option.id == selectedPaintId
                val swatch = Color(option.colorArgb)
                val optionLabel = stringResource(option.labelRes)
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(swatch)
                        .border(
                            width = if (selected) 2.5.dp else 1.dp,
                            color = if (selected) {
                                NewSettingsDesign.AccentColor
                            } else {
                                NewSettingsDesign.BorderColor
                            },
                            shape = CircleShape,
                        )
                        .semantics {
                            contentDescription = optionLabel
                            role = Role.Button
                        }
                        .clickable(
                            onClick = rememberWrappedOnClick {
                                onSelectPaint(option.id)
                            },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    if (selected) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(Color.White),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LauncherNewSettingsWindowGestureFeedback(
    feedback: NewSettingsWindowGestureFeedback,
    modifier: Modifier = Modifier,
) {
    val windowLabel = when (feedback.corner) {
        LauncherWheelCorner.FL -> stringResource(R.string.new_settings_window_fl)
        LauncherWheelCorner.FR -> stringResource(R.string.new_settings_window_fr)
        LauncherWheelCorner.RL -> stringResource(R.string.new_settings_window_rl)
        LauncherWheelCorner.RR -> stringResource(R.string.new_settings_window_rr)
    }
    Column(
        modifier = modifier
            .width(210.dp)
            .clip(RoundedCornerShape(NewSettingsDesign.CardCornerRadius))
            .background(NewSettingsDesign.CardColor.copy(alpha = 0.94f))
            .border(
                width = 1.dp,
                color = NewSettingsDesign.AccentColor.copy(alpha = 0.55f),
                shape = RoundedCornerShape(NewSettingsDesign.CardCornerRadius),
            )
            .padding(horizontal = 13.dp, vertical = 9.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = windowLabel,
                color = NewSettingsDesign.TextPrimaryColor,
                fontSize = NewSettingsDesign.HelperTextSize,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "${feedback.percent}%",
                color = NewSettingsDesign.AccentColor,
                fontSize = NewSettingsDesign.HelperTextSize,
                fontWeight = FontWeight.Bold,
            )
        }
        Box(
            modifier = Modifier
                .padding(top = 7.dp)
                .fillMaxWidth()
                .height(4.5.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(NewSettingsDesign.BorderColor),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(feedback.percent / 100f)
                    .height(4.5.dp)
                    .background(NewSettingsDesign.AccentColor),
            )
        }
    }
}
