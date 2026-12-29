package vad.dashing.tbox.ui.launcher

import android.content.Context
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import vad.dashing.tbox.LauncherHomeActivityHolder
import vad.dashing.tbox.LauncherStateStore
import vad.dashing.tbox.LauncherVehicleSettingsActivity
import vad.dashing.tbox.LauncherWindowState
import vad.dashing.tbox.assistant.AssistantTrainingRecorder
import vad.dashing.tbox.assistant.LearnedAction
import vad.dashing.tbox.ui.LaunchableAppEntry

private const val TAG = "LauncherHistory"

sealed interface LaunchedTarget {
    data class SingleApp(
        val packageName: String,
        val activityName: String? = null,
    ) : LaunchedTarget

    data class SplitPreset(
        val presetId: String? = null,
        val leftPackage: String,
        val rightPackage: String,
        val leftRatio: Float = 0.5f,
    ) : LaunchedTarget
}

object LauncherHistoryTracker {
    private const val PREFS = "tbox_launcher_history"
    private const val KEY_HISTORY_JSON = "history_json"
    private const val MAX_HISTORY_SIZE = 10
    private const val SPLIT_PROTECTION_TIMEOUT_MS = 3_500L

    private val ignoredPackages = setOf(
        "vad.dashing.tbox",
        "com.wt.launcher3",
        "com.android.launcher3",
        "com.android.launcherWT",
        "ca.dstudio.atvlauncher",
        "com.android.systemui",
    )

    @OptIn(ExperimentalCoroutinesApi::class)
    private val persistScope = CoroutineScope(SupervisorJob() + LauncherCpuAffinity.lightPollersDispatcher.limitedParallelism(1))

    @Volatile
    private var inMemoryHistory: MutableList<LaunchedTarget>? = null

    @Volatile
    private var lastSplitLaunchMs: Long = 0L

    @Volatile
    private var lastActivePackageName: String? = null

    @Volatile
    private var lastLaunchFromHome: Boolean = false

    fun lastActivePackage(): String? = lastActivePackageName

    fun wasLastLaunchFromHome(): Boolean = lastLaunchFromHome

    internal fun isSameTarget(a: LaunchedTarget, b: LaunchedTarget): Boolean {
        if (a == b) return true
        return when {
            a is LaunchedTarget.SingleApp && b is LaunchedTarget.SingleApp -> {
                a.packageName == b.packageName ||
                    (a.packageName in LAUNCHER_CLIMATE_PACKAGES && b.packageName in LAUNCHER_CLIMATE_PACKAGES)
            }
            a is LaunchedTarget.SplitPreset && b is LaunchedTarget.SplitPreset -> {
                (a.presetId != null && a.presetId == b.presetId) ||
                    (a.leftPackage == b.leftPackage && a.rightPackage == b.rightPackage)
            }
            else -> false
        }
    }

    fun recordLaunch(context: Context, target: LaunchedTarget, isExplicit: Boolean = false) {
        val appCtx = context.applicationContext
        var snapshotToSave: List<LaunchedTarget>? = null
        var recordedTarget: LaunchedTarget? = null
        var historySize = 0
        synchronized(this) {
            when (target) {
                is LaunchedTarget.SingleApp -> {
                    if (target.packageName.isBlank() || target.packageName in ignoredPackages) return
                }
                is LaunchedTarget.SplitPreset -> {
                    if (target.leftPackage.isBlank() || target.rightPackage.isBlank()) return
                }
            }

            val list = getHistoryMutable(appCtx)
            val now = SystemClock.uptimeMillis()
            val updateResult = reduceLaunchHistoryUpdate(
                history = list,
                target = target,
                isExplicit = isExplicit,
                nowUptimeMs = now,
                lastSplitLaunchMs = lastSplitLaunchMs,
                splitProtectionTimeoutMs = SPLIT_PROTECTION_TIMEOUT_MS,
                maxHistorySize = MAX_HISTORY_SIZE,
            )
            if (updateResult == null) {
                if (!isExplicit && target is LaunchedTarget.SingleApp && list.lastOrNull() is LaunchedTarget.SplitPreset) {
                    val lastSplit = list.last() as LaunchedTarget.SplitPreset
                    Log.d(
                        TAG,
                        "Ignored implicit single app launch ${target.packageName} because top is SplitPreset(${lastSplit.leftPackage}, ${lastSplit.rightPackage})",
                    )
                }
                return
            }

            lastLaunchFromHome = LauncherHomeActivityHolder.isResumed
            lastActivePackageName = when (target) {
                is LaunchedTarget.SingleApp -> target.packageName
                is LaunchedTarget.SplitPreset -> target.leftPackage
            }

            if (target is LaunchedTarget.SplitPreset) {
                lastSplitLaunchMs = now
            }

            if (updateResult.modified) {
                list.clear()
                list.addAll(updateResult.updatedHistory)
                snapshotToSave = updateResult.updatedHistory
                recordedTarget = updateResult.recordedTarget
                historySize = list.size
            }
        }
        snapshotToSave?.let { saveHistoryAsync(appCtx, it) }
        recordedTarget?.let {
            Log.d(TAG, "Recorded launch target: $it (isExplicit=$isExplicit, history size=$historySize)")
        }
    }

