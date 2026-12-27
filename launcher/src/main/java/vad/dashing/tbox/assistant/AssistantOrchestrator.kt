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
import org.json.JSONObject
import vad.dashing.tbox.DclLogRecorder
import vad.dashing.tbox.LauncherSafeMode
import vad.dashing.tbox.R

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
    private const val MULTILINE_RESULT_AUTO_HIDE_MS = 12_000L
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
                val capture = audioEngine.captureUtterance(
                    context = appContext,
                    cueGuardMs = AssistantSoundPlayer.ACTIVATE_PLAYBACK_GUARD_MS,
                    onRecorderReady = { AssistantSoundPlayer.playActivate(appContext) },
                ).getOrThrow()
                DclLogRecorder.log(
                    "Assistant",
                    "Capture done: duration=${capture.captureDurationMs}ms samples=${capture.samples.size} " +
                        "timedOut=${capture.timedOut} preRoll=${capture.preRollMs}ms postCue=${capture.postCueMs}ms " +
                        "maxRms=${String.format(Locale.US, "%.4f", capture.maxRms)} readErr=${capture.readErrors}",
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
                )
            }
        } else {
            _state.update {
                it.copy(
                    stage = AssistantStage.ERROR,
                    statusText = summary,
                    lastReply = summary,
                    errorMessage = lastError,
                )
            }
        }
        scheduleOverlayHide(if (summary.contains('\n')) MULTILINE_RESULT_AUTO_HIDE_MS else RESULT_AUTO_HIDE_MS)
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
        val hideDelay = if (_state.value.statusText.contains('\n')) MULTILINE_RESULT_AUTO_HIDE_MS else RESULT_AUTO_HIDE_MS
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
