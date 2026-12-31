package vad.dashing.tbox.ui.launcher

import android.app.Activity
import android.app.ActivityManager
import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import android.view.Display
import android.view.WindowManager
import vad.dashing.tbox.LauncherHomeActivityHolder
import vad.dashing.tbox.LauncherWindowState
import vad.dashing.tbox.LastAppTracker
import vad.dashing.tbox.ShellExecutor
import vad.dashing.tbox.assistant.AssistantTrainingRecorder
import vad.dashing.tbox.assistant.LearnedAction
import vad.dashing.dclwm.Client as DclwmClient
import vad.dashing.dclwm.Protocol as DclwmProtocol
import vad.dashing.dclwm.Starter as DclwmStarter
import vad.dashing.dclwm.WindowTask as DclwmWindowTask
import vad.dashing.rootsvc.client.RootSvcClient
import vad.dashing.rootsvc.client.RootSvcProtocol
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.util.concurrent.ConcurrentHashMap

private const val TAG = "LauncherFreeform"
private const val WINDOWING_MODE_FREEFORM = 5
/** OEM WT custom modes seen in launcher vdex (treat as freeform-like). */
private const val WINDOWING_MODE_EXTEND = 11
private const val RESIZE_MODE_SYSTEM = 0

/** Packages we launched into freeform — used when stack windowingMode field is unreliable. */
internal object FreeformLaunchRegistry {
    private val packages = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val lastBounds = java.util.concurrent.ConcurrentHashMap<String, Rect>()

    fun record(packageName: String, bounds: Rect? = null) {
        if (packageName.isBlank()) return
        packages += packageName
        if (bounds != null && !bounds.isEmpty) {
            lastBounds[packageName] = Rect(bounds)
        }
    }

    fun snapshot(): Set<String> = packages.toSet()

    fun lastBounds(packageName: String): Rect? = lastBounds[packageName]?.let { Rect(it) }

    fun remove(packageName: String) {
        packages -= packageName
        lastBounds -= packageName
        LauncherActiveAppTracker.removeKnownTaskId(packageName)
        YandexNavWindowTracker.onFreeformRemoved(packageName)
    }

    fun clear() {
        val hadYandex = packages.any { isYandexNavigationPackage(it) }
        packages.clear()
        lastBounds.clear()
        LauncherActiveAppTracker.clearAllKnownTaskIds()
        if (hadYandex) {
            YandexNavWindowTracker.onAppClosed()
        }
    }
}

internal fun isFreeformEnabled(context: Context): Boolean {
    return runCatching {
        Settings.Global.getInt(context.contentResolver, "enable_freeform_support", 0) == 1
    }.getOrDefault(false)
}

/** Required so freeform is not clamped to y≈78 under OEM status insets. */
private const val POLICY_CONTROL_IMMERSIVE = "immersive.full=*"

internal fun ensureFreeformImmersivePolicy(context: Context) {
    val appCtx = context.applicationContext
    val cr = appCtx.contentResolver
    val current = runCatching { Settings.Global.getString(cr, "policy_control") }.getOrNull()
    if (current == POLICY_CONTROL_IMMERSIVE) return
    val viaSettings = runCatching {
        Settings.Global.putString(cr, "policy_control", POLICY_CONTROL_IMMERSIVE)
        Settings.Global.getString(cr, "policy_control") == POLICY_CONTROL_IMMERSIVE
    }.getOrDefault(false)
    if (!viaSettings) {
        val runShell: () -> Unit = {
            ShellExecutor.exec(
                listOf("settings", "put", "global", "policy_control", POLICY_CONTROL_IMMERSIVE),
                timeoutMs = 2_000L,
            )
            val after = runCatching { Settings.Global.getString(cr, "policy_control") }.getOrNull()
            Log.w("LauncherAppLaunch", "policy_control want=$POLICY_CONTROL_IMMERSIVE now=$after")
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            freeformResizeScope.launch { runShell() }
        } else {
            runShell()
        }
        return
    }
    val after = runCatching { Settings.Global.getString(cr, "policy_control") }.getOrNull()
    Log.w("LauncherAppLaunch", "policy_control want=$POLICY_CONTROL_IMMERSIVE now=$after")
}

/**
 * Launch [packageName] in a freeform window at [bounds] (screen pixels).
 * Returns true when startActivity succeeded with bounded options.
 */
internal fun tryLaunchInFreeformBounds(
    context: Context,
    packageName: String,
    bounds: Rect,
): Boolean {
    val intent = resolveLaunchIntent(context, packageName) ?: return false
    return tryLaunchIntentInBounds(context, packageName, intent, bounds)
}

/**
 * Launch a system settings screen (resolved to a concrete component) into the shared
 * freeform zone, so permission dialogs float next to other freeform apps.
 */
internal fun tryLaunchSettingsIntentInFreeform(
    context: Context,
    intent: Intent,
): Boolean {
    if (!isFreeformEnabled(context)) return false
    val resolved = intent.resolveActivity(context.packageManager) ?: return false
    val bounds = LauncherEmbeddedBoundsState.embeddedBounds() ?: return false
    val targeted = Intent(intent).apply { component = resolved }
    return tryLaunchIntentInBounds(context, resolved.packageName, targeted, bounds)
}

internal fun closeFullWidthAppsIfOpen(
    context: Context,
    launchingPackage: String,
    targetBounds: Rect,
    excludePackages: Set<String> = emptySet(),
) {
    // Only close full-width/fullscreen apps if the new target launch is NOT full-width (EMBEDDED or SPLIT, left != 0).
    // If launching a new FULL_WIDTH app (left == 0), do NOT close previous full-width apps —
    // let the new full-width app open on top of the old one.
    if (targetBounds.left == 0) return

    val appCtx = context.applicationContext
    val launcherPackage = appCtx.packageName
    val stacksToRemove = mutableSetOf<Int>()
    val packagesToStop = mutableSetOf<String>()

    // 1. Check system stacks: prefer fast in-memory stack infos to avoid freezing main thread with `am stack list`
    val fastStacks = activityManagerStackInfos()
    if (fastStacks.isNotEmpty()) {
        for (info in fastStacks) {
            val pkg = stackInfoTopPackage(info) ?: continue
            if (pkg == launcherPackage || pkg == launchingPackage || pkg in excludePackages) continue

            val recordedBounds = FreeformLaunchRegistry.lastBounds(pkg)
            if (recordedBounds != null && recordedBounds.left != 0) {
                continue
            }

            val bounds = stackInfoBounds(info)
            val winMode = stackInfoWindowingMode(info)
            val isFullWidthOrFullscreen = bounds == null ||
                bounds.left == 0 ||
                winMode == 1 /* WINDOWING_MODE_FULLSCREEN */

            if (isFullWidthOrFullscreen) {
                stackInfoStackId(info)?.let { stacksToRemove += it }
                packagesToStop += pkg
            }
        }
    } else if (Looper.myLooper() != Looper.getMainLooper()) {
        val stacks = runCatching { LauncherAmStackShell.listStacks() }.getOrDefault(emptyList())
        for (s in stacks) {
            val pkg = s.packageName ?: continue
            if (pkg == launcherPackage || pkg == launchingPackage || pkg in excludePackages) continue

            val recordedBounds = FreeformLaunchRegistry.lastBounds(pkg)
            if (recordedBounds != null && recordedBounds.left != 0) {
                continue
            }

            val isFullWidthOrFullscreen = s.bounds == null ||
                s.bounds.left == 0 ||
                s.windowingMode.equals("fullscreen", ignoreCase = true) ||
                s.windowingMode.equals("standard", ignoreCase = true)

            if (isFullWidthOrFullscreen) {
                stacksToRemove += s.stackId
                packagesToStop += pkg
            }
        }
    }

    // 2. Check packages recorded in FreeformLaunchRegistry
    val tracked = FreeformLaunchRegistry.snapshot()
    for (pkg in tracked) {
        if (pkg == launcherPackage || pkg == launchingPackage || pkg in excludePackages) continue
        val bounds = FreeformLaunchRegistry.lastBounds(pkg)
        if (bounds != null && bounds.left == 0) {
            packagesToStop += pkg
        }
    }

    // 3. Check active app in LauncherActiveAppTracker
    val activePkg = LauncherActiveAppTracker.activeAppPackage()
    if (!activePkg.isNullOrBlank() && activePkg != launcherPackage && activePkg != launchingPackage && activePkg !in excludePackages) {
        val bounds = FreeformLaunchRegistry.lastBounds(activePkg)
        if (bounds != null && bounds.left == 0) {
            packagesToStop += activePkg
        }
    }

    if (stacksToRemove.isEmpty() && packagesToStop.isEmpty()) return

    Log.w(
        TAG,
        "closeFullWidthAppsIfOpen: closing full-width/fullscreen stackIds=$stacksToRemove packages=$packagesToStop launchingPkg=$launchingPackage targetLeft=${targetBounds.left}",
    )

    val am = appCtx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
    for (pkg in packagesToStop) {
        val taskId = findTaskIdForPackage(am, pkg)
        if (taskId != null) {
            removeTaskId(am, taskId)
        }

        FreeformLaunchRegistry.remove(pkg)
        if (pkg == LauncherActiveAppTracker.activeAppPackage()) {
            LauncherActiveAppTracker.clearActiveApp()
        }
    }

    val shellCleanup: () -> Unit = {
        for (stackId in stacksToRemove) {
            LauncherAmStackShell.removeStack(stackId)
        }
        runCatching {
            for (s in LauncherAmStackShell.listStacks()) {
                val pkg = s.packageName ?: continue
                if (pkg == launcherPackage || pkg in excludePackages) continue
                if (pkg in packagesToStop) {
                    LauncherAmStackShell.removeStack(s.stackId)
                    FreeformLaunchRegistry.remove(pkg)
                }
            }
        }
    }
    if (Looper.myLooper() == Looper.getMainLooper()) {
        freeformResizeScope.launch { shellCleanup() }
    } else {
        shellCleanup()
    }
}

internal fun removeAppTaskWindow(context: Context, packageName: String) {
    if (packageName.isBlank()) return
    val appCtx = context.applicationContext
    val myPkg = appCtx.packageName
    if (!isPackageSafeToStop(appCtx, packageName)) return

    Log.w(TAG, "removeAppTaskWindow: removing task window for package=$packageName")
    val am = appCtx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
    val taskId = findTaskIdForPackage(am, packageName)
    var removedTaskOk = false
    if (taskId != null) {
        removedTaskOk = removeTaskId(am, taskId)
        Log.w(TAG, "removeAppTaskWindow: removeTaskId task=$taskId pkg=$packageName success=$removedTaskOk")
    } else {
        Log.w(TAG, "removeAppTaskWindow: taskId not found for pkg=$packageName")
    }

    FreeformLaunchRegistry.remove(packageName)
    if (packageName == LauncherActiveAppTracker.activeAppPackage()) {
        LauncherActiveAppTracker.clearActiveApp()
    }

    val shellRemove: () -> Unit = {
        val useRootSvc = RootSvcWmBridge.isEnabled(appCtx)
        var launcherStackIds: Set<Int> = emptySet()
        if (useRootSvc) {
            runCatching {
                val ownPackages = setOf(myPkg, DclwmProtocol.LAUNCHER_PACKAGE, RootSvcProtocol.PACKAGE)
                val tasks = RootSvcWmBridge.listTasks(appCtx)
                launcherStackIds = collectLauncherStackIds(tasks, ownPackages)
                for (task in tasks) {
                    if (task.packageName == packageName && (task.stackId <= 0 || task.stackId !in launcherStackIds)) {
                        RootSvcWmBridge.dismissTask(appCtx, task.id)
                    }
                }
            }
        }
        runCatching {
            for (s in LauncherAmStackShell.listStacks()) {
                if (s.packageName == packageName && s.packageName != myPkg && s.stackId !in launcherStackIds) {
                    LauncherAmStackShell.removeStack(s.stackId)
                }
            }
        }
    }
    if (Looper.myLooper() == Looper.getMainLooper()) {
        freeformResizeScope.launch { shellRemove() }
    } else {
        shellRemove()
    }
}

internal fun closeAppPackage(context: Context, packageName: String) {
    if (packageName.isBlank()) return
    val appCtx = context.applicationContext
    if (!isPackageSafeToStop(appCtx, packageName)) return

    Log.w(TAG, "closeAppPackage: force-stopping package=$packageName")
    FreeformLaunchRegistry.remove(packageName)
    if (packageName == LauncherActiveAppTracker.activeAppPackage()) {
        LauncherActiveAppTracker.clearActiveApp()
    }

    val doClose: () -> Unit = {
        val canForceStop = isPackageSafeToForceStop(appCtx, packageName)
        if (RootSvcWmBridge.isEnabled(appCtx)) {
            val stopRes = if (canForceStop) {
                RootSvcWmBridge.forceStopPackage(appCtx, packageName)
            } else {
                RootSvcWmResult(
                    ok = false,
                    backend = "protected",
                    detail = "skipped system/shared-uid package: $packageName",
                )
            }
            var amFallbackOk = false
            if (!stopRes.ok && stopRes.backend != "protected") {
                amFallbackOk = ShellExecutor.exec(listOf("am", "force-stop", packageName), timeoutMs = 2_000L).isSuccess
            }
            runCatching {
                val ownPackages = setOf(appCtx.packageName, DclwmProtocol.LAUNCHER_PACKAGE, RootSvcProtocol.PACKAGE)
                val tasks = RootSvcWmBridge.listTasks(appCtx)
                val launcherStackIds = collectLauncherStackIds(tasks, ownPackages)
                for (task in tasks) {
                    if (task.packageName == packageName && (task.stackId <= 0 || task.stackId !in launcherStackIds)) {
                        RootSvcWmBridge.dismissTask(appCtx, task.id)
                    }
                }
            }
            Log.w(
                TAG,
                "closeAppPackage: force-stop $packageName backend=${stopRes.backend} ok=${stopRes.ok} amFallbackOk=$amFallbackOk",
            )
        } else {
            if (canForceStop) {
                val res = ShellExecutor.exec(listOf("am", "force-stop", packageName), timeoutMs = 2_000L)
                Log.w(TAG, "closeAppPackage: am force-stop $packageName ok=${res.isSuccess} exit=${res.exitCode}")
            } else {
                Log.w(TAG, "closeAppPackage: skipped force-stop for protected system/shared-uid package=$packageName")
            }
        }
        val am = appCtx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val taskId = findTaskIdForPackage(am, packageName)
        if (taskId != null) {
            removeTaskId(am, taskId)
        }
    }
    if (Looper.myLooper() == Looper.getMainLooper()) {
        freeformResizeScope.launch { doClose() }
    } else {
        doClose()
    }
}