    @Synchronized
    fun getHistory(context: Context): List<LaunchedTarget> {
        return getHistoryMutable(context).toList()
    }

    private fun getHistoryMutable(context: Context): MutableList<LaunchedTarget> {
        inMemoryHistory?.let { return it }
        val loaded = loadHistory(context).toMutableList()
        inMemoryHistory = loaded
        return loaded
    }

    private fun loadHistory(context: Context): List<LaunchedTarget> {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_HISTORY_JSON, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    when (obj.optString("type")) {
                        "app" -> {
                            val pkg = obj.optString("package")
                            val act = obj.optString("activity").takeIf { !it.isNullOrBlank() }
                            if (pkg.isNotBlank()) {
                                add(LaunchedTarget.SingleApp(pkg, act))
                            }
                        }
                        "split" -> {
                            val left = obj.optString("leftPackage")
                            val right = obj.optString("rightPackage")
                            val ratio = obj.optDouble("leftRatio", 0.5).toFloat().coerceIn(0.2f, 0.8f)
                            val presetId = obj.optString("presetId").takeIf { !it.isNullOrBlank() }
                            if (left.isNotBlank() && right.isNotBlank()) {
                                add(LaunchedTarget.SplitPreset(presetId, left, right, ratio))
                            }
                        }
                    }
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun saveHistoryAsync(context: Context, history: List<LaunchedTarget>) {
        persistScope.launch {
            runCatching {
                val array = JSONArray()
                history.forEach { target ->
                    when (target) {
                        is LaunchedTarget.SingleApp -> {
                            array.put(
                                JSONObject()
                                    .put("type", "app")
                                    .put("package", target.packageName)
                                    .put("activity", target.activityName.orEmpty()),
                            )
                        }
                        is LaunchedTarget.SplitPreset -> {
                            array.put(
                                JSONObject()
                                    .put("type", "split")
                                    .put("presetId", target.presetId.orEmpty())
                                    .put("leftPackage", target.leftPackage)
                                    .put("rightPackage", target.rightPackage)
                                    .put("leftRatio", target.leftRatio.toDouble()),
                            )
                        }
                    }
                }
                context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .edit()
                    .putString(KEY_HISTORY_JSON, array.toString())
                    .apply()
            }
        }
    }

    fun clearHistory(context: Context) {
        val appCtx = context.applicationContext
        synchronized(this) {
            inMemoryHistory = mutableListOf()
            lastActivePackageName = null
            lastLaunchFromHome = false
            lastSplitLaunchMs = 0L
        }
        persistScope.launch {
            runCatching {
                appCtx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .edit()
                    .remove(KEY_HISTORY_JSON)
                    .apply()
            }
        }
        vad.dashing.tbox.LauncherStateStore.clearLastLaunchedApp(appCtx)
        LauncherActiveAppTracker.clearAll()
        FreeformLaunchRegistry.clear()
        Log.w(TAG, "History and last app state cleared on system startup")
    }
}

internal fun isCameraPackage(packageName: String?): Boolean {
    if (packageName.isNullOrBlank()) return false
    val lower = packageName.lowercase()
    return lower.contains("avm") ||
        lower.contains("camera") ||
        lower.contains("car360") ||
        lower.contains("quanjing") ||
        lower == "com.wt.car360"
}

internal fun isCameraTarget(target: LaunchedTarget?): Boolean {
    if (target == null) return false
    return when (target) {
        is LaunchedTarget.SingleApp -> isCameraPackage(target.packageName)
        is LaunchedTarget.SplitPreset -> isCameraPackage(target.leftPackage) || isCameraPackage(target.rightPackage)
    }
}

internal data class LaunchHistoryUpdateResult(
    val updatedHistory: List<LaunchedTarget>,
    val recordedTarget: LaunchedTarget?,
    val modified: Boolean,
)

internal fun reduceLaunchHistoryUpdate(
    history: List<LaunchedTarget>,
    target: LaunchedTarget,
    isExplicit: Boolean,
    nowUptimeMs: Long,
    lastSplitLaunchMs: Long,
    splitProtectionTimeoutMs: Long = 3_500L,
    maxHistorySize: Int = 10,
): LaunchHistoryUpdateResult? {
    val last = history.lastOrNull()
    if (!isExplicit && target is LaunchedTarget.SingleApp) {
        val isSplitProtected = (nowUptimeMs - lastSplitLaunchMs) < splitProtectionTimeoutMs
        if (last is LaunchedTarget.SplitPreset) {
            if (target.packageName == last.leftPackage || target.packageName == last.rightPackage) {
                return null
            }
            if (isSplitProtected) {
                return null
            }
        }
    }

    if (last != null && LauncherHistoryTracker.isSameTarget(last, target)) {
        if (target is LaunchedTarget.SingleApp && last is LaunchedTarget.SingleApp &&
            !target.activityName.isNullOrBlank() && last.activityName.isNullOrBlank()
        ) {
            val updated = history.toMutableList()
            updated[updated.lastIndex] = target
            return LaunchHistoryUpdateResult(
                updatedHistory = updated,
                recordedTarget = null,
                modified = true,
            )
        }
        return LaunchHistoryUpdateResult(
            updatedHistory = history,
            recordedTarget = null,
            modified = false,
        )
    }

    val effectiveTarget = if (target is LaunchedTarget.SingleApp && target.activityName.isNullOrBlank()) {
        val existingActivity = (
            history.firstOrNull { LauncherHistoryTracker.isSameTarget(it, target) } as? LaunchedTarget.SingleApp
            )?.activityName
        if (!existingActivity.isNullOrBlank()) {
            target.copy(activityName = existingActivity)
        } else {
            target
        }
    } else {
        target
    }

    val updated = history
        .filterNot { LauncherHistoryTracker.isSameTarget(it, target) }
        .toMutableList()
    updated.add(effectiveTarget)
    while (updated.size > maxHistorySize) {
        updated.removeAt(0)
    }
    return LaunchHistoryUpdateResult(
        updatedHistory = updated,
        recordedTarget = effectiveTarget,
        modified = true,
    )
}

internal fun selectPreviousLaunchTarget(
    history: List<LaunchedTarget>,
    currentTarget: LaunchedTarget?,
    isHomeActive: Boolean,
): LaunchedTarget? {
    if (history.isEmpty()) return null
    if (isHomeActive) return history.last()
    val current = currentTarget ?: history.last()
    return history.lastOrNull { !LauncherHistoryTracker.isSameTarget(it, current) }
        ?: if (history.size >= 2) history[history.size - 2] else history.last()
}

internal data class UndoLaunchResolutionState(
    val isHomeActive: Boolean,
    val currentTarget: LaunchedTarget?,
)

private fun isSamePackageOrClimate(a: String, b: String): Boolean =
    a == b || (a in LAUNCHER_CLIMATE_PACKAGES && b in LAUNCHER_CLIMATE_PACKAGES)

internal fun resolveAvailableUndoTarget(
    target: LaunchedTarget,
    oneAppPerDisplay: Boolean,
    activeFullscreenPackage: String?,
    isFullscreenPackage: (String) -> Boolean,
    resolveVirtualDisplayTarget: (LaunchedTarget) -> LaunchedTarget?,
): LaunchedTarget? {
    if (!oneAppPerDisplay) return target
    if (target is LaunchedTarget.SingleApp) {
        val isActiveFullscreen = !activeFullscreenPackage.isNullOrBlank() &&
            isSamePackageOrClimate(target.packageName, activeFullscreenPackage)
        if (isActiveFullscreen || isFullscreenPackage(target.packageName)) {
            return target
        }
    }
    return resolveVirtualDisplayTarget(target)
}

internal fun resolveUndoLaunchState(
    settingsWereOpen: Boolean,
    oneAppPerDisplay: Boolean,
    hasVisibleVirtualDisplays: Boolean,
    visibleVirtualDisplayTarget: LaunchedTarget?,
    activeFullscreenPackage: String?,
    hasActiveTrackedApp: Boolean,
    fallbackCurrentTarget: LaunchedTarget?,
): UndoLaunchResolutionState {
    val activeFullscreenTarget = activeFullscreenPackage
        ?.takeIf { it.isNotBlank() }
        ?.let { LaunchedTarget.SingleApp(it) }
    val isHomeActive = settingsWereOpen || if (oneAppPerDisplay) {
        !hasVisibleVirtualDisplays && activeFullscreenTarget == null
    } else {
        !hasActiveTrackedApp && !hasVisibleVirtualDisplays
    }
    val currentTarget = when {
        activeFullscreenTarget != null -> activeFullscreenTarget
        oneAppPerDisplay -> visibleVirtualDisplayTarget
        else -> visibleVirtualDisplayTarget ?: fallbackCurrentTarget
    }
    return UndoLaunchResolutionState(
        isHomeActive = isHomeActive,
        currentTarget = currentTarget,
    )
}

/**
 * Executes the Return / Undo launch button behavior:
 * - If on Home screen or Launcher Settings: closes settings, launches the last launched app or split preset.
 * - If currently inside an app: launches the previous launched app or split preset.
 */
internal fun performUndoLaunch(context: Context, source: String = "unknown") {
    if (AssistantTrainingRecorder.isRecording) {
        AssistantTrainingRecorder.record(
            LearnedAction.NavAction(LearnedAction.NAV_UNDO_APP),
        )
    }
    LauncherCar3DModelTrigger.notifyPreviousAppPressed()
    val stateBefore = LauncherNavLogger.captureCurrentState(context)
    LauncherRightPanelOverlayWindow.hide()
    val settingsWereOpen = LauncherVehicleSettingsUiState.open ||
        LauncherVehicleSettingsOverlayWindow.isShowing() ||
        LauncherNewSettingsOverlayWindow.isShowing() ||
        LauncherVehicleSettingsActivity.isOpen()

    val closedList = mutableListOf<String>()
    if (LauncherTopShadeWindow.isShowing()) {
        LauncherTopShadeWindow.hide()
        closedList += "TopShade"
    }
    if (settingsWereOpen) {
        closeVehicleSettingsOverlay(context, restoreHiddenApps = false)
        closedList += "VehicleSettings"
    }
    if (LauncherDialerOverlayWindow.isShowing()) {
        LauncherDialerOverlayWindow.hide(restoreHiddenApps = false)
        closedList += "DialerOverlay"
    }

    val oneAppPerDisplay = LauncherVirtualDisplayManager.isOneAppPerDisplayEnabled(context)
    val hasVisibleVirtualDisplays = LauncherVirtualDisplayManager.hasVisibleDisplays()
    val activeFullscreenPackage = if (
        LauncherActiveAppTracker.isFullscreen() ||
        (LauncherWindowState.hiddenForExternalApp && !hasVisibleVirtualDisplays)
    ) {
        LauncherActiveAppTracker.activeAppPackage()?.takeIf { it.isNotBlank() }
    } else {
        null
    }
    val history = LauncherHistoryTracker.getHistory(context)
    val availableHistory = if (oneAppPerDisplay) {
        history.mapNotNull { target ->
            resolveAvailableUndoTarget(
                target = target,
                oneAppPerDisplay = true,
                activeFullscreenPackage = activeFullscreenPackage,
                isFullscreenPackage = { pkg -> LauncherAppConfigStore.isFullscreenLaunch(context, pkg) },
                resolveVirtualDisplayTarget = LauncherVirtualDisplayManager::availableTarget,
            )
        }
    } else {
        history
    }
    if (availableHistory.isEmpty()) {
        val lastPkg = LauncherStateStore.lastLaunchedAppPackage(context)
        val allowLastPkgFallback = lastPkg.isNotBlank() && (
            !oneAppPerDisplay ||
                LauncherAppConfigStore.isFullscreenLaunch(context, lastPkg)
            )
        if (history.isEmpty() && allowLastPkgFallback) {
            LauncherNavLogger.logNavAction(
                action = "PREVIOUS_APP",
                source = source,
                stateBefore = stateBefore,
                decision = "History list empty -> falling back to stored lastLaunchedAppPackage=$lastPkg",
                result = "Launching $lastPkg",
            )
            launchLauncherApp(context, lastPkg)
        } else {
            LauncherNavLogger.logNavError(
                action = "PREVIOUS_APP",
                source = source,
                reason = if (oneAppPerDisplay) {
                    "No live VirtualDisplay targets available"
                } else {
                    "No history available and no stored lastLaunchedAppPackage found"
                },
                state = stateBefore,
            )
        }
        return
    }

    val resolvedState = resolveUndoLaunchState(
        settingsWereOpen = settingsWereOpen,
        oneAppPerDisplay = oneAppPerDisplay,
        hasVisibleVirtualDisplays = hasVisibleVirtualDisplays,
        visibleVirtualDisplayTarget = if (oneAppPerDisplay || hasVisibleVirtualDisplays) {
            LauncherVirtualDisplayManager.visibleTarget()
        } else {
            null
        },
        activeFullscreenPackage = activeFullscreenPackage,
        hasActiveTrackedApp = LauncherActiveAppTracker.hasActiveApp(),
        fallbackCurrentTarget = availableHistory.lastOrNull(),
    )
    val isHomeActive = resolvedState.isHomeActive
    val currentTarget = resolvedState.currentTarget
    val targetToLaunch = selectPreviousLaunchTarget(
        history = availableHistory,
        currentTarget = currentTarget,
        isHomeActive = isHomeActive,
    ) ?: return

    Log.d(TAG, "performUndoLaunch isHomeActive=$isHomeActive currentTarget=$currentTarget targetToLaunch=$targetToLaunch historySize=${availableHistory.size} source=$source")
    LauncherNavLogger.logNavAction(
        action = "PREVIOUS_APP",
        source = source,
        stateBefore = stateBefore,
        decision = "isHomeActive=$isHomeActive, currentTarget=$currentTarget, closedOverlays=[${closedList.joinToString()}], selected targetToLaunch=$targetToLaunch from history(size=${availableHistory.size})",
        result = "Launching target",
    )
    runCatching {
        launchTarget(context, targetToLaunch)
    }.onFailure {
        LauncherNavLogger.logNavError("PREVIOUS_APP", source, "Failed launching previous app target=$targetToLaunch", it, stateBefore)
    }
}

internal fun launchTarget(context: Context, target: LaunchedTarget) {
    when (target) {
        is LaunchedTarget.SingleApp -> {
            if (target.packageName in LAUNCHER_CLIMATE_PACKAGES) {
                launchClimateApp(context)
            } else {
                launchLauncherApp(context, target.packageName, target.activityName)
            }
        }
        is LaunchedTarget.SplitPreset -> {
            val savedPreset = target.presetId?.let { pid ->
                LauncherSplitPresetStore.loadPresets(context).firstOrNull { it.id == pid }
            }
            val leftPkg = savedPreset?.leftPackage ?: target.leftPackage
            val rightPkg = savedPreset?.rightPackage ?: target.rightPackage
            val ratio = savedPreset?.leftRatio ?: target.leftRatio

            val leftApp = LaunchableAppEntry(leftPkg, leftPkg, null, null)
            val rightApp = LaunchableAppEntry(rightPkg, rightPkg, null, null)
            launchSplitApps(
                context = context,
                left = leftApp,
                right = rightApp,
                leftRatio = ratio,
            )
        }
    }
}
