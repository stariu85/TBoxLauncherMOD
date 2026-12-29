package vad.dashing.tbox.ui.launcher

import android.Manifest
import android.app.ActivityManager
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.location.GnssStatus
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.widget.Toast
import androidx.compose.animation.core.LinearEasing
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import vad.dashing.tbox.CanDataViewModel
import vad.dashing.tbox.HeadUnitCanMode
import vad.dashing.tbox.LocValues
import vad.dashing.tbox.R
import vad.dashing.tbox.TboxViewModel
import vad.dashing.tbox.mbcan.MbCanSignal
import vad.dashing.tbox.mbcan.UniversalCanRepository
import vad.dashing.tbox.mbcan.isWirelessChargingActive
import vad.dashing.tbox.tbm.TbmConnectionState
import vad.dashing.tbox.CanDataRepository
import vad.dashing.tbox.tbm.TbmRepositoryProvider
import vad.dashing.tbox.ui.theme.tboxCaption
import vad.dashing.tbox.valueToString
import androidx.compose.ui.zIndex
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt
import vad.dashing.tbox.ui.LIGHT_CONTROL_AUTO
import vad.dashing.tbox.ui.LIGHT_CONTROL_LOW_BEAM
import vad.dashing.tbox.MIRROR_FOLD_SWITCH_VALUE_FOLD
import vad.dashing.tbox.MirrorFoldLastCommandStore
import vad.dashing.tbox.ui.LIGHT_CONTROL_OFF
import vad.dashing.tbox.ui.LIGHT_CONTROL_POSITION
import vad.dashing.tbox.ui.sendCycleHeadlightsSwitch
import vad.dashing.tbox.ui.sendOpenCloseTrunk
import vad.dashing.tbox.ui.sendToggleAvh
import vad.dashing.tbox.ui.sendToggleEscOff
import vad.dashing.tbox.ui.sendToggleHdc
import vad.dashing.tbox.ui.sendToggleMirrorFold
import vad.dashing.tbox.ui.sendToggleParkingRadar
import vad.dashing.tbox.ui.sendToggleRearFogLight
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import androidx.compose.ui.platform.LocalLocale

private val StatusIconTint: Color
    get() = LauncherColors.contentColor(
        if (LauncherThemeState.darkTheme) Color(0xFFB0B7C0) else Color(0xFF5C6675),
    )
private val IndicatorIconTint: Color
    get() = LauncherColors.contentColor(
        if (LauncherThemeState.darkTheme) Color(0xFFB0B7C0) else Color(0xFF5C6675),
    )

private fun isSpacer(itemId: String): Boolean = itemId == "spacer" || itemId.startsWith("spacer")
private fun isSpacerSmall(itemId: String): Boolean = itemId == "spacer_small" || itemId.startsWith("spacer_small")

private fun isTimeSignalIndicator(itemId: String): Boolean = itemId in setOf("time", "date", "connectivity")

private fun isStandardIndicator(itemId: String): Boolean = itemId in setOf(
    "temp", "inside_temp", "combined_temp", "engine_temp", "gearbox_temp", "manual_gear", "fuel", "avg_fuel", "instant_fuel", "trip_cost", "trip_duration", "trip_distance", "air_quality", "voltage", "cpu", "ram", "gps", "maintenance", "vehicle_status", "camd_rec", "active_profile"
)

private enum class TopBarGroupType {
    StandardIndicator,
    TimeSignalIndicator,
    Button,
}

private fun getGroupType(itemId: String): TopBarGroupType = when {
    isTimeSignalIndicator(itemId) -> TopBarGroupType.TimeSignalIndicator
    isStandardIndicator(itemId) -> TopBarGroupType.StandardIndicator
    else -> TopBarGroupType.Button
}

private suspend fun PointerInputScope.detectTopBarPickerLongPress(
    topBarHeightDp: Int,
    context: Context,
    toRightSide: Boolean,
) {
    val cancelThresholdPx = with(density) { 30.dp.toPx() }
    val holdDurationMs = 2000L

    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val startPosition = down.position

        var cancelledOrReleased = false
        val result = withTimeoutOrNull(holdDurationMs) {
            while (true) {
                val event = awaitPointerEvent()
                val currentChange = event.changes.firstOrNull { it.id == down.id }
                if (currentChange == null || !currentChange.pressed) {
                    cancelledOrReleased = true
                    break
                }
                val dist = (currentChange.position - startPosition).getDistance()
                if (dist > cancelThresholdPx) {
                    cancelledOrReleased = true
                    break
                }
            }
        }

        if (result == null && !cancelledOrReleased) {
            LauncherTopBarPickerOverlayWindow.show(
                context = context,
                topBarHeightDp = topBarHeightDp,
                onSelectItem = { itemId ->
                    LauncherAppConfigStore.addTopBarItem(context, itemId, toRightSide = toRightSide)
                },
                onDismiss = {},
            )
        }
    }
}

private suspend fun PointerInputScope.detectDraggableTopBarItem(
    density: Density,
    topBarHeightDp: Int,
    context: Context,
    index: Int,
    totalCount: Int,
    isRightSide: Boolean,
    getItemWidthPx: () -> Float,
    onDragStateChange: (Boolean) -> Unit,
    onReorder: (fromIndex: Int, toIndex: Int) -> Unit,
    onMoveSide: () -> Unit,
    onRemove: () -> Unit,
    onOffsetChange: (Float, Float) -> Unit,
) {
    val dragHoldDurationMs = 1000L
    val pickerHoldDurationMs = 2000L
    val maxSlopBeforeHoldPx = with(density) { 10.dp.toPx() }
    val cancelPickerThresholdPx = with(density) { 30.dp.toPx() }
    val removeThresholdPx = with(density) { 20.dp.toPx() }

    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val startTime = SystemClock.uptimeMillis()

        var isDragUnlocked = false
        var isDragging = false
        var holdCancelled = false
        var pickerTriggered = false
        var pickerCancelled = false

        var currentOffsetX = 0f
        var currentOffsetY = 0f
        var totalMovedDist = 0f

        val holdResult = withTimeoutOrNull(dragHoldDurationMs) {
            while (true) {
                val event = awaitPointerEvent()
                val change = event.changes.firstOrNull { it.id == down.id }
                if (change == null || !change.pressed) {
                    holdCancelled = true
                    break
                }

                val dragDelta = change.positionChange()
                totalMovedDist += dragDelta.getDistance()

                if (totalMovedDist > maxSlopBeforeHoldPx) {
                    holdCancelled = true
                    break
                }
            }
        }

        if (holdResult == null && !holdCancelled) {
            isDragUnlocked = true
            isDragging = true
            onDragStateChange(true)
        }

        while (isDragging || (!holdCancelled && !isDragUnlocked)) {
            val event = awaitPointerEvent()
            val change = event.changes.firstOrNull { it.id == down.id }
            if (change == null || !change.pressed) {
                break
            }

            val dragDelta = change.positionChange()
            totalMovedDist += dragDelta.getDistance()

            val elapsed = SystemClock.uptimeMillis() - startTime

            if (!isDragUnlocked && totalMovedDist > maxSlopBeforeHoldPx) {
                holdCancelled = true
                break
            }

            if (!isDragUnlocked && !holdCancelled && elapsed >= dragHoldDurationMs) {
                isDragUnlocked = true
                isDragging = true
                onDragStateChange(true)
            }

            if (isDragging) {
                change.consume()
                currentOffsetX += dragDelta.x
                currentOffsetY += dragDelta.y
                onOffsetChange(currentOffsetX, currentOffsetY)

                if (totalMovedDist > cancelPickerThresholdPx || abs(currentOffsetX) > maxSlopBeforeHoldPx || abs(currentOffsetY) > maxSlopBeforeHoldPx) {
                    pickerCancelled = true
                }
            }

            if (!pickerTriggered && !pickerCancelled && !holdCancelled) {
                if (elapsed >= pickerHoldDurationMs) {
                    pickerTriggered = true
                    LauncherTopBarPickerOverlayWindow.show(
                        context = context,
                        topBarHeightDp = topBarHeightDp,
                        onSelectItem = { itemId ->
                            LauncherAppConfigStore.addTopBarItem(context, itemId, toRightSide = isRightSide)
                        },
                        onDismiss = {},
                    )
                }
            }
        }

        if (isDragging) {
            onDragStateChange(false)
            val shouldRemove = currentOffsetY > removeThresholdPx
            if (shouldRemove) {
                onRemove()
            } else {
                val itemWidthPx = getItemWidthPx()
                val spacingPx = with(density) { 14.dp.toPx() }
                val stepWidthPx = if (itemWidthPx > 0f) itemWidthPx + spacingPx else with(density) { 50.dp.toPx() }
                val gapThresholdPx = with(density) { 150.dp.toPx() }

                val shouldMoveSide = if (isRightSide) {
                    val distToStartPx = index * stepWidthPx + gapThresholdPx
                    currentOffsetX < -distToStartPx
                } else {
                    val distToEndPx = (totalCount - 1 - index) * stepWidthPx + gapThresholdPx
                    currentOffsetX > distToEndPx
                }

                if (shouldMoveSide) {
                    onMoveSide()
                } else if (abs(currentOffsetX) > itemWidthPx * 0.3f) {
                    val offsetSlots = (currentOffsetX / stepWidthPx).roundToInt()
                    val targetIndex = (index + offsetSlots).coerceIn(0, totalCount - 1)
                    if (targetIndex != index) {
                        onReorder(index, targetIndex)
                    }
                }
            }
            onOffsetChange(0f, 0f)
        }
    }
}

private data class TopBarGroup(
    val type: TopBarGroupType,
    val items: List<Pair<Int, String>>,
)

