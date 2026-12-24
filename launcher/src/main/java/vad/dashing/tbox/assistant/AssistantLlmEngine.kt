package vad.dashing.tbox.assistant

import android.content.Context
import android.os.SystemClock
import android.util.Log
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import net.ladenthin.llama.LlamaModel
import net.ladenthin.llama.args.LoadMode
import net.ladenthin.llama.args.LogFormat
import net.ladenthin.llama.callback.CancellationToken
import net.ladenthin.llama.parameters.InferenceParameters
import net.ladenthin.llama.parameters.ModelParameters
import net.ladenthin.llama.value.LogLevel
import vad.dashing.tbox.DclLogRecorder

internal data class AssistantChatMessage(
    val role: Role,
    val content: String,
) {
    enum class Role {
        SYSTEM,
        USER,
        ASSISTANT,
    }
}

internal data class AssistantLlmResult(
    val rawJson: String,
    val inferenceMs: Long,
    val promptReusedTurns: Int,
)

/**
 * Qwen3 non-thinking ChatML template.
 * Keeps the system prompt identical across turns so llama.cpp KV-cache reuse hits consistently,
 * and pre-fills an empty `<think>` block so Qwen3 skips reasoning tokens on mobile CPUs.
 */
internal object Qwen3NoThinkChatTemplate {
    val stops: List<String> = listOf("<|im_end|>", "<|endoftext|>")

    fun format(messages: List<AssistantChatMessage>): String = buildString {
        for ((roleEnum, content) in messages) {
            val role = when (roleEnum) {
                AssistantChatMessage.Role.SYSTEM -> "system"
                AssistantChatMessage.Role.USER -> "user"
                AssistantChatMessage.Role.ASSISTANT -> "assistant"
            }
            append("<|im_start|>").append(role).append('\n')
            append(content).append("<|im_end|>\n")
        }
        append("<|im_start|>assistant\n<think>\n\n</think>\n\n")
    }
}

internal class AssistantLlmEngine {
    companion object {
        private const val TAG = "AssistantLlmEngine"
        private const val SLOT_ID = 0

        private val nativeLoggerConfigured = AtomicBoolean(false)

        /**
         * Strict JSON grammar forcing Qwen3 to emit a single compact tool call object.
         */
        val TOOL_CALL_GBNF: String = """
            root ::= "{" ws "\"tool\"" ws ":" ws tool-name ws "," ws "\"args\"" ws ":" ws obj ws "," ws "\"reply\"" ws ":" ws string ws "}"
            tool-name ::= "\"set_climate\"" | "\"set_heating\"" | "\"set_drive_mode\"" | "\"set_adas\"" | "\"set_body\"" | "\"set_audio\"" | "\"set_display\"" | "\"open_camera\"" | "\"open_app\"" | "\"navigate_to\"" | "\"call_contact\"" | "\"delegate_to_cloud\"" | "\"reply_only\""
            obj ::= "{" ws (pair (ws "," ws pair)*)? ws "}"
            pair ::= string ws ":" ws value
            value ::= string | number | "true" | "false" | "null"
            string ::= "\"" char* "\""
            char ::= [^"\\\x7F\x00-\x1F] | "\\" (["\\/bfnrt] | "u" [0-9a-fA-F] [0-9a-fA-F] [0-9a-fA-F] [0-9a-fA-F])
            number ::= "-"? ([0-9] | [1-9][0-9]*) ("." [0-9]+)?
            ws ::= [ \t\n]*
        """.trimIndent()

        val SYSTEM_PROMPT: String = """
            Ты локальный голосовой ассистент автомобиля Jetour Dashing.
            Понимай живую русскую речь и контекст диалога без точных команд.
            Отвечай ТОЛЬКО одним JSON-объектом: {"tool":"...","args":{...},"reply":"короткий ответ на русском"}.
            Доступные инструменты (12 групп):
            1. set_climate: {"power":"on|off|toggle","ac":"on|off|toggle","auto":"on|off|toggle","sync":"on|off|toggle","recirc":"on|off|toggle","front_defrost":"on|off|toggle","rear_defrost":"on|off|toggle","windscreen_heat":"on|off|toggle","pm25":"on|off|toggle","driver_temp":16..32,"pass_temp":16..32,"temp_delta":-5..5,"fan_speed":1..8,"fan_dir":"face|foot|face_foot|defrost|defrost_foot"}
            2. set_heating: {"steering_wheel":"on|off|toggle","seat":"fl|fr|rl|rr|front|all","heat":0..3,"vent":0..3}
            3. set_drive_mode: {"mode":"eco|normal|sport|snow|mud|sand|smart"}
            4. set_adas: {"target":"parking_radar|avh|hdc|esc_off|fcw|bsd|dow|ldw|lka|hma","state":"on|off|toggle"}
            5. set_body: {"target":"mirrors|trunk|rear_fog|wireless_charging|door_autolock|car_wash_mode","state":"on|off|toggle|fold|unfold|open_close|pause"}
            6. set_audio: {"channel":"media|navi|phone|voice","volume":0..30,"delta":-10..10,"action":"mute|unmute|play|pause|next|prev"}
            7. set_display: {"brightness":1..10,"delta":-5..5,"theme":"light|dark|toggle","screen_off":true}
            8. open_camera: {"mode":"avm_360|toggle"}
            9. open_app: {"query":"название приложения"}
            10. navigate_to: {"query":"название сохранённого адреса"}
            11. call_contact: {"query":"имя контакта"}
            12. delegate_to_cloud: {"query":"исходный вопрос пользователя"} — используй, если вопрос НЕ про управление машиной (погода, факты, советы, общение).
            Правила:
            - Если пользователь говорит «жарко/душно» — уменьши температуру (temp_delta:-2) или включи AC/вентиляцию.
            - Если «холодно/замёрз» — увеличь температуру (temp_delta:2) или включи подогрев сиденья/руля.
            - «Выключи всё лишнее» / «назад как было» учитывай по предыдущим сообщениям.
            - Поле reply всегда короткое (2–6 слов), по-русски.
        """.trimIndent()

        private fun ensureNativeLoggerConfigured() {
            if (!nativeLoggerConfigured.compareAndSet(false, true)) return
            runCatching {
                LlamaModel.setLogger(LogFormat.TEXT) { level, message ->
                    val trimmed = message.trim()
                    if (trimmed.isEmpty()) return@setLogger
                    when (level) {
                        LogLevel.ERROR -> {
                            Log.e(TAG, "llama.cpp: $trimmed")
                            DclLogRecorder.log("Assistant", "llama.cpp ERR: $trimmed")
                        }
                        LogLevel.WARN -> Log.w(TAG, "llama.cpp: $trimmed")
                        else -> Log.d(TAG, "llama.cpp: $trimmed")
                    }
                }
            }.onFailure { error ->
                nativeLoggerConfigured.set(false)
                Log.w(TAG, "Failed to install llama.cpp native logger", error)
            }
        }
    }

