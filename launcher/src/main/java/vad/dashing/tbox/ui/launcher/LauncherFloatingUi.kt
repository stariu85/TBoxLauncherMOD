package vad.dashing.tbox.ui.launcher

import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.hypot
import kotlin.math.roundToInt

internal val FLOATING_CARD_OUTER_MARGIN = 12.dp
internal val FLOATING_CARD_GAP = 12.dp
internal val FLOATING_CARD_HALF_GAP = 6.dp
internal val FLOATING_CARD_BORDER_WIDTH = 1.dp
internal val FLOATING_CARD_CORNER_RADIUS = 16.dp
internal const val FLOATING_CARD_CORNER_RADIUS_DEFAULT = 16
internal const val FLOATING_CARD_CORNER_RADIUS_MIN = 4
internal const val FLOATING_CARD_CORNER_RADIUS_MAX = 30
internal val FLOATING_CARD_SHADOW_SPREAD = 12.dp
internal const val FLOATING_CARD_SHADOW_ALPHA_DARK = 0.15f
internal const val FLOATING_CARD_SHADOW_ALPHA_LIGHT = 0.08f
internal const val FLOATING_PANEL_TRANSPARENCY_DEFAULT = 50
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

internal data class FloatingOverlayTransparencyTokens(
    val floatingUiEnabled: Boolean = false,
    val menuBackdropAlpha: Float = 1f,
    val iconBackdropAlpha: Float = 1f,
    val buttonAlpha: Float = 1f,
)

/**
 * Resolves opacity tokens for floating overlays (App Drawer and ADAS Quick Settings):
 * - menu backdrop & icon tiles follow the general panel transparency (`rawPanelAlpha`);
 * - buttons use 40% of the general panel transparency (`transparency * 0.40`).
 */
internal fun resolveFloatingOverlayTransparencyTokens(
    floatingUiEnabled: Boolean,
    panelTransparencyPercent: Int,
): FloatingOverlayTransparencyTokens {
    if (!floatingUiEnabled) {
        return FloatingOverlayTransparencyTokens()
    }
    val rawPanelAlpha = resolveFloatingPanelSurfaceAlpha(panelTransparencyPercent)
    val buttonAlpha = (1f - (1f - rawPanelAlpha) * 0.40f).coerceIn(0.10f, 0.96f)
    return FloatingOverlayTransparencyTokens(
        floatingUiEnabled = true,
        menuBackdropAlpha = rawPanelAlpha,
        iconBackdropAlpha = rawPanelAlpha,
        buttonAlpha = buttonAlpha,
    )
}

internal fun resolveFloatingOverlayButtonColor(
    floatingUiEnabled: Boolean,
    panelTransparencyPercent: Int,
    baseColor: Color,
): Color? {
    if (!floatingUiEnabled) return null
    val tokens = resolveFloatingOverlayTransparencyTokens(
        floatingUiEnabled = true,
        panelTransparencyPercent = panelTransparencyPercent,
    )
    return baseColor.copy(alpha = tokens.buttonAlpha)
}

internal val LocalFloatingOverlayButtonColor = staticCompositionLocalOf<Color?> { null }

/**
 * Signed dp offset applied to inner panel, card, and button corner radii in modern UI.
 * Relative to [FLOATING_CARD_CORNER_RADIUS_DEFAULT]:
 * - increases at half the step (`(windowCornerRadiusDp - 16) / 2f`);
 * - decreases 1:1 (`windowCornerRadiusDp - 16`).
 * Returns `0f` when modern UI is disabled.
 */
internal fun resolveFloatingInnerCornerRadiusOffsetDp(
    floatingUiEnabled: Boolean,
    windowCornerRadiusDp: Int,
): Float {
    if (!floatingUiEnabled) return 0f
    val clampedWindowRadius = windowCornerRadiusDp.coerceIn(
        FLOATING_CARD_CORNER_RADIUS_MIN,
        FLOATING_CARD_CORNER_RADIUS_MAX,
    )
    val delta = clampedWindowRadius - FLOATING_CARD_CORNER_RADIUS_DEFAULT
    return if (delta >= 0) delta / 2f else delta.toFloat()
}

internal val LocalFloatingInnerCornerRadiusOffsetDp = staticCompositionLocalOf { 0f }

internal fun applyFloatingInnerCornerRadiusOffset(
    baseCornerRadiusDp: Dp,
    offsetDp: Float,
): Dp = if (offsetDp == 0f) {
    baseCornerRadiusDp
} else {
    (baseCornerRadiusDp.value + offsetDp).coerceAtLeast(0f).dp
}

