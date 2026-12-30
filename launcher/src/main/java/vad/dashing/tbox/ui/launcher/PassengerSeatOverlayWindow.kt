package vad.dashing.tbox.ui.launcher

import android.content.Context
import android.graphics.PixelFormat
import android.util.Log
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.WindowManager
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlin.math.abs
import vad.dashing.tbox.LauncherHomeActivity
import vad.dashing.tbox.LauncherHomeActivityHolder
import vad.dashing.tbox.R
import vad.dashing.tbox.mbcan.MbCanEngineFacade
import vad.dashing.tbox.mbcan.MbCanKnownVehiclePropertyId
import vad.dashing.tbox.ui.MyLifecycleOwner
import vad.dashing.tbox.ui.ProvideUiClickSounds
import vad.dashing.tbox.ui.theme.TboxAppTheme

internal data class SeatAdjustSpec(
    val backrestPropertyId: Int,
    val positionPropertyId: Int,
    @StringRes val titleResId: Int,
    val mirrorIcon: Boolean,
    val mirrorSeat: Boolean,
    val logTag: String,
    val showFocusReason: String,
    val hideFocusReason: String,
    val heightPropertyId: Int? = null,
)

internal val DriverSeatAdjustSpec = SeatAdjustSpec(
    backrestPropertyId = MbCanKnownVehiclePropertyId.DRIVER_SEAT_BACK_FR,
    positionPropertyId = MbCanKnownVehiclePropertyId.DRIVER_SEAT_FR,
    titleResId = R.string.seat_adjust_driver_title,
    mirrorIcon = true,
    mirrorSeat = false,
    logTag = "DriverSeatOverlayWindow",
    showFocusReason = "driver_seat_overlay_shown",
    hideFocusReason = "driver_seat_overlay_hidden",
    heightPropertyId = MbCanKnownVehiclePropertyId.DRIVER_SEAT_REAR_END_UD,
)

internal val PassengerSeatAdjustSpec = SeatAdjustSpec(
    backrestPropertyId = MbCanKnownVehiclePropertyId.PASSENGER_SEAT_BACK_FR,
    positionPropertyId = MbCanKnownVehiclePropertyId.PASSENGER_SEAT_FR,
    titleResId = R.string.seat_adjust_passenger_title,
    mirrorIcon = false,
    mirrorSeat = true,
    logTag = "PassengerSeatOverlayWindow",
    showFocusReason = "passenger_seat_overlay_shown",
    hideFocusReason = "passenger_seat_overlay_hidden",
)

