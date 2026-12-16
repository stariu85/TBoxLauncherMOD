package vad.dashing.tbox.ui.launcher

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import vad.dashing.tbox.CanDataRepository
import vad.dashing.tbox.DclLogRecorder
import vad.dashing.tbox.api.DclUiStateNotifier
import vad.dashing.tbox.mbcan.UniversalCanRepository
import vad.dashing.tbox.settingsDataStore
import java.io.File
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

internal enum class LauncherProfileContentGroup(val key: String) {
    WALLPAPERS("wallpapers"),
    THEME("theme"),
    BOTTOM_BAR("bottom_bar"),
    TOP_BAR("top_bar"),
    SHADE("shade"),
    ADAS_PANEL("adas_panel"),
    HOME("home"),
    SETTINGS("settings"),
}

internal data class LauncherProfileApplyFailure(
    val group: LauncherProfileContentGroup?,
    val message: String,
)

private const val APP_CONFIG_PREFS = "tbox_launcher_app_config"
private const val THEME_PREFS = "tbox_launcher_theme"
private const val PROFILE_SETTINGS_PREFS = "tbox_launcher_profile_settings"
private const val TOP_SHADE_PREFS = "launcher_top_shade_prefs"
private const val SPLIT_PRESETS_PREFS = "tbox_launcher_split_presets"
private const val WALLPAPER_DIR = "wallpapers"
private const val PROFILE_WALLPAPER_DIR = "profile_wallpapers"
private const val PROFILE_LOG_TAG = "LauncherProfiles"
private const val KEY_PROFILE_SYNC_MIGRATED_V1 = "profile_sync_system_migrated_v1"
private const val MIGRATION_FLAG_SUFFIX = "_v1"
private const val SYNC_DEBOUNCE_MS = 120L

private fun logProfile(message: String) {
    Log.i(PROFILE_LOG_TAG, message)
    DclLogRecorder.log("PROFILES", message)
}

private val SHARED_PANEL_TRANSPARENCY_KEYS = setOf(
    "floating_ui_panel_transparency",
    "floating_ui_panel_transparency_light",
    "floating_ui_panel_transparency_dark",
)

private val GLOBAL_EXCLUDED_APP_CONFIG_KEYS = setOf(
    "adas_custom_panels_json",
    "new_settings_last_category_id",
    "new_settings_last_subcategory_id",
    "initial_vehicle_setup_completed",
    "last_cruise_speed_kmh",
    "saved_tire_pressure_fl",
    "saved_tire_pressure_fr",
    "saved_tire_pressure_rl",
    "saved_tire_pressure_rr",
    "saved_tire_temp_fl",
    "saved_tire_temp_fr",
    "saved_tire_temp_rl",
    "saved_tire_temp_rr",
)

private val THEME_PREFS_THEME_KEYS = setOf(
    "dark_theme",
    "auto_theme_system_enabled",
    "auto_theme_solar_enabled",
    "theme_button_visible",
)

private val THEME_PREFS_SETTINGS_KEYS = setOf(
    "winter_theme_enabled",
    "winter_theme_temp_zero_enabled",
    "rain_theme_enabled",
    "weather_particle_color_position",
    "auto_weather_rain_snow_enabled",
)

private enum class DataStoreKeyKind {
    BOOLEAN,
    INT,
    STRING,
}

private val DATASTORE_KEY_KINDS: Map<String, DataStoreKeyKind> = mapOf(
    "current_theme" to DataStoreKeyKind.INT,
    "ui_click_sounds_enabled" to DataStoreKeyKind.BOOLEAN,
    "auto_backup_enabled" to DataStoreKeyKind.BOOLEAN,
    "usb_mount_enabled" to DataStoreKeyKind.BOOLEAN,
    "update_check_enabled" to DataStoreKeyKind.BOOLEAN,
    "update_channel" to DataStoreKeyKind.STRING,
    "head_unit_can_mode" to DataStoreKeyKind.STRING,
    "can_auto_bind_enabled" to DataStoreKeyKind.BOOLEAN,
    "can_auto_bind_locked" to DataStoreKeyKind.BOOLEAN,
)

private data class ProfileGroupSpec(
    val keys: Set<String> = emptySet(),
    val prefixes: List<String> = emptyList(),
    val excludeKeys: Set<String> = emptySet(),
    val extraPrefs: List<String> = emptyList(),
    val themePrefsKeys: Set<String> = emptySet(),
    val dataStoreKeys: Set<String> = emptySet(),
    val includeWallpaperFiles: Boolean = false,
    val includeAllUnclaimedAppConfig: Boolean = false,
)

private val PROFILE_GROUP_SPECS: Map<LauncherProfileContentGroup, ProfileGroupSpec> = mapOf(
    LauncherProfileContentGroup.WALLPAPERS to ProfileGroupSpec(
        keys = setOf(
            "wallpaper_dark_uri",
            "wallpaper_light_uri",
            "wallpaper_scale_mode",
        ),
        includeWallpaperFiles = true,
    ),
    LauncherProfileContentGroup.THEME to ProfileGroupSpec(
        keys = SHARED_PANEL_TRANSPARENCY_KEYS + setOf(
            "exp_floating_ui",
            "floating_ui_card_border",
            "exp_floating_corners_overlay",
            "exp_floating_corners_gles",
            "content_saturation_light",
            "content_saturation_dark",
            "wallpaper_ambilight_mode",
            "wallpaper_ambilight_animate_live",
            "wallpaper_ambilight_animate_live_fps",
        ),
        themePrefsKeys = THEME_PREFS_THEME_KEYS,
        dataStoreKeys = setOf("current_theme"),
    ),
    LauncherProfileContentGroup.BOTTOM_BAR to ProfileGroupSpec(
        keys = setOf("nav_buttons_visible"),
        prefixes = listOf(
            "bottom_bar_",
            "bottom_slots_",
            "dock_",
            "climate_",
            "floating_home_",
        ),
        excludeKeys = setOf("dock_packages"),
    ),
    LauncherProfileContentGroup.TOP_BAR to ProfileGroupSpec(
        prefixes = listOf("top_bar_"),
    ),
    LauncherProfileContentGroup.SHADE to ProfileGroupSpec(
        extraPrefs = listOf(TOP_SHADE_PREFS),
    ),
    LauncherProfileContentGroup.ADAS_PANEL to ProfileGroupSpec(
        keys = setOf(
            "quick_settings_top_panels",
            "quick_settings_bottom_panels",
            "enabled_adas_panel_ids",
            "sidebar_width_dp",
            "panel_swipe_left_map",
            "panel_swipe_right_map",
            "acc_presets_in_quick_settings_visible",
            "smart_panel_enabled",
            "cruise_panel_visible",
            "cruise_panel_position",
            "swap_top_bottom_panels",
            "drive_mode_bar_visible",
            "drive_mode_glow_visible",
            "assist_panel_visible",
            "body_controls_panel_visible",
            "camd_controls_panel_visible",
            "car_color_panel_visible",
            "ambient_drive_mode_link",
            "assist_presets_active_tab",
            "show_player_name_in_widget",
            "enable_media_text_animation",
            "disable_media_card_cover_color",
            "default_media_package",
            "selected_media_packages",
            "exp_player_launch_mode",
            "backflip_animation_enabled",
            "trunk_long_press_enabled",
            "tsr_system_enabled",
            "classic_speed_limit_visible",
            "speed_limit_warning_sound_enabled",
            "speed_limit_x_ratio",
            "speed_limit_y_ratio",
            "ngp_enabled",
            "time_gap_level",
            "cruise_presets_kmh",
            "cruise_engage_action",
            "launcher_settings_on_double_tap",
        ),
        prefixes = listOf(
            "adas_",
            "nav_",
            "car_model_",
            "camera_",
            "tire_",
            "media_",
            "pdc_",
            "headlight_beams_",
        ),
        excludeKeys = setOf("nav_buttons_visible", "adas_custom_panels_json"),
    ),
    LauncherProfileContentGroup.HOME to ProfileGroupSpec(
        keys = setOf(
            "home_items_json",
            "autostart_item_key",
            "home_grid_columns",
            "home_grid_rows",
            "home_grid_row_spacing",
            "home_icon_scale",
            "hidden_packages",
            "grid_packages",
            "dock_packages",
            "theme_button_offset_x_dp",
            "theme_button_offset_y_dp",
            "seat_memory_button_offset_x_dp",
            "seat_memory_button_offset_y_dp",
            "passenger_seat_button_offset_x_dp",
            "passenger_seat_button_offset_y_dp",
        ),
        extraPrefs = listOf(SPLIT_PRESETS_PREFS),
    ),
    LauncherProfileContentGroup.SETTINGS to ProfileGroupSpec(
        themePrefsKeys = THEME_PREFS_SETTINGS_KEYS,
        dataStoreKeys = setOf(
            "ui_click_sounds_enabled",
            "auto_backup_enabled",
            "usb_mount_enabled",
            "update_check_enabled",
            "update_channel",
            "head_unit_can_mode",
            "can_auto_bind_enabled",
            "can_auto_bind_locked",
        ),
        includeAllUnclaimedAppConfig = true,
    ),
)

