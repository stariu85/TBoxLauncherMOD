package vad.dashing.tbox.ui.launcher

import android.app.ActivityManager
import android.app.ActivityOptions
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Rect
import android.os.Binder
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Parcel
import android.os.SystemClock
import android.util.Log
import android.view.Display
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.Surface
import android.view.View
import android.widget.Toast
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import vad.dashing.dclwm.Client as DclwmClient
import vad.dashing.dclwm.Protocol
import vad.dashing.dclwm.VdAgentInputClient
import vad.dashing.dclwm.WindowTask as DclwmWindowTask
import vad.dashing.tbox.DclLogRecorder
import vad.dashing.tbox.LastAppTracker
import vad.dashing.tbox.LauncherForegroundHandoff
import vad.dashing.tbox.LauncherHomeActivity
import vad.dashing.tbox.LauncherHomeActivityHolder
import vad.dashing.tbox.LauncherSafeMode
import vad.dashing.tbox.LauncherWindowState
import vad.dashing.tbox.R
import vad.dashing.tbox.api.DclUiStateNotifier
import vad.dashing.tbox.camd.CamdCameraRepository
import vad.dashing.tbox.camd.CamdConnectionStatus
import vad.dashing.tbox.ui.LaunchableAppEntry
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

private const val TAG = "LauncherVirtualDisplay"
private const val PROGRAM_WINDOW_OVERLAY_PAUSE_FALLBACK_MS = 100L
internal const val PROGRAM_WINDOW_AUTO_LAUNCH_INITIAL_DELAY_MS = 5_000L
internal const val PROGRAM_WINDOW_AUTO_LAUNCH_STEP_DELAY_MS = 2_000L
private const val PROGRAM_WINDOW_AUTO_LAUNCH_SETTLE_TIMEOUT_MS = 10_000L
private const val PROGRAM_WINDOW_AUTO_LAUNCH_POLL_INTERVAL_MS = 150L

private val VIRTUAL_DISPLAY_NAVIGATION_PACKAGES = setOf(
    "ru.dublgis.dgismobile",
    "com.google.android.apps.maps",
    "com.waze",
    "com.navitel",
    "net.osmand",
    "net.osmand.plus",
    "app.organicmaps",
    "com.mapswithme.maps.pro",
    "com.huawei.maps.app",
    "com.sygic.aura",
    "com.here.app.maps",
    "com.tencent.wecarnavi",
    "com.autonavi.amapauto",
    "com.autonavi.minimap",
    "com.baidu.baidumap",
    "com.baidu.naviauto",
    "com.tomtom.gplay.navapp",
    "com.alk.copilot.mapviewer",
    "cityguide.probki.net",
    "com.probki.cityguide",
)

/**
 * A focus_mismatch while a launch is still in flight usually means VdAgent tried to focus the
 * previous/empty task of the package before the new task was created. Restoring host-window
 * focus at that moment competes with the pending launch and leaves the launcher stuck in the
 * app-open blur state. Defer recovery until the launch flow finishes and requests focus again.
 */
internal fun shouldDeferFocusFailureFallback(details: String, launchPending: Boolean): Boolean =
    launchPending && details.startsWith("focus_mismatch")

/**
 * Tasks that survived a launcher process restart are not owned by the current
 * [LauncherVirtualDisplayManager] instance. Reusing them on a freshly-created VD can leave the
 * Activity window drawn on the old display surface while the host shows only the app-open blur.
 * Their task ids are used to dismiss/force-stop the package before a fresh launch.
 */
internal fun selectOrphanVdTasksByPackage(
    tasks: List<DclwmWindowTask>,
    ownPackage: String,
    safeToForceStop: (String) -> Boolean,
): Map<String, List<Int>> = tasks
    .asSequence()
    .mapNotNull { task ->
        val packageName = task.packageName
        if (packageName.isBlank() ||
            packageName == ownPackage ||
            !safeToForceStop(packageName)
        ) {
            return@mapNotNull null
        }
        packageName to task.id
    }
    .groupBy({ (packageName, _) -> packageName }, { (_, taskId) -> taskId })

internal enum class VirtualDisplaySlot(val displayName: String) {
    PRIMARY("dcl_vd_primary"),
    SECONDARY("dcl_vd_secondary"),
    APP_2("dcl_vd_app_2"),
    APP_3("dcl_vd_app_3"),
    APP_4("dcl_vd_app_4"),
    APP_5("dcl_vd_app_5"),
}

internal enum class VirtualDisplayLayoutMode {
    HIDDEN,
    EMBEDDED,
    FULL_WIDTH,
    SPLIT,
    FREE_WINDOW,
}

internal fun VirtualDisplayLayoutMode.toLauncherAppLaunchMode(): LauncherAppLaunchMode = when (this) {
    VirtualDisplayLayoutMode.FULL_WIDTH -> LauncherAppLaunchMode.FULL_WIDTH
    VirtualDisplayLayoutMode.FREE_WINDOW -> LauncherAppLaunchMode.FREE_WINDOW
    else -> LauncherAppLaunchMode.EMBEDDED
}

internal fun LauncherAppLaunchMode.toVirtualDisplayLayoutMode(): VirtualDisplayLayoutMode = when (this) {
    LauncherAppLaunchMode.FULL_WIDTH -> VirtualDisplayLayoutMode.FULL_WIDTH
    LauncherAppLaunchMode.FREE_WINDOW -> VirtualDisplayLayoutMode.FREE_WINDOW
    else -> VirtualDisplayLayoutMode.EMBEDDED
}

internal data class ExternalLaunchDisplayPrep(
    val slot: VirtualDisplaySlot,
    val displayId: Int,
    val surfaceAttached: Boolean,
)

internal data class VirtualDisplayUiState(
    val mode: VirtualDisplayLayoutMode = VirtualDisplayLayoutMode.HIDDEN,
    val splitLeftRatio: Float = 0.5f,
    val primaryPackage: String? = null,
    val secondaryPackage: String? = null,
    val primarySlot: VirtualDisplaySlot = VirtualDisplaySlot.PRIMARY,
    val secondarySlot: VirtualDisplaySlot = VirtualDisplaySlot.SECONDARY,
    val splitPickerVisible: Boolean = false,
    val splitPickerOnLeft: Boolean = false,
    val revision: Long = 0L,
    /** null = the free window occupies the whole current work area. */
    val freeWindowBounds: VirtualDisplayWindowBounds? = null,
    val freeWindowWorkWidth: Int = 0,
    val freeWindowWorkHeight: Int = 0,
    val additionalFreeWindows: List<VirtualDisplayFreeWindowEntry> = emptyList(),
) {
    val isPrimaryVisible: Boolean
        get() = mode != VirtualDisplayLayoutMode.HIDDEN

    val isSecondaryVisible: Boolean
        get() = mode == VirtualDisplayLayoutMode.SPLIT

    val hasAnyVisible: Boolean
        get() = mode != VirtualDisplayLayoutMode.HIDDEN

    /**
     * A free-window VD no longer covers the whole work area, so the uncovered desktop is
     * interactive and the live wallpaper / right-panel animations must keep running.
     */
    val isFreeWindowDesktopExposed: Boolean
        get() = mode == VirtualDisplayLayoutMode.FREE_WINDOW &&
            freeWindowWorkWidth > 0 &&
            freeWindowWorkHeight > 0 &&
            !isWorkAreaCoveredByFreeWindows(
                workWidth = freeWindowWorkWidth,
                workHeight = freeWindowWorkHeight,
                windows = buildList {
                    additionalFreeWindows.forEach { add(it.bounds) }
                    add(freeWindowBounds)
                },
            )
}

/**
 * In-memory VD binding of one desktop widget ("Окно программы"). Persistent widget layout and
 * package live in [LauncherHomeItem.ProgramWindow]; the VD session disappears on process death.
 * [suspended] means the widget is hidden behind another page, a main-app VD, or an overlay
 * (settings, shade, system overlay, camera, or stopped Home) and its display is covered by
 * the matte [LauncherVdPauseActivity].
 */
internal data class VirtualDisplayProgramWindowSession(
    val windowId: String,
    val packageName: String,
    val slot: VirtualDisplaySlot,
    val pageIndex: Int,
    val pageSuspended: Boolean = false,
    val coveredByMainApp: Boolean = false,
    val coveredByOverlay: Boolean = false,
    val generation: Long = 0L,
    /**
     * True when the session was opened directly inside the program-window widget
     * (`openProgramWindow`). False when a work-area app was adopted into the widget on Home
     * press (`adoptVisibleDisplaysIntoProgramWindows`).
     */
    val openedInProgramWindow: Boolean = true,
) {
    /**
     * The widget is hidden: its desktop page is away, a main-app VD covers the desktop,
     * or settings/shade/system overlay/camera covers the screen.
     */
    val suspended: Boolean
        get() = pageSuspended || coveredByMainApp || coveredByOverlay
}

internal fun shouldPauseProgramWindowsForOverlay(
    isAnyLauncherOverlayOpen: Boolean,
    hasSavedStateForSettings: Boolean,
    isSystemOverlayVisible: Boolean,
    isAvmActive: Boolean,
    isAvmBlankShowing: Boolean,
    isScreenOffShowing: Boolean,
    isCamdCameraActive: Boolean,
    isHomeActivityStarted: Boolean,
    hiddenForExternalApp: Boolean,
): Boolean =
    isAnyLauncherOverlayOpen ||
        hasSavedStateForSettings ||
        isSystemOverlayVisible ||
        isAvmActive ||
        isAvmBlankShowing ||
        isScreenOffShowing ||
        isCamdCameraActive ||
        !isHomeActivityStarted ||
        hiddenForExternalApp

internal fun shouldAutoLaunchProgramWindow(
    autoLaunchEnabled: Boolean,
    launcherFullyLoaded: Boolean,
    desktopVisible: Boolean,
    hasSession: Boolean,
    manuallyClosed: Boolean = false,
): Boolean = autoLaunchEnabled && launcherFullyLoaded && desktopVisible && !hasSession && !manuallyClosed

internal fun resolveProgramWindowAutoLaunchDelayMs(
    lastLaunchAtMs: Long?,
    nowElapsedMs: Long,
    intervalMs: Long = PROGRAM_WINDOW_AUTO_LAUNCH_STEP_DELAY_MS,
): Long {
    if (lastLaunchAtMs == null || intervalMs <= 0L) return 0L
    val elapsed = (nowElapsedMs - lastLaunchAtMs).coerceAtLeast(0L)
    return (intervalMs - elapsed).coerceAtLeast(0L)
}

internal sealed interface DestinationProgramWindowTarget {
    data class ActiveSession(
        val windowId: String,
        val packageName: String,
    ) : DestinationProgramWindowTarget

    data class ColdWidget(
        val windowId: String,
        val packageName: String,
    ) : DestinationProgramWindowTarget
}

/**
 * Selects a program-window widget on [currentPage] to receive a destination route deep link.
 * Returns null when the desktop is covered by a main VD or when no matching widget exists on
 * [currentPage] (widgets on other pages intentionally fall back to the main work area).
 */
internal fun resolveDestinationProgramWindowTarget(
    packages: List<String>,
    currentPage: Int,
    mainCoversDesktop: Boolean,
    sessionsOnCurrentPage: List<VirtualDisplayProgramWindowSession>,
    widgetsOnCurrentPage: List<LauncherHomeItem.ProgramWindow>,
): DestinationProgramWindowTarget? {
    if (mainCoversDesktop || packages.isEmpty()) return null
    for (packageName in packages) {
        val active = sessionsOnCurrentPage.firstOrNull { session ->
            session.packageName == packageName &&
                session.pageIndex == currentPage &&
                !session.suspended
        }
        if (active != null) {
            return DestinationProgramWindowTarget.ActiveSession(
                windowId = active.windowId,
                packageName = active.packageName,
            )
        }
    }
    for (packageName in packages) {
        val widget = widgetsOnCurrentPage.firstOrNull { it.packageName == packageName }
        if (widget != null) {
            return DestinationProgramWindowTarget.ColdWidget(
                windowId = widget.windowId,
                packageName = widget.packageName,
            )
        }
    }
    return null
}

internal fun resolveVirtualDisplayStateAfterAvm(
    savedState: VirtualDisplayUiState?,
    currentState: VirtualDisplayUiState,
    revision: Long,
): VirtualDisplayUiState? {
    if (savedState?.hasAnyVisible != true || currentState.hasAnyVisible) return null
    return savedState.copy(revision = revision)
}

internal fun resolveVirtualDisplayStateAfterSettings(
    savedState: VirtualDisplayUiState?,
    currentState: VirtualDisplayUiState,
    slotPackages: Map<VirtualDisplaySlot, List<String>>,
    revision: Long,
): VirtualDisplayUiState? {
    if (savedState?.hasAnyVisible != true || currentState.hasAnyVisible) return null
    val primaryPkg = savedState.primaryPackage?.takeIf { it.isNotBlank() } ?: return null
    if (slotPackages[savedState.primarySlot]?.contains(primaryPkg) != true) return null

    if (savedState.mode == VirtualDisplayLayoutMode.SPLIT) {
        val secondaryPkg = savedState.secondaryPackage?.takeIf { it.isNotBlank() }
        val secondaryAlive = secondaryPkg != null &&
            slotPackages[savedState.secondarySlot]?.contains(secondaryPkg) == true
        if (secondaryAlive && !savedState.splitPickerVisible) {
            return savedState.copy(revision = revision)
        }
        return savedState.copy(
            mode = VirtualDisplayLayoutMode.EMBEDDED,
            secondaryPackage = null,
            secondarySlot = VirtualDisplaySlot.SECONDARY,
            splitPickerVisible = false,
            splitPickerOnLeft = false,
            revision = revision,
        )
    }

    return savedState.copy(
        splitPickerVisible = false,
        splitPickerOnLeft = false,
        revision = revision,
    )
}

internal fun resolveVirtualDisplaySplitSwap(
    state: VirtualDisplayUiState,
    revision: Long,
): VirtualDisplayUiState? {
    if (state.mode != VirtualDisplayLayoutMode.SPLIT || state.splitPickerVisible ||
        state.primaryPackage.isNullOrBlank() || state.secondaryPackage.isNullOrBlank()
    ) {
        return null
    }
    return state.copy(
        splitLeftRatio = 1f - state.splitLeftRatio,
        primaryPackage = state.secondaryPackage,
        secondaryPackage = state.primaryPackage,
        primarySlot = state.secondarySlot,
        secondarySlot = state.primarySlot,
        revision = revision,
    )
}

internal fun shouldRequestDisplayFocusOnTouch(
    slotChanged: Boolean,
    lastFocusedDisplayId: Int,
    displayId: Int,
): Boolean = slotChanged || lastFocusedDisplayId != displayId

/** Task-list polling interval while at least one VD is visible on screen. */
internal const val VD_TASK_MONITOR_POLL_VISIBLE_MS = 800L

/** Task-list polling interval while all VDs are hidden (background cleanup only). */
internal const val VD_TASK_MONITOR_POLL_HIDDEN_MS = 3_000L

/** Task-list polling interval while closing a VD and waiting for dismissed tasks to disappear. */
internal const val VD_DISMISS_WAIT_POLL_MS = 60L

/** Delay before issuing one retry dismissTask if tasks are still present on the closing VD. */
internal const val VD_DISMISS_RETRY_AFTER_MS = 300L

/** Maximum time to wait for dismissed tasks to vanish before releasing the VD slot. */
internal const val VD_DISMISS_WAIT_TIMEOUT_MS = 700L

internal fun tasksForPackageOnDisplay(
    tasks: List<DclwmWindowTask>,
    packageName: String,
    displayId: Int,
): List<DclwmWindowTask> {
    if (packageName.isBlank() || displayId <= 0) return emptyList()
    return tasks.filter { it.packageName == packageName && it.displayId == displayId }
}

/** Immediate reconciliation burst after Back is sent into a VD: 250 ms, +350 ms, +500 ms. */
internal val VD_POST_BACK_RECONCILE_DELAYS_MS: List<Long> = listOf(250L, 350L, 500L)

/** Fast reconciliation burst after a focus failure or missing task on an adopted VD. */
internal val VD_POST_ADOPT_RECONCILE_DELAYS_MS: List<Long> = listOf(300L, 450L, 600L)

/** Consecutive empty observations required before a visible VD is hidden/collapsed. */
internal const val VD_VISIBLE_EMPTY_CONFIRM_POLLS = 2

/** If no visible task was ever observed after launch, wait this long before treating the VD as empty. */
internal const val VD_VISIBLE_EMPTY_UNOBSERVED_GRACE_MS = 5_000L

/** Shorter grace for a VD whose task was adopted from display 0 (task was already live before move). */
internal const val VD_VISIBLE_EMPTY_ADOPTED_GRACE_MS = 1_200L

internal fun resolveVisibleEmptyUnobservedGraceMs(
    isAdoptedFromDefaultDisplay: Boolean,
): Long = if (isAdoptedFromDefaultDisplay) {
    VD_VISIBLE_EMPTY_ADOPTED_GRACE_MS
} else {
    VD_VISIBLE_EMPTY_UNOBSERVED_GRACE_MS
}

internal fun resolveTaskMonitorPollIntervalMs(hasVisibleDisplays: Boolean): Long =
    if (hasVisibleDisplays) VD_TASK_MONITOR_POLL_VISIBLE_MS else VD_TASK_MONITOR_POLL_HIDDEN_MS

internal data class HiddenVirtualDisplayCandidate(
    val displayId: Int,
    val hiddenAtMs: Long,
)

internal enum class VisibleSlotTaskStatus {
    /** Not enough data to decide (invalid display, no packages or empty task list). */
    SKIP,

    /** The display shows at least one visible app task. */
    HAS_VISIBLE_TASK,

    /** The display (or the slot packages elsewhere) only has invisible/background tasks. */
    BACKGROUND_TASK_ONLY,

    /** Neither the display nor the slot packages have any task anywhere. */
    NO_TASKS_ANYWHERE,
}

private val VD_HOST_SERVICE_ACTIVITY_NAMES = setOf("LauncherHomeActivity", "LauncherVdPauseActivity")

private fun isVdHostServiceActivity(activity: String?): Boolean {
    if (activity.isNullOrBlank()) return false
    val simpleName = activity.substringAfterLast('/').substringAfterLast('.')
    return simpleName in VD_HOST_SERVICE_ACTIVITY_NAMES
}

/**
 * Classifies what a visible VD with [displayId] currently shows, ignoring launcher service
 * activities ([vad.dashing.tbox.LauncherHomeActivity], [LauncherVdPauseActivity]).
 */
internal fun classifySlotTasksOnDisplay(
    displayId: Int,
    slotPackages: Collection<String>,
    tasks: List<DclwmWindowTask>,
): VisibleSlotTaskStatus {
    if (displayId <= 0 || slotPackages.isEmpty() || tasks.isEmpty()) return VisibleSlotTaskStatus.SKIP
    val displayTasks = tasks.filter { it.displayId == displayId && !isVdHostServiceActivity(it.activity) }
    if (displayTasks.any { it.visible }) return VisibleSlotTaskStatus.HAS_VISIBLE_TASK
    if (displayTasks.isNotEmpty()) return VisibleSlotTaskStatus.BACKGROUND_TASK_ONLY
    val packageTasksElsewhere = tasks.any { it.packageName in slotPackages && !isVdHostServiceActivity(it.activity) }
    return if (packageTasksElsewhere) {
        VisibleSlotTaskStatus.BACKGROUND_TASK_ONLY
    } else {
        VisibleSlotTaskStatus.NO_TASKS_ANYWHERE
    }
}

/**
 * Experimental Virtual Display host controller backed by root {@code dclwm} + uid=1000 {@code VdAgent}.
 *
 * In the default mode PRIMARY hosts single apps and the left split pane, while SECONDARY hosts
 * the right split pane. The one-app-per-display mode splits the 6 virtual displays into 2 groups:
 * NAVIGATION (2 displays: PRIMARY, SECONDARY) and OTHER (4 displays: APP_2, APP_3, APP_4, APP_5)
 * for all remaining apps without category splitting. New apps in a group cycle across that group's
 * screens without closing existing background apps on the target screen; splitting two apps
 * currently sharing one screen moves the second app to another screen in its group.
 *
 * Pressing Home hides all displays via {@code virtualDisplay.setSurface(null)} without destroying
 * them, keeping their tasks alive while returning focus to the launcher.
 */
internal object LauncherVirtualDisplayManager {

    private const val VD_PAUSE_DETACH_DELAY_MS = 150L
    private const val PROGRAM_WINDOW_RESUME_FOCUS_DELAY_MS = 350L
    private const val PROGRAM_WINDOW_RESUME_FOCUS_TIMEOUT_MS = 2_000L

    private data class PendingLaunch(
        val token: Long,
        val packageName: String,
        val componentName: String?,
        val viewUri: String? = null,
    )

    private data class SplitLaunchRequest(
        val leftSlot: VirtualDisplaySlot,
        val rightSlot: VirtualDisplaySlot,
        val leftDisplayId: Int,
        val rightDisplayId: Int,
        val left: PendingLaunch,
        val right: PendingLaunch,
    )

    private sealed interface PendingFallbackLaunch {
        val token: Long

        data class Single(
            override val token: Long,
            val packageName: String,
            val componentName: String?,
            val fullWidth: Boolean,
            val viewUri: String? = null,
        ) : PendingFallbackLaunch

        data class Split(
            override val token: Long,
            val leftPackage: String,
            val leftComponent: String?,
            val rightPackage: String,
            val rightComponent: String?,
            val leftRatio: Float,
        ) : PendingFallbackLaunch
    }

    private data class PackageTaskState(
        val packageName: String,
        var launchOrder: Long,
        var launchFinishedAtMs: Long = 0L,
        var taskObserved: Boolean = false,
        var visibleTaskObserved: Boolean = false,
        var adoptedFromDefaultDisplay: Boolean = false,
        var missingTaskPolls: Int = 0,
        var firstMissingAtMs: Long = 0L,
    )

    private data class PackageGroupHints(
        val appCategory: Int,
        val hasMapsIntent: Boolean,
    )

    private class SlotHolder(val slot: VirtualDisplaySlot) {
        var surfaceSeq: Long = 0L
        var currentSurface: Surface? = null
        var attachedToAgent: Boolean = false
        var agentHasSurface: Boolean = false
        var pendingDetachSurface: Surface? = null
        var pendingDetachSeq: Long = 0L
        val pendingDetachCallbacks = mutableListOf<() -> Unit>()
        var displayId: Int = -1
        var width: Int = 0
        var height: Int = 0
        var densityDpi: Int = 0
        var appliedDensityDpi: Int = 0
        val packages = linkedMapOf<String, PackageTaskState>()
        var currentPackage: String? = null
        var pendingLaunch: PendingLaunch? = null
        var activeLaunchJob: Job? = null
        var visibleEmptyPolls: Int = 0
        var hiddenAtMs: Long = 0L

        fun hasPackage(packageName: String): Boolean = packageName in packages

        fun packageNames(): List<String> = packages.keys.toList()
    }

    private fun scheduleHolderDetachLocked(
        holder: SlotHolder,
        slotsToDetach: MutableList<Pair<VirtualDisplaySlot, Long>>,
    ) {
        val needsDetach = holder.attachedToAgent ||
            holder.currentSurface != null ||
            (holder.agentHasSurface && holder.pendingDetachSeq == 0L)
        if (!needsDetach) return
        holder.surfaceSeq++
        val detachSeq = holder.surfaceSeq
        holder.pendingDetachSurface = holder.currentSurface ?: holder.pendingDetachSurface
        holder.pendingDetachSeq = detachSeq
        holder.currentSurface = null
        holder.attachedToAgent = false
        slotsToDetach += holder.slot to detachSeq
    }

    private fun drainPendingDetachLocked(
        holder: SlotHolder,
        surfacesOut: MutableList<Surface>,
        callbacksOut: MutableList<() -> Unit>,
    ) {
        holder.pendingDetachSurface?.let { surfacesOut += it }
        holder.pendingDetachSurface = null
        holder.pendingDetachSeq = 0L
        if (holder.pendingDetachCallbacks.isNotEmpty()) {
            callbacksOut += holder.pendingDetachCallbacks
            holder.pendingDetachCallbacks.clear()
        }
    }