private fun groupTopBarItems(items: List<String>): List<TopBarGroup> {
    if (items.isEmpty()) return emptyList()
    val result = mutableListOf<TopBarGroup>()
    var currentType = getGroupType(items[0])
    var currentGroup = mutableListOf<Pair<Int, String>>()

    items.forEachIndexed { index, itemId ->
        val itemType = getGroupType(itemId)
        if (itemType == currentType) {
            currentGroup.add(index to itemId)
        } else {
            result.add(TopBarGroup(currentType, currentGroup))
            currentGroup = mutableListOf(index to itemId)
            currentType = itemType
        }
    }
    if (currentGroup.isNotEmpty()) {
        result.add(TopBarGroup(currentType, currentGroup))
    }
    return result
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun LauncherTopHeaderBar(
    canViewModel: CanDataViewModel,
    tboxViewModel: TboxViewModel,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var isAnyItemDragging by remember { mutableStateOf(false) }
    val isPickerOverlayShowing = LauncherTopBarPickerOverlayWindow.isShowingState.value
    val isSpacerHighlighted = isAnyItemDragging || isPickerOverlayShowing

    val topBarLeftIndicatorsRevision by LauncherAppConfigStore.topBarLeftIndicatorsRevisionFlow
        .collectAsStateWithLifecycle()
    val topBarLeftIndicatorsVisible = remember(context, topBarLeftIndicatorsRevision) {
        LauncherAppConfigStore.topBarLeftIndicatorsVisible(context)
    }

    val topBarHeightRevision by LauncherAppConfigStore.topBarHeightRevisionFlow
        .collectAsStateWithLifecycle()
    val topBarHeightDp = remember(context, topBarHeightRevision) {
        LauncherAppConfigStore.topBarHeightDp(context)
    }

    val topBarItemsRevision by LauncherAppConfigStore.topBarItemsRevisionFlow
        .collectAsStateWithLifecycle()
    val topBarItems = remember(context, topBarItemsRevision) {
        LauncherAppConfigStore.topBarItems(context)
    }
    val topBarRightItems = remember(context, topBarItemsRevision) {
        LauncherAppConfigStore.topBarRightItems(context)
    }
    val isCamdInstalled = remember(context) { vad.dashing.tbox.camd.CamdSocketClient.isInstalled(context) }
    val isManualGearbox by canViewModel.isManualGearbox.collectAsStateWithLifecycle()
    val effectiveTopBarItems = remember(topBarItems, isCamdInstalled, isManualGearbox) {
        topBarItems.filter { itemId ->
            (isCamdInstalled || itemId != "camd_rec") &&
                (isManualGearbox || itemId != "manual_gear")
        }
    }
    val effectiveTopBarRightItems = remember(topBarRightItems, isCamdInstalled, isManualGearbox) {
        topBarRightItems.filter { itemId ->
            (isCamdInstalled || itemId != "camd_rec") &&
                (isManualGearbox || itemId != "manual_gear")
        }
    }

    val borderRevision by LauncherAppConfigStore.topBarIndicatorsBorderRevisionFlow
        .collectAsStateWithLifecycle()
    val indicatorsBorderEnabled = remember(context, borderRevision) {
        LauncherAppConfigStore.topBarIndicatorsBorderEnabled(context)
    }
    val timeSignalBorderRevision by LauncherAppConfigStore.topBarTimeSignalBorderRevisionFlow
        .collectAsStateWithLifecycle()
    val timeSignalBorderEnabled = remember(context, timeSignalBorderRevision) {
        LauncherAppConfigStore.topBarTimeSignalBorderEnabled(context)
    }
    val backgroundRevision by LauncherAppConfigStore.topBarIndicatorsBackgroundRevisionFlow
        .collectAsStateWithLifecycle()
    val indicatorsBackgroundEnabled = remember(context, backgroundRevision) {
        LauncherAppConfigStore.topBarIndicatorsBackgroundEnabled(context)
    }
    val indicatorsBackgroundColor = LauncherColors.LeftPanelCard

    val groupVerticalPaddingDp = when {
        topBarHeightDp <= 30 -> 2.dp
        topBarHeightDp <= 38 -> 3.dp
        topBarHeightDp <= 44 -> 4.dp
        else -> 5.dp
    }
    val buttonDiameterDp = (topBarHeightDp - (groupVerticalPaddingDp.value * 2).toInt()).coerceAtLeast(16)
    val indicatorFontSizeSp = (13f + ((topBarHeightDp - 28f) / 20f) * 5f).coerceIn(13f, 20f).sp
    val indicatorIconSizeDp = (13f + ((topBarHeightDp - 28f) / 20f) * 5f).coerceIn(13f, 20f).dp

    val indicatorTextStyle = MaterialTheme.typography.tboxCaption.copy(
        fontSize = indicatorFontSizeSp,
        fontWeight = FontWeight.Light,
        lineHeight = indicatorFontSizeSp,
        platformStyle = PlatformTextStyle(includeFontPadding = false),
        lineHeightStyle = LineHeightStyle(
            alignment = LineHeightStyle.Alignment.Center,
            trim = LineHeightStyle.Trim.Both,
        ),
    )

    Row(
        modifier = modifier
            .fillMaxWidth()
            .fillMaxHeight()
            .onGloballyPositioned { coordinates ->
                val rect = coordinates.boundsInWindow()
                LauncherEmbeddedBoundsState.topHeaderBottomPx = rect.bottom.toInt()
            },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 1. Left side: ADAS assist zone + Custom Info/Button items
        Row(
            modifier = Modifier
                .padding(start = 10.dp)
                .fillMaxHeight(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (topBarLeftIndicatorsVisible) {
                val groups = remember(effectiveTopBarItems) { groupTopBarItems(effectiveTopBarItems) }
                val isDark = LauncherThemeState.darkTheme
                val borderColor = LauncherColors.contentColor(
                    if (isDark) Color(0x6038BDF8) else Color(0x4094A3B8),
                )

                groups.forEach { group ->
                    when (group.type) {
                        TopBarGroupType.StandardIndicator,
                        TopBarGroupType.TimeSignalIndicator -> {
                            val isBorderOn = if (group.type == TopBarGroupType.TimeSignalIndicator) {
                                timeSignalBorderEnabled
                            } else {
                                indicatorsBorderEnabled
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .padding(vertical = groupVerticalPaddingDp)
                                    .then(
                                        if (isBorderOn || indicatorsBackgroundEnabled) {
                                            Modifier
                                                .clip(CircleShape)
                                                .then(
                                                    if (indicatorsBackgroundEnabled) {
                                                        Modifier.background(indicatorsBackgroundColor)
                                                    } else {
                                                        Modifier
                                                    }
                                                )
                                                .then(
                                                    if (isBorderOn) {
                                                        Modifier.border(1.dp, borderColor, CircleShape)
                                                    } else {
                                                        Modifier
                                                    }
                                                )
                                                .padding(horizontal = 12.dp)
                                        } else {
                                            Modifier.clipToBounds()
                                        }
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxHeight(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center,
                                ) {
                                    group.items.forEachIndexed { itemIndex, (originalIndex, itemId) ->
                                        if (itemIndex > 0) {
                                            Text(
                                                text = "·",
                                                style = indicatorTextStyle,
                                                color = LauncherColors.TextPrimary.copy(alpha = 0.5f),
                                                modifier = Modifier.padding(horizontal = 8.dp),
                                            )
                                        }

                                        key(itemId, originalIndex) {
                                            LauncherDraggableTopBarItem(
                                                itemId = itemId,
                                                index = originalIndex,
                                                totalCount = effectiveTopBarItems.size,
                                                isRightSide = false,
                                                topBarHeightDp = topBarHeightDp,
                                                context = context,
                                                onDragStateChange = { dragging ->
                                                    isAnyItemDragging = dragging
                                                },
                                                onReorder = { fromIdx, toIdx ->
                                                    LauncherAppConfigStore.reorderTopBarItem(context, fromIdx, toIdx, isRightSide = false)
                                                },
                                                onMoveSide = {
                                                    LauncherAppConfigStore.moveTopBarItemSide(context, itemId, fromRightSide = false, toRightSide = true)
                                                },
                                                onRemove = {
                                                    LauncherAppConfigStore.removeTopBarItem(context, itemId)
                                                },
                                            ) {
                                                RenderTopBarItemContent(
                                                    itemId = itemId,
                                                    canViewModel = canViewModel,
                                                    tboxViewModel = tboxViewModel,
                                                    buttonDiameterDp = buttonDiameterDp,
                                                    indicatorFontSizeSp = indicatorFontSizeSp,
                                                    indicatorIconSizeDp = indicatorIconSizeDp,
                                                    indicatorTextStyle = indicatorTextStyle,
                                                    isSpacerHighlighted = isSpacerHighlighted,
                                                    context = context,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        TopBarGroupType.Button -> {
                            group.items.forEach { (originalIndex, itemId) ->
                                key(itemId, originalIndex) {
                                    LauncherDraggableTopBarItem(
                                        itemId = itemId,
                                        index = originalIndex,
                                        totalCount = effectiveTopBarItems.size,
                                        isRightSide = false,
                                        topBarHeightDp = topBarHeightDp,
                                        context = context,
                                        onDragStateChange = { dragging ->
                                            isAnyItemDragging = dragging
                                        },
                                        onReorder = { fromIdx, toIdx ->
                                            LauncherAppConfigStore.reorderTopBarItem(context, fromIdx, toIdx, isRightSide = false)
                                        },
                                        onMoveSide = {
                                            LauncherAppConfigStore.moveTopBarItemSide(context, itemId, fromRightSide = false, toRightSide = true)
                                        },
                                        onRemove = {
                                            LauncherAppConfigStore.removeTopBarItem(context, itemId)
                                        },
                                    ) {
                                        RenderTopBarItemContent(
                                            itemId = itemId,
                                            canViewModel = canViewModel,
                                            tboxViewModel = tboxViewModel,
                                            buttonDiameterDp = buttonDiameterDp,
                                            indicatorFontSizeSp = indicatorFontSizeSp,
                                            indicatorIconSizeDp = indicatorIconSizeDp,
                                            indicatorTextStyle = indicatorTextStyle,
                                            isSpacerHighlighted = isSpacerHighlighted,
                                            context = context,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // 2. Middle: EMPTY SPACE (2s long press triggers addition menu)
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .pointerInput(topBarHeightDp) {
                    detectTopBarPickerLongPress(
                        topBarHeightDp = topBarHeightDp,
                        context = context,
                        toRightSide = false,
                    )
                },
        )

        // 3. Right side: Status icons + Time/Date (snapped right widgets)
        Row(
            modifier = Modifier
                .padding(end = 10.dp)
                .fillMaxHeight()
                .pointerInput(topBarHeightDp) {
                    detectTopBarPickerLongPress(
                        topBarHeightDp = topBarHeightDp,
                        context = context,
                        toRightSide = true,
                    )
                },
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val rightGroups = remember(effectiveTopBarRightItems) { groupTopBarItems(effectiveTopBarRightItems) }
            val isDark = LauncherThemeState.darkTheme
            val borderColor = LauncherColors.contentColor(
                if (isDark) Color(0x6038BDF8) else Color(0x4094A3B8),
            )

            rightGroups.forEach { group ->
                when (group.type) {
                    TopBarGroupType.StandardIndicator,
                    TopBarGroupType.TimeSignalIndicator -> {
                        val isBorderOn = if (group.type == TopBarGroupType.TimeSignalIndicator) {
                            timeSignalBorderEnabled
                        } else {
                            indicatorsBorderEnabled
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxHeight()
                                .padding(vertical = groupVerticalPaddingDp)
                                .then(
                                    if (isBorderOn || indicatorsBackgroundEnabled) {
                                        Modifier
                                            .clip(CircleShape)
                                            .then(
                                                if (indicatorsBackgroundEnabled) {
                                                    Modifier.background(indicatorsBackgroundColor)
                                                } else {
                                                    Modifier
                                                }
                                            )
                                            .then(
                                                if (isBorderOn) {
                                                    Modifier.border(1.dp, borderColor, CircleShape)
                                                } else {
                                                    Modifier
                                                }
                                            )
                                            .padding(horizontal = 12.dp)
                                    } else {
                                        Modifier.clipToBounds()
                                    }
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Row(
                                modifier = Modifier.fillMaxHeight(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center,
                            ) {
                                group.items.forEachIndexed { itemIndex, (originalIndex, itemId) ->
                                    if (itemIndex > 0) {
                                        Text(
                                            text = "·",
                                            style = indicatorTextStyle,
                                            color = LauncherColors.TextPrimary.copy(alpha = 0.5f),
                                            modifier = Modifier.padding(horizontal = 8.dp),
                                        )
                                    }

                                    key(itemId, originalIndex) {
                                        LauncherDraggableTopBarItem(
                                            itemId = itemId,
                                            index = originalIndex,
                                            totalCount = effectiveTopBarRightItems.size,
                                            isRightSide = true,
                                            topBarHeightDp = topBarHeightDp,
                                            context = context,
                                            onDragStateChange = { dragging ->
                                                isAnyItemDragging = dragging
                                            },
                                            onReorder = { fromIdx, toIdx ->
                                                LauncherAppConfigStore.reorderTopBarItem(context, fromIdx, toIdx, isRightSide = true)
                                            },
                                            onMoveSide = {
                                                LauncherAppConfigStore.moveTopBarItemSide(context, itemId, fromRightSide = true, toRightSide = false)
                                            },
                                            onRemove = {
                                                LauncherAppConfigStore.removeTopBarItem(context, itemId)
                                            },
                                        ) {
                                            RenderTopBarItemContent(
                                                itemId = itemId,
                                                canViewModel = canViewModel,
                                                tboxViewModel = tboxViewModel,
                                                buttonDiameterDp = buttonDiameterDp,
                                                indicatorFontSizeSp = indicatorFontSizeSp,
                                                indicatorIconSizeDp = indicatorIconSizeDp,
                                                indicatorTextStyle = indicatorTextStyle,
                                                isSpacerHighlighted = isSpacerHighlighted,
                                                context = context,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                    TopBarGroupType.Button -> {
                        group.items.forEach { (originalIndex, itemId) ->
                            key(itemId, originalIndex) {
                                LauncherDraggableTopBarItem(
                                    itemId = itemId,
                                    index = originalIndex,
                                    totalCount = effectiveTopBarRightItems.size,
                                    isRightSide = true,
                                    topBarHeightDp = topBarHeightDp,
                                    context = context,
                                    onDragStateChange = { dragging ->
                                        isAnyItemDragging = dragging
                                    },
                                    onReorder = { fromIdx, toIdx ->
                                        LauncherAppConfigStore.reorderTopBarItem(context, fromIdx, toIdx, isRightSide = true)
                                    },
                                    onMoveSide = {
                                        LauncherAppConfigStore.moveTopBarItemSide(context, itemId, fromRightSide = true, toRightSide = false)
                                    },
                                    onRemove = {
                                        LauncherAppConfigStore.removeTopBarItem(context, itemId)
                                    },
                                ) {
                                    RenderTopBarItemContent(
                                        itemId = itemId,
                                        canViewModel = canViewModel,
                                        tboxViewModel = tboxViewModel,
                                        buttonDiameterDp = buttonDiameterDp,
                                        indicatorFontSizeSp = indicatorFontSizeSp,
                                        indicatorIconSizeDp = indicatorIconSizeDp,
                                        indicatorTextStyle = indicatorTextStyle,
                                        isSpacerHighlighted = isSpacerHighlighted,
                                        context = context,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun rememberTopBarClockText(pattern: String): String {
    val locale = LocalLocale.current.platformLocale
    val formatter = remember(pattern, locale) { SimpleDateFormat(pattern, locale) }
    var formatted by remember(formatter) { mutableStateOf(formatter.format(Date())) }
    LaunchedEffect(formatter) {
        while (isActive) {
            val now = System.currentTimeMillis()
            formatted = formatter.format(Date(now))
            val delayToNextMinute = (60_000L - (now % 60_000L)).coerceIn(1_000L, 60_000L)
            delay(delayToNextMinute)
        }
    }
    return formatted
}

private val TOP_BAR_BASIC_ITEMS = setOf(
    "time", "date", "connectivity", "modem_cellular", "camd_rec", "active_profile",
)
private val TOP_BAR_CLIMATE_ITEMS = setOf("temp", "inside_temp", "combined_temp", "air_quality")
private val TOP_BAR_FUEL_ITEMS = setOf(
    "avg_fuel", "instant_fuel", "trip_cost", "engine_temp", "gearbox_temp", "manual_gear",
)
private val TOP_BAR_TRIP_ITEMS = setOf("trip_duration", "trip_distance", "fuel")
private val TOP_BAR_SYSTEM_ITEMS = setOf("voltage", "cpu", "ram", "gps", "maintenance")
private val TOP_BAR_VEHICLE_ITEMS = setOf(
    "vehicle_status", "headlights", "trunk", "theme", "mirrors", "autohold",
)
private val TOP_BAR_CONTROL_ITEMS = setOf("pdc", "rear_fog", "hdc", "esc_off", "avm", "screen_off")

@Composable
private fun RenderTopBarItemContent(
    itemId: String,
    canViewModel: CanDataViewModel,
    tboxViewModel: TboxViewModel? = null,
    buttonDiameterDp: Int,
    indicatorFontSizeSp: TextUnit,
    indicatorIconSizeDp: Dp,
    indicatorTextStyle: TextStyle = MaterialTheme.typography.tboxCaption.copy(
        fontSize = indicatorFontSizeSp,
        fontWeight = FontWeight.Light,
        lineHeight = indicatorFontSizeSp,
        platformStyle = PlatformTextStyle(includeFontPadding = false),
        lineHeightStyle = LineHeightStyle(
            alignment = LineHeightStyle.Alignment.Center,
            trim = LineHeightStyle.Trim.Both,
        ),
    ),
    isSpacerHighlighted: Boolean,
    context: Context,
) {
    val isDark = LauncherThemeState.darkTheme
    when {
        isSpacer(itemId) -> {
            val bgColor = if (isSpacerHighlighted) {
                if (isDark) Color(0x509CA3AF) else Color(0x60BAE6FD)
            } else {
                Color.Transparent
            }
            val borderColor = if (isSpacerHighlighted) {
                LauncherColors.contentColor(
                    if (isDark) Color(0x80D1D5DB) else Color(0x8038BDF8),
                )
            } else {
                Color.Transparent
            }
            val spacerWidth = if (isSpacerSmall(itemId)) {
                ((buttonDiameterDp + 32) / 2f).dp
            } else {
                (buttonDiameterDp + 32).dp
            }
            Box(
                modifier = Modifier
                    .width(spacerWidth)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(8.dp))
                    .background(bgColor)
                    .border(1.dp, borderColor, RoundedCornerShape(8.dp)),
            )
        }
        itemId in TOP_BAR_BASIC_ITEMS -> RenderTopBarBasicItem(
            itemId = itemId,
            canViewModel = canViewModel,
            tboxViewModel = tboxViewModel,
            buttonDiameterDp = buttonDiameterDp,
            indicatorFontSizeSp = indicatorFontSizeSp,
            indicatorIconSizeDp = indicatorIconSizeDp,
            indicatorTextStyle = indicatorTextStyle,
            isSpacerHighlighted = isSpacerHighlighted,
            context = context,
        )
        itemId in TOP_BAR_CLIMATE_ITEMS -> RenderTopBarClimateItem(
            itemId = itemId,
            canViewModel = canViewModel,
            tboxViewModel = tboxViewModel,
            buttonDiameterDp = buttonDiameterDp,
            indicatorFontSizeSp = indicatorFontSizeSp,
            indicatorIconSizeDp = indicatorIconSizeDp,
            indicatorTextStyle = indicatorTextStyle,
            isSpacerHighlighted = isSpacerHighlighted,
            context = context,
        )
        itemId in TOP_BAR_FUEL_ITEMS -> RenderTopBarFuelItem(
            itemId = itemId,
            canViewModel = canViewModel,
            tboxViewModel = tboxViewModel,
            buttonDiameterDp = buttonDiameterDp,
            indicatorFontSizeSp = indicatorFontSizeSp,
            indicatorIconSizeDp = indicatorIconSizeDp,
            indicatorTextStyle = indicatorTextStyle,
            isSpacerHighlighted = isSpacerHighlighted,
            context = context,
        )
        itemId in TOP_BAR_TRIP_ITEMS -> RenderTopBarTripItem(
            itemId = itemId,
            canViewModel = canViewModel,
            tboxViewModel = tboxViewModel,
            buttonDiameterDp = buttonDiameterDp,
            indicatorFontSizeSp = indicatorFontSizeSp,
            indicatorIconSizeDp = indicatorIconSizeDp,
            indicatorTextStyle = indicatorTextStyle,
            isSpacerHighlighted = isSpacerHighlighted,
            context = context,
        )
        itemId in TOP_BAR_SYSTEM_ITEMS -> RenderTopBarSystemItem(
            itemId = itemId,
            canViewModel = canViewModel,
            tboxViewModel = tboxViewModel,
            buttonDiameterDp = buttonDiameterDp,
            indicatorFontSizeSp = indicatorFontSizeSp,
            indicatorIconSizeDp = indicatorIconSizeDp,
            indicatorTextStyle = indicatorTextStyle,
            isSpacerHighlighted = isSpacerHighlighted,
            context = context,
        )
        itemId in TOP_BAR_VEHICLE_ITEMS -> RenderTopBarVehicleItem(
            itemId = itemId,
            canViewModel = canViewModel,
            tboxViewModel = tboxViewModel,
            buttonDiameterDp = buttonDiameterDp,
            indicatorFontSizeSp = indicatorFontSizeSp,
            indicatorIconSizeDp = indicatorIconSizeDp,
            indicatorTextStyle = indicatorTextStyle,
            isSpacerHighlighted = isSpacerHighlighted,
            context = context,
        )
        itemId in TOP_BAR_CONTROL_ITEMS -> RenderTopBarControlItem(
            itemId = itemId,
            canViewModel = canViewModel,
            tboxViewModel = tboxViewModel,
            buttonDiameterDp = buttonDiameterDp,
            indicatorFontSizeSp = indicatorFontSizeSp,
            indicatorIconSizeDp = indicatorIconSizeDp,
            indicatorTextStyle = indicatorTextStyle,
            isSpacerHighlighted = isSpacerHighlighted,
            context = context,
        )
    }
}

@Composable
private fun RenderTopBarBasicItem(
    itemId: String,
    canViewModel: CanDataViewModel,
    tboxViewModel: TboxViewModel?,
    buttonDiameterDp: Int,
    indicatorFontSizeSp: TextUnit,
    indicatorIconSizeDp: Dp,
    indicatorTextStyle: TextStyle,
    isSpacerHighlighted: Boolean,
    context: Context,
) {
    val isDark = LauncherThemeState.darkTheme
    when {
        itemId == "time" -> {
            val timeText = rememberTopBarClockText("HH:mm")
            Text(
                text = timeText,
                color = LauncherColors.TextPrimary,
                style = indicatorTextStyle,
            )
        }
        itemId == "date" -> {
            val dateText = rememberTopBarClockText("EEE, d MMM")
            Text(
                text = dateText,
                color = LauncherColors.TextPrimary,
                style = indicatorTextStyle,
            )
        }
        itemId == "connectivity" -> {
            if (tboxViewModel != null) {
                LauncherHeaderStatusIcons(
                    tboxViewModel = tboxViewModel,
                    showVehicleAlerts = false,
                    indicatorIconSizeDp = indicatorIconSizeDp,
                    modifier = Modifier
                        .fillMaxHeight()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {
                                launchLauncherApp(context, "com.mengbo.systemsettings")
                            },
                        ),
                )
            }
        }
        itemId == "modem_cellular" -> {
            LauncherTopBarModemCellularWidget(
                indicatorIconSizeDp = indicatorIconSizeDp,
                indicatorFontSizeSp = indicatorFontSizeSp,
                indicatorTextStyle = indicatorTextStyle,
                modifier = Modifier
                    .fillMaxHeight()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {
                            launchLauncherApp(context, "com.mengbo.systemsettings")
                        },
                    ),
            )
        }
        itemId == "camd_rec" -> {
            LauncherTopBarRecWidget(
                indicatorIconSizeDp = indicatorIconSizeDp,
                indicatorFontSizeSp = indicatorFontSizeSp,
                indicatorTextStyle = indicatorTextStyle,
                modifier = Modifier.fillMaxHeight(),
            )
        }
        itemId == "active_profile" -> {
            val profiles = rememberLauncherProfiles()
            val activeProfileIndex = rememberActiveLauncherProfileIndex()
            val activeProfile = profiles.firstOrNull { it.index == activeProfileIndex }
            val iconRes = LauncherProfilesStore.iconResFor(activeProfile?.iconIndex ?: 0)
            val shortName = resolveProfileShortName(
                stored = activeProfile?.shortName.orEmpty(),
                index = activeProfileIndex,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = { LauncherProfilesWelcomeWindow.showPicker(context) },
                ),
            ) {
                Image(
                    painter = painterResource(iconRes),
                    contentDescription = shortName,
                    modifier = Modifier.size(indicatorIconSizeDp),
                    colorFilter = ColorFilter.tint(IndicatorIconTint),
                )
                Text(
                    text = shortName,
                    style = indicatorTextStyle,
                    color = LauncherColors.TextPrimary,
                )
            }
        }
    }
}

@Composable
private fun RenderTopBarClimateItem(
    itemId: String,
    canViewModel: CanDataViewModel,
    tboxViewModel: TboxViewModel?,
    buttonDiameterDp: Int,
    indicatorFontSizeSp: TextUnit,
    indicatorIconSizeDp: Dp,
    indicatorTextStyle: TextStyle,
    isSpacerHighlighted: Boolean,
    context: Context,
) {
    val isDark = LauncherThemeState.darkTheme
    when {
        itemId == "temp" -> {
            val outsideTemp by canViewModel.outsideTemperature.collectAsStateWithLifecycle()
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Image(
                    painter = painterResource(R.drawable.ic_launcher_temp_up),
                    contentDescription = "Температура снаружи",
                    modifier = Modifier.size(indicatorIconSizeDp),
                    colorFilter = ColorFilter.tint(IndicatorIconTint),
                )
                Text(
                    text = outsideTemp?.let { "${valueToString(it, 0)}°" } ?: "—°",
                    style = indicatorTextStyle,
                    color = LauncherColors.TextPrimary,
                )
            }
        }
        itemId == "inside_temp" -> {
            val insideTemp by canViewModel.insideTemperature.collectAsStateWithLifecycle()
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Image(
                    painter = painterResource(R.drawable.ic_launcher_temp_down),
                    contentDescription = "Температура в салоне",
                    modifier = Modifier.size(indicatorIconSizeDp),
                    colorFilter = ColorFilter.tint(IndicatorIconTint),
                )
                Text(
                    text = insideTemp?.let { "${valueToString(it, 0)}°" } ?: "—°",
                    style = indicatorTextStyle,
                    color = LauncherColors.TextPrimary,
                )
            }
        }
        itemId == "combined_temp" -> {
            val outsideTemp by canViewModel.outsideTemperature.collectAsStateWithLifecycle()
            val insideTemp by canViewModel.insideTemperature.collectAsStateWithLifecycle()
            val insideStr = insideTemp?.let { valueToString(it, 0) } ?: "—"
            val outsideStr = outsideTemp?.let { valueToString(it, 0) } ?: "—"
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Image(
                    painter = painterResource(R.drawable.ic_launcher_temp_combined),
                    contentDescription = "Температура снаружи и в салоне",
                    modifier = Modifier.size(indicatorIconSizeDp),
                    colorFilter = ColorFilter.tint(IndicatorIconTint),
                )
                Text(
                    text = "$outsideStr/$insideStr°",
                    style = indicatorTextStyle,
                    color = LauncherColors.TextPrimary,
                )
            }
        }
        itemId == "air_quality" -> {
            val insideAirQuality by canViewModel.insideAirQuality.collectAsStateWithLifecycle()
            val outsideAirQuality by canViewModel.outsideAirQuality.collectAsStateWithLifecycle()
            val insideStr = insideAirQuality?.toString() ?: "—"
            val outsideStr = outsideAirQuality?.toString() ?: "—"
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Image(
                    painter = painterResource(R.drawable.ic_launcher_leaf),
                    contentDescription = "Качество воздуха PM 2.5",
                    modifier = Modifier.size(indicatorIconSizeDp),
                    colorFilter = ColorFilter.tint(IndicatorIconTint),
                )
                Text(
                    text = "$outsideStr/$insideStr",
                    style = indicatorTextStyle,
                    color = LauncherColors.TextPrimary,
                )
            }
        }
    }
}

@Composable
private fun RenderTopBarFuelItem(
    itemId: String,
    canViewModel: CanDataViewModel,
    tboxViewModel: TboxViewModel?,
    buttonDiameterDp: Int,
    indicatorFontSizeSp: TextUnit,
    indicatorIconSizeDp: Dp,
    indicatorTextStyle: TextStyle,
    isSpacerHighlighted: Boolean,
    context: Context,
) {
    val isDark = LauncherThemeState.darkTheme
    when {
        itemId == "avg_fuel" -> {
            val displayedAvgFuel by canViewModel.averageFuelConsumption.collectAsStateWithLifecycle()
            val avgNum = displayedAvgFuel?.let { valueToString(it, 1) } ?: "—"
            val unitStr = stringResource(R.string.unit_liter)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp),
                modifier = Modifier.pointerInput(Unit) {
                    detectTapGestures(
                        onDoubleTap = {
                            CanDataRepository.resetOverallAverageFuelConsumption()
                        }
                    )
                },
            ) {
                Image(
                    painter = painterResource(R.drawable.ic_launcher_fuel_drop),
                    contentDescription = "Средний расход",
                    modifier = Modifier.size(indicatorIconSizeDp),
                    colorFilter = ColorFilter.tint(IndicatorIconTint),
                )
                Text(
                    text = avgNum,
                    style = indicatorTextStyle,
                    color = LauncherColors.TextPrimary,
                )
                Text(
                    text = unitStr,
                    style = indicatorTextStyle.copy(
                        fontSize = (indicatorFontSizeSp / 2f),
                        lineHeight = (indicatorFontSizeSp / 2f),
                    ),
                    color = LauncherColors.TextPrimary.copy(alpha = 0.8f),
                )
            }
        }
        itemId == "instant_fuel" -> {
            val instantFuel by canViewModel.currentFuelConsumption.collectAsStateWithLifecycle()
            val instantNum = instantFuel?.let { valueToString(it, 1) } ?: "—"
            val unitStr = stringResource(R.string.unit_liter)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Image(
                    painter = painterResource(R.drawable.ic_launcher_fuel_drops),
                    contentDescription = "Моментальный расход",
                    modifier = Modifier.size(indicatorIconSizeDp),
                    colorFilter = ColorFilter.tint(IndicatorIconTint),
                )
                Text(
                    text = instantNum,
                    style = indicatorTextStyle,
                    color = LauncherColors.TextPrimary,
                )
                Text(
                    text = unitStr,
                    style = indicatorTextStyle.copy(
                        fontSize = (indicatorFontSizeSp / 2f),
                        lineHeight = (indicatorFontSizeSp / 2f),
                    ),
                    color = LauncherColors.TextPrimary.copy(alpha = 0.8f),
                )
            }
        }
        itemId == "trip_cost" -> {
            val displayedAvgFuel by canViewModel.averageFuelConsumption.collectAsStateWithLifecycle()
            val tbmRepo = remember(context) { TbmRepositoryProvider.get(context) }
            val activeTripDistanceKm by tbmRepo.activeTripDistanceKm.collectAsStateWithLifecycle()
            val localTripDistanceKm by canViewModel.localTripDistanceKm.collectAsStateWithLifecycle()
            val displayTripDistanceKm = activeTripDistanceKm ?: localTripDistanceKm
            val cruisePresetsRevision by LauncherAppConfigStore.cruisePresetsRevisionFlow
                .collectAsStateWithLifecycle()
            val fuelPrice = remember(context, cruisePresetsRevision) {
                LauncherAppConfigStore.fuelPriceRub(context)
            }
            val tripCost = remember(displayedAvgFuel, displayTripDistanceKm, fuelPrice) {
                val avg = displayedAvgFuel ?: 0f
                val dist = displayTripDistanceKm ?: 0f
                (avg / 100f) * dist * fuelPrice
            }
            val costStr = valueToString(tripCost, 1)
            val unitStr = stringResource(R.string.unit_ruble_short)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp),
                modifier = Modifier.pointerInput(Unit) {
                    detectTapGestures(
                        onDoubleTap = {
                            CanDataRepository.resetLocalTripDistance()
                        }
                    )
                },
            ) {
                Image(
                    painter = painterResource(R.drawable.ic_launcher_trip_cost),
                    contentDescription = "Стоимость поездки",
                    modifier = Modifier.size(indicatorIconSizeDp),
                    colorFilter = ColorFilter.tint(IndicatorIconTint),
                )
                Text(
                    text = costStr,
                    style = indicatorTextStyle,
                    color = LauncherColors.TextPrimary,
                )
                Text(
                    text = unitStr,
                    style = indicatorTextStyle.copy(
                        fontSize = (indicatorFontSizeSp / 2f),
                        lineHeight = (indicatorFontSizeSp / 2f),
                    ),
                    color = LauncherColors.TextPrimary.copy(alpha = 0.8f),
                )
            }
        }
        itemId == "engine_temp" -> {
            val engineTemp by canViewModel.engineTemperature.collectAsStateWithLifecycle()
            val engineTempStr = engineTemp?.let { "${valueToString(it, 0)}°" } ?: "—°"
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Image(
                    painter = painterResource(R.drawable.ic_launcher_engine_temp),
                    contentDescription = "Температура двигателя",
                    modifier = Modifier.size(indicatorIconSizeDp),
                    colorFilter = ColorFilter.tint(IndicatorIconTint),
                )
                Text(
                    text = engineTempStr,
                    style = indicatorTextStyle,
                    color = LauncherColors.TextPrimary,
                )
            }
        }
        itemId == "gearbox_temp" -> {
            val canGearboxTemp by canViewModel.gearBoxOilTemperature.collectAsStateWithLifecycle()
            val tbmRepo = remember(context) { TbmRepositoryProvider.get(context) }
            val tbmGearboxTemp by tbmRepo.gearboxOilTemperature.collectAsStateWithLifecycle()
            val gearboxTemp = canGearboxTemp?.toFloat() ?: tbmGearboxTemp
            val gearboxTempStr = gearboxTemp?.let { "${valueToString(it, 0)}°" } ?: "—°"
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Image(
                    painter = painterResource(R.drawable.ic_launcher_gearbox_temp),
                    contentDescription = "Температура коробки передач",
                    modifier = Modifier.size(indicatorIconSizeDp),
                    colorFilter = ColorFilter.tint(IndicatorIconTint),
                )
                Text(
                    text = gearboxTempStr,
                    style = indicatorTextStyle,
                    color = LauncherColors.TextPrimary,
                )
            }
        }
        itemId == "manual_gear" -> {
            val gearBoxMode by canViewModel.gearBoxMode.collectAsStateWithLifecycle()
            val huGearMode by UniversalCanRepository.huGearModeState.collectAsStateWithLifecycle()
            val huGearRaw by UniversalCanRepository.huGearRawState.collectAsStateWithLifecycle()
            val reverseGearSwitch by UniversalCanRepository.reverseGearSwitchState.collectAsStateWithLifecycle()
            val reverseGearRaw by UniversalCanRepository.reverseGearSwitchRawState.collectAsStateWithLifecycle()
            val isReverse = vad.dashing.tbox.mbcan.VehicleGearDomain.isReverseEngaged(
                reverseGearSwitch = reverseGearSwitch,
                huGearBoxMode = huGearMode,
                tboxGearBoxMode = gearBoxMode,
            )
            val gearLabel = resolveManualGearStatusLabel(
                isReverse = isReverse,
                huGearMode = huGearMode,
            )
            val cd = stringResource(R.string.launcher_top_bar_manual_gear_cd)
            val badgeBg = if (isReverse) {
                Color(0xFFEF4444)
            } else {
                if (isDark) Color(0x33FFFFFF) else Color(0x1F0F172A)
            }
            val badgeTextColor = if (isReverse) Color.White else LauncherColors.TextPrimary
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .clip(RoundedCornerShape(5.dp))
                    .background(badgeBg)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {
                            val msg = context.getString(
                                R.string.launcher_top_bar_manual_gear_diag_toast,
                                reverseGearRaw?.toString() ?: "null",
                                huGearRaw?.toString() ?: "null",
                                huGearMode ?: "null",
                                gearBoxMode.ifBlank { "empty" },
                                isReverse.toString(),
                            )
                            android.widget.Toast.makeText(context, msg, android.widget.Toast.LENGTH_SHORT).show()
                        },
                    )
                    .semantics { contentDescription = cd }
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            ) {
                Text(
                    text = gearLabel,
                    style = indicatorTextStyle.copy(fontWeight = FontWeight.Bold),
                    color = badgeTextColor,
                )
            }
        }
    }
}

@Composable
private fun RenderTopBarTripItem(
    itemId: String,
    canViewModel: CanDataViewModel,
    tboxViewModel: TboxViewModel?,
    buttonDiameterDp: Int,
    indicatorFontSizeSp: TextUnit,
    indicatorIconSizeDp: Dp,
    indicatorTextStyle: TextStyle,
    isSpacerHighlighted: Boolean,
    context: Context,
) {
    val isDark = LauncherThemeState.darkTheme
    when {
        itemId == "trip_duration" -> {
            val tbmRepo = remember(context) { TbmRepositoryProvider.get(context) }
            val activeTripDurationSeconds by tbmRepo.activeTripDurationSeconds.collectAsStateWithLifecycle()
            val localTripDurationSeconds by canViewModel.localTripDurationSeconds.collectAsStateWithLifecycle()
            val displayTripDurationSec = activeTripDurationSeconds ?: localTripDurationSeconds
            LaunchedEffect(Unit) {
                while (isActive) {
                    delay(1000L)
                    CanDataRepository.updateTripDuration()
                }
            }
            val totalSec = displayTripDurationSec ?: 0L
            val hours = totalSec / 3600L
            val mins = (totalSec % 3600L) / 60L
            val unitHours = stringResource(R.string.unit_hours)
            val unitMins = stringResource(R.string.unit_minutes)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                modifier = Modifier.pointerInput(Unit) {
                    detectTapGestures(
                        onDoubleTap = {
                            CanDataRepository.resetLocalTripDistance()
                        }
                    )
                },
            ) {
                Image(
                    painter = painterResource(R.drawable.ic_launcher_trip_duration),
                    contentDescription = "Время поездки",
                    modifier = Modifier.size(indicatorIconSizeDp),
                    colorFilter = ColorFilter.tint(IndicatorIconTint),
                )
                if (hours > 0L) {
                    Text(
                        text = "$hours",
                        style = indicatorTextStyle,
                        color = LauncherColors.TextPrimary,
                    )
                    Text(
                        text = unitHours,
                        style = indicatorTextStyle.copy(
                            fontSize = (indicatorFontSizeSp / 2f),
                            lineHeight = (indicatorFontSizeSp / 2f),
                        ),
                        color = LauncherColors.TextPrimary.copy(alpha = 0.8f),
                    )
                    Spacer(modifier = Modifier.width(2.dp))
                }
                Text(
                    text = "$mins",
                    style = indicatorTextStyle,
                    color = LauncherColors.TextPrimary,
                )
                Text(
                    text = unitMins,
                    style = indicatorTextStyle.copy(
                        fontSize = (indicatorFontSizeSp / 2f),
                        lineHeight = (indicatorFontSizeSp / 2f),
                    ),
                    color = LauncherColors.TextPrimary.copy(alpha = 0.8f),
                )
            }
        }
        itemId == "trip_distance" -> {
            val manualTripDistanceKm by canViewModel.manualTripDistanceKm.collectAsStateWithLifecycle()
            val distStr = manualTripDistanceKm?.let { valueToString(it, 1) } ?: "0.0"
            val unitStr = stringResource(R.string.unit_km)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp),
                modifier = Modifier.pointerInput(Unit) {
                    detectTapGestures(
                        onDoubleTap = {
                            CanDataRepository.resetManualTripDistance()
                        }
                    )
                },
            ) {
                Image(
                    painter = painterResource(R.drawable.ic_launcher_trip_distance),
                    contentDescription = "Пробег",
                    modifier = Modifier.size(indicatorIconSizeDp),
                    colorFilter = ColorFilter.tint(IndicatorIconTint),
                )
                Text(
                    text = distStr,
                    style = indicatorTextStyle,
                    color = LauncherColors.TextPrimary,
                )
                Text(
                    text = unitStr,
                    style = indicatorTextStyle.copy(
                        fontSize = (indicatorFontSizeSp / 2f),
                        lineHeight = (indicatorFontSizeSp / 2f),
                    ),
                    color = LauncherColors.TextPrimary.copy(alpha = 0.8f),
                )
            }
        }
        itemId == "fuel" -> {
            val fuelPctFiltered by canViewModel.fuelLevelPercentageFiltered.collectAsStateWithLifecycle()
            val fuelPctRaw by canViewModel.fuelLevelPercentage.collectAsStateWithLifecycle()
            val fuelPct = fuelPctFiltered ?: fuelPctRaw
            val rangeKm by canViewModel.distanceToFuelEmpty.collectAsStateWithLifecycle()
            var fuelShowsRange by remember {
                mutableStateOf(LauncherAppConfigStore.fuelShowsRange(context))
            }
            val unitKm = stringResource(R.string.unit_km)
            val fuelText = if (fuelShowsRange) {
                rangeKm?.let { "${valueToString(it, 0)} $unitKm" } ?: "—"
            } else {
                fuelPct?.toInt()?.let { "$it%" } ?: "—"
            }
            val fuelColor = when {
                fuelPct != null && fuelPct < 10u -> LauncherColors.WarningRed
                fuelPct != null && fuelPct < 15u -> LauncherColors.WarningAmber
                else -> null
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {
                        val next = !fuelShowsRange
                        fuelShowsRange = next
                        LauncherAppConfigStore.setFuelShowsRange(context, next)
                    },
                ),
            ) {
                Image(
                    painter = painterResource(R.drawable.ic_launcher_fuel),
                    contentDescription = stringResource(R.string.launcher_vs_fuel),
                    modifier = Modifier.size(indicatorIconSizeDp),
                    colorFilter = ColorFilter.tint(fuelColor ?: IndicatorIconTint),
                )
                Text(
                    text = fuelText,
                    style = indicatorTextStyle,
                    color = fuelColor ?: LauncherColors.TextPrimary,
                )
            }
        }
    }
}

@Composable
private fun RenderTopBarSystemItem(
    itemId: String,
    canViewModel: CanDataViewModel,
    tboxViewModel: TboxViewModel?,
    buttonDiameterDp: Int,
    indicatorFontSizeSp: TextUnit,
    indicatorIconSizeDp: Dp,
    indicatorTextStyle: TextStyle,
    isSpacerHighlighted: Boolean,
    context: Context,
) {
    val isDark = LauncherThemeState.darkTheme
    when {
        itemId == "voltage" -> {
            val voltage by canViewModel.voltage.collectAsStateWithLifecycle()
            val voltageValue = voltage?.takeIf { !it.isNaN() && !it.isInfinite() }
            val voltageLow = voltageValue != null && voltageValue < 12f
            val voltageText = voltageValue?.let {
                "${valueToString(it, 1)} ${stringResource(R.string.unit_volt)}"
            } ?: "— ${stringResource(R.string.unit_volt)}"
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Image(
                    painter = painterResource(R.drawable.ic_launcher_battery),
                    contentDescription = stringResource(R.string.data_title_voltage),
                    modifier = Modifier.size(indicatorIconSizeDp),
                    colorFilter = ColorFilter.tint(if (voltageLow) LauncherColors.WarningRed else IndicatorIconTint),
                )
                Text(
                    text = voltageText,
                    style = indicatorTextStyle,
                    color = LauncherColors.TextPrimary,
                )
            }
        }
        itemId == "cpu" -> {
            val cpuUsage = rememberCpuUsagePercentage()
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Image(
                    painter = painterResource(R.drawable.ic_launcher_cpu),
                    contentDescription = "ЦП",
                    modifier = Modifier.size(indicatorIconSizeDp),
                    colorFilter = ColorFilter.tint(IndicatorIconTint),
                )
                Text(
                    text = "$cpuUsage%",
                    style = indicatorTextStyle,
                    color = LauncherColors.TextPrimary,
                )
            }
        }
        itemId == "ram" -> {
            val ramUsage = rememberRamUsagePercentage()
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Image(
                    painter = painterResource(R.drawable.ic_launcher_ram),
                    contentDescription = "ОЗУ",
                    modifier = Modifier.size(indicatorIconSizeDp),
                    colorFilter = ColorFilter.tint(IndicatorIconTint),
                )
                Text(
                    text = "$ramUsage%",
                    style = indicatorTextStyle,
                    color = LauncherColors.TextPrimary,
                )
            }
        }
        itemId == "gps" -> {
            val tboxConnected = tboxViewModel?.tboxConnected?.collectAsStateWithLifecycle()?.value ?: false
            val locValues = tboxViewModel?.locValues?.collectAsStateWithLifecycle()?.value ?: LocValues()
            val satInfo = rememberSatelliteInfo(
                tboxConnected = tboxConnected,
                locValues = locValues,
            )
            val hasNoSatellites = satInfo.visibleSatellites == 0 && satInfo.usingSatellites == 0
            val showIns = satInfo.isImo ||
                (hasNoSatellites && (satInfo.hasFix || satInfo.isInertial))
            val satPainter = when {
                hasNoSatellites -> painterResource(R.drawable.ic_launcher_satellite_off)
                satInfo.isImo -> painterResource(R.drawable.ic_launcher_satellite_outline)
                satInfo.hasFix -> painterResource(R.drawable.ic_launcher_satellite)
                satInfo.isInertial -> painterResource(R.drawable.ic_launcher_satellite_outline)
                else -> painterResource(R.drawable.ic_launcher_satellite_off)
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Image(
                    painter = satPainter,
                    contentDescription = stringResource(R.string.location_visible_satellites),
                    modifier = Modifier.size(indicatorIconSizeDp),
                    colorFilter = ColorFilter.tint(IndicatorIconTint),
                )
                if (satInfo.isImo || satInfo.hasFix || satInfo.isInertial) {
                    Text(
                        text = if (showIns) "INS" else "${satInfo.visibleSatellites}/${satInfo.usingSatellites}",
                        style = indicatorTextStyle,
                        color = LauncherColors.TextPrimary,
                    )
                }
            }
        }
        itemId == "maintenance" -> {
            val maintenanceDistance by canViewModel.distanceToNextMaintenance.collectAsStateWithLifecycle()
            val distStr = maintenanceDistance?.let { valueToString(it, 0) } ?: "—"
            val unitStr = stringResource(R.string.unit_km)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Image(
                    painter = painterResource(R.drawable.ic_launcher_maintenance),
                    contentDescription = "Пробег до ТО",
                    modifier = Modifier.size(indicatorIconSizeDp),
                    colorFilter = ColorFilter.tint(IndicatorIconTint),
                )
                Text(
                    text = distStr,
                    style = indicatorTextStyle,
                    color = LauncherColors.TextPrimary,
                )
                Text(
                    text = unitStr,
                    style = indicatorTextStyle.copy(
                        fontSize = (indicatorFontSizeSp / 2f),
                        lineHeight = (indicatorFontSizeSp / 2f),
                    ),
                    color = LauncherColors.TextPrimary.copy(alpha = 0.8f),
                )
            }
        }
    }
}

@Composable
private fun RenderTopBarVehicleItem(
    itemId: String,
    canViewModel: CanDataViewModel,
    tboxViewModel: TboxViewModel?,
    buttonDiameterDp: Int,
    indicatorFontSizeSp: TextUnit,
    indicatorIconSizeDp: Dp,
    indicatorTextStyle: TextStyle,
    isSpacerHighlighted: Boolean,
    context: Context,
) {
    val isDark = LauncherThemeState.darkTheme
    when {
        itemId == "vehicle_status" -> {
            val status = rememberVehicleHealthStatus()
            val (labelText, statusTint) = when (status) {
                LauncherVehicleHealthStatus.Ok -> "Good" to IndicatorIconTint
                LauncherVehicleHealthStatus.Warning -> "Warning" to Color(0xFFF59E0B)
                LauncherVehicleHealthStatus.Error -> "Error" to Color(0xFFEF4444)
            }
            val pulseAlphaState = rememberSyncedPulseState(
                active = status == LauncherVehicleHealthStatus.Error,
                initialValue = 1.0f,
                targetValue = 0.25f,
                durationMillis = 450,
                easing = LinearEasing,
                tickDivisor = 1,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier
                    .graphicsLayer { alpha = pulseAlphaState.value }
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { LauncherVehicleStatusDialogState.show(context) },
                    ),
            ) {
                Image(
                    painter = painterResource(R.drawable.ic_launcher_vehicle_status),
                    contentDescription = stringResource(R.string.launcher_vehicle_status_label),
                    modifier = Modifier.size(indicatorIconSizeDp),
                    colorFilter = ColorFilter.tint(statusTint),
                )
                Text(
                    text = labelText,
                    style = indicatorTextStyle,
                    color = statusTint,
                )
            }
        }
        itemId == "headlights" -> {
            val vehicleControls = rememberLauncherVehicleControlSnapshot(enabled = true)
            val headlightsRaw = vehicleControls.lightControlRaw ?: LIGHT_CONTROL_OFF
            val buttonCircleBg = if (isDark) Color(0xFF2D3B4E) else Color(0xFFCBD5E1)
            val buttonCircleBorder = LauncherColors.contentColor(
                if (isDark) Color(0x6038BDF8) else Color(0x4094A3B8),
            )
            Box(
                modifier = Modifier
                    .size(buttonDiameterDp.dp)
                    .clip(CircleShape)
                    .background(buttonCircleBg)
                    .border(1.dp, buttonCircleBorder, CircleShape)
                    .clickable { sendCycleHeadlightsSwitch(context, headlightsRaw) },
                contentAlignment = Alignment.Center,
            ) {
                LauncherTopBarHeadlightsIcon(
                    raw = headlightsRaw,
                    iconSizeDp = (buttonDiameterDp * 0.605f).dp,
                )
            }
        }
        itemId == "trunk" -> {
            val buttonCircleBg = if (isDark) Color(0xFF2D3B4E) else Color(0xFFCBD5E1)
            val buttonCircleBorder = LauncherColors.contentColor(
                if (isDark) Color(0x6038BDF8) else Color(0x4094A3B8),
            )
            Box(
                modifier = Modifier
                    .size(buttonDiameterDp.dp)
                    .clip(CircleShape)
                    .background(buttonCircleBg)
                    .border(1.dp, buttonCircleBorder, CircleShape)
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onDoubleTap = {
                                if (isTrunkOpenAllowed(context)) {
                                    sendOpenCloseTrunk(context)
                                } else {
                                    Toast.makeText(
                                        context,
                                        context.getString(R.string.top_shade_shift_to_p),
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                }
                            },
                        )
                    },
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    painter = painterResource(R.drawable.ic_launcher_trunk),
                    contentDescription = "Багажник",
                    modifier = Modifier.size((buttonDiameterDp * 0.55f).dp),
                    colorFilter = ColorFilter.tint(LauncherColors.TextPrimary),
                )
            }
        }
        itemId == "theme" -> {
            val buttonCircleBg = if (isDark) Color(0xFF2D3B4E) else Color(0xFFCBD5E1)
            val buttonCircleBorder = LauncherColors.contentColor(
                if (isDark) Color(0x6038BDF8) else Color(0x4094A3B8),
            )
            Box(
                modifier = Modifier
                    .size(buttonDiameterDp.dp)
                    .clip(CircleShape)
                    .background(buttonCircleBg)
                    .border(1.dp, buttonCircleBorder, CircleShape)
                    .clickable {
                        LauncherThemeState.setDarkTheme(context, !isDark)
                    },
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    painter = painterResource(if (isDark) R.drawable.ic_theme_moon else R.drawable.ic_theme_sun),
                    contentDescription = "Тема",
                    modifier = Modifier.size((buttonDiameterDp * 0.55f).dp),
                    colorFilter = ColorFilter.tint(LauncherColors.TextPrimary),
                )
            }
        }
        itemId == "mirrors" -> {
            val mirrorFoldRevision by MirrorFoldLastCommandStore.revisionFlow.collectAsStateWithLifecycle()
            val mirrorsFolded = remember(mirrorFoldRevision) {
                MirrorFoldLastCommandStore.readLastValue() == MIRROR_FOLD_SWITCH_VALUE_FOLD
            }
            val buttonCircleBg = if (mirrorsFolded) {
                if (isDark) Color(0xFF0369A1) else Color(0xFF38BDF8)
            } else {
                if (isDark) Color(0xFF2D3B4E) else Color(0xFFCBD5E1)
            }
            val buttonCircleBorder = LauncherColors.contentColor(
                if (isDark) Color(0x6038BDF8) else Color(0x4094A3B8),
            )
            Box(
                modifier = Modifier
                    .size(buttonDiameterDp.dp)
                    .clip(CircleShape)
                    .background(buttonCircleBg)
                    .border(1.dp, buttonCircleBorder, CircleShape)
                    .clickable {
                        sendToggleMirrorFold(context)
                    },
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    painter = painterResource(R.drawable.ic_launcher_mirror),
                    contentDescription = "Складывание зеркал",
                    modifier = Modifier.size((buttonDiameterDp * 0.55f).dp),
                    colorFilter = ColorFilter.tint(
                        if (mirrorsFolded) Color.White else LauncherColors.TextPrimary
                    ),
                )
            }
        }
        itemId == "autohold" -> {
            val vehicleControls = rememberLauncherVehicleControlSnapshot(enabled = true)
            val avhActive = vehicleControls.avh == true
            val buttonCircleBg = if (isDark) Color(0xFF2D3B4E) else Color(0xFFCBD5E1)
            val buttonCircleBorder = LauncherColors.contentColor(
                if (isDark) Color(0x6038BDF8) else Color(0x4094A3B8),
            )
            val holdTextColor = if (avhActive) {
                Color(0xFF22C55E)
            } else {
                Color(0xFF9CA3AF)
            }
            Box(
                modifier = Modifier
                    .size(buttonDiameterDp.dp)
                    .clip(CircleShape)
                    .background(buttonCircleBg)
                    .border(1.dp, buttonCircleBorder, CircleShape)
                    .clickable {
                        sendToggleAvh(context)
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "HOLD",
                    color = holdTextColor,
                    fontSize = (buttonDiameterDp * 0.26f).sp,
                    fontWeight = if (avhActive) FontWeight.Bold else FontWeight.Medium,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    softWrap = false,
                    style = TextStyle(
                        platformStyle = PlatformTextStyle(includeFontPadding = false),
                    ),
                )
            }
        }
    }
}

@Composable
private fun RenderTopBarControlItem(
    itemId: String,
    canViewModel: CanDataViewModel,
    tboxViewModel: TboxViewModel?,
    buttonDiameterDp: Int,
    indicatorFontSizeSp: TextUnit,
    indicatorIconSizeDp: Dp,
    indicatorTextStyle: TextStyle,
    isSpacerHighlighted: Boolean,
    context: Context,
) {
    val isDark = LauncherThemeState.darkTheme
    when {
        itemId == "pdc" -> {
            val vehicleControls = rememberLauncherVehicleControlSnapshot(enabled = true)
            val pdcActive = vehicleControls.parkingRadar == true
            val buttonCircleBg = if (pdcActive) {
                if (isDark) Color(0xFF0369A1) else Color(0xFF38BDF8)
            } else {
                if (isDark) Color(0xFF2D3B4E) else Color(0xFFCBD5E1)
            }
            val buttonCircleBorder = LauncherColors.contentColor(
                if (isDark) Color(0x6038BDF8) else Color(0x4094A3B8),
            )
            Box(
                modifier = Modifier
                    .size(buttonDiameterDp.dp)
                    .clip(CircleShape)
                    .background(buttonCircleBg)
                    .border(1.dp, buttonCircleBorder, CircleShape)
                    .clickable {
                        sendToggleParkingRadar(context)
                    },
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    painter = painterResource(R.drawable.ic_widget_parking_radar),
                    contentDescription = "Парктроники",
                    modifier = Modifier.size((buttonDiameterDp * 0.55f).dp),
                    colorFilter = ColorFilter.tint(
                        if (pdcActive) Color.White else LauncherColors.TextPrimary
                    ),
                )
            }
        }
        itemId == "rear_fog" -> {
            val vehicleControls = rememberLauncherVehicleControlSnapshot(enabled = true)
            val fogActive = vehicleControls.rearFogLight == true
            val buttonCircleBg = if (fogActive) {
                if (isDark) Color(0xFF0369A1) else Color(0xFF38BDF8)
            } else {
                if (isDark) Color(0xFF2D3B4E) else Color(0xFFCBD5E1)
            }
            val buttonCircleBorder = LauncherColors.contentColor(
                if (isDark) Color(0x6038BDF8) else Color(0x4094A3B8),
            )
            Box(
                modifier = Modifier
                    .size(buttonDiameterDp.dp)
                    .clip(CircleShape)
                    .background(buttonCircleBg)
                    .border(1.dp, buttonCircleBorder, CircleShape)
                    .clickable {
                        sendToggleRearFogLight(context)
                    },
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    painter = painterResource(R.drawable.ic_launcher_rear_fog),
                    contentDescription = "Задняя ПТФ",
                    modifier = Modifier.size((buttonDiameterDp * 0.55f).dp),
                    colorFilter = ColorFilter.tint(
                        if (fogActive) Color.White else LauncherColors.TextPrimary
                    ),
                )
            }
        }
        itemId == "hdc" -> {
            val vehicleControls = rememberLauncherVehicleControlSnapshot(enabled = true)
            val hdcActive = vehicleControls.hdc == true
            val buttonCircleBg = if (hdcActive) {
                if (isDark) Color(0xFF0369A1) else Color(0xFF38BDF8)
            } else {
                if (isDark) Color(0xFF2D3B4E) else Color(0xFFCBD5E1)
            }
            val buttonCircleBorder = LauncherColors.contentColor(
                if (isDark) Color(0x6038BDF8) else Color(0x4094A3B8),
            )
            Box(
                modifier = Modifier
                    .size(buttonDiameterDp.dp)
                    .clip(CircleShape)
                    .background(buttonCircleBg)
                    .border(1.dp, buttonCircleBorder, CircleShape)
                    .clickable {
                        sendToggleHdc(context)
                    },
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    painter = painterResource(R.drawable.ic_launcher_hdc),
                    contentDescription = "Помощь на спуске",
                    modifier = Modifier.size((buttonDiameterDp * 0.55f).dp),
                    colorFilter = ColorFilter.tint(
                        if (hdcActive) Color.White else LauncherColors.TextPrimary
                    ),
                )
            }
        }
        itemId == "esc_off" -> {
            val vehicleControls = rememberLauncherVehicleControlSnapshot(enabled = true)
            val isEscOff = vehicleControls.escOff == true
            val accentColor = LauncherColors.contentColor(
                if (isEscOff) Color(0xFFEF4444) else Color(0xFF10B981)
            )
            val buttonCircleBg = if (isDark) Color(0xFF2D3B4E) else Color(0xFFCBD5E1)
            Box(
                modifier = Modifier
                    .size(buttonDiameterDp.dp)
                    .clip(CircleShape)
                    .background(buttonCircleBg)
                    .border(1.5.dp, accentColor, CircleShape)
                    .clickable {
                        sendToggleEscOff(context)
                    },
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    painter = painterResource(R.drawable.ic_esp_icon),
                    contentDescription = stringResource(
                        if (isEscOff) R.string.top_shade_esp_off else R.string.top_shade_esp_on
                    ),
                    modifier = Modifier.size((buttonDiameterDp * 0.55f).dp),
                    colorFilter = ColorFilter.tint(accentColor),
                )
            }
        }
        itemId == "avm" -> {
            val buttonCircleBg = if (isDark) Color(0xFF2D3B4E) else Color(0xFFCBD5E1)
            val buttonCircleBorder = LauncherColors.contentColor(
                if (isDark) Color(0x6038BDF8) else Color(0x4094A3B8),
            )
            Box(
                modifier = Modifier
                    .size(buttonDiameterDp.dp)
                    .clip(CircleShape)
                    .background(buttonCircleBg)
                    .border(1.dp, buttonCircleBorder, CircleShape)
                    .clickable {
                        launchLauncherAppFullscreen(context, "com.mengbo.avm")
                    },
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    painter = painterResource(R.drawable.ic_launcher_avm),
                    contentDescription = "Камеры 360",
                    modifier = Modifier.size((buttonDiameterDp * 0.55f).dp),
                    colorFilter = ColorFilter.tint(LauncherColors.TextPrimary),
                )
            }
        }
        itemId == "screen_off" -> {
            val buttonCircleBg = if (isDark) Color(0xFF2D3B4E) else Color(0xFFCBD5E1)
            val buttonCircleBorder = LauncherColors.contentColor(
                if (isDark) Color(0x6038BDF8) else Color(0x4094A3B8),
            )
            Box(
                modifier = Modifier
                    .size(buttonDiameterDp.dp)
                    .clip(CircleShape)
                    .background(buttonCircleBg)
                    .border(1.dp, buttonCircleBorder, CircleShape)
                    .clickable {
                        LauncherScreenOffActivity.show(context)
                    },
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    painter = painterResource(R.drawable.ic_widget_screen_off),
                    contentDescription = stringResource(R.string.top_shade_tile_screen_off),
                    modifier = Modifier.size((buttonDiameterDp * 0.55f).dp),
                    colorFilter = ColorFilter.tint(LauncherColors.TextPrimary),
                )
            }
        }
    }
}

@Composable
private fun LauncherDraggableTopBarItem(
    itemId: String,
    index: Int,
    totalCount: Int,
    isRightSide: Boolean = false,
    topBarHeightDp: Int = 48,
    context: Context = LocalContext.current,
    onDragStateChange: (Boolean) -> Unit = {},
    onReorder: (fromIndex: Int, toIndex: Int) -> Unit,
    onMoveSide: () -> Unit = {},
    onRemove: () -> Unit,
    content: @Composable () -> Unit,
) {
    var offsetX by remember { mutableFloatStateOf(0f) }
    var offsetY by remember { mutableFloatStateOf(0f) }
    var isDragging by remember { mutableStateOf(false) }
    var itemWidthPx by remember { mutableFloatStateOf(0f) }

    val latestItemWidthPx by rememberUpdatedState(itemWidthPx)
    val latestOnDragStateChange by rememberUpdatedState(onDragStateChange)
    val latestOnReorder by rememberUpdatedState(onReorder)
    val latestOnMoveSide by rememberUpdatedState(onMoveSide)
    val latestOnRemove by rememberUpdatedState(onRemove)

    val density = LocalDensity.current
    val removeThresholdPx = remember(density) { with(density) { 20.dp.toPx() } }
    val isRemoving = isDragging && offsetY > removeThresholdPx

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxHeight()
            .zIndex(if (isDragging) 100f else 0f)
            .onGloballyPositioned { coordinates ->
                itemWidthPx = coordinates.size.width.toFloat()
            }
            .offset { IntOffset(offsetX.roundToInt(), offsetY.roundToInt()) }
            .graphicsLayer {
                alpha = if (isRemoving) 0.30f else if (isDragging) 0.80f else 1.0f
                scaleX = if (isDragging) 1.10f else 1.0f
                scaleY = if (isDragging) 1.10f else 1.0f
            }
            .pointerInput(itemId, index, totalCount, isRightSide, topBarHeightDp) {
                detectDraggableTopBarItem(
                    density = density,
                    topBarHeightDp = topBarHeightDp,
                    context = context,
                    index = index,
                    totalCount = totalCount,
                    isRightSide = isRightSide,
                    getItemWidthPx = { latestItemWidthPx },
                    onDragStateChange = { dragging ->
                        isDragging = dragging
                        latestOnDragStateChange(dragging)
                    },
                    onReorder = { fromIdx, toIdx -> latestOnReorder(fromIdx, toIdx) },
                    onMoveSide = { latestOnMoveSide() },
                    onRemove = { latestOnRemove() },
                    onOffsetChange = { dx, dy ->
                        offsetX = dx
                        offsetY = dy
                    },
                )
            },
    ) {
        content()
    }
}

