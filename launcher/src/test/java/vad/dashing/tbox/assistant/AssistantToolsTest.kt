package vad.dashing.tbox.assistant

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import vad.dashing.tbox.BLUETOOTH_MEDIA_PACKAGE
import vad.dashing.tbox.mbcan.MbCanBinaryState
import vad.dashing.tbox.mbcan.MbCanKnownVehiclePropertyId
import vad.dashing.tbox.phone.PhoneBookContact
import vad.dashing.tbox.phone.PhoneBookNumber
import vad.dashing.tbox.selectPreferredMediaPackageForResume
import vad.dashing.tbox.ui.launcher.ALL_CLIMATE_DOCK_BUTTONS
import vad.dashing.tbox.ui.launcher.LauncherCruisePresetController
import vad.dashing.tbox.ui.launcher.LauncherPhonePreset
import vad.dashing.tbox.ui.launcher.computeSmartCruiseTargetSpeed
import vad.dashing.tbox.ui.launcher.isNgpAvailableForCruise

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
        assertEquals(14, AssistantToolParser.ALLOWED_TOOLS.size)
        assertTrue("set_climate" in AssistantToolParser.ALLOWED_TOOLS)
        assertTrue("set_heating" in AssistantToolParser.ALLOWED_TOOLS)
        assertTrue("get_status" in AssistantToolParser.ALLOWED_TOOLS)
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
        assertEquals(1024, AssistantConfig.LLM_CONTEXT_SIZE)
        assertEquals(256, AssistantConfig.LLM_BATCH_SIZE)
        assertEquals(256, AssistantConfig.LLM_UBATCH_SIZE)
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
        val reason = (result as AssistantCloudResult.NotConfigured).reason
        assertFalse(reason.contains("какая погода"))
    }

    @Test
    fun requiredModels_matchExpectedFilenames() {
        val names = AssistantConfig.REQUIRED_MODELS.map { it.fileName }
        assertEquals(
            listOf(
                "assistant_libs_arm64.zip",
                "silero_vad.onnx",
                "model.int8.onnx",
                "tokens.txt",
                "Qwen3-0.6B-Dashing-Q4_K_M.gguf",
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
        assertEquals(35, AssistantConfig.DEFAULT_VAD_THRESHOLD_PERCENT)
        assertEquals(10, AssistantConfig.normalizeVadThresholdPercent(1))
        assertEquals(10, AssistantConfig.normalizeVadThresholdPercent(10))
        assertEquals(35, AssistantConfig.normalizeVadThresholdPercent(33))
        assertEquals(45, AssistantConfig.normalizeVadThresholdPercent(43))
        assertEquals(50, AssistantConfig.normalizeVadThresholdPercent(48))
        assertEquals(90, AssistantConfig.normalizeVadThresholdPercent(90))
        assertEquals(90, AssistantConfig.normalizeVadThresholdPercent(99))
    }

    @Test
    fun assistantBubbleStyle_matchesThemeColorsAndPanelTransparency() {
        val darkColors = resolveAssistantBorderColors(isDarkTheme = true)
        val lightColors = resolveAssistantBorderColors(isDarkTheme = false)
        assertEquals(3, darkColors.size)
        assertEquals(3, lightColors.size)
        assertEquals(androidx.compose.ui.graphics.Color(0xFF0BE4FF), darkColors[0])
        assertEquals(androidx.compose.ui.graphics.Color(0xFF3B82F6), darkColors[1])
        assertEquals(androidx.compose.ui.graphics.Color(0xFF10B981), darkColors[2])
        assertEquals(androidx.compose.ui.graphics.Color(0xFF06B6D4), lightColors[0])
        assertEquals(androidx.compose.ui.graphics.Color(0xFF2563EB), lightColors[1])
        assertEquals(androidx.compose.ui.graphics.Color(0xFF059669), lightColors[2])
        assertEquals(0.90f, resolveAssistantBubbleSurfaceAlpha(10), 0.001f)
        assertEquals(0.50f, resolveAssistantBubbleSurfaceAlpha(50), 0.001f)
        assertEquals(0.10f, resolveAssistantBubbleSurfaceAlpha(90), 0.001f)
    }

    @Test
    fun buildAssistantGlowLayers_fadesSmoothlyToZeroAtOuterEdge() {
        val peak = 0.80f
        val layers = buildAssistantGlowLayers(steps = 18, peakAlpha = peak, falloffPower = 2.2f)
        assertTrue(layers.size >= 15)
        assertTrue(layers.first().widthFraction <= 1f)
        assertTrue(layers.last().widthFraction > 0f)
        assertTrue(layers.first().alphaInt <= 4)

        var cumulative = 0f
        for (i in layers.indices) {
            if (i > 0) {
                assertTrue(layers[i].widthFraction < layers[i - 1].widthFraction)
            }
            val a = layers[i].alphaInt / 255f
            assertTrue(a > 0f && a <= 1f)
            val nextCumulative = cumulative + (1f - cumulative) * a
            assertTrue(nextCumulative > cumulative)
            cumulative = nextCumulative
        }
        assertTrue(cumulative in 0.70f..peak)
        assertTrue(buildAssistantGlowLayers(steps = 0, peakAlpha = peak).isEmpty())
        assertTrue(buildAssistantGlowLayers(steps = 18, peakAlpha = 0f).isEmpty())

        val alphas = IntArray(18)
        fillAssistantGlowLayerAlphas(alphas, peakAlpha = peak, falloffPower = 2.2f)
        var filledCumulative = 0f
        for (aInt in alphas) {
            val a = aInt / 255f
            filledCumulative += (1f - filledCumulative) * a
        }
        assertEquals(cumulative, filledCumulative, 0.001f)

        fillAssistantGlowLayerAlphas(alphas, peakAlpha = 0.40f, falloffPower = 2.2f)
        var midCumulative = 0f
        for (aInt in alphas) {
            val a = aInt / 255f
            midCumulative += (1f - midCumulative) * a
        }
        assertTrue(midCumulative in 0.35f..0.40f)

        fillAssistantGlowLayerAlphas(alphas, peakAlpha = 0f, falloffPower = 2.2f)
        assertTrue(alphas.all { it == 0 })
    }

    @Test
    fun resolveAssistantBubbleMotion_interpolatesAndClampsSlideScaleFade() {
        val hidden = resolveAssistantBubbleMotion(progress = 0f, startScale = 0.92f, slideOffsetDp = 20f)
        assertEquals(0f, hidden.alpha, 0.001f)
        assertEquals(0.92f, hidden.scale, 0.001f)
        assertEquals(-20f, hidden.translationYDp, 0.001f)

        val half = resolveAssistantBubbleMotion(progress = 0.5f, startScale = 0.92f, slideOffsetDp = 20f)
        assertEquals(0.5f, half.alpha, 0.001f)
        assertEquals(0.96f, half.scale, 0.001f)
        assertEquals(-10f, half.translationYDp, 0.001f)

        val shown = resolveAssistantBubbleMotion(progress = 1f, startScale = 0.92f, slideOffsetDp = 20f)
        assertEquals(1f, shown.alpha, 0.001f)
        assertEquals(1f, shown.scale, 0.001f)
        assertEquals(0f, shown.translationYDp, 0.001f)

        val clampedLow = resolveAssistantBubbleMotion(progress = -0.5f, startScale = 0.92f, slideOffsetDp = 20f)
        val clampedHigh = resolveAssistantBubbleMotion(progress = 1.5f, startScale = 0.92f, slideOffsetDp = 20f)
        assertEquals(hidden, clampedLow)
        assertEquals(shown, clampedHigh)
    }

    @Test
    fun computeAssistantOverlayWindowSize_fitsMaxBubbleAndClampsToScreen() {
        val huSize = computeAssistantOverlayWindowSize(
            screenWidthPx = 1920,
            screenHeightPx = 720,
            topOffsetPx = 23,
            density = 1.0f,
            fontScale = 1.0f,
        )
        assertEquals(1336, huSize.widthPx)
        assertEquals(554, huSize.heightPx)

        val clampedSize = computeAssistantOverlayWindowSize(
            screenWidthPx = 1920,
            screenHeightPx = 1080,
            topOffsetPx = 100,
            density = 2.0f,
            fontScale = 1.3f,
        )
        assertEquals(1920, clampedSize.widthPx)
        assertEquals(980, clampedSize.heightPx)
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
        assertEquals("get_status", howAreYou?.tool)
        assertEquals("summary", howAreYou?.stringArgs?.get("metric"))

        val hiHowAreYou = AssistantFastPathRouter.route("привет, как дела?")
        assertEquals("get_status", hiHowAreYou?.tool)
        assertEquals("summary", hiHowAreYou?.stringArgs?.get("metric"))
        assertEquals("reply_only", AssistantFastPathRouter.route("Привет!")?.tool)
        assertEquals("reply_only", AssistantFastPathRouter.route("Кто ты?")?.tool)
        assertEquals("reply_only", AssistantFastPathRouter.route("что ты умеешь")?.tool)
        assertEquals("reply_only", AssistantFastPathRouter.route("спасибо большое")?.tool)
        assertEquals("reply_only", AssistantFastPathRouter.route("отмена")?.tool)
        assertEquals("reply_only", AssistantFastPathRouter.route("ты здесь?")?.tool)

        // Weather and general world questions are routed directly without Qwen3 misrouting.
        assertEquals("get_status", AssistantFastPathRouter.route("какая погода завтра?")?.tool)
        assertEquals("weather_tomorrow", AssistantFastPathRouter.route("какая погода завтра?")?.stringArgs?.get("metric"))
        assertEquals("delegate_to_cloud", AssistantFastPathRouter.route("расскажи анекдот")?.tool)
    }

    @Test
    fun systemPrompt_matchesFineTunedSftPromptAndConfigIsTuned() {
        assertEquals(
            """Команды Jetour Dashing. Отвечай ТОЛЬКО JSON {"tool":"...","args":{...},"reply":"..."}. Инструменты: set_climate,set_heating,set_drive_mode,set_adas,set_body,set_audio,set_display,open_camera,open_app,navigate_to,call_contact,get_status,delegate_to_cloud,reply_only.""",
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

    @Test
    fun fastPathRouter_routesCompoundCommandsAndEllipticalClauses() {
        val twoWindows = AssistantFastPathRouter.routeAll("Закрой водительское окно и открой пассажирское")
        assertEquals(2, twoWindows?.size)
        assertEquals("set_body", twoWindows?.get(0)?.tool)
        assertEquals("window_fl", twoWindows?.get(0)?.stringArgs?.get("target"))
        assertEquals("close", twoWindows?.get(0)?.stringArgs?.get("state"))
        assertEquals("set_body", twoWindows?.get(1)?.tool)
        assertEquals("window_fr", twoWindows?.get(1)?.stringArgs?.get("target"))
        assertEquals("open", twoWindows?.get(1)?.stringArgs?.get("state"))

        val shadeAndWindow = AssistantFastPathRouter.routeAll("Открой шторку и открой переднее правое стекло.")
        assertEquals(2, shadeAndWindow?.size)
        assertEquals("sunshade", shadeAndWindow?.get(0)?.stringArgs?.get("target"))
        assertEquals("open", shadeAndWindow?.get(0)?.stringArgs?.get("state"))
        assertEquals("window_fr", shadeAndWindow?.get(1)?.stringArgs?.get("target"))
        assertEquals("open", shadeAndWindow?.get(1)?.stringArgs?.get("state"))

        val sharedVerbAndNoun = AssistantFastPathRouter.routeAll("Закрой переднее правое и заднее правое окно")
        assertEquals(2, sharedVerbAndNoun?.size)
        assertEquals("window_fr", sharedVerbAndNoun?.get(0)?.stringArgs?.get("target"))
        assertEquals("close", sharedVerbAndNoun?.get(0)?.stringArgs?.get("state"))
        assertEquals("window_rr", sharedVerbAndNoun?.get(1)?.stringArgs?.get("target"))
        assertEquals("close", sharedVerbAndNoun?.get(1)?.stringArgs?.get("state"))

        val sharedHeating = AssistantFastPathRouter.routeAll("Включи подогрев водительского и пассажирского сиденья")
        assertEquals(2, sharedHeating?.size)
        assertEquals("set_heating", sharedHeating?.get(0)?.tool)
        assertEquals("fl", sharedHeating?.get(0)?.stringArgs?.get("seat"))
        assertEquals(2, sharedHeating?.get(0)?.intArgs?.get("heat"))
        assertEquals("set_heating", sharedHeating?.get(1)?.tool)
        assertEquals("fr", sharedHeating?.get(1)?.stringArgs?.get("seat"))
        assertEquals(2, sharedHeating?.get(1)?.intArgs?.get("heat"))

        // Airflow combos must not be split into compound commands.
        assertTrue(AssistantFastPathRouter.splitAndExpandCompoundClauses("обдув в лицо и ноги").isEmpty())
        assertEquals(null, AssistantFastPathRouter.routeAll("обдув в лицо и ноги"))

        // Direct music pause/play commands should hit FastPath cleanly.
        val pauseMusic = AssistantFastPathRouter.route("Выключи музыку.")
        assertEquals("set_audio", pauseMusic?.tool)
        assertEquals("pause", pauseMusic?.stringArgs?.get("action"))

        val playMusic = AssistantFastPathRouter.route("Включи музыку")
        assertEquals("set_audio", playMusic?.tool)
        assertEquals("play", playMusic?.stringArgs?.get("action"))
    }

    @Test
    fun selectPreferredMediaPackageForResume_prefersLastPausedOverBluetooth() {
        val yandex = "ru.yandex.music"
        val available = listOf(BLUETOOTH_MEDIA_PACKAGE, yandex)

        // When Yandex Music was paused most recently, resume Yandex instead of Bluetooth.
        assertEquals(
            yandex,
            selectPreferredMediaPackageForResume(
                availablePackages = available,
                playingPackages = emptySet(),
                lastPausedPackage = yandex,
                lastPlayingPackage = BLUETOOTH_MEDIA_PACKAGE,
            ),
        )
        // Playing player always wins.
        assertEquals(
            BLUETOOTH_MEDIA_PACKAGE,
            selectPreferredMediaPackageForResume(
                availablePackages = available,
                playingPackages = setOf(BLUETOOTH_MEDIA_PACKAGE),
                lastPausedPackage = yandex,
            ),
        )
        // Without history, prefer non-Bluetooth player over Bluetooth.
        assertEquals(
            yandex,
            selectPreferredMediaPackageForResume(
                availablePackages = available,
                playingPackages = emptySet(),
            ),
        )
    }

    @Test
    fun prependPreRollSamples_restoresLeadingAudioWithoutOverflow() {
        // 5 PCM16 samples: 100, 200, 300, 400, 500
        val shorts = shortArrayOf(100, 200, 300, 400, 500)
        val pcm = ByteArray(shorts.size * 2)
        for (i in shorts.indices) {
            val s = shorts[i].toInt()
            pcm[i * 2] = (s and 0xFF).toByte()
            pcm[i * 2 + 1] = ((s shr 8) and 0xFF).toByte()
        }
        val segment = floatArrayOf(0.5f, 0.6f)

        val (merged, added) = AssistantAudioEngine.prependPreRollSamples(
            mergedSamples = segment,
            segmentStart = 4L,
            postCuePcm = pcm,
            extraLeadSamples = 2,
        )
        assertEquals(2, added)
        assertEquals(4, merged.size)
        assertEquals(300 / 32768.0f, merged[0], 0.0001f)
        assertEquals(400 / 32768.0f, merged[1], 0.0001f)
        assertEquals(0.5f, merged[2], 0.0001f)

        // Out-of-range segmentStart must safely skip prepending.
        val (unchanged, addedZero) = AssistantAudioEngine.prependPreRollSamples(
            mergedSamples = segment,
            segmentStart = 100L,
            postCuePcm = pcm,
            extraLeadSamples = 2,
        )
        assertEquals(0, addedZero)
        assertEquals(2, unchanged.size)
    }

    @Test
    fun resolveWindowPropertySequence_expandsAllWindowsForSequential300MsDispatch() {
        assertEquals(300L, AssistantTools.SEQUENTIAL_CAN_DELAY_MS)
        assertEquals(
            listOf(
                MbCanKnownVehiclePropertyId.WINDOW_FL_POS,
                MbCanKnownVehiclePropertyId.WINDOW_FR_POS,
                MbCanKnownVehiclePropertyId.WINDOW_RL_POS,
                MbCanKnownVehiclePropertyId.WINDOW_RR_POS,
            ),
            AssistantTools.resolveWindowPropertySequence("windows"),
        )
        assertEquals(
            listOf(
                MbCanKnownVehiclePropertyId.WINDOW_FL_POS,
                MbCanKnownVehiclePropertyId.WINDOW_FR_POS,
            ),
            AssistantTools.resolveWindowPropertySequence("windows_front"),
        )
        assertEquals(
            listOf(
                MbCanKnownVehiclePropertyId.WINDOW_RL_POS,
                MbCanKnownVehiclePropertyId.WINDOW_RR_POS,
            ),
            AssistantTools.resolveWindowPropertySequence("windows_rear"),
        )
        assertEquals(
            listOf(MbCanKnownVehiclePropertyId.WINDOW_FR_POS),
            AssistantTools.resolveWindowPropertySequence("window_fr"),
        )
    }

    @Test
    fun expandedCommandResolvers_matchLauncherCatalogAndDomains() {
        assertEquals(1, AssistantToolSafety.resolveLightControlValue("auto"))
        assertEquals(2, AssistantToolSafety.resolveLightControlValue("park"))
        assertEquals(3, AssistantToolSafety.resolveLightControlValue("low"))
        assertEquals(4, AssistantToolSafety.resolveLightControlValue("off"))
        assertEquals(null, AssistantToolSafety.resolveLightControlValue("unknown"))

        assertEquals(1, AssistantToolSafety.resolveMirrorFoldValue("fold"))
        assertEquals(2, AssistantToolSafety.resolveMirrorFoldValue("unfold"))

        assertEquals(1, AssistantToolSafety.resolveLasModeValue("ldw"))
        assertEquals(2, AssistantToolSafety.resolveLasModeValue("lka"))
        assertEquals(3, AssistantToolSafety.resolveLasModeValue("off"))

        assertEquals(1, AssistantToolSafety.resolveFcwSensitivityValue("standard"))
        assertEquals(2, AssistantToolSafety.resolveFcwSensitivityValue("near"))
        assertEquals(3, AssistantToolSafety.resolveFcwSensitivityValue("far"))

        assertEquals(30, AssistantToolSafety.resolveFollowMeHomeValue("30s"))
        assertEquals(60, AssistantToolSafety.resolveFollowMeHomeValue("60s"))
        assertEquals(3, AssistantToolSafety.resolveFollowMeHomeValue("off"))

        assertEquals(1, AssistantToolSafety.resolveTurnFlashCountValue(3))
        assertEquals(2, AssistantToolSafety.resolveTurnFlashCountValue(5))
        assertEquals(3, AssistantToolSafety.resolveTurnFlashCountValue(7))
        assertEquals(null, AssistantToolSafety.resolveTurnFlashCountValue(4))

        assertEquals(1, AssistantToolSafety.resolveHvacCustomModeValue("eco"))
        assertEquals(2, AssistantToolSafety.resolveHvacCustomModeValue("comfort"))
        assertEquals(3, AssistantToolSafety.resolveHvacCustomModeValue("strong"))

        assertEquals(1, AssistantToolSafety.resolveEpsModeValue("eco"))
        assertEquals(2, AssistantToolSafety.resolveEpsModeValue("comfort"))
        assertEquals(3, AssistantToolSafety.resolveEpsModeValue("sport"))

        assertEquals(1, AssistantToolSafety.resolveEqModeValue("pop"))
        assertEquals(2, AssistantToolSafety.resolveEqModeValue("rock"))
        assertEquals(255, AssistantToolSafety.resolveEqModeValue("custom"))

        assertEquals(1, AssistantToolSafety.resolveHeadrestValue("only"))
        assertEquals(2, AssistantToolSafety.resolveHeadrestValue("assist"))
        assertEquals(3, AssistantToolSafety.resolveHeadrestValue("off"))

        assertEquals(1, AssistantToolSafety.resolveRadioBandValue("fm"))
        assertEquals(2, AssistantToolSafety.resolveRadioBandValue("am"))
    }

    @Test
    fun fastPathRouter_routesExpandedCommandsWithoutCollidingWithDriveModeOrOpenApp() {
        val acMax = AssistantFastPathRouter.route("включи ac max")
        assertEquals("set_climate", acMax?.tool)
        assertEquals("on", acMax?.stringArgs?.get("ac_max"))

        val frontDefrost = AssistantFastPathRouter.route("включи обдув лобового")
        assertEquals("set_climate", frontDefrost?.tool)
        assertEquals("on", frontDefrost?.stringArgs?.get("front_defrost"))

        val climateMode = AssistantFastPathRouter.route("режим климата эко")
        assertEquals("set_climate", climateMode?.tool)
        assertEquals("eco", climateMode?.stringArgs?.get("custom_mode"))

        val headlights = AssistantFastPathRouter.route("режим фар ближний")
        assertEquals("set_body", headlights?.tool)
        assertEquals("light_control", headlights?.stringArgs?.get("target"))
        assertEquals("low", headlights?.stringArgs?.get("state"))

        val wiperService = AssistantFastPathRouter.route("включи сервисный режим дворников")
        assertEquals("set_body", wiperService?.tool)
        assertEquals("wiper_maintenance", wiperService?.stringArgs?.get("target"))
        assertEquals("on", wiperService?.stringArgs?.get("state"))

        val eps = AssistantFastPathRouter.route("режим руля спорт")
        assertEquals("set_drive_mode", eps?.tool)
        assertEquals("sport", eps?.stringArgs?.get("eps_mode"))
        assertEquals(null, eps?.stringArgs?.get("mode"))

        val espOff = AssistantFastPathRouter.route("отключи esp")
        assertEquals("set_adas", espOff?.tool)
        assertEquals("esc_off", espOff?.stringArgs?.get("target"))
        assertEquals("on", espOff?.stringArgs?.get("state"))

        val lkaOff = AssistantFastPathRouter.route("выключи удержание в полосе")
        assertEquals("set_adas", lkaOff?.tool)
        assertEquals("las_mode", lkaOff?.stringArgs?.get("target"))
        assertEquals("off", lkaOff?.stringArgs?.get("state"))

        val hudHeight = AssistantFastPathRouter.route("высота hud 7")
        assertEquals("set_display", hudHeight?.tool)
        assertEquals(7, hudHeight?.intArgs?.get("hud_height"))

        val icmAuto = AssistantFastPathRouter.route("яркость приборки авто")
        assertEquals("set_display", icmAuto?.tool)
        assertEquals("auto", icmAuto?.stringArgs?.get("icm_brightness_mode"))

        val bass = AssistantFastPathRouter.route("бас минус 3")
        assertEquals("set_audio", bass?.tool)
        assertEquals(-3, bass?.intArgs?.get("eq_bass"))

        val eqRock = AssistantFastPathRouter.route("эквалайзер рок")
        assertEquals("set_audio", eqRock?.tool)
        assertEquals("rock", eqRock?.stringArgs?.get("eq_mode"))

        val like = AssistantFastPathRouter.route("поставь лайк")
        assertEquals("set_audio", like?.tool)
        assertEquals("like", like?.stringArgs?.get("action"))

        val radioFm = AssistantFastPathRouter.route("радио fm")
        assertEquals("set_audio", radioFm?.tool)
        assertEquals("fm", radioFm?.stringArgs?.get("radio_band"))

        for (phrase in listOf("включи радио", "открой радио", "open radio", "turn on radio")) {
            val openRadio = AssistantFastPathRouter.route(phrase)
            assertEquals(phrase, "open_app", openRadio?.tool)
            assertEquals(phrase, "радио", openRadio?.stringArgs?.get("query"))
        }
        assertTrue(AssistantTools.isRadioAppQuery("радио"))
        assertTrue(AssistantTools.isRadioAppQuery("radio"))
        assertTrue(AssistantTools.isRadioAppQuery("com.wt.multimedia.local"))
        assertEquals(
            "com.wt.multimedia.local" to "Мультимедиа",
            AssistantAppMatcher.findBestMatch(
                "radio",
                listOf(
                    "com.mengbo.radio" to "Radio",
                    "com.wt.multimedia.local" to "Мультимедиа",
                ),
            ),
        )

        val recOn = AssistantFastPathRouter.route("включи регистратор")
        assertEquals("open_camera", recOn?.tool)
        assertEquals("rec_on", recOn?.stringArgs?.get("action"))

        // New vehicle keywords must never be misrouted to open_app.
        assertEquals(null, AssistantFastPathRouter.route("открой проекцию странную") { true })
        assertEquals(null, AssistantFastPathRouter.route("открой регистратор непонятный") { true })
    }

    @Test
    fun getStatusTool_parserAndFastPathAndFormatter() {
        assertTrue(AssistantToolParser.ALLOWED_TOOLS.contains("get_status"))
        assertTrue(AssistantLlmEngine.TOOL_CALL_GBNF.contains("get_status"))
        assertTrue(AssistantLlmEngine.SYSTEM_PROMPT.contains("get_status"))

        // "как дела?" variants route to full summary report.
        for (phrase in listOf("как дела?", "как у нас дела?", "как дела у машины?", "что с машиной", "диагностика")) {
            val match = AssistantFastPathRouter.route(phrase)
            assertEquals(phrase, "get_status", match?.tool)
            assertEquals(phrase, "summary", match?.stringArgs?.get("metric"))
        }

        // Individual sensor queries including question marks.
        val cases = listOf(
            "какая температура за бортом?" to "outside_temp",
            "температура в салоне?" to "inside_temp",
            "температура двигателя" to "engine_temp",
            "температура масла в кпп" to "gearbox_temp",
            "давление в шинах?" to "tire_pressure",
            "температура шин" to "tire_temp",
            "сколько топлива осталось?" to "fuel",
            "какой запас хода?" to "range",
            "какой расход?" to "consumption",
            "текущий расход?" to "current_consumption",
            "мгновенный расход" to "current_consumption",
            "расход за поездку?" to "trip_consumption",
            "общий расход?" to "overall_consumption",
            "средний расход за всё время" to "overall_consumption",
            "напряжение аккумулятора?" to "battery",
            "какой пробег?" to "odometer",
            "общий пробег" to "odometer",
            "пробег за поездку" to "trip",
            "сколько до то?" to "maintenance",
            "качество воздуха?" to "air_quality",
            "время поездки?" to "trip_time",
            "сколько едем?" to "trip_time",
            "время в пути?" to "trip_time",
            "общее время работы" to "total_stats",
            "моточасы" to "total_stats",
            "сводка поездки" to "trip",
            "есть ли ошибки?" to "alerts",
        )
        for ((text, expectedMetric) in cases) {
            val match = AssistantFastPathRouter.route(text)
            assertEquals(text, "get_status", match?.tool)
            assertEquals(text, expectedMetric, match?.stringArgs?.get("metric"))
        }

        // Action commands must not be captured as status queries.
        assertEquals("set_climate", AssistantFastPathRouter.route("поставь температуру 22")?.tool)
        assertEquals("weather_tomorrow", AssistantFastPathRouter.route("какая завтра погода")?.stringArgs?.get("metric"))

        val snapshot = VehicleStatusSnapshot(
            alerts = listOf("Низкое давление в шинах"),
            outsideTempC = -3f,
            insideTempC = 21.5f,
            engineTempC = 88f,
            gearboxOilTempC = 74,
            tireFlBar = 2.3f,
            tireFrBar = 2.3f,
            tireRlBar = 2.2f,
            tireRrBar = 2.1f,
            tireFlTempC = 12,
            tireFrTempC = 12,
            tireRlTempC = 11,
            tireRrTempC = 10,
            fuelPercent = 54,
            fuelLiters = 31.2f,
            rangeKm = 340,
            currentConsumption = 7.5f,
            tripAvgConsumption = 8.4f,
            overallAvgConsumption = 9.7f,
            voltageV = 14.1f,
            odometerKm = 24500,
            totalMotorHours = 612.5f,
            maintenanceKm = 5500,
            outsidePm25 = 38,
            insidePm25 = 12,
            tripDistanceKm = 18.4f,
            tripDurationSec = 1560L,
            tripAvgSpeedKmh = 42f,
            tripFuelLiters = 1.6f,
        )
        val summary = AssistantVehicleStatusFormatter.format("summary", snapshot)
        assertTrue(summary.contains("Ошибки (1): Низкое давление в шинах"))
        assertTrue(summary.contains("улица -3°"))
        assertTrue(summary.contains("салон 21.5°"))
        assertTrue(summary.contains("двиг. 88°"))
        assertTrue(summary.contains("КПП 74°"))
        assertTrue(summary.contains("Шины: ПЛ 2.3/12°"))
        assertTrue(summary.contains("54% (31.2 л)"))
        assertTrue(summary.contains("ход 340 км"))
        assertTrue(summary.contains("текущий расход 7.5 л/100"))
        assertTrue(summary.contains("АКБ 14.1 В"))
        assertTrue(summary.contains("Всего: пробег 24500 км · ср. расход 9.7 л/100 · моточасы 612.5 ч · до ТО 5500 км"))
        assertTrue(summary.contains("PM2.5: салон 12 / улица 38"))
        assertTrue(summary.contains("Текущая поездка: 18.4 км · 26 мин · ср. 42 км/ч · 8.4 л/100 · 1.6 л"))

        assertEquals(
            "Расход (л/100 км): текущий 7.5, за поездку 8.4",
            AssistantVehicleStatusFormatter.format("consumption", snapshot),
        )
        assertEquals(
            "Текущий расход: 7.5 л/100 км",
            AssistantVehicleStatusFormatter.format("current_consumption", snapshot),
        )
        assertEquals(
            "Расход за поездку: 8.4 л/100 км · потрачено 1.6 л",
            AssistantVehicleStatusFormatter.format("trip_consumption", snapshot),
        )
        assertEquals(
            "Общий средний расход: 9.7 л/100 км",
            AssistantVehicleStatusFormatter.format("overall_consumption", snapshot),
        )
        assertEquals(
            "Время поездки: 26 мин",
            AssistantVehicleStatusFormatter.format("trip_time", snapshot),
        )
        assertEquals(
            "Всего: пробег 24500 км · ср. расход 9.7 л/100 · моточасы 612.5 ч · до ТО 5500 км",
            AssistantVehicleStatusFormatter.format("total_stats", snapshot),
        )
        assertEquals(
            "общий пробег 24500 км · до ТО 5500 км",
            AssistantVehicleStatusFormatter.format("odometer", snapshot),
        )
        assertEquals("Ошибок и предупреждений нет", AssistantVehicleStatusFormatter.format("alerts", VehicleStatusSnapshot()))
        assertEquals("За бортом -3°C", AssistantVehicleStatusFormatter.format("outside_temp", snapshot))
        assertEquals("Запас хода: 340 км", AssistantVehicleStatusFormatter.format("range", snapshot))
        assertEquals("Температура за бортом: Нет данных", AssistantVehicleStatusFormatter.format("outside_temp", VehicleStatusSnapshot()))
        assertEquals("battery", AssistantToolSafety.resolveStatusMetric("voltage"))
        assertEquals("gearbox_temp", AssistantToolSafety.resolveStatusMetric("oil_temp"))
        assertEquals("trip_time", AssistantToolSafety.resolveStatusMetric("trip_duration"))
        assertEquals("current_consumption", AssistantToolSafety.resolveStatusMetric("instant_fuel"))
        assertEquals("overall_consumption", AssistantToolSafety.resolveStatusMetric("lifetime_consumption"))
    }

    @Test
    fun vadHighPassFilter_attenuatesLowRumbleAndPreservesSpeechBand() {
        val sampleRate = AssistantConfig.SAMPLE_RATE
        val sampleCount = 1600 // 100 ms
        val lowFreqFilter = VadHighPassFilter(sampleRate, AssistantAudioEngine.VAD_HPF_CUTOFF_HZ)
        val highFreqFilter = VadHighPassFilter(sampleRate, AssistantAudioEngine.VAD_HPF_CUTOFF_HZ)

        var lowSqSum = 0.0
        var highSqSum = 0.0
        var measuredSamples = 0
        for (i in 0 until sampleCount) {
            val t = i.toDouble() / sampleRate
            val lowSample = (0.5 * kotlin.math.sin(2.0 * Math.PI * 60.0 * t)).toFloat()
            val highSample = (0.5 * kotlin.math.sin(2.0 * Math.PI * 1000.0 * t)).toFloat()
            val lowOut = lowFreqFilter.process(lowSample)
            val highOut = highFreqFilter.process(highSample)
            // Skip initial transient (first 20 ms)
            if (i >= 320) {
                lowSqSum += lowOut * lowOut
                highSqSum += highOut * highOut
                measuredSamples++
            }
        }
        val lowRms = kotlin.math.sqrt(lowSqSum / measuredSamples)
        val highRms = kotlin.math.sqrt(highSqSum / measuredSamples)
        val inputRms = 0.5 / kotlin.math.sqrt(2.0)

        assertTrue("60 Hz rumble should be strongly attenuated, got rms=$lowRms", lowRms < inputRms * 0.1)
        assertTrue("1000 Hz speech band should pass with minimal loss, got rms=$highRms", highRms > inputRms * 0.9)

        lowFreqFilter.reset()
        assertEquals(0f, lowFreqFilter.process(0f), 0.0001f)
    }

    @Test
    fun extractRawSegmentOrFallback_slicesMatchingPcmAndFallsBackWhenOutOfBounds() {
        val pcmSamples = shortArrayOf(0, 16384, -16384, 8192, -8192, 4096)
        val pcmBytes = ByteArray(pcmSamples.size * 2)
        for (i in pcmSamples.indices) {
            val s = pcmSamples[i].toInt()
            pcmBytes[i * 2] = (s and 0xFF).toByte()
            pcmBytes[i * 2 + 1] = ((s shr 8) and 0xFF).toByte()
        }

        val vadFiltered = floatArrayOf(0.01f, 0.02f, 0.03f)
        val extracted = AssistantAudioEngine.extractRawSegmentOrFallback(
            vadSegmentSamples = vadFiltered,
            segmentStart = 1L,
            postCuePcm = pcmBytes,
        )
        assertEquals(3, extracted.size)
        assertEquals(16384 / 32768.0f, extracted[0], 0.0001f)
        assertEquals(-16384 / 32768.0f, extracted[1], 0.0001f)
        assertEquals(8192 / 32768.0f, extracted[2], 0.0001f)

        val fallbackOutOfBounds = AssistantAudioEngine.extractRawSegmentOrFallback(
            vadSegmentSamples = vadFiltered,
            segmentStart = 5L,
            postCuePcm = pcmBytes,
        )
        assertTrue(fallbackOutOfBounds === vadFiltered)

        val fallbackNegativeStart = AssistantAudioEngine.extractRawSegmentOrFallback(
            vadSegmentSamples = vadFiltered,
            segmentStart = -1L,
            postCuePcm = pcmBytes,
        )
        assertTrue(fallbackNegativeStart === vadFiltered)
    }

    @Test
    fun computeDuckVolume_ducksAudibleLevelsWithoutMutingOrRaising() {
        // Media (max=15)
        assertEquals(0, AssistantAudioDucker.computeDuckVolume(0, 15, AssistantAudioDucker.MEDIA_DUCK_RATIO, AssistantAudioDucker.MEDIA_DUCK_CAP_RATIO))
        assertEquals(1, AssistantAudioDucker.computeDuckVolume(1, 15, AssistantAudioDucker.MEDIA_DUCK_RATIO, AssistantAudioDucker.MEDIA_DUCK_CAP_RATIO))
        assertEquals(1, AssistantAudioDucker.computeDuckVolume(4, 15, AssistantAudioDucker.MEDIA_DUCK_RATIO, AssistantAudioDucker.MEDIA_DUCK_CAP_RATIO))
        assertEquals(3, AssistantAudioDucker.computeDuckVolume(10, 15, AssistantAudioDucker.MEDIA_DUCK_RATIO, AssistantAudioDucker.MEDIA_DUCK_CAP_RATIO))
        assertEquals(3, AssistantAudioDucker.computeDuckVolume(15, 15, AssistantAudioDucker.MEDIA_DUCK_RATIO, AssistantAudioDucker.MEDIA_DUCK_CAP_RATIO))

        // Media (A10 max=31)
        assertEquals(6, AssistantAudioDucker.computeDuckVolume(31, 31, AssistantAudioDucker.MEDIA_DUCK_RATIO, AssistantAudioDucker.MEDIA_DUCK_CAP_RATIO))
        assertEquals(5, AssistantAudioDucker.computeDuckVolume(20, 31, AssistantAudioDucker.MEDIA_DUCK_RATIO, AssistantAudioDucker.MEDIA_DUCK_CAP_RATIO))

        // Navigation & alerts (max=10, minWhenAudible=0)
        assertEquals(0, AssistantAudioDucker.computeDuckVolume(0, 10, AssistantAudioDucker.ALERT_DUCK_RATIO, AssistantAudioDucker.ALERT_DUCK_CAP_RATIO, AssistantAudioDucker.ALERT_MIN_WHEN_AUDIBLE))
        assertEquals(0, AssistantAudioDucker.computeDuckVolume(1, 10, AssistantAudioDucker.ALERT_DUCK_RATIO, AssistantAudioDucker.ALERT_DUCK_CAP_RATIO, AssistantAudioDucker.ALERT_MIN_WHEN_AUDIBLE))
        assertEquals(0, AssistantAudioDucker.computeDuckVolume(3, 10, AssistantAudioDucker.ALERT_DUCK_RATIO, AssistantAudioDucker.ALERT_DUCK_CAP_RATIO, AssistantAudioDucker.ALERT_MIN_WHEN_AUDIBLE))
        assertEquals(1, AssistantAudioDucker.computeDuckVolume(5, 10, AssistantAudioDucker.ALERT_DUCK_RATIO, AssistantAudioDucker.ALERT_DUCK_CAP_RATIO, AssistantAudioDucker.ALERT_MIN_WHEN_AUDIBLE))
        assertEquals(1, AssistantAudioDucker.computeDuckVolume(10, 10, AssistantAudioDucker.ALERT_DUCK_RATIO, AssistantAudioDucker.ALERT_DUCK_CAP_RATIO, AssistantAudioDucker.ALERT_MIN_WHEN_AUDIBLE))
    }

    @Test
    fun duckAndroidStreamsAvoidingAliases_skipsStreamsAliasedToMusic() {
        val volumes = mutableMapOf(3 to 14, 10 to 14, 4 to 3)
        val setValue: (Int, Int) -> Unit = { stream, value ->
            if (stream == 3 || stream == 10) {
                volumes[3] = value
                volumes[10] = value
            } else {
                volumes[stream] = value
            }
        }
        val saved = ArrayList<AssistantAudioDucker.SavedStreamVolume>()
        val summary = ArrayList<String>()

        AssistantAudioDucker.duckAndroidStreamsAvoidingAliases(
            specs = listOf(
                AssistantAudioDucker.DuckStreamSpec(3, "MUSIC", AssistantAudioDucker.MEDIA_DUCK_RATIO, AssistantAudioDucker.MEDIA_DUCK_CAP_RATIO, AssistantAudioDucker.MEDIA_MIN_WHEN_AUDIBLE),
                AssistantAudioDucker.DuckStreamSpec(10, "NAVI", AssistantAudioDucker.ALERT_DUCK_RATIO, AssistantAudioDucker.ALERT_DUCK_CAP_RATIO, AssistantAudioDucker.ALERT_MIN_WHEN_AUDIBLE),
                AssistantAudioDucker.DuckStreamSpec(4, "ALARM", AssistantAudioDucker.ALERT_DUCK_RATIO, AssistantAudioDucker.ALERT_DUCK_CAP_RATIO, AssistantAudioDucker.ALERT_MIN_WHEN_AUDIBLE),
            ),
            isMuted = { false },
            getVolume = { volumes.getValue(it) },
            getMaxVolume = { if (it == 4) 7 else 15 },
            setVolume = setValue,
            savedOut = saved,
            summaryOut = summary,
        )

        assertEquals(3, volumes[3])
        assertEquals(3, volumes[10])
        assertEquals(0, volumes[4])
        assertEquals(listOf(3, 4), saved.map { it.stream })
        assertEquals(listOf(14, 3), saved.map { it.originalVolume })
    }

    @Test
    fun fastPathRouter_routesCruiseAndSmartCruiseWithoutHittingLaneKeepOrOpenApp() {
        val cruiseOn = AssistantFastPathRouter.route("включи круиз контроль")
        assertEquals("set_adas", cruiseOn?.tool)
        assertEquals("cruise", cruiseOn?.stringArgs?.get("target"))
        assertEquals("on", cruiseOn?.stringArgs?.get("state"))

        val cruiseHyphen = AssistantFastPathRouter.route("включи круиз-контроль")
        assertEquals("cruise", cruiseHyphen?.stringArgs?.get("target"))
        assertEquals("on", cruiseHyphen?.stringArgs?.get("state"))

        val cruiseShort = AssistantFastPathRouter.route("включи круиз")
        assertEquals("cruise", cruiseShort?.stringArgs?.get("target"))
        assertEquals("on", cruiseShort?.stringArgs?.get("state"))

        val cruiseOff = AssistantFastPathRouter.route("выключи круиз контроль")
        assertEquals("cruise", cruiseOff?.stringArgs?.get("target"))
        assertEquals("off", cruiseOff?.stringArgs?.get("state"))

        val accLatin = AssistantFastPathRouter.route("включи acc")
        assertEquals("cruise", accLatin?.stringArgs?.get("target"))
        assertEquals("on", accLatin?.stringArgs?.get("state"))

        val accCyrillic = AssistantFastPathRouter.route("включи асс")
        assertEquals("cruise", accCyrillic?.stringArgs?.get("target"))
        assertEquals("on", accCyrillic?.stringArgs?.get("state"))

        val smartOn = AssistantFastPathRouter.route("включи умный круиз контроль")
        assertEquals("set_adas", smartOn?.tool)
        assertEquals("smart_cruise", smartOn?.stringArgs?.get("target"))
        assertEquals("on", smartOn?.stringArgs?.get("state"))

        val smartShort = AssistantFastPathRouter.route("включи умный круиз")
        assertEquals("smart_cruise", smartShort?.stringArgs?.get("target"))
        assertEquals("on", smartShort?.stringArgs?.get("state"))

        val smartOff = AssistantFastPathRouter.route("отключи умный круиз")
        assertEquals("smart_cruise", smartOff?.stringArgs?.get("target"))
        assertEquals("off", smartOff?.stringArgs?.get("state"))

        val ngpPhrase = AssistantFastPathRouter.route("включи интеллектуальный круиз")
        assertEquals("ngp", ngpPhrase?.stringArgs?.get("target"))
        assertEquals("on", ngpPhrase?.stringArgs?.get("state"))

        // Must never misroute to open_app or collide with unrelated Cyrillic words containing "асс".
        assertEquals(null, AssistantFastPathRouter.route("открой круиз непонятный") { true })
        assertEquals(null, AssistantFastPathRouter.route("включи ассистент") { false })
        assertEquals(null, AssistantFastPathRouter.route("открой пассажир") { false })
    }

    @Test
    fun cruiseHelpers_resolveNgpAvailabilityAndSmartCruiseSpeedTarget() {
        assertFalse(isNgpAvailableForCruise(isConventionalCruise = true, tjaIcaState = MbCanBinaryState.On))
        assertFalse(isNgpAvailableForCruise(isConventionalCruise = true, tjaIcaState = MbCanBinaryState.Unknown))
        assertFalse(isNgpAvailableForCruise(isConventionalCruise = false, tjaIcaState = MbCanBinaryState.Unavailable("n/a")))
        assertTrue(isNgpAvailableForCruise(isConventionalCruise = false, tjaIcaState = MbCanBinaryState.Off))
        assertTrue(isNgpAvailableForCruise(isConventionalCruise = false, tjaIcaState = MbCanBinaryState.On))
        assertTrue(isNgpAvailableForCruise(isConventionalCruise = false, tjaIcaState = MbCanBinaryState.Unknown))

        assertEquals(109, computeSmartCruiseTargetSpeed(speedLimitKmh = 90, speedOffsetKmh = 19))
        assertEquals(30, computeSmartCruiseTargetSpeed(speedLimitKmh = 20, speedOffsetKmh = 5))
        assertEquals(160, computeSmartCruiseTargetSpeed(speedLimitKmh = 150, speedOffsetKmh = 20))
        assertEquals(2_000L, LauncherCruisePresetController.SMART_CRUISE_SPEED_LIMIT_DELAY_MS)
    }

    @Test
    fun resolveContactCallDecision_prioritizesQuickDialAndReturnsChoicesForMultipleNumbers() {
        val quickDial = listOf(
            LauncherPhonePreset(id = "ph_1", name = "Мама", number = "+79001112233"),
        )
        val phoneBook = listOf(
            PhoneBookContact(
                id = "name:мама",
                name = "Мама",
                displayName = "Мама",
                sortLetter = "М",
                nameLetter = "M",
                numbers = listOf(
                    PhoneBookNumber("+7 900 111-22-33", "+79001112233", "79001112233"),
                    PhoneBookNumber("+7 900 999-88-77", "+79009998877", "79009998877"),
                ),
            ),
            PhoneBookContact(
                id = "name:борис",
                name = "Борис",
                displayName = "Борис",
                sortLetter = "Б",
                nameLetter = "B",
                numbers = listOf(
                    PhoneBookNumber("+7 901 000-00-01", "+79010000001", "79010000001"),
                ),
            ),
            PhoneBookContact(
                id = "name:алексей",
                name = "Алексей",
                displayName = "Алексей",
                sortLetter = "А",
                nameLetter = "A",
                numbers = listOf(
                    PhoneBookNumber("+7 902 111-11-11", "+79021111111", "79021111111"),
                    PhoneBookNumber("+7 902 222-22-22", "+79022222222", "79022222222"),
                ),
            ),
            PhoneBookContact(
                id = "name:иван дом",
                name = "Иван Дом",
                displayName = "Иван Дом",
                sortLetter = "И",
                nameLetter = "ID",
                numbers = listOf(PhoneBookNumber("+7 903 111-00-01", "+79031110001", "79031110001")),
            ),
            PhoneBookContact(
                id = "name:иван работа",
                name = "Иван Работа",
                displayName = "Иван Работа",
                sortLetter = "И",
                nameLetter = "IR",
                numbers = listOf(PhoneBookNumber("+7 903 222-00-02", "+79032220002", "79032220002")),
            ),
        )

        // 1. Quick-dial wins over phone book
        val mama = AssistantTools.resolveContactCallDecision("мама", quickDial, phoneBook)
        assertEquals(ContactCallDecision.Dial("Мама", "+79001112233"), mama)

        // 2. Single phone book number dials immediately
        val boris = AssistantTools.resolveContactCallDecision("Борис", quickDial, phoneBook)
        assertEquals(ContactCallDecision.Dial("Борис", "+79010000001"), boris)

        // 3. One contact with 2+ numbers returns Choose (does not dial)
        val alex = AssistantTools.resolveContactCallDecision("алексей", quickDial, phoneBook)
        assertTrue(alex is ContactCallDecision.Choose)
        alex as ContactCallDecision.Choose
        assertEquals("Выберите телефон: Алексей", alex.message)
        assertEquals(listOf("+79021111111", "+79022222222"), alex.choices.map { it.dialNumber })
        assertEquals(listOf("Алексей", "Алексей"), alex.choices.map { it.label })

        // 4. Multiple matching contacts include contact name in labels
        val ivan = AssistantTools.resolveContactCallDecision("иван", quickDial, phoneBook)
        assertTrue(ivan is ContactCallDecision.Choose)
        ivan as ContactCallDecision.Choose
        assertEquals("Выберите телефон", ivan.message)
        assertEquals(2, ivan.choices.size)
        assertTrue(ivan.choices[0].label.contains("Иван Дом"))
        assertTrue(ivan.choices[1].label.contains("Иван Работа"))

        // 5. Missing contact returns NotFound
        val missing = AssistantTools.resolveContactCallDecision("неизвестный", quickDial, phoneBook)
        assertTrue(missing is ContactCallDecision.NotFound)
    }

    @Test
    fun lookCameraFastPath_parsesAllDirectionsAndQuestions() {
        val front = AssistantFastPathRouter.route("Посмотри вперед, есть ли свободное место?")
        assertEquals("open_camera", front?.tool)
        assertEquals("snap", front?.stringArgs?.get("action"))
        assertEquals("front", front?.stringArgs?.get("direction"))
        assertEquals("есть ли свободное место?", front?.stringArgs?.get("question"))

        val rear = AssistantFastPathRouter.route("посмотри назад и скажи далеко ли стена")
        assertEquals("open_camera", rear?.tool)
        assertEquals("rear", rear?.stringArgs?.get("direction"))
        assertEquals("далеко ли стена", rear?.stringArgs?.get("question"))

        val left = AssistantFastPathRouter.route("Глянь влево")
        assertEquals("open_camera", left?.tool)
        assertEquals("left", left?.stringArgs?.get("direction"))
        assertNull(left?.stringArgs?.get("question"))

        val right = AssistantFastPathRouter.route("Посмотри вправо: едет ли машина?")
        assertEquals("open_camera", right?.tool)
        assertEquals("right", right?.stringArgs?.get("direction"))
        assertEquals("едет ли машина?", right?.stringArgs?.get("question"))

        val en = AssistantFastPathRouter.route("Look back, is there a car behind me?")
        assertEquals("open_camera", en?.tool)
        assertEquals("rear", en?.stringArgs?.get("direction"))
        assertEquals("is there a car behind me?", en?.stringArgs?.get("question"))

        assertEquals("front", AssistantTools.normalizeCameraDirection("вперёд"))
        assertEquals("rear", AssistantTools.normalizeCameraDirection("сзади"))
        assertEquals("left", AssistantTools.normalizeCameraDirection("налево"))
        assertEquals("right", AssistantTools.normalizeCameraDirection("справа"))
        assertNull(AssistantTools.normalizeCameraDirection("вверх"))

        val fileName = AssistantOrchestrator.buildSnapshotPhotoFileName("FRONT!", 1_700_000_000_000L)
        assertTrue(fileName.startsWith("dcl_front_"))
        assertTrue(fileName.endsWith(".jpg"))
    }
}
