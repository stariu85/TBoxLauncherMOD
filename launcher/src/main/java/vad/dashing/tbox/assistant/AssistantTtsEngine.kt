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
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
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
    internal const val MAX_CHUNK_CHARS = 120
    private val HAS_ALNUM_REGEX = Regex("[\\p{L}\\d]")
    private val SENTENCE_SPLIT_REGEX = Regex("""(?<=[.!?;])\s+|\n+""")
    private val CLAUSE_SPLIT_REGEX = Regex("""(?<=[,:—–])\s+""")

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val backendMutex = Mutex()

    @Volatile
    private var activeBackend: TtsBackend? = null

    @Volatile
    private var activeJob: Job? = null

    @Volatile
    private var idleUnloadJob: Job? = null

    private val _state = MutableStateFlow(AssistantTtsEngineState())
    val state: StateFlow<AssistantTtsEngineState> = _state.asStateFlow()

    fun voiceKey(model: AssistantTtsModel, voiceId: String): String = "${model.id}:$voiceId"

    fun speakAsync(
        context: Context,
        text: String,
        duckAudio: Boolean = true,
        ignoreTtsSetting: Boolean = false,
    ): Job? {
        val appContext = context.applicationContext
        if (!ignoreTtsSetting && !AssistantConfig.isTtsEnabled(appContext)) return null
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
        if (activeBackend != null) {
            scheduleIdleUnload(ownerJob = null)
        }
    }

    fun releaseIfModel(model: AssistantTtsModel) {
        if (activeBackend?.model == model) {
            release()
        }
    }

    private fun cancelIdleUnload() {
        idleUnloadJob?.cancel()
        idleUnloadJob = null
    }

    private fun scheduleIdleUnload(ownerJob: Job?) {
        cancelIdleUnload()
        val unloadJob = scope.launch {
            delay(AssistantConfig.TTS_IDLE_UNLOAD_TIMEOUT_MS)
            backendMutex.withLock {
                if ((ownerJob == null || activeJob === ownerJob) && activeBackend != null) {
                    releaseBackendLocked(reason = "idle-timeout")
                }
            }
        }
        idleUnloadJob = unloadJob
    }

    private fun releaseBackendLocked(reason: String) {
        cancelIdleUnload()
        activeBackend?.let { backend ->
            runCatching { backend.close() }
                .onFailure { Log.w(TAG, "Failed to close TTS backend ${backend.model.id}", it) }
            DclLogRecorder.log("Assistant", "TTS backend released ($reason): ${backend.model.id}")
        }
        activeBackend = null
        _state.update { it.copy(loadedModel = null) }
    }

    fun release() {
        stop()
        scope.launch {
            backendMutex.withLock {
                releaseBackendLocked(reason = "explicit")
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
        cancelIdleUnload()
        stop()
        val job = scope.launch {
            var ducked = false
            var stream: AssistantTtsPlayer.StreamSession? = null
            try {
                if (!AssistantNativeLoader.areLibrariesReady(context)) {
                    throw IllegalStateException(
                        "Нативные библиотеки ассистента не скачаны. Скачайте основные файлы выше.",
                    )
                }

                val speechText = AssistantSpeechNormalizer.normalizeForSpeech(text, lang)
                val chunks = splitIntoSpeechChunks(speechText)
                if (chunks.isEmpty()) {
                    return@launch
                }

                val playbackStart = SystemClock.elapsedRealtime()
                var firstChunkMs = -1L
                var totalSynthMs = 0L
                var totalAudioMs = 0L
                var streamSampleRate = 0

                coroutineScope {
                    val audioChannel = Channel<AssistantTtsSynthesizedAudio>(capacity = 1)
                    val producer = launch {
                        try {
                            for ((index, chunk) in chunks.withIndex()) {
                                currentCoroutineContext().ensureActive()
                                val chunkSynthStart = SystemClock.elapsedRealtime()
                                val audio = backendMutex.withLock {
                                    currentCoroutineContext().ensureActive()
                                    val backend = ensureBackendLocked(context, model, voiceKey)
                                    if (index == 0) {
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
                                    }
                                    backend.synthesize(chunk, voice, lang)
                                }
                                totalSynthMs += SystemClock.elapsedRealtime() - chunkSynthStart
                                currentCoroutineContext().ensureActive()

                                if (audio.samples.isNotEmpty() && audio.sampleRate > 0) {
                                    if (firstChunkMs < 0L) {
                                        firstChunkMs = SystemClock.elapsedRealtime() - playbackStart
                                    }
                                    totalAudioMs += (audio.samples.size.toLong() * 1000L) / audio.sampleRate.toLong()
                                    audioChannel.send(audio)
                                }
                            }
                        } finally {
                            audioChannel.close()
                        }
                    }

                    try {
                        for (audio in audioChannel) {
                            currentCoroutineContext().ensureActive()
                            if (stream == null || streamSampleRate != audio.sampleRate) {
                                stream?.drainAndClose()
                                stream = null
                                if (duckAudio && !ducked) {
                                    runCatching {
                                        AssistantAudioDucker.duck(context)
                                        ducked = true
                                    }
                                }
                                stream = AssistantTtsPlayer.openStream(audio.sampleRate)
                                streamSampleRate = audio.sampleRate
                                if (stream == null) {
                                    producer.cancel()
                                    break
                                }
                                _state.update {
                                    it.copy(
                                        isSynthesizing = false,
                                        isPlaying = true,
                                        activeVoiceKey = voiceKey,
                                    )
                                }
                            }
                            if (!stream.write(audio.samples)) {
                                producer.cancel()
                                break
                            }
                        }
                        stream?.drainAndClose()
                        stream = null
                    } finally {
                        producer.cancel()
                    }
                }

                DclLogRecorder.log(
                    "Assistant",
                    "TTS synthesized: model=${model.id} voice=${voice.id} lang=$lang " +
                        "chunks=${chunks.size} firstChunk=${firstChunkMs}ms synth=${totalSynthMs}ms " +
                        "audio=${totalAudioMs}ms sr=$streamSampleRate",
                )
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
                stream?.close()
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
                val selfJob = currentCoroutineContext()[Job]
                if (selfJob != null && activeJob === selfJob) {
                    if (AssistantConfig.isAutoUnloadEnabled(context)) {
                        withContext(NonCancellable) {
                            backendMutex.withLock {
                                if (activeJob === selfJob && AssistantConfig.isAutoUnloadEnabled(context)) {
                                    releaseBackendLocked(reason = "auto-unload")
                                }
                            }
                        }
                    } else if (activeBackend != null) {
                        scheduleIdleUnload(selfJob)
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

    internal fun splitIntoSpeechChunks(
        text: String,
        maxChunkChars: Int = MAX_CHUNK_CHARS,
    ): List<String> {
        val normalized = text.trim()
        if (normalized.isEmpty()) return emptyList()

        val result = mutableListOf<String>()
        val rawSentences = normalized.split(SENTENCE_SPLIT_REGEX)
        for (rawSentence in rawSentences) {
            val sentence = rawSentence.trim()
            if (sentence.isEmpty() || !HAS_ALNUM_REGEX.containsMatchIn(sentence)) continue
            if (sentence.length <= maxChunkChars) {
                result.add(sentence)
            } else {
                splitLongSegment(sentence, maxChunkChars, result)
            }
        }
        return result
    }

    private fun splitLongSegment(
        segment: String,
        maxChunkChars: Int,
        out: MutableList<String>,
    ) {
        val parts = segment.split(CLAUSE_SPLIT_REGEX).mapNotNull { it.trim().takeIf(String::isNotEmpty) }
        if (parts.size <= 1) {
            splitByWords(segment, maxChunkChars, out)
            return
        }
        val current = StringBuilder()
        for (part in parts) {
            if (!HAS_ALNUM_REGEX.containsMatchIn(part)) continue
            val candidateLen = if (current.isEmpty()) part.length else current.length + 1 + part.length
            when {
                candidateLen <= maxChunkChars -> {
                    if (current.isNotEmpty()) current.append(' ')
                    current.append(part)
                }
                part.length > maxChunkChars -> {
                    if (current.isNotEmpty()) {
                        out.add(current.toString())
                        current.setLength(0)
                    }
                    splitByWords(part, maxChunkChars, out)
                }
                else -> {
                    out.add(current.toString())
                    current.setLength(0)
                    current.append(part)
                }
            }
        }
        if (current.isNotEmpty()) {
            out.add(current.toString())
        }
    }

    private fun splitByWords(
        segment: String,
        maxChunkChars: Int,
        out: MutableList<String>,
    ) {
        val words = segment.split(Regex("\\s+")).filter { it.isNotEmpty() }
        val current = StringBuilder()
        for (word in words) {
            val candidateLen = if (current.isEmpty()) word.length else current.length + 1 + word.length
            if (current.isNotEmpty() && candidateLen > maxChunkChars) {
                out.add(current.toString())
                current.setLength(0)
            }
            if (current.isNotEmpty()) current.append(' ')
            current.append(word)
        }
        if (current.isNotEmpty() && HAS_ALNUM_REGEX.containsMatchIn(current)) {
            out.add(current.toString())
        }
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
            speed = SUPERTONIC_SPEED,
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
        const val SUPERTONIC_SPEED = 0.92f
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
