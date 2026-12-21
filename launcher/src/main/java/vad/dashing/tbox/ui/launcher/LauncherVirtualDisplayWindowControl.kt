package vad.dashing.tbox.ui.launcher

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

internal enum class VirtualDisplayWindowControl {
    CLOSE,
    OPEN_IN_WORK_AREA,
}

internal const val VIRTUAL_DISPLAY_WINDOW_CONTROL_WINDOW_DP = 32f
internal const val VIRTUAL_DISPLAY_WINDOW_CONTROL_PAINT_DP = 26f
internal const val VIRTUAL_DISPLAY_WINDOW_CONTROL_MARGIN_DP = 6f

/**
 * Circular grey window-control button shared by free-window VDs and desktop program-window
 * widgets. Callers host it in a small TYPE_APPLICATION_OVERLAY window because the VD
 * SurfaceView is drawn with setZOrderOnTop(true) above ordinary Compose children.
 */
@Composable
internal fun VirtualDisplayWindowControlButton(
    control: VirtualDisplayWindowControl,
    useDarkTheme: Boolean,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val latestOnClick by rememberUpdatedState(onClick)
    Box(
        modifier = modifier
            .fillMaxSize()
            .semantics { contentDescription = description }
            .pointerInput(control) {
                detectTapGestures { latestOnClick() }
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.size(VIRTUAL_DISPLAY_WINDOW_CONTROL_PAINT_DP.dp)) {
            val centerPoint = center
            val radius = size.minDimension / 2f
            drawCircle(
                color = if (useDarkTheme) Color(0xD08A8F98) else Color(0xD0707680),
                radius = radius,
                center = centerPoint,
            )
            val strokeWidth = 2.2.dp.toPx()
            when (control) {
                VirtualDisplayWindowControl.CLOSE -> {
                    val arm = radius * 0.36f
                    drawLine(
                        color = Color.White,
                        start = Offset(centerPoint.x - arm, centerPoint.y - arm),
                        end = Offset(centerPoint.x + arm, centerPoint.y + arm),
                        strokeWidth = strokeWidth,
                        cap = StrokeCap.Round,
                    )
                    drawLine(
                        color = Color.White,
                        start = Offset(centerPoint.x + arm, centerPoint.y - arm),
                        end = Offset(centerPoint.x - arm, centerPoint.y + arm),
                        strokeWidth = strokeWidth,
                        cap = StrokeCap.Round,
                    )
                }

                VirtualDisplayWindowControl.OPEN_IN_WORK_AREA -> {
                    val halfSide = radius * 0.36f
                    drawRoundRect(
                        color = Color.White,
                        topLeft = Offset(centerPoint.x - halfSide, centerPoint.y - halfSide),
                        size = Size(halfSide * 2f, halfSide * 2f),
                        cornerRadius = CornerRadius(halfSide * 0.18f, halfSide * 0.18f),
                        style = Stroke(width = strokeWidth, join = StrokeJoin.Round),
                    )
                }
            }
        }
    }
}
