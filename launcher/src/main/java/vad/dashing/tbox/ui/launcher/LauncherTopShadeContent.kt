package vad.dashing.tbox.ui.launcher

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.wifi.WifiManager
import android.provider.Settings
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import vad.dashing.tbox.CanDataRepository
import vad.dashing.tbox.DclLogRecorder
import vad.dashing.tbox.R
import vad.dashing.tbox.mbcan.HvacCustomMode
import vad.dashing.tbox.mbcan.MbCanBinaryState
import vad.dashing.tbox.mbcan.MbCanEngineFacade
import vad.dashing.tbox.mbcan.MbCanKnownVehiclePropertyId
import vad.dashing.tbox.mbcan.MbCanSeatModeState
import vad.dashing.tbox.mbcan.UniversalCanRepository
import vad.dashing.tbox.phone.dialPhoneNumberOrRequestPermission
import vad.dashing.tbox.tbm.TbmConnectionState
import vad.dashing.tbox.tbm.TbmRepositoryProvider
import vad.dashing.tbox.ui.LauncherAppIconLoader
import androidx.compose.ui.graphics.lerp
import vad.dashing.tbox.ui.HvacTempZone
import vad.dashing.tbox.ui.LIGHT_CONTROL_AUTO
import vad.dashing.tbox.ui.LIGHT_CONTROL_LOW_BEAM
import vad.dashing.tbox.ui.LIGHT_CONTROL_OFF
import vad.dashing.tbox.ui.LIGHT_CONTROL_POSITION
import vad.dashing.tbox.ui.sendAdjustHvacTemperature
import vad.dashing.tbox.ui.sendCycleDriverUnlockMode
import vad.dashing.tbox.ui.sendCycleFcw
import vad.dashing.tbox.ui.sendCycleFrontSeatHeat
import vad.dashing.tbox.ui.sendCycleFrontSeatVent
import vad.dashing.tbox.ui.sendCycleHeadlightsSwitch
import vad.dashing.tbox.ui.sendCycleHomelightDelay
import vad.dashing.tbox.ui.sendCycleHvacCustomMode
import vad.dashing.tbox.ui.sendCycleHvacFanDirection
import vad.dashing.tbox.ui.sendCycleHvacFanSpeed
import vad.dashing.tbox.ui.sendCycleLasSensitivity
import vad.dashing.tbox.ui.sendOpenCloseTrunk
import vad.dashing.tbox.ui.sendSetMbCanProperty
import vad.dashing.tbox.ui.sendToggleAccAutobrake
import vad.dashing.tbox.ui.sendToggleAvh
import vad.dashing.tbox.ui.sendToggleDoorAutoLock
import vad.dashing.tbox.ui.sendToggleDoorIgnOffUnlock
import vad.dashing.tbox.ui.sendToggleEscOff
import vad.dashing.tbox.ui.sendToggleFrontWindscreenHeat
import vad.dashing.tbox.ui.sendToggleHdc
import vad.dashing.tbox.ui.sendToggleHvacAc
import vad.dashing.tbox.ui.sendToggleHvacAirRecirculation
import vad.dashing.tbox.ui.sendToggleHvacAuto
import vad.dashing.tbox.ui.sendToggleHvacDefrosterFront
import vad.dashing.tbox.ui.sendToggleHvacPm25
import vad.dashing.tbox.ui.sendToggleHvacPower
import vad.dashing.tbox.ui.sendToggleHvacSync
import vad.dashing.tbox.ui.sendToggleMbCanProperty
import vad.dashing.tbox.ui.sendToggleMirrorAutofold
import vad.dashing.tbox.ui.sendToggleMirrorFold
import vad.dashing.tbox.ui.sendToggleMirrorReverseTurn
import vad.dashing.tbox.ui.sendToggleParkingRadar
import vad.dashing.tbox.ui.sendToggleRearWindowMirrorsDefrost
import vad.dashing.tbox.ui.sendToggleSteeringWheelHeat
import vad.dashing.tbox.ui.sendToggleWiperMaintenance
import vad.dashing.tbox.ui.sendToggleRearFogLight
import vad.dashing.tbox.MirrorFoldLastCommandStore
import vad.dashing.tbox.MIRROR_FOLD_SWITCH_VALUE_FOLD
import vad.dashing.tbox.resolveDriveModeDisplayLabel
import androidx.compose.ui.graphics.graphicsLayer
import kotlinx.coroutines.flow.MutableStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private val IconResizeWidth: ImageVector by lazy {
    ImageVector.Builder(
        name = "ResizeWidth",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        path(fill = SolidColor(Color.White)) {
            moveTo(6f, 12f)
            lineTo(10f, 8f)
            lineTo(10f, 11f)
            lineTo(14f, 11f)
            lineTo(14f, 8f)
            lineTo(18f, 12f)
            lineTo(14f, 16f)
            lineTo(14f, 13f)
            lineTo(10f, 13f)
            lineTo(10f, 16f)
            close()
        }
    }.build()
}

private val IconResizeHeight: ImageVector by lazy {
    ImageVector.Builder(
        name = "ResizeHeight",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        path(fill = SolidColor(Color.White)) {
            moveTo(12f, 6f)
            lineTo(16f, 10f)
            lineTo(13f, 10f)
            lineTo(13f, 14f)
            lineTo(16f, 14f)
            lineTo(12f, 18f)
            lineTo(8f, 14f)
            lineTo(11f, 14f)
            lineTo(8f, 10f)
            close()
        }
    }.build()
}

private val IconBrightnessSun: ImageVector by lazy {
    ImageVector.Builder(
        name = "BrightnessSun",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        path(fill = SolidColor(Color.White)) {
            moveTo(12f, 7f)
            curveTo(9.24f, 7f, 7f, 9.24f, 7f, 12f)
            curveTo(7f, 14.76f, 9.24f, 17f, 17f, 12f)
            curveTo(17f, 9.24f, 14.76f, 7f, 12f, 7f)
            close()
            moveTo(12f, 2f)
            lineTo(12f, 5f)
            moveTo(12f, 19f)
            lineTo(12f, 22f)
            moveTo(2f, 12f)
            lineTo(5f, 12f)
            moveTo(19f, 12f)
            lineTo(22f, 12f)
        }
    }.build()
}

private val IconVolumeSpeaker: ImageVector by lazy {
    ImageVector.Builder(
        name = "VolumeSpeaker",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        path(fill = SolidColor(Color.White)) {
            moveTo(3f, 9f)
            lineTo(3f, 15f)
            lineTo(7f, 15f)
            lineTo(12f, 19f)
            lineTo(12f, 5f)
            lineTo(7f, 9f)
            close()
            moveTo(16.5f, 12f)
            curveTo(16.5f, 10.23f, 15.48f, 8.71f, 14f, 7.97f)
            lineTo(14f, 16.02f)
            curveTo(15.48f, 15.29f, 16.5f, 13.77f, 16.5f, 12f)
            close()
        }
    }.build()
}

private val IconPhoneVector: ImageVector by lazy {
    ImageVector.Builder(
        name = "PhoneVector",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        path(fill = SolidColor(Color.White)) {
            moveTo(6.62f, 10.79f)
            curveTo(8.06f, 13.62f, 10.38f, 15.94f, 13.21f, 17.38f)
            lineTo(15.41f, 15.18f)
            curveTo(15.69f, 14.9f, 16.08f, 14.82f, 16.43f, 14.93f)
            curveTo(17.55f, 15.3f, 18.75f, 15.5f, 20f, 15.5f)
            curveTo(20.55f, 15.5f, 21f, 15.95f, 21f, 16.5f)
            lineTo(21f, 20f)
            curveTo(21f, 20.55f, 20.55f, 21f, 20f, 21f)
            curveTo(10.61f, 21f, 3f, 13.39f, 3f, 4f)
            curveTo(3f, 3.45f, 3.45f, 3f, 4f, 3f)
            lineTo(7.5f, 3f)
            curveTo(8.05f, 3f, 8.5f, 3.45f, 8.5f, 4f)
            curveTo(8.5f, 5.25f, 8.7f, 6.45f, 9.07f, 7.57f)
            curveTo(9.18f, 7.92f, 9.1f, 8.31f, 8.82f, 8.59f)
            lineTo(6.62f, 10.79f)
            close()
        }
    }.build()
}

private val IconNaviVector: ImageVector by lazy {
    ImageVector.Builder(
        name = "NaviVector",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        path(fill = SolidColor(Color.White)) {
            moveTo(12f, 2f)
            lineTo(4.5f, 20.29f)
            lineTo(5.21f, 21f)
            lineTo(12f, 18f)
            lineTo(18.79f, 21f)
            lineTo(19.5f, 20.29f)
            close()
        }
    }.build()
}

private val IconMicVector: ImageVector by lazy {
    ImageVector.Builder(
        name = "MicVector",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        path(fill = SolidColor(Color.White)) {
            moveTo(12f, 14f)
            curveTo(13.66f, 14f, 15f, 12.66f, 15f, 11f)
            lineTo(15f, 5f)
            curveTo(15f, 3.34f, 13.66f, 2f, 12f, 2f)
            curveTo(10.34f, 2f, 9f, 3.34f, 9f, 5f)
            lineTo(9f, 11f)
            curveTo(9f, 12.66f, 10.34f, 14f, 12f, 14f)
            close()
            moveTo(17f, 11f)
            curveTo(17f, 13.76f, 14.76f, 16f, 12f, 16f)
            curveTo(9.24f, 16f, 7f, 13.76f, 7f, 11f)
            lineTo(5f, 11f)
            curveTo(5f, 14.53f, 7.61f, 17.43f, 11f, 17.9f)
            lineTo(11f, 21f)
            lineTo(13f, 21f)
            lineTo(13f, 17.9f)
            curveTo(16.39f, 17.43f, 19f, 14.53f, 19f, 11f)
            lineTo(17f, 11f)
            close()
        }
    }.build()
}

@Composable
private fun Modifier.shadeSwipeUpDismiss(
    enabled: Boolean,
    onDrag: (Float) -> Unit,
    onDragEnd: (Float) -> Unit,
): Modifier {
    if (!enabled) return this

    val density = LocalDensity.current
    val triggerThresholdPx = with(density) { 36.dp.toPx() }

    return this.pointerInput(enabled) {
        val velocityTracker = VelocityTracker()

        awaitEachGesture {
            val down = awaitFirstDown(pass = PointerEventPass.Initial, requireUnconsumed = false)
            velocityTracker.resetTracking()
            velocityTracker.addPosition(down.uptimeMillis, down.position)

            var totalDeltaY = 0f
            var totalDeltaX = 0f
            var isDraggingUp = false

            while (true) {
                val event = awaitPointerEvent(pass = PointerEventPass.Initial)
                val change = event.changes.firstOrNull { it.id == down.id } ?: break

                if (!change.pressed) break

                velocityTracker.addPosition(change.uptimeMillis, change.position)

                val deltaY = change.position.y - change.previousPosition.y
                val deltaX = change.position.x - change.previousPosition.x
                totalDeltaY += deltaY
                totalDeltaX += deltaX

                if (!isDraggingUp) {
                    if (isSeatAdjustDragActive) return@awaitEachGesture
                    if (totalDeltaY < -triggerThresholdPx && abs(totalDeltaY) > abs(totalDeltaX) * 1.2f) {
                        isDraggingUp = true
                        change.consume()
                        onDrag(totalDeltaY)
                    }
                } else {
                    change.consume()
                    onDrag(deltaY)
                }
            }

            if (isDraggingUp) {
                val velocityY = velocityTracker.calculateVelocity().y
                onDragEnd(velocityY)
            }
        }
    }
}

@Composable
internal fun LauncherTopShadeContent(
    onClose: () -> Unit,
    onHandleDrag: (Float) -> Unit = {},
    onHandleDragEnd: (Float) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val isDark = LauncherThemeState.darkTheme
    val revision by LauncherTopShadeConfigStore.tilesRevisionFlow.collectAsStateWithLifecycle()
    val tiles = remember(context, revision) {
        LauncherTopShadeConfigStore.getTiles(context).toMutableList()
    }
    val appearanceRevision by LauncherTopShadeConfigStore.appearanceRevisionFlow.collectAsStateWithLifecycle()
    var fontScaleOffset by remember(appearanceRevision) {
        mutableFloatStateOf(LauncherTopShadeConfigStore.getFontScaleOffset(context))
    }
    var iconScaleOffset by remember(appearanceRevision) {
        mutableFloatStateOf(LauncherTopShadeConfigStore.getIconScaleOffset(context))
    }
    var numCols by remember(appearanceRevision) {
        mutableIntStateOf(LauncherTopShadeConfigStore.getGridCols(context))
    }
    var numRows by remember(appearanceRevision) {
        mutableIntStateOf(LauncherTopShadeConfigStore.getGridRows(context))
    }
    val fontScale = 1.0f + (fontScaleOffset / 100f)
    val iconScale = 1.0f + (iconScaleOffset / 100f)
    var isEditMode by remember { mutableStateOf(false) }
    var showAddModal by remember { mutableStateOf(false) }
    var selectedTileId by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(isEditMode) {
        if (!isEditMode) {
            selectedTileId = null
        }
    }
    val canViewModel = remember { vad.dashing.tbox.CanDataViewModel() }
    val customWidgetRevision by LauncherCustomWidgetStore.revisionFlow.collectAsStateWithLifecycle()
    val customWidgetsById = remember(context, customWidgetRevision) {
        LauncherCustomWidgetStore.loadWidgets(context).associateBy { it.id }
    }

    // Start 500ms polling for OpenOS A9 volume channels & CAN headrest mode
    DisposableEffect(context) {
        PlatformAudioRepository.startObserving(context)
        onDispose {
            PlatformAudioRepository.stopObserving()
        }
    }

    // Theme adaptive colors
    val shadeBgColor = if (isDark) Color(0xFF0F1115).copy(alpha = 0.32f) else Color(0xFFF3F4F6).copy(alpha = 0.32f)
    val textPrimaryColor = if (isDark) Color.White else Color(0xFF111827)
    val textSecondaryColor = if (isDark) Color.White.copy(alpha = 0.7f) else Color(0xFF4B5563)
    val guideBorderColor = if (isDark) Color.White.copy(alpha = 0.15f) else Color.Black.copy(alpha = 0.15f)
    val guideBgColor = if (isDark) Color.White.copy(alpha = 0.04f) else Color.Black.copy(alpha = 0.04f)
    val handleColor = if (isDark) Color.White.copy(alpha = 0.55f) else Color.Black.copy(alpha = 0.35f)

    // Time ticker
    var currentTimeStr by remember { mutableStateOf("") }
    val dateLocale = Locale.forLanguageTag(stringResource(R.string.top_shade_date_locale))
    LaunchedEffect(dateLocale) {
        val sdf = SimpleDateFormat("HH:mm · EEE, d MMM", dateLocale)
        while (true) {
            currentTimeStr = sdf.format(Date())
            delay(1000L)
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(shadeBgColor)
                .shadeSwipeUpDismiss(
                    enabled = !isEditMode && !showAddModal,
                    onDrag = onHandleDrag,
                    onDragEnd = onHandleDragEnd,
                )
                .padding(16.dp),
        ) {
            // --- TOP HEADER BAR ---
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column {
                    Text(
                        text = stringResource(R.string.top_shade_control_panel),
                        color = textPrimaryColor,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = if (isEditMode) {
                            stringResource(R.string.top_shade_edit_grid_hint, numCols, numRows)
                        } else {
                            currentTimeStr
                        },
                        color = if (isEditMode) LauncherColors.AccentBlue else textSecondaryColor,
                        fontSize = 13.sp,
                        fontWeight = if (isEditMode) FontWeight.SemiBold else FontWeight.Normal,
                    )
                }

                if (isEditMode) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 24.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TopShadeScaleSlider(
                            label = stringResource(R.string.top_shade_font_size),
                            value = fontScaleOffset,
                            isDark = isDark,
                            onValueChange = { newVal ->
                                fontScaleOffset = if (kotlin.math.abs(newVal) < 1.5f) 0f else newVal
                            },
                            onValueChangeFinished = {
                                LauncherTopShadeConfigStore.setFontScaleOffset(context, fontScaleOffset)
                            },
                            onReset = {
                                fontScaleOffset = 0f
                                LauncherTopShadeConfigStore.setFontScaleOffset(context, 0f)
                            },
                            modifier = Modifier.width(220.dp),
                        )

                        Spacer(modifier = Modifier.width(24.dp))

                        TopShadeScaleSlider(
                            label = stringResource(R.string.top_shade_icon_size),
                            value = iconScaleOffset,
                            isDark = isDark,
                            onValueChange = { newVal ->
                                iconScaleOffset = if (kotlin.math.abs(newVal) < 1.5f) 0f else newVal
                            },
                            onValueChangeFinished = {
                                LauncherTopShadeConfigStore.setIconScaleOffset(context, iconScaleOffset)
                            },
                            onReset = {
                                iconScaleOffset = 0f
                                LauncherTopShadeConfigStore.setIconScaleOffset(context, 0f)
                            },
                            modifier = Modifier.width(220.dp),
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    AnimatedVisibility(visible = isEditMode) {
                        TextButton(
                            onClick = { showAddModal = true },
                            modifier = Modifier
                                .padding(end = 8.dp)
                                .background(LauncherColors.AccentBlue, CircleShape),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Add,
                                contentDescription = "Add",
                                tint = Color.White,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(stringResource(R.string.top_shade_add_element), color = Color.White, fontWeight = FontWeight.Bold)
                        }
                    }

                    val editBtnBg = if (isEditMode) {
                        LauncherColors.AccentBlue
                    } else {
                        if (isDark) Color.White.copy(alpha = 0.12f) else Color.Black.copy(alpha = 0.08f)
                    }
                    val editBtnIconTint = if (isEditMode) Color.White else textPrimaryColor

                    IconButton(
                        onClick = { isEditMode = !isEditMode },
                        modifier = Modifier
                            .size(38.dp)
                            .background(editBtnBg, CircleShape),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Edit,
                            contentDescription = "Edit Tiles",
                            tint = editBtnIconTint,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }

            AnimatedVisibility(visible = isEditMode) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 12.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TopShadeGridSlider(
                        label = stringResource(R.string.top_shade_columns_count),
                        value = numCols,
                        isDark = isDark,
                        onValueChange = { numCols = it },
                        onValueChangeFinished = {
                            LauncherTopShadeConfigStore.setGridCols(context, numCols)
                            val next = LauncherTopShadeConfigStore.ensureValidGridCoordinates(tiles, numCols, numRows)
                            LauncherTopShadeConfigStore.setTiles(context, next)
                        },
                        onReset = {
                            numCols = LauncherTopShadeConfigStore.GRID_COLS
                            LauncherTopShadeConfigStore.setGridCols(context, numCols)
                            val next = LauncherTopShadeConfigStore.ensureValidGridCoordinates(tiles, numCols, numRows)
                            LauncherTopShadeConfigStore.setTiles(context, next)
                        },
                        modifier = Modifier.width(280.dp),
                    )
                    Spacer(modifier = Modifier.width(32.dp))
                    TopShadeGridSlider(
                        label = stringResource(R.string.top_shade_rows_count),
                        value = numRows,
                        isDark = isDark,
                        onValueChange = { numRows = it },
                        onValueChangeFinished = {
                            LauncherTopShadeConfigStore.setGridRows(context, numRows)
                            val next = LauncherTopShadeConfigStore.ensureValidGridCoordinates(tiles, numCols, numRows)
                            LauncherTopShadeConfigStore.setTiles(context, next)
                        },
                        onReset = {
                            numRows = LauncherTopShadeConfigStore.GRID_ROWS
                            LauncherTopShadeConfigStore.setGridRows(context, numRows)
                            val next = LauncherTopShadeConfigStore.ensureValidGridCoordinates(tiles, numCols, numRows)
                            LauncherTopShadeConfigStore.setTiles(context, next)
                        },
                        modifier = Modifier.width(280.dp),
                    )
                }
            }

            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                val density = LocalDensity.current
                val gapDp = 6.dp
                val gapPx = with(density) { gapDp.toPx() }

                val availableWidthPx = constraints.maxWidth.toFloat()
                val availableHeightPx = constraints.maxHeight.toFloat()

                val horizontalMetrics = calculateTopShadeGridAxisMetrics(
                    availableSizePx = availableWidthPx,
                    cellCount = numCols,
                    maxCellCount = LauncherTopShadeConfigStore.GRID_COLS,
                    baseGapPx = gapPx,
                )
                val verticalMetrics = calculateTopShadeGridAxisMetrics(
                    availableSizePx = availableHeightPx,
                    cellCount = numRows,
                    maxCellCount = LauncherTopShadeConfigStore.GRID_ROWS,
                    baseGapPx = gapPx,
                )
                val cellWidthPx = horizontalMetrics.cellSizePx
                val cellHeightPx = verticalMetrics.cellSizePx
                val outerXPx = horizontalMetrics.outerMarginPx
                val outerYPx = verticalMetrics.outerMarginPx
                val columnGapPx = horizontalMetrics.gapPx
                val rowGapPx = verticalMetrics.gapPx

                val cellWidthDp = with(density) { cellWidthPx.toDp() }
                val cellHeightDp = with(density) { cellHeightPx.toDp() }
                val positionedTiles = remember(tiles, numCols, numRows) {
                    LauncherTopShadeConfigStore.ensureValidGridCoordinates(tiles, numCols, numRows)
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .then(
                            if (isEditMode) {
                                Modifier.clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                ) { selectedTileId = null }
                            } else {
                                Modifier
                            },
                        ),
                ) {
                    // 1. Grid Cell Background Guides (Shown in Edit Mode)
                    if (isEditMode) {
                        for (r in 0 until numRows) {
                            for (c in 0 until numCols) {
                                val cellXPx = outerXPx + c * (cellWidthPx + columnGapPx)
                                val cellYPx = outerYPx + r * (cellHeightPx + rowGapPx)
                                Box(
                                    modifier = Modifier
                                        .offset { IntOffset(cellXPx.roundToInt(), cellYPx.roundToInt()) }
                                        .size(width = cellWidthDp, height = cellHeightDp)
                                        .border(1.dp, guideBorderColor, CircleShape)
                                        .background(guideBgColor, CircleShape),
                                )
                            }
                        }
                    }

                    // 2. Render Placed Tiles
                    positionedTiles.forEachIndexed { index, item ->
                        key(item.id) {
                            val xPx = outerXPx + item.col * (cellWidthPx + columnGapPx)
                            val yPx = outerYPx + item.row * (cellHeightPx + rowGapPx)
                            val wDp = with(density) { (item.spanX * cellWidthPx + (item.spanX - 1) * columnGapPx).toDp() }
                            val hDp = with(density) { (item.spanY * cellHeightPx + (item.spanY - 1) * rowGapPx).toDp() }
                            val customWidgetSpec = if (item.type == TopShadeTileType.CUSTOM_WIDGET) {
                                LauncherCustomWidgetStore.widgetIdFromTopShadeActionKey(item.actionKey)
                                    ?.let { customWidgetsById[it] }
                            } else {
                                null
                            }

                            TopShadeTileCanvasItemView(
                                spec = item,
                                index = index,
                                cellWidthPx = cellWidthPx,
                                cellHeightPx = cellHeightPx,
                                gapPx = columnGapPx,
                                rowGapPx = rowGapPx,
                                startXPx = outerXPx,
                                startYPx = outerYPx,
                                numCols = numCols,
                                numRows = numRows,
                                wDp = wDp,
                                hDp = hDp,
                                xPx = xPx,
                                yPx = yPx,
                                isEditMode = isEditMode,
                                isSelected = selectedTileId == item.id,
                                isDark = isDark,
                                fontScale = fontScale,
                                iconScale = iconScale,
                                customWidgetSpec = customWidgetSpec,
                                canViewModel = canViewModel,
                                onSelect = { selectedTileId = item.id },
                                onClose = onClose,
                                onRemove = {
                                    if (selectedTileId == item.id) selectedTileId = null
                                    val next = tiles.toMutableList().apply { removeAt(index) }
                                    LauncherTopShadeConfigStore.setTiles(context, next)
                                },
                                onUpdateTile = { updatedTile ->
                                    val next = tiles.toMutableList()
                                    next[index] = updatedTile
                                    LauncherTopShadeConfigStore.setTiles(context, next)
                                },
                                onClick = {
                                    if (isEditMode) {
                                        selectedTileId = item.id
                                    } else {
                                        executeTileAction(context, item, scope, onClose)
                                    }
                                },
                            )
                        }
                    }
                }
            }

            // --- BOTTOM SWIPE/DRAG HANDLE BAR (1/3 width, centered in bottom margin) ---
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp, bottom = 6.dp)
                    .pointerInput(Unit) {
                        detectDragGestures(
                            onDrag = { change, dragAmount ->
                                change.consume()
                                onHandleDrag(dragAmount.y)
                            },
                            onDragEnd = {
                                onHandleDragEnd(0f)
                            },
                            onDragCancel = {
                                onHandleDragEnd(0f)
                            },
                        )
                    },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.33f)
                        .height(5.dp)
                        .background(handleColor, CircleShape),
                )
            }
        }

        // --- INLINE ADD ELEMENT MODAL ---
        if (showAddModal) {
            AddTopShadeTileModal(
                isDark = isDark,
                onDismiss = { showAddModal = false },
                onAdd = { newTile ->
                    val current = LauncherTopShadeConfigStore.ensureValidGridCoordinates(
                        LauncherTopShadeConfigStore.getTiles(context),
                        numCols,
                        numRows,
                    ).toMutableList()
                    val clampedSpanX = newTile.spanX.coerceIn(1, numCols)
                    val clampedSpanY = newTile.spanY.coerceIn(1, numRows)
                    val (c, r) = findFirstAvailableCell(current, clampedSpanX, clampedSpanY, numCols, numRows)
                    val placed = newTile.copy(col = c, row = r, spanX = clampedSpanX, spanY = clampedSpanY)
                    current.add(placed)
                    LauncherTopShadeConfigStore.setTiles(context, current)
                    selectedTileId = placed.id
                    showAddModal = false
                },
            )
        }
    }
}

