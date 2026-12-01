package vad.dashing.tbox.ui.launcher

import android.content.Context
import android.content.pm.ApplicationInfo
import android.os.Binder
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Parcel
import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.Surface
import android.widget.Toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import vad.dashing.dclwm.Client as DclwmClient
import vad.dashing.dclwm.Protocol
import vad.dashing.dclwm.Starter as DclwmStarter
import vad.dashing.dclwm.VdAgentInputClient
import vad.dashing.tbox.DclLogRecorder
import vad.dashing.tbox.LastAppTracker
import vad.dashing.tbox.LauncherWindowState
import vad.dashing.tbox.api.DclUiStateNotifier
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

private const val TAG = "LauncherVirtualDisplay"
private val VIRTUAL_DISPLAY_VIDEO_PACKAGE_FALLBACKS = setOf(
    "com.vk.vkvideo",
    "free.zona",
)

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
}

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
) {
    val isPrimaryVisible: Boolean
        get() = mode != VirtualDisplayLayoutMode.HIDDEN

    val isSecondaryVisible: Boolean
        get() = mode == VirtualDisplayLayoutMode.SPLIT

    val hasAnyVisible: Boolean
        get() = mode != VirtualDisplayLayoutMode.HIDDEN
}

internal fun resolveVirtualDisplayStateAfterAvm(
    savedState: VirtualDisplayUiState?,
    currentState: VirtualDisplayUiState,
    revision: Long,
): VirtualDisplayUiState? {
    if (savedState?.hasAnyVisible != true || currentState.hasAnyVisible) return null
    return savedState.copy(revision = revision)
}

/**
 * Experimental Virtual Display host controller backed by root {@code dclwm} + uid=1000 {@code VdAgent}.
 *
 * In the default mode PRIMARY hosts single apps and the left split pane, while SECONDARY hosts
 * the right split pane. The one-app-per-display mode allocates any of the 6 slots to a package
 * and releases that slot when the package has no tasks left on any display. A sixth distinct app
 * evicts the oldest regular app after launch, preferring to keep navigators and video players alive.
 *
 * Pressing Home hides all displays via {@code virtualDisplay.setSurface(null)} without destroying
 * them, keeping their tasks alive while returning focus to the launcher.
 */
internal object LauncherVirtualDisplayManager {

    private data class PendingLaunch(
        val token: Long,
        val packageName: String,
        val componentName: String?,
        val evictAfterLaunch: Boolean = false,
    )

    private data class SplitLaunchRequest(
        val leftSlot: VirtualDisplaySlot,
        val rightSlot: VirtualDisplaySlot,
        val leftDisplayId: Int,
        val rightDisplayId: Int,
        val left: PendingLaunch,
        val right: PendingLaunch,
    )

    private class SlotHolder(val slot: VirtualDisplaySlot) {
        var surfaceSeq: Long = 0L
        var currentSurface: Surface? = null
        var attachedToAgent: Boolean = false
        var displayId: Int = -1
        var width: Int = 0
        var height: Int = 0
        var densityDpi: Int = 0
        var currentPackage: String? = null
        var pendingLaunch: PendingLaunch? = null
        var activeLaunchJob: Job? = null
        var launchOrder: Long = 0L
        var launchFinishedAtMs: Long = 0L
        var taskObserved: Boolean = false
        var missingTaskPolls: Int = 0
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

    private val vdInputClient = VdAgentInputClient {
        vdBinder?.takeIf { it.isBinderAlive && vdBinderVersion == Protocol.VERSION }
    }

    private val slots = VirtualDisplaySlot.values().associateWith { SlotHolder(it) }

    @Volatile
    private var taskMonitorJob: Job? = null

    /** Packages known to have been launched into one of our virtual displays. */
    private val packagesOnVirtualDisplays = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    @Volatile
    private var lastTouchedSlot: VirtualDisplaySlot = VirtualDisplaySlot.PRIMARY

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var stateBeforeAvm: VirtualDisplayUiState? = null

    @Volatile
    private var interactiveSplitOriginalState: VirtualDisplayUiState? = null

    @Volatile
    private var interactiveSplitPickerOnLeft: Boolean = false

    private val _uiState = MutableStateFlow(VirtualDisplayUiState())
    val uiState: StateFlow<VirtualDisplayUiState> = _uiState.asStateFlow()
    private val _visibleSplitResizeInProgress = MutableStateFlow(false)
    val visibleSplitResizeInProgressFlow: StateFlow<Boolean> = _visibleSplitResizeInProgress.asStateFlow()