internal fun shouldAddLauncherCategoryForFreeformIntent(
    action: String?,
    hasCategories: Boolean,
): Boolean = (action.isNullOrBlank() || action == Intent.ACTION_MAIN) && !hasCategories

internal fun resolveFreeformLaunchFlags(
    action: String?,
    launchAdjacent: Boolean,
): Int {
    val baseFlags = if (action == Intent.ACTION_VIEW) {
        DESTINATION_VIEW_INTENT_FLAGS
    } else {
        Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
    }
    return if (launchAdjacent) {
        baseFlags or Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT
    } else {
        baseFlags
    }
}

internal fun tryLaunchIntentInBounds(
    context: Context,
    packageName: String,
    intent: Intent,
    bounds: Rect,
    launchAdjacent: Boolean = false,
    excludePackages: Set<String> = emptySet(),
): Boolean {
    if (LauncherAppConfigStore.isForcedFullscreenPackage(packageName)) {
        launchLauncherAppFullscreen(context, packageName, intent.component?.className)
        return true
    }
    if (!launchAdjacent) {
        cancelPendingSplitRightLaunch()
        cancelPendingDeferredLaunches(excludePackages = excludePackages)
        cancelPendingPinJobs(excludePackages = excludePackages)
    } else {
        cancelPendingDeferredLaunchForPackage(packageName)
        cancelPendingPinJobForPackage(packageName)
    }
    markPackageLaunching(packageName)
    cancelPendingMinimizeTasks()
    closeFullWidthAppsIfOpen(
        context = context,
        launchingPackage = packageName,
        targetBounds = bounds,
        excludePackages = excludePackages,
    )
    val home = LauncherHomeActivityHolder.instance
    if (home != null) {
        val applyNotFocusable = Runnable {
            runCatching { home.window.addFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE) }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            applyNotFocusable.run()
        } else {
            home.runOnUiThread(applyNotFocusable)
        }
    }
    ensureFreeformImmersivePolicy(context)
    val launchIntent = Intent(intent).apply {
        if (action.isNullOrBlank()) action = Intent.ACTION_MAIN
        if (shouldAddLauncherCategoryForFreeformIntent(action, categories?.isEmpty() == false)) {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }
        // Reuse one freeform task so resize applies to the window the user sees,
        // while still delivering ACTION_VIEW deep links to an already open task.
        flags = resolveFreeformLaunchFlags(action, launchAdjacent)
    }
    val options = ActivityOptions.makeBasic().setLaunchBounds(bounds)
    applyFreeformLaunchWindowingMode(options)
    val activity = context.findLauncherActivity()
    val appCtx = context.applicationContext
    val targetBounds = Rect(bounds)
    val launchModeStr = if (launchAdjacent) "SPLIT_ADJACENT" else "FREEFORM"

    val isFullscreenLaunch = (targetBounds.left <= 0 && targetBounds.top <= 0 && targetBounds.width() >= 1800) ||
        LauncherAppConfigStore.appLaunchMode(context, packageName) == LauncherAppLaunchMode.FULLSCREEN

    val resolvedLaunchMode = when {
        isFullscreenLaunch -> LauncherAppLaunchMode.FULLSCREEN
        targetBounds.left <= 0 && targetBounds.width() >= 1800 -> LauncherAppLaunchMode.FULL_WIDTH
        else -> LauncherAppConfigStore.appLaunchMode(context, packageName)
    }

    val am = appCtx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
    val existingTaskId = findTaskIdForPackage(am, packageName)
    val isKnownAlive = existingTaskId != null && (
        LauncherActiveAppTracker.getKnownTaskId(packageName) == existingTaskId ||
            isAppProcessAlive(am, packageName)
    )
    if (existingTaskId != null && !isKnownAlive) {
        Log.w(
            "LauncherAppLaunch",
            "Found stale task $existingTaskId for pkg=$packageName but process is not running. Starting fresh activity.",
        )
    }
    if (existingTaskId != null && isKnownAlive) {
        val isHomeWindowingMode = LauncherAppConfigStore.experimentalHomeWindowingMode(context)

        LastAppTracker.recordLaunch(context, packageName)
        LauncherActiveAppTracker.onAppLaunched(
            packageName = packageName,
            taskId = existingTaskId,
            topActivityClass = launchIntent.component?.className,
            isFullscreen = isFullscreenLaunch,
            launchMode = resolvedLaunchMode,
        )
        FreeformLaunchRegistry.record(packageName, targetBounds)
        Log.w("LauncherAppLaunch", "Reused existing task $existingTaskId for pkg=$packageName bounds=$targetBounds")

        // On Android 9, am.moveTaskToFront alone fails to transfer WindowManager
        // touch routing (InputChannel / touchableRegion) over the Home stack (which was brought
        // to front with MOVE_TASK_WITH_HOME). An explicit startActivity is mandatory to trigger
        // the WMS transition, transfer touch focus, and properly pause LauncherHomeActivity.
        val startReusedTask: (Boolean, Boolean) -> Unit = { restoredViaDclwm, viaDeferredRestore ->
            val launcherAct = LauncherHomeActivityHolder.instance
            if (launcherAct != null) {
                runCatching { launcherAct.window.addFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE) }
            }
            val targetContext = launcherAct ?: (context as? Activity) ?: context.findLauncherActivity() ?: appCtx
            val started = runCatching {
                targetContext.startActivity(launchIntent, options.toBundle())
                true
            }.onFailure { err ->
                Log.w("LauncherAppLaunch", "startActivity for reused task $existingTaskId failed", err)
            }.getOrDefault(false)

            if (!started) {
                bringTaskToFrontInternal(am, existingTaskId, targetBounds)
            }

            val strategyName = when {
                viaDeferredRestore && started -> "dclwmRestoreFreeform+startActivity(REUSED_TASK)"
                viaDeferredRestore -> "dclwmRestoreFreeform+am.moveTaskToFront"
                started -> "startActivity(REUSED_TASK)"
                else -> "am.moveTaskToFront"
            }
            LauncherNavLogger.logAppLaunch(
                packageName = packageName,
                component = launchIntent.component?.flattenToString(),
                intentAction = launchIntent.action,
                intentFlags = "0x" + Integer.toHexString(launchIntent.flags),
                mode = "REUSED_TASK",
                bounds = targetBounds,
                windowingMode = WINDOWING_MODE_FREEFORM,
                taskId = existingTaskId,
                strategy = strategyName,
                success = true,
            )
            if (shouldPinBoundsAfterReusedTask(isHomeWindowingMode, restoredViaDclwm)) {
                pinFreeformBounds(appCtx, packageName, targetBounds)
            }
        }

        if (shouldDeferReusedTaskStartUntilRestore(
                isHomeWindowingMode = isHomeWindowingMode,
                isFullscreenLaunch = isFullscreenLaunch,
                isMainThread = Looper.myLooper() == Looper.getMainLooper(),
            )
        ) {
            // Task was switched to Fullscreen (mode 1) when Home was pressed.
            // Complete dclwm restoreFreeform (mode 5 + target bounds) off the Main thread
            // BEFORE calling startActivity, so AMS never brings a Fullscreen task over
            // LauncherHomeActivity (which would drive Home into onStop and leave a black backdrop).
            lateinit var launchJob: Job
            launchJob = freeformResizeScope.launch {
                try {
                    val restoredOk = forceFreeformBoundsByTaskIdInternal(
                        context = appCtx,
                        taskId = existingTaskId,
                        bounds = targetBounds,
                        bringToFront = false,
                        label = packageName,
                    )
                    if (!isActive || LauncherAvmRepository.isAvmActive.value) return@launch
                    withContext(Dispatchers.Main) {
                        if (!isActive || LauncherAvmRepository.isAvmActive.value) return@withContext
                        startReusedTask(restoredOk, true)
                    }
                } finally {
                    pendingDeferredLaunchJobs.remove(packageName, launchJob)
                }
            }
            pendingDeferredLaunchJobs.put(packageName, launchJob)?.cancel()
            return true
        }

        if (isHomeWindowingMode && !isFullscreenLaunch) {
            // Already off the Main thread: run restoreFreeform synchronously before startActivity.
            val restoredOk = forceFreeformBoundsByTaskIdInternal(
                context = appCtx,
                taskId = existingTaskId,
                bounds = targetBounds,
                bringToFront = false,
                label = packageName,
            )
            startReusedTask(restoredOk, true)
            return true
        }

        if (isHomeWindowingMode) {
            setTaskWindowingModeFreeform(am, existingTaskId, toTop = false)
        }
        forceFreeformBoundsByTaskId(context, existingTaskId, targetBounds, bringToFront = false, label = packageName)
        startReusedTask(false, false)
        return true
    }

    return runCatching {
        (activity ?: context).startActivity(launchIntent, options.toBundle())
    }.onSuccess {
        LastAppTracker.recordLaunch(context, packageName)
        LauncherActiveAppTracker.recordAppLaunchedAndResolveTaskId(
            context = context,
            packageName = packageName,
            topActivityClass = launchIntent.component?.className,
            isFullscreen = isFullscreenLaunch,
            launchMode = resolvedLaunchMode,
        )
        Log.w("LauncherAppLaunch", "freeform startActivity OK pkg=$packageName bounds=$targetBounds")
        FreeformLaunchRegistry.record(packageName, targetBounds)

        LauncherNavLogger.logAppLaunch(
            packageName = packageName,
            component = launchIntent.component?.flattenToString(),
            intentAction = launchIntent.action,
            intentFlags = "0x" + Integer.toHexString(launchIntent.flags),
            mode = launchModeStr,
            bounds = targetBounds,
            windowingMode = WINDOWING_MODE_FREEFORM,
            strategy = "ActivityOptions(WINDOWING_MODE_FREEFORM=5)",
            success = true,
        )

        // Games often splash then request fullscreen. Keep pinning freeform
        // for a few seconds so they stay in the embedded window.
        pinFreeformBounds(appCtx, packageName, targetBounds)
    }.onFailure { err ->
        Log.w("LauncherAppLaunch", "freeform startActivity failed pkg=$packageName bounds=$targetBounds", err)
        LauncherNavLogger.logAppLaunch(
            packageName = packageName,
            component = launchIntent.component?.flattenToString(),
            intentAction = launchIntent.action,
            intentFlags = "0x" + Integer.toHexString(launchIntent.flags),
            mode = launchModeStr,
            bounds = targetBounds,
            windowingMode = WINDOWING_MODE_FREEFORM,
            strategy = "ActivityOptions(WINDOWING_MODE_FREEFORM=5)",
            success = false,
            error = err,
        )
    }.isSuccess
}

private val freeformResizeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
private val pendingDeferredLaunchJobs = ConcurrentHashMap<String, Job>()
private val pendingPinJobs = ConcurrentHashMap<String, Job>()

internal fun shouldDeferReusedTaskStartUntilRestore(
    isHomeWindowingMode: Boolean,
    isFullscreenLaunch: Boolean,
    isMainThread: Boolean,
): Boolean = isHomeWindowingMode && !isFullscreenLaunch && isMainThread

internal fun shouldPinBoundsAfterReusedTask(
    isHomeWindowingMode: Boolean,
    restoreSucceeded: Boolean,
): Boolean = !isHomeWindowingMode || !restoreSucceeded

internal fun cancelPendingDeferredLaunchForPackage(packageName: String) {
    pendingDeferredLaunchJobs.remove(packageName)?.cancel()
}

internal fun cancelPendingDeferredLaunches(excludePackages: Set<String> = emptySet()) {
    val keys = pendingDeferredLaunchJobs.keys.toList()
    for (pkg in keys) {
        if (pkg in excludePackages) continue
        pendingDeferredLaunchJobs.remove(pkg)?.cancel()
    }
}

internal fun cancelPendingPinJobForPackage(packageName: String) {
    pendingPinJobs.remove(packageName)?.cancel()
}

internal fun cancelPendingPinJobs(excludePackages: Set<String> = emptySet()) {
    val keys = pendingPinJobs.keys.toList()
    for (pkg in keys) {
        if (pkg in excludePackages) continue
        pendingPinJobs.remove(pkg)?.cancel()
    }
}

@Suppress("DEPRECATION")
private val FREEFORM_PIN_DELAYS_MS = longArrayOf(300L)

/** Re-apply freeform bounds while splash/game activities try to go fullscreen. */
private fun pinFreeformBounds(context: Context, packageName: String, bounds: Rect) {
    cancelPendingPinJobForPackage(packageName)
    val apply = { forceFreeformBounds(context, packageName, bounds, bringToFront = false) }
    FREEFORM_PIN_DELAYS_MS.forEach { delayMs ->
        if (delayMs <= 0L) {
            apply()
        } else {
            lateinit var pinJob: Job
            pinJob = freeformResizeScope.launch {
                try {
                    delay(delayMs)
                    if (!isActive) return@launch
                    apply()
                } finally {
                    pendingPinJobs.remove(packageName, pinJob)
                }
            }
            pendingPinJobs.put(packageName, pinJob)?.cancel()
        }
    }
}

