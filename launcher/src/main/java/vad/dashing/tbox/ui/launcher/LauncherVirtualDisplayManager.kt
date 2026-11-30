package vad.dashing.tbox.ui.launcher

import android.content.Context
import android.os.Binder
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Parcel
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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

internal enum class VirtualDisplaySlot(val displayName: String) {
    PRIMARY("dcl_vd_primary"),
    SECONDARY("dcl_vd_secondary"),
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
 * Keeps up to 2 persistent {@code VirtualDisplay} instances owned by {@code uid=1000}:
 * - PRIMARY: single apps in EMBEDDED (work zone) or FULL_WIDTH (full width between top/bottom bars),
 *   and left pane of a split preset.
 * - SECONDARY: created lazily on first split preset launch for the right pane.
 *
 * Pressing Home hides both displays via {@code virtualDisplay.setSurface(null)} without destroying
 * them, keeping their tasks alive while returning focus to the launcher.
 */
internal object LauncherVirtualDisplayManager {

    private data class PendingLaunch(
        val token: Long,
        val packageName: String,
        val componentName: String?,
    )

    private data class SplitLaunchRequest(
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

    private val slots = mapOf(
        VirtualDisplaySlot.PRIMARY to SlotHolder(VirtualDisplaySlot.PRIMARY),
        VirtualDisplaySlot.SECONDARY to SlotHolder(VirtualDisplaySlot.SECONDARY),
    )

    /** Packages known to have been launched into one of our virtual displays. */
    private val packagesOnVirtualDisplays = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    @Volatile
    private var lastTouchedSlot: VirtualDisplaySlot = VirtualDisplaySlot.PRIMARY

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var stateBeforeAvm: VirtualDisplayUiState? = null

    private val _uiState = MutableStateFlow(VirtualDisplayUiState())
    val uiState: StateFlow<VirtualDisplayUiState> = _uiState.asStateFlow()

    fun hasVisibleDisplays(): Boolean = _uiState.value.hasAnyVisible

    fun isSplitVisible(): Boolean = _uiState.value.mode == VirtualDisplayLayoutMode.SPLIT

    fun activePrimaryPackage(): String? =
        if (_uiState.value.isPrimaryVisible) _uiState.value.primaryPackage else null

    fun activeSecondaryPackage(): String? =
        if (_uiState.value.isSecondaryVisible) _uiState.value.secondaryPackage else null

    fun activePackagesSnapshot(): List<String> {
        val st = _uiState.value
        if (!st.hasAnyVisible) return emptyList()
        return buildList {
            st.primaryPackage?.let { add(it) }
            if (st.isSecondaryVisible) {
                st.secondaryPackage?.let { add(it) }
            }
        }
    }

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
     * Launch a single app in the PRIMARY virtual display.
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
        val targetMode = if (fullWidth) {
            VirtualDisplayLayoutMode.FULL_WIDTH
        } else {
            VirtualDisplayLayoutMode.EMBEDDED
        }
        val token = seqGen.incrementAndGet()
        val launch = PendingLaunch(token, packageName, componentName)

        var readyDisplayId = -1
        var secondarySurfaceToRelease: Surface? = null
        var needDetachSecondary = false
        synchronized(lock) {
            val secondary = slots.getValue(VirtualDisplaySlot.SECONDARY)
            secondary.pendingLaunch = null
            secondary.activeLaunchJob?.cancel()
            secondary.activeLaunchJob = null
            secondary.surfaceSeq++
            secondarySurfaceToRelease = secondary.currentSurface
            needDetachSecondary = secondary.attachedToAgent || secondary.currentSurface != null
            secondary.currentSurface = null
            secondary.attachedToAgent = false

            val primary = slots.getValue(VirtualDisplaySlot.PRIMARY)
            primary.activeLaunchJob?.cancel()
            primary.activeLaunchJob = null
            primary.currentPackage = packageName
            primary.pendingLaunch = launch
            lastTouchedSlot = VirtualDisplaySlot.PRIMARY
            if (primary.currentSurface != null && primary.attachedToAgent && primary.displayId > 0) {
                readyDisplayId = primary.displayId
            }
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

        val prev = _uiState.value
        _uiState.value = prev.copy(
            mode = targetMode,
            primaryPackage = packageName,
            revision = token,
        )
        DclUiStateNotifier.notifyUiStateChanged(appCtx, immediate = true)

        Log.w(
            TAG,
            "launchSingleApp pkg=$packageName component=$componentName mode=$targetMode readyDisplayId=$readyDisplayId",
        )
        DclLogRecorder.log(
            "VD",
            "launchSingleApp pkg=$packageName component=$componentName mode=$targetMode readyDisplayId=$readyDisplayId",
        )

        if (readyDisplayId > 0) {
            dispatchLaunchOnDisplay(appCtx, VirtualDisplaySlot.PRIMARY, readyDisplayId, launch)
        }
        return true
    }

    /**
     * Launch a split preset using PRIMARY (left pane) and SECONDARY (right pane) virtual displays.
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
        val ratio = leftRatio.coerceIn(0.2f, 0.8f)

        val leftToken = seqGen.incrementAndGet()
        val rightToken = seqGen.incrementAndGet()
        val leftLaunch = PendingLaunch(leftToken, leftPackage, leftComponent)
        val rightLaunch = PendingLaunch(rightToken, rightPackage, rightComponent)

        var readyPrimaryId = -1
        var readySecondaryId = -1
        synchronized(lock) {
            val primary = slots.getValue(VirtualDisplaySlot.PRIMARY)
            val secondary = slots.getValue(VirtualDisplaySlot.SECONDARY)
            primary.activeLaunchJob?.cancel()
            secondary.activeLaunchJob?.cancel()
            primary.activeLaunchJob = null
            secondary.activeLaunchJob = null
            primary.currentPackage = leftPackage
            primary.pendingLaunch = leftLaunch
            secondary.currentPackage = rightPackage
            secondary.pendingLaunch = rightLaunch
            lastTouchedSlot = VirtualDisplaySlot.PRIMARY
            if (primary.currentSurface != null && primary.attachedToAgent && primary.displayId > 0) {
                readyPrimaryId = primary.displayId
            }
            if (secondary.currentSurface != null && secondary.attachedToAgent && secondary.displayId > 0) {
                readySecondaryId = secondary.displayId
            }
        }

        packagesOnVirtualDisplays += leftPackage
        packagesOnVirtualDisplays += rightPackage
        LauncherWindowState.hiddenForExternalApp = false
        LastAppTracker.recordLaunch(appCtx, leftPackage)
        LauncherActiveAppTracker.onAppLaunched(
            packageName = leftPackage,
            topActivityClass = leftComponent?.substringAfter('/', ""),
            isFullscreen = false,
            launchMode = LauncherAppLaunchMode.EMBEDDED,
        )

        _uiState.value = VirtualDisplayUiState(
            mode = VirtualDisplayLayoutMode.SPLIT,
            splitLeftRatio = ratio,
            primaryPackage = leftPackage,
            secondaryPackage = rightPackage,
            revision = rightToken,
        )
        DclUiStateNotifier.notifyUiStateChanged(appCtx, immediate = true)

        Log.w(
            TAG,
            "launchSplitApps left=$leftPackage(id=$readyPrimaryId) right=$rightPackage(id=$readySecondaryId) ratio=$ratio",
        )
        DclLogRecorder.log(
            "VD",
            "launchSplitApps left=$leftPackage(id=$readyPrimaryId) right=$rightPackage(id=$readySecondaryId) ratio=$ratio",
        )

        dispatchSplitWhenReady(appCtx)
        return true
    }

    /**
     * Hide both virtual displays via {@code virtualDisplay.setSurface(null)} without destroying them.
     */
    fun hideAll(source: String = "home") {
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
     * hides both virtual displays via {@code setSurface(null)} and, if [packageName] was previously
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

    /**
     * Fully releases both virtual displays and closes the input client (e.g. when disabling the mode).
     */
    fun releaseAll() {
        stateBeforeAvm = null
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
            }
        }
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
     * Called from the Compose TextureView host when a Surface becomes available for [slot].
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
        val densityDpi = scaleVirtualDisplayDensity(
            rawDpi = appCtx.resources.displayMetrics.densityDpi,
            resolutionPercent = LauncherAppConfigStore.experimentalVirtualDisplayResolutionPercent(appCtx),
        )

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
     * Called when the hosting TextureView changes size while visible (e.g. EMBEDDED <-> FULL_WIDTH <-> SPLIT).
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
        val densityDpi = scaleVirtualDisplayDensity(
            rawDpi = appCtx.resources.displayMetrics.densityDpi,
            resolutionPercent = LauncherAppConfigStore.experimentalVirtualDisplayResolutionPercent(appCtx),
        )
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
     * Called from TextureView.onSurfaceTextureDestroyed so we detach only if [surface] is still active.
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
     * Forward touch event from the TextureView for [slot] into the virtual display via uid=1000 VdAgent.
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
        val targetSlot = if (lastTouchedSlot == VirtualDisplaySlot.SECONDARY && state.isSecondaryVisible) {
            VirtualDisplaySlot.SECONDARY
        } else {
            VirtualDisplaySlot.PRIMARY
        }
        val displayId = synchronized(lock) { slots.getValue(targetSlot).displayId }
        if (displayId <= 0) return false
        Log.w(TAG, "sendBackToActiveDisplay slot=$targetSlot displayId=$displayId")
        vdInputClient.sendKeyClick(displayId, KeyEvent.KEYCODE_BACK)
        return true
    }

