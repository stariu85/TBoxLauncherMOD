package vad.dashing.tbox.ui.launcher

import android.content.Context
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventTimeoutCancellationException
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import vad.dashing.tbox.BuildConfig
import vad.dashing.tbox.CanDataViewModel
import vad.dashing.tbox.R
import vad.dashing.tbox.TboxViewModel
import vad.dashing.tbox.mbcan.UniversalCanRepository
import vad.dashing.tbox.ui.rememberWrappedOnClick

internal const val NEW_SETTINGS_CATEGORY_FAVORITES_ID = "favorites"
internal const val NEW_SETTINGS_CATEGORY_LAUNCHER_ID = "launcher"
internal const val NEW_SETTINGS_CATEGORY_AUTOMATIONS_ID = "automations"
internal const val NEW_SETTINGS_CATEGORY_ASSISTANT_ID = "assistant"
internal const val NEW_SETTINGS_SUBCATEGORY_ASSISTANT_GENERAL_ID = "general"
internal const val NEW_SETTINGS_SUBCATEGORY_ASSISTANT_ONLINE_ID = "online"
internal const val NEW_SETTINGS_SUBCATEGORY_ASSISTANT_NOTIFICATIONS_ID = "notifications"
internal const val NEW_SETTINGS_SUBCATEGORY_ASSISTANT_TRAINING_ID = "training"
internal const val NEW_SETTINGS_SUBCATEGORY_LAUNCHER_GENERAL_ID = "general"
internal const val NEW_SETTINGS_SUBCATEGORY_LAUNCHER_THEME_ID = "theme"
internal const val NEW_SETTINGS_SUBCATEGORY_LAUNCHER_WIDGETS_ID = "widget_builder"

internal object LauncherNewSettingsNavigationState {
    private val _pendingNavVersion = MutableStateFlow(0)
    val pendingNavVersionFlow: StateFlow<Int> = _pendingNavVersion

    @Volatile
    private var pendingCategoryId: String? = null

    @Volatile
    private var pendingSubcategoryId: String? = null

    @Volatile
    private var pendingEditWidgetId: String? = null

    fun navigateToWidgetBuilder(editWidgetId: String? = null) {
        pendingCategoryId = NEW_SETTINGS_CATEGORY_LAUNCHER_ID
        pendingSubcategoryId = NEW_SETTINGS_SUBCATEGORY_LAUNCHER_WIDGETS_ID
        pendingEditWidgetId = editWidgetId
        _pendingNavVersion.value++
    }

    fun navigateToContacts(subcategoryId: String = NEW_SETTINGS_SUBCATEGORY_CONTACTS_DESTINATIONS_ID) {
        pendingCategoryId = NEW_SETTINGS_CATEGORY_CONTACTS_ID
        pendingSubcategoryId = subcategoryId
        pendingEditWidgetId = null
        _pendingNavVersion.value++
    }

    fun navigateToCategory(categoryId: String, subcategoryId: String?) {
        pendingCategoryId = categoryId
        pendingSubcategoryId = subcategoryId
        pendingEditWidgetId = null
        _pendingNavVersion.value++
    }

    fun consumePendingNavigation(): Pair<String, String?>? {
        val cat = pendingCategoryId ?: return null
        val sub = pendingSubcategoryId
        pendingCategoryId = null
        pendingSubcategoryId = null
        return cat to sub
    }

    fun consumePendingEditWidgetId(): String? {
        val id = pendingEditWidgetId
        pendingEditWidgetId = null
        return id
    }
}

internal fun openWidgetBuilderSettings(
    context: Context,
    editWidgetId: String? = null,
) {
    LauncherNewSettingsNavigationState.navigateToWidgetBuilder(editWidgetId)
    launchVehicleSettingsWindow(context)
}

internal fun openContactsSettings(
    context: Context,
    subcategoryId: String = NEW_SETTINGS_SUBCATEGORY_CONTACTS_DESTINATIONS_ID,
) {
    LauncherNewSettingsNavigationState.navigateToContacts(subcategoryId)
    launchVehicleSettingsWindow(context)
}

internal fun openNewSettingsDestination(
    context: Context,
    categoryId: String,
    subcategoryId: String? = null,
) {
    LauncherNewSettingsNavigationState.navigateToCategory(categoryId, subcategoryId)
    launchVehicleSettingsWindow(context)
}
internal const val NEW_SETTINGS_CATEGORY_CONTACTS_ID = "contacts"
internal const val NEW_SETTINGS_SUBCATEGORY_CONTACTS_DESTINATIONS_ID = "destinations"
internal const val NEW_SETTINGS_SUBCATEGORY_CONTACTS_PHONES_ID = "phones"
internal const val NEW_SETTINGS_SUBCATEGORY_CONTACTS_PHONE_BOOK_ID = "phone_book"
internal const val NEW_SETTINGS_CATEGORY_VEHICLE_ID = "vehicle"
internal const val NEW_SETTINGS_SUBCATEGORY_VEHICLE_GENERAL_ID = "general"
internal const val NEW_SETTINGS_SUBCATEGORY_VEHICLE_SEATS_ID = "seats"
internal const val NEW_SETTINGS_SUBCATEGORY_VEHICLE_TIRES_ID = "tires"
internal const val NEW_SETTINGS_CATEGORY_CAR_MODEL_ID = "car_model"
internal const val NEW_SETTINGS_CATEGORY_ADAS_ZONE_ID = "adas_zone"
internal const val NEW_SETTINGS_SUBCATEGORY_ADAS_ZONE_GENERAL_ID = "general"
internal const val NEW_SETTINGS_SUBCATEGORY_ADAS_ZONE_PANELS_ID = "panels"
internal const val NEW_SETTINGS_SUBCATEGORY_ADAS_ZONE_WIDGETS_ID = "widgets"
internal const val NEW_SETTINGS_SUBCATEGORY_ADAS_ZONE_TIRES_ID = "tires"
internal const val NEW_SETTINGS_SUBCATEGORY_ADAS_ZONE_PANEL_BUILDER_ID = "panel_builder"
internal const val NEW_SETTINGS_CATEGORY_CAMERAS_ID = "cameras"
internal const val NEW_SETTINGS_SUBCATEGORY_CAMERAS_GENERAL_ID = "general"
internal const val NEW_SETTINGS_SUBCATEGORY_CAMERAS_SIDE_ID = "side"
internal const val NEW_SETTINGS_CATEGORY_SYSTEM_ID = "system"
internal const val NEW_SETTINGS_CATEGORY_CONNECTIVITY_ID = "connectivity"
internal const val NEW_SETTINGS_CATEGORY_SERVICE_ID = "service"
internal const val NEW_SETTINGS_CATEGORY_PROFILES_ID = "profiles"
internal const val NEW_SETTINGS_SUBCATEGORY_SERVICE_EXPERIMENTAL_ID = "experimental"
internal const val NEW_SETTINGS_SUBCATEGORY_SERVICE_SIMULATION_ID = "simulation"
internal const val NEW_SETTINGS_SUBCATEGORY_SERVICE_LEGACY_ID = "legacy"
internal const val NEW_SETTINGS_SERVICE_UNLOCK_TAPS = 5
private const val NEW_SETTINGS_CATEGORY_DRAG_HOLD_MS = 1000L

internal fun newSettingsProfileSubcategoryId(index: Int): String = "profile_$index"

private fun newSettingsProfileTitleRes(index: Int): Int = when (index) {
    1 -> R.string.new_settings_sub_profile_1
    2 -> R.string.new_settings_sub_profile_2
    3 -> R.string.new_settings_sub_profile_3
    4 -> R.string.new_settings_sub_profile_4
    5 -> R.string.new_settings_sub_profile_5
    else -> R.string.new_settings_sub_profile_6
}

internal fun shouldUnlockNewSettingsService(tapCount: Int): Boolean =
    tapCount >= NEW_SETTINGS_SERVICE_UNLOCK_TAPS

internal fun filterVisibleNewSettingsCategoryIds(
    categoryIds: List<String>,
    serviceUnlocked: Boolean,
): List<String> = if (serviceUnlocked) {
    categoryIds
} else {
    categoryIds.filter { it != NEW_SETTINGS_CATEGORY_SERVICE_ID }
}

internal fun resolveInitialNewSettingsCategoryId(
    orderedCategoryIds: List<String>,
    serviceUnlocked: Boolean,
): String = filterVisibleNewSettingsCategoryIds(orderedCategoryIds, serviceUnlocked)
    .firstOrNull()
    ?: NEW_SETTINGS_CATEGORY_FAVORITES_ID

internal data class NewSettingsInitialSelection(
    val categoryId: String,
    val tabIndex: Int,
)

internal fun resolveInitialNewSettingsSelection(
    savedCategoryId: String?,
    savedSubcategoryId: String?,
    orderedCategoryIds: List<String>,
    categoriesById: Map<String, NewSettingsCategory>,
    serviceUnlocked: Boolean,
): NewSettingsInitialSelection {
    val visibleIds = filterVisibleNewSettingsCategoryIds(orderedCategoryIds, serviceUnlocked)
    val resolvedCategoryId = if (!savedCategoryId.isNullOrBlank() &&
        savedCategoryId in visibleIds &&
        savedCategoryId in categoriesById
    ) {
        savedCategoryId
    } else {
        resolveInitialNewSettingsCategoryId(orderedCategoryIds, serviceUnlocked)
    }
    val subcategories = categoriesById[resolvedCategoryId]?.subcategories.orEmpty()
    val tabIndex = if (subcategories.isEmpty() || savedSubcategoryId.isNullOrBlank()) {
        0
    } else {
        subcategories.indexOfFirst { it.id == savedSubcategoryId }.let { idx ->
            if (idx >= 0) idx else 0
        }
    }
    return NewSettingsInitialSelection(
        categoryId = resolvedCategoryId,
        tabIndex = tabIndex,
    )
}

