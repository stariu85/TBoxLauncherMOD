package vad.dashing.tbox

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.os.SystemClock
import android.util.Log
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class SafeModeLogCollectionResult(
    val outputDir: File,
    val displayPath: String,
    val collectedFiles: List<String>,
    val warnings: List<String>,
    val durationMs: Long,
)

/**
 * Collects comprehensive diagnostic & crash logs on entering Safe Mode and stores them
 * into `Download/DCLCrush/crash_YYYYMMDD_HHmmss/`.
 */
object LauncherSafeModeLogCollector {
    private const val TAG = "SafeModeLogCollector"
    internal const val CRASH_DIR_NAME = "DCLCrush"
    internal const val CRASH_SUBDIR_PREFIX = "crash_"
    internal const val MAX_CRASH_FOLDERS = 10

    private const val DEFAULT_CMD_TIMEOUT_MS = 5_000L
    private const val MAX_CMD_OUTPUT_BYTES = 2 * 1024 * 1024 // 2 MB cap per command output
    private const val MAX_COPIED_APP_LOG_BYTES = 4 * 1024 * 1024L // 4 MB cap per copied app log
    private const val MAX_RECENT_DCLLOGS_TO_COPY = 3

    private val DROPBOX_CRASH_TAGS = listOf(
        "data_app_crash",
        "data_app_native_crash",
        "data_app_anr",
        "SYSTEM_TOMBSTONE",
        "system_app_crash",
        "system_app_anr",
    )

    suspend fun collect(context: Context): SafeModeLogCollectionResult = withContext(Dispatchers.IO) {
        val startMs = SystemClock.elapsedRealtime()
        val appCtx = context.applicationContext
        val warnings = mutableListOf<String>()
        val collectedFiles = mutableListOf<String>()

        val rootDir = resolveCrashRootDir(appCtx)
        pruneOldCrashDirs(rootDir, MAX_CRASH_FOLDERS - 1)

        val sessionDir = createUniqueSessionDir(rootDir, System.currentTimeMillis())

        fun writeTextFile(fileName: String, content: String) {
            runCatching {
                val target = File(sessionDir, fileName)
                target.writeText(content)
                collectedFiles.add(fileName)
            }.onFailure { err ->
                warnings.add("$fileName: ${err.message ?: err.javaClass.simpleName}")
            }
        }

        // 1. Summary, device info, last uncaught exception, sanitized config snapshot
        writeTextFile("01_crash_summary.txt", buildSummaryReport(appCtx))

        // 2. Crash logcat buffer (Java & native crashes)
        collectCommandToFile(
            fileName = "02_logcat_crash.txt",
            command = listOf("logcat", "-b", "crash", "-d", "-v", "threadtime"),
            timeoutMs = DEFAULT_CMD_TIMEOUT_MS,
            sessionDir = sessionDir,
            collectedFiles = collectedFiles,
            warnings = warnings,
        )

        // 3. Main + system + events logcat (last 8000 lines for full pre-crash context)
        collectCommandToFile(
            fileName = "03_logcat_main_system.txt",
            command = listOf("logcat", "-b", "main", "-b", "system", "-b", "events", "-d", "-v", "threadtime", "-t", "8000"),
            timeoutMs = 7_000L,
            sessionDir = sessionDir,
            collectedFiles = collectedFiles,
            warnings = warnings,
        )

        // 4. Dropbox crash/ANR/tombstone dumps
        val dropboxText = buildDropboxReport()
        writeTextFile("04_dropbox_crashes.txt", dropboxText)

        // 5. System & launcher dumpsys snapshots
        val dumpsysText = buildDumpsysReport(appCtx.packageName)
        writeTextFile("05_dumpsys_system.txt", dumpsysText)

        // 6. Kernel dmesg (best-effort)
        collectCommandToFile(
            fileName = "06_dmesg.txt",
            command = listOf("dmesg"),
            timeoutMs = 3_000L,
            sessionDir = sessionDir,
            collectedFiles = collectedFiles,
            warnings = warnings,
        )

        // 7. Copy DiagFileLog files & recent DCLlogs files
        val appLogsDir = File(sessionDir, "app_logs")
        copyDiagAndDclLogs(appCtx, appLogsDir, collectedFiles, warnings)

        // 8. Best-effort recent tombstones listing/copy (usually requires root/dump permissions)
        collectTombstonesBestEffort(sessionDir, collectedFiles)

        val durationMs = SystemClock.elapsedRealtime() - startMs
        val displayPath = formatDisplayPath(sessionDir)
        Log.w(
            TAG,
            "Collected ${collectedFiles.size} crash log files in ${durationMs}ms -> ${sessionDir.absolutePath} " +
                "(warnings=${warnings.size})",
        )

        SafeModeLogCollectionResult(
            outputDir = sessionDir,
            displayPath = displayPath,
            collectedFiles = collectedFiles,
            warnings = warnings,
            durationMs = durationMs,
        )
    }

