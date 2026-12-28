package vad.dashing.tbox.ui.launcher

import android.content.Context
import android.content.pm.ApplicationInfo
import android.os.Process
import android.os.SystemClock
import android.util.Log
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import vad.dashing.dclwm.Protocol as DclwmProtocol
import vad.dashing.dclwm.WindowTask
import vad.dashing.rootsvc.client.RootSvcProtocol
import vad.dashing.tbox.DclLogRecorder
import vad.dashing.tbox.LauncherSafeMode

private const val DEFAULT_DISPLAY_ID = 0
internal const val HIDDEN_VD_PAUSE_ABSENT_GRACE_MS = 3_000L
internal const val MANUAL_CLOSE_ADOPTION_SUPPRESSION_MS = 5_000L

internal fun isPackageAdoptionSuppressed(
    suppressedUntilMs: Long?,
    nowMs: Long,
): Boolean = suppressedUntilMs != null && nowMs < suppressedUntilMs

internal data class ExternalFullscreenAdoptionLayout(
    val fullWidth: Boolean,
    val freeWindow: Boolean,
)

internal sealed interface ExternalAppRecoveryAction {
    data class AdoptFromDefaultDisplay(
        val layout: ExternalFullscreenAdoptionLayout,
    ) : ExternalAppRecoveryAction

    data class RevealHiddenVirtualDisplay(
        val displayId: Int,
    ) : ExternalAppRecoveryAction
}

internal fun resolveExternalFullscreenAdoptionLayout(
    launchMode: LauncherAppLaunchMode,
): ExternalFullscreenAdoptionLayout? = when (launchMode) {
    LauncherAppLaunchMode.EMBEDDED -> ExternalFullscreenAdoptionLayout(
        fullWidth = false,
        freeWindow = false,
    )
    LauncherAppLaunchMode.FULL_WIDTH -> ExternalFullscreenAdoptionLayout(
        fullWidth = true,
        freeWindow = false,
    )
    LauncherAppLaunchMode.FREE_WINDOW -> ExternalFullscreenAdoptionLayout(
        fullWidth = false,
        freeWindow = true,
    )
    LauncherAppLaunchMode.FULLSCREEN -> null
}

internal fun isExternalFullscreenTaskOnDefaultDisplay(
    task: WindowTask,
    packageName: String,
): Boolean = task.packageName == packageName &&
    task.displayId == DEFAULT_DISPLAY_ID &&
    task.visible &&
    task.mode.equals("fullscreen", ignoreCase = true)

internal fun isVdPauseActivityTask(
    task: WindowTask,
    ownPackage: String,
    pauseActivitySimpleName: String = LauncherVdPauseActivity::class.java.simpleName,
): Boolean {
    if (task.packageName != ownPackage) return false
    val activity = task.activity ?: return false
    val simpleName = activity.substringAfterLast('/').substringAfterLast('.')
    return simpleName == pauseActivitySimpleName
}

internal fun isHiddenVirtualDisplayTaskAwake(
    tasks: List<WindowTask>,
    packageName: String,
    hiddenDisplayId: Int,
    ownPackage: String,
    nowMs: Long,
    hiddenAtMs: Long,
    pauseAbsentGraceMs: Long = HIDDEN_VD_PAUSE_ABSENT_GRACE_MS,
): Boolean {
    if (hiddenDisplayId <= DEFAULT_DISPLAY_ID) return false
    val displayTasks = tasks.filter { it.displayId == hiddenDisplayId }
    val appTaskIndex = displayTasks.indexOfFirst {
        it.packageName == packageName && it.visible
    }
    if (appTaskIndex < 0) return false
    val pauseTaskIndex = displayTasks.indexOfFirst {
        isVdPauseActivityTask(it, ownPackage)
    }
    if (pauseTaskIndex >= 0) {
        val pauseTask = displayTasks[pauseTaskIndex]
        return !pauseTask.visible || appTaskIndex < pauseTaskIndex
    }
    return hiddenAtMs > 0L && (nowMs - hiddenAtMs) >= pauseAbsentGraceMs
}

internal fun resolveExternalFullscreenAdoptionTarget(
    tasks: List<WindowTask>,
    packageName: String,
    launchMode: LauncherAppLaunchMode,
    isSystemApp: Boolean,
    launcherFullscreenActive: Boolean,
): ExternalFullscreenAdoptionLayout? {
    if (isSystemApp || launcherFullscreenActive) return null
    val layout = resolveExternalFullscreenAdoptionLayout(launchMode) ?: return null
    if (tasks.none { isExternalFullscreenTaskOnDefaultDisplay(it, packageName) }) return null
    return layout
}

