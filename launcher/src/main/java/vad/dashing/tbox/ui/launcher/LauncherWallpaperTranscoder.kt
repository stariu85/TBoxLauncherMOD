package vad.dashing.tbox.ui.launcher

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Codec
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.EncoderSelector
import androidx.media3.transformer.EncoderUtil
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import com.google.common.collect.ImmutableList
import kotlinx.coroutines.suspendCancellableCoroutine
import vad.dashing.tbox.DclLogRecorder
import java.io.File
import kotlin.coroutines.resume
import kotlin.math.max
import kotlin.math.roundToInt

private const val TAG = "WallpaperTranscoder"
private const val PROGRESS_POLL_INTERVAL_MS = 250L
private const val COLOR_TRANSFER_ST2084 = 6
private const val COLOR_TRANSFER_HLG = 7
internal const val FLOATING_WALLPAPER_VIDEO_WIDTH_PX = 1920
internal const val FLOATING_WALLPAPER_VIDEO_HEIGHT_PX = 1080

internal enum class WallpaperVideoCandidate {
    TRANSCODED,
    ORIGINAL,
}

internal data class WallpaperVideoSourceInfo(
    val width: Int,
    val height: Int,
    val frameRate: Float = 0f,
    val isHdr: Boolean = false,
)

internal data class WallpaperVideoTranscodeSpec(
    val targetWidthPx: Int? = null,
    val targetHeightPx: Int,
    val keepSourceResolution: Boolean = false,
)

internal fun alignWallpaperDimensionEven(size: Int): Int {
    return (size.coerceAtLeast(2) / 2) * 2
}

private fun alignWallpaperDimensionNearestEven(value: Double): Int {
    return (value / 2.0).roundToInt().coerceAtLeast(1) * 2
}

internal fun alignWallpaperDimensionDownMultiple(size: Int, multiple: Int): Int {
    val safeMultiple = multiple.coerceAtLeast(2)
    return (size.coerceAtLeast(safeMultiple) / safeMultiple) * safeMultiple
}

internal fun buildSafeAlignedTranscodeSpec(
    spec: WallpaperVideoTranscodeSpec,
    sourceWidthPx: Int? = null,
    sourceHeightPx: Int? = null,
): WallpaperVideoTranscodeSpec {
    val targetWidth = spec.targetWidthPx
    if (targetWidth != null) {
        val maxSide = max(targetWidth, spec.targetHeightPx)
        val scale = if (maxSide > FLOATING_WALLPAPER_VIDEO_WIDTH_PX) {
            FLOATING_WALLPAPER_VIDEO_WIDTH_PX.toDouble() / maxSide.toDouble()
        } else {
            1.0
        }
        val alignedW = alignWallpaperDimensionDownMultiple((targetWidth * scale).roundToInt(), 16)
        val alignedH = alignWallpaperDimensionDownMultiple((spec.targetHeightPx * scale).roundToInt(), 16)
        val keepsSource = sourceWidthPx == alignedW && sourceHeightPx == alignedH
        return WallpaperVideoTranscodeSpec(
            targetWidthPx = alignedW,
            targetHeightPx = alignedH,
            keepSourceResolution = keepsSource,
        )
    }
    return WallpaperVideoTranscodeSpec(
        targetWidthPx = null,
        targetHeightPx = alignWallpaperDimensionDownMultiple(spec.targetHeightPx, 16),
        keepSourceResolution = false,
    )
}

internal fun selectWallpaperVideoCandidate(
    exportSucceeded: Boolean,
    outputValid: Boolean,
): WallpaperVideoCandidate {
    return if (exportSucceeded && outputValid) {
        WallpaperVideoCandidate.TRANSCODED
    } else {
        WallpaperVideoCandidate.ORIGINAL
    }
}

internal fun computeWallpaperVideoTargetHeight(
    topHeaderBottomPx: Int,
    bottomBarTopPx: Int,
    screenHeightPx: Int,
    fallbackTopPx: Int,
    fallbackBottomPx: Int,
): Int {
    if (topHeaderBottomPx in 0 until bottomBarTopPx) {
        return bottomBarTopPx - topHeaderBottomPx
    }
    return (screenHeightPx - fallbackTopPx - fallbackBottomPx).coerceAtLeast(2)
}

