package vad.dashing.tbox.ui.launcher

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import vad.dashing.tbox.DclLogRecorder
import vad.dashing.tbox.api.DclUiStateNotifier
import java.io.File
import java.security.MessageDigest
import java.util.UUID

internal enum class LauncherProfileContentGroup(val key: String) {
    WALLPAPERS("wallpapers"),
    BOTTOM_BAR("bottom_bar"),
    TOP_BAR("top_bar"),
    SHADE("shade"),
    ADAS_PANEL("adas_panel"),
    HOME("home"),
}

internal data class LauncherProfileApplyFailure(
    val group: LauncherProfileContentGroup?,
    val message: String,
)

private const val APP_CONFIG_PREFS = "tbox_launcher_app_config"
private const val PROFILE_SETTINGS_PREFS = "tbox_launcher_profile_settings"
private const val TOP_SHADE_PREFS = "launcher_top_shade_prefs"
private const val SPLIT_PRESETS_PREFS = "tbox_launcher_split_presets"
private const val WALLPAPER_DIR = "wallpapers"
private const val PROFILE_WALLPAPER_DIR = "profile_wallpapers"
private const val PROFILE_LOG_TAG = "LauncherProfiles"

private fun logProfile(message: String) {
    Log.i(PROFILE_LOG_TAG, message)
    DclLogRecorder.log("PROFILES", message)
}

private val SHARED_PANEL_TRANSPARENCY_KEYS = setOf(
    "floating_ui_panel_transparency",
    "floating_ui_panel_transparency_light",
    "floating_ui_panel_transparency_dark",
)

private data class ProfileGroupSpec(
    val keys: Set<String> = emptySet(),
    val prefixes: List<String> = emptyList(),
    val excludeKeys: Set<String> = emptySet(),
    val extraPrefs: List<String> = emptyList(),
    val includeWallpaperFiles: Boolean = false,
)