internal fun resolveExternalAppRecoveryAction(
    tasks: List<WindowTask>,
    packageName: String,
    launchMode: LauncherAppLaunchMode,
    isSystemApp: Boolean,
    launcherFullscreenActive: Boolean,
    hiddenDisplayId: Int?,
    hiddenAtMs: Long,
    ownPackage: String,
    nowMs: Long,
    pauseAbsentGraceMs: Long = HIDDEN_VD_PAUSE_ABSENT_GRACE_MS,
    suppressed: Boolean = false,
): ExternalAppRecoveryAction? {
    if (isSystemApp || launcherFullscreenActive || suppressed) return null
    val layout = resolveExternalFullscreenAdoptionLayout(launchMode) ?: return null
    if (tasks.any { isExternalFullscreenTaskOnDefaultDisplay(it, packageName) }) {
        return ExternalAppRecoveryAction.AdoptFromDefaultDisplay(layout)
    }
    if (hiddenDisplayId != null &&
        isHiddenVirtualDisplayTaskAwake(
            tasks = tasks,
            packageName = packageName,
            hiddenDisplayId = hiddenDisplayId,
            ownPackage = ownPackage,
            nowMs = nowMs,
            hiddenAtMs = hiddenAtMs,
            pauseAbsentGraceMs = pauseAbsentGraceMs,
        )
    ) {
        return ExternalAppRecoveryAction.RevealHiddenVirtualDisplay(hiddenDisplayId)
    }
    return null
}