private data class ResolvedTopShadeTileState(
    val isActive: Boolean = false,
    val activeColor: Color = LauncherColors.AccentBlue,
    val seatMode: MbCanSeatModeState = MbCanSeatModeState.Unknown,
    val headrestMode: Int = 3,
    val hvacFanSpeed: Int = 0,
    val hvacFanDirection: Int = MbCanKnownVehiclePropertyId.HVAC_FAN_DIRECTION_FOOT,
    val isRecircOn: Boolean = false,
    val isPm25On: Boolean = false,
    val hvacCustomMode: HvacCustomMode? = null,
    val temp: Float? = null,
    val vehicleControls: LauncherVehicleControlSnapshot = LauncherVehicleControlSnapshot(),
    val adas: LauncherAdasState = LauncherAdasState(),
    val tboxCruise: UInt? = null,
    val driveModeText: String = "",
)

@Composable
private fun rememberResolvedTileState(
    spec: TopShadeTileSpec,
    context: Context,
): ResolvedTopShadeTileState {
    return when (spec.actionKey) {
        "brightness", "vol_media", "vol_phone", "vol_navi", "vol_voice",
        "seat_adjust", "passenger_seat_adjust", "seat_mirror_settings", "dcl_log", "car_dialer",
        "radio_app", "screen_off", "reboot_hu", "avm_camera" -> ResolvedTopShadeTileState()

        "theme" -> ResolvedTopShadeTileState(isActive = LauncherThemeState.darkTheme)
        "wifi" -> {
            val enabled = remember(context) {
                (context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager)?.isWifiEnabled == true
            }
            ResolvedTopShadeTileState(isActive = enabled)
        }
        "headrest_speaker" -> {
            val headrestMode by PlatformAudioRepository.headrestMode.collectAsStateWithLifecycle()
            ResolvedTopShadeTileState(isActive = headrestMode != 3, headrestMode = headrestMode)
        }
        "seat_heat_left" -> {
            val mode by UniversalCanRepository.frontLeftSeatModeState.collectAsStateWithLifecycle()
            ResolvedTopShadeTileState(
                isActive = mode is MbCanSeatModeState.Heat && (mode as MbCanSeatModeState.Heat).level > 0,
                activeColor = SeatHeatOnColor,
                seatMode = mode,
            )
        }
        "seat_vent_left" -> {
            val mode by UniversalCanRepository.frontLeftSeatModeState.collectAsStateWithLifecycle()
            ResolvedTopShadeTileState(
                isActive = mode is MbCanSeatModeState.Vent && (mode as MbCanSeatModeState.Vent).level > 0,
                activeColor = HvacOnColor,
                seatMode = mode,
            )
        }
        "seat_heat_right" -> {
            val mode by UniversalCanRepository.frontRightSeatModeState.collectAsStateWithLifecycle()
            ResolvedTopShadeTileState(
                isActive = mode is MbCanSeatModeState.Heat && (mode as MbCanSeatModeState.Heat).level > 0,
                activeColor = SeatHeatOnColor,
                seatMode = mode,
            )
        }
        "seat_vent_right" -> {
            val mode by UniversalCanRepository.frontRightSeatModeState.collectAsStateWithLifecycle()
            ResolvedTopShadeTileState(
                isActive = mode is MbCanSeatModeState.Vent && (mode as MbCanSeatModeState.Vent).level > 0,
                activeColor = HvacOnColor,
                seatMode = mode,
            )
        }
        "seat_heat_rear_left" -> {
            val mode by UniversalCanRepository.rearLeftSeatModeState.collectAsStateWithLifecycle()
            ResolvedTopShadeTileState(
                isActive = mode is MbCanSeatModeState.Heat && (mode as MbCanSeatModeState.Heat).level > 0,
                activeColor = SeatHeatOnColor,
                seatMode = mode,
            )
        }
        "seat_heat_rear_right" -> {
            val mode by UniversalCanRepository.rearRightSeatModeState.collectAsStateWithLifecycle()
            ResolvedTopShadeTileState(
                isActive = mode is MbCanSeatModeState.Heat && (mode as MbCanSeatModeState.Heat).level > 0,
                activeColor = SeatHeatOnColor,
                seatMode = mode,
            )
        }
        "steering_heat" -> {
            val state by UniversalCanRepository.steeringWheelHeatState.collectAsStateWithLifecycle()
            ResolvedTopShadeTileState(isActive = state is MbCanBinaryState.On, activeColor = SeatHeatOnColor)
        }
        "windscreen_heat" -> {
            val state by UniversalCanRepository.frontWindscreenHeatState.collectAsStateWithLifecycle()
            ResolvedTopShadeTileState(isActive = state is MbCanBinaryState.On, activeColor = SeatHeatOnColor)
        }
        "rear_defrost" -> {
            val state by UniversalCanRepository.hvacDefrosterState.collectAsStateWithLifecycle()
            ResolvedTopShadeTileState(isActive = state is MbCanBinaryState.On, activeColor = SeatHeatOnColor)
        }
        "hvac_auto" -> {
            val state by UniversalCanRepository.hvacAutoState.collectAsStateWithLifecycle()
            ResolvedTopShadeTileState(isActive = state is MbCanBinaryState.On, activeColor = HvacOnColor)
        }
        "hvac_recirc", "recirc" -> {
            val state by UniversalCanRepository.hvacAirRecirculationState.collectAsStateWithLifecycle()
            val isOn = state is MbCanBinaryState.On
            ResolvedTopShadeTileState(isActive = isOn, activeColor = HvacOnColor, isRecircOn = isOn)
        }
        "hvac_power" -> {
            val hvacPower by UniversalCanRepository.hvacAcPowerState.collectAsStateWithLifecycle()
            val hvacFanSpeed by UniversalCanRepository.hvacFanSpeedRawState.collectAsStateWithLifecycle()
            ResolvedTopShadeTileState(
                isActive = hvacPower is MbCanBinaryState.On || hvacFanSpeed > 0,
                activeColor = HvacOnColor,
            )
        }
        "hvac_ac" -> {
            val hvacAc by UniversalCanRepository.hvacAcPowerState.collectAsStateWithLifecycle()
            ResolvedTopShadeTileState(isActive = hvacAc is MbCanBinaryState.On, activeColor = HvacOnColor)
        }
        "hvac_custom_mode" -> {
            val customMode by UniversalCanRepository.hvacCustomMode.collectAsStateWithLifecycle()
            val color = when (customMode) {
                HvacCustomMode.Eco -> Color(0xFF22C55E)
                HvacCustomMode.Comfort -> HvacOnColor
                HvacCustomMode.Strong -> SeatHeatOnColor
                null -> LauncherColors.AccentBlue
            }
            ResolvedTopShadeTileState(
                isActive = customMode != null,
                activeColor = color,
                hvacCustomMode = customMode,
            )
        }
        "hvac_sync" -> {
            val hvacSync by UniversalCanRepository.hvacSyncState.collectAsStateWithLifecycle()
            val driverTemp by CanDataRepository.climateSetTemperature1.collectAsStateWithLifecycle()
            val passTemp by CanDataRepository.climateSetTemperature2.collectAsStateWithLifecycle()
            val isSyncOn = hvacSync is MbCanBinaryState.On || (
                hvacSync !is MbCanBinaryState.Off &&
                    driverTemp != null &&
                    passTemp != null &&
                    abs(driverTemp!! - passTemp!!) < 0.1f
                )
            ResolvedTopShadeTileState(isActive = isSyncOn, activeColor = HvacOnColor)
        }
        "hvac_pm25" -> {
            val hvacPm25 by UniversalCanRepository.hvacPm25State.collectAsStateWithLifecycle()
            val isOn = hvacPm25 is MbCanBinaryState.On
            ResolvedTopShadeTileState(isActive = isOn, activeColor = Color(0xFF22C55E), isPm25On = isOn)
        }
        "hvac_fan_speed" -> {
            val hvacFanSpeed by UniversalCanRepository.hvacFanSpeedRawState.collectAsStateWithLifecycle()
            val hvacAc by UniversalCanRepository.hvacAcPowerState.collectAsStateWithLifecycle()
            ResolvedTopShadeTileState(
                isActive = hvacFanSpeed > 0,
                activeColor = if (hvacAc is MbCanBinaryState.On) HvacOnColor else SeatHeatOnColor,
                hvacFanSpeed = hvacFanSpeed,
            )
        }
        "hvac_fan_direction" -> {
            val dir by UniversalCanRepository.hvacFanDirectionRawState.collectAsStateWithLifecycle()
            ResolvedTopShadeTileState(
                isActive = false,
                activeColor = HvacOnColor,
                hvacFanDirection = dir ?: MbCanKnownVehiclePropertyId.HVAC_FAN_DIRECTION_FOOT,
            )
        }
        "front_defrost" -> {
            val hvacDefrost by UniversalCanRepository.hvacDefrosterFrontState.collectAsStateWithLifecycle()
            ResolvedTopShadeTileState(isActive = hvacDefrost is MbCanBinaryState.On, activeColor = HvacOnColor)
        }
        "temp_driver", "hvac_heater_level" -> {
            val driverTemp by CanDataRepository.climateSetTemperature1.collectAsStateWithLifecycle()
            ResolvedTopShadeTileState(temp = driverTemp)
        }
        "temp_pass" -> {
            val passTemp by CanDataRepository.climateSetTemperature2.collectAsStateWithLifecycle()
            ResolvedTopShadeTileState(temp = passTemp)
        }
        "trunk_door" -> {
            val vehicleBody by LauncherVehicleBodyRepository.state.collectAsStateWithLifecycle()
            ResolvedTopShadeTileState(isActive = vehicleBody.tailgateOpen)
        }
        "windows" -> {
            val isOperatingWindows by isOperatingWindowsFlow.collectAsStateWithLifecycle()
            ResolvedTopShadeTileState(isActive = isOperatingWindows, activeColor = Color(0xFF10B981))
        }
        "seat_memory_1", "seat_memory_2", "seat_memory_3",
        "seat_memory_4", "seat_memory_5", "seat_memory_6" -> {
            val activeSlot by activeSeatMemorySlotFlow.collectAsStateWithLifecycle()
            val slotNum = spec.actionKey.removePrefix("seat_memory_").toIntOrNull()
            ResolvedTopShadeTileState(isActive = activeSlot == slotNum, activeColor = Color(0xFF10B981))
        }
        "wiper_maintenance" -> {
            val wiperMaintenance by UniversalCanRepository.wiperMaintenanceState.collectAsStateWithLifecycle()
            ResolvedTopShadeTileState(
                isActive = wiperMaintenance is MbCanBinaryState.On,
                activeColor = LauncherColors.AccentCyan,
            )
        }
        "drive_mode" -> {
            val driveModeRaw by UniversalCanRepository.carSettingsDriveMode.collectAsStateWithLifecycle()
            val driveModeWetRaw by UniversalCanRepository.carSettingsDriveMode6dctWet.collectAsStateWithLifecycle()
            val gearBoxDriveMode by CanDataRepository.gearBoxDriveMode.collectAsStateWithLifecycle()
            val is6Dct by CanDataRepository.is6DctGearbox.collectAsStateWithLifecycle()
            val resolvedDriveMode = remember(driveModeRaw, driveModeWetRaw, gearBoxDriveMode, is6Dct) {
                resolveDriveModeDisplayLabel(driveModeRaw, driveModeWetRaw, gearBoxDriveMode, is6Dct).uppercase()
            }
            val color = when (resolvedDriveMode) {
                "ECO" -> Color(0xFF10B981)
                "SPT", "SPORT" -> Color(0xFFEF4444)
                "SNOW", "СНЕГ" -> Color(0xFF38BDF8)
                else -> Color(0xFF3B82F6)
            }
            ResolvedTopShadeTileState(isActive = true, activeColor = color, driveModeText = resolvedDriveMode)
        }
        "acc" -> {
            val adasLive by LauncherAdasRepository.state.collectAsStateWithLifecycle()
            val adas = LauncherDevVehicleState.adasStateOrNull() ?: adasLive
            val tboxCruise by CanDataRepository.cruiseSetSpeed.collectAsStateWithLifecycle()
            val accActive = adas.accActive || (tboxCruise ?: 0u) > 0u
            val accStandby = adas.accStandby
            ResolvedTopShadeTileState(
                isActive = accActive || accStandby,
                activeColor = if (accActive) Color(0xFF10B981) else Color(0xFF38BDF8),
                adas = adas,
                tboxCruise = tboxCruise,
            )
        }
        "ngp" -> {
            val adasLive by LauncherAdasRepository.state.collectAsStateWithLifecycle()
            val adas = LauncherDevVehicleState.adasStateOrNull() ?: adasLive
            val tjaIcaState by UniversalCanRepository.tjaIcaState.collectAsStateWithLifecycle()
            val ngpActive = adas.tja == LauncherAdasAssistIcon.Active
            val ngpStandby = tjaIcaState is MbCanBinaryState.On || adas.tja == LauncherAdasAssistIcon.Dark
            val ngpUnavailable = tjaIcaState is MbCanBinaryState.Unavailable
            val color = when {
                ngpUnavailable -> Color(0xFFEF4444)
                ngpActive -> Color(0xFF10B981)
                else -> Color(0xFF38BDF8)
            }
            ResolvedTopShadeTileState(
                isActive = ngpActive || ngpStandby || ngpUnavailable,
                activeColor = color,
                adas = adas,
            )
        }
        "adas_dist" -> {
            val adasLive by LauncherAdasRepository.state.collectAsStateWithLifecycle()
            val adas = LauncherDevVehicleState.adasStateOrNull() ?: adasLive
            ResolvedTopShadeTileState(
                isActive = true,
                activeColor = LauncherColors.AccentCyan,
                adas = adas,
            )
        }
        "smart_acc" -> {
            val adasLive by LauncherAdasRepository.state.collectAsStateWithLifecycle()
            val adas = LauncherDevVehicleState.adasStateOrNull() ?: adasLive
            val isSmartActive by LauncherCruisePresetController.isSmartSpeedLimitActive.collectAsStateWithLifecycle()
            val cruiseState by LauncherCruisePresetController.accCruiseState.collectAsStateWithLifecycle()
            ResolvedTopShadeTileState(
                isActive = isSmartActive && (cruiseState == AccCruiseState.Active || cruiseState == AccCruiseState.Override),
                activeColor = Color(0xFF10B981),
                adas = adas,
            )
        }
        "ldw", "lka", "fcw", "hma" -> {
            val vehicleControls = rememberLauncherVehicleControlSnapshot(enabled = true)
            val adasLive by LauncherAdasRepository.state.collectAsStateWithLifecycle()
            val adas = LauncherDevVehicleState.adasStateOrNull() ?: adasLive
            val currentLasMode = vehicleControls.lasMode ?: adas.lasMode
            val active = when (spec.actionKey) {
                "ldw" -> currentLasMode == 1
                "lka" -> currentLasMode == 2
                "fcw" -> vehicleControls.fcw == true || adas.fcwActive
                "hma" -> vehicleControls.hmaOn == true || adas.hma == LauncherAdasAssistIcon.Active
                else -> false
            }
            val color = when (spec.actionKey) {
                "ldw", "lka" -> if (vehicleControls.lasSensitivity == 1) Color(0xFFF97316) else Color(0xFF10B981)
                "fcw" -> when (vehicleControls.fcwOption) {
                    1 -> Color(0xFF10B981)
                    2 -> Color(0xFF3B82F6)
                    3 -> Color(0xFFEF4444)
                    else -> Color(0xFF10B981)
                }
                else -> Color(0xFF10B981)
            }
            ResolvedTopShadeTileState(
                isActive = active,
                activeColor = color,
                vehicleControls = vehicleControls,
                adas = adas,
            )
        }
        "headlights", "mirror_fold", "esc_off", "bsd", "dow", "parking_radar", "hdc", "avh",
        "rear_fog", "wiper_sensitivity", "acc_autobrake", "door_autolock", "door_ignoff_unlock",
        "mirror_autofold", "mirror_reverse_turn", "welcome_lamp", "wireless_charging",
        "car_wash_mode", "welcome_seat", "window_autoclose", "las", "homelight_delay",
        "driver_unlock_mode" -> {
            val vehicleControls = rememberLauncherVehicleControlSnapshot(enabled = true)
            val isMirrorFolded = if (spec.actionKey == "mirror_fold") {
                MirrorFoldLastCommandStore.readLastValue() == MIRROR_FOLD_SWITCH_VALUE_FOLD
            } else false
            val isEscOff = vehicleControls.escOff == true
            val active = when (spec.actionKey) {
                "mirror_fold" -> isMirrorFolded
                "bsd" -> vehicleControls.bsd == true
                "dow" -> vehicleControls.dow == true
                "parking_radar" -> vehicleControls.parkingRadar == true
                "esc_off" -> true
                "hdc" -> vehicleControls.hdc == true
                "avh" -> vehicleControls.avh == true || vehicleControls.accAutobrake == true
                "rear_fog" -> vehicleControls.rearFogLight == true
                "wiper_sensitivity" -> true
                "acc_autobrake" -> vehicleControls.accAutobrake == true
                "door_autolock" -> vehicleControls.doorAutoLock == true
                "door_ignoff_unlock" -> vehicleControls.doorIgnOffUnlock == true
                "mirror_autofold" -> vehicleControls.mirrorAutofold == true
                "mirror_reverse_turn" -> vehicleControls.mirrorReverseTurn == true
                "welcome_lamp" -> vehicleControls.welcomeLamp == true
                "wireless_charging" -> vehicleControls.wirelessCharging == true
                "car_wash_mode" -> vehicleControls.vehWashMode == true
                "welcome_seat" -> vehicleControls.welcomeSeat == true
                "window_autoclose" -> vehicleControls.windowAutoclose == true
                "las" -> ((vehicleControls.lasSensitivity ?: 0) > 0) || ((vehicleControls.lasMode ?: 0) > 0)
                "homelight_delay" -> (vehicleControls.homelightDelay ?: 0) > 0
                "driver_unlock_mode" -> (vehicleControls.driverUnlockMode ?: 0) > 0
                else -> false
            }
            val color = when (spec.actionKey) {
                "esc_off" -> if (isEscOff) Color(0xFFEF4444) else Color(0xFF10B981)
                "rear_fog" -> Color(0xFFF97316)
                "wiper_sensitivity" -> when (vehicleControls.wiperSensitivity ?: 1) {
                    1 -> Color(0xFFEF4444)
                    2 -> Color(0xFFEAB308)
                    3 -> Color(0xFF3B82F6)
                    4 -> Color(0xFF22C55E)
                    else -> Color(0xFFEF4444)
                }
                "mirror_fold", "bsd", "dow", "parking_radar", "hdc", "avh" -> Color(0xFF10B981)
                else -> LauncherColors.AccentBlue
            }
            ResolvedTopShadeTileState(
                isActive = active,
                activeColor = color,
                vehicleControls = vehicleControls,
            )
        }
        else -> ResolvedTopShadeTileState()
    }
}

