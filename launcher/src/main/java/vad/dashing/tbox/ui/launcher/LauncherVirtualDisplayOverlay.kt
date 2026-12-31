package vad.dashing.tbox.ui.launcher

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.SurfaceTexture
import android.os.Build
import android.os.SystemClock
import android.util.Log
import android.view.MotionEvent
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.TextureView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import vad.dashing.tbox.DclLogRecorder
import vad.dashing.tbox.LastAppTracker
import vad.dashing.tbox.R
import vad.dashing.tbox.ui.LaunchableAppEntry
import vad.dashing.tbox.ui.rememberLaunchableAppEntries
import kotlin.math.roundToInt

/**
 * Renders active experimental Virtual Display surfaces inside the content row
 * (between top header bar and bottom dock/climate bar).
 *
 * - EMBEDDED: Primary VD over the right work zone (left ADAS panel remains interactive).
 * - FULL_WIDTH: Primary VD across the entire width between top and bottom bars.
 * - SPLIT: Primary VD (left pane) + Secondary VD (right pane) over the right work zone.
 * - FREE_WINDOW: Up to three movable/resizable VDs; the primary is newest/topmost, extras are
 *   previously shrunk free windows. Uncovered desktop stays interactive.
 * - HIDDEN: Renders nothing (displays stay alive with {@code setSurface(null)}).
 */
