package vad.dashing.tbox.ui.launcher

import android.graphics.Rect
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

internal val FLOATING_CARD_OUTER_MARGIN = 12.dp
internal val FLOATING_CARD_GAP = 12.dp
internal val FLOATING_CARD_HALF_GAP = 6.dp
internal val FLOATING_CARD_BORDER_WIDTH = 1.dp
internal const val FLOATING_PANEL_TRANSPARENCY_DEFAULT = 20
internal const val FLOATING_PANEL_TRANSPARENCY_MIN = 10
internal const val FLOATING_PANEL_TRANSPARENCY_MAX = 90
internal const val FLOATING_GLASS_SURFACE_ALPHA = 0.80f

internal fun normalizeFloatingPanelTransparency(percent: Int): Int =
    percent.coerceIn(FLOATING_PANEL_TRANSPARENCY_MIN, FLOATING_PANEL_TRANSPARENCY_MAX)

internal fun resolveFloatingPanelTransparencyValue(
    themeSpecificValue: Int?,
    legacyValue: Int?,
): Int = normalizeFloatingPanelTransparency(
    themeSpecificValue ?: legacyValue ?: FLOATING_PANEL_TRANSPARENCY_DEFAULT,
)

internal fun resolveFloatingPanelSurfaceAlpha(transparencyPercent: Int): Float =
    (100 - normalizeFloatingPanelTransparency(transparencyPercent)) / 100f

internal fun resolveEffectiveWallpaperScaleMode(
    userScaleMode: WallpaperScaleMode,
    floatingUiEnabled: Boolean,
): WallpaperScaleMode = if (floatingUiEnabled) WallpaperScaleMode.FILL_CROP else userScaleMode

internal fun resolveFloatingWallpaperScaleModeForDimensions(
    videoWidth: Int,
    videoHeight: Int,
    screenWidth: Int,
    screenHeight: Int,
): WallpaperScaleMode {
    if (videoWidth <= 0 || videoHeight <= 0 || screenWidth <= 0 || screenHeight <= 0) {
        return WallpaperScaleMode.FILL_CROP
    }
    val videoAspect = videoWidth.toFloat() / videoHeight.toFloat()
    val screenAspect = screenWidth.toFloat() / screenHeight.toFloat()
    return if (videoAspect >= screenAspect) {
        WallpaperScaleMode.FILL_HEIGHT
    } else {
        WallpaperScaleMode.FILL_WIDTH
    }
}

internal data class FloatingVdPadding(
    val startDp: Dp,
    val topDp: Dp,
    val endDp: Dp,
    val bottomDp: Dp,
    val splitGapDp: Dp,
)

internal fun resolveFloatingVdPadding(
    floatingUiEnabled: Boolean,
    mode: VirtualDisplayLayoutMode,
    adasPanelVisible: Boolean,
): FloatingVdPadding {
    if (!floatingUiEnabled) {
        return FloatingVdPadding(
            startDp = 0.dp,
            topDp = 0.dp,
            endDp = 0.dp,
            bottomDp = 0.dp,
            splitGapDp = 0.dp,
        )
    }
    val startDp = if ((mode == VirtualDisplayLayoutMode.FULL_WIDTH) || !adasPanelVisible) {
        FLOATING_CARD_OUTER_MARGIN
    } else {
        FLOATING_CARD_HALF_GAP
    }
    val splitGapDp = if (mode == VirtualDisplayLayoutMode.SPLIT) {
        FLOATING_CARD_GAP
    } else {
        0.dp
    }
    return FloatingVdPadding(
        startDp = startDp,
        topDp = FLOATING_CARD_OUTER_MARGIN,
        endDp = FLOATING_CARD_OUTER_MARGIN,
        bottomDp = FLOATING_CARD_OUTER_MARGIN,
        splitGapDp = splitGapDp,
    )
}

internal data class FloatingBoundsPx(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
) {
    val width: Int get() = (right - left).coerceAtLeast(0)
    val height: Int get() = (bottom - top).coerceAtLeast(0)
    val centerY: Int get() = (top + bottom) / 2
}

internal fun computeVdDisplayBoundsPx(
    hostBounds: FloatingBoundsPx,
    startPaddingPx: Int,
    innerStartPx: Int = 0,
    innerTopPx: Int = 0,
    innerEndPx: Int = 0,
    innerBottomPx: Int = 0,
): FloatingBoundsPx? {
    val left = (hostBounds.left + startPaddingPx + innerStartPx).coerceAtMost(hostBounds.right)
    val top = (hostBounds.top + innerTopPx).coerceAtMost(hostBounds.bottom)
    val right = (hostBounds.right - innerEndPx).coerceAtLeast(left)
    val bottom = (hostBounds.bottom - innerBottomPx).coerceAtLeast(top)
    if (right <= left || bottom <= top) return null
    return FloatingBoundsPx(left, top, right, bottom)
}