internal data class CustomWidgetCornerRadii(
    val outer: Float,
    val block: Float,
    val compactBlock: Float,
)

/**
 * Derives custom widget block radii from the effective outer radius with the same inner-corner
 * scaling as ADAS panel buttons: block radii grow by half of the increase above 16dp and
 * shrink one-to-one below it, never going under zero.
 */
internal fun resolveCustomWidgetCornerRadii(outerCornerRadiusDp: Float): CustomWidgetCornerRadii {
    val offset = resolveFloatingInnerCornerRadiusOffsetDp(
        floatingUiEnabled = true,
        windowCornerRadiusDp = outerCornerRadiusDp.roundToInt(),
    )
    return CustomWidgetCornerRadii(
        outer = outerCornerRadiusDp.coerceAtLeast(0f),
        block = (12f + offset).coerceAtLeast(0f),
        compactBlock = (8f + offset).coerceAtLeast(0f),
    )
}

@Composable
internal fun rememberFloatingScaledCornerRadius(baseCornerRadiusDp: Dp): Dp =
    applyFloatingInnerCornerRadiusOffset(
        baseCornerRadiusDp = baseCornerRadiusDp,
        offsetDp = LocalFloatingInnerCornerRadiusOffsetDp.current,
    )

@Composable
internal fun rememberLeftPanelCardColor(): Color =
    LocalFloatingOverlayButtonColor.current ?: LauncherColors.LeftPanelCard

internal fun resolveRightPanelTopWidgetBgColor(
    floatingUiEnabled: Boolean,
    isDarkTheme: Boolean,
    surfaceAlpha: Float,
): Color {
    val resolvedAlpha = if (floatingUiEnabled) {
        surfaceAlpha.coerceIn(
            FLOATING_PANEL_TRANSPARENCY_MIN.let { (100 - FLOATING_PANEL_TRANSPARENCY_MAX) / 100f },
            (100 - FLOATING_PANEL_TRANSPARENCY_MIN) / 100f,
        )
    } else {
        if (isDarkTheme) 0.40f else 0.75f
    }
    val baseColor = if (isDarkTheme) LauncherColors.CardDarkElevated else Color.White
    return baseColor.copy(alpha = resolvedAlpha)
}

internal fun resolveRightPanelTopWidgetButtonBgColor(
    floatingUiEnabled: Boolean,
    isDarkTheme: Boolean,
    surfaceAlpha: Float,
): Color {
    val resolvedAlpha = if (floatingUiEnabled) {
        (surfaceAlpha.coerceIn(0.10f, 0.90f) * 1.12f).coerceIn(0.10f, 0.95f)
    } else {
        if (isDarkTheme) 0.70f else 0.90f
    }
    val baseColor = if (isDarkTheme) LauncherColors.CardDarkElevated else Color.White
    return baseColor.copy(alpha = resolvedAlpha)
}

internal fun resolveRightPanelTopWidgetBorderEnabled(
    floatingUiEnabled: Boolean,
    cardBorderEnabled: Boolean,
): Boolean = !floatingUiEnabled || cardBorderEnabled

internal enum class FloatingCornerRoundingMode {
    NONE,
    OVERLAY_MASK,
    GLES_SHADER,
}

internal fun resolveFloatingCornerRoundingMode(
    floatingUiEnabled: Boolean,
    overlayMaskEnabled: Boolean,
    glesShaderEnabled: Boolean,
): FloatingCornerRoundingMode = when {
    !floatingUiEnabled -> FloatingCornerRoundingMode.NONE
    glesShaderEnabled -> FloatingCornerRoundingMode.GLES_SHADER
    overlayMaskEnabled -> FloatingCornerRoundingMode.OVERLAY_MASK
    else -> FloatingCornerRoundingMode.NONE
}

internal fun normalizeFloatingCardCornerRadius(radiusDp: Int): Int =
    radiusDp.coerceIn(FLOATING_CARD_CORNER_RADIUS_MIN, FLOATING_CARD_CORNER_RADIUS_MAX)

internal fun resolveFloatingCornerRadiusDp(
    roundingMode: FloatingCornerRoundingMode,
    cornerRadiusDp: Int = FLOATING_CARD_CORNER_RADIUS_DEFAULT,
): Dp = if (roundingMode == FloatingCornerRoundingMode.NONE) {
    0.dp
} else {
    normalizeFloatingCardCornerRadius(cornerRadiusDp).dp
}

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

private const val FLOATING_SHADOW_CENTER_STRIP_PX = 4
private const val FLOATING_SHADOW_CACHE_MAX_ENTRIES = 16

