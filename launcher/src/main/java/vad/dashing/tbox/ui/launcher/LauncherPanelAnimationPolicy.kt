package vad.dashing.tbox.ui.launcher

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import vad.dashing.tbox.LauncherHomeActivityHolder
import vad.dashing.tbox.LauncherVehicleSettingsActivity
import vad.dashing.tbox.LauncherWindowState
import vad.dashing.tbox.camd.CamdCameraRepository
import vad.dashing.tbox.camd.CamdConnectionStatus
import vad.dashing.tbox.camd.CamdWidgetCameraMode
import vad.dashing.tbox.mbcan.TurnSignalSide

internal data class RightPanelAnimationSnapshot(
    val isFirstDrawComplete: Boolean,
    val isActivityStarted: Boolean,
    val isWindowFocused: Boolean,
    val hiddenForExternalApp: Boolean,
    val hasVisibleVirtualDisplays: Boolean = false,
    val freeWindowDesktopActive: Boolean = false,
    val activeAppPackage: String?,
    val isActiveAppFullscreen: Boolean,
    val isTopShadeOpen: Boolean,
    val isVehicleSettingsOpen: Boolean,
    val isVehicleSettingsOverlayShowing: Boolean,
    val isVehicleSettingsActivityOpen: Boolean,
    val isQuickSettingsOpen: Boolean,
    val isAvmActive: Boolean,
    val isCamdCameraActive: Boolean,
) {
    val shouldAnimate: Boolean
        get() = shouldAnimateRightPanel(
            isFirstDrawComplete = isFirstDrawComplete,
            isActivityStarted = isActivityStarted,
            isWindowFocused = isWindowFocused,
            hiddenForExternalApp = hiddenForExternalApp,
            hasVisibleVirtualDisplays = hasVisibleVirtualDisplays,
            freeWindowDesktopActive = freeWindowDesktopActive,
            activeAppPackage = activeAppPackage,
            isActiveAppFullscreen = isActiveAppFullscreen,
            isTopShadeOpen = isTopShadeOpen,
            isVehicleSettingsOpen = isVehicleSettingsOpen,
            isVehicleSettingsOverlayShowing = isVehicleSettingsOverlayShowing,
            isVehicleSettingsActivityOpen = isVehicleSettingsActivityOpen,
            isQuickSettingsOpen = isQuickSettingsOpen,
            isAvmActive = isAvmActive,
            isCamdCameraActive = isCamdCameraActive,
        )

    val shouldAnimateLeftPanel: Boolean
        get() = shouldAnimateLeftPanel(
            isFirstDrawComplete = isFirstDrawComplete,
            isActivityStarted = isActivityStarted,
            isWindowFocused = isWindowFocused,
            hiddenForExternalApp = hiddenForExternalApp,
            activeAppPackage = activeAppPackage,
            isActiveAppFullscreen = isActiveAppFullscreen,
            isTopShadeOpen = isTopShadeOpen,
            isVehicleSettingsOpen = isVehicleSettingsOpen,
            isVehicleSettingsOverlayShowing = isVehicleSettingsOverlayShowing,
            isVehicleSettingsActivityOpen = isVehicleSettingsActivityOpen,
            isQuickSettingsOpen = isQuickSettingsOpen,
            isAvmActive = isAvmActive,
            isCamdCameraActive = isCamdCameraActive,
        )
}

/**
 * Pure predicate deciding whether right-panel / desktop animations (live wallpapers,
 * track title marquee) should run.
 *
 * Uses [isActivityStarted] (onStart/onStop) rather than onResume so animations still run reliably
 * on Android 9 in all Home button modes — including off-screen freeform hiding (`dclwm minimize`
 * to 2000,2000), fullscreen windowing-mode switching, and moveTaskToBack, where a background
 * freeform stack may keep HOME in STARTED instead of RESUMED.
 *
 * Returns `false` whenever an external app or visible virtual display covers the working area,
 * the home window is hidden or stopped, or a shade/settings/overlay/camera (AVM or Camd) is
 * covering the screen. [freeWindowDesktopActive] is the exception for a shrunken VD free window:
 * its uncovered desktop and wallpaper stay alive.
 */
