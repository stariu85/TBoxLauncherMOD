package vad.dashing.tbox.ui.launcher

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.PixelFormat
import android.graphics.SurfaceTexture
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import android.media.MediaCodec
import android.media.MediaMetadataRetriever
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Gravity
import android.view.PixelCopy
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.TextureView
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.core.graphics.scale
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import vad.dashing.tbox.LauncherHomeActivityHolder
import vad.dashing.tbox.LauncherWindowState
import vad.dashing.tbox.toOwnedImageBitmap
import java.io.File
import java.util.concurrent.Executors
import kotlin.coroutines.resume
import kotlin.math.roundToInt

private const val TAG = "LauncherLiveWallpaper"
private const val WALLPAPER_MAX_DIM_PX = 1920
private const val WEBP_HEADER_SCAN_BYTES = 128
private const val MAX_ANIMATED_PAUSE_SAMPLE_DIM = 160
private val liveAmbilightPixelCopyHandler: Handler by lazy { Handler(Looper.getMainLooper()) }

/**
 * Reused per sampler coroutine to avoid allocating a result wrapper every Ambilight tick.
 * [framePixels] points into [LiveAmbilightWorkspace] and must be committed before the next tick.
 */
private class LiveAmbilightSampleResult {
    var viewAspect: Float = 1f
    var frameChanged: Boolean = false
    var data: WallpaperAmbilightData? = null
    var framePixels: IntArray? = null
}

internal object LauncherDesktopWallpaperReadiness {
    private val _isReady = MutableStateFlow(false)
    val isReady: StateFlow<Boolean> = _isReady.asStateFlow()

    fun markNotReady() {
        _isReady.value = false
    }

    fun markReady() {
        _isReady.value = true
        LauncherHomeSnapshotHolder.onWallpaperReady()
    }
}

private val VIDEO_EXTENSIONS = setOf("mp4", "m4v", "webm", "mkv", "3gp", "mov")

internal enum class WallpaperMediaType {
    STATIC_IMAGE,
    ANIMATED_IMAGE,
    VIDEO,
}

internal data class VideoTransformScale(
    val scaleX: Float,
    val scaleY: Float,
)

internal data class DrawableMatrixParams(
    val scaleX: Float,
    val scaleY: Float,
    val translateX: Float,
    val translateY: Float,
)

/**
 * Pure media-type detection from path/extension, optional MIME type, and optional header bytes.
 */
internal fun detectWallpaperMediaType(
    filePath: String,
    mimeType: String? = null,
    headerBytes: ByteArray? = null,
): WallpaperMediaType {
    val cleanMime = mimeType?.trim()?.lowercase().orEmpty()
    if (cleanMime.startsWith("video/")) return WallpaperMediaType.VIDEO
    if (cleanMime == "image/gif") return WallpaperMediaType.ANIMATED_IMAGE
    if (cleanMime == "image/webp") {
        return if (isAnimatedWebpHeader(headerBytes)) {
            WallpaperMediaType.ANIMATED_IMAGE
        } else {
            WallpaperMediaType.STATIC_IMAGE
        }
    }

    val ext = filePath.substringAfterLast('.', "").lowercase()
    return when {
        ext in VIDEO_EXTENSIONS -> WallpaperMediaType.VIDEO
        ext == "gif" -> WallpaperMediaType.ANIMATED_IMAGE
        ext == "webp" -> {
            if (isAnimatedWebpHeader(headerBytes)) {
                WallpaperMediaType.ANIMATED_IMAGE
            } else {
                WallpaperMediaType.STATIC_IMAGE
            }
        }
        else -> WallpaperMediaType.STATIC_IMAGE
    }
}

/**
 * Inspects file extension and (for `.webp`) reads the first 128 bytes to check for animation chunks.
 */
internal fun detectWallpaperMediaTypeFromPath(filePath: String): WallpaperMediaType {
    if (filePath.isBlank()) return WallpaperMediaType.STATIC_IMAGE
    val ext = filePath.substringAfterLast('.', "").lowercase()
    if (ext != "webp") {
        return detectWallpaperMediaType(filePath)
    }
    val header = runCatching {
        val file = File(filePath)
        if (!file.isFile || file.length() <= 0L) return@runCatching null
        val buf = ByteArray(WEBP_HEADER_SCAN_BYTES)
        file.inputStream().use { input ->
            val read = input.read(buf)
            if (read > 0) buf.copyOf(read) else null
        }
    }.getOrNull()
    return detectWallpaperMediaType(filePath, headerBytes = header)
}

/**
 * Detects animated WebP containers per RFC 9649 (RIFF/WEBP + VP8X animation flag or ANIM chunk).
 */
internal fun isAnimatedWebpHeader(bytes: ByteArray?): Boolean {
    if (bytes == null || bytes.size < 16) return false
    val isRiff = bytes[0] == 'R'.code.toByte() &&
        bytes[1] == 'I'.code.toByte() &&
        bytes[2] == 'F'.code.toByte() &&
        bytes[3] == 'F'.code.toByte()
    val isWebp = bytes[8] == 'W'.code.toByte() &&
        bytes[9] == 'E'.code.toByte() &&
        bytes[10] == 'B'.code.toByte() &&
        bytes[11] == 'P'.code.toByte()
    if (!isRiff || !isWebp) return false

    // Check VP8X extended header animation bit (bit 1 = 0x02 at offset 20)
    if (bytes.size >= 21 &&
        bytes[12] == 'V'.code.toByte() &&
        bytes[13] == 'P'.code.toByte() &&
        bytes[14] == '8'.code.toByte() &&
        bytes[15] == 'X'.code.toByte()
    ) {
        if ((bytes[20].toInt() and 0x02) != 0) return true
    }

    // Fallback scan for "ANIM" fourCC in header buffer
    for (i in 12..bytes.size - 4) {
        if (bytes[i] == 'A'.code.toByte() &&
            bytes[i + 1] == 'N'.code.toByte() &&
            bytes[i + 2] == 'I'.code.toByte() &&
            bytes[i + 3] == 'M'.code.toByte()
        ) {
            return true
        }
    }
    return false
}

/**
 * Smart pause predicate for live wallpapers on Android 9 head units.
 *
 * Uses [isActivityStarted] (onStart/onStop) rather than onResume so that live wallpapers still play
 * reliably on Android 9 in all Home button modes — including off-screen freeform hiding
 * (`dclwm minimize` to 2000,2000), fullscreen windowing-mode switching, and moveTaskToBack,
 * where a background freeform stack may keep HOME in STARTED instead of RESUMED.
 *
 * Returns `true` whenever a foreign app, settings screen/overlay, top shade, or camera (AVM/Camd)
 * is active, or the home activity is stopped / not yet drawn — releasing hardware video decoders
 * and stopping animation loops to keep 100% GPU/MediaCodec headroom free.
 */
internal fun shouldPauseLiveWallpaper(
    isFirstDrawComplete: Boolean,
    isActivityStarted: Boolean,
    isWindowFocused: Boolean,
    hiddenForExternalApp: Boolean,
    hasVisibleVirtualDisplays: Boolean = false,
    activeAppPackage: String?,
    isActiveAppFullscreen: Boolean,
    isTopShadeOpen: Boolean,
    isVehicleSettingsOpen: Boolean,
    isVehicleSettingsOverlayShowing: Boolean,
    isVehicleSettingsActivityOpen: Boolean = false,
    isQuickSettingsOpen: Boolean,
    isAvmActive: Boolean,
    isCamdCameraActive: Boolean,
    freeWindowDesktopActive: Boolean = false,
): Boolean = !shouldAnimateRightPanel(
    isFirstDrawComplete = isFirstDrawComplete,
    isActivityStarted = isActivityStarted,
    isWindowFocused = isWindowFocused,
    hiddenForExternalApp = hiddenForExternalApp,
    hasVisibleVirtualDisplays = hasVisibleVirtualDisplays,
    activeAppPackage = activeAppPackage,
    isActiveAppFullscreen = isActiveAppFullscreen,
    isTopShadeOpen = isTopShadeOpen,
    isVehicleSettingsOpen = isVehicleSettingsOpen,
    isVehicleSettingsOverlayShowing = isVehicleSettingsOverlayShowing,
    isVehicleSettingsActivityOpen = isVehicleSettingsActivityOpen,
    isQuickSettingsOpen = isQuickSettingsOpen,
    isAvmActive = isAvmActive,
    isCamdCameraActive = isCamdCameraActive,
    freeWindowDesktopActive = freeWindowDesktopActive,
)

/**
 * Computes TextureView post-stretch scale factors around the view center to match [WallpaperScaleMode].
 * Note: TextureView's identity transform stretches the video to fill (viewWidth x viewHeight).
 */
internal fun computeVideoTransformScale(
    viewWidth: Int,
    viewHeight: Int,
    videoWidth: Int,
    videoHeight: Int,
    scaleMode: WallpaperScaleMode,
): VideoTransformScale {
    if (viewWidth <= 0 || viewHeight <= 0 || videoWidth <= 0 || videoHeight <= 0) {
        return VideoTransformScale(1f, 1f)
    }
    val viewAspect = viewWidth.toFloat() / viewHeight.toFloat()
    val videoAspect = videoWidth.toFloat() / videoHeight.toFloat()
    return when (scaleMode) {
        WallpaperScaleMode.FILL_BOUNDS -> VideoTransformScale(1f, 1f)
        WallpaperScaleMode.FILL_HEIGHT -> VideoTransformScale(
            scaleX = videoAspect / viewAspect,
            scaleY = 1f,
        )
        WallpaperScaleMode.FILL_WIDTH -> VideoTransformScale(
            scaleX = 1f,
            scaleY = viewAspect / videoAspect,
        )
        WallpaperScaleMode.FILL_CROP -> when (
            resolveFloatingWallpaperScaleModeForDimensions(
                videoWidth = videoWidth,
                videoHeight = videoHeight,
                screenWidth = viewWidth,
                screenHeight = viewHeight,
            )
        ) {
            WallpaperScaleMode.FILL_HEIGHT -> VideoTransformScale(
                scaleX = videoAspect / viewAspect,
                scaleY = 1f,
            )
            else -> VideoTransformScale(
                scaleX = 1f,
                scaleY = viewAspect / videoAspect,
            )
        }
    }
}

internal data class SurfaceViewVideoLayout(
    val widthPx: Int,
    val heightPx: Int,
    val videoScalingMode: Int,
)

/**
 * Computes centered [SurfaceView] bounds (always <= container bounds so Android 9 API 28
 * SurfaceFlinger layers never bleed outside their container) and the [MediaCodec] hardware
 * scaling mode needed to match [WallpaperScaleMode].
 */
internal fun computeSurfaceViewVideoLayout(
    containerWidth: Int,
    containerHeight: Int,
    videoWidth: Int,
    videoHeight: Int,
    scaleMode: WallpaperScaleMode,
): SurfaceViewVideoLayout {
    val safeW = containerWidth.coerceAtLeast(0)
    val safeH = containerHeight.coerceAtLeast(0)
    if (safeW <= 0 || safeH <= 0) {
        return SurfaceViewVideoLayout(
            widthPx = safeW,
            heightPx = safeH,
            videoScalingMode = MediaCodec.VIDEO_SCALING_MODE_SCALE_TO_FIT,
        )
    }
    return when (scaleMode) {
        WallpaperScaleMode.FILL_BOUNDS -> SurfaceViewVideoLayout(
            widthPx = safeW,
            heightPx = safeH,
            videoScalingMode = MediaCodec.VIDEO_SCALING_MODE_SCALE_TO_FIT,
        )
        WallpaperScaleMode.FILL_CROP -> SurfaceViewVideoLayout(
            widthPx = safeW,
            heightPx = safeH,
            videoScalingMode = MediaCodec.VIDEO_SCALING_MODE_SCALE_TO_FIT_WITH_CROPPING,
        )
        WallpaperScaleMode.FILL_HEIGHT -> if (videoWidth <= 0 || videoHeight <= 0) {
            SurfaceViewVideoLayout(
                widthPx = safeW,
                heightPx = safeH,
                videoScalingMode = MediaCodec.VIDEO_SCALING_MODE_SCALE_TO_FIT_WITH_CROPPING,
            )
        } else {
            val viewAspect = safeW.toFloat() / safeH.toFloat()
            val videoAspect = videoWidth.toFloat() / videoHeight.toFloat()
            if (videoAspect >= viewAspect - 0.001f) {
                SurfaceViewVideoLayout(
                    widthPx = safeW,
                    heightPx = safeH,
                    videoScalingMode = MediaCodec.VIDEO_SCALING_MODE_SCALE_TO_FIT_WITH_CROPPING,
                )
            } else {
                val targetW = (safeH * videoAspect).roundToInt().coerceIn(1, safeW)
                SurfaceViewVideoLayout(
                    widthPx = targetW,
                    heightPx = safeH,
                    videoScalingMode = MediaCodec.VIDEO_SCALING_MODE_SCALE_TO_FIT,
                )
            }
        }
        WallpaperScaleMode.FILL_WIDTH -> if (videoWidth <= 0 || videoHeight <= 0) {
            SurfaceViewVideoLayout(
                widthPx = safeW,
                heightPx = safeH,
                videoScalingMode = MediaCodec.VIDEO_SCALING_MODE_SCALE_TO_FIT_WITH_CROPPING,
            )
        } else {
            val viewAspect = safeW.toFloat() / safeH.toFloat()
            val videoAspect = videoWidth.toFloat() / videoHeight.toFloat()
            if (videoAspect <= viewAspect + 0.001f) {
                SurfaceViewVideoLayout(
                    widthPx = safeW,
                    heightPx = safeH,
                    videoScalingMode = MediaCodec.VIDEO_SCALING_MODE_SCALE_TO_FIT_WITH_CROPPING,
                )
            } else {
                val targetH = (safeW / videoAspect).roundToInt().coerceIn(1, safeH)
                SurfaceViewVideoLayout(
                    widthPx = safeW,
                    heightPx = targetH,
                    videoScalingMode = MediaCodec.VIDEO_SCALING_MODE_SCALE_TO_FIT,
                )
            }
        }
    }
}