@Composable
private fun TopShadeTileCanvasItemView(
    spec: TopShadeTileSpec,
    index: Int,
    cellWidthPx: Float,
    cellHeightPx: Float,
    gapPx: Float,
    rowGapPx: Float,
    startXPx: Float,
    startYPx: Float,
    numCols: Int,
    numRows: Int,
    wDp: Dp,
    hDp: Dp,
    xPx: Float,
    yPx: Float,
    isEditMode: Boolean,
    isSelected: Boolean,
    isDark: Boolean,
    fontScale: Float,
    iconScale: Float,
    customWidgetSpec: CustomWidgetSpec?,
    canViewModel: vad.dashing.tbox.CanDataViewModel,
    onSelect: () -> Unit,
    onClose: () -> Unit,
    onRemove: () -> Unit,
    onUpdateTile: (TopShadeTileSpec) -> Unit,
    onClick: () -> Unit,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val tileState = rememberResolvedTileState(spec = spec, context = context)
    val isActive = tileState.isActive
    val activeColor = tileState.activeColor

    var dragOffsetX by remember { mutableFloatStateOf(0f) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }
    var isDragging by remember { mutableStateOf(false) }

    var resizeDragX by remember { mutableFloatStateOf(0f) }
    var resizeDragY by remember { mutableFloatStateOf(0f) }
    var isResizing by remember { mutableStateOf(false) }

    val targetCol = remember(dragOffsetX, spec.col, cellWidthPx, gapPx, numCols, spec.spanX) {
        val colShift = (dragOffsetX / (cellWidthPx + gapPx)).roundToInt()
        (spec.col + colShift).coerceIn(0, (numCols - spec.spanX).coerceAtLeast(0))
    }
    val targetRow = remember(dragOffsetY, spec.row, cellHeightPx, rowGapPx, numRows, spec.spanY) {
        val rowShift = (dragOffsetY / (cellHeightPx + rowGapPx)).roundToInt()
        (spec.row + rowShift).coerceIn(0, (numRows - spec.spanY).coerceAtLeast(0))
    }

    val currentWidthPx = spec.spanX * cellWidthPx + (spec.spanX - 1) * gapPx
    val currentHeightPx = spec.spanY * cellHeightPx + (spec.spanY - 1) * rowGapPx
    val maxSpanX = (numCols - spec.col).coerceAtLeast(1)
    val maxSpanY = (numRows - spec.row).coerceAtLeast(1)

    val snappedSpanX = remember(resizeDragX, spec.spanX, currentWidthPx, cellWidthPx, gapPx, maxSpanX) {
        (((currentWidthPx + resizeDragX + gapPx) / (cellWidthPx + gapPx)).roundToInt()).coerceIn(1, maxSpanX)
    }
    val snappedSpanY = remember(resizeDragY, spec.spanY, currentHeightPx, cellHeightPx, rowGapPx, maxSpanY) {
        (((currentHeightPx + resizeDragY + rowGapPx) / (cellHeightPx + rowGapPx)).roundToInt()).coerceIn(1, maxSpanY)
    }

    val renderXPx = if (isDragging) xPx + dragOffsetX else xPx
    val renderYPx = if (isDragging) yPx + dragOffsetY else yPx

    val isCustomWidget = spec.type == TopShadeTileType.CUSTOM_WIDGET
    val isBuiltInMediaWidget = isCustomWidget && customWidgetSpec?.kind == CustomWidgetKind.MEDIA_PLAYER
    val containerBg = if (isDragging) {
        LauncherColors.AccentBlue.copy(alpha = 0.65f)
    } else if (isBuiltInMediaWidget) {
        Color.Transparent
    } else if (isCustomWidget) {
        if (isDark) Color.White.copy(alpha = 0.06f) else Color.White.copy(alpha = 0.90f)
    } else if (isActive) {
        activeColor.copy(alpha = if (isDark) 0.35f else 0.25f)
    } else {
        if (isDark) Color.White.copy(alpha = 0.07f) else Color.White
    }
    val borderColor = if (isDragging || isResizing || (isEditMode && isSelected)) {
        LauncherColors.AccentCyan
    } else if (isActive && !isCustomWidget) {
        activeColor
    } else {
        if (isDark) Color.White.copy(alpha = 0.12f) else Color.Black.copy(alpha = 0.10f)
    }

    val isInteractive = isCustomWidget ||
        spec.actionKey.startsWith("vol_") ||
        spec.actionKey == "brightness" ||
        spec.actionKey in listOf("temp_driver", "temp_pass", "hvac_heater_level")

    val tileShape = if (isCustomWidget) {
        RoundedCornerShape((customWidgetSpec?.cornerRadiusDp ?: 20).dp)
    } else if (spec.spanX > 1 || spec.spanY > 1) {
        RoundedCornerShape(30.dp)
    } else {
        CircleShape
    }

    Box(
        modifier = Modifier
            .offset { IntOffset(renderXPx.roundToInt(), renderYPx.roundToInt()) }
            .size(wDp, hDp)
            .zIndex(if (isDragging || isResizing) 105f else if (isSelected && isEditMode) 20f else 1f),
    ) {
        if (isDragging) {
            val targetXPx = startXPx + targetCol * (cellWidthPx + gapPx)
            val targetYPx = startYPx + targetRow * (cellHeightPx + rowGapPx)
            val relTargetXPx = targetXPx - renderXPx
            val relTargetYPx = targetYPx - renderYPx
            Box(
                modifier = Modifier
                    .offset { IntOffset(relTargetXPx.roundToInt(), relTargetYPx.roundToInt()) }
                    .size(wDp, hDp)
                    .border(2.dp, LauncherColors.AccentBlue, tileShape)
                    .background(LauncherColors.AccentBlue.copy(alpha = 0.25f), tileShape),
            )
        }

        if (isResizing) {
            val ghostWDp = with(density) { (snappedSpanX * cellWidthPx + (snappedSpanX - 1) * gapPx).toDp() }
            val ghostHDp = with(density) { (snappedSpanY * cellHeightPx + (snappedSpanY - 1) * rowGapPx).toDp() }
            val ghostShape = if (isCustomWidget) tileShape else if (snappedSpanX > 1 || snappedSpanY > 1) RoundedCornerShape(30.dp) else CircleShape
            Box(
                modifier = Modifier
                    .size(ghostWDp, ghostHDp)
                    .border(2.dp, LauncherColors.AccentCyan, ghostShape)
                    .background(LauncherColors.AccentCyan.copy(alpha = 0.22f), ghostShape)
                    .padding(6.dp),
            ) {
                Text(
                    text = "${snappedSpanX}×${snappedSpanY}",
                    color = Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .background(LauncherColors.AccentCyan.copy(alpha = 0.85f), RoundedCornerShape(6.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
        }

        Card(
            modifier = Modifier
                .fillMaxSize()
                .border(if (isEditMode && isSelected) 2.dp else 1.dp, borderColor, tileShape)
                .clip(tileShape)
                .then(
                    if (isEditMode) {
                        Modifier
                            .clickable(onClick = onSelect)
                            .pointerInput(spec, index, cellWidthPx, cellHeightPx, gapPx, rowGapPx) {
                                detectDragGestures(
                                    onDragStart = {
                                        onSelect()
                                        isDragging = true
                                        dragOffsetX = 0f
                                        dragOffsetY = 0f
                                    },
                                    onDrag = { change, dragAmount ->
                                        change.consume()
                                        dragOffsetX += dragAmount.x
                                        dragOffsetY += dragAmount.y
                                    },
                                    onDragEnd = {
                                        val colShift = (dragOffsetX / (cellWidthPx + gapPx)).roundToInt()
                                        val rowShift = (dragOffsetY / (cellHeightPx + rowGapPx)).roundToInt()
                                        val finalCol = (spec.col + colShift).coerceIn(0, (numCols - spec.spanX).coerceAtLeast(0))
                                        val finalRow = (spec.row + rowShift).coerceIn(0, (numRows - spec.spanY).coerceAtLeast(0))

                                        isDragging = false
                                        dragOffsetX = 0f
                                        dragOffsetY = 0f

                                        onUpdateTile(spec.copy(col = finalCol, row = finalRow))
                                    },
                                    onDragCancel = {
                                        isDragging = false
                                        dragOffsetX = 0f
                                        dragOffsetY = 0f
                                    },
                                )
                            }
                    } else if (isInteractive) {
                        Modifier
                    } else {
                        Modifier.clickable(onClick = onClick)
                    }
                ),
            shape = tileShape,
            colors = CardDefaults.cardColors(containerColor = containerBg),
        ) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                when {
                    isCustomWidget -> {
                        if (customWidgetSpec != null) {
                            LauncherCustomWidgetView(
                                spec = customWidgetSpec,
                                surface = CustomWidgetRenderSurface.TOP_SHADE,
                                canViewModel = canViewModel,
                                spanX = spec.spanX,
                                spanY = spec.spanY,
                                onCloseShade = onClose,
                                isDragOrEditMode = isEditMode,
                                borderEnabled = false,
                                modifier = Modifier.fillMaxSize(),
                            )
                        } else {
                            Text(
                                text = spec.title,
                                color = if (isDark) Color.White.copy(alpha = 0.6f) else Color(0xFF4B5563),
                                fontSize = 12.sp,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(6.dp),
                            )
                        }
                    }
                    spec.actionKey == "brightness" -> BrightnessTileContent(spec = spec, isEditMode = isEditMode, isDark = isDark, fontScale = fontScale, iconScale = iconScale)
                    spec.actionKey == "vol_media" -> ChannelVolumeTileContent(PlatformVolumeChannel.Media, spec = spec, isEditMode = isEditMode, isDark = isDark, fontScale = fontScale, iconScale = iconScale)
                    spec.actionKey == "vol_phone" -> ChannelVolumeTileContent(PlatformVolumeChannel.Phone, spec = spec, isEditMode = isEditMode, isDark = isDark, fontScale = fontScale, iconScale = iconScale)
                    spec.actionKey == "vol_navi" -> ChannelVolumeTileContent(PlatformVolumeChannel.Navi, spec = spec, isEditMode = isEditMode, isDark = isDark, fontScale = fontScale, iconScale = iconScale)
                    spec.actionKey == "vol_voice" -> ChannelVolumeTileContent(PlatformVolumeChannel.Voice, spec = spec, isEditMode = isEditMode, isDark = isDark, fontScale = fontScale, iconScale = iconScale)
                    spec.actionKey == "headrest_speaker" -> HeadrestTileContent(spec = spec, headrestMode = tileState.headrestMode, isDark = isDark, fontScale = fontScale, iconScale = iconScale)
                    spec.actionKey in listOf("seat_heat_left", "seat_vent_left", "seat_heat_right", "seat_vent_right", "seat_heat_rear_left", "seat_heat_rear_right") -> {
                        SeatTileContent(
                            spec = spec,
                            seatMode = tileState.seatMode,
                            isDark = isDark,
                            fontScale = fontScale,
                            iconScale = iconScale,
                        )
                    }
                    spec.actionKey == "hvac_auto" || spec.actionKey == "hvac_sync" -> {
                        HvacTextTileContent(
                            spec = spec,
                            text = if (spec.actionKey == "hvac_sync") "SYNC" else "AUTO",
                            isActive = isActive,
                            activeColor = activeColor,
                            isDark = isDark,
                            fontScale = fontScale,
                            iconScale = iconScale,
                        )
                    }
                    spec.actionKey == "hvac_fan_speed" -> {
                        HvacFanSpeedTileContent(
                            spec = spec,
                            speedRaw = tileState.hvacFanSpeed,
                            activeColor = activeColor,
                            isActive = isActive,
                            isDark = isDark,
                            fontScale = fontScale,
                            iconScale = iconScale,
                        )
                    }
                    spec.actionKey == "temp_driver" -> {
                        HvacTempStepperTileContent(
                            spec = spec,
                            temp = tileState.temp,
                            zone = HvacTempZone.Driver,
                            isDark = isDark,
                            isEditMode = isEditMode,
                            onClose = onClose,
                            fontScale = fontScale,
                            iconScale = iconScale,
                        )
                    }
                    spec.actionKey == "temp_pass" -> {
                        HvacTempStepperTileContent(
                            spec = spec,
                            temp = tileState.temp,
                            zone = HvacTempZone.Passenger,
                            isDark = isDark,
                            isEditMode = isEditMode,
                            onClose = onClose,
                            fontScale = fontScale,
                            iconScale = iconScale,
                        )
                    }
                    spec.actionKey == "hvac_heater_level" -> {
                        HvacHeaterLevelTileContent(
                            spec = spec,
                            driverTemp = tileState.temp,
                            isDark = isDark,
                            isEditMode = isEditMode,
                            onClose = onClose,
                            fontScale = fontScale,
                            iconScale = iconScale,
                        )
                    }
                    spec.actionKey == "headlights" -> {
                        HeadlightsTileContent(
                            spec = spec,
                            raw = tileState.vehicleControls.lightControlRaw ?: LIGHT_CONTROL_OFF,
                            isDark = isDark,
                            fontScale = fontScale,
                            iconScale = iconScale,
                        )
                    }
                    else -> {
                        if (spec.type == TopShadeTileType.TELEMETRY) {
                            TelemetryTileContent(spec = spec, isDark = isDark, fontScale = fontScale)
                        } else {
                            StandardTileContent(
                                spec = spec,
                                isActive = isActive,
                                activeColor = activeColor,
                                isDark = isDark,
                                vehicleControls = tileState.vehicleControls,
                                hvacFanDirectionRaw = tileState.hvacFanDirection,
                                isRecircOn = tileState.isRecircOn,
                                isPm25On = tileState.isPm25On,
                                hvacCustomMode = tileState.hvacCustomMode,
                                adas = tileState.adas,
                                tboxCruise = tileState.tboxCruise,
                                driveModeText = tileState.driveModeText,
                                fontScale = fontScale,
                                iconScale = iconScale,
                            )
                        }
                    }
                }

                if (isEditMode) {
                    if (!isCustomWidget && !isSelected) {
                        val isWideTile = spec.actionKey == "brightness" ||
                            spec.actionKey.startsWith("vol_") ||
                            spec.actionKey == "volume" ||
                            spec.actionKey in listOf("temp_driver", "temp_pass", "hvac_heater_level")

                        Row(
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(top = 6.dp, start = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(18.dp)
                                    .background(
                                        if ((isWideTile && spec.spanX > 2) || (!isWideTile && spec.spanX > 1)) LauncherColors.AccentBlue else if (isDark) Color.White.copy(alpha = 0.25f) else Color.Black.copy(alpha = 0.15f),
                                        CircleShape,
                                    )
                                    .clickable {
                                        val nextSpanX = if (isWideTile) {
                                            if (spec.spanX == 2) 4 else 2
                                        } else {
                                            if (spec.spanX == 1) 2 else 1
                                        }
                                        val nextCol = if (spec.col + nextSpanX > numCols) (numCols - nextSpanX).coerceAtLeast(0) else spec.col
                                        onUpdateTile(spec.copy(spanX = nextSpanX, col = nextCol))
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = IconResizeWidth,
                                    contentDescription = "Resize Width",
                                    tint = Color.White,
                                    modifier = Modifier.size(12.dp),
                                )
                            }

                            Box(
                                modifier = Modifier
                                    .size(18.dp)
                                    .background(
                                        if (spec.spanY > 1) LauncherColors.AccentBlue else if (isDark) Color.White.copy(alpha = 0.25f) else Color.Black.copy(alpha = 0.15f),
                                        CircleShape,
                                    )
                                    .clickable {
                                        val nextSpanY = if (spec.spanY == 1) 2 else 1
                                        val nextRow = if (spec.row + nextSpanY > numRows) (numRows - nextSpanY).coerceAtLeast(0) else spec.row
                                        onUpdateTile(spec.copy(spanY = nextSpanY, row = nextRow))
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = IconResizeHeight,
                                    contentDescription = "Resize Height",
                                    tint = Color.White,
                                    modifier = Modifier.size(12.dp),
                                )
                            }
                        }
                    }

                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(top = 6.dp, end = 8.dp)
                            .size(20.dp)
                            .background(Color.Red, CircleShape)
                            .clickable(onClick = onRemove),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Remove",
                            tint = Color.White,
                            modifier = Modifier.size(12.dp),
                        )
                    }
                }
            }
        }

        // Direct grid-snapping resize handles (right edge, bottom edge, bottom-right corner)
        if (isEditMode && (isSelected || isCustomWidget)) {
            // Right edge handle -> width (spanX)
            Box(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .size(width = 16.dp, height = 34.dp)
                    .pointerInput(spec.id, spec.col, spec.spanX, spec.spanY, cellWidthPx, gapPx, numCols) {
                        detectDragGestures(
                            onDragStart = {
                                onSelect()
                                isResizing = true
                                resizeDragX = 0f
                                resizeDragY = 0f
                            },
                            onDrag = { change, dragAmount ->
                                change.consume()
                                resizeDragX += dragAmount.x
                            },
                            onDragEnd = {
                                val nextX = (((currentWidthPx + resizeDragX + gapPx) / (cellWidthPx + gapPx)).roundToInt())
                                    .coerceIn(1, maxSpanX)
                                isResizing = false
                                resizeDragX = 0f
                                resizeDragY = 0f
                                if (nextX != spec.spanX) {
                                    onUpdateTile(spec.copy(spanX = nextX))
                                }
                            },
                            onDragCancel = {
                                isResizing = false
                                resizeDragX = 0f
                                resizeDragY = 0f
                            },
                        )
                    },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(width = 4.dp, height = 22.dp)
                        .background(LauncherColors.AccentCyan, CircleShape),
                )
            }

            // Bottom edge handle -> height (spanY)
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .size(width = 34.dp, height = 16.dp)
                    .pointerInput(spec.id, spec.row, spec.spanX, spec.spanY, cellHeightPx, rowGapPx, numRows) {
                        detectDragGestures(
                            onDragStart = {
                                onSelect()
                                isResizing = true
                                resizeDragX = 0f
                                resizeDragY = 0f
                            },
                            onDrag = { change, dragAmount ->
                                change.consume()
                                resizeDragY += dragAmount.y
                            },
                            onDragEnd = {
                                val nextY = (((currentHeightPx + resizeDragY + rowGapPx) / (cellHeightPx + rowGapPx)).roundToInt())
                                    .coerceIn(1, maxSpanY)
                                isResizing = false
                                resizeDragX = 0f
                                resizeDragY = 0f
                                if (nextY != spec.spanY) {
                                    onUpdateTile(spec.copy(spanY = nextY))
                                }
                            },
                            onDragCancel = {
                                isResizing = false
                                resizeDragX = 0f
                                resizeDragY = 0f
                            },
                        )
                    },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(width = 22.dp, height = 4.dp)
                        .background(LauncherColors.AccentCyan, CircleShape),
                )
            }

            // Bottom-right corner handle -> both spanX & spanY
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .size(26.dp)
                    .pointerInput(spec.id, spec.col, spec.row, spec.spanX, spec.spanY, cellWidthPx, cellHeightPx, gapPx, rowGapPx, numCols, numRows) {
                        detectDragGestures(
                            onDragStart = {
                                onSelect()
                                isResizing = true
                                resizeDragX = 0f
                                resizeDragY = 0f
                            },
                            onDrag = { change, dragAmount ->
                                change.consume()
                                resizeDragX += dragAmount.x
                                resizeDragY += dragAmount.y
                            },
                            onDragEnd = {
                                val nextX = (((currentWidthPx + resizeDragX + gapPx) / (cellWidthPx + gapPx)).roundToInt())
                                    .coerceIn(1, maxSpanX)
                                val nextY = (((currentHeightPx + resizeDragY + rowGapPx) / (cellHeightPx + rowGapPx)).roundToInt())
                                    .coerceIn(1, maxSpanY)
                                isResizing = false
                                resizeDragX = 0f
                                resizeDragY = 0f
                                if (nextX != spec.spanX || nextY != spec.spanY) {
                                    onUpdateTile(spec.copy(spanX = nextX, spanY = nextY))
                                }
                            },
                            onDragCancel = {
                                isResizing = false
                                resizeDragX = 0f
                                resizeDragY = 0f
                            },
                        )
                    },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(14.dp)
                        .background(LauncherColors.AccentCyan, CircleShape)
                        .border(2.dp, Color.White, CircleShape),
                )
            }
        }
    }
}

