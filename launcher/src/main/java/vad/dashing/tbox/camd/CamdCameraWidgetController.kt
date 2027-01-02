package vad.dashing.tbox.camd

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import vad.dashing.tbox.DclLogRecorder
import vad.dashing.tbox.mbcan.UniversalCanRepository
import vad.dashing.tbox.ui.launcher.LauncherAppConfigStore
import vad.dashing.tbox.ui.launcher.LauncherAvmRepository

internal const val CAMD_PHOTO_DIR_NAME = "DCLPhoto"
internal const val CAMD_VIDEO_DIR_NAME = "DCLVideo"
internal const val CAMD_MEDIA_MAX_FILES = 20
internal const val CAMD_WIDGET_VIDEO_DURATION_MIN = 1
internal const val CAMD_WIDGET_VIDEO_DURATION_MAX_FINITE = 30
internal const val CAMD_WIDGET_VIDEO_DURATION_INFINITE = 31
internal const val CAMD_WIDGET_DEFAULT_VIDEO_DURATION_MIN = 5
internal const val CAMD_WIDGET_VIDEO_AUTO_STOP_MS = CAMD_WIDGET_DEFAULT_VIDEO_DURATION_MIN * 60 * 1000L
internal const val CAMD_DEFAULT_FRAME_ASPECT = 16f / 9f
private const val CAMD_WIDGET_AVM_STOP_POLL_MS = 500L
private const val CAMD_WIDGET_MAX_SNAP_BYTES = 8L * 1024L * 1024L

internal fun clampCamdWidgetVideoDurationMinutes(minutes: Int): Int =
    minutes.coerceIn(CAMD_WIDGET_VIDEO_DURATION_MIN, CAMD_WIDGET_VIDEO_DURATION_INFINITE)

internal fun isCamdWidgetVideoDurationInfinite(minutes: Int): Boolean =
    clampCamdWidgetVideoDurationMinutes(minutes) >= CAMD_WIDGET_VIDEO_DURATION_INFINITE

/**
 * Returns true when video recording started from the camera widget must be stopped because
 * stock AVM is active or should activate according to the user's stock AVM settings.
 */
internal fun shouldStopWidgetVideoForStockAvmSettings(
    isAvmActive: Boolean,
    autoAvmEnabled: Boolean,
    autoAvmHoldOff: Boolean?,
): Boolean = isAvmActive || (autoAvmEnabled && autoAvmHoldOff == false)

internal data class CamdMediaEntry(
    val id: String,
    val name: String,
    val lastModifiedMs: Long,
)

internal data class CamdWidgetOpenCommand(
    val command: String,
    val resolvedCameraId: Int?,
)

internal fun sanitizeCamdPresetForFileName(presetOrId: String): String {
    val clean = presetOrId.trim().lowercase(Locale.US)
        .replace(Regex("[^a-z0-9_]+"), "_")
        .trim('_')
    return clean.ifEmpty { "front" }
}

internal fun buildCamdWidgetPhotoFileName(presetOrId: String, timestampMs: Long): String {
    val safeTag = sanitizeCamdPresetForFileName(presetOrId)
    val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date(timestampMs))
    return "dcl_cam_${safeTag}_$stamp.jpg"
}

/**
 * Computes a centered crop rectangle (fraction 0..1) so that when `camd` stretches the cropped
 * frame onto a widget of size [targetWidthPx] x [targetHeightPx], the camera image fills the full
 * widget area centered on both axes without aspect-ratio distortion (analogous to ContentScale.Crop).
 */