    fun hasVisibleDisplays(): Boolean = _uiState.value.hasAnyVisible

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
            revision = seqGen.incrementAndGet(),
        )
    }

    fun finishInteractiveSplit(commit: Boolean) {
        if (!commit || !_uiState.value.splitPickerVisible) {
            cancelInteractiveSplit()
            return
        }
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
        appContext?.let { DclUiStateNotifier.notifyUiStateChanged(it, immediate = true) }
    }

    fun beginVisibleSplitResize(): Boolean {
        val current = _uiState.value
        if (current.mode != VirtualDisplayLayoutMode.SPLIT || current.splitPickerVisible ||
            current.secondaryPackage.isNullOrBlank()
        ) {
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
        if (current.mode != VirtualDisplayLayoutMode.SPLIT || current.splitPickerVisible ||
            current.secondaryPackage.isNullOrBlank()
        ) {
            return
        }
        _uiState.value = current.copy(
            splitLeftRatio = ratio.coerceIn(0.2f, 0.8f),
            revision = seqGen.incrementAndGet(),
        )
    }

    fun finishVisibleSplitResize(ratio: Float) {
        val current = _uiState.value
        if (current.mode != VirtualDisplayLayoutMode.SPLIT || current.splitPickerVisible ||
            current.secondaryPackage.isNullOrBlank()
        ) {
            return
        }
        _visibleSplitResizeInProgress.value = false
        when (resolveVirtualDisplaySplitCollapse(ratio)) {
            VirtualDisplaySplitCollapse.NONE -> updateVisibleSplitRatio(ratio)
            VirtualDisplaySplitCollapse.PRIMARY -> collapseVisibleSplit(current, keepPrimary = false)
            VirtualDisplaySplitCollapse.SECONDARY -> collapseVisibleSplit(current, keepPrimary = true)
        }
    }

    private fun collapseVisibleSplit(state: VirtualDisplayUiState, keepPrimary: Boolean) {
        val survivorSlot = if (keepPrimary) state.primarySlot else state.secondarySlot
        val hiddenSlot = if (keepPrimary) state.secondarySlot else state.primarySlot
        val survivorPackage = (if (keepPrimary) state.primaryPackage else state.secondaryPackage) ?: return
        interactiveSplitOriginalState = null
        lastTouchedSlot = survivorSlot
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
        appContext?.let { DclUiStateNotifier.notifyUiStateChanged(it, immediate = true) }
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
        LauncherAppConfigStore.experimentalVirtualDisplayMode(context) &&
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
                val left = slots.values.firstOrNull { it.currentPackage == target.leftPackage }
                val right = slots.values.firstOrNull { it.currentPackage == target.rightPackage }
                when {
                    left != null && right != null && left.slot != right.slot -> target
                    left != null -> LaunchedTarget.SingleApp(target.leftPackage)
                    right != null -> LaunchedTarget.SingleApp(target.rightPackage)
                    else -> null
                }
            }
        }
    }

    private fun hasPackageSlotLocked(packageName: String): Boolean =
        slots.values.any { it.currentPackage == packageName } ||
            (packageName in LAUNCHER_CLIMATE_PACKAGES &&
                slots.values.any { it.currentPackage in LAUNCHER_CLIMATE_PACKAGES })

    fun onSlotTouched(slot: VirtualDisplaySlot) {
        lastTouchedSlot = slot
    }

    fun onVdBinderRegistered(binder: IBinder, version: Int) {
        runCatching {
            binder.linkToDeath(
                IBinder.DeathRecipient {
                    Log.w(TAG, "VdAgent binder died (version=$version)")
                    DclLogRecorder.log("VD", "VdAgent binder died (version=$version)")
                    synchronized(vdBinderLock) {
                        if (vdBinder === binder) {
                            vdBinder = null
                            vdBinderVersion = 0
                        }
                    }
                    synchronized(lock) {
                        slots.values.forEach { holder ->
                            holder.attachedToAgent = false
                            holder.displayId = -1
                        }
                    }
                },
                0,
            )
        }
        synchronized(vdBinderLock) {
            vdBinder = binder
            vdBinderVersion = version
            vdBinderLock.notifyAll()
        }
        Log.w(TAG, "Registered VdAgent binder version=$version alive=${binder.isBinderAlive}")
        DclLogRecorder.log("VD", "Registered VdAgent binder version=$version")
    }

    /**
     * Launch a single app in its assigned virtual display (PRIMARY in the default mode).
     *
     * @param fullWidth true for FULL_WIDTH (full screen width between top & bottom bars),
     *                  false for EMBEDDED (work zone right of the left ADAS panel).
     */
    fun launchSingleApp(
        context: Context,
        packageName: String,
        componentName: String?,
        fullWidth: Boolean,
    ): Boolean {
        if (packageName.isBlank()) return false
        val appCtx = context.applicationContext
        appContext = appCtx
        val oneAppPerDisplay = isOneAppPerDisplayEnabled(appCtx)
        val targetMode = if (fullWidth) {
            VirtualDisplayLayoutMode.FULL_WIDTH
        } else {
            VirtualDisplayLayoutMode.EMBEDDED
        }
        val token = seqGen.incrementAndGet()
        var launch = PendingLaunch(token, packageName, componentName)

        var targetSlot = VirtualDisplaySlot.PRIMARY
        var allocationFailed = false
        var readyDisplayId = -1
        var secondarySurfaceToRelease: Surface? = null
        var needDetachSecondary = false
        synchronized(lock) {
            if (oneAppPerDisplay) {
                targetSlot = findSlotForPackageLocked(packageName) ?: run {
                    allocationFailed = true
                    VirtualDisplaySlot.PRIMARY
                }
            } else {
                val secondary = slots.getValue(VirtualDisplaySlot.SECONDARY)
                secondary.pendingLaunch = null
                secondary.activeLaunchJob?.cancel()
                secondary.activeLaunchJob = null
                secondary.surfaceSeq++
                secondarySurfaceToRelease = secondary.currentSurface
                needDetachSecondary = secondary.attachedToAgent || secondary.currentSurface != null
                secondary.currentSurface = null
                secondary.attachedToAgent = false
            }

            if (!allocationFailed) {
                val holder = slots.getValue(targetSlot)
                holder.activeLaunchJob?.cancel()
                holder.activeLaunchJob = null
                if (holder.currentPackage != packageName) {
                    holder.launchOrder = token
                    holder.launchFinishedAtMs = 0L
                    holder.taskObserved = false
                    holder.missingTaskPolls = 0
                }
                holder.currentPackage = packageName
                if (oneAppPerDisplay && holder.launchOrder == token &&
                    slots.values.count { it.currentPackage != null } == VirtualDisplaySlot.values().size
                ) {
                    launch = launch.copy(evictAfterLaunch = true)
                }
                holder.pendingLaunch = launch
                lastTouchedSlot = targetSlot
                if (holder.currentSurface != null && holder.attachedToAgent && holder.displayId > 0) {
                    readyDisplayId = holder.displayId
                }
            }
        }

        if (allocationFailed) {
            Toast.makeText(appCtx, "VD: уже открыто максимум ${VirtualDisplaySlot.values().size} приложений", Toast.LENGTH_SHORT).show()
            return false
        }

        if (needDetachSecondary || secondarySurfaceToRelease != null) {
            vdExecutor.execute {
                if (needDetachSecondary) {
                    activeVdBinder()?.let { transactSetSurfaceNull(it, VirtualDisplaySlot.SECONDARY.ordinal) }
                }
                secondarySurfaceToRelease?.let { runCatching { it.release() } }
            }
        }

        packagesOnVirtualDisplays += packageName
        LauncherWindowState.hiddenForExternalApp = false
        LastAppTracker.recordLaunch(appCtx, packageName)
        LauncherActiveAppTracker.onAppLaunched(
            packageName = packageName,
            topActivityClass = componentName?.substringAfter('/', ""),
            isFullscreen = false,
            launchMode = if (fullWidth) LauncherAppLaunchMode.FULL_WIDTH else LauncherAppLaunchMode.EMBEDDED,
        )

        interactiveSplitOriginalState = null
        val prev = _uiState.value
        _uiState.value = prev.copy(
            mode = targetMode,
            splitPickerVisible = false,
            splitPickerOnLeft = false,
            primaryPackage = packageName,
            secondaryPackage = null,
            primarySlot = targetSlot,
            secondarySlot = VirtualDisplaySlot.SECONDARY,
            revision = token,
        )
        DclUiStateNotifier.notifyUiStateChanged(appCtx, immediate = true)
        if (oneAppPerDisplay) {
            hideInactiveSurfaces(setOf(targetSlot))
            ensureTaskMonitor(appCtx)
        }

        Log.w(
            TAG,
            "launchSingleApp pkg=$packageName component=$componentName slot=$targetSlot mode=$targetMode readyDisplayId=$readyDisplayId",
        )
        DclLogRecorder.log(
            "VD",
            "launchSingleApp pkg=$packageName component=$componentName slot=$targetSlot mode=$targetMode readyDisplayId=$readyDisplayId",
        )

        if (readyDisplayId > 0) {
            dispatchLaunchOnDisplay(appCtx, targetSlot, readyDisplayId, launch)
        }
        return true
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
        val appCtx = context.applicationContext
        appContext = appCtx
        val oneAppPerDisplay = isOneAppPerDisplayEnabled(appCtx)
        if (oneAppPerDisplay && leftPackage == rightPackage) {
            Toast.makeText(appCtx, "VD: для сплита нужны два разных приложения", Toast.LENGTH_SHORT).show()
            return false
        }
        val ratio = leftRatio.coerceIn(0.2f, 0.8f)

        val leftToken = seqGen.incrementAndGet()
        val rightToken = seqGen.incrementAndGet()
        val leftLaunch = PendingLaunch(leftToken, leftPackage, leftComponent)
        val rightLaunch = PendingLaunch(rightToken, rightPackage, rightComponent)

        var primarySlot = VirtualDisplaySlot.PRIMARY
        var secondarySlot = VirtualDisplaySlot.SECONDARY
        var allocationFailed = false
        var readyPrimaryId = -1
        var readySecondaryId = -1
        synchronized(lock) {
            if (oneAppPerDisplay) {
                val left = findSlotForPackageLocked(leftPackage)
                val right = left?.let {
                    findSlotForPackageLocked(rightPackage, excludedSlots = setOf(it))
                }
                if (left == null || right == null) {
                    allocationFailed = true
                } else {
                    primarySlot = left
                    secondarySlot = right
                }
            }
            if (!allocationFailed) {
                val primary = slots.getValue(primarySlot)
                val secondary = slots.getValue(secondarySlot)
                primary.activeLaunchJob?.cancel()
                secondary.activeLaunchJob?.cancel()
                primary.activeLaunchJob = null
                secondary.activeLaunchJob = null
                if (primary.currentPackage != leftPackage) {
                    primary.launchFinishedAtMs = 0L
                    primary.taskObserved = false
                    primary.missingTaskPolls = 0
                }
                if (secondary.currentPackage != rightPackage) {
                    secondary.launchFinishedAtMs = 0L
                    secondary.taskObserved = false
                    secondary.missingTaskPolls = 0
                }
                primary.currentPackage = leftPackage
                primary.pendingLaunch = leftLaunch
                secondary.currentPackage = rightPackage
                secondary.pendingLaunch = rightLaunch
                lastTouchedSlot = primarySlot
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
        if (oneAppPerDisplay) {
            hideInactiveSurfaces(setOf(primarySlot, secondarySlot))
            ensureTaskMonitor(appCtx)
        }

        Log.w(
            TAG,
            "launchSplitApps left=$leftPackage(slot=$primarySlot,id=$readyPrimaryId) right=$rightPackage(slot=$secondarySlot,id=$readySecondaryId) ratio=$ratio",
        )
        DclLogRecorder.log(
            "VD",
            "launchSplitApps left=$leftPackage(slot=$primarySlot,id=$readyPrimaryId) right=$rightPackage(slot=$secondarySlot,id=$readySecondaryId) ratio=$ratio",
        )

        dispatchSplitWhenReady(appCtx)
        return true
    }

    /**
     * Hide all virtual displays via {@code virtualDisplay.setSurface(null)} without destroying them.
     */
    fun hideAll(source: String = "home") {
        interactiveSplitOriginalState = null
        _visibleSplitResizeInProgress.value = false
        val hadVisible = _uiState.value.hasAnyVisible
        val surfacesToRelease = mutableListOf<Surface>()
        synchronized(lock) {
            slots.values.forEach { holder ->
                holder.pendingLaunch = null
                holder.activeLaunchJob?.cancel()
                holder.activeLaunchJob = null
                holder.surfaceSeq++
                holder.currentSurface?.let { surfacesToRelease += it }
                holder.currentSurface = null
                holder.attachedToAgent = false
            }
        }
        if (hadVisible || _uiState.value.mode != VirtualDisplayLayoutMode.HIDDEN) {
            _uiState.value = _uiState.value.copy(
                mode = VirtualDisplayLayoutMode.HIDDEN,
                splitPickerVisible = false,
                splitPickerOnLeft = false,
                revision = seqGen.incrementAndGet(),
            )
            appContext?.let { DclUiStateNotifier.notifyUiStateChanged(it, immediate = true) }
        }
        vdExecutor.execute {
            activeVdBinder()?.let { binder ->
                transactSetSurfaceNull(binder, VirtualDisplaySlot.PRIMARY.ordinal)
                transactSetSurfaceNull(binder, VirtualDisplaySlot.SECONDARY.ordinal)
            }
            surfacesToRelease.forEach { surf -> runCatching { surf.release() } }
        }
        Log.w(TAG, "hideAll source=$source hadVisible=$hadVisible")
        DclLogRecorder.log("VD", "hideAll source=$source hadVisible=$hadVisible")
    }

    private fun hideInactiveSurfaces(visibleSlots: Set<VirtualDisplaySlot>) {
        val slotsToHide = mutableListOf<VirtualDisplaySlot>()
        val surfacesToRelease = mutableListOf<Surface>()
        synchronized(lock) {
            slots.values.forEach { holder ->
                if (holder.slot !in visibleSlots && holder.currentSurface != null) {
                    holder.surfaceSeq++
                    holder.currentSurface?.let(surfacesToRelease::add)
                    holder.currentSurface = null
                    holder.attachedToAgent = false
                    slotsToHide += holder.slot
                }
            }
        }
        if (slotsToHide.isEmpty()) return
        vdExecutor.execute {
            activeVdBinder()?.let { binder ->
                slotsToHide.forEach { slot -> transactSetSurfaceNull(binder, slot.ordinal) }
            }
            surfacesToRelease.forEach { surface -> runCatching { surface.release() } }
        }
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
        _uiState.value = restored
        appContext?.let { DclUiStateNotifier.notifyUiStateChanged(it, immediate = true) }
        Log.w(TAG, "restoreAfterAvm restoredMode=${restored.mode}")
        DclLogRecorder.log("VD", "restoreAfterAvm restoredMode=${restored.mode}")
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
        hideAll(source = "fullscreen_launch:$packageName")
        if (packagesOnVirtualDisplays.remove(packageName)) {
            scope.launch {
                try {
                    runCatching {
                        ensureDclwmReady(appCtx)
                        DclwmClient().movePackageToDisplay(packageName, 0)
                        Log.w(TAG, "Moved $packageName back to default display 0 for fullscreen launch")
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

    fun releaseSlot(
        slot: VirtualDisplaySlot,
        reason: String,
        expectedPackage: String? = null,
    ) {
        interactiveSplitOriginalState = null
        var surfaceToRelease: Surface? = null
        var releasedPackage: String? = null
        val oldState = _uiState.value
        val newState: VirtualDisplayUiState
        synchronized(lock) {
            val holder = slots.getValue(slot)
            if (expectedPackage != null && holder.currentPackage != expectedPackage) return
            releasedPackage = holder.currentPackage
            if (releasedPackage == null && holder.displayId <= 0 && holder.currentSurface == null) return
            holder.pendingLaunch = null
            holder.activeLaunchJob?.cancel()
            holder.activeLaunchJob = null
            holder.surfaceSeq++
            surfaceToRelease = holder.currentSurface
            holder.currentSurface = null
            holder.attachedToAgent = false
            holder.displayId = -1
            holder.width = 0
            holder.height = 0
            holder.densityDpi = 0
            holder.currentPackage = null
            holder.launchOrder = 0L
            holder.launchFinishedAtMs = 0L
            holder.taskObserved = false
            holder.missingTaskPolls = 0
            if (slots.values.none { it.slot != slot && it.currentPackage == releasedPackage }) {
                releasedPackage?.let(packagesOnVirtualDisplays::remove)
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
        }

        appContext?.let { DclUiStateNotifier.notifyUiStateChanged(it, immediate = true) }
        if (oldState.hasAnyVisible && !newState.hasAnyVisible) {
            mainHandler.post { LauncherActiveAppTracker.onHomePressed() }
        } else if (oldState.primaryPackage != newState.primaryPackage && newState.primaryPackage != null) {
            mainHandler.post {
                LauncherActiveAppTracker.onAppLaunched(
                    packageName = newState.primaryPackage,
                    topActivityClass = null,
                    isFullscreen = false,
                    launchMode = if (newState.mode == VirtualDisplayLayoutMode.FULL_WIDTH) {
                        LauncherAppLaunchMode.FULL_WIDTH
                    } else {
                        LauncherAppLaunchMode.EMBEDDED
                    },
                )
            }
        }
        vdExecutor.execute {
            activeVdBinder()?.let { transactReleaseSlot(it, slot.ordinal) }
            surfaceToRelease?.let { surface -> runCatching { surface.release() } }
        }
        if (packagesOnVirtualDisplays.isEmpty()) {
            taskMonitorJob?.cancel()
            taskMonitorJob = null
        }
        Log.w(TAG, "releaseSlot slot=$slot pkg=$releasedPackage reason=$reason")
        DclLogRecorder.log("VD", "releaseSlot slot=$slot pkg=$releasedPackage reason=$reason")
    }

    /**
     * Fully releases all virtual displays and closes the input client (e.g. when disabling the mode).
     */
    fun releaseAll() {
        _visibleSplitResizeInProgress.value = false
        stateBeforeAvm = null
        interactiveSplitOriginalState = null
        val surfacesToRelease = mutableListOf<Surface>()
        synchronized(lock) {
            slots.values.forEach { holder ->
                holder.pendingLaunch = null
                holder.activeLaunchJob?.cancel()
                holder.activeLaunchJob = null
                holder.surfaceSeq++
                holder.currentSurface?.let { surfacesToRelease += it }
                holder.currentSurface = null
                holder.attachedToAgent = false
                holder.displayId = -1
                holder.width = 0
                holder.height = 0
                holder.densityDpi = 0
                holder.currentPackage = null
                holder.launchOrder = 0L
                holder.launchFinishedAtMs = 0L
                holder.taskObserved = false
                holder.missingTaskPolls = 0
            }
        }
        taskMonitorJob?.cancel()
        taskMonitorJob = null
        packagesOnVirtualDisplays.clear()
        vdInputClient.close()
        _uiState.value = VirtualDisplayUiState(mode = VirtualDisplayLayoutMode.HIDDEN, revision = seqGen.incrementAndGet())
        vdExecutor.execute {
            activeVdBinder()?.let { binder -> transactReleaseAll(binder) }
            surfacesToRelease.forEach { surf -> runCatching { surf.release() } }
        }
        Log.w(TAG, "releaseAll")
        DclLogRecorder.log("VD", "releaseAll")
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

        val prevSurface: Surface?
        val mySeq: Long
        synchronized(lock) {
            val holder = slots.getValue(slot)
            prevSurface = holder.currentSurface
            holder.currentSurface = surface
            holder.attachedToAgent = false
            holder.width = width
            holder.height = height
            holder.densityDpi = densityDpi
            mySeq = ++holder.surfaceSeq
        }

        vdExecutor.execute {
            if (prevSurface != null && prevSurface !== surface) {
                runCatching { prevSurface.release() }
            }
            val stillValid = synchronized(lock) {
                val holder = slots.getValue(slot)
                holder.surfaceSeq == mySeq && holder.currentSurface === surface
            }
            if (!stillValid) {
                runCatching { surface.release() }
                return@execute
            }

            val binder = runCatching { ensureVdAgentReady(appCtx) }.getOrElse { err ->
                Log.e(TAG, "ensureVdAgentReady failed slot=$slot: ${err.message}", err)
                DclLogRecorder.log("VD", "ERROR ensureVdAgentReady failed slot=$slot: ${err.message}")
                mainHandler.post {
                    Toast.makeText(
                        appCtx,
                        "VD: не удалось запустить VdAgent (${err.message ?: "dclwm"})",
                        Toast.LENGTH_SHORT,
                    ).show()
                }
                null
            } ?: return@execute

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
            synchronized(lock) {
                val holder = slots.getValue(slot)
                if (holder.surfaceSeq == mySeq && holder.currentSurface === surface && displayId > 0) {
                    holder.displayId = displayId
                    holder.attachedToAgent = true
                    pending = holder.pendingLaunch
                } else {
                    staleAfterAttach = true
                }
            }

            if (staleAfterAttach) {
                if (displayId > 0) {
                    transactSetSurfaceNull(binder, slot.ordinal)
                }
                val stillReferenced = synchronized(lock) {
                    slots.getValue(slot).currentSurface === surface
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
            mainHandler.post { LauncherVirtualDisplaySplitHandleOverlay.bringToFront() }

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
                transactResize(binder, slot.ordinal, width, height, densityDpi)
                Log.w(TAG, "resizeSurface slot=$slot -> ${width}x${height}@$densityDpi")
            }
        }
    }

    /**
     * Called when a hosting surface is destroyed so we detach only if [surface] is still active.
     */
    fun detachSurfaceIfMatches(slot: VirtualDisplaySlot, surface: Surface) {
        val wasActive: Boolean
        synchronized(lock) {
            val holder = slots.getValue(slot)
            wasActive = holder.currentSurface === surface
            if (wasActive) {
                holder.surfaceSeq++
                holder.currentSurface = null
                holder.attachedToAgent = false
            }
        }
        vdExecutor.execute {
            if (wasActive) {
                activeVdBinder()?.let { binder ->
                    transactSetSurfaceNull(binder, slot.ordinal)
                }
            }
            runCatching { surface.release() }
        }
    }

    /**
     * Forward touch event from the hosting View for [slot] into the virtual display via uid=1000 VdAgent.
     */
    fun dispatchTouch(slot: VirtualDisplaySlot, event: MotionEvent, viewWidth: Int, viewHeight: Int): Boolean {
        if (viewWidth <= 0 || viewHeight <= 0) return false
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
            lastTouchedSlot = slot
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
        val targetSlot = if (lastTouchedSlot == state.secondarySlot && state.isSecondaryVisible) {
            state.secondarySlot
        } else {
            state.primarySlot
        }
        val displayId = synchronized(lock) { slots.getValue(targetSlot).displayId }
        if (displayId <= 0) return false
        Log.w(TAG, "sendBackToActiveDisplay slot=$targetSlot displayId=$displayId")
        vdInputClient.sendKeyClick(displayId, KeyEvent.KEYCODE_BACK)
        return true
    }

    private fun ensureTaskMonitor(appCtx: Context) {
        if (!isOneAppPerDisplayEnabled(appCtx) || taskMonitorJob?.isActive == true) return
        taskMonitorJob = scope.launch {
            delay(1_500L)
            while (isActive && isOneAppPerDisplayEnabled(appCtx) && packagesOnVirtualDisplays.isNotEmpty()) {
                reconcileClosedDisplays(appCtx)
                delay(1_500L)
            }
        }
    }

    private fun reconcileClosedDisplays(appCtx: Context) {
        val tasks = runCatching {
            ensureDclwmReady(appCtx)
            DclwmClient().list()
        }.onFailure { err ->
            Log.w(TAG, "VD task reconciliation failed: ${err.message}")
        }.getOrNull() ?: return

        val now = SystemClock.elapsedRealtime()
        val slotsToRelease = mutableListOf<VirtualDisplaySlot>()
        synchronized(lock) {
            slots.values.forEach { holder ->
                if (holder.currentPackage == null || holder.pendingLaunch != null ||
                    holder.displayId <= 0 || holder.launchFinishedAtMs <= 0L
                ) {
                    return@forEach
                }
                val packageTasks = tasks.filter { it.packageName == holder.currentPackage }
                if (packageTasks.any { it.displayId == holder.displayId }) {
                    holder.taskObserved = true
                    holder.missingTaskPolls = 0
                    return@forEach
                }
                if (packageTasks.isNotEmpty()) {
                    holder.missingTaskPolls = 0
                    return@forEach
                }
                val graceMs = if (holder.taskObserved) 3_000L else 10_000L
                if (now - holder.launchFinishedAtMs < graceMs) {
                    holder.missingTaskPolls = 0
                    return@forEach
                }
                holder.missingTaskPolls++
                if (holder.missingTaskPolls >= 2) {
                    slotsToRelease += holder.slot
                }
            }
        }
        slotsToRelease.forEach { slot ->
            releaseSlot(slot, reason = "no_tasks_for_package")
        }
    }

    private fun findSlotForPackageLocked(
        packageName: String,
        excludedSlots: Set<VirtualDisplaySlot> = emptySet(),
    ): VirtualDisplaySlot? = selectVirtualDisplaySlotForPackage(
        assignments = slots.mapValues { it.value.currentPackage },
        packageName = packageName,
        excludedSlots = excludedSlots,
    )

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
            val result = runCatching {
                ensureDclwmReady(appCtx)
                DclwmClient().launchSplitOnDisplays(
                    request.leftDisplayId,
                    request.left.packageName,
                    request.left.componentName,
                    request.rightDisplayId,
                    request.right.packageName,
                    request.right.componentName,
                )
            }.recoverCatching { firstErr ->
                Log.w(
                    TAG,
                    "launchSplitOnDisplays initial failed left=${request.left.packageName} " +
                        "right=${request.right.packageName}: ${firstErr.message}, retrying after Starter.ensure",
                )
                DclwmStarter.ensure(appCtx)
                DclwmClient().launchSplitOnDisplays(
                    request.leftDisplayId,
                    request.left.packageName,
                    request.left.componentName,
                    request.rightDisplayId,
                    request.right.packageName,
                    request.right.componentName,
                )
            }.onFailure { err ->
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
                mainHandler.post {
                    Toast.makeText(
                        appCtx,
                        "VD: не удалось запустить сплит (${err.message ?: "dclwm"})",
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            }.getOrNull()

            synchronized(lock) {
                val primary = slots.getValue(request.leftSlot)
                val secondary = slots.getValue(request.rightSlot)
                if (primary.pendingLaunch?.token == request.left.token) {
                    primary.pendingLaunch = null
                    primary.launchFinishedAtMs = SystemClock.elapsedRealtime()
                    primary.missingTaskPolls = 0
                }
                if (secondary.pendingLaunch?.token == request.right.token) {
                    secondary.pendingLaunch = null
                    secondary.launchFinishedAtMs = SystemClock.elapsedRealtime()
                    secondary.missingTaskPolls = 0
                }
            }
            if (result != null) {
                Log.w(
                    TAG,
                    "launchSplitOnDisplays $result left=${request.left.packageName} " +
                        "right=${request.right.packageName}",
                )
                DclLogRecorder.log(
                    "VD",
                    "launchSplitOnDisplays $result left=${request.left.packageName} " +
                        "right=${request.right.packageName}",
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

    private fun dispatchLaunchOnDisplay(
        appCtx: Context,
        slot: VirtualDisplaySlot,
        displayId: Int,
        launch: PendingLaunch,
    ) {
        val job = scope.launch {
            val ok = runCatching {
                ensureDclwmReady(appCtx)
                DclwmClient().launchOnDisplay(displayId, launch.packageName, launch.componentName)
                true
            }.recoverCatching { firstErr ->
                Log.w(
                    TAG,
                    "launchOnDisplay initial failed slot=$slot displayId=$displayId pkg=${launch.packageName}: ${firstErr.message}, retrying after Starter.ensure",
                )
                DclwmStarter.ensure(appCtx)
                DclwmClient().launchOnDisplay(displayId, launch.packageName, launch.componentName)
                true
            }.onFailure { err ->
                Log.e(
                    TAG,
                    "launchOnDisplay FAILED slot=$slot displayId=$displayId pkg=${launch.packageName}: ${err.message}",
                    err,
                )
                DclLogRecorder.log(
                    "VD",
                    "ERROR launchOnDisplay FAILED slot=$slot displayId=$displayId pkg=${launch.packageName}: ${err.message}",
                )
                mainHandler.post {
                    Toast.makeText(
                        appCtx,
                        "VD: не удалось запустить ${launch.packageName.substringAfterLast('.')} (${err.message ?: "dclwm"})",
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            }.getOrDefault(false)

            var launchIsCurrent = false
            synchronized(lock) {
                val holder = slots.getValue(slot)
                if (holder.pendingLaunch?.token == launch.token) {
                    launchIsCurrent = true
                    holder.pendingLaunch = null
                    holder.launchFinishedAtMs = SystemClock.elapsedRealtime()
                    holder.missingTaskPolls = 0
                }
            }
            if (ok) {
                Log.w(TAG, "launchOnDisplay OK slot=$slot displayId=$displayId pkg=${launch.packageName}")
                DclLogRecorder.log("VD", "launchOnDisplay OK slot=$slot displayId=$displayId pkg=${launch.packageName}")
                if (launchIsCurrent && launch.evictAfterLaunch) {
                    evictOldestAppAfterLaunch(appCtx, launchedSlot = slot)
                }
            }
        }
        synchronized(lock) {
            val holder = slots.getValue(slot)
            holder.activeLaunchJob?.cancel()
            holder.activeLaunchJob = job
        }
    }

    private fun evictOldestAppAfterLaunch(appCtx: Context, launchedSlot: VirtualDisplaySlot) {
        val assignments: Map<VirtualDisplaySlot, String?>
        val launchOrders: Map<VirtualDisplaySlot, Long>
        synchronized(lock) {
            assignments = slots.mapValues { it.value.currentPackage }
            launchOrders = slots.mapValues { it.value.launchOrder }
        }
        val protectedPackages = assignments.values.filterNotNull()
            .filterTo(mutableSetOf()) { isNavigationOrVideoPlayerPackage(appCtx, it) }
        val slotToEvict = selectVirtualDisplaySlotForEviction(
            assignments = assignments,
            launchOrders = launchOrders,
            launchedSlot = launchedSlot,
            protectedPackages = protectedPackages,
        ) ?: return
        val packageToEvict = assignments[slotToEvict] ?: return
        val isStillCurrent = synchronized(lock) {
            val holder = slots.getValue(slotToEvict)
            holder.currentPackage == packageToEvict && holder.launchOrder == launchOrders[slotToEvict]
        }
        if (!isStillCurrent) return

        Log.w(
            TAG,
            "evictAfterLaunch newSlot=$launchedSlot evictSlot=$slotToEvict pkg=$packageToEvict " +
                "protected=${packageToEvict in protectedPackages}",
        )
        DclLogRecorder.log(
            "VD",
            "evictAfterLaunch newSlot=$launchedSlot evictSlot=$slotToEvict pkg=$packageToEvict " +
                "protected=${packageToEvict in protectedPackages}",
        )
        closeAppPackage(appCtx, packageToEvict)
        releaseSlot(
            slot = slotToEvict,
            reason = "display_limit_eviction",
            expectedPackage = packageToEvict,
        )
    }

    private fun isNavigationOrVideoPlayerPackage(context: Context, packageName: String): Boolean {
        if (packageName in VIRTUAL_DISPLAY_VIDEO_PACKAGE_FALLBACKS || isYandexNavigationPackage(packageName)) {
            return true
        }
        val category = runCatching {
            context.packageManager.getApplicationInfo(packageName, 0).category
        }.getOrDefault(ApplicationInfo.CATEGORY_UNDEFINED)
        return category == ApplicationInfo.CATEGORY_MAPS || category == ApplicationInfo.CATEGORY_VIDEO
    }

    private fun ensureDclwmReady(appCtx: Context) {
        if (!DclwmStarter.isCurrentVersionRunning()) {
            DclwmStarter.ensure(appCtx)
        }
    }

    private fun activeVdBinder(): IBinder? =
        vdBinder?.takeIf { it.isBinderAlive && vdBinderVersion == Protocol.VERSION }

    private fun ensureVdAgentReady(appCtx: Context): IBinder {
        activeVdBinder()?.let { existing ->
            if (pingVdBinder(existing)) {
                return existing
            }
        }
        ensureDclwmReady(appCtx)
        runCatching {
            DclwmClient().registerVdAgent()
        }.recoverCatching {
            DclwmStarter.ensure(appCtx)
            DclwmClient().registerVdAgent()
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

    private fun transactResize(
        binder: IBinder,
        slotIndex: Int,
        width: Int,
        height: Int,
        densityDpi: Int,
    ) {
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        try {
            data.writeInterfaceToken(Protocol.VD_BINDER_DESCRIPTOR)
            data.writeInt(slotIndex)
            data.writeInt(width)
            data.writeInt(height)
            data.writeInt(densityDpi)
            if (binder.transact(Protocol.VD_TX_RESIZE, data, reply, 0)) {
                reply.readException()
            }
        } catch (err: Exception) {
            Log.w(TAG, "transactResize failed slot=$slotIndex: ${err.message}")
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
        return if (packageName.isNullOrBlank()) {
            LauncherAppConfigStore.experimentalVirtualDisplayDpi(context)
        } else {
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

internal fun normalizeInteractiveSplitRatio(ratio: Float): Float = ratio.coerceIn(0.35f, 0.95f)

internal fun shouldCommitInteractiveSplit(ratio: Float): Boolean = ratio <= 0.75f

internal fun selectVirtualDisplaySlotForPackage(
    assignments: Map<VirtualDisplaySlot, String?>,
    packageName: String,
    excludedSlots: Set<VirtualDisplaySlot> = emptySet(),
): VirtualDisplaySlot? {
    assignments.entries.firstOrNull {
        it.key !in excludedSlots && it.value == packageName
    }?.let { return it.key }
    return assignments.entries.firstOrNull {
        it.key !in excludedSlots && it.value == null
    }?.key
}

internal fun selectVirtualDisplaySlotForEviction(
    assignments: Map<VirtualDisplaySlot, String?>,
    launchOrders: Map<VirtualDisplaySlot, Long>,
    launchedSlot: VirtualDisplaySlot,
    protectedPackages: Set<String>,
): VirtualDisplaySlot? {
    if (assignments[launchedSlot] == null ||
        assignments.values.count { it != null } < VirtualDisplaySlot.values().size
    ) {
        return null
    }
    val candidates = assignments.entries.mapNotNull { entry ->
        val packageName = entry.value
        if (entry.key == launchedSlot || packageName == null) {
            null
        } else {
            entry.key to packageName
        }
    }
    val regularCandidates = candidates.filterNot { it.second in protectedPackages }
    return (regularCandidates.ifEmpty { candidates })
        .minByOrNull { launchOrders[it.first] ?: Long.MAX_VALUE }
        ?.first
}

internal fun virtualDisplayStateAfterRelease(
    state: VirtualDisplayUiState,
    releasedSlot: VirtualDisplaySlot,
    releasedPackage: String?,
    revision: Long,
): VirtualDisplayUiState {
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