/**
 * Data structure representing a tab subsection in the new settings UI.
 */
data class NewSettingsSubcategory(
    val id: String,
    @param:StringRes val titleRes: Int,
    @param:StringRes val descriptionRes: Int,
    @param:StringRes val headerTitleRes: Int = titleRes,
)

/**
 * Data structure representing a main category (left sidebar menu item).
 */
data class NewSettingsCategory(
    val id: String,
    @param:StringRes val titleRes: Int,
    val iconRes: Int? = null,
    val iconVector: ImageVector? = null,
    val subcategories: List<NewSettingsSubcategory> = emptyList(),
    @param:StringRes val descriptionRes: Int? = null,
)

internal val NEW_SETTINGS_CATEGORIES = listOf(
    NewSettingsCategory(
        id = NEW_SETTINGS_CATEGORY_FAVORITES_ID,
        titleRes = R.string.new_settings_category_favorites,
        iconVector = Icons.Filled.Star,
        subcategories = emptyList(),
        descriptionRes = R.string.new_settings_favorites_description,
    ),
    NewSettingsCategory(
        id = NEW_SETTINGS_CATEGORY_LAUNCHER_ID,
        titleRes = R.string.new_settings_category_launcher,
        iconRes = R.drawable.ic_tab_main_screen_settings,
        subcategories = listOf(
            NewSettingsSubcategory(
                id = NEW_SETTINGS_SUBCATEGORY_LAUNCHER_GENERAL_ID,
                titleRes = R.string.new_settings_sub_launcher_general,
                descriptionRes = R.string.new_settings_launcher_general_desc,
                headerTitleRes = R.string.new_settings_launcher_general_title,
            ),
            NewSettingsSubcategory(
                id = NEW_SETTINGS_SUBCATEGORY_LAUNCHER_THEME_ID,
                titleRes = R.string.new_settings_sub_launcher_theme,
                descriptionRes = R.string.new_settings_launcher_theme_desc,
                headerTitleRes = R.string.new_settings_launcher_theme_title,
            ),
            NewSettingsSubcategory(
                id = NEW_SETTINGS_SUBCATEGORY_LAUNCHER_WIDGETS_ID,
                titleRes = R.string.new_settings_sub_launcher_widgets,
                descriptionRes = R.string.new_settings_launcher_widgets_desc,
                headerTitleRes = R.string.new_settings_launcher_widgets_title,
            ),
        ),
    ),
    NewSettingsCategory(
        id = NEW_SETTINGS_CATEGORY_AUTOMATIONS_ID,
        titleRes = R.string.new_settings_category_automations,
        iconRes = R.drawable.ic_widget_hvac_auto,
        descriptionRes = R.string.new_settings_category_automations_desc,
    ),
    NewSettingsCategory(
        id = NEW_SETTINGS_CATEGORY_ASSISTANT_ID,
        titleRes = R.string.new_settings_category_assistant,
        iconRes = R.drawable.ic_widget_assistant_mic,
        descriptionRes = R.string.new_settings_category_assistant_desc,
        subcategories = listOf(
            NewSettingsSubcategory(
                id = NEW_SETTINGS_SUBCATEGORY_ASSISTANT_GENERAL_ID,
                titleRes = R.string.new_settings_sub_assistant_general,
                descriptionRes = R.string.new_settings_category_assistant_desc,
                headerTitleRes = R.string.new_settings_category_assistant,
            ),
            NewSettingsSubcategory(
                id = NEW_SETTINGS_SUBCATEGORY_ASSISTANT_ONLINE_ID,
                titleRes = R.string.new_settings_sub_assistant_online,
                descriptionRes = R.string.assistant_online_tab_desc,
                headerTitleRes = R.string.new_settings_sub_assistant_online,
            ),
            NewSettingsSubcategory(
                id = NEW_SETTINGS_SUBCATEGORY_ASSISTANT_NOTIFICATIONS_ID,
                titleRes = R.string.new_settings_sub_assistant_notifications,
                descriptionRes = R.string.assistant_notifications_tab_desc,
                headerTitleRes = R.string.new_settings_sub_assistant_notifications,
            ),
            NewSettingsSubcategory(
                id = NEW_SETTINGS_SUBCATEGORY_ASSISTANT_TRAINING_ID,
                titleRes = R.string.new_settings_sub_assistant_training,
                descriptionRes = R.string.assistant_training_tab_desc,
                headerTitleRes = R.string.new_settings_sub_assistant_training,
            ),
        ),
    ),
    NewSettingsCategory(
        id = NEW_SETTINGS_CATEGORY_CONTACTS_ID,
        titleRes = R.string.new_settings_category_contacts,
        iconRes = R.drawable.ic_widget_phone,
        subcategories = listOf(
            NewSettingsSubcategory(
                id = NEW_SETTINGS_SUBCATEGORY_CONTACTS_DESTINATIONS_ID,
                titleRes = R.string.new_settings_sub_contacts_destinations,
                descriptionRes = R.string.new_settings_contacts_destinations_desc,
                headerTitleRes = R.string.new_settings_contacts_destinations_title,
            ),
            NewSettingsSubcategory(
                id = NEW_SETTINGS_SUBCATEGORY_CONTACTS_PHONES_ID,
                titleRes = R.string.new_settings_sub_contacts_phones,
                descriptionRes = R.string.new_settings_contacts_phones_desc,
                headerTitleRes = R.string.new_settings_contacts_phones_title,
            ),
            NewSettingsSubcategory(
                id = NEW_SETTINGS_SUBCATEGORY_CONTACTS_PHONE_BOOK_ID,
                titleRes = R.string.new_settings_sub_contacts_phone_book,
                descriptionRes = R.string.new_settings_contacts_phone_book_desc,
                headerTitleRes = R.string.new_settings_contacts_phone_book_title,
            ),
        ),
    ),
    NewSettingsCategory(
        id = NEW_SETTINGS_CATEGORY_VEHICLE_ID,
        titleRes = R.string.new_settings_category_vehicle,
        iconRes = R.drawable.ic_widget_settings_car,
        subcategories = listOf(
            NewSettingsSubcategory(
                NEW_SETTINGS_SUBCATEGORY_VEHICLE_GENERAL_ID,
                R.string.new_settings_sub_vehicle_general,
                R.string.new_settings_sub_vehicle_general_desc,
            ),
            NewSettingsSubcategory(
                id = NEW_SETTINGS_SUBCATEGORY_VEHICLE_SEATS_ID,
                titleRes = R.string.new_settings_sub_vehicle_seats,
                descriptionRes = R.string.new_settings_sub_vehicle_seats_desc,
            ),
            NewSettingsSubcategory(
                id = NEW_SETTINGS_SUBCATEGORY_VEHICLE_TIRES_ID,
                titleRes = R.string.new_settings_sub_vehicle_tires,
                descriptionRes = R.string.new_settings_vehicle_tires_desc,
                headerTitleRes = R.string.new_settings_vehicle_tires_title,
            ),
            NewSettingsSubcategory(
                id = NEW_SETTINGS_SUBCATEGORY_VEHICLE_AUDIO_ID,
                titleRes = R.string.car_settings_audio_section_title,
                descriptionRes = R.string.new_settings_sub_vehicle_audio_desc,
            ),
            NewSettingsSubcategory(
                id = NEW_SETTINGS_SUBCATEGORY_VEHICLE_CHASSIS_ID,
                titleRes = R.string.car_settings_chassis_section_title,
                descriptionRes = R.string.new_settings_sub_vehicle_chassis_desc,
            ),
            NewSettingsSubcategory(
                id = NEW_SETTINGS_SUBCATEGORY_VEHICLE_DRIVER_ASSIST_ID,
                titleRes = R.string.car_settings_driver_assist_section_title,
                descriptionRes = R.string.new_settings_sub_vehicle_driver_assist_desc,
            ),
            NewSettingsSubcategory(
                id = NEW_SETTINGS_SUBCATEGORY_VEHICLE_LOCKS_ID,
                titleRes = R.string.car_settings_locks_section_title,
                descriptionRes = R.string.new_settings_sub_vehicle_locks_desc,
            ),
            NewSettingsSubcategory(
                id = NEW_SETTINGS_SUBCATEGORY_VEHICLE_LIGHTS_ID,
                titleRes = R.string.car_settings_lights_section_title,
                descriptionRes = R.string.new_settings_sub_vehicle_lights_desc,
            ),
            NewSettingsSubcategory(
                id = NEW_SETTINGS_SUBCATEGORY_VEHICLE_AMBIENT_LIGHT_ID,
                titleRes = R.string.car_settings_ambient_section_title,
                descriptionRes = R.string.new_settings_sub_vehicle_ambient_light_desc,
            ),
            NewSettingsSubcategory(
                id = NEW_SETTINGS_SUBCATEGORY_VEHICLE_WIPERS_MIRRORS_ID,
                titleRes = R.string.car_settings_wipers_mirrors_section_title,
                descriptionRes = R.string.new_settings_sub_vehicle_wipers_mirrors_desc,
            ),
            NewSettingsSubcategory(
                id = NEW_SETTINGS_SUBCATEGORY_VEHICLE_WINDOWS_ID,
                titleRes = R.string.car_settings_windows_section_title,
                descriptionRes = R.string.new_settings_sub_vehicle_windows_desc,
            ),
            NewSettingsSubcategory(
                id = NEW_SETTINGS_SUBCATEGORY_VEHICLE_CLIMATE_ID,
                titleRes = R.string.car_settings_climate_section_title,
                descriptionRes = R.string.new_settings_sub_vehicle_climate_desc,
            ),
            NewSettingsSubcategory(
                id = NEW_SETTINGS_SUBCATEGORY_VEHICLE_SCREENS_ID,
                titleRes = R.string.car_settings_hud_section_title,
                descriptionRes = R.string.new_settings_sub_vehicle_screens_desc,
            ),
        ),
    ),
    NewSettingsCategory(
        id = NEW_SETTINGS_CATEGORY_CAR_MODEL_ID,
        titleRes = R.string.new_settings_category_car_model,
        iconRes = R.drawable.ic_settings_car_model,
        subcategories = emptyList(),
    ),
    NewSettingsCategory(
        id = NEW_SETTINGS_CATEGORY_PROFILES_ID,
        titleRes = R.string.new_settings_category_profiles,
        iconRes = R.drawable.ic_seat_memory_profile,
        subcategories = (1..LAUNCHER_PROFILE_COUNT).map { index ->
            NewSettingsSubcategory(
                id = newSettingsProfileSubcategoryId(index),
                titleRes = newSettingsProfileTitleRes(index),
                descriptionRes = R.string.new_settings_profiles_desc,
                headerTitleRes = newSettingsProfileTitleRes(index),
            )
        },
    ),
    NewSettingsCategory(
        id = NEW_SETTINGS_CATEGORY_ADAS_ZONE_ID,
        titleRes = R.string.launcher_vs_section_cruise,
        iconRes = R.drawable.ic_settings_adas_zone,
        subcategories = listOf(
            NewSettingsSubcategory(
                NEW_SETTINGS_SUBCATEGORY_ADAS_ZONE_GENERAL_ID,
                R.string.new_settings_sub_adas_zone_general,
                R.string.new_settings_sub_adas_zone_general_desc,
            ),
            NewSettingsSubcategory(
                NEW_SETTINGS_SUBCATEGORY_ADAS_ZONE_PANELS_ID,
                R.string.new_settings_sub_adas_zone_panels,
                R.string.new_settings_sub_adas_zone_panels_desc,
            ),
            NewSettingsSubcategory(
                NEW_SETTINGS_SUBCATEGORY_ADAS_ZONE_WIDGETS_ID,
                R.string.new_settings_sub_adas_zone_widgets,
                R.string.new_settings_sub_adas_zone_widgets_desc,
            ),
            NewSettingsSubcategory(
                id = NEW_SETTINGS_SUBCATEGORY_ADAS_ZONE_TIRES_ID,
                titleRes = R.string.new_settings_sub_adas_zone_tires,
                descriptionRes = R.string.new_settings_adas_zone_tires_desc,
                headerTitleRes = R.string.new_settings_adas_zone_tires_title,
            ),
            NewSettingsSubcategory(
                id = NEW_SETTINGS_SUBCATEGORY_ADAS_ZONE_PANEL_BUILDER_ID,
                titleRes = R.string.new_settings_sub_adas_zone_panel_builder,
                descriptionRes = R.string.new_settings_sub_adas_zone_panel_builder_desc,
                headerTitleRes = R.string.new_settings_sub_adas_zone_panel_builder,
            ),
        ),
    ),
    NewSettingsCategory(
        id = NEW_SETTINGS_CATEGORY_CAMERAS_ID,
        titleRes = R.string.new_settings_category_cameras,
        iconRes = R.drawable.ic_launcher_avm,
        subcategories = listOf(
            NewSettingsSubcategory(
                id = NEW_SETTINGS_SUBCATEGORY_CAMERAS_GENERAL_ID,
                titleRes = R.string.new_settings_sub_cameras_general,
                descriptionRes = R.string.new_settings_cameras_general_desc,
                headerTitleRes = R.string.new_settings_cameras_general_title,
            ),
            NewSettingsSubcategory(
                id = NEW_SETTINGS_SUBCATEGORY_CAMERAS_SIDE_ID,
                titleRes = R.string.new_settings_sub_cameras_side,
                descriptionRes = R.string.new_settings_cameras_side_desc,
                headerTitleRes = R.string.new_settings_cameras_side_title,
            ),
        ),
    ),
    NewSettingsCategory(
        id = NEW_SETTINGS_CATEGORY_CONNECTIVITY_ID,
        titleRes = R.string.new_settings_category_connectivity,
        iconRes = R.drawable.ic_settings_connectivity,
        subcategories = emptyList(),
        descriptionRes = R.string.new_settings_connectivity_description,
    ),
    NewSettingsCategory(
        id = NEW_SETTINGS_CATEGORY_SYSTEM_ID,
        titleRes = R.string.new_settings_category_system,
        iconRes = R.drawable.ic_settings_sliders,
        subcategories = emptyList(),
        descriptionRes = R.string.launcher_vs_section_system_sub,
    ),
    NewSettingsCategory(
        id = NEW_SETTINGS_CATEGORY_SERVICE_ID,
        titleRes = R.string.new_settings_category_service,
        iconVector = Icons.Filled.Build,
        subcategories = listOf(
            NewSettingsSubcategory(
                NEW_SETTINGS_SUBCATEGORY_SERVICE_EXPERIMENTAL_ID,
                R.string.launcher_vs_section_experimental,
                R.string.launcher_vs_section_experimental_sub,
            ),
            NewSettingsSubcategory(
                NEW_SETTINGS_SUBCATEGORY_SERVICE_SIMULATION_ID,
                R.string.launcher_vs_section_simulation,
                R.string.launcher_vs_section_simulation_sub,
            ),
            NewSettingsSubcategory(
                NEW_SETTINGS_SUBCATEGORY_SERVICE_LEGACY_ID,
                R.string.new_settings_sub_service_legacy,
                R.string.new_settings_sub_service_legacy_desc,
            ),
        ),
    ),
)