private val PROFILE_GROUP_SPECS: Map<LauncherProfileContentGroup, ProfileGroupSpec> = mapOf(
    LauncherProfileContentGroup.WALLPAPERS to ProfileGroupSpec(
        keys = setOf(
            "wallpaper_dark_uri",
            "wallpaper_light_uri",
            "wallpaper_scale_mode",
            "wallpaper_ambilight_mode",
            "wallpaper_ambilight_animate_live",
            "wallpaper_ambilight_animate_live_fps",
        ),
        includeWallpaperFiles = true,
    ),
    LauncherProfileContentGroup.BOTTOM_BAR to ProfileGroupSpec(
        keys = SHARED_PANEL_TRANSPARENCY_KEYS + "nav_buttons_visible",
        prefixes = listOf(
            "bottom_bar_",
            "bottom_slots_",
            "dock_",
            "climate_",
            "floating_home_",
        ),
    ),
    LauncherProfileContentGroup.TOP_BAR to ProfileGroupSpec(
        keys = SHARED_PANEL_TRANSPARENCY_KEYS,
        prefixes = listOf("top_bar_"),
    ),
    LauncherProfileContentGroup.SHADE to ProfileGroupSpec(
        extraPrefs = listOf(TOP_SHADE_PREFS, LauncherCustomWidgetStore.PREFS_NAME),
    ),
    LauncherProfileContentGroup.ADAS_PANEL to ProfileGroupSpec(
        keys = SHARED_PANEL_TRANSPARENCY_KEYS + setOf(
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
        excludeKeys = setOf("nav_buttons_visible"),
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
        extraPrefs = listOf(SPLIT_PRESETS_PREFS, LauncherCustomWidgetStore.PREFS_NAME),
    ),
)

internal fun profileGroupManagesKey(
    group: LauncherProfileContentGroup,
    key: String,
): Boolean {
    val spec = PROFILE_GROUP_SPECS.getValue(group)
    return key in spec.keys ||
        (key !in spec.excludeKeys && spec.prefixes.any { key.startsWith(it) })
}

internal fun profileGroupHandlesExtraPrefs(
    group: LauncherProfileContentGroup,
    prefName: String,
): Boolean = prefName in PROFILE_GROUP_SPECS.getValue(group).extraPrefs

/**
 * Stores named parameter groups inside each profile and applies them when the
 * profile is selected. The app config group is serialized with explicit value
 * types; wallpaper media files and a couple of secondary preference files are
 * handled in addition to plain preference values.
 */
internal object LauncherProfileSettingsStore {
    private val _revision = MutableStateFlow(0)
    internal val revisionFlow: StateFlow<Int> = _revision

    private fun appContext(context: Context): Context = context.applicationContext

    private fun appConfigPrefs(context: Context): SharedPreferences =
        appContext(context).getSharedPreferences(APP_CONFIG_PREFS, Context.MODE_PRIVATE)

    private fun storagePrefs(context: Context): SharedPreferences =
        appContext(context).getSharedPreferences(PROFILE_SETTINGS_PREFS, Context.MODE_PRIVATE)

    private fun snapshotKey(profileIndex: Int, group: LauncherProfileContentGroup): String =
        "profile_${profileIndex}_${group.key}_snapshot"

    internal fun hasSnapshot(
        context: Context,
        profileIndex: Int,
        group: LauncherProfileContentGroup,
    ): Boolean = storagePrefs(context).contains(snapshotKey(profileIndex, group))

    internal fun hasUnsavedChanges(
        context: Context,
        profileIndex: Int,
        group: LauncherProfileContentGroup,
    ): Boolean {
        val appCtx = appContext(context)
        val raw = storagePrefs(appCtx).getString(snapshotKey(profileIndex, group), null)
            ?: return true
        val payload = runCatching { JSONObject(raw) }.getOrNull() ?: return true
        val savedSignature = payload.optString("signature").takeIf { it.isNotBlank() }
            ?: return true
        return savedSignature != computeGroupSignature(appCtx, group)
    }

    internal suspend fun saveGroup(
        context: Context,
        profileIndex: Int,
        group: LauncherProfileContentGroup,
    ): Boolean = withContext(Dispatchers.IO) {
        logProfile("saveGroup start profile=$profileIndex group=${group.key}")
        val result = runCatching {
            saveGroupInternal(context, profileIndex, group)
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
    ): List<LauncherProfileApplyFailure> = withContext(Dispatchers.IO) {
        logProfile("applySavedGroups start profile=$profileIndex")
        val result = runCatching { applySavedGroupsInternal(context, profileIndex) }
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

    private fun errorMessage(err: Throwable): String =
        err.message?.takeIf { it.isNotBlank() } ?: err.javaClass.simpleName

    private fun applySavedGroupsInternal(
        context: Context,
        profileIndex: Int,
    ): List<LauncherProfileApplyFailure> {
        val appCtx = appContext(context)
        val storage = storagePrefs(appCtx)
        val failures = mutableListOf<LauncherProfileApplyFailure>()
        var appliedAny = false
        var appliedWallpapers = false
        var appliedBottom = false
        var appliedTopBar = false
        var appliedShade = false
        var appliedAdas = false
        var appliedHome = false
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
                appliedAny = true
                when (group) {
                    LauncherProfileContentGroup.WALLPAPERS -> appliedWallpapers = true
                    LauncherProfileContentGroup.BOTTOM_BAR -> appliedBottom = true
                    LauncherProfileContentGroup.TOP_BAR -> appliedTopBar = true
                    LauncherProfileContentGroup.SHADE -> appliedShade = true
                    LauncherProfileContentGroup.ADAS_PANEL -> appliedAdas = true
                    LauncherProfileContentGroup.HOME -> appliedHome = true
                }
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

        if (!appliedAny) return failures

        if (appliedShade) {
            LauncherTopShadeConfigStore.notifyProfileApplied()
        }
        if (appliedHome) {
            LauncherHomeStore.notifyChanged()
            LauncherSplitPresetStore.notifyChanged()
        }
        if (appliedShade || appliedHome) {
            LauncherCustomWidgetStore.notifyChanged()
        }
        if (appliedWallpapers) {
            LauncherHomeSnapshotHolder.onWallpaperChanged(isDarkWallpaper = null)
        }
        if (appliedAdas) {
            DclUiStateNotifier.notifyUiStateChanged(appCtx, immediate = true)
        }
        LauncherAppConfigStore.notifyAllRevisionsChanged()
        logProfile(
            "applySavedGroups profile=$profileIndex notifications sent " +
                "wallpapers=$appliedWallpapers bottom=$appliedBottom top=$appliedTopBar " +
                "shade=$appliedShade adas=$appliedAdas home=$appliedHome",
        )
        return failures
    }

    private fun saveGroupInternal(
        context: Context,
        profileIndex: Int,
        group: LauncherProfileContentGroup,
    ) {
        val appCtx = appContext(context)
        val spec = PROFILE_GROUP_SPECS.getValue(group)
        val appPrefs = appConfigPrefs(appCtx)
        val payload = JSONObject()
        payload.put("signature", computeGroupSignature(appCtx, group))

        val values = JSONObject()
        val allValues = appPrefs.all
        for (key in managedKeys(appPrefs, spec)) {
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

    private fun applyGroupInternal(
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
        for (key in spec.keys) {
            editor.remove(key)
        }
        for (key in prefs.all.keys) {
            if (key in spec.excludeKeys) continue
            if (spec.prefixes.any { key.startsWith(it) }) {
                editor.remove(key)
            }
        }
        for (key in values.keys()) {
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

    private fun managedKeys(
        prefs: SharedPreferences,
        spec: ProfileGroupSpec,
    ): List<String> {
        val all = prefs.all
        val result = linkedSetOf<String>()
        for (key in spec.keys) {
            if (all.containsKey(key)) result.add(key)
        }
        for (key in all.keys) {
            if (key in spec.excludeKeys) continue
            if (spec.prefixes.any { key.startsWith(it) }) result.add(key)
        }
        return result.toList()
    }

    private fun computeGroupSignature(
        context: Context,
        group: LauncherProfileContentGroup,
    ): String {
        val spec = PROFILE_GROUP_SPECS.getValue(group)
        val body = StringBuilder()
        fun append(value: String) {
            body.append(value.length).append(':').append(value).append('|')
        }

        append("group:${group.key}")
        val appPrefs = appConfigPrefs(context)
        val allValues = appPrefs.all
        for (key in managedKeys(appPrefs, spec).sorted()) {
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
            // Use a name outside the wallpaper_<theme>.* family so the cleanup
            // loop below does not delete the temporary file before the move.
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
