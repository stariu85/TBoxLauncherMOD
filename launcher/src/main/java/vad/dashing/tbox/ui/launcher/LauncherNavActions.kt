package vad.dashing.tbox.ui.launcher

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.hardware.input.InputManager
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.InputDevice
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import vad.dashing.tbox.LauncherForegroundHandoff
import vad.dashing.tbox.LauncherHomeActivityHolder
import vad.dashing.tbox.LauncherVehicleSettingsActivity
import vad.dashing.tbox.LauncherWindowState
import vad.dashing.tbox.assistant.AssistantTrainingRecorder
import vad.dashing.tbox.assistant.LearnedAction
import vad.dashing.tbox.camd.CamdCameraRepository
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

private const val TAG = "LauncherNav"
private const val HOME_DEBOUNCE_MS = 300L

@Volatile
private var lastHomeAtMs = 0L

/** Prevents Compose BackHandler ↔ inject KEYCODE_BACK recursion on the launcher. */
private val backDispatchInProgress = AtomicBoolean(false)

/**
 * Home: close overlays, dismiss freeform windows, bring launcher to front.
 *
 * [fromHomeIntent]=true when already handling ACTION_MAIN+HOME (onNewIntent).
 * In that case we must NOT startActivity(HOME) again — that re-enters onNewIntent
 * and freezes the UI in a tight loop.
 */