internal fun computeCenteredFillCrop(
    frameAspect: Float,
    targetWidthPx: Float,
    targetHeightPx: Float,
): CamdCrop {
    if (frameAspect <= 0f || !frameAspect.isFinite() ||
        targetWidthPx <= 0f || !targetWidthPx.isFinite() ||
        targetHeightPx <= 0f || !targetHeightPx.isFinite()
    ) {
        return CamdCrop(0f, 0f, 1f, 1f)
    }
    val targetAspect = targetWidthPx / targetHeightPx
    if (abs(targetAspect - frameAspect) < 0.01f) {
        return CamdCrop(0f, 0f, 1f, 1f)
    }
    return if (targetAspect > frameAspect) {
        // Widget is wider than camera frame: fill width, crop top & bottom evenly.
        val ch = (frameAspect / targetAspect).coerceIn(0.05f, 1f)
        CamdCrop(
            cx = 0f,
            cy = (1f - ch) / 2f,
            cw = 1f,
            ch = ch,
        )
    } else {
        // Widget is taller/narrower than camera frame: fill height, crop left & right evenly.
        val cw = (targetAspect / frameAspect).coerceIn(0.05f, 1f)
        CamdCrop(
            cx = (1f - cw) / 2f,
            cy = 0f,
            cw = cw,
            ch = 1f,
        )
    }
}

internal fun isFullFrameCrop(crop: CamdCrop): Boolean =
    abs(crop.cx) < 0.005f &&
        abs(crop.cy) < 0.005f &&
        crop.cw >= 0.995f &&
        crop.ch >= 0.995f

internal fun resolveCamdWidgetOpenCommand(
    presetOrId: String,
    bounds: CamdWindowBounds,
    availablePresets: List<CamdPreset>,
    targetWidthPx: Float = 0f,
    targetHeightPx: Float = 0f,
    frameAspect: Float = CAMD_DEFAULT_FRAME_ASPECT,
): CamdWidgetOpenCommand {
    val clean = presetOrId.trim()
    val norm = bounds.normalized()
    val fillCrop = computeCenteredFillCrop(frameAspect, targetWidthPx, targetHeightPx)
        .takeUnless { isFullFrameCrop(it) }
    if (clean.isEmpty()) {
        val defaultId = CamdCameraRepository.CAMERA_ID_FRONT
        return CamdWidgetOpenCommand(
            command = CamdCameraRepository.formatCmd(
                id = defaultId,
                x = norm.x,
                y = norm.y,
                w = norm.w,
                h = norm.h,
                crop = fillCrop,
            ),
            resolvedCameraId = defaultId,
        )
    }
    val numericId = clean.toIntOrNull()
    if (numericId != null) {
        return CamdWidgetOpenCommand(
            command = CamdCameraRepository.formatCmd(
                id = numericId,
                x = norm.x,
                y = norm.y,
                w = norm.w,
                h = norm.h,
                crop = fillCrop,
            ),
            resolvedCameraId = numericId,
        )
    }
    val camId = availablePresets.firstOrNull { it.name == clean }?.cameraId
    // Note: camd API forbids mixing preset= with crop=, so preset opens centered across the full widget rect.
    return CamdWidgetOpenCommand(
        command = CamdCameraRepository.formatPresetCmd(clean, norm.x, norm.y, norm.w, norm.h),
        resolvedCameraId = camId,
    )
}

internal fun selectFilesToDeleteForRetention(
    entries: List<CamdMediaEntry>,
    maxKeep: Int = CAMD_MEDIA_MAX_FILES,
): List<CamdMediaEntry> {
    val safeKeep = maxKeep.coerceAtLeast(0)
    if (entries.size <= safeKeep) return emptyList()
    return entries
        .sortedWith(
            compareByDescending<CamdMediaEntry> { it.lastModifiedMs }
                .thenByDescending { it.name },
        )
        .drop(safeKeep)
}

internal fun shouldShowCamdWidgetVideo(
    isInstalled: Boolean,
    isAvmActive: Boolean,
    isDesktopCamerasOpen: Boolean,
    isReverseCamerasOpen: Boolean,
    hasTurnSignalCamera: Boolean,
    isPageActive: Boolean,
    isLifecycleResumed: Boolean,
): Boolean =
    isInstalled &&
        !isAvmActive &&
        !isDesktopCamerasOpen &&
        !isReverseCamerasOpen &&
        !hasTurnSignalCamera &&
        isPageActive &&
        isLifecycleResumed

