package vad.dashing.tbox.ui.launcher

import android.app.ActivityManager
import android.app.ActivityOptions
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentSender
import android.graphics.Rect
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.WindowManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import vad.dashing.dclwm.Protocol as DclwmProtocol
import vad.dashing.dclwm.WindowTask as DclwmWindowTask
import vad.dashing.rootsvc.client.RootSvcProtocol
import vad.dashing.tbox.DclLogRecorder
import vad.dashing.tbox.LastAppTracker
import vad.dashing.tbox.LauncherHomeActivityHolder
import java.lang.reflect.Method
import java.util.concurrent.ConcurrentHashMap

private const val WIDGET_INTERCEPT_TAG = "WidgetClickIntercept"

internal enum class WidgetInterceptStrategy {
    PASS_THROUGH,
    FULLSCREEN_PREPARE,
    VIRTUAL_DISPLAY,
    FREEFORM,
}

internal enum class WidgetPassThroughWatch {
    NONE,
    ADOPT_VD,
    ADOPT_FREEFORM,
}

internal data class WidgetInterceptPlan(
    val strategy: WidgetInterceptStrategy,
    val launchMode: LauncherAppLaunchMode,
    val fullWidth: Boolean,
    val proactiveUi: Boolean,
)

internal fun isInterceptableWidgetTargetPackage(
    packageName: String?,
    ownPackage: String,
): Boolean {
    if (packageName.isNullOrBlank()) return false
    if (packageName == ownPackage) return false
    if (packageName == DclwmProtocol.LAUNCHER_PACKAGE) return false
    if (packageName == RootSvcProtocol.PACKAGE) return false
    if (packageName in SYSTEM_PROTECTED_PACKAGES) return false
    if (packageName.startsWith("com.android.system")) return false
    return true
}

internal fun resolveAppWidgetTargetPackage(
    fillInComponentPackage: String?,
    fillInPackage: String?,
    creatorPackage: String?,
    providerPackage: String?,
): String? =
    fillInComponentPackage?.takeIf { it.isNotBlank() }
        ?: fillInPackage?.takeIf { it.isNotBlank() }
        ?: creatorPackage?.takeIf { it.isNotBlank() }
        ?: providerPackage?.takeIf { it.isNotBlank() }

internal fun resolveAppWidgetTargetPackage(
    fillInIntent: Intent?,
    creatorPackage: String?,
    providerPackage: String?,
): String? = resolveAppWidgetTargetPackage(
    fillInComponentPackage = fillInIntent?.component?.packageName,
    fillInPackage = fillInIntent?.`package`,
    creatorPackage = creatorPackage,
    providerPackage = providerPackage,
)

internal fun resolveWidgetInterceptPlan(
    isActivity: Boolean?,
    launchMode: LauncherAppLaunchMode,
    virtualDisplayEffective: Boolean,
    freeformEnabled: Boolean,
): WidgetInterceptPlan {
    if (isActivity == false) {
        return WidgetInterceptPlan(
            strategy = WidgetInterceptStrategy.PASS_THROUGH,
            launchMode = launchMode,
            fullWidth = launchMode == LauncherAppLaunchMode.FULL_WIDTH,
            proactiveUi = false,
        )
    }
    if (launchMode == LauncherAppLaunchMode.FULLSCREEN) {
        return if (virtualDisplayEffective && isActivity == true) {
            WidgetInterceptPlan(
                strategy = WidgetInterceptStrategy.FULLSCREEN_PREPARE,
                launchMode = launchMode,
                fullWidth = true,
                proactiveUi = true,
            )
        } else {
            WidgetInterceptPlan(
                strategy = WidgetInterceptStrategy.PASS_THROUGH,
                launchMode = launchMode,
                fullWidth = true,
                proactiveUi = false,
            )
        }
    }
    val fullWidth = launchMode == LauncherAppLaunchMode.FULL_WIDTH
    if (virtualDisplayEffective) {
        return WidgetInterceptPlan(
            strategy = WidgetInterceptStrategy.VIRTUAL_DISPLAY,
            launchMode = launchMode,
            fullWidth = fullWidth,
            proactiveUi = isActivity == true,
        )
    }
    if (!freeformEnabled) {
        return WidgetInterceptPlan(
            strategy = WidgetInterceptStrategy.PASS_THROUGH,
            launchMode = launchMode,
            fullWidth = fullWidth,
            proactiveUi = false,
        )
    }
    return WidgetInterceptPlan(
        strategy = WidgetInterceptStrategy.FREEFORM,
        launchMode = launchMode,
        fullWidth = fullWidth,
        proactiveUi = isActivity == true,
    )
}