private data class FloatingShadowAtlasKey(
    val outerRadiusPx: Int,
    val spreadPx: Int,
    val isDarkTheme: Boolean,
)

private data class FloatingShadowAtlas(
    val bitmap: ImageBitmap,
    val outerRadiusPx: Int,
    val spreadPx: Int,
    val cornerSizePx: Int,
    val centerStripPx: Int,
) {
    val atlasSizePx: Int get() = cornerSizePx * 2 + centerStripPx
}

private val floatingShadowAtlasCache =
    object : LinkedHashMap<FloatingShadowAtlasKey, FloatingShadowAtlas>(
        FLOATING_SHADOW_CACHE_MAX_ENTRIES + 1,
        0.75f,
        true,
    ) {
        override fun removeEldestEntry(
            eldest: MutableMap.MutableEntry<FloatingShadowAtlasKey, FloatingShadowAtlas>?,
        ): Boolean = size > FLOATING_SHADOW_CACHE_MAX_ENTRIES
    }

internal fun evaluateFloatingShadowFalloff(normalizedDistance: Float): Float {
    val t = normalizedDistance.coerceIn(0f, 1f)
    return when {
        t <= 0.28f -> 1f + (0.56f - 1f) * (t / 0.28f)
        t <= 0.60f -> 0.56f + (0.20f - 0.56f) * ((t - 0.28f) / (0.60f - 0.28f))
        else -> 0.20f * (1f - (t - 0.60f) / (1f - 0.60f))
    }
}

internal fun buildFloatingShadowAtlasPixels(
    outerRadiusPx: Int,
    spreadPx: Int,
    isDarkTheme: Boolean,
    centerStripPx: Int = FLOATING_SHADOW_CENTER_STRIP_PX,
): IntArray {
    val r = outerRadiusPx.coerceAtLeast(0)
    val s = spreadPx.coerceAtLeast(1)
    val cornerSize = r + s
    val atlasSize = cornerSize * 2 + centerStripPx
    val pixels = IntArray(atlasSize * atlasSize)

    val peakAlpha = if (isDarkTheme) {
        FLOATING_CARD_SHADOW_ALPHA_DARK
    } else {
        FLOATING_CARD_SHADOW_ALPHA_LIGHT
    }
    val rgb = if (isDarkTheme) 0x000000 else 0x0F172A

    val innerLeft = cornerSize.toFloat()
    val innerTop = cornerSize.toFloat()
    val innerRight = (cornerSize + centerStripPx).toFloat()
    val innerBottom = (cornerSize + centerStripPx).toFloat()
    val rFloat = r.toFloat()
    val sFloat = s.toFloat()

    for (py in 0 until atlasSize) {
        val y = py + 0.5f
        val dy = when {
            y < innerTop -> innerTop - y
            y > innerBottom -> y - innerBottom
            else -> 0f
        }
        val rowOffset = py * atlasSize
        for (px in 0 until atlasSize) {
            val x = px + 0.5f
            val dx = when {
                x < innerLeft -> innerLeft - x
                x > innerRight -> x - innerRight
                else -> 0f
            }
            val dist = hypot(dx, dy) - rFloat
            if (dist <= 0f || dist >= sFloat) continue
            val alpha = (evaluateFloatingShadowFalloff(dist / sFloat) * peakAlpha * 255f)
                .roundToInt()
                .coerceIn(0, 255)
            if (alpha > 0) {
                pixels[rowOffset + px] = (alpha shl 24) or rgb
            }
        }
    }
    return pixels
}

private fun getOrCreateFloatingShadowAtlas(
    outerRadiusPx: Int,
    spreadPx: Int,
    isDarkTheme: Boolean,
): FloatingShadowAtlas {
    val r = outerRadiusPx.coerceAtLeast(0)
    val s = spreadPx.coerceAtLeast(1)
    val key = FloatingShadowAtlasKey(outerRadiusPx = r, spreadPx = s, isDarkTheme = isDarkTheme)
    synchronized(floatingShadowAtlasCache) {
        floatingShadowAtlasCache[key]?.let { return it }
    }
    val cornerSize = r + s
    val atlasSize = cornerSize * 2 + FLOATING_SHADOW_CENTER_STRIP_PX
    val pixels = buildFloatingShadowAtlasPixels(
        outerRadiusPx = r,
        spreadPx = s,
        isDarkTheme = isDarkTheme,
        centerStripPx = FLOATING_SHADOW_CENTER_STRIP_PX,
    )
    val bitmap = Bitmap.createBitmap(pixels, atlasSize, atlasSize, Bitmap.Config.ARGB_8888)
        .asImageBitmap()
    val created = FloatingShadowAtlas(
        bitmap = bitmap,
        outerRadiusPx = r,
        spreadPx = s,
        cornerSizePx = cornerSize,
        centerStripPx = FLOATING_SHADOW_CENTER_STRIP_PX,
    )
    synchronized(floatingShadowAtlasCache) {
        floatingShadowAtlasCache[key] = created
    }
    return created
}