internal object CamdCameraWidgetController {
    private const val TAG = "CamdCameraWidget"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val windowMutex = Mutex()
    private val activeWindowByWidget = mutableMapOf<String, Int?>()
    private val lastCommandByWidget = mutableMapOf<String, String>()

    private var avmObserverStarted = false
    private var appContext: Context? = null
    private var timedRecJob: Job? = null

    private val _isTimedRecordingActive = MutableStateFlow(false)
    val isTimedRecordingActive: StateFlow<Boolean> = _isTimedRecordingActive.asStateFlow()

    private val _remainingRecordingSeconds = MutableStateFlow(0)
    val remainingRecordingSeconds: StateFlow<Int> = _remainingRecordingSeconds.asStateFlow()

    private val _isPhotoCaptureBusy = MutableStateFlow(false)
    val isPhotoCaptureBusy: StateFlow<Boolean> = _isPhotoCaptureBusy.asStateFlow()

    @Volatile
    private var avmRecMonitorJob: Job? = null

    private fun shouldStopRecordingNow(appCtx: Context): Boolean {
        val isAvmActive = LauncherAvmRepository.isAvmActive.value
        val autoAvmEnabled = LauncherAppConfigStore.camdAutoDisableStockAvm(appCtx)
        val autoAvmHoldOff = if (autoAvmEnabled) {
            CamdCameraRepository.resolveAutoAvmHoldOff(
                speed = UniversalCanRepository.carSpeedState.value,
                activeGear = CamdCameraRepository.getCurrentActiveGear(),
                onSpeed = LauncherAppConfigStore.camdAutoAvmOnSpeed(appCtx),
                offSpeed = LauncherAppConfigStore.camdAutoAvmOffSpeed(appCtx),
            )
        } else {
            null
        }
        return shouldStopWidgetVideoForStockAvmSettings(
            isAvmActive = isAvmActive,
            autoAvmEnabled = autoAvmEnabled,
            autoAvmHoldOff = autoAvmHoldOff,
        )
    }

    private fun ensureAvmObserver(context: Context) {
        val appCtx = context.applicationContext
        appContext = appCtx
        if (avmObserverStarted) return
        avmObserverStarted = true
        scope.launch {
            LauncherAvmRepository.isAvmActive.collectLatest { isAvmActive ->
                if (isAvmActive) {
                    closeAllWidgetWindows(appCtx)
                    if (_isTimedRecordingActive.value) {
                        stopRecordingAndRotate(appCtx, reason = "stock_avm_active")
                    }
                }
            }
        }
    }

    private val frameAspectByCameraId = ConcurrentHashMap<Int, Float>()

