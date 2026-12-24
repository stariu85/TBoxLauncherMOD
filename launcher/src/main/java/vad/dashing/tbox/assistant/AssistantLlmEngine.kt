package vad.dashing.tbox.assistant

import android.content.Context
import android.os.SystemClock
import android.util.Log
import io.github.fadizg.kmpai.llm.ChatMessage
import io.github.fadizg.kmpai.llm.ChatSession
import io.github.fadizg.kmpai.llm.ChatTemplate
import io.github.fadizg.kmpai.llm.EngineConfig
import io.github.fadizg.kmpai.llm.Grammar
import io.github.fadizg.kmpai.llm.LlmEngine
import io.github.fadizg.kmpai.llm.LlmEnvironment
import io.github.fadizg.kmpai.llm.ModelSource
import io.github.fadizg.kmpai.llm.SamplingParams
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import vad.dashing.tbox.DclLogRecorder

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
internal val Qwen3NoThinkChatTemplate: ChatTemplate = ChatTemplate.Custom(
    formatter = { messages ->
        buildString {
            for (m in messages) {
                val role = when (m.role) {
                    ChatMessage.Role.SYSTEM -> "system"
                    ChatMessage.Role.USER -> "user"
                    ChatMessage.Role.ASSISTANT -> "assistant"
                }
                append("<|im_start|>").append(role).append('\n')
                append(m.content).append("<|im_end|>\n")
            }
            append("<|im_start|>assistant\n<think>\n\n</think>\n\n")
        }
    },
    stops = listOf("<|im_end|>", "<|endoftext|>"),
)

internal class AssistantLlmEngine {
    companion object {
        private const val TAG = "AssistantLlmEngine"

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
            char ::= [^"\\\x00-\x1F] | "\\" (["\\/bfnrt] | "u" [0-9a-fA-F]{4})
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
    }

    private val mutex = Mutex()

    @Volatile
    private var engine: LlmEngine? = null

    @Volatile
    private var session: ChatSession? = null

    private var completedTurns: Int = 0

    val isLoaded: Boolean
        get() = engine != null && session != null

    suspend fun load(context: Context): Result<Unit> = withContext(Dispatchers.IO) {
        mutex.withLock {
            runCatching {
                if (engine != null && session != null) return@runCatching
                val modelFile = AssistantConfig.modelFile(context, AssistantModelKind.LLM)
                require(modelFile.isFile && modelFile.length() > 0L) {
                    "Не найден файл ${modelFile.name}"
                }

                val env = LlmEnvironment(context.applicationContext)
                val config = EngineConfig(
                    contextSize = AssistantConfig.LLM_CONTEXT_SIZE,
                    gpuLayers = 0,
                    threads = AssistantConfig.LLM_THREADS,
                    mmap = true,
                )
                val loadedEngine = env.load(
                    source = ModelSource.LocalFile(modelFile.absolutePath),
                    config = config,
                )
                val sampling = SamplingParams(
                    maxTokens = AssistantConfig.LLM_MAX_OUTPUT_TOKENS,
                    temperature = 0.1f,
                    topP = 0.9f,
                    topK = 20,
                    repeatPenalty = 1.05f,
                    grammar = Grammar.raw(TOOL_CALL_GBNF),
                )
                engine = loadedEngine
                session = ChatSession(
                    engine = loadedEngine,
                    template = Qwen3NoThinkChatTemplate,
                    systemPrompt = SYSTEM_PROMPT,
                    defaults = sampling,
                )
                completedTurns = 0
                val msg = "Qwen3-1.7B Q4_0 loaded (KV-cache enabled, ctx=${config.contextSize}, threads=${config.threads})"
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
            runCatching {
                val activeSession = session ?: error("LLM-модель не загружена")
                if (completedTurns >= AssistantConfig.MAX_HISTORY_TURNS) {
                    activeSession.reset()
                    completedTurns = 0
                }
                val startMs = SystemClock.elapsedRealtime()
                val promptWithState = if (vehicleStateSnapshot.isNotBlank()) {
                    "[Состояние: $vehicleStateSnapshot]\nЗапрос: $userText"
                } else {
                    userText
                }
                val raw = activeSession.complete(promptWithState)
                val elapsed = SystemClock.elapsedRealtime() - startMs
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

    suspend fun resetContext() {
        mutex.withLock {
            session?.reset()
            completedTurns = 0
        }
    }

    fun release() {
        runCatching { session?.reset() }
        runCatching { engine?.close() }
        session = null
        engine = null
        completedTurns = 0
    }
}