    internal fun resolveCrashRootDir(context: Context): File {
        val candidates = listOfNotNull(
            runCatching {
                File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                    CRASH_DIR_NAME,
                )
            }.getOrNull(),
            runCatching {
                File(Environment.getExternalStorageDirectory(), "Download/$CRASH_DIR_NAME")
            }.getOrNull(),
            runCatching {
                context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)?.let { File(it, CRASH_DIR_NAME) }
            }.getOrNull(),
            File(context.filesDir, CRASH_DIR_NAME),
        )

        for (dir in candidates) {
            runCatching {
                if (!dir.exists()) dir.mkdirs()
                if (dir.exists() && dir.isDirectory && dir.canWrite()) {
                    return dir
                }
            }
        }
        return File(context.filesDir, CRASH_DIR_NAME).apply { runCatching { mkdirs() } }
    }

    internal fun formatCrashSubfolderName(timestampMs: Long): String {
        val fmt = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US)
        return "$CRASH_SUBDIR_PREFIX${fmt.format(Date(timestampMs))}"
    }

    internal fun pruneOldCrashDirs(rootDir: File, maxKeep: Int) {
        if (!rootDir.exists() || !rootDir.isDirectory || maxKeep < 0) return
        val crashDirs = rootDir.listFiles { file ->
            file.isDirectory && file.name.startsWith(CRASH_SUBDIR_PREFIX)
        }?.sortedByDescending { it.name }.orEmpty()

        if (crashDirs.size <= maxKeep) return
        crashDirs.drop(maxKeep).forEach { dir ->
            runCatching { dir.deleteRecursively() }
        }
    }

    private fun createUniqueSessionDir(rootDir: File, timestampMs: Long): File {
        val baseName = formatCrashSubfolderName(timestampMs)
        var candidate = File(rootDir, baseName)
        var suffix = 1
        while (candidate.exists() && suffix <= 20) {
            candidate = File(rootDir, "${baseName}_$suffix")
            suffix++
        }
        runCatching { candidate.mkdirs() }
        return candidate
    }

    private fun formatDisplayPath(sessionDir: File): String {
        val abs = sessionDir.absolutePath
        val marker = "/Download/$CRASH_DIR_NAME/"
        val idx = abs.indexOf(marker)
        return if (idx >= 0) {
            "Download/$CRASH_DIR_NAME/${abs.substring(idx + marker.length)}"
        } else {
            abs
        }
    }

    private fun buildSummaryReport(context: Context): String {
        val now = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS Z", Locale.US).format(Date())
        val crash = LauncherSafeMode.lastCrashSnapshot(context)
        val versionCode = LauncherSafeMode.resolveVersionCode(context)
        val versionName = runCatching {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
        }.getOrDefault(BuildConfig.VERSION_NAME)

        val memInfo = ActivityManager.MemoryInfo()
        runCatching {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            am?.getMemoryInfo(memInfo)
        }
        val freeStorageMb = runCatching {
            val stat = StatFs(Environment.getDataDirectory().path)
            (stat.availableBlocksLong * stat.blockSizeLong) / (1024L * 1024L)
        }.getOrDefault(-1L)

        return buildString {
            appendLine("=== TBox Launcher Safe Mode Crash Report ===")
            appendLine("collectedAt: $now")
            appendLine("packageName: ${context.packageName}")
            appendLine("versionName: $versionName")
            appendLine("versionCode: $versionCode")
            appendLine("flavor: ${BuildConfig.FLAVOR}")
            appendLine("buildType: ${BuildConfig.BUILD_TYPE}")
            appendLine()
            appendLine("--- Safe Mode State ---")
            appendLine("active: ${LauncherSafeMode.isActive}")
            appendLine("triggerReason: ${LauncherSafeMode.triggerReason.code}")
            appendLine("consecutiveFailures: ${LauncherSafeMode.consecutiveFailures}")
            appendLine("debugForceSafeMode: ${LauncherSafeMode.isDebugForceSafeModeEnabled(context)}")
            appendLine("bootId: ${LauncherSafeMode.readBootId()}")
            appendLine("elapsedRealtimeMs: ${SystemClock.elapsedRealtime()}")
            appendLine("uptimeMs: ${SystemClock.uptimeMillis()}")
            appendLine()
            appendLine("--- Device & OS ---")
            appendLine("manufacturer: ${Build.MANUFACTURER}")
            appendLine("brand: ${Build.BRAND}")
            appendLine("model: ${Build.MODEL}")
            appendLine("device: ${Build.DEVICE}")
            appendLine("product: ${Build.PRODUCT}")
            appendLine("board: ${Build.BOARD}")
            appendLine("hardware: ${Build.HARDWARE}")
            appendLine("androidRelease: ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
            appendLine("fingerprint: ${Build.FINGERPRINT}")
            appendLine("supportedAbis: ${Build.SUPPORTED_ABIS.joinToString(",")}")
            appendLine(
                "memoryMb: avail=${memInfo.availMem / (1024 * 1024)} / " +
                    "total=${memInfo.totalMem / (1024 * 1024)} lowMemory=${memInfo.lowMemory}",
            )
            appendLine("dataFreeStorageMb: $freeStorageMb")
            appendLine()
            appendLine("--- Last Uncaught Java/Kotlin Exception ---")
            if (crash.summary.isBlank() && crash.stacktrace.isBlank()) {
                appendLine("(none recorded — crash may have been native SIGSEGV/SIGABRT, OOM/LMK, or ANR)")
            } else {
                val crashTime = if (crash.timestampMs > 0L) {
                    SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS Z", Locale.US).format(Date(crash.timestampMs))
                } else {
                    "unknown"
                }
                appendLine("timestamp: $crashTime")
                appendLine("summary: ${crash.summary}")
                appendLine("stacktrace:")
                appendLine(crash.stacktrace)
            }
            appendLine()
            appendLine("--- Sanitized Launcher Config Snapshot ---")
            append(buildSanitizedConfigSnapshot(context))
        }
    }

    private fun buildSanitizedConfigSnapshot(context: Context): String {
        val appPrefs = context.getSharedPreferences("tbox_launcher_app_config", Context.MODE_PRIVATE)
        val themePrefs = context.getSharedPreferences("tbox_launcher_theme", Context.MODE_PRIVATE)
        val bootPrefs = context.getSharedPreferences("tbox_boot_tracker", Context.MODE_PRIVATE)

        val appDiagnosticKeys = listOf(
            "wallpaper_dark_uri",
            "wallpaper_light_uri",
            "wallpaper_scale_mode",
            "wallpaper_ambilight_mode",
            "wallpaper_ambilight_animate_live",
            "wallpaper_ambilight_animate_live_fps",
            "exp_floating_ui",
            "floating_ui_panel_transparency_light",
            "floating_ui_panel_transparency_dark",
            "content_saturation_light",
            "content_saturation_dark",
            "floating_ui_corner_radius",
            "exp_floating_corners_overlay",
            "exp_floating_corners_gles",
            "exp_enable_api28_render_node_compat",
            "exp_live_wallpaper_surface_view",
            "exp_yandex_nav_ui_optimization",
            "exp_virtual_display_mode",
            "exp_virtual_display_one_app_per_display",
            "exp_virtual_display_surface_view",
            "exp_virtual_display_unfocus_ime",
            "exp_virtual_display_dpi",
            "exp_pin_3d_render_cpu45",
            "exp_pin_can_bus_cpu45",
            "exp_pin_render_thread_always_cpu05",
            "exp_pin_render_thread_smart_cpu05",
            "exp_pin_service_bg_threads_cpu05",
            "exp_pin_light_pollers_cpu05",
            "exp_never_hide_left_car_model",
            "exp_call_audio_route_activation",
            "exp_home_move_task_to_back",
            "exp_home_windowing_mode",
            "exp_player_launch_mode",
            "autostart_item_key",
            "boot_log_enabled",
            "use_new_settings_view",
        )

        return buildString {
            appendLine("[tbox_launcher_app_config]")
            for (key in appDiagnosticKeys) {
                if (appPrefs.contains(key)) {
                    appendLine("  $key = ${appPrefs.all[key]}")
                }
            }
            appendLine("[tbox_launcher_theme]")
            for ((key, value) in themePrefs.all.toSortedMap()) {
                appendLine("  $key = $value")
            }
            appendLine("[tbox_boot_tracker]")
            for ((key, value) in bootPrefs.all.toSortedMap()) {
                appendLine("  $key = $value")
            }
        }
    }

    private fun buildDropboxReport(): String = buildString {
        appendLine("=== dumpsys dropbox (index) ===")
        appendLine(runCommandBounded(listOf("dumpsys", "dropbox"), timeoutMs = 4_000L, maxBytes = 512 * 1024))
        for (tag in DROPBOX_CRASH_TAGS) {
            appendLine()
            appendLine("=== dumpsys dropbox --print $tag ===")
            appendLine(
                runCommandBounded(
                    listOf("dumpsys", "dropbox", "--print", tag),
                    timeoutMs = 4_000L,
                    maxBytes = 512 * 1024,
                ),
            )
        }
    }

    private fun buildDumpsysReport(packageName: String): String = buildString {
        appendLine("=== dumpsys meminfo $packageName ===")
        appendLine(runCommandBounded(listOf("dumpsys", "meminfo", packageName), timeoutMs = 4_000L, maxBytes = 512 * 1024))
        appendLine()
        appendLine("=== dumpsys activity crashes ===")
        appendLine(runCommandBounded(listOf("dumpsys", "activity", "crashes"), timeoutMs = 4_000L, maxBytes = 512 * 1024))
        appendLine()
        appendLine("=== dumpsys activity processes ===")
        appendLine(runCommandBounded(listOf("dumpsys", "activity", "processes"), timeoutMs = 4_000L, maxBytes = 768 * 1024))
        appendLine()
        appendLine("=== dumpsys window windows ===")
        appendLine(runCommandBounded(listOf("dumpsys", "window", "windows"), timeoutMs = 4_000L, maxBytes = 768 * 1024))
    }

    private fun collectCommandToFile(
        fileName: String,
        command: List<String>,
        timeoutMs: Long,
        sessionDir: File,
        collectedFiles: MutableList<String>,
        warnings: MutableList<String>,
    ) {
        val output = runCommandBounded(command, timeoutMs = timeoutMs, maxBytes = MAX_CMD_OUTPUT_BYTES)
        runCatching {
            File(sessionDir, fileName).writeText(output)
            collectedFiles.add(fileName)
        }.onFailure { err ->
            warnings.add("$fileName: ${err.message ?: err.javaClass.simpleName}")
        }
    }

    private fun runCommandBounded(
        command: List<String>,
        timeoutMs: Long,
        maxBytes: Int,
    ): String {
        var process: Process? = null
        return try {
            process = ProcessBuilder(command)
                .redirectErrorStream(true)
                .start()
            val out = ByteArrayOutputStream()
            var truncated = false
            val readerThread = Thread {
                runCatching {
                    BufferedInputStream(process.inputStream).use { input ->
                        val buf = ByteArray(8192)
                        while (true) {
                            val read = input.read(buf)
                            if (read <= 0) break
                            val remaining = maxBytes - out.size()
                            if (remaining > 0) {
                                out.write(buf, 0, minOf(read, remaining))
                            } else {
                                truncated = true
                            }
                        }
                    }
                }
            }.apply {
                isDaemon = true
                start()
            }

            val finished = process.waitFor(timeoutMs, TimeUnit.MILLISECONDS)
            if (!finished) {
                process.destroyForcibly()
            }
            readerThread.join(1_000L)
            val exitCode = if (finished) runCatching { process.exitValue() }.getOrDefault(-1) else -1
            val text = out.toString(Charsets.UTF_8.name())
            buildString {
                if (text.isNotEmpty()) {
                    append(text)
                    if (!text.endsWith("\n")) appendLine()
                }
                if (!finished) {
                    appendLine("[timed out after ${timeoutMs}ms: ${command.joinToString(" ")}]")
                }
                if (truncated) {
                    appendLine("[output truncated at $maxBytes bytes]")
                }
                if (text.isEmpty() && finished) {
                    appendLine("[no output; exitCode=$exitCode]")
                }
            }
        } catch (err: Throwable) {
            "[command failed (${command.joinToString(" ")}): ${err.javaClass.simpleName}: ${err.message}]\n"
        } finally {
            runCatching { process?.destroy() }
        }
    }

    private fun copyDiagAndDclLogs(
        context: Context,
        targetDir: File,
        collectedFiles: MutableList<String>,
        warnings: MutableList<String>,
    ) {
        val candidates = mutableListOf<Pair<File, String>>()

        // DiagFileLog files (both external and internal locations)
        listOfNotNull(
            context.getExternalFilesDir(null)?.let { File(it, "diag") },
            File(context.filesDir, "diag"),
        ).forEachIndexed { idx, dir ->
            val suffix = if (idx == 0) "" else "_internal"
            listOf("tbox-diag.log", "tbox-diag.prev.log").forEach { name ->
                val f = File(dir, name)
                if (f.exists() && f.isFile && f.length() > 0L) {
                    candidates.add(f to "${name.removeSuffix(".log")}$suffix.log")
                }
            }
        }

        // Most recent files from Download/DCLlogs
        val dclLogsDirs = listOfNotNull(
            runCatching {
                File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "DCLlogs")
            }.getOrNull(),
            runCatching {
                context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)?.let { File(it, "DCLlogs") }
            }.getOrNull(),
        )
        val recentDclLogs = dclLogsDirs
            .filter { it.exists() && it.isDirectory }
            .flatMap { dir -> dir.listFiles { f -> f.isFile && f.length() > 0L }?.toList().orEmpty() }
            .distinctBy { it.absolutePath }
            .sortedByDescending { it.lastModified() }
            .take(MAX_RECENT_DCLLOGS_TO_COPY)

        recentDclLogs.forEach { file ->
            candidates.add(file to "dcllogs_${file.name}")
        }

        if (candidates.isEmpty()) return
        runCatching { targetDir.mkdirs() }

        for ((source, destName) in candidates) {
            runCatching {
                val dest = File(targetDir, destName)
                copyTailBounded(source, dest, MAX_COPIED_APP_LOG_BYTES)
                collectedFiles.add("app_logs/$destName")
            }.onFailure { err ->
                warnings.add("copy ${source.name}: ${err.message ?: err.javaClass.simpleName}")
            }
        }
    }

    private fun collectTombstonesBestEffort(
        sessionDir: File,
        collectedFiles: MutableList<String>,
    ) {
        runCatching {
            val tombstoneDir = File("/data/tombstones")
            if (!tombstoneDir.exists() || !tombstoneDir.canRead()) return
            val recent = tombstoneDir.listFiles { f -> f.isFile && f.canRead() }
                ?.sortedByDescending { it.lastModified() }
                ?.take(2)
                .orEmpty()
            if (recent.isEmpty()) return
            val destDir = File(sessionDir, "tombstones").apply { mkdirs() }
            recent.forEach { src ->
                val dst = File(destDir, src.name)
                copyTailBounded(src, dst, MAX_COPIED_APP_LOG_BYTES)
                collectedFiles.add("tombstones/${src.name}")
            }
        }
    }

    private fun copyTailBounded(source: File, dest: File, maxBytes: Long) {
        val len = source.length()
        if (len <= maxBytes) {
            source.copyTo(dest, overwrite = true)
            return
        }
        source.inputStream().use { input ->
            val skip = len - maxBytes
            var remaining = skip
            while (remaining > 0) {
                val skipped = input.skip(remaining)
                if (skipped <= 0) break
                remaining -= skipped
            }
            dest.outputStream().use { output ->
                output.write("[... truncated first $skip bytes ...]\n".toByteArray(Charsets.UTF_8))
                input.copyTo(output, bufferSize = 16 * 1024)
            }
        }
    }
}