/**
 * Computes ImageView [ImageView.ScaleType.MATRIX] transform parameters to match [WallpaperScaleMode].
 */
internal fun computeDrawableMatrixParams(
    viewWidth: Int,
    viewHeight: Int,
    drawableWidth: Int,
    drawableHeight: Int,
    scaleMode: WallpaperScaleMode,
): DrawableMatrixParams {
    if (viewWidth <= 0 || viewHeight <= 0 || drawableWidth <= 0 || drawableHeight <= 0) {
        return DrawableMatrixParams(1f, 1f, 0f, 0f)
    }
    return when (scaleMode) {
        WallpaperScaleMode.FILL_BOUNDS -> DrawableMatrixParams(
            scaleX = viewWidth.toFloat() / drawableWidth.toFloat(),
            scaleY = viewHeight.toFloat() / drawableHeight.toFloat(),
            translateX = 0f,
            translateY = 0f,
        )
        WallpaperScaleMode.FILL_HEIGHT -> {
            val scale = viewHeight.toFloat() / drawableHeight.toFloat()
            val scaledW = drawableWidth * scale
            DrawableMatrixParams(
                scaleX = scale,
                scaleY = scale,
                translateX = (viewWidth - scaledW) / 2f,
                translateY = 0f,
            )
        }
        WallpaperScaleMode.FILL_WIDTH -> {
            val scale = viewWidth.toFloat() / drawableWidth.toFloat()
            val scaledH = drawableHeight * scale
            DrawableMatrixParams(
                scaleX = scale,
                scaleY = scale,
                translateX = 0f,
                translateY = (viewHeight - scaledH) / 2f,
            )
        }
        WallpaperScaleMode.FILL_CROP -> {
            val scale = maxOf(
                viewWidth.toFloat() / drawableWidth.toFloat(),
                viewHeight.toFloat() / drawableHeight.toFloat(),
            )
            val scaledW = drawableWidth * scale
            val scaledH = drawableHeight * scale
            DrawableMatrixParams(
                scaleX = scale,
                scaleY = scale,
                translateX = (viewWidth - scaledW) / 2f,
                translateY = (viewHeight - scaledH) / 2f,
            )
        }
    }
}

internal object LiveWallpaperPosterCache {
    private const val MAX_ENTRIES = 4
    private val cache = object : LinkedHashMap<String, ImageBitmap>(MAX_ENTRIES, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ImageBitmap>?): Boolean {
            return size > MAX_ENTRIES
        }
    }

    private fun keyFor(file: File): String = "${file.absolutePath}|${file.lastModified()}|${file.length()}"

    @Synchronized
    fun get(file: File): ImageBitmap? {
        if (!file.isFile) return null
        return cache[keyFor(file)]
    }

    @Synchronized
    fun put(file: File, bitmap: ImageBitmap) {
        cache[keyFor(file)] = bitmap
    }

    @Synchronized
    fun invalidatePath(path: String) {
        if (path.isBlank()) return
        val prefix = "$path|"
        val it = cache.entries.iterator()
        while (it.hasNext()) {
            if (it.next().key.startsWith(prefix)) {
                it.remove()
            }
        }
        WallpaperAmbilightCache.invalidatePath(path)
    }
}

internal fun extractVideoPosterBitmap(file: File): ImageBitmap? {
    if (!file.isFile || file.length() <= 0L) return null
    LiveWallpaperPosterCache.get(file)?.let { return it }

    val retriever = MediaMetadataRetriever()
    return try {
        retriever.setDataSource(file.absolutePath)
        val rawFrame = retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            ?: retriever.frameAtTime
            ?: return null

        val maxDim = WALLPAPER_MAX_DIM_PX
        val finalBitmap = if (rawFrame.width > maxDim || rawFrame.height > maxDim) {
            val scale = minOf(maxDim.toFloat() / rawFrame.width, maxDim.toFloat() / rawFrame.height)
            val targetW = (rawFrame.width * scale).toInt().coerceAtLeast(1)
            val targetH = (rawFrame.height * scale).toInt().coerceAtLeast(1)
            val scaled = rawFrame.scale(targetW, targetH)
            if (scaled !== rawFrame) {
                rawFrame.recycle()
            }
            scaled
        } else {
            rawFrame
        }
        val imageBitmap = finalBitmap.toOwnedImageBitmap() ?: return null
        LiveWallpaperPosterCache.put(file, imageBitmap)
        imageBitmap
    } catch (e: Exception) {
        Log.w(TAG, "Failed to extract video poster frame for ${file.name}", e)
        null
    } finally {
        runCatching { retriever.release() }
    }
}

private val videoReleaseExecutor = Executors.newSingleThreadExecutor { runnable ->
    Thread(
        {
            LauncherCpuAffinity.applyOptionalServiceBackgroundAffinityOnCurrentThread("LiveWallpaperRelease")
            runnable.run()
        },
        "LiveWallpaperRelease",
    ).apply { isDaemon = true }
}

@Volatile
private var pendingVideoReleaseFuture: java.util.concurrent.Future<*>? = null

/**
 * Renders video through a 30 FPS-capped decoder while retaining [TextureView] ambilight capture.
 * Decoder shutdown is requested immediately on pause; codec cleanup runs off the main thread.
 */
private class LiveVideoWallpaperController(
    private val textureView: TextureView,
    private val onFirstFrameRendered: (Boolean) -> Unit,
    private val onPlaybackError: () -> Unit,
) : TextureView.SurfaceTextureListener {

    private var filePath: String = ""
    private var wallpaperRevision: Int = 0
    private var scaleMode: WallpaperScaleMode = WallpaperScaleMode.FILL_HEIGHT
    private var paused: Boolean = true
    private var destroyed: Boolean = false

    private var surfaceTexture: SurfaceTexture? = null
    private var activeSurface: Surface? = null
    private var videoPlayer: FrameCappedVideoPlayer? = null
    private var isPrepared: Boolean = false
    private var hasReportedFirstFrame: Boolean = false

    private var lastPositionMs: Int = 0
    private var videoWidth: Int = 0
    private var videoHeight: Int = 0
    private var viewWidth: Int = 0
    private var viewHeight: Int = 0
    private var frameMetricStartNs: Long = 0L
    private var frameMetricCount: Int = 0

    init {
        textureView.surfaceTextureListener = this
        if (textureView.isAvailable) {
            surfaceTexture = textureView.surfaceTexture
            viewWidth = textureView.width
            viewHeight = textureView.height
        }
    }

    fun update(
        newFilePath: String,
        newWallpaperRevision: Int,
        newScaleMode: WallpaperScaleMode,
        newPaused: Boolean,
    ) {
        if (destroyed) return
        val fileChanged = newFilePath != filePath || newWallpaperRevision != wallpaperRevision
        val scaleChanged = newScaleMode != scaleMode
        val pauseChanged = newPaused != paused

        if (fileChanged) {
            releasePlayer(savePosition = false)
            filePath = newFilePath
            wallpaperRevision = newWallpaperRevision
            lastPositionMs = 0
            videoWidth = 0
            videoHeight = 0
        }
        if (scaleChanged) {
            scaleMode = newScaleMode
            applyTransform()
        }
        paused = newPaused
        if (pauseChanged || fileChanged) {
            vad.dashing.tbox.DclLogRecorder.log(
                "LiveWallpaper",
                "VIDEO_STATE paused=$paused pauseChanged=$pauseChanged fileChanged=$fileChanged " +
                    "playerPresent=${videoPlayer != null} positionMs=$lastPositionMs",
            )
        }

        if (paused) {
            if (videoPlayer != null) {
                if (pauseChanged) {
                    Log.d(TAG, "Smart pause -> releasing video decoder at pos=${lastPositionMs}ms")
                }
                releasePlayer(savePosition = true)
            }
        } else {
            if (videoPlayer == null && surfaceTexture != null && filePath.isNotBlank()) {
                startPlayer()
            }
        }
    }

    fun currentPlaybackPositionMs(): Long {
        val player = videoPlayer ?: return lastPositionMs.toLong()
        if (!isPrepared) return lastPositionMs.toLong()
        return player.currentPositionMs.toLong()
    }

    fun currentVideoDimensions(): Pair<Int, Int> = videoWidth to videoHeight

    fun destroy() {
        destroyed = true
        textureView.surfaceTextureListener = null
        releasePlayer(savePosition = false)
        surfaceTexture = null
    }

    override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
        surfaceTexture = surface
        viewWidth = width
        viewHeight = height
        applyTransform()
        if (!destroyed && !paused && videoPlayer == null && filePath.isNotBlank()) {
            startPlayer()
        }
    }

    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {
        viewWidth = width
        viewHeight = height
        applyTransform()
    }

    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
        releasePlayer(savePosition = true)
        if (surfaceTexture === surface) {
            surfaceTexture = null
        }
        return true
    }

    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) {
        recordVideoFrame()
        if (!hasReportedFirstFrame && isPrepared && !paused && videoPlayer?.isPrepared == true) {
            hasReportedFirstFrame = true
            onFirstFrameRendered(true)
        }
    }

    private fun recordVideoFrame() {
        if (!vad.dashing.tbox.DclLogRecorder.isLoggingActive()) {
            frameMetricStartNs = 0L
            frameMetricCount = 0
            return
        }
        val nowNs = System.nanoTime()
        if (frameMetricStartNs == 0L) {
            frameMetricStartNs = nowNs
        }
        frameMetricCount++
        val elapsedNs = nowNs - frameMetricStartNs
        if (elapsedNs >= 2_000_000_000L) {
            val sourceFps = frameMetricCount * 1_000_000_000f / elapsedNs
            vad.dashing.tbox.DclLogRecorder.log(
                "LiveWallpaper",
                "VIDEO_FRAMES textureViewFps=%.1f targetFps=$VIDEO_TARGET_FPS " +
                    "paused=$paused prepared=$isPrepared".format(sourceFps),
            )
            frameMetricStartNs = nowNs
            frameMetricCount = 0
        }
    }

    private fun startPlayer() {
        val st = surfaceTexture ?: return
        val file = File(filePath)
        if (!file.isFile || file.length() <= 0L) {
            onPlaybackError()
            return
        }

        releasePlayer(savePosition = false)
        pendingVideoReleaseFuture?.let { future ->
            runCatching { future.get(250L, java.util.concurrent.TimeUnit.MILLISECONDS) }
            pendingVideoReleaseFuture = null
        }

        val surface = Surface(st)
        activeSurface = surface
        isPrepared = false
        hasReportedFirstFrame = false

        val callback = object : FrameCappedVideoPlayer.Callback {
            override fun onPrepared(
                player: FrameCappedVideoPlayer,
                width: Int,
                height: Int,
                durationMs: Int,
                sourceFps: Float,
            ) {
                if (videoPlayer !== player) return
                if (destroyed || paused) {
                    releasePlayer(savePosition = false)
                    return
                }
                isPrepared = true
                if (width > 0 && height > 0) {
                    videoWidth = width
                    videoHeight = height
                    applyTransform()
                }
                lastPositionMs = player.currentPositionMs
                vad.dashing.tbox.DclLogRecorder.log(
                    "LiveWallpaper",
                    "VIDEO_PREPARED renderer=MediaCodec targetFps=$VIDEO_TARGET_FPS " +
                        "sourceFpsHint=$sourceFps width=$videoWidth height=$videoHeight " +
                        "durationMs=$durationMs resumePositionMs=$lastPositionMs",
                )
            }

            override fun onVideoSizeChanged(player: FrameCappedVideoPlayer, width: Int, height: Int) {
                if (videoPlayer !== player || destroyed || width <= 0 || height <= 0) return
                videoWidth = width
                videoHeight = height
                applyTransform()
            }

            override fun onFirstFrame(player: FrameCappedVideoPlayer) {
                if (videoPlayer !== player || destroyed || paused || hasReportedFirstFrame) return
                hasReportedFirstFrame = true
                onFirstFrameRendered(true)
            }

            override fun onError(player: FrameCappedVideoPlayer, error: Exception) {
                if (videoPlayer !== player) return
                Log.e(TAG, "Video decoder failed for ${file.name}: ${error.message}")
                releasePlayer(savePosition = false)
                onPlaybackError()
            }
        }
        val player = FrameCappedVideoPlayer(
            file = file,
            surface = surface,
            startPositionMs = lastPositionMs,
            callback = callback,
        )
        videoPlayer = player
        try {
            player.start()
        } catch (error: Exception) {
            Log.e(TAG, "Failed to start video decoder for ${file.name}", error)
            releasePlayer(savePosition = false)
            onPlaybackError()
        }
    }

    private fun releasePlayer(savePosition: Boolean) {
        val player = videoPlayer
        val surface = activeSurface
        val wasPrepared = isPrepared

        videoPlayer = null
        activeSurface = null
        isPrepared = false
        if (hasReportedFirstFrame) {
            hasReportedFirstFrame = false
            onFirstFrameRendered(false)
        }

        frameMetricStartNs = 0L
        frameMetricCount = 0

        if (player != null) {
            if (savePosition && wasPrepared) {
                lastPositionMs = player.currentPositionMs
            }
            vad.dashing.tbox.DclLogRecorder.log(
                "LiveWallpaper",
                "VIDEO_RELEASE renderer=MediaCodec savePosition=$savePosition " +
                    "wasPrepared=$wasPrepared positionMs=$lastPositionMs asyncRelease=true",
            )
            player.stop()
            pendingVideoReleaseFuture = videoReleaseExecutor.submit {
                runCatching { player.release() }
                runCatching { surface?.release() }
            }
        } else {
            runCatching { surface?.release() }
        }
    }

    private fun applyTransform() {
        val w = viewWidth.takeIf { it > 0 } ?: textureView.width
        val h = viewHeight.takeIf { it > 0 } ?: textureView.height
        if (w <= 0 || h <= 0 || videoWidth <= 0 || videoHeight <= 0) return

        val scale = computeVideoTransformScale(
            viewWidth = w,
            viewHeight = h,
            videoWidth = videoWidth,
            videoHeight = videoHeight,
            scaleMode = scaleMode,
        )
        val matrix = Matrix().apply {
            setScale(scale.scaleX, scale.scaleY, w / 2f, h / 2f)
        }
        textureView.setTransform(matrix)
    }
}

