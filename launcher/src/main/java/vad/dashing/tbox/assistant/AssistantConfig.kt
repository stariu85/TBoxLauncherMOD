package vad.dashing.tbox.assistant

import android.content.Context
import java.io.File

internal enum class AssistantModelKind {
    NATIVE_LIBS,
    VAD,
    STT_MODEL,
    STT_TOKENS,
    LLM,
}

internal data class AssistantModelSpec(
    val kind: AssistantModelKind,
    val fileName: String,
    val approxSizeBytes: Long,
    val descriptionRu: String,
    val descriptionEn: String,
)

internal enum class AssistantWheelButtonMode(val storageKey: String) {
    SINGLE_PRESS("single_press"),
    LONG_PRESS("long_press"),
    ;

    companion object {
        fun fromStorageKey(raw: String?): AssistantWheelButtonMode =
            entries.firstOrNull { it.storageKey == raw } ?: SINGLE_PRESS
    }
}

internal object AssistantConfig {
    private const val PREFS_NAME = "tbox_assistant_prefs"
    private const val KEY_MODELS_MAILRU_URL = "assistant_models_mailru_url"
    private const val KEY_AUTO_UNLOAD_ENABLED = "assistant_auto_unload_enabled"
    private const val KEY_AUTO_LOAD_ON_STARTUP_ENABLED = "assistant_auto_load_on_startup_enabled"
    private const val KEY_WHEEL_BUTTON_ENABLED = "assistant_wheel_button_enabled"
    private const val KEY_WHEEL_BUTTON_MODE = "assistant_wheel_button_mode"
    private const val KEY_VAD_MIN_SILENCE_MS = "assistant_vad_min_silence_ms"
    private const val KEY_VAD_THRESHOLD_PERCENT = "assistant_vad_threshold_percent"
    private const val KEY_TTS_ENABLED = "assistant_tts_enabled"
    private const val KEY_ANNOUNCE_INCOMING_CALL = "assistant_announce_incoming_call"
    private const val KEY_TTS_MODEL_ID = "assistant_tts_model_id"
    private const val KEY_TTS_VOICE_PREFIX = "assistant_tts_voice_"
    private const val KEY_YANDEX_TTS_ENABLED = "assistant_yandex_tts_enabled"
    private const val KEY_YANDEX_TTS_VOICE = "assistant_yandex_tts_voice"
    private const val KEY_SYSTEM_NOTIFICATIONS_ENABLED = "assistant_system_notifications_enabled"
    private const val KEY_SYSTEM_WARNINGS_NOTIFY_ENABLED = "assistant_system_warnings_notify_enabled"
    private const val KEY_SPEED_LIMIT_NOTIFY_ENABLED = "assistant_speed_limit_notify_enabled"
    private const val KEY_SPEED_LIMIT_NOTIFY_ON_CHANGE = "assistant_speed_limit_notify_on_change"
    private const val KEY_SPEED_LIMIT_NOTIFY_ON_EXCEED = "assistant_speed_limit_notify_on_exceed"
    private const val KEY_SPEED_LIMIT_EXCEED_OFFSET_KMH = "assistant_speed_limit_exceed_offset_kmh"
    private const val KEY_TRIP_END_SUMMARY_ENABLED = "assistant_trip_end_summary_enabled"
    private const val KEY_FORGOTTEN_PHONE_ENABLED = "assistant_forgotten_phone_enabled"

    const val DEFAULT_SPEED_LIMIT_EXCEED_OFFSET_KMH = 20
    const val MIN_SPEED_LIMIT_EXCEED_OFFSET_KMH = 0
    const val MAX_SPEED_LIMIT_EXCEED_OFFSET_KMH = 30

    const val WHEEL_BUTTON_LONG_PRESS_MS = 500L

    const val DEFAULT_VAD_MIN_SILENCE_MS = 700
    const val MIN_VAD_MIN_SILENCE_MS = 500
    const val MAX_VAD_MIN_SILENCE_MS = 2_000
    const val VAD_MIN_SILENCE_STEP_MS = 100

    const val DEFAULT_VAD_THRESHOLD_PERCENT = 35
    const val MIN_VAD_THRESHOLD_PERCENT = 10
    const val MAX_VAD_THRESHOLD_PERCENT = 90
    const val VAD_THRESHOLD_STEP_PERCENT = 5

