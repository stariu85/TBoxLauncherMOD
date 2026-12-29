package vad.dashing.tbox.ui.launcher

import android.os.Build
import vad.dashing.tbox.LauncherHomeActivity
import vad.dashing.tbox.LauncherHomeActivityHolder
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.delay
import vad.dashing.tbox.AppDataManager
import vad.dashing.tbox.CanDataViewModel
import vad.dashing.tbox.LauncherVehicleSettingsActivity
import vad.dashing.tbox.LauncherWindowState
import vad.dashing.tbox.R
import vad.dashing.tbox.SettingsManager
import vad.dashing.tbox.SettingsViewModel
import vad.dashing.tbox.SettingsViewModelFactory
import vad.dashing.tbox.TboxViewModel
import vad.dashing.tbox.camd.CamdCameraRepository
import vad.dashing.tbox.camd.CamdConnectionStatus
import vad.dashing.tbox.ui.ProvideUiClickSounds
import vad.dashing.tbox.ui.theme.TboxAppTheme

@Composable
fun TeslaLauncherScreen(
    settingsManager: SettingsManager,
    appDataManager: AppDataManager,
    onTboxRestart: () -> Unit,
    onTripFinishAndStart: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val tboxViewModel: TboxViewModel = viewModel()
    val canViewModel: CanDataViewModel = viewModel()
    val settingsViewModel: SettingsViewModel = viewModel(
        factory = SettingsViewModelFactory(settingsManager),
    )

    val surfaceRecoveryEpoch by LauncherCarSurfaceRecovery.epoch.collectAsStateWithLifecycle()
    val bsdOverlayWindowShowing by LauncherBsdAlertOverlayWindow.isShowingFlow.collectAsStateWithLifecycle()
    var appDrawerVisible by remember { mutableStateOf(false) }
    var drawerEditMode by remember { mutableStateOf(false) }
    var desktopEditMode by remember { mutableStateOf(false) }
    var desktopWallpaperDialogVisible by rememberSaveable { mutableStateOf(false) }
    var rightPanelConfigRev by remember { mutableIntStateOf(0) }
    var configRevision by remember { mutableIntStateOf(0) }
    var initialVehicleSetupPending by remember {
        mutableStateOf(LauncherAppConfigStore.initialVehicleSetupRequired(context))
    }
    val carPaintRevision by LauncherAppConfigStore.carPaintRevisionFlow.collectAsStateWithLifecycle()
    val carPaintId = remember(context, carPaintRevision) {
        LauncherAppConfigStore.carPaintId(context)
    }
    var colorPickerVisible by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        onDispose {
            LauncherAppDrawerWindow.hide()
            LauncherAppPickerOverlayWindow.hide()
            LauncherVehicleBodyRepository.stopPolling()
            LauncherAdasRepository.stop()
            LauncherVehicleAlertsRepository.stop()
            LauncherOverlayElevator.setHoldSource("vehicle_settings", false)
            LauncherVirtualDisplayFocusController.clearInHomeOverlaySources()
        }
    }

    LaunchedEffect(Unit) {
        // Postpone heavy CAN polling and reflection listeners until after initial HOME frame renders
        delay(1_200L)
        LauncherVehicleBodyRepository.ensurePolling()
        LauncherAdasRepository.ensureActive()
        LauncherVehicleAlertsRepository.ensureActive(context)
        while (true) {
            delay(2_000L)
            LauncherAdasRepository.ensureActive()
        }
    }

    val solarDaytime = rememberSolarDaytimeState()
    LaunchedEffect(solarDaytime, LauncherThemeState.autoThemeSolarEnabled) {
        if (LauncherThemeState.autoThemeSolarEnabled && solarDaytime != null) {
            LauncherThemeState.setDarkTheme(context, !solarDaytime)
        }
    }

    val sidebarWidth = rememberLauncherSidebarWidth()
    val adasPanelRevision by LauncherAppConfigStore.adasPanelVisibleRevisionFlow
        .collectAsStateWithLifecycle()
    val adasPanelVisible = remember(context, adasPanelRevision, configRevision) {
        LauncherAppConfigStore.adasPanelVisible(context)
    }

    LaunchedEffect(sidebarWidth, adasPanelVisible, configRevision) {
        if (!adasPanelVisible) {
            LauncherEmbeddedBoundsState.leftPanelBounds = null
        }
        LauncherRightPanelOverlayWindow.updateBounds()
    }
    val settingsOpen = LauncherVehicleSettingsUiState.open
    val isNewSettingsOverlayShowing by LauncherNewSettingsOverlayWindow.isShowingFlow
        .collectAsStateWithLifecycle()
    val useNewSettingsViewRevision by LauncherAppConfigStore.useNewSettingsViewRevisionFlow.collectAsStateWithLifecycle()
    val useNewSettingsView = remember(context, useNewSettingsViewRevision) {
        LauncherAppConfigStore.useNewSettingsView(context)
    }
    val floatingUiRevision by LauncherAppConfigStore.experimentalFloatingUiRevisionFlow.collectAsStateWithLifecycle()
    val floatingUiEnabled = remember(context, floatingUiRevision) {
        LauncherAppConfigStore.experimentalFloatingUi(context)
    }
    val cardBorderRevision by LauncherAppConfigStore.floatingUiCardBorderRevisionFlow.collectAsStateWithLifecycle()
    val cardBorderEnabled = remember(context, cardBorderRevision) {
        LauncherAppConfigStore.floatingUiCardBorder(context)
    }
    val isDraggingApp = LauncherDropTargetState.draggingPackage != null

    val onConfigChanged: () -> Unit = { configRevision++ }

    val openVehicleSettings: () -> Unit = {
        launchVehicleSettingsWindow(context)
    }
    val closeVehicleSettings: () -> Unit = {
        closeVehicleSettingsOverlay(context)
    }

    LaunchedEffect(appDrawerVisible) {
        if (appDrawerVisible) {
            closeVehicleSettingsOverlay(context, restoreHiddenApps = false)
        }
        LauncherOverlayElevator.setHoldSource("main_overlay", appDrawerVisible)
    }

    LaunchedEffect(settingsOpen, appDrawerVisible) {
        if (settingsOpen || appDrawerVisible) {
            desktopEditMode = false
        }
    }

    LaunchedEffect(desktopWallpaperDialogVisible) {
        LauncherOverlayElevator.setHoldSource("wallpaper_dialog", desktopWallpaperDialogVisible)
    }

    LaunchedEffect(colorPickerVisible) {
        LauncherVirtualDisplayFocusController.setInHomeOverlaySource(
            source = "car_color_picker",
            active = colorPickerVisible,
            context = context,
        )
    }

    LaunchedEffect(context) {
        LauncherAdasRepository.state.collect { adasLive ->
            val adas = LauncherDevVehicleState.adasStateOrNull() ?: adasLive
            LauncherBsdAlertOverlayWindow.update(context, adas)
        }
    }

    // The home UI is dark-first; currentTheme mirrors the launcher theme for its consumers.
    ProvideUiClickSounds {
        TboxAppTheme(theme = 2) {
        LauncherRenderThreadAffinityEffect()
        LauncherProgramWindowOverlaySyncEffect()
        BackHandler(LauncherEggRace.active) {
            LauncherEggRace.stop()
        }
        BackHandler(settingsOpen) {
            closeVehicleSettings()
        }
        BackHandler(appDrawerVisible) {
            if (drawerEditMode) {
                drawerEditMode = false
            } else {
                appDrawerVisible = false
            }
        }
        BackHandler(desktopEditMode) {
            desktopEditMode = false
        }
        BackHandler(enabled = !appDrawerVisible && !settingsOpen && !LauncherEggRace.active && !desktopEditMode) {
            goLauncherBack(
                context = context,
                vehicleSettingsOpen = settingsOpen,
                onCloseVehicleSettings = closeVehicleSettings,
                source = "root_desktop_back_handler",
            )
        }

        val yandexNavOptimizationRevision by LauncherAppConfigStore.experimentalYandexNavUiOptimizationRevisionFlow
            .collectAsStateWithLifecycle(minActiveState = Lifecycle.State.CREATED)
        val yandexNavOptimizationEnabled = remember(context, yandexNavOptimizationRevision) {
            LauncherAppConfigStore.experimentalYandexNavUiOptimization(context)
        }
        val virtualDisplayState by LauncherVirtualDisplayManager.uiState
            .collectAsStateWithLifecycle(minActiveState = Lifecycle.State.CREATED)
        val programWindowSessions by LauncherVirtualDisplayManager.programWindowSessions
            .collectAsStateWithLifecycle(minActiveState = Lifecycle.State.CREATED)
        val yandexNavOptimizationActive = yandexNavOptimizationEnabled &&
            (
                isYandexNavigationOnVirtualDisplay(virtualDisplayState) ||
                    isYandexNavigationInProgramWindow(programWindowSessions.values)
                )

        val synced30FpsClock = remember { LauncherSynced30FpsClock() }
        LauncherSynced30FpsClockHost(
            clock = synced30FpsClock,
            yandexNavOptimizationActive = yandexNavOptimizationActive,
        )

        CompositionLocalProvider(
            LocalLauncherSynced30FpsClock provides synced30FpsClock,
        ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .onGloballyPositioned { coordinates ->
                    val rect = coordinates.boundsInWindow()
                    LauncherEmbeddedBoundsState.screenBounds = android.graphics.Rect(
                        rect.left.toInt(),
                        rect.top.toInt(),
                        rect.right.toInt(),
                        rect.bottom.toInt(),
                    )
                },
        ) {
            val topBarRevision by LauncherAppConfigStore.topBarHeightRevisionFlow.collectAsStateWithLifecycle()
            val topBarHeightDp = remember(context, topBarRevision) {
                LauncherAppConfigStore.topBarHeightDp(context)
            }

            LauncherDevScaleProvider {
                var fullScreenWidthPx by remember { mutableFloatStateOf(0f) }
                var fullScreenHeightPx by remember { mutableFloatStateOf(0f) }
                var contentRowWidthPx by remember { mutableFloatStateOf(0f) }
                var contentRowHeightPx by remember { mutableFloatStateOf(0f) }
                val sidebarWidthPx = with(LocalDensity.current) { sidebarWidth.toPx() }
                val rightPanelWidthPx = if (adasPanelVisible) {
                    (contentRowWidthPx - sidebarWidthPx).coerceAtLeast(1f)
                } else {
                    contentRowWidthPx.coerceAtLeast(1f)
                }
                val rightPanelAspect = if (contentRowWidthPx > 1f && contentRowHeightPx > 1f) {
                    rightPanelWidthPx / contentRowHeightPx
                } else {
                    16f / 9f
                }
                val fullScreenAspect = if (fullScreenWidthPx > 1f && fullScreenHeightPx > 1f) {
                    fullScreenWidthPx / fullScreenHeightPx
                } else {
                    rightPanelAspect
                }
                val ambilightUiState = remember { LauncherAmbilightUiState() }
                LauncherAmbilightController(
                    state = ambilightUiState,
                    syncedClock = synced30FpsClock,
                    adasPanelVisible = adasPanelVisible,
                    sidebarWidthPx = sidebarWidthPx,
                    screenWidthPx = contentRowWidthPx,
                    rightPanelAspect = rightPanelAspect,
                    fullScreenAspect = fullScreenAspect,
                )

                CompositionLocalProvider(
                    LocalLauncherAmbilightState provides ambilightUiState,
                ) {
                    Box(
                        modifier = modifier
                            .fillMaxSize()
                            .background(LauncherColors.CanvasDark)
                            .onGloballyPositioned { coordinates ->
                                fullScreenWidthPx = coordinates.size.width.toFloat()
                                fullScreenHeightPx = coordinates.size.height.toFloat()
                                ambilightUiState.screenBoundsState.value = coordinates.boundsInWindow()
                            },
                    ) {
                        if (floatingUiEnabled) {
                            val wallpaperDarkRevision by LauncherAppConfigStore.wallpaperDarkRevisionFlow.collectAsStateWithLifecycle()
                            val wallpaperLightRevision by LauncherAppConfigStore.wallpaperLightRevisionFlow.collectAsStateWithLifecycle()
                            val isDarkTheme = LauncherThemeState.darkTheme
                            val activeWallpaperRevision = if (isDarkTheme) wallpaperDarkRevision else wallpaperLightRevision
                            val activeWallpaperUri = remember(context, isDarkTheme, activeWallpaperRevision) {
                                if (isDarkTheme) {
                                    LauncherAppConfigStore.wallpaperDarkUri(context)
                                } else {
                                    LauncherAppConfigStore.wallpaperLightUri(context)
                                }
                            }
                            LauncherDesktopWallpaperLayer(
                                activeWallpaperUri = activeWallpaperUri,
                                wallpaperRevision = activeWallpaperRevision,
                                isDarkTheme = isDarkTheme,
                                scaleMode = WallpaperScaleMode.FILL_CROP,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .then(if (floatingUiEnabled) Modifier else Modifier.background(LauncherColors.CanvasDark)),
                        ) {
                            LauncherTopHeaderBar(
                                canViewModel = canViewModel,
                                tboxViewModel = tboxViewModel,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(topBarHeightDp.dp)
                                    .zIndex(if (floatingUiEnabled) 2f else 0f)
                                    .onGloballyPositioned { coordinates ->
                                        ambilightUiState.topBarBoundsState.value = coordinates.boundsInWindow()
                                    }
                                    .floatingStatusBarBottomShadow(
                                        enabled = floatingUiEnabled,
                                        isDarkTheme = LauncherThemeState.darkTheme,
                                        borderEnabled = cardBorderEnabled,
                                    )
                                    .launcherTopBarAmbilight(ambilightUiState),
                            )
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxSize()
                                    .clipToBounds(),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .onGloballyPositioned { coordinates ->
                                            contentRowWidthPx = coordinates.size.width.toFloat()
                                            contentRowHeightPx = coordinates.size.height.toFloat()
                                            val rect = coordinates.boundsInWindow()
                                            LauncherEmbeddedBoundsState.contentRowBounds = android.graphics.Rect(
                                                rect.left.toInt(),
                                                rect.top.toInt(),
                                                rect.right.toInt(),
                                                rect.bottom.toInt(),
                                            )
                                        },
                                ) {
                                    if (adasPanelVisible || desktopEditMode) {
                                        Box(
                                            modifier = Modifier
                                                .width(sidebarWidth)
                                                .fillMaxHeight()
                                                .zIndex(if (floatingUiEnabled || desktopEditMode) 2f else 0f),
                                        ) {
                                            if (adasPanelVisible) {
                                                LauncherLeftPanel(
                                                    tboxViewModel = tboxViewModel,
                                                    canViewModel = canViewModel,
                                                    onOpenVehicleSettings = openVehicleSettings,
                                                    modelRevision = surfaceRecoveryEpoch,
                                                    paintId = carPaintId,
                                                    paintRevision = carPaintRevision,
                                                    onCarBoundsChanged = {},
                                                    colorPickerVisible = !desktopEditMode && colorPickerVisible && (useNewSettingsView || !settingsOpen),
                                                    roadVisible = !desktopEditMode && (if (useNewSettingsView) true else !settingsOpen),
                                                    carHidden = desktopEditMode,
                                                    settingsTransitionProgress = 0f,
                                                    settingsUserYawDeg = 0f,
                                                    floatingUiEnabled = floatingUiEnabled,
                                                    onColorPickerOpen = { colorPickerVisible = true },
                                                    onColorPickerDismiss = { colorPickerVisible = false },
                                                    onPaintChanged = { id ->
                                                        LauncherAppConfigStore.setCarPaintId(context, id)
                                                    },
                                                    modifier = Modifier
                                                        .fillMaxSize()
                                                        .graphicsLayer { alpha = if (desktopEditMode) 0f else 1f },
                                                )
                                            }
                                            if (desktopEditMode) {
                                                LauncherDesktopEditPanel(
                                                    floatingUiEnabled = floatingUiEnabled,
                                                    borderEnabled = resolveRightPanelTopWidgetBorderEnabled(
                                                        floatingUiEnabled = floatingUiEnabled,
                                                        cardBorderEnabled = cardBorderEnabled,
                                                    ),
                                                    onOpenWallpaper = { desktopWallpaperDialogVisible = true },
                                                    onDone = { desktopEditMode = false },
                                                    onConfigChanged = { rightPanelConfigRev++ },
                                                    modifier = Modifier.fillMaxSize(),
                                                )
                                            }
                                        }
                                    }
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxHeight()
                                            .then(if (floatingUiEnabled) Modifier else Modifier.background(LauncherColors.CanvasDark)),
                                    ) {
                                        LauncherRightPanel(
                                            canViewModel = canViewModel,
                                            settingsViewModel = settingsViewModel,
                                            tboxViewModel = tboxViewModel,
                                            onOpenApps = {
                                                val activity = LauncherHomeActivityHolder.instance ?: (context as? LauncherHomeActivity)
                                                if (activity != null) {
                                                    LauncherAppDrawerWindow.toggle(activity, settingsViewModel, {})
                                                }
                                            },
                                            configRevision = rightPanelConfigRev,
                                            onConfigChanged = { rightPanelConfigRev++ },
                                            isDragMode = desktopEditMode,
                                            onSetDragMode = { desktopEditMode = it },
                                            renderWallpaper = !floatingUiEnabled,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    }
                                }

                                LauncherVirtualDisplayOverlay(
                                    adasPanelVisible = adasPanelVisible,
                                    sidebarWidth = sidebarWidth,
                                    floatingUiEnabled = floatingUiEnabled,
                                    suppressCornerMask = settingsOpen || appDrawerVisible,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .zIndex(5f),
                                )

                                if (settingsOpen && useNewSettingsView && !isNewSettingsOverlayShowing) {
                                    LauncherNewSettingsCardContainer(
                                        floatingUiEnabled = floatingUiEnabled,
                                        cardBorderEnabled = cardBorderEnabled,
                                        adasPanelVisible = adasPanelVisible,
                                        ambilightState = ambilightUiState,
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .padding(start = if (adasPanelVisible) sidebarWidth else 0.dp)
                                            .zIndex(10f),
                                    ) {
                                        LauncherNewSettingsScreen(
                                            canViewModel = canViewModel,
                                            tboxViewModel = tboxViewModel,
                                            onClose = closeVehicleSettings,
                                            applyBackground = false,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    }
                                }
                            }
                            LauncherBottomBar(
                                canViewModel = canViewModel,
                                onCloseVehicleSettings = closeVehicleSettings,
                                onOpenVehicleSettings = openVehicleSettings,
                                configRevision = configRevision,
                            )
                        }
                    }
                }
            }

            if (settingsOpen && !LauncherVehicleSettingsOverlayWindow.isShowing() && !useNewSettingsView) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .zIndex(50f)
                        .background(LauncherColors.LeftPanelBg),
                ) {
                    LauncherVehicleSettingsScreen(
                        canViewModel = canViewModel,
                        tboxViewModel = tboxViewModel,
                        onClose = closeVehicleSettings,
                        revealProgress = 1f,
                    )
                }
                // Keep the home/climate dock visible above the settings overlay.
                // Wrap in LauncherDevScaleProvider — it's outside the main scaled tree,
                // otherwise it renders smaller than the home dock.
                LauncherDevScaleProvider {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .zIndex(60f),
                    ) {
                        LauncherBottomBar(
                            canViewModel = canViewModel,
                            onCloseVehicleSettings = closeVehicleSettings,
                            onOpenVehicleSettings = openVehicleSettings,
                            configRevision = configRevision,
                        )
                    }
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .zIndex(100f),
            ) {
                LauncherAppDrawer(
                    visible = appDrawerVisible,
                    settingsViewModel = settingsViewModel,
                    onDismiss = { appDrawerVisible = false },
                    configRevision = configRevision,
                    onConfigChanged = onConfigChanged,
                    onLaunchApp = { app ->
                        appDrawerVisible = false
                        launchLauncherApp(context, app.packageName, app.activityName)
                    },
                    modifier = Modifier.fillMaxSize(),
                )
                LauncherAppDragOverlay(
                    dragging = isDraggingApp,
                    sidebarWidth = if (adasPanelVisible) sidebarWidth else 0.dp,
                )
            }

            if (!adasPanelVisible && !settingsOpen && !appDrawerVisible) {
                val bottomBarRevision by LauncherAppConfigStore.bottomBarHeightRevisionFlow.collectAsStateWithLifecycle()
                val bottomBarHeightDp = remember(context, bottomBarRevision) {
                    LauncherAppConfigStore.bottomBarHeightDp(context)
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .zIndex(200f),
                    contentAlignment = Alignment.BottomEnd,
                ) {
                    IconButton(
                        onClick = openVehicleSettings,
                        modifier = Modifier
                            .padding(end = 20.dp, bottom = (bottomBarHeightDp + 16).dp)
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(LauncherColors.CardDarkElevated.copy(alpha = 0.92f))
                            .border(1.dp, LauncherColors.SettingsBorder, CircleShape),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Settings,
                            contentDescription = stringResource(R.string.tab_car_settings),
                            tint = LauncherColors.AccentCyan,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                }
            }

            if (!bsdOverlayWindowShowing) {
                LauncherBsdAlertOverlay(
                    modifier = Modifier
                        .fillMaxSize()
                        .zIndex(1000f),
                )
            }
        }
        }

        val currentVersionCode = remember(context) {
            val packageInfo = context.packageManager.getPackageInfo(context.packageName, 0)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                packageInfo.longVersionCode
            } else {
                @Suppress("DEPRECATION")
                packageInfo.versionCode.toLong()
            }
        }
        LauncherWallpaperDialog(
            visible = desktopWallpaperDialogVisible,
            onDismissRequest = { desktopWallpaperDialogVisible = false },
        )
        LauncherHuRebootStartupDialog(
            settingsManager = settingsManager,
            currentVersionCode = currentVersionCode,
        )
        LauncherInitialVehicleSetupDialog(
            onCompleted = {
                initialVehicleSetupPending = false
                onConfigChanged()
            },
        )
        LauncherStartupPermissionsDialog(
            initialVehicleSetupPending = initialVehicleSetupPending,
        )
    }
}
}