internal fun resolveWallpaperVideoTranscodeSpec(
    floatingUiEnabled: Boolean,
    topHeaderBottomPx: Int,
    bottomBarTopPx: Int,
    screenHeightPx: Int,
    fallbackTopPx: Int,
    fallbackBottomPx: Int,
    sourceWidthPx: Int? = null,
    sourceHeightPx: Int? = null,
): WallpaperVideoTranscodeSpec {
    if (floatingUiEnabled) {
        val srcW = sourceWidthPx?.takeIf { it > 0 }
        val srcH = sourceHeightPx?.takeIf { it > 0 }
        if (srcW == null || srcH == null) {
            return WallpaperVideoTranscodeSpec(
                targetWidthPx = FLOATING_WALLPAPER_VIDEO_WIDTH_PX,
                targetHeightPx = FLOATING_WALLPAPER_VIDEO_HEIGHT_PX,
                keepSourceResolution = false,
            )
        }
        if (srcW == FLOATING_WALLPAPER_VIDEO_WIDTH_PX && srcH == FLOATING_WALLPAPER_VIDEO_HEIGHT_PX) {
            return WallpaperVideoTranscodeSpec(
                targetWidthPx = FLOATING_WALLPAPER_VIDEO_WIDTH_PX,
                targetHeightPx = FLOATING_WALLPAPER_VIDEO_HEIGHT_PX,
                keepSourceResolution = true,
            )
        }
        if (srcW < FLOATING_WALLPAPER_VIDEO_WIDTH_PX && srcH < FLOATING_WALLPAPER_VIDEO_HEIGHT_PX) {
            return WallpaperVideoTranscodeSpec(
                targetWidthPx = alignWallpaperDimensionEven(srcW),
                targetHeightPx = alignWallpaperDimensionEven(srcH),
                keepSourceResolution = true,
            )
        }
        val proportionalHeight = alignWallpaperDimensionNearestEven(
            FLOATING_WALLPAPER_VIDEO_WIDTH_PX.toDouble() * srcH.toDouble() / srcW.toDouble(),
        )
        return WallpaperVideoTranscodeSpec(
            targetWidthPx = FLOATING_WALLPAPER_VIDEO_WIDTH_PX,
            targetHeightPx = proportionalHeight,
            keepSourceResolution = false,
        )
    }
    return WallpaperVideoTranscodeSpec(
        targetWidthPx = null,
        targetHeightPx = alignWallpaperDimensionEven(
            computeWallpaperVideoTargetHeight(
                topHeaderBottomPx = topHeaderBottomPx,
                bottomBarTopPx = bottomBarTopPx,
                screenHeightPx = screenHeightPx,
                fallbackTopPx = fallbackTopPx,
                fallbackBottomPx = fallbackBottomPx,
            ),
        ),
        keepSourceResolution = false,
    )
}

internal fun resolveWallpaperVideoTranscodeSpec(
    context: Context,
    sourceInfo: WallpaperVideoSourceInfo? = null,
): WallpaperVideoTranscodeSpec {
    val floatingUiEnabled = LauncherAppConfigStore.experimentalFloatingUi(context)
    val density = context.resources.displayMetrics.density
    val screenHeightPx = LauncherEmbeddedBoundsState.screenBounds?.height()
        ?: context.resources.displayMetrics.heightPixels
    return resolveWallpaperVideoTranscodeSpec(
        floatingUiEnabled = floatingUiEnabled,
        topHeaderBottomPx = LauncherEmbeddedBoundsState.topHeaderBottomPx,
        bottomBarTopPx = LauncherEmbeddedBoundsState.bottomBarTopPx,
        screenHeightPx = screenHeightPx,
        fallbackTopPx = (LauncherAppConfigStore.topBarHeightDp(context) * density).roundToInt(),
        fallbackBottomPx = (LauncherAppConfigStore.bottomBarHeightDp(context) * density).roundToInt(),
        sourceWidthPx = sourceInfo?.width,
        sourceHeightPx = sourceInfo?.height,
    )
}

private fun readFormatInt(format: MediaFormat, key: String, defaultValue: Int = 0): Int {
    if (!format.containsKey(key)) return defaultValue
    return runCatching { format.getInteger(key) }.getOrDefault(defaultValue)
}

private fun readFormatFrameRate(format: MediaFormat): Float {
    if (!format.containsKey(MediaFormat.KEY_FRAME_RATE)) return 0f
    return runCatching { format.getFloat(MediaFormat.KEY_FRAME_RATE) }.recoverCatching {
        format.getInteger(MediaFormat.KEY_FRAME_RATE).toFloat()
    }.getOrDefault(0f)
}

