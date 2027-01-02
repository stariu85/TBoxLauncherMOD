package vad.dashing.tbox.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AssistantCloudAndYandexTest {

    @Test
    fun parseKeysText_supportsPlainTwoLinesAndWindowsNewlines() {
        val parsed = AssistantCloudKeys.parseKeysText("sk-test-deepseek-123456\r\nAQVN-test-yandex-abcdef1234\r\n")
        assertNotNull(parsed)
        assertEquals("sk-test-deepseek-123456", parsed!!.deepseekApiKey)
        assertEquals("AQVN-test-yandex-abcdef1234", parsed.yandexApiKey)
    }

    @Test
    fun parseKeysText_supportsLabeledLinesAndComments() {
        val raw = """
            # Test keys
            deepseek=sk-labeled-deepseek-987654
            yandex: AQVN-labeled-yandex-11223344
        """.trimIndent()
        val parsed = AssistantCloudKeys.parseKeysText(raw)
        assertNotNull(parsed)
        assertEquals("sk-labeled-deepseek-987654", parsed!!.deepseekApiKey)
        assertEquals("AQVN-labeled-yandex-11223344", parsed.yandexApiKey)
    }

    @Test
    fun parseKeysText_rejectsHtmlAndEmptyInput() {
        assertNull(AssistantCloudKeys.parseKeysText(""))
        assertNull(AssistantCloudKeys.parseKeysText("<!DOCTYPE html><html><body>Error</body></html>"))
        assertNull(AssistantCloudKeys.parseKeysText("short\nkey"))
    }

    @Test
    fun parseKeysText_handlesSingleLabeledKeyWithoutIndexError() {
        val parsed = AssistantCloudKeys.parseKeysText("yandex=AQVN-only-yandex-key-123456")
        assertNotNull(parsed)
        assertEquals("", parsed!!.deepseekApiKey)
        assertEquals("AQVN-only-yandex-key-123456", parsed.yandexApiKey)
    }

    @Test
    fun deepSeekBuildSystemPrompt_adaptsLanguageAndContext() {
        val ruPrompt = DeepSeekCloudFallback.buildSystemPrompt(
            query = "какая столица Франции",
            vehicleContext = "температура 22",
        )
        assertTrue(ruPrompt.contains("Jetour Dashing"))
        assertTrue(ruPrompt.contains("на русском языке"))
        assertTrue(ruPrompt.contains("температура 22"))

        val enPrompt = DeepSeekCloudFallback.buildSystemPrompt(
            query = "what is the capital of France",
            vehicleContext = "",
        )
        assertTrue(enPrompt.contains("in English"))
    }

    @Test
    fun pcm16LeToFloatArray_convertsLittleEndianSamples() {
        // 0, 16384 (0x4000), -32768 (0x8000)
        val bytes = byteArrayOf(
            0x00, 0x00,
            0x00, 0x40,
            0x00, 0x80.toByte(),
        )
        val samples = YandexSpeechKitTtsClient.pcm16LeToFloatArray(bytes)
        assertEquals(3, samples.size)
        assertEquals(0f, samples[0], 0.0001f)
        assertEquals(0.5f, samples[1], 0.0001f)
        assertEquals(-1f, samples[2], 0.0001f)
    }

    @Test
    fun yandexVoiceFromId_defaultsToMarina() {
        assertEquals(YandexSpeechKitVoice.MARINA, YandexSpeechKitVoice.fromId(null))
        assertEquals(YandexSpeechKitVoice.MARINA, YandexSpeechKitVoice.fromId("unknown"))
        assertEquals(YandexSpeechKitVoice.FILIPP, YandexSpeechKitVoice.fromId("filipp"))
    }

    @Test
    fun stripMarkdownForSpeech_removesFormattingAndLinks() {
        val input = "## Заголовок\n- **Жирный** текст и [ссылка](https://example.com) https://foo.bar\n```code```"
        val cleaned = AssistantTtsEngine.stripMarkdownForSpeech(input)
        assertEquals("Заголовок\nЖирный текст и ссылка", cleaned)
    }

    @Test
    fun resolveEffectiveKey_prefersManualKeyOverCloudKey() {
        assertEquals(
            "sk-manual-key-123",
            AssistantCloudKeys.resolveEffectiveKey(manualKey = "  sk-manual-key-123  ", cloudKey = "sk-cloud-456"),
        )
        assertEquals(
            "sk-cloud-456",
            AssistantCloudKeys.resolveEffectiveKey(manualKey = "   ", cloudKey = " sk-cloud-456 "),
        )
        assertEquals(
            "",
            AssistantCloudKeys.resolveEffectiveKey(manualKey = "", cloudKey = ""),
        )
    }

    @Test
    fun resolveKnownStatusMetric_returnsNullForUnknownOrCloudMetrics() {
        assertNull(AssistantToolSafety.resolveKnownStatusMetric("city"))
        assertNull(AssistantToolSafety.resolveKnownStatusMetric("weather"))
        assertNull(AssistantToolSafety.resolveKnownStatusMetric("news"))
        assertEquals("battery", AssistantToolSafety.resolveKnownStatusMetric("voltage"))
        assertEquals("summary", AssistantToolSafety.resolveStatusMetric("unknown_metric"))
    }

    @Test
    fun fastPathRouter_routesCityWeatherAndGeneralKnowledgeCorrectly() {
        val cityMatch = AssistantFastPathRouter.route("в каком городе мы сейчас?")
        assertNotNull(cityMatch)
        assertEquals("get_status", cityMatch!!.tool)
        assertEquals("city", cityMatch.stringArgs["metric"])

        val weatherMatch = AssistantFastPathRouter.route("погода?")
        assertNotNull(weatherMatch)
        assertEquals("get_status", weatherMatch!!.tool)
        assertEquals("weather", weatherMatch.stringArgs["metric"])

        val outsideTempMatch = AssistantFastPathRouter.route("какая погода за бортом?")
        assertNotNull(outsideTempMatch)
        assertEquals("get_status", outsideTempMatch!!.tool)
        assertEquals("outside_temp", outsideTempMatch.stringArgs["metric"])

        val otherCityWeather = AssistantFastPathRouter.route("какая погода в Сочи?")
        assertNotNull(otherCityWeather)
        assertEquals("delegate_to_cloud", otherCityWeather!!.tool)

        val generalRu = AssistantFastPathRouter.route("расскажи про солнечную систему")
        assertNotNull(generalRu)
        assertEquals("delegate_to_cloud", generalRu!!.tool)

        val whoIs = AssistantFastPathRouter.route("кто такой Гагарин?")
        assertNotNull(whoIs)
        assertEquals("delegate_to_cloud", whoIs!!.tool)

        val joke = AssistantFastPathRouter.route("расскажи анекдот")
        assertNotNull(joke)
        assertEquals("delegate_to_cloud", joke!!.tool)

        // Small talk and car status queries must stay local.
        assertEquals("reply_only", AssistantFastPathRouter.route("кто ты?")?.tool)
        assertEquals("reply_only", AssistantFastPathRouter.route("что ты умеешь?")?.tool)
        assertEquals("get_status", AssistantFastPathRouter.route("как дела?")?.tool)
        assertEquals("summary", AssistantFastPathRouter.route("как дела?")?.stringArgs?.get("metric"))
        assertNull(AssistantFastPathRouter.route("расскажи про машину")?.takeIf { it.tool == "delegate_to_cloud" })
    }

    @Test
    fun locationWeatherFormatting_producesReadableRuAndEnReplies() {
        assertEquals("пасмурно", AssistantLocationWeatherProvider.describeWmoCode(3, isRussian = true))
        assertEquals("light rain", AssistantLocationWeatherProvider.describeWmoCode(61, isRussian = false))

        val cityReply = AssistantLocationWeatherProvider.formatCityReply(
            AssistantCityInfo(city = "Казани", region = "Татарстан"),
            isRussian = true,
        )
        assertTrue(cityReply.contains("Казани"))
        assertTrue(cityReply.contains("Татарстан"))

        val weatherReply = AssistantLocationWeatherProvider.formatWeatherReply(
            AssistantWeatherInfo(
                tempC = -2.6,
                feelsLikeC = -7.2,
                humidityPct = 80,
                windKmh = 14.2,
                weatherCode = 71,
                minTempC = -5.0,
                maxTempC = -1.0,
                precipProbPct = 60,
                city = "Казань",
            ),
            isRussian = true,
        )
        assertTrue(weatherReply.contains("Казань"))
        assertTrue(weatherReply.contains("-3°C"))
        assertTrue(weatherReply.contains("ощущается как -7°C"))
        assertTrue(weatherReply.contains("небольшой снег"))
        assertTrue(weatherReply.contains("60%"))

        val fallback = AssistantLocationWeatherProvider.formatWeatherFallbackReply(
            outsideTempC = 4.2f,
            isRussian = true,
        )
        assertTrue(fallback.contains("+4°C"))

        val tomorrowReply = AssistantLocationWeatherProvider.formatTomorrowWeatherReply(
            AssistantWeatherInfo(
                tempC = -2.6,
                tomorrowWeatherCode = 61,
                tomorrowMinTempC = -1.0,
                tomorrowMaxTempC = 3.0,
                tomorrowPrecipProbPct = 70,
                city = "Казань",
            ),
            isRussian = true,
        )
        assertTrue(tomorrowReply.contains("Завтра"))
        assertTrue(tomorrowReply.contains("Казань"))
        assertTrue(tomorrowReply.contains("небольшой дождь"))
        assertTrue(tomorrowReply.contains("70%"))
    }

    @Test
    fun deepSeekToolRouteSystemPrompt_coversAllDirectToolsAndForbidsCloudDelegationLoop() {
        val prompt = DeepSeekCloudFallback.buildToolRouteSystemPrompt(
            vehicleContext = "Скорость: 0 км/ч",
        )
        for (tool in AssistantToolParser.ALLOWED_TOOLS) {
            if (tool == "delegate_to_cloud") continue
            assertTrue("Missing tool '$tool' in DeepSeek prompt", prompt.contains(tool))
        }
        assertTrue(prompt.contains("НЕ используй delegate_to_cloud"))
        assertTrue(prompt.contains("reply_only"))
        assertTrue(prompt.contains("snap"))
        assertTrue(prompt.contains("direction"))
        assertTrue(prompt.contains("question"))
        assertTrue(prompt.contains("Скорость: 0 км/ч"))
    }

    @Test
    fun deepSeekVisionPrompt_usesFlashModelAndIncludesDirectionAndQuestion() {
        assertEquals("deepseek-flash", DeepSeekCloudFallback.VISION_MODEL_NAME)
        val ruSys = DeepSeekCloudFallback.buildVisionSystemPrompt(
            question = "Есть ли машины сзади?",
            directionLabel = "назад",
            vehicleContext = "ск=0",
        )
        assertTrue(ruSys.contains("назад"))
        assertTrue(ruSys.contains("ск=0"))
        assertTrue(ruSys.contains("на русском"))
        assertEquals(
            "Камера: назад. Вопрос: Есть ли машины сзади?",
            DeepSeekCloudFallback.buildVisionUserText("Есть ли машины сзади?", "назад"),
        )

        val enSys = DeepSeekCloudFallback.buildVisionSystemPrompt(
            question = "Is there a pedestrian ahead?",
            directionLabel = "front",
            vehicleContext = "speed=0",
        )
        assertTrue(enSys.contains("front"))
        assertTrue(enSys.contains("in English"))
        assertEquals(
            "Camera: front. Question: Is there a pedestrian ahead?",
            DeepSeekCloudFallback.buildVisionUserText("Is there a pedestrian ahead?", "front"),
        )
    }
}
