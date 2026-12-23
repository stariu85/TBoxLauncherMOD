package vad.dashing.tbox.ui.launcher

import android.app.ActivityManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import android.view.WindowManager
import vad.dashing.tbox.DclLogRecorder
import vad.dashing.tbox.LauncherForegroundHandoff
import vad.dashing.tbox.LauncherHomeActivity
import vad.dashing.tbox.LauncherHomeActivityHolder
import vad.dashing.tbox.LauncherVehicleSettingsActivity
import vad.dashing.tbox.LauncherWindowState

internal data class LauncherWindowFocusInput(
    val inAppViewOnDefaultDisplay: Boolean,
    val unfocusInVdModeEnabled: Boolean,
    val hasVisibleVirtualDisplays: Boolean,
    val isInteractiveSplitPickerVisible: Boolean,
    val isImeVisible: Boolean,
    val isAnyLauncherOverlayOpen: Boolean,
    val isAvmBlankShowing: Boolean,
)

internal fun shouldLauncherWindowBeNotFocusable(input: LauncherWindowFocusInput): Boolean {
    if (input.inAppViewOnDefaultDisplay) return true
    if (!input.unfocusInVdModeEnabled) return false
    if (!input.hasVisibleVirtualDisplays) return false
    if (input.isInteractiveSplitPickerVisible) return false
    if (input.isImeVisible) return false
    if (input.isAnyLauncherOverlayOpen) return false
    if (input.isAvmBlankShowing) return false
    return true
}

internal fun shouldPreserveVdFocusOnHostFocusGain(
    unfocusInVdModeEnabled: Boolean,
    hasVisibleVirtualDisplays: Boolean,
    isImeVisible: Boolean,
    isAnyLauncherOverlayOpen: Boolean,
): Boolean {
    if (!unfocusInVdModeEnabled || !hasVisibleVirtualDisplays) return false
    return isImeVisible || isAnyLauncherOverlayOpen
}

internal fun shouldReFocusVdOnHostWindowSync(
    unfocusImeEnabled: Boolean,
    vdVisible: Boolean,
    desiredNotFocusable: Boolean,
    wasNotFocusable: Boolean,
    reason: String,
): Boolean {
    return unfocusImeEnabled && vdVisible && desiredNotFocusable &&
        (!wasNotFocusable || reason == "home_on_resume")
}

internal fun shouldRestoreHostTaskFocusAfterHiddenVdPause(
    hasVisibleVirtualDisplays: Boolean,
    hiddenForExternalApp: Boolean,
    hasForeignAppOnDefaultDisplay: Boolean,
    isHomeAliveAndResumed: Boolean,
    isAvmBlankShowing: Boolean,
    isScreenOffShowing: Boolean,
): Boolean =
    !hasVisibleVirtualDisplays &&
        !hiddenForExternalApp &&
        !hasForeignAppOnDefaultDisplay &&
        isHomeAliveAndResumed &&
        !isAvmBlankShowing &&
        !isScreenOffShowing

internal object LauncherVirtualDisplayFocusController {
    private const val TAG = "VdFocusCtrl"

    private val mainHandler = Handler(Looper.getMainLooper())
    private val inHomeOverlaySources = mutableSetOf<String>()

    @Volatile
    private var lastLoggedSummary: String? = null

    fun setInHomeOverlaySource(source: String, active: Boolean, context: Context? = null) {
        if (source.isBlank()) return
        val changed = synchronized(inHomeOverlaySources) {
            if (active) inHomeOverlaySources.add(source) else inHomeOverlaySources.remove(source)
        }
        if (changed) {
            syncHostWindowFocus(context, reason = "in_home_overlay:$source=$active")
        }
    }

    fun clearInHomeOverlaySources() {
        val hadAny = synchronized(inHomeOverlaySources) {
            val nonEmpty = inHomeOverlaySources.isNotEmpty()
            inHomeOverlaySources.clear()
            nonEmpty
        }
        if (hadAny) {
            syncHostWindowFocus(reason = "clear_in_home_overlays")
        }
    }