internal fun shouldAnimateRightPanel(
    isFirstDrawComplete: Boolean,
    isActivityStarted: Boolean,
    isWindowFocused: Boolean,
    hiddenForExternalApp: Boolean,
    hasVisibleVirtualDisplays: Boolean = false,
    activeAppPackage: String?,
    isActiveAppFullscreen: Boolean,
    isTopShadeOpen: Boolean,
    isVehicleSettingsOpen: Boolean,
    isVehicleSettingsOverlayShowing: Boolean,
    isVehicleSettingsActivityOpen: Boolean = false,
    isQuickSettingsOpen: Boolean,
    isAvmActive: Boolean,
    isCamdCameraActive: Boolean,
    freeWindowDesktopActive: Boolean = false,
): Boolean {
    if (!isFirstDrawComplete) return false
    if (!isActivityStarted) return false
    if (hiddenForExternalApp) return false
    if (hasVisibleVirtualDisplays && !freeWindowDesktopActive) return false
    if (isTopShadeOpen) return false
    if (isVehicleSettingsOpen || isVehicleSettingsOverlayShowing || isVehicleSettingsActivityOpen) return false
    if (isQuickSettingsOpen) return false
    if (isAvmActive || isCamdCameraActive) return false
    if (!freeWindowDesktopActive && !activeAppPackage.isNullOrBlank()) {
        val recoveredFromFullscreen = isActiveAppFullscreen && isWindowFocused
        if (!recoveredFromFullscreen) return false
    }
    return true
}

/**
 * Pure predicate deciding whether left-panel widget animations (such as the 15 FPS rotating
 * player name ring) should run.
 *
 * Unlike [shouldAnimateRightPanel], keeps running when an external app is open in the right
 * working area (`isActiveAppFullscreen == false`), because the left panel remains visible on
 * screen. Still pauses when a fullscreen external app covers the launcher, when the home window
 * is stopped/hidden, or when a shade/settings/overlay/camera is covering the screen.
 */
internal fun shouldAnimateLeftPanel(
    isFirstDrawComplete: Boolean,
    isActivityStarted: Boolean,
    isWindowFocused: Boolean,
    hiddenForExternalApp: Boolean,
    activeAppPackage: String?,
    isActiveAppFullscreen: Boolean,
    isTopShadeOpen: Boolean,
    isVehicleSettingsOpen: Boolean,
    isVehicleSettingsOverlayShowing: Boolean,
    isVehicleSettingsActivityOpen: Boolean = false,
    isQuickSettingsOpen: Boolean,
    isAvmActive: Boolean,
    isCamdCameraActive: Boolean,
): Boolean {
    if (!isFirstDrawComplete) return false
    if (!isActivityStarted) return false
    if (hiddenForExternalApp) return false
    if (isTopShadeOpen) return false
    if (isVehicleSettingsOpen || isVehicleSettingsOverlayShowing || isVehicleSettingsActivityOpen) return false
    if (isQuickSettingsOpen) return false
    if (isAvmActive || isCamdCameraActive) return false
    return activeAppPackage.isNullOrBlank() || !isActiveAppFullscreen || isWindowFocused
}

/**
 * Determines whether Camd cameras should pause desktop animations / live wallpapers.
 *
 * Turn-signal cameras displayed in circular or rectangular corner windows
 * ([sideCamerasShapeCircle] or [sideCamerasRectCorners] with [activeTurnSignalIsLowSpeed] == false)
 * leave the desktop visible and therefore do NOT pause live wallpapers on the desktop
 * (if an external app or overlay is open, [shouldAnimateRightPanel] still pauses them).
 */
