package vad.dashing.tbox.assistant

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AudioEffect
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import android.os.Debug
import android.os.SystemClock
import android.util.Log
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineNemoEncDecCtcModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import vad.dashing.tbox.DclLogRecorder

internal data class AssistantSpeechCapture(
    val samples: FloatArray,
    val captureDurationMs: Long,
    val timedOut: Boolean,
    val preRollMs: Int = 0,
    val postCueMs: Long = 0L,
    val minRms: Float = 0f,
    val avgRms: Float = 0f,
    val maxRms: Float = 0f,
    val zeroChunks: Int = 0,
    val totalChunks: Int = 0,
    val speechDetected: Boolean = false,
    val readErrors: Int = 0,
    val audioSource: String = "",
    val recordingState: Int = 0,
    val vadThreshold: Float = 0f,
    val nsEnabled: Boolean = false,
    val aecEnabled: Boolean = false,
    val agcEnabled: Boolean = false,
)

/**
 * 2nd-order Butterworth high-pass filter (Direct Form II Transposed) used only on the VAD feed
 * to attenuate low-frequency road/engine rumble while keeping raw audio intact for STT.
 */
internal class VadHighPassFilter(
    sampleRate: Int,
    cutoffHz: Double,
) {
    private val b0: Double
    private val b1: Double
    private val b2: Double
    private val a1: Double
    private val a2: Double
    private var z1: Double = 0.0
    private var z2: Double = 0.0

    init {
        val omega = 2.0 * Math.PI * cutoffHz / sampleRate.toDouble()
        val cosOmega = cos(omega)
        val sinOmega = sin(omega)
        val q = 1.0 / sqrt(2.0)
        val alpha = sinOmega / (2.0 * q)
        val a0 = 1.0 + alpha
        b0 = ((1.0 + cosOmega) / 2.0) / a0
        b1 = (-(1.0 + cosOmega)) / a0
        b2 = ((1.0 + cosOmega) / 2.0) / a0
        a1 = (-2.0 * cosOmega) / a0
        a2 = (1.0 - alpha) / a0
    }

    fun process(sample: Float): Float {
        val x = sample.toDouble()
        val y = b0 * x + z1
        z1 = b1 * x - a1 * y + z2
        z2 = b2 * x - a2 * y
        return y.toFloat().coerceIn(-1.0f, 1.0f)
    }

    fun reset() {
        z1 = 0.0
        z2 = 0.0
    }
}

private data class OpenedAudioRecord(
    val recorder: AudioRecord,
    val sourceLabel: String,
    val recordingState: Int,
    val attempt: Int,
)

private data class AttachedAudioEffects(
    val ns: NoiseSuppressor?,
    val aec: AcousticEchoCanceler?,
    val agc: AutomaticGainControl?,
    val nsEnabled: Boolean,
    val aecEnabled: Boolean,
    val agcEnabled: Boolean,
) {
    fun release() {
        runCatching { ns?.release() }
        runCatching { aec?.release() }
        runCatching { agc?.release() }
    }
}

