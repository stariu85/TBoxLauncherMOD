package vad.dashing.tbox.ui.launcher

import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import vad.dashing.tbox.DiagFileLog
import vad.dashing.tbox.LauncherHomeActivityHolder
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Tracks 360 Camera (AVM) state via `Settings.Global.avm_state`.
 *
 * Values considered OFF: "0", "false", "off", "hide", "hidden", "avm_state_hide", null, empty.
 * Any other non-empty value means 360 Camera is ACTIVE.
 * When ACTIVE:
 * - In Virtual Display mode, on-screen virtual displays are covered by [LauncherVdPauseActivity]
 *   (off-screen virtual displays are already paused when hidden) without tearing down VD state,
 *   and [LauncherAvmBlankActivity] covers [LauncherHomeActivity] so Android naturally transitions
 *   the launcher into `onStop()`.
 * - Freeform windows keep the existing snapshot, blank activity, and camera-action behavior.
 */
object LauncherAvmRepository {
    private const val TAG = "LauncherAvm"
    private const val AVM_STATE_SETTING = "avm_state"
    private const val AVM_BLANK_AFTER_VD_PAUSE_DELAY_MS = 60L

    private val mainHandler = Handler(Looper.getMainLooper())
    private var pendingBlankShowRunnable: Runnable? = null

    private val OFF_VALUES = setOf(
        "0",
        "false",
        "off",
        "hide",
        "hidden",
        "avm_state_hide",
    )

    private val _isAvmActive = MutableStateFlow(false)
    val isAvmActive: StateFlow<Boolean> = _isAvmActive.asStateFlow()

    private val observerRegistered = AtomicBoolean(false)
    private val observerLock = Any()
    private val observationTracker = AvmObservationStateTracker()

    @Volatile
    private var targetBeforeAvm: LaunchedTarget? = null

    private var virtualDisplayAvmSession = false

    fun parseAvmActive(raw: String?): Boolean {
        if (raw.isNullOrBlank()) return false
        val clean = raw.trim().lowercase()
        return clean !in OFF_VALUES
    }

    private fun captureTargetBeforeAvm(context: Context): LaunchedTarget? {
        if (LauncherVirtualDisplayManager.hasVisibleDisplays()) {
            val vdState = LauncherVirtualDisplayManager.uiState.value
            val primaryPkg = vdState.primaryPackage
            val secondaryPkg = vdState.secondaryPackage
            if (isCameraPackage(primaryPkg) ||
                isCameraPackage(secondaryPkg) ||
                vdState.additionalFreeWindows.any { isCameraPackage(it.packageName) }
            ) {
                return null
            }
            if (vdState.isSecondaryVisible && !primaryPkg.isNullOrBlank() && !secondaryPkg.isNullOrBlank()) {
                return LaunchedTarget.SplitPreset(
                    leftPackage = primaryPkg,
                    rightPackage = secondaryPkg,
                    leftRatio = vdState.splitLeftRatio,
                )
            }
            if (!primaryPkg.isNullOrBlank()) {
                return LaunchedTarget.SingleApp(primaryPkg)
            }
        }

        val foreign = findForeignAppTask(context)
        val trackedPackages = FreeformLaunchRegistry.snapshot()
        val hasActiveApp = LauncherActiveAppTracker.hasActiveApp()
        val isHomeActive = LauncherHomeActivityHolder.isResumed && foreign == null && trackedPackages.isEmpty()

        val activePkgIsCamera = isCameraPackage(foreign?.packageName) ||
            isCameraPackage(LauncherHistoryTracker.lastActivePackage()) ||
            trackedPackages.any { isCameraPackage(it) }

        if (!hasActiveApp || isHomeActive || (foreign == null && trackedPackages.isEmpty()) || activePkgIsCamera) {
            return null
        }

        val history = LauncherHistoryTracker.getHistory(context)
        val lastTarget = history.lastOrNull { !isCameraTarget(it) }

        return when {
            trackedPackages.size >= 2 -> {
                if (lastTarget is LaunchedTarget.SplitPreset) {
                    lastTarget
                } else {
                    val sorted = trackedPackages.toList().sortedBy {
                        FreeformLaunchRegistry.lastBounds(it)?.left ?: 0
                    }
                    LaunchedTarget.SplitPreset(
                        leftPackage = sorted[0],
                        rightPackage = sorted[1],
                    )
                }
            }
            trackedPackages.size == 1 -> {
                val singlePkg = trackedPackages.first()
                if (lastTarget is LaunchedTarget.SingleApp && lastTarget.packageName == singlePkg) {
                    lastTarget
                } else {
                    LaunchedTarget.SingleApp(singlePkg)
                }
            }
            foreign != null -> LaunchedTarget.SingleApp(foreign.packageName, foreign.topActivityClass)
            lastTarget is LaunchedTarget.SingleApp -> lastTarget
            else -> null
        }
    }

