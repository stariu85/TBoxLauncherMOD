package vad.dashing.tbox.ui.launcher

import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import vad.dashing.tbox.BuildConfig
import vad.dashing.tbox.DclLogRecorder
import vad.dashing.tbox.DiagFileLog
import vad.dashing.tbox.LauncherWindowState

/**
 * Remounts the home Filament [io.github.sceneview.SceneView] after a GPU-heavy
 * fullscreen app (360 AVM) steals the EGL surface. Without this the car either
 * stays invisible (`ModelNode` rebuilt with `isVisible=false` while Compose
 * still thinks it is ready) or the camera snaps back to the top-down default.
 */
internal object LauncherCarSurfaceRecovery {
    private const val TAG = "LauncherCar3D"
    private const val MIN_RECOVER_INTERVAL_MS = 2_500L
    internal const val AVM_CLOSE_TRAILING_WINDOW_GRACE_MS = 1_500L

    private val coveringPackages = setOf(
        "com.mengbo.avm",
        "com.mengbo.avmconfig",
    )

    private val transientSystemPackages = setOf(
        "com.android.systemui",
        "android",
    )

    internal var elapsedRealtimeProvider: () -> Long = { SystemClock.elapsedRealtime() }

    private val _epoch = MutableStateFlow(0)
    val epoch: StateFlow<Int> = _epoch.asStateFlow()

    private val _coveredBy = MutableStateFlow<String?>(null)
    val coveredByFlow: StateFlow<String?> = _coveredBy.asStateFlow()

    @Volatile
    private var awaitFirstFrame = false
    @Volatile
    private var lastRecoverAtMs = 0L
    @Volatile
    private var lastAvmClosedAtMs = 0L
    @Volatile
    private var pendingRecoverOnHomeResume = false

    private fun logWarn(message: String) {
        runCatching { Log.w(TAG, message) }
        runCatching { DiagFileLog.w(TAG, message) }
        runCatching { DclLogRecorder.log(TAG, message) }
    }

    fun isCoveringPackage(packageName: String): Boolean {
        val pkg = packageName.lowercase()
        if (pkg in coveringPackages) return true
        return pkg.contains(".avm") || pkg.endsWith("avm") ||
            pkg.contains("park") && pkg.contains("cam")
    }

    fun isCovered(): Boolean =
        _coveredBy.value != null || LauncherWindowState.hiddenForExternalApp

    fun onWindowPackage(
        packageName: String,
        isAvmActive: Boolean = LauncherAvmRepository.isAvmActive.value,
        ownPackage: String = BuildConfig.APPLICATION_ID,
        hiddenForExternalApp: Boolean = LauncherWindowState.hiddenForExternalApp,
    ) {
        if (packageName.isBlank()) return
        if (isCoveringPackage(packageName)) {
            val now = elapsedRealtimeProvider()
            if (!isAvmActive &&
                lastAvmClosedAtMs != 0L &&
                (now - lastAvmClosedAtMs) < AVM_CLOSE_TRAILING_WINDOW_GRACE_MS
            ) {
                logWarn("Ignoring trailing covering window $packageName after AVM close")
                return
            }
            pendingRecoverOnHomeResume = false
            if (_coveredBy.value != packageName) {
                _coveredBy.value = packageName
                logWarn("3D surface covered by $packageName")
            }
            return
        }
        val previous = _coveredBy.value
        val hadPendingRecover = pendingRecoverOnHomeResume
        if (previous == null && !hadPendingRecover) return
        val isOwnPackage = packageName == ownPackage
        val isTransientSystem = packageName.lowercase() in transientSystemPackages
        if (isOwnPackage || (!isTransientSystem && !isAvmActive)) {
            _coveredBy.value = null
            pendingRecoverOnHomeResume = false
            if (!hiddenForExternalApp) {
                recover("window $packageName after ${previous ?: "avm_close"}")
            } else {
                logWarn("3D surface cover cleared by $packageName (was=$previous, pending=$hadPendingRecover, hiddenForExternalApp=true)")
            }
        }
    }