internal fun computeVdDisplayBounds(
    hostBounds: Rect?,
    startPaddingPx: Int,
    innerStartPx: Int = 0,
    innerTopPx: Int = 0,
    innerEndPx: Int = 0,
    innerBottomPx: Int = 0,
): Rect? {
    hostBounds ?: return null
    val resolved = computeVdDisplayBoundsPx(
        hostBounds = FloatingBoundsPx(hostBounds.left, hostBounds.top, hostBounds.right, hostBounds.bottom),
        startPaddingPx = startPaddingPx,
        innerStartPx = innerStartPx,
        innerTopPx = innerTopPx,
        innerEndPx = innerEndPx,
        innerBottomPx = innerBottomPx,
    ) ?: return null
    return Rect(resolved.left, resolved.top, resolved.right, resolved.bottom)
}

internal data class SplitHandlePositions(
    val leftX: Int,
    val rightX: Int,
    val y: Int,
    val availableWidthPx: Float,
)

internal fun computeSingleSplitHandlePositionsPx(
    hostBounds: FloatingBoundsPx,
    insetPx: Int,
    handleWidthPx: Int,
    handleHeightPx: Int,
): SplitHandlePositions {
    val maxX = (hostBounds.right - handleWidthPx).coerceAtLeast(hostBounds.left)
    val leftX = (hostBounds.left + insetPx).coerceAtMost(maxX)
    val rightX = (hostBounds.right - insetPx - handleWidthPx).coerceIn(hostBounds.left, maxX)
    val y = hostBounds.centerY - handleHeightPx / 2
    return SplitHandlePositions(
        leftX = leftX,
        rightX = rightX,
        y = y,
        availableWidthPx = hostBounds.width.toFloat().coerceAtLeast(1f),
    )
}

internal fun computeSingleSplitHandlePositions(
    hostBounds: Rect,
    insetPx: Int,
    handleWidthPx: Int,
    handleHeightPx: Int,
): SplitHandlePositions = computeSingleSplitHandlePositionsPx(
    hostBounds = FloatingBoundsPx(hostBounds.left, hostBounds.top, hostBounds.right, hostBounds.bottom),
    insetPx = insetPx,
    handleWidthPx = handleWidthPx,
    handleHeightPx = handleHeightPx,
)

internal fun computeSplitHandlePositionsPx(
    hostBounds: FloatingBoundsPx,
    splitLeftRatio: Float,
    splitGapPx: Int,
    edgeGapPx: Int,
    handleWidthPx: Int,
    handleHeightPx: Int,
): SplitHandlePositions {
    val safeGapPx = splitGapPx.coerceAtLeast(0)
    val panesTotalWidth = (hostBounds.width - safeGapPx).coerceAtLeast(1)
    val leftPaneRightX = hostBounds.left + (panesTotalWidth * splitLeftRatio).roundToInt()
    val rightPaneLeftX = leftPaneRightX + safeGapPx
    val maxX = (hostBounds.right - handleWidthPx).coerceAtLeast(hostBounds.left)
    val leftX = (leftPaneRightX - edgeGapPx - handleWidthPx).coerceIn(hostBounds.left, maxX)
    val rightX = (rightPaneLeftX + edgeGapPx).coerceIn(hostBounds.left, maxX)
    val y = hostBounds.centerY - handleHeightPx / 2
    return SplitHandlePositions(
        leftX = leftX,
        rightX = rightX,
        y = y,
        availableWidthPx = panesTotalWidth.toFloat(),
    )
}

internal fun computeSplitHandlePositions(
    hostBounds: Rect,
    splitLeftRatio: Float,
    splitGapPx: Int,
    edgeGapPx: Int,
    handleWidthPx: Int,
    handleHeightPx: Int,
): SplitHandlePositions = computeSplitHandlePositionsPx(
    hostBounds = FloatingBoundsPx(hostBounds.left, hostBounds.top, hostBounds.right, hostBounds.bottom),
    splitLeftRatio = splitLeftRatio,
    splitGapPx = splitGapPx,
    edgeGapPx = edgeGapPx,
    handleWidthPx = handleWidthPx,
    handleHeightPx = handleHeightPx,
)

