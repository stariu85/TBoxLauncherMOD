package vad.dashing.tbox.ui.launcher

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Surface
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.min

internal const val VIDEO_TARGET_FPS = 30

internal class VideoRenderFrameLimiter(
    targetFps: Int = VIDEO_TARGET_FPS,
) {
    private val frameIntervalUs = 1_000_000L / targetFps.coerceAtLeast(1)
    private var nextRenderTimeUs: Long? = null

    fun shouldRender(presentationTimeUs: Long): Boolean {
        val next = nextRenderTimeUs
        if (next != null && presentationTimeUs < next) return false
        nextRenderTimeUs = presentationTimeUs + frameIntervalUs
        return true
    }

    fun reset() {
        nextRenderTimeUs = null
    }
}

internal class FrameCappedVideoPlayer(
    private val file: File,
    private val surface: Surface,
    startPositionMs: Int,
    private val callback: Callback,
    videoScalingMode: Int = MediaCodec.VIDEO_SCALING_MODE_SCALE_TO_FIT,
) {
    internal interface Callback {
        fun onPrepared(
            player: FrameCappedVideoPlayer,
            width: Int,
            height: Int,
            durationMs: Int,
            sourceFps: Float,
        )

        fun onVideoSizeChanged(player: FrameCappedVideoPlayer, width: Int, height: Int)
        fun onFirstFrame(player: FrameCappedVideoPlayer)
        fun onError(player: FrameCappedVideoPlayer, error: Exception)
    }

    @Volatile
    var currentPositionMs: Int = startPositionMs.coerceAtLeast(0)
        private set

    @Volatile
    var isPrepared: Boolean = false
        private set

    @Volatile
    private var running: Boolean = true

    @Volatile
    private var desiredVideoScalingMode: Int = videoScalingMode

    private val releaseRequested = AtomicBoolean(false)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val initialPositionMs = startPositionMs.coerceAtLeast(0)
    private var rotationDegrees: Int = 0
    private val decodeThread = Thread(
        { runDecodeLoop() },
        "LiveWallpaperDecoder",
    )

    fun setVideoScalingMode(mode: Int) {
        desiredVideoScalingMode = mode
    }

    fun start() {
        decodeThread.start()
    }

    fun stop() {
        if (!releaseRequested.compareAndSet(false, true)) return
        running = false
        isPrepared = false
        decodeThread.interrupt()
    }

    fun release() {
        stop()
        if (decodeThread.isAlive && Thread.currentThread() !== decodeThread) {
            decodeThread.join(2_000L)
        }
    }

    private fun runDecodeLoop() {
        LauncherCpuAffinity.applyOptionalServiceBackgroundAffinityOnCurrentThread("LiveWallpaperDecoder")
        var extractor: MediaExtractor? = null
        var codec: MediaCodec? = null
        try {
            extractor = MediaExtractor()
            extractor.setDataSource(file.absolutePath)
            val trackIndex = findVideoTrack(extractor)
                ?: throw IllegalArgumentException("No video track in ${file.name}")
            extractor.selectTrack(trackIndex)
            val format = extractor.getTrackFormat(trackIndex)
            val mime = format.getString(MediaFormat.KEY_MIME)
                ?: throw IllegalArgumentException("Video track has no MIME type")
            val durationMs = if (format.containsKey(MediaFormat.KEY_DURATION)) {
                (format.getLong(MediaFormat.KEY_DURATION) / 1_000L).toInt()
            } else {
                0
            }
            val sourceFps = if (format.containsKey(MediaFormat.KEY_FRAME_RATE)) {
                runCatching { format.getFloat(MediaFormat.KEY_FRAME_RATE) }.recoverCatching {
                    format.getInteger(MediaFormat.KEY_FRAME_RATE).toFloat()
                }.getOrDefault(0f)
            } else {
                0f
            }
            rotationDegrees = if (format.containsKey(MediaFormat.KEY_ROTATION)) {
                format.getInteger(MediaFormat.KEY_ROTATION)
            } else {
                0
            }
            if (initialPositionMs > 0 && (durationMs <= 0 || initialPositionMs < durationMs - 200)) {
                extractor.seekTo(initialPositionMs * 1_000L, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            }

            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, surface, null, 0)
            val initialScalingMode = desiredVideoScalingMode
            runCatching { codec.setVideoScalingMode(initialScalingMode) }
            codec.start()
            isPrepared = true
            postPrepared(format, durationMs, sourceFps)
            decode(extractor, codec, durationMs, initialScalingMode)
        } catch (error: Exception) {
            if (running && !Thread.currentThread().isInterrupted) {
                Log.e(TAG, "Frame-capped video playback failed for ${file.name}", error)
                mainHandler.post {
                    callback.onError(this, error)
                }
            }
        } finally {
            running = false
            isPrepared = false
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor?.release() }
        }
    }

    private fun findVideoTrack(extractor: MediaExtractor): Int? {
        for (index in 0 until extractor.trackCount) {
            val mime = extractor.getTrackFormat(index).getString(MediaFormat.KEY_MIME).orEmpty()
            if (mime.startsWith("video/")) return index
        }
        return null
    }

    private fun postPrepared(format: MediaFormat, durationMs: Int, sourceFps: Float) {
        val (width, height) = videoDimensions(format)
        mainHandler.post {
            if (running) callback.onPrepared(this, width, height, durationMs, sourceFps)
        }
    }

    private fun decode(
        extractor: MediaExtractor,
        codec: MediaCodec,
        durationMs: Int,
        initialScalingMode: Int,
    ) {
        val bufferInfo = MediaCodec.BufferInfo()
        val frameLimiter = VideoRenderFrameLimiter()
        var appliedScalingMode = initialScalingMode
        var inputEnded = false
        var segmentStartPtsUs = -1L
        var segmentStartNs = 0L
        var firstFrameReported = false
        var decodedFrames = 0L
        var renderedFrames = 0L
        var metricStartNs = System.nanoTime()

        while (running) {
            val targetScalingMode = desiredVideoScalingMode
            if (targetScalingMode != appliedScalingMode) {
                appliedScalingMode = targetScalingMode
                runCatching { codec.setVideoScalingMode(targetScalingMode) }
            }
            if (!inputEnded) {
                val inputIndex = codec.dequeueInputBuffer(CODEC_TIMEOUT_US)
                if (inputIndex >= 0) {
                    val inputBuffer = codec.getInputBuffer(inputIndex)
                        ?: throw IllegalStateException("Decoder returned a null input buffer")
                    val sampleSize = extractor.readSampleData(inputBuffer, 0)
                    if (sampleSize < 0) {
                        codec.queueInputBuffer(
                            inputIndex,
                            0,
                            0,
                            0L,
                            MediaCodec.BUFFER_FLAG_END_OF_STREAM,
                        )
                        inputEnded = true
                    } else {
                        codec.queueInputBuffer(
                            inputIndex,
                            0,
                            sampleSize,
                            extractor.sampleTime,
                            0,
                        )
                        extractor.advance()
                    }
                }
            }

            when (val outputIndex = codec.dequeueOutputBuffer(bufferInfo, CODEC_TIMEOUT_US)) {
                MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    val (width, height) = videoDimensions(codec.outputFormat)
                    mainHandler.post {
                        if (running) callback.onVideoSizeChanged(this, width, height)
                    }
                }
                else -> {
                    if (outputIndex < 0) continue
                    val outputEnded = bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                    val hasFrame = bufferInfo.size > 0 &&
                        bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0
                    if (hasFrame) {
                        val presentationTimeUs = bufferInfo.presentationTimeUs
                        currentPositionMs = (presentationTimeUs / 1_000L).toInt().coerceAtLeast(0)
                        decodedFrames++
                        if (frameLimiter.shouldRender(presentationTimeUs)) {
                            if (segmentStartPtsUs < 0L) {
                                segmentStartPtsUs = presentationTimeUs
                                segmentStartNs = System.nanoTime()
                            }
                            val presentationTimeNs = segmentStartNs +
                                (presentationTimeUs - segmentStartPtsUs) * 1_000L
                            waitForPresentationTime(presentationTimeNs)
                            codec.releaseOutputBuffer(outputIndex, running)
                            if (running) {
                                renderedFrames++
                                if (!firstFrameReported) {
                                    firstFrameReported = true
                                    mainHandler.post {
                                        if (running) callback.onFirstFrame(this)
                                    }
                                }
                            }
                        } else {
                            codec.releaseOutputBuffer(outputIndex, false)
                        }
                    } else {
                        codec.releaseOutputBuffer(outputIndex, false)
                    }

                    val nowNs = System.nanoTime()
                    val metricElapsedNs = nowNs - metricStartNs
                    if (!vad.dashing.tbox.DclLogRecorder.isLoggingActive()) {
                        metricStartNs = nowNs
                        decodedFrames = 0L
                        renderedFrames = 0L
                    } else if (metricElapsedNs >= 2_000_000_000L) {
                        val decodedFps = decodedFrames * 1_000_000_000f / metricElapsedNs
                        val renderedFps = renderedFrames * 1_000_000_000f / metricElapsedNs
                        vad.dashing.tbox.DclLogRecorder.log(
                            "LiveWallpaper",
                            (
                                "VIDEO_LIMITER targetFps=$VIDEO_TARGET_FPS decodedFps=%.1f renderedFps=%.1f " +
                                    "decodedFrames=$decodedFrames renderedFrames=$renderedFrames " +
                                    "droppedFrames=${decodedFrames - renderedFrames}"
                                ).format(decodedFps, renderedFps),
                        )
                        metricStartNs = nowNs
                        decodedFrames = 0L
                        renderedFrames = 0L
                    }

                    if (outputEnded && running) {
                        if (segmentStartNs > 0L && durationMs > 0) {
                            val remainingDurationUs = (durationMs * 1_000L - segmentStartPtsUs)
                                .coerceAtLeast(0L)
                            waitForPresentationTime(segmentStartNs + remainingDurationUs * 1_000L)
                        }
                        if (!running) break
                        codec.flush()
                        extractor.seekTo(0L, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
                        frameLimiter.reset()
                        inputEnded = false
                        segmentStartPtsUs = -1L
                        segmentStartNs = 0L
                        currentPositionMs = 0
                    }
                }
            }
        }
    }

    private fun waitForPresentationTime(presentationTimeNs: Long) {
        while (running) {
            val remainingNs = presentationTimeNs - System.nanoTime()
            if (remainingNs <= 0L) return
            if (remainingNs > 1_000_000L) {
                try {
                    Thread.sleep(min(remainingNs / 1_000_000L, 10L))
                } catch (_: InterruptedException) {
                    return
                }
            } else {
                Thread.yield()
            }
        }
    }

    private fun videoDimensions(format: MediaFormat): Pair<Int, Int> {
        val codedWidth = format.getInteger(MediaFormat.KEY_WIDTH)
        val codedHeight = format.getInteger(MediaFormat.KEY_HEIGHT)
        val width = if (format.containsKey(KEY_CROP_RIGHT) && format.containsKey(KEY_CROP_LEFT)) {
            format.getInteger(KEY_CROP_RIGHT) - format.getInteger(KEY_CROP_LEFT) + 1
        } else {
            codedWidth
        }
        val height = if (format.containsKey(KEY_CROP_BOTTOM) && format.containsKey(KEY_CROP_TOP)) {
            format.getInteger(KEY_CROP_BOTTOM) - format.getInteger(KEY_CROP_TOP) + 1
        } else {
            codedHeight
        }
        return if (rotationDegrees == 90 || rotationDegrees == 270) height to width else width to height
    }

    private companion object {
        private const val TAG = "FrameCappedVideoPlayer"
        private const val CODEC_TIMEOUT_US = 10_000L
        private const val KEY_CROP_LEFT = "crop-left"
        private const val KEY_CROP_TOP = "crop-top"
        private const val KEY_CROP_RIGHT = "crop-right"
        private const val KEY_CROP_BOTTOM = "crop-bottom"
    }
}