internal fun goLauncherHome(
    context: Context,
    onCloseOverlays: () -> Unit = {},
    fromHomeIntent: Boolean = false,
    source: String = "unknown",
) {
    clearLaunchingPackage()
    val stateBefore = LauncherNavLogger.captureCurrentState(context)
    val now = SystemClock.uptimeMillis()
    if (!source.startsWith("AVM") && now - lastHomeAtMs < HOME_DEBOUNCE_MS) {
        Log.w(TAG, "goLauncherHome: debounce skip fromHomeIntent=$fromHomeIntent source=$source (elapsed=${now - lastHomeAtMs}ms)")
        LauncherNavLogger.logNavAction(
            action = "HOME",
            source = source,
            stateBefore = stateBefore,
            decision = "Skipped due to debounce (<${HOME_DEBOUNCE_MS}ms, elapsed=${now - lastHomeAtMs}ms)",
        )
        return
    }
    lastHomeAtMs = now
    if (!fromHomeIntent && source != "onNewIntent" && AssistantTrainingRecorder.isRecording) {
        AssistantTrainingRecorder.record(
            LearnedAction.NavAction(LearnedAction.NAV_HOME),
        )
    }
    Log.w(TAG, "goLauncherHome fromHomeIntent=$fromHomeIntent source=$source")
    LauncherCar3DModelTrigger.notifyHomePressed()

    val settingsWereOpen = LauncherVehicleSettingsUiState.open ||
        LauncherVehicleSettingsOverlayWindow.isShowing() ||
        LauncherNewSettingsOverlayWindow.isShowing() ||
        LauncherDialerOverlayWindow.isShowing() ||
        LauncherVehicleSettingsActivity.isOpen() ||
        LauncherAppDrawerWindow.isShowing() ||
        LauncherAppPickerOverlayWindow.isShowing() ||
        CamdCameraRepository.hasActiveCameras()

    val closedList = mutableListOf<String>()
    clearSavedAppsBeforeSettings()
    runCatching {
        onCloseOverlays()
        closedList += "CustomOverlays"
    }
    runCatching {
        closeVehicleSettingsOverlay(context, restoreHiddenApps = false)
        closedList += "VehicleSettings"
    }
    runCatching {
        if (LauncherDialerOverlayWindow.isShowing()) {
            LauncherDialerOverlayWindow.hide(restoreHiddenApps = false)
            closedList += "DialerOverlay"
        }
    }
    runCatching {
        if (LauncherVehicleStatusOverlayWindow.isShowing()) {
            LauncherVehicleStatusOverlayWindow.hide()
            closedList += "VehicleStatusOverlay"
        }
    }
    runCatching {
        if (LauncherAppDrawerWindow.isShowing()) {
            LauncherAppDrawerWindow.hide()
            closedList += "AppDrawer"
        }
    }
    runCatching {
        if (LauncherAppPickerOverlayWindow.isShowing()) {
            LauncherAppPickerOverlayWindow.hide()
            closedList += "AppPicker"
        }
    }
    runCatching {
        if (LauncherTopShadeWindow.isShowing()) {
            LauncherTopShadeWindow.hide()
            closedList += "TopShade"
        }
    }
    runCatching {
        if (LauncherAdasQuickSettingsWindow.isShowing()) {
            LauncherAdasQuickSettingsWindow.hide()
            closedList += "AdasQuickSettings"
        }
    }
    runCatching {
        if (CamdCameraRepository.hasActiveCameras()) {
            CamdCameraRepository.closeAllIfOpen(context)
            closedList += "CamdCameras"
        }
    }
    val wasScreenOffShowing = LauncherScreenOffActivity.isShowing()
    runCatching {
        if (wasScreenOffShowing) {
            LauncherScreenOffActivity.hide(context)
            closedList += "ScreenOff"
        }
    }

    val home = LauncherHomeActivityHolder.instance
    if (home != null) {
        val applyFocus = Runnable {
            runCatching {
                home.window.clearFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
                home.window.decorView.isFocusable = true
                home.window.decorView.isFocusableInTouchMode = true
                home.window.decorView.requestFocus()
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            applyFocus.run()
        } else {
            home.runOnUiThread { applyFocus.run() }
        }
    }



    val useRootSvc = RootSvcWmBridge.isEnabled(context)
    val virtualDisplayMode = LauncherVirtualDisplayManager.isVirtualDisplayModeEffective(context) ||
        LauncherVirtualDisplayManager.hasVisibleDisplays()
    val hadVisibleVirtualDisplays = LauncherVirtualDisplayManager.hasVisibleDisplays()
    val hasForeignApp = hasActiveForeignApp(context)
    val hasActiveTrackedApp = LauncherActiveAppTracker.hasActiveApp()
    val hiddenForExternalAppBefore = LauncherWindowState.hiddenForExternalApp
    val homeAlive = home != null && !home.isFinishing && !home.isDestroyed
    val needsDefaultDisplayHome = !homeAlive ||
        !LauncherHomeActivityHolder.isResumed ||
        hiddenForExternalAppBefore ||
        LauncherActiveAppTracker.isFullscreen() ||
        LauncherAvmBlankActivity.isShowing() ||
        wasScreenOffShowing ||
        source.startsWith("AVM")

    if (hadVisibleVirtualDisplays) {
        LauncherVirtualDisplayManager.adoptVisibleDisplaysIntoProgramWindows(context)
    }

    if (hadVisibleVirtualDisplays || virtualDisplayMode) {
        val deferPauseMs = if (useRootSvc && virtualDisplayMode && needsDefaultDisplayHome) 220L else 0L
        LauncherVirtualDisplayManager.hideAll(
            source = source,
            pauseDisplays = true,
            deferPauseMs = deferPauseMs,
        )
    }

    if (virtualDisplayMode) {
        if (useRootSvc) {
            RootSvcWmBridge.moveDefaultDisplayForeignTasksToBackAsync(context, source)
        }
        LauncherActiveAppTracker.onHomePressed()
        if (!needsDefaultDisplayHome) {
            runCatching { LauncherForegroundHandoff.restoreLauncherWindow() }
            runCatching { LauncherOverlayElevator.clearHoldWithoutRestore() }
            runCatching {
                home.window.decorView.visibility = View.VISIBLE
                home.window.decorView.isFocusable = true
                home.window.decorView.isFocusableInTouchMode = true
                home.window.decorView.requestFocus()
            }
            LauncherVirtualDisplayFocusController.syncHostWindowFocus(home, reason = "go_home:$source")
            LauncherRightPanelOverlayWindow.hide()
            LauncherNavLogger.logNavAction(
                action = "HOME",
                source = source,
                stateBefore = stateBefore,
                decision = "VirtualDisplay mode: hid VDs via setSurface(null) and restored launcher focus (closedOverlays=[${closedList.joinToString()}], hadVisibleVirtualDisplays=$hadVisibleVirtualDisplays)",
                result = "vdHidden=true",
            )
            return
        }
    }

    val dispatchSystemHome = shouldDispatchSystemHome(
        fromHomeIntent = fromHomeIntent,
        source = source,
        homeAlive = homeAlive,
        homeResumed = LauncherHomeActivityHolder.isResumed,
        hiddenForExternalApp = hiddenForExternalAppBefore,
        hasForeignApp = hasForeignApp,
        hasActiveTrackedApp = hasActiveTrackedApp,
        avmBlankShowing = LauncherAvmBlankActivity.isShowing() || wasScreenOffShowing,
    )

    if (!virtualDisplayMode) {
        runCatching { minimizeForeignFreeformTasks(context, source = source) }
        LauncherActiveAppTracker.onHomePressed()
    }

    runCatching { LauncherForegroundHandoff.restoreLauncherWindow() }
    runCatching { LauncherOverlayElevator.clearHoldWithoutRestore() }
    runCatching { LauncherOverlayElevator.bringLauncherToFront(context) }

    var broughtToFront = false
    if (homeAlive) {
        runCatching {
            home.window.decorView.visibility = View.VISIBLE
            home.window.decorView.isFocusable = true
            home.window.decorView.isFocusableInTouchMode = true
            home.window.decorView.requestFocus()
        }
        runCatching {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            if (home.taskId > 0) {
                am.moveTaskToFront(home.taskId, ActivityManager.MOVE_TASK_WITH_HOME)
                broughtToFront = true
            }
            Log.w(TAG, "goLauncherHome: brought to front task=${home.taskId}")
        }.onFailure {
            LauncherNavLogger.logNavError("HOME", source, "Failed moveTaskToFront for Home taskId=${home.taskId}", it, stateBefore)
        }
    }

    if (dispatchSystemHome) {
        runCatching {
            context.startActivity(
                Intent(Intent.ACTION_MAIN).apply {
                    addCategory(Intent.CATEGORY_HOME)
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED or
                        Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP
                },
            )
        }.onFailure {
            Log.w(TAG, "goLauncherHome: startActivity failed", it)
            LauncherNavLogger.logNavError("HOME", source, "startActivity(CATEGORY_HOME) failed", it, stateBefore)
        }
        LauncherNavAccessibilityService.dispatchGlobalHome()
    }

    LauncherRightPanelOverlayWindow.hide()

    LauncherNavLogger.logNavAction(
        action = "HOME",
        source = source,
        stateBefore = stateBefore,
        decision = "closedOverlays=[${closedList.joinToString()}], settingsWereOpen=$settingsWereOpen, broughtHomeToFront=$broughtToFront, fromHomeIntent=$fromHomeIntent, dispatchSystemHome=$dispatchSystemHome",
        result = "hasForeignApp=$hasForeignApp",
    )
}

internal fun shouldDispatchSystemHome(
    fromHomeIntent: Boolean,
    source: String,
    homeAlive: Boolean,
    homeResumed: Boolean,
    hiddenForExternalApp: Boolean,
    hasForeignApp: Boolean,
    hasActiveTrackedApp: Boolean,
    avmBlankShowing: Boolean,
): Boolean {
    if (fromHomeIntent) return false
    if (source.startsWith("AVM")) return true
    if (homeAlive && homeResumed && !hiddenForExternalApp && !hasForeignApp && !hasActiveTrackedApp && !avmBlankShowing) {
        return false
    }
    return true
}

/**
 * Back action: complete analog of the physical Back button on the steering wheel.
 * Delivers a system BACK (GLOBAL_ACTION_BACK / KEYCODE_BACK) directly into the currently focused window.
 */
@Suppress("UNUSED_PARAMETER")
internal fun goLauncherBack(
    context: Context,
    vehicleSettingsOpen: Boolean = false,
    onCloseVehicleSettings: () -> Unit = {},
    source: String = "unknown",
) {
    LauncherCar3DModelTrigger.notifyBackPressed()
    val stateBefore = LauncherNavLogger.captureCurrentState(context)

    if (backDispatchInProgress.get()) {
        Log.w(TAG, "goLauncherBack: skip re-entrant (inject/BackHandler loop) source=$source")
        LauncherNavLogger.logNavAction(
            action = "BACK",
            source = source,
            stateBefore = stateBefore,
            decision = "Skipped re-entrant BACK loop",
        )
        return
    }

    if (AssistantTrainingRecorder.isRecording) {
        AssistantTrainingRecorder.record(
            LearnedAction.NavAction(LearnedAction.NAV_BACK),
        )
    }

    when {
        LauncherTopShadeWindow.isShowing() -> {
            LauncherTopShadeWindow.hide()
            LauncherNavLogger.logNavAction("BACK", source, stateBefore, result = "Closed TopShadeWindow")
            return
        }
        vehicleSettingsOpen ||
            LauncherVehicleSettingsUiState.open ||
            LauncherVehicleSettingsOverlayWindow.isShowing() ||
            LauncherNewSettingsOverlayWindow.isShowing() ||
            LauncherVehicleSettingsActivity.isOpen() -> {
            onCloseVehicleSettings()
            closeVehicleSettingsOverlay(context)
            LauncherNavLogger.logNavAction("BACK", source, stateBefore, result = "Closed VehicleSettingsOverlay")
            return
        }
        LauncherDialerOverlayWindow.isShowing() -> {
            LauncherDialerOverlayWindow.hide()
            LauncherNavLogger.logNavAction("BACK", source, stateBefore, result = "Closed DialerOverlay")
            return
        }
        LauncherAppPickerOverlayWindow.isShowing() -> {
            LauncherAppPickerOverlayWindow.hide()
            LauncherNavLogger.logNavAction("BACK", source, stateBefore, result = "Closed AppPickerOverlay")
            return
        }
        LauncherVehicleStatusOverlayWindow.isShowing() -> {
            LauncherVehicleStatusOverlayWindow.hide()
            LauncherNavLogger.logNavAction("BACK", source, stateBefore, result = "Closed VehicleStatusOverlay")
            return
        }
        LauncherDockSlotPickerOverlayWindow.isShowing() -> {
            LauncherDockSlotPickerOverlayWindow.hide()
            LauncherNavLogger.logNavAction("BACK", source, stateBefore, result = "Closed DockSlotPickerOverlay")
            return
        }
        DriverSeatOverlayWindow.isShowing() -> {
            DriverSeatOverlayWindow.hide()
            LauncherNavLogger.logNavAction("BACK", source, stateBefore, result = "Closed DriverSeatOverlay")
            return
        }
        PassengerSeatOverlayWindow.isShowing() -> {
            PassengerSeatOverlayWindow.hide()
            LauncherNavLogger.logNavAction("BACK", source, stateBefore, result = "Closed PassengerSeatOverlay")
            return
        }
        LauncherAdasQuickSettingsWindow.isShowing() -> {
            LauncherAdasQuickSettingsWindow.hide()
            LauncherNavLogger.logNavAction("BACK", source, stateBefore, result = "Closed AdasQuickSettings")
            return
        }
        LauncherAppDrawerWindow.isShowing() -> {
            LauncherAppDrawerWindow.hide()
            LauncherNavLogger.logNavAction("BACK", source, stateBefore, result = "Closed AppDrawerWindow")
            return
        }
    }

    if (LauncherVirtualDisplayManager.isInteractiveSplitPickerVisible()) {
        LauncherVirtualDisplayManager.cancelInteractiveSplit()
        LauncherNavLogger.logNavAction("BACK", source, stateBefore, result = "Cancelled interactive split picker")
        return
    }

    if (LauncherVirtualDisplayManager.hasVisibleDisplays() &&
        LauncherVirtualDisplayManager.sendBackToActiveDisplay()
    ) {
        LauncherNavLogger.logNavAction("BACK", source, stateBefore, result = "Dispatched BACK to active VirtualDisplay")
        return
    }

    if (LauncherVirtualDisplayManager.sendBackToProgramWindow()) {
        LauncherNavLogger.logNavAction("BACK", source, stateBefore, result = "Dispatched BACK to program window")
        return
    }

    if (findForeignAppTask(context) == null) {
        Log.w(TAG, "goLauncherBack: on root desktop — BACK ignored")
        LauncherNavLogger.logNavAction("BACK", source, stateBefore, decision = "Ignored on root desktop")
        return
    }

    Log.w(TAG, "goLauncherBack: dispatching physical Back source=$source")
    LauncherNavLogger.logNavAction(
        action = "BACK",
        source = source,
        stateBefore = stateBefore,
        decision = "Dispatching physical Back into active window",
    )
    dispatchPhysicalBack(source)
}

/**
 * Same path as Back Button Pro: accessibility GLOBAL_ACTION_BACK when the service
 * is connected; otherwise InputManager inject (scrcpy/HW-style flags).
 */
internal fun dispatchPhysicalBack(source: String = "unknown") {
    val home = LauncherHomeActivityHolder.instance
    if (home != null && LauncherHomeActivityHolder.isResumed && findForeignAppTask(home) == null) {
        val hasOverlays = LauncherVehicleSettingsOverlayWindow.isShowing() ||
            LauncherNewSettingsOverlayWindow.isShowing() ||
            LauncherDialerOverlayWindow.isShowing() ||
            LauncherVehicleSettingsActivity.isOpen() ||
            LauncherAppDrawerWindow.isShowing() ||
            LauncherAppPickerOverlayWindow.isShowing() ||
            LauncherVehicleStatusOverlayWindow.isShowing()
        if (!hasOverlays) {
            Log.w(TAG, "dispatchPhysicalBack: ignored on root desktop source=$source")
            LauncherNavLogger.logNavAction("BACK_DELIVER", source, result = "Ignored on root desktop")
            return
        }
    }
    if (!LauncherNavAccessibilityService.isConnected()) {
        LauncherHomeActivityHolder.instance?.let {
            LauncherAccessibilityHelper.ensureNavBackServiceEnabled(it)
        }
    }
    if (LauncherNavAccessibilityService.dispatchGlobalBack()) {
        Log.w(TAG, "BACK via accessibility global action source=$source")
        LauncherNavLogger.logNavAction("BACK_DELIVER", source, result = "Dispatched via AccessibilityService GLOBAL_ACTION_BACK")
        return
    }
    if (injectKeyEvent(KeyEvent.KEYCODE_BACK)) {
        Log.w(TAG, "BACK via InputManager inject source=$source")
        LauncherNavLogger.logNavAction("BACK_DELIVER", source, result = "Dispatched via InputManager KEYCODE_BACK inject")
        return
    }
    Log.e(TAG, "BACK FAILED: could not deliver KEYCODE_BACK source=$source")
    LauncherNavLogger.logNavError(
        action = "BACK_DELIVER",
        source = source,
        reason = "Failed to deliver KEYCODE_BACK: AccessibilityService not connected and InputManager inject failed",
    )
}

internal fun injectKeyEvent(keyCode: Int): Boolean {
    return runCatching {
        val imClass = InputManager::class.java
        val im = imClass.getDeclaredMethod("getInstance").invoke(null)
        val inject = imClass.getMethod(
            "injectInputEvent",
            android.view.InputEvent::class.java,
            Int::class.javaPrimitiveType,
        )
        val now = SystemClock.uptimeMillis()
        val flags = KeyEvent.FLAG_FROM_SYSTEM or KeyEvent.FLAG_VIRTUAL_HARD_KEY
        val down = KeyEvent(
            now, now, KeyEvent.ACTION_DOWN, keyCode, 0, 0,
            KeyCharacterMap.VIRTUAL_KEYBOARD, 0, flags, InputDevice.SOURCE_KEYBOARD,
        )
        val up = KeyEvent(
            now + 10, now + 10, KeyEvent.ACTION_UP, keyCode, 0, 0,
            KeyCharacterMap.VIRTUAL_KEYBOARD, 0, flags, InputDevice.SOURCE_KEYBOARD,
        )
        val modeAsync = 0
        val downOk = inject.invoke(im, down, modeAsync) as? Boolean ?: false
        val upOk = inject.invoke(im, up, modeAsync) as? Boolean ?: false
        Log.w(TAG, "injectKeyEvent keyCode=$keyCode down=$downOk up=$upOk")
        downOk && upOk
    }.onFailure {
        Log.w(TAG, "injectKeyEvent keyCode=$keyCode failed", it)
    }.getOrDefault(false)
}

internal data class ForeignAppTask(
    val taskId: Int,
    val packageName: String,
    val topActivityClass: String?,
)

internal fun hasActiveForeignApp(context: Context): Boolean {
    return findForeignAppTask(context) != null
}

internal fun isSplitActiveOnScreen(@Suppress("UNUSED_PARAMETER") context: Context): Boolean {
    return LauncherVirtualDisplayManager.isSplitVisible() || FreeformLaunchRegistry.snapshot().size >= 2
}

internal fun findForeignAppTask(context: Context): ForeignAppTask? {
    if (LauncherHomeActivityHolder.isResumed && !LauncherWindowState.hiddenForExternalApp) {
        return null
    }

    val activeTask = LauncherActiveAppTracker.getActiveForeignTask()
    if (activeTask != null) return activeTask

    val trackedPackages = FreeformLaunchRegistry.snapshot()
    val lastActive = LauncherHistoryTracker.lastActivePackage()
    val fallbackPkg = if (lastActive != null && lastActive in trackedPackages) {
        lastActive
    } else {
        trackedPackages.firstOrNull()
    }

    if (fallbackPkg != null) {
        return ForeignAppTask(-1, fallbackPkg, null)
    }

    return null
}