internal fun probeWallpaperVideoSourceInfo(file: File): WallpaperVideoSourceInfo? {
    if (!file.isFile || file.length() <= 0L) return null
    val extractor = MediaExtractor()
    var rawWidth = 0
    var rawHeight = 0
    var rotation = 0
    var frameRate = 0f
    var isHdr = false
    try {
        extractor.setDataSource(file.absolutePath)
        for (index in 0 until extractor.trackCount) {
            val format = extractor.getTrackFormat(index)
            val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
            if (!mime.startsWith("video/")) continue
            rawWidth = readFormatInt(format, MediaFormat.KEY_WIDTH)
            rawHeight = readFormatInt(format, MediaFormat.KEY_HEIGHT)
            val cropLeft = readFormatInt(format, "crop-left", -1)
            val cropRight = readFormatInt(format, "crop-right", -1)
            val cropTop = readFormatInt(format, "crop-top", -1)
            val cropBottom = readFormatInt(format, "crop-bottom", -1)
            if (cropLeft >= 0 && cropRight >= cropLeft && cropTop >= 0 && cropBottom >= cropTop) {
                rawWidth = cropRight - cropLeft + 1
                rawHeight = cropBottom - cropTop + 1
            }
            rotation = readFormatInt(format, MediaFormat.KEY_ROTATION, 0)
            frameRate = readFormatFrameRate(format)
            val colorTransfer = readFormatInt(format, MediaFormat.KEY_COLOR_TRANSFER, -1)
            isHdr = colorTransfer == COLOR_TRANSFER_ST2084 || colorTransfer == COLOR_TRANSFER_HLG
            break
        }
    } catch (error: Exception) {
        Log.w(TAG, "MediaExtractor failed for ${file.name}", error)
    } finally {
        runCatching { extractor.release() }
    }

    if (rawWidth <= 0 || rawHeight <= 0 || rotation == 0 || frameRate <= 0f) {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(file.absolutePath)
            if (rawWidth <= 0 || rawHeight <= 0) {
                rawWidth = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                    ?.toIntOrNull() ?: rawWidth
                rawHeight = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                    ?.toIntOrNull() ?: rawHeight
            }
            if (rotation == 0) {
                rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
                    ?.toIntOrNull() ?: 0
            }
            if (frameRate <= 0f) {
                frameRate = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CAPTURE_FRAMERATE)
                    ?.toFloatOrNull() ?: 0f
            }
        } catch (error: Exception) {
            Log.w(TAG, "MediaMetadataRetriever failed for ${file.name}", error)
        } finally {
            runCatching { retriever.release() }
        }
    }

    val normalizedRotation = ((rotation % 360) + 360) % 360
    val displayWidth = if (normalizedRotation == 90 || normalizedRotation == 270) rawHeight else rawWidth
    val displayHeight = if (normalizedRotation == 90 || normalizedRotation == 270) rawWidth else rawHeight
    if (displayWidth <= 0 || displayHeight <= 0) return null

    return WallpaperVideoSourceInfo(
        width = displayWidth,
        height = displayHeight,
        frameRate = frameRate,
        isHdr = isHdr,
    )
}

@androidx.annotation.OptIn(UnstableApi::class)
internal fun createWallpaperVideoPresentation(
    spec: WallpaperVideoTranscodeSpec,
    sourceWidthPx: Int? = null,
    sourceHeightPx: Int? = null,
): Presentation? {
    if (spec.keepSourceResolution &&
        spec.targetWidthPx != null &&
        sourceWidthPx == spec.targetWidthPx &&
        sourceHeightPx == spec.targetHeightPx
    ) {
        return null
    }
    return if (spec.targetWidthPx != null) {
        Presentation.createForWidthAndHeight(
            spec.targetWidthPx,
            spec.targetHeightPx,
            Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP,
        )
    } else {
        Presentation.createForHeight(spec.targetHeightPx)
            .copyWithUnsetSideRoundedTo(2)
    }
}

@UnstableApi
private val SOFTWARE_FALLBACK_ENCODER_SELECTOR = EncoderSelector { mimeType ->
    val supportedEncoders = EncoderUtil.getSupportedEncoders(mimeType)
    val softwareEncoders = supportedEncoders.filter { encoderInfo ->
        !EncoderUtil.isHardwareAccelerated(encoderInfo, mimeType)
    }
    if (softwareEncoders.isNotEmpty()) {
        ImmutableList.copyOf(softwareEncoders)
    } else {
        supportedEncoders
    }
}

@UnstableApi
private data class TranscodeAttemptConfig(
    val name: String,
    val spec: WallpaperVideoTranscodeSpec,
    val capFrameRate: Boolean,
    val forceHdrToSdr: Boolean,
    val encoderFactory: Codec.EncoderFactory,
)

