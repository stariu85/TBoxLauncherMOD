package vad.dashing.tbox

import android.app.Activity
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import androidx.datastore.preferences.core.edit
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import vad.dashing.tbox.mbcan.MbCanAvailability
import vad.dashing.tbox.mbcan.MbCanCommand
import vad.dashing.tbox.mbcan.MbCanKnownVehiclePropertyId
import vad.dashing.tbox.mbcan.UniversalCanRepository
import vad.dashing.tbox.ui.launcher.WallpaperAmbilightMode
import vad.dashing.tbox.update.DclInstallManager
import kotlin.system.exitProcess

enum class SafeModeTriggerReason(val code: String) {
    NONE("none"),
    CRASH_LOOP("crash_loop"),
    MANUAL_DEBUG("manual_debug"),
    ;

    companion object {
        fun fromCode(code: String?): SafeModeTriggerReason =
            entries.firstOrNull { it.code == code } ?: NONE
    }
}

data class SafeModePersistedState(
    val safeModeActive: Boolean = false,
    val triggerReason: SafeModeTriggerReason = SafeModeTriggerReason.NONE,
    val consecutiveFailures: Int = 0,
    val lastBootId: String = "",
    val lastStartRealtimeMs: Long = 0L,
    val lastLaunchStable: Boolean = true,
    val lastVersionCode: Long = 0L,
    val debugForceSafeMode: Boolean = false,
)

data class SafeModeStartupEvaluation(
    val enterSafeMode: Boolean,
    val triggerReason: SafeModeTriggerReason,
    val nextConsecutiveFailures: Int,
    val versionUpgraded: Boolean,
)

data class SafeModeCrashSnapshot(
    val summary: String,
    val stacktrace: String,
    val timestampMs: Long,
)

/**
 * Pure, unit-testable state transition for launcher startup crash-loop detection.
 *
 * Rules:
 * 1. If manual debug force flag is enabled, always enter Safe Mode ([SafeModeTriggerReason.MANUAL_DEBUG]).
 * 2. If the installed APK `versionCode` changed since the previous launch, clear crash-loop latch
 *    and failure counters so a hotfix update can boot normally.
 * 3. If Safe Mode was already latched, remain in Safe Mode until the user explicitly chooses
 *    Normal Startup or updates the APK.
 * 4. If the previous launch did NOT reach stability (`lastLaunchStable == false`), occurred within
 *    the same kernel boot session (`boot_id` matches, or realtime did not regress when `boot_id`
 *    is unavailable), and restarted within [loopWindowMs], increment `consecutiveFailures`.
 *    Once `consecutiveFailures >= failureThreshold` (3 failed startups), enter Safe Mode.
 */
internal fun evaluateStartupSafeMode(
    prev: SafeModePersistedState,
    currentBootId: String,
    nowRealtimeMs: Long,
    currentVersionCode: Long,
    failureThreshold: Int = LauncherSafeMode.FAILURE_THRESHOLD,
    loopWindowMs: Long = LauncherSafeMode.CRASH_LOOP_WINDOW_MS,
): SafeModeStartupEvaluation {
    val versionUpgraded =
        prev.lastVersionCode > 0L && currentVersionCode > 0L && prev.lastVersionCode != currentVersionCode

    if (prev.debugForceSafeMode) {
        return SafeModeStartupEvaluation(
            enterSafeMode = true,
            triggerReason = SafeModeTriggerReason.MANUAL_DEBUG,
            nextConsecutiveFailures = if (versionUpgraded) 0 else prev.consecutiveFailures,
            versionUpgraded = versionUpgraded,
        )
    }

    if (versionUpgraded) {
        return SafeModeStartupEvaluation(
            enterSafeMode = false,
            triggerReason = SafeModeTriggerReason.NONE,
            nextConsecutiveFailures = 0,
            versionUpgraded = true,
        )
    }

    if (prev.safeModeActive) {
        val reason = if (prev.triggerReason != SafeModeTriggerReason.NONE) {
            prev.triggerReason
        } else {
            SafeModeTriggerReason.CRASH_LOOP
        }
        return SafeModeStartupEvaluation(
            enterSafeMode = true,
            triggerReason = reason,
            nextConsecutiveFailures = prev.consecutiveFailures.coerceAtLeast(failureThreshold),
            versionUpgraded = false,
        )
    }

    val sameBoot = when {
        prev.lastBootId.isNotEmpty() && currentBootId.isNotEmpty() -> prev.lastBootId == currentBootId
        prev.lastStartRealtimeMs > 0L -> nowRealtimeMs >= prev.lastStartRealtimeMs
        else -> false
    }
    val deltaMs = nowRealtimeMs - prev.lastStartRealtimeMs
    val withinLoopWindow = prev.lastStartRealtimeMs > 0L && deltaMs in 0L..loopWindowMs

    if (!prev.lastLaunchStable && sameBoot && withinLoopWindow) {
        val nextFailures = prev.consecutiveFailures + 1
        if (nextFailures >= failureThreshold) {
            return SafeModeStartupEvaluation(
                enterSafeMode = true,
                triggerReason = SafeModeTriggerReason.CRASH_LOOP,
                nextConsecutiveFailures = nextFailures,
                versionUpgraded = false,
            )
        }
        return SafeModeStartupEvaluation(
            enterSafeMode = false,
            triggerReason = SafeModeTriggerReason.NONE,
            nextConsecutiveFailures = nextFailures,
            versionUpgraded = false,
        )
    }

    return SafeModeStartupEvaluation(
        enterSafeMode = false,
        triggerReason = SafeModeTriggerReason.NONE,
        nextConsecutiveFailures = 0,
        versionUpgraded = false,
    )
}