private class LiveVideoSurfaceContainerView(context: Context) : FrameLayout(context) {
    val surfaceView: SurfaceView = SurfaceView(context).apply {
        setZOrderOnTop(false)
        setZOrderMediaOverlay(false)
        holder.setFormat(PixelFormat.OPAQUE)
    }

    var onContainerSizeChanged: ((Int, Int) -> Unit)? = null

    init {
        addView(
            surfaceView,
            LayoutParams(
                LayoutParams.MATCH_PARENT,
                LayoutParams.MATCH_PARENT,
                Gravity.CENTER,
            ),
        )
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        onContainerSizeChanged?.invoke(w, h)
    }

    fun applySurfaceSize(widthPx: Int, heightPx: Int) {
        if (widthPx <= 0 || heightPx <= 0) return
        val lp = surfaceView.layoutParams as? LayoutParams
        if (lp != null && lp.width == widthPx && lp.height == heightPx && lp.gravity == Gravity.CENTER) {
            return
        }
        surfaceView.layoutParams = LayoutParams(widthPx, heightPx, Gravity.CENTER)
    }
}

private const val SURFACE_VIEW_PAUSE_COVER_FRAMES = 3
private const val SURFACE_VIEW_PAUSE_FALLBACK_TIMEOUT_MS = 200L
private const val SURFACE_VIEW_UNMOUNT_AFTER_RELEASE_DELAY_MS = 80L

internal fun nextLiveVideoSurfaceViewMountReady(
    currentlyMounted: Boolean,
    isFirstDrawComplete: Boolean,
    isWindowFocused: Boolean,
    effectivePaused: Boolean,
    allowWithoutFocus: Boolean = false,
): Boolean {
    if (effectivePaused || !isFirstDrawComplete) return false
    if (currentlyMounted) return true
    return isWindowFocused || allowWithoutFocus
}

internal const val PIXEL_COPY_SAFE_MIN_SDK = Build.VERSION_CODES.Q

/**
 * On Android 9 (API 28), [PixelCopy.request] invokes `Surface.getLastQueuedBuffer()` ->
 * `BnGraphicBufferProducer::onTransact(GET_LAST_QUEUED_BUFFER)` inside `surfaceflinger`.
 * AOSP API 28 `BufferQueueProducer::queueBuffer()` moves `mLastQueueBufferFence` under
 * `mCallbackMutex` while `getLastQueuedBuffer()` reads it under `mCore->mMutex`, and
 * `onTransact` serializes `*fence` without a null check (fixed in Android 10 / API 29),
 * causing `SIGSEGV` in `android::Fence::getFdCount()` and a full framework soft reboot.
 */
internal fun isPixelCopySafeOnApiLevel(sdkInt: Int = Build.VERSION.SDK_INT): Boolean =
    sdkInt >= PIXEL_COPY_SAFE_MIN_SDK

internal fun resolveLiveVideoUseSurfaceView(
    surfaceViewSettingEnabled: Boolean,
    ambilightMode: WallpaperAmbilightMode,
    ambilightAnimateLive: Boolean,
    sdkInt: Int = Build.VERSION.SDK_INT,
): Boolean {
    if (!surfaceViewSettingEnabled) return false
    // Live animated ambilight needs continuous frame readback; on API <= 28 force TextureView
    // (`getBitmap`) instead of SurfaceView (`PixelCopy`) to avoid SurfaceFlinger Fence crashes.
    if (!isPixelCopySafeOnApiLevel(sdkInt) &&
        ambilightAnimateLive &&
        ambilightMode != WallpaperAmbilightMode.OFF
    ) {
        return false
    }
    return true
}

internal fun shouldMountLiveVideoSurfaceView(
    playbackFailed: Boolean,
    mountReady: Boolean,
    effectivePaused: Boolean,
): Boolean = !playbackFailed && mountReady && !effectivePaused

/**
 * Renders video directly onto a [SurfaceView] behind the launcher window so SurfaceFlinger
 * composites video frames independently without waking the Activity UI thread or RenderThread.
 *
 * The hosting Compose layer only mounts this view after the first HOME frame is drawn and the
 * window has received focus (preventing a startup punch-through hole under overlays), keeps it
 * briefly covered by the opaque backing bitmap while MediaCodec releases asynchronously on pause,
 * and unmounts it cleanly afterwards.
 */
private class LiveVideoSurfaceWallpaperController(
    private val containerView: LiveVideoSurfaceContainerView,
    initialFilePath: String = "",
    initialWallpaperRevision: Int = 0,
    initialPositionMs: Int = 0,
    private val onPositionSaved: (Int) -> Unit = {},
    private val onFirstFrameRendered: (Boolean) -> Unit,
    private val onPlaybackError: () -> Unit,
) : SurfaceHolder.Callback {

    private val surfaceView: SurfaceView = containerView.surfaceView

    private var filePath: String = initialFilePath
    private var wallpaperRevision: Int = initialWallpaperRevision
    private var scaleMode: WallpaperScaleMode = WallpaperScaleMode.FILL_HEIGHT
    private var paused: Boolean = true
    private var destroyed: Boolean = false

    private var surfaceReady: Boolean = false
    private var videoPlayer: FrameCappedVideoPlayer? = null
    private var isPrepared: Boolean = false
    private var hasReportedFirstFrame: Boolean = false

    private var lastPositionMs: Int = initialPositionMs.coerceAtLeast(0)
    private var videoWidth: Int = 0
    private var videoHeight: Int = 0
    private var containerWidth: Int = 0
    private var containerHeight: Int = 0

    init {
        containerWidth = containerView.width
        containerHeight = containerView.height
        containerView.onContainerSizeChanged = { w, h ->
            containerWidth = w
            containerHeight = h
            applyVideoLayout()
        }
        surfaceView.holder.addCallback(this)
        if (surfaceView.holder.surface?.isValid == true) {
            surfaceReady = true
        }
    }

    fun update(
        newFilePath: String,
        newWallpaperRevision: Int,
        newScaleMode: WallpaperScaleMode,
        newPaused: Boolean,
    ) {
        if (destroyed) return
        val fileChanged = newFilePath != filePath || newWallpaperRevision != wallpaperRevision
        val scaleChanged = newScaleMode != scaleMode
        val pauseChanged = newPaused != paused

        if (fileChanged) {
            releasePlayer(savePosition = false, awaitRelease = false)
            filePath = newFilePath
            wallpaperRevision = newWallpaperRevision
            lastPositionMs = 0
            onPositionSaved(0)
            videoWidth = 0
            videoHeight = 0
        }
        if (scaleChanged) {
            scaleMode = newScaleMode
            applyVideoLayout()
        }
        paused = newPaused
        if (pauseChanged || fileChanged) {
            vad.dashing.tbox.DclLogRecorder.log(
                "LiveWallpaper",
                "VIDEO_STATE renderer=MediaCodecSurfaceView paused=$paused pauseChanged=$pauseChanged " +
                    "fileChanged=$fileChanged playerPresent=${videoPlayer != null} positionMs=$lastPositionMs",
            )
        }

        if (paused) {
            if (videoPlayer != null) {
                if (pauseChanged) {
                    Log.d(TAG, "Smart pause (SurfaceView) -> releasing video decoder at pos=${lastPositionMs}ms")
                }
                releasePlayer(savePosition = true, awaitRelease = false)
            }
        } else {
            if (surfaceView.visibility != View.VISIBLE) {
                surfaceView.visibility = View.VISIBLE
            }
            if (videoPlayer == null && surfaceReady && surfaceView.holder.surface?.isValid == true && filePath.isNotBlank()) {
                startPlayer()
            }
        }
    }

    fun currentPlaybackPositionMs(): Long {
        val player = videoPlayer ?: return lastPositionMs.toLong()
        if (!isPrepared) return lastPositionMs.toLong()
        return player.currentPositionMs.toLong()
    }

    fun currentVideoDimensions(): Pair<Int, Int> = videoWidth to videoHeight

    fun destroy() {
        destroyed = true
        containerView.onContainerSizeChanged = null
        surfaceView.holder.removeCallback(this)
        releasePlayer(savePosition = true, awaitRelease = true)
        surfaceReady = false
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        surfaceReady = true
        if (containerWidth <= 0 || containerHeight <= 0) {
            containerWidth = containerView.width
            containerHeight = containerView.height
        }
        applyVideoLayout()
        if (!destroyed && !paused && videoPlayer == null && filePath.isNotBlank()) {
            startPlayer()
        }
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        surfaceReady = holder.surface?.isValid == true
        if (containerWidth <= 0 || containerHeight <= 0) {
            containerWidth = containerView.width.takeIf { it > 0 } ?: width
            containerHeight = containerView.height.takeIf { it > 0 } ?: height
        }
        applyVideoLayout()
        if (!destroyed && !paused && videoPlayer == null && surfaceReady && filePath.isNotBlank()) {
            startPlayer()
        }
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        surfaceReady = false
        releasePlayer(savePosition = true, awaitRelease = true)
    }

    private fun startPlayer() {
        val surface = surfaceView.holder.surface
        if (surface == null || !surface.isValid) return
        val file = File(filePath)
        if (!file.isFile || file.length() <= 0L) {
            onPlaybackError()
            return
        }

        releasePlayer(savePosition = false, awaitRelease = false)
        pendingVideoReleaseFuture?.let { future ->
            runCatching { future.get(250L, java.util.concurrent.TimeUnit.MILLISECONDS) }
            pendingVideoReleaseFuture = null
        }

        isPrepared = false
        hasReportedFirstFrame = false

        val initialLayout = currentVideoLayout()
        if (initialLayout.widthPx > 0 && initialLayout.heightPx > 0) {
            containerView.applySurfaceSize(initialLayout.widthPx, initialLayout.heightPx)
        }

        val callback = object : FrameCappedVideoPlayer.Callback {
            override fun onPrepared(
                player: FrameCappedVideoPlayer,
                width: Int,
                height: Int,
                durationMs: Int,
                sourceFps: Float,
            ) {
                if (videoPlayer !== player) return
                if (destroyed || paused) {
                    releasePlayer(savePosition = false, awaitRelease = false)
                    return
                }
                isPrepared = true
                if (width > 0 && height > 0) {
                    videoWidth = width
                    videoHeight = height
                    applyVideoLayout()
                }
                lastPositionMs = player.currentPositionMs
                vad.dashing.tbox.DclLogRecorder.log(
                    "LiveWallpaper",
                    "VIDEO_PREPARED renderer=MediaCodecSurfaceView targetFps=$VIDEO_TARGET_FPS " +
                        "sourceFpsHint=$sourceFps width=$videoWidth height=$videoHeight " +
                        "durationMs=$durationMs resumePositionMs=$lastPositionMs",
                )
            }

            override fun onVideoSizeChanged(player: FrameCappedVideoPlayer, width: Int, height: Int) {
                if (videoPlayer !== player || destroyed || width <= 0 || height <= 0) return
                videoWidth = width
                videoHeight = height
                applyVideoLayout()
            }

            override fun onFirstFrame(player: FrameCappedVideoPlayer) {
                if (videoPlayer !== player || destroyed || paused || hasReportedFirstFrame) return
                hasReportedFirstFrame = true
                onFirstFrameRendered(true)
            }

            override fun onError(player: FrameCappedVideoPlayer, error: Exception) {
                if (videoPlayer !== player) return
                Log.e(TAG, "SurfaceView video decoder failed for ${file.name}: ${error.message}")
                releasePlayer(savePosition = false, awaitRelease = false)
                onPlaybackError()
            }
        }
        val player = FrameCappedVideoPlayer(
            file = file,
            surface = surface,
            startPositionMs = lastPositionMs,
            callback = callback,
            videoScalingMode = initialLayout.videoScalingMode,
        )
        videoPlayer = player
        try {
            player.start()
        } catch (error: Exception) {
            Log.e(TAG, "Failed to start SurfaceView video decoder for ${file.name}", error)
            releasePlayer(savePosition = false, awaitRelease = false)
            onPlaybackError()
        }
    }

    private fun releasePlayer(savePosition: Boolean, awaitRelease: Boolean) {
        val player = videoPlayer
        val wasPrepared = isPrepared

        videoPlayer = null
        isPrepared = false
        if (hasReportedFirstFrame) {
            hasReportedFirstFrame = false
            onFirstFrameRendered(false)
        }

        if (player != null) {
            if (savePosition && wasPrepared) {
                lastPositionMs = player.currentPositionMs
                onPositionSaved(lastPositionMs)
            }
            vad.dashing.tbox.DclLogRecorder.log(
                "LiveWallpaper",
                "VIDEO_RELEASE renderer=MediaCodecSurfaceView savePosition=$savePosition " +
                    "wasPrepared=$wasPrepared positionMs=$lastPositionMs asyncRelease=${!awaitRelease}",
            )
            player.stop()
            val future = videoReleaseExecutor.submit {
                // Note: SurfaceHolder owns the Surface; never call surface.release() here.
                runCatching { player.release() }
            }
            pendingVideoReleaseFuture = future
            if (awaitRelease) {
                runCatching { future.get(350L, java.util.concurrent.TimeUnit.MILLISECONDS) }
                if (pendingVideoReleaseFuture === future) {
                    pendingVideoReleaseFuture = null
                }
            }
        } else if (awaitRelease) {
            pendingVideoReleaseFuture?.let { future ->
                runCatching { future.get(350L, java.util.concurrent.TimeUnit.MILLISECONDS) }
                if (pendingVideoReleaseFuture === future) {
                    pendingVideoReleaseFuture = null
                }
            }
        }
    }

    private fun currentVideoLayout(): SurfaceViewVideoLayout {
        val w = containerWidth.takeIf { it > 0 } ?: containerView.width
        val h = containerHeight.takeIf { it > 0 } ?: containerView.height
        return computeSurfaceViewVideoLayout(
            containerWidth = w,
            containerHeight = h,
            videoWidth = videoWidth,
            videoHeight = videoHeight,
            scaleMode = scaleMode,
        )
    }

    private fun applyVideoLayout() {
        val layout = currentVideoLayout()
        if (layout.widthPx > 0 && layout.heightPx > 0) {
            containerView.applySurfaceSize(layout.widthPx, layout.heightPx)
        }
        videoPlayer?.setVideoScalingMode(layout.videoScalingMode)
    }
}