internal fun forceFreeformBounds(
    context: Context,
    packageName: String,
    bounds: Rect,
    bringToFront: Boolean = false,
) {
    val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
    val taskId = findTaskIdForPackage(am, packageName)
    if (taskId == null) {
        Log.w("LauncherAppLaunch", "resizeTask: no task yet pkg=$packageName")
        return
    }
    forceFreeformBoundsByTaskId(context, taskId, bounds, bringToFront = bringToFront, label = packageName)
}

/**
 * Resize a known task. Prefer this for our own activities (same package as HOME)
 * so we never accidentally resize the launcher task.
 */
@Suppress("DEPRECATION")
internal fun forceFreeformBoundsByTaskId(
    context: Context,
    taskId: Int,
    bounds: Rect,
    bringToFront: Boolean = false,
    label: String = "task=$taskId",
) {
    if (Looper.myLooper() == Looper.getMainLooper()) {
        freeformResizeScope.launch {
            forceFreeformBoundsByTaskIdInternal(context, taskId, bounds, bringToFront, label)
        }
    } else {
        forceFreeformBoundsByTaskIdInternal(context, taskId, bounds, bringToFront, label)
    }
}

private fun forceFreeformBoundsByTaskIdInternal(
    context: Context,
    taskId: Int,
    bounds: Rect,
    bringToFront: Boolean = false,
    label: String = "task=$taskId",
): Boolean {
    val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
    val rect = Rect(bounds)
    val isHomeWindowingMode = LauncherAppConfigStore.experimentalHomeWindowingMode(context)

    var dclwmResized = false
    if (isHomeWindowingMode) {
        val startMs = SystemClock.elapsedRealtime()
        val wmRes = RootSvcWmBridge.restoreFreeformTask(context, taskId, rect)
        dclwmResized = wmRes.ok
        val elapsedMs = SystemClock.elapsedRealtime() - startMs
        if (dclwmResized) {
            Log.w("LauncherAppLaunch", "${wmRes.backend} ok task=$taskId label=$label bounds=$rect (${elapsedMs}ms)")
            LauncherNavLogger.logNavAction(
                action = "RESTORE_FREEFORM_DCLWM",
                source = label,
                decision = "backend=${wmRes.backend} taskId=$taskId bounds=${rect.toShortString()} size=${rect.width()}x${rect.height()}",
                result = "OK (${elapsedMs}ms)",
            )
        } else {
            val restoreError = wmRes.detail?.let { IllegalStateException(it) }
            Log.w("LauncherAppLaunch", "${wmRes.backend} failed task=$taskId label=$label: ${wmRes.detail}")
            LauncherNavLogger.logNavError(
                action = "RESTORE_FREEFORM_DCLWM",
                source = label,
                reason = "Failed (${wmRes.backend}) taskId=$taskId bounds=${rect.toShortString()} size=${rect.width()}x${rect.height()} (${elapsedMs}ms): ${wmRes.detail}",
                error = restoreError,
            )
        }
    } else if (LauncherAppConfigStore.experimentalHideAppsOnHome(context) || RootSvcWmBridge.isEnabled(context)) {
        val wmRes = RootSvcWmBridge.resizeTask(context, taskId, rect)
        dclwmResized = wmRes.ok
        if (dclwmResized) {
            Log.w("LauncherAppLaunch", "${wmRes.backend} ok task=$taskId label=$label bounds=$rect")
        }
    }

    if (!dclwmResized) {
        setTaskWindowingModeFreeform(am, taskId, toTop = bringToFront)
    } else if (bringToFront && !isHomeWindowingMode) {
        setTaskWindowingModeFreeform(am, taskId, toTop = true)
    }

    var fallbackResized = false
    if (!dclwmResized) {
        fallbackResized = runCatching {
            val method = cachedResizeTask3Method ?: error("resizeTask(int,Rect,int) unavailable")
            method.invoke(am, taskId, rect, RESIZE_MODE_SYSTEM)
            true
        }.recoverCatching {
            val method = cachedResizeTask2Method ?: error("resizeTask(int,Rect) unavailable")
            method.invoke(am, taskId, rect)
            true
        }.recoverCatching {
            // Proven on this HU: am task resize <id> L T R B
            val res = ShellExecutor.exec(
                listOf(
                    "am", "task", "resize",
                    taskId.toString(),
                    rect.left.toString(),
                    rect.top.toString(),
                    rect.right.toString(),
                    rect.bottom.toString(),
                ),
                timeoutMs = 2_000L,
            )
            if (!res.isSuccess) error("am task resize exit=${res.exitCode} timedOut=${res.timedOut} out=${res.output.trim()}")
            true
        }.onFailure {
            Log.w("LauncherAppLaunch", "resizeTask failed task=$taskId label=$label", it)
        }.getOrDefault(false)
        Log.w(
            "LauncherAppLaunch",
            "resizeTask ok=$fallbackResized task=$taskId label=$label bounds=$rect",
        )
    }

    if (bringToFront) {
        if (isHomeWindowingMode) {
            // Wait 80ms for WMS to update task bounds and window configuration in the background
            // before bringing the task to front, preventing the initial fullscreen flash.
            SystemClock.sleep(80L)
        }
        bringTaskToFrontInternal(am, taskId, rect)
    }
    return dclwmResized || fallbackResized
}

private fun bringTaskToFrontInternal(am: ActivityManager, taskId: Int, bounds: Rect) {
    runCatching {
        val options = ActivityOptions.makeBasic().setLaunchBounds(bounds)
        applyFreeformLaunchWindowingMode(options)
        val movedWithOptions = runCatching {
            val method = cachedMoveTaskToFrontBundleMethod ?: return@runCatching false
            method.invoke(am, taskId, 0, options.toBundle())
            true
        }.getOrDefault(false)

        if (!movedWithOptions) {
            am.moveTaskToFront(taskId, 0)
        }
    }.onFailure { Log.w("LauncherAppLaunch", "moveTaskToFront failed task=$taskId", it) }
}

private fun setTaskWindowingModeFreeform(am: ActivityManager, taskId: Int, toTop: Boolean = false) {
    val amDone = runCatching {
        val method = cachedAmSetTaskWindowingModeMethod ?: return@runCatching false
        method.invoke(am, taskId, WINDOWING_MODE_FREEFORM, toTop)
        true
    }.getOrDefault(false)
    if (amDone) return
    runCatching {
        val atm = cachedAtmInstance ?: return
        val method = cachedAtmSetTaskWindowingModeMethod ?: return
        method.invoke(atm, taskId, WINDOWING_MODE_FREEFORM, toTop)
    }
}

/**
 * Launch one of our own Activities into a freeform rect without recording the
 * launcher package in [FreeformLaunchRegistry] (that would confuse Home dismiss).
 */
internal fun launchOwnActivityInFreeformBounds(
    context: Context,
    intent: Intent,
    bounds: Rect,
    resolveTaskId: () -> Int?,
): Boolean {
    ensureFreeformImmersivePolicy(context)
    val launchIntent = Intent(intent).apply {
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or
            Intent.FLAG_ACTIVITY_MULTIPLE_TASK or
            Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT
    }
    val options = ActivityOptions.makeBasic().setLaunchBounds(bounds)
    applyFreeformLaunchWindowingMode(options)
    val activity = context.findLauncherActivity()
    val appCtx = context.applicationContext
    val targetBounds = Rect(bounds)
    return runCatching {
        (activity ?: context).startActivity(launchIntent, options.toBundle())
    }.onSuccess {
        Log.w("LauncherAppLaunch", "own freeform startActivity OK bounds=$targetBounds")
        val apply: () -> Unit = {
            val taskId = resolveTaskId()
            if (taskId != null) {
                forceFreeformBoundsByTaskId(appCtx, taskId, targetBounds, label = "own")
            } else {
                Log.w("LauncherAppLaunch", "own freeform: taskId not ready yet")
            }
        }
        apply()
        val handler = Handler(Looper.getMainLooper())
        handler.postDelayed(apply, 250L)
        handler.postDelayed(apply, 700L)
        handler.postDelayed(apply, 1400L)
    }.onFailure {
        Log.w("LauncherAppLaunch", "own freeform startActivity failed bounds=$targetBounds", it)
    }.isSuccess
}

/** @deprecated use [forceFreeformBounds] */
internal fun resizeRunningTaskToBounds(
    context: Context,
    packageName: String,
    bounds: Rect,
) = forceFreeformBounds(context, packageName, bounds)

@Suppress("DEPRECATION")
internal fun isAppProcessAlive(am: ActivityManager, packageName: String): Boolean {
    // 1. Fast in-memory check (if actively tracked/managed by launcher)
    if (LauncherActiveAppTracker.getKnownTaskId(packageName) != null) return true

    // 2. Hidden getAllStackInfos check (active AMS stacks)
    val inStacks = runCatching {
        activityManagerStackInfos().any { info ->
            stackInfoTopPackage(info) == packageName ||
                stackInfoTaskNames(info)?.any { it.startsWith("$packageName/") || it == packageName } == true
        }
    }.getOrDefault(false)
    if (inStacks) return true

    // 3. Fallback to runningAppProcesses
    return runCatching {
        val procs = am.runningAppProcesses ?: return false
        procs.any { proc ->
            proc.pkgList?.contains(packageName) == true ||
                proc.processName == packageName ||
                proc.processName?.startsWith("$packageName:") == true
        }
    }.getOrDefault(false)
}

@Suppress("DEPRECATION")
internal fun findTaskIdForPackage(am: ActivityManager, packageName: String): Int? {
    // 0. Prefer known taskId from active app tracker (fast in-memory, avoids ANR)
    LauncherActiveAppTracker.getKnownTaskId(packageName)?.let { return it }

    // 1. Prefer visible freeform stack via hidden getAllStackInfos (fast, in-memory, works for HOME).
    findTaskIdFromStackInfos(packageName)?.let { return it }

    // 2. Standard Android ActivityManager running tasks (fast IPC, no socket blocks).
    runCatching {
        am.getRunningTasks(32)?.firstOrNull { info ->
            info.topActivity?.packageName == packageName ||
                info.baseActivity?.packageName == packageName
        }?.id
    }.getOrNull()?.let { return it }

    // 3. Fallback to recent tasks ONLY if the app process is currently alive.
    // Tasks in recent tasks can persist long after the process is killed by the system;
    // bringing a dead task to front fails or hangs the launcher without launching the app.
    runCatching {
        if (!isAppProcessAlive(am, packageName)) return@runCatching null
        am.getRecentTasks(64, ActivityManager.RECENT_WITH_EXCLUDED)
            ?.firstOrNull { info ->
                val pkg = info.baseIntent?.component?.packageName
                    ?: info.baseIntent?.`package`
                    ?: info.topActivity?.packageName
                pkg == packageName
            }?.let { info ->
                info.persistentId.takeIf { it > 0 } ?: info.id
            }
    }.getOrNull()?.let { return it }

    // 4. dclwm client fallback: ONLY on background threads to avoid blocking UI thread / ANR.
    if (Looper.myLooper() != Looper.getMainLooper()) {
        runCatching {
            val client = DclwmClient()
            val tasks = client.list()
            for (task in tasks) {
                if (task.packageName == packageName) {
                    LauncherActiveAppTracker.recordKnownTaskId(packageName, task.id)
                    return task.id
                }
            }
        }
    }

    return null
}

/**
 * Walk ActivityManager.getService().getAllStackInfos() and pick the best task for [packageName].
 * Prefer visible stacks — OEM often keeps an invisible freeform task with correct bounds
 * while the user sees a default-sized visible one.
 */
private fun findTaskIdFromStackInfos(packageName: String): Int? {
    data class Hit(val taskId: Int, val visible: Boolean, val position: Int)
    val hits = mutableListOf<Hit>()
    for (info in activityManagerStackInfos()) {
        val visible = stackInfoVisible(info)
        val position = stackInfoPosition(info)
        val taskIds = stackInfoTaskIds(info) ?: continue
        val topPkg = stackInfoTopPackage(info)
        if (topPkg == packageName && taskIds.isNotEmpty()) {
            hits += Hit(taskIds[0], visible, position)
            continue
        }
        val taskNames = stackInfoTaskNames(info) ?: continue
        for (i in taskNames.indices) {
            val name = taskNames[i]
            if (name.startsWith("$packageName/") || name == packageName) {
                if (i < taskIds.size) hits += Hit(taskIds[i], visible, position)
            }
        }
    }
    if (hits.isEmpty()) return null
    return hits.sortedWith(compareByDescending<Hit> { it.visible }.thenByDescending { it.position })
        .first()
        .taskId
}

/** Visible freeform tasks that are not our own launcher (for overlay z-order demotion). */
internal fun listVisibleForeignFreeformTaskIds(launcherPackage: String): List<Int> =
    listForeignFreeformTaskIds(launcherPackage, visibleOnly = true)