/**
 * Safe Mode / Recovery Mode controller for TBox Launcher.
 *
 * Uses synchronous SharedPreferences `commit()` on startup and crash paths so
 * crash loops are recorded even if the process terminates via SIGSEGV / native crash
 * milliseconds later.
 */
object LauncherSafeMode {
    private const val TAG = "LauncherSafeMode"
    private val recoveryScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    internal const val PREFS_NAME = "tbox_launcher_safe_mode"
    internal const val FAILURE_THRESHOLD = 3
    internal const val CRASH_LOOP_WINDOW_MS = 60_000L
    internal const val STABLE_LAUNCH_DELAY_MS = 15_000L

    const val TBOX_MONITOR_PACKAGE = "vad.dashing.tbox"
    private const val ANDROID_SETTINGS_PACKAGE = "com.android.settings"

    private const val KEY_SAFE_MODE_ACTIVE = "safe_mode_active"
    private const val KEY_SAFE_MODE_REASON = "safe_mode_reason"
    private const val KEY_CONSECUTIVE_FAILURES = "consecutive_failures"
    private const val KEY_LAST_BOOT_ID = "last_boot_id"
    private const val KEY_LAST_START_REALTIME_MS = "last_start_realtime_ms"
    private const val KEY_LAST_LAUNCH_STABLE = "last_launch_stable"
    private const val KEY_LAST_VERSION_CODE = "last_version_code"
    private const val KEY_DEBUG_FORCE_SAFE_MODE = "debug_force_safe_mode"
    private const val KEY_LAST_CRASH_SUMMARY = "last_crash_summary"
    private const val KEY_LAST_CRASH_STACKTRACE = "last_crash_stacktrace"
    private const val KEY_LAST_CRASH_TIMESTAMP_MS = "last_crash_timestamp_ms"

    private const val MAX_STACKTRACE_CHARS = 16_384
    private const val MAX_SUMMARY_CHARS = 280

    private val initialized = AtomicBoolean(false)

    @Volatile
    var isActive: Boolean = false
        private set

    @Volatile
    var triggerReason: SafeModeTriggerReason = SafeModeTriggerReason.NONE
        private set

    @Volatile
    var consecutiveFailures: Int = 0
        private set

    private val debugForceRevision = MutableStateFlow(0)
    val debugForceSafeModeRevisionFlow: StateFlow<Int> = debugForceRevision.asStateFlow()