    fun isAnyLauncherOverlayOpen(
        includeQuickMenuAndAppDrawer: Boolean = true,
    ): Boolean {
        val hasInHomeOverlay = synchronized(inHomeOverlaySources) {
            inHomeOverlaySources.isNotEmpty()
        }
        return hasInHomeOverlay ||
            LauncherOverlayElevator.overlayHoldActive ||
            LauncherVehicleSettingsUiState.open ||
            LauncherVehicleSettingsOverlayWindow.isShowing() ||
            LauncherNewSettingsOverlayWindow.isShowing() ||
            LauncherDarkDialogOverlayWindow.isShowing() ||
            LauncherVehicleSettingsActivity.isOpen() ||
            (includeQuickMenuAndAppDrawer && LauncherAppDrawerWindow.isShowing()) ||
            LauncherAppPickerOverlayWindow.isShowing() ||
            LauncherDockSlotPickerOverlayWindow.isShowing() ||
            LauncherTopBarPickerOverlayWindow.isShowing() ||
            LauncherVehicleStatusOverlayWindow.isShowing() ||
            LauncherProfilesWelcomeWindow.isShowing() ||
            LauncherProfilesApplyWarningWindow.isShowing() ||
            LauncherTopShadeWindow.isShowing() ||
            (includeQuickMenuAndAppDrawer && LauncherAdasQuickSettingsWindow.isShowing()) ||
            DriverSeatOverlayWindow.isShowing() ||
            PassengerSeatOverlayWindow.isShowing() ||
            SeatMemorySlot3SaveOverlayWindow.isShowing() ||
            LauncherRightPanelOverlayWindow.isShowing()
    }

    fun shouldPreserveVdFocusOnHostFocusGain(context: Context): Boolean =
        shouldPreserveVdFocusOnHostFocusGain(
            unfocusInVdModeEnabled = LauncherAppConfigStore.experimentalVirtualDisplayUnfocusIme(context),
            hasVisibleVirtualDisplays = LauncherVirtualDisplayManager.hasVisibleDisplaysOccludingDesktop(),
            isImeVisible = LauncherNavAccessibilityService.isImeVisible(),
            isAnyLauncherOverlayOpen = isAnyLauncherOverlayOpen(),
        )

    fun onImeVisibilityChanged(context: Context?, imeVisible: Boolean, details: String = "") {
        val hasVd = LauncherVirtualDisplayManager.hasVisibleDisplays()
        val detailSuffix = if (details.isBlank()) "" else " $details"
        Log.i(TAG, "IME visibility changed imeVisible=$imeVisible hasVd=$hasVd$detailSuffix")
        DclLogRecorder.log(
            "VD_FOCUS",
            "imeVisibilityChanged imeVisible=$imeVisible hasVd=$hasVd$detailSuffix",
        )
        syncHostWindowFocus(
            context = context,
            reason = if (imeVisible) "ime_shown" else "ime_hidden",
        )
    }

