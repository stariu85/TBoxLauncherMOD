package vad.dashing.tbox.api

import vad.dashing.tbox.assistant.AssistantStage
import vad.dashing.tbox.ui.launcher.LauncherSplitPreset
import java.util.Locale

internal val DCL_API_ALLOWED_CALLER_PACKAGES = setOf(
    "vad.dashing.tbox",
    "com.jitur.dashingvoice",
)

internal fun isDclApiCallerAllowed(
    callingUid: Int,
    myUid: Int,
    callerPackages: Array<String>?,
    allowedPackages: Set<String> = DCL_API_ALLOWED_CALLER_PACKAGES,
): Boolean {
    if (callingUid == myUid) return true
    return callerPackages?.any { it in allowedPackages } == true
}

internal sealed interface SplitPresetLookupResult {
    data class Found(val preset: LauncherSplitPreset) : SplitPresetLookupResult
    data object MissingQuery : SplitPresetLookupResult
    data object NotFound : SplitPresetLookupResult
    data class Ambiguous(val candidates: List<LauncherSplitPreset>) : SplitPresetLookupResult
}

internal fun normalizeSplitPresetQuery(raw: String): String =
    raw.trim()
        .lowercase(Locale.ROOT)
        .replace('ё', 'е')
        .replace(Regex("\\s+"), " ")

/**
 * Resolves a split preset by exact [presetId] first, otherwise by normalized [presetName]
 * (exact match first, then unique substring match).
 */
internal fun findSplitPreset(
    presets: List<LauncherSplitPreset>,
    presetId: String?,
    presetName: String?,
): SplitPresetLookupResult {
    val id = presetId?.trim()?.takeIf { it.isNotEmpty() }
    if (id != null) {
        val byId = presets.firstOrNull { it.id == id }
        return if (byId != null) {
            SplitPresetLookupResult.Found(byId)
        } else {
            SplitPresetLookupResult.NotFound
        }
    }

    val rawName = presetName?.trim()?.takeIf { it.isNotEmpty() }
        ?: return SplitPresetLookupResult.MissingQuery
    val query = normalizeSplitPresetQuery(rawName)

    val exactMatches = presets.filter { normalizeSplitPresetQuery(it.name) == query }
    when {
        exactMatches.size == 1 -> return SplitPresetLookupResult.Found(exactMatches.first())
        exactMatches.size > 1 -> return SplitPresetLookupResult.Ambiguous(exactMatches)
    }

    val partialMatches = presets.filter { normalizeSplitPresetQuery(it.name).contains(query) }
    return when {
        partialMatches.size == 1 -> SplitPresetLookupResult.Found(partialMatches.first())
        partialMatches.size > 1 -> SplitPresetLookupResult.Ambiguous(partialMatches)
        else -> SplitPresetLookupResult.NotFound
    }
}

internal enum class DclLlmQueryMode(val wireName: String) {
    TEXT("text"),
    TOOL_JSON("tool_json"),
}

internal data class DclLlmQueryOptions(
    val mode: DclLlmQueryMode,
    val systemPrompt: String?,
    val maxTokens: Int,
    val timeoutMs: Int,
    val temperature: Float,
    val topP: Float,
    val topK: Int,
    val repeatPenalty: Float,
)

internal const val DEFAULT_EXTERNAL_LLM_SYSTEM_PROMPT =
    "Ты полезный голосовой ассистент. Отвечай кратко, по делу и на русском языке."
internal const val LLM_MIN_MAX_TOKENS = 16
internal const val LLM_MAX_MAX_TOKENS = 512
internal const val LLM_DEFAULT_TEXT_MAX_TOKENS = 256
internal const val LLM_DEFAULT_TOOL_JSON_MAX_TOKENS = 96
internal const val LLM_MIN_TIMEOUT_MS = 2_000
internal const val LLM_MAX_TIMEOUT_MS = 60_000
internal const val LLM_DEFAULT_TEXT_TIMEOUT_MS = 30_000
internal const val LLM_DEFAULT_TOOL_JSON_TIMEOUT_MS = 15_000
internal const val LLM_DEFAULT_TEXT_TEMPERATURE = 0.7f
internal const val LLM_DEFAULT_TOOL_JSON_TEMPERATURE = 0.1f
internal const val LLM_DEFAULT_TOP_P = 0.9f
internal const val LLM_DEFAULT_TOP_K = 20
internal const val LLM_DEFAULT_REPEAT_PENALTY = 1.05f

internal fun parseDclLlmQueryMode(raw: String?): DclLlmQueryMode? {
    val normalized = raw?.trim()?.lowercase(Locale.ROOT).orEmpty()
    return when (normalized) {
        "", "text" -> DclLlmQueryMode.TEXT
        "tool_json", "tool", "json" -> DclLlmQueryMode.TOOL_JSON
        else -> null
    }
}