internal data class FloatingSingleHandlePositions(
    val leftWindowX: Int,
    val leftBarCenterInWindowPx: Float,
    val rightWindowX: Int,
    val rightBarCenterInWindowPx: Float,
    val y: Int,
    val availableWidthPx: Float,
)

internal fun computeFloatingSingleHandlePositionsPx(
    displayBounds: FloatingBoundsPx,
    screenLeftPx: Int,
    screenRightPx: Int,
    gapHalfPx: Int,
    handleWidthPx: Int,
    handleHeightPx: Int,
): FloatingSingleHandlePositions {
    val maxX = (screenRightPx - handleWidthPx).coerceAtLeast(screenLeftPx)
    val leftCenterX = displayBounds.left - gapHalfPx
    val leftWindowX = (leftCenterX - handleWidthPx / 2).coerceIn(screenLeftPx, maxX)
    val rightCenterX = displayBounds.right + gapHalfPx
    val rightWindowX = (rightCenterX - handleWidthPx / 2).coerceIn(screenLeftPx, maxX)
    val y = displayBounds.centerY - handleHeightPx / 2
    return FloatingSingleHandlePositions(
        leftWindowX = leftWindowX,
        leftBarCenterInWindowPx = (leftCenterX - leftWindowX).toFloat(),
        rightWindowX = rightWindowX,
        rightBarCenterInWindowPx = (rightCenterX - rightWindowX).toFloat(),
        y = y,
        availableWidthPx = displayBounds.width.toFloat().coerceAtLeast(1f),
    )
}

internal fun computeFloatingSingleHandlePositions(
    displayBounds: Rect,
    screenBounds: Rect,
    gapHalfPx: Int,
    handleWidthPx: Int,
    handleHeightPx: Int,
): FloatingSingleHandlePositions = computeFloatingSingleHandlePositionsPx(
    displayBounds = FloatingBoundsPx(
        displayBounds.left,
        displayBounds.top,
        displayBounds.right,
        displayBounds.bottom,
    ),
    screenLeftPx = screenBounds.left,
    screenRightPx = screenBounds.right,
    gapHalfPx = gapHalfPx,
    handleWidthPx = handleWidthPx,
    handleHeightPx = handleHeightPx,
)

internal data class FloatingCenterHandlePosition(
    val windowX: Int,
    val barCenterInWindowPx: Float,
    val y: Int,
    val availableWidthPx: Float,
)

internal fun computeFloatingCenterHandlePositionPx(
    displayBounds: FloatingBoundsPx,
    splitLeftRatio: Float,
    splitGapPx: Int,
    handleWidthPx: Int,
    handleHeightPx: Int,
): FloatingCenterHandlePosition {
    val safeGapPx = splitGapPx.coerceAtLeast(0)
    val panesTotalWidth = (displayBounds.width - safeGapPx).coerceAtLeast(1)
    val leftPaneRightX = displayBounds.left + (panesTotalWidth * splitLeftRatio).roundToInt()
    val gapCenterX = leftPaneRightX + safeGapPx / 2
    val maxX = (displayBounds.right - handleWidthPx).coerceAtLeast(displayBounds.left)
    val windowX = (gapCenterX - handleWidthPx / 2).coerceIn(displayBounds.left, maxX)
    val y = displayBounds.centerY - handleHeightPx / 2
    return FloatingCenterHandlePosition(
        windowX = windowX,
        barCenterInWindowPx = (gapCenterX - windowX).toFloat(),
        y = y,
        availableWidthPx = panesTotalWidth.toFloat(),
    )
}

internal fun computeFloatingCenterHandlePosition(
    displayBounds: Rect,
    splitLeftRatio: Float,
    splitGapPx: Int,
    handleWidthPx: Int,
    handleHeightPx: Int,
): FloatingCenterHandlePosition = computeFloatingCenterHandlePositionPx(
    displayBounds = FloatingBoundsPx(
        displayBounds.left,
        displayBounds.top,
        displayBounds.right,
        displayBounds.bottom,
    ),
    splitLeftRatio = splitLeftRatio,
    splitGapPx = splitGapPx,
    handleWidthPx = handleWidthPx,
    handleHeightPx = handleHeightPx,
)

/**
 * Draws a rectangular floating card with a soft top-and-right drop shadow strictly outside its bounds,
 * optional interior fill, and a crisp 1dp border wrapped outside [0..width, 0..height] so
 * SurfaceView.setZOrderOnTop(true) never obscures the frame and no black edge gap appears.
 */