internal fun resolveWidgetPassThroughWatch(
    launchMode: LauncherAppLaunchMode,
    virtualDisplayEffective: Boolean,
    freeformEnabled: Boolean,
): WidgetPassThroughWatch {
    if (launchMode == LauncherAppLaunchMode.FULLSCREEN) return WidgetPassThroughWatch.NONE
    if (virtualDisplayEffective) return WidgetPassThroughWatch.ADOPT_VD
    if (freeformEnabled) return WidgetPassThroughWatch.ADOPT_FREEFORM
    return WidgetPassThroughWatch.NONE
}

internal fun shouldAdoptVisibleDefaultDisplayTask(
    tasks: List<DclwmWindowTask>,
    packageName: String,
): Boolean = tasks.any { task ->
    task.packageName == packageName &&
        task.displayId == 0 &&
        task.visible &&
        task.left < DclwmProtocol.OFF_LEFT &&
        task.top < DclwmProtocol.OFF_TOP
}

internal fun shouldFixFreeformBoundsOnDefaultDisplay(
    tasks: List<DclwmWindowTask>,
    packageName: String,
    expectedLeft: Int,
    expectedTop: Int,
    expectedRight: Int,
    expectedBottom: Int,
): Boolean = tasks.any { task ->
    task.packageName == packageName &&
        task.displayId == 0 &&
        task.visible &&
        task.left < DclwmProtocol.OFF_LEFT &&
        task.top < DclwmProtocol.OFF_TOP &&
        (
            !task.mode.equals("freeform", ignoreCase = true) ||
                task.left != expectedLeft ||
                task.top != expectedTop ||
                task.right != expectedRight ||
                task.bottom != expectedBottom
            )
}

internal class AppWidgetInterceptContextWrapper(
    base: Context,
    private val providerPackage: String?,
    onActivityLaunched: (() -> Unit)? = null,
) : ContextWrapper(base) {

    @Volatile
    var onActivityLaunchedCallback: (() -> Unit)? = onActivityLaunched

    override fun startIntentSender(
        intent: IntentSender,
        fillInIntent: Intent?,
        flagsMask: Int,
        flagsValues: Int,
        extraFlags: Int,
    ) {
        startIntentSender(intent, fillInIntent, flagsMask, flagsValues, extraFlags, null)
    }

    override fun startIntentSender(
        intent: IntentSender,
        fillInIntent: Intent?,
        flagsMask: Int,
        flagsValues: Int,
        extraFlags: Int,
        options: Bundle?,
    ) {
        LauncherAppWidgetClickInterceptor.interceptAndSendIntentSender(
            baseContext = baseContext,
            intentSender = intent,
            fillInIntent = fillInIntent,
            providerPackage = providerPackage,
            options = options,
            onActivityLaunched = { onActivityLaunchedCallback?.invoke() },
            superSend = { finalOptions ->
                super.startIntentSender(
                    intent,
                    fillInIntent,
                    flagsMask,
                    flagsValues,
                    extraFlags,
                    finalOptions,
                )
            },
        )
    }

    override fun startActivity(intent: Intent) {
        startActivity(intent, null)
    }

    override fun startActivity(intent: Intent, options: Bundle?) {
        LauncherAppWidgetClickInterceptor.interceptAndStartActivity(
            baseContext = baseContext,
            intent = intent,
            providerPackage = providerPackage,
            options = options,
            onActivityLaunched = { onActivityLaunchedCallback?.invoke() },
            superStart = { finalIntent, finalOptions ->
                if (finalOptions != null) {
                    super.startActivity(finalIntent, finalOptions)
                } else {
                    super.startActivity(finalIntent)
                }
            },
        )
    }
}

internal object LauncherAppWidgetClickInterceptor {
    private val watcherScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val activeWatchJobs = ConcurrentHashMap<String, Job>()

