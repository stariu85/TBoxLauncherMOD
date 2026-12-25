package vad.dashing.tbox.assistant

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONObject
import vad.dashing.tbox.DclLogRecorder

internal enum class AssistantStage {
    IDLE,
    LOADING_MODELS,
    LISTENING,
    TRANSCRIBING,
    THINKING,
    EXECUTING,
    RESULT,
    ERROR,
}

internal data class AssistantUiState(
    val stage: AssistantStage = AssistantStage.IDLE,
    val statusText: String = "",
    val lastTranscript: String = "",
    val lastReply: String = "",
    val lastToolName: String = "",
    val lastRawJson: String = "",
    val lastSttMs: Long = 0L,
    val lastLlmMs: Long = 0L,
    val modelsLoaded: Boolean = false,
    val errorMessage: String? = null,
    val cloudFallbackTriggered: Boolean = false,
) {
    val isBusy: Boolean
        get() = stage == AssistantStage.LOADING_MODELS ||
            stage == AssistantStage.LISTENING ||
            stage == AssistantStage.TRANSCRIBING ||
            stage == AssistantStage.THINKING ||
            stage == AssistantStage.EXECUTING
}

internal object AssistantOrchestrator {
    private const val TAG = "AssistantOrchestrator"
    private const val RESULT_AUTO_HIDE_MS = 4_500L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val audioEngine = AssistantAudioEngine()
    private val llmEngine = AssistantLlmEngine()
    private val history = mutableListOf<AssistantTurn>()

    /**
     * Future cloud LLM provider hook. Currently unconfigured stub (local-only mode).
     */
    @Volatile
    var cloudFallback: AssistantCloudFallback = UnconfiguredAssistantCloudFallback

    private var activeJob: Job? = null
    private var unloadJob: Job? = null
    private var autoHideJob: Job? = null

    private val _state = MutableStateFlow(AssistantUiState())
    val state: StateFlow<AssistantUiState> = _state.asStateFlow()

    fun hasRecordAudioPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    fun toggleListening(context: Context) {
        val appContext = context.applicationContext
        when (_state.value.stage) {
            AssistantStage.LISTENING -> {
                audioEngine.requestStopListening()
            }
            AssistantStage.LOADING_MODELS,
            AssistantStage.TRANSCRIBING,
            AssistantStage.THINKING,
            AssistantStage.EXECUTING,
            -> {
                cancel()
            }
            AssistantStage.IDLE,
            AssistantStage.RESULT,
            AssistantStage.ERROR,
            -> {
                startVoiceSession(appContext)
            }
        }
    }

