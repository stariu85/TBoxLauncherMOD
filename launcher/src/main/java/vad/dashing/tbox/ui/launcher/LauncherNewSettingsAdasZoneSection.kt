package vad.dashing.tbox.ui.launcher

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import vad.dashing.tbox.R
import vad.dashing.tbox.ui.rememberWrappedOnClick
import vad.dashing.tbox.valueToString
import kotlin.math.roundToInt

internal const val NEW_SETTING_ADAS_ZONE_PANEL_VISIBLE = "adas_zone_panel_visible"
internal const val NEW_SETTING_ADAS_ZONE_SIDEBAR_WIDTH = "adas_zone_sidebar_width"
internal const val NEW_SETTING_ADAS_ZONE_CAR_MODEL_VISIBLE = "adas_zone_car_model_visible"
internal const val NEW_SETTING_ADAS_ZONE_CAR_MODEL_SCALE = "adas_zone_car_model_scale"
internal const val NEW_SETTING_ADAS_ZONE_CAR_MODEL_DRIVE_SCALE = "adas_zone_car_model_drive_scale"
internal const val NEW_SETTING_ADAS_ZONE_CAMERA_SWITCH_MODE = "adas_zone_camera_switch_mode"
internal const val NEW_SETTING_ADAS_ZONE_TRUNK_LONG_PRESS = "adas_zone_trunk_long_press"
internal const val NEW_SETTING_ADAS_ZONE_TRUNK_REQUIRE_PARK = "adas_zone_trunk_require_park"
internal const val NEW_SETTING_ADAS_ZONE_PDC_VISUAL_MODE = "adas_zone_pdc_visual_mode"
internal const val NEW_SETTING_ADAS_ZONE_BACKFLIP_ANIM = "adas_zone_backflip_anim"
internal const val NEW_SETTING_ADAS_ZONE_SETTINGS_DOUBLE_TAP = "adas_zone_settings_double_tap"
internal const val NEW_SETTING_ADAS_ZONE_DRIVE_MODE_GLOW = "adas_zone_drive_mode_glow"
internal const val NEW_SETTING_ADAS_ZONE_HEADLIGHT_BEAMS = "adas_zone_headlight_beams"

internal const val NEW_SETTING_ADAS_ZONE_CRUISE_PRESET_0 = "adas_zone_cruise_preset_0"
internal const val NEW_SETTING_ADAS_ZONE_CRUISE_PRESET_1 = "adas_zone_cruise_preset_1"
internal const val NEW_SETTING_ADAS_ZONE_CRUISE_PRESET_2 = "adas_zone_cruise_preset_2"
internal const val NEW_SETTING_ADAS_ZONE_CRUISE_PRESET_3 = "adas_zone_cruise_preset_3"

internal const val NEW_SETTING_ADAS_ZONE_WEATHER_SNOW = "adas_zone_weather_snow"
internal const val NEW_SETTING_ADAS_ZONE_WEATHER_PARTICLE_COLOR = "adas_zone_weather_particle_color"
internal const val NEW_SETTING_ADAS_ZONE_WEATHER_SNOW_BELOW_ZERO = "adas_zone_weather_snow_below_zero"
internal const val NEW_SETTING_ADAS_ZONE_WEATHER_RAIN = "adas_zone_weather_rain"
internal const val NEW_SETTING_ADAS_ZONE_WEATHER_AUTO = "adas_zone_weather_auto"

internal const val NEW_SETTING_ADAS_ZONE_PANELS_SELECTOR = "adas_zone_panels_selector"
internal const val NEW_SETTING_ADAS_ZONE_PLAYER_PANEL = "adas_zone_player_panel"
internal const val NEW_SETTING_ADAS_ZONE_MEDIA_AUTOPLAY_ON_START = "adas_zone_media_autoplay_on_start"
internal const val NEW_SETTING_ADAS_ZONE_MEDIA_AUTOPLAY_AFTER_ENGINE_START =
    "adas_zone_media_autoplay_after_engine_start"
internal const val NEW_SETTING_ADAS_ZONE_MEDIA_RADIO_SWITCH_STATION_ON_START =
    "adas_zone_media_radio_switch_station_on_start"
internal const val NEW_SETTING_ADAS_ZONE_SHOW_PLAYER_NAME = "adas_zone_show_player_name"
internal const val NEW_SETTING_ADAS_ZONE_MEDIA_TEXT_ANIM = "adas_zone_media_text_anim"
internal const val NEW_SETTING_ADAS_ZONE_DISABLE_COVER_COLOR = "adas_zone_disable_cover_color"
internal const val NEW_SETTING_ADAS_ZONE_MEDIA_CARD_OPACITY = "adas_zone_media_card_opacity"
internal const val NEW_SETTING_ADAS_ZONE_MEDIA_CARD_HEIGHT_SCALE = "adas_zone_media_card_height_scale"
internal const val NEW_SETTING_ADAS_ZONE_SMART_PANEL = "adas_zone_smart_panel"
internal const val NEW_SETTING_ADAS_ZONE_ACC_PRESETS_IN_QUICK_SETTINGS = "adas_zone_acc_presets_in_quick_settings"
internal const val NEW_SETTING_ADAS_ZONE_ACC_BY_SPEED_LIMIT = "adas_zone_acc_by_speed_limit"
internal const val NEW_SETTING_ADAS_ZONE_ACC_SPEED_OFFSET = "adas_zone_acc_speed_offset"
internal const val NEW_SETTING_ADAS_ZONE_CRUISE_ENGAGE_ACTION = "adas_zone_cruise_engage_action"
internal const val NEW_SETTING_ADAS_ZONE_RESET_PANELS_LAYOUT = "adas_zone_reset_panels_layout"

internal const val NEW_SETTING_ADAS_ZONE_TSR_SYSTEM = "adas_zone_tsr_system"
internal const val NEW_SETTING_ADAS_ZONE_COMPASS_WIDGET = "adas_zone_compass_widget"
internal const val NEW_SETTING_ADAS_ZONE_COMPASS_TEXT_SCALE = "adas_zone_compass_text_scale"
internal const val NEW_SETTING_ADAS_ZONE_CLASSIC_SPEED_LIMIT_WIDGET = "adas_zone_classic_speed_limit_widget"
internal const val NEW_SETTING_ADAS_ZONE_SPEED_LIMIT_WARNING_SOUND = "adas_zone_speed_limit_warning_sound"
internal const val NEW_SETTING_ADAS_ZONE_SPEED_LIMIT_WARNING_SOUND_OFFSET =
    "adas_zone_speed_limit_warning_sound_offset"
internal const val NEW_SETTING_ADAS_ZONE_SPEED_LIMIT_WARNING_SOUND_CHANNEL =
    "adas_zone_speed_limit_warning_sound_channel"

internal const val NEW_SETTING_ADAS_ZONE_MONJARO_STUB_INSTALL = "adas_zone_monjaro_stub_install"
internal const val NEW_SETTING_ADAS_ZONE_NAV_HIDE_WIDGETS_ON_SCREEN = "adas_zone_nav_hide_widgets_on_screen"
internal const val NEW_SETTING_ADAS_ZONE_NAV_BG_ETA = "adas_zone_nav_bg_eta"
internal const val NEW_SETTING_ADAS_ZONE_NAV_SPEED = "adas_zone_nav_speed"
internal const val NEW_SETTING_ADAS_ZONE_NAV_TRAFFIC_LIGHT = "adas_zone_nav_traffic_light"
internal const val NEW_SETTING_ADAS_ZONE_NAV_TRAFFIC_LIGHT_SCALE = "adas_zone_nav_traffic_light_scale"
internal const val NEW_SETTING_ADAS_ZONE_NAV_BG_LANES_OR_TURN = "adas_zone_nav_bg_lanes_or_turn"
internal const val NEW_SETTING_ADAS_ZONE_NAV_BG_LANES_OR_TURN_SCALE = "adas_zone_nav_bg_lanes_or_turn_scale"
internal const val NEW_SETTING_ADAS_ZONE_NAV_BG_MINIMAP = "adas_zone_nav_bg_minimap"
internal const val NEW_SETTING_ADAS_ZONE_NAV_BG_MINIMAP_TRANSPARENCY = "adas_zone_nav_bg_minimap_transparency"
internal const val NEW_SETTING_ADAS_ZONE_NAV_BG_MINIMAP_HEIGHT = "adas_zone_nav_bg_minimap_height"
internal const val NEW_SETTING_ADAS_ZONE_NAV_BG_MINIMAP_RESOLUTION = "adas_zone_nav_bg_minimap_resolution"
internal const val NEW_SETTING_ADAS_ZONE_NAV_BG_MINIMAP_FILTER_QUALITY = "adas_zone_nav_bg_minimap_filter_quality"
internal const val NEW_SETTING_ADAS_ZONE_NAV_BG_MINIMAP_3D = "adas_zone_nav_bg_minimap_3d"
internal const val NEW_SETTING_ADAS_ZONE_NAV_BG_MINIMAP_AUTO_ZOOM = "adas_zone_nav_bg_minimap_auto_zoom"
internal const val NEW_SETTING_ADAS_ZONE_NAV_BG_MINIMAP_HIDE_ON_ACC = "adas_zone_nav_bg_minimap_hide_on_acc"

internal const val NEW_SETTING_ADAS_ZONE_TIRE_PRESSURE_ONLY_LOW = "adas_zone_tire_pressure_only_low"
internal const val NEW_SETTING_ADAS_ZONE_TIRE_PRESSURE_THRESHOLD = "adas_zone_tire_pressure_threshold"
internal const val NEW_SETTING_ADAS_ZONE_TIRE_PRESSURE_ONLY_TOP_VIEW = "adas_zone_tire_pressure_only_top_view"
internal const val NEW_SETTING_ADAS_ZONE_TIRE_PRESSURE_ALWAYS_IN_SETTINGS = "adas_zone_tire_pressure_always_in_settings"
internal const val NEW_SETTING_ADAS_ZONE_TIRE_PRESSURE_SHOW_TEMPERATURE = "adas_zone_tire_pressure_show_temperature"
internal const val NEW_SETTING_ADAS_ZONE_TIRE_PRESSURE_SHOW_HUNDREDTHS = "adas_zone_tire_pressure_show_hundredths"
internal const val NEW_SETTING_ADAS_ZONE_TIRE_PRESSURE_BADGE_SHAPE = "adas_zone_tire_pressure_badge_shape"
internal const val NEW_SETTING_ADAS_ZONE_TIRE_PRESSURE_INERTIA_ANIMATION = "adas_zone_tire_pressure_inertia_animation"

private var monjaroStubRefreshRevision by mutableIntStateOf(0)

private val CRUISE_PRESET_SETTING_IDS = listOf(
    NEW_SETTING_ADAS_ZONE_CRUISE_PRESET_0,
    NEW_SETTING_ADAS_ZONE_CRUISE_PRESET_1,
    NEW_SETTING_ADAS_ZONE_CRUISE_PRESET_2,
    NEW_SETTING_ADAS_ZONE_CRUISE_PRESET_3,
)

private val ADAS_ZONE_PANELS_NEW_SETTING_IDS = setOf(
    NEW_SETTING_ADAS_ZONE_PANELS_SELECTOR,
    NEW_SETTING_ADAS_ZONE_CRUISE_PRESET_0,
    NEW_SETTING_ADAS_ZONE_CRUISE_PRESET_1,
    NEW_SETTING_ADAS_ZONE_CRUISE_PRESET_2,
    NEW_SETTING_ADAS_ZONE_CRUISE_PRESET_3,
    NEW_SETTING_ADAS_ZONE_PLAYER_PANEL,
    NEW_SETTING_ADAS_ZONE_MEDIA_AUTOPLAY_ON_START,
    NEW_SETTING_ADAS_ZONE_MEDIA_AUTOPLAY_AFTER_ENGINE_START,
    NEW_SETTING_ADAS_ZONE_MEDIA_RADIO_SWITCH_STATION_ON_START,
    NEW_SETTING_ADAS_ZONE_SHOW_PLAYER_NAME,
    NEW_SETTING_ADAS_ZONE_MEDIA_TEXT_ANIM,
    NEW_SETTING_ADAS_ZONE_DISABLE_COVER_COLOR,
    NEW_SETTING_ADAS_ZONE_MEDIA_CARD_OPACITY,
    NEW_SETTING_ADAS_ZONE_MEDIA_CARD_HEIGHT_SCALE,
    NEW_SETTING_ADAS_ZONE_SMART_PANEL,
    NEW_SETTING_ADAS_ZONE_ACC_PRESETS_IN_QUICK_SETTINGS,
    NEW_SETTING_ADAS_ZONE_ACC_BY_SPEED_LIMIT,
    NEW_SETTING_ADAS_ZONE_ACC_SPEED_OFFSET,
    NEW_SETTING_ADAS_ZONE_CRUISE_ENGAGE_ACTION,
    NEW_SETTING_ADAS_ZONE_RESET_PANELS_LAYOUT,
)

private val ADAS_ZONE_WIDGETS_NEW_SETTING_IDS = setOf(
    NEW_SETTING_ADAS_ZONE_TSR_SYSTEM,
    NEW_SETTING_ADAS_ZONE_COMPASS_WIDGET,
    NEW_SETTING_ADAS_ZONE_COMPASS_TEXT_SCALE,
    NEW_SETTING_ADAS_ZONE_CLASSIC_SPEED_LIMIT_WIDGET,
    NEW_SETTING_ADAS_ZONE_SPEED_LIMIT_WARNING_SOUND,
    NEW_SETTING_ADAS_ZONE_SPEED_LIMIT_WARNING_SOUND_OFFSET,
    NEW_SETTING_ADAS_ZONE_SPEED_LIMIT_WARNING_SOUND_CHANNEL,
    NEW_SETTING_ADAS_ZONE_MONJARO_STUB_INSTALL,
    NEW_SETTING_ADAS_ZONE_NAV_HIDE_WIDGETS_ON_SCREEN,
    NEW_SETTING_ADAS_ZONE_NAV_BG_ETA,
    NEW_SETTING_ADAS_ZONE_NAV_SPEED,
    NEW_SETTING_ADAS_ZONE_NAV_TRAFFIC_LIGHT,
    NEW_SETTING_ADAS_ZONE_NAV_TRAFFIC_LIGHT_SCALE,
    NEW_SETTING_ADAS_ZONE_NAV_BG_LANES_OR_TURN,
    NEW_SETTING_ADAS_ZONE_NAV_BG_LANES_OR_TURN_SCALE,
    NEW_SETTING_ADAS_ZONE_NAV_BG_MINIMAP,
    NEW_SETTING_ADAS_ZONE_NAV_BG_MINIMAP_TRANSPARENCY,
    NEW_SETTING_ADAS_ZONE_NAV_BG_MINIMAP_HEIGHT,
    NEW_SETTING_ADAS_ZONE_NAV_BG_MINIMAP_RESOLUTION,
    NEW_SETTING_ADAS_ZONE_NAV_BG_MINIMAP_FILTER_QUALITY,
    NEW_SETTING_ADAS_ZONE_NAV_BG_MINIMAP_3D,
    NEW_SETTING_ADAS_ZONE_NAV_BG_MINIMAP_AUTO_ZOOM,
    NEW_SETTING_ADAS_ZONE_NAV_BG_MINIMAP_HIDE_ON_ACC,
)

private val ADAS_ZONE_TIRES_NEW_SETTING_IDS = setOf(
    NEW_SETTING_ADAS_ZONE_TIRE_PRESSURE_ONLY_LOW,
    NEW_SETTING_ADAS_ZONE_TIRE_PRESSURE_THRESHOLD,
    NEW_SETTING_ADAS_ZONE_TIRE_PRESSURE_ONLY_TOP_VIEW,
    NEW_SETTING_ADAS_ZONE_TIRE_PRESSURE_ALWAYS_IN_SETTINGS,
    NEW_SETTING_ADAS_ZONE_TIRE_PRESSURE_SHOW_TEMPERATURE,
    NEW_SETTING_ADAS_ZONE_TIRE_PRESSURE_SHOW_HUNDREDTHS,
    NEW_SETTING_ADAS_ZONE_TIRE_PRESSURE_BADGE_SHAPE,
    NEW_SETTING_ADAS_ZONE_TIRE_PRESSURE_INERTIA_ANIMATION,
)

