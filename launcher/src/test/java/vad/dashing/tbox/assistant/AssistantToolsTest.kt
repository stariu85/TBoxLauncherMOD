package vad.dashing.tbox.assistant

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import vad.dashing.tbox.ui.launcher.ALL_CLIMATE_DOCK_BUTTONS

class AssistantToolsTest {

    @Test
    fun clampTempCelsius_clampsAndRoundsToHalfDegree() {
        assertEquals(16.0f, AssistantToolSafety.clampTempCelsius(10.0f), 0.001f)
        assertEquals(30.0f, AssistantToolSafety.clampTempCelsius(35.0f), 0.001f)
        assertEquals(22.0f, AssistantToolSafety.clampTempCelsius(22.1f), 0.001f)
        assertEquals(22.5f, AssistantToolSafety.clampTempCelsius(22.3f), 0.001f)
        assertEquals(22.5f, AssistantToolSafety.clampTempCelsius(22.7f), 0.001f)
    }

    @Test
    fun tempCelsiusToRaw_mapsIntoVehicleRange() {
        assertEquals(160, AssistantToolSafety.tempCelsiusToRaw(16.0f))
        assertEquals(225, AssistantToolSafety.tempCelsiusToRaw(22.5f))
        assertEquals(300, AssistantToolSafety.tempCelsiusToRaw(30.0f))
        assertEquals(160, AssistantToolSafety.tempCelsiusToRaw(5.0f))
        assertEquals(300, AssistantToolSafety.tempCelsiusToRaw(40.0f))
    }

    @Test
    fun seatHeatAndVentRaw_encodeExpectedCanValues() {
        assertEquals(1, AssistantToolSafety.seatHeatToRaw(0))
        assertEquals(2, AssistantToolSafety.seatHeatToRaw(1))
        assertEquals(3, AssistantToolSafety.seatHeatToRaw(2))
        assertEquals(4, AssistantToolSafety.seatHeatToRaw(3))
        assertEquals(4, AssistantToolSafety.seatHeatToRaw(99))

        assertEquals(1, AssistantToolSafety.seatVentToRaw(0))
        assertEquals(5, AssistantToolSafety.seatVentToRaw(1))
        assertEquals(6, AssistantToolSafety.seatVentToRaw(2))
        assertEquals(7, AssistantToolSafety.seatVentToRaw(3))
        assertEquals(1, AssistantToolSafety.seatVentToRaw(-1))
    }

    @Test
    fun isBodyTargetAllowedAtSpeed_guardsTrunkAndCarWashMode() {
        assertTrue(AssistantToolSafety.isBodyTargetAllowedAtSpeed("trunk", null))
        assertTrue(AssistantToolSafety.isBodyTargetAllowedAtSpeed("trunk", 0.0f))
        assertTrue(AssistantToolSafety.isBodyTargetAllowedAtSpeed("trunk", 2.0f))
        assertFalse(AssistantToolSafety.isBodyTargetAllowedAtSpeed("trunk", 2.1f))
        assertFalse(AssistantToolSafety.isBodyTargetAllowedAtSpeed("car_wash_mode", 15.0f))
        assertTrue(AssistantToolSafety.isBodyTargetAllowedAtSpeed("hazard", 90.0f))
        assertTrue(AssistantToolSafety.isBodyTargetAllowedAtSpeed("sunroof", 60.0f))
    }

    @Test
    fun allowedTools_containsAllGroupedToolsAndStubs() {
        assertEquals(13, AssistantToolParser.ALLOWED_TOOLS.size)
        assertTrue("set_climate" in AssistantToolParser.ALLOWED_TOOLS)
        assertTrue("set_heating" in AssistantToolParser.ALLOWED_TOOLS)
        assertTrue("delegate_to_cloud" in AssistantToolParser.ALLOWED_TOOLS)
        assertTrue("reply_only" in AssistantToolParser.ALLOWED_TOOLS)
    }