    fun restoreHostWindowFocusAfterVdFailure(displayId: Int, source: String) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { restoreHostWindowFocusAfterVdFailure(displayId, source) }
            return
        }
        val home = LauncherHomeActivityHolder.instance
        if (home == null || home.isFinishing || home.isDestroyed) return

        val reason = "vd_focus_failed:$source:$displayId"
        if (!shouldLauncherWindowBeNotFocusable(
                LauncherWindowFocusInput(
                    inAppViewOnDefaultDisplay = false,
                    unfocusInVdModeEnabled = LauncherAppConfigStore.experimentalVirtualDisplayUnfocusIme(home),
                    hasVisibleVirtualDisplays = LauncherVirtualDisplayManager.hasVisibleDisplaysOccludingDesktop(),
                    isInteractiveSplitPickerVisible = LauncherVirtualDisplayManager.isInteractiveSplitPickerVisible(),
                    isImeVisible = LauncherNavAccessibilityService.isImeVisible(),
                    isAnyLauncherOverlayOpen = isAnyLauncherOverlayOpen(),
                    isAvmBlankShowing = LauncherAvmBlankActivity.isShowing(),
                ),
            )
        ) {
            syncHostWindowFocus(home, reason)
            return
        }

        home.window.clearFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
        restoreHomeWindow(home, requestDecorFocus = true)
        lastLoggedSummary = null
        Log.w(TAG, "restoreHostWindowFocusAfterVdFailure displayId=$displayId source=$source")
        DclLogRecorder.log(
            "VD_FOCUS",
            "restoreHostWindowFocusAfterVdFailure displayId=$displayId source=$source",
        )
    }

    fun syncHostWindowFocus(context: Context? = null, reason: String) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { syncHostWindowFocus(context, reason) }
            return
        }
        val home = LauncherHomeActivityHolder.instance ?: (context as? LauncherHomeActivity)
        if (home == null || home.isFinishing || home.isDestroyed) return

        val vdVisible = LauncherVirtualDisplayManager.hasVisibleDisplaysOccludingDesktop()
        val freeWindowDesktopExposed = LauncherVirtualDisplayManager.isDesktopExposedByFreeWindow()
        val foreign = findForeignAppTask(home)
        val inAppView = foreign != null &&
            !LauncherRightPanelOverlayWindow.isShowing() &&
            !vdVisible &&
            !freeWindowDesktopExposed
        val unfocusImeEnabled = LauncherAppConfigStore.experimentalVirtualDisplayUnfocusIme(home)
        val imeVisible = LauncherNavAccessibilityService.isImeVisible()
        val overlayOpen = isAnyLauncherOverlayOpen()
        val splitPickerVisible = LauncherVirtualDisplayManager.isInteractiveSplitPickerVisible()
        val avmShowing = LauncherAvmBlankActivity.isShowing()

        val desiredNotFocusable = shouldLauncherWindowBeNotFocusable(
            LauncherWindowFocusInput(
                inAppViewOnDefaultDisplay = inAppView,
                unfocusInVdModeEnabled = unfocusImeEnabled,
                hasVisibleVirtualDisplays = vdVisible,
                isInteractiveSplitPickerVisible = splitPickerVisible,
                isImeVisible = imeVisible,
                isAnyLauncherOverlayOpen = overlayOpen,
                isAvmBlankShowing = avmShowing,
            ),
        )

        val flags = home.window.attributes.flags
        val wasNotFocusable = (flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE) != 0

        if (desiredNotFocusable) {
            if (!wasNotFocusable) {
                home.window.addFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
                home.window.decorView.clearFocus()
            }
        } else {
            if (wasNotFocusable) {
                home.window.clearFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
            }
            if (!inAppView) {
                restoreHomeWindow(
                    home = home,
                    requestDecorFocus = !vdVisible || overlayOpen || splitPickerVisible,
                )
            }
        }

        val summary = "notFocusable=$wasNotFocusable->$desiredNotFocusable inApp=$inAppView " +
            "toggle=$unfocusImeEnabled vdVisible=$vdVisible ime=$imeVisible " +
            "overlay=$overlayOpen splitPicker=$splitPickerVisible avm=$avmShowing " +
            "a11y=${LauncherNavAccessibilityService.isConnected()}"
        if (wasNotFocusable != desiredNotFocusable || summary != lastLoggedSummary) {
            lastLoggedSummary = summary
            Log.w(TAG, "syncHostWindowFocus reason=$reason $summary")
            DclLogRecorder.log("VD_FOCUS", "syncHostWindowFocus reason=$reason $summary")
        }

        if (shouldReFocusVdOnHostWindowSync(
                unfocusImeEnabled = unfocusImeEnabled,
                vdVisible = vdVisible,
                desiredNotFocusable = desiredNotFocusable,
                wasNotFocusable = wasNotFocusable,
                reason = reason,
            )
        ) {
            LauncherVirtualDisplayManager.reFocusActiveDisplay(
                reason = "host_unfocused:$reason",
                retryOnNextTouch = wasNotFocusable && reason == "home_on_resume",
            )
        }

        LauncherVirtualDisplayManager.syncProgramWindowOverlayCoverage(
            context = home,
            source = "focus_sync:$reason",
        )
    }

    fun restoreHostFocusAfterHiddenVdPause(context: Context? = null, reason: String) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { restoreHostFocusAfterHiddenVdPause(context, reason) }
            return
        }
        val home = LauncherHomeActivityHolder.instance ?: (context as? LauncherHomeActivity)
        if (home == null || home.isFinishing || home.isDestroyed) return

        syncHostWindowFocus(home, reason = reason)

        val foreign = findForeignAppTask(home)
        val shouldRestoreTask = shouldRestoreHostTaskFocusAfterHiddenVdPause(
            hasVisibleVirtualDisplays = LauncherVirtualDisplayManager.hasVisibleDisplays(),
            hiddenForExternalApp = LauncherWindowState.hiddenForExternalApp,
            hasForeignAppOnDefaultDisplay = foreign != null,
            isHomeAliveAndResumed = LauncherHomeActivityHolder.isResumed,
            isAvmBlankShowing = LauncherAvmBlankActivity.isShowing(),
            isScreenOffShowing = LauncherScreenOffActivity.isShowing(),
        )
        if (!shouldRestoreTask) return
        if (home.hasWindowFocus() ||
            LauncherNewSettingsOverlayWindow.hasWindowFocus() ||
            LauncherDarkDialogOverlayWindow.hasWindowFocus()
        ) {
            return
        }

        runCatching {
            val am = home.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            am.moveTaskToFront(home.taskId, 0)
            Log.i(TAG, "restoreHostFocusAfterHiddenVdPause reason=$reason task=${home.taskId}")
            DclLogRecorder.log(
                "VD_FOCUS",
                "restoreHostFocusAfterHiddenVdPause reason=$reason task=${home.taskId}",
            )
        }.onFailure { err ->
            Log.w(TAG, "restoreHostFocusAfterHiddenVdPause failed reason=$reason: ${err.message}")
        }
    }

    private fun restoreHomeWindow(home: LauncherHomeActivity, requestDecorFocus: Boolean) {
        if (requestDecorFocus) {
            home.window.decorView.isFocusable = true
            home.window.decorView.isFocusableInTouchMode = true
            home.window.decorView.requestFocus()
        }
        LauncherForegroundHandoff.restoreLauncherWindow()
        if (home.window.decorView.visibility != View.VISIBLE) {
            home.window.decorView.visibility = View.VISIBLE
        }
    }
}