private val ADAS_ZONE_NEW_SETTING_IDS = setOf(
    NEW_SETTING_ADAS_ZONE_PANEL_VISIBLE,
    NEW_SETTING_ADAS_ZONE_SIDEBAR_WIDTH,
    NEW_SETTING_ADAS_ZONE_CAR_MODEL_VISIBLE,
    NEW_SETTING_ADAS_ZONE_CAR_MODEL_SCALE,
    NEW_SETTING_ADAS_ZONE_CAR_MODEL_DRIVE_SCALE,
    NEW_SETTING_ADAS_ZONE_CAMERA_SWITCH_MODE,
    NEW_SETTING_ADAS_ZONE_TRUNK_LONG_PRESS,
    NEW_SETTING_ADAS_ZONE_TRUNK_REQUIRE_PARK,
    NEW_SETTING_ADAS_ZONE_PDC_VISUAL_MODE,
    NEW_SETTING_ADAS_ZONE_BACKFLIP_ANIM,
    NEW_SETTING_ADAS_ZONE_SETTINGS_DOUBLE_TAP,
    NEW_SETTING_ADAS_ZONE_DRIVE_MODE_GLOW,
    NEW_SETTING_ADAS_ZONE_HEADLIGHT_BEAMS,
    NEW_SETTING_ADAS_ZONE_WEATHER_SNOW,
    NEW_SETTING_ADAS_ZONE_WEATHER_PARTICLE_COLOR,
    NEW_SETTING_ADAS_ZONE_WEATHER_SNOW_BELOW_ZERO,
    NEW_SETTING_ADAS_ZONE_WEATHER_RAIN,
    NEW_SETTING_ADAS_ZONE_WEATHER_AUTO,
) + ADAS_ZONE_PANELS_NEW_SETTING_IDS +
    ADAS_ZONE_WIDGETS_NEW_SETTING_IDS +
    ADAS_ZONE_TIRES_NEW_SETTING_IDS

internal fun isAdasZoneNewSettingId(settingId: String): Boolean =
    settingId in ADAS_ZONE_NEW_SETTING_IDS

@Composable
internal fun NewSettingsAdasZoneGeneralSection() {
    val context = LocalContext.current
    val carModelVisibleRev by LauncherAppConfigStore.carModelVisibleRevisionFlow
        .collectAsStateWithLifecycle()
    val carModelVisible = remember(context, carModelVisibleRev) {
        LauncherAppConfigStore.carModelVisible(context)
    }

    // 15 (left ADAS panel), Sidebar width, Car model visibility + [8, 9, 10, 11, 13], 4, 6, 11, 12
    NewSettingsSectionCard(compact = true) {
        RenderAdasZoneNewSetting(
            settingId = NEW_SETTING_ADAS_ZONE_PANEL_VISIBLE,
            showLocationContext = false,
        )
        RenderAdasZoneNewSetting(
            settingId = NEW_SETTING_ADAS_ZONE_SIDEBAR_WIDTH,
            showLocationContext = false,
        )
        RenderAdasZoneNewSetting(
            settingId = NEW_SETTING_ADAS_ZONE_CAR_MODEL_VISIBLE,
            showLocationContext = false,
        )
        AnimatedVisibility(visible = carModelVisible) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(NewSettingsDesign.CardRowListSpacing),
            ) {
                RenderAdasZoneNewSetting(
                    settingId = NEW_SETTING_ADAS_ZONE_CAR_MODEL_SCALE,
                    showLocationContext = false,
                )
                RenderAdasZoneNewSetting(
                    settingId = NEW_SETTING_ADAS_ZONE_CAR_MODEL_DRIVE_SCALE,
                    showLocationContext = false,
                )
                RenderAdasZoneNewSetting(
                    settingId = NEW_SETTING_ADAS_ZONE_CAMERA_SWITCH_MODE,
                    showLocationContext = false,
                )
                RenderAdasZoneNewSetting(
                    settingId = NEW_SETTING_ADAS_ZONE_TRUNK_LONG_PRESS,
                    showLocationContext = false,
                )
                RenderAdasZoneNewSetting(
                    settingId = NEW_SETTING_ADAS_ZONE_TRUNK_REQUIRE_PARK,
                    showLocationContext = false,
                )
                RenderAdasZoneNewSetting(
                    settingId = NEW_SETTING_ADAS_ZONE_PDC_VISUAL_MODE,
                    showLocationContext = false,
                )
            }
        }
        RenderAdasZoneNewSetting(
            settingId = NEW_SETTING_ADAS_ZONE_BACKFLIP_ANIM,
            showLocationContext = false,
        )
        RenderAdasZoneNewSetting(
            settingId = NEW_SETTING_ADAS_ZONE_SETTINGS_DOUBLE_TAP,
            showLocationContext = false,
        )
        RenderAdasZoneNewSetting(
            settingId = NEW_SETTING_ADAS_ZONE_DRIVE_MODE_GLOW,
            showLocationContext = false,
        )
        RenderAdasZoneNewSetting(
            settingId = NEW_SETTING_ADAS_ZONE_HEADLIGHT_BEAMS,
            showLocationContext = false,
        )
    }

    // 13: Weather effects in ADAS zone
    NewSettingsSectionCard(
        title = stringResource(R.string.new_settings_adas_zone_weather_group),
        compact = true,
    ) {
        RenderAdasZoneNewSetting(
            settingId = NEW_SETTING_ADAS_ZONE_WEATHER_SNOW,
            showLocationContext = false,
        )
        RenderAdasZoneNewSetting(
            settingId = NEW_SETTING_ADAS_ZONE_WEATHER_PARTICLE_COLOR,
            showLocationContext = false,
        )
        RenderAdasZoneNewSetting(
            settingId = NEW_SETTING_ADAS_ZONE_WEATHER_SNOW_BELOW_ZERO,
            showLocationContext = false,
        )
        RenderAdasZoneNewSetting(
            settingId = NEW_SETTING_ADAS_ZONE_WEATHER_RAIN,
            showLocationContext = false,
        )
        RenderAdasZoneNewSetting(
            settingId = NEW_SETTING_ADAS_ZONE_WEATHER_AUTO,
            showLocationContext = false,
        )
    }
}

@Composable
internal fun NewSettingsAdasZonePanelsSection() {
    val context = LocalContext.current
    val presetsRevision by LauncherAppConfigStore.cruisePresetsRevisionFlow
        .collectAsStateWithLifecycle()
    val presets = remember(context, presetsRevision) {
        LauncherAppConfigStore.cruisePresetsKmh(context)
    }
    var presetsExpanded by rememberSaveable { mutableStateOf(false) }
    val miniPlayerRevision by LauncherAppConfigStore.mediaMiniPlayerRevisionFlow
        .collectAsStateWithLifecycle()
    val miniPlayerVisible = remember(context, miniPlayerRevision) {
        LauncherAppConfigStore.mediaMiniPlayerVisible(context)
    }
    val mediaAutoPlayRevision by LauncherAppConfigStore.mediaAutoPlayOnStartRevisionFlow
        .collectAsStateWithLifecycle()
    val mediaAutoPlayEnabled = remember(context, mediaAutoPlayRevision) {
        LauncherAppConfigStore.mediaAutoPlayOnStart(context)
    }

    // 3: Quick ADAS menu panel selector (collapsible)
    NewSettingsSectionCard(compact = true) {
        RenderAdasZoneNewSetting(
            settingId = NEW_SETTING_ADAS_ZONE_PANELS_SELECTOR,
            showLocationContext = false,
        )
    }

    // Cruise presets 1..4 (collapsible)
    NewSettingsSectionCard(compact = true) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = NewSettingsDesign.ControlRowMinHeight)
                .clip(RoundedCornerShape(NewSettingsDesign.ControlRowCornerRadius))
                .clickable(onClick = rememberWrappedOnClick { presetsExpanded = !presetsExpanded })
                .padding(
                    horizontal = NewSettingsDesign.ControlRowPaddingHorizontal,
                    vertical = NewSettingsDesign.ControlRowPaddingVertical,
                ),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = NewSettingsDesign.ControlLabelEndPadding),
                verticalArrangement = Arrangement.spacedBy(NewSettingsDesign.SubcategoryDescriptionTopPadding),
            ) {
                Text(
                    text = stringResource(R.string.launcher_cruise_presets_title),
                    color = NewSettingsDesign.TextPrimaryColor,
                    fontSize = NewSettingsDesign.ControlLabelSize,
                    fontWeight = FontWeight.Medium,
                )
                Text(
                    text = stringResource(R.string.launcher_cruise_presets_desc),
                    color = NewSettingsDesign.TextMutedColor,
                    fontSize = NewSettingsDesign.HelperTextSize,
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(NewSettingsDesign.FavoriteStarLabelSpacing),
            ) {
                Text(
                    text = presets.joinToString("/"),
                    color = NewSettingsDesign.TextSecondaryColor,
                    fontSize = NewSettingsDesign.HelperTextSize,
                    fontWeight = FontWeight.Medium,
                )
                Icon(
                    imageVector = if (presetsExpanded) {
                        Icons.Filled.KeyboardArrowUp
                    } else {
                        Icons.Filled.KeyboardArrowDown
                    },
                    contentDescription = null,
                    tint = NewSettingsDesign.TextMutedColor,
                )
            }
        }
        AnimatedVisibility(visible = presetsExpanded) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(NewSettingsDesign.CardRowListSpacing),
            ) {
                presets.indices.forEach { index ->
                    val presetSettingId = CRUISE_PRESET_SETTING_IDS.getOrNull(index) ?: return@forEach
                    RenderAdasZoneNewSetting(
                        settingId = presetSettingId,
                        showLocationContext = false,
                    )
                }
            }
        }
    }

    // Player panel (2) + collapsible sub-items (3, 4, 5, 6, 7)
    NewSettingsSectionCard(compact = true) {
        RenderAdasZoneNewSetting(
            settingId = NEW_SETTING_ADAS_ZONE_PLAYER_PANEL,
            showLocationContext = false,
        )
        AnimatedVisibility(visible = miniPlayerVisible) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(NewSettingsDesign.CardRowListSpacing),
            ) {
                RenderAdasZoneNewSetting(
                    settingId = NEW_SETTING_ADAS_ZONE_MEDIA_AUTOPLAY_ON_START,
                    showLocationContext = false,
                )
                AnimatedVisibility(visible = mediaAutoPlayEnabled) {
                    RenderAdasZoneNewSetting(
                        settingId = NEW_SETTING_ADAS_ZONE_MEDIA_AUTOPLAY_AFTER_ENGINE_START,
                        showLocationContext = false,
                    )
                }
                RenderAdasZoneNewSetting(
                    settingId = NEW_SETTING_ADAS_ZONE_MEDIA_RADIO_SWITCH_STATION_ON_START,
                    showLocationContext = false,
                )
                RenderAdasZoneNewSetting(
                    settingId = NEW_SETTING_ADAS_ZONE_SHOW_PLAYER_NAME,
                    showLocationContext = false,
                )
                RenderAdasZoneNewSetting(
                    settingId = NEW_SETTING_ADAS_ZONE_MEDIA_TEXT_ANIM,
                    showLocationContext = false,
                )
                RenderAdasZoneNewSetting(
                    settingId = NEW_SETTING_ADAS_ZONE_DISABLE_COVER_COLOR,
                    showLocationContext = false,
                )
                RenderAdasZoneNewSetting(
                    settingId = NEW_SETTING_ADAS_ZONE_MEDIA_CARD_OPACITY,
                    showLocationContext = false,
                )
                RenderAdasZoneNewSetting(
                    settingId = NEW_SETTING_ADAS_ZONE_MEDIA_CARD_HEIGHT_SCALE,
                    showLocationContext = false,
                )
            }
        }
    }

    // 6, 5, 10, 11
    NewSettingsSectionCard(compact = true) {
        RenderAdasZoneNewSetting(
            settingId = NEW_SETTING_ADAS_ZONE_SMART_PANEL,
            showLocationContext = false,
        )
        RenderAdasZoneNewSetting(
            settingId = NEW_SETTING_ADAS_ZONE_ACC_PRESETS_IN_QUICK_SETTINGS,
            showLocationContext = false,
        )
        RenderAdasZoneNewSetting(
            settingId = NEW_SETTING_ADAS_ZONE_ACC_BY_SPEED_LIMIT,
            showLocationContext = false,
        )
        RenderAdasZoneNewSetting(
            settingId = NEW_SETTING_ADAS_ZONE_ACC_SPEED_OFFSET,
            showLocationContext = false,
        )
    }

    // 2: Action on cruise control activation
    NewSettingsSectionCard(compact = true) {
        RenderAdasZoneNewSetting(
            settingId = NEW_SETTING_ADAS_ZONE_CRUISE_ENGAGE_ACTION,
            showLocationContext = false,
        )
    }

    // 7: Reset ADAS panels layout
    NewSettingsSectionCard(compact = true) {
        RenderAdasZoneNewSetting(
            settingId = NEW_SETTING_ADAS_ZONE_RESET_PANELS_LAYOUT,
            showLocationContext = false,
        )
    }
}