@Composable
private fun LauncherRenderThreadAffinityEffect() {
    val context = LocalContext.current
    val firstDrawComplete by LauncherHomeActivityHolder.firstDrawFlow
        .collectAsStateWithLifecycle(minActiveState = Lifecycle.State.CREATED)
    val renderThreadRevision by LauncherAppConfigStore.experimentalPinRenderThreadRevisionFlow
        .collectAsStateWithLifecycle(minActiveState = Lifecycle.State.CREATED)
    val mode = remember(context, renderThreadRevision) {
        LauncherCpuAffinity.resolveRenderThreadAffinityMode(
            alwaysEnabled = LauncherAppConfigStore.experimentalPinRenderThreadAlwaysCpu05(context),
            smartEnabled = LauncherAppConfigStore.experimentalPinRenderThreadSmartCpu05(context),
        )
    }

    val hiddenForExternalApp by LauncherWindowState.hiddenForExternalAppFlow
        .collectAsStateWithLifecycle(minActiveState = Lifecycle.State.CREATED)
    val activeAppPackage by LauncherActiveAppTracker.activeAppPackageFlow
        .collectAsStateWithLifecycle(minActiveState = Lifecycle.State.CREATED)
    val isActiveAppFullscreen by LauncherActiveAppTracker.isFullscreenFlow
        .collectAsStateWithLifecycle(minActiveState = Lifecycle.State.CREATED)
    val isWindowFocused by LauncherHomeActivityHolder.windowFocusedFlow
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
    val virtualDisplayState by LauncherVirtualDisplayManager.uiState
        .collectAsStateWithLifecycle(minActiveState = Lifecycle.State.CREATED)
    val isAvmActive by LauncherAvmRepository.isAvmActive
        .collectAsStateWithLifecycle(minActiveState = Lifecycle.State.CREATED)

    val isLauncherOverlayOpen = isTopShadeOpen ||
        isVehicleSettingsOpen ||
        isVehicleSettingsOverlayShowing ||
        isNewSettingsOverlayShowing ||
        isDialerOverlayShowing ||
        isVehicleSettingsActivityOpen ||
        isQuickSettingsOpen

    val isExternalAppOpen = LauncherCpuAffinity.isExternalAppForegroundForRenderThread(
        hiddenForExternalApp = hiddenForExternalApp,
        hasVisibleVirtualDisplays = virtualDisplayState.hasAnyVisible,
        activeAppPackage = activeAppPackage,
        isActiveAppFullscreen = isActiveAppFullscreen,
        isWindowFocused = isWindowFocused,
        isLauncherOverlayOpen = isLauncherOverlayOpen,
        isAvmActive = isAvmActive,
    )

    val targetRenderPinned = LauncherCpuAffinity.shouldPinRenderThreadToLittleCores(
        mode = mode,
        isExternalAppOpen = isExternalAppOpen,
    )
    val targetArtPinned = LauncherCpuAffinity.shouldPinArtRuntimeToLittleCores(
        mode = mode,
        isExternalAppOpen = isExternalAppOpen,
    )

    var hasEverPinnedRender by remember { mutableStateOf(false) }
    LaunchedEffect(firstDrawComplete, targetRenderPinned) {
        if (!firstDrawComplete) return@LaunchedEffect
        if (targetRenderPinned) {
            hasEverPinnedRender = true
            LauncherCpuAffinity.applyRenderThreadAffinityAsync(pinToLittleCores = true)
        } else if (hasEverPinnedRender) {
            LauncherCpuAffinity.applyRenderThreadAffinityAsync(pinToLittleCores = false)
        }
    }

    var hasEverPinnedArt by remember { mutableStateOf(false) }
    LaunchedEffect(firstDrawComplete, targetArtPinned) {
        if (!firstDrawComplete) return@LaunchedEffect
        if (targetArtPinned) {
            hasEverPinnedArt = true
            LauncherCpuAffinity.applyArtRuntimeAffinityAsync(pinToLittleCores = true)
        } else if (hasEverPinnedArt) {
            LauncherCpuAffinity.applyArtRuntimeAffinityAsync(pinToLittleCores = false)
        }
    }
}

