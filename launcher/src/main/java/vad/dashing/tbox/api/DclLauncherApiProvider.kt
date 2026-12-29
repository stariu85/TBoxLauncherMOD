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
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import vad.dashing.dclwm.Protocol
import vad.dashing.tbox.assistant.AssistantOrchestrator
import vad.dashing.tbox.assistant.AssistantStatusOverlayWindow
import vad.dashing.tbox.assistant.ExternalLlmQueryResult
import vad.dashing.tbox.assistant.ExternalLlmStatus
import vad.dashing.tbox.ui.LaunchableAppEntry
import vad.dashing.tbox.ui.launcher.LauncherActiveAppTracker
import vad.dashing.tbox.ui.launcher.LauncherAppConfigStore
import vad.dashing.tbox.ui.launcher.LauncherAppLaunchMode
import vad.dashing.tbox.ui.launcher.LauncherCruisePresetController
import vad.dashing.tbox.ui.launcher.LauncherSplitPresetStore
import vad.dashing.tbox.ui.launcher.LauncherVirtualDisplayManager
import vad.dashing.tbox.ui.launcher.launchLauncherAppEmbedded
import vad.dashing.tbox.ui.launcher.launchLauncherAppFreeWindow
import vad.dashing.tbox.ui.launcher.launchLauncherAppFullscreen
import vad.dashing.tbox.ui.launcher.launchLauncherAppFullWidth
import vad.dashing.tbox.ui.launcher.launchSplitPreset
import vad.dashing.tbox.ui.launcher.resolveLaunchIntent
import java.util.concurrent.ConcurrentHashMap

/**
 * ContentProvider implementing DCL Launcher API v4.
 *
 * Authority: `ras.dashing.tbox.launcher.api`
 * Transport: `ContentResolver.call(uri, method, arg, extras)`
 * Allowed callers: `vad.dashing.tbox`, `com.jitur.dashingvoice` (plus own UID).
 *
 * Methods:
 * - `launchApp`: Opens applications in specified mode (`app_area`, `full_width`, or `fullscreen`).
 * - `getSplitPresets`: Returns configured split presets and app availability.
 * - `launchSplitPreset`: Launches a saved split preset by `presetId` or `presetName`.
 * - `getLlmState`: Returns status of the optional local Qwen3 model.
 * - `queryLlm`: Runs single-turn inference on the local Qwen3 model (`text` or `tool_json` mode).
 * - `showAssistantBubble`: Shows or updates the system assistant frosted-glass bubble.
 * - `hideAssistantBubble`: Hides the external assistant bubble owned by the caller.
 * - `getAssistantBubbleState`: Returns visibility, owner and stage of the assistant bubble.
 * - `getUiState` / `getUiChrome`: Returns desktop geometry, panel heights, ADAS bounds, screen mode and Smart ACC state.
 * - `getCapabilities`: Returns launcher API capabilities.
 * - `setSmartAcc` / `setSmartSpeedLimit`: Enables or disables Smart ACC by speed limit signs.
 * - `toggleSmartAcc` / `toggleSmartSpeedLimit`: Toggles Smart ACC on/off.
 * - `getSmartAccState`: Returns detailed Smart ACC status and speed limit info.
 */
class DclLauncherApiProvider : ContentProvider() {

