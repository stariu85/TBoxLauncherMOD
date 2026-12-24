package vad.dashing.tbox.assistant

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import vad.dashing.tbox.DclLogRecorder

internal data class AssistantSpeechCapture(
    val samples: FloatArray,
    val captureDurationMs: Long,
    val timedOut: Boolean,
)

internal class AssistantAudioEngine {
    companion object {
        private const val TAG = "AssistantAudioEngine"
        private const val MAX_LISTEN_DURATION_MS = 12_000L
        private const val NO_SPEECH_TIMEOUT_MS = 7_000L
        private const val VAD_MIN_SPEECH_S = 0.25f
        private const val VAD_MAX_SPEECH_S = 12.0f
        private const val MIN_UTTERANCE_SAMPLES = AssistantConfig.SAMPLE_RATE / 4 // 0.25s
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

                val createdVad = createVadLocked(
                    modelPath = vadFile.absolutePath,
                    minSilenceMs = targetSilenceMs,
                    thresholdPercent = targetThresholdPercent,
                )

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

                vad = createdVad
                loadedVadMinSilenceMs = targetSilenceMs
                loadedVadThresholdPercent = targetThresholdPercent
                recognizer = createdRecognizer
                val msg = "Silero VAD (silence=${targetSilenceMs}ms, threshold=${targetThresholdPercent / 100f}) + GigaAM-v4 CTC loaded"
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
    suspend fun captureUtterance(context: Context): Result<AssistantSpeechCapture> =
        withContext(Dispatchers.IO) {
            runCatching {
                val activeVad = synchronized(lock) {
                    val targetSilenceMs = AssistantConfig.getVadMinSilenceMs(context)
                    val targetThresholdPercent = AssistantConfig.getVadThresholdPercent(context)
                    if (vad != null &&
                        (loadedVadMinSilenceMs != targetSilenceMs ||
                            loadedVadThresholdPercent != targetThresholdPercent)
                    ) {
                        replaceVadLocked(context, targetSilenceMs, targetThresholdPercent)
                    }
                    vad ?: error("VAD не загружен")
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

                val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                val focusRequest = AudioFocusRequest.Builder(
                    AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK,
                )
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ASSISTANT)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build(),
                    )
                    .build()
                audioManager?.requestAudioFocus(focusRequest)

                val recorder = AudioRecord(
                    MediaRecorder.AudioSource.VOICE_RECOGNITION,
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufferBytes,
                )
                if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                    recorder.release()
                    audioManager?.abandonAudioFocusRequest(focusRequest)
                    error("Не удалось инициализировать AudioRecord (проверьте разрешение RECORD_AUDIO)")
                }

                val shortBuf = ShortArray(windowSize)
                val floatBuf = FloatArray(windowSize)
                val segmentsOut = ArrayList<FloatArray>()
                val rawFallback = ByteArrayOutputStream()
                var speechDetected = false
                var timedOut = false
                val startMs = SystemClock.elapsedRealtime()

                try {
                    recorder.startRecording()
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        if (cancelCaptureRequested.get()) {
                            break
                        }
                        val elapsedMs = SystemClock.elapsedRealtime() - startMs
                        if (elapsedMs >= MAX_LISTEN_DURATION_MS) {
                            timedOut = true
                            break
                        }
                        if (!speechDetected && elapsedMs >= NO_SPEECH_TIMEOUT_MS) {
                            timedOut = true
                            break
                        }

                        val read = recorder.read(shortBuf, 0, windowSize)
                        if (read <= 0) {
                            continue
                        }
                        for (i in 0 until read) {
                            floatBuf[i] = shortBuf[i] / 32768.0f
                        }
                        val chunk = if (read == windowSize) floatBuf else floatBuf.copyOf(read)
                        activeVad.acceptWaveform(chunk)
                        if (activeVad.isSpeechDetected()) {
                            speechDetected = true
                        }
                        if (rawFallback.size() < sampleRate * 2 * 12) {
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
                                segmentsOut.add(segment.samples.copyOf())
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
                            segmentsOut.add(segment.samples.copyOf())
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } finally {
                    runCatching { recorder.stop() }
                    runCatching { recorder.release() }
                    runCatching { audioManager?.abandonAudioFocusRequest(focusRequest) }
                }

                val merged = mergeFloatArrays(segmentsOut)
                val finalSamples = if (merged.size >= MIN_UTTERANCE_SAMPLES) {
                    merged
                } else if (cancelCaptureRequested.get() && rawFallback.size() >= MIN_UTTERANCE_SAMPLES * 2) {
                    pcm16ToFloat(rawFallback.toByteArray())
                } else {
                    FloatArray(0)
                }

                AssistantSpeechCapture(
                    samples = finalSamples,
                    captureDurationMs = SystemClock.elapsedRealtime() - startMs,
                    timedOut = timedOut && finalSamples.isEmpty(),
                )
            }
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