internal class AssistantAudioEngine {
    companion object {
        private const val TAG = "AssistantAudioEngine"
        private const val MAX_LISTEN_DURATION_MS = 12_000L
        private const val NO_SPEECH_TIMEOUT_MS = 7_000L
        private const val VAD_MIN_SPEECH_S = 0.15f
        private const val VAD_MAX_SPEECH_S = 12.0f
        internal const val VAD_HPF_CUTOFF_HZ = 300.0
        private const val MIN_UTTERANCE_SAMPLES = AssistantConfig.SAMPLE_RATE / 4 // 0.25s
        internal const val SHORT_REPLY_MIN_UTTERANCE_SAMPLES = AssistantConfig.SAMPLE_RATE / 8 // 0.125s
        private const val EXTRA_PRE_ROLL_MS = 300
        private const val EXTRA_PRE_ROLL_SAMPLES = AssistantConfig.SAMPLE_RATE * EXTRA_PRE_ROLL_MS / 1000
        private const val RAW_FALLBACK_MAX_SECONDS = 13
        private const val OPEN_RECORDER_MAX_ATTEMPTS = 3
        private const val OPEN_RECORDER_RETRY_DELAY_MS = 80L

        private val AUDIO_SOURCE_CANDIDATES: List<Pair<Int, String>> = listOf(
            MediaRecorder.AudioSource.VOICE_RECOGNITION to "VOICE_RECOGNITION",
            MediaRecorder.AudioSource.VOICE_COMMUNICATION to "VOICE_COMMUNICATION",
            MediaRecorder.AudioSource.MIC to "MIC",
            MediaRecorder.AudioSource.DEFAULT to "DEFAULT",
        )

        /**
         * Prepends up to [extraLeadSamples] from [postCuePcm] immediately preceding [segmentStart]
         * so soft initial consonants/syllables clipped by the VAD trigger are preserved.
         * Returns the updated audio array and the exact number of prepended samples.
         */
        internal fun prependPreRollSamples(
            mergedSamples: FloatArray,
            segmentStart: Long,
            postCuePcm: ByteArray,
            extraLeadSamples: Int = EXTRA_PRE_ROLL_SAMPLES,
        ): Pair<FloatArray, Int> {
            if (mergedSamples.isEmpty() || extraLeadSamples <= 0 || segmentStart <= 0L) {
                return mergedSamples to 0
            }
            val totalSamples = postCuePcm.size / 2
            if (segmentStart > totalSamples.toLong()) {
                return mergedSamples to 0
            }
            val segStart = segmentStart.toInt()
            val leadStart = (segStart - extraLeadSamples).coerceAtLeast(0)
            val leadCount = segStart - leadStart
            if (leadCount <= 0) {
                return mergedSamples to 0
            }
            val result = FloatArray(leadCount + mergedSamples.size)
            for (i in 0 until leadCount) {
                val byteIdx = (leadStart + i) * 2
                val lo = postCuePcm[byteIdx].toInt() and 0xFF
                val hi = postCuePcm[byteIdx + 1].toInt()
                val sample = (hi shl 8) or lo
                result[i] = sample.toShort() / 32768.0f
            }
            mergedSamples.copyInto(result, destinationOffset = leadCount)
            return result to leadCount
        }

        /**
         * Replaces a VAD-filtered segment with the matching slice from unfiltered [postCuePcm]
         * so the recognizer keeps the full low-frequency voice spectrum.
         */
        internal fun extractRawSegmentOrFallback(
            vadSegmentSamples: FloatArray,
            segmentStart: Long,
            postCuePcm: ByteArray,
        ): FloatArray {
            if (vadSegmentSamples.isEmpty() || segmentStart < 0L) {
                return vadSegmentSamples
            }
            val totalSamples = postCuePcm.size / 2
            val endSample = segmentStart + vadSegmentSamples.size.toLong()
            if (endSample > totalSamples.toLong()) {
                return vadSegmentSamples
            }
            val start = segmentStart.toInt()
            val result = FloatArray(vadSegmentSamples.size)
            for (i in vadSegmentSamples.indices) {
                val byteIdx = (start + i) * 2
                val lo = postCuePcm[byteIdx].toInt() and 0xFF
                val hi = postCuePcm[byteIdx + 1].toInt()
                val sample = (hi shl 8) or lo
                result[i] = sample.toShort() / 32768.0f
            }
            return result
        }
    }

    @Volatile
    private var vad: Vad? = null

    @Volatile
    private var loadedVadMinSilenceMs: Int = -1

    @Volatile
    private var loadedVadThresholdPercent: Int = -1

    @Volatile
    private var recognizer: OfflineRecognizer? = null

    private val lock = Any()
    private val cancelCaptureRequested = AtomicBoolean(false)

    val isLoaded: Boolean
        get() = vad != null && recognizer != null

