package vad.dashing.tbox.ui.launcher

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import vad.dashing.tbox.R

internal const val LAUNCHER_PROFILE_COUNT = 6
internal const val LAUNCHER_PRIMARY_PROFILE_INDEX = 1
internal const val LAUNCHER_MEMORY_PRESET_COUNT = 6
internal const val LAUNCHER_PROFILE_MEMORY_NONE = 0
internal const val LAUNCHER_PROFILE_SHORT_NAME_MAX_LENGTH = 4
internal const val LAUNCHER_PROFILE_DEFAULT_SHORT_NAME_PREFIX = "DRV"

private const val PROFILES_PREFS = "tbox_launcher_profiles"
private const val KEY_ACTIVE_PROFILE_INDEX = "active_profile_index"
private const val KEY_FULL_NAME_PREFIX = "profile_%d_full_name"
private const val KEY_SHORT_NAME_PREFIX = "profile_%d_short_name"
private const val KEY_ICON_PREFIX = "profile_%d_icon"
private const val KEY_MEMORY_SLOT_PREFIX = "profile_%d_memory_slot"
private const val KEY_BOOT_PICKER_PREFIX = "profile_%d_boot_picker"
private const val KEY_APPLY_CAR_ON_BOOT_PREFIX = "profile_%d_apply_car_on_boot"

internal data class LauncherProfile(
    val index: Int,
    val fullName: String,
    val shortName: String,
    val iconIndex: Int,
    val memorySlot: Int,
    val showInBootPicker: Boolean = false,
    val applyCarSettingsOnBoot: Boolean = false,
)

internal fun limitProfileShortName(value: String): String =
    value.take(LAUNCHER_PROFILE_SHORT_NAME_MAX_LENGTH)

internal fun resolveProfileShortName(
    stored: String,
    index: Int,
): String = stored.trim()
    .take(LAUNCHER_PROFILE_SHORT_NAME_MAX_LENGTH)
    .ifBlank { "$LAUNCHER_PROFILE_DEFAULT_SHORT_NAME_PREFIX$index" }

internal fun resolveProfileFullName(
    context: Context,
    stored: String,
    index: Int,
): String = stored.trim().ifBlank {
    context.getString(R.string.new_settings_profile_default_full_name, index)
}

internal fun normalizeProfileMemorySlot(slot: Int): Int =
    slot.coerceIn(LAUNCHER_PROFILE_MEMORY_NONE, LAUNCHER_MEMORY_PRESET_COUNT)

internal fun bootWelcomeProfiles(profiles: List<LauncherProfile>): List<LauncherProfile> =
    profiles.filter { it.showInBootPicker }

internal fun shouldReconcileCarSettingsOnBoot(profile: LauncherProfile?): Boolean =
    profile?.applyCarSettingsOnBoot == true

internal object LauncherProfilesStore {
    private val _revision = MutableStateFlow(0)
    internal val revisionFlow: StateFlow<Int> = _revision

    private val _activeProfileIndex = MutableStateFlow(LAUNCHER_PRIMARY_PROFILE_INDEX)
    internal val activeProfileIndexFlow: StateFlow<Int> = _activeProfileIndex

    @Volatile
    private var activeProfileLoaded = false