@Composable
internal fun LauncherVirtualDisplayOverlay(
    adasPanelVisible: Boolean,
    sidebarWidth: Dp,
    floatingUiEnabled: Boolean = false,
    suppressCornerMask: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val isDarkTheme = LauncherThemeState.darkTheme
    val cardBorderRevision by LauncherAppConfigStore.floatingUiCardBorderRevisionFlow
        .collectAsStateWithLifecycle()
    val cardBorderEnabled = remember(context, cardBorderRevision) {
        LauncherAppConfigStore.floatingUiCardBorder(context)
    }
    val cornersOverlayRevision by LauncherAppConfigStore.experimentalFloatingCornersOverlayRevisionFlow
        .collectAsStateWithLifecycle()
    val cornersGlesRevision by LauncherAppConfigStore.experimentalFloatingCornersGlesRevisionFlow
        .collectAsStateWithLifecycle()
    val roundingMode = remember(
        context,
        floatingUiEnabled,
        cornersOverlayRevision,
        cornersGlesRevision,
    ) {
        resolveFloatingCornerRoundingMode(
            floatingUiEnabled = floatingUiEnabled,
            overlayMaskEnabled = LauncherAppConfigStore.experimentalFloatingCornersOverlay(context),
            glesShaderEnabled = LauncherAppConfigStore.experimentalFloatingCornersGles(context),
        )
    }
    val floatingCornerRadiusRevision by LauncherAppConfigStore.floatingUiCornerRadiusRevisionFlow
        .collectAsStateWithLifecycle()
    val floatingCornerRadiusDp = remember(context, floatingCornerRadiusRevision) {
        LauncherAppConfigStore.floatingUiCornerRadiusDp(context)
    }
    val cornerRadius = remember(roundingMode, floatingCornerRadiusDp) {
        resolveFloatingCornerRadiusDp(roundingMode, floatingCornerRadiusDp)
    }
    val ambilightState = LocalLauncherAmbilightState.current
    val wallpaperDarkRevision by LauncherAppConfigStore.wallpaperDarkRevisionFlow
        .collectAsStateWithLifecycle()
    val wallpaperLightRevision by LauncherAppConfigStore.wallpaperLightRevisionFlow
        .collectAsStateWithLifecycle()
    val activeWallpaperRevision = if (isDarkTheme) wallpaperDarkRevision else wallpaperLightRevision
    val activeWallpaperUri = remember(context, isDarkTheme, activeWallpaperRevision) {
        if (isDarkTheme) {
            LauncherAppConfigStore.wallpaperDarkUri(context)
        } else {
            LauncherAppConfigStore.wallpaperLightUri(context)
        }
    }
    var crispWallpaperBitmap by remember { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(
        context,
        roundingMode,
        isDarkTheme,
        activeWallpaperUri,
        activeWallpaperRevision,
    ) {
        crispWallpaperBitmap = if (roundingMode == FloatingCornerRoundingMode.OVERLAY_MASK) {
            loadCornerMaskWallpaperBitmap(
                context = context,
                activeWallpaperUri = activeWallpaperUri,
                isDarkTheme = isDarkTheme,
            )
        } else {
            null
        }
    }
    // The corner mask owns its own crisp wallpaper snapshot. Reading the live Ambilight blur
    // bitmap here would recompose this whole overlay (all VD hosts) on every wall frame.
    val resolvedMaskBitmap = crispWallpaperBitmap
    val maskBitmapIsPreCropped = false
    val screenBoundsRect = ambilightState.screenBoundsState.value?.let { composeRect ->
        Rect(
            composeRect.left.roundToInt(),
            composeRect.top.roundToInt(),
            composeRect.right.roundToInt(),
            composeRect.bottom.roundToInt(),
        )
    }

    val state by LauncherVirtualDisplayManager.uiState.collectAsStateWithLifecycle()
    val screenOffShowing by LauncherScreenOffActivity.isShowingFlow.collectAsStateWithLifecycle()
    var hostBounds by remember { mutableStateOf<Rect?>(null) }
    val startPadding = when {
        state.mode == VirtualDisplayLayoutMode.FULL_WIDTH -> 0.dp
        adasPanelVisible -> sidebarWidth
        else -> 0.dp
    }
    val vdPadding = resolveFloatingVdPadding(
        floatingUiEnabled = floatingUiEnabled,
        mode = state.mode,
        adasPanelVisible = adasPanelVisible,
    )
    val startPaddingPx = with(density) { startPadding.toPx() }.roundToInt()
    val innerStartPx = with(density) { vdPadding.startDp.toPx() }.roundToInt()
    val innerTopPx = with(density) { vdPadding.topDp.toPx() }.roundToInt()
    val innerEndPx = with(density) { vdPadding.endDp.toPx() }.roundToInt()
    val innerBottomPx = with(density) { vdPadding.bottomDp.toPx() }.roundToInt()
    val splitGapPx = with(density) { vdPadding.splitGapDp.toPx() }.roundToInt()
    val floatingHalfGapPx = with(density) { FLOATING_CARD_HALF_GAP.toPx() }.roundToInt()
    val displayBounds = computeVdDisplayBounds(
        hostBounds = hostBounds,
        startPaddingPx = startPaddingPx,
        innerStartPx = innerStartPx,
        innerTopPx = innerTopPx,
        innerEndPx = innerEndPx,
        innerBottomPx = innerBottomPx,
    )
    SideEffect {
        if (screenOffShowing) {
            LauncherVirtualDisplaySplitHandleOverlay.hide()
            LauncherVirtualDisplayFreeWindowHandleOverlay.hide()
            LauncherVirtualDisplayProgramWindowCloseOverlay.hideAll()
            LauncherVirtualDisplayCornerMaskOverlay.hideAll()
        } else {
            if (displayBounds != null && state.mode == VirtualDisplayLayoutMode.FREE_WINDOW) {
                LauncherVirtualDisplayManager.updateFreeWindowWorkArea(
                    workWidth = displayBounds.width(),
                    workHeight = displayBounds.height(),
                )
            }
            val liveState = LauncherVirtualDisplayManager.uiState.value
            LauncherVirtualDisplaySplitHandleOverlay.update(
                context = context,
                state = liveState,
                hostBounds = displayBounds,
                splitGapPx = splitGapPx,
                floatingUiEnabled = floatingUiEnabled,
                screenBounds = hostBounds,
                floatingHalfGapPx = floatingHalfGapPx,
            )
            LauncherVirtualDisplayFreeWindowHandleOverlay.update(
                context = context,
                state = liveState,
                workAreaBounds = displayBounds,
            )
            if (!liveState.hasAnyVisible ||
                roundingMode != FloatingCornerRoundingMode.OVERLAY_MASK ||
                suppressCornerMask
            ) {
                LauncherVirtualDisplayCornerMaskOverlay.hideAll()
            }
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            LauncherVirtualDisplaySplitHandleOverlay.hide()
            LauncherVirtualDisplayFreeWindowHandleOverlay.hide()
            LauncherVirtualDisplayProgramWindowCloseOverlay.hideAll()
            LauncherVirtualDisplayCornerMaskOverlay.hideAll()
        }
    }
    if (!state.hasAnyVisible) return

    if (state.mode == VirtualDisplayLayoutMode.FREE_WINDOW) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .onGloballyPositioned { coordinates ->
                    val bounds = coordinates.boundsInWindow()
                    val next = Rect(
                        bounds.left.toInt(),
                        bounds.top.toInt(),
                        bounds.right.toInt(),
                        bounds.bottom.toInt(),
                    )
                    if (hostBounds != next) hostBounds = next
                }
                .padding(start = startPadding),
        ) {
            val workArea = displayBounds
            val (minWidthPx, minHeightPx) = resolveFreeWindowMinSizePx(density.density)
            if (workArea != null) {
                for (window in state.visibleFreeWindowEntries()) {
                    if (window.packageName.isBlank()) continue
                    val windowBounds = resolveFreeWindowBounds(
                        bounds = window.bounds,
                        workWidth = workArea.width(),
                        workHeight = workArea.height(),
                        minWidth = minWidthPx,
                        minHeight = minHeightPx,
                    ) ?: continue
                    key(window.slot) {
                        VirtualDisplaySurfaceHost(
                            slot = window.slot,
                            packageName = window.packageName,
                            floatingUiEnabled = floatingUiEnabled,
                            cardBorderEnabled = cardBorderEnabled,
                            cornerRadius = cornerRadius,
                            roundingMode = roundingMode,
                            isDarkTheme = isDarkTheme,
                            screenBounds = screenBoundsRect ?: hostBounds,
                            maskBitmap = resolvedMaskBitmap,
                            maskBitmapIsPreCropped = maskBitmapIsPreCropped,
                            suppressCornerMask = suppressCornerMask,
                            modifier = Modifier
                                .offset {
                                    IntOffset(
                                        x = innerStartPx + windowBounds.left,
                                        y = innerTopPx + windowBounds.top,
                                    )
                                }
                                .virtualDisplayFreeWindowPixels(
                                    width = windowBounds.width,
                                    height = windowBounds.height,
                                ),
                        )
                    }
                }
            }
        }
        return
    }

    val isSplit = state.mode == VirtualDisplayLayoutMode.SPLIT
    val maxExistingWeight = if (state.splitPickerVisible) 0.95f else 0.8f
    val existingWeight = if (isSplit) state.splitLeftRatio.coerceIn(0.2f, maxExistingWeight) else 1f
    val otherWeight = (1f - existingWeight).coerceAtLeast(0.05f)
    val pickerOnLeft = state.splitPickerVisible && state.splitPickerOnLeft
    val onPickerAppSelected: (LaunchableAppEntry) -> Unit = { app ->
        val currentPackage = state.primaryPackage
        if (currentPackage != null) {
            val currentApp = LaunchableAppEntry(currentPackage, currentPackage, null, null)
            if (pickerOnLeft) {
                launchSplitApps(
                    context = context,
                    left = app,
                    right = currentApp,
                    leftRatio = 1f - state.splitLeftRatio,
                )
            } else {
                launchSplitApps(
                    context = context,
                    left = currentApp,
                    right = app,
                    leftRatio = state.splitLeftRatio,
                )
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .onGloballyPositioned { coordinates ->
                val bounds = coordinates.boundsInWindow()
                val next = Rect(
                    bounds.left.toInt(),
                    bounds.top.toInt(),
                    bounds.right.toInt(),
                    bounds.bottom.toInt(),
                )
                if (hostBounds != next) hostBounds = next
            }
            .padding(start = startPadding),
    ) {
        if (floatingUiEnabled) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {},
                    ),
            )
        }
        Row(
            modifier = Modifier
                .fillMaxSize()
                .let { base ->
                    if (floatingUiEnabled) {
                        base.padding(
                            start = vdPadding.startDp,
                            top = vdPadding.topDp,
                            end = vdPadding.endDp,
                            bottom = vdPadding.bottomDp,
                        )
                    } else {
                        base.background(Color.Black)
                    }
                },
            horizontalArrangement = Arrangement.spacedBy(vdPadding.splitGapDp),
        ) {
            if (pickerOnLeft) {
                VirtualDisplaySplitPicker(
                    currentPackage = state.primaryPackage.orEmpty(),
                    floatingUiEnabled = floatingUiEnabled,
                    cardBorderEnabled = cardBorderEnabled,
                    cornerRadius = cornerRadius,
                    isDarkTheme = isDarkTheme,
                    modifier = Modifier
                        .weight(otherWeight)
                        .fillMaxHeight(),
                    onAppSelected = onPickerAppSelected,
                    onCancel = LauncherVirtualDisplayManager::cancelInteractiveSplit,
                )
            }
            key(state.primarySlot) {
                VirtualDisplaySurfaceHost(
                    slot = state.primarySlot,
                    packageName = state.primaryPackage,
                    floatingUiEnabled = floatingUiEnabled,
                    cardBorderEnabled = cardBorderEnabled,
                    cornerRadius = cornerRadius,
                    roundingMode = roundingMode,
                    isDarkTheme = isDarkTheme,
                    screenBounds = screenBoundsRect ?: hostBounds,
                    maskBitmap = resolvedMaskBitmap,
                    maskBitmapIsPreCropped = maskBitmapIsPreCropped,
                    suppressCornerMask = suppressCornerMask,
                    modifier = Modifier
                        .weight(existingWeight)
                        .fillMaxHeight(),
                )
            }
            if (isSplit) {
                if (state.splitPickerVisible) {
                    if (!pickerOnLeft) {
                        VirtualDisplaySplitPicker(
                            currentPackage = state.primaryPackage.orEmpty(),
                            floatingUiEnabled = floatingUiEnabled,
                            cardBorderEnabled = cardBorderEnabled,
                            cornerRadius = cornerRadius,
                            isDarkTheme = isDarkTheme,
                            modifier = Modifier
                                .weight(otherWeight)
                                .fillMaxHeight(),
                            onAppSelected = onPickerAppSelected,
                            onCancel = LauncherVirtualDisplayManager::cancelInteractiveSplit,
                        )
                    }
                } else {
                    key(state.secondarySlot) {
                        VirtualDisplaySurfaceHost(
                            slot = state.secondarySlot,
                            packageName = state.secondaryPackage,
                            floatingUiEnabled = floatingUiEnabled,
                            cardBorderEnabled = cardBorderEnabled,
                            cornerRadius = cornerRadius,
                            roundingMode = roundingMode,
                            isDarkTheme = isDarkTheme,
                            screenBounds = screenBoundsRect ?: hostBounds,
                            maskBitmap = resolvedMaskBitmap,
                            maskBitmapIsPreCropped = maskBitmapIsPreCropped,
                            suppressCornerMask = suppressCornerMask,
                            modifier = Modifier
                                .weight(otherWeight)
                                .fillMaxHeight(),
                        )
                    }
                }
            }
        }
    }
}