    private class ActiveInferenceCancel {
        val token = CancellationToken()
        val cancelled = AtomicBoolean(false)

        fun cancel() {
            cancelled.set(true)
            token.cancel()
        }
    }

    private val mutex = Mutex()

    @Volatile
    private var model: LlamaModel? = null

    @Volatile
    private var activeCancel: ActiveInferenceCancel? = null

    private val messages = mutableListOf(
        AssistantChatMessage(AssistantChatMessage.Role.SYSTEM, SYSTEM_PROMPT),
    )

    private var completedTurns: Int = 0

    val isLoaded: Boolean
        get() = model != null

    suspend fun load(context: Context): Result<Unit> = withContext(Dispatchers.IO) {
        mutex.withLock {
            runCatching {
                if (model != null) return@runCatching
                val modelFile = AssistantConfig.modelFile(context, AssistantModelKind.LLM)
                require(modelFile.isFile && (modelFile.length() > 0L)) {
                    "Не найден файл ${modelFile.name}"
                }

                ensureNativeLoggerConfigured()

                val params = ModelParameters()
                    .setModel(modelFile.absolutePath)
                    .setOffline(true)
                    .setFit(false)
                    .setCtxSize(AssistantConfig.LLM_CONTEXT_SIZE)
                    .setBatchSize(AssistantConfig.LLM_BATCH_SIZE)
                    .setUbatchSize(AssistantConfig.LLM_UBATCH_SIZE)
                    .setThreads(AssistantConfig.LLM_THREADS)
                    .setThreadsBatch(AssistantConfig.LLM_THREADS)
                    .setGpuLayers(0)
                    .setParallel(1)
                    .setLoadMode(LoadMode.MMAP)
                    .enableSlotsEndpoint()

                val loadedModel = LlamaModel(params)
                model = loadedModel
                resetHistoryLocked()
                val buildInfo = runCatching { LlamaModel.getLlamaCppBuildInfo() }.getOrDefault("unknown")
                val msg = "Qwen3-1.7B Q4_0 loaded (llama-android, ctx=${AssistantConfig.LLM_CONTEXT_SIZE}, " +
                    "batch=${AssistantConfig.LLM_BATCH_SIZE}, threads=${AssistantConfig.LLM_THREADS}, build=$buildInfo)"
                Log.i(TAG, msg)
                DclLogRecorder.log("Assistant", msg)
            }
        }
    }

