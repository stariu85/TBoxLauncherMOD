package vad.dashing.tbox.ui.launcher

import android.content.Context
import android.graphics.PixelFormat
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material3.Icon
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import vad.dashing.tbox.LauncherHomeActivity
import vad.dashing.tbox.LauncherHomeActivityHolder
import vad.dashing.tbox.R
import vad.dashing.tbox.ui.MyLifecycleOwner
import vad.dashing.tbox.ui.ProvideUiClickSounds
import vad.dashing.tbox.ui.rememberPlaySystemClickSound
import vad.dashing.tbox.ui.theme.TboxAppTheme

/**
 * System overlay floating Home button that stays ALWAYS ON TOP of all external fullscreen / freeform app windows.
 * Compact floating widget (not a full black bar) so the user can always tap to return to TBox Launcher.
 */
internal object LauncherOverlayBar {
    private const val TAG = "LauncherOverlayBar"

    @Volatile
    private var composeView: ComposeView? = null
    private var lifecycleOwner: MyLifecycleOwner? = null
    private var windowManager: WindowManager? = null

    fun isShowing(): Boolean = composeView != null

    fun ensureShowing(context: Context) {
        if (isShowing()) return
        show(context)
    }

    fun show(context: Context): Boolean {
        if (isShowing()) return true
        val activity = LauncherHomeActivityHolder.instance ?: (context as? LauncherHomeActivity)
            ?: return false
        if (activity.isFinishing || activity.isDestroyed) return false
        if (!LauncherAppConfigStore.floatingHomeVisible(activity)) return false
        if (!Settings.canDrawOverlays(activity)) {
            Log.w(TAG, "SYSTEM_ALERT_WINDOW is not granted")
            return false
        }

        val owner = MyLifecycleOwner().also {
            it.setCurrentState(Lifecycle.State.CREATED)
            it.setCurrentState(Lifecycle.State.STARTED)
            it.setCurrentState(Lifecycle.State.RESUMED)
        }
        val wm = activity.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val type = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY

        val screenW = activity.resources.displayMetrics.widthPixels.coerceAtLeast(1920)
        val screenH = activity.resources.displayMetrics.heightPixels.coerceAtLeast(1080)
        val density = activity.resources.displayMetrics.density

        val initialHomeSizeDp = LauncherAppConfigStore.floatingHomeSizeDp(activity)
        val initialButtonDiameterPx = (initialHomeSizeDp * density).toInt()

        val initSlot0 = LauncherEmbeddedBoundsState.slot0Bounds
        val initCols = LauncherAppConfigStore.dockColumns(activity)
        val initX = if (initSlot0 != null && initSlot0.width() > 0) {
            initSlot0.centerX() - initialButtonDiameterPx / 2
        } else {
            val slotUnitWidthPx = (screenW - (24 * density)) / initCols.toFloat()
            ((12 * density) + (slotUnitWidthPx / 2f) - initialButtonDiameterPx / 2f).toInt()
        }

        val initY = if (initSlot0 != null && initSlot0.height() > 0) {
            (screenH - initSlot0.bottom) + (initSlot0.height() - initialButtonDiameterPx) / 2
        } else {
            val bottomBarHeightDp = LauncherAppConfigStore.bottomBarHeightDp(activity)
            val bottomBarHeightPx = (bottomBarHeightDp * density).toInt()
            ((bottomBarHeightPx - initialButtonDiameterPx) / 2).coerceAtLeast(0)
        }

        val params = WindowManager.LayoutParams(
            initialButtonDiameterPx,
            initialButtonDiameterPx,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.START
            x = initX
            y = initY
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
        }

        val view = ComposeView(activity).apply {
            setViewTreeLifecycleOwner(owner)
            setViewTreeSavedStateRegistryOwner(owner)
            setViewTreeViewModelStoreOwner(activity)
            setContent {
                val context = LocalContext.current
                val homeSizeRevision by LauncherAppConfigStore.floatingHomeSizeRevisionFlow.collectAsStateWithLifecycle()
                val currentHomeSizeDp = remember(context, homeSizeRevision) {
                    LauncherAppConfigStore.floatingHomeSizeDp(context)
                }
                val buttonDiameterPx = (currentHomeSizeDp * density).toInt()
                val iconSizeDp = (currentHomeSizeDp * 0.52f).dp

                val slot0State = LauncherEmbeddedBoundsState.slot0Bounds
                val calcCols = LauncherAppConfigStore.dockColumns(context)
                val calcX = if (slot0State != null && slot0State.width() > 0) {
                    slot0State.centerX() - buttonDiameterPx / 2
                } else {
                    val calcSlotUnitWidthPx = (screenW - (24 * density)) / calcCols.toFloat()
                    ((12 * density) + (calcSlotUnitWidthPx / 2f) - buttonDiameterPx / 2f).toInt()
                }
                val calcY = if (slot0State != null && slot0State.height() > 0) {
                    (screenH - slot0State.bottom) + (slot0State.height() - buttonDiameterPx) / 2
                } else {
                    val calcBottomBarHeightDp = LauncherAppConfigStore.bottomBarHeightDp(context)
                    val calcBottomBarHeightPx = (calcBottomBarHeightDp * density).toInt()
                    ((calcBottomBarHeightPx - buttonDiameterPx) / 2).coerceAtLeast(0)
                }

                SideEffect {
                    if (params.width != buttonDiameterPx || params.height != buttonDiameterPx || params.x != calcX || params.y != calcY) {
                        params.gravity = Gravity.BOTTOM or Gravity.START
                        params.width = buttonDiameterPx
                        params.height = buttonDiameterPx
                        params.x = calcX
                        params.y = calcY
                        runCatching { wm.updateViewLayout(this, params) }
                    }
                }

                val isDark = LauncherThemeState.darkTheme
                val buttonBg = if (isDark) Color(0xE6141820) else Color(0xFFE5E7EB)
                val buttonBorder = if (isDark) Color(0x6038BDF8) else Color.Black.copy(alpha = 0.20f)
                val iconTint = if (isDark) LauncherColors.AccentCyan else Color(0xFF4B5563)
                val restartArcColor = Color(0xFFF59E0B)
                val appContext = context.applicationContext
                val scope = rememberCoroutineScope()
                val haptic = LocalHapticFeedback.current
                val holdProgress = remember { Animatable(0f) }

                ProvideUiClickSounds {
                    val playSound = rememberPlaySystemClickSound()
                    val currentPlaySound by rememberUpdatedState(playSound)
                    TboxAppTheme(theme = if (isDark) 2 else 1) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(CircleShape)
                                .background(buttonBg)
                                .border(1.dp, buttonBorder, CircleShape)
                                .drawWithContent {
                                    drawContent()
                                    val progress = holdProgress.value
                                    if (progress > 0f) {
                                        val strokePx = 3.dp.toPx()
                                        val inset = strokePx / 2f
                                        drawArc(
                                            color = restartArcColor,
                                            startAngle = -90f,
                                            sweepAngle = 360f * progress,
                                            useCenter = false,
                                            topLeft = Offset(inset, inset),
                                            size = Size(
                                                (size.width - strokePx).coerceAtLeast(0f),
                                                (size.height - strokePx).coerceAtLeast(0f),
                                            ),
                                            style = Stroke(width = strokePx, cap = StrokeCap.Round),
                                        )
                                    }
                                }
                                .pointerInput(appContext) {
                                    awaitEachGesture {
                                        awaitFirstDown(requireUnconsumed = false)
                                        var restartTriggered = false
                                        val holdJob = scope.launch {
                                            delay(FLOATING_HOME_RESTART_PROGRESS_DELAY_MS)
                                            val remainingMs = (FLOATING_HOME_RESTART_HOLD_MS - FLOATING_HOME_RESTART_PROGRESS_DELAY_MS)
                                                .coerceAtLeast(1L)
                                                .toInt()
                                            holdProgress.animateTo(
                                                targetValue = 1f,
                                                animationSpec = tween(
                                                    durationMillis = remainingMs,
                                                    easing = LinearEasing,
                                                ),
                                            )
                                            restartTriggered = true
                                            currentPlaySound()
                                            runCatching {
                                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            }
                                            triggerEmergencyLauncherRestart(
                                                context = appContext,
                                                source = "OverlayBar:home_long_press_3s",
                                            )
                                        }
                                        try {
                                            val up = waitForUpOrCancellation()
                                            holdJob.cancel()
                                            if (!restartTriggered && up != null) {
                                                currentPlaySound()
                                                val homeCtx = LauncherHomeActivityHolder.instance ?: appContext
                                                goLauncherHome(homeCtx, source = "OverlayBar:home")
                                            }
                                        } finally {
                                            holdJob.cancel()
                                            if (!restartTriggered) {
                                                scope.launch { holdProgress.snapTo(0f) }
                                            }
                                        }
                                    }
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Home,
                                contentDescription = stringResource(R.string.launcher_home_cd),
                                tint = iconTint,
                                modifier = Modifier.size(iconSizeDp),
                            )
                        }
                    }
                }
            }
        }

        return runCatching {
            lifecycleOwner = owner
            windowManager = wm
            wm.addView(view, params)
            composeView = view
            Log.w(TAG, "Floating Home button shown on top of all windows")
            true
        }.onFailure {
            Log.e(TAG, "Unable to add floating Home button", it)
            lifecycleOwner = null
            windowManager = null
            owner.setCurrentState(Lifecycle.State.DESTROYED)
            owner.clear()
        }.getOrDefault(false)
    }

    fun bringToFront() {
        val view = composeView ?: return
        val wm = windowManager ?: return
        val p = view.layoutParams as? WindowManager.LayoutParams ?: return
        runCatching {
            wm.removeViewImmediate(view)
            wm.addView(view, p)
            Log.w(TAG, "LauncherOverlayBar brought to front above settings/overlays")
        }.onFailure {
            Log.w(TAG, "bringToFront failed", it)
        }
    }

    fun hide() {
        val view = composeView ?: return
        composeView = null
        runCatching { windowManager?.removeViewImmediate(view) }
            .onFailure { Log.w(TAG, "Unable to remove floating Home button", it) }
        windowManager = null
        lifecycleOwner?.let { owner ->
            owner.setCurrentState(Lifecycle.State.DESTROYED)
            owner.clear()
        }
        lifecycleOwner = null
        Log.w(TAG, "Floating Home button hidden")
    }
}