@Composable
private fun LauncherTopBarHeadlightsIcon(
    raw: Int,
    iconSizeDp: Dp,
) {
    val (iconRes, tintColor) = when (raw) {
        LIGHT_CONTROL_AUTO -> R.drawable.ic_headlights_auto to Color(0xFF22C55E)
        LIGHT_CONTROL_LOW_BEAM -> R.drawable.ic_headlights_low_beam to Color(0xFF38BDF8)
        LIGHT_CONTROL_POSITION -> R.drawable.ic_headlights_position to Color(0xFF38BDF8)
        else -> R.drawable.ic_headlights_off to Color(0xFF6B7280)
    }
    Box(modifier = Modifier.size(iconSizeDp), contentAlignment = Alignment.Center) {
        Image(
            painter = painterResource(iconRes),
            contentDescription = stringResource(R.string.launcher_vs_headlights),
            modifier = Modifier.size(iconSizeDp),
            colorFilter = ColorFilter.tint(tintColor),
        )
    }
}

@Composable
internal fun LauncherHeaderStatusIcons(
    tboxViewModel: TboxViewModel,
    modifier: Modifier = Modifier,
    showVehicleAlerts: Boolean = true,
    indicatorIconSizeDp: Dp = 18.dp,
) {
    val context = LocalContext.current
    val tboxConnected by tboxViewModel.tboxConnected.collectAsStateWithLifecycle()
    val netState by tboxViewModel.netState.collectAsStateWithLifecycle()
    val wifiConnected = rememberWifiConnected()
    val wifiLevel = rememberWifiLevel(wifiConnected)
    val bluetoothStatus = rememberBluetoothStatus()
    val canMode by UniversalCanRepository.mode.collectAsStateWithLifecycle()
    val watchWpcStatus = canMode == HeadUnitCanMode.Android9MbCan
    val wpcStatus by UniversalCanRepository.wpcStatus.collectAsStateWithLifecycle()
    LaunchedEffect(watchWpcStatus) {
        if (watchWpcStatus) {
            UniversalCanRepository.setSourceSignals(
                "status_bar_wpc",
                setOf(MbCanSignal.WirelessChargingStatus),
            )
            UniversalCanRepository.refreshSignalsNow(listOf(MbCanSignal.WirelessChargingStatus))
        } else {
            UniversalCanRepository.enqueueClearSource("status_bar_wpc")
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            UniversalCanRepository.enqueueClearSource("status_bar_wpc")
        }
    }
    val wirelessChargingActive = watchWpcStatus && isWirelessChargingActive(wpcStatus)

    val tbmRepo = remember(context) { TbmRepositoryProvider.get(context) }
    val tbmConnState by tbmRepo.connectionState.collectAsStateWithLifecycle()
    val tbmModemSignalLevel by tbmRepo.modemSignalLevel.collectAsStateWithLifecycle()
    val tbmModemNetStatus by tbmRepo.modemNetStatus.collectAsStateWithLifecycle()
    val isTbmConnected = tbmConnState is TbmConnectionState.Connected

    val tboxCellularRevision by LauncherAppConfigStore.topBarCellularNetworkTypeVisibleRevisionFlow
        .collectAsStateWithLifecycle()
    val tboxCellularVisible = remember(context, tboxCellularRevision) {
        LauncherAppConfigStore.topBarCellularNetworkTypeVisible(context)
    }

    val modemCellularRevision by LauncherAppConfigStore.topBarModemCellularVisibleRevisionFlow
        .collectAsStateWithLifecycle()
    val modemCellularVisible = remember(context, modemCellularRevision) {
        LauncherAppConfigStore.topBarModemCellularVisible(context)
    }

    val tboxCellularInfo = remember(
        tboxConnected,
        netState.signalLevel,
        netState.netStatus,
        netState.csq,
    ) {
        resolveTboxCellularSignalInfo(
            tboxConnected = tboxConnected,
            netStateSignalLevel = netState.signalLevel,
            netStateNetStatus = netState.netStatus,
            netStateCsq = netState.csq,
        )
    }

    val tbmCellularInfo = remember(
        isTbmConnected,
        tbmModemSignalLevel,
        tbmModemNetStatus,
    ) {
        resolveTbmCellularSignalInfo(
            isTbmConnected = isTbmConnected,
            tbmModemSignalLevel = tbmModemSignalLevel,
            tbmModemNetStatus = tbmModemNetStatus,
        )
    }

    val iconSpacing = (indicatorIconSizeDp.value * (7f / 18f)).dp.coerceAtLeast(3.dp)
    val cellularTextSize = (indicatorIconSizeDp.value * (11f / 18f)).sp
    val cellularTextStyle = TextStyle(
        fontSize = cellularTextSize,
        lineHeight = cellularTextSize,
        fontWeight = FontWeight.Bold,
        platformStyle = PlatformTextStyle(includeFontPadding = false),
        lineHeightStyle = LineHeightStyle(
            alignment = LineHeightStyle.Alignment.Center,
            trim = LineHeightStyle.Trim.Both,
        ),
    )

    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(iconSpacing),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (showVehicleAlerts) {
            LauncherVehicleAlertsStrip()
        }
        Box(
            modifier = Modifier
                .size((indicatorIconSizeDp.value * 0.5f).dp.coerceAtLeast(5.dp))
                .clip(CircleShape)
                .background(
                    if (tboxConnected || isTbmConnected) Color(0xFF22C55E) else Color(0xFFEF4444),
                ),
        )
        if (wirelessChargingActive) {
            Image(
                painter = painterResource(R.drawable.ic_launcher_wireless_charging),
                contentDescription = stringResource(R.string.launcher_vs_exp_wireless),
                modifier = Modifier.size((indicatorIconSizeDp.value * 1.15f).dp),
                colorFilter = ColorFilter.tint(StatusIconTint),
            )
        }
        val bluetoothTint = resolveBluetoothStatusIconTint(
            state = bluetoothStatus,
            darkTheme = LauncherThemeState.darkTheme,
        )
        if (bluetoothTint != null) {
            Image(
                painter = painterResource(R.drawable.ic_launcher_bluetooth),
                contentDescription = stringResource(R.string.launcher_vs_bluetooth),
                modifier = Modifier.size((indicatorIconSizeDp.value * 1.15f).dp),
                colorFilter = ColorFilter.tint(bluetoothTint),
            )
        }
        if (wifiConnected) {
            WifiArcsIcon(level = wifiLevel.coerceIn(1, 4), tint = StatusIconTint, modifier = Modifier.size(indicatorIconSizeDp))
        }
        if (tbmCellularInfo.hasData && modemCellularVisible) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (tbmCellularInfo.networkType != null) {
                    Text(
                        text = tbmCellularInfo.networkType,
                        color = StatusIconTint,
                        style = cellularTextStyle,
                    )
                }
                val signalRes = when (tbmCellularInfo.signalLevel.coerceIn(0, 4)) {
                    4 -> R.drawable.signal_4
                    3 -> R.drawable.signal_3
                    2 -> R.drawable.signal_2
                    1 -> R.drawable.signal_1
                    else -> R.drawable.signal_0
                }
                Image(
                    painter = painterResource(signalRes),
                    contentDescription = null,
                    modifier = Modifier.size(indicatorIconSizeDp),
                    colorFilter = ColorFilter.tint(StatusIconTint),
                )
            }
        }
        if (tboxCellularInfo.hasData && tboxCellularVisible) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (tboxCellularInfo.networkType != null) {
                    Text(
                        text = tboxCellularInfo.networkType,
                        color = StatusIconTint,
                        style = cellularTextStyle,
                    )
                }
                val signalRes = when (tboxCellularInfo.signalLevel.coerceIn(0, 4)) {
                    4 -> R.drawable.signal_4
                    3 -> R.drawable.signal_3
                    2 -> R.drawable.signal_2
                    1 -> R.drawable.signal_1
                    else -> R.drawable.signal_0
                }
                Image(
                    painter = painterResource(signalRes),
                    contentDescription = null,
                    modifier = Modifier.size(indicatorIconSizeDp),
                    colorFilter = ColorFilter.tint(StatusIconTint),
                )
            }
        }
    }
}

