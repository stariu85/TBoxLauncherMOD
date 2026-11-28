package vad.dashing.tbox.ui.launcher

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent

/**
 * Accessibility service for dock Back ([GLOBAL_ACTION_BACK]) and for noticing
 * when a GPU-heavy overlay (AVM) covers the home 3D surface.
 *
 * Freeform Back is handled in [goLauncherBack] (dock) — do not filter KEYCODE_BACK here:
 * consuming it broke overlay close and in-app navigation on single-activity apps.
 */
class LauncherNavAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile
        private var instance: LauncherNavAccessibilityService? = null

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
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        if (instance === this) {
            instance = null
        }
        lastWindowPackage = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        if (instance === this) {
            instance = null
        }
        lastWindowPackage = null
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString().orEmpty()
        if (pkg.isNotEmpty()) {
            val ownPackage = applicationContext.packageName
            val previousPkg = lastWindowPackage
            lastWindowPackage = pkg
            val className = event.className?.toString()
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
            if (pkg == ownPackage && previousPkg != null && previousPkg != ownPackage) {
                runCatching { LauncherCar3DModelTrigger.notifyWindowReturned() }
            }
            runCatching { LauncherCarSurfaceRecovery.onWindowPackage(pkg) }
            runCatching { YandexNavWindowTracker.onWindowStateChanged(pkg, applicationContext) }
        }
    }

    override fun onInterrupt() = Unit
}