    private val VD_WATCH_DELAYS_MS = longArrayOf(
        80L, 120L, 180L, 250L, 350L, 450L, 550L, 700L, 900L, 1200L,
    )
    private val FREEFORM_WATCH_DELAYS_MS = longArrayOf(90L, 140L, 220L, 320L, 450L, 600L)
    // Give an app started from a widget's broadcast callback time to finish its launch
    // before moving the task; moving it mid-launch makes WindowManager drop the window.
    private val PASS_THROUGH_VD_WATCH_DELAYS_MS = longArrayOf(
        2000L, 250L, 350L, 450L, 600L, 800L, 1000L, 1300L, 1700L, 2200L,
    )
    private val PASS_THROUGH_FREEFORM_WATCH_DELAYS_MS = longArrayOf(
        2000L, 250L, 350L, 450L, 600L, 800L, 1100L, 1500L, 2000L,
    )

    private val cachedGetTargetMethod: Method? by lazy {
        runCatching {
            IntentSender::class.java.getDeclaredMethod("getTarget").apply { isAccessible = true }
        }.getOrNull()
    }

    private val cachedAmsService: Any? by lazy {
        runCatching {
            ActivityManager::class.java.getDeclaredMethod("getService")
                .apply { isAccessible = true }
                .invoke(null)
        }.getOrNull()
    }

    private val cachedIsIntentSenderAnActivityAms: Method? by lazy {
        cachedAmsService?.javaClass?.methods?.firstOrNull { method ->
            method.name == "isIntentSenderAnActivity" && method.parameterTypes.size == 1
        }
    }

    private val cachedAtmService: Any? by lazy {
        runCatching {
            Class.forName("android.app.ActivityTaskManager")
                .getMethod("getService")
                .invoke(null)
        }.getOrNull()
    }

    private val cachedIsIntentSenderAnActivityAtm: Method? by lazy {
        cachedAtmService?.javaClass?.methods?.firstOrNull { method ->
            method.name == "isIntentSenderAnActivity" && method.parameterTypes.size == 1
        }
    }

    fun resolveIsActivityIntentSender(intentSender: IntentSender): Boolean? {
        val target = runCatching { cachedGetTargetMethod?.invoke(intentSender) }.getOrNull()
            ?: return null
        cachedIsIntentSenderAnActivityAms?.let { method ->
            val result = runCatching { method.invoke(cachedAmsService, target) as? Boolean }.getOrNull()
            if (result != null) return result
        }
        cachedIsIntentSenderAnActivityAtm?.let { method ->
            val result = runCatching { method.invoke(cachedAtmService, target) as? Boolean }.getOrNull()
            if (result != null) return result
        }
        return null
    }

    fun interceptAndSendIntentSender(
        baseContext: Context,
        intentSender: IntentSender,
        fillInIntent: Intent?,
        providerPackage: String?,
        options: Bundle?,
        onActivityLaunched: () -> Unit,
        superSend: (Bundle?) -> Unit,
    ) {
        val appCtx = baseContext.applicationContext
        val targetPkg = resolveAppWidgetTargetPackage(
            fillInIntent = fillInIntent,
            creatorPackage = runCatching { intentSender.creatorPackage }.getOrNull(),
            providerPackage = providerPackage,
        )
        if (!isInterceptableWidgetTargetPackage(targetPkg, appCtx.packageName)) {
            superSend(options)
            return
        }
        val pkg = targetPkg!!
        val isActivity = resolveIsActivityIntentSender(intentSender)
        val launchMode = LauncherAppConfigStore.appLaunchMode(appCtx, pkg)
        val vdEffective = LauncherVirtualDisplayManager.isVirtualDisplayModeEffective(appCtx)
        val freeformEnabled = isFreeformEnabled(appCtx)
        val plan = resolveWidgetInterceptPlan(
            isActivity = isActivity,
            launchMode = launchMode,
            virtualDisplayEffective = vdEffective,
            freeformEnabled = freeformEnabled,
        )

        Log.i(
            WIDGET_INTERCEPT_TAG,
            "IntentSender pkg=$pkg isActivity=$isActivity mode=$launchMode strategy=${plan.strategy} vd=$vdEffective",
        )
        DclLogRecorder.log(
            "WIDGET_CLICK",
            "IntentSender pkg=$pkg isActivity=$isActivity mode=$launchMode strategy=${plan.strategy}",
        )

        when (plan.strategy) {
            WidgetInterceptStrategy.PASS_THROUGH -> {
                if (isActivity == false) {
                    LauncherHiddenVdRevealGate.arm(pkg)
                }
                superSend(options)
                if (isActivity == false) {
                    launchPassThroughPostClickWatcher(
                        appCtx = appCtx,
                        packageName = pkg,
                        launchMode = launchMode,
                        fullWidth = plan.fullWidth,
                        virtualDisplayEffective = vdEffective,
                        freeformEnabled = freeformEnabled,
                        onActivityLaunched = onActivityLaunched,
                    )
                }
            }
            WidgetInterceptStrategy.FULLSCREEN_PREPARE -> {
                notifyLauncherOverlaysClosed(appCtx, onActivityLaunched)
                LauncherVirtualDisplayManager.prepareForDefaultDisplayFullscreen(appCtx, pkg) {
                    runCatching { superSend(options) }
                        .onFailure { Log.w(WIDGET_INTERCEPT_TAG, "fullscreen superSend failed pkg=$pkg", it) }
                }
            }
            WidgetInterceptStrategy.VIRTUAL_DISPLAY -> {
                handleVirtualDisplayLaunch(
                    appCtx = appCtx,
                    pkg = pkg,
                    plan = plan,
                    options = options,
                    onActivityLaunched = onActivityLaunched,
                    superSend = superSend,
                )
            }
            WidgetInterceptStrategy.FREEFORM -> {
                handleFreeformLaunch(
                    appCtx = appCtx,
                    pkg = pkg,
                    plan = plan,
                    options = options,
                    onActivityLaunched = onActivityLaunched,
                    superSend = superSend,
                )
            }
        }
    }

