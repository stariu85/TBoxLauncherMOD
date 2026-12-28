package vad.dashing.tbox.assistant

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.os.SystemClock
import android.util.Log
import com.k2fsa.sherpa.onnx.GenerationConfig
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsSupertonicModelConfig
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.nio.FloatBuffer
import java.nio.LongBuffer
import java.util.Locale
import java.util.Random
import kotlin.math.ceil
import kotlin.math.roundToInt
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
 * Coordinates offline TTS synthesis and playback for both selectable models:
 * - [AssistantTtsModel.SUPERTONIC_3] via `sherpa-onnx` (`OfflineTtsSupertonicModelConfig`)
 * - [AssistantTtsModel.TERATTS_V2] via `onnxruntime-android` (sharing `libonnxruntime.so`)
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
        val lang = TeraTtsTextProcessor.detectLanguage(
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
        val lang = TeraTtsTextProcessor.detectLanguage(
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
        val created = when (model) {
            AssistantTtsModel.SUPERTONIC_3 -> SupertonicTtsBackend.create(context, modelDir)
            AssistantTtsModel.TERATTS_V2 -> TeraTtsV2Backend.create(context, modelDir)
        }
        activeBackend = created
        val loadMs = SystemClock.elapsedRealtime() - loadStart
        DclLogRecorder.log("Assistant", "TTS backend loaded: model=${model.id} (${loadMs}ms)")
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

private class TeraTtsV2Backend(
    private val env: OrtEnvironment,
    private val modelDir: File,
    private val textEncoder: OrtSession,
    private val durationPredictor: OrtSession,
    private val sampler: OrtSession,
    private val vocoder: OrtSession,
    private val indexer: IntArray,
    private val accentizer: TeraTtsTextProcessor.RuAccentStreamingDictionary,
) : TtsBackend {
    override val model: AssistantTtsModel = AssistantTtsModel.TERATTS_V2

    private data class VoiceStyle(
        val styleDp: FloatArray,
        val styleDpShape: LongArray,
        val styleTtl: FloatArray,
        val styleTtlShape: LongArray,
    )

    private val styleCache = HashMap<String, VoiceStyle>()
    private val samplerAcceptsGuidance: Boolean = sampler.inputNames.contains("guidance")

    override fun synthesize(
        text: String,
        voice: AssistantTtsVoice,
        lang: String,
    ): AssistantTtsSynthesizedAudio {
        val style = loadVoiceStyle(voice.id)
        val modelText = TeraTtsTextProcessor.prepareTextForModel(
            rawText = text,
            lang = lang,
            indexer = indexer,
            accentizer = if (lang == "ru") accentizer else null,
        )
        if (modelText.isBlank()) {
            return AssistantTtsSynthesizedAudio(FloatArray(0), SAMPLE_RATE)
        }

        val durationText = modelText.replace("+", "")
        val textIds = TeraTtsTextProcessor.encodeTokenIds(modelText, indexer)
        val durationIds = TeraTtsTextProcessor.encodeTokenIds(durationText, indexer)
        if (textIds.isEmpty() || durationIds.isEmpty()) {
            return AssistantTtsSynthesizedAudio(FloatArray(0), SAMPLE_RATE)
        }

        val textMask = FloatArray(textIds.size) { 1f }
        val durationMask = FloatArray(durationIds.size) { 1f }
        val durationScale = if (voice.primaryLang == "en" && lang == "ru") CROSS_LANG_DURATION_SCALE else 1.0f

        OnnxTensor.createTensor(env, LongBuffer.wrap(textIds), longArrayOf(1, textIds.size.toLong())).use { textIdsTensor ->
            OnnxTensor.createTensor(env, FloatBuffer.wrap(textMask), longArrayOf(1, 1, textIds.size.toLong())).use { textMaskTensor ->
                OnnxTensor.createTensor(env, FloatBuffer.wrap(style.styleTtl), style.styleTtlShape).use { styleTtlTensor ->
                    val textEncResult = textEncoder.run(
                        mapOf(
                            "text_ids" to textIdsTensor,
                            "style_ttl" to styleTtlTensor,
                            "text_mask" to textMaskTensor,
                        ),
                    )
                    textEncResult.use { encOut ->
                        val textEmbTensor = encOut[0] as OnnxTensor

                        val rawDuration = OnnxTensor.createTensor(
                            env,
                            LongBuffer.wrap(durationIds),
                            longArrayOf(1, durationIds.size.toLong()),
                        ).use { durIdsTensor ->
                            OnnxTensor.createTensor(
                                env,
                                FloatBuffer.wrap(durationMask),
                                longArrayOf(1, 1, durationIds.size.toLong()),
                            ).use { durMaskTensor ->
                                OnnxTensor.createTensor(
                                    env,
                                    FloatBuffer.wrap(style.styleDp),
                                    style.styleDpShape,
                                ).use { styleDpTensor ->
                                    durationPredictor.run(
                                        mapOf(
                                            "text_ids" to durIdsTensor,
                                            "style_dp" to styleDpTensor,
                                            "text_mask" to durMaskTensor,
                                        ),
                                    ).use { dpOut ->
                                        extractFirstFloat(dpOut[0].value)
                                    }
                                }
                            }
                        }

                        val durationSeconds = rawDuration * durationScale / SPEED
                        if (!durationSeconds.isFinite() || durationSeconds <= 0f) {
                            throw IOException("TeraTTSv2 вернула некорректную длительность: $durationSeconds")
                        }
                        val latentLength = maxOf(
                            1,
                            ceil(durationSeconds.toDouble() * SAMPLE_RATE.toDouble() / SAMPLES_PER_COMPRESSED_FRAME.toDouble()).toInt(),
                        )
                        val initialLatent = sampleStandardNormal(LATENT_CHANNELS * latentLength, SEED)
                        val latentMask = FloatArray(latentLength) { 1f }

                        OnnxTensor.createTensor(
                            env,
                            FloatBuffer.wrap(initialLatent),
                            longArrayOf(1, LATENT_CHANNELS.toLong(), latentLength.toLong()),
                        ).use { initLatentTensor ->
                            OnnxTensor.createTensor(
                                env,
                                FloatBuffer.wrap(latentMask),
                                longArrayOf(1, 1, latentLength.toLong()),
                            ).use { latentMaskTensor ->
                                val guidanceTensor = if (samplerAcceptsGuidance) {
                                    OnnxTensor.createTensor(env, FloatBuffer.wrap(floatArrayOf(GUIDANCE)), longArrayOf(1))
                                } else {
                                    null
                                }
                                try {
                                    val samplerInputs = LinkedHashMap<String, OnnxTensor>(6)
                                    samplerInputs["initial_latent"] = initLatentTensor
                                    samplerInputs["text_emb"] = textEmbTensor
                                    samplerInputs["style_ttl"] = styleTtlTensor
                                    samplerInputs["latent_mask"] = latentMaskTensor
                                    samplerInputs["text_mask"] = textMaskTensor
                                    if (guidanceTensor != null) {
                                        samplerInputs["guidance"] = guidanceTensor
                                    }
                                    sampler.run(samplerInputs).use { sampOut ->
                                        val latentTensor = sampOut[0] as OnnxTensor
                                        vocoder.run(mapOf("latent" to latentTensor)).use { vocOut ->
                                            val rawSamples = flattenFloats(vocOut[0].value)
                                            val maxSamples = (durationSeconds * SAMPLE_RATE).roundToInt()
                                                .coerceIn(1, rawSamples.size)
                                            val trimmed = if (rawSamples.size > maxSamples) {
                                                rawSamples.copyOf(maxSamples)
                                            } else {
                                                rawSamples
                                            }
                                            return AssistantTtsSynthesizedAudio(trimmed, SAMPLE_RATE)
                                        }
                                    }
                                } finally {
                                    guidanceTensor?.close()
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun loadVoiceStyle(voiceId: String): VoiceStyle {
        styleCache[voiceId]?.let { return it }
        val voiceDir = File(File(modelDir, "styles"), voiceId)
        val dpFile = File(voiceDir, "style_dp.npy")
        val ttlFile = File(voiceDir, "style_ttl.npy")
        if (!dpFile.isFile || !ttlFile.isFile) {
            throw IOException("Не найдены файлы стиля для голоса $voiceId")
        }
        val dp = TeraTtsTextProcessor.loadNpyFloat32(dpFile)
        val ttl = TeraTtsTextProcessor.loadNpyFloat32(ttlFile)
        val loaded = VoiceStyle(
            styleDp = dp.data,
            styleDpShape = dp.shape,
            styleTtl = ttl.data,
            styleTtlShape = ttl.shape,
        )
        styleCache[voiceId] = loaded
        return loaded
    }

    private fun sampleStandardNormal(size: Int, seed: Long): FloatArray {
        val rng = Random(seed)
        return FloatArray(size) { rng.nextGaussian().toFloat() }
    }

    private fun extractFirstFloat(value: Any?): Float = when (value) {
        is FloatArray -> value.firstOrNull() ?: 0f
        is Array<*> -> extractFirstFloat(value.firstOrNull())
        is Number -> value.toFloat()
        else -> throw IOException("Неожиданный тип выхода duration_predictor: ${value?.javaClass?.name}")
    }

    private fun flattenFloats(value: Any?): FloatArray {
        val out = ArrayList<Float>()
        fun collect(node: Any?) {
            when (node) {
                is FloatArray -> for (v in node) out.add(v)
                is Array<*> -> for (item in node) collect(item)
                is Float -> out.add(node)
                null -> Unit
                else -> throw IOException("Неожиданный тип выхода vocoder: ${node.javaClass.name}")
            }
        }
        collect(value)
        return out.toFloatArray()
    }

    override fun close() {
        runCatching { vocoder.close() }
        runCatching { sampler.close() }
        runCatching { durationPredictor.close() }
        runCatching { textEncoder.close() }
        styleCache.clear()
    }

    companion object {
        private const val SAMPLE_RATE = 44_100
        private const val SAMPLES_PER_COMPRESSED_FRAME = 3_072
        private const val LATENT_CHANNELS = 144
        private const val SPEED = 1.05f
        private const val GUIDANCE = 3.0f
        private const val SEED = 1234L
        private const val CROSS_LANG_DURATION_SCALE = 0.8f

        fun create(context: Context, modelDir: File): TeraTtsV2Backend {
            AssistantNativeLoader.ensureOrtLoaded(context).getOrThrow()
            val env = OrtEnvironment.getEnvironment()
            val modelsDir = File(modelDir, "models")
            val indexerJson = File(modelDir, "unicode_indexer.json").readText(Charsets.UTF_8)
            val indexer = TeraTtsTextProcessor.parseUnicodeIndexerJson(indexerJson)
            val dictDir = File(modelDir, "ruaccent/dictionary")
            val accentizer = TeraTtsTextProcessor.RuAccentStreamingDictionary(
                accentsGz = File(dictDir, "accents.json.gz"),
                yoWordsGz = File(dictDir, "yo_words.json.gz"),
            )

            var textEncoder: OrtSession? = null
            var durationPredictor: OrtSession? = null
            var sampler: OrtSession? = null
            var vocoder: OrtSession? = null
            try {
                OrtSession.SessionOptions().use { opts ->
                    opts.setIntraOpNumThreads(AssistantConfig.TTS_THREADS)
                    opts.setExecutionMode(OrtSession.SessionOptions.ExecutionMode.SEQUENTIAL)
                    textEncoder = env.createSession(File(modelsDir, "text_encoder.onnx").absolutePath, opts)
                    durationPredictor = env.createSession(File(modelsDir, "duration_predictor.onnx").absolutePath, opts)
                    sampler = env.createSession(File(modelsDir, "sampler_distilled_cfg3_8step.onnx").absolutePath, opts)
                    vocoder = env.createSession(File(modelsDir, "vocoder.onnx").absolutePath, opts)
                }
                return TeraTtsV2Backend(
                    env = env,
                    modelDir = modelDir,
                    textEncoder = checkNotNull(textEncoder),
                    durationPredictor = checkNotNull(durationPredictor),
                    sampler = checkNotNull(sampler),
                    vocoder = checkNotNull(vocoder),
                    indexer = indexer,
                    accentizer = accentizer,
                )
            } catch (error: Throwable) {
                runCatching { vocoder?.close() }
                runCatching { sampler?.close() }
                runCatching { durationPredictor?.close() }
                runCatching { textEncoder?.close() }
                throw error
            }
        }
    }
}
