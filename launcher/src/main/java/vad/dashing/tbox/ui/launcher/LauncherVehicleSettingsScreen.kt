package vad.dashing.tbox.ui.launcher

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import vad.dashing.tbox.BuildConfig
import vad.dashing.tbox.CanDataViewModel
import vad.dashing.tbox.LauncherHomeActivityHolder
import vad.dashing.tbox.LauncherVehicleSettingsActivity
import vad.dashing.tbox.R
import vad.dashing.tbox.TboxViewModel
import vad.dashing.tbox.assistant.AssistantTrainingRecorder
import vad.dashing.tbox.assistant.LearnedAction
import vad.dashing.tbox.ui.LaunchableAppEntry
import vad.dashing.tbox.ui.theme.tboxCaption

@Volatile
private var classicTargetBeforeSettings: ClassicSavedTarget? = null

internal fun clearClassicTargetBeforeSettings() {
    classicTargetBeforeSettings = null
}

internal fun clearSavedAppsBeforeSettings() {
    classicTargetBeforeSettings = null
    LauncherVirtualDisplayManager.clearSavedStateForSettings()
}

internal fun hideClassicAppsForNewSettings(
    context: Context,
    source: String = "new_settings_open",
) {
    val target = captureVisibleClassicTarget(context)
    classicTargetBeforeSettings = target
    if (target == null) return
    minimizeForeignFreeformTasks(context, source = source)
    LauncherActiveAppTracker.onHomePressed(context)
    LauncherOverlayElevator.bringLauncherToFront(context)
}

internal fun restoreClassicAppsAfterNewSettings(context: Context?) {
    val saved = classicTargetBeforeSettings
    classicTargetBeforeSettings = null
    if (saved == null) return
    val launchContext = LauncherHomeActivityHolder.instance
        ?.takeUnless { it.isFinishing || it.isDestroyed }
        ?: context
        ?: return
    cancelPendingMinimizeTasks()
    val useVdMode = LauncherVirtualDisplayManager.isVirtualDisplayModeEffective(launchContext)
    when (saved) {
        is ClassicSavedTarget.Single -> {
            when (saved.launchKind) {
                ClassicSingleLaunchKind.FULLSCREEN -> {
                    launchLauncherAppFullscreen(
                        context = launchContext,
                        packageName = saved.packageName,
                        recordHistory = false,
                    )
                }
                ClassicSingleLaunchKind.FULL_WIDTH -> {
                    if (useVdMode) {
                        val component = resolveLaunchIntent(launchContext, saved.packageName)
                            ?.component?.flattenToString()
                        LauncherVirtualDisplayManager.launchSingleApp(
                            context = launchContext,
                            packageName = saved.packageName,
                            componentName = component,
                            fullWidth = true,
                        )
                    } else {
                        launchSingleAppInClassicFreeform(
                            context = launchContext,
                            packageName = saved.packageName,
                            componentName = null,
                            fullWidth = true,
                        )
                    }
                }
                ClassicSingleLaunchKind.EMBEDDED -> {
                    if (useVdMode) {
                        val component = resolveLaunchIntent(launchContext, saved.packageName)
                            ?.component?.flattenToString()
                        LauncherVirtualDisplayManager.launchSingleApp(
                            context = launchContext,
                            packageName = saved.packageName,
                            componentName = component,
                            fullWidth = false,
                        )
                    } else {
                        launchSingleAppInClassicFreeform(
                            context = launchContext,
                            packageName = saved.packageName,
                            componentName = null,
                            fullWidth = false,
                            customBounds = saved.bounds?.toAndroidRect(),
                        )
                    }
                }
            }
        }
        is ClassicSavedTarget.Split -> {
            val leftApp = LaunchableAppEntry(
                packageName = saved.leftPackage,
                label = saved.leftPackage,
                icon = null,
                activityName = null,
            )
            val rightApp = LaunchableAppEntry(
                packageName = saved.rightPackage,
                label = saved.rightPackage,
                icon = null,
                activityName = null,
            )
            launchSplitApps(
                context = launchContext,
                left = leftApp,
                right = rightApp,
                leftRatio = saved.leftRatio,
                recordHistory = false,
            )
        }
    }
}

/**
 * Opens vehicle settings as a system overlay above freeform windows when possible,
 * otherwise as an in-launcher full-screen overlay (no reveal animation).
 */
internal fun shouldOpenNewSettingsInOverlay(
    useNewSettingsView: Boolean,
    virtualDisplayModeEffective: Boolean,
    hasVisibleVirtualDisplays: Boolean,
): Boolean = useNewSettingsView && (virtualDisplayModeEffective || hasVisibleVirtualDisplays)

