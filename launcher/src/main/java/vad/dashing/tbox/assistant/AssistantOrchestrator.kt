package vad.dashing.tbox.assistant

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import vad.dashing.tbox.DclLogRecorder
import vad.dashing.tbox.LauncherSafeMode
import vad.dashing.tbox.R
import vad.dashing.tbox.api.DclLlmQueryMode
import vad.dashing.tbox.api.DclLlmQueryOptions
import vad.dashing.tbox.phone.dialPhoneNumberOrRequestPermission

internal data class ExternalLlmStatus(
    val runtimeReady: Boolean,
    val modelFilePresent: Boolean,
    val modelLoaded: Boolean,
    val downloading: Boolean,
    val busy: Boolean,
    val safeMode: Boolean,
    val modelName: String,
    val modelSizeBytes: Long,
    val modelIsFineTuned: Boolean = true,
) {
    val modelDownloaded: Boolean
        get() = runtimeReady && modelFilePresent
}

internal sealed interface ExternalLlmQueryResult {
    data class Success(
        val text: String,
        val inferenceMs: Long,
        val loadMs: Long,
        val modelName: String,
    ) : ExternalLlmQueryResult
    data object SafeMode : ExternalLlmQueryResult
    data class ModelNotDownloaded(val status: ExternalLlmStatus) : ExternalLlmQueryResult
    data class NotLoaded(val status: ExternalLlmStatus) : ExternalLlmQueryResult
    data object Busy : ExternalLlmQueryResult
    data object Timeout : ExternalLlmQueryResult
    data class LoadFailed(val message: String) : ExternalLlmQueryResult
    data class InferenceFailed(val message: String) : ExternalLlmQueryResult
}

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
    val phoneChoices: List<AssistantPhoneChoice> = emptyList(),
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
    private const val MULTILINE_RESULT_AUTO_HIDE_MS = 12_000L
    private const val PHONE_CHOICES_AUTO_HIDE_MS = 20_000L
    private const val STARTUP_AUTO_LOAD_DELAY_MS = 2_000L
    private const val COMPOUND_COMMAND_GAP_MS = AssistantTools.SEQUENTIAL_CAN_DELAY_MS

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val audioEngine = AssistantAudioEngine()
    private val llmEngine = AssistantLlmEngine()
    private val history = mutableListOf<AssistantTurn>()
    private val startupAutoLoadAttempted = AtomicBoolean(false)

    /**
     * Future cloud LLM provider hook. Currently unconfigured stub (local-only mode).
     */
    @Volatile
    var cloudFallback: AssistantCloudFallback = UnconfiguredAssistantCloudFallback

    private var activeJob: Job? = null
    @Volatile
    private var unloadJob: Job? = null
    private var autoHideJob: Job? = null
    private val externalLlmBusy = AtomicBoolean(false)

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
                AssistantTtsEngine.stop()
                if (!ensureModelsLoaded(appContext)) return@launch

                _state.update {
                    it.copy(
                        stage = AssistantStage.LISTENING,
                        statusText = "Слушаю…",
                        errorMessage = null,
                        cloudFallbackTriggered = false,
                        phoneChoices = emptyList(),
                    )
                }
                val capture = audioEngine.captureUtterance(
                    context = appContext,
                    cueGuardMs = AssistantSoundPlayer.ACTIVATE_PLAYBACK_GUARD_MS,
                    onRecorderReady = { AssistantSoundPlayer.playActivate(appContext) },
                ).getOrThrow()
                DclLogRecorder.log(
                    "Assistant",
                    "Capture done: duration=${capture.captureDurationMs}ms samples=${capture.samples.size} " +
                        "timedOut=${capture.timedOut} preRoll=${capture.preRollMs}ms postCue=${capture.postCueMs}ms " +
                        "source=${capture.audioSource} recState=${capture.recordingState} " +
                        "minRms=${String.format(Locale.US, "%.4f", capture.minRms)} " +
                        "avgRms=${String.format(Locale.US, "%.4f", capture.avgRms)} " +
                        "maxRms=${String.format(Locale.US, "%.4f", capture.maxRms)} " +
                        "zeroChunks=${capture.zeroChunks}/${capture.totalChunks} " +
                        "speechDetected=${capture.speechDetected} " +
                        "vadThresh=${String.format(Locale.US, "%.2f", capture.vadThreshold)} " +
                        "ns=${capture.nsEnabled} aec=${capture.aecEnabled} agc=${capture.agcEnabled} " +
                        "readErr=${capture.readErrors}",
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
                    AssistantTtsEngine.awaitActivePlayback()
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
                        phoneChoices = emptyList(),
                    )
                }
                DclLogRecorder.log("Assistant", "Text command: \"$trimmed\"")
                val fastStart = SystemClock.elapsedRealtime()
                val fastMatches = tryFastPathAll(appContext, trimmed)
                if (fastMatches != null) {
                    val elapsed = SystemClock.elapsedRealtime() - fastStart
                    executeParsedTools(
                        context = appContext,
                        userText = trimmed,
                        calls = fastMatches.map { it.toToolCall() },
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

    fun scheduleStartupAutoLoadIfEnabled(context: Context) {
        val appContext = context.applicationContext
        if (LauncherSafeMode.isActive) return
        if (!AssistantConfig.isAutoLoadOnStartupEnabled(appContext)) return
        if (!startupAutoLoadAttempted.compareAndSet(false, true)) return
        if (!AssistantModelStore.areAllModelsPresent(appContext)) {
            DclLogRecorder.log("Assistant", "Startup auto-load skipped: models missing")
            return
        }
        if (audioEngine.isLoaded && llmEngine.isLoaded) return
        if (activeJob?.isActive == true) return

        DclLogRecorder.log("Assistant", "Startup auto-load scheduled (+${STARTUP_AUTO_LOAD_DELAY_MS}ms)")
        activeJob = scope.launch {
            delay(STARTUP_AUTO_LOAD_DELAY_MS)
            if (!AssistantConfig.isAutoLoadOnStartupEnabled(appContext)) return@launch
            if (audioEngine.isLoaded && llmEngine.isLoaded) return@launch
            if (!AssistantModelStore.areAllModelsPresent(appContext)) return@launch

            DclLogRecorder.log("Assistant", "Startup auto-load started")
            val loaded = ensureModelsLoaded(appContext)
            if (loaded) {
                currentCoroutineContext().ensureActive()
                val readyMessage = appContext.getString(R.string.assistant_ready_message)
                DclLogRecorder.log("Assistant", "Startup auto-load completed")
                _state.update {
                    it.copy(
                        stage = AssistantStage.RESULT,
                        statusText = readyMessage,
                        lastTranscript = "",
                        lastReply = "",
                        lastToolName = "",
                        lastRawJson = "",
                        lastSttMs = 0L,
                        lastLlmMs = 0L,
                        modelsLoaded = true,
                        errorMessage = null,
                    )
                }
                showOverlay(appContext)
                scheduleOverlayHide(RESULT_AUTO_HIDE_MS)
            }
        }
    }

    fun preloadModels(context: Context) {
        val appContext = context.applicationContext
        if (!AssistantModelStore.areAllModelsPresent(appContext)) return
        if (audioEngine.isLoaded && llmEngine.isLoaded) return
        activeJob?.cancel()
        activeJob = scope.launch {
            val loaded = runCatching { ensureModelsLoaded(appContext) }.getOrDefault(false)
            if (loaded) {
                currentCoroutineContext().ensureActive()
                val readyMessage = appContext.getString(R.string.assistant_ready_message)
                _state.update {
                    it.copy(
                        stage = AssistantStage.IDLE,
                        statusText = readyMessage,
                        modelsLoaded = true,
                        errorMessage = null,
                    )
                }
            }
        }
    }

    fun resetContext() {
        history.clear()
        scope.launch {
            llmEngine.resetContext()
        }
        _state.update {
            it.copy(
                statusText = "Контекст диалога сброшен",
                lastReply = "",
                lastToolName = "",
                phoneChoices = emptyList(),
            )
        }
    }

    fun selectPhoneChoice(context: Context, choice: AssistantPhoneChoice) {
        val appContext = context.applicationContext
        autoHideJob?.cancel()
        dialPhoneNumberOrRequestPermission(appContext, choice.dialNumber)
        DclLogRecorder.log("Assistant", "Phone choice selected: ${choice.label} -> ${choice.dialNumber}")
        _state.update {
            it.copy(
                stage = AssistantStage.RESULT,
                statusText = "Звоню: ${choice.label}",
                lastReply = "Звоню: ${choice.label}",
                errorMessage = null,
                phoneChoices = emptyList(),
            )
        }
        scheduleOverlayHide(2_500L)
    }

    fun cancel() {
        AssistantTtsEngine.stop()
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
                phoneChoices = emptyList(),
            )
        }
    }

    fun unloadModels(updateStatus: Boolean = true) {
        AssistantTtsEngine.release()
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
        val fastMatches = tryFastPathAll(context, userText)
        if (fastMatches != null) {
            val elapsed = SystemClock.elapsedRealtime() - fastStart
            executeParsedTools(
                context = context,
                userText = userText,
                calls = fastMatches.map { it.toToolCall() },
                rawJson = "",
                latencyMs = elapsed,
                isFastPath = true,
            )
            return
        }

        val compoundClauses = AssistantFastPathRouter.splitAndExpandCompoundClauses(userText)
        if (compoundClauses.size >= 2) {
            val resolvedClauses = compoundClauses.map { clause ->
                clause to tryFastPath(context, clause)
            }
            if (resolvedClauses.any { it.second != null }) {
                _state.update {
                    it.copy(
                        stage = AssistantStage.THINKING,
                        statusText = "Анализирую команды…",
                    )
                }
                val combinedCalls = mutableListOf<Triple<AssistantToolCall, String, Boolean>>()
                var totalLatencyMs = SystemClock.elapsedRealtime() - fastStart
                for ((clause, fastMatch) in resolvedClauses) {
                    if (fastMatch != null) {
                        combinedCalls += Triple(fastMatch.toToolCall(), "", true)
                    } else {
                        val llmResult = llmEngine.infer(clause).getOrThrow()
                        totalLatencyMs += llmResult.inferenceMs
                        val parsed = AssistantToolParser.parse(llmResult.rawJson).getOrThrow()
                        combinedCalls += Triple(parsed, llmResult.rawJson, false)
                    }
                }
                executeCompoundCalls(
                    context = context,
                    userText = userText,
                    calls = combinedCalls,
                    latencyMs = totalLatencyMs,
                )
                return
            }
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

    private fun tryFastPathAll(context: Context, userText: String): List<AssistantFastPathMatch>? =
        AssistantFastPathRouter.routeAll(userText) { query ->
            AssistantTools.matchInstalledApp(context, query) != null
        }

    private fun AssistantFastPathMatch.toToolCall(): AssistantToolCall {
        val json = JSONObject()
        for ((k, v) in stringArgs) json.put(k, v)
        for ((k, v) in intArgs) json.put(k, v)
        for ((k, v) in boolArgs) json.put(k, v)
        return AssistantToolCall(tool = tool, args = json, reply = reply)
    }

    private suspend fun executeParsedTools(
        context: Context,
        userText: String,
        calls: List<AssistantToolCall>,
        rawJson: String,
        latencyMs: Long,
        isFastPath: Boolean,
    ) {
        if (calls.size == 1) {
            executeParsedTool(
                context = context,
                userText = userText,
                parsed = calls.first(),
                rawJson = rawJson,
                latencyMs = latencyMs,
                isFastPath = isFastPath,
            )
            return
        }
        executeCompoundCalls(
            context = context,
            userText = userText,
            calls = calls.map { Triple(it, rawJson, isFastPath) },
            latencyMs = latencyMs,
        )
    }

    private suspend fun executeCompoundCalls(
        context: Context,
        userText: String,
        calls: List<Triple<AssistantToolCall, String, Boolean>>,
        latencyMs: Long,
    ) {
        val lastCall = calls.lastOrNull()?.first
        _state.update {
            it.copy(
                stage = AssistantStage.EXECUTING,
                statusText = "Выполняю…",
                lastToolName = calls.joinToString("+") { (call, _, _) -> call.tool },
                lastRawJson = calls.joinToString(" | ") { (call, raw, isFast) ->
                    if (isFast) "[fast-path] ${call.tool} ${call.args}" else raw
                },
                lastLlmMs = latencyMs,
            )
        }

        val messages = mutableListOf<String>()
        var executedCount = 0
        var lastError: String? = null
        var pendingPhoneChoices: List<AssistantPhoneChoice> = emptyList()
        for ((index, entry) in calls.withIndex()) {
            val (parsed, _, isFastPath) = entry
            if (index > 0) {
                delay(COMPOUND_COMMAND_GAP_MS)
            }
            val execution = AssistantTools.execute(context, parsed)
            val sourceTag = if (isFastPath) "FastPath (compound)" else "Tool call (compound)"
            DclLogRecorder.log(
                "Assistant",
                "$sourceTag [${index + 1}/${calls.size}]: tool=${parsed.tool} args=${parsed.args} reply=\"${parsed.reply}\"",
            )
            when (execution) {
                is AssistantToolExecutionResult.Executed -> {
                    executedCount++
                    messages += execution.message
                    DclLogRecorder.log("Assistant", "Executed: ${execution.tool} -> ${execution.message}")
                }
                is AssistantToolExecutionResult.PhoneChoices -> {
                    executedCount++
                    messages += execution.message
                    pendingPhoneChoices = execution.choices
                    DclLogRecorder.log(
                        "Assistant",
                        "PhoneChoices: ${execution.tool} -> ${execution.choices.size} option(s)",
                    )
                }
                is AssistantToolExecutionResult.Blocked -> {
                    lastError = execution.reason
                    messages += execution.reason
                    DclLogRecorder.log("Assistant", "Blocked: ${execution.tool} -> ${execution.reason}")
                }
                is AssistantToolExecutionResult.Failed -> {
                    lastError = execution.reason
                    messages += execution.reason
                    DclLogRecorder.log("Assistant", "Failed: ${execution.tool} -> ${execution.reason}")
                }
                is AssistantToolExecutionResult.CloudDelegation -> {
                    val query = execution.query.ifBlank { userText }
                    val effectiveSnapshot = AssistantTools.buildVehicleStateSnapshot()
                    DclLogRecorder.log("Assistant", "CloudDelegation (compound): \"$query\"")
                    val cloudReply = when (val res = cloudFallback.ask(query, effectiveSnapshot, history.toList())) {
                        is AssistantCloudResult.Answer -> res.text
                        is AssistantCloudResult.NotConfigured -> res.reason
                        is AssistantCloudResult.Error -> "Ошибка облачной модели: ${res.message}"
                    }
                    messages += cloudReply
                }
            }
        }

        val summary = messages.joinToString("; ")
        rememberTurn(userText, summary)
        if (executedCount > 0 || lastError == null) {
            _state.update {
                it.copy(
                    stage = AssistantStage.RESULT,
                    statusText = summary,
                    lastReply = summary,
                    lastToolName = calls.joinToString("+") { (call, _, _) -> call.tool }.ifBlank { lastCall?.tool.orEmpty() },
                    errorMessage = null,
                    phoneChoices = pendingPhoneChoices,
                )
            }
        } else {
            _state.update {
                it.copy(
                    stage = AssistantStage.ERROR,
                    statusText = summary,
                    lastReply = summary,
                    errorMessage = lastError,
                    phoneChoices = emptyList(),
                )
            }
        }
        if (summary.isNotBlank()) {
            AssistantTtsEngine.speakAsync(context, summary)
        }
        val hideDelay = when {
            pendingPhoneChoices.isNotEmpty() -> PHONE_CHOICES_AUTO_HIDE_MS
            summary.contains('\n') -> MULTILINE_RESULT_AUTO_HIDE_MS
            else -> RESULT_AUTO_HIDE_MS
        }
        scheduleOverlayHide(hideDelay)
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
                        phoneChoices = emptyList(),
                    )
                }
            }
            is AssistantToolExecutionResult.PhoneChoices -> {
                DclLogRecorder.log(
                    "Assistant",
                    "PhoneChoices: ${execution.tool} -> ${execution.choices.size} option(s)",
                )
                rememberTurn(userText, execution.message)
                _state.update {
                    it.copy(
                        stage = AssistantStage.RESULT,
                        statusText = execution.message,
                        lastReply = execution.message,
                        errorMessage = null,
                        phoneChoices = execution.choices,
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
                        phoneChoices = emptyList(),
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
                        phoneChoices = emptyList(),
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
                        phoneChoices = emptyList(),
                    )
                }
            }
        }
        val finalReply = _state.value.lastReply
        if (finalReply.isNotBlank()) {
            AssistantTtsEngine.speakAsync(context, finalReply)
        }
        val hideDelay = when {
            _state.value.phoneChoices.isNotEmpty() -> PHONE_CHOICES_AUTO_HIDE_MS
            _state.value.statusText.contains('\n') -> MULTILINE_RESULT_AUTO_HIDE_MS
            else -> RESULT_AUTO_HIDE_MS
        }
        scheduleOverlayHide(hideDelay)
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

    fun getExternalLlmStatus(context: Context): ExternalLlmStatus {
        val appContext = context.applicationContext
        val modelFile = AssistantConfig.modelFile(appContext, AssistantModelKind.LLM)
        val modelFilePresent = modelFile.isFile && modelFile.length() > 0L
        val modelSizeBytes = if (modelFilePresent) modelFile.length() else 0L
        return ExternalLlmStatus(
            runtimeReady = AssistantNativeLoader.areLibrariesReady(appContext),
            modelFilePresent = modelFilePresent,
            modelLoaded = llmEngine.isLoaded,
            downloading = AssistantModelStore.state.value.isDownloading,
            busy = _state.value.isBusy || externalLlmBusy.get(),
            safeMode = LauncherSafeMode.isActive,
            modelName = modelFile.name,
            modelSizeBytes = modelSizeBytes,
            modelIsFineTuned = true,
        )
    }

    /**
     * Runs a silent single-turn query on the shared [llmEngine] for external DCL API callers.
     * Loads only the LLM (without VAD/STT or showing the assistant overlay) when [autoLoad] is true.
     */
    suspend fun queryLlmExternally(
        context: Context,
        prompt: String,
        options: DclLlmQueryOptions,
        autoLoad: Boolean,
    ): ExternalLlmQueryResult {
        val appContext = context.applicationContext
        if (LauncherSafeMode.isActive) {
            return ExternalLlmQueryResult.SafeMode
        }
        val initialStatus = getExternalLlmStatus(appContext)
        if (!initialStatus.modelDownloaded) {
            return ExternalLlmQueryResult.ModelNotDownloaded(initialStatus)
        }
        if (_state.value.isBusy || !externalLlmBusy.compareAndSet(false, true)) {
            return ExternalLlmQueryResult.Busy
        }
        return try {
            unloadJob?.join()
            var loadMs = 0L
            if (!llmEngine.isLoaded) {
                if (!autoLoad) {
                    return ExternalLlmQueryResult.NotLoaded(getExternalLlmStatus(appContext))
                }
                val loadStart = SystemClock.elapsedRealtime()
                val loadResult = llmEngine.load(appContext)
                if (loadResult.isFailure) {
                    val msg = loadResult.exceptionOrNull()?.message ?: "Не удалось загрузить Qwen3"
                    DclLogRecorder.log("Assistant", "External LLM load failed: $msg")
                    return ExternalLlmQueryResult.LoadFailed(msg)
                }
                loadMs = SystemClock.elapsedRealtime() - loadStart
            }

            val inferenceResult = withTimeoutOrNull(options.timeoutMs.toLong()) {
                when (options.mode) {
                    DclLlmQueryMode.TOOL_JSON -> {
                        llmEngine.infer(prompt).map { it.rawJson to it.inferenceMs }
                    }
                    DclLlmQueryMode.TEXT -> {
                        llmEngine.inferText(
                            userText = prompt,
                            systemPrompt = options.systemPrompt,
                            maxTokens = options.maxTokens,
                            timeoutMs = options.timeoutMs,
                            temperature = options.temperature,
                            topP = options.topP,
                            topK = options.topK,
                            repeatPenalty = options.repeatPenalty,
                        ).map { it.text to it.inferenceMs }
                    }
                }
            } ?: run {
                llmEngine.cancelActiveInference()
                DclLogRecorder.log("Assistant", "External LLM query timed out after ${options.timeoutMs}ms")
                return ExternalLlmQueryResult.Timeout
            }

            inferenceResult.fold(
                onSuccess = { (text, inferenceMs) ->
                    ExternalLlmQueryResult.Success(
                        text = text,
                        inferenceMs = inferenceMs,
                        loadMs = loadMs,
                        modelName = initialStatus.modelName,
                    )
                },
                onFailure = { error ->
                    val msg = error.message ?: error.javaClass.simpleName
                    DclLogRecorder.log("Assistant", "External LLM query failed: $msg")
                    ExternalLlmQueryResult.InferenceFailed(msg)
                },
            )
        } catch (cancelled: CancellationException) {
            llmEngine.cancelActiveInference()
            ExternalLlmQueryResult.InferenceFailed(cancelled.message ?: "LLM inference canceled")
        } finally {
            externalLlmBusy.set(false)
        }
    }

    private fun scheduleOverlayHide(delayMs: Long = RESULT_AUTO_HIDE_MS) {
        autoHideJob?.cancel()
        autoHideJob = scope.launch {
            delay(delayMs)
            if (!_state.value.isBusy) {
                AssistantStatusOverlayWindow.hide()
                _state.update { it.copy(stage = AssistantStage.IDLE, phoneChoices = emptyList()) }
            }
        }
    }
}