internal fun newSettingsVehicleSubcategoryIds(): List<String> =
    NEW_SETTINGS_CATEGORIES
        .firstOrNull { it.id == NEW_SETTINGS_CATEGORY_VEHICLE_ID }
        ?.subcategories
        ?.map { it.id }
        .orEmpty()

private enum class PrototypeControlKind {
    TOGGLE_1,
    TOGGLE_2,
    MODE_VALUE,
}

private data class PrototypeSettingDescriptor(
    val id: String,
    @param:StringRes val categoryTitleRes: Int,
    @param:StringRes val subcategoryTitleRes: Int,
    val kind: PrototypeControlKind,
)

private fun prototypeSettingId(
    categoryId: String,
    subcategoryId: String,
    kind: PrototypeControlKind,
): String = "proto_${categoryId}_${subcategoryId}_${kind.name.lowercase()}"

private fun buildPrototypeRegistry(): Map<String, PrototypeSettingDescriptor> = buildMap {
    NEW_SETTINGS_CATEGORIES.forEach { category ->
        if (category.id == NEW_SETTINGS_CATEGORY_SERVICE_ID) return@forEach
        if (category.id == NEW_SETTINGS_CATEGORY_LAUNCHER_ID) return@forEach
        if (category.id == NEW_SETTINGS_CATEGORY_CONTACTS_ID) return@forEach
        if (category.id == NEW_SETTINGS_CATEGORY_VEHICLE_ID) return@forEach
        if (category.id == NEW_SETTINGS_CATEGORY_ADAS_ZONE_ID) return@forEach
        if (category.id == NEW_SETTINGS_CATEGORY_CAMERAS_ID) return@forEach
        if (category.id == NEW_SETTINGS_CATEGORY_PROFILES_ID) return@forEach
        category.subcategories.forEach { subcategory ->
            PrototypeControlKind.entries.forEach { kind ->
                val id = prototypeSettingId(category.id, subcategory.id, kind)
                put(
                    id,
                    PrototypeSettingDescriptor(
                        id = id,
                        categoryTitleRes = category.titleRes,
                        subcategoryTitleRes = subcategory.titleRes,
                        kind = kind,
                    ),
                )
            }
        }
    }
}

private val PROTOTYPE_SETTINGS_BY_ID = buildPrototypeRegistry()

