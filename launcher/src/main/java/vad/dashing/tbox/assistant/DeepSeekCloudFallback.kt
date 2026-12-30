package vad.dashing.tbox.assistant

import android.content.Context
import android.util.Log
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import vad.dashing.tbox.DclLogRecorder
import vad.dashing.tbox.SharedHttpClient

/**
 * Online fallback backed by DeepSeek Chat Completions API (`deepseek-chat`).
 *
 * Uses [AssistantCloudKeys] to fetch/cache the test API key from Mail.ru Cloud and reuses
 * [SharedHttpClient] with tight automotive-friendly timeouts.
 */
internal class DeepSeekCloudFallback(
    private val context: Context,
    private val client: OkHttpClient = SharedHttpClient.client.newBuilder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .build(),
) : AssistantCloudFallback {

    override val isConfigured: Boolean = true

    override suspend fun ask(
        query: String,
        vehicleContext: String,
        history: List<AssistantTurn>,
    ): AssistantCloudResult {
        val appContext = context.applicationContext
        if (!AssistantCloudKeys.isNetworkAvailable(appContext)) {
            return AssistantCloudResult.Error("нет подключения к интернету")
        }

        val usingManual = AssistantCloudKeys.isUsingManualDeepSeekKey(appContext)
        val apiKey = AssistantCloudKeys.getDeepSeekKey(appContext)
            ?: return AssistantCloudResult.NotConfigured(
                reason = "Не удалось загрузить ключ DeepSeek. Проверьте интернет.",
            )

        val payload = buildRequestJson(
            query = query,
            vehicleContext = vehicleContext,
            history = history,
        )

        return withContext(Dispatchers.IO) {
            val first = executeRequest(apiKey, payload)
            if (first is RequestOutcome.AuthFailed && !usingManual) {
                val refreshedKey = AssistantCloudKeys.getDeepSeekKey(appContext, forceRefresh = true)
                if (!refreshedKey.isNullOrBlank() && refreshedKey != apiKey) {
                    return@withContext executeRequest(refreshedKey, payload).toCloudResult()
                }
            }
            first.toCloudResult()
        }
    }

    private sealed interface RequestOutcome {
        data class Success(val text: String) : RequestOutcome
        data class AuthFailed(val httpCode: Int) : RequestOutcome
        data class Failure(val message: String) : RequestOutcome

        fun toCloudResult(): AssistantCloudResult = when (this) {
            is Success -> AssistantCloudResult.Answer(text = text, providerName = PROVIDER_NAME)
            is AuthFailed -> AssistantCloudResult.Error("ошибка авторизации ($httpCode)")
            is Failure -> AssistantCloudResult.Error(message)
        }
    }

    private fun executeRequest(apiKey: String, jsonPayload: String): RequestOutcome {
        val request = Request.Builder()
            .url(ENDPOINT_URL)
            .header("Authorization", "Bearer $apiKey")
            .header("Content-Type", "application/json")
            .post(jsonPayload.toRequestBody(JSON_MEDIA_TYPE))
            .build()

        return try {
            client.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (response.code == 401 || response.code == 403) {
                    DclLogRecorder.log("Assistant", "DeepSeek HTTP ${response.code}")
                    return RequestOutcome.AuthFailed(response.code)
                }
                if (!response.isSuccessful) {
                    val detail = parseErrorMessage(body)
                    val msg = if (detail.isNotBlank()) "HTTP ${response.code}: $detail" else "HTTP ${response.code}"
                    DclLogRecorder.log("Assistant", "DeepSeek error: $msg")
                    return RequestOutcome.Failure(msg)
                }
                val content = parseResponseContent(body)
                if (content.isNullOrBlank()) {
                    DclLogRecorder.log("Assistant", "DeepSeek returned empty content")
                    return RequestOutcome.Failure("пустой ответ")
                }
                val cleaned = AssistantTtsEngine.stripMarkdownForSpeech(content)
                DclLogRecorder.log("Assistant", "DeepSeek answer len=${cleaned.length}")
                RequestOutcome.Success(cleaned)
            }
        } catch (_: SocketTimeoutException) {
            DclLogRecorder.log("Assistant", "DeepSeek timeout")
            RequestOutcome.Failure("превышено время ожидания")
        } catch (e: IOException) {
            val msg = e.message ?: e.javaClass.simpleName
            Log.w(TAG, "DeepSeek IO failure: $msg")
            DclLogRecorder.log("Assistant", "DeepSeek network error: $msg")
            RequestOutcome.Failure("ошибка сети")
        } catch (e: Exception) {
            val msg = e.message ?: e.javaClass.simpleName
            Log.w(TAG, "DeepSeek unexpected failure: $msg")
            DclLogRecorder.log("Assistant", "DeepSeek unexpected error: $msg")
            RequestOutcome.Failure(msg)
        }
    }

    companion object {
        private const val TAG = "DeepSeekCloudFallback"
        private const val PROVIDER_NAME = "DeepSeek"
        private const val ENDPOINT_URL = "https://api.deepseek.com/chat/completions"
        private const val MODEL_NAME = "deepseek-chat"
        private const val MAX_TOKENS = 220
        private const val TEMPERATURE = 0.5
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        internal fun buildSystemPrompt(
            query: String,
            vehicleContext: String,
        ): String {
            val isRussian = AssistantSpeechNormalizer.detectLanguage(query, defaultLang = "ru") == "ru"
            return buildString {
                if (isRussian) {
                    append(
                        "Ты голосовой помощник в автомобиле Jetour Dashing. " +
                            "Отвечай на любые общие вопросы кратко на русском языке: 1-3 простых предложения, " +
                            "без markdown, звёздочек, списков, ссылок и эмодзи. " +
                            "Текст будет озвучен вслух. Используй переданный контекст (время, город, погода, авто), " +
                            "если он относится к вопросу. Не придумывай управление автомобилем.",
                    )
                } else {
                    append(
                        "You are an in-car voice assistant for Jetour Dashing. " +
                            "Answer general questions briefly in English: 1-3 plain sentences, " +
                            "no markdown, bullets, asterisks, links, or emoji. " +
                            "Your answer will be read aloud. Use the provided context (time, city, weather, vehicle) " +
                            "when relevant. Do not pretend to execute vehicle controls.",
                    )
                }
                val ctx = vehicleContext.trim()
                if (ctx.isNotEmpty()) {
                    append('\n')
                    append(if (isRussian) "Контекст: " else "Context: ")
                    append(ctx.take(700))
                }
            }
        }

        internal fun buildRequestJson(
            query: String,
            vehicleContext: String,
            history: List<AssistantTurn>,
        ): String {
            val systemPrompt = buildSystemPrompt(query, vehicleContext)

            val messages = JSONArray().apply {
                put(
                    JSONObject()
                        .put("role", "system")
                        .put("content", systemPrompt),
                )
                for (turn in history.takeLast(AssistantConfig.MAX_HISTORY_TURNS)) {
                    if (turn.userText.isNotBlank()) {
                        put(JSONObject().put("role", "user").put("content", turn.userText))
                    }
                    if (turn.assistantReply.isNotBlank()) {
                        put(JSONObject().put("role", "assistant").put("content", turn.assistantReply))
                    }
                }
                put(JSONObject().put("role", "user").put("content", query))
            }

            return JSONObject()
                .put("model", MODEL_NAME)
                .put("messages", messages)
                .put("max_tokens", MAX_TOKENS)
                .put("temperature", TEMPERATURE)
                .put("stream", false)
                .toString()
        }

        internal fun parseResponseContent(rawJson: String): String? {
            return runCatching {
                val root = JSONObject(rawJson)
                val choices = root.optJSONArray("choices") ?: return null
                if (choices.length() == 0) return null
                val message = choices.optJSONObject(0)?.optJSONObject("message") ?: return null
                message.optString("content").trim().takeIf { it.isNotEmpty() }
            }.getOrNull()
        }

        private fun parseErrorMessage(rawJson: String): String {
            return runCatching {
                val root = JSONObject(rawJson)
                root.optJSONObject("error")?.optString("message")?.trim().orEmpty()
            }.getOrDefault("")
        }
    }
}