    fun startVoiceSession(context: Context) {
        val appContext = context.applicationContext
        if (!hasRecordAudioPermission(appContext)) {
            DclLogRecorder.log("Assistant", "Voice session aborted: RECORD_AUDIO not granted")
            AssistantPermissionActivity.start(appContext)
            showOverlay(appContext)
            _state.update {
                it.copy(
                    stage = AssistantStage.ERROR,
                    statusText = "Нет доступа к микрофону",
                    errorMessage = "Выдайте разрешение RECORD_AUDIO в настройках ассистента",
                )
            }
            scheduleOverlayHide()
            return
        }
        if (!AssistantModelStore.areAllModelsPresent(appContext)) {
            DclLogRecorder.log("Assistant", "Voice session aborted: models missing")
            showOverlay(appContext)
            _state.update {
                it.copy(
                    stage = AssistantStage.ERROR,
                    statusText = "Модели не скачаны",
                    errorMessage = "Откройте Настройки → Ассистент и нажмите «Скачать необходимые файлы»",
                )
            }
            scheduleOverlayHide()
            return
        }

        autoHideJob?.cancel()
        activeJob?.cancel()
        showOverlay(appContext)

        activeJob = scope.launch {
            try {
                AssistantSoundPlayer.init(appContext)
                if (!ensureModelsLoaded(appContext)) return@launch

                _state.update {
                    it.copy(
                        stage = AssistantStage.LISTENING,
                        statusText = "Слушаю…",
                        errorMessage = null,
                        cloudFallbackTriggered = false,
                    )
                }
                AssistantSoundPlayer.playActivate(appContext)
                delay(AssistantSoundPlayer.ACTIVATE_PLAYBACK_GUARD_MS)

                val capture = audioEngine.captureUtterance(appContext).getOrThrow()
                DclLogRecorder.log(
                    "Assistant",
                    "Capture done: duration=${capture.captureDurationMs}ms samples=${capture.samples.size} timedOut=${capture.timedOut}",
                )
                if (capture.samples.isEmpty()) {
                    _state.update {
                        it.copy(
                            stage = AssistantStage.IDLE,
                            statusText = if (capture.timedOut) "Речь не обнаружена" else "Отменено",
                        )
                    }
                    scheduleOverlayHide(2_000L)
                    return@launch
                }

                AssistantSoundPlayer.playConfirm(appContext)
                _state.update {
                    it.copy(
                        stage = AssistantStage.TRANSCRIBING,
                        statusText = "Распознаю речь…",
                    )
                }
                val sttStart = SystemClock.elapsedRealtime()
                val transcript = audioEngine.transcribe(capture.samples).getOrThrow()
                val sttMs = SystemClock.elapsedRealtime() - sttStart
                Log.i(TAG, "STT (${sttMs}ms): $transcript")
                DclLogRecorder.log("Assistant", "STT (${sttMs}ms): \"$transcript\"")

                if (transcript.isBlank()) {
                    _state.update {
                        it.copy(
                            stage = AssistantStage.IDLE,
                            statusText = "Не удалось распознать фразу",
                            lastSttMs = sttMs,
                        )
                    }
                    scheduleOverlayHide(2_500L)
                    return@launch
                }

                _state.update {
                    it.copy(
                        lastTranscript = transcript,
                        lastSttMs = sttMs,
                    )
                }
                processTextInternal(appContext, transcript)
            } catch (cancelled: CancellationException) {
                Log.i(TAG, "Voice session canceled")
                _state.update { it.copy(stage = AssistantStage.IDLE, statusText = "Отменено") }
                scheduleOverlayHide(1_500L)
            } catch (error: Throwable) {
                Log.e(TAG, "Voice session failed", error)
                DclLogRecorder.log("Assistant", "Voice session error: ${error.message ?: error.javaClass.simpleName}")
                _state.update {
                    it.copy(
                        stage = AssistantStage.ERROR,
                        statusText = "Ошибка ассистента",
                        errorMessage = error.message ?: error.javaClass.simpleName,
                    )
                }
                scheduleOverlayHide()
            } finally {
                if (AssistantConfig.isAutoUnloadEnabled(appContext)) {
                    unloadModels(updateStatus = false)
                }
            }
        }
    }

    fun runTextCommand(context: Context, text: String) {
        val trimmed = text.trim()
        if (trimmed.isBlank()) return
        val appContext = context.applicationContext

        autoHideJob?.cancel()
        activeJob?.cancel()
        showOverlay(appContext)

        activeJob = scope.launch {
            try {
                _state.update {
                    it.copy(
                        lastTranscript = trimmed,
                        lastSttMs = 0L,
                        errorMessage = null,
                        cloudFallbackTriggered = false,
                    )
                }
                DclLogRecorder.log("Assistant", "Text command: \"$trimmed\"")
                val fastStart = SystemClock.elapsedRealtime()
                val fastMatch = tryFastPath(appContext, trimmed)
                if (fastMatch != null) {
                    val elapsed = SystemClock.elapsedRealtime() - fastStart
                    executeParsedTool(
                        context = appContext,
                        userText = trimmed,
                        parsed = fastMatch.toToolCall(),
                        rawJson = "",
                        latencyMs = elapsed,
                        isFastPath = true,
                    )
                    return@launch
                }

                if (!AssistantModelStore.areAllModelsPresent(appContext)) {
                    _state.update {
                        it.copy(
                            stage = AssistantStage.ERROR,
                            statusText = "Модели не скачаны",
                            errorMessage = "Сначала скачайте необходимые файлы моделей",
                        )
                    }
                    scheduleOverlayHide()
                    return@launch
                }
                if (!ensureModelsLoaded(appContext)) return@launch
                processTextInternal(appContext, trimmed)
            } catch (_: CancellationException) {
                _state.update { it.copy(stage = AssistantStage.IDLE, statusText = "Отменено") }
            } catch (error: Throwable) {
                Log.e(TAG, "Text command failed", error)
                DclLogRecorder.log("Assistant", "Text command error: ${error.message ?: error.javaClass.simpleName}")
                _state.update {
                    it.copy(
                        stage = AssistantStage.ERROR,
                        statusText = "Ошибка обработки",
                        errorMessage = error.message ?: error.javaClass.simpleName,
                    )
                }
                scheduleOverlayHide()
            }
        }
    }

