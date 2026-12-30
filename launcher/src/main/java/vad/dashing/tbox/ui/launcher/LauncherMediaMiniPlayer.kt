package vad.dashing.tbox.ui.launcher

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalView
import android.view.SoundEffectConstants
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.palette.graphics.Palette
import com.mengbo.mbCan.defines.MBAudioSource
import vad.dashing.tbox.BLUETOOTH_MEDIA_PACKAGE
import vad.dashing.tbox.HeadUnitCanMode
import vad.dashing.tbox.MediaControlNotificationListenerService
import vad.dashing.tbox.R
import vad.dashing.tbox.STOCK_RADIO_MEDIA_PACKAGE
import vad.dashing.tbox.SharedMediaControlService
import vad.dashing.tbox.SupportedMediaPlayer
import vad.dashing.tbox.mbcan.MbCanSignal
import vad.dashing.tbox.mbcan.UniversalCanRepository
import vad.dashing.tbox.ui.LaunchableAppEntry
import vad.dashing.tbox.ui.theme.tboxCaption
import kotlin.math.abs
import kotlin.math.ceil

private const val LAUNCHER_MEDIA_SOURCE_ID = "launcher_mini_player"
internal const val ROTATING_PLAYER_NAME_CLOCK_TICK_DIVISOR = PDC_CLOCK_TICK_DIVISOR // 15 FPS on shared 1-15-30 FPS clock
internal const val ROTATING_PLAYER_NAME_DEGREES_PER_SEC = 360f / 45f // ~8 deg/s (<1 px/frame at 15 FPS for smooth motion)
internal const val ROTATING_PLAYER_NAME_FRAME_INTERVAL_NS =
    VIRTUAL_ROAD_FRAME_INTERVAL_NS * ROTATING_PLAYER_NAME_CLOCK_TICK_DIVISOR // 64 ms (~15 FPS)
internal const val ROTATING_PLAYER_NAME_MAX_DT_SEC = 0.15f
private const val MEDIA_MARQUEE_ITERATIONS = 1
private const val MEDIA_MARQUEE_INITIAL_DELAY_MS = 1_500
private const val MEDIA_MARQUEE_REPEAT_DELAY_MS = 3_000
internal const val MEDIA_MARQUEE_TICK_DIVISOR = PDC_CLOCK_TICK_DIVISOR // 15 FPS on shared 1-15-30 FPS clock

internal fun shouldRunMediaMarquee(animate: Boolean, isPlaying: Boolean): Boolean =
    animate && isPlaying

/**
 * Returns `false` when the host (e.g. desktop custom widget card) already provides the card's
 * rounded clip and frosted/tinted background, avoiding duplicate `clip(RoundedCornerShape)` passes,
 * redundant transparent background draws, and unused ADAS palette/alpha subscriptions.
 */
internal fun shouldApplyInternalMediaCardSurface(useExternalCardSurface: Boolean): Boolean =
    !useExternalCardSurface

internal fun shouldAnimateDesktopMediaPlayerWidget(
    isDragOrEditMode: Boolean,
    isPageActive: Boolean,
    rightPanelShouldAnimate: Boolean,
): Boolean = !isDragOrEditMode && isPageActive && rightPanelShouldAnimate

private val MEDIA_SQUARE_SCRIM_BRUSH = Brush.verticalGradient(
    0.00f to Color.Black.copy(alpha = 0.76f),
    0.23f to Color.Black.copy(alpha = 0.40f),
    0.46f to Color.Transparent,
    0.56f to Color.Transparent,
    0.78f to Color.Black.copy(alpha = 0.42f),
    1.00f to Color.Black.copy(alpha = 0.80f),
)

internal const val STOCK_RADIO_APP_PACKAGE = "com.wt.multimedia.local"

internal enum class MiniPlayerClickAction {
    OPEN_PICKER,
    OPEN_RADIO_APP,
    SWITCH_TO_RADIO,
    PLAY_PAUSE,
}

internal fun isStockRadioSelected(
    headUnitCanMode: HeadUnitCanMode,
    activePackage: String,
): Boolean =
    headUnitCanMode == HeadUnitCanMode.Android9MbCan &&
        activePackage == STOCK_RADIO_MEDIA_PACKAGE

internal fun isStockRadioPlaying(
    headUnitCanMode: HeadUnitCanMode,
    activePackage: String,
    audioSource: Int?,
): Boolean =
    isStockRadioSelected(headUnitCanMode = headUnitCanMode, activePackage = activePackage) &&
        audioSource == MBAudioSource.eAUDIO_SOURCE_RADIO.value

internal fun shouldShowExpandedMiniPlayer(
    stockRadioSelected: Boolean,
    radioSessionExpanded: Boolean,
    radioPlaying: Boolean,
    title: String,
    isPlaying: Boolean,
    hasAlbumArt: Boolean,
): Boolean = if (stockRadioSelected) {
    radioPlaying || radioSessionExpanded
} else {
    title.isNotBlank() || isPlaying || hasAlbumArt
}

internal fun resolveMiniPlayerClickAction(
    activePackage: String,
    radioPlaying: Boolean,
): MiniPlayerClickAction = when {
    activePackage.isBlank() -> MiniPlayerClickAction.OPEN_PICKER
    radioPlaying -> MiniPlayerClickAction.OPEN_RADIO_APP
    activePackage == STOCK_RADIO_MEDIA_PACKAGE -> MiniPlayerClickAction.SWITCH_TO_RADIO
    else -> MiniPlayerClickAction.PLAY_PAUSE
}

internal fun advanceRotatingPlayerNameAngle(
    currentAngleDeg: Float,
    deltaNs: Long,
    minIntervalNs: Long = ROTATING_PLAYER_NAME_FRAME_INTERVAL_NS,
    degreesPerSec: Float = ROTATING_PLAYER_NAME_DEGREES_PER_SEC,
    maxDtSec: Float = ROTATING_PLAYER_NAME_MAX_DT_SEC,
): Float? {
    if (deltaNs < minIntervalNs) return null
    val dtSec = (deltaNs / 1_000_000_000f).coerceIn(0f, maxDtSec)
    val next = (currentAngleDeg + dtSec * degreesPerSec) % 360f
    return if (next < 0f) next + 360f else next
}

internal enum class MediaPlayerWidgetLayoutMode {
    STANDARD,
    SQUARE,
    VERTICAL,
}

internal const val MEDIA_PLAYER_WIDGET_SQUARE_MIN_ASPECT = 0.88f
internal const val MEDIA_PLAYER_WIDGET_SQUARE_MAX_ASPECT = 1.32f