    suspend fun syncWidgetWindow(
        context: Context,
        widgetId: String,
        presetOrId: String,
        bounds: CamdWindowBounds,
        shouldShow: Boolean,
        targetWidthPx: Float = 0f,
        targetHeightPx: Float = 0f,
    ): Boolean {
        val appCtx = context.applicationContext
        ensureAvmObserver(appCtx)

        if (!shouldShow || LauncherAvmRepository.isAvmActive.value) {
            closeWidgetWindow(appCtx, widgetId)
            return false
        }
        val status = CamdCameraRepository.status.value
        val presets = (status as? CamdConnectionStatus.Connected)?.presets.orEmpty()
        val numericOrResolvedId = presetOrId.trim().toIntOrNull()
            ?: presets.firstOrNull { it.name == presetOrId.trim() }?.cameraId
            ?: CamdCameraRepository.CAMERA_ID_FRONT
        val frameAspect = frameAspectByCameraId[numericOrResolvedId] ?: CAMD_DEFAULT_FRAME_ASPECT
        val openSpec = resolveCamdWidgetOpenCommand(
            presetOrId = presetOrId,
            bounds = bounds,
            availablePresets = presets,
            targetWidthPx = targetWidthPx,
            targetHeightPx = targetHeightPx,
            frameAspect = frameAspect,
        )

        return windowMutex.withLock {
            if (lastCommandByWidget[widgetId] == openSpec.command) {
                return@withLock true
            }
            if (LauncherAvmRepository.isAvmActive.value) {
                return@withLock false
            }
            val prevCamId = activeWindowByWidget[widgetId]
            if (prevCamId != null && prevCamId != openSpec.resolvedCameraId) {
                runCatching { CamdSocketClient.sendCommand("CLOSE $prevCamId") }
            }
            val res = CamdSocketClient.sendCommandWithWakeup(appCtx, openSpec.command)
            val ok = res.isSuccess && CamdSocketClient.isSuccessResponse(res.getOrNull().orEmpty())
            if (ok) {
                activeWindowByWidget[widgetId] = openSpec.resolvedCameraId
                lastCommandByWidget[widgetId] = openSpec.command
                DclLogRecorder.log(TAG, "Opened widget=$widgetId cmd='${openSpec.command}'")
                true
            } else {
                // Retry fallback to raw front camera with centered fill crop if preset failed
                val fallbackId = openSpec.resolvedCameraId ?: CamdCameraRepository.CAMERA_ID_FRONT
                val fallbackAspect = frameAspectByCameraId[fallbackId] ?: CAMD_DEFAULT_FRAME_ASPECT
                val fallbackCrop = computeCenteredFillCrop(fallbackAspect, targetWidthPx, targetHeightPx)
                    .takeUnless { isFullFrameCrop(it) }
                val fallbackCmd = CamdCameraRepository.formatCmd(
                    id = fallbackId,
                    x = bounds.normalized().x,
                    y = bounds.normalized().y,
                    w = bounds.normalized().w,
                    h = bounds.normalized().h,
                    crop = fallbackCrop,
                )
                if (fallbackCmd != openSpec.command) {
                    val fbRes = CamdSocketClient.sendCommand(fallbackCmd)
                    val fbOk = fbRes.isSuccess && CamdSocketClient.isSuccessResponse(fbRes.getOrNull().orEmpty())
                    if (fbOk) {
                        activeWindowByWidget[widgetId] = fallbackId
                        lastCommandByWidget[widgetId] = fallbackCmd
                        DclLogRecorder.log(TAG, "Opened widget=$widgetId fallback cmd='$fallbackCmd'")
                        return@withLock true
                    }
                }
                false
            }
        }
    }

    suspend fun closeWidgetWindow(context: Context, widgetId: String) {
        val appCtx = context.applicationContext
        windowMutex.withLock {
            val hadEntry = activeWindowByWidget.containsKey(widgetId) || lastCommandByWidget.containsKey(widgetId)
            val camId = activeWindowByWidget.remove(widgetId)
            lastCommandByWidget.remove(widgetId)
            if (!hadEntry) return
            val cmd = if (camId != null) "CLOSE $camId" else "CLOSE"
            runCatching {
                val res = CamdSocketClient.sendCommand(cmd)
                if (res.isFailure) {
                    CamdSocketClient.sendCommandWithWakeup(appCtx, cmd)
                }
            }
            DclLogRecorder.log(TAG, "Closed widget=$widgetId cmd='$cmd'")
        }
    }

    suspend fun closeAllWidgetWindows(context: Context) {
        val appCtx = context.applicationContext
        val ids = windowMutex.withLock { activeWindowByWidget.keys.toList() + lastCommandByWidget.keys.toList() }
            .distinct()
        ids.forEach { closeWidgetWindow(appCtx, it) }
    }

    suspend fun toggleTimedVideoRecording(
        context: Context,
        durationMinutes: Int = CAMD_WIDGET_DEFAULT_VIDEO_DURATION_MIN,
    ): Result<String> {
        val appCtx = context.applicationContext
        ensureAvmObserver(appCtx)
        val status = CamdCameraRepository.status.value as? CamdConnectionStatus.Connected
        val currentlyActive = _isTimedRecordingActive.value ||
            (status?.recActive == true) ||
            (status?.recEnabled == true)

        if (currentlyActive) {
            stopTimedRecording()
            val res = CamdCameraRepository.setRecorderEnabled(appCtx, enabled = false)
            enforceMediaRetention(appCtx, CAMD_VIDEO_DIR_NAME, CAMD_MEDIA_MAX_FILES)
            return res
        }

        if (shouldStopRecordingNow(appCtx)) {
            DclLogRecorder.log(TAG, "Refusing to start widget recording: stock AVM active or scheduled")
            return Result.failure(IllegalStateException("stock_avm_active"))
        }

        val res = CamdCameraRepository.setRecorderEnabled(appCtx, enabled = true)
        if (res.isSuccess) {
            startWidgetRecordingSession(appCtx, durationMinutes)
        }
        return res
    }