private suspend fun captureSurfaceViewBitmap(
    surfaceView: SurfaceView,
    destination: Bitmap,
): Bitmap? {
    if (!isPixelCopySafeOnApiLevel()) {
        return null
    }
    val surface = surfaceView.holder.surface
    if (surface == null || !surface.isValid || surfaceView.width <= 0 || surfaceView.height <= 0) {
        return null
    }
    val copyResult = withTimeoutOrNull(300L) {
        suspendCancellableCoroutine<Int> { cont ->
            try {
                PixelCopy.request(
                    surfaceView,
                    destination,
                    { result ->
                        if (cont.isActive) {
                            cont.resume(result)
                        }
                    },
                    liveAmbilightPixelCopyHandler,
                )
            } catch (_: Exception) {
                if (cont.isActive) {
                    cont.resume(PixelCopy.ERROR_UNKNOWN)
                }
            }
        }
    }
    return if (copyResult == PixelCopy.SUCCESS) destination else null
}

private class ScaledDrawableImageView(context: Context) : ImageView(context) {
    private var currentScaleMode: WallpaperScaleMode = WallpaperScaleMode.FILL_HEIGHT

    init {
        scaleType = ScaleType.MATRIX
    }

    fun setWallpaperScaleMode(mode: WallpaperScaleMode) {
        if (currentScaleMode != mode) {
            currentScaleMode = mode
            updateImageMatrix()
        }
    }

    override fun setImageDrawable(drawable: Drawable?) {
        super.setImageDrawable(drawable)
        updateImageMatrix()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        updateImageMatrix()
    }

    private fun updateImageMatrix() {
        val d = drawable ?: return
        val w = width
        val h = height
        val dw = d.intrinsicWidth
        val dh = d.intrinsicHeight
        if (w <= 0 || h <= 0 || dw <= 0 || dh <= 0) return

        val params = computeDrawableMatrixParams(
            viewWidth = w,
            viewHeight = h,
            drawableWidth = dw,
            drawableHeight = dh,
            scaleMode = currentScaleMode,
        )
        imageMatrix = Matrix().apply {
            setScale(params.scaleX, params.scaleY)
            postTranslate(params.translateX, params.translateY)
        }
    }
}

private fun decodeAnimatedWallpaperDrawable(file: File): Drawable? {
    if (!file.isFile || file.length() <= 0L) return null
    return runCatching {
        val source = ImageDecoder.createSource(file)
        ImageDecoder.decodeDrawable(source) { decoder, info, _ ->
            val w = info.size.width
            val h = info.size.height
            if (w > WALLPAPER_MAX_DIM_PX || h > WALLPAPER_MAX_DIM_PX) {
                val scale = minOf(WALLPAPER_MAX_DIM_PX.toFloat() / w, WALLPAPER_MAX_DIM_PX.toFloat() / h)
                decoder.setTargetSize(
                    (w * scale).toInt().coerceAtLeast(1),
                    (h * scale).toInt().coerceAtLeast(1),
                )
            }
        }
    }.onFailure { e ->
        Log.e(TAG, "Failed to decode animated wallpaper ${file.name}", e)
    }.getOrNull()
}

private fun WallpaperScaleMode.toComposeContentScale(): ContentScale = when (this) {
    WallpaperScaleMode.FILL_HEIGHT -> ContentScale.FillHeight
    WallpaperScaleMode.FILL_WIDTH -> ContentScale.FillWidth
    WallpaperScaleMode.FILL_BOUNDS -> ContentScale.FillBounds
    WallpaperScaleMode.FILL_CROP -> ContentScale.Crop
}

internal const val WALLPAPER_APP_OPEN_BLUR_MAX_DIM_PX = 480
internal const val WALLPAPER_APP_OPEN_BLUR_RADIUS = 3
internal const val WALLPAPER_APP_OPEN_BLUR_PASSES = 2
internal const val WALLPAPER_APP_OPEN_BLUR_DURATION_MS = 320

internal fun shouldBlurDesktopWallpaperOnAppOpen(
    hasVisibleVirtualDisplays: Boolean,
    activeAppPackage: String?,
    isActiveAppFullscreen: Boolean,
    isWindowFocused: Boolean,
    hiddenForExternalApp: Boolean = false,
    freeWindowDesktopActive: Boolean = false,
): Boolean {
    if (freeWindowDesktopActive) return false
    if (hasVisibleVirtualDisplays) return true
    if (hiddenForExternalApp) return true
    if (!activeAppPackage.isNullOrBlank()) {
        val recoveredFromFullscreen = isActiveAppFullscreen && isWindowFocused
        if (!recoveredFromFullscreen) return true
    }
    return false
}

internal fun computeSubtleWallpaperBlurSize(
    width: Int,
    height: Int,
    maxDimPx: Int = WALLPAPER_APP_OPEN_BLUR_MAX_DIM_PX,
): Pair<Int, Int> {
    if (width <= 0 || height <= 0 || maxDimPx <= 0) return 0 to 0
    val maxSide = maxOf(width, height)
    val scale = if (maxSide > maxDimPx) maxDimPx.toFloat() / maxSide.toFloat() else 1f
    val targetW = (width * scale).roundToInt().coerceAtLeast(1)
    val targetH = (height * scale).roundToInt().coerceAtLeast(1)
    return targetW to targetH
}

internal fun applySubtleWallpaperBlurArgbInPlace(
    pixels: IntArray,
    width: Int,
    height: Int,
    radius: Int = WALLPAPER_APP_OPEN_BLUR_RADIUS,
    passes: Int = WALLPAPER_APP_OPEN_BLUR_PASSES,
) {
    if (pixels.size < width * height || width <= 0 || height <= 0) return
    boxBlurArgbInPlace(pixels, width, height, radius = radius, passes = passes)
}

internal fun createSubtleBlurredBitmapFromAndroidBitmap(
    source: Bitmap,
    maxDimPx: Int = WALLPAPER_APP_OPEN_BLUR_MAX_DIM_PX,
    radius: Int = WALLPAPER_APP_OPEN_BLUR_RADIUS,
    passes: Int = WALLPAPER_APP_OPEN_BLUR_PASSES,
): ImageBitmap? {
    if (source.isRecycled || source.width <= 0 || source.height <= 0) return null
    val (targetW, targetH) = computeSubtleWallpaperBlurSize(source.width, source.height, maxDimPx)
    if (targetW <= 0 || targetH <= 0) return null
    val working = if (
        targetW == source.width &&
        targetH == source.height &&
        source.config == Bitmap.Config.ARGB_8888
    ) {
        source
    } else {
        val scaled = Bitmap.createScaledBitmap(source, targetW, targetH, true)
        if (scaled.config == Bitmap.Config.ARGB_8888) {
            scaled
        } else {
            val argb = scaled.copy(Bitmap.Config.ARGB_8888, false)
            if (scaled !== source && !scaled.isRecycled) scaled.recycle()
            argb ?: return null
        }
    }
    return try {
        val px = IntArray(targetW * targetH)
        working.getPixels(px, 0, targetW, 0, 0, targetW, targetH)
        applySubtleWallpaperBlurArgbInPlace(px, targetW, targetH, radius = radius, passes = passes)
        Bitmap.createBitmap(px, targetW, targetH, Bitmap.Config.ARGB_8888).asImageBitmap()
    } finally {
        if (working !== source && !working.isRecycled) {
            working.recycle()
        }
    }
}

internal fun createSubtleBlurredWallpaperBitmap(
    source: ImageBitmap,
    maxDimPx: Int = WALLPAPER_APP_OPEN_BLUR_MAX_DIM_PX,
    radius: Int = WALLPAPER_APP_OPEN_BLUR_RADIUS,
    passes: Int = WALLPAPER_APP_OPEN_BLUR_PASSES,
): ImageBitmap? = runCatching {
    val srcAndroid = source.asAndroidBitmap()
    if (srcAndroid.isRecycled || srcAndroid.width <= 0 || srcAndroid.height <= 0) return null
    val safeSrc = if (srcAndroid.config == Bitmap.Config.HARDWARE) {
        srcAndroid.copy(Bitmap.Config.ARGB_8888, false) ?: return null
    } else {
        srcAndroid
    }
    try {
        createSubtleBlurredBitmapFromAndroidBitmap(
            source = safeSrc,
            maxDimPx = maxDimPx,
            radius = radius,
            passes = passes,
        )
    } finally {
        if (safeSrc !== srcAndroid && !safeSrc.isRecycled) {
            safeSrc.recycle()
        }
    }
}.getOrNull()

private fun captureDrawableSubtleBlurSource(
    drawable: Drawable,
    maxDimPx: Int = WALLPAPER_APP_OPEN_BLUR_MAX_DIM_PX,
): Bitmap? = runCatching {
    val dw = drawable.intrinsicWidth
    val dh = drawable.intrinsicHeight
    if (dw <= 0 || dh <= 0) return null
    val maxSide = maxOf(dw, dh)
    val scale = if (maxSide > maxDimPx) maxDimPx.toFloat() / maxSide.toFloat() else 1f
    val targetW = (dw * scale).roundToInt().coerceAtLeast(1)
    val targetH = (dh * scale).roundToInt().coerceAtLeast(1)
    val bmp = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    val savedBounds = drawable.copyBounds()
    drawable.setBounds(0, 0, targetW, targetH)
    drawable.draw(canvas)
    drawable.bounds = savedBounds
    bmp
}.getOrNull()

@Composable
private fun rememberDesktopWallpaperAppOpenBlurState(): Pair<Boolean, State<Float>> {
    val virtualDisplayState by LauncherVirtualDisplayManager.uiState
        .collectAsStateWithLifecycle(minActiveState = Lifecycle.State.CREATED)
    val activeAppPackage by LauncherActiveAppTracker.activeAppPackageFlow
        .collectAsStateWithLifecycle(minActiveState = Lifecycle.State.CREATED)
    val isActiveAppFullscreen by LauncherActiveAppTracker.isFullscreenFlow
        .collectAsStateWithLifecycle(minActiveState = Lifecycle.State.CREATED)
    val isWindowFocused by LauncherHomeActivityHolder.windowFocusedFlow
        .collectAsStateWithLifecycle(minActiveState = Lifecycle.State.CREATED)
    val hiddenForExternalApp by LauncherWindowState.hiddenForExternalAppFlow
        .collectAsStateWithLifecycle(minActiveState = Lifecycle.State.CREATED)

    val shouldBlur = shouldBlurDesktopWallpaperOnAppOpen(
        hasVisibleVirtualDisplays = virtualDisplayState.hasAnyVisible,
        activeAppPackage = activeAppPackage,
        isActiveAppFullscreen = isActiveAppFullscreen,
        isWindowFocused = isWindowFocused,
        hiddenForExternalApp = hiddenForExternalApp,
        freeWindowDesktopActive = virtualDisplayState.isFreeWindowDesktopExposed,
    )
    val blurAlphaState = rememberSyncedFloatAsState(
        targetValue = if (shouldBlur) 1f else 0f,
        durationMillis = WALLPAPER_APP_OPEN_BLUR_DURATION_MS,
        easing = FastOutSlowInEasing,
        tickDivisor = 1,
    )
    return shouldBlur to blurAlphaState
}

@Composable
private fun WallpaperAppOpenBlurOverlay(
    blurredBitmap: ImageBitmap?,
    scaleMode: WallpaperScaleMode,
    blurAlphaState: State<Float>,
) {
    val showOverlay by remember(blurAlphaState) {
        derivedStateOf { blurAlphaState.value > 0.005f }
    }
    if (blurredBitmap != null && showOverlay) {
        Image(
            bitmap = blurredBitmap,
            contentDescription = null,
            contentScale = scaleMode.toComposeContentScale(),
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = blurAlphaState.value },
        )
    }
}

/**
 * Renders the right-panel desktop wallpaper supporting static images, animated GIF/WebP,
 * and looping muted video (MP4/WebM) with smart pause/release when covered by apps,
 * settings, top shade, or AVM/Camd cameras.
 */