internal fun isCamdCameraActiveForAnimation(
    isDesktopCamerasOpen: Boolean,
    isReverseCamerasOpen: Boolean,
    activeWidgetCameraMode: CamdWidgetCameraMode,
    activeTurnSignalCamera: Int?,
    activeTurnSignalSide: TurnSignalSide?,
    activeTurnSignalIsLowSpeed: Boolean,
    isCornerTurnSignalOpening: Boolean,
    sideCamerasShapeCircle: Boolean,
    sideCamerasRectCorners: Boolean,
    openCamdWindows: List<Int>,
): Boolean {
    if (isDesktopCamerasOpen) return true
    if (isReverseCamerasOpen) return true
    if (activeWidgetCameraMode != CamdWidgetCameraMode.NONE) return true

    val isCornerWindowMode = sideCamerasShapeCircle || sideCamerasRectCorners
    val hasActiveTurnSignal = (activeTurnSignalCamera != null) || (activeTurnSignalSide != null)
    val isCornerTurnSignalActive = hasActiveTurnSignal && !activeTurnSignalIsLowSpeed && isCornerWindowMode

    if (hasActiveTurnSignal && !isCornerTurnSignalActive) {
        return true
    }

    if (openCamdWindows.isNotEmpty()) {
        val singleCornerTurnSignalWindow =
            (isCornerTurnSignalActive || (isCornerTurnSignalOpening && isCornerWindowMode)) &&
                openCamdWindows.size <= 1
        if (!singleCornerTurnSignalWindow) {
            return true
        }
    }

    return false
}

/**
 * Collects all workspace/overlay/camera visibility signals using [Lifecycle.State.CREATED]
 * so `onStop()` (`isStarted = false`) and pause signals are always delivered even after the
 * activity transitions to `STOPPED`.
 */
