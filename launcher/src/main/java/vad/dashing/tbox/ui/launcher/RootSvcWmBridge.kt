package vad.dashing.tbox.ui.launcher

import android.content.Context
import android.content.pm.ApplicationInfo
import android.graphics.Rect
import android.os.Process
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONObject
import vad.dashing.dclwm.Client as DclwmClient
import vad.dashing.dclwm.Protocol as DclwmProtocol
import vad.dashing.dclwm.WindowTask as DclwmWindowTask
import vad.dashing.rootsvc.client.FallbackContract
import vad.dashing.rootsvc.client.RootSvcClient
import vad.dashing.rootsvc.client.RootSvcProtocol
import vad.dashing.tbox.BuildConfig
import vad.dashing.tbox.DclLogRecorder

private const val TAG = "RootSvcWmBridge"
private const val CAPS_UP_TTL_MS = 15_000L
private const val CAPS_DOWN_TTL_MS = 5_000L
private const val LONG_WM_TIMEOUT_MS = 12_000L

internal data class RootSvcWmResult(
    val ok: Boolean,
    val backend: String,
    val detail: String? = null,
)

internal object RootSvcWmBridge {
    private val capsLock = Any()
    private val bgScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var cachedCaps: Set<String> = emptySet()

    @Volatile
    private var cachedCapsAtMs: Long = 0L

    @Volatile
    private var cachedCapsHealthy: Boolean = false

    fun isEnabled(context: Context): Boolean =
        LauncherAppConfigStore.experimentalAppManagementViaRootService(context) ||
            RootSvcDclwmBridge.isCompatibleCached()

    fun invalidateCaps() {
        synchronized(capsLock) {
            cachedCaps = emptySet()
            cachedCapsAtMs = 0L
            cachedCapsHealthy = false
        }
    }

    fun hasCapability(context: Context, cap: String): Boolean {
        if (!isEnabled(context)) return false
        val now = SystemClock.elapsedRealtime()
        synchronized(capsLock) {
            val ttl = if (cachedCapsHealthy) CAPS_UP_TTL_MS else CAPS_DOWN_TTL_MS
            if (cachedCapsAtMs > 0L && now - cachedCapsAtMs < ttl) {
                return cap in cachedCaps
            }
        }
        val probe = RootSvcDclwmBridge.probe(context, waitForBoot = false)
        synchronized(capsLock) {
            cachedCaps = probe.caps
            cachedCapsAtMs = SystemClock.elapsedRealtime()
            cachedCapsHealthy = probe.caps.isNotEmpty()
            return cap in cachedCaps
        }
    }

    internal fun <T> callLegacyDclwmWithEnsure(
        context: Context,
        operation: String,
        block: (DclwmClient) -> T,
    ): T {
        val client = DclwmClient()
        return try {
            block(client)
        } catch (firstError: Throwable) {
            Log.w(TAG, "legacy dclwm $operation failed: ${firstError.message}, ensuring dclwm and retrying")
            val usingRootSvc = try {
                ensureDclwmStartedWithCooldown(context, waitForBoot = false)
            } catch (ensureError: Throwable) {
                Log.w(TAG, "ensureDclwmStartedWithCooldown failed for $operation: ${ensureError.message}")
                throw firstError
            }
            if (usingRootSvc) {
                Log.w(TAG, "rootsvc became compatible during $operation fallback; skipping legacy dclwm retry")
                throw firstError
            }
            block(client)
        }
    }

    fun listTasks(context: Context): List<DclwmWindowTask> {
        if (!isEnabled(context)) {
            return DclwmClient().list()
        }
        val appCtx = context.applicationContext
        val result = RootSvcClient.call(
            RootSvcProtocol.CMD_WM_LIST,
            null,
            RootSvcProtocol.DEFAULT_RESULT_TIMEOUT_MS,
            appCtx.packageName,
            BuildConfig.VERSION_NAME,
        )
        if (result.isOk) {
            val json = runCatching { JSONObject(result.raw.orEmpty()) }.getOrNull()
            if (json?.has("tasks") == true) {
                return parseRootSvcWmListTasks(result.raw)
            }
            Log.w(TAG, "wm.list response has no tasks array, falling back to dclwm list")
            return callLegacyDclwmWithEnsure(appCtx, "list") { it.list() }
        }
        if (FallbackContract.shouldFallback(result, RootSvcProtocol.CMD_WM_LIST)) {
            Log.w(TAG, "wm.list fallback to dclwm: kind=${result.kind} err=${result.err} msg=${result.msg}")
            return callLegacyDclwmWithEnsure(appCtx, "list") { it.list() }
        }
        throw IllegalStateException(
            "rootsvc wm.list failed: kind=${result.kind} err=${result.err} msg=${result.msg}",
        )
    }

