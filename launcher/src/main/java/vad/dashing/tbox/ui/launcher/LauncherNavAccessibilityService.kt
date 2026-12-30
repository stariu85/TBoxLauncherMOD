package vad.dashing.tbox.ui.launcher

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityWindowInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

internal fun isImeWindowBoundsVisible(
    type: Int,
    left: Int,
    top: Int,
    right: Int,
    bottom: Int,
): Boolean = type == AccessibilityWindowInfo.TYPE_INPUT_METHOD && right > left && bottom > top

/**
 * Returns `true` when an active/focused non-launcher system window (such as the Android
 * notification shade, a system dialog, or an OEM HU overlay) is large enough to cover
 * the desktop rather than being a thin status/navigation bar or toast.
 */
internal fun isSystemOverlayWindowCoveringDesktop(
    type: Int,
    isFocused: Boolean,
    isActive: Boolean,
    packageName: String?,
    ownPackage: String,
    left: Int,
    top: Int,
    right: Int,
    bottom: Int,
): Boolean {
    if (type != AccessibilityWindowInfo.TYPE_SYSTEM) return false
    if (!isFocused && !isActive) return false
    if (!packageName.isNullOrBlank() && packageName == ownPackage) return false
    val width = right - left
    val height = bottom - top
    return width >= 300 && height >= 240
}

/**
 * Accessibility service for dock Back ([GLOBAL_ACTION_BACK]), tracking stock IME
 * visibility in Virtual Display mode, and noticing when a GPU-heavy overlay (AVM)
 * covers the home 3D surface.
 *
 * Freeform Back is handled in [goLauncherBack] (dock) — do not filter KEYCODE_BACK here:
 * consuming it broke overlay close and in-app navigation on single-activity apps.
 */
class LauncherNavAccessibilityService : AccessibilityService() {