@Composable
internal fun LauncherDesktopWallpaperLayer(
    activeWallpaperUri: String,
    wallpaperRevision: Int,
    isDarkTheme: Boolean,
    scaleMode: WallpaperScaleMode,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val (shouldBlurForAppOpen, blurAlphaState) = rememberDesktopWallpaperAppOpenBlurState()
    val syncMediaType = remember(activeWallpaperUri) {
        if (activeWallpaperUri.substringAfterLast('.', "").lowercase() == "webp") {
            null
        } else {
            detectWallpaperMediaType(activeWallpaperUri)
        }
    }
    var mediaTypeResolved by remember(activeWallpaperUri, wallpaperRevision) {
        mutableStateOf(syncMediaType != null)
    }
    val detectedWebpType by produceState(
        initialValue = WallpaperMediaType.STATIC_IMAGE,
        key1 = activeWallpaperUri,
        key2 = wallpaperRevision,
    ) {
        if (syncMediaType == null) {
            value = withContext(Dispatchers.IO) {
                detectWallpaperMediaTypeFromPath(activeWallpaperUri)
            }
            mediaTypeResolved = true
        }
    }
    val mediaType = syncMediaType ?: detectedWebpType

    if (mediaType == WallpaperMediaType.STATIC_IMAGE) {
        LaunchedEffect(activeWallpaperUri, wallpaperRevision, isDarkTheme) {
            LiveWallpaperAmbilightBridge.clear()
        }
        var loadCompleted by remember(context, activeWallpaperUri, isDarkTheme, wallpaperRevision) {
            mutableStateOf(false)
        }
        val staticBitmap by produceState<ImageBitmap?>(
            initialValue = null,
            keys = arrayOf(context, activeWallpaperUri, isDarkTheme, wallpaperRevision),
        ) {
            value = withContext(Dispatchers.IO) {
                loadWallpaperImageBitmap(context, activeWallpaperUri, isDarkTheme)
            }
            loadCompleted = true
        }
        LaunchedEffect(
            mediaTypeResolved,
            loadCompleted,
            staticBitmap,
            activeWallpaperUri,
            wallpaperRevision,
            isDarkTheme,
            scaleMode,
        ) {
            if (!mediaTypeResolved || !loadCompleted) {
                LauncherDesktopWallpaperReadiness.markNotReady()
            } else {
                withFrameNanos { }
                LauncherDesktopWallpaperReadiness.markReady()
            }
        }
        val blurredBitmap by produceState<ImageBitmap?>(
            initialValue = null,
            key1 = staticBitmap,
        ) {
            val src = staticBitmap
            value = if (src != null) {
                withContext(LauncherCpuAffinity.lightPollersDispatcher) {
                    createSubtleBlurredWallpaperBitmap(src)
                }
            } else {
                null
            }
        }
        val bmp = staticBitmap
        if (bmp != null) {
            Box(modifier = modifier.clipToBounds()) {
                Image(
                    bitmap = bmp,
                    contentDescription = null,
                    contentScale = scaleMode.toComposeContentScale(),
                    modifier = Modifier.fillMaxSize(),
                )
                WallpaperAppOpenBlurOverlay(
                    blurredBitmap = blurredBitmap,
                    scaleMode = scaleMode,
                    blurAlphaState = blurAlphaState,
                )
            }
        }
        return
    }

    val animState = rememberRightPanelAnimationSnapshot()
    val shouldPause = !animState.shouldAnimate

    LaunchedEffect(shouldPause, mediaType) {
        Log.d(
            TAG,
            "Live wallpaper state: type=$mediaType paused=$shouldPause " +
                "(started=${animState.isActivityStarted}, vd=${animState.hasVisibleVirtualDisplays}, " +
                "app=${animState.activeAppPackage}, " +
                "shade=${animState.isTopShadeOpen}, " +
                "settings=${animState.isVehicleSettingsOpen || animState.isVehicleSettingsOverlayShowing || animState.isVehicleSettingsActivityOpen}, " +
                "avm=${animState.isAvmActive}, camd=${animState.isCamdCameraActive})",
        )
    }

    if (mediaType == WallpaperMediaType.VIDEO) {
        key(activeWallpaperUri, wallpaperRevision) {
            LiveVideoWallpaperLayer(
                filePath = activeWallpaperUri,
                wallpaperRevision = wallpaperRevision,
                isDarkTheme = isDarkTheme,
                scaleMode = scaleMode,
                paused = shouldPause,
                isFirstDrawComplete = animState.isFirstDrawComplete,
                isWindowFocused = animState.isWindowFocused,
                hasVisibleVirtualDisplays = animState.hasVisibleVirtualDisplays,
                isActivityStarted = animState.isActivityStarted,
                hiddenForExternalApp = animState.hiddenForExternalApp,
                blurAlphaState = blurAlphaState,
                modifier = modifier,
            )
        }
    } else {
        AnimatedImageWallpaperLayer(
            filePath = activeWallpaperUri,
            wallpaperRevision = wallpaperRevision,
            isDarkTheme = isDarkTheme,
            scaleMode = scaleMode,
            paused = shouldPause,
            shouldBlurForAppOpen = shouldBlurForAppOpen,
            blurAlphaState = blurAlphaState,
            modifier = modifier,
        )
    }
}

internal const val LIVE_VIDEO_RESUME_DEBOUNCE_MS = 500L

internal fun nextPausedByVirtualDisplay(
    currentlyPausedByVirtualDisplay: Boolean,
    paused: Boolean,
    hasVisibleVirtualDisplays: Boolean,
    isActivityStarted: Boolean,
    hiddenForExternalApp: Boolean,
): Boolean {
    if (!paused) return false
    if (hasVisibleVirtualDisplays) return true
    if (!isActivityStarted || hiddenForExternalApp) return false
    return currentlyPausedByVirtualDisplay
}

internal fun resolveLiveVideoResumeDelayMs(
    pausedByVirtualDisplay: Boolean,
): Long = if (pausedByVirtualDisplay) 0L else LIVE_VIDEO_RESUME_DEBOUNCE_MS

internal fun resolveEffectiveLiveVideoPaused(
    paused: Boolean,
    debouncedResumeReady: Boolean,
    skipResumeDebounce: Boolean = false,
): Boolean = paused || (!debouncedResumeReady && !skipResumeDebounce)