    fun preloadModels(context: Context) {
        val appContext = context.applicationContext
        if (!AssistantModelStore.areAllModelsPresent(appContext)) return
        if (audioEngine.isLoaded && llmEngine.isLoaded) return
        activeJob?.cancel()
        activeJob = scope.launch {
            runCatching { ensureModelsLoaded(appContext) }
        }
    }

    fun resetContext() {
        history.clear()
        scope.launch {
            llmEngine.resetContext()
        }
        _state.update {
            it.copy(statusText = "Контекст диалога сброшен", lastReply = "", lastToolName = "")
        }
    }

    fun cancel() {
        audioEngine.requestStopListening()
        llmEngine.cancelActiveInference()
        activeJob?.cancel()
        activeJob = null
        autoHideJob?.cancel()
        AssistantStatusOverlayWindow.hide()
        _state.update {
            it.copy(
                stage = AssistantStage.IDLE,
                statusText = "",
                errorMessage = null,
            )
        }
    }

    fun unloadModels(updateStatus: Boolean = true) {
        audioEngine.requestStopListening()
        llmEngine.cancelActiveInference()
        activeJob?.cancel()
        activeJob = null
        audioEngine.release()
        history.clear()
        val previousUnload = unloadJob
        unloadJob = scope.launch {
            previousUnload?.join()
            llmEngine.release()
            DclLogRecorder.log("Assistant", "Models unloaded from RAM")
            _state.update {
                if (updateStatus && activeJob == null) {
                    it.copy(
                        stage = AssistantStage.IDLE,
                        statusText = "Модели выгружены из памяти",
                        modelsLoaded = false,
                    )
                } else {
                    it.copy(modelsLoaded = false)
                }
            }
        }
    }

    private suspend fun ensureModelsLoaded(context: Context): Boolean {
        unloadJob?.join()
        if (audioEngine.isLoaded && llmEngine.isLoaded) {
            _state.update { it.copy(modelsLoaded = true) }
            return true
        }
        _state.update {
            it.copy(
                stage = AssistantStage.LOADING_MODELS,
                statusText = "Загружаю модели (первый запуск)…",
                errorMessage = null,
            )
        }
        val audioResult = audioEngine.load(context)
        if (audioResult.isFailure) {
            val msg = audioResult.exceptionOrNull()?.message ?: "Ошибка загрузки VAD/STT"
            DclLogRecorder.log("Assistant", "VAD/STT load failed: $msg")
            _state.update {
                it.copy(stage = AssistantStage.ERROR, statusText = "Ошибка VAD/STT", errorMessage = msg)
            }
            scheduleOverlayHide()
            return false
        }
        val llmResult = llmEngine.load(context)
        if (llmResult.isFailure) {
            val msg = llmResult.exceptionOrNull()?.message ?: "Ошибка загрузки Qwen3"
            DclLogRecorder.log("Assistant", "LLM load failed: $msg")
            _state.update {
                it.copy(stage = AssistantStage.ERROR, statusText = "Ошибка LLM", errorMessage = msg)
            }
            scheduleOverlayHide()
            return false
        }
        _state.update { it.copy(modelsLoaded = true) }
        return true
    }

    private suspend fun processTextInternal(context: Context, userText: String) {
        val fastStart = SystemClock.elapsedRealtime()
        val fastMatch = tryFastPath(context, userText)
        if (fastMatch != null) {
            val elapsed = SystemClock.elapsedRealtime() - fastStart
            executeParsedTool(
                context = context,
                userText = userText,
                parsed = fastMatch.toToolCall(),
                rawJson = "",
                latencyMs = elapsed,
                isFastPath = true,
            )
            return
        }

        _state.update {
            it.copy(
                stage = AssistantStage.THINKING,
                statusText = "Анализирую команду…",
            )
        }
        val llmResult = llmEngine.infer(userText).getOrThrow()
        val parsed = AssistantToolParser.parse(llmResult.rawJson).getOrThrow()
        executeParsedTool(
            context = context,
            userText = userText,
            parsed = parsed,
            rawJson = llmResult.rawJson,
            latencyMs = llmResult.inferenceMs,
            isFastPath = false,
        )
    }