private val EXPLICIT_APP_CONFIG_GROUPS = listOf(
    LauncherProfileContentGroup.WALLPAPERS,
    LauncherProfileContentGroup.THEME,
    LauncherProfileContentGroup.BOTTOM_BAR,
    LauncherProfileContentGroup.TOP_BAR,
    LauncherProfileContentGroup.SHADE,
    LauncherProfileContentGroup.ADAS_PANEL,
    LauncherProfileContentGroup.HOME,
)

private fun isExcludedAppConfigKey(key: String): Boolean =
    key in GLOBAL_EXCLUDED_APP_CONFIG_KEYS || key.endsWith(MIGRATION_FLAG_SUFFIX)

private fun matchesExplicitAppConfigSpec(
    spec: ProfileGroupSpec,
    key: String,
): Boolean = key in spec.keys ||
    (key !in spec.excludeKeys && spec.prefixes.any { key.startsWith(it) })

internal fun resolveAppConfigGroupForKey(key: String): LauncherProfileContentGroup? {
    if (isExcludedAppConfigKey(key)) return null
    for (group in EXPLICIT_APP_CONFIG_GROUPS) {
        if (matchesExplicitAppConfigSpec(PROFILE_GROUP_SPECS.getValue(group), key)) {
            return group
        }
    }
    return LauncherProfileContentGroup.SETTINGS
}

internal fun resolveThemePrefsGroupForKey(key: String): LauncherProfileContentGroup? = when (key) {
    in THEME_PREFS_THEME_KEYS -> LauncherProfileContentGroup.THEME
    in THEME_PREFS_SETTINGS_KEYS -> LauncherProfileContentGroup.SETTINGS
    else -> null
}

internal fun resolveDataStoreGroupForKey(key: String): LauncherProfileContentGroup? = when (key) {
    "current_theme" -> LauncherProfileContentGroup.THEME
    in PROFILE_GROUP_SPECS.getValue(LauncherProfileContentGroup.SETTINGS).dataStoreKeys ->
        LauncherProfileContentGroup.SETTINGS
    else -> null
}

internal fun profileGroupManagesKey(
    group: LauncherProfileContentGroup,
    key: String,
): Boolean = resolveAppConfigGroupForKey(key) == group

internal fun profileGroupHandlesExtraPrefs(
    group: LauncherProfileContentGroup,
    prefName: String,
): Boolean = prefName in PROFILE_GROUP_SPECS.getValue(group).extraPrefs

internal fun profileGroupHandlesThemePrefsKey(
    group: LauncherProfileContentGroup,
    key: String,
): Boolean = key in PROFILE_GROUP_SPECS.getValue(group).themePrefsKeys

internal fun profileGroupHandlesDataStoreKey(
    group: LauncherProfileContentGroup,
    key: String,
): Boolean = key in PROFILE_GROUP_SPECS.getValue(group).dataStoreKeys

internal enum class ProfileSyncMutationOutcome {
    PROPAGATE_FROM_PRIMARY,
    DISABLE_CHILD_SYNC,
    KEEP_CHILD_UNSYNCED,
}

internal fun resolveProfileSyncMutationOutcome(
    activeProfileIndex: Int,
    isChildGroupSynced: Boolean,
): ProfileSyncMutationOutcome = when {
    activeProfileIndex == LAUNCHER_PRIMARY_PROFILE_INDEX ->
        ProfileSyncMutationOutcome.PROPAGATE_FROM_PRIMARY
    isChildGroupSynced ->
        ProfileSyncMutationOutcome.DISABLE_CHILD_SYNC
    else ->
        ProfileSyncMutationOutcome.KEEP_CHILD_UNSYNCED
}

internal fun shouldIgnoreAutoThemeDarkChange(
    key: String,
    autoThemeSystemEnabled: Boolean,
    autoThemeSolarEnabled: Boolean,
): Boolean = (key == "dark_theme" || key == "current_theme") &&
    (autoThemeSystemEnabled || autoThemeSolarEnabled)

/**
 * Stores named parameter groups inside each profile, handles primary-profile
 * synchronization with profiles 2..6, and applies saved settings on profile switch.
 */
internal object LauncherProfileSettingsStore {
    private val _revision = MutableStateFlow(0)
    internal val revisionFlow: StateFlow<Int> = _revision