@Composable
internal fun rememberRightPanelAnimationSnapshot(): RightPanelAnimationSnapshot {
    val context = LocalContext.current
    val isFirstDrawComplete by LauncherHomeActivityHolder.firstDrawFlow
        .collectAsStateWithLifecycle(minActiveState = Lifecycle.State.CREATED)
    val isActivityStarted by LauncherHomeActivityHolder.isStartedFlow
        .collectAsStateWithLifecycle(minActiveState = Lifecycle.State.CREATED)
    val isWindowFocused by LauncherHomeActivityHolder.windowFocusedFlow
        .collectAsStateWithLifecycle(minActiveState = Lifecycle.State.CREATED)
    val hiddenForExternalApp by LauncherWindowState.hiddenForExternalAppFlow
        .collectAsStateWithLifecycle(minActiveState = Lifecycle.State.CREATED)
    val virtualDisplayState by LauncherVirtualDisplayManager.uiState
        .collectAsStateWithLifecycle(minActiveState = Lifecycle.State.CREATED)
    val activeAppPackage by LauncherActiveAppTracker.activeAppPackageFlow
        .collectAsStateWithLifecycle(minActiveState = Lifecycle.State.CREATED)
    val isActiveAppFullscreen by LauncherActiveAppTracker.isFullscreenFlow
        .collectAsStateWithLifecycle(minActiveState = Lifecycle.State.CREATED)
    val isTopShadeOpen by LauncherCar3DModelTrigger.topShadeOpen
        .collectAsStateWithLifecycle(minActiveState = Lifecycle.State.CREATED)
    val isVehicleSettingsOpen = LauncherVehicleSettingsUiState.open
    val isVehicleSettingsOverlayShowing by LauncherVehicleSettingsOverlayWindow.isShowingFlow
        .collectAsStateWithLifecycle(minActiveState = Lifecycle.State.CREATED)
    val isNewSettingsOverlayShowing by LauncherNewSettingsOverlayWindow.isShowingFlow
        .collectAsStateWithLifecycle(minActiveState = Lifecycle.State.CREATED)
    val isDialerOverlayShowing by LauncherDialerOverlayWindow.isShowingFlow
        .collectAsStateWithLifecycle(minActiveState = Lifecycle.State.CREATED)
    val isVehicleSettingsActivityOpen by LauncherVehicleSettingsActivity.isOpenFlow
        .collectAsStateWithLifecycle(minActiveState = Lifecycle.State.CREATED)
    val isQuickSettingsOpen by LauncherAdasQuickSettingsWindow.isShowingFlow
        .collectAsStateWithLifecycle(minActiveState = Lifecycle.State.CREATED)
    val isAvmActive by LauncherAvmRepository.isAvmActive
        .collectAsStateWithLifecycle(minActiveState = Lifecycle.State.CREATED)

    val isDesktopCamerasOpen by CamdCameraRepository.isDesktopCamerasOpen
        .collectAsStateWithLifecycle(minActiveState = Lifecycle.State.CREATED)
    val isReverseCamerasOpen by CamdCameraRepository.isReverseCamerasOpen
        .collectAsStateWithLifecycle(minActiveState = Lifecycle.State.CREATED)
    val activeWidgetCameraMode by CamdCameraRepository.activeWidgetCameraMode
        .collectAsStateWithLifecycle(minActiveState = Lifecycle.State.CREATED)
    val activeTurnSignalCamera by CamdCameraRepository.activeTurnSignalCamera
        .collectAsStateWithLifecycle(minActiveState = Lifecycle.State.CREATED)
    val activeTurnSignalSide by CamdCameraRepository.activeTurnSignalSideFlow
        .collectAsStateWithLifecycle(minActiveState = Lifecycle.State.CREATED)
    val activeTurnSignalIsLowSpeed by CamdCameraRepository.activeTurnSignalIsLowSpeed
        .collectAsStateWithLifecycle(minActiveState = Lifecycle.State.CREATED)
    val isCornerTurnSignalOpening by CamdCameraRepository.isCornerTurnSignalOpening
        .collectAsStateWithLifecycle(minActiveState = Lifecycle.State.CREATED)
    val camdStatus by CamdCameraRepository.status
        .collectAsStateWithLifecycle(minActiveState = Lifecycle.State.CREATED)
    val camdConfigRevision by LauncherAppConfigStore.camdConfigRevisionFlow
        .collectAsStateWithLifecycle(minActiveState = Lifecycle.State.CREATED)
    val sideCamerasShapeCircle = remember(context, camdConfigRevision) {
        LauncherAppConfigStore.camdSideCamerasShapeCircle(context)
    }
    val sideCamerasRectCorners = remember(context, camdConfigRevision) {
        LauncherAppConfigStore.camdSideCamerasRectCorners(context)
    }

    val isCamdCameraActive = isCamdCameraActiveForAnimation(
        isDesktopCamerasOpen = isDesktopCamerasOpen,
        isReverseCamerasOpen = isReverseCamerasOpen,
        activeWidgetCameraMode = activeWidgetCameraMode,
        activeTurnSignalCamera = activeTurnSignalCamera,
        activeTurnSignalSide = activeTurnSignalSide,
        activeTurnSignalIsLowSpeed = activeTurnSignalIsLowSpeed,
        isCornerTurnSignalOpening = isCornerTurnSignalOpening,
        sideCamerasShapeCircle = sideCamerasShapeCircle,
        sideCamerasRectCorners = sideCamerasRectCorners,
        openCamdWindows = (camdStatus as? CamdConnectionStatus.Connected)?.openWindows.orEmpty(),
    )

    return RightPanelAnimationSnapshot(
        isFirstDrawComplete = isFirstDrawComplete,
        isActivityStarted = isActivityStarted,
        isWindowFocused = isWindowFocused,
        hiddenForExternalApp = hiddenForExternalApp,
        hasVisibleVirtualDisplays = virtualDisplayState.hasAnyVisible,
        freeWindowDesktopActive = virtualDisplayState.isFreeWindowDesktopExposed,
        activeAppPackage = activeAppPackage,
        isActiveAppFullscreen = isActiveAppFullscreen,
        isTopShadeOpen = isTopShadeOpen,
        isVehicleSettingsOpen = isVehicleSettingsOpen,
        isVehicleSettingsOverlayShowing = isVehicleSettingsOverlayShowing ||
            isNewSettingsOverlayShowing ||
            isDialerOverlayShowing,
        isVehicleSettingsActivityOpen = isVehicleSettingsActivityOpen,
        isQuickSettingsOpen = isQuickSettingsOpen,
        isAvmActive = isAvmActive,
        isCamdCameraActive = isCamdCameraActive,
    )
}