    fun interceptAndStartActivity(
        baseContext: Context,
        intent: Intent,
        providerPackage: String?,
        options: Bundle?,
        onActivityLaunched: () -> Unit,
        superStart: (Intent, Bundle?) -> Unit,
    ) {
        val appCtx = baseContext.applicationContext
        val targetPkg = intent.component?.packageName?.takeIf { it.isNotBlank() }
            ?: intent.`package`?.takeIf { it.isNotBlank() }
            ?: providerPackage?.takeIf { it.isNotBlank() }
        if (!isInterceptableWidgetTargetPackage(targetPkg, appCtx.packageName)) {
            superStart(intent, options)
            return
        }
        val pkg = targetPkg!!
        val launchMode = LauncherAppConfigStore.appLaunchMode(appCtx, pkg)
        val vdEffective = LauncherVirtualDisplayManager.isVirtualDisplayModeEffective(appCtx)
        val freeformEnabled = isFreeformEnabled(appCtx)
        val plan = resolveWidgetInterceptPlan(
            isActivity = true,
            launchMode = launchMode,
            virtualDisplayEffective = vdEffective,
            freeformEnabled = freeformEnabled,
        )
        val newTaskIntent = Intent(intent).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        when (plan.strategy) {
            WidgetInterceptStrategy.PASS_THROUGH -> superStart(intent, options)
            WidgetInterceptStrategy.FULLSCREEN_PREPARE -> {
                notifyLauncherOverlaysClosed(appCtx, onActivityLaunched)
                LauncherVirtualDisplayManager.prepareForDefaultDisplayFullscreen(appCtx, pkg) {
                    runCatching { superStart(newTaskIntent, options) }
                        .onFailure { Log.w(WIDGET_INTERCEPT_TAG, "fullscreen superStart failed pkg=$pkg", it) }
                }
            }
            WidgetInterceptStrategy.VIRTUAL_DISPLAY -> {
                handleVirtualDisplayLaunch(
                    appCtx = appCtx,
                    pkg = pkg,
                    plan = plan,
                    options = options,
                    onActivityLaunched = onActivityLaunched,
                    superSend = { finalOptions -> superStart(newTaskIntent, finalOptions) },
                )
            }
            WidgetInterceptStrategy.FREEFORM -> {
                handleFreeformLaunch(
                    appCtx = appCtx,
                    pkg = pkg,
                    plan = plan,
                    options = options,
                    onActivityLaunched = onActivityLaunched,
                    superSend = { finalOptions -> superStart(newTaskIntent, finalOptions) },
                )
            }
        }
    }