@Composable
private fun BrightnessTileContent(
    spec: TopShadeTileSpec,
    isEditMode: Boolean,
    isDark: Boolean,
    fontScale: Float = 1.0f,
    iconScale: Float = 1.0f,
) {
    val context = LocalContext.current
    var brightnessLevel by remember {
        mutableFloatStateOf(
            runCatching {
                val cur = Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS)
                cur.toFloat() / 255f
            }.getOrDefault(0.7f)
        )
    }

    val percent = (brightnessLevel * 100).roundToInt()
    val textColor = if (isDark) Color.White else Color(0xFF1F2937)
    val iconColor = if (isDark) Color.White else Color(0xFF374151)

    if (spec.spanY >= 2) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = IconBrightnessSun,
                    contentDescription = "Brightness",
                    tint = iconColor,
                    modifier = Modifier.size((24f * iconScale).dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(stringResource(R.string.top_shade_brightness_percent, percent), color = textColor, fontSize = (24f * fontScale).sp, fontWeight = FontWeight.Bold)
            }
            Spacer(modifier = Modifier.height(4.dp))
            Slider(
                value = brightnessLevel,
                enabled = !isEditMode,
                onValueChange = { newVal ->
                    brightnessLevel = newVal
                    runCatching {
                        val val255 = (newVal * 255).toInt().coerceIn(10, 255)
                        Settings.System.putInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, val255)
                        (context as? Activity)?.window?.attributes?.let { lp ->
                            lp.screenBrightness = newVal
                            context.window.attributes = lp
                        }
                    }
                },
                colors = SliderDefaults.colors(
                    thumbColor = if (isDark) Color.White else LauncherColors.AccentBlue,
                    activeTrackColor = LauncherColors.AccentBlue,
                    inactiveTrackColor = if (isDark) Color.White.copy(alpha = 0.2f) else Color.Black.copy(alpha = 0.12f),
                ),
                modifier = Modifier.fillMaxWidth(0.9f),
            )
        }
    } else {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 8.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Icon(
                imageVector = IconBrightnessSun,
                contentDescription = "Brightness",
                tint = iconColor,
                modifier = Modifier.size((20f * iconScale).dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            if (spec.spanX >= 4) {
                Text(stringResource(R.string.top_shade_brightness_percent, percent), color = textColor, fontSize = (22f * fontScale).sp, fontWeight = FontWeight.SemiBold)
                Spacer(modifier = Modifier.width(8.dp))
            }
            Slider(
                value = brightnessLevel,
                enabled = !isEditMode,
                onValueChange = { newVal ->
                    brightnessLevel = newVal
                    runCatching {
                        val val255 = (newVal * 255).toInt().coerceIn(10, 255)
                        Settings.System.putInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, val255)
                        (context as? Activity)?.window?.attributes?.let { lp ->
                            lp.screenBrightness = newVal
                            context.window.attributes = lp
                        }
                    }
                },
                colors = SliderDefaults.colors(
                    thumbColor = if (isDark) Color.White else LauncherColors.AccentBlue,
                    activeTrackColor = LauncherColors.AccentBlue,
                    inactiveTrackColor = if (isDark) Color.White.copy(alpha = 0.2f) else Color.Black.copy(alpha = 0.12f),
                ),
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun ChannelVolumeTileContent(
    channel: PlatformVolumeChannel,
    spec: TopShadeTileSpec,
    isEditMode: Boolean,
    isDark: Boolean,
    fontScale: Float = 1.0f,
    iconScale: Float = 1.0f,
) {
    val context = LocalContext.current
    val currentVolume by when (channel) {
        PlatformVolumeChannel.Media -> PlatformAudioRepository.mediaVolume.collectAsStateWithLifecycle()
        PlatformVolumeChannel.Phone -> PlatformAudioRepository.phoneVolume.collectAsStateWithLifecycle()
        PlatformVolumeChannel.Navi -> PlatformAudioRepository.naviVolume.collectAsStateWithLifecycle()
        PlatformVolumeChannel.Voice -> PlatformAudioRepository.voiceVolume.collectAsStateWithLifecycle()
    }

    val iconVector = when (channel) {
        PlatformVolumeChannel.Media -> IconVolumeSpeaker
        PlatformVolumeChannel.Phone -> IconPhoneVector
        PlatformVolumeChannel.Navi -> IconNaviVector
        PlatformVolumeChannel.Voice -> IconMicVector
    }

    val textColor = if (isDark) Color.White else Color(0xFF1F2937)
    val iconColor = if (isDark) Color.White else Color(0xFF374151)

    if (spec.spanY >= 2) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = iconVector,
                    contentDescription = spec.title,
                    tint = iconColor,
                    modifier = Modifier.size((24f * iconScale).dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("${spec.title}: $currentVolume / ${channel.maxVal}", color = textColor, fontSize = (24f * fontScale).sp, fontWeight = FontWeight.Bold)
            }
            Spacer(modifier = Modifier.height(4.dp))
            Slider(
                value = currentVolume.toFloat(),
                valueRange = channel.minVal.toFloat()..channel.maxVal.toFloat(),
                enabled = !isEditMode,
                onValueChange = { newVal ->
                    PlatformAudioRepository.setChannelVolume(context, channel, newVal.roundToInt())
                },
                colors = SliderDefaults.colors(
                    thumbColor = if (isDark) Color.White else LauncherColors.AccentBlue,
                    activeTrackColor = LauncherColors.AccentBlue,
                    inactiveTrackColor = if (isDark) Color.White.copy(alpha = 0.2f) else Color.Black.copy(alpha = 0.12f),
                ),
                modifier = Modifier.fillMaxWidth(0.9f),
            )
        }
    } else {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 8.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Icon(
                imageVector = iconVector,
                contentDescription = channel.title,
                tint = iconColor,
                modifier = Modifier.size((20f * iconScale).dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            if (spec.spanX >= 4) {
                Text("${spec.title}: $currentVolume / ${channel.maxVal}", color = textColor, fontSize = (22f * fontScale).sp, fontWeight = FontWeight.SemiBold)
                Spacer(modifier = Modifier.width(8.dp))
            }
            Slider(
                value = currentVolume.toFloat(),
                valueRange = channel.minVal.toFloat()..channel.maxVal.toFloat(),
                enabled = !isEditMode,
                onValueChange = { newVal ->
                    PlatformAudioRepository.setChannelVolume(context, channel, newVal.roundToInt())
                },
                colors = SliderDefaults.colors(
                    thumbColor = if (isDark) Color.White else LauncherColors.AccentBlue,
                    activeTrackColor = LauncherColors.AccentBlue,
                    inactiveTrackColor = if (isDark) Color.White.copy(alpha = 0.2f) else Color.Black.copy(alpha = 0.12f),
                ),
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun TopShadeGridSlider(
    label: String,
    value: Int,
    isDark: Boolean,
    onValueChange: (Int) -> Unit,
    onValueChangeFinished: () -> Unit,
    onReset: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val textSecColor = if (isDark) Color.White.copy(alpha = 0.7f) else Color(0xFF4B5563)

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(
            modifier = Modifier.clickable(onClick = onReset),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Text(
                text = label,
                color = textSecColor,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = value.toString(),
                color = if (value == LauncherTopShadeConfigStore.GRID_COLS) textSecColor else LauncherColors.AccentBlue,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
            )
        }
        Slider(
            value = value.toFloat(),
            onValueChange = { onValueChange(it.roundToInt()) },
            onValueChangeFinished = onValueChangeFinished,
            valueRange = LauncherTopShadeConfigStore.GRID_SIZE_MIN.toFloat()..LauncherTopShadeConfigStore.GRID_COLS.toFloat(),
            steps = LauncherTopShadeConfigStore.GRID_COLS - LauncherTopShadeConfigStore.GRID_SIZE_MIN - 1,
            colors = SliderDefaults.colors(
                thumbColor = if (isDark) Color.White else LauncherColors.AccentBlue,
                activeTrackColor = LauncherColors.AccentBlue,
                inactiveTrackColor = if (isDark) Color.White.copy(alpha = 0.2f) else Color.Black.copy(alpha = 0.12f),
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(28.dp),
        )
    }
}

@Composable
private fun TopShadeScaleSlider(
    label: String,
    value: Float,
    isDark: Boolean,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
    onReset: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val textSecColor = if (isDark) Color.White.copy(alpha = 0.7f) else Color(0xFF4B5563)
    val displayValue = if (kotlin.math.abs(value) < 1f) {
        "0"
    } else if (value > 0) {
        "+${value.roundToInt()}%"
    } else {
        "${value.roundToInt()}%"
    }

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(
            modifier = Modifier
                .clickable(onClick = onReset),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Text(
                text = label,
                color = textSecColor,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = displayValue,
                color = if (displayValue == "0") textSecColor else LauncherColors.AccentBlue,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
            )
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            onValueChangeFinished = onValueChangeFinished,
            valueRange = -50f..50f,
            colors = SliderDefaults.colors(
                thumbColor = if (isDark) Color.White else LauncherColors.AccentBlue,
                activeTrackColor = LauncherColors.AccentBlue,
                inactiveTrackColor = if (isDark) Color.White.copy(alpha = 0.2f) else Color.Black.copy(alpha = 0.12f),
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(28.dp),
        )
    }
}

@Composable
private fun AdaptiveTileText(
    text: String,
    color: Color,
    baseFontSize: TextUnit,
    minFontSize: TextUnit = 11.sp,
    maxLines: Int = 2,
    textAlign: TextAlign = TextAlign.Center,
    fontWeight: FontWeight = FontWeight.Bold,
    modifier: Modifier = Modifier,
) {
    var fontSizeVal by remember(text, baseFontSize) { mutableFloatStateOf(baseFontSize.value) }

    Text(
        text = text,
        color = color,
        fontSize = fontSizeVal.sp,
        lineHeight = (fontSizeVal * 1.15f).sp,
        fontWeight = fontWeight,
        textAlign = textAlign,
        maxLines = maxLines,
        overflow = TextOverflow.Clip,
        softWrap = true,
        modifier = modifier,
        onTextLayout = { result ->
            if (result.size.width > 0) {
                val hasLineOverflow = (0 until result.lineCount).any { line ->
                    result.isLineEllipsized(line) || result.getLineRight(line) > result.size.width
                }
                if ((result.hasVisualOverflow || hasLineOverflow) && fontSizeVal > minFontSize.value) {
                    fontSizeVal = (fontSizeVal * 0.9f).coerceAtLeast(minFontSize.value)
                }
            }
        },
    )
}

@Composable
private fun GeneralTileLayout(
    spec: TopShadeTileSpec,
    isDark: Boolean,
    title: String,
    subtitle: String? = null,
    hasIcon: Boolean = true,
    fontScale: Float = 1.0f,
    iconScale: Float = 1.0f,
    iconContent: @Composable (iconModifier: Modifier) -> Unit,
) {
    val textColor = if (isDark) Color.White else Color(0xFF1F2937)

    if (!hasIcon) {
        // Всегда во всех размерах, если нет иконки, текст центруй по вертикали и горизонтали
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 6.dp, vertical = 4.dp),
            contentAlignment = Alignment.Center,
        ) {
            AdaptiveTileText(
                text = title,
                color = textColor,
                baseFontSize = (26f * fontScale).sp,
                minFontSize = (13f * fontScale).sp,
                maxLines = if (spec.spanY >= 2) 4 else 2,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        return
    }

    if (spec.spanX == 1 && spec.spanY == 1) {
        // 1 слот: только значок с минимальными отступами
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(vertical = 3.dp, horizontal = 3.dp),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .aspectRatio(1f)
                    .graphicsLayer {
                        scaleX = iconScale
                        scaleY = iconScale
                    },
                contentAlignment = Alignment.Center,
            ) {
                iconContent(Modifier.fillMaxSize())
            }
        }
    } else if (spec.spanX >= 2 && spec.spanY == 1) {
        // Горизонтально: слева значок, справа название (и номер телефона при наличии)
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 8.dp, end = 10.dp, top = 3.dp, bottom = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Start,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .aspectRatio(1f),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            scaleX = iconScale
                            scaleY = iconScale
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    iconContent(Modifier.fillMaxSize())
                }
            }
            Spacer(modifier = Modifier.width(8.dp + if (iconScale > 1f) 8.dp * (iconScale - 1f) else 0.dp))
            if (!subtitle.isNullOrBlank()) {
                Column(modifier = Modifier.weight(1f)) {
                    AdaptiveTileText(
                        text = title,
                        color = textColor,
                        baseFontSize = (23f * fontScale).sp,
                        minFontSize = (12f * fontScale).sp,
                        maxLines = 1,
                        textAlign = TextAlign.Start,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        text = subtitle,
                        color = textColor.copy(alpha = 0.72f),
                        fontSize = (14f * fontScale).sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            } else {
                AdaptiveTileText(
                    text = title,
                    color = textColor,
                    baseFontSize = (26f * fontScale).sp,
                    minFontSize = (13f * fontScale).sp,
                    maxLines = 2,
                    textAlign = TextAlign.Start,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    } else {
        // Вертикально: сверху значок, снизу название
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 6.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .aspectRatio(1f)
                        .graphicsLayer {
                            scaleX = iconScale
                            scaleY = iconScale
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    iconContent(Modifier.fillMaxSize())
                }
            }
            if (!subtitle.isNullOrBlank()) {
                AdaptiveTileText(
                    text = title,
                    color = textColor,
                    baseFontSize = (22f * fontScale).sp,
                    minFontSize = (12f * fontScale).sp,
                    maxLines = 1,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 2.dp),
                )
                Text(
                    text = subtitle,
                    color = textColor.copy(alpha = 0.72f),
                    fontSize = (13f * fontScale).sp,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 2.dp),
                )
            } else {
                AdaptiveTileText(
                    text = title,
                    color = textColor,
                    baseFontSize = (26f * fontScale).sp,
                    minFontSize = (13f * fontScale).sp,
                    maxLines = if (spec.spanY >= 3) 3 else 2,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 2.dp, bottom = 2.dp),
                )
            }
        }
    }
}

@Composable
private fun HeadrestTileContent(
    spec: TopShadeTileSpec,
    headrestMode: Int,
    isDark: Boolean,
    fontScale: Float = 1.0f,
    iconScale: Float = 1.0f,
) {
    val modeTitle = when (headrestMode) {
        1 -> stringResource(R.string.top_shade_headrest_on)
        2 -> stringResource(R.string.top_shade_headrest_assistant)
        else -> stringResource(R.string.top_shade_headrest_off)
    }
    val isActive = headrestMode != 3
    val iconTint = if (isActive) LauncherColors.AccentBlue else if (isDark) Color.White else Color(0xFF374151)

    GeneralTileLayout(
        spec = spec,
        isDark = isDark,
        title = modeTitle,
        hasIcon = true,
        fontScale = fontScale,
        iconScale = iconScale,
    ) { iconModifier ->
        BoxWithConstraints(modifier = iconModifier, contentAlignment = Alignment.Center) {
            val iconSize = if (maxWidth < maxHeight) maxWidth else maxHeight
            Icon(
                imageVector = IconVolumeSpeaker,
                contentDescription = modeTitle,
                tint = iconTint,
                modifier = Modifier.size(iconSize),
            )
        }
    }
}

@Composable
private fun SeatTileContent(
    spec: TopShadeTileSpec,
    seatMode: MbCanSeatModeState,
    isDark: Boolean,
    fontScale: Float = 1.0f,
    iconScale: Float = 1.0f,
) {
    val raw = launcherSeatModeToRaw(seatMode) ?: 1
    val isVent = spec.actionKey.startsWith("seat_vent_")
    val mirrored = spec.actionKey.endsWith("_right")
    val badgeText = if (spec.actionKey.contains("_rear_")) "REAR" else null
    val level = if (isVent) ventLevel(raw) else heatLevel(raw)
    val displayTitle = if (level > 0) "${spec.title} $level" else spec.title

    GeneralTileLayout(
        spec = spec,
        isDark = isDark,
        title = displayTitle,
        hasIcon = true,
        fontScale = fontScale,
        iconScale = iconScale,
    ) { iconModifier ->
        BoxWithConstraints(modifier = iconModifier, contentAlignment = Alignment.Center) {
            val iconSize = if (maxWidth < maxHeight) maxWidth else maxHeight
            if (isVent) {
                LauncherSeatVentIcon(
                    raw = raw,
                    mirrored = mirrored,
                    iconSizeDp = iconSize,
                    seatSizeDp = iconSize * 0.86f,
                )
            } else {
                LauncherSeatHeatIcon(
                    raw = raw,
                    mirrored = mirrored,
                    badgeText = badgeText,
                    iconSizeDp = iconSize,
                    seatSizeDp = iconSize * 0.86f,
                )
            }
        }
    }
}

@Composable
private fun HvacTextTileContent(
    spec: TopShadeTileSpec,
    text: String,
    isActive: Boolean,
    activeColor: Color,
    isDark: Boolean,
    fontScale: Float = 1.0f,
    iconScale: Float = 1.0f,
) {
    val textColor = if (isActive) activeColor else if (isDark) Color.White else Color(0xFF374151)

    GeneralTileLayout(
        spec = spec,
        isDark = isDark,
        title = spec.title,
        hasIcon = true,
        fontScale = fontScale,
        iconScale = iconScale,
    ) { iconModifier ->
        BoxWithConstraints(modifier = iconModifier, contentAlignment = Alignment.Center) {
            val iconSize = if (maxWidth < maxHeight) maxWidth else maxHeight
            val textSize = (iconSize.value * 0.45f).sp
            Text(
                text = text,
                color = textColor,
                fontSize = textSize,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun HvacFanSpeedTileContent(
    spec: TopShadeTileSpec,
    speedRaw: Int,
    activeColor: Color,
    isActive: Boolean,
    isDark: Boolean,
    fontScale: Float = 1.0f,
    iconScale: Float = 1.0f,
) {
    val iconTint = if (isActive) activeColor else (if (isDark) Color.White else Color(0xFF374151))
    val displayTitle = if (speedRaw > 0) {
        stringResource(R.string.top_shade_fan_speed_value, speedRaw)
    } else {
        spec.title
    }

    GeneralTileLayout(
        spec = spec,
        isDark = isDark,
        title = displayTitle,
        hasIcon = true,
        fontScale = fontScale,
        iconScale = iconScale,
    ) { iconModifier ->
        BoxWithConstraints(modifier = iconModifier, contentAlignment = Alignment.Center) {
            val iconSize = if (maxWidth < maxHeight) maxWidth else maxHeight
            Box(
                modifier = Modifier.size(iconSize),
                contentAlignment = Alignment.Center,
            ) {
                LauncherFanSpeedIcon(
                    speedLevel = speedRaw.coerceIn(0, 7),
                    activeColor = activeColor,
                    modifier = Modifier.fillMaxSize(),
                )
                Image(
                    painter = painterResource(R.drawable.ic_widget_fan),
                    contentDescription = spec.title,
                    colorFilter = ColorFilter.tint(iconTint),
                    modifier = Modifier.size(iconSize * 0.5f),
                )
            }
        }
    }
}

@Composable
private fun HvacTempStepperTileContent(
    spec: TopShadeTileSpec,
    temp: Float?,
    zone: HvacTempZone,
    isDark: Boolean,
    isEditMode: Boolean,
    onClose: () -> Unit = {},
    fontScale: Float = 1.0f,
    iconScale: Float = 1.0f,
) {
    val context = LocalContext.current
    val tempColorIndicationRevision by LauncherAppConfigStore.climateTempColorIndicationRevisionFlow.collectAsStateWithLifecycle()
    val tempColorIndication = remember(context, tempColorIndicationRevision) {
        LauncherAppConfigStore.climateTempColorIndication(context)
    }

    val blueColor = Color(0xFF3B82F6)
    val redColor = Color(0xFFEF4444)
    val downTint = if (tempColorIndication) blueColor else (if (isDark) Color.White.copy(alpha = 0.7f) else Color(0xFF6B7280))
    val upTint = if (tempColorIndication) redColor else (if (isDark) Color.White.copy(alpha = 0.7f) else Color(0xFF6B7280))

    val textColor = if (tempColorIndication) {
        val fraction = if (temp != null) ((temp - 16f) / 14f).coerceIn(0f, 1f) else 0.5f
        lerp(blueColor, redColor, fraction)
    } else {
        if (isDark) Color.White else Color(0xFF1F2937)
    }

    val formattedTemp = remember(temp) { formatHvacSetTempAnnotated(temp) }

    val onDown = {
        if (!isEditMode) {
            sendAdjustHvacTemperature(context, temp, -0.5f, zone)
        }
    }
    val onUp = {
        if (!isEditMode) {
            sendAdjustHvacTemperature(context, temp, 0.5f, zone)
        }
    }
    val onOpenApp = {
        if (!isEditMode) {
            onClose()
            launchClimateAppEmbedded(context)
        }
    }

    if (spec.spanX >= 2) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            IconButton(onClick = onDown, modifier = Modifier.size((36f * iconScale).dp)) {
                Icon(Icons.Filled.KeyboardArrowDown, "Down", tint = downTint, modifier = Modifier.size((24f * iconScale).dp))
            }
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .weight(1f)
                    .clickable(onClick = onOpenApp),
            ) {
                Text(
                    text = if (zone == HvacTempZone.Driver) {
                        stringResource(R.string.top_shade_driver)
                    } else {
                        stringResource(R.string.top_shade_passenger)
                    },
                    color = if (isDark) Color.White.copy(alpha = 0.7f) else Color(0xFF6B7280),
                    fontSize = (18f * fontScale).sp,
                    maxLines = 1,
                )
                Text(
                    text = formattedTemp,
                    color = textColor,
                    fontSize = ((if (spec.spanY >= 2) 36f else 28f) * fontScale).sp,
                    fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.Center,
                )
            }
            IconButton(onClick = onUp, modifier = Modifier.size((36f * iconScale).dp)) {
                Icon(Icons.Filled.KeyboardArrowUp, "Up", tint = upTint, modifier = Modifier.size((24f * iconScale).dp))
            }
        }
    } else {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(vertical = 2.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            IconButton(onClick = onUp, modifier = Modifier.size((22f * iconScale).dp)) {
                Icon(Icons.Filled.KeyboardArrowUp, "Up", tint = upTint, modifier = Modifier.size((18f * iconScale).dp))
            }
            Text(
                text = formattedTemp,
                color = textColor,
                fontSize = (26f * fontScale).sp,
                fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Center,
                modifier = Modifier.clickable(onClick = onOpenApp),
            )
            IconButton(onClick = onDown, modifier = Modifier.size((22f * iconScale).dp)) {
                Icon(Icons.Filled.KeyboardArrowDown, "Down", tint = downTint, modifier = Modifier.size((18f * iconScale).dp))
            }
        }
    }
}

@Composable
private fun HvacHeaterLevelTileContent(
    spec: TopShadeTileSpec,
    driverTemp: Float?,
    isDark: Boolean,
    isEditMode: Boolean,
    onClose: () -> Unit = {},
    fontScale: Float = 1.0f,
    iconScale: Float = 1.0f,
) {
    val context = LocalContext.current
    val currentTemp = driverTemp
    val heaterLevel = if (currentTemp != null) {
        ((currentTemp - 16f).roundToInt() + 1).coerceIn(1, 15)
    } else {
        8
    }

    val blueColor = Color(0xFF3B82F6)
    val redColor = Color(0xFFEF4444)
    val fraction = (heaterLevel - 1) / 14f
    val levelColor = lerp(blueColor, redColor, fraction)

    val onDown = {
        if (!isEditMode) {
            sendAdjustHvacTemperature(context, driverTemp, -1.0f, HvacTempZone.Driver)
        }
    }
    val onUp = {
        if (!isEditMode) {
            sendAdjustHvacTemperature(context, driverTemp, 1.0f, HvacTempZone.Driver)
        }
    }
    val onOpenApp = {
        if (!isEditMode) {
            onClose()
            launchClimateAppEmbedded(context)
        }
    }

    if (spec.spanX >= 2) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            IconButton(onClick = onDown, modifier = Modifier.size((36f * iconScale).dp)) {
                Icon(Icons.Filled.KeyboardArrowDown, "Down", tint = blueColor, modifier = Modifier.size((24f * iconScale).dp))
            }
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .weight(1f)
                    .clickable(onClick = onOpenApp),
            ) {
                Text(
                    text = stringResource(R.string.top_shade_heater),
                    color = if (isDark) Color.White.copy(alpha = 0.7f) else Color(0xFF6B7280),
                    fontSize = (18f * fontScale).sp,
                    maxLines = 1,
                )
                Text(
                    text = "$heaterLevel / 15",
                    color = levelColor,
                    fontSize = ((if (spec.spanY >= 2) 36f else 28f) * fontScale).sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                )
            }
            IconButton(onClick = onUp, modifier = Modifier.size((36f * iconScale).dp)) {
                Icon(Icons.Filled.KeyboardArrowUp, "Up", tint = redColor, modifier = Modifier.size((24f * iconScale).dp))
            }
        }
    } else {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(vertical = 2.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            IconButton(onClick = onUp, modifier = Modifier.size((22f * iconScale).dp)) {
                Icon(Icons.Filled.KeyboardArrowUp, "Up", tint = redColor, modifier = Modifier.size((18f * iconScale).dp))
            }
            Text(
                text = "$heaterLevel",
                color = levelColor,
                fontSize = (28f * fontScale).sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                modifier = Modifier.clickable(onClick = onOpenApp),
            )
            IconButton(onClick = onDown, modifier = Modifier.size((22f * iconScale).dp)) {
                Icon(Icons.Filled.KeyboardArrowDown, "Down", tint = blueColor, modifier = Modifier.size((18f * iconScale).dp))
            }
        }
    }
}