@androidx.annotation.OptIn(UnstableApi::class)
private suspend fun runSingleTranscodeAttempt(
    context: Context,
    inputFile: File,
    outputFile: File,
    sourceInfo: WallpaperVideoSourceInfo?,
    attempt: TranscodeAttemptConfig,
    onProgress: (Int) -> Unit,
): Boolean = suspendCancellableCoroutine { continuation ->
    check(Looper.myLooper() == Looper.getMainLooper()) { "Transformer must run on the main thread" }

    runCatching { outputFile.delete() }
    val handler = Handler(Looper.getMainLooper())
    val progressHolder = ProgressHolder()
    var transformer: Transformer? = null
    var terminal = false

    val progressPoller = object : Runnable {
        override fun run() {
            val activeTransformer = transformer ?: return
            if (terminal || !continuation.isActive) return
            if (activeTransformer.getProgress(progressHolder) == Transformer.PROGRESS_STATE_AVAILABLE) {
                onProgress(progressHolder.progress.coerceIn(0, 99))
            }
            handler.postDelayed(this, PROGRESS_POLL_INTERVAL_MS)
        }
    }

    fun finish(success: Boolean) {
        if (terminal) return
        terminal = true
        handler.removeCallbacks(progressPoller)
        if (continuation.isActive) continuation.resume(success)
    }

    try {
        val presentation = createWallpaperVideoPresentation(
            spec = attempt.spec,
            sourceWidthPx = sourceInfo?.width,
            sourceHeightPx = sourceInfo?.height,
        )
        val itemBuilder = EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(inputFile)))
            .setRemoveAudio(true)
        if (attempt.capFrameRate) {
            itemBuilder.setFrameRate(VIDEO_TARGET_FPS)
        }
        if (presentation != null) {
            itemBuilder.setEffects(Effects(emptyList(), listOf(presentation)))
        }
        val editedMediaItem = itemBuilder.build()

        val newTransformer = Transformer.Builder(context)
            .setVideoMimeType(MimeTypes.VIDEO_H264)
            .setEncoderFactory(attempt.encoderFactory)
            .addListener(
                object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, result: ExportResult) {
                        DclLogRecorder.log(
                            TAG,
                            "attempt=${attempt.name} completed size=${outputFile.length()}B",
                        )
                        finish(success = true)
                    }

                    override fun onError(
                        composition: Composition,
                        result: ExportResult,
                        exception: ExportException,
                    ) {
                        val msg = "attempt=${attempt.name} failed code=${exception.errorCodeName}(${exception.errorCode}) " +
                            "msg=${exception.message} cause=${exception.cause?.message}"
                        Log.w(TAG, msg, exception)
                        DclLogRecorder.log(TAG, msg)
                        runCatching { outputFile.delete() }
                        finish(success = false)
                    }
                },
            )
            .build()
        transformer = newTransformer
        continuation.invokeOnCancellation {
            handler.post {
                newTransformer.cancel()
                runCatching { outputFile.delete() }
            }
        }
        onProgress(0)
        DclLogRecorder.log(
            TAG,
            "start attempt=${attempt.name} target=${attempt.spec.targetWidthPx ?: "auto"}x${attempt.spec.targetHeightPx} " +
                "keepSource=${attempt.spec.keepSourceResolution} capFps=${attempt.capFrameRate} hdrToSdr=${attempt.forceHdrToSdr}",
        )
        if (attempt.forceHdrToSdr) {
            val composition = Composition.Builder(
                EditedMediaItemSequence.withVideoFrom(listOf(editedMediaItem)),
            )
                .setHdrMode(Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL)
                .build()
            newTransformer.start(composition, outputFile.absolutePath)
        } else {
            newTransformer.start(editedMediaItem, outputFile.absolutePath)
        }
        handler.postDelayed(progressPoller, PROGRESS_POLL_INTERVAL_MS)
    } catch (error: Exception) {
        val msg = "attempt=${attempt.name} start exception=${error.message}"
        Log.w(TAG, msg, error)
        DclLogRecorder.log(TAG, msg)
        runCatching { outputFile.delete() }
        finish(success = false)
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
internal suspend fun transcodeWallpaperVideo(
    context: Context,
    inputFile: File,
    outputFile: File,
    spec: WallpaperVideoTranscodeSpec,
    sourceInfo: WallpaperVideoSourceInfo? = null,
    onProgress: (Int) -> Unit,
): Boolean {
    check(Looper.myLooper() == Looper.getMainLooper()) { "Transformer must run on the main thread" }

    val safeVideoSettings = VideoEncoderSettings.Builder()
        .setEncoderPerformanceParameters(
            VideoEncoderSettings.RATE_UNSET,
            VideoEncoderSettings.RATE_UNSET,
        )
        .build()
    val primaryVideoSettings = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
        safeVideoSettings
    } else {
        VideoEncoderSettings.DEFAULT
    }
    val primaryEncoderFactory = DefaultEncoderFactory.Builder(context)
        .setRequestedVideoEncoderSettings(primaryVideoSettings)
        .setEnableFormatFallback(true)
        .build()
    val hardwareSafeEncoderFactory = DefaultEncoderFactory.Builder(context)
        .setRequestedVideoEncoderSettings(safeVideoSettings)
        .setEnableFormatFallback(true)
        .build()
    val softwareEncoderFactory = DefaultEncoderFactory.Builder(context)
        .setVideoEncoderSelector(SOFTWARE_FALLBACK_ENCODER_SELECTOR)
        .setRequestedVideoEncoderSettings(safeVideoSettings)
        .setEnableFormatFallback(true)
        .build()

    val safeSpec = buildSafeAlignedTranscodeSpec(
        spec = spec,
        sourceWidthPx = sourceInfo?.width,
        sourceHeightPx = sourceInfo?.height,
    )
    val shouldCapFrameRate = sourceInfo == null ||
        sourceInfo.frameRate <= 0f ||
        sourceInfo.frameRate > VIDEO_TARGET_FPS + 0.5f

    val attempts = listOf(
        TranscodeAttemptConfig(
            name = "primary",
            spec = spec,
            capFrameRate = shouldCapFrameRate,
            forceHdrToSdr = sourceInfo?.isHdr == true,
            encoderFactory = primaryEncoderFactory,
        ),
        TranscodeAttemptConfig(
            name = "hardware_safe",
            spec = safeSpec,
            capFrameRate = false,
            forceHdrToSdr = true,
            encoderFactory = hardwareSafeEncoderFactory,
        ),
        TranscodeAttemptConfig(
            name = "software_h264",
            spec = safeSpec,
            capFrameRate = false,
            forceHdrToSdr = true,
            encoderFactory = softwareEncoderFactory,
        ),
    )

    for (attempt in attempts) {
        if (runSingleTranscodeAttempt(context, inputFile, outputFile, sourceInfo, attempt, onProgress)) {
            return true
        }
    }
    return false
}