    fun minimizeTask(context: Context, taskId: Int): RootSvcWmResult {
        if (!isEnabled(context)) {
            return runCatching {
                DclwmClient().minimize(taskId)
                RootSvcWmResult(ok = true, backend = "dclwm:minimize")
            }.getOrElse { err ->
                RootSvcWmResult(ok = false, backend = "dclwm:minimize", detail = err.message)
            }
        }
        val appCtx = context.applicationContext
        val args = JSONObject().put("taskId", taskId)
        val result = RootSvcClient.call(
            RootSvcProtocol.CMD_WM_MINIMIZE,
            args,
            RootSvcProtocol.DEFAULT_RESULT_TIMEOUT_MS,
            appCtx.packageName,
            BuildConfig.VERSION_NAME,
        )
        if (result.isOk) {
            return RootSvcWmResult(ok = true, backend = "rootsvc:wm.minimize")
        }
        if (FallbackContract.shouldFallback(result, RootSvcProtocol.CMD_WM_MINIMIZE)) {
            return runCatching {
                callLegacyDclwmWithEnsure(appCtx, "minimize") { it.minimize(taskId) }
                RootSvcWmResult(ok = true, backend = "dclwm:minimize")
            }.getOrElse { err ->
                RootSvcWmResult(ok = false, backend = "dclwm:minimize", detail = err.message)
            }
        }
        return RootSvcWmResult(
            ok = false,
            backend = "rootsvc:wm.minimize",
            detail = result.err ?: result.reason ?: result.msg ?: result.kind.name,
        )
    }

    fun setWindowingMode(context: Context, taskId: Int, mode: Int): RootSvcWmResult {
        if (!isEnabled(context)) {
            return runCatching {
                DclwmClient().setWindowingMode(taskId, mode)
                RootSvcWmResult(ok = true, backend = "dclwm:set_windowing_mode")
            }.getOrElse { err ->
                RootSvcWmResult(ok = false, backend = "dclwm:set_windowing_mode", detail = err.message)
            }
        }
        val appCtx = context.applicationContext
        val args = JSONObject().put("taskId", taskId).put("mode", mode)
        val result = RootSvcClient.call(
            RootSvcProtocol.CMD_WM_SET_WINDOWING_MODE,
            args,
            RootSvcProtocol.DEFAULT_RESULT_TIMEOUT_MS,
            appCtx.packageName,
            BuildConfig.VERSION_NAME,
        )
        if (result.isOk) {
            return RootSvcWmResult(ok = true, backend = "rootsvc:wm.set_windowing_mode")
        }
        if (FallbackContract.shouldFallback(result, RootSvcProtocol.CMD_WM_SET_WINDOWING_MODE)) {
            return runCatching {
                callLegacyDclwmWithEnsure(appCtx, "set_windowing_mode") { it.setWindowingMode(taskId, mode) }
                RootSvcWmResult(ok = true, backend = "dclwm:set_windowing_mode")
            }.getOrElse { err ->
                RootSvcWmResult(ok = false, backend = "dclwm:set_windowing_mode", detail = err.message)
            }
        }
        return RootSvcWmResult(
            ok = false,
            backend = "rootsvc:wm.set_windowing_mode",
            detail = result.err ?: result.reason ?: result.msg ?: result.kind.name,
        )
    }