/** All foreign freeform tasks (including after launcher was killed / reinstalled). */
internal fun listForeignFreeformTaskIds(
    launcherPackage: String,
    visibleOnly: Boolean = false,
): List<Int> {
    val out = linkedSetOf<Int>()
    val stacks = activityManagerStackInfos()
    for (info in stacks) {
        if (visibleOnly && !stackInfoVisible(info)) continue
        val topPkg = stackInfoTopPackage(info)
        if (topPkg == launcherPackage) continue
        val taskIds = stackInfoTaskIds(info) ?: continue
        val taskNames = stackInfoTaskNames(info)
        for (i in taskIds.indices) {
            val name = taskNames?.getOrNull(i).orEmpty()
            val pkg = name.substringBefore('/', missingDelimiterValue = topPkg.orEmpty())
            if (pkg == launcherPackage) continue
            out += taskIds[i]
        }
        if (taskIds.isNotEmpty() && topPkg != null && topPkg != launcherPackage) {
            out += taskIds[0]
        }
    }
    return out.toList()
}

internal val SYSTEM_PROTECTED_PACKAGES = setOf(
    "android",
    "com.android.systemui",
    "com.wt.launcher3",
    "com.android.launcher3",
    "com.autopai.system.settings",
    "com.google.android.inputmethod.latin",
)

private fun isPackageSafeToStop(context: Context, pkg: String): Boolean {
    val myPkg = context.packageName
    if (pkg.isBlank()) return false
    if (pkg == myPkg) return false
    if (pkg == DclwmProtocol.LAUNCHER_PACKAGE) return false
    if (pkg == RootSvcProtocol.PACKAGE) return false
    if (pkg in SYSTEM_PROTECTED_PACKAGES) return false
    if (pkg.startsWith("com.android.system")) return false
    return true
}

@Volatile private var dclwmWatcherJob: Job? = null
@Volatile private var lastDclwmEnsureFailedAtMs: Long = 0L
private val dclwmWatcherScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
private const val MAX_DCLWM_ATTEMPTS = 15
private const val MAX_DCLWM_ENSURE_ATTEMPTS = 2
private const val MAX_DCLWM_RECOVERY_ENSURE_ATTEMPTS = 3
private const val DCLWM_RECOVERY_ENSURE_RESET_CYCLES = 2
private const val DCLWM_ENSURE_FAILURE_COOLDOWN_MS = 5_000L
private const val DCLWM_RECOVERY_INITIAL_DELAY_MS = 10_000L
private const val DCLWM_RECOVERY_MAX_DELAY_MS = 30_000L

internal fun nextDclwmRecoveryDelayMs(recoveryAttempt: Int): Long {
    var delayMs = DCLWM_RECOVERY_INITIAL_DELAY_MS
    val steps = recoveryAttempt.coerceIn(0, 8)
    repeat(steps) {
        delayMs = (delayMs * 3L) / 2L
        if (delayMs >= DCLWM_RECOVERY_MAX_DELAY_MS) {
            return DCLWM_RECOVERY_MAX_DELAY_MS
        }
    }
    return delayMs.coerceAtMost(DCLWM_RECOVERY_MAX_DELAY_MS)
}

internal fun shouldLogRootSvcProbeStatus(previousStatus: String?, currentStatus: String): Boolean =
    previousStatus != currentStatus

internal fun ensureDclwmStartedWithCooldown(
    context: Context,
    cooldownMs: Long = DCLWM_ENSURE_FAILURE_COOLDOWN_MS,
    respectCooldown: Boolean = true,
    waitForBoot: Boolean = true,
): Boolean {
    val rootSvcProbe = RootSvcDclwmBridge.probe(context, waitForBoot = waitForBoot)
    if (rootSvcProbe.compatible) {
        lastDclwmEnsureFailedAtMs = 0L
        Log.i("LauncherAppLaunch", "Using shared rootsvc for dclwm: ${rootSvcProbe.detail}")
        return true
    }
    if (!rootSvcProbe.allowFallback) {
        throw IllegalStateException("rootsvc rejected dclwm integration: ${rootSvcProbe.detail}")
    }
    RootSvcClient.kick(context.applicationContext)

    if (DclwmStarter.isCurrentVersionRunning()) {
        lastDclwmEnsureFailedAtMs = 0L
        return false
    }
    if (!DclwmStarter.isStorageMounted()) {
        throw IllegalStateException("External storage is not mounted")
    }
    synchronized(vad.dashing.tbox.usbmount.RootOrchestrator.ROOT_LOCK) {
        val now = SystemClock.elapsedRealtime()
        val failedAt = lastDclwmEnsureFailedAtMs
        if (respectCooldown && failedAt > 0L && now - failedAt < cooldownMs) {
            throw IllegalStateException("dclwm ensure recently failed (${now - failedAt}ms ago)")
        }
        try {
            DclwmStarter.ensure(context.applicationContext)
            if (!DclwmStarter.isCurrentVersionRunning()) {
                throw IllegalStateException("dclwm is not running after Starter.ensure")
            }
            lastDclwmEnsureFailedAtMs = 0L
        } catch (t: Throwable) {
            lastDclwmEnsureFailedAtMs = SystemClock.elapsedRealtime()
            throw t
        }
    }
    return false
}

/**
 * Periodically checks if external storage is mounted (every 1s) and starts the dclwm daemon
 * as soon as storage is ready. After [MAX_DCLWM_ATTEMPTS] checks or [MAX_DCLWM_ENSURE_ATTEMPTS]
 * ensure failures, enters recovery mode with exponential backoff (10s..30s) so VD mode can
 * automatically re-arm if rootsvc or dclwm becomes available later.
 */
internal fun startDclwmStorageWatcher(context: Context) {
    val appCtx = context.applicationContext
    if (!LauncherAppConfigStore.isAnyDclwmRequired(appCtx)) return
    if (dclwmWatcherJob?.isActive == true) return

    dclwmWatcherJob = dclwmWatcherScope.launch {
        Log.i("LauncherAppLaunch", "Starting dclwm storage watcher (check every 1s, max $MAX_DCLWM_ATTEMPTS initial attempts)")
        var attempt = 0
        var ensureAttempts = 0
        var recoveryEnsureAttempts = 0
        var recoveryIdleCycles = 0
        var recoveryAttempt = 0
        var inRecoveryMode = false
        var lastLoggedProbeStatus: String? = null
        val maxTotalEnsureAttempts = MAX_DCLWM_ENSURE_ATTEMPTS + MAX_DCLWM_RECOVERY_ENSURE_ATTEMPTS

        fun enterRecoveryMode(reason: String) {
            if (inRecoveryMode) return
            inRecoveryMode = true
            Log.w("LauncherAppLaunch", "dclwm watcher entering recovery mode (reason=$reason)")
            vad.dashing.tbox.DclLogRecorder.log("DCLWM", "Watcher: entering recovery mode (reason=$reason, backoff retries enabled)")
            if (LauncherAppConfigStore.experimentalVirtualDisplayMode(appCtx)) {
                LauncherVirtualDisplayManager.onDclwmUnavailable(appCtx, reason = reason)
            }
        }

        while (isActive) {
            attempt++
            if (!LauncherAppConfigStore.isAnyDclwmRequired(appCtx)) {
                Log.i("LauncherAppLaunch", "dclwm watcher stopped: dclwm features are disabled")
                break
            }

            val rootSvcProbe = RootSvcDclwmBridge.probe(appCtx, waitForBoot = !inRecoveryMode && attempt == 1)
            if (rootSvcProbe.compatible) {
                val wasFallback = LauncherVirtualDisplayManager.isFreeformFallbackActive()
                val needsVdHealthCheck = inRecoveryMode ||
                    wasFallback ||
                    RootSvcDclwmBridge.isVdAgentUnhealthy()
                if (needsVdHealthCheck && LauncherAppConfigStore.experimentalVirtualDisplayMode(appCtx)) {
                    val vdResult = runCatching { RootSvcDclwmBridge.acquireVdAgent(appCtx) }
                    if (vdResult.isFailure) {
                        val errMsg = vdResult.exceptionOrNull()?.message ?: "unknown"
                        Log.w("LauncherAppLaunch", "rootsvc hello ok, but VdAgent is unhealthy; keeping fallback active: $errMsg")
                        vad.dashing.tbox.DclLogRecorder.log(
                            "DCLWM",
                            "Watcher: rootsvc hello ok but VdAgent unhealthy ($errMsg); keeping fallback active",
                        )
                        enterRecoveryMode("vd_agent_unhealthy:$errMsg")
                        delay(nextDclwmRecoveryDelayMs(recoveryAttempt++))
                        continue
                    }
                    LauncherVirtualDisplayManager.onVdBinderRegistered(
                        vdResult.getOrThrow(),
                        vad.dashing.dclwm.Protocol.VERSION,
                    )
                }
                val recoveredPrefix = if (inRecoveryMode || wasFallback) "recovered via " else ""
                Log.i("LauncherAppLaunch", "rootsvc is compatible (${recoveredPrefix}shared rootsvc), legacy dclwm will not be started: ${rootSvcProbe.detail}")
                vad.dashing.tbox.DclLogRecorder.log("DCLWM", "Using ${recoveredPrefix}shared rootsvc: ${rootSvcProbe.detail}")
                LauncherVirtualDisplayManager.onDclwmAvailable(
                    context = appCtx,
                    triggerProgramWindowAutoLaunch = wasFallback,
                )
                // Stage 2 may have run before the handshake completed; retry the theme sync now
                // that DAY_NIGHT_STATUS can be written through rootsvc's script.run.
                runCatching {
                    LauncherThemeState.syncThemeToSystem(appCtx)
                }.onFailure { error ->
                    Log.w("LauncherAppLaunch", "theme sync after rootsvc handshake failed", error)
                }
                break
            }

            val probeStatus = "allowFallback=${rootSvcProbe.allowFallback} detail=${rootSvcProbe.detail}"
            if (shouldLogRootSvcProbeStatus(lastLoggedProbeStatus, probeStatus)) {
                lastLoggedProbeStatus = probeStatus
                vad.dashing.tbox.DclLogRecorder.tryFlushMemoryBuffer(appCtx)
                vad.dashing.tbox.DclLogRecorder.log(
                    "DCLWM",
                    "Watcher: rootsvc probe incompatible ($probeStatus)",
                )
            }

            if (!rootSvcProbe.allowFallback) {
                Log.w("LauncherAppLaunch", "rootsvc integration rejected: ${rootSvcProbe.detail}")
                if (!inRecoveryMode && attempt >= MAX_DCLWM_ATTEMPTS) {
                    enterRecoveryMode("watcher_max_attempts")
                }
                val delayMs = if (inRecoveryMode) {
                    nextDclwmRecoveryDelayMs(recoveryAttempt++)
                } else {
                    1000L
                }
                delay(delayMs)
                continue
            }
            RootSvcClient.kick(appCtx, inRecoveryMode)

            if (DclwmStarter.isCurrentVersionRunning()) {
                val msg = if (inRecoveryMode) {
                    "dclwm v${vad.dashing.dclwm.Protocol.VERSION} recovered, storage watcher finished"
                } else {
                    "dclwm v${vad.dashing.dclwm.Protocol.VERSION} is already running, storage watcher finished"
                }
                Log.i("LauncherAppLaunch", msg)
                if (inRecoveryMode) {
                    vad.dashing.tbox.DclLogRecorder.log("DCLWM", "Watcher: $msg")
                }
                LauncherVirtualDisplayManager.onDclwmAvailable()
                break
            }

            if (inRecoveryMode && recoveryEnsureAttempts >= MAX_DCLWM_RECOVERY_ENSURE_ATTEMPTS) {
                recoveryIdleCycles++
                if (recoveryIdleCycles >= DCLWM_RECOVERY_ENSURE_RESET_CYCLES) {
                    recoveryIdleCycles = 0
                    recoveryEnsureAttempts = 0
                }
            }
            val canAttemptEnsure = if (!inRecoveryMode) {
                ensureAttempts < MAX_DCLWM_ENSURE_ATTEMPTS
            } else {
                recoveryEnsureAttempts < MAX_DCLWM_RECOVERY_ENSURE_ATTEMPTS
            }

            if (DclwmStarter.isStorageMounted() && canAttemptEnsure) {
                if (inRecoveryMode) {
                    recoveryEnsureAttempts++
                } else {
                    ensureAttempts++
                }
                val totalEnsure = ensureAttempts + recoveryEnsureAttempts
                vad.dashing.tbox.DclLogRecorder.tryFlushMemoryBuffer(appCtx)
                vad.dashing.tbox.DclLogRecorder.log("DCLWM", "Watcher: storage mounted (attempt $attempt, ensure $totalEnsure/$maxTotalEnsureAttempts, recovery=$inRecoveryMode), starting dclwm...")
                Log.i("LauncherAppLaunch", "dclwm watcher: external storage is ready (attempt $attempt, ensure $totalEnsure/$maxTotalEnsureAttempts, recovery=$inRecoveryMode), starting dclwm...")
                val started = runCatching {
                    ensureDclwmStartedWithCooldown(
                        appCtx,
                        respectCooldown = inRecoveryMode,
                        waitForBoot = false,
                    )
                    DclwmStarter.isCurrentVersionRunning()
                }.onFailure { err ->
                    Log.w("LauncherAppLaunch", "dclwm watcher Starter.ensure failed (ensure $totalEnsure/$maxTotalEnsureAttempts, recovery=$inRecoveryMode): ${err.message}")
                    vad.dashing.tbox.DclLogRecorder.log("DCLWM", "Watcher: Starter.ensure failed: ${err.message}")
                }.getOrDefault(false)

                if (started) {
                    Log.i("LauncherAppLaunch", "dclwm daemon successfully started by storage watcher (attempt $attempt, recovery=$inRecoveryMode)")
                    vad.dashing.tbox.DclLogRecorder.log("DCLWM", "Watcher: dclwm daemon successfully started (attempt $attempt, recovery=$inRecoveryMode)")
                    LauncherVirtualDisplayManager.onDclwmAvailable()
                    break
                }

                if (!inRecoveryMode && ensureAttempts >= MAX_DCLWM_ENSURE_ATTEMPTS) {
                    enterRecoveryMode("watcher_ensure_failed")
                }
            } else if (!DclwmStarter.isStorageMounted()) {
                Log.d("LauncherAppLaunch", "dclwm watcher: storage not mounted yet (state=${Environment.getExternalStorageState()}), attempt $attempt, recovery=$inRecoveryMode")
            }

            if (!inRecoveryMode && attempt >= MAX_DCLWM_ATTEMPTS) {
                enterRecoveryMode("watcher_max_attempts")
            }

            val delayMs = if (inRecoveryMode) {
                nextDclwmRecoveryDelayMs(recoveryAttempt++)
            } else {
                1000L
            }
            delay(delayMs)
        }
    }
}

