package vad.dashing.tbox.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import vad.dashing.tbox.assistant.AssistantStage
import vad.dashing.tbox.ui.launcher.LauncherSplitPreset

class DclLauncherApiPolicyTest {

    private val presets = listOf(
        LauncherSplitPreset(
            id = "preset-nav-music",
            name = "Навигатор и музыка",
            leftPackage = "ru.yandex.yandexnavi",
            rightPackage = "ru.yandex.music",
            leftRatio = 0.65f,
        ),
        LauncherSplitPreset(
            id = "preset-nav-youtube",
            name = "Навигатор и YouTube",
            leftPackage = "ru.yandex.yandexnavi",
            rightPackage = "com.google.android.youtube",
            leftRatio = 0.5f,
        ),
        LauncherSplitPreset(
            id = "preset-trip",
            name = "Полёты и карты",
            leftPackage = "com.example.flight",
            rightPackage = "ru.yandex.yandexmaps",
            leftRatio = 0.5f,
        ),
        LauncherSplitPreset(
            id = "preset-dup-1",
            name = "Новый пресет",
            leftPackage = "com.example.a",
            rightPackage = "com.example.b",
            leftRatio = 0.5f,
        ),
        LauncherSplitPreset(
            id = "preset-dup-2",
            name = "новый пресет",
            leftPackage = "com.example.c",
            rightPackage = "com.example.d",
            leftRatio = 0.5f,
        ),
    )

    @Test
    fun callerAllowlist_allowsSelfTbmAndDashingVoice() {
        assertTrue(isDclApiCallerAllowed(callingUid = 1001, myUid = 1001, callerPackages = null))
        assertTrue(isDclApiCallerAllowed(callingUid = 2001, myUid = 1001, callerPackages = arrayOf("vad.dashing.tbox")))
        assertTrue(
            isDclApiCallerAllowed(
                callingUid = 2002,
                myUid = 1001,
                callerPackages = arrayOf("com.jitur.dashingvoice"),
            ),
        )
        assertTrue(
            isDclApiCallerAllowed(
                callingUid = 2003,
                myUid = 1001,
                callerPackages = arrayOf("com.example.other", "com.jitur.dashingvoice"),
            ),
        )
    }

    @Test
    fun callerAllowlist_rejectsUnknownAndEmptyPackages() {
        assertFalse(isDclApiCallerAllowed(callingUid = 3001, myUid = 1001, callerPackages = null))
        assertFalse(isDclApiCallerAllowed(callingUid = 3002, myUid = 1001, callerPackages = emptyArray()))
        assertFalse(
            isDclApiCallerAllowed(
                callingUid = 3003,
                myUid = 1001,
                callerPackages = arrayOf("com.jetour.dashingvoice"),
            ),
        )
    }

    @Test
    fun findSplitPreset_byIdTakesPrecedenceAndReturnsNotFoundIfUnknown() {
        val found = findSplitPreset(presets, presetId = "preset-nav-youtube", presetName = "Навигатор и музыка")
        assertTrue(found is SplitPresetLookupResult.Found)
        assertEquals("preset-nav-youtube", (found as SplitPresetLookupResult.Found).preset.id)

        val missing = findSplitPreset(presets, presetId = "unknown-id", presetName = "Навигатор и музыка")
        assertEquals(SplitPresetLookupResult.NotFound, missing)
    }

    @Test
    fun findSplitPreset_byNameNormalizesCaseWhitespaceAndYo() {
        val byExact = findSplitPreset(presets, presetId = null, presetName = "  НАВИГАТОР   и  Музыка ")
        assertTrue(byExact is SplitPresetLookupResult.Found)
        assertEquals("preset-nav-music", (byExact as SplitPresetLookupResult.Found).preset.id)

        val byYo = findSplitPreset(presets, presetId = null, presetName = "полеты и карты")
        assertTrue(byYo is SplitPresetLookupResult.Found)
        assertEquals("preset-trip", (byYo as SplitPresetLookupResult.Found).preset.id)
    }

    @Test
    fun findSplitPreset_byUniqueSubstringReturnsPreset() {
        val found = findSplitPreset(presets, presetId = null, presetName = "музыка")
        assertTrue(found is SplitPresetLookupResult.Found)
        assertEquals("preset-nav-music", (found as SplitPresetLookupResult.Found).preset.id)
    }