    /**
     * Public Mail.ru Cloud folder URL hosting the assistant model files.
     * Can be populated here once provided, or overridden in the Assistant settings UI.
     */
    const val DEFAULT_MODELS_MAILRU_URL = "https://cloud.mail.ru/public/1rQs/w2sLmFzFh"

    const val MODELS_DIR_NAME = "assistant_models"
    const val SAMPLE_RATE = 16_000
    const val VAD_WINDOW_SIZE = 512
    const val STT_FEATURE_DIM = 64
    const val STT_THREADS = 2
    const val TTS_THREADS = 2
    const val TTS_IDLE_UNLOAD_TIMEOUT_MS = 120_000L
    // SM6150 has 2x big (CPU 6-7) + 6x little (CPU 0-5): keep decode on 2 threads to avoid
    // big.LITTLE layer-barrier stalls and UI starvation while allowing wider batch prefill.
    const val LLM_THREADS = 2
    const val LLM_THREADS_BATCH = 4
    const val LLM_CONTEXT_SIZE = 1024
    const val LLM_CONTEXT_CHECKPOINTS = 0
    const val LLM_BATCH_SIZE = 256
    const val LLM_UBATCH_SIZE = 256
    const val LLM_MAX_OUTPUT_TOKENS = 96
    const val LLM_MAX_PREDICT_MS = 15_000
    const val MAX_HISTORY_TURNS = 2
    const val MIN_FREE_SPACE_BYTES = 1_000L * 1024L * 1024L

    val REQUIRED_MODELS: List<AssistantModelSpec> = listOf(
        AssistantModelSpec(
            kind = AssistantModelKind.NATIVE_LIBS,
            fileName = AssistantNativeLoader.BUNDLE_FILE_NAME,
            approxSizeBytes = AssistantNativeLoader.BUNDLE_APPROX_SIZE_BYTES,
            descriptionRu = "Движок ассистента (llama.cpp + sherpa-onnx, arm64)",
            descriptionEn = "Assistant runtime (llama.cpp + sherpa-onnx, arm64)",
        ),
        AssistantModelSpec(
            kind = AssistantModelKind.VAD,
            fileName = "silero_vad.onnx",
            approxSizeBytes = 2L * 1024L * 1024L,
            descriptionRu = "Silero VAD — детектор речи",
            descriptionEn = "Silero VAD — voice activity detector",
        ),
        AssistantModelSpec(
            kind = AssistantModelKind.STT_MODEL,
            fileName = "model.int8.onnx",
            approxSizeBytes = 240L * 1024L * 1024L,
            descriptionRu = "GigaAM-v4 CTC int8 — распознавание речи",
            descriptionEn = "GigaAM-v4 CTC int8 — speech-to-text model",
        ),
        AssistantModelSpec(
            kind = AssistantModelKind.STT_TOKENS,
            fileName = "tokens.txt",
            approxSizeBytes = 2L * 1024L,
            descriptionRu = "Словарь токенов GigaAM-v4",
            descriptionEn = "GigaAM-v4 tokens vocabulary",
        ),
        AssistantModelSpec(
            kind = AssistantModelKind.LLM,
            fileName = "Qwen3-0.6B-Dashing-Q4_K_M.gguf",
            approxSizeBytes = 379L * 1024L * 1024L,
            descriptionRu = "Qwen3-0.6B Q4_K_M (fine-tuned) — локальная LLM для команд",
            descriptionEn = "Qwen3-0.6B Q4_K_M (fine-tuned) — local command LLM",
        ),
    )

    val LEGACY_LLM_FILE_NAMES: List<String> = listOf(
        "Qwen3-0.6B-Dashing-Q8_0.gguf",
    )

    fun modelsDir(context: Context): File = File(context.filesDir, MODELS_DIR_NAME)

    fun modelFile(context: Context, kind: AssistantModelKind): File {
        val spec = REQUIRED_MODELS.first { it.kind == kind }
        return File(modelsDir(context), spec.fileName)
    }

    fun ttsModelDir(context: Context, model: AssistantTtsModel): File =
        File(modelsDir(context), model.dirName)

    fun getModelsMailRuUrl(context: Context): String {
        val stored = prefs(context).getString(KEY_MODELS_MAILRU_URL, null)?.trim()
        return if (!stored.isNullOrBlank()) stored else DEFAULT_MODELS_MAILRU_URL
    }

    fun setModelsMailRuUrl(context: Context, url: String) {
        prefs(context).edit().putString(KEY_MODELS_MAILRU_URL, url.trim()).apply()
    }