    fun startObserving(context: Context) {
        if (observerRegistered.get()) return
        val appCtx = context.applicationContext
        val resolver = appCtx.contentResolver

        fun readAvmRawAndActive(): Pair<String?, Boolean> {
            val raw = runCatching {
                Settings.Global.getString(resolver, AVM_STATE_SETTING)
            }.getOrNull()
            return raw to parseAvmActive(raw)
        }

        fun update(isInitial: Boolean = false) {
            val (raw, active) = readAvmRawAndActive()
            val action = synchronized(observerLock) {
                val nextAction = if (isInitial) {
                    observationTracker.syncInitialIfNeeded(active)
                } else {
                    observationTracker.onObservedStateChange(active)
                }
                if (nextAction != AvmObservationStateTracker.TransitionAction.NONE) {
                    _isAvmActive.value = active
                }
                nextAction
            }
            if (action == AvmObservationStateTracker.TransitionAction.NONE) return

            DiagFileLog.i(TAG, "avm_state changed raw='$raw' active=$active isInitial=$isInitial")

            if (action == AvmObservationStateTracker.TransitionAction.INITIAL_SYNC_ONLY) {
                // On initial cold startup check, record baseline state without triggering actions
                return
            }

            if (action == AvmObservationStateTracker.TransitionAction.TURNED_ON) {
                cancelPendingSplitRightLaunch()
                pendingBlankShowRunnable?.let { mainHandler.removeCallbacks(it) }
                pendingBlankShowRunnable = null
                val cameraAction = LauncherAppConfigStore.avmCameraAction(appCtx)
                val isOverlayFullscreenHome = LauncherAppConfigStore.experimentalHomeWindowingMode(appCtx)
                val virtualDisplayMode = LauncherVirtualDisplayManager.isVirtualDisplayModeEffective(appCtx) ||
                    LauncherVirtualDisplayManager.hasVisibleDisplays()
                virtualDisplayAvmSession = virtualDisplayMode
                vad.dashing.tbox.DclLogRecorder.log("AVM", "avm_state changed raw='$raw' active=$active cameraAction=$cameraAction overlayFullscreen=$isOverlayFullscreenHome virtualDisplayMode=$virtualDisplayMode")

                if (virtualDisplayMode) {
                    targetBeforeAvm = null
                    val pausedVisibleCount = LauncherVirtualDisplayManager.pauseVisibleForAvm(appCtx)
                    if (LauncherScreenOffActivity.isShowing()) {
                        LauncherScreenOffActivity.hide(appCtx)
                    }
                    Log.w(
                        TAG,
                        "AVM turned ON: VirtualDisplay mode -> pausedVisibleVd=$pausedVisibleCount + showing blank activity on display 0",
                    )
                    vad.dashing.tbox.DclLogRecorder.log(
                        "AVM",
                        "AVM turned ON: VD pauseVisible=$pausedVisibleCount + LauncherAvmBlankActivity",
                    )
                    if (pausedVisibleCount > 0) {
                        val showBlank = Runnable {
                            pendingBlankShowRunnable = null
                            if (_isAvmActive.value) {
                                LauncherAvmBlankActivity.show(appCtx)
                            }
                        }
                        pendingBlankShowRunnable = showBlank
                        mainHandler.postDelayed(showBlank, AVM_BLANK_AFTER_VD_PAUSE_DELAY_MS)
                    } else {
                        LauncherAvmBlankActivity.show(appCtx)
                    }
                } else {
                    if (LauncherScreenOffActivity.isShowing()) {
                        LauncherScreenOffActivity.hide(appCtx)
                    }
                    when (cameraAction) {
                        AVM_CAMERA_ACTION_DO_NOTHING -> {
                            Log.w(TAG, "AVM turned ON: cameraAction=DO_NOTHING -> leaving active apps untouched")
                            targetBeforeAvm = null
                        }
                        AVM_CAMERA_ACTION_CLOSE_APPS -> {
                            targetBeforeAvm = captureTargetBeforeAvm(appCtx)
                            Log.w(TAG, "AVM turned ON: cameraAction=CLOSE_APPS -> targetBeforeAvm=$targetBeforeAvm, capturing snapshot & blank activity between app and cameras")
                            LauncherHomeSnapshotHolder.captureSnapshot(LauncherHomeActivityHolder.instance) {
                                if (!_isAvmActive.value) return@captureSnapshot
                                LauncherAvmBlankActivity.show(appCtx)
                                dismissForeignFreeformTasks(appCtx)
                                goLauncherHome(appCtx, source = "AVM:camera_on")
                            }
                        }
                        else -> { // AVM_CAMERA_ACTION_MINIMIZE_APPS
                            targetBeforeAvm = null
                            Log.w(TAG, "AVM turned ON: cameraAction=MINIMIZE_APPS -> showing blank activity with desktop snapshot over active apps")
                            LauncherHomeSnapshotHolder.captureSnapshot(LauncherHomeActivityHolder.instance) {
                                if (!_isAvmActive.value) return@captureSnapshot
                                LauncherAvmBlankActivity.show(appCtx)
                            }
                        }
                    }
                }
            } else {
                pendingBlankShowRunnable?.let { mainHandler.removeCallbacks(it) }
                pendingBlankShowRunnable = null
                val wasVirtualDisplaySession = virtualDisplayAvmSession
                virtualDisplayAvmSession = false
                if (wasVirtualDisplaySession) {
                    // First close pause activities on visible virtual displays so apps resume underneath
                    LauncherVirtualDisplayManager.resumeVisibleAfterAvm()
                }
                val hadBlankActivity = LauncherAvmBlankActivity.isShowing()
                if (hadBlankActivity) {
                    LauncherAvmBlankActivity.hide()
                }
                LauncherHomeSnapshotHolder.onAvmClosed()
                if (wasVirtualDisplaySession) {
                    // Do not force 3D model teardown/epoch++ on TextureView after clean onStop -> onStart;
                    // the built-in frame stall watchdog still recovers if anything stalls.
                    LauncherCarSurfaceRecovery.onAvmClosed(skipForcedEpochRecovery = true)
                    Log.w(TAG, "AVM turned OFF: VirtualDisplay mode -> resumed visible VD & hid blank activity")
                    vad.dashing.tbox.DclLogRecorder.log("AVM", "AVM turned OFF: VD resumed & blank activity hidden")
                } else {
                    LauncherCarSurfaceRecovery.onAvmClosed(
                        deferUntilHomeResume = hadBlankActivity && !LauncherHomeActivityHolder.isResumed,
                    )
                    val cameraAction = LauncherAppConfigStore.avmCameraAction(appCtx)
                    val restoreTarget = targetBeforeAvm
                    targetBeforeAvm = null
                    if (cameraAction == AVM_CAMERA_ACTION_CLOSE_APPS && restoreTarget != null) {
                        Log.w(TAG, "AVM turned OFF: cameraAction=CLOSE_APPS -> restoring targetBeforeAvm=$restoreTarget")
                        vad.dashing.tbox.DclLogRecorder.log("AVM", "AVM turned OFF: restoring targetBeforeAvm=$restoreTarget")
                        launchTarget(appCtx, restoreTarget)
                    } else {
                        Log.w(TAG, "AVM turned OFF: cameraAction=$cameraAction -> staying as is (blank activity hidden)")
                    }
                }
            }
        }

        synchronized(observerLock) {
            if (observerRegistered.get()) return
            update(isInitial = true)
            val registered = runCatching {
                val uri = Settings.Global.getUriFor(AVM_STATE_SETTING)
                resolver.registerContentObserver(
                    uri,
                    false,
                    object : ContentObserver(mainHandler) {
                        override fun onChange(selfChange: Boolean) {
                            update(isInitial = false)
                        }
                    },
                )
            }.isSuccess
            if (registered) {
                observationTracker.markObserverRegistered()
                observerRegistered.set(true)
            }
        }
    }
}

/**
 * Tracks cold-start baseline sync vs live `avm_state` transitions so repeated [LauncherAvmRepository.startObserving]
 * calls can never swallow a real `false -> true` transition as `isInitial` before `ContentObserver.onChange` runs.
 */
internal class AvmObservationStateTracker {
    enum class TransitionAction {
        NONE,
        INITIAL_SYNC_ONLY,
        TURNED_ON,
        TURNED_OFF,
    }

    var observerRegistered: Boolean = false
        private set

    var initialStateSynced: Boolean = false
        private set

    var isAvmActive: Boolean = false
        private set

    fun markObserverRegistered() {
        observerRegistered = true
    }

    fun syncInitialIfNeeded(active: Boolean): TransitionAction {
        if (observerRegistered || initialStateSynced) return TransitionAction.NONE
        initialStateSynced = true
        if (isAvmActive == active) return TransitionAction.NONE
        isAvmActive = active
        return TransitionAction.INITIAL_SYNC_ONLY
    }

    fun onObservedStateChange(active: Boolean): TransitionAction {
        initialStateSynced = true
        if (isAvmActive == active) return TransitionAction.NONE
        isAvmActive = active
        return if (active) TransitionAction.TURNED_ON else TransitionAction.TURNED_OFF
    }
}