internal fun Modifier.floatingCardDecoration(
    isDarkTheme: Boolean,
    cardBackgroundColor: Color = Color.Transparent,
    borderEnabled: Boolean = true,
): Modifier = drawBehind {
    if (size.width <= 0f || size.height <= 0f) return@drawBehind

    val borderPx = if (borderEnabled) FLOATING_CARD_BORDER_WIDTH.toPx() else 0f
    val halfBorder = borderPx / 2f
    val spreadPx = 6.dp.toPx()
    val shadowColor = if (isDarkTheme) Color.Black else Color(0xFF0F172A)
    val peakAlpha = if (isDarkTheme) 0.30f else 0.16f

    val outerLeft = -borderPx
    val outerTop = -borderPx
    val outerRight = size.width + borderPx
    val outerBottom = size.height + borderPx

    drawRect(
        brush = Brush.radialGradient(
            0.00f to shadowColor.copy(alpha = peakAlpha),
            0.28f to shadowColor.copy(alpha = peakAlpha * 0.56f),
            0.60f to shadowColor.copy(alpha = peakAlpha * 0.20f),
            1.00f to Color.Transparent,
            center = Offset(outerRight, outerTop),
            radius = spreadPx,
        ),
        topLeft = Offset(outerRight, outerTop - spreadPx),
        size = Size(spreadPx, spreadPx),
    )

    drawRect(
        brush = Brush.verticalGradient(
            0.00f to Color.Transparent,
            0.40f to shadowColor.copy(alpha = peakAlpha * 0.20f),
            0.72f to shadowColor.copy(alpha = peakAlpha * 0.56f),
            1.00f to shadowColor.copy(alpha = peakAlpha),
            startY = outerTop - spreadPx,
            endY = outerTop,
        ),
        topLeft = Offset(outerLeft, outerTop - spreadPx),
        size = Size(outerRight - outerLeft, spreadPx),
    )

    drawRect(
        brush = Brush.horizontalGradient(
            0.00f to shadowColor.copy(alpha = peakAlpha),
            0.28f to shadowColor.copy(alpha = peakAlpha * 0.56f),
            0.60f to shadowColor.copy(alpha = peakAlpha * 0.20f),
            1.00f to Color.Transparent,
            startX = outerRight,
            endX = outerRight + spreadPx,
        ),
        topLeft = Offset(outerRight, outerTop),
        size = Size(spreadPx, outerBottom - outerTop),
    )

    if (cardBackgroundColor.alpha > 0f) {
        drawRect(color = cardBackgroundColor)
    }

    if (borderEnabled && borderPx > 0f) {
        val borderColor = if (isDarkTheme) {
            Color.White.copy(alpha = 0.20f)
        } else {
            Color(0xFF0F172A).copy(alpha = 0.16f)
        }
        drawRect(
            color = borderColor,
            topLeft = Offset(-halfBorder, -halfBorder),
            size = Size(size.width + borderPx, size.height + borderPx),
            style = Stroke(width = borderPx),
        )
    }
}

/**
 * Draws a soft upward shadow (and crisp 1dp top rim) along the top edge of the bottom dock bar.
 */
internal fun Modifier.floatingDockTopShadow(
    enabled: Boolean,
    isDarkTheme: Boolean,
): Modifier {
    if (!enabled) return this
    return drawBehind {
        if (size.width <= 0f || size.height <= 0f) return@drawBehind
        val spreadPx = 8.dp.toPx()
        val shadowColor = if (isDarkTheme) Color.Black else Color(0xFF0F172A)
        val peakAlpha = if (isDarkTheme) 0.54f else 0.28f
        drawRect(
            brush = Brush.verticalGradient(
                0.00f to Color.Transparent,
                0.40f to shadowColor.copy(alpha = peakAlpha * 0.20f),
                0.72f to shadowColor.copy(alpha = peakAlpha * 0.56f),
                1.00f to shadowColor.copy(alpha = peakAlpha),
                startY = -spreadPx,
                endY = 0f,
            ),
            topLeft = Offset(0f, -spreadPx),
            size = Size(size.width, spreadPx),
        )
        val borderPx = FLOATING_CARD_BORDER_WIDTH.toPx()
        val borderColor = if (isDarkTheme) {
            Color.White.copy(alpha = 0.16f)
        } else {
            Color(0xFF0F172A).copy(alpha = 0.14f)
        }
        drawLine(
            color = borderColor,
            start = Offset(0f, -borderPx / 2f),
            end = Offset(size.width, -borderPx / 2f),
            strokeWidth = borderPx,
        )
    }
}

internal data class FrostedBackdropSlice(
    val srcOffset: IntOffset,
    val srcSize: IntSize,
)