internal fun resolveDclLlmQueryOptions(
    mode: DclLlmQueryMode,
    hasExplicitSystemPrompt: Boolean,
    explicitSystemPrompt: String?,
    requestedMaxTokens: Int?,
    requestedTimeoutMs: Int?,
    requestedTemperature: Float?,
    requestedTopP: Float?,
    requestedTopK: Int?,
    requestedRepeatPenalty: Float?,
): DclLlmQueryOptions {
    val defaultMaxTokens = if (mode == DclLlmQueryMode.TOOL_JSON) {
        LLM_DEFAULT_TOOL_JSON_MAX_TOKENS
    } else {
        LLM_DEFAULT_TEXT_MAX_TOKENS
    }
    val defaultTimeoutMs = if (mode == DclLlmQueryMode.TOOL_JSON) {
        LLM_DEFAULT_TOOL_JSON_TIMEOUT_MS
    } else {
        LLM_DEFAULT_TEXT_TIMEOUT_MS
    }
    val defaultTemperature = if (mode == DclLlmQueryMode.TOOL_JSON) {
        LLM_DEFAULT_TOOL_JSON_TEMPERATURE
    } else {
        LLM_DEFAULT_TEXT_TEMPERATURE
    }
    val systemPrompt = if (mode == DclLlmQueryMode.TEXT) {
        if (hasExplicitSystemPrompt) explicitSystemPrompt?.trim()?.takeIf { it.isNotEmpty() }
        else DEFAULT_EXTERNAL_LLM_SYSTEM_PROMPT
    } else {
        null
    }
    return DclLlmQueryOptions(
        mode = mode,
        systemPrompt = systemPrompt,
        maxTokens = (requestedMaxTokens ?: defaultMaxTokens).coerceIn(LLM_MIN_MAX_TOKENS, LLM_MAX_MAX_TOKENS),
        timeoutMs = (requestedTimeoutMs ?: defaultTimeoutMs).coerceIn(LLM_MIN_TIMEOUT_MS, LLM_MAX_TIMEOUT_MS),
        temperature = (requestedTemperature ?: defaultTemperature).coerceIn(0.0f, 1.5f),
        topP = (requestedTopP ?: LLM_DEFAULT_TOP_P).coerceIn(0.1f, 1.0f),
        topK = (requestedTopK ?: LLM_DEFAULT_TOP_K).coerceIn(1, 100),
        repeatPenalty = (requestedRepeatPenalty ?: LLM_DEFAULT_REPEAT_PENALTY).coerceIn(0.8f, 2.0f),
    )
}

internal fun stripLeadingThinkBlock(raw: String): String {
    val trimmed = raw.trim()
    val closeIdx = trimmed.indexOf("</think>")
    return if (closeIdx >= 0) {
        trimmed.substring(closeIdx + "</think>".length).trim()
    } else {
        trimmed
    }
}

internal const val BUBBLE_MAX_TEXT_LENGTH = 1_000
internal const val BUBBLE_MAX_TRANSCRIPT_LENGTH = 300
internal const val BUBBLE_DEFAULT_RESULT_AUTO_HIDE_MS = 4_500
internal const val BUBBLE_DEFAULT_MULTILINE_AUTO_HIDE_MS = 12_000
internal const val BUBBLE_MIN_AUTO_HIDE_MS = 500
internal const val BUBBLE_MAX_AUTO_HIDE_MS = 60_000

internal fun parseAssistantBubbleStage(raw: String?): AssistantStage? {
    val normalized = raw?.trim()?.lowercase(Locale.ROOT).orEmpty()
    return when (normalized) {
        "", "idle" -> AssistantStage.IDLE
        "listening" -> AssistantStage.LISTENING
        "transcribing" -> AssistantStage.TRANSCRIBING
        "thinking", "processing" -> AssistantStage.THINKING
        "loading", "loading_models" -> AssistantStage.LOADING_MODELS
        "executing" -> AssistantStage.EXECUTING
        "result", "success", "ok", "done" -> AssistantStage.RESULT
        "error", "failed" -> AssistantStage.ERROR
        else -> null
    }
}

internal fun assistantStageWireName(stage: AssistantStage): String = stage.name.lowercase(Locale.ROOT)

internal fun resolveAssistantBubbleAutoHideMs(
    stage: AssistantStage,
    text: String,
    requestedAutoHideMs: Int?,
): Int {
    if (requestedAutoHideMs != null) {
        return if (requestedAutoHideMs <= 0) {
            0
        } else {
            requestedAutoHideMs.coerceIn(BUBBLE_MIN_AUTO_HIDE_MS, BUBBLE_MAX_AUTO_HIDE_MS)
        }
    }
    return when (stage) {
        AssistantStage.RESULT,
        AssistantStage.ERROR,
        -> if (text.contains('\n')) BUBBLE_DEFAULT_MULTILINE_AUTO_HIDE_MS else BUBBLE_DEFAULT_RESULT_AUTO_HIDE_MS
        else -> 0
    }
}

internal fun sanitizeAssistantBubbleText(raw: String?, maxLength: Int): String =
    raw?.trim()?.take(maxLength).orEmpty()