@Composable
internal fun NewSettingsAdasZoneWidgetsSection() {
    val context = LocalContext.current
    val compassWidgetRev by LauncherAppConfigStore.adasCompassWidgetRevisionFlow
        .collectAsStateWithLifecycle()
    val compassWidgetEnabled = remember(context, compassWidgetRev) {
        LauncherAppConfigStore.adasCompassWidgetEnabled(context)
    }
    val warningSoundRev by LauncherAppConfigStore.speedLimitWarningSoundRevisionFlow
        .collectAsStateWithLifecycle()
    val warningSoundEnabled = remember(context, warningSoundRev) {
        LauncherAppConfigStore.speedLimitWarningSoundEnabled(context)
    }
    var minimapSettingsExpanded by rememberSaveable { mutableStateOf(false) }

    // TSR (20), 3, 4, 5
    NewSettingsSectionCard(compact = true) {
        RenderAdasZoneNewSetting(
            settingId = NEW_SETTING_ADAS_ZONE_TSR_SYSTEM,
            showLocationContext = false,
        )
        RenderAdasZoneNewSetting(
            settingId = NEW_SETTING_ADAS_ZONE_COMPASS_WIDGET,
            showLocationContext = false,
        )
        AnimatedVisibility(visible = compassWidgetEnabled) {
            RenderAdasZoneNewSetting(
                settingId = NEW_SETTING_ADAS_ZONE_COMPASS_TEXT_SCALE,
                showLocationContext = false,
            )
        }
        RenderAdasZoneNewSetting(
            settingId = NEW_SETTING_ADAS_ZONE_CLASSIC_SPEED_LIMIT_WIDGET,
            showLocationContext = false,
        )
        RenderAdasZoneNewSetting(
            settingId = NEW_SETTING_ADAS_ZONE_SPEED_LIMIT_WARNING_SOUND,
            showLocationContext = false,
        )
        AnimatedVisibility(visible = warningSoundEnabled) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(NewSettingsDesign.CardRowListSpacing),
            ) {
                RenderAdasZoneNewSetting(
                    settingId = NEW_SETTING_ADAS_ZONE_SPEED_LIMIT_WARNING_SOUND_OFFSET,
                    showLocationContext = false,
                )
                RenderAdasZoneNewSetting(
                    settingId = NEW_SETTING_ADAS_ZONE_SPEED_LIMIT_WARNING_SOUND_CHANNEL,
                    showLocationContext = false,
                )
            }
        }
    }

    // Yandex Navigator widgets (MOD required): 5, 1, 3, 6, 7, 8, 10, 11, 13, [14..20]
    NewSettingsSubsectionHeader(
        title = stringResource(R.string.new_settings_adas_zone_yandex_nav_mod_group),
        description = stringResource(R.string.new_settings_adas_zone_yandex_nav_mod_desc),
    )

    NewSettingsSectionCard(
        compact = true,
    ) {
        RenderAdasZoneNewSetting(
            settingId = NEW_SETTING_ADAS_ZONE_MONJARO_STUB_INSTALL,
            showLocationContext = false,
        )
        RenderAdasZoneNewSetting(
            settingId = NEW_SETTING_ADAS_ZONE_NAV_HIDE_WIDGETS_ON_SCREEN,
            showLocationContext = false,
        )
        RenderAdasZoneNewSetting(
            settingId = NEW_SETTING_ADAS_ZONE_NAV_BG_ETA,
            showLocationContext = false,
        )
        RenderAdasZoneNewSetting(
            settingId = NEW_SETTING_ADAS_ZONE_NAV_SPEED,
            showLocationContext = false,
        )
        RenderAdasZoneNewSetting(
            settingId = NEW_SETTING_ADAS_ZONE_NAV_TRAFFIC_LIGHT,
            showLocationContext = false,
        )
        RenderAdasZoneNewSetting(
            settingId = NEW_SETTING_ADAS_ZONE_NAV_TRAFFIC_LIGHT_SCALE,
            showLocationContext = false,
        )
        RenderAdasZoneNewSetting(
            settingId = NEW_SETTING_ADAS_ZONE_NAV_BG_LANES_OR_TURN,
            showLocationContext = false,
        )
        RenderAdasZoneNewSetting(
            settingId = NEW_SETTING_ADAS_ZONE_NAV_BG_LANES_OR_TURN_SCALE,
            showLocationContext = false,
        )
        RenderAdasZoneNewSetting(
            settingId = NEW_SETTING_ADAS_ZONE_NAV_BG_MINIMAP,
            showLocationContext = false,
        )

        // Collapsible minimap settings (hidden by default): 14, 15, 16, 17, 18, 19, 20
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = NewSettingsDesign.ControlRowMinHeight)
                .clip(RoundedCornerShape(NewSettingsDesign.ControlRowCornerRadius))
                .clickable(
                    onClick = rememberWrappedOnClick {
                        minimapSettingsExpanded = !minimapSettingsExpanded
                    },
                )
                .padding(
                    horizontal = NewSettingsDesign.ControlRowPaddingHorizontal,
                    vertical = NewSettingsDesign.ControlRowPaddingVertical,
                ),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = NewSettingsDesign.ControlLabelEndPadding),
                verticalArrangement = Arrangement.spacedBy(NewSettingsDesign.SubcategoryDescriptionTopPadding),
            ) {
                Text(
                    text = stringResource(R.string.new_settings_adas_zone_minimap_settings_title),
                    color = NewSettingsDesign.TextPrimaryColor,
                    fontSize = NewSettingsDesign.ControlLabelSize,
                    fontWeight = FontWeight.Medium,
                )
                Text(
                    text = stringResource(R.string.new_settings_adas_zone_minimap_settings_desc),
                    color = NewSettingsDesign.TextMutedColor,
                    fontSize = NewSettingsDesign.HelperTextSize,
                )
            }
            Icon(
                imageVector = if (minimapSettingsExpanded) {
                    Icons.Filled.KeyboardArrowUp
                } else {
                    Icons.Filled.KeyboardArrowDown
                },
                contentDescription = null,
                tint = NewSettingsDesign.TextMutedColor,
            )
        }
        AnimatedVisibility(visible = minimapSettingsExpanded) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(NewSettingsDesign.CardRowListSpacing),
            ) {
                RenderAdasZoneNewSetting(
                    settingId = NEW_SETTING_ADAS_ZONE_NAV_BG_MINIMAP_TRANSPARENCY,
                    showLocationContext = false,
                )
                RenderAdasZoneNewSetting(
                    settingId = NEW_SETTING_ADAS_ZONE_NAV_BG_MINIMAP_HEIGHT,
                    showLocationContext = false,
                )
                RenderAdasZoneNewSetting(
                    settingId = NEW_SETTING_ADAS_ZONE_NAV_BG_MINIMAP_RESOLUTION,
                    showLocationContext = false,
                )
                RenderAdasZoneNewSetting(
                    settingId = NEW_SETTING_ADAS_ZONE_NAV_BG_MINIMAP_FILTER_QUALITY,
                    showLocationContext = false,
                )
                RenderAdasZoneNewSetting(
                    settingId = NEW_SETTING_ADAS_ZONE_NAV_BG_MINIMAP_3D,
                    showLocationContext = false,
                )
                RenderAdasZoneNewSetting(
                    settingId = NEW_SETTING_ADAS_ZONE_NAV_BG_MINIMAP_AUTO_ZOOM,
                    showLocationContext = false,
                )
                RenderAdasZoneNewSetting(
                    settingId = NEW_SETTING_ADAS_ZONE_NAV_BG_MINIMAP_HIDE_ON_ACC,
                    showLocationContext = false,
                )
            }
        }
    }
}

@Composable
private fun rememberMonjaroStubInstalledState(): Boolean {
    val context = LocalContext.current
    val refreshRev = monjaroStubRefreshRevision
    var isStubInstalled by remember(context, refreshRev) {
        mutableStateOf(MonjaroStubInstaller.checkInstalled(context))
    }
    LaunchedEffect(context, refreshRev) {
        while (isActive) {
            val installedNow = MonjaroStubInstaller.checkInstalled(context)
            if (installedNow != isStubInstalled) {
                isStubInstalled = installedNow
            }
            delay(1500L)
        }
    }
    return isStubInstalled
}

@Composable
internal fun NewSettingsAdasZoneTiresSection() {
    val context = LocalContext.current
    val tireConfigRevision by LauncherAppConfigStore.tirePressureConfigRevisionFlow
        .collectAsStateWithLifecycle()
    val onlyLow = remember(context, tireConfigRevision) {
        LauncherAppConfigStore.tirePressureOnlyLow(context)
    }

    // 1, 9 (when 1 is enabled), 2, 3, 6, 5, 8, 4
    NewSettingsSectionCard(compact = true) {
        RenderAdasZoneNewSetting(
            settingId = NEW_SETTING_ADAS_ZONE_TIRE_PRESSURE_ONLY_LOW,
            showLocationContext = false,
        )
        AnimatedVisibility(visible = onlyLow) {
            Column(modifier = Modifier.fillMaxWidth()) {
                RenderAdasZoneNewSetting(
                    settingId = NEW_SETTING_ADAS_ZONE_TIRE_PRESSURE_THRESHOLD,
                    showLocationContext = false,
                )
            }
        }
        RenderAdasZoneNewSetting(
            settingId = NEW_SETTING_ADAS_ZONE_TIRE_PRESSURE_ONLY_TOP_VIEW,
            showLocationContext = false,
        )
        RenderAdasZoneNewSetting(
            settingId = NEW_SETTING_ADAS_ZONE_TIRE_PRESSURE_ALWAYS_IN_SETTINGS,
            showLocationContext = false,
        )
        RenderAdasZoneNewSetting(
            settingId = NEW_SETTING_ADAS_ZONE_TIRE_PRESSURE_SHOW_TEMPERATURE,
            showLocationContext = false,
        )
        RenderAdasZoneNewSetting(
            settingId = NEW_SETTING_ADAS_ZONE_TIRE_PRESSURE_SHOW_HUNDREDTHS,
            showLocationContext = false,
        )
        RenderAdasZoneNewSetting(
            settingId = NEW_SETTING_ADAS_ZONE_TIRE_PRESSURE_BADGE_SHAPE,
            showLocationContext = false,
        )
        RenderAdasZoneNewSetting(
            settingId = NEW_SETTING_ADAS_ZONE_TIRE_PRESSURE_INERTIA_ANIMATION,
            showLocationContext = false,
        )
    }
}