    internal val profileIconResIds: List<Int> = listOf(
        R.drawable.ic_profile_icon_01,
        R.drawable.ic_profile_icon_02,
        R.drawable.ic_profile_icon_03,
        R.drawable.ic_profile_icon_04,
        R.drawable.ic_profile_icon_05,
        R.drawable.ic_profile_icon_06,
        R.drawable.ic_profile_icon_07,
        R.drawable.ic_profile_icon_08,
        R.drawable.ic_profile_icon_09,
        R.drawable.ic_profile_icon_10,
        R.drawable.ic_profile_icon_11,
        R.drawable.ic_profile_icon_12,
        R.drawable.ic_profile_icon_13,
        R.drawable.ic_profile_icon_14,
        R.drawable.ic_profile_icon_15,
        R.drawable.ic_profile_icon_16,
        R.drawable.ic_profile_icon_17,
        R.drawable.ic_profile_icon_18,
        R.drawable.ic_profile_icon_19,
        R.drawable.ic_profile_icon_20,
        R.drawable.ic_profile_icon_21,
        R.drawable.ic_profile_icon_22,
        R.drawable.ic_profile_icon_23,
        R.drawable.ic_profile_icon_24,
        R.drawable.ic_profile_icon_25,
        R.drawable.ic_profile_icon_26,
        R.drawable.ic_profile_icon_27,
        R.drawable.ic_profile_icon_28,
        R.drawable.ic_profile_icon_29,
        R.drawable.ic_profile_icon_30,
        R.drawable.ic_profile_icon_31,
        R.drawable.ic_profile_icon_32,
        R.drawable.ic_profile_icon_33,
        R.drawable.ic_profile_icon_34,
        R.drawable.ic_profile_icon_35,
        R.drawable.ic_profile_icon_36,
        R.drawable.ic_profile_icon_37,
        R.drawable.ic_profile_icon_38,
        R.drawable.ic_profile_icon_39,
        R.drawable.ic_profile_icon_40,
        R.drawable.ic_profile_icon_41,
        R.drawable.ic_profile_icon_42,
        R.drawable.ic_profile_icon_43,
        R.drawable.ic_profile_icon_44,
        R.drawable.ic_profile_icon_45,
        R.drawable.ic_profile_icon_46,
        R.drawable.ic_profile_icon_47,
        R.drawable.ic_profile_icon_48,
        R.drawable.ic_profile_icon_49,
        R.drawable.ic_profile_icon_50,
        R.drawable.ic_profile_icon_51,
        R.drawable.ic_profile_icon_52,
        R.drawable.ic_profile_icon_53,
        R.drawable.ic_profile_icon_54,
        R.drawable.ic_profile_icon_55,
        R.drawable.ic_profile_icon_56,
        R.drawable.ic_profile_icon_57,
        R.drawable.ic_profile_icon_58,
        R.drawable.ic_profile_icon_59,
        R.drawable.ic_profile_icon_60,
        R.drawable.ic_profile_icon_61,
        R.drawable.ic_profile_icon_62,
        R.drawable.ic_profile_icon_63,
        R.drawable.ic_profile_icon_64,
        R.drawable.ic_profile_icon_65,
        R.drawable.ic_profile_icon_66,
        R.drawable.ic_profile_icon_67,
        R.drawable.ic_profile_icon_68,
        R.drawable.ic_profile_icon_69,
        R.drawable.ic_profile_icon_70,
        R.drawable.ic_profile_icon_71,
        R.drawable.ic_profile_icon_72,
        R.drawable.ic_profile_icon_73,
        R.drawable.ic_profile_icon_74,
        R.drawable.ic_profile_icon_75,
        R.drawable.ic_profile_icon_76,
        R.drawable.ic_profile_icon_77,
    )

    private const val ORIGINAL_PROFILE_ICON_COUNT = 40

    /**
     * Picker display order: newly added icons first, then the original set.
     * Stored icon indices stay stable because new resources are appended to
     * [profileIconResIds] rather than inserted.
     */
    internal val profileIconPickerOrder: List<Int> =
        (ORIGINAL_PROFILE_ICON_COUNT until profileIconResIds.size).toList() +
            (0 until ORIGINAL_PROFILE_ICON_COUNT).toList()

    internal fun iconResFor(iconIndex: Int): Int =
        profileIconResIds.getOrElse(iconIndex) { profileIconResIds.first() }