    private fun startWidgetRecordingSession(appCtx: Context, durationMinutes: Int) {
        timedRecJob?.cancel()
        avmRecMonitorJob?.cancel()
        val clamped = clampCamdWidgetVideoDurationMinutes(durationMinutes)
        val infinite = isCamdWidgetVideoDurationInfinite(clamped)
        _isTimedRecordingActive.value = true

        avmRecMonitorJob = scope.launch {
            while (isActive && _isTimedRecordingActive.value) {
                if (shouldStopRecordingNow(appCtx)) {
                    stopRecordingAndRotate(appCtx, reason = "stock_avm_settings")
                    break
                }
                delay(CAMD_WIDGET_AVM_STOP_POLL_MS)
            }
        }

        if (infinite) {
            _remainingRecordingSeconds.value = 0
            timedRecJob = null
            DclLogRecorder.log(TAG, "Started widget camd recording (infinite, stops on stock AVM)")
            return
        }

        val totalSeconds = clamped * 60
        _remainingRecordingSeconds.value = totalSeconds
        DclLogRecorder.log(TAG, "Started widget camd recording for $clamped min (stops on stock AVM)")
        timedRecJob = scope.launch {
            var remaining = totalSeconds
            while (isActive && remaining > 0) {
                delay(1000L)
                remaining--
                _remainingRecordingSeconds.value = remaining
            }
            if (isActive) {
                stopRecordingAndRotate(appCtx, reason = "timer_${clamped}m")
            }
        }
    }

    private suspend fun stopRecordingAndRotate(appCtx: Context, reason: String) {
        DclLogRecorder.log(TAG, "Stopping widget camd recording: reason=$reason")
        stopTimedRecording()
        CamdCameraRepository.setRecorderEnabled(appCtx, enabled = false)
        enforceMediaRetention(appCtx, CAMD_VIDEO_DIR_NAME, CAMD_MEDIA_MAX_FILES)
    }

    private fun stopTimedRecording() {
        timedRecJob?.cancel()
        timedRecJob = null
        avmRecMonitorJob?.cancel()
        avmRecMonitorJob = null
        _isTimedRecordingActive.value = false
        _remainingRecordingSeconds.value = 0
    }

