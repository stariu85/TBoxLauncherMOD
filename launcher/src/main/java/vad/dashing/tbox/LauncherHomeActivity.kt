package vad.dashing.tbox

import android.annotation.SuppressLint
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import vad.dashing.tbox.api.DclUiStateNotifier
import vad.dashing.tbox.ui.disposeAppLauncherPickerIconCache
import vad.dashing.tbox.ui.launcher.LauncherAccessibilityHelper
import vad.dashing.tbox.ui.launcher.LauncherAppDrawerWindow
import vad.dashing.tbox.ui.launcher.LauncherAppListVersion
import vad.dashing.tbox.ui.launcher.LauncherAppPickerOverlayWindow
import vad.dashing.tbox.ui.launcher.LauncherEdgeGestureOverlay
import vad.dashing.tbox.ui.launcher.LauncherOverlayBar
import vad.dashing.tbox.ui.launcher.LauncherOverlayElevator
import vad.dashing.tbox.ui.launcher.LauncherProfilesStore
import vad.dashing.tbox.ui.launcher.LauncherProfilesWelcomeWindow
import vad.dashing.tbox.ui.launcher.LauncherRightPanelOverlayWindow
import vad.dashing.tbox.ui.launcher.DriverSeatOverlayWindow
import vad.dashing.tbox.ui.launcher.PassengerSeatOverlayWindow
import vad.dashing.tbox.ui.launcher.LauncherThemeState
import vad.dashing.tbox.ui.launcher.LauncherVehicleSettingsOverlayWindow
import vad.dashing.tbox.ui.launcher.LauncherVehicleStatusOverlayWindow
import vad.dashing.tbox.ui.launcher.LauncherVirtualDisplayManager
import vad.dashing.tbox.ui.launcher.LauncherWifiApRepository
import android.view.MotionEvent
import android.view.ViewTreeObserver
import vad.dashing.tbox.mbcan.UniversalCanRepository
import vad.dashing.tbox.ui.launcher.LauncherSafeModeScreen
import vad.dashing.tbox.ui.launcher.TeslaLauncherScreen
import vad.dashing.tbox.ui.launcher.createSafeModeFallbackView
import vad.dashing.tbox.ui.launcher.ensureFreeformImmersivePolicy
import vad.dashing.tbox.ui.launcher.findForeignAppTask
import vad.dashing.tbox.ui.launcher.goLauncherHome
import vad.dashing.tbox.ui.launcher.bootWelcomeProfiles
import vad.dashing.tbox.ui.launcher.launchAutostartShortcut
import vad.dashing.tbox.ui.launcher.minimizeForeignFreeformTasks
import vad.dashing.tbox.ui.launcher.RootSvcDclwmBridge
import vad.dashing.tbox.ui.launcher.startDclwmStorageWatcher

/**
 * Android HOME handler — Tesla-style launcher surface for the head unit.
 */
class LauncherHomeActivity : ComponentActivity() {

    companion object {
        private const val TAG = "LauncherHome"
        private const val STARTUP_SNAPSHOT_WAIT_TIMEOUT_MS = 8_000L
        private const val STARTUP_SNAPSHOT_SETTLE_DELAY_MS = 300L
        private val launcherStartElapsedMs = SystemClock.elapsedRealtime()
        private var autostartFired = false
        private var bootProfilesHandled = false
    }

    private lateinit var settingsManager: SettingsManager
    private lateinit var appDataManager: AppDataManager
    private var safeModeActive = false
    private var firstDrawComplete = false
    private var stagedWarmupStarted = false
    private var wasWindowFocused = false

    private fun isHolderOwner(): Boolean =
        isHomeHolderOwner(LauncherHomeActivityHolder.instance, this)

    private fun ensureHolderOwnership(): Boolean {
        val current = LauncherHomeActivityHolder.instance
        val currentAlive = current != null && !current.isFinishing && !current.isDestroyed
        if (shouldTakeHomeHolderOwnership(current, this, currentAlive)) {
            LauncherHomeActivityHolder.instance = this
        }
        return isHolderOwner()
    }

    private var pendingWidgetConfigureId: Int = -1
    private var pendingWidgetConfigureCallback: ((Int?) -> Unit)? = null
    private var restoreSettingsOverlayAfterWidgetFlow: Boolean = false