    suspend fun load(context: Context): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            synchronized(lock) {
                val targetSilenceMs = AssistantConfig.getVadMinSilenceMs(context)
                val targetThresholdPercent = AssistantConfig.getVadThresholdPercent(context)
                if (vad != null && recognizer != null) {
                    if (loadedVadMinSilenceMs != targetSilenceMs ||
                        loadedVadThresholdPercent != targetThresholdPercent
                    ) {
                        replaceVadLocked(context, targetSilenceMs, targetThresholdPercent)
                    }
                    return@runCatching
                }
                val vadFile = AssistantConfig.modelFile(context, AssistantModelKind.VAD)
                val sttFile = AssistantConfig.modelFile(context, AssistantModelKind.STT_MODEL)
                val tokensFile = AssistantConfig.modelFile(context, AssistantModelKind.STT_TOKENS)
                require(vadFile.isFile && vadFile.length() > 0L) {
                    "Не найден файл ${vadFile.name}"
                }
                require(sttFile.isFile && sttFile.length() > 0L) {
                    "Не найден файл ${sttFile.name}"
                }
                require(tokensFile.isFile && tokensFile.length() > 0L) {
                    "Не найден файл ${tokensFile.name}"
                }

                AssistantNativeLoader.ensureSherpaLoaded(context).getOrThrow()

                val heapBeforeVadMb = Debug.getNativeHeapAllocatedSize() / 1_048_576
                val createdVad = createVadLocked(
                    modelPath = vadFile.absolutePath,
                    minSilenceMs = targetSilenceMs,
                    thresholdPercent = targetThresholdPercent,
                )
                val heapAfterVadMb = Debug.getNativeHeapAllocatedSize() / 1_048_576

                val sttConfig = OfflineRecognizerConfig(
                    featConfig = FeatureConfig(
                        sampleRate = AssistantConfig.SAMPLE_RATE,
                        featureDim = AssistantConfig.STT_FEATURE_DIM,
                    ),
                    modelConfig = OfflineModelConfig(
                        nemo = OfflineNemoEncDecCtcModelConfig(
                            model = sttFile.absolutePath,
                        ),
                        tokens = tokensFile.absolutePath,
                        numThreads = AssistantConfig.STT_THREADS,
                        provider = "cpu",
                        modelType = "nemo_ctc",
                        debug = false,
                    ),
                    decodingMethod = "greedy_search",
                )
                val createdRecognizer = try {
                    OfflineRecognizer(assetManager = null, config = sttConfig)
                } catch (error: Throwable) {
                    createdVad.release()
                    throw error
                }
                val heapAfterSttMb = Debug.getNativeHeapAllocatedSize() / 1_048_576

                vad = createdVad
                loadedVadMinSilenceMs = targetSilenceMs
                loadedVadThresholdPercent = targetThresholdPercent
                recognizer = createdRecognizer
                val msg = "Silero VAD (silence=${targetSilenceMs}ms, threshold=${targetThresholdPercent / 100f}) + " +
                    "GigaAM-v4 CTC loaded (nativeHeap=$heapBeforeVadMb->$heapAfterVadMb->$heapAfterSttMb MB)"
                Log.i(TAG, msg)
                DclLogRecorder.log("Assistant", msg)
                Unit
            }
        }
    }

    private fun createVadLocked(
        modelPath: String,
        minSilenceMs: Int,
        thresholdPercent: Int,
    ): Vad {
        val vadConfig = VadModelConfig(
            sileroVadModelConfig = SileroVadModelConfig(
                model = modelPath,
                threshold = thresholdPercent / 100f,
                minSilenceDuration = minSilenceMs / 1000f,
                minSpeechDuration = VAD_MIN_SPEECH_S,
                windowSize = AssistantConfig.VAD_WINDOW_SIZE,
                maxSpeechDuration = VAD_MAX_SPEECH_S,
            ),
            sampleRate = AssistantConfig.SAMPLE_RATE,
            numThreads = 1,
            provider = "cpu",
            debug = false,
        )
        return Vad(assetManager = null, config = vadConfig)
    }

    private fun replaceVadLocked(
        context: Context,
        minSilenceMs: Int,
        thresholdPercent: Int,
    ) {
        val vadFile = AssistantConfig.modelFile(context, AssistantModelKind.VAD)
        require(vadFile.isFile && vadFile.length() > 0L) {
            "Не найден файл ${vadFile.name}"
        }
        val updatedVad = createVadLocked(vadFile.absolutePath, minSilenceMs, thresholdPercent)
        val previousVad = vad
        vad = updatedVad
        loadedVadMinSilenceMs = minSilenceMs
        loadedVadThresholdPercent = thresholdPercent
        runCatching { previousVad?.release() }
        val msg = "Silero VAD reloaded (silence=${minSilenceMs}ms, threshold=${thresholdPercent / 100f})"
        Log.i(TAG, msg)
        DclLogRecorder.log("Assistant", msg)
    }

    fun requestStopListening() {
        cancelCaptureRequested.set(true)
    }

    @SuppressLint("MissingPermission")
    suspend fun captureUtterance(
        context: Context,
        cueGuardMs: Long = 0L,
        maxListenDurationMs: Long = MAX_LISTEN_DURATION_MS,
        noSpeechTimeoutMs: Long = NO_SPEECH_TIMEOUT_MS,
        minUtteranceSamples: Int = MIN_UTTERANCE_SAMPLES,
        onRecorderReady: (() -> Unit)? = null,
    ): Result<AssistantSpeechCapture> =
        withContext(Dispatchers.IO) {
            runCatching {
                val (activeVad, activeVadThreshold) = synchronized(lock) {
                    val targetSilenceMs = AssistantConfig.getVadMinSilenceMs(context)
                    val targetThresholdPercent = AssistantConfig.getVadThresholdPercent(context)
                    if (vad != null &&
                        (loadedVadMinSilenceMs != targetSilenceMs ||
                            loadedVadThresholdPercent != targetThresholdPercent)
                    ) {
                        replaceVadLocked(context, targetSilenceMs, targetThresholdPercent)
                    }
                    val currentVad = vad ?: error("VAD не загружен")
                    currentVad to (targetThresholdPercent / 100f)
                }
                cancelCaptureRequested.set(false)
                activeVad.reset()

                val sampleRate = AssistantConfig.SAMPLE_RATE
                val windowSize = AssistantConfig.VAD_WINDOW_SIZE
                val minBufBytes = AudioRecord.getMinBufferSize(
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                )
                require(minBufBytes > 0) { "Микрофон не поддерживает 16 кГц PCM" }
                val readChunkBytes = windowSize * 2 // 512 samples * 2 bytes
                val bufferBytes = maxOf(minBufBytes * 2, readChunkBytes * 8)

                // Duck media, navigation (e.g. Yandex Navigator), and alert streams directly
                // instead of requesting AudioFocus (which pauses players on head units).
                AssistantAudioDucker.duck(context)

                val opened = try {
                    openAudioRecordWithFallback(sampleRate, bufferBytes)
                } catch (e: Throwable) {
                    AssistantAudioDucker.restore(context)
                    throw e
                }
                val recorder = opened.recorder
                val effects = attachAudioEffects(recorder.audioSessionId)
                if (opened.sourceLabel != AUDIO_SOURCE_CANDIDATES.first().second || opened.attempt > 1) {
                    DclLogRecorder.log(
                        "Assistant",
                        "AudioRecord fallback opened: source=${opened.sourceLabel} recState=${opened.recordingState} " +
                            "attempt=${opened.attempt} ns=${effects.nsEnabled} aec=${effects.aecEnabled} agc=${effects.agcEnabled}",
                    )
                }

                val shortBuf = ShortArray(windowSize)
                val vadFloatBuf = FloatArray(windowSize)
                val vadHpf = VadHighPassFilter(sampleRate = sampleRate, cutoffHz = VAD_HPF_CUTOFF_HZ)
                val segmentsOut = ArrayList<Pair<Long, FloatArray>>()
                val rawFallback = ByteArrayOutputStream()
                var firstSegmentStart = -1L
                var speechDetected = false
                var timedOut = false
                var readErrors = 0
                var minRms = Float.MAX_VALUE
                var sumRms = 0.0
                var maxRms = 0f
                var zeroChunks = 0
                var totalChunks = 0
                val startMs = SystemClock.elapsedRealtime()
                var cueEndMs = 0L
                var listenStartMs = 0L
                var postCueSamples = 0L

                try {
                    // Trigger the activation chime only after the capture stream is already live
                    // so ducking/AudioRecord startup never clips the user's first word.
                    if (cueGuardMs > 0L) {
                        cueEndMs = SystemClock.elapsedRealtime() + cueGuardMs
                    }
                    onRecorderReady?.invoke()

                    while (true) {
                        currentCoroutineContext().ensureActive()
                        if (cancelCaptureRequested.get()) {
                            break
                        }
                        val nowMs = SystemClock.elapsedRealtime()
                        if (cueEndMs > 0L && nowMs < cueEndMs) {
                            val drained = recorder.read(shortBuf, 0, windowSize)
                            if (drained <= 0) {
                                readErrors++
                            }
                            continue
                        }
                        if (listenStartMs == 0L) {
                            listenStartMs = nowMs
                            vadHpf.reset()
                        }
                        val elapsedMs = nowMs - listenStartMs
                        if (elapsedMs >= maxListenDurationMs) {
                            timedOut = true
                            break
                        }
                        if (!speechDetected && elapsedMs >= noSpeechTimeoutMs) {
                            timedOut = true
                            break
                        }

                        val read = recorder.read(shortBuf, 0, windowSize)
                        if (read <= 0) {
                            readErrors++
                            continue
                        }
                        postCueSamples += read
                        totalChunks++
                        var sumSq = 0.0
                        for (i in 0 until read) {
                            val rawSample = shortBuf[i] / 32768.0f
                            sumSq += rawSample * rawSample
                            vadFloatBuf[i] = vadHpf.process(rawSample)
                        }
                        val chunkRms = sqrt((sumSq / read).toFloat())
                        if (chunkRms == 0f) {
                            zeroChunks++
                        }
                        if (chunkRms < minRms) {
                            minRms = chunkRms
                        }
                        if (chunkRms > maxRms) {
                            maxRms = chunkRms
                        }
                        sumRms += chunkRms
                        val vadChunk = if (read == windowSize) vadFloatBuf else vadFloatBuf.copyOf(read)
                        activeVad.acceptWaveform(vadChunk)
                        if (activeVad.isSpeechDetected()) {
                            speechDetected = true
                        }
                        if (rawFallback.size() < sampleRate * 2 * RAW_FALLBACK_MAX_SECONDS) {
                            for (i in 0 until read) {
                                val s = shortBuf[i].toInt()
                                rawFallback.write(s and 0xFF)
                                rawFallback.write((s shr 8) and 0xFF)
                            }
                        }

                        while (!activeVad.empty()) {
                            val segment = activeVad.front()
                            activeVad.pop()
                            if (segment.samples.isNotEmpty()) {
                                if (firstSegmentStart < 0L) {
                                    firstSegmentStart = segment.start
                                }
                                segmentsOut.add(segment.start to segment.samples.copyOf())
                            }
                        }
                        if (segmentsOut.isNotEmpty() && !activeVad.isSpeechDetected()) {
                            break
                        }
                    }

                    activeVad.flush()
                    while (!activeVad.empty()) {
                        val segment = activeVad.front()
                        activeVad.pop()
                        if (segment.samples.isNotEmpty()) {
                            if (firstSegmentStart < 0L) {
                                firstSegmentStart = segment.start
                            }
                            segmentsOut.add(segment.start to segment.samples.copyOf())
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } finally {
                    effects.release()
                    runCatching { recorder.stop() }
                    runCatching { recorder.release() }
                    AssistantAudioDucker.restore(context)
                }

                val postCueBytes = rawFallback.toByteArray()
                val rawSegments = segmentsOut.map { (segStart, vadSamples) ->
                    extractRawSegmentOrFallback(
                        vadSegmentSamples = vadSamples,
                        segmentStart = segStart,
                        postCuePcm = postCueBytes,
                    )
                }
                val merged = mergeFloatArrays(rawSegments)
                val (withPreRoll, addedSamples) = if (merged.isNotEmpty()) {
                    prependPreRollSamples(
                        mergedSamples = merged,
                        segmentStart = firstSegmentStart,
                        postCuePcm = postCueBytes,
                    )
                } else {
                    merged to 0
                }
                val effectiveMinSamples = minUtteranceSamples.coerceAtLeast(1)
                val finalSamples = if (withPreRoll.size >= effectiveMinSamples) {
                    withPreRoll
                } else if (cancelCaptureRequested.get() && postCueBytes.size >= effectiveMinSamples * 2) {
                    pcm16ToFloat(postCueBytes)
                } else {
                    FloatArray(0)
                }

                val effectiveStart = if (listenStartMs > 0L) listenStartMs else startMs
                val effectiveMinRms = if (totalChunks > 0) minRms else 0f
                val effectiveAvgRms = if (totalChunks > 0) (sumRms / totalChunks).toFloat() else 0f
                AssistantSpeechCapture(
                    samples = finalSamples,
                    captureDurationMs = SystemClock.elapsedRealtime() - effectiveStart,
                    timedOut = timedOut && finalSamples.isEmpty(),
                    preRollMs = (addedSamples * 1000) / sampleRate,
                    postCueMs = (postCueSamples * 1000L) / sampleRate,
                    minRms = effectiveMinRms,
                    avgRms = effectiveAvgRms,
                    maxRms = maxRms,
                    zeroChunks = zeroChunks,
                    totalChunks = totalChunks,
                    speechDetected = speechDetected,
                    readErrors = readErrors,
                    audioSource = opened.sourceLabel,
                    recordingState = opened.recordingState,
                    vadThreshold = activeVadThreshold,
                    nsEnabled = effects.nsEnabled,
                    aecEnabled = effects.aecEnabled,
                    agcEnabled = effects.agcEnabled,
                )
            }
        }

    @SuppressLint("MissingPermission")
    private suspend fun openAudioRecordWithFallback(
        sampleRate: Int,
        bufferBytes: Int,
    ): OpenedAudioRecord {
        val failures = ArrayList<String>()
        for (attempt in 1..OPEN_RECORDER_MAX_ATTEMPTS) {
            for ((source, label) in AUDIO_SOURCE_CANDIDATES) {
                currentCoroutineContext().ensureActive()
                val recorder = try {
                    AudioRecord(
                        source,
                        sampleRate,
                        AudioFormat.CHANNEL_IN_MONO,
                        AudioFormat.ENCODING_PCM_16BIT,
                        bufferBytes,
                    )
                } catch (e: Throwable) {
                    val reason = "$label:ctor(${e.message ?: e.javaClass.simpleName})"
                    Log.w(TAG, "AudioRecord attempt=$attempt failed: $reason")
                    failures.add(reason)
                    continue
                }
                if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                    val state = recorder.state
                    runCatching { recorder.release() }
                    val reason = "$label:state=$state"
                    Log.w(TAG, "AudioRecord attempt=$attempt not initialized: $reason")
                    failures.add(reason)
                    continue
                }
                val startFailed = runCatching { recorder.startRecording() }.exceptionOrNull()
                if (startFailed != null) {
                    runCatching { recorder.release() }
                    val reason = "$label:start(${startFailed.message ?: startFailed.javaClass.simpleName})"
                    Log.w(TAG, "AudioRecord attempt=$attempt startRecording failed: $reason")
                    failures.add(reason)
                    continue
                }
                val recState = recorder.recordingState
                if (recState != AudioRecord.RECORDSTATE_RECORDING) {
                    runCatching { recorder.stop() }
                    runCatching { recorder.release() }
                    val reason = "$label:recState=$recState"
                    Log.w(TAG, "AudioRecord attempt=$attempt not recording: $reason")
                    failures.add(reason)
                    continue
                }
                return OpenedAudioRecord(
                    recorder = recorder,
                    sourceLabel = label,
                    recordingState = recState,
                    attempt = attempt,
                )
            }
            if (attempt < OPEN_RECORDER_MAX_ATTEMPTS) {
                delay(OPEN_RECORDER_RETRY_DELAY_MS)
            }
        }
        val summary = failures.takeLast(8).joinToString(", ")
        error("Не удалось инициализировать AudioRecord (проверьте разрешение RECORD_AUDIO и доступность микрофона): $summary")
    }

    private fun attachAudioEffects(audioSessionId: Int): AttachedAudioEffects {
        var ns: NoiseSuppressor? = null
        var nsEnabled = false
        runCatching {
            if (NoiseSuppressor.isAvailable()) {
                val created = NoiseSuppressor.create(audioSessionId)
                ns = created
                if (created != null) {
                    nsEnabled = created.setEnabled(true) == AudioEffect.SUCCESS
                }
            }
        }.onFailure { e ->
            Log.w(TAG, "NoiseSuppressor init failed: ${e.message ?: e.javaClass.simpleName}")
        }

        var aec: AcousticEchoCanceler? = null
        var aecEnabled = false
        runCatching {
            if (AcousticEchoCanceler.isAvailable()) {
                val created = AcousticEchoCanceler.create(audioSessionId)
                aec = created
                if (created != null) {
                    aecEnabled = created.setEnabled(true) == AudioEffect.SUCCESS
                }
            }
        }.onFailure { e ->
            Log.w(TAG, "AcousticEchoCanceler init failed: ${e.message ?: e.javaClass.simpleName}")
        }

        var agc: AutomaticGainControl? = null
        var agcEnabled = false
        runCatching {
            if (AutomaticGainControl.isAvailable()) {
                val created = AutomaticGainControl.create(audioSessionId)
                agc = created
                if (created != null) {
                    agcEnabled = created.setEnabled(true) == AudioEffect.SUCCESS
                }
            }
        }.onFailure { e ->
            Log.w(TAG, "AutomaticGainControl init failed: ${e.message ?: e.javaClass.simpleName}")
        }

        return AttachedAudioEffects(
            ns = ns,
            aec = aec,
            agc = agc,
            nsEnabled = nsEnabled,
            aecEnabled = aecEnabled,
            agcEnabled = agcEnabled,
        )
    }

    suspend fun transcribe(samples: FloatArray): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val activeRecognizer = recognizer ?: error("STT-модель не загружена")
            if (samples.isEmpty()) return@runCatching ""
            val stream = activeRecognizer.createStream()
            try {
                stream.acceptWaveform(samples, sampleRate = AssistantConfig.SAMPLE_RATE)
                activeRecognizer.decode(stream)
                activeRecognizer.getResult(stream).text.trim()
            } finally {
                stream.release()
            }
        }
    }

    fun release() {
        synchronized(lock) {
            runCatching { vad?.release() }
            runCatching { recognizer?.release() }
            vad = null
            loadedVadMinSilenceMs = -1
            loadedVadThresholdPercent = -1
            recognizer = null
        }
    }

    private fun mergeFloatArrays(parts: List<FloatArray>): FloatArray {
        if (parts.isEmpty()) return FloatArray(0)
        if (parts.size == 1) return parts[0]
        val total = parts.sumOf { it.size }
        val result = FloatArray(total)
        var offset = 0
        for (part in parts) {
            part.copyInto(result, destinationOffset = offset)
            offset += part.size
        }
        return result
    }

    private fun pcm16ToFloat(bytes: ByteArray): FloatArray {
        val sampleCount = bytes.size / 2
        val result = FloatArray(sampleCount)
        for (i in 0 until sampleCount) {
            val lo = bytes[i * 2].toInt() and 0xFF
            val hi = bytes[i * 2 + 1].toInt()
            val sample = (hi shl 8) or lo
            result[i] = sample.toShort() / 32768.0f
        }
        return result
    }
}