@Composable
internal fun LauncherNewSettingsCardContainer(
    floatingUiEnabled: Boolean,
    cardBorderEnabled: Boolean,
    adasPanelVisible: Boolean,
    ambilightState: LauncherAmbilightUiState,
    modifier: Modifier = Modifier,
    windowOffsetPx: IntOffset = IntOffset.Zero,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val isDarkTheme = LauncherThemeState.darkTheme
    val transparencyRevision by LauncherAppConfigStore.floatingUiPanelTransparencyRevisionFlow
        .collectAsStateWithLifecycle()
    val backdropTokens = remember(context, isDarkTheme, floatingUiEnabled, transparencyRevision) {
        resolveNewSettingsBackdropTokens(
            floatingUiEnabled = floatingUiEnabled,
            panelTransparencyPercent = LauncherAppConfigStore.floatingUiPanelTransparency(context, isDarkTheme),
        )
    }
    val vdPadding = resolveFloatingVdPadding(
        floatingUiEnabled = floatingUiEnabled,
        mode = VirtualDisplayLayoutMode.EMBEDDED,
        adasPanelVisible = adasPanelVisible,
    )
    val floatingCornerRadiusRevision by LauncherAppConfigStore.floatingUiCornerRadiusRevisionFlow
        .collectAsStateWithLifecycle()
    val floatingCornerRadiusDp = remember(context, floatingCornerRadiusRevision) {
        LauncherAppConfigStore.floatingUiCornerRadiusDp(context)
    }
    val cornerRadius = if (floatingUiEnabled) floatingCornerRadiusDp.dp else 0.dp
    val innerCornerRadiusOffsetDp = remember(
        floatingUiEnabled,
        floatingCornerRadiusDp,
    ) {
        resolveFloatingInnerCornerRadiusOffsetDp(
            floatingUiEnabled = floatingUiEnabled,
            windowCornerRadiusDp = floatingCornerRadiusDp,
        )
    }
    var cardBounds by remember { mutableStateOf<Rect?>(null) }

    Box(
        modifier = modifier.padding(
            start = vdPadding.startDp,
            top = vdPadding.topDp,
            end = vdPadding.endDp,
            bottom = vdPadding.bottomDp,
        ),
    ) {
        val innerModifier = if (floatingUiEnabled) {
            Modifier
                .fillMaxSize()
                .onGloballyPositioned { coordinates ->
                    val localRect = coordinates.boundsInWindow()
                    cardBounds = if (windowOffsetPx == IntOffset.Zero) {
                        localRect
                    } else {
                        localRect.translate(
                            windowOffsetPx.x.toFloat(),
                            windowOffsetPx.y.toFloat(),
                        )
                    }
                }
                .floatingCardDecoration(
                    isDarkTheme = isDarkTheme,
                    cardBackgroundColor = Color.Transparent,
                    borderEnabled = cardBorderEnabled,
                    cornerRadius = cornerRadius,
                )
                .clip(RoundedCornerShape(cornerRadius))
                .drawBehind {
                    ambilightState.observeBlurRevisionForDraw()
                    drawFloatingFrostedGlassBackground(
                        blurBitmap = ambilightState.fullScreenBlurBitmapState.value,
                        backdropAlpha = ambilightState.floatingBackdropAlphaState.floatValue,
                        baseColor = NewSettingsDesign.BackgroundColor,
                        isDarkTheme = isDarkTheme,
                        panelBounds = cardBounds,
                        screenBounds = ambilightState.screenBoundsState.value,
                        targetSurfaceAlpha = backdropTokens.panelSurfaceAlpha,
                    )
                }
        } else {
            Modifier
                .fillMaxSize()
                .background(NewSettingsDesign.BackgroundColor)
        }

        Box(modifier = innerModifier) {
            CompositionLocalProvider(
                LocalNewSettingsBackdropTokens provides backdropTokens,
                LocalFloatingInnerCornerRadiusOffsetDp provides innerCornerRadiusOffsetDp,
            ) {
                content()
            }
        }
    }
}

/**
 * New settings screen layout inside the desktop icon zone (right panel) or
 * hosted in [LauncherNewSettingsOverlayWindow] in Virtual Display mode.
 * Uses [NewSettingsDesign] tokens (-10% scale across layout and typography).
 */
