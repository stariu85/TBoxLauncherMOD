package vad.dashing.tbox.ui.launcher

import android.graphics.Bitmap
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.nio.ByteBuffer
import kotlin.math.max
import kotlin.math.roundToInt

internal data class ProgramWindowSnapshot(
    val packageName: String,
    val generation: Long,
    val imageBitmap: ImageBitmap,
)

/**
 * In-memory cache of the latest captured real app frame per desktop program-window widget.
 *
 * Used so program-window cards:
 * - glide smoothly behind the ADAS panel during page swipes showing their last frame over the
 *   frosted matte card instead of a solid black rectangle;
 * - keep showing their last frame (or matte placeholder on cold launch) until the reattached
 *   GL renderer delivers the first real non-black frame after page return / resume.
 */
internal object LauncherProgramWindowSnapshotStore {
    private val lock = Any()
    private val _snapshots = MutableStateFlow<Map<String, ProgramWindowSnapshot>>(emptyMap())
    val snapshots: StateFlow<Map<String, ProgramWindowSnapshot>> = _snapshots.asStateFlow()
    private val capturers = mutableMapOf<String, () -> Boolean>()

    fun put(
        windowId: String,
        packageName: String,
        generation: Long,
        bitmap: Bitmap,
    ) {
        if (windowId.isBlank() || packageName.isBlank() || bitmap.isRecycled) return
        val entry = ProgramWindowSnapshot(
            packageName = packageName,
            generation = generation,
            imageBitmap = bitmap.asImageBitmap(),
        )
        synchronized(lock) {
            _snapshots.value = _snapshots.value + (windowId to entry)
        }
    }

    fun registerCapturer(windowId: String, capturer: () -> Boolean) {
        if (windowId.isBlank()) return
        synchronized(lock) {
            capturers[windowId] = capturer
        }
    }

    fun unregisterCapturer(windowId: String, capturer: () -> Boolean) {
        if (windowId.isBlank()) return
        synchronized(lock) {
            if (capturers[windowId] === capturer) {
                capturers.remove(windowId)
            }
        }
    }

    /**
     * Synchronously captures a fresh snapshot from the currently mounted host for [windowId]
     * if one is registered. Returns `true` if a fresh (or already up-to-date) snapshot exists.
     */
    fun captureNow(windowId: String): Boolean {
        if (windowId.isBlank()) return false
        val capturer = synchronized(lock) { capturers[windowId] } ?: return false
        return runCatching { capturer() }.getOrDefault(false)
    }

    /**
     * Synchronously captures fresh snapshots from all currently mounted program-window hosts.
     * Invoked before switching desktop pages to snapshot mode on confirmed scroll start.
     */
    fun captureAllNow() {
        val snapshotCapturers = synchronized(lock) { capturers.values.toList() }
        snapshotCapturers.forEach { capturer ->
            runCatching { capturer() }
        }
    }

    fun clear(windowId: String) {
        if (windowId.isBlank()) return
        synchronized(lock) {
            if (windowId in _snapshots.value) {
                _snapshots.value = _snapshots.value - windowId
            }
        }
    }

    fun clearAll() {
        synchronized(lock) {
            if (_snapshots.value.isNotEmpty()) {
                _snapshots.value = emptyMap()
            }
        }
    }
}

internal data class ProgramWindowSurfaceState(
    val mountSurfaceHost: Boolean,
    val handoffToSnapshot: Boolean,
    val renderBackdropAndSnapshot: Boolean,
)

/**
 * Coordinates the handoff from a live top-z `SurfaceView`/`TextureView` to the Compose
 * frosted backdrop + snapshot so the host stays alive until the snapshot layer underneath
 * has been rendered and submitted to SurfaceFlinger.
 */
