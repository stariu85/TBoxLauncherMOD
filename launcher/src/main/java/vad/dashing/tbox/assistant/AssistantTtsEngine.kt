package vad.dashing.tbox.assistant

import android.content.Context
import android.os.Debug
import android.os.SystemClock
import android.util.Log
import com.k2fsa.sherpa.onnx.GenerationConfig
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsSupertonicModelConfig
import java.io.Closeable
import java.io.File
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import vad.dashing.tbox.DclLogRecorder

internal class AssistantTtsSynthesizedAudio(
    val samples: FloatArray,
    val sampleRate: Int,
)

internal data class AssistantTtsEngineState(
    val loadedModel: AssistantTtsModel? = null,
    val isLoading: Boolean = false,
    val isSynthesizing: Boolean = false,
    val isPlaying: Boolean = false,
    val activeVoiceKey: String? = null,
    val errorMessage: String? = null,
) {
    val isBusy: Boolean
        get() = isLoading || isSynthesizing || isPlaying

    fun isVoiceActive(model: AssistantTtsModel, voiceId: String): Boolean =
        activeVoiceKey == AssistantTtsEngine.voiceKey(model, voiceId)
}

private interface TtsBackend : Closeable {
    val model: AssistantTtsModel
    fun synthesize(text: String, voice: AssistantTtsVoice, lang: String): AssistantTtsSynthesizedAudio
}

/**
 * Coordinates offline TTS synthesis and playback for [AssistantTtsModel.SUPERTONIC_3] via
 * `sherpa-onnx` (`OfflineTtsSupertonicModelConfig`).
 *
 * Only one backend is kept in RAM at a time; switching models automatically releases the previous one.
 */
internal object AssistantTtsEngine {
    private const val TAG = "AssistantTtsEngine"
    private const val MAX_SPEAK_CHARS = 400

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val backendMutex = Mutex()

    @Volatile
    private var activeBackend: TtsBackend? = null

    @Volatile
    private var activeJob: Job? = null

    private val _state = MutableStateFlow(AssistantTtsEngineState())
    val state: StateFlow<AssistantTtsEngineState> = _state.asStateFlow()

    fun voiceKey(model: AssistantTtsModel, voiceId: String): String = "${model.id}:$voiceId"

    fun speakAsync(
        context: Context,
        text: String,
        duckAudio: Boolean = true,
    ): Job? {
        val appContext = context.applicationContext
        if (!AssistantConfig.isTtsEnabled(appContext)) return null
        val cleaned = sanitizeSpeechText(text)
        if (cleaned.isEmpty()) return null

        val model = AssistantConfig.getSelectedTtsModel(appContext)
        val voice = model.findVoice(AssistantConfig.getSelectedTtsVoiceId(appContext, model))
        if (!AssistantTtsStore.isModelInstalled(appContext, model)) {
            DclLogRecorder.log("Assistant", "TTS skipped: ${model.id} is not downloaded")
            return null
        }
        val lang = AssistantSpeechNormalizer.detectLanguage(
            cleaned,
            defaultLang = if (voice.primaryLang == "en") "en" else "ru",
        )
        return launchPlayback(
            context = appContext,
            model = model,
            voice = voice,
            text = cleaned,
            lang = lang,
            voiceKey = null,
            duckAudio = duckAudio,
        )
    }

    fun previewVoice(
        context: Context,
        model: AssistantTtsModel,
        voice: AssistantTtsVoice,
    ) {
        val appContext = context.applicationContext
        val key = voiceKey(model, voice.id)
        if (_state.value.activeVoiceKey == key && _state.value.isBusy) {
            stop()
            return
        }
        if (!AssistantTtsStore.isModelInstalled(appContext, model)) {
            _state.update {
                it.copy(errorMessage = "Модель ${model.titleRu} не скачана")
            }
            return
        }
        val isRussianLocale = Locale.getDefault().language.equals("ru", ignoreCase = true)
        val phrase = model.previewPhrase(voice, isRussianLocale)
        val lang = AssistantSpeechNormalizer.detectLanguage(
            phrase,
            defaultLang = if (voice.primaryLang == "en") "en" else "ru",
        )
        launchPlayback(
            context = appContext,
            model = model,
            voice = voice,
            text = phrase,
            lang = lang,
            voiceKey = key,
            duckAudio = false,
        )
    }