    private fun handleVirtualDisplayLaunch(
        appCtx: Context,
        pkg: String,
        plan: WidgetInterceptPlan,
        options: Bundle?,
        onActivityLaunched: () -> Unit,
        superSend: (Bundle?) -> Unit,
    ) {
        val freeWindow = plan.launchMode == LauncherAppLaunchMode.FREE_WINDOW
        if (plan.proactiveUi) {
            notifyLauncherOverlaysClosed(appCtx, onActivityLaunched)
            val prep = LauncherVirtualDisplayManager.prepareDisplayForExternalLaunch(
                context = appCtx,
                packageName = pkg,
                fullWidth = plan.fullWidth,
                freeWindow = freeWindow,
            )
            if (prep != null && prep.displayId <= 0) {
                // A freshly allocated VD gets its display id only after the Compose
                // surface is attached. Wait for it before sending the external intent,
                // otherwise the Activity starts on display 0 and a trampoline Activity
                // (e.g. Yandex Navigator LaunchActivity) can launch the real screen there.
                LauncherVirtualDisplayManager.awaitExternalLaunchDisplayId(
                    slot = prep.slot,
                    timeoutMs = 1_500L,
                ) { displayId ->
                    val resolvedPrep = prep.copy(displayId = displayId)
                    val launchOptions = if (displayId > 0) {
                        ActivityOptions.makeBasic().apply {
                            launchDisplayId = displayId
                        }.toBundle()
                    } else {
                        options
                    }
                    superSend(launchOptions)
                    launchVdPostClickWatcher(
                        appCtx = appCtx,
                        packageName = pkg,
                        fullWidth = plan.fullWidth,
                        freeWindow = freeWindow,
                        prep = resolvedPrep,
                        wasKnownActivity = true,
                        onAdopted = {},
                    )
                }
            } else {
                val launchOptions = if (prep != null && prep.displayId > 0) {
                    ActivityOptions.makeBasic().apply {
                        launchDisplayId = prep.displayId
                    }.toBundle()
                } else {
                    options
                }
                superSend(launchOptions)
                launchVdPostClickWatcher(
                    appCtx = appCtx,
                    packageName = pkg,
                    fullWidth = plan.fullWidth,
                    freeWindow = freeWindow,
                    prep = prep,
                    wasKnownActivity = true,
                    onAdopted = {},
                )
            }
        } else {
            superSend(options)
            launchVdPostClickWatcher(
                appCtx = appCtx,
                packageName = pkg,
                fullWidth = plan.fullWidth,
                freeWindow = freeWindow,
                prep = null,
                wasKnownActivity = false,
                onAdopted = { notifyLauncherOverlaysClosed(appCtx, onActivityLaunched) },
            )
        }
    }

