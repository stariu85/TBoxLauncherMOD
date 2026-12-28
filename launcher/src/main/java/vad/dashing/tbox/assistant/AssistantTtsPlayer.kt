package vad.dashing.tbox.assistant

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log
import java.io.Closeable
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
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
    private val sessionSequence = AtomicLong(0L)

    @Volatile
    private var activeSession: StreamSession? = null

    internal class StreamSession(
        val sampleRate: Int,
        private val track: AudioTrack,
        private val bufferBytes: Int,
        private val sessionId: Long,
    ) : Closeable {
        private val cancelled = AtomicBoolean(false)
        private val closed = AtomicBoolean(false)

        fun write(samples: FloatArray): Boolean {
            if (samples.isEmpty() || cancelled.get() || closed.get()) return !cancelled.get()
            val pcmChunk = ShortArray(minOf(WRITE_CHUNK_SAMPLES, samples.size))
            var offset = 0
            try {
                while (offset < samples.size && !cancelled.get() && !closed.get()) {
                    val count = minOf(WRITE_CHUNK_SAMPLES, samples.size - offset)
                    for (i in 0 until count) {
                        pcmChunk[i] = (samples[offset + i].coerceIn(-1f, 1f) * 32767f)
                            .roundToInt()
                            .coerceIn(-32768, 32767)
                            .toShort()
                    }
                    var chunkOffset = 0
                    while (chunkOffset < count && !cancelled.get() && !closed.get()) {
                        val written = track.write(pcmChunk, chunkOffset, count - chunkOffset)
                        if (written <= 0) return false
                        chunkOffset += written
                    }
                    offset += count
                }
                return !cancelled.get()
            } catch (e: Exception) {
                Log.w(TAG, "AudioTrack stream write failed (session=$sessionId)", e)
                return false
            }
        }

        fun drainAndClose() {
            if (!cancelled.get() && !closed.get()) {
                // Drain buffer so the tail of the utterance is not clipped.
                val tailMs = ((bufferBytes / 2).toLong() * 1000L / sampleRate.toLong()).coerceIn(60L, 400L)
                runCatching { Thread.sleep(tailMs) }
            }
            close()
        }

        fun cancel() {
            cancelled.set(true)
            close()
        }

        override fun close() {
            if (!closed.compareAndSet(false, true)) return
            synchronized(lock) {
                if (activeSession === this) {
                    activeSession = null
                }
            }
            runCatching {
                track.pause()
                track.flush()
                track.stop()
            }
            runCatching { track.release() }
        }
    }

    fun openStream(sampleRate: Int): StreamSession? {
        if (sampleRate <= 0) return null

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

        val session = StreamSession(
            sampleRate = sampleRate,
            track = track,
            bufferBytes = bufferBytes,
            sessionId = sessionSequence.incrementAndGet(),
        )

        val previous = synchronized(lock) {
            activeSession.also { activeSession = session }
        }
        previous?.cancel()

        return try {
            track.play()
            session
        } catch (e: Exception) {
            Log.w(TAG, "AudioTrack start failed", e)
            session.close()
            null
        }
    }

    fun playBlocking(samples: FloatArray, sampleRate: Int) {
        if (samples.isEmpty() || sampleRate <= 0) return
        val session = openStream(sampleRate) ?: return
        try {
            session.write(samples)
            session.drainAndClose()
        } finally {
            session.close()
        }
    }

    fun stop() {
        val session = synchronized(lock) {
            activeSession.also { activeSession = null }
        } ?: return
        session.cancel()
    }
}