internal data class SatelliteInfo(
    val visibleSatellites: Int = 0,
    val usingSatellites: Int = 0,
    val hasFix: Boolean = false,
    val isInertial: Boolean = false,
    val isImo: Boolean = false,
)

internal const val SATELLITE_COUNT_STALE_TIMEOUT_MS = 180_000L

internal fun isSatelliteCountStale(lastChangeTime: Long?, now: Long): Boolean =
    lastChangeTime != null && now - lastChangeTime >= SATELLITE_COUNT_STALE_TIMEOUT_MS

internal fun resolveSatelliteInfo(
    isTbmGeoAvailable: Boolean,
    tbmSatVisible: Int?,
    tbmSatUsed: Int?,
    tbmFixValid: Boolean?,
    tbmLocateStatus: Boolean?,
    tbmSpeedSource: String?,
    isTboxLocFresh: Boolean,
    locValues: LocValues,
    isSatelliteCountStale: Boolean = false,
): SatelliteInfo {
    return when {
        isTbmGeoAvailable -> {
            val visible = tbmSatVisible ?: tbmSatUsed ?: 0
            val used = tbmSatUsed ?: 0
            val hasLocFix = tbmFixValid == true || tbmLocateStatus == true || used > 0
            val speedSourceLower = tbmSpeedSource?.lowercase()
            val isInertialSpeedSource = speedSourceLower == "inertial" && used == 0

            if (isInertialSpeedSource) {
                SatelliteInfo(
                    visibleSatellites = maxOf(visible, used),
                    usingSatellites = used,
                    hasFix = false,
                    isInertial = true,
                    isImo = isSatelliteCountStale,
                )
            } else {
                SatelliteInfo(
                    visibleSatellites = maxOf(visible, used),
                    usingSatellites = used,
                    hasFix = hasLocFix,
                    isInertial = false,
                    isImo = isSatelliteCountStale,
                )
            }
        }
        isTboxLocFresh -> {
            val visible = locValues.visibleSatellites
            val used = locValues.usingSatellites

            SatelliteInfo(
                visibleSatellites = visible,
                usingSatellites = used,
                hasFix = locValues.hasGpsFix,
                isInertial = false,
                isImo = isSatelliteCountStale,
            )
        }
        else -> {
            SatelliteInfo(
                visibleSatellites = 0,
                usingSatellites = 0,
                hasFix = false,
                isInertial = false,
            )
        }
    }
}

