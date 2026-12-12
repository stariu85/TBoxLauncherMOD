package vad.dashing.tbox.ui.launcher

import android.content.Context
import android.graphics.PixelFormat
import android.util.Log
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.WindowManager
import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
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
    val logTag: String,
    val showFocusReason: String,
    val hideFocusReason: String,
    val heightPropertyId: Int? = null,
)

internal val DriverSeatAdjustSpec = SeatAdjustSpec(
    backrestPropertyId = MbCanKnownVehiclePropertyId.DRIVER_SEAT_BACK_FR,
    positionPropertyId = MbCanKnownVehiclePropertyId.DRIVER_SEAT_FR,
    titleResId = R.string.seat_adjust_driver_title,
    mirrorIcon = false,
    logTag = "DriverSeatOverlayWindow",
    showFocusReason = "driver_seat_overlay_shown",
    hideFocusReason = "driver_seat_overlay_hidden",
    heightPropertyId = MbCanKnownVehiclePropertyId.DRIVER_SEAT_REAR_END_UD,
)

internal val PassengerSeatAdjustSpec = SeatAdjustSpec(
    backrestPropertyId = MbCanKnownVehiclePropertyId.PASSENGER_SEAT_BACK_FR,
    positionPropertyId = MbCanKnownVehiclePropertyId.PASSENGER_SEAT_FR,
    titleResId = R.string.seat_adjust_passenger_title,
    mirrorIcon = true,
    logTag = "PassengerSeatOverlayWindow",
    showFocusReason = "passenger_seat_overlay_shown",
    hideFocusReason = "passenger_seat_overlay_hidden",
)

internal fun resolveSeatSliderCommand(sliderValue: Float): Int = when {
    sliderValue < -0.15f -> 1
    sliderValue > 0.15f -> 2
    else -> 0
}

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
    var sliderBackrest by remember { mutableFloatStateOf(0f) }
    var sliderPosition by remember { mutableFloatStateOf(0f) }
    var sliderHeight by remember { mutableFloatStateOf(0f) }

    val activeBackrestCommand = remember(sliderBackrest) {
        resolveSeatSliderCommand(sliderBackrest)
    }

    val activePositionCommand = remember(sliderPosition) {
        resolveSeatSliderCommand(sliderPosition)
    }

    val activeHeightCommand = remember(sliderHeight) {
        resolveSeatSliderCommand(sliderHeight)
    }

    LaunchedEffect(activeBackrestCommand, spec.backrestPropertyId) {
        if (activeBackrestCommand != 0) {
            while (isActive) {
                MbCanEngineFacade.canSetVehicleParam(
                    spec.backrestPropertyId,
                    activeBackrestCommand,
                )
                delay(120)
            }
        } else {
            MbCanEngineFacade.canSetVehicleParam(
                spec.backrestPropertyId,
                0,
            )
        }
    }

    LaunchedEffect(activePositionCommand, spec.positionPropertyId) {
        if (activePositionCommand != 0) {
            while (isActive) {
                MbCanEngineFacade.canSetVehicleParam(
                    spec.positionPropertyId,
                    activePositionCommand,
                )
                delay(120)
            }
        } else {
            MbCanEngineFacade.canSetVehicleParam(
                spec.positionPropertyId,
                0,
            )
        }
    }

    LaunchedEffect(activeHeightCommand, spec.heightPropertyId) {
        val propertyId = spec.heightPropertyId ?: return@LaunchedEffect
        if (activeHeightCommand != 0) {
            while (isActive) {
                MbCanEngineFacade.canSetVehicleParam(
                    propertyId,
                    activeHeightCommand,
                )
                delay(120)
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

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (spec.heightPropertyId != null) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = stringResource(R.string.seat_adjust_height),
                        color = LauncherColors.TextPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = stringResource(R.string.seat_adjust_up),
                        color = if (sliderHeight < -0.15f) LauncherColors.AccentCyan else LauncherColors.TextMuted,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    SeatHeightVerticalSlider(
                        value = sliderHeight,
                        onValueChange = { newVal -> sliderHeight = newVal },
                        onValueChangeFinished = { sliderHeight = 0f },
                        modifier = Modifier
                            .width(52.dp)
                            .height(200.dp),
                    )
                    Text(
                        text = stringResource(R.string.seat_adjust_down),
                        color = if (sliderHeight > 0.15f) LauncherColors.AccentCyan else LauncherColors.TextMuted,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                // Slider 1: Backrest Incline
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.seat_adjust_forward),
                            color = if (sliderBackrest < -0.15f) LauncherColors.AccentCyan else LauncherColors.TextMuted,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = stringResource(R.string.seat_adjust_backrest),
                            color = LauncherColors.TextPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = stringResource(R.string.seat_adjust_backward),
                            color = if (sliderBackrest > 0.15f) LauncherColors.AccentCyan else LauncherColors.TextMuted,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }

                    Slider(
                        value = sliderBackrest,
                        onValueChange = { newVal -> sliderBackrest = newVal },
                        onValueChangeFinished = { sliderBackrest = 0f },
                        valueRange = -1f..1f,
                        modifier = Modifier.fillMaxWidth(),
                        colors = SliderDefaults.colors(
                            thumbColor = LauncherColors.AccentCyan,
                            activeTrackColor = LauncherColors.AccentCyan,
                            inactiveTrackColor = LauncherColors.CardDarkElevated,
                        ),
                    )
                }

                // Slider 2: Seat Position
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.seat_adjust_forward),
                            color = if (sliderPosition < -0.15f) LauncherColors.AccentCyan else LauncherColors.TextMuted,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = stringResource(R.string.seat_adjust_position),
                            color = LauncherColors.TextPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = stringResource(R.string.seat_adjust_backward),
                            color = if (sliderPosition > 0.15f) LauncherColors.AccentCyan else LauncherColors.TextMuted,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }

                    Slider(
                        value = sliderPosition,
                        onValueChange = { newVal -> sliderPosition = newVal },
                        onValueChangeFinished = { sliderPosition = 0f },
                        valueRange = -1f..1f,
                        modifier = Modifier.fillMaxWidth(),
                        colors = SliderDefaults.colors(
                            thumbColor = LauncherColors.AccentCyan,
                            activeTrackColor = LauncherColors.AccentCyan,
                            inactiveTrackColor = LauncherColors.CardDarkElevated,
                        ),
                    )
                }
            }
        }
    }
}

