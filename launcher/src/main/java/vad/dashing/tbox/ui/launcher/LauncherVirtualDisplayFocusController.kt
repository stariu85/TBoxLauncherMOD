package vad.dashing.tbox.ui.launcher

import android.app.ActivityManager
import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Display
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

internal fun shouldRestoreLauncherWindowOnFocusSync(
    reason: String,
    hiddenForExternalApp: Boolean,
    isTrackedFullscreen: Boolean,
    overlayOpen: Boolean,
    splitPickerVisible: Boolean,
): Boolean {
    val isImeReason = reason == "ime_shown" || reason == "ime_hidden"
    if (isImeReason && !overlayOpen && !splitPickerVisible && (hiddenForExternalApp || isTrackedFullscreen)) {
        return false
    }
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

internal enum class PostVdPauseFocusTarget {
    NONE,
    ACTIVE_VD,
    HOME_TASK,
    SCREEN_OFF_TASK,
}

/**
 * Picks which task/display should reclaim AMS/InputDispatcher focus right after a
 * `FLAG_NOT_FOCUSABLE` [LauncherVdPauseActivity] becomes active on a secondary virtual display.
 *
 * On Android 9, leaving `mFocusedApplicationHandle` on a non-focusable pause activity makes
 * `InputDispatcher` wait indefinitely for a focused window on key events (e.g. steering wheel
 * `KEYCODE_MEDIA_NEXT`) and triggers an ANR.
 */
internal fun resolvePostVdPauseFocusTarget(
    hasVisibleVirtualDisplays: Boolean,
    hasActiveUnpausedVirtualDisplay: Boolean,
    unfocusInVdModeEnabled: Boolean,
    isScreenOffShowing: Boolean,
    isAvmBlankShowing: Boolean,
    hiddenForExternalApp: Boolean,
    hasForeignAppOnDefaultDisplay: Boolean,
    isHomeAliveAndVisible: Boolean,
    isOverlayOpen: Boolean,
    isImeVisible: Boolean,
    isInteractiveSplitPickerVisible: Boolean,
    isVehicleSettingsActivityOpen: Boolean = false,
): PostVdPauseFocusTarget {
    if (isScreenOffShowing) return PostVdPauseFocusTarget.SCREEN_OFF_TASK
    if (isAvmBlankShowing || isVehicleSettingsActivityOpen) return PostVdPauseFocusTarget.NONE
    if (hasVisibleVirtualDisplays && hasActiveUnpausedVirtualDisplay) {
        val preferHostFocus = !unfocusInVdModeEnabled ||
            isOverlayOpen ||
            isImeVisible ||
            isInteractiveSplitPickerVisible
        return if (preferHostFocus) {
            if (isHomeAliveAndVisible) PostVdPauseFocusTarget.HOME_TASK else PostVdPauseFocusTarget.NONE
        } else {
            PostVdPauseFocusTarget.ACTIVE_VD
        }
    }
    if (hiddenForExternalApp || hasForeignAppOnDefaultDisplay) return PostVdPauseFocusTarget.NONE
    return if (isHomeAliveAndVisible) PostVdPauseFocusTarget.HOME_TASK else PostVdPauseFocusTarget.NONE
}

internal fun isVdPauseActivityComponent(className: String?): Boolean {
    if (className.isNullOrBlank()) return false
    val pauseClass = LauncherVdPauseActivity::class.java
    return className == pauseClass.name || className.endsWith(".${pauseClass.simpleName}")
}

internal fun shouldReclaimHomeFocusOnPauseOrFocusLoss(
    topTaskActivityClassName: String?,
    hasVisibleVirtualDisplays: Boolean,
    hiddenForExternalApp: Boolean,
    isAvmBlankShowing: Boolean,
    isScreenOffShowing: Boolean,
    isVehicleSettingsActivityOpen: Boolean = false,
): Boolean =
    isVdPauseActivityComponent(topTaskActivityClassName) &&
        !hasVisibleVirtualDisplays &&
        !hiddenForExternalApp &&
        !isAvmBlankShowing &&
        !isScreenOffShowing &&
        !isVehicleSettingsActivityOpen

internal object LauncherVirtualDisplayFocusController {
    private const val TAG = "VdFocusCtrl"
    private const val VD_PAUSE_RECLAIM_RETRY_FIRST_MS = 250L
    private const val VD_PAUSE_RECLAIM_RETRY_SECOND_MS = 900L

    private val mainHandler = Handler(Looper.getMainLooper())
    private val inHomeOverlaySources = mutableSetOf<String>()
    private var pendingReclaimRunnables: MutableList<Runnable> = mutableListOf()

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
            LauncherDialerOverlayWindow.isShowing() ||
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
            if (!inAppView &&
                shouldRestoreLauncherWindowOnFocusSync(
                    reason = reason,
                    hiddenForExternalApp = LauncherWindowState.hiddenForExternalApp,
                    isTrackedFullscreen = LauncherActiveAppTracker.isFullscreen(),
                    overlayOpen = overlayOpen,
                    splitPickerVisible = splitPickerVisible,
                )
            ) {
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
            LauncherDialerOverlayWindow.hasWindowFocus() ||
            LauncherDarkDialogOverlayWindow.hasWindowFocus()
        ) {
            return
        }

        moveTaskToFrontSafely(home, home.taskId, target = "home", source = reason)
    }

    /**
     * Immediately hands AMS/InputDispatcher focus away from a newly created/resumed
     * `FLAG_NOT_FOCUSABLE` [LauncherVdPauseActivity] on a secondary virtual display without
     * skipping on stale `hasWindowFocus()` values.
     */
    fun releaseFocusAfterVdPause(
        context: Context,
        pausedDisplayId: Int,
        source: String,
        onlyIfStillNeeded: Boolean = false,
        allowStartActivityFallback: Boolean = false,
    ) {
        val appCtx = context.applicationContext
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post {
                releaseFocusAfterVdPause(
                    context = appCtx,
                    pausedDisplayId = pausedDisplayId,
                    source = source,
                    onlyIfStillNeeded = onlyIfStillNeeded,
                    allowStartActivityFallback = allowStartActivityFallback,
                )
            }
            return
        }
        val home = LauncherHomeActivityHolder.instance
        val homeAlive = home != null && !home.isFinishing && !home.isDestroyed
        val homeAliveAndVisible = homeAlive &&
            (LauncherHomeActivityHolder.isStarted || LauncherHomeActivityHolder.isResumed)
        val hasVisibleVd = LauncherVirtualDisplayManager.hasVisibleDisplays()
        val activeDisplayId = if (hasVisibleVd) {
            LauncherVirtualDisplayManager.activeUnpausedFocusDisplayId(
                excludeDisplayId = pausedDisplayId,
            )
        } else {
            null
        }
        val foreign = if (homeAlive) findForeignAppTask(home) else null
        val isScreenOffShowing = LauncherScreenOffActivity.isShowing()
        val isAvmBlankShowing = LauncherAvmBlankActivity.isShowing()
        val isVehicleSettingsOpen = LauncherVehicleSettingsActivity.isOpen()
        val target = resolvePostVdPauseFocusTarget(
            hasVisibleVirtualDisplays = hasVisibleVd,
            hasActiveUnpausedVirtualDisplay = activeDisplayId != null,
            unfocusInVdModeEnabled = LauncherAppConfigStore.experimentalVirtualDisplayUnfocusIme(
                home ?: appCtx,
            ),
            isScreenOffShowing = isScreenOffShowing,
            isAvmBlankShowing = isAvmBlankShowing,
            hiddenForExternalApp = LauncherWindowState.hiddenForExternalApp,
            hasForeignAppOnDefaultDisplay = foreign != null,
            isHomeAliveAndVisible = homeAliveAndVisible,
            isOverlayOpen = isAnyLauncherOverlayOpen(),
            isImeVisible = LauncherNavAccessibilityService.isImeVisible(),
            isInteractiveSplitPickerVisible = LauncherVirtualDisplayManager.isInteractiveSplitPickerVisible(),
            isVehicleSettingsActivityOpen = isVehicleSettingsOpen,
        )
        val vdPauseIsTop = isVdPauseActivityTopTask(appCtx)
        when (target) {
            PostVdPauseFocusTarget.SCREEN_OFF_TASK -> {
                if (onlyIfStillNeeded && !vdPauseIsTop) return
                val taskId = LauncherScreenOffActivity.activeTaskId()
                if (taskId == null) {
                    DclLogRecorder.log(
                        "VD_FOCUS",
                        "releaseFocusAfterVdPause target=SCREEN_OFF_TASK skipped taskId=null pausedDisplayId=$pausedDisplayId source=$source",
                    )
                    return
                }
                moveTaskToFrontSafely(appCtx, taskId, target = "screen_off", source = source)
            }
            PostVdPauseFocusTarget.HOME_TASK -> {
                val targetHome = home
                if (targetHome == null) {
                    DclLogRecorder.log(
                        "VD_FOCUS",
                        "releaseFocusAfterVdPause target=HOME_TASK skipped home=null pausedDisplayId=$pausedDisplayId source=$source",
                    )
                    return
                }
                val hostFocused = targetHome.hasWindowFocus() ||
                    LauncherNewSettingsOverlayWindow.hasWindowFocus() ||
                    LauncherDialerOverlayWindow.hasWindowFocus() ||
                    LauncherDarkDialogOverlayWindow.hasWindowFocus()
                if (onlyIfStillNeeded && !vdPauseIsTop && hostFocused) {
                    return
                }
                syncHostWindowFocus(targetHome, reason = source)
                moveTaskToFrontSafely(targetHome, targetHome.taskId, target = "home", source = source)
                if (allowStartActivityFallback && vdPauseIsTop) {
                    bringHomeToFrontWithoutHomeCategory(targetHome, source = source)
                }
            }
            PostVdPauseFocusTarget.ACTIVE_VD -> {
                if (onlyIfStillNeeded && !vdPauseIsTop) return
                syncHostWindowFocus(home ?: appCtx, reason = source)
                LauncherVirtualDisplayManager.reFocusActiveDisplay(reason = source)
            }
            PostVdPauseFocusTarget.NONE -> {
                if (!onlyIfStillNeeded) {
                    val msg = "releaseFocusAfterVdPause target=NONE pausedDisplayId=$pausedDisplayId " +
                        "source=$source vdPauseTop=$vdPauseIsTop hasVisibleVd=$hasVisibleVd " +
                        "activeVd=$activeDisplayId homeVisible=$homeAliveAndVisible " +
                        "hiddenExt=${LauncherWindowState.hiddenForExternalApp} " +
                        "foreign=${foreign?.packageName} avm=$isAvmBlankShowing " +
                        "screenOff=$isScreenOffShowing vehSettings=$isVehicleSettingsOpen"
                    Log.d(TAG, msg)
                    DclLogRecorder.log("VD_FOCUS", msg)
                }
            }
        }
    }

    /**
     * Safety net called from [LauncherHomeActivity.onWindowFocusChanged] and [LauncherHomeActivity.onPause]:
     * if a delayed [LauncherVdPauseActivity] (e.g. deferred by Android 9 `stopAppSwitches()`) takes
     * the top task while no virtual display is visible, immediately reclaim focus for HOME and
     * verify with short follow-up retries.
     */
    fun reclaimFocusFromVdPauseIfNeeded(
        home: LauncherHomeActivity,
        reason: String,
    ) {
        if (home.isFinishing || home.isDestroyed) return
        if (!LauncherVdPauseController.hasAnyPausedDisplays()) return
        val topClass = getTopTaskActivityClassName(home)
        val shouldReclaim = shouldReclaimHomeFocusOnPauseOrFocusLoss(
            topTaskActivityClassName = topClass,
            hasVisibleVirtualDisplays = LauncherVirtualDisplayManager.hasVisibleDisplays(),
            hiddenForExternalApp = LauncherWindowState.hiddenForExternalApp,
            isAvmBlankShowing = LauncherAvmBlankActivity.isShowing(),
            isScreenOffShowing = LauncherScreenOffActivity.isShowing(),
            isVehicleSettingsActivityOpen = LauncherVehicleSettingsActivity.isOpen(),
        )
        if (!shouldReclaim) return

        val appCtx = home.applicationContext
        val pausedDisplayId = LauncherVdPauseController.pausedDisplayIds().firstOrNull()
            ?: Display.DEFAULT_DISPLAY
        DclLogRecorder.log(
            "VD_FOCUS",
            "reclaimFocusFromVdPause reason=$reason top=$topClass pausedDisplayId=$pausedDisplayId",
        )
        scheduleReclaimRetries(
            appCtx = appCtx,
            pausedDisplayId = pausedDisplayId,
            sourcePrefix = reason,
        )
    }

    private fun scheduleReclaimRetries(
        appCtx: Context,
        pausedDisplayId: Int,
        sourcePrefix: String,
    ) {
        for (runnable in pendingReclaimRunnables) {
            mainHandler.removeCallbacks(runnable)
        }
        pendingReclaimRunnables.clear()

        val immediate = Runnable {
            releaseFocusAfterVdPause(
                context = appCtx,
                pausedDisplayId = pausedDisplayId,
                source = sourcePrefix,
                onlyIfStillNeeded = false,
                allowStartActivityFallback = false,
            )
        }
        val firstRetry = Runnable {
            releaseFocusAfterVdPause(
                context = appCtx,
                pausedDisplayId = pausedDisplayId,
                source = "${sourcePrefix}_retry1",
                onlyIfStillNeeded = true,
                allowStartActivityFallback = false,
            )
        }
        val secondRetry = Runnable {
            releaseFocusAfterVdPause(
                context = appCtx,
                pausedDisplayId = pausedDisplayId,
                source = "${sourcePrefix}_retry2",
                onlyIfStillNeeded = true,
                allowStartActivityFallback = true,
            )
        }
        pendingReclaimRunnables.add(immediate)
        pendingReclaimRunnables.add(firstRetry)
        pendingReclaimRunnables.add(secondRetry)
        mainHandler.post(immediate)
        mainHandler.postDelayed(firstRetry, VD_PAUSE_RECLAIM_RETRY_FIRST_MS)
        mainHandler.postDelayed(secondRetry, VD_PAUSE_RECLAIM_RETRY_SECOND_MS)
    }

    private fun isVdPauseActivityTopTask(context: Context): Boolean =
        isVdPauseActivityComponent(getTopTaskActivityClassName(context))

    private fun getTopTaskActivityClassName(context: Context): String? =
        runCatching {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
                ?: return@runCatching null
            @Suppress("DEPRECATION")
            am.getRunningTasks(1)?.firstOrNull()?.topActivity?.className
        }.getOrNull()

    private fun moveTaskToFrontSafely(
        context: Context,
        taskId: Int,
        target: String,
        source: String,
    ) {
        runCatching {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            am.moveTaskToFront(taskId, 0)
            Log.i(TAG, "moveTaskToFront target=$target reason=$source task=$taskId")
            DclLogRecorder.log(
                "VD_FOCUS",
                "moveTaskToFront target=$target reason=$source task=$taskId",
            )
        }.onFailure { err ->
            Log.w(TAG, "moveTaskToFront failed target=$target reason=$source: ${err.message}")
            DclLogRecorder.log(
                "VD_FOCUS",
                "moveTaskToFront FAILED target=$target reason=$source task=$taskId err=${err.javaClass.simpleName}:${err.message}",
            )
        }
    }

    private fun bringHomeToFrontWithoutHomeCategory(
        home: LauncherHomeActivity,
        source: String,
    ) {
        runCatching {
            val appCtx = home.applicationContext
            val intent = Intent(appCtx, LauncherHomeActivity::class.java).apply {
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP,
                )
            }
            val opts = ActivityOptions.makeBasic()
                .setLaunchDisplayId(Display.DEFAULT_DISPLAY)
                .toBundle()
            appCtx.startActivity(intent, opts)
            Log.i(TAG, "bringHomeToFrontWithoutHomeCategory reason=$source task=${home.taskId}")
            DclLogRecorder.log(
                "VD_FOCUS",
                "bringHomeToFrontWithoutHomeCategory reason=$source task=${home.taskId}",
            )
        }.onFailure { err ->
            Log.w(TAG, "bringHomeToFrontWithoutHomeCategory failed reason=$source: ${err.message}")
            DclLogRecorder.log(
                "VD_FOCUS",
                "bringHomeToFrontWithoutHomeCategory FAILED reason=$source err=${err.javaClass.simpleName}:${err.message}",
            )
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