internal fun isSystemApplicationForFullscreenAdoption(
    flags: Int,
    uid: Int,
    ownUid: Int,
): Boolean =
    uid < Process.FIRST_APPLICATION_UID ||
        uid == ownUid ||
        (flags and ApplicationInfo.FLAG_SYSTEM) != 0 ||
        (flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0

/**
 * Watches for user applications that land fullscreen on the default display OR wake up on a
 * hidden virtual display after a launch that bypassed the launcher (for example from a
 * third-party AppWidget or notification), and brings them into the virtual-display work area.
 *
 * Detection uses the accessibility window-state event (plus the VD task-monitor safety net),
 * with no AppWidget click interception. Eligible packages are non-system apps whose configured
 * launcher mode is not FULLSCREEN. A fullscreen app started by the launcher itself is also left
 * alone even if its mode changed.
 */
internal object LauncherExternalFullscreenAdoption {
    private const val TAG = "ExternalFullscreenAdoption"
    private val CHECK_DELAYS_MS = longArrayOf(150L, 350L, 700L, 1_200L)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val pendingPackages = ConcurrentHashMap.newKeySet<String>()
    private val suppressedPackagesUntilMs = ConcurrentHashMap<String, Long>()
    private val adoptionMutex = Mutex()

    /**
     * Suppresses automatic fullscreen adoption for [packageName] for [durationMs] while the
     * launcher itself is closing that package's virtual display (program-window or free-window).
     * Prevents a task that Android temporarily relocates to display 0 during VD teardown from
     * being re-adopted into an empty EMBEDDED VD.
     */
    fun suppressPackage(
        packageName: String,
        durationMs: Long = MANUAL_CLOSE_ADOPTION_SUPPRESSION_MS,
        reason: String = "manual_close",
    ) {
        if (packageName.isBlank() || durationMs <= 0L) return
        val untilMs = SystemClock.elapsedRealtime() + durationMs
        suppressedPackagesUntilMs.merge(packageName, untilMs) { existing, proposed ->
            maxOf(existing, proposed)
        }
        Log.w(TAG, "suppress external adoption pkg=$packageName durationMs=$durationMs reason=$reason")
        DclLogRecorder.log(
            "VD",
            "externalAdoption suppress pkg=$packageName durationMs=$durationMs reason=$reason",
        )
    }

    /** Clears close-suppression when the user explicitly relaunches [packageName]. */
    fun clearSuppression(packageName: String) {
        if (packageName.isBlank()) return
        suppressedPackagesUntilMs.remove(packageName)
    }

    internal fun isPackageSuppressed(
        packageName: String,
        nowMs: Long = SystemClock.elapsedRealtime(),
    ): Boolean {
        if (packageName.isBlank()) return false
        val untilMs = suppressedPackagesUntilMs[packageName] ?: return false
        if (isPackageAdoptionSuppressed(untilMs, nowMs)) return true
        suppressedPackagesUntilMs.remove(packageName, untilMs)
        return false
    }

    /**
     * Called for every `TYPE_WINDOW_STATE_CHANGED` event by the accessibility service, and as a
     * fallback by the VD task monitor when a hidden virtual display wakes up.
     * Runs all eligibility checks and the adoption/reveal off the main thread.
     */
    fun onWindowStateChanged(context: Context, packageName: String) {
        if (packageName.isBlank()) return
        if (!pendingPackages.add(packageName)) return
        val appCtx = context.applicationContext
        scope.launch {
            try {
                checkAndAdoptPackage(appCtx, packageName)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (err: Throwable) {
                Log.w(TAG, "external fullscreen check failed pkg=$packageName: ${err.message}", err)
            } finally {
                pendingPackages.remove(packageName)
            }
        }
    }

    /**
     * Catches fullscreen apps on display 0 or awake apps on hidden VDs that were already open
     * when the accessibility service connected or reconnected.
     */
    fun onAccessibilityServiceConnected(context: Context) {
        val appCtx = context.applicationContext
        scope.launch {
            if (LauncherSafeMode.isActive ||
                !LauncherVirtualDisplayManager.isVirtualDisplayModeEffective(appCtx)
            ) {
                return@launch
            }
            val tasks = readTasks(appCtx) ?: return@launch
            val candidates = LinkedHashSet<String>()
            tasks.asSequence()
                .filter { task ->
                    task.displayId == DEFAULT_DISPLAY_ID &&
                        task.visible &&
                        task.mode.equals("fullscreen", ignoreCase = true)
                }
                .mapTo(candidates) { it.packageName }

            val nowMs = SystemClock.elapsedRealtime()
            val ownPackage = appCtx.packageName
            LauncherVirtualDisplayManager.hiddenDisplayPackagesSnapshot().forEach { (pkg, hidden) ->
                if (!isDisplayPausedForSystemCover(hidden.displayId) &&
                    isHiddenVirtualDisplayTaskAwake(
                        tasks = tasks,
                        packageName = pkg,
                        hiddenDisplayId = hidden.displayId,
                        ownPackage = ownPackage,
                        nowMs = nowMs,
                        hiddenAtMs = hidden.hiddenAtMs,
                    )
                ) {
                    candidates += pkg
                }
            }

            candidates
                .filterNot { isPackageSuppressed(it) }
                .forEach { onWindowStateChanged(appCtx, it) }
        }
    }

    private suspend fun checkAndAdoptPackage(appCtx: Context, packageName: String) {
        if (LauncherSafeMode.isActive) return
        if (!LauncherVirtualDisplayManager.isVirtualDisplayModeEffective(appCtx)) return
        if (isProtectedSystemPackage(appCtx, packageName)) return
        if (resolveExternalFullscreenAdoptionLayout(
                LauncherAppConfigStore.appLaunchMode(appCtx, packageName),
            ) == null
        ) {
            return
        }
        if (isLauncherFullscreenActive(packageName)) return
        if (handleSuppressedPackageIfNeeded(appCtx, packageName, stage = "pre_check")) return

        val ownPackage = appCtx.packageName
        for (delayMs in CHECK_DELAYS_MS) {
            delay(delayMs)
            val suppressedDuringWait = adoptionMutex.withLock {
                handleSuppressedPackageIfNeeded(appCtx, packageName, stage = "delay_$delayMs")
            }
            if (suppressedDuringWait) return
            val action = adoptionMutex.withLock {
                if (LauncherSafeMode.isActive ||
                    !LauncherVirtualDisplayManager.isVirtualDisplayModeEffective(appCtx) ||
                    LauncherAvmRepository.isAvmActive.value ||
                    LauncherScreenOffActivity.isShowing()
                ) {
                    return@withLock null
                }
                val launchMode = LauncherAppConfigStore.appLaunchMode(appCtx, packageName)
                val tasks = readTasks(appCtx) ?: return@withLock null
                val hiddenCandidate = LauncherVirtualDisplayManager
                    .hiddenDisplayCandidateForPackage(packageName)
                    ?.takeUnless { isDisplayPausedForSystemCover(it.displayId) }
                val resolved = resolveExternalAppRecoveryAction(
                    tasks = tasks,
                    packageName = packageName,
                    launchMode = launchMode,
                    isSystemApp = false,
                    launcherFullscreenActive = isLauncherFullscreenActive(packageName),
                    hiddenDisplayId = hiddenCandidate?.displayId,
                    hiddenAtMs = hiddenCandidate?.hiddenAtMs ?: 0L,
                    ownPackage = ownPackage,
                    nowMs = SystemClock.elapsedRealtime(),
                    suppressed = isPackageSuppressed(packageName),
                ) ?: return@withLock null

                val handled = when (resolved) {
                    is ExternalAppRecoveryAction.AdoptFromDefaultDisplay -> {
                        val target = resolved.layout
                        Log.w(
                            TAG,
                            "adopting external fullscreen pkg=$packageName " +
                                "mode=$launchMode fullWidth=${target.fullWidth} freeWindow=${target.freeWindow}",
                        )
                        LauncherVirtualDisplayManager.adoptPackageFromDefaultDisplay(
                            context = appCtx,
                            packageName = packageName,
                            fullWidth = target.fullWidth,
                            freeWindow = target.freeWindow,
                        )
                    }
                    is ExternalAppRecoveryAction.RevealHiddenVirtualDisplay -> {
                        Log.w(
                            TAG,
                            "revealing awake hidden VD pkg=$packageName " +
                                "displayId=${resolved.displayId} mode=$launchMode",
                        )
                        withContext(Dispatchers.Main) {
                            LauncherVirtualDisplayManager.revealHiddenDisplayForPackage(
                                context = appCtx,
                                packageName = packageName,
                            )
                        }
                    }
                }
                if (handled) resolved else null
            }
            if (action != null) {
                when (action) {
                    is ExternalAppRecoveryAction.AdoptFromDefaultDisplay -> {
                        Log.w(TAG, "external fullscreen adopted pkg=$packageName")
                        DclLogRecorder.log("VD", "externalFullscreen adopted pkg=$packageName")
                    }
                    is ExternalAppRecoveryAction.RevealHiddenVirtualDisplay -> {
                        Log.w(
                            TAG,
                            "external hidden VD revealed pkg=$packageName displayId=${action.displayId}",
                        )
                        DclLogRecorder.log(
                            "VD",
                            "externalHiddenVd revealed pkg=$packageName displayId=${action.displayId}",
                        )
                    }
                }
                return
            }
        }
    }

    private fun isDisplayPausedForSystemCover(displayId: Int): Boolean =
        LauncherVdPauseController.isPausedForReason(displayId, VdPauseReason.AVM) ||
            LauncherVdPauseController.isPausedForReason(displayId, VdPauseReason.SCREEN_OFF)

    private fun isLauncherFullscreenActive(packageName: String): Boolean =
        LauncherActiveAppTracker.activeAppPackage() == packageName &&
            LauncherActiveAppTracker.launchMode() == LauncherAppLaunchMode.FULLSCREEN

    private fun isProtectedSystemPackage(appCtx: Context, packageName: String): Boolean {
        if (packageName == appCtx.packageName) return true
        if (packageName == DclwmProtocol.LAUNCHER_PACKAGE) return true
        if (packageName == RootSvcProtocol.PACKAGE) return true
        if (packageName == "android" || packageName.startsWith("com.android.system")) return true
        if (packageName in SYSTEM_PROTECTED_PACKAGES) return true
        val appInfo = runCatching {
            appCtx.packageManager.getApplicationInfo(packageName, 0)
        }.getOrNull() ?: return true
        return isSystemApplicationForFullscreenAdoption(
            flags = appInfo.flags,
            uid = appInfo.uid,
            ownUid = Process.myUid(),
        )
    }

    private fun handleSuppressedPackageIfNeeded(
        appCtx: Context,
        packageName: String,
        stage: String,
    ): Boolean {
        if (!isPackageSuppressed(packageName)) return false
        val escapedTasks = readTasks(appCtx)
            ?.filter { isExternalFullscreenTaskOnDefaultDisplay(it, packageName) }
            .orEmpty()
        if (escapedTasks.isNotEmpty()) {
            val dismissedSummary = escapedTasks.joinToString(",") { task ->
                val res = runCatching { RootSvcWmBridge.dismissTask(appCtx, task.id) }.getOrNull()
                "${task.id}:${res?.ok == true}"
            }
            Log.w(
                TAG,
                "suppressed external adoption dismissed escaped display-0 task(s) " +
                    "pkg=$packageName stage=$stage tasks=[$dismissedSummary]",
            )
            DclLogRecorder.log(
                "VD",
                "externalAdoption suppressed_dismiss pkg=$packageName stage=$stage tasks=[$dismissedSummary]",
            )
        } else {
            Log.w(TAG, "suppressed external adoption pkg=$packageName stage=$stage")
            DclLogRecorder.log("VD", "externalAdoption suppressed pkg=$packageName stage=$stage")
        }
        return true
    }

    private fun readTasks(appCtx: Context): List<WindowTask>? =
        runCatching { RootSvcWmBridge.listTasks(appCtx) }
            .onFailure { err -> Log.w(TAG, "task list failed: ${err.message}") }
            .getOrNull()
}