internal fun resolveSeatVerticalSliderValue(
    positionY: Float,
    heightPx: Float,
    thumbRadiusPx: Float,
): Float {
    val travelPx = (heightPx - thumbRadiusPx * 2f).coerceAtLeast(1f)
    val fractionFromTop = ((positionY - thumbRadiusPx) / travelPx).coerceIn(0f, 1f)
    return fractionFromTop * 2f - 1f
}

@Composable
private fun SeatHeightVerticalSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var heightPx by remember { mutableIntStateOf(0) }
    val thumbRadiusPx = with(LocalDensity.current) { 10.dp.toPx() }
    val trackWidthPx = with(LocalDensity.current) { 6.dp.toPx() }

    Canvas(
        modifier = modifier
            .onSizeChanged { heightPx = it.height }
            .pointerInput(heightPx, thumbRadiusPx) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    onValueChange(
                        resolveSeatVerticalSliderValue(
                            positionY = down.position.y,
                            heightPx = heightPx.toFloat(),
                            thumbRadiusPx = thumbRadiusPx,
                        ),
                    )
                    down.consume()
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (change.pressed) {
                            onValueChange(
                                resolveSeatVerticalSliderValue(
                                    positionY = change.position.y,
                                    heightPx = heightPx.toFloat(),
                                    thumbRadiusPx = thumbRadiusPx,
                                ),
                            )
                            change.consume()
                        } else {
                            change.consume()
                            break
                        }
                    }
                    onValueChangeFinished()
                }
            },
    ) {
        val centerX = size.width / 2f
        val thumbTravelPx = (size.height - thumbRadiusPx * 2f).coerceAtLeast(0f)
        val fractionFromTop = ((value.coerceIn(-1f, 1f) + 1f) / 2f)
        val thumbY = thumbRadiusPx + fractionFromTop * thumbTravelPx
        val top = Offset(centerX, thumbRadiusPx)
        val bottom = Offset(centerX, size.height - thumbRadiusPx)
        val thumb = Offset(centerX, thumbY)

        drawLine(
            color = LauncherColors.CardDarkElevated,
            start = top,
            end = bottom,
            strokeWidth = trackWidthPx,
            cap = StrokeCap.Round,
        )
        drawLine(
            color = LauncherColors.AccentCyan,
            start = thumb,
            end = bottom,
            strokeWidth = trackWidthPx,
            cap = StrokeCap.Round,
        )
        drawCircle(
            color = LauncherColors.AccentCyan,
            radius = thumbRadiusPx,
            center = thumb,
        )
    }
}