@Composable
private fun LiveVideoWallpaperLayer(
    filePath: String,
    wallpaperRevision: Int,
    isDarkTheme: Boolean,
    scaleMode: WallpaperScaleMode,
    paused: Boolean,
    isFirstDrawComplete: Boolean,
    isWindowFocused: Boolean,
    hasVisibleVirtualDisplays: Boolean,
    isActivityStarted: Boolean,
    hiddenForExternalApp: Boolean,
    blurAlphaState: State<Float>,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var playbackFailed by remember { mutableStateOf(false) }
    var isVideoFrameVisible by remember { mutableStateOf(false) }
    var debouncedResumeReady by remember { mutableStateOf(!paused) }
    var pausedByVirtualDisplay by remember { mutableStateOf(paused && hasVisibleVirtualDisplays) }

    LaunchedEffect(paused, hasVisibleVirtualDisplays, isActivityStarted, hiddenForExternalApp) {
        if (paused) {
            debouncedResumeReady = false
            pausedByVirtualDisplay = nextPausedByVirtualDisplay(
                currentlyPausedByVirtualDisplay = pausedByVirtualDisplay,
                paused = true,
                hasVisibleVirtualDisplays = hasVisibleVirtualDisplays,
                isActivityStarted = isActivityStarted,
                hiddenForExternalApp = hiddenForExternalApp,
            )
        } else {
            val resumeDelayMs = resolveLiveVideoResumeDelayMs(
                pausedByVirtualDisplay = pausedByVirtualDisplay,
            )
            if (!debouncedResumeReady && resumeDelayMs > 0L) {
                delay(resumeDelayMs)
            }
            debouncedResumeReady = true
            pausedByVirtualDisplay = false
        }
    }

    val effectivePaused = resolveEffectiveLiveVideoPaused(
        paused = paused,
        debouncedResumeReady = debouncedResumeReady,
        skipResumeDebounce = pausedByVirtualDisplay,
    )

    val initialCachedPoster = remember(filePath, wallpaperRevision) {
        LiveWallpaperPosterCache.get(File(filePath))
    }
    var posterLoadCompleted by remember(filePath, wallpaperRevision) {
        mutableStateOf(initialCachedPoster != null)
    }
    val posterBitmap by produceState<ImageBitmap?>(
        initialValue = initialCachedPoster,
        key1 = filePath,
        key2 = wallpaperRevision,
    ) {
        val file = File(filePath)
        val cached = LiveWallpaperPosterCache.get(file)
        if (cached != null) {
            value = cached
        } else {
            value = withContext(Dispatchers.IO) { extractVideoPosterBitmap(file) }
        }
        posterLoadCompleted = true
    }

    val ambilightRevision by LauncherAppConfigStore.wallpaperAmbilightRevisionFlow
        .collectAsStateWithLifecycle()
    val floatingUiRevision by LauncherAppConfigStore.experimentalFloatingUiRevisionFlow
        .collectAsStateWithLifecycle()
    val userAmbilightMode = remember(context, ambilightRevision) {
        LauncherAppConfigStore.wallpaperAmbilightMode(context)
    }
    val floatingUiEnabled = remember(context, floatingUiRevision) {
        LauncherAppConfigStore.experimentalFloatingUi(context)
    }
    val ambilightMode = resolveAmbilightComputeMode(userAmbilightMode, floatingUiEnabled)
    val ambilightAnimateLive = remember(context, ambilightRevision) {
        LauncherAppConfigStore.wallpaperAmbilightAnimateLive(context)
    }
    val ambilightLiveFps = remember(context, ambilightRevision) {
        LauncherAppConfigStore.wallpaperAmbilightAnimateLiveFps(context)
    }

    val liveWallpaperSurfaceViewRevision by LauncherAppConfigStore.experimentalLiveWallpaperSurfaceViewRevisionFlow
        .collectAsStateWithLifecycle()
    val surfaceViewSettingEnabled = remember(context, liveWallpaperSurfaceViewRevision) {
        LauncherAppConfigStore.experimentalLiveWallpaperSurfaceView(context)
    }
    val useSurfaceView = remember(surfaceViewSettingEnabled, ambilightMode, ambilightAnimateLive) {
        resolveLiveVideoUseSurfaceView(
            surfaceViewSettingEnabled = surfaceViewSettingEnabled,
            ambilightMode = ambilightMode,
            ambilightAnimateLive = ambilightAnimateLive,
        )
    }

    val savedSurfacePositionHolder = remember(filePath, wallpaperRevision) { intArrayOf(0) }
    var hasFocusedAfterFirstDraw by remember(filePath, wallpaperRevision, useSurfaceView) {
        mutableStateOf(isFirstDrawComplete && isWindowFocused)
    }
    LaunchedEffect(isFirstDrawComplete, isWindowFocused) {
        if (!isFirstDrawComplete) {
            hasFocusedAfterFirstDraw = false
        } else if (isWindowFocused) {
            hasFocusedAfterFirstDraw = true
        }
    }
    var surfaceViewMountReady by remember(filePath, wallpaperRevision, useSurfaceView) {
        mutableStateOf(
            useSurfaceView && nextLiveVideoSurfaceViewMountReady(
                currentlyMounted = false,
                isFirstDrawComplete = isFirstDrawComplete,
                isWindowFocused = isWindowFocused,
                effectivePaused = effectivePaused,
                allowWithoutFocus = hasFocusedAfterFirstDraw,
            ),
        )
    }
    LaunchedEffect(
        useSurfaceView,
        isFirstDrawComplete,
        isWindowFocused,
        hasFocusedAfterFirstDraw,
        effectivePaused,
    ) {
        surfaceViewMountReady = if (useSurfaceView) {
            nextLiveVideoSurfaceViewMountReady(
                currentlyMounted = surfaceViewMountReady,
                isFirstDrawComplete = isFirstDrawComplete,
                isWindowFocused = isWindowFocused,
                effectivePaused = effectivePaused,
                allowWithoutFocus = hasFocusedAfterFirstDraw,
            )
        } else {
            false
        }
    }
    val shouldMountBase = shouldMountLiveVideoSurfaceView(
        playbackFailed = playbackFailed,
        mountReady = surfaceViewMountReady,
        effectivePaused = effectivePaused,
    )
    var pauseCoverMounted by remember(filePath, wallpaperRevision, useSurfaceView) {
        mutableStateOf(shouldMountBase)
    }
    var pauseCoverReleaseRequested by remember(filePath, wallpaperRevision, useSurfaceView) {
        mutableStateOf(false)
    }
    LaunchedEffect(useSurfaceView, shouldMountBase, playbackFailed, isFirstDrawComplete) {
        if (!useSurfaceView || playbackFailed || !isFirstDrawComplete) {
            pauseCoverMounted = false
            pauseCoverReleaseRequested = false
            return@LaunchedEffect
        }
        if (shouldMountBase) {
            pauseCoverMounted = true
            pauseCoverReleaseRequested = false
        } else if (pauseCoverMounted) {
            pauseCoverReleaseRequested = false
            // Keep SurfaceView mounted while Compose draws the opaque backingBitmap over its hole,
            // then release MediaCodec asynchronously and unmount cleanly.
            withTimeoutOrNull(SURFACE_VIEW_PAUSE_FALLBACK_TIMEOUT_MS) {
                repeat(SURFACE_VIEW_PAUSE_COVER_FRAMES) {
                    withFrameNanos { }
                }
            }
            pauseCoverReleaseRequested = true
            delay(SURFACE_VIEW_UNMOUNT_AFTER_RELEASE_DELAY_MS)
            pauseCoverMounted = false
            pauseCoverReleaseRequested = false
        }
    }
    val shouldMountSurfaceView = shouldMountBase || (
        useSurfaceView &&
            !playbackFailed &&
            isFirstDrawComplete &&
            pauseCoverMounted
        )
    val surfaceControllerPaused = !shouldMountBase && pauseCoverReleaseRequested

    val videoWallpaperReady = posterBitmap != null ||
        isVideoFrameVisible ||
        (posterLoadCompleted && (playbackFailed || effectivePaused || (useSurfaceView && !shouldMountSurfaceView)))
    LaunchedEffect(videoWallpaperReady, filePath, wallpaperRevision, isDarkTheme, scaleMode) {
        if (!videoWallpaperReady) {
            LauncherDesktopWallpaperReadiness.markNotReady()
        } else {
            withFrameNanos { }
            LauncherDesktopWallpaperReadiness.markReady()
        }
    }

    val fallbackBitmap by produceState<ImageBitmap?>(
        initialValue = null,
        key1 = context,
        key2 = isDarkTheme,
        key3 = posterBitmap == null,
    ) {
        value = if (posterBitmap == null) {
            withContext(Dispatchers.IO) { loadWallpaperImageBitmap(context, "", isDarkTheme) }
        } else {
            null
        }
    }

    val controllerHolder = remember { arrayOfNulls<LiveVideoWallpaperController>(1) }
    val textureViewHolder = remember { arrayOfNulls<TextureView>(1) }
    val surfaceControllerHolder = remember { arrayOfNulls<LiveVideoSurfaceWallpaperController>(1) }
    val surfaceContainerHolder = remember { arrayOfNulls<LiveVideoSurfaceContainerView>(1) }

    LaunchedEffect(useSurfaceView) {
        isVideoFrameVisible = false
        playbackFailed = false
    }

    val ambilightSourceKey = LiveWallpaperAmbilightBridge.buildSourceKey(
        uri = filePath,
        wallpaperRevision = wallpaperRevision,
        isDarkTheme = isDarkTheme,
        mode = ambilightMode,
        scaleMode = scaleMode,
        floatingUiOnly = floatingUiEnabled,
    )

    DisposableEffect(ambilightSourceKey) {
        onDispose {
            LiveWallpaperAmbilightBridge.clear(ambilightSourceKey)
        }
    }

    val pausedFallbackPublishedHolder = remember(ambilightSourceKey) { BooleanArray(1) }
    val pausedPreviewBitmap = posterBitmap ?: fallbackBitmap
    val isPausedPreviewFallback = posterBitmap == null && fallbackBitmap != null

    fun currentLeftPanelFraction(): Float {
        val leftW = LauncherEmbeddedBoundsState.leftPanelBounds?.width()?.toFloat() ?: 0f
        val totalW = LauncherEmbeddedBoundsState.contentRowBounds?.width()?.toFloat()
            ?: LauncherEmbeddedBoundsState.screenBounds?.width()?.toFloat()
            ?: 0f
        return if (leftW > 1f && totalW > 1f) (leftW / totalW).coerceIn(0f, 0.55f) else 0f
    }

    fun currentViewportAspect(): Float {
        if (useSurfaceView) {
            val sc = surfaceContainerHolder[0]
            if (sc != null && sc.width > 0 && sc.height > 0) {
                return sc.width.toFloat() / sc.height.toFloat().coerceAtLeast(1f)
            }
        } else {
            val tv = textureViewHolder[0]
            if (tv != null && tv.width > 0 && tv.height > 0) {
                return tv.width.toFloat() / tv.height.toFloat().coerceAtLeast(1f)
            }
        }
        val preferredBounds = if (floatingUiEnabled) {
            LauncherEmbeddedBoundsState.screenBounds ?: LauncherEmbeddedBoundsState.embeddedZoneBounds
        } else {
            LauncherEmbeddedBoundsState.embeddedZoneBounds
        }
        if (preferredBounds != null && preferredBounds.width() > 0 && preferredBounds.height() > 0) {
            return preferredBounds.width().toFloat() / preferredBounds.height().toFloat().coerceAtLeast(1f)
        }
        return 16f / 9f
    }

    fun buildCacheKey(viewAspect: Float, leftFrac: Float): String = buildWallpaperAmbilightCacheKey(
        activeWallpaperUri = filePath,
        isDarkTheme = isDarkTheme,
        scaleMode = scaleMode,
        viewportAspect = viewAspect,
        leftPanelFraction = leftFrac,
        mode = ambilightMode,
        floatingUiOnly = floatingUiEnabled,
    )

    // When video playback is paused (e.g. an app is open on screen and the theme switches) or
    // playback failed, publish ambilight/blur from cached data or the already-loaded poster bitmap
    // without spawning a competing MediaMetadataRetriever.
    LaunchedEffect(
        ambilightMode,
        effectivePaused,
        playbackFailed,
        pausedPreviewBitmap,
        isPausedPreviewFallback,
        ambilightSourceKey,
        filePath,
        isDarkTheme,
        scaleMode,
        floatingUiEnabled,
    ) {
        val hasRealEntry = LiveWallpaperAmbilightBridge.hasEntryFor(ambilightSourceKey) &&
            !pausedFallbackPublishedHolder[0]
        if (!shouldPublishPausedLiveAmbilight(
                ambilightMode = ambilightMode,
                pausedOrFailed = effectivePaused || playbackFailed,
                hasRealBridgeEntry = hasRealEntry,
            )
        ) {
            return@LaunchedEffect
        }

        val viewAspect = currentViewportAspect()
        val leftFrac = currentLeftPanelFraction()
        val cachedKey = buildCacheKey(viewAspect, leftFrac)
        WallpaperAmbilightCache.get(cachedKey)?.let { cached ->
            pausedFallbackPublishedHolder[0] = false
            LiveWallpaperAmbilightBridge.publish(ambilightSourceKey, cached)
            return@LaunchedEffect
        }

        val preview = pausedPreviewBitmap ?: return@LaunchedEffect
        val previewData = withContext(LauncherCpuAffinity.lightPollersDispatcher) {
            computeWallpaperAmbilightDataFromBitmap(
                sourceBitmap = preview.asAndroidBitmap(),
                isDarkTheme = isDarkTheme,
                scaleMode = scaleMode,
                viewportAspect = viewAspect,
                leftPanelFraction = leftFrac,
                mode = ambilightMode,
                floatingUiOnly = floatingUiEnabled,
            )
        }
        if (previewData != null && isActive) {
            pausedFallbackPublishedHolder[0] = isPausedPreviewFallback
            LiveWallpaperAmbilightBridge.publish(ambilightSourceKey, previewData)
        }
    }

    val ambilightSamplingActive = ambilightMode != WallpaperAmbilightMode.OFF &&
        !effectivePaused &&
        isVideoFrameVisible &&
        !playbackFailed

    LaunchedEffect(
        ambilightSamplingActive,
        ambilightAnimateLive,
        ambilightLiveFps,
        useSurfaceView,
        filePath,
        wallpaperRevision,
        isDarkTheme,
        scaleMode,
        ambilightMode,
        floatingUiEnabled,
    ) {
        if (!ambilightSamplingActive) return@LaunchedEffect

        // When live animation is OFF and the ~5th-frame snapshot is already cached, publish once
        // and exit immediately with zero getBitmap()/PixelCopy calls and zero allocations.
        if (!ambilightAnimateLive) {
            val cachedKey = buildCacheKey(currentViewportAspect(), currentLeftPanelFraction())
            WallpaperAmbilightCache.get(cachedKey)?.let { cached ->
                pausedFallbackPublishedHolder[0] = false
                LiveWallpaperAmbilightBridge.publish(ambilightSourceKey, cached)
                return@LaunchedEffect
            }
        }

        val reusableBitmap = Bitmap.createBitmap(
            AMBILIGHT_WORKING_WIDTH,
            AMBILIGHT_WORKING_HEIGHT,
            Bitmap.Config.ARGB_8888,
        )
        val workspace = LiveAmbilightWorkspace()
        val samplingResult = LiveAmbilightSampleResult()
        var consecutiveEmptySamples = 0
        var fallbackTimeline: List<Pair<Long, WallpaperAmbilightData>>? = null
        var lastPublishedTimelineIdx = -1

        suspend fun processCapturedFrame(
            captured: Bitmap,
            vidW: Int,
            vidH: Int,
            viewAspect: Float,
            leftFrac: Float,
            result: LiveAmbilightSampleResult,
        ): Boolean {
            captured.getPixels(
                workspace.rawPixels,
                0,
                AMBILIGHT_WORKING_WIDTH,
                0,
                0,
                AMBILIGHT_WORKING_WIDTH,
                AMBILIGHT_WORKING_HEIGHT,
            )
            if (!hasVisibleFrameContent(workspace.rawPixels)) return false
            result.viewAspect = viewAspect
            result.frameChanged = false
            result.data = null
            result.framePixels = null
            return withContext(LauncherCpuAffinity.lightPollersDispatcher) {
                val croppedPixels = if (vidW > 0 && vidH > 0 && scaleMode != WallpaperScaleMode.FILL_BOUNDS) {
                    val videoAspect = vidW.toFloat() / vidH.toFloat()
                    val cropByHeight = (scaleMode == WallpaperScaleMode.FILL_HEIGHT) ||
                        (scaleMode == WallpaperScaleMode.FILL_CROP && videoAspect >= viewAspect)
                    val crop = if (cropByHeight) {
                        if (videoAspect > viewAspect) {
                            val fracW = (viewAspect / videoAspect).coerceIn(0.1f, 1f)
                            val cw = (AMBILIGHT_WORKING_WIDTH * fracW).toInt().coerceIn(1, AMBILIGHT_WORKING_WIDTH)
                            WallpaperCropRect((AMBILIGHT_WORKING_WIDTH - cw) / 2, 0, cw, AMBILIGHT_WORKING_HEIGHT)
                        } else {
                            WallpaperCropRect(0, 0, AMBILIGHT_WORKING_WIDTH, AMBILIGHT_WORKING_HEIGHT)
                        }
                    } else {
                        if (videoAspect < viewAspect) {
                            val fracH = (videoAspect / viewAspect).coerceIn(0.1f, 1f)
                            val ch = (AMBILIGHT_WORKING_HEIGHT * fracH).toInt().coerceIn(1, AMBILIGHT_WORKING_HEIGHT)
                            WallpaperCropRect(0, (AMBILIGHT_WORKING_HEIGHT - ch) / 2, AMBILIGHT_WORKING_WIDTH, ch)
                        } else {
                            WallpaperCropRect(0, 0, AMBILIGHT_WORKING_WIDTH, AMBILIGHT_WORKING_HEIGHT)
                        }
                    }
                    cropAndResizePixels(
                        srcPixels = workspace.rawPixels,
                        srcWidth = AMBILIGHT_WORKING_WIDTH,
                        srcHeight = AMBILIGHT_WORKING_HEIGHT,
                        crop = crop,
                        outPixels = workspace.croppedPixels,
                    )
                } else {
                    System.arraycopy(
                        workspace.rawPixels,
                        0,
                        workspace.croppedPixels,
                        0,
                        workspace.rawPixels.size,
                    )
                    workspace.croppedPixels
                }
                val framePixels = if (ambilightMode == WallpaperAmbilightMode.BLURRED_WALLPAPER) {
                    val previous = if (workspace.hasBlendedPixels) workspace.blendedPixels else null
                    blendPixelBuffers(
                        previous = previous,
                        current = croppedPixels,
                        blendFactor = 0.55f,
                        outPixels = workspace.blendedPixels,
                    ).also { workspace.hasBlendedPixels = true }
                } else {
                    croppedPixels
                }
                val previousPublished = if (workspace.hasPublishedPixels) {
                    workspace.lastPublishedPixels
                } else {
                    null
                }
                if (!hasSignificantAmbilightFrameDelta(previousPublished, framePixels)) {
                    return@withContext true
                }
                result.framePixels = framePixels
                result.data = computeWallpaperAmbilightDataFromPixels(
                    pixels = framePixels,
                    width = AMBILIGHT_WORKING_WIDTH,
                    height = AMBILIGHT_WORKING_HEIGHT,
                    isDarkTheme = isDarkTheme,
                    leftPanelFraction = leftFrac,
                    mode = ambilightMode,
                    floatingUiOnly = floatingUiEnabled,
                    workspace = workspace,
                )
                result.frameChanged = true
                true
            }
        }

        suspend fun sampleCurrentVideoFrame(
            leftFrac: Float,
            result: LiveAmbilightSampleResult,
        ): Boolean {
            return if (useSurfaceView) {
                val container = surfaceContainerHolder[0] ?: return false
                val sv = container.surfaceView
                if (container.width <= 0 || container.height <= 0 || sv.width <= 0 || sv.height <= 0) {
                    return false
                }
                reusableBitmap.eraseColor(0)
                val captured = captureSurfaceViewBitmap(sv, reusableBitmap) ?: return false
                val (vidW, vidH) = surfaceControllerHolder[0]?.currentVideoDimensions() ?: (0 to 0)
                val viewAspect = container.width.toFloat() / container.height.toFloat().coerceAtLeast(1f)
                processCapturedFrame(captured, vidW, vidH, viewAspect, leftFrac, result)
            } else {
                val tv = textureViewHolder[0] ?: return false
                if (!tv.isAvailable || tv.width <= 0 || tv.height <= 0) return false
                reusableBitmap.eraseColor(0)
                val captured = runCatching { tv.getBitmap(reusableBitmap) }.getOrNull() ?: return false
                val (vidW, vidH) = controllerHolder[0]?.currentVideoDimensions() ?: (0 to 0)
                val viewAspect = tv.width.toFloat() / tv.height.toFloat().coerceAtLeast(1f)
                processCapturedFrame(captured, vidW, vidH, viewAspect, leftFrac, result)
            }
        }

        fun currentPlaybackPositionMs(): Long = if (useSurfaceView) {
            surfaceControllerHolder[0]?.currentPlaybackPositionMs() ?: savedSurfacePositionHolder[0].toLong()
        } else {
            controllerHolder[0]?.currentPlaybackPositionMs() ?: 0L
        }

        try {
            if (!ambilightAnimateLive) {
                // Static ~5th-frame mode: wait ~180 ms (~5th frame at 25–30 FPS), capture ONE
                // visible 48x32 frame directly from TextureView (or SurfaceView on API 29+).
                // On API <= 28 with SurfaceView, skip PixelCopy completely and use cached poster
                // or MediaMetadataRetriever to avoid SurfaceFlinger GET_LAST_QUEUED_BUFFER crash.
                var capturedOnce = false
                if (!useSurfaceView || isPixelCopySafeOnApiLevel()) {
                    delay(180L)
                    repeat(6) {
                        if (!isActive || capturedOnce) return@repeat
                        val leftFrac = currentLeftPanelFraction()
                        if (sampleCurrentVideoFrame(leftFrac, samplingResult)) {
                            val data = samplingResult.data ?: return@repeat
                            val cacheKey = buildCacheKey(samplingResult.viewAspect, leftFrac)
                            WallpaperAmbilightCache.put(cacheKey, data)
                            pausedFallbackPublishedHolder[0] = false
                            LiveWallpaperAmbilightBridge.publish(ambilightSourceKey, data)
                            capturedOnce = true
                            return@repeat
                        }
                        delay(120L)
                    }
                }
                if (!capturedOnce && isActive) {
                    val viewAspect = currentViewportAspect()
                    val leftFrac = currentLeftPanelFraction()
                    val cachedPoster = posterBitmap?.asAndroidBitmap()?.takeUnless { it.isRecycled }
                    val fallbackData = withContext(LauncherCpuAffinity.lightPollersDispatcher) {
                        val extractedFrame = if (cachedPoster == null) {
                            extractSmallVideoFrame(File(filePath))
                        } else {
                            null
                        }
                        val frame = cachedPoster ?: extractedFrame ?: return@withContext null
                        try {
                            val (cLeft, cTop, cWidth, cHeight) = computeVisibleWallpaperCropRect(
                                bitmapWidth = frame.width,
                                bitmapHeight = frame.height,
                                viewportAspect = viewAspect,
                                scaleMode = scaleMode,
                            )
                            val cropped = Bitmap.createBitmap(frame, cLeft, cTop, cWidth, cHeight)
                            val working = Bitmap.createScaledBitmap(cropped, AMBILIGHT_WORKING_WIDTH, AMBILIGHT_WORKING_HEIGHT, true)
                            if (cropped !== frame && cropped !== working) cropped.recycle()
                            val px = IntArray(AMBILIGHT_WORKING_WIDTH * AMBILIGHT_WORKING_HEIGHT)
                            working.getPixels(px, 0, AMBILIGHT_WORKING_WIDTH, 0, 0, AMBILIGHT_WORKING_WIDTH, AMBILIGHT_WORKING_HEIGHT)
                            if (working !== frame) working.recycle()
                            computeWallpaperAmbilightDataFromPixels(
                                pixels = px,
                                width = AMBILIGHT_WORKING_WIDTH,
                                height = AMBILIGHT_WORKING_HEIGHT,
                                isDarkTheme = isDarkTheme,
                                leftPanelFraction = leftFrac,
                                mode = ambilightMode,
                                floatingUiOnly = floatingUiEnabled,
                            )
                        } finally {
                            if (extractedFrame != null && !extractedFrame.isRecycled) {
                                extractedFrame.recycle()
                            }
                        }
                    }
                    if (fallbackData != null) {
                        WallpaperAmbilightCache.put(buildCacheKey(viewAspect, leftFrac), fallbackData)
                        pausedFallbackPublishedHolder[0] = false
                        LiveWallpaperAmbilightBridge.publish(ambilightSourceKey, fallbackData)
                    }
                }
                return@LaunchedEffect
            }

            delay(140L)
            while (isActive) {
                val leftFrac = currentLeftPanelFraction()
                val hasActiveHost = if (useSurfaceView) {
                    val container = surfaceContainerHolder[0]
                    container != null && container.width > 0 && container.height > 0
                } else {
                    val tv = textureViewHolder[0]
                    tv != null && tv.isAvailable && tv.width > 0 && tv.height > 0
                }
                if (hasActiveHost && fallbackTimeline == null) {
                    if (sampleCurrentVideoFrame(leftFrac, samplingResult)) {
                        consecutiveEmptySamples = 0
                        if (samplingResult.frameChanged) {
                            val data = samplingResult.data
                            if (data != null) {
                                val cacheKey = buildCacheKey(samplingResult.viewAspect, leftFrac)
                                if (WallpaperAmbilightCache.get(cacheKey) == null) {
                                    WallpaperAmbilightCache.put(
                                        cacheKey,
                                        data.detachedBitmapsForCache(),
                                    )
                                }
                                pausedFallbackPublishedHolder[0] = false
                                val published = LiveWallpaperAmbilightBridge.publish(
                                    ambilightSourceKey,
                                    data,
                                    isLiveFrame = true,
                                )
                                if (published) {
                                    samplingResult.framePixels?.let {
                                        workspace.commitPublishedPixels(it)
                                    }
                                }
                            }
                        }
                    } else {
                        consecutiveEmptySamples++
                        if (consecutiveEmptySamples >= 3) {
                            val viewAspect = currentViewportAspect()
                            fallbackTimeline = withContext(LauncherCpuAffinity.lightPollersDispatcher) {
                                extractVideoAmbilightTimeline(
                                    file = File(filePath),
                                    isDarkTheme = isDarkTheme,
                                    scaleMode = scaleMode,
                                    viewportAspect = viewAspect,
                                    leftPanelFraction = leftFrac,
                                    mode = ambilightMode,
                                    floatingUiOnly = floatingUiEnabled,
                                )
                            }
                        }
                    }
                }

                val timeline = fallbackTimeline
                if (timeline != null && timeline.isNotEmpty()) {
                    val posMs = currentPlaybackPositionMs()
                    var idx = 0
                    for (i in timeline.indices) {
                        if (timeline[i].first <= posMs) idx = i else break
                    }
                    if (idx != lastPublishedTimelineIdx) {
                        lastPublishedTimelineIdx = idx
                        pausedFallbackPublishedHolder[0] = false
                        LiveWallpaperAmbilightBridge.publish(ambilightSourceKey, timeline[idx].second)
                    }
                }
                delay(wallpaperAmbilightSampleIntervalMs(ambilightLiveFps))
            }
        } finally {
            if (!reusableBitmap.isRecycled) {
                reusableBitmap.recycle()
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            controllerHolder[0]?.destroy()
            controllerHolder[0] = null
            textureViewHolder[0] = null
            surfaceControllerHolder[0]?.destroy()
            surfaceControllerHolder[0] = null
            surfaceContainerHolder[0] = null
        }
    }

    Box(modifier = modifier.clipToBounds()) {
        val backingBitmap = posterBitmap ?: fallbackBitmap
        val blurredBackingBitmap by produceState<ImageBitmap?>(
            initialValue = null,
            key1 = backingBitmap,
        ) {
            val src = backingBitmap
            value = if (src != null) {
                withContext(LauncherCpuAffinity.lightPollersDispatcher) {
                    createSubtleBlurredWallpaperBitmap(src)
                }
            } else {
                null
            }
        }

        if (useSurfaceView) {
            key(true) {
                if (shouldMountSurfaceView) {
                    AndroidView(
                        factory = { ctx ->
                            surfaceControllerHolder[0]?.destroy()
                            LiveVideoSurfaceContainerView(ctx).apply {
                                surfaceView.visibility = View.VISIBLE
                                surfaceContainerHolder[0] = this
                                val ctrl = LiveVideoSurfaceWallpaperController(
                                    containerView = this,
                                    initialFilePath = filePath,
                                    initialWallpaperRevision = wallpaperRevision,
                                    initialPositionMs = savedSurfacePositionHolder[0],
                                    onPositionSaved = { pos -> savedSurfacePositionHolder[0] = pos },
                                    onFirstFrameRendered = { visible -> isVideoFrameVisible = visible },
                                    onPlaybackError = {
                                        isVideoFrameVisible = false
                                        playbackFailed = true
                                    },
                                )
                                surfaceControllerHolder[0] = ctrl
                                ctrl.update(filePath, wallpaperRevision, scaleMode, surfaceControllerPaused)
                            }
                        },
                        update = {
                            surfaceControllerHolder[0]?.update(filePath, wallpaperRevision, scaleMode, surfaceControllerPaused)
                        },
                        onRelease = {
                            surfaceControllerHolder[0]?.destroy()
                            surfaceControllerHolder[0] = null
                            surfaceContainerHolder[0] = null
                            isVideoFrameVisible = false
                        },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }

            if (backingBitmap != null && (!shouldMountSurfaceView || !isVideoFrameVisible || effectivePaused)) {
                Image(
                    bitmap = backingBitmap,
                    contentDescription = null,
                    contentScale = scaleMode.toComposeContentScale(),
                    modifier = Modifier.fillMaxSize(),
                )
            }
        } else {
            if (backingBitmap != null) {
                Image(
                    bitmap = backingBitmap,
                    contentDescription = null,
                    contentScale = scaleMode.toComposeContentScale(),
                    modifier = Modifier.fillMaxSize(),
                )
            }

            key(false) {
                if (!playbackFailed) {
                    AndroidView(
                        factory = { ctx ->
                            controllerHolder[0]?.destroy()
                            TextureView(ctx).apply {
                                isOpaque = false
                                visibility = resolveLiveVideoTextureVisibility(effectivePaused)
                                textureViewHolder[0] = this
                                val ctrl = LiveVideoWallpaperController(
                                    textureView = this,
                                    onFirstFrameRendered = { visible -> isVideoFrameVisible = visible },
                                    onPlaybackError = {
                                        isVideoFrameVisible = false
                                        playbackFailed = true
                                    },
                                )
                                controllerHolder[0] = ctrl
                                ctrl.update(filePath, wallpaperRevision, scaleMode, effectivePaused)
                            }
                        },
                        update = { tv ->
                            val targetVisibility = resolveLiveVideoTextureVisibility(effectivePaused)
                            if (tv.visibility != targetVisibility) {
                                tv.visibility = targetVisibility
                            }
                            controllerHolder[0]?.update(filePath, wallpaperRevision, scaleMode, effectivePaused)
                        },
                        onRelease = {
                            controllerHolder[0]?.destroy()
                            controllerHolder[0] = null
                            textureViewHolder[0] = null
                        },
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer { alpha = if (isVideoFrameVisible) 1f else 0f },
                    )
                }
            }
        }

        WallpaperAppOpenBlurOverlay(
            blurredBitmap = blurredBackingBitmap,
            scaleMode = scaleMode,
            blurAlphaState = blurAlphaState,
        )
    }
}

internal fun resolveLiveVideoTextureVisibility(paused: Boolean): Int =
    if (paused) View.INVISIBLE else View.VISIBLE

@Composable
private fun AnimatedImageWallpaperLayer(
    filePath: String,
    wallpaperRevision: Int,
    isDarkTheme: Boolean,
    scaleMode: WallpaperScaleMode,
    paused: Boolean,
    shouldBlurForAppOpen: Boolean,
    blurAlphaState: State<Float>,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var decodeCompleted by remember(filePath, wallpaperRevision) {
        mutableStateOf(false)
    }
    val decodedDrawable by produceState<Drawable?>(
        initialValue = null,
        key1 = filePath,
        key2 = wallpaperRevision,
    ) {
        value = withContext(Dispatchers.IO) {
            decodeAnimatedWallpaperDrawable(File(filePath))
        }
        decodeCompleted = true
    }
    LaunchedEffect(decodeCompleted, decodedDrawable, filePath, wallpaperRevision, isDarkTheme, scaleMode) {
        if (!decodeCompleted) {
            LauncherDesktopWallpaperReadiness.markNotReady()
        } else {
            withFrameNanos { }
            LauncherDesktopWallpaperReadiness.markReady()
        }
    }

    DisposableEffect(decodedDrawable) {
        onDispose {
            (decodedDrawable as? AnimatedImageDrawable)?.stop()
        }
    }

    LaunchedEffect(decodedDrawable, paused) {
        val animated = decodedDrawable as? AnimatedImageDrawable ?: return@LaunchedEffect
        animated.repeatCount = AnimatedImageDrawable.REPEAT_INFINITE
        if (paused) {
            if (animated.isRunning) animated.stop()
        } else {
            if (!animated.isRunning) animated.start()
        }
    }

    val ambilightRevision by LauncherAppConfigStore.wallpaperAmbilightRevisionFlow
        .collectAsStateWithLifecycle()
    val floatingUiRevision by LauncherAppConfigStore.experimentalFloatingUiRevisionFlow
        .collectAsStateWithLifecycle()
    val userAmbilightMode = remember(context, ambilightRevision) {
        LauncherAppConfigStore.wallpaperAmbilightMode(context)
    }
    val floatingUiEnabled = remember(context, floatingUiRevision) {
        LauncherAppConfigStore.experimentalFloatingUi(context)
    }
    val ambilightMode = resolveAmbilightComputeMode(userAmbilightMode, floatingUiEnabled)
    val ambilightAnimateLive = remember(context, ambilightRevision) {
        LauncherAppConfigStore.wallpaperAmbilightAnimateLive(context)
    }
    val ambilightLiveFps = remember(context, ambilightRevision) {
        LauncherAppConfigStore.wallpaperAmbilightAnimateLiveFps(context)
    }
    val ambilightSourceKey = LiveWallpaperAmbilightBridge.buildSourceKey(
        uri = filePath,
        wallpaperRevision = wallpaperRevision,
        isDarkTheme = isDarkTheme,
        mode = ambilightMode,
        scaleMode = scaleMode,
        floatingUiOnly = floatingUiEnabled,
    )

    DisposableEffect(ambilightSourceKey) {
        onDispose {
            LiveWallpaperAmbilightBridge.clear(ambilightSourceKey)
        }
    }

    fun currentLeftPanelFraction(): Float {
        val leftW = LauncherEmbeddedBoundsState.leftPanelBounds?.width()?.toFloat() ?: 0f
        val totalW = LauncherEmbeddedBoundsState.contentRowBounds?.width()?.toFloat()
            ?: LauncherEmbeddedBoundsState.screenBounds?.width()?.toFloat()
            ?: 0f
        return if (leftW > 1f && totalW > 1f) (leftW / totalW).coerceIn(0f, 0.55f) else 0f
    }

    fun currentViewportAspect(): Float {
        val preferredBounds = if (floatingUiEnabled) {
            LauncherEmbeddedBoundsState.screenBounds ?: LauncherEmbeddedBoundsState.embeddedZoneBounds
        } else {
            LauncherEmbeddedBoundsState.embeddedZoneBounds
        }
        return if (preferredBounds != null && preferredBounds.width() > 0 && preferredBounds.height() > 0) {
            preferredBounds.width().toFloat() / preferredBounds.height().toFloat().coerceAtLeast(1f)
        } else {
            16f / 9f
        }
    }

    fun buildCacheKey(leftFrac: Float): String = buildWallpaperAmbilightCacheKey(
        activeWallpaperUri = filePath,
        isDarkTheme = isDarkTheme,
        scaleMode = scaleMode,
        viewportAspect = currentViewportAspect(),
        leftPanelFraction = leftFrac,
        mode = ambilightMode,
        floatingUiOnly = floatingUiEnabled,
    )

    // When animated GIF/WebP playback is paused (e.g. an app is open on screen and the theme
    // switches), publish a single frame from cache or the decoded drawable so floating panels
    // immediately pick up the new theme's wallpaper blur.
    LaunchedEffect(
        ambilightMode,
        paused,
        decodedDrawable,
        ambilightSourceKey,
        filePath,
        isDarkTheme,
        scaleMode,
        floatingUiEnabled,
    ) {
        val currentDrawable = decodedDrawable ?: return@LaunchedEffect
        if (!shouldPublishPausedLiveAmbilight(
                ambilightMode = ambilightMode,
                pausedOrFailed = paused,
                hasRealBridgeEntry = LiveWallpaperAmbilightBridge.hasEntryFor(ambilightSourceKey),
            )
        ) {
            return@LaunchedEffect
        }

        val leftFrac = currentLeftPanelFraction()
        val cachedKey = buildCacheKey(leftFrac)
        WallpaperAmbilightCache.get(cachedKey)?.let { cached ->
            LiveWallpaperAmbilightBridge.publish(ambilightSourceKey, cached)
            return@LaunchedEffect
        }

        val dw = currentDrawable.intrinsicWidth
        val dh = currentDrawable.intrinsicHeight
        if (dw <= 0 || dh <= 0) return@LaunchedEffect

        val scale = minOf(1f, MAX_ANIMATED_PAUSE_SAMPLE_DIM.toFloat() / maxOf(dw, dh))
        val bw = (dw * scale).roundToInt().coerceAtLeast(1)
        val bh = (dh * scale).roundToInt().coerceAtLeast(1)
        val viewAspect = currentViewportAspect()
        val snapshot = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
        val previewData = try {
            val canvas = Canvas(snapshot)
            val savedBounds = currentDrawable.copyBounds()
            runCatching {
                currentDrawable.setBounds(0, 0, bw, bh)
                currentDrawable.draw(canvas)
            }
            currentDrawable.bounds = savedBounds
            withContext(LauncherCpuAffinity.lightPollersDispatcher) {
                computeWallpaperAmbilightDataFromBitmap(
                    sourceBitmap = snapshot,
                    isDarkTheme = isDarkTheme,
                    scaleMode = scaleMode,
                    viewportAspect = viewAspect,
                    leftPanelFraction = leftFrac,
                    mode = ambilightMode,
                    floatingUiOnly = floatingUiEnabled,
                )
            }
        } finally {
            if (!snapshot.isRecycled) snapshot.recycle()
        }
        if (previewData != null && isActive) {
            LiveWallpaperAmbilightBridge.publish(ambilightSourceKey, previewData)
        }
    }

    val ambilightAnimSamplingActive = ambilightMode != WallpaperAmbilightMode.OFF &&
        !paused &&
        decodedDrawable != null

    LaunchedEffect(
        ambilightAnimSamplingActive,
        ambilightAnimateLive,
        ambilightLiveFps,
        decodedDrawable,
        filePath,
        wallpaperRevision,
        isDarkTheme,
        scaleMode,
        ambilightMode,
        floatingUiEnabled,
    ) {
        val currentDrawable = decodedDrawable ?: return@LaunchedEffect
        if (!ambilightAnimSamplingActive) return@LaunchedEffect

        if (!ambilightAnimateLive) {
            val cachedKey = buildCacheKey(currentLeftPanelFraction())
            WallpaperAmbilightCache.get(cachedKey)?.let { cached ->
                LiveWallpaperAmbilightBridge.publish(ambilightSourceKey, cached)
                return@LaunchedEffect
            }
        }

        val reusableBitmap = Bitmap.createBitmap(
            AMBILIGHT_WORKING_WIDTH,
            AMBILIGHT_WORKING_HEIGHT,
            Bitmap.Config.ARGB_8888,
        )
        val drawCanvas = Canvas(reusableBitmap)
        val workspace = LiveAmbilightWorkspace()
        val samplingResult = LiveAmbilightSampleResult()

        suspend fun sampleAnimatedFrame(
            leftFrac: Float,
            result: LiveAmbilightSampleResult,
        ): Boolean {
            val dw = currentDrawable.intrinsicWidth
            val dh = currentDrawable.intrinsicHeight
            if (dw <= 0 || dh <= 0) return false
            val savedBounds = currentDrawable.copyBounds()
            runCatching {
                val params = computeDrawableMatrixParams(
                    viewWidth = AMBILIGHT_WORKING_WIDTH,
                    viewHeight = AMBILIGHT_WORKING_HEIGHT,
                    drawableWidth = dw,
                    drawableHeight = dh,
                    scaleMode = scaleMode,
                )
                reusableBitmap.eraseColor(android.graphics.Color.BLACK)
                drawCanvas.save()
                drawCanvas.translate(params.translateX, params.translateY)
                drawCanvas.scale(params.scaleX, params.scaleY)
                currentDrawable.setBounds(0, 0, dw, dh)
                currentDrawable.draw(drawCanvas)
                drawCanvas.restore()
            }
            currentDrawable.bounds = savedBounds
            reusableBitmap.getPixels(
                workspace.rawPixels,
                0,
                AMBILIGHT_WORKING_WIDTH,
                0,
                0,
                AMBILIGHT_WORKING_WIDTH,
                AMBILIGHT_WORKING_HEIGHT,
            )
            if (!hasVisibleFrameContent(workspace.rawPixels)) return false
            result.frameChanged = false
            result.data = null
            result.framePixels = null
            return withContext(LauncherCpuAffinity.lightPollersDispatcher) {
                val framePixels = if (ambilightMode == WallpaperAmbilightMode.BLURRED_WALLPAPER) {
                    val previous = if (workspace.hasBlendedPixels) workspace.blendedPixels else null
                    blendPixelBuffers(
                        previous = previous,
                        current = workspace.rawPixels,
                        blendFactor = 0.55f,
                        outPixels = workspace.blendedPixels,
                    ).also { workspace.hasBlendedPixels = true }
                } else {
                    workspace.rawPixels
                }
                val previousPublished = if (workspace.hasPublishedPixels) {
                    workspace.lastPublishedPixels
                } else {
                    null
                }
                if (!hasSignificantAmbilightFrameDelta(previousPublished, framePixels)) {
                    return@withContext true
                }
                result.framePixels = framePixels
                result.data = computeWallpaperAmbilightDataFromPixels(
                    pixels = framePixels,
                    width = AMBILIGHT_WORKING_WIDTH,
                    height = AMBILIGHT_WORKING_HEIGHT,
                    isDarkTheme = isDarkTheme,
                    leftPanelFraction = leftFrac,
                    mode = ambilightMode,
                    floatingUiOnly = floatingUiEnabled,
                    workspace = workspace,
                )
                result.frameChanged = true
                true
            }
        }

        try {
            if (!ambilightAnimateLive) {
                delay(180L)
                var capturedOnce = false
                repeat(4) {
                    if (!isActive || capturedOnce) return@repeat
                    val leftFrac = currentLeftPanelFraction()
                    if (sampleAnimatedFrame(leftFrac, samplingResult)) {
                        val data = samplingResult.data ?: return@repeat
                        WallpaperAmbilightCache.put(buildCacheKey(leftFrac), data)
                        LiveWallpaperAmbilightBridge.publish(ambilightSourceKey, data)
                        capturedOnce = true
                        return@repeat
                    }
                    delay(120L)
                }
                return@LaunchedEffect
            }

            while (isActive) {
                val leftFrac = currentLeftPanelFraction()
                if (sampleAnimatedFrame(leftFrac, samplingResult) && samplingResult.frameChanged) {
                    val data = samplingResult.data
                    if (data != null) {
                        val cacheKey = buildCacheKey(leftFrac)
                        if (WallpaperAmbilightCache.get(cacheKey) == null) {
                            WallpaperAmbilightCache.put(cacheKey, data.detachedBitmapsForCache())
                        }
                        val published = LiveWallpaperAmbilightBridge.publish(
                            ambilightSourceKey,
                            data,
                            isLiveFrame = true,
                        )
                        if (published) {
                            samplingResult.framePixels?.let {
                                workspace.commitPublishedPixels(it)
                            }
                        }
                    }
                }
                delay(wallpaperAmbilightSampleIntervalMs(ambilightLiveFps))
            }
        } finally {
            if (!reusableBitmap.isRecycled) {
                reusableBitmap.recycle()
            }
        }
    }

    val drawable = decodedDrawable
    var blurredDrawableBitmap by remember(filePath, wallpaperRevision, isDarkTheme) {
        mutableStateOf<ImageBitmap?>(null)
    }
    LaunchedEffect(drawable, shouldBlurForAppOpen) {
        if (drawable == null) {
            blurredDrawableBitmap = null
            return@LaunchedEffect
        }
        if (shouldBlurForAppOpen || blurredDrawableBitmap == null) {
            val snapshot = captureDrawableSubtleBlurSource(drawable) ?: return@LaunchedEffect
            val blurred = withContext(LauncherCpuAffinity.lightPollersDispatcher) {
                try {
                    createSubtleBlurredBitmapFromAndroidBitmap(snapshot)
                } finally {
                    if (!snapshot.isRecycled) snapshot.recycle()
                }
            }
            if (blurred != null) {
                blurredDrawableBitmap = blurred
            }
        }
    }
    if (drawable == null) {
        val fallback by produceState<ImageBitmap?>(initialValue = null, key1 = context, key2 = isDarkTheme) {
            value = withContext(Dispatchers.IO) { loadWallpaperImageBitmap(context, "", isDarkTheme) }
        }
        val blurredFallback by produceState<ImageBitmap?>(initialValue = null, key1 = fallback) {
            val src = fallback
            value = if (src != null) {
                withContext(LauncherCpuAffinity.lightPollersDispatcher) {
                    createSubtleBlurredWallpaperBitmap(src)
                }
            } else {
                null
            }
        }
        val fb = fallback
        if (fb != null) {
            Box(modifier = modifier.clipToBounds()) {
                Image(
                    bitmap = fb,
                    contentDescription = null,
                    contentScale = scaleMode.toComposeContentScale(),
                    modifier = Modifier.fillMaxSize(),
                )
                WallpaperAppOpenBlurOverlay(
                    blurredBitmap = blurredFallback,
                    scaleMode = scaleMode,
                    blurAlphaState = blurAlphaState,
                )
            }
        }
        return
    }

    Box(modifier = modifier.clipToBounds()) {
        AndroidView(
            factory = { ctx ->
                ScaledDrawableImageView(ctx).apply {
                    setWallpaperScaleMode(scaleMode)
                    setImageDrawable(drawable)
                }
            },
            update = { view ->
                view.setWallpaperScaleMode(scaleMode)
                if (view.drawable !== drawable) {
                    view.setImageDrawable(drawable)
                }
            },
            onRelease = { view ->
                (view.drawable as? AnimatedImageDrawable)?.stop()
                view.setImageDrawable(null)
            },
            modifier = Modifier.fillMaxSize(),
        )
        WallpaperAppOpenBlurOverlay(
            blurredBitmap = blurredDrawableBitmap,
            scaleMode = scaleMode,
            blurAlphaState = blurAlphaState,
        )
    }
}