    private fun defaultIconIndex(index: Int): Int =
        (index - 1).coerceIn(0, profileIconResIds.lastIndex)

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PROFILES_PREFS, Context.MODE_PRIVATE)

    internal fun loadProfiles(context: Context): List<LauncherProfile> {
        val prefs = prefs(context)
        return (1..LAUNCHER_PROFILE_COUNT).map { index ->
            val iconIndex = prefs.getInt(iconKey(index), defaultIconIndex(index))
                .coerceIn(0, profileIconResIds.lastIndex)
            val memorySlot = normalizeProfileMemorySlot(
                prefs.getInt(memorySlotKey(index), LAUNCHER_PROFILE_MEMORY_NONE)
            )
            LauncherProfile(
                index = index,
                fullName = prefs.getString(fullNameKey(index), "").orEmpty(),
                shortName = prefs.getString(shortNameKey(index), "").orEmpty(),
                iconIndex = iconIndex,
                memorySlot = memorySlot,
                showInBootPicker = prefs.getBoolean(bootPickerKey(index), false),
                applyCarSettingsOnBoot = prefs.getBoolean(applyCarOnBootKey(index), false),
            )
        }
    }

    internal fun ensureActiveProfileLoaded(context: Context): Int {
        if (!activeProfileLoaded) {
            val stored = prefs(context)
                .getInt(KEY_ACTIVE_PROFILE_INDEX, LAUNCHER_PRIMARY_PROFILE_INDEX)
                .coerceIn(1, LAUNCHER_PROFILE_COUNT)
            _activeProfileIndex.value = stored
            activeProfileLoaded = true
        }
        return _activeProfileIndex.value
    }

    internal fun getActiveProfileIndex(context: Context): Int =
        ensureActiveProfileLoaded(context)

    internal fun setActiveProfileIndex(context: Context, index: Int) {
        val safeIndex = index.coerceIn(1, LAUNCHER_PROFILE_COUNT)
        prefs(context).edit().putInt(KEY_ACTIVE_PROFILE_INDEX, safeIndex).apply()
        activeProfileLoaded = true
        _activeProfileIndex.value = safeIndex
    }

    internal fun setFullName(context: Context, index: Int, value: String) {
        prefs(context).edit().putString(fullNameKey(index), value).apply()
        notifyChanged()
    }

    internal fun setShortName(context: Context, index: Int, value: String) {
        prefs(context).edit()
            .putString(shortNameKey(index), limitProfileShortName(value))
            .apply()
        notifyChanged()
    }

    internal fun setIcon(context: Context, index: Int, iconIndex: Int) {
        val safeIcon = iconIndex.coerceIn(0, profileIconResIds.lastIndex)
        prefs(context).edit().putInt(iconKey(index), safeIcon).apply()
        notifyChanged()
    }

    internal fun setMemorySlot(context: Context, index: Int, slot: Int) {
        val safeSlot = normalizeProfileMemorySlot(slot)
        prefs(context).edit().putInt(memorySlotKey(index), safeSlot).apply()
        notifyChanged()
    }

    internal fun setShowInBootPicker(context: Context, index: Int, enabled: Boolean) {
        prefs(context).edit().putBoolean(bootPickerKey(index), enabled).apply()
        notifyChanged()
    }

    internal fun isApplyCarSettingsOnBootEnabled(context: Context, index: Int): Boolean {
        val safeIndex = index.coerceIn(1, LAUNCHER_PROFILE_COUNT)
        return prefs(context).getBoolean(applyCarOnBootKey(safeIndex), false)
    }

    internal fun setApplyCarSettingsOnBoot(context: Context, index: Int, enabled: Boolean) {
        val safeIndex = index.coerceIn(1, LAUNCHER_PROFILE_COUNT)
        prefs(context).edit().putBoolean(applyCarOnBootKey(safeIndex), enabled).apply()
        notifyChanged()
    }

    private fun notifyChanged() {
        _revision.value = _revision.value + 1
    }

    private fun fullNameKey(index: Int) = KEY_FULL_NAME_PREFIX.format(index)
    private fun shortNameKey(index: Int) = KEY_SHORT_NAME_PREFIX.format(index)
    private fun iconKey(index: Int) = KEY_ICON_PREFIX.format(index)
    private fun memorySlotKey(index: Int) = KEY_MEMORY_SLOT_PREFIX.format(index)
    private fun bootPickerKey(index: Int) = KEY_BOOT_PICKER_PREFIX.format(index)
    private fun applyCarOnBootKey(index: Int) = KEY_APPLY_CAR_ON_BOOT_PREFIX.format(index)
}

@Composable
internal fun rememberLauncherProfiles(): List<LauncherProfile> {
    val context = LocalContext.current
    val revision by LauncherProfilesStore.revisionFlow.collectAsStateWithLifecycle()
    return remember(context, revision) {
        LauncherProfilesStore.loadProfiles(context)
    }
}

@Composable
internal fun rememberActiveLauncherProfileIndex(): Int {
    val context = LocalContext.current
    remember(context) {
        LauncherProfilesStore.ensureActiveProfileLoaded(context)
    }
    val activeIndex by LauncherProfilesStore.activeProfileIndexFlow.collectAsStateWithLifecycle()
    return activeIndex
}