@Composable
internal fun RenderAdasZoneNewSetting(
    settingId: String,
    showLocationContext: Boolean,
) {
    val context = LocalContext.current
    val subcategoryRes = when (settingId) {
        in ADAS_ZONE_PANELS_NEW_SETTING_IDS -> R.string.new_settings_sub_adas_zone_panels
        in ADAS_ZONE_WIDGETS_NEW_SETTING_IDS -> R.string.new_settings_sub_adas_zone_widgets
        in ADAS_ZONE_TIRES_NEW_SETTING_IDS -> R.string.new_settings_sub_adas_zone_tires
        else -> R.string.new_settings_sub_adas_zone_general
    }
    val locationPrefix = "${stringResource(R.string.launcher_vs_section_cruise)} • ${stringResource(subcategoryRes)}"

    fun descWithLocation(base: String? = null): String? = when {
        !showLocationContext -> base
        base.isNullOrBlank() -> locationPrefix
        else -> "$locationPrefix\n$base"
    }

    when (settingId) {
        // 15. Левая панель ADAS / 3D-модели
        NEW_SETTING_ADAS_ZONE_PANEL_VISIBLE -> {
            val rev by LauncherAppConfigStore.adasPanelVisibleRevisionFlow
                .collectAsStateWithLifecycle()
            val visible = remember(context, rev) {
                LauncherAppConfigStore.adasPanelVisible(context)
            }
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_adas_panel_title),
                description = descWithLocation(stringResource(R.string.launcher_adas_panel_desc)),
                active = visible,
                settingId = settingId,
                onClick = {
                    LauncherAppConfigStore.setAdasPanelVisible(context, !visible)
                },
            )
        }

        // Ширина левой панели (зоны ADAS)
        NEW_SETTING_ADAS_ZONE_SIDEBAR_WIDTH -> {
            val rev by LauncherAppConfigStore.sidebarWidthRevisionFlow
                .collectAsStateWithLifecycle()
            var widthDp by remember(context, rev) {
                mutableFloatStateOf(LauncherAppConfigStore.sidebarWidthDp(context).toFloat())
            }
            NewSettingsSliderRow(
                label = stringResource(R.string.launcher_sidebar_width_title),
                value = widthDp,
                valueText = "${widthDp.roundToInt()} dp",
                valueRange = SIDEBAR_WIDTH_MIN.toFloat()..SIDEBAR_WIDTH_MAX.toFloat(),
                description = descWithLocation(stringResource(R.string.launcher_sidebar_width_desc)),
                settingId = settingId,
                onValueChange = { next ->
                    widthDp = next
                    LauncherAppConfigStore.setSidebarWidthDp(context, next.roundToInt())
                },
            )
        }

        // 3. Отображение модельки авто
        NEW_SETTING_ADAS_ZONE_CAR_MODEL_VISIBLE -> {
            val rev by LauncherAppConfigStore.carModelVisibleRevisionFlow
                .collectAsStateWithLifecycle()
            val visible = remember(context, rev) {
                LauncherAppConfigStore.carModelVisible(context)
            }
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_car_model_visible_title),
                description = descWithLocation(stringResource(R.string.launcher_car_model_visible_desc)),
                active = visible,
                settingId = settingId,
                onClick = {
                    LauncherAppConfigStore.setCarModelVisible(context, !visible)
                },
            )
        }

        // 8. Масштаб 3D-модели авто
        NEW_SETTING_ADAS_ZONE_CAR_MODEL_SCALE -> {
            val scaleRevision by LauncherAppConfigStore.carModelScaleRevisionFlow
                .collectAsStateWithLifecycle()
            var scale by remember(context, scaleRevision) {
                mutableFloatStateOf(LauncherAppConfigStore.carModelScale(context))
            }
            NewSettingsSliderRow(
                label = stringResource(R.string.launcher_car_model_scale_title),
                value = scale,
                valueText = "${(scale * 100f).roundToInt()}%",
                valueRange = CAR_MODEL_SCALE_MIN..CAR_MODEL_SCALE_MAX,
                description = descWithLocation(
                    stringResource(R.string.launcher_car_model_scale_desc),
                ),
                settingId = settingId,
                onValueChange = { next ->
                    scale = next
                    LauncherAppConfigStore.setCarModelScale(context, next)
                },
            )
        }

        // 9. Масштаб 3D-модели авто в движении
        NEW_SETTING_ADAS_ZONE_CAR_MODEL_DRIVE_SCALE -> {
            val driveScaleRevision by LauncherAppConfigStore.carModelDriveScaleRevisionFlow
                .collectAsStateWithLifecycle()
            var scale by remember(context, driveScaleRevision) {
                mutableFloatStateOf(LauncherAppConfigStore.carModelDriveScale(context))
            }
            NewSettingsSliderRow(
                label = stringResource(R.string.launcher_car_model_drive_scale_title),
                value = scale,
                valueText = "${(scale * 100f).roundToInt()}%",
                valueRange = CAR_MODEL_DRIVE_SCALE_MIN..CAR_MODEL_DRIVE_SCALE_MAX,
                steps = 99,
                description = descWithLocation(
                    stringResource(R.string.launcher_car_model_drive_scale_desc),
                ),
                settingId = settingId,
                onValueChange = { next ->
                    val rounded = (next * 100f).roundToInt() / 100f
                    scale = rounded
                    LauncherAppConfigStore.setCarModelDriveScale(context, rounded)
                },
            )
        }

        // 10. Режим переключения ракурса камеры
        NEW_SETTING_ADAS_ZONE_CAMERA_SWITCH_MODE -> {
            val rev by LauncherAppConfigStore.cameraSwitchModeRevisionFlow
                .collectAsStateWithLifecycle()
            val mode = remember(context, rev) {
                LauncherAppConfigStore.cameraSwitchMode(context)
            }
            val gearboxRevision by LauncherAppConfigStore.gearboxTypeRevisionFlow
                .collectAsStateWithLifecycle()
            val isManualGearbox = remember(context, gearboxRevision) {
                LauncherAppConfigStore.isManualGearbox(context)
            }
            val options = listOf(
                NewSettingsOption(
                    value = CAMERA_SWITCH_MODE_PAS_AND_PARK,
                    label = stringResource(R.string.launcher_camera_switch_mode_pas),
                ),
                NewSettingsOption(
                    value = CAMERA_SWITCH_MODE_DRIVE_AND_PARK,
                    label = stringResource(
                        if (isManualGearbox) {
                            R.string.launcher_camera_switch_mode_motion
                        } else {
                            R.string.launcher_camera_switch_mode_drive
                        },
                    ),
                ),
            )
            NewSettingsOptionGroup(
                title = stringResource(R.string.launcher_camera_switch_mode_title),
                description = descWithLocation(
                    stringResource(R.string.launcher_camera_switch_mode_desc),
                ),
                options = options,
                selectedValue = mode,
                singleRowSegmented = true,
                settingId = settingId,
                onSelect = { nextMode ->
                    LauncherAppConfigStore.setCameraSwitchMode(context, nextMode)
                },
            )
        }

        // 11. Длинное нажатие на багажник
        NEW_SETTING_ADAS_ZONE_TRUNK_LONG_PRESS -> {
            val rev by LauncherAppConfigStore.trunkLongPressRevisionFlow
                .collectAsStateWithLifecycle()
            val enabled = remember(context, rev) {
                LauncherAppConfigStore.trunkLongPressEnabled(context)
            }
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_trunk_long_press_enabled_title),
                description = descWithLocation(
                    stringResource(R.string.launcher_trunk_long_press_enabled_desc),
                ),
                active = enabled,
                settingId = settingId,
                onClick = {
                    LauncherAppConfigStore.setTrunkLongPressEnabled(context, !enabled)
                },
            )
        }

        // 12. Требовать P для открытия багажника
        NEW_SETTING_ADAS_ZONE_TRUNK_REQUIRE_PARK -> {
            val rev by LauncherAppConfigStore.trunkRequireParkRevisionFlow
                .collectAsStateWithLifecycle()
            val enabled = remember(context, rev) {
                LauncherAppConfigStore.trunkRequirePark(context)
            }
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_trunk_require_park_title),
                description = descWithLocation(
                    stringResource(R.string.launcher_trunk_require_park_desc),
                ),
                active = enabled,
                settingId = settingId,
                onClick = {
                    LauncherAppConfigStore.setTrunkRequirePark(context, !enabled)
                },
            )
        }

        // 13. Режим отображения парктроников (PDC)
        NEW_SETTING_ADAS_ZONE_PDC_VISUAL_MODE -> {
            val rev by LauncherAppConfigStore.pdcVisualModeRevisionFlow
                .collectAsStateWithLifecycle()
            val mode = remember(context, rev) {
                LauncherAppConfigStore.pdcVisualMode(context)
            }
            val options = listOf(
                NewSettingsOption(
                    value = PDC_VISUAL_ARCS,
                    label = stringResource(R.string.launcher_pdc_visual_mode_arcs),
                ),
                NewSettingsOption(
                    value = PDC_VISUAL_CLASSIC,
                    label = stringResource(R.string.launcher_pdc_visual_mode_classic),
                ),
                NewSettingsOption(
                    value = PDC_VISUAL_OFF,
                    label = stringResource(R.string.launcher_pdc_visual_mode_off),
                ),
            )
            NewSettingsOptionGroup(
                title = stringResource(R.string.launcher_pdc_visual_mode_title),
                description = descWithLocation(
                    stringResource(R.string.launcher_pdc_visual_mode_desc),
                ),
                options = options,
                selectedValue = mode,
                singleRowSegmented = true,
                settingId = settingId,
                onSelect = { nextMode ->
                    LauncherAppConfigStore.setPdcVisualMode(context, nextMode)
                },
            )
        }

        // 4. Анимация перехода между видами
        NEW_SETTING_ADAS_ZONE_BACKFLIP_ANIM -> {
            val rev by LauncherAppConfigStore.backflipAnimationRevisionFlow
                .collectAsStateWithLifecycle()
            val mode = remember(context, rev) {
                LauncherAppConfigStore.carTransitionAnimationMode(context)
            }
            val options = listOf(
                NewSettingsOption(
                    value = CAR_TRANSITION_ANIM_CLASSIC,
                    label = stringResource(R.string.launcher_car_transition_anim_classic),
                ),
                NewSettingsOption(
                    value = CAR_TRANSITION_ANIM_SIDE_FLIP,
                    label = stringResource(R.string.launcher_car_transition_anim_side_flip),
                ),
                NewSettingsOption(
                    value = CAR_TRANSITION_ANIM_FORWARD_FLIP,
                    label = stringResource(R.string.launcher_car_transition_anim_forward_flip),
                ),
                NewSettingsOption(
                    value = CAR_TRANSITION_ANIM_DRIVE_AWAY,
                    label = stringResource(R.string.launcher_car_transition_anim_drive_away),
                ),
            )
            NewSettingsOptionGroup(
                title = stringResource(R.string.launcher_backflip_animation_title),
                description = descWithLocation(stringResource(R.string.launcher_backflip_animation_desc)),
                options = options,
                selectedValue = mode,
                singleRowSegmented = true,
                settingId = settingId,
                onSelect = { nextMode ->
                    LauncherAppConfigStore.setCarTransitionAnimationMode(context, nextMode)
                },
            )
        }

        // 6. Настройки лаунчера по двойному тапу
        NEW_SETTING_ADAS_ZONE_SETTINGS_DOUBLE_TAP -> {
            val rev by LauncherAppConfigStore.launcherSettingsOnDoubleTapRevisionFlow
                .collectAsStateWithLifecycle()
            val enabled = remember(context, rev) {
                LauncherAppConfigStore.launcherSettingsOnDoubleTap(context)
            }
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_settings_on_double_tap_title),
                description = descWithLocation(stringResource(R.string.launcher_settings_on_double_tap_desc)),
                active = enabled,
                settingId = settingId,
                onClick = {
                    LauncherAppConfigStore.setLauncherSettingsOnDoubleTap(context, !enabled)
                },
            )
        }

        // 11. Подсветка режима движения
        NEW_SETTING_ADAS_ZONE_DRIVE_MODE_GLOW -> {
            val rev by LauncherAppConfigStore.driveModeGlowRevisionFlow
                .collectAsStateWithLifecycle()
            val visible = remember(context, rev) {
                LauncherAppConfigStore.driveModeGlowVisible(context)
            }
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_drive_mode_glow_visible_title),
                description = descWithLocation(stringResource(R.string.launcher_drive_mode_glow_visible_desc)),
                active = visible,
                settingId = settingId,
                onClick = {
                    LauncherAppConfigStore.setDriveModeGlowVisible(context, !visible)
                },
            )
        }

        // 12. Визуализация фар на модели
        NEW_SETTING_ADAS_ZONE_HEADLIGHT_BEAMS -> {
            val rev by LauncherAppConfigStore.headlightBeamsRevisionFlow
                .collectAsStateWithLifecycle()
            val mode = remember(context, rev) {
                LauncherAppConfigStore.headlightBeamsMode(context)
            }
            val options = listOf(
                NewSettingsOption(
                    value = HEADLIGHT_BEAMS_OFF,
                    label = stringResource(R.string.launcher_headlight_beams_mode_off),
                ),
                NewSettingsOption(
                    value = HEADLIGHT_BEAMS_DARK_THEME,
                    label = stringResource(R.string.launcher_headlight_beams_mode_dark_theme),
                ),
                NewSettingsOption(
                    value = HEADLIGHT_BEAMS_NIGHT_ONLY,
                    label = stringResource(R.string.launcher_headlight_beams_mode_night_only),
                ),
            )
            NewSettingsOptionGroup(
                title = stringResource(R.string.launcher_headlight_beams_visible_title),
                description = descWithLocation(stringResource(R.string.launcher_headlight_beams_visible_desc)),
                options = options,
                selectedValue = mode,
                singleRowSegmented = true,
                settingId = settingId,
                onSelect = { nextMode ->
                    LauncherAppConfigStore.setHeadlightBeamsMode(context, nextMode)
                },
            )
        }

        // 18a. Cruise presets 1..4
        in CRUISE_PRESET_SETTING_IDS -> {
            val index = CRUISE_PRESET_SETTING_IDS.indexOf(settingId)
            val rev by LauncherAppConfigStore.cruisePresetsRevisionFlow
                .collectAsStateWithLifecycle()
            val presets = remember(context, rev) {
                LauncherAppConfigStore.cruisePresetsKmh(context)
            }
            val kmh = presets.getOrElse(index) {
                CRUISE_PRESET_DEFAULTS_KMH.getOrElse(index) { CRUISE_PRESET_MIN_KMH }
            }
            NewSettingsSliderRow(
                label = stringResource(R.string.launcher_cruise_preset_n, index + 1),
                value = kmh.toFloat(),
                valueText = stringResource(R.string.launcher_cruise_preset_value, kmh),
                valueRange = CRUISE_PRESET_MIN_KMH.toFloat()..CRUISE_PRESET_MAX_KMH.toFloat(),
                description = descWithLocation(),
                settingId = settingId,
                onValueChange = { raw ->
                    val snapped = (raw / CRUISE_PRESET_STEP_KMH).roundToInt() * CRUISE_PRESET_STEP_KMH
                    LauncherAppConfigStore.setCruisePresetKmh(
                        context,
                        index,
                        snapped.coerceIn(CRUISE_PRESET_MIN_KMH, CRUISE_PRESET_MAX_KMH),
                    )
                },
            )
        }

        // 13a. Анимация снега
        NEW_SETTING_ADAS_ZONE_WEATHER_SNOW -> {
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_vs_winter_theme),
                description = descWithLocation(stringResource(R.string.launcher_vs_winter_theme_desc)),
                active = LauncherThemeState.winterThemeEnabled,
                settingId = settingId,
                onClick = {
                    LauncherThemeState.setWinterThemeEnabled(context, !LauncherThemeState.winterThemeEnabled)
                },
            )
        }

        NEW_SETTING_ADAS_ZONE_WEATHER_PARTICLE_COLOR -> {
            val position = LauncherThemeState.weatherParticleColorPosition
            NewSettingsSliderRow(
                label = stringResource(R.string.launcher_weather_particle_color_title),
                value = position.toFloat(),
                valueText = "$position%",
                valueRange = WEATHER_PARTICLE_COLOR_MIN.toFloat()..WEATHER_PARTICLE_COLOR_MAX.toFloat(),
                steps = WEATHER_PARTICLE_COLOR_MAX - WEATHER_PARTICLE_COLOR_MIN - 1,
                description = descWithLocation(
                    stringResource(R.string.launcher_weather_particle_color_desc),
                ),
                settingId = settingId,
                onValueChange = { next ->
                    LauncherThemeState.setWeatherParticleColorPosition(context, next.roundToInt())
                },
            )
        }

        // 13b. Снег по температуре ниже 0°C
        NEW_SETTING_ADAS_ZONE_WEATHER_SNOW_BELOW_ZERO -> {
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_vs_winter_theme_temp),
                description = descWithLocation(stringResource(R.string.launcher_vs_winter_theme_temp_desc)),
                active = LauncherThemeState.winterThemeTempBelowZeroEnabled,
                settingId = settingId,
                onClick = {
                    LauncherThemeState.setWinterThemeTempBelowZeroEnabled(
                        context,
                        !LauncherThemeState.winterThemeTempBelowZeroEnabled,
                    )
                },
            )
        }

        // 13c. Анимация дождя
        NEW_SETTING_ADAS_ZONE_WEATHER_RAIN -> {
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_vs_rain_theme),
                description = descWithLocation(stringResource(R.string.launcher_vs_rain_theme_desc)),
                active = LauncherThemeState.rainThemeEnabled,
                settingId = settingId,
                onClick = {
                    LauncherThemeState.setRainThemeEnabled(context, !LauncherThemeState.rainThemeEnabled)
                },
            )
        }

        // 13d. Дождь и снег автоматически
        NEW_SETTING_ADAS_ZONE_WEATHER_AUTO -> {
            val isManualWeatherActive = LauncherThemeState.winterThemeEnabled ||
                LauncherThemeState.rainThemeEnabled ||
                LauncherThemeState.winterThemeTempBelowZeroEnabled
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_vs_auto_weather),
                description = descWithLocation(stringResource(R.string.launcher_vs_auto_weather_desc)),
                active = LauncherThemeState.autoWeatherEnabled,
                enabled = !isManualWeatherActive,
                settingId = settingId,
                onClick = {
                    LauncherThemeState.setAutoWeatherEnabled(context, !LauncherThemeState.autoWeatherEnabled)
                },
            )
        }

        // Панели 3. Выбор панелей быстрого меню ADAS
        NEW_SETTING_ADAS_ZONE_PANELS_SELECTOR -> {
            NewSettingsAdasPanelsSelectorControl(
                description = descWithLocation(
                    stringResource(R.string.new_settings_adas_zone_panels_selector_desc),
                ),
                settingId = settingId,
            )
        }

        // Панели 2. Панель плеера (виджет плеера)
        NEW_SETTING_ADAS_ZONE_PLAYER_PANEL -> {
            val rev by LauncherAppConfigStore.mediaMiniPlayerRevisionFlow
                .collectAsStateWithLifecycle()
            val visible = remember(context, rev) {
                LauncherAppConfigStore.mediaMiniPlayerVisible(context)
            }
            NewSettingsToggleRow(
                label = stringResource(R.string.new_settings_adas_zone_player_panel_title),
                description = descWithLocation(
                    stringResource(R.string.launcher_media_mini_player_desc),
                ),
                active = visible,
                settingId = settingId,
                onClick = {
                    LauncherAppConfigStore.setMediaMiniPlayerVisible(context, !visible)
                },
            )
        }

        // Панели 2a (плеер). Автовоспроизведение при старте (Android 9)
        NEW_SETTING_ADAS_ZONE_MEDIA_AUTOPLAY_ON_START -> {
            val rev by LauncherAppConfigStore.mediaAutoPlayOnStartRevisionFlow
                .collectAsStateWithLifecycle()
            val autoplayEnabled = remember(context, rev) {
                LauncherAppConfigStore.mediaAutoPlayOnStart(context)
            }
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_media_autoplay_on_start_title),
                description = descWithLocation(
                    stringResource(R.string.launcher_media_autoplay_on_start_desc),
                ),
                active = autoplayEnabled,
                settingId = settingId,
                onClick = {
                    LauncherAppConfigStore.setMediaAutoPlayOnStart(context, !autoplayEnabled)
                },
            )
        }

        // Панели 2a-1 (плеер). Включать музыку после старта двигателя
        NEW_SETTING_ADAS_ZONE_MEDIA_AUTOPLAY_AFTER_ENGINE_START -> {
            val rev by LauncherAppConfigStore.mediaAutoPlayAfterEngineStartRevisionFlow
                .collectAsStateWithLifecycle()
            val afterEngineEnabled = remember(context, rev) {
                LauncherAppConfigStore.mediaAutoPlayAfterEngineStart(context)
            }
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_media_autoplay_after_engine_start_title),
                description = descWithLocation(
                    stringResource(R.string.launcher_media_autoplay_after_engine_start_desc),
                ),
                active = afterEngineEnabled,
                settingId = settingId,
                onClick = {
                    LauncherAppConfigStore.setMediaAutoPlayAfterEngineStart(
                        context,
                        !afterEngineEnabled,
                    )
                },
            )
        }

        // Панели 2b (плеер). Переключать волну при старте штатного радио
        NEW_SETTING_ADAS_ZONE_MEDIA_RADIO_SWITCH_STATION_ON_START -> {
            val rev by LauncherAppConfigStore.mediaRadioSwitchStationOnStartRevisionFlow
                .collectAsStateWithLifecycle()
            val switchStationEnabled = remember(context, rev) {
                LauncherAppConfigStore.mediaRadioSwitchStationOnStart(context)
            }
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_media_radio_switch_station_on_start_title),
                description = descWithLocation(
                    stringResource(R.string.launcher_media_radio_switch_station_on_start_desc),
                ),
                active = switchStationEnabled,
                settingId = settingId,
                onClick = {
                    LauncherAppConfigStore.setMediaRadioSwitchStationOnStart(
                        context,
                        !switchStationEnabled,
                    )
                },
            )
        }

        // Панели 3 (плеер). Показывать название плеера в виджете
        NEW_SETTING_ADAS_ZONE_SHOW_PLAYER_NAME -> {
            val rev by LauncherAppConfigStore.showPlayerNameInWidgetRevisionFlow
                .collectAsStateWithLifecycle()
            val showPlayerName = remember(context, rev) {
                LauncherAppConfigStore.showPlayerNameInWidget(context)
            }
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_show_player_name_in_widget_title),
                description = descWithLocation(
                    stringResource(R.string.launcher_show_player_name_in_widget_desc),
                ),
                active = showPlayerName,
                settingId = settingId,
                onClick = {
                    LauncherAppConfigStore.setShowPlayerNameInWidget(context, !showPlayerName)
                },
            )
        }

        // Панели 4 (плеер). Анимация текста в медиа-виджете
        NEW_SETTING_ADAS_ZONE_MEDIA_TEXT_ANIM -> {
            val rev by LauncherAppConfigStore.enableMediaTextAnimationRevisionFlow
                .collectAsStateWithLifecycle()
            val enabled = remember(context, rev) {
                LauncherAppConfigStore.enableMediaTextAnimation(context)
            }
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_enable_media_text_animation_title),
                description = descWithLocation(
                    stringResource(R.string.launcher_enable_media_text_animation_desc),
                ),
                active = enabled,
                settingId = settingId,
                onClick = {
                    LauncherAppConfigStore.setEnableMediaTextAnimation(context, !enabled)
                },
            )
        }

        // Панели 5 (плеер). Отключить подсветку подложки обложкой
        NEW_SETTING_ADAS_ZONE_DISABLE_COVER_COLOR -> {
            val rev by LauncherAppConfigStore.disableMediaCardCoverColorRevisionFlow
                .collectAsStateWithLifecycle()
            val disabled = remember(context, rev) {
                LauncherAppConfigStore.disableMediaCardCoverColor(context)
            }
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_disable_media_card_cover_color_title),
                description = descWithLocation(
                    stringResource(R.string.launcher_disable_media_card_cover_color_desc),
                ),
                active = disabled,
                settingId = settingId,
                onClick = {
                    LauncherAppConfigStore.setDisableMediaCardCoverColor(context, !disabled)
                },
            )
        }

        // Панели 6 (плеер). Прозрачность медиа-карточки
        NEW_SETTING_ADAS_ZONE_MEDIA_CARD_OPACITY -> {
            val rev by LauncherAppConfigStore.mediaCardAlphaRevisionFlow
                .collectAsStateWithLifecycle()
            var alpha by remember(context, rev) {
                mutableFloatStateOf(LauncherAppConfigStore.mediaCardAlpha(context))
            }
            NewSettingsSliderRow(
                label = stringResource(R.string.launcher_media_card_opacity_title),
                value = alpha,
                valueText = "${(alpha * 100f).roundToInt()}%",
                valueRange = MEDIA_CARD_ALPHA_MIN..MEDIA_CARD_ALPHA_MAX,
                description = descWithLocation(
                    stringResource(R.string.launcher_media_card_opacity_desc),
                ),
                settingId = settingId,
                onValueChange = { next -> alpha = next },
                onValueChangeFinished = {
                    LauncherAppConfigStore.setMediaCardAlpha(context, alpha)
                },
            )
        }

        // Панели 7 (плеер). Высота медиа-карточки
        NEW_SETTING_ADAS_ZONE_MEDIA_CARD_HEIGHT_SCALE -> {
            val rev by LauncherAppConfigStore.mediaCardHeightScaleRevisionFlow
                .collectAsStateWithLifecycle()
            var scale by remember(context, rev) {
                mutableFloatStateOf(LauncherAppConfigStore.mediaCardHeightScale(context))
            }
            NewSettingsSliderRow(
                label = stringResource(R.string.launcher_media_card_height_scale_title),
                value = scale,
                valueText = "${(scale * 100f).roundToInt()}%",
                valueRange = MEDIA_CARD_HEIGHT_SCALE_MIN..MEDIA_CARD_HEIGHT_SCALE_MAX,
                description = descWithLocation(
                    stringResource(R.string.launcher_media_card_height_scale_desc),
                ),
                settingId = settingId,
                onValueChange = { next -> scale = next },
                onValueChangeFinished = {
                    LauncherAppConfigStore.setMediaCardHeightScale(context, scale)
                },
            )
        }

        // Панели 6. Умная панель
        NEW_SETTING_ADAS_ZONE_SMART_PANEL -> {
            val rev by LauncherAppConfigStore.smartPanelRevisionFlow
                .collectAsStateWithLifecycle()
            val smartPanelEnabled = remember(context, rev) {
                LauncherAppConfigStore.smartPanelEnabled(context)
            }
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_smart_panel_title),
                description = descWithLocation(stringResource(R.string.launcher_smart_panel_desc)),
                active = smartPanelEnabled,
                settingId = settingId,
                onClick = {
                    LauncherAppConfigStore.setSmartPanelEnabled(context, !smartPanelEnabled)
                },
            )
        }

        // Панели 5. Панель пресетов скорости ACC в меню быстрых настроек
        NEW_SETTING_ADAS_ZONE_ACC_PRESETS_IN_QUICK_SETTINGS -> {
            val rev by LauncherAppConfigStore.accPresetsInQuickSettingsRevisionFlow
                .collectAsStateWithLifecycle()
            val visible = remember(context, rev) {
                LauncherAppConfigStore.accPresetsInQuickSettingsVisible(context)
            }
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_acc_presets_in_quick_settings_visible_title),
                description = descWithLocation(
                    stringResource(R.string.launcher_acc_presets_in_quick_settings_visible_desc),
                ),
                active = visible,
                settingId = settingId,
                onClick = {
                    LauncherAppConfigStore.setAccPresetsInQuickSettingsVisible(context, !visible)
                },
            )
        }

        // Панели 10. Скорость АСС по ограничению скорости
        NEW_SETTING_ADAS_ZONE_ACC_BY_SPEED_LIMIT -> {
            val rev by LauncherAppConfigStore.adasAccBySpeedLimitRevisionFlow
                .collectAsStateWithLifecycle()
            val enabled = remember(context, rev) {
                LauncherAppConfigStore.adasAccBySpeedLimitEnabled(context)
            }
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_adas_acc_by_speed_limit_title),
                description = descWithLocation(
                    stringResource(R.string.launcher_adas_acc_by_speed_limit_desc),
                ),
                active = enabled,
                settingId = settingId,
                onClick = {
                    LauncherAppConfigStore.setAdasAccBySpeedLimitEnabled(context, !enabled)
                },
            )
        }

        // Панели 11. Прибавка скорости к ограничению
        NEW_SETTING_ADAS_ZONE_ACC_SPEED_OFFSET -> {
            val rev by LauncherAppConfigStore.adasAccSpeedOffsetRevisionFlow
                .collectAsStateWithLifecycle()
            var offsetKm by remember(context, rev) {
                mutableFloatStateOf(LauncherAppConfigStore.adasAccSpeedOffset(context).toFloat())
            }
            NewSettingsSliderRow(
                label = stringResource(R.string.launcher_adas_acc_speed_offset_title),
                value = offsetKm,
                valueText = "+${offsetKm.roundToInt()} km/h",
                valueRange = ADAS_ACC_SPEED_OFFSET_MIN.toFloat()..ADAS_ACC_SPEED_OFFSET_MAX.toFloat(),
                steps = ADAS_ACC_SPEED_OFFSET_MAX - ADAS_ACC_SPEED_OFFSET_MIN - 1,
                description = descWithLocation(
                    stringResource(R.string.launcher_adas_acc_speed_offset_desc),
                ),
                settingId = settingId,
                onValueChange = { next ->
                    val snapped = next.roundToInt().coerceIn(
                        ADAS_ACC_SPEED_OFFSET_MIN,
                        ADAS_ACC_SPEED_OFFSET_MAX,
                    )
                    offsetKm = snapped.toFloat()
                    LauncherAppConfigStore.setAdasAccSpeedOffset(context, snapped)
                },
            )
        }

        // Панели 2. Действие при активации круиз-контроля
        NEW_SETTING_ADAS_ZONE_CRUISE_ENGAGE_ACTION -> {
            val cruiseTypeRevision by LauncherAppConfigStore.cruiseTypeRevisionFlow
                .collectAsStateWithLifecycle()
            val isConventional = remember(context, cruiseTypeRevision) {
                LauncherAppConfigStore.isConventionalCruise(context)
            }
            val rev by LauncherAppConfigStore.cruiseEngageActionRevisionFlow
                .collectAsStateWithLifecycle()
            val cruiseEngageAction = remember(context, rev) {
                LauncherAppConfigStore.cruiseEngageAction(context)
            }
            val options = buildList {
                add(
                    NewSettingsOption(
                        value = CRUISE_ENGAGE_ACTION_NONE,
                        label = stringResource(R.string.launcher_cruise_engage_action_none),
                    ),
                )
                add(
                    NewSettingsOption(
                        value = CRUISE_ENGAGE_ACTION_PRESETS,
                        label = stringResource(R.string.launcher_cruise_engage_action_presets),
                    ),
                )
                if (!isConventional) {
                    add(
                        NewSettingsOption(
                            value = CRUISE_ENGAGE_ACTION_SMART_ACC,
                            label = stringResource(R.string.launcher_cruise_engage_action_smart_acc),
                        ),
                    )
                }
            }
            NewSettingsOptionGroup(
                title = stringResource(R.string.launcher_cruise_engage_action_title),
                description = descWithLocation(
                    stringResource(R.string.launcher_cruise_engage_action_desc),
                ),
                options = options,
                selectedValue = cruiseEngageAction,
                singleRowSegmented = true,
                settingId = settingId,
                onSelect = { nextAction ->
                    LauncherAppConfigStore.setCruiseEngageAction(context, nextAction)
                },
            )
        }

        // Панели 7. Сбросить расположение панелей ADAS
        NEW_SETTING_ADAS_ZONE_RESET_PANELS_LAYOUT -> {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        horizontal = NewSettingsDesign.ControlRowPaddingHorizontal,
                        vertical = NewSettingsDesign.ControlRowPaddingVertical,
                    ),
                verticalArrangement = Arrangement.spacedBy(NewSettingsDesign.SubcategoryDescriptionTopPadding),
            ) {
                NewSettingsActionButton(
                    label = stringResource(R.string.launcher_reset_adas_panels_layout_title),
                    style = NewSettingsButtonStyle.Secondary,
                    settingId = settingId,
                    onClick = {
                        LauncherAppConfigStore.resetAdasPanelsLayout(context)
                    },
                )
                if (showLocationContext) {
                    NewSettingsHelperText(text = locationPrefix)
                }
            }
        }

        // Виджеты: Включение распознавания знаков TSR (20)
        NEW_SETTING_ADAS_ZONE_TSR_SYSTEM -> {
            val rev by LauncherAppConfigStore.tsrSystemRevisionFlow
                .collectAsStateWithLifecycle()
            val enabled = remember(context, rev) {
                LauncherAppConfigStore.tsrSystemEnabled(context)
            }
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_tsr_system_title),
                description = descWithLocation(
                    stringResource(R.string.launcher_tsr_system_desc),
                ),
                active = enabled,
                settingId = settingId,
                onClick = {
                    LauncherAppConfigStore.setTsrSystemEnabled(context, !enabled)
                },
            )
        }

        // Виджеты 3. Виджет компаса
        NEW_SETTING_ADAS_ZONE_COMPASS_WIDGET -> {
            val rev by LauncherAppConfigStore.adasCompassWidgetRevisionFlow
                .collectAsStateWithLifecycle()
            val enabled = remember(context, rev) {
                LauncherAppConfigStore.adasCompassWidgetEnabled(context)
            }
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_vs_compass_widget),
                description = descWithLocation(
                    stringResource(R.string.launcher_adas_compass_widget_desc),
                ),
                active = enabled,
                settingId = settingId,
                onClick = {
                    LauncherAppConfigStore.setAdasCompassWidgetEnabled(context, !enabled)
                },
            )
        }

        // Виджеты 3.1. Масштаб букв и цифр компаса
        NEW_SETTING_ADAS_ZONE_COMPASS_TEXT_SCALE -> {
            val rev by LauncherAppConfigStore.adasCompassTextScaleRevisionFlow
                .collectAsStateWithLifecycle()
            var scalePercent by remember(context, rev) {
                mutableFloatStateOf(
                    LauncherAppConfigStore.adasCompassTextScalePercent(context).toFloat(),
                )
            }
            val displayPercent = scalePercent.roundToInt()
            val valueText = if (displayPercent > 0) "+$displayPercent%" else "$displayPercent%"
            NewSettingsSliderRow(
                label = stringResource(R.string.launcher_adas_compass_text_scale_title),
                value = scalePercent,
                valueText = valueText,
                valueRange = ADAS_COMPASS_TEXT_SCALE_MIN_PERCENT.toFloat()..
                    ADAS_COMPASS_TEXT_SCALE_MAX_PERCENT.toFloat(),
                steps = (ADAS_COMPASS_TEXT_SCALE_MAX_PERCENT - ADAS_COMPASS_TEXT_SCALE_MIN_PERCENT) /
                    ADAS_COMPASS_TEXT_SCALE_STEP_PERCENT - 1,
                description = descWithLocation(
                    stringResource(R.string.launcher_adas_compass_text_scale_desc),
                ),
                settingId = settingId,
                onValueChange = { next ->
                    val snapped = LauncherAppConfigStore.snapAdasCompassTextScalePercent(
                        next.roundToInt(),
                    )
                    scalePercent = snapped.toFloat()
                    LauncherAppConfigStore.setAdasCompassTextScalePercent(context, snapped)
                },
            )
        }

        // Виджеты 4. Классический виджет распознавания знаков
        NEW_SETTING_ADAS_ZONE_CLASSIC_SPEED_LIMIT_WIDGET -> {
            val rev by LauncherAppConfigStore.classicSpeedLimitRevisionFlow
                .collectAsStateWithLifecycle()
            val enabled = remember(context, rev) {
                LauncherAppConfigStore.classicSpeedLimitVisible(context)
            }
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_classic_speed_limit_title),
                description = descWithLocation(
                    stringResource(R.string.launcher_classic_speed_limit_desc),
                ),
                active = enabled,
                settingId = settingId,
                onClick = {
                    LauncherAppConfigStore.setClassicSpeedLimitVisible(context, !enabled)
                },
            )
        }

        // Виджеты 5. Звук при превышении скорости
        NEW_SETTING_ADAS_ZONE_SPEED_LIMIT_WARNING_SOUND -> {
            val rev by LauncherAppConfigStore.speedLimitWarningSoundRevisionFlow
                .collectAsStateWithLifecycle()
            val enabled = remember(context, rev) {
                LauncherAppConfigStore.speedLimitWarningSoundEnabled(context)
            }
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_speed_limit_warning_sound_title),
                description = descWithLocation(
                    stringResource(R.string.launcher_speed_limit_warning_sound_desc),
                ),
                active = enabled,
                settingId = settingId,
                onClick = {
                    val next = !enabled
                    LauncherAppConfigStore.setSpeedLimitWarningSoundEnabled(context, next)
                    if (!next) {
                        SpeedWarningAudioPlayer.stop()
                    }
                },
            )
        }

        // Виджеты 5.1. Прибавка скорости для звукового оповещения
        NEW_SETTING_ADAS_ZONE_SPEED_LIMIT_WARNING_SOUND_OFFSET -> {
            val rev by LauncherAppConfigStore.speedLimitWarningSoundOffsetRevisionFlow
                .collectAsStateWithLifecycle()
            var offsetKm by remember(context, rev) {
                mutableFloatStateOf(
                    LauncherAppConfigStore.speedLimitWarningSoundOffset(context).toFloat(),
                )
            }
            NewSettingsSliderRow(
                label = stringResource(R.string.launcher_speed_limit_warning_sound_offset_title),
                value = offsetKm,
                valueText = "+${stringResource(R.string.launcher_cruise_preset_value, offsetKm.roundToInt())}",
                valueRange = SPEED_LIMIT_WARNING_SOUND_OFFSET_MIN.toFloat()..
                    SPEED_LIMIT_WARNING_SOUND_OFFSET_MAX.toFloat(),
                steps = SPEED_LIMIT_WARNING_SOUND_OFFSET_MAX - SPEED_LIMIT_WARNING_SOUND_OFFSET_MIN - 1,
                description = descWithLocation(
                    stringResource(R.string.launcher_speed_limit_warning_sound_offset_desc),
                ),
                settingId = settingId,
                onValueChange = { next ->
                    val snapped = LauncherAppConfigStore.clampSpeedLimitWarningSoundOffset(
                        next.roundToInt(),
                    )
                    offsetKm = snapped.toFloat()
                    LauncherAppConfigStore.setSpeedLimitWarningSoundOffset(context, snapped)
                },
            )
        }

        // Виджеты 5.2. Звуковой канал и тест оповещения о превышении скорости
        NEW_SETTING_ADAS_ZONE_SPEED_LIMIT_WARNING_SOUND_CHANNEL -> {
            val rev by LauncherAppConfigStore.speedLimitWarningSoundChannelRevisionFlow
                .collectAsStateWithLifecycle()
            val channel = remember(context, rev) {
                LauncherAppConfigStore.speedLimitWarningSoundChannel(context)
            }
            val options = listOf(
                NewSettingsOption(
                    value = SPEED_LIMIT_WARNING_SOUND_CHANNEL_MEDIA,
                    label = stringResource(R.string.launcher_speed_limit_warning_sound_channel_media),
                ),
                NewSettingsOption(
                    value = SPEED_LIMIT_WARNING_SOUND_CHANNEL_NAVIGATION,
                    label = stringResource(R.string.launcher_speed_limit_warning_sound_channel_navigation),
                ),
            )
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(NewSettingsDesign.CardRowListSpacing),
            ) {
                NewSettingsOptionGroup(
                    title = stringResource(R.string.launcher_speed_limit_warning_sound_channel_title),
                    description = descWithLocation(
                        stringResource(R.string.launcher_speed_limit_warning_sound_channel_desc),
                    ),
                    options = options,
                    selectedValue = channel,
                    singleRowSegmented = true,
                    settingId = settingId,
                    onSelect = { nextChannel ->
                        LauncherAppConfigStore.setSpeedLimitWarningSoundChannel(context, nextChannel)
                        SpeedWarningAudioPlayer.init(context)
                    },
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            horizontal = NewSettingsDesign.ControlRowPaddingHorizontal,
                            vertical = NewSettingsDesign.ControlRowPaddingVertical,
                        ),
                ) {
                    NewSettingsActionButton(
                        label = stringResource(R.string.launcher_speed_limit_warning_sound_test_button),
                        style = NewSettingsButtonStyle.Secondary,
                        onClick = {
                            SpeedWarningAudioPlayer.play(context)
                        },
                    )
                }
            }
        }

        // Яндекс Навигатор (МОД) 5. Расширенная интеграция с Навигатором
        NEW_SETTING_ADAS_ZONE_MONJARO_STUB_INSTALL -> {
            val isStubInstalled = rememberMonjaroStubInstalledState()
            var isInstalling by remember { mutableStateOf(false) }
            val (resolvedFavorite, resolvedToggleFavorite) = rememberResolvedFavoriteProps(
                settingId = settingId,
                isFavoriteOverride = null,
                onToggleFavoriteOverride = null,
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = NewSettingsDesign.ControlRowMinHeight)
                    .padding(
                        horizontal = NewSettingsDesign.ControlRowPaddingHorizontal,
                        vertical = NewSettingsDesign.ControlRowPaddingVertical,
                    ),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = NewSettingsDesign.ControlLabelEndPadding),
                    verticalArrangement = Arrangement.spacedBy(NewSettingsDesign.SubcategoryDescriptionTopPadding),
                ) {
                    NewSettingsControlTitle(
                        text = stringResource(R.string.launcher_monjaro_stub_install_title),
                        color = NewSettingsDesign.TextPrimaryColor,
                        isFavorite = resolvedFavorite,
                        onToggleFavorite = resolvedToggleFavorite,
                    )
                    val desc = descWithLocation(
                        stringResource(R.string.launcher_monjaro_stub_install_desc),
                    )
                    if (!desc.isNullOrBlank()) {
                        Text(
                            text = desc,
                            color = NewSettingsDesign.TextMutedColor,
                            fontSize = NewSettingsDesign.HelperTextSize,
                        )
                    }
                }
                val canClick = !isStubInstalled && !isInstalling
                val btnBg = when {
                    isStubInstalled -> Color(0xFF10B981).copy(alpha = 0.2f)
                    isInstalling -> NewSettingsDesign.AccentColor.copy(alpha = 0.3f)
                    else -> NewSettingsDesign.AccentColor
                }
                val btnTextColor = when {
                    isStubInstalled -> Color(0xFF10B981)
                    isInstalling -> NewSettingsDesign.TextMutedColor
                    else -> NewSettingsDesign.OnAccentColor
                }
                val wrappedOnClick = rememberWrappedOnClick {
                    isInstalling = true
                    MonjaroStubInstaller.install(context) {
                        isInstalling = false
                        val installedNow = MonjaroStubInstaller.checkInstalled(context)
                        monjaroStubRefreshRevision++
                        if (installedNow) {
                            LauncherAppConfigStore.setNavBgLanesVisible(context, true)
                            LauncherAppConfigStore.setNavBgMinimapVisible(context, true)
                        }
                    }
                }
                Box(
                    modifier = Modifier
                        .heightIn(min = NewSettingsDesign.OptionChipMinHeight)
                        .clip(RoundedCornerShape(NewSettingsDesign.OptionChipCornerRadius))
                        .background(btnBg)
                        .then(
                            if (canClick) Modifier.clickable(onClick = wrappedOnClick)
                            else Modifier,
                        )
                        .padding(
                            horizontal = NewSettingsDesign.OptionChipPaddingHorizontal,
                            vertical = NewSettingsDesign.OptionChipPaddingVertical,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = when {
                            isStubInstalled -> "✓ " + stringResource(R.string.launcher_monjaro_stub_btn_installed)
                            isInstalling -> stringResource(R.string.new_settings_adas_zone_monjaro_stub_installing)
                            else -> stringResource(R.string.launcher_monjaro_stub_btn_install)
                        },
                        color = btnTextColor,
                        fontSize = NewSettingsDesign.OptionChipTextSize,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }

        // Яндекс Навигатор 1. Скрывать виджеты когда навигатор на экране
        NEW_SETTING_ADAS_ZONE_NAV_HIDE_WIDGETS_ON_SCREEN -> {
            val rev by LauncherAppConfigStore.navHideWidgetsOnScreenRevisionFlow
                .collectAsStateWithLifecycle()
            val enabled = remember(context, rev) {
                LauncherAppConfigStore.navHideWidgetsOnScreen(context)
            }
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_nav_hide_widgets_on_screen_title),
                description = descWithLocation(
                    stringResource(R.string.launcher_nav_hide_widgets_on_screen_desc),
                ),
                active = enabled,
                settingId = settingId,
                onClick = {
                    LauncherAppConfigStore.setNavHideWidgetsOnScreen(context, !enabled)
                },
            )
        }

        // Яндекс Навигатор 3. Блок времени и расстояния (ETA)
        NEW_SETTING_ADAS_ZONE_NAV_BG_ETA -> {
            val rev by LauncherAppConfigStore.navBgEtaRevisionFlow
                .collectAsStateWithLifecycle()
            val visible = remember(context, rev) {
                LauncherAppConfigStore.navBgEtaVisible(context)
            }
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_nav_bg_eta_title),
                description = descWithLocation(
                    stringResource(R.string.launcher_nav_bg_eta_desc),
                ),
                active = visible,
                settingId = settingId,
                onClick = {
                    LauncherAppConfigStore.setNavBgEtaVisible(context, !visible)
                },
            )
        }

        // Яндекс Навигатор 6. Скорость и ограничение
        NEW_SETTING_ADAS_ZONE_NAV_SPEED -> {
            val rev by LauncherAppConfigStore.navSpeedRevisionFlow
                .collectAsStateWithLifecycle()
            val visible = remember(context, rev) {
                LauncherAppConfigStore.navSpeedVisible(context)
            }
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_nav_speed_title),
                description = descWithLocation(
                    stringResource(R.string.launcher_nav_speed_desc),
                ),
                active = visible,
                settingId = settingId,
                onClick = {
                    LauncherAppConfigStore.setNavSpeedVisible(context, !visible)
                },
            )
        }

        // Яндекс Навигатор 7. Следующий светофор
        NEW_SETTING_ADAS_ZONE_NAV_TRAFFIC_LIGHT -> {
            val rev by LauncherAppConfigStore.navTrafficLightRevisionFlow
                .collectAsStateWithLifecycle()
            val visible = remember(context, rev) {
                LauncherAppConfigStore.navTrafficLightVisible(context)
            }
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_nav_traffic_light_title),
                description = descWithLocation(
                    stringResource(R.string.launcher_nav_traffic_light_desc),
                ),
                active = visible,
                settingId = settingId,
                onClick = {
                    LauncherAppConfigStore.setNavTrafficLightVisible(context, !visible)
                },
            )
        }

        // Яндекс Навигатор 8. Масштаб виджета светофора
        NEW_SETTING_ADAS_ZONE_NAV_TRAFFIC_LIGHT_SCALE -> {
            val rev by LauncherAppConfigStore.navTrafficLightScaleRevisionFlow
                .collectAsStateWithLifecycle()
            var scaleRatio by remember(context, rev) {
                mutableFloatStateOf(LauncherAppConfigStore.navTrafficLightScale(context))
            }
            NewSettingsSliderRow(
                label = stringResource(R.string.launcher_nav_traffic_light_scale_title),
                value = scaleRatio,
                valueText = "${(scaleRatio * 100).roundToInt()}%",
                valueRange = 0.5f..1.5f,
                steps = 9,
                description = descWithLocation(
                    stringResource(R.string.launcher_nav_traffic_light_scale_desc),
                ),
                settingId = settingId,
                onValueChange = { next ->
                    val snapped = ((next * 20f).roundToInt() / 20f).coerceIn(0.5f, 1.5f)
                    scaleRatio = snapped
                    LauncherAppConfigStore.setNavTrafficLightScale(context, snapped)
                },
            )
        }

        // Яндекс Навигатор 10. Полосы или следующий поворот (2-в-1)
        NEW_SETTING_ADAS_ZONE_NAV_BG_LANES_OR_TURN -> {
            val isStubInstalled = rememberMonjaroStubInstalledState()
            val rev by LauncherAppConfigStore.navBgLanesOrTurnRevisionFlow
                .collectAsStateWithLifecycle()
            val visible = remember(context, rev) {
                LauncherAppConfigStore.navBgLanesOrTurnVisible(context)
            }
            val baseDesc = if (!isStubInstalled) {
                stringResource(R.string.launcher_monjaro_stub_required_hint) + " · " +
                    stringResource(R.string.launcher_nav_bg_lanes_or_turn_desc)
            } else {
                stringResource(R.string.launcher_nav_bg_lanes_or_turn_desc)
            }
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_nav_bg_lanes_or_turn_title),
                description = descWithLocation(baseDesc),
                active = visible,
                settingId = settingId,
                onClick = {
                    LauncherAppConfigStore.setNavBgLanesOrTurnVisible(context, !visible)
                },
            )
        }

        // Яндекс Навигатор 11. Масштаб виджета «Полосы или следующий поворот»
        NEW_SETTING_ADAS_ZONE_NAV_BG_LANES_OR_TURN_SCALE -> {
            val rev by LauncherAppConfigStore.navBgLanesOrTurnRevisionFlow
                .collectAsStateWithLifecycle()
            var scalePercent by remember(context, rev) {
                mutableFloatStateOf(
                    LauncherAppConfigStore.navBgLanesOrTurnScalePercent(context).toFloat(),
                )
            }
            val displayPercent = scalePercent.roundToInt()
            val valueText = if (displayPercent > 0) "+$displayPercent%" else "$displayPercent%"
            NewSettingsSliderRow(
                label = stringResource(R.string.launcher_nav_bg_lanes_or_turn_scale_title),
                value = scalePercent,
                valueText = valueText,
                valueRange = NAV_BG_LANES_OR_TURN_SCALE_MIN_PERCENT.toFloat()..
                    NAV_BG_LANES_OR_TURN_SCALE_MAX_PERCENT.toFloat(),
                steps = (NAV_BG_LANES_OR_TURN_SCALE_MAX_PERCENT - NAV_BG_LANES_OR_TURN_SCALE_MIN_PERCENT) /
                    NAV_BG_LANES_OR_TURN_SCALE_STEP_PERCENT - 1,
                description = descWithLocation(
                    stringResource(R.string.launcher_nav_bg_lanes_or_turn_scale_desc),
                ),
                settingId = settingId,
                onValueChange = { next ->
                    val clamped = next.roundToInt().coerceIn(
                        NAV_BG_LANES_OR_TURN_SCALE_MIN_PERCENT,
                        NAV_BG_LANES_OR_TURN_SCALE_MAX_PERCENT,
                    )
                    val snapped = NAV_BG_LANES_OR_TURN_SCALE_MIN_PERCENT +
                        ((clamped - NAV_BG_LANES_OR_TURN_SCALE_MIN_PERCENT +
                            NAV_BG_LANES_OR_TURN_SCALE_STEP_PERCENT / 2) /
                            NAV_BG_LANES_OR_TURN_SCALE_STEP_PERCENT) *
                        NAV_BG_LANES_OR_TURN_SCALE_STEP_PERCENT
                    scalePercent = snapped.toFloat()
                    LauncherAppConfigStore.setNavBgLanesOrTurnScalePercent(context, snapped)
                },
            )
        }

        // Яндекс Навигатор 13. Миникарта
        NEW_SETTING_ADAS_ZONE_NAV_BG_MINIMAP -> {
            val isStubInstalled = rememberMonjaroStubInstalledState()
            val rev by LauncherAppConfigStore.navBgMinimapRevisionFlow
                .collectAsStateWithLifecycle()
            val visible = remember(context, rev) {
                LauncherAppConfigStore.navBgMinimapVisible(context)
            }
            val baseDesc = if (!isStubInstalled) {
                stringResource(R.string.launcher_monjaro_stub_required_hint) + " · " +
                    stringResource(R.string.launcher_nav_bg_minimap_desc)
            } else {
                stringResource(R.string.launcher_nav_bg_minimap_desc)
            }
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_nav_bg_minimap_title),
                description = descWithLocation(baseDesc),
                active = visible && isStubInstalled,
                settingId = settingId,
                onClick = {
                    if (isStubInstalled) {
                        val next = !visible
                        LauncherAppConfigStore.setNavBgMinimapVisible(context, next)
                        if (next) {
                            val density = context.resources.displayMetrics.density
                            val resolutionPercent =
                                LauncherAppConfigStore.navBgMinimapResolutionPercent(context)
                            val widthPx = YandexNavRepository.scaleMinimapDimensionPx(
                                (180 * density).toInt(),
                                resolutionPercent,
                            )
                            val heightPx = YandexNavRepository.scaleMinimapDimensionPx(
                                (LauncherAppConfigStore.navBgMinimapHeightDp(context) * density).toInt(),
                                resolutionPercent,
                            )
                            val is3d = LauncherAppConfigStore.navBgMinimap3dEnabled(context)
                            val autoZoom = LauncherAppConfigStore.navBgMinimapAutoZoomEnabled(context)
                            val speed = vad.dashing.tbox.CanDataRepository.carSpeed.value ?: 0f
                            val zoom = YandexNavRepository.resolveMinimapZoomForSpeed(speed, autoZoom)
                            YandexNavRepository.enableMinimap(
                                context = context,
                                widthPx = widthPx,
                                heightPx = heightPx,
                                zoom = zoom,
                                viewMode = if (is3d) 1 else 0,
                            )
                        } else {
                            YandexNavRepository.disableMinimap(context)
                        }
                    } else {
                        MonjaroStubInstaller.install(context) {
                            monjaroStubRefreshRevision++
                        }
                    }
                },
            )
        }

        // Яндекс Навигатор 14. Прозрачность миникарты
        NEW_SETTING_ADAS_ZONE_NAV_BG_MINIMAP_TRANSPARENCY -> {
            val rev by LauncherAppConfigStore.navBgMinimapRevisionFlow
                .collectAsStateWithLifecycle()
            var transparency by remember(context, rev) {
                mutableFloatStateOf(LauncherAppConfigStore.navBgMinimapTransparency(context).toFloat())
            }
            NewSettingsSliderRow(
                label = stringResource(R.string.launcher_nav_bg_minimap_transparency_title),
                value = transparency,
                valueText = "${transparency.roundToInt()}%",
                valueRange = NAV_BG_MINIMAP_TRANSPARENCY_MIN.toFloat()..
                    NAV_BG_MINIMAP_TRANSPARENCY_MAX.toFloat(),
                steps = NAV_BG_MINIMAP_TRANSPARENCY_MAX - NAV_BG_MINIMAP_TRANSPARENCY_MIN - 1,
                description = descWithLocation(
                    stringResource(R.string.launcher_nav_bg_minimap_transparency_desc),
                ),
                settingId = settingId,
                onValueChange = { next ->
                    val snapped = next.roundToInt().coerceIn(
                        NAV_BG_MINIMAP_TRANSPARENCY_MIN,
                        NAV_BG_MINIMAP_TRANSPARENCY_MAX,
                    )
                    transparency = snapped.toFloat()
                },
                onValueChangeFinished = {
                    LauncherAppConfigStore.setNavBgMinimapTransparency(
                        context,
                        transparency.roundToInt().coerceIn(
                            NAV_BG_MINIMAP_TRANSPARENCY_MIN,
                            NAV_BG_MINIMAP_TRANSPARENCY_MAX,
                        ),
                    )
                },
            )
        }

        // Яндекс Навигатор 15. Высота миникарты
        NEW_SETTING_ADAS_ZONE_NAV_BG_MINIMAP_HEIGHT -> {
            val rev by LauncherAppConfigStore.navBgMinimapRevisionFlow
                .collectAsStateWithLifecycle()
            var heightDp by remember(context, rev) {
                mutableFloatStateOf(LauncherAppConfigStore.navBgMinimapHeightDp(context).toFloat())
            }
            NewSettingsSliderRow(
                label = stringResource(R.string.launcher_nav_bg_minimap_height_title),
                value = heightDp,
                valueText = "${heightDp.roundToInt()} dp",
                valueRange = NAV_BG_MINIMAP_HEIGHT_MIN_DP.toFloat()..
                    NAV_BG_MINIMAP_HEIGHT_MAX_DP.toFloat(),
                steps = (NAV_BG_MINIMAP_HEIGHT_MAX_DP - NAV_BG_MINIMAP_HEIGHT_MIN_DP) /
                    NAV_BG_MINIMAP_HEIGHT_STEP_DP - 1,
                description = descWithLocation(
                    stringResource(R.string.launcher_nav_bg_minimap_height_desc),
                ),
                settingId = settingId,
                onValueChange = { next ->
                    val snapped = NAV_BG_MINIMAP_HEIGHT_MIN_DP +
                        ((next - NAV_BG_MINIMAP_HEIGHT_MIN_DP) / NAV_BG_MINIMAP_HEIGHT_STEP_DP)
                            .roundToInt() * NAV_BG_MINIMAP_HEIGHT_STEP_DP
                    heightDp = snapped.toFloat()
                    LauncherAppConfigStore.setNavBgMinimapHeightDp(context, snapped)
                },
            )
        }

        // Яндекс Навигатор 16. Разрешение миникарты
        NEW_SETTING_ADAS_ZONE_NAV_BG_MINIMAP_RESOLUTION -> {
            val rev by LauncherAppConfigStore.navBgMinimapRevisionFlow
                .collectAsStateWithLifecycle()
            var resolutionPercent by remember(context, rev) {
                mutableFloatStateOf(
                    LauncherAppConfigStore.navBgMinimapResolutionPercent(context).toFloat(),
                )
            }
            NewSettingsSliderRow(
                label = stringResource(R.string.launcher_nav_bg_minimap_resolution_title),
                value = resolutionPercent,
                valueText = "${resolutionPercent.roundToInt()}%",
                valueRange = NAV_BG_MINIMAP_RESOLUTION_MIN_PERCENT.toFloat()..
                    NAV_BG_MINIMAP_RESOLUTION_MAX_PERCENT.toFloat(),
                steps = (NAV_BG_MINIMAP_RESOLUTION_MAX_PERCENT -
                    NAV_BG_MINIMAP_RESOLUTION_MIN_PERCENT) /
                    NAV_BG_MINIMAP_RESOLUTION_STEP_PERCENT - 1,
                description = descWithLocation(
                    stringResource(R.string.launcher_nav_bg_minimap_resolution_desc),
                ),
                settingId = settingId,
                onValueChange = { next ->
                    val snapped = (
                        NAV_BG_MINIMAP_RESOLUTION_MIN_PERCENT +
                            ((next - NAV_BG_MINIMAP_RESOLUTION_MIN_PERCENT) /
                                NAV_BG_MINIMAP_RESOLUTION_STEP_PERCENT).roundToInt() *
                            NAV_BG_MINIMAP_RESOLUTION_STEP_PERCENT
                        ).coerceIn(
                        NAV_BG_MINIMAP_RESOLUTION_MIN_PERCENT,
                        NAV_BG_MINIMAP_RESOLUTION_MAX_PERCENT,
                    )
                    resolutionPercent = snapped.toFloat()
                },
                onValueChangeFinished = {
                    LauncherAppConfigStore.setNavBgMinimapResolutionPercent(
                        context,
                        resolutionPercent.roundToInt(),
                    )
                },
            )
        }

        // Яндекс Навигатор 17. Качество фильтрации миникарты
        NEW_SETTING_ADAS_ZONE_NAV_BG_MINIMAP_FILTER_QUALITY -> {
            val rev by LauncherAppConfigStore.navBgMinimapRevisionFlow
                .collectAsStateWithLifecycle()
            val quality = remember(context, rev) {
                LauncherAppConfigStore.navBgMinimapFilterQuality(context)
            }
            val options = listOf(
                NewSettingsOption(
                    value = NAV_BG_MINIMAP_FILTER_QUALITY_LOW,
                    label = stringResource(R.string.launcher_nav_bg_minimap_filter_quality_low),
                ),
                NewSettingsOption(
                    value = NAV_BG_MINIMAP_FILTER_QUALITY_HIGH,
                    label = stringResource(R.string.launcher_nav_bg_minimap_filter_quality_high),
                ),
            )
            NewSettingsOptionGroup(
                title = stringResource(R.string.launcher_nav_bg_minimap_filter_quality_title),
                description = descWithLocation(
                    stringResource(R.string.launcher_nav_bg_minimap_filter_quality_desc),
                ),
                options = options,
                selectedValue = quality,
                singleRowSegmented = true,
                settingId = settingId,
                onSelect = { nextQuality ->
                    LauncherAppConfigStore.setNavBgMinimapFilterQuality(context, nextQuality)
                },
            )
        }

        // Яндекс Навигатор 18. 3D-вид миникарты
        NEW_SETTING_ADAS_ZONE_NAV_BG_MINIMAP_3D -> {
            val rev by LauncherAppConfigStore.navBgMinimapRevisionFlow
                .collectAsStateWithLifecycle()
            val enabled = remember(context, rev) {
                LauncherAppConfigStore.navBgMinimap3dEnabled(context)
            }
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_nav_bg_minimap_3d_title),
                description = descWithLocation(
                    stringResource(R.string.launcher_nav_bg_minimap_3d_desc),
                ),
                active = enabled,
                settingId = settingId,
                onClick = {
                    LauncherAppConfigStore.setNavBgMinimap3dEnabled(context, !enabled)
                },
            )
        }

        // Яндекс Навигатор 19. Автозум миникарты от скорости
        NEW_SETTING_ADAS_ZONE_NAV_BG_MINIMAP_AUTO_ZOOM -> {
            val rev by LauncherAppConfigStore.navBgMinimapRevisionFlow
                .collectAsStateWithLifecycle()
            val enabled = remember(context, rev) {
                LauncherAppConfigStore.navBgMinimapAutoZoomEnabled(context)
            }
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_nav_bg_minimap_auto_zoom_title),
                description = descWithLocation(
                    stringResource(R.string.launcher_nav_bg_minimap_auto_zoom_desc),
                ),
                active = enabled,
                settingId = settingId,
                onClick = {
                    LauncherAppConfigStore.setNavBgMinimapAutoZoomEnabled(context, !enabled)
                },
            )
        }

        // Яндекс Навигатор 20. Не показывать миникарту при включенном АСС
        NEW_SETTING_ADAS_ZONE_NAV_BG_MINIMAP_HIDE_ON_ACC -> {
            val rev by LauncherAppConfigStore.navBgMinimapRevisionFlow
                .collectAsStateWithLifecycle()
            val enabled = remember(context, rev) {
                LauncherAppConfigStore.navBgMinimapHideOnAccEnabled(context)
            }
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_nav_bg_minimap_hide_on_acc_title),
                description = descWithLocation(
                    stringResource(R.string.launcher_nav_bg_minimap_hide_on_acc_desc),
                ),
                active = enabled,
                settingId = settingId,
                onClick = {
                    LauncherAppConfigStore.setNavBgMinimapHideOnAccEnabled(context, !enabled)
                },
            )
        }

        // Шины 1. Показывать только при низком давлении
        NEW_SETTING_ADAS_ZONE_TIRE_PRESSURE_ONLY_LOW -> {
            val rev by LauncherAppConfigStore.tirePressureConfigRevisionFlow
                .collectAsStateWithLifecycle()
            val enabled = remember(context, rev) {
                LauncherAppConfigStore.tirePressureOnlyLow(context)
            }
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_vs_tire_pressure_only_low),
                description = descWithLocation(),
                active = enabled,
                settingId = settingId,
                onClick = {
                    LauncherAppConfigStore.setTirePressureOnlyLow(context, !enabled)
                },
            )
        }

        // Шины 9. Порог низкого давления
        NEW_SETTING_ADAS_ZONE_TIRE_PRESSURE_THRESHOLD -> {
            val rev by LauncherAppConfigStore.tirePressureConfigRevisionFlow
                .collectAsStateWithLifecycle()
            var threshold by remember(context, rev) {
                mutableFloatStateOf(LauncherAppConfigStore.tirePressureLowThreshold(context))
            }
            NewSettingsSliderRow(
                label = stringResource(R.string.launcher_vs_tire_pressure_threshold),
                value = threshold,
                valueText = "${valueToString(threshold, 1)} bar",
                valueRange = 1.8f..2.4f,
                steps = 5,
                description = descWithLocation(),
                settingId = settingId,
                onValueChange = { next ->
                    val rounded = (next * 10f).roundToInt() / 10f
                    threshold = rounded
                    LauncherAppConfigStore.setTirePressureLowThreshold(context, rounded)
                },
            )
        }

        // Шины 2. Показывать только при виде сверху
        NEW_SETTING_ADAS_ZONE_TIRE_PRESSURE_ONLY_TOP_VIEW -> {
            val rev by LauncherAppConfigStore.tirePressureConfigRevisionFlow
                .collectAsStateWithLifecycle()
            val enabled = remember(context, rev) {
                LauncherAppConfigStore.tirePressureOnlyTopView(context)
            }
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_vs_tire_pressure_only_top_view),
                description = descWithLocation(),
                active = enabled,
                settingId = settingId,
                onClick = {
                    LauncherAppConfigStore.setTirePressureOnlyTopView(context, !enabled)
                },
            )
        }

        // Шины 3. Показ на модели в настройках
        NEW_SETTING_ADAS_ZONE_TIRE_PRESSURE_ALWAYS_IN_SETTINGS -> {
            val rev by LauncherAppConfigStore.tirePressureConfigRevisionFlow
                .collectAsStateWithLifecycle()
            val enabled = remember(context, rev) {
                LauncherAppConfigStore.tirePressureAlwaysInSettings(context)
            }
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_vs_tire_pressure_always_in_settings),
                description = descWithLocation(),
                active = enabled,
                settingId = settingId,
                onClick = {
                    LauncherAppConfigStore.setTirePressureAlwaysInSettings(context, !enabled)
                },
            )
        }

        // Шины 6. Температура в шинах
        NEW_SETTING_ADAS_ZONE_TIRE_PRESSURE_SHOW_TEMPERATURE -> {
            val rev by LauncherAppConfigStore.tirePressureConfigRevisionFlow
                .collectAsStateWithLifecycle()
            val enabled = remember(context, rev) {
                LauncherAppConfigStore.tirePressureShowTemperature(context)
            }
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_vs_tire_pressure_show_temperature),
                description = descWithLocation(),
                active = enabled,
                settingId = settingId,
                onClick = {
                    LauncherAppConfigStore.setTirePressureShowTemperature(context, !enabled)
                },
            )
        }

        // Шины 5. Отображение сотых доль давления
        NEW_SETTING_ADAS_ZONE_TIRE_PRESSURE_SHOW_HUNDREDTHS -> {
            val rev by LauncherAppConfigStore.tirePressureConfigRevisionFlow
                .collectAsStateWithLifecycle()
            val enabled = remember(context, rev) {
                LauncherAppConfigStore.tirePressureShowHundredths(context)
            }
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_vs_tire_pressure_show_hundredths),
                description = descWithLocation(),
                active = enabled,
                settingId = settingId,
                onClick = {
                    LauncherAppConfigStore.setTirePressureShowHundredths(context, !enabled)
                },
            )
        }

        // Шины 8. Форма плашек шин
        NEW_SETTING_ADAS_ZONE_TIRE_PRESSURE_BADGE_SHAPE -> {
            val rev by LauncherAppConfigStore.tirePressureConfigRevisionFlow
                .collectAsStateWithLifecycle()
            val badgeShape = remember(context, rev) {
                LauncherAppConfigStore.tirePressureBadgeShape(context)
            }
            val options = listOf(
                NewSettingsOption(
                    value = LauncherTireBadgeShape.RECTANGLE,
                    label = stringResource(R.string.launcher_vs_tire_pressure_shape_rectangle),
                ),
                NewSettingsOption(
                    value = LauncherTireBadgeShape.ROUND,
                    label = stringResource(R.string.launcher_vs_tire_pressure_shape_round),
                ),
            )
            NewSettingsOptionGroup(
                title = stringResource(R.string.launcher_vs_tire_pressure_badge_shape),
                description = descWithLocation(),
                options = options,
                selectedValue = badgeShape,
                singleRowSegmented = true,
                settingId = settingId,
                onSelect = { nextShape ->
                    LauncherAppConfigStore.setTirePressureBadgeShape(context, nextShape)
                },
            )
        }

        // Шины 4. Инерция плашек при движении
        NEW_SETTING_ADAS_ZONE_TIRE_PRESSURE_INERTIA_ANIMATION -> {
            val rev by LauncherAppConfigStore.tirePressureConfigRevisionFlow
                .collectAsStateWithLifecycle()
            val enabled = remember(context, rev) {
                LauncherAppConfigStore.tirePressureInertiaAnimationEnabled(context)
            }
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_vs_tire_pressure_inertia_animation),
                description = descWithLocation(),
                active = enabled,
                settingId = settingId,
                onClick = {
                    LauncherAppConfigStore.setTirePressureInertiaAnimationEnabled(context, !enabled)
                },
            )
        }
    }
}