private fun DrawScope.drawFloatingCardShadow9Slice(
    outerLeft: Float,
    outerTop: Float,
    outerRight: Float,
    outerBottom: Float,
    outerRadiusPx: Float,
    spreadPx: Float,
    isDarkTheme: Boolean,
) {
    val leftPx = outerLeft.roundToInt()
    val topPx = outerTop.roundToInt()
    val rightPx = outerRight.roundToInt()
    val bottomPx = outerBottom.roundToInt()
    val outerW = (rightPx - leftPx).coerceAtLeast(0)
    val outerH = (bottomPx - topPx).coerceAtLeast(0)
    if (outerW <= 0 || outerH <= 0) return

    val r = outerRadiusPx.roundToInt().coerceIn(0, minOf(outerW, outerH) / 2)
    val s = spreadPx.roundToInt().coerceAtLeast(1)
    val atlas = getOrCreateFloatingShadowAtlas(
        outerRadiusPx = r,
        spreadPx = s,
        isDarkTheme = isDarkTheme,
    )
    val bmp = atlas.bitmap
    val cornerSize = atlas.cornerSizePx
    val atlasSize = atlas.atlasSizePx
    val rightSrcStart = cornerSize + atlas.centerStripPx
    val stripSrcOffset = cornerSize + 1
    val stripSrcLen = (atlas.centerStripPx - 2).coerceAtLeast(1)
    val straightW = (outerW - 2 * r).coerceAtLeast(0)
    val straightH = (outerH - 2 * r).coerceAtLeast(0)
    val cornerIntSize = IntSize(cornerSize, cornerSize)

    // Top-left corner
    drawImage(
        image = bmp,
        srcOffset = IntOffset(0, 0),
        srcSize = cornerIntSize,
        dstOffset = IntOffset(leftPx - s, topPx - s),
        dstSize = cornerIntSize,
        filterQuality = FilterQuality.Low,
    )
    // Top edge
    if (straightW > 0) {
        drawImage(
            image = bmp,
            srcOffset = IntOffset(stripSrcOffset, 0),
            srcSize = IntSize(stripSrcLen, s),
            dstOffset = IntOffset(leftPx + r, topPx - s),
            dstSize = IntSize(straightW, s),
            filterQuality = FilterQuality.Low,
        )
    }
    // Top-right corner
    drawImage(
        image = bmp,
        srcOffset = IntOffset(rightSrcStart, 0),
        srcSize = cornerIntSize,
        dstOffset = IntOffset(rightPx - r, topPx - s),
        dstSize = cornerIntSize,
        filterQuality = FilterQuality.Low,
    )
    // Right edge
    if (straightH > 0) {
        drawImage(
            image = bmp,
            srcOffset = IntOffset(atlasSize - s, stripSrcOffset),
            srcSize = IntSize(s, stripSrcLen),
            dstOffset = IntOffset(rightPx, topPx + r),
            dstSize = IntSize(s, straightH),
            filterQuality = FilterQuality.Low,
        )
    }
    // Bottom-right corner
    drawImage(
        image = bmp,
        srcOffset = IntOffset(rightSrcStart, rightSrcStart),
        srcSize = cornerIntSize,
        dstOffset = IntOffset(rightPx - r, bottomPx - r),
        dstSize = cornerIntSize,
        filterQuality = FilterQuality.Low,
    )
    // Bottom edge
    if (straightW > 0) {
        drawImage(
            image = bmp,
            srcOffset = IntOffset(stripSrcOffset, atlasSize - s),
            srcSize = IntSize(stripSrcLen, s),
            dstOffset = IntOffset(leftPx + r, bottomPx),
            dstSize = IntSize(straightW, s),
            filterQuality = FilterQuality.Low,
        )
    }
    // Bottom-left corner
    drawImage(
        image = bmp,
        srcOffset = IntOffset(0, rightSrcStart),
        srcSize = cornerIntSize,
        dstOffset = IntOffset(leftPx - s, bottomPx - r),
        dstSize = cornerIntSize,
        filterQuality = FilterQuality.Low,
    )
    // Left edge
    if (straightH > 0) {
        drawImage(
            image = bmp,
            srcOffset = IntOffset(0, stripSrcOffset),
            srcSize = IntSize(s, stripSrcLen),
            dstOffset = IntOffset(leftPx - s, topPx + r),
            dstSize = IntSize(s, straightH),
            filterQuality = FilterQuality.Low,
        )
    }
}