internal class SeatAdjustOverlayHost(
    private val spec: SeatAdjustSpec,
    private val hidePeer: () -> Unit,
) {
    @Volatile
    private var composeView: ComposeView? = null
    private var lifecycleOwner: MyLifecycleOwner? = null
    private var windowManager: WindowManager? = null
    private var dismissCallback: (() -> Unit)? = null

    fun isShowing(): Boolean = composeView != null

    fun show(
        context: Context,
        onDismiss: () -> Unit = {},
    ): Boolean {
        hidePeer()
        hide()
        LauncherAdasQuickSettingsWindow.hide()
        val activity = LauncherHomeActivityHolder.instance ?: (context as? LauncherHomeActivity)
            ?: return false
        if (activity.isFinishing || activity.isDestroyed) return false

        val owner = MyLifecycleOwner().also {
            it.setCurrentState(Lifecycle.State.CREATED)
            it.setCurrentState(Lifecycle.State.STARTED)
            it.setCurrentState(Lifecycle.State.RESUMED)
        }
        val wm = activity.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val type = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            type,
            WindowManager.LayoutParams.FLAG_DIM_BEHIND or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.CENTER
            dimAmount = 0.40f
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
        }

        val dismiss = {
            MbCanEngineFacade.canSetVehicleParam(spec.backrestPropertyId, 0)
            MbCanEngineFacade.canSetVehicleParam(spec.positionPropertyId, 0)
            spec.heightPropertyId?.let { MbCanEngineFacade.canSetVehicleParam(it, 0) }
            onDismiss()
            hide()
        }

        val view = ComposeView(activity).apply {
            isFocusable = true
            isFocusableInTouchMode = true
            setOnKeyListener { _, keyCode, event ->
                if (keyCode != KeyEvent.KEYCODE_BACK) return@setOnKeyListener false
                if (event.action == KeyEvent.ACTION_UP) dismiss()
                true
            }
            setOnTouchListener { _, event ->
                if (event.action == MotionEvent.ACTION_OUTSIDE) {
                    dismiss()
                    performClick()
                    true
                } else {
                    false
                }
            }
            setViewTreeLifecycleOwner(owner)
            setViewTreeSavedStateRegistryOwner(owner)
            setViewTreeViewModelStoreOwner(activity)
            setContent {
                ProvideUiClickSounds {
                    val isDark = LauncherThemeState.darkTheme
                    TboxAppTheme(theme = if (isDark) 2 else 1) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                    onClick = dismiss,
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Surface(
                                modifier = Modifier
                                    .widthIn(min = 280.dp, max = 520.dp)
                                    .padding(16.dp)
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null,
                                        onClick = {},
                                    ),
                                shape = RoundedCornerShape(24.dp),
                                color = LauncherColors.CardDark,
                                shadowElevation = 12.dp,
                            ) {
                                SeatAdjustContent(
                                    spec = spec,
                                    onDismiss = dismiss,
                                )
                            }
                        }
                    }
                }
            }
        }

        return runCatching {
            lifecycleOwner = owner
            windowManager = wm
            dismissCallback = onDismiss
            wm.addView(view, params)
            composeView = view
            view.requestFocus()
            LauncherOverlayBar.bringToFront()
            LauncherEdgeGestureOverlay.bringToFront()
            LauncherVirtualDisplayFocusController.syncHostWindowFocus(activity, reason = spec.showFocusReason)
            if (vad.dashing.tbox.assistant.AssistantTrainingRecorder.isRecording) {
                val overlayId = if (spec === DriverSeatAdjustSpec) {
                    vad.dashing.tbox.assistant.LearnedAction.OVERLAY_DRIVER_SEAT
                } else {
                    vad.dashing.tbox.assistant.LearnedAction.OVERLAY_PASSENGER_SEAT
                }
                vad.dashing.tbox.assistant.AssistantTrainingRecorder.record(
                    vad.dashing.tbox.assistant.LearnedAction.OpenOverlay(overlayId),
                )
            }
            Log.w(spec.logTag, "seat overlay shown")
            true
        }.onFailure {
            Log.e(spec.logTag, "Unable to add seat overlay", it)
            lifecycleOwner = null
            windowManager = null
            dismissCallback = null
            owner.setCurrentState(Lifecycle.State.DESTROYED)
            owner.clear()
        }.getOrDefault(false)
    }

    fun hide() {
        val view = composeView ?: return
        composeView = null
        val cb = dismissCallback
        dismissCallback = null
        runCatching {
            MbCanEngineFacade.canSetVehicleParam(spec.backrestPropertyId, 0)
            MbCanEngineFacade.canSetVehicleParam(spec.positionPropertyId, 0)
            spec.heightPropertyId?.let { MbCanEngineFacade.canSetVehicleParam(it, 0) }
            windowManager?.removeViewImmediate(view)
        }.onFailure { Log.w(spec.logTag, "Unable to remove seat overlay", it) }
        windowManager = null
        lifecycleOwner?.let { owner ->
            owner.setCurrentState(Lifecycle.State.DESTROYED)
            owner.clear()
        }
        lifecycleOwner = null
        cb?.invoke()
        LauncherVirtualDisplayFocusController.syncHostWindowFocus(reason = spec.hideFocusReason)
        Log.w(spec.logTag, "seat overlay hidden")
    }
}

internal object PassengerSeatOverlayWindow {
    private val host = SeatAdjustOverlayHost(
        spec = PassengerSeatAdjustSpec,
        hidePeer = { DriverSeatOverlayWindow.hide() },
    )

    fun isShowing(): Boolean = host.isShowing()

    fun show(
        context: Context,
        onDismiss: () -> Unit = {},
    ): Boolean = host.show(context, onDismiss)

    fun hide(): Unit = host.hide()
}

@Composable
internal fun SeatAdjustContent(
    spec: SeatAdjustSpec,
    onDismiss: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f),
            ) {
                Image(
                    painter = painterResource(R.drawable.ic_seat_memory_btn),
                    contentDescription = null,
                    modifier = Modifier
                        .size(28.dp)
                        .then(
                            if (spec.mirrorIcon) {
                                Modifier.graphicsLayer { scaleX = -1f }
                            } else {
                                Modifier
                            }
                        ),
                    colorFilter = ColorFilter.tint(LauncherColors.TextPrimary),
                )
                Text(
                    text = stringResource(spec.titleResId),
                    color = LauncherColors.TextPrimary,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
            IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = "Close",
                    tint = LauncherColors.TextSecondary,
                )
            }
        }
        SeatAdjustmentControl(
            spec = spec,
            seatWidth = 240.dp,
            showHint = true,
        )
    }
}