private data class AdasPanelSelectorItem(
    val id: String,
    val title: String,
    val content: @Composable () -> Unit,
)

@Composable
private fun NewSettingsAdasPanelsSelectorControl(
    description: String?,
    settingId: String,
) {
    val context = LocalContext.current
    val enabledPanelsRevision by LauncherAppConfigStore.enabledAdasPanelsRevisionFlow
        .collectAsStateWithLifecycle()
    val enabledPanels = remember(context, enabledPanelsRevision) {
        LauncherAppConfigStore.enabledAdasPanels(context)
    }
    val customPanelsRevision by LauncherAppConfigStore.customAdasPanelsRevisionFlow
        .collectAsStateWithLifecycle()
    val customPanels = remember(context, customPanelsRevision) {
        LauncherAppConfigStore.customAdasPanels(context)
    }
    val (resolvedFavorite, resolvedToggleFavorite) = rememberResolvedFavoriteProps(
        settingId = settingId,
        isFavoriteOverride = null,
        onToggleFavoriteOverride = null,
    )

    val titleAssist = stringResource(R.string.new_settings_adas_panel_title_assist)
    val titleAccPresets = stringResource(R.string.new_settings_adas_panel_title_acc_presets)
    val titleNgpLkaLdw = stringResource(R.string.new_settings_adas_panel_title_ngp_lka_ldw)
    val titleLanes = stringResource(R.string.new_settings_adas_panel_title_lanes)
    val titleDriveMode = stringResource(R.string.new_settings_adas_panel_title_drive_mode)
    val titleChassis = stringResource(R.string.new_settings_adas_panel_title_chassis)
    val titleRadars = stringResource(R.string.new_settings_adas_panel_title_radars)
    val titleLights = stringResource(R.string.new_settings_adas_panel_title_lights)
    val titleBodyControls = stringResource(R.string.new_settings_adas_panel_title_body_controls)
    val titleWipers = stringResource(R.string.new_settings_adas_panel_title_wipers)
    val titleCarColor = stringResource(R.string.new_settings_adas_panel_title_car_color)
    val titleCamdControls = stringResource(R.string.new_settings_adas_panel_title_camd_controls)

    val panelItems = remember(
        titleAssist,
        titleAccPresets,
        titleNgpLkaLdw,
        titleLanes,
        titleDriveMode,
        titleChassis,
        titleRadars,
        titleLights,
        titleBodyControls,
        titleWipers,
        titleCarColor,
        titleCamdControls,
        customPanels,
    ) {
        listOf(
            // Row 1
            AdasPanelSelectorItem(
                id = "assist",
                title = titleAssist,
                content = { AdasAssistCompositeMiniature() },
            ),
            AdasPanelSelectorItem(
                id = "acc_presets",
                title = titleAccPresets,
                content = { MiniatureAccPresets() },
            ),
            AdasPanelSelectorItem(
                id = "ngp_lka_ldw",
                title = titleNgpLkaLdw,
                content = { MiniatureNgpLkaLdw() },
            ),
            AdasPanelSelectorItem(
                id = "lanes",
                title = titleLanes,
                content = { MiniatureLanes() },
            ),
            // Row 2
            AdasPanelSelectorItem(
                id = "drive_mode",
                title = titleDriveMode,
                content = { AdasDriveModeCompositeMiniature() },
            ),
            AdasPanelSelectorItem(
                id = "chassis",
                title = titleChassis,
                content = { MiniatureChassis() },
            ),
            AdasPanelSelectorItem(
                id = "radars",
                title = titleRadars,
                content = { MiniatureRadars() },
            ),
            AdasPanelSelectorItem(
                id = "lights",
                title = titleLights,
                content = { MiniatureLights() },
            ),
            // Row 3
            AdasPanelSelectorItem(
                id = "body_controls",
                title = titleBodyControls,
                content = { AdasBodyControlsCompositeMiniature() },
            ),
            AdasPanelSelectorItem(
                id = "wipers",
                title = titleWipers,
                content = { MiniatureWipers() },
            ),
            AdasPanelSelectorItem(
                id = "car_color",
                title = titleCarColor,
                content = { MiniatureCarColor() },
            ),
            AdasPanelSelectorItem(
                id = "camd_controls",
                title = titleCamdControls,
                content = { AdasCamdControlsCompositeMiniature() },
            ),
        ) + customPanels.map { customPanel ->
            AdasPanelSelectorItem(
                id = customPanel.id,
                title = customPanel.name,
                content = { CustomAdasPanelMiniature(spec = customPanel) },
            )
        }
    }

    val rows = remember(panelItems) { panelItems.chunked(4) }
    var expanded by rememberSaveable { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = NewSettingsDesign.ControlRowMinHeight)
                .clip(RoundedCornerShape(NewSettingsDesign.ControlRowCornerRadius))
                .clickable(onClick = rememberWrappedOnClick { expanded = !expanded })
                .padding(
                    horizontal = NewSettingsDesign.ControlRowPaddingHorizontal,
                    vertical = NewSettingsDesign.ControlRowPaddingVertical,
                ),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = NewSettingsDesign.ControlLabelEndPadding),
                verticalArrangement = Arrangement.spacedBy(NewSettingsDesign.SubcategoryDescriptionTopPadding),
            ) {
                NewSettingsControlTitle(
                    text = stringResource(R.string.new_settings_adas_zone_panels_selector_title),
                    color = NewSettingsDesign.TextPrimaryColor,
                    isFavorite = resolvedFavorite,
                    onToggleFavorite = resolvedToggleFavorite,
                )
                if (!description.isNullOrBlank()) {
                    Text(
                        text = description,
                        color = NewSettingsDesign.TextMutedColor,
                        fontSize = NewSettingsDesign.HelperTextSize,
                    )
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(NewSettingsDesign.FavoriteStarLabelSpacing),
            ) {
                Text(
                    text = "${panelItems.count { it.id in enabledPanels }}/${panelItems.size}",
                    color = NewSettingsDesign.TextSecondaryColor,
                    fontSize = NewSettingsDesign.HelperTextSize,
                    fontWeight = FontWeight.Medium,
                )
                Icon(
                    imageVector = if (expanded) {
                        Icons.Filled.KeyboardArrowUp
                    } else {
                        Icons.Filled.KeyboardArrowDown
                    },
                    contentDescription = null,
                    tint = NewSettingsDesign.TextMutedColor,
                )
            }
        }

        AnimatedVisibility(visible = expanded) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        start = NewSettingsDesign.ControlRowPaddingHorizontal,
                        end = NewSettingsDesign.ControlRowPaddingHorizontal,
                        top = NewSettingsDesign.CardRowListSpacing,
                        bottom = NewSettingsDesign.ControlRowPaddingVertical,
                    ),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                rows.forEach { rowItems ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Max),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        rowItems.forEach { item ->
                        val isSelected = item.id in enabledPanels
                        val borderColor = if (isSelected) {
                            NewSettingsDesign.AccentColor
                        } else {
                            NewSettingsDesign.BorderColor
                        }
                        val borderWidth = if (isSelected) 2.dp else 1.dp
                        val wrappedOnClick = rememberWrappedOnClick {
                            LauncherAppConfigStore.setAdasPanelEnabled(context, item.id, !isSelected)
                        }

                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(NewSettingsDesign.OptionChipCornerRadius))
                                .background(NewSettingsDesign.resolvedSurfaceColor())
                                .border(
                                    borderWidth,
                                    borderColor,
                                    RoundedCornerShape(NewSettingsDesign.OptionChipCornerRadius),
                                )
                                .clickable(onClick = wrappedOnClick)
                                .padding(horizontal = 5.dp, vertical = 7.dp),
                            verticalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(42.dp)
                                    .padding(bottom = 4.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = item.title,
                                    color = if (isSelected) {
                                        NewSettingsDesign.AccentColor
                                    } else {
                                        NewSettingsDesign.TextPrimaryColor
                                    },
                                    fontSize = NewSettingsDesign.HelperTextSize,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    textAlign = TextAlign.Center,
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f, fill = false),
                                contentAlignment = Alignment.Center,
                            ) {
                                item.content()
                            }
                        }
                        }
                        repeat(4 - rowItems.size) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AdasPanelMiniButton(
    text: String,
    modifier: Modifier = Modifier,
    textColor: Color = NewSettingsDesign.TextPrimaryColor,
    bgColor: Color = NewSettingsDesign.resolvedCardElevatedColor(),
    fontSize: TextUnit = 8.sp,
    borderColor: Color = Color.Transparent,
) {
    val resolvedBorder = if (borderColor != Color.Transparent) {
        borderColor
    } else if (!LauncherThemeState.darkTheme) {
        NewSettingsDesign.BorderColor
    } else {
        Color.Transparent
    }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(3.dp))
            .background(bgColor)
            .then(
                if (resolvedBorder != Color.Transparent) {
                    Modifier.border(0.8.dp, resolvedBorder, RoundedCornerShape(3.dp))
                } else {
                    Modifier
                }
            )
            .padding(horizontal = 2.dp, vertical = 2.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = textColor,
            fontSize = fontSize,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun MiniatureAccPresets() {
    val green = if (LauncherThemeState.darkTheme) Color(0xFF10B981) else Color(0xFF059669)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(22.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AdasPanelMiniButton("ACC", textColor = green, borderColor = green, fontSize = 7.5.sp, modifier = Modifier.weight(1f))
        AdasPanelMiniButton("60", fontSize = 7.5.sp, modifier = Modifier.weight(1f))
        AdasPanelMiniButton("80", fontSize = 7.5.sp, modifier = Modifier.weight(1f))
        AdasPanelMiniButton("100", fontSize = 7.sp, modifier = Modifier.weight(1f))
        AdasPanelMiniButton("120", fontSize = 7.sp, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun MiniatureNgpLkaLdw() {
    val green = if (LauncherThemeState.darkTheme) Color(0xFF10B981) else Color(0xFF059669)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(22.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AdasPanelMiniButton("NGP", textColor = green, borderColor = green, fontSize = 8.5.sp, modifier = Modifier.weight(1f))
        AdasPanelMiniButton("LKA", textColor = green, borderColor = green, fontSize = 8.5.sp, modifier = Modifier.weight(1f))
        AdasPanelMiniButton("LDW", textColor = green, borderColor = green, fontSize = 8.5.sp, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun MiniatureLanes() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(22.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AdasPanelMiniButton("LDW", fontSize = 8.5.sp, modifier = Modifier.weight(1f))
        AdasPanelMiniButton("LKA", fontSize = 8.5.sp, modifier = Modifier.weight(1f))
        AdasPanelMiniButton("FCW", fontSize = 8.5.sp, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun MiniatureRadars() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(22.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AdasPanelMiniButton("BSD", fontSize = 8.5.sp, modifier = Modifier.weight(1f))
        AdasPanelMiniButton("DOW", fontSize = 8.5.sp, modifier = Modifier.weight(1f))
        AdasPanelMiniButton("RAD", fontSize = 8.5.sp, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun MiniatureChassis() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(22.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AdasPanelMiniButton("ESC", fontSize = 8.sp, modifier = Modifier.weight(1f))
        AdasPanelMiniButton("HDC", fontSize = 8.sp, modifier = Modifier.weight(1f))
        AdasPanelMiniButton("HOLD", fontSize = 7.sp, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun MiniatureLights() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(22.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AdasPanelMiniButton("AUTO", fontSize = 6.5.sp, modifier = Modifier.weight(1f))
        AdasPanelMiniButton("LOW", fontSize = 6.5.sp, modifier = Modifier.weight(1f))
        AdasPanelMiniButton("POS", fontSize = 6.5.sp, modifier = Modifier.weight(1f))
        AdasPanelMiniButton("OFF", fontSize = 6.5.sp, modifier = Modifier.weight(1f))
        AdasPanelMiniButton("FOG", fontSize = 6.5.sp, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun MiniatureWipers() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(22.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AdasPanelMiniButton("Сервис", fontSize = 8.sp, modifier = Modifier.weight(1f))
        AdasPanelMiniButton("Авто", fontSize = 8.sp, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun MiniatureCarColor() {
    val bg = NewSettingsDesign.resolvedCardElevatedColor()
    val border = if (LauncherThemeState.darkTheme) Color.Transparent else NewSettingsDesign.BorderColor
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(22.dp)
            .clip(RoundedCornerShape(3.dp))
            .background(bg)
            .then(
                if (border != Color.Transparent) {
                    Modifier.border(0.8.dp, border, RoundedCornerShape(3.dp))
                } else {
                    Modifier
                }
            )
            .padding(horizontal = 4.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val colors = listOf(Color.White, Color.Gray, Color.DarkGray, Color(0xFF1E3A8A), Color(0xFFB91C1C), Color(0xFF047857))
        colors.forEach { c ->
            Box(
                modifier = Modifier
                    .size(9.dp)
                    .clip(CircleShape)
                    .background(c)
                    .border(0.5.dp, if (c == Color.White) Color.LightGray else Color.Transparent, CircleShape),
            )
        }
    }
}

@Composable
private fun AdasAssistCompositeMiniature() {
    val green = if (LauncherThemeState.darkTheme) Color(0xFF10B981) else Color(0xFF059669)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .border(1.2.dp, NewSettingsDesign.BorderColor, RoundedCornerShape(4.dp))
            .padding(2.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            AdasPanelMiniButton("ACC", textColor = green, borderColor = green, fontSize = 7.5.sp, modifier = Modifier.weight(1f))
            AdasPanelMiniButton("NGP", textColor = green, borderColor = green, fontSize = 7.5.sp, modifier = Modifier.weight(1f))
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            AdasPanelMiniButton("60", fontSize = 6.5.sp, modifier = Modifier.weight(1f))
            AdasPanelMiniButton("80", fontSize = 6.5.sp, modifier = Modifier.weight(1f))
            AdasPanelMiniButton("100", fontSize = 6.5.sp, modifier = Modifier.weight(1f))
            AdasPanelMiniButton("120", fontSize = 6.5.sp, modifier = Modifier.weight(1f))
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            AdasPanelMiniButton("DIST", fontSize = 7.sp, modifier = Modifier.weight(1f))
            AdasPanelMiniButton("Умный", fontSize = 6.5.sp, modifier = Modifier.weight(1f))
        }
    }
}

@Composable
private fun AdasDriveModeCompositeMiniature() {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .border(1.2.dp, NewSettingsDesign.BorderColor, RoundedCornerShape(4.dp))
            .padding(2.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            AdasPanelMiniButton("ECO", fontSize = 6.5.sp, modifier = Modifier.weight(1f))
            AdasPanelMiniButton("COMF", fontSize = 6.5.sp, modifier = Modifier.weight(1f))
            AdasPanelMiniButton("SPORT", fontSize = 5.5.sp, modifier = Modifier.weight(1f))
            AdasPanelMiniButton("SP+", fontSize = 6.5.sp, modifier = Modifier.weight(1f))
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            AdasPanelMiniButton("Снег", fontSize = 6.sp, modifier = Modifier.weight(1f))
            AdasPanelMiniButton("Грязь", fontSize = 5.5.sp, modifier = Modifier.weight(1f))
            AdasPanelMiniButton("Песок", fontSize = 5.5.sp, modifier = Modifier.weight(1f))
            AdasPanelMiniButton("Бездор", fontSize = 5.5.sp, modifier = Modifier.weight(1f))
        }
    }
}

@Composable
private fun AdasBodyControlsCompositeMiniature() {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .border(1.2.dp, NewSettingsDesign.BorderColor, RoundedCornerShape(4.dp))
            .padding(2.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            AdasPanelMiniButton("DRV1", fontSize = 6.5.sp, modifier = Modifier.weight(1f))
            AdasPanelMiniButton("DRV2", fontSize = 6.5.sp, modifier = Modifier.weight(1f))
            AdasPanelMiniButton("DRV3", fontSize = 6.5.sp, modifier = Modifier.weight(1f))
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            AdasPanelMiniButton("Багаж", fontSize = 6.sp, modifier = Modifier.weight(1f))
            AdasPanelMiniButton("Окна", fontSize = 6.sp, modifier = Modifier.weight(1f))
            AdasPanelMiniButton("Зерк", fontSize = 6.sp, modifier = Modifier.weight(1f))
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            AdasPanelMiniButton("Зеркала", fontSize = 6.sp, modifier = Modifier.weight(1f))
            AdasPanelMiniButton("Пасс", fontSize = 6.sp, modifier = Modifier.weight(1f))
        }
    }
}

@Composable
private fun AdasCamdControlsCompositeMiniature() {
    val red = NewSettingsDesign.DangerColor
    val blue = NewSettingsDesign.AccentColor
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .border(1.2.dp, NewSettingsDesign.BorderColor, RoundedCornerShape(4.dp))
            .padding(2.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            AdasPanelMiniButton("CAM ◄►", fontSize = 5.5.sp, modifier = Modifier.weight(1f))
            AdasPanelMiniButton("CAM ▲▼", fontSize = 5.5.sp, modifier = Modifier.weight(1f))
            AdasPanelMiniButton("CAM 360", textColor = blue, borderColor = blue, fontSize = 5.5.sp, modifier = Modifier.weight(1.1f))
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            AdasPanelMiniButton("● REC", textColor = red, borderColor = red, fontSize = 6.5.sp, modifier = Modifier.weight(1f))
            AdasPanelMiniButton("SOS", textColor = red, fontSize = 6.5.sp, modifier = Modifier.weight(1f))
        }
    }
}
