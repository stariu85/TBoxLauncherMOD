package vad.dashing.tbox.assistant

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt

/**
 * Plays synthesized mono float32 PCM audio on `USAGE_ASSISTANT` / `CONTENT_TYPE_SPEECH` so the
 * assistant's voice is not ducked by [AssistantAudioDucker] (which intentionally skips
 * `STREAM_ASSISTANT`).
 */
internal object AssistantTtsPlayer {
    private const val TAG = "AssistantTtsPlayer"
    private const val WRITE_CHUNK_SAMPLES = 4_096

    private val lock = Any()
    private val cancelFlag = AtomicBoolean(false)

    @Volatile
    private var activeTrack: AudioTrack? = null

    fun playBlocking(samples: FloatArray, sampleRate: Int) {
        if (samples.isEmpty() || sampleRate <= 0) return
        cancelFlag.set(false)

        val pcm16 = ShortArray(samples.size) { i ->
            (samples[i].coerceIn(-1f, 1f) * 32767f).roundToInt().coerceIn(-32768, 32767).toShort()
        }
        val minBufBytes = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        ).coerceAtLeast(WRITE_CHUNK_SAMPLES * 2)
        val bufferBytes = maxOf(minBufBytes, WRITE_CHUNK_SAMPLES * 2)

        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANT)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
        val format = AudioFormat.Builder()
            .setSampleRate(sampleRate)
            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .build()

        val track = AudioTrack.Builder()
            .setAudioAttributes(attrs)
            .setAudioFormat(format)
            .setBufferSizeInBytes(bufferBytes)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()

        synchronized(lock) {
            activeTrack?.let { prev ->
                runCatching {
                    prev.pause()
                    prev.flush()
                    prev.release()
                }
            }
            activeTrack = track
        }

        try {
            track.play()
            var offset = 0
            while (offset < pcm16.size && !cancelFlag.get()) {
                val count = minOf(WRITE_CHUNK_SAMPLES, pcm16.size - offset)
                val written = track.write(pcm16, offset, count)
                if (written <= 0) break
                offset += written
            }
            if (!cancelFlag.get()) {
                // Drain buffer so the tail of the utterance is not clipped.
                val tailMs = ((bufferBytes / 2).toLong() * 1000L / sampleRate.toLong()).coerceIn(60L, 400L)
                runCatching { Thread.sleep(tailMs) }
            }
        } catch (e: Exception) {
            Log.w(TAG, "AudioTrack playback failed", e)
        } finally {
            synchronized(lock) {
                if (activeTrack === track) {
                    activeTrack = null
                }
            }
            runCatching {
                track.pause()
                track.flush()
                track.release()
            }
        }
    }

    fun stop() {
        cancelFlag.set(true)
        val track = synchronized(lock) {
            activeTrack.also { activeTrack = null }
        } ?: return
        runCatching {
            track.pause()
            track.flush()
            track.stop()
        }
        runCatching { track.release() }
    }
}