    private fun tryFastPath(context: Context, userText: String): AssistantFastPathMatch? =
        AssistantFastPathRouter.route(userText) { query ->
            AssistantTools.matchInstalledApp(context, query) != null
        }

    private fun AssistantFastPathMatch.toToolCall(): AssistantToolCall {
        val json = JSONObject()
        for ((k, v) in stringArgs) json.put(k, v)
        for ((k, v) in intArgs) json.put(k, v)
        for ((k, v) in boolArgs) json.put(k, v)
        return AssistantToolCall(tool = tool, args = json, reply = reply)
    }

    private suspend fun executeParsedTool(
        context: Context,
        userText: String,
        parsed: AssistantToolCall,
        rawJson: String,
        latencyMs: Long,
        isFastPath: Boolean,
        snapshot: String = "",
    ) {
        _state.update {
            it.copy(
                stage = AssistantStage.EXECUTING,
                statusText = "Выполняю…",
                lastToolName = parsed.tool,
                lastRawJson = if (isFastPath) "[fast-path] ${parsed.tool} ${parsed.args}" else rawJson,
                lastLlmMs = latencyMs,
            )
        }

        val execution = AssistantTools.execute(context, parsed)
        val sourceTag = if (isFastPath) "FastPath (${latencyMs}ms)" else "Tool call"
        DclLogRecorder.log(
            "Assistant",
            "$sourceTag: tool=${parsed.tool} args=${parsed.args} reply=\"${parsed.reply}\"",
        )
        when (execution) {
            is AssistantToolExecutionResult.Executed -> {
                DclLogRecorder.log("Assistant", "Executed: ${execution.tool} -> ${execution.message}")
                rememberTurn(userText, execution.message)
                _state.update {
                    it.copy(
                        stage = AssistantStage.RESULT,
                        statusText = execution.message,
                        lastReply = execution.message,
                        errorMessage = null,
                    )
                }
            }
            is AssistantToolExecutionResult.Blocked -> {
                DclLogRecorder.log("Assistant", "Blocked: ${execution.tool} -> ${execution.reason}")
                rememberTurn(userText, execution.reason)
                _state.update {
                    it.copy(
                        stage = AssistantStage.ERROR,
                        statusText = execution.reason,
                        lastReply = execution.reason,
                        errorMessage = execution.reason,
                    )
                }
            }
            is AssistantToolExecutionResult.Failed -> {
                DclLogRecorder.log("Assistant", "Failed: ${execution.tool} -> ${execution.reason}")
                _state.update {
                    it.copy(
                        stage = AssistantStage.ERROR,
                        statusText = execution.reason,
                        lastReply = execution.reason,
                        errorMessage = execution.reason,
                    )
                }
            }
            is AssistantToolExecutionResult.CloudDelegation -> {
                val query = execution.query.ifBlank { userText }
                val effectiveSnapshot = snapshot.ifBlank { AssistantTools.buildVehicleStateSnapshot() }
                DclLogRecorder.log("Assistant", "CloudDelegation: \"$query\"")
                val cloudReply = when (val res = cloudFallback.ask(query, effectiveSnapshot, history.toList())) {
                    is AssistantCloudResult.Answer -> res.text
                    is AssistantCloudResult.NotConfigured -> res.reason
                    is AssistantCloudResult.Error -> "Ошибка облачной модели: ${res.message}"
                }
                rememberTurn(userText, cloudReply)
                _state.update {
                    it.copy(
                        stage = AssistantStage.RESULT,
                        statusText = cloudReply,
                        lastReply = cloudReply,
                        cloudFallbackTriggered = true,
                        errorMessage = null,
                    )
                }
            }
        }
        scheduleOverlayHide()
    }

    private fun rememberTurn(userText: String, reply: String) {
        history.add(AssistantTurn(userText = userText, assistantReply = reply))
        while (history.size > AssistantConfig.MAX_HISTORY_TURNS) {
            history.removeAt(0)
        }
    }

    private fun showOverlay(context: Context) {
        AssistantStatusOverlayWindow.show(context)
    }

    private fun scheduleOverlayHide(delayMs: Long = RESULT_AUTO_HIDE_MS) {
        autoHideJob?.cancel()
        autoHideJob = scope.launch {
            delay(delayMs)
            if (!_state.value.isBusy) {
                AssistantStatusOverlayWindow.hide()
                _state.update { it.copy(stage = AssistantStage.IDLE) }
            }
        }
    }
}
