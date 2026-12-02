package vad.dashing.tbox.ui.launcher

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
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
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

private const val TAG = "LauncherVirtualDisplay"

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

private val VIRTUAL_DISPLAY_MEDIA_PACKAGES = setOf(
    // OEM / radio / local players
    "com.wt.multimedia.platform3",
    "com.wt.multimedia.local",
    "com.tencent.wecarflow",
    "com.wt.autopai.radio",
    "com.wt.multimedia",
    "com.android.bluetooth",
    // Audio / music / radio
    "ru.yandex.music",
    "ru.yandex.mobile.fmradio",
    "ru.yandex.radio",
    "com.spotify.music",
    "com.maxmpz.audioplayer",
    "com.aimp.player",
    "com.uma.musicvk",
    "com.vk.music",
    "com.mts.music.android",
    "ru.mts.music",
    "ru.beeline.music",
    "com.zvuk.app",
    "com.sber.zvuk",
    "com.apple.android.music",
    "deezer.android.app",
    "com.aspiro.tidal",
    "com.soundcloud.android",
    "tunein.player",
    "com.pcradio",
    "com.foobar2000.foobar2000",
    "com.neutroncode.mp",
    "com.hiby.music",
    "com.fiio.music",
    "com.jetappfactory.jetaudio",
    "com.frolo.musp",
    "com.android.music",
    "com.google.android.music",
    "com.google.android.apps.youtube.music",
    "app.revanced.android.apps.youtube.music",
    // Video / cinema / TV
    "com.vk.vkvideo",
    "free.zona",
    "com.google.android.youtube",
    "app.revanced.android.youtube",
    "org.schabi.newpipe",
    "com.liskovsoft.smarttubetv.beta",
    "com.liskovsoft.smarttubetv",
    "com.teamsmart.videomanager.tv",
    "ru.rutube.app",
    "ru.kinopoisk",
    "ru.ivi.client",
    "ru.rt.video.app.mobile",
    "ru.mts.mtstv",
    "ru.more.play",
    "ru.ctcmedia.videomore",
    "tv.okko.androidtv",
    "com.okko.tv",
    "ru.tnt_premier",
    "ru.start.android",
    "tv.wink.android",
    "org.videolan.vlc",
    "com.mxtech.videoplayer.ad",
    "com.mxtech.videoplayer.pro",
    "com.jrzheng.supervideoplayer",
    "com.kmplayer",
    "is.xyz.mpv",
    "nova.android.video.player",
    "com.netflix.mediaclient",
    "com.amazon.avod.thirdpartyclient",
    "com.disney.disneyplus",
    "tv.twitch.android.app",
    "com.plexapp.android",
    "org.xbmc.kodi",
    "top.lampa.app",
    "ru.yourok.torrserve",
    "ru.televizo.app",
    "com.iptvextreme.app",
    "ru.ottplay.foss",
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
 * the right split pane. The one-app-per-display mode splits the 6 virtual displays into 3 pairs:
 * NAVIGATION (PRIMARY, SECONDARY), MEDIA (APP_2, APP_3), and OTHER (APP_4, APP_5). New apps in a
 * group alternate across that group's two screens without closing existing background apps on the
 * target screen; splitting two apps currently sharing one screen moves the second app to the
 * neighboring screen in its group.
 *
 * Pressing Home hides all displays via {@code virtualDisplay.setSurface(null)} without destroying
 * them, keeping their tasks alive while returning focus to the launcher.
 */
internal object LauncherVirtualDisplayManager {

    private data class PendingLaunch(
        val token: Long,
        val packageName: String,
        val componentName: String?,
    )

    private data class SplitLaunchRequest(
        val leftSlot: VirtualDisplaySlot,
        val rightSlot: VirtualDisplaySlot,
        val leftDisplayId: Int,
        val rightDisplayId: Int,
        val left: PendingLaunch,
        val right: PendingLaunch,
    )

    private data class PackageTaskState(
        val packageName: String,
        var launchOrder: Long,
        var launchFinishedAtMs: Long = 0L,
        var taskObserved: Boolean = false,
        var missingTaskPolls: Int = 0,
    )

    private data class PackageGroupHints(
        val appCategory: Int,
        val hasMapsIntent: Boolean,
        val hasMusicIntent: Boolean,
        val hasMediaBrowserService: Boolean,
    )

    private class SlotHolder(val slot: VirtualDisplaySlot) {
        var surfaceSeq: Long = 0L
        var currentSurface: Surface? = null
        var attachedToAgent: Boolean = false
        var displayId: Int = -1
        var width: Int = 0
        var height: Int = 0
        var densityDpi: Int = 0
        var appliedDensityDpi: Int = 0
        val packages = linkedMapOf<String, PackageTaskState>()
        var currentPackage: String? = null
        var pendingLaunch: PendingLaunch? = null
        var activeLaunchJob: Job? = null

        fun hasPackage(packageName: String): Boolean = packageName in packages

        fun packageNames(): List<String> = packages.keys.toList()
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
    private val groupLastAllocatedSlot = mutableMapOf<VirtualDisplayGroup, VirtualDisplaySlot>()
    private val packageGroupHintsCache = ConcurrentHashMap<String, PackageGroupHints>()

    @Volatile
    private var taskMonitorJob: Job? = null

    /** Packages known to have been launched into one of our virtual displays. */
    private val packagesOnVirtualDisplays = ConcurrentHashMap.newKeySet<String>()

    @Volatile
    private var lastTouchedSlot: VirtualDisplaySlot = VirtualDisplaySlot.PRIMARY

    @Volatile
    private var lastFocusedDisplayId: Int = -1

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

    fun onHostWindowFocusGained() {
        lastFocusedDisplayId = -1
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
        val packageGroup = if (oneAppPerDisplay) resolvePackageGroup(appCtx, packageName) else VirtualDisplayGroup.OTHER
        val targetMode = if (fullWidth) {
            VirtualDisplayLayoutMode.FULL_WIDTH
        } else {
            VirtualDisplayLayoutMode.EMBEDDED
        }
        val token = seqGen.incrementAndGet()
        val launch = PendingLaunch(token, packageName, componentName)

        var targetSlot = VirtualDisplaySlot.PRIMARY
        var allocationFailed = false
        var readyDisplayId = -1
        var secondarySurfaceToRelease: Surface? = null
        var needDetachSecondary = false
        synchronized(lock) {
            if (oneAppPerDisplay) {
                val alloc = selectVirtualDisplaySlotForGroupSingleLaunch(
                    slotPackages = slots.mapValues { it.value.packageNames() },
                    lastAllocatedSlot = groupLastAllocatedSlot[packageGroup],
                    packageName = packageName,
                    group = packageGroup,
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
                secondary.pendingLaunch = null
                secondary.activeLaunchJob?.cancel()
                secondary.activeLaunchJob = null
                secondary.packages.clear()
                secondary.currentPackage = null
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
                if (!oneAppPerDisplay) {
                    holder.packages.clear()
                }
                val existingState = holder.packages.remove(packageName)
                holder.packages[packageName] = existingState?.apply {
                    launchOrder = token
                    missingTaskPolls = 0
                } ?: PackageTaskState(
                    packageName = packageName,
                    launchOrder = token,
                )
                holder.currentPackage = packageName
                holder.pendingLaunch = launch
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
                primary.activeLaunchJob?.cancel()
                secondary.activeLaunchJob?.cancel()
                primary.activeLaunchJob = null
                secondary.activeLaunchJob = null

                val existingLeftState = primary.packages.remove(leftPackage)
                primary.packages[leftPackage] = existingLeftState?.apply {
                    launchOrder = leftToken
                    missingTaskPolls = 0
                } ?: PackageTaskState(
                    packageName = leftPackage,
                    launchOrder = leftToken,
                )

                val existingRightState = secondary.packages.remove(rightPackage)
                secondary.packages[rightPackage] = existingRightState?.apply {
                    launchOrder = rightToken
                    missingTaskPolls = 0
                } ?: PackageTaskState(
                    packageName = rightPackage,
                    launchOrder = rightToken,
                )

                primary.currentPackage = leftPackage
                primary.pendingLaunch = leftLaunch
                secondary.currentPackage = rightPackage
                secondary.pendingLaunch = rightLaunch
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
     */
    fun hideAll(source: String = "home") {
        interactiveSplitOriginalState = null
        _visibleSplitResizeInProgress.value = false
        lastFocusedDisplayId = -1
        val hadVisible = _uiState.value.hasAnyVisible
        val oldState = _uiState.value
        var updatedState = oldState
        val slotsToDetach = mutableListOf<VirtualDisplaySlot>()
        val surfacesToRelease = mutableListOf<Surface>()
        synchronized(lock) {
            slots.values.forEach { holder ->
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
                if (holder.attachedToAgent || holder.currentSurface != null) {
                    slotsToDetach += holder.slot
                }
                holder.surfaceSeq++
                holder.currentSurface?.let { surfacesToRelease += it }
                holder.currentSurface = null
                holder.attachedToAgent = false
            }
        }
        if (hadVisible || updatedState.mode != VirtualDisplayLayoutMode.HIDDEN || updatedState != oldState) {
            _uiState.value = updatedState.copy(
                mode = VirtualDisplayLayoutMode.HIDDEN,
                splitPickerVisible = false,
                splitPickerOnLeft = false,
                revision = seqGen.incrementAndGet(),
            )
            appContext?.let { DclUiStateNotifier.notifyUiStateChanged(it, immediate = true) }
        }
        if (slotsToDetach.isNotEmpty() || surfacesToRelease.isNotEmpty()) {
            vdExecutor.execute {
                activeVdBinder()?.let { binder ->
                    slotsToDetach.forEach { slot -> transactSetSurfaceNull(binder, slot.ordinal) }
                }
                surfacesToRelease.forEach { surf -> runCatching { surf.release() } }
            }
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
            if (expectedPackage != null &&
                holder.currentPackage != expectedPackage &&
                !holder.hasPackage(expectedPackage)
            ) {
                return
            }
            releasedPackage = holder.currentPackage ?: holder.packages.keys.lastOrNull()
            if (releasedPackage == null && holder.packages.isEmpty() && holder.displayId <= 0 && holder.currentSurface == null) {
                return
            }
            val removedPackages = holder.packages.keys.toList()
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
                val updated = virtualDisplayStateAfterPackageRemoved(
                    state = oldState,
                    slot = slot,
                    removedPackage = packageName,
                    fallbackPackage = remainingCurrent,
                    revision = seqGen.incrementAndGet(),
                )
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
                newState = updated
            }
        }
        if (shouldReleaseSlot) {
            releaseSlot(slot = slot, reason = reason, expectedPackage = packageName)
            return
        }
        appContext?.let { DclUiStateNotifier.notifyUiStateChanged(it, immediate = true) }
        if (newState != null && oldState.primaryPackage != newState.primaryPackage && newState.primaryPackage != null) {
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
        Log.w(TAG, "removePackageFromSlot slot=$slot pkg=$packageName reason=$reason")
        DclLogRecorder.log("VD", "removePackageFromSlot slot=$slot pkg=$packageName reason=$reason")
    }

    /**
     * Fully releases all virtual displays and closes the input client (e.g. when disabling the mode).
     */
    fun releaseAll() {
        _visibleSplitResizeInProgress.value = false
        stateBeforeAvm = null
        interactiveSplitOriginalState = null
        lastFocusedDisplayId = -1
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
                holder.appliedDensityDpi = 0
                holder.packages.clear()
                holder.currentPackage = null
            }
            groupLastAllocatedSlot.clear()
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
                    holder.appliedDensityDpi = densityDpi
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
                if (transactResize(binder, slot.ordinal, width, height, densityDpi)) {
                    synchronized(lock) {
                        val holder = slots.getValue(slot)
                        if (holder.surfaceSeq == mySeq) {
                            holder.appliedDensityDpi = densityDpi
                        }
                    }
                    Log.w(TAG, "resizeSurface slot=$slot -> ${width}x${height}@$densityDpi")
                }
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
            val slotChanged = lastTouchedSlot != slot
            lastTouchedSlot = slot
            if (slotChanged || lastFocusedDisplayId != displayId) {
                lastFocusedDisplayId = displayId
                vdInputClient.focusDisplay(displayId)
                Log.d(
                    TAG,
                    "dispatchTouch focus switch slot=$slot displayId=$displayId slotChanged=$slotChanged",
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
            DclwmClient().list()
        }.recoverCatching { firstErr ->
            Log.w(TAG, "VD task reconciliation list failed (${firstErr.message}), checking dclwm")
            ensureDclwmReady(appCtx)
            DclwmClient().list()
        }.onFailure { err ->
            Log.w(TAG, "VD task reconciliation failed: ${err.message}")
        }.getOrNull() ?: return

        val now = SystemClock.elapsedRealtime()
        val packagesToRemove = mutableListOf<Pair<VirtualDisplaySlot, String>>()
        synchronized(lock) {
            slots.values.forEach { holder ->
                if (holder.displayId <= 0 || holder.packages.isEmpty()) {
                    return@forEach
                }
                val pendingPkg = holder.pendingLaunch?.packageName
                holder.packages.values.forEach pkgLoop@{ pkgState ->
                    if (pkgState.packageName == pendingPkg || pkgState.launchFinishedAtMs <= 0L) {
                        return@pkgLoop
                    }
                    val packageTasks = tasks.filter { it.packageName == pkgState.packageName }
                    if (packageTasks.any { it.displayId == holder.displayId }) {
                        pkgState.taskObserved = true
                        pkgState.missingTaskPolls = 0
                        return@pkgLoop
                    }
                    if (packageTasks.isNotEmpty()) {
                        pkgState.missingTaskPolls = 0
                        return@pkgLoop
                    }
                    val graceMs = if (pkgState.taskObserved) 3_000L else 10_000L
                    if (now - pkgState.launchFinishedAtMs < graceMs) {
                        pkgState.missingTaskPolls = 0
                        return@pkgLoop
                    }
                    pkgState.missingTaskPolls++
                    if (pkgState.missingTaskPolls >= 2) {
                        packagesToRemove += holder.slot to pkgState.packageName
                    }
                }
            }
        }
        packagesToRemove.forEach { (slot, pkg) ->
            removePackageFromSlot(slot, pkg, reason = "no_tasks_for_package")
        }
    }

    private fun resolvePackageGroup(context: Context, packageName: String): VirtualDisplayGroup {
        val hints = packageGroupHintsCache.getOrPut(packageName) {
            val pm = context.packageManager
            val appCategory = runCatching {
                pm.getApplicationInfo(packageName, 0).category
            }.getOrDefault(ApplicationInfo.CATEGORY_UNDEFINED)
            PackageGroupHints(
                appCategory = appCategory,
                hasMapsIntent = resolveIntentActivityForPackage(pm, Intent.CATEGORY_APP_MAPS, packageName),
                hasMusicIntent = resolveIntentActivityForPackage(pm, Intent.CATEGORY_APP_MUSIC, packageName),
                hasMediaBrowserService = resolveMediaBrowserServiceForPackage(pm, packageName),
            )
        }
        val configuredMedia = packageName in LauncherAppConfigStore.selectedMediaPackages(context) ||
            packageName == LauncherAppConfigStore.defaultMediaPackage(context)
        return resolveVirtualDisplayGroup(
            packageName = packageName,
            appCategory = hints.appCategory,
            hasMapsCategoryIntent = hints.hasMapsIntent,
            hasMusicCategoryIntent = hints.hasMusicIntent,
            hasMediaBrowserService = hints.hasMediaBrowserService,
            isConfiguredMediaPackage = configuredMedia,
        )
    }

    private fun resolveIntentActivityForPackage(
        pm: PackageManager,
        category: String,
        packageName: String,
    ): Boolean = runCatching {
        val intent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(category)
            setPackage(packageName)
        }
        pm.queryIntentActivities(intent, 0).isNotEmpty()
    }.getOrDefault(false)

    private fun resolveMediaBrowserServiceForPackage(
        pm: PackageManager,
        packageName: String,
    ): Boolean = runCatching {
        val intent = Intent("android.media.browse.MediaBrowserService").apply {
            setPackage(packageName)
        }
        pm.queryIntentServices(intent, 0).isNotEmpty()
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
            val result = runCatching {
                ensureDclwmReady(appCtx)
                ensureSlotDensityDpiBeforeLaunch(appCtx, request.leftSlot, request.left.packageName)
                ensureSlotDensityDpiBeforeLaunch(appCtx, request.rightSlot, request.right.packageName)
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
                ensureSlotDensityDpiBeforeLaunch(appCtx, request.leftSlot, request.left.packageName)
                ensureSlotDensityDpiBeforeLaunch(appCtx, request.rightSlot, request.right.packageName)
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

            var rollbackLeft = false
            var rollbackRight = false
            synchronized(lock) {
                val now = SystemClock.elapsedRealtime()
                val primary = slots.getValue(request.leftSlot)
                val secondary = slots.getValue(request.rightSlot)
                val leftCurrent = primary.pendingLaunch?.token == request.left.token
                val rightCurrent = secondary.pendingLaunch?.token == request.right.token
                if (leftCurrent) {
                    primary.pendingLaunch = null
                    val leftState = primary.packages[request.left.packageName]
                    if (result != null) {
                        leftState?.launchFinishedAtMs = now
                        leftState?.missingTaskPolls = 0
                    } else if (leftState != null && leftState.launchFinishedAtMs == 0L && !leftState.taskObserved) {
                        rollbackLeft = true
                    }
                }
                if (rightCurrent) {
                    secondary.pendingLaunch = null
                    val rightState = secondary.packages[request.right.packageName]
                    if (result != null) {
                        rightState?.launchFinishedAtMs = now
                        rightState?.missingTaskPolls = 0
                    } else if (rightState != null && rightState.launchFinishedAtMs == 0L && !rightState.taskObserved) {
                        rollbackRight = true
                    }
                }
            }
            if (result != null) {
                lastFocusedDisplayId = -1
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
            } else {
                if (rollbackLeft) {
                    removePackageFromSlot(
                        slot = request.leftSlot,
                        packageName = request.left.packageName,
                        reason = "split_launch_failed",
                        onlyIfUnstarted = true,
                    )
                }
                if (rollbackRight) {
                    removePackageFromSlot(
                        slot = request.rightSlot,
                        packageName = request.right.packageName,
                        reason = "split_launch_failed",
                        onlyIfUnstarted = true,
                    )
                }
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
                ensureSlotDensityDpiBeforeLaunch(appCtx, slot, launch.packageName)
                DclwmClient().launchOnDisplay(displayId, launch.packageName, launch.componentName)
                true
            }.recoverCatching { firstErr ->
                Log.w(
                    TAG,
                    "launchOnDisplay initial failed slot=$slot displayId=$displayId pkg=${launch.packageName}: ${firstErr.message}, retrying after Starter.ensure",
                )
                DclwmStarter.ensure(appCtx)
                ensureSlotDensityDpiBeforeLaunch(appCtx, slot, launch.packageName)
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

            var shouldRollbackFailed = false
            synchronized(lock) {
                val holder = slots.getValue(slot)
                if (holder.pendingLaunch?.token == launch.token) {
                    holder.pendingLaunch = null
                    val pkgState = holder.packages[launch.packageName]
                    if (ok) {
                        pkgState?.launchFinishedAtMs = SystemClock.elapsedRealtime()
                        pkgState?.missingTaskPolls = 0
                    } else if (pkgState != null && pkgState.launchFinishedAtMs == 0L && !pkgState.taskObserved) {
                        shouldRollbackFailed = true
                    }
                }
            }
            if (ok) {
                lastFocusedDisplayId = -1
                Log.w(TAG, "launchOnDisplay OK slot=$slot displayId=$displayId pkg=${launch.packageName}")
                DclLogRecorder.log("VD", "launchOnDisplay OK slot=$slot displayId=$displayId pkg=${launch.packageName}")
            } else if (shouldRollbackFailed) {
                removePackageFromSlot(
                    slot = slot,
                    packageName = launch.packageName,
                    reason = "launch_failed",
                    onlyIfUnstarted = true,
                )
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

    private fun ensureSlotDensityDpiBeforeLaunch(
        appCtx: Context,
        slot: VirtualDisplaySlot,
        packageName: String,
    ) {
        val targetDpi = if (packageName.isBlank()) {
            LauncherAppConfigStore.experimentalVirtualDisplayDpi(appCtx)
        } else {
            LauncherAppConfigStore.experimentalVirtualDisplayDpi(appCtx, packageName)
        }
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

internal enum class VirtualDisplayGroup(
    val firstSlot: VirtualDisplaySlot,
    val secondSlot: VirtualDisplaySlot,
) {
    NAVIGATION(VirtualDisplaySlot.PRIMARY, VirtualDisplaySlot.SECONDARY),
    MEDIA(VirtualDisplaySlot.APP_2, VirtualDisplaySlot.APP_3),
    OTHER(VirtualDisplaySlot.APP_4, VirtualDisplaySlot.APP_5);

    val slots: List<VirtualDisplaySlot>
        get() = listOf(firstSlot, secondSlot)

    fun contains(slot: VirtualDisplaySlot): Boolean = slot == firstSlot || slot == secondSlot

    fun otherSlot(slot: VirtualDisplaySlot): VirtualDisplaySlot =
        if (slot == firstSlot) secondSlot else firstSlot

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
    hasMusicCategoryIntent: Boolean = false,
    hasMediaBrowserService: Boolean = false,
    isConfiguredMediaPackage: Boolean = false,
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
    if (appCategory == ApplicationInfo.CATEGORY_VIDEO ||
        appCategory == ApplicationInfo.CATEGORY_AUDIO ||
        hasMusicCategoryIntent ||
        hasMediaBrowserService ||
        isConfiguredMediaPackage ||
        normalized in VIRTUAL_DISPLAY_MEDIA_PACKAGES
    ) {
        return VirtualDisplayGroup.MEDIA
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
    } else if (lastAllocatedSlot == group.firstSlot) {
        group.secondSlot
    } else {
        group.firstSlot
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
): VirtualDisplaySplitAllocation? {
    fun findExistingSlot(packageName: String, preferredGroup: VirtualDisplayGroup): VirtualDisplaySlot? {
        preferredGroup.slots.firstOrNull { slot ->
            packageName in (slotPackages[slot] ?: emptyList())
        }?.let { return it }
        return slotPackages.entries.firstOrNull { (_, pkgs) -> packageName in pkgs }?.key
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
            val neighborSlot = neighborGroup.otherSlot(sharedSlot)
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
        val neighborSlot = neighborGroup.otherSlot(sharedSlot)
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
            excludedSlots = setOf(existingLeft),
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
            excludedSlots = setOf(existingRight),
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
    ) ?: return null
    val rightAlloc = selectVirtualDisplaySlotForGroupSingleLaunch(
        slotPackages = slotPackages,
        lastAllocatedSlot = lastAllocatedByGroup[rightGroup],
        packageName = rightPackage,
        group = rightGroup,
        excludedSlots = setOf(leftAlloc.slot),
    ) ?: return null
    return VirtualDisplaySplitAllocation(
        leftSlot = leftAlloc.slot,
        leftNewlyAllocated = leftAlloc.newlyAllocated,
        rightSlot = rightAlloc.slot,
        rightNewlyAllocated = rightAlloc.newlyAllocated,
    )
}

internal fun virtualDisplayStateAfterPackageRemoved(
    state: VirtualDisplayUiState,
    slot: VirtualDisplaySlot,
    removedPackage: String,
    fallbackPackage: String?,
    revision: Long,
): VirtualDisplayUiState {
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