@Composable
private fun rememberSatelliteInfo(
    tboxConnected: Boolean,
    locValues: LocValues,
): SatelliteInfo {
    val context = LocalContext.current
    val tbmRepo = remember(context) { TbmRepositoryProvider.get(context) }
    val tbmConnState by tbmRepo.connectionState.collectAsStateWithLifecycle()
    val tbmSatVisible by tbmRepo.geoSatellitesVisible.collectAsStateWithLifecycle()
    val tbmSatUsed by tbmRepo.geoSatellitesUsed.collectAsStateWithLifecycle()
    val tbmFixValid by tbmRepo.geoFixValid.collectAsStateWithLifecycle()
    val tbmLocateStatus by tbmRepo.locateStatusSignal.collectAsStateWithLifecycle()
    val tbmSpeedSource by tbmRepo.geoSpeedSource.collectAsStateWithLifecycle()

    var pollTick by remember { mutableStateOf(0) }
    val isTbmConnected = tbmConnState is TbmConnectionState.Connected
    val isTbmGeoAvailable = isTbmConnected && (tbmSatVisible != null || tbmSatUsed != null || tbmFixValid != null || tbmLocateStatus != null)

    val now = System.currentTimeMillis()
    val isTboxLocFresh = tboxConnected &&
            locValues.updateTime != null &&
            (now - locValues.updateTime.time <= 15_000L) &&
            (pollTick >= 0)

    LaunchedEffect(isTbmGeoAvailable, isTboxLocFresh) {
        if (!isTbmGeoAvailable || !isTboxLocFresh) {
            while (true) {
                delay(10_000L)
                pollTick++
            }
        }
    }

    val satelliteCounts = when {
        isTbmGeoAvailable -> (tbmSatVisible ?: tbmSatUsed ?: 0) to (tbmSatUsed ?: 0)
        isTboxLocFresh -> locValues.visibleSatellites to locValues.usingSatellites
        else -> null
    }
    var previousSatelliteCounts by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var lastSatelliteCountChangeTime by remember { mutableStateOf<Long?>(null) }
    var satelliteClock by remember { mutableStateOf(System.currentTimeMillis()) }

    LaunchedEffect(satelliteCounts) {
        val currentTime = System.currentTimeMillis()
        satelliteClock = currentTime
        if (satelliteCounts == null) {
            previousSatelliteCounts = null
            lastSatelliteCountChangeTime = null
        } else if (satelliteCounts != previousSatelliteCounts) {
            previousSatelliteCounts = satelliteCounts
            lastSatelliteCountChangeTime = currentTime
        }
    }
    LaunchedEffect(satelliteCounts != null, lastSatelliteCountChangeTime) {
        if (satelliteCounts != null) {
            while (true) {
                delay(1_000L)
                satelliteClock = System.currentTimeMillis()
            }
        }
    }

    return resolveSatelliteInfo(
        isTbmGeoAvailable = isTbmGeoAvailable,
        tbmSatVisible = tbmSatVisible,
        tbmSatUsed = tbmSatUsed,
        tbmFixValid = tbmFixValid,
        tbmLocateStatus = tbmLocateStatus,
        tbmSpeedSource = tbmSpeedSource,
        isTboxLocFresh = isTboxLocFresh,
        locValues = locValues,
        isSatelliteCountStale = isSatelliteCountStale(lastSatelliteCountChangeTime, satelliteClock),
    )
}