    @Test
    fun findSplitPreset_ambiguousExactOrPartialReturnsCandidates() {
        val exactDup = findSplitPreset(presets, presetId = null, presetName = "Новый пресет")
        assertTrue(exactDup is SplitPresetLookupResult.Ambiguous)
        assertEquals(
            listOf("preset-dup-1", "preset-dup-2"),
            (exactDup as SplitPresetLookupResult.Ambiguous).candidates.map { it.id },
        )

        val partialDup = findSplitPreset(presets, presetId = null, presetName = "навигатор")
        assertTrue(partialDup is SplitPresetLookupResult.Ambiguous)
        assertEquals(
            listOf("preset-nav-music", "preset-nav-youtube"),
            (partialDup as SplitPresetLookupResult.Ambiguous).candidates.map { it.id },
        )
    }

    @Test
    fun findSplitPreset_missingOrUnknownQuery() {
        assertEquals(SplitPresetLookupResult.MissingQuery, findSplitPreset(presets, presetId = "  ", presetName = ""))
        assertEquals(SplitPresetLookupResult.MissingQuery, findSplitPreset(presets, presetId = null, presetName = null))
        assertEquals(SplitPresetLookupResult.NotFound, findSplitPreset(presets, presetId = null, presetName = "браузер"))
    }

    @Test
    fun parseDclLlmQueryMode_supportsAliasesAndRejectsUnknown() {
        assertEquals(DclLlmQueryMode.TEXT, parseDclLlmQueryMode(null))
        assertEquals(DclLlmQueryMode.TEXT, parseDclLlmQueryMode("   "))
        assertEquals(DclLlmQueryMode.TEXT, parseDclLlmQueryMode("TEXT"))
        assertEquals(DclLlmQueryMode.TOOL_JSON, parseDclLlmQueryMode("tool_json"))
        assertEquals(DclLlmQueryMode.TOOL_JSON, parseDclLlmQueryMode("tool"))
        assertEquals(DclLlmQueryMode.TOOL_JSON, parseDclLlmQueryMode("json"))
        assertEquals(null, parseDclLlmQueryMode("chat_v2"))
    }

    @Test
    fun resolveDclLlmQueryOptions_appliesDefaultsAndClampsRanges() {
        val textDefaults = resolveDclLlmQueryOptions(
            mode = DclLlmQueryMode.TEXT,
            hasExplicitSystemPrompt = false,
            explicitSystemPrompt = null,
            requestedMaxTokens = null,
            requestedTimeoutMs = null,
            requestedTemperature = null,
            requestedTopP = null,
            requestedTopK = null,
            requestedRepeatPenalty = null,
        )
        assertEquals(DEFAULT_EXTERNAL_LLM_SYSTEM_PROMPT, textDefaults.systemPrompt)
        assertEquals(LLM_DEFAULT_TEXT_MAX_TOKENS, textDefaults.maxTokens)
        assertEquals(LLM_DEFAULT_TEXT_TIMEOUT_MS, textDefaults.timeoutMs)
        assertEquals(LLM_DEFAULT_TEXT_TEMPERATURE, textDefaults.temperature, 0.0f)

        val emptySystem = resolveDclLlmQueryOptions(
            mode = DclLlmQueryMode.TEXT,
            hasExplicitSystemPrompt = true,
            explicitSystemPrompt = "   ",
            requestedMaxTokens = 10_000,
            requestedTimeoutMs = 100,
            requestedTemperature = 5.0f,
            requestedTopP = 0.01f,
            requestedTopK = 500,
            requestedRepeatPenalty = 0.1f,
        )
        assertEquals(null, emptySystem.systemPrompt)
        assertEquals(LLM_MAX_MAX_TOKENS, emptySystem.maxTokens)
        assertEquals(LLM_MIN_TIMEOUT_MS, emptySystem.timeoutMs)
        assertEquals(1.5f, emptySystem.temperature, 0.0f)
        assertEquals(0.1f, emptySystem.topP, 0.0f)
        assertEquals(100, emptySystem.topK)
        assertEquals(0.8f, emptySystem.repeatPenalty, 0.0f)

        val toolDefaults = resolveDclLlmQueryOptions(
            mode = DclLlmQueryMode.TOOL_JSON,
            hasExplicitSystemPrompt = true,
            explicitSystemPrompt = "custom",
            requestedMaxTokens = null,
            requestedTimeoutMs = null,
            requestedTemperature = null,
            requestedTopP = null,
            requestedTopK = null,
            requestedRepeatPenalty = null,
        )
        assertEquals(null, toolDefaults.systemPrompt)
        assertEquals(LLM_DEFAULT_TOOL_JSON_MAX_TOKENS, toolDefaults.maxTokens)
        assertEquals(LLM_DEFAULT_TOOL_JSON_TIMEOUT_MS, toolDefaults.timeoutMs)
        assertEquals(LLM_DEFAULT_TOOL_JSON_TEMPERATURE, toolDefaults.temperature, 0.0f)
    }