    private val syncExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "LauncherProfileSync").apply { isDaemon = true }
    }
    private val syncDispatcher = syncExecutor.asCoroutineDispatcher()
    private val syncScope = CoroutineScope(SupervisorJob() + syncDispatcher)
    private val applySuppressionCount = AtomicInteger(0)
    private val pendingDebounceJobs = mutableMapOf<LauncherProfileContentGroup, Job>()

    @Volatile
    private var observersStarted = false

    @Volatile
    private var migrationJob: Job? = null

    @Volatile
    private var dataStoreJob: Job? = null

    private var appConfigListener: SharedPreferences.OnSharedPreferenceChangeListener? = null
    private var themePrefsListener: SharedPreferences.OnSharedPreferenceChangeListener? = null
    private var topShadeListener: SharedPreferences.OnSharedPreferenceChangeListener? = null
    private var splitPresetsListener: SharedPreferences.OnSharedPreferenceChangeListener? = null
    private var lastObservedDataStoreValues: Map<String, Any?>? = null

    private fun appContext(context: Context): Context = context.applicationContext

    private fun appConfigPrefs(context: Context): SharedPreferences =
        appContext(context).getSharedPreferences(APP_CONFIG_PREFS, Context.MODE_PRIVATE)

    private fun themePrefs(context: Context): SharedPreferences =
        appContext(context).getSharedPreferences(THEME_PREFS, Context.MODE_PRIVATE)

    private fun storagePrefs(context: Context): SharedPreferences =
        appContext(context).getSharedPreferences(PROFILE_SETTINGS_PREFS, Context.MODE_PRIVATE)

    private fun snapshotKey(profileIndex: Int, group: LauncherProfileContentGroup): String =
        "profile_${profileIndex}_${group.key}_snapshot"

    private fun syncKey(profileIndex: Int, group: LauncherProfileContentGroup): String =
        "profile_${profileIndex}_${group.key}_sync_with_primary"

    internal fun ensureInitializedAndMigratedAsync(context: Context) {
        val appCtx = appContext(context)
        LauncherProfilesStore.ensureActiveProfileLoaded(appCtx)
        val alreadyMigrated = storagePrefs(appCtx).getBoolean(KEY_PROFILE_SYNC_MIGRATED_V1, false)
        if (!alreadyMigrated) {
            LauncherProfilesStore.setActiveProfileIndex(appCtx, LAUNCHER_PRIMARY_PROFILE_INDEX)
            if (migrationJob == null || migrationJob?.isCancelled == true) {
                migrationJob = syncScope.launch {
                    runMigrationIfNeededInternal(appCtx)
                }
            }
        }
        startSyncObservers(appCtx)
    }

    internal suspend fun ensureInitializedAndMigrated(context: Context) {
        val appCtx = appContext(context)
        LauncherProfilesStore.ensureActiveProfileLoaded(appCtx)
        startSyncObservers(appCtx)
        withContext(syncDispatcher) {
            runMigrationIfNeededInternal(appCtx)
        }
    }

    internal fun startSyncObservers(context: Context) {
        val appCtx = appContext(context)
        if (observersStarted) return
        synchronized(this) {
            if (observersStarted) return
            observersStarted = true

            val appListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
                if (applySuppressionCount.get() > 0 || key == null) return@OnSharedPreferenceChangeListener
                val group = resolveAppConfigGroupForKey(key) ?: return@OnSharedPreferenceChangeListener
                scheduleGroupChangeCheck(appCtx, group, "app_config:$key")
            }
            appConfigListener = appListener
            appConfigPrefs(appCtx).registerOnSharedPreferenceChangeListener(appListener)

            val themeListener = SharedPreferences.OnSharedPreferenceChangeListener { prefs, key ->
                if (applySuppressionCount.get() > 0 || key == null) return@OnSharedPreferenceChangeListener
                if (shouldIgnoreAutoThemeDarkChange(
                        key = key,
                        autoThemeSystemEnabled = prefs.getBoolean("auto_theme_system_enabled", false),
                        autoThemeSolarEnabled = prefs.getBoolean("auto_theme_solar_enabled", false),
                    )
                ) {
                    return@OnSharedPreferenceChangeListener
                }
                val group = resolveThemePrefsGroupForKey(key) ?: return@OnSharedPreferenceChangeListener
                scheduleGroupChangeCheck(appCtx, group, "theme:$key")
            }
            themePrefsListener = themeListener
            themePrefs(appCtx).registerOnSharedPreferenceChangeListener(themeListener)

            val shadeListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
                if (applySuppressionCount.get() > 0 || key == null) return@OnSharedPreferenceChangeListener
                scheduleGroupChangeCheck(appCtx, LauncherProfileContentGroup.SHADE, "top_shade:$key")
            }
            topShadeListener = shadeListener
            appCtx.getSharedPreferences(TOP_SHADE_PREFS, Context.MODE_PRIVATE)
                .registerOnSharedPreferenceChangeListener(shadeListener)

            val splitListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
                if (applySuppressionCount.get() > 0 || key == null) return@OnSharedPreferenceChangeListener
                scheduleGroupChangeCheck(appCtx, LauncherProfileContentGroup.HOME, "split_presets:$key")
            }
            splitPresetsListener = splitListener
            appCtx.getSharedPreferences(SPLIT_PRESETS_PREFS, Context.MODE_PRIVATE)
                .registerOnSharedPreferenceChangeListener(splitListener)

            dataStoreJob = syncScope.launch {
                runCatching {
                    appCtx.settingsDataStore.data.collect { prefs ->
                        onDataStoreUpdated(appCtx, prefs)
                    }
                }.onFailure { err ->
                    Log.w(PROFILE_LOG_TAG, "DataStore observer stopped", err)
                }
            }
        }
    }

    internal fun notifyWallpaperUpdated(context: Context) {
        if (applySuppressionCount.get() > 0) return
        val appCtx = appContext(context)
        scheduleGroupChangeCheck(appCtx, LauncherProfileContentGroup.WALLPAPERS, "wallpaper_file")
    }

    internal suspend fun <T> withSyncSuppressed(block: suspend () -> T): T {
        applySuppressionCount.incrementAndGet()
        return try {
            block()
        } finally {
            applySuppressionCount.decrementAndGet()
        }
    }

    internal fun reloadAfterBackupRestore(context: Context) {
        val appCtx = appContext(context)
        LauncherProfilesStore.ensureActiveProfileLoaded(appCtx)
        val restoredActive = appCtx.getSharedPreferences("tbox_launcher_profiles", Context.MODE_PRIVATE)
            .getInt("active_profile_index", LAUNCHER_PRIMARY_PROFILE_INDEX)
        LauncherProfilesStore.setActiveProfileIndex(appCtx, restoredActive)
        syncScope.launch {
            runCatching {
                lastObservedDataStoreValues = extractManagedDataStoreMap(appCtx.settingsDataStore.data.first())
            }
            withContext(Dispatchers.Main.immediate) {
                LauncherThemeState.refreshThemeFromProfileApply(appCtx)
                LauncherThemeState.refreshWeatherFromProfileApply(appCtx)
            }
            _revision.value = _revision.value + 1
        }
    }

    internal fun isGroupSynced(
        context: Context,
        profileIndex: Int,
        group: LauncherProfileContentGroup,
    ): Boolean {
        if (profileIndex <= LAUNCHER_PRIMARY_PROFILE_INDEX) return false
        return storagePrefs(context).getBoolean(syncKey(profileIndex, group), true)
    }

    internal suspend fun setGroupSynced(
        context: Context,
        profileIndex: Int,
        group: LauncherProfileContentGroup,
        synced: Boolean,
        applyIfActive: Boolean = true,
    ): Boolean = withContext(syncDispatcher) {
        val appCtx = appContext(context)
        runMigrationIfNeededInternal(appCtx)
        if (profileIndex <= LAUNCHER_PRIMARY_PROFILE_INDEX) return@withContext true

        flushPendingChangesInternal(appCtx)
        logProfile("setGroupSynced profile=$profileIndex group=${group.key} synced=$synced")

        val result = runCatching {
            storagePrefs(appCtx).edit()
                .putBoolean(syncKey(profileIndex, group), synced)
                .apply()

            if (synced) {
                if (!hasSnapshot(appCtx, LAUNCHER_PRIMARY_PROFILE_INDEX, group)) {
                    val dataStore = readDataStoreSnapshot(appCtx)
                    saveGroupInternal(appCtx, LAUNCHER_PRIMARY_PROFILE_INDEX, group, dataStore)
                }
                copyGroupSnapshotInternal(
                    context = appCtx,
                    fromProfile = LAUNCHER_PRIMARY_PROFILE_INDEX,
                    toProfile = profileIndex,
                    group = group,
                )
                if (applyIfActive && LauncherProfilesStore.getActiveProfileIndex(appCtx) == profileIndex) {
                    val raw = storagePrefs(appCtx).getString(snapshotKey(profileIndex, group), null)
                    val payload = raw?.let { runCatching { JSONObject(it) }.getOrNull() }
                    if (payload != null) {
                        applySuppressionCount.incrementAndGet()
                        try {
                            applyGroupInternal(appCtx, profileIndex, group, payload)
                            lastObservedDataStoreValues = extractManagedDataStoreMap(readDataStoreSnapshot(appCtx))
                        } finally {
                            applySuppressionCount.decrementAndGet()
                        }
                        notifyAppliedGroups(appCtx, setOf(group))
                    }
                }
            }
            _revision.value = _revision.value + 1
            true
        }
        result.onFailure { err ->
            Log.e(PROFILE_LOG_TAG, "setGroupSynced failed profile=$profileIndex group=${group.key}", err)
        }
        result.getOrDefault(false)
    }

    internal fun hasSnapshot(
        context: Context,
        profileIndex: Int,
        group: LauncherProfileContentGroup,
    ): Boolean = storagePrefs(context).contains(snapshotKey(profileIndex, group))

    internal suspend fun hasUnsavedChanges(
        context: Context,
        profileIndex: Int,
        group: LauncherProfileContentGroup,
    ): Boolean = withContext(syncDispatcher) {
        val appCtx = appContext(context)
        val raw = storagePrefs(appCtx).getString(snapshotKey(profileIndex, group), null)
            ?: return@withContext true
        val payload = runCatching { JSONObject(raw) }.getOrNull() ?: return@withContext true
        val savedSignature = payload.optString("signature").takeIf { it.isNotBlank() }
            ?: return@withContext true
        val dataStore = readDataStoreSnapshot(appCtx)
        savedSignature != computeGroupSignature(appCtx, group, dataStore)
    }

    internal suspend fun flushPendingChanges(context: Context) {
        val appCtx = appContext(context)
        withContext(syncDispatcher) {
            runMigrationIfNeededInternal(appCtx)
            flushPendingChangesInternal(appCtx)
        }
    }

    internal suspend fun saveGroup(
        context: Context,
        profileIndex: Int,
        group: LauncherProfileContentGroup,
    ): Boolean = withContext(syncDispatcher) {
        val appCtx = appContext(context)
        runMigrationIfNeededInternal(appCtx)
        logProfile("saveGroup start profile=$profileIndex group=${group.key}")
        val result = runCatching {
            val dataStore = readDataStoreSnapshot(appCtx)
            saveGroupInternal(appCtx, profileIndex, group, dataStore)
            _revision.value = _revision.value + 1
            true
        }
        result.onFailure { err ->
            logProfile(
                "saveGroup FAILED profile=$profileIndex group=${group.key} " +
                    "error=${err.javaClass.simpleName}: ${err.message}",
            )
            Log.e(PROFILE_LOG_TAG, "saveGroup failed profile=$profileIndex group=${group.key}", err)
        }
        val success = result.getOrDefault(false)
        logProfile("saveGroup finish profile=$profileIndex group=${group.key} success=$success")
        success
    }

    internal suspend fun applySavedGroups(
        context: Context,
        profileIndex: Int,
    ): List<LauncherProfileApplyFailure> = withContext(syncDispatcher) {
        val appCtx = appContext(context)
        runMigrationIfNeededInternal(appCtx)
        flushPendingChangesInternal(appCtx)
        logProfile("applySavedGroups start profile=$profileIndex")
        val result = runCatching { applySavedGroupsInternal(appCtx, profileIndex) }
        result.onFailure { err ->
            logProfile(
                "applySavedGroups FAILED profile=$profileIndex " +
                    "error=${err.javaClass.simpleName}: ${err.message}",
            )
            Log.e(PROFILE_LOG_TAG, "applySavedGroups failed profile=$profileIndex", err)
        }
        val failures = result.getOrElse { err ->
            listOf(
                LauncherProfileApplyFailure(
                    group = null,
                    message = errorMessage(err),
                ),
            )
        }
        logProfile(
            "applySavedGroups finish profile=$profileIndex success=${result.isSuccess} " +
                "failures=${failures.size} " +
                failures.joinToString("; ") { failure ->
                    "${failure.group?.key ?: "common"}=${failure.message}"
                },
        )
        failures
    }

    private suspend fun runMigrationIfNeededInternal(appCtx: Context) {
        val storage = storagePrefs(appCtx)
        if (storage.getBoolean(KEY_PROFILE_SYNC_MIGRATED_V1, false)) {
            return
        }
        logProfile("Starting one-time profile sync migration")
        applySuppressionCount.incrementAndGet()
        try {
            LauncherProfilesStore.setActiveProfileIndex(appCtx, LAUNCHER_PRIMARY_PROFILE_INDEX)
            val dataStore = readDataStoreSnapshot(appCtx)
            lastObservedDataStoreValues = extractManagedDataStoreMap(dataStore)

            val editor = storage.edit()
            for (index in 2..LAUNCHER_PROFILE_COUNT) {
                for (group in LauncherProfileContentGroup.entries) {
                    editor.putBoolean(syncKey(index, group), true)
                }
            }
            editor.apply()

            for (index in 1..LAUNCHER_PROFILE_COUNT) {
                for (group in LauncherProfileContentGroup.entries) {
                    saveGroupInternal(appCtx, index, group, dataStore)
                }
            }

            storage.edit().putBoolean(KEY_PROFILE_SYNC_MIGRATED_V1, true).apply()
            _revision.value = _revision.value + 1
            logProfile("Completed one-time profile sync migration across all $LAUNCHER_PROFILE_COUNT profiles")
        } finally {
            applySuppressionCount.decrementAndGet()
        }
    }

    private fun scheduleGroupChangeCheck(
        appCtx: Context,
        group: LauncherProfileContentGroup,
        reason: String,
    ) {
        syncScope.launch {
            pendingDebounceJobs[group]?.cancel()
            pendingDebounceJobs[group] = syncScope.launch {
                delay(SYNC_DEBOUNCE_MS)
                pendingDebounceJobs.remove(group)
                handleGroupChangedInternal(appCtx, group, reason)
            }
        }
    }

    private suspend fun flushPendingChangesInternal(appCtx: Context) {
        val pendingGroups = pendingDebounceJobs.keys.toList()
        if (pendingGroups.isEmpty()) return
        for (group in pendingGroups) {
            pendingDebounceJobs.remove(group)?.cancel()
            handleGroupChangedInternal(appCtx, group, "flush")
        }
    }

    private fun onDataStoreUpdated(appCtx: Context, prefs: Preferences) {
        val nextMap = extractManagedDataStoreMap(prefs)
        val previousMap = lastObservedDataStoreValues
        lastObservedDataStoreValues = nextMap
        if (previousMap == null || applySuppressionCount.get() > 0) {
            return
        }
        val autoTheme = isAutoThemeActive(themePrefs(appCtx))
        val changedGroups = linkedSetOf<LauncherProfileContentGroup>()
        for (key in DATASTORE_KEY_KINDS.keys) {
            if (previousMap[key] != nextMap[key]) {
                if (key == "current_theme" && autoTheme) continue
                resolveDataStoreGroupForKey(key)?.let { changedGroups.add(it) }
            }
        }
        for (group in changedGroups) {
            scheduleGroupChangeCheck(appCtx, group, "datastore")
        }
    }

    private suspend fun handleGroupChangedInternal(
        appCtx: Context,
        group: LauncherProfileContentGroup,
        reason: String,
    ) {
        if (applySuppressionCount.get() > 0) return
        runMigrationIfNeededInternal(appCtx)

        val activeProfile = LauncherProfilesStore.getActiveProfileIndex(appCtx)
        val dataStore = readDataStoreSnapshot(appCtx)
        val currentSignature = computeGroupSignature(appCtx, group, dataStore)
        val savedRaw = storagePrefs(appCtx).getString(snapshotKey(activeProfile, group), null)
        val savedSignature = savedRaw?.let { raw ->
            runCatching { JSONObject(raw).optString("signature") }.getOrNull()
        }

        if (savedSignature == currentSignature) {
            return
        }

        logProfile("Detected change in active profile=$activeProfile group=${group.key} reason=$reason")
        saveGroupInternal(appCtx, activeProfile, group, dataStore)

        when (resolveProfileSyncMutationOutcome(activeProfile, isGroupSynced(appCtx, activeProfile, group))) {
            ProfileSyncMutationOutcome.PROPAGATE_FROM_PRIMARY -> {
                for (targetIndex in 2..LAUNCHER_PROFILE_COUNT) {
                    if (isGroupSynced(appCtx, targetIndex, group)) {
                        copyGroupSnapshotInternal(
                            context = appCtx,
                            fromProfile = LAUNCHER_PRIMARY_PROFILE_INDEX,
                            toProfile = targetIndex,
                            group = group,
                        )
                    }
                }
            }
            ProfileSyncMutationOutcome.DISABLE_CHILD_SYNC -> {
                storagePrefs(appCtx).edit()
                    .putBoolean(syncKey(activeProfile, group), false)
                    .apply()
                logProfile("Auto-disabled sync for profile=$activeProfile group=${group.key}")
            }
            ProfileSyncMutationOutcome.KEEP_CHILD_UNSYNCED -> Unit
        }
        _revision.value = _revision.value + 1
    }

    private fun copyGroupSnapshotInternal(
        context: Context,
        fromProfile: Int,
        toProfile: Int,
        group: LauncherProfileContentGroup,
    ) {
        val storage = storagePrefs(context)
        val raw = storage.getString(snapshotKey(fromProfile, group), null) ?: return
        val payload = runCatching { JSONObject(raw) }.getOrNull() ?: return

        if (PROFILE_GROUP_SPECS.getValue(group).includeWallpaperFiles) {
            val wallpaperFiles = payload.optJSONObject("wallpaper_files")
            val fromDir = profileWallpaperDir(context, fromProfile)
            val toDir = profileWallpaperDir(context, toProfile)
            copyProfileWallpaperSlot(
                fromDir = fromDir,
                toDir = toDir,
                prefix = "dark",
                fileName = wallpaperFiles?.optString("dark").orEmpty(),
            )
            copyProfileWallpaperSlot(
                fromDir = fromDir,
                toDir = toDir,
                prefix = "light",
                fileName = wallpaperFiles?.optString("light").orEmpty(),
            )
        }

        storage.edit()
            .putString(snapshotKey(toProfile, group), payload.toString())
            .apply()
        logProfile("Copied snapshot group=${group.key} from profile=$fromProfile to profile=$toProfile")
    }

    private fun copyProfileWallpaperSlot(
        fromDir: File,
        toDir: File,
        prefix: String,
        fileName: String,
    ) {
        val previousFiles = runCatching {
            toDir.listFiles()?.filter { it.isFile && it.name.startsWith("$prefix.") }.orEmpty()
        }.getOrDefault(emptyList())

        if (fileName.isBlank()) {
            previousFiles.forEach { runCatching { it.delete() } }
            return
        }
        val source = File(fromDir, fileName)
        if (!source.isFile) {
            previousFiles.forEach { runCatching { it.delete() } }
            return
        }
        runCatching { toDir.mkdirs() }
        val target = File(toDir, fileName)
        val temp = File(toDir, "$prefix.copy.${UUID.randomUUID()}")
        try {
            source.inputStream().use { input ->
                temp.outputStream().use { output -> input.copyTo(output) }
            }
            source.lastModified().takeIf { it > 0L }?.let { lastModified ->
                runCatching { temp.setLastModified(lastModified) }
            }
            previousFiles.forEach { existing ->
                if (existing.absoluteFile != target.absoluteFile) {
                    runCatching { existing.delete() }
                }
            }
            if (target.exists()) {
                runCatching { target.delete() }
            }
            if (!temp.renameTo(target)) {
                temp.copyTo(target, overwrite = true)
                source.lastModified().takeIf { it > 0L }?.let { lastModified ->
                    runCatching { target.setLastModified(lastModified) }
                }
                runCatching { temp.delete() }
            }
        } catch (err: Exception) {
            runCatching { temp.delete() }
            throw err
        }
    }

    private fun errorMessage(err: Throwable): String =
        err.message?.takeIf { it.isNotBlank() } ?: err.javaClass.simpleName

    private suspend fun applySavedGroupsInternal(
        context: Context,
        profileIndex: Int,
    ): List<LauncherProfileApplyFailure> {
        val appCtx = appContext(context)
        val storage = storagePrefs(appCtx)
        val failures = mutableListOf<LauncherProfileApplyFailure>()

        // Before applying profiles 2..6, refresh any synced groups from profile 1
        // so the latest primary changes are guaranteed to be present.
        if (profileIndex > LAUNCHER_PRIMARY_PROFILE_INDEX) {
            for (group in LauncherProfileContentGroup.entries) {
                if (isGroupSynced(appCtx, profileIndex, group) &&
                    hasSnapshot(appCtx, LAUNCHER_PRIMARY_PROFILE_INDEX, group)
                ) {
                    runCatching {
                        copyGroupSnapshotInternal(
                            context = appCtx,
                            fromProfile = LAUNCHER_PRIMARY_PROFILE_INDEX,
                            toProfile = profileIndex,
                            group = group,
                        )
                    }.onFailure { err ->
                        Log.w(PROFILE_LOG_TAG, "Failed refreshing synced group=${group.key} for profile=$profileIndex", err)
                    }
                }
            }
        }

        val appliedGroups = mutableSetOf<LauncherProfileContentGroup>()
        val availableGroups = LauncherProfileContentGroup.entries.mapNotNull { group ->
            storage.getString(snapshotKey(profileIndex, group), null)?.let { group.key }
        }
        logProfile(
            "applySavedGroups profile=$profileIndex availableGroups=" +
                availableGroups.joinToString(",").ifBlank { "none" },
        )
        if (availableGroups.isEmpty()) {
            logProfile("applySavedGroups profile=$profileIndex no snapshots found, nothing to apply")
            return failures
        }

        applySuppressionCount.incrementAndGet()
        try {
            for (group in LauncherProfileContentGroup.entries) {
                val raw = storage.getString(snapshotKey(profileIndex, group), null) ?: continue
                val payload = runCatching { JSONObject(raw) }.getOrNull()
                if (payload == null) {
                    val message = "Повреждённый снимок настроек"
                    logProfile("applySavedGroups profile=$profileIndex group=${group.key} invalid JSON, skipped")
                    failures += LauncherProfileApplyFailure(group = group, message = message)
                    continue
                }
                logProfile("applyGroup start profile=$profileIndex group=${group.key}")
                val groupResult = runCatching {
                    applyGroupInternal(appCtx, profileIndex, group, payload)
                }
                if (groupResult.isSuccess) {
                    logProfile("applyGroup finish profile=$profileIndex group=${group.key}")
                    appliedGroups += group
                } else {
                    val err = groupResult.exceptionOrNull()
                    logProfile(
                        "applyGroup FAILED profile=$profileIndex group=${group.key} " +
                            "error=${err?.javaClass?.simpleName}: ${err?.message}",
                    )
                    Log.e(PROFILE_LOG_TAG, "applyGroup failed profile=$profileIndex group=${group.key}", err)
                    failures += LauncherProfileApplyFailure(
                        group = group,
                        message = err?.let(::errorMessage) ?: "Неизвестная ошибка",
                    )
                }
            }
            lastObservedDataStoreValues = extractManagedDataStoreMap(readDataStoreSnapshot(appCtx))
        } finally {
            applySuppressionCount.decrementAndGet()
        }

        if (appliedGroups.isEmpty()) return failures
        notifyAppliedGroups(appCtx, appliedGroups)
        return failures
    }

    private suspend fun notifyAppliedGroups(
        appCtx: Context,
        appliedGroups: Set<LauncherProfileContentGroup>,
    ) {
        if (LauncherProfileContentGroup.SHADE in appliedGroups) {
            LauncherTopShadeConfigStore.notifyProfileApplied()
        }
        if (LauncherProfileContentGroup.HOME in appliedGroups) {
            LauncherHomeStore.notifyChanged()
            LauncherSplitPresetStore.notifyChanged()
        }
        if (LauncherProfileContentGroup.WALLPAPERS in appliedGroups) {
            LauncherHomeSnapshotHolder.onWallpaperChanged(isDarkWallpaper = null)
        }
        if (LauncherProfileContentGroup.ADAS_PANEL in appliedGroups) {
            DclUiStateNotifier.notifyUiStateChanged(appCtx, immediate = true)
        }
        if (LauncherProfileContentGroup.THEME in appliedGroups) {
            withContext(Dispatchers.Main.immediate) {
                LauncherThemeState.refreshThemeFromProfileApply(appCtx)
            }
        }
        if (LauncherProfileContentGroup.SETTINGS in appliedGroups) {
            withContext(Dispatchers.Main.immediate) {
                LauncherThemeState.refreshWeatherFromProfileApply(appCtx)
            }
            UniversalCanRepository.syncModeFromAppConfig(appCtx)
            LauncherCpuAffinity.syncExperimentalFlagsFromStore(appCtx)
            CanDataRepository.setGearboxType(LauncherAppConfigStore.gearboxType(appCtx))
        }
        LauncherAppConfigStore.notifyAllRevisionsChanged()
        logProfile(
            "Applied group notifications sent: ${appliedGroups.joinToString(",") { it.key }}",
        )
    }

    private fun saveGroupInternal(
        context: Context,
        profileIndex: Int,
        group: LauncherProfileContentGroup,
        dataStore: Preferences?,
    ) {
        val appCtx = appContext(context)
        val spec = PROFILE_GROUP_SPECS.getValue(group)
        val appPrefs = appConfigPrefs(appCtx)
        val payload = JSONObject()
        payload.put("signature", computeGroupSignature(appCtx, group, dataStore))

        val values = JSONObject()
        val allValues = appPrefs.all
        for (key in managedAppConfigKeys(appPrefs, group)) {
            val value = allValues[key] ?: continue
            encodePrefValue(value)?.let { values.put(key, it) }
        }
        payload.put("values", values)

        if (spec.includeWallpaperFiles) {
            val wallpaperFiles = JSONObject()
            wallpaperFiles.put(
                "dark",
                saveProfileWallpaperFile(
                    context = appCtx,
                    profileIndex = profileIndex,
                    isDark = true,
                    sourcePath = appPrefs.getString("wallpaper_dark_uri", "").orEmpty(),
                ).orEmpty(),
            )
            wallpaperFiles.put(
                "light",
                saveProfileWallpaperFile(
                    context = appCtx,
                    profileIndex = profileIndex,
                    isDark = false,
                    sourcePath = appPrefs.getString("wallpaper_light_uri", "").orEmpty(),
                ).orEmpty(),
            )
            payload.put("wallpaper_files", wallpaperFiles)
        }

        if (spec.extraPrefs.isNotEmpty()) {
            val extraPrefsJson = JSONObject()
            for (prefName in spec.extraPrefs) {
                val targetPrefs = appCtx.getSharedPreferences(prefName, Context.MODE_PRIVATE)
                extraPrefsJson.put(prefName, serializeAllValues(targetPrefs))
            }
            payload.put("extra_prefs", extraPrefsJson)
        }

        if (spec.themePrefsKeys.isNotEmpty()) {
            val tPrefs = themePrefs(appCtx)
            val themeJson = JSONObject()
            for (key in spec.themePrefsKeys) {
                val value = tPrefs.all[key] ?: continue
                encodePrefValue(value)?.let { themeJson.put(key, it) }
            }
            payload.put("theme_prefs", themeJson)
        }

        if (spec.dataStoreKeys.isNotEmpty() && dataStore != null) {
            val dsJson = JSONObject()
            val dsMap = extractManagedDataStoreMap(dataStore)
            for (key in spec.dataStoreKeys) {
                val value = dsMap[key] ?: continue
                encodePrefValue(value)?.let { dsJson.put(key, it) }
            }
            payload.put("datastore", dsJson)
        }

        payload.put("saved_at", System.currentTimeMillis())
        storagePrefs(appCtx).edit()
            .putString(snapshotKey(profileIndex, group), payload.toString())
            .apply()
        val wallpaperFiles = payload.optJSONObject("wallpaper_files")
        logProfile(
            "saved profile=$profileIndex group=${group.key} " +
                "values=${values.length()} " +
                "extraPrefs=${spec.extraPrefs.joinToString(",").ifBlank { "none" }} " +
                "wallpaperDark=${wallpaperFiles?.optString("dark").orEmpty().ifBlank { "none" }} " +
                "wallpaperLight=${wallpaperFiles?.optString("light").orEmpty().ifBlank { "none" }} " +
                "signature=${payload.optString("signature").take(12)}",
        )
    }

    private suspend fun applyGroupInternal(
        context: Context,
        profileIndex: Int,
        group: LauncherProfileContentGroup,
        payload: JSONObject,
    ) {
        val spec = PROFILE_GROUP_SPECS.getValue(group)
        val prefs = appConfigPrefs(context)
        val values = payload.optJSONObject("values")
            ?: throw IllegalStateException("В снимке отсутствует блок values")
        val valueKeys = values.keys().asSequence().toList().sorted()
        val previousTsr = prefs.getBoolean("tsr_system_enabled", true)

        val editor = prefs.edit()
        for (key in prefs.all.keys) {
            if (resolveAppConfigGroupForKey(key) == group) {
                editor.remove(key)
            }
        }
        for (key in values.keys()) {
            if (isExcludedAppConfigKey(key)) continue
            val savedValue = values.optJSONObject(key)
                ?: throw IllegalStateException("Некорректное значение $key")
            val value = decodePrefValue(savedValue)
                ?: throw IllegalStateException("Некорректное значение $key")
            editor.putPrefValue(key, value)
        }
        editor.apply()
        logProfile(
            "applyGroup profile=$profileIndex group=${group.key} " +
                "setKeys=${valueKeys.size} [${valueKeys.joinToString(",")}] " +
                "extraPrefs=${spec.extraPrefs.joinToString(",").ifBlank { "none" }} " +
                "wallpaperDark=${payload.optJSONObject("wallpaper_files")?.optString("dark").orEmpty().ifBlank { "none" }} " +
                "wallpaperLight=${payload.optJSONObject("wallpaper_files")?.optString("light").orEmpty().ifBlank { "none" }}",
        )

        if (group == LauncherProfileContentGroup.ADAS_PANEL) {
            val newTsr = prefs.getBoolean("tsr_system_enabled", true)
            if (newTsr != previousTsr) {
                LauncherAppConfigStore.setTsrSystemEnabled(context, newTsr)
            }
        }

        val extraPrefsJson = payload.optJSONObject("extra_prefs")
        if (spec.extraPrefs.isNotEmpty()) {
            if (extraPrefsJson == null) {
                throw IllegalStateException("В снимке отсутствует блок extra_prefs")
            }
            for (prefName in spec.extraPrefs) {
                val savedPrefs = extraPrefsJson.optJSONObject(prefName)
                    ?: throw IllegalStateException("В снимке отсутствует $prefName")
                val targetPrefs = context.getSharedPreferences(prefName, Context.MODE_PRIVATE)
                val extraEditor = targetPrefs.edit().clear()
                for (key in savedPrefs.keys()) {
                    val savedValue = savedPrefs.optJSONObject(key)
                        ?: throw IllegalStateException("Некорректное значение $prefName:$key")
                    val value = decodePrefValue(savedValue)
                        ?: throw IllegalStateException("Некорректное значение $prefName:$key")
                    extraEditor.putPrefValue(key, value)
                }
                extraEditor.apply()
            }
        }

        if (spec.themePrefsKeys.isNotEmpty()) {
            val savedThemePrefs = payload.optJSONObject("theme_prefs")
            if (savedThemePrefs != null) {
                val tEditor = themePrefs(context).edit()
                for (key in spec.themePrefsKeys) {
                    tEditor.remove(key)
                }
                for (key in savedThemePrefs.keys()) {
                    if (key !in spec.themePrefsKeys) continue
                    val savedValue = savedThemePrefs.optJSONObject(key) ?: continue
                    val value = decodePrefValue(savedValue) ?: continue
                    tEditor.putPrefValue(key, value)
                }
                tEditor.apply()
            }
        }

        if (spec.dataStoreKeys.isNotEmpty()) {
            val savedDs = payload.optJSONObject("datastore")
            if (savedDs != null) {
                runCatching {
                    context.settingsDataStore.edit { mutablePrefs ->
                        for (keyName in spec.dataStoreKeys) {
                            val rawValue = if (savedDs.has(keyName)) {
                                decodePrefValue(savedDs.optJSONObject(keyName))
                            } else {
                                null
                            }
                            putOrRemoveDataStoreValue(mutablePrefs, keyName, rawValue)
                        }
                    }
                }.onFailure { err ->
                    Log.w(PROFILE_LOG_TAG, "Failed writing DataStore for group=${group.key}", err)
                }
            }
        }

        if (spec.includeWallpaperFiles) {
            val wallpaperFiles = payload.optJSONObject("wallpaper_files")
                ?: throw IllegalStateException("В снимке отсутствует блок wallpaper_files")
            restoreProfileWallpaper(
                context = context,
                profileIndex = profileIndex,
                isDark = true,
                profileFileName = wallpaperFiles.optString("dark"),
                savedUri = decodePrefValue(values.optJSONObject("wallpaper_dark_uri")) as? String ?: "",
            )
            restoreProfileWallpaper(
                context = context,
                profileIndex = profileIndex,
                isDark = false,
                profileFileName = wallpaperFiles.optString("light"),
                savedUri = decodePrefValue(values.optJSONObject("wallpaper_light_uri")) as? String ?: "",
            )
        }
    }

    private fun managedAppConfigKeys(
        prefs: SharedPreferences,
        group: LauncherProfileContentGroup,
    ): List<String> = prefs.all.keys.filter { key ->
        resolveAppConfigGroupForKey(key) == group
    }

    internal fun computeGroupSignature(
        context: Context,
        group: LauncherProfileContentGroup,
        dataStore: Preferences? = null,
    ): String {
        val spec = PROFILE_GROUP_SPECS.getValue(group)
        val body = StringBuilder()
        fun append(value: String) {
            body.append(value.length).append(':').append(value).append('|')
        }

        append("group:${group.key}")
        val appPrefs = appConfigPrefs(context)
        val allValues = appPrefs.all
        for (key in managedAppConfigKeys(appPrefs, group).sorted()) {
            append("key:$key")
            append(canonicalPrefValue(allValues[key]))
        }
        for (prefName in spec.extraPrefs.sorted()) {
            append("extra:$prefName")
            val extraPrefs = context.getSharedPreferences(prefName, Context.MODE_PRIVATE)
            val extraValues = extraPrefs.all
            for (key in extraValues.keys.sorted()) {
                append("key:$key")
                append(canonicalPrefValue(extraValues[key]))
            }
        }

        val tPrefs = themePrefs(context)
        val autoThemeActive = isAutoThemeActive(tPrefs)
        if (spec.themePrefsKeys.isNotEmpty()) {
            append("theme_prefs")
            val themeValues = tPrefs.all
            for (key in spec.themePrefsKeys.sorted()) {
                if (group == LauncherProfileContentGroup.THEME && key == "dark_theme" && autoThemeActive) {
                    continue
                }
                append("tkey:$key")
                append(canonicalPrefValue(themeValues[key]))
            }
        }

        if (spec.dataStoreKeys.isNotEmpty()) {
            val resolvedDs = dataStore ?: runCatching {
                runBlocking { context.applicationContext.settingsDataStore.data.first() }
            }.getOrNull()
            if (resolvedDs != null) {
                val dsMap = extractManagedDataStoreMap(resolvedDs)
                append("datastore")
                for (key in spec.dataStoreKeys.sorted()) {
                    if (group == LauncherProfileContentGroup.THEME && key == "current_theme" && autoThemeActive) {
                        continue
                    }
                    append("ds:$key")
                    append(canonicalPrefValue(dsMap[key]))
                }
            }
        }

        if (spec.includeWallpaperFiles) {
            append(
                "wallpaper-file:" +
                    appPrefs.getString("wallpaper_dark_uri", "").orEmpty() +
                    ":" +
                    wallpaperFileSignature(appPrefs.getString("wallpaper_dark_uri", "").orEmpty()),
            )
            append(
                "wallpaper-file:" +
                    appPrefs.getString("wallpaper_light_uri", "").orEmpty() +
                    ":" +
                    wallpaperFileSignature(appPrefs.getString("wallpaper_light_uri", "").orEmpty()),
            )
        }

        val digest = MessageDigest.getInstance("SHA-256")
            .digest(body.toString().toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun isAutoThemeActive(themePrefs: SharedPreferences): Boolean =
        themePrefs.getBoolean("auto_theme_system_enabled", false) ||
            themePrefs.getBoolean("auto_theme_solar_enabled", false)

    private suspend fun readDataStoreSnapshot(appCtx: Context): Preferences? =
        runCatching { appCtx.settingsDataStore.data.first() }.getOrNull()

    private fun extractManagedDataStoreMap(prefs: Preferences?): Map<String, Any?> {
        if (prefs == null) return emptyMap()
        val map = mutableMapOf<String, Any?>()
        for ((prefKey, value) in prefs.asMap()) {
            if (prefKey.name in DATASTORE_KEY_KINDS) {
                map[prefKey.name] = value
            }
        }
        return map
    }

    private fun putOrRemoveDataStoreValue(
        mutablePrefs: MutablePreferences,
        keyName: String,
        value: Any?,
    ) {
        val kind = DATASTORE_KEY_KINDS[keyName] ?: return
        when (kind) {
            DataStoreKeyKind.BOOLEAN -> {
                val dsKey = booleanPreferencesKey(keyName)
                if (value is Boolean) mutablePrefs[dsKey] = value else mutablePrefs.remove(dsKey)
            }
            DataStoreKeyKind.INT -> {
                val dsKey = intPreferencesKey(keyName)
                if (value is Number) mutablePrefs[dsKey] = value.toInt() else mutablePrefs.remove(dsKey)
            }
            DataStoreKeyKind.STRING -> {
                val dsKey = stringPreferencesKey(keyName)
                if (value is String) mutablePrefs[dsKey] = value else mutablePrefs.remove(dsKey)
            }
        }
    }

    private fun canonicalPrefValue(value: Any?): String = when (value) {
        null -> "<absent>"
        is Boolean -> "b:$value"
        is Int -> "i:$value"
        is Long -> "l:$value"
        is Float -> "f:${java.lang.Float.floatToIntBits(value)}"
        is String -> "s:$value"
        is Set<*> -> "ss:" + value.map { it?.toString().orEmpty() }.sorted().joinToString("\u001f")
        else -> "o:$value"
    }

    private fun wallpaperFileSignature(path: String): String {
        if (path.isBlank()) return "none"
        val file = File(path)
        if (!file.isFile) return "missing:$path"
        return "${file.absolutePath}:${file.length()}:${file.lastModified()}"
    }

    private fun serializeAllValues(prefs: SharedPreferences): JSONObject {
        val result = JSONObject()
        for ((key, value) in prefs.all) {
            encodePrefValue(value)?.let { result.put(key, it) }
        }
        return result
    }

    private fun encodePrefValue(value: Any?): JSONObject? = when (value) {
        is Boolean -> JSONObject().put("t", "b").put("v", value)
        is Int -> JSONObject().put("t", "i").put("v", value)
        is Long -> JSONObject().put("t", "l").put("v", value)
        is Float -> JSONObject().put("t", "f").put("v", value.toDouble())
        is String -> JSONObject().put("t", "s").put("v", value)
        is Set<*> -> JSONObject().put("t", "ss").put(
            "v",
            JSONArray().apply {
                value.forEach { put(it?.toString().orEmpty()) }
            },
        )
        else -> null
    }

    private fun decodePrefValue(value: JSONObject?): Any? {
        if (value == null) return null
        return when (value.optString("t")) {
            "b" -> value.optBoolean("v")
            "i" -> value.optInt("v")
            "l" -> value.optLong("v")
            "f" -> value.optDouble("v").toFloat()
            "s" -> value.optString("v")
            "ss" -> {
                val array = value.optJSONArray("v")
                buildSet {
                    if (array != null) {
                        for (i in 0 until array.length()) {
                            add(array.optString(i))
                        }
                    }
                }
            }
            else -> null
        }
    }

    private fun SharedPreferences.Editor.putPrefValue(key: String, value: Any): SharedPreferences.Editor {
        return when (value) {
            is Boolean -> putBoolean(key, value)
            is Int -> putInt(key, value)
            is Long -> putLong(key, value)
            is Float -> putFloat(key, value)
            is String -> putString(key, value)
            is Set<*> -> putStringSet(key, value.filterIsInstance<String>().toSet())
            else -> this
        }
    }

    private fun profileWallpaperDir(context: Context, profileIndex: Int): File =
        File(context.filesDir, "$PROFILE_WALLPAPER_DIR/profile_$profileIndex")

    private fun saveProfileWallpaperFile(
        context: Context,
        profileIndex: Int,
        isDark: Boolean,
        sourcePath: String,
    ): String? {
        val dir = profileWallpaperDir(context, profileIndex)
        val prefix = if (isDark) "dark" else "light"
        val previousFiles = runCatching {
            dir.listFiles()?.filter { it.isFile && it.name.startsWith("$prefix.") }.orEmpty()
        }.getOrDefault(emptyList())

        if (sourcePath.isBlank()) {
            previousFiles.forEach { runCatching { it.delete() } }
            return null
        }
        val source = File(sourcePath)
        if (!source.isFile) {
            previousFiles.forEach { runCatching { it.delete() } }
            return null
        }

        runCatching { dir.mkdirs() }
        val extension = source.extension.ifBlank { "bin" }
        val target = File(dir, "$prefix.$extension")
        val temp = File(dir, "$prefix.tmp.${UUID.randomUUID()}")
        try {
            source.inputStream().use { input ->
                temp.outputStream().use { output -> input.copyTo(output) }
            }
            source.lastModified().takeIf { it > 0L }?.let { lastModified ->
                runCatching { temp.setLastModified(lastModified) }
            }
            previousFiles.forEach { existing ->
                if (existing.absoluteFile != target.absoluteFile) {
                    runCatching { existing.delete() }
                }
            }
            if (target.exists()) {
                runCatching { target.delete() }
            }
            if (!temp.renameTo(target)) {
                temp.copyTo(target, overwrite = true)
                source.lastModified().takeIf { it > 0L }?.let { lastModified ->
                    runCatching { target.setLastModified(lastModified) }
                }
                runCatching { temp.delete() }
            }
            return target.name
        } catch (err: Exception) {
            runCatching { temp.delete() }
            throw err
        }
    }

    private fun restoreProfileWallpaper(
        context: Context,
        profileIndex: Int,
        isDark: Boolean,
        profileFileName: String,
        savedUri: String,
    ) {
        val mainDir = File(context.filesDir, WALLPAPER_DIR).apply { mkdirs() }
        val prefix = if (isDark) "wallpaper_dark" else "wallpaper_light"
        val currentUri = if (isDark) {
            LauncherAppConfigStore.wallpaperDarkUri(context)
        } else {
            LauncherAppConfigStore.wallpaperLightUri(context)
        }
        val profileFile = profileFileName
            .takeIf { it.isNotBlank() }
            ?.let { File(profileWallpaperDir(context, profileIndex), it) }
            ?.takeIf { it.isFile }
        if (profileFileName.isNotBlank() && profileFile == null) {
            throw IllegalStateException("Файл обоев не найден: $profileFileName")
        }

        val targetFile: File? = if (profileFile != null) {
            val extension = profileFile.extension.ifBlank { "bin" }
            val target = File(mainDir, "$prefix.$extension")
            val temp = File(mainDir, "restore_${prefix}_${UUID.randomUUID()}.tmp")
            profileFile.inputStream().use { input ->
                temp.outputStream().use { output -> input.copyTo(output) }
            }
            profileFile.lastModified().takeIf { it > 0L }?.let { lastModified ->
                runCatching { temp.setLastModified(lastModified) }
            }
            mainDir.listFiles()?.forEach { existing ->
                if (existing.isFile &&
                    existing.name.startsWith("$prefix.") &&
                    existing.absoluteFile != target.absoluteFile &&
                    existing.absoluteFile != temp.absoluteFile
                ) {
                    LiveWallpaperPosterCache.invalidatePath(existing.absolutePath)
                    runCatching { existing.delete() }
                }
            }
            if (target.exists()) {
                LiveWallpaperPosterCache.invalidatePath(target.absolutePath)
                runCatching { target.delete() }
            }
            if (!temp.renameTo(target)) {
                temp.copyTo(target, overwrite = true)
                profileFile.lastModified().takeIf { it > 0L }?.let { lastModified ->
                    runCatching { target.setLastModified(lastModified) }
                }
                runCatching { temp.delete() }
            }
            target
        } else {
            val fallback = savedUri
                .takeIf { it.isNotBlank() }
                ?.let { File(it) }
                ?.takeIf { it.isFile }
            if (fallback != null) {
                fallback
            } else {
                mainDir.listFiles()?.forEach { existing ->
                    if (existing.isFile && existing.name.startsWith("$prefix.")) {
                        LiveWallpaperPosterCache.invalidatePath(existing.absolutePath)
                        runCatching { existing.delete() }
                    }
                }
                null
            }
        }

        val newUri = targetFile?.absolutePath.orEmpty()
        if (currentUri.isNotBlank() && currentUri != newUri) {
            LiveWallpaperPosterCache.invalidatePath(currentUri)
        }
        LiveWallpaperPosterCache.invalidatePath(newUri)
        if (isDark) {
            LauncherAppConfigStore.setWallpaperDarkUri(context, newUri)
        } else {
            LauncherAppConfigStore.setWallpaperLightUri(context, newUri)
        }
    }
}