@Composable
private fun WifiArcsIcon(
    level: Int,
    tint: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = Modifier.size(18.dp).then(modifier)) {
        val cx = size.width * 0.5f
        val cy = size.height * 0.86f
        val stroke = size.minDimension * 0.13f
        drawCircle(
            color = tint,
            radius = stroke * 0.55f,
            center = Offset(cx, cy),
        )
        listOf(
            0.30f to 2,
            0.52f to 3,
            0.74f to 4,
        ).forEach { (frac, need) ->
            val radius = size.minDimension * frac
            val active = level >= need
            drawArc(
                color = tint.copy(alpha = if (active) 1f else 0.22f),
                startAngle = 225f,
                sweepAngle = 90f,
                useCenter = false,
                topLeft = Offset(cx - radius, cy - radius),
                size = Size(radius * 2f, radius * 2f),
                style = Stroke(width = stroke, cap = StrokeCap.Round),
            )
        }
    }
}

internal data class CellularSignalInfo(
    val hasData: Boolean = false,
    val signalLevel: Int = 0,
    val networkType: String? = null,
)

internal fun resolveCellularSignalLevel(rawSignal: Int?): Int {
    if (rawSignal == null) return 0
    return when {
        rawSignal in 0..4 -> rawSignal
        rawSignal == 99 || rawSignal < 0 -> 0
        rawSignal <= 7 -> 1
        rawSignal <= 14 -> 2
        rawSignal <= 19 -> 3
        rawSignal <= 31 -> 4
        else -> 4
    }
}

