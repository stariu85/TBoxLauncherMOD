package vad.dashing.tbox.ui.launcher

import android.content.Context
import android.os.SystemClock
import androidx.compose.animation.core.LinearEasing
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flow
import vad.dashing.tbox.CanDataRepository
import vad.dashing.tbox.CanDataViewModel
import vad.dashing.tbox.R
import vad.dashing.tbox.TboxRepository
import vad.dashing.tbox.mbcan.UniversalCanRepository
import vad.dashing.tbox.resolveDriveModeDisplayLabel
import vad.dashing.tbox.tbm.TbmRepositoryProvider
import vad.dashing.tbox.ui.theme.tboxCaption
import vad.dashing.tbox.valueToString
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

internal enum class CustomWidgetRenderSurface {
    DESKTOP,
    TOP_SHADE,
    PREVIEW,
}

internal const val CUSTOM_WIDGET_HIGH_FREQ_CAN_INTERVAL_MS = 1_000L

private val THROTTLE_UNSET = Any()

/**
 * Computes how long a phase-locked 1 FPS (or custom [intervalMs]) collector should wait
 * before publishing a new value.
 *
 * - First emit (`lastEmitMs == Long.MIN_VALUE`) or after `>= intervalMs` quiet time: returns `0L`
 *   so idle widgets react immediately.
 * - During continuous bursts, aligns subsequent ticks to shared [intervalMs] boundaries
 *   (`..., 1000, 2000, 3000, ...`) so multiple high-frequency CAN blocks on the same desktop
 *   widget (speed, RPM, steer angle, brake force, instant fuel) coalesce into a single 1 FPS
 *   Compose frame instead of staggering across the second.
 */
internal fun computePhaseLockedThrottleDelayMs(
    nowMs: Long,
    lastEmitMs: Long,
    intervalMs: Long,
): Long {
    if (intervalMs <= 0L || lastEmitMs == Long.MIN_VALUE) return 0L
    val elapsed = nowMs - lastEmitMs
    if (elapsed >= intervalMs) return 0L
    val nextBoundary = ((nowMs / intervalMs) + 1L) * intervalMs
    val alignedTarget = if (nextBoundary - lastEmitMs < intervalMs / 2L) {
        nextBoundary + intervalMs
    } else {
        nextBoundary
    }
    return (alignedTarget - nowMs).coerceAtLeast(1L)
}

internal fun <T> StateFlow<T>.throttlePhaseLockedLatest(
    intervalMs: Long = CUSTOM_WIDGET_HIGH_FREQ_CAN_INTERVAL_MS,
    nowMs: () -> Long = { SystemClock.elapsedRealtime() },
    delayFn: suspend (Long) -> Unit = ::delay,
): Flow<T> {
    if (intervalMs <= 0L) return this
    return flow {
        var lastEmitMs = Long.MIN_VALUE
        var lastEmitted: Any? = THROTTLE_UNSET
        this@throttlePhaseLockedLatest.collect { received ->
            if (lastEmitted !== THROTTLE_UNSET &&
                received == lastEmitted &&
                this@throttlePhaseLockedLatest.value == lastEmitted
            ) {
                return@collect
            }
            val waitMs = computePhaseLockedThrottleDelayMs(
                nowMs = nowMs(),
                lastEmitMs = lastEmitMs,
                intervalMs = intervalMs,
            )
            if (waitMs > 0L) {
                delayFn(waitMs)
            }
            val latest = this@throttlePhaseLockedLatest.value
            if (lastEmitted === THROTTLE_UNSET || latest != lastEmitted) {
                lastEmitted = latest
                lastEmitMs = nowMs()
                emit(latest)
            }
        }
    }
}

@Suppress("StateFlowValueCalledInComposition")
@Composable
internal fun <T> StateFlow<T>.collectAsStateThrottled1FpsWithLifecycle(): State<T> {
    val throttledFlow = remember(this) {
        throttlePhaseLockedLatest(intervalMs = CUSTOM_WIDGET_HIGH_FREQ_CAN_INTERVAL_MS)
    }
    return throttledFlow.collectAsStateWithLifecycle(initialValue = value)
}

/**
 * Isolated composable host for the built-in [CustomWidgetKind.MEDIA_PLAYER] widget.
 * Keeps [rememberRightPanelAnimationSnapshot]'s 18+ camera/overlay/focus StateFlow subscriptions
 * inside a tiny scope so changes that do not flip the resulting `shouldAnimate` boolean skip
 * recomposing both the outer custom widget container and [LauncherMediaMiniPlayer].
 */
@Composable
private fun DesktopMediaPlayerWidgetHost(
    spec: CustomWidgetSpec,
    surface: CustomWidgetRenderSurface,
    isDragOrEditMode: Boolean,
    isPageActive: Boolean,
    cornerRadiusOverrideDp: Int?,
    useExternalDesktopSurface: Boolean,
    onCloseShade: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val instanceId = remember { java.util.UUID.randomUUID().toString().take(8) }
    val mediaSourceId = remember(spec.id, surface, instanceId) {
        "custom_widget_media_${surface.name}_${spec.id}_$instanceId"
    }
    val shouldAnimate = when (surface) {
        CustomWidgetRenderSurface.DESKTOP -> {
            val animSnapshot = rememberRightPanelAnimationSnapshot()
            shouldAnimateDesktopMediaPlayerWidget(
                isDragOrEditMode = isDragOrEditMode,
                isPageActive = isPageActive,
                rightPanelShouldAnimate = animSnapshot.shouldAnimate,
            )
        }
        CustomWidgetRenderSurface.TOP_SHADE -> !isDragOrEditMode
        CustomWidgetRenderSurface.PREVIEW -> false
    }
    val onAppLaunched = remember(surface, onCloseShade) {
        {
            if (surface == CustomWidgetRenderSurface.TOP_SHADE) {
                onCloseShade()
            }
        }
    }
    LauncherMediaMiniPlayer(
        modifier = modifier,
        sourceId = mediaSourceId,
        configScope = MediaPlayerConfigScope.DESKTOP_WIDGET,
        animate = shouldAnimate,
        animateRotatingName = shouldAnimate,
        adaptiveLayout = true,
        useExternalCardSurface = useExternalDesktopSurface,
        textScale = spec.fontScale,
        controlsScale = spec.iconScale,
        cornerRadiusDp = cornerRadiusOverrideDp ?: spec.cornerRadiusDp,
        interactionEnabled = !isDragOrEditMode && surface != CustomWidgetRenderSurface.PREVIEW,
        onAppLaunched = onAppLaunched,
    )
}