    fun dismissTask(context: Context, taskId: Int): RootSvcWmResult {
        if (!isEnabled(context)) {
            return runCatching {
                DclwmClient().dismiss(taskId)
                RootSvcWmResult(ok = true, backend = "dclwm:dismiss")
            }.getOrElse { err ->
                RootSvcWmResult(ok = false, backend = "dclwm:dismiss", detail = err.message)
            }
        }
        val appCtx = context.applicationContext
        val args = JSONObject().put("taskId", taskId)
        val result = RootSvcClient.call(
            RootSvcProtocol.CMD_WM_DISMISS,
            args,
            LONG_WM_TIMEOUT_MS,
            appCtx.packageName,
            BuildConfig.VERSION_NAME,
        )
        if (result.isOk) {
            return RootSvcWmResult(ok = true, backend = "rootsvc:wm.dismiss")
        }
        if (FallbackContract.shouldFallback(result, RootSvcProtocol.CMD_WM_DISMISS)) {
            return runCatching {
                callLegacyDclwmWithEnsure(appCtx, "dismiss") { it.dismiss(taskId) }
                RootSvcWmResult(ok = true, backend = "dclwm:dismiss")
            }.getOrElse { err ->
                RootSvcWmResult(ok = false, backend = "dclwm:dismiss", detail = err.message)
            }
        }
        return RootSvcWmResult(
            ok = false,
            backend = "rootsvc:wm.dismiss",
            detail = result.err ?: result.reason ?: result.msg ?: result.kind.name,
        )
    }

    fun moveTaskToBack(context: Context, taskId: Int): RootSvcWmResult {
        if (!isEnabled(context)) {
            return runCatching {
                DclwmClient().moveTaskToBack(taskId)
                RootSvcWmResult(ok = true, backend = "dclwm:move_to_back")
            }.getOrElse { err ->
                RootSvcWmResult(ok = false, backend = "dclwm:move_to_back", detail = err.message)
            }
        }
        val appCtx = context.applicationContext
        val args = JSONObject().put("taskId", taskId)
        val result = RootSvcClient.call(
            RootSvcProtocol.CMD_WM_MOVE_TO_BACK,
            args,
            RootSvcProtocol.DEFAULT_RESULT_TIMEOUT_MS,
            appCtx.packageName,
            BuildConfig.VERSION_NAME,
        )
        if (result.isOk) {
            return RootSvcWmResult(ok = true, backend = "rootsvc:wm.move_to_back")
        }
        if (FallbackContract.shouldFallback(result, RootSvcProtocol.CMD_WM_MOVE_TO_BACK)) {
            return runCatching {
                callLegacyDclwmWithEnsure(appCtx, "move_to_back") { it.moveTaskToBack(taskId) }
                RootSvcWmResult(ok = true, backend = "dclwm:move_to_back")
            }.getOrElse { err ->
                RootSvcWmResult(ok = false, backend = "dclwm:move_to_back", detail = err.message)
            }
        }
        return RootSvcWmResult(
            ok = false,
            backend = "rootsvc:wm.move_to_back",
            detail = result.err ?: result.reason ?: result.msg ?: result.kind.name,
        )
    }

    fun forceStopPackage(context: Context, packageName: String): RootSvcWmResult {
        val appCtx = context.applicationContext
        if (!isPackageSafeToForceStop(appCtx, packageName)) {
            return RootSvcWmResult(
                ok = false,
                backend = "protected",
                detail = "skipped protected/system package: $packageName",
            )
        }
        if (!isEnabled(appCtx)) {
            return runCatching {
                DclwmClient().forceStop(packageName)
                RootSvcWmResult(ok = true, backend = "dclwm:force_stop")
            }.getOrElse { err ->
                RootSvcWmResult(ok = false, backend = "dclwm:force_stop", detail = err.message)
            }
        }
        if (hasCapability(appCtx, RootSvcProtocol.CMD_WM_FORCE_STOP)) {
            val args = JSONObject().put("packageName", packageName)
            val result = RootSvcClient.call(
                RootSvcProtocol.CMD_WM_FORCE_STOP,
                args,
                LONG_WM_TIMEOUT_MS,
                appCtx.packageName,
                BuildConfig.VERSION_NAME,
            )
            if (result.isOk) {
                return RootSvcWmResult(ok = true, backend = "rootsvc:wm.force_stop")
            }
            if (!FallbackContract.shouldFallback(result, RootSvcProtocol.CMD_WM_FORCE_STOP)) {
                return RootSvcWmResult(
                    ok = false,
                    backend = "rootsvc:wm.force_stop",
                    detail = result.err ?: result.reason ?: result.msg ?: result.kind.name,
                )
            }
        }
        return runCatching {
            callLegacyDclwmWithEnsure(appCtx, "force_stop") { it.forceStop(packageName) }
            RootSvcWmResult(ok = true, backend = "dclwm:force_stop")
        }.getOrElse { err ->
            RootSvcWmResult(ok = false, backend = "dclwm:force_stop", detail = err.message)
        }
    }

