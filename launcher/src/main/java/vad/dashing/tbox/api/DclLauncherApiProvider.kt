package vad.dashing.tbox.api

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.util.Log
import vad.dashing.dclwm.Protocol
import vad.dashing.tbox.ui.launcher.LauncherActiveAppTracker
import vad.dashing.tbox.ui.launcher.LauncherAppConfigStore
import vad.dashing.tbox.ui.launcher.LauncherAppLaunchMode
import vad.dashing.tbox.ui.launcher.LauncherCruisePresetController
import vad.dashing.tbox.ui.launcher.LauncherVirtualDisplayManager
import vad.dashing.tbox.ui.launcher.launchLauncherAppEmbedded
import vad.dashing.tbox.ui.launcher.launchLauncherAppFreeWindow
import vad.dashing.tbox.ui.launcher.launchLauncherAppFullscreen
import vad.dashing.tbox.ui.launcher.launchLauncherAppFullWidth
import java.util.concurrent.ConcurrentHashMap

/**
 * ContentProvider implementing DCL LAUNCHER API FOR VENDOR RU v1.2 spec.
 *
 * Authority: `ras.dashing.tbox.launcher.api`
 * Transport: `ContentResolver.call(uri, method, arg, extras)`
 *
 * Methods:
 * - `launchApp`: Opens applications in specified mode (`fullscreen` or `app_area`).
 * - `getUiState` / `getUiChrome`: Returns desktop geometry, panel heights, ADAS bounds, screen mode and Smart ACC state.
 * - `getCapabilities`: Returns launcher API capabilities.
 * - `setSmartAcc` / `setSmartSpeedLimit`: Enables or disables Smart ACC by speed limit signs.
 * - `toggleSmartAcc` / `toggleSmartSpeedLimit`: Toggles Smart ACC on/off.
 * - `getSmartAccState`: Returns detailed Smart ACC status and speed limit info.
 */
class DclLauncherApiProvider : ContentProvider() {

    companion object {
        private const val TAG = "DclLauncherApiProvider"
        private const val TARGET_PACKAGE = "vad.dashing.tbox"
        private val mainHandler = Handler(Looper.getMainLooper())
        private val smartAccLock = Any()
        private val processedRequestIds = ConcurrentHashMap<String, Long>()
        private const val REQUEST_ID_EXPIRE_MS = 2000L
        private const val MAX_PROCESSED_REQUEST_IDS = 256
    }

    override fun onCreate(): Boolean = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        if (method == Protocol.VD_PROVIDER_METHOD) {
            return handleRegisterVdAgent(extras)
        }

        try {
            checkCallingPermission()
        } catch (e: SecurityException) {
            Log.w(TAG, "Access denied for caller: ${e.message}")
            return Bundle().apply {
                putString("status", "error")
                putString("errorCode", "forbidden")
                putString("message", e.message.orEmpty())
            }
        }