    fun isAutoUnloadEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_AUTO_UNLOAD_ENABLED, false)

    fun setAutoUnloadEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_AUTO_UNLOAD_ENABLED, enabled).apply()
    }

    fun isAutoLoadOnStartupEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_AUTO_LOAD_ON_STARTUP_ENABLED, false)

    fun setAutoLoadOnStartupEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_AUTO_LOAD_ON_STARTUP_ENABLED, enabled).apply()
    }

    fun isWheelButtonEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_WHEEL_BUTTON_ENABLED, false)

    fun setWheelButtonEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_WHEEL_BUTTON_ENABLED, enabled).apply()
    }

    fun getWheelButtonMode(context: Context): AssistantWheelButtonMode =
        AssistantWheelButtonMode.fromStorageKey(
            prefs(context).getString(KEY_WHEEL_BUTTON_MODE, null),
        )

    fun setWheelButtonMode(context: Context, mode: AssistantWheelButtonMode) {
        prefs(context).edit().putString(KEY_WHEEL_BUTTON_MODE, mode.storageKey).apply()
    }

    fun isTtsEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_TTS_ENABLED, false)

    fun setTtsEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_TTS_ENABLED, enabled).apply()
    }

    fun isAnnounceIncomingCallEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_ANNOUNCE_INCOMING_CALL, false)

    fun setAnnounceIncomingCallEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_ANNOUNCE_INCOMING_CALL, enabled).apply()
    }

    fun getSelectedTtsModel(context: Context): AssistantTtsModel =
        AssistantTtsModel.fromId(prefs(context).getString(KEY_TTS_MODEL_ID, null))

    fun setSelectedTtsModel(context: Context, model: AssistantTtsModel) {
        prefs(context).edit().putString(KEY_TTS_MODEL_ID, model.id).apply()
    }

    fun getSelectedTtsVoiceId(context: Context, model: AssistantTtsModel): String {
        val stored = prefs(context).getString(KEY_TTS_VOICE_PREFIX + model.id, null)?.trim()
        return model.voices.firstOrNull { it.id == stored }?.id ?: model.defaultVoiceId
    }

    fun setSelectedTtsVoiceId(context: Context, model: AssistantTtsModel, voiceId: String) {
        val valid = model.voices.firstOrNull { it.id == voiceId }?.id ?: model.defaultVoiceId
        prefs(context).edit().putString(KEY_TTS_VOICE_PREFIX + model.id, valid).apply()
    }

    fun isYandexTtsEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_YANDEX_TTS_ENABLED, false)

    fun setYandexTtsEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_YANDEX_TTS_ENABLED, enabled).apply()
    }

    fun getYandexTtsVoice(context: Context): YandexSpeechKitVoice =
        YandexSpeechKitVoice.fromId(prefs(context).getString(KEY_YANDEX_TTS_VOICE, null))

    fun setYandexTtsVoice(context: Context, voice: YandexSpeechKitVoice) {
        prefs(context).edit().putString(KEY_YANDEX_TTS_VOICE, voice.id).apply()
    }

    fun isSystemNotificationsEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_SYSTEM_NOTIFICATIONS_ENABLED, false)

    fun setSystemNotificationsEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_SYSTEM_NOTIFICATIONS_ENABLED, enabled).apply()
    }

    fun isSystemWarningsNotifyEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_SYSTEM_WARNINGS_NOTIFY_ENABLED, false)

    fun setSystemWarningsNotifyEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_SYSTEM_WARNINGS_NOTIFY_ENABLED, enabled).apply()
    }

    fun shouldAnnounceSystemWarnings(context: Context): Boolean =
        isSystemNotificationsEnabled(context) && isSystemWarningsNotifyEnabled(context)

    fun isSpeedLimitNotifyEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_SPEED_LIMIT_NOTIFY_ENABLED, false)

    fun setSpeedLimitNotifyEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_SPEED_LIMIT_NOTIFY_ENABLED, enabled).apply()
    }

    fun isSpeedLimitNotifyOnChangeEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_SPEED_LIMIT_NOTIFY_ON_CHANGE, true)

    fun setSpeedLimitNotifyOnChangeEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_SPEED_LIMIT_NOTIFY_ON_CHANGE, enabled).apply()
    }

    fun isSpeedLimitNotifyOnExceedEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_SPEED_LIMIT_NOTIFY_ON_EXCEED, true)

    fun setSpeedLimitNotifyOnExceedEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_SPEED_LIMIT_NOTIFY_ON_EXCEED, enabled).apply()
    }

    fun normalizeSpeedLimitExceedOffsetKmh(offsetKmh: Int): Int =
        offsetKmh.coerceIn(MIN_SPEED_LIMIT_EXCEED_OFFSET_KMH, MAX_SPEED_LIMIT_EXCEED_OFFSET_KMH)

    fun getSpeedLimitExceedOffsetKmh(context: Context): Int =
        normalizeSpeedLimitExceedOffsetKmh(
            prefs(context).getInt(KEY_SPEED_LIMIT_EXCEED_OFFSET_KMH, DEFAULT_SPEED_LIMIT_EXCEED_OFFSET_KMH),
        )

    fun setSpeedLimitExceedOffsetKmh(context: Context, offsetKmh: Int) {
        val next = normalizeSpeedLimitExceedOffsetKmh(offsetKmh)
        prefs(context).edit().putInt(KEY_SPEED_LIMIT_EXCEED_OFFSET_KMH, next).apply()
    }

    fun shouldAnnounceSpeedLimitChange(context: Context): Boolean =
        isSystemNotificationsEnabled(context) &&
            isSpeedLimitNotifyEnabled(context) &&
            isSpeedLimitNotifyOnChangeEnabled(context)

    fun shouldAnnounceSpeedLimitExceed(context: Context): Boolean =
        isSystemNotificationsEnabled(context) &&
            isSpeedLimitNotifyEnabled(context) &&
            isSpeedLimitNotifyOnExceedEnabled(context)

    fun isTripEndSummaryEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_TRIP_END_SUMMARY_ENABLED, false)

    fun setTripEndSummaryEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_TRIP_END_SUMMARY_ENABLED, enabled).apply()
    }

    fun shouldAnnounceTripEndSummary(context: Context): Boolean =
        isSystemNotificationsEnabled(context) && isTripEndSummaryEnabled(context)

    fun isForgottenPhoneEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_FORGOTTEN_PHONE_ENABLED, false)

    fun setForgottenPhoneEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_FORGOTTEN_PHONE_ENABLED, enabled).apply()
    }

    fun shouldAnnounceForgottenPhone(context: Context): Boolean =
        isSystemNotificationsEnabled(context) && isForgottenPhoneEnabled(context)

    fun normalizeVadMinSilenceMs(ms: Int): Int {
        val clamped = ms.coerceIn(MIN_VAD_MIN_SILENCE_MS, MAX_VAD_MIN_SILENCE_MS)
        val steps = Math.round((clamped - MIN_VAD_MIN_SILENCE_MS).toFloat() / VAD_MIN_SILENCE_STEP_MS)
        return (MIN_VAD_MIN_SILENCE_MS + steps * VAD_MIN_SILENCE_STEP_MS)
            .coerceIn(MIN_VAD_MIN_SILENCE_MS, MAX_VAD_MIN_SILENCE_MS)
    }

    fun getVadMinSilenceMs(context: Context): Int =
        normalizeVadMinSilenceMs(
            prefs(context).getInt(KEY_VAD_MIN_SILENCE_MS, DEFAULT_VAD_MIN_SILENCE_MS),
        )

    fun setVadMinSilenceMs(context: Context, ms: Int) {
        prefs(context).edit().putInt(KEY_VAD_MIN_SILENCE_MS, normalizeVadMinSilenceMs(ms)).apply()
    }

    fun normalizeVadThresholdPercent(percent: Int): Int {
        val clamped = percent.coerceIn(MIN_VAD_THRESHOLD_PERCENT, MAX_VAD_THRESHOLD_PERCENT)
        val steps = Math.round(
            (clamped - MIN_VAD_THRESHOLD_PERCENT).toFloat() / VAD_THRESHOLD_STEP_PERCENT,
        )
        return (MIN_VAD_THRESHOLD_PERCENT + steps * VAD_THRESHOLD_STEP_PERCENT)
            .coerceIn(MIN_VAD_THRESHOLD_PERCENT, MAX_VAD_THRESHOLD_PERCENT)
    }

    fun getVadThresholdPercent(context: Context): Int =
        normalizeVadThresholdPercent(
            prefs(context).getInt(KEY_VAD_THRESHOLD_PERCENT, DEFAULT_VAD_THRESHOLD_PERCENT),
        )

    fun setVadThresholdPercent(context: Context, percent: Int) {
        prefs(context).edit()
            .putInt(KEY_VAD_THRESHOLD_PERCENT, normalizeVadThresholdPercent(percent))
            .apply()
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
}
