package vad.dashing.tbox.ui.launcher

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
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
 * Accessibility service for dock Back ([GLOBAL_ACTION_BACK]), tracking stock IME
 * visibility in Virtual Display mode, and noticing when a GPU-heavy overlay (AVM)
 * covers the home 3D surface.
 *
 * Freeform Back is handled in [goLauncherBack] (dock) — do not filter KEYCODE_BACK here:
 * consuming it broke overlay close and in-app navigation on single-activity apps.
 */
class LauncherNavAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile
        private var instance: LauncherNavAccessibilityService? = null

        private val _imeVisibleFlow = MutableStateFlow(false)
        val imeVisibleFlow: StateFlow<Boolean> = _imeVisibleFlow.asStateFlow()

        fun isImeVisible(): Boolean = _imeVisibleFlow.value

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

    @Volatile
    private var lastWindowPackage: String? = null

    override fun onServiceConnected() {
        instance = this
        super.onServiceConnected()
        updateImeWindowState("service_connected")
        LauncherExternalFullscreenAdoption.onAccessibilityServiceConnected(applicationContext)
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        if (instance === this) {
            instance = null
        }
        lastWindowPackage = null
        clearImeStateOnDisconnect()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        if (instance === this) {
            instance = null
        }
        lastWindowPackage = null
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
    }

    private fun updateImeWindowState(trigger: String) {
        val (visible, details) = runCatching {
            val winList = windows ?: emptyList()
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
                }
            }
            imeVisible to "trigger=$trigger winCount=${winList.size} ime=[$imeDesc]"
        }.getOrElse { err ->
            false to "trigger=$trigger err=${err.javaClass.simpleName}:${err.message}"
        }
        val previous = _imeVisibleFlow.value
        if (previous != visible) {
            _imeVisibleFlow.value = visible
            LauncherVirtualDisplayFocusController.onImeVisibilityChanged(
                context = applicationContext,
                imeVisible = visible,
                details = details,
            )
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val eventType = event.eventType
        if (eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED ||
            eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
        ) {
            val trigger = if (eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED) {
                "windows_changed"
            } else {
                "window_state_changed"
            }
            updateImeWindowState(trigger)
        }
        if (eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString().orEmpty()
        if (pkg.isNotEmpty()) {
            val ownPackage = applicationContext.packageName
            val previousPkg = lastWindowPackage
            lastWindowPackage = pkg
            val className = event.className?.toString()
            LauncherHiddenVdRevealGate.onWindowStateChanged(
                context = applicationContext,
                packageName = pkg,
                className = className,
            )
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
