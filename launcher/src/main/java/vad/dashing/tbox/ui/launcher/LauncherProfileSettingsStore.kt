package vad.dashing.tbox.ui.launcher

import android.content.Context
import android.content.SharedPreferences
import android.os.Looper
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
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.async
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
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.flow.asStateFlow

internal enum class LauncherProfileContentGroup(val key: String) {
    WALLPAPERS("wallpapers"),
    THEME("theme"),
    BOTTOM_BAR("bottom_bar"),
    TOP_BAR("top_bar"),
    SHADE("shade"),
    ADAS_PANEL("adas_panel"),
    HOME("home"),
    VEHICLE_PARAMS("vehicle_params"),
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
private const val KEY_PROFILE_SYNC_VEHICLE_PARAMS_MIGRATED_V1 = "profile_sync_vehicle_params_migrated_v1"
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
    "home_current_page",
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
            "floating_ui_corner_radius",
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
            "assist_presets_active_tab",
            "show_player_name_in_widget",
            "enable_media_text_animation",
            "disable_media_card_cover_color",
            "default_media_package",
            "selected_media_packages",
            "exp_player_launch_mode",
            "backflip_animation_enabled",
            "trunk_long_press_enabled",
            "trunk_require_park",
            "tsr_system_enabled",
            "classic_speed_limit_visible",
            "speed_limit_warning_sound_enabled",
            "speed_limit_warning_sound_offset",
            "speed_limit_warning_sound_channel",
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
        excludeKeys = setOf(
            "nav_buttons_visible",
            "adas_custom_panels_json",
            "tire_low_temp_alert_enabled",
        ),
    ),
    LauncherProfileContentGroup.HOME to ProfileGroupSpec(
        keys = setOf(
            "home_auto_page_switch_enabled",
            "home_auto_page_park_start",
            "home_auto_page_drive",
            "home_auto_page_park_return",
            "home_wheel_page_switch_enabled",
            "home_wheel_page_switch_pages",
            "home_items_json",
            "home_items_json_page_1",
            "home_items_json_page_2",
            "autostart_item_key",
            "home_grid_columns",
            "home_grid_columns_page_1",
            "home_grid_columns_page_2",
            "home_grid_rows",
            "home_grid_rows_page_1",
            "home_grid_rows_page_2",
            "home_grid_row_spacing",
            "home_grid_cell_spacing",
            "home_grid_cell_spacing_page_1",
            "home_grid_cell_spacing_page_2",
            "home_icon_scale",
            "home_icon_scale_page_1",
            "home_icon_scale_page_2",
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
    LauncherProfileContentGroup.VEHICLE_PARAMS to ProfileGroupSpec(
        keys = setOf(
            "launcher_gearbox_type",
            "gearbox_type_is_6dct",
            "cruise_control_type",
            "head_unit_android_version",
            "ccs_pulse_off_ms",
            "fuel_price_rub",
            "fuel_tank_capacity_liters",
            "ignore_idle_fuel",
            "tire_low_temp_alert_enabled",
            "ambient_drive_mode_link",
        ),
        prefixes = listOf(CAR_PROFILE_PREF_PREFIX),
        dataStoreKeys = setOf(
            "head_unit_can_mode",
        ),
    ),
    LauncherProfileContentGroup.SETTINGS to ProfileGroupSpec(
        themePrefsKeys = THEME_PREFS_SETTINGS_KEYS,
        dataStoreKeys = setOf(
            "ui_click_sounds_enabled",
            "auto_backup_enabled",
            "usb_mount_enabled",
            "update_check_enabled",
            "update_channel",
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
    LauncherProfileContentGroup.VEHICLE_PARAMS,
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
    in PROFILE_GROUP_SPECS.getValue(LauncherProfileContentGroup.VEHICLE_PARAMS).dataStoreKeys ->
        LauncherProfileContentGroup.VEHICLE_PARAMS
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
    internal fun isSyncSuppressed(): Boolean = applySuppressionCount.get() > 0
    private val activeOperationsCount = AtomicInteger(0)
    private val pendingDebounceTokens = ConcurrentHashMap<LauncherProfileContentGroup, Long>()
    private val debounceTokenSeq = AtomicLong(0L)
    private val _isBusyFlow = MutableStateFlow(false)
    internal val isBusyFlow: StateFlow<Boolean> = _isBusyFlow.asStateFlow()
    internal val isBusy: Boolean
        get() = activeOperationsCount.get() > 0 || pendingDebounceTokens.isNotEmpty()

    private fun refreshBusyState() {
        _isBusyFlow.value = isBusy
    }

    private inline fun <T> withActiveOperation(block: () -> T): T {
        activeOperationsCount.incrementAndGet()
        refreshBusyState()
        return try {
            block()
        } finally {
            activeOperationsCount.decrementAndGet()
            refreshBusyState()
        }
    }

    private val pendingDebounceJobs = mutableMapOf<LauncherProfileContentGroup, Job>()

    @Volatile
    private var observersStarted = false

    @Volatile
    private var migrationJob: Job? = null

    @Volatile
    private var dataStoreJob: Job? = null

    private class RegisteredPrefsObserver(
        val name: String,
        val prefs: SharedPreferences,
        val listener: SharedPreferences.OnSharedPreferenceChangeListener,
    )

    // Strong references to registered SharedPreferences listeners.
    // SharedPreferencesImpl keeps listeners in a WeakHashMap, so this list MUST
    // remain reachable and read at runtime (and kept by R8) to prevent GC from
    // silently unregistering the observers in release builds.
    private val registeredPrefsObservers = CopyOnWriteArrayList<RegisteredPrefsObserver>()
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
        val storage = storagePrefs(appCtx)
        val alreadyMigratedV1 = storage.getBoolean(KEY_PROFILE_SYNC_MIGRATED_V1, false)
        val alreadyMigratedVehicleParams = storage.getBoolean(
            KEY_PROFILE_SYNC_VEHICLE_PARAMS_MIGRATED_V1,
            false,
        )
        if (!alreadyMigratedV1) {
            LauncherProfilesStore.setActiveProfileIndex(appCtx, LAUNCHER_PRIMARY_PROFILE_INDEX)
        }
        if (!alreadyMigratedV1 || !alreadyMigratedVehicleParams) {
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
        if (observersStarted && registeredPrefsObservers.isNotEmpty() && dataStoreJob?.isActive == true) {
            return
        }
        synchronized(this) {
            if (registeredPrefsObservers.isEmpty()) {
                val appListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
                    if (applySuppressionCount.get() > 0 || key == null) return@OnSharedPreferenceChangeListener
                    val group = resolveAppConfigGroupForKey(key) ?: return@OnSharedPreferenceChangeListener
                    scheduleGroupChangeCheck(appCtx, group, "app_config:$key")
                }
                registeredPrefsObservers.add(
                    RegisteredPrefsObserver(APP_CONFIG_PREFS, appConfigPrefs(appCtx), appListener),
                )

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
                registeredPrefsObservers.add(
                    RegisteredPrefsObserver(THEME_PREFS, themePrefs(appCtx), themeListener),
                )

                val shadeListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
                    if (applySuppressionCount.get() > 0 || key == null) return@OnSharedPreferenceChangeListener
                    scheduleGroupChangeCheck(appCtx, LauncherProfileContentGroup.SHADE, "top_shade:$key")
                }
                registeredPrefsObservers.add(
                    RegisteredPrefsObserver(
                        TOP_SHADE_PREFS,
                        appCtx.getSharedPreferences(TOP_SHADE_PREFS, Context.MODE_PRIVATE),
                        shadeListener,
                    ),
                )

                val splitListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
                    if (applySuppressionCount.get() > 0 || key == null) return@OnSharedPreferenceChangeListener
                    scheduleGroupChangeCheck(appCtx, LauncherProfileContentGroup.HOME, "split_presets:$key")
                }
                registeredPrefsObservers.add(
                    RegisteredPrefsObserver(
                        SPLIT_PRESETS_PREFS,
                        appCtx.getSharedPreferences(SPLIT_PRESETS_PREFS, Context.MODE_PRIVATE),
                        splitListener,
                    ),
                )
            }

            reattachPrefsObservers()

            if (dataStoreJob?.isActive != true) {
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

            if (!observersStarted) {
                observersStarted = true
                logProfile(
                    "Sync observers active (${registeredPrefsObservers.size}): " +
                        registeredPrefsObservers.joinToString(",") { it.name },
                )
            }
        }
    }

    private fun reattachPrefsObservers() {
        for (observer in registeredPrefsObservers) {
            observer.prefs.registerOnSharedPreferenceChangeListener(observer.listener)
        }
    }

    private suspend fun drainMainThreadPrefCallbacks() {
        if (Looper.getMainLooper() == null) return
        runCatching {
            withContext(Dispatchers.Main) {
                // Posting to the tail of the main looper ensures any
                // OnSharedPreferenceChangeListener callbacks enqueued from
                // background SharedPreferences edits have already executed
                // while applySuppressionCount > 0.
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
            try {
                withContext(NonCancellable) {
                    drainMainThreadPrefCallbacks()
                }
            } finally {
                applySuppressionCount.decrementAndGet()
            }
        }
    }

    internal suspend fun reloadAfterBackupRestore(
        context: Context,
        hasProfileSettingsInBackup: Boolean = true,
    ) = withActiveOperation {
        withContext(syncDispatcher) {
            val appCtx = appContext(context)
            startSyncObservers(appCtx)
            pendingDebounceJobs.values.forEach { it.cancel() }
            pendingDebounceJobs.clear()
            pendingDebounceTokens.clear()
            refreshBusyState()

            if (!hasProfileSettingsInBackup) {
                logProfile("Backup did not contain profile snapshots; re-seeding profiles from restored settings")
                storagePrefs(appCtx).edit().clear().commit()
                runMigrationIfNeededInternal(appCtx)
            } else {
                LauncherProfilesStore.ensureActiveProfileLoaded(appCtx)
                val restoredActive = appCtx.getSharedPreferences("tbox_launcher_profiles", Context.MODE_PRIVATE)
                    .getInt("active_profile_index", LAUNCHER_PRIMARY_PROFILE_INDEX)
                LauncherProfilesStore.setActiveProfileIndex(appCtx, restoredActive)
                runCatching {
                    lastObservedDataStoreValues = extractManagedDataStoreMap(appCtx.settingsDataStore.data.first())
                }
                runMigrationIfNeededInternal(appCtx)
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
    ): Boolean = withActiveOperation {
        val appCtx = appContext(context)
        var appliedVehiclePreviousValues: Map<String, Any?>? = null
        val ok = syncScope.async {
            startSyncObservers(appCtx)
            runMigrationIfNeededInternal(appCtx)
            if (profileIndex <= LAUNCHER_PRIMARY_PROFILE_INDEX) return@async true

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
                            val previousCar = if (group == LauncherProfileContentGroup.VEHICLE_PARAMS) {
                                LauncherVehicleProfileController.readSavedCarProfileValues(appCtx)
                            } else {
                                null
                            }
                            withSyncSuppressed {
                                applyGroupInternal(appCtx, profileIndex, group, payload)
                                notifyAppliedGroups(appCtx, setOf(group))
                                lastObservedDataStoreValues = extractManagedDataStoreMap(readDataStoreSnapshot(appCtx))
                            }
                            if (group == LauncherProfileContentGroup.VEHICLE_PARAMS) {
                                appliedVehiclePreviousValues = previousCar
                            }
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
        }.await()

        if (ok && appliedVehiclePreviousValues != null) {
            LauncherVehicleProfileController.applySavedVehicleSettings(
                context = appCtx,
                previousSavedValues = appliedVehiclePreviousValues,
            )
        }
        ok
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
    ): Boolean = withActiveOperation {
        withContext(syncDispatcher) {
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
    }

    private data class ApplyGroupsOutcome(
        val failures: List<LauncherProfileApplyFailure>,
        val appliedGroups: Set<LauncherProfileContentGroup>,
        val previousCarProfileValues: Map<String, Any?>,
    )

    internal suspend fun applySavedGroups(
        context: Context,
        profileIndex: Int,
    ): List<LauncherProfileApplyFailure> = withActiveOperation {
        val appCtx = appContext(context)
        val result = syncScope.async {
            startSyncObservers(appCtx)
            runMigrationIfNeededInternal(appCtx)
            // Flush any pending debounced edits into the PREVIOUS active profile
            // before switching activeProfileIndex to the target profile.
            flushPendingChangesInternal(appCtx)
            LauncherProfilesStore.setActiveProfileIndex(appCtx, profileIndex)
            logProfile("applySavedGroups start profile=$profileIndex")
            runCatching { applySavedGroupsInternal(appCtx, profileIndex) }
        }.await()

        result.onFailure { err ->
            logProfile(
                "applySavedGroups FAILED profile=$profileIndex " +
                    "error=${err.javaClass.simpleName}: ${err.message}",
            )
            Log.e(PROFILE_LOG_TAG, "applySavedGroups failed profile=$profileIndex", err)
        }

        val outcome = result.getOrNull()
        val failures = if (outcome != null) {
            if (LauncherProfileContentGroup.VEHICLE_PARAMS in outcome.appliedGroups) {
                LauncherVehicleProfileController.applySavedVehicleSettings(
                    context = appCtx,
                    previousSavedValues = outcome.previousCarProfileValues,
                )
            }
            outcome.failures
        } else {
            val err = result.exceptionOrNull()
            listOf(
                LauncherProfileApplyFailure(
                    group = null,
                    message = err?.let(::errorMessage) ?: "Неизвестная ошибка",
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
        if (!storage.getBoolean(KEY_PROFILE_SYNC_MIGRATED_V1, false)) {
            logProfile("Starting one-time profile sync migration")
            withSyncSuppressed {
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

                storage.edit()
                    .putBoolean(KEY_PROFILE_SYNC_MIGRATED_V1, true)
                    .putBoolean(KEY_PROFILE_SYNC_VEHICLE_PARAMS_MIGRATED_V1, true)
                    .apply()
                _revision.value = _revision.value + 1
                logProfile("Completed one-time profile sync migration across all $LAUNCHER_PROFILE_COUNT profiles")
            }
            return
        }

        if (!storage.getBoolean(KEY_PROFILE_SYNC_VEHICLE_PARAMS_MIGRATED_V1, false)) {
            migrateVehicleParamsGroupInternal(appCtx, storage)
        }
    }

    private suspend fun migrateVehicleParamsGroupInternal(
        appCtx: Context,
        storage: SharedPreferences,
    ) {
        logProfile("Starting incremental VEHICLE_PARAMS profile migration")
        withSyncSuppressed {
            val activeProfile = LauncherProfilesStore.getActiveProfileIndex(appCtx)
            val dataStore = readDataStoreSnapshot(appCtx)
            lastObservedDataStoreValues = extractManagedDataStoreMap(dataStore)
            val vehicleGroup = LauncherProfileContentGroup.VEHICLE_PARAMS

            // 1. Seed VEHICLE_PARAMS snapshot for all profiles 1..6 without losing
            // existing per-profile vehicle customizations made before the split.
            val signaturesByProfile = mutableMapOf<Int, String?>()
            for (index in 1..LAUNCHER_PROFILE_COUNT) {
                if (index == activeProfile ||
                    !hasSnapshot(appCtx, index, LauncherProfileContentGroup.SETTINGS)
                ) {
                    saveGroupInternal(appCtx, index, vehicleGroup, dataStore)
                } else {
                    saveMigratedVehicleParamsSnapshot(appCtx, index, dataStore)
                }
                signaturesByProfile[index] = storage.getString(snapshotKey(index, vehicleGroup), null)
                    ?.let { raw -> runCatching { JSONObject(raw).optString("signature") }.getOrNull() }
            }

            // 2. Enable sync for VEHICLE_PARAMS by default on profiles 2..6, unless a profile
            // already had distinct custom vehicle values extracted from SETTINGS / ADAS_PANEL.
            val primarySignature = signaturesByProfile[LAUNCHER_PRIMARY_PROFILE_INDEX]
            val syncEditor = storage.edit()
            for (index in 2..LAUNCHER_PROFILE_COUNT) {
                val key = syncKey(index, vehicleGroup)
                if (!storage.contains(key)) {
                    val profileSignature = signaturesByProfile[index]
                    val shouldSync = primarySignature == null ||
                        profileSignature == null ||
                        profileSignature == primarySignature
                    syncEditor.putBoolean(key, shouldSync)
                }
            }
            syncEditor.apply()

            // 3. Remove moved VEHICLE_PARAMS keys from old ADAS_PANEL and SETTINGS snapshots.
            val splitGroups = listOf(
                LauncherProfileContentGroup.ADAS_PANEL,
                LauncherProfileContentGroup.SETTINGS,
            )
            for (group in splitGroups) {
                if (hasSnapshot(appCtx, activeProfile, group)) {
                    saveGroupInternal(appCtx, activeProfile, group, dataStore)
                }
                for (index in 1..LAUNCHER_PROFILE_COUNT) {
                    if (index == activeProfile) continue
                    if (index > LAUNCHER_PRIMARY_PROFILE_INDEX &&
                        isGroupSynced(appCtx, index, group) &&
                        hasSnapshot(appCtx, LAUNCHER_PRIMARY_PROFILE_INDEX, group)
                    ) {
                        copyGroupSnapshotInternal(
                            context = appCtx,
                            fromProfile = LAUNCHER_PRIMARY_PROFILE_INDEX,
                            toProfile = index,
                            group = group,
                        )
                    } else {
                        stripForeignKeysFromSnapshot(appCtx, index, group)
                    }
                }
            }

            // Ensure any inactive profile synced with primary mirrors primary's VEHICLE_PARAMS.
            for (index in 2..LAUNCHER_PROFILE_COUNT) {
                if (index != activeProfile &&
                    isGroupSynced(appCtx, index, vehicleGroup) &&
                    hasSnapshot(appCtx, LAUNCHER_PRIMARY_PROFILE_INDEX, vehicleGroup)
                ) {
                    copyGroupSnapshotInternal(
                        context = appCtx,
                        fromProfile = LAUNCHER_PRIMARY_PROFILE_INDEX,
                        toProfile = index,
                        group = vehicleGroup,
                    )
                }
            }

            storage.edit()
                .putBoolean(KEY_PROFILE_SYNC_VEHICLE_PARAMS_MIGRATED_V1, true)
                .apply()
            _revision.value = _revision.value + 1
            logProfile("Completed incremental VEHICLE_PARAMS profile migration")
        }
    }

    private fun saveMigratedVehicleParamsSnapshot(
        appCtx: Context,
        profileIndex: Int,
        dataStore: Preferences?,
    ) {
        val vehicleGroup = LauncherProfileContentGroup.VEHICLE_PARAMS
        val spec = PROFILE_GROUP_SPECS.getValue(vehicleGroup)
        val storage = storagePrefs(appCtx)
        val appPrefs = appConfigPrefs(appCtx)
        val dsMap = extractManagedDataStoreMap(dataStore)
        val tPrefs = themePrefs(appCtx)
        val autoThemeActive = isAutoThemeActive(tPrefs)

        val oldSettingsPayload = storage.getString(
            snapshotKey(profileIndex, LauncherProfileContentGroup.SETTINGS),
            null,
        )?.let { runCatching { JSONObject(it) }.getOrNull() }
        val oldAdasPayload = storage.getString(
            snapshotKey(profileIndex, LauncherProfileContentGroup.ADAS_PANEL),
            null,
        )?.let { runCatching { JSONObject(it) }.getOrNull() }

        val values = JSONObject()
        val decodedAppValues = mutableMapOf<String, Any?>()

        fun collectVehicleKeysFrom(sourceValues: JSONObject?) {
            if (sourceValues == null) return
            for (key in sourceValues.keys()) {
                if (resolveAppConfigGroupForKey(key) != vehicleGroup) continue
                val encoded = sourceValues.optJSONObject(key) ?: continue
                val decoded = decodePrefValue(encoded) ?: continue
                values.put(key, encoded)
                decodedAppValues[key] = decoded
            }
        }
        collectVehicleKeysFrom(oldSettingsPayload?.optJSONObject("values"))
        collectVehicleKeysFrom(oldAdasPayload?.optJSONObject("values"))

        for (key in spec.keys) {
            if (!values.has(key)) {
                val liveValue = appPrefs.all[key] ?: continue
                encodePrefValue(liveValue)?.let {
                    values.put(key, it)
                    decodedAppValues[key] = liveValue
                }
            }
        }

        val dsJson = JSONObject()
        val decodedDsValues = mutableMapOf<String, Any?>()
        val oldDs = oldSettingsPayload?.optJSONObject("datastore")
        for (key in spec.dataStoreKeys) {
            val encoded = oldDs?.optJSONObject(key)
            val decoded = decodePrefValue(encoded)
            if (encoded != null && decoded != null) {
                dsJson.put(key, encoded)
                decodedDsValues[key] = decoded
            } else {
                val liveDsValue = dsMap[key] ?: continue
                encodePrefValue(liveDsValue)?.let {
                    dsJson.put(key, it)
                    decodedDsValues[key] = liveDsValue
                }
            }
        }

        val signature = computeGroupSignatureFromMaps(
            group = vehicleGroup,
            appConfigValues = decodedAppValues,
            extraPrefsMaps = emptyMap(),
            themePrefsValues = emptyMap(),
            autoThemeActive = autoThemeActive,
            dataStoreValues = decodedDsValues,
            wallpaperDarkUri = "",
            wallpaperLightUri = "",
        )

        val payload = JSONObject()
            .put("signature", signature)
            .put("values", values)
            .put("datastore", dsJson)
            .put("saved_at", System.currentTimeMillis())

        storage.edit()
            .putString(snapshotKey(profileIndex, vehicleGroup), payload.toString())
            .apply()
    }

    private fun stripForeignKeysFromSnapshot(
        appCtx: Context,
        profileIndex: Int,
        group: LauncherProfileContentGroup,
    ) {
        val storage = storagePrefs(appCtx)
        val raw = storage.getString(snapshotKey(profileIndex, group), null) ?: return
        val payload = runCatching { JSONObject(raw) }.getOrNull() ?: return
        val spec = PROFILE_GROUP_SPECS.getValue(group)
        var changed = false

        val values = payload.optJSONObject("values")
        val decodedAppValues = mutableMapOf<String, Any?>()
        if (values != null) {
            val keysToRemove = mutableListOf<String>()
            for (key in values.keys()) {
                if (resolveAppConfigGroupForKey(key) != group) {
                    keysToRemove += key
                } else {
                    decodePrefValue(values.optJSONObject(key))?.let { decodedAppValues[key] = it }
                }
            }
            if (keysToRemove.isNotEmpty()) {
                keysToRemove.forEach { values.remove(it) }
                changed = true
            }
        }

        val dsJson = payload.optJSONObject("datastore")
        val decodedDsValues = mutableMapOf<String, Any?>()
        if (dsJson != null) {
            val keysToRemove = mutableListOf<String>()
            for (key in dsJson.keys()) {
                if (key !in spec.dataStoreKeys) {
                    keysToRemove += key
                } else {
                    decodePrefValue(dsJson.optJSONObject(key))?.let { decodedDsValues[key] = it }
                }
            }
            if (keysToRemove.isNotEmpty()) {
                keysToRemove.forEach { dsJson.remove(it) }
                changed = true
            }
        }

        if (!changed) return

        val decodedExtraPrefs = mutableMapOf<String, Map<String, Any?>>()
        val extraPrefsJson = payload.optJSONObject("extra_prefs")
        if (extraPrefsJson != null) {
            for (prefName in spec.extraPrefs) {
                val savedExtra = extraPrefsJson.optJSONObject(prefName) ?: continue
                val map = mutableMapOf<String, Any?>()
                for (key in savedExtra.keys()) {
                    decodePrefValue(savedExtra.optJSONObject(key))?.let { map[key] = it }
                }
                decodedExtraPrefs[prefName] = map
            }
        }

        val decodedThemePrefs = mutableMapOf<String, Any?>()
        val themeJson = payload.optJSONObject("theme_prefs")
        if (themeJson != null) {
            for (key in themeJson.keys()) {
                decodePrefValue(themeJson.optJSONObject(key))?.let { decodedThemePrefs[key] = it }
            }
        }

        val autoThemeActive = isAutoThemeActive(themePrefs(appCtx))
        val newSignature = computeGroupSignatureFromMaps(
            group = group,
            appConfigValues = decodedAppValues,
            extraPrefsMaps = decodedExtraPrefs,
            themePrefsValues = decodedThemePrefs,
            autoThemeActive = autoThemeActive,
            dataStoreValues = if (spec.dataStoreKeys.isNotEmpty()) decodedDsValues else null,
            wallpaperDarkUri = "",
            wallpaperLightUri = "",
        )
        payload.put("signature", newSignature)
        storage.edit()
            .putString(snapshotKey(profileIndex, group), payload.toString())
            .apply()
    }

    private fun scheduleGroupChangeCheck(
        appCtx: Context,
        group: LauncherProfileContentGroup,
        reason: String,
    ) {
        val token = debounceTokenSeq.incrementAndGet()
        pendingDebounceTokens[group] = token
        refreshBusyState()
        syncScope.launch {
            pendingDebounceJobs[group]?.cancel()
            pendingDebounceJobs[group] = syncScope.launch {
                try {
                    delay(SYNC_DEBOUNCE_MS)
                    if (pendingDebounceTokens[group] != token) return@launch
                    pendingDebounceJobs.remove(group)
                    withActiveOperation {
                        handleGroupChangedInternal(appCtx, group, reason)
                    }
                } finally {
                    pendingDebounceTokens.remove(group, token)
                    refreshBusyState()
                }
            }
        }
    }

    private suspend fun flushPendingChangesInternal(appCtx: Context) {
        val pendingGroups = (pendingDebounceJobs.keys + pendingDebounceTokens.keys).distinct()
        if (pendingGroups.isEmpty()) return
        for (group in pendingGroups) {
            pendingDebounceJobs.remove(group)?.cancel()
            pendingDebounceTokens.remove(group)
            withActiveOperation {
                handleGroupChangedInternal(appCtx, group, "flush")
            }
        }
        refreshBusyState()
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
    ): ApplyGroupsOutcome {
        val appCtx = appContext(context)
        val storage = storagePrefs(appCtx)
        val failures = mutableListOf<LauncherProfileApplyFailure>()
        val previousCarProfileValues = LauncherVehicleProfileController.readSavedCarProfileValues(appCtx)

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
            return ApplyGroupsOutcome(
                failures = failures,
                appliedGroups = emptySet(),
                previousCarProfileValues = previousCarProfileValues,
            )
        }

        withSyncSuppressed {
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
            if (appliedGroups.isNotEmpty()) {
                notifyAppliedGroups(appCtx, appliedGroups)
            }
            lastObservedDataStoreValues = extractManagedDataStoreMap(readDataStoreSnapshot(appCtx))
        }

        return ApplyGroupsOutcome(
            failures = failures,
            appliedGroups = appliedGroups,
            previousCarProfileValues = previousCarProfileValues,
        )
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
        if (LauncherProfileContentGroup.VEHICLE_PARAMS in appliedGroups) {
            UniversalCanRepository.syncModeFromAppConfig(appCtx)
            CanDataRepository.setGearboxType(LauncherAppConfigStore.gearboxType(appCtx))
            CanDataRepository.onFuelTankCapacityChanged()
            CanDataRepository.onIgnoreIdleFuelSettingChanged()
            LauncherVehicleAlertsRepository.refresh()
            if (LauncherAppConfigStore.ambientDriveModeLinkEnabled(appCtx)) {
                LauncherAmbientDriveModeController.start(appCtx)
            }
        }
        if (LauncherProfileContentGroup.SETTINGS in appliedGroups) {
            withContext(Dispatchers.Main.immediate) {
                LauncherThemeState.refreshWeatherFromProfileApply(appCtx)
            }
            LauncherCpuAffinity.syncExperimentalFlagsFromStore(appCtx)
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
            if (resolveAppConfigGroupForKey(key) != group) continue
            val savedValue = values.optJSONObject(key)
                ?: throw IllegalStateException("Некорректное значение $key")
            val value = decodePrefValue(savedValue)
                ?: throw IllegalStateException("Некорректное значение $key")
            editor.putPrefValue(key, value)
        }
        if (group == LauncherProfileContentGroup.HOME) {
            editor.putInt("home_current_page", HOME_PAGE_DEFAULT)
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
        val appPrefs = appConfigPrefs(context)
        val extraPrefsMaps = spec.extraPrefs.associateWith { prefName ->
            context.getSharedPreferences(prefName, Context.MODE_PRIVATE).all.toMap()
        }
        val tPrefs = themePrefs(context)
        val autoThemeActive = isAutoThemeActive(tPrefs)
        val dsMap = if (spec.dataStoreKeys.isNotEmpty()) {
            val resolvedDs = dataStore ?: runCatching {
                runBlocking { context.applicationContext.settingsDataStore.data.first() }
            }.getOrNull()
            resolvedDs?.let(::extractManagedDataStoreMap)
        } else {
            null
        }
        return computeGroupSignatureFromMaps(
            group = group,
            appConfigValues = appPrefs.all,
            extraPrefsMaps = extraPrefsMaps,
            themePrefsValues = tPrefs.all,
            autoThemeActive = autoThemeActive,
            dataStoreValues = dsMap,
            wallpaperDarkUri = if (spec.includeWallpaperFiles) {
                appPrefs.getString("wallpaper_dark_uri", "").orEmpty()
            } else {
                ""
            },
            wallpaperLightUri = if (spec.includeWallpaperFiles) {
                appPrefs.getString("wallpaper_light_uri", "").orEmpty()
            } else {
                ""
            },
        )
    }

    private fun computeGroupSignatureFromMaps(
        group: LauncherProfileContentGroup,
        appConfigValues: Map<String, Any?>,
        extraPrefsMaps: Map<String, Map<String, Any?>>,
        themePrefsValues: Map<String, Any?>,
        autoThemeActive: Boolean,
        dataStoreValues: Map<String, Any?>?,
        wallpaperDarkUri: String,
        wallpaperLightUri: String,
    ): String {
        val spec = PROFILE_GROUP_SPECS.getValue(group)
        val body = StringBuilder()
        fun append(value: String) {
            body.append(value.length).append(':').append(value).append('|')
        }

        append("group:${group.key}")
        for (key in appConfigValues.keys.filter { resolveAppConfigGroupForKey(it) == group }.sorted()) {
            append("key:$key")
            append(canonicalPrefValue(appConfigValues[key]))
        }
        for (prefName in spec.extraPrefs.sorted()) {
            append("extra:$prefName")
            val extraValues = extraPrefsMaps[prefName].orEmpty()
            for (key in extraValues.keys.sorted()) {
                append("key:$key")
                append(canonicalPrefValue(extraValues[key]))
            }
        }

        if (spec.themePrefsKeys.isNotEmpty()) {
            append("theme_prefs")
            for (key in spec.themePrefsKeys.sorted()) {
                if (group == LauncherProfileContentGroup.THEME && key == "dark_theme" && autoThemeActive) {
                    continue
                }
                append("tkey:$key")
                append(canonicalPrefValue(themePrefsValues[key]))
            }
        }

        if (spec.dataStoreKeys.isNotEmpty() && dataStoreValues != null) {
            append("datastore")
            for (key in spec.dataStoreKeys.sorted()) {
                if (group == LauncherProfileContentGroup.THEME && key == "current_theme" && autoThemeActive) {
                    continue
                }
                append("ds:$key")
                append(canonicalPrefValue(dataStoreValues[key]))
            }
        }

        if (spec.includeWallpaperFiles) {
            append(
                "wallpaper-file:" +
                    wallpaperDarkUri +
                    ":" +
                    wallpaperFileSignature(wallpaperDarkUri),
            )
            append(
                "wallpaper-file:" +
                    wallpaperLightUri +
                    ":" +
                    wallpaperFileSignature(wallpaperLightUri),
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
