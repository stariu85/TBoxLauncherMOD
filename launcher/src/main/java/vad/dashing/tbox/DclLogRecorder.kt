package vad.dashing.tbox

import android.Manifest
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.os.Debug
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.FrameMetrics
import android.view.Window
import androidx.core.content.ContextCompat
import java.io.BufferedWriter
import java.io.File
import java.io.FileWriter
import java.lang.ref.WeakReference
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicIntegerArray
import java.util.concurrent.atomic.AtomicLong

/**
 * Recording system for 3D model coordinates, ADAS window, and render parameters.
 * Saves log files into `Downloads/DCLlogs` directory.
 *
 * Requirements:
 * - Started manually via bottom bar (dock) log button.
 * - Writes for 5 minutes (300 seconds) after start.
 * - Keeps max 5 log files in `downloads/DCLlogs`, deleting the oldest ones on rotation.
 */
object DclLogRecorder {
    private const val TAG = "DclLogRecorder"
    private const val DIR_NAME = "DCLlogs"
    private const val MAX_LOG_FILES = 10
    private const val SESSION_DURATION_MS = 300_000L // 5 minutes
    private const val BOOT_SESSION_DURATION_MS = 180_000L // 3 minutes
    private const val SAMPLE_INTERVAL_MS = 2000L // 2 seconds
    private const val MAX_RAM_BUFFER_LINES = 10_000
    private const val WRITER_BUFFER_BYTES = 16 * 1024
    private const val WRITER_FLUSH_LINE_INTERVAL = 32
    private const val WRITER_FLUSH_TIME_INTERVAL_MS = 1_000L
    private const val BOOT_FLUSH_CHECK_INTERVAL_MS = 2_000L
    private const val CAN_COUNTER_DURATION_MS = 60_000L // 1 minute, independent of main log button
    private const val CAN_COUNTER_INTERVAL_MS = 10_000L // 10-second breakdown snapshots
    private const val CAN_COUNTER_MAX_TYPE_ID = 64
    private const val CAN_COUNTER_FILE_PREFIX = "can_stats_"
    private const val RADIO_TEST_FILE_PREFIX = "TBoxRadioTest_"

    // Guards in-memory session state & listeners only (never held during disk I/O).
    private val stateLock = Any()
    @Volatile
    private var ioThreadRef: Thread? = null
    private val executor = Executors.newSingleThreadExecutor { r ->
        Thread(
            {
                vad.dashing.tbox.ui.launcher.LauncherCpuAffinity
                    .applyOptionalServiceBackgroundAffinityOnCurrentThread("dcl-logger")
                r.run()
            },
            "dcl-logger",
        ).apply {
            isDaemon = true
            ioThreadRef = this
        }
    }
    private val mainHandler: Handler by lazy { Handler(Looper.getMainLooper()) }