    suspend fun infer(
        userText: String,
        vehicleStateSnapshot: String,
    ): Result<AssistantLlmResult> = withContext(Dispatchers.IO) {
        mutex.withLock {
            currentCoroutineContext().ensureActive()
            val activeModel = model ?: return@withLock Result.failure(IllegalStateException("LLM-модель не загружена"))
            if (completedTurns >= AssistantConfig.MAX_HISTORY_TURNS) {
                resetHistoryLocked()
                runCatching { activeModel.eraseSlot(SLOT_ID) }
            }

            val promptWithState = if (vehicleStateSnapshot.isNotBlank()) {
                "[Состояние: $vehicleStateSnapshot]\nЗапрос: $userText"
            } else {
                userText
            }
            val turnMessages = messages + AssistantChatMessage(
                role = AssistantChatMessage.Role.USER,
                content = promptWithState,
            )
            val prompt = Qwen3NoThinkChatTemplate.format(turnMessages)
            val inferenceParams = InferenceParameters(prompt)
                .withCachePrompt(true)
                .withSlotId(SLOT_ID)
                .withNPredict(AssistantConfig.LLM_MAX_OUTPUT_TOKENS)
                .withTMaxPredictMs(AssistantConfig.LLM_MAX_PREDICT_MS)
                .withTemperature(0.1f)
                .withTopP(0.9f)
                .withTopK(20)
                .withRepeatPenalty(1.05f)
                .withGrammar(TOOL_CALL_GBNF)
                .withStopStrings(*Qwen3NoThinkChatTemplate.stops.toTypedArray())

            val cancelHandle = ActiveInferenceCancel()
            activeCancel = cancelHandle
            val cancelRegistration = currentCoroutineContext().job.invokeOnCompletion { cause ->
                if (cause is CancellationException) {
                    cancelHandle.cancel()
                }
            }
            val startMs = SystemClock.elapsedRealtime()
            val rawResult = try {
                currentCoroutineContext().ensureActive()
                val raw = activeModel.complete(inferenceParams, cancelHandle.token).trim()
                if (cancelHandle.cancelled.get()) {
                    throw CancellationException("LLM inference canceled")
                }
                if (raw.isBlank()) {
                    Result.failure(IllegalStateException("LLM вернула пустой ответ"))
                } else {
                    Result.success(raw)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                if (cancelHandle.cancelled.get()) {
                    throw CancellationException("LLM inference canceled")
                }
                Result.failure(error)
            } finally {
                cancelRegistration.dispose()
                if (activeCancel === cancelHandle) {
                    activeCancel = null
                }
            }

            rawResult.map { raw ->
                val elapsed = SystemClock.elapsedRealtime() - startMs
                messages += AssistantChatMessage(AssistantChatMessage.Role.USER, promptWithState)
                messages += AssistantChatMessage(AssistantChatMessage.Role.ASSISTANT, raw)
                completedTurns += 1
                val reused = (completedTurns - 1).coerceAtLeast(0)
                Log.i(TAG, "LLM reply in ${elapsed}ms (turns=$completedTurns): $raw")
                DclLogRecorder.log("Assistant", "LLM (${elapsed}ms, reused=$reused): $raw")
                AssistantLlmResult(
                    rawJson = raw,
                    inferenceMs = elapsed,
                    promptReusedTurns = reused,
                )
            }
        }
    }

    fun cancelActiveInference() {
        activeCancel?.cancel()
    }

    suspend fun resetContext() = withContext(Dispatchers.IO) {
        cancelActiveInference()
        mutex.withLock {
            resetHistoryLocked()
            runCatching { model?.eraseSlot(SLOT_ID) }
        }
    }

    suspend fun release() = withContext(Dispatchers.IO) {
        cancelActiveInference()
        mutex.withLock {
            val toClose = model
            model = null
            resetHistoryLocked()
            runCatching { toClose?.close() }
        }
    }

    private fun resetHistoryLocked() {
        messages.clear()
        messages += AssistantChatMessage(AssistantChatMessage.Role.SYSTEM, SYSTEM_PROMPT)
        completedTurns = 0
    }
}
