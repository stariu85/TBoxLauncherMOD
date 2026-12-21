package vad.dashing.tbox.api

import vad.dashing.tbox.ui.launcher.LauncherAppLaunchMode
import vad.dashing.tbox.ui.launcher.VirtualDisplayLayoutMode
import vad.dashing.tbox.ui.launcher.VirtualDisplayUiState

internal data class DclVirtualDisplayApiState(
    val splitVisible: Boolean,
    val leftPackage: String,
    val rightPackage: String,
    val splitRatio: Float,
) {
    companion object {
        val INACTIVE = DclVirtualDisplayApiState(
            splitVisible = false,
            leftPackage = "",
            rightPackage = "",
            splitRatio = 0.5f,
        )
    }
}

internal fun resolveDclVirtualDisplayApiState(
    virtualDisplayModeEffective: Boolean,
    state: VirtualDisplayUiState,
): DclVirtualDisplayApiState {
    if (!virtualDisplayModeEffective || state.mode != VirtualDisplayLayoutMode.SPLIT) {
        return DclVirtualDisplayApiState.INACTIVE
    }
    val leftPackage = state.primaryPackage?.takeIf { it.isNotBlank() }
        ?: return DclVirtualDisplayApiState.INACTIVE
    val rightPackage = state.secondaryPackage?.takeIf { it.isNotBlank() }
        ?: return DclVirtualDisplayApiState.INACTIVE

    return DclVirtualDisplayApiState(
        splitVisible = true,
        leftPackage = leftPackage,
        rightPackage = rightPackage,
        splitRatio = state.splitLeftRatio,
    )
}

internal fun shouldPreserveVirtualDisplaySplit(
    packageName: String,
    launchMode: LauncherAppLaunchMode,
    state: DclVirtualDisplayApiState,
): Boolean = launchMode == LauncherAppLaunchMode.EMBEDDED &&
    state.splitVisible &&
    (packageName == state.leftPackage || packageName == state.rightPackage)

internal fun shouldPreserveActiveFullWidth(
    packageName: String,
    launchMode: LauncherAppLaunchMode,
    virtualDisplayModeEffective: Boolean,
    vdState: VirtualDisplayUiState,
    activeAppPackage: String? = null,
    activeLaunchMode: LauncherAppLaunchMode? = null,
): Boolean {
    if (launchMode != LauncherAppLaunchMode.EMBEDDED || packageName.isBlank()) {
        return false
    }
    if (virtualDisplayModeEffective) {
        return vdState.mode == VirtualDisplayLayoutMode.FULL_WIDTH &&
            vdState.primaryPackage == packageName
    }
    return activeAppPackage == packageName &&
        activeLaunchMode == LauncherAppLaunchMode.FULL_WIDTH
}

internal fun resolveEffectiveApiLaunchMode(
    requestedMode: LauncherAppLaunchMode,
    configuredMode: LauncherAppLaunchMode,
): LauncherAppLaunchMode = when {
    requestedMode == LauncherAppLaunchMode.EMBEDDED &&
        configuredMode == LauncherAppLaunchMode.FULL_WIDTH -> LauncherAppLaunchMode.FULL_WIDTH
    requestedMode == LauncherAppLaunchMode.EMBEDDED &&
        configuredMode == LauncherAppLaunchMode.FREE_WINDOW -> LauncherAppLaunchMode.FREE_WINDOW
    else -> requestedMode
}