internal fun stopDclwmStorageWatcher() {
    dclwmWatcherJob?.cancel()
    dclwmWatcherJob = null
}

internal fun stopDclwmStorageWatcherIfUnused(context: Context) {
    if (!LauncherAppConfigStore.isAnyDclwmRequired(context)) {
        stopDclwmStorageWatcher()
    }
}

@Volatile private var activeMinimizeJob: Job? = null
private val minimizeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
private val dismissScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

@Volatile
private var launchingPackage: String? = null
@Volatile
private var launchingPackageUntilMs: Long = 0L

internal fun markPackageLaunching(packageName: String, windowMs: Long = 1500L) {
    launchingPackage = packageName
    launchingPackageUntilMs = SystemClock.uptimeMillis() + windowMs
}

internal fun clearLaunchingPackage() {
    launchingPackage = null
    launchingPackageUntilMs = 0L
    cancelPendingDeferredLaunches()
    cancelPendingPinJobs()
}

internal fun isPackageCurrentlyLaunching(packageName: String): Boolean {
    if (launchingPackage != packageName) return false
    return SystemClock.uptimeMillis() < launchingPackageUntilMs
}

internal fun cancelPendingMinimizeTasks() {
    activeMinimizeJob?.cancel()
    activeMinimizeJob = null
}

/**
 * Hide foreign app windows by moving their stacks off-screen (2000,2000-2200,2200)
 * via dclwm root helper, keeping them alive in the background (audio & navigation continue).
 */
internal fun minimizeForeignFreeformTasksViaDclwm(
    context: Context,
    source: String = "unknown",
    isActiveCheck: () -> Boolean = { true },
): Boolean = minimizeForeignFreeformTasksViaDclwmDetailed(context, source, isActiveCheck) != null

internal fun minimizeForeignFreeformTasksViaDclwmDetailed(
    context: Context,
    source: String = "unknown",
    isActiveCheck: () -> Boolean = { true },
): String? {
    val appCtx = context.applicationContext
    val useRootSvc = RootSvcWmBridge.isEnabled(appCtx)
    val client = if (useRootSvc) null else DclwmClient()
    val tasks = if (useRootSvc) {
        runCatching { RootSvcWmBridge.listTasks(appCtx) }.getOrNull() ?: return null
    } else {
        runCatching {
            client!!.list()
        }.recoverCatching { err ->
            Log.w("LauncherAppLaunch", "dclwm client.list() failed: ${err.message}, checking rootsvc before legacy fallback")
            ensureDclwmStartedWithCooldown(context, respectCooldown = false)
            client!!.list()
        }.getOrNull() ?: return null
    }

    val ownPackages = setOf(appCtx.packageName, DclwmProtocol.LAUNCHER_PACKAGE, RootSvcProtocol.PACKAGE)
    val launcherStackIds = if (useRootSvc) collectLauncherStackIds(tasks, ownPackages) else emptySet()
    var minimizedCount = 0
    val usedBackends = linkedSetOf<String>()
    for (task in tasks) {
        if (!isActiveCheck()) return null
        if (task.packageName in ownPackages) continue
        if (LauncherVirtualDisplayManager.isProgramWindowDisplay(task.displayId)) continue
        if (task.packageName in SYSTEM_PROTECTED_PACKAGES) continue
        if (useRootSvc && task.stackId > 0 && task.stackId in launcherStackIds) continue
        if (isPackageCurrentlyLaunching(task.packageName)) {
            Log.w("LauncherAppLaunch", "minimize: skipping launching package ${task.packageName}")
            continue
        }
        if (task.left >= DclwmProtocol.OFF_LEFT || task.top >= DclwmProtocol.OFF_TOP) continue
        if (useRootSvc) {
            val res = RootSvcWmBridge.minimizeTask(appCtx, task.id)
            if (res.ok) {
                minimizedCount++
                usedBackends += res.backend
                LauncherActiveAppTracker.recordKnownTaskId(task.packageName, task.id)
                if (isYandexNavigationPackage(task.packageName)) {
                    YandexNavWindowTracker.onWindowMinimized(task.packageName)
                }
                Log.w("LauncherAppLaunch", "wm minimize (${res.backend}) id=${task.id} pkg=${task.packageName}")
            } else {
                Log.w("LauncherAppLaunch", "wm minimize failed (${res.backend}) id=${task.id} pkg=${task.packageName}: ${res.detail}")
            }
        } else {
            runCatching {
                client!!.minimize(task.id)
                minimizedCount++
                usedBackends += "dclwm:minimize"
                LauncherActiveAppTracker.recordKnownTaskId(task.packageName, task.id)
                if (isYandexNavigationPackage(task.packageName)) {
                    YandexNavWindowTracker.onWindowMinimized(task.packageName)
                }
                Log.w("LauncherAppLaunch", "dclwm minimized task id=${task.id} pkg=${task.packageName}")
            }.onFailure { err ->
                Log.w("LauncherAppLaunch", "dclwm minimize failed for task id=${task.id} pkg=${task.packageName}", err)
            }
        }
    }
    val backendSummary = if (usedBackends.isEmpty()) {
        if (useRootSvc) "rootsvc:none" else "dclwm:none"
    } else {
        usedBackends.joinToString(",")
    }
    Log.w("LauncherAppLaunch", "minimize complete: minimized $minimizedCount tasks (source=$source, useRootSvc=$useRootSvc, backend=$backendSummary)")
    return "Successfully minimized $minimizedCount foreign tasks off-screen (backend=$backendSummary)"
}

/**
 * Move foreign app tasks to the background (moveTaskToBack)
 * via dclwm root helper, keeping them alive in the background.
 */
internal fun moveForeignFreeformTasksToBackViaDclwm(
    context: Context,
    source: String = "unknown",
    isActiveCheck: () -> Boolean = { true },
): Boolean {
    val appCtx = context.applicationContext
    val useRootSvc = RootSvcWmBridge.isEnabled(appCtx)
    val client = if (useRootSvc) null else DclwmClient()
    val tasks = if (useRootSvc) {
        runCatching { RootSvcWmBridge.listTasks(appCtx) }.getOrNull() ?: return false
    } else {
        runCatching {
            client!!.list()
        }.recoverCatching { err ->
            Log.w("LauncherAppLaunch", "dclwm client.list() failed: ${err.message}, checking rootsvc before legacy fallback")
            ensureDclwmStartedWithCooldown(context, respectCooldown = false)
            client!!.list()
        }.getOrNull() ?: return false
    }

    val ownPackages = setOf(appCtx.packageName, DclwmProtocol.LAUNCHER_PACKAGE, RootSvcProtocol.PACKAGE)
    val launcherStackIds = if (useRootSvc) collectLauncherStackIds(tasks, ownPackages) else emptySet()
    var movedCount = 0
    for (task in tasks) {
        if (!isActiveCheck()) return false
        if (task.packageName in ownPackages) continue
        if (!isPackageSafeToStop(appCtx, task.packageName)) continue
        if (LauncherVirtualDisplayManager.isProgramWindowDisplay(task.displayId)) continue
        if (useRootSvc && task.stackId > 0 && task.stackId in launcherStackIds) continue
        if (isPackageCurrentlyLaunching(task.packageName)) {
            Log.w("LauncherAppLaunch", "dclwm moveTaskToBack: skipping launching package ${task.packageName}")
            continue
        }
        if (useRootSvc) {
            val res = RootSvcWmBridge.moveTaskToBack(appCtx, task.id)
            if (res.ok) {
                movedCount++
                LauncherActiveAppTracker.recordKnownTaskId(task.packageName, task.id)
                if (isYandexNavigationPackage(task.packageName)) {
                    YandexNavWindowTracker.onWindowMinimized(task.packageName)
                }
                Log.w("LauncherAppLaunch", "wm moveTaskToBack (${res.backend}) id=${task.id} pkg=${task.packageName}")
            } else {
                Log.w("LauncherAppLaunch", "wm moveTaskToBack failed (${res.backend}) id=${task.id} pkg=${task.packageName}: ${res.detail}")
            }
        } else {
            runCatching {
                client!!.moveTaskToBack(task.id)
                movedCount++
                LauncherActiveAppTracker.recordKnownTaskId(task.packageName, task.id)
                if (isYandexNavigationPackage(task.packageName)) {
                    YandexNavWindowTracker.onWindowMinimized(task.packageName)
                }
                Log.w("LauncherAppLaunch", "dclwm moved task to back id=${task.id} pkg=${task.packageName}")
            }.onFailure { err ->
                Log.w("LauncherAppLaunch", "dclwm moveTaskToBack failed for task id=${task.id} pkg=${task.packageName}", err)
            }
        }
    }
    Log.w("LauncherAppLaunch", "dclwm moveTaskToBack complete: moved $movedCount tasks (source=$source, useRootSvc=$useRootSvc)")
    return true
}

internal fun selectTasksToSwitchToFullscreen(
    tasks: List<DclwmWindowTask>,
    launcherPackage: String,
    protectedPackages: Set<String>,
    isLaunching: (String) -> Boolean,
): List<DclwmWindowTask> {
    return tasks.filter { task ->
        task.packageName != launcherPackage &&
            task.packageName !in protectedPackages &&
            !isLaunching(task.packageName) &&
            !task.mode.equals("fullscreen", ignoreCase = true)
    }
}

/**
 * Switch foreign app tasks from Freeform to Fullscreen (windowingMode = 1)
 * via dclwm root helper, so the fullscreen launcher naturally draws over them.
 * Returns summary string on success, or null on dclwm failure.
 */
internal fun switchForeignFreeformTasksToFullscreenViaDclwm(
    context: Context,
    source: String = "unknown",
    isActiveCheck: () -> Boolean = { true },
): Boolean {
    return switchForeignFreeformTasksToFullscreenViaDclwmDetailed(context, source, isActiveCheck) != null
}

private fun switchForeignFreeformTasksToFullscreenViaDclwmDetailed(
    context: Context,
    source: String = "unknown",
    isActiveCheck: () -> Boolean = { true },
): String? {
    val startMs = SystemClock.elapsedRealtime()
    val appCtx = context.applicationContext
    val useRootSvc = RootSvcWmBridge.isEnabled(appCtx)
    val client = if (useRootSvc) null else DclwmClient()
    val tasks = if (useRootSvc) {
        runCatching { RootSvcWmBridge.listTasks(appCtx) }.getOrNull() ?: return null
    } else {
        runCatching {
            client!!.list()
        }.recoverCatching { err ->
            Log.w("LauncherAppLaunch", "dclwm client.list() failed: ${err.message}, checking rootsvc before legacy fallback")
            ensureDclwmStartedWithCooldown(context, respectCooldown = false)
            client!!.list()
        }.getOrNull() ?: return null
    }

    if (!isActiveCheck()) return null

    val ownPackages = setOf(appCtx.packageName, DclwmProtocol.LAUNCHER_PACKAGE, RootSvcProtocol.PACKAGE)
    val launcherStackIds = if (useRootSvc) collectLauncherStackIds(tasks, ownPackages) else emptySet()
    for (task in tasks) {
        if (task.packageName in ownPackages) continue
        if (task.packageName in SYSTEM_PROTECTED_PACKAGES) continue
        LauncherActiveAppTracker.recordKnownTaskId(task.packageName, task.id)
    }

    val targets = selectTasksToSwitchToFullscreen(
        tasks = tasks,
        launcherPackage = DclwmProtocol.LAUNCHER_PACKAGE,
        protectedPackages = SYSTEM_PROTECTED_PACKAGES,
        isLaunching = ::isPackageCurrentlyLaunching,
    ).filter { task ->
        !(useRootSvc && task.stackId > 0 && task.stackId in launcherStackIds) &&
            !LauncherVirtualDisplayManager.isProgramWindowDisplay(task.displayId)
    }
    if (targets.isEmpty()) {
        val elapsedMs = SystemClock.elapsedRealtime() - startMs
        Log.w("LauncherAppLaunch", "setWindowingMode complete: no non-fullscreen tasks (${elapsedMs}ms, source=$source)")
        return "No non-fullscreen foreign tasks to switch (${elapsedMs}ms)"
    }

    if (!isActiveCheck()) return null
    val switchedCount = if (useRootSvc) {
        var switched = 0
        for (task in targets) {
            if (!isActiveCheck()) return null
            val res = RootSvcWmBridge.setWindowingMode(appCtx, task.id, 1)
            if (res.ok) {
                switched++
                if (isYandexNavigationPackage(task.packageName)) {
                    YandexNavWindowTracker.onWindowMinimized(task.packageName)
                }
                Log.w("LauncherAppLaunch", "wm switched task to fullscreen (${res.backend}) id=${task.id} pkg=${task.packageName}")
            } else {
                Log.w("LauncherAppLaunch", "wm setWindowingMode failed (${res.backend}) id=${task.id} pkg=${task.packageName}: ${res.detail}")
            }
        }
        if (switched == 0) return null
        switched
    } else {
        val targetIds = targets.map { it.id }
        runCatching {
            // 1 = WINDOWING_MODE_FULLSCREEN (single batched socket roundtrip)
            client!!.setWindowingModeBatch(targetIds, 1)
        }.onFailure { err ->
            Log.w("LauncherAppLaunch", "dclwm setWindowingModeBatch failed for ids=$targetIds", err)
        }.getOrNull() ?: return null
    }

    if (!useRootSvc) {
        for (task in targets) {
            if (isYandexNavigationPackage(task.packageName)) {
                YandexNavWindowTracker.onWindowMinimized(task.packageName)
            }
            Log.w("LauncherAppLaunch", "dclwm switched task to fullscreen id=${task.id} pkg=${task.packageName}")
        }
    }
    val elapsedMs = SystemClock.elapsedRealtime() - startMs
    val backend = if (useRootSvc) "wm" else "dclwm"
    Log.w("LauncherAppLaunch", "$backend setWindowingMode complete: switched $switchedCount/${targets.size} tasks (${elapsedMs}ms, source=$source)")
    return "Switched $switchedCount/${targets.size} foreign tasks to fullscreen via $backend (${elapsedMs}ms)"
}