/**
 * Draws a floating card (rectangular or rounded) with a soft drop shadow on all 4 sides strictly
 * outside its bounds, optional interior fill, and a crisp 1dp border wrapped outside
 * `[0..width, 0..height]` so SurfaceView.setZOrderOnTop(true) never obscures the frame.
 *
 * Uses a pre-rendered 9-slice [ImageBitmap] shadow atlas instead of per-card `ClipOp.Difference`
 * paths and gradient shaders, avoiding expensive stencil passes on Android 9 (API 28) GPUs.
 */
internal fun Modifier.floatingCardDecoration(
    isDarkTheme: Boolean,
    cardBackgroundColor: Color = Color.Transparent,
    borderEnabled: Boolean = true,
    cornerRadius: Dp = 0.dp,
): Modifier = drawBehind {
    if (size.width <= 0f || size.height <= 0f) return@drawBehind

    val borderPx = if (borderEnabled) FLOATING_CARD_BORDER_WIDTH.toPx() else 0f
    val halfBorder = borderPx / 2f
    val spreadPx = FLOATING_CARD_SHADOW_SPREAD.toPx()
    val cardRadiusPx = cornerRadius.toPx().coerceIn(0f, minOf(size.width, size.height) / 2f)

    val outerLeft = -borderPx
    val outerTop = -borderPx
    val outerRight = size.width + borderPx
    val outerBottom = size.height + borderPx
    val outerRadiusPx = if (cardRadiusPx <= 0.5f) {
        0f
    } else {
        (cardRadiusPx + borderPx).coerceAtMost(
            minOf(outerRight - outerLeft, outerBottom - outerTop) / 2f,
        )
    }

    drawFloatingCardShadow9Slice(
        outerLeft = outerLeft,
        outerTop = outerTop,
        outerRight = outerRight,
        outerBottom = outerBottom,
        outerRadiusPx = outerRadiusPx,
        spreadPx = spreadPx,
        isDarkTheme = isDarkTheme,
    )

    if (cardRadiusPx <= 0.5f) {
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
    } else {
        if (cardBackgroundColor.alpha > 0f) {
            drawRoundRect(
                color = cardBackgroundColor,
                cornerRadius = CornerRadius(cardRadiusPx, cardRadiusPx),
            )
        }

        if (borderEnabled && borderPx > 0f) {
            val borderColor = if (isDarkTheme) {
                Color.White.copy(alpha = 0.20f)
            } else {
                Color(0xFF0F172A).copy(alpha = 0.16f)
            }
            val borderRadius = cardRadiusPx + halfBorder
            drawRoundRect(
                color = borderColor,
                topLeft = Offset(-halfBorder, -halfBorder),
                size = Size(size.width + borderPx, size.height + borderPx),
                cornerRadius = CornerRadius(borderRadius, borderRadius),
                style = Stroke(width = borderPx),
            )
        }
    }
}

/**
 * Draws a soft downward shadow (and optional 1dp bottom rim) along the bottom edge of the top status bar.
 */
internal fun Modifier.floatingStatusBarBottomShadow(
    enabled: Boolean,
    isDarkTheme: Boolean,
    borderEnabled: Boolean = false,
): Modifier {
    if (!enabled) return this
    return drawWithCache {
        val spreadPx = FLOATING_CARD_SHADOW_SPREAD.toPx()
        val shadowColor = if (isDarkTheme) Color.Black else Color(0xFF0F172A)
        val peakAlpha = if (isDarkTheme) {
            FLOATING_CARD_SHADOW_ALPHA_DARK
        } else {
            FLOATING_CARD_SHADOW_ALPHA_LIGHT
        }
        val borderPx = if (borderEnabled) FLOATING_CARD_BORDER_WIDTH.toPx() else 0f
        val shadowStartY = size.height + borderPx
        val shadowBrush = Brush.verticalGradient(
            0.00f to shadowColor.copy(alpha = peakAlpha),
            0.28f to shadowColor.copy(alpha = peakAlpha * 0.56f),
            0.60f to shadowColor.copy(alpha = peakAlpha * 0.20f),
            1.00f to Color.Transparent,
            startY = shadowStartY,
            endY = shadowStartY + spreadPx,
        )
        val borderColor = if (isDarkTheme) {
            Color.White.copy(alpha = 0.20f)
        } else {
            Color(0xFF0F172A).copy(alpha = 0.16f)
        }
        onDrawBehind {
            if (size.width <= 0f || size.height <= 0f) return@onDrawBehind
            drawRect(
                brush = shadowBrush,
                topLeft = Offset(0f, shadowStartY),
                size = Size(size.width, spreadPx),
            )
            if (borderEnabled && borderPx > 0f) {
                drawLine(
                    color = borderColor,
                    start = Offset(0f, size.height + borderPx / 2f),
                    end = Offset(size.width, size.height + borderPx / 2f),
                    strokeWidth = borderPx,
                )
            }
        }
    }
}

