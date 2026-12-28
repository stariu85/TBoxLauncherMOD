package vad.dashing.tbox.assistant

internal data class AssistantTtsVoice(
    val id: String,
    val labelRu: String,
    val labelEn: String,
    val sid: Int = 0,
    val primaryLang: String = "ru",
    val recommended: Boolean = false,
)

internal enum class AssistantTtsModel(
    val id: String,
    val dirName: String,
    val zipFileName: String,
    val approxSizeBytes: Long,
    val titleRu: String,
    val titleEn: String,
    val descriptionRu: String,
    val descriptionEn: String,
    val requiredFiles: List<String>,
    val defaultVoiceId: String,
    val voices: List<AssistantTtsVoice>,
) {
    SUPERTONIC_3(
        id = "supertonic3",
        dirName = "tts_supertonic3_mobile",
        zipFileName = "tts_supertonic3_mobile.zip",
        approxSizeBytes = 127L * 1024L * 1024L,
        titleRu = "Supertonic 3 (mobile)",
        titleEn = "Supertonic 3 (mobile)",
        descriptionRu = "Компактная, быстрая (RU + EN, 10 голосов, 24 кГц)",
        descriptionEn = "Compact & fast (RU + EN, 10 voices, 24 kHz)",
        requiredFiles = listOf(
            "duration_predictor.onnx",
            "text_encoder.onnx",
            "vector_estimator.int8.onnx",
            "vocoder.int8.onnx",
            "tts.json",
            "unicode_indexer.bin",
            "voice.bin",
        ),
        defaultVoiceId = "f1",
        voices = listOf(
            AssistantTtsVoice("f1", "F1 — женский", "F1 — female", sid = 0, primaryLang = "multi", recommended = true),
            AssistantTtsVoice("f2", "F2 — женский", "F2 — female", sid = 1, primaryLang = "multi"),
            AssistantTtsVoice("f3", "F3 — женский", "F3 — female", sid = 2, primaryLang = "multi"),
            AssistantTtsVoice("f4", "F4 — женский", "F4 — female", sid = 3, primaryLang = "multi"),
            AssistantTtsVoice("f5", "F5 — женский", "F5 — female", sid = 4, primaryLang = "multi"),
            AssistantTtsVoice("m1", "M1 — мужской", "M1 — male", sid = 5, primaryLang = "multi", recommended = true),
            AssistantTtsVoice("m2", "M2 — мужской", "M2 — male", sid = 6, primaryLang = "multi"),
            AssistantTtsVoice("m3", "M3 — мужской", "M3 — male", sid = 7, primaryLang = "multi"),
            AssistantTtsVoice("m4", "M4 — мужской", "M4 — male", sid = 8, primaryLang = "multi"),
            AssistantTtsVoice("m5", "M5 — мужской", "M5 — male", sid = 9, primaryLang = "multi"),
        ),
    ),
    TERATTS_V2(
        id = "teratts_v2",
        dirName = "tts_teratts_v2",
        zipFileName = "tts_teratts_v2.zip",
        approxSizeBytes = 390L * 1024L * 1024L,
        titleRu = "TeraTTSv2",
        titleEn = "TeraTTSv2",
        descriptionRu = "Выразительный голос + словарь ударений (RU + EN, 44.1 кГц)",
        descriptionEn = "Expressive voices + stress dictionary (RU + EN, 44.1 kHz)",
        requiredFiles = listOf(
            "unicode_indexer.json",
            "models/duration_predictor.onnx",
            "models/text_encoder.onnx",
            "models/sampler_distilled_cfg3_8step.onnx",
            "models/vocoder.onnx",
            "styles/ru_f1/style_dp.npy",
            "styles/ru_f1/style_ttl.npy",
            "ruaccent/dictionary/accents.json.gz",
            "ruaccent/dictionary/yo_words.json.gz",
        ),
        defaultVoiceId = "ru_f1",
        voices = listOf(
            AssistantTtsVoice("ru_f1", "ru_f1 — женский ★", "ru_f1 — Russian female ★", primaryLang = "ru", recommended = true),
            AssistantTtsVoice("ru_m5", "ru_m5 — мужской ★", "ru_m5 — Russian male ★", primaryLang = "ru", recommended = true),
            AssistantTtsVoice("ru_f2", "ru_f2 — женский", "ru_f2 — Russian female", primaryLang = "ru"),
            AssistantTtsVoice("ru_m1", "ru_m1 — мужской", "ru_m1 — Russian male", primaryLang = "ru"),
            AssistantTtsVoice("eng_f3", "eng_f3 — англ. женский", "eng_f3 — English female", primaryLang = "en"),
            AssistantTtsVoice("eng_f5", "eng_f5 — англ. женский", "eng_f5 — English female", primaryLang = "en"),
            AssistantTtsVoice("eng_m3", "eng_m3 — англ. мужской", "eng_m3 — English male", primaryLang = "en"),
            AssistantTtsVoice("eng_m4", "eng_m4 — англ. мужской", "eng_m4 — English male", primaryLang = "en"),
            AssistantTtsVoice("eng_f4_whisper", "eng_f4 — шёпот (жен.)", "eng_f4 — whisper (female)", primaryLang = "en"),
            AssistantTtsVoice("eng_m2_whisper", "eng_m2 — шёпот (муж.)", "eng_m2 — whisper (male)", primaryLang = "en"),
        ),
    ),
    ;

    fun findVoice(voiceId: String): AssistantTtsVoice =
        voices.firstOrNull { it.id == voiceId } ?: voices.first { it.id == defaultVoiceId }

    fun previewPhrase(voice: AssistantTtsVoice, isRussianLocale: Boolean): String {
        val useEnglish = voice.primaryLang == "en" || (voice.primaryLang == "multi" && !isRussianLocale)
        return if (useEnglish) PREVIEW_TEXT_EN else PREVIEW_TEXT_RU
    }

    companion object {
        const val PREVIEW_TEXT_RU = "Привет! Я голосовой ассистент автомобиля. Включаю климат-контроль на 22 градуса."
        const val PREVIEW_TEXT_EN = "Hello! I am your car voice assistant. Setting climate control to 22 degrees."

        fun fromId(id: String?): AssistantTtsModel =
            entries.firstOrNull { it.id == id } ?: SUPERTONIC_3
    }
}