    companion object {
        private const val TAG = "DclLauncherApiProvider"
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
            "getSplitPresets" -> handleGetSplitPresets()
            "launchSplitPreset" -> handleLaunchSplitPreset(arg, extras)
            "getLlmState" -> handleGetLlmState()
            "queryLlm" -> handleQueryLlm(arg, extras)
            "showAssistantBubble" -> handleShowAssistantBubble(arg, extras)
            "hideAssistantBubble" -> handleHideAssistantBubble()
            "getAssistantBubbleState" -> handleGetAssistantBubbleState()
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
        val myUid = Process.myUid()
        if (callingUid == myUid) {
            return
        }

        val ctx = context ?: throw SecurityException("Context is null")
        val packages = ctx.packageManager.getPackagesForUid(callingUid)
        if (!isDclApiCallerAllowed(callingUid, myUid, packages)) {
            throw SecurityException(
                "Calling package (UID $callingUid) is not in allowed packages: " +
                    DCL_API_ALLOWED_CALLER_PACKAGES.joinToString(", "),
            )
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
        if (isDuplicateRequestId(requestId)) {
            Log.d(TAG, "Duplicate launch request ignored for requestId=$requestId")
            return Bundle().apply {
                putString("status", "accepted")
                putString("mode", mode)
                putString("packageName", pkg)
                putString("message", "Duplicate request ignored")
            }
        }

        val appCtx = context?.applicationContext ?: return Bundle().apply {
            putString("status", "error")
            putString("errorCode", "internal")
            putString("message", "Application context is null")
        }

        if (activityClass.isNullOrBlank() && resolveLaunchIntent(appCtx, pkg) == null) {
            return Bundle().apply {
                putString("status", "error")
                putString("errorCode", "app_not_found")
                putString("packageName", pkg)
                putString("message", "No launchable activity found for package: $pkg")
            }
        }

        val forcedFullscreen = LauncherAppConfigStore.isForcedFullscreenPackage(pkg)
        val launchMode = when {
            forcedFullscreen || isFullscreen -> LauncherAppLaunchMode.FULLSCREEN
            isFullWidth -> LauncherAppLaunchMode.FULL_WIDTH
            else -> LauncherAppLaunchMode.EMBEDDED
        }
        val effectiveIsFullscreen = forcedFullscreen || isFullscreen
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
                val effectiveLaunchMode = if (forcedFullscreen) {
                    LauncherAppLaunchMode.FULLSCREEN
                } else {
                    resolveEffectiveApiLaunchMode(
                        requestedMode = launchMode,
                        configuredMode = LauncherAppConfigStore.appLaunchMode(appCtx, pkg),
                    )
                }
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
                    isFullscreen = effectiveIsFullscreen,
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

    private fun handleGetSplitPresets(): Bundle {
        val appCtx = context?.applicationContext ?: return Bundle().apply {
            putString("status", "error")
            putString("errorCode", "internal")
            putString("message", "Application context is null")
        }

        val presets = LauncherSplitPresetStore.loadPresets(appCtx)
        val availabilityCache = mutableMapOf<String, Boolean>()
        fun isAppAvailable(pkg: String): Boolean =
            availabilityCache.getOrPut(pkg) { resolveLaunchIntent(appCtx, pkg) != null }

        val jsonArray = JSONArray()
        val presetBundles = ArrayList<Bundle>(presets.size)
        presets.forEach { preset ->
            val leftAvailable = isAppAvailable(preset.leftPackage)
            val rightAvailable = isAppAvailable(preset.rightPackage)
            val available = leftAvailable && rightAvailable
            jsonArray.put(
                JSONObject()
                    .put("id", preset.id)
                    .put("name", preset.name)
                    .put("leftPackage", preset.leftPackage)
                    .put("rightPackage", preset.rightPackage)
                    .put("leftRatio", preset.leftRatio.toDouble())
                    .put("leftAvailable", leftAvailable)
                    .put("rightAvailable", rightAvailable)
                    .put("available", available),
            )
            presetBundles.add(
                Bundle().apply {
                    putString("id", preset.id)
                    putString("name", preset.name)
                    putString("leftPackage", preset.leftPackage)
                    putString("rightPackage", preset.rightPackage)
                    putFloat("leftRatio", preset.leftRatio)
                    putBoolean("leftAvailable", leftAvailable)
                    putBoolean("rightAvailable", rightAvailable)
                    putBoolean("available", available)
                },
            )
        }

        return Bundle().apply {
            putString("status", "ok")
            putInt("count", presets.size)
            putString("presetsJson", jsonArray.toString())
            putParcelableArrayList("presets", presetBundles)
        }
    }

    private fun handleLaunchSplitPreset(arg: String?, extras: Bundle?): Bundle {
        val appCtx = context?.applicationContext ?: return Bundle().apply {
            putString("status", "error")
            putString("errorCode", "internal")
            putString("message", "Application context is null")
        }

        val presetId = extras?.getString("presetId")?.takeIf { it.isNotBlank() }
            ?: arg?.takeIf { it.isNotBlank() }
        val presetName = extras?.getString("presetName")?.takeIf { it.isNotBlank() }
        val requestId = extras?.getString("requestId")

        val presets = LauncherSplitPresetStore.loadPresets(appCtx)
        val preset = when (val result = findSplitPreset(presets, presetId, presetName)) {
            is SplitPresetLookupResult.Found -> result.preset
            SplitPresetLookupResult.MissingQuery -> return Bundle().apply {
                putString("status", "error")
                putString("errorCode", "invalid_args")
                putString("message", "presetId or presetName parameter is required")
            }
            SplitPresetLookupResult.NotFound -> return Bundle().apply {
                putString("status", "error")
                putString("errorCode", "preset_not_found")
                putString("message", "Split preset not found")
                if (!presetId.isNullOrBlank()) putString("presetId", presetId)
                if (!presetName.isNullOrBlank()) putString("presetName", presetName)
            }
            is SplitPresetLookupResult.Ambiguous -> return Bundle().apply {
                putString("status", "error")
                putString("errorCode", "ambiguous_preset")
                putString("message", "Multiple split presets match '$presetName'")
                putStringArrayList("candidateIds", ArrayList(result.candidates.map { it.id }))
                putStringArrayList("candidateNames", ArrayList(result.candidates.map { it.name }))
            }
        }

        val missingPackages = listOf(preset.leftPackage, preset.rightPackage)
            .distinct()
            .filter { resolveLaunchIntent(appCtx, it) == null }
        if (missingPackages.isNotEmpty()) {
            return Bundle().apply {
                putString("status", "error")
                putString("errorCode", "app_not_found")
                putString("presetId", preset.id)
                putString("presetName", preset.name)
                putString("message", "Missing launchable app(s): ${missingPackages.joinToString(", ")}")
                putStringArrayList("missingPackages", ArrayList(missingPackages))
            }
        }

        if (isDuplicateRequestId(requestId)) {
            Log.d(TAG, "Duplicate split preset launch ignored for requestId=$requestId")
            return Bundle().apply {
                putString("status", "accepted")
                putString("presetId", preset.id)
                putString("presetName", preset.name)
                putString("leftPackage", preset.leftPackage)
                putString("rightPackage", preset.rightPackage)
                putFloat("leftRatio", preset.leftRatio)
                putString("message", "Duplicate request ignored")
            }
        }

        val callingUid = Binder.getCallingUid()
        Log.d(
            TAG,
            "launchSplitPreset id=${preset.id} name=${preset.name} " +
                "left=${preset.leftPackage} right=${preset.rightPackage} callerUid=$callingUid",
        )

        mainHandler.post {
            try {
                val launchCtx = vad.dashing.tbox.LauncherHomeActivityHolder.instance ?: appCtx
                val stubApps = listOf(preset.leftPackage, preset.rightPackage)
                    .distinct()
                    .map { pkg ->
                        LaunchableAppEntry(
                            packageName = pkg,
                            label = pkg.substringAfterLast('.'),
                            icon = null,
                        )
                    }
                launchSplitPreset(launchCtx, preset, stubApps)
                DclUiStateNotifier.notifyUiStateChanged(appCtx, immediate = true)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to launch split preset id=${preset.id}", e)
            }
        }

        return Bundle().apply {
            putString("status", "ok")
            putString("presetId", preset.id)
            putString("presetName", preset.name)
            putString("leftPackage", preset.leftPackage)
            putString("rightPackage", preset.rightPackage)
            putFloat("leftRatio", preset.leftRatio)
        }
    }

    private fun handleGetLlmState(): Bundle {
        val appCtx = context?.applicationContext ?: return Bundle().apply {
            putString("status", "error")
            putString("errorCode", "internal")
            putString("message", "Application context is null")
        }
        return buildLlmStateBundle(AssistantOrchestrator.getExternalLlmStatus(appCtx))
    }

    private fun buildLlmStateBundle(status: ExternalLlmStatus): Bundle = Bundle().apply {
        putString("status", "ok")
        putBoolean("runtimeReady", status.runtimeReady)
        putBoolean("modelFilePresent", status.modelFilePresent)
        putBoolean("modelDownloaded", status.modelDownloaded)
        putBoolean("modelLoaded", status.modelLoaded)
        putBoolean("downloading", status.downloading)
        putBoolean("busy", status.busy)
        putBoolean("safeMode", status.safeMode)
        putString("modelName", status.modelName)
        putLong("modelSizeBytes", status.modelSizeBytes)
        putBoolean("modelIsFineTuned", status.modelIsFineTuned)
    }

    private fun handleQueryLlm(arg: String?, extras: Bundle?): Bundle {
        val appCtx = context?.applicationContext ?: return Bundle().apply {
            putString("status", "error")
            putString("errorCode", "internal")
            putString("message", "Application context is null")
        }

        val prompt = extras?.getString("prompt")?.trim()?.takeIf { it.isNotEmpty() }
            ?: arg?.trim()?.takeIf { it.isNotEmpty() }
            ?: return Bundle().apply {
                putString("status", "error")
                putString("errorCode", "invalid_args")
                putString("message", "prompt parameter is missing or empty")
            }

        val rawMode = extras?.getString("mode")
        val mode = parseDclLlmQueryMode(rawMode) ?: return Bundle().apply {
            putString("status", "error")
            putString("errorCode", "invalid_args")
            putString("message", "Unsupported LLM mode: $rawMode (expected 'text' or 'tool_json')")
        }

        val options = resolveDclLlmQueryOptions(
            mode = mode,
            hasExplicitSystemPrompt = extras?.containsKey("systemPrompt") == true,
            explicitSystemPrompt = extras?.getString("systemPrompt"),
            requestedMaxTokens = if (extras?.containsKey("maxTokens") == true) extras.getInt("maxTokens") else null,
            requestedTimeoutMs = if (extras?.containsKey("timeoutMs") == true) extras.getInt("timeoutMs") else null,
            requestedTemperature = if (extras?.containsKey("temperature") == true) extras.getFloat("temperature") else null,
            requestedTopP = if (extras?.containsKey("topP") == true) extras.getFloat("topP") else null,
            requestedTopK = if (extras?.containsKey("topK") == true) extras.getInt("topK") else null,
            requestedRepeatPenalty = if (extras?.containsKey("repeatPenalty") == true) extras.getFloat("repeatPenalty") else null,
        )
        val autoLoad = if (extras?.containsKey("autoLoad") == true) extras.getBoolean("autoLoad", true) else true
        val requestId = extras?.getString("requestId")

        if (isDuplicateRequestId(requestId)) {
            Log.d(TAG, "Duplicate LLM query ignored for requestId=$requestId")
            return Bundle().apply {
                putString("status", "accepted")
                putString("mode", mode.wireName)
                putString("message", "Duplicate request ignored")
            }
        }

        Log.d(
            TAG,
            "queryLlm mode=${mode.wireName} promptLen=${prompt.length} maxTokens=${options.maxTokens} " +
                "timeoutMs=${options.timeoutMs} autoLoad=$autoLoad callerUid=${Binder.getCallingUid()}",
        )

        val result = runBlocking {
            AssistantOrchestrator.queryLlmExternally(
                context = appCtx,
                prompt = prompt,
                options = options,
                autoLoad = autoLoad,
            )
        }

        return when (result) {
            is ExternalLlmQueryResult.Success -> Bundle().apply {
                putString("status", "ok")
                putString("mode", mode.wireName)
                putString("text", result.text)
                putString("rawOutput", result.text)
                putLong("inferenceMs", result.inferenceMs)
                putLong("loadMs", result.loadMs)
                putString("modelName", result.modelName)
                putBoolean("modelIsFineTuned", true)
                putBoolean("modelLoaded", true)
            }
            ExternalLlmQueryResult.SafeMode -> Bundle().apply {
                putString("status", "error")
                putString("errorCode", "safe_mode")
                putString("message", "Local LLM is unavailable in launcher safe mode")
            }
            is ExternalLlmQueryResult.ModelNotDownloaded -> Bundle().apply {
                putString("status", "error")
                putString("errorCode", "model_not_downloaded")
                putString("message", "Local Qwen model or runtime is not downloaded in launcher settings")
                putBoolean("runtimeReady", result.status.runtimeReady)
                putBoolean("modelFilePresent", result.status.modelFilePresent)
                putBoolean("downloading", result.status.downloading)
                putString("modelName", result.status.modelName)
            }
            is ExternalLlmQueryResult.NotLoaded -> Bundle().apply {
                putString("status", "error")
                putString("errorCode", "llm_not_loaded")
                putString("message", "Local Qwen model is not loaded (pass autoLoad=true to load on demand)")
                putString("modelName", result.status.modelName)
            }
            ExternalLlmQueryResult.Busy -> Bundle().apply {
                putString("status", "error")
                putString("errorCode", "busy")
                putString("message", "Local LLM is busy with another request")
            }
            ExternalLlmQueryResult.Timeout -> Bundle().apply {
                putString("status", "error")
                putString("errorCode", "timeout")
                putString("message", "Local LLM inference timed out after ${options.timeoutMs}ms")
            }
            is ExternalLlmQueryResult.LoadFailed -> Bundle().apply {
                putString("status", "error")
                putString("errorCode", "load_failed")
                putString("message", result.message)
            }
            is ExternalLlmQueryResult.InferenceFailed -> Bundle().apply {
                putString("status", "error")
                putString("errorCode", "inference_failed")
                putString("message", result.message)
            }
        }
    }

    private fun resolveCallerPackageName(): String {
        val appCtx = context?.applicationContext ?: return ""
        val callingUid = Binder.getCallingUid()
        if (callingUid == Process.myUid()) return appCtx.packageName
        val packages = appCtx.packageManager.getPackagesForUid(callingUid) ?: return ""
        return packages.firstOrNull { it in DCL_API_ALLOWED_CALLER_PACKAGES }
            ?: packages.firstOrNull().orEmpty()
    }

    private fun handleShowAssistantBubble(arg: String?, extras: Bundle?): Bundle {
        val appCtx = context?.applicationContext ?: return Bundle().apply {
            putString("status", "error")
            putString("errorCode", "internal")
            putString("message", "Application context is null")
        }

        val rawText = extras?.getString("text")
            ?: extras?.getString("statusText")
            ?: arg
        val text = sanitizeAssistantBubbleText(rawText, BUBBLE_MAX_TEXT_LENGTH)
        if (text.isBlank()) {
            return Bundle().apply {
                putString("status", "error")
                putString("errorCode", "invalid_args")
                putString("message", "text parameter is missing or empty")
            }
        }

        val rawStage = extras?.getString("stage") ?: extras?.getString("state")
        val stage = parseAssistantBubbleStage(rawStage) ?: return Bundle().apply {
            putString("status", "error")
            putString("errorCode", "invalid_args")
            putString("message", "Unsupported bubble stage: $rawStage")
        }

        val transcript = sanitizeAssistantBubbleText(
            extras?.getString("transcript"),
            BUBBLE_MAX_TRANSCRIPT_LENGTH,
        )
        val requestedAutoHideMs = if (extras?.containsKey("autoHideMs") == true) {
            extras.getInt("autoHideMs")
        } else {
            null
        }
        val autoHideMs = resolveAssistantBubbleAutoHideMs(stage, text, requestedAutoHideMs)
        val ownerPackage = resolveCallerPackageName()

        return when (
            val result = AssistantStatusOverlayWindow.showExternal(
                context = appCtx,
                ownerPackage = ownerPackage,
                stage = stage,
                text = text,
                transcript = transcript,
                autoHideMs = autoHideMs,
            )
        ) {
            AssistantStatusOverlayWindow.ExternalBubbleActionResult.Shown -> Bundle().apply {
                putString("status", "ok")
                putBoolean("visible", true)
                putString("stage", assistantStageWireName(stage))
                putString("owner", ownerPackage)
                putInt("autoHideMs", autoHideMs)
            }
            AssistantStatusOverlayWindow.ExternalBubbleActionResult.OverlayPermissionMissing -> Bundle().apply {
                putString("status", "error")
                putString("errorCode", "overlay_permission_missing")
                putString("message", "SYSTEM_ALERT_WINDOW permission is not granted to launcher")
            }
            is AssistantStatusOverlayWindow.ExternalBubbleActionResult.BusyByInternal -> Bundle().apply {
                putString("status", "error")
                putString("errorCode", "busy")
                putString("message", "Assistant bubble is currently used by the built-in assistant")
                putString("stage", assistantStageWireName(result.stage))
            }
            else -> Bundle().apply {
                putString("status", "error")
                putString("errorCode", "internal")
                putString("message", "Unexpected bubble action result")
            }
        }
    }

    private fun handleHideAssistantBubble(): Bundle {
        val callingUid = Binder.getCallingUid()
        val isSelf = callingUid == Process.myUid()
        val ownerPackage = resolveCallerPackageName()

        return when (
            val result = AssistantStatusOverlayWindow.hideExternal(
                ownerPackage = ownerPackage,
                allowAnyOwner = isSelf,
            )
        ) {
            is AssistantStatusOverlayWindow.ExternalBubbleActionResult.Hidden -> Bundle().apply {
                putString("status", "ok")
                putBoolean("hidden", result.wasVisible)
                putBoolean("visible", false)
            }
            is AssistantStatusOverlayWindow.ExternalBubbleActionResult.BusyByOther -> Bundle().apply {
                putString("status", "error")
                putString("errorCode", "busy")
                putString("owner", result.ownerPackage)
                putString("message", "Assistant bubble is owned by ${result.ownerPackage}")
            }
            else -> Bundle().apply {
                putString("status", "error")
                putString("errorCode", "internal")
                putString("message", "Unexpected bubble hide result")
            }
        }
    }

    private fun handleGetAssistantBubbleState(): Bundle {
        val appCtx = context?.applicationContext ?: return Bundle().apply {
            putString("status", "error")
            putString("errorCode", "internal")
            putString("message", "Application context is null")
        }
        val snapshot = AssistantStatusOverlayWindow.getBubbleSnapshot(appCtx)
        return Bundle().apply {
            putString("status", "ok")
            putBoolean("visible", snapshot.visible)
            putBoolean("overlayPermissionGranted", snapshot.overlayPermissionGranted)
            putString("mode", snapshot.mode)
            putString("owner", snapshot.ownerPackage)
            putString("stage", assistantStageWireName(snapshot.stage))
            putBoolean("busyByInternal", snapshot.busyByInternal)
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
            putInt("apiVersion", 4)
            putBoolean("launchFullscreen", true)
            putBoolean("launchAppArea", true)
            putBoolean("launchFullWidth", true)
            putBoolean("splitPresets", true)
            putBoolean("launchSplitPreset", true)
            putBoolean("localLlm", true)
            putBoolean("llmStateQuery", true)
            putBoolean("llmTextQuery", true)
            putBoolean("llmToolJsonQuery", true)
            putBoolean("assistantBubble", true)
            putBoolean("uiStateQuery", true)
            putBoolean("uiStateEvents", true)
            putBoolean("adasPanel", true)
            putBoolean("splitSupported", true)
            putBoolean("smartAccControl", true)
            putBoolean("smartAccBySpeedLimit", true)
            putString("screenModes", "home,single,full_width,fullscreen,split")
        }
    }

    private fun isDuplicateRequestId(requestId: String?): Boolean {
        if (requestId.isNullOrBlank()) return false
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
        if (processedRequestIds.size > MAX_PROCESSED_REQUEST_IDS) {
            evictOldestRequestIds(now)
        }
        return isDuplicate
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