/**
 * Hide/minimize freeform, full-width, or split windows when Home is pressed.
 * Moves foreign app tasks to the background (moveTaskToBack / moveTaskBackwards)
 * WITHOUT force-stopping them, so apps continue running in the background.
 */
internal fun minimizeForeignFreeformTasks(
    context: Context,
    onComplete: () -> Unit = {},
    source: String = "unknown",
) {
    cancelPendingSplitRightLaunch()
    cancelPendingDeferredLaunches()
    cancelPendingPinJobs()
    val appCtx = context.applicationContext
    val launcherPackage = appCtx.packageName
    val tracked = FreeformLaunchRegistry.snapshot()
    val stateBefore = LauncherNavLogger.captureCurrentState(context)

    activeMinimizeJob?.cancel()
    activeMinimizeJob = minimizeScope.launch {
        if (!isActive) return@launch
        val activeCheck: () -> Boolean = { isActive }
        runCatching {
            if (LauncherAppConfigStore.experimentalHomeWindowingMode(appCtx)) {
                val dclwmSummary = runCatching {
                    switchForeignFreeformTasksToFullscreenViaDclwmDetailed(appCtx, source, activeCheck)
                }.getOrNull()

                if (!isActive) return@launch

                if (dclwmSummary != null) {
                    LauncherNavLogger.logNavAction(
                        action = "SET_WINDOWING_MODE_DCLWM",
                        source = source,
                        stateBefore = stateBefore,
                        result = dclwmSummary,
                    )
                    withContext(Dispatchers.Main) {
                        onComplete()
                    }
                    return@launch
                }
                Log.w("LauncherAppLaunch", "dclwm setWindowingMode failed or returned false, falling back to legacy cleanup")
            } else if (LauncherAppConfigStore.experimentalHomeMoveTaskToBack(appCtx)) {
                val dclwmOk = runCatching {
                    moveForeignFreeformTasksToBackViaDclwm(appCtx, source, activeCheck)
                }.getOrDefault(false)

                if (!isActive) return@launch

                if (dclwmOk) {
                    LauncherNavLogger.logNavAction(
                        action = "MOVE_TASK_TO_BACK_DCLWM",
                        source = source,
                        stateBefore = stateBefore,
                        result = "Successfully moved foreign tasks to back",
                    )
                    withContext(Dispatchers.Main) {
                        onComplete()
                    }
                    return@launch
                }
                Log.w("LauncherAppLaunch", "dclwm moveTaskToBack failed or returned false, falling back to legacy cleanup")
            } else if (LauncherAppConfigStore.experimentalHideAppsOnHome(appCtx)) {
                val dclwmSummary = runCatching {
                    minimizeForeignFreeformTasksViaDclwmDetailed(appCtx, source, activeCheck)
                }.getOrNull()

                if (!isActive) return@launch

                if (dclwmSummary != null) {
                    LauncherNavLogger.logNavAction(
                        action = "MINIMIZE_APPS_DCLWM",
                        source = source,
                        stateBefore = stateBefore,
                        result = dclwmSummary,
                    )
                    withContext(Dispatchers.Main) {
                        onComplete()
                    }
                    return@launch
                }
                Log.w("LauncherAppLaunch", "dclwm minimize failed or returned false, falling back to legacy cleanup")
            }

            if (!isActive) return@launch

            val foreignTaskIds = listForeignFreeformTaskIds(launcherPackage, visibleOnly = false)
            if (foreignTaskIds.isEmpty() && tracked.isEmpty()) {
                LauncherNavLogger.logNavAction(
                    action = "MINIMIZE_APPS",
                    source = source,
                    stateBefore = stateBefore,
                    result = "Skipped minimize: no foreign tasks or tracked packages",
                )
                withContext(Dispatchers.Main) {
                    onComplete()
                }
                return@launch
            }

            if (!isActive) return@launch

            val am = appCtx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val taskIdsToMinimize = mutableSetOf<Int>()
            taskIdsToMinimize += foreignTaskIds

            for (pkg in tracked) {
                if (!isActive) return@launch
                if (isPackageCurrentlyLaunching(pkg)) continue
                findTaskIdForPackage(am, pkg)?.let { taskId ->
                    taskIdsToMinimize += taskId
                }
            }

            LauncherNavLogger.logNavAction(
                action = "MINIMIZE_APPS",
                source = source,
                stateBefore = stateBefore,
                decision = "Minimizing foreign taskIds=[${taskIdsToMinimize.joinToString()}], trackedPkgs=[${tracked.joinToString()}]",
            )

            if (taskIdsToMinimize.isEmpty()) {
                Log.w("LauncherAppLaunch", "minimizeForeignFreeformTasks: no foreign taskIds found, skipping shell fallback")
                LauncherNavLogger.logNavAction(
                    action = "MINIMIZE_APPS",
                    source = source,
                    stateBefore = stateBefore,
                    result = "Removed taskIds count=0, skipped shell fallback (no tasks)",
                )
                withContext(Dispatchers.Main) {
                    onComplete()
                }
                return@launch
            }

            for (taskId in taskIdsToMinimize) {
                runCatching {
                    @Suppress("DEPRECATION")
                    val taskInfo = am.getRunningTasks(32)?.firstOrNull { it.id == taskId }
                    val pkg = taskInfo?.topActivity?.packageName ?: taskInfo?.baseActivity?.packageName
                    if (pkg == launcherPackage) return@runCatching

                    val freeform = isTaskInFreeformMode(taskId)
                    val success = removeTaskId(am, taskId)
                    if (pkg != null) FreeformLaunchRegistry.remove(pkg)

                    Log.w("LauncherAppLaunch", "minimize foreign task=$taskId pkg=$pkg freeform=$freeform completed success=$success")
                    LauncherNavLogger.logNavAction(
                        action = "REMOVE_TASK",
                        source = source,
                        decision = "removeTaskId task=$taskId pkg=$pkg",
                        result = "success=$success",
                    )
                }.onFailure { err ->
                    Log.w("LauncherAppLaunch", "minimize foreign task=$taskId failed: ${err.message}")
                    LauncherNavLogger.logNavError("REMOVE_TASK", source, "Failed removing task=$taskId", err)
                }
            }

            // Shell stack dismiss for OEM HU freeform / split / embedded stacks
            val useRootSvc = RootSvcWmBridge.isEnabled(appCtx)
            val launcherStackIds = if (useRootSvc) {
                runCatching {
                    val ownPackages = setOf(launcherPackage, DclwmProtocol.LAUNCHER_PACKAGE, RootSvcProtocol.PACKAGE)
                    collectLauncherStackIds(RootSvcWmBridge.listTasks(appCtx), ownPackages)
                }.getOrDefault(emptySet())
            } else {
                emptySet()
            }
            val removed = LauncherAmStackShell.dismissForeign(
                launcherPackage = launcherPackage,
                packages = tracked,
                protectedStackIds = launcherStackIds,
            )
            LauncherNavLogger.logNavAction(
                action = "MINIMIZE_APPS",
                source = source,
                stateBefore = stateBefore,
                result = "Removed taskIds count=${taskIdsToMinimize.size}, shell removed stacks count=$removed",
            )
        }.onFailure { err ->
            Log.w("LauncherAppLaunch", "minimizeForeignFreeformTasks failed", err)
            LauncherNavLogger.logNavError("MINIMIZE_APPS", source, "Failed minimizing foreign freeform tasks", err, stateBefore)
        }
        withContext(Dispatchers.Main) {
            onComplete()
        }
    }
}

/**
 * Hide/dismiss freeform, full-width, or split windows left above the desktop.
 * When the experimental root-service toggle is enabled, closes tasks via rootsvc `wm.*` / `dclwm`
 * with launcher-stack protection before releasing empty VDs; otherwise uses the classic `HEAD` flow.
 */