    /**
     * Called at the very beginning of [LauncherApplication.attachBaseContext], before
     * any runtime patches (such as `Api28RenderNodeCompat`), native libraries, or subsystems.
     */
    fun onApplicationAttachBaseContext(base: Context) {
        if (!initialized.compareAndSet(false, true)) return
        runCatching {
            val prefs = base.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val prev = SafeModePersistedState(
                safeModeActive = prefs.getBoolean(KEY_SAFE_MODE_ACTIVE, false),
                triggerReason = SafeModeTriggerReason.fromCode(prefs.getString(KEY_SAFE_MODE_REASON, null)),
                consecutiveFailures = prefs.getInt(KEY_CONSECUTIVE_FAILURES, 0),
                lastBootId = prefs.getString(KEY_LAST_BOOT_ID, "").orEmpty(),
                lastStartRealtimeMs = prefs.getLong(KEY_LAST_START_REALTIME_MS, 0L),
                lastLaunchStable = prefs.getBoolean(KEY_LAST_LAUNCH_STABLE, true),
                lastVersionCode = prefs.getLong(KEY_LAST_VERSION_CODE, 0L),
                debugForceSafeMode = prefs.getBoolean(KEY_DEBUG_FORCE_SAFE_MODE, false),
            )
            val bootId = readBootId()
            val nowRealtime = SystemClock.elapsedRealtime()
            val versionCode = resolveVersionCode(base)

            val evaluation = evaluateStartupSafeMode(
                prev = prev,
                currentBootId = bootId,
                nowRealtimeMs = nowRealtime,
                currentVersionCode = versionCode,
            )

            isActive = evaluation.enterSafeMode
            triggerReason = evaluation.triggerReason
            consecutiveFailures = evaluation.nextConsecutiveFailures

            val editor = prefs.edit()
                .putBoolean(KEY_SAFE_MODE_ACTIVE, evaluation.enterSafeMode)
                .putString(KEY_SAFE_MODE_REASON, evaluation.triggerReason.code)
                .putInt(KEY_CONSECUTIVE_FAILURES, evaluation.nextConsecutiveFailures)
                .putString(KEY_LAST_BOOT_ID, bootId)
                .putLong(KEY_LAST_START_REALTIME_MS, nowRealtime)
                .putLong(KEY_LAST_VERSION_CODE, versionCode)

            if (evaluation.enterSafeMode) {
                // Safe Mode itself should not inflate the normal-boot crash counter.
                editor.putBoolean(KEY_LAST_LAUNCH_STABLE, true)
            } else {
                // Mark startup as in-progress until first draw + STABLE_LAUNCH_DELAY_MS elapses.
                editor.putBoolean(KEY_LAST_LAUNCH_STABLE, false)
            }
            editor.commit()

            Log.w(
                TAG,
                "Startup evaluation: active=$isActive reason=${triggerReason.code} " +
                    "failures=$consecutiveFailures versionUpgraded=${evaluation.versionUpgraded} " +
                    "versionCode=$versionCode",
            )
        }.onFailure { err ->
            Log.e(TAG, "Failed to evaluate safe mode state on startup", err)
        }
    }