    suspend fun captureAndSaveWidgetPhoto(
        context: Context,
        presetOrId: String,
    ): Result<String> = withContext(Dispatchers.IO) {
        val appCtx = context.applicationContext
        if (_isPhotoCaptureBusy.value) {
            return@withContext Result.failure(IllegalStateException("busy"))
        }
        if (!CamdSocketClient.isInstalled(appCtx)) {
            return@withContext Result.failure(IllegalStateException("not_installed"))
        }
        _isPhotoCaptureBusy.value = true
        try {
            val clean = presetOrId.trim()
            val numericId = clean.toIntOrNull()
            val usePreset = clean.isNotEmpty() && numericId == null
            val fallbackId = numericId ?: CamdCameraRepository.CAMERA_ID_FRONT

            var snapResult = (if (usePreset) {
                CamdSocketClient.snapPreset(appCtx, clean)
            } else {
                CamdSocketClient.snapCamera(appCtx, fallbackId)
            }).getOrElse { err ->
                return@withContext Result.failure(err)
            }

            if (usePreset && snapResult is CamdSnapResult.Error &&
                (snapResult.errorCode == "unknown_preset" || snapResult.errorCode == "stock_cal_missing")
            ) {
                snapResult = CamdSocketClient.snapCamera(appCtx, fallbackId).getOrElse { err ->
                    return@withContext Result.failure(err)
                }
            }

            val reqId: Int?
            val shot: CamdShot
            when (snapResult) {
                is CamdSnapResult.Shot -> {
                    reqId = snapResult.reqId
                    shot = snapResult.shots.firstOrNull()
                        ?: return@withContext Result.failure(IllegalStateException("no_shots"))
                }
                is CamdSnapResult.Partial -> {
                    reqId = snapResult.reqId
                    shot = snapResult.shots.firstOrNull() ?: run {
                        if (reqId != null) runCatching { CamdSocketClient.freeSnap(reqId) }
                        return@withContext Result.failure(IllegalStateException(snapResult.errorCode))
                    }
                }
                is CamdSnapResult.Error -> {
                    return@withContext Result.failure(IllegalStateException(snapResult.errorCode))
                }
            }

            try {
                if (shot.width > 0 && shot.height > 0) {
                    val inputId = when (snapResult) {
                        is CamdSnapResult.Shot -> snapResult.input
                        is CamdSnapResult.Partial -> snapResult.input
                        is CamdSnapResult.Error -> null
                    } ?: fallbackId
                    frameAspectByCameraId[inputId] = shot.width.toFloat() / shot.height.toFloat()
                }
                val srcFile = File(shot.path)
                if (!srcFile.isFile || !srcFile.canRead()) {
                    return@withContext Result.failure(IllegalStateException("read_failed"))
                }
                val length = srcFile.length()
                if (length <= 0L || length > CAMD_WIDGET_MAX_SNAP_BYTES) {
                    return@withContext Result.failure(IllegalStateException("read_failed"))
                }
                val bytes = srcFile.readBytes()
                val ts = if (shot.timestampMs > 0L) shot.timestampMs else System.currentTimeMillis()
                val fileName = buildCamdWidgetPhotoFileName(presetOrId, ts)
                val savedPath = savePhotoWithRetention(appCtx, fileName, bytes)
                    ?: return@withContext Result.failure(IllegalStateException("save_failed"))
                Result.success(savedPath)
            } finally {
                if (reqId != null) {
                    withContext(NonCancellable) {
                        runCatching { CamdSocketClient.freeSnap(reqId) }
                    }
                }
            }
        } finally {
            _isPhotoCaptureBusy.value = false
        }
    }