        return when (method) {
            "launchApp" -> handleLaunchApp(arg, extras)
            "getUiState", "getUiChrome" -> handleGetUiState()
            "getCapabilities" -> handleGetCapabilities()
            "setSmartAcc", "setSmartSpeedLimit" -> handleSetSmartAcc(arg, extras)
            "toggleSmartAcc", "toggleSmartSpeedLimit" -> handleToggleSmartAcc()
            "getSmartAccState", "getSmartSpeedLimitState" -> handleGetSmartAccState()
            else -> Bundle().apply {
                putString("status", "error")
                putString("errorCode", "unsupported")
                putString("message", "Unsupported method: $method")
            }
        }
    }

    private fun handleRegisterVdAgent(extras: Bundle?): Bundle {
        val callingUid = Binder.getCallingUid()
        if (callingUid != Process.SYSTEM_UID && callingUid != 0 && callingUid != Process.myUid()) {
            Log.w(TAG, "Unauthorized registerVdAgent caller uid=$callingUid")
            return Bundle().apply {
                putString("status", "error")
                putString("errorCode", "forbidden")
                putString("message", "Unauthorized uid=$callingUid")
            }
        }
        val binder = extras?.getBinder("vd_binder")
        val version = extras?.getInt("version", 0) ?: 0
        if (binder == null) {
            return Bundle().apply {
                putString("status", "error")
                putString("errorCode", "invalid_args")
                putString("message", "Missing vd_binder")
            }
        }
        LauncherVirtualDisplayManager.onVdBinderRegistered(binder, version)
        return Bundle().apply {
            putString("status", "ok")
            putInt("version", version)
        }
    }

    private fun checkCallingPermission() {
        val callingUid = Binder.getCallingUid()
        if (callingUid == Process.myUid()) {
            return
        }

        val ctx = context ?: throw SecurityException("Context is null")
        val packages = ctx.packageManager.getPackagesForUid(callingUid)
        if (packages == null || !packages.contains(TARGET_PACKAGE)) {
            throw SecurityException("Calling package (UID $callingUid) is not $TARGET_PACKAGE")
        }
    }

    private fun handleLaunchApp(arg: String?, extras: Bundle?): Bundle {
        val pkg = extras?.getString("packageName")
            ?.takeIf { it.isNotBlank() }
            ?: arg?.takeIf { it.isNotBlank() }

        if (pkg.isNullOrBlank()) {
            return Bundle().apply {
                putString("status", "error")
                putString("errorCode", "invalid_args")
                putString("message", "packageName parameter is missing or empty")
            }
        }

        val mode = extras?.getString("mode") ?: "app_area"
        val activityClass = extras?.getString("activityClass")
        val requestId = extras?.getString("requestId")

        val isFullscreen = mode.equals("fullscreen", ignoreCase = true)
        val isFullWidth = mode.equals("full_width", ignoreCase = true) ||
            mode.equals("fullwidth", ignoreCase = true) ||
            mode.equals("full_width_no_adas", ignoreCase = true) ||
            mode.equals("no_adas", ignoreCase = true)

        // Idempotency check
        if (!requestId.isNullOrBlank()) {
            val now = System.currentTimeMillis()
            if (processedRequestIds.size >= MAX_PROCESSED_REQUEST_IDS) {
                cleanExpiredRequestIds(now)
            }
            var isDuplicate = false
            processedRequestIds.compute(requestId) { _, prevTime ->
                if (prevTime != null && (now - prevTime) < REQUEST_ID_EXPIRE_MS) {
                    isDuplicate = true
                    prevTime
                } else {
                    now
                }
            }
            if (isDuplicate) {
                Log.d(TAG, "Duplicate launch request ignored for requestId=$requestId")
                return Bundle().apply {
                    putString("status", "accepted")
                    putString("mode", mode)
                    putString("packageName", pkg)
                    putString("message", "Duplicate request ignored")
                }
            }
            if (processedRequestIds.size > MAX_PROCESSED_REQUEST_IDS) {
                evictOldestRequestIds(now)
            }
        }

        val appCtx = context?.applicationContext ?: return Bundle().apply {
            putString("status", "error")
            putString("errorCode", "internal")
            putString("message", "Application context is null")
        }

        val launchMode = when {
            isFullscreen -> LauncherAppLaunchMode.FULLSCREEN
            isFullWidth -> LauncherAppLaunchMode.FULL_WIDTH
            else -> LauncherAppLaunchMode.EMBEDDED
        }
        val callingUid = Binder.getCallingUid()
        Log.d(TAG, "launchApp pkg=$pkg mode=$mode activity=$activityClass callerUid=$callingUid")

        fun shouldPreserveSplit(): Boolean {
            val vdState = resolveDclVirtualDisplayApiState(
                virtualDisplayModeEffective = LauncherVirtualDisplayManager.isVirtualDisplayModeEffective(appCtx),
                state = LauncherVirtualDisplayManager.uiState.value,
            )
            return shouldPreserveVirtualDisplaySplit(pkg, launchMode, vdState)
        }

        fun shouldPreserveFullWidth(): Boolean = shouldPreserveActiveFullWidth(
            packageName = pkg,
            launchMode = launchMode,
            virtualDisplayModeEffective = LauncherVirtualDisplayManager.isVirtualDisplayModeEffective(appCtx),
            vdState = LauncherVirtualDisplayManager.uiState.value,
            activeAppPackage = LauncherActiveAppTracker.activeAppPackage(),
            activeLaunchMode = LauncherActiveAppTracker.launchMode(),
        )

        if (shouldPreserveSplit()) {
            Log.d(TAG, "Ignored app_area launch for split participant $pkg callerUid=$callingUid")
            return Bundle().apply {
                putString("status", "ok")
                putString("mode", mode)
                putString("packageName", pkg)
                putBoolean("ignored", true)
                putString("reason", "already_in_split")
                putString("screenMode", "split")
            }
        }

        if (shouldPreserveFullWidth()) {
            Log.d(TAG, "Ignored app_area launch for full_width app $pkg callerUid=$callingUid")
            return Bundle().apply {
                putString("status", "ok")
                putString("mode", mode)
                putString("packageName", pkg)
                putBoolean("ignored", true)
                putString("reason", "already_in_full_width")
                putString("screenMode", "full_width")
            }
        }

        mainHandler.post {
            try {
                if (shouldPreserveSplit()) {
                    Log.d(TAG, "Ignored delayed app_area launch for split participant $pkg")
                    return@post
                }
                if (shouldPreserveFullWidth()) {
                    Log.d(TAG, "Ignored delayed app_area launch for full_width app $pkg")
                    return@post
                }
                val effectiveLaunchMode = resolveEffectiveApiLaunchMode(
                    requestedMode = launchMode,
                    configuredMode = LauncherAppConfigStore.appLaunchMode(appCtx, pkg),
                )
                val launchCtx = vad.dashing.tbox.LauncherHomeActivityHolder.instance ?: appCtx
                when (effectiveLaunchMode) {
                    LauncherAppLaunchMode.FULLSCREEN -> launchLauncherAppFullscreen(launchCtx, pkg, activityClass)
                    LauncherAppLaunchMode.FULL_WIDTH -> launchLauncherAppFullWidth(launchCtx, pkg, activityClass)
                    LauncherAppLaunchMode.FREE_WINDOW -> launchLauncherAppFreeWindow(launchCtx, pkg, activityClass)
                    LauncherAppLaunchMode.EMBEDDED -> launchLauncherAppEmbedded(launchCtx, pkg, activityClass)
                }
                LauncherActiveAppTracker.onAppLaunched(
                    packageName = pkg,
                    topActivityClass = activityClass,
                    isFullscreen = isFullscreen,
                    launchMode = effectiveLaunchMode,
                )
                DclUiStateNotifier.notifyUiStateChanged(appCtx, immediate = true)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to launch app $pkg in mode $mode", e)
            }
        }

        return Bundle().apply {
            putString("status", "ok")
            putString("mode", mode)
            putString("packageName", pkg)
        }
    }

    private fun handleGetUiState(): Bundle {
        val ctx = context?.applicationContext
        return DclUiStateNotifier.getUiState(ctx)
    }

    private fun handleSetSmartAcc(arg: String?, extras: Bundle?): Bundle {
        val appCtx = context?.applicationContext ?: return Bundle().apply {
            putString("status", "error")
            putString("errorCode", "internal")
            putString("message", "Application context is null")
        }

        val enabled = when {
            extras?.containsKey("enabled") == true -> extras.getBoolean("enabled")
            extras?.containsKey("active") == true -> extras.getBoolean("active")
            arg != null -> arg.equals("true", ignoreCase = true) || arg == "1" || arg.equals("on", ignoreCase = true) || arg.equals("enable", ignoreCase = true)
            else -> true
        }

        val targetSpeed = extras?.getInt("targetSpeed")?.takeIf { it in 30..160 }
        val hasExplicitConfigEnabled = extras?.containsKey("configEnabled") == true
        val explicitConfigEnabled = if (hasExplicitConfigEnabled) extras!!.getBoolean("configEnabled") else false
        val disableSetting = extras?.getBoolean("disableSetting") == true || arg == "disable_setting"

        val resultingConfigEnabled: Boolean
        synchronized(smartAccLock) {
            if (hasExplicitConfigEnabled) {
                LauncherAppConfigStore.setAdasAccBySpeedLimitEnabled(appCtx, explicitConfigEnabled)
            }
            if (enabled) {
                LauncherAppConfigStore.setAdasAccBySpeedLimitEnabled(appCtx, true)
                LauncherCruisePresetController.setSmartSpeedLimitActive(true)
            } else {
                LauncherCruisePresetController.setSmartSpeedLimitActive(false)
                if (disableSetting) {
                    LauncherAppConfigStore.setAdasAccBySpeedLimitEnabled(appCtx, false)
                }
            }
            resultingConfigEnabled = LauncherAppConfigStore.adasAccBySpeedLimitEnabled(appCtx)
        }

        mainHandler.post {
            try {
                if (enabled) {
                    if (targetSpeed != null) {
                        LauncherCruisePresetController.applySpeedLimitPreset(appCtx, targetSpeed)
                    } else {
                        val limit = LauncherCruisePresetController.currentEffectiveSpeedLimit(appCtx)
                        val offset = LauncherAppConfigStore.adasAccSpeedOffset(appCtx)
                        if (limit != null) {
                            LauncherCruisePresetController.applySpeedLimitPreset(appCtx, limit + offset)
                        }
                    }
                }
                DclUiStateNotifier.notifyUiStateChanged(appCtx, immediate = true)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to set smart ACC state to $enabled", e)
            }
        }

        return Bundle().apply {
            putString("status", "ok")
            putBoolean("requestedEnabled", enabled)
            putBoolean("smartAccActive", enabled)
            putBoolean("smartAccConfigEnabled", resultingConfigEnabled)
        }
    }

    private fun handleToggleSmartAcc(): Bundle {
        val appCtx = context?.applicationContext ?: return Bundle().apply {
            putString("status", "error")
            putString("errorCode", "internal")
            putString("message", "Application context is null")
        }

        val willBeActive: Boolean
        val resultingConfigEnabled: Boolean
        synchronized(smartAccLock) {
            val wasActive = LauncherCruisePresetController.isSmartSpeedLimitActive.value
            willBeActive = !wasActive
            if (willBeActive) {
                LauncherAppConfigStore.setAdasAccBySpeedLimitEnabled(appCtx, true)
                LauncherCruisePresetController.setSmartSpeedLimitActive(true)
            } else {
                LauncherCruisePresetController.setSmartSpeedLimitActive(false)
            }
            resultingConfigEnabled = LauncherAppConfigStore.adasAccBySpeedLimitEnabled(appCtx)
        }

        mainHandler.post {
            try {
                if (willBeActive) {
                    val limit = LauncherCruisePresetController.currentEffectiveSpeedLimit(appCtx)
                    val offset = LauncherAppConfigStore.adasAccSpeedOffset(appCtx)
                    if (limit != null) {
                        LauncherCruisePresetController.applySpeedLimitPreset(appCtx, limit + offset)
                    }
                }
                DclUiStateNotifier.notifyUiStateChanged(appCtx, immediate = true)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to toggle smart ACC state", e)
            }
        }

        return Bundle().apply {
            putString("status", "ok")
            putBoolean("smartAccActive", willBeActive)
            putBoolean("smartAccConfigEnabled", resultingConfigEnabled)
        }
    }

    private fun handleGetSmartAccState(): Bundle {
        val appCtx = context?.applicationContext ?: return Bundle().apply {
            putString("status", "error")
            putString("errorCode", "internal")
            putString("message", "Application context is null")
        }

        val limit = LauncherCruisePresetController.currentEffectiveSpeedLimit(appCtx)
        val offset = LauncherAppConfigStore.adasAccSpeedOffset(appCtx)
        val isSmartActive = LauncherCruisePresetController.isSmartSpeedLimitActive.value
        val configEnabled = LauncherAppConfigStore.adasAccBySpeedLimitEnabled(appCtx)
        val cruiseState = LauncherCruisePresetController.accCruiseState.value.name

        return Bundle().apply {
            putString("status", "ok")
            putBoolean("smartAccActive", isSmartActive)
            putBoolean("isSmartAccActive", isSmartActive)
            putBoolean("smartAccConfigEnabled", configEnabled)
            putBoolean("adasAccBySpeedLimitEnabled", configEnabled)
            putInt("adasAccSpeedOffset", offset)
            putString("cruiseState", cruiseState)
            if (limit != null) {
                putInt("effectiveSpeedLimit", limit)
                putInt("targetSpeed", limit + offset)
            }
        }
    }

    private fun handleGetCapabilities(): Bundle {
        return Bundle().apply {
            putString("status", "ok")
            putInt("apiVersion", 1)
            putBoolean("launchFullscreen", true)
            putBoolean("launchAppArea", true)
            putBoolean("launchFullWidth", true)
            putBoolean("uiStateQuery", true)
            putBoolean("uiStateEvents", true)
            putBoolean("adasPanel", true)
            putBoolean("splitSupported", true)
            putBoolean("smartAccControl", true)
            putBoolean("smartAccBySpeedLimit", true)
            putString("screenModes", "home,single,full_width,fullscreen,split")
        }
    }

    private fun cleanExpiredRequestIds(now: Long = System.currentTimeMillis()) {
        val iterator = processedRequestIds.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            if (now - entry.value >= REQUEST_ID_EXPIRE_MS) {
                iterator.remove()
            }
        }
    }

    private fun evictOldestRequestIds(now: Long) {
        cleanExpiredRequestIds(now)
        val overflow = processedRequestIds.size - MAX_PROCESSED_REQUEST_IDS
        if (overflow <= 0) return
        processedRequestIds.entries
            .sortedBy { it.value }
            .take(overflow)
            .forEach { processedRequestIds.remove(it.key, it.value) }
    }

    override fun query(uri: Uri, p1: Array<out String>?, p2: String?, p3: Array<out String>?, p4: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
}