    private val lock = Any()
    private val vdBinderLock = Object()
    private val launcherClientToken = Binder()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val vdExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "dcl-vd-ops").apply { isDaemon = true }
    }
    private val mainHandler = Handler(Looper.getMainLooper())
    private val seqGen = AtomicLong(0L)

    @Volatile
    private var vdBinder: IBinder? = null

    @Volatile
    private var vdBinderVersion: Int = 0

    private val focusFallbackInFlight = ConcurrentHashMap.newKeySet<Int>()
    private val orphanVdTaskScanStarted = AtomicBoolean(false)
    private val orphanVdTasksByPackage = ConcurrentHashMap<String, List<Int>>()

    private fun hasPendingLaunchOnDisplay(displayId: Int): Boolean = synchronized(lock) {
        slots.values.any { holder -> holder.displayId == displayId && holder.pendingLaunch != null }
    }

    private fun scanOrphanVdTasksIfNeeded(appCtx: Context) {
        if (!isVirtualDisplayModeEffective(appCtx)) return
        if (!orphanVdTaskScanStarted.compareAndSet(false, true)) return
        val tasks = runCatching { RootSvcWmBridge.listTasks(appCtx) }
            .onFailure { err ->
                orphanVdTaskScanStarted.set(false)
                Log.w(TAG, "orphan VD task scan failed: ${err.message}")
            }
            .getOrNull() ?: return
        if (tasks.isEmpty()) {
            orphanVdTaskScanStarted.set(false)
            return
        }
        val orphans = selectOrphanVdTasksByPackage(
            tasks = tasks,
            ownPackage = appCtx.packageName,
            safeToForceStop = { pkg -> isPackageSafeToForceStop(appCtx, pkg) },
        )
        if (orphans.isNotEmpty()) {
            orphanVdTasksByPackage.putAll(orphans)
            Log.w(
                TAG,
                "orphan VD tasks detected packages=${orphans.keys} taskIds=${orphans.values.flatten()}",
            )
            DclLogRecorder.log(
                "VD",
                "orphanTasksDetected packages=${orphans.keys} taskIds=${orphans.values.flatten()}",
            )
        }
    }

    private fun cleanupOrphanVdTaskIfNeeded(appCtx: Context, packageName: String) {
        scanOrphanVdTasksIfNeeded(appCtx)
        val orphanTaskIds = orphanVdTasksByPackage.remove(packageName) ?: return
        val knownInCurrentProcess = synchronized(lock) {
            slots.values.any { holder ->
                holder.currentPackage == packageName || holder.packages.containsKey(packageName)
            }
        }
        if (knownInCurrentProcess || !isPackageSafeToForceStop(appCtx, packageName)) return

        Log.w(
            TAG,
            "cleaning orphan VD task pkg=$packageName taskIds=$orphanTaskIds before fresh launch",
        )
        DclLogRecorder.log(
            "VD",
            "orphanTaskCleanup pkg=$packageName taskIds=$orphanTaskIds",
        )
        orphanTaskIds.forEach { taskId ->
            runCatching { RootSvcWmBridge.dismissTask(appCtx, taskId) }
        }
        val stopRes = runCatching { RootSvcWmBridge.forceStopPackage(appCtx, packageName) }.getOrNull()
        if (stopRes == null || !stopRes.ok) {
            Log.w(
                TAG,
                "orphan VD force-stop failed pkg=$packageName backend=${stopRes?.backend} detail=${stopRes?.detail}",
            )
        }
    }

    private val vdInputClient = VdAgentInputClient {
        vdBinder?.takeIf { it.isBinderAlive && vdBinderVersion == Protocol.VERSION }
    }.apply {
        setFocusResultListener { displayId, ok, details ->
            programWindowFocusWaiters.remove(displayId)?.complete(ok)
            val msg = "focusResult displayId=$displayId ok=$ok $details"
            if (ok) {
                Log.i(TAG, msg)
                DclLogRecorder.log("VD_FOCUS", msg)
            } else {
                if (lastFocusedDisplayId == displayId) {
                    lastFocusedDisplayId = -1
                }
                Log.w(TAG, msg)
                DclLogRecorder.log("VD_FOCUS", msg)
                val shouldFallbackToHelper = details.startsWith("infos_null") ||
                    details.startsWith("infos_empty") ||
                    details.startsWith("no_task_on_display") ||
                    details.startsWith("binder_unavailable") ||
                    details.startsWith("transact_")
                if (shouldFallbackToHelper && displayId > 0) {
                    if (focusFallbackInFlight.add(displayId)) {
                        scope.launch {
                            try {
                                val fallbackRes = runCatching {
                                    val appCtx = appContext
                                    if (appCtx != null) {
                                        RootSvcVdBridge.focusDisplay(appCtx, displayId)
                                    } else {
                                        DclwmClient().focusDisplay(displayId)
                                    }
                                }
                                if (fallbackRes.isSuccess) {
                                    val currentTargetDisplayId = synchronized(lock) {
                                        slots.getValue(lastTouchedSlot).displayId
                                    }
                                    if (currentTargetDisplayId == displayId) {
                                        lastFocusedDisplayId = displayId
                                    }
                                    DclLogRecorder.log(
                                        "VD_FOCUS",
                                        "focusFallbackDclwm displayId=$displayId ok=true",
                                    )
                                } else {
                                    val err = fallbackRes.exceptionOrNull()
                                    DclLogRecorder.log(
                                        "VD_FOCUS",
                                        "focusFallbackDclwm displayId=$displayId ok=false err=${err?.javaClass?.simpleName}:${err?.message}",
                                    )
                                    LauncherVirtualDisplayFocusController.restoreHostWindowFocusAfterVdFailure(
                                        displayId = displayId,
                                        source = "dclwm_fallback",
                                    )
                                }
                            } finally {
                                focusFallbackInFlight.remove(displayId)
                            }
                        }
                    }
                } else if (displayId > 0 && !focusFallbackInFlight.contains(displayId)) {
                    if (shouldDeferFocusFailureFallback(details, hasPendingLaunchOnDisplay(displayId))) {
                        Log.w(
                            TAG,
                            "focusFailureDeferred displayId=$displayId details=$details reason=launch_pending",
                        )
                        DclLogRecorder.log(
                            "VD_FOCUS",
                            "focusFailureDeferred displayId=$displayId details=$details reason=launch_pending",
                        )
                    } else {
                        LauncherVirtualDisplayFocusController.restoreHostWindowFocusAfterVdFailure(
                            displayId = displayId,
                            source = "agent_result",
                        )
                        if (details.startsWith("focus_mismatch") &&
                            isVisibleAdoptedDisplay(displayId)
                        ) {
                            appContext?.let { ctx ->
                                scheduleReconcileBurst(
                                    appCtx = ctx,
                                    delaysMs = VD_POST_ADOPT_RECONCILE_DELAYS_MS,
                                    source = "post_adopt_focus_mismatch",
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    private val slots = VirtualDisplaySlot.values().associateWith { SlotHolder(it) }
    private val groupLastAllocatedSlot = mutableMapOf<VirtualDisplayGroup, VirtualDisplaySlot>()
    private val packageGroupHintsCache = ConcurrentHashMap<String, PackageGroupHints>()

    @Volatile
    private var taskMonitorJob: Job? = null

    /** Serializes periodic and post-Back task reconciliation passes. */
    private val reconcileMutex = Mutex()

    @Volatile
    private var postBackReconcileJob: Job? = null

    /** Packages known to have been launched into one of our virtual displays. */
    private val packagesOnVirtualDisplays = ConcurrentHashMap.newKeySet<String>()

    @Volatile
    private var lastTouchedSlot: VirtualDisplaySlot = VirtualDisplaySlot.PRIMARY

    @Volatile
    private var lastFocusedDisplayId: Int = -1

    private val dirtyFocusCacheDisplays = ConcurrentHashMap.newKeySet<Int>()
    private val programWindowFocusWaiters = ConcurrentHashMap<Int, CompletableDeferred<Boolean>>()
    @Volatile
    private var programWindowWakeJob: Job? = null

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var stateBeforeAvm: VirtualDisplayUiState? = null

    @Volatile
    private var stateBeforeSettings: VirtualDisplayUiState? = null

    @Volatile
    private var interactiveSplitOriginalState: VirtualDisplayUiState? = null

    /** Free-window slots whose app task is being dismissed before the VD is released. */
    private val freeWindowClosesInFlight = mutableSetOf<VirtualDisplaySlot>()

    /** Program-window IDs whose app task is currently being dismissed before VD release. */
    private val programWindowClosesInFlight = mutableSetOf<String>()

    /**
     * Program-window IDs explicitly closed by the user during this launcher session so
     * [autoLaunchProgramWindowsOnVisibleDesktop] does not immediately reopen them after
     * returning to the desktop or switching pages. Cleared when reopened manually.
     */
    private val manuallyClosedProgramWindowIds = ConcurrentHashMap.newKeySet<String>()

    @Volatile
    private var interactiveSplitPickerOnLeft: Boolean = false

    @Volatile
    private var freeformFallbackActive: Boolean = false

    @Volatile
    private var passiveWarningShownAtMs: Long = 0L

    @Volatile
    private var launchWarningShown: Boolean = false

    private var pendingFallbackLaunch: PendingFallbackLaunch? = null

    private val _freeformFallbackActiveFlow = MutableStateFlow(false)
    val freeformFallbackActiveFlow: StateFlow<Boolean> = _freeformFallbackActiveFlow.asStateFlow()

    private val _uiState = MutableStateFlow(VirtualDisplayUiState())
    val uiState: StateFlow<VirtualDisplayUiState> = _uiState.asStateFlow()
    private val _visibleSplitResizeInProgress = MutableStateFlow(false)
    val visibleSplitResizeInProgressFlow: StateFlow<Boolean> = _visibleSplitResizeInProgress.asStateFlow()
    private val _programWindowSessions = MutableStateFlow<Map<String, VirtualDisplayProgramWindowSession>>(emptyMap())
    val programWindowSessions: StateFlow<Map<String, VirtualDisplayProgramWindowSession>> =
        _programWindowSessions.asStateFlow()
    private val _desktopPageScrolling = MutableStateFlow(false)
    val desktopPageScrolling: StateFlow<Boolean> = _desktopPageScrolling.asStateFlow()
    private data class PendingDeferredPause(
        val displayId: Int,
        val reason: VdPauseReason,
        val generation: Long,
        val source: String,
    )

    private val pendingDeferredPausesBySlot =
        LinkedHashMap<VirtualDisplaySlot, MutableMap<VdPauseReason, PendingDeferredPause>>()
    @Volatile
    private var programWindowPageIndex: Int = -1
    @Volatile
    private var programWindowReconcileGeneration: Long = 0L
    @Volatile
    private var programWindowAutoLaunchReady: Boolean = false
    private var programWindowAutoLaunchScheduled: Boolean = false
    private var programWindowAutoLaunchDelayJob: Job? = null
    private var programWindowAutoLaunchQueueJob: Job? = null
    private var programWindowAutoLaunchQueuePage: Int = -1
    private var lastProgramWindowAutoLaunchAtMs: Long? = null

    init {
        scope.launch {
            var lastMainCovered: Boolean? = null
            _uiState.collect { state ->
                val mainCovered = state.hasAnyVisible && !state.isFreeWindowDesktopExposed
                if (mainCovered != lastMainCovered) {
                    val ctx = appContext ?: return@collect
                    lastMainCovered = mainCovered
                    mainHandler.post {
                        reconcileProgramWindowVisibility(ctx, source = "main_vd_coverage")
                    }
                }
            }
        }
    }

    fun isFreeformFallbackActive(): Boolean = freeformFallbackActive

    fun isVirtualDisplayModeEffective(context: Context): Boolean =
        resolveEffectiveVirtualDisplayMode(
            settingEnabled = LauncherAppConfigStore.experimentalVirtualDisplayMode(context),
            freeformFallbackActive = freeformFallbackActive,
        )

    fun resetFreeformFallback() {
        val wasFallback = freeformFallbackActive
        freeformFallbackActive = false
        _freeformFallbackActiveFlow.value = false
        passiveWarningShownAtMs = 0L
        launchWarningShown = false
        if (wasFallback) {
            Log.i(TAG, "resetFreeformFallback: VD mode re-armed")
            DclLogRecorder.log("VD", "resetFreeformFallback: VD mode re-armed")
        }
    }

    fun onDclwmAvailable(
        context: Context? = null,
        triggerProgramWindowAutoLaunch: Boolean = false,
    ) {
        resetFreeformFallback()
        if (triggerProgramWindowAutoLaunch && context != null) {
            val appCtx = context.applicationContext
            mainHandler.post {
                autoLaunchProgramWindowsOnVisibleDesktop(appCtx, source = "vd_recovered")
            }
        }
    }

    fun onDclwmUnavailable(context: Context, reason: String) {
        val appCtx = context.applicationContext
        appContext = appCtx
        val alreadyFallback = freeformFallbackActive
        freeformFallbackActive = true
        _freeformFallbackActiveFlow.value = true
        Log.w(TAG, "onDclwmUnavailable reason=$reason alreadyFallback=$alreadyFallback")
        DclLogRecorder.log("VD", "onDclwmUnavailable reason=$reason alreadyFallback=$alreadyFallback")
        LauncherNavLogger.logNavError(
            action = "VD_FALLBACK_FREEFORM",
            source = "dclwm_unavailable",
            reason = reason,
        )
        if (!alreadyFallback) {
            mainHandler.post {
                showRootUnavailableWarning(appCtx, fromLaunch = false)
            }
        }
    }

    fun notifyLimitedModeWarningOnLaunchIfFallback(context: Context) {
        if (!freeformFallbackActive) return
        val appCtx = context.applicationContext
        val showRunnable = Runnable {
            showRootUnavailableWarning(appCtx, fromLaunch = true)
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            showRunnable.run()
        } else {
            mainHandler.post(showRunnable)
        }
    }

    private fun showRootUnavailableWarning(context: Context, fromLaunch: Boolean) {
        val now = SystemClock.elapsedRealtime()
        if (!shouldShowLimitedModeWarning(
                fromLaunch = fromLaunch,
                launchWarningShown = launchWarningShown,
                passiveWarningShownAtMs = passiveWarningShownAtMs,
                nowMs = now,
            )
        ) {
            return
        }
        if (fromLaunch) {
            launchWarningShown = true
        } else {
            passiveWarningShownAtMs = now
        }
        val toastContext = LauncherHomeActivityHolder.instance
            ?.takeUnless { it.isFinishing || it.isDestroyed }
            ?: context.applicationContext
        Toast.makeText(
            toastContext,
            toastContext.getString(R.string.launcher_vd_root_unavailable_warning),
            Toast.LENGTH_LONG,
        ).show()
    }

    fun hasVisibleDisplays(): Boolean = _uiState.value.hasAnyVisible

    /** Visible VDs that still cover the desktop (a shrunken free window does not). */
    fun hasVisibleDisplaysOccludingDesktop(): Boolean {
        val state = _uiState.value
        return state.hasAnyVisible && !state.isFreeWindowDesktopExposed
    }

    fun isDesktopExposedByFreeWindow(): Boolean = _uiState.value.isFreeWindowDesktopExposed

    private fun freeWindowMinSizePx(context: Context): Pair<Int, Int> {
        // Compose hosts layouts inside LauncherDevScaleProvider, so the physical pixel
        // minimum must use the same scaled density or the surface and hit areas diverge.
        val density = context.resources.displayMetrics.density * LauncherDevScaleState.scale
        return resolveFreeWindowMinSizePx(density)
    }

    private fun applyFreeWindowState(
        previous: VirtualDisplayUiState,
        updated: VirtualDisplayUiState,
        context: Context?,
    ) {
        _uiState.value = updated
        if (previous.isFreeWindowDesktopExposed != updated.isFreeWindowDesktopExposed) {
            context?.let { DclUiStateNotifier.notifyUiStateChanged(it, immediate = true) }
            LauncherVirtualDisplayFocusController.syncHostWindowFocus(
                context = context,
                reason = "free_window_exposure",
            )
        }
    }

    /**
     * The work area is measured by [LauncherVirtualDisplayOverlay] (it depends on sidebar,
     * floating margins and layout mode). Clamp the saved free-window geometry only after
     * those measurements arrive and after a real work-area change.
     */
    fun updateFreeWindowWorkArea(workWidth: Int, workHeight: Int) {
        if (workWidth <= 0 || workHeight <= 0) return
        val current = _uiState.value
        if (current.mode != VirtualDisplayLayoutMode.FREE_WINDOW) return
        val context = appContext ?: return
        val (minWidth, minHeight) = freeWindowMinSizePx(context)
        val savedBounds = current.freeWindowBounds
        val dimensionsChanged = current.freeWindowWorkWidth != workWidth ||
            current.freeWindowWorkHeight != workHeight
        val wasFullForOldWorkArea = dimensionsChanged && (
            savedBounds == null ||
                isFreeWindowFullBounds(
                    savedBounds,
                    current.freeWindowWorkWidth,
                    current.freeWindowWorkHeight,
                )
            )
        val normalized = if (savedBounds == null || wasFullForOldWorkArea) {
            null
        } else {
            clampFreeWindowBounds(
                bounds = savedBounds,
                workWidth = workWidth,
                workHeight = workHeight,
                minWidth = minWidth,
                minHeight = minHeight,
            )
        }
        val normalizedExtras = current.additionalFreeWindows.map { entry ->
            entry.copy(
                bounds = entry.bounds?.let { bounds ->
                    clampFreeWindowBounds(
                        bounds = bounds,
                        workWidth = workWidth,
                        workHeight = workHeight,
                        minWidth = minWidth,
                        minHeight = minHeight,
                    )
                },
            )
        }
        if (!dimensionsChanged &&
            normalized == current.freeWindowBounds &&
            normalizedExtras == current.additionalFreeWindows
        ) {
            return
        }
        val updated = current.copy(
            freeWindowBounds = normalized,
            freeWindowWorkWidth = workWidth,
            freeWindowWorkHeight = workHeight,
            additionalFreeWindows = normalizedExtras,
            revision = seqGen.incrementAndGet(),
        )
        applyFreeWindowState(current, updated, context)
    }

    fun beginFreeWindowTransform(slot: VirtualDisplaySlot): Boolean {
        val current = _uiState.value
        if (current.mode != VirtualDisplayLayoutMode.FREE_WINDOW ||
            current.freeWindowEntryForSlot(slot) == null
        ) {
            return false
        }
        _visibleSplitResizeInProgress.value = true
        return true
    }

    fun abortFreeWindowTransform() {
        _visibleSplitResizeInProgress.value = false
    }

    fun previewFreeWindowBounds(slot: VirtualDisplaySlot, bounds: VirtualDisplayWindowBounds) {
        val current = _uiState.value
        if (current.mode != VirtualDisplayLayoutMode.FREE_WINDOW) return
        val entry = current.freeWindowEntryForSlot(slot) ?: return
        val context = appContext ?: return
        val (minWidth, minHeight) = freeWindowMinSizePx(context)
        val clamped = clampFreeWindowBounds(
            bounds = bounds,
            workWidth = current.freeWindowWorkWidth,
            workHeight = current.freeWindowWorkHeight,
            minWidth = minWidth,
            minHeight = minHeight,
        )
        if (entry.bounds == clamped) return
        val updated = current.withFreeWindowBounds(
            slot = slot,
            bounds = clamped,
            revision = seqGen.incrementAndGet(),
        )
        applyFreeWindowState(
            previous = current,
            updated = updated,
            context = context,
        )
    }

    fun finishFreeWindowTransform(slot: VirtualDisplaySlot, bounds: VirtualDisplayWindowBounds) {
        _visibleSplitResizeInProgress.value = false
        val current = _uiState.value
        if (current.mode != VirtualDisplayLayoutMode.FREE_WINDOW) {
            return
        }
        val entry = current.freeWindowEntryForSlot(slot) ?: return
        val context = appContext ?: return
        val (minWidth, minHeight) = freeWindowMinSizePx(context)
        val clamped = clampFreeWindowBounds(
            bounds = bounds,
            workWidth = current.freeWindowWorkWidth,
            workHeight = current.freeWindowWorkHeight,
            minWidth = minWidth,
            minHeight = minHeight,
        )
        val isFull = isFreeWindowFullBounds(
            clamped,
            current.freeWindowWorkWidth,
            current.freeWindowWorkHeight,
        )
        val storedForPrefs = if (isFull) {
            null
        } else {
            clamped
        }
        val storedForState = if (slot == current.primarySlot) storedForPrefs else clamped
        applyFreeWindowState(
            previous = current,
            updated = current.withFreeWindowBounds(
                slot = slot,
                bounds = storedForState,
                revision = seqGen.incrementAndGet(),
            ),
            context = context,
        )
        LauncherAppConfigStore.setVirtualDisplayFreeWindowBounds(
            context = context,
            packageName = entry.packageName,
            bounds = storedForPrefs,
        )
    }

    fun cancelFreeWindowTransform(slot: VirtualDisplaySlot, startBounds: VirtualDisplayWindowBounds) {
        _visibleSplitResizeInProgress.value = false
        val current = _uiState.value
        if (current.mode != VirtualDisplayLayoutMode.FREE_WINDOW) return
        if (current.freeWindowEntryForSlot(slot) == null) return
        val context = appContext ?: return
        val (minWidth, minHeight) = freeWindowMinSizePx(context)
        val clamped = clampFreeWindowBounds(
            bounds = startBounds,
            workWidth = current.freeWindowWorkWidth,
            workHeight = current.freeWindowWorkHeight,
            minWidth = minWidth,
            minHeight = minHeight,
        )
        val isFull = isFreeWindowFullBounds(
            clamped,
            current.freeWindowWorkWidth,
            current.freeWindowWorkHeight,
        )
        val storedForState = if (slot == current.primarySlot && isFull) {
            null
        } else {
            clamped
        }
        applyFreeWindowState(
            previous = current,
            updated = current.withFreeWindowBounds(
                slot = slot,
                bounds = storedForState,
                revision = seqGen.incrementAndGet(),
            ),
            context = context,
        )
    }

    /**
     * Closes one free-window virtual screen together with the app task shown in it.
     * The task is dismissed before the VD slot is released (the same ordering as
     * [closeProgramWindow]): releasing a display that still hosts a live task lets Android
     * move that task to display 0, where it would pop up above the launcher.
     */
    fun closeFreeWindow(slot: VirtualDisplaySlot) {
        val current = _uiState.value
        if (current.mode != VirtualDisplayLayoutMode.FREE_WINDOW) return
        val entry = current.freeWindowEntryForSlot(slot) ?: return
        if (entry.packageName.isBlank()) return
        synchronized(lock) {
            if (!freeWindowClosesInFlight.add(slot)) return
        }
        LauncherExternalFullscreenAdoption.suppressPackage(
            packageName = entry.packageName,
            reason = "free_window_close:$slot",
        )
        val releaseAfterDismiss = {
            mainHandler.post {
                synchronized(lock) { freeWindowClosesInFlight.remove(slot) }
                val state = _uiState.value
                if (state.mode == VirtualDisplayLayoutMode.FREE_WINDOW &&
                    state.freeWindowEntryForSlot(slot)?.packageName == entry.packageName
                ) {
                    releaseSlot(
                        slot = slot,
                        reason = "free_window_closed",
                        expectedPackage = entry.packageName,
                    )
                }
            }
        }
        val appCtx = appContext
        val displayId = synchronized(lock) { slots.getValue(slot).displayId }
        if (appCtx == null || displayId <= 0) {
            releaseAfterDismiss()
            return
        }
        scope.launch {
            try {
                dismissPackageTasksOnDisplayAndWait(
                    appCtx = appCtx,
                    packageName = entry.packageName,
                    displayId = displayId,
                    source = "free_window_close:$slot",
                )
            } finally {
                releaseAfterDismiss()
            }
        }
    }

    private suspend fun dismissPackageTasksOnDisplayAndWait(
        appCtx: Context,
        packageName: String,
        displayId: Int,
        source: String,
    ) {
        val startedAtMs = SystemClock.elapsedRealtime()
        val initialTasks = runCatching { RootSvcWmBridge.listTasks(appCtx) }
            .getOrNull()
            ?.let { tasksForPackageOnDisplay(it, packageName, displayId) }
            .orEmpty()
        if (initialTasks.isEmpty()) {
            val summary =
                "dismissTasksOnDisplay source=$source pkg=$packageName displayId=$displayId tasks=[]"
            Log.w(TAG, summary)
            DclLogRecorder.log("VD", summary)
            return
        }
        val initialResults = initialTasks.map { task ->
            val res = runCatching { RootSvcWmBridge.dismissTask(appCtx, task.id) }.getOrNull()
            val detail = res?.detail?.takeIf { it.isNotBlank() }?.let { "($it)" }.orEmpty()
            "${task.id}:${res?.ok == true}$detail"
        }
        val deadlineMs = startedAtMs + VD_DISMISS_WAIT_TIMEOUT_MS
        var retried = false
        var remainingTasks = initialTasks
        while (SystemClock.elapsedRealtime() < deadlineMs) {
            delay(VD_DISMISS_WAIT_POLL_MS)
            val polled = runCatching { RootSvcWmBridge.listTasks(appCtx) }.getOrNull() ?: continue
            remainingTasks = tasksForPackageOnDisplay(polled, packageName, displayId)
            if (remainingTasks.isEmpty()) break
            if (!retried && SystemClock.elapsedRealtime() - startedAtMs >= VD_DISMISS_RETRY_AFTER_MS) {
                retried = true
                remainingTasks.forEach { task ->
                    runCatching { RootSvcWmBridge.dismissTask(appCtx, task.id) }
                }
            }
        }
        val elapsedMs = SystemClock.elapsedRealtime() - startedAtMs
        val remainingIds = remainingTasks.map { it.id }
        val summary =
            "dismissTasksOnDisplay source=$source pkg=$packageName displayId=$displayId " +
                "dismissed=[${initialResults.joinToString(",")}] remaining=$remainingIds " +
                "retried=$retried elapsedMs=$elapsedMs"
        Log.w(TAG, summary)
        DclLogRecorder.log("VD", summary)
    }

    /**
     * Moves the clicked free-window app into the regular work-area layout (EMBEDDED).
     * Its VD slot, display and Android task are reused without a relaunch; the other free
     * windows leave the visible layout and keep their saved geometry for the next launch.
     */
    fun openFreeWindowInWorkArea(slot: VirtualDisplaySlot): Boolean {
        val appCtx = appContext ?: return false
        val current = _uiState.value
        val updated = virtualDisplayStateAfterFreeWindowExpanded(
            state = current,
            slot = slot,
            revision = seqGen.incrementAndGet(),
        ) ?: return false
        val packageName = updated.primaryPackage ?: return false
        persistFreeWindowBounds(appCtx, current)
        interactiveSplitOriginalState = null
        _visibleSplitResizeInProgress.value = false
        lastTouchedSlot = slot
        lastFocusedDisplayId = -1
        _uiState.value = updated
        val displayId = synchronized(lock) { slots.getValue(slot).displayId }
        if (displayId > 0) {
            LauncherVdPauseController.resumeDisplay(
                displayId = displayId,
                reason = null,
                source = "free_window_to_work_area",
            )
        }
        hideInactiveSurfaces(updated.visibleVirtualDisplaySlots())
        LauncherActiveAppTracker.onAppLaunched(
            packageName = packageName,
            topActivityClass = null,
            isFullscreen = false,
            launchMode = LauncherAppLaunchMode.EMBEDDED,
        )
        LauncherHistoryTracker.recordLaunch(
            appCtx,
            LaunchedTarget.SingleApp(packageName),
            isExplicit = true,
        )
        DclUiStateNotifier.notifyUiStateChanged(appCtx, immediate = true)
        LauncherVirtualDisplayFocusController.syncHostWindowFocus(
            appCtx,
            reason = "free_window_to_work_area",
        )
        ensureTaskMonitor(appCtx)
        Log.w(TAG, "openFreeWindowInWorkArea slot=$slot pkg=$packageName")
        DclLogRecorder.log("VD", "openFreeWindowInWorkArea slot=$slot pkg=$packageName")
        return true
    }

    private fun persistFreeWindowBounds(context: Context, state: VirtualDisplayUiState) {
        if (state.mode != VirtualDisplayLayoutMode.FREE_WINDOW) return
        state.visibleFreeWindowEntries().forEach { entry ->
            val stored = if (isFreeWindowFullBounds(
                    entry.bounds,
                    state.freeWindowWorkWidth,
                    state.freeWindowWorkHeight,
                )
            ) {
                null
            } else {
                entry.bounds
            }
            LauncherAppConfigStore.setVirtualDisplayFreeWindowBounds(
                context,
                entry.packageName,
                stored,
            )
        }
    }

    /** After a slot promotes its underlying app, restore that app's own single-window layout. */
    private fun applyConfiguredLayoutForPromotedPackage(
        context: Context,
        state: VirtualDisplayUiState,
        packageName: String,
        revision: Long,
    ): VirtualDisplayUiState {
        if (!state.hasAnyVisible ||
            state.mode == VirtualDisplayLayoutMode.SPLIT ||
            state.primaryPackage != packageName
        ) {
            return state
        }
        val layoutMode = LauncherAppConfigStore.appLaunchMode(context, packageName)
            .toVirtualDisplayLayoutMode()
        val restoredBounds = if (layoutMode == VirtualDisplayLayoutMode.FREE_WINDOW) {
            LauncherAppConfigStore.virtualDisplayFreeWindowBounds(context, packageName)
        } else {
            null
        }
        return state.copy(
            mode = layoutMode,
            freeWindowBounds = restoredBounds,
            freeWindowWorkWidth = if (layoutMode == VirtualDisplayLayoutMode.FREE_WINDOW) {
                state.freeWindowWorkWidth
            } else {
                0
            },
            freeWindowWorkHeight = if (layoutMode == VirtualDisplayLayoutMode.FREE_WINDOW) {
                state.freeWindowWorkHeight
            } else {
                0
            },
            additionalFreeWindows = if (layoutMode == VirtualDisplayLayoutMode.FREE_WINDOW) {
                state.additionalFreeWindows
            } else {
                emptyList()
            },
            revision = revision,
        )
    }

    private fun isProgramWindowSlotClean(holder: SlotHolder): Boolean =
        holder.displayId <= 0 &&
            !holder.attachedToAgent &&
            holder.currentSurface == null &&
            holder.pendingDetachSurface == null &&
            holder.pendingLaunch == null &&
            holder.currentPackage == null &&
            holder.packages.isEmpty()

    private fun programWindowSlotsLocked(): Set<VirtualDisplaySlot> =
        _programWindowSessions.value.values.mapTo(mutableSetOf()) { it.slot }

    private fun clearProgramWindowSessionsLocked() {
        programWindowAutoLaunchQueueJob?.cancel()
        programWindowAutoLaunchQueueJob = null
        programWindowAutoLaunchQueuePage = -1
        if (_programWindowSessions.value.isNotEmpty()) {
            _programWindowSessions.value = emptyMap()
        }
        LauncherProgramWindowSnapshotStore.clearAll()
        programWindowReconcileGeneration++
    }

    private fun chooseProgramWindowSlotLocked(): VirtualDisplaySlot? {
        val occupied = _uiState.value.visibleVirtualDisplaySlots() +
            _programWindowSessions.value.values.mapTo(mutableSetOf()) { it.slot }
        val candidates = VirtualDisplaySlot.values().filterNot { it in occupied }
        return candidates.firstOrNull { isProgramWindowSlotClean(slots.getValue(it)) }
            ?: candidates.firstOrNull()
    }

    /**
     * Opens [packageName] in the VD bound to the program-window widget [windowId]. The Compose
     * widget renders a [VirtualDisplaySurfaceHost]; its surface attach completes the pending
     * launch. The desktop itself stays active (the main VD state is not changed).
     */
    fun openProgramWindow(
        context: Context,
        windowId: String,
        packageName: String,
        pageIndex: Int,
        viewUri: String? = null,
    ): Boolean {
        if (windowId.isBlank() || packageName.isBlank()) return false
        val appCtx = context.applicationContext
        if (!isVirtualDisplayModeEffective(appCtx)) return false
        appContext = appCtx
        manuallyClosedProgramWindowIds.remove(windowId)
        LauncherExternalFullscreenAdoption.clearSuppression(packageName)
        val existing = synchronized(lock) { _programWindowSessions.value[windowId] }
        if (existing != null) {
            return existing.packageName == packageName
        }

        val candidate = synchronized(lock) { chooseProgramWindowSlotLocked() } ?: return false
        val expectedPackage = synchronized(lock) { slots.getValue(candidate).currentPackage }
        val needsRelease = synchronized(lock) { !isProgramWindowSlotClean(slots.getValue(candidate)) }
        if (needsRelease) {
            releaseSlot(
                slot = candidate,
                reason = "program_window_alloc",
                expectedPackage = expectedPackage,
            )
        }

        val created = synchronized(lock) {
            if (candidate in _uiState.value.visibleVirtualDisplaySlots() ||
                _programWindowSessions.value.values.any { it.slot == candidate }
            ) {
                return@synchronized false
            }
            val holder = slots.getValue(candidate)
            if (!isProgramWindowSlotClean(holder)) return@synchronized false
            val token = seqGen.incrementAndGet()
            holder.packages[packageName] = PackageTaskState(packageName, token)
            holder.currentPackage = packageName
            holder.pendingLaunch = PendingLaunch(token, packageName, null, viewUri)
            holder.activeLaunchJob?.cancel()
            holder.activeLaunchJob = null
            val overlayCovered = isOverlayCoveringProgramWindows(appCtx)
            _programWindowSessions.value =
                _programWindowSessions.value + (
                    windowId to VirtualDisplayProgramWindowSession(
                        windowId = windowId,
                        packageName = packageName,
                        slot = candidate,
                        pageIndex = pageIndex,
                        coveredByOverlay = overlayCovered,
                        generation = token,
                        openedInProgramWindow = true,
                    )
                    )
            lastTouchedSlot = candidate
            lastFocusedDisplayId = -1
            packagesOnVirtualDisplays += packageName
            true
        }
        if (created) {
            Log.w(TAG, "openProgramWindow window=$windowId pkg=$packageName page=$pageIndex slot=$candidate")
            ensureTaskMonitor(appCtx)
        }
        return created
    }

    /**
     * Attempts to deliver a destination route deep link directly into a matching program-window
     * widget on the currently settled desktop page (either an already running session or a cold
     * widget on that page). Returns the target package name on success, or null when the caller
     * should fall back to launching the navigator in the main work area (EMBEDDED).
     */
    fun launchDestinationInProgramWindow(
        context: Context,
        packages: List<String>,
        resolveUrl: (packageName: String) -> String,
    ): String? {
        if (packages.isEmpty()) return null
        val appCtx = context.applicationContext
        if (!isVirtualDisplayModeEffective(appCtx)) return null
        appContext = appCtx
        val mainCoversDesktop = _uiState.value.let {
            it.hasAnyVisible && !it.isFreeWindowDesktopExposed
        }
        val currentPage = (
            programWindowPageIndex.takeIf { it >= 0 }
                ?: LauncherAppConfigStore.homeCurrentPage(appCtx)
            ).coerceIn(0, HOME_PAGE_COUNT - 1)
        val widgetsOnCurrentPage = LauncherHomeStore.loadItems(appCtx, page = currentPage)
            .filterIsInstance<LauncherHomeItem.ProgramWindow>()
        val sessionsOnCurrentPage = synchronized(lock) {
            _programWindowSessions.value.values.filter { session ->
                session.pageIndex == currentPage &&
                    slots.getValue(session.slot).let { holder ->
                        holder.currentPackage == session.packageName && holder.displayId > 0
                    }
            }
        }
        val target = resolveDestinationProgramWindowTarget(
            packages = packages,
            currentPage = currentPage,
            mainCoversDesktop = mainCoversDesktop,
            sessionsOnCurrentPage = sessionsOnCurrentPage,
            widgetsOnCurrentPage = widgetsOnCurrentPage,
        ) ?: return null

        return when (target) {
            is DestinationProgramWindowTarget.ActiveSession -> {
                val (slot, displayId) = synchronized(lock) {
                    val session = _programWindowSessions.value[target.windowId] ?: return@synchronized null
                    if (session.suspended || session.packageName != target.packageName) {
                        return@synchronized null
                    }
                    val holder = slots.getValue(session.slot)
                    if (holder.currentPackage != target.packageName || holder.displayId <= 0) {
                        return@synchronized null
                    }
                    session.slot to holder.displayId
                } ?: return null
                val packageUrl = resolveUrl(target.packageName)
                val intent = buildDestinationViewIntent(target.packageName, packageUrl)
                LauncherVdPauseController.resumeDisplay(
                    displayId = displayId,
                    reason = null,
                    source = "destination_program_window:${target.packageName}",
                )
                val options = ActivityOptions.makeBasic()
                    .setLaunchDisplayId(displayId)
                    .toBundle()
                val launched = runCatching {
                    appCtx.startActivity(intent, options)
                    true
                }.onFailure { error ->
                    Log.w(
                        TAG,
                        "launchDestinationInProgramWindow failed window=${target.windowId} " +
                            "slot=$slot displayId=$displayId pkg=${target.packageName}: ${error.message}",
                    )
                }.getOrDefault(false)
                if (!launched) return null
                synchronized(lock) {
                    lastTouchedSlot = slot
                }
                requestDisplayFocus(
                    displayId = displayId,
                    slot = slot,
                    reason = "destination_program_window:${target.packageName}",
                )
                Log.w(
                    TAG,
                    "launchDestinationInProgramWindow delivered window=${target.windowId} " +
                        "slot=$slot displayId=$displayId pkg=${target.packageName}",
                )
                DclLogRecorder.log(
                    "VD",
                    "launchDestinationInProgramWindow window=${target.windowId} " +
                        "slot=$slot displayId=$displayId pkg=${target.packageName}",
                )
                target.packageName
            }
            is DestinationProgramWindowTarget.ColdWidget -> {
                val packageUrl = resolveUrl(target.packageName)
                val updatedPending = synchronized(lock) {
                    val existing = _programWindowSessions.value[target.windowId] ?: return@synchronized null
                    if (existing.packageName != target.packageName || existing.suspended) {
                        return@synchronized false
                    }
                    val holder = slots.getValue(existing.slot)
                    val pending = holder.pendingLaunch
                    if (holder.displayId <= 0 && pending != null) {
                        holder.pendingLaunch = pending.copy(viewUri = packageUrl)
                        true
                    } else {
                        false
                    }
                }
                if (updatedPending == true) {
                    return target.packageName
                }
                if (updatedPending == false) {
                    return null
                }
                val opened = openProgramWindow(
                    context = appCtx,
                    windowId = target.windowId,
                    packageName = target.packageName,
                    pageIndex = currentPage,
                    viewUri = packageUrl,
                )
                if (opened) {
                    Log.w(
                        TAG,
                        "launchDestinationInProgramWindow cold-opened window=${target.windowId} " +
                            "pkg=${target.packageName} page=$currentPage",
                    )
                    DclLogRecorder.log(
                        "VD",
                        "launchDestinationInProgramWindow cold-opened window=${target.windowId} " +
                            "pkg=${target.packageName} page=$currentPage",
                    )
                    target.packageName
                } else {
                    null
                }
            }
        }
    }

    /**
     * Closes the VD session for a removed program-window widget, but only if its slot has not
     * already been repurposed by the normal VD layout. The desktop widget itself is persisted
     * by [LauncherHomeStore].
     */
    fun closeProgramWindow(
        windowId: String,
        dismissTask: Boolean = false,
        markManualClose: Boolean = dismissTask,
    ) {
        val session = synchronized(lock) { _programWindowSessions.value[windowId] } ?: return
        if (markManualClose) {
            manuallyClosedProgramWindowIds.add(windowId)
        }
        if (dismissTask) {
            LauncherExternalFullscreenAdoption.suppressPackage(
                packageName = session.packageName,
                reason = "program_window_close:$windowId",
            )
            val appCtx = appContext
            val displayId = synchronized(lock) {
                if (!programWindowClosesInFlight.add(windowId)) return
                slots.getValue(session.slot).displayId
            }
            val finishClose = {
                mainHandler.post {
                    synchronized(lock) { programWindowClosesInFlight.remove(windowId) }
                    val current = _programWindowSessions.value[windowId]
                    if (current != null && current.generation == session.generation) {
                        removeProgramWindowSessionAndRelease(current)
                    }
                }
            }
            if (appCtx != null && displayId > 0) {
                scope.launch {
                    try {
                        dismissPackageTasksOnDisplayAndWait(
                            appCtx = appCtx,
                            packageName = session.packageName,
                            displayId = displayId,
                            source = "program_window_close:$windowId",
                        )
                    } finally {
                        finishClose()
                    }
                }
                return
            }
            synchronized(lock) { programWindowClosesInFlight.remove(windowId) }
        }
        removeProgramWindowSessionAndRelease(session)
    }

    /**
     * Opens the app of a desktop program-window widget in the regular work-area layout
     * (EMBEDDED). The widget's VD slot, display and live task are moved into the main VD
     * state without a relaunch, and the widget returns to its idle state.
     */
    fun openProgramWindowInWorkArea(windowId: String): Boolean {
        val appCtx = appContext ?: return false
        var session: VirtualDisplayProgramWindowSession? = null
        var displayId = -1
        var previousWidth = 0
        var previousHeight = 0
        synchronized(lock) {
            val current = _programWindowSessions.value[windowId] ?: return false
            if (current.suspended) return false
            val holder = slots.getValue(current.slot)
            if (holder.currentPackage != current.packageName || holder.displayId <= 0) return false
            if (current.slot in _uiState.value.visibleVirtualDisplaySlots()) return false
            _programWindowSessions.value = _programWindowSessions.value - windowId
            LauncherProgramWindowSnapshotStore.clear(windowId)
            session = current
            displayId = holder.displayId
            previousWidth = holder.width
            previousHeight = holder.height
        }
        val movedSession = session ?: return false
        val previous = _uiState.value
        if (previous.mode == VirtualDisplayLayoutMode.FREE_WINDOW) {
            persistFreeWindowBounds(appCtx, previous)
        }
        interactiveSplitOriginalState = null
        _visibleSplitResizeInProgress.value = false
        lastTouchedSlot = movedSession.slot
        lastFocusedDisplayId = -1
        _uiState.value = virtualDisplayStateAfterProgramWindowExpanded(
            session = movedSession,
            revision = seqGen.incrementAndGet(),
        )
        LauncherVdPauseController.resumeDisplay(
            displayId = displayId,
            reason = null,
            source = "program_window_to_work_area",
        )
        hideInactiveSurfaces(setOf(movedSession.slot))
        LauncherActiveAppTracker.onAppLaunched(
            packageName = movedSession.packageName,
            topActivityClass = null,
            isFullscreen = false,
            launchMode = LauncherAppLaunchMode.EMBEDDED,
        )
        LauncherHistoryTracker.recordLaunch(
            appCtx,
            LaunchedTarget.SingleApp(movedSession.packageName),
            isExplicit = true,
        )
        DclUiStateNotifier.notifyUiStateChanged(appCtx, immediate = true)
        LauncherVirtualDisplayFocusController.syncHostWindowFocus(
            appCtx,
            reason = "program_window_to_work_area",
        )
        ensureTaskMonitor(appCtx)
        ensureTaskBoundsAfterWorkAreaExpand(
            appCtx = appCtx,
            slot = movedSession.slot,
            displayId = displayId,
            packageName = movedSession.packageName,
            previousWidth = previousWidth,
            previousHeight = previousHeight,
        )
        Log.w(
            TAG,
            "openProgramWindowInWorkArea window=${movedSession.windowId} " +
                "slot=${movedSession.slot} pkg=${movedSession.packageName}",
        )
        DclLogRecorder.log(
            "VD",
            "openProgramWindowInWorkArea window=${movedSession.windowId} " +
                "slot=${movedSession.slot} pkg=${movedSession.packageName}",
        )
        return true
    }

    /**
     * After an expanded widget's host surface is recreated at the full work-area size, make
     * sure a task that was sized for the widget fills the whole virtual display again.
     */
    private fun ensureTaskBoundsAfterWorkAreaExpand(
        appCtx: Context,
        slot: VirtualDisplaySlot,
        displayId: Int,
        packageName: String,
        previousWidth: Int,
        previousHeight: Int,
    ) {
        scope.launch {
            repeat(40) {
                val (width, height) = synchronized(lock) {
                    val holder = slots.getValue(slot)
                    holder.width to holder.height
                }
                if (width > 0 && height > 0 &&
                    (width != previousWidth || height != previousHeight)
                ) {
                    ensureProgramWindowTaskBounds(appCtx, slot, displayId, packageName)
                    return@launch
                }
                delay(50L)
            }
        }
    }

    private fun removeProgramWindowSessionAndRelease(
        session: VirtualDisplayProgramWindowSession,
    ) {
        synchronized(lock) {
            val current = _programWindowSessions.value[session.windowId]
            if (current == null || current.generation != session.generation) return
            _programWindowSessions.value = _programWindowSessions.value - session.windowId
            pendingDeferredPausesBySlot.remove(session.slot)
            LauncherProgramWindowSnapshotStore.clear(session.windowId)
        }
        Log.w(TAG, "closeProgramWindow window=${session.windowId} pkg=${session.packageName} slot=${session.slot}")
        val shouldRelease = synchronized(lock) {
            val holder = slots.getValue(session.slot)
            session.slot !in _uiState.value.visibleVirtualDisplaySlots() &&
                _programWindowSessions.value.values.none { it.slot == session.slot } &&
                holder.currentPackage == session.packageName
        }
        if (shouldRelease) {
            releaseSlot(
                slot = session.slot,
                reason = "program_window_closed",
                expectedPackage = session.packageName,
            )
        }
    }

    fun syncProgramWindowWidgets(windowIds: Set<String>) {
        manuallyClosedProgramWindowIds.retainAll(windowIds)
        val stale = synchronized(lock) {
            _programWindowSessions.value.keys.filterNot { it in windowIds }
        }
        if (stale.isNotEmpty()) {
            Log.w(TAG, "syncProgramWindowWidgets active=${windowIds.size} stale=$stale")
        }
        stale.forEach { closeProgramWindow(it, dismissTask = true, markManualClose = false) }
    }

    /** Explicit Close All: never leave a program-window task/session alive behind a placeholder. */
    fun closeProgramWindowSessionsAfterCloseAll() {
        val ids = synchronized(lock) { _programWindowSessions.value.keys.toList() }
        ids.forEach { closeProgramWindow(it, dismissTask = true, markManualClose = true) }
    }

    private data class ProgramWindowAdoptionCandidate(
        val windowId: String,
        val pageIndex: Int,
    )

    private fun visibleAppSlotPackages(state: VirtualDisplayUiState): List<Pair<VirtualDisplaySlot, String>> =
        when (state.mode) {
            VirtualDisplayLayoutMode.HIDDEN -> emptyList()
            VirtualDisplayLayoutMode.FREE_WINDOW ->
                state.visibleFreeWindowEntries()
                    .filter { it.packageName.isNotBlank() }
                    .map { it.slot to it.packageName }
            VirtualDisplayLayoutMode.SPLIT -> buildList {
                state.primaryPackage?.takeIf { it.isNotBlank() }?.let { add(state.primarySlot to it) }
                state.secondaryPackage?.takeIf { it.isNotBlank() }?.let { add(state.secondarySlot to it) }
            }
            VirtualDisplayLayoutMode.EMBEDDED,
            VirtualDisplayLayoutMode.FULL_WIDTH,
            -> state.primaryPackage?.takeIf { it.isNotBlank() }
                ?.let { listOf(state.primarySlot to it) }
                ?: emptyList()
        }

    private fun programWindowAdoptionCandidates(
        context: Context,
    ): Map<String, List<ProgramWindowAdoptionCandidate>> {
        val currentPage = LauncherAppConfigStore.homeCurrentPage(context)
            .coerceIn(0, HOME_PAGE_COUNT - 1)
        val pages = (0 until HOME_PAGE_COUNT).sortedBy { page ->
            if (page == currentPage) 0 else page + 1
        }
        val result = linkedMapOf<String, MutableList<ProgramWindowAdoptionCandidate>>()
        pages.forEach { page ->
            LauncherHomeStore.loadItems(context, page = page)
                .filterIsInstance<LauncherHomeItem.ProgramWindow>()
                .forEach { widget ->
                    result.getOrPut(widget.packageName) { mutableListOf() }
                        .add(ProgramWindowAdoptionCandidate(widget.windowId, page))
                }
        }
        return result
    }

    /**
     * Home button hand-off: a visible embedded/full-width/split/free-window app that has
     * a matching program-window widget on the desktop keeps its running VD instead of being
     * detached. The very same slot/display/task is rebound to that widget's in-memory session;
     * the following hideAll() hides only the remaining VD state.
     */
    fun adoptVisibleDisplaysIntoProgramWindows(context: Context): Int {
        val state = _uiState.value
        if (!state.hasAnyVisible) return 0
        val appCtx = context.applicationContext
        val candidatesByPackage = programWindowAdoptionCandidates(appCtx)
        if (candidatesByPackage.isEmpty()) return 0
        val currentPage = LauncherAppConfigStore.homeCurrentPage(appCtx)
            .coerceIn(0, HOME_PAGE_COUNT - 1)

        val overlayCovered = isOverlayCoveringProgramWindows(appCtx)
        val adoptedSessions = mutableListOf<VirtualDisplayProgramWindowSession>()
        val pageHiddenDisplayIds = mutableListOf<Int>()
        val overlayCoveredDisplayIds = mutableListOf<Int>()
        synchronized(lock) {
            val usedWindowIds = _programWindowSessions.value.keys.toMutableSet()
            val occupiedSlots = _programWindowSessions.value.values
                .mapTo(mutableSetOf()) { it.slot }
            visibleAppSlotPackages(state).forEach { (slot, packageName) ->
                if (slot in occupiedSlots) return@forEach
                val holder = slots.getValue(slot)
                if (holder.displayId <= 0 || holder.currentPackage != packageName) return@forEach
                val candidate = candidatesByPackage[packageName]
                    ?.firstOrNull { it.windowId !in usedWindowIds }
                    ?: return@forEach
                val pageSuspended = candidate.pageIndex != currentPage
                val session = VirtualDisplayProgramWindowSession(
                    windowId = candidate.windowId,
                    packageName = packageName,
                    slot = slot,
                    pageIndex = candidate.pageIndex,
                    pageSuspended = pageSuspended,
                    coveredByOverlay = overlayCovered,
                    generation = seqGen.incrementAndGet(),
                    openedInProgramWindow = false,
                )
                _programWindowSessions.value =
                    _programWindowSessions.value + (candidate.windowId to session)
                usedWindowIds += candidate.windowId
                occupiedSlots += slot
                adoptedSessions += session
                if (pageSuspended) pageHiddenDisplayIds += holder.displayId
                if (overlayCovered) overlayCoveredDisplayIds += holder.displayId
            }
        }
        if (adoptedSessions.isEmpty()) return 0
        pageHiddenDisplayIds.distinct().forEach { displayId ->
            LauncherVdPauseController.pauseDisplay(
                context = appCtx,
                displayId = displayId,
                reason = VdPauseReason.DESKTOP_PAGE_HIDDEN,
                source = "adopt_program_window_off_page",
            )
        }
        overlayCoveredDisplayIds.distinct().forEach { displayId ->
            LauncherVdPauseController.pauseDisplay(
                context = appCtx,
                displayId = displayId,
                reason = VdPauseReason.OVERLAY_COVERED,
                source = "adopt_program_window_overlay",
            )
        }
        Log.w(
            TAG,
            "adopted visible VD into program windows=" +
                adoptedSessions.joinToString { "${it.packageName}@${it.slot}->${it.windowId}" },
        )
        return adoptedSessions.size
    }

    /**
     * A shortcut launch for an app already shown in a program-window widget must take over
     * that widget's existing VD slot instead of allocating a second display. Moving the same
     * Android task to another display crashes some apps (ViewGroup.dispatchMovedToDisplay),
     * and keeping the widget session would leave the app running twice. Remove only the widget
     * binding here; the slot, display and task stay alive for launchSingleApp() to reuse.
     */
    private fun detachProgramWindowSessionForShortcutLaunch(
        packageName: String,
    ): VirtualDisplaySlot? = synchronized(lock) {
        val visibleSlots = _uiState.value.visibleVirtualDisplaySlots()
        val candidates = _programWindowSessions.value.values.filter { session ->
            session.packageName == packageName &&
                session.slot !in visibleSlots &&
                slots.getValue(session.slot).let {
                    it.currentPackage == packageName && it.displayId > 0
                }
        }
        val chosen = candidates.firstOrNull()
            ?: return@synchronized null
        _programWindowSessions.value = _programWindowSessions.value - chosen.windowId
        LauncherProgramWindowSnapshotStore.clear(chosen.windowId)
        Log.w(
            TAG,
            "shortcut launch takes over program window=${chosen.windowId} " +
                "pkg=$packageName slot=${chosen.slot}",
        )
        chosen.slot
    }

    /**
     * Called as soon as desktop paging starts (confirmed horizontal swipe gesture or programmatic
     * scroll). Synchronously captures fresh program-window snapshots and switches cards to their
     * snapshot representation immediately so both left and right swipes stay smooth with no
     * mid-swipe tear-down. Visibility and VdPause are still reconciled in [onDesktopPageSettled].
     */
    fun onDesktopPageScrollStarted(context: Context) {
        appContext = context.applicationContext
        if (_desktopPageScrolling.value) return
        LauncherProgramWindowSnapshotStore.captureAllNow()
        _desktopPageScrolling.value = true
        LauncherVirtualDisplayProgramWindowCloseOverlay.setDesktopPageScrolling(true)
    }

    /**
     * Called when the pager has fully settled on [pageIndex]. Reconciles page visibility
     * together with main-VD coverage: away-page widgets and widgets under a main app are
     * paused, while widgets that become visible again are task-checked and resumed (or
     * relaunched if their task has died).
     */
    fun onDesktopPageSettled(context: Context, pageIndex: Int) {
        val appCtx = context.applicationContext
        appContext = appCtx
        LauncherVirtualDisplayProgramWindowCloseOverlay.setDesktopPageScrolling(false)
        Log.w(
            TAG,
            "onDesktopPageSettled page=$pageIndex prev=$programWindowPageIndex " +
                "sessions=" + _programWindowSessions.value.values.joinToString(
                    prefix = "[",
                    postfix = "]",
                ) { session ->
                    "${session.windowId.take(8)}:${session.pageIndex}:" +
                        "pageSusp=${session.pageSuspended}:covered=${session.coveredByMainApp}:" +
                        "susp=${session.suspended}"
                },
        )
        programWindowPageIndex = pageIndex
        reconcileProgramWindowVisibility(appCtx, source = "desktop_page_settled:$pageIndex")
        _desktopPageScrolling.value = false
    }

    /**
     * Called once the launcher has finished staged startup, wallpaper/3D car readiness, and
     * initial snapshot capture. Waits an extra [PROGRAM_WINDOW_AUTO_LAUNCH_INITIAL_DELAY_MS]
     * settle period before starting enabled program-window widgets so boot-time processes finish
     * settling before the first virtual display is created.
     */
    fun onLauncherStartupStage3(context: Context) {
        val appCtx = context.applicationContext
        appContext = appCtx
        synchronized(lock) {
            if (programWindowAutoLaunchScheduled || programWindowAutoLaunchReady) return
            programWindowAutoLaunchScheduled = true
        }
        programWindowAutoLaunchDelayJob?.cancel()
        programWindowAutoLaunchDelayJob = scope.launch {
            Log.i(
                TAG,
                "programWindowAutoLaunch scheduled in ${PROGRAM_WINDOW_AUTO_LAUNCH_INITIAL_DELAY_MS}ms",
            )
            DclLogRecorder.log(
                "VD",
                "programWindowAutoLaunch scheduled delayMs=$PROGRAM_WINDOW_AUTO_LAUNCH_INITIAL_DELAY_MS",
            )
            delay(PROGRAM_WINDOW_AUTO_LAUNCH_INITIAL_DELAY_MS)
            mainHandler.post {
                synchronized(lock) {
                    programWindowAutoLaunchDelayJob = null
                    programWindowAutoLaunchReady = true
                }
                autoLaunchProgramWindowsOnVisibleDesktop(appCtx, source = "startup_settled")
            }
        }
    }

    private fun canAutoLaunchOnCurrentPage(appCtx: Context, pageIndex: Int): Boolean {
        if (!programWindowAutoLaunchReady) return false
        if (!isVirtualDisplayModeEffective(appCtx)) return false
        if (programWindowPageIndex != pageIndex) return false
        if (_desktopPageScrolling.value) return false
        val mainCoversDesktop = _uiState.value.let {
            it.hasAnyVisible && !it.isFreeWindowDesktopExposed
        }
        if (mainCoversDesktop) return false
        if (isOverlayCoveringProgramWindows(appCtx)) return false
        return true
    }

    private fun collectEligibleAutoLaunchProgramWindows(
        appCtx: Context,
        pageIndex: Int,
    ): List<LauncherHomeItem.ProgramWindow> {
        val pageGridRows = LauncherAppConfigStore.gridRows(appCtx, page = pageIndex)
        return LauncherHomeStore.loadItems(appCtx, page = pageIndex)
            .filterIsInstance<LauncherHomeItem.ProgramWindow>()
            .filter { programWindowFitsVertically(it, pageGridRows) }
            .filter { window ->
                val autoLaunchEnabled =
                    LauncherAppConfigStore.experimentalVirtualDisplayProgramWindowAutoLaunch(
                        appCtx,
                        window.windowId,
                    )
                val hasSession = _programWindowSessions.value.containsKey(window.windowId)
                val manuallyClosed = window.windowId in manuallyClosedProgramWindowIds
                shouldAutoLaunchProgramWindow(
                    autoLaunchEnabled = autoLaunchEnabled,
                    launcherFullyLoaded = programWindowAutoLaunchReady,
                    desktopVisible = true,
                    hasSession = hasSession,
                    manuallyClosed = manuallyClosed,
                )
            }
    }

    /**
     * Starts enabled program-window widgets whose desktop page is currently visible.
     * Launches strictly one widget at a time, waiting for the previous VD attach + launch to
     * finish and spacing subsequent VD creations by [PROGRAM_WINDOW_AUTO_LAUNCH_STEP_DELAY_MS].
     * Deferred while a main VD/overlay covers the desktop and until the post-startup settle delay.
     */
    private fun autoLaunchProgramWindowsOnVisibleDesktop(appCtx: Context, source: String) {
        if (programWindowPageIndex < 0) {
            programWindowPageIndex = LauncherAppConfigStore.homeCurrentPage(appCtx)
                .coerceIn(0, HOME_PAGE_COUNT - 1)
        }
        val pageIndex = programWindowPageIndex
        if (!canAutoLaunchOnCurrentPage(appCtx, pageIndex)) {
            synchronized(lock) {
                programWindowAutoLaunchQueueJob?.cancel()
                programWindowAutoLaunchQueueJob = null
                programWindowAutoLaunchQueuePage = -1
            }
            return
        }
        val eligible = collectEligibleAutoLaunchProgramWindows(appCtx, pageIndex)
        if (eligible.isEmpty()) return
        synchronized(lock) {
            if (programWindowAutoLaunchQueueJob?.isActive == true &&
                programWindowAutoLaunchQueuePage == pageIndex
            ) {
                return
            }
            programWindowAutoLaunchQueueJob?.cancel()
            programWindowAutoLaunchQueuePage = pageIndex
            programWindowAutoLaunchQueueJob = scope.launch {
                try {
                    runSequentialProgramWindowAutoLaunch(
                        appCtx = appCtx,
                        pageIndex = pageIndex,
                        windows = eligible,
                        source = source,
                    )
                } finally {
                    synchronized(lock) {
                        if (programWindowAutoLaunchQueuePage == pageIndex) {
                            programWindowAutoLaunchQueuePage = -1
                            programWindowAutoLaunchQueueJob = null
                        }
                    }
                }
            }
        }
    }

    private suspend fun runSequentialProgramWindowAutoLaunch(
        appCtx: Context,
        pageIndex: Int,
        windows: List<LauncherHomeItem.ProgramWindow>,
        source: String,
    ) {
        for (window in windows) {
            val waitBeforeMs = synchronized(lock) {
                resolveProgramWindowAutoLaunchDelayMs(
                    lastLaunchAtMs = lastProgramWindowAutoLaunchAtMs,
                    nowElapsedMs = SystemClock.elapsedRealtime(),
                )
            }
            if (waitBeforeMs > 0L) {
                delay(waitBeforeMs)
            }
            val launchSession = withContext(Dispatchers.Main) {
                if (!canAutoLaunchOnCurrentPage(appCtx, pageIndex)) return@withContext null
                val currentPageGridRows = LauncherAppConfigStore.gridRows(appCtx, page = pageIndex)
                val stillOnPage = LauncherHomeStore.loadItems(appCtx, page = pageIndex)
                    .filterIsInstance<LauncherHomeItem.ProgramWindow>()
                    .any {
                        it.windowId == window.windowId &&
                            programWindowFitsVertically(it, currentPageGridRows)
                    }
                if (!stillOnPage) return@withContext null
                val autoLaunchEnabled =
                    LauncherAppConfigStore.experimentalVirtualDisplayProgramWindowAutoLaunch(
                        appCtx,
                        window.windowId,
                    )
                val hasSession = _programWindowSessions.value.containsKey(window.windowId)
                val manuallyClosed = window.windowId in manuallyClosedProgramWindowIds
                if (!shouldAutoLaunchProgramWindow(
                        autoLaunchEnabled = autoLaunchEnabled,
                        launcherFullyLoaded = programWindowAutoLaunchReady,
                        desktopVisible = true,
                        hasSession = hasSession,
                        manuallyClosed = manuallyClosed,
                    )
                ) {
                    return@withContext null
                }
                val opened = openProgramWindow(
                    context = appCtx,
                    windowId = window.windowId,
                    packageName = window.packageName,
                    pageIndex = pageIndex,
                )
                if (!opened) return@withContext null
                Log.w(
                    TAG,
                    "autoLaunchProgramWindow window=${window.windowId} pkg=${window.packageName} " +
                        "page=$pageIndex source=$source",
                )
                DclLogRecorder.log(
                    "VD",
                    "autoLaunchProgramWindow window=${window.windowId} pkg=${window.packageName} " +
                        "page=$pageIndex source=$source",
                )
                synchronized(lock) {
                    lastProgramWindowAutoLaunchAtMs = SystemClock.elapsedRealtime()
                    _programWindowSessions.value[window.windowId]
                }
            }
            if (launchSession == null) {
                if (!canAutoLaunchOnCurrentPage(appCtx, pageIndex)) return
                continue
            }
            val shouldContinue = awaitProgramWindowAutoLaunchSettled(
                appCtx = appCtx,
                pageIndex = pageIndex,
                session = launchSession,
            )
            if (!shouldContinue) return
            synchronized(lock) {
                lastProgramWindowAutoLaunchAtMs = SystemClock.elapsedRealtime()
            }
        }
    }

    private suspend fun awaitProgramWindowAutoLaunchSettled(
        appCtx: Context,
        pageIndex: Int,
        session: VirtualDisplayProgramWindowSession,
    ): Boolean {
        val deadlineMs = SystemClock.elapsedRealtime() + PROGRAM_WINDOW_AUTO_LAUNCH_SETTLE_TIMEOUT_MS
        while (SystemClock.elapsedRealtime() < deadlineMs) {
            if (!canAutoLaunchOnCurrentPage(appCtx, pageIndex)) return false
            val settled = synchronized(lock) {
                val active = _programWindowSessions.value[session.windowId]
                if (active == null || active.generation != session.generation) {
                    true
                } else {
                    slots.getValue(active.slot).pendingLaunch?.token != active.generation
                }
            }
            if (settled) return true
            delay(PROGRAM_WINDOW_AUTO_LAUNCH_POLL_INTERVAL_MS)
        }
        return canAutoLaunchOnCurrentPage(appCtx, pageIndex)
    }

    /**
     * Re-evaluates whether settings, top shade, launcher/system overlays, cameras, or a stopped
     * home window currently cover desktop program-window widgets. When covered, each live widget
     * unmounts its SurfaceView (capturing a fresh snapshot stub) and pauses its VD via
     * [VdPauseReason.OVERLAY_COVERED] so the embedded app enters `onStop()`.
     */
    fun syncProgramWindowOverlayCoverage(context: Context? = null, source: String) {
        val appCtx = context?.applicationContext ?: appContext ?: return
        appContext = appCtx
        reconcileProgramWindowVisibility(appCtx, source = source)
    }

    private fun isOverlayCoveringProgramWindows(appCtx: Context): Boolean {
        val camdActive = isCamdCameraActiveForAnimation(
            isDesktopCamerasOpen = CamdCameraRepository.isDesktopCamerasOpen.value,
            isReverseCamerasOpen = CamdCameraRepository.isReverseCamerasOpen.value,
            activeWidgetCameraMode = CamdCameraRepository.activeWidgetCameraMode.value,
            activeTurnSignalCamera = CamdCameraRepository.activeTurnSignalCamera.value,
            activeTurnSignalSide = CamdCameraRepository.activeTurnSignalSideFlow.value,
            activeTurnSignalIsLowSpeed = CamdCameraRepository.activeTurnSignalIsLowSpeed.value,
            isCornerTurnSignalOpening = CamdCameraRepository.isCornerTurnSignalOpening.value,
            sideCamerasShapeCircle = LauncherAppConfigStore.camdSideCamerasShapeCircle(appCtx),
            sideCamerasRectCorners = LauncherAppConfigStore.camdSideCamerasRectCorners(appCtx),
            openCamdWindows = (CamdCameraRepository.status.value as? CamdConnectionStatus.Connected)
                ?.openWindows.orEmpty(),
        )
        return shouldPauseProgramWindowsForOverlay(
            isAnyLauncherOverlayOpen = LauncherVirtualDisplayFocusController
                .isAnyLauncherOverlayOpen(includeQuickMenuAndAppDrawer = false),
            hasSavedStateForSettings = hasSavedStateForSettings(),
            isSystemOverlayVisible = LauncherNavAccessibilityService.isSystemOverlayVisible(),
            isAvmActive = LauncherAvmRepository.isAvmActive.value,
            isAvmBlankShowing = LauncherAvmBlankActivity.isShowing(),
            isScreenOffShowing = LauncherScreenOffActivity.isShowing(),
            isCamdCameraActive = camdActive,
            isHomeActivityStarted = LauncherHomeActivityHolder.isStarted,
            hiddenForExternalApp = LauncherWindowState.hiddenForExternalApp,
        )
    }

    private fun removePendingDeferredPauseLocked(
        slot: VirtualDisplaySlot,
        reason: VdPauseReason,
    ) {
        val map = pendingDeferredPausesBySlot[slot] ?: return
        map.remove(reason)
        if (map.isEmpty()) {
            pendingDeferredPausesBySlot.remove(slot)
        }
    }

    private fun scheduleOrPauseProgramWindow(
        appCtx: Context,
        session: VirtualDisplayProgramWindowSession,
        displayId: Int,
        reason: VdPauseReason,
        generation: Long,
        source: String,
    ) {
        if (displayId <= 0) return
        val deferUntilSurfaceDetach = synchronized(lock) {
            val holder = slots.getValue(session.slot)
            if (shouldDeferProgramWindowPause(reason, holder.currentSurface != null)) {
                val byReason = pendingDeferredPausesBySlot.getOrPut(session.slot) { LinkedHashMap() }
                byReason[reason] = PendingDeferredPause(
                    displayId = displayId,
                    reason = reason,
                    generation = generation,
                    source = source,
                )
                true
            } else {
                removePendingDeferredPauseLocked(session.slot, reason)
                false
            }
        }
        if (deferUntilSurfaceDetach) {
            // Wait for Compose to unmount VirtualDisplaySurfaceHost so its GL/TextureView
            // captures a fresh live snapshot before LauncherVdPauseActivity covers the VD.
            // detachSurfaceIfMatches() flushes immediately once snapshot capture finishes;
            // this fallback guarantees onStop() even if Home is already stopped or hidden.
            mainHandler.postDelayed(
                {
                    flushPendingDeferredPausesForSlot(
                        slot = session.slot,
                        expectedGeneration = generation,
                        onlyReason = reason,
                    )
                },
                PROGRAM_WINDOW_OVERLAY_PAUSE_FALLBACK_MS,
            )
        } else {
            LauncherVdPauseController.pauseDisplay(
                context = appCtx,
                displayId = displayId,
                reason = reason,
                source = source,
            )
        }
    }

    private fun flushPendingDeferredPausesForSlot(
        slot: VirtualDisplaySlot,
        expectedGeneration: Long? = null,
        onlyReason: VdPauseReason? = null,
    ) {
        val toPause = synchronized(lock) {
            val map = pendingDeferredPausesBySlot[slot] ?: return
            val sessions = _programWindowSessions.value.values
            val ready = mutableListOf<PendingDeferredPause>()
            val iter = map.entries.iterator()
            while (iter.hasNext()) {
                val (reason, pending) = iter.next()
                if (onlyReason != null && reason != onlyReason) continue
                if (expectedGeneration != null && pending.generation != expectedGeneration) continue
                iter.remove()
                val stillCovered = sessions.any {
                    it.slot == slot && when (reason) {
                        VdPauseReason.OVERLAY_COVERED -> it.coveredByOverlay
                        VdPauseReason.MAIN_VD_VISIBLE -> it.coveredByMainApp
                        else -> false
                    }
                }
                if (stillCovered) {
                    ready += pending
                }
            }
            if (map.isEmpty()) {
                pendingDeferredPausesBySlot.remove(slot)
            }
            ready
        }
        val appCtx = appContext ?: return
        toPause.forEach { pending ->
            LauncherVdPauseController.pauseDisplay(
                context = appCtx,
                displayId = pending.displayId,
                reason = pending.reason,
                source = pending.source,
            )
        }
    }

    /**
     * Reconciles the three independent reasons a program-window widget is hidden:
     * - its page is not the settled desktop page (`pageSuspended`);
     * - a main VD covers the desktop (`coveredByMainApp`);
     * - settings, top shade, launcher/system overlay, camera, or stopped Home covers it
     *   (`coveredByOverlay`).
     *
     * Runs on the main thread. Visibility flags and VdPause reasons are updated together;
     * widgets that become visible are task-checked asynchronously and relaunched if needed.
     */
    private fun reconcileProgramWindowVisibility(appCtx: Context, source: String) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { reconcileProgramWindowVisibility(appCtx, source) }
            return
        }
        appContext = appCtx
        if (programWindowPageIndex < 0) {
            programWindowPageIndex = LauncherAppConfigStore.homeCurrentPage(appCtx)
                .coerceIn(0, HOME_PAGE_COUNT - 1)
        }
        val pageIndex = programWindowPageIndex
        val mainCoversDesktop = _uiState.value.let {
            it.hasAnyVisible && !it.isFreeWindowDesktopExposed
        }
        val overlayCoversDesktop = isOverlayCoveringProgramWindows(appCtx)
        val newlyPageSuspended = mutableListOf<VirtualDisplayProgramWindowSession>()
        val newlyPageResumed = mutableListOf<VirtualDisplayProgramWindowSession>()
        val newlyCovered = mutableListOf<VirtualDisplayProgramWindowSession>()
        val newlyUncovered = mutableListOf<VirtualDisplayProgramWindowSession>()
        val newlyOverlayCovered = mutableListOf<VirtualDisplayProgramWindowSession>()
        val newlyOverlayUncovered = mutableListOf<VirtualDisplayProgramWindowSession>()
        val becameVisible = mutableListOf<VirtualDisplayProgramWindowSession>()
        val changed = synchronized(lock) {
            val old = _programWindowSessions.value
            if (old.isEmpty()) return@synchronized false
            val pagePlan = resolveProgramWindowPageSettle(old, pageIndex)
            val updated = pagePlan.sessions.mapValues { (_, session) ->
                session.copy(
                    coveredByMainApp = mainCoversDesktop,
                    coveredByOverlay = overlayCoversDesktop,
                )
            }
            if (updated == old) return@synchronized false
            old.values.forEach { before ->
                val after = updated[before.windowId] ?: return@forEach
                if (!before.pageSuspended && after.pageSuspended) newlyPageSuspended += before
                if (before.pageSuspended && !after.pageSuspended) newlyPageResumed += before
                if (!before.coveredByMainApp && after.coveredByMainApp) newlyCovered += before
                if (before.coveredByMainApp && !after.coveredByMainApp) newlyUncovered += before
                if (!before.coveredByOverlay && after.coveredByOverlay) newlyOverlayCovered += before
                if (before.coveredByOverlay && !after.coveredByOverlay) newlyOverlayUncovered += before
                if (before.suspended && !after.suspended) becameVisible += before
            }
            _programWindowSessions.value = updated
            true
        }
        if (!changed) {
            autoLaunchProgramWindowsOnVisibleDesktop(appCtx, source)
            return
        }

        val generation = ++programWindowReconcileGeneration
        programWindowWakeJob?.cancel()

        fun displayIdFor(session: VirtualDisplayProgramWindowSession): Int = synchronized(lock) {
            val holder = slots.getValue(session.slot)
            holder.displayId.takeIf {
                it > 0 && holder.currentPackage == session.packageName
            } ?: -1
        }

        // Add new reasons before removing old ones so a display never loses its pause cover
        // in between (for example when settings open over a main VD, or page changes while covered).
        newlyPageSuspended.forEach { session ->
            val displayId = displayIdFor(session)
            if (displayId > 0) {
                LauncherVdPauseController.pauseDisplay(
                    context = appCtx,
                    displayId = displayId,
                    reason = VdPauseReason.DESKTOP_PAGE_HIDDEN,
                    source = source,
                )
            }
        }
        newlyCovered.forEach { session ->
            LauncherProgramWindowSnapshotStore.captureNow(session.windowId)
            val displayId = displayIdFor(session)
            if (displayId > 0) {
                scheduleOrPauseProgramWindow(
                    appCtx = appCtx,
                    session = session,
                    displayId = displayId,
                    reason = VdPauseReason.MAIN_VD_VISIBLE,
                    generation = generation,
                    source = source,
                )
            }
        }
        newlyOverlayCovered.forEach { session ->
            LauncherProgramWindowSnapshotStore.captureNow(session.windowId)
            val displayId = displayIdFor(session)
            if (displayId > 0) {
                scheduleOrPauseProgramWindow(
                    appCtx = appCtx,
                    session = session,
                    displayId = displayId,
                    reason = VdPauseReason.OVERLAY_COVERED,
                    generation = generation,
                    source = source,
                )
            }
        }
        newlyPageResumed.forEach { session ->
            val displayId = displayIdFor(session)
            if (displayId > 0) {
                LauncherVdPauseController.resumeDisplay(
                    displayId = displayId,
                    reason = VdPauseReason.DESKTOP_PAGE_HIDDEN,
                    source = source,
                )
            }
        }
        newlyUncovered.forEach { session ->
            synchronized(lock) {
                removePendingDeferredPauseLocked(session.slot, VdPauseReason.MAIN_VD_VISIBLE)
            }
            val displayId = displayIdFor(session)
            if (displayId > 0) {
                LauncherVdPauseController.resumeDisplay(
                    displayId = displayId,
                    reason = VdPauseReason.MAIN_VD_VISIBLE,
                    source = source,
                )
            }
        }
        newlyOverlayUncovered.forEach { session ->
            synchronized(lock) {
                removePendingDeferredPauseLocked(session.slot, VdPauseReason.OVERLAY_COVERED)
            }
            val displayId = displayIdFor(session)
            if (displayId > 0) {
                LauncherVdPauseController.resumeDisplay(
                    displayId = displayId,
                    reason = VdPauseReason.OVERLAY_COVERED,
                    source = source,
                )
            }
        }

        if (becameVisible.isNotEmpty()) {
            scope.launch {
                val tasks = runCatching { RootSvcWmBridge.listTasks(appCtx) }.getOrNull()
                mainHandler.post {
                    if (generation != programWindowReconcileGeneration) return@post
                    resumeProgramWindowsOnPage(appCtx, pageIndex, tasks)
                }
            }
        }
        autoLaunchProgramWindowsOnVisibleDesktop(appCtx, source)
    }

    /**
     * Validates currently visible program-window tasks on [pageIndex]. A live task on its VD
     * is reused (bounds restored, display focused); a task that disappeared (e.g. killed
     * while its page/main app was hidden) is recreated in the same widget.
     */
    private fun resumeProgramWindowsOnPage(
        appCtx: Context,
        pageIndex: Int,
        tasks: List<DclwmWindowTask>?,
    ) {
        val candidates = synchronized(lock) {
            _programWindowSessions.value.values.filter {
                it.pageIndex == pageIndex && !it.suspended
            }
        }
        if (candidates.isEmpty()) return
        val canVerifyTasks = !tasks.isNullOrEmpty()
        val toRelaunch = mutableListOf<VirtualDisplayProgramWindowSession>()
        val resumedTargets = mutableListOf<Pair<VirtualDisplaySlot, Int>>()
        candidates.forEach { session ->
            val snapshot = synchronized(lock) {
                val holder = slots.getValue(session.slot)
                val hasOwnedTask = tasks?.any {
                    it.packageName == session.packageName && it.displayId == holder.displayId
                } == true
                Pair(
                    holder.displayId,
                    holder.currentPackage == session.packageName &&
                        holder.hasPackage(session.packageName) &&
                        (holder.pendingLaunch != null || !canVerifyTasks || hasOwnedTask),
                )
            }
            val (displayId, valid) = snapshot
            if (valid) {
                if (displayId > 0) {
                    ensureProgramWindowTaskBounds(
                        appCtx = appCtx,
                        slot = session.slot,
                        displayId = displayId,
                        packageName = session.packageName,
                    )
                    resumedTargets += session.slot to displayId
                }
            } else {
                toRelaunch += session
            }
        }
        toRelaunch.forEach { session ->
            closeProgramWindow(session.windowId)
            openProgramWindow(
                context = appCtx,
                windowId = session.windowId,
                packageName = session.packageName,
                pageIndex = pageIndex,
            )
        }
        if (resumedTargets.isNotEmpty()) {
            synchronized(lock) { lastFocusedDisplayId = -1 }
            wakeProgramWindowsOnResumedPage(pageIndex, resumedTargets)
        }
    }

    /**
     * On Android 9 only the focused activity stays RESUMED. After a pause cover finishes
     * (page switch or main-app close), a program-window task can stay invisible (a black
     * widget) until a tap moves display focus to it. Focus every resumed window once so
     * each task resumes and draws a frame; the window touched last on this page ends up
     * focused.
     */
    private fun wakeProgramWindowsOnResumedPage(
        pageIndex: Int,
        targets: List<Pair<VirtualDisplaySlot, Int>>,
    ) {
        val preferred = targets.firstOrNull { it.first == lastTouchedSlot } ?: targets.first()
        lastTouchedSlot = preferred.first
        val order = targets.filterNot { it == preferred } + preferred
        programWindowWakeJob?.cancel()
        programWindowWakeJob = scope.launch {
            // Let the finishing LauncherVdPauseActivity leave the top of the display first.
            delay(PROGRAM_WINDOW_RESUME_FOCUS_DELAY_MS)
            order.forEachIndexed { index, (slot, displayId) ->
                val focused = requestProgramWindowFocusAndAwait(
                    displayId = displayId,
                    slot = slot,
                    reason = "program_window_resume:$pageIndex",
                )
                Log.w(
                    TAG,
                    "program_window resume focus page=$pageIndex slot=$slot display=$displayId " +
                        "ok=$focused index=$index",
                )
                delay(PROGRAM_WINDOW_RESUME_FOCUS_DELAY_MS)
            }
        }
    }

    private suspend fun requestProgramWindowFocusAndAwait(
        displayId: Int,
        slot: VirtualDisplaySlot,
        reason: String,
    ): Boolean {
        val waiter = CompletableDeferred<Boolean>()
        programWindowFocusWaiters[displayId] = waiter
        return try {
            requestDisplayFocus(displayId = displayId, slot = slot, reason = reason)
            withTimeoutOrNull(PROGRAM_WINDOW_RESUME_FOCUS_TIMEOUT_MS) { waiter.await() } ?: false
        } finally {
            programWindowFocusWaiters.remove(displayId, waiter)
        }
    }

    /**
     * A task moved between displays by DCLWM can keep its minimized (2000,2000) bounds.
     * A brand-new launch normally fills the VD, but a reused task then appears as an empty
     * surface. Restore the task to the full VD rectangle when that happens.
     */
    private fun ensureProgramWindowTaskBounds(
        appCtx: Context,
        slot: VirtualDisplaySlot,
        displayId: Int,
        packageName: String,
    ) {
        scope.launch {
            repeat(16) { attempt ->
                val (width, height) = synchronized(lock) {
                    val holder = slots.getValue(slot)
                    holder.width to holder.height
                }
                if (width <= 0 || height <= 0) {
                    Log.w(TAG, "program_window bounds skipped zero size ${width}x$height slot=$slot")
                    return@launch
                }
                val task = runCatching { RootSvcWmBridge.listTasks(appCtx) }
                    .getOrNull()
                    ?.firstOrNull {
                        it.packageName == packageName && it.displayId == displayId
                    }
                if (task != null) {
                    if (task.left != 0 || task.top != 0 ||
                        task.right != width || task.bottom != height
                    ) {
                        val result = runCatching {
                            RootSvcWmBridge.resizeTask(
                                context = appCtx,
                                taskId = task.id,
                                bounds = Rect(0, 0, width, height),
                            )
                        }.getOrNull()
                        Log.w(
                            TAG,
                            "program_window ensure bounds task=${task.id} slot=$slot " +
                                "${width}x$height ok=${result?.ok} detail=${result?.detail}",
                        )
                        if (result?.ok != true) {
                            // A task minimized by DCLWM while it was fullscreen rejects a plain
                            // RESIZE on this firmware. RESTORE_FREEFORM first leaves the
                            // minimized Fullscreen stack, after which a fresh bounds/fullscreen
                            // pass puts the app back over the whole widget surface.
                            val restored = runCatching {
                                RootSvcWmBridge.restoreFreeformTask(
                                    context = appCtx,
                                    taskId = task.id,
                                    bounds = Rect(0, 0, width, height),
                                )
                            }.getOrNull()
                            Log.w(
                                TAG,
                                "program_window restore_freeform task=${task.id} " +
                                    "ok=${restored?.ok} detail=${restored?.detail}",
                            )
                            if (restored?.ok == true) {
                                val fullscreen = runCatching {
                                    RootSvcWmBridge.setWindowingMode(appCtx, task.id, 1)
                                }.getOrNull()
                                Log.w(
                                    TAG,
                                    "program_window fullscreen task=${task.id} " +
                                        "ok=${fullscreen?.ok} detail=${fullscreen?.detail}",
                                )
                            }
                        }
                    }
                    return@launch
                }
                if (attempt == 5) {
                    // vd.launch can report success without creating a new task (for example
                    // after the task was dismissed). An explicit LAUNCHER intent with
                    // launchDisplayId is the same mechanism already used for View intents.
                    val launchIntent = runCatching {
                        appCtx.packageManager.getLaunchIntentForPackage(packageName)
                    }.getOrNull()
                    if (launchIntent != null) {
                        launchIntent.addFlags(
                            Intent.FLAG_ACTIVITY_NEW_TASK or
                                Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED,
                        )
                        val options = ActivityOptions.makeBasic()
                            .setLaunchDisplayId(displayId)
                            .toBundle()
                        val fallback = runCatching {
                            appCtx.startActivity(launchIntent, options)
                            true
                        }.onFailure { err ->
                            Log.w(
                                TAG,
                                "program_window fallback intent FAILED pkg=$packageName: ${err.message}",
                            )
                        }.getOrDefault(false)
                        Log.w(
                            TAG,
                            "program_window fallback intent pkg=$packageName display=$displayId started=$fallback",
                        )
                    }
                }
                delay(150L)
            }
            Log.w(TAG, "program_window bounds task not found slot=$slot display=$displayId pkg=$packageName")
        }
    }

    fun isSplitVisible(): Boolean = _uiState.value.mode == VirtualDisplayLayoutMode.SPLIT

    fun isInteractiveSplitPickerVisible(): Boolean = _uiState.value.splitPickerVisible

    fun beginInteractiveSplit(context: Context, pickerOnLeft: Boolean): Boolean {
        val current = _uiState.value
        if (!current.hasAnyVisible || current.mode == VirtualDisplayLayoutMode.SPLIT ||
            current.primaryPackage.isNullOrBlank()
        ) {
            return false
        }
        appContext = context.applicationContext
        interactiveSplitOriginalState = current
        interactiveSplitPickerOnLeft = pickerOnLeft
        _visibleSplitResizeInProgress.value = true
        return true
    }

    fun updateInteractiveSplitRatio(ratio: Float) {
        val original = interactiveSplitOriginalState ?: return
        _uiState.value = original.copy(
            mode = VirtualDisplayLayoutMode.SPLIT,
            splitLeftRatio = normalizeInteractiveSplitRatio(ratio),
            secondaryPackage = null,
            splitPickerVisible = true,
            splitPickerOnLeft = interactiveSplitPickerOnLeft,
            additionalFreeWindows = emptyList(),
            revision = seqGen.incrementAndGet(),
        )
    }

    fun finishInteractiveSplit(commit: Boolean) {
        if (!commit || !_uiState.value.splitPickerVisible) {
            cancelInteractiveSplit()
            return
        }
        _visibleSplitResizeInProgress.value = false
        LauncherVirtualDisplayFocusController.syncHostWindowFocus(appContext, reason = "interactive_split_picker")
        appContext?.let { DclUiStateNotifier.notifyUiStateChanged(it, immediate = true) }
        DclLogRecorder.log("VD", "interactiveSplit picker shown ratio=${_uiState.value.splitLeftRatio}")
    }

    fun cancelInteractiveSplit() {
        val original = interactiveSplitOriginalState
        interactiveSplitOriginalState = null
        if (original != null) {
            _uiState.value = original.copy(revision = seqGen.incrementAndGet())
        } else if (_uiState.value.splitPickerVisible) {
            _uiState.value = _uiState.value.copy(
                mode = VirtualDisplayLayoutMode.EMBEDDED,
                secondaryPackage = null,
                splitPickerVisible = false,
                splitPickerOnLeft = false,
                revision = seqGen.incrementAndGet(),
            )
        }
        _visibleSplitResizeInProgress.value = false
        LauncherVirtualDisplayFocusController.syncHostWindowFocus(appContext, reason = "interactive_split_cancel")
        appContext?.let { DclUiStateNotifier.notifyUiStateChanged(it, immediate = true) }
    }

    fun beginVisibleSplitResize(): Boolean {
        val current = _uiState.value
        val canResizeSplitApps = !current.splitPickerVisible && !current.secondaryPackage.isNullOrBlank()
        val canResizeSplitPicker = current.splitPickerVisible && !current.primaryPackage.isNullOrBlank()
        if (current.mode != VirtualDisplayLayoutMode.SPLIT || (!canResizeSplitApps && !canResizeSplitPicker)) {
            return false
        }
        _visibleSplitResizeInProgress.value = true
        return true
    }

    fun cancelVisibleSplitResize(ratio: Float) {
        _visibleSplitResizeInProgress.value = false
        updateVisibleSplitRatio(ratio)
    }

    fun updateVisibleSplitRatio(ratio: Float) {
        val current = _uiState.value
        val isSplitApps = !current.splitPickerVisible && !current.secondaryPackage.isNullOrBlank()
        val isSplitPicker = current.splitPickerVisible && !current.primaryPackage.isNullOrBlank()
        if (current.mode != VirtualDisplayLayoutMode.SPLIT || (!isSplitApps && !isSplitPicker)) {
            return
        }
        val nextRatio = if (isSplitPicker) {
            normalizeInteractiveSplitRatio(ratio)
        } else {
            ratio.coerceIn(0.2f, 0.8f)
        }
        _uiState.value = current.copy(
            splitLeftRatio = nextRatio,
            revision = seqGen.incrementAndGet(),
        )
    }

    fun finishVisibleSplitResize(ratio: Float) {
        val current = _uiState.value
        val isSplitApps = !current.splitPickerVisible && !current.secondaryPackage.isNullOrBlank()
        val isSplitPicker = current.splitPickerVisible && !current.primaryPackage.isNullOrBlank()
        if (current.mode != VirtualDisplayLayoutMode.SPLIT || (!isSplitApps && !isSplitPicker)) {
            return
        }
        _visibleSplitResizeInProgress.value = false
        if (isSplitPicker) {
            if (ratio > 0.8f) {
                cancelInteractiveSplit()
            } else {
                updateVisibleSplitRatio(ratio.coerceIn(0.2f, 0.8f))
            }
            return
        }
        when (resolveVirtualDisplaySplitCollapse(ratio)) {
            VirtualDisplaySplitCollapse.NONE -> updateVisibleSplitRatio(ratio)
            VirtualDisplaySplitCollapse.PRIMARY -> collapseVisibleSplit(current, keepPrimary = false)
            VirtualDisplaySplitCollapse.SECONDARY -> collapseVisibleSplit(current, keepPrimary = true)
        }
    }

    fun swapVisibleSplitDisplays(): Boolean {
        val current = _uiState.value
        if (_visibleSplitResizeInProgress.value) return false
        val updated = resolveVirtualDisplaySplitSwap(
            state = current,
            revision = seqGen.incrementAndGet(),
        ) ?: return false
        val leftPackage = updated.primaryPackage ?: return false
        val displaysReady = synchronized(lock) {
            val primary = slots.getValue(current.primarySlot)
            val secondary = slots.getValue(current.secondarySlot)
            primary.displayId > 0 && secondary.displayId > 0 &&
                primary.pendingLaunch == null && secondary.pendingLaunch == null
        }
        if (!displaysReady) return false

        val touchedSlot = lastTouchedSlot
        lastTouchedSlot = when (touchedSlot) {
            current.primarySlot -> current.secondarySlot
            current.secondarySlot -> current.primarySlot
            else -> touchedSlot
        }
        lastFocusedDisplayId = -1
        _uiState.value = updated
        LauncherActiveAppTracker.onAppLaunched(
            packageName = leftPackage,
            topActivityClass = null,
            isFullscreen = false,
            launchMode = LauncherAppLaunchMode.EMBEDDED,
        )
        DclLogRecorder.log(
            "VD",
            "swapVisibleSplitDisplays left=$leftPackage slot=${updated.primarySlot} " +
                "right=${updated.secondaryPackage} slot=${updated.secondarySlot} ratio=${updated.splitLeftRatio}",
        )
        appContext?.let { DclUiStateNotifier.notifyUiStateChanged(it, immediate = true) }
        return true
    }

    private fun collapseVisibleSplit(state: VirtualDisplayUiState, keepPrimary: Boolean) {
        val survivorSlot = if (keepPrimary) state.primarySlot else state.secondarySlot
        val hiddenSlot = if (keepPrimary) state.secondarySlot else state.primarySlot
        val survivorPackage = (if (keepPrimary) state.primaryPackage else state.secondaryPackage) ?: return
        val survivorDisplayId = synchronized(lock) { slots.getValue(survivorSlot).displayId }
        if (survivorDisplayId > 0) {
            LauncherVdPauseController.resumeDisplay(
                displayId = survivorDisplayId,
                reason = null,
                source = "split_collapse:$survivorSlot",
            )
        }
        interactiveSplitOriginalState = null
        lastTouchedSlot = survivorSlot
        lastFocusedDisplayId = -1
        _uiState.value = VirtualDisplayUiState(
            mode = VirtualDisplayLayoutMode.EMBEDDED,
            primaryPackage = survivorPackage,
            primarySlot = survivorSlot,
            secondarySlot = hiddenSlot,
            revision = seqGen.incrementAndGet(),
        )
        hideInactiveSurfaces(setOf(survivorSlot))
        LauncherActiveAppTracker.onAppLaunched(
            packageName = survivorPackage,
            topActivityClass = null,
            isFullscreen = false,
            launchMode = LauncherAppLaunchMode.EMBEDDED,
        )
        appContext?.let {
            LauncherHistoryTracker.recordLaunch(
                it,
                LaunchedTarget.SingleApp(survivorPackage),
                isExplicit = true,
            )
            DclUiStateNotifier.notifyUiStateChanged(it, immediate = true)
        }
        DclLogRecorder.log(
            "VD",
            "splitCollapse survivorSlot=$survivorSlot hiddenSlot=$hiddenSlot pkg=$survivorPackage",
        )
    }

    fun activePrimaryPackage(): String? =
        if (_uiState.value.isPrimaryVisible) _uiState.value.primaryPackage else null

    fun activeSecondaryPackage(): String? =
        if (_uiState.value.isSecondaryVisible) _uiState.value.secondaryPackage else null

    fun activePackagesSnapshot(): List<String> = packagesOnVirtualDisplays.toList()

    fun isOneAppPerDisplayEnabled(context: Context): Boolean =
        isVirtualDisplayModeEffective(context) &&
            LauncherAppConfigStore.experimentalVirtualDisplayOneAppPerDisplay(context)

    fun visibleTarget(): LaunchedTarget? {
        val state = _uiState.value
        if (!state.hasAnyVisible) return null
        val primary = state.primaryPackage ?: return null
        if (state.mode != VirtualDisplayLayoutMode.SPLIT) {
            return LaunchedTarget.SingleApp(primary)
        }
        val secondary = state.secondaryPackage
        return if (secondary == null) {
            LaunchedTarget.SingleApp(primary)
        } else {
            LaunchedTarget.SplitPreset(
                leftPackage = primary,
                rightPackage = secondary,
                leftRatio = state.splitLeftRatio,
            )
        }
    }

    fun availableTarget(target: LaunchedTarget): LaunchedTarget? = synchronized(lock) {
        when (target) {
            is LaunchedTarget.SingleApp -> target.takeIf { hasPackageSlotLocked(it.packageName) }
            is LaunchedTarget.SplitPreset -> {
                val hasLeft = hasPackageSlotLocked(target.leftPackage)
                val hasRight = hasPackageSlotLocked(target.rightPackage)
                when {
                    hasLeft && hasRight && target.leftPackage != target.rightPackage -> target
                    hasLeft -> LaunchedTarget.SingleApp(target.leftPackage)
                    hasRight -> LaunchedTarget.SingleApp(target.rightPackage)
                    else -> null
                }
            }
        }
    }

    private fun hasPackageSlotLocked(packageName: String): Boolean =
        slots.values.any { it.hasPackage(packageName) } ||
            (packageName in LAUNCHER_CLIMATE_PACKAGES &&
                slots.values.any { holder -> holder.packages.keys.any { it in LAUNCHER_CLIMATE_PACKAGES } })

    fun onSlotTouched(slot: VirtualDisplaySlot) {
        lastTouchedSlot = slot
    }

    fun onHostWindowFocusGained(preserveDisplayFocus: Boolean = false) {
        val prevDisplayId = lastFocusedDisplayId
        if (!preserveDisplayFocus) {
            lastFocusedDisplayId = -1
        }
        if (_uiState.value.hasAnyVisible) {
            DclLogRecorder.log(
                "VD_FOCUS",
                "onHostWindowFocusGained preserve=$preserveDisplayFocus prevFocusedDisplayId=$prevDisplayId lastTouchedSlot=$lastTouchedSlot",
            )
        }
    }

    private fun resolveActiveFocusSlot(state: VirtualDisplayUiState): VirtualDisplaySlot = when {
        state.mode == VirtualDisplayLayoutMode.FREE_WINDOW ->
            lastTouchedSlot.takeIf { it in state.visibleVirtualDisplaySlots() } ?: state.primarySlot
        lastTouchedSlot == state.secondarySlot && state.isSecondaryVisible -> state.secondarySlot
        else -> state.primarySlot
    }

    internal fun activeUnpausedFocusDisplayId(excludeDisplayId: Int = -1): Int? {
        val state = _uiState.value
        if (!state.hasAnyVisible || state.splitPickerVisible) return null
        val targetSlot = resolveActiveFocusSlot(state)
        val displayId = synchronized(lock) { slots.getValue(targetSlot).displayId }
        if (displayId <= 0 || displayId == excludeDisplayId) return null
        if (LauncherVdPauseController.shouldStayPaused(displayId)) return null
        return displayId
    }

    fun reFocusActiveDisplay(reason: String = "manual", retryOnNextTouch: Boolean = false) {
        val state = _uiState.value
        if (!state.hasAnyVisible || state.splitPickerVisible) return
        val targetSlot = resolveActiveFocusSlot(state)
        val displayId = synchronized(lock) { slots.getValue(targetSlot).displayId }
        if (displayId <= 0) {
            DclLogRecorder.log(
                "VD_FOCUS",
                "reFocusActiveDisplay skipped reason=$reason slot=$targetSlot displayId=$displayId",
            )
            return
        }
        requestDisplayFocus(displayId = displayId, slot = targetSlot, reason = reason)
        if (retryOnNextTouch) {
            lastFocusedDisplayId = -1
            DclLogRecorder.log(
                "VD_FOCUS",
                "touchFocusRetryArmed reason=$reason slot=$targetSlot displayId=$displayId",
            )
        }
    }

    private fun requestDisplayFocus(displayId: Int, slot: VirtualDisplaySlot, reason: String) {
        val prevFocused = lastFocusedDisplayId
        lastFocusedDisplayId = displayId
        val refreshCache = dirtyFocusCacheDisplays.remove(displayId) ||
            (reason != "touch_slot_changed" && reason != "touch_display_unfocused")
        DclLogRecorder.log(
            "VD_FOCUS",
            "focusRequest reason=$reason slot=$slot displayId=$displayId prevFocusedDisplayId=$prevFocused lastTouchedSlot=$lastTouchedSlot refreshCache=$refreshCache",
        )
        vdInputClient.focusDisplay(displayId, refreshCache)
    }

    fun onVdBinderRegistered(binder: IBinder, version: Int) {
        runCatching {
            binder.linkToDeath(
                IBinder.DeathRecipient {
                    handleVdBinderDied(binder, version)
                },
                0,
            )
        }
        synchronized(vdBinderLock) {
            vdBinder = binder
            vdBinderVersion = version
            vdBinderLock.notifyAll()
        }
        resetFreeformFallback()
        Log.w(TAG, "Registered VdAgent binder version=$version alive=${binder.isBinderAlive}")
        DclLogRecorder.log("VD", "Registered VdAgent binder version=$version")
    }

    private fun handleVdBinderDied(deadBinder: IBinder, version: Int) {
        val wasCurrentBinder = synchronized(vdBinderLock) {
            if (vdBinder === deadBinder) {
                vdBinder = null
                vdBinderVersion = 0
                true
            } else {
                false
            }
        }
        if (!wasCurrentBinder) {
            Log.w(TAG, "Stale VdAgent binder died (version=$version), active binder unchanged")
            DclLogRecorder.log("VD", "Stale VdAgent binder died (version=$version)")
            return
        }

        val hadVisible = _uiState.value.hasAnyVisible || _uiState.value.splitPickerVisible
        val surfacesToRelease = mutableListOf<Surface>()
        val callbacksToRun = mutableListOf<() -> Unit>()
        synchronized(lock) {
            pendingFallbackLaunch = null
            slots.values.forEach { holder ->
                holder.pendingLaunch = null
                holder.activeLaunchJob?.cancel()
                holder.activeLaunchJob = null
                holder.surfaceSeq++
                holder.currentSurface?.let { surfacesToRelease += it }
                holder.currentSurface = null
                holder.attachedToAgent = false
                holder.agentHasSurface = false
                drainPendingDetachLocked(holder, surfacesToRelease, callbacksToRun)
                holder.displayId = -1
                holder.width = 0
                holder.height = 0
                holder.densityDpi = 0
                holder.appliedDensityDpi = 0
                holder.packages.clear()
                holder.currentPackage = null
            }
            groupLastAllocatedSlot.clear()
            clearProgramWindowSessionsLocked()
        }
        LauncherVdPauseController.clearAll(source = "vd_agent_died")
        stateBeforeAvm = null
        stateBeforeSettings = null
        interactiveSplitOriginalState = null
        _visibleSplitResizeInProgress.value = false
        lastFocusedDisplayId = -1
        dirtyFocusCacheDisplays.clear()
        taskMonitorJob?.cancel()
        taskMonitorJob = null
        postBackReconcileJob?.cancel()
        postBackReconcileJob = null
        packagesOnVirtualDisplays.clear()
        vdInputClient.close()

        if (hadVisible) {
            _uiState.value = VirtualDisplayUiState(
                mode = VirtualDisplayLayoutMode.HIDDEN,
                revision = seqGen.incrementAndGet(),
            )
        }
        val appCtx = appContext
        if (appCtx != null) {
            if (hadVisible) {
                DclUiStateNotifier.notifyUiStateChanged(appCtx, immediate = true)
            }
            LauncherVirtualDisplayFocusController.syncHostWindowFocus(appCtx, reason = "vd_agent_died")
        } else {
            LauncherVirtualDisplayFocusController.syncHostWindowFocus(reason = "vd_agent_died")
        }
        mainHandler.post {
            LauncherVirtualDisplaySplitHandleOverlay.hide()
            LauncherVirtualDisplayFreeWindowHandleOverlay.hide()
            LauncherVirtualDisplayProgramWindowCloseOverlay.hideAll()
        }
        if (surfacesToRelease.isNotEmpty() || callbacksToRun.isNotEmpty()) {
            vdExecutor.execute {
                surfacesToRelease.forEach { surf -> runCatching { surf.release() } }
                callbacksToRun.forEach { cb -> runCatching { cb() } }
            }
        }
        Log.w(TAG, "VdAgent binder died (version=$version) -> reset VD overlay (hadVisible=$hadVisible)")
        DclLogRecorder.log("VD", "VdAgent binder died (version=$version) -> reset VD overlay (hadVisible=$hadVisible)")
    }

    /**
     * Launch a single app in its assigned virtual display (PRIMARY in the default mode).
     *
     * @param fullWidth true for FULL_WIDTH (full screen width between top & bottom bars),
     *                  false for EMBEDDED (work zone right of the left ADAS panel).
     * @param viewUri optional ACTION_VIEW URI delivered to the same virtual display after launch.
     */
    fun launchSingleApp(
        context: Context,
        packageName: String,
        componentName: String?,
        fullWidth: Boolean,
        viewUri: String? = null,
        freeWindow: Boolean = false,
    ): Boolean {
        if (packageName.isBlank()) return false
        if (LauncherAppConfigStore.isForcedFullscreenPackage(packageName)) {
            val activityName = componentName
                ?.takeIf { it.isNotBlank() }
                ?.let { ComponentName.unflattenFromString(it)?.className }
            launchLauncherAppFullscreen(context, packageName, activityName)
            return true
        }
        val appCtx = context.applicationContext
        LauncherExternalFullscreenAdoption.clearSuppression(packageName)
        cleanupOrphanVdTaskIfNeeded(appCtx, packageName)
        appContext = appCtx
        stateBeforeSettings = null
        val oneAppPerDisplay = isOneAppPerDisplayEnabled(appCtx)
        val packageGroup = if (oneAppPerDisplay) resolvePackageGroup(appCtx, packageName) else VirtualDisplayGroup.OTHER
        val targetMode = when {
            freeWindow -> VirtualDisplayLayoutMode.FREE_WINDOW
            fullWidth -> VirtualDisplayLayoutMode.FULL_WIDTH
            else -> VirtualDisplayLayoutMode.EMBEDDED
        }
        val reusedProgramWindowSlot = detachProgramWindowSessionForShortcutLaunch(packageName)
        val restoredFreeWindowBounds = if (targetMode == VirtualDisplayLayoutMode.FREE_WINDOW) {
            LauncherAppConfigStore.virtualDisplayFreeWindowBounds(appCtx, packageName)
        } else {
            null
        }
        val retainedFreeWindowCandidates = if (targetMode == VirtualDisplayLayoutMode.FREE_WINDOW) {
            retainedFreeWindowsForNextLaunch(_uiState.value, packageName)
        } else {
            emptyList()
        }
        val token = seqGen.incrementAndGet()
        val launch = PendingLaunch(token, packageName, componentName, viewUri)

        var retainedFreeWindows: List<VirtualDisplayFreeWindowEntry> = emptyList()
        var targetSlot = VirtualDisplaySlot.PRIMARY
        var allocationFailed = false
        var targetExistingDisplayId = -1
        var readyDisplayId = -1
        var secondaryDisplayIdToPause = -1
        val secondarySlotsToDetach = mutableListOf<Pair<VirtualDisplaySlot, Long>>()
        synchronized(lock) {
            if (reusedProgramWindowSlot != null) {
                // Reuse the widget's existing slot/display/task; never move that task to a
                // second display just because it was also launched from a shortcut.
                targetSlot = reusedProgramWindowSlot
                if (targetMode == VirtualDisplayLayoutMode.FREE_WINDOW) {
                    retainedFreeWindows = retainedFreeWindowCandidates.filter { entry ->
                        slots.getValue(entry.slot).hasPackage(entry.packageName)
                    }
                }
            } else if (targetMode == VirtualDisplayLayoutMode.FREE_WINDOW) {
                retainedFreeWindows = retainedFreeWindowCandidates.filter { entry ->
                    slots.getValue(entry.slot).hasPackage(entry.packageName)
                }
                val selectedSlot = selectFreeWindowSlotForLaunch(
                    slotPackages = slots.mapValues { it.value.packageNames() },
                    lastAllocatedSlot = groupLastAllocatedSlot[packageGroup],
                    packageName = packageName,
                    preferredGroup = if (oneAppPerDisplay) packageGroup else null,
                    reservedSlots = retainedFreeWindows.mapTo(mutableSetOf()) { it.slot } +
                        programWindowSlotsLocked(),
                )
                if (selectedSlot == null) {
                    allocationFailed = true
                } else {
                    targetSlot = selectedSlot
                    if (oneAppPerDisplay) {
                        groupLastAllocatedSlot[packageGroup] = targetSlot
                    }
                }
            } else if (oneAppPerDisplay) {
                val alloc = selectVirtualDisplaySlotForGroupSingleLaunch(
                    slotPackages = slots.mapValues { it.value.packageNames() },
                    lastAllocatedSlot = groupLastAllocatedSlot[packageGroup],
                    packageName = packageName,
                    group = packageGroup,
                    excludedSlots = programWindowSlotsLocked(),
                )
                if (alloc == null) {
                    allocationFailed = true
                } else {
                    targetSlot = alloc.slot
                    if (alloc.newlyAllocated) {
                        groupLastAllocatedSlot[packageGroup] = targetSlot
                    }
                }
            } else {
                val secondary = slots.getValue(VirtualDisplaySlot.SECONDARY)
                val hadSecondaryApp = secondary.currentPackage != null || secondary.packages.isNotEmpty()
                if (hadSecondaryApp && secondary.displayId > 0) {
                    secondaryDisplayIdToPause = secondary.displayId
                }
                secondary.pendingLaunch = null
                secondary.activeLaunchJob?.cancel()
                secondary.activeLaunchJob = null
                secondary.packages.clear()
                secondary.currentPackage = null
                scheduleHolderDetachLocked(secondary, secondarySlotsToDetach)
            }

            if (!allocationFailed) {
                val holder = slots.getValue(targetSlot)
                targetExistingDisplayId = holder.displayId
                holder.activeLaunchJob?.cancel()
                holder.activeLaunchJob = null
                if (!oneAppPerDisplay && targetMode != VirtualDisplayLayoutMode.FREE_WINDOW) {
                    holder.packages.clear()
                }
                val existingState = holder.packages.remove(packageName)
                holder.packages[packageName] = existingState?.apply {
                    launchOrder = token
                    adoptedFromDefaultDisplay = false
                    missingTaskPolls = 0
                } ?: PackageTaskState(
                    packageName = packageName,
                    launchOrder = token,
                )
                holder.currentPackage = packageName
                holder.pendingLaunch = launch
                pendingFallbackLaunch = PendingFallbackLaunch.Single(
                    token = token,
                    packageName = packageName,
                    componentName = componentName,
                    fullWidth = fullWidth,
                    viewUri = viewUri,
                )
                lastTouchedSlot = targetSlot
                lastFocusedDisplayId = -1
                if (holder.currentSurface != null && holder.attachedToAgent && holder.displayId > 0) {
                    readyDisplayId = holder.displayId
                }
            }
        }

        if (allocationFailed) {
            Toast.makeText(appCtx, "VD: нет доступного виртуального экрана", Toast.LENGTH_SHORT).show()
            return false
        }

        // First close any pause activity on the target display before bringing the app back.
        if (targetExistingDisplayId > 0) {
            LauncherVdPauseController.resumeDisplay(
                displayId = targetExistingDisplayId,
                reason = null,
                source = "launch_single:$packageName",
            )
        }

        val secondaryPaused = if (secondaryDisplayIdToPause > 0) {
            LauncherVdPauseController.pauseDisplay(
                context = appCtx,
                displayId = secondaryDisplayIdToPause,
                reason = VdPauseReason.HIDDEN,
                source = "launch_single_hide_secondary:$packageName",
            )
        } else {
            false
        }

        if (secondarySlotsToDetach.isNotEmpty()) {
            scheduleSurfaceDetachAfterPause(
                slotsToDetach = secondarySlotsToDetach,
                delayForPause = secondaryPaused,
            )
        }

        val needsHostToFront = shouldBringHostToFrontForVirtualDisplay(
            isHostResumed = LauncherHomeActivityHolder.isResumed,
            hiddenForExternalApp = LauncherWindowState.hiddenForExternalApp,
            isTrackedFullscreen = LauncherActiveAppTracker.isFullscreen(),
            isAvmBlankShowing = LauncherAvmBlankActivity.isShowing(),
        )
        packagesOnVirtualDisplays += packageName
        LauncherWindowState.hiddenForExternalApp = false
        LastAppTracker.recordLaunch(appCtx, packageName)
        LauncherActiveAppTracker.onAppLaunched(
            packageName = packageName,
            topActivityClass = componentName?.substringAfter('/', ""),
            isFullscreen = false,
            launchMode = targetMode.toLauncherAppLaunchMode(),
        )

        interactiveSplitOriginalState = null
        val prev = _uiState.value
        val nextState = prev.copy(
            mode = targetMode,
            splitPickerVisible = false,
            splitPickerOnLeft = false,
            primaryPackage = packageName,
            secondaryPackage = null,
            primarySlot = targetSlot,
            secondarySlot = VirtualDisplaySlot.SECONDARY,
            freeWindowBounds = restoredFreeWindowBounds,
            freeWindowWorkWidth = if (targetMode == VirtualDisplayLayoutMode.FREE_WINDOW) {
                prev.freeWindowWorkWidth
            } else {
                0
            },
            freeWindowWorkHeight = if (targetMode == VirtualDisplayLayoutMode.FREE_WINDOW) {
                prev.freeWindowWorkHeight
            } else {
                0
            },
            additionalFreeWindows = if (targetMode == VirtualDisplayLayoutMode.FREE_WINDOW) {
                retainedFreeWindows
            } else {
                emptyList()
            },
            revision = token,
        )
        _uiState.value = nextState
        DclUiStateNotifier.notifyUiStateChanged(appCtx, immediate = true)
        if (needsHostToFront) {
            bringHostToFrontForVirtualDisplay(appCtx, reason = "launch_single:$packageName")
        }
        LauncherVirtualDisplayFocusController.syncHostWindowFocus(appCtx, reason = "launch_single:$packageName")
        hideInactiveSurfaces(nextState.visibleVirtualDisplaySlots())
        ensureTaskMonitor(appCtx)

        Log.w(
            TAG,
            "launchSingleApp pkg=$packageName component=$componentName group=$packageGroup slot=$targetSlot mode=$targetMode readyDisplayId=$readyDisplayId",
        )
        DclLogRecorder.log(
            "VD",
            "launchSingleApp pkg=$packageName component=$componentName group=$packageGroup slot=$targetSlot mode=$targetMode readyDisplayId=$readyDisplayId",
        )

        if (readyDisplayId > 0) {
            dispatchLaunchOnDisplay(appCtx, targetSlot, readyDisplayId, launch)
        }
        return true
    }

    /**
     * Allocates and shows a Virtual Display slot for an external [android.content.IntentSender]
     * launch (e.g. third-party AppWidget click) WITHOUT issuing a launcher `MainActivity` launch
     * so the external Intent/deep-link is preserved.
     */
    fun prepareDisplayForExternalLaunch(
        context: Context,
        packageName: String,
        fullWidth: Boolean,
        skipOrphanCleanup: Boolean = false,
        freeWindow: Boolean = false,
    ): ExternalLaunchDisplayPrep? {
        if (packageName.isBlank()) return null
        val appCtx = context.applicationContext
        if (!skipOrphanCleanup) {
            cleanupOrphanVdTaskIfNeeded(appCtx, packageName)
        }
        appContext = appCtx
        stateBeforeSettings = null
        val oneAppPerDisplay = isOneAppPerDisplayEnabled(appCtx)
        val packageGroup = if (oneAppPerDisplay) resolvePackageGroup(appCtx, packageName) else VirtualDisplayGroup.OTHER
        val targetMode = when {
            freeWindow -> VirtualDisplayLayoutMode.FREE_WINDOW
            fullWidth -> VirtualDisplayLayoutMode.FULL_WIDTH
            else -> VirtualDisplayLayoutMode.EMBEDDED
        }
        val restoredFreeWindowBounds = if (targetMode == VirtualDisplayLayoutMode.FREE_WINDOW) {
            LauncherAppConfigStore.virtualDisplayFreeWindowBounds(appCtx, packageName)
        } else {
            null
        }
        val retainedFreeWindowCandidates = if (targetMode == VirtualDisplayLayoutMode.FREE_WINDOW) {
            retainedFreeWindowsForNextLaunch(_uiState.value, packageName)
        } else {
            emptyList()
        }
        val token = seqGen.incrementAndGet()

        var retainedFreeWindows: List<VirtualDisplayFreeWindowEntry> = emptyList()
        var targetSlot = VirtualDisplaySlot.PRIMARY
        var allocationFailed = false
        var targetExistingDisplayId = -1
        var surfaceAttached = false
        var secondaryDisplayIdToPause = -1
        val secondarySlotsToDetach = mutableListOf<Pair<VirtualDisplaySlot, Long>>()
        val nowMs = SystemClock.elapsedRealtime()
        synchronized(lock) {
            if (targetMode == VirtualDisplayLayoutMode.FREE_WINDOW) {
                retainedFreeWindows = retainedFreeWindowCandidates.filter { entry ->
                    slots.getValue(entry.slot).hasPackage(entry.packageName)
                }
                val selectedSlot = selectFreeWindowSlotForLaunch(
                    slotPackages = slots.mapValues { it.value.packageNames() },
                    lastAllocatedSlot = groupLastAllocatedSlot[packageGroup],
                    packageName = packageName,
                    preferredGroup = if (oneAppPerDisplay) packageGroup else null,
                    reservedSlots = retainedFreeWindows.mapTo(mutableSetOf()) { it.slot } +
                        programWindowSlotsLocked(),
                )
                if (selectedSlot == null) {
                    allocationFailed = true
                } else {
                    targetSlot = selectedSlot
                    if (oneAppPerDisplay) {
                        groupLastAllocatedSlot[packageGroup] = targetSlot
                    }
                }
            } else if (oneAppPerDisplay) {
                val alloc = selectVirtualDisplaySlotForGroupSingleLaunch(
                    slotPackages = slots.mapValues { it.value.packageNames() },
                    lastAllocatedSlot = groupLastAllocatedSlot[packageGroup],
                    packageName = packageName,
                    group = packageGroup,
                    excludedSlots = programWindowSlotsLocked(),
                )
                if (alloc == null) {
                    allocationFailed = true
                } else {
                    targetSlot = alloc.slot
                    if (alloc.newlyAllocated) {
                        groupLastAllocatedSlot[packageGroup] = targetSlot
                    }
                }
            } else {
                val secondary = slots.getValue(VirtualDisplaySlot.SECONDARY)
                val hadSecondaryApp = secondary.currentPackage != null || secondary.packages.isNotEmpty()
                if (hadSecondaryApp && secondary.displayId > 0) {
                    secondaryDisplayIdToPause = secondary.displayId
                }
                secondary.pendingLaunch = null
                secondary.activeLaunchJob?.cancel()
                secondary.activeLaunchJob = null
                secondary.packages.clear()
                secondary.currentPackage = null
                scheduleHolderDetachLocked(secondary, secondarySlotsToDetach)
            }

            if (!allocationFailed) {
                val holder = slots.getValue(targetSlot)
                targetExistingDisplayId = holder.displayId
                holder.pendingLaunch = null
                holder.activeLaunchJob?.cancel()
                holder.activeLaunchJob = null
                if (!oneAppPerDisplay && targetMode != VirtualDisplayLayoutMode.FREE_WINDOW) {
                    holder.packages.clear()
                }
                val existingState = holder.packages.remove(packageName)
                holder.packages[packageName] = existingState?.apply {
                    launchOrder = token
                    launchFinishedAtMs = nowMs
                    missingTaskPolls = 0
                    firstMissingAtMs = 0L
                    visibleTaskObserved = false
                    adoptedFromDefaultDisplay = false
                } ?: PackageTaskState(
                    packageName = packageName,
                    launchOrder = token,
                    launchFinishedAtMs = nowMs,
                )
                holder.currentPackage = packageName
                holder.hiddenAtMs = 0L
                pendingFallbackLaunch = null
                lastTouchedSlot = targetSlot
                lastFocusedDisplayId = -1
                surfaceAttached = holder.currentSurface != null && holder.attachedToAgent && holder.displayId > 0
            }
        }

        if (allocationFailed) {
            return null
        }

        if (targetExistingDisplayId > 0) {
            LauncherVdPauseController.resumeDisplay(
                displayId = targetExistingDisplayId,
                reason = null,
                source = "external_prepare:$packageName",
            )
        }

        val secondaryPaused = if (secondaryDisplayIdToPause > 0) {
            LauncherVdPauseController.pauseDisplay(
                context = appCtx,
                displayId = secondaryDisplayIdToPause,
                reason = VdPauseReason.HIDDEN,
                source = "external_prepare_hide_secondary:$packageName",
            )
        } else {
            false
        }

        if (secondarySlotsToDetach.isNotEmpty()) {
            scheduleSurfaceDetachAfterPause(
                slotsToDetach = secondarySlotsToDetach,
                delayForPause = secondaryPaused,
            )
        }

        val needsHostToFront = shouldBringHostToFrontForVirtualDisplay(
            isHostResumed = LauncherHomeActivityHolder.isResumed,
            hiddenForExternalApp = LauncherWindowState.hiddenForExternalApp,
            isTrackedFullscreen = LauncherActiveAppTracker.isFullscreen(),
            isAvmBlankShowing = LauncherAvmBlankActivity.isShowing(),
        )
        packagesOnVirtualDisplays += packageName
        LauncherWindowState.hiddenForExternalApp = false
        LastAppTracker.recordLaunch(appCtx, packageName)
        LauncherActiveAppTracker.onAppLaunched(
            packageName = packageName,
            topActivityClass = null,
            isFullscreen = false,
            launchMode = targetMode.toLauncherAppLaunchMode(),
        )

        interactiveSplitOriginalState = null
        val prev = _uiState.value
        val nextState = prev.copy(
            mode = targetMode,
            splitPickerVisible = false,
            splitPickerOnLeft = false,
            primaryPackage = packageName,
            secondaryPackage = null,
            primarySlot = targetSlot,
            secondarySlot = VirtualDisplaySlot.SECONDARY,
            freeWindowBounds = restoredFreeWindowBounds,
            freeWindowWorkWidth = if (targetMode == VirtualDisplayLayoutMode.FREE_WINDOW) {
                prev.freeWindowWorkWidth
            } else {
                0
            },
            freeWindowWorkHeight = if (targetMode == VirtualDisplayLayoutMode.FREE_WINDOW) {
                prev.freeWindowWorkHeight
            } else {
                0
            },
            additionalFreeWindows = if (targetMode == VirtualDisplayLayoutMode.FREE_WINDOW) {
                retainedFreeWindows
            } else {
                emptyList()
            },
            revision = token,
        )
        _uiState.value = nextState
        DclUiStateNotifier.notifyUiStateChanged(appCtx, immediate = true)
        if (needsHostToFront) {
            bringHostToFrontForVirtualDisplay(appCtx, reason = "external_prepare:$packageName")
        }
        LauncherVirtualDisplayFocusController.syncHostWindowFocus(appCtx, reason = "external_prepare:$packageName")
        hideInactiveSurfaces(nextState.visibleVirtualDisplaySlots())
        ensureTaskMonitor(appCtx)

        if (surfaceAttached && targetExistingDisplayId > 0) {
            scope.launch {
                runCatching { ensureSlotDensityDpiBeforeLaunch(appCtx, targetSlot, packageName) }
            }
        }

        Log.w(
            TAG,
            "prepareDisplayForExternalLaunch pkg=$packageName group=$packageGroup slot=$targetSlot mode=$targetMode existingDisplayId=$targetExistingDisplayId surfaceAttached=$surfaceAttached",
        )
        DclLogRecorder.log(
            "VD",
            "prepareDisplayForExternalLaunch pkg=$packageName group=$packageGroup slot=$targetSlot mode=$targetMode existingDisplayId=$targetExistingDisplayId surfaceAttached=$surfaceAttached",
        )
        return ExternalLaunchDisplayPrep(
            slot = targetSlot,
            displayId = targetExistingDisplayId,
            surfaceAttached = surfaceAttached,
        )
    }

    /**
     * Polls for the display id of a freshly prepared external-launch slot. The display is
     * created asynchronously when Compose attaches the virtual-display surface, so the
     * caller must wait before putting `launchDisplayId` into ActivityOptions.
     * [onReady] is always invoked on the main thread; displayId is -1 on timeout.
     */
    fun awaitExternalLaunchDisplayId(
        slot: VirtualDisplaySlot,
        timeoutMs: Long,
        onReady: (Int) -> Unit,
    ) {
        val deadline = SystemClock.elapsedRealtime() + timeoutMs
        fun poll() {
            val displayId = synchronized(lock) {
                slots[slot]?.displayId ?: -1
            }
            if (displayId > 0 || SystemClock.elapsedRealtime() >= deadline) {
                onReady(displayId)
            } else {
                mainHandler.postDelayed({ poll() }, 50L)
            }
        }
        mainHandler.post { poll() }
    }

    /**
     * Moves an already-launched task of [packageName] from Display 0 into a Virtual Display
     * (via `rootsvc vd.move_package` -> `dclwm MOVE_PKG_TO_DISPLAY`) and brings the launcher host
     * back to the foreground so the app appears inside the working zone.
     */
    suspend fun adoptPackageFromDefaultDisplay(
        context: Context,
        packageName: String,
        fullWidth: Boolean,
        freeWindow: Boolean = false,
    ): Boolean {
        if (packageName.isBlank() || LauncherAppConfigStore.isForcedFullscreenPackage(packageName)) return false
        val appCtx = context.applicationContext
        if (!isVirtualDisplayModeEffective(appCtx)) return false

        var targetSlot: VirtualDisplaySlot? = null
        var preparedNewSlot = false
        val current = _uiState.value
        if (current.hasAnyVisible &&
            current.mode != VirtualDisplayLayoutMode.SPLIT &&
            current.primaryPackage == packageName
        ) {
            targetSlot = current.primarySlot
        }
        if (targetSlot == null) {
            val prep = kotlinx.coroutines.withContext(Dispatchers.Main) {
                // The task we are adopting is already visible on display 0; cleaning up
                // "orphan" tasks for this package would dismiss the very task being moved.
                prepareDisplayForExternalLaunch(
                    context = appCtx,
                    packageName = packageName,
                    fullWidth = fullWidth,
                    skipOrphanCleanup = true,
                    freeWindow = freeWindow,
                )
            } ?: return false
            targetSlot = prep.slot
            preparedNewSlot = true
        }

        suspend fun rollbackPreparedAdoption(reason: String) {
            if (!preparedNewSlot) return
            kotlinx.coroutines.withContext(Dispatchers.Main) {
                val stateNow = _uiState.value
                if (stateNow.hasAnyVisible &&
                    stateNow.primarySlot == targetSlot &&
                    stateNow.primaryPackage == packageName
                ) {
                    Log.w(
                        TAG,
                        "rolling back failed external adoption pkg=$packageName slot=$targetSlot reason=$reason",
                    )
                    DclLogRecorder.log(
                        "VD",
                        "adoptRollback pkg=$packageName slot=$targetSlot reason=$reason",
                    )
                    hideAll(source = "adopt_rollback:$reason", pauseDisplays = false)
                }
            }
        }

        val initialAttached = synchronized(lock) {
            val h = slots.getValue(targetSlot)
            h.displayId > 0 && h.attachedToAgent
        }
        if (!initialAttached && (!LauncherHomeActivityHolder.isResumed || LauncherWindowState.hiddenForExternalApp)) {
            bringHostToFrontForVirtualDisplay(appCtx, reason = "adopt_prepare_surface:$packageName")
        }

        val deadlineMs = SystemClock.elapsedRealtime() + 1_800L
        var displayId = -1
        var broughtHostDuringWait = !initialAttached && !LauncherHomeActivityHolder.isResumed
        while (SystemClock.elapsedRealtime() < deadlineMs) {
            val stateNow = _uiState.value
            if (!stateNow.hasAnyVisible || stateNow.primaryPackage != packageName) {
                return false
            }
            val readyId = synchronized(lock) {
                val h = slots.getValue(targetSlot)
                if (h.displayId > 0 && h.attachedToAgent) h.displayId else -1
            }
            if (readyId > 0) {
                displayId = readyId
                break
            }
            if (!broughtHostDuringWait && !LauncherHomeActivityHolder.isResumed) {
                broughtHostDuringWait = true
                bringHostToFrontForVirtualDisplay(appCtx, reason = "adopt_wait_surface:$packageName")
            }
            delay(40L)
        }
        if (displayId <= 0) {
            displayId = synchronized(lock) { slots.getValue(targetSlot).displayId }
        }
        if (displayId <= 0) {
            Log.w(TAG, "adoptPackageFromDefaultDisplay timed out waiting for displayId pkg=$packageName slot=$targetSlot")
            DclLogRecorder.log("VD", "adoptPackageFromDefaultDisplay timeout pkg=$packageName slot=$targetSlot")
            rollbackPreparedAdoption("display_timeout")
            return false
        }

        runCatching { ensureDclwmReady(appCtx) }
        runCatching { ensureSlotDensityDpiBeforeLaunch(appCtx, targetSlot, packageName) }
        LauncherVdPauseController.resumeDisplay(
            displayId = displayId,
            reason = null,
            source = "adopt_default_display:$packageName",
        )

        var moveRes = RootSvcWmBridge.movePackageToDisplay(appCtx, packageName, displayId)
        if (!moveRes.ok) {
            delay(100L)
            moveRes = RootSvcWmBridge.movePackageToDisplay(appCtx, packageName, displayId)
        }

        if (!moveRes.ok) {
            Log.w(
                TAG,
                "adoptPackageFromDefaultDisplay pkg=$packageName slot=$targetSlot displayId=$displayId backend=${moveRes.backend} ok=false detail=${moveRes.detail}",
            )
            DclLogRecorder.log(
                "VD",
                "adoptPackageFromDefaultDisplay pkg=$packageName slot=$targetSlot displayId=$displayId backend=${moveRes.backend} ok=false detail=${moveRes.detail}",
            )
            rollbackPreparedAdoption("move_failed")
            return false
        }

        val movedTask = runCatching { RootSvcWmBridge.listTasks(appCtx) }
            .getOrNull()
            ?.firstOrNull { it.packageName == packageName && it.displayId == displayId }
        val targetBounds = synchronized(lock) {
            val holder = slots.getValue(targetSlot)
            if (holder.width > 0 && holder.height > 0) {
                Rect(0, 0, holder.width, holder.height)
            } else {
                null
            }
        }
        if (targetBounds != null &&
            movedTask != null &&
            (movedTask.left >= Protocol.OFF_LEFT || movedTask.top >= Protocol.OFF_TOP)
        ) {
            // A task minimized by DCLWM before the move keeps OFF-screen stack bounds
            // after movePackageToDisplay. Restore it to the target VD surface bounds.
            runCatching {
                RootSvcWmBridge.resizeTask(
                    context = appCtx,
                    taskId = movedTask.id,
                    bounds = targetBounds,
                )
            }.onSuccess { resizeRes ->
                if (!resizeRes.ok) {
                    Log.w(
                        TAG,
                        "adopt resize failed pkg=$packageName task=${movedTask.id} " +
                            "bounds=$targetBounds detail=${resizeRes.detail}",
                    )
                }
            }.onFailure { err ->
                Log.w(TAG, "adopt resize failed pkg=$packageName task=${movedTask.id}", err)
            }
        }

        if (!LauncherHomeActivityHolder.isResumed || LauncherWindowState.hiddenForExternalApp) {
            bringHostToFrontForVirtualDisplay(appCtx, reason = "adopt_default_display:$packageName")
        }

        synchronized(lock) {
            val holder = slots.getValue(targetSlot)
            holder.packages[packageName]?.let { pkgState ->
                pkgState.launchFinishedAtMs = SystemClock.elapsedRealtime()
                pkgState.missingTaskPolls = 0
                pkgState.firstMissingAtMs = 0L
                pkgState.visibleTaskObserved = false
                pkgState.adoptedFromDefaultDisplay = true
            }
        }

        dirtyFocusCacheDisplays.add(displayId)
        lastFocusedDisplayId = -1
        val stateNow = _uiState.value
        if (stateNow.hasAnyVisible && stateNow.primarySlot == targetSlot) {
            if (LauncherAppConfigStore.experimentalVirtualDisplayUnfocusIme(appCtx)) {
                requestDisplayFocus(
                    displayId = displayId,
                    slot = targetSlot,
                    reason = "adopt_default_display",
                )
            }
        }
        LauncherVirtualDisplayFocusController.syncHostWindowFocus(appCtx, reason = "adopt_default_display:$packageName")
        if (movedTask == null) {
            scheduleReconcileBurst(
                appCtx = appCtx,
                delaysMs = VD_POST_ADOPT_RECONCILE_DELAYS_MS,
                source = "post_adopt_missing",
            )
        }

        Log.w(
            TAG,
            "adoptPackageFromDefaultDisplay pkg=$packageName slot=$targetSlot displayId=$displayId backend=${moveRes.backend} ok=${moveRes.ok} detail=${moveRes.detail}",
        )
        DclLogRecorder.log(
            "VD",
            "adoptPackageFromDefaultDisplay pkg=$packageName slot=$targetSlot displayId=$displayId backend=${moveRes.backend} ok=${moveRes.ok} detail=${moveRes.detail}",
        )
        return true
    }

    internal fun hiddenDisplayCandidateForPackage(
        packageName: String,
    ): HiddenVirtualDisplayCandidate? {
        if (packageName.isBlank()) return null
        val visibleSlots = _uiState.value.visibleVirtualDisplaySlots()
        return synchronized(lock) {
            val protectedProgramSlots = programWindowSlotsLocked()
            val holder = slots.values.firstOrNull {
                it.slot !in protectedProgramSlots &&
                    it.slot !in visibleSlots &&
                    it.pendingLaunch == null &&
                    it.displayId > Display.DEFAULT_DISPLAY &&
                    (it.currentPackage == packageName || it.hasPackage(packageName))
            } ?: return@synchronized null
            HiddenVirtualDisplayCandidate(
                displayId = holder.displayId,
                hiddenAtMs = holder.hiddenAtMs,
            )
        }
    }

    internal fun hiddenDisplayPackagesSnapshot(): List<Pair<String, HiddenVirtualDisplayCandidate>> {
        val visibleSlots = _uiState.value.visibleVirtualDisplaySlots()
        return synchronized(lock) {
            val protectedProgramSlots = programWindowSlotsLocked()
            val result = ArrayList<Pair<String, HiddenVirtualDisplayCandidate>>()
            slots.values.forEach { holder ->
                if (holder.slot in protectedProgramSlots ||
                    holder.slot in visibleSlots ||
                    holder.pendingLaunch != null ||
                    holder.displayId <= Display.DEFAULT_DISPLAY
                ) {
                    return@forEach
                }
                val candidate = HiddenVirtualDisplayCandidate(
                    displayId = holder.displayId,
                    hiddenAtMs = holder.hiddenAtMs,
                )
                val seen = HashSet<String>()
                holder.currentPackage?.let { pkg ->
                    if (seen.add(pkg)) result += pkg to candidate
                }
                holder.packages.keys.forEach { pkg ->
                    if (seen.add(pkg)) result += pkg to candidate
                }
            }
            result
        }
    }

    /**
     * An app hosted in an off-screen VD can be recalled by an external launch (for example a
     * third-party widget click or notification) while its VD slot is hidden. Reveal the existing
     * slot instead of leaving the app active on a surface-less hidden display.
     */
    fun revealHiddenDisplayForPackage(
        context: Context,
        packageName: String,
    ): Boolean {
        if (packageName.isBlank()) return false
        val appCtx = context.applicationContext
        if (!isVirtualDisplayModeEffective(appCtx)) return false
        if (LauncherAvmRepository.isAvmActive.value || LauncherScreenOffActivity.isShowing()) {
            return false
        }

        val prev = _uiState.value
        val visibleSlots = prev.visibleVirtualDisplaySlots()
        val launchMode = LauncherAppConfigStore.appLaunchMode(appCtx, packageName)
        if (launchMode == LauncherAppLaunchMode.FULLSCREEN) return false
        val targetMode = launchMode.toVirtualDisplayLayoutMode()
        val restoredFreeWindowBounds = if (targetMode == VirtualDisplayLayoutMode.FREE_WINDOW) {
            LauncherAppConfigStore.virtualDisplayFreeWindowBounds(appCtx, packageName)
        } else {
            null
        }
        val retainedFreeWindowCandidates = if (targetMode == VirtualDisplayLayoutMode.FREE_WINDOW) {
            retainedFreeWindowsForNextLaunch(prev, packageName)
        } else {
            emptyList()
        }

        val targetSlot: VirtualDisplaySlot
        val displayId: Int
        val retainedFreeWindows: List<VirtualDisplayFreeWindowEntry>
        synchronized(lock) {
            val protectedProgramSlots = programWindowSlotsLocked()
            val holder = slots.values.firstOrNull {
                it.slot !in protectedProgramSlots &&
                    it.slot !in visibleSlots &&
                    it.pendingLaunch == null &&
                    it.displayId > Display.DEFAULT_DISPLAY &&
                    (it.currentPackage == packageName || it.hasPackage(packageName))
            } ?: return false
            targetSlot = holder.slot
            displayId = holder.displayId
            retainedFreeWindows = retainedFreeWindowCandidates.filter { entry ->
                entry.slot != targetSlot && slots.getValue(entry.slot).hasPackage(entry.packageName)
            }
        }
        if (LauncherVdPauseController.isPausedForReason(displayId, VdPauseReason.AVM) ||
            LauncherVdPauseController.isPausedForReason(displayId, VdPauseReason.SCREEN_OFF)
        ) {
            return false
        }

        appContext = appCtx
        stateBeforeSettings = null
        interactiveSplitOriginalState = null

        LauncherVdPauseController.resumeDisplay(
            displayId = displayId,
            reason = null,
            source = "reveal_hidden:$packageName",
        )

        val token = seqGen.incrementAndGet()
        val needsHostToFront = shouldBringHostToFrontForVirtualDisplay(
            isHostResumed = LauncherHomeActivityHolder.isResumed,
            hiddenForExternalApp = LauncherWindowState.hiddenForExternalApp,
            isTrackedFullscreen = LauncherActiveAppTracker.isFullscreen(),
            isAvmBlankShowing = LauncherAvmBlankActivity.isShowing(),
        )
        packagesOnVirtualDisplays += packageName
        LauncherWindowState.hiddenForExternalApp = false
        LastAppTracker.recordLaunch(appCtx, packageName)
        LauncherActiveAppTracker.onAppLaunched(
            packageName = packageName,
            topActivityClass = null,
            isFullscreen = false,
            launchMode = launchMode,
        )
        synchronized(lock) {
            val holder = slots.getValue(targetSlot)
            holder.currentPackage = packageName
            holder.hiddenAtMs = 0L
            holder.packages[packageName]?.let { pkgState ->
                pkgState.launchFinishedAtMs = SystemClock.elapsedRealtime()
                pkgState.missingTaskPolls = 0
                pkgState.firstMissingAtMs = 0L
                pkgState.visibleTaskObserved = true
            }
            lastTouchedSlot = targetSlot
            lastFocusedDisplayId = -1
        }
        dirtyFocusCacheDisplays.add(displayId)

        val nextState = prev.copy(
            mode = targetMode,
            splitPickerVisible = false,
            splitPickerOnLeft = false,
            primaryPackage = packageName,
            secondaryPackage = null,
            primarySlot = targetSlot,
            secondarySlot = VirtualDisplaySlot.SECONDARY,
            freeWindowBounds = restoredFreeWindowBounds,
            freeWindowWorkWidth = if (targetMode == VirtualDisplayLayoutMode.FREE_WINDOW) {
                prev.freeWindowWorkWidth
            } else {
                0
            },
            freeWindowWorkHeight = if (targetMode == VirtualDisplayLayoutMode.FREE_WINDOW) {
                prev.freeWindowWorkHeight
            } else {
                0
            },
            additionalFreeWindows = if (targetMode == VirtualDisplayLayoutMode.FREE_WINDOW) {
                retainedFreeWindows
            } else {
                emptyList()
            },
            revision = token,
        )
        _uiState.value = nextState
        DclUiStateNotifier.notifyUiStateChanged(appCtx, immediate = true)
        if (needsHostToFront) {
            bringHostToFrontForVirtualDisplay(appCtx, reason = "reveal_hidden:$packageName")
        }
        LauncherVirtualDisplayFocusController.syncHostWindowFocus(
            appCtx,
            reason = "reveal_hidden:$packageName",
        )
        hideInactiveSurfaces(nextState.visibleVirtualDisplaySlots())
        ensureTaskMonitor(appCtx)
        requestDisplayFocus(
            displayId = displayId,
            slot = targetSlot,
            reason = "reveal_hidden:$packageName",
        )

        Log.w(
            TAG,
            "revealHiddenDisplayForPackage pkg=$packageName slot=$targetSlot displayId=$displayId mode=$targetMode",
        )
        DclLogRecorder.log(
            "VD",
            "revealHidden pkg=$packageName slot=$targetSlot displayId=$displayId mode=$targetMode",
        )
        return true
    }

    fun confirmExternalLaunchOnVirtualDisplay(
        context: Context,
        packageName: String,
        slot: VirtualDisplaySlot,
    ) {
        val appCtx = context.applicationContext
        val displayId = synchronized(lock) {
            val holder = slots.getValue(slot)
            if (holder.currentPackage == packageName && holder.displayId > 0) {
                holder.packages[packageName]?.let { pkgState ->
                    pkgState.launchFinishedAtMs = SystemClock.elapsedRealtime()
                    pkgState.missingTaskPolls = 0
                    pkgState.firstMissingAtMs = 0L
                }
                holder.displayId
            } else {
                -1
            }
        }
        if (displayId <= 0) return
        dirtyFocusCacheDisplays.add(displayId)
        val stateNow = _uiState.value
        if (stateNow.hasAnyVisible &&
            stateNow.mode != VirtualDisplayLayoutMode.SPLIT &&
            stateNow.primarySlot == slot
        ) {
            lastFocusedDisplayId = -1
            if (LauncherAppConfigStore.experimentalVirtualDisplayUnfocusIme(appCtx)) {
                requestDisplayFocus(
                    displayId = displayId,
                    slot = slot,
                    reason = "widget_direct_launch_complete",
                )
            }
        }
    }

    /**
     * Launch a split preset using two distinct virtual displays.
     */
    fun launchSplitApps(
        context: Context,
        leftPackage: String,
        leftComponent: String?,
        rightPackage: String,
        rightComponent: String?,
        leftRatio: Float,
    ): Boolean {
        if (leftPackage.isBlank() || rightPackage.isBlank()) return false
        if (LauncherAppConfigStore.isForcedFullscreenPackage(leftPackage) ||
            LauncherAppConfigStore.isForcedFullscreenPackage(rightPackage)
        ) {
            return false
        }
        val appCtx = context.applicationContext
        LauncherExternalFullscreenAdoption.clearSuppression(leftPackage)
        LauncherExternalFullscreenAdoption.clearSuppression(rightPackage)
        cleanupOrphanVdTaskIfNeeded(appCtx, leftPackage)
        cleanupOrphanVdTaskIfNeeded(appCtx, rightPackage)
        appContext = appCtx
        stateBeforeSettings = null
        val oneAppPerDisplay = isOneAppPerDisplayEnabled(appCtx)
        if (oneAppPerDisplay && leftPackage == rightPackage) {
            Toast.makeText(appCtx, "VD: для сплита нужны два разных приложения", Toast.LENGTH_SHORT).show()
            return false
        }
        val leftGroup = if (oneAppPerDisplay) resolvePackageGroup(appCtx, leftPackage) else VirtualDisplayGroup.NAVIGATION
        val rightGroup = if (oneAppPerDisplay) resolvePackageGroup(appCtx, rightPackage) else VirtualDisplayGroup.NAVIGATION
        val ratio = leftRatio.coerceIn(0.2f, 0.8f)

        val leftToken = seqGen.incrementAndGet()
        val rightToken = seqGen.incrementAndGet()
        val leftLaunch = PendingLaunch(leftToken, leftPackage, leftComponent)
        val rightLaunch = PendingLaunch(rightToken, rightPackage, rightComponent)

        var primarySlot = VirtualDisplaySlot.PRIMARY
        var secondarySlot = VirtualDisplaySlot.SECONDARY
        var allocationFailed = false
        var primaryExistingDisplayId = -1
        var secondaryExistingDisplayId = -1
        var readyPrimaryId = -1
        var readySecondaryId = -1
        var movedSplitInfo: String? = null
        synchronized(lock) {
            if (oneAppPerDisplay) {
                val splitAlloc = selectVirtualDisplaySlotsForGroupSplit(
                    slotPackages = slots.mapValues { it.value.packageNames() },
                    lastAllocatedByGroup = groupLastAllocatedSlot,
                    activePackagesBySlot = slots.mapValues { it.value.currentPackage },
                    leftPackage = leftPackage,
                    rightPackage = rightPackage,
                    leftGroup = leftGroup,
                    rightGroup = rightGroup,
                    excludedSlots = programWindowSlotsLocked(),
                )
                if (splitAlloc == null) {
                    allocationFailed = true
                } else {
                    primarySlot = splitAlloc.leftSlot
                    secondarySlot = splitAlloc.rightSlot
                    splitAlloc.movedPackageFromSlot?.let { fromSlot ->
                        val movedPkg = splitAlloc.movedPackage
                        if (movedPkg != null) {
                            val fromHolder = slots.getValue(fromSlot)
                            fromHolder.packages.remove(movedPkg)
                            if (fromHolder.currentPackage == movedPkg) {
                                fromHolder.currentPackage = fromHolder.packages.keys.lastOrNull()
                            }
                            if (fromHolder.pendingLaunch?.packageName == movedPkg) {
                                fromHolder.pendingLaunch = null
                            }
                            val toSlot = if (movedPkg == leftPackage) primarySlot else secondarySlot
                            movedSplitInfo = "$movedPkg:$fromSlot->$toSlot"
                        }
                    }
                    if (splitAlloc.leftNewlyAllocated) {
                        groupLastAllocatedSlot[leftGroup] = primarySlot
                    }
                    if (splitAlloc.rightNewlyAllocated) {
                        groupLastAllocatedSlot[rightGroup] = secondarySlot
                    }
                }
            } else {
                slots.getValue(primarySlot).packages.clear()
                slots.getValue(secondarySlot).packages.clear()
            }
            if (!allocationFailed) {
                val primary = slots.getValue(primarySlot)
                val secondary = slots.getValue(secondarySlot)
                primaryExistingDisplayId = primary.displayId
                secondaryExistingDisplayId = secondary.displayId
                primary.activeLaunchJob?.cancel()
                secondary.activeLaunchJob?.cancel()
                primary.activeLaunchJob = null
                secondary.activeLaunchJob = null

                val existingLeftState = primary.packages.remove(leftPackage)
                primary.packages[leftPackage] = existingLeftState?.apply {
                    launchOrder = leftToken
                    adoptedFromDefaultDisplay = false
                    missingTaskPolls = 0
                } ?: PackageTaskState(
                    packageName = leftPackage,
                    launchOrder = leftToken,
                )

                val existingRightState = secondary.packages.remove(rightPackage)
                secondary.packages[rightPackage] = existingRightState?.apply {
                    launchOrder = rightToken
                    adoptedFromDefaultDisplay = false
                    missingTaskPolls = 0
                } ?: PackageTaskState(
                    packageName = rightPackage,
                    launchOrder = rightToken,
                )

                primary.currentPackage = leftPackage
                primary.pendingLaunch = leftLaunch
                secondary.currentPackage = rightPackage
                secondary.pendingLaunch = rightLaunch
                pendingFallbackLaunch = PendingFallbackLaunch.Split(
                    token = rightToken,
                    leftPackage = leftPackage,
                    leftComponent = leftComponent,
                    rightPackage = rightPackage,
                    rightComponent = rightComponent,
                    leftRatio = ratio,
                )
                lastTouchedSlot = primarySlot
                lastFocusedDisplayId = -1
                if (primary.currentSurface != null && primary.attachedToAgent && primary.displayId > 0) {
                    readyPrimaryId = primary.displayId
                }
                if (secondary.currentSurface != null && secondary.attachedToAgent && secondary.displayId > 0) {
                    readySecondaryId = secondary.displayId
                }
            }
        }

        if (allocationFailed) {
            Toast.makeText(appCtx, "VD: недостаточно свободных экранов для сплита", Toast.LENGTH_SHORT).show()
            return false
        }

        // First close any pause activities on both split displays before bringing apps back.
        if (primaryExistingDisplayId > 0) {
            LauncherVdPauseController.resumeDisplay(
                displayId = primaryExistingDisplayId,
                reason = null,
                source = "launch_split_left:$leftPackage",
            )
        }
        if (secondaryExistingDisplayId > 0) {
            LauncherVdPauseController.resumeDisplay(
                displayId = secondaryExistingDisplayId,
                reason = null,
                source = "launch_split_right:$rightPackage",
            )
        }

        val needsHostToFront = shouldBringHostToFrontForVirtualDisplay(
            isHostResumed = LauncherHomeActivityHolder.isResumed,
            hiddenForExternalApp = LauncherWindowState.hiddenForExternalApp,
            isTrackedFullscreen = LauncherActiveAppTracker.isFullscreen(),
            isAvmBlankShowing = LauncherAvmBlankActivity.isShowing(),
        )
        packagesOnVirtualDisplays += leftPackage
        packagesOnVirtualDisplays += rightPackage
        LauncherWindowState.hiddenForExternalApp = false
        LastAppTracker.recordLaunch(appCtx, leftPackage)
        LastAppTracker.recordLaunch(appCtx, rightPackage)
        LauncherActiveAppTracker.onAppLaunched(
            packageName = leftPackage,
            topActivityClass = leftComponent?.substringAfter('/', ""),
            isFullscreen = false,
            launchMode = LauncherAppLaunchMode.EMBEDDED,
        )

        interactiveSplitOriginalState = null
        _uiState.value = VirtualDisplayUiState(
            mode = VirtualDisplayLayoutMode.SPLIT,
            splitLeftRatio = ratio,
            primaryPackage = leftPackage,
            secondaryPackage = rightPackage,
            primarySlot = primarySlot,
            secondarySlot = secondarySlot,
            revision = rightToken,
        )
        DclUiStateNotifier.notifyUiStateChanged(appCtx, immediate = true)
        if (needsHostToFront) {
            bringHostToFrontForVirtualDisplay(appCtx, reason = "launch_split:$leftPackage+$rightPackage")
        }
        LauncherVirtualDisplayFocusController.syncHostWindowFocus(appCtx, reason = "launch_split:$leftPackage+$rightPackage")
        hideInactiveSurfaces(setOf(primarySlot, secondarySlot))
        ensureTaskMonitor(appCtx)

        Log.w(
            TAG,
            "launchSplitApps left=$leftPackage(group=$leftGroup,slot=$primarySlot,id=$readyPrimaryId) " +
                "right=$rightPackage(group=$rightGroup,slot=$secondarySlot,id=$readySecondaryId) " +
                "moved=${movedSplitInfo ?: "none"} ratio=$ratio",
        )
        DclLogRecorder.log(
            "VD",
            "launchSplitApps left=$leftPackage(group=$leftGroup,slot=$primarySlot,id=$readyPrimaryId) " +
                "right=$rightPackage(group=$rightGroup,slot=$secondarySlot,id=$readySecondaryId) " +
                "moved=${movedSplitInfo ?: "none"} ratio=$ratio",
        )

        dispatchSplitWhenReady(appCtx)
        return true
    }

    /**
     * Hide all virtual displays via {@code virtualDisplay.setSurface(null)} without destroying them.
     * Covers off-screen displays containing apps with [LauncherVdPauseActivity] so Android 9
     * reliably transitions those apps into `onStop()` before their surface is detached.
     */
    fun hideAll(
        source: String = "home",
        pauseDisplays: Boolean = true,
        deferPauseMs: Long = 0L,
    ) {
        postBackReconcileJob?.cancel()
        postBackReconcileJob = null
        if (source != "new_settings_open") {
            stateBeforeSettings = null
        }
        interactiveSplitOriginalState = null
        _visibleSplitResizeInProgress.value = false
        lastFocusedDisplayId = -1
        val hadVisible = _uiState.value.hasAnyVisible
        val oldState = _uiState.value
        val oldVisibleSlots = oldState.visibleVirtualDisplaySlots()
        val appCtx = appContext
        val shouldDeferPauseTimestamp = appCtx != null && pauseDisplays && deferPauseMs > 0L
        val hideNowMs = SystemClock.elapsedRealtime()
        var updatedState = oldState
        val slotsToDetach = mutableListOf<Pair<VirtualDisplaySlot, Long>>()
        val displayIdsToPause = mutableListOf<Int>()
        synchronized(lock) {
            pendingFallbackLaunch = null
            val protectedProgramSlots = _programWindowSessions.value.values
                .mapTo(mutableSetOf()) { it.slot }
            slots.values.forEach { holder ->
                if (holder.slot in protectedProgramSlots) return@forEach
                val pendingPkg = holder.pendingLaunch?.packageName
                val hadCancelled = holder.pendingLaunch != null || holder.activeLaunchJob != null
                holder.pendingLaunch = null
                holder.activeLaunchJob?.cancel()
                holder.activeLaunchJob = null
                if (hadCancelled) {
                    val rollbackPkg = pendingPkg ?: holder.currentPackage
                    val rollbackState = rollbackPkg?.let { holder.packages[it] }
                    if (rollbackState != null && rollbackState.launchFinishedAtMs == 0L && !rollbackState.taskObserved) {
                        holder.packages.remove(rollbackPkg)
                        val remainingCurrent = holder.packages.keys.lastOrNull()
                        holder.currentPackage = remainingCurrent
                        if (slots.values.none { it.slot != holder.slot && it.hasPackage(rollbackPkg) }) {
                            packagesOnVirtualDisplays.remove(rollbackPkg)
                        }
                        updatedState = virtualDisplayStateAfterPackageRemoved(
                            state = updatedState,
                            slot = holder.slot,
                            removedPackage = rollbackPkg,
                            fallbackPackage = remainingCurrent,
                            revision = updatedState.revision,
                        )
                    }
                }
                val hasHostedApp = holder.currentPackage != null || holder.packages.isNotEmpty()
                if (hasHostedApp && holder.displayId > 0) {
                    displayIdsToPause += holder.displayId
                    if (holder.slot in oldVisibleSlots || holder.hiddenAtMs <= 0L) {
                        holder.hiddenAtMs = if (shouldDeferPauseTimestamp) 0L else hideNowMs
                    }
                } else {
                    holder.hiddenAtMs = 0L
                }
                scheduleHolderDetachLocked(holder, slotsToDetach)
            }
        }
        var launchedAnyPause = false
        if (oldState.mode == VirtualDisplayLayoutMode.FREE_WINDOW && appCtx != null) {
            persistFreeWindowBounds(appCtx, oldState)
        }
        if (appCtx != null && pauseDisplays && displayIdsToPause.isNotEmpty()) {
            if (deferPauseMs > 0L) {
                val deferredIds = displayIdsToPause.toList()
                mainHandler.postDelayed(
                    {
                        val visibleIds = visibleDisplayIdsSnapshot()
                        var launchedDeferredPause = false
                        val pauseDispatchedIds = mutableSetOf<Int>()
                        deferredIds.filter { it !in visibleIds }.forEach { displayId ->
                            val dispatched = LauncherVdPauseController.pauseDisplay(
                                context = appCtx,
                                displayId = displayId,
                                reason = VdPauseReason.HIDDEN,
                                source = "hide_all_deferred:$source",
                            )
                            if (dispatched) {
                                launchedDeferredPause = true
                                pauseDispatchedIds += displayId
                            } else if (LauncherVdPauseController.isPausedForReason(displayId, VdPauseReason.HIDDEN)) {
                                pauseDispatchedIds += displayId
                            }
                        }
                        if (pauseDispatchedIds.isNotEmpty()) {
                            val pauseNowMs = SystemClock.elapsedRealtime()
                            val visibleSlotsNow = _uiState.value.visibleVirtualDisplaySlots()
                            synchronized(lock) {
                                slots.values.forEach { holder ->
                                    val hasHostedApp = holder.currentPackage != null || holder.packages.isNotEmpty()
                                    if (hasHostedApp &&
                                        holder.displayId in pauseDispatchedIds &&
                                        holder.slot !in visibleSlotsNow &&
                                        holder.hiddenAtMs <= 0L
                                    ) {
                                        holder.hiddenAtMs = pauseNowMs
                                    }
                                }
                            }
                        }
                        if (launchedDeferredPause) {
                            mainHandler.postDelayed(
                                {
                                    if (!_uiState.value.hasAnyVisible) {
                                        LauncherVirtualDisplayFocusController.restoreHostFocusAfterHiddenVdPause(
                                            appCtx,
                                            reason = "hide_all_deferred_post_pause:$source",
                                        )
                                    }
                                },
                                VD_PAUSE_DETACH_DELAY_MS,
                            )
                        }
                    },
                    deferPauseMs,
                )
            } else {
                displayIdsToPause.forEach { displayId ->
                    if (LauncherVdPauseController.pauseDisplay(
                            context = appCtx,
                            displayId = displayId,
                            reason = VdPauseReason.HIDDEN,
                            source = "hide_all:$source",
                        )
                    ) {
                        launchedAnyPause = true
                    }
                }
            }
        }
        if (hadVisible || updatedState.mode != VirtualDisplayLayoutMode.HIDDEN || updatedState != oldState) {
            _uiState.value = updatedState.copy(
                mode = VirtualDisplayLayoutMode.HIDDEN,
                splitPickerVisible = false,
                splitPickerOnLeft = false,
                additionalFreeWindows = emptyList(),
                revision = seqGen.incrementAndGet(),
            )
            appCtx?.let {
                DclUiStateNotifier.notifyUiStateChanged(it, immediate = true)
                LauncherVirtualDisplayFocusController.syncHostWindowFocus(it, reason = "hide_all:$source")
            } ?: LauncherVirtualDisplayFocusController.syncHostWindowFocus(reason = "hide_all:$source")
        }
        if (slotsToDetach.isNotEmpty()) {
            scheduleSurfaceDetachAfterPause(
                slotsToDetach = slotsToDetach,
                delayForPause = launchedAnyPause,
                afterDetach = if (launchedAnyPause && appCtx != null) {
                    {
                        if (!_uiState.value.hasAnyVisible) {
                            LauncherVirtualDisplayFocusController.restoreHostFocusAfterHiddenVdPause(
                                appCtx,
                                reason = "hide_all_post_pause:$source",
                            )
                        }
                    }
                } else {
                    null
                },
            )
        } else if (launchedAnyPause && appCtx != null) {
            mainHandler.postDelayed(
                {
                    if (!_uiState.value.hasAnyVisible) {
                        LauncherVirtualDisplayFocusController.restoreHostFocusAfterHiddenVdPause(
                            appCtx,
                            reason = "hide_all_post_pause:$source",
                        )
                    }
                },
                VD_PAUSE_DETACH_DELAY_MS,
            )
        }
        val pauseInfo = "paused=${if (pauseDisplays) displayIdsToPause.size else 0} pauseDisplays=$pauseDisplays deferPauseMs=$deferPauseMs"
        Log.w(TAG, "hideAll source=$source hadVisible=$hadVisible $pauseInfo")
        DclLogRecorder.log("VD", "hideAll source=$source hadVisible=$hadVisible $pauseInfo")
        if (hadVisible) {
            DclLogRecorder.log("VD_FOCUS", "hideAll source=$source cleared lastFocusedDisplayId")
        }
    }

    private fun visibleDisplayIdsSnapshot(): Set<Int> {
        val state = _uiState.value
        if (!state.hasAnyVisible) return emptySet()
        return synchronized(lock) {
            state.visibleVirtualDisplaySlots()
                .mapNotNull { slot -> slots.getValue(slot).displayId.takeIf { it > 0 } }
                .toSet()
        }
    }

    private fun hideInactiveSurfaces(
        visibleSlots: Set<VirtualDisplaySlot>,
        pauseDisplays: Boolean = true,
    ) {
        val slotsToHide = mutableListOf<Pair<VirtualDisplaySlot, Long>>()
        val displayIdsToPause = mutableListOf<Int>()
        val hideNowMs = SystemClock.elapsedRealtime()
        synchronized(lock) {
            // Desktop program windows are not part of _uiState; their SurfaceViews are owned by
            // the home widget. Never detach them when an unrelated main VD launches/hides.
            val protectedVisibleSlots = visibleSlots +
                _programWindowSessions.value.values.mapTo(mutableSetOf()) { it.slot }
            slots.values.forEach { holder ->
                if (holder.slot in visibleSlots) {
                    holder.hiddenAtMs = 0L
                }
                if (holder.slot !in protectedVisibleSlots) {
                    val pendingPkg = holder.pendingLaunch?.packageName
                    val hadCancelled = holder.pendingLaunch != null || holder.activeLaunchJob != null
                    holder.pendingLaunch = null
                    holder.activeLaunchJob?.cancel()
                    holder.activeLaunchJob = null
                    if (hadCancelled) {
                        val rollbackPkg = pendingPkg ?: holder.currentPackage
                        val rollbackState = rollbackPkg?.let { holder.packages[it] }
                        if (rollbackState != null && rollbackState.launchFinishedAtMs == 0L && !rollbackState.taskObserved) {
                            holder.packages.remove(rollbackPkg)
                            holder.currentPackage = holder.packages.keys.lastOrNull()
                            if (slots.values.none { it.slot != holder.slot && it.hasPackage(rollbackPkg) }) {
                                packagesOnVirtualDisplays.remove(rollbackPkg)
                            }
                        }
                    }
                    val hasHostedApp = holder.currentPackage != null || holder.packages.isNotEmpty()
                    if (hasHostedApp && holder.displayId > 0) {
                        displayIdsToPause += holder.displayId
                        if (holder.attachedToAgent || holder.currentSurface != null || holder.hiddenAtMs <= 0L) {
                            holder.hiddenAtMs = hideNowMs
                        }
                    } else {
                        holder.hiddenAtMs = 0L
                    }
                    scheduleHolderDetachLocked(holder, slotsToHide)
                }
            }
        }
        val appCtx = appContext
        var launchedAnyPause = false
        if (appCtx != null && pauseDisplays && displayIdsToPause.isNotEmpty()) {
            displayIdsToPause.forEach { displayId ->
                if (LauncherVdPauseController.pauseDisplay(
                        context = appCtx,
                        displayId = displayId,
                        reason = VdPauseReason.HIDDEN,
                        source = "hide_inactive",
                    )
                ) {
                    launchedAnyPause = true
                }
            }
        }
        if (slotsToHide.isEmpty()) {
            if (launchedAnyPause) {
                mainHandler.postDelayed(
                    {
                        if (_uiState.value.hasAnyVisible) {
                            reFocusActiveDisplay(reason = "after_hide_inactive_pause")
                        }
                    },
                    VD_PAUSE_DETACH_DELAY_MS,
                )
            }
            return
        }
        scheduleSurfaceDetachAfterPause(
            slotsToDetach = slotsToHide,
            delayForPause = launchedAnyPause,
            afterDetach = if (launchedAnyPause) {
                {
                    if (_uiState.value.hasAnyVisible) {
                        reFocusActiveDisplay(reason = "after_hide_inactive_pause")
                    }
                }
            } else {
                null
            },
        )
    }

    private fun scheduleSurfaceDetachAfterPause(
        slotsToDetach: List<Pair<VirtualDisplaySlot, Long>>,
        delayForPause: Boolean,
        afterDetach: (() -> Unit)? = null,
    ) {
        val executeDetach = Runnable {
            vdExecutor.execute {
                val matched = synchronized(lock) {
                    slotsToDetach.filter { (slot, expectedSeq) ->
                        val h = slots.getValue(slot)
                        h.pendingDetachSeq == expectedSeq &&
                            h.currentSurface == null &&
                            !h.attachedToAgent
                    }
                }
                if (matched.isNotEmpty()) {
                    activeVdBinder()?.let { binder ->
                        matched.forEach { (slot, _) ->
                            transactSetSurfaceNull(binder, slot.ordinal)
                        }
                    }
                }
                val surfacesToRelease = mutableListOf<Surface>()
                val callbacksToRun = mutableListOf<() -> Unit>()
                synchronized(lock) {
                    matched.forEach { (slot, expectedSeq) ->
                        val h = slots.getValue(slot)
                        if (h.pendingDetachSeq == expectedSeq) {
                            h.agentHasSurface = false
                            drainPendingDetachLocked(h, surfacesToRelease, callbacksToRun)
                        }
                    }
                }
                surfacesToRelease.forEach { surface -> runCatching { surface.release() } }
                callbacksToRun.forEach { cb -> runCatching { cb() } }
                if (afterDetach != null) {
                    mainHandler.post(afterDetach)
                }
            }
        }
        if (delayForPause) {
            mainHandler.postDelayed(executeDetach, VD_PAUSE_DETACH_DELAY_MS)
        } else {
            executeDetach.run()
        }
    }

    /**
     * Pauses currently visible (on-screen) virtual displays with [LauncherVdPauseActivity]
     * while stock 360 AVM is active, keeping [_uiState] and the VD surface overlay intact so
     * exiting AVM resumes without tearing down virtual displays or GLES2 shaders.
     *
     * Off-screen displays are already paused with [VdPauseReason.HIDDEN] when hidden.
     */
    fun pauseVisibleForAvm(context: Context): Int {
        val appCtx = context.applicationContext
        appContext = appCtx
        syncProgramWindowOverlayCoverage(appCtx, source = "avm_on")
        val state = _uiState.value
        if (!state.hasAnyVisible) return 0
        val displayIds = synchronized(lock) {
            state.visibleVirtualDisplaySlots()
                .mapNotNull { slot -> slots.getValue(slot).displayId.takeIf { it > 0 } }
                .distinct()
        }
        var pausedCount = 0
        displayIds.forEach { displayId ->
            if (LauncherVdPauseController.pauseDisplay(
                    context = appCtx,
                    displayId = displayId,
                    reason = VdPauseReason.AVM,
                    source = "avm_on",
                )
            ) {
                pausedCount++
            }
        }
        Log.w(TAG, "pauseVisibleForAvm mode=${state.mode} displayIds=$displayIds newlyPaused=$pausedCount")
        DclLogRecorder.log("VD", "pauseVisibleForAvm mode=${state.mode} displayIds=$displayIds newlyPaused=$pausedCount")
        return pausedCount
    }

    /**
     * Closes [LauncherVdPauseActivity] instances created for stock 360 AVM on visible displays
     * while keeping off-screen [VdPauseReason.HIDDEN] displays paused.
     */
    fun resumeVisibleAfterAvm(): Set<Int> {
        val resumed = LauncherVdPauseController.resumeAllForReason(
            reason = VdPauseReason.AVM,
            source = "avm_off",
        )
        syncProgramWindowOverlayCoverage(source = "avm_off")
        Log.w(TAG, "resumeVisibleAfterAvm resumedDisplayIds=$resumed")
        DclLogRecorder.log("VD", "resumeVisibleAfterAvm resumedDisplayIds=$resumed")
        return resumed
    }

    /**
     * Pauses currently visible virtual displays when [LauncherScreenOffActivity] covers the screen,
     * keeping [_uiState] and the VD surface overlay intact.
     */
    fun pauseVisibleForScreenOff(context: Context): Int {
        val appCtx = context.applicationContext
        appContext = appCtx
        syncProgramWindowOverlayCoverage(appCtx, source = "screen_off")
        val state = _uiState.value
        if (!state.hasAnyVisible) return 0
        val displayIds = synchronized(lock) {
            state.visibleVirtualDisplaySlots()
                .mapNotNull { slot -> slots.getValue(slot).displayId.takeIf { it > 0 } }
                .distinct()
        }
        var pausedCount = 0
        displayIds.forEach { displayId ->
            if (LauncherVdPauseController.pauseDisplay(
                    context = appCtx,
                    displayId = displayId,
                    reason = VdPauseReason.SCREEN_OFF,
                    source = "screen_off",
                )
            ) {
                pausedCount++
            }
        }
        Log.w(TAG, "pauseVisibleForScreenOff mode=${state.mode} displayIds=$displayIds newlyPaused=$pausedCount")
        DclLogRecorder.log("VD", "pauseVisibleForScreenOff mode=${state.mode} displayIds=$displayIds newlyPaused=$pausedCount")
        return pausedCount
    }

    /**
     * Closes [LauncherVdPauseActivity] instances created for [LauncherScreenOffActivity] on visible displays
     * while keeping off-screen [VdPauseReason.HIDDEN] or [VdPauseReason.AVM] displays paused.
     */
    fun resumeVisibleAfterScreenOff(): Set<Int> {
        val resumed = LauncherVdPauseController.resumeAllForReason(
            reason = VdPauseReason.SCREEN_OFF,
            source = "screen_off_closed",
        )
        syncProgramWindowOverlayCoverage(source = "screen_off_closed")
        Log.w(TAG, "resumeVisibleAfterScreenOff resumedDisplayIds=$resumed")
        DclLogRecorder.log("VD", "resumeVisibleAfterScreenOff resumedDisplayIds=$resumed")
        return resumed
    }

    fun hideForAvm() {
        val current = _uiState.value
        stateBeforeAvm = current.takeIf { it.hasAnyVisible }
        if (stateBeforeAvm != null) {
            hideAll(source = "avm_on")
        }
        Log.w(TAG, "hideForAvm savedMode=${stateBeforeAvm?.mode}")
        DclLogRecorder.log("VD", "hideForAvm savedMode=${stateBeforeAvm?.mode}")
    }

    fun restoreAfterAvm() {
        val saved = stateBeforeAvm
        stateBeforeAvm = null
        val restored = resolveVirtualDisplayStateAfterAvm(
            savedState = saved,
            currentState = _uiState.value,
            revision = seqGen.incrementAndGet(),
        )
        if (restored == null) {
            Log.w(TAG, "restoreAfterAvm skipped savedMode=${saved?.mode} currentMode=${_uiState.value.mode}")
            DclLogRecorder.log(
                "VD",
                "restoreAfterAvm skipped savedMode=${saved?.mode} currentMode=${_uiState.value.mode}",
            )
            return
        }
        synchronized(lock) {
            restored.visibleVirtualDisplaySlots().forEach { slot ->
                val id = slots.getValue(slot).displayId
                if (id > 0) {
                    LauncherVdPauseController.resumeDisplay(
                        displayId = id,
                        reason = null,
                        source = "restore_after_avm_$slot",
                    )
                }
            }
        }
        _uiState.value = restored
        restored.primaryPackage?.let { primaryPkg ->
            LauncherActiveAppTracker.onAppLaunched(
                packageName = primaryPkg,
                topActivityClass = null,
                isFullscreen = false,
                launchMode = restored.mode.toLauncherAppLaunchMode(),
            )
        }
        appContext?.let {
            DclUiStateNotifier.notifyUiStateChanged(it, immediate = true)
            LauncherVirtualDisplayFocusController.syncHostWindowFocus(it, reason = "restore_after_avm")
        } ?: LauncherVirtualDisplayFocusController.syncHostWindowFocus(reason = "restore_after_avm")
        Log.w(TAG, "restoreAfterAvm restoredMode=${restored.mode} pkg=${restored.primaryPackage}")
        DclLogRecorder.log("VD", "restoreAfterAvm restoredMode=${restored.mode} pkg=${restored.primaryPackage}")
    }

    fun hasSavedStateForSettings(): Boolean = stateBeforeSettings?.hasAnyVisible == true

    fun clearSavedStateForSettings() {
        val hadSaved = stateBeforeSettings != null
        stateBeforeSettings = null
        if (hadSaved) {
            syncProgramWindowOverlayCoverage(source = "clear_saved_settings")
        }
    }

    fun hideForSettings() {
        val current = _uiState.value
        stateBeforeSettings = current.takeIf { it.hasAnyVisible }
        if (stateBeforeSettings != null) {
            hideAll(source = "new_settings_open")
        }
        Log.w(TAG, "hideForSettings savedMode=${stateBeforeSettings?.mode}")
        DclLogRecorder.log("VD", "hideForSettings savedMode=${stateBeforeSettings?.mode}")
    }

    fun restoreAfterSettings() {
        val saved = stateBeforeSettings
        stateBeforeSettings = null
        val appCtx = appContext
        if (appCtx != null && !isVirtualDisplayModeEffective(appCtx)) {
            Log.w(TAG, "restoreAfterSettings skipped: VD mode no longer effective")
            DclLogRecorder.log("VD", "restoreAfterSettings skipped: VD mode no longer effective")
            return
        }
        val newRev = seqGen.incrementAndGet()
        val restored: VirtualDisplayUiState?
        synchronized(lock) {
            val slotPackages = slots.mapValues { it.value.packageNames() }
            restored = resolveVirtualDisplayStateAfterSettings(
                savedState = saved,
                currentState = _uiState.value,
                slotPackages = slotPackages,
                revision = newRev,
            )
            if (restored != null) {
                restored.visibleVirtualDisplaySlots().forEach { slot ->
                    val id = slots.getValue(slot).displayId
                    if (id > 0) {
                        LauncherVdPauseController.resumeDisplay(
                            displayId = id,
                            reason = VdPauseReason.HIDDEN,
                            source = "restore_after_settings_$slot",
                        )
                    }
                }
                lastTouchedSlot = restored.primarySlot
                lastFocusedDisplayId = -1
            }
        }
        if (restored == null) {
            Log.w(TAG, "restoreAfterSettings skipped savedMode=${saved?.mode} currentMode=${_uiState.value.mode}")
            DclLogRecorder.log(
                "VD",
                "restoreAfterSettings skipped savedMode=${saved?.mode} currentMode=${_uiState.value.mode}",
            )
            return
        }
        _uiState.value = restored
        restored.primaryPackage?.let { primaryPkg ->
            LauncherActiveAppTracker.onAppLaunched(
                packageName = primaryPkg,
                topActivityClass = null,
                isFullscreen = false,
                launchMode = restored.mode.toLauncherAppLaunchMode(),
            )
        }
        appCtx?.let {
            DclUiStateNotifier.notifyUiStateChanged(it, immediate = true)
            LauncherVirtualDisplayFocusController.syncHostWindowFocus(it, reason = "restore_after_settings")
        } ?: LauncherVirtualDisplayFocusController.syncHostWindowFocus(reason = "restore_after_settings")
        Log.w(TAG, "restoreAfterSettings restoredMode=${restored.mode} pkg=${restored.primaryPackage} sec=${restored.secondaryPackage}")
        DclLogRecorder.log("VD", "restoreAfterSettings restoredMode=${restored.mode} pkg=${restored.primaryPackage} sec=${restored.secondaryPackage}")
    }

    /**
     * Prepare for launching a FULLSCREEN app on the default display (display 0):
     * hides all virtual displays via {@code setSurface(null)} and, if [packageName] was previously
     * launched on a virtual display, moves its stack back to display 0 before invoking [onReady] on
     * the main thread.
     */
    fun prepareForDefaultDisplayFullscreen(
        context: Context,
        packageName: String,
        onReady: () -> Unit = {},
    ) {
        val appCtx = context.applicationContext
        appContext = appCtx
        stateBeforeAvm = null
        stateBeforeSettings = null
        hideAll(source = "fullscreen_launch:$packageName")
        if (packagesOnVirtualDisplays.remove(packageName)) {
            scope.launch {
                try {
                    runCatching {
                        ensureDclwmReady(appCtx)
                        val res = RootSvcWmBridge.movePackageToDisplay(appCtx, packageName, 0)
                        Log.w(TAG, "Moved $packageName back to default display 0 (${res.backend} ok=${res.ok})")
                    }.onFailure { err ->
                        Log.w(TAG, "movePackageToDisplay($packageName, 0) best-effort failed: ${err.message}")
                    }
                } finally {
                    mainHandler.post { onReady() }
                }
            }
        } else {
            onReady()
        }
    }

    private fun bringHostToFrontForVirtualDisplay(appCtx: Context, reason: String) {
        val bringAction = Runnable {
            LauncherForegroundHandoff.restoreLauncherWindow()
            val home = LauncherHomeActivityHolder.instance
            if (home != null && !home.isFinishing && !home.isDestroyed) {
                runCatching {
                    home.window.decorView.visibility = View.VISIBLE
                    val am = appCtx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
                    if (home.taskId > 0) {
                        am.moveTaskToFront(home.taskId, ActivityManager.MOVE_TASK_WITH_HOME)
                    } else {
                        startHostActivityWithoutHomeCategory(appCtx, reason)
                    }
                    Log.w(TAG, "bringHostToFrontForVirtualDisplay task=${home.taskId} reason=$reason")
                    DclLogRecorder.log("VD", "bringHostToFront task=${home.taskId} reason=$reason")
                }.onFailure { err ->
                    Log.w(TAG, "bringHostToFrontForVirtualDisplay moveTaskToFront failed reason=$reason: ${err.message}")
                    startHostActivityWithoutHomeCategory(appCtx, reason)
                }
            } else {
                startHostActivityWithoutHomeCategory(appCtx, reason)
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            bringAction.run()
        } else {
            mainHandler.post(bringAction)
        }
    }

    private fun startHostActivityWithoutHomeCategory(appCtx: Context, reason: String) {
        runCatching {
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
            Log.w(TAG, "startHostActivityWithoutHomeCategory reason=$reason")
            DclLogRecorder.log("VD", "startHostActivityWithoutHomeCategory reason=$reason")
        }.onFailure { err ->
            Log.w(TAG, "startHostActivityWithoutHomeCategory failed reason=$reason: ${err.message}")
        }
    }

    fun releaseSlot(
        slot: VirtualDisplaySlot,
        reason: String,
        expectedPackage: String? = null,
    ) {
        interactiveSplitOriginalState = null
        val surfacesToRelease = mutableListOf<Surface>()
        val callbacksToRun = mutableListOf<() -> Unit>()
        var releasedPackage: String? = null
        val oldState = _uiState.value
        val newState: VirtualDisplayUiState
        synchronized(lock) {
            val holder = slots.getValue(slot)
            if (expectedPackage != null &&
                holder.currentPackage != expectedPackage &&
                !holder.hasPackage(expectedPackage)
            ) {
                return
            }
            releasedPackage = holder.currentPackage ?: holder.packages.keys.lastOrNull()
            if (releasedPackage == null &&
                holder.packages.isEmpty() &&
                holder.displayId <= 0 &&
                holder.currentSurface == null &&
                holder.pendingDetachSurface == null &&
                !holder.agentHasSurface
            ) {
                return
            }
            val releasedDisplayId = holder.displayId
            val removedPackages = holder.packages.keys.toList()
            pendingDeferredPausesBySlot.remove(slot)
            holder.pendingLaunch = null
            holder.activeLaunchJob?.cancel()
            holder.activeLaunchJob = null
            holder.surfaceSeq++
            holder.currentSurface?.let { surfacesToRelease += it }
            holder.currentSurface = null
            holder.attachedToAgent = false
            holder.agentHasSurface = false
            drainPendingDetachLocked(holder, surfacesToRelease, callbacksToRun)
            holder.displayId = -1
            if (releasedDisplayId > 0) {
                LauncherVdPauseController.onDisplayReleased(releasedDisplayId, source = "release_slot:$slot")
            }
            holder.width = 0
            holder.height = 0
            holder.densityDpi = 0
            holder.appliedDensityDpi = 0
            holder.packages.clear()
            holder.currentPackage = null
            if (holder.slot == lastTouchedSlot) {
                lastFocusedDisplayId = -1
            }
            removedPackages.forEach { pkg ->
                if (slots.values.none { it.slot != slot && it.hasPackage(pkg) }) {
                    packagesOnVirtualDisplays.remove(pkg)
                }
            }
            releasedPackage?.let { pkg ->
                if (slots.values.none { it.slot != slot && it.hasPackage(pkg) }) {
                    packagesOnVirtualDisplays.remove(pkg)
                }
            }
            newState = virtualDisplayStateAfterRelease(
                state = oldState,
                releasedSlot = slot,
                releasedPackage = releasedPackage,
                revision = seqGen.incrementAndGet(),
            )
            _uiState.value = newState
            stateBeforeAvm = stateBeforeAvm?.let {
                virtualDisplayStateAfterRelease(
                    state = it,
                    releasedSlot = slot,
                    releasedPackage = releasedPackage,
                    revision = newState.revision,
                )
            }
            stateBeforeSettings = stateBeforeSettings?.let {
                virtualDisplayStateAfterRelease(
                    state = it,
                    releasedSlot = slot,
                    releasedPackage = releasedPackage,
                    revision = newState.revision,
                )
            }
        }

        appContext?.let {
            DclUiStateNotifier.notifyUiStateChanged(it, immediate = true)
            LauncherVirtualDisplayFocusController.syncHostWindowFocus(it, reason = "release_slot:$slot")
        } ?: LauncherVirtualDisplayFocusController.syncHostWindowFocus(reason = "release_slot:$slot")
        if (oldState.hasAnyVisible && !newState.hasAnyVisible) {
            mainHandler.post { LauncherActiveAppTracker.onHomePressed() }
        } else if (oldState.primaryPackage != newState.primaryPackage && newState.primaryPackage != null) {
            mainHandler.post {
                LauncherActiveAppTracker.onAppLaunched(
                    packageName = newState.primaryPackage,
                    topActivityClass = null,
                    isFullscreen = false,
                    launchMode = newState.mode.toLauncherAppLaunchMode(),
                )
            }
        }
        vdExecutor.execute {
            activeVdBinder()?.let { transactReleaseSlot(it, slot.ordinal) }
            surfacesToRelease.forEach { surface -> runCatching { surface.release() } }
            callbacksToRun.forEach { cb -> runCatching { cb() } }
        }
        if (packagesOnVirtualDisplays.isEmpty()) {
            taskMonitorJob?.cancel()
            taskMonitorJob = null
        }
        Log.w(TAG, "releaseSlot slot=$slot pkg=$releasedPackage reason=$reason")
        DclLogRecorder.log("VD", "releaseSlot slot=$slot pkg=$releasedPackage reason=$reason")
    }

    private fun removePackageFromSlot(
        slot: VirtualDisplaySlot,
        packageName: String,
        reason: String,
        onlyIfUnstarted: Boolean = false,
    ) {
        val shouldReleaseSlot: Boolean
        val oldState = _uiState.value
        val newState: VirtualDisplayUiState?
        synchronized(lock) {
            val holder = slots.getValue(slot)
            val pkgState = holder.packages[packageName] ?: return
            if (onlyIfUnstarted && (pkgState.launchFinishedAtMs > 0L || pkgState.taskObserved)) {
                return
            }
            if (holder.pendingLaunch?.packageName == packageName) {
                holder.pendingLaunch = null
                holder.activeLaunchJob?.cancel()
                holder.activeLaunchJob = null
            }
            if (holder.packages.size <= 1) {
                shouldReleaseSlot = true
                newState = null
            } else {
                shouldReleaseSlot = false
                holder.packages.remove(packageName)
                val remainingCurrent = holder.currentPackage?.takeIf { it != packageName && it in holder.packages }
                    ?: holder.packages.keys.lastOrNull()
                holder.currentPackage = remainingCurrent
                if (slots.values.none { it.slot != slot && it.hasPackage(packageName) }) {
                    packagesOnVirtualDisplays.remove(packageName)
                }
                interactiveSplitOriginalState = null
                val updatedAfterRemoval = virtualDisplayStateAfterPackageRemoved(
                    state = oldState,
                    slot = slot,
                    removedPackage = packageName,
                    fallbackPackage = remainingCurrent,
                    revision = seqGen.incrementAndGet(),
                )
                val updated = if (remainingCurrent != null &&
                    oldState.primaryPackage == packageName &&
                    oldState.mode != VirtualDisplayLayoutMode.SPLIT
                ) {
                    appContext?.let {
                        applyConfiguredLayoutForPromotedPackage(
                            context = it,
                            state = updatedAfterRemoval,
                            packageName = remainingCurrent,
                            revision = updatedAfterRemoval.revision,
                        )
                    } ?: updatedAfterRemoval
                } else {
                    updatedAfterRemoval
                }
                _uiState.value = updated
                stateBeforeAvm = stateBeforeAvm?.let {
                    virtualDisplayStateAfterPackageRemoved(
                        state = it,
                        slot = slot,
                        removedPackage = packageName,
                        fallbackPackage = remainingCurrent,
                        revision = updated.revision,
                    )
                }
                stateBeforeSettings = stateBeforeSettings?.let {
                    virtualDisplayStateAfterPackageRemoved(
                        state = it,
                        slot = slot,
                        removedPackage = packageName,
                        fallbackPackage = remainingCurrent,
                        revision = updated.revision,
                    )
                }
                newState = updated
            }
        }
        if (shouldReleaseSlot) {
            releaseSlot(slot = slot, reason = reason, expectedPackage = packageName)
            return
        }
        if (newState != null) {
            hideInactiveSurfaces(newState.visibleVirtualDisplaySlots())
        }
        appContext?.let { DclUiStateNotifier.notifyUiStateChanged(it, immediate = true) }
        if (newState != null && oldState.primaryPackage != newState.primaryPackage && newState.primaryPackage != null) {
            mainHandler.post {
                LauncherActiveAppTracker.onAppLaunched(
                    packageName = newState.primaryPackage,
                    topActivityClass = null,
                    isFullscreen = false,
                    launchMode = newState.mode.toLauncherAppLaunchMode(),
                )
            }
        }
        Log.w(TAG, "removePackageFromSlot slot=$slot pkg=$packageName reason=$reason")
        DclLogRecorder.log("VD", "removePackageFromSlot slot=$slot pkg=$packageName reason=$reason")
    }

    /**
     * Fully releases all virtual displays and closes the input client (e.g. when disabling the mode).
     */
    fun releaseAll() {
        _visibleSplitResizeInProgress.value = false
        stateBeforeAvm = null
        stateBeforeSettings = null
        interactiveSplitOriginalState = null
        lastFocusedDisplayId = -1
        val surfacesToRelease = mutableListOf<Surface>()
        val callbacksToRun = mutableListOf<() -> Unit>()
        synchronized(lock) {
            pendingFallbackLaunch = null
            slots.values.forEach { holder ->
                holder.pendingLaunch = null
                holder.activeLaunchJob?.cancel()
                holder.activeLaunchJob = null
                holder.surfaceSeq++
                holder.currentSurface?.let { surfacesToRelease += it }
                holder.currentSurface = null
                holder.attachedToAgent = false
                holder.agentHasSurface = false
                drainPendingDetachLocked(holder, surfacesToRelease, callbacksToRun)
                holder.displayId = -1
                holder.width = 0
                holder.height = 0
                holder.densityDpi = 0
                holder.appliedDensityDpi = 0
                holder.packages.clear()
                holder.currentPackage = null
            }
            groupLastAllocatedSlot.clear()
            clearProgramWindowSessionsLocked()
        }
        LauncherVdPauseController.clearAll(source = "release_all")
        taskMonitorJob?.cancel()
        taskMonitorJob = null
        postBackReconcileJob?.cancel()
        postBackReconcileJob = null
        packagesOnVirtualDisplays.clear()
        vdInputClient.close()
        _uiState.value = VirtualDisplayUiState(mode = VirtualDisplayLayoutMode.HIDDEN, revision = seqGen.incrementAndGet())
        LauncherVirtualDisplayFocusController.syncHostWindowFocus(appContext, reason = "release_all")
        vdExecutor.execute {
            activeVdBinder()?.let { binder -> transactReleaseAll(binder) }
            surfacesToRelease.forEach { surf -> runCatching { surf.release() } }
            callbacksToRun.forEach { cb -> runCatching { cb() } }
        }
        Log.w(TAG, "releaseAll")
        DclLogRecorder.log("VD", "releaseAll")
    }

    /**
     * After "close all apps" releases only the virtual displays that no longer host any foreign
     * task. Displays still holding a live task are kept (hidden/paused): releasing a VirtualDisplay
     * would make Android 9 move its tasks to display 0 and open them fullscreen.
     */
    fun releaseDisplaysWithoutForeignTasks(tasks: List<DclwmWindowTask>, ownPackages: Set<String>) {
        val kept = mutableListOf<VirtualDisplaySlot>()
        val toRelease = synchronized(lock) {
            slots.values.mapNotNull { holder ->
                val hasState = holder.displayId > 0 ||
                    holder.packages.isNotEmpty() ||
                    holder.currentPackage != null ||
                    holder.currentSurface != null ||
                    holder.agentHasSurface
                if (!hasState) return@mapNotNull null
                val hasForeignTask = holder.displayId > 0 && tasks.any {
                    it.displayId == holder.displayId && it.packageName !in ownPackages
                }
                if (hasForeignTask) {
                    kept += holder.slot
                    null
                } else {
                    holder.slot
                }
            }
        }
        toRelease.forEach { slot -> releaseSlot(slot = slot, reason = "close_all_no_foreign_tasks") }
        val closedProgramWindowIds = synchronized(lock) {
            _programWindowSessions.value.values
                .filter { it.slot in toRelease }
                .map { it.windowId }
        }
        // Close All is an explicit reset: any program-window session whose VD/task was just
        // released must return to the logo placeholder, even if its page is off-screen.
        closedProgramWindowIds.forEach { closeProgramWindow(it) }
        Log.w(TAG, "releaseDisplaysWithoutForeignTasks released=$toRelease kept=$kept")
        DclLogRecorder.log("VD", "releaseDisplaysWithoutForeignTasks released=$toRelease kept=$kept")
    }

    /**
     * Called from the Compose surface host when a Surface becomes available for [slot].
     */
    fun attachSurface(
        context: Context,
        slot: VirtualDisplaySlot,
        surface: Surface,
        rawWidth: Int,
        rawHeight: Int,
    ) {
        val appCtx = context.applicationContext
        appContext = appCtx
        val width = normalizeDimension(rawWidth)
        val height = normalizeDimension(rawHeight)
        val densityDpi = densityDpiForSlot(appCtx, slot)

        val prevSurfaces = mutableListOf<Surface>()
        val prevCallbacks = mutableListOf<() -> Unit>()
        val mySeq: Long
        synchronized(lock) {
            val holder = slots.getValue(slot)
            holder.currentSurface?.takeIf { it !== surface }?.let { prevSurfaces += it }
            drainPendingDetachLocked(holder, prevSurfaces, prevCallbacks)
            holder.currentSurface = surface
            holder.attachedToAgent = false
            holder.width = width
            holder.height = height
            holder.densityDpi = densityDpi
            mySeq = ++holder.surfaceSeq
        }

        vdExecutor.execute {
            fun releaseReplacedResources(detachAgentFirst: Boolean) {
                if (detachAgentFirst && (prevSurfaces.isNotEmpty() || prevCallbacks.isNotEmpty())) {
                    val shouldNull = synchronized(lock) {
                        val h = slots.getValue(slot)
                        h.currentSurface == null && !h.attachedToAgent && h.agentHasSurface
                    }
                    if (shouldNull) {
                        activeVdBinder()?.let { binder ->
                            transactSetSurfaceNull(binder, slot.ordinal)
                        }
                        synchronized(lock) {
                            val h = slots.getValue(slot)
                            if (h.currentSurface == null && !h.attachedToAgent) {
                                h.agentHasSurface = false
                            }
                        }
                    }
                }
                prevSurfaces.forEach { prev ->
                    if (prev !== surface) {
                        runCatching { prev.release() }
                    }
                }
                prevCallbacks.forEach { cb -> runCatching { cb() } }
            }

            val stillValid: Boolean
            val ownedByPendingDetach: Boolean
            synchronized(lock) {
                val holder = slots.getValue(slot)
                stillValid = holder.surfaceSeq == mySeq && holder.currentSurface === surface
                ownedByPendingDetach = holder.pendingDetachSurface === surface
            }
            if (!stillValid) {
                releaseReplacedResources(detachAgentFirst = true)
                if (!ownedByPendingDetach) {
                    runCatching { surface.release() }
                }
                return@execute
            }

            var agentError: Throwable? = null
            val binder = runCatching { ensureVdAgentReady(appCtx) }.getOrElse { err ->
                agentError = err
                Log.e(TAG, "ensureVdAgentReady failed slot=$slot: ${err.message}", err)
                DclLogRecorder.log("VD", "ERROR ensureVdAgentReady failed slot=$slot: ${err.message}")
                null
            }
            if (binder == null) {
                releaseReplacedResources(detachAgentFirst = false)
                val shouldFallback = synchronized(lock) {
                    val holder = slots.getValue(slot)
                    holder.surfaceSeq == mySeq &&
                        holder.currentSurface === surface &&
                        (holder.pendingLaunch != null || holder.currentPackage != null)
                }
                if (shouldFallback) {
                    triggerFreeformFallback(
                        appCtx = appCtx,
                        reason = "ensure_vd_agent_failed:${agentError?.message ?: "unknown"}",
                    )
                }
                return@execute
            }

            val displayId = transactAttachSurface(
                binder = binder,
                slotIndex = slot.ordinal,
                clientToken = launcherClientToken,
                surface = surface,
                width = width,
                height = height,
                densityDpi = densityDpi,
            )

            var pending: PendingLaunch? = null
            var staleAfterAttach = false
            var shouldFallbackAfterAttachFailure = false
            synchronized(lock) {
                val holder = slots.getValue(slot)
                if (holder.surfaceSeq == mySeq && holder.currentSurface === surface) {
                    if (displayId > 0) {
                        holder.displayId = displayId
                        holder.attachedToAgent = true
                        holder.agentHasSurface = true
                        holder.appliedDensityDpi = densityDpi
                        pending = holder.pendingLaunch
                    } else {
                        staleAfterAttach = true
                        shouldFallbackAfterAttachFailure =
                            holder.pendingLaunch != null || holder.currentPackage != null
                    }
                } else {
                    staleAfterAttach = true
                }
            }

            // VdAgent has now replaced any previous Surface on this slot (or failed).
            releaseReplacedResources(detachAgentFirst = displayId <= 0)

            if (shouldFallbackAfterAttachFailure) {
                DclLogRecorder.log("VD", "ERROR attachSurface failed slot=$slot displayId=$displayId")
                triggerFreeformFallback(
                    appCtx = appCtx,
                    reason = "attach_surface_failed:slot=$slot,displayId=$displayId",
                )
                return@execute
            }

            if (staleAfterAttach) {
                if (displayId > 0) {
                    transactSetSurfaceNull(binder, slot.ordinal)
                    synchronized(lock) {
                        val holder = slots.getValue(slot)
                        if (holder.currentSurface == null && !holder.attachedToAgent) {
                            holder.agentHasSurface = false
                        }
                    }
                }
                val stillReferenced = synchronized(lock) {
                    val holder = slots.getValue(slot)
                    holder.currentSurface === surface || holder.pendingDetachSurface === surface
                }
                if (!stillReferenced) {
                    runCatching { surface.release() }
                }
                return@execute
            }

            Log.w(
                TAG,
                "attachSurface slot=$slot displayId=$displayId ${width}x${height}@$densityDpi pending=${pending?.packageName}",
            )
            DclLogRecorder.log(
                "VD",
                "attachSurface slot=$slot displayId=$displayId ${width}x${height}@$densityDpi pending=${pending?.packageName}",
            )
            mainHandler.post {
                LauncherVirtualDisplaySplitHandleOverlay.bringToFront()
                LauncherVirtualDisplayFreeWindowHandleOverlay.bringToFront()
            }

            val currentUiState = _uiState.value
            val programWindowActive = _programWindowSessions.value.values.any {
                it.slot == slot && !it.suspended
            }
            val isVisibleNow = slot in currentUiState.visibleVirtualDisplaySlots() || programWindowActive
            if (displayId > 0 && isVisibleNow && !LauncherAvmRepository.isAvmActive.value) {
                LauncherVdPauseController.resumeDisplay(
                    displayId = displayId,
                    reason = null,
                    source = "attach_surface:$slot",
                )
            }

            val toLaunch = pending
            if (displayId > 0 && toLaunch != null) {
                if (_uiState.value.mode == VirtualDisplayLayoutMode.SPLIT) {
                    dispatchSplitWhenReady(appCtx)
                } else {
                    dispatchLaunchOnDisplay(appCtx, slot, displayId, toLaunch)
                }
            }
        }
    }

    /**
     * Called when the hosting View changes size while visible (e.g. EMBEDDED <-> FULL_WIDTH <-> SPLIT).
     */
    fun resizeSurface(
        context: Context,
        slot: VirtualDisplaySlot,
        rawWidth: Int,
        rawHeight: Int,
    ) {
        val appCtx = context.applicationContext
        val width = normalizeDimension(rawWidth)
        val height = normalizeDimension(rawHeight)
        val densityDpi = densityDpiForSlot(appCtx, slot)
        val mySeq: Long
        synchronized(lock) {
            val holder = slots.getValue(slot)
            if (holder.width == width && holder.height == height && holder.densityDpi == densityDpi) {
                return
            }
            holder.width = width
            holder.height = height
            holder.densityDpi = densityDpi
            mySeq = holder.surfaceSeq
        }

        vdExecutor.execute {
            val shouldResize = synchronized(lock) {
                val holder = slots.getValue(slot)
                holder.surfaceSeq == mySeq && holder.attachedToAgent
            }
            if (!shouldResize) return@execute
            activeVdBinder()?.let { binder ->
                if (transactResize(binder, slot.ordinal, width, height, densityDpi)) {
                    synchronized(lock) {
                        val holder = slots.getValue(slot)
                        if (holder.surfaceSeq == mySeq) {
                            holder.appliedDensityDpi = densityDpi
                        }
                    }
                    Log.d(TAG, "resizeSurface slot=$slot -> ${width}x${height}@$densityDpi")
                }
            }
        }
    }

    /**
     * Called when a hosting surface is destroyed so we detach only if [surface] is still active
     * or waiting in a delayed hide-after-pause window.
     *
     * @return `true` when [onDetached] ownership was taken and will be invoked after VdAgent
     * finishes `setSurface(null)`.
     */
    fun detachSurfaceIfMatches(
        slot: VirtualDisplaySlot,
        surface: Surface,
        onDetached: (() -> Unit)? = null,
        waitForSyncDetach: Boolean = false,
    ): Boolean {
        val extraSurfaces = mutableListOf<Surface>()
        val extraCallbacks = mutableListOf<() -> Unit>()
        val detachNow: Boolean
        synchronized(lock) {
            val holder = slots.getValue(slot)
            when {
                holder.currentSurface === surface -> {
                    holder.surfaceSeq++
                    holder.currentSurface = null
                    holder.attachedToAgent = false
                    drainPendingDetachLocked(holder, extraSurfaces, extraCallbacks)
                    detachNow = true
                }
                holder.pendingDetachSurface === surface && holder.pendingDetachSeq != 0L -> {
                    if (onDetached != null && !waitForSyncDetach) {
                        holder.pendingDetachCallbacks += onDetached
                        return true
                    }
                    drainPendingDetachLocked(holder, extraSurfaces, extraCallbacks)
                    detachNow = true
                }
                else -> {
                    detachNow = false
                }
            }
        }
        if (!detachNow) {
            return false
        }
        flushPendingDeferredPausesForSlot(slot)
        val latch = if (waitForSyncDetach) CountDownLatch(1) else null
        vdExecutor.execute {
            try {
                activeVdBinder()?.let { binder ->
                    transactSetSurfaceNull(binder, slot.ordinal)
                }
                synchronized(lock) {
                    val holder = slots.getValue(slot)
                    if (holder.currentSurface == null && !holder.attachedToAgent) {
                        holder.agentHasSurface = false
                    }
                }
            } finally {
                latch?.countDown()
            }
            if (!waitForSyncDetach) {
                runCatching { surface.release() }
            }
            extraSurfaces.forEach { surf ->
                if (surf !== surface) {
                    runCatching { surf.release() }
                }
            }
            extraCallbacks.forEach { cb -> runCatching { cb() } }
            onDetached?.let { cb -> runCatching { cb() } }
        }
        if (latch != null) {
            runCatching { latch.await(200L, TimeUnit.MILLISECONDS) }
        }
        return true
    }

    /**
     * Forward touch event from the hosting View for [slot] into the virtual display via uid=1000 VdAgent.
     */
    fun dispatchTouch(slot: VirtualDisplaySlot, event: MotionEvent, viewWidth: Int, viewHeight: Int): Boolean {
        if (viewWidth <= 0 || viewHeight <= 0) return false
        LauncherVirtualDisplayProgramWindowCloseOverlay.onUserInteraction(event.actionMasked)
        val displayId: Int
        val vdWidth: Int
        val vdHeight: Int
        synchronized(lock) {
            val holder = slots.getValue(slot)
            displayId = holder.displayId
            vdWidth = holder.width
            vdHeight = holder.height
        }
        if (displayId <= 0 || vdWidth <= 0 || vdHeight <= 0) return false
        val scaleX = vdWidth.toFloat() / viewWidth.toFloat()
        val scaleY = vdHeight.toFloat() / viewHeight.toFloat()
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            programWindowWakeJob?.cancel()
            val slotChanged = lastTouchedSlot != slot
            lastTouchedSlot = slot
            if (shouldRequestDisplayFocusOnTouch(slotChanged, lastFocusedDisplayId, displayId)) {
                requestDisplayFocus(
                    displayId = displayId,
                    slot = slot,
                    reason = if (slotChanged) "touch_slot_changed" else "touch_display_unfocused",
                )
            } else {
                DclLogRecorder.log(
                    "VD_FOCUS",
                    "touchDown alreadyFocused slot=$slot displayId=$displayId",
                )
            }
            Log.d(
                TAG,
                "dispatchTouch DOWN slot=$slot displayId=$displayId x=${event.x * scaleX} y=${event.y * scaleY} view=${viewWidth}x${viewHeight} vd=${vdWidth}x${vdHeight}",
            )
        }
        vdInputClient.sendMotionEvent(displayId, event, scaleX, scaleY)
        return true
    }

    /**
     * Send KEYCODE_BACK into the last-touched visible virtual display.
     */
    fun sendBackToActiveDisplay(): Boolean {
        val state = _uiState.value
        if (!state.hasAnyVisible) return false
        val targetSlot = when {
            state.mode == VirtualDisplayLayoutMode.FREE_WINDOW ->
                lastTouchedSlot.takeIf { it in state.visibleVirtualDisplaySlots() } ?: state.primarySlot
            lastTouchedSlot == state.secondarySlot && state.isSecondaryVisible -> state.secondarySlot
            else -> state.primarySlot
        }
        val displayId = synchronized(lock) { slots.getValue(targetSlot).displayId }
        if (displayId <= 0) {
            DclLogRecorder.log(
                "VD_FOCUS",
                "sendBack skipped slot=$targetSlot displayId=$displayId mode=${state.mode}",
            )
            return false
        }
        Log.w(TAG, "sendBackToActiveDisplay slot=$targetSlot displayId=$displayId")
        DclLogRecorder.log(
            "VD_FOCUS",
            "sendBackToActiveDisplay slot=$targetSlot displayId=$displayId lastTouchedSlot=$lastTouchedSlot lastFocusedDisplayId=$lastFocusedDisplayId mode=${state.mode}",
        )
        vdInputClient.sendKeyClick(displayId, KeyEvent.KEYCODE_BACK)
        appContext?.let { schedulePostBackReconcile(it) }
        return true
    }

    /** True when [displayId] hosts an in-widget program window (visible page or paused page). */
    fun isProgramWindowDisplay(displayId: Int): Boolean = displayId > 0 && synchronized(lock) {
        _programWindowSessions.value.values.any {
            slots.getValue(it.slot).displayId == displayId
        }
    }

    /** Sends system Back into the program-window surface that was touched last. */
    fun sendBackToProgramWindow(): Boolean {
        val target = synchronized(lock) {
            val active = _programWindowSessions.value.values.filter {
                !it.suspended && slots.getValue(it.slot).displayId > 0
            }
            (active.firstOrNull { it.slot == lastTouchedSlot } ?: active.firstOrNull())
                ?.let { it.slot to slots.getValue(it.slot).displayId }
        } ?: return false
        vdInputClient.sendKeyClick(target.second, KeyEvent.KEYCODE_BACK)
        appContext?.let { ensureTaskMonitor(it) }
        return true
    }

    /**
     * True when [displayId] belongs to a currently visible main VD slot whose active package was
     * adopted from display 0 and has no pending launch.
     */
    private fun isVisibleAdoptedDisplay(displayId: Int): Boolean {
        if (displayId <= 0) return false
        val visibleSlots = _uiState.value.visibleVirtualDisplaySlots()
        if (visibleSlots.isEmpty()) return false
        return synchronized(lock) {
            visibleSlots.any { slot ->
                val holder = slots.getValue(slot)
                holder.displayId == displayId &&
                    holder.pendingLaunch == null &&
                    holder.currentPackage?.let { holder.packages[it]?.adoptedFromDefaultDisplay } == true
            }
        }
    }

    /**
     * Runs an immediate burst of task checks (250 ms, +350 ms, +500 ms) after Back so a VD whose
     * app has just closed is hidden/collapsed quickly instead of waiting for the regular poll.
     */
    private fun schedulePostBackReconcile(appCtx: Context) {
        scheduleReconcileBurst(appCtx, VD_POST_BACK_RECONCILE_DELAYS_MS, source = "post_back")
    }

    private fun scheduleReconcileBurst(
        appCtx: Context,
        delaysMs: List<Long>,
        source: String,
    ) {
        if (!isVirtualDisplayModeEffective(appCtx)) return
        postBackReconcileJob?.cancel()
        postBackReconcileJob = scope.launch {
            for (delayMs in delaysMs) {
                delay(delayMs)
                if (!_uiState.value.hasAnyVisible) break
                reconcileClosedDisplays(appCtx, source = source)
            }
        }
        ensureTaskMonitor(appCtx)
    }

    private fun ensureTaskMonitor(appCtx: Context) {
        if (!isVirtualDisplayModeEffective(appCtx) || taskMonitorJob?.isActive == true) return
        taskMonitorJob = scope.launch {
            delay(resolveTaskMonitorPollIntervalMs(_uiState.value.hasAnyVisible))
            while (isActive && isVirtualDisplayModeEffective(appCtx) && packagesOnVirtualDisplays.isNotEmpty()) {
                reconcileClosedDisplays(appCtx, source = "poll")
                delay(resolveTaskMonitorPollIntervalMs(_uiState.value.hasAnyVisible))
            }
        }
    }

    private suspend fun reconcileClosedDisplays(appCtx: Context, source: String) {
        reconcileMutex.withLock {
            reconcileClosedDisplaysLocked(appCtx, source)
        }
    }

    private fun reconcileClosedDisplaysLocked(appCtx: Context, source: String) {
        val tasks = runCatching {
            RootSvcWmBridge.listTasks(appCtx)
        }.recoverCatching { firstErr ->
            Log.w(TAG, "VD task reconciliation list failed (${firstErr.message}), checking dclwm")
            ensureDclwmReady(appCtx)
            RootSvcWmBridge.listTasks(appCtx)
        }.onFailure { err ->
            Log.w(TAG, "VD task reconciliation failed: ${err.message}")
        }.getOrNull() ?: return
        // An empty list means the backend could not read stacks; never treat it as "all closed".
        if (tasks.isEmpty()) return

        val now = SystemClock.elapsedRealtime()
        val state = _uiState.value
        val canCheckVisible = state.hasAnyVisible &&
            !state.splitPickerVisible &&
            !_visibleSplitResizeInProgress.value &&
            !LauncherAvmRepository.isAvmActive.value
        val visibleSlots = if (canCheckVisible) state.visibleVirtualDisplaySlots() else emptySet()
        val pausedDisplayIds = if (canCheckVisible) LauncherVdPauseController.pausedDisplayIds() else emptySet()
        val packagesToRemove = mutableListOf<Pair<VirtualDisplaySlot, String>>()
        val emptyVisibleSlots = linkedMapOf<VirtualDisplaySlot, VisibleSlotTaskStatus>()
        synchronized(lock) {
            slots.values.forEach { holder ->
                if (holder.displayId <= 0 || holder.packages.isEmpty()) {
                    holder.visibleEmptyPolls = 0
                    return@forEach
                }
                val pendingPkg = holder.pendingLaunch?.packageName

                if (holder.slot in visibleSlots &&
                    holder.pendingLaunch == null &&
                    holder.displayId !in pausedDisplayIds
                ) {
                    val status = classifySlotTasksOnDisplay(holder.displayId, holder.packages.keys, tasks)
                    val currentState = holder.currentPackage?.let { holder.packages[it] }
                    when (status) {
                        VisibleSlotTaskStatus.HAS_VISIBLE_TASK -> {
                            holder.visibleEmptyPolls = 0
                            currentState?.visibleTaskObserved = true
                        }
                        VisibleSlotTaskStatus.BACKGROUND_TASK_ONLY,
                        VisibleSlotTaskStatus.NO_TASKS_ANYWHERE,
                        -> {
                            val unobservedGraceMs = currentState?.let {
                                resolveVisibleEmptyUnobservedGraceMs(it.adoptedFromDefaultDisplay)
                            } ?: VD_VISIBLE_EMPTY_UNOBSERVED_GRACE_MS
                            val armed = currentState != null &&
                                currentState.launchFinishedAtMs > 0L &&
                                (currentState.visibleTaskObserved ||
                                    now - currentState.launchFinishedAtMs >= unobservedGraceMs)
                            if (armed) {
                                holder.visibleEmptyPolls++
                                if (holder.visibleEmptyPolls >= VD_VISIBLE_EMPTY_CONFIRM_POLLS) {
                                    emptyVisibleSlots[holder.slot] = status
                                }
                            } else {
                                holder.visibleEmptyPolls = 0
                            }
                        }
                        VisibleSlotTaskStatus.SKIP -> holder.visibleEmptyPolls = 0
                    }
                } else {
                    holder.visibleEmptyPolls = 0
                }

                holder.packages.values.forEach pkgLoop@{ pkgState ->
                    if (pkgState.packageName == pendingPkg || pkgState.launchFinishedAtMs <= 0L) {
                        return@pkgLoop
                    }
                    val packageTasks = tasks.filter { it.packageName == pkgState.packageName }
                    if (packageTasks.any { it.displayId == holder.displayId }) {
                        pkgState.taskObserved = true
                        pkgState.missingTaskPolls = 0
                        pkgState.firstMissingAtMs = 0L
                        return@pkgLoop
                    }
                    if (packageTasks.isNotEmpty()) {
                        pkgState.missingTaskPolls = 0
                        pkgState.firstMissingAtMs = 0L
                        return@pkgLoop
                    }
                    val graceMs = if (pkgState.taskObserved) 3_000L else 15_000L
                    if (now - pkgState.launchFinishedAtMs < graceMs) {
                        pkgState.missingTaskPolls = 0
                        pkgState.firstMissingAtMs = 0L
                        return@pkgLoop
                    }
                    if (pkgState.firstMissingAtMs <= 0L) {
                        pkgState.firstMissingAtMs = now
                    }
                    pkgState.missingTaskPolls++
                    if (pkgState.missingTaskPolls >= 3 && now - pkgState.firstMissingAtMs >= 1_200L) {
                        packagesToRemove += holder.slot to pkgState.packageName
                    }
                }
            }
        }
        packagesToRemove.forEach { (slot, pkg) ->
            removePackageFromSlot(slot, pkg, reason = "no_tasks_for_package")
            val closedProgramWindow = synchronized(lock) {
                _programWindowSessions.value.values.firstOrNull {
                    it.slot == slot && it.packageName == pkg
                }
            }
            if (closedProgramWindow != null && !closedProgramWindow.suspended) {
                // The app finished on the currently visible page: show the logo placeholder
                // again. A suspended session is intentionally kept so page return can relaunch it.
                closeProgramWindow(closedProgramWindow.windowId)
            }
        }
        if (emptyVisibleSlots.isNotEmpty()) {
            val expectedRevision = state.revision
            val emptySlots = emptyVisibleSlots.keys.toSet()
            Log.w(TAG, "reconcile[$source] empty visible VD slots=$emptyVisibleSlots mode=${state.mode}")
            DclLogRecorder.log(
                "VD",
                "reconcile[$source] empty visible VD slots=$emptyVisibleSlots mode=${state.mode} revision=$expectedRevision",
            )
            mainHandler.post { hideEmptyVisibleSlots(expectedRevision, emptySlots) }
        } else if (source == "poll" &&
            !LauncherSafeMode.isActive &&
            !LauncherAvmRepository.isAvmActive.value &&
            !LauncherScreenOffActivity.isShowing() &&
            stateBeforeSettings == null &&
            stateBeforeAvm == null &&
            !LauncherWindowState.hiddenForExternalApp
        ) {
            val ownPackage = appCtx.packageName
            val awakePkg = hiddenDisplayPackagesSnapshot().firstOrNull { (pkg, hidden) ->
                !LauncherVdPauseController.isPausedForReason(hidden.displayId, VdPauseReason.AVM) &&
                    !LauncherVdPauseController.isPausedForReason(hidden.displayId, VdPauseReason.SCREEN_OFF) &&
                    isHiddenVirtualDisplayTaskAwake(
                        tasks = tasks,
                        packageName = pkg,
                        hiddenDisplayId = hidden.displayId,
                        ownPackage = ownPackage,
                        nowMs = now,
                        hiddenAtMs = hidden.hiddenAtMs,
                    )
            }?.first
            if (awakePkg != null) {
                LauncherExternalFullscreenAdoption.onWindowStateChanged(appCtx, awakePkg)
            }
        }
    }

    private fun hideEmptyVisibleSlots(expectedRevision: Long, emptySlots: Set<VirtualDisplaySlot>) {
        val current = _uiState.value
        if (current.revision != expectedRevision || !current.hasAnyVisible || current.splitPickerVisible) {
            return
        }
        if (current.mode == VirtualDisplayLayoutMode.FREE_WINDOW) {
            val visibleEmpty = emptySlots.intersect(current.visibleVirtualDisplaySlots())
            if (visibleEmpty.isEmpty()) return
            val next = virtualDisplayStateAfterFreeWindowSlotsEmptied(
                state = current,
                emptySlots = visibleEmpty,
                revision = seqGen.incrementAndGet(),
            )
            if (!next.hasAnyVisible) {
                hideAfterVisibleSlotsEmptied()
                return
            }
            _uiState.value = next
            if (lastTouchedSlot in visibleEmpty) {
                lastTouchedSlot = next.primarySlot
                lastFocusedDisplayId = -1
            }
            if (current.primaryPackage != next.primaryPackage && next.primaryPackage != null) {
                LauncherActiveAppTracker.onAppLaunched(
                    packageName = next.primaryPackage,
                    topActivityClass = null,
                    isFullscreen = false,
                    launchMode = next.mode.toLauncherAppLaunchMode(),
                )
            }
            appContext?.let { DclUiStateNotifier.notifyUiStateChanged(it, immediate = true) }
            hideInactiveSurfaces(next.visibleVirtualDisplaySlots(), pauseDisplays = false)
            LauncherVirtualDisplayFocusController.syncHostWindowFocus(
                appContext,
                reason = "vd_empty_free_slot",
            )
            return
        }
        if (current.mode == VirtualDisplayLayoutMode.SPLIT) {
            val primaryEmpty = current.primarySlot in emptySlots
            val secondaryEmpty = current.secondarySlot in emptySlots
            when {
                primaryEmpty && secondaryEmpty -> hideAfterVisibleSlotsEmptied()
                primaryEmpty -> collapseVisibleSplit(current, keepPrimary = false)
                secondaryEmpty -> collapseVisibleSplit(current, keepPrimary = true)
            }
        } else if (current.primarySlot in emptySlots) {
            hideAfterVisibleSlotsEmptied()
        }
    }

    private fun hideAfterVisibleSlotsEmptied() {
        hideAll(source = "vd_empty_after_back", pauseDisplays = false)
        LauncherActiveAppTracker.onHomePressed()
    }

    private fun resolvePackageGroup(context: Context, packageName: String): VirtualDisplayGroup {
        val hints = packageGroupHintsCache.getOrPut(packageName) {
            val pm = context.packageManager
            val appCategory = runCatching {
                pm.getApplicationInfo(packageName, 0).category
            }.getOrDefault(ApplicationInfo.CATEGORY_UNDEFINED)
            PackageGroupHints(
                appCategory = appCategory,
                hasMapsIntent = resolveMapsIntentActivityForPackage(pm, packageName),
            )
        }
        return resolveVirtualDisplayGroup(
            packageName = packageName,
            appCategory = hints.appCategory,
            hasMapsCategoryIntent = hints.hasMapsIntent,
        )
    }

    private fun resolveMapsIntentActivityForPackage(
        pm: PackageManager,
        packageName: String,
    ): Boolean = runCatching {
        val intent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_APP_MAPS)
            setPackage(packageName)
        }
        pm.queryIntentActivities(intent, 0).isNotEmpty()
    }.getOrDefault(false)

    private fun dispatchSplitWhenReady(appCtx: Context) {
        val request = synchronized(lock) {
            val state = _uiState.value
            if (state.mode != VirtualDisplayLayoutMode.SPLIT) return
            val primary = slots.getValue(state.primarySlot)
            val secondary = slots.getValue(state.secondarySlot)
            val left = primary.pendingLaunch ?: return
            val right = secondary.pendingLaunch ?: return
            if (!primary.attachedToAgent || !secondary.attachedToAgent ||
                primary.currentSurface == null || secondary.currentSurface == null ||
                primary.displayId <= 0 || secondary.displayId <= 0
            ) {
                return
            }
            if (primary.activeLaunchJob != null && primary.activeLaunchJob === secondary.activeLaunchJob) {
                return
            }
            SplitLaunchRequest(
                state.primarySlot,
                state.secondarySlot,
                primary.displayId,
                secondary.displayId,
                left,
                right,
            )
        }

        val job = scope.launch(start = CoroutineStart.LAZY) {
            fun isSplitCurrent(): Boolean = synchronized(lock) {
                val primary = slots.getValue(request.leftSlot)
                val secondary = slots.getValue(request.rightSlot)
                primary.pendingLaunch?.token == request.left.token &&
                    secondary.pendingLaunch?.token == request.right.token
            }
            if (!isSplitCurrent()) return@launch
            LauncherVdPauseController.resumeDisplay(
                displayId = request.leftDisplayId,
                reason = null,
                source = "dispatch_split_left:${request.left.packageName}",
            )
            LauncherVdPauseController.resumeDisplay(
                displayId = request.rightDisplayId,
                reason = null,
                source = "dispatch_split_right:${request.right.packageName}",
            )
            var ensureSucceeded = false
            var failureError: Throwable? = null
            var cancelledBeforeLaunch = false
            val initialResult = runCatching {
                ensureDclwmReady(appCtx)
                ensureSucceeded = true
                if (!isSplitCurrent()) {
                    cancelledBeforeLaunch = true
                    return@runCatching null
                }
                ensureSlotDensityDpiBeforeLaunch(appCtx, request.leftSlot, request.left.packageName)
                ensureSlotDensityDpiBeforeLaunch(appCtx, request.rightSlot, request.right.packageName)
                RootSvcVdBridge.launchSplitOnDisplays(
                    appCtx,
                    request.leftDisplayId,
                    request.left.packageName,
                    request.left.componentName,
                    request.rightDisplayId,
                    request.right.packageName,
                    request.right.componentName,
                )
            }
            if (cancelledBeforeLaunch) {
                Log.i(
                    TAG,
                    "launchSplitOnDisplays skipped stale left=${request.left.packageName} right=${request.right.packageName}",
                )
                return@launch
            }
            val result = if (initialResult.isSuccess || !ensureSucceeded || !isSplitCurrent()) {
                initialResult
            } else {
                val firstErr = initialResult.exceptionOrNull()
                Log.w(
                    TAG,
                    "launchSplitOnDisplays initial failed left=${request.left.packageName} " +
                        "right=${request.right.packageName}: ${firstErr?.message}, retrying after ensureDclwmReady",
                )
                runCatching {
                    ensureDclwmReady(appCtx, respectCooldown = false)
                    if (!isSplitCurrent()) {
                        cancelledBeforeLaunch = true
                        return@runCatching null
                    }
                    ensureSlotDensityDpiBeforeLaunch(appCtx, request.leftSlot, request.left.packageName)
                    ensureSlotDensityDpiBeforeLaunch(appCtx, request.rightSlot, request.right.packageName)
                    RootSvcVdBridge.launchSplitOnDisplays(
                        appCtx,
                        request.leftDisplayId,
                        request.left.packageName,
                        request.left.componentName,
                        request.rightDisplayId,
                        request.right.packageName,
                        request.right.componentName,
                    )
                }
            }.onFailure { err ->
                failureError = err
                Log.e(
                    TAG,
                    "launchSplitOnDisplays FAILED left=${request.left.packageName} " +
                        "right=${request.right.packageName}: ${err.message}",
                    err,
                )
                DclLogRecorder.log(
                    "VD",
                    "ERROR launchSplitOnDisplays FAILED left=${request.left.packageName} " +
                        "right=${request.right.packageName}: ${err.message}",
                )
            }.getOrNull()
            if (cancelledBeforeLaunch) {
                Log.i(
                    TAG,
                    "launchSplitOnDisplays skipped stale before retry left=${request.left.packageName} right=${request.right.packageName}",
                )
                return@launch
            }

            var triggerFallback = false
            var anyCurrent = false
            synchronized(lock) {
                val now = SystemClock.elapsedRealtime()
                val primary = slots.getValue(request.leftSlot)
                val secondary = slots.getValue(request.rightSlot)
                val leftCurrent = primary.pendingLaunch?.token == request.left.token
                val rightCurrent = secondary.pendingLaunch?.token == request.right.token
                anyCurrent = leftCurrent || rightCurrent
                if (result != null && pendingFallbackLaunch?.token == request.right.token) {
                    pendingFallbackLaunch = null
                }
                if (result == null &&
                    (anyCurrent || pendingFallbackLaunch?.token == request.right.token)
                ) {
                    triggerFallback = true
                }
                if (leftCurrent) {
                    primary.pendingLaunch = null
                    val leftState = primary.packages[request.left.packageName]
                    if (result != null) {
                        leftState?.launchFinishedAtMs = now
                        leftState?.missingTaskPolls = 0
                        leftState?.firstMissingAtMs = 0L
                        leftState?.visibleTaskObserved = false
                    }
                }
                if (rightCurrent) {
                    secondary.pendingLaunch = null
                    val rightState = secondary.packages[request.right.packageName]
                    if (result != null) {
                        rightState?.launchFinishedAtMs = now
                        rightState?.missingTaskPolls = 0
                        rightState?.firstMissingAtMs = 0L
                        rightState?.visibleTaskObserved = false
                    }
                }
            }
            if (result != null) {
                dirtyFocusCacheDisplays.add(request.leftDisplayId)
                dirtyFocusCacheDisplays.add(request.rightDisplayId)
                val stateNow = _uiState.value
                val stillShowingSplit = anyCurrent &&
                    stateNow.mode == VirtualDisplayLayoutMode.SPLIT &&
                    stateNow.primarySlot == request.leftSlot &&
                    stateNow.secondarySlot == request.rightSlot
                if (stillShowingSplit) {
                    lastFocusedDisplayId = -1
                    if (LauncherAppConfigStore.experimentalVirtualDisplayUnfocusIme(appCtx)) {
                        requestDisplayFocus(
                            displayId = request.leftDisplayId,
                            slot = request.leftSlot,
                            reason = "split_launch_complete",
                        )
                    }
                }
                Log.w(
                    TAG,
                    "launchSplitOnDisplays $result left=${request.left.packageName} " +
                        "right=${request.right.packageName} current=$anyCurrent",
                )
                DclLogRecorder.log(
                    "VD",
                    "launchSplitOnDisplays $result left=${request.left.packageName} " +
                        "right=${request.right.packageName}",
                )
            } else if (triggerFallback) {
                triggerFreeformFallback(
                    appCtx = appCtx,
                    reason = "launch_split_failed:${failureError?.message ?: "dclwm"}",
                )
            }
        }
        val shouldStart = synchronized(lock) {
            val primary = slots.getValue(request.leftSlot)
            val secondary = slots.getValue(request.rightSlot)
            if (primary.pendingLaunch?.token == request.left.token &&
                secondary.pendingLaunch?.token == request.right.token
            ) {
                primary.activeLaunchJob = job
                secondary.activeLaunchJob = job
                true
            } else {
                false
            }
        }
        if (shouldStart) {
            job.start()
        } else {
            job.cancel()
        }
    }

    private fun launchPendingIntentOnDisplay(
        appCtx: Context,
        displayId: Int,
        launch: PendingLaunch,
    ) {
        RootSvcVdBridge.launchOnDisplay(appCtx, displayId, launch.packageName, launch.componentName)
        val viewUri = launch.viewUri ?: return
        val intent = buildDestinationViewIntent(launch.packageName, viewUri)
        val options = ActivityOptions.makeBasic()
            .setLaunchDisplayId(displayId)
            .toBundle()
        appCtx.startActivity(intent, options)
    }

    private fun dispatchLaunchOnDisplay(
        appCtx: Context,
        slot: VirtualDisplaySlot,
        displayId: Int,
        launch: PendingLaunch,
    ) {
        LauncherVdPauseController.resumeDisplay(
            displayId = displayId,
            reason = null,
            source = "dispatch_single:${launch.packageName}",
        )
        val job = scope.launch {
            fun isLaunchCurrent(): Boolean = synchronized(lock) {
                slots.getValue(slot).pendingLaunch?.token == launch.token
            }
            if (!isLaunchCurrent()) return@launch
            var ensureSucceeded = false
            var failureError: Throwable? = null
            var cancelledBeforeLaunch = false
            val initialOk = runCatching {
                ensureDclwmReady(appCtx)
                ensureSucceeded = true
                if (!isLaunchCurrent()) {
                    cancelledBeforeLaunch = true
                    return@runCatching false
                }
                ensureSlotDensityDpiBeforeLaunch(appCtx, slot, launch.packageName)
                launchPendingIntentOnDisplay(appCtx, displayId, launch)
                true
            }
            if (cancelledBeforeLaunch) {
                Log.i(TAG, "launchOnDisplay skipped stale slot=$slot displayId=$displayId pkg=${launch.packageName}")
                return@launch
            }
            val ok = if (initialOk.isSuccess || !ensureSucceeded || !isLaunchCurrent()) {
                initialOk
            } else {
                val firstErr = initialOk.exceptionOrNull()
                Log.w(
                    TAG,
                    "launchOnDisplay initial failed slot=$slot displayId=$displayId pkg=${launch.packageName}: ${firstErr?.message}, retrying after ensureDclwmReady",
                )
                runCatching {
                    ensureDclwmReady(appCtx, respectCooldown = false)
                    if (!isLaunchCurrent()) {
                        cancelledBeforeLaunch = true
                        return@runCatching false
                    }
                    ensureSlotDensityDpiBeforeLaunch(appCtx, slot, launch.packageName)
                    launchPendingIntentOnDisplay(appCtx, displayId, launch)
                    true
                }
            }.onFailure { err ->
                failureError = err
                Log.e(
                    TAG,
                    "launchOnDisplay FAILED slot=$slot displayId=$displayId pkg=${launch.packageName}: ${err.message}",
                    err,
                )
                DclLogRecorder.log(
                    "VD",
                    "ERROR launchOnDisplay FAILED slot=$slot displayId=$displayId pkg=${launch.packageName}: ${err.message}",
                )
            }.getOrDefault(false)
            if (cancelledBeforeLaunch) {
                Log.i(TAG, "launchOnDisplay skipped stale before retry slot=$slot displayId=$displayId pkg=${launch.packageName}")
                return@launch
            }

            var triggerFallback = false
            var isCurrent = false
            synchronized(lock) {
                val holder = slots.getValue(slot)
                isCurrent = holder.pendingLaunch?.token == launch.token
                if (ok && pendingFallbackLaunch?.token == launch.token) {
                    pendingFallbackLaunch = null
                }
                if (!ok && (isCurrent || pendingFallbackLaunch?.token == launch.token)) {
                    triggerFallback = true
                }
                if (isCurrent) {
                    holder.pendingLaunch = null
                    val pkgState = holder.packages[launch.packageName]
                    if (ok) {
                        pkgState?.launchFinishedAtMs = SystemClock.elapsedRealtime()
                        pkgState?.missingTaskPolls = 0
                        pkgState?.firstMissingAtMs = 0L
                        pkgState?.visibleTaskObserved = false
                    }
                }
            }
            if (ok) {
                dirtyFocusCacheDisplays.add(displayId)
                val stateNow = _uiState.value
                val stillShowingSlot = isCurrent &&
                    stateNow.hasAnyVisible &&
                    stateNow.mode != VirtualDisplayLayoutMode.SPLIT &&
                    stateNow.primarySlot == slot
                if (stillShowingSlot) {
                    lastFocusedDisplayId = -1
                    if (LauncherAppConfigStore.experimentalVirtualDisplayUnfocusIme(appCtx)) {
                        requestDisplayFocus(
                            displayId = displayId,
                            slot = slot,
                            reason = "single_launch_complete",
                        )
                    }
                }
                Log.d(TAG, "launchOnDisplay OK slot=$slot displayId=$displayId pkg=${launch.packageName} current=$isCurrent")
                DclLogRecorder.log("VD", "launchOnDisplay OK slot=$slot displayId=$displayId pkg=${launch.packageName}")
                val isProgramWindow = synchronized(lock) {
                    _programWindowSessions.value.values.any {
                        it.slot == slot && it.packageName == launch.packageName
                    }
                }
                if (isProgramWindow) {
                    ensureProgramWindowTaskBounds(
                        appCtx = appCtx,
                        slot = slot,
                        displayId = displayId,
                        packageName = launch.packageName,
                    )
                }
            } else if (triggerFallback) {
                triggerFreeformFallback(
                    appCtx = appCtx,
                    reason = "launch_single_failed:${launch.packageName}:${failureError?.message ?: "dclwm"}",
                )
            }
        }
        synchronized(lock) {
            val holder = slots.getValue(slot)
            holder.activeLaunchJob?.cancel()
            holder.activeLaunchJob = job
        }
    }

    private fun triggerFreeformFallback(
        appCtx: Context,
        reason: String,
    ) {
        val prevUiState = _uiState.value
        val surfacesToRelease = mutableListOf<Surface>()
        val callbacksToRun = mutableListOf<() -> Unit>()
        val fallbackAction: PendingFallbackLaunch?
        synchronized(lock) {
            fallbackAction = pendingFallbackLaunch ?: when {
                prevUiState.mode == VirtualDisplayLayoutMode.SPLIT &&
                    !prevUiState.primaryPackage.isNullOrBlank() &&
                    !prevUiState.secondaryPackage.isNullOrBlank() ->
                    PendingFallbackLaunch.Split(
                        token = 0L,
                        leftPackage = prevUiState.primaryPackage,
                        leftComponent = null,
                        rightPackage = prevUiState.secondaryPackage,
                        rightComponent = null,
                        leftRatio = prevUiState.splitLeftRatio,
                    )
                prevUiState.hasAnyVisible && !prevUiState.primaryPackage.isNullOrBlank() ->
                    PendingFallbackLaunch.Single(
                        token = 0L,
                        packageName = prevUiState.primaryPackage,
                        componentName = null,
                        fullWidth = prevUiState.mode == VirtualDisplayLayoutMode.FULL_WIDTH,
                    )
                else -> null
            }
            pendingFallbackLaunch = null
            freeformFallbackActive = true
            _freeformFallbackActiveFlow.value = true
            slots.values.forEach { holder ->
                holder.pendingLaunch = null
                holder.activeLaunchJob?.cancel()
                holder.activeLaunchJob = null
                holder.surfaceSeq++
                holder.currentSurface?.let { surfacesToRelease += it }
                holder.currentSurface = null
                holder.attachedToAgent = false
                holder.agentHasSurface = false
                drainPendingDetachLocked(holder, surfacesToRelease, callbacksToRun)
                holder.displayId = -1
                holder.width = 0
                holder.height = 0
                holder.densityDpi = 0
                holder.appliedDensityDpi = 0
                holder.packages.clear()
                holder.currentPackage = null
            }
            groupLastAllocatedSlot.clear()
            clearProgramWindowSessionsLocked()
        }
        LauncherVdPauseController.clearAll(source = "freeform_fallback:$reason")

        stateBeforeAvm = null
        stateBeforeSettings = null
        interactiveSplitOriginalState = null
        _visibleSplitResizeInProgress.value = false
        lastFocusedDisplayId = -1
        taskMonitorJob?.cancel()
        taskMonitorJob = null
        postBackReconcileJob?.cancel()
        postBackReconcileJob = null
        packagesOnVirtualDisplays.clear()
        vdInputClient.close()

        _uiState.value = VirtualDisplayUiState(
            mode = VirtualDisplayLayoutMode.HIDDEN,
            revision = seqGen.incrementAndGet(),
        )
        DclUiStateNotifier.notifyUiStateChanged(appCtx, immediate = true)
        LauncherVirtualDisplayFocusController.syncHostWindowFocus(
            appCtx,
            reason = "freeform_fallback:$reason",
        )
        vdExecutor.execute {
            activeVdBinder()?.let { binder -> transactReleaseAll(binder) }
            surfacesToRelease.forEach { surf -> runCatching { surf.release() } }
            callbacksToRun.forEach { cb -> runCatching { cb() } }
        }

        Log.w(TAG, "triggerFreeformFallback reason=$reason action=$fallbackAction")
        DclLogRecorder.log("VD", "triggerFreeformFallback reason=$reason action=$fallbackAction")
        LauncherNavLogger.logNavError(
            action = "VD_FALLBACK_FREEFORM",
            source = "LauncherVirtualDisplayManager",
            reason = "Falling back to freeform: $reason action=$fallbackAction",
        )
        startDclwmStorageWatcher(appCtx)

        mainHandler.post {
            LauncherVirtualDisplaySplitHandleOverlay.hide()
            LauncherVirtualDisplayFreeWindowHandleOverlay.hide()
            LauncherVirtualDisplayProgramWindowCloseOverlay.hideAll()
            showRootUnavailableWarning(appCtx, fromLaunch = fallbackAction != null)
            val launchContext: Context = LauncherHomeActivityHolder.instance
                ?.takeUnless { it.isFinishing || it.isDestroyed }
                ?: appCtx
            when (fallbackAction) {
                is PendingFallbackLaunch.Single -> {
                    if (fallbackAction.viewUri != null) {
                        launchDestinationShortcut(launchContext, fallbackAction.viewUri)
                    } else {
                        launchSingleAppInClassicFreeform(
                            context = launchContext,
                            packageName = fallbackAction.packageName,
                            componentName = fallbackAction.componentName,
                            fullWidth = fallbackAction.fullWidth,
                        )
                    }
                }
                is PendingFallbackLaunch.Split -> {
                    val leftApp = LaunchableAppEntry(
                        packageName = fallbackAction.leftPackage,
                        label = fallbackAction.leftPackage,
                        icon = null,
                        activityName = fallbackAction.leftComponent
                            ?.let { ComponentName.unflattenFromString(it)?.className },
                    )
                    val rightApp = LaunchableAppEntry(
                        packageName = fallbackAction.rightPackage,
                        label = fallbackAction.rightPackage,
                        icon = null,
                        activityName = fallbackAction.rightComponent
                            ?.let { ComponentName.unflattenFromString(it)?.className },
                    )
                    launchSplitApps(
                        context = launchContext,
                        left = leftApp,
                        right = rightApp,
                        leftRatio = fallbackAction.leftRatio,
                        recordHistory = false,
                    )
                }
                null -> Unit
            }
        }
    }

    private fun ensureDclwmReady(
        appCtx: Context,
        respectCooldown: Boolean = true,
    ): Boolean = ensureDclwmStartedWithCooldown(
        context = appCtx,
        respectCooldown = respectCooldown,
    )

    private fun activeVdBinder(): IBinder? =
        vdBinder?.takeIf { it.isBinderAlive && vdBinderVersion == Protocol.VERSION }

    private fun ensureVdAgentReady(appCtx: Context): IBinder {
        activeVdBinder()?.let { existing ->
            if (pingVdBinder(existing)) {
                return existing
            }
        }
        fun ensureAgent(useRootSvc: Boolean) {
            if (useRootSvc) {
                val binder = RootSvcDclwmBridge.acquireVdAgent(appCtx)
                onVdBinderRegistered(binder, Protocol.VERSION)
            } else {
                DclwmClient().registerVdAgent()
            }
        }

        var useRootSvc = ensureDclwmReady(appCtx)
        runCatching {
            ensureAgent(useRootSvc)
        }.recoverCatching {
            useRootSvc = ensureDclwmReady(appCtx, respectCooldown = false)
            ensureAgent(useRootSvc)
        }.getOrThrow()

        val deadline = System.currentTimeMillis() + 1000L
        synchronized(vdBinderLock) {
            while (activeVdBinder() == null) {
                val rem = deadline - System.currentTimeMillis()
                if (rem <= 0L) break
                runCatching { vdBinderLock.wait(rem) }
            }
        }
        val binder = activeVdBinder()
            ?: throw IllegalStateException("VdAgent binder not registered")
        if (!pingVdBinder(binder)) {
            throw IllegalStateException("VdAgent binder ping failed")
        }
        return binder
    }

    private fun pingVdBinder(binder: IBinder): Boolean {
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        return try {
            data.writeInterfaceToken(Protocol.VD_BINDER_DESCRIPTOR)
            if (!binder.transact(Protocol.VD_TX_PING, data, reply, 0)) {
                false
            } else {
                reply.readException()
                reply.readInt() == Protocol.VERSION
            }
        } catch (err: Exception) {
            Log.w(TAG, "pingVdBinder failed: ${err.message}")
            false
        } finally {
            reply.recycle()
            data.recycle()
        }
    }

    private fun transactAttachSurface(
        binder: IBinder,
        slotIndex: Int,
        clientToken: IBinder,
        surface: Surface,
        width: Int,
        height: Int,
        densityDpi: Int,
    ): Int {
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        return try {
            data.writeInterfaceToken(Protocol.VD_BINDER_DESCRIPTOR)
            data.writeInt(slotIndex)
            data.writeStrongBinder(clientToken)
            data.writeInt(1)
            surface.writeToParcel(data, 0)
            data.writeInt(width)
            data.writeInt(height)
            data.writeInt(densityDpi)
            if (!binder.transact(Protocol.VD_TX_ATTACH_SURFACE, data, reply, 0)) {
                -1
            } else {
                reply.readException()
                reply.readInt()
            }
        } catch (err: Exception) {
            Log.e(TAG, "transactAttachSurface failed slot=$slotIndex: ${err.message}", err)
            -1
        } finally {
            reply.recycle()
            data.recycle()
        }
    }

    private fun transactSetSurfaceNull(binder: IBinder, slotIndex: Int) {
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        try {
            data.writeInterfaceToken(Protocol.VD_BINDER_DESCRIPTOR)
            data.writeInt(slotIndex)
            if (binder.transact(Protocol.VD_TX_SET_SURFACE_NULL, data, reply, 0)) {
                reply.readException()
            }
        } catch (err: Exception) {
            Log.w(TAG, "transactSetSurfaceNull failed slot=$slotIndex: ${err.message}")
        } finally {
            reply.recycle()
            data.recycle()
        }
    }

    private fun ensureSlotDensityDpiBeforeLaunch(
        appCtx: Context,
        slot: VirtualDisplaySlot,
        packageName: String,
    ) {
        val targetDpi = resolveDensityDpiForSlot(appCtx, slot, packageName)
        val width: Int
        val height: Int
        val mySeq: Long
        val needsResize: Boolean
        synchronized(lock) {
            val holder = slots.getValue(slot)
            if (holder.currentPackage != packageName) return
            width = holder.width
            height = holder.height
            mySeq = holder.surfaceSeq
            needsResize = holder.attachedToAgent &&
                holder.displayId > 0 &&
                width > 0 &&
                height > 0 &&
                holder.appliedDensityDpi != targetDpi
        }
        if (!needsResize) return
        val binder = runCatching { ensureVdAgentReady(appCtx) }.getOrNull() ?: return
        val stillCurrent = synchronized(lock) {
            val holder = slots.getValue(slot)
            holder.surfaceSeq == mySeq &&
                holder.attachedToAgent &&
                holder.currentPackage == packageName
        }
        if (!stillCurrent) return
        if (transactResize(binder, slot.ordinal, width, height, targetDpi)) {
            synchronized(lock) {
                val holder = slots.getValue(slot)
                if (holder.surfaceSeq == mySeq) {
                    holder.densityDpi = targetDpi
                    holder.appliedDensityDpi = targetDpi
                }
            }
            Log.w(TAG, "syncDensityBeforeLaunch slot=$slot pkg=$packageName -> ${width}x${height}@$targetDpi")
        }
    }

    private fun transactResize(
        binder: IBinder,
        slotIndex: Int,
        width: Int,
        height: Int,
        densityDpi: Int,
    ): Boolean {
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        return try {
            data.writeInterfaceToken(Protocol.VD_BINDER_DESCRIPTOR)
            data.writeInt(slotIndex)
            data.writeInt(width)
            data.writeInt(height)
            data.writeInt(densityDpi)
            if (binder.transact(Protocol.VD_TX_RESIZE, data, reply, 0)) {
                reply.readException()
                true
            } else {
                false
            }
        } catch (err: Exception) {
            Log.w(TAG, "transactResize failed slot=$slotIndex: ${err.message}")
            false
        } finally {
            reply.recycle()
            data.recycle()
        }
    }

    private fun transactReleaseSlot(binder: IBinder, slotIndex: Int) {
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        try {
            data.writeInterfaceToken(Protocol.VD_BINDER_DESCRIPTOR)
            data.writeInt(slotIndex)
            if (binder.transact(Protocol.VD_TX_RELEASE_SLOT, data, reply, 0)) {
                reply.readException()
            }
        } catch (err: Exception) {
            Log.w(TAG, "transactReleaseSlot failed slot=$slotIndex: ${err.message}")
        } finally {
            reply.recycle()
            data.recycle()
        }
    }

    private fun transactReleaseAll(binder: IBinder) {
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        try {
            data.writeInterfaceToken(Protocol.VD_BINDER_DESCRIPTOR)
            if (binder.transact(Protocol.VD_TX_RELEASE_ALL, data, reply, 0)) {
                reply.readException()
            }
        } catch (err: Exception) {
            Log.w(TAG, "transactReleaseAll failed: ${err.message}")
        } finally {
            reply.recycle()
            data.recycle()
        }
    }

    private fun densityDpiForSlot(context: Context, slot: VirtualDisplaySlot): Int {
        val packageName = synchronized(lock) { slots.getValue(slot).currentPackage }
        return resolveDensityDpiForSlot(context, slot, packageName)
    }

    private fun resolveDensityDpiForSlot(
        context: Context,
        slot: VirtualDisplaySlot,
        packageName: String?,
    ): Int {
        val programWindowId = synchronized(lock) {
            _programWindowSessions.value.values.firstOrNull { it.slot == slot }?.windowId
        }
        return when {
            !programWindowId.isNullOrBlank() && !packageName.isNullOrBlank() ->
                LauncherAppConfigStore.experimentalVirtualDisplayProgramWindowDpi(
                    context,
                    programWindowId,
                    packageName,
                )
            packageName.isNullOrBlank() ->
                LauncherAppConfigStore.experimentalVirtualDisplayDpi(context)
            else ->
                LauncherAppConfigStore.experimentalVirtualDisplayDpi(context, packageName)
        }
    }

    private fun normalizeDimension(px: Int): Int = normalizeVirtualDisplayDimension(px)
}

internal enum class VirtualDisplaySplitCollapse {
    NONE,
    PRIMARY,
    SECONDARY,
}

internal fun resolveVirtualDisplaySplitCollapse(ratio: Float): VirtualDisplaySplitCollapse = when {
    ratio < 0.2f -> VirtualDisplaySplitCollapse.PRIMARY
    ratio > 0.8f -> VirtualDisplaySplitCollapse.SECONDARY
    else -> VirtualDisplaySplitCollapse.NONE
}

internal fun normalizeInteractiveSplitRatio(ratio: Float): Float = ratio.coerceIn(0.2f, 0.95f)

internal fun shouldCommitInteractiveSplit(ratio: Float): Boolean = ratio <= 0.75f

internal enum class VirtualDisplayGroup(
    val slots: List<VirtualDisplaySlot>,
) {
    NAVIGATION(
        listOf(
            VirtualDisplaySlot.PRIMARY,
            VirtualDisplaySlot.SECONDARY,
        ),
    ),
    OTHER(
        listOf(
            VirtualDisplaySlot.APP_2,
            VirtualDisplaySlot.APP_3,
            VirtualDisplaySlot.APP_4,
            VirtualDisplaySlot.APP_5,
        ),
    );

    fun contains(slot: VirtualDisplaySlot): Boolean = slot in slots

    fun otherSlot(slot: VirtualDisplaySlot): VirtualDisplaySlot =
        slots.first { it != slot }

    companion object {
        fun forSlot(slot: VirtualDisplaySlot): VirtualDisplayGroup =
            values().first { it.contains(slot) }
    }
}

internal data class VirtualDisplaySlotAllocation(
    val slot: VirtualDisplaySlot,
    val newlyAllocated: Boolean,
)

internal data class VirtualDisplaySplitAllocation(
    val leftSlot: VirtualDisplaySlot,
    val leftNewlyAllocated: Boolean,
    val rightSlot: VirtualDisplaySlot,
    val rightNewlyAllocated: Boolean,
    val movedPackageFromSlot: VirtualDisplaySlot? = null,
    val movedPackage: String? = null,
)

internal fun resolveVirtualDisplayGroup(
    packageName: String,
    appCategory: Int = ApplicationInfo.CATEGORY_UNDEFINED,
    hasMapsCategoryIntent: Boolean = false,
): VirtualDisplayGroup {
    val normalized = packageName.trim().lowercase()
    if (isYandexNavigationPackage(normalized) ||
        normalized in VIRTUAL_DISPLAY_NAVIGATION_PACKAGES ||
        normalized.startsWith("ru.dublgis.") ||
        normalized.startsWith("com.autonavi.") ||
        appCategory == ApplicationInfo.CATEGORY_MAPS ||
        hasMapsCategoryIntent
    ) {
        return VirtualDisplayGroup.NAVIGATION
    }
    return VirtualDisplayGroup.OTHER
}

internal fun selectVirtualDisplaySlotForGroupSingleLaunch(
    slotPackages: Map<VirtualDisplaySlot, Collection<String>>,
    lastAllocatedSlot: VirtualDisplaySlot?,
    packageName: String,
    group: VirtualDisplayGroup,
    excludedSlots: Set<VirtualDisplaySlot> = emptySet(),
): VirtualDisplaySlotAllocation? {
    group.slots.firstOrNull { slot ->
        slot !in excludedSlots && packageName in (slotPackages[slot] ?: emptyList())
    }?.let { return VirtualDisplaySlotAllocation(slot = it, newlyAllocated = false) }

    slotPackages.entries.firstOrNull { (slot, pkgs) ->
        slot !in excludedSlots && packageName in pkgs
    }?.let { return VirtualDisplaySlotAllocation(slot = it.key, newlyAllocated = false) }

    val availableGroupSlots = group.slots.filter { it !in excludedSlots }
    if (availableGroupSlots.isEmpty()) return null

    availableGroupSlots.firstOrNull { slot ->
        (slotPackages[slot] ?: emptyList()).isEmpty()
    }?.let { return VirtualDisplaySlotAllocation(slot = it, newlyAllocated = true) }

    val nextSlot = if (availableGroupSlots.size == 1) {
        availableGroupSlots.first()
    } else {
        val startIndex = lastAllocatedSlot?.let { group.slots.indexOf(it) } ?: -1
        (1..group.slots.size)
            .map { offset -> group.slots[(startIndex + offset) % group.slots.size] }
            .firstOrNull { it in availableGroupSlots }
            ?: availableGroupSlots.first()
    }
    return VirtualDisplaySlotAllocation(slot = nextSlot, newlyAllocated = true)
}

internal fun selectVirtualDisplaySlotsForGroupSplit(
    slotPackages: Map<VirtualDisplaySlot, Collection<String>>,
    lastAllocatedByGroup: Map<VirtualDisplayGroup, VirtualDisplaySlot>,
    activePackagesBySlot: Map<VirtualDisplaySlot, String?>,
    leftPackage: String,
    rightPackage: String,
    leftGroup: VirtualDisplayGroup,
    rightGroup: VirtualDisplayGroup,
    excludedSlots: Set<VirtualDisplaySlot> = emptySet(),
): VirtualDisplaySplitAllocation? {
    fun findExistingSlot(packageName: String, preferredGroup: VirtualDisplayGroup): VirtualDisplaySlot? {
        preferredGroup.slots.firstOrNull { slot ->
            slot !in excludedSlots && packageName in (slotPackages[slot] ?: emptyList())
        }?.let { return it }
        return slotPackages.entries.firstOrNull { (slot, pkgs) ->
            slot !in excludedSlots && packageName in pkgs
        }?.key
    }

    val existingLeft = findExistingSlot(leftPackage, leftGroup)
    val existingRight = findExistingSlot(rightPackage, rightGroup)

    if (existingLeft != null && existingRight != null) {
        if (existingLeft != existingRight) {
            return VirtualDisplaySplitAllocation(
                leftSlot = existingLeft,
                leftNewlyAllocated = false,
                rightSlot = existingRight,
                rightNewlyAllocated = false,
            )
        }
        val sharedSlot = existingLeft
        val sharedGroup = VirtualDisplayGroup.forSlot(sharedSlot)
        val activeOnShared = activePackagesBySlot[sharedSlot]
        if (activeOnShared == rightPackage && activeOnShared != leftPackage) {
            val neighborGroup = if (leftGroup.contains(sharedSlot)) leftGroup else sharedGroup
            val neighborSlot = selectVirtualDisplaySlotForGroupSingleLaunch(
                slotPackages = slotPackages,
                lastAllocatedSlot = lastAllocatedByGroup[neighborGroup],
                packageName = leftPackage,
                group = neighborGroup,
                excludedSlots = excludedSlots + setOf(sharedSlot),
            )?.slot ?: neighborGroup.otherSlot(sharedSlot)
            return VirtualDisplaySplitAllocation(
                leftSlot = neighborSlot,
                leftNewlyAllocated = true,
                rightSlot = sharedSlot,
                rightNewlyAllocated = false,
                movedPackageFromSlot = sharedSlot,
                movedPackage = leftPackage,
            )
        }
        val neighborGroup = if (rightGroup.contains(sharedSlot)) rightGroup else sharedGroup
        val neighborSlot = selectVirtualDisplaySlotForGroupSingleLaunch(
            slotPackages = slotPackages,
            lastAllocatedSlot = lastAllocatedByGroup[neighborGroup],
                packageName = rightPackage,
                group = neighborGroup,
                excludedSlots = excludedSlots + setOf(sharedSlot),
        )?.slot ?: neighborGroup.otherSlot(sharedSlot)
        return VirtualDisplaySplitAllocation(
            leftSlot = sharedSlot,
            leftNewlyAllocated = false,
            rightSlot = neighborSlot,
            rightNewlyAllocated = true,
            movedPackageFromSlot = sharedSlot,
            movedPackage = rightPackage,
        )
    }

    if (existingLeft != null) {
        val rightAlloc = selectVirtualDisplaySlotForGroupSingleLaunch(
            slotPackages = slotPackages,
            lastAllocatedSlot = lastAllocatedByGroup[rightGroup],
            packageName = rightPackage,
            group = rightGroup,
            excludedSlots = excludedSlots + setOf(existingLeft),
        ) ?: return null
        return VirtualDisplaySplitAllocation(
            leftSlot = existingLeft,
            leftNewlyAllocated = false,
            rightSlot = rightAlloc.slot,
            rightNewlyAllocated = rightAlloc.newlyAllocated,
        )
    }

    if (existingRight != null) {
        val leftAlloc = selectVirtualDisplaySlotForGroupSingleLaunch(
            slotPackages = slotPackages,
            lastAllocatedSlot = lastAllocatedByGroup[leftGroup],
            packageName = leftPackage,
            group = leftGroup,
            excludedSlots = excludedSlots + setOf(existingRight),
        ) ?: return null
        return VirtualDisplaySplitAllocation(
            leftSlot = leftAlloc.slot,
            leftNewlyAllocated = leftAlloc.newlyAllocated,
            rightSlot = existingRight,
            rightNewlyAllocated = false,
        )
    }

    val leftAlloc = selectVirtualDisplaySlotForGroupSingleLaunch(
        slotPackages = slotPackages,
        lastAllocatedSlot = lastAllocatedByGroup[leftGroup],
        packageName = leftPackage,
        group = leftGroup,
        excludedSlots = excludedSlots,
    ) ?: return null
    val rightAlloc = selectVirtualDisplaySlotForGroupSingleLaunch(
        slotPackages = slotPackages,
        lastAllocatedSlot = lastAllocatedByGroup[rightGroup],
        packageName = rightPackage,
        group = rightGroup,
        excludedSlots = excludedSlots + setOf(leftAlloc.slot),
    ) ?: return null
    return VirtualDisplaySplitAllocation(
        leftSlot = leftAlloc.slot,
        leftNewlyAllocated = leftAlloc.newlyAllocated,
        rightSlot = rightAlloc.slot,
        rightNewlyAllocated = rightAlloc.newlyAllocated,
    )
}

/**
 * Page-only part of the program-window visibility reconciliation for a settled [pageIndex]:
 * sessions of other pages get `pageSuspended = true`, sessions of the settled page have it
 * cleared. [ProgramWindowPageSettlePlan.hasResumableSessions] tells the caller that at least
 * one page reason was removed and the task should be validated before it is shown again.
 * `coveredByMainApp` is deliberately left untouched here; [reconcileProgramWindowVisibility]
 * combines both reasons.
 */
internal data class ProgramWindowPageSettlePlan(
    val sessions: Map<String, VirtualDisplayProgramWindowSession>,
    val newlySuspendedSessions: List<VirtualDisplayProgramWindowSession>,
    val hasResumableSessions: Boolean,
)

internal fun resolveProgramWindowPageSettle(
    sessions: Map<String, VirtualDisplayProgramWindowSession>,
    pageIndex: Int,
): ProgramWindowPageSettlePlan {
    val newlySuspended = mutableListOf<VirtualDisplayProgramWindowSession>()
    val updated = sessions.mapValues { (_, session) ->
        val shouldSuspendForPage = session.pageIndex != pageIndex
        if (!session.pageSuspended && shouldSuspendForPage) {
            newlySuspended += session
            session.copy(pageSuspended = true)
        } else if (session.pageSuspended && !shouldSuspendForPage) {
            session.copy(pageSuspended = false)
        } else {
            session
        }
    }
    return ProgramWindowPageSettlePlan(
        sessions = updated,
        newlySuspendedSessions = newlySuspended,
        hasResumableSessions = sessions.values.any {
            it.pageIndex == pageIndex && it.pageSuspended
        },
    )
}

/**
 * Switches the clicked free window into the regular work-area layout (EMBEDDED), keeping
 * its slot and package so the running task is reused. Other free windows are left out of
 * the visible state; their geometry was already persisted by the caller.
 */
internal fun virtualDisplayStateAfterFreeWindowExpanded(
    state: VirtualDisplayUiState,
    slot: VirtualDisplaySlot,
    revision: Long,
): VirtualDisplayUiState? {
    if (state.mode != VirtualDisplayLayoutMode.FREE_WINDOW) return null
    val entry = state.freeWindowEntryForSlot(slot) ?: return null
    if (entry.packageName.isBlank()) return null
    return VirtualDisplayUiState(
        mode = VirtualDisplayLayoutMode.EMBEDDED,
        primaryPackage = entry.packageName,
        primarySlot = entry.slot,
        revision = revision,
    )
}

/** Main VD state after moving a program-window widget's live slot into the work area. */
internal fun virtualDisplayStateAfterProgramWindowExpanded(
    session: VirtualDisplayProgramWindowSession,
    revision: Long,
): VirtualDisplayUiState = VirtualDisplayUiState(
    mode = VirtualDisplayLayoutMode.EMBEDDED,
    primaryPackage = session.packageName,
    primarySlot = session.slot,
    revision = revision,
)

/**
 * Drops empty visible free windows. If the primary window disappeared but other small
 * windows remain, the newest remaining extra (top of the z-order) becomes primary.
 */
internal fun virtualDisplayStateAfterFreeWindowSlotsEmptied(
    state: VirtualDisplayUiState,
    emptySlots: Set<VirtualDisplaySlot>,
    revision: Long,
): VirtualDisplayUiState {
    if (state.mode != VirtualDisplayLayoutMode.FREE_WINDOW) return state
    if (emptySlots.isEmpty()) return state
    val remainingExtras = state.additionalFreeWindows.filterNot { it.slot in emptySlots }
    if (state.primarySlot !in emptySlots) {
        return state.copy(additionalFreeWindows = remainingExtras, revision = revision)
    }
    val promoted = remainingExtras.lastOrNull()
        ?: return VirtualDisplayUiState(mode = VirtualDisplayLayoutMode.HIDDEN, revision = revision)
    return state.copy(
        mode = VirtualDisplayLayoutMode.FREE_WINDOW,
        primaryPackage = promoted.packageName,
        primarySlot = promoted.slot,
        secondaryPackage = null,
        freeWindowBounds = promoted.bounds,
        additionalFreeWindows = remainingExtras.dropLast(1),
        splitPickerVisible = false,
        splitPickerOnLeft = false,
        revision = revision,
    )
}

internal fun virtualDisplayStateAfterPackageRemoved(
    state: VirtualDisplayUiState,
    slot: VirtualDisplaySlot,
    removedPackage: String,
    fallbackPackage: String?,
    revision: Long,
): VirtualDisplayUiState {
    if (state.mode == VirtualDisplayLayoutMode.FREE_WINDOW) {
        if (fallbackPackage == null) {
            return virtualDisplayStateAfterFreeWindowSlotsEmptied(
                state = state,
                emptySlots = setOf(slot),
                revision = revision,
            )
        }
        val remainingExtras = state.additionalFreeWindows.filterNot {
            it.packageName == removedPackage || (it.slot == slot && it.packageName == removedPackage)
        }
        return if (state.primarySlot == slot && state.primaryPackage == removedPackage) {
            state.copy(
                primaryPackage = fallbackPackage,
                additionalFreeWindows = remainingExtras,
                revision = revision,
            )
        } else {
            state.copy(
                additionalFreeWindows = remainingExtras,
                revision = revision,
            )
        }
    }
    if (fallbackPackage == null) {
        return virtualDisplayStateAfterRelease(
            state = state,
            releasedSlot = slot,
            releasedPackage = removedPackage,
            revision = revision,
        )
    }
    if (!state.hasAnyVisible) {
        return state.copy(
            primaryPackage = if (state.primarySlot == slot && state.primaryPackage == removedPackage) {
                fallbackPackage
            } else {
                state.primaryPackage
            },
            secondaryPackage = if (state.secondarySlot == slot && state.secondaryPackage == removedPackage) {
                fallbackPackage
            } else {
                state.secondaryPackage
            },
            revision = revision,
        )
    }
    var nextPrimary = state.primaryPackage
    var nextSecondary = state.secondaryPackage
    if (state.primarySlot == slot && state.primaryPackage == removedPackage) {
        nextPrimary = fallbackPackage
    }
    if (state.mode == VirtualDisplayLayoutMode.SPLIT &&
        state.secondarySlot == slot &&
        state.secondaryPackage == removedPackage
    ) {
        nextSecondary = fallbackPackage
    }
    return state.copy(
        primaryPackage = nextPrimary,
        secondaryPackage = nextSecondary,
        revision = revision,
    )
}

internal fun virtualDisplayStateAfterRelease(
    state: VirtualDisplayUiState,
    releasedSlot: VirtualDisplaySlot,
    releasedPackage: String?,
    revision: Long,
): VirtualDisplayUiState {
    if (state.mode == VirtualDisplayLayoutMode.FREE_WINDOW) {
        return virtualDisplayStateAfterFreeWindowSlotsEmptied(
            state = state,
            emptySlots = setOf(releasedSlot),
            revision = revision,
        )
    }
    if (!state.hasAnyVisible) {
        return state.copy(
            primaryPackage = state.primaryPackage.takeUnless { it == releasedPackage },
            secondaryPackage = state.secondaryPackage.takeUnless { it == releasedPackage },
            revision = revision,
        )
    }
    if (state.mode == VirtualDisplayLayoutMode.SPLIT &&
        (releasedSlot == state.primarySlot || releasedSlot == state.secondarySlot)
    ) {
        val survivorSlot: VirtualDisplaySlot
        val survivorPackage: String?
        if (releasedSlot == state.primarySlot) {
            survivorSlot = state.secondarySlot
            survivorPackage = state.secondaryPackage
        } else {
            survivorSlot = state.primarySlot
            survivorPackage = state.primaryPackage
        }
        return state.copy(
            mode = VirtualDisplayLayoutMode.EMBEDDED,
            primaryPackage = survivorPackage,
            secondaryPackage = null,
            primarySlot = survivorSlot,
            secondarySlot = releasedSlot,
            revision = revision,
        )
    }
    if (releasedSlot == state.primarySlot) {
        return VirtualDisplayUiState(mode = VirtualDisplayLayoutMode.HIDDEN, revision = revision)
    }
    return state.copy(revision = revision)
}

internal fun normalizeVirtualDisplayDimension(px: Int): Int = px.coerceAtLeast(200)

internal fun resolveEffectiveVirtualDisplayMode(
    settingEnabled: Boolean,
    freeformFallbackActive: Boolean,
): Boolean = settingEnabled && !freeformFallbackActive

internal fun shouldBringHostToFrontForVirtualDisplay(
    isHostResumed: Boolean,
    hiddenForExternalApp: Boolean,
    isTrackedFullscreen: Boolean,
    isAvmBlankShowing: Boolean = false,
): Boolean {
    if (isAvmBlankShowing) return false
    return !isHostResumed || hiddenForExternalApp || isTrackedFullscreen
}

internal fun shouldShowLimitedModeWarning(
    fromLaunch: Boolean,
    launchWarningShown: Boolean,
    passiveWarningShownAtMs: Long,
    nowMs: Long,
    cooldownMs: Long = 8_000L,
): Boolean = if (fromLaunch) {
    !launchWarningShown &&
        (passiveWarningShownAtMs <= 0L || nowMs - passiveWarningShownAtMs >= cooldownMs)
} else {
    passiveWarningShownAtMs <= 0L
}