    private fun handleFreeformLaunch(
        appCtx: Context,
        pkg: String,
        plan: WidgetInterceptPlan,
        options: Bundle?,
        onActivityLaunched: () -> Unit,
        superSend: (Bundle?) -> Unit,
    ) {
        val bounds = if (plan.fullWidth) {
            LauncherEmbeddedBoundsState.fullWidthBounds()
        } else {
            LauncherEmbeddedBoundsState.embeddedBounds()
        }
        if (bounds == null) {
            if (plan.proactiveUi) {
                notifyLauncherOverlaysClosed(appCtx, onActivityLaunched)
            }
            superSend(options)
            return
        }

        val mergedOptions = buildFreeformOptionsBundle(options, bounds)

        if (!plan.proactiveUi) {
            superSend(mergedOptions)
            launchFreeformPostClickWatcher(
                appCtx = appCtx,
                packageName = pkg,
                bounds = Rect(bounds),
                launchMode = plan.launchMode,
                wasKnownActivity = false,
                onAdopted = { notifyLauncherOverlaysClosed(appCtx, onActivityLaunched) },
            )
            return
        }

        notifyLauncherOverlaysClosed(appCtx, onActivityLaunched)
        prepareHomeWindowForFreeformLaunch(appCtx, pkg, bounds)

        val am = appCtx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val existingTaskId = findTaskIdForPackage(am, pkg)?.takeIf { taskId ->
            LauncherActiveAppTracker.getKnownTaskId(pkg) == taskId || isAppProcessAlive(am, pkg)
        }
        val isHomeWindowingMode = LauncherAppConfigStore.experimentalHomeWindowingMode(appCtx)
        val shouldDeferUntilRestore = existingTaskId != null && shouldDeferReusedTaskStartUntilRestore(
            isHomeWindowingMode = isHomeWindowingMode,
            isFullscreenLaunch = false,
            isMainThread = Looper.myLooper() == Looper.getMainLooper(),
        )

        if (shouldDeferUntilRestore) {
            val taskIdToRestore = existingTaskId
            lateinit var watchJob: Job
            watchJob = watcherScope.launch {
                try {
                    forceFreeformBoundsWithRestoreSync(
                        context = appCtx,
                        taskId = taskIdToRestore,
                        bounds = Rect(bounds),
                        bringToFront = false,
                        label = "widget:$pkg",
                    )
                    if (!isActive || LauncherAvmRepository.isAvmActive.value) return@launch
                    withContext(Dispatchers.Main) {
                        if (!isActive || LauncherAvmRepository.isAvmActive.value) return@withContext
                        runCatching { superSend(mergedOptions) }
                            .onSuccess {
                                recordFreeformLaunchTracking(appCtx, pkg, bounds, plan.launchMode)
                            }
                            .onFailure {
                                Log.w(WIDGET_INTERCEPT_TAG, "deferred freeform superSend failed pkg=$pkg", it)
                            }
                    }
                    runFreeformWatcherLoop(
                        appCtx = appCtx,
                        packageName = pkg,
                        bounds = Rect(bounds),
                        launchMode = plan.launchMode,
                        wasKnownActivity = true,
                        onAdopted = {},
                    )
                } finally {
                    activeWatchJobs.remove(pkg, watchJob)
                }
            }
            activeWatchJobs.put(pkg, watchJob)?.cancel()
            return
        }

        if (existingTaskId != null) {
            forceFreeformBoundsByTaskId(appCtx, existingTaskId, Rect(bounds), bringToFront = false, label = "widget:$pkg")
        }
        superSend(mergedOptions)
        recordFreeformLaunchTracking(appCtx, pkg, bounds, plan.launchMode)
        launchFreeformPostClickWatcher(
            appCtx = appCtx,
            packageName = pkg,
            bounds = Rect(bounds),
            launchMode = plan.launchMode,
            wasKnownActivity = true,
            onAdopted = {},
        )
    }

    private fun buildFreeformOptionsBundle(baseOptions: Bundle?, bounds: Rect): Bundle {
        val merged = Bundle()
        if (baseOptions != null) {
            merged.putAll(baseOptions)
        }
        val ao = ActivityOptions.makeBasic().setLaunchBounds(bounds)
        applyFreeformLaunchWindowingMode(ao)
        merged.putAll(ao.toBundle())
        return merged
    }