    private fun dispatchSplitWhenReady(appCtx: Context) {
        val request = synchronized(lock) {
            if (_uiState.value.mode != VirtualDisplayLayoutMode.SPLIT) return
            val primary = slots.getValue(VirtualDisplaySlot.PRIMARY)
            val secondary = slots.getValue(VirtualDisplaySlot.SECONDARY)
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
            SplitLaunchRequest(primary.displayId, secondary.displayId, left, right)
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
                val primary = slots.getValue(VirtualDisplaySlot.PRIMARY)
                val secondary = slots.getValue(VirtualDisplaySlot.SECONDARY)
                if (primary.pendingLaunch?.token == request.left.token) {
                    primary.pendingLaunch = null
                }
                if (secondary.pendingLaunch?.token == request.right.token) {
                    secondary.pendingLaunch = null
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
            val primary = slots.getValue(VirtualDisplaySlot.PRIMARY)
            val secondary = slots.getValue(VirtualDisplaySlot.SECONDARY)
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

            synchronized(lock) {
                val holder = slots.getValue(slot)
                if (holder.pendingLaunch?.token == launch.token) {
                    holder.pendingLaunch = null
                }
            }
            if (ok) {
                Log.w(TAG, "launchOnDisplay OK slot=$slot displayId=$displayId pkg=${launch.packageName}")
                DclLogRecorder.log("VD", "launchOnDisplay OK slot=$slot displayId=$displayId pkg=${launch.packageName}")
            }
        }
        synchronized(lock) {
            val holder = slots.getValue(slot)
            holder.activeLaunchJob?.cancel()
            holder.activeLaunchJob = job
        }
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

    private fun normalizeDimension(px: Int): Int = normalizeVirtualDisplayDimension(px)
}

private fun scaleVirtualDisplayValue(rawValue: Int, resolutionPercent: Int): Int =
    when (resolutionPercent) {
        50 -> rawValue / 2
        67 -> rawValue * 2 / 3
        83 -> rawValue * 5 / 6
        else -> rawValue
    }

internal fun scaleVirtualDisplayDimension(rawPx: Int, resolutionPercent: Int): Int =
    normalizeVirtualDisplayDimension(scaleVirtualDisplayValue(rawPx, resolutionPercent))

internal fun scaleVirtualDisplayDensity(rawDpi: Int, resolutionPercent: Int): Int =
    scaleVirtualDisplayValue(rawDpi, resolutionPercent).coerceAtLeast(120)

internal fun normalizeVirtualDisplayDimension(px: Int): Int {
    val clamped = px.coerceAtLeast(200)
    return clamped and 1.inv()
}
