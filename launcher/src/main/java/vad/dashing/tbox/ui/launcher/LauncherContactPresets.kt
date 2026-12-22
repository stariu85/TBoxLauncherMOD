package vad.dashing.tbox.ui.launcher

import android.content.Context
import android.content.SharedPreferences
import androidx.annotation.DrawableRes
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import vad.dashing.tbox.R
import vad.dashing.tbox.phone.normalizeDialPhoneNumber
import java.util.Locale
import java.util.UUID

internal const val DESTINATION_PRESET_ACTION_PREFIX = "dest_preset:"
internal const val PHONE_DIAL_ACTION_PREFIX = "phone_dial:"

internal fun destinationPresetActionKey(presetId: String): String =
    "$DESTINATION_PRESET_ACTION_PREFIX$presetId"

internal fun destinationPresetIdFromActionKey(actionKey: String): String? =
    actionKey
        .takeIf { it.startsWith(DESTINATION_PRESET_ACTION_PREFIX) }
        ?.removePrefix(DESTINATION_PRESET_ACTION_PREFIX)
        ?.takeIf { it.isNotBlank() }

internal fun phonePresetActionKey(presetId: String): String =
    "$PHONE_DIAL_ACTION_PREFIX$presetId"

internal fun phonePresetIdFromActionKey(actionKey: String): String? =
    actionKey
        .takeIf { it.startsWith(PHONE_DIAL_ACTION_PREFIX) }
        ?.removePrefix(PHONE_DIAL_ACTION_PREFIX)
        ?.takeIf { it.isNotBlank() }

internal data class LauncherDestinationPreset(
    val id: String,
    val title: String,
    val url: String,
    val iconName: String = "house",
    val colorHue: Float? = null,
    val openInProgramWindow: Boolean = false,
)

internal data class LauncherPhonePreset(
    val id: String,
    val name: String,
    val number: String,
    val showNumber: Boolean = true,
    val iconName: String = "phone",
    val colorHue: Float? = null,
)

private val LAUNCHER_PHONE_BASE_ICONS = listOf(
    LauncherDestinationIconOption("phone", R.drawable.ic_widget_phone),
    LauncherDestinationIconOption("man", R.drawable.ic_destination_man),
    LauncherDestinationIconOption("heart", R.drawable.ic_destination_heart),
    LauncherDestinationIconOption("house", R.drawable.ic_destination_house),
    LauncherDestinationIconOption("home", R.drawable.ic_destination_home),
    LauncherDestinationIconOption("briefcase", R.drawable.ic_destination_briefcase),
    LauncherDestinationIconOption("wrench", R.drawable.ic_destination_wrench),
    LauncherDestinationIconOption("building", R.drawable.ic_destination_building),
    LauncherDestinationIconOption("bank", R.drawable.ic_destination_bank),
    LauncherDestinationIconOption("shop", R.drawable.ic_destination_shop),
    LauncherDestinationIconOption("shopping_cart", R.drawable.ic_destination_shopping_cart),
    LauncherDestinationIconOption("tree", R.drawable.ic_destination_tree),
    LauncherDestinationIconOption("wallet", R.drawable.ic_destination_wallet),
    LauncherDestinationIconOption("globe", R.drawable.ic_destination_globe),
    LauncherDestinationIconOption("clock", R.drawable.ic_destination_clock),
    LauncherDestinationIconOption("beer", R.drawable.ic_destination_beer),
    LauncherDestinationIconOption("basketball", R.drawable.ic_destination_basketball),
    LauncherDestinationIconOption("book", R.drawable.ic_destination_book),
    LauncherDestinationIconOption("car", R.drawable.ic_widget_settings_car),
    LauncherDestinationIconOption("bluetooth", R.drawable.ic_launcher_bluetooth),
)

internal fun phoneProfileIconKey(iconIndex: Int): String =
    String.format(Locale.US, "profile_%02d", iconIndex + 1)

private val LAUNCHER_PHONE_PROFILE_ICONS =
    LauncherProfilesStore.profileIconPickerOrder.map { iconIndex ->
        LauncherDestinationIconOption(
            key = phoneProfileIconKey(iconIndex),
            drawableRes = LauncherProfilesStore.iconResFor(iconIndex),
        )
    }

internal val LAUNCHER_PHONE_ICONS = LAUNCHER_PHONE_BASE_ICONS + LAUNCHER_PHONE_PROFILE_ICONS