@Composable
internal fun LauncherCustomWidgetView(
    spec: CustomWidgetSpec,
    surface: CustomWidgetRenderSurface,
    canViewModel: CanDataViewModel,
    modifier: Modifier = Modifier,
    spanX: Int = spec.defaultSpanX,
    spanY: Int = spec.defaultSpanY,
    onCloseShade: () -> Unit = {},
    isDragOrEditMode: Boolean = false,
    isPageActive: Boolean = true,
    borderEnabled: Boolean = true,
    cornerRadiusOverrideDp: Int? = null,
    selectedBlockId: String? = null,
    onSelectBlock: ((String) -> Unit)? = null,
) {
    val context = LocalContext.current
    val isDark = LauncherThemeState.darkTheme
    val sourceId = remember(spec.id, surface) { "custom_widget_${surface.name}_${spec.id}" }

    if (spec.kind == CustomWidgetKind.APP_WIDGET) {
        LauncherAppWidgetHostView(
            appWidgetId = spec.appWidgetId,
            scale = spec.appWidgetScale,
            dpi = spec.appWidgetDpi,
            isDragMode = isDragOrEditMode,
            modifier = modifier,
        )
        return
    }

    // Built-in media player widget manages its own CAN/audio subscriptions lazily and has no
    // custom blocks, so skip block CAN-signal / PlatformAudio registration for it.
    if (spec.kind != CustomWidgetKind.MEDIA_PLAYER) {
        // Register required CAN signals dynamically only when actively rendered
        LaunchedEffect(sourceId, isDragOrEditMode, spec.blocks) {
            val signals = if (isDragOrEditMode) emptySet() else collectRequiredCanSignalsForWidget(spec)
            if (signals.isNotEmpty()) {
                UniversalCanRepository.setSourceSignals(sourceId, signals)
            } else {
                UniversalCanRepository.enqueueClearSource(sourceId)
            }
        }
        DisposableEffect(sourceId) {
            onDispose {
                UniversalCanRepository.enqueueClearSource(sourceId)
            }
        }

        // Observe PlatformAudio if any block displays audio volume or headrest mode
        val needsPlatformAudio = remember(spec.blocks) {
            spec.blocks.any { b ->
                b.type == CustomWidgetBlockType.ACTION &&
                    (b.key.startsWith("vol_") || b.key == "headrest_speaker")
            }
        }
        DisposableEffect(needsPlatformAudio, surface) {
            val shouldRef = needsPlatformAudio && surface != CustomWidgetRenderSurface.TOP_SHADE && !isDragOrEditMode
            if (shouldRef) {
                PlatformAudioRepository.startObserving(context)
            }
            onDispose {
                if (shouldRef) {
                    PlatformAudioRepository.stopObserving()
                }
            }
        }
    }

    val floatingUiRevision by LauncherAppConfigStore.experimentalFloatingUiRevisionFlow
        .collectAsStateWithLifecycle()
    val floatingUiEnabled = remember(context, floatingUiRevision) {
        LauncherAppConfigStore.experimentalFloatingUi(context)
    }
    val ambilightState = LocalLauncherAmbilightState.current
    var cardBounds by remember { mutableStateOf<Rect?>(null) }

    val cornerDp = (cornerRadiusOverrideDp ?: spec.cornerRadiusDp).dp
    val shape = RoundedCornerShape(cornerDp)
    val customWidgetCornerRadii = remember(cornerDp) {
        resolveCustomWidgetCornerRadii(cornerDp.value)
    }
    val blockCornerDp = customWidgetCornerRadii.block.dp
    val compactBlockCornerDp = customWidgetCornerRadii.compactBlock.dp
    val effectiveBorder = borderEnabled && spec.showBorder

    val surfaceModifier = when {
        surface == CustomWidgetRenderSurface.DESKTOP && spec.bgMode == CustomWidgetBgMode.THEME_GLASS -> {
            val classicBg = if (isDark) Color(0xFF1A1F28).copy(alpha = 0.88f) else Color.White.copy(alpha = 0.90f)
            val classicBorder = if (isDark) Color.White.copy(alpha = 0.14f) else Color.Black.copy(alpha = 0.10f)
            Modifier
                .onGloballyPositioned { coords -> cardBounds = coords.boundsInWindow() }
                .floatingDesktopCardSurface(
                    floatingUiEnabled = floatingUiEnabled,
                    isDarkTheme = isDark,
                    ambilightState = ambilightState,
                    cardBoundsProvider = { cardBounds },
                    cornerRadius = cornerDp,
                    borderEnabled = effectiveBorder,
                    classicBackgroundColor = classicBg,
                    classicBorderColor = classicBorder,
                )
        }
        spec.bgMode == CustomWidgetBgMode.TRANSPARENT -> {
            Modifier
                .clip(shape)
                .background(Color.Transparent)
                .then(
                    if (effectiveBorder) {
                        Modifier.border(
                            1.dp,
                            if (isDark) Color.White.copy(alpha = 0.16f) else Color.Black.copy(alpha = 0.12f),
                            shape,
                        )
                    } else {
                        Modifier
                    },
                )
        }
        spec.bgMode == CustomWidgetBgMode.ACCENT_TINT -> {
            val bg = if (isDark) LauncherColors.AccentBlue.copy(alpha = 0.22f) else LauncherColors.AccentBlue.copy(alpha = 0.14f)
            Modifier
                .clip(shape)
                .background(bg)
                .then(
                    if (effectiveBorder) {
                        Modifier.border(1.dp, LauncherColors.AccentBlue.copy(alpha = 0.45f), shape)
                    } else {
                        Modifier
                    },
                )
        }
        spec.bgMode == CustomWidgetBgMode.DARK_SOLID -> {
            Modifier
                .clip(shape)
                .background(if (isDark) Color(0xFF12161E).copy(alpha = 0.94f) else Color(0xFFEFF2F7).copy(alpha = 0.94f))
                .then(
                    if (effectiveBorder) {
                        Modifier.border(
                            1.dp,
                            if (isDark) Color.White.copy(alpha = 0.14f) else Color.Black.copy(alpha = 0.12f),
                            shape,
                        )
                    } else {
                        Modifier
                    },
                )
        }
        else -> {
            // TOP_SHADE or PREVIEW with THEME_GLASS
            val bg = if (surface == CustomWidgetRenderSurface.TOP_SHADE) {
                Color.Transparent
            } else if (isDark) {
                Color(0xFF181D26).copy(alpha = 0.86f)
            } else {
                Color.White.copy(alpha = 0.92f)
            }
            val borderCol = if (isDark) Color.White.copy(alpha = 0.14f) else Color.Black.copy(alpha = 0.10f)
            Modifier
                .clip(shape)
                .background(bg)
                .then(
                    if (effectiveBorder && surface != CustomWidgetRenderSurface.TOP_SHADE) {
                        Modifier.border(1.dp, borderCol, shape)
                    } else {
                        Modifier
                    },
                )
        }
    }

    if (spec.kind == CustomWidgetKind.MEDIA_PLAYER) {
        val useExternalDesktopSurface = surface == CustomWidgetRenderSurface.DESKTOP
        DesktopMediaPlayerWidgetHost(
            spec = spec,
            surface = surface,
            isDragOrEditMode = isDragOrEditMode,
            isPageActive = isPageActive,
            cornerRadiusOverrideDp = cornerRadiusOverrideDp,
            useExternalDesktopSurface = useExternalDesktopSurface,
            onCloseShade = onCloseShade,
            modifier = modifier
                .fillMaxSize()
                .then(if (useExternalDesktopSurface) surfaceModifier else Modifier),
        )
        return
    }

    if (spec.kind == CustomWidgetKind.TRIP_TRACK) {
        LauncherStandardTripTrackWidget(
            surface = surface,
            isDark = isDark || spec.bgMode == CustomWidgetBgMode.DARK_SOLID,
            modifier = modifier
                .fillMaxSize()
                .then(surfaceModifier),
        )
        return
    }

    if (spec.kind == CustomWidgetKind.CAMD_CAMERA) {
        LauncherCamdCameraWidget(
            spec = spec,
            surface = surface,
            isDark = isDark || spec.bgMode == CustomWidgetBgMode.DARK_SOLID,
            isDragOrEditMode = isDragOrEditMode,
            isPageActive = isPageActive,
            modifier = modifier
                .fillMaxSize()
                .then(surfaceModifier),
        )
        return
    }

    if (spec.kind.isStandardDesktopBuiltIn()) {
        val textScale = clampStandardWidgetTextScale(spec.fontScale)
        val interactive = !isDragOrEditMode && surface != CustomWidgetRenderSurface.PREVIEW
        val standardSurfaceModifier = if (surface == CustomWidgetRenderSurface.DESKTOP) {
            val classicBg = resolveRightPanelTopWidgetBgColor(
                floatingUiEnabled = false,
                isDarkTheme = isDark,
                surfaceAlpha = ambilightState.floatingSurfaceAlphaState.floatValue,
            )
            val classicBorder = if (isDark) {
                LauncherColors.TextMuted.copy(alpha = 0.25f)
            } else {
                Color.Black.copy(alpha = 0.15f)
            }
            Modifier
                .onGloballyPositioned { coords -> cardBounds = coords.boundsInWindow() }
                .floatingDesktopCardSurface(
                    floatingUiEnabled = floatingUiEnabled,
                    isDarkTheme = isDark,
                    ambilightState = ambilightState,
                    cardBoundsProvider = { cardBounds },
                    cornerRadius = cornerDp,
                    borderEnabled = effectiveBorder,
                    classicBackgroundColor = classicBg,
                    classicBorderColor = classicBorder,
                )
        } else {
            surfaceModifier
        }
        val widgetModifier = modifier
            .fillMaxSize()
            .then(standardSurfaceModifier)

        when (spec.kind) {
            CustomWidgetKind.VEHICLE_STATUS -> LauncherStandardVehicleStatusWidget(
                spanX = spanX,
                textScale = textScale,
                cornerRadiusDp = cornerDp,
                interactive = interactive,
                animatePulse = interactive,
                onClick = {
                    if (surface == CustomWidgetRenderSurface.TOP_SHADE) onCloseShade()
                    LauncherVehicleStatusDialogState.show(context)
                },
                modifier = widgetModifier,
            )
            CustomWidgetKind.ODOMETER -> LauncherStandardOdometerWidget(
                canViewModel = canViewModel,
                spanX = spanX,
                textScale = textScale,
                cornerRadiusDp = cornerDp,
                interactive = interactive,
                modifier = widgetModifier,
            )
            CustomWidgetKind.FUEL -> LauncherStandardFuelWidget(
                canViewModel = canViewModel,
                spanX = spanX,
                textScale = textScale,
                cornerRadiusDp = cornerDp,
                modifier = widgetModifier,
            )
            CustomWidgetKind.TEMPERATURE -> LauncherStandardTemperatureWidget(
                canViewModel = canViewModel,
                spanX = spanX,
                textScale = textScale,
                cornerRadiusDp = cornerDp,
                modifier = widgetModifier,
            )
            CustomWidgetKind.SETTINGS -> LauncherStandardSettingsWidget(
                textScale = textScale,
                cornerRadiusDp = cornerDp,
                interactive = interactive,
                floatingUiEnabled = floatingUiEnabled && surface == CustomWidgetRenderSurface.DESKTOP,
                surfaceAlpha = ambilightState.floatingSurfaceAlphaState.floatValue,
                onActionLaunched = {
                    if (surface == CustomWidgetRenderSurface.TOP_SHADE) onCloseShade()
                },
                modifier = widgetModifier,
            )
            else -> Unit
        }
        return
    }

    val textSecondary = if (isDark || spec.bgMode == CustomWidgetBgMode.DARK_SOLID) {
        Color.White.copy(alpha = 0.68f)
    } else {
        Color(0xFF4B5563)
    }
    val textPrimary = if (isDark || spec.bgMode == CustomWidgetBgMode.DARK_SOLID) {
        Color.White
    } else {
        Color(0xFF111827)
    }
    val paddingDp = spec.paddingDp.dp
    val cols = spec.internalCols.coerceIn(1, 6)
    val isTripReport = remember(spec.kind, spec.blocks) {
        LauncherTripReportExport.isTripReportWidget(spec)
    }
    val doubleTapResetModifier = if (
        isTripReport &&
        spec.tripReportResetMode == TripReportResetMode.MANUAL &&
        !isDragOrEditMode &&
        surface != CustomWidgetRenderSurface.PREVIEW
    ) {
        Modifier.pointerInput(spec.id, spec.tripReportResetMode) {
            detectTapGestures(
                onDoubleTap = { TripReportWidgetsRepository.resetWidget(context, spec.id) },
            )
        }
    } else {
        Modifier
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .then(surfaceModifier)
            .then(doubleTapResetModifier),
    ) {
        val safeHorizPad = resolveCornerSafeHorizontalPaddingDp(
            cornerRadiusDp = cornerDp.value,
            baseHorizontalPaddingDp = spec.paddingDp.toFloat(),
            verticalPaddingDp = spec.paddingDp.toFloat(),
            maxHeightDp = maxHeight.value,
        ).dp
        val compactMode = maxHeight < 96.dp || maxWidth < 110.dp
        val effectiveFontScale = spec.fontScale * (if (compactMode) 0.88f else 1.0f)
        val effectiveIconScale = spec.iconScale * (if (compactMode) 0.88f else 1.0f)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = safeHorizPad, vertical = paddingDp),
            verticalArrangement = Arrangement.spacedBy(if (compactMode) 4.dp else 6.dp),
        ) {
            if (spec.showHeader && !compactMode) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = spec.name,
                        color = textSecondary,
                        fontSize = (11f * effectiveFontScale).sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (spec.blocks.isEmpty()) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(R.string.widget_builder_block_empty),
                        color = textSecondary,
                        fontSize = 12.sp,
                        textAlign = TextAlign.Center,
                    )
                }
            } else {
                if (spec.kind == CustomWidgetKind.LIST) {
                    ListWidgetContent(
                        blocks = spec.blocks,
                        columns = cols,
                        canViewModel = canViewModel,
                        isDark = isDark,
                        primaryTextColor = textPrimary,
                        secondaryTextColor = textSecondary,
                        fontScale = effectiveFontScale,
                        compactMode = compactMode,
                        selectedBlockId = selectedBlockId,
                        onSelectBlock = onSelectBlock,
                        rowCornerRadiusDp = compactBlockCornerDp,
                        tripReportWidgetId = if (isTripReport) spec.id else null,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                    )
                } else {
                    val packedRows = remember(spec.blocks, cols) {
                        packWidgetBlocksIntoRows(spec.blocks, cols)
                    }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(if (compactMode) 4.dp else 6.dp),
                    ) {
                        packedRows.forEach { rowBlocks ->
                            val usedCols = rowBlocks.sumOf { it.colSpan.coerceIn(1, cols) }
                            val rowWeight = resolveWidgetRowWeight(rowBlocks)
                            Row(
                                modifier = Modifier
                                    .weight(rowWeight)
                                    .fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(if (compactMode) 4.dp else 6.dp),
                            ) {
                                rowBlocks.forEach { block ->
                                    val spanWeight = block.colSpan.coerceIn(1, cols).toFloat()
                                    val isSelected = selectedBlockId != null && selectedBlockId == block.id
                                    CustomWidgetBlockCell(
                                        block = block,
                                        widgetCols = cols,
                                        canViewModel = canViewModel,
                                        isDark = isDark,
                                        fontScale = effectiveFontScale,
                                        iconScale = effectiveIconScale,
                                        isDragOrEditMode = isDragOrEditMode,
                                        isSelected = isSelected,
                                        onSelect = onSelectBlock?.let { cb -> { cb(block.id) } },
                                        onCloseShade = onCloseShade,
                                        cornerRadiusDp = blockCornerDp,
                                        compactCornerRadiusDp = compactBlockCornerDp,
                                        modifier = Modifier
                                            .weight(spanWeight)
                                            .fillMaxHeight(),
                                    )
                                }
                                if (usedCols < cols) {
                                    Spacer(modifier = Modifier.weight((cols - usedCols).toFloat()))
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
private fun ListWidgetContent(
    blocks: List<CustomWidgetBlockSpec>,
    columns: Int,
    canViewModel: CanDataViewModel,
    isDark: Boolean,
    primaryTextColor: Color,
    secondaryTextColor: Color,
    fontScale: Float,
    compactMode: Boolean,
    selectedBlockId: String?,
    onSelectBlock: ((String) -> Unit)?,
    rowCornerRadiusDp: Dp,
    tripReportWidgetId: String?,
    modifier: Modifier = Modifier,
) {
    val listColumns = remember(blocks, columns) { distributeListWidgetBlocks(blocks, columns) }
    val separatorColor = secondaryTextColor.copy(alpha = if (isDark) 0.30f else 0.22f)
    Row(
        modifier = modifier.fillMaxSize(),
        horizontalArrangement = Arrangement.spacedBy(if (compactMode) 5.dp else 8.dp),
    ) {
        listColumns.forEachIndexed { columnIndex, columnBlocks ->
            if (columnIndex > 0) {
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .width(2.dp)
                        .background(separatorColor, RoundedCornerShape(1.dp)),
                )
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
                verticalArrangement = Arrangement.spacedBy(if (compactMode) 1.dp else 2.dp),
            ) {
                columnBlocks.forEach { block ->
                    ListWidgetRow(
                        block = block,
                        canViewModel = canViewModel,
                        isDark = isDark,
                        primaryTextColor = primaryTextColor,
                        secondaryTextColor = secondaryTextColor,
                        fontScale = fontScale,
                        isSelected = selectedBlockId != null && selectedBlockId == block.id,
                        onSelect = onSelectBlock?.let { cb -> { cb(block.id) } },
                        cornerRadiusDp = rowCornerRadiusDp,
                        tripReportWidgetId = tripReportWidgetId,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                    )
                }
            }
        }
    }
}

@Composable
private fun ListWidgetRow(
    block: CustomWidgetBlockSpec,
    canViewModel: CanDataViewModel,
    isDark: Boolean,
    primaryTextColor: Color,
    secondaryTextColor: Color,
    fontScale: Float,
    isSelected: Boolean,
    onSelect: (() -> Unit)?,
    cornerRadiusDp: Dp,
    tripReportWidgetId: String?,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val def = remember(block.key) { CustomWidgetMetricCatalog.find(block.key) }
    val label: String
    val valueText: String
    var accentColor: Color? = null
    if (block.type == CustomWidgetBlockType.CLOCK_DATE) {
        val (timeText, dateText) = rememberClockDateTexts()
        label = block.customLabel.ifBlank { dateText }
        valueText = timeText
    } else {
        label = block.customLabel.ifBlank {
            def?.let { stringResource(it.titleRes) } ?: block.key
        }
        val resolved = resolveMetricValue(
            key = block.key,
            canViewModel = canViewModel,
            context = context,
            isDark = isDark,
            tripReportWidgetId = tripReportWidgetId,
        )
        valueText = resolved.valueText
        accentColor = resolved.accentColor
    }

    val shape = RoundedCornerShape(cornerRadiusDp)
    val selectionModifier = if (isSelected) {
        Modifier
            .background(LauncherColors.AccentCyan.copy(alpha = 0.18f), shape)
            .border(1.5.dp, LauncherColors.AccentCyan, shape)
    } else {
        Modifier
    }
    BoxWithConstraints(
        modifier = modifier
            .clip(shape)
            .then(selectionModifier)
            .then(if (onSelect != null) Modifier.clickable(onClick = onSelect) else Modifier)
            .padding(horizontal = 4.dp, vertical = 1.dp),
    ) {
        val rowCompact = maxHeight < 26.dp
        val labelFontSize = ((if (rowCompact) 9.5f else 11f) * fontScale).coerceAtLeast(7.5f)
        val valueFontSize = ((if (rowCompact) 10.5f else 12.5f) * fontScale).coerceAtLeast(8f)
        Row(
            modifier = Modifier.fillMaxSize(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = label,
                color = secondaryTextColor,
                fontSize = labelFontSize.sp,
                lineHeight = (labelFontSize * 1.15f).sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = valueText,
                color = accentColor ?: primaryTextColor,
                fontSize = valueFontSize.sp,
                lineHeight = (valueFontSize * 1.15f).sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.End,
            )
        }
    }
}

private fun packWidgetBlocksIntoRows(
    blocks: List<CustomWidgetBlockSpec>,
    cols: Int,
): List<List<CustomWidgetBlockSpec>> {
    val rows = mutableListOf<List<CustomWidgetBlockSpec>>()
    var currentRow = mutableListOf<CustomWidgetBlockSpec>()
    var currentWidth = 0
    for (block in blocks) {
        val span = block.colSpan.coerceIn(1, cols)
        if (currentRow.isNotEmpty() && currentWidth + span > cols) {
            rows.add(currentRow)
            currentRow = mutableListOf()
            currentWidth = 0
        }
        currentRow.add(block)
        currentWidth += span
    }
    if (currentRow.isNotEmpty()) {
        rows.add(currentRow)
    }
    return rows
}

@Composable
private fun CustomWidgetBlockCell(
    block: CustomWidgetBlockSpec,
    widgetCols: Int,
    canViewModel: CanDataViewModel,
    isDark: Boolean,
    fontScale: Float,
    iconScale: Float,
    isDragOrEditMode: Boolean,
    isSelected: Boolean,
    onSelect: (() -> Unit)?,
    onCloseShade: () -> Unit,
    cornerRadiusDp: Dp,
    compactCornerRadiusDp: Dp,
    modifier: Modifier = Modifier,
) {
    val cellShape = RoundedCornerShape(cornerRadiusDp)
    val selectionBorder = if (isSelected) {
        Modifier.border(2.dp, LauncherColors.AccentCyan, cellShape)
    } else {
        Modifier
    }

    Box(
        modifier = modifier
            .clip(cellShape)
            .then(selectionBorder)
            .then(
                if (onSelect != null) {
                    Modifier.clickable(onClick = onSelect)
                } else {
                    Modifier
                },
            ),
    ) {
        when (block.type) {
            CustomWidgetBlockType.METRIC -> MetricBlockView(
                block = block,
                canViewModel = canViewModel,
                isDark = isDark,
                fontScale = fontScale,
                interactive = !isDragOrEditMode && onSelect == null,
                cornerRadiusDp = cornerRadiusDp,
            )
            CustomWidgetBlockType.ACTION -> ActionBlockView(
                block = block,
                widgetCols = widgetCols,
                isDark = isDark,
                fontScale = fontScale,
                iconScale = iconScale,
                interactive = !isDragOrEditMode && onSelect == null,
                onCloseShade = onCloseShade,
                cornerRadiusDp = cornerRadiusDp,
            )
            CustomWidgetBlockType.TPMS_QUAD -> TpmsQuadBlockView(
                canViewModel = canViewModel,
                isDark = isDark,
                fontScale = fontScale,
                cornerRadiusDp = compactCornerRadiusDp,
            )
            CustomWidgetBlockType.CLOCK_DATE -> ClockDateBlockView(
                isDark = isDark,
                fontScale = fontScale,
                cornerRadiusDp = cornerRadiusDp,
            )
            CustomWidgetBlockType.MACRO -> MacroBlockView(
                block = block,
                isDark = isDark,
                fontScale = fontScale,
                iconScale = iconScale,
                interactive = !isDragOrEditMode && onSelect == null,
                onCloseShade = onCloseShade,
                cornerRadiusDp = cornerRadiusDp,
            )
        }
        // In widget builder preview mode, capture clicks on interactive blocks cleanly
        if (onSelect != null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable(onClick = onSelect),
            )
        }
    }
}

private data class ResolvedMetricValue(
    val valueText: String,
    val accentColor: Color? = null,
    val progressFraction: Float? = null,
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MetricBlockView(
    block: CustomWidgetBlockSpec,
    canViewModel: CanDataViewModel,
    isDark: Boolean,
    fontScale: Float,
    interactive: Boolean,
    cornerRadiusDp: Dp,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val def = remember(block.key) { CustomWidgetMetricCatalog.find(block.key) }
    val label = block.customLabel.ifBlank {
        def?.let { stringResource(it.titleRes) } ?: block.key
    }
    val resolved = resolveMetricValue(block.key, canViewModel, context, isDark)

    val cardBg = if (isDark) Color.White.copy(alpha = 0.06f) else Color.Black.copy(alpha = 0.04f)
    val labelColor = if (isDark) Color.White.copy(alpha = 0.68f) else Color(0xFF6B7280)
    val valueColor = resolved.accentColor ?: if (isDark) Color.White else Color(0xFF111827)
    val resetKey = def?.resetActionKey

    val clickMod = if (interactive && resetKey != null) {
        Modifier.combinedClickable(
            onClick = {},
            onDoubleClick = {
                executeQuickControlAction(
                    context = context,
                    actionKey = resetKey,
                    scope = scope,
                )
            },
        )
    } else {
        Modifier
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(cardBg, RoundedCornerShape(cornerRadiusDp))
            .then(clickMod)
            .padding(horizontal = 8.dp, vertical = 6.dp),
    ) {
        val compact = maxHeight < 52.dp
        when (block.style) {
            CustomWidgetBlockStyle.VALUE_LARGE -> {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(
                        text = label,
                        color = labelColor,
                        fontSize = ((if (compact) 10f else 11f) * fontScale).sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = resolved.valueText,
                        color = valueColor,
                        fontSize = ((if (compact) 16f else 22f) * fontScale).sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            CustomWidgetBlockStyle.PROGRESS -> {
                val frac = (resolved.progressFraction ?: 0f).coerceIn(0f, 1f)
                val barColor = resolved.accentColor ?: LauncherColors.AccentCyan
                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = label,
                            color = labelColor,
                            fontSize = (11f * fontScale).sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = resolved.valueText,
                            color = valueColor,
                            fontSize = (13f * fontScale).sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                        )
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(CircleShape)
                            .background(if (isDark) Color.White.copy(alpha = 0.14f) else Color.Black.copy(alpha = 0.10f)),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxHeight()
                                .fillMaxWidth(frac)
                                .clip(CircleShape)
                                .background(barColor),
                        )
                    }
                }
            }
            else -> {
                if (compact && block.style == CustomWidgetBlockStyle.COMPACT) {
                    Row(
                        modifier = Modifier.fillMaxSize(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = label,
                            color = labelColor,
                            fontSize = (11f * fontScale).sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = resolved.valueText,
                            color = valueColor,
                            fontSize = (13f * fontScale).sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                        )
                    }
                } else {
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text(
                            text = label,
                            color = labelColor,
                            fontSize = ((if (compact) 10f else 11f) * fontScale).sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(modifier = Modifier.height(1.dp))
                        Text(
                            text = resolved.valueText,
                            color = valueColor,
                            fontSize = ((if (compact) 14f else 16f) * fontScale).sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ActionBlockView(
    block: CustomWidgetBlockSpec,
    widgetCols: Int,
    isDark: Boolean,
    fontScale: Float,
    iconScale: Float,
    interactive: Boolean,
    onCloseShade: () -> Unit,
    cornerRadiusDp: Dp,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val catalogEntry = remember(block.key) {
        QUICK_CONTROL_CATALOG.firstOrNull { it.actionKey == block.key }
    }
    val destPresetsRev by LauncherDestinationPresetStore.revisionFlow.collectAsStateWithLifecycle()
    val phonePresetsRev by LauncherPhonePresetStore.revisionFlow.collectAsStateWithLifecycle()
    val phonePreset = remember(context, block.key, phonePresetsRev) {
        phonePresetIdFromActionKey(block.key)?.let { LauncherPhonePresetStore.getPreset(context, it) }
    }
    val defaultTitle = remember(context, block.key, block.customLabel, destPresetsRev, phonePresetsRev) {
        quickControlDisplayTitle(context, block.key, block.customLabel)
    }
    val state = rememberResolvedQuickControlState(actionKey = block.key, context = context)
    val subtitle = if (block.customLabel.isNotBlank()) {
        block.customLabel
    } else {
        rememberQuickControlDynamicSubtitle(block.key, state, defaultTitle)
    }
    val phoneNumberLine = phonePreset?.takeIf { it.showNumber && it.number.isNotBlank() }?.number

    val isActive = state.isActive
    val activeColor = state.activeColor
    val bgColor = if (isActive) {
        activeColor.copy(alpha = if (isDark) 0.30f else 0.20f)
    } else {
        if (isDark) Color.White.copy(alpha = 0.07f) else Color.Black.copy(alpha = 0.05f)
    }
    val borderColor = if (isActive) {
        activeColor.copy(alpha = 0.85f)
    } else {
        if (isDark) Color.White.copy(alpha = 0.12f) else Color.Black.copy(alpha = 0.08f)
    }
    val textColor = if (isDark) Color.White else Color(0xFF1F2937)

    val isSeatAdjust = isSeatAdjustBlock(block)

    val useSlider = !isSeatAdjust && catalogEntry?.isSliderOrStepper == true &&
        (block.style == CustomWidgetBlockStyle.SLIDER ||
            (block.style == CustomWidgetBlockStyle.AUTO && (block.colSpan >= 2 || widgetCols <= 2)))

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(bgColor, RoundedCornerShape(cornerRadiusDp))
            .border(1.dp, borderColor, RoundedCornerShape(cornerRadiusDp))
            .then(
                if (interactive && !useSlider && !isSeatAdjust) {
                    Modifier.clickable {
                        executeQuickControlAction(
                            context = context,
                            actionKey = block.key,
                            scope = scope,
                            onClose = onCloseShade,
                        )
                    }
                } else {
                    Modifier
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        val boxMaxWidth = maxWidth
        val boxMaxHeight = maxHeight
        if (isSeatAdjust) {
            val seatSpec = if (block.key == "seat_adjust") {
                DriverSeatAdjustSpec
            } else {
                PassengerSeatAdjustSpec
            }
            val seatLabel = block.customLabel.ifBlank {
                stringResource(
                    if (block.key == "seat_adjust") {
                        R.string.widget_seat_driver_label
                    } else {
                        R.string.widget_seat_passenger_label
                    },
                )
            }
            val labelColor = if (isDark) Color.White.copy(alpha = 0.72f) else Color(0xFF4B5563)
            val showLabel = boxMaxHeight >= 76.dp && block.style != CustomWidgetBlockStyle.COMPACT
            val labelReserveDp = if (showLabel) (15f * fontScale) + 2f else 0f
            val seatWidth = resolveWidgetSeatWidthDp(
                maxWidthDp = boxMaxWidth.value,
                maxHeightDp = boxMaxHeight.value,
                labelReserveDp = labelReserveDp,
            ).dp
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 6.dp, vertical = 5.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                if (showLabel) {
                    Text(
                        text = seatLabel,
                        color = labelColor,
                        fontSize = (11f * fontScale).sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                }
                SeatAdjustmentControl(
                    spec = seatSpec,
                    seatWidth = seatWidth,
                    showHint = false,
                    enabled = interactive,
                )
            }
        } else if (useSlider) {
            QuickControlInlineSliderContent(
                actionKey = block.key,
                label = defaultTitle,
                isDark = isDark,
                fontScale = fontScale,
                iconScale = iconScale,
                enabled = interactive,
            )
        } else if (block.style == CustomWidgetBlockStyle.PILL_BUTTON ||
            (boxMaxHeight < 58.dp && boxMaxWidth >= 92.dp) ||
            (block.colSpan >= 2 && boxMaxWidth > 120.dp)
        ) {
            val iconSize = (24f * iconScale).coerceIn(16f, 34f).dp
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                QuickControlActionIcon(
                    actionKey = block.key,
                    state = state,
                    isDark = isDark,
                    modifier = Modifier.size(iconSize),
                )
                if (phoneNumberLine != null) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text(
                            text = subtitle,
                            color = textColor,
                            fontSize = (12f * fontScale).sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = phoneNumberLine,
                            color = textColor.copy(alpha = 0.70f),
                            fontSize = (10f * fontScale).sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                } else {
                    Text(
                        text = subtitle,
                        color = textColor,
                        fontSize = (12f * fontScale).sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        } else {
            val showLabel = boxMaxHeight >= 36.dp
            val desiredIconDp = (28f * iconScale).coerceIn(18f, 42f)
            val iconSize = if (showLabel) {
                minOf(desiredIconDp, (boxMaxHeight.value - 22f).coerceAtLeast(14f)).dp
            } else {
                desiredIconDp.dp
            }
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 4.dp, vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                QuickControlActionIcon(
                    actionKey = block.key,
                    state = state,
                    isDark = isDark,
                    modifier = Modifier.size(iconSize),
                )
                if (showLabel) {
                    Spacer(modifier = Modifier.height(if (boxMaxHeight < 48.dp) 1.dp else 3.dp))
                    Text(
                        text = subtitle,
                        color = textColor,
                        fontSize = ((if (boxMaxHeight < 52.dp) 9.5f else 10.5f) * fontScale).sp,
                        fontWeight = FontWeight.Medium,
                        textAlign = TextAlign.Center,
                        maxLines = if (boxMaxHeight < 52.dp || phoneNumberLine != null) 1 else 2,
                        lineHeight = (12f * fontScale).sp,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (phoneNumberLine != null && boxMaxHeight >= 54.dp) {
                        Text(
                            text = phoneNumberLine,
                            color = textColor.copy(alpha = 0.70f),
                            fontSize = (9f * fontScale).sp,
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

internal fun resolveWidgetRowWeight(rowBlocks: List<CustomWidgetBlockSpec>): Float =
    if (rowBlocks.any(::isSeatAdjustBlock)) 3.2f else 1.0f

internal fun resolveWidgetSeatWidthDp(
    maxWidthDp: Float,
    maxHeightDp: Float,
    labelReserveDp: Float = 0f,
): Float {
    val seatAspect = SEAT_VIEW_WIDTH / SEAT_VIEW_HEIGHT
    val availW = (maxWidthDp - 12f).coerceAtLeast(24f)
    val availH = (maxHeightDp - 10f - labelReserveDp).coerceAtLeast(24f)
    return minOf(availW, availH * seatAspect).coerceAtLeast(24f)
}

@Composable
private fun TpmsQuadBlockView(
    canViewModel: CanDataViewModel,
    isDark: Boolean,
    fontScale: Float,
    cornerRadiusDp: Dp,
) {
    val context = LocalContext.current
    val wheelsPressure by canViewModel.wheelsPressure.collectAsStateWithLifecycle()
    val wheelsTemp by canViewModel.wheelsTemperature.collectAsStateWithLifecycle()
    val threshold = remember(context) { LauncherAppConfigStore.tirePressureLowThreshold(context) }

    val cardBg = if (isDark) Color.White.copy(alpha = 0.06f) else Color.Black.copy(alpha = 0.04f)

    @Composable
    fun WheelCell(label: String, pressure: Float?, temp: Float?, modifier: Modifier) {
        val color = when {
            pressure == null -> if (isDark) Color.White.copy(alpha = 0.55f) else Color(0xFF6B7280)
            pressure < threshold -> Color(0xFFEF4444)
            pressure < threshold + 0.15f -> Color(0xFFF59E0B)
            else -> Color(0xFF22C55E)
        }
        val pText = pressure?.let { String.format(Locale.US, "%.1f", it) } ?: "--"
        val tText = temp?.let { "${it.roundToInt()}°" } ?: ""
        Row(
            modifier = modifier
                .background(cardBg, RoundedCornerShape(cornerRadiusDp))
                .padding(horizontal = 6.dp, vertical = 3.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                color = if (isDark) Color.White.copy(alpha = 0.65f) else Color(0xFF4B5563),
                fontSize = (10f * fontScale).sp,
                fontWeight = FontWeight.Medium,
            )
            Text(
                text = if (tText.isNotEmpty()) "$pText · $tText" else pText,
                color = color,
                fontSize = (12f * fontScale).sp,
                fontWeight = FontWeight.Bold,
            )
        }
    }

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            WheelCell("FL", wheelsPressure.wheel1, wheelsTemp.wheel1, Modifier.weight(1f).fillMaxHeight())
            WheelCell("FR", wheelsPressure.wheel2, wheelsTemp.wheel2, Modifier.weight(1f).fillMaxHeight())
        }
        Row(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            WheelCell("RL", wheelsPressure.wheel3, wheelsTemp.wheel3, Modifier.weight(1f).fillMaxHeight())
            WheelCell("RR", wheelsPressure.wheel4, wheelsTemp.wheel4, Modifier.weight(1f).fillMaxHeight())
        }
    }
}

@Composable
private fun ClockDateBlockView(
    isDark: Boolean,
    fontScale: Float,
    cornerRadiusDp: Dp,
) {
    val (timeText, dateText) = rememberClockDateTexts()

    val cardBg = if (isDark) Color.White.copy(alpha = 0.06f) else Color.Black.copy(alpha = 0.04f)
    val textPrimary = if (isDark) Color.White else Color(0xFF111827)
    val textSecondary = if (isDark) Color.White.copy(alpha = 0.72f) else Color(0xFF4B5563)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(cardBg, RoundedCornerShape(cornerRadiusDp))
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = timeText,
            color = textPrimary,
            fontSize = (24f * fontScale).sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
        Text(
            text = dateText,
            color = textSecondary,
            fontSize = (11f * fontScale).sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun rememberClockDateTexts(): Pair<String, String> {
    val dateLocale = Locale.forLanguageTag(stringResource(R.string.top_shade_date_locale))
    var timeText by remember { mutableStateOf("") }
    var dateText by remember { mutableStateOf("") }
    LaunchedEffect(dateLocale) {
        val timeFmt = SimpleDateFormat("HH:mm", dateLocale)
        val dateFmt = SimpleDateFormat("EEE, d MMM", dateLocale)
        while (true) {
            val now = Date()
            timeText = timeFmt.format(now)
            dateText = dateFmt.format(now)
            delay(1000L)
        }
    }
    return timeText to dateText
}

@Composable
private fun MacroBlockView(
    block: CustomWidgetBlockSpec,
    isDark: Boolean,
    fontScale: Float,
    iconScale: Float,
    interactive: Boolean,
    onCloseShade: () -> Unit,
    cornerRadiusDp: Dp,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val title = block.customLabel.ifBlank { stringResource(R.string.widget_block_macro_default_title) }
    val bgColor = LauncherColors.AccentCyan.copy(alpha = if (isDark) 0.18f else 0.12f)
    val borderColor = LauncherColors.AccentCyan.copy(alpha = 0.65f)
    val textColor = if (isDark) Color.White else Color(0xFF111827)

    Row(
        modifier = Modifier
            .fillMaxSize()
            .background(bgColor, RoundedCornerShape(cornerRadiusDp))
            .border(1.dp, borderColor, RoundedCornerShape(cornerRadiusDp))
            .then(
                if (interactive) {
                    Modifier.clickable {
                        executeMacroActions(
                            context = context,
                            macroActions = block.macroActions,
                            scope = scope,
                            onClose = onCloseShade,
                        )
                    }
                } else {
                    Modifier
                },
            )
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = Icons.Filled.Build,
            contentDescription = null,
            tint = LauncherColors.AccentCyan,
            modifier = Modifier.size((20f * iconScale).dp),
        )
        Text(
            text = title,
            color = textColor,
            fontSize = (13f * fontScale).sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Box(
            modifier = Modifier
                .background(LauncherColors.AccentCyan.copy(alpha = 0.25f), CircleShape)
                .padding(horizontal = 6.dp, vertical = 2.dp),
        ) {
            Text(
                text = "${block.macroActions.size}",
                color = LauncherColors.AccentCyan,
                fontSize = (11f * fontScale).sp,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

@Composable
private fun resolveMetricValue(
    key: String,
    canViewModel: CanDataViewModel,
    context: Context,
    isDark: Boolean,
    tripReportWidgetId: String? = null,
): ResolvedMetricValue {
    val km = stringResource(R.string.unit_km)
    val kmh = stringResource(R.string.unit_kmh)
    val l100 = stringResource(R.string.unit_l_100km)
    val litersUnit = stringResource(R.string.unit_liter)
    val rubShort = stringResource(R.string.unit_ruble_short)
    val rpmUnit = stringResource(R.string.unit_rpm)
    val voltUnit = stringResource(R.string.unit_volt)
    val barUnit = stringResource(R.string.unit_bar)
    val degUnit = stringResource(R.string.unit_degree)
    val hrsUnit = stringResource(R.string.unit_hours)
    val okText = if (isDark) Color(0xFF22C55E) else Color(0xFF15803D)
    val warnText = Color(0xFFF59E0B)
    val critText = Color(0xFFEF4444)

    if (key in TRIP_REPORT_METRIC_KEYS) {
        val reportFlow = remember(tripReportWidgetId, canViewModel) {
            if (tripReportWidgetId != null) {
                TripReportWidgetsRepository.reportFlow(context, tripReportWidgetId)
            } else {
                canViewModel.tripReportData
            }
        }
        val report by reportFlow.collectAsStateWithLifecycle()
        return ResolvedMetricValue(formatTripReportMetric(context, key, report) ?: "--")
    }

    return when (key) {
        // 1. Auto trip
        "trip_auto_distance" -> {
            val d by canViewModel.localTripDistanceKm.collectAsStateWithLifecycle()
            ResolvedMetricValue(d?.let { String.format(Locale.US, "%.1f %s", it, km) } ?: "--")
        }
        "trip_auto_duration" -> {
            val sec by canViewModel.localTripDurationSeconds.collectAsStateWithLifecycle()
            ResolvedMetricValue(sec?.let(::formatDurationHhMmSs) ?: "--")
        }
        "trip_auto_moving_time" -> {
            val sec by canViewModel.tripMovingDurationSeconds.collectAsStateWithLifecycle()
            ResolvedMetricValue(formatDurationHhMmSs(sec))
        }
        "trip_auto_idle_time" -> {
            val sec by canViewModel.tripIdleDurationSeconds.collectAsStateWithLifecycle()
            ResolvedMetricValue(formatDurationHhMmSs(sec))
        }
        "trip_auto_avg_speed" -> {
            val v by canViewModel.tripAverageSpeedKmh.collectAsStateWithLifecycle()
            ResolvedMetricValue(v?.let { String.format(Locale.US, "%.1f %s", it, kmh) } ?: "--")
        }
        "trip_auto_moving_avg_speed" -> {
            val v by canViewModel.tripMovingAverageSpeedKmh.collectAsStateWithLifecycle()
            ResolvedMetricValue(v?.let { String.format(Locale.US, "%.1f %s", it, kmh) } ?: "--")
        }
        "trip_auto_max_speed" -> {
            val v by canViewModel.tripMaxSpeedKmh.collectAsStateWithLifecycle()
            ResolvedMetricValue(v?.let { "${it.roundToInt()} $kmh" } ?: "--")
        }
        "trip_auto_avg_fuel" -> {
            val f by canViewModel.tripAverageFuelConsumption.collectAsStateWithLifecycle()
            ResolvedMetricValue(
                valueText = f?.let { String.format(Locale.US, "%.1f %s", it, l100) } ?: "--",
                progressFraction = f?.let { (it / 20f).coerceIn(0f, 1f) },
            )
        }
        "trip_auto_fuel_consumed" -> {
            val l by canViewModel.tripFuelConsumedLiters.collectAsStateWithLifecycle()
            ResolvedMetricValue(l?.let { String.format(Locale.US, "%.2f %s", it, litersUnit) } ?: "--")
        }
        "trip_auto_idle_fuel" -> {
            val l by canViewModel.tripIdleFuelConsumedLiters.collectAsStateWithLifecycle()
            ResolvedMetricValue(String.format(Locale.US, "%.2f %s", l, litersUnit))
        }
        "trip_auto_cost" -> {
            val l by canViewModel.tripFuelConsumedLiters.collectAsStateWithLifecycle()
            val price = LauncherAppConfigStore.fuelPriceRub(context)
            ResolvedMetricValue(l?.let { "${(it * price).roundToInt()} $rubShort" } ?: "--")
        }
        "trip_auto_motor_hours" -> {
            val h by canViewModel.motorHoursTrip.collectAsStateWithLifecycle()
            ResolvedMetricValue(h?.let { String.format(Locale.US, "%.2f %s", it, hrsUnit) } ?: "--")
        }
        "trip_auto_max_rpm" -> {
            val rpm by canViewModel.tripMaxRpm.collectAsStateWithLifecycle()
            ResolvedMetricValue(rpm?.let { "${it.roundToInt()} $rpmUnit" } ?: "--")
        }
        "trip_auto_max_engine_temp" -> {
            val t by canViewModel.tripMaxEngineTemp.collectAsStateWithLifecycle()
            val col = when {
                t == null -> null
                t!! >= 108f -> critText
                t!! >= 98f -> warnText
                else -> null
            }
            ResolvedMetricValue(t?.let { "${it.roundToInt()}°C" } ?: "--", accentColor = col)
        }
        "trip_auto_max_gearbox_temp" -> {
            val t by canViewModel.tripMaxGearboxTemp.collectAsStateWithLifecycle()
            val col = when {
                t == null -> null
                t!! >= 110 -> critText
                t!! >= 95 -> warnText
                else -> null
            }
            ResolvedMetricValue(t?.let { "${it}°C" } ?: "--", accentColor = col)
        }
        "trip_auto_start_time" -> {
            val ts by canViewModel.tripStartTimestampMs.collectAsStateWithLifecycle()
            val text = if (ts > 0L) {
                SimpleDateFormat("HH:mm", Locale.US).format(Date(ts))
            } else "--"
            ResolvedMetricValue(text)
        }

        // 2. Manual Trip B & Total
        "trip_b_distance" -> {
            val d by canViewModel.manualTripDistanceKm.collectAsStateWithLifecycle()
            ResolvedMetricValue(d?.let { String.format(Locale.US, "%.1f %s", it, km) } ?: "--")
        }
        "trip_b_duration" -> {
            val sec by canViewModel.manualTripDurationSeconds.collectAsStateWithLifecycle()
            ResolvedMetricValue(formatDurationHhMmSs(sec))
        }
        "trip_b_avg_speed" -> {
            val v by canViewModel.manualTripAverageSpeedKmh.collectAsStateWithLifecycle()
            ResolvedMetricValue(v?.let { String.format(Locale.US, "%.1f %s", it, kmh) } ?: "--")
        }
        "trip_b_max_speed" -> {
            val v by canViewModel.manualTripMaxSpeedKmh.collectAsStateWithLifecycle()
            ResolvedMetricValue(v?.let { "${it.roundToInt()} $kmh" } ?: "--")
        }
        "trip_b_fuel_consumed" -> {
            val l by canViewModel.manualTripFuelConsumedLiters.collectAsStateWithLifecycle()
            ResolvedMetricValue(l?.let { String.format(Locale.US, "%.2f %s", it, litersUnit) } ?: "--")
        }
        "trip_b_cost" -> {
            val l by canViewModel.manualTripFuelConsumedLiters.collectAsStateWithLifecycle()
            val price = LauncherAppConfigStore.fuelPriceRub(context)
            ResolvedMetricValue(l?.let { "${(it * price).roundToInt()} $rubShort" } ?: "--")
        }
        "odometer" -> {
            val odo by canViewModel.odometer.collectAsStateWithLifecycle()
            ResolvedMetricValue(odo?.let { "$it $km" } ?: "--")
        }
        "to_maintenance" -> {
            val d by canViewModel.distanceToNextMaintenance.collectAsStateWithLifecycle()
            val col = if (d != null && d!! < 500u) warnText else null
            ResolvedMetricValue(
                valueText = d?.let { "$it $km" } ?: "--",
                accentColor = col,
                progressFraction = d?.let { (it.toFloat() / 10000f).coerceIn(0f, 1f) },
            )
        }
        "overall_avg_fuel" -> {
            val f by canViewModel.averageFuelConsumption.collectAsStateWithLifecycle()
            ResolvedMetricValue(
                valueText = f?.let { String.format(Locale.US, "%.1f %s", it, l100) } ?: "--",
                progressFraction = f?.let { (it / 20f).coerceIn(0f, 1f) },
            )
        }
        "total_motor_hours" -> {
            val tbmRepo = remember(context) { TbmRepositoryProvider.get(context) }
            val mh by tbmRepo.motorHours.collectAsStateWithLifecycle()
            ResolvedMetricValue(mh?.let { String.format(Locale.US, "%.1f %s", it, hrsUnit) } ?: "--")
        }

        // 3. Dynamics
        "speed" -> {
            val s by canViewModel.carSpeed.collectAsStateThrottled1FpsWithLifecycle()
            ResolvedMetricValue(
                valueText = s?.let { "${it.roundToInt()} $kmh" } ?: "--",
                progressFraction = s?.let { (it / 200f).coerceIn(0f, 1f) },
            )
        }
        "speed_accurate" -> {
            val s by canViewModel.carSpeedAccurate.collectAsStateThrottled1FpsWithLifecycle()
            ResolvedMetricValue(
                valueText = s?.let { "${it.roundToInt()} $kmh" } ?: "--",
                progressFraction = s?.let { (it / 200f).coerceIn(0f, 1f) },
            )
        }
        "rpm" -> {
            val rpm by canViewModel.engineRPM.collectAsStateThrottled1FpsWithLifecycle()
            val col = if (rpm != null && rpm!! >= 5500f) critText else null
            ResolvedMetricValue(
                valueText = rpm?.let { "${it.roundToInt()} $rpmUnit" } ?: "--",
                accentColor = col,
                progressFraction = rpm?.let { (it / 6500f).coerceIn(0f, 1f) },
            )
        }
        "gear" -> {
            val mode by canViewModel.gearBoxMode.collectAsStateWithLifecycle()
            val gear by canViewModel.gearBoxCurrentGear.collectAsStateWithLifecycle()
            val txt = when {
                mode.isNotBlank() && gear != null && gear!! > 0 -> "$mode$gear"
                mode.isNotBlank() -> mode
                gear != null -> "$gear"
                else -> "--"
            }
            ResolvedMetricValue(txt)
        }
        "drive_mode" -> {
            val dmRaw by UniversalCanRepository.carSettingsDriveMode.collectAsStateWithLifecycle()
            val dmWet by UniversalCanRepository.carSettingsDriveMode6dctWet.collectAsStateWithLifecycle()
            val gbDm by canViewModel.gearBoxDriveMode.collectAsStateWithLifecycle()
            val is6Dct by canViewModel.is6DctGearbox.collectAsStateWithLifecycle()
            val label = resolveDriveModeDisplayLabel(dmRaw, dmWet, gbDm, is6Dct)
            ResolvedMetricValue(label.ifBlank { "--" })
        }
        "steer_angle" -> {
            val ang by canViewModel.steerAngle.collectAsStateThrottled1FpsWithLifecycle()
            ResolvedMetricValue(ang?.let { "${it.roundToInt()}$degUnit" } ?: "--")
        }
        "brake_force" -> {
            val bf by canViewModel.breakingForce.collectAsStateThrottled1FpsWithLifecycle()
            ResolvedMetricValue(
                valueText = bf?.let { "${it}%" } ?: "--",
                progressFraction = bf?.let { (it.toFloat() / 100f).coerceIn(0f, 1f) },
            )
        }
        "cruise_speed" -> {
            val cs by canViewModel.cruiseSetSpeed.collectAsStateWithLifecycle()
            val txt = if (cs != null && cs!! > 0u) "$cs $kmh" else "--"
            ResolvedMetricValue(txt, accentColor = if (cs != null && cs!! > 0u) okText else null)
        }

        // 4. Fuel & Range
        "instant_fuel" -> {
            val f by canViewModel.currentFuelConsumption.collectAsStateThrottled1FpsWithLifecycle()
            ResolvedMetricValue(
                valueText = f?.let { String.format(Locale.US, "%.1f %s", it, l100) } ?: "--",
                progressFraction = f?.let { (it / 25f).coerceIn(0f, 1f) },
            )
        }
        "range_km" -> {
            val d by canViewModel.distanceToFuelEmpty.collectAsStateWithLifecycle()
            val col = when {
                d == null -> null
                d!! < 50u -> critText
                d!! < 100u -> warnText
                else -> null
            }
            ResolvedMetricValue(
                valueText = d?.let { "$it $km" } ?: "--",
                accentColor = col,
                progressFraction = d?.let { (it.toFloat() / 650f).coerceIn(0f, 1f) },
            )
        }
        "fuel_liters" -> {
            val l by canViewModel.fuelLevelCalibratedLitersActual.collectAsStateWithLifecycle()
            val cap = LauncherAppConfigStore.fuelTankCapacityLiters(context)
            ResolvedMetricValue(
                valueText = l?.let { String.format(Locale.US, "%.1f %s", it, litersUnit) } ?: "--",
                accentColor = if (l != null && l!! < 8f) critText else null,
                progressFraction = l?.let { (it / cap).coerceIn(0f, 1f) },
            )
        }
        "fuel_percent" -> {
            val p by canViewModel.fuelLevelPercentageFiltered.collectAsStateWithLifecycle()
            ResolvedMetricValue(
                valueText = p?.let { "$it%" } ?: "--",
                accentColor = if (p != null && p!! <= 15u) critText else null,
                progressFraction = p?.let { (it.toFloat() / 100f).coerceIn(0f, 1f) },
            )
        }
        "fuel_free_tank" -> {
            val l by canViewModel.fuelLevelCalibratedLitersActual.collectAsStateWithLifecycle()
            val cap = LauncherAppConfigStore.fuelTankCapacityLiters(context)
            val free = l?.let { (cap - it).coerceAtLeast(0f) }
            ResolvedMetricValue(free?.let { String.format(Locale.US, "%.1f %s", it, litersUnit) } ?: "--")
        }

        // 5. Temps, Battery & Climate
        "battery_voltage" -> {
            val v by canViewModel.voltage.collectAsStateWithLifecycle()
            val col = when {
                v == null -> null
                v!! < 11.8f -> critText
                v!! < 12.2f -> warnText
                v!! >= 13.2f -> okText
                else -> null
            }
            ResolvedMetricValue(
                valueText = v?.let { String.format(Locale.US, "%.1f %s", it, voltUnit) } ?: "--",
                accentColor = col,
                progressFraction = v?.let { ((it - 11.0f) / 4.0f).coerceIn(0f, 1f) },
            )
        }
        "engine_temp" -> {
            val t by canViewModel.engineTemperature.collectAsStateWithLifecycle()
            val col = when {
                t == null -> null
                t!! >= 108f -> critText
                t!! >= 98f -> warnText
                t!! < 50f -> Color(0xFF38BDF8)
                else -> okText
            }
            ResolvedMetricValue(
                valueText = t?.let { "${it.roundToInt()}°C" } ?: "--",
                accentColor = col,
                progressFraction = t?.let { ((it - 20f) / 100f).coerceIn(0f, 1f) },
            )
        }
        "gearbox_temp" -> {
            val t by canViewModel.gearBoxOilTemperature.collectAsStateWithLifecycle()
            val col = when {
                t == null -> null
                t!! >= 110 -> critText
                t!! >= 95 -> warnText
                else -> okText
            }
            ResolvedMetricValue(
                valueText = t?.let { "${it}°C" } ?: "--",
                accentColor = col,
                progressFraction = t?.let { ((it - 20f) / 100f).coerceIn(0f, 1f) },
            )
        }
        "outside_temp" -> {
            val t by canViewModel.outsideTemperature.collectAsStateWithLifecycle()
            ResolvedMetricValue(t?.let { "${it.roundToInt()}°C" } ?: "--")
        }
        "cabin_temp" -> {
            val t by canViewModel.insideTemperature.collectAsStateWithLifecycle()
            ResolvedMetricValue(t?.let { "${it.roundToInt()}°C" } ?: "--")
        }
        "climate_driver_temp" -> {
            val t by canViewModel.climateSetTemperature1.collectAsStateWithLifecycle()
            ResolvedMetricValue(t?.let { formatHvacSetTempAnnotated(it).text } ?: "--")
        }
        "climate_pass_temp" -> {
            val t by canViewModel.climateSetTemperature2.collectAsStateWithLifecycle()
            ResolvedMetricValue(t?.let { formatHvacSetTempAnnotated(it).text } ?: "--")
        }
        "pm25_inside" -> {
            val pm by canViewModel.insideAirQuality.collectAsStateWithLifecycle()
            val col = when {
                pm == null -> null
                pm!! > 75u -> critText
                pm!! > 35u -> warnText
                else -> okText
            }
            ResolvedMetricValue(pm?.toString() ?: "--", accentColor = col)
        }
        "pm25_outside" -> {
            val pm by canViewModel.outsideAirQuality.collectAsStateWithLifecycle()
            ResolvedMetricValue(pm?.toString() ?: "--")
        }

        // 6. Tires & System
        "tpms_fl", "tpms_fr", "tpms_rl", "tpms_rr" -> {
            val wp by canViewModel.wheelsPressure.collectAsStateWithLifecycle()
            val wt by canViewModel.wheelsTemperature.collectAsStateWithLifecycle()
            val p = when (key) {
                "tpms_fl" -> wp.wheel1
                "tpms_fr" -> wp.wheel2
                "tpms_rl" -> wp.wheel3
                else -> wp.wheel4
            }
            val t = when (key) {
                "tpms_fl" -> wt.wheel1
                "tpms_fr" -> wt.wheel2
                "tpms_rl" -> wt.wheel3
                else -> wt.wheel4
            }
            val thr = LauncherAppConfigStore.tirePressureLowThreshold(context)
            val col = when {
                p == null -> null
                p < thr -> critText
                p < thr + 0.15f -> warnText
                else -> okText
            }
            val pText = p?.let { String.format(Locale.US, "%.1f %s", it, barUnit) } ?: "--"
            val tText = t?.let { " · ${it.roundToInt()}°" } ?: ""
            ResolvedMetricValue(if (p != null) "$pText$tText" else "--", accentColor = col)
        }
        "tpms_max_temp" -> {
            val wt by canViewModel.wheelsTemperature.collectAsStateWithLifecycle()
            val maxT = listOfNotNull(wt.wheel1, wt.wheel2, wt.wheel3, wt.wheel4).maxOrNull()
            val col = if (maxT != null && maxT >= 60f) warnText else null
            ResolvedMetricValue(maxT?.let { "${it.roundToInt()}°C" } ?: "--", accentColor = col)
        }
        "modem_signal" -> {
            val net by TboxRepository.netState.collectAsStateWithLifecycle()
            val tboxConn by TboxRepository.tboxConnected.collectAsStateWithLifecycle()
            val tbmRepo = remember(context) { TbmRepositoryProvider.get(context) }
            val tbmNet by tbmRepo.modemNetStatus.collectAsStateWithLifecycle()
            val tbmLvl by tbmRepo.modemSignalLevel.collectAsStateWithLifecycle()
            val status = if (tboxConn && net.netStatus.isNotBlank()) net.netStatus else tbmNet.orEmpty()
            val level = if (tboxConn) net.signalLevel else (tbmLvl ?: 0)
            ResolvedMetricValue(
                valueText = if (status.isNotBlank()) "$status ($level/4)" else "--",
                accentColor = if (level >= 3) okText else if (level == 0) critText else null,
            )
        }
        "gps_satellites" -> {
            val loc by TboxRepository.locValues.collectAsStateWithLifecycle()
            val tboxConn by TboxRepository.tboxConnected.collectAsStateWithLifecycle()
            val tbmRepo = remember(context) { TbmRepositoryProvider.get(context) }
            val usedTbm by tbmRepo.geoSatellitesUsed.collectAsStateWithLifecycle()
            val visTbm by tbmRepo.geoSatellitesVisible.collectAsStateWithLifecycle()
            val used = if (tboxConn) loc.usingSatellites else (usedTbm ?: 0)
            val vis = if (tboxConn) loc.visibleSatellites else (visTbm ?: 0)
            ResolvedMetricValue(
                valueText = "$used/$vis",
                accentColor = if (used >= 5) okText else if (used == 0) critText else warnText,
            )
        }
        "wpc_status" -> {
            val wpc by UniversalCanRepository.wpcStatus.collectAsStateWithLifecycle()
            val txt = when (wpc?.chargStatus) {
                2 -> "⚡ ${wpc?.superFastCharge?.let { if (it > 0) "Fast" else "ON" } ?: "ON"}"
                1 -> "Standby"
                3 -> "Done"
                else -> "OFF"
            }
            ResolvedMetricValue(txt, accentColor = if (wpc?.chargStatus == 2) okText else null)
        }
        "nav_eta" -> {
            val nav by YandexNavRepository.state.collectAsStateWithLifecycle()
            ResolvedMetricValue(nav.arrivalTime?.takeIf { nav.isNavigating && it.isNotBlank() } ?: "--")
        }
        "nav_remaining_dist" -> {
            val nav by YandexNavRepository.state.collectAsStateWithLifecycle()
            ResolvedMetricValue(nav.remainingDistance?.takeIf { nav.isNavigating && it.isNotBlank() } ?: "--")
        }
        else -> ResolvedMetricValue("--")
    }
}

private fun formatDurationHhMmSs(totalSec: Long): String {
    val safe = totalSec.coerceAtLeast(0L)
    val h = safe / 3600L
    val m = (safe % 3600L) / 60L
    val s = safe % 60L
    return if (h > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", h, m, s)
    } else {
        String.format(Locale.US, "%02d:%02d", m, s)
    }
}

@Composable
private fun LauncherStandardVehicleStatusWidget(
    spanX: Int,
    textScale: Float,
    cornerRadiusDp: androidx.compose.ui.unit.Dp,
    interactive: Boolean,
    animatePulse: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val status = rememberVehicleHealthStatus()
    val pulseAlphaState = rememberSyncedPulseState(
        active = animatePulse && status == LauncherVehicleHealthStatus.Error,
        initialValue = 1.0f,
        targetValue = 0.25f,
        durationMillis = 450,
        easing = LinearEasing,
        tickDivisor = 1,
    )
    val (statusLabel, labelColor) = when (status) {
        LauncherVehicleHealthStatus.Ok -> "Good" to LauncherColors.LeftTextPrimary
        LauncherVehicleHealthStatus.Warning -> "Warning" to Color(0xFFF59E0B)
        LauncherVehicleHealthStatus.Error -> "Error" to Color(0xFFEF4444)
    }

    BoxWithConstraints(
        modifier = modifier
            .then(if (interactive) Modifier.clickable(onClick = onClick) else Modifier)
            .graphicsLayer { alpha = pulseAlphaState.value },
        contentAlignment = Alignment.Center,
    ) {
        val expanded = spanX >= 2 || maxWidth >= maxHeight * 1.45f
        if (expanded) {
            val horizPad = resolveCornerSafeHorizontalPaddingDp(
                cornerRadiusDp = cornerRadiusDp.value,
                baseHorizontalPaddingDp = 10f,
                verticalPaddingDp = 8f,
                maxHeightDp = maxHeight.value,
            ).dp
            val iconSize = (26f * textScale.coerceIn(0.8f, 1.35f))
                .coerceAtMost((maxHeight.value * 0.56f).coerceAtLeast(18f))
                .dp
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = horizPad, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LauncherStandardVehicleStatusIcon(
                    status = status,
                    iconSize = iconSize,
                )
                Text(
                    text = statusLabel,
                    color = labelColor,
                    fontSize = (14f * textScale).sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        } else {
            val iconSize = minOf(28.dp, (minOf(maxWidth, maxHeight) * 0.58f).coerceAtLeast(18.dp))
            LauncherStandardVehicleStatusIcon(
                status = status,
                iconSize = iconSize,
            )
        }
    }
}

@Composable
private fun LauncherStandardVehicleStatusIcon(
    status: LauncherVehicleHealthStatus,
    iconSize: androidx.compose.ui.unit.Dp,
) {
    when (status) {
        LauncherVehicleHealthStatus.Ok -> {
            Icon(
                painter = painterResource(R.drawable.ic_status_checked),
                contentDescription = "Good",
                modifier = Modifier.size(iconSize),
                tint = Color(0xFF22C55E),
            )
        }
        LauncherVehicleHealthStatus.Warning -> {
            Icon(
                painter = painterResource(R.drawable.ic_status_warning),
                contentDescription = "Warning",
                modifier = Modifier.size(iconSize),
                tint = Color.Unspecified,
            )
        }
        LauncherVehicleHealthStatus.Error -> {
            Icon(
                painter = painterResource(R.drawable.ic_status_error),
                contentDescription = "Error",
                modifier = Modifier.size(iconSize),
                tint = Color.Unspecified,
            )
        }
    }
}

@Composable
private fun LauncherStandardOdometerWidget(
    canViewModel: CanDataViewModel,
    spanX: Int,
    textScale: Float,
    cornerRadiusDp: androidx.compose.ui.unit.Dp,
    interactive: Boolean,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val tbmRepository = remember(context) { TbmRepositoryProvider.get(context) }
    val odometer by canViewModel.odometer.collectAsStateWithLifecycle()
    val activeTripDistanceKm by tbmRepository.activeTripDistanceKm.collectAsStateWithLifecycle()
    val localTripDistanceKm by canViewModel.localTripDistanceKm.collectAsStateWithLifecycle()
    val displayTripDistanceKm = activeTripDistanceKm ?: localTripDistanceKm

    val unitKm = stringResource(R.string.unit_km)
    val odometerValue = odometer?.let { "${valueToString(it, 0)} $unitKm" } ?: "—"
    val tripValue = displayTripDistanceKm?.let { "${valueToString(it, 1)} $unitKm" } ?: "—"

    LauncherStandardTwoMetricCard(
        leftLabel = stringResource(R.string.launcher_metric_total_distance),
        leftValue = odometerValue,
        rightLabel = stringResource(R.string.launcher_metric_trip_distance),
        rightValue = tripValue,
        compact = spanX <= 2,
        textScale = textScale,
        cornerRadiusDp = cornerRadiusDp,
        modifier = modifier.then(
            if (interactive) {
                Modifier.pointerInput(Unit) {
                    detectTapGestures(
                        onDoubleTap = { CanDataRepository.resetLocalTripDistance() },
                    )
                }
            } else {
                Modifier
            },
        ),
    )
}

@Composable
private fun LauncherStandardFuelWidget(
    canViewModel: CanDataViewModel,
    spanX: Int,
    textScale: Float,
    cornerRadiusDp: androidx.compose.ui.unit.Dp,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val tbmRepository = remember(context) { TbmRepositoryProvider.get(context) }
    val distanceToFuelEmpty by canViewModel.distanceToFuelEmpty.collectAsStateWithLifecycle()
    val fuelLiters by tbmRepository.fuelLiters.collectAsStateWithLifecycle()
    val fuelLevelCalibratedLitersActual by canViewModel.fuelLevelCalibratedLitersActual.collectAsStateWithLifecycle()
    val fuelLevelCalibratedLiters by canViewModel.fuelLevelCalibratedLiters.collectAsStateWithLifecycle()
    val fuelPctFiltered by canViewModel.fuelLevelPercentageFiltered.collectAsStateWithLifecycle()
    val fuelPctRaw by canViewModel.fuelLevelPercentage.collectAsStateWithLifecycle()
    val cruisePresetsRevision by LauncherAppConfigStore.cruisePresetsRevisionFlow.collectAsStateWithLifecycle()
    val tankCapacityLiters = remember(context, cruisePresetsRevision) {
        LauncherAppConfigStore.fuelTankCapacityLiters(context)
    }

    val usedFuelLiters = fuelLiters
        ?: fuelLevelCalibratedLitersActual
        ?: fuelLevelCalibratedLiters
        ?: (fuelPctFiltered ?: fuelPctRaw)?.let { tankCapacityLiters * (it.toFloat() / 100.0f) }
    val freeTankLiters = usedFuelLiters?.let { (tankCapacityLiters - it).coerceIn(0.0f, tankCapacityLiters) }

    val rangeValue = distanceToFuelEmpty?.let { "${valueToString(it, 0)} ${stringResource(R.string.unit_km)}" } ?: "—"
    val freeTankValue = freeTankLiters?.let { "${valueToString(it, 1)} ${stringResource(R.string.unit_liter)}" } ?: "—"

    LauncherStandardTwoMetricCard(
        leftLabel = stringResource(R.string.launcher_metric_range),
        leftValue = rangeValue,
        rightLabel = stringResource(R.string.launcher_metric_free_tank),
        rightValue = freeTankValue,
        compact = spanX <= 2,
        textScale = textScale,
        cornerRadiusDp = cornerRadiusDp,
        modifier = modifier,
    )
}

@Composable
private fun LauncherStandardTemperatureWidget(
    canViewModel: CanDataViewModel,
    spanX: Int,
    textScale: Float,
    cornerRadiusDp: androidx.compose.ui.unit.Dp,
    modifier: Modifier = Modifier,
) {
    val insideTemp by canViewModel.insideTemperature.collectAsStateWithLifecycle()
    val outsideTemp by canViewModel.outsideTemperature.collectAsStateWithLifecycle()

    val cabinTemp = insideTemp?.let { "${valueToString(it, 1)}°" } ?: "—"
    val outTemp = outsideTemp?.let { "${valueToString(it, 1)}°" } ?: "—"

    LauncherStandardTwoMetricCard(
        leftLabel = stringResource(R.string.launcher_metric_cabin),
        leftValue = cabinTemp,
        rightLabel = stringResource(R.string.launcher_metric_outside),
        rightValue = outTemp,
        compact = spanX <= 2,
        textScale = textScale,
        cornerRadiusDp = cornerRadiusDp,
        modifier = modifier,
    )
}

@Composable
private fun LauncherStandardTwoMetricCard(
    leftLabel: String,
    leftValue: String,
    rightLabel: String,
    rightValue: String,
    compact: Boolean,
    textScale: Float,
    cornerRadiusDp: androidx.compose.ui.unit.Dp,
    modifier: Modifier = Modifier,
) {
    val labelColor = LauncherColors.LeftTextSecondary
    val valueColor = LauncherColors.LeftTextPrimary
    val labelSize = (10f * textScale).sp
    val valueSize = (14f * textScale).sp
    val labelStyle = MaterialTheme.typography.tboxCaption.copy(
        fontSize = labelSize,
        lineHeight = (12f * textScale).sp,
        platformStyle = PlatformTextStyle(includeFontPadding = false),
    )
    val valueStyle = LocalTextStyle.current.copy(
        fontSize = valueSize,
        lineHeight = (17f * textScale).sp,
        fontWeight = FontWeight.Medium,
        platformStyle = PlatformTextStyle(includeFontPadding = false),
    )
    val baseHorizPad = if (compact) 8f else 10f

    BoxWithConstraints(
        modifier = modifier,
        contentAlignment = Alignment.Center,
    ) {
        val horizPad = resolveCornerSafeHorizontalPaddingDp(
            cornerRadiusDp = cornerRadiusDp.value,
            baseHorizontalPaddingDp = baseHorizPad,
            verticalPaddingDp = 8f,
            maxHeightDp = maxHeight.value,
        ).dp
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = horizPad),
            horizontalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
                horizontalAlignment = Alignment.Start,
            ) {
                // Free height rhythm: 30% above the label, 40% between the lines, 30% below.
                Spacer(modifier = Modifier.weight(3f))
                Text(
                    text = leftLabel,
                    style = labelStyle,
                    color = labelColor,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.weight(4f))
                Text(
                    text = leftValue,
                    style = valueStyle,
                    color = valueColor,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.weight(3f))
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
                horizontalAlignment = Alignment.End,
            ) {
                Spacer(modifier = Modifier.weight(3f))
                Text(
                    text = rightLabel,
                    style = labelStyle,
                    color = labelColor,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.End,
                )
                Spacer(modifier = Modifier.weight(4f))
                Text(
                    text = rightValue,
                    style = valueStyle,
                    color = valueColor,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.End,
                )
                Spacer(modifier = Modifier.weight(3f))
            }
        }
    }
}

@Composable
private fun LauncherStandardSettingsWidget(
    textScale: Float,
    cornerRadiusDp: androidx.compose.ui.unit.Dp,
    interactive: Boolean,
    floatingUiEnabled: Boolean,
    surfaceAlpha: Float,
    onActionLaunched: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val isDark = LauncherThemeState.darkTheme
    val valueColor = LauncherColors.LeftTextPrimary
    val btnBg = resolveRightPanelTopWidgetButtonBgColor(
        floatingUiEnabled = floatingUiEnabled,
        isDarkTheme = isDark,
        surfaceAlpha = surfaceAlpha,
    )
    val btnBorder = if (isDark) {
        LauncherColors.TextMuted.copy(alpha = 0.35f)
    } else {
        Color.Black.copy(alpha = 0.20f)
    }

    BoxWithConstraints(
        modifier = modifier,
        contentAlignment = Alignment.Center,
    ) {
        val isVerticalStrip = maxHeight > maxWidth * 1.8f
        val squareGridMode = !isVerticalStrip && maxHeight >= maxWidth * 0.72f
        val minSide = minOf(maxWidth, maxHeight)
        if (squareGridMode) {
            val basePad = (minSide * 0.08f).coerceIn(4.dp, 16.dp)
            val padH = resolveCornerSafeHorizontalPaddingDp(
                cornerRadiusDp = cornerRadiusDp.value,
                baseHorizontalPaddingDp = basePad.value,
                verticalPaddingDp = basePad.value,
                maxHeightDp = maxHeight.value,
            ).dp
            val gap = (minSide * 0.08f).coerceIn(4.dp, 16.dp)
            val btnSize = minOf(
                (maxWidth - padH * 2f - gap) / 2f,
                (maxHeight - basePad * 2f - gap) / 2f,
            ).coerceAtLeast(12.dp)
            val iconSize = btnSize * 0.48f
            val dclFontSize = (btnSize.value * 0.25f * textScale)
                .coerceIn(7f, btnSize.value * 0.44f)
                .sp

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = padH, vertical = basePad),
                verticalArrangement = Arrangement.spacedBy(gap, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(gap, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LauncherStandardSettingsCircleButton(
                        btnSize = btnSize,
                        btnBg = btnBg,
                        btnBorder = btnBorder,
                        interactive = interactive,
                        onClick = {
                            onActionLaunched()
                            launchLauncherAppEmbedded(context, "com.mengbo.carsettings")
                        },
                    ) {
                        Image(
                            painter = painterResource(R.drawable.ic_widget_settings_car),
                            contentDescription = stringResource(R.string.launcher_settings_car_btn),
                            modifier = Modifier.size(iconSize),
                            colorFilter = ColorFilter.tint(valueColor),
                        )
                    }
                    LauncherStandardSettingsCircleButton(
                        btnSize = btnSize,
                        btnBg = btnBg,
                        btnBorder = btnBorder,
                        interactive = interactive,
                        onClick = {
                            onActionLaunched()
                            launchLauncherAppEmbedded(context, "com.mengbo.systemsettings")
                        },
                    ) {
                        Image(
                            painter = painterResource(R.drawable.ic_widget_settings_system),
                            contentDescription = stringResource(R.string.launcher_settings_system_btn),
                            modifier = Modifier.size(iconSize),
                            colorFilter = ColorFilter.tint(valueColor),
                        )
                    }
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(gap, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LauncherStandardSettingsCircleButton(
                        btnSize = btnSize,
                        btnBg = btnBg,
                        btnBorder = btnBorder,
                        interactive = interactive,
                        onClick = {
                            onActionLaunched()
                            launchVehicleSettingsWindow(context)
                        },
                    ) {
                        Text(
                            text = "DCL",
                            color = valueColor,
                            fontSize = dclFontSize,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                    LauncherStandardSettingsCircleButton(
                        btnSize = btnSize,
                        btnBg = btnBg,
                        btnBorder = btnBorder,
                        interactive = interactive,
                        onClick = {
                            onActionLaunched()
                            launchAndroidSettings(context)
                        },
                    ) {
                        Image(
                            painter = painterResource(R.drawable.ic_widget_settings_android),
                            contentDescription = stringResource(R.string.launcher_settings_android_btn),
                            modifier = Modifier.size(iconSize),
                            colorFilter = ColorFilter.tint(valueColor),
                        )
                    }
                }
            }
        } else if (isVerticalStrip) {
            val padH = 4.dp
            val padV = resolveCornerSafeHorizontalPaddingDp(
                cornerRadiusDp = cornerRadiusDp.value,
                baseHorizontalPaddingDp = 6f,
                verticalPaddingDp = padH.value,
                maxHeightDp = maxWidth.value,
            ).dp
            val gap = (minSide * 0.08f).coerceIn(4.dp, 12.dp)
            val btnSize = minOf(
                maxWidth - padH * 2f,
                (maxHeight - padV * 2f - gap * 3f) / 4f,
            ).coerceAtLeast(12.dp)
            val iconSize = btnSize * 0.48f
            val dclFontSize = (btnSize.value * 0.25f * textScale)
                .coerceIn(7f, btnSize.value * 0.44f)
                .sp

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = padH, vertical = padV),
                verticalArrangement = Arrangement.spacedBy(gap, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                LauncherStandardSettingsCircleButton(
                    btnSize = btnSize,
                    btnBg = btnBg,
                    btnBorder = btnBorder,
                    interactive = interactive,
                    onClick = {
                        onActionLaunched()
                        launchLauncherAppEmbedded(context, "com.mengbo.carsettings")
                    },
                ) {
                    Image(
                        painter = painterResource(R.drawable.ic_widget_settings_car),
                        contentDescription = stringResource(R.string.launcher_settings_car_btn),
                        modifier = Modifier.size(iconSize),
                        colorFilter = ColorFilter.tint(valueColor),
                    )
                }
                LauncherStandardSettingsCircleButton(
                    btnSize = btnSize,
                    btnBg = btnBg,
                    btnBorder = btnBorder,
                    interactive = interactive,
                    onClick = {
                        onActionLaunched()
                        launchLauncherAppEmbedded(context, "com.mengbo.systemsettings")
                    },
                ) {
                    Image(
                        painter = painterResource(R.drawable.ic_widget_settings_system),
                        contentDescription = stringResource(R.string.launcher_settings_system_btn),
                        modifier = Modifier.size(iconSize),
                        colorFilter = ColorFilter.tint(valueColor),
                    )
                }
                LauncherStandardSettingsCircleButton(
                    btnSize = btnSize,
                    btnBg = btnBg,
                    btnBorder = btnBorder,
                    interactive = interactive,
                    onClick = {
                        onActionLaunched()
                        launchVehicleSettingsWindow(context)
                    },
                ) {
                    Text(
                        text = "DCL",
                        color = valueColor,
                        fontSize = dclFontSize,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
                LauncherStandardSettingsCircleButton(
                    btnSize = btnSize,
                    btnBg = btnBg,
                    btnBorder = btnBorder,
                    interactive = interactive,
                    onClick = {
                        onActionLaunched()
                        launchAndroidSettings(context)
                    },
                ) {
                    Image(
                        painter = painterResource(R.drawable.ic_widget_settings_android),
                        contentDescription = stringResource(R.string.launcher_settings_android_btn),
                        modifier = Modifier.size(iconSize),
                        colorFilter = ColorFilter.tint(valueColor),
                    )
                }
            }
        } else {
            val padV = 6.dp
            val padH = resolveCornerSafeHorizontalPaddingDp(
                cornerRadiusDp = cornerRadiusDp.value,
                baseHorizontalPaddingDp = 4f,
                verticalPaddingDp = padV.value,
                maxHeightDp = maxHeight.value,
            ).dp
            val gap = (minSide * 0.08f).coerceIn(4.dp, 12.dp)
            val btnSize = minOf(
                maxHeight - padV * 2f,
                (maxWidth - padH * 2f - gap * 3f) / 4f,
            ).coerceAtLeast(12.dp)
            val iconSize = btnSize * 0.48f
            val dclFontSize = (btnSize.value * 0.25f * textScale)
                .coerceIn(7f, btnSize.value * 0.44f)
                .sp

            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = padH, vertical = padV),
                horizontalArrangement = Arrangement.spacedBy(gap, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LauncherStandardSettingsCircleButton(
                    btnSize = btnSize,
                    btnBg = btnBg,
                    btnBorder = btnBorder,
                    interactive = interactive,
                    onClick = {
                        onActionLaunched()
                        launchLauncherAppEmbedded(context, "com.mengbo.carsettings")
                    },
                ) {
                    Image(
                        painter = painterResource(R.drawable.ic_widget_settings_car),
                        contentDescription = stringResource(R.string.launcher_settings_car_btn),
                        modifier = Modifier.size(iconSize),
                        colorFilter = ColorFilter.tint(valueColor),
                    )
                }
                LauncherStandardSettingsCircleButton(
                    btnSize = btnSize,
                    btnBg = btnBg,
                    btnBorder = btnBorder,
                    interactive = interactive,
                    onClick = {
                        onActionLaunched()
                        launchLauncherAppEmbedded(context, "com.mengbo.systemsettings")
                    },
                ) {
                    Image(
                        painter = painterResource(R.drawable.ic_widget_settings_system),
                        contentDescription = stringResource(R.string.launcher_settings_system_btn),
                        modifier = Modifier.size(iconSize),
                        colorFilter = ColorFilter.tint(valueColor),
                    )
                }
                LauncherStandardSettingsCircleButton(
                    btnSize = btnSize,
                    btnBg = btnBg,
                    btnBorder = btnBorder,
                    interactive = interactive,
                    onClick = {
                        onActionLaunched()
                        launchVehicleSettingsWindow(context)
                    },
                ) {
                    Text(
                        text = "DCL",
                        color = valueColor,
                        fontSize = dclFontSize,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
                LauncherStandardSettingsCircleButton(
                    btnSize = btnSize,
                    btnBg = btnBg,
                    btnBorder = btnBorder,
                    interactive = interactive,
                    onClick = {
                        onActionLaunched()
                        launchAndroidSettings(context)
                    },
                ) {
                    Image(
                        painter = painterResource(R.drawable.ic_widget_settings_android),
                        contentDescription = stringResource(R.string.launcher_settings_android_btn),
                        modifier = Modifier.size(iconSize),
                        colorFilter = ColorFilter.tint(valueColor),
                    )
                }
            }
        }
    }
}

@Composable
private fun LauncherStandardSettingsCircleButton(
    btnSize: androidx.compose.ui.unit.Dp,
    btnBg: Color,
    btnBorder: Color,
    interactive: Boolean,
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(btnSize)
            .clip(CircleShape)
            .background(btnBg)
            .border(1.dp, btnBorder, CircleShape)
            .then(if (interactive) Modifier.clickable(onClick = onClick) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}