internal fun resolveTboxCellularSignalInfo(
    tboxConnected: Boolean,
    netStateSignalLevel: Int,
    netStateNetStatus: String,
    netStateCsq: Int,
): CellularSignalInfo {
    val networkType = mobileNetworkTypeLabel(netStateNetStatus)
    val hasData = tboxConnected && (
        (netStateCsq != 99 && netStateCsq >= 0) ||
        netStateSignalLevel > 0 ||
        networkType != null ||
        (netStateNetStatus.isNotBlank() &&
            !netStateNetStatus.equals("нет сети", ignoreCase = true) &&
            !netStateNetStatus.equals("-", ignoreCase = true))
    )

    return if (hasData) {
        CellularSignalInfo(
            hasData = true,
            signalLevel = netStateSignalLevel.coerceIn(0, 4),
            networkType = networkType,
        )
    } else {
        CellularSignalInfo(hasData = false)
    }
}

internal fun resolveTbmCellularSignalInfo(
    isTbmConnected: Boolean,
    tbmModemSignalLevel: Int?,
    tbmModemNetStatus: String?,
): CellularSignalInfo {
    val tbmNetworkType = mobileNetworkTypeLabel(tbmModemNetStatus ?: "")
    val hasTbmSignal = tbmModemSignalLevel != null && tbmModemSignalLevel != 99 && tbmModemSignalLevel >= 0
    val hasData = isTbmConnected && (hasTbmSignal || tbmNetworkType != null)

    return if (hasData) {
        val resolvedLevel = resolveCellularSignalLevel(tbmModemSignalLevel)
        val resolvedType = tbmNetworkType ?: "4G"
        CellularSignalInfo(
            hasData = true,
            signalLevel = resolvedLevel,
            networkType = resolvedType,
        )
    } else {
        CellularSignalInfo(hasData = false)
    }
}

@Composable
internal fun LauncherTopBarModemCellularWidget(
    indicatorIconSizeDp: Dp,
    indicatorFontSizeSp: TextUnit,
    modifier: Modifier = Modifier,
    indicatorTextStyle: TextStyle? = null,
) {
    val context = LocalContext.current
    val tbmRepo = remember(context) { TbmRepositoryProvider.get(context) }
    val tbmConnState by tbmRepo.connectionState.collectAsStateWithLifecycle()
    val tbmModemSignalLevel by tbmRepo.modemSignalLevel.collectAsStateWithLifecycle()
    val tbmModemNetStatus by tbmRepo.modemNetStatus.collectAsStateWithLifecycle()
    val isTbmConnected = tbmConnState is TbmConnectionState.Connected

    val cellularInfo = remember(isTbmConnected, tbmModemSignalLevel, tbmModemNetStatus) {
        resolveTbmCellularSignalInfo(isTbmConnected, tbmModemSignalLevel, tbmModemNetStatus)
    }

    if (cellularInfo.hasData) {
        Row(
            modifier = modifier,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (cellularInfo.networkType != null) {
                val textStyle = indicatorTextStyle?.copy(
                    fontSize = indicatorFontSizeSp,
                    lineHeight = indicatorFontSizeSp,
                    fontWeight = FontWeight.Bold,
                ) ?: TextStyle(
                    fontSize = indicatorFontSizeSp,
                    lineHeight = indicatorFontSizeSp,
                    fontWeight = FontWeight.Bold,
                    platformStyle = PlatformTextStyle(includeFontPadding = false),
                    lineHeightStyle = LineHeightStyle(
                        alignment = LineHeightStyle.Alignment.Center,
                        trim = LineHeightStyle.Trim.Both,
                    ),
                )
                Text(
                    text = cellularInfo.networkType,
                    color = IndicatorIconTint,
                    style = textStyle,
                )
            }
            val signalRes = when (cellularInfo.signalLevel.coerceIn(0, 4)) {
                4 -> R.drawable.signal_4
                3 -> R.drawable.signal_3
                2 -> R.drawable.signal_2
                1 -> R.drawable.signal_1
                else -> R.drawable.signal_0
            }
            Image(
                painter = painterResource(signalRes),
                contentDescription = "Сотовая связь модема",
                modifier = Modifier.size(indicatorIconSizeDp),
                colorFilter = ColorFilter.tint(IndicatorIconTint),
            )
        }
    }
}

