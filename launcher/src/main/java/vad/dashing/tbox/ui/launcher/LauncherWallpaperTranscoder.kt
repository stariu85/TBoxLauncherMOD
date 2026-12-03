package vad.dashing.tbox.ui.launcher

import android.content.Context
import android.media.MediaCodecInfo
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
import kotlin.math.min
import kotlin.math.roundToInt

private const val TAG = "WallpaperTranscoder"
private const val PROGRESS_POLL_INTERVAL_MS = 250L
private const val COLOR_TRANSFER_ST2084 = 6
private const val COLOR_TRANSFER_HLG = 7
internal const val FLOATING_WALLPAPER_VIDEO_WIDTH_PX = 1920
internal const val FLOATING_WALLPAPER_VIDEO_HEIGHT_PX = 1080
internal const val WALLPAPER_VIDEO_MIN_BITRATE_BPS = 2_500_000
internal const val WALLPAPER_VIDEO_MAX_BITRATE_BPS = 8_000_000
internal const val WALLPAPER_DIRECT_H264_MAX_BITRATE_BPS = 10_000_000
private const val WALLPAPER_VIDEO_I_FRAME_INTERVAL_SEC = 1.0f

internal enum class WallpaperVideoCandidate {
    TRANSCODED,
    ORIGINAL,
}

internal data class WallpaperVideoSourceInfo(
    val width: Int,
    val height: Int,
    val frameRate: Float = 0f,
    val isHdr: Boolean = false,
    val mime: String = "",
    val bitrateBps: Int = 0,
    val isHighBitDepth: Boolean = false,
)

internal data class WallpaperVideoTranscodeSpec(
    val targetWidthPx: Int? = null,
    val targetHeightPx: Int,
    val keepSourceResolution: Boolean = false,
)

internal enum class WallpaperTranscodeEncoderKind {
    PRIMARY,
    HARDWARE_SAFE,
    SOFTWARE_H264,
}