internal fun validateTranscodedWallpaperVideo(file: File): Boolean {
    if (!file.isFile || file.length() <= 0L) return false
    val extractor = MediaExtractor()
    try {
        extractor.setDataSource(file.absolutePath)
        var hasH264Video = false
        var videoTrackIndex = -1
        for (index in 0 until extractor.trackCount) {
            val format = extractor.getTrackFormat(index)
            val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
            if (mime.startsWith("audio/")) return false
            if (mime.startsWith("video/")) {
                if (hasH264Video || mime != MimeTypes.VIDEO_H264) return false
                if (readFormatInt(format, MediaFormat.KEY_WIDTH) <= 0 ||
                    readFormatInt(format, MediaFormat.KEY_HEIGHT) <= 0
                ) {
                    return false
                }
                hasH264Video = true
                videoTrackIndex = index
            }
        }
        if (!hasH264Video) return false
        extractor.selectTrack(videoTrackIndex)
        if (extractor.sampleSize <= 0) return false
    } catch (error: Exception) {
        Log.w(TAG, "Invalid exported video ${file.name}", error)
        DclLogRecorder.log(TAG, "validate failed extractor=${error.message}")
        return false
    } finally {
        runCatching { extractor.release() }
    }

    val retriever = MediaMetadataRetriever()
    return try {
        retriever.setDataSource(file.absolutePath)
        val frame = retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            ?: retriever.frameAtTime
        if (frame != null) {
            frame.recycle()
            true
        } else {
            val hasVideoMeta = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO)
            val valid = hasVideoMeta.equals("yes", ignoreCase = true)
            if (!valid) {
                DclLogRecorder.log(TAG, "validate failed retriever no frame and hasVideo=$hasVideoMeta")
            }
            valid
        }
    } catch (error: Exception) {
        Log.w(TAG, "Exported video is not decodable ${file.name}", error)
        DclLogRecorder.log(TAG, "validate failed retriever=${error.message}")
        false
    } finally {
        runCatching { retriever.release() }
    }
}
