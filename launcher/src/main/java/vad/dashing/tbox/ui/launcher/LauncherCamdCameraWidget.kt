package vad.dashing.tbox.ui.launcher

import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import vad.dashing.tbox.R
import vad.dashing.tbox.camd.CamdCameraRepository
import vad.dashing.tbox.camd.CamdCameraWidgetController
import vad.dashing.tbox.camd.CamdConnectionStatus
import vad.dashing.tbox.camd.CamdSocketClient
import vad.dashing.tbox.camd.CamdWindowBounds
import vad.dashing.tbox.camd.shouldShowCamdWidgetVideo

private val camdWidgetCloseScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

@Composable
internal fun LauncherCamdCameraWidget(
    spec: CustomWidgetSpec,
    surface: CustomWidgetRenderSurface,
    isDark: Boolean,
    isDragOrEditMode: Boolean,
    isPageActive: Boolean,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current

    var isResumed by remember {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> isResumed = true
                Lifecycle.Event.ON_PAUSE,
                Lifecycle.Event.ON_STOP,
                Lifecycle.Event.ON_DESTROY,
                -> isResumed = false
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val isAvmActive by LauncherAvmRepository.isAvmActive.collectAsStateWithLifecycle()
    val isTopShadeShowing by LauncherTopShadeWindow.isShowingFlow.collectAsStateWithLifecycle()
    val isDesktopCamOpen by CamdCameraRepository.isDesktopCamerasOpen.collectAsStateWithLifecycle()
    val isReverseCamOpen by CamdCameraRepository.isReverseCamerasOpen.collectAsStateWithLifecycle()
    val turnSignalCam by CamdCameraRepository.activeTurnSignalCamera.collectAsStateWithLifecycle()
    val camdStatus by CamdCameraRepository.status.collectAsStateWithLifecycle()
    val isTimedRecActive by CamdCameraWidgetController.isTimedRecordingActive.collectAsStateWithLifecycle()
    val remainingRecSec by CamdCameraWidgetController.remainingRecordingSeconds.collectAsStateWithLifecycle()
    val isPhotoBusy by CamdCameraWidgetController.isPhotoCaptureBusy.collectAsStateWithLifecycle()

    val actionErrorText = stringResource(R.string.widget_camd_camera_action_error)
    val photoSavedText = stringResource(R.string.widget_camd_camera_photo_saved)
    val photoCd = stringResource(R.string.widget_camd_camera_photo_cd)

    val isInstalled = remember(context, camdStatus) { CamdSocketClient.isInstalled(context) }
    val connected = camdStatus as? CamdConnectionStatus.Connected
    val isRecording = isTimedRecActive || (connected?.recActive == true) || (connected?.recEnabled == true)
    val showTimerPill = spec.camdShowVideoButton && isTimedRecActive
    val hasButtons = spec.camdShowVideoButton || spec.camdShowPhotoButton

    var videoBoundsInWindow by remember { mutableStateOf<Rect?>(null) }

    val effectivePageActive = when (surface) {
        CustomWidgetRenderSurface.TOP_SHADE -> isPageActive && isTopShadeShowing
        CustomWidgetRenderSurface.DESKTOP -> isPageActive && !isTopShadeShowing
        CustomWidgetRenderSurface.PREVIEW -> false
    }

    val canShowOverlay = surface != CustomWidgetRenderSurface.PREVIEW &&
        !isDragOrEditMode &&
        shouldShowCamdWidgetVideo(
            isInstalled = isInstalled,
            isAvmActive = isAvmActive,
            isDesktopCamerasOpen = isDesktopCamOpen,
            isReverseCamerasOpen = isReverseCamOpen,
            hasTurnSignalCamera = turnSignalCam != null,
            isPageActive = effectivePageActive,
            isLifecycleResumed = isResumed,
        )

    LaunchedEffect(spec.id, spec.camdPreset, canShowOverlay, videoBoundsInWindow) {
        if (surface == CustomWidgetRenderSurface.PREVIEW) return@LaunchedEffect
        val rect = videoBoundsInWindow
        val screen = LauncherEmbeddedBoundsState.screenBounds
        val dispW = (screen?.width()?.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels).toFloat()
        val dispH = (screen?.height()?.takeIf { it > 0 } ?: resources.displayMetrics.heightPixels).toFloat()
        val isOffScreen = rect == null ||
            rect.width <= 4f ||
            rect.height <= 4f ||
            dispW <= 0f ||
            dispH <= 0f ||
            rect.top < 0f ||
            rect.left < 0f ||
            rect.bottom > dispH ||
            rect.right > dispW
        if (!canShowOverlay || isOffScreen) {
            CamdCameraWidgetController.closeWidgetWindow(context, spec.id)
            return@LaunchedEffect
        }
        val normBounds = CamdWindowBounds(
            x = (rect.left / dispW).coerceIn(0f, 0.95f),
            y = (rect.top / dispH).coerceIn(0f, 0.95f),
            w = (rect.width / dispW).coerceIn(0.05f, 1f),
            h = (rect.height / dispH).coerceIn(0.05f, 1f),
        )
        CamdCameraWidgetController.syncWidgetWindow(
            context = context,
            widgetId = spec.id,
            presetOrId = spec.camdPreset,
            bounds = normBounds,
            shouldShow = true,
            targetWidthPx = rect.width,
            targetHeightPx = rect.height,
        )
    }

    DisposableEffect(spec.id) {
        onDispose {
            if (surface != CustomWidgetRenderSurface.PREVIEW) {
                camdWidgetCloseScope.launch {
                    CamdCameraWidgetController.closeWidgetWindow(context.applicationContext, spec.id)
                }
            }
        }
    }

    val primaryText = if (isDark) Color.White else Color(0xFF111827)
    val secondaryText = if (isDark) Color.White.copy(alpha = 0.72f) else Color(0xFF4B5563)
    val dividerColor = if (isDark) Color.White.copy(alpha = 0.12f) else Color.Black.copy(alpha = 0.10f)
    val presetTitle = spec.camdPreset.trim().ifEmpty {
        stringResource(R.string.widget_camd_camera_default_preset)
    }
    val statusText = when {
        !isInstalled -> stringResource(R.string.widget_camd_camera_not_installed)
        isAvmActive -> stringResource(R.string.widget_camd_camera_avm_active)
        surface == CustomWidgetRenderSurface.PREVIEW -> presetTitle
        isDesktopCamOpen || isReverseCamOpen || turnSignalCam != null ->
            stringResource(R.string.widget_camd_camera_paused_other_cam)
        else -> presetTitle
    }

    val interactive = surface != CustomWidgetRenderSurface.PREVIEW && !isDragOrEditMode

    // Background transparency is governed by the surfaceModifier passed from LauncherCustomWidgetView.
    Column(modifier = modifier.fillMaxSize()) {
        // Video area strictly above the bottom panel so the panel never covers the camera image.
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .onGloballyPositioned { coords ->
                    videoBoundsInWindow = coords.boundsInWindow()
                },
            contentAlignment = Alignment.Center,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.padding(12.dp),
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_camd_photo),
                    contentDescription = null,
                    tint = secondaryText.copy(alpha = 0.7f),
                    modifier = Modifier.size(30.dp),
                )
                Text(
                    text = statusText,
                    color = primaryText.copy(alpha = 0.85f),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        // Bottom control bar inherits system transparency from the widget surfaceModifier.
        if (hasButtons) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(dividerColor),
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .padding(horizontal = 10.dp),
            ) {
                // Left edge: video recording circular button (+ countdown pill when active).
                if (spec.camdShowVideoButton) {
                    val recBorder = if (isRecording) {
                        Color(0xFFEF4444)
                    } else if (isDark) {
                        Color.White.copy(alpha = 0.28f)
                    } else {
                        Color.Black.copy(alpha = 0.20f)
                    }
                    val recFill = if (isRecording) {
                        Color(0xFFEF4444)
                    } else if (isDark) {
                        Color.White.copy(alpha = 0.90f)
                    } else {
                        Color(0xFF374151)
                    }
                    val recBg = if (isRecording) {
                        Color(0xFFEF4444).copy(alpha = 0.18f)
                    } else if (isDark) {
                        Color.White.copy(alpha = 0.10f)
                    } else {
                        Color.Black.copy(alpha = 0.06f)
                    }
                    Row(
                        modifier = Modifier.align(Alignment.CenterStart),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(recBg)
                                .border(1.5.dp, recBorder, CircleShape)
                                .clickable(enabled = interactive) {
                                    scope.launch {
                                        val res = CamdCameraWidgetController.toggleTimedVideoRecording(
                                            context = context,
                                            durationMinutes = spec.camdVideoDurationMinutes,
                                        )
                                        if (res.isFailure) {
                                            Toast.makeText(context, actionErrorText, Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Canvas(modifier = Modifier.size(16.dp)) {
                                drawCircle(color = recFill)
                            }
                        }
                        if (showTimerPill) {
                            val badgeText = if (remainingRecSec > 0) {
                                formatTripTrackDuration(remainingRecSec.toLong())
                            } else {
                                "∞"
                            }
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color(0xFFEF4444).copy(alpha = 0.18f))
                                    .border(1.dp, Color(0xFFEF4444).copy(alpha = 0.65f), RoundedCornerShape(8.dp))
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                            ) {
                                Text(
                                    text = badgeText,
                                    color = Color(0xFFEF4444),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }

                // Center: preset title strictly centered in the panel.
                val sideReserveDp = if (showTimerPill) 96.dp else 48.dp
                Text(
                    text = presetTitle,
                    color = primaryText.copy(alpha = 0.90f),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(horizontal = sideReserveDp),
                )

                // Right edge: photo capture circular button.
                if (spec.camdShowPhotoButton) {
                    val photoBorder = if (isDark) Color.White.copy(alpha = 0.28f) else Color.Black.copy(alpha = 0.20f)
                    val photoBg = if (isDark) Color.White.copy(alpha = 0.10f) else Color.Black.copy(alpha = 0.06f)
                    val photoTint = if (isDark) Color.White else Color(0xFF1F2937)
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(photoBg)
                            .border(1.5.dp, photoBorder, CircleShape)
                            .clickable(enabled = interactive && !isPhotoBusy) {
                                scope.launch {
                                    val res = CamdCameraWidgetController.captureAndSaveWidgetPhoto(
                                        context = context,
                                        presetOrId = spec.camdPreset,
                                    )
                                    Toast.makeText(
                                        context,
                                        if (res.isSuccess) photoSavedText else actionErrorText,
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (isPhotoBusy) {
                            CircularProgressIndicator(
                                color = photoTint,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(16.dp),
                            )
                        } else {
                            Icon(
                                painter = painterResource(R.drawable.ic_camd_photo),
                                contentDescription = photoCd,
                                tint = photoTint,
                                modifier = Modifier.size(19.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}