    fun resizeTask(context: Context, taskId: Int, bounds: Rect): RootSvcWmResult {
        val appCtx = context.applicationContext
        if (taskId <= 0 || bounds.isEmpty) {
            return RootSvcWmResult(ok = false, backend = "invalid_args", detail = "taskId=$taskId bounds=$bounds")
        }
        if (isEnabled(appCtx) && hasCapability(appCtx, RootSvcProtocol.CMD_WM_RESIZE)) {
            val args = JSONObject()
                .put("taskId", taskId)
                .put("left", bounds.left)
                .put("top", bounds.top)
                .put("right", bounds.right)
                .put("bottom", bounds.bottom)
            val result = RootSvcClient.call(
                RootSvcProtocol.CMD_WM_RESIZE,
                args,
                RootSvcProtocol.DEFAULT_RESULT_TIMEOUT_MS,
                appCtx.packageName,
                BuildConfig.VERSION_NAME,
            )
            if (result.isOk) {
                return RootSvcWmResult(ok = true, backend = "rootsvc:wm.resize")
            }
            if (!FallbackContract.shouldFallback(result, RootSvcProtocol.CMD_WM_RESIZE)) {
                return RootSvcWmResult(
                    ok = false,
                    backend = "rootsvc:wm.resize",
                    detail = result.err ?: result.reason ?: result.msg ?: result.kind.name,
                )
            }
        }
        return runCatching {
            callLegacyDclwmWithEnsure(appCtx, "resize") {
                it.resize(taskId, bounds.left, bounds.top, bounds.right, bounds.bottom)
            }
            RootSvcWmResult(ok = true, backend = "dclwm:resize")
        }.getOrElse { err ->
            RootSvcWmResult(ok = false, backend = "dclwm:resize", detail = err.message)
        }
    }

    fun restoreFreeformTask(context: Context, taskId: Int, bounds: Rect): RootSvcWmResult {
        val appCtx = context.applicationContext
        if (taskId <= 0 || bounds.isEmpty) {
            return RootSvcWmResult(ok = false, backend = "invalid_args", detail = "taskId=$taskId bounds=$bounds")
        }
        if (isEnabled(appCtx) && hasCapability(appCtx, RootSvcProtocol.CMD_WM_RESTORE_FREEFORM)) {
            val args = JSONObject()
                .put("taskId", taskId)
                .put("left", bounds.left)
                .put("top", bounds.top)
                .put("right", bounds.right)
                .put("bottom", bounds.bottom)
            val result = RootSvcClient.call(
                RootSvcProtocol.CMD_WM_RESTORE_FREEFORM,
                args,
                LONG_WM_TIMEOUT_MS,
                appCtx.packageName,
                BuildConfig.VERSION_NAME,
            )
            if (result.isOk) {
                return RootSvcWmResult(ok = true, backend = "rootsvc:wm.restore_freeform")
            }
            if (!FallbackContract.shouldFallback(result, RootSvcProtocol.CMD_WM_RESTORE_FREEFORM)) {
                return RootSvcWmResult(
                    ok = false,
                    backend = "rootsvc:wm.restore_freeform",
                    detail = result.err ?: result.reason ?: result.msg ?: result.kind.name,
                )
            }
        }
        return runCatching {
            callLegacyDclwmWithEnsure(appCtx, "restore_freeform") {
                it.restoreFreeform(taskId, bounds.left, bounds.top, bounds.right, bounds.bottom)
            }
            RootSvcWmResult(ok = true, backend = "dclwm:restore_freeform")
        }.getOrElse { err ->
            RootSvcWmResult(ok = false, backend = "dclwm:restore_freeform", detail = err.message)
        }
    }

