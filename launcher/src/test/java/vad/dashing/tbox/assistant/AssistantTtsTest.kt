package vad.dashing.tbox.assistant

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.GZIPOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.io.path.createTempDirectory
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class AssistantTtsTest {

    @Test
    fun ttsModels_metadataAndVoiceLookup() {
        assertEquals(AssistantTtsModel.SUPERTONIC_3, AssistantTtsModel.fromId("supertonic3"))
        assertEquals(AssistantTtsModel.TERATTS_V2, AssistantTtsModel.fromId("teratts_v2"))
        assertEquals(AssistantTtsModel.SUPERTONIC_3, AssistantTtsModel.fromId("unknown"))

        assertEquals(10, AssistantTtsModel.SUPERTONIC_3.voices.size)
        assertEquals(10, AssistantTtsModel.TERATTS_V2.voices.size)
        assertEquals("f1", AssistantTtsModel.SUPERTONIC_3.findVoice("missing").id)
        assertEquals("ru_f1", AssistantTtsModel.TERATTS_V2.findVoice("missing").id)

        val enVoice = AssistantTtsModel.TERATTS_V2.findVoice("eng_m3")
        assertEquals(AssistantTtsModel.PREVIEW_TEXT_EN, AssistantTtsModel.TERATTS_V2.previewPhrase(enVoice, isRussianLocale = true))

        val ruVoice = AssistantTtsModel.TERATTS_V2.findVoice("ru_m5")
        assertEquals(AssistantTtsModel.PREVIEW_TEXT_RU, AssistantTtsModel.TERATTS_V2.previewPhrase(ruVoice, isRussianLocale = false))

        val multiVoice = AssistantTtsModel.SUPERTONIC_3.findVoice("m1")
        assertEquals(AssistantTtsModel.PREVIEW_TEXT_RU, AssistantTtsModel.SUPERTONIC_3.previewPhrase(multiVoice, isRussianLocale = true))
        assertEquals(AssistantTtsModel.PREVIEW_TEXT_EN, AssistantTtsModel.SUPERTONIC_3.previewPhrase(multiVoice, isRussianLocale = false))
    }

    @Test
    fun detectLanguage_distinguishesRuAndEn() {
        assertEquals("ru", TeraTtsTextProcessor.detectLanguage("Включаю климат на 22 градуса"))
        assertEquals("en", TeraTtsTextProcessor.detectLanguage("Setting climate to 22 degrees"))
        assertEquals("ru", TeraTtsTextProcessor.detectLanguage("12345", defaultLang = "ru"))
        assertEquals("en", TeraTtsTextProcessor.detectLanguage("12345", defaultLang = "en"))
    }

    @Test
    fun expandNumbers_ruAndEn() {
        assertEquals(
            "двадцать два градуса",
            TeraTtsTextProcessor.expandNumbers("22 градуса", "ru"),
        )
        assertEquals(
            "минус три целых пять",
            TeraTtsTextProcessor.expandNumbers("-3,5", "ru"),
        )
        assertEquals(
            "одна тысяча двести тридцать четыре",
            TeraTtsTextProcessor.expandNumbers("1234", "ru"),
        )
        assertEquals(
            "twenty two degrees",
            TeraTtsTextProcessor.expandNumbers("22 degrees", "en"),
        )
        assertEquals(
            "minus three point five",
            TeraTtsTextProcessor.expandNumbers("-3.5", "en"),
        )
    }

    @Test
    fun stressAndCapitalizationHelpers() {
        assertEquals("Пр+ивет", TeraTtsTextProcessor.transferStressMarkers("Привет", "пр+ивет"))
        assertEquals("ВклЮчаю", TeraTtsTextProcessor.matchCapitalization("ВклЮчаю", "включаю"))
        assertEquals(
            "аар+оновец" to "аар+оновец",
            TeraTtsTextProcessor.parseJsonStringPair(""" "аар+оновец": "аар+оновец", """),
        )
        assertEquals(
            "слово" to "сл+ово",
            TeraTtsTextProcessor.parseJsonStringPair(""" "слово": "сл+ово" """),
        )
    }

    @Test
    fun parseNpyFloat32_readsLittleEndianTensor() {
        val header = "{'descr': '<f4', 'fortran_order': False, 'shape': (1, 2, 2), }"
        val rawHeader = (header + " ").toByteArray(Charsets.US_ASCII)
        val totalHeader = 10 + rawHeader.size
        val padding = (16 - (totalHeader % 16)) % 16
        val paddedHeader = ByteArray(rawHeader.size + padding) { i ->
            if (i < rawHeader.size) rawHeader[i] else ' '.code.toByte()
        }
        paddedHeader[paddedHeader.lastIndex] = '\n'.code.toByte()

        val values = floatArrayOf(1.5f, -2.25f, 0.0f, 3.75f)
        val buf = ByteBuffer.allocate(10 + paddedHeader.size + values.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        buf.put(byteArrayOf(0x93.toByte(), 'N'.code.toByte(), 'U'.code.toByte(), 'M'.code.toByte(), 'P'.code.toByte(), 'Y'.code.toByte()))
        buf.put(1.toByte())
        buf.put(0.toByte())
        buf.putShort(paddedHeader.size.toShort())
        buf.put(paddedHeader)
        for (v in values) buf.putFloat(v)

        val parsed = TeraTtsTextProcessor.parseNpyFloat32(ByteArrayInputStream(buf.array()))
        assertArrayEquals(longArrayOf(1L, 2L, 2L), parsed.shape)
        assertArrayEquals(values, parsed.data, 1e-6f)
    }

    @Test
    fun streamingDictionary_appliesYoAndStressMarkers() {
        val dir = createTempDirectory("ruaccent_test").toFile()
        try {
            val yoFile = File(dir, "yo_words.json.gz")
            val accentsFile = File(dir, "accents.json.gz")
            writeGzipText(
                yoFile,
                """
                {
                 "елка": "ёлка",
                 "включает": "включает"
                }
                """.trimIndent(),
            )
            writeGzipText(
                accentsFile,
                """
                {
                 "ёлка": "ёлка",
                 "привет": "прив+ет"
                }
                """.trimIndent(),
            )
            val dict = TeraTtsTextProcessor.RuAccentStreamingDictionary(accentsFile, yoFile)
            assertEquals("Прив+ет, Ёлка и +о доме", dict.annotate("Привет, Елка и о доме"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun extractZipSafely_stripsSingleTopLevelFolderAndValidatesFiles() {
        val dir = createTempDirectory("tts_zip_test").toFile()
        try {
            val zipFile = File(dir, "tts_supertonic3_mobile.zip")
            ZipOutputStream(FileOutputStream(zipFile)).use { zos ->
                for (req in AssistantTtsModel.SUPERTONIC_3.requiredFiles) {
                    zos.putNextEntry(ZipEntry("wrapper/$req"))
                    zos.write(byteArrayOf(1, 2, 3, 4))
                    zos.closeEntry()
                }
            }
            val outDir = File(dir, "out")
            AssistantTtsStore.extractZipSafely(zipFile, outDir, AssistantTtsModel.SUPERTONIC_3)
            assertTrue(AssistantTtsStore.isModelInstalledInDir(outDir, AssistantTtsModel.SUPERTONIC_3))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun extractZipSafely_rejectsZipSlip() {
        val dir = createTempDirectory("tts_zipslip_test").toFile()
        try {
            val zipFile = File(dir, "evil.zip")
            ZipOutputStream(FileOutputStream(zipFile)).use { zos ->
                zos.putNextEntry(ZipEntry("../escape.txt"))
                zos.write("bad".toByteArray())
                zos.closeEntry()
            }
            val outDir = File(dir, "out")
            try {
                AssistantTtsStore.extractZipSafely(zipFile, outDir, AssistantTtsModel.SUPERTONIC_3)
                fail("Expected SecurityException for Zip-Slip entry")
            } catch (expected: SecurityException) {
                assertNotNull(expected.message)
                assertFalse(File(dir, "escape.txt").exists())
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun unicodeIndexerJson_parses65536Entries() {
        val entries = IntArray(65_536) { if (it == 'A'.code) 7 else -1 }
        val json = entries.joinToString(prefix = "[", postfix = "]", separator = ",")
        val parsed = TeraTtsTextProcessor.parseUnicodeIndexerJson(json)
        assertEquals(65_536, parsed.size)
        assertEquals(7, parsed['A'.code])
        assertEquals(-1, parsed['B'.code])
        val ids = TeraTtsTextProcessor.encodeTokenIds("AB", parsed)
        assertArrayEquals(longArrayOf(7L), ids)
    }

    @Test
    fun speechNormalizer_expandsRussianUnitsAndPlurals() {
        assertEquals(
            "Включаю NGP, через 2 секунды скорость 62 километра в час",
            AssistantSpeechNormalizer.normalizeForSpeech("Включаю NGP, через 2 с скорость 62 км/ч", "ru"),
        )
        assertEquals(
            "1 километр в час, 2 километра в час, 60 километров в час",
            AssistantSpeechNormalizer.normalizeForSpeech("1 км/ч, 2 км/ч, 60 км/ч", "ru"),
        )
        assertEquals(
            "Температура: 22 градуса Цельсия",
            AssistantSpeechNormalizer.normalizeForSpeech("Температура: 22°C", "ru"),
        )
        assertEquals(
            "За бортом -5 градусов Цельсия",
            AssistantSpeechNormalizer.normalizeForSpeech("За бортом -5°C", "ru"),
        )
        assertEquals(
            "1 градус, 2 градуса, 5 градусов, 22.5 градуса",
            AssistantSpeechNormalizer.normalizeForSpeech("1°, 2°, 5°, 22.5°", "ru"),
        )
        assertEquals(
            "Топливо: 64 процента (42.5 литра), ход 480 километров",
            AssistantSpeechNormalizer.normalizeForSpeech("Топливо: 64% (42.5 л) · ход 480 км", "ru"),
        )
        assertEquals(
            "Расход в литрах на сто километров: средний 8.7, мгновенный 12.1",
            AssistantSpeechNormalizer.normalizeForSpeech("Расход (л/100 км): средний 8.7, мгновенный 12.1", "ru"),
        )
        assertEquals(
            "расход 8.7 литра на сто километров",
            AssistantSpeechNormalizer.normalizeForSpeech("расход 8.7 л/100", "ru"),
        )
        assertEquals(
            "аккумулятор 12.6 вольта, пробег 15432 километра, до техобслуживания 4568 километров",
            AssistantSpeechNormalizer.normalizeForSpeech("АКБ 12.6 В · пробег 15432 км · до ТО 4568 км", "ru"),
        )
        assertEquals(
            "Поездка: 15.2 километра, 1 час 23 минуты, средняя 54 километра в час, 1.4 литра",
            AssistantSpeechNormalizer.normalizeForSpeech("Поездка: 15.2 км · 1 ч 23 мин · ср. 54 км/ч · 1.4 л", "ru"),
        )
        assertEquals(
            "Шины: переднее левое 2.3 бара, 25 градусов, переднее правое 2.4 бара, 26 градусов",
            AssistantSpeechNormalizer.normalizeForSpeech("Шины: ПЛ 2.3/25°, ПП 2.4/26°", "ru"),
        )
        assertEquals(
            "Дверь передняя левая, Ремень задний центральный, Обогрев руля включено",
            AssistantSpeechNormalizer.normalizeForSpeech("Дверь ПЛ, Ремень ЗЦ, Обогрев руля вкл", "ru"),
        )
        assertEquals(
            "Сопровождение домой: 30 секунд. Включаю 2500 оборотов в минуту",
            AssistantSpeechNormalizer.normalizeForSpeech("Сопровождение домой: 30 сек\nВключаю 2500 об/мин", "ru"),
        )
        assertEquals(
            "320 килопаскалей, 150 миллиметров, 5 киловатт, 102.5 мегагерца, 60 кадров в секунду",
            AssistantSpeechNormalizer.normalizeForSpeech("320 кПа, 150 мм, 5 кВт, 102.5 МГц, 60 FPS", "ru"),
        )
        assertEquals(
            "Включаю климат, то есть 22 градуса Цельсия",
            AssistantSpeechNormalizer.normalizeForSpeech("Включаю климат, то есть 22°C", "ru"),
        )
    }

    @Test
    fun speechNormalizer_expandsEnglishUnitsAndPlurals() {
        assertEquals(
            "Speed 1 kilometer per hour, cruise 90 kilometers per hour",
            AssistantSpeechNormalizer.normalizeForSpeech("Speed 1 km/h, cruise 90 km/h", "en"),
        )
        assertEquals(
            "Outside 22 degrees Celsius, battery 12.6 volts, range 450 kilometers",
            AssistantSpeechNormalizer.normalizeForSpeech("Outside 22°C, battery 12.6 V, range 450 km", "en"),
        )
        assertEquals(
            "Fuel 64 percent (42.5 liters), 8.2 liters per hundred kilometers, 2500 revolutions per minute",
            AssistantSpeechNormalizer.normalizeForSpeech("Fuel 64% (42.5 l), 8.2 l/100km, 2500 rpm", "en"),
        )
    }

    private fun writeGzipText(file: File, text: String) {
        val baos = ByteArrayOutputStream()
        GZIPOutputStream(baos).use { it.write(text.toByteArray(Charsets.UTF_8)) }
        file.writeBytes(baos.toByteArray())
    }
}