    private fun prepareHomeWindowForFreeformLaunch(
        appCtx: Context,
        pkg: String,
        bounds: Rect,
    ) {
        cancelPendingDeferredLaunches()
        cancelPendingPinJobs()
        markPackageLaunching(pkg)
        cancelPendingMinimizeTasks()
        closeFullWidthAppsIfOpen(
            context = appCtx,
            launchingPackage = pkg,
            targetBounds = bounds,
        )
        val home = LauncherHomeActivityHolder.instance
        if (home != null) {
            val applyNotFocusable = Runnable {
                runCatching { home.window.addFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE) }
            }
            if (Looper.myLooper() == Looper.getMainLooper()) {
                applyNotFocusable.run()
            } else {
                mainHandler.post(applyNotFocusable)
            }
        }
        ensureFreeformImmersivePolicy(appCtx)
    }

    private fun recordFreeformLaunchTracking(
        appCtx: Context,
        pkg: String,
        bounds: Rect,
        launchMode: LauncherAppLaunchMode,
    ) {
        LastAppTracker.recordLaunch(appCtx, pkg)
        LauncherActiveAppTracker.recordAppLaunchedAndResolveTaskId(
            context = appCtx,
            packageName = pkg,
            topActivityClass = null,
            isFullscreen = false,
            launchMode = launchMode,
        )
        FreeformLaunchRegistry.record(pkg, Rect(bounds))
    }

    private fun notifyLauncherOverlaysClosed(
        appCtx: Context,
        onActivityLaunched: () -> Unit,
    ) {
        val runClose = Runnable {
            runCatching { onActivityLaunched() }
            LauncherRightPanelOverlayWindow.hide()
            if (LauncherNewSettingsOverlayWindow.isShowing() || LauncherVehicleSettingsUiState.open) {
                closeVehicleSettingsOverlay(appCtx, restoreHiddenApps = false)
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            runClose.run()
        } else {
            mainHandler.post(runClose)
        }
    }

    /**
     * Some widgets (for example Yandex Music/Glance) start their Activity not via an
     * Activity PendingIntent, but from a BroadcastReceiver/Service callback. Such a click
     * must still be delivered untouched (it may be a Play/Pause button), but if it does
     * result in an Activity on the default display, the post-click watcher adopts that
     * task into the VD slot or applies freeform bounds according to the app launch mode.
     */
    private fun launchPassThroughPostClickWatcher(
        appCtx: Context,
        packageName: String,
        launchMode: LauncherAppLaunchMode,
        fullWidth: Boolean,
        virtualDisplayEffective: Boolean,
        freeformEnabled: Boolean,
        onActivityLaunched: () -> Unit,
    ) {
        when (resolveWidgetPassThroughWatch(launchMode, virtualDisplayEffective, freeformEnabled)) {
            WidgetPassThroughWatch.NONE -> Unit
            WidgetPassThroughWatch.ADOPT_VD -> {
                launchVdPostClickWatcher(
                    appCtx = appCtx,
                    packageName = packageName,
                    fullWidth = fullWidth,
                    freeWindow = launchMode == LauncherAppLaunchMode.FREE_WINDOW,
                    prep = null,
                    wasKnownActivity = false,
                    onAdopted = { notifyLauncherOverlaysClosed(appCtx, onActivityLaunched) },
                    delaysMs = PASS_THROUGH_VD_WATCH_DELAYS_MS,
                    requireHostFocusLost = true,
                )
            }
            WidgetPassThroughWatch.ADOPT_FREEFORM -> {
                val bounds = if (fullWidth) {
                    LauncherEmbeddedBoundsState.fullWidthBounds()
                } else {
                    LauncherEmbeddedBoundsState.embeddedBounds()
                } ?: return
                launchFreeformPostClickWatcher(
                    appCtx = appCtx,
                    packageName = packageName,
                    bounds = Rect(bounds),
                    launchMode = launchMode,
                    wasKnownActivity = false,
                    onAdopted = { notifyLauncherOverlaysClosed(appCtx, onActivityLaunched) },
                    delaysMs = PASS_THROUGH_FREEFORM_WATCH_DELAYS_MS,
                )
            }
        }
    }

    private fun launchVdPostClickWatcher(
        appCtx: Context,
        packageName: String,
        fullWidth: Boolean,
        freeWindow: Boolean = false,
        prep: ExternalLaunchDisplayPrep?,
        wasKnownActivity: Boolean,
        onAdopted: () -> Unit,
        delaysMs: LongArray = VD_WATCH_DELAYS_MS,
        requireHostFocusLost: Boolean = false,
    ) {
        lateinit var job: Job
        job = watcherScope.launch {
            try {
                for (delayMs in delaysMs) {
                    delay(delayMs)
                    if (!isActive ||
                        !LauncherVirtualDisplayManager.isVirtualDisplayModeEffective(appCtx) ||
                        LauncherAvmRepository.isAvmActive.value
                    ) {
                        return@launch
                    }
                    if (requireHostFocusLost && LauncherHomeActivityHolder.isWindowFocused) {
                        continue
                    }

                    val fastTaskId = findVisibleTaskIdOnDefaultDisplayFast(packageName)
                    if (fastTaskId != null) {
                        val adopted = LauncherVirtualDisplayManager.adoptPackageFromDefaultDisplay(
                            context = appCtx,
                            packageName = packageName,
                            fullWidth = fullWidth,
                            freeWindow = freeWindow,
                        )
                        if (adopted) {
                            if (!wasKnownActivity) {
                                onAdopted()
                            }
                            return@launch
                        }
                        // The visible task may be a short-lived trampoline Activity that
                        // disappears before the move; keep watching for the real task.
                        continue
                    }

                    val tasks = runCatching { RootSvcWmBridge.listTasks(appCtx) }.getOrNull() ?: continue
                    if (shouldAdoptVisibleDefaultDisplayTask(tasks, packageName)) {
                        val adopted = LauncherVirtualDisplayManager.adoptPackageFromDefaultDisplay(
                            context = appCtx,
                            packageName = packageName,
                            fullWidth = fullWidth,
                            freeWindow = freeWindow,
                        )
                        if (adopted) {
                            if (!wasKnownActivity) {
                                onAdopted()
                            }
                            return@launch
                        }
                        continue
                    }

                    if (prep != null && prep.displayId > 0) {
                        val onTargetVd = tasks.any { task ->
                            task.packageName == packageName &&
                                task.displayId == prep.displayId &&
                                task.visible
                        }
                        if (onTargetVd) {
                            LauncherVirtualDisplayManager.confirmExternalLaunchOnVirtualDisplay(
                                context = appCtx,
                                packageName = packageName,
                                slot = prep.slot,
                            )
                            return@launch
                        }
                    }
                }
            } finally {
                activeWatchJobs.remove(packageName, job)
            }
        }
        activeWatchJobs.put(packageName, job)?.cancel()
    }

    private fun launchFreeformPostClickWatcher(
        appCtx: Context,
        packageName: String,
        bounds: Rect,
        launchMode: LauncherAppLaunchMode,
        wasKnownActivity: Boolean,
        onAdopted: () -> Unit,
        delaysMs: LongArray = FREEFORM_WATCH_DELAYS_MS,
    ) {
        lateinit var job: Job
        job = watcherScope.launch {
            try {
                runFreeformWatcherLoop(
                    appCtx = appCtx,
                    packageName = packageName,
                    bounds = bounds,
                    launchMode = launchMode,
                    wasKnownActivity = wasKnownActivity,
                    onAdopted = onAdopted,
                    delaysMs = delaysMs,
                )
            } finally {
                activeWatchJobs.remove(packageName, job)
            }
        }
        activeWatchJobs.put(packageName, job)?.cancel()
    }

    private suspend fun CoroutineScope.runFreeformWatcherLoop(
        appCtx: Context,
        packageName: String,
        bounds: Rect,
        launchMode: LauncherAppLaunchMode,
        wasKnownActivity: Boolean,
        onAdopted: () -> Unit,
        delaysMs: LongArray = FREEFORM_WATCH_DELAYS_MS,
    ) {
        var overlaysNotified = wasKnownActivity
        for (delayMs in delaysMs) {
            delay(delayMs)
            if (!isActive ||
                LauncherVirtualDisplayManager.isVirtualDisplayModeEffective(appCtx) ||
                LauncherAvmRepository.isAvmActive.value
            ) {
                return
            }

            val fastTaskId = findVisibleTaskIdOnDefaultDisplayFast(packageName)
            if (fastTaskId != null) {
                if (!overlaysNotified) {
                    overlaysNotified = true
                    onAdopted()
                    prepareHomeWindowForFreeformLaunch(appCtx, packageName, bounds)
                    recordFreeformLaunchTracking(appCtx, packageName, bounds, launchMode)
                }
                if (needsFreeformBoundsCorrectionOnDefaultDisplay(packageName, bounds)) {
                    forceFreeformBoundsWithRestoreSync(
                        context = appCtx,
                        taskId = fastTaskId,
                        bounds = bounds,
                        bringToFront = false,
                        label = "widget_watch:$packageName",
                    )
                }
                continue
            }

            val tasks = runCatching { RootSvcWmBridge.listTasks(appCtx) }.getOrNull() ?: continue
            val visibleDefaultTask = tasks.firstOrNull { task ->
                task.packageName == packageName &&
                    task.displayId == 0 &&
                    task.visible &&
                    task.left < DclwmProtocol.OFF_LEFT &&
                    task.top < DclwmProtocol.OFF_TOP
            }
            if (visibleDefaultTask != null) {
                if (!overlaysNotified) {
                    overlaysNotified = true
                    onAdopted()
                    prepareHomeWindowForFreeformLaunch(appCtx, packageName, bounds)
                    recordFreeformLaunchTracking(appCtx, packageName, bounds, launchMode)
                }
                if (shouldFixFreeformBoundsOnDefaultDisplay(
                        tasks = tasks,
                        packageName = packageName,
                        expectedLeft = bounds.left,
                        expectedTop = bounds.top,
                        expectedRight = bounds.right,
                        expectedBottom = bounds.bottom,
                    )
                ) {
                    forceFreeformBoundsWithRestoreSync(
                        context = appCtx,
                        taskId = visibleDefaultTask.id,
                        bounds = bounds,
                        bringToFront = false,
                        label = "widget_watch:$packageName",
                    )
                }
            }
        }
    }
}