private val LAUNCHER_PHONE_ICON_MAP = LAUNCHER_PHONE_ICONS.associate { it.key to it.drawableRes }

@DrawableRes
internal fun phoneIconRes(key: String): Int =
    LAUNCHER_PHONE_ICON_MAP[key] ?: R.drawable.ic_widget_phone

internal object LauncherDestinationPresetStore {
    internal const val PREFS_NAME = "tbox_launcher_destination_presets"
    private const val KEY_PRESETS_JSON = "destination_presets_json"

    private val _revision = MutableStateFlow(0)
    internal val revisionFlow: StateFlow<Int> = _revision

    internal fun notifyChanged() {
        _revision.value++
    }

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun newId(): String = "dst_${UUID.randomUUID().toString().take(8)}"

    fun loadPresets(context: Context): List<LauncherDestinationPreset> {
        val raw = prefs(context).getString(KEY_PRESETS_JSON, null) ?: return emptyList()
        if (raw.isBlank()) return emptyList()
        return parsePresetsJson(raw)
    }

    fun getPreset(context: Context, id: String): LauncherDestinationPreset? =
        loadPresets(context).firstOrNull { it.id == id }

    fun savePresets(context: Context, presets: List<LauncherDestinationPreset>) {
        prefs(context).edit().putString(KEY_PRESETS_JSON, encodePresetsJson(presets)).apply()
        notifyChanged()
    }

    fun upsertPreset(context: Context, preset: LauncherDestinationPreset): LauncherDestinationPreset {
        val normalizedUrl = normalizeDestinationLink(preset.url) ?: preset.url.trim()
        val clean = preset.copy(
            id = preset.id.ifBlank { newId() },
            title = preset.title.trim(),
            url = normalizedUrl,
            iconName = preset.iconName.ifBlank { "house" },
            colorHue = normalizeDestinationColorValue(preset.colorHue),
        )
        val current = loadPresets(context).toMutableList()
        val idx = current.indexOfFirst { it.id == clean.id }
        if (idx >= 0) {
            current[idx] = clean
        } else {
            current.add(clean)
        }
        savePresets(context, current)
        return clean
    }

    fun deletePreset(context: Context, presetId: String) {
        val current = loadPresets(context)
        val filtered = current.filterNot { it.id == presetId }
        if (filtered.size != current.size) {
            savePresets(context, filtered)
        }
    }

    internal fun parsePresetsJson(raw: String): List<LauncherDestinationPreset> =
        runCatching {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val id = obj.optString("id").trim().takeIf { it.isNotBlank() } ?: continue
                    val title = obj.optString("title").trim().takeIf { it.isNotBlank() } ?: continue
                    val url = obj.optString("url").trim().takeIf { it.isNotBlank() } ?: continue
                    val icon = obj.optString("icon", "house").ifBlank { "house" }
                    val colorHue = if (obj.has("color_hue") && !obj.isNull("color_hue")) {
                        normalizeDestinationColorValue(obj.optDouble("color_hue").toFloat())
                    } else {
                        null
                    }
                    add(
                        LauncherDestinationPreset(
                            id = id,
                            title = title,
                            url = url,
                            iconName = icon,
                            colorHue = colorHue,
                            openInProgramWindow = obj.optBoolean("open_in_program_window", false),
                        ),
                    )
                }
            }
        }.getOrDefault(emptyList())

    internal fun encodePresetsJson(presets: List<LauncherDestinationPreset>): String {
        val array = JSONArray()
        presets.forEach { preset ->
            array.put(
                JSONObject()
                    .put("id", preset.id)
                    .put("title", preset.title)
                    .put("url", preset.url)
                    .put("icon", preset.iconName)
                    .put("color_hue", preset.colorHue?.toDouble() ?: JSONObject.NULL)
                    .put("open_in_program_window", preset.openInProgramWindow),
            )
        }
        return array.toString()
    }
}

internal object LauncherPhonePresetStore {
    internal const val PREFS_NAME = "tbox_launcher_phone_presets"
    private const val KEY_PRESETS_JSON = "phone_presets_json"

    private val _revision = MutableStateFlow(0)
    internal val revisionFlow: StateFlow<Int> = _revision