internal fun resolveProgramWindowSurfaceState(
    wantSurfaceHost: Boolean,
    wasSurfaceHostMounted: Boolean,
    hasLiveFirstFrame: Boolean,
    handoffReadyToUnmount: Boolean,
    forceImmediateUnmount: Boolean,
): ProgramWindowSurfaceState {
    if (wantSurfaceHost) {
        return ProgramWindowSurfaceState(
            mountSurfaceHost = true,
            handoffToSnapshot = false,
            renderBackdropAndSnapshot = !hasLiveFirstFrame,
        )
    }
    val keepAliveForHandoff = wasSurfaceHostMounted &&
        hasLiveFirstFrame &&
        !handoffReadyToUnmount &&
        !forceImmediateUnmount
    return ProgramWindowSurfaceState(
        mountSurfaceHost = keepAliveForHandoff,
        handoffToSnapshot = keepAliveForHandoff,
        renderBackdropAndSnapshot = true,
    )
}

internal fun shouldRenderProgramWindowBackdropAndSnapshot(
    liveSessionPresent: Boolean,
    hasLiveFirstFrame: Boolean,
    handoffToSnapshot: Boolean = false,
): Boolean = handoffToSnapshot || !(liveSessionPresent && hasLiveFirstFrame)

internal fun shouldDeferProgramWindowPause(
    reason: VdPauseReason,
    hasAttachedSurface: Boolean,
): Boolean = hasAttachedSurface &&
    (reason == VdPauseReason.OVERLAY_COVERED || reason == VdPauseReason.MAIN_VD_VISIBLE)

internal fun computeProgramWindowSnapshotDimensions(
    width: Int,
    height: Int,
    maxDim: Int = 480,
): Pair<Int, Int> {
    if (width <= 0 || height <= 0 || maxDim <= 0) return 0 to 0
    val longest = max(width, height)
    if (longest <= maxDim) return width to height
    val scale = maxDim.toFloat() / longest.toFloat()
    val outW = (width * scale).roundToInt().coerceIn(1, maxDim)
    val outH = (height * scale).roundToInt().coerceIn(1, maxDim)
    return outW to outH
}

internal fun isBitmapNonBlack(
    bitmap: Bitmap,
    sampleGridSize: Int = 16,
    channelThreshold: Int = 10,
    minNonBlackPixels: Int = 2,
): Boolean {
    if (bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) return false
    val cols = sampleGridSize.coerceIn(1, bitmap.width)
    val rows = sampleGridSize.coerceIn(1, bitmap.height)
    val stepX = (bitmap.width / cols).coerceAtLeast(1)
    val stepY = (bitmap.height / rows).coerceAtLeast(1)
    var nonBlack = 0
    var y = 0
    while (y < bitmap.height) {
        var x = 0
        while (x < bitmap.width) {
            val pixel = bitmap.getPixel(x, y)
            val r = (pixel ushr 16) and 0xFF
            val g = (pixel ushr 8) and 0xFF
            val b = pixel and 0xFF
            if (r > channelThreshold || g > channelThreshold || b > channelThreshold) {
                nonBlack += 1
                if (nonBlack >= minNonBlackPixels) return true
            }
            x += stepX
        }
        y += stepY
    }
    return false
}

internal fun isRgbaBufferNonBlack(
    rgbaBuffer: ByteBuffer,
    pixelCount: Int,
    sampleStep: Int = 1,
    channelThreshold: Int = 10,
    minNonBlackPixels: Int = 2,
): Boolean {
    val step = sampleStep.coerceAtLeast(1)
    val maxPixels = minOf(pixelCount, rgbaBuffer.capacity() / 4)
    if (maxPixels <= 0) return false
    var nonBlack = 0
    var i = 0
    while (i < maxPixels) {
        val base = i * 4
        val r = rgbaBuffer.get(base).toInt() and 0xFF
        val g = rgbaBuffer.get(base + 1).toInt() and 0xFF
        val b = rgbaBuffer.get(base + 2).toInt() and 0xFF
        if (r > channelThreshold || g > channelThreshold || b > channelThreshold) {
            nonBlack += 1
            if (nonBlack >= minNonBlackPixels) return true
        }
        i += step
    }
    return false
}