    fun stop() {
        AssistantTtsPlayer.stop()
        activeJob?.cancel()
        activeJob = null
        _state.update {
            it.copy(
                isLoading = false,
                isSynthesizing = false,
                isPlaying = false,
                activeVoiceKey = null,
            )
        }
    }

    fun releaseIfModel(model: AssistantTtsModel) {
        if (activeBackend?.model == model) {
            release()
        }
    }

    fun release() {
        stop()
        scope.launch {
            backendMutex.withLock {
                activeBackend?.let { backend ->
                    runCatching { backend.close() }
                        .onFailure { Log.w(TAG, "Failed to close TTS backend ${backend.model.id}", it) }
                    DclLogRecorder.log("Assistant", "TTS backend released: ${backend.model.id}")
                }
                activeBackend = null
                _state.update { it.copy(loadedModel = null) }
            }
        }
    }

    suspend fun awaitActivePlayback() {
        activeJob?.join()
    }

    private fun launchPlayback(
        context: Context,
        model: AssistantTtsModel,
        voice: AssistantTtsVoice,
        text: String,
        lang: String,
        voiceKey: String?,
        duckAudio: Boolean,
    ): Job {
        stop()
        val job = scope.launch {
            var ducked = false
            try {
                if (!AssistantNativeLoader.areLibrariesReady(context)) {
                    throw IllegalStateException(
                        "Нативные библиотеки ассистента не скачаны. Скачайте основные файлы выше.",
                    )
                }

                val synthStart = SystemClock.elapsedRealtime()
                val audio = backendMutex.withLock {
                    currentCoroutineContext().ensureActive()
                    val backend = ensureBackendLocked(context, model, voiceKey)
                    _state.update {
                        it.copy(
                            loadedModel = model,
                            isLoading = false,
                            isSynthesizing = true,
                            isPlaying = false,
                            activeVoiceKey = voiceKey,
                            errorMessage = null,
                        )
                    }
                    val speechText = AssistantSpeechNormalizer.normalizeForSpeech(text, lang)
                    if (speechText.isEmpty()) {
                        AssistantTtsSynthesizedAudio(FloatArray(0), 0)
                    } else {
                        backend.synthesize(speechText, voice, lang)
                    }
                }
                val synthMs = SystemClock.elapsedRealtime() - synthStart
                currentCoroutineContext().ensureActive()

                val durationMs = if (audio.sampleRate > 0) {
                    (audio.samples.size.toLong() * 1000L) / audio.sampleRate.toLong()
                } else {
                    0L
                }
                DclLogRecorder.log(
                    "Assistant",
                    "TTS synthesized: model=${model.id} voice=${voice.id} lang=$lang " +
                        "synth=${synthMs}ms audio=${durationMs}ms sr=${audio.sampleRate}",
                )

                if (audio.samples.isEmpty() || audio.sampleRate <= 0) {
                    return@launch
                }
                if (duckAudio) {
                    runCatching {
                        AssistantAudioDucker.duck(context)
                        ducked = true
                    }
                }
                _state.update {
                    it.copy(
                        isSynthesizing = false,
                        isPlaying = true,
                        activeVoiceKey = voiceKey,
                    )
                }
                AssistantTtsPlayer.playBlocking(audio.samples, audio.sampleRate)
            } catch (_: CancellationException) {
                Log.i(TAG, "TTS playback canceled")
            } catch (error: Throwable) {
                Log.e(TAG, "TTS failed (${model.id}/${voice.id})", error)
                DclLogRecorder.log(
                    "Assistant",
                    "TTS error (${model.id}/${voice.id}): ${error.message ?: error.javaClass.simpleName}",
                )
                _state.update {
                    it.copy(
                        errorMessage = error.message ?: error.javaClass.simpleName,
                    )
                }
            } finally {
                if (ducked) {
                    runCatching { AssistantAudioDucker.restore(context) }
                }
                _state.update {
                    if (it.activeVoiceKey == voiceKey) {
                        it.copy(
                            isLoading = false,
                            isSynthesizing = false,
                            isPlaying = false,
                            activeVoiceKey = null,
                        )
                    } else {
                        it
                    }
                }
            }
        }
        activeJob = job
        return job
    }