    companion object {
        private const val WINDOWS_CHANGED_DEBOUNCE_MS = 120L
        private const val WINDOW_STATE_IME_DEBOUNCE_MS = 40L

        @Volatile
        private var instance: LauncherNavAccessibilityService? = null

        private val _imeVisibleFlow = MutableStateFlow(false)
        val imeVisibleFlow: StateFlow<Boolean> = _imeVisibleFlow.asStateFlow()

        fun isImeVisible(): Boolean = _imeVisibleFlow.value

        private val _systemOverlayVisibleFlow = MutableStateFlow(false)
        val systemOverlayVisibleFlow: StateFlow<Boolean> = _systemOverlayVisibleFlow.asStateFlow()

        fun isSystemOverlayVisible(): Boolean = _systemOverlayVisibleFlow.value

        /**
         * Hardware-like Back via the accessibility global action. Works without INJECT_EVENTS,
         * which is why the dock Back button prefers it when the service is enabled.
         */
        fun dispatchGlobalBack(): Boolean {
            val service = instance ?: return false
            val home = vad.dashing.tbox.LauncherHomeActivityHolder.instance
            if (home != null && vad.dashing.tbox.LauncherHomeActivityHolder.isResumed) {
                if (findForeignAppTask(home) == null) {
                    val hasOverlays = LauncherVehicleSettingsOverlayWindow.isShowing() ||
                        LauncherNewSettingsOverlayWindow.isShowing() ||
                        LauncherDialerOverlayWindow.isShowing() ||
                        vad.dashing.tbox.LauncherVehicleSettingsActivity.isOpen() ||
                        LauncherAppDrawerWindow.isShowing() ||
                        LauncherAppPickerOverlayWindow.isShowing()
                    if (!hasOverlays) {
                        android.util.Log.w("LauncherNav", "dispatchGlobalBack: ignored on root desktop")
                        return false
                    }
                }
            }
            return runCatching {
                service.performGlobalAction(GLOBAL_ACTION_BACK)
            }.getOrDefault(false)
        }

        /**
         * Home via the accessibility global action. Works without INJECT_EVENTS.
         */
        fun dispatchGlobalHome(): Boolean {
            val service = instance ?: return false
            return runCatching {
                service.performGlobalAction(GLOBAL_ACTION_HOME)
            }.getOrDefault(false)
        }

        fun isConnected(): Boolean = instance != null
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val scanLock = Any()
    private var scanThread: HandlerThread? = null
    private var scanHandler: Handler? = null
    @Volatile
    private var pendingScanTrigger: String = "windows_changed"
    private val pendingScanRunnable = Runnable {
        updateImeWindowState(pendingScanTrigger)
    }

    @Volatile
    private var lastWindowPackage: String? = null

    private fun ensureScanHandler(): Handler {
        synchronized(scanLock) {
            val existing = scanHandler
            val existingThread = scanThread
            if (existing != null && existingThread != null && existingThread.isAlive) {
                return existing
            }
            val thread = HandlerThread("a11y-ime-scan").apply { start() }
            val handler = Handler(thread.looper)
            scanThread = thread
            scanHandler = handler
            return handler
        }
    }

    private fun stopScanHandler() {
        synchronized(scanLock) {
            scanHandler?.removeCallbacks(pendingScanRunnable)
            scanThread?.quitSafely()
            scanHandler = null
            scanThread = null
        }
    }

    private fun scheduleImeWindowStateUpdate(trigger: String, delayMs: Long) {
        if (instance !== this) return
        val handler = ensureScanHandler()
        pendingScanTrigger = trigger
        handler.removeCallbacks(pendingScanRunnable)
        if (delayMs <= 0L) {
            handler.post(pendingScanRunnable)
        } else {
            handler.postDelayed(pendingScanRunnable, delayMs)
        }
    }

    override fun onServiceConnected() {
        instance = this
        super.onServiceConnected()
        scheduleImeWindowStateUpdate("service_connected", delayMs = 0L)
        LauncherExternalFullscreenAdoption.onAccessibilityServiceConnected(applicationContext)
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        if (instance === this) {
            instance = null
        }
        lastWindowPackage = null
        stopScanHandler()
        clearImeStateOnDisconnect()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        if (instance === this) {
            instance = null
        }
        lastWindowPackage = null
        stopScanHandler()
        clearImeStateOnDisconnect()
        super.onDestroy()
    }

    private fun clearImeStateOnDisconnect() {
        if (_imeVisibleFlow.value) {
            _imeVisibleFlow.value = false
            LauncherVirtualDisplayFocusController.onImeVisibilityChanged(
                context = applicationContext,
                imeVisible = false,
                details = "service_disconnected",
            )
        }
        if (_systemOverlayVisibleFlow.value) {
            _systemOverlayVisibleFlow.value = false
            LauncherVirtualDisplayManager.syncProgramWindowOverlayCoverage(
                context = applicationContext,
                source = "a11y_disconnected",
            )
        }
    }

    private fun updateImeWindowState(trigger: String) {
        if (instance !== this) return
        val ownPackage = applicationContext.packageName
        var systemOverlayVisible = false
        val (visible, details) = runCatching {
            val winList = windows ?: emptyList()
            try {
                val rect = Rect()
                var imeVisible = false
                val imeDesc = StringBuilder()
                for (w in winList) {
                    if (w.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD) {
                        w.getBoundsInScreen(rect)
                        val boundsOk = isImeWindowBoundsVisible(
                            type = w.type,
                            left = rect.left,
                            top = rect.top,
                            right = rect.right,
                            bottom = rect.bottom,
                        )
                        if (boundsOk) {
                            imeVisible = true
                        }
                        if (imeDesc.isNotEmpty()) imeDesc.append("; ")
                        imeDesc.append("id=").append(w.id)
                            .append(" bounds=[").append(rect.left).append(',').append(rect.top)
                            .append(',').append(rect.right).append(',').append(rect.bottom).append(']')
                            .append(" active=").append(w.isActive)
                            .append(" focused=").append(w.isFocused)
                            .append(" title=").append(w.title)
                    } else if (!systemOverlayVisible &&
                        w.type == AccessibilityWindowInfo.TYPE_SYSTEM &&
                        (w.isFocused || w.isActive)
                    ) {
                        w.getBoundsInScreen(rect)
                        val rootNode = runCatching { w.root }.getOrNull()
                        val pkg = try {
                            rootNode?.packageName?.toString()
                        } finally {
                            @Suppress("DEPRECATION")
                            runCatching { rootNode?.recycle() }
                        }
                        if (isSystemOverlayWindowCoveringDesktop(
                                type = w.type,
                                isFocused = w.isFocused,
                                isActive = w.isActive,
                                packageName = pkg,
                                ownPackage = ownPackage,
                                left = rect.left,
                                top = rect.top,
                                right = rect.right,
                                bottom = rect.bottom,
                            )
                        ) {
                            systemOverlayVisible = true
                        }
                    }
                }
                imeVisible to "trigger=$trigger winCount=${winList.size} ime=[$imeDesc]"
            } finally {
                for (w in winList) {
                    @Suppress("DEPRECATION")
                    runCatching { w.recycle() }
                }
            }
        }.getOrElse { err ->
            false to "trigger=$trigger err=${err.javaClass.simpleName}:${err.message}"
        }
        if (instance !== this) return
        val imeChanged = _imeVisibleFlow.value != visible
        val overlayChanged = _systemOverlayVisibleFlow.value != systemOverlayVisible
        if (!imeChanged && !overlayChanged) return
        mainHandler.post {
            if (instance !== this) return@post
            val previous = _imeVisibleFlow.value
            if (previous != visible) {
                _imeVisibleFlow.value = visible
                LauncherVirtualDisplayFocusController.onImeVisibilityChanged(
                    context = applicationContext,
                    imeVisible = visible,
                    details = details,
                )
            }
            val prevSystemOverlay = _systemOverlayVisibleFlow.value
            if (prevSystemOverlay != systemOverlayVisible) {
                _systemOverlayVisibleFlow.value = systemOverlayVisible
                LauncherVirtualDisplayManager.syncProgramWindowOverlayCoverage(
                    context = applicationContext,
                    source = "a11y_system_overlay:$systemOverlayVisible:$trigger",
                )
            }
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val eventType = event.eventType
        val rawPkg = event.packageName?.toString().orEmpty().ifEmpty { "unknown" }
        LauncherBinderStormMonitor.record("a11y:$eventType:$rawPkg")
        if (eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED ||
            eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
        ) {
            val isWindowsChanged = eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED
            val trigger = if (isWindowsChanged) "windows_changed" else "window_state_changed"
            val delayMs = if (isWindowsChanged) {
                WINDOWS_CHANGED_DEBOUNCE_MS
            } else {
                WINDOW_STATE_IME_DEBOUNCE_MS
            }
            scheduleImeWindowStateUpdate(trigger, delayMs = delayMs)
        }
        if (eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString().orEmpty()
        if (pkg.isNotEmpty()) {
            val ownPackage = applicationContext.packageName
            val previousPkg = lastWindowPackage
            lastWindowPackage = pkg
            val className = event.className?.toString()
            LauncherExternalFullscreenAdoption.onWindowStateChanged(applicationContext, pkg)
            if (shouldClearFullscreenOnAccessibilityWindow(
                    windowPackage = pkg,
                    windowClassName = className,
                    ownPackage = ownPackage,
                    homeActivityClassName = vad.dashing.tbox.LauncherHomeActivity::class.java.name,
                    isTrackedFullscreen = LauncherActiveAppTracker.isFullscreen(),
                    hiddenForExternalApp = vad.dashing.tbox.LauncherWindowState.hiddenForExternalApp,
                    overlayHoldActive = LauncherOverlayElevator.overlayHoldActive,
                )
            ) {
                runCatching {
                    val cleared = LauncherActiveAppTracker.clearFullscreenAppIfActive(
                        context = applicationContext,
                        reason = "a11y_home_window",
                    )
                    if (cleared) {
                        vad.dashing.tbox.LauncherForegroundHandoff.restoreLauncherWindow()
                        vad.dashing.tbox.LauncherHomeActivityHolder.instance?.let { home ->
                            if (!home.isFinishing && !home.isDestroyed) {
                                home.window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
                            }
                        }
                    }
                }
            }
            val isInternalPauseActivity = isInternalAvmOrVdPauseActivity(
                windowPackage = pkg,
                windowClassName = className,
                ownPackage = ownPackage,
            )
            if (!isInternalPauseActivity) {
                if (pkg == ownPackage && previousPkg != null && previousPkg != ownPackage) {
                    runCatching { LauncherCar3DModelTrigger.notifyWindowReturned() }
                }
                if (!LauncherVirtualDisplayManager.isVirtualDisplayModeEffective(applicationContext)) {
                    runCatching { LauncherCarSurfaceRecovery.onWindowPackage(pkg) }
                }
            }
            runCatching { YandexNavWindowTracker.onWindowStateChanged(pkg, applicationContext) }
        }
    }

    override fun onInterrupt() = Unit
}

internal fun isInternalAvmOrVdPauseActivity(
    windowPackage: String,
    windowClassName: String?,
    ownPackage: String,
): Boolean {
    if (windowPackage != ownPackage || windowClassName.isNullOrBlank()) return false
    return windowClassName == LauncherAvmBlankActivity::class.java.name ||
        windowClassName == LauncherVdPauseActivity::class.java.name ||
        windowClassName == LauncherScreenOffActivity::class.java.name
}
