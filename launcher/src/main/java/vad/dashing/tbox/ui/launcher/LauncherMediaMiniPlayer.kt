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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.ui.geometry.Offset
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

internal fun shouldRunMediaMarquee(animate: Boolean, isPlaying: Boolean): Boolean =
    animate && isPlaying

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

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LauncherMediaMiniPlayer(
    modifier: Modifier = Modifier,
    sourceId: String = LAUNCHER_MEDIA_SOURCE_ID,
    animate: Boolean = true,
    animateRotatingName: Boolean = animate,
) {
    val context = LocalContext.current
    val view = LocalView.current
    val res = LocalResources.current
    var defaultRevision by remember { mutableIntStateOf(0) }
    var pickerVisible by remember { mutableStateOf(false) }
    var pickerFallback by remember { mutableStateOf(false) }
    var permissionTick by remember { mutableIntStateOf(0) }
    val playerStates by SharedMediaControlService.playerStates.collectAsStateWithLifecycle()
    val mediaAlphaRevision by LauncherAppConfigStore.mediaCardAlphaRevisionFlow
        .collectAsStateWithLifecycle()
    val mediaCardAlpha = remember(context, mediaAlphaRevision) {
        LauncherAppConfigStore.mediaCardAlpha(context)
    }
    val mediaHeightScaleRevision by LauncherAppConfigStore.mediaCardHeightScaleRevisionFlow
        .collectAsStateWithLifecycle()
    val mediaHeightScale = remember(context, mediaHeightScaleRevision) {
        LauncherAppConfigStore.mediaCardHeightScale(context)
    }
    val disableCoverColorRevision by LauncherAppConfigStore.disableMediaCardCoverColorRevisionFlow
        .collectAsStateWithLifecycle()
    val disableCoverColor = remember(context, disableCoverColorRevision) {
        LauncherAppConfigStore.disableMediaCardCoverColor(context)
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
    val defaultPackage = remember(context, defaultRevision) {
        LauncherAppConfigStore.defaultMediaPackage(context)
    }
    val discoveredPackages by androidx.compose.runtime.produceState<List<String>>(
        initialValue = emptyList(),
        key1 = context,
        key2 = defaultRevision,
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

    val mediaPickerApps by androidx.compose.runtime.produceState<List<LaunchableAppEntry>>(
        initialValue = emptyList(),
        key1 = context,
        key2 = res,
        key3 = mediaPackages,
    ) {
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

    val selectedPackagesRevision by LauncherAppConfigStore.selectedMediaPackagesRevisionFlow
        .collectAsStateWithLifecycle()
    val selectedPackages = remember(context, selectedPackagesRevision, defaultRevision) {
        LauncherAppConfigStore.selectedMediaPackages(context)
    }

    val activeSelectedPackages = remember(mediaPickerApps, selectedPackages, defaultPackage) {
        val appsInSelection = mediaPickerApps.map { it.packageName }.filter { it in selectedPackages }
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
    val audioSource by UniversalCanRepository.audioSourceState.collectAsStateWithLifecycle()
    val canSourceId = remember(sourceId) { "media_mini_player_$sourceId" }
    val stockRadioSelected = isStockRadioSelected(
        headUnitCanMode = headUnitCanMode,
        activePackage = activePkg,
    )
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
            LauncherAppConfigStore.setDefaultMediaPackage(context, nextPkg)
            defaultRevision++
            view.playSoundEffect(SoundEffectConstants.CLICK)
        }
    }

    val swipeModifier = Modifier.pointerInput(activeSelectedPackages, activePkg) {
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
    val openActivePlayer: () -> Unit = {
        activePkg.takeIf { it.isNotBlank() }?.let { pkg ->
            when (pkg) {
                STOCK_RADIO_MEDIA_PACKAGE -> if (radioPlaying || radioSessionExpanded) {
                    launchLauncherApp(context, STOCK_RADIO_APP_PACKAGE)
                } else {
                    switchMbCanAudioSourceToRadio(context)
                }
                BLUETOOTH_MEDIA_PACKAGE -> Unit
                else -> launchLauncherApp(context, pkg)
            }
        }
    }
    val title = mediaState.track
    val artist = mediaState.artist
    val isPlaying = mediaState.isPlaying
    val albumArtBitmap = remember(activePkg, playerStates, title) {
        runCatching {
            SharedMediaControlService.albumArtFor(activePkg)?.asImageBitmap()
        }.getOrNull()
    }

    // Tint the card towards the album art's accent off the Main thread.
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
    val mediaCardColor by rememberSyncedColorAsState(
        targetValue = mediaCardTarget.copy(alpha = mediaCardTarget.alpha * mediaCardAlpha),
        durationMillis = 300,
        tickDivisor = PDC_CLOCK_TICK_DIVISOR,
    )

    val primaryTextColor = if (isDark) LauncherColors.LeftTextPrimary else Color(0xFF111827)
    val secondaryTextColor = if (isDark) LauncherColors.LeftTextSecondary else Color(0xFF4B5563)
    val warningTextColor = if (isDark) LauncherColors.AccentCyan else Color(0xFF0284C7)

    val pickerTitle = stringResource(R.string.launcher_media_bind_player)
    DisposableEffect(Unit) {
        onDispose {
            LauncherOverlayElevator.setHoldSource("media_picker", false)
            LauncherAppPickerOverlayWindow.hide()
        }
    }
    LaunchedEffect(pickerVisible, mediaPickerApps) {
        LauncherOverlayElevator.setHoldSource("media_picker", pickerVisible)
        if (pickerVisible) {
            val shown = LauncherAppPickerOverlayWindow.show(
                context = context,
                title = pickerTitle,
                apps = mediaPickerApps,
                initialSelectedPackages = selectedPackages,
                onConfirm = { newSelected ->
                    LauncherAppConfigStore.setSelectedMediaPackages(context, newSelected)
                    defaultRevision++
                    pickerVisible = false
                },
                onDismiss = { pickerVisible = false },
            )
            pickerFallback = !shown
        } else {
            LauncherAppPickerOverlayWindow.hide()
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
                LauncherAppConfigStore.setSelectedMediaPackages(context, newSelected)
                defaultRevision++
                pickerVisible = false
            },
        )
    }

    val fallbackLabel = stringResource(R.string.launcher_media_bind_player)
    val activePkgLabel = remember(context, res, activePkg, mediaPickerApps, fallbackLabel) {
        mediaPickerApps.firstOrNull { it.packageName == activePkg }?.label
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

    if (expanded) {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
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
                    clickEnabled = activePkg.isNotBlank(),
                )
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .width(0.dp)
                        .clickable(
                            enabled = (stockRadioSelected || notificationAccessGranted) && activePkg.isNotBlank(),
                            onClick = openActivePlayer,
                        ),
                ) {
                    if (stockRadioSelected) {
                        val runMarquee = shouldRunMediaMarquee(animate = effectiveAnimate, isPlaying = radioPlaying)
                        key(activePkgLabel, runMarquee) {
                            SyncedMarqueeText(
                                text = activePkgLabel,
                                style = MaterialTheme.typography.tboxCaption,
                                color = primaryTextColor,
                                fontSize = 14.sp,
                                enabled = runMarquee,
                                iterations = MEDIA_MARQUEE_ITERATIONS,
                                initialDelayMillis = MEDIA_MARQUEE_INITIAL_DELAY_MS,
                                repeatDelayMillis = MEDIA_MARQUEE_REPEAT_DELAY_MS,
                                tickDivisor = 1,
                            )
                        }
                    } else if (!notificationAccessGranted) {
                        Text(
                            text = stringResource(R.string.widget_music_access_required),
                            style = MaterialTheme.typography.tboxCaption,
                            color = warningTextColor,
                            fontSize = 11.sp,
                            maxLines = 2,
                            modifier = Modifier.clickable { openNotificationListenerSettings(context) },
                        )
                    } else {
                        val runMarquee = shouldRunMediaMarquee(animate = effectiveAnimate, isPlaying = isPlaying)
                        key(title, runMarquee) {
                            SyncedMarqueeText(
                                text = title,
                                style = MaterialTheme.typography.tboxCaption,
                                color = primaryTextColor,
                                fontSize = 14.sp,
                                enabled = runMarquee,
                                iterations = MEDIA_MARQUEE_ITERATIONS,
                                initialDelayMillis = MEDIA_MARQUEE_INITIAL_DELAY_MS,
                                repeatDelayMillis = MEDIA_MARQUEE_REPEAT_DELAY_MS,
                                tickDivisor = 1,
                            )
                        }
                        if (artist.isNotBlank()) {
                            key(artist, runMarquee) {
                                SyncedMarqueeText(
                                    text = artist,
                                    style = MaterialTheme.typography.tboxCaption,
                                    color = secondaryTextColor,
                                    fontSize = 12.sp,
                                    enabled = runMarquee,
                                    iterations = MEDIA_MARQUEE_ITERATIONS,
                                    initialDelayMillis = MEDIA_MARQUEE_INITIAL_DELAY_MS,
                                    repeatDelayMillis = MEDIA_MARQUEE_REPEAT_DELAY_MS,
                                    tickDivisor = 1,
                                )
                            }
                        }
                    }
                }
                LauncherMediaMenuButton(onClick = { pickerVisible = true })
            }
            LauncherMediaTransportRow(
                isPlaying = if (stockRadioSelected) radioPlaying else isPlaying,
                enabled = if (stockRadioSelected) true else (notificationAccessGranted && activePkg.isNotBlank()),
                playEnabled = activePkg.isNotBlank(),
                showLike = !stockRadioSelected && notificationAccessGranted,
                isLiked = mediaState.isLiked == true,
                onLike = {
                    if (!stockRadioSelected) {
                        SharedMediaControlService.toggleLike(
                            selectedPackages = monitorPackages,
                            preferredPackage = activePkg,
                        )
                    }
                },
                onPrev = {
                    if (stockRadioSelected) {
                        view.playSoundEffect(SoundEffectConstants.CLICK)
                        seekMbCanRadioStation(forward = false)
                    } else {
                        SharedMediaControlService.skipToPrevious(
                            selectedPackages = monitorPackages,
                            preferredPackage = activePkg,
                        )
                    }
                },
                onPlayPause = {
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
                },
                onNext = {
                    if (stockRadioSelected) {
                        view.playSoundEffect(SoundEffectConstants.CLICK)
                        seekMbCanRadioStation(forward = true)
                    } else {
                        SharedMediaControlService.skipToNext(
                            selectedPackages = monitorPackages,
                            preferredPackage = activePkg,
                        )
                    }
                },
            )
        }
    } else {
        val view = LocalView.current
        var isFlashedState by remember { mutableStateOf(false) }
        val isFlashed by rememberSyncedColorAsState(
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

        val triggerPlayAction = {
            view.playSoundEffect(SoundEffectConstants.CLICK)
            isFlashedState = true
            when (resolveMiniPlayerClickAction(activePackage = activePkg, radioPlaying = radioPlaying)) {
                MiniPlayerClickAction.OPEN_PICKER -> pickerVisible = true
                MiniPlayerClickAction.OPEN_RADIO_APP -> launchLauncherApp(context, STOCK_RADIO_APP_PACKAGE)
                MiniPlayerClickAction.SWITCH_TO_RADIO -> switchMbCanAudioSourceToRadio(context)
                MiniPlayerClickAction.PLAY_PAUSE -> SharedMediaControlService.playPause(
                    context = context,
                    selectedPackages = monitorPackages.ifEmpty { setOf(activePkg) },
                    preferredPackage = activePkg,
                    keepPlayerForeground = false,
                    launchAppIfNeeded = true,
                )
            }
        }

        val playButtonSize = activePlayerHeight * 0.6f
        val radioPlayingIconSize = (playButtonSize + 40.dp)
            .coerceAtMost((activePlayerHeight - 4.dp).coerceAtLeast(playButtonSize))
        Box(
            modifier = modifier
                .fillMaxWidth()
                .height(activePlayerHeight)
                .clip(RoundedCornerShape(16.dp))
                .background(mediaCardColor)
                .background(isFlashed)
                .then(swipeModifier)
                .clickable(onClick = triggerPlayAction),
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
                LauncherMediaMenuButton(onClick = { pickerVisible = true })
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
    onClick: () -> Unit,
    clickEnabled: Boolean,
) {
    val isDark = LauncherThemeState.darkTheme
    val placeholderBg = if (isDark) LauncherColors.LeftPanelBg else Color(0xFFF3F4F6)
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
private fun LauncherMediaMenuButton(onClick: () -> Unit) {
    val isDark = LauncherThemeState.darkTheme
    val iconColor = if (isDark) LauncherColors.LeftTextSecondary else Color(0xFF4B5563)

    IconButton(
        onClick = onClick,
        modifier = Modifier.size(36.dp),
    ) {
        Icon(
            Icons.Filled.MoreVert,
            contentDescription = stringResource(R.string.launcher_media_bind_player),
            tint = iconColor,
            modifier = Modifier.size(20.dp),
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
    modifier: Modifier = Modifier,
) {
    val isDark = LauncherThemeState.darkTheme
    val primaryTextColor = if (isDark) LauncherColors.LeftTextPrimary else Color(0xFF111827)
    val likedColor = if (isDark) Color(0xFFE57373) else Color(0xFFE53935)

    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceAround,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LauncherMediaIconButton(
            iconRes = R.drawable.skip_previous,
            enabled = enabled,
            onClick = onPrev,
        )
        LauncherMediaIconButton(
            iconRes = if (isPlaying) R.drawable.pause else R.drawable.play,
            iconSize = 32.2.dp,
            buttonSize = 50.6.dp,
            enabled = playEnabled,
            onClick = onPlayPause,
        )
        LauncherMediaIconButton(
            iconRes = R.drawable.next_track,
            enabled = enabled,
            onClick = onNext,
        )
        if (showLike) {
            IconButton(
                onClick = onLike,
                modifier = Modifier.size(46.dp),
            ) {
                Icon(
                    painter = painterResource(
                        if (isLiked) R.drawable.ic_launcher_heart
                        else R.drawable.ic_launcher_heart_outline,
                    ),
                    contentDescription = null,
                    tint = if (isLiked) likedColor else primaryTextColor,
                    modifier = Modifier.size(25.3.dp),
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
) {
    val isDark = LauncherThemeState.darkTheme
    val activeColor = if (isDark) LauncherColors.LeftTextPrimary else Color(0xFF111827)
    val disabledColor = if (isDark) LauncherColors.TextMuted else Color(0xFF9CA3AF)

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
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val fontSizePx = with(density) { 10.dp.toPx() }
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
