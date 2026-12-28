package vad.dashing.tbox.ui.launcher

import android.content.Context
import android.graphics.PixelFormat
import android.graphics.Rect
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.IntOffset
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import vad.dashing.tbox.CanDataViewModel
import vad.dashing.tbox.LauncherHomeActivity
import vad.dashing.tbox.LauncherHomeActivityHolder
import vad.dashing.tbox.TboxViewModel
import vad.dashing.tbox.ui.ProvideUiClickSounds
import vad.dashing.tbox.ui.theme.TboxAppTheme
import kotlin.math.roundToInt

/**
 * System overlay host for [LauncherNewSettingsScreen] used in Virtual Display mode.
 *
 * Positioned over the embedded virtual display zone (between top header bar and bottom dock bar,
 * right of the ADAS panel when visible) and styled identically to a virtual display card
 * (floating margins, shadow, optional border, panel transparency frosted backdrop, and 16dp
 * rounded corners in modern floating UI, or edge-to-edge surface in classic UI).
 */
internal object LauncherNewSettingsOverlayWindow {
    private const val TAG = "LauncherNewSettingsWin"

    private val overlayWindow = ManagedComposeOverlayWindow(TAG)
    private val _isShowingFlow = MutableStateFlow(false)
    val isShowingFlow: StateFlow<Boolean> = _isShowingFlow.asStateFlow()

    fun isShowing(): Boolean = overlayWindow.isShowing

    fun hasWindowFocus(): Boolean = overlayWindow.hasWindowFocus()