@Composable
internal fun LauncherTopBarRecWidget(
    indicatorIconSizeDp: Dp,
    indicatorFontSizeSp: TextUnit,
    modifier: Modifier = Modifier,
    indicatorTextStyle: TextStyle? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    LaunchedEffect(context) {
        vad.dashing.tbox.camd.CamdCameraRepository.startStatusPolling(context)
    }
    val status by vad.dashing.tbox.camd.CamdCameraRepository.status.collectAsStateWithLifecycle()
    val recState = status.resolveRecIndicatorState()
    val isRecorderOn = recState != vad.dashing.tbox.camd.CamdRecIndicatorState.OFF

    val iconRes = when (recState) {
        vad.dashing.tbox.camd.CamdRecIndicatorState.ACTIVE -> R.drawable.ic_camd_rec_active
        vad.dashing.tbox.camd.CamdRecIndicatorState.STANDBY -> R.drawable.ic_camd_rec_standby
        vad.dashing.tbox.camd.CamdRecIndicatorState.OFF -> R.drawable.ic_camd_rec_idle
    }
    val labelColor = when (recState) {
        vad.dashing.tbox.camd.CamdRecIndicatorState.ACTIVE -> Color(0xFFEF4444)
        vad.dashing.tbox.camd.CamdRecIndicatorState.STANDBY -> LauncherColors.AccentBlue
        vad.dashing.tbox.camd.CamdRecIndicatorState.OFF -> LauncherColors.TextMuted
    }

    val textStyle = indicatorTextStyle?.copy(
        fontSize = indicatorFontSizeSp,
        lineHeight = indicatorFontSizeSp,
    ) ?: TextStyle(
        fontSize = indicatorFontSizeSp,
        lineHeight = indicatorFontSizeSp,
        fontWeight = FontWeight.Light,
        platformStyle = PlatformTextStyle(includeFontPadding = false),
        lineHeightStyle = LineHeightStyle(
            alignment = LineHeightStyle.Alignment.Center,
            trim = LineHeightStyle.Trim.Both,
        ),
    )

    Row(
        modifier = modifier.clickable(
            interactionSource = remember { MutableInteractionSource() },
            indication = null,
            onClick = {
                scope.launch {
                    vad.dashing.tbox.camd.CamdCameraRepository.setRecorderEnabled(context, !isRecorderOn)
                }
            },
        ),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Image(
            painter = painterResource(iconRes),
            contentDescription = "Rec",
            modifier = Modifier.size(indicatorIconSizeDp),
        )
        Text(
            text = "Rec",
            color = labelColor,
            style = textStyle,
        )
    }
}

private fun mobileNetworkTypeLabel(netStatus: String?): String? {
    if (netStatus.isNullOrBlank()) return null
    val upper = netStatus.uppercase().trim()
    return when {
        upper in setOf("2G", "3G", "4G", "5G", "LTE") -> upper
        upper.contains("4G") || upper.contains("LTE") -> "4G"
        upper.contains("3G") || upper.contains("HSPA") || upper.contains("UMTS") || upper.contains("WCDMA") -> "3G"
        upper.contains("2G") || upper.contains("EDGE") || upper.contains("GPRS") || upper.contains("GSM") -> "2G"
        upper.contains("5G") || upper.contains("NR") -> "5G"
        upper == "4" -> "4G"
        upper == "3" -> "3G"
        upper == "2" -> "2G"
        upper == "5" -> "5G"
        else -> null
    }
}

@Composable
private fun rememberWifiConnected(): Boolean {
    val context = LocalContext.current
    val connectivityManager = remember(context) {
        runCatching { context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager }.getOrNull()
    }
    var wifiConnected by remember { mutableStateOf(readWifiConnected(connectivityManager)) }
    DisposableEffect(connectivityManager) {
        val cm = connectivityManager ?: return@DisposableEffect onDispose { }
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                wifiConnected = readWifiConnected(cm)
            }

            override fun onLost(network: Network) {
                wifiConnected = readWifiConnected(cm)
            }

            override fun onCapabilitiesChanged(
                network: Network,
                networkCapabilities: NetworkCapabilities,
            ) {
                wifiConnected = readWifiConnected(cm)
            }
        }
        runCatching { cm.registerDefaultNetworkCallback(callback) }
        onDispose { runCatching { cm.unregisterNetworkCallback(callback) } }
    }
    return wifiConnected
}

@Composable
private fun rememberWifiLevel(wifiConnected: Boolean): Int {
    val context = LocalContext.current
    var level by remember { mutableIntStateOf(0) }
    DisposableEffect(wifiConnected) {
        if (!wifiConnected) {
            level = 0
            onDispose { }
        } else {
            level = readWifiSignalLevel(context)
            val handler = android.os.Handler(android.os.Looper.getMainLooper())
            val runnable = object : Runnable {
                override fun run() {
                    level = readWifiSignalLevel(context)
                    handler.postDelayed(this, 3000L)
                }
            }
            handler.postDelayed(runnable, 3000L)
            onDispose { handler.removeCallbacks(runnable) }
        }
    }
    return if (wifiConnected) level else 0
}

private fun readWifiConnected(connectivityManager: ConnectivityManager?): Boolean {
    val cm = connectivityManager ?: return false
    return runCatching {
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
    }.getOrDefault(false)
}

@Suppress("DEPRECATION")
private fun readWifiSignalLevel(context: Context): Int {
    return runCatching {
        val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            ?: return 0
        val info = wifiManager.connectionInfo ?: return 0
        if (info.networkId == -1) return 0
        WifiManager.calculateSignalLevel(info.rssi, 5).coerceIn(0, 4)
    }.getOrDefault(0)
}

private const val BT_PROFILE_A2DP_SINK = 11
private const val BT_PROFILE_HEADSET_CLIENT = 16
private const val ACTION_A2DP_CONNECTION_STATE_CHANGED =
    "android.bluetooth.a2dp.profile.action.CONNECTION_STATE_CHANGED"
private const val ACTION_HEADSET_CONNECTION_STATE_CHANGED =
    "android.bluetooth.headset.profile.action.CONNECTION_STATE_CHANGED"
private const val ACTION_A2DP_SINK_CONNECTION_STATE_CHANGED =
    "android.bluetooth.a2dp-sink.profile.action.CONNECTION_STATE_CHANGED"
private const val ACTION_HFP_CLIENT_CONNECTION_STATE_CHANGED =
    "android.bluetooth.headsetclient.profile.action.CONNECTION_STATE_CHANGED"

internal enum class BluetoothStatusBarState {
    Disabled,
    EnabledDisconnected,
    Connected,
}

internal fun resolveBluetoothStatusIconTint(
    state: BluetoothStatusBarState,
    darkTheme: Boolean,
): Color? = when (state) {
    BluetoothStatusBarState.Disabled -> null
    BluetoothStatusBarState.EnabledDisconnected -> LauncherColors.contentColor(
        if (darkTheme) Color(0xFF6B7280) else Color(0xFF9CA3AF),
    )
    BluetoothStatusBarState.Connected -> LauncherColors.contentColor(
        if (darkTheme) Color(0xFF3B82F6) else Color(0xFF1D4ED8),
    )
}

@Composable
private fun rememberBluetoothStatus(): BluetoothStatusBarState {
    val context = LocalContext.current
    var status by remember { mutableStateOf(readBluetoothStatus(context)) }

    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                val action = intent?.action
                status = when (action) {
                    BluetoothAdapter.ACTION_STATE_CHANGED -> {
                        val btState = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, -1)
                        if (btState == BluetoothAdapter.STATE_OFF || btState == BluetoothAdapter.STATE_TURNING_OFF) {
                            BluetoothStatusBarState.Disabled
                        } else {
                            readBluetoothStatus(context)
                        }
                    }
                    BluetoothAdapter.ACTION_CONNECTION_STATE_CHANGED -> {
                        val connState = intent.getIntExtra(BluetoothAdapter.EXTRA_CONNECTION_STATE, -1)
                        if (connState == BluetoothAdapter.STATE_CONNECTED && isBluetoothAdapterEnabled(context)) {
                            BluetoothStatusBarState.Connected
                        } else {
                            readBluetoothStatus(context)
                        }
                    }
                    ACTION_A2DP_CONNECTION_STATE_CHANGED,
                    ACTION_HEADSET_CONNECTION_STATE_CHANGED,
                    ACTION_A2DP_SINK_CONNECTION_STATE_CHANGED,
                    ACTION_HFP_CLIENT_CONNECTION_STATE_CHANGED -> {
                        val profileState = intent.getIntExtra(BluetoothProfile.EXTRA_STATE, -1)
                        if (profileState == BluetoothProfile.STATE_CONNECTED && isBluetoothAdapterEnabled(context)) {
                            BluetoothStatusBarState.Connected
                        } else {
                            readBluetoothStatus(context)
                        }
                    }
                    BluetoothDevice.ACTION_ACL_CONNECTED -> {
                        if (isBluetoothAdapterEnabled(context)) {
                            BluetoothStatusBarState.Connected
                        } else {
                            BluetoothStatusBarState.Disabled
                        }
                    }
                    BluetoothDevice.ACTION_ACL_DISCONNECTED -> readBluetoothStatus(context)
                    else -> readBluetoothStatus(context)
                }
            }
        }
        val filter = IntentFilter().apply {
            addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
            addAction(BluetoothAdapter.ACTION_CONNECTION_STATE_CHANGED)
            addAction(ACTION_A2DP_CONNECTION_STATE_CHANGED)
            addAction(ACTION_HEADSET_CONNECTION_STATE_CHANGED)
            addAction(ACTION_A2DP_SINK_CONNECTION_STATE_CHANGED)
            addAction(ACTION_HFP_CLIENT_CONNECTION_STATE_CHANGED)
            addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
            addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
        }
        runCatching { context.registerReceiver(receiver, filter) }
        onDispose {
            runCatching { context.unregisterReceiver(receiver) }
        }
    }

    LaunchedEffect(Unit) {
        while (isActive) {
            delay(5000L)
            status = readBluetoothStatus(context)
        }
    }

    return status
}

@Suppress("MissingPermission")
private fun resolveBluetoothAdapter(context: Context): BluetoothAdapter? {
    val bluetoothManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    return bluetoothManager?.adapter ?: @Suppress("DEPRECATION") BluetoothAdapter.getDefaultAdapter()
}

@Suppress("MissingPermission")
private fun isBluetoothAdapterEnabled(context: Context): Boolean {
    return runCatching { resolveBluetoothAdapter(context)?.isEnabled == true }.getOrDefault(false)
}

internal fun resolveBluetoothStatusState(
    adapterEnabled: Boolean,
    hasConnectedProfile: Boolean,
    adapterConnectionStateConnected: Boolean,
): BluetoothStatusBarState {
    if (!adapterEnabled) return BluetoothStatusBarState.Disabled
    return if (hasConnectedProfile || adapterConnectionStateConnected) {
        BluetoothStatusBarState.Connected
    } else {
        BluetoothStatusBarState.EnabledDisconnected
    }
}

@Suppress("MissingPermission")
private fun readBluetoothStatus(context: Context): BluetoothStatusBarState {
    return runCatching {
        val adapter = resolveBluetoothAdapter(context)
        if (adapter == null || !adapter.isEnabled) return BluetoothStatusBarState.Disabled

        val profiles = intArrayOf(
            BluetoothProfile.A2DP,
            BluetoothProfile.HEADSET,
            BT_PROFILE_A2DP_SINK,
            BT_PROFILE_HEADSET_CLIENT,
            BluetoothProfile.GATT,
        )
        val hasConnectedProfile = profiles.any { profile ->
            runCatching { adapter.getProfileConnectionState(profile) }.getOrNull() ==
                BluetoothProfile.STATE_CONNECTED
        }
        val adapterConnState = runCatching {
            adapter.javaClass.getMethod("getConnectionState").invoke(adapter) as? Int
        }.getOrNull()

        resolveBluetoothStatusState(
            adapterEnabled = true,
            hasConnectedProfile = hasConnectedProfile,
            adapterConnectionStateConnected = adapterConnState == BluetoothAdapter.STATE_CONNECTED,
        )
    }.getOrDefault(BluetoothStatusBarState.Disabled)
}

@Composable
private fun rememberCpuUsagePercentage(): Int {
    var cpuUsage by remember { mutableIntStateOf(0) }
    val sampler = remember { LauncherCpuUsageSampler() }
    LaunchedEffect(sampler) {
        var primed = false
        while (isActive) {
            val usage = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                sampler.sample()
            }
            if (usage != null) cpuUsage = usage
            // First call only stores a baseline: take the first real reading quickly.
            delay(if (usage == null && !primed) 500L else 2500L)
            primed = true
        }
    }
    return cpuUsage
}

@Composable
private fun rememberRamUsagePercentage(): Int {
    val context = LocalContext.current
    var ramUsage by remember { mutableIntStateOf(0) }
    LaunchedEffect(context) {
        while (isActive) {
            val usage = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                readRamUsagePercentage(context)
            }
            ramUsage = usage
            delay(3000L)
        }
    }
    return ramUsage
}

private fun readRamUsagePercentage(context: Context): Int {
    return runCatching {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return 0
        val mi = ActivityManager.MemoryInfo()
        am.getMemoryInfo(mi)
        if (mi.totalMem <= 0) return 0
        val used = mi.totalMem - mi.availMem
        ((used.toDouble() / mi.totalMem.toDouble()) * 100.0).toInt().coerceIn(0, 100)
    }.getOrDefault(0)
}
