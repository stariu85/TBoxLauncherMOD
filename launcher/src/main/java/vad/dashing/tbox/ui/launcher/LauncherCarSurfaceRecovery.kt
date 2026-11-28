package vad.dashing.tbox.ui.launcher

import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import vad.dashing.tbox.BuildConfig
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

    private fun logWarn(message: String) {
        runCatching { Log.w(TAG, message) }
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
            if (_coveredBy.value != packageName) {
                _coveredBy.value = packageName
                logWarn("3D surface covered by $packageName")
            }
            return
        }
        val previous = _coveredBy.value ?: return
        val isOwnPackage = packageName == ownPackage
        val isTransientSystem = packageName.lowercase() in transientSystemPackages
        if (isOwnPackage || (!isTransientSystem && !isAvmActive)) {
            _coveredBy.value = null
            if (!hiddenForExternalApp) {
                recover("window $packageName after $previous")
            } else {
                logWarn("3D surface cover cleared by $packageName (was=$previous, hiddenForExternalApp=true)")
            }
        }
    }

    fun onAvmClosed(hiddenForExternalApp: Boolean = LauncherWindowState.hiddenForExternalApp) {
        val previous = _coveredBy.value ?: return
        _coveredBy.value = null
        if (!hiddenForExternalApp) {
            recover("avm closed after $previous")
        } else {
            logWarn("3D surface cover cleared on avm close (was=$previous, hiddenForExternalApp=true)")
        }
    }

    fun onHomePaused() {
        awaitFirstFrame = true
    }

    fun onHomeResumed(hiddenForExternalApp: Boolean = LauncherWindowState.hiddenForExternalApp) {
        awaitFirstFrame = true
        if (hiddenForExternalApp) return
        val cover = _coveredBy.value ?: return
        _coveredBy.value = null
        recover("resume after $cover")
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
        val now = elapsedRealtimeProvider()
        if (lastRecoverAtMs != 0L && now - lastRecoverAtMs < MIN_RECOVER_INTERVAL_MS) return
        lastRecoverAtMs = now
        val next = _epoch.value + 1
        _epoch.value = next
        logWarn("requestRecovery SceneView epoch=$next reason=$reason")
    }

    fun onFramesStalled(
        neverStarted: Boolean = false,
        hiddenForExternalApp: Boolean = LauncherWindowState.hiddenForExternalApp,
    ) {
        if (_coveredBy.value != null || hiddenForExternalApp) return
        awaitFirstFrame = false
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
        logWarn("recover SceneView epoch=$next reason=$reason")
    }

    internal fun resetForTesting(clock: () -> Long = { SystemClock.elapsedRealtime() }) {
        elapsedRealtimeProvider = clock
        _coveredBy.value = null
        _epoch.value = 0
        awaitFirstFrame = false
        lastRecoverAtMs = 0L
    }
}