    @Test
    fun qwen3NoThinkTemplate_appendsEmptyThinkBlock() {
        val formatted = Qwen3NoThinkChatTemplate.format(
            listOf(
                AssistantChatMessage(AssistantChatMessage.Role.SYSTEM, "sys"),
                AssistantChatMessage(AssistantChatMessage.Role.USER, "привет"),
                AssistantChatMessage(AssistantChatMessage.Role.ASSISTANT, """{"tool":"reply_only","args":{},"reply":"Привет"}"""),
                AssistantChatMessage(AssistantChatMessage.Role.USER, "сделай теплее"),
            ),
        )
        assertTrue(formatted.contains("<|im_start|>system\nsys<|im_end|>\n"))
        assertTrue(formatted.contains("<|im_start|>user\nпривет<|im_end|>\n"))
        assertTrue(formatted.contains("<|im_start|>assistant\n{\"tool\":\"reply_only\",\"args\":{},\"reply\":\"Привет\"}<|im_end|>\n"))
        assertTrue(formatted.contains("<|im_start|>user\nсделай теплее<|im_end|>\n"))
        assertTrue(formatted.endsWith("<|im_start|>assistant\n<think>\n\n</think>\n\n"))
    }

    @Test
    fun toolCallGbnf_usesStandardLlamaCppSyntaxAndCoversAllAllowedTools() {
        assertTrue(AssistantLlmEngine.TOOL_CALL_GBNF.contains("root ::="))
        assertFalse(AssistantLlmEngine.TOOL_CALL_GBNF.contains("{4}"))
        assertTrue(AssistantLlmEngine.TOOL_CALL_GBNF.contains("[^\"\\\\\\x7F\\x00-\\x1F]"))
        for (toolName in AssistantToolParser.ALLOWED_TOOLS) {
            assertTrue(
                "GBNF missing allowed tool: $toolName",
                AssistantLlmEngine.TOOL_CALL_GBNF.contains("\\\"$toolName\\\""),
            )
        }
        assertEquals(2048, AssistantConfig.LLM_CONTEXT_SIZE)
        assertEquals(512, AssistantConfig.LLM_BATCH_SIZE)
        assertEquals(512, AssistantConfig.LLM_UBATCH_SIZE)
    }

    @Test
    fun cloudFallbackStub_isNotConfigured() = runBlocking {
        assertFalse(UnconfiguredAssistantCloudFallback.isConfigured)
        val result = UnconfiguredAssistantCloudFallback.ask(
            query = "какая погода в Москве",
            vehicleContext = "",
            history = emptyList(),
        )
        assertTrue(result is AssistantCloudResult.NotConfigured)
    }

    @Test
    fun requiredModels_matchExpectedFilenames() {
        val names = AssistantConfig.REQUIRED_MODELS.map { it.fileName }
        assertEquals(
            listOf(
                "silero_vad.onnx",
                "model.int8.onnx",
                "tokens.txt",
                "Qwen3-0.6B-Dashing-Q8_0.gguf",
            ),
            names,
        )
    }

    @Test
    fun dockButtons_includeAssistant() {
        assertTrue(ALL_CLIMATE_DOCK_BUTTONS.any { it.id == "assistant" })
    }

    @Test
    fun normalizeVadMinSilenceMs_clampsAndSnapsTo100MsSteps() {
        assertEquals(700, AssistantConfig.DEFAULT_VAD_MIN_SILENCE_MS)
        assertEquals(500, AssistantConfig.normalizeVadMinSilenceMs(100))
        assertEquals(500, AssistantConfig.normalizeVadMinSilenceMs(500))
        assertEquals(700, AssistantConfig.normalizeVadMinSilenceMs(680))
        assertEquals(800, AssistantConfig.normalizeVadMinSilenceMs(760))
        assertEquals(2_000, AssistantConfig.normalizeVadMinSilenceMs(2_000))
        assertEquals(2_000, AssistantConfig.normalizeVadMinSilenceMs(5_000))
    }

    @Test
    fun normalizeVadThresholdPercent_clampsAndSnapsTo5PercentSteps() {
        assertEquals(45, AssistantConfig.DEFAULT_VAD_THRESHOLD_PERCENT)
        assertEquals(10, AssistantConfig.normalizeVadThresholdPercent(1))
        assertEquals(10, AssistantConfig.normalizeVadThresholdPercent(10))
        assertEquals(45, AssistantConfig.normalizeVadThresholdPercent(43))
        assertEquals(50, AssistantConfig.normalizeVadThresholdPercent(48))
        assertEquals(90, AssistantConfig.normalizeVadThresholdPercent(90))
        assertEquals(90, AssistantConfig.normalizeVadThresholdPercent(99))
    }