/**
 * Draws a soft upward shadow (and optional 1dp top rim) along the top edge of the bottom dock bar.
 */
internal fun Modifier.floatingDockTopShadow(
    enabled: Boolean,
    isDarkTheme: Boolean,
    borderEnabled: Boolean = false,
): Modifier {
    if (!enabled) return this
    return drawWithCache {
        val spreadPx = FLOATING_CARD_SHADOW_SPREAD.toPx()
        val shadowColor = if (isDarkTheme) Color.Black else Color(0xFF0F172A)
        val peakAlpha = if (isDarkTheme) {
            FLOATING_CARD_SHADOW_ALPHA_DARK
        } else {
            FLOATING_CARD_SHADOW_ALPHA_LIGHT
        }
        val borderPx = if (borderEnabled) FLOATING_CARD_BORDER_WIDTH.toPx() else 0f
        val shadowEndY = -borderPx
        val shadowBrush = Brush.verticalGradient(
            0.00f to Color.Transparent,
            0.40f to shadowColor.copy(alpha = peakAlpha * 0.20f),
            0.72f to shadowColor.copy(alpha = peakAlpha * 0.56f),
            1.00f to shadowColor.copy(alpha = peakAlpha),
            startY = shadowEndY - spreadPx,
            endY = shadowEndY,
        )
        val borderColor = if (isDarkTheme) {
            Color.White.copy(alpha = 0.20f)
        } else {
            Color(0xFF0F172A).copy(alpha = 0.16f)
        }
        onDrawBehind {
            if (size.width <= 0f || size.height <= 0f) return@onDrawBehind
            drawRect(
                brush = shadowBrush,
                topLeft = Offset(0f, shadowEndY - spreadPx),
                size = Size(size.width, spreadPx),
            )
            if (borderEnabled && borderPx > 0f) {
                drawLine(
                    color = borderColor,
                    start = Offset(0f, -borderPx / 2f),
                    end = Offset(size.width, -borderPx / 2f),
                    strokeWidth = borderPx,
                )
            }
        }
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

private const val PRE_TINTED_FROSTED_CACHE_MAX_ENTRIES = 12
private const val PRE_TINTED_FROSTED_RING_SIZE = 3

private class PreTintedBitmapSlot(
    val bitmap: Bitmap,
    val imageBitmap: ImageBitmap,
)

private class PreTintedFrostedEntry(
    val width: Int,
    val height: Int,
    val tintOverlayArgb: Int,
    var lastAccessSeq: Long = 0L,
    var lastBlurBitmap: ImageBitmap? = null,
    var lastSrcGenerationId: Int = Int.MIN_VALUE,
    var activeRingIndex: Int = -1,
    val ring: Array<PreTintedBitmapSlot?> = arrayOfNulls(PRE_TINTED_FROSTED_RING_SIZE),
)

private val preTintedFrostedLock = Any()
private val preTintedFrostedEntries = ArrayList<PreTintedFrostedEntry>(PRE_TINTED_FROSTED_CACHE_MAX_ENTRIES)
private var preTintedFrostedAccessSeq = 0L
private var preTintedSrcScratch = IntArray(0)
private var preTintedOutScratch = IntArray(0)

/**
 * Composites [tintOverlayArgb] over opaque [srcPixels] using standard SRC_OVER blending,
 * writing fully opaque (`0xFFRRGGBB`) pixels into [outPixels] so the resulting bitmap can be drawn
 * in a single non-blended GPU pass without allocating intermediate buffers.
 */
internal fun computePreTintedFrostedPixelsInto(
    srcPixels: IntArray,
    pixelCount: Int,
    tintOverlayArgb: Int,
    outPixels: IntArray,
) {
    val count = pixelCount.coerceAtMost(minOf(srcPixels.size, outPixels.size))
    if (count <= 0) return
    val ta = (tintOverlayArgb ushr 24) and 0xFF
    if (ta <= 0) {
        for (i in 0 until count) {
            outPixels[i] = (0xFF shl 24) or (srcPixels[i] and 0x00FFFFFF)
        }
        return
    }
    if (ta >= 255) {
        val opaqueTint = (0xFF shl 24) or (tintOverlayArgb and 0x00FFFFFF)
        outPixels.fill(opaqueTint, 0, count)
        return
    }
    val tr = (tintOverlayArgb ushr 16) and 0xFF
    val tg = (tintOverlayArgb ushr 8) and 0xFF
    val tb = tintOverlayArgb and 0xFF
    val invTa = 255 - ta
    val trMul = tr * ta
    val tgMul = tg * ta
    val tbMul = tb * ta
    for (i in 0 until count) {
        val p = srcPixels[i]
        val sr = (p ushr 16) and 0xFF
        val sg = (p ushr 8) and 0xFF
        val sb = p and 0xFF
        val outR = (trMul + sr * invTa + 127) / 255
        val outG = (tgMul + sg * invTa + 127) / 255
        val outB = (tbMul + sb * invTa + 127) / 255
        outPixels[i] = (0xFF shl 24) or (outR shl 16) or (outG shl 8) or outB
    }
}

/**
 * Composites [tintOverlayArgb] over opaque [srcPixels] using standard SRC_OVER blending,
 * returning fully opaque (`0xFFRRGGBB`) pixels so the resulting bitmap can be drawn in a single
 * non-blended GPU pass.
 */
internal fun computePreTintedFrostedPixels(
    srcPixels: IntArray,
    tintOverlayArgb: Int,
): IntArray {
    val out = IntArray(srcPixels.size)
    computePreTintedFrostedPixelsInto(srcPixels, srcPixels.size, tintOverlayArgb, out)
    return out
}

/**
 * Returns a cached opaque [ImageBitmap] with [tintOverlayArgb] pre-baked into [blurBitmap].
 *
 * Keyed by `(width, height, tintOverlayArgb)` with `(blurBitmap, generationId)` freshness tracking
 * and a 3-slot reusable [Bitmap] ring per entry so static wallpapers (`96x54`) hit permanently in
 * O(1) while live video wallpapers (`48x32`) refresh with zero per-frame [Bitmap] or [IntArray]
 * allocations on the UI thread.
 */
private fun getOrCreatePreTintedFrostedBackdrop(
    blurBitmap: ImageBitmap,
    tintOverlayArgb: Int,
): ImageBitmap? {
    val src = runCatching { blurBitmap.asAndroidBitmap() }.getOrNull() ?: return null
    if (src.isRecycled || src.width <= 0 || src.height <= 0) return null
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && src.config == Bitmap.Config.HARDWARE) {
        return null
    }
    val w = src.width
    val h = src.height
    val pixelCount = w * h
    val srcGenerationId = src.generationId

    return synchronized(preTintedFrostedLock) {
        var entry: PreTintedFrostedEntry? = null
        var lruIdx = 0
        var lruSeq = Long.MAX_VALUE
        for (i in 0 until preTintedFrostedEntries.size) {
            val candidate = preTintedFrostedEntries[i]
            if (candidate.width == w &&
                candidate.height == h &&
                candidate.tintOverlayArgb == tintOverlayArgb
            ) {
                entry = candidate
                break
            }
            if (candidate.lastAccessSeq < lruSeq) {
                lruSeq = candidate.lastAccessSeq
                lruIdx = i
            }
        }
        preTintedFrostedAccessSeq += 1L
        if (entry != null) {
            entry.lastAccessSeq = preTintedFrostedAccessSeq
            val currentSlotIdx = entry.activeRingIndex
            if (entry.lastBlurBitmap === blurBitmap &&
                entry.lastSrcGenerationId == srcGenerationId &&
                currentSlotIdx >= 0
            ) {
                val cachedSlot = entry.ring[currentSlotIdx]
                if (cachedSlot != null && !cachedSlot.bitmap.isRecycled) {
                    return@synchronized cachedSlot.imageBitmap
                }
            }
        } else {
            val created = PreTintedFrostedEntry(
                width = w,
                height = h,
                tintOverlayArgb = tintOverlayArgb,
                lastAccessSeq = preTintedFrostedAccessSeq,
            )
            if (preTintedFrostedEntries.size >= PRE_TINTED_FROSTED_CACHE_MAX_ENTRIES) {
                preTintedFrostedEntries[lruIdx] = created
            } else {
                preTintedFrostedEntries.add(created)
            }
            entry = created
        }

        if (preTintedSrcScratch.size < pixelCount) {
            preTintedSrcScratch = IntArray(pixelCount)
        }
        if (preTintedOutScratch.size < pixelCount) {
            preTintedOutScratch = IntArray(pixelCount)
        }
        val ok = runCatching {
            src.getPixels(preTintedSrcScratch, 0, w, 0, 0, w, h)
        }.isSuccess
        if (!ok) return@synchronized null

        computePreTintedFrostedPixelsInto(
            srcPixels = preTintedSrcScratch,
            pixelCount = pixelCount,
            tintOverlayArgb = tintOverlayArgb,
            outPixels = preTintedOutScratch,
        )

        val nextSlotIdx = (entry.activeRingIndex + 1) % PRE_TINTED_FROSTED_RING_SIZE
        val existingSlot = entry.ring[nextSlotIdx]
        val slot = if (existingSlot != null && !existingSlot.bitmap.isRecycled) {
            existingSlot.bitmap.setPixels(preTintedOutScratch, 0, w, 0, 0, w, h)
            existingSlot
        } else {
            val outBitmap = runCatching {
                Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
                    setHasAlpha(false)
                    setPixels(preTintedOutScratch, 0, w, 0, 0, w, h)
                }
            }.getOrNull() ?: return@synchronized null
            PreTintedBitmapSlot(
                bitmap = outBitmap,
                imageBitmap = outBitmap.asImageBitmap(),
            ).also {
                entry.ring[nextSlotIdx] = it
            }
        }
        entry.activeRingIndex = nextSlotIdx
        entry.lastBlurBitmap = blurBitmap
        entry.lastSrcGenerationId = srcGenerationId
        slot.imageBitmap
    }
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
    val frostScale = (clampedSurfaceAlpha / FLOATING_GLASS_SURFACE_ALPHA).coerceAtMost(1f)
    val frostAlpha = (if (isDarkTheme) 0.04f else 0.08f) * clampedAlpha * frostScale
    val tintOverlay = Color.White.copy(alpha = frostAlpha)
        .compositeOver(baseColor.copy(alpha = surfaceAlpha))
    val dstSize = IntSize(
        size.width.roundToInt().coerceAtLeast(1),
        size.height.roundToInt().coerceAtLeast(1),
    )
    if (clampedAlpha >= 0.999f) {
        val preTinted = getOrCreatePreTintedFrostedBackdrop(
            blurBitmap = blurBitmap,
            tintOverlayArgb = tintOverlay.toArgb(),
        )
        if (preTinted != null) {
            drawImage(
                image = preTinted,
                srcOffset = slice.srcOffset,
                srcSize = slice.srcSize,
                dstOffset = IntOffset.Zero,
                dstSize = dstSize,
                alpha = 1f,
                filterQuality = FilterQuality.Low,
            )
            return
        }
    } else {
        drawRect(color = baseColor)
    }
    drawImage(
        image = blurBitmap,
        srcOffset = slice.srcOffset,
        srcSize = slice.srcSize,
        dstOffset = IntOffset.Zero,
        dstSize = dstSize,
        alpha = clampedAlpha,
        filterQuality = FilterQuality.Low,
    )
    drawRect(color = tintOverlay)
}