private fun Modifier.virtualDisplayFreeWindowPixels(width: Int, height: Int): Modifier =
    layout { measurable, constraints ->
        val w = width.coerceIn(0, constraints.maxWidth)
        val h = height.coerceIn(0, constraints.maxHeight)
        val placeable = measurable.measure(
            constraints.copy(
                minWidth = w,
                maxWidth = w,
                minHeight = h,
                maxHeight = h,
            ),
        )
        layout(w, h) {
            placeable.place(0, 0)
        }
    }

@Composable
private fun VirtualDisplaySplitPicker(
    currentPackage: String,
    floatingUiEnabled: Boolean,
    cardBorderEnabled: Boolean,
    cornerRadius: Dp,
    isDarkTheme: Boolean,
    onAppSelected: (LaunchableAppEntry) -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val apps = rememberLaunchableAppEntries()
    val homePackages = LauncherHomeStore.loadAllPagesItems(context)
        .filterIsInstance<LauncherHomeItem.App>()
        .mapTo(mutableSetOf()) { it.packageName }
    val appsByPackage = apps.filter {
        it.packageName in homePackages && it.packageName != currentPackage &&
            it.packageName != context.packageName
    }.distinctBy { it.packageName }.associateBy { it.packageName }
    val recentPackages = LauncherHistoryTracker.getHistory(context)
        .mapNotNull { (it as? LaunchedTarget.SingleApp)?.packageName }
        .asReversed()
    val candidates = sortVirtualDisplayPickerPackages(
        packages = appsByPackage.keys.toList(),
        launchCounts = LastAppTracker.launchCounts(context),
        recentPackages = recentPackages,
    ).mapNotNull(appsByPackage::get)
    Column(
        modifier = modifier
            .let { base ->
                if (floatingUiEnabled) {
                    base
                        .floatingCardDecoration(
                            isDarkTheme = isDarkTheme,
                            cardBackgroundColor = LauncherColors.SurfaceDark,
                            borderEnabled = cardBorderEnabled,
                            cornerRadius = cornerRadius,
                        )
                        .let {
                            if (cornerRadius > 0.dp) {
                                it.clip(RoundedCornerShape(cornerRadius))
                            } else {
                                it
                            }
                        }
                        .padding(10.dp)
                } else {
                    base
                        .background(LauncherColors.SurfaceDark)
                        .padding(10.dp)
                }
            },
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.launcher_vd_split_picker_title),
                color = LauncherColors.TextPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
            )
            TextButton(onClick = onCancel) {
                Text(
                    text = stringResource(R.string.action_close),
                    color = LauncherColors.AccentCyan,
                )
            }
        }
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            items(candidates, key = { it.packageName }) { app ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(LauncherColors.CardDark)
                        .clickable { onAppSelected(app) }
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (app.icon != null) {
                        Image(
                            bitmap = app.icon,
                            contentDescription = app.label,
                            modifier = Modifier.size(36.dp),
                            contentScale = ContentScale.Fit,
                        )
                    }
                    Text(
                        text = app.label,
                        color = LauncherColors.TextPrimary,
                        fontSize = 14.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
internal fun VirtualDisplaySurfaceHost(
    slot: VirtualDisplaySlot,
    packageName: String?,
    floatingUiEnabled: Boolean,
    cardBorderEnabled: Boolean,
    cornerRadius: Dp,
    roundingMode: FloatingCornerRoundingMode,
    isDarkTheme: Boolean,
    screenBounds: Rect?,
    maskBitmap: Bitmap?,
    maskBitmapIsPreCropped: Boolean,
    suppressCornerMask: Boolean,
    programWindowId: String? = null,
    holdUntilFirstRealFrame: Boolean = false,
    onFirstRealFrameShown: (() -> Unit)? = null,
    onSnapshotCaptured: ((Bitmap) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val dpiRevision by LauncherAppConfigStore.experimentalVirtualDisplayDpiRevisionFlow
        .collectAsStateWithLifecycle()
    val appDpiRevision by LauncherAppConfigStore.experimentalVirtualDisplayAppDpiRevisionFlow
        .collectAsStateWithLifecycle()
    val programWindowDpiRevision by
        LauncherAppConfigStore.experimentalVirtualDisplayProgramWindowDpiRevisionFlow
            .collectAsStateWithLifecycle()
    val appResolutionRevision by
        LauncherAppConfigStore.experimentalVirtualDisplayAppResolutionRevisionFlow
            .collectAsStateWithLifecycle()
    val programWindowResolutionRevision by
        LauncherAppConfigStore.experimentalVirtualDisplayProgramWindowResolutionRevisionFlow
            .collectAsStateWithLifecycle()
    val oneAppPerDisplayRevision by LauncherAppConfigStore.experimentalVirtualDisplayOneAppPerDisplayRevisionFlow
        .collectAsStateWithLifecycle()
    val splitResizeInProgress by LauncherVirtualDisplayManager.visibleSplitResizeInProgressFlow
        .collectAsStateWithLifecycle()
    val densityDpi = remember(
        context,
        packageName,
        programWindowId,
        dpiRevision,
        appDpiRevision,
        programWindowDpiRevision,
        oneAppPerDisplayRevision,
    ) {
        when {
            !programWindowId.isNullOrBlank() && !packageName.isNullOrBlank() ->
                LauncherAppConfigStore.experimentalVirtualDisplayProgramWindowDpi(
                    context,
                    programWindowId,
                    packageName,
                )
            packageName.isNullOrBlank() ->
                LauncherAppConfigStore.experimentalVirtualDisplayDpi(context)
            else ->
                LauncherAppConfigStore.experimentalVirtualDisplayDpi(context, packageName)
        }
    }
    val resolution = remember(
        context,
        packageName,
        programWindowId,
        appResolutionRevision,
        programWindowResolutionRevision,
        oneAppPerDisplayRevision,
    ) {
        when {
            !programWindowId.isNullOrBlank() && !packageName.isNullOrBlank() ->
                LauncherAppConfigStore.experimentalVirtualDisplayProgramWindowResolution(
                    context,
                    programWindowId,
                    packageName,
                )
            packageName.isNullOrBlank() -> VirtualDisplayResolutionOption.AUTO
            else -> LauncherAppConfigStore.experimentalVirtualDisplayResolution(context, packageName)
        }
    }
    val surfaceViewRevision by LauncherAppConfigStore.experimentalVirtualDisplaySurfaceViewRevisionFlow
        .collectAsStateWithLifecycle()
    val useSurfaceView = remember(context, surfaceViewRevision) {
        LauncherAppConfigStore.experimentalVirtualDisplaySurfaceView(context)
    }
    val useOverlayMask = useSurfaceView &&
        roundingMode == FloatingCornerRoundingMode.OVERLAY_MASK &&
        !suppressCornerMask
    val useGlesShader = useSurfaceView && roundingMode == FloatingCornerRoundingMode.GLES_SHADER
    val cornerRadiusPx = with(density) { cornerRadius.toPx() }
    var cardBounds by remember { mutableStateOf<Rect?>(null) }
    val currentCardBounds = cardBounds

    SideEffect {
        LauncherVirtualDisplayCornerMaskOverlay.updateSlot(
            context = context,
            slot = slot,
            cardBounds = currentCardBounds,
            screenBounds = screenBounds,
            cornerRadiusPx = cornerRadiusPx,
            borderEnabled = cardBorderEnabled,
            isDarkTheme = isDarkTheme,
            wallpaperBitmap = maskBitmap,
            isPreCroppedToScreen = maskBitmapIsPreCropped,
            visible = useOverlayMask,
        )
    }
    DisposableEffect(slot, useSurfaceView, useGlesShader) {
        Log.w("VDSurfaceHost", "host attach slot=$slot window=$programWindowId")
        onDispose {
            Log.w("VDSurfaceHost", "host dispose slot=$slot window=$programWindowId")
            LauncherVirtualDisplayCornerMaskOverlay.hideSlot(slot)
        }
    }

    val cardModifier = modifier
        .onGloballyPositioned { coordinates ->
            val bounds = coordinates.boundsInWindow()
            val next = Rect(
                bounds.left.roundToInt(),
                bounds.top.roundToInt(),
                bounds.right.roundToInt(),
                bounds.bottom.roundToInt(),
            )
            if (cardBounds != next) cardBounds = next
        }
        .let { base ->
            if (floatingUiEnabled) {
                base.floatingCardDecoration(
                    isDarkTheme = isDarkTheme,
                    cardBackgroundColor = Color.Transparent,
                    borderEnabled = cardBorderEnabled && !useOverlayMask,
                    cornerRadius = cornerRadius,
                )
            } else {
                base
            }
        }
    Box(modifier = cardModifier) {
        key(useSurfaceView, useGlesShader) {
            if (useSurfaceView) {
                AndroidView(
                    factory = { ctx ->
                        VirtualDisplaySurfaceView(
                            context = ctx,
                            slot = slot,
                            programWindowId = programWindowId,
                            densityDpi = densityDpi,
                            resolution = resolution,
                            useGlesShader = useGlesShader,
                            cornerRadiusPx = cornerRadiusPx,
                            holdUntilFirstRealFrame = holdUntilFirstRealFrame,
                            onFirstRealFrameShown = onFirstRealFrameShown,
                            onSnapshotCaptured = onSnapshotCaptured,
                        )
                    },
                    modifier = Modifier
                        .fillMaxSize()
                        .let { base ->
                            if (floatingUiEnabled) base else base.surfaceViewBottomOverlap1Px()
                        },
                    update = { view ->
                        view.updateDensityDpi(densityDpi)
                        view.updateResolution(resolution)
                        view.setResizeSuspended(splitResizeInProgress)
                        view.updateCornerRadiusPx(cornerRadiusPx)
                    },
                    onRelease = { view ->
                        view.onHostReleased()
                    },
                )
            } else {
                AndroidView(
                    factory = { ctx ->
                        VirtualDisplayTextureView(
                            context = ctx,
                            slot = slot,
                            programWindowId = programWindowId,
                            densityDpi = densityDpi,
                            resolution = resolution,
                            holdUntilFirstRealFrame = holdUntilFirstRealFrame,
                            onFirstRealFrameShown = onFirstRealFrameShown,
                            onSnapshotCaptured = onSnapshotCaptured,
                        )
                    },
                    modifier = Modifier
                        .fillMaxSize()
                        .let { base ->
                            if (cornerRadius > 0.dp) {
                                base.clip(RoundedCornerShape(cornerRadius))
                            } else {
                                base
                            }
                        },
                    update = { view ->
                        view.updateDensityDpi(densityDpi)
                        view.updateResolution(resolution)
                        view.setResizeSuspended(splitResizeInProgress)
                    },
                    onRelease = { view ->
                        view.onHostReleased()
                    },
                )
            }
        }
    }
}

private fun Modifier.surfaceViewBottomOverlap1Px(): Modifier = layout { measurable, constraints ->
    val surfaceHeight = constraints.maxHeight + 1
    val placeable = measurable.measure(
        constraints.copy(minHeight = surfaceHeight, maxHeight = surfaceHeight),
    )
    layout(placeable.width, constraints.maxHeight) {
        placeable.place(0, 0)
    }
}

internal fun sortVirtualDisplayPickerPackages(
    packages: List<String>,
    launchCounts: Map<String, Int>,
    recentPackages: List<String>,
): List<String> = packages.distinct().sortedWith(
    compareByDescending<String> { launchCounts[it] ?: 0 }
        .thenBy { packageName ->
            recentPackages.indexOf(packageName).let { if (it >= 0) it else Int.MAX_VALUE }
        }
        .thenBy { it },
)

@SuppressLint("ViewConstructor")
private class VirtualDisplayTextureView(
    context: Context,
    private val slot: VirtualDisplaySlot,
    private val programWindowId: String?,
    private var densityDpi: Int,
    private var resolution: VirtualDisplayResolutionOption,
    private val holdUntilFirstRealFrame: Boolean = false,
    private val onFirstRealFrameShown: (() -> Unit)? = null,
    private val onSnapshotCaptured: ((Bitmap) -> Unit)? = null,
) : TextureView(context), TextureView.SurfaceTextureListener {

    private var boundSurface: Surface? = null
    private var resizeSuspended = false
    private var hasPresentedRealFrame = !holdUntilFirstRealFrame
    private var firstFrameSeenAtMs = 0L
    private var hasCapturedInitialSnapshot = false
    private var snapshotUpToDate = false
    private val snapshotCapturer: () -> Boolean = { captureSnapshotIfReady() }

    init {
        isOpaque = !holdUntilFirstRealFrame
        if (holdUntilFirstRealFrame) {
            alpha = 0f
        }
        isFocusable = true
        isFocusableInTouchMode = true
        surfaceTextureListener = this
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (!programWindowId.isNullOrBlank() && onSnapshotCaptured != null) {
            LauncherProgramWindowSnapshotStore.registerCapturer(programWindowId, snapshotCapturer)
        }
    }

    override fun onDetachedFromWindow() {
        if (!programWindowId.isNullOrBlank()) {
            LauncherProgramWindowSnapshotStore.unregisterCapturer(programWindowId, snapshotCapturer)
        }
        super.onDetachedFromWindow()
    }

    override fun onSurfaceTextureAvailable(surfaceTexture: SurfaceTexture, width: Int, height: Int) {
        val (vdW, vdH) = resolveVirtualDisplayBufferSize(width, height, resolution)
        surfaceTexture.setDefaultBufferSize(vdW, vdH)
        val surface = Surface(surfaceTexture)
        boundSurface = surface
        LauncherVirtualDisplayManager.attachSurface(context, slot, surface, vdW, vdH)
    }

    override fun onSurfaceTextureSizeChanged(surfaceTexture: SurfaceTexture, width: Int, height: Int) {
        if (!resizeSuspended) resizeToViewSize()
    }

    fun updateDensityDpi(dpi: Int) {
        if (densityDpi == dpi) return
        densityDpi = dpi
        if (!resizeSuspended) resizeToViewSize()
    }

    fun updateResolution(next: VirtualDisplayResolutionOption) {
        if (resolution == next) return
        resolution = next
        if (!resizeSuspended) resizeToViewSize()
    }

    fun setResizeSuspended(suspended: Boolean) {
        if (resizeSuspended == suspended) return
        resizeSuspended = suspended
        if (!suspended) resizeToViewSize()
    }

    fun onHostReleased() {
        if (!programWindowId.isNullOrBlank()) {
            LauncherProgramWindowSnapshotStore.unregisterCapturer(programWindowId, snapshotCapturer)
        }
        captureFinalSnapshotIfReady()
    }

    fun captureFinalSnapshotIfReady() {
        if (hasPresentedRealFrame && !snapshotUpToDate) {
            captureSnapshotNow()
        }
    }

    private fun captureSnapshotIfReady(): Boolean {
        if (!hasPresentedRealFrame) return false
        if (snapshotUpToDate) return true
        return captureSnapshotNow()
    }

    private fun resizeToViewSize() {
        val texture = surfaceTexture ?: return
        if (boundSurface == null || width <= 0 || height <= 0) return
        val (vdW, vdH) = resolveVirtualDisplayBufferSize(width, height, resolution)
        texture.setDefaultBufferSize(vdW, vdH)
        LauncherVirtualDisplayManager.resizeSurface(context, slot, vdW, vdH)
    }

    override fun onSurfaceTextureDestroyed(surfaceTexture: SurfaceTexture): Boolean {
        if (!programWindowId.isNullOrBlank()) {
            LauncherProgramWindowSnapshotStore.unregisterCapturer(programWindowId, snapshotCapturer)
        }
        captureFinalSnapshotIfReady()
        val surf = boundSurface
        boundSurface = null
        if (surf != null) {
            val deferred = LauncherVirtualDisplayManager.detachSurfaceIfMatches(
                slot = slot,
                surface = surf,
                onDetached = { runCatching { surfaceTexture.release() } },
            )
            if (deferred) {
                return false
            }
        }
        return true
    }

    override fun onSurfaceTextureUpdated(surfaceTexture: SurfaceTexture) {
        snapshotUpToDate = false
        if (!holdUntilFirstRealFrame && onSnapshotCaptured == null) return
        val nowMs = SystemClock.elapsedRealtime()
        if (!hasPresentedRealFrame) {
            if (firstFrameSeenAtMs == 0L) firstFrameSeenAtMs = nowMs
            val probe = runCatching { getBitmap(32, 32) }.getOrNull()
            val nonBlack = probe == null || isBitmapNonBlack(probe)
            probe?.recycle()
            if (!nonBlack && nowMs - firstFrameSeenAtMs < 2_000L) {
                return
            }
            hasPresentedRealFrame = true
            isOpaque = true
            alpha = 1f
            onFirstRealFrameShown?.invoke()
            if (captureSnapshotNow()) {
                hasCapturedInitialSnapshot = true
            }
            return
        }
        if (onSnapshotCaptured != null && !hasCapturedInitialSnapshot) {
            if (captureSnapshotNow()) {
                hasCapturedInitialSnapshot = true
            }
        }
    }

    private fun captureSnapshotNow(): Boolean {
        val callback = onSnapshotCaptured ?: return false
        if (!isAvailable || width <= 0 || height <= 0) return false
        val (snapW, snapH) = computeProgramWindowSnapshotDimensions(width, height, maxDim = 480)
        if (snapW <= 0 || snapH <= 0) return false
        val bmp = runCatching { getBitmap(snapW, snapH) }.getOrNull() ?: return false
        if (!isBitmapNonBlack(bmp)) {
            bmp.recycle()
            return false
        }
        callback(bmp)
        snapshotUpToDate = true
        return true
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            parent?.requestDisallowInterceptTouchEvent(true)
        }
        LauncherVirtualDisplayManager.dispatchTouch(slot, event, width, height)
        return true
    }
}

@SuppressLint("ViewConstructor")
private class VirtualDisplaySurfaceView(
    context: Context,
    private val slot: VirtualDisplaySlot,
    private val programWindowId: String?,
    private var densityDpi: Int,
    private var resolution: VirtualDisplayResolutionOption,
    private val useGlesShader: Boolean = false,
    private var cornerRadiusPx: Float = 0f,
    private val holdUntilFirstRealFrame: Boolean = false,
    private val onFirstRealFrameShown: (() -> Unit)? = null,
    private val onSnapshotCaptured: ((Bitmap) -> Unit)? = null,
) : SurfaceView(context), SurfaceHolder.Callback {

    private var boundSurface: Surface? = null
    private var glRenderer: VdRoundedGlRenderer? = null
    private var outputWidth = 0
    private var outputHeight = 0
    private var bufferWidth = 0
    private var bufferHeight = 0
    private var resizeSuspended = false
    private var hostReleased = false
    private val snapshotCapturer: () -> Boolean = { captureSnapshotNow() }

    init {
        holder.setFormat(PixelFormat.TRANSLUCENT)
        setZOrderOnTop(true)
        isFocusable = true
        isFocusableInTouchMode = true
        holder.addCallback(this)
    }

    override fun onAttachedToWindow() {
        hostReleased = false
        super.onAttachedToWindow()
        if (!programWindowId.isNullOrBlank() && onSnapshotCaptured != null && useGlesShader) {
            LauncherProgramWindowSnapshotStore.registerCapturer(programWindowId, snapshotCapturer)
        }
    }

    override fun onDetachedFromWindow() {
        if (!programWindowId.isNullOrBlank()) {
            LauncherProgramWindowSnapshotStore.unregisterCapturer(programWindowId, snapshotCapturer)
        }
        val hostRoot = rootView
        detachBoundSurface()
        super.onDetachedFromWindow()
        destroyLeakedSurfaceControlsOnApi28()
        hostRoot?.postInvalidateOnAnimation()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (!hostReleased && !resizeSuspended && (w != oldw || h != oldh)) {
            updateSurface(holder, w, h)
        }
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        if (!hostReleased) updateSurface(holder, this.width, this.height)
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        if (!hostReleased && !resizeSuspended) updateSurface(holder, this.width, this.height)
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        detachBoundSurface()
    }

    private fun captureSnapshotNow(): Boolean {
        if (hostReleased) return false
        return glRenderer?.captureSnapshotBlocking() ?: false
    }

    fun onHostReleased() {
        hostReleased = true
        if (!programWindowId.isNullOrBlank()) {
            LauncherProgramWindowSnapshotStore.unregisterCapturer(programWindowId, snapshotCapturer)
        }
        isEnabled = false
        isFocusable = false
        isFocusableInTouchMode = false
        clearFocus()
        // Do NOT toggle visibility = GONE here before onDetachedFromWindow():
        // on Android 9 (API 28), setVisibility(GONE) moves mSurfaceControl into
        // mDeferredDestroySurfaceControl, which SurfaceView.onDetachedFromWindow()
        // does not destroy, leaving an orphaned SurfaceFlinger layer on top of all pages.
        detachBoundSurface()
    }

    private fun detachBoundSurface() {
        val renderer = glRenderer
        glRenderer = null
        val surface = boundSurface
        boundSurface = null
        outputWidth = 0
        outputHeight = 0
        bufferWidth = 0
        bufferHeight = 0
        if (renderer != null) {
            renderer.detachOutputSurfaceBlocking()
            if (surface != null) {
                val deferred = LauncherVirtualDisplayManager.detachSurfaceIfMatches(
                    slot = slot,
                    surface = surface,
                    onDetached = { renderer.releaseAsync() },
                )
                if (!deferred) {
                    renderer.releaseAsync()
                }
            } else {
                renderer.releaseAsync()
            }
        } else if (surface != null) {
            LauncherVirtualDisplayManager.detachSurfaceIfMatches(
                slot = slot,
                surface = surface,
                waitForSyncDetach = true,
            )
        }
    }

    private fun destroyLeakedSurfaceControlsOnApi28() {
        if (Build.VERSION.SDK_INT != Build.VERSION_CODES.P) return
        val fieldNames = arrayOf(
            "mDeferredDestroySurfaceControl",
            "mSurfaceControl",
            "mBackgroundControl",
        )
        for (fieldName in fieldNames) {
            runCatching {
                val field = SurfaceView::class.java.getDeclaredField(fieldName)
                field.isAccessible = true
                val surfaceControl = field.get(this) ?: return@runCatching
                field.set(this, null)
                val destroyMethod = runCatching { surfaceControl.javaClass.getMethod("destroy") }.getOrNull()
                    ?: runCatching { surfaceControl.javaClass.getMethod("release") }.getOrNull()
                    ?: runCatching {
                        surfaceControl.javaClass.getDeclaredMethod("destroy").apply { isAccessible = true }
                    }.getOrNull()
                    ?: runCatching {
                        surfaceControl.javaClass.getDeclaredMethod("release").apply { isAccessible = true }
                    }.getOrNull()
                destroyMethod?.invoke(surfaceControl)
                Log.w("VDSurfaceHost", "API28 cleanup destroyed $fieldName slot=$slot")
                DclLogRecorder.log("VD_SURFACE", "API28 cleanup destroyed $fieldName slot=$slot")
            }
        }
    }

    fun updateDensityDpi(dpi: Int) {
        if (densityDpi == dpi) return
        densityDpi = dpi
        if (hostReleased || resizeSuspended || boundSurface == null || bufferWidth <= 0 || bufferHeight <= 0) return
        LauncherVirtualDisplayManager.resizeSurface(context, slot, bufferWidth, bufferHeight)
    }

    fun updateResolution(next: VirtualDisplayResolutionOption) {
        if (resolution == next) return
        resolution = next
        if (!hostReleased && !resizeSuspended) updateSurface(holder, width, height)
    }

    fun setResizeSuspended(suspended: Boolean) {
        if (resizeSuspended == suspended) return
        resizeSuspended = suspended
        if (!hostReleased && !suspended) updateSurface(holder, width, height)
    }

    fun updateCornerRadiusPx(radiusPx: Float) {
        if (cornerRadiusPx == radiusPx) return
        cornerRadiusPx = radiusPx
        if (!hostReleased && useGlesShader) {
            glRenderer?.updateCornerRadius(radiusPx)
        }
    }

    private fun updateSurface(holder: SurfaceHolder, surfaceWidth: Int, surfaceHeight: Int) {
        if (hostReleased || surfaceWidth <= 0 || surfaceHeight <= 0) return
        val surface = holder.surface
        if (!surface.isValid) return

        val outW = normalizeVirtualDisplayDimension(surfaceWidth)
        val outH = normalizeVirtualDisplayDimension(surfaceHeight)
        val (vdW, vdH) = resolveVirtualDisplayBufferSize(outW, outH, resolution)
        val outputSizeChanged = outputWidth != outW || outputHeight != outH
        val bufferSizeChanged = bufferWidth != vdW || bufferHeight != vdH
        outputWidth = outW
        outputHeight = outH
        bufferWidth = vdW
        bufferHeight = vdH

        if (!useGlesShader) {
            if (bufferSizeChanged) {
                holder.setFixedSize(vdW, vdH)
            }
            val surfaceChanged = boundSurface !== surface
            boundSurface = surface
            when {
                surfaceChanged -> LauncherVirtualDisplayManager.attachSurface(context, slot, surface, vdW, vdH)
                bufferSizeChanged -> LauncherVirtualDisplayManager.resizeSurface(context, slot, vdW, vdH)
            }
            return
        }

        if (outputSizeChanged) {
            holder.setFixedSize(outW, outH)
        }

        var createdNewRenderer = false
        val renderer = glRenderer ?: VdRoundedGlRenderer(
            slot = slot,
            onInputSurfaceReady = { inputSurface, readyW, readyH ->
                val activeRenderer = glRenderer
                if (activeRenderer == null) {
                    runCatching { inputSurface.release() }
                    return@VdRoundedGlRenderer
                }
                if (boundSurface === inputSurface) return@VdRoundedGlRenderer
                boundSurface = inputSurface
                val targetOutW = outputWidth.takeIf { it > 0 } ?: readyW
                val targetOutH = outputHeight.takeIf { it > 0 } ?: readyH
                val targetVdW = bufferWidth.takeIf { it > 0 } ?: readyW
                val targetVdH = bufferHeight.takeIf { it > 0 } ?: readyH
                if (targetVdW != readyW || targetVdH != readyH) {
                    val outSurface = holder.surface
                    if (outSurface.isValid) {
                        activeRenderer.attachOrResize(
                            outputSurface = outSurface,
                            width = targetOutW,
                            height = targetOutH,
                            radiusPx = cornerRadiusPx,
                            bufferWidth = targetVdW,
                            bufferHeight = targetVdH,
                            onReady = { w2, h2 ->
                                if (!hostReleased && boundSurface === inputSurface &&
                                    bufferWidth == w2 && bufferHeight == h2
                                ) {
                                    LauncherVirtualDisplayManager.attachSurface(context, slot, inputSurface, w2, h2)
                                }
                            },
                        )
                        return@VdRoundedGlRenderer
                    }
                }
                LauncherVirtualDisplayManager.attachSurface(context, slot, inputSurface, targetVdW, targetVdH)
            },
            onError = { err ->
                DclLogRecorder.log("VD_GL", "GLES rounded surface error slot=$slot: ${err.message}")
            },
            holdFirstRealFrame = holdUntilFirstRealFrame,
            onFirstRealFrameShown = onFirstRealFrameShown,
            onSnapshotCaptured = onSnapshotCaptured,
        ).also {
            glRenderer = it
            createdNewRenderer = true
        }
        val shouldResizeVd = !createdNewRenderer && bufferSizeChanged && boundSurface != null
        renderer.attachOrResize(
            outputSurface = surface,
            width = outW,
            height = outH,
            radiusPx = cornerRadiusPx,
            bufferWidth = vdW,
            bufferHeight = vdH,
            onReady = if (shouldResizeVd) {
                { readyW, readyH ->
                    if (!hostReleased && !resizeSuspended && boundSurface != null &&
                        bufferWidth == readyW && bufferHeight == readyH
                    ) {
                        LauncherVirtualDisplayManager.resizeSurface(context, slot, readyW, readyH)
                    }
                }
            } else {
                null
            },
        )
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            parent?.requestDisallowInterceptTouchEvent(true)
        }
        LauncherVirtualDisplayManager.dispatchTouch(slot, event, width, height)
        return true
    }
}