    @Test
    fun appMatcher_handlesPunctuationYoAliasesAndTokens() {
        val installed = listOf(
            "ru.yandex.yandexnavi" to "Яндекс.Навигатор",
            "ru.yandex.music" to "Яндекс Музыка",
            "ru.dublgis.dgismobile" to "2GIS",
            "com.android.settings" to "Настройки",
        )
        assertEquals(
            "ru.yandex.yandexnavi",
            AssistantAppMatcher.findBestMatch("Яндекс навигатор", installed)?.first,
        )
        assertEquals(
            "ru.yandex.yandexnavi",
            AssistantAppMatcher.findBestMatch("Yandex Navi", installed)?.first,
        )
        assertEquals(
            "ru.yandex.music",
            AssistantAppMatcher.findBestMatch("я.музыка", installed)?.first,
        )
        assertEquals(
            "ru.dublgis.dgismobile",
            AssistantAppMatcher.findBestMatch("два гис", installed)?.first,
        )
        assertEquals(
            null,
            AssistantAppMatcher.findBestMatch("Окно водитель", installed),
        )
        assertEquals("еж", AssistantAppMatcher.normalize("Ёж._-"))
    }

    @Test
    fun resolveWindowWriteValue_mapsAndroid9AndAndroid10Commands() {
        assertEquals(0, AssistantToolSafety.resolveWindowWriteValue("close", null, isAndroid10 = false))
        assertEquals(20, AssistantToolSafety.resolveWindowWriteValue("vent", null, isAndroid10 = false))
        assertEquals(100, AssistantToolSafety.resolveWindowWriteValue("open", null, isAndroid10 = false))
        assertEquals(80, AssistantToolSafety.resolveWindowWriteValue("open", 75, isAndroid10 = false))
        assertEquals(20, AssistantToolSafety.resolveWindowWriteValue("open", 25, isAndroid10 = false))

        assertEquals(1, AssistantToolSafety.resolveWindowWriteValue("close", null, isAndroid10 = true))
        assertEquals(2, AssistantToolSafety.resolveWindowWriteValue("open", null, isAndroid10 = true))
        assertEquals(3, AssistantToolSafety.resolveWindowWriteValue("vent", null, isAndroid10 = true))
        assertEquals(3, AssistantToolSafety.resolveWindowWriteValue("open", 30, isAndroid10 = true))
        assertEquals(2, AssistantToolSafety.resolveWindowWriteValue("open", 70, isAndroid10 = true))
    }

    @Test
    fun resolveSunroofAndSunshadeWriteValue_mapsActionsAndPercents() {
        assertEquals(1, AssistantToolSafety.resolveSunroofWriteValue("close", null))
        assertEquals(11, AssistantToolSafety.resolveSunroofWriteValue("open", null))
        assertEquals(12, AssistantToolSafety.resolveSunroofWriteValue("tilt", null))
        assertEquals(6, AssistantToolSafety.resolveSunroofWriteValue("open", 50))

        assertEquals(1, AssistantToolSafety.resolveSunshadeWriteValue("close", null))
        assertEquals(11, AssistantToolSafety.resolveSunshadeWriteValue("open", null))
        assertEquals(3, AssistantToolSafety.resolveSunshadeWriteValue("vent", null))
        assertEquals(6, AssistantToolSafety.resolveSunshadeWriteValue("open", 50))
    }

