package vad.dashing.tbox.assistant

import android.Manifest
import android.content.ComponentCallbacks2
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.os.SystemClock
import android.provider.MediaStore
import android.util.Log
import androidx.core.content.ContextCompat
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.max
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import vad.dashing.tbox.DclLogRecorder
import vad.dashing.tbox.LauncherSafeMode
import vad.dashing.tbox.R
import vad.dashing.tbox.api.DclLlmQueryMode
import vad.dashing.tbox.api.DclLlmQueryOptions
import vad.dashing.tbox.camd.CamdCameraDirection
import vad.dashing.tbox.camd.CamdCameraRepository
import vad.dashing.tbox.camd.CamdDirectionSnapshotResult
import vad.dashing.tbox.phone.CallerIdResolver
import vad.dashing.tbox.phone.IncomingCallVoiceAnswer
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
    TRAINING_RECORDING_PHRASE,
    TRAINING_CONFIRM_OVERWRITE,
    TRAINING_RECORDING_ACTIONS,
    TRAINING_SELECT_ACTIONS,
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
    val audioLoaded: Boolean = false,
    val llmLoaded: Boolean = false,
    val llmLoading: Boolean = false,
    val yandexTtsActiveOnStartup: Boolean = false,
    val errorMessage: String? = null,
    val cloudFallbackTriggered: Boolean = false,
    val phoneChoices: List<AssistantPhoneChoice> = emptyList(),
    val previewImage: Bitmap? = null,
    val trainingMode: AssistantTrainingMode? = null,
    val trainingEditCommandId: String? = null,
    val trainingPhrase: String = "",
    val trainingSteps: List<RecordedTrainingStep> = emptyList(),
) {
    val hasAnyLoaded: Boolean
        get() = audioLoaded || llmLoaded

    val isTraining: Boolean
        get() = stage == AssistantStage.TRAINING_RECORDING_PHRASE ||
            stage == AssistantStage.TRAINING_CONFIRM_OVERWRITE ||
            stage == AssistantStage.TRAINING_RECORDING_ACTIONS ||
            stage == AssistantStage.TRAINING_SELECT_ACTIONS

    val isBusy: Boolean
        get() = stage == AssistantStage.LOADING_MODELS ||
            stage == AssistantStage.LISTENING ||
            stage == AssistantStage.TRANSCRIBING ||
            stage == AssistantStage.THINKING ||
            stage == AssistantStage.EXECUTING ||
            isTraining
}

internal fun shouldTriggerBackgroundLlmLoad(
    isUserInvocation: Boolean,
    autoUnloadEnabled: Boolean,
    deepSeekAvailable: Boolean,
    llmAlreadyLoaded: Boolean,
    llmLoadInProgress: Boolean,
    llmModelPresent: Boolean,
): Boolean = isUserInvocation &&
    !autoUnloadEnabled &&
    !deepSeekAvailable &&
    !llmAlreadyLoaded &&
    !llmLoadInProgress &&
    llmModelPresent

@Suppress("DEPRECATION")
internal fun shouldUnloadAssistantOnTrimMemory(level: Int): Boolean =
    level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL ||
        level == ComponentCallbacks2.TRIM_MEMORY_MODERATE ||
        level >= ComponentCallbacks2.TRIM_MEMORY_COMPLETE

internal object AssistantOrchestrator {
    private const val TAG = "AssistantOrchestrator"
    private const val RESULT_AUTO_HIDE_MS = 4_500L
    private const val MULTILINE_RESULT_AUTO_HIDE_MS = 12_000L
    private const val PHONE_CHOICES_AUTO_HIDE_MS = 20_000L
    private const val POST_TTS_HIDE_GRACE_MS = 1_200L
    private const val STARTUP_AUTO_LOAD_DELAY_MS = 2_000L
    private const val COMPOUND_COMMAND_GAP_MS = AssistantTools.SEQUENTIAL_CAN_DELAY_MS
    private const val INCOMING_CALL_TTS_GUARD_MS = 200L
    private const val INCOMING_CALL_MAX_LISTEN_ATTEMPTS = 2
    private const val INCOMING_CALL_TOTAL_LISTEN_MS = 10_000L
    private const val INCOMING_CALL_ATTEMPT_MAX_MS = 5_000L
    private const val INCOMING_CALL_ATTEMPT_NO_SPEECH_MS = 4_500L
    private const val INCOMING_CALL_MIN_RETRY_REMAINING_MS = 1_500L
    private const val SNAP_PHOTO_DIR_NAME = "DCLPhoto"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val audioEngine = AssistantAudioEngine()
    private val llmEngine = AssistantLlmEngine()
    private val history = mutableListOf<AssistantTurn>()
    private val startupAutoLoadAttempted = AtomicBoolean(false)

    /**
     * Cloud LLM provider hook. Defaults to [DeepSeekCloudFallback] created lazily with app context
     * when [cloudFallback] remains [UnconfiguredAssistantCloudFallback].
     */
    @Volatile
    var cloudFallback: AssistantCloudFallback = UnconfiguredAssistantCloudFallback

    @Volatile
    private var defaultDeepSeekFallback: DeepSeekCloudFallback? = null

    private var activeJob: Job? = null
    private var incomingCallJob: Job? = null

    @Volatile
    private var incomingCallStatusCallback: ((String?) -> Unit)? = null
    @Volatile
    private var backgroundLlmLoadJob: Job? = null
    @Volatile
    private var unloadJob: Job? = null
    private var autoHideJob: Job? = null
    private var trainingStepsObserverJob: Job? = null
    private var pendingEditExistingActions: List<LearnedAction> = emptyList()
    private val externalLlmBusy = AtomicBoolean(false)

    private val _state = MutableStateFlow(AssistantUiState())
    val state: StateFlow<AssistantUiState> = _state.asStateFlow()