    fun onAvmClosed(
        hiddenForExternalApp: Boolean = LauncherWindowState.hiddenForExternalApp,
        deferUntilHomeResume: Boolean = false,
        skipForcedEpochRecovery: Boolean = false,
    ) {
        lastAvmClosedAtMs = elapsedRealtimeProvider()
        val previous = _coveredBy.value
        _coveredBy.value = null
        if (skipForcedEpochRecovery) {
            pendingRecoverOnHomeResume = false
            logWarn("3D surface cover cleared on avm close without forced epoch recovery (was=$previous)")
            return
        }
        if (hiddenForExternalApp) {
            pendingRecoverOnHomeResume = false
            logWarn("3D surface cover cleared on avm close (was=$previous, hiddenForExternalApp=true)")
            return
        }
        if (deferUntilHomeResume) {
            pendingRecoverOnHomeResume = true
            logWarn("3D surface recovery deferred until home resume after avm close (was=$previous)")
            return
        }
        pendingRecoverOnHomeResume = false
        recover("avm closed (was=$previous)")
    }

    fun onHomePaused() {
        awaitFirstFrame = true
    }

    fun onHomeResumed(
        hiddenForExternalApp: Boolean = LauncherWindowState.hiddenForExternalApp,
        isAvmActive: Boolean = LauncherAvmRepository.isAvmActive.value,
    ) {
        awaitFirstFrame = true
        if (hiddenForExternalApp) return
        val cover = _coveredBy.value
        val hadPendingRecover = pendingRecoverOnHomeResume && !isAvmActive
        if (cover == null && !hadPendingRecover) return
        _coveredBy.value = null
        if (hadPendingRecover) {
            pendingRecoverOnHomeResume = false
        }
        recover("resume after ${cover ?: "avm_close"}")
    }

    fun onHomeWindowFocused(
        isAvmActive: Boolean = LauncherAvmRepository.isAvmActive.value,
        hiddenForExternalApp: Boolean = LauncherWindowState.hiddenForExternalApp,
    ) {
        if (hiddenForExternalApp || isAvmActive) return
        val cover = _coveredBy.value
        val hadPendingRecover = pendingRecoverOnHomeResume
        if (cover == null && !hadPendingRecover) return
        _coveredBy.value = null
        pendingRecoverOnHomeResume = false
        recover("home window focused after ${cover ?: "avm_close"}")
    }

    fun onFrameObserved() {
        awaitFirstFrame = false
    }

    fun requestRecovery(
        reason: String = "manual request",
        hiddenForExternalApp: Boolean = LauncherWindowState.hiddenForExternalApp,
    ) {
        if (_coveredBy.value != null || hiddenForExternalApp) return
        awaitFirstFrame = false
        _coveredBy.value = null
        pendingRecoverOnHomeResume = false
        val now = elapsedRealtimeProvider()
        if (lastRecoverAtMs != 0L && now - lastRecoverAtMs < MIN_RECOVER_INTERVAL_MS) return
        lastRecoverAtMs = now
        val next = _epoch.value + 1
        _epoch.value = next
        LauncherCarRenderTracker.onRecoveryTriggered(epoch = next, reason = reason)
        LauncherCar3DModelTrigger.resetStartupTopView()
        logWarn("requestRecovery SceneView epoch=$next reason=$reason")
    }

    fun onFramesStalled(
        neverStarted: Boolean = false,
        hiddenForExternalApp: Boolean = LauncherWindowState.hiddenForExternalApp,
    ) {
        if (_coveredBy.value != null || hiddenForExternalApp) return
        awaitFirstFrame = false
        pendingRecoverOnHomeResume = false
        recover(if (neverStarted) "frames never started" else "frames stalled")
    }

    private fun recover(reason: String) {
        if (_coveredBy.value != null) {
            logWarn("recover skipped (covered) reason=$reason")
            return
        }
        val now = elapsedRealtimeProvider()
        if (lastRecoverAtMs != 0L && now - lastRecoverAtMs < MIN_RECOVER_INTERVAL_MS) {
            logWarn("recover skipped (throttle) reason=$reason")
            return
        }
        lastRecoverAtMs = now
        val next = _epoch.value + 1
        _epoch.value = next
        LauncherCarRenderTracker.onRecoveryTriggered(epoch = next, reason = reason)
        LauncherCar3DModelTrigger.resetStartupTopView()
        logWarn("recover SceneView epoch=$next reason=$reason")
    }

    internal fun resetForTesting(clock: () -> Long = { SystemClock.elapsedRealtime() }) {
        elapsedRealtimeProvider = clock
        _coveredBy.value = null
        _epoch.value = 0
        awaitFirstFrame = false
        lastRecoverAtMs = 0L
        lastAvmClosedAtMs = 0L
        pendingRecoverOnHomeResume = false
        LauncherCarRenderTracker.resetForTesting(clock = clock)
        LauncherCar3DModelTrigger.resetStartupTopView()
    }
}