    private val appWidgetBindLauncher: ActivityResultLauncher<Intent> =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            vad.dashing.tbox.ui.launcher.LauncherAppWidgetManager.onBindActivityResult(
                resultCode = result.resultCode,
                data = result.data,
            )
            if (pendingWidgetConfigureCallback == null) {
                restoreSettingsOverlayAfterWidgetFlowIfNeeded()
            }
        }

    private val appWidgetConfigureLauncher: ActivityResultLauncher<Intent> =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val cb = pendingWidgetConfigureCallback
            val widgetId = pendingWidgetConfigureId
            pendingWidgetConfigureCallback = null
            pendingWidgetConfigureId = -1
            if (cb != null) {
                if (result.resultCode == RESULT_OK && widgetId > 0) {
                    cb(widgetId)
                } else {
                    vad.dashing.tbox.ui.launcher.LauncherAppWidgetManager.deleteAppWidgetId(this, widgetId)
                    cb(null)
                }
            }
            restoreSettingsOverlayAfterWidgetFlowIfNeeded()
        }

    private fun restoreSettingsOverlayAfterWidgetFlowIfNeeded() {
        if (restoreSettingsOverlayAfterWidgetFlow) {
            restoreSettingsOverlayAfterWidgetFlow = false
            vad.dashing.tbox.ui.launcher.LauncherNewSettingsOverlayWindow.show(this)
        }
    }

    internal fun requestBindAndConfigureAppWidget(
        provider: android.content.ComponentName,
        configureComponent: android.content.ComponentName?,
        onResult: (Int?) -> Unit,
    ) {
        if (safeModeActive || isFinishing || isDestroyed) {
            onResult(null)
            return
        }
        val wasOverlayShowing = vad.dashing.tbox.ui.launcher.LauncherNewSettingsOverlayWindow.isShowing()
        if (wasOverlayShowing) {
            restoreSettingsOverlayAfterWidgetFlow = true
            vad.dashing.tbox.ui.launcher.LauncherNewSettingsOverlayWindow.hide()
        }
        vad.dashing.tbox.ui.launcher.LauncherAppWidgetManager.requestAllocateAndBind(
            activity = this,
            provider = provider,
            launchBindIntent = { intent -> appWidgetBindLauncher.launch(intent) },
            launchConfigureIntent = { appWidgetId ->
                if (configureComponent == null) {
                    false
                } else {
                    val configIntent = Intent(android.appwidget.AppWidgetManager.ACTION_APPWIDGET_CONFIGURE).apply {
                        component = configureComponent
                        putExtra(android.appwidget.AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
                    }
                    runCatching {
                        pendingWidgetConfigureId = appWidgetId
                        pendingWidgetConfigureCallback = onResult
                        appWidgetConfigureLauncher.launch(configIntent)
                        true
                    }.getOrElse { err ->
                        Log.w(TAG, "Failed to launch AppWidget configure activity", err)
                        pendingWidgetConfigureId = -1
                        pendingWidgetConfigureCallback = null
                        false
                    }
                }
            },
            onResult = { id ->
                restoreSettingsOverlayAfterWidgetFlowIfNeeded()
                onResult(id)
            },
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        LauncherHomeActivityHolder.instance = this
        safeModeActive = LauncherSafeMode.isActive
        Log.w("LauncherAppLaunch", "LauncherHomeActivity onCreate safeMode=$safeModeActive")

        if (safeModeActive) {
            runCatching { applyLauncherWindowFlags() }
            onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    // Stay on Safe Mode recovery screen on Back
                }
            })
            runCatching {
                setContent {
                    LauncherSafeModeScreen(activity = this@LauncherHomeActivity)
                }
            }.onFailure { err ->
                Log.e(TAG, "Safe Mode Compose UI failed, falling back to plain View UI", err)
                setContentView(createSafeModeFallbackView(this))
            }
            return
        }

        vad.dashing.tbox.DclLogRecorder.log("UI_LIFECYCLE", "LauncherHomeActivity onCreate intent=$intent savedInstanceState=${savedInstanceState != null}")

        applyLauncherWindowFlags()
        vad.dashing.tbox.ui.launcher.LauncherCar3DModelTrigger.resetStartupTopView()
        settingsManager = SettingsManager(this)
        appDataManager = AppDataManager(this)
        LauncherThemeState.init(applicationContext)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                vad.dashing.tbox.ui.launcher.LauncherCar3DModelTrigger.notifyBackPressed()
                vad.dashing.tbox.ui.launcher.goLauncherBack(this@LauncherHomeActivity, source = "onBackPressedDispatcher")
            }
        })

        // 1. Initial minimal HOME frame: immediate background & UI composition
        setContent {
            DisposableEffect(Unit) {
                onDispose { disposeAppLauncherPickerIconCache() }
            }
            Surface(modifier = Modifier.fillMaxSize()) {
                TeslaLauncherScreen(
                    settingsManager = settingsManager,
                    appDataManager = appDataManager,
                    onTboxRestart = { rebootTBox() },
                    onTripFinishAndStart = {
                        serviceCommand(BackgroundService.ACTION_TRIP_FINISH_AND_START, "", "")
                    },
                )
            }
        }

        // 2. Defer all heavy initialization until after the first frame is rendered
        setupFirstDrawAndStagedWarmup()
    }

    private fun setupFirstDrawAndStagedWarmup() {
        val decorView = window.decorView
        decorView.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                decorView.viewTreeObserver.removeOnPreDrawListener(this)
                decorView.post {
                    onFirstFrameDrawn()
                }
                return true
            }
        })
    }

    private fun onFirstFrameDrawn() {
        if (firstDrawComplete || isFinishing || isDestroyed) return
        firstDrawComplete = true
        LauncherHomeActivityHolder.isFirstDrawComplete = true
        Log.i(TAG, "First HOME frame drawn -> calling reportFullyDrawn and scheduling staged warmup")
        vad.dashing.tbox.DclLogRecorder.log("UI_FRAME", "First HOME frame drawn -> reportFullyDrawn called")
        vad.dashing.tbox.ui.launcher.Api28RenderNodeCompat.logDiagnostics(window.decorView)
        runCatching { reportFullyDrawn() }

        lifecycleScope.launch(Dispatchers.Default) {
            delay(LauncherSafeMode.STABLE_LAUNCH_DELAY_MS)
            if (!isFinishing && !isDestroyed && !safeModeActive) {
                LauncherSafeMode.markStartupStable(applicationContext)
            }
        }

        if (!stagedWarmupStarted) {
            scheduleStagedWarmup()
        }
    }

    private fun scheduleStagedWarmup() {
        stagedWarmupStarted = true
        lifecycleScope.launch(Dispatchers.Main) {
            val appCtx = applicationContext

            // Start the rootsvc handshake as soon as the first HOME frame is on screen.
            // Both calls only launch IO coroutines and never block the UI thread.
            RootSvcDclwmBridge.bootstrap(appCtx)
            startDclwmStorageWatcher(appCtx)

            // --- Stage 1: Freeform policy, a11y nav back, background service, overlays ---
            vad.dashing.tbox.DclLogRecorder.log("WARMUP", "Stage 1 start: overlays, a11y, bg service")
            val a11y = withContext(Dispatchers.IO) {
                ensureFreeformImmersivePolicy(this@LauncherHomeActivity)
                LauncherAccessibilityHelper.ensureNavBackServiceEnabled(this@LauncherHomeActivity)
            }
            Log.w(TAG, "nav-back a11y enabled=$a11y connected=${vad.dashing.tbox.ui.launcher.LauncherNavAccessibilityService.isConnected()}")
            LauncherAppListVersion.ensurePackageChangeReceiver(appCtx)
            startBackgroundService()

            if (findForeignAppTask(this@LauncherHomeActivity) == null) {
                LauncherRightPanelOverlayWindow.ensureShowing(this@LauncherHomeActivity)
            }
            delay(80L)
            LauncherOverlayBar.ensureShowing(this@LauncherHomeActivity)
            delay(80L)
            LauncherEdgeGestureOverlay.ensureShowing(this@LauncherHomeActivity)
            DclUiStateNotifier.notifyUiStateChanged(this@LauncherHomeActivity)

            // --- Stage 2: Heavy subsystems, mbCAN & caches (+400ms after Stage 1) ---
            delay(400L)
            vad.dashing.tbox.DclLogRecorder.log("WARMUP", "Stage 2 start: caches, UniversalCanRepository auto-bind")
            withContext(Dispatchers.IO) {
                LauncherThemeState.syncThemeToSystem(appCtx)
                LauncherWifiApRepository.init(appCtx)
                vad.dashing.tbox.ui.launcher.LauncherAvmRepository.startObserving(appCtx)
                vad.dashing.tbox.ui.launcher.LauncherAmbientDriveModeController.start(appCtx)

                // Start CAN auto-bind now that desktop and UI thread are completely unblocked
                UniversalCanRepository.triggerStartupCanAutoBind(settingsManager, UniversalCanRepository.appScope)
                vad.dashing.tbox.ui.launcher.LauncherVehicleProfileController.scheduleBootReconciliation(appCtx)

                // Start USB Mount watcher (storage check every 1s until ready, before full boot ends)
                vad.dashing.tbox.usbmount.UsbMountManager.startStage2Watcher(appCtx)
            }

            // --- Stage 3: Autostart shortcut & foreign stack cleanup ---
            delay(1000L)
            vad.dashing.tbox.DclLogRecorder.log("WARMUP", "Stage 3 start: autostart shortcut & cleanup")
            handleBootProfiles(appCtx)
            if (!autostartFired && LauncherHomeActivityHolder.isResumed && !isFinishing && !isDestroyed) {
                autostartFired = true
                Log.i(TAG, "Triggering autostart shortcut with Activity context after desktop is fully ready")
                launchAutostartShortcut(this@LauncherHomeActivity)
            }

            vad.dashing.tbox.ui.launcher.LauncherHistoryTracker.clearHistory(appCtx)
            minimizeForeignFreeformTasks(appCtx)
            vad.dashing.tbox.DclLogRecorder.log("WARMUP", "scheduleStagedWarmup completed")

            lifecycleScope.launch(Dispatchers.Main) {
                waitForDesktopReadyAndCaptureInitialSnapshot(appCtx)
            }

            // Defer auto-backup until 15s after startup so startup I/O remains unburdened
            lifecycleScope.launch(Dispatchers.IO) {
                delay(15_000L)
                vad.dashing.tbox.DclLogRecorder.log("WARMUP", "Deferred auto backup start")
                vad.dashing.tbox.backup.LauncherBackupManager.performAutoBackupIfEnabled(appCtx)
            }
        }
    }

    /**
     * Shows the startup welcome profile picker exactly once per launcher
     * process at Stage 3 when at least one profile is marked for it.
     */
    private fun handleBootProfiles(appCtx: Context) {
        if (bootProfilesHandled) return
        bootProfilesHandled = true

        lifecycleScope.launch(Dispatchers.Main) {
            val profiles = withContext(Dispatchers.IO) {
                LauncherProfilesStore.loadProfiles(appCtx)
            }
            val welcomeProfiles = bootWelcomeProfiles(profiles)
            if (welcomeProfiles.isNotEmpty()) {
                val shown = LauncherProfilesWelcomeWindow.show(appCtx)
                vad.dashing.tbox.DclLogRecorder.log(
                    "PROFILES",
                    "Stage 3 welcome window profiles=${welcomeProfiles.joinToString(",") { it.index.toString() }} shown=$shown",
                )
            }
        }
    }

    private suspend fun waitForDesktopReadyAndCaptureInitialSnapshot(appCtx: Context) {
        val ready = withTimeoutOrNull(STARTUP_SNAPSHOT_WAIT_TIMEOUT_MS) {
            vad.dashing.tbox.ui.launcher.LauncherDesktopWallpaperReadiness.isReady.first { it }
            val requiresCarModel = vad.dashing.tbox.ui.launcher.LauncherAppConfigStore.adasPanelVisible(appCtx) &&
                vad.dashing.tbox.ui.launcher.LauncherAppConfigStore.carModelVisible(appCtx)
            if (requiresCarModel) {
                vad.dashing.tbox.ui.launcher.LauncherCarRenderTracker.activeModelReady.first { it }
            }
            true
        } ?: false
        delay(STARTUP_SNAPSHOT_SETTLE_DELAY_MS)
        if (!isFinishing && !isDestroyed) {
            vad.dashing.tbox.ui.launcher.LauncherHomeSnapshotHolder.onStartupReady(
                activity = this@LauncherHomeActivity,
                timedOut = !ready,
            )
            vad.dashing.tbox.ui.launcher.scheduleStartupMediaAutoplay(
                context = appCtx,
                launcherStartElapsedMs = launcherStartElapsedMs,
            )
            LauncherVirtualDisplayManager.onLauncherStartupStage3(appCtx)
            vad.dashing.tbox.assistant.AssistantOrchestrator.scheduleStartupAutoLoadIfEnabled(appCtx)
            if (isHolderOwner()) {
                LauncherHomeActivityHolder.isStartupComplete = true
                vad.dashing.tbox.DclLogRecorder.log(
                    "WARMUP",
                    "Launcher startup complete (timedOut=${!ready}) -> enabling side cameras",
                )
                vad.dashing.tbox.camd.CamdCameraRepository.onLauncherStartupComplete(appCtx)
            }
        }
    }

    override fun onRestart() {
        super.onRestart()
        if (!ensureHolderOwnership()) {
            Log.w(TAG, "LauncherHomeActivity onRestart ignored: another HOME instance owns holder")
            return
        }
        if (safeModeActive) return
        vad.dashing.tbox.DclLogRecorder.log("UI_LIFECYCLE", "LauncherHomeActivity onRestart")
        if (firstDrawComplete) {
            LauncherAccessibilityHelper.ensureNavBackServiceEnabled(this)
            startBackgroundService()
            if (findForeignAppTask(this) == null) {
                LauncherRightPanelOverlayWindow.ensureShowing(this)
            }
            LauncherOverlayBar.ensureShowing(this)
        }
    }

    override fun onStart() {
        super.onStart()
        if (!ensureHolderOwnership()) {
            Log.w(TAG, "LauncherHomeActivity onStart ignored: another HOME instance owns holder")
            return
        }
        LauncherHomeActivityHolder.isStarted = true
        if (firstDrawComplete) LauncherHomeActivityHolder.isFirstDrawComplete = true
        if (!safeModeActive) {
            vad.dashing.tbox.ui.launcher.LauncherAppWidgetManager.startListening(this)
            if (DclLogRecorder.isLoggingActive()) {
                DclLogRecorder.log("UI_LIFECYCLE", "LauncherHomeActivity onStart topTasks=${getTopTasksInfo(this)}")
            }
        }
    }

    override fun onResume() {
        super.onResume()
        val ownsHolder = ensureHolderOwnership()
        if (ownsHolder) {
            LauncherHomeActivityHolder.isResumed = true
            LauncherHomeActivityHolder.isStarted = true
            if (firstDrawComplete) LauncherHomeActivityHolder.isFirstDrawComplete = true
        } else {
            Log.w(TAG, "LauncherHomeActivity onResume ignored: another HOME instance owns holder")
        }
        if (safeModeActive) return
        DclLogRecorder.attachWindow(window)
        vad.dashing.tbox.DclLogRecorder.log("UI_LIFECYCLE", "LauncherHomeActivity onResume")
        if (ownsHolder && firstDrawComplete) {
            LauncherAccessibilityHelper.ensureNavBackServiceEnabled(this)
            val topTaskPackage = getTopTaskPackage(this)
            if (vad.dashing.tbox.ui.launcher.shouldClearFullscreenOnHomeResume(
                    isTrackedFullscreen = vad.dashing.tbox.ui.launcher.LauncherActiveAppTracker.isFullscreen(),
                    hiddenForExternalApp = LauncherWindowState.hiddenForExternalApp,
                    topTaskPackage = topTaskPackage,
                    ownPackage = packageName,
                    overlayHoldActive = LauncherOverlayElevator.overlayHoldActive,
                )
            ) {
                vad.dashing.tbox.ui.launcher.LauncherActiveAppTracker.clearFullscreenAppIfActive(
                    context = this,
                    reason = "home_on_resume",
                )
                LauncherForegroundHandoff.restoreLauncherWindow()
            }
            clearStaleActiveAppOnLauncherForeground(
                reason = "home_on_resume",
                hasFocus = LauncherHomeActivityHolder.isWindowFocused,
                topTaskPackage = topTaskPackage,
            )
            val foreign = findForeignAppTask(this)
            vad.dashing.tbox.ui.launcher.LauncherVirtualDisplayFocusController.syncHostWindowFocus(
                context = this,
                reason = "home_on_resume",
            )
            if (foreign == null) {
                LauncherRightPanelOverlayWindow.ensureShowing(this)
                vad.dashing.tbox.ui.launcher.LauncherHomeSnapshotHolder.onHomeResumed(this)
            }
            LauncherOverlayBar.ensureShowing(this)
            LauncherEdgeGestureOverlay.ensureShowing(this)
            DclUiStateNotifier.notifyUiStateChanged(this)
            vad.dashing.tbox.camd.CamdCameraRepository.refreshStatus(this, fetchPresets = true, forceLog = false)
        }
    }

    private fun clearStaleActiveAppOnLauncherForeground(
        reason: String,
        hasFocus: Boolean,
        topTaskPackage: String?,
    ) {
        val tracker = vad.dashing.tbox.ui.launcher.LauncherActiveAppTracker
        val activePkg = tracker.activeAppPackage()
        val shouldClear = vad.dashing.tbox.ui.launcher.shouldClearActiveAppOnLauncherForeground(
            hasFocus = hasFocus,
            firstDrawComplete = firstDrawComplete,
            topTaskPackage = topTaskPackage,
            ownPackage = packageName,
            hasVisibleVirtualDisplays = LauncherVirtualDisplayManager.hasVisibleDisplays(),
            overlayHoldActive = LauncherOverlayElevator.overlayHoldActive,
            hasActiveApp = !activePkg.isNullOrBlank(),
        )
        if (!shouldClear) return
        DclLogRecorder.log(
            "UI_LIFECYCLE",
            "Launcher foreground return reason=$reason activePkg=$activePkg topTaskPackage=$topTaskPackage",
        )
        tracker.onLauncherForegroundReturned(this, reason)
    }

    override fun onPause() {
        val ownsHolder = isHolderOwner()
        if (ownsHolder) {
            LauncherHomeActivityHolder.isResumed = false
            LauncherHomeActivityHolder.isWindowFocused = false
        }
        DclLogRecorder.detachWindow(window)
        if (DclLogRecorder.isLoggingActive()) {
            val topTasks = getTopTasksInfo(this)
            DclLogRecorder.log("UI_LIFECYCLE", "LauncherHomeActivity onPause isFinishing=$isFinishing topTasks=$topTasks")
        }
        if (ownsHolder && !safeModeActive && !isFinishing) {
            vad.dashing.tbox.ui.launcher.LauncherVirtualDisplayFocusController
                .reclaimFocusFromVdPauseIfNeeded(this, reason = "home_on_pause")
        }
        super.onPause()
    }

    override fun onStop() {
        if (isHolderOwner()) {
            LauncherHomeActivityHolder.isStarted = false
            if (!safeModeActive) {
                vad.dashing.tbox.ui.launcher.LauncherAppWidgetManager.stopListening(this)
            }
        } else {
            Log.w(TAG, "LauncherHomeActivity onStop ignored: another HOME instance owns holder")
        }
        if (DclLogRecorder.isLoggingActive()) {
            val topTasks = getTopTasksInfo(this)
            DclLogRecorder.log("UI_LIFECYCLE", "LauncherHomeActivity onStop isFinishing=$isFinishing topTasks=$topTasks")
        }
        super.onStop()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        vad.dashing.tbox.DclLogRecorder.log("UI_LIFECYCLE", "LauncherHomeActivity onAttachedToWindow")
    }

    override fun onDetachedFromWindow() {
        vad.dashing.tbox.DclLogRecorder.log("UI_LIFECYCLE", "LauncherHomeActivity onDetachedFromWindow")
        super.onDetachedFromWindow()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!isHolderOwner()) {
            Log.w(TAG, "LauncherHomeActivity onWindowFocusChanged ignored: another HOME instance owns holder")
            return
        }
        LauncherHomeActivityHolder.isWindowFocused = hasFocus
        if (safeModeActive) return
        if (hasFocus && firstDrawComplete) {
            val preserveVdFocus = vad.dashing.tbox.ui.launcher.LauncherVirtualDisplayFocusController
                .shouldPreserveVdFocusOnHostFocusGain(this)
            LauncherVirtualDisplayManager.onHostWindowFocusGained(preserveDisplayFocus = preserveVdFocus)
            if (vad.dashing.tbox.ui.launcher.shouldClearFullscreenOnWindowFocus(
                    hasFocus = true,
                    isTrackedFullscreen = vad.dashing.tbox.ui.launcher.LauncherActiveAppTracker.isFullscreen(),
                    hiddenForExternalApp = LauncherWindowState.hiddenForExternalApp,
                    overlayHoldActive = LauncherOverlayElevator.overlayHoldActive,
                )
            ) {
                vad.dashing.tbox.ui.launcher.LauncherActiveAppTracker.clearFullscreenAppIfActive(
                    context = this,
                    reason = "home_window_focus",
                )
                LauncherForegroundHandoff.restoreLauncherWindow()
            }
            clearStaleActiveAppOnLauncherForeground(
                reason = "home_window_focus",
                hasFocus = true,
                topTaskPackage = getTopTaskPackage(this),
            )
            vad.dashing.tbox.ui.launcher.LauncherCarSurfaceRecovery.onHomeWindowFocused(
                isAvmActive = vad.dashing.tbox.ui.launcher.LauncherAvmRepository.isAvmActive.value,
            )
            if (!wasWindowFocused) {
                vad.dashing.tbox.ui.launcher.LauncherCar3DModelTrigger.notifyWindowReturned()
                vad.dashing.tbox.camd.CamdCameraRepository.refreshStatus(this, fetchPresets = true, forceLog = false)
            }
        } else if (!hasFocus && firstDrawComplete) {
            vad.dashing.tbox.ui.launcher.LauncherVirtualDisplayFocusController
                .reclaimFocusFromVdPauseIfNeeded(this, reason = "home_window_focus_lost")
        }
        wasWindowFocused = hasFocus
        if (DclLogRecorder.isLoggingActive()) {
            val tasks = getTopTasksInfo(this)
            DclLogRecorder.logUiFocus(hasFocus, "topTasks=$tasks")
            if (LauncherVirtualDisplayManager.hasVisibleDisplays()) {
                val flags = window.attributes.flags
                val notFocusable = (flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE) != 0
                DclLogRecorder.log(
                    "VD_FOCUS",
                    "hostWindowFocusChanged hasFocus=$hasFocus notFocusable=$notFocusable ime=${vad.dashing.tbox.ui.launcher.LauncherNavAccessibilityService.isImeVisible()} overlay=${vad.dashing.tbox.ui.launcher.LauncherVirtualDisplayFocusController.isAnyLauncherOverlayOpen()}",
                )
            }
            Log.i(TAG, "onWindowFocusChanged hasFocus=$hasFocus topTasks=$tasks")
        } else {
            Log.i(TAG, "onWindowFocusChanged hasFocus=$hasFocus")
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        vad.dashing.tbox.DclLogRecorder.log("SYS_MEMORY", "LauncherHomeActivity onTrimMemory level=$level")
        vad.dashing.tbox.assistant.AssistantOrchestrator.onTrimMemory(level)
    }

    @SuppressLint("BackPressed", "GestureBackNavigation")
    @Deprecated("Deprecated in Java")
    @Suppress("MissingSuperCall", "DEPRECATION", "OVERRIDE_DEPRECATION", "GestureBackNavigation")
    override fun onBackPressed() {
        if (safeModeActive) return
        if (onBackPressedDispatcher.hasEnabledCallbacks()) {
            onBackPressedDispatcher.onBackPressed()
        } else {
            vad.dashing.tbox.ui.launcher.LauncherCar3DModelTrigger.notifyBackPressed()
            vad.dashing.tbox.ui.launcher.goLauncherBack(this, source = "activity_on_back_pressed")
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (safeModeActive) return
        vad.dashing.tbox.DclLogRecorder.log(
            "UI_LIFECYCLE",
            "LauncherHomeActivity onNewIntent action=${intent.action} categories=${intent.categories} flags=0x${Integer.toHexString(intent.flags)}",
        )
        if (intent.action == Intent.ACTION_MAIN &&
            intent.hasCategory(Intent.CATEGORY_HOME)
        ) {
            Log.w(TAG, "onNewIntent HOME")
            LauncherAppDrawerWindow.hide()
            LauncherForegroundHandoff.restoreLauncherWindow()
            goLauncherHome(this, fromHomeIntent = true, source = "onNewIntent")
        }
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (!safeModeActive) {
            vad.dashing.tbox.ui.launcher.LauncherVirtualDisplaySplitHandleOverlay.onUserInteraction(ev.actionMasked)
            vad.dashing.tbox.ui.launcher.LauncherVirtualDisplayFreeWindowHandleOverlay.onUserInteraction(ev.actionMasked)
            vad.dashing.tbox.ui.launcher.LauncherVirtualDisplayProgramWindowCloseOverlay.onUserInteraction(ev.actionMasked)
        }
        return super.dispatchTouchEvent(ev)
    }

    override fun onDestroy() {
        val ownsHolder = isHolderOwner()
        if (safeModeActive) {
            if (ownsHolder) {
                LauncherHomeActivityHolder.isFirstDrawComplete = false
                LauncherHomeActivityHolder.isStartupComplete = false
                LauncherHomeActivityHolder.isStarted = false
                LauncherHomeActivityHolder.isWindowFocused = false
                LauncherHomeActivityHolder.isResumed = false
                LauncherHomeActivityHolder.instance = null
            }
            super.onDestroy()
            return
        }
        if (DclLogRecorder.isLoggingActive()) {
            DclLogRecorder.log("UI_LIFECYCLE", "LauncherHomeActivity onDestroy isFinishing=$isFinishing topTasks=${getTopTasksInfo(this)}")
        }
        if (ownsHolder) {
            LauncherHomeActivityHolder.isFirstDrawComplete = false
            LauncherHomeActivityHolder.isStartupComplete = false
            LauncherHomeActivityHolder.isStarted = false
            LauncherHomeActivityHolder.isResumed = false
            LauncherHomeActivityHolder.isWindowFocused = false
            LauncherRightPanelOverlayWindow.destroy()
            LauncherAppDrawerWindow.hide()
            LauncherAppPickerOverlayWindow.hide()
            LauncherVehicleSettingsOverlayWindow.hide()
            vad.dashing.tbox.ui.launcher.clearSavedAppsBeforeSettings()
            vad.dashing.tbox.ui.launcher.LauncherNewSettingsOverlayWindow.hide()
            vad.dashing.tbox.ui.launcher.LauncherDialerOverlayWindow.hide(restoreHiddenApps = false)
            LauncherVehicleStatusOverlayWindow.hide()
            DriverSeatOverlayWindow.hide()
            PassengerSeatOverlayWindow.hide()
            LauncherOverlayBar.hide()
            LauncherEdgeGestureOverlay.hide()
            vad.dashing.tbox.ui.launcher.LauncherVirtualDisplaySplitHandleOverlay.hide()
            vad.dashing.tbox.ui.launcher.LauncherVirtualDisplayFreeWindowHandleOverlay.hide()
            vad.dashing.tbox.ui.launcher.LauncherVirtualDisplayProgramWindowCloseOverlay.hideAll()
            LauncherVirtualDisplayManager.releaseAll()
            runCatching { vad.dashing.tbox.camd.CamdCameraRepository.closeAllIfOpen(this) }
            runCatching { minimizeForeignFreeformTasks(this) }
            LauncherOverlayElevator.reset()
            LauncherHomeActivityHolder.instance = null
        } else {
            Log.w(TAG, "LauncherHomeActivity onDestroy skipped global cleanup: another HOME instance owns holder")
        }
        super.onDestroy()
    }

    private fun getTopTaskPackage(context: Context): String? {
        return runCatching {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return null
            @Suppress("DEPRECATION")
            am.getRunningTasks(1)?.firstOrNull()?.topActivity?.packageName
        }.getOrNull()
    }

    private fun getTopTasksInfo(context: Context): String {
        return runCatching {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return "am_null"
            @Suppress("DEPRECATION")
            val tasks = am.getRunningTasks(5) ?: return "tasks_null"
            tasks.joinToString("; ") { task ->
                "task[id=${task.id}, top=${task.topActivity?.packageName}/${task.topActivity?.shortClassName}, base=${task.baseActivity?.packageName}]"
            }
        }.getOrDefault("getRunningTasks_err")
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        applyLauncherWindowFlags()
    }

    private fun applyLauncherWindowFlags() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.statusBars())
            show(WindowInsetsCompat.Type.navigationBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun startBackgroundService() {
        val intent = Intent(this, BackgroundService::class.java).apply {
            action = BackgroundService.ACTION_START
        }
        try {
            startForegroundService(intent)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start background service", e)
        }
    }

    private fun serviceCommand(sendAction: String, extraName: String, extraValue: String) {
        val intent = Intent(this, BackgroundService::class.java).apply {
            action = sendAction
            if (extraName.isNotEmpty() && extraValue.isNotEmpty()) {
                putExtra(extraName, extraValue)
            }
        }
        try {
            startForegroundService(intent)
        } catch (e: Exception) {
            Log.e(TAG, "Service command failed", e)
        }
    }

    private fun rebootTBox() {
        serviceCommand(BackgroundService.ACTION_TBOX_REBOOT, "", "")
    }
}