internal data class WallpaperTranscodeAttemptSpec(
    val name: String,
    val spec: WallpaperVideoTranscodeSpec,
    val capFrameRate: Boolean,
    val forceHdrToSdr: Boolean,
    val forceReencode: Boolean,
    val encoderKind: WallpaperTranscodeEncoderKind,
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

internal fun computeWallpaperVideoTargetBitrateBps(
    widthPx: Int?,
    heightPx: Int,
): Int {
    val safeHeight = heightPx.coerceAtLeast(2)
    val safeWidth = widthPx?.coerceAtLeast(2)
        ?: ((safeHeight * 16.0) / 9.0).roundToInt().coerceAtMost(FLOATING_WALLPAPER_VIDEO_WIDTH_PX)
    val referencePixels =
        FLOATING_WALLPAPER_VIDEO_WIDTH_PX.toDouble() * FLOATING_WALLPAPER_VIDEO_HEIGHT_PX.toDouble()
    val targetPixels = safeWidth.toDouble() * safeHeight.toDouble()
    val scaled = (WALLPAPER_VIDEO_MAX_BITRATE_BPS.toDouble() * (targetPixels / referencePixels)).roundToInt()
    return scaled.coerceIn(WALLPAPER_VIDEO_MIN_BITRATE_BPS, WALLPAPER_VIDEO_MAX_BITRATE_BPS)
}

internal fun shouldForceWallpaperVideoReencode(sourceInfo: WallpaperVideoSourceInfo?): Boolean {
    if (sourceInfo == null) return true
    if (sourceInfo.mime != MimeTypes.VIDEO_H264) return true
    if (sourceInfo.isHdr || sourceInfo.isHighBitDepth) return true
    if (sourceInfo.frameRate <= 0f || sourceInfo.frameRate > VIDEO_TARGET_FPS + 0.5f) return true
    if (sourceInfo.bitrateBps <= 0 || sourceInfo.bitrateBps > WALLPAPER_DIRECT_H264_MAX_BITRATE_BPS) return true
    return false
}

internal fun buildSafeAlignedTranscodeSpec(
    spec: WallpaperVideoTranscodeSpec,
    sourceWidthPx: Int? = null,
    sourceHeightPx: Int? = null,
): WallpaperVideoTranscodeSpec {
    val targetWidth = spec.targetWidthPx
    if (targetWidth != null) {
        val scale = min(
            1.0,
            min(
                FLOATING_WALLPAPER_VIDEO_WIDTH_PX.toDouble() / targetWidth.coerceAtLeast(1).toDouble(),
                FLOATING_WALLPAPER_VIDEO_HEIGHT_PX.toDouble() / spec.targetHeightPx.coerceAtLeast(1).toDouble(),
            ),
        )
        val alignedW = alignWallpaperDimensionDownMultiple((targetWidth * scale).roundToInt(), 16)
            .coerceAtMost(FLOATING_WALLPAPER_VIDEO_WIDTH_PX)
        val alignedH = alignWallpaperDimensionDownMultiple((spec.targetHeightPx * scale).roundToInt(), 16)
            .coerceAtMost(alignWallpaperDimensionDownMultiple(FLOATING_WALLPAPER_VIDEO_HEIGHT_PX, 16))
        val keepsSource = sourceWidthPx == alignedW && sourceHeightPx == alignedH
        return WallpaperVideoTranscodeSpec(
            targetWidthPx = alignedW,
            targetHeightPx = alignedH,
            keepSourceResolution = keepsSource,
        )
    }
    return WallpaperVideoTranscodeSpec(
        targetWidthPx = null,
        targetHeightPx = alignWallpaperDimensionDownMultiple(
            spec.targetHeightPx.coerceAtMost(FLOATING_WALLPAPER_VIDEO_HEIGHT_PX),
            16,
        ),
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

/**
 * Resolves a single universal target resolution (fitting inside 1920x1080 without upscaling)
 * so transcoded video wallpapers work identically and at full sharpness across both Classic
 * and Modern interface styles as well as Light and Dark themes.
 */
@Suppress("UNUSED_PARAMETER")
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
    val srcW = sourceWidthPx?.takeIf { it > 0 }
    val srcH = sourceHeightPx?.takeIf { it > 0 }
    if (srcW == null || srcH == null) {
        return WallpaperVideoTranscodeSpec(
            targetWidthPx = FLOATING_WALLPAPER_VIDEO_WIDTH_PX,
            targetHeightPx = FLOATING_WALLPAPER_VIDEO_HEIGHT_PX,
            keepSourceResolution = false,
        )
    }
    if (srcW <= FLOATING_WALLPAPER_VIDEO_WIDTH_PX && srcH <= FLOATING_WALLPAPER_VIDEO_HEIGHT_PX) {
        val alignedW = alignWallpaperDimensionEven(srcW)
        val alignedH = alignWallpaperDimensionEven(srcH)
        return WallpaperVideoTranscodeSpec(
            targetWidthPx = alignedW,
            targetHeightPx = alignedH,
            keepSourceResolution = alignedW == srcW && alignedH == srcH,
        )
    }
    val scale = min(
        FLOATING_WALLPAPER_VIDEO_WIDTH_PX.toDouble() / srcW.toDouble(),
        FLOATING_WALLPAPER_VIDEO_HEIGHT_PX.toDouble() / srcH.toDouble(),
    )
    val targetW = alignWallpaperDimensionNearestEven(srcW * scale)
        .coerceAtMost(FLOATING_WALLPAPER_VIDEO_WIDTH_PX)
    val targetH = alignWallpaperDimensionNearestEven(srcH * scale)
        .coerceAtMost(FLOATING_WALLPAPER_VIDEO_HEIGHT_PX)
    return WallpaperVideoTranscodeSpec(
        targetWidthPx = targetW,
        targetHeightPx = targetH,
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

internal fun buildWallpaperTranscodeAttemptPlan(
    spec: WallpaperVideoTranscodeSpec,
    sourceInfo: WallpaperVideoSourceInfo? = null,
): List<WallpaperTranscodeAttemptSpec> {
    val safeSpec = buildSafeAlignedTranscodeSpec(
        spec = spec,
        sourceWidthPx = sourceInfo?.width,
        sourceHeightPx = sourceInfo?.height,
    )
    val shouldCapFrameRate = sourceInfo == null ||
        sourceInfo.frameRate <= 0f ||
        sourceInfo.frameRate > VIDEO_TARGET_FPS + 0.5f
    val forceReencode = shouldForceWallpaperVideoReencode(sourceInfo)

    return buildList {
        add(
            WallpaperTranscodeAttemptSpec(
                name = "primary",
                spec = spec,
                capFrameRate = shouldCapFrameRate,
                forceHdrToSdr = true,
                forceReencode = forceReencode,
                encoderKind = WallpaperTranscodeEncoderKind.PRIMARY,
            ),
        )
        add(
            WallpaperTranscodeAttemptSpec(
                name = "hardware_safe",
                spec = safeSpec,
                capFrameRate = shouldCapFrameRate,
                forceHdrToSdr = true,
                forceReencode = true,
                encoderKind = WallpaperTranscodeEncoderKind.HARDWARE_SAFE,
            ),
        )
        if (shouldCapFrameRate) {
            add(
                WallpaperTranscodeAttemptSpec(
                    name = "hardware_safe_nocap",
                    spec = safeSpec,
                    capFrameRate = false,
                    forceHdrToSdr = true,
                    forceReencode = true,
                    encoderKind = WallpaperTranscodeEncoderKind.HARDWARE_SAFE,
                ),
            )
        }
        add(
            WallpaperTranscodeAttemptSpec(
                name = "software_h264",
                spec = safeSpec,
                capFrameRate = shouldCapFrameRate,
                forceHdrToSdr = true,
                forceReencode = true,
                encoderKind = WallpaperTranscodeEncoderKind.SOFTWARE_H264,
            ),
        )
        if (shouldCapFrameRate) {
            add(
                WallpaperTranscodeAttemptSpec(
                    name = "software_h264_nocap",
                    spec = safeSpec,
                    capFrameRate = false,
                    forceHdrToSdr = true,
                    forceReencode = true,
                    encoderKind = WallpaperTranscodeEncoderKind.SOFTWARE_H264,
                ),
            )
        }
    }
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

private fun isHighBitDepthAvcProfile(profile: Int): Boolean {
    return profile == MediaCodecInfo.CodecProfileLevel.AVCProfileHigh10 ||
        profile == MediaCodecInfo.CodecProfileLevel.AVCProfileHigh422 ||
        profile == MediaCodecInfo.CodecProfileLevel.AVCProfileHigh444
}

internal fun probeWallpaperVideoSourceInfo(file: File): WallpaperVideoSourceInfo? {
    if (!file.isFile || file.length() <= 0L) return null
    val extractor = MediaExtractor()
    var rawWidth = 0
    var rawHeight = 0
    var rotation = 0
    var frameRate = 0f
    var isHdr = false
    var videoMime = ""
    var bitrateBps = 0
    var isHighBitDepth = false
    try {
        extractor.setDataSource(file.absolutePath)
        for (index in 0 until extractor.trackCount) {
            val format = extractor.getTrackFormat(index)
            val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
            if (!mime.startsWith("video/")) continue
            videoMime = mime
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
            bitrateBps = readFormatInt(format, MediaFormat.KEY_BIT_RATE, 0)
            val colorTransfer = readFormatInt(format, MediaFormat.KEY_COLOR_TRANSFER, -1)
            isHdr = colorTransfer == COLOR_TRANSFER_ST2084 || colorTransfer == COLOR_TRANSFER_HLG
            val profile = readFormatInt(format, MediaFormat.KEY_PROFILE, -1)
            if (mime == MimeTypes.VIDEO_H264 && isHighBitDepthAvcProfile(profile)) {
                isHighBitDepth = true
            }
            break
        }
    } catch (error: Exception) {
        Log.w(TAG, "MediaExtractor failed for ${file.name}", error)
    } finally {
        runCatching { extractor.release() }
    }

    if (rawWidth <= 0 || rawHeight <= 0 || rotation == 0 || frameRate <= 0f || bitrateBps <= 0) {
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
            if (bitrateBps <= 0) {
                bitrateBps = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)
                    ?.toIntOrNull() ?: 0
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
        mime = videoMime,
        bitrateBps = bitrateBps,
        isHighBitDepth = isHighBitDepth,
    )
}

@androidx.annotation.OptIn(UnstableApi::class)
internal fun createWallpaperVideoPresentation(
    spec: WallpaperVideoTranscodeSpec,
    sourceWidthPx: Int? = null,
    sourceHeightPx: Int? = null,
    forceReencode: Boolean = false,
): Presentation? {
    if (!forceReencode &&
        spec.keepSourceResolution &&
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

@androidx.annotation.OptIn(UnstableApi::class)
private suspend fun runSingleTranscodeAttempt(
    context: Context,
    inputFile: File,
    outputFile: File,
    sourceInfo: WallpaperVideoSourceInfo?,
    attempt: WallpaperTranscodeAttemptSpec,
    encoderFactory: Codec.EncoderFactory,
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
            forceReencode = attempt.forceReencode,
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
            .setEncoderFactory(encoderFactory)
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
                "keepSource=${attempt.spec.keepSourceResolution} forceReencode=${attempt.forceReencode} " +
                "capFps=${attempt.capFrameRate} hdrToSdr=${attempt.forceHdrToSdr}",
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

    val targetBitrateBps = computeWallpaperVideoTargetBitrateBps(spec.targetWidthPx, spec.targetHeightPx)
    val primarySettingsBuilder = VideoEncoderSettings.Builder()
        .setBitrate(targetBitrateBps)
        .setiFrameIntervalSeconds(WALLPAPER_VIDEO_I_FRAME_INTERVAL_SEC)
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
        primarySettingsBuilder.setEncoderPerformanceParameters(
            VideoEncoderSettings.RATE_UNSET,
            VideoEncoderSettings.RATE_UNSET,
        )
    }
    val primaryVideoSettings = primarySettingsBuilder.build()

    val safeVideoSettings = VideoEncoderSettings.Builder()
        .setiFrameIntervalSeconds(WALLPAPER_VIDEO_I_FRAME_INTERVAL_SEC)
        .setEncoderPerformanceParameters(
            VideoEncoderSettings.RATE_UNSET,
            VideoEncoderSettings.RATE_UNSET,
        )
        .build()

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

    val attempts = buildWallpaperTranscodeAttemptPlan(spec = spec, sourceInfo = sourceInfo)
    for (attempt in attempts) {
        val encoderFactory = when (attempt.encoderKind) {
            WallpaperTranscodeEncoderKind.PRIMARY -> primaryEncoderFactory
            WallpaperTranscodeEncoderKind.HARDWARE_SAFE -> hardwareSafeEncoderFactory
            WallpaperTranscodeEncoderKind.SOFTWARE_H264 -> softwareEncoderFactory
        }
        if (runSingleTranscodeAttempt(context, inputFile, outputFile, sourceInfo, attempt, encoderFactory, onProgress)) {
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
