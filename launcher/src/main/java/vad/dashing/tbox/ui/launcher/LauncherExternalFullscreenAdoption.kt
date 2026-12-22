package vad.dashing.tbox.ui.launcher

import android.content.Context
import android.content.pm.ApplicationInfo
import android.os.Process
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
import vad.dashing.dclwm.Protocol as DclwmProtocol
import vad.dashing.dclwm.WindowTask
import vad.dashing.rootsvc.client.RootSvcProtocol
import vad.dashing.tbox.DclLogRecorder
import vad.dashing.tbox.LauncherSafeMode

private const val DEFAULT_DISPLAY_ID = 0

internal data class ExternalFullscreenAdoptionLayout(
    val fullWidth: Boolean,
    val freeWindow: Boolean,
)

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
 * Watches for user applications that land fullscreen on the default display after a launch
 * that bypassed the launcher, and moves them into the virtual-display work area.
 *
 * Detection uses the accessibility window-state event only (no AppWidget click interception).
 * Eligible packages are non-system apps whose configured launcher mode is not FULLSCREEN.
 * A fullscreen app started by the launcher itself is also left alone even if its mode changed.
 */
internal object LauncherExternalFullscreenAdoption {
    private const val TAG = "ExternalFullscreenAdoption"
    private val CHECK_DELAYS_MS = longArrayOf(150L, 350L, 700L, 1_200L)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val pendingPackages = ConcurrentHashMap.newKeySet<String>()
    private val adoptionMutex = Mutex()

    /**
     * Called for every `TYPE_WINDOW_STATE_CHANGED` event by the accessibility service.
     * Runs all eligibility checks and the adoption off the main thread.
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
     * Catches fullscreen apps that were already open when the accessibility service connected
     * or reconnected: there may be no new window-state event for them.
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
            tasks.asSequence()
                .filter { task ->
                    task.displayId == DEFAULT_DISPLAY_ID &&
                        task.visible &&
                        task.mode.equals("fullscreen", ignoreCase = true)
                }
                .map { it.packageName }
                .distinct()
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

        for (delayMs in CHECK_DELAYS_MS) {
            delay(delayMs)
            val adopted = adoptionMutex.withLock {
                if (LauncherSafeMode.isActive ||
                    !LauncherVirtualDisplayManager.isVirtualDisplayModeEffective(appCtx) ||
                    LauncherAvmRepository.isAvmActive.value
                ) {
                    return@withLock false
                }
                val launchMode = LauncherAppConfigStore.appLaunchMode(appCtx, packageName)
                val tasks = readTasks(appCtx) ?: return@withLock false
                val target = resolveExternalFullscreenAdoptionTarget(
                    tasks = tasks,
                    packageName = packageName,
                    launchMode = launchMode,
                    isSystemApp = false,
                    launcherFullscreenActive = isLauncherFullscreenActive(packageName),
                ) ?: return@withLock false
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
            if (adopted) {
                Log.w(TAG, "external fullscreen adopted pkg=$packageName")
                DclLogRecorder.log("VD", "externalFullscreen adopted pkg=$packageName")
                return
            }
        }
    }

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

    private fun readTasks(appCtx: Context): List<WindowTask>? =
        runCatching { RootSvcWmBridge.listTasks(appCtx) }
            .onFailure { err -> Log.w(TAG, "task list failed: ${err.message}") }
            .getOrNull()
}