internal fun dismissForeignFreeformTasks(
    context: Context,
    onComplete: () -> Unit = {},
    source: String = "unknown",
) {
    if (AssistantTrainingRecorder.isRecording) {
        AssistantTrainingRecorder.record(
            LearnedAction.NavAction(LearnedAction.NAV_CLOSE_APPS),
        )
    }
    cancelPendingSplitRightLaunch()
    val appCtx = context.applicationContext
    val useRootSvc = RootSvcWmBridge.isEnabled(appCtx)
    val launcherPackage = appCtx.packageName
    val virtualDisplayPackages = LauncherVirtualDisplayManager.activePackagesSnapshot()
    val tracked = FreeformLaunchRegistry.snapshot() + virtualDisplayPackages
    val stateBefore = LauncherNavLogger.captureCurrentState(context)
    if (useRootSvc) {
        cancelPendingDeferredLaunches()
        cancelPendingPinJobs()
    }
    LauncherActiveAppTracker.clearAll()
    FreeformLaunchRegistry.clear()
    if (virtualDisplayPackages.isNotEmpty() || LauncherVirtualDisplayManager.hasVisibleDisplays()) {
        LauncherVirtualDisplayManager.hideAll(
            source = source,
            pauseDisplays = !useRootSvc,
        )
    }

    // Show desktop overlay immediately on click
    LauncherRightPanelOverlayWindow.show(context)

    if (!useRootSvc) {
        dismissScope.launch {
            runCatching {
                val am = appCtx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
                val packagesToStop = mutableSetOf<String>()
                packagesToStop += tracked

                // Collect packages from visible foreign tasks
                for (taskId in listForeignFreeformTaskIds(launcherPackage, visibleOnly = true)) {
                    runCatching {
                        @Suppress("DEPRECATION")
                        am.getRunningTasks(32)?.firstOrNull { it.id == taskId }?.let { taskInfo ->
                            val pkg = taskInfo.topActivity?.packageName ?: taskInfo.baseActivity?.packageName
                            if (!pkg.isNullOrBlank()) packagesToStop += pkg
                        }
                    }
                }

                LauncherNavLogger.logNavAction(
                    action = "CLOSE_APPS",
                    source = source,
                    stateBefore = stateBefore,
                    decision = "Closing foreign packages=[${packagesToStop.joinToString()}]",
                )

                for (pkg in packagesToStop) {
                    if (!isPackageSafeToStop(appCtx, pkg)) {
                        LauncherNavLogger.logNavAction(
                            action = "CLOSE_APPS",
                            source = source,
                            decision = "Skipped force-stop for protected system/launcher package: $pkg",
                        )
                        continue
                    }

                    val forceStopOk = if (isPackageSafeToForceStop(appCtx, pkg)) {
                        // Force-stop the package via bounded ShellExecutor
                        val res = ShellExecutor.exec(listOf("am", "force-stop", pkg), timeoutMs = 2_000L)
                        Log.w(
                            "LauncherAppLaunch",
                            "am force-stop $pkg completed ok=${res.isSuccess} exit=${res.exitCode} timedOut=${res.timedOut}",
                        )
                        res.isSuccess
                    } else {
                        LauncherNavLogger.logNavAction(
                            action = "CLOSE_APPS",
                            source = source,
                            decision = "Skipped force-stop for protected system/shared-uid package: $pkg",
                        )
                        Log.w(
                            "LauncherAppLaunch",
                            "am force-stop $pkg skipped: protected system/shared-uid package",
                        )
                        false
                    }

                    val taskId = findTaskIdForPackage(am, pkg)
                    var removedTaskOk = false
                    if (taskId != null) {
                        removedTaskOk = removeTaskId(am, taskId)
                    }

                    LauncherNavLogger.logNavAction(
                        action = "CLOSE_APP_PKG",
                        source = source,
                        decision = "force-stop pkg=$pkg (taskId=$taskId)",
                        result = "am force-stop ok=$forceStopOk, removeTask ok=$removedTaskOk",
                    )
                }

                // Shell fallback: am stack remove
                val removedStacks = LauncherAmStackShell.dismissForeign(launcherPackage, tracked + packagesToStop)
                if (LauncherAppConfigStore.experimentalHideAppsOnHome(appCtx)) {
                    runCatching {
                        val client = DclwmClient()
                        val tasks = client.list()
                        for (task in tasks) {
                            if (task.packageName != launcherPackage && task.packageName !in SYSTEM_PROTECTED_PACKAGES) {
                                runCatching { client.dismiss(task.id) }
                            }
                        }
                    }
                }
                LauncherNavLogger.logNavAction(
                    action = "CLOSE_APPS",
                    source = source,
                    stateBefore = stateBefore,
                    result = "Closed packages count=${packagesToStop.size}, shell removed stacks count=$removedStacks",
                )
            }.onFailure { err ->
                Log.w("LauncherAppLaunch", "dismissForeignFreeform failed", err)
                LauncherNavLogger.logNavError("CLOSE_APPS", source, "Failed dismissing foreign freeform tasks", err, stateBefore)
            }
            if (LauncherVirtualDisplayManager.isOneAppPerDisplayEnabled(appCtx)) {
                LauncherVirtualDisplayManager.releaseAll()
            }
            LauncherVirtualDisplayManager.closeProgramWindowSessionsAfterCloseAll()
            withContext(Dispatchers.Main) {
                onComplete()
            }
        }
        return
    }

    dismissScope.launch {
        runCatching {
            val ownPackages = setOf(launcherPackage, DclwmProtocol.LAUNCHER_PACKAGE, RootSvcProtocol.PACKAGE)
            val initialTasks = runCatching { RootSvcWmBridge.listTasks(appCtx) }.getOrNull()
            val launcherStackIds = initialTasks?.let { collectLauncherStackIds(it, ownPackages) }.orEmpty()
            val am = appCtx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val packagesToStop = linkedSetOf<String>()

            tracked.filterTo(packagesToStop) { isPackageSafeToStop(appCtx, it) }
            initialTasks?.let { tasks ->
                selectForeignTasksToDismiss(tasks, ownPackages, launcherStackIds)
                    .mapTo(packagesToStop) { it.packageName }
            }
            for (taskId in listForeignFreeformTaskIds(launcherPackage, visibleOnly = false)) {
                runCatching {
                    @Suppress("DEPRECATION")
                    am.getRunningTasks(32)?.firstOrNull { it.id == taskId }?.let { taskInfo ->
                        val pkg = taskInfo.topActivity?.packageName ?: taskInfo.baseActivity?.packageName
                        if (!pkg.isNullOrBlank() && isPackageSafeToStop(appCtx, pkg)) {
                            packagesToStop += pkg
                        }
                    }
                }
            }

            LauncherNavLogger.logNavAction(
                action = "CLOSE_APPS",
                source = source,
                stateBefore = stateBefore,
                decision = "Closing foreign packages=[${packagesToStop.joinToString()}] via rootsvc (launcherStacks=$launcherStackIds)",
            )

            val tasksByPackage = initialTasks.orEmpty().groupBy { it.packageName }
            for (pkg in packagesToStop) {
                if (!isPackageSafeToStop(appCtx, pkg)) {
                    LauncherNavLogger.logNavAction(
                        action = "CLOSE_APPS",
                        source = source,
                        decision = "Skipped force-stop for protected system/launcher package: $pkg",
                    )
                    continue
                }

                val canForceStop = isPackageSafeToForceStop(appCtx, pkg)
                val stopRes = if (canForceStop) {
                    RootSvcWmBridge.forceStopPackage(appCtx, pkg)
                } else {
                    RootSvcWmResult(
                        ok = false,
                        backend = "protected",
                        detail = "skipped system/shared-uid package: $pkg",
                    )
                }
                var amFallbackOk = false
                if (!stopRes.ok && stopRes.backend != "protected") {
                    amFallbackOk = ShellExecutor.exec(listOf("am", "force-stop", pkg), timeoutMs = 2_000L).isSuccess
                }

                val matchingTasks = tasksByPackage[pkg].orEmpty().filter {
                    it.stackId <= 0 || it.stackId !in launcherStackIds
                }
                for (task in matchingTasks) {
                    RootSvcWmBridge.dismissTask(appCtx, task.id)
                }

                val taskId = findTaskIdForPackage(am, pkg)
                val removedTaskOk = if (taskId != null) removeTaskId(am, taskId) else false

                LauncherNavLogger.logNavAction(
                    action = "CLOSE_APP_PKG",
                    source = source,
                    decision = "force-stop pkg=$pkg (taskId=$taskId)",
                    result = "forceStopBackend=${stopRes.backend} ok=${stopRes.ok}, amFallbackOk=$amFallbackOk, removeTask ok=$removedTaskOk",
                )
            }

            val remainingTasks = runCatching { RootSvcWmBridge.listTasks(appCtx) }.getOrNull()
            if (remainingTasks != null) {
                val remainingLauncherStacks = collectLauncherStackIds(remainingTasks, ownPackages)
                for (task in selectForeignTasksToDismiss(remainingTasks, ownPackages, remainingLauncherStacks)) {
                    if (task.packageName in packagesToStop || task.visible || task.displayId > 0) {
                        if (isPackageSafeToForceStop(appCtx, task.packageName)) {
                            val stopRes = RootSvcWmBridge.forceStopPackage(appCtx, task.packageName)
                            if (!stopRes.ok && stopRes.backend != "protected") {
                                ShellExecutor.exec(listOf("am", "force-stop", task.packageName), timeoutMs = 2_000L)
                            }
                        } else {
                            Log.w(
                                "LauncherAppLaunch",
                                "Close All: skipped force-stop for protected system/shared-uid package=${task.packageName}",
                            )
                        }
                        RootSvcWmBridge.dismissTask(appCtx, task.id)
                    }
                }
            }

            val removedStacks = LauncherAmStackShell.dismissForeign(
                launcherPackage = launcherPackage,
                packages = tracked + packagesToStop,
                protectedStackIds = launcherStackIds,
            )

            val finalTasks = runCatching { RootSvcWmBridge.listTasks(appCtx) }.getOrNull()
            if (LauncherVirtualDisplayManager.isOneAppPerDisplayEnabled(appCtx)) {
                if (finalTasks != null) {
                    LauncherVirtualDisplayManager.releaseDisplaysWithoutForeignTasks(finalTasks, ownPackages)
                } else {
                    LauncherVirtualDisplayManager.releaseAll()
                }
            }

            LauncherNavLogger.logNavAction(
                action = "CLOSE_APPS",
                source = source,
                stateBefore = stateBefore,
                result = "Closed packages count=${packagesToStop.size}, shell removed stacks count=$removedStacks (rootsvc)",
            )
        }.onFailure { err ->
            Log.w("LauncherAppLaunch", "dismissForeignFreeform failed", err)
            LauncherNavLogger.logNavError("CLOSE_APPS", source, "Failed dismissing foreign freeform tasks", err, stateBefore)
            if (LauncherVirtualDisplayManager.isOneAppPerDisplayEnabled(appCtx)) {
                LauncherVirtualDisplayManager.releaseAll()
            }
        }
        LauncherVirtualDisplayManager.closeProgramWindowSessionsAfterCloseAll()
        withContext(Dispatchers.Main) {
            val home = LauncherHomeActivityHolder.instance
            if (home != null && !home.isFinishing && !home.isDestroyed &&
                (!LauncherHomeActivityHolder.isResumed || LauncherWindowState.hiddenForExternalApp)
            ) {
                runCatching { LauncherOverlayElevator.bringLauncherToFront(appCtx) }
                runCatching {
                    val am = appCtx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
                    if (home.taskId > 0) {
                        am.moveTaskToFront(home.taskId, ActivityManager.MOVE_TASK_WITH_HOME)
                    }
                }
            }
            onComplete()
        }
    }
}

private fun stackInfoLooksFreeform(info: Any): Boolean {
    val mode = stackInfoWindowingMode(info)
    if (mode == WINDOWING_MODE_FREEFORM || mode == WINDOWING_MODE_EXTEND) return true
    // Fallback: non-fullscreen bounds (OEM StackInfo.bounds / configuration).
    val bounds = stackInfoBounds(info) ?: return false
    if (bounds.isEmpty) return false
    val w = bounds.width()
    val h = bounds.height()
    // Embedded: ~1400x950. Full width: ~1920x950 (h < 1050, bounded by top/bottom bars).
    return w in 200..1930 && h in 200..1050
}

// --- Cached Reflection Objects for ActivityManager, ActivityOptions & StackInfo ---

private val REFLECT_MISSING = Any()
private val reflectedFieldCache = ConcurrentHashMap<Pair<Class<*>, String>, Any>()
private val reflectedZeroArgMethodCache = ConcurrentHashMap<Pair<Class<*>, String>, Any>()

private fun cachedField(clazz: Class<*>, name: String): Field? {
    val cached = reflectedFieldCache.getOrPut(clazz to name) {
        runCatching { clazz.getField(name) }.getOrNull() ?: REFLECT_MISSING
    }
    return cached as? Field
}

private fun cachedZeroArgMethod(clazz: Class<*>, name: String): Method? {
    val cached = reflectedZeroArgMethodCache.getOrPut(clazz to name) {
        runCatching { clazz.getMethod(name) }.getOrNull()
            ?: clazz.methods.firstOrNull { it.name == name && it.parameterTypes.isEmpty() }
            ?: REFLECT_MISSING
    }
    return cached as? Method
}

private val cachedSetLaunchWindowingModeMethod: Method? by lazy {
    runCatching {
        ActivityOptions::class.java.getMethod("setLaunchWindowingMode", Int::class.javaPrimitiveType)
    }.getOrNull()
}

internal fun applyFreeformLaunchWindowingMode(options: ActivityOptions) {
    runCatching {
        cachedSetLaunchWindowingModeMethod?.invoke(options, WINDOWING_MODE_FREEFORM)
    }.onFailure {
        Log.w(TAG, "setLaunchWindowingMode unavailable: ${it.message}")
    }
}

internal fun findVisibleTaskIdOnDefaultDisplayFast(packageName: String): Int? {
    if (packageName.isBlank()) return null
    for (info in activityManagerStackInfos()) {
        if (!stackInfoVisible(info)) continue
        if (stackInfoDisplayId(info) != Display.DEFAULT_DISPLAY) continue
        val bounds = stackInfoBounds(info)
        if (bounds != null && (bounds.left >= DclwmProtocol.OFF_LEFT || bounds.top >= DclwmProtocol.OFF_TOP)) {
            continue
        }
        val topPkg = stackInfoTopPackage(info)
        val taskIds = stackInfoTaskIds(info) ?: continue
        if (topPkg == packageName && taskIds.isNotEmpty()) {
            return taskIds[0]
        }
        val taskNames = stackInfoTaskNames(info) ?: continue
        for (i in taskNames.indices) {
            val name = taskNames[i]
            if ((name.startsWith("$packageName/") || name == packageName) && i < taskIds.size) {
                return taskIds[i]
            }
        }
    }
    return null
}

internal fun needsFreeformBoundsCorrectionOnDefaultDisplay(
    packageName: String,
    expectedBounds: Rect,
): Boolean {
    if (packageName.isBlank()) return false
    for (info in activityManagerStackInfos()) {
        if (!stackInfoVisible(info)) continue
        if (stackInfoDisplayId(info) != Display.DEFAULT_DISPLAY) continue
        val bounds = stackInfoBounds(info)
        if (bounds != null && (bounds.left >= DclwmProtocol.OFF_LEFT || bounds.top >= DclwmProtocol.OFF_TOP)) {
            continue
        }
        val matchesPkg = stackInfoTopPackage(info) == packageName ||
            stackInfoTaskNames(info)?.any { it.startsWith("$packageName/") || it == packageName } == true
        if (!matchesPkg) continue
        val winMode = stackInfoWindowingMode(info)
        if (winMode != WINDOWING_MODE_FREEFORM) return true
        if (bounds == null || bounds != expectedBounds) return true
        return false
    }
    return false
}

internal fun forceFreeformBoundsWithRestoreSync(
    context: Context,
    taskId: Int,
    bounds: Rect,
    bringToFront: Boolean = false,
    label: String = "task=$taskId",
): Boolean {
    val wmRes = RootSvcWmBridge.restoreFreeformTask(context, taskId, bounds)
    if (wmRes.ok) {
        if (bringToFront) {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            bringTaskToFrontInternal(am, taskId, bounds)
        }
        return true
    }
    return forceFreeformBoundsByTaskIdInternal(
        context = context,
        taskId = taskId,
        bounds = bounds,
        bringToFront = bringToFront,
        label = label,
    )
}

private val cachedResizeTask3Method: Method? by lazy {
    runCatching {
        ActivityManager::class.java.getMethod(
            "resizeTask",
            Int::class.javaPrimitiveType,
            Rect::class.java,
            Int::class.javaPrimitiveType,
        )
    }.getOrNull()
}

private val cachedResizeTask2Method: Method? by lazy {
    runCatching {
        ActivityManager::class.java.getMethod(
            "resizeTask",
            Int::class.javaPrimitiveType,
            Rect::class.java,
        )
    }.getOrNull()
}

private val cachedMoveTaskToFrontBundleMethod: Method? by lazy {
    runCatching {
        ActivityManager::class.java.getMethod(
            "moveTaskToFront",
            Int::class.javaPrimitiveType,
            Int::class.javaPrimitiveType,
            android.os.Bundle::class.java,
        )
    }.getOrNull()
}

private val cachedAmSetTaskWindowingModeMethod: Method? by lazy {
    runCatching {
        ActivityManager::class.java.getMethod(
            "setTaskWindowingMode",
            Int::class.javaPrimitiveType,
            Int::class.javaPrimitiveType,
            Boolean::class.javaPrimitiveType,
        )
    }.getOrNull()
}

private val cachedAtmClass: Class<*>? by lazy {
    runCatching { Class.forName("android.app.ActivityTaskManager") }.getOrNull()
}

private val cachedAtmInstance: Any? by lazy {
    runCatching { cachedAtmClass?.getMethod("getInstance")?.invoke(null) }.getOrNull()
}

private val cachedAtmSetTaskWindowingModeMethod: Method? by lazy {
    runCatching {
        cachedAtmClass?.getMethod(
            "setTaskWindowingMode",
            Int::class.javaPrimitiveType,
            Int::class.javaPrimitiveType,
            Boolean::class.javaPrimitiveType,
        )
    }.getOrNull()
}