    @Test
    fun fastPathRouter_handlesUnambiguousCommandsAndFallsBackOnComplexQueries() {
        val vol = AssistantFastPathRouter.route("громкость 5")
        assertEquals("set_audio", vol?.tool)
        assertEquals("media", vol?.stringArgs?.get("channel"))
        assertEquals(5, vol?.intArgs?.get("volume"))

        val driverWindow = AssistantFastPathRouter.route("открой окно водитель") { true }
        assertEquals("set_body", driverWindow?.tool)
        assertEquals("window_fl", driverWindow?.stringArgs?.get("target"))
        assertEquals("open", driverWindow?.stringArgs?.get("state"))

        val sunroof = AssistantFastPathRouter.route("приоткрой люк")
        assertEquals("set_body", sunroof?.tool)
        assertEquals("sunroof", sunroof?.stringArgs?.get("target"))
        assertEquals("tilt", sunroof?.stringArgs?.get("state"))

        val windowPercent = AssistantFastPathRouter.route("открой все окна на 50%")
        assertEquals("set_body", windowPercent?.tool)
        assertEquals("windows", windowPercent?.stringArgs?.get("target"))
        assertEquals(50, windowPercent?.intArgs?.get("percent"))

        val openNaviMatched = AssistantFastPathRouter.route("запусти Яндекс навигатор") {
            it == "яндекс навигатор"
        }
        assertEquals("open_app", openNaviMatched?.tool)
        assertEquals("яндекс навигатор", openNaviMatched?.stringArgs?.get("query"))

        val openNaviMissing = AssistantFastPathRouter.route("запусти Яндекс навигатор") { false }
        assertEquals(null, openNaviMissing)

        // Vehicle nouns must never hit open_app even if hasInstalledApp returns true.
        assertEquals(null, AssistantFastPathRouter.route("открой климат непонятный") { true })

        // Complex / conversational / multi-clause utterances must fall through to Qwen3.
        assertEquals(null, AssistantFastPathRouter.route("что-то прохладно стало"))
        assertEquals(null, AssistantFastPathRouter.route("открой окно и включи музыку"))
        assertEquals(null, AssistantFastPathRouter.route("какая громкость сейчас?"))
    }

    @Test
    fun fastPathRouter_handlesBasicSmallTalkLocally() {
        val howAreYou = AssistantFastPathRouter.route("Как дела?")
        assertEquals("reply_only", howAreYou?.tool)
        assertTrue(!howAreYou?.reply.isNullOrBlank())

        assertEquals("reply_only", AssistantFastPathRouter.route("привет, как дела?")?.tool)
        assertEquals("reply_only", AssistantFastPathRouter.route("Привет!")?.tool)
        assertEquals("reply_only", AssistantFastPathRouter.route("Кто ты?")?.tool)
        assertEquals("reply_only", AssistantFastPathRouter.route("что ты умеешь")?.tool)
        assertEquals("reply_only", AssistantFastPathRouter.route("спасибо большое")?.tool)
        assertEquals("reply_only", AssistantFastPathRouter.route("отмена")?.tool)
        assertEquals("reply_only", AssistantFastPathRouter.route("ты здесь?")?.tool)

        // General world questions must still fall through to LLM/cloud.
        assertEquals(null, AssistantFastPathRouter.route("какая погода завтра?"))
        assertEquals(null, AssistantFastPathRouter.route("расскажи анекдот"))
    }

    @Test
    fun systemPrompt_matchesFineTunedSftPromptAndConfigIsTuned() {
        assertEquals(
            """Команды Jetour Dashing. Отвечай ТОЛЬКО JSON {"tool":"...","args":{...},"reply":"..."}. Инструменты: set_climate,set_heating,set_drive_mode,set_adas,set_body,set_audio,set_display,open_camera,open_app,navigate_to,call_contact,delegate_to_cloud,reply_only.""",
            AssistantLlmEngine.SYSTEM_PROMPT,
        )
        for (toolName in AssistantToolParser.ALLOWED_TOOLS) {
            assertTrue(
                "SYSTEM_PROMPT missing tool: $toolName",
                AssistantLlmEngine.SYSTEM_PROMPT.contains(toolName),
            )
        }
        assertEquals(2, AssistantConfig.LLM_THREADS)
        assertEquals(4, AssistantConfig.LLM_THREADS_BATCH)
        assertEquals(96, AssistantConfig.LLM_MAX_OUTPUT_TOKENS)
        assertEquals(15_000, AssistantConfig.LLM_MAX_PREDICT_MS)
        assertEquals(1_000L * 1024L * 1024L, AssistantConfig.MIN_FREE_SPACE_BYTES)
    }
}