    fun hasRecordAudioPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    fun toggleListening(context: Context) {
        val appContext = context.applicationContext
        when (_state.value.stage) {
            AssistantStage.LISTENING,
            AssistantStage.TRAINING_RECORDING_PHRASE,
            -> {
                audioEngine.requestStopListening()
            }
            AssistantStage.TRAINING_RECORDING_ACTIONS -> {
                finishTrainingActionsRecording(appContext)
            }
            AssistantStage.TRAINING_CONFIRM_OVERWRITE,
            AssistantStage.TRAINING_SELECT_ACTIONS,
            -> {
                cancelTraining()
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
        if (!AssistantModelStore.areAudioModelsPresent(appContext)) {
            DclLogRecorder.log("Assistant", "Voice session aborted: audio models missing")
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
                if (!ensureAudioLoaded(appContext)) return@launch
                scheduleBackgroundLlmLoadForUser(appContext)

                _state.update {
                    it.copy(
                        stage = AssistantStage.LISTENING,
                        statusText = "Слушаю…",
                        errorMessage = null,
                        cloudFallbackTriggered = false,
                        phoneChoices = emptyList(),
                        previewImage = null,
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
                maybeAutoUnloadAfterSession(appContext, currentCoroutineContext()[Job])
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
                        previewImage = null,
                    )
                }
                DclLogRecorder.log("Assistant", "Text command: \"$trimmed\"")
                if (handleTrainingTriggerIfMatched(appContext, trimmed)) {
                    return@launch
                }
                if (executeLearnedCommandIfMatched(appContext, trimmed, latencyMs = 0L)) {
                    return@launch
                }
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
            } finally {
                maybeAutoUnloadAfterSession(appContext, currentCoroutineContext()[Job])
            }
        }
    }

    fun scheduleStartupAutoLoadIfEnabled(context: Context) {
        val appContext = context.applicationContext
        if (LauncherSafeMode.isActive) return
        if (!AssistantConfig.isAutoLoadOnStartupEnabled(appContext)) return
        if (!startupAutoLoadAttempted.compareAndSet(false, true)) return
        if (!AssistantModelStore.areAudioModelsPresent(appContext)) {
            DclLogRecorder.log("Assistant", "Startup auto-load skipped: audio models missing")
            return
        }
        if (audioEngine.isLoaded) return
        if (activeJob?.isActive == true) return

        DclLogRecorder.log("Assistant", "Startup auto-load scheduled (+${STARTUP_AUTO_LOAD_DELAY_MS}ms, mode=modular)")
        activeJob = scope.launch {
            delay(STARTUP_AUTO_LOAD_DELAY_MS)
            if (!AssistantConfig.isAutoLoadOnStartupEnabled(appContext)) return@launch
            if (audioEngine.isLoaded) return@launch
            if (!AssistantModelStore.areAudioModelsPresent(appContext)) return@launch

            DclLogRecorder.log("Assistant", "Startup auto-load started (VAD/STT only; LLM & local TTS stay lazy)")
            val loaded = ensureAudioLoaded(appContext)
            if (loaded) {
                currentCoroutineContext().ensureActive()
                val yandexTtsReady = runCatching {
                    AssistantTtsEngine.isYandexTtsReadyForStartup(appContext)
                }.getOrDefault(false)
                val deepSeekReady = runCatching {
                    resolveDefaultDeepSeekFallbackOrNull(appContext)?.isLikelyAvailable() == true
                }.getOrDefault(false)
                val readyMessage = appContext.getString(R.string.assistant_ready_message)
                DclLogRecorder.log(
                    "Assistant",
                    "Startup auto-load completed (mode=modular, audio=true, llm=${llmEngine.isLoaded}, " +
                        "deepSeekReady=$deepSeekReady, yandexTtsSkipLocal=$yandexTtsReady)",
                )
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
                        audioLoaded = audioEngine.isLoaded,
                        llmLoaded = llmEngine.isLoaded,
                        modelsLoaded = audioEngine.isLoaded && llmEngine.isLoaded,
                        yandexTtsActiveOnStartup = yandexTtsReady,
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
                        audioLoaded = audioEngine.isLoaded,
                        llmLoaded = llmEngine.isLoaded,
                        modelsLoaded = audioEngine.isLoaded && llmEngine.isLoaded,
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
                previewImage = null,
            )
        }
    }

    fun selectPhoneChoice(context: Context, choice: AssistantPhoneChoice) {
        val appContext = context.applicationContext
        autoHideJob?.cancel()
        dialPhoneNumberOrRequestPermission(appContext, choice.dialNumber)
        DclLogRecorder.log("Assistant", "Phone choice selected")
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
        cancelIncomingCallAnnouncement()
        AssistantTtsEngine.stop()
        AssistantTrainingRecorder.stopAndClear()
        trainingStepsObserverJob?.cancel()
        trainingStepsObserverJob = null
        pendingEditExistingActions = emptyList()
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
                previewImage = null,
                trainingMode = null,
                trainingEditCommandId = null,
                trainingPhrase = "",
                trainingSteps = emptyList(),
            )
        }
    }

    /**
     * Announces an incoming call via TTS and listens for a brief reply ("да"/"нет", "yes"/"no")
     * using VAD + GigaAM-v4 STT only (without loading Qwen3 LLM).
     */
    fun announceIncomingCallAndListen(
        context: Context,
        callerName: String?,
        onAnswer: () -> Unit,
        onDecline: () -> Unit = {},
        onStatusChanged: (String?) -> Unit,
    ) {
        val appContext = context.applicationContext
        if (!AssistantConfig.isAnnounceIncomingCallEnabled(appContext)) return
        if (!AssistantModelStore.areAudioModelsPresent(appContext)) {
            DclLogRecorder.log("Assistant", "Incoming call announce skipped: audio models missing")
            return
        }
        val yandexEnabled = AssistantConfig.isYandexTtsEnabled(appContext)
        val ttsModel = AssistantConfig.getSelectedTtsModel(appContext)
        val localTtsInstalled = AssistantTtsStore.isModelInstalled(appContext, ttsModel)
        if (!yandexEnabled && !localTtsInstalled) {
            DclLogRecorder.log(
                "Assistant",
                "Incoming call announce skipped: TTS unavailable (model=${ttsModel.id}, yandex=false)",
            )
            return
        }
        if (!hasRecordAudioPermission(appContext)) {
            DclLogRecorder.log("Assistant", "Incoming call announce skipped: RECORD_AUDIO missing")
            return
        }

        cancelIncomingCallAnnouncement(clearStatus = false)
        incomingCallStatusCallback = onStatusChanged
        lateinit var selfJob: Job
        val notifyStatus: (String?) -> Unit = { status ->
            if (incomingCallJob === selfJob) {
                onStatusChanged(status)
            }
        }
        selfJob = scope.launch(start = CoroutineStart.LAZY) {
            var ducked = false
            var loadDeferred: kotlinx.coroutines.Deferred<Result<Unit>>? = null
            try {
                // Keep ringtone/media ducked continuously across TTS, STT load, and listening
                // so the volume never jumps back up between the question and the user's reply.
                runCatching {
                    AssistantAudioDucker.duck(appContext)
                    ducked = true
                }

                // Preload VAD + STT in parallel with the TTS prompt so the microphone opens
                // right after the question ends instead of missing an immediate "да"/"нет".
                loadDeferred = async {
                    unloadJob?.join()
                    audioEngine.load(appContext)
                }

                val isRussian = Locale.getDefault().language.equals("ru", ignoreCase = true)
                val phrase = CallerIdResolver.formatIncomingCallAnnouncement(callerName, isRussian)
                notifyStatus(appContext.getString(R.string.assistant_announce_speaking))

                val ttsJob = AssistantTtsEngine.speakAsync(
                    context = appContext,
                    text = phrase,
                    duckAudio = true,
                    ignoreTtsSetting = true,
                )
                ttsJob?.join()
                currentCoroutineContext().ensureActive()

                val loadResult = loadDeferred.await()
                if (loadResult.isFailure) {
                    DclLogRecorder.log(
                        "Assistant",
                        "Incoming call STT load failed: ${loadResult.exceptionOrNull()?.message}",
                    )
                    return@launch
                }
                currentCoroutineContext().ensureActive()

                val listenDeadlineMs = SystemClock.elapsedRealtime() + INCOMING_CALL_TOTAL_LISTEN_MS
                for (attempt in 1..INCOMING_CALL_MAX_LISTEN_ATTEMPTS) {
                    val remainingMs = listenDeadlineMs - SystemClock.elapsedRealtime()
                    if (remainingMs < INCOMING_CALL_MIN_RETRY_REMAINING_MS) break

                    val captureResult = audioEngine.captureUtterance(
                        context = appContext,
                        cueGuardMs = if (attempt == 1) INCOMING_CALL_TTS_GUARD_MS else 0L,
                        maxListenDurationMs = minOf(INCOMING_CALL_ATTEMPT_MAX_MS, remainingMs),
                        noSpeechTimeoutMs = minOf(INCOMING_CALL_ATTEMPT_NO_SPEECH_MS, remainingMs),
                        minUtteranceSamples = AssistantAudioEngine.SHORT_REPLY_MIN_UTTERANCE_SAMPLES,
                        onRecorderReady = {
                            notifyStatus(appContext.getString(R.string.assistant_announce_listening))
                        },
                    )
                    currentCoroutineContext().ensureActive()

                    val capture = captureResult.getOrElse { error ->
                        DclLogRecorder.log(
                            "Assistant",
                            "Incoming call capture error (attempt=$attempt): ${error.message ?: error.javaClass.simpleName}",
                        )
                        return@launch
                    }
                    DclLogRecorder.log(
                        "Assistant",
                        "Incoming call capture (attempt=$attempt): duration=${capture.captureDurationMs}ms " +
                            "samples=${capture.samples.size} timedOut=${capture.timedOut} " +
                            "preRoll=${capture.preRollMs}ms postCue=${capture.postCueMs}ms " +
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
                    if (capture.totalChunks > 0 && capture.zeroChunks == capture.totalChunks) {
                        DclLogRecorder.log(
                            "Assistant",
                            "Incoming call capture warning: all-zero audio from ${capture.audioSource}",
                        )
                    }
                    if (capture.samples.isEmpty()) {
                        if (capture.timedOut) return@launch
                        continue
                    }

                    val sttResult = audioEngine.transcribe(capture.samples)
                    val transcript = sttResult.getOrElse { error ->
                        DclLogRecorder.log(
                            "Assistant",
                            "Incoming call STT error (attempt=$attempt): ${error.message ?: error.javaClass.simpleName}",
                        )
                        return@launch
                    }.trim()
                    currentCoroutineContext().ensureActive()

                    val classification = CallerIdResolver.classifyIncomingCallAnswer(transcript)
                    DclLogRecorder.log(
                        "Assistant",
                        "Incoming call reply (attempt=$attempt): transcript='$transcript' action=$classification",
                    )
                    when (classification) {
                        IncomingCallVoiceAnswer.ANSWER -> {
                            onAnswer()
                            return@launch
                        }
                        IncomingCallVoiceAnswer.DECLINE -> {
                            onDecline()
                            return@launch
                        }
                        IncomingCallVoiceAnswer.UNKNOWN -> Unit
                    }
                }
            } catch (_: CancellationException) {
                // Call was answered, declined, or ended while announcing/listening.
            } catch (e: Throwable) {
                Log.w(TAG, "announceIncomingCallAndListen failed", e)
                DclLogRecorder.log(
                    "Assistant",
                    "Incoming call announce error: ${e.message ?: e.javaClass.simpleName}",
                )
            } finally {
                loadDeferred?.cancel()
                if (ducked) {
                    runCatching { AssistantAudioDucker.restore(appContext) }
                }
                if (incomingCallJob === selfJob) {
                    incomingCallJob = null
                    incomingCallStatusCallback = null
                    onStatusChanged(null)
                    if (AssistantConfig.isAutoUnloadEnabled(appContext) &&
                        !_state.value.isBusy &&
                        !externalLlmBusy.get() &&
                        !llmEngine.isLoaded
                    ) {
                        audioEngine.release()
                        AssistantTtsEngine.release()
                    }
                }
            }
        }
        incomingCallJob = selfJob
        selfJob.start()
    }

    fun cancelIncomingCallAnnouncement(clearStatus: Boolean = true) {
        val job = incomingCallJob
        val statusCb = incomingCallStatusCallback
        incomingCallJob = null
        incomingCallStatusCallback = null
        if (job != null) {
            job.cancel()
            audioEngine.requestStopListening()
            AssistantTtsEngine.stop()
        }
        if (clearStatus) {
            statusCb?.invoke(null)
        }
    }

    fun startTrainingMode(
        context: Context,
        mode: AssistantTrainingMode = AssistantTrainingMode.NEW,
        editCommandId: String? = null,
        existingPhrase: String = "",
        existingActions: List<LearnedAction> = emptyList(),
    ) {
        val appContext = context.applicationContext
        val needPhrase = mode == AssistantTrainingMode.NEW ||
            mode == AssistantTrainingMode.EDIT_PHRASE ||
            mode == AssistantTrainingMode.EDIT_BOTH

        autoHideJob?.cancel()
        activeJob?.cancel()
        trainingStepsObserverJob?.cancel()
        AssistantTrainingRecorder.stopAndClear()
        AssistantTtsEngine.stop()
        showOverlay(appContext)

        if (!needPhrase) {
            beginTrainingActionsCapture(
                context = appContext,
                mode = mode,
                editCommandId = editCommandId,
                phrase = existingPhrase,
            )
            return
        }

        if (!hasRecordAudioPermission(appContext)) {
            AssistantPermissionActivity.start(appContext)
            _state.update {
                it.copy(
                    stage = AssistantStage.ERROR,
                    statusText = "Нет доступа к микрофону",
                    errorMessage = "Выдайте разрешение RECORD_AUDIO в настройках ассистента",
                    trainingMode = null,
                )
            }
            scheduleOverlayHide()
            return
        }
        if (!AssistantModelStore.areAudioModelsPresent(appContext)) {
            _state.update {
                it.copy(
                    stage = AssistantStage.ERROR,
                    statusText = "Модели не скачаны",
                    errorMessage = "Откройте Настройки → Ассистент и нажмите «Скачать необходимые файлы»",
                    trainingMode = null,
                )
            }
            scheduleOverlayHide()
            return
        }

        activeJob = scope.launch {
            try {
                AssistantSoundPlayer.init(appContext)
                if (!ensureAudioLoaded(appContext)) return@launch

                val phrasePrompt = appContext.getString(R.string.assistant_training_say_phrase)
                _state.update {
                    it.copy(
                        stage = AssistantStage.TRAINING_RECORDING_PHRASE,
                        statusText = phrasePrompt,
                        lastTranscript = "",
                        lastReply = "",
                        errorMessage = null,
                        phoneChoices = emptyList(),
                        trainingMode = mode,
                        trainingEditCommandId = editCommandId,
                        trainingPhrase = existingPhrase,
                        trainingSteps = emptyList(),
                    )
                }
                AssistantTtsEngine.speakAsync(appContext, phrasePrompt)
                AssistantTtsEngine.awaitActivePlayback()
                currentCoroutineContext().ensureActive()

                val capture = audioEngine.captureUtterance(
                    context = appContext,
                    cueGuardMs = AssistantSoundPlayer.ACTIVATE_PLAYBACK_GUARD_MS,
                    onRecorderReady = { AssistantSoundPlayer.playActivate(appContext) },
                ).getOrThrow()
                if (capture.samples.isEmpty()) {
                    val notHeardMsg = appContext.getString(R.string.assistant_training_phrase_not_heard)
                    _state.update {
                        it.copy(
                            stage = AssistantStage.ERROR,
                            statusText = notHeardMsg,
                            trainingMode = null,
                            trainingEditCommandId = null,
                        )
                    }
                    AssistantTtsEngine.speakAsync(appContext, notHeardMsg)
                    scheduleOverlayHide(2_500L)
                    return@launch
                }

                AssistantSoundPlayer.playConfirm(appContext)
                _state.update {
                    it.copy(
                        stage = AssistantStage.TRANSCRIBING,
                        statusText = "Распознаю фразу…",
                        trainingMode = mode,
                        trainingEditCommandId = editCommandId,
                    )
                }
                val sttStart = SystemClock.elapsedRealtime()
                val transcript = audioEngine.transcribe(capture.samples).getOrThrow().trim()
                val sttMs = SystemClock.elapsedRealtime() - sttStart
                DclLogRecorder.log("Assistant", "Training phrase STT (${sttMs}ms): \"$transcript\"")

                if (transcript.isBlank()) {
                    val notHeardMsg = appContext.getString(R.string.assistant_training_phrase_not_heard)
                    _state.update {
                        it.copy(
                            stage = AssistantStage.ERROR,
                            statusText = notHeardMsg,
                            lastSttMs = sttMs,
                            trainingMode = null,
                            trainingEditCommandId = null,
                        )
                    }
                    AssistantTtsEngine.speakAsync(appContext, notHeardMsg)
                    scheduleOverlayHide(2_500L)
                    return@launch
                }
                if (AssistantLearnedCommandMatcher.isTrainingCancelTrigger(transcript)) {
                    cancelTraining()
                    return@launch
                }
                if (AssistantLearnedCommandMatcher.isReservedTrainingPhrase(transcript)) {
                    val reservedMsg = appContext.getString(R.string.assistant_training_reserved_phrase)
                    _state.update {
                        it.copy(
                            stage = AssistantStage.ERROR,
                            statusText = reservedMsg,
                            lastTranscript = transcript,
                            lastSttMs = sttMs,
                            trainingMode = null,
                            trainingEditCommandId = null,
                            trainingPhrase = "",
                            trainingSteps = emptyList(),
                        )
                    }
                    AssistantTtsEngine.speakAsync(appContext, reservedMsg)
                    scheduleOverlayHide(3_000L)
                    return@launch
                }

                val conflict = AssistantLearnedCommandStore.findConflictByPhrase(
                    context = appContext,
                    phrase = transcript,
                    excludeId = editCommandId,
                )
                if (conflict != null) {
                    pendingEditExistingActions = emptyList()
                    val promptMsg = appContext.getString(R.string.assistant_training_overwrite_prompt)
                    _state.update {
                        it.copy(
                            stage = AssistantStage.TRAINING_CONFIRM_OVERWRITE,
                            statusText = promptMsg,
                            lastTranscript = transcript,
                            lastSttMs = sttMs,
                            errorMessage = null,
                            trainingMode = AssistantTrainingMode.EDIT_ACTIONS,
                            trainingEditCommandId = conflict.id,
                            trainingPhrase = conflict.phrase,
                            trainingSteps = emptyList(),
                        )
                    }
                    AssistantTtsEngine.speakAsync(appContext, promptMsg)
                    return@launch
                }

                if (tryFastPathAll(appContext, transcript) != null) {
                    pendingEditExistingActions = if (mode == AssistantTrainingMode.EDIT_PHRASE) {
                        existingActions
                    } else {
                        emptyList()
                    }
                    val promptMsg = appContext.getString(R.string.assistant_training_overwrite_builtin_prompt)
                    _state.update {
                        it.copy(
                            stage = AssistantStage.TRAINING_CONFIRM_OVERWRITE,
                            statusText = promptMsg,
                            lastTranscript = transcript,
                            lastSttMs = sttMs,
                            errorMessage = null,
                            trainingMode = mode,
                            trainingEditCommandId = editCommandId,
                            trainingPhrase = transcript,
                            trainingSteps = emptyList(),
                        )
                    }
                    AssistantTtsEngine.speakAsync(appContext, promptMsg)
                    return@launch
                }

                if (mode == AssistantTrainingMode.EDIT_PHRASE && editCommandId != null) {
                    val saved = AssistantLearnedCommandStore.createOrReplace(
                        context = appContext,
                        editCommandId = editCommandId,
                        phrase = transcript,
                        actions = existingActions,
                    )
                    val msg = appContext.getString(R.string.assistant_training_saved_msg, saved.phrase)
                    _state.update {
                        it.copy(
                            stage = AssistantStage.RESULT,
                            statusText = msg,
                            lastTranscript = saved.phrase,
                            lastReply = msg,
                            lastSttMs = sttMs,
                            trainingMode = null,
                            trainingEditCommandId = null,
                            trainingPhrase = "",
                            trainingSteps = emptyList(),
                        )
                    }
                    AssistantTtsEngine.speakAsync(appContext, msg)
                    scheduleOverlayHide(RESULT_AUTO_HIDE_MS)
                    return@launch
                }

                _state.update { it.copy(lastTranscript = transcript, lastSttMs = sttMs) }
                beginTrainingActionsCapture(
                    context = appContext,
                    mode = mode,
                    editCommandId = editCommandId,
                    phrase = transcript,
                )
            } catch (_: CancellationException) {
                cancelTraining()
            } catch (error: Throwable) {
                Log.e(TAG, "Training phrase capture failed", error)
                _state.update {
                    it.copy(
                        stage = AssistantStage.ERROR,
                        statusText = appContext.getString(R.string.assistant_training_error),
                        errorMessage = error.message ?: error.javaClass.simpleName,
                        trainingMode = null,
                        trainingEditCommandId = null,
                    )
                }
                scheduleOverlayHide()
            }
        }
    }

    fun confirmTrainingOverwrite(context: Context) {
        val current = _state.value
        if (current.stage != AssistantStage.TRAINING_CONFIRM_OVERWRITE) return
        val appContext = context.applicationContext
        val mode = current.trainingMode ?: AssistantTrainingMode.EDIT_ACTIONS
        val targetId = current.trainingEditCommandId
        val phrase = current.trainingPhrase.ifBlank { return cancelTraining() }
        val existingActions = pendingEditExistingActions
        pendingEditExistingActions = emptyList()

        if (mode == AssistantTrainingMode.EDIT_PHRASE && targetId != null && existingActions.isNotEmpty()) {
            val saved = AssistantLearnedCommandStore.createOrReplace(
                context = appContext,
                editCommandId = targetId,
                phrase = phrase,
                actions = existingActions,
            )
            val msg = appContext.getString(R.string.assistant_training_saved_msg, saved.phrase)
            _state.update {
                it.copy(
                    stage = AssistantStage.RESULT,
                    statusText = msg,
                    lastTranscript = saved.phrase,
                    lastReply = msg,
                    trainingMode = null,
                    trainingEditCommandId = null,
                    trainingPhrase = "",
                    trainingSteps = emptyList(),
                )
            }
            AssistantTtsEngine.speakAsync(appContext, msg)
            scheduleOverlayHide(RESULT_AUTO_HIDE_MS)
            return
        }

        beginTrainingActionsCapture(
            context = appContext,
            mode = mode,
            editCommandId = targetId,
            phrase = phrase,
        )
    }

    private fun beginTrainingActionsCapture(
        context: Context,
        mode: AssistantTrainingMode,
        editCommandId: String?,
        phrase: String,
    ) {
        AssistantTrainingRecorder.startSession()
        trainingStepsObserverJob?.cancel()
        trainingStepsObserverJob = scope.launch {
            AssistantTrainingRecorder.steps.collect { steps ->
                _state.update { current ->
                    if (current.stage == AssistantStage.TRAINING_RECORDING_ACTIONS ||
                        current.stage == AssistantStage.TRAINING_SELECT_ACTIONS
                    ) {
                        current.copy(trainingSteps = steps)
                    } else {
                        current
                    }
                }
            }
        }
        val promptMsg = context.getString(R.string.assistant_training_perform_actions)
        _state.update {
            it.copy(
                stage = AssistantStage.TRAINING_RECORDING_ACTIONS,
                statusText = promptMsg,
                lastTranscript = phrase,
                lastReply = "",
                errorMessage = null,
                phoneChoices = emptyList(),
                trainingMode = mode,
                trainingEditCommandId = editCommandId,
                trainingPhrase = phrase,
                trainingSteps = emptyList(),
            )
        }
        showOverlay(context)
        AssistantTtsEngine.speakAsync(context, promptMsg)
    }

    fun finishTrainingActionsRecording(context: Context) {
        val appContext = context.applicationContext
        if (_state.value.stage != AssistantStage.TRAINING_RECORDING_ACTIONS) return
        AssistantTrainingRecorder.pauseRecording()
        val steps = AssistantTrainingRecorder.steps.value
        if (steps.isEmpty()) {
            val msg = appContext.getString(R.string.assistant_training_no_actions)
            AssistantTrainingRecorder.stopAndClear()
            trainingStepsObserverJob?.cancel()
            trainingStepsObserverJob = null
            _state.update {
                it.copy(
                    stage = AssistantStage.ERROR,
                    statusText = msg,
                    errorMessage = null,
                    trainingMode = null,
                    trainingEditCommandId = null,
                    trainingPhrase = "",
                    trainingSteps = emptyList(),
                )
            }
            AssistantTtsEngine.speakAsync(appContext, msg)
            scheduleOverlayHide(3_000L)
            return
        }
        val selectMsg = appContext.getString(R.string.assistant_training_select_actions)
        _state.update {
            it.copy(
                stage = AssistantStage.TRAINING_SELECT_ACTIONS,
                statusText = selectMsg,
                trainingSteps = steps,
            )
        }
        AssistantTtsEngine.speakAsync(appContext, selectMsg)
    }

    fun toggleTrainingStep(stepId: String) {
        if (_state.value.stage != AssistantStage.TRAINING_SELECT_ACTIONS &&
            _state.value.stage != AssistantStage.TRAINING_RECORDING_ACTIONS
        ) {
            return
        }
        AssistantTrainingRecorder.toggleStepSelection(stepId)
    }

    fun saveTrainingSelection(context: Context) {
        val appContext = context.applicationContext
        val current = _state.value
        val selected = AssistantTrainingRecorder.selectedActions()
        if (selected.isEmpty() || current.trainingPhrase.isBlank()) {
            _state.update {
                it.copy(statusText = appContext.getString(R.string.assistant_training_pick_at_least_one))
            }
            return
        }
        val editId = when (current.trainingMode) {
            AssistantTrainingMode.EDIT_ACTIONS,
            AssistantTrainingMode.EDIT_BOTH,
            -> current.trainingEditCommandId
            else -> null
        }
        val saved = AssistantLearnedCommandStore.createOrReplace(
            context = appContext,
            editCommandId = editId,
            phrase = current.trainingPhrase,
            actions = selected,
        )
        AssistantTrainingRecorder.stopAndClear()
        trainingStepsObserverJob?.cancel()
        trainingStepsObserverJob = null
        val msg = appContext.getString(R.string.assistant_training_saved_msg, saved.phrase)
        DclLogRecorder.log("Assistant", "Training command saved: \"${saved.phrase}\" (${saved.actions.size} action(s))")
        _state.update {
            it.copy(
                stage = AssistantStage.RESULT,
                statusText = msg,
                lastTranscript = saved.phrase,
                lastReply = msg,
                lastToolName = "learned_command",
                errorMessage = null,
                trainingMode = null,
                trainingEditCommandId = null,
                trainingPhrase = "",
                trainingSteps = emptyList(),
            )
        }
        AssistantTtsEngine.speakAsync(appContext, msg)
        scheduleOverlayHide(RESULT_AUTO_HIDE_MS)
    }

    fun cancelTraining() {
        AssistantTtsEngine.stop()
        AssistantTrainingRecorder.stopAndClear()
        trainingStepsObserverJob?.cancel()
        trainingStepsObserverJob = null
        pendingEditExistingActions = emptyList()
        audioEngine.requestStopListening()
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
                previewImage = null,
                trainingMode = null,
                trainingEditCommandId = null,
                trainingPhrase = "",
                trainingSteps = emptyList(),
            )
        }
    }

    fun runLearnedCommand(context: Context, command: LearnedCommand) {
        val appContext = context.applicationContext
        autoHideJob?.cancel()
        activeJob?.cancel()
        showOverlay(appContext)
        activeJob = scope.launch {
            _state.update {
                it.copy(
                    stage = AssistantStage.EXECUTING,
                    statusText = "Выполняю…",
                    lastTranscript = command.phrase,
                    lastToolName = "learned_command",
                    lastRawJson = "[learned] ${command.phrase} (${command.actions.size})",
                    errorMessage = null,
                    phoneChoices = emptyList(),
                    previewImage = null,
                )
            }
            val result = AssistantLearnedActionExecutor.execute(appContext, command.actions)
            result.fold(
                onSuccess = { summary ->
                    DclLogRecorder.log("Assistant", "Learned command executed: \"${command.phrase}\" -> $summary")
                    _state.update {
                        it.copy(
                            stage = AssistantStage.RESULT,
                            statusText = summary,
                            lastReply = summary,
                            errorMessage = null,
                        )
                    }
                },
                onFailure = { err ->
                    val reason = err.message ?: err.javaClass.simpleName
                    DclLogRecorder.log("Assistant", "Learned command failed: \"${command.phrase}\" -> $reason")
                    _state.update {
                        it.copy(
                            stage = AssistantStage.ERROR,
                            statusText = reason,
                            lastReply = reason,
                            errorMessage = reason,
                        )
                    }
                },
            )
            val finalReply = _state.value.lastReply
            if (finalReply.isNotBlank()) {
                AssistantTtsEngine.speakAsync(appContext, finalReply)
            }
            scheduleOverlayHide(RESULT_AUTO_HIDE_MS)
        }
    }

    private fun handleTrainingTriggerIfMatched(context: Context, userText: String): Boolean {
        if (AssistantLearnedCommandMatcher.isTrainingTrigger(userText)) {
            startTrainingMode(context, mode = AssistantTrainingMode.NEW)
            return true
        }
        if (_state.value.isTraining) {
            if (AssistantLearnedCommandMatcher.isTrainingCancelTrigger(userText)) {
                cancelTraining()
                return true
            }
            if (AssistantLearnedCommandMatcher.isTrainingStopTrigger(userText)) {
                finishTrainingActionsRecording(context)
                return true
            }
        }
        return false
    }

    private suspend fun executeLearnedCommandIfMatched(
        context: Context,
        userText: String,
        latencyMs: Long,
    ): Boolean {
        val commands = AssistantLearnedCommandStore.getCommands(context)
        val matched = AssistantLearnedCommandMatcher.findBestMatch(userText, commands) ?: return false
        _state.update {
            it.copy(
                stage = AssistantStage.EXECUTING,
                statusText = "Выполняю…",
                lastToolName = "learned_command",
                lastRawJson = "[learned] ${matched.phrase} (${matched.actions.size})",
                lastLlmMs = latencyMs,
                errorMessage = null,
                phoneChoices = emptyList(),
            )
        }
        val result = AssistantLearnedActionExecutor.execute(context, matched.actions)
        result.fold(
            onSuccess = { summary ->
                DclLogRecorder.log("Assistant", "Learned command matched: \"${matched.phrase}\" -> $summary")
                rememberTurn(userText, summary)
                _state.update {
                    it.copy(
                        stage = AssistantStage.RESULT,
                        statusText = summary,
                        lastReply = summary,
                        errorMessage = null,
                    )
                }
            },
            onFailure = { err ->
                val reason = err.message ?: err.javaClass.simpleName
                DclLogRecorder.log("Assistant", "Learned command failed: \"${matched.phrase}\" -> $reason")
                _state.update {
                    it.copy(
                        stage = AssistantStage.ERROR,
                        statusText = reason,
                        lastReply = reason,
                        errorMessage = reason,
                    )
                }
            },
        )
        val finalReply = _state.value.lastReply
        if (finalReply.isNotBlank()) {
            AssistantTtsEngine.speakAsync(context, finalReply)
        }
        scheduleOverlayHide(RESULT_AUTO_HIDE_MS)
        return true
    }

    private fun hasAnyModelsLoaded(): Boolean =
        audioEngine.isLoaded ||
            llmEngine.isLoaded ||
            backgroundLlmLoadJob?.isActive == true ||
            AssistantTtsEngine.state.value.loadedModel != null

    private fun syncLoadedFlags(llmLoadingOverride: Boolean? = null) {
        val audioLoaded = audioEngine.isLoaded
        val llmLoaded = llmEngine.isLoaded
        _state.update {
            it.copy(
                audioLoaded = audioLoaded,
                llmLoaded = llmLoaded,
                modelsLoaded = audioLoaded && llmLoaded,
                llmLoading = llmLoadingOverride ?: (backgroundLlmLoadJob?.isActive == true && !llmLoaded),
            )
        }
    }

    private fun scheduleBackgroundLlmLoadForUser(context: Context) {
        val appContext = context.applicationContext
        if (AssistantConfig.isAutoUnloadEnabled(appContext)) return
        if (llmEngine.isLoaded || backgroundLlmLoadJob?.isActive == true) return
        if (!AssistantModelStore.isLlmModelPresent(appContext)) return

        val job = scope.launch {
            try {
                unloadJob?.join()
                val deepSeekAvailable = runCatching {
                    resolveDefaultDeepSeekFallbackOrNull(appContext)?.isLikelyAvailable() == true
                }.getOrDefault(false)
                val shouldStart = shouldTriggerBackgroundLlmLoad(
                    isUserInvocation = true,
                    autoUnloadEnabled = AssistantConfig.isAutoUnloadEnabled(appContext),
                    deepSeekAvailable = deepSeekAvailable,
                    llmAlreadyLoaded = llmEngine.isLoaded,
                    llmLoadInProgress = false,
                    llmModelPresent = AssistantModelStore.isLlmModelPresent(appContext),
                )
                if (!shouldStart) {
                    if (deepSeekAvailable) {
                        DclLogRecorder.log(
                            "Assistant",
                            "Background LLM load skipped: DeepSeek is available",
                        )
                    }
                    return@launch
                }

                _state.update { it.copy(llmLoading = true) }
                DclLogRecorder.log("Assistant", "Background LLM load started (DeepSeek unavailable)")
                val result = llmEngine.load(appContext)
                if (result.isSuccess) {
                    DclLogRecorder.log("Assistant", "Background LLM load completed")
                } else {
                    val msg = result.exceptionOrNull()?.message ?: "Ошибка загрузки Qwen3"
                    DclLogRecorder.log("Assistant", "Background LLM load failed: $msg")
                }
            } catch (_: CancellationException) {
                DclLogRecorder.log("Assistant", "Background LLM load canceled")
            } finally {
                if (backgroundLlmLoadJob === currentCoroutineContext()[Job]) {
                    backgroundLlmLoadJob = null
                }
                syncLoadedFlags(llmLoadingOverride = false)
            }
        }
        backgroundLlmLoadJob = job
    }

    private suspend fun maybeAutoUnloadAfterSession(appContext: Context, sessionJob: Job?) {
        if (!AssistantConfig.isAutoUnloadEnabled(appContext) || _state.value.isTraining) return
        if (!hasAnyModelsLoaded()) return
        withContext(NonCancellable) {
            AssistantTtsEngine.awaitActivePlayback()
            if (sessionJob != null && activeJob !== sessionJob) {
                return@withContext
            }
            if (!AssistantConfig.isAutoUnloadEnabled(appContext) || _state.value.isTraining) {
                return@withContext
            }
            if (!hasAnyModelsLoaded()) return@withContext
            unloadModels(updateStatus = false)
        }
    }

    fun onTrimMemory(level: Int) {
        if (!shouldUnloadAssistantOnTrimMemory(level)) return
        if (_state.value.isBusy || externalLlmBusy.get() || incomingCallJob?.isActive == true) {
            DclLogRecorder.log("Assistant", "Trim memory level=$level ignored: assistant is busy")
            return
        }
        if (!hasAnyModelsLoaded()) return
        DclLogRecorder.log("Assistant", "Trim memory level=$level: unloading models from RAM")
        unloadModels(updateStatus = false)
    }

    fun unloadModels(updateStatus: Boolean = true) {
        AssistantTtsEngine.release()
        audioEngine.requestStopListening()
        llmEngine.cancelActiveInference()
        val bgJob = backgroundLlmLoadJob
        backgroundLlmLoadJob = null
        bgJob?.cancel()
        activeJob?.cancel()
        activeJob = null
        audioEngine.release()
        history.clear()
        val previousUnload = unloadJob
        unloadJob = scope.launch {
            previousUnload?.join()
            bgJob?.join()
            llmEngine.release()
            DclLogRecorder.log("Assistant", "Models unloaded from RAM")
            _state.update {
                if (updateStatus && activeJob == null) {
                    it.copy(
                        stage = AssistantStage.IDLE,
                        statusText = "Модели выгружены из памяти",
                        audioLoaded = false,
                        llmLoaded = false,
                        llmLoading = false,
                        modelsLoaded = false,
                        yandexTtsActiveOnStartup = false,
                    )
                } else {
                    it.copy(
                        audioLoaded = false,
                        llmLoaded = false,
                        llmLoading = false,
                        modelsLoaded = false,
                        yandexTtsActiveOnStartup = false,
                    )
                }
            }
        }
    }

    private suspend fun ensureAudioLoaded(context: Context): Boolean {
        unloadJob?.join()
        if (audioEngine.isLoaded) {
            syncLoadedFlags()
            return true
        }
        _state.update {
            it.copy(
                stage = AssistantStage.LOADING_MODELS,
                statusText = context.getString(R.string.assistant_loading_base_status),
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
        syncLoadedFlags()
        return true
    }

    private suspend fun ensureLlmLoaded(context: Context): Boolean {
        unloadJob?.join()
        if (llmEngine.isLoaded) {
            syncLoadedFlags()
            return true
        }
        if (!AssistantModelStore.isLlmModelPresent(context)) {
            _state.update {
                it.copy(
                    stage = AssistantStage.ERROR,
                    statusText = context.getString(R.string.assistant_llm_not_downloaded_title),
                    errorMessage = context.getString(R.string.assistant_llm_not_downloaded_desc),
                )
            }
            scheduleOverlayHide()
            return false
        }
        val pendingBgJob = backgroundLlmLoadJob
        if (pendingBgJob != null && pendingBgJob.isActive) {
            _state.update {
                it.copy(
                    stage = AssistantStage.LOADING_MODELS,
                    statusText = context.getString(R.string.assistant_loading_llm_status),
                    llmLoading = true,
                    errorMessage = null,
                )
            }
            pendingBgJob.join()
            if (llmEngine.isLoaded) {
                syncLoadedFlags(llmLoadingOverride = false)
                return true
            }
        }
        _state.update {
            it.copy(
                stage = AssistantStage.LOADING_MODELS,
                statusText = context.getString(R.string.assistant_loading_llm_status),
                llmLoading = true,
                errorMessage = null,
            )
        }
        val llmResult = try {
            llmEngine.load(context)
        } finally {
            syncLoadedFlags(llmLoadingOverride = false)
        }
        if (llmResult.isFailure) {
            val msg = llmResult.exceptionOrNull()?.message ?: "Ошибка загрузки Qwen3"
            DclLogRecorder.log("Assistant", "LLM load failed: $msg")
            _state.update {
                it.copy(stage = AssistantStage.ERROR, statusText = "Ошибка LLM", errorMessage = msg)
            }
            scheduleOverlayHide()
            return false
        }
        syncLoadedFlags(llmLoadingOverride = false)
        return true
    }

    private suspend fun ensureModelsLoaded(context: Context): Boolean {
        if (!ensureAudioLoaded(context)) return false
        if (!ensureLlmLoaded(context)) return false
        return true
    }

    private suspend fun processTextInternal(context: Context, userText: String) {
        if (handleTrainingTriggerIfMatched(context, userText)) {
            return
        }
        val fastStart = SystemClock.elapsedRealtime()
        if (executeLearnedCommandIfMatched(context, userText, SystemClock.elapsedRealtime() - fastStart)) {
            return
        }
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
                val combinedCalls = mutableListOf<Triple<AssistantToolCall, String, Boolean>>()
                var totalLatencyMs = SystemClock.elapsedRealtime() - fastStart
                for ((clause, fastMatch) in resolvedClauses) {
                    if (fastMatch != null) {
                        combinedCalls += Triple(fastMatch.toToolCall(), "", true)
                    } else {
                        val routed = inferToolCallWithCloudFirst(context, clause) ?: return
                        totalLatencyMs += routed.latencyMs
                        combinedCalls += Triple(routed.call, routed.rawJson, false)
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

        val routed = inferToolCallWithCloudFirst(context, userText) ?: return
        executeParsedTool(
            context = context,
            userText = userText,
            parsed = routed.call,
            rawJson = routed.rawJson,
            latencyMs = routed.latencyMs,
            isFastPath = false,
            cloudTriggered = routed.viaCloud,
        )
    }

    private data class RoutedToolCall(
        val call: AssistantToolCall,
        val rawJson: String,
        val latencyMs: Long,
        val viaCloud: Boolean,
    )

    private suspend fun inferToolCallWithCloudFirst(
        context: Context,
        userText: String,
    ): RoutedToolCall? {
        val deepSeek = resolveDefaultDeepSeekFallbackOrNull(context)
        if (deepSeek != null) {
            _state.update {
                it.copy(
                    stage = AssistantStage.THINKING,
                    statusText = context.getString(R.string.assistant_thinking_online),
                    errorMessage = null,
                )
            }
            val baseSnapshot = runCatching { AssistantTools.buildVehicleStateSnapshot() }.getOrDefault("")
            val enrichedContext = runCatching {
                AssistantLocationWeatherProvider.buildCloudContext(context, userText, baseSnapshot)
            }.getOrDefault(baseSnapshot)
            when (val routeResult = deepSeek.routeToolCall(userText, enrichedContext, history.toList())) {
                is DeepSeekToolRouteResult.ToolCall -> {
                    return RoutedToolCall(
                        call = routeResult.call,
                        rawJson = "[deepseek] ${routeResult.rawJson}",
                        latencyMs = routeResult.inferenceMs,
                        viaCloud = true,
                    )
                }
                is DeepSeekToolRouteResult.Unavailable -> {
                    DclLogRecorder.log(
                        "Assistant",
                        "DeepSeek route unavailable (${routeResult.reason}), falling back to local Qwen3",
                    )
                }
            }
        }

        if (!ensureLlmLoaded(context)) return null
        _state.update {
            it.copy(
                stage = AssistantStage.THINKING,
                statusText = "Анализирую команду…",
            )
        }
        val llmResult = llmEngine.infer(userText).getOrThrow()
        val parsed = AssistantToolParser.parse(llmResult.rawJson).getOrThrow()
        return RoutedToolCall(
            call = parsed,
            rawJson = llmResult.rawJson,
            latencyMs = llmResult.inferenceMs,
            viaCloud = false,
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
                    _state.update {
                        it.copy(
                            stage = AssistantStage.THINKING,
                            statusText = "Спрашиваю DeepSeek…",
                            errorMessage = null,
                        )
                    }
                    val (cloudReply, _) = resolveCloudDelegation(
                        context = context,
                        query = query,
                        fallbackReply = execution.fallbackReply,
                        snapshot = effectiveSnapshot,
                    )
                    messages += cloudReply
                }
                is AssistantToolExecutionResult.VisionCapture -> {
                    val outcome = handleVisionCapture(
                        context = context,
                        directionId = execution.direction,
                        question = execution.question,
                    )
                    if (outcome.succeeded) {
                        executedCount++
                    } else {
                        lastError = outcome.message
                    }
                    messages += outcome.message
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
            _state.value.previewImage != null || summary.contains('\n') -> MULTILINE_RESULT_AUTO_HIDE_MS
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
        cloudTriggered: Boolean = false,
    ) {
        _state.update {
            it.copy(
                stage = AssistantStage.EXECUTING,
                statusText = "Выполняю…",
                lastToolName = parsed.tool,
                lastRawJson = if (isFastPath) "[fast-path] ${parsed.tool} ${parsed.args}" else rawJson,
                lastLlmMs = latencyMs,
                cloudFallbackTriggered = cloudTriggered,
            )
        }

        val execution = AssistantTools.execute(context, parsed)
        val sourceTag = when {
            isFastPath -> "FastPath (${latencyMs}ms)"
            cloudTriggered -> "DeepSeek route (${latencyMs}ms)"
            else -> "Tool call"
        }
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
                _state.update {
                    it.copy(
                        stage = AssistantStage.THINKING,
                        statusText = "Спрашиваю DeepSeek…",
                        errorMessage = null,
                        phoneChoices = emptyList(),
                    )
                }
                val (cloudReply, triggeredCloud) = resolveCloudDelegation(
                    context = context,
                    query = query,
                    fallbackReply = execution.fallbackReply,
                    snapshot = effectiveSnapshot,
                )
                rememberTurn(userText, cloudReply)
                _state.update {
                    it.copy(
                        stage = AssistantStage.RESULT,
                        statusText = cloudReply,
                        lastReply = cloudReply,
                        cloudFallbackTriggered = triggeredCloud,
                        errorMessage = null,
                        phoneChoices = emptyList(),
                    )
                }
            }
            is AssistantToolExecutionResult.VisionCapture -> {
                val outcome = handleVisionCapture(
                    context = context,
                    directionId = execution.direction,
                    question = execution.question,
                )
                rememberTurn(userText, outcome.message)
                _state.update {
                    it.copy(
                        stage = if (outcome.succeeded) AssistantStage.RESULT else AssistantStage.ERROR,
                        statusText = outcome.message,
                        lastReply = outcome.message,
                        previewImage = outcome.thumbnail,
                        cloudFallbackTriggered = outcome.usedCloud,
                        errorMessage = if (outcome.succeeded) null else outcome.message,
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
            _state.value.previewImage != null || _state.value.statusText.contains('\n') -> MULTILINE_RESULT_AUTO_HIDE_MS
            else -> RESULT_AUTO_HIDE_MS
        }
        scheduleOverlayHide(hideDelay)
    }

    private data class VisionCaptureOutcome(
        val succeeded: Boolean,
        val message: String,
        val thumbnail: Bitmap?,
        val usedCloud: Boolean,
    )

    private suspend fun handleVisionCapture(
        context: Context,
        directionId: String,
        question: String,
    ): VisionCaptureOutcome {
        val direction = CamdCameraDirection.fromId(directionId) ?: CamdCameraDirection.FRONT
        val directionLabel = when (direction) {
            CamdCameraDirection.FRONT -> context.getString(R.string.assistant_cam_dir_front)
            CamdCameraDirection.REAR -> context.getString(R.string.assistant_cam_dir_rear)
            CamdCameraDirection.LEFT -> context.getString(R.string.assistant_cam_dir_left)
            CamdCameraDirection.RIGHT -> context.getString(R.string.assistant_cam_dir_right)
        }
        _state.update {
            it.copy(
                stage = AssistantStage.EXECUTING,
                statusText = context.getString(R.string.assistant_cam_snap_capturing, directionLabel),
                previewImage = null,
                errorMessage = null,
                phoneChoices = emptyList(),
            )
        }
        DclLogRecorder.log(
            "Assistant",
            "Vision capture start: dir=${direction.id} question=\"${question.take(120)}\"",
        )

        val captureResult = CamdCameraRepository.captureDirectionSnapshot(context, direction)
        if (captureResult is CamdDirectionSnapshotResult.Error) {
            val message = resolveVisionSnapshotErrorMessage(context, captureResult)
            DclLogRecorder.log(
                "Assistant",
                "Vision capture failed: code=${captureResult.errorCode} detail=${captureResult.detail}",
            )
            return VisionCaptureOutcome(
                succeeded = false,
                message = message,
                thumbnail = null,
                usedCloud = false,
            )
        }

        val success = captureResult as CamdDirectionSnapshotResult.Success
        withContext(Dispatchers.IO) {
            saveSnapshotToDownloads(context, direction.id, success.jpegBytes, success.shot.timestampMs)
        }
        val thumbnail = withContext(Dispatchers.Default) {
            decodeThumbnailBitmap(success.jpegBytes)
        }
        _state.update {
            it.copy(
                stage = AssistantStage.THINKING,
                statusText = context.getString(R.string.assistant_cam_snap_analyzing),
                previewImage = thumbnail,
                errorMessage = null,
                phoneChoices = emptyList(),
            )
        }

        val effectiveQuestion = question.trim().ifBlank {
            context.getString(R.string.assistant_cam_snap_default_question)
        }
        val baseSnapshot = runCatching { AssistantTools.buildVehicleStateSnapshot() }.getOrDefault("")
        val enrichedContext = runCatching {
            AssistantLocationWeatherProvider.buildCloudContext(context, effectiveQuestion, baseSnapshot)
        }.getOrDefault(baseSnapshot)

        val deepSeek = resolveDefaultDeepSeekFallbackOrNull(context)
            ?: DeepSeekCloudFallback(context.applicationContext)
        return when (
            val visionResult = deepSeek.analyzeImage(
                jpegBytes = success.jpegBytes,
                question = effectiveQuestion,
                directionLabel = directionLabel,
                vehicleContext = enrichedContext,
            )
        ) {
            is AssistantCloudResult.Answer -> VisionCaptureOutcome(
                succeeded = true,
                message = visionResult.text,
                thumbnail = thumbnail,
                usedCloud = true,
            )
            is AssistantCloudResult.NotConfigured -> VisionCaptureOutcome(
                succeeded = false,
                message = context.getString(R.string.assistant_cam_snap_vision_error, visionResult.reason),
                thumbnail = thumbnail,
                usedCloud = false,
            )
            is AssistantCloudResult.Error -> VisionCaptureOutcome(
                succeeded = false,
                message = context.getString(R.string.assistant_cam_snap_vision_error, visionResult.message),
                thumbnail = thumbnail,
                usedCloud = true,
            )
        }
    }

    internal fun buildSnapshotPhotoFileName(directionId: String, timestampMs: Long): String {
        val safeDir = directionId.trim().lowercase(Locale.US)
            .replace(Regex("[^a-z0-9_]"), "")
            .ifEmpty { "cam" }
        val effectiveTs = if (timestampMs > 0L) timestampMs else System.currentTimeMillis()
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date(effectiveTs))
        return "dcl_${safeDir}_${stamp}.jpg"
    }

    @Suppress("DEPRECATION")
    private fun saveSnapshotToDownloads(
        context: Context,
        directionId: String,
        jpegBytes: ByteArray,
        timestampMs: Long,
    ): String? {
        val fileName = buildSnapshotPhotoFileName(directionId, timestampMs)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val savedViaMediaStore = runCatching {
                val resolver = context.contentResolver
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                    put(MediaStore.Downloads.MIME_TYPE, "image/jpeg")
                    put(
                        MediaStore.Downloads.RELATIVE_PATH,
                        "${Environment.DIRECTORY_DOWNLOADS}/$SNAP_PHOTO_DIR_NAME",
                    )
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: return@runCatching null
                val wrote = runCatching {
                    resolver.openOutputStream(uri)?.use { out ->
                        out.write(jpegBytes)
                        out.flush()
                    } ?: error("openOutputStream returned null")
                }.isSuccess
                if (!wrote) {
                    runCatching { resolver.delete(uri, null, null) }
                    return@runCatching null
                }
                val complete = ContentValues().apply {
                    put(MediaStore.Downloads.IS_PENDING, 0)
                }
                resolver.update(uri, complete, null, null)
                "${Environment.DIRECTORY_DOWNLOADS}/$SNAP_PHOTO_DIR_NAME/$fileName"
            }.onFailure { err ->
                Log.w(TAG, "MediaStore save failed for $fileName: ${err.message}")
            }.getOrNull()
            if (savedViaMediaStore != null) {
                DclLogRecorder.log("Assistant", "Snapshot saved: $savedViaMediaStore (${jpegBytes.size}B)")
                return savedViaMediaStore
            }
        }

        return runCatching {
            val downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            val targetDir = File(downloadsDir, SNAP_PHOTO_DIR_NAME)
            if (!targetDir.exists() && !targetDir.mkdirs()) {
                error("Cannot create directory ${targetDir.absolutePath}")
            }
            var targetFile = File(targetDir, fileName)
            var suffix = 1
            while (targetFile.exists()) {
                val baseName = fileName.removeSuffix(".jpg")
                targetFile = File(targetDir, "${baseName}_$suffix.jpg")
                suffix++
            }
            targetFile.writeBytes(jpegBytes)
            runCatching {
                MediaScannerConnection.scanFile(
                    context,
                    arrayOf(targetFile.absolutePath),
                    arrayOf("image/jpeg"),
                    null,
                )
            }
            DclLogRecorder.log("Assistant", "Snapshot saved: ${targetFile.absolutePath} (${jpegBytes.size}B)")
            targetFile.absolutePath
        }.onFailure { err ->
            Log.w(TAG, "Direct save failed for $fileName: ${err.message}")
            DclLogRecorder.log("Assistant", "Snapshot save failed: ${err.message ?: err.javaClass.simpleName}")
        }.getOrNull()
    }

    private fun resolveVisionSnapshotErrorMessage(
        context: Context,
        error: CamdDirectionSnapshotResult.Error,
    ): String = when (error.errorCode) {
        "not_installed" -> context.getString(R.string.assistant_cam_snap_error_not_installed)
        "busy" -> context.getString(R.string.assistant_cam_snap_error_busy)
        "frame_timeout" -> context.getString(R.string.assistant_cam_snap_error_timeout)
        "no_signal" -> context.getString(R.string.assistant_cam_snap_error_no_signal)
        "no_space" -> context.getString(R.string.assistant_cam_snap_error_no_space)
        "cancelled" -> context.getString(R.string.assistant_cam_snap_error_cancelled)
        "bad_command" -> context.getString(R.string.assistant_cam_snap_error_unsupported)
        "read_failed" -> context.getString(R.string.assistant_cam_snap_error_read_failed)
        else -> context.getString(R.string.assistant_cam_snap_error_generic, error.detail.ifBlank { error.errorCode })
    }

    private fun decodeThumbnailBitmap(
        jpegBytes: ByteArray,
        maxWidthPx: Int = 480,
        maxHeightPx: Int = 300,
    ): Bitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(jpegBytes, 0, jpegBytes.size, bounds)
        val srcW = bounds.outWidth
        val srcH = bounds.outHeight
        if (srcW <= 0 || srcH <= 0) return@runCatching null
        var sampleSize = 1
        while (srcW / sampleSize > maxWidthPx * 2 || srcH / sampleSize > maxHeightPx * 2) {
            sampleSize *= 2
        }
        val decoded = BitmapFactory.decodeByteArray(
            jpegBytes,
            0,
            jpegBytes.size,
            BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.RGB_565
            },
        ) ?: return@runCatching null
        val scale = max(decoded.width.toFloat() / maxWidthPx, decoded.height.toFloat() / maxHeightPx)
        if (scale > 1.25f) {
            val dstW = max(1, (decoded.width / scale).toInt())
            val dstH = max(1, (decoded.height / scale).toInt())
            Bitmap.createScaledBitmap(decoded, dstW, dstH, true).also {
                if (it !== decoded) decoded.recycle()
            }
        } else {
            decoded
        }
    }.getOrNull()

    private fun resolveDefaultDeepSeekFallbackOrNull(context: Context): DeepSeekCloudFallback? {
        if (cloudFallback !== UnconfiguredAssistantCloudFallback) {
            return null
        }
        return defaultDeepSeekFallback ?: synchronized(this) {
            defaultDeepSeekFallback ?: DeepSeekCloudFallback(context.applicationContext).also {
                defaultDeepSeekFallback = it
            }
        }
    }

    private fun resolveActiveCloudFallback(context: Context): AssistantCloudFallback {
        val current = cloudFallback
        if (current !== UnconfiguredAssistantCloudFallback) {
            return current
        }
        return resolveDefaultDeepSeekFallbackOrNull(context)!!
    }

    private suspend fun resolveCloudDelegation(
        context: Context,
        query: String,
        fallbackReply: String,
        snapshot: String,
    ): Pair<String, Boolean> {
        val provider = resolveActiveCloudFallback(context)
        val enrichedContext = runCatching {
            AssistantLocationWeatherProvider.buildCloudContext(context, query, snapshot)
        }.getOrDefault(snapshot)
        return when (val res = provider.ask(query, enrichedContext, history.toList())) {
            is AssistantCloudResult.Answer -> res.text to true
            is AssistantCloudResult.NotConfigured -> {
                val trimmedFallback = fallbackReply.trim()
                val lowerFallback = trimmedFallback.lowercase()
                val usableLocalReply = trimmedFallback.isNotEmpty() &&
                    !lowerFallback.contains("облак") &&
                    !lowerFallback.contains("cloud")
                (if (usableLocalReply) trimmedFallback else res.reason) to false
            }
            is AssistantCloudResult.Error -> "Ошибка облачной модели: ${res.message}" to true
        }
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
        var loadedByThisCall = false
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
                loadedByThisCall = true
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
            if (loadedByThisCall &&
                AssistantConfig.isAutoUnloadEnabled(appContext) &&
                !_state.value.isBusy
            ) {
                withContext(NonCancellable) {
                    runCatching { llmEngine.release() }
                    DclLogRecorder.log("Assistant", "External LLM auto-unloaded from RAM")
                    syncLoadedFlags()
                }
            }
            externalLlmBusy.set(false)
        }
    }

    private fun scheduleOverlayHide(delayMs: Long = RESULT_AUTO_HIDE_MS) {
        autoHideJob?.cancel()
        autoHideJob = scope.launch {
            delay(delayMs)
            var waitedForTts = false
            while (AssistantTtsEngine.isAssistantSpeechActive()) {
                waitedForTts = true
                AssistantTtsEngine.awaitActivePlayback()
            }
            if (waitedForTts) {
                delay(POST_TTS_HIDE_GRACE_MS)
                while (AssistantTtsEngine.isAssistantSpeechActive()) {
                    AssistantTtsEngine.awaitActivePlayback()
                }
            }
            if (!_state.value.isBusy && !AssistantTtsEngine.isAssistantSpeechActive()) {
                AssistantStatusOverlayWindow.hide()
                _state.update {
                    it.copy(
                        stage = AssistantStage.IDLE,
                        phoneChoices = emptyList(),
                        previewImage = null,
                    )
                }
            }
        }
    }
}