@Volatile
internal var isSeatAdjustDragActive: Boolean = false

@Composable
internal fun SeatAdjustmentControl(
    spec: SeatAdjustSpec,
    seatWidth: Dp,
    modifier: Modifier = Modifier,
    showHint: Boolean = false,
    enabled: Boolean = true,
) {
    var backrestCommand by remember { mutableIntStateOf(0) }
    var positionCommand by remember { mutableIntStateOf(0) }
    var heightCommand by remember { mutableIntStateOf(0) }

    var backrestTiltDeg by remember { mutableFloatStateOf(0f) }
    var seatOffsetXPx by remember { mutableFloatStateOf(0f) }
    var seatOffsetYPx by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(enabled) {
        if (!enabled) {
            backrestCommand = 0
            positionCommand = 0
            heightCommand = 0
            backrestTiltDeg = 0f
            seatOffsetXPx = 0f
            seatOffsetYPx = 0f
        }
    }

    LaunchedEffect(backrestCommand, spec.backrestPropertyId) {
        val activeCommand = backrestCommand
        if (activeCommand != 0) {
            val startedAtMs = android.os.SystemClock.elapsedRealtime()
            var sentPulse = false
            try {
                while (isActive) {
                    MbCanEngineFacade.canSetVehicleParam(
                        spec.backrestPropertyId,
                        activeCommand,
                    )
                    sentPulse = true
                    delay(vad.dashing.tbox.assistant.LearnedAction.SEAT_ADJUST_PULSE_INTERVAL_MS)
                }
            } finally {
                if (sentPulse && vad.dashing.tbox.assistant.AssistantTrainingRecorder.isRecording) {
                    val elapsed = (android.os.SystemClock.elapsedRealtime() - startedAtMs)
                        .coerceIn(
                            vad.dashing.tbox.assistant.LearnedAction.SEAT_ADJUST_PULSE_INTERVAL_MS,
                            vad.dashing.tbox.assistant.LearnedAction.MAX_SEAT_ADJUST_DURATION_MS,
                        )
                    vad.dashing.tbox.assistant.AssistantTrainingRecorder.record(
                        vad.dashing.tbox.assistant.LearnedAction.SeatAdjustPulse(
                            propertyId = spec.backrestPropertyId,
                            direction = activeCommand,
                            durationMs = elapsed,
                        ),
                    )
                }
            }
        } else {
            MbCanEngineFacade.canSetVehicleParam(
                spec.backrestPropertyId,
                0,
            )
        }
    }

    LaunchedEffect(positionCommand, spec.positionPropertyId) {
        val activeCommand = positionCommand
        if (activeCommand != 0) {
            val startedAtMs = android.os.SystemClock.elapsedRealtime()
            var sentPulse = false
            try {
                while (isActive) {
                    MbCanEngineFacade.canSetVehicleParam(
                        spec.positionPropertyId,
                        activeCommand,
                    )
                    sentPulse = true
                    delay(vad.dashing.tbox.assistant.LearnedAction.SEAT_ADJUST_PULSE_INTERVAL_MS)
                }
            } finally {
                if (sentPulse && vad.dashing.tbox.assistant.AssistantTrainingRecorder.isRecording) {
                    val elapsed = (android.os.SystemClock.elapsedRealtime() - startedAtMs)
                        .coerceIn(
                            vad.dashing.tbox.assistant.LearnedAction.SEAT_ADJUST_PULSE_INTERVAL_MS,
                            vad.dashing.tbox.assistant.LearnedAction.MAX_SEAT_ADJUST_DURATION_MS,
                        )
                    vad.dashing.tbox.assistant.AssistantTrainingRecorder.record(
                        vad.dashing.tbox.assistant.LearnedAction.SeatAdjustPulse(
                            propertyId = spec.positionPropertyId,
                            direction = activeCommand,
                            durationMs = elapsed,
                        ),
                    )
                }
            }
        } else {
            MbCanEngineFacade.canSetVehicleParam(
                spec.positionPropertyId,
                0,
            )
        }
    }

    LaunchedEffect(heightCommand, spec.heightPropertyId) {
        val propertyId = spec.heightPropertyId ?: return@LaunchedEffect
        val activeCommand = heightCommand
        if (activeCommand != 0) {
            val startedAtMs = android.os.SystemClock.elapsedRealtime()
            var sentPulse = false
            try {
                while (isActive) {
                    MbCanEngineFacade.canSetVehicleParam(
                        propertyId,
                        activeCommand,
                    )
                    sentPulse = true
                    delay(vad.dashing.tbox.assistant.LearnedAction.SEAT_ADJUST_PULSE_INTERVAL_MS)
                }
            } finally {
                if (sentPulse && vad.dashing.tbox.assistant.AssistantTrainingRecorder.isRecording) {
                    val elapsed = (android.os.SystemClock.elapsedRealtime() - startedAtMs)
                        .coerceIn(
                            vad.dashing.tbox.assistant.LearnedAction.SEAT_ADJUST_PULSE_INTERVAL_MS,
                            vad.dashing.tbox.assistant.LearnedAction.MAX_SEAT_ADJUST_DURATION_MS,
                        )
                    vad.dashing.tbox.assistant.AssistantTrainingRecorder.record(
                        vad.dashing.tbox.assistant.LearnedAction.SeatAdjustPulse(
                            propertyId = propertyId,
                            direction = activeCommand,
                            durationMs = elapsed,
                        ),
                    )
                }
            }
        } else {
            MbCanEngineFacade.canSetVehicleParam(propertyId, 0)
        }
    }

    DisposableEffect(spec.backrestPropertyId, spec.positionPropertyId, spec.heightPropertyId) {
        onDispose {
            MbCanEngineFacade.canSetVehicleParam(spec.backrestPropertyId, 0)
            MbCanEngineFacade.canSetVehicleParam(spec.positionPropertyId, 0)
            spec.heightPropertyId?.let { MbCanEngineFacade.canSetVehicleParam(it, 0) }
        }
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .width(seatWidth)
                    .aspectRatio(SEAT_VIEW_WIDTH / SEAT_VIEW_HEIGHT)
                    .then(
                        if (!enabled) {
                            Modifier
                        } else {
                            Modifier.pointerInput(spec.heightPropertyId, spec.mirrorSeat, seatWidth) {
                                // Horizontal drag on the backrest = recline. On the base the dominant
                                // axis picks height (vertical) or seat position (horizontal).
                                // The passenger seat is mirrored, so right = forward there.
                                val dragScale = (seatWidth.value / 240f).coerceAtLeast(1f)
                                val visualOffsetScale = (seatWidth.value / 240f).coerceIn(0.55f, 2f)
                                val maxDragPx = 90.dp.toPx() * dragScale
                                val deadZonePx = 6.dp.toPx() * dragScale
                                val maxOffsetPx = 12.dp.toPx() * visualOffsetScale
                                val heightEnabled = spec.heightPropertyId != null
                                val commandSign = if (spec.mirrorSeat) -1f else 1f
                                val tiltSign = if (spec.mirrorSeat) -1f else 1f
                                awaitEachGesture {
                                    val down = awaitFirstDown(requireUnconsumed = false)
                                    val zone = resolveSeatTouchZone(
                                        localX = down.position.x,
                                        localY = down.position.y,
                                        viewWidth = size.width.toFloat(),
                                        viewHeight = size.height.toFloat(),
                                        mirrored = spec.mirrorSeat,
                                    )
                                    if (zone == SeatTouchZone.None) {
                                        return@awaitEachGesture
                                    }
                                    isSeatAdjustDragActive = true
                                    down.consume()
                                    val start = down.position
                                    var baseMode: SeatBaseDragMode? = null
                                    try {
                                        while (true) {
                                            val event = awaitPointerEvent()
                                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                            if (!change.pressed) {
                                                change.consume()
                                                break
                                            }
                                            val dx = change.position.x - start.x
                                            val dy = change.position.y - start.y
                                            if (zone == SeatTouchZone.Backrest) {
                                                backrestTiltDeg =
                                                    resolveSeatDragFraction(dx, maxDragPx) *
                                                        SEAT_BACKREST_MAX_TILT_DEG * tiltSign
                                                backrestCommand =
                                                    resolveSeatDragCommand(dx * commandSign, deadZonePx)
                                            } else {
                                                if (baseMode == null) {
                                                    if (abs(dx) < deadZonePx && abs(dy) < deadZonePx) {
                                                        change.consume()
                                                        continue
                                                    }
                                                    baseMode = if (abs(dx) > abs(dy)) {
                                                        SeatBaseDragMode.Position
                                                    } else {
                                                        SeatBaseDragMode.Height
                                                    }
                                                }
                                                when (baseMode) {
                                                    SeatBaseDragMode.Position -> {
                                                        seatOffsetXPx =
                                                            resolveSeatDragFraction(dx, maxDragPx) * maxOffsetPx
                                                        positionCommand =
                                                            resolveSeatDragCommand(dx * commandSign, deadZonePx)
                                                    }
                                                    SeatBaseDragMode.Height -> if (heightEnabled) {
                                                        seatOffsetYPx =
                                                            resolveSeatDragFraction(dy, maxDragPx) * maxOffsetPx
                                                        heightCommand = resolveSeatDragCommand(dy, deadZonePx)
                                                    }
                                                }
                                            }
                                            change.consume()
                                        }
                                    } finally {
                                        isSeatAdjustDragActive = false
                                        backrestCommand = 0
                                        positionCommand = 0
                                        heightCommand = 0
                                        backrestTiltDeg = 0f
                                        seatOffsetXPx = 0f
                                        seatOffsetYPx = 0f
                                    }
                                }
                            }
                        },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            translationX = seatOffsetXPx
                            translationY = seatOffsetYPx
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                if (spec.mirrorSeat) scaleX = -1f
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Image(
                            painter = painterResource(R.drawable.ic_seat_base),
                            contentDescription = null,
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Fit,
                        )
                        Image(
                            painter = painterResource(R.drawable.ic_seat_backrest),
                            contentDescription = null,
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    transformOrigin = SeatBackrestPivot
                                    rotationZ = backrestTiltDeg
                                },
                            contentScale = ContentScale.Fit,
                        )
                    }
                }
            }
        }

        if (showHint) {
            Text(
                text = stringResource(
                    if (spec.heightPropertyId != null) {
                        R.string.seat_adjust_hint
                    } else {
                        R.string.seat_adjust_hint_passenger
                    }
                ),
                color = LauncherColors.TextMuted,
                fontSize = 12.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/** Crop of the 1024×1024 seat artwork used by both seat vector layers. */
internal const val SEAT_VIEW_LEFT = 120f
internal const val SEAT_VIEW_TOP = 80f
internal const val SEAT_VIEW_WIDTH = 760f
internal const val SEAT_VIEW_HEIGHT = 850f

/** Hinge position in the original SVG coordinates (610, 710). */
private const val SEAT_PIVOT_X = 610f
private const val SEAT_PIVOT_Y = 710f
private const val SEAT_BACKREST_MAX_TILT_DEG = 7f

private val SeatBackrestPivot = TransformOrigin(
    (SEAT_PIVOT_X - SEAT_VIEW_LEFT) / SEAT_VIEW_WIDTH,
    (SEAT_PIVOT_Y - SEAT_VIEW_TOP) / SEAT_VIEW_HEIGHT,
)

internal enum class SeatTouchZone { Backrest, Base, None }

private enum class SeatBaseDragMode { Position, Height }

/**
 * Hit zones use the original artwork coordinates so the backrest and cushion can be
 * grabbed independently. The backrest wins in the hinge area where it overlaps the base.
 */
internal fun resolveSeatTouchZone(
    localX: Float,
    localY: Float,
    viewWidth: Float,
    viewHeight: Float,
    mirrored: Boolean = false,
): SeatTouchZone {
    if (viewWidth <= 0f || viewHeight <= 0f) return SeatTouchZone.None
    if (localX !in 0f..viewWidth || localY !in 0f..viewHeight) return SeatTouchZone.None
    val sampledX = if (mirrored) viewWidth - localX else localX
    val x = SEAT_VIEW_LEFT + sampledX / viewWidth * SEAT_VIEW_WIDTH
    val y = SEAT_VIEW_TOP + localY / viewHeight * SEAT_VIEW_HEIGHT
    if (y <= 650f && x in 470f..830f) return SeatTouchZone.Backrest
    if (y in 650f..760f && x in 690f..830f) return SeatTouchZone.Backrest
    if (y in 630f..890f && x in 170f..690f) return SeatTouchZone.Base
    return SeatTouchZone.None
}

/** 1 = forward/up, 2 = backward/down, 0 = inside the dead zone. */
internal fun resolveSeatDragCommand(deltaPx: Float, deadZonePx: Float): Int = when {
    deltaPx < -deadZonePx -> 1
    deltaPx > deadZonePx -> 2
    else -> 0
}

/** Drag distance as -1..1 for the visual tilt/offset feedback. */
internal fun resolveSeatDragFraction(deltaPx: Float, maxDragPx: Float): Float =
    if (maxDragPx <= 0f) 0f else (deltaPx / maxDragPx).coerceIn(-1f, 1f)
