package vad.dashing.tbox.assistant

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.SystemClock
import android.util.Base64
import android.util.Log
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit
import kotlin.math.max
import kotlin.math.roundToInt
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

internal sealed interface DeepSeekToolRouteResult {
    data class ToolCall(
        val call: AssistantToolCall,
        val rawJson: String,
        val inferenceMs: Long,
    ) : DeepSeekToolRouteResult

    data class Unavailable(val reason: String) : DeepSeekToolRouteResult
}

/**
 * Online fallback and command router backed by DeepSeek Chat Completions API (`deepseek-chat`).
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
    private val routeClient: OkHttpClient = client.newBuilder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .writeTimeout(6, TimeUnit.SECONDS)
        .build(),
    private val visionClient: OkHttpClient = client.newBuilder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build(),
) : AssistantCloudFallback {

    override val isConfigured: Boolean = true

    @Volatile
    internal var lastHealthy: Boolean? = null

    /**
     * Checks whether DeepSeek is expected to be reachable without issuing a billable API call.
     */
    suspend fun isLikelyAvailable(): Boolean {
        val appContext = context.applicationContext
        if (lastHealthy == false) return false
        if (!AssistantCloudKeys.isNetworkAvailable(appContext)) return false
        return !AssistantCloudKeys.getDeepSeekKey(appContext).isNullOrBlank()
    }

    /**
     * Routes a user command into a strict [AssistantToolCall] JSON via DeepSeek and validates it
     * with [AssistantToolParser.parse]. Returns [DeepSeekToolRouteResult.Unavailable] on offline,
     * missing key, timeout, HTTP/network error, or invalid JSON so the caller can fall back to
     * local Qwen3.
     */
    suspend fun routeToolCall(
        query: String,
        vehicleContext: String,
        history: List<AssistantTurn>,
    ): DeepSeekToolRouteResult {
        val appContext = context.applicationContext
        if (!AssistantCloudKeys.isNetworkAvailable(appContext)) {
            lastHealthy = false
            return DeepSeekToolRouteResult.Unavailable("no internet")
        }

        val usingManual = AssistantCloudKeys.isUsingManualDeepSeekKey(appContext)
        val apiKey = AssistantCloudKeys.getDeepSeekKey(appContext) ?: run {
            lastHealthy = false
            return DeepSeekToolRouteResult.Unavailable("api key missing")
        }

        val payload = buildToolRouteRequestJson(
            query = query,
            vehicleContext = vehicleContext,
            history = history,
        )

        return withContext(Dispatchers.IO) {
            val startMs = SystemClock.elapsedRealtime()
            val first = executeRequest(routeClient, apiKey, payload)
            val outcome = if (first is RequestOutcome.AuthFailed && !usingManual) {
                val refreshedKey = AssistantCloudKeys.getDeepSeekKey(appContext, forceRefresh = true)
                if (!refreshedKey.isNullOrBlank() && refreshedKey != apiKey) {
                    executeRequest(routeClient, refreshedKey, payload)
                } else {
                    first
                }
            } else {
                first
            }
            val elapsedMs = SystemClock.elapsedRealtime() - startMs

            when (outcome) {
                is RequestOutcome.Success -> {
                    val parsed = AssistantToolParser.parse(outcome.text)
                    parsed.fold(
                        onSuccess = { toolCall ->
                            lastHealthy = true
                            val sanitizedCall = if (toolCall.tool == "reply_only") {
                                toolCall.copy(reply = AssistantTtsEngine.stripMarkdownForSpeech(toolCall.reply))
                            } else {
                                toolCall
                            }
                            DclLogRecorder.log(
                                "Assistant",
                                "DeepSeek route (${elapsedMs}ms): tool=${sanitizedCall.tool} args=${sanitizedCall.args}",
                            )
                            DeepSeekToolRouteResult.ToolCall(
                                call = sanitizedCall,
                                rawJson = outcome.text,
                                inferenceMs = elapsedMs,
                            )
                        },
                        onFailure = { parseErr ->
                            val reason = parseErr.message ?: "invalid tool json"
                            DclLogRecorder.log("Assistant", "DeepSeek route parse failed: $reason")
                            DeepSeekToolRouteResult.Unavailable("invalid json: $reason")
                        },
                    )
                }
                is RequestOutcome.AuthFailed -> {
                    lastHealthy = false
                    DeepSeekToolRouteResult.Unavailable("HTTP ${outcome.httpCode}")
                }
                is RequestOutcome.Failure -> {
                    lastHealthy = false
                    DeepSeekToolRouteResult.Unavailable(outcome.message)
                }
            }
        }
    }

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
            val first = executeRequest(client, apiKey, payload, stripMarkdown = true)
            if (first is RequestOutcome.AuthFailed && !usingManual) {
                val refreshedKey = AssistantCloudKeys.getDeepSeekKey(appContext, forceRefresh = true)
                if (!refreshedKey.isNullOrBlank() && refreshedKey != apiKey) {
                    val retried = executeRequest(client, refreshedKey, payload, stripMarkdown = true)
                    lastHealthy = retried is RequestOutcome.Success
                    return@withContext retried.toCloudResult()
                }
            }
            lastHealthy = first is RequestOutcome.Success
            first.toCloudResult()
        }
    }

    /**
     * Sends a camera JPEG snapshot and user question to DeepSeek Vision (`deepseek-flash`).
     */
    suspend fun analyzeImage(
        jpegBytes: ByteArray,
        question: String,
        directionLabel: String,
        vehicleContext: String,
        detail: String = "auto",
    ): AssistantCloudResult {
        if (jpegBytes.isEmpty()) {
            return AssistantCloudResult.Error("пустое изображение")
        }
        val appContext = context.applicationContext
        if (!AssistantCloudKeys.isNetworkAvailable(appContext)) {
            return AssistantCloudResult.Error("нет подключения к интернету")
        }

        val usingManual = AssistantCloudKeys.isUsingManualDeepSeekKey(appContext)
        val apiKey = AssistantCloudKeys.getDeepSeekKey(appContext)
            ?: return AssistantCloudResult.NotConfigured(
                reason = "Не удалось загрузить ключ DeepSeek. Проверьте интернет.",
            )

        return withContext(Dispatchers.IO) {
            val uploadBytes = prepareImageForUpload(jpegBytes)
            val base64 = Base64.encodeToString(uploadBytes, Base64.NO_WRAP)
            val payload = buildVisionRequestJson(
                base64Jpeg = base64,
                question = question,
                directionLabel = directionLabel,
                vehicleContext = vehicleContext,
                detail = detail,
            )
            DclLogRecorder.log(
                "Assistant",
                "DeepSeek vision request: model=$VISION_MODEL_NAME bytes=${uploadBytes.size} orig=${jpegBytes.size} detail=$detail",
            )
            val startMs = SystemClock.elapsedRealtime()
            val first = executeRequest(visionClient, apiKey, payload, stripMarkdown = true)
            val outcome = if (first is RequestOutcome.AuthFailed && !usingManual) {
                val refreshedKey = AssistantCloudKeys.getDeepSeekKey(appContext, forceRefresh = true)
                if (!refreshedKey.isNullOrBlank() && refreshedKey != apiKey) {
                    executeRequest(visionClient, refreshedKey, payload, stripMarkdown = true)
                } else {
                    first
                }
            } else {
                first
            }
            val elapsedMs = SystemClock.elapsedRealtime() - startMs
            lastHealthy = outcome is RequestOutcome.Success
            DclLogRecorder.log(
                "Assistant",
                "DeepSeek vision done (${elapsedMs}ms): ok=${outcome is RequestOutcome.Success}",
            )
            outcome.toCloudResult()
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

    private fun executeRequest(
        httpClient: OkHttpClient,
        apiKey: String,
        jsonPayload: String,
        stripMarkdown: Boolean = false,
    ): RequestOutcome {
        val request = Request.Builder()
            .url(ENDPOINT_URL)
            .header("Authorization", "Bearer $apiKey")
            .header("Content-Type", "application/json")
            .post(jsonPayload.toRequestBody(JSON_MEDIA_TYPE))
            .build()

        return try {
            httpClient.newCall(request).execute().use { response ->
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
                val finalContent = if (stripMarkdown) {
                    AssistantTtsEngine.stripMarkdownForSpeech(content)
                } else {
                    content
                }
                DclLogRecorder.log("Assistant", "DeepSeek answer len=${finalContent.length}")
                RequestOutcome.Success(finalContent)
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
        internal const val VISION_MODEL_NAME = "deepseek-flash"
        private const val MAX_TOKENS = 220
        private const val TEMPERATURE = 0.5
        private const val ROUTE_MAX_TOKENS = 220
        private const val ROUTE_TEMPERATURE = 0.0
        private const val VISION_MAX_TOKENS = 280
        private const val VISION_TEMPERATURE = 0.2
        private const val VISION_COMPRESS_THRESHOLD_BYTES = 900_000
        private const val VISION_MAX_DIMENSION_PX = 1280
        private const val VISION_JPEG_QUALITY = 85
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        internal fun buildToolRouteSystemPrompt(
            vehicleContext: String,
        ): String = buildString {
            append(
                """
                Ты голосовой ассистент автомобиля Jetour Dashing.
                Отвечай СТРОГО одним JSON-объектом без markdown: {"tool":"<name>","args":{...},"reply":"<короткий ответ для озвучки>"}.
                Допустимые инструменты и args:
                - set_climate: power|ac|ac_max|auto|sync|front_defrost|rear_defrost|windscreen_heat|pm25|aqs|anion|auto_ventilation|first_blowing|bt_reduce_fan|recirc ("on"|"off"|"toggle"), custom_mode ("eco"|"comfort"|"strong"), driver_temp (16..30), pass_temp (16..30), temp_delta (float), fan_speed (1..7), fan_dir ("face"|"foot"|"face_foot"|"defrost"|"defrost_foot").
                - set_heating: steering_wheel ("on"|"off"|"toggle"), seat ("fl"|"fr"|"front"|"rl"|"rr"|"all"), heat (0..3), vent (0..3).
                - set_drive_mode: mode ("normal"|"sport"|"eco"|"snow"|"mud"|"sand"|"smart"), eps_mode|steering_mode ("eco"|"comfort"|"sport").
                - set_adas: target ("cruise"|"smart_cruise"|"lka"|"fcw_sensitivity"|"ldw_sensitivity"|"parking_radar"|"avh"|"hdc"|"esc_off"|"fcw"|"aeb"|"distance_warning"|"ngp"|"bsd"|"dow"|"ldw"|"hma"), state ("on"|"off"|"toggle"|"ldw"|"lka"|"far"|"standard"|"near"|"high"|"low").
                - set_body: target ("mirrors"|"mirror_autofold"|"trunk"|"light_control"|"low_beam_height"|"follow_me_home"|"turn_flashes"|"rear_fog"|"wireless_charging"|"door_autolock"|"door_autounlock"|"unlock_mode"|"lock_feedback"|"wiper_maintenance"|"wiper_sensitivity"|"rear_wiper"|"car_wash_mode"|"window_fl"|"window_fr"|"window_rl"|"window_rr"|"windows"|"windows_front"|"windows_rear"|"sunroof"|"sunshade"), state ("on"|"off"|"toggle"|"open"|"close"|"vent"|"tilt"|"pause"|"fold"|"unfold"|"auto"|"park"|"low"|"30s"|"60s"|"driver"|"all"|"light"|"horn"|"light_horn"), percent (0..100), level (int).
                - set_audio: action ("play"|"pause"|"next"|"prev"|"like"|"mute"|"unmute"), channel ("media"|"navi"|"phone"|"voice"), volume (int), delta (int), headrest ("only"|"assist"|"off"), eq_mode ("pop"|"rock"|"jazz"|"classic"|"voice"|"custom"), volume_speed (int), key_tone (0..3), radar_volume (1..3), radio_band ("fm"|"am").
                - set_display: screen_off (bool), theme ("dark"|"light"|"auto"|"toggle"), auto_brightness ("on"|"off"), brightness (int), delta (int), hud_power|hud_auto_brightness ("on"|"off"|"toggle"), hud_height (int), hud_brightness (int), hud_mode ("standard"|"snow"), icm_brightness (1..10), icm_brightness_mode ("auto"|"manual").
                - open_camera: action|mode ("close_all"|"rec_on"|"rec_off"|"rec_sos"|"avm_hold"|"avm_release"|"snap"), direction ("front"|"rear"|"left"|"right" — для action="snap"), question (вопрос пользователя по фото для action="snap").
                - open_app: query (название приложения).
                - navigate_to: query (адрес или место).
                - call_contact: query (имя контакта или номер).
                - get_status: metric ("summary"|"alerts"|"outside_temp"|"inside_temp"|"engine_temp"|"gearbox_temp"|"temperatures"|"tire_pressure"|"tire_temp"|"tires"|"fuel"|"range"|"consumption"|"current_consumption"|"trip_consumption"|"overall_consumption"|"battery"|"odometer"|"total_stats"|"maintenance"|"air_quality"|"trip_time"|"trip"|"weather"|"weather_tomorrow"|"city").
                - reply_only: args={}. Используй для общих вопросов, погоды в другом городе, времени и свободного общения: дай готовый краткий ответ в поле reply (1-3 простых предложения на языке пользователя, без markdown, списков, ссылок и эмодзи).
                Если пользователь просит посмотреть вперёд/назад/влево/вправо (или спереди/сзади/слева/справа) и/или задаёт вопрос про обстановку с камеры — используй open_camera с action="snap", нужным direction и вопросом в question.
                НЕ используй delegate_to_cloud — на общие вопросы отвечай сразу через reply_only. Не придумывай управление автомобилем, если запрос не про машину.
                """.trimIndent(),
            )
            val ctx = vehicleContext.trim()
            if (ctx.isNotEmpty()) {
                append('\n')
                append("Контекст: ")
                append(ctx.take(700))
            }
        }

        internal fun buildToolRouteRequestJson(
            query: String,
            vehicleContext: String,
            history: List<AssistantTurn>,
        ): String {
            val messages = JSONArray().apply {
                put(
                    JSONObject()
                        .put("role", "system")
                        .put("content", buildToolRouteSystemPrompt(vehicleContext)),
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
                .put("max_tokens", ROUTE_MAX_TOKENS)
                .put("temperature", ROUTE_TEMPERATURE)
                .put("response_format", JSONObject().put("type", "json_object"))
                .put("stream", false)
                .toString()
        }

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

        internal fun buildVisionSystemPrompt(
            question: String,
            directionLabel: String,
            vehicleContext: String,
        ): String {
            val isRussian = AssistantSpeechNormalizer.detectLanguage(question, defaultLang = "ru") == "ru"
            return buildString {
                if (isRussian) {
                    append(
                        "Ты голосовой помощник автомобиля Jetour Dashing. " +
                            "Тебе передан свежий снимок с камеры автомобиля ($directionLabel). " +
                            "Ответь на вопрос пользователя точно по изображению, кратко на русском языке: " +
                            "1-3 простых предложения без markdown, списков, звёздочек и эмодзи. " +
                            "Текст будет озвучен вслух. Обращай внимание на препятствия, машины, пешеходов, разметку и знаки. " +
                            "Если на снимке чего-то не видно или картинка тёмная/размытая — честно скажи об этом.",
                    )
                } else {
                    append(
                        "You are an in-car voice assistant for Jetour Dashing. " +
                            "You are given a fresh snapshot from the vehicle camera ($directionLabel). " +
                            "Answer the user's question accurately based on the image, briefly in English: " +
                            "1-3 plain sentences with no markdown, bullets, asterisks, or emoji. " +
                            "Your answer will be read aloud. Pay attention to obstacles, vehicles, pedestrians, lanes, and signs. " +
                            "If something is not visible or the image is dark/blurry, say so honestly.",
                    )
                }
                val ctx = vehicleContext.trim()
                if (ctx.isNotEmpty()) {
                    append('\n')
                    append(if (isRussian) "Контекст: " else "Context: ")
                    append(ctx.take(500))
                }
            }
        }

        internal fun buildVisionUserText(
            question: String,
            directionLabel: String,
        ): String {
            val isRussian = AssistantSpeechNormalizer.detectLanguage(question, defaultLang = "ru") == "ru"
            val trimmed = question.trim()
            return if (isRussian) {
                "Камера: $directionLabel. Вопрос: $trimmed"
            } else {
                "Camera: $directionLabel. Question: $trimmed"
            }
        }

        internal fun buildVisionRequestJson(
            base64Jpeg: String,
            question: String,
            directionLabel: String,
            vehicleContext: String,
            detail: String = "auto",
        ): String {
            val safeDetail = when (detail.trim().lowercase()) {
                "low", "high", "auto" -> detail.trim().lowercase()
                else -> "auto"
            }
            val contentArray = JSONArray()
                .put(
                    JSONObject()
                        .put("type", "text")
                        .put("text", buildVisionUserText(question, directionLabel)),
                )
                .put(
                    JSONObject()
                        .put("type", "image_url")
                        .put(
                            "image_url",
                            JSONObject()
                                .put("url", "data:image/jpeg;base64,$base64Jpeg")
                                .put("detail", safeDetail),
                        ),
                )
            val messages = JSONArray()
                .put(
                    JSONObject()
                        .put("role", "system")
                        .put("content", buildVisionSystemPrompt(question, directionLabel, vehicleContext)),
                )
                .put(
                    JSONObject()
                        .put("role", "user")
                        .put("content", contentArray),
                )
            return JSONObject()
                .put("model", VISION_MODEL_NAME)
                .put("messages", messages)
                .put("max_tokens", VISION_MAX_TOKENS)
                .put("temperature", VISION_TEMPERATURE)
                .put("stream", false)
                .toString()
        }

        private fun prepareImageForUpload(jpegBytes: ByteArray): ByteArray {
            if (jpegBytes.size <= VISION_COMPRESS_THRESHOLD_BYTES) {
                return jpegBytes
            }
            return runCatching {
                val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(jpegBytes, 0, jpegBytes.size, boundsOpts)
                val srcW = boundsOpts.outWidth
                val srcH = boundsOpts.outHeight
                if (srcW <= 0 || srcH <= 0) return@runCatching jpegBytes
                var sampleSize = 1
                while (max(srcW / sampleSize, srcH / sampleSize) > VISION_MAX_DIMENSION_PX * 2) {
                    sampleSize *= 2
                }
                val decoded = BitmapFactory.decodeByteArray(
                    jpegBytes,
                    0,
                    jpegBytes.size,
                    BitmapFactory.Options().apply { inSampleSize = sampleSize },
                ) ?: return@runCatching jpegBytes
                val longest = max(decoded.width, decoded.height)
                val scaled = if (longest > VISION_MAX_DIMENSION_PX) {
                    val ratio = VISION_MAX_DIMENSION_PX.toFloat() / longest.toFloat()
                    val dstW = max(1, (decoded.width * ratio).roundToInt())
                    val dstH = max(1, (decoded.height * ratio).roundToInt())
                    Bitmap.createScaledBitmap(decoded, dstW, dstH, true).also {
                        if (it !== decoded) decoded.recycle()
                    }
                } else {
                    decoded
                }
                val out = ByteArrayOutputStream()
                scaled.compress(Bitmap.CompressFormat.JPEG, VISION_JPEG_QUALITY, out)
                scaled.recycle()
                val compressed = out.toByteArray()
                if (compressed.isNotEmpty() && compressed.size < jpegBytes.size) compressed else jpegBytes
            }.getOrDefault(jpegBytes)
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