    private val logDateFormat = ThreadLocal.withInitial {
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
    }
    private val fileDateFormat = ThreadLocal.withInitial {
        SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US)
    }

    // I/O-thread-only writer & metrics state (accessed strictly on `executor`).
    private var activeWriter: BufferedWriter? = null
    private var activeWriterFile: File? = null
    private var linesSinceFlush: Int = 0
    private var lastFlushElapsedMs: Long = 0L
    private val ioDebugMemoryInfo: Debug.MemoryInfo by lazy { Debug.MemoryInfo() }
    private val ioActivityMemoryInfo: ActivityManager.MemoryInfo by lazy { ActivityManager.MemoryInfo() }
    private val maxOpenFilesSoftLimit: Int by lazy {
        runCatching {
            parseMaxOpenFilesSoftLimit(File("/proc/self/limits").readText())
        }.getOrDefault(-1)
    }

    @Volatile
    private var activeFile: File? = null

    @Volatile
    private var sessionDeadlineMs: Long = 0L

    @Volatile
    private var isSessionActive: Boolean = false

    private val sessionSequence = AtomicLong(0L)

    @Volatile
    private var activeSessionId: Long = 0L

    @Volatile
    private var isBootSession: Boolean = false

    @Volatile
    private var isRadioTestActive: Boolean = false

    // I/O-thread-only writer for TBoxRadioTest_<timestamp>.txt (accessed strictly on `executor`).
    private var radioTestWriter: BufferedWriter? = null
    private var radioTestWriterFile: File? = null

    @Volatile
    private var appContextRef: WeakReference<Context>? = null

    @Volatile
    private var lastBootFlushCheckElapsedMs: Long = 0L

    private val memoryBuffer = java.util.concurrent.ConcurrentLinkedQueue<String>()
    private val memoryBufferSize = AtomicInteger(0)

    private val canRxCounter = AtomicInteger(0)
    private val canTxCounter = AtomicInteger(0)
    private val frameCounter = AtomicInteger(0)
    private val jankCounter = AtomicInteger(0)
    private val maxFrameNs = AtomicLong(0L)

    @Volatile
    private var frameMetricsListener: Window.OnFrameMetricsAvailableListener? = null

    @Volatile
    private var attachedWindow: WeakReference<Window>? = null

    private var metricsRunnable: Runnable? = null
    private var lastSampleRealtimeMs = 0L
    private var lastCpuTimeMs = 0L
    private var lastBinderRx = 0L
    private var lastBinderTx = 0L

    private val stopRunnable = Runnable {
        checkSessionExpiration()
    }

    // Independent 1-minute MBCan callback type counter (runs even if user stops main log session).
    private val canCounterLock = Any()
    @Volatile
    private var isCanCounterActive: Boolean = false
    private var canCounterStartMs: Long = 0L
    private var canCounterLastTickMs: Long = 0L
    private var canCounterDeadlineMs: Long = 0L
    private var canCounterTickRunnable: Runnable? = null
    // I/O-thread-only writer for can_stats_*.txt (accessed strictly on `executor`).
    private var canCounterWriter: BufferedWriter? = null
    private val canTypeIntervalCounts = AtomicIntegerArray(CAN_COUNTER_MAX_TYPE_ID)
    private val canTypeTotalCounts = AtomicIntegerArray(CAN_COUNTER_MAX_TYPE_ID)
    private val canTypeIntervalUnknown = AtomicInteger(0)
    private val canTypeTotalUnknown = AtomicInteger(0)
    private val mbCanDataTypeNames: Array<String?> by lazy {
        val names = arrayOfNulls<String>(CAN_COUNTER_MAX_TYPE_ID)
        runCatching {
            for (entry in com.mengbo.mbCan.defines.MBCanDataType.entries) {
                val id = entry.value
                if (id in 0 until CAN_COUNTER_MAX_TYPE_ID) {
                    names[id] = entry.name
                }
            }
        }
        names
    }

    /**
     * Lock-free, zero-allocation hook invoked on every native `MBCanEngine.onCanDataCallback`.
     * Only counts while the independent 1-minute CAN counter window is active.
     */
    @JvmStatic
    fun recordMbCanCallbackType(dataTypeId: Int) {
        if (!isCanCounterActive) return
        if (dataTypeId in 0 until CAN_COUNTER_MAX_TYPE_ID) {
            canTypeIntervalCounts.incrementAndGet(dataTypeId)
            canTypeTotalCounts.incrementAndGet(dataTypeId)
        } else {
            canTypeIntervalUnknown.incrementAndGet()
            canTypeTotalUnknown.incrementAndGet()
        }
    }

    @JvmStatic
    fun isCanCounterRecordingActive(): Boolean = isCanCounterActive

    /**
     * Record CAN Bus receive event.
     */
    @JvmStatic
    fun recordCanRx(count: Int = 1) {
        if (isSessionActive) canRxCounter.addAndGet(count)
    }

    /**
     * Record CAN Bus transmit / command event.
     */
    @JvmStatic
    fun recordCanTx(count: Int = 1) {
        if (isSessionActive) canTxCounter.addAndGet(count)
    }

    /**
     * Attaches a [Window.OnFrameMetricsAvailableListener] to monitor FPS, frame time, and jank.
     */
    fun attachWindow(window: Window) {
        synchronized(stateLock) {
            detachWindowInternal()
            val listener = Window.OnFrameMetricsAvailableListener { _, frameMetrics, _ ->
                if (!isSessionActive) return@OnFrameMetricsAvailableListener
                frameCounter.incrementAndGet()
                val durationNs = frameMetrics.getMetric(FrameMetrics.TOTAL_DURATION)
                var currentMax = maxFrameNs.get()
                while (durationNs > currentMax) {
                    if (maxFrameNs.compareAndSet(currentMax, durationNs)) break
                    currentMax = maxFrameNs.get()
                }
                val durationMs = durationNs / 1_000_000f
                if (durationMs > 33.3f) {
                    jankCounter.incrementAndGet()
                }
                if (durationMs > 66.6f) {
                    val layoutNs = frameMetrics.getMetric(FrameMetrics.LAYOUT_MEASURE_DURATION)
                    val drawNs = frameMetrics.getMetric(FrameMetrics.DRAW_DURATION)
                    val issueNs = frameMetrics.getMetric(FrameMetrics.COMMAND_ISSUE_DURATION)
                    val swapNs = frameMetrics.getMetric(FrameMetrics.SWAP_BUFFERS_DURATION)
                    val gpuMs = (issueNs + swapNs) / 1_000_000f
                    log(
                        "FrameJank",
                        String.format(
                            Locale.US,
                            "JANK_FRAME totalMs=%.1f layoutMs=%.1f drawMs=%.1f gpuMs=%.1f",
                            durationMs,
                            layoutNs / 1_000_000f,
                            drawNs / 1_000_000f,
                            gpuMs,
                        ),
                    )
                }
            }
            frameMetricsListener = listener
            attachedWindow = WeakReference(window)
            try {
                window.addOnFrameMetricsAvailableListener(listener, mainHandler)
            } catch (e: Exception) {
                Log.w(TAG, "Failed to attach frame metrics listener", e)
            }
        }
    }

    /**
     * Detaches frame metrics listener from [window].
     */
    fun detachWindow(window: Window) {
        synchronized(stateLock) {
            if (attachedWindow?.get() === window) {
                detachWindowInternal()
            }
        }
    }

    private fun detachWindowInternal() {
        val win = attachedWindow?.get()
        val listener = frameMetricsListener
        if (win != null && listener != null) {
            runCatching { win.removeOnFrameMetricsAvailableListener(listener) }
        }
        frameMetricsListener = null
        attachedWindow = null
    }

    /**
     * Checks if logging session is currently active.
     */
    @JvmStatic
    fun isLoggingActive(): Boolean = isSessionActive

    /**
     * Returns a positive identifier for the currently active logging session, or 0 if inactive.
     * Useful for emitters that want to log a one-time baseline snapshot per recording session.
     */
    @JvmStatic
    fun currentSessionId(): Long = if (isSessionActive) activeSessionId else 0L

    @JvmStatic
    fun isBootLoggingActive(): Boolean = isSessionActive && isBootSession

    /**
     * Manually stops the active logging session and saves the current log file.
     */
    @JvmStatic
    fun stopLogging(reason: String = "Stopped by user") {
        stopSession(reason)
    }

    /**
     * Flushes the buffered log writer on the I/O thread within [timeoutMs].
     * Safe to invoke from crash handlers; avoids self-thread deadlock.
     */
    @JvmStatic
    fun flushSync(timeoutMs: Long = 1_500L) {
        if (Thread.currentThread() === ioThreadRef || Thread.currentThread().name == "dcl-logger") {
            runCatching { activeWriter?.flush() }
            runCatching { canCounterWriter?.flush() }
            runCatching { radioTestWriter?.flush() }
            return
        }
        runCatching {
            executor.submit {
                runCatching { activeWriter?.flush() }
                runCatching { canCounterWriter?.flush() }
                runCatching { radioTestWriter?.flush() }
            }.get(timeoutMs, TimeUnit.MILLISECONDS)
        }
    }

    /**
     * Checks if external storage write permission is available for DCL logs.
     */
    fun hasStoragePermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            if (Environment.isExternalStorageManager()) return true
            val downloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            val dclDir = File(downloads, DIR_NAME)
            if (!dclDir.exists()) {
                runCatching { dclDir.mkdirs() }
            }
            return dclDir.exists() && dclDir.canWrite()
        }
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.WRITE_EXTERNAL_STORAGE,
        ) == PackageManager.PERMISSION_GRANTED
    }

    /**
     * Opens Android System Settings page for storage permission.
     */
    fun openStorageSettings(context: Context) {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                try {
                    val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                        data = Uri.parse("package:${context.packageName}")
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(intent)
                } catch (_: Exception) {
                    val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                        data = Uri.parse("package:${context.packageName}")
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(intent)
                }
            } else {
                val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = Uri.parse("package:${context.packageName}")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
            }
        }
    }

    /**
     * Starts or extends a recording session triggered manually by the dock log button.
     */
    fun startSession(
        context: Context,
        reason: String = "BOTTOM_BAR_LOG_BUTTON",
        durationMs: Long = SESSION_DURATION_MS,
    ) {
        val appCtx = context.applicationContext
        if (!hasStoragePermission(appCtx)) {
            Log.w(TAG, "Cannot start DCL logging session: storage permission not granted")
            return
        }

        val extending: Boolean
        val timeStamp: String
        val startTimeStr: String
        synchronized(stateLock) {
            val nowMs = SystemClock.elapsedRealtime()
            val deadlineMs = nowMs + durationMs
            sessionDeadlineMs = deadlineMs
            appContextRef = WeakReference(appCtx)

            mainHandler.removeCallbacks(stopRunnable)
            mainHandler.postDelayed(stopRunnable, durationMs)

            if (isSessionActive) {
                // Extending an active session (including an active boot session): clear boot flag
                // so the 3-minute boot timer will not terminate the user's manual log session.
                isBootSession = false
                isRadioTestActive = true
                extending = true
                timeStamp = fileDateFormat.get()?.format(Date()) ?: System.currentTimeMillis().toString()
                startTimeStr = logDateFormat.get()?.format(Date()) ?: System.currentTimeMillis().toString()
            } else {
                extending = false
                isBootSession = false
                isRadioTestActive = true
                isSessionActive = true
                activeSessionId = sessionSequence.incrementAndGet()
                // Reset counters & metrics
                canRxCounter.set(0)
                canTxCounter.set(0)
                frameCounter.set(0)
                jankCounter.set(0)
                maxFrameNs.set(0L)
                lastSampleRealtimeMs = nowMs
                lastCpuTimeMs = Process.getElapsedCpuTime()
                lastBinderRx = Debug.getBinderReceivedTransactions().toLong()
                lastBinderTx = Debug.getBinderSentTransactions().toLong()
                timeStamp = fileDateFormat.get()?.format(Date()) ?: System.currentTimeMillis().toString()
                startTimeStr = logDateFormat.get()?.format(Date()) ?: System.currentTimeMillis().toString()
                scheduleMetricsSampling(appCtx)
            }
        }

        vad.dashing.tbox.ui.launcher.Api28RenderNodeCompat.logDiagnostics(
            attachedWindow?.get()?.decorView,
        )

        if (extending) {
            val extLine = "SESSION_EXTENDED reason=$reason duration_ms=$durationMs deadline_in=${durationMs / 1000}s"
            executor.execute {
                val logsDir = resolveLogsDir(appCtx)
                if (activeWriter == null) {
                    rotateLogFiles(logsDir)
                    val newFile = File(logsDir, "dcl_log_$timeStamp.txt")
                    openWriterOnIo(newFile)
                    drainMemoryBufferOnIo()
                }
                appendOnIo(extLine + "\n", forceFlush = true)
                ensureOrExtendRadioTestSessionOnIo(
                    logsDir = logsDir,
                    timeStamp = timeStamp,
                    startTimeStr = startTimeStr,
                    reason = reason,
                    durationMs = durationMs,
                    extendLine = extLine,
                )
            }
            startCanTypeCounterIfIdle(appCtx, timeStamp, startTimeStr)
            Log.i(TAG, "DCL logging session extended (reason=$reason, durationMs=$durationMs)")
            return
        }

        executor.execute {
            val logsDir = resolveLogsDir(appCtx)
            rotateLogFiles(logsDir)
            val newFile = File(logsDir, "dcl_log_$timeStamp.txt")
            val header = buildString {
                append("========================================\n")
                append("DCL LOG SESSION STARTED\n")
                append("Reason: ").append(reason).append("\n")
                append("Duration: ").append(durationMs / 1000).append(" sec\n")
                append("Time: ").append(startTimeStr).append("\n")
                append("Dir: ").append(logsDir.absolutePath).append("\n")
                append("========================================\n")
            }
            openWriterOnIo(newFile)
            appendOnIo(header, forceFlush = true)
            openNewRadioTestSessionOnIo(
                logsDir = logsDir,
                timeStamp = timeStamp,
                startTimeStr = startTimeStr,
                reason = reason,
                durationMs = durationMs,
            )
            Log.i(TAG, "DCL logging session started (file=${newFile.absolutePath}, reason=$reason, durationMs=$durationMs)")
        }
        startCanTypeCounterIfIdle(appCtx, timeStamp, startTimeStr)
    }

    /**
     * Starts a 3-minute boot logging session with prefix "boot_".
     * If external storage is not yet mounted, logs are buffered in memory and flushed once storage is ready.
     */
    @JvmStatic
    fun startBootSession(context: Context) {
        val appCtx = context.applicationContext
        val timeStamp: String
        synchronized(stateLock) {
            val nowMs = SystemClock.elapsedRealtime()
            val deadlineMs = nowMs + BOOT_SESSION_DURATION_MS
            sessionDeadlineMs = deadlineMs
            isBootSession = true
            isSessionActive = true
            activeSessionId = sessionSequence.incrementAndGet()
            appContextRef = WeakReference(appCtx)
            activeFile = null

            mainHandler.removeCallbacks(stopRunnable)
            mainHandler.postDelayed(stopRunnable, BOOT_SESSION_DURATION_MS)

            // Reset counters & metrics
            canRxCounter.set(0)
            canTxCounter.set(0)
            frameCounter.set(0)
            jankCounter.set(0)
            maxFrameNs.set(0L)
            lastSampleRealtimeMs = nowMs
            lastCpuTimeMs = Process.getElapsedCpuTime()
            lastBinderRx = Debug.getBinderReceivedTransactions().toLong()
            lastBinderTx = Debug.getBinderSentTransactions().toLong()
            timeStamp = fileDateFormat.get()?.format(Date()) ?: System.currentTimeMillis().toString()
            scheduleMetricsSampling(appCtx)
        }

        vad.dashing.tbox.ui.launcher.Api28RenderNodeCompat.logDiagnostics(
            attachedWindow?.get()?.decorView,
        )

        executor.execute {
            val logsDir = resolveLogsDir(appCtx)
            val isStorageReady = Environment.MEDIA_MOUNTED == Environment.getExternalStorageState() &&
                logsDir.exists() && logsDir.canWrite()
            if (isStorageReady) {
                rotateLogFiles(logsDir)
                val newFile = File(logsDir, "boot_$timeStamp.log")
                val header = buildBootHeader(appCtx, newFile.absolutePath, isBuffered = false)
                openWriterOnIo(newFile)
                appendOnIo(header, forceFlush = true)
                drainMemoryBufferOnIo()
                Log.i(TAG, "DCL boot logging started directly to file: ${newFile.absolutePath}")
            } else {
                closeWriterOnIo()
                activeFile = null
                val header = buildBootHeader(appCtx, "(RAM BUFFER - waiting for storage mount)", isBuffered = true)
                offerMemoryBuffer(header)
                Log.i(TAG, "DCL boot logging started in RAM buffer (waiting for storage)")
            }
        }
    }

    @JvmStatic
    fun tryFlushMemoryBuffer(context: Context) {
        if (activeFile != null || !isBootSession) return
        val appCtx = context.applicationContext
        executor.execute {
            tryFlushMemoryBufferOnIo(appCtx)
        }
    }

    private fun tryFlushMemoryBufferOnIo(appCtx: Context) {
        if (activeWriter != null || !isBootSession) return
        if (Environment.MEDIA_MOUNTED != Environment.getExternalStorageState()) return
        val logsDir = resolveLogsDir(appCtx)
        if (!logsDir.exists() || !logsDir.canWrite()) return

        rotateLogFiles(logsDir)
        val timeStamp = fileDateFormat.get()?.format(Date()) ?: System.currentTimeMillis().toString()
        val newFile = File(logsDir, "boot_$timeStamp.log")
        openWriterOnIo(newFile)
        val header = buildString {
            append("========================================\n")
            append("DCL BOOT LOG (FLUSHED FROM RAM BUFFER)\n")
            append("File: ").append(newFile.absolutePath).append("\n")
            append("Flush Time: ").append(logDateFormat.get()?.format(Date())).append("\n")
            append("========================================\n")
        }
        appendOnIo(header, forceFlush = false)
        drainMemoryBufferOnIo()
        runCatching { activeWriter?.flush() }
        Log.i(TAG, "DCL boot log RAM buffer successfully flushed to ${newFile.absolutePath}")
    }

    private fun buildBootHeader(context: Context, pathOrStatus: String, isBuffered: Boolean): String = buildString {
        append("========================================\n")
        append("DCL BOOT LOG SESSION STARTED\n")
        append("Reason: BOOT_STARTUP\n")
        append("Duration: 180 sec (3 min)\n")
        append("Time: ").append(logDateFormat.get()?.format(Date())).append("\n")
        append("Target: ").append(pathOrStatus).append("\n")
        append("Model: ").append(Build.MODEL).append(" (").append(Build.BRAND).append(")\n")
        append("Android: ").append(Build.VERSION.RELEASE).append(" (SDK ").append(Build.VERSION.SDK_INT).append(")\n")
        append("App Version: ").append(BuildConfig.VERSION_NAME).append(" (").append(BuildConfig.VERSION_CODE).append(")\n")
        append("PID: ").append(Process.myPid()).append("\n")
        append("StorageState: ").append(Environment.getExternalStorageState()).append("\n")
        append("BufferedInRAM: ").append(isBuffered).append("\n")
        append("========================================\n")
    }

    /**
     * General log method.
     */
    @JvmStatic
    fun log(tag: String, message: String) {
        if (!isSessionActive) return
        val nowMs = SystemClock.elapsedRealtime()
        if (nowMs >= sessionDeadlineMs) {
            stopSession("Timeout")
            return
        }
        val timestamp = logDateFormat.get()?.format(Date()) ?: System.currentTimeMillis().toString()
        writeLine("$timestamp [$tag] $message")
    }

    @JvmStatic
    fun logUiFocus(hasFocus: Boolean, details: String? = null) {
        if (!isSessionActive) return
        log("UiFocus", "WINDOW_FOCUS hasFocus=$hasFocus ${details.orEmpty()}")
    }

    /**
     * Log UI button / control taps.
     */
    fun logUiClick(
        tag: String,
        label: String? = null,
        details: String? = null,
    ) {
        if (!isSessionActive) return
        val msg = buildString {
            append("UI_CLICK ")
            append("source=").append(tag)
            if (!label.isNullOrBlank()) append(" label=").append(label)
            if (!details.isNullOrBlank()) append(" details=").append(details)
        }
        log("UiClick", msg)
    }

    /**
     * Log application launches and parameters (Intent, flags, bounds, extras).
     */
    fun logAppLaunch(
        packageName: String,
        component: String?,
        intentAction: String?,
        intentCategories: Set<String>?,
        intentFlags: String?,
        preferEmbedded: Boolean,
        forceFullscreen: Boolean,
        bounds: Rect?,
        extras: Map<String, String>? = null,
    ) {
        if (!isSessionActive) return
        val msg = buildString {
            append("APP_LAUNCH ")
            append("pkg=").append(packageName)
            if (!component.isNullOrBlank()) append(" comp=").append(component)
            if (!intentAction.isNullOrBlank()) append(" action=").append(intentAction)
            if (!intentCategories.isNullOrEmpty()) append(" cat=").append(intentCategories)
            if (!intentFlags.isNullOrBlank()) append(" flags=").append(intentFlags)
            append(" embedded=").append(preferEmbedded)
            append(" fullscreen=").append(forceFullscreen)
            if (bounds != null) append(" bounds=").append(bounds.toShortString())
            if (!extras.isNullOrEmpty()) append(" extras=").append(extras)
        }
        log("AppLaunch", msg)
    }

    /**
     * Log 3D Model position, camera, scale, transition, and render parameters.
     */
    fun logModelRender(
        transition: Float,
        driveBlend: Float,
        modelX: Float,
        modelY: Float,
        modelZ: Float,
        modelYaw: Float,
        modelScale: Float,
        cameraX: Float,
        cameraY: Float,
        cameraZ: Float,
        targetX: Float,
        targetY: Float,
        targetZ: Float,
        viewportW: Int,
        viewportH: Int,
        customModelScale: Float,
        userYaw: Float,
        userScale: Float,
        isAvmActive: Boolean,
        watchdogTriggered: Boolean = false,
        customModelDriveScale: Float = 1f,
        contentRootX: Float = 0f,
        contentRootY: Float = 0f,
        contentRootZ: Float = 0f,
    ) {
        if (!isSessionActive) return
        val msg = buildString(320) {
            append("MODEL_RENDER ")
            if (watchdogTriggered) append("[WATCHDOG_RESET] ")
            append("trans="); appendFloat(transition, 3)
            append(" blend="); appendFloat(driveBlend, 3)
            append(" pos=("); appendFloat(modelX, 4); append(','); appendFloat(modelY, 4); append(','); appendFloat(modelZ, 4); append(')')
            append(" yaw="); appendFloat(modelYaw, 1)
            append(" scale="); appendFloat(modelScale, 4)
            append(" camPos=("); appendFloat(cameraX, 4); append(','); appendFloat(cameraY, 4); append(','); appendFloat(cameraZ, 4); append(')')
            append(" camTarget=("); appendFloat(targetX, 4); append(','); appendFloat(targetY, 4); append(','); appendFloat(targetZ, 4); append(')')
            append(" rootPos=("); appendFloat(contentRootX, 4); append(','); appendFloat(contentRootY, 4); append(','); appendFloat(contentRootZ, 4); append(')')
            append(" vp=").append(viewportW).append('x').append(viewportH)
            append(" cfgScale="); appendFloat(customModelScale, 2)
            append(" drvScale="); appendFloat(customModelDriveScale, 2)
            append(" usrYaw="); appendFloat(userYaw, 1)
            append(" usrScale="); appendFloat(userScale, 2)
            append(" avm=").append(isAvmActive)
        }
        log("ModelRender", msg)
    }

    private fun StringBuilder.appendFloat(value: Float, decimals: Int) {
        if (value.isNaN() || value.isInfinite()) {
            append(value)
            return
        }
        if (value < 0f) {
            append('-')
            appendFloat(-value, decimals)
            return
        }
        var multiplier = 1f
        repeat(decimals) { multiplier *= 10f }
        val rounded = kotlin.math.round(value * multiplier).toLong()
        val integerPart = rounded / multiplier.toLong()
        val fractionalPart = rounded % multiplier.toLong()
        append(integerPart)
        if (decimals > 0) {
            append('.')
            var fracStr = fractionalPart.toString()
            while (fracStr.length < decimals) {
                fracStr = "0$fracStr"
            }
            append(fracStr)
        }
    }

    /**
     * Log ADAS window & panel bounds.
     */
    fun logAdasBounds(
        tag: String,
        leftPanelBounds: Rect?,
        contentRowBounds: Rect?,
        embeddedZoneBounds: Rect?,
        screenBounds: Rect?,
        computedEmbeddedBounds: Rect?,
        topHeaderBottomPx: Int,
        bottomBarTopPx: Int,
    ) {
        if (!isSessionActive) return
        val msg = buildString {
            append(tag)
            append(" leftPanel=").append(leftPanelBounds?.toShortString() ?: "null")
            append(" contentRow=").append(contentRowBounds?.toShortString() ?: "null")
            append(" embeddedZone=").append(embeddedZoneBounds?.toShortString() ?: "null")
            append(" screen=").append(screenBounds?.toShortString() ?: "null")
            append(" computedEmbedded=").append(computedEmbeddedBounds?.toShortString() ?: "null")
            append(" topHeaderBottom=").append(topHeaderBottomPx)
            append(" bottomBarTop=").append(bottomBarTopPx)
        }
        log("AdasBounds", msg)
    }

    /**
     * Log ADAS panel drag and layout changes.
     */
    fun logAdasPanelDrag(
        panelId: String,
        initialTopPx: Float,
        panelHeightPx: Float,
        dragOffsetY: Float,
        releasedCenterY: Float,
        topPanels: List<String>,
        bottomPanels: List<String>,
    ) {
        if (!isSessionActive) return
        val msg = buildString {
            append("PANEL_DRAG panelId=").append(panelId)
            append(" initTop=").append(String.format(Locale.US, "%.1f", initialTopPx))
            append(" height=").append(String.format(Locale.US, "%.1f", panelHeightPx))
            append(" offsetY=").append(String.format(Locale.US, "%.1f", dragOffsetY))
            append(" relCenterY=").append(String.format(Locale.US, "%.1f", releasedCenterY))
            append(" topPanels=").append(topPanels)
            append(" bottomPanels=").append(bottomPanels)
        }
        log("AdasPanel", msg)
    }

    private fun checkSessionExpiration() {
        val expired = synchronized(stateLock) {
            if (!isSessionActive) return
            val nowMs = SystemClock.elapsedRealtime()
            if (nowMs >= sessionDeadlineMs) {
                true
            } else {
                val remaining = sessionDeadlineMs - nowMs
                mainHandler.removeCallbacks(stopRunnable)
                mainHandler.postDelayed(stopRunnable, remaining)
                false
            }
        }
        if (expired) {
            stopSession("Session expired")
        }
    }

    private fun stopSession(reason: String) {
        val wasBootSession: Boolean
        val appCtx: Context?
        val endTimeStr: String
        synchronized(stateLock) {
            if (!isSessionActive) return
            isSessionActive = false
            activeSessionId = 0L
            mainHandler.removeCallbacks(stopRunnable)
            metricsRunnable?.let { mainHandler.removeCallbacks(it) }
            metricsRunnable = null

            wasBootSession = isBootSession
            isBootSession = false
            isRadioTestActive = false
            appCtx = appContextRef?.get()
            activeFile = null
            endTimeStr = logDateFormat.get()?.format(Date()) ?: System.currentTimeMillis().toString()
        }

        val footer = buildString {
            append("========================================\n")
            append("DCL LOG SESSION ENDED (").append(reason).append(")\n")
            append("Time: ").append(endTimeStr).append("\n")
            append("========================================\n")
        }
        val radioFooter = buildString {
            append("========================================\n")
            append("TBOX RADIO TEST LOG ENDED (").append(reason).append(")\n")
            append("Time: ").append(endTimeStr).append("\n")
            append("========================================\n")
        }

        executor.execute {
            if (wasBootSession && appCtx != null) {
                if (activeWriter == null) {
                    if (Environment.MEDIA_MOUNTED == Environment.getExternalStorageState()) {
                        val logsDir = resolveLogsDir(appCtx)
                        if (logsDir.exists() && logsDir.canWrite()) {
                            rotateLogFiles(logsDir)
                            val timeStamp = fileDateFormat.get()?.format(Date()) ?: System.currentTimeMillis().toString()
                            val newFile = File(logsDir, "boot_$timeStamp.log")
                            openWriterOnIo(newFile)
                            drainMemoryBufferOnIo()
                        }
                    }
                    if (activeWriter == null && memoryBufferSize.get() > 0) {
                        flushEmergencyFallbackOnIo(appCtx)
                    }
                }
                Log.i(TAG, "Boot log session ended after 3 minutes.")
            }
            closeWriterOnIo(footer)
            closeRadioTestWriterOnIo(radioFooter)
        }
        Log.i(TAG, "DCL logging session stopped ($reason)")
    }

    private fun flushEmergencyFallbackOnIo(context: Context) {
        runCatching {
            val fallbackDir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir
            fallbackDir.mkdirs()
            val timeStamp = fileDateFormat.get()?.format(Date()) ?: System.currentTimeMillis().toString()
            val file = File(fallbackDir, "boot_${timeStamp}_emergency.log")
            BufferedWriter(FileWriter(file, true), WRITER_BUFFER_BYTES).use { writer ->
                writer.write("========================================\n")
                writer.write("DCL BOOT LOG EMERGENCY FALLBACK (Storage never mounted)\n")
                writer.write("========================================\n")
                while (true) {
                    val line = memoryBuffer.poll() ?: break
                    memoryBufferSize.decrementAndGet()
                    writer.write(line)
                    writer.newLine()
                }
                writer.flush()
            }
            Log.w(TAG, "Boot log was flushed to emergency fallback file: ${file.absolutePath}")
        }
    }

    internal data class SysMetricsSample(
        val cpuPercentAllCores: Float,
        val cpuPercentPerCore: Float,
        val cores: Int,
        val javaUsedMb: Long,
        val javaMaxMb: Long,
        val nativeAllocMb: Long,
        val graphicsKb: Long = -1L,
        val totalPssKb: Long = -1L,
        val otherPssKb: Long = -1L,
        val sysAvailMb: Long = -1L,
        val sysTotalMb: Long = -1L,
        val activeThreads: Int,
        val openFds: Int = -1,
        val fdSoftLimit: Int = -1,
        val binderRxDelta: Long,
        val binderTxDelta: Long,
        val fps: Float,
        val janks: Int,
        val maxFrameMs: Float,
        val canRxRate: Float,
        val canTxRate: Float,
    )

    private data class FastMetricsSnapshot(
        val timestamp: String,
        val cpuPercentAllCores: Float,
        val cpuPercentPerCore: Float,
        val cores: Int,
        val javaUsedMb: Long,
        val javaMaxMb: Long,
        val nativeAllocMb: Long,
        val activeThreads: Int,
        val binderRxDelta: Long,
        val binderTxDelta: Long,
        val fps: Float,
        val janks: Int,
        val maxFrameMs: Float,
        val canRxRate: Float,
        val canTxRate: Float,
    )

    private fun scheduleMetricsSampling(context: Context) {
        val appCtx = context.applicationContext
        metricsRunnable?.let { mainHandler.removeCallbacks(it) }
        val r = object : Runnable {
            override fun run() {
                val fastSnapshot = synchronized(stateLock) {
                    if (!isSessionActive) return
                    mainHandler.postDelayed(this, SAMPLE_INTERVAL_MS)
                    captureFastMetricsLocked()
                }
                executor.execute {
                    sampleSlowAndWriteMetricsOnIo(appCtx, fastSnapshot)
                }
            }
        }
        metricsRunnable = r
        mainHandler.postDelayed(r, SAMPLE_INTERVAL_MS)
    }

    private fun captureFastMetricsLocked(): FastMetricsSnapshot {
        val timestamp = logDateFormat.get()?.format(Date()) ?: System.currentTimeMillis().toString()
        val nowRealtime = SystemClock.elapsedRealtime()
        val intervalMs = (nowRealtime - lastSampleRealtimeMs).coerceAtLeast(1L)
        val intervalSec = intervalMs / 1000f

        val nowCpuTime = Process.getElapsedCpuTime()
        val cpuTimeDelta = (nowCpuTime - lastCpuTimeMs).coerceAtLeast(0L)
        val cores = Runtime.getRuntime().availableProcessors()
        val cpuPercentAllCores = (cpuTimeDelta.toFloat() / intervalMs.toFloat()) * 100f
        val cpuPercentPerCore = cpuPercentAllCores / cores

        lastSampleRealtimeMs = nowRealtime
        lastCpuTimeMs = nowCpuTime

        val runtime = Runtime.getRuntime()
        val javaUsedMb = (runtime.totalMemory() - runtime.freeMemory()) / (1024 * 1024)
        val javaMaxMb = runtime.maxMemory() / (1024 * 1024)
        val nativeAllocMb = Debug.getNativeHeapAllocatedSize() / (1024 * 1024)

        val activeThreads = Thread.activeCount()

        val nowBinderRx = Debug.getBinderReceivedTransactions().toLong()
        val nowBinderTx = Debug.getBinderSentTransactions().toLong()
        val binderRxDelta = (nowBinderRx - lastBinderRx).coerceAtLeast(0L)
        val binderTxDelta = (nowBinderTx - lastBinderTx).coerceAtLeast(0L)
        lastBinderRx = nowBinderRx
        lastBinderTx = nowBinderTx

        val rxCount = canRxCounter.getAndSet(0)
        val txCount = canTxCounter.getAndSet(0)
        val canRxRate = rxCount / intervalSec
        val canTxRate = txCount / intervalSec

        val frames = frameCounter.getAndSet(0)
        val janks = jankCounter.getAndSet(0)
        val maxFrameDurationNs = maxFrameNs.getAndSet(0L)
        val maxFrameMsVal = maxFrameDurationNs / 1_000_000f
        val fps = frames / intervalSec

        return FastMetricsSnapshot(
            timestamp = timestamp,
            cpuPercentAllCores = cpuPercentAllCores,
            cpuPercentPerCore = cpuPercentPerCore,
            cores = cores,
            javaUsedMb = javaUsedMb,
            javaMaxMb = javaMaxMb,
            nativeAllocMb = nativeAllocMb,
            activeThreads = activeThreads,
            binderRxDelta = binderRxDelta,
            binderTxDelta = binderTxDelta,
            fps = fps,
            janks = janks,
            maxFrameMs = maxFrameMsVal,
            canRxRate = canRxRate,
            canTxRate = canTxRate,
        )
    }

    private fun sampleSlowAndWriteMetricsOnIo(context: Context, fast: FastMetricsSnapshot) {
        if (!isSessionActive) return
        if (SystemClock.elapsedRealtime() >= sessionDeadlineMs) {
            stopSession("Timeout")
            return
        }
        if (activeWriter == null && isBootSession) {
            tryFlushMemoryBufferOnIo(context)
        }

        var sysAvailMb = -1L
        var sysTotalMb = -1L
        runCatching {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            if (am != null) {
                val memInfo = ioActivityMemoryInfo
                am.getMemoryInfo(memInfo)
                sysAvailMb = memInfo.availMem / (1024 * 1024)
                sysTotalMb = memInfo.totalMem / (1024 * 1024)
            }
        }

        var graphicsKb = -1L
        var totalPssKb = -1L
        var otherPssKb = -1L
        runCatching {
            val debugMemInfo = ioDebugMemoryInfo
            Debug.getMemoryInfo(debugMemInfo)
            graphicsKb = parseMemoryStatKb(debugMemInfo.getMemoryStat("summary.graphics"))
            totalPssKb = debugMemInfo.totalPss.toLong().takeIf { it >= 0L } ?: -1L
            otherPssKb = debugMemInfo.otherPss.toLong().takeIf { it >= 0L } ?: -1L
        }

        val openFds = readOpenFdCount()
        val fdSoftLimit = maxOpenFilesSoftLimit

        val msg = formatSysMetricsLine(
            SysMetricsSample(
                cpuPercentAllCores = fast.cpuPercentAllCores,
                cpuPercentPerCore = fast.cpuPercentPerCore,
                cores = fast.cores,
                javaUsedMb = fast.javaUsedMb,
                javaMaxMb = fast.javaMaxMb,
                nativeAllocMb = fast.nativeAllocMb,
                graphicsKb = graphicsKb,
                totalPssKb = totalPssKb,
                otherPssKb = otherPssKb,
                sysAvailMb = sysAvailMb,
                sysTotalMb = sysTotalMb,
                activeThreads = fast.activeThreads,
                openFds = openFds,
                fdSoftLimit = fdSoftLimit,
                binderRxDelta = fast.binderRxDelta,
                binderTxDelta = fast.binderTxDelta,
                fps = fast.fps,
                janks = fast.janks,
                maxFrameMs = fast.maxFrameMs,
                canRxRate = fast.canRxRate,
                canTxRate = fast.canTxRate,
            ),
        )
        val line = "${fast.timestamp} [SysMetrics] $msg"
        if (activeWriter != null) {
            appendOnIo(line + "\n")
        } else if (isBootSession) {
            offerMemoryBuffer(line)
        }
    }

    internal fun parseMemoryStatKb(statValue: String?): Long {
        val parsed = statValue?.trim()?.toLongOrNull() ?: return -1L
        return if (parsed >= 0L) parsed else -1L
    }

    internal fun readOpenFdCount(fdDir: File = File("/proc/self/fd")): Int =
        runCatching { fdDir.list()?.size ?: -1 }.getOrDefault(-1)

    internal fun parseMaxOpenFilesSoftLimit(limitsContent: String?): Int {
        if (limitsContent.isNullOrBlank()) return -1
        val line = limitsContent.lineSequence().firstOrNull { it.startsWith("Max open files") }
            ?: return -1
        val remainder = line.removePrefix("Max open files").trim()
        val softLimitToken = remainder.split(Regex("\\s+")).firstOrNull() ?: return -1
        return softLimitToken.toIntOrNull()?.takeIf { it > 0 } ?: -1
    }

    internal fun formatSysMetricsLine(sample: SysMetricsSample): String = buildString(256) {
        append("SYS_METRICS ")
        append("cpu=").append(String.format(Locale.US, "%.1f%%", sample.cpuPercentAllCores))
        append(" (perCore=").append(String.format(Locale.US, "%.1f%%", sample.cpuPercentPerCore))
        append(", cores=").append(sample.cores).append(")")
        append(" javaHeap=").append(sample.javaUsedMb).append("/").append(sample.javaMaxMb).append("MB")
        append(" nativeAlloc=").append(sample.nativeAllocMb).append("MB")
        if (sample.graphicsKb >= 0L) {
            append(" gfx=").append(String.format(Locale.US, "%.1fMB", sample.graphicsKb / 1024f))
        }
        if (sample.totalPssKb >= 0L) {
            append(" pss=").append(sample.totalPssKb / 1024L).append("MB")
            if (sample.otherPssKb >= 0L) {
                append("(other=").append(sample.otherPssKb / 1024L).append("MB)")
            }
        }
        if (sample.sysAvailMb >= 0L) {
            append(" sysMemAvail=").append(sample.sysAvailMb).append("/").append(sample.sysTotalMb).append("MB")
        }
        append(" threads=").append(sample.activeThreads)
        if (sample.openFds >= 0) {
            append(" fds=").append(sample.openFds)
            if (sample.fdSoftLimit > 0) {
                append("/").append(sample.fdSoftLimit)
            }
        }
        append(" binderRx=").append(sample.binderRxDelta).append(" binderTx=").append(sample.binderTxDelta)
        append(" fps=").append(String.format(Locale.US, "%.1f", sample.fps))
        append(" jank=").append(sample.janks)
        append(" maxFrameMs=").append(String.format(Locale.US, "%.1f", sample.maxFrameMs))
        append(" canRx=").append(String.format(Locale.US, "%.1f/s", sample.canRxRate))
        append(" canTx=").append(String.format(Locale.US, "%.1f/s", sample.canTxRate))
    }

    private fun resolveLogsDir(context: Context): File {
        val publicDownloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        val dclDir = File(publicDownloads, DIR_NAME)
        if (!dclDir.exists()) {
            runCatching { dclDir.mkdirs() }
        }
        if (dclDir.exists() && dclDir.canWrite()) {
            return dclDir
        }
        val sdcardDir = File(Environment.getExternalStorageDirectory(), "Download/$DIR_NAME")
        if (!sdcardDir.exists()) {
            runCatching { sdcardDir.mkdirs() }
        }
        if (sdcardDir.exists() && sdcardDir.canWrite()) {
            return sdcardDir
        }
        val appExtDir = File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), DIR_NAME)
        if (!appExtDir.exists()) {
            runCatching { appExtDir.mkdirs() }
        }
        return appExtDir
    }

    /**
     * The same directory used by DCL log sessions (`Download/DCLlogs`, with the existing
     * app-private fallbacks). Used by the PeterCockroaches trip-report export.
     */
    fun getLogsDirectory(context: Context): File = resolveLogsDir(context)

    private fun rotateLogFiles(dir: File) {
        if (!dir.exists()) return
        rotateFilesMatching(dir) { f -> f.isFile && (f.name.startsWith("dcl_log_") || f.name.startsWith("boot_")) }
    }

    private fun rotateCanCounterFiles(dir: File) {
        if (!dir.exists()) return
        rotateFilesMatching(dir) { f -> f.isFile && f.name.startsWith(CAN_COUNTER_FILE_PREFIX) }
    }

    private fun rotateRadioTestFiles(dir: File) {
        if (!dir.exists()) return
        rotateFilesMatching(dir) { f -> f.isFile && f.name.startsWith(RADIO_TEST_FILE_PREFIX) }
    }

    private fun rotateFilesMatching(dir: File, predicate: (File) -> Boolean) {
        val files = dir.listFiles { f -> predicate(f) } ?: return
        if (files.size >= MAX_LOG_FILES) {
            val sorted = files.sortedBy { it.lastModified() }
            val deleteCount = files.size - (MAX_LOG_FILES - 1)
            for (i in 0 until deleteCount) {
                if (i < sorted.size) {
                    val fileToDelete = sorted[i]
                    val deleted = fileToDelete.delete()
                    Log.i(TAG, "Rotated old log file: ${fileToDelete.name} deleted=$deleted")
                }
            }
        }
    }

    /**
     * Starts an independent 1-minute CAN callback type counter writing to `can_stats_<timestamp>.txt`
     * in the same `DCLlogs` directory. Automatically stops after 60 seconds regardless of whether
     * the user stops the main log session early.
     */
    private fun startCanTypeCounterIfIdle(
        appCtx: Context,
        timeStamp: String,
        startTimeStr: String,
    ) {
        synchronized(canCounterLock) {
            if (isCanCounterActive) return
            for (idx in 0 until CAN_COUNTER_MAX_TYPE_ID) {
                canTypeIntervalCounts.set(idx, 0)
                canTypeTotalCounts.set(idx, 0)
            }
            canTypeIntervalUnknown.set(0)
            canTypeTotalUnknown.set(0)

            val nowMs = SystemClock.elapsedRealtime()
            canCounterStartMs = nowMs
            canCounterLastTickMs = nowMs
            canCounterDeadlineMs = nowMs + CAN_COUNTER_DURATION_MS
            isCanCounterActive = true

            val tick = object : Runnable {
                override fun run() {
                    onCanCounterTick(this)
                }
            }
            canCounterTickRunnable?.let { mainHandler.removeCallbacks(it) }
            canCounterTickRunnable = tick
            mainHandler.postDelayed(tick, CAN_COUNTER_INTERVAL_MS)
        }

        executor.execute {
            val logsDir = resolveLogsDir(appCtx)
            rotateCanCounterFiles(logsDir)
            val counterFile = File(logsDir, "$CAN_COUNTER_FILE_PREFIX$timeStamp.txt")
            closeCanCounterWriterOnIo()
            runCatching {
                canCounterWriter = BufferedWriter(FileWriter(counterFile, true), WRITER_BUFFER_BYTES)
                val header = buildString {
                    append("========================================\n")
                    append("CAN CALLBACK TYPE COUNTER STARTED\n")
                    append("Time: ").append(startTimeStr).append("\n")
                    append("Duration: ").append(CAN_COUNTER_DURATION_MS / 1000).append(" sec (auto-stop, independent of log button)\n")
                    append("Interval: ").append(CAN_COUNTER_INTERVAL_MS / 1000).append(" sec\n")
                    append("File: ").append(counterFile.absolutePath).append("\n")
                    append("========================================\n")
                }
                canCounterWriter?.write(header)
                canCounterWriter?.flush()
                Log.i(TAG, "CAN type counter started (file=${counterFile.absolutePath}, duration=60s)")
            }.onFailure {
                Log.w(TAG, "Failed to open CAN type counter file ${counterFile.absolutePath}", it)
                closeCanCounterWriterOnIo()
            }
        }
    }

    private fun onCanCounterTick(self: Runnable) {
        val nowMs = SystemClock.elapsedRealtime()
        val intervalMs: Long
        val totalElapsedMs: Long
        val finished: Boolean
        synchronized(canCounterLock) {
            if (!isCanCounterActive) return
            intervalMs = (nowMs - canCounterLastTickMs).coerceAtLeast(1L)
            totalElapsedMs = (nowMs - canCounterStartMs).coerceAtLeast(1L)
            canCounterLastTickMs = nowMs
            finished = nowMs >= canCounterDeadlineMs - 250L
            if (finished) {
                isCanCounterActive = false
                canCounterTickRunnable = null
            } else {
                val nextDelay = (canCounterDeadlineMs - nowMs).coerceIn(250L, CAN_COUNTER_INTERVAL_MS)
                mainHandler.postDelayed(self, nextDelay)
            }
        }

        val intervalSnapshot = IntArray(CAN_COUNTER_MAX_TYPE_ID) { idx ->
            canTypeIntervalCounts.getAndSet(idx, 0)
        }
        val intervalUnknown = canTypeIntervalUnknown.getAndSet(0)
        val ts = logDateFormat.get()?.format(Date()) ?: System.currentTimeMillis().toString()
        val intervalBlock = formatCanTypeIntervalBlock(
            timestamp = ts,
            elapsedSec = totalElapsedMs / 1000f,
            intervalMs = intervalMs,
            counts = intervalSnapshot,
            unknownCount = intervalUnknown,
            typeNames = mbCanDataTypeNames,
        )

        val finalSummaryBlock = if (finished) {
            val totalSnapshot = IntArray(CAN_COUNTER_MAX_TYPE_ID) { idx ->
                canTypeTotalCounts.getAndSet(idx, 0)
            }
            val totalUnknown = canTypeTotalUnknown.getAndSet(0)
            formatCanTypeTotalSummary(
                endTimestamp = ts,
                totalDurationMs = totalElapsedMs,
                counts = totalSnapshot,
                unknownCount = totalUnknown,
                typeNames = mbCanDataTypeNames,
            )
        } else {
            null
        }

        executor.execute {
            runCatching {
                canCounterWriter?.write(intervalBlock)
                if (finalSummaryBlock != null) {
                    canCounterWriter?.write(finalSummaryBlock)
                    closeCanCounterWriterOnIo()
                    Log.i(TAG, "CAN type counter finished after ${totalElapsedMs / 1000}s")
                } else {
                    canCounterWriter?.flush()
                }
            }.onFailure {
                Log.w(TAG, "Failed writing CAN type counter", it)
                if (finished) closeCanCounterWriterOnIo()
            }
        }
    }

    private fun closeCanCounterWriterOnIo() {
        val writer = canCounterWriter
        canCounterWriter = null
        if (writer != null) {
            runCatching {
                writer.flush()
                writer.close()
            }
        }
    }

    internal fun formatCanTypeIntervalBlock(
        timestamp: String,
        elapsedSec: Float,
        intervalMs: Long,
        counts: IntArray,
        unknownCount: Int,
        typeNames: Array<String?>,
    ): String {
        val intervalSec = (intervalMs / 1000f).coerceAtLeast(0.001f)
        val entries = buildSortedCanTypeEntries(counts, unknownCount, typeNames)
        val total = entries.sumOf { it.count }
        val totalRate = total / intervalSec
        return buildString {
            append(timestamp)
            append(" [+")
            append(String.format(Locale.US, "%.1fs", elapsedSec))
            append(", dt=")
            append(String.format(Locale.US, "%.1fs", intervalSec))
            append("] total=").append(total)
            append(" (").append(String.format(Locale.US, "%.1f/s", totalRate)).append(")")
            if (entries.isEmpty()) {
                append(" [no callbacks]\n")
            } else {
                append(": ")
                entries.forEachIndexed { index, e ->
                    if (index > 0) append(", ")
                    append(e.label)
                    append('=').append(e.count)
                    append(" (").append(String.format(Locale.US, "%.1f/s", e.count / intervalSec)).append(')')
                }
                append('\n')
            }
        }
    }

    internal fun formatCanTypeTotalSummary(
        endTimestamp: String,
        totalDurationMs: Long,
        counts: IntArray,
        unknownCount: Int,
        typeNames: Array<String?>,
    ): String {
        val durationSec = (totalDurationMs / 1000f).coerceAtLeast(0.001f)
        val entries = buildSortedCanTypeEntries(counts, unknownCount, typeNames)
        val total = entries.sumOf { it.count }
        return buildString {
            append("========================================\n")
            append("CAN CALLBACK TYPE COUNTER SUMMARY (")
            append(String.format(Locale.US, "%.1fs", durationSec))
            append(")\n")
            append("End time: ").append(endTimestamp).append('\n')
            append("Total callbacks: ").append(total)
            append(" (").append(String.format(Locale.US, "%.1f/s", total / durationSec)).append(")\n")
            append("----------------------------------------\n")
            if (entries.isEmpty()) {
                append("(no callbacks recorded)\n")
            } else {
                for (e in entries) {
                    val pct = if (total > 0) (e.count * 100f) / total else 0f
                    val rate = e.count / durationSec
                    append(
                        String.format(
                            Locale.US,
                            "%-38s %7d  %6.1f/s  %5.1f%%\n",
                            e.label,
                            e.count,
                            rate,
                            pct,
                        ),
                    )
                }
            }
            append("========================================\n")
        }
    }

    private data class CanTypeCountEntry(
        val id: Int,
        val label: String,
        val count: Int,
    )

    private fun buildSortedCanTypeEntries(
        counts: IntArray,
        unknownCount: Int,
        typeNames: Array<String?>,
    ): List<CanTypeCountEntry> {
        val list = ArrayList<CanTypeCountEntry>(16)
        for (id in counts.indices) {
            val c = counts[id]
            if (c > 0) {
                val name = typeNames.getOrNull(id)
                val label = if (name != null) "$name($id)" else "TYPE_$id($id)"
                list.add(CanTypeCountEntry(id = id, label = label, count = c))
            }
        }
        if (unknownCount > 0) {
            list.add(CanTypeCountEntry(id = -1, label = "UNKNOWN", count = unknownCount))
        }
        list.sortWith(compareByDescending<CanTypeCountEntry> { it.count }.thenBy { it.id })
        return list
    }

    private fun offerMemoryBuffer(line: String) {
        if (memoryBufferSize.get() >= MAX_RAM_BUFFER_LINES) return
        if (memoryBufferSize.incrementAndGet() <= MAX_RAM_BUFFER_LINES) {
            memoryBuffer.add(line)
        } else {
            memoryBufferSize.decrementAndGet()
        }
    }

    private fun openWriterOnIo(file: File) {
        closeWriterOnIo()
        runCatching {
            activeWriter = BufferedWriter(FileWriter(file, true), WRITER_BUFFER_BYTES)
            activeWriterFile = file
            activeFile = file
            linesSinceFlush = 0
            lastFlushElapsedMs = SystemClock.elapsedRealtime()
        }.onFailure {
            Log.w(TAG, "Failed to open log writer for ${file.absolutePath}", it)
            activeWriter = null
            activeWriterFile = null
            activeFile = null
        }
    }

    private fun appendOnIo(text: String, forceFlush: Boolean = false) {
        val writer = activeWriter ?: return
        runCatching {
            writer.write(text)
            linesSinceFlush++
            val nowMs = SystemClock.elapsedRealtime()
            if (forceFlush || linesSinceFlush >= WRITER_FLUSH_LINE_INTERVAL || (nowMs - lastFlushElapsedMs) >= WRITER_FLUSH_TIME_INTERVAL_MS) {
                writer.flush()
                linesSinceFlush = 0
                lastFlushElapsedMs = nowMs
            }
        }
    }

    private fun drainMemoryBufferOnIo() {
        val writer = activeWriter ?: return
        runCatching {
            while (true) {
                val bufferedLine = memoryBuffer.poll() ?: break
                memoryBufferSize.decrementAndGet()
                writer.write(bufferedLine)
                if (!bufferedLine.endsWith('\n')) {
                    writer.newLine()
                }
            }
            writer.flush()
            linesSinceFlush = 0
            lastFlushElapsedMs = SystemClock.elapsedRealtime()
        }
    }

    private fun closeWriterOnIo(footer: String? = null) {
        val writer = activeWriter
        activeWriter = null
        activeWriterFile = null
        if (writer != null) {
            runCatching {
                if (footer != null) {
                    writer.write(footer)
                }
                writer.flush()
                writer.close()
            }
        }
    }

    private fun writeLine(line: String) {
        if (activeFile != null || !isBootSession) {
            executor.execute {
                if (activeWriter != null) {
                    appendOnIo(line + "\n")
                } else if (isBootSession) {
                    offerMemoryBuffer(line)
                }
            }
        } else if (isBootSession) {
            offerMemoryBuffer(line)
            val nowMs = SystemClock.elapsedRealtime()
            if (nowMs - lastBootFlushCheckElapsedMs >= BOOT_FLUSH_CHECK_INTERVAL_MS) {
                lastBootFlushCheckElapsedMs = nowMs
                appContextRef?.get()?.let { tryFlushMemoryBuffer(it) }
            }
        }
    }

    /**
     * Snapshot of head unit (ГУ) radio CAN telemetry used in `TBoxRadioTest_<timestamp>.txt`.
     */
    data class RadioTestSnapshot(
        val audioSource: Int?,
        val freqInfoFreq: Int?,
        val freqInfoStatus: Int?,
        val freqInfoValid: Int?,
        val freqInfoLevel: Int?,
        val freqInfoRev: Int?,
        val progLevel: Int?,
        val progRadioType: Int?,
        val progNoise: Int?,
        val progMultiPath: Int?,
        val progFreDeviation: Int?,
        val progRev: Int?,
        val fmParam: Int?,
        val fmBytesHex: String,
        val amParam: Int?,
        val amBytesHex: String,
        val mode154: Int?,
        val research155: Int?,
        val srcMode156: Int?,
        val freqSts161: Int?,
    )

    @JvmStatic
    fun isRadioTestLoggingActive(): Boolean = isSessionActive && isRadioTestActive

    @JvmStatic
    fun logRadioTestAction(
        buttonLabel: String,
        command: String,
        huReturn: String,
        execDurationMs: Double,
        mbCanAvailability: String,
        before: RadioTestSnapshot?,
        after: RadioTestSnapshot?,
        telemetryError: String? = null,
    ) {
        if (!isSessionActive || !isRadioTestActive) return
        val nowMs = SystemClock.elapsedRealtime()
        if (nowMs >= sessionDeadlineMs) {
            stopSession("Timeout")
            return
        }
        val timestamp = logDateFormat.get()?.format(Date()) ?: System.currentTimeMillis().toString()
        val block = formatRadioTestActionBlock(
            timestamp = timestamp,
            buttonLabel = buttonLabel,
            command = command,
            huReturn = huReturn,
            execDurationMs = execDurationMs,
            mbCanAvailability = mbCanAvailability,
            before = before,
            after = after,
            telemetryError = telemetryError,
        )
        writeRadioTestBlock(block)
    }

    @JvmStatic
    fun logRadioTestUiSelection(
        controlLabel: String,
        selectedValue: String,
        previousValue: String? = null,
    ) {
        if (!isSessionActive || !isRadioTestActive) return
        val nowMs = SystemClock.elapsedRealtime()
        if (nowMs >= sessionDeadlineMs) {
            stopSession("Timeout")
            return
        }
        val timestamp = logDateFormat.get()?.format(Date()) ?: System.currentTimeMillis().toString()
        val block = formatRadioTestSelectionBlock(
            timestamp = timestamp,
            controlLabel = controlLabel,
            selectedValue = selectedValue,
            previousValue = previousValue,
        )
        writeRadioTestBlock(block)
    }

    @JvmStatic
    fun logRadioTestAsyncPush(
        source: String,
        modular: Int,
        rev: Int,
        item: Int,
        itemName: String?,
        value: Int,
        prevValue: Int?,
    ) {
        if (!isSessionActive || !isRadioTestActive) return
        val nowMs = SystemClock.elapsedRealtime()
        if (nowMs >= sessionDeadlineMs) {
            stopSession("Timeout")
            return
        }
        val timestamp = logDateFormat.get()?.format(Date()) ?: System.currentTimeMillis().toString()
        val block = formatRadioTestAsyncPushBlock(
            timestamp = timestamp,
            source = source,
            modular = modular,
            rev = rev,
            item = item,
            itemName = itemName,
            value = value,
            prevValue = prevValue,
        )
        writeRadioTestBlock(block)
    }

    private fun writeRadioTestBlock(block: String) {
        executor.execute {
            val writer = radioTestWriter ?: return@execute
            runCatching {
                writer.write(block)
                if (!block.endsWith('\n')) {
                    writer.newLine()
                }
                writer.flush()
            }.onFailure {
                Log.w(TAG, "Failed writing TBoxRadioTest log", it)
            }
        }
    }

    private fun openNewRadioTestSessionOnIo(
        logsDir: File,
        timeStamp: String,
        startTimeStr: String,
        reason: String,
        durationMs: Long,
    ) {
        closeRadioTestWriterOnIo()
        rotateRadioTestFiles(logsDir)
        val file = File(logsDir, "$RADIO_TEST_FILE_PREFIX$timeStamp.txt")
        runCatching {
            radioTestWriter = BufferedWriter(FileWriter(file, true), WRITER_BUFFER_BYTES)
            radioTestWriterFile = file
            val header = buildString {
                append("========================================\n")
                append("TBOX RADIO TEST LOG STARTED\n")
                append("Reason: ").append(reason).append('\n')
                append("Duration: ").append(durationMs / 1000).append(" sec\n")
                append("Time: ").append(startTimeStr).append('\n')
                append("Model: ").append(Build.MODEL).append(" (").append(Build.BRAND).append(")\n")
                append("Android: ").append(Build.VERSION.RELEASE).append(" (SDK ").append(Build.VERSION.SDK_INT).append(")\n")
                append("App Version: ").append(BuildConfig.VERSION_NAME).append(" (").append(BuildConfig.VERSION_CODE).append(")\n")
                append("File: ").append(file.absolutePath).append('\n')
                append("========================================\n")
            }
            radioTestWriter?.write(header)
            radioTestWriter?.flush()
            Log.i(TAG, "TBoxRadioTest log started (file=${file.absolutePath})")
        }.onFailure {
            Log.w(TAG, "Failed to open TBoxRadioTest file ${file.absolutePath}", it)
            closeRadioTestWriterOnIo()
        }
    }

    private fun ensureOrExtendRadioTestSessionOnIo(
        logsDir: File,
        timeStamp: String,
        startTimeStr: String,
        reason: String,
        durationMs: Long,
        extendLine: String,
    ) {
        if (radioTestWriter == null) {
            openNewRadioTestSessionOnIo(
                logsDir = logsDir,
                timeStamp = timeStamp,
                startTimeStr = startTimeStr,
                reason = reason,
                durationMs = durationMs,
            )
            return
        }
        runCatching {
            radioTestWriter?.write("$startTimeStr [SESSION] $extendLine (file=${radioTestWriterFile?.name ?: "unknown"})\n")
            radioTestWriter?.flush()
        }.onFailure {
            Log.w(TAG, "Failed extending TBoxRadioTest log", it)
        }
    }

    private fun closeRadioTestWriterOnIo(footer: String? = null) {
        val writer = radioTestWriter
        radioTestWriter = null
        radioTestWriterFile = null
        if (writer != null) {
            runCatching {
                if (footer != null) {
                    writer.write(footer)
                }
                writer.flush()
                writer.close()
            }
        }
    }

    internal fun formatRadioTestActionBlock(
        timestamp: String,
        buttonLabel: String,
        command: String,
        huReturn: String,
        execDurationMs: Double,
        mbCanAvailability: String,
        before: RadioTestSnapshot?,
        after: RadioTestSnapshot?,
        telemetryError: String? = null,
    ): String = buildString {
        append("----------------------------------------\n")
        append(timestamp).append(" [BUTTON_PRESS]\n")
        append("Button: \"").append(buttonLabel).append("\"\n")
        append("Command: ").append(command).append('\n')
        append("HU Return: ").append(huReturn)
            .append(String.format(Locale.US, " (exec=%.2f ms, mbCAN=%s)", execDurationMs, mbCanAvailability))
            .append('\n')
        if (telemetryError != null) {
            append("HU Telemetry Error: ").append(telemetryError).append('\n')
        }
        if (before != null) {
            append("HU Telemetry BEFORE:\n")
            for (line in formatRadioTelemetryLines(before)) {
                append("  ").append(line).append('\n')
            }
        }
        if (after != null) {
            append(if (before != null) "HU Telemetry AFTER (+120 ms):\n" else "HU Telemetry:\n")
            for (line in formatRadioTelemetryLines(after)) {
                append("  ").append(line).append('\n')
            }
        }
        if (before != null && after != null) {
            val diffs = diffRadioTelemetry(before, after)
            append("Changes (BEFORE -> AFTER):\n")
            if (diffs.isEmpty()) {
                append("  (no changes detected in CAN telemetry after 120 ms)\n")
            } else {
                for (diff in diffs) {
                    append("  ").append(diff).append('\n')
                }
            }
        }
    }

    internal fun formatRadioTestSelectionBlock(
        timestamp: String,
        controlLabel: String,
        selectedValue: String,
        previousValue: String? = null,
    ): String = buildString {
        append("----------------------------------------\n")
        append(timestamp).append(" [UI_SELECT]\n")
        append("Control: \"").append(controlLabel).append("\"\n")
        append("Selected value: ").append(selectedValue)
        if (previousValue != null) {
            append(" (was: ").append(previousValue).append(')')
        }
        append('\n')
    }

    internal fun formatRadioTestAsyncPushBlock(
        timestamp: String,
        source: String,
        modular: Int,
        rev: Int,
        item: Int,
        itemName: String?,
        value: Int,
        prevValue: Int?,
    ): String = buildString {
        append("----------------------------------------\n")
        append(timestamp).append(" [HU_ASYNC_PUSH]\n")
        append("Source: ").append(source)
            .append(" modular=").append(modular)
            .append(" rev=").append(rev)
            .append('\n')
        append("Property: ").append(item)
        if (!itemName.isNullOrBlank()) {
            append(" (").append(itemName).append(')')
        }
        append(" | value=").append(value)
        if (prevValue != null) {
            append(" (prev=").append(prevValue).append(')')
        }
        append('\n')
    }

    internal fun formatAudioSourceLabel(source: Int?): String = when (source) {
        null -> "null"
        0 -> "0 (eAUDIO_SOURCE_NULL)"
        1 -> "1 (eAUDIO_SOURCE_MEDIA)"
        2 -> "2 (eAUDIO_SOURCE_RADIO)"
        3 -> "3 (eAUDIO_SOURCE_HANDSFREE)"
        4 -> "4 (eAUDIO_SOURCE_BCALL)"
        5 -> "5 (eAUDIO_SOURCE_VR)"
        else -> "$source (UNKNOWN)"
    }

    internal fun formatRadioTelemetryLines(snapshot: RadioTestSnapshot): List<String> {
        val freqStr = if (snapshot.freqInfoFreq != null) {
            "freq=${snapshot.freqInfoFreq}, status=${snapshot.freqInfoStatus}, valid=${snapshot.freqInfoValid}, level=${snapshot.freqInfoLevel}, rev=${snapshot.freqInfoRev}"
        } else {
            "null"
        }
        val progStr = if (snapshot.progLevel != null) {
            "level=${snapshot.progLevel}, radioType=${snapshot.progRadioType}, noise=${snapshot.progNoise}, multiPath=${snapshot.progMultiPath}, freDeviation=${snapshot.progFreDeviation}, rev=${snapshot.progRev}"
        } else {
            "null"
        }
        return listOf(
            "AudioSource(1) = ${formatAudioSourceLabel(snapshot.audioSource)}",
            "FreqInfo(19)   = [$freqStr]",
            "ProgState(30)  = [$progStr]",
            "FM(158)        = param=${snapshot.fmParam}, bytes=[${snapshot.fmBytesHex}]",
            "AM(159)        = param=${snapshot.amParam}, bytes=[${snapshot.amBytesHex}]",
            "Props(154/155/156/161) = 154:${snapshot.mode154}, 155:${snapshot.research155}, 156:${snapshot.srcMode156}, 161:${snapshot.freqSts161}",
        )
    }

    internal fun diffRadioTelemetry(before: RadioTestSnapshot, after: RadioTestSnapshot): List<String> {
        val diffs = ArrayList<String>(8)
        fun <T> check(label: String, oldVal: T, newVal: T) {
            if (oldVal != newVal) {
                diffs.add("$label: $oldVal -> $newVal")
            }
        }
        check("AudioSource(1)", formatAudioSourceLabel(before.audioSource), formatAudioSourceLabel(after.audioSource))
        check("FreqInfo(19).freq", before.freqInfoFreq, after.freqInfoFreq)
        check("FreqInfo(19).status", before.freqInfoStatus, after.freqInfoStatus)
        check("FreqInfo(19).valid", before.freqInfoValid, after.freqInfoValid)
        check("FreqInfo(19).level", before.freqInfoLevel, after.freqInfoLevel)
        check("FreqInfo(19).rev", before.freqInfoRev, after.freqInfoRev)
        check("ProgState(30).level", before.progLevel, after.progLevel)
        check("ProgState(30).radioType", before.progRadioType, after.progRadioType)
        check("ProgState(30).noise", before.progNoise, after.progNoise)
        check("ProgState(30).multiPath", before.progMultiPath, after.progMultiPath)
        check("ProgState(30).freDeviation", before.progFreDeviation, after.progFreDeviation)
        check("ProgState(30).rev", before.progRev, after.progRev)
        check("FM(158).param", before.fmParam, after.fmParam)
        check("FM(158).bytes", before.fmBytesHex, after.fmBytesHex)
        check("AM(159).param", before.amParam, after.amParam)
        check("AM(159).bytes", before.amBytesHex, after.amBytesHex)
        check("Prop154 (SET_RADIO_FREQUANCE_MODE)", before.mode154, after.mode154)
        check("Prop155 (SET_RADIO_RESEARCH_STS)", before.research155, after.research155)
        check("Prop156 (SET_RADIO_SOURCE_STATION_MODE)", before.srcMode156, after.srcMode156)
        check("Prop161 (SET_FREQUENCY_STS)", before.freqSts161, after.freqSts161)
        return diffs
    }
}