    fun movePackageToDisplay(context: Context, packageName: String, displayId: Int): RootSvcWmResult {
        val appCtx = context.applicationContext
        if (displayId < 0 || !isSafeRootSvcPackageName(packageName, appCtx.packageName)) {
            return RootSvcWmResult(
                ok = false,
                backend = "protected",
                detail = "invalid args or protected package: pkg=$packageName displayId=$displayId",
            )
        }
        if (isEnabled(appCtx) && hasCapability(appCtx, RootSvcProtocol.CMD_VD_MOVE_PACKAGE)) {
            val args = JSONObject()
                .put("packageName", packageName)
                .put("displayId", displayId)
            val result = RootSvcClient.call(
                RootSvcProtocol.CMD_VD_MOVE_PACKAGE,
                args,
                LONG_WM_TIMEOUT_MS,
                appCtx.packageName,
                BuildConfig.VERSION_NAME,
            )
            if (result.isOk) {
                return RootSvcWmResult(ok = true, backend = "rootsvc:vd.move_package")
            }
            if (!FallbackContract.shouldFallback(result, RootSvcProtocol.CMD_VD_MOVE_PACKAGE)) {
                return RootSvcWmResult(
                    ok = false,
                    backend = "rootsvc:vd.move_package",
                    detail = result.err ?: result.reason ?: result.msg ?: result.kind.name,
                )
            }
        }
        return runCatching {
            callLegacyDclwmWithEnsure(appCtx, "move_pkg_to_display") {
                it.movePackageToDisplay(packageName, displayId)
            }
            RootSvcWmResult(ok = true, backend = "dclwm:move_pkg_to_display")
        }.getOrElse { err ->
            RootSvcWmResult(ok = false, backend = "dclwm:move_pkg_to_display", detail = err.message)
        }
    }

    fun moveDefaultDisplayForeignTasksToBackAsync(context: Context, source: String) {
        val appCtx = context.applicationContext
        if (!isEnabled(appCtx)) return
        bgScope.launch {
            runCatching {
                val tasks = listTasks(appCtx)
                val ownPackages = setOf(
                    appCtx.packageName,
                    DclwmProtocol.LAUNCHER_PACKAGE,
                    RootSvcProtocol.PACKAGE,
                )
                val launcherStackIds = collectLauncherStackIds(tasks, ownPackages)
                val targets = selectDefaultDisplayForeignTasksToHide(
                    tasks = tasks,
                    ownPackages = ownPackages,
                    launcherStackIds = launcherStackIds,
                )
                if (targets.isEmpty()) return@launch
                var moved = 0
                for (task in targets) {
                    if (isPackageCurrentlyLaunching(task.packageName)) continue
                    val res = moveTaskToBack(appCtx, task.id)
                    if (res.ok) {
                        moved++
                        LauncherActiveAppTracker.recordKnownTaskId(task.packageName, task.id)
                    }
                }
                if (moved > 0) {
                    DclLogRecorder.log(
                        "WM_ROOTSVC",
                        "moveDefaultDisplayForeignTasksToBack source=$source moved=$moved/${targets.size}",
                    )
                }
            }.onFailure { err ->
                Log.w(TAG, "moveDefaultDisplayForeignTasksToBackAsync failed source=$source: ${err.message}")
            }
        }
    }
}

/**
 * Force-stopping a package that runs under a shared/system UID (for example
 * com.mengbo.acsettings / com.android.settings, UID 1000) can have vendor-AMS side effects
 * outside the target package. Only stop ordinary user applications; system applications are
 * closed by dismissing their task instead.
 */