internal fun launchVehicleSettingsWindow(context: Context) {
    if (LauncherAppConfigStore.useNewSettingsView(context) &&
        (LauncherNewSettingsOverlayWindow.isShowing() || LauncherVehicleSettingsUiState.open)
    ) {
        return
    }
    if (AssistantTrainingRecorder.isRecording) {
        AssistantTrainingRecorder.record(
            LearnedAction.OpenOverlay(LearnedAction.OVERLAY_VEHICLE_SETTINGS),
        )
    }
    LauncherVehicleSettingsWindow.hide()
    LauncherVehicleSettingsActivity.finishIfOpen()
    if (LauncherAppConfigStore.useNewSettingsView(context)) {
        LauncherVehicleSettingsOverlayWindow.hide()
        LauncherRightPanelOverlayWindow.hide()
        val transferredFromDialer = LauncherDialerOverlayWindow.isShowing()
        if (transferredFromDialer) {
            LauncherDialerOverlayWindow.hide(restoreHiddenApps = false, clearSavedApps = false)
        }
        val hadVisibleVirtualDisplays = LauncherVirtualDisplayManager.hasVisibleDisplays()
        val useVdOverlay = shouldOpenNewSettingsInOverlay(
            useNewSettingsView = true,
            virtualDisplayModeEffective = LauncherVirtualDisplayManager.isVirtualDisplayModeEffective(context) ||
                LauncherAppConfigStore.experimentalVirtualDisplayMode(context),
            hasVisibleVirtualDisplays = hadVisibleVirtualDisplays ||
                LauncherVirtualDisplayManager.hasSavedStateForSettings(),
        )
        if (!transferredFromDialer) {
            if (hadVisibleVirtualDisplays) {
                classicTargetBeforeSettings = null
                LauncherVirtualDisplayManager.hideForSettings()
                LauncherActiveAppTracker.onHomePressed(context)
            } else {
                LauncherVirtualDisplayManager.clearSavedStateForSettings()
                hideClassicAppsForNewSettings(context)
            }
        }
        if (useVdOverlay && LauncherNewSettingsOverlayWindow.show(context)) {
            LauncherVehicleSettingsUiState.markOpen(context)
            LauncherVehicleBodyRepository.ensurePolling()
            return
        }
        LauncherNewSettingsOverlayWindow.hide()
        LauncherVehicleSettingsUiState.markOpen(context)
        LauncherVehicleBodyRepository.ensurePolling()
        return
    }
    if (LauncherDialerOverlayWindow.isShowing()) {
        LauncherDialerOverlayWindow.hide(restoreHiddenApps = false)
    }
    clearSavedAppsBeforeSettings()
    LauncherNewSettingsOverlayWindow.hide()
    val shownAsSystemOverlay = LauncherVehicleSettingsOverlayWindow.show(context)
    // Always mark open so the home 3D SceneView is torn down — two Filament
    // views on the HU make the settings model hitch.
    LauncherVehicleSettingsUiState.markOpen(context)
    if (!shownAsSystemOverlay) {
        LauncherVehicleSettingsUiState.revealProgress = 1f
        LauncherOverlayElevator.forceRecoverToFront(context)
        LauncherOverlayElevator.setHoldSource("vehicle_settings", true)
    }
    LauncherVehicleBodyRepository.ensurePolling()
}

internal fun closeVehicleSettingsOverlay(
    context: Context? = null,
    restoreHiddenApps: Boolean = true,
    clearSavedApps: Boolean = true,
) {
    val resolvedContext = context ?: LauncherHomeActivityHolder.instance
    LauncherVehicleSettingsOverlayWindow.hide()
    LauncherNewSettingsOverlayWindow.hide()
    LauncherVehicleSettingsWindow.hide()
    LauncherVehicleSettingsActivity.finishIfOpen()
    LauncherVehicleSettingsUiState.markClosed(resolvedContext)
    LauncherOverlayElevator.setHoldSource("vehicle_settings", false)
    if (!restoreHiddenApps) {
        if (clearSavedApps) {
            clearSavedAppsBeforeSettings()
        }
        return
    }
    restoreSavedAppsAfterOverlay(resolvedContext)
}

internal fun restoreSavedAppsAfterOverlay(context: Context?) {
    if (LauncherVirtualDisplayManager.hasSavedStateForSettings()) {
        clearClassicTargetBeforeSettings()
        LauncherVirtualDisplayManager.restoreAfterSettings()
    } else {
        restoreClassicAppsAfterNewSettings(context)
    }
}

/**
 * Legacy vehicle settings screen (controls list without migrated sections).
 */
@Composable
fun LauncherVehicleSettingsScreen(
    canViewModel: CanDataViewModel,
    tboxViewModel: TboxViewModel,
    onClose: () -> Unit,
    @Suppress("UNUSED_PARAMETER") revealProgress: Float = 1f,
) {
    val context = LocalContext.current
    var paintId by remember(context) { mutableStateOf(LauncherAppConfigStore.carPaintId(context)) }
    var expandedSection by remember { mutableStateOf<VehicleSettingsSection?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(LauncherColors.SettingsBackground)
            .padding(start = 10.dp, top = 10.dp, end = 10.dp, bottom = 82.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = stringResource(R.string.launcher_vehicle_settings_title),
                    style = MaterialTheme.typography.tboxCaption,
                    color = LauncherColors.TextPrimary,
                    fontSize = 23.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "v${BuildConfig.VERSION_NAME.substringBefore('-')}",
                    color = LauncherColors.TextMuted,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Normal,
                )
            }
            IconButton(onClick = onClose) {
                Icon(
                    Icons.Filled.Close,
                    contentDescription = stringResource(R.string.action_close),
                    tint = LauncherColors.TextSecondary,
                )
            }
        }
        LauncherVehicleSettingsContent(
            canViewModel = canViewModel,
            tboxViewModel = tboxViewModel,
            paintId = paintId,
            onPaintChanged = { id ->
                paintId = id
                LauncherAppConfigStore.setCarPaintId(context, id)
            },
            expandedSection = expandedSection,
            onSectionToggle = { section ->
                expandedSection = if (expandedSection == section) null else section
            },
            modifier = Modifier
                .padding(top = 8.dp)
                .weight(1f)
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(LauncherColors.SurfaceDark)
                .padding(12.dp),
        )
    }
}