internal fun computeBlurredBackdropSrcRect(
    bitmapWidth: Int,
    bitmapHeight: Int,
    panelLeftPx: Float,
    panelTopPx: Float,
    panelRightPx: Float,
    panelBottomPx: Float,
    screenLeftPx: Float,
    screenTopPx: Float,
    screenRightPx: Float,
    screenBottomPx: Float,
): FrostedBackdropSlice {
    val safeW = bitmapWidth.coerceAtLeast(1)
    val safeH = bitmapHeight.coerceAtLeast(1)
    val screenW = screenRightPx - screenLeftPx
    val screenH = screenBottomPx - screenTopPx
    if (screenW <= 1f || screenH <= 1f) {
        return FrostedBackdropSlice(IntOffset.Zero, IntSize(safeW, safeH))
    }
    val normLeft = ((panelLeftPx - screenLeftPx) / screenW).coerceIn(0f, 1f)
    val normTop = ((panelTopPx - screenTopPx) / screenH).coerceIn(0f, 1f)
    val normRight = ((panelRightPx - screenLeftPx) / screenW).coerceIn(normLeft, 1f)
    val normBottom = ((panelBottomPx - screenTopPx) / screenH).coerceIn(normTop, 1f)

    val srcX = (normLeft * safeW).toInt().coerceIn(0, safeW - 1)
    val srcY = (normTop * safeH).toInt().coerceIn(0, safeH - 1)
    val srcEndX = (normRight * safeW).roundToInt().coerceIn(srcX + 1, safeW)
    val srcEndY = (normBottom * safeH).roundToInt().coerceIn(srcY + 1, safeH)
    return FrostedBackdropSlice(
        srcOffset = IntOffset(srcX, srcY),
        srcSize = IntSize((srcEndX - srcX).coerceAtLeast(1), (srcEndY - srcY).coerceAtLeast(1)),
    )
}

internal fun DrawScope.drawFloatingFrostedGlassBackground(
    blurBitmap: ImageBitmap?,
    backdropAlpha: Float,
    baseColor: Color,
    isDarkTheme: Boolean,
    panelBounds: androidx.compose.ui.geometry.Rect?,
    screenBounds: androidx.compose.ui.geometry.Rect?,
    targetSurfaceAlpha: Float = FLOATING_GLASS_SURFACE_ALPHA,
) {
    if (size.width <= 0f || size.height <= 0f) return
    val clampedAlpha = backdropAlpha.coerceIn(0f, 1f)
    val clampedSurfaceAlpha = targetSurfaceAlpha.coerceIn(0.10f, 0.90f)
    if (clampedAlpha <= 0.005f) {
        drawRect(color = baseColor)
        return
    }
    val surfaceAlpha = 1f - (1f - clampedSurfaceAlpha) * clampedAlpha
    if (blurBitmap == null) {
        drawRect(color = baseColor.copy(alpha = surfaceAlpha))
        return
    }
    val slice = if (panelBounds != null && screenBounds != null) {
        computeBlurredBackdropSrcRect(
            bitmapWidth = blurBitmap.width,
            bitmapHeight = blurBitmap.height,
            panelLeftPx = panelBounds.left,
            panelTopPx = panelBounds.top,
            panelRightPx = panelBounds.right,
            panelBottomPx = panelBounds.bottom,
            screenLeftPx = screenBounds.left,
            screenTopPx = screenBounds.top,
            screenRightPx = screenBounds.right,
            screenBottomPx = screenBounds.bottom,
        )
    } else {
        FrostedBackdropSlice(IntOffset.Zero, IntSize(blurBitmap.width, blurBitmap.height))
    }
    if (clampedAlpha < 0.999f) {
        drawRect(color = baseColor)
    }
    drawImage(
        image = blurBitmap,
        srcOffset = slice.srcOffset,
        srcSize = slice.srcSize,
        dstOffset = IntOffset.Zero,
        dstSize = IntSize(size.width.roundToInt().coerceAtLeast(1), size.height.roundToInt().coerceAtLeast(1)),
        alpha = clampedAlpha,
        filterQuality = FilterQuality.High,
    )
    drawRect(color = baseColor.copy(alpha = surfaceAlpha))
    val frostScale = (clampedSurfaceAlpha / FLOATING_GLASS_SURFACE_ALPHA).coerceAtMost(1f)
    val frostAlpha = (if (isDarkTheme) 0.04f else 0.08f) * clampedAlpha * frostScale
    drawRect(color = Color.White.copy(alpha = frostAlpha))
}