    fun show(context: Context): Boolean {
        if (isShowing()) return true
        val activity = LauncherHomeActivityHolder.instance ?: (context as? LauncherHomeActivity)
            ?: return false
        if (activity.isFinishing || activity.isDestroyed) return false
        if (!LauncherAppConfigStore.useNewSettingsView(activity)) return false
        if (!Settings.canDrawOverlays(activity)) {
            Log.w(TAG, "SYSTEM_ALERT_WINDOW is not granted")
            return false
        }

        val initialBounds = calculateNewSettingsOverlayBounds(activity)
        val params = WindowManager.LayoutParams(
            initialBounds.width(),
            initialBounds.height(),
            initialBounds.left,
            initialBounds.top,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
        }

        val provider = ViewModelProvider(activity)
        val tboxViewModel = provider[TboxViewModel::class.java]
        val canViewModel = provider[CanDataViewModel::class.java]

        // Capture fresh ProgramWindow snapshots before adding the settings overlay so widgets
        // swap immediately from live SurfaceViews to screenshots.
        LauncherProgramWindowSnapshotStore.captureAllNow()
        val shown = overlayWindow.show(
            context = activity,
            params = params,
            viewModelStoreOwner = activity,
            focusableBackHandler = { closeVehicleSettingsOverlay(activity) },
            logWindowFocus = true,
        ) {
            val useNewSettingsViewRevision by LauncherAppConfigStore.useNewSettingsViewRevisionFlow
                .collectAsStateWithLifecycle()
            val useNewSettingsView = remember(activity, useNewSettingsViewRevision) {
                LauncherAppConfigStore.useNewSettingsView(activity)
            }
            LaunchedEffect(useNewSettingsView) {
                if (!useNewSettingsView) {
                    closeVehicleSettingsOverlay(activity)
                }
            }

            val adasPanelRevision by LauncherAppConfigStore.adasPanelVisibleRevisionFlow
                .collectAsStateWithLifecycle()
            val sidebarWidthRevision by LauncherAppConfigStore.sidebarWidthRevisionFlow
                .collectAsStateWithLifecycle()
            val topBarHeightRevision by LauncherAppConfigStore.topBarHeightRevisionFlow
                .collectAsStateWithLifecycle()
            val bottomBarHeightRevision by LauncherAppConfigStore.bottomBarHeightRevisionFlow
                .collectAsStateWithLifecycle()
            val contentRowBounds by LauncherEmbeddedBoundsState.contentRowBoundsFlow
                .collectAsStateWithLifecycle()
            val leftPanelBounds by LauncherEmbeddedBoundsState.leftPanelBoundsFlow
                .collectAsStateWithLifecycle()

            val adasPanelVisible = remember(activity, adasPanelRevision) {
                LauncherAppConfigStore.adasPanelVisible(activity)
            }
            val floatingUiRevision by LauncherAppConfigStore.experimentalFloatingUiRevisionFlow
                .collectAsStateWithLifecycle()
            val floatingUiEnabled = remember(activity, floatingUiRevision) {
                LauncherAppConfigStore.experimentalFloatingUi(activity)
            }
            val cardBorderRevision by LauncherAppConfigStore.floatingUiCardBorderRevisionFlow
                .collectAsStateWithLifecycle()
            val cardBorderEnabled = remember(activity, cardBorderRevision) {
                LauncherAppConfigStore.floatingUiCardBorder(activity)
            }
            val ambilightState = LauncherActiveAmbilightState.currentState.value
                ?: LauncherAmbilightUiState.Disabled
            var overlayWindowBounds by remember { mutableStateOf(initialBounds) }

            LaunchedEffect(
                adasPanelRevision,
                sidebarWidthRevision,
                topBarHeightRevision,
                bottomBarHeightRevision,
                contentRowBounds,
                leftPanelBounds,
            ) {
                overlayWindowBounds = updateWindowBounds(activity)
            }

            LauncherDevScaleProvider {
                ProvideUiClickSounds {
                    TboxAppTheme(theme = 2) {
                        CompositionLocalProvider(LocalLauncherAmbilightState provides ambilightState) {
                            BackHandler {
                                closeVehicleSettingsOverlay(activity)
                            }
                            LauncherNewSettingsCardContainer(
                                floatingUiEnabled = floatingUiEnabled,
                                cardBorderEnabled = cardBorderEnabled,
                                adasPanelVisible = adasPanelVisible,
                                ambilightState = ambilightState,
                                windowOffsetPx = IntOffset(
                                    overlayWindowBounds.left,
                                    overlayWindowBounds.top,
                                ),
                                modifier = Modifier
                                    .fillMaxSize()
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null,
                                        onClick = {},
                                    ),
                            ) {
                                LauncherNewSettingsScreen(
                                    canViewModel = canViewModel,
                                    tboxViewModel = tboxViewModel,
                                    onClose = { closeVehicleSettingsOverlay(activity) },
                                    applyBackground = false,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                        }
                    }
                }
            }
        }

        if (!shown) {
            _isShowingFlow.value = false
            return false
        }

        _isShowingFlow.value = true
        overlayWindow.composeView?.requestFocus()
        LauncherOverlayBar.bringToFront()
        LauncherEdgeGestureOverlay.bringToFront()
        LauncherVirtualDisplayFocusController.syncHostWindowFocus(
            activity,
            reason = "new_settings_overlay_shown",
        )
        Log.w(TAG, "new settings overlay shown bounds=$initialBounds")
        return true
    }

    private fun updateWindowBounds(context: Context): Rect {
        val bounds = calculateNewSettingsOverlayBounds(context)
        val view = overlayWindow.composeView ?: return bounds
        if (!view.isAttachedToWindow) return bounds
        val params = (view.layoutParams as? WindowManager.LayoutParams) ?: return bounds
        if (params.x == bounds.left &&
            params.y == bounds.top &&
            params.width == bounds.width() &&
            params.height == bounds.height()
        ) {
            return bounds
        }
        params.x = bounds.left
        params.y = bounds.top
        params.width = bounds.width()
        params.height = bounds.height()
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return bounds
        runCatching { wm.updateViewLayout(view, params) }
            .onFailure { Log.w(TAG, "Unable to update new settings overlay bounds: ${it.message}") }
        return bounds
    }

    fun hide() {
        val wasShowing = overlayWindow.hide()
        _isShowingFlow.value = false
        if (!wasShowing) return
        LauncherVehicleSettingsUiState.markClosed()
        LauncherOverlayElevator.setHoldSource("vehicle_settings", false)
        LauncherVirtualDisplayFocusController.syncHostWindowFocus(
            reason = "new_settings_overlay_hidden",
        )
        Log.w(TAG, "new settings overlay hidden")
    }
}

internal fun calculateNewSettingsOverlayBounds(context: Context): Rect {
    val activity = LauncherHomeActivityHolder.instance ?: (context as? LauncherHomeActivity)
    val metrics = (activity ?: context).resources.displayMetrics
    val effectiveDensity = metrics.density * LauncherDevScaleState.scale
    val screenW = metrics.widthPixels.coerceAtLeast(1920)
    val screenH = metrics.heightPixels.coerceAtLeast(1080)

    val adasVisible = LauncherAppConfigStore.adasPanelVisible(context)
    val sidebarDp = LauncherAppConfigStore.sidebarWidthDp(context)
    val topBarDp = LauncherAppConfigStore.topBarHeightDp(context)
    val bottomBarDp = LauncherAppConfigStore.bottomBarHeightDp(context)

    val fallbackTop = (topBarDp * effectiveDensity).roundToInt().coerceIn(0, screenH / 3)
    val fallbackBottom = (screenH - (bottomBarDp * effectiveDensity).roundToInt())
        .coerceIn(fallbackTop + 200, screenH)
    val fallbackSidebarWidth = if (adasVisible) (sidebarDp * effectiveDensity).roundToInt() else 0

    val contentRow = LauncherEmbeddedBoundsState.contentRowBounds
    val measuredLeftPanel = LauncherEmbeddedBoundsState.leftPanelBounds

    val top = LauncherEmbeddedBoundsState.topHeaderBottomPx.takeIf { it > 0 }
        ?: contentRow?.top?.takeIf { it >= 0 }
        ?: fallbackTop
    val bottom = LauncherEmbeddedBoundsState.bottomBarTopPx.takeIf { it > top }
        ?: contentRow?.bottom?.takeIf { it > top }
        ?: fallbackBottom
    val left = if (adasVisible) {
        measuredLeftPanel?.right?.takeIf { it > 0 } ?: fallbackSidebarWidth
    } else {
        contentRow?.left?.takeIf { it >= 0 } ?: 0
    }
    val right = contentRow?.right?.takeIf { it > left }
        ?: LauncherEmbeddedBoundsState.screenBounds?.right?.takeIf { it > left }
        ?: screenW

    return Rect(
        left,
        top,
        right.coerceAtLeast(left + 300),
        bottom.coerceAtLeast(top + 300),
    )
}