    private fun ensureBackendLocked(
        context: Context,
        model: AssistantTtsModel,
        voiceKey: String?,
    ): TtsBackend {
        val current = activeBackend
        if (current != null && current.model == model) {
            return current
        }
        if (current != null) {
            runCatching { current.close() }
                .onFailure { Log.w(TAG, "Failed to close previous TTS backend ${current.model.id}", it) }
            activeBackend = null
        }

        _state.update {
            it.copy(
                isLoading = true,
                isSynthesizing = false,
                isPlaying = false,
                activeVoiceKey = voiceKey,
                errorMessage = null,
            )
        }
        val loadStart = SystemClock.elapsedRealtime()
        val modelDir = AssistantConfig.ttsModelDir(context, model)
        Log.i(TAG, "TTS backend loading: model=${model.id} nativeHeap=${Debug.getNativeHeapAllocatedSize() / 1_048_576}MB")
        DclLogRecorder.log(
            "Assistant",
            "TTS backend loading: model=${model.id} nativeHeap=${Debug.getNativeHeapAllocatedSize() / 1_048_576}MB",
        )
        val created = when (model) {
            AssistantTtsModel.SUPERTONIC_3 -> SupertonicTtsBackend.create(context, modelDir)
        }
        activeBackend = created
        val loadMs = SystemClock.elapsedRealtime() - loadStart
        Log.i(TAG, "TTS backend loaded: model=${model.id} (${loadMs}ms) nativeHeap=${Debug.getNativeHeapAllocatedSize() / 1_048_576}MB")
        DclLogRecorder.log(
            "Assistant",
            "TTS backend loaded: model=${model.id} (${loadMs}ms) nativeHeap=${Debug.getNativeHeapAllocatedSize() / 1_048_576}MB",
        )
        return created
    }

    private fun sanitizeSpeechText(raw: String): String {
        val trimmed = raw
            .replace('\r', '\n')
            .replace(Regex("[ \\t]+"), " ")
            .replace(Regex("\\n+"), "\n")
            .trim()
        if (trimmed.length <= MAX_SPEAK_CHARS) return trimmed
        val cut = trimmed.lastIndexOfAny(charArrayOf('\n', '.', '!', '?', ';'), startIndex = MAX_SPEAK_CHARS)
        return if (cut >= 80) trimmed.substring(0, cut + 1).trim() else trimmed.substring(0, MAX_SPEAK_CHARS).trim()
    }
}

private class SupertonicTtsBackend(
    private val tts: OfflineTts,
) : TtsBackend {
    override val model: AssistantTtsModel = AssistantTtsModel.SUPERTONIC_3

    override fun synthesize(
        text: String,
        voice: AssistantTtsVoice,
        lang: String,
    ): AssistantTtsSynthesizedAudio {
        val genConfig = GenerationConfig(
            sid = voice.sid,
            speed = 1.0f,
            numSteps = 5,
            extra = mapOf("lang" to if (lang == "ru") "ru" else "en"),
        )
        val audio = tts.generateWithConfig(text, genConfig)
        return AssistantTtsSynthesizedAudio(
            samples = audio.samples,
            sampleRate = audio.sampleRate,
        )
    }

    override fun close() {
        tts.release()
    }

    companion object {
        fun create(context: Context, modelDir: File): SupertonicTtsBackend {
            AssistantNativeLoader.ensureSherpaLoaded(context).getOrThrow()
            val supertonic = OfflineTtsSupertonicModelConfig(
                durationPredictor = File(modelDir, "duration_predictor.onnx").absolutePath,
                textEncoder = File(modelDir, "text_encoder.onnx").absolutePath,
                vectorEstimator = File(modelDir, "vector_estimator.int8.onnx").absolutePath,
                vocoder = File(modelDir, "vocoder.int8.onnx").absolutePath,
                ttsJson = File(modelDir, "tts.json").absolutePath,
                unicodeIndexer = File(modelDir, "unicode_indexer.bin").absolutePath,
                voiceStyle = File(modelDir, "voice.bin").absolutePath,
            )
            val modelConfig = OfflineTtsModelConfig(
                supertonic = supertonic,
                numThreads = AssistantConfig.TTS_THREADS,
                debug = false,
                provider = "cpu",
            )
            val tts = OfflineTts(
                assetManager = null,
                config = OfflineTtsConfig(
                    model = modelConfig,
                    maxNumSentences = 1,
                    silenceScale = 0.2f,
                ),
            )
            return SupertonicTtsBackend(tts)
        }
    }
}