    internal fun notifyChanged() {
        _revision.value++
    }

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun newId(): String = "ph_${UUID.randomUUID().toString().take(8)}"

    fun loadPresets(context: Context): List<LauncherPhonePreset> {
        val raw = prefs(context).getString(KEY_PRESETS_JSON, null) ?: return emptyList()
        if (raw.isBlank()) return emptyList()
        return parsePresetsJson(raw)
    }

    fun getPreset(context: Context, id: String): LauncherPhonePreset? =
        loadPresets(context).firstOrNull { it.id == id }

    fun savePresets(context: Context, presets: List<LauncherPhonePreset>) {
        prefs(context).edit().putString(KEY_PRESETS_JSON, encodePresetsJson(presets)).apply()
        notifyChanged()
    }

    fun upsertPreset(context: Context, preset: LauncherPhonePreset): LauncherPhonePreset {
        val normalizedNumber = normalizeDialPhoneNumber(preset.number).ifBlank { preset.number.trim() }
        val clean = preset.copy(
            id = preset.id.ifBlank { newId() },
            name = preset.name.trim(),
            number = normalizedNumber,
            iconName = preset.iconName.ifBlank { "phone" },
            colorHue = normalizeDestinationColorValue(preset.colorHue),
        )
        val current = loadPresets(context).toMutableList()
        val idx = current.indexOfFirst { it.id == clean.id }
        if (idx >= 0) {
            current[idx] = clean
        } else {
            current.add(clean)
        }
        savePresets(context, current)
        return clean
    }

    fun deletePreset(context: Context, presetId: String) {
        val current = loadPresets(context)
        val filtered = current.filterNot { it.id == presetId }
        if (filtered.size != current.size) {
            savePresets(context, filtered)
        }
    }

    internal fun parsePresetsJson(raw: String): List<LauncherPhonePreset> =
        runCatching {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val id = obj.optString("id").trim().takeIf { it.isNotBlank() } ?: continue
                    val name = obj.optString("name").trim().takeIf { it.isNotBlank() } ?: continue
                    val number = obj.optString("number").trim().takeIf { it.isNotBlank() } ?: continue
                    val showNumber = obj.optBoolean("show_number", true)
                    val icon = obj.optString("icon", "phone").ifBlank { "phone" }
                    val colorHue = if (obj.has("color_hue") && !obj.isNull("color_hue")) {
                        normalizeDestinationColorValue(obj.optDouble("color_hue").toFloat())
                    } else {
                        null
                    }
                    add(
                        LauncherPhonePreset(
                            id = id,
                            name = name,
                            number = number,
                            showNumber = showNumber,
                            iconName = icon,
                            colorHue = colorHue,
                        ),
                    )
                }
            }
        }.getOrDefault(emptyList())

    internal fun encodePresetsJson(presets: List<LauncherPhonePreset>): String {
        val array = JSONArray()
        presets.forEach { preset ->
            array.put(
                JSONObject()
                    .put("id", preset.id)
                    .put("name", preset.name)
                    .put("number", preset.number)
                    .put("show_number", preset.showNumber)
                    .put("icon", preset.iconName)
                    .put("color_hue", preset.colorHue?.toDouble() ?: JSONObject.NULL),
            )
        }
        return array.toString()
    }
}

internal fun deleteDestinationPresetAndCleanup(context: Context, presetId: String) {
    LauncherDestinationPresetStore.deletePreset(context, presetId)
    val actionKey = destinationPresetActionKey(presetId)
    LauncherCustomWidgetStore.removeActionKeyReferences(context, actionKey)
    LauncherTopShadeConfigStore.removeActionKeyReferences(context, actionKey)
    LauncherAppConfigStore.removeButtonReferencesFromCustomAdasPanels(context, actionKey)
    LauncherHomeStore.removeDestinationPresetReferences(context, presetId)
}

internal fun deletePhonePresetAndCleanup(context: Context, presetId: String) {
    LauncherPhonePresetStore.deletePreset(context, presetId)
    val actionKey = phonePresetActionKey(presetId)
    LauncherCustomWidgetStore.removeActionKeyReferences(context, actionKey)
    LauncherTopShadeConfigStore.removeActionKeyReferences(context, actionKey)
    LauncherAppConfigStore.removeButtonReferencesFromCustomAdasPanels(context, actionKey)
    LauncherHomeStore.removePhonePresetReferences(context, presetId)
}