/**
 * Isolated observer (at [Lifecycle.State.CREATED]) that forwards Home lifecycle, external app
 * hiding, camera overlays (AVM / Camd), ScreenOff, and system overlay changes into
 * [LauncherVirtualDisplayManager.syncProgramWindowOverlayCoverage], so desktop ProgramWindow
 * widgets pause (`onStop()`) and show their snapshot stub whenever covered.
 */
@Composable
private fun LauncherProgramWindowOverlaySyncEffect() {
    val context = LocalContext.current
    val isActivityStarted by LauncherHomeActivityHolder.isStartedFlow
        .collectAsStateWithLifecycle(minActiveState = Lifecycle.State.CREATED)
    val hiddenForExternalApp by LauncherWindowState.hiddenForExternalAppFlow
        .collectAsStateWithLifecycle(minActiveState = Lifecycle.State.CREATED)
    val isAvmActive by LauncherAvmRepository.isAvmActive
        .collectAsStateWithLifecycle(minActiveState = Lifecycle.State.CREATED)
    val isScreenOffShowing by LauncherScreenOffActivity.isShowingFlow
        .collectAsStateWithLifecycle(minActiveState = Lifecycle.State.CREATED)
    val isVehicleSettingsActivityOpen by LauncherVehicleSettingsActivity.isOpenFlow
        .collectAsStateWithLifecycle(minActiveState = Lifecycle.State.CREATED)
    val isTopShadeShowing by LauncherTopShadeWindow.isShowingFlow
        .collectAsStateWithLifecycle(minActiveState = Lifecycle.State.CREATED)
    val isNewSettingsOverlayShowing by LauncherNewSettingsOverlayWindow.isShowingFlow
        .collectAsStateWithLifecycle(minActiveState = Lifecycle.State.CREATED)
    val isDialerOverlayShowing by LauncherDialerOverlayWindow.isShowingFlow
        .collectAsStateWithLifecycle(minActiveState = Lifecycle.State.CREATED)
    val isVehicleSettingsOverlayShowing by LauncherVehicleSettingsOverlayWindow.isShowingFlow
        .collectAsStateWithLifecycle(minActiveState = Lifecycle.State.CREATED)
    val isVehicleSettingsUiOpen = LauncherVehicleSettingsUiState.open
    val isSystemOverlayVisible by LauncherNavAccessibilityService.systemOverlayVisibleFlow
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

    val coveredSignal = !isActivityStarted ||
        hiddenForExternalApp ||
        isAvmActive ||
        isScreenOffShowing ||
        isVehicleSettingsActivityOpen ||
        isTopShadeShowing ||
        isNewSettingsOverlayShowing ||
        isDialerOverlayShowing ||
        isVehicleSettingsOverlayShowing ||
        isVehicleSettingsUiOpen ||
        isSystemOverlayVisible ||
        isCamdCameraActive

    LaunchedEffect(coveredSignal) {
        LauncherVirtualDisplayManager.syncProgramWindowOverlayCoverage(
            context = context,
            source = "home_overlay_sync:$coveredSignal",
        )
    }
}
