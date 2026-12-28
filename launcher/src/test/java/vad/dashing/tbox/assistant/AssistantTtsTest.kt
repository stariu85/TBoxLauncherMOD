package vad.dashing.tbox.assistant

import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.io.path.createTempDirectory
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
        assertEquals(AssistantTtsModel.SUPERTONIC_3, AssistantTtsModel.fromId("teratts_v2"))
        assertEquals(AssistantTtsModel.SUPERTONIC_3, AssistantTtsModel.fromId("unknown"))

        assertEquals(10, AssistantTtsModel.SUPERTONIC_3.voices.size)
        assertEquals("f1", AssistantTtsModel.SUPERTONIC_3.findVoice("missing").id)

        val multiVoice = AssistantTtsModel.SUPERTONIC_3.findVoice("m1")
        assertEquals(AssistantTtsModel.PREVIEW_TEXT_RU, AssistantTtsModel.SUPERTONIC_3.previewPhrase(multiVoice, isRussianLocale = true))
        assertEquals(AssistantTtsModel.PREVIEW_TEXT_EN, AssistantTtsModel.SUPERTONIC_3.previewPhrase(multiVoice, isRussianLocale = false))
    }

    @Test
    fun detectLanguage_distinguishesRuAndEn() {
        assertEquals("ru", AssistantSpeechNormalizer.detectLanguage("Включаю климат на 22 градуса"))
        assertEquals("en", AssistantSpeechNormalizer.detectLanguage("Setting climate to 22 degrees"))
        assertEquals("ru", AssistantSpeechNormalizer.detectLanguage("12345", defaultLang = "ru"))
        assertEquals("en", AssistantSpeechNormalizer.detectLanguage("12345", defaultLang = "en"))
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

    @Test
    fun splitIntoSpeechChunks_splitsSentencesAndSemicolonsWithoutBreakingDecimals() {
        assertTrue(AssistantTtsEngine.splitIntoSpeechChunks("   ...  ").isEmpty())
        assertEquals(
            listOf("Готово."),
            AssistantTtsEngine.splitIntoSpeechChunks("Готово."),
        )
        assertEquals(
            listOf(
                "Привет!",
                "Я голосовой ассистент автомобиля.",
                "Включаю климат-контроль на 22 градуса.",
            ),
            AssistantTtsEngine.splitIntoSpeechChunks(AssistantTtsModel.PREVIEW_TEXT_RU),
        )
        assertEquals(
            listOf(
                "Климат 22 градуса;",
                "подогрев сиденья включено;",
                "фары авто",
            ),
            AssistantTtsEngine.splitIntoSpeechChunks("Климат 22 градуса; подогрев сиденья включено; фары авто"),
        )
        assertEquals(
            listOf(
                "Температура 22.5.",
                "Аккумулятор 12.6 вольта.",
            ),
            AssistantTtsEngine.splitIntoSpeechChunks("Температура 22.5. Аккумулятор 12.6 вольта."),
        )
    }

    @Test
    fun splitIntoSpeechChunks_splitsLongSegmentByClauses() {
        val longText = "Шины: переднее левое 2.3 бара, 25 градусов, переднее правое 2.4 бара, 26 градусов, " +
            "заднее левое 2.2 бара, 24 градуса, заднее правое 2.3 бара, 25 градусов"
        val chunks = AssistantTtsEngine.splitIntoSpeechChunks(longText, maxChunkChars = 70)
        assertTrue("Expected multiple chunks for long telemetry text, got $chunks", chunks.size >= 2)
        assertTrue("Each chunk should stay within maxChunkChars where possible: $chunks", chunks.all { it.length <= 70 })
        assertTrue("Decimal numbers must stay intact: $chunks", chunks.joinToString(" ").contains("2.3 бара"))
    }
}