@Composable
fun LauncherNewSettingsScreen(
    canViewModel: CanDataViewModel,
    tboxViewModel: TboxViewModel,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    applyBackground: Boolean = true,
) {
    val context = LocalContext.current
    val categoriesById = remember { NEW_SETTINGS_CATEGORIES.associateBy { it.id } }
    val defaultCategoryIds = remember { NEW_SETTINGS_CATEGORIES.map { it.id } }

    val categoryOrderRevision by LauncherAppConfigStore.newSettingsCategoryOrderRevisionFlow
        .collectAsStateWithLifecycle()
    val savedCategoryOrder = remember(context, categoryOrderRevision) {
        LauncherAppConfigStore.newSettingsCategoryOrder(context)
    }
    val resolvedCategoryIds = remember(savedCategoryOrder) {
        resolveNewSettingsCategoryOrder(savedCategoryOrder, defaultCategoryIds)
    }

    val favoritesRevision by LauncherAppConfigStore.newSettingsFavoritesRevisionFlow
        .collectAsStateWithLifecycle()
    val favoriteIds = remember(context, favoritesRevision) {
        LauncherAppConfigStore.newSettingsFavorites(context)
    }
    val favoriteController = remember(context, favoriteIds) {
        NewSettingsFavoriteController(
            favoriteIds = favoriteIds.toSet(),
            onToggleFavorite = { settingId ->
                LauncherAppConfigStore.toggleNewSettingsFavorite(context, settingId)
            },
        )
    }

    val floatingUiRevision by LauncherAppConfigStore.experimentalFloatingUiRevisionFlow
        .collectAsStateWithLifecycle()
    val transparencyRevision by LauncherAppConfigStore.floatingUiPanelTransparencyRevisionFlow
        .collectAsStateWithLifecycle()
    val floatingCornerRadiusRevision by LauncherAppConfigStore.floatingUiCornerRadiusRevisionFlow
        .collectAsStateWithLifecycle()
    val isDarkTheme = LauncherThemeState.darkTheme
    val backdropTokens = remember(context, isDarkTheme, floatingUiRevision, transparencyRevision) {
        resolveNewSettingsBackdropTokens(
            floatingUiEnabled = LauncherAppConfigStore.experimentalFloatingUi(context),
            panelTransparencyPercent = LauncherAppConfigStore.floatingUiPanelTransparency(context, isDarkTheme),
        )
    }
    val innerCornerRadiusOffsetDp = remember(
        context,
        backdropTokens.floatingUiEnabled,
        floatingCornerRadiusRevision,
    ) {
        resolveFloatingInnerCornerRadiusOffsetDp(
            floatingUiEnabled = backdropTokens.floatingUiEnabled,
            windowCornerRadiusDp = LauncherAppConfigStore.floatingUiCornerRadiusDp(context),
        )
    }
    val ambilightState = LocalLauncherAmbilightState.current
    var standaloneBounds by remember { mutableStateOf<Rect?>(null) }

    val prototypeToggles = remember { mutableStateMapOf<String, Boolean>() }

    var serviceUnlockTapCount by remember { mutableIntStateOf(0) }
    var serviceUnlocked by remember {
        mutableStateOf(LauncherDevVehicleState.simulateEnabled)
    }

    val initialSelection = remember {
        resolveInitialNewSettingsSelection(
            savedCategoryId = LauncherAppConfigStore.newSettingsLastCategoryId(context),
            savedSubcategoryId = LauncherAppConfigStore.newSettingsLastSubcategoryId(context),
            orderedCategoryIds = resolvedCategoryIds,
            categoriesById = categoriesById,
            serviceUnlocked = serviceUnlocked,
        )
    }
    var selectedCategoryId by rememberSaveable { mutableStateOf(initialSelection.categoryId) }
    val effectiveSelectedCategoryId = if (
        (selectedCategoryId == NEW_SETTINGS_CATEGORY_SERVICE_ID) && !serviceUnlocked
    ) {
        initialSelection.categoryId
    } else {
        selectedCategoryId
    }
    var selectedTabIndex by rememberSaveable { mutableIntStateOf(initialSelection.tabIndex) }
    val pendingNavVersion by LauncherNewSettingsNavigationState.pendingNavVersionFlow
        .collectAsStateWithLifecycle()
    LaunchedEffect(pendingNavVersion) {
        val pending = LauncherNewSettingsNavigationState.consumePendingNavigation()
        if (pending != null) {
            val (targetCatId, targetSubId) = pending
            if (targetCatId in categoriesById) {
                selectedCategoryId = targetCatId
                val subs = categoriesById[targetCatId]?.subcategories.orEmpty()
                val idx = if (targetSubId != null) subs.indexOfFirst { it.id == targetSubId } else 0
                selectedTabIndex = idx.coerceAtLeast(0)
            }
        }
    }
    val profiles = rememberLauncherProfiles()
    val activeProfileIndex = rememberActiveLauncherProfileIndex()

    val currentCategory = categoriesById[effectiveSelectedCategoryId]
        ?: categoriesById[resolvedCategoryIds.firstOrNull()]
        ?: NEW_SETTINGS_CATEGORIES.first()
    val currentSubcategories = currentCategory.subcategories
    val validTabIndex = selectedTabIndex.coerceIn(0, (currentSubcategories.size - 1).coerceAtLeast(0))
    val activeSubcategoryId = currentSubcategories.getOrNull(validTabIndex)?.id

    LaunchedEffect(currentCategory.id, activeSubcategoryId) {
        LauncherAppConfigStore.setNewSettingsLastSelection(
            context = context,
            categoryId = currentCategory.id,
            subcategoryId = activeSubcategoryId,
        )
        val isAssistantTrainingTab =
            currentCategory.id == NEW_SETTINGS_CATEGORY_ASSISTANT_ID &&
                activeSubcategoryId == NEW_SETTINGS_SUBCATEGORY_ASSISTANT_TRAINING_ID
        if (!isAssistantTrainingTab && vad.dashing.tbox.assistant.AssistantTrainingRecorder.isRecording) {
            vad.dashing.tbox.assistant.AssistantTrainingRecorder.record(
                vad.dashing.tbox.assistant.LearnedAction.OpenSettings(
                    categoryId = currentCategory.id,
                    subcategoryId = activeSubcategoryId,
                ),
            )
        }
    }

    val needCarSettingsCan = (
        currentCategory.id == NEW_SETTINGS_CATEGORY_VEHICLE_ID &&
            activeSubcategoryId in VEHICLE_CAR_SETTINGS_SUBCATEGORY_IDS
        ) || (
        currentCategory.id == NEW_SETTINGS_CATEGORY_FAVORITES_ID &&
            carSettingsFavoritesNeedCan(favoriteIds)
        )
    LaunchedEffect(needCarSettingsCan) {
        if (needCarSettingsCan) {
            UniversalCanRepository.setSourceSignals(
                CAR_SETTINGS_MB_CAN_SOURCE_ID,
                carSettingsAllVehicleMbCanSignals(),
            )
        } else {
            UniversalCanRepository.enqueueClearSource(CAR_SETTINGS_MB_CAN_SOURCE_ID)
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            UniversalCanRepository.enqueueClearSource(CAR_SETTINGS_MB_CAN_SOURCE_ID)
        }
    }
    LaunchedEffect(currentCategory.id, activeSubcategoryId, needCarSettingsCan) {
        if (!needCarSettingsCan) return@LaunchedEffect
        val signalsToRefresh = when {
            currentCategory.id == NEW_SETTINGS_CATEGORY_VEHICLE_ID && activeSubcategoryId != null ->
                signalsForVehicleCarSettingsSubcategory(activeSubcategoryId)
            currentCategory.id == NEW_SETTINGS_CATEGORY_FAVORITES_ID ->
                carSettingsAllVehicleMbCanSignals()
            else -> emptySet()
        }
        if (signalsToRefresh.isNotEmpty()) {
            UniversalCanRepository.refreshSignalsNow(signalsToRefresh)
        }
    }

    val needPlatformAudio = (
        currentCategory.id == NEW_SETTINGS_CATEGORY_VEHICLE_ID &&
            activeSubcategoryId == NEW_SETTINGS_SUBCATEGORY_VEHICLE_AUDIO_ID
        ) || (
        currentCategory.id == NEW_SETTINGS_CATEGORY_FAVORITES_ID &&
            carSettingsFavoritesNeedPlatformAudio(favoriteIds)
        )
    DisposableEffect(needPlatformAudio, context) {
        if (needPlatformAudio) {
            PlatformAudioRepository.startObserving(context)
        }
        onDispose {
            if (needPlatformAudio) {
                PlatformAudioRepository.stopObserving()
            }
        }
    }

    val needHuScreens = (
        currentCategory.id == NEW_SETTINGS_CATEGORY_VEHICLE_ID &&
            activeSubcategoryId == NEW_SETTINGS_SUBCATEGORY_VEHICLE_SCREENS_ID
        ) || (
        currentCategory.id == NEW_SETTINGS_CATEGORY_FAVORITES_ID &&
            carSettingsFavoritesNeedHuScreens(favoriteIds)
        )
    DisposableEffect(needHuScreens, context) {
        if (needHuScreens) {
            HeadUnitBrightnessRepository.startObserving(context)
            HeadUnitDayNightRepository.startObserving(context)
        }
        onDispose {
            if (needHuScreens) {
                HeadUnitBrightnessRepository.stopObserving(context)
                HeadUnitDayNightRepository.stopObserving(context)
            }
        }
    }

    var showRestoreBackupDialog by remember { mutableStateOf(false) }
    var showRestoredRebootDialog by remember { mutableStateOf(false) }
    val dialogPortalHost = remember { LauncherDialogPortalHostState() }

    CompositionLocalProvider(
        LocalNewSettingsFavoriteController provides favoriteController,
        LocalNewSettingsBackdropTokens provides backdropTokens,
        LocalFloatingInnerCornerRadiusOffsetDp provides innerCornerRadiusOffsetDp,
        LocalLauncherDialogPortalHost provides dialogPortalHost,
    ) {
        Box(modifier = modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .then(
                        if (!applyBackground) {
                            Modifier
                        } else if (backdropTokens.floatingUiEnabled) {
                            Modifier
                                .onGloballyPositioned { coordinates ->
                                    standaloneBounds = coordinates.boundsInWindow()
                                }
                                .drawBehind {
                                    ambilightState.observeBlurRevisionForDraw()
                                    drawFloatingFrostedGlassBackground(
                                        blurBitmap = ambilightState.fullScreenBlurBitmapState.value,
                                        backdropAlpha = ambilightState.floatingBackdropAlphaState.floatValue,
                                        baseColor = NewSettingsDesign.BackgroundColor,
                                        isDarkTheme = isDarkTheme,
                                        panelBounds = standaloneBounds,
                                        screenBounds = ambilightState.screenBoundsState.value,
                                        targetSurfaceAlpha = backdropTokens.panelSurfaceAlpha,
                                    )
                                }
                        } else {
                            Modifier.background(NewSettingsDesign.BackgroundColor)
                        },
                    )
                    .padding(
                        horizontal = NewSettingsDesign.ScreenPaddingHorizontal,
                        vertical = NewSettingsDesign.ScreenPaddingVertical,
                    ),
            ) {
            // --- Header: Close circle button + Title + Version + Subcategory Tabs ---
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(NewSettingsDesign.WorkspaceColumnGap),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier.widthIn(min = NewSettingsDesign.SidebarWidth),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(NewSettingsDesign.HeaderSpacing),
                ) {
                    Box(
                        modifier = Modifier
                            .size(NewSettingsDesign.CloseButtonSize)
                            .clip(CircleShape)
                            .background(NewSettingsDesign.resolvedSurfaceColor())
                            .clickable(onClick = rememberWrappedOnClick(onClose)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Filled.Close,
                            contentDescription = stringResource(R.string.action_close),
                            tint = NewSettingsDesign.TextPrimaryColor,
                            modifier = Modifier.size(NewSettingsDesign.CloseIconSize),
                        )
                    }
                    Text(
                        text = stringResource(R.string.action_settings_open),
                        color = NewSettingsDesign.TextPrimaryColor,
                        fontSize = NewSettingsDesign.ScreenTitleSize,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false,
                    )
                    Text(
                        text = "v${BuildConfig.VERSION_NAME.substringBefore('-')}",
                        color = NewSettingsDesign.TextMutedColor,
                        fontSize = NewSettingsDesign.HeaderVersionSize,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                enabled = !serviceUnlocked,
                            ) {
                                serviceUnlockTapCount++
                                if (shouldUnlockNewSettingsService(serviceUnlockTapCount)) {
                                    serviceUnlocked = true
                                    Toast.makeText(
                                        context,
                                        R.string.new_settings_service_unlocked,
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                }
                            }
                            .padding(horizontal = 4.dp, vertical = 6.dp),
                    )
                }

                // --- Top Subcategory Tabs (omitted for tabless categories like Favorites) ---
                if (currentSubcategories.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(NewSettingsDesign.TabsSpacing),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        currentSubcategories.forEachIndexed { tabIndex, subcategory ->
                            val isTabSelected = tabIndex == validTabIndex
                            val wrappedTabClick = rememberWrappedOnClick {
                                selectedTabIndex = tabIndex
                            }
                            val tabTextColor = if (isTabSelected) {
                                NewSettingsDesign.TextPrimaryColor
                            } else {
                                NewSettingsDesign.TextSecondaryColor
                            }
                            val tabFontWeight = if (isTabSelected) {
                                FontWeight.SemiBold
                            } else {
                                FontWeight.Medium
                            }

                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(NewSettingsDesign.TabCornerRadius))
                                    .background(
                                        if (isTabSelected) NewSettingsDesign.SelectedTintColor
                                        else NewSettingsDesign.resolvedSurfaceColor(),
                                    )
                                    .clickable(onClick = wrappedTabClick)
                                    .padding(
                                        horizontal = NewSettingsDesign.TabPaddingHorizontal,
                                        vertical = NewSettingsDesign.TabPaddingVertical,
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                val profile = if (
                                    currentCategory.id == NEW_SETTINGS_CATEGORY_PROFILES_ID
                                ) {
                                    profiles.getOrNull(tabIndex)
                                } else {
                                    null
                                }
                                if (profile != null) {
                                    val isActiveProfile = profile.index == activeProfileIndex
                                    val profileNameColor = if (isActiveProfile) {
                                        NewSettingsDesign.SuccessColor
                                    } else {
                                        tabTextColor
                                    }
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Image(
                                            painter = painterResource(
                                                LauncherProfilesStore.iconResFor(profile.iconIndex)
                                            ),
                                            contentDescription = null,
                                            colorFilter = ColorFilter.tint(tabTextColor),
                                            modifier = Modifier.size(20.dp),
                                        )
                                        Text(
                                            text = resolveProfileShortName(profile.shortName, profile.index),
                                            color = profileNameColor,
                                            fontSize = NewSettingsDesign.TabTitleSize,
                                            fontWeight = tabFontWeight,
                                            maxLines = 1,
                                            softWrap = false,
                                        )
                                        if (profile.index == LAUNCHER_PRIMARY_PROFILE_INDEX) {
                                            Icon(
                                                imageVector = Icons.Filled.Star,
                                                contentDescription = null,
                                                tint = if (isTabSelected) {
                                                    NewSettingsDesign.AccentColor
                                                } else {
                                                    tabTextColor
                                                },
                                                modifier = Modifier.size(16.dp),
                                            )
                                        }
                                    }
                                } else {
                                    Text(
                                        text = stringResource(subcategory.titleRes),
                                        color = tabTextColor,
                                        fontSize = NewSettingsDesign.TabTitleSize,
                                        fontWeight = tabFontWeight,
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                }
                            }
                        }
                    }
                } else {
                    // Keep the top header height identical to categories with subcategory tabs
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .padding(vertical = NewSettingsDesign.TabPaddingVertical),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        Text(
                            text = " ",
                            color = Color.Transparent,
                            fontSize = NewSettingsDesign.TabTitleSize,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }

            // --- Main Workspace: Left Menu + Right Content ---
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = NewSettingsDesign.WorkspaceTopPadding),
                horizontalArrangement = Arrangement.spacedBy(NewSettingsDesign.WorkspaceColumnGap),
            ) {
                // === LEFT: Category Menu ===
                var orderedCategoryIds by remember { mutableStateOf(resolvedCategoryIds) }
                var draggedCategoryId by remember { mutableStateOf<String?>(null) }
                var categoryDragOffsetY by remember { mutableFloatStateOf(0f) }

                LaunchedEffect(resolvedCategoryIds, draggedCategoryId) {
                    if (draggedCategoryId == null) {
                        orderedCategoryIds = resolvedCategoryIds
                    }
                }

                val categoryItemHeights = remember { mutableStateMapOf<String, Int>() }
                val sidebarSpacingPx = with(LocalDensity.current) {
                    NewSettingsDesign.SidebarItemSpacing.toPx()
                }
                val latestOnPersistCategoryOrder by rememberUpdatedState<(List<String>) -> Unit> { newOrder ->
                    LauncherAppConfigStore.setNewSettingsCategoryOrder(context, newOrder)
                }

                Column(
                    modifier = Modifier
                        .width(NewSettingsDesign.SidebarWidth)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(NewSettingsDesign.PanelCornerRadius))
                        .background(NewSettingsDesign.resolvedSurfaceColor())
                        .verticalScroll(rememberScrollState())
                        .padding(NewSettingsDesign.SidebarPadding),
                    verticalArrangement = Arrangement.spacedBy(NewSettingsDesign.SidebarItemSpacing),
                ) {
                    val visibleCategoryIds = remember(orderedCategoryIds, serviceUnlocked) {
                        filterVisibleNewSettingsCategoryIds(orderedCategoryIds, serviceUnlocked)
                    }
                    visibleCategoryIds.forEach { categoryId ->
                        val category = categoriesById[categoryId] ?: return@forEach
                        key(categoryId) {
                            val isSelected = category.id == currentCategory.id
                            val isDragging = draggedCategoryId == category.id
                            val wrappedSelect = rememberWrappedOnClick {
                                if (selectedCategoryId != category.id) {
                                    selectedCategoryId = category.id
                                    selectedTabIndex = 0
                                }
                            }

                            val categoryDragHandleModifier = if (isSelected) {
                                Modifier.pointerInput(category.id) {
                                    awaitEachGesture {
                                        val down = awaitFirstDown(requireUnconsumed = false)
                                        val holdSucceeded = try {
                                            withTimeout(NEW_SETTINGS_CATEGORY_DRAG_HOLD_MS) {
                                                while (true) {
                                                    val event = awaitPointerEvent()
                                                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                                    if (!change.pressed || change.isConsumed) {
                                                        return@withTimeout false
                                                    }
                                                    if ((change.position - down.position).getDistance() > viewConfiguration.touchSlop) {
                                                        return@withTimeout false
                                                    }
                                                }
                                                false
                                            }
                                        } catch (_: PointerEventTimeoutCancellationException) {
                                            true
                                        }
                                        if (!holdSucceeded) return@awaitEachGesture

                                        draggedCategoryId = category.id
                                        categoryDragOffsetY = 0f
                                        try {
                                            while (true) {
                                                val event = awaitPointerEvent()
                                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                                if (!change.pressed) {
                                                    change.consume()
                                                    break
                                                }
                                                val dragAmount = change.positionChange()
                                                if (dragAmount != Offset.Zero) {
                                                    change.consume()
                                                    categoryDragOffsetY += dragAmount.y
                                                    var workingList = orderedCategoryIds
                                                    while (true) {
                                                        val visibleWorking = filterVisibleNewSettingsCategoryIds(
                                                            workingList,
                                                            serviceUnlocked,
                                                        )
                                                        val visibleFromIndex = visibleWorking.indexOf(category.id)
                                                        if (visibleFromIndex < 0) break
                                                        val currentHeight = (categoryItemHeights[category.id] ?: 0).toFloat()
                                                        if ((categoryDragOffsetY > 0f) && (visibleFromIndex < visibleWorking.lastIndex)) {
                                                            val nextId = visibleWorking[visibleFromIndex + 1]
                                                            val stepPx = (categoryItemHeights[nextId] ?: currentHeight.toInt()).toFloat() + sidebarSpacingPx
                                                            if ((stepPx > 0f) && (categoryDragOffsetY > stepPx * 0.5f)) {
                                                                workingList = moveNewSettingsFavoriteId(
                                                                    workingList,
                                                                    workingList.indexOf(category.id),
                                                                    workingList.indexOf(nextId),
                                                                )
                                                                categoryDragOffsetY -= stepPx
                                                                continue
                                                            }
                                                        }
                                                        if ((categoryDragOffsetY < 0f) && (visibleFromIndex > 0)) {
                                                            val prevId = visibleWorking[visibleFromIndex - 1]
                                                            val stepPx = (categoryItemHeights[prevId] ?: currentHeight.toInt()).toFloat() + sidebarSpacingPx
                                                            if ((stepPx > 0f) && (categoryDragOffsetY < -stepPx * 0.5f)) {
                                                                workingList = moveNewSettingsFavoriteId(
                                                                    workingList,
                                                                    workingList.indexOf(category.id),
                                                                    workingList.indexOf(prevId),
                                                                )
                                                                categoryDragOffsetY += stepPx
                                                                continue
                                                            }
                                                        }
                                                        break
                                                    }
                                                    if (workingList != orderedCategoryIds) {
                                                        orderedCategoryIds = workingList
                                                    }
                                                }
                                            }
                                        } finally {
                                            val finalOrder = orderedCategoryIds
                                            draggedCategoryId = null
                                            categoryDragOffsetY = 0f
                                            latestOnPersistCategoryOrder(finalOrder)
                                        }
                                    }
                                }
                            } else {
                                Modifier
                            }

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = NewSettingsDesign.SidebarItemMinHeight)
                                    .onSizeChanged { size ->
                                        categoryItemHeights[category.id] = size.height
                                    }
                                    .zIndex(if (isDragging) 1f else 0f)
                                    .graphicsLayer {
                                        translationY = if (isDragging) categoryDragOffsetY else 0f
                                    }
                                    .clip(RoundedCornerShape(NewSettingsDesign.SidebarItemCornerRadius))
                                    .background(
                                        when {
                                            isDragging -> NewSettingsDesign.AccentColor.copy(alpha = 0.24f)
                                            isSelected -> NewSettingsDesign.SelectedTintColor
                                            else -> Color.Transparent
                                        },
                                    )
                                    .clickable(onClick = wrappedSelect)
                                    .padding(horizontal = NewSettingsDesign.SidebarItemPaddingHorizontal),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                val iconTint = if (isSelected) {
                                    NewSettingsDesign.AccentColor
                                } else {
                                    NewSettingsDesign.TextSecondaryColor
                                }
                                if (category.iconVector != null) {
                                    Icon(
                                        imageVector = category.iconVector,
                                        contentDescription = null,
                                        tint = iconTint,
                                        modifier = Modifier
                                            .padding(vertical = NewSettingsDesign.SidebarItemPaddingVertical)
                                            .size(NewSettingsDesign.SidebarIconSize),
                                    )
                                } else if (category.iconRes != null) {
                                    Image(
                                        painter = painterResource(category.iconRes),
                                        contentDescription = null,
                                        colorFilter = ColorFilter.tint(iconTint),
                                        modifier = Modifier
                                            .padding(vertical = NewSettingsDesign.SidebarItemPaddingVertical)
                                            .size(NewSettingsDesign.SidebarIconSize),
                                    )
                                }

                                Spacer(modifier = Modifier.width(NewSettingsDesign.SidebarItemContentSpacing))

                                Text(
                                    text = stringResource(category.titleRes),
                                    color = if (isSelected) NewSettingsDesign.TextPrimaryColor else NewSettingsDesign.TextSecondaryColor,
                                    fontSize = NewSettingsDesign.CategoryTitleSize,
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis,
                                    autoSize = TextAutoSize.StepBased(
                                        minFontSize = NewSettingsDesign.CategoryTitleMinSize,
                                        maxFontSize = NewSettingsDesign.CategoryTitleSize,
                                        stepSize = 0.25.sp,
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(vertical = NewSettingsDesign.SidebarItemPaddingVertical),
                                )

                                Box(
                                    modifier = Modifier
                                        .width(NewSettingsDesign.DragHandleTouchWidth)
                                        .heightIn(min = NewSettingsDesign.SidebarItemMinHeight)
                                        .then(categoryDragHandleModifier),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.MoreVert,
                                        contentDescription = if (isSelected) {
                                            stringResource(R.string.new_settings_reorder_handle)
                                        } else {
                                            null
                                        },
                                        tint = if (isSelected) NewSettingsDesign.AccentColor else Color.Transparent,
                                        modifier = Modifier.size(NewSettingsDesign.SidebarDragHandleIconSize),
                                    )
                                }
                            }
                        }
                    }
                }

                // === RIGHT: Section Content ===
                AnimatedContent(
                    targetState = currentCategory.id to validTabIndex,
                    transitionSpec = { fadeIn() togetherWith fadeOut() },
                    label = "SettingsSubcategoryContent",
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(NewSettingsDesign.PanelCornerRadius))
                        .background(NewSettingsDesign.resolvedSurfaceColor())
                        .padding(NewSettingsDesign.ContentPadding),
                ) { (categoryId, tabIdx) ->
                    if (categoryId == NEW_SETTINGS_CATEGORY_CAR_MODEL_ID) {
                        NewSettingsCarModelSection(
                            canViewModel = canViewModel,
                            tboxViewModel = tboxViewModel,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else if (categoryId == NEW_SETTINGS_CATEGORY_PROFILES_ID) {
                        NewSettingsProfilesSection(
                            profileIndex = tabIdx + 1,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        val activeSub = currentSubcategories.getOrNull(tabIdx)
                        val isVehicleSeatsTab =
                            categoryId == NEW_SETTINGS_CATEGORY_VEHICLE_ID &&
                                activeSub?.id == NEW_SETTINGS_SUBCATEGORY_VEHICLE_SEATS_ID
                        val isWidgetBuilderTab =
                            categoryId == NEW_SETTINGS_CATEGORY_LAUNCHER_ID &&
                                activeSub?.id == NEW_SETTINGS_SUBCATEGORY_LAUNCHER_WIDGETS_ID
                        val isContactsTab =
                            categoryId == NEW_SETTINGS_CATEGORY_CONTACTS_ID
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .then(
                                    if (isVehicleSeatsTab || isWidgetBuilderTab || isContactsTab) {
                                        Modifier
                                    } else {
                                        Modifier.verticalScroll(rememberScrollState())
                                    }
                                ),
                            verticalArrangement = Arrangement.spacedBy(NewSettingsDesign.ContentSectionSpacing),
                        ) {
                            // Header row (breadcrumbs for tabbed categories, direct title for Favorites)
                            if (activeSub != null) {
                                val activeSubTitle = stringResource(activeSub.titleRes)
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(NewSettingsDesign.BreadcrumbSpacing),
                                    ) {
                                        Text(
                                            text = stringResource(currentCategory.titleRes),
                                            color = NewSettingsDesign.TextMutedColor,
                                            fontSize = NewSettingsDesign.BreadcrumbSize,
                                        )
                                        Text(
                                            text = "•",
                                            color = NewSettingsDesign.TextMutedColor,
                                            fontSize = NewSettingsDesign.BreadcrumbSize,
                                        )
                                        Text(
                                            text = activeSubTitle,
                                            color = NewSettingsDesign.AccentColor,
                                            fontSize = NewSettingsDesign.BreadcrumbSize,
                                            fontWeight = FontWeight.Medium,
                                        )
                                    }
                                    Text(
                                        text = stringResource(activeSub.headerTitleRes),
                                        color = NewSettingsDesign.TextPrimaryColor,
                                        fontSize = NewSettingsDesign.SubcategoryTitleSize,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(top = NewSettingsDesign.SubcategoryTitleTopPadding),
                                    )
                                    Text(
                                        text = stringResource(activeSub.descriptionRes),
                                        color = NewSettingsDesign.TextSecondaryColor,
                                        fontSize = NewSettingsDesign.SubcategoryDescriptionSize,
                                        modifier = Modifier.padding(top = NewSettingsDesign.SubcategoryDescriptionTopPadding),
                                    )
                                }
                            } else {
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    Text(
                                        text = stringResource(currentCategory.titleRes),
                                        color = NewSettingsDesign.TextPrimaryColor,
                                        fontSize = NewSettingsDesign.SubcategoryTitleSize,
                                        fontWeight = FontWeight.Bold,
                                    )
                                    currentCategory.descriptionRes?.let { descRes ->
                                        Text(
                                            text = stringResource(descRes),
                                            color = NewSettingsDesign.TextSecondaryColor,
                                            fontSize = NewSettingsDesign.SubcategoryDescriptionSize,
                                            modifier = Modifier.padding(top = NewSettingsDesign.SubcategoryDescriptionTopPadding),
                                        )
                                    }
                                }
                            }

                            when (categoryId) {
                                NEW_SETTINGS_CATEGORY_FAVORITES_ID -> {
                                    NewSettingsFavoritesContent(
                                        favoriteIds = favoriteIds,
                                        prototypeToggles = prototypeToggles,
                                        onOpenRestoreBackupDialog = { showRestoreBackupDialog = true },
                                        onPersistOrder = { newOrder ->
                                            LauncherAppConfigStore.setNewSettingsFavorites(context, newOrder)
                                        },
                                    )
                                }
                                NEW_SETTINGS_CATEGORY_LAUNCHER_ID -> {
                                    when (activeSub?.id) {
                                        NEW_SETTINGS_SUBCATEGORY_LAUNCHER_THEME_ID -> {
                                            NewSettingsLauncherThemeSection()
                                        }
                                        NEW_SETTINGS_SUBCATEGORY_LAUNCHER_WIDGETS_ID -> {
                                            NewSettingsLauncherWidgetBuilderSection(
                                                canViewModel = canViewModel,
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .fillMaxWidth(),
                                            )
                                        }
                                        else -> {
                                            NewSettingsLauncherGeneralSection()
                                        }
                                    }
                                }
                                NEW_SETTINGS_CATEGORY_AUTOMATIONS_ID -> {
                                    NewSettingsAutomationsSection()
                                }
                                NEW_SETTINGS_CATEGORY_ASSISTANT_ID -> {
                                    when (activeSub?.id) {
                                        NEW_SETTINGS_SUBCATEGORY_ASSISTANT_ONLINE_ID -> {
                                            NewSettingsAssistantOnlineSection()
                                        }
                                        NEW_SETTINGS_SUBCATEGORY_ASSISTANT_NOTIFICATIONS_ID -> {
                                            NewSettingsAssistantNotificationsSection()
                                        }
                                        NEW_SETTINGS_SUBCATEGORY_ASSISTANT_TRAINING_ID -> {
                                            NewSettingsAssistantTrainingSection()
                                        }
                                        else -> {
                                            NewSettingsAssistantSection()
                                        }
                                    }
                                }
                                NEW_SETTINGS_CATEGORY_CONTACTS_ID -> {
                                    NewSettingsContactsSection(
                                        subcategoryId = activeSub?.id
                                            ?: NEW_SETTINGS_SUBCATEGORY_CONTACTS_DESTINATIONS_ID,
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxWidth(),
                                    )
                                }
                                NEW_SETTINGS_CATEGORY_VEHICLE_ID -> {
                                    when (activeSub?.id) {
                                        NEW_SETTINGS_SUBCATEGORY_VEHICLE_SEATS_ID -> {
                                            NewSettingsVehicleSeatsSection(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .fillMaxWidth(),
                                            )
                                        }
                                        NEW_SETTINGS_SUBCATEGORY_VEHICLE_TIRES_ID -> {
                                            NewSettingsVehicleTiresSection(canViewModel = canViewModel)
                                        }
                                        NEW_SETTINGS_SUBCATEGORY_VEHICLE_AUDIO_ID -> {
                                            NewSettingsVehicleAudioSection()
                                        }
                                        NEW_SETTINGS_SUBCATEGORY_VEHICLE_CHASSIS_ID -> {
                                            NewSettingsVehicleChassisSection()
                                        }
                                        NEW_SETTINGS_SUBCATEGORY_VEHICLE_DRIVER_ASSIST_ID -> {
                                            NewSettingsVehicleDriverAssistSection()
                                        }
                                        NEW_SETTINGS_SUBCATEGORY_VEHICLE_LOCKS_ID -> {
                                            NewSettingsVehicleLocksSection()
                                        }
                                        NEW_SETTINGS_SUBCATEGORY_VEHICLE_LIGHTS_ID -> {
                                            NewSettingsVehicleLightsSection()
                                        }
                                        NEW_SETTINGS_SUBCATEGORY_VEHICLE_AMBIENT_LIGHT_ID -> {
                                            NewSettingsVehicleAmbientLightSection()
                                        }
                                        NEW_SETTINGS_SUBCATEGORY_VEHICLE_WIPERS_MIRRORS_ID -> {
                                            NewSettingsVehicleWipersMirrorsSection()
                                        }
                                        NEW_SETTINGS_SUBCATEGORY_VEHICLE_WINDOWS_ID -> {
                                            NewSettingsVehicleWindowsSection()
                                        }
                                        NEW_SETTINGS_SUBCATEGORY_VEHICLE_CLIMATE_ID -> {
                                            NewSettingsVehicleClimateSection()
                                        }
                                        NEW_SETTINGS_SUBCATEGORY_VEHICLE_SCREENS_ID -> {
                                            NewSettingsVehicleScreensSection()
                                        }
                                        else -> {
                                            NewSettingsVehicleGeneralSection()
                                        }
                                    }
                                }
                                NEW_SETTINGS_CATEGORY_ADAS_ZONE_ID -> {
                                    when (activeSub?.id) {
                                        NEW_SETTINGS_SUBCATEGORY_ADAS_ZONE_PANELS_ID -> {
                                            NewSettingsAdasZonePanelsSection()
                                        }
                                        NEW_SETTINGS_SUBCATEGORY_ADAS_ZONE_WIDGETS_ID -> {
                                            NewSettingsAdasZoneWidgetsSection()
                                        }
                                        NEW_SETTINGS_SUBCATEGORY_ADAS_ZONE_TIRES_ID -> {
                                            NewSettingsAdasZoneTiresSection()
                                        }
                                        NEW_SETTINGS_SUBCATEGORY_ADAS_ZONE_PANEL_BUILDER_ID -> {
                                            NewSettingsAdasZonePanelBuilderSection(
                                                canViewModel = canViewModel,
                                            )
                                        }
                                        else -> {
                                            NewSettingsAdasZoneGeneralSection()
                                        }
                                    }
                                }
                                NEW_SETTINGS_CATEGORY_CAMERAS_ID -> {
                                    if (activeSub?.id == NEW_SETTINGS_SUBCATEGORY_CAMERAS_SIDE_ID) {
                                        NewSettingsCamerasSideSection()
                                    } else {
                                        NewSettingsCamerasGeneralSection()
                                    }
                                }
                                NEW_SETTINGS_CATEGORY_CONNECTIVITY_ID -> {
                                    NewSettingsConnectivitySection()
                                }
                                NEW_SETTINGS_CATEGORY_SYSTEM_ID -> {
                                    NewSettingsSystemSection(
                                        onOpenRestoreBackupDialog = { showRestoreBackupDialog = true },
                                    )
                                }
                                NEW_SETTINGS_CATEGORY_SERVICE_ID -> {
                                    when (activeSub?.id) {
                                        NEW_SETTINGS_SUBCATEGORY_SERVICE_SIMULATION_ID -> {
                                            NewSettingsSimulationSection()
                                        }
                                        NEW_SETTINGS_SUBCATEGORY_SERVICE_LEGACY_ID -> {
                                            NewSettingsLegacySection(
                                                canViewModel = canViewModel,
                                                tboxViewModel = tboxViewModel,
                                            )
                                        }
                                        else -> {
                                            NewSettingsExperimentalSection()
                                        }
                                    }
                                }
                                else -> {
                                    NewSettingsSubcategoryPlaceholder(
                                        category = currentCategory,
                                        subcategory = activeSub,
                                        prototypeToggles = prototypeToggles,
                                    )
                                }
                            }
                        }
                    }
                }
            }
            }

            if (showRestoreBackupDialog) {
                RestoreBackupDialog(
                    onDismiss = { showRestoreBackupDialog = false },
                    onRestoreSuccess = {
                        showRestoreBackupDialog = false
                        showRestoredRebootDialog = true
                    },
                )
            }

            if (showRestoredRebootDialog) {
                RestoredRebootDialog(
                    onDismiss = { showRestoredRebootDialog = false },
                )
            }

            LauncherDialogPortalOverlay(dialogPortalHost)
        }
    }
}

