package vad.dashing.tbox.ui.launcher

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import kotlin.coroutines.resume
import kotlin.math.roundToInt

private const val TAG = "WallpaperTranscoder"
private const val PROGRESS_POLL_INTERVAL_MS = 250L

internal enum class WallpaperVideoCandidate {
    TRANSCODED,
    ORIGINAL,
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

internal fun resolveWallpaperVideoTargetHeight(context: Context): Int {
    val density = context.resources.displayMetrics.density
    val screenHeightPx = LauncherEmbeddedBoundsState.screenBounds?.height()
        ?: context.resources.displayMetrics.heightPixels
    return computeWallpaperVideoTargetHeight(
        topHeaderBottomPx = LauncherEmbeddedBoundsState.topHeaderBottomPx,
        bottomBarTopPx = LauncherEmbeddedBoundsState.bottomBarTopPx,
        screenHeightPx = screenHeightPx,
        fallbackTopPx = (LauncherAppConfigStore.topBarHeightDp(context) * density).roundToInt(),
        fallbackBottomPx = (LauncherAppConfigStore.bottomBarHeightDp(context) * density).roundToInt(),
    )
}

@androidx.annotation.OptIn(UnstableApi::class)
internal suspend fun transcodeWallpaperVideo(
    context: Context,
    inputFile: File,
    outputFile: File,
    targetHeightPx: Int,
    onProgress: (Int) -> Unit,
): Boolean = suspendCancellableCoroutine { continuation ->
    check(Looper.myLooper() == Looper.getMainLooper()) { "Transformer must run on the main thread" }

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
        val editedMediaItem = EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(inputFile)))
            .setRemoveAudio(true)
            .setFrameRate(VIDEO_TARGET_FPS)
            .setEffects(
                Effects(
                    emptyList(),
                    listOf(Presentation.createForHeight(targetHeightPx)),
                ),
            )
            .build()
        val newTransformer = Transformer.Builder(context)
            .setVideoMimeType(MimeTypes.VIDEO_H264)
            .addListener(
                object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, result: ExportResult) {
                        finish(success = true)
                    }

                    override fun onError(
                        composition: Composition,
                        result: ExportResult,
                        exception: ExportException,
                    ) {
                        Log.w(TAG, "Video export failed for ${inputFile.name}", exception)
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
        newTransformer.start(editedMediaItem, outputFile.absolutePath)
        handler.postDelayed(progressPoller, PROGRESS_POLL_INTERVAL_MS)
    } catch (error: Exception) {
        Log.w(TAG, "Unable to start video export for ${inputFile.name}", error)
        runCatching { outputFile.delete() }
        finish(success = false)
    }
}

internal fun validateTranscodedWallpaperVideo(file: File): Boolean {
    if (!file.isFile || file.length() <= 0L) return false
    val extractor = MediaExtractor()
    try {
        extractor.setDataSource(file.absolutePath)
        var hasH264Video = false
        for (index in 0 until extractor.trackCount) {
            val format = extractor.getTrackFormat(index)
            val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
            if (mime.startsWith("audio/")) return false
            if (mime.startsWith("video/")) {
                if (hasH264Video || mime != MimeTypes.VIDEO_H264) return false
                if (format.getInteger(MediaFormat.KEY_WIDTH) <= 0 ||
                    format.getInteger(MediaFormat.KEY_HEIGHT) <= 0
                ) {
                    return false
                }
                val frameRate = if (format.containsKey(MediaFormat.KEY_FRAME_RATE)) {
                    runCatching { format.getFloat(MediaFormat.KEY_FRAME_RATE) }.recoverCatching {
                        format.getInteger(MediaFormat.KEY_FRAME_RATE).toFloat()
                    }.getOrDefault(0f)
                } else {
                    0f
                }
                if (frameRate > VIDEO_TARGET_FPS + 0.01f) return false
                hasH264Video = true
            }
        }
        if (!hasH264Video) return false
    } catch (error: Exception) {
        Log.w(TAG, "Invalid exported video ${file.name}", error)
        return false
    } finally {
        runCatching { extractor.release() }
    }

    val retriever = MediaMetadataRetriever()
    return try {
        retriever.setDataSource(file.absolutePath)
        val frame = retriever.getFrameAtTime(0L) ?: return false
        frame.recycle()
        true
    } catch (error: Exception) {
        Log.w(TAG, "Exported video is not decodable ${file.name}", error)
        false
    } finally {
        runCatching { retriever.release() }
    }
}