@Composable
private fun HeadlightsTileContent(
    spec: TopShadeTileSpec,
    raw: Int,
    isDark: Boolean,
    fontScale: Float = 1.0f,
    iconScale: Float = 1.0f,
) {
    val (iconRes, tintColor) = when (raw) {
        LIGHT_CONTROL_AUTO -> R.drawable.ic_headlights_auto to Color(0xFF22C55E)
        LIGHT_CONTROL_LOW_BEAM -> R.drawable.ic_headlights_low_beam to Color(0xFF38BDF8)
        LIGHT_CONTROL_POSITION -> R.drawable.ic_headlights_position to Color(0xFF38BDF8)
        else -> R.drawable.ic_headlights_off to Color(0xFF6B7280)
    }

    GeneralTileLayout(
        spec = spec,
        isDark = isDark,
        title = spec.title,
        hasIcon = true,
        fontScale = fontScale,
        iconScale = iconScale,
    ) { iconModifier ->
        BoxWithConstraints(modifier = iconModifier, contentAlignment = Alignment.Center) {
            val iconSize = if (maxWidth < maxHeight) maxWidth else maxHeight
            Image(
                painter = painterResource(iconRes),
                contentDescription = spec.title,
                colorFilter = ColorFilter.tint(tintColor),
                modifier = Modifier.size(iconSize),
            )
        }
    }
}

@Composable
private fun StandardTileContent(
    spec: TopShadeTileSpec,
    isActive: Boolean,
    activeColor: Color,
    isDark: Boolean,
    vehicleControls: LauncherVehicleControlSnapshot = LauncherVehicleControlSnapshot(),
    hvacFanDirectionRaw: Int = MbCanKnownVehiclePropertyId.HVAC_FAN_DIRECTION_FOOT,
    isRecircOn: Boolean = false,
    isPm25On: Boolean = false,
    hvacCustomMode: HvacCustomMode? = null,
    adas: LauncherAdasState = LauncherAdasState(),
    tboxCruise: UInt? = null,
    driveModeText: String = "",
    fontScale: Float = 1.0f,
    iconScale: Float = 1.0f,
) {
    val context = LocalContext.current
    val destPresetsRev by LauncherDestinationPresetStore.revisionFlow.collectAsStateWithLifecycle()
    val phonePresetsRev by LauncherPhonePresetStore.revisionFlow.collectAsStateWithLifecycle()
    val destPreset = remember(context, spec.actionKey, destPresetsRev) {
        destinationPresetIdFromActionKey(spec.actionKey)?.let {
            LauncherDestinationPresetStore.getPreset(context, it)
        }
    }
    val phonePreset = remember(context, spec.actionKey, phonePresetsRev) {
        phonePresetIdFromActionKey(spec.actionKey)?.let {
            LauncherPhonePresetStore.getPreset(context, it)
        }
    }

    val displayTitle = when {
        destPreset != null -> destPreset.title
        phonePreset != null -> phonePreset.name
        else -> when (spec.actionKey) {
            "fcw" -> {
                val isFcwActive = vehicleControls.fcw == true || adas.fcwActive
                if (!isFcwActive) stringResource(R.string.top_shade_fcw_off)
                else when (vehicleControls.fcwOption) {
                    1 -> stringResource(R.string.top_shade_fcw_near)
                    2 -> stringResource(R.string.top_shade_fcw_medium)
                    3 -> stringResource(R.string.top_shade_fcw_far)
                    else -> stringResource(R.string.top_shade_fcw_on)
                }
            }
            "ldw" -> {
                val curMode = vehicleControls.lasMode ?: adas.lasMode
                if (curMode == 1) {
                    stringResource(
                        if (vehicleControls.lasSensitivity == 1) R.string.top_shade_ldw_high
                        else R.string.top_shade_ldw_low
                    )
                } else "LDW"
            }
            "lka" -> {
                val curMode = vehicleControls.lasMode ?: adas.lasMode
                if (curMode == 2) {
                    stringResource(
                        if (vehicleControls.lasSensitivity == 1) R.string.top_shade_lka_high
                        else R.string.top_shade_lka_low
                    )
                } else "LKA"
            }
            "esc_off" -> stringResource(
                if (vehicleControls.escOff == true) R.string.top_shade_esp_off else R.string.top_shade_esp_on
            )
            "acc" -> {
                val speed = adas.accSetSpeedKmh ?: tboxCruise?.toInt()?.takeIf { it > 0 }
                if (speed != null && speed > 0 && (adas.accActive || (tboxCruise ?: 0u) > 0u)) {
                    stringResource(R.string.top_shade_acc_speed, speed)
                } else "ACC"
            }
            "wiper_sensitivity" -> stringResource(R.string.top_shade_wiper_auto, vehicleControls.wiperSensitivity ?: 1)
            "drive_mode" -> if (driveModeText.isNotBlank()) {
                stringResource(R.string.top_shade_drive_mode_value, driveModeText)
            } else {
                stringResource(R.string.top_shade_drive_mode)
            }
            "hvac_custom_mode" -> when (hvacCustomMode) {
                HvacCustomMode.Eco -> stringResource(R.string.top_shade_hvac_power_eco)
                HvacCustomMode.Comfort -> stringResource(R.string.top_shade_hvac_power_comfort)
                HvacCustomMode.Strong -> stringResource(R.string.top_shade_hvac_power_strong)
                null -> spec.title
            }
            "seat_memory_1" -> "M1"
            "seat_memory_2" -> "M2"
            "seat_memory_3" -> "M3"
            "seat_memory_4" -> "M4"
            "seat_memory_5" -> "M5"
            "seat_memory_6" -> "M6"
            "adas_dist", "smart_acc" -> spec.title
            "homelight_delay" -> when (vehicleControls.homelightDelay) {
                1 -> stringResource(R.string.top_shade_homelight_30)
                2 -> stringResource(R.string.top_shade_homelight_60)
                3 -> stringResource(R.string.top_shade_homelight_90)
                else -> stringResource(R.string.top_shade_homelight_off)
            }
            "driver_unlock_mode" -> when (vehicleControls.driverUnlockMode) {
                1 -> stringResource(R.string.top_shade_doors_all)
                2 -> stringResource(R.string.top_shade_doors_driver)
                else -> stringResource(R.string.top_shade_unlock)
            }
            else -> spec.title
        }
    }

    val subtitle = if (phonePreset != null && phonePreset.showNumber && phonePreset.number.isNotBlank()) {
        phonePreset.number
    } else {
        null
    }

    val iconTint = when {
        destPreset != null -> destinationContentColor(destPreset.colorHue, isDark)
        phonePreset != null -> destinationContentColor(phonePreset.colorHue, isDark)
        isActive -> activeColor
        else -> if (isDark) Color.White else Color(0xFF374151)
    }

    val iconRes = remember(
        spec.iconResName,
        spec.actionKey,
        hvacFanDirectionRaw,
        isRecircOn,
        isPm25On,
        destPreset?.iconName,
        phonePreset?.iconName,
    ) {
        when {
            destPreset != null -> destinationIconRes(destPreset.iconName)
            phonePreset != null -> phoneIconRes(phonePreset.iconName)
            else -> when (spec.actionKey) {
                "hvac_fan_direction" -> when (hvacFanDirectionRaw) {
                    MbCanKnownVehiclePropertyId.HVAC_FAN_DIRECTION_FOOT -> R.drawable.ic_widget_fan_feet
                    MbCanKnownVehiclePropertyId.HVAC_FAN_DIRECTION_FACE_FOOT -> R.drawable.ic_widget_fan_face_feet
                    MbCanKnownVehiclePropertyId.HVAC_FAN_DIRECTION_FACE -> R.drawable.ic_widget_fan_face
                    MbCanKnownVehiclePropertyId.HVAC_FAN_DIRECTION_DEFROST_FOOT -> R.drawable.ic_widget_fan_defrost_feet
                    else -> R.drawable.ic_widget_fan_feet
                }
                "hvac_recirc", "recirc" -> {
                    if (isRecircOn) R.drawable.ic_widget_hvac_recirc_on else R.drawable.ic_widget_hvac_recirc_off
                }
                "hvac_pm25" -> {
                    if (isPm25On) R.drawable.ic_widget_pm25_on else R.drawable.ic_widget_pm25_off
                }
                "hvac_custom_mode" -> R.drawable.ic_widget_hvac_custom_mode
                "mirror_fold" -> R.drawable.ic_launcher_mirror
                "windows" -> R.drawable.ic_widget_side_window
                "trunk_door" -> R.drawable.ic_launcher_trunk
                "seat_memory_1" -> R.drawable.ic_seat_memory_drv1
                "seat_memory_2" -> R.drawable.ic_seat_memory_drv2
                "seat_memory_3" -> R.drawable.ic_seat_memory_drv3
                "seat_memory_4", "seat_memory_5", "seat_memory_6" -> R.drawable.ic_seat_memory_profile
                "seat_adjust", "passenger_seat_adjust" -> R.drawable.ic_seat_memory_btn
                "seat_mirror_settings" -> R.drawable.ic_settings_sliders
                "acc" -> R.drawable.ic_launcher_cruise
                "ngp" -> R.drawable.ic_adas_steering_wheel
                "ldw", "lka" -> R.drawable.ic_adas_lka
                "fcw" -> R.drawable.ic_fcw_arcs
                "bsd" -> R.drawable.ic_bsd_blindspot
                "dow" -> R.drawable.ic_dow_door
                "parking_radar" -> R.drawable.ic_widget_parking_radar
                "esc_off" -> R.drawable.ic_esp_icon
                "hdc" -> R.drawable.ic_launcher_hdc
                "avh" -> R.drawable.ic_hold_brake
                "hma" -> R.drawable.ic_high_beam_auto
                "rear_fog" -> R.drawable.ic_launcher_rear_fog
                "wiper_maintenance" -> R.drawable.ic_wiper
                "wiper_sensitivity" -> R.drawable.ic_windshield
                "screen_off" -> R.drawable.ic_widget_screen_off
                else -> {
                    spec.iconResName?.let { name ->
                        context.resources.getIdentifier(name, "drawable", context.packageName).takeIf { it != 0 }
                    }
                }
            }
        }
    }
    val appIconBitmap by produceState<ImageBitmap?>(initialValue = null, spec.actionKey, spec.type) {
        value = if (spec.type == TopShadeTileType.SHORTCUT && !spec.actionKey.startsWith("tbm_auto:")) {
            withContext(Dispatchers.IO) {
                runCatching { LauncherAppIconLoader.fromPackage(context, spec.actionKey, 96) }.getOrNull()
            }
        } else {
            null
        }
    }

    val hasIcon = iconRes != null || appIconBitmap != null || spec.actionKey in listOf("adas_dist", "smart_acc")

    GeneralTileLayout(
        spec = spec,
        isDark = isDark,
        title = displayTitle,
        subtitle = subtitle,
        hasIcon = hasIcon,
        fontScale = fontScale,
        iconScale = iconScale,
    ) { iconModifier ->
        BoxWithConstraints(modifier = iconModifier, contentAlignment = Alignment.Center) {
            val iconSize = if (maxWidth < maxHeight) maxWidth else maxHeight
            if (spec.actionKey == "adas_dist") {
                val rawGap = adas.timeGapLevel ?: LauncherDevVehicleState.adasTimeGapLevel
                val displayChevronLevel = when (rawGap) {
                    0 -> 3
                    1 -> 2
                    2 -> 1
                    else -> 3 - rawGap.coerceIn(0, 2)
                }
                ThreeChevronsIcon(
                    level = displayChevronLevel,
                    activeColor = activeColor,
                    modifier = Modifier.size(iconSize * 0.9f),
                )
            } else if (spec.actionKey == "smart_acc") {
                val navState = YandexNavRepository.state.collectAsStateWithLifecycle().value
                val navSpeedVisible = LauncherAppConfigStore.navSpeedVisible(context)
                val rawYandexLimit = navState.speedLimit?.filter { it.isDigit() }?.toIntOrNull()
                val yandexLimit = if (navSpeedVisible) rawYandexLimit else null
                val cameraLimit = adas.speedLimitKmh ?: adas.tsr.speedLimitKmh.takeIf { adas.tsr.valid }
                val effectiveSpeedLimit = yandexLimit ?: cameraLimit
                val limitText = effectiveSpeedLimit?.toString() ?: "--"
                Box(
                    modifier = Modifier
                        .size(iconSize * 0.85f)
                        .clip(CircleShape)
                        .background(Color.White)
                        .border(3.dp, Color(0xFFEF4444), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = limitText,
                        color = Color.Black,
                        fontSize = (iconSize.value * 0.38f).sp,
                        fontWeight = FontWeight.ExtraBold,
                        textAlign = TextAlign.Center,
                    )
                }
            } else if (iconRes != null) {
                Image(
                    painter = painterResource(id = iconRes),
                    contentDescription = displayTitle,
                    colorFilter = ColorFilter.tint(iconTint),
                    modifier = Modifier
                        .size(iconSize)
                        .then(
                            if (spec.actionKey == "seat_adjust") {
                                Modifier.graphicsLayer { scaleX = -1f }
                            } else Modifier
                        ),
                )
            } else {
                val resolvedAppIcon = appIconBitmap
                if (resolvedAppIcon != null) {
                    Image(
                        bitmap = resolvedAppIcon,
                        contentDescription = displayTitle,
                        modifier = Modifier.size(iconSize),
                    )
                }
            }
        }
    }
}