private fun isKnownNewSettingId(settingId: String): Boolean =
    isLauncherNewSettingId(settingId) ||
        isVehicleNewSettingId(settingId) ||
        isAdasZoneNewSettingId(settingId) ||
        isCamerasNewSettingId(settingId) ||
        isConnectivityNewSettingId(settingId) ||
        isSystemNewSettingId(settingId) ||
        isServiceNewSettingId(settingId) ||
        (settingId in PROTOTYPE_SETTINGS_BY_ID)

@Composable
private fun NewSettingsFavoritesContent(
    favoriteIds: List<String>,
    prototypeToggles: MutableMap<String, Boolean>,
    onOpenRestoreBackupDialog: () -> Unit,
    onPersistOrder: (List<String>) -> Unit,
) {
    val validFavoriteIds = remember(favoriteIds) {
        favoriteIds.filter(::isKnownNewSettingId)
    }

    if (validFavoriteIds.isEmpty()) {
        NewSettingsInfoBanner(
            title = stringResource(R.string.new_settings_favorites_empty_title),
            message = stringResource(R.string.new_settings_favorites_empty_message),
            icon = Icons.Filled.Star,
            accentColor = NewSettingsDesign.FavoriteStarActiveColor,
        )
        return
    }

    var orderedIds by remember { mutableStateOf(validFavoriteIds) }
    var draggedItemId by remember { mutableStateOf<String?>(null) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(validFavoriteIds, draggedItemId) {
        if (draggedItemId == null) {
            orderedIds = validFavoriteIds
        }
    }

    val itemHeights = remember { mutableStateMapOf<String, Int>() }
    val spacingPx = with(LocalDensity.current) { NewSettingsDesign.CardRowListSpacing.toPx() }
    val latestOnPersistOrder by rememberUpdatedState(onPersistOrder)

    NewSettingsSectionCard(compact = true) {
        orderedIds.forEach { settingId ->
            key(settingId) {
                val isDragging = draggedItemId == settingId
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .onSizeChanged { size ->
                            itemHeights[settingId] = size.height
                        }
                        .zIndex(if (isDragging) 1f else 0f)
                        .graphicsLayer {
                            translationY = if (isDragging) dragOffsetY else 0f
                        }
                        .clip(RoundedCornerShape(NewSettingsDesign.ControlRowCornerRadius))
                        .background(
                            if (isDragging) NewSettingsDesign.resolvedCardElevatedColor()
                            else Color.Transparent,
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(modifier = Modifier.weight(1f)) {
                        CompositionLocalProvider(LocalNewSettingsDescriptionUnderTitle provides true) {
                            RenderRegisteredNewSetting(
                                settingId = settingId,
                                prototypeToggles = prototypeToggles,
                                showLocationContext = true,
                                onOpenRestoreBackupDialog = onOpenRestoreBackupDialog,
                            )
                        }
                    }

                    NewSettingsDragHandle(
                        isDragging = isDragging,
                        modifier = Modifier.pointerInput(settingId) {
                            detectDragGestures(
                                onDragStart = {
                                    draggedItemId = settingId
                                    dragOffsetY = 0f
                                },
                                onDrag = { change, dragAmount ->
                                    change.consume()
                                    dragOffsetY += dragAmount.y
                                    var workingList = orderedIds
                                    while (true) {
                                        val fromIndex = workingList.indexOf(settingId)
                                        if (fromIndex < 0) break
                                        val currentHeight = (itemHeights[settingId] ?: 0).toFloat()
                                        if ((dragOffsetY > 0f) && (fromIndex < workingList.lastIndex)) {
                                            val nextId = workingList[fromIndex + 1]
                                            val stepPx = (itemHeights[nextId] ?: currentHeight.toInt()).toFloat() + spacingPx
                                            if ((stepPx > 0f) && (dragOffsetY > stepPx * 0.5f)) {
                                                workingList = moveNewSettingsFavoriteId(workingList, fromIndex, fromIndex + 1)
                                                dragOffsetY -= stepPx
                                                continue
                                            }
                                        }
                                        if ((dragOffsetY < 0f) && (fromIndex > 0)) {
                                            val prevId = workingList[fromIndex - 1]
                                            val stepPx = (itemHeights[prevId] ?: currentHeight.toInt()).toFloat() + spacingPx
                                            if ((stepPx > 0f) && (dragOffsetY < -stepPx * 0.5f)) {
                                                workingList = moveNewSettingsFavoriteId(workingList, fromIndex, fromIndex - 1)
                                                dragOffsetY += stepPx
                                                continue
                                            }
                                        }
                                        break
                                    }
                                    if (workingList != orderedIds) {
                                        orderedIds = workingList
                                    }
                                },
                                onDragEnd = {
                                    val finalOrder = orderedIds
                                    draggedItemId = null
                                    dragOffsetY = 0f
                                    latestOnPersistOrder(finalOrder)
                                },
                                onDragCancel = {
                                    val finalOrder = orderedIds
                                    draggedItemId = null
                                    dragOffsetY = 0f
                                    latestOnPersistOrder(finalOrder)
                                },
                            )
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun RenderRegisteredNewSetting(
    settingId: String,
    prototypeToggles: MutableMap<String, Boolean>,
    showLocationContext: Boolean,
    onOpenRestoreBackupDialog: () -> Unit = {},
) {
    if (isLauncherNewSettingId(settingId)) {
        RenderLauncherNewSetting(
            settingId = settingId,
            showLocationContext = showLocationContext,
        )
        return
    }
    if (isVehicleNewSettingId(settingId)) {
        RenderVehicleNewSetting(
            settingId = settingId,
            showLocationContext = showLocationContext,
        )
        return
    }
    if (isAdasZoneNewSettingId(settingId)) {
        RenderAdasZoneNewSetting(
            settingId = settingId,
            showLocationContext = showLocationContext,
        )
        return
    }
    if (isCamerasNewSettingId(settingId)) {
        RenderCamerasNewSetting(
            settingId = settingId,
            showLocationContext = showLocationContext,
        )
        return
    }
    if (isConnectivityNewSettingId(settingId)) {
        RenderConnectivityNewSetting(
            settingId = settingId,
            showLocationContext = showLocationContext,
        )
        return
    }
    if (isSystemNewSettingId(settingId)) {
        RenderSystemNewSetting(
            settingId = settingId,
            showLocationContext = showLocationContext,
            onOpenRestoreBackupDialog = onOpenRestoreBackupDialog,
        )
        return
    }
    if (isServiceNewSettingId(settingId)) {
        RenderServiceNewSetting(
            settingId = settingId,
            showLocationContext = showLocationContext,
        )
        return
    }

    val descriptor = PROTOTYPE_SETTINGS_BY_ID[settingId] ?: return
    val locationDescription = if (showLocationContext) {
        "${stringResource(descriptor.categoryTitleRes)} • ${stringResource(descriptor.subcategoryTitleRes)}"
    } else {
        null
    }
    when (descriptor.kind) {
        PrototypeControlKind.TOGGLE_1 -> {
            val active = prototypeToggles[settingId] ?: false
            NewSettingsToggleRow(
                label = stringResource(R.string.new_settings_sample_toggle_1),
                active = active,
                description = locationDescription,
                settingId = settingId,
                onClick = { prototypeToggles[settingId] = !active },
            )
        }
        PrototypeControlKind.TOGGLE_2 -> {
            val active = prototypeToggles[settingId] ?: true
            NewSettingsToggleRow(
                label = stringResource(R.string.new_settings_sample_toggle_2),
                active = active,
                description = locationDescription,
                settingId = settingId,
                onClick = { prototypeToggles[settingId] = !active },
            )
        }
        PrototypeControlKind.MODE_VALUE -> {
            NewSettingsValueRow(
                label = stringResource(R.string.new_settings_sample_mode_title),
                value = stringResource(R.string.new_settings_sample_mode_auto),
                description = locationDescription,
                settingId = settingId,
                onClick = {},
            )
        }
    }
}

/**
 * Placeholder template for subcategories built with [NewSettingsDesign] components.
 */
@Composable
private fun NewSettingsSubcategoryPlaceholder(
    category: NewSettingsCategory,
    subcategory: NewSettingsSubcategory?,
    prototypeToggles: MutableMap<String, Boolean>,
) {
    val subcategoryTitle = subcategory?.let { stringResource(it.titleRes) }.orEmpty()
    NewSettingsInfoBanner(
        title = stringResource(R.string.new_settings_template_banner_title, subcategoryTitle),
        message = stringResource(R.string.new_settings_template_banner_message),
    )

    if (subcategory != null) {
        NewSettingsSectionCard(compact = true) {
            PrototypeControlKind.entries.forEach { kind ->
                RenderRegisteredNewSetting(
                    settingId = prototypeSettingId(category.id, subcategory.id, kind),
                    prototypeToggles = prototypeToggles,
                    showLocationContext = false,
                )
            }
        }
    }
}