private fun stackInfoBounds(info: Any): Rect? {
    cachedField(info.javaClass, "bounds")?.let { field ->
        runCatching { return field.get(info) as? Rect }
    }
    runCatching {
        val cfg = cachedField(info.javaClass, "configuration")?.get(info) ?: return null
        val winConfig = cachedField(cfg.javaClass, "windowConfiguration")?.get(cfg) ?: return null
        val method = cachedZeroArgMethod(winConfig.javaClass, "getBounds") ?: return null
        return method.invoke(winConfig) as? Rect
    }
    return null
}

private fun isTaskInFreeformMode(taskId: Int): Boolean {
    for (info in activityManagerStackInfos()) {
        val taskIds = stackInfoTaskIds(info) ?: continue
        if (taskId in taskIds) {
            val bounds = stackInfoBounds(info)
            if (bounds != null && !bounds.isEmpty && bounds.left == 0) {
                return false
            }
            val mode = stackInfoWindowingMode(info)
            if (mode == WINDOWING_MODE_FREEFORM || mode == WINDOWING_MODE_EXTEND) return true
            if (bounds != null && !bounds.isEmpty && bounds.left != 0) return true
        }
    }
    return false
}

private val cachedActivityManagerService: Any? by lazy {
    runCatching {
        val getService = ActivityManager::class.java.getDeclaredMethod("getService")
        getService.isAccessible = true
        getService.invoke(null)
    }.onFailure {
        Log.w("LauncherAppLaunch", "Failed getting ActivityManagerService", it)
    }.getOrNull()
}

private val cachedRemoveTaskAmMethod: Method? by lazy {
    runCatching {
        ActivityManager::class.java.getMethod("removeTask", Int::class.javaPrimitiveType)
    }.getOrNull()
}

private val cachedRemoveTaskServiceMethod: Method? by lazy {
    cachedActivityManagerService?.javaClass?.methods?.firstOrNull { m ->
        m.name == "removeTask" && m.parameterTypes.size == 1
    }
}

private val cachedGetAllStackInfosMethod: Method? by lazy {
    cachedActivityManagerService?.javaClass?.methods?.firstOrNull { m ->
        m.name == "getAllStackInfos" && m.parameterTypes.isEmpty()
    }
}

private fun removeTaskId(am: ActivityManager, taskId: Int): Boolean {
    val viaAm = runCatching {
        val method = cachedRemoveTaskAmMethod ?: return@runCatching false
        method.invoke(am, taskId) as? Boolean ?: true
    }.getOrDefault(false)
    if (viaAm) return true
    return runCatching {
        val service = cachedActivityManagerService ?: return false
        val method = cachedRemoveTaskServiceMethod ?: return false
        method.invoke(service, taskId)
        true
    }.onFailure {
        Log.w("LauncherAppLaunch", "removeTask failed task=$taskId", it)
    }.getOrDefault(false)
}

internal fun moveTaskToFrontId(context: Context, taskId: Int): Boolean =
    runCatching {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        am.moveTaskToFront(taskId, 0)
        true
    }.onFailure {
        Log.w("LauncherAppLaunch", "moveTaskToFront failed task=$taskId", it)
    }.getOrDefault(false)

private fun activityManagerStackInfos(): List<Any> {
    return runCatching {
        val service = cachedActivityManagerService ?: return emptyList()
        val method = cachedGetAllStackInfosMethod ?: return emptyList()
        @Suppress("UNCHECKED_CAST")
        (method.invoke(service) as? List<Any?>)?.filterNotNull().orEmpty()
    }.onFailure {
        Log.w("LauncherAppLaunch", "getAllStackInfos failed: ${it.message}")
    }.getOrDefault(emptyList())
}

private fun stackInfoStackId(info: Any): Int? =
    runCatching { cachedField(info.javaClass, "stackId")?.getInt(info) }.getOrNull()

private fun stackInfoVisible(info: Any): Boolean =
    runCatching { cachedField(info.javaClass, "visible")?.getBoolean(info) ?: false }.getOrDefault(false)

private fun stackInfoPosition(info: Any): Int =
    runCatching { cachedField(info.javaClass, "position")?.getInt(info) ?: 0 }.getOrDefault(0)

private fun stackInfoWindowingMode(info: Any): Int {
    cachedField(info.javaClass, "windowingMode")?.let { f ->
        runCatching { return f.getInt(info) }
    }
    cachedZeroArgMethod(info.javaClass, "getWindowingMode")?.let { m ->
        runCatching { return m.invoke(info) as Int }
    }
    runCatching {
        val cfg = cachedField(info.javaClass, "configuration")?.get(info) ?: return 0
        val winConfig = cachedField(cfg.javaClass, "windowConfiguration")?.get(cfg) ?: return 0
        val m = cachedZeroArgMethod(winConfig.javaClass, "getWindowingMode") ?: return 0
        return m.invoke(winConfig) as Int
    }
    return 0
}

private fun stackInfoTaskIds(info: Any): IntArray? =
    runCatching { cachedField(info.javaClass, "taskIds")?.get(info) as? IntArray }.getOrNull()

private fun stackInfoTaskNames(info: Any): Array<String>? =
    runCatching {
        (cachedField(info.javaClass, "taskNames")?.get(info) as? Array<*>)?.map { it?.toString().orEmpty() }?.toTypedArray()
    }.getOrNull()

private fun stackInfoTopPackage(info: Any): String? =
    runCatching {
        (cachedField(info.javaClass, "topActivity")?.get(info) as? android.content.ComponentName)?.packageName
    }.getOrNull()

private fun stackInfoTopActivityClass(info: Any): String? =
    runCatching {
        (cachedField(info.javaClass, "topActivity")?.get(info) as? android.content.ComponentName)?.className
    }.getOrNull()

private fun stackInfoDisplayId(info: Any): Int =
    runCatching {
        cachedField(info.javaClass, "displayId")?.getInt(info) ?: Display.DEFAULT_DISPLAY
    }.getOrDefault(Display.DEFAULT_DISPLAY)

internal data class ClassicWindowRect(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
) {
    val width: Int get() = right - left
    val height: Int get() = bottom - top
    val isEmpty: Boolean get() = left >= right || top >= bottom

    fun toAndroidRect(): Rect = Rect(left, top, right, bottom)
}

internal fun Rect.toClassicWindowRect(): ClassicWindowRect =
    ClassicWindowRect(left = left, top = top, right = right, bottom = bottom)

internal data class ClassicVisibleStackInfo(
    val packageName: String,
    val topActivityClass: String?,
    val windowingMode: Int,
    val bounds: ClassicWindowRect?,
    val visible: Boolean,
    val position: Int,
    val displayId: Int = Display.DEFAULT_DISPLAY,
)

internal enum class ClassicSingleLaunchKind {
    EMBEDDED,
    FULL_WIDTH,
    FULLSCREEN,
}

internal sealed interface ClassicSavedTarget {
    data class Single(
        val packageName: String,
        val launchKind: ClassicSingleLaunchKind,
        val bounds: ClassicWindowRect? = null,
    ) : ClassicSavedTarget

    data class Split(
        val leftPackage: String,
        val rightPackage: String,
        val leftRatio: Float = 0.5f,
    ) : ClassicSavedTarget
}

internal fun selectClassicSavedTarget(
    visibleStacks: List<ClassicVisibleStackInfo>,
    ownPackage: String,
    protectedPackages: Set<String> = SYSTEM_PROTECTED_PACKAGES,
    lastRecordedBounds: (String) -> ClassicWindowRect? = { null },
    trackedActiveApp: ForeignAppTask? = null,
    trackedLaunchMode: LauncherAppLaunchMode? = null,
    trackedIsFullscreen: Boolean = false,
    homeIsResumed: Boolean = true,
    hiddenForExternalApp: Boolean = false,
): ClassicSavedTarget? {
    val activeStacks = visibleStacks
        .asSequence()
        .filter { info ->
            info.visible &&
                info.displayId == Display.DEFAULT_DISPLAY &&
                info.packageName.isNotBlank() &&
                info.packageName != ownPackage &&
                info.packageName !in protectedPackages &&
                !info.packageName.startsWith("com.android.system") &&
                (
                    info.bounds == null ||
                        info.bounds.isEmpty ||
                        (info.bounds.left < DclwmProtocol.OFF_LEFT && info.bounds.top < DclwmProtocol.OFF_TOP)
                    )
        }
        .groupBy { it.packageName }
        .values
        .mapNotNull { group -> group.maxByOrNull { it.position } }
        .sortedByDescending { it.position }

    if (activeStacks.isNotEmpty()) {
        val top = activeStacks[0]
        val topBounds = top.bounds?.takeUnless { it.isEmpty }
        val topCoversScreenWidth = topBounds == null || (topBounds.left <= 20 && topBounds.width >= 1800)

        if (!topCoversScreenWidth && activeStacks.size >= 2) {
            val second = activeStacks[1]
            val secondBounds = second.bounds?.takeUnless { it.isEmpty }
            if (secondBounds != null &&
                topBounds.left >= 0 &&
                secondBounds.left >= 0 &&
                secondBounds.width < 1800
            ) {
                val (leftStack, rightStack) = if (topBounds.left <= secondBounds.left) {
                    top to second
                } else {
                    second to top
                }
                val lb = leftStack.bounds!!
                val rb = rightStack.bounds!!
                if (rb.left > lb.left &&
                    lb.right <= rb.left + 80 &&
                    (lb.width + rb.width) >= 400
                ) {
                    val totalWidth = (rb.right - lb.left).coerceAtLeast(1)
                    val ratio = (lb.width.toFloat() / totalWidth.toFloat()).coerceIn(0.2f, 0.8f)
                    return ClassicSavedTarget.Split(
                        leftPackage = leftStack.packageName,
                        rightPackage = rightStack.packageName,
                        leftRatio = ratio,
                    )
                }
            }
        }

        val resolvedBounds = topBounds ?: lastRecordedBounds(top.packageName)
        val isTrackedFullscreen = trackedIsFullscreen && trackedActiveApp?.packageName == top.packageName
        val isTrackedFullWidth = trackedLaunchMode == LauncherAppLaunchMode.FULL_WIDTH &&
            trackedActiveApp?.packageName == top.packageName
        val isFullscreenBounds = resolvedBounds == null ||
            (resolvedBounds.left <= 10 && resolvedBounds.top <= 10 &&
                resolvedBounds.width >= 1800 && resolvedBounds.height >= 1000)

        val launchKind = when {
            isTrackedFullscreen -> ClassicSingleLaunchKind.FULLSCREEN
            top.windowingMode == 1 && isFullscreenBounds -> ClassicSingleLaunchKind.FULLSCREEN
            isTrackedFullWidth || (resolvedBounds != null && resolvedBounds.left <= 20 && resolvedBounds.width >= 1800) ->
                ClassicSingleLaunchKind.FULL_WIDTH
            else -> ClassicSingleLaunchKind.EMBEDDED
        }
        return ClassicSavedTarget.Single(
            packageName = top.packageName,
            launchKind = launchKind,
            bounds = if (launchKind == ClassicSingleLaunchKind.EMBEDDED) resolvedBounds else null,
        )
    }

    if ((!homeIsResumed || hiddenForExternalApp) &&
        trackedActiveApp != null &&
        trackedActiveApp.packageName.isNotBlank() &&
        trackedActiveApp.packageName != ownPackage &&
        trackedActiveApp.packageName !in protectedPackages
    ) {
        val launchKind = when {
            trackedIsFullscreen || trackedLaunchMode == LauncherAppLaunchMode.FULLSCREEN ->
                ClassicSingleLaunchKind.FULLSCREEN
            trackedLaunchMode == LauncherAppLaunchMode.FULL_WIDTH ->
                ClassicSingleLaunchKind.FULL_WIDTH
            else -> ClassicSingleLaunchKind.EMBEDDED
        }
        return ClassicSavedTarget.Single(
            packageName = trackedActiveApp.packageName,
            launchKind = launchKind,
            bounds = if (launchKind == ClassicSingleLaunchKind.EMBEDDED) {
                lastRecordedBounds(trackedActiveApp.packageName)
            } else {
                null
            },
        )
    }
    return null
}

internal fun captureVisibleClassicTarget(context: Context): ClassicSavedTarget? {
    val stackInfos = activityManagerStackInfos().mapNotNull { info ->
        val pkg = stackInfoTopPackage(info) ?: return@mapNotNull null
        ClassicVisibleStackInfo(
            packageName = pkg,
            topActivityClass = stackInfoTopActivityClass(info),
            windowingMode = stackInfoWindowingMode(info),
            bounds = stackInfoBounds(info)?.toClassicWindowRect(),
            visible = stackInfoVisible(info),
            position = stackInfoPosition(info),
            displayId = stackInfoDisplayId(info),
        )
    }
    return selectClassicSavedTarget(
        visibleStacks = stackInfos,
        ownPackage = context.packageName,
        protectedPackages = SYSTEM_PROTECTED_PACKAGES,
        lastRecordedBounds = { pkg -> FreeformLaunchRegistry.lastBounds(pkg)?.toClassicWindowRect() },
        trackedActiveApp = LauncherActiveAppTracker.getActiveForeignTask(),
        trackedLaunchMode = LauncherActiveAppTracker.launchMode(),
        trackedIsFullscreen = LauncherActiveAppTracker.isFullscreen(),
        homeIsResumed = LauncherHomeActivityHolder.isResumed,
        hiddenForExternalApp = LauncherWindowState.hiddenForExternalApp,
    )
}

private fun Context.findLauncherActivity(): Activity? {
    var ctx: Context? = this
    while (ctx is android.content.ContextWrapper) {
        if (ctx is Activity) return ctx
        ctx = ctx.baseContext
    }
    return null
}
