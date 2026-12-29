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
            "Включаю NGP, через две секунды скорость шестьдесят два километра в час",
            AssistantSpeechNormalizer.normalizeForSpeech("Включаю NGP, через 2 с скорость 62 км/ч", "ru"),
        )
        assertEquals(
            "один километр в час, два километра в час, шестьдесят километров в час",
            AssistantSpeechNormalizer.normalizeForSpeech("1 км/ч, 2 км/ч, 60 км/ч", "ru"),
        )
        assertEquals(
            "Температура: двадцать два градуса Цельсия",
            AssistantSpeechNormalizer.normalizeForSpeech("Температура: 22°C", "ru"),
        )
        assertEquals(
            "За бортом минус пять градусов Цельсия",
            AssistantSpeechNormalizer.normalizeForSpeech("За бортом -5°C", "ru"),
        )
        assertEquals(
            "один градус, два градуса, пять градусов, двадцать две целых пять десятых градуса",
            AssistantSpeechNormalizer.normalizeForSpeech("1°, 2°, 5°, 22.5°", "ru"),
        )
        assertEquals(
            "Топливо: шестьдесят четыре процента (сорок две целых пять десятых литра), ход четыреста восемьдесят километров",
            AssistantSpeechNormalizer.normalizeForSpeech("Топливо: 64% (42.5 л) · ход 480 км", "ru"),
        )
        assertEquals(
            "Расход в литрах на сто километров: средний восемь целых семь десятых, мгновенный двенадцать целых одна десятая",
            AssistantSpeechNormalizer.normalizeForSpeech("Расход (л/100 км): средний 8.7, мгновенный 12.1", "ru"),
        )
        assertEquals(
            "расход восемь целых семь десятых литра на сто километров",
            AssistantSpeechNormalizer.normalizeForSpeech("расход 8.7 л/100", "ru"),
        )
        assertEquals(
            "аккумулятор двенадцать целых шесть десятых вольта, пробег пятнадцать тысяч четыреста тридцать два километра, до техобслуживания четыре тысячи пятьсот шестьдесят восемь километров",
            AssistantSpeechNormalizer.normalizeForSpeech("АКБ 12.6 В · пробег 15432 км · до ТО 4568 км", "ru"),
        )
        assertEquals(
            "Поездка: пятнадцать целых две десятых километра, один час двадцать три минуты, средняя пятьдесят четыре километра в час, одна целая четыре десятых литра",
            AssistantSpeechNormalizer.normalizeForSpeech("Поездка: 15.2 км · 1 ч 23 мин · ср. 54 км/ч · 1.4 л", "ru"),
        )
        assertEquals(
            "Шины: переднее левое две целых три десятых бара, двадцать пять градусов, переднее правое две целых четыре десятых бара, двадцать шесть градусов",
            AssistantSpeechNormalizer.normalizeForSpeech("Шины: ПЛ 2.3/25°, ПП 2.4/26°", "ru"),
        )
        assertEquals(
            "Дверь передняя левая, Ремень задний центральный, Обогрев руля включено",
            AssistantSpeechNormalizer.normalizeForSpeech("Дверь ПЛ, Ремень ЗЦ, Обогрев руля вкл", "ru"),
        )
        assertEquals(
            "Сопровождение домой: тридцать секунд. Включаю две тысячи пятьсот оборотов в минуту",
            AssistantSpeechNormalizer.normalizeForSpeech("Сопровождение домой: 30 сек\nВключаю 2500 об/мин", "ru"),
        )
        assertEquals(
            "триста двадцать килопаскалей, сто пятьдесят миллиметров, пять киловатт, сто две целых пять десятых мегагерца, шестьдесят кадров в секунду",
            AssistantSpeechNormalizer.normalizeForSpeech("320 кПа, 150 мм, 5 кВт, 102.5 МГц, 60 FPS", "ru"),
        )
        assertEquals(
            "Включаю климат, то есть двадцать два градуса Цельсия",
            AssistantSpeechNormalizer.normalizeForSpeech("Включаю климат, то есть 22°C", "ru"),
        )
    }

    @Test
    fun speechNormalizer_spellsOutRussianFractionsFeminineTimeAndPhones() {
        assertEquals(
            "две целых три десятых бара",
            AssistantSpeechNormalizer.normalizeForSpeech("2.3 бар", "ru"),
        )
        assertEquals(
            "две целых пять сотых, две целых сто двадцать пять тысячных, два, минус пять целых пять десятых",
            AssistantSpeechNormalizer.normalizeForSpeech("2.05, 2.125, 2.0, -5.5", "ru"),
        )
        assertEquals(
            "одна целая одна десятая, ноль целых пять десятых, двадцать одна целая одна сотая",
            AssistantSpeechNormalizer.normalizeForSpeech("1.1, 0.5, 21.01", "ru"),
        )
        assertEquals(
            "одна секунда, двадцать одна минута, две миллисекунды, одна тысяча",
            AssistantSpeechNormalizer.normalizeForSpeech("1 с, 21 мин, 2 мс, 1000", "ru"),
        )
        assertEquals(
            "четырнадцать ноль пять, девять тридцать, двенадцать ноль ноль",
            AssistantSpeechNormalizer.normalizeForSpeech("14:05, 09:30, 12:00", "ru"),
        )
        assertEquals(
            "плюс семь девять один два три четыре пять шесть семь восемь девять",
            AssistantSpeechNormalizer.normalizeForSpeech("+79123456789", "ru"),
        )
    }

    @Test
    fun speechNormalizer_expandsEnglishUnitsAndPlurals() {
        assertEquals(
            "Speed one kilometer per hour, cruise ninety kilometers per hour",
            AssistantSpeechNormalizer.normalizeForSpeech("Speed 1 km/h, cruise 90 km/h", "en"),
        )
        assertEquals(
            "Outside twenty two degrees Celsius, battery twelve point six volts, range four hundred fifty kilometers",
            AssistantSpeechNormalizer.normalizeForSpeech("Outside 22°C, battery 12.6 V, range 450 km", "en"),
        )
        assertEquals(
            "Fuel sixty four percent (forty two point five liters), eight point two liters per hundred kilometers, two thousand five hundred revolutions per minute",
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