internal fun Modifier.floatingDesktopCardSurface(
    floatingUiEnabled: Boolean,
    isDarkTheme: Boolean,
    ambilightState: LauncherAmbilightUiState,
    cardBoundsProvider: () -> androidx.compose.ui.geometry.Rect?,
    cornerRadius: Dp,
    borderEnabled: Boolean,
    classicBackgroundColor: Color,
    classicBorderColor: Color,
): Modifier {
    val shape = RoundedCornerShape(cornerRadius)
    return if (floatingUiEnabled) {
        val baseColor = if (isDarkTheme) LauncherColors.CardDarkElevated else Color.White
        this
            .floatingCardDecoration(
                isDarkTheme = isDarkTheme,
                cardBackgroundColor = Color.Transparent,
                borderEnabled = borderEnabled,
                cornerRadius = cornerRadius,
            )
            .clip(shape)
            .drawBehind {
                ambilightState.observeBlurRevisionForDraw()
                drawFloatingFrostedGlassBackground(
                    blurBitmap = ambilightState.fullScreenBlurBitmapState.value,
                    backdropAlpha = ambilightState.floatingBackdropAlphaState.floatValue,
                    baseColor = baseColor,
                    isDarkTheme = isDarkTheme,
                    panelBounds = cardBoundsProvider(),
                    screenBounds = ambilightState.screenBoundsState.value,
                    targetSurfaceAlpha = ambilightState.floatingSurfaceAlphaState.floatValue,
                )
            }
    } else {
        this
            .clip(shape)
            .background(classicBackgroundColor)
            .border(width = 1.dp, color = classicBorderColor, shape = shape)
    }
}