internal fun resolveMediaPlayerWidgetLayoutMode(
    widthDp: Float,
    heightDp: Float,
): MediaPlayerWidgetLayoutMode {
    if (!widthDp.isFinite() || !heightDp.isFinite() || widthDp <= 0f || heightDp <= 0f) {
        return MediaPlayerWidgetLayoutMode.STANDARD
    }
    val aspectRatio = widthDp / heightDp
    return when {
        aspectRatio < MEDIA_PLAYER_WIDGET_SQUARE_MIN_ASPECT -> MediaPlayerWidgetLayoutMode.VERTICAL
        aspectRatio <= MEDIA_PLAYER_WIDGET_SQUARE_MAX_ASPECT -> MediaPlayerWidgetLayoutMode.SQUARE
        else -> MediaPlayerWidgetLayoutMode.STANDARD
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LauncherMediaMiniPlayer(
    modifier: Modifier = Modifier,
    sourceId: String = LAUNCHER_MEDIA_SOURCE_ID,
    configScope: MediaPlayerConfigScope = MediaPlayerConfigScope.ADAS,
    animate: Boolean = true,
    animateRotatingName: Boolean = animate,
    adaptiveLayout: Boolean = false,
    useExternalCardSurface: Boolean = false,
    textScale: Float = 1.0f,
    controlsScale: Float = 1.0f,
    cornerRadiusDp: Int? = null,
    interactionEnabled: Boolean = true,
    onAppLaunched: () -> Unit = {},
) {
    val safeTextScale = clampMediaPlayerWidgetScale(textScale)
    val safeControlsScale = clampMediaPlayerWidgetScale(controlsScale)
    val effectiveCardCorner = cornerRadiusDp?.coerceAtLeast(0)?.dp
        ?: rememberFloatingScaledCornerRadius(16.dp)
    val context = LocalContext.current
    val view = LocalView.current
    val res = LocalResources.current
    var defaultRevision by remember { mutableIntStateOf(0) }
    var pickerVisible by remember { mutableStateOf(false) }
    var pickerFallback by remember { mutableStateOf(false) }
    var permissionTick by remember { mutableIntStateOf(0) }
    val playerStates by SharedMediaControlService.playerStates.collectAsStateWithLifecycle()
    val applyInternalSurface = shouldApplyInternalMediaCardSurface(useExternalCardSurface)
    val mediaCardAlpha = if (applyInternalSurface) {
        val mediaAlphaRevision by LauncherAppConfigStore.mediaCardAlphaRevisionFlow
            .collectAsStateWithLifecycle()
        remember(context, mediaAlphaRevision) {
            LauncherAppConfigStore.mediaCardAlpha(context)
        }
    } else {
        1f
    }
    val mediaHeightScaleRevision by LauncherAppConfigStore.mediaCardHeightScaleRevisionFlow
        .collectAsStateWithLifecycle()
    val mediaHeightScale = remember(context, mediaHeightScaleRevision) {
        LauncherAppConfigStore.mediaCardHeightScale(context)
    }
    val disableCoverColor = if (applyInternalSurface) {
        val disableCoverColorRevision by LauncherAppConfigStore.disableMediaCardCoverColorRevisionFlow
            .collectAsStateWithLifecycle()
        remember(context, disableCoverColorRevision) {
            LauncherAppConfigStore.disableMediaCardCoverColor(context)
        }
    } else {
        true
    }
    val showPlayerNameRevision by LauncherAppConfigStore.showPlayerNameInWidgetRevisionFlow
        .collectAsStateWithLifecycle()
    val showPlayerName = remember(context, showPlayerNameRevision) {
        LauncherAppConfigStore.showPlayerNameInWidget(context)
    }
    val enableMediaTextAnimRevision by LauncherAppConfigStore.enableMediaTextAnimationRevisionFlow
        .collectAsStateWithLifecycle()
    val enableMediaTextAnim = remember(context, enableMediaTextAnimRevision) {
        LauncherAppConfigStore.enableMediaTextAnimation(context)
    }
    val effectiveAnimate = animate && enableMediaTextAnim
    val effectiveRotateAnimate = animateRotatingName && enableMediaTextAnim

    val isDark = LauncherThemeState.darkTheme

    val listenerComponent = remember {
        ComponentName(
            context,
            MediaControlNotificationListenerService::class.java,
        )
    }
    DisposableEffect(context) {
        val uri = Settings.Secure.getUriFor("enabled_notification_listeners")
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                permissionTick++
            }
        }
        context.contentResolver.registerContentObserver(uri, false, observer)
        onDispose { context.contentResolver.unregisterContentObserver(observer) }
    }
    val notificationAccessGranted = remember(permissionTick) {
        isNotificationListenerEnabled(context, listenerComponent)
    }

    val headUnitCanModeRev by LauncherAppConfigStore.headUnitCanModeRevisionFlow
        .collectAsStateWithLifecycle()
    val headUnitCanMode = remember(context, headUnitCanModeRev) {
        LauncherAppConfigStore.headUnitCanMode(context)
    }
    val defaultMediaRevision by LauncherAppConfigStore.defaultMediaPackageRevisionFlow(configScope)
        .collectAsStateWithLifecycle()
    val defaultPackage = remember(context, defaultRevision, defaultMediaRevision, configScope) {
        LauncherAppConfigStore.defaultMediaPackage(context, configScope)
    }
    val discoveredPackages by androidx.compose.runtime.produceState<List<String>>(
        initialValue = emptyList(),
        key1 = context,
        key2 = defaultRevision + defaultMediaRevision,
        key3 = defaultPackage,
    ) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            discoverAllMediaPlayerPackages(context, defaultPackage)
        }
    }
    val playerStateKeys = remember(playerStates) { playerStates.keys.toList() }
    val mediaPackages = remember(discoveredPackages, playerStateKeys, headUnitCanMode) {
        buildList {
            addAll(discoveredPackages)
            addAll(playerStateKeys)
            add(BLUETOOTH_MEDIA_PACKAGE)
            if (headUnitCanMode == HeadUnitCanMode.Android9MbCan) {
                add(STOCK_RADIO_MEDIA_PACKAGE)
            }
        }.distinct()
    }
    val monitorPackages = remember(mediaPackages, defaultPackage) {
        buildSet {
            defaultPackage?.let { add(it) }
            addAll(mediaPackages)
        }
    }

    DisposableEffect(context, monitorPackages, sourceId) {
        if (monitorPackages.isNotEmpty()) {
            SharedMediaControlService.updateSourceSelection(context, sourceId, monitorPackages)
        }
        onDispose {
            SharedMediaControlService.clearSourceSelection(sourceId)
        }
    }

    // Lightweight package-to-label map without decoding PackageManager icons on every mount.
    // Full LaunchableAppEntry icons (96..256 px bitmaps) are loaded lazily only when the picker opens.
    val mediaPackageLabels by androidx.compose.runtime.produceState<Map<String, String>>(
        initialValue = emptyMap(),
        key1 = context,
        key2 = res,
        key3 = mediaPackages,
    ) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val pm = context.packageManager
            buildMap {
                for (pkg in mediaPackages) {
                    val supported = SupportedMediaPlayer.fromPackage(pkg)
                    if (supported != null) {
                        put(pkg, res.getString(supported.titleRes))
                    } else {
                        runCatching {
                            val info = pm.getApplicationInfo(pkg, 0)
                            pm.getApplicationLabel(info).toString()
                        }.getOrNull()?.let { put(pkg, it) }
                    }
                }
            }
        }
    }

    val mediaPickerApps by androidx.compose.runtime.produceState<List<LaunchableAppEntry>>(
        initialValue = emptyList(),
        key1 = pickerVisible,
        key2 = mediaPackages,
        key3 = res,
    ) {
        if (!pickerVisible) return@produceState
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val pm = context.packageManager
            val sizePx = (64f * res.displayMetrics.density).toInt().coerceIn(96, 256)
            mediaPackages.mapNotNull { pkg ->
                val supported = SupportedMediaPlayer.fromPackage(pkg)
                if (supported != null) {
                    val label = res.getString(supported.titleRes)
                    val icon = runCatching {
                        val rawDrawable = ContextCompat.getDrawable(context, supported.iconRes) ?: return@runCatching null
                        val drawable = rawDrawable.mutate()
                        if (supported == SupportedMediaPlayer.STOCK_RADIO) {
                            drawable.setTint(0xFFE5E7EB.toInt())
                        }
                        if (drawable.intrinsicWidth <= 0 || drawable.intrinsicHeight <= 0) {
                            drawable.setBounds(0, 0, sizePx, sizePx)
                        }
                        drawable.toBitmap(sizePx, sizePx).asImageBitmap()
                    }.getOrNull()
                    LaunchableAppEntry(packageName = pkg, label = label, icon = icon, activityName = null)
                } else {
                    runCatching {
                        val info = pm.getApplicationInfo(pkg, 0)
                        val label = pm.getApplicationLabel(info).toString()
                        val icon = runCatching {
                            val drawable = pm.getApplicationIcon(info)
                            if (drawable.intrinsicWidth <= 0 || drawable.intrinsicHeight <= 0) {
                                drawable.setBounds(0, 0, sizePx, sizePx)
                            }
                            drawable.toBitmap(sizePx, sizePx).asImageBitmap()
                        }.getOrNull()
                        LaunchableAppEntry(packageName = pkg, label = label, icon = icon, activityName = null)
                    }.getOrNull()
                }
            }.sortedBy { it.label.lowercase() }
        }
    }

    val selectedPackagesRevision by LauncherAppConfigStore.selectedMediaPackagesRevisionFlow(configScope)
        .collectAsStateWithLifecycle()
    val selectedPackages = remember(context, selectedPackagesRevision, defaultRevision, defaultMediaRevision, configScope) {
        LauncherAppConfigStore.selectedMediaPackages(context, configScope)
    }

    val activeSelectedPackages = remember(mediaPackageLabels, selectedPackages, defaultPackage) {
        val appsInSelection = mediaPackageLabels.entries
            .asSequence()
            .filter { it.key in selectedPackages }
            .sortedBy { it.value.lowercase() }
            .map { it.key }
            .toList()
        if (appsInSelection.isNotEmpty()) {
            appsInSelection
        } else {
            val fallback = defaultPackage ?: LauncherAppConfigStore.DEFAULT_MEDIA_PACKAGE
            listOf(fallback)
        }
    }

    val preferredPackage = defaultPackage?.takeIf { it in activeSelectedPackages }
        ?: activeSelectedPackages.firstOrNull().orEmpty()
    val mediaState = remember(monitorPackages, playerStates, preferredPackage) {
        SharedMediaControlService.resolveWidgetState(
            selectedPackages = monitorPackages,
            currentStates = playerStates,
            preferredPackage = preferredPackage,
        )
    }
    val activePkg = preferredPackage.ifBlank { activeSelectedPackages.firstOrNull().orEmpty() }
    val canSourceId = remember(sourceId) { "media_mini_player_$sourceId" }
    val stockRadioSelected = isStockRadioSelected(
        headUnitCanMode = headUnitCanMode,
        activePackage = activePkg,
    )
    // Only subscribe to CAN audio source updates when stock radio is active so non-radio players
    // (Yandex Music, Bluetooth, etc.) do not recompose on navigation prompt / audio focus changes.
    val audioSource = if (stockRadioSelected) {
        UniversalCanRepository.audioSourceState.collectAsStateWithLifecycle().value
    } else {
        null
    }
    LaunchedEffect(stockRadioSelected, canSourceId) {
        if (stockRadioSelected) {
            UniversalCanRepository.setSourceSignals(canSourceId, setOf(MbCanSignal.AudioSource))
            UniversalCanRepository.refreshSignalsNow(listOf(MbCanSignal.AudioSource))
        } else {
            UniversalCanRepository.enqueueClearSource(canSourceId)
        }
    }
    DisposableEffect(canSourceId) {
        onDispose {
            UniversalCanRepository.enqueueClearSource(canSourceId)
        }
    }
    val radioPlaying = isStockRadioPlaying(
        headUnitCanMode = headUnitCanMode,
        activePackage = activePkg,
        audioSource = audioSource,
    )
    var radioSessionExpanded by remember(activePkg) { mutableStateOf(false) }
    LaunchedEffect(stockRadioSelected, radioPlaying) {
        if (stockRadioSelected && radioPlaying) {
            radioSessionExpanded = true
        } else if (!stockRadioSelected) {
            radioSessionExpanded = false
        }
    }

    val switchPlayer: (Boolean) -> Unit = { toNext ->
        if (activeSelectedPackages.size > 1) {
            val currentIndex = activeSelectedPackages.indexOf(activePkg).let { if (it < 0) 0 else it }
            val targetIndex = if (toNext) {
                (currentIndex + 1) % activeSelectedPackages.size
            } else {
                (currentIndex - 1 + activeSelectedPackages.size) % activeSelectedPackages.size
            }
            val nextPkg = activeSelectedPackages[targetIndex]
            LauncherAppConfigStore.setDefaultMediaPackage(context, configScope, nextPkg)
            defaultRevision++
            view.playSoundEffect(SoundEffectConstants.CLICK)
        }
    }

    val swipeModifier = if (interactionEnabled) {
        Modifier.pointerInput(activeSelectedPackages, activePkg, configScope) {
            var totalDragAmount = 0f
            detectHorizontalDragGestures(
                onDragStart = { totalDragAmount = 0f },
                onHorizontalDrag = { change, dragAmount ->
                    if (abs(dragAmount) > 2f) {
                        change.consume()
                    }
                    totalDragAmount += dragAmount
                },
                onDragEnd = {
                    if (abs(totalDragAmount) > 30f) {
                        switchPlayer(totalDragAmount < 0)
                    }
                },
                onDragCancel = {
                    totalDragAmount = 0f
                },
            )
        }
    } else {
        Modifier
    }
    val openActivePlayer: () -> Unit = {
        if (interactionEnabled) {
            activePkg.takeIf { it.isNotBlank() }?.let { pkg ->
                when (pkg) {
                    STOCK_RADIO_MEDIA_PACKAGE -> if (radioPlaying || radioSessionExpanded) {
                        onAppLaunched()
                        launchLauncherApp(context, STOCK_RADIO_APP_PACKAGE)
                    } else {
                        vad.dashing.tbox.assistant.AssistantTrainingRecorder.record(
                            vad.dashing.tbox.assistant.LearnedAction.MediaControl(
                                action = vad.dashing.tbox.assistant.LearnedAction.MEDIA_SWITCH_RADIO,
                                targetPackage = STOCK_RADIO_MEDIA_PACKAGE,
                                targetLabel = mediaPackageLabels[STOCK_RADIO_MEDIA_PACKAGE],
                            ),
                        )
                        switchMbCanAudioSourceToRadio(context)
                    }
                    BLUETOOTH_MEDIA_PACKAGE -> Unit
                    else -> {
                        onAppLaunched()
                        launchLauncherApp(context, pkg)
                    }
                }
            }
        }
    }
    val openNotificationSettings: () -> Unit = {
        if (interactionEnabled) {
            onAppLaunched()
            openNotificationListenerSettings(context)
        }
    }
    val title = mediaState.track
    val artist = mediaState.artist
    val isPlaying = mediaState.isPlaying
    // Key the ImageBitmap wrapper by the underlying Bitmap reference so playback progress/state
    // ticks in playerStates never allocate a new wrapper or re-trigger Palette/Image recomposition.
    val rawAlbumArt = remember(activePkg, playerStates, title) {
        SharedMediaControlService.albumArtFor(activePkg)
    }
    val albumArtBitmap = remember(rawAlbumArt) {
        runCatching { rawAlbumArt?.asImageBitmap() }.getOrNull()
    }

    // Tint the card towards the album art's accent off the Main thread (ADAS/shade internal card only).
    val mediaCardColor = if (applyInternalSurface) {
        val baseCardColor = rememberLeftPanelCardColor()
        val mediaCardTarget by androidx.compose.runtime.produceState(
            initialValue = baseCardColor,
            key1 = albumArtBitmap,
            key2 = isDark,
            key3 = disableCoverColor,
        ) {
            if (disableCoverColor || albumArtBitmap == null) {
                value = baseCardColor
                return@produceState
            }
            value = kotlinx.coroutines.withContext(LauncherCpuAffinity.lightPollersDispatcher) {
                runCatching {
                    val palette = Palette.from(albumArtBitmap.asAndroidBitmap()).generate()
                    if (isDark) {
                        val swatch = palette.darkVibrantSwatch ?: palette.darkMutedSwatch ?: palette.dominantSwatch
                        swatch?.let { lerp(baseCardColor, Color(it.rgb), 0.42f) }
                    } else {
                        val swatch = palette.lightVibrantSwatch ?: palette.lightMutedSwatch ?: palette.dominantSwatch ?: palette.vibrantSwatch
                        swatch?.let { lerp(baseCardColor, Color(it.rgb), 0.18f) }
                    }
                }.getOrNull() ?: baseCardColor
            }
        }
        val animatedMediaCardColor by rememberSyncedColorAsState(
            targetValue = mediaCardTarget.copy(alpha = mediaCardTarget.alpha * mediaCardAlpha),
            durationMillis = 300,
            tickDivisor = PDC_CLOCK_TICK_DIVISOR,
        )
        animatedMediaCardColor
    } else {
        Color.Transparent
    }

    val primaryTextColor = if (isDark) LauncherColors.LeftTextPrimary else Color(0xFF111827)
    val secondaryTextColor = if (isDark) LauncherColors.LeftTextSecondary else Color(0xFF4B5563)
    val warningTextColor = if (isDark) LauncherColors.AccentCyan else Color(0xFF0284C7)

    val pickerTitle = stringResource(
        when (configScope) {
            MediaPlayerConfigScope.ADAS -> R.string.launcher_media_bind_player_adas
            MediaPlayerConfigScope.DESKTOP_WIDGET -> R.string.launcher_media_bind_player_widget
        },
    )
    val pickerHoldKey = remember(sourceId) { "media_picker_$sourceId" }
    var ownsPickerWindow by remember(sourceId) { mutableStateOf(false) }
    DisposableEffect(pickerHoldKey) {
        onDispose {
            LauncherOverlayElevator.setHoldSource(pickerHoldKey, false)
            if (ownsPickerWindow) {
                ownsPickerWindow = false
                LauncherAppPickerOverlayWindow.hide()
            }
        }
    }
    LaunchedEffect(pickerVisible, mediaPickerApps, mediaPackages, pickerHoldKey) {
        LauncherOverlayElevator.setHoldSource(pickerHoldKey, pickerVisible)
        if (pickerVisible) {
            if (mediaPickerApps.isEmpty() && mediaPackages.isNotEmpty()) {
                return@LaunchedEffect
            }
            ownsPickerWindow = true
            val shown = LauncherAppPickerOverlayWindow.show(
                context = context,
                title = pickerTitle,
                apps = mediaPickerApps,
                initialSelectedPackages = selectedPackages,
                onConfirm = { newSelected ->
                    LauncherAppConfigStore.setSelectedMediaPackages(context, configScope, newSelected)
                    defaultRevision++
                    pickerVisible = false
                },
                onDismiss = { pickerVisible = false },
            )
            if (!shown) {
                ownsPickerWindow = false
            }
            pickerFallback = !shown
        } else {
            if (ownsPickerWindow) {
                ownsPickerWindow = false
                LauncherAppPickerOverlayWindow.hide()
            }
            pickerFallback = false
        }
    }

    if (pickerVisible && pickerFallback) {
        LauncherAppPickerMultiSelectDialog(
            visible = true,
            title = pickerTitle,
            apps = mediaPickerApps,
            initialSelectedPackages = selectedPackages,
            onDismiss = { pickerVisible = false },
            onConfirm = { newSelected ->
                LauncherAppConfigStore.setSelectedMediaPackages(context, configScope, newSelected)
                defaultRevision++
                pickerVisible = false
            },
        )
    }

    val fallbackLabel = stringResource(R.string.launcher_media_bind_player)
    val activePkgLabel = remember(context, res, activePkg, mediaPackageLabels, fallbackLabel) {
        mediaPackageLabels[activePkg]
            ?: SupportedMediaPlayer.fromPackage(activePkg)?.let { res.getString(it.titleRes) }
            ?: runCatching {
                val pm = context.packageManager
                val info = pm.getApplicationInfo(activePkg, 0)
                pm.getApplicationLabel(info).toString()
            }.getOrNull()
            ?: fallbackLabel
    }

    val expanded = shouldShowExpandedMiniPlayer(
        stockRadioSelected = stockRadioSelected,
        radioSessionExpanded = radioSessionExpanded,
        radioPlaying = radioPlaying,
        title = title,
        isPlaying = isPlaying,
        hasAlbumArt = albumArtBitmap != null,
    )
    val expandedVerticalPadding = (12.dp * mediaHeightScale).coerceAtLeast(2.dp)
    val expandedItemSpacing = (10.dp * ((mediaHeightScale - 0.5f) / 0.5f)).coerceAtLeast(0.dp)
    val activePlayerHeight = expandedVerticalPadding * 2 + 52.dp + expandedItemSpacing + 50.6.dp

    val recordedTargetPackage = if (stockRadioSelected) {
        STOCK_RADIO_MEDIA_PACKAGE
    } else {
        activePkg.takeIf { it.isNotBlank() }
    }
    val recordedTargetLabel = activePkgLabel.takeIf { it.isNotBlank() && it != fallbackLabel }

    val onLikeAction: () -> Unit = {
        if (interactionEnabled && !stockRadioSelected) {
            vad.dashing.tbox.assistant.AssistantTrainingRecorder.record(
                vad.dashing.tbox.assistant.LearnedAction.MediaControl(
                    action = vad.dashing.tbox.assistant.LearnedAction.MEDIA_LIKE,
                    targetPackage = recordedTargetPackage,
                    targetLabel = recordedTargetLabel,
                ),
            )
            SharedMediaControlService.toggleLike(
                selectedPackages = monitorPackages,
                preferredPackage = activePkg,
            )
        }
    }
    val onPrevAction: () -> Unit = {
        if (interactionEnabled) {
            vad.dashing.tbox.assistant.AssistantTrainingRecorder.record(
                vad.dashing.tbox.assistant.LearnedAction.MediaControl(
                    action = vad.dashing.tbox.assistant.LearnedAction.MEDIA_PREV,
                    targetPackage = recordedTargetPackage,
                    targetLabel = recordedTargetLabel,
                ),
            )
            if (stockRadioSelected) {
                view.playSoundEffect(SoundEffectConstants.CLICK)
                seekMbCanRadioStation(forward = false)
            } else {
                SharedMediaControlService.skipToPrevious(
                    selectedPackages = monitorPackages,
                    preferredPackage = activePkg,
                )
            }
        }
    }
    val onPlayPauseAction: () -> Unit = {
        if (interactionEnabled) {
            vad.dashing.tbox.assistant.AssistantTrainingRecorder.record(
                vad.dashing.tbox.assistant.LearnedAction.MediaControl(
                    action = vad.dashing.tbox.assistant.LearnedAction.MEDIA_PLAY_PAUSE,
                    targetPackage = recordedTargetPackage,
                    targetLabel = recordedTargetLabel,
                ),
            )
            if (stockRadioSelected) {
                view.playSoundEffect(SoundEffectConstants.CLICK)
                toggleMbCanRadioPlayback(currentlyPlaying = radioPlaying, context = context)
            } else {
                SharedMediaControlService.playPause(
                    context = context,
                    selectedPackages = monitorPackages,
                    preferredPackage = activePkg,
                    keepPlayerForeground = false,
                    launchAppIfNeeded = false,
                )
            }
        }
    }
    val onNextAction: () -> Unit = {
        if (interactionEnabled) {
            vad.dashing.tbox.assistant.AssistantTrainingRecorder.record(
                vad.dashing.tbox.assistant.LearnedAction.MediaControl(
                    action = vad.dashing.tbox.assistant.LearnedAction.MEDIA_NEXT,
                    targetPackage = recordedTargetPackage,
                    targetLabel = recordedTargetLabel,
                ),
            )
            if (stockRadioSelected) {
                view.playSoundEffect(SoundEffectConstants.CLICK)
                seekMbCanRadioStation(forward = true)
            } else {
                SharedMediaControlService.skipToNext(
                    selectedPackages = monitorPackages,
                    preferredPackage = activePkg,
                )
            }
        }
    }

    if (expanded) {
        if (adaptiveLayout) {
            AdaptiveExpandedMediaPlayerWidget(
                modifier = modifier,
                mediaCardColor = mediaCardColor,
                swipeModifier = swipeModifier,
                expandedVerticalPadding = expandedVerticalPadding,
                albumArtBitmap = albumArtBitmap,
                stockRadioSelected = stockRadioSelected,
                radioPlaying = radioPlaying,
                notificationAccessGranted = notificationAccessGranted,
                activePkg = activePkg,
                activePkgLabel = activePkgLabel,
                title = title,
                artist = artist,
                isPlaying = isPlaying,
                isLiked = mediaState.isLiked == true,
                effectiveAnimate = effectiveAnimate,
                primaryTextColor = primaryTextColor,
                secondaryTextColor = secondaryTextColor,
                warningTextColor = warningTextColor,
                useExternalCardSurface = useExternalCardSurface,
                textScale = safeTextScale,
                controlsScale = safeControlsScale,
                cardCorner = effectiveCardCorner,
                interactionEnabled = interactionEnabled,
                onOpenActivePlayer = openActivePlayer,
                onOpenNotificationSettings = openNotificationSettings,
                onOpenPicker = { if (interactionEnabled) pickerVisible = true },
                onLike = onLikeAction,
                onPrev = onPrevAction,
                onPlayPause = onPlayPauseAction,
                onNext = onNextAction,
            )
        } else {
            Column(
                modifier = modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(effectiveCardCorner))
                    .background(mediaCardColor)
                    .then(swipeModifier)
                    .padding(
                        horizontal = 10.dp,
                        vertical = expandedVerticalPadding,
                    ),
                verticalArrangement = Arrangement.spacedBy(expandedItemSpacing),
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LauncherMediaAlbumArt(
                        bitmap = albumArtBitmap,
                        size = 52.dp,
                        corner = 10.dp,
                        showArt = notificationAccessGranted,
                        stockRadioIcon = stockRadioSelected,
                        onClick = openActivePlayer,
                        clickEnabled = interactionEnabled && activePkg.isNotBlank(),
                    )
                    LauncherMediaTrackInfo(
                        stockRadioSelected = stockRadioSelected,
                        radioPlaying = radioPlaying,
                        notificationAccessGranted = notificationAccessGranted,
                        activePkgLabel = activePkgLabel,
                        title = title,
                        artist = artist,
                        isPlaying = isPlaying,
                        effectiveAnimate = effectiveAnimate,
                        primaryTextColor = primaryTextColor,
                        secondaryTextColor = secondaryTextColor,
                        warningTextColor = warningTextColor,
                        onOpenNotificationSettings = openNotificationSettings,
                        onOpenActivePlayer = openActivePlayer,
                        clickEnabled = interactionEnabled && (stockRadioSelected || notificationAccessGranted) && activePkg.isNotBlank(),
                        modifier = Modifier
                            .weight(1f)
                            .width(0.dp),
                    )
                    LauncherMediaMenuButton(
                        onClick = { pickerVisible = true },
                        enabled = interactionEnabled,
                    )
                }
                LauncherMediaTransportRow(
                    isPlaying = if (stockRadioSelected) radioPlaying else isPlaying,
                    enabled = if (stockRadioSelected) true else (notificationAccessGranted && activePkg.isNotBlank()),
                    playEnabled = activePkg.isNotBlank(),
                    showLike = !stockRadioSelected && notificationAccessGranted,
                    isLiked = mediaState.isLiked == true,
                    interactionEnabled = interactionEnabled,
                    onLike = onLikeAction,
                    onPrev = onPrevAction,
                    onPlayPause = onPlayPauseAction,
                    onNext = onNextAction,
                )
            }
        }
    } else {
        val idleView = LocalView.current
        var isFlashedState by remember { mutableStateOf(false) }
        val flashColorState = rememberSyncedColorAsState(
            targetValue = if (isFlashedState) Color.Gray.copy(alpha = 0.5f) else Color.Transparent,
            durationMillis = 120,
            tickDivisor = PDC_CLOCK_TICK_DIVISOR,
        )
        LaunchedEffect(isFlashedState) {
            if (isFlashedState) {
                kotlinx.coroutines.delay(120L)
                isFlashedState = false
            }
        }
        val flashOverlayModifier = Modifier.drawWithContent {
            drawContent()
            val c = flashColorState.value
            if (c.alpha > 0.001f) {
                drawRect(color = c)
            }
        }

        val triggerPlayAction = {
            if (interactionEnabled) {
                idleView.playSoundEffect(SoundEffectConstants.CLICK)
                isFlashedState = true
                when (resolveMiniPlayerClickAction(activePackage = activePkg, radioPlaying = radioPlaying)) {
                    MiniPlayerClickAction.OPEN_PICKER -> pickerVisible = true
                    MiniPlayerClickAction.OPEN_RADIO_APP -> {
                        onAppLaunched()
                        launchLauncherApp(context, STOCK_RADIO_APP_PACKAGE)
                    }
                    MiniPlayerClickAction.SWITCH_TO_RADIO -> {
                        vad.dashing.tbox.assistant.AssistantTrainingRecorder.record(
                            vad.dashing.tbox.assistant.LearnedAction.MediaControl(
                                action = vad.dashing.tbox.assistant.LearnedAction.MEDIA_SWITCH_RADIO,
                                targetPackage = STOCK_RADIO_MEDIA_PACKAGE,
                                targetLabel = recordedTargetLabel,
                            ),
                        )
                        switchMbCanAudioSourceToRadio(context)
                    }
                    MiniPlayerClickAction.PLAY_PAUSE -> {
                        vad.dashing.tbox.assistant.AssistantTrainingRecorder.record(
                            vad.dashing.tbox.assistant.LearnedAction.MediaControl(
                                action = vad.dashing.tbox.assistant.LearnedAction.MEDIA_PLAY_PAUSE,
                                targetPackage = recordedTargetPackage,
                                targetLabel = recordedTargetLabel,
                            ),
                        )
                        SharedMediaControlService.playPause(
                            context = context,
                            selectedPackages = monitorPackages.ifEmpty { setOf(activePkg) },
                            preferredPackage = activePkg,
                            keepPlayerForeground = false,
                            launchAppIfNeeded = true,
                        )
                    }
                }
            }
        }

        if (adaptiveLayout) {
            val internalSurfaceModifier = if (applyInternalSurface) {
                Modifier
                    .clip(RoundedCornerShape(effectiveCardCorner))
                    .background(mediaCardColor)
            } else {
                Modifier
            }
            BoxWithConstraints(
                modifier = modifier
                    .fillMaxSize()
                    .then(internalSurfaceModifier)
                    .then(flashOverlayModifier)
                    .then(swipeModifier)
                    .clickable(enabled = interactionEnabled, onClick = triggerPlayAction),
                contentAlignment = Alignment.Center,
            ) {
                val minDim = minOf(maxWidth, maxHeight)
                val basePlaySize = (minDim * 0.52f).coerceIn(36.dp, 112.dp)
                val playButtonSize = (basePlaySize * safeControlsScale)
                    .coerceAtMost((minDim - 12.dp).coerceAtLeast(36.dp))
                val radioPlayingIconSize = (playButtonSize + 36.dp)
                    .coerceAtMost((minDim - 8.dp).coerceAtLeast(playButtonSize))
                val menuSize = (36.dp * safeControlsScale).coerceAtMost(56.dp)
                val menuIconSize = (20.dp * safeControlsScale).coerceAtMost(36.dp)
                val menuEndPad = resolveCornerSafeHorizontalPaddingDp(
                    cornerRadiusDp = effectiveCardCorner.value,
                    baseHorizontalPaddingDp = 4f,
                    verticalPaddingDp = 4f,
                    maxHeightDp = maxHeight.value,
                ).dp
                if (radioPlaying) {
                    Icon(
                        painter = painterResource(R.drawable.radio_vtkb246z55e9),
                        contentDescription = activePkgLabel,
                        tint = primaryTextColor,
                        modifier = Modifier.size(radioPlayingIconSize),
                    )
                } else {
                    if (showPlayerName && minDim >= 96.dp) {
                        RotatingPlayerNameText(
                            text = activePkgLabel,
                            playButtonSize = playButtonSize,
                            textColor = secondaryTextColor,
                            animate = effectiveRotateAnimate,
                            textScale = safeTextScale,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(playButtonSize)
                            .clip(CircleShape)
                            .background(if (isDark) Color(0x33FFFFFF) else Color(0x1A000000)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.play),
                            contentDescription = null,
                            tint = primaryTextColor,
                            modifier = Modifier.size(playButtonSize * 0.45f),
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(top = 4.dp, end = menuEndPad),
                    contentAlignment = Alignment.TopEnd,
                ) {
                    LauncherMediaMenuButton(
                        onClick = { pickerVisible = true },
                        buttonSize = menuSize,
                        iconSize = menuIconSize,
                        enabled = interactionEnabled,
                    )
                }
            }
        } else {
            val playButtonSize = activePlayerHeight * 0.6f
            val radioPlayingIconSize = (playButtonSize + 40.dp)
                .coerceAtMost((activePlayerHeight - 4.dp).coerceAtLeast(playButtonSize))
            Box(
                modifier = modifier
                    .fillMaxWidth()
                    .height(activePlayerHeight)
                    .clip(RoundedCornerShape(effectiveCardCorner))
                    .background(mediaCardColor)
                    .then(flashOverlayModifier)
                    .then(swipeModifier)
                    .clickable(enabled = interactionEnabled, onClick = triggerPlayAction),
                contentAlignment = Alignment.Center,
            ) {
                if (radioPlaying) {
                    Icon(
                        painter = painterResource(R.drawable.radio_vtkb246z55e9),
                        contentDescription = activePkgLabel,
                        tint = primaryTextColor,
                        modifier = Modifier.size(radioPlayingIconSize),
                    )
                } else {
                    if (showPlayerName) {
                        RotatingPlayerNameText(
                            text = activePkgLabel,
                            playButtonSize = playButtonSize,
                            textColor = secondaryTextColor,
                            animate = effectiveRotateAnimate,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(playButtonSize)
                            .clip(CircleShape)
                            .background(if (isDark) Color(0x33FFFFFF) else Color(0x1A000000)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.play),
                            contentDescription = null,
                            tint = primaryTextColor,
                            modifier = Modifier.size(playButtonSize * 0.45f),
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(top = 4.dp, end = 4.dp),
                    contentAlignment = Alignment.TopEnd,
                ) {
                    LauncherMediaMenuButton(
                        onClick = { pickerVisible = true },
                        enabled = interactionEnabled,
                    )
                }
            }
        }
    }
}

@Composable
private fun AdaptiveExpandedMediaPlayerWidget(
    mediaCardColor: Color,
    swipeModifier: Modifier,
    expandedVerticalPadding: Dp,
    albumArtBitmap: ImageBitmap?,
    stockRadioSelected: Boolean,
    radioPlaying: Boolean,
    notificationAccessGranted: Boolean,
    activePkg: String,
    activePkgLabel: String,
    title: String,
    artist: String,
    isPlaying: Boolean,
    isLiked: Boolean,
    effectiveAnimate: Boolean,
    primaryTextColor: Color,
    secondaryTextColor: Color,
    warningTextColor: Color,
    useExternalCardSurface: Boolean,
    textScale: Float,
    controlsScale: Float,
    cardCorner: Dp,
    interactionEnabled: Boolean,
    onOpenActivePlayer: () -> Unit,
    onOpenNotificationSettings: () -> Unit,
    onOpenPicker: () -> Unit,
    onLike: () -> Unit,
    onPrev: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isDark = LauncherThemeState.darkTheme
    val placeholderBg = when {
        useExternalCardSurface && isDark -> Color.White.copy(alpha = 0.08f)
        useExternalCardSurface -> Color.Black.copy(alpha = 0.06f)
        isDark -> LauncherColors.LeftPanelBg
        else -> Color(0xFFF3F4F6)
    }
    val noteColor = if (isDark) LauncherColors.LeftTextSecondary else Color(0xFF6B7280)
    val transportPlaying = if (stockRadioSelected) radioPlaying else isPlaying
    val transportEnabled = if (stockRadioSelected) true else (notificationAccessGranted && activePkg.isNotBlank())
    val showLike = !stockRadioSelected && notificationAccessGranted
    val trackClickEnabled = interactionEnabled && (stockRadioSelected || notificationAccessGranted) && activePkg.isNotBlank()
    val scaledTitleFontSize = 14.sp * textScale
    val scaledArtistFontSize = 12.sp * textScale
    val scaledWarningFontSize = 11.sp * textScale

    BoxWithConstraints(
        modifier = modifier.fillMaxSize(),
    ) {
        val layoutMode = resolveMediaPlayerWidgetLayoutMode(
            widthDp = maxWidth.value,
            heightDp = maxHeight.value,
        )
        val widthScale = ((maxWidth.value - 8f) / 192f).coerceIn(0.55f, 1.0f)
        val transportBaseWidthDp = if (showLike) 188.6f else 142.6f
        val maxWidthFitScale = ((maxWidth.value - 8f) / transportBaseWidthDp).coerceAtLeast(0.55f)

        val internalSurfaceModifier = if (shouldApplyInternalMediaCardSurface(useExternalCardSurface)) {
            Modifier
                .clip(RoundedCornerShape(cardCorner))
                .background(mediaCardColor)
        } else {
            Modifier
        }

        when (layoutMode) {
            MediaPlayerWidgetLayoutMode.STANDARD -> {
                val heightScale = ((maxHeight.value - 12f) / 106f).coerceIn(0.62f, 1.0f)
                val buttonScale = (minOf(widthScale, heightScale) * controlsScale).coerceAtMost(maxWidthFitScale)
                val artSize = (52.dp * heightScale).coerceIn(30.dp, 52.dp)
                val vertPad = expandedVerticalPadding
                    .coerceAtMost(((maxHeight - (artSize + 50.6.dp * buttonScale)) / 3f).coerceAtLeast(4.dp))
                val menuSize = ((if (heightScale < 0.85f) 28.dp else 36.dp) * controlsScale).coerceAtMost(56.dp)
                val menuIconSize = ((if (heightScale < 0.85f) 17.dp else 20.dp) * controlsScale).coerceAtMost(36.dp)
                val stdHorizPad = resolveCornerSafeHorizontalPaddingDp(
                    cornerRadiusDp = cardCorner.value,
                    baseHorizontalPaddingDp = 10f,
                    verticalPaddingDp = vertPad.value,
                    maxHeightDp = maxHeight.value,
                ).dp
                val stdArtCorner = (cardCorner - 6.dp).coerceIn(2.dp, artSize / 2f)

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .then(internalSurfaceModifier)
                        .then(swipeModifier)
                        .padding(horizontal = stdHorizPad, vertical = vertPad),
                    verticalArrangement = Arrangement.SpaceEvenly,
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        LauncherMediaAlbumArt(
                            bitmap = albumArtBitmap,
                            size = artSize,
                            corner = stdArtCorner,
                            showArt = notificationAccessGranted,
                            stockRadioIcon = stockRadioSelected,
                            placeholderBgOverride = placeholderBg,
                            onClick = onOpenActivePlayer,
                            clickEnabled = interactionEnabled && activePkg.isNotBlank(),
                        )
                        LauncherMediaTrackInfo(
                            stockRadioSelected = stockRadioSelected,
                            radioPlaying = radioPlaying,
                            notificationAccessGranted = notificationAccessGranted,
                            activePkgLabel = activePkgLabel,
                            title = title,
                            artist = artist,
                            isPlaying = isPlaying,
                            effectiveAnimate = effectiveAnimate,
                            primaryTextColor = primaryTextColor,
                            secondaryTextColor = secondaryTextColor,
                            warningTextColor = warningTextColor,
                            onOpenNotificationSettings = onOpenNotificationSettings,
                            onOpenActivePlayer = onOpenActivePlayer,
                            clickEnabled = trackClickEnabled,
                            titleFontSize = scaledTitleFontSize,
                            artistFontSize = scaledArtistFontSize,
                            warningFontSize = scaledWarningFontSize,
                            modifier = Modifier
                                .weight(1f)
                                .width(0.dp),
                        )
                        LauncherMediaMenuButton(
                            onClick = onOpenPicker,
                            buttonSize = menuSize,
                            iconSize = menuIconSize,
                            enabled = interactionEnabled,
                        )
                    }
                    LauncherMediaTransportRow(
                        isPlaying = transportPlaying,
                        enabled = transportEnabled,
                        playEnabled = activePkg.isNotBlank(),
                        showLike = showLike,
                        isLiked = isLiked,
                        scale = buttonScale,
                        interactionEnabled = interactionEnabled,
                        onLike = onLike,
                        onPrev = onPrev,
                        onPlayPause = onPlayPause,
                        onNext = onNext,
                    )
                }
            }

            MediaPlayerWidgetLayoutMode.SQUARE -> {
                val squareArt = albumArtBitmap?.takeIf { !stockRadioSelected && notificationAccessGranted }
                val hasFullBleedArt = squareArt != null
                val overlayPrimary = if (hasFullBleedArt) Color.White else primaryTextColor
                val overlaySecondary = if (hasFullBleedArt) Color.White.copy(alpha = 0.84f) else secondaryTextColor
                val overlayWarning = if (hasFullBleedArt) Color(0xFF7DD3FC) else warningTextColor
                val overlayIconTint = if (hasFullBleedArt) Color.White else null
                val menuSize = ((if (maxWidth < 160.dp) 28.dp else 36.dp) * controlsScale).coerceAtMost(56.dp)
                val menuIconSize = ((if (maxWidth < 160.dp) 17.dp else 20.dp) * controlsScale).coerceAtMost(36.dp)
                val squareButtonScale = (widthScale * controlsScale).coerceAtMost(maxWidthFitScale)
                val radioIconSize = (minOf(maxWidth, maxHeight) * 0.34f).coerceIn(32.dp, 88.dp)
                val sqTopStartPad = resolveCornerSafeHorizontalPaddingDp(
                    cornerRadiusDp = cardCorner.value,
                    baseHorizontalPaddingDp = 10f,
                    verticalPaddingDp = 10f,
                    maxHeightDp = maxHeight.value,
                ).dp
                val sqTopEndPad = resolveCornerSafeHorizontalPaddingDp(
                    cornerRadiusDp = cardCorner.value,
                    baseHorizontalPaddingDp = 4f,
                    verticalPaddingDp = 10f,
                    maxHeightDp = maxHeight.value,
                ).dp
                val sqBottomPad = resolveCornerSafeHorizontalPaddingDp(
                    cornerRadiusDp = cardCorner.value,
                    baseHorizontalPaddingDp = 4f,
                    verticalPaddingDp = 10f,
                    maxHeightDp = maxHeight.value,
                ).dp

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .then(internalSurfaceModifier)
                        .then(swipeModifier),
                ) {
                    if (squareArt != null) {
                        Image(
                            bitmap = squareArt,
                            contentDescription = null,
                            modifier = Modifier
                                .fillMaxSize()
                                .drawWithContent {
                                    drawContent()
                                    drawRect(brush = MEDIA_SQUARE_SCRIM_BRUSH)
                                }
                                .clickable(
                                    enabled = interactionEnabled && activePkg.isNotBlank(),
                                    onClick = onOpenActivePlayer,
                                ),
                            contentScale = ContentScale.Crop,
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .clickable(
                                    enabled = interactionEnabled && activePkg.isNotBlank(),
                                    onClick = onOpenActivePlayer,
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (stockRadioSelected) {
                                Icon(
                                    painter = painterResource(R.drawable.radio_vtkb246z55e9),
                                    contentDescription = null,
                                    tint = primaryTextColor.copy(alpha = 0.85f),
                                    modifier = Modifier.size(radioIconSize),
                                )
                            } else {
                                Text(
                                    text = "♪",
                                    fontSize = 40.sp,
                                    color = noteColor.copy(alpha = 0.38f),
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .fillMaxWidth()
                            .padding(start = sqTopStartPad, end = sqTopEndPad, top = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        LauncherMediaTrackInfo(
                            stockRadioSelected = stockRadioSelected,
                            radioPlaying = radioPlaying,
                            notificationAccessGranted = notificationAccessGranted,
                            activePkgLabel = activePkgLabel,
                            title = title,
                            artist = artist,
                            isPlaying = isPlaying,
                            effectiveAnimate = effectiveAnimate,
                            primaryTextColor = overlayPrimary,
                            secondaryTextColor = overlaySecondary,
                            warningTextColor = overlayWarning,
                            onOpenNotificationSettings = onOpenNotificationSettings,
                            onOpenActivePlayer = onOpenActivePlayer,
                            clickEnabled = trackClickEnabled,
                            titleFontSize = scaledTitleFontSize,
                            artistFontSize = scaledArtistFontSize,
                            warningFontSize = scaledWarningFontSize,
                            modifier = Modifier
                                .weight(1f)
                                .width(0.dp),
                        )
                        LauncherMediaMenuButton(
                            onClick = onOpenPicker,
                            iconColorOverride = overlayIconTint?.copy(alpha = 0.90f),
                            buttonSize = menuSize,
                            iconSize = menuIconSize,
                            enabled = interactionEnabled,
                        )
                    }

                    LauncherMediaTransportRow(
                        isPlaying = transportPlaying,
                        enabled = transportEnabled,
                        playEnabled = activePkg.isNotBlank(),
                        showLike = showLike,
                        isLiked = isLiked,
                        contentColorOverride = overlayIconTint,
                        scale = squareButtonScale,
                        interactionEnabled = interactionEnabled,
                        onLike = onLike,
                        onPrev = onPrev,
                        onPlayPause = onPlayPause,
                        onNext = onNext,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(horizontal = sqBottomPad, vertical = 6.dp),
                    )
                }
            }

            MediaPlayerWidgetLayoutMode.VERTICAL -> {
                val verticalButtonScale = (widthScale * controlsScale).coerceAtMost(maxWidthFitScale)
                val verticalMenuSize = (36.dp * controlsScale).coerceAtMost(56.dp)
                val verticalMenuIconSize = (20.dp * controlsScale).coerceAtMost(36.dp)
                val artWidthDp = (maxWidth - 16.dp).coerceAtLeast(48.dp)
                val controlsReserveDp = (50.6f * verticalButtonScale + 14f).dp
                val textReserveDp = (50f * textScale).dp
                val maxArtHeightDp = (maxHeight - 8.dp - textReserveDp - controlsReserveDp).coerceAtLeast(48.dp)
                val artHeightDp = minOf(artWidthDp, maxArtHeightDp)
                val narrowWidth = maxWidth < 155.dp
                val coverArt = albumArtBitmap?.takeIf { !stockRadioSelected && notificationAccessGranted }
                val hasCoverArt = coverArt != null
                val verticalArtCorner = (cardCorner - 8.dp).coerceIn(
                    2.dp,
                    minOf(artWidthDp, artHeightDp) / 2f,
                )
                val verticalMenuInset = resolveCornerSafeHorizontalPaddingDp(
                    cornerRadiusDp = verticalArtCorner.value,
                    baseHorizontalPaddingDp = 4f,
                    verticalPaddingDp = 4f,
                    maxHeightDp = artHeightDp.value,
                ).dp
                val verticalBottomPad = resolveCornerSafeHorizontalPaddingDp(
                    cornerRadiusDp = cardCorner.value,
                    baseHorizontalPaddingDp = 4f,
                    verticalPaddingDp = 10f,
                    maxHeightDp = maxHeight.value,
                ).dp

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .then(internalSurfaceModifier)
                        .then(swipeModifier),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 8.dp, end = 8.dp, top = 8.dp)
                            .height(artHeightDp)
                            .clip(RoundedCornerShape(verticalArtCorner))
                            .background(placeholderBg)
                            .clickable(
                                enabled = interactionEnabled && activePkg.isNotBlank(),
                                onClick = onOpenActivePlayer,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (stockRadioSelected) {
                            val iconSize = (minOf(artWidthDp, artHeightDp) * 0.55f).coerceIn(28.dp, 88.dp)
                            Icon(
                                painter = painterResource(R.drawable.radio_vtkb246z55e9),
                                contentDescription = null,
                                tint = primaryTextColor,
                                modifier = Modifier.size(iconSize),
                            )
                        } else if (coverArt != null) {
                            Image(
                                bitmap = coverArt,
                                contentDescription = null,
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop,
                            )
                        } else {
                            Text(
                                text = "♪",
                                fontSize = if (artHeightDp < 72.dp) 22.sp else 34.sp,
                                color = noteColor,
                            )
                        }

                        if (narrowWidth) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(top = 4.dp, end = verticalMenuInset)
                                    .clip(CircleShape)
                                    .background(if (hasCoverArt) Color.Black.copy(alpha = 0.45f) else Color.Transparent),
                            ) {
                                LauncherMediaMenuButton(
                                    onClick = onOpenPicker,
                                    iconColorOverride = if (hasCoverArt) Color.White else null,
                                    buttonSize = 28.dp,
                                    iconSize = 17.dp,
                                    enabled = interactionEnabled,
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 8.dp, end = if (narrowWidth) 8.dp else 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        LauncherMediaTrackInfo(
                            stockRadioSelected = stockRadioSelected,
                            radioPlaying = radioPlaying,
                            notificationAccessGranted = notificationAccessGranted,
                            activePkgLabel = activePkgLabel,
                            title = title,
                            artist = artist,
                            isPlaying = isPlaying,
                            effectiveAnimate = effectiveAnimate,
                            primaryTextColor = primaryTextColor,
                            secondaryTextColor = secondaryTextColor,
                            warningTextColor = warningTextColor,
                            onOpenNotificationSettings = onOpenNotificationSettings,
                            onOpenActivePlayer = onOpenActivePlayer,
                            clickEnabled = trackClickEnabled,
                            titleFontSize = scaledTitleFontSize,
                            artistFontSize = scaledArtistFontSize,
                            warningFontSize = scaledWarningFontSize,
                            modifier = Modifier
                                .weight(1f)
                                .width(0.dp),
                        )
                        if (!narrowWidth) {
                            LauncherMediaMenuButton(
                                onClick = onOpenPicker,
                                buttonSize = verticalMenuSize,
                                iconSize = verticalMenuIconSize,
                                enabled = interactionEnabled,
                            )
                        }
                    }

                    Spacer(modifier = Modifier.weight(1f))

                    LauncherMediaTransportRow(
                        isPlaying = transportPlaying,
                        enabled = transportEnabled,
                        playEnabled = activePkg.isNotBlank(),
                        showLike = showLike,
                        isLiked = isLiked,
                        scale = verticalButtonScale,
                        interactionEnabled = interactionEnabled,
                        onLike = onLike,
                        onPrev = onPrev,
                        onPlayPause = onPlayPause,
                        onNext = onNext,
                        modifier = Modifier.padding(horizontal = verticalBottomPad, vertical = 6.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun LauncherMediaTrackInfo(
    stockRadioSelected: Boolean,
    radioPlaying: Boolean,
    notificationAccessGranted: Boolean,
    activePkgLabel: String,
    title: String,
    artist: String,
    isPlaying: Boolean,
    effectiveAnimate: Boolean,
    primaryTextColor: Color,
    secondaryTextColor: Color,
    warningTextColor: Color,
    onOpenNotificationSettings: () -> Unit,
    onOpenActivePlayer: () -> Unit,
    clickEnabled: Boolean,
    titleFontSize: TextUnit = 14.sp,
    artistFontSize: TextUnit = 12.sp,
    warningFontSize: TextUnit = 11.sp,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.clickable(
            enabled = clickEnabled,
            onClick = onOpenActivePlayer,
        ),
    ) {
        if (stockRadioSelected) {
            val runMarquee = shouldRunMediaMarquee(animate = effectiveAnimate, isPlaying = radioPlaying)
            key(activePkgLabel, runMarquee) {
                SyncedMarqueeText(
                    text = activePkgLabel,
                    style = MaterialTheme.typography.tboxCaption,
                    color = primaryTextColor,
                    fontSize = titleFontSize,
                    enabled = runMarquee,
                    iterations = MEDIA_MARQUEE_ITERATIONS,
                    initialDelayMillis = MEDIA_MARQUEE_INITIAL_DELAY_MS,
                    repeatDelayMillis = MEDIA_MARQUEE_REPEAT_DELAY_MS,
                    tickDivisor = MEDIA_MARQUEE_TICK_DIVISOR,
                )
            }
        } else if (!notificationAccessGranted) {
            Text(
                text = stringResource(R.string.widget_music_access_required),
                style = MaterialTheme.typography.tboxCaption,
                color = warningTextColor,
                fontSize = warningFontSize,
                maxLines = 2,
                modifier = Modifier.clickable(onClick = onOpenNotificationSettings),
            )
        } else {
            val runMarquee = shouldRunMediaMarquee(animate = effectiveAnimate, isPlaying = isPlaying)
            key(title, runMarquee) {
                SyncedMarqueeText(
                    text = title,
                    style = MaterialTheme.typography.tboxCaption,
                    color = primaryTextColor,
                    fontSize = titleFontSize,
                    enabled = runMarquee,
                    iterations = MEDIA_MARQUEE_ITERATIONS,
                    initialDelayMillis = MEDIA_MARQUEE_INITIAL_DELAY_MS,
                    repeatDelayMillis = MEDIA_MARQUEE_REPEAT_DELAY_MS,
                    tickDivisor = MEDIA_MARQUEE_TICK_DIVISOR,
                )
            }
            if (artist.isNotBlank()) {
                key(artist, runMarquee) {
                    SyncedMarqueeText(
                        text = artist,
                        style = MaterialTheme.typography.tboxCaption,
                        color = secondaryTextColor,
                        fontSize = artistFontSize,
                        enabled = runMarquee,
                        iterations = MEDIA_MARQUEE_ITERATIONS,
                        initialDelayMillis = MEDIA_MARQUEE_INITIAL_DELAY_MS,
                        repeatDelayMillis = MEDIA_MARQUEE_REPEAT_DELAY_MS,
                        tickDivisor = MEDIA_MARQUEE_TICK_DIVISOR,
                    )
                }
            }
        }
    }
}

@Composable
private fun LauncherMediaAlbumArt(
    bitmap: ImageBitmap?,
    size: Dp,
    corner: Dp,
    showArt: Boolean,
    stockRadioIcon: Boolean = false,
    placeholderBgOverride: Color? = null,
    onClick: () -> Unit,
    clickEnabled: Boolean,
) {
    val isDark = LauncherThemeState.darkTheme
    val placeholderBg = placeholderBgOverride
        ?: if (isDark) LauncherColors.LeftPanelBg else Color(0xFFF3F4F6)
    val noteColor = if (isDark) LauncherColors.LeftTextSecondary else Color(0xFF6B7280)
    val radioTint = if (isDark) LauncherColors.LeftTextPrimary else Color(0xFF111827)

    Box(
        modifier = Modifier
            .size(size)
            .clip(RoundedCornerShape(corner))
            .background(placeholderBg)
            .clickable(enabled = clickEnabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (stockRadioIcon) {
            Icon(
                painter = painterResource(R.drawable.radio_vtkb246z55e9),
                contentDescription = null,
                tint = radioTint,
                modifier = Modifier.size(size * 0.65f),
            )
        } else if (bitmap != null && showArt) {
            Image(
                bitmap = bitmap,
                contentDescription = null,
                modifier = Modifier
                    .size(size)
                    .clip(RoundedCornerShape(corner)),
                contentScale = ContentScale.Crop,
            )
        } else {
            Text(
                "♪",
                fontSize = if (size < 40.dp) 14.sp else 20.sp,
                color = noteColor,
            )
        }
    }
}

@Composable
private fun LauncherMediaMenuButton(
    onClick: () -> Unit,
    iconColorOverride: Color? = null,
    buttonSize: Dp = 36.dp,
    iconSize: Dp = 20.dp,
    enabled: Boolean = true,
) {
    val isDark = LauncherThemeState.darkTheme
    val iconColor = iconColorOverride
        ?: if (isDark) LauncherColors.LeftTextSecondary else Color(0xFF4B5563)

    IconButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.size(buttonSize),
    ) {
        Icon(
            Icons.Filled.MoreVert,
            contentDescription = stringResource(R.string.launcher_media_bind_player),
            tint = iconColor,
            modifier = Modifier.size(iconSize),
        )
    }
}

@Composable
private fun LauncherMediaTransportRow(
    isPlaying: Boolean,
    enabled: Boolean,
    playEnabled: Boolean,
    onPrev: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    showLike: Boolean = false,
    isLiked: Boolean = false,
    onLike: () -> Unit = {},
    contentColorOverride: Color? = null,
    scale: Float = 1f,
    interactionEnabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val isDark = LauncherThemeState.darkTheme
    val primaryTextColor = contentColorOverride
        ?: if (isDark) LauncherColors.LeftTextPrimary else Color(0xFF111827)
    val likedColor = if (contentColorOverride != null || isDark) Color(0xFFE57373) else Color(0xFFE53935)
    val buttonSize = (46.dp * scale).coerceAtLeast(28.dp)
    val playButtonSize = (50.6.dp * scale).coerceAtLeast(32.dp)
    val iconSize = (27.6.dp * scale).coerceAtLeast(18.dp)
    val playIconSize = (32.2.dp * scale).coerceAtLeast(20.dp)
    val heartIconSize = (25.3.dp * scale).coerceAtLeast(17.dp)

    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceAround,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LauncherMediaIconButton(
            iconRes = R.drawable.skip_previous,
            enabled = interactionEnabled && enabled,
            iconSize = iconSize,
            buttonSize = buttonSize,
            activeColorOverride = contentColorOverride,
            onClick = onPrev,
        )
        LauncherMediaIconButton(
            iconRes = if (isPlaying) R.drawable.pause else R.drawable.play,
            iconSize = playIconSize,
            buttonSize = playButtonSize,
            enabled = interactionEnabled && playEnabled,
            activeColorOverride = contentColorOverride,
            onClick = onPlayPause,
        )
        LauncherMediaIconButton(
            iconRes = R.drawable.next_track,
            enabled = interactionEnabled && enabled,
            iconSize = iconSize,
            buttonSize = buttonSize,
            activeColorOverride = contentColorOverride,
            onClick = onNext,
        )
        if (showLike) {
            IconButton(
                onClick = onLike,
                enabled = interactionEnabled,
                modifier = Modifier.size(buttonSize),
            ) {
                Icon(
                    painter = painterResource(
                        if (isLiked) R.drawable.ic_launcher_heart
                        else R.drawable.ic_launcher_heart_outline,
                    ),
                    contentDescription = null,
                    tint = if (isLiked) likedColor else primaryTextColor,
                    modifier = Modifier.size(heartIconSize),
                )
            }
        }
    }
}

@Composable
private fun LauncherMediaIconButton(
    iconRes: Int,
    onClick: () -> Unit,
    enabled: Boolean = true,
    iconSize: Dp = 27.6.dp,
    buttonSize: Dp = 46.dp,
    activeColorOverride: Color? = null,
) {
    val isDark = LauncherThemeState.darkTheme
    val activeColor = activeColorOverride
        ?: if (isDark) LauncherColors.LeftTextPrimary else Color(0xFF111827)
    val disabledColor = activeColorOverride?.copy(alpha = 0.45f)
        ?: if (isDark) LauncherColors.TextMuted else Color(0xFF9CA3AF)

    IconButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.size(buttonSize),
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = null,
            tint = if (enabled) activeColor else disabledColor,
            modifier = Modifier.size(iconSize),
        )
    }
}

private fun openNotificationListenerSettings(context: Context) {
    launchSystemSettingsInFreeform(context, Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
}

@Composable
private fun RotatingPlayerNameText(
    text: String,
    playButtonSize: Dp,
    textColor: Color,
    animate: Boolean,
    textScale: Float = 1.0f,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val fontSizePx = with(density) { (10.dp * textScale).toPx() }
    val playButtonRadiusPx = with(density) { playButtonSize.toPx() / 2f }
    val pathRadiusPx = playButtonRadiusPx + with(density) { 10.dp.toPx() }

    val paint = remember(textColor, fontSizePx) {
        android.graphics.Paint().apply {
            isAntiAlias = true
            textSize = fontSizePx
            color = textColor.toArgb()
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        }
    }

    val formattedText = remember(text, pathRadiusPx, fontSizePx, paint) {
        if (text.isBlank()) ""
        else {
            val circumference = (2 * Math.PI * pathRadiusPx).toFloat()
            val count = 3
            val sectorLength = circumference / count
            val textWidth = paint.measureText(text)
            val bulletWidth = paint.measureText(" • ")
            val availableSpace = (sectorLength - textWidth - bulletWidth).coerceAtLeast(0f)
            val sidePaddingSpace = availableSpace / 2f
            val spaceWidth = paint.measureText(" ")
            val spacesCount = if (spaceWidth > 0f) (sidePaddingSpace / spaceWidth).toInt().coerceAtLeast(1) else 2
            val padding = " ".repeat(spacesCount.coerceIn(1, 25))
            val sectorUnit = "$padding$text$padding • "
            sectorUnit.repeat(count)
        }
    }

    // Pre-render the circular label once into an offscreen Bitmap so frames never invoke
    // nativeCanvas.drawTextOnPath; old bitmaps are left to GC so RenderThread is never raced.
    val preRenderedBitmap: ImageBitmap? = remember(formattedText, textColor, fontSizePx, pathRadiusPx) {
        if (formattedText.isBlank()) {
            null
        } else {
            val textMarginPx = maxOf(abs(paint.fontMetrics.top) + 4f, fontSizePx * 1.5f)
            val bitmapSizePx = ceil((pathRadiusPx + textMarginPx) * 2f).toInt().coerceIn(1, 1024)
            val bitmap = createBitmap(bitmapSizePx, bitmapSizePx, android.graphics.Bitmap.Config.ARGB_8888)
            val center = bitmapSizePx / 2f
            val path = android.graphics.Path().apply {
                addCircle(center, center, pathRadiusPx, android.graphics.Path.Direction.CW)
            }
            android.graphics.Canvas(bitmap).drawTextOnPath(formattedText, path, 0f, 0f, paint)
            bitmap.prepareToDraw()
            bitmap.asImageBitmap()
        }
    }

    val rotationAngleState = remember { mutableFloatStateOf(0f) }
    val activeClock = rememberSynced30FpsClock()

    DisposableEffect(activeClock, animate, preRenderedBitmap != null) {
        if (!animate || preRenderedBitmap == null) return@DisposableEffect onDispose {}
        val unregister = activeClock.registerListener(tickDivisor = ROTATING_PLAYER_NAME_CLOCK_TICK_DIVISOR) { _, deltaNs ->
            val nextAngle = advanceRotatingPlayerNameAngle(
                currentAngleDeg = rotationAngleState.floatValue,
                deltaNs = deltaNs,
            )
            if (nextAngle != null) {
                rotationAngleState.floatValue = nextAngle
            }
        }
        onDispose { unregister() }
    }

    if (preRenderedBitmap != null) {
        val bitmapSizeDp = with(density) { preRenderedBitmap.width.toDp() }
        Box(
            modifier = modifier,
            contentAlignment = Alignment.Center,
        ) {
            // Rotate in DrawScope instead of Modifier.graphicsLayer { rotationZ = ... }:
            // changing graphicsLayer positional properties triggers NodeCoordinator ->
            // owner.onLayoutChange -> checkForSemanticsChanges every ~100 ms when an
            // AccessibilityService is active, burning ~4s of UI-thread CPU per 20s.
            Canvas(modifier = Modifier.requiredSize(bitmapSizeDp)) {
                val topLeft = Offset(
                    x = (size.width - preRenderedBitmap.width) / 2f,
                    y = (size.height - preRenderedBitmap.height) / 2f,
                )
                rotate(degrees = rotationAngleState.floatValue) {
                    drawImage(
                        image = preRenderedBitmap,
                        topLeft = topLeft,
                    )
                }
            }
        }
    }
}
