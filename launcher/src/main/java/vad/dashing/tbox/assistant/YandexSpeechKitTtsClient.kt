package vad.dashing.tbox.assistant

import android.content.Context
import android.util.Log
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import vad.dashing.tbox.DclLogRecorder
import vad.dashing.tbox.SharedHttpClient

internal enum class YandexSpeechKitVoice(
    val id: String,
    val labelRu: String,
    val labelEn: String,
    val emotion: String? = null,
) {
    MARINA(id = "marina", labelRu = "Марина (жен.)", labelEn = "Marina (female)", emotion = "friendly"),
    FILIPP(id = "filipp", labelRu = "Филипп (муж.)", labelEn = "Filipp (male)"),
    JANE(id = "jane", labelRu = "Джейн (жен.)", labelEn = "Jane (female)", emotion = "neutral"),
    ERMIL(id = "ermil", labelRu = "Ермил (муж.)", labelEn = "Ermil (male)", emotion = "neutral"),
    ZAHAR(id = "zahar", labelRu = "Захар (муж.)", labelEn = "Zahar (male)", emotion = "neutral"),
    OMAZH(id = "omazh", labelRu = "Омаж (жен.)", labelEn = "Omazh (female)", emotion = "neutral"),
    ;

    fun previewPhrase(isRussian: Boolean): String = if (isRussian) {
        "Привет! Это голос Yandex SpeechKit для голосового помощника."
    } else {
        "Hello! This is the Yandex SpeechKit voice for your assistant."
    }

    companion object {
        fun fromId(raw: String?): YandexSpeechKitVoice =
            entries.firstOrNull { it.id == raw?.trim()?.lowercase() } ?: MARINA
    }
}

/**
 * Online TTS client for Yandex SpeechKit REST API v1 (`format=lpcm`, 16 kHz mono 16-bit LE).
 *
 * Uses `Authorization: Api-Key <key>` (without `folderId`), reusing [SharedHttpClient].
 */
internal object YandexSpeechKitTtsClient {
    private const val TAG = "YandexSpeechKitTts"
    private const val ENDPOINT_URL = "https://tts.api.cloud.yandex.net/speech/v1/tts:synthesize"
    const val SAMPLE_RATE_HZ = 16_000
    private const val ENGLISH_FALLBACK_VOICE = "john"

    private val client: OkHttpClient by lazy {
        SharedHttpClient.client.newBuilder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(10, TimeUnit.SECONDS)
            .build()
    }

    sealed interface SynthesisResult {
        data class Success(val audio: AssistantTtsSynthesizedAudio) : SynthesisResult
        data class Failure(val reason: String) : SynthesisResult
    }

    suspend fun synthesize(
        context: Context,
        text: String,
        voice: YandexSpeechKitVoice,
        lang: String,
    ): SynthesisResult {
        val appContext = context.applicationContext
        if (!AssistantCloudKeys.isNetworkAvailable(appContext)) {
            return SynthesisResult.Failure("no internet")
        }
        val usingManual = AssistantCloudKeys.isUsingManualYandexKey(appContext)
        val apiKey = AssistantCloudKeys.getYandexKey(appContext)
            ?: return SynthesisResult.Failure("yandex api key missing")

        return withContext(Dispatchers.IO) {
            val first = executeRequest(apiKey, text, voice, lang)
            if (first is RequestOutcome.AuthFailed && !usingManual) {
                val refreshedKey = AssistantCloudKeys.getYandexKey(appContext, forceRefresh = true)
                if (!refreshedKey.isNullOrBlank() && refreshedKey != apiKey) {
                    return@withContext executeRequest(refreshedKey, text, voice, lang).toResult()
                }
            }
            first.toResult()
        }
    }

    private sealed interface RequestOutcome {
        data class Success(val audio: AssistantTtsSynthesizedAudio) : RequestOutcome
        data class AuthFailed(val httpCode: Int) : RequestOutcome
        data class Failure(val reason: String) : RequestOutcome

        fun toResult(): SynthesisResult = when (this) {
            is Success -> SynthesisResult.Success(audio)
            is AuthFailed -> SynthesisResult.Failure("HTTP $httpCode")
            is Failure -> SynthesisResult.Failure(reason)
        }
    }

    private fun executeRequest(
        apiKey: String,
        text: String,
        voice: YandexSpeechKitVoice,
        lang: String,
    ): RequestOutcome {
        val isEnglish = lang == "en"
        val resolvedLang = if (isEnglish) "en-US" else "ru-RU"
        val resolvedVoice = if (isEnglish) ENGLISH_FALLBACK_VOICE else voice.id

        val formBuilder = FormBody.Builder()
            .add("text", text)
            .add("lang", resolvedLang)
            .add("voice", resolvedVoice)
            .add("format", "lpcm")
            .add("sampleRateHertz", SAMPLE_RATE_HZ.toString())

        if (!isEnglish && !voice.emotion.isNullOrBlank()) {
            formBuilder.add("emotion", voice.emotion)
        }

        val request = Request.Builder()
            .url(ENDPOINT_URL)
            .header("Authorization", "Api-Key $apiKey")
            .post(formBuilder.build())
            .build()

        return try {
            client.newCall(request).execute().use { response ->
                if (response.code == 401 || response.code == 403) {
                    DclLogRecorder.log("Assistant", "Yandex TTS HTTP ${response.code}")
                    return RequestOutcome.AuthFailed(response.code)
                }
                if (!response.isSuccessful) {
                    DclLogRecorder.log("Assistant", "Yandex TTS error: HTTP ${response.code}")
                    return RequestOutcome.Failure("HTTP ${response.code}")
                }
                val bytes = response.body?.bytes()
                if (bytes == null || bytes.size < 2) {
                    DclLogRecorder.log("Assistant", "Yandex TTS returned empty audio")
                    return RequestOutcome.Failure("empty audio")
                }
                val samples = pcm16LeToFloatArray(bytes)
                if (samples.isEmpty()) {
                    return RequestOutcome.Failure("empty pcm")
                }
                RequestOutcome.Success(
                    AssistantTtsSynthesizedAudio(
                        samples = samples,
                        sampleRate = SAMPLE_RATE_HZ,
                    ),
                )
            }
        } catch (e: IOException) {
            val msg = e.message ?: e.javaClass.simpleName
            Log.w(TAG, "Yandex TTS IO error: $msg")
            DclLogRecorder.log("Assistant", "Yandex TTS network error: $msg")
            RequestOutcome.Failure(msg)
        } catch (e: Exception) {
            val msg = e.message ?: e.javaClass.simpleName
            Log.w(TAG, "Yandex TTS unexpected error: $msg")
            DclLogRecorder.log("Assistant", "Yandex TTS error: $msg")
            RequestOutcome.Failure(msg)
        }
    }

    internal fun pcm16LeToFloatArray(bytes: ByteArray): FloatArray {
        val sampleCount = bytes.size / 2
        if (sampleCount <= 0) return FloatArray(0)
        val out = FloatArray(sampleCount)
        for (i in 0 until sampleCount) {
            val lo = bytes[i * 2].toInt() and 0xFF
            val hi = bytes[i * 2 + 1].toInt()
            val pcm = ((hi shl 8) or lo).toShort()
            out[i] = pcm / 32768f
        }
        return out
    }
}