@Composable
private fun TelemetryTileContent(
    spec: TopShadeTileSpec,
    isDark: Boolean,
    fontScale: Float = 1.0f,
) {
    val engineTemp by CanDataRepository.engineTemperature.collectAsStateWithLifecycle()
    val voltage by CanDataRepository.voltage.collectAsStateWithLifecycle()
    val wheelsPressure by CanDataRepository.wheelsPressure.collectAsStateWithLifecycle()

    val labelFontSize = ((if (spec.spanY >= 2) 26f else 18f) * fontScale).sp
    val valueFontSize = ((if (spec.spanY >= 2) 36f else 22f) * fontScale).sp
    val textColor = if (isDark) Color.White else Color(0xFF1F2937)
    val labelColor = if (isDark) Color.White.copy(alpha = 0.7f) else Color(0xFF6B7280)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(4.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (spec.actionKey == "engine_battery") {
            val engineTempStr = engineTemp?.let { "${it.toInt()}°C" } ?: "--"
            val voltageStr = voltage?.let { String.format(Locale.US, "%.1fV", it) } ?: "--"
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(stringResource(R.string.top_shade_engine_battery), color = labelColor, fontSize = labelFontSize, textAlign = TextAlign.Center)
                Text(stringResource(R.string.top_shade_engine_temperature, engineTempStr), color = textColor, fontSize = valueFontSize, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                Text(voltageStr, color = LauncherColors.AccentBlue, fontSize = valueFontSize, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            }
        } else if (spec.actionKey == "tpms_info") {
            val fl = wheelsPressure.wheel1?.let { String.format(Locale.US, "%.1f", it) } ?: "--"
            val fr = wheelsPressure.wheel2?.let { String.format(Locale.US, "%.1f", it) } ?: "--"
            val rl = wheelsPressure.wheel3?.let { String.format(Locale.US, "%.1f", it) } ?: "--"
            val rr = wheelsPressure.wheel4?.let { String.format(Locale.US, "%.1f", it) } ?: "--"
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(stringResource(R.string.top_shade_tire_pressure), color = labelColor, fontSize = labelFontSize, textAlign = TextAlign.Center)
                Spacer(modifier = Modifier.height(2.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(stringResource(R.string.top_shade_tire_front_left, fl), color = textColor, fontSize = valueFontSize, fontWeight = FontWeight.Medium)
                    Text(stringResource(R.string.top_shade_tire_front_right, fr), color = textColor, fontSize = valueFontSize, fontWeight = FontWeight.Medium)
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(stringResource(R.string.top_shade_tire_rear_left, rl), color = textColor, fontSize = valueFontSize, fontWeight = FontWeight.Medium)
                    Text(stringResource(R.string.top_shade_tire_rear_right, rr), color = textColor, fontSize = valueFontSize, fontWeight = FontWeight.Medium)
                }
            }
        }
    }
}

private fun executeTileAction(
    context: Context,
    spec: TopShadeTileSpec,
    scope: CoroutineScope,
    onClose: () -> Unit,
) {
    when (spec.actionKey) {
        "brightness", "vol_media", "vol_phone", "vol_navi", "vol_voice" -> {
            // Interactive via sliders inside tiles
        }
        "headrest_speaker" -> PlatformAudioRepository.cycleHeadrestMode(context)
        "mirror_fold" -> sendToggleMirrorFold(context)
        "seat_heat_left" -> {
            val flSeatMode = UniversalCanRepository.frontLeftSeatModeState.value
            val raw = launcherSeatModeToRaw(flSeatMode)
                ?: runCatching { MbCanEngineFacade.canGetVehicleParam(MbCanKnownVehiclePropertyId.FRONT_LEFT_SEAT_HEAT_VENT_SWITCH) }.getOrNull()
                ?: 1
            sendCycleFrontSeatHeat(context, MbCanKnownVehiclePropertyId.FRONT_LEFT_SEAT_HEAT_VENT_SWITCH, raw)
        }
        "seat_vent_left" -> {
            val flSeatMode = UniversalCanRepository.frontLeftSeatModeState.value
            val raw = launcherSeatModeToRaw(flSeatMode)
                ?: runCatching { MbCanEngineFacade.canGetVehicleParam(MbCanKnownVehiclePropertyId.FRONT_LEFT_SEAT_HEAT_VENT_SWITCH) }.getOrNull()
                ?: 1
            sendCycleFrontSeatVent(context, MbCanKnownVehiclePropertyId.FRONT_LEFT_SEAT_HEAT_VENT_SWITCH, raw)
        }
        "seat_heat_right" -> {
            val frSeatMode = UniversalCanRepository.frontRightSeatModeState.value
            val raw = launcherSeatModeToRaw(frSeatMode)
                ?: runCatching { MbCanEngineFacade.canGetVehicleParam(MbCanKnownVehiclePropertyId.FRONT_RIGHT_SEAT_HEAT_VENT_SWITCH) }.getOrNull()
                ?: 1
            sendCycleFrontSeatHeat(context, MbCanKnownVehiclePropertyId.FRONT_RIGHT_SEAT_HEAT_VENT_SWITCH, raw)
        }
        "seat_vent_right" -> {
            val frSeatMode = UniversalCanRepository.frontRightSeatModeState.value
            val raw = launcherSeatModeToRaw(frSeatMode)
                ?: runCatching { MbCanEngineFacade.canGetVehicleParam(MbCanKnownVehiclePropertyId.FRONT_RIGHT_SEAT_HEAT_VENT_SWITCH) }.getOrNull()
                ?: 1
            sendCycleFrontSeatVent(context, MbCanKnownVehiclePropertyId.FRONT_RIGHT_SEAT_HEAT_VENT_SWITCH, raw)
        }
        "seat_heat_rear_left" -> {
            val rlSeatMode = UniversalCanRepository.rearLeftSeatModeState.value
            val raw = launcherSeatModeToRaw(rlSeatMode)
                ?: runCatching { MbCanEngineFacade.canGetVehicleParam(MbCanKnownVehiclePropertyId.REAR_LEFT_SEAT_HEAT_SWITCH) }.getOrNull()
                ?: 1
            sendCycleFrontSeatHeat(context, MbCanKnownVehiclePropertyId.REAR_LEFT_SEAT_HEAT_SWITCH, raw)
        }
        "seat_heat_rear_right" -> {
            val rrSeatMode = UniversalCanRepository.rearRightSeatModeState.value
            val raw = launcherSeatModeToRaw(rrSeatMode)
                ?: runCatching { MbCanEngineFacade.canGetVehicleParam(MbCanKnownVehiclePropertyId.REAR_RIGHT_SEAT_HEAT_SWITCH) }.getOrNull()
                ?: 1
            sendCycleFrontSeatHeat(context, MbCanKnownVehiclePropertyId.REAR_RIGHT_SEAT_HEAT_SWITCH, raw)
        }
        "temp_driver", "temp_pass", "hvac_heater_level" -> {
            onClose()
            launchClimateAppEmbedded(context)
        }
        "steering_heat" -> sendToggleSteeringWheelHeat(context)
        "windscreen_heat" -> sendToggleFrontWindscreenHeat(context)
        "rear_defrost" -> sendToggleRearWindowMirrorsDefrost(context)
        "hvac_auto" -> sendToggleHvacAuto(context)
        "hvac_recirc", "recirc" -> sendToggleHvacAirRecirculation(context)
        "hvac_power" -> sendToggleHvacPower(context)
        "hvac_ac" -> sendToggleHvacAc(context)
        "hvac_custom_mode" -> sendCycleHvacCustomMode(context, UniversalCanRepository.hvacCustomMode.value)
        "hvac_sync" -> sendToggleHvacSync(context)
        "hvac_pm25" -> sendToggleHvacPm25(context)
        "hvac_fan_speed" -> sendCycleHvacFanSpeed(context)
        "hvac_fan_direction" -> sendCycleHvacFanDirection(context)
        "front_defrost" -> sendToggleHvacDefrosterFront(context)
        "headlights" -> {
            val currentRaw = runCatching { MbCanEngineFacade.canGetVehicleParam(MbCanKnownVehiclePropertyId.LIGHT_CONTROL) }.getOrNull() ?: LIGHT_CONTROL_OFF
            sendCycleHeadlightsSwitch(context, currentRaw)
        }

        // ADAS & Vehicle actions
        "trunk_door" -> {
            if (isTrunkOpenAllowed(context)) {
                sendOpenCloseTrunk(context)
            } else {
                Toast.makeText(context, context.getString(R.string.top_shade_shift_to_p), Toast.LENGTH_SHORT).show()
            }
        }
        "windows" -> triggerSequentialWindows(0, scope)
        "seat_memory_1" -> recallSeatMemorySlot(context, 1, scope)
        "seat_memory_2" -> recallSeatMemorySlot(context, 2, scope)
        "seat_memory_3" -> recallSeatMemorySlot(context, 3, scope)
        "seat_memory_4" -> recallSeatMemorySlot(context, 4, scope)
        "seat_memory_5" -> recallSeatMemorySlot(context, 5, scope)
        "seat_memory_6" -> recallSeatMemorySlot(context, 6, scope)
        "seat_adjust" -> {
            onClose()
            DriverSeatOverlayWindow.show(context)
        }
        "passenger_seat_adjust" -> {
            onClose()
            PassengerSeatOverlayWindow.show(context)
        }
        "seat_mirror_settings" -> {
            onClose()
            launchMirrorAdjustSettingsEmbedded(context)
        }
        "acc" -> LauncherCruisePresetController.launchStatusSingleTap(context)
        "ngp" -> LauncherCruisePresetController.launchNgpWithSetMinus(context)
        "adas_dist" -> {
            val adas = LauncherDevVehicleState.adasStateOrNull() ?: LauncherAdasRepository.state.value
            val rawGap = adas.timeGapLevel ?: LauncherDevVehicleState.adasTimeGapLevel
            val nextRaw = when (rawGap) {
                0 -> 1
                1 -> 2
                2 -> 0
                else -> 0
            }
            LauncherCruisePresetController.setTimeGap(context, nextRaw)
        }
        "smart_acc" -> {
            if (LauncherCruisePresetController.isSmartSpeedLimitActive.value) {
                LauncherCruisePresetController.setSmartSpeedLimitActive(false)
            } else {
                val navState = YandexNavRepository.state.value
                val navSpeedVisible = LauncherAppConfigStore.navSpeedVisible(context)
                val rawYandexLimit = navState.speedLimit?.filter { it.isDigit() }?.toIntOrNull()
                val yandexLimit = if (navSpeedVisible) rawYandexLimit else null
                val adas = LauncherDevVehicleState.adasStateOrNull() ?: LauncherAdasRepository.state.value
                val cameraLimit = adas.speedLimitKmh ?: adas.tsr.speedLimitKmh.takeIf { adas.tsr.valid }
                val effectiveLimit = yandexLimit ?: cameraLimit
                val offset = LauncherAppConfigStore.adasAccSpeedOffset(context)
                if (effectiveLimit != null) {
                    LauncherCruisePresetController.applySpeedLimitPreset(context, effectiveLimit + offset)
                } else {
                    Toast.makeText(context, context.getString(R.string.top_shade_speed_limit_unknown), Toast.LENGTH_SHORT).show()
                }
            }
        }
        "ldw" -> {
            val curMode = runCatching { MbCanEngineFacade.canGetVehicleParam(MbCanKnownVehiclePropertyId.LAS_MODE_SELECTION) }.getOrNull()
            if (curMode != 1) {
                sendSetMbCanProperty(context, MbCanKnownVehiclePropertyId.LAS_MODE_SELECTION, 1)
                sendSetMbCanProperty(context, MbCanKnownVehiclePropertyId.LDW_SWITCH, 2)
            } else {
                val curSens = runCatching { MbCanEngineFacade.canGetVehicleParam(MbCanKnownVehiclePropertyId.LAS_SENSITIVITY_LEVEL) }.getOrNull() ?: 0
                if (curSens == 0) {
                    sendSetMbCanProperty(context, MbCanKnownVehiclePropertyId.LAS_SENSITIVITY_LEVEL, 1)
                } else {
                    sendSetMbCanProperty(context, MbCanKnownVehiclePropertyId.LAS_MODE_SELECTION, 3)
                    sendSetMbCanProperty(context, MbCanKnownVehiclePropertyId.LDW_SWITCH, 1)
                }
            }
        }
        "lka" -> {
            val curMode = runCatching { MbCanEngineFacade.canGetVehicleParam(MbCanKnownVehiclePropertyId.LAS_MODE_SELECTION) }.getOrNull()
            if (curMode != 2) {
                sendSetMbCanProperty(context, MbCanKnownVehiclePropertyId.LAS_MODE_SELECTION, 2)
                sendSetMbCanProperty(context, MbCanKnownVehiclePropertyId.LDW_SWITCH, 2)
            } else {
                val curSens = runCatching { MbCanEngineFacade.canGetVehicleParam(MbCanKnownVehiclePropertyId.LAS_SENSITIVITY_LEVEL) }.getOrNull() ?: 0
                if (curSens == 0) {
                    sendSetMbCanProperty(context, MbCanKnownVehiclePropertyId.LAS_SENSITIVITY_LEVEL, 1)
                } else {
                    sendSetMbCanProperty(context, MbCanKnownVehiclePropertyId.LAS_MODE_SELECTION, 3)
                    sendSetMbCanProperty(context, MbCanKnownVehiclePropertyId.LDW_SWITCH, 1)
                }
            }
        }
        "bsd" -> {
            val current = runCatching { MbCanEngineFacade.canGetVehicleParam(MbCanKnownVehiclePropertyId.BSD_SWITCH) }.getOrNull()
            val next = if (current == 2) 1 else 2
            sendSetMbCanProperty(context, MbCanKnownVehiclePropertyId.BSD_SWITCH, next)
        }
        "dow" -> {
            val current = runCatching { MbCanEngineFacade.canGetVehicleParam(MbCanKnownVehiclePropertyId.DOW_SWITCH) }.getOrNull()
            val next = if (current == 2) 1 else 2
            sendSetMbCanProperty(context, MbCanKnownVehiclePropertyId.DOW_SWITCH, next)
        }
        "hma" -> {
            val current = runCatching { MbCanEngineFacade.canGetVehicleParam(MbCanKnownVehiclePropertyId.HMA_SWITCH) }.getOrNull()
            val next = if (current == 2) 1 else 2
            sendSetMbCanProperty(context, MbCanKnownVehiclePropertyId.HMA_SWITCH, next)
        }
        "rear_fog" -> sendToggleRearFogLight(context)
        "wiper_sensitivity" -> {
            val current = runCatching { MbCanEngineFacade.canGetVehicleParam(MbCanKnownVehiclePropertyId.WIPER_SENSITIVITY) }.getOrNull() ?: 1
            val next = if (current >= 4) 1 else current + 1
            sendSetMbCanProperty(context, MbCanKnownVehiclePropertyId.WIPER_SENSITIVITY, next)
        }
        "avh" -> sendToggleAvh(context)
        "hdc" -> sendToggleHdc(context)
        "esc_off" -> sendToggleEscOff(context)
        "parking_radar" -> sendToggleParkingRadar(context)
        "acc_autobrake" -> sendToggleAccAutobrake(context)
        "fcw" -> {
            val currentFc = runCatching { MbCanEngineFacade.canGetVehicleParam(MbCanKnownVehiclePropertyId.FCW_SWITCH) }.getOrNull()
            val currentOpt = runCatching { MbCanEngineFacade.canGetVehicleParam(MbCanKnownVehiclePropertyId.FCW_OPTION) }.getOrNull()
            sendCycleFcw(context, currentFc == 2 || currentFc == 1, currentOpt)
        }
        "las" -> {
            val currentLas = runCatching { MbCanEngineFacade.canGetVehicleParam(MbCanKnownVehiclePropertyId.LAS_SENSITIVITY_LEVEL) }.getOrNull()
            sendCycleLasSensitivity(context, currentLas)
        }
        "homelight_delay" -> {
            val currentDelay = runCatching { MbCanEngineFacade.canGetVehicleParam(MbCanKnownVehiclePropertyId.HEADLIGHTS_HOMELIGHT_DELAY) }.getOrNull()
            sendCycleHomelightDelay(context, currentDelay)
        }
        "driver_unlock_mode" -> {
            val currentMode = runCatching { MbCanEngineFacade.canGetVehicleParam(MbCanKnownVehiclePropertyId.DRIVER_UNLOCK_MODE) }.getOrNull()
            sendCycleDriverUnlockMode(context, currentMode)
        }
        "drive_mode" -> {
            val currentMode = runCatching { MbCanEngineFacade.canGetVehicleParam(MbCanKnownVehiclePropertyId.VEHICLE_DRIVEMODE) }.getOrNull() ?: 1
            val nextMode = when (currentMode) {
                1 -> 2
                2 -> 3
                else -> 1
            }
            sendSetMbCanProperty(context, MbCanKnownVehiclePropertyId.VEHICLE_DRIVEMODE, nextMode)
        }
        "wiper_maintenance" -> sendToggleWiperMaintenance(context)
        "door_autolock" -> sendToggleDoorAutoLock(context)
        "door_ignoff_unlock" -> sendToggleDoorIgnOffUnlock(context)
        "mirror_autofold" -> sendToggleMirrorAutofold(context)
        "mirror_reverse_turn" -> sendToggleMirrorReverseTurn(context)
        "welcome_lamp" -> sendToggleMbCanProperty(context, MbCanKnownVehiclePropertyId.WELCOME_LAMP)
        "wireless_charging" -> sendToggleMbCanProperty(context, MbCanKnownVehiclePropertyId.CHG_WIRELESS_SWITCH)
        "car_wash_mode" -> sendToggleMbCanProperty(context, MbCanKnownVehiclePropertyId.VEHICLE_VEHWASH_MODESET)
        "welcome_seat" -> sendToggleMbCanProperty(context, MbCanKnownVehiclePropertyId.WELCOME_SEAT)
        "window_autoclose" -> sendToggleMbCanProperty(context, MbCanKnownVehiclePropertyId.WINDOW_AUTOCLOSE_SWITCH)

        "dcl_log" -> {
            if (DclLogRecorder.isLoggingActive()) {
                DclLogRecorder.stopLogging("Stopped by user via top shade tile")
                Toast.makeText(context, context.getString(R.string.top_shade_log_stopped), Toast.LENGTH_SHORT).show()
            } else {
                if (!DclLogRecorder.hasStoragePermission(context)) {
                    DclLogRecorder.openStorageSettings(context)
                } else {
                    DclLogRecorder.startSession(context, durationMs = 300_000L)
                    Toast.makeText(context, context.getString(R.string.top_shade_log_started), Toast.LENGTH_SHORT).show()
                }
            }
        }
        "car_dialer" -> {
            onClose()
            launchLauncherAppEmbedded(context, "com.autopai.car.dialer")
        }
        "radio_app" -> {
            onClose()
            launchLauncherAppEmbedded(context, "com.wt.multimedia.local")
        }
        "theme" -> LauncherThemeState.setDarkTheme(context, !LauncherThemeState.darkTheme)
        "wifi" -> {
            runCatching {
                val intent = Intent(Settings.ACTION_WIFI_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
                onClose()
            }
        }
        "screen_off" -> {
            onClose()
            LauncherScreenOffActivity.show(context)
        }
        "reboot_hu" -> {
            if (performHeadUnitRebootFromQuickAction(context)) {
                onClose()
            }
        }
        "avm_camera" -> {
            onClose()
            launchLauncherAppEmbedded(context, "com.mengbo.avm")
        }
        else -> {
            val destPresetId = destinationPresetIdFromActionKey(spec.actionKey)
            val phonePresetId = phonePresetIdFromActionKey(spec.actionKey)
            when {
                destPresetId != null -> {
                    val preset = LauncherDestinationPresetStore.getPreset(context, destPresetId)
                    if (preset != null) {
                        onClose()
                        launchDestinationShortcut(context, preset.url)
                    }
                }
                phonePresetId != null -> {
                    val preset = LauncherPhonePresetStore.getPreset(context, phonePresetId)
                    if (preset != null) {
                        onClose()
                        dialPhoneNumberOrRequestPermission(context, preset.number)
                    }
                }
                spec.actionKey.startsWith("tbm_auto:") -> {
                    onClose()
                    val parts = spec.actionKey.removePrefix("tbm_auto:").split(":")
                    val autoId = parts.getOrNull(0) ?: ""
                    if (autoId.isNotBlank()) {
                        val tbmRepo = TbmRepositoryProvider.get(context)
                        scope.launch {
                            tbmRepo.runAutomation(autoId)
                        }
                    }
                }
                spec.type == TopShadeTileType.SHORTCUT -> {
                    onClose()
                    launchLauncherAppEmbedded(context, spec.actionKey)
                }
            }
        }
    }
}

private fun findFirstAvailableCell(
    tiles: List<TopShadeTileSpec>,
    spanX: Int,
    spanY: Int,
    numCols: Int,
    numRows: Int,
): Pair<Int, Int> {
    val occupied = Array(numRows) { BooleanArray(numCols) }

    for (t in tiles) {
        for (r in t.row until (t.row + t.spanY).coerceAtMost(numRows)) {
            for (c in t.col until (t.col + t.spanX).coerceAtMost(numCols)) {
                if (r in 0 until numRows && c in 0 until numCols) occupied[r][c] = true
            }
        }
    }
    for (r in 0 until numRows) {
        for (c in 0..(numCols - spanX).coerceAtLeast(0)) {
            var fits = true
            for (dr in 0 until spanY) {
                for (dc in 0 until spanX) {
                    if (r + dr >= numRows || c + dc >= numCols || occupied[r + dr][c + dc]) {
                        fits = false
                    }
                }
            }
            if (fits) return Pair(c, r)
        }
    }
    return Pair(0, 0)
}

private enum class AddTopShadeModalTab {
    VEHICLE,
    CLIMATE,
    SYSTEM,
    MY_WIDGETS,
    CONTACTS,
    APPS,
    TBM,
}

@Composable
private fun AddTopShadeTileModal(
    isDark: Boolean,
    onDismiss: () -> Unit,
    onAdd: (TopShadeTileSpec) -> Unit,
) {
    val context = LocalContext.current
    var selectedTab by remember { mutableStateOf(AddTopShadeModalTab.VEHICLE) }

    val tbmRepo = remember(context) { TbmRepositoryProvider.get(context) }
    val tbmConnectionState by tbmRepo.connectionState.collectAsStateWithLifecycle()
    val tbmAutomations by tbmRepo.automations.collectAsStateWithLifecycle()

    val isTbmConnected = tbmConnectionState is TbmConnectionState.Connected
    val hasTbmAutomations = isTbmConnected && tbmAutomations.isNotEmpty()

    val widgetRev by LauncherCustomWidgetStore.revisionFlow.collectAsStateWithLifecycle()
    val myWidgets = remember(context, widgetRev) {
        LauncherCustomWidgetStore.loadWidgets(context).filter { it.supportsTopShade() }
    }

    val destPresetsRev by LauncherDestinationPresetStore.revisionFlow.collectAsStateWithLifecycle()
    val phonePresetsRev by LauncherPhonePresetStore.revisionFlow.collectAsStateWithLifecycle()
    val destPresets = remember(context, destPresetsRev) {
        LauncherDestinationPresetStore.loadPresets(context)
    }
    val phonePresets = remember(context, phonePresetsRev) {
        LauncherPhonePresetStore.loadPresets(context)
    }
    val destPresetsById = remember(destPresets) { destPresets.associateBy { it.id } }
    val phonePresetsById = remember(phonePresets) { phonePresets.associateBy { it.id } }

    val categoryTabs = listOfNotNull(
        AddTopShadeModalTab.VEHICLE to stringResource(R.string.top_shade_category_vehicle),
        AddTopShadeModalTab.CLIMATE to stringResource(R.string.top_shade_category_climate),
        AddTopShadeModalTab.SYSTEM to stringResource(R.string.top_shade_category_system),
        AddTopShadeModalTab.MY_WIDGETS to stringResource(R.string.top_shade_category_my_widgets),
        AddTopShadeModalTab.CONTACTS to stringResource(R.string.top_shade_category_contacts),
        AddTopShadeModalTab.APPS to stringResource(R.string.top_shade_category_apps),
        if (hasTbmAutomations) AddTopShadeModalTab.TBM to stringResource(R.string.top_shade_category_tbm) else null,
    )

    val carOptions = remember {
        listOf(
            TopShadeTileSpec("opt_avm_camera", "Камеры 360", TopShadeTileType.CAR_CONTROL, "avm_camera", "ic_launcher_avm", 1, 1),
            TopShadeTileSpec("opt_mirror_fold", "Сложение зеркал", TopShadeTileType.CAR_CONTROL, "mirror_fold", "ic_launcher_mirror", 1, 1),
            TopShadeTileSpec("opt_headlights", "Переключатель фар", TopShadeTileType.CAR_CONTROL, "headlights", "ic_headlights_auto", 1, 1),
            TopShadeTileSpec("opt_trunk", "Багажник", TopShadeTileType.CAR_CONTROL, "trunk_door", "ic_launcher_trunk", 1, 1),
            TopShadeTileSpec("opt_windows", "Окна", TopShadeTileType.CAR_CONTROL, "windows", "ic_widget_side_window", 1, 1),
            TopShadeTileSpec("opt_seat_memory_1", "Память M1", TopShadeTileType.CAR_CONTROL, "seat_memory_1", "ic_seat_memory_drv1", 1, 1),
            TopShadeTileSpec("opt_seat_memory_2", "Память M2", TopShadeTileType.CAR_CONTROL, "seat_memory_2", "ic_seat_memory_drv2", 1, 1),
            TopShadeTileSpec("opt_seat_memory_3", "Память M3", TopShadeTileType.CAR_CONTROL, "seat_memory_3", "ic_seat_memory_drv3", 1, 1),
            TopShadeTileSpec("opt_seat_memory_4", "Память M4", TopShadeTileType.CAR_CONTROL, "seat_memory_4", "ic_seat_memory_profile", 1, 1),
            TopShadeTileSpec("opt_seat_memory_5", "Память M5", TopShadeTileType.CAR_CONTROL, "seat_memory_5", "ic_seat_memory_profile", 1, 1),
            TopShadeTileSpec("opt_seat_memory_6", "Память M6", TopShadeTileType.CAR_CONTROL, "seat_memory_6", "ic_seat_memory_profile", 1, 1),
            TopShadeTileSpec("opt_seat_adjust", "Настройка сиденья", TopShadeTileType.CAR_CONTROL, "seat_adjust", "ic_seat_memory_btn", 1, 1),
            TopShadeTileSpec("opt_pass_seat_adjust", "Пасс. сиденье", TopShadeTileType.CAR_CONTROL, "passenger_seat_adjust", "ic_seat_memory_btn", 1, 1),
            TopShadeTileSpec("opt_seat_mirror_settings", "Настройки сидений", TopShadeTileType.CAR_CONTROL, "seat_mirror_settings", "ic_settings_sliders", 1, 1),
            TopShadeTileSpec("opt_acc", "ACC Круиз", TopShadeTileType.CAR_CONTROL, "acc", "ic_launcher_cruise", 1, 1),
            TopShadeTileSpec("opt_ngp", "NGP Ассистент", TopShadeTileType.CAR_CONTROL, "ngp", "ic_adas_steering_wheel", 1, 1),
            TopShadeTileSpec("opt_adas_dist", "Дистанция ACC", TopShadeTileType.CAR_CONTROL, "adas_dist", null, 1, 1),
            TopShadeTileSpec("opt_smart_acc", "Умный ACC", TopShadeTileType.CAR_CONTROL, "smart_acc", null, 1, 1),
            TopShadeTileSpec("opt_ldw", "LDW Полоса", TopShadeTileType.CAR_CONTROL, "ldw", "ic_adas_lka", 1, 1),
            TopShadeTileSpec("opt_lka", "LKA Удержание", TopShadeTileType.CAR_CONTROL, "lka", "ic_adas_lka", 1, 1),
            TopShadeTileSpec("opt_fcw", "FCW Дистанция", TopShadeTileType.CAR_CONTROL, "fcw", "ic_fcw_arcs", 1, 1),
            TopShadeTileSpec("opt_bsd", "Слепые зоны BSD", TopShadeTileType.CAR_CONTROL, "bsd", "ic_bsd_blindspot", 1, 1),
            TopShadeTileSpec("opt_dow", "Двери DOW", TopShadeTileType.CAR_CONTROL, "dow", "ic_dow_door", 1, 1),
            TopShadeTileSpec("opt_parking_radar", "Парктроник", TopShadeTileType.CAR_CONTROL, "parking_radar", "ic_widget_parking_radar", 1, 1),
            TopShadeTileSpec("opt_esc_off", "ESP Стабилизация", TopShadeTileType.CAR_CONTROL, "esc_off", "ic_esp_icon", 1, 1),
            TopShadeTileSpec("opt_hdc", "Спуск с горы HDC", TopShadeTileType.CAR_CONTROL, "hdc", "ic_launcher_hdc", 1, 1),
            TopShadeTileSpec("opt_avh", "Автохолд HLD", TopShadeTileType.CAR_CONTROL, "avh", "ic_hold_brake", 1, 1),
            TopShadeTileSpec("opt_hma", "Авто дальний IHBC", TopShadeTileType.CAR_CONTROL, "hma", "ic_high_beam_auto", 1, 1),
            TopShadeTileSpec("opt_rear_fog", "Задний ПТФ", TopShadeTileType.CAR_CONTROL, "rear_fog", "ic_launcher_rear_fog", 1, 1),
            TopShadeTileSpec("opt_wiper_maintenance", "Сервис дворников", TopShadeTileType.CAR_CONTROL, "wiper_maintenance", "ic_wiper", 1, 1),
            TopShadeTileSpec("opt_wiper_sensitivity", "Дворники Авто", TopShadeTileType.CAR_CONTROL, "wiper_sensitivity", "ic_windshield", 1, 1),
            TopShadeTileSpec("opt_drive_mode", "Режим движения", TopShadeTileType.CAR_CONTROL, "drive_mode", null, 1, 1),
        )
    }

    val climateOptions = remember {
        listOf(
            TopShadeTileSpec("opt_hvac_power", "Питание климата", TopShadeTileType.CAR_CONTROL, "hvac_power", "ic_widget_hvac_power", 1, 1),
            TopShadeTileSpec("opt_hvac_ac", "Кондиционер AC", TopShadeTileType.CAR_CONTROL, "hvac_ac", "ic_widget_hvac_ac", 1, 1),
            TopShadeTileSpec("opt_hvac_custom_mode", "Мощность кондиционера", TopShadeTileType.CAR_CONTROL, "hvac_custom_mode", "ic_widget_hvac_custom_mode", 1, 1),
            TopShadeTileSpec("opt_hvac_auto", "Климат AUTO", TopShadeTileType.CAR_CONTROL, "hvac_auto", null, 1, 1),
            TopShadeTileSpec("opt_hvac_sync", "Синхронизация SYNC", TopShadeTileType.CAR_CONTROL, "hvac_sync", null, 1, 1),
            TopShadeTileSpec("opt_temp_driver", "Температура водителя", TopShadeTileType.CAR_CONTROL, "temp_driver", null, 2, 1),
            TopShadeTileSpec("opt_temp_pass", "Температура пассажира", TopShadeTileType.CAR_CONTROL, "temp_pass", null, 2, 1),
            TopShadeTileSpec("opt_hvac_heater_level", "Уровень печки", TopShadeTileType.CAR_CONTROL, "hvac_heater_level", null, 2, 1),
            TopShadeTileSpec("opt_hvac_pm25", "Очистка PM 2.5", TopShadeTileType.CAR_CONTROL, "hvac_pm25", "ic_widget_pm25_on", 1, 1),
            TopShadeTileSpec("opt_hvac_fan_speed", "Скорость вентилятора", TopShadeTileType.CAR_CONTROL, "hvac_fan_speed", "ic_widget_fan", 1, 1),
            TopShadeTileSpec("opt_hvac_fan_direction", "Направление обдува", TopShadeTileType.CAR_CONTROL, "hvac_fan_direction", "ic_widget_fan_face_feet", 1, 1),
            TopShadeTileSpec("opt_seat_heat_left", "Подогрев водителя", TopShadeTileType.CAR_CONTROL, "seat_heat_left", "ic_widget_seat_heat_left", 1, 1),
            TopShadeTileSpec("opt_seat_vent_left", "Вентиляция водителя", TopShadeTileType.CAR_CONTROL, "seat_vent_left", "ic_widget_seat_vent_left", 1, 1),
            TopShadeTileSpec("opt_seat_heat_right", "Подогрев пассажира", TopShadeTileType.CAR_CONTROL, "seat_heat_right", "ic_widget_seat_heat_right", 1, 1),
            TopShadeTileSpec("opt_seat_vent_right", "Вентиляция пассажира", TopShadeTileType.CAR_CONTROL, "seat_vent_right", "ic_widget_seat_vent_right", 1, 1),
            TopShadeTileSpec("opt_seat_heat_rear_left", "Подогрев зад. лев.", TopShadeTileType.CAR_CONTROL, "seat_heat_rear_left", "ic_widget_seat_heat_left", 1, 1),
            TopShadeTileSpec("opt_seat_heat_rear_right", "Подогрев зад. прав.", TopShadeTileType.CAR_CONTROL, "seat_heat_rear_right", "ic_widget_seat_heat_right", 1, 1),
            TopShadeTileSpec("opt_hvac_recirc", "Рециркуляция", TopShadeTileType.CAR_CONTROL, "hvac_recirc", "ic_widget_hvac_recirc_on", 1, 1),
            TopShadeTileSpec("opt_steering_heat", "Подогрев руля", TopShadeTileType.CAR_CONTROL, "steering_heat", "ic_widget_steering_wheel_heat", 1, 1),
            TopShadeTileSpec("opt_windscreen_heat", "Подогрев лобового", TopShadeTileType.CAR_CONTROL, "windscreen_heat", "ic_widget_front_windscreen_heat", 1, 1),
            TopShadeTileSpec("opt_front_defrost", "Обдув лобового", TopShadeTileType.CAR_CONTROL, "front_defrost", "ic_widget_hvac_defroster_front", 1, 1),
            TopShadeTileSpec("opt_rear_defrost", "Обогрев заднего стекла", TopShadeTileType.CAR_CONTROL, "rear_defrost", "ic_widget_rear_window_mirrors_defrost", 1, 1),
        )
    }

    val systemOptions = remember {
        listOf(
            TopShadeTileSpec("opt_brightness", "Яркость", TopShadeTileType.SYSTEM_TOGGLE, "brightness", null, 2, 1),
            TopShadeTileSpec("opt_vol_media", "Громкость Медиа", TopShadeTileType.SYSTEM_TOGGLE, "vol_media", null, 2, 1),
            TopShadeTileSpec("opt_vol_phone", "Громкость Звонков", TopShadeTileType.SYSTEM_TOGGLE, "vol_phone", null, 2, 1),
            TopShadeTileSpec("opt_vol_navi", "Громкость Навигации", TopShadeTileType.SYSTEM_TOGGLE, "vol_navi", null, 2, 1),
            TopShadeTileSpec("opt_vol_voice", "Громкость Голоса", TopShadeTileType.SYSTEM_TOGGLE, "vol_voice", null, 2, 1),
            TopShadeTileSpec("opt_headrest", "Подголовник", TopShadeTileType.SYSTEM_TOGGLE, "headrest_speaker", null, 1, 1),
            TopShadeTileSpec("opt_dcl_log", "Запись лога (5 мин)", TopShadeTileType.SYSTEM_TOGGLE, "dcl_log", "menu_icon_log", 1, 1),
            TopShadeTileSpec("opt_radio_app", "Радио", TopShadeTileType.SYSTEM_TOGGLE, "radio_app", "radio_vtkb246z55e9", 1, 1),
            TopShadeTileSpec("opt_car_dialer", "Телефон", TopShadeTileType.SYSTEM_TOGGLE, "car_dialer", "ic_widget_phone", 1, 1),
            TopShadeTileSpec("opt_theme", "Тема День/Ночь", TopShadeTileType.SYSTEM_TOGGLE, "theme", "ic_widget_theme", 1, 1),
            TopShadeTileSpec("opt_wifi", "Настройки Wi-Fi", TopShadeTileType.SYSTEM_TOGGLE, "wifi", "ic_widget_wifi", 1, 1),
            TopShadeTileSpec("opt_screen_off", "Экран выкл", TopShadeTileType.SYSTEM_TOGGLE, "screen_off", "ic_widget_screen_off", 1, 1),
            TopShadeTileSpec("opt_reboot_hu", "Перезагрузка ГУ", TopShadeTileType.SYSTEM_TOGGLE, "reboot_hu", "ic_widget_reboot", 1, 1),
        )
    }

    val appOptions by produceState<List<TopShadeTileSpec>>(initialValue = emptyList(), context) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val pm = context.packageManager
                val launchIntent = Intent(Intent.ACTION_MAIN, null).apply {
                    addCategory(Intent.CATEGORY_LAUNCHER)
                }
                pm.queryIntentActivities(launchIntent, 0)
                    .mapNotNull { resolveInfo ->
                        val pkg = resolveInfo.activityInfo?.packageName ?: return@mapNotNull null
                        val label = resolveInfo.loadLabel(pm).toString().ifBlank { pkg }
                        TopShadeTileSpec(
                            id = "app_$pkg",
                            title = label,
                            type = TopShadeTileType.SHORTCUT,
                            actionKey = pkg,
                            iconResName = null,
                            spanX = 1,
                            spanY = 1,
                        )
                    }
                    .distinctBy { it.actionKey }
                    .sortedBy { it.title.lowercase() }
            }.getOrDefault(emptyList())
        }
    }

    val tbmAutomationOptions = remember(tbmAutomations) {
        tbmAutomations.map { autoItem ->
            TopShadeTileSpec(
                id = "tbm_auto_${autoItem.id}",
                title = autoItem.name,
                type = TopShadeTileType.SHORTCUT,
                actionKey = "tbm_auto:${autoItem.id}:${autoItem.name}",
                iconResName = null,
                spanX = 1,
                spanY = 1,
            )
        }
    }

    val cardBg = if (isDark) LauncherColors.CanvasDark else Color(0xFFF9FAFB)
    val textColor = if (isDark) Color.White else Color(0xFF111827)
    val itemBg = if (isDark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.05f)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.75f))
            .clickable(onClick = onDismiss),
        contentAlignment = Alignment.Center,
    ) {
        Card(
            modifier = Modifier
                .fillMaxWidth(0.9f)
                .fillMaxHeight(0.85f)
                .clickable(enabled = false) {},
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = cardBg),
        ) {
            Column(modifier = Modifier.padding(20.dp)) {
                // Header Bar
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.top_shade_add_element),
                        color = textColor,
                        fontSize = 36.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.size(56.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close",
                            tint = textColor,
                            modifier = Modifier.size(36.dp),
                        )
                    }
                }

                // Category Tabs
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(vertical = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    categoryTabs.forEach { (tab, title) ->
                        val isTabSelected = selectedTab == tab
                        Box(
                            modifier = Modifier
                                .widthIn(min = 155.dp)
                                .height(72.dp)
                                .clip(RoundedCornerShape(36.dp))
                                .background(if (isTabSelected) LauncherColors.AccentBlue else if (isDark) Color.White.copy(alpha = 0.1f) else Color.Black.copy(alpha = 0.08f))
                                .clickable { selectedTab = tab }
                                .padding(horizontal = 16.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = title,
                                color = if (isTabSelected) Color.White else textColor,
                                fontSize = 24.sp,
                                lineHeight = 28.sp,
                                fontWeight = FontWeight.Medium,
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                if (selectedTab == AddTopShadeModalTab.MY_WIDGETS) {
                    if (myWidgets.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = stringResource(R.string.top_shade_my_widgets_empty),
                                color = textColor.copy(alpha = 0.72f),
                                fontSize = 20.sp,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(24.dp),
                            )
                        }
                    } else {
                        LazyVerticalGrid(
                            columns = GridCells.Adaptive(minSize = 220.dp),
                            modifier = Modifier.weight(1f),
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                            contentPadding = PaddingValues(bottom = 12.dp),
                        ) {
                            items(myWidgets, key = { it.id }) { widget ->
                                val kindLabelRes = when (widget.kind) {
                                    CustomWidgetKind.TELEMETRY -> R.string.widget_builder_kind_telemetry
                                    CustomWidgetKind.CONTROLS -> R.string.widget_builder_kind_controls
                                    CustomWidgetKind.HYBRID -> R.string.widget_builder_kind_hybrid
                                    CustomWidgetKind.APP_WIDGET -> R.string.widget_builder_kind_app_widget
                                    CustomWidgetKind.MEDIA_PLAYER -> R.string.widget_builder_kind_media_player
                                    CustomWidgetKind.VEHICLE_STATUS,
                                    CustomWidgetKind.ODOMETER,
                                    CustomWidgetKind.FUEL,
                                    CustomWidgetKind.TEMPERATURE,
                                    CustomWidgetKind.SETTINGS,
                                    -> R.string.widget_builder_kind_standard
                                }
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(145.dp)
                                        .clip(RoundedCornerShape(20.dp))
                                        .background(itemBg)
                                        .border(1.dp, if (isDark) Color.White.copy(alpha = 0.12f) else Color.Black.copy(alpha = 0.08f), RoundedCornerShape(20.dp))
                                        .clickable {
                                            onAdd(
                                                TopShadeTileSpec(
                                                    id = "cw_${widget.id}_${System.currentTimeMillis()}",
                                                    title = widget.name,
                                                    type = TopShadeTileType.CUSTOM_WIDGET,
                                                    actionKey = LauncherCustomWidgetStore.topShadeActionKeyForWidget(widget.id),
                                                    iconResName = null,
                                                    spanX = widget.defaultSpanX,
                                                    spanY = widget.defaultSpanY,
                                                ),
                                            )
                                        }
                                        .padding(14.dp),
                                ) {
                                    Text(
                                        text = "${widget.defaultSpanX}×${widget.defaultSpanY}",
                                        color = textColor.copy(alpha = 0.7f),
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier
                                            .align(Alignment.TopStart)
                                            .background(if (isDark) Color.White.copy(alpha = 0.12f) else Color.Black.copy(alpha = 0.08f), RoundedCornerShape(6.dp))
                                            .padding(horizontal = 8.dp, vertical = 2.dp),
                                    )
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .size(26.dp)
                                            .background(LauncherColors.AccentBlue.copy(alpha = 0.18f), CircleShape),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Add,
                                            contentDescription = "Add",
                                            tint = LauncherColors.AccentBlue,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    }
                                    Column(
                                        modifier = Modifier
                                            .align(Alignment.CenterStart)
                                            .padding(top = 14.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Text(
                                            text = widget.name,
                                            color = textColor,
                                            fontSize = 18.sp,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        val subtitle = if (widget.isBuiltIn()) {
                                            stringResource(kindLabelRes)
                                        } else {
                                            "${stringResource(kindLabelRes)} · ${widget.blocks.size}"
                                        }
                                        Text(
                                            text = subtitle,
                                            color = textColor.copy(alpha = 0.65f),
                                            fontSize = 13.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }
                    return@Column
                }

                val contactOptions = remember(destPresets, phonePresets) {
                    destPresets.map { preset ->
                        TopShadeTileSpec(
                            id = "dst_${preset.id}",
                            title = preset.title,
                            type = TopShadeTileType.SYSTEM_TOGGLE,
                            actionKey = destinationPresetActionKey(preset.id),
                            iconResName = null,
                            spanX = 1,
                            spanY = 1,
                        )
                    } + phonePresets.map { preset ->
                        TopShadeTileSpec(
                            id = "ph_${preset.id}",
                            title = preset.name,
                            type = TopShadeTileType.SYSTEM_TOGGLE,
                            actionKey = phonePresetActionKey(preset.id),
                            iconResName = null,
                            spanX = 1,
                            spanY = 1,
                        )
                    }
                }

                if (selectedTab == AddTopShadeModalTab.CONTACTS && contactOptions.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                            modifier = Modifier.padding(24.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.top_shade_contacts_empty),
                                color = textColor.copy(alpha = 0.72f),
                                fontSize = 20.sp,
                                textAlign = TextAlign.Center,
                            )
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(LauncherColors.AccentBlue)
                                    .clickable {
                                        onDismiss()
                                        openContactsSettings(context)
                                    }
                                    .padding(horizontal = 20.dp, vertical = 12.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.contacts_open_settings_action),
                                    color = Color.White,
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                    }
                    return@Column
                }

                // Selected Category List
                val currentList = when (selectedTab) {
                    AddTopShadeModalTab.VEHICLE -> carOptions
                    AddTopShadeModalTab.CLIMATE -> climateOptions
                    AddTopShadeModalTab.SYSTEM -> systemOptions
                    AddTopShadeModalTab.CONTACTS -> contactOptions
                    AddTopShadeModalTab.APPS -> appOptions
                    AddTopShadeModalTab.TBM -> tbmAutomationOptions
                    AddTopShadeModalTab.MY_WIDGETS -> emptyList()
                }

                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 170.dp),
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    contentPadding = PaddingValues(bottom = 12.dp),
                ) {
                    items(currentList, key = { it.id }) { option ->
                        val optionToAdd = if (selectedTab == AddTopShadeModalTab.CONTACTS) {
                            option.copy(id = "${option.id}_${System.currentTimeMillis()}")
                        } else {
                            option
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(145.dp)
                                .clip(RoundedCornerShape(20.dp))
                                .background(itemBg)
                                .border(1.dp, if (isDark) Color.White.copy(alpha = 0.12f) else Color.Black.copy(alpha = 0.08f), RoundedCornerShape(20.dp))
                                .clickable { onAdd(optionToAdd) }
                                .padding(10.dp),
                        ) {
                            if (option.spanX > 1 || option.spanY > 1) {
                                Text(
                                    text = "${option.spanX}×${option.spanY}",
                                    color = textColor.copy(alpha = 0.65f),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier
                                        .align(Alignment.TopStart)
                                        .background(if (isDark) Color.White.copy(alpha = 0.12f) else Color.Black.copy(alpha = 0.08f), RoundedCornerShape(6.dp))
                                        .padding(horizontal = 6.dp, vertical = 2.dp),
                                )
                            }

                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .size(26.dp)
                                    .background(LauncherColors.AccentBlue.copy(alpha = 0.18f), CircleShape),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Add,
                                    contentDescription = "Add",
                                    tint = LauncherColors.AccentBlue,
                                    modifier = Modifier.size(16.dp),
                                )
                            }

                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(top = 10.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                            ) {
                                val optionDestPreset = remember(option.actionKey, destPresetsById) {
                                    destinationPresetIdFromActionKey(option.actionKey)?.let { destPresetsById[it] }
                                }
                                val optionPhonePreset = remember(option.actionKey, phonePresetsById) {
                                    phonePresetIdFromActionKey(option.actionKey)?.let { phonePresetsById[it] }
                                }
                                val iconResId = remember(option.iconResName) {
                                    option.iconResName?.let { name ->
                                        context.resources.getIdentifier(name, "drawable", context.packageName).takeIf { it != 0 }
                                    }
                                }
                                val vectorIcon: ImageVector? = when (option.actionKey) {
                                    "brightness" -> IconBrightnessSun
                                    "vol_media" -> IconVolumeSpeaker
                                    "vol_phone" -> IconPhoneVector
                                    "vol_navi" -> IconNaviVector
                                    "vol_voice" -> IconMicVector
                                    "headrest_speaker" -> IconVolumeSpeaker
                                    else -> null
                                }

                                val isSeatHeat = option.actionKey.startsWith("seat_heat_")
                                val isSeatVent = option.actionKey.startsWith("seat_vent_")
                                val isAuto = option.actionKey == "hvac_auto"
                                val isSync = option.actionKey == "hvac_sync"
                                val isTempDriver = option.actionKey == "temp_driver"
                                val isTempPass = option.actionKey == "temp_pass"
                                val isHeaterLevel = option.actionKey == "hvac_heater_level"
                                val isFanSpeed = option.actionKey == "hvac_fan_speed"

                                if (isSeatHeat) {
                                    LauncherSeatHeatIcon(
                                        raw = 4,
                                        mirrored = option.actionKey.endsWith("_right"),
                                        badgeText = if (option.actionKey.contains("_rear_")) "REAR" else null,
                                        iconSizeDp = 48.dp,
                                        seatSizeDp = 40.dp,
                                    )
                                } else if (isSeatVent) {
                                    LauncherSeatVentIcon(
                                        raw = 7,
                                        mirrored = option.actionKey.endsWith("_right"),
                                        iconSizeDp = 48.dp,
                                        seatSizeDp = 40.dp,
                                    )
                                } else if (isAuto || isSync) {
                                    Box(
                                        modifier = Modifier.size(46.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            text = if (isSync) "SYNC" else "AUTO",
                                            color = if (isDark) Color.White else Color(0xFF374151),
                                            fontSize = 20.sp,
                                            fontWeight = FontWeight.Bold,
                                        )
                                    }
                                } else if (isTempDriver || isTempPass) {
                                    Box(
                                        modifier = Modifier.size(46.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            text = if (isTempDriver) {
                                                stringResource(R.string.top_shade_temp_driver_short)
                                            } else {
                                                stringResource(R.string.top_shade_temp_passenger_short)
                                            },
                                            color = if (isDark) Color.White else Color(0xFF374151),
                                            fontSize = 22.sp,
                                            fontWeight = FontWeight.Bold,
                                        )
                                    }
                                } else if (isHeaterLevel) {
                                    Box(
                                        modifier = Modifier.size(46.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            text = stringResource(R.string.top_shade_heater),
                                            color = if (isDark) Color.White else Color(0xFF374151),
                                            fontSize = 18.sp,
                                            fontWeight = FontWeight.Bold,
                                        )
                                    }
                                } else if (isFanSpeed) {
                                    Box(
                                        modifier = Modifier.size(46.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        LauncherFanSpeedIcon(
                                            speedLevel = 4,
                                            activeColor = HvacOnColor,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                        Image(
                                            painter = painterResource(id = R.drawable.ic_widget_fan),
                                            contentDescription = null,
                                            colorFilter = ColorFilter.tint(if (isDark) Color.White else Color(0xFF374151)),
                                            modifier = Modifier.size(24.dp),
                                        )
                                    }
                                } else if (option.actionKey == "adas_dist") {
                                    ThreeChevronsIcon(
                                        level = 3,
                                        activeColor = LauncherColors.AccentCyan,
                                        modifier = Modifier.size(42.dp),
                                    )
                                } else if (option.actionKey == "smart_acc") {
                                    Box(
                                        modifier = Modifier
                                            .size(42.dp)
                                            .clip(CircleShape)
                                            .background(Color.White)
                                            .border(3.dp, Color(0xFFEF4444), CircleShape),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            text = "60",
                                            color = Color.Black,
                                            fontSize = 16.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                        )
                                    }
                                } else if (option.actionKey == "drive_mode") {
                                    Box(
                                        modifier = Modifier.size(46.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            text = "DRIVE",
                                            color = if (isDark) Color.White else Color(0xFF374151),
                                            fontSize = 16.sp,
                                            fontWeight = FontWeight.Bold,
                                        )
                                    }
                                } else if (optionDestPreset != null) {
                                    Icon(
                                        painter = painterResource(id = destinationIconRes(optionDestPreset.iconName)),
                                        contentDescription = null,
                                        tint = destinationContentColor(optionDestPreset.colorHue, isDark),
                                        modifier = Modifier.size(46.dp),
                                    )
                                } else if (optionPhonePreset != null) {
                                    Icon(
                                        painter = painterResource(id = phoneIconRes(optionPhonePreset.iconName)),
                                        contentDescription = null,
                                        tint = destinationContentColor(optionPhonePreset.colorHue, isDark),
                                        modifier = Modifier.size(46.dp),
                                    )
                                } else if (iconResId != null) {
                                    Image(
                                        painter = painterResource(id = iconResId),
                                        contentDescription = null,
                                        colorFilter = ColorFilter.tint(if (isDark) Color.White else Color(0xFF374151)),
                                        modifier = Modifier
                                            .size(46.dp)
                                            .then(
                                                if (option.actionKey == "seat_adjust") {
                                                    Modifier.graphicsLayer { scaleX = -1f }
                                                } else Modifier
                                            ),
                                    )
                                } else if (vectorIcon != null) {
                                    Icon(
                                        imageVector = vectorIcon,
                                        contentDescription = null,
                                        tint = if (isDark) Color.White else Color(0xFF374151),
                                        modifier = Modifier.size(42.dp),
                                    )
                                } else if (option.type == TopShadeTileType.SHORTCUT && !option.actionKey.startsWith("tbm_auto:")) {
                                    val iconBitmap by produceState<ImageBitmap?>(initialValue = null, key1 = option.actionKey) {
                                        value = withContext(Dispatchers.IO) {
                                            runCatching {
                                                LauncherAppIconLoader.fromPackage(context, option.actionKey, 48)
                                            }.getOrNull()
                                        }
                                    }
                                    if (iconBitmap != null) {
                                        Image(
                                            bitmap = iconBitmap!!,
                                            contentDescription = null,
                                            modifier = Modifier.size(46.dp),
                                        )
                                    }
                                }

                                Spacer(modifier = Modifier.height(8.dp))

                                Text(
                                    text = option.localizedTitle(context),
                                    color = textColor,
                                    fontSize = 18.sp,
                                    lineHeight = 22.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    textAlign = TextAlign.Center,
                                    maxLines = if (optionPhonePreset != null) 1 else 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (optionPhonePreset != null) {
                                    Text(
                                        text = optionPhonePreset.number,
                                        color = textColor.copy(alpha = 0.65f),
                                        fontSize = 13.sp,
                                        textAlign = TextAlign.Center,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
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