internal fun isPackageSafeToForceStop(context: Context, packageName: String): Boolean {
    val appCtx = context.applicationContext
    if (!isSafeRootSvcPackageName(packageName, appCtx.packageName)) return false
    val pm = appCtx.packageManager
    val appInfo = runCatching { pm.getApplicationInfo(packageName, 0) }.getOrNull() ?: return false
    if (appInfo.uid < Process.FIRST_APPLICATION_UID) return false
    if (appInfo.uid == Process.myUid()) return false
    if ((appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0) return false
    if ((appInfo.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0) return false
    val packageInfo = runCatching { pm.getPackageInfo(packageName, 0) }.getOrNull()
    if (!packageInfo?.sharedUserId.isNullOrBlank()) return false
    return true
}

internal fun parseRootSvcWmListTasks(raw: String?): List<DclwmWindowTask> {
    val json = runCatching { JSONObject(raw.orEmpty()) }.getOrNull() ?: return emptyList()
    val array = json.optJSONArray("tasks") ?: return emptyList()
    val out = ArrayList<DclwmWindowTask>(array.length())
    for (i in 0 until array.length()) {
        val item = array.optJSONObject(i) ?: continue
        val id = item.optInt("id", -1)
        val pkg = item.optString("pkg")
            .takeIf { it.isNotBlank() }
            ?: item.optString("packageName").takeIf { it.isNotBlank() }
            ?: item.optString("package")
        if (id < 0 || pkg.isBlank()) continue
        val stackId = when {
            item.has("stack") -> item.optInt("stack", -1)
            item.has("stackId") -> item.optInt("stackId", -1)
            else -> -1
        }
        val activity = item.optString("activity", "")
        val mode = item.optString("mode", "")
        val left = item.optInt("left", 0)
        val top = item.optInt("top", 0)
        val right = item.optInt("right", 0)
        val bottom = item.optInt("bottom", 0)
        val stackLeft = item.optInt("stackLeft", 0)
        val stackTop = item.optInt("stackTop", 0)
        val stackRight = item.optInt("stackRight", 0)
        val stackBottom = item.optInt("stackBottom", 0)
        val visible = when (val v = item.opt("visible")) {
            is Boolean -> v
            is Number -> v.toInt() != 0
            is String -> v == "1" || v.equals("true", ignoreCase = true)
            null -> false
            else -> false
        }
        val displayId = when {
            item.has("displayId") -> item.optInt("displayId", 0)
            item.has("display") -> item.optInt("display", 0)
            else -> 0
        }.coerceAtLeast(0)
        out += DclwmWindowTask(
            id,
            stackId,
            pkg,
            activity,
            mode,
            left,
            top,
            right,
            bottom,
            stackLeft,
            stackTop,
            stackRight,
            stackBottom,
            visible,
            displayId,
        )
    }
    return out
}

internal fun isSafeRootSvcPackageName(packageName: String, ownPackage: String): Boolean {
    if (packageName.isBlank()) return false
    if (packageName == ownPackage) return false
    if (packageName == DclwmProtocol.LAUNCHER_PACKAGE) return false
    if (packageName == RootSvcProtocol.PACKAGE) return false
    if (packageName in SYSTEM_PROTECTED_PACKAGES) return false
    if (packageName.startsWith("com.android.system")) return false
    return true
}

internal fun collectLauncherStackIds(
    tasks: List<DclwmWindowTask>,
    ownPackages: Set<String>,
): Set<Int> = tasks
    .asSequence()
    .filter { it.stackId > 0 && it.packageName in ownPackages }
    .map { it.stackId }
    .toSet()

internal fun selectForeignTasksToDismiss(
    tasks: List<DclwmWindowTask>,
    ownPackages: Set<String>,
    launcherStackIds: Set<Int>,
): List<DclwmWindowTask> {
    val ownPkg = ownPackages.firstOrNull().orEmpty()
    return tasks.filter { task ->
        task.packageName !in ownPackages &&
            isSafeRootSvcPackageName(task.packageName, ownPkg) &&
            (task.stackId <= 0 || task.stackId !in launcherStackIds)
    }
}

internal fun selectDefaultDisplayForeignTasksToHide(
    tasks: List<DclwmWindowTask>,
    ownPackages: Set<String>,
    launcherStackIds: Set<Int>,
): List<DclwmWindowTask> {
    val ownPkg = ownPackages.firstOrNull().orEmpty()
    return tasks.filter { task ->
        task.displayId == 0 &&
            task.packageName !in ownPackages &&
            isSafeRootSvcPackageName(task.packageName, ownPkg) &&
            (task.stackId <= 0 || task.stackId !in launcherStackIds) &&
            task.left < DclwmProtocol.OFF_LEFT &&
            task.top < DclwmProtocol.OFF_TOP
    }
}