    /**
     * Marks the current normal-mode startup as stable (called ~15s after first frame draw).
     */
    fun markStartupStable(context: Context) {
        if (isActive) return
        runCatching {
            consecutiveFailures = 0
            context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_LAST_LAUNCH_STABLE, true)
                .putInt(KEY_CONSECUTIVE_FAILURES, 0)
                .putBoolean(KEY_SAFE_MODE_ACTIVE, false)
                .putString(KEY_SAFE_MODE_REASON, SafeModeTriggerReason.NONE.code)
                .apply()
            Log.i(TAG, "Launcher startup confirmed stable; crash-loop counter reset")
        }
    }

    /**
     * Synchronously records the last uncaught Java/Kotlin crash for display and export in Safe Mode.
     */
    fun recordUncaughtCrash(context: Context, threadName: String, throwable: Throwable) {
        runCatching {
            val summaryRaw = "[$threadName] ${throwable.javaClass.name}: ${throwable.message.orEmpty()}"
            val summary = summaryRaw.trim().take(MAX_SUMMARY_CHARS)
            val sw = StringWriter()
            throwable.printStackTrace(PrintWriter(sw))
            val stacktrace = sw.toString().take(MAX_STACKTRACE_CHARS)
            context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_LAST_CRASH_SUMMARY, summary)
                .putString(KEY_LAST_CRASH_STACKTRACE, stacktrace)
                .putLong(KEY_LAST_CRASH_TIMESTAMP_MS, System.currentTimeMillis())
                .commit()
        }
    }

    fun lastCrashSnapshot(context: Context): SafeModeCrashSnapshot {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return SafeModeCrashSnapshot(
            summary = prefs.getString(KEY_LAST_CRASH_SUMMARY, "").orEmpty(),
            stacktrace = prefs.getString(KEY_LAST_CRASH_STACKTRACE, "").orEmpty(),
            timestampMs = prefs.getLong(KEY_LAST_CRASH_TIMESTAMP_MS, 0L),
        )
    }

    fun isDebugForceSafeModeEnabled(context: Context): Boolean =
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_DEBUG_FORCE_SAFE_MODE, false)

    fun setDebugForceSafeModeEnabled(context: Context, enabled: Boolean) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_DEBUG_FORCE_SAFE_MODE, enabled)
            .apply {
                if (!enabled && triggerReason == SafeModeTriggerReason.MANUAL_DEBUG) {
                    putBoolean(KEY_SAFE_MODE_ACTIVE, false)
                    putString(KEY_SAFE_MODE_REASON, SafeModeTriggerReason.NONE.code)
                }
            }
            .commit()
        debugForceRevision.update { it + 1 }
    }

    /**
     * Resets wallpaper URIs, ambilight, floating UI transparency, and corner overlays.
     */
    fun resetWallpapersAndTransparency(context: Context) {
        val appCtx = context.applicationContext
        appCtx.getSharedPreferences("tbox_launcher_app_config", Context.MODE_PRIVATE)
            .edit()
            .putString("wallpaper_dark_uri", "")
            .putString("wallpaper_light_uri", "")
            .putInt("wallpaper_ambilight_mode", WallpaperAmbilightMode.OFF.code)
            .putBoolean("wallpaper_ambilight_animate_live", false)
            .putBoolean("exp_floating_ui", false)
            .putBoolean("exp_floating_corners_overlay", false)
            .putBoolean("exp_floating_corners_gles", false)
            .commit()
        Log.w(TAG, "Recovery action: reset wallpapers & transparency")
    }

    /**
     * Disables all experimental toggles (RenderNode compat, VD, CPU affinity, overlays, etc.).
     */
    fun resetExperimentalSettings(context: Context) {
        val appCtx = context.applicationContext
        appCtx.getSharedPreferences("tbox_launcher_app_config", Context.MODE_PRIVATE)
            .edit()
            .putBoolean("exp_enable_api28_render_node_compat", false)
            .putBoolean("exp_live_wallpaper_surface_view", false)
            .putBoolean("exp_never_hide_left_car_model", false)
            .putBoolean("exp_call_audio_route_activation", false)
            .putBoolean("exp_yandex_nav_ui_optimization", false)
            .putBoolean("exp_floating_ui", false)
            .putBoolean("exp_floating_corners_overlay", false)
            .putBoolean("exp_floating_corners_gles", false)
            .putBoolean("exp_hide_apps_on_home", false)
            .putBoolean("exp_home_move_task_to_back", false)
            .putBoolean("exp_home_windowing_mode", false)
            .putBoolean("exp_virtual_display_mode", false)
            .putBoolean("exp_app_management_via_root_service", false)
            .putBoolean("exp_virtual_display_one_app_per_display", false)
            .putBoolean("exp_virtual_display_surface_view", false)
            .putBoolean("exp_virtual_display_unfocus_ime", false)
            .putBoolean("exp_pin_3d_render_cpu45", false)
            .putBoolean("exp_pin_can_bus_cpu45", false)
            .putBoolean("exp_pin_render_thread_always_cpu05", false)
            .putBoolean("exp_pin_render_thread_smart_cpu05", false)
            .putBoolean("exp_pin_service_bg_threads_cpu05", false)
            .putBoolean("exp_pin_light_pollers_cpu05", false)
            .remove("exp_player_launch_mode")
            .commit()
        Log.w(TAG, "Recovery action: reset experimental settings")
    }

    /**
     * Disables launcher autostart shortcut and all automatic theme/weather switches,
     * falling back to static dark theme.
     */
    fun resetAutostartAndTheme(context: Context) {
        val appCtx = context.applicationContext
        appCtx.getSharedPreferences("tbox_launcher_app_config", Context.MODE_PRIVATE)
            .edit()
            .remove("autostart_item_key")
            .putBoolean("media_autoplay_on_start", false)
            .putBoolean("media_widget_autoplay_on_start", false)
            .commit()
        appCtx.getSharedPreferences("tbox_launcher_theme", Context.MODE_PRIVATE)
            .edit()
            .putBoolean("auto_theme_system_enabled", false)
            .putBoolean("auto_theme_solar_enabled", false)
            .putBoolean("auto_theme_headlights_enabled", false)
            .putBoolean("dark_theme", true)
            .putBoolean("winter_theme_enabled", false)
            .putBoolean("rain_theme_enabled", false)
            .putInt("weather_particle_color_position", 25)
            .putBoolean("auto_weather_rain_snow_enabled", false)
            .commit()
        TboxRepository.updateCurrentTheme(2)
        recoveryScope.launch {
            runCatching { SettingsManager(appCtx).saveCurrentTheme(2) }
                .onFailure { Log.w(TAG, "Failed to reset persisted current theme", it) }
        }
        Log.w(TAG, "Recovery action: disabled autostart and auto-theme")
    }

    /**
     * Clears all launcher preferences and DataStore (preserving Wi-Fi AP cache and safe mode metadata).
     */
    suspend fun resetAllLauncherSettings(context: Context) = withContext(Dispatchers.IO) {
        val appCtx = context.applicationContext
        val preserved = setOf(PREFS_NAME, "tbox_launcher_wifi_ap")
        val knownPrefNames = mutableSetOf(
            "tbox_launcher_app_config",
            "tbox_launcher_home",
            "tbox_launcher_theme",
            "tbox_launcher_state",
            "tbox_launcher_solar",
            "tbox_launcher_split_preset",
            "tbox_launcher_split_presets",
            "tbox_launcher_custom_widgets",
            "tbox_mirror_fold_store",
            "launcher_top_shade_prefs",
            "tbox_launcher_history",
            "tbox_can_data_persistence",
            "tbox_boot_tracker",
            "tbox_launch_counts",
        )
        runCatching {
            val sharedPrefsDir = File(appCtx.applicationInfo.dataDir, "shared_prefs")
            if (sharedPrefsDir.exists() && sharedPrefsDir.isDirectory) {
                sharedPrefsDir.listFiles()?.forEach { file ->
                    if (file.isFile && file.name.endsWith(".xml")) {
                        val prefName = file.name.removeSuffix(".xml")
                        if (prefName !in preserved) {
                            knownPrefNames.add(prefName)
                        }
                    }
                }
            }
        }
        for (prefName in knownPrefNames) {
            if (prefName in preserved) continue
            runCatching {
                appCtx.getSharedPreferences(prefName, Context.MODE_PRIVATE)
                    .edit()
                    .clear()
                    .commit()
            }
        }
        runCatching {
            appCtx.settingsDataStore.edit { it.clear() }
        }
        Log.w(TAG, "Recovery action: full reset of launcher settings (${knownPrefNames.size} prefs + DataStore)")
    }

    /**
     * Synchronously clears Safe Mode latch, crash-loop counter, and manual debug flag so
     * the next startup (after process restart or full HU reboot) boots in normal launcher mode.
     */
    fun clearSafeModeFlagsForNormalBoot(context: Context) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_SAFE_MODE_ACTIVE, false)
            .putString(KEY_SAFE_MODE_REASON, SafeModeTriggerReason.NONE.code)
            .putInt(KEY_CONSECUTIVE_FAILURES, 0)
            .putBoolean(KEY_LAST_LAUNCH_STABLE, true)
            .putBoolean(KEY_DEBUG_FORCE_SAFE_MODE, false)
            .commit()
        isActive = false
        triggerReason = SafeModeTriggerReason.NONE
        consecutiveFailures = 0
        debugForceRevision.update { it + 1 }
    }

    /**
     * Clears Safe Mode flags (including manual debug force flag) and restarts the launcher
     * in a fresh process so normal initialization runs cleanly.
     */
    fun exitSafeModeAndRestart(activity: Activity) {
        clearSafeModeFlagsForNormalBoot(activity)
        restartLauncherProcess(activity)
    }

    /**
     * Clears Safe Mode flags so the next boot starts the normal launcher, then requests
     * a full head unit (system) reboot via mbCAN (`eSYSTEM_REBOOT`), falling back to
     * root `svc power reboot` / `reboot` or [PowerManager.reboot].
     *
     * @return `true` if a reboot command succeeded, `false` if none of the reboot paths were available.
     */
    suspend fun rebootSystemIntoNormalMode(context: Context): Boolean = withContext(Dispatchers.IO) {
        val appCtx = context.applicationContext
        clearSafeModeFlagsForNormalBoot(appCtx)
        Log.w(TAG, "Recovery action: rebooting head unit into normal launcher mode")

        // 1. Primary path on Jetour Dashing HU: bind UniversalCanRepository on-demand and send eSYSTEM_REBOOT.
        val mbCanOk = runCatching {
            withTimeoutOrNull(4_000L) {
                UniversalCanRepository.bind()
                val deadline = SystemClock.elapsedRealtime() + 2_500L
                while (UniversalCanRepository.availability.value !is MbCanAvailability.Available &&
                    SystemClock.elapsedRealtime() < deadline
                ) {
                    delay(150L)
                }
                val result = UniversalCanRepository.execute(
                    MbCanCommand.SetProperty(
                        MbCanKnownVehiclePropertyId.SYSTEM_REBOOT,
                        MbCanKnownVehiclePropertyId.SYSTEM_REBOOT_VALUE,
                    ),
                )
                Log.w(TAG, "HU reboot via mbCAN result: ok=${result.success} msg=${result.message}")
                result.success
            } ?: false
        }.onFailure { err ->
            Log.w(TAG, "HU reboot via mbCAN failed", err)
        }.getOrDefault(false)
        if (mbCanOk) return@withContext true

        // 2. Fallback: rooted shell reboot commands
        val rootRebootCommands = listOf(
            listOf("su", "-c", "svc power reboot"),
            listOf("su", "-c", "reboot"),
        )
        for (cmd in rootRebootCommands) {
            val ok = runCatching {
                val proc = ProcessBuilder(cmd).redirectErrorStream(true).start()
                val finished = proc.waitFor(3_000L, TimeUnit.MILLISECONDS)
                if (!finished) {
                    proc.destroyForcibly()
                    false
                } else {
                    proc.exitValue() == 0
                }
            }.getOrDefault(false)
            if (ok) {
                Log.w(TAG, "HU reboot command accepted: ${cmd.joinToString(" ")}")
                return@withContext true
            }
        }

        // 3. Fallback: PowerManager.reboot (if privileged)
        val pmOk = runCatching {
            val pm = appCtx.getSystemService(Context.POWER_SERVICE) as? PowerManager
            pm?.reboot(null)
            pm != null
        }.onFailure { err ->
            Log.w(TAG, "PowerManager.reboot unavailable", err)
        }.getOrDefault(false)
        pmOk
    }

    /**
     * Enables the manual debug Safe Mode flag and restarts the launcher process immediately.
     */
    fun restartIntoSafeModeNow(context: Context) {
        setDebugForceSafeModeEnabled(context, true)
        restartLauncherProcess(context)
    }

    fun openDclInstall(context: Context): Boolean = DclInstallManager.open(context)

    fun openTboxMonitor(context: Context): Boolean {
        val intent = context.packageManager.getLaunchIntentForPackage(TBOX_MONITOR_PACKAGE)
            ?: return false
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            context.startActivity(intent)
            true
        }.onFailure { err ->
            Log.e(TAG, "Failed to open TBox Monitor", err)
        }.getOrDefault(false)
    }

    fun openAndroidSettings(context: Context): Boolean {
        val primary = Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (runCatching { context.startActivity(primary); true }.getOrDefault(false)) {
            return true
        }
        val fallback = context.packageManager.getLaunchIntentForPackage(ANDROID_SETTINGS_PACKAGE)
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ?: return false
        return runCatching {
            context.startActivity(fallback)
            true
        }.onFailure { err ->
            Log.e(TAG, "Failed to open Android Settings", err)
        }.getOrDefault(false)
    }

    fun restartLauncherProcess(context: Context) {
        val appCtx = context.applicationContext
        val relaunchIntent = Intent(appCtx, LauncherHomeActivity::class.java).apply {
            action = Intent.ACTION_MAIN
            addCategory(Intent.CATEGORY_HOME)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        }

        // Schedule a fallback relaunch via AlarmManager in case this launcher is not currently
        // set as the default HOME handler (e.g. during development or testing).
        runCatching {
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            val pending = PendingIntent.getActivity(appCtx, 0x5AFE, relaunchIntent, flags)
            val am = appCtx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
            am?.set(AlarmManager.ELAPSED_REALTIME, SystemClock.elapsedRealtime() + 350L, pending)
        }.onFailure { err ->
            Log.w(TAG, "Failed to schedule AlarmManager relaunch fallback", err)
        }

        runCatching { appCtx.startActivity(relaunchIntent) }
        if (context is Activity) {
            runCatching { context.finishAffinity() }
        }

        Handler(Looper.getMainLooper()).postDelayed({
            Process.killProcess(Process.myPid())
            exitProcess(0)
        }, 150L)
    }

    internal fun readBootId(): String =
        runCatching {
            File("/proc/sys/kernel/random/boot_id").readText().trim()
        }.getOrDefault("")

    internal fun resolveVersionCode(context: Context): Long =
        runCatching {
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(
                    context.packageName,
                    PackageManager.PackageInfoFlags.of(0),
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(context.packageName, 0)
            }
            info.longVersionCode
        }.getOrDefault(0L)
}
