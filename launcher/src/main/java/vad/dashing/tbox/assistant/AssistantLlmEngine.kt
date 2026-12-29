package vad.dashing.tbox.assistant

import android.content.Context
import android.os.Debug
import android.os.SystemClock
import android.util.Log
import java.util.Collections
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

internal data class AssistantLlmTextResult(
    val text: String,
    val inferenceMs: Long,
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
        private const val MAX_STARTUP_DIAGNOSTICS = 32

        private val nativeLoggerConfigured = AtomicBoolean(false)
        private val startupDiagnosticsBuffer = Collections.synchronizedList(mutableListOf<String>())

        /**
         * Strict JSON grammar forcing Qwen3 to emit a single compact tool call object.
         */
        val TOOL_CALL_GBNF: String = """
            root ::= "{" ws "\"tool\"" ws ":" ws tool-name ws "," ws "\"args\"" ws ":" ws obj ws "," ws "\"reply\"" ws ":" ws string ws "}"
            tool-name ::= "\"set_climate\"" | "\"set_heating\"" | "\"set_drive_mode\"" | "\"set_adas\"" | "\"set_body\"" | "\"set_audio\"" | "\"set_display\"" | "\"open_camera\"" | "\"open_app\"" | "\"navigate_to\"" | "\"call_contact\"" | "\"get_status\"" | "\"delegate_to_cloud\"" | "\"reply_only\""
            obj ::= "{" ws (pair (ws "," ws pair)*)? ws "}"
            pair ::= string ws ":" ws value
            value ::= string | number | "true" | "false" | "null"
            string ::= "\"" char* "\""
            char ::= [^"\\\x7F\x00-\x1F] | "\\" (["\\/bfnrt] | "u" [0-9a-fA-F] [0-9a-fA-F] [0-9a-fA-F] [0-9a-fA-F])
            number ::= "-"? ([0-9] | [1-9][0-9]*) ("." [0-9]+)?
            ws ::= [ \t\n]*
        """.trimIndent()

        // Must match /tools/voice_sft (data/system_prompt.txt) verbatim for the fine-tuned model.
        const val SYSTEM_PROMPT: String =
            """Команды Jetour Dashing. Отвечай ТОЛЬКО JSON {"tool":"...","args":{...},"reply":"..."}. Инструменты: set_climate,set_heating,set_drive_mode,set_adas,set_body,set_audio,set_display,open_camera,open_app,navigate_to,call_contact,get_status,delegate_to_cloud,reply_only."""

        private val STARTUP_DIAGNOSTIC_MARKERS = listOf(
            "load_backend",
            "system_info",
            "cpu_type",
            "dotprod",
        )

        private val DIAGNOSTIC_LOG_MARKERS = STARTUP_DIAGNOSTIC_MARKERS + listOf(
            "prompt eval time",
            "eval time",
            "total time",
            "slot print_timing",
        )

        private fun shouldForwardDiagnostic(message: String): Boolean {
            val lower = message.lowercase()
            return DIAGNOSTIC_LOG_MARKERS.any { lower.contains(it) }
        }

        private fun shouldBufferStartupDiagnostic(message: String): Boolean {
            val lower = message.lowercase()
            return STARTUP_DIAGNOSTIC_MARKERS.any { lower.contains(it) }
        }

        private fun recordStartupDiagnostic(line: String) {
            synchronized(startupDiagnosticsBuffer) {
                if (startupDiagnosticsBuffer.size >= MAX_STARTUP_DIAGNOSTICS) return
                if (!startupDiagnosticsBuffer.contains(line)) {
                    startupDiagnosticsBuffer.add(line)
                }
            }
        }

        private fun ensureNativeLoggerConfigured() {
            if (!nativeLoggerConfigured.compareAndSet(false, true)) return
            runCatching {
                LlamaModel.setLogger(LogFormat.TEXT) { level, message ->
                    val trimmed = message.trim()
                    if (trimmed.isEmpty()) return@setLogger
                    if (shouldBufferStartupDiagnostic(trimmed)) {
                        recordStartupDiagnostic(trimmed)
                    }
                    when (level) {
                        LogLevel.ERROR -> {
                            Log.e(TAG, "llama.cpp: $trimmed")
                            DclLogRecorder.log("Assistant", "llama.cpp ERR: $trimmed")
                        }
                        LogLevel.WARN -> {
                            Log.w(TAG, "llama.cpp: $trimmed")
                            if (shouldForwardDiagnostic(trimmed)) {
                                DclLogRecorder.log("Assistant", "llama.cpp WARN: $trimmed")
                            }
                        }
                        else -> {
                            if (shouldForwardDiagnostic(trimmed)) {
                                Log.i(TAG, "llama.cpp: $trimmed")
                                DclLogRecorder.log("Assistant", "llama.cpp: $trimmed")
                            } else {
                                Log.d(TAG, "llama.cpp: $trimmed")
                            }
                        }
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

    @Volatile
    private var systemPrefixWarmed: Boolean = false

    @Volatile
    private var loadedModelSummary: String? = null

    @Volatile
    private var diagnosticsLoggedInSession: Boolean = false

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

                AssistantNativeLoader.ensureLlamaLoaded(context).getOrThrow()
                ensureNativeLoggerConfigured()
                synchronized(startupDiagnosticsBuffer) {
                    startupDiagnosticsBuffer.clear()
                }
                diagnosticsLoggedInSession = DclLogRecorder.isLoggingActive()

                val params = ModelParameters()
                    .setModel(modelFile.absolutePath)
                    .setOffline(true)
                    .setFit(false)
                    .setCtxSize(AssistantConfig.LLM_CONTEXT_SIZE)
                    .setCtxCheckpoints(AssistantConfig.LLM_CONTEXT_CHECKPOINTS)
                    .setBatchSize(AssistantConfig.LLM_BATCH_SIZE)
                    .setUbatchSize(AssistantConfig.LLM_UBATCH_SIZE)
                    .setThreads(AssistantConfig.LLM_THREADS)
                    .setThreadsBatch(AssistantConfig.LLM_THREADS_BATCH)
                    .setGpuLayers(0)
                    .setParallel(1)
                    .setCacheRamMib(0)
                    .setClearIdle(false)
                    // llama-android 6.0.0 does not expose --no-repack; LoadMode.NONE avoids keeping
                    // a duplicate ~371 MiB clean GGUF file mmap in PSS alongside CPU_REPACK weights.
                    .setLoadMode(LoadMode.NONE)
                    .setLogVerbosity(4)
                    .enableSlotsEndpoint()

                val heapBeforeMb = Debug.getNativeHeapAllocatedSize() / 1_048_576
                val loadedModel = LlamaModel(params)
                val heapAfterMb = Debug.getNativeHeapAllocatedSize() / 1_048_576
                model = loadedModel
                systemPrefixWarmed = false
                val buildInfo = runCatching { LlamaModel.getLlamaCppBuildInfo() }.getOrDefault("unknown")
                val msg = "${modelFile.name} loaded (llama-android, ctx=${AssistantConfig.LLM_CONTEXT_SIZE}, " +
                    "ctxCheckpoints=${AssistantConfig.LLM_CONTEXT_CHECKPOINTS}, " +
                    "batch=${AssistantConfig.LLM_BATCH_SIZE}, ubatch=${AssistantConfig.LLM_UBATCH_SIZE}, " +
                    "cacheRam=0, loadMode=none, threads=${AssistantConfig.LLM_THREADS}/${AssistantConfig.LLM_THREADS_BATCH}, " +
                    "stateless=true, nativeHeap=$heapBeforeMb->$heapAfterMb MB, build=$buildInfo)"
                loadedModelSummary = msg
                Log.i(TAG, msg)
                DclLogRecorder.log("Assistant", msg)

                warmUpSystemPromptLocked(loadedModel)
            }
        }
    }

    private fun warmUpSystemPromptLocked(loadedModel: LlamaModel) {
        runCatching {
            val startMs = SystemClock.elapsedRealtime()
            val systemPrefix = "<|im_start|>system\n$SYSTEM_PROMPT<|im_end|>\n"
            val warmupParams = InferenceParameters(systemPrefix)
                .withCachePrompt(true)
                .withSlotId(SLOT_ID)
                .withNPredict(0)
            loadedModel.complete(warmupParams)
            systemPrefixWarmed = true
            val elapsed = SystemClock.elapsedRealtime() - startMs
            Log.i(TAG, "System prompt KV-cache warmed in ${elapsed}ms")
            DclLogRecorder.log("Assistant", "LLM warmup (${elapsed}ms)")
        }.onFailure { error ->
            systemPrefixWarmed = false
            Log.w(TAG, "System prompt warmup skipped", error)
        }
    }

    private fun replayStartupDiagnosticsIfNeeded() {
        if (!DclLogRecorder.isLoggingActive()) {
            diagnosticsLoggedInSession = false
            return
        }
        if (diagnosticsLoggedInSession) return
        diagnosticsLoggedInSession = true
        loadedModelSummary?.let { summary ->
            DclLogRecorder.log("Assistant", "init: $summary")
        }
        val lines = synchronized(startupDiagnosticsBuffer) {
            startupDiagnosticsBuffer.toList()
        }
        for (line in lines) {
            DclLogRecorder.log("Assistant", "llama.cpp (init): $line")
        }
    }

    /**
     * Stateless single-turn inference: sends only the constant fine-tuned SYSTEM_PROMPT plus
     * the raw user utterance (no vehicleStateSnapshot, no accumulated history turns) so
     * llama.cpp keeps reusing the warmed system KV-cache prefix and failed outputs never poison
     * subsequent commands.
     */
    suspend fun infer(userText: String): Result<AssistantLlmResult> = withContext(Dispatchers.IO) {
        mutex.withLock {
            currentCoroutineContext().ensureActive()
            val activeModel = model ?: return@withLock Result.failure(IllegalStateException("LLM-модель не загружена"))
            replayStartupDiagnosticsIfNeeded()

            val turnMessages = listOf(
                AssistantChatMessage(AssistantChatMessage.Role.SYSTEM, SYSTEM_PROMPT),
                AssistantChatMessage(AssistantChatMessage.Role.USER, userText),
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
            val wasPrefixWarmed = systemPrefixWarmed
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
                systemPrefixWarmed = true
                val reused = if (wasPrefixWarmed) 1 else 0
                Log.i(TAG, "LLM reply in ${elapsed}ms (prefixReused=$reused): $raw")
                DclLogRecorder.log("Assistant", "LLM (${elapsed}ms, reused=$reused): $raw")
                AssistantLlmResult(
                    rawJson = raw,
                    inferenceMs = elapsed,
                    promptReusedTurns = reused,
                )
            }
        }
    }

    /**
     * Stateless free-form text generation without [TOOL_CALL_GBNF] grammar.
     * Used by the external DCL Launcher API so third-party voice assistants can query Qwen offline.
     */
    suspend fun inferText(
        userText: String,
        systemPrompt: String?,
        maxTokens: Int,
        timeoutMs: Int,
        temperature: Float,
        topP: Float,
        topK: Int,
        repeatPenalty: Float,
    ): Result<AssistantLlmTextResult> = withContext(Dispatchers.IO) {
        mutex.withLock {
            currentCoroutineContext().ensureActive()
            val activeModel = model ?: return@withLock Result.failure(IllegalStateException("LLM-модель не загружена"))
            replayStartupDiagnosticsIfNeeded()

            val turnMessages = buildList {
                if (!systemPrompt.isNullOrBlank()) {
                    add(AssistantChatMessage(AssistantChatMessage.Role.SYSTEM, systemPrompt))
                }
                add(AssistantChatMessage(AssistantChatMessage.Role.USER, userText))
            }
            val prompt = Qwen3NoThinkChatTemplate.format(turnMessages)
            val inferenceParams = InferenceParameters(prompt)
                .withCachePrompt(false)
                .withSlotId(SLOT_ID)
                .withNPredict(maxTokens)
                .withTMaxPredictMs(timeoutMs)
                .withTemperature(temperature)
                .withTopP(topP)
                .withTopK(topK)
                .withRepeatPenalty(repeatPenalty)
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
                val cleaned = vad.dashing.tbox.api.stripLeadingThinkBlock(raw)
                if (cleaned.isBlank()) {
                    Result.failure(IllegalStateException("LLM вернула пустой ответ"))
                } else {
                    Result.success(cleaned)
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
                // Free-form prompt shares SLOT_ID=0, so mark the fine-tuned system prefix stale.
                systemPrefixWarmed = false
            }

            rawResult.map { text ->
                val elapsed = SystemClock.elapsedRealtime() - startMs
                Log.i(TAG, "External LLM text reply in ${elapsed}ms (${text.length} chars)")
                DclLogRecorder.log("Assistant", "External LLM text (${elapsed}ms, len=${text.length})")
                AssistantLlmTextResult(
                    text = text,
                    inferenceMs = elapsed,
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
            systemPrefixWarmed = false
            runCatching { model?.eraseSlot(SLOT_ID) }
        }
    }

    suspend fun release() = withContext(Dispatchers.IO) {
        cancelActiveInference()
        mutex.withLock {
            val toClose = model
            model = null
            systemPrefixWarmed = false
            loadedModelSummary = null
            diagnosticsLoggedInSession = false
            runCatching { toClose?.close() }
        }
    }
}