    @Test
    fun stripLeadingThinkBlock_removesThinkPrefixIfPresent() {
        assertEquals("Привет!", stripLeadingThinkBlock("  Привет!  "))
        assertEquals("Готово", stripLeadingThinkBlock("<think>\nрассуждение\n</think>\n\nГотово"))
    }

    @Test
    fun parseAssistantBubbleStage_supportsAliasesAndRejectsUnknown() {
        assertEquals(AssistantStage.IDLE, parseAssistantBubbleStage(null))
        assertEquals(AssistantStage.IDLE, parseAssistantBubbleStage("   "))
        assertEquals(AssistantStage.LISTENING, parseAssistantBubbleStage("LISTENING"))
        assertEquals(AssistantStage.TRANSCRIBING, parseAssistantBubbleStage("transcribing"))
        assertEquals(AssistantStage.THINKING, parseAssistantBubbleStage("processing"))
        assertEquals(AssistantStage.LOADING_MODELS, parseAssistantBubbleStage("loading"))
        assertEquals(AssistantStage.EXECUTING, parseAssistantBubbleStage("executing"))
        assertEquals(AssistantStage.RESULT, parseAssistantBubbleStage("success"))
        assertEquals(AssistantStage.RESULT, parseAssistantBubbleStage("ok"))
        assertEquals(AssistantStage.RESULT, parseAssistantBubbleStage("done"))
        assertEquals(AssistantStage.ERROR, parseAssistantBubbleStage("failed"))
        assertEquals(null, parseAssistantBubbleStage("unknown_stage"))
        assertEquals("loading_models", assistantStageWireName(AssistantStage.LOADING_MODELS))
    }

    @Test
    fun resolveAssistantBubbleAutoHideMs_appliesDefaultsAndClamps() {
        assertEquals(0, resolveAssistantBubbleAutoHideMs(AssistantStage.LISTENING, "Слушаю…", null))
        assertEquals(0, resolveAssistantBubbleAutoHideMs(AssistantStage.THINKING, "Думаю…", null))
        assertEquals(0, resolveAssistantBubbleAutoHideMs(AssistantStage.IDLE, "Готов", null))
        assertEquals(
            BUBBLE_DEFAULT_RESULT_AUTO_HIDE_MS,
            resolveAssistantBubbleAutoHideMs(AssistantStage.RESULT, "Готово", null),
        )
        assertEquals(
            BUBBLE_DEFAULT_MULTILINE_AUTO_HIDE_MS,
            resolveAssistantBubbleAutoHideMs(AssistantStage.RESULT, "Строка 1\nСтрока 2", null),
        )
        assertEquals(
            BUBBLE_DEFAULT_RESULT_AUTO_HIDE_MS,
            resolveAssistantBubbleAutoHideMs(AssistantStage.ERROR, "Ошибка", null),
        )
        assertEquals(0, resolveAssistantBubbleAutoHideMs(AssistantStage.RESULT, "Держи", -5))
        assertEquals(BUBBLE_MIN_AUTO_HIDE_MS, resolveAssistantBubbleAutoHideMs(AssistantStage.RESULT, "Коротко", 100))
        assertEquals(BUBBLE_MAX_AUTO_HIDE_MS, resolveAssistantBubbleAutoHideMs(AssistantStage.RESULT, "Долго", 120_000))
    }

    @Test
    fun sanitizeAssistantBubbleText_trimsAndTruncates() {
        assertEquals("", sanitizeAssistantBubbleText(null, 10))
        assertEquals("Привет", sanitizeAssistantBubbleText("  Привет  ", 10))
        assertEquals("abcde", sanitizeAssistantBubbleText("  abcdefgh  ", 5))
    }
}