    @Suppress("DEPRECATION")
    private fun savePhotoWithRetention(
        context: Context,
        fileName: String,
        jpegBytes: ByteArray,
    ): String? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val savedViaMediaStore = runCatching {
                val resolver = context.contentResolver
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                    put(MediaStore.Downloads.MIME_TYPE, "image/jpeg")
                    put(
                        MediaStore.Downloads.RELATIVE_PATH,
                        "${Environment.DIRECTORY_DOWNLOADS}/$CAMD_PHOTO_DIR_NAME",
                    )
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: return@runCatching null
                val wrote = runCatching {
                    resolver.openOutputStream(uri)?.use { out ->
                        out.write(jpegBytes)
                        out.flush()
                    } ?: error("openOutputStream returned null")
                }.isSuccess
                if (!wrote) {
                    runCatching { resolver.delete(uri, null, null) }
                    return@runCatching null
                }
                resolver.update(
                    uri,
                    ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) },
                    null,
                    null,
                )
                "${Environment.DIRECTORY_DOWNLOADS}/$CAMD_PHOTO_DIR_NAME/$fileName"
            }.onFailure { err ->
                Log.w(TAG, "MediaStore photo save failed: ${err.message}")
            }.getOrNull()

            if (savedViaMediaStore != null) {
                enforceMediaRetention(context, CAMD_PHOTO_DIR_NAME, CAMD_MEDIA_MAX_FILES)
                DclLogRecorder.log(TAG, "Widget photo saved: $savedViaMediaStore (${jpegBytes.size}B)")
                return savedViaMediaStore
            }
        }

        return runCatching {
            val downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            val targetDir = File(downloadsDir, CAMD_PHOTO_DIR_NAME)
            if (!targetDir.exists() && !targetDir.mkdirs()) {
                error("Cannot create directory ${targetDir.absolutePath}")
            }
            var targetFile = File(targetDir, fileName)
            var suffix = 1
            while (targetFile.exists()) {
                val baseName = fileName.removeSuffix(".jpg")
                targetFile = File(targetDir, "${baseName}_$suffix.jpg")
                suffix++
            }
            targetFile.writeBytes(jpegBytes)
            runCatching {
                MediaScannerConnection.scanFile(
                    context,
                    arrayOf(targetFile.absolutePath),
                    arrayOf("image/jpeg"),
                    null,
                )
            }
            enforceMediaRetention(context, CAMD_PHOTO_DIR_NAME, CAMD_MEDIA_MAX_FILES)
            DclLogRecorder.log(TAG, "Widget photo saved: ${targetFile.absolutePath} (${jpegBytes.size}B)")
            targetFile.absolutePath
        }.onFailure { err ->
            Log.w(TAG, "Direct photo save failed: ${err.message}")
            DclLogRecorder.log(TAG, "Widget photo save failed: ${err.message ?: err.javaClass.simpleName}")
        }.getOrNull()
    }

    @Suppress("DEPRECATION")
    internal fun enforceMediaRetention(
        context: Context,
        dirName: String,
        maxKeep: Int = CAMD_MEDIA_MAX_FILES,
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching {
                val resolver = context.contentResolver
                val relativePrefix = "${Environment.DIRECTORY_DOWNLOADS}/$dirName/"
                val entries = mutableListOf<CamdMediaEntry>()
                val projection = arrayOf(
                    MediaStore.Downloads._ID,
                    MediaStore.Downloads.DISPLAY_NAME,
                    MediaStore.Downloads.DATE_MODIFIED,
                )
                resolver.query(
                    MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                    projection,
                    "${MediaStore.Downloads.RELATIVE_PATH} LIKE ?",
                    arrayOf("$relativePrefix%"),
                    null,
                )?.use { cursor ->
                    val idIdx = cursor.getColumnIndexOrThrow(MediaStore.Downloads._ID)
                    val nameIdx = cursor.getColumnIndexOrThrow(MediaStore.Downloads.DISPLAY_NAME)
                    val dateIdx = cursor.getColumnIndexOrThrow(MediaStore.Downloads.DATE_MODIFIED)
                    while (cursor.moveToNext()) {
                        val id = cursor.getLong(idIdx)
                        val name = cursor.getString(nameIdx).orEmpty()
                        val modifiedMs = cursor.getLong(dateIdx) * 1000L
                        entries += CamdMediaEntry(id.toString(), name, modifiedMs)
                    }
                }
                val toDelete = selectFilesToDeleteForRetention(entries, maxKeep)
                toDelete.forEach { entry ->
                    val id = entry.id.toLongOrNull() ?: return@forEach
                    val uri = ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, id)
                    resolver.delete(uri, null, null)
                }
                if (toDelete.isNotEmpty()) {
                    DclLogRecorder.log(TAG, "Retention deleted ${toDelete.size} old item(s) from $dirName")
                }
            }.onFailure { err ->
                Log.w(TAG, "MediaStore retention failed for $dirName: ${err.message}")
            }
        }

        runCatching {
            val downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            val dir = File(downloadsDir, dirName)
            if (!dir.isDirectory) return@runCatching
            val files = dir.listFiles()?.filter { it.isFile } ?: return@runCatching
            val entries = files.map { file ->
                CamdMediaEntry(
                    id = file.absolutePath,
                    name = file.name,
                    lastModifiedMs = file.lastModified(),
                )
            }
            val toDelete = selectFilesToDeleteForRetention(entries, maxKeep)
            toDelete.forEach { entry ->
                runCatching { File(entry.id).delete() }
            }
            if (toDelete.isNotEmpty()) {
                DclLogRecorder.log(TAG, "Retention deleted ${toDelete.size} old file(s) from ${dir.absolutePath}")
            }
        }.onFailure { err ->
            Log.w(TAG, "Direct retention failed for $dirName: ${err.message}")
        }
    }
}
