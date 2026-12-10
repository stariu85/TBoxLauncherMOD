package vad.dashing.tbox.ui.launcher

import android.Manifest
import android.content.pm.PackageManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import vad.dashing.tbox.HeadUnitCanMode
import vad.dashing.tbox.PlatformAudioDomain
import vad.dashing.tbox.R
import vad.dashing.tbox.mbcan.AccTimeGap
import vad.dashing.tbox.mbcan.AmbientLightDomain
import vad.dashing.tbox.mbcan.BodyComfortDomain
import vad.dashing.tbox.mbcan.BodyComfortWrite
import vad.dashing.tbox.mbcan.CarSettingsAdasDomain
import vad.dashing.tbox.mbcan.CarSettingsAudioDomain
import vad.dashing.tbox.mbcan.CarSettingsHudDomain
import vad.dashing.tbox.mbcan.CarSettingsLocksLightsDomain
import vad.dashing.tbox.mbcan.FcwSensitivity
import vad.dashing.tbox.mbcan.HeadlightMode
import vad.dashing.tbox.mbcan.LdwSensitivity
import vad.dashing.tbox.mbcan.MbCanAvailability
import vad.dashing.tbox.mbcan.MbCanBinaryState
import vad.dashing.tbox.mbcan.MbCanCommand
import vad.dashing.tbox.mbcan.MbCanKnownAudioPropertyId
import vad.dashing.tbox.mbcan.MbCanKnownVehiclePropertyId
import vad.dashing.tbox.mbcan.MbCanSignal
import vad.dashing.tbox.mbcan.UniversalCanRepository

internal const val CAR_SETTINGS_MB_CAN_SOURCE_ID = "new-settings-vehicle-car-settings"

// --- New Vehicle subcategory IDs (aligned with volgunov-ad/TBox preRelease) ---
internal const val NEW_SETTINGS_SUBCATEGORY_VEHICLE_AUDIO_ID = "audio"
internal const val NEW_SETTINGS_SUBCATEGORY_VEHICLE_CHASSIS_ID = "chassis"
internal const val NEW_SETTINGS_SUBCATEGORY_VEHICLE_DRIVER_ASSIST_ID = "driver_assist"
internal const val NEW_SETTINGS_SUBCATEGORY_VEHICLE_LOCKS_ID = "locks"
internal const val NEW_SETTINGS_SUBCATEGORY_VEHICLE_LIGHTS_ID = "lights"
internal const val NEW_SETTINGS_SUBCATEGORY_VEHICLE_AMBIENT_LIGHT_ID = "ambient_light"
internal const val NEW_SETTINGS_SUBCATEGORY_VEHICLE_WIPERS_MIRRORS_ID = "wipers_mirrors"
internal const val NEW_SETTINGS_SUBCATEGORY_VEHICLE_WINDOWS_ID = "windows"
internal const val NEW_SETTINGS_SUBCATEGORY_VEHICLE_CLIMATE_ID = "climate"
internal const val NEW_SETTINGS_SUBCATEGORY_VEHICLE_SCREENS_ID = "screens"

// --- Setting IDs for Favorites support ---
// Audio
internal const val NEW_SETTING_VEHICLE_AUDIO_MEDIA_VOLUME = "vehicle_audio_media_volume"
internal const val NEW_SETTING_VEHICLE_AUDIO_PHONE_VOLUME = "vehicle_audio_phone_volume"
internal const val NEW_SETTING_VEHICLE_AUDIO_NAVI_VOLUME = "vehicle_audio_navi_volume"
internal const val NEW_SETTING_VEHICLE_AUDIO_VOICE_VOLUME = "vehicle_audio_voice_volume"
internal const val NEW_SETTING_VEHICLE_AUDIO_HEADREST = "vehicle_audio_headrest"
internal const val NEW_SETTING_VEHICLE_AUDIO_VOLUME_SPEED = "vehicle_audio_volume_speed"
internal const val NEW_SETTING_VEHICLE_AUDIO_KEY_TONE = "vehicle_audio_key_tone"
internal const val NEW_SETTING_VEHICLE_AUDIO_RADAR_ALARM = "vehicle_audio_radar_alarm"
internal const val NEW_SETTING_VEHICLE_AUDIO_EQ_MODE = "vehicle_audio_eq_mode"
internal const val NEW_SETTING_VEHICLE_AUDIO_TREBLE = "vehicle_audio_treble"
internal const val NEW_SETTING_VEHICLE_AUDIO_MID = "vehicle_audio_mid"
internal const val NEW_SETTING_VEHICLE_AUDIO_BASS = "vehicle_audio_bass"
internal const val NEW_SETTING_VEHICLE_AUDIO_BALANCE = "vehicle_audio_balance"
internal const val NEW_SETTING_VEHICLE_AUDIO_FADER = "vehicle_audio_fader"

// Chassis
internal const val NEW_SETTING_VEHICLE_CHASSIS_EPS_MODE = "vehicle_chassis_eps_mode"
internal const val NEW_SETTING_VEHICLE_CHASSIS_DRIVE_MODE = "vehicle_chassis_drive_mode"
internal const val NEW_SETTING_VEHICLE_CHASSIS_DRIVE_MODE_6DCT = "vehicle_chassis_drive_mode_6dct"
internal const val NEW_SETTING_VEHICLE_CHASSIS_ESP_OFF = "vehicle_chassis_esp_off"

// Driver assist
internal const val NEW_SETTING_VEHICLE_ADAS_AVH = "vehicle_adas_avh"
internal const val NEW_SETTING_VEHICLE_ADAS_HDC = "vehicle_adas_hdc"
internal const val NEW_SETTING_VEHICLE_ADAS_SLA = "vehicle_adas_sla"
internal const val NEW_SETTING_VEHICLE_ADAS_LAS_MODE = "vehicle_adas_las_mode"
internal const val NEW_SETTING_VEHICLE_ADAS_TJA_ICA = "vehicle_adas_tja_ica"
internal const val NEW_SETTING_VEHICLE_ADAS_ACC_TIME_GAP = "vehicle_adas_acc_time_gap"
internal const val NEW_SETTING_VEHICLE_ADAS_HMA = "vehicle_adas_hma"
internal const val NEW_SETTING_VEHICLE_ADAS_BSD = "vehicle_adas_bsd"
internal const val NEW_SETTING_VEHICLE_ADAS_DOW = "vehicle_adas_dow"
internal const val NEW_SETTING_VEHICLE_ADAS_FCW = "vehicle_adas_fcw"
internal const val NEW_SETTING_VEHICLE_ADAS_FCW_SENSITIVITY = "vehicle_adas_fcw_sensitivity"
internal const val NEW_SETTING_VEHICLE_ADAS_LDW_SENSITIVITY = "vehicle_adas_ldw_sensitivity"

// Locks
internal const val NEW_SETTING_VEHICLE_LOCKS_AUTO_LOCK = "vehicle_locks_auto_lock"
internal const val NEW_SETTING_VEHICLE_LOCKS_AUTO_UNLOCK = "vehicle_locks_auto_unlock"
internal const val NEW_SETTING_VEHICLE_LOCKS_FOLLOW_ME_HOME = "vehicle_locks_follow_me_home"
internal const val NEW_SETTING_VEHICLE_LOCKS_DRIVER_UNLOCK = "vehicle_locks_driver_unlock"
internal const val NEW_SETTING_VEHICLE_LOCKS_REMOTE_FEEDBACK = "vehicle_locks_remote_feedback"

// Lights
internal const val NEW_SETTING_VEHICLE_LIGHTS_HEADLIGHT_MODE = "vehicle_lights_headlight_mode"
internal const val NEW_SETTING_VEHICLE_LIGHTS_REAR_FOG = "vehicle_lights_rear_fog"
internal const val NEW_SETTING_VEHICLE_LIGHTS_LOW_BEAM_HEIGHT = "vehicle_lights_low_beam_height"
internal const val NEW_SETTING_VEHICLE_LIGHTS_TURN_FLASH_COUNT = "vehicle_lights_turn_flash_count"

// Ambient light
internal const val NEW_SETTING_VEHICLE_AMBIENT_MODE = "vehicle_ambient_mode"
internal const val NEW_SETTING_VEHICLE_AMBIENT_BRIGHTNESS = "vehicle_ambient_brightness"
internal const val NEW_SETTING_VEHICLE_AMBIENT_COLOR = "vehicle_ambient_color"
internal const val NEW_SETTING_VEHICLE_AMBIENT_EFFECT = "vehicle_ambient_effect"
internal const val NEW_SETTING_VEHICLE_AMBIENT_64COLOUR = "vehicle_ambient_64colour"
internal const val NEW_SETTING_VEHICLE_AMBIENT_MUSIC = "vehicle_ambient_music"
internal const val NEW_SETTING_VEHICLE_AMBIENT_DRIVE_LINK = "vehicle_ambient_drive_link"
internal const val NEW_SETTING_VEHICLE_AMBIENT_BSD_BLINK = "vehicle_ambient_bsd_blink"
internal const val NEW_SETTING_VEHICLE_AMBIENT_WELCOME_LAMP = "vehicle_ambient_welcome_lamp"

// Wipers & mirrors
internal const val NEW_SETTING_VEHICLE_WIPERS_MAINTENANCE = "vehicle_wipers_maintenance"
internal const val NEW_SETTING_VEHICLE_WIPERS_PARKING_RADAR = "vehicle_wipers_parking_radar"
internal const val NEW_SETTING_VEHICLE_WIPERS_SENSITIVITY = "vehicle_wipers_sensitivity"
internal const val NEW_SETTING_VEHICLE_WIPERS_REAR_WIPER = "vehicle_wipers_rear_wiper"
internal const val NEW_SETTING_VEHICLE_WIPERS_MIRROR_AUTOFOLD = "vehicle_wipers_mirror_autofold"

// Windows
internal const val NEW_SETTING_VEHICLE_WINDOWS_SUNSHADE = "vehicle_windows_sunshade"
internal const val NEW_SETTING_VEHICLE_WINDOWS_SUNROOF = "vehicle_windows_sunroof"
internal const val NEW_SETTING_VEHICLE_WINDOWS_ALL = "vehicle_windows_all"
internal const val NEW_SETTING_VEHICLE_WINDOWS_FL = "vehicle_windows_fl"
internal const val NEW_SETTING_VEHICLE_WINDOWS_FR = "vehicle_windows_fr"
internal const val NEW_SETTING_VEHICLE_WINDOWS_RL = "vehicle_windows_rl"
internal const val NEW_SETTING_VEHICLE_WINDOWS_RR = "vehicle_windows_rr"

// Climate
internal const val NEW_SETTING_VEHICLE_CLIMATE_CUSTOM_MODE = "vehicle_climate_custom_mode"
internal const val NEW_SETTING_VEHICLE_CLIMATE_AC_MAX = "vehicle_climate_ac_max"
internal const val NEW_SETTING_VEHICLE_CLIMATE_AC = "vehicle_climate_ac"
internal const val NEW_SETTING_VEHICLE_CLIMATE_AUTO = "vehicle_climate_auto"
internal const val NEW_SETTING_VEHICLE_CLIMATE_ANION_PURIFY = "vehicle_climate_anion_purify"
internal const val NEW_SETTING_VEHICLE_CLIMATE_FRAGRANCE_SWITCH = "vehicle_climate_fragrance_switch"
internal const val NEW_SETTING_VEHICLE_CLIMATE_FRAGRANCE_SMELL = "vehicle_climate_fragrance_smell"
internal const val NEW_SETTING_VEHICLE_CLIMATE_FRAGRANCE_CONCENTRATION = "vehicle_climate_fragrance_concentration"
internal const val NEW_SETTING_VEHICLE_CLIMATE_RECIRC = "vehicle_climate_recirc"
internal const val NEW_SETTING_VEHICLE_CLIMATE_SYNC = "vehicle_climate_sync"
internal const val NEW_SETTING_VEHICLE_CLIMATE_REAR_DEFROST = "vehicle_climate_rear_defrost"
internal const val NEW_SETTING_VEHICLE_CLIMATE_FRONT_WINDSCREEN_HEAT = "vehicle_climate_front_windscreen_heat"
internal const val NEW_SETTING_VEHICLE_CLIMATE_STEERING_HEAT = "vehicle_climate_steering_heat"
internal const val NEW_SETTING_VEHICLE_CLIMATE_FIRST_BLOWING = "vehicle_climate_first_blowing"
internal const val NEW_SETTING_VEHICLE_CLIMATE_BT_REDUCE_FAN = "vehicle_climate_bt_reduce_fan"
internal const val NEW_SETTING_VEHICLE_CLIMATE_AUTO_VENTILATION = "vehicle_climate_auto_ventilation"

// Screens / HUD
internal const val NEW_SETTING_VEHICLE_SCREENS_HU_AUTO_BRIGHTNESS = "vehicle_screens_hu_auto_brightness"
internal const val NEW_SETTING_VEHICLE_SCREENS_HU_BRIGHTNESS = "vehicle_screens_hu_brightness"
internal const val NEW_SETTING_VEHICLE_SCREENS_HU_THEME = "vehicle_screens_hu_theme"
internal const val NEW_SETTING_VEHICLE_SCREENS_HUD_SWITCH = "vehicle_screens_hud_switch"
internal const val NEW_SETTING_VEHICLE_SCREENS_HUD_HEIGHT = "vehicle_screens_hud_height"
internal const val NEW_SETTING_VEHICLE_SCREENS_HUD_BRIGHTNESS = "vehicle_screens_hud_brightness"
internal const val NEW_SETTING_VEHICLE_SCREENS_HUD_DISPLAY_MODE = "vehicle_screens_hud_display_mode"
internal const val NEW_SETTING_VEHICLE_SCREENS_HUD_AUTO_BRIGHTNESS = "vehicle_screens_hud_auto_brightness"
internal const val NEW_SETTING_VEHICLE_SCREENS_ICM_AUTO_BRIGHTNESS = "vehicle_screens_icm_auto_brightness"
internal const val NEW_SETTING_VEHICLE_SCREENS_ICM_MANUAL_BRIGHTNESS = "vehicle_screens_icm_manual_brightness"
internal const val NEW_SETTING_VEHICLE_SCREENS_OVERSPEED_ALARM = "vehicle_screens_overspeed_alarm"

private val VEHICLE_AUDIO_PLATFORM_SETTING_IDS = setOf(
    NEW_SETTING_VEHICLE_AUDIO_MEDIA_VOLUME,
    NEW_SETTING_VEHICLE_AUDIO_PHONE_VOLUME,
    NEW_SETTING_VEHICLE_AUDIO_NAVI_VOLUME,
    NEW_SETTING_VEHICLE_AUDIO_VOICE_VOLUME,
    NEW_SETTING_VEHICLE_AUDIO_HEADREST,
)

private val VEHICLE_SCREENS_HU_SETTING_IDS = setOf(
    NEW_SETTING_VEHICLE_SCREENS_HU_AUTO_BRIGHTNESS,
    NEW_SETTING_VEHICLE_SCREENS_HU_BRIGHTNESS,
    NEW_SETTING_VEHICLE_SCREENS_HU_THEME,
)

private val VEHICLE_CAR_SETTINGS_SUBCATEGORY_TITLE_BY_ID: Map<String, Int> = mapOf(
    NEW_SETTING_VEHICLE_AUDIO_MEDIA_VOLUME to R.string.car_settings_audio_section_title,
    NEW_SETTING_VEHICLE_AUDIO_PHONE_VOLUME to R.string.car_settings_audio_section_title,
    NEW_SETTING_VEHICLE_AUDIO_NAVI_VOLUME to R.string.car_settings_audio_section_title,
    NEW_SETTING_VEHICLE_AUDIO_VOICE_VOLUME to R.string.car_settings_audio_section_title,
    NEW_SETTING_VEHICLE_AUDIO_HEADREST to R.string.car_settings_audio_section_title,
    NEW_SETTING_VEHICLE_AUDIO_VOLUME_SPEED to R.string.car_settings_audio_section_title,
    NEW_SETTING_VEHICLE_AUDIO_KEY_TONE to R.string.car_settings_audio_section_title,
    NEW_SETTING_VEHICLE_AUDIO_RADAR_ALARM to R.string.car_settings_audio_section_title,
    NEW_SETTING_VEHICLE_AUDIO_EQ_MODE to R.string.car_settings_audio_section_title,
    NEW_SETTING_VEHICLE_AUDIO_TREBLE to R.string.car_settings_audio_section_title,
    NEW_SETTING_VEHICLE_AUDIO_MID to R.string.car_settings_audio_section_title,
    NEW_SETTING_VEHICLE_AUDIO_BASS to R.string.car_settings_audio_section_title,
    NEW_SETTING_VEHICLE_AUDIO_BALANCE to R.string.car_settings_audio_section_title,
    NEW_SETTING_VEHICLE_AUDIO_FADER to R.string.car_settings_audio_section_title,

    NEW_SETTING_VEHICLE_CHASSIS_EPS_MODE to R.string.car_settings_chassis_section_title,
    NEW_SETTING_VEHICLE_CHASSIS_DRIVE_MODE to R.string.car_settings_chassis_section_title,
    NEW_SETTING_VEHICLE_CHASSIS_DRIVE_MODE_6DCT to R.string.car_settings_chassis_section_title,
    NEW_SETTING_VEHICLE_CHASSIS_ESP_OFF to R.string.car_settings_chassis_section_title,

    NEW_SETTING_VEHICLE_ADAS_AVH to R.string.car_settings_driver_assist_section_title,
    NEW_SETTING_VEHICLE_ADAS_HDC to R.string.car_settings_driver_assist_section_title,
    NEW_SETTING_VEHICLE_ADAS_SLA to R.string.car_settings_driver_assist_section_title,
    NEW_SETTING_VEHICLE_ADAS_LAS_MODE to R.string.car_settings_driver_assist_section_title,
    NEW_SETTING_VEHICLE_ADAS_TJA_ICA to R.string.car_settings_driver_assist_section_title,
    NEW_SETTING_VEHICLE_ADAS_ACC_TIME_GAP to R.string.car_settings_driver_assist_section_title,
    NEW_SETTING_VEHICLE_ADAS_HMA to R.string.car_settings_driver_assist_section_title,
    NEW_SETTING_VEHICLE_ADAS_BSD to R.string.car_settings_driver_assist_section_title,
    NEW_SETTING_VEHICLE_ADAS_DOW to R.string.car_settings_driver_assist_section_title,
    NEW_SETTING_VEHICLE_ADAS_FCW to R.string.car_settings_driver_assist_section_title,
    NEW_SETTING_VEHICLE_ADAS_FCW_SENSITIVITY to R.string.car_settings_driver_assist_section_title,
    NEW_SETTING_VEHICLE_ADAS_LDW_SENSITIVITY to R.string.car_settings_driver_assist_section_title,

    NEW_SETTING_VEHICLE_LOCKS_AUTO_LOCK to R.string.car_settings_locks_section_title,
    NEW_SETTING_VEHICLE_LOCKS_AUTO_UNLOCK to R.string.car_settings_locks_section_title,
    NEW_SETTING_VEHICLE_LOCKS_FOLLOW_ME_HOME to R.string.car_settings_locks_section_title,
    NEW_SETTING_VEHICLE_LOCKS_DRIVER_UNLOCK to R.string.car_settings_locks_section_title,
    NEW_SETTING_VEHICLE_LOCKS_REMOTE_FEEDBACK to R.string.car_settings_locks_section_title,

    NEW_SETTING_VEHICLE_LIGHTS_HEADLIGHT_MODE to R.string.car_settings_lights_section_title,
    NEW_SETTING_VEHICLE_LIGHTS_REAR_FOG to R.string.car_settings_lights_section_title,
    NEW_SETTING_VEHICLE_LIGHTS_LOW_BEAM_HEIGHT to R.string.car_settings_lights_section_title,
    NEW_SETTING_VEHICLE_LIGHTS_TURN_FLASH_COUNT to R.string.car_settings_lights_section_title,

    NEW_SETTING_VEHICLE_AMBIENT_MODE to R.string.car_settings_ambient_section_title,
    NEW_SETTING_VEHICLE_AMBIENT_BRIGHTNESS to R.string.car_settings_ambient_section_title,
    NEW_SETTING_VEHICLE_AMBIENT_COLOR to R.string.car_settings_ambient_section_title,
    NEW_SETTING_VEHICLE_AMBIENT_EFFECT to R.string.car_settings_ambient_section_title,
    NEW_SETTING_VEHICLE_AMBIENT_64COLOUR to R.string.car_settings_ambient_section_title,
    NEW_SETTING_VEHICLE_AMBIENT_MUSIC to R.string.car_settings_ambient_section_title,
    NEW_SETTING_VEHICLE_AMBIENT_DRIVE_LINK to R.string.car_settings_ambient_section_title,
    NEW_SETTING_VEHICLE_AMBIENT_BSD_BLINK to R.string.car_settings_ambient_section_title,
    NEW_SETTING_VEHICLE_AMBIENT_WELCOME_LAMP to R.string.car_settings_ambient_section_title,

    NEW_SETTING_VEHICLE_WIPERS_MAINTENANCE to R.string.car_settings_wipers_mirrors_section_title,
    NEW_SETTING_VEHICLE_WIPERS_PARKING_RADAR to R.string.car_settings_wipers_mirrors_section_title,
    NEW_SETTING_VEHICLE_WIPERS_SENSITIVITY to R.string.car_settings_wipers_mirrors_section_title,
    NEW_SETTING_VEHICLE_WIPERS_REAR_WIPER to R.string.car_settings_wipers_mirrors_section_title,
    NEW_SETTING_VEHICLE_WIPERS_MIRROR_AUTOFOLD to R.string.car_settings_wipers_mirrors_section_title,

    NEW_SETTING_VEHICLE_WINDOWS_SUNSHADE to R.string.car_settings_windows_section_title,
    NEW_SETTING_VEHICLE_WINDOWS_SUNROOF to R.string.car_settings_windows_section_title,
    NEW_SETTING_VEHICLE_WINDOWS_ALL to R.string.car_settings_windows_section_title,
    NEW_SETTING_VEHICLE_WINDOWS_FL to R.string.car_settings_windows_section_title,
    NEW_SETTING_VEHICLE_WINDOWS_FR to R.string.car_settings_windows_section_title,
    NEW_SETTING_VEHICLE_WINDOWS_RL to R.string.car_settings_windows_section_title,
    NEW_SETTING_VEHICLE_WINDOWS_RR to R.string.car_settings_windows_section_title,

    NEW_SETTING_VEHICLE_CLIMATE_CUSTOM_MODE to R.string.car_settings_climate_section_title,
    NEW_SETTING_VEHICLE_CLIMATE_AC_MAX to R.string.car_settings_climate_section_title,
    NEW_SETTING_VEHICLE_CLIMATE_AC to R.string.car_settings_climate_section_title,
    NEW_SETTING_VEHICLE_CLIMATE_AUTO to R.string.car_settings_climate_section_title,
    NEW_SETTING_VEHICLE_CLIMATE_ANION_PURIFY to R.string.car_settings_climate_section_title,
    NEW_SETTING_VEHICLE_CLIMATE_FRAGRANCE_SWITCH to R.string.car_settings_climate_section_title,
    NEW_SETTING_VEHICLE_CLIMATE_FRAGRANCE_SMELL to R.string.car_settings_climate_section_title,
    NEW_SETTING_VEHICLE_CLIMATE_FRAGRANCE_CONCENTRATION to R.string.car_settings_climate_section_title,
    NEW_SETTING_VEHICLE_CLIMATE_RECIRC to R.string.car_settings_climate_section_title,
    NEW_SETTING_VEHICLE_CLIMATE_SYNC to R.string.car_settings_climate_section_title,
    NEW_SETTING_VEHICLE_CLIMATE_REAR_DEFROST to R.string.car_settings_climate_section_title,
    NEW_SETTING_VEHICLE_CLIMATE_FRONT_WINDSCREEN_HEAT to R.string.car_settings_climate_section_title,
    NEW_SETTING_VEHICLE_CLIMATE_STEERING_HEAT to R.string.car_settings_climate_section_title,
    NEW_SETTING_VEHICLE_CLIMATE_FIRST_BLOWING to R.string.car_settings_climate_section_title,
    NEW_SETTING_VEHICLE_CLIMATE_BT_REDUCE_FAN to R.string.car_settings_climate_section_title,
    NEW_SETTING_VEHICLE_CLIMATE_AUTO_VENTILATION to R.string.car_settings_climate_section_title,

    NEW_SETTING_VEHICLE_SCREENS_HU_AUTO_BRIGHTNESS to R.string.car_settings_hud_section_title,
    NEW_SETTING_VEHICLE_SCREENS_HU_BRIGHTNESS to R.string.car_settings_hud_section_title,
    NEW_SETTING_VEHICLE_SCREENS_HU_THEME to R.string.car_settings_hud_section_title,
    NEW_SETTING_VEHICLE_SCREENS_HUD_SWITCH to R.string.car_settings_hud_section_title,
    NEW_SETTING_VEHICLE_SCREENS_HUD_HEIGHT to R.string.car_settings_hud_section_title,
    NEW_SETTING_VEHICLE_SCREENS_HUD_BRIGHTNESS to R.string.car_settings_hud_section_title,
    NEW_SETTING_VEHICLE_SCREENS_HUD_DISPLAY_MODE to R.string.car_settings_hud_section_title,
    NEW_SETTING_VEHICLE_SCREENS_HUD_AUTO_BRIGHTNESS to R.string.car_settings_hud_section_title,
    NEW_SETTING_VEHICLE_SCREENS_ICM_AUTO_BRIGHTNESS to R.string.car_settings_hud_section_title,
    NEW_SETTING_VEHICLE_SCREENS_ICM_MANUAL_BRIGHTNESS to R.string.car_settings_hud_section_title,
    NEW_SETTING_VEHICLE_SCREENS_OVERSPEED_ALARM to R.string.car_settings_hud_section_title,
)

internal val VEHICLE_CAR_SETTINGS_SUBCATEGORY_IDS: Set<String> = setOf(
    NEW_SETTINGS_SUBCATEGORY_VEHICLE_AUDIO_ID,
    NEW_SETTINGS_SUBCATEGORY_VEHICLE_CHASSIS_ID,
    NEW_SETTINGS_SUBCATEGORY_VEHICLE_DRIVER_ASSIST_ID,
    NEW_SETTINGS_SUBCATEGORY_VEHICLE_LOCKS_ID,
    NEW_SETTINGS_SUBCATEGORY_VEHICLE_LIGHTS_ID,
    NEW_SETTINGS_SUBCATEGORY_VEHICLE_AMBIENT_LIGHT_ID,
    NEW_SETTINGS_SUBCATEGORY_VEHICLE_WIPERS_MIRRORS_ID,
    NEW_SETTINGS_SUBCATEGORY_VEHICLE_WINDOWS_ID,
    NEW_SETTINGS_SUBCATEGORY_VEHICLE_CLIMATE_ID,
    NEW_SETTINGS_SUBCATEGORY_VEHICLE_SCREENS_ID,
)

internal fun isVehicleCarSettingsNewSettingId(settingId: String): Boolean =
    settingId in VEHICLE_CAR_SETTINGS_SUBCATEGORY_TITLE_BY_ID

internal fun carSettingsFavoritesNeedCan(favoriteIds: Collection<String>): Boolean =
    favoriteIds.any {
        it in VEHICLE_CAR_SETTINGS_SUBCATEGORY_TITLE_BY_ID &&
            it !in VEHICLE_AUDIO_PLATFORM_SETTING_IDS &&
            it !in VEHICLE_SCREENS_HU_SETTING_IDS
    }

internal fun carSettingsFavoritesNeedPlatformAudio(favoriteIds: Collection<String>): Boolean =
    favoriteIds.any { it in VEHICLE_AUDIO_PLATFORM_SETTING_IDS }

internal fun carSettingsFavoritesNeedHuScreens(favoriteIds: Collection<String>): Boolean =
    favoriteIds.any { it in VEHICLE_SCREENS_HU_SETTING_IDS }

internal fun signalsForVehicleCarSettingsSubcategory(subcategoryId: String?): Set<MbCanSignal> = when (subcategoryId) {
    NEW_SETTINGS_SUBCATEGORY_VEHICLE_AUDIO_ID -> setOf(
        MbCanSignal.AudioVolumeSpeed,
        MbCanSignal.AudioKeyToneVolume,
        MbCanSignal.AudioRadarAlarmVolume,
        MbCanSignal.AudioEqMode,
        MbCanSignal.AudioEqBass,
        MbCanSignal.AudioEqMiddle,
        MbCanSignal.AudioEqTreble,
        MbCanSignal.AudioBalance,
        MbCanSignal.AudioFader,
    )
    NEW_SETTINGS_SUBCATEGORY_VEHICLE_CHASSIS_ID -> setOf(
        MbCanSignal.CarSettingsVehicleParams,
        MbCanSignal.EspOffSwitch,
    )
    NEW_SETTINGS_SUBCATEGORY_VEHICLE_DRIVER_ASSIST_ID -> setOf(
        MbCanSignal.AvhSwitch,
        MbCanSignal.HdcSwitch,
        MbCanSignal.SlaSpeedLimit,
        MbCanSignal.LasModeSelection,
        MbCanSignal.TjaIca,
        MbCanSignal.AccTimeGap,
        MbCanSignal.HmaSwitch,
        MbCanSignal.Bsd,
        MbCanSignal.Dow,
        MbCanSignal.Fcw,
        MbCanSignal.FcwSensitivity,
        MbCanSignal.LdwSensitivity,
    )
    NEW_SETTINGS_SUBCATEGORY_VEHICLE_LOCKS_ID -> setOf(
        MbCanSignal.AutoLock,
        MbCanSignal.AutoUnlock,
        MbCanSignal.FollowMeHome,
        MbCanSignal.DriverUnlockMode,
        MbCanSignal.RemoteLockFeedback,
    )
    NEW_SETTINGS_SUBCATEGORY_VEHICLE_LIGHTS_ID -> setOf(
        MbCanSignal.LightControl,
        MbCanSignal.RearFogLight,
        MbCanSignal.LowBeamHeight,
        MbCanSignal.TurnFlashCount,
    )
    NEW_SETTINGS_SUBCATEGORY_VEHICLE_AMBIENT_LIGHT_ID -> setOf(
        MbCanSignal.AmbientLight,
    )
    NEW_SETTINGS_SUBCATEGORY_VEHICLE_WIPERS_MIRRORS_ID -> setOf(
        MbCanSignal.WiperMaintenance,
        MbCanSignal.ParkingRadar,
        MbCanSignal.WiperSensitivity,
        MbCanSignal.RearWiper,
        MbCanSignal.MirrorAutoFold,
    )
    NEW_SETTINGS_SUBCATEGORY_VEHICLE_WINDOWS_ID -> setOf(
        MbCanSignal.BodyComfort,
    )
    NEW_SETTINGS_SUBCATEGORY_VEHICLE_CLIMATE_ID -> setOf(
        MbCanSignal.HvacCustomMode,
        MbCanSignal.HvacAcMax,
        MbCanSignal.HvacAcPower,
        MbCanSignal.HvacAutoState,
        MbCanSignal.HvacPm25,
        MbCanSignal.FragranceSwitch,
        MbCanSignal.FragranceSmell,
        MbCanSignal.FragranceConcentration,
        MbCanSignal.HvacAirRecirculation,
        MbCanSignal.HvacSync,
        MbCanSignal.HvacDefroster,
        MbCanSignal.FrontWindscreenHeat,
        MbCanSignal.SteeringWheelHeat,
        MbCanSignal.FirstBlowing,
        MbCanSignal.BtReduceFan,
        MbCanSignal.AutoVentilation,
    )
    NEW_SETTINGS_SUBCATEGORY_VEHICLE_SCREENS_ID -> setOf(
        MbCanSignal.HudSwitch,
        MbCanSignal.HudHeight,
        MbCanSignal.HudBrightness,
        MbCanSignal.HudDisplayMode,
        MbCanSignal.HudAutoBrightness,
        MbCanSignal.IcmBrightnessMode,
        MbCanSignal.IcmManualBrightness,
        MbCanSignal.OverspeedAlarm,
    )
    else -> emptySet()
}

internal fun carSettingsAllVehicleMbCanSignals(): Set<MbCanSignal> = buildSet {
    VEHICLE_CAR_SETTINGS_SUBCATEGORY_IDS.forEach { addAll(signalsForVehicleCarSettingsSubcategory(it)) }
}

@Composable
private fun CarSettingsCanUnavailableBannerIfNeeded() {
    val availability by UniversalCanRepository.availability.collectAsStateWithLifecycle()
    if (availability !is MbCanAvailability.Available) {
        NewSettingsInfoBanner(
            title = stringResource(R.string.car_settings_can_unavailable_title),
            message = stringResource(R.string.car_settings_can_unavailable_desc),
            accentColor = NewSettingsDesign.WarningColor,
        )
    }
}

@Composable
internal fun NewSettingsVehicleAudioSection() {
    CarSettingsCanUnavailableBannerIfNeeded()
    NewSettingsSectionCard(title = stringResource(R.string.car_settings_audio_group_volumes)) {
        RenderVehicleCarSettingsNewSetting(NEW_SETTING_VEHICLE_AUDIO_MEDIA_VOLUME, showLocationContext = false)
        RenderVehicleCarSettingsNewSetting(NEW_SETTING_VEHICLE_AUDIO_PHONE_VOLUME, showLocationContext = false)
        RenderVehicleCarSettingsNewSetting(NEW_SETTING_VEHICLE_AUDIO_NAVI_VOLUME, showLocationContext = false)
        RenderVehicleCarSettingsNewSetting(NEW_SETTING_VEHICLE_AUDIO_VOICE_VOLUME, showLocationContext = false)
        RenderVehicleCarSettingsNewSetting(NEW_SETTING_VEHICLE_AUDIO_HEADREST, showLocationContext = false)
    }
    NewSettingsSectionCard(title = stringResource(R.string.car_settings_audio_group_can)) {
        RenderVehicleCarSettingsNewSetting(NEW_SETTING_VEHICLE_AUDIO_VOLUME_SPEED, showLocationContext = false)
        RenderVehicleCarSettingsNewSetting(NEW_SETTING_VEHICLE_AUDIO_KEY_TONE, showLocationContext = false)
        RenderVehicleCarSettingsNewSetting(NEW_SETTING_VEHICLE_AUDIO_RADAR_ALARM, showLocationContext = false)
    }
    NewSettingsSectionCard(title = stringResource(R.string.car_settings_audio_group_eq)) {
        RenderVehicleCarSettingsNewSetting(NEW_SETTING_VEHICLE_AUDIO_EQ_MODE, showLocationContext = false)
        RenderVehicleCarSettingsNewSetting(NEW_SETTING_VEHICLE_AUDIO_TREBLE, showLocationContext = false)
        RenderVehicleCarSettingsNewSetting(NEW_SETTING_VEHICLE_AUDIO_MID, showLocationContext = false)
        RenderVehicleCarSettingsNewSetting(NEW_SETTING_VEHICLE_AUDIO_BASS, showLocationContext = false)
        RenderVehicleCarSettingsNewSetting(NEW_SETTING_VEHICLE_AUDIO_BALANCE, showLocationContext = false)
        RenderVehicleCarSettingsNewSetting(NEW_SETTING_VEHICLE_AUDIO_FADER, showLocationContext = false)
    }
}

@Composable
internal fun NewSettingsVehicleChassisSection() {
    CarSettingsCanUnavailableBannerIfNeeded()
    NewSettingsSectionCard {
        RenderVehicleCarSettingsNewSetting(NEW_SETTING_VEHICLE_CHASSIS_EPS_MODE, showLocationContext = false)
        RenderVehicleCarSettingsNewSetting(NEW_SETTING_VEHICLE_CHASSIS_DRIVE_MODE, showLocationContext = false)
        RenderVehicleCarSettingsNewSetting(NEW_SETTING_VEHICLE_CHASSIS_DRIVE_MODE_6DCT, showLocationContext = false)
    }
    NewSettingsSectionCard(compact = true) {
        RenderVehicleCarSettingsNewSetting(NEW_SETTING_VEHICLE_CHASSIS_ESP_OFF, showLocationContext = false)
    }
}

@Composable
internal fun NewSettingsVehicleDriverAssistSection() {
    CarSettingsCanUnavailableBannerIfNeeded()
    NewSettingsSectionCard(compact = true) {
        RenderVehicleCarSettingsNewSetting(NEW_SETTING_VEHICLE_ADAS_AVH, showLocationContext = false)
        RenderVehicleCarSettingsNewSetting(NEW_SETTING_VEHICLE_ADAS_HDC, showLocationContext = false)
        RenderVehicleCarSettingsNewSetting(NEW_SETTING_VEHICLE_ADAS_SLA, showLocationContext = false)
    }
    NewSettingsSectionCard {
        RenderVehicleCarSettingsNewSetting(NEW_SETTING_VEHICLE_ADAS_LAS_MODE, showLocationContext = false)
        RenderVehicleCarSettingsNewSetting(NEW_SETTING_VEHICLE_ADAS_TJA_ICA, showLocationContext = false)
        RenderVehicleCarSettingsNewSetting(NEW_SETTING_VEHICLE_ADAS_ACC_TIME_GAP, showLocationContext = false)
        RenderVehicleCarSettingsNewSetting(NEW_SETTING_VEHICLE_ADAS_LDW_SENSITIVITY, showLocationContext = false)
    }
    NewSettingsSectionCard {
        RenderVehicleCarSettingsNewSetting(NEW_SETTING_VEHICLE_ADAS_HMA, showLocationContext = false)
        RenderVehicleCarSettingsNewSetting(NEW_SETTING_VEHICLE_ADAS_BSD, showLocationContext = false)
        RenderVehicleCarSettingsNewSetting(NEW_SETTING_VEHICLE_ADAS_DOW, showLocationContext = false)
        RenderVehicleCarSettingsNewSetting(NEW_SETTING_VEHICLE_ADAS_FCW, showLocationContext = false)
        RenderVehicleCarSettingsNewSetting(NEW_SETTING_VEHICLE_ADAS_FCW_SENSITIVITY, showLocationContext = false)
    }
}

@Composable
internal fun NewSettingsVehicleLocksSection() {
    CarSettingsCanUnavailableBannerIfNeeded()
    NewSettingsSectionCard(compact = true) {
        RenderVehicleCarSettingsNewSetting(NEW_SETTING_VEHICLE_LOCKS_AUTO_LOCK, showLocationContext = false)
        RenderVehicleCarSettingsNewSetting(NEW_SETTING_VEHICLE_LOCKS_AUTO_UNLOCK, showLocationContext = false)
    }
    NewSettingsSectionCard {
        RenderVehicleCarSettingsNewSetting(NEW_SETTING_VEHICLE_LOCKS_FOLLOW_ME_HOME, showLocationContext = false)
        RenderVehicleCarSettingsNewSetting(NEW_SETTING_VEHICLE_LOCKS_DRIVER_UNLOCK, showLocationContext = false)
        RenderVehicleCarSettingsNewSetting(NEW_SETTING_VEHICLE_LOCKS_REMOTE_FEEDBACK, showLocationContext = false)
    }
}

@Composable
internal fun NewSettingsVehicleLightsSection() {
    CarSettingsCanUnavailableBannerIfNeeded()
    NewSettingsSectionCard {
        RenderVehicleCarSettingsNewSetting(NEW_SETTING_VEHICLE_LIGHTS_HEADLIGHT_MODE, showLocationContext = false)
        RenderVehicleCarSettingsNewSetting(NEW_SETTING_VEHICLE_LIGHTS_REAR_FOG, showLocationContext = false)
        RenderVehicleCarSettingsNewSetting(NEW_SETTING_VEHICLE_LIGHTS_LOW_BEAM_HEIGHT, showLocationContext = false)
        RenderVehicleCarSettingsNewSetting(NEW_SETTING_VEHICLE_LIGHTS_TURN_FLASH_COUNT, showLocationContext = false)
    }
}

@Composable
internal fun NewSettingsVehicleAmbientLightSection() {
    CarSettingsCanUnavailableBannerIfNeeded()
    NewSettingsSectionCard {
        RenderVehicleCarSettingsNewSetting(NEW_SETTING_VEHICLE_AMBIENT_MODE, showLocationContext = false)
        RenderVehicleCarSettingsNewSetting(NEW_SETTING_VEHICLE_AMBIENT_BRIGHTNESS, showLocationContext = false)
        RenderVehicleCarSettingsNewSetting(NEW_SETTING_VEHICLE_AMBIENT_COLOR, showLocationContext = false)
        RenderVehicleCarSettingsNewSetting(NEW_SETTING_VEHICLE_AMBIENT_EFFECT, showLocationContext = false)
        RenderVehicleCarSettingsNewSetting(NEW_SETTING_VEHICLE_AMBIENT_64COLOUR, showLocationContext = false)
    }
    NewSettingsSectionCard(compact = true) {
        RenderVehicleCarSettingsNewSetting(NEW_SETTING_VEHICLE_AMBIENT_MUSIC, showLocationContext = false)
        RenderVehicleCarSettingsNewSetting(NEW_SETTING_VEHICLE_AMBIENT_DRIVE_LINK, showLocationContext = false)
        RenderVehicleCarSettingsNewSetting(NEW_SETTING_VEHICLE_AMBIENT_BSD_BLINK, showLocationContext = false)
        RenderVehicleCarSettingsNewSetting(NEW_SETTING_VEHICLE_AMBIENT_WELCOME_LAMP, showLocationContext = false)
    }
}

@Composable
internal fun NewSettingsVehicleWipersMirrorsSection() {
    CarSettingsCanUnavailableBannerIfNeeded()
    NewSettingsSectionCard {
        RenderVehicleCarSettingsNewSetting(NEW_SETTING_VEHICLE_WIPERS_MAINTENANCE, showLocationContext = false)
        RenderVehicleCarSettingsNewSetting(NEW_SETTING_VEHICLE_WIPERS_PARKING_RADAR, showLocationContext = false)
        RenderVehicleCarSettingsNewSetting(NEW_SETTING_VEHICLE_WIPERS_SENSITIVITY, showLocationContext = false)
        RenderVehicleCarSettingsNewSetting(NEW_SETTING_VEHICLE_WIPERS_REAR_WIPER, showLocationContext = false)
        RenderVehicleCarSettingsNewSetting(NEW_SETTING_VEHICLE_WIPERS_MIRROR_AUTOFOLD, showLocationContext = false)
    }
}

@Composable
internal fun NewSettingsVehicleWindowsSection() {
    CarSettingsCanUnavailableBannerIfNeeded()
    NewSettingsSectionCard(title = stringResource(R.string.car_settings_windows_group_roof)) {
        RenderVehicleCarSettingsNewSetting(NEW_SETTING_VEHICLE_WINDOWS_SUNSHADE, showLocationContext = false)
        RenderVehicleCarSettingsNewSetting(NEW_SETTING_VEHICLE_WINDOWS_SUNROOF, showLocationContext = false)
    }
    NewSettingsSectionCard(title = stringResource(R.string.car_settings_windows_group_panes)) {
        RenderVehicleCarSettingsNewSetting(NEW_SETTING_VEHICLE_WINDOWS_ALL, showLocationContext = false)
        RenderVehicleCarSettingsNewSetting(NEW_SETTING_VEHICLE_WINDOWS_FL, showLocationContext = false)
        RenderVehicleCarSettingsNewSetting(NEW_SETTING_VEHICLE_WINDOWS_FR, showLocationContext = false)
        RenderVehicleCarSettingsNewSetting(NEW_SETTING_VEHICLE_WINDOWS_RL, showLocationContext = false)
        RenderVehicleCarSettingsNewSetting(NEW_SETTING_VEHICLE_WINDOWS_RR, showLocationContext = false)
    }
}

@Composable
internal fun NewSettingsVehicleClimateSection() {
    CarSettingsCanUnavailableBannerIfNeeded()
    NewSettingsSectionCard(title = stringResource(R.string.car_settings_climate_group_modes)) {
        RenderVehicleCarSettingsNewSetting(NEW_SETTING_VEHICLE_CLIMATE_CUSTOM_MODE, showLocationContext = false)
        RenderVehicleCarSettingsNewSetting(NEW_SETTING_VEHICLE_CLIMATE_AC_MAX, showLocationContext = false)
        RenderVehicleCarSettingsNewSetting(NEW_SETTING_VEHICLE_CLIMATE_AC, showLocationContext = false)
        RenderVehicleCarSettingsNewSetting(NEW_SETTING_VEHICLE_CLIMATE_AUTO, showLocationContext = false)
        RenderVehicleCarSettingsNewSetting(NEW_SETTING_VEHICLE_CLIMATE_RECIRC, showLocationContext = false)
        RenderVehicleCarSettingsNewSetting(NEW_SETTING_VEHICLE_CLIMATE_SYNC, showLocationContext = false)
    }
    NewSettingsSectionCard(title = stringResource(R.string.car_settings_climate_group_air)) {
        RenderVehicleCarSettingsNewSetting(NEW_SETTING_VEHICLE_CLIMATE_ANION_PURIFY, showLocationContext = false)
        RenderVehicleCarSettingsNewSetting(NEW_SETTING_VEHICLE_CLIMATE_FRAGRANCE_SWITCH, showLocationContext = false)
        RenderVehicleCarSettingsNewSetting(NEW_SETTING_VEHICLE_CLIMATE_FRAGRANCE_SMELL, showLocationContext = false)
        RenderVehicleCarSettingsNewSetting(NEW_SETTING_VEHICLE_CLIMATE_FRAGRANCE_CONCENTRATION, showLocationContext = false)
    }
    NewSettingsSectionCard(title = stringResource(R.string.car_settings_climate_group_heating), compact = true) {
        RenderVehicleCarSettingsNewSetting(NEW_SETTING_VEHICLE_CLIMATE_REAR_DEFROST, showLocationContext = false)
        RenderVehicleCarSettingsNewSetting(NEW_SETTING_VEHICLE_CLIMATE_FRONT_WINDSCREEN_HEAT, showLocationContext = false)
        RenderVehicleCarSettingsNewSetting(NEW_SETTING_VEHICLE_CLIMATE_STEERING_HEAT, showLocationContext = false)
    }
    NewSettingsSectionCard(title = stringResource(R.string.car_settings_climate_group_comfort), compact = true) {
        RenderVehicleCarSettingsNewSetting(NEW_SETTING_VEHICLE_CLIMATE_FIRST_BLOWING, showLocationContext = false)
        RenderVehicleCarSettingsNewSetting(NEW_SETTING_VEHICLE_CLIMATE_BT_REDUCE_FAN, showLocationContext = false)
        RenderVehicleCarSettingsNewSetting(NEW_SETTING_VEHICLE_CLIMATE_AUTO_VENTILATION, showLocationContext = false)
    }
}

@Composable
internal fun NewSettingsVehicleScreensSection() {
    NewSettingsSectionCard(title = stringResource(R.string.car_settings_screens_group_hu)) {
        RenderVehicleCarSettingsNewSetting(NEW_SETTING_VEHICLE_SCREENS_HU_AUTO_BRIGHTNESS, showLocationContext = false)
        RenderVehicleCarSettingsNewSetting(NEW_SETTING_VEHICLE_SCREENS_HU_BRIGHTNESS, showLocationContext = false)
        RenderVehicleCarSettingsNewSetting(NEW_SETTING_VEHICLE_SCREENS_HU_THEME, showLocationContext = false)
    }
    CarSettingsCanUnavailableBannerIfNeeded()
    NewSettingsSectionCard(title = stringResource(R.string.car_settings_screens_group_hud)) {
        RenderVehicleCarSettingsNewSetting(NEW_SETTING_VEHICLE_SCREENS_HUD_SWITCH, showLocationContext = false)
        RenderVehicleCarSettingsNewSetting(NEW_SETTING_VEHICLE_SCREENS_HUD_HEIGHT, showLocationContext = false)
        RenderVehicleCarSettingsNewSetting(NEW_SETTING_VEHICLE_SCREENS_HUD_BRIGHTNESS, showLocationContext = false)
        RenderVehicleCarSettingsNewSetting(NEW_SETTING_VEHICLE_SCREENS_HUD_DISPLAY_MODE, showLocationContext = false)
        RenderVehicleCarSettingsNewSetting(NEW_SETTING_VEHICLE_SCREENS_HUD_AUTO_BRIGHTNESS, showLocationContext = false)
    }
    NewSettingsSectionCard(title = stringResource(R.string.car_settings_screens_group_icm)) {
        RenderVehicleCarSettingsNewSetting(NEW_SETTING_VEHICLE_SCREENS_ICM_AUTO_BRIGHTNESS, showLocationContext = false)
        RenderVehicleCarSettingsNewSetting(NEW_SETTING_VEHICLE_SCREENS_ICM_MANUAL_BRIGHTNESS, showLocationContext = false)
        RenderVehicleCarSettingsNewSetting(NEW_SETTING_VEHICLE_SCREENS_OVERSPEED_ALARM, showLocationContext = false)
    }
}

@Composable
internal fun RenderVehicleCarSettingsNewSetting(
    settingId: String,
    showLocationContext: Boolean,
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val availability by UniversalCanRepository.availability.collectAsStateWithLifecycle()
    val canMode by UniversalCanRepository.mode.collectAsStateWithLifecycle()
    val mbCanOk = availability is MbCanAvailability.Available
    val isAndroid10 = canMode == HeadUnitCanMode.Android10Vhal
    val a9ConfigAvailable = mbCanOk && !isAndroid10

    val subcategoryTitleRes = VEHICLE_CAR_SETTINGS_SUBCATEGORY_TITLE_BY_ID[settingId]
        ?: R.string.new_settings_sub_vehicle_general
    val locationPrefix =
        "${stringResource(R.string.new_settings_category_vehicle)} • ${stringResource(subcategoryTitleRes)}"

    fun descWithLocation(base: String? = null): String? = when {
        !showLocationContext -> base
        base.isNullOrBlank() -> locationPrefix
        else -> "$locationPrefix\n$base"
    }

    fun setProp(propertyId: Int, value: Int) {
        coroutineScope.launch {
            UniversalCanRepository.execute(MbCanCommand.SetProperty(propertyId, value))
        }
    }

    fun toggleProp(propertyId: Int) {
        coroutineScope.launch {
            UniversalCanRepository.execute(MbCanCommand.ToggleProperty(propertyId))
        }
    }

    fun setAudioProp(propertyId: Int, value: Int) {
        coroutineScope.launch {
            UniversalCanRepository.execute(MbCanCommand.SetAudioProperty(propertyId, value))
        }
    }

    when (settingId) {
        // ============================================================
        // AUDIO
        // ============================================================
        NEW_SETTING_VEHICLE_AUDIO_MEDIA_VOLUME -> {
            val value by PlatformAudioRepository.mediaVolume.collectAsStateWithLifecycle()
            PlatformVolumeSliderRow(
                label = stringResource(R.string.widget_media_volume_title),
                channel = PlatformVolumeChannel.Media,
                value = value,
                description = descWithLocation(),
                settingId = settingId,
                onVolumeChange = { PlatformAudioRepository.setChannelVolume(context, PlatformVolumeChannel.Media, it) },
            )
        }
        NEW_SETTING_VEHICLE_AUDIO_PHONE_VOLUME -> {
            val value by PlatformAudioRepository.phoneVolume.collectAsStateWithLifecycle()
            PlatformVolumeSliderRow(
                label = stringResource(R.string.car_settings_audio_phone_volume_title),
                channel = PlatformVolumeChannel.Phone,
                value = value,
                description = descWithLocation(),
                settingId = settingId,
                onVolumeChange = { PlatformAudioRepository.setChannelVolume(context, PlatformVolumeChannel.Phone, it) },
            )
        }
        NEW_SETTING_VEHICLE_AUDIO_NAVI_VOLUME -> {
            val value by PlatformAudioRepository.naviVolume.collectAsStateWithLifecycle()
            PlatformVolumeSliderRow(
                label = stringResource(R.string.car_settings_audio_navi_volume_title),
                channel = PlatformVolumeChannel.Navi,
                value = value,
                description = descWithLocation(),
                settingId = settingId,
                onVolumeChange = { PlatformAudioRepository.setChannelVolume(context, PlatformVolumeChannel.Navi, it) },
            )
        }
        NEW_SETTING_VEHICLE_AUDIO_VOICE_VOLUME -> {
            val value by PlatformAudioRepository.voiceVolume.collectAsStateWithLifecycle()
            PlatformVolumeSliderRow(
                label = stringResource(R.string.car_settings_audio_voice_volume_title),
                channel = PlatformVolumeChannel.Voice,
                value = value,
                description = descWithLocation(),
                settingId = settingId,
                onVolumeChange = { PlatformAudioRepository.setChannelVolume(context, PlatformVolumeChannel.Voice, it) },
            )
        }
        NEW_SETTING_VEHICLE_AUDIO_HEADREST -> {
            val headrestMode by PlatformAudioRepository.headrestMode.collectAsStateWithLifecycle()
            NewSettingsOptionGroup(
                title = stringResource(R.string.car_settings_audio_headrest_title),
                description = descWithLocation(),
                options = listOf(
                    NewSettingsOption(PlatformAudioDomain.HEADREST_ONLY, stringResource(R.string.car_settings_audio_headrest_only)),
                    NewSettingsOption(PlatformAudioDomain.HEADREST_ASSIST, stringResource(R.string.car_settings_audio_headrest_assist)),
                    NewSettingsOption(PlatformAudioDomain.HEADREST_OFF, stringResource(R.string.car_settings_option_off)),
                ),
                selectedValue = headrestMode,
                settingId = settingId,
                onSelect = { PlatformAudioRepository.setHeadrestMode(it) },
            )
        }
        NEW_SETTING_VEHICLE_AUDIO_VOLUME_SPEED -> {
            val speedMode by UniversalCanRepository.audioVolumeSpeedModeState.collectAsStateWithLifecycle()
            NewSettingsOptionGroup(
                title = stringResource(R.string.car_settings_audio_volume_speed_title),
                description = descWithLocation(stringResource(R.string.car_settings_audio_volume_speed_desc)),
                options = listOf(
                    NewSettingsOption(1, stringResource(R.string.car_settings_option_off), enabled = mbCanOk),
                    NewSettingsOption(2, stringResource(R.string.car_settings_option_low), enabled = mbCanOk),
                    NewSettingsOption(3, stringResource(R.string.car_settings_option_medium), enabled = mbCanOk),
                    NewSettingsOption(4, stringResource(R.string.car_settings_option_high), enabled = mbCanOk),
                ),
                selectedValue = speedMode,
                settingId = settingId,
                onSelect = { setAudioProp(MbCanKnownAudioPropertyId.VOLUME_SPEED, it) },
            )
        }
        NEW_SETTING_VEHICLE_AUDIO_KEY_TONE -> {
            val keyTone by UniversalCanRepository.audioKeyToneVolume.collectAsStateWithLifecycle()
            NewSettingsOptionGroup(
                title = stringResource(R.string.car_settings_audio_key_tone_title),
                description = descWithLocation(if (isAndroid10) stringResource(R.string.car_settings_a9_only_desc) else null),
                options = listOf(
                    NewSettingsOption(0, stringResource(R.string.car_settings_audio_mute), enabled = a9ConfigAvailable),
                    NewSettingsOption(1, stringResource(R.string.car_settings_audio_low), enabled = a9ConfigAvailable),
                    NewSettingsOption(2, stringResource(R.string.car_settings_audio_medium), enabled = a9ConfigAvailable),
                    NewSettingsOption(3, stringResource(R.string.car_settings_audio_high), enabled = a9ConfigAvailable),
                ),
                selectedValue = keyTone,
                settingId = settingId,
                onSelect = { setAudioProp(MbCanKnownAudioPropertyId.VOLUME_KEY, it) },
            )
        }
        NEW_SETTING_VEHICLE_AUDIO_RADAR_ALARM -> {
            val radarAlarm by UniversalCanRepository.audioRadarAlarmVolume.collectAsStateWithLifecycle()
            NewSettingsOptionGroup(
                title = stringResource(R.string.car_settings_audio_radar_alarm_title),
                description = descWithLocation(if (isAndroid10) stringResource(R.string.car_settings_a9_only_desc) else null),
                options = listOf(
                    NewSettingsOption(1, stringResource(R.string.car_settings_audio_low), enabled = a9ConfigAvailable),
                    NewSettingsOption(2, stringResource(R.string.car_settings_audio_medium), enabled = a9ConfigAvailable),
                    NewSettingsOption(3, stringResource(R.string.car_settings_audio_high), enabled = a9ConfigAvailable),
                ),
                selectedValue = radarAlarm,
                settingId = settingId,
                onSelect = { setAudioProp(MbCanKnownAudioPropertyId.VOLUME_RADAR, it) },
            )
        }
        NEW_SETTING_VEHICLE_AUDIO_EQ_MODE -> {
            val eqMode by UniversalCanRepository.audioEqMode.collectAsStateWithLifecycle()
            NewSettingsOptionGroup(
                title = stringResource(R.string.car_settings_audio_eq_mode_title),
                description = descWithLocation(if (isAndroid10) stringResource(R.string.car_settings_a9_only_desc) else null),
                options = listOf(
                    NewSettingsOption(CarSettingsAudioDomain.EQ_MODE_POP, stringResource(R.string.car_settings_eq_pop), enabled = a9ConfigAvailable),
                    NewSettingsOption(CarSettingsAudioDomain.EQ_MODE_ROCK, stringResource(R.string.car_settings_eq_rock), enabled = a9ConfigAvailable),
                    NewSettingsOption(CarSettingsAudioDomain.EQ_MODE_JAZZ, stringResource(R.string.car_settings_eq_jazz), enabled = a9ConfigAvailable),
                    NewSettingsOption(CarSettingsAudioDomain.EQ_MODE_CLASSIC, stringResource(R.string.car_settings_eq_classic), enabled = a9ConfigAvailable),
                    NewSettingsOption(CarSettingsAudioDomain.EQ_MODE_VOICE, stringResource(R.string.car_settings_eq_voice), enabled = a9ConfigAvailable),
                    NewSettingsOption(CarSettingsAudioDomain.EQ_MODE_CUSTOM, stringResource(R.string.car_settings_eq_custom), enabled = a9ConfigAvailable),
                ),
                selectedValue = eqMode,
                singleRowSegmented = false,
                settingId = settingId,
                onSelect = { setAudioProp(MbCanKnownAudioPropertyId.EQ_MODE, it) },
            )
        }
        NEW_SETTING_VEHICLE_AUDIO_TREBLE -> {
            val treble by UniversalCanRepository.audioEqTreble.collectAsStateWithLifecycle()
            CanIntRangeSliderRow(
                label = stringResource(R.string.car_settings_audio_treble_title),
                value = treble,
                range = CarSettingsAudioDomain.eqBandUiRange,
                enabled = a9ConfigAvailable,
                description = descWithLocation(if (isAndroid10) stringResource(R.string.car_settings_a9_only_desc) else null),
                settingId = settingId,
                formatValue = { if (it > 0) "+$it" else it.toString() },
                onCommit = { setAudioProp(MbCanKnownAudioPropertyId.EQ_BAND_TREBLE, it) },
            )
        }
        NEW_SETTING_VEHICLE_AUDIO_MID -> {
            val mid by UniversalCanRepository.audioEqMiddle.collectAsStateWithLifecycle()
            CanIntRangeSliderRow(
                label = stringResource(R.string.car_settings_audio_mid_title),
                value = mid,
                range = CarSettingsAudioDomain.eqBandUiRange,
                enabled = a9ConfigAvailable,
                description = descWithLocation(if (isAndroid10) stringResource(R.string.car_settings_a9_only_desc) else null),
                settingId = settingId,
                formatValue = { if (it > 0) "+$it" else "$it" },
                onCommit = { setAudioProp(MbCanKnownAudioPropertyId.EQ_BAND_MIDDLE, it) },
            )
        }
        NEW_SETTING_VEHICLE_AUDIO_BASS -> {
            val bass by UniversalCanRepository.audioEqBass.collectAsStateWithLifecycle()
            CanIntRangeSliderRow(
                label = stringResource(R.string.car_settings_audio_bass_title),
                value = bass,
                range = CarSettingsAudioDomain.eqBandUiRange,
                enabled = a9ConfigAvailable,
                description = descWithLocation(if (isAndroid10) stringResource(R.string.car_settings_a9_only_desc) else null),
                settingId = settingId,
                formatValue = { if (it > 0) "+$it" else "$it" },
                onCommit = { setAudioProp(MbCanKnownAudioPropertyId.EQ_BAND_BASS, it) },
            )
        }
        NEW_SETTING_VEHICLE_AUDIO_BALANCE -> {
            val balance by UniversalCanRepository.audioBalance.collectAsStateWithLifecycle()
            CanIntRangeSliderRow(
                label = stringResource(R.string.car_settings_audio_balance_title),
                value = balance,
                range = CarSettingsAudioDomain.eqBandUiRange,
                enabled = a9ConfigAvailable,
                description = descWithLocation(if (isAndroid10) stringResource(R.string.car_settings_a9_only_desc) else null),
                settingId = settingId,
                formatValue = { if (it > 0) "+$it" else "$it" },
                onCommit = { setAudioProp(MbCanKnownAudioPropertyId.BALANCE, it) },
            )
        }
        NEW_SETTING_VEHICLE_AUDIO_FADER -> {
            val fader by UniversalCanRepository.audioFader.collectAsStateWithLifecycle()
            CanIntRangeSliderRow(
                label = stringResource(R.string.car_settings_audio_fader_title),
                value = fader,
                range = CarSettingsAudioDomain.eqBandUiRange,
                enabled = a9ConfigAvailable,
                description = descWithLocation(if (isAndroid10) stringResource(R.string.car_settings_a9_only_desc) else null),
                settingId = settingId,
                formatValue = { if (it > 0) "+$it" else "$it" },
                onCommit = { setAudioProp(MbCanKnownAudioPropertyId.FADER, it) },
            )
        }

        // ============================================================
        // CHASSIS
        // ============================================================
        NEW_SETTING_VEHICLE_CHASSIS_EPS_MODE -> {
            val epsMode by UniversalCanRepository.carSettingsEpsMode.collectAsStateWithLifecycle()
            NewSettingsOptionGroup(
                title = stringResource(R.string.car_settings_eps_mode_title),
                description = descWithLocation(),
                options = listOf(
                    NewSettingsOption(2, "ECO", enabled = mbCanOk),
                    NewSettingsOption(1, "NOR", enabled = mbCanOk),
                    NewSettingsOption(3, "SPT", enabled = mbCanOk),
                ),
                selectedValue = epsMode,
                settingId = settingId,
                onSelect = { setProp(MbCanKnownVehiclePropertyId.VEHICLE_PROPERTY_EPS_MODE, it) },
            )
        }
        NEW_SETTING_VEHICLE_CHASSIS_DRIVE_MODE -> {
            val driveMode by UniversalCanRepository.carSettingsDriveMode.collectAsStateWithLifecycle()
            NewSettingsOptionGroup(
                title = stringResource(R.string.car_settings_drive_mode_title),
                description = descWithLocation(),
                options = listOf(
                    NewSettingsOption(2, "ECO", enabled = mbCanOk),
                    NewSettingsOption(0, "NOR", enabled = mbCanOk),
                    NewSettingsOption(1, "SPT", enabled = mbCanOk),
                    NewSettingsOption(3, "SNOW", enabled = mbCanOk),
                    NewSettingsOption(4, "MUD", enabled = mbCanOk),
                    NewSettingsOption(5, "SAND", enabled = mbCanOk),
                ),
                selectedValue = driveMode,
                singleRowSegmented = false,
                settingId = settingId,
                onSelect = { setProp(MbCanKnownVehiclePropertyId.VEHICLE_DRIVEMODE, it) },
            )
        }
        NEW_SETTING_VEHICLE_CHASSIS_DRIVE_MODE_6DCT -> {
            val driveMode6dct by UniversalCanRepository.carSettingsDriveMode6dctWet.collectAsStateWithLifecycle()
            NewSettingsOptionGroup(
                title = stringResource(R.string.car_settings_drive_mode_6dct_wet_title),
                description = descWithLocation(),
                options = listOf(
                    NewSettingsOption(0, "SPT", enabled = mbCanOk),
                    NewSettingsOption(1, "ECO", enabled = mbCanOk),
                    NewSettingsOption(2, "NOR", enabled = mbCanOk),
                ),
                selectedValue = driveMode6dct,
                settingId = settingId,
                onSelect = { setProp(MbCanKnownVehiclePropertyId.VEHICLE_DRIVEMODE_6DCT_WET, it) },
            )
        }
        NEW_SETTING_VEHICLE_CHASSIS_ESP_OFF -> {
            val espOff by UniversalCanRepository.espOffState.collectAsStateWithLifecycle()
            NewSettingsToggleRow(
                label = stringResource(R.string.car_settings_esp_off_title),
                description = descWithLocation(stringResource(R.string.car_settings_esp_off_desc)),
                active = espOff is MbCanBinaryState.On,
                enabled = mbCanOk,
                settingId = settingId,
                onClick = { toggleProp(MbCanKnownVehiclePropertyId.ESC_OFF_SWITCH) },
            )
        }

        // ============================================================
        // DRIVER ASSIST
        // ============================================================
        NEW_SETTING_VEHICLE_ADAS_AVH -> {
            val avh by UniversalCanRepository.avhState.collectAsStateWithLifecycle()
            NewSettingsToggleRow(
                label = stringResource(R.string.car_settings_avh_title),
                description = descWithLocation(stringResource(R.string.car_settings_avh_desc)),
                active = avh is MbCanBinaryState.On,
                enabled = mbCanOk,
                settingId = settingId,
                onClick = { toggleProp(MbCanKnownVehiclePropertyId.AVH_SWITCH) },
            )
        }
        NEW_SETTING_VEHICLE_ADAS_HDC -> {
            val hdc by UniversalCanRepository.hdcState.collectAsStateWithLifecycle()
            NewSettingsToggleRow(
                label = stringResource(R.string.car_settings_hdc_title),
                description = descWithLocation(stringResource(R.string.car_settings_hdc_desc)),
                active = hdc is MbCanBinaryState.On,
                enabled = mbCanOk,
                settingId = settingId,
                onClick = { toggleProp(MbCanKnownVehiclePropertyId.HDC_SWITCH) },
            )
        }
        NEW_SETTING_VEHICLE_ADAS_SLA -> {
            val sla by UniversalCanRepository.slaOnOffState.collectAsStateWithLifecycle()
            val isOn = sla is MbCanBinaryState.On
            NewSettingsToggleRow(
                label = stringResource(R.string.car_settings_sla_recognition_title),
                description = descWithLocation(stringResource(R.string.car_settings_sla_recognition_desc)),
                active = isOn,
                enabled = mbCanOk,
                settingId = settingId,
                onClick = {
                    coroutineScope.launch {
                        UniversalCanRepository.setSlaRecognitionEnabled(!isOn)
                    }
                },
            )
        }
        NEW_SETTING_VEHICLE_ADAS_LAS_MODE -> {
            val lasModeRaw by UniversalCanRepository.lasModeRaw.collectAsStateWithLifecycle()
            NewSettingsOptionGroup(
                title = stringResource(R.string.car_settings_las_mode_title),
                description = descWithLocation(),
                options = listOf(
                    NewSettingsOption(MbCanKnownVehiclePropertyId.LAS_MODE_LDW, "LDW", enabled = mbCanOk),
                    NewSettingsOption(MbCanKnownVehiclePropertyId.LAS_MODE_LKA, "LKA", enabled = mbCanOk),
                    NewSettingsOption(MbCanKnownVehiclePropertyId.LAS_MODE_OFF, "OFF", enabled = mbCanOk),
                ),
                selectedValue = lasModeRaw,
                settingId = settingId,
                onSelect = { setProp(MbCanKnownVehiclePropertyId.LAS_MODE_SELECTION, it) },
            )
        }
        NEW_SETTING_VEHICLE_ADAS_TJA_ICA -> {
            val tja by UniversalCanRepository.tjaIcaState.collectAsStateWithLifecycle()
            NewSettingsToggleRow(
                label = stringResource(R.string.car_settings_tja_ica_title),
                description = descWithLocation(stringResource(R.string.car_settings_tja_ica_desc)),
                active = tja is MbCanBinaryState.On,
                enabled = mbCanOk,
                settingId = settingId,
                onClick = { toggleProp(MbCanKnownVehiclePropertyId.TJA_ICA) },
            )
        }
        NEW_SETTING_VEHICLE_ADAS_ACC_TIME_GAP -> {
            val accTimeGap by UniversalCanRepository.accTimeGap.collectAsStateWithLifecycle()
            NewSettingsOptionGroup(
                title = stringResource(R.string.car_settings_acc_time_gap_title),
                description = descWithLocation(),
                options = listOf(
                    NewSettingsOption(
                        CarSettingsAdasDomain.encodeAccTimeGapRequest(AccTimeGap.Near),
                        stringResource(R.string.car_settings_acc_time_gap_near),
                        enabled = mbCanOk,
                    ),
                    NewSettingsOption(
                        CarSettingsAdasDomain.encodeAccTimeGapRequest(AccTimeGap.Medium),
                        stringResource(R.string.car_settings_acc_time_gap_medium),
                        enabled = mbCanOk,
                    ),
                    NewSettingsOption(
                        CarSettingsAdasDomain.encodeAccTimeGapRequest(AccTimeGap.Far),
                        stringResource(R.string.car_settings_acc_time_gap_far),
                        enabled = mbCanOk,
                    ),
                ),
                selectedValue = accTimeGap?.let(CarSettingsAdasDomain::encodeAccTimeGapRequest),
                settingId = settingId,
                onSelect = { setProp(MbCanKnownVehiclePropertyId.ACC_TIME_GAP_SET, it) },
            )
        }
        NEW_SETTING_VEHICLE_ADAS_HMA -> {
            val hma by UniversalCanRepository.hmaState.collectAsStateWithLifecycle()
            NewSettingsToggleRow(
                label = stringResource(R.string.car_settings_hma_title),
                description = descWithLocation(stringResource(R.string.car_settings_hma_desc)),
                active = hma is MbCanBinaryState.On,
                enabled = mbCanOk,
                settingId = settingId,
                onClick = { toggleProp(MbCanKnownVehiclePropertyId.HMA_SWITCH) },
            )
        }
        NEW_SETTING_VEHICLE_ADAS_BSD -> {
            val bsd by UniversalCanRepository.bsdState.collectAsStateWithLifecycle()
            NewSettingsToggleRow(
                label = stringResource(R.string.car_settings_bsd_title),
                description = descWithLocation(stringResource(R.string.car_settings_bsd_desc)),
                active = bsd is MbCanBinaryState.On,
                enabled = mbCanOk,
                settingId = settingId,
                onClick = { toggleProp(MbCanKnownVehiclePropertyId.BSD_SWITCH) },
            )
        }
        NEW_SETTING_VEHICLE_ADAS_DOW -> {
            val dow by UniversalCanRepository.dowState.collectAsStateWithLifecycle()
            NewSettingsToggleRow(
                label = stringResource(R.string.car_settings_dow_title),
                description = descWithLocation(stringResource(R.string.car_settings_dow_desc)),
                active = dow is MbCanBinaryState.On,
                enabled = mbCanOk,
                settingId = settingId,
                onClick = { toggleProp(MbCanKnownVehiclePropertyId.DOW_SWITCH) },
            )
        }
        NEW_SETTING_VEHICLE_ADAS_FCW -> {
            val fcw by UniversalCanRepository.fcwState.collectAsStateWithLifecycle()
            val isOn = fcw is MbCanBinaryState.On
            NewSettingsToggleRow(
                label = stringResource(R.string.car_settings_fcw_title),
                description = descWithLocation(stringResource(R.string.car_settings_fcw_desc)),
                active = isOn,
                enabled = mbCanOk,
                settingId = settingId,
                onClick = {
                    coroutineScope.launch {
                        UniversalCanRepository.execute(MbCanCommand.SetFcwEnabled(!isOn))
                    }
                },
            )
        }
        NEW_SETTING_VEHICLE_ADAS_FCW_SENSITIVITY -> {
            val fcwSens by UniversalCanRepository.fcwSensitivity.collectAsStateWithLifecycle()
            NewSettingsOptionGroup(
                title = stringResource(R.string.car_settings_fcw_sensitivity_title),
                description = descWithLocation(),
                options = listOf(
                    NewSettingsOption(
                        CarSettingsAdasDomain.encodeFcwSensitivityMbCan(FcwSensitivity.Far),
                        stringResource(R.string.car_settings_fcw_sensitivity_far),
                        enabled = mbCanOk,
                    ),
                    NewSettingsOption(
                        CarSettingsAdasDomain.encodeFcwSensitivityMbCan(FcwSensitivity.Standard),
                        stringResource(R.string.car_settings_fcw_sensitivity_standard),
                        enabled = mbCanOk,
                    ),
                    NewSettingsOption(
                        CarSettingsAdasDomain.encodeFcwSensitivityMbCan(FcwSensitivity.Near),
                        stringResource(R.string.car_settings_fcw_sensitivity_near),
                        enabled = mbCanOk,
                    ),
                ),
                selectedValue = fcwSens?.let(CarSettingsAdasDomain::encodeFcwSensitivityMbCan),
                settingId = settingId,
                onSelect = { setProp(MbCanKnownVehiclePropertyId.FCW_OPTION, it) },
            )
        }
        NEW_SETTING_VEHICLE_ADAS_LDW_SENSITIVITY -> {
            val ldwSens by UniversalCanRepository.ldwSensitivity.collectAsStateWithLifecycle()
            NewSettingsOptionGroup(
                title = stringResource(R.string.car_settings_ldw_sensitivity_title),
                description = descWithLocation(),
                options = listOf(
                    NewSettingsOption(1, stringResource(R.string.car_settings_ldw_sensitivity_high), enabled = mbCanOk),
                    NewSettingsOption(0, stringResource(R.string.car_settings_ldw_sensitivity_low), enabled = mbCanOk),
                ),
                selectedValue = ldwSens?.let { if (it == LdwSensitivity.High) 1 else 0 },
                settingId = settingId,
                onSelect = { setProp(MbCanKnownVehiclePropertyId.LAS_SENSITIVITY_LEVEL, it) },
            )
        }

        // ============================================================
        // LOCKS
        // ============================================================
        NEW_SETTING_VEHICLE_LOCKS_AUTO_LOCK -> {
            val autoLock by UniversalCanRepository.autoLockState.collectAsStateWithLifecycle()
            NewSettingsToggleRow(
                label = stringResource(R.string.car_settings_auto_lock_title),
                description = descWithLocation(stringResource(R.string.car_settings_auto_lock_desc)),
                active = autoLock is MbCanBinaryState.On,
                enabled = mbCanOk,
                settingId = settingId,
                onClick = { toggleProp(MbCanKnownVehiclePropertyId.DOOR_AUTO_LOCK) },
            )
        }
        NEW_SETTING_VEHICLE_LOCKS_AUTO_UNLOCK -> {
            val autoUnlock by UniversalCanRepository.autoUnlockState.collectAsStateWithLifecycle()
            NewSettingsToggleRow(
                label = stringResource(R.string.car_settings_auto_unlock_title),
                description = descWithLocation(stringResource(R.string.car_settings_auto_unlock_desc)),
                active = autoUnlock is MbCanBinaryState.On,
                enabled = mbCanOk,
                settingId = settingId,
                onClick = { toggleProp(MbCanKnownVehiclePropertyId.DOOR_IGNOFF_UNLOCK) },
            )
        }
        NEW_SETTING_VEHICLE_LOCKS_FOLLOW_ME_HOME -> {
            val followMeHome by UniversalCanRepository.followMeHomeMode.collectAsStateWithLifecycle()
            NewSettingsOptionGroup(
                title = stringResource(R.string.car_settings_follow_me_home_title),
                description = descWithLocation(),
                options = listOf(
                    NewSettingsOption(30, stringResource(R.string.car_settings_follow_me_home_30s), enabled = mbCanOk),
                    NewSettingsOption(60, stringResource(R.string.car_settings_follow_me_home_60s), enabled = mbCanOk),
                    NewSettingsOption(3, stringResource(R.string.car_settings_option_off), enabled = mbCanOk),
                ),
                selectedValue = followMeHome?.mbCanWriteValue,
                settingId = settingId,
                onSelect = { setProp(MbCanKnownVehiclePropertyId.HEADLIGHTS_HOMELIGHT_DELAY, it) },
            )
        }
        NEW_SETTING_VEHICLE_LOCKS_DRIVER_UNLOCK -> {
            val unlockMode by UniversalCanRepository.driverUnlockMode.collectAsStateWithLifecycle()
            NewSettingsOptionGroup(
                title = stringResource(R.string.car_settings_driver_unlock_title),
                description = descWithLocation(),
                options = listOf(
                    NewSettingsOption(1, stringResource(R.string.car_settings_driver_unlock_driver), enabled = mbCanOk),
                    NewSettingsOption(2, stringResource(R.string.car_settings_driver_unlock_all), enabled = mbCanOk),
                ),
                selectedValue = unlockMode,
                settingId = settingId,
                onSelect = { setProp(MbCanKnownVehiclePropertyId.DRIVER_UNLOCK_MODE, it) },
            )
        }
        NEW_SETTING_VEHICLE_LOCKS_REMOTE_FEEDBACK -> {
            val feedback by UniversalCanRepository.remoteLockFeedback.collectAsStateWithLifecycle()
            NewSettingsOptionGroup(
                title = stringResource(R.string.car_settings_remote_lock_feedback_title),
                description = descWithLocation(),
                options = listOf(
                    NewSettingsOption(
                        CarSettingsLocksLightsDomain.REMOTE_LOCK_FEEDBACK_LIGHT,
                        stringResource(R.string.car_settings_remote_lock_feedback_light),
                        enabled = mbCanOk,
                    ),
                    NewSettingsOption(
                        CarSettingsLocksLightsDomain.REMOTE_LOCK_FEEDBACK_HORN,
                        stringResource(R.string.car_settings_remote_lock_feedback_horn),
                        enabled = mbCanOk,
                    ),
                    NewSettingsOption(
                        CarSettingsLocksLightsDomain.REMOTE_LOCK_FEEDBACK_LIGHT_HORN,
                        stringResource(R.string.car_settings_remote_lock_feedback_light_horn),
                        enabled = mbCanOk,
                    ),
                ),
                selectedValue = feedback,
                settingId = settingId,
                onSelect = { setProp(MbCanKnownVehiclePropertyId.DEFENCES_PROMPT, it) },
            )
        }

        // ============================================================
        // LIGHTS
        // ============================================================
        NEW_SETTING_VEHICLE_LIGHTS_HEADLIGHT_MODE -> {
            val headlightModeRaw by UniversalCanRepository.headlightModeRaw.collectAsStateWithLifecycle()
            NewSettingsOptionGroup(
                title = stringResource(R.string.car_settings_headlight_mode_title),
                description = descWithLocation(),
                options = HeadlightMode.settingsOrder.map { mode ->
                    NewSettingsOption(mode.rawValue, mode.label, enabled = mbCanOk)
                },
                selectedValue = headlightModeRaw,
                settingId = settingId,
                onSelect = { setProp(MbCanKnownVehiclePropertyId.LIGHT_CONTROL, it) },
            )
        }
        NEW_SETTING_VEHICLE_LIGHTS_REAR_FOG -> {
            val rearFog by UniversalCanRepository.rearFogState.collectAsStateWithLifecycle()
            NewSettingsToggleRow(
                label = stringResource(R.string.car_settings_rear_fog_title),
                description = descWithLocation(stringResource(R.string.car_settings_rear_fog_desc)),
                active = rearFog is MbCanBinaryState.On,
                enabled = mbCanOk,
                settingId = settingId,
                onClick = { toggleProp(MbCanKnownVehiclePropertyId.REAR_FOG_LIGHT) },
            )
        }
        NEW_SETTING_VEHICLE_LIGHTS_LOW_BEAM_HEIGHT -> {
            val lowBeamHeight by UniversalCanRepository.lowBeamHeight.collectAsStateWithLifecycle()
            NewSettingsOptionGroup(
                title = stringResource(R.string.car_settings_low_beam_height_title),
                description = descWithLocation(),
                options = (1..4).map { NewSettingsOption(it, it.toString(), enabled = mbCanOk) },
                selectedValue = lowBeamHeight,
                settingId = settingId,
                onSelect = { setProp(MbCanKnownVehiclePropertyId.HIGHBEAM_ADJUST, it) },
            )
        }
        NEW_SETTING_VEHICLE_LIGHTS_TURN_FLASH_COUNT -> {
            val turnFlashCount by UniversalCanRepository.turnFlashCount.collectAsStateWithLifecycle()
            NewSettingsOptionGroup(
                title = stringResource(R.string.car_settings_turn_flash_count_title),
                description = descWithLocation(),
                options = listOf(1, 2, 3).mapNotNull { raw ->
                    CarSettingsLocksLightsDomain.turnFlashCountBlinks(raw)?.let { blinks ->
                        NewSettingsOption(raw, blinks.toString(), enabled = mbCanOk)
                    }
                },
                selectedValue = turnFlashCount,
                settingId = settingId,
                onSelect = { setProp(MbCanKnownVehiclePropertyId.TURN_FLASH_COUNT, it) },
            )
        }

        // ============================================================
        // AMBIENT LIGHT
        // ============================================================
        NEW_SETTING_VEHICLE_AMBIENT_MODE -> {
            val mode by UniversalCanRepository.atmoLightMode.collectAsStateWithLifecycle()
            NewSettingsOptionGroup(
                title = stringResource(R.string.car_settings_atmo_mode_title),
                description = descWithLocation(),
                options = listOf(
                    NewSettingsOption(AmbientLightDomain.MODE_OFF, stringResource(R.string.car_settings_option_off), enabled = mbCanOk),
                    NewSettingsOption(AmbientLightDomain.MODE_ON, stringResource(R.string.car_settings_atmo_mode_on), enabled = mbCanOk),
                    NewSettingsOption(AmbientLightDomain.MODE_FORCE, stringResource(R.string.car_settings_atmo_mode_force), enabled = mbCanOk),
                ),
                selectedValue = mode,
                settingId = settingId,
                onSelect = {
                    LauncherAmbientBsdBlinkController.onManualModeSelected(it)
                    setProp(MbCanKnownVehiclePropertyId.ATMO_LIGHT_BRIGHT, it)
                },
            )
        }
        NEW_SETTING_VEHICLE_AMBIENT_BRIGHTNESS -> {
            val mode by UniversalCanRepository.atmoLightMode.collectAsStateWithLifecycle()
            val brightness by UniversalCanRepository.atmoLightBrightness.collectAsStateWithLifecycle()
            val lightOn = (mode != AmbientLightDomain.MODE_OFF) && (mode != null)
            val enabled = mbCanOk && lightOn
            val options = (AmbientLightDomain.BRIGHTNESS_LEVEL_MIN..AmbientLightDomain.BRIGHTNESS_LEVEL_MAX)
                .mapNotNull { level ->
                    AmbientLightDomain.brightnessRawForLevel(level, isAndroid10)?.let { raw ->
                        NewSettingsOption(raw, level.toString(), enabled = enabled)
                    }
                }
            NewSettingsOptionGroup(
                title = stringResource(R.string.car_settings_atmo_brightness_title),
                description = descWithLocation(),
                options = options,
                selectedValue = brightness,
                singleRowSegmented = false,
                settingId = settingId,
                onSelect = { setProp(MbCanKnownVehiclePropertyId.ATMO_LIGHT_BRIGHTNESS, it) },
            )
        }
        NEW_SETTING_VEHICLE_AMBIENT_COLOR -> {
            val mode by UniversalCanRepository.atmoLightMode.collectAsStateWithLifecycle()
            val color by UniversalCanRepository.atmoLightColor.collectAsStateWithLifecycle()
            val enabled = mbCanOk && mode != AmbientLightDomain.MODE_OFF && mode != null
            NewSettingsOptionGroup(
                title = stringResource(R.string.car_settings_atmo_color_title),
                description = descWithLocation(),
                options = listOf(
                    NewSettingsOption(AmbientLightDomain.COLOR_BLUE, stringResource(R.string.car_settings_atmo_color_blue), enabled = enabled),
                    NewSettingsOption(AmbientLightDomain.COLOR_CYAN, stringResource(R.string.car_settings_atmo_color_cyan), enabled = enabled),
                    NewSettingsOption(AmbientLightDomain.COLOR_GREEN, stringResource(R.string.car_settings_atmo_color_green), enabled = enabled),
                    NewSettingsOption(AmbientLightDomain.COLOR_YELLOW, stringResource(R.string.car_settings_atmo_color_yellow), enabled = enabled),
                    NewSettingsOption(AmbientLightDomain.COLOR_ORANGE, stringResource(R.string.car_settings_atmo_color_orange), enabled = enabled),
                    NewSettingsOption(AmbientLightDomain.COLOR_RED, stringResource(R.string.car_settings_atmo_color_red), enabled = enabled),
                    NewSettingsOption(AmbientLightDomain.COLOR_PINK, stringResource(R.string.car_settings_atmo_color_pink), enabled = enabled),
                    NewSettingsOption(AmbientLightDomain.COLOR_VIOLET, stringResource(R.string.car_settings_atmo_color_violet), enabled = enabled),
                ),
                selectedValue = color,
                singleRowSegmented = false,
                settingId = settingId,
                onSelect = { setProp(MbCanKnownVehiclePropertyId.ATMO_LIGHT_COLOR, it) },
            )
        }
        NEW_SETTING_VEHICLE_AMBIENT_EFFECT -> {
            val mode by UniversalCanRepository.atmoLightMode.collectAsStateWithLifecycle()
            val effect by UniversalCanRepository.atmoLightStaticEffect.collectAsStateWithLifecycle()
            val enabled = mbCanOk && mode != AmbientLightDomain.MODE_OFF && mode != null
            NewSettingsOptionGroup(
                title = stringResource(R.string.car_settings_atmo_effect_title),
                description = descWithLocation(),
                options = listOf(
                    NewSettingsOption(AmbientLightDomain.EFFECT_OFF, stringResource(R.string.car_settings_option_off), enabled = enabled),
                    NewSettingsOption(AmbientLightDomain.EFFECT_MONO_BREATHING, stringResource(R.string.car_settings_atmo_effect_mono), enabled = enabled),
                    NewSettingsOption(AmbientLightDomain.EFFECT_MULTI_BREATHING, stringResource(R.string.car_settings_atmo_effect_multi), enabled = enabled),
                ),
                selectedValue = effect,
                singleRowSegmented = false,
                settingId = settingId,
                onSelect = { setProp(MbCanKnownVehiclePropertyId.STATIC_EFFECT, it) },
            )
        }
        NEW_SETTING_VEHICLE_AMBIENT_64COLOUR -> {
            val mode by UniversalCanRepository.atmoLightMode.collectAsStateWithLifecycle()
            val colour64 by UniversalCanRepository.atmoLight64Colour.collectAsStateWithLifecycle()
            val enabled = mbCanOk && mode != AmbientLightDomain.MODE_OFF && mode != null
            val colourRange = if (isAndroid10) AmbientLightDomain.COLOUR64_A10 else AmbientLightDomain.COLOUR64_A9
            var heldColour by remember(isAndroid10) { mutableStateOf<Int?>(null) }
            LaunchedEffect(colour64) {
                val held = heldColour ?: return@LaunchedEffect
                if (colour64 == held || (colour64 != null && colour64 != 0)) {
                    heldColour = null
                }
            }
            val confirmedColour = heldColour ?: colour64?.takeIf { it in colourRange }
            CanIntRangeSliderRow(
                label = stringResource(R.string.car_settings_atmo_64colour_title),
                value = confirmedColour,
                range = colourRange,
                enabled = enabled,
                description = descWithLocation(),
                settingId = settingId,
                onCommit = { picked ->
                    heldColour = picked.takeUnless { it == colour64 }
                    setProp(MbCanKnownVehiclePropertyId.SET_64COLOUR, picked)
                },
            )
        }
        NEW_SETTING_VEHICLE_AMBIENT_MUSIC -> {
            val mode by UniversalCanRepository.atmoLightMode.collectAsStateWithLifecycle()
            val musicRhythm by UniversalCanRepository.atmoLightMusicRhythm.collectAsStateWithLifecycle()
            val onRaw = if (isAndroid10) AmbientLightDomain.SWITCH_A10_ON else AmbientLightDomain.SWITCH_A9_ON
            val offRaw = if (isAndroid10) AmbientLightDomain.SWITCH_A10_OFF else AmbientLightDomain.SWITCH_A9_OFF
            val isOn = musicRhythm == onRaw
            NewSettingsToggleRow(
                label = stringResource(R.string.car_settings_atmo_music_title),
                description = descWithLocation(),
                active = isOn,
                enabled = mbCanOk && mode != AmbientLightDomain.MODE_OFF && mode != null,
                settingId = settingId,
                onClick = { setProp(MbCanKnownVehiclePropertyId.MUSICAL_RHYTHM, if (isOn) offRaw else onRaw) },
            )
        }
        NEW_SETTING_VEHICLE_AMBIENT_DRIVE_LINK -> {
            val mode by UniversalCanRepository.atmoLightMode.collectAsStateWithLifecycle()
            val driveModeLinkRev by LauncherAppConfigStore.ambientDriveModeLinkRevisionFlow
                .collectAsStateWithLifecycle()
            val isOn = remember(context, driveModeLinkRev) {
                LauncherAppConfigStore.ambientDriveModeLinkEnabled(context)
            }
            val enabled = mbCanOk && mode == AmbientLightDomain.MODE_FORCE
            NewSettingsToggleRow(
                label = stringResource(R.string.car_settings_atmo_drive_mode_link_title),
                description = descWithLocation(stringResource(R.string.car_settings_atmo_drive_mode_link_desc)),
                active = isOn,
                enabled = enabled,
                settingId = settingId,
                onClick = {
                    val next = !isOn
                    LauncherAppConfigStore.setAmbientDriveModeLinkEnabled(context, next)
                    if (next) {
                        LauncherAmbientDriveModeController.start(context)
                    }
                },
            )
        }
        NEW_SETTING_VEHICLE_AMBIENT_BSD_BLINK -> {
            val mode by UniversalCanRepository.atmoLightMode.collectAsStateWithLifecycle()
            val isBlinking by LauncherAmbientBsdBlinkController.isBlinkingFlow.collectAsStateWithLifecycle()
            val bsdBlinkRev by LauncherAppConfigStore.ambientBsdBlinkRevisionFlow
                .collectAsStateWithLifecycle()
            val isOn = remember(context, bsdBlinkRev) {
                LauncherAppConfigStore.ambientBsdBlinkEnabled(context)
            }
            val enabled = mbCanOk && ((mode != AmbientLightDomain.MODE_OFF && mode != null) || isBlinking)
            NewSettingsToggleRow(
                label = stringResource(R.string.car_settings_atmo_bsd_blink_title),
                description = descWithLocation(stringResource(R.string.car_settings_atmo_bsd_blink_desc)),
                active = isOn,
                enabled = enabled,
                settingId = settingId,
                onClick = {
                    val next = !isOn
                    LauncherAppConfigStore.setAmbientBsdBlinkEnabled(context, next)
                    if (next) {
                        LauncherAmbientBsdBlinkController.start(context)
                    }
                },
            )
        }
        NEW_SETTING_VEHICLE_AMBIENT_WELCOME_LAMP -> {
            val welcomeLamp by UniversalCanRepository.atmoLightWelcomeLamp.collectAsStateWithLifecycle()
            val onRaw = if (isAndroid10) AmbientLightDomain.SWITCH_A10_ON else AmbientLightDomain.SWITCH_A9_ON
            val offRaw = if (isAndroid10) AmbientLightDomain.SWITCH_A10_OFF else AmbientLightDomain.SWITCH_A9_OFF
            val isOn = welcomeLamp == onRaw
            NewSettingsToggleRow(
                label = stringResource(R.string.car_settings_atmo_welcome_lamp_title),
                description = descWithLocation(),
                active = isOn,
                enabled = mbCanOk,
                settingId = settingId,
                onClick = { setProp(MbCanKnownVehiclePropertyId.WELCOME_LAMP, if (isOn) offRaw else onRaw) },
            )
        }

        // ============================================================
        // WIPERS & MIRRORS
        // ============================================================
        NEW_SETTING_VEHICLE_WIPERS_MAINTENANCE -> {
            val wiperMaintenance by UniversalCanRepository.wiperMaintenanceState.collectAsStateWithLifecycle()
            NewSettingsToggleRow(
                label = stringResource(R.string.car_settings_wiper_maintenance_title),
                description = descWithLocation(stringResource(R.string.car_settings_wiper_maintenance_desc)),
                active = wiperMaintenance is MbCanBinaryState.On,
                enabled = mbCanOk,
                settingId = settingId,
                onClick = { toggleProp(MbCanKnownVehiclePropertyId.WIPER_MAINTENANCE_SWITCH) },
            )
        }
        NEW_SETTING_VEHICLE_WIPERS_PARKING_RADAR -> {
            val parkingRadar by UniversalCanRepository.parkingRadarState.collectAsStateWithLifecycle()
            NewSettingsToggleRow(
                label = stringResource(R.string.car_settings_parking_radar_title),
                description = descWithLocation(stringResource(R.string.car_settings_parking_radar_desc)),
                active = parkingRadar is MbCanBinaryState.On,
                enabled = mbCanOk,
                settingId = settingId,
                onClick = { toggleProp(MbCanKnownVehiclePropertyId.PARKING_RADAR_SWITCH) },
            )
        }
        NEW_SETTING_VEHICLE_WIPERS_SENSITIVITY -> {
            val sensitivity by UniversalCanRepository.wiperSensitivity.collectAsStateWithLifecycle()
            NewSettingsOptionGroup(
                title = stringResource(R.string.car_settings_wiper_sensitivity_title),
                description = descWithLocation(),
                options = (1..4).map { NewSettingsOption(it, it.toString(), enabled = mbCanOk) },
                selectedValue = sensitivity,
                settingId = settingId,
                onSelect = { setProp(MbCanKnownVehiclePropertyId.WIPER_SENSITIVITY, it) },
            )
        }
        NEW_SETTING_VEHICLE_WIPERS_REAR_WIPER -> {
            val rearWiper by UniversalCanRepository.rearWiperState.collectAsStateWithLifecycle()
            NewSettingsToggleRow(
                label = stringResource(R.string.car_settings_rear_wiper_title),
                description = descWithLocation(stringResource(R.string.car_settings_rear_wiper_desc)),
                active = rearWiper is MbCanBinaryState.On,
                enabled = mbCanOk,
                settingId = settingId,
                onClick = { toggleProp(MbCanKnownVehiclePropertyId.REAR_WIPER) },
            )
        }
        NEW_SETTING_VEHICLE_WIPERS_MIRROR_AUTOFOLD -> {
            val mirrorAutoFold by UniversalCanRepository.mirrorAutoFoldState.collectAsStateWithLifecycle()
            NewSettingsToggleRow(
                label = stringResource(R.string.car_settings_mirror_autofold_title),
                description = descWithLocation(stringResource(R.string.car_settings_mirror_autofold_desc)),
                active = mirrorAutoFold is MbCanBinaryState.On,
                enabled = mbCanOk,
                settingId = settingId,
                onClick = { toggleProp(MbCanKnownVehiclePropertyId.MIRROR_AUTOFOLD) },
            )
        }

        // ============================================================
        // WINDOWS / SUNSHADE / SUNROOF
        // ============================================================
        NEW_SETTING_VEHICLE_WINDOWS_SUNSHADE -> {
            val raw by UniversalCanRepository.bodyComfortRaw.collectAsStateWithLifecycle()
            var lastShade by rememberSaveable { mutableStateOf<Int?>(null) }
            val selected = BodyComfortDomain.selectedShadeRoofWriteValues(raw.sunshade, lastShade, allowTilt = false)
                .firstOrNull()
            NewSettingsOptionGroup(
                title = stringResource(
                    R.string.car_settings_windows_row_with_status,
                    stringResource(R.string.car_settings_windows_sunshade_title),
                    shadeRoofStatusText(raw.sunshade),
                ),
                description = descWithLocation(),
                options = shadePositionOptions(enabled = mbCanOk),
                selectedValue = selected,
                singleRowSegmented = false,
                settingId = settingId,
                onSelect = { value ->
                    lastShade = value
                    setProp(MbCanKnownVehiclePropertyId.SUNSHADE_POS, value)
                },
            )
        }
        NEW_SETTING_VEHICLE_WINDOWS_SUNROOF -> {
            val raw by UniversalCanRepository.bodyComfortRaw.collectAsStateWithLifecycle()
            var lastRoof by rememberSaveable { mutableStateOf<Int?>(null) }
            val selected = BodyComfortDomain.selectedShadeRoofWriteValues(raw.sunroof, lastRoof, allowTilt = true)
                .firstOrNull()
            val options = shadePositionOptions(enabled = mbCanOk) + NewSettingsOption(
                MbCanKnownVehiclePropertyId.SUNROOF_TILT,
                stringResource(R.string.car_settings_windows_tilt),
                enabled = mbCanOk,
            )
            NewSettingsOptionGroup(
                title = stringResource(
                    R.string.car_settings_windows_row_with_status,
                    stringResource(R.string.car_settings_windows_sunroof_title),
                    shadeRoofStatusText(raw.sunroof),
                ),
                description = descWithLocation(),
                options = options,
                selectedValue = selected,
                singleRowSegmented = false,
                settingId = settingId,
                onSelect = { value ->
                    lastRoof = value
                    setProp(MbCanKnownVehiclePropertyId.SUNROOF_CONTROL, value)
                },
            )
        }
        NEW_SETTING_VEHICLE_WINDOWS_ALL -> {
            val raw by UniversalCanRepository.bodyComfortRaw.collectAsStateWithLifecycle()
            var lastAll by rememberSaveable { mutableStateOf<Int?>(null) }
            val statusAll = listOf(
                windowStatusText(raw.windowFl, isAndroid10),
                windowStatusText(raw.windowFr, isAndroid10),
                windowStatusText(raw.windowRl, isAndroid10),
                windowStatusText(raw.windowRr, isAndroid10),
            ).joinToString(" / ")
            NewSettingsOptionGroup(
                title = stringResource(
                    R.string.car_settings_windows_row_with_status,
                    stringResource(R.string.car_settings_windows_all_title),
                    statusAll,
                ),
                description = descWithLocation(),
                options = windowCommandOptions(isAndroid10, enabled = mbCanOk),
                selectedValue = lastAll,
                settingId = settingId,
                onSelect = { value ->
                    lastAll = value
                    setProp(MbCanKnownVehiclePropertyId.WINDOW_POS, value)
                },
            )
        }
        NEW_SETTING_VEHICLE_WINDOWS_FL -> {
            val raw by UniversalCanRepository.bodyComfortRaw.collectAsStateWithLifecycle()
            var lastCmd by rememberSaveable { mutableStateOf<Int?>(null) }
            val selected = BodyComfortDomain.selectedWindowWriteValues(raw.windowFl, lastCmd, isAndroid10).firstOrNull()
            NewSettingsOptionGroup(
                title = stringResource(
                    R.string.car_settings_windows_row_with_status,
                    stringResource(R.string.car_settings_windows_fl_title),
                    windowStatusText(raw.windowFl, isAndroid10),
                ),
                description = descWithLocation(),
                options = windowCommandOptions(isAndroid10, enabled = mbCanOk),
                selectedValue = selected,
                settingId = settingId,
                onSelect = { value ->
                    lastCmd = value
                    setProp(MbCanKnownVehiclePropertyId.WINDOW_FL_POS, value)
                },
            )
        }
        NEW_SETTING_VEHICLE_WINDOWS_FR -> {
            val raw by UniversalCanRepository.bodyComfortRaw.collectAsStateWithLifecycle()
            var lastCmd by rememberSaveable { mutableStateOf<Int?>(null) }
            val selected = BodyComfortDomain.selectedWindowWriteValues(raw.windowFr, lastCmd, isAndroid10).firstOrNull()
            NewSettingsOptionGroup(
                title = stringResource(
                    R.string.car_settings_windows_row_with_status,
                    stringResource(R.string.car_settings_windows_fr_title),
                    windowStatusText(raw.windowFr, isAndroid10),
                ),
                description = descWithLocation(),
                options = windowCommandOptions(isAndroid10, enabled = mbCanOk),
                selectedValue = selected,
                settingId = settingId,
                onSelect = { value ->
                    lastCmd = value
                    setProp(MbCanKnownVehiclePropertyId.WINDOW_FR_POS, value)
                },
            )
        }
        NEW_SETTING_VEHICLE_WINDOWS_RL -> {
            val raw by UniversalCanRepository.bodyComfortRaw.collectAsStateWithLifecycle()
            var lastCmd by rememberSaveable { mutableStateOf<Int?>(null) }
            val selected = BodyComfortDomain.selectedWindowWriteValues(raw.windowRl, lastCmd, isAndroid10).firstOrNull()
            NewSettingsOptionGroup(
                title = stringResource(
                    R.string.car_settings_windows_row_with_status,
                    stringResource(R.string.car_settings_windows_rl_title),
                    windowStatusText(raw.windowRl, isAndroid10),
                ),
                description = descWithLocation(),
                options = windowCommandOptions(isAndroid10, enabled = mbCanOk),
                selectedValue = selected,
                settingId = settingId,
                onSelect = { value ->
                    lastCmd = value
                    setProp(MbCanKnownVehiclePropertyId.WINDOW_RL_POS, value)
                },
            )
        }
        NEW_SETTING_VEHICLE_WINDOWS_RR -> {
            val raw by UniversalCanRepository.bodyComfortRaw.collectAsStateWithLifecycle()
            var lastCmd by rememberSaveable { mutableStateOf<Int?>(null) }
            val selected = BodyComfortDomain.selectedWindowWriteValues(raw.windowRr, lastCmd, isAndroid10).firstOrNull()
            NewSettingsOptionGroup(
                title = stringResource(
                    R.string.car_settings_windows_row_with_status,
                    stringResource(R.string.car_settings_windows_rr_title),
                    windowStatusText(raw.windowRr, isAndroid10),
                ),
                description = descWithLocation(),
                options = windowCommandOptions(isAndroid10, enabled = mbCanOk),
                selectedValue = selected,
                settingId = settingId,
                onSelect = { value ->
                    lastCmd = value
                    setProp(MbCanKnownVehiclePropertyId.WINDOW_RR_POS, value)
                },
            )
        }

        // ============================================================
        // CLIMATE
        // ============================================================
        NEW_SETTING_VEHICLE_CLIMATE_CUSTOM_MODE -> {
            val customMode by UniversalCanRepository.hvacCustomMode.collectAsStateWithLifecycle()
            NewSettingsOptionGroup(
                title = stringResource(R.string.car_settings_hvac_custom_title),
                description = descWithLocation(),
                options = listOf(
                    NewSettingsOption(MbCanKnownVehiclePropertyId.HVAC_CUSTOM_ECO, stringResource(R.string.car_settings_option_eco), enabled = mbCanOk),
                    NewSettingsOption(MbCanKnownVehiclePropertyId.HVAC_CUSTOM_COMFORT, stringResource(R.string.car_settings_option_comfort), enabled = mbCanOk),
                    NewSettingsOption(MbCanKnownVehiclePropertyId.HVAC_CUSTOM_STRONG, stringResource(R.string.car_settings_option_strong), enabled = mbCanOk),
                ),
                selectedValue = customMode?.mbCanValue,
                settingId = settingId,
                onSelect = { setProp(MbCanKnownVehiclePropertyId.HVAC_CUSTOM, it) },
            )
        }
        NEW_SETTING_VEHICLE_CLIMATE_AC_MAX -> {
            val acMax by UniversalCanRepository.hvacAcMaxState.collectAsStateWithLifecycle()
            NewSettingsToggleRow(
                label = stringResource(R.string.car_settings_hvac_ac_max_title),
                description = descWithLocation(stringResource(R.string.car_settings_hvac_ac_max_desc)),
                active = acMax is MbCanBinaryState.On,
                enabled = mbCanOk,
                settingId = settingId,
                onClick = { toggleProp(MbCanKnownVehiclePropertyId.HVAC_AC_MAX) },
            )
        }
        NEW_SETTING_VEHICLE_CLIMATE_AC -> {
            val acPower by UniversalCanRepository.hvacAcPowerState.collectAsStateWithLifecycle()
            NewSettingsToggleRow(
                label = stringResource(R.string.car_settings_hvac_ac_title),
                description = descWithLocation(stringResource(R.string.car_settings_hvac_ac_desc)),
                active = acPower is MbCanBinaryState.On,
                enabled = mbCanOk,
                settingId = settingId,
                onClick = { toggleProp(MbCanKnownVehiclePropertyId.HVAC_POWER) },
            )
        }
        NEW_SETTING_VEHICLE_CLIMATE_AUTO -> {
            val autoState by UniversalCanRepository.hvacAutoState.collectAsStateWithLifecycle()
            NewSettingsToggleRow(
                label = stringResource(R.string.car_settings_hvac_auto_title),
                description = descWithLocation(stringResource(R.string.car_settings_hvac_auto_desc)),
                active = autoState is MbCanBinaryState.On,
                enabled = mbCanOk,
                settingId = settingId,
                onClick = { toggleProp(MbCanKnownVehiclePropertyId.HVAC_AUTO_STATE) },
            )
        }
        NEW_SETTING_VEHICLE_CLIMATE_ANION_PURIFY -> {
            val anionPurify by UniversalCanRepository.hvacPm25State.collectAsStateWithLifecycle()
            NewSettingsToggleRow(
                label = stringResource(R.string.car_settings_anion_purify_title),
                description = descWithLocation(stringResource(R.string.car_settings_anion_purify_desc)),
                active = anionPurify is MbCanBinaryState.On,
                enabled = mbCanOk,
                settingId = settingId,
                onClick = { toggleProp(MbCanKnownVehiclePropertyId.HVAC_AQS) },
            )
        }
        NEW_SETTING_VEHICLE_CLIMATE_FRAGRANCE_SWITCH -> {
            val fragranceSwitch by UniversalCanRepository.fragranceSwitchState.collectAsStateWithLifecycle()
            NewSettingsToggleRow(
                label = stringResource(R.string.car_settings_fragrance_switch_title),
                description = descWithLocation(stringResource(R.string.car_settings_fragrance_switch_desc)),
                active = fragranceSwitch is MbCanBinaryState.On,
                enabled = a9ConfigAvailable,
                settingId = settingId,
                onClick = { toggleProp(MbCanKnownVehiclePropertyId.FRAGRANCE_SWITCH) },
            )
        }
        NEW_SETTING_VEHICLE_CLIMATE_FRAGRANCE_SMELL -> {
            val fragranceSwitch by UniversalCanRepository.fragranceSwitchState.collectAsStateWithLifecycle()
            val fragranceSmell by UniversalCanRepository.fragranceSmell.collectAsStateWithLifecycle()
            val enabled = a9ConfigAvailable && fragranceSwitch is MbCanBinaryState.On
            NewSettingsOptionGroup(
                title = stringResource(R.string.car_settings_fragrance_smell_title),
                description = descWithLocation(),
                options = listOf(
                    NewSettingsOption(1, stringResource(R.string.car_settings_fragrance_smell_meteor), enabled = enabled),
                    NewSettingsOption(2, stringResource(R.string.car_settings_fragrance_smell_boss), enabled = enabled),
                    NewSettingsOption(3, stringResource(R.string.car_settings_fragrance_smell_tea), enabled = enabled),
                ),
                selectedValue = fragranceSmell,
                settingId = settingId,
                onSelect = { setProp(MbCanKnownVehiclePropertyId.FRAGRANCE_SMELL, it) },
            )
        }
        NEW_SETTING_VEHICLE_CLIMATE_FRAGRANCE_CONCENTRATION -> {
            val fragranceSwitch by UniversalCanRepository.fragranceSwitchState.collectAsStateWithLifecycle()
            val concentration by UniversalCanRepository.fragranceConcentration.collectAsStateWithLifecycle()
            val enabled = a9ConfigAvailable && fragranceSwitch is MbCanBinaryState.On
            NewSettingsOptionGroup(
                title = stringResource(R.string.car_settings_fragrance_concentration_title),
                description = descWithLocation(),
                options = listOf(
                    NewSettingsOption(1, stringResource(R.string.car_settings_fragrance_concentration_low), enabled = enabled),
                    NewSettingsOption(2, stringResource(R.string.car_settings_fragrance_concentration_mid), enabled = enabled),
                    NewSettingsOption(3, stringResource(R.string.car_settings_fragrance_concentration_high), enabled = enabled),
                ),
                selectedValue = concentration,
                settingId = settingId,
                onSelect = { setProp(MbCanKnownVehiclePropertyId.FRAGRANCE_CONCENTRATION, it) },
            )
        }
        NEW_SETTING_VEHICLE_CLIMATE_RECIRC -> {
            val recirculation by UniversalCanRepository.hvacAirRecirculationState.collectAsStateWithLifecycle()
            NewSettingsToggleRow(
                label = stringResource(R.string.car_settings_hvac_recirc_title),
                description = descWithLocation(stringResource(R.string.car_settings_hvac_recirc_desc)),
                active = recirculation is MbCanBinaryState.On,
                enabled = mbCanOk,
                settingId = settingId,
                onClick = { toggleProp(MbCanKnownVehiclePropertyId.HVAC_AIR_RECIRCULATION) },
            )
        }
        NEW_SETTING_VEHICLE_CLIMATE_SYNC -> {
            val sync by UniversalCanRepository.hvacSyncState.collectAsStateWithLifecycle()
            NewSettingsToggleRow(
                label = stringResource(R.string.car_settings_hvac_sync_title),
                description = descWithLocation(stringResource(R.string.car_settings_hvac_sync_desc)),
                active = sync is MbCanBinaryState.On,
                enabled = mbCanOk,
                settingId = settingId,
                onClick = { toggleProp(MbCanKnownVehiclePropertyId.HVAC_SYNC_SWITCH) },
            )
        }
        NEW_SETTING_VEHICLE_CLIMATE_REAR_DEFROST -> {
            val rearDefrost by UniversalCanRepository.hvacDefrosterState.collectAsStateWithLifecycle()
            NewSettingsToggleRow(
                label = stringResource(R.string.car_settings_hvac_rear_defrost_title),
                description = descWithLocation(stringResource(R.string.car_settings_hvac_rear_defrost_desc)),
                active = rearDefrost is MbCanBinaryState.On,
                enabled = mbCanOk,
                settingId = settingId,
                onClick = { toggleProp(MbCanKnownVehiclePropertyId.HVAC_DEFROSTER_SWITCH) },
            )
        }
        NEW_SETTING_VEHICLE_CLIMATE_FRONT_WINDSCREEN_HEAT -> {
            val frontWindscreenHeat by UniversalCanRepository.frontWindscreenHeatState.collectAsStateWithLifecycle()
            NewSettingsToggleRow(
                label = stringResource(R.string.car_settings_front_windscreen_heat_title),
                description = descWithLocation(stringResource(R.string.car_settings_front_windscreen_heat_desc)),
                active = frontWindscreenHeat is MbCanBinaryState.On,
                enabled = mbCanOk,
                settingId = settingId,
                onClick = { toggleProp(MbCanKnownVehiclePropertyId.FRONT_WINDSCREEN_HEAT_SWITCH) },
            )
        }
        NEW_SETTING_VEHICLE_CLIMATE_STEERING_HEAT -> {
            val steeringHeat by UniversalCanRepository.steeringWheelHeatState.collectAsStateWithLifecycle()
            NewSettingsToggleRow(
                label = stringResource(R.string.car_settings_steering_heat_title),
                description = descWithLocation(stringResource(R.string.car_settings_steering_heat_desc)),
                active = steeringHeat is MbCanBinaryState.On,
                enabled = mbCanOk,
                settingId = settingId,
                onClick = { toggleProp(MbCanKnownVehiclePropertyId.STEERING_WHEEL_HEAT_SWITCH) },
            )
        }
        NEW_SETTING_VEHICLE_CLIMATE_FIRST_BLOWING -> {
            val firstBlowing by UniversalCanRepository.firstBlowingState.collectAsStateWithLifecycle()
            NewSettingsToggleRow(
                label = stringResource(R.string.car_settings_first_blowing_title),
                description = descWithLocation(stringResource(R.string.car_settings_first_blowing_desc)),
                active = firstBlowing is MbCanBinaryState.On,
                enabled = mbCanOk,
                settingId = settingId,
                onClick = { toggleProp(MbCanKnownVehiclePropertyId.POWER_FIRST_BREATH) },
            )
        }
        NEW_SETTING_VEHICLE_CLIMATE_BT_REDUCE_FAN -> {
            val btReduceFan by UniversalCanRepository.btReduceFanState.collectAsStateWithLifecycle()
            NewSettingsToggleRow(
                label = stringResource(R.string.car_settings_bt_reduce_fan_title),
                description = descWithLocation(stringResource(R.string.car_settings_bt_reduce_fan_desc)),
                active = btReduceFan is MbCanBinaryState.On,
                enabled = mbCanOk,
                settingId = settingId,
                onClick = { toggleProp(MbCanKnownVehiclePropertyId.BT_REDUCED_WIND_SPEED) },
            )
        }
        NEW_SETTING_VEHICLE_CLIMATE_AUTO_VENTILATION -> {
            val autoVentilation by UniversalCanRepository.autoVentilationState.collectAsStateWithLifecycle()
            NewSettingsToggleRow(
                label = stringResource(R.string.car_settings_auto_ventilation_title),
                description = descWithLocation(stringResource(R.string.car_settings_auto_ventilation_desc)),
                active = autoVentilation is MbCanBinaryState.On,
                enabled = mbCanOk,
                settingId = settingId,
                onClick = { toggleProp(MbCanKnownVehiclePropertyId.HVAC_VENTILATION_AUTO_SWITCH) },
            )
        }

        // ============================================================
        // SCREENS / HUD
        // ============================================================
        NEW_SETTING_VEHICLE_SCREENS_HU_AUTO_BRIGHTNESS -> {
            val huAutoBrightness by HeadUnitBrightnessRepository.autoBrightness.collectAsStateWithLifecycle()
            val canWrite = HeadUnitBrightnessRepository.canWrite(context)
            NewSettingsToggleRow(
                label = stringResource(R.string.car_settings_hu_screen_auto_brightness_title),
                description = descWithLocation(if (!canWrite) stringResource(R.string.car_settings_hu_permission_desc) else null),
                active = huAutoBrightness == true,
                enabled = canWrite,
                settingId = settingId,
                onClick = { HeadUnitBrightnessRepository.writeAutoBrightness(context, huAutoBrightness != true) },
            )
        }
        NEW_SETTING_VEHICLE_SCREENS_HU_BRIGHTNESS -> {
            val huBrightness by HeadUnitBrightnessRepository.brightnessUiLevel.collectAsStateWithLifecycle()
            val huAutoBrightness by HeadUnitBrightnessRepository.autoBrightness.collectAsStateWithLifecycle()
            val canWrite = HeadUnitBrightnessRepository.canWrite(context)
            val enabled = canWrite && huAutoBrightness != true
            CanIntRangeSliderRow(
                label = stringResource(R.string.car_settings_hu_screen_brightness_title),
                value = huBrightness,
                range = HeadUnitBrightnessDomain.UI_MIN..HeadUnitBrightnessDomain.UI_MAX,
                enabled = enabled,
                description = descWithLocation(if (!canWrite) stringResource(R.string.car_settings_hu_permission_desc) else null),
                settingId = settingId,
                commitLive = true,
                onCommit = { HeadUnitBrightnessRepository.writeBrightnessUiLevel(context, it) },
            )
        }
        NEW_SETTING_VEHICLE_SCREENS_HU_THEME -> {
            val huTheme by HeadUnitDayNightRepository.nightModeAutoState.collectAsStateWithLifecycle()
            val canWriteSecure =
                context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) ==
                    PackageManager.PERMISSION_GRANTED
            NewSettingsOptionGroup(
                title = stringResource(R.string.car_settings_hu_theme_title),
                description = descWithLocation(if (!canWriteSecure) stringResource(R.string.car_settings_hu_permission_desc) else null),
                options = listOf(
                    NewSettingsOption(
                        HeadUnitDayNightMapping.NIGHT_MODE_LIGHT_MANUAL,
                        stringResource(R.string.car_settings_theme_light),
                        enabled = canWriteSecure,
                    ),
                    NewSettingsOption(
                        HeadUnitDayNightMapping.NIGHT_MODE_DARK_MANUAL,
                        stringResource(R.string.car_settings_theme_dark),
                        enabled = canWriteSecure,
                    ),
                    NewSettingsOption(
                        HeadUnitDayNightMapping.NIGHT_MODE_AUTO,
                        stringResource(R.string.car_settings_theme_auto),
                        enabled = canWriteSecure,
                    ),
                ),
                selectedValue = huTheme,
                settingId = settingId,
                onSelect = { modeValue ->
                    when (modeValue) {
                        HeadUnitDayNightMapping.NIGHT_MODE_LIGHT_MANUAL ->
                            HeadUnitDayNightRepository.setSystemDark(context, dark = false)
                        HeadUnitDayNightMapping.NIGHT_MODE_DARK_MANUAL ->
                            HeadUnitDayNightRepository.setSystemDark(context, dark = true)
                        HeadUnitDayNightMapping.NIGHT_MODE_AUTO ->
                            HeadUnitDayNightRepository.setSystemAuto(context)
                    }
                },
            )
        }
        NEW_SETTING_VEHICLE_SCREENS_HUD_SWITCH -> {
            val hudSwitch by UniversalCanRepository.hudSwitchState.collectAsStateWithLifecycle()
            NewSettingsToggleRow(
                label = stringResource(R.string.car_settings_hud_switch_title),
                description = descWithLocation(stringResource(R.string.car_settings_hud_switch_desc)),
                active = hudSwitch is MbCanBinaryState.On,
                enabled = mbCanOk,
                settingId = settingId,
                onClick = { toggleProp(MbCanKnownVehiclePropertyId.HUD_SWITCH) },
            )
        }
        NEW_SETTING_VEHICLE_SCREENS_HUD_HEIGHT -> {
            val hudHeight by UniversalCanRepository.hudHeight.collectAsStateWithLifecycle()
            CanIntRangeSliderRow(
                label = stringResource(R.string.car_settings_hud_height_title),
                value = hudHeight,
                range = CarSettingsHudDomain.HUD_LEVEL_MIN..CarSettingsHudDomain.HUD_LEVEL_MAX,
                enabled = mbCanOk,
                description = descWithLocation(),
                settingId = settingId,
                onCommit = { setProp(MbCanKnownVehiclePropertyId.HUD_HEIGHT, it) },
            )
        }
        NEW_SETTING_VEHICLE_SCREENS_HUD_BRIGHTNESS -> {
            val hudBrightness by UniversalCanRepository.hudBrightness.collectAsStateWithLifecycle()
            CanIntRangeSliderRow(
                label = stringResource(R.string.car_settings_hud_brightness_title),
                value = hudBrightness,
                range = CarSettingsHudDomain.HUD_LEVEL_MIN..CarSettingsHudDomain.HUD_LEVEL_MAX,
                enabled = mbCanOk,
                description = descWithLocation(),
                settingId = settingId,
                onCommit = { setProp(MbCanKnownVehiclePropertyId.HUD_BRIGHTNESS, it) },
            )
        }
        NEW_SETTING_VEHICLE_SCREENS_HUD_DISPLAY_MODE -> {
            val hudDisplayMode by UniversalCanRepository.hudDisplayMode.collectAsStateWithLifecycle()
            NewSettingsOptionGroup(
                title = stringResource(R.string.car_settings_hud_display_mode_title),
                description = descWithLocation(),
                options = listOf(
                    NewSettingsOption(
                        CarSettingsHudDomain.HUD_MODE_STANDARD,
                        stringResource(R.string.car_settings_hud_display_mode_standard),
                        enabled = mbCanOk,
                    ),
                    NewSettingsOption(
                        CarSettingsHudDomain.HUD_MODE_SNOW,
                        stringResource(R.string.car_settings_hud_display_mode_snow),
                        enabled = mbCanOk,
                    ),
                ),
                selectedValue = hudDisplayMode,
                settingId = settingId,
                onSelect = { setProp(MbCanKnownVehiclePropertyId.HUD_DISPLAY_MODE, it) },
            )
        }
        NEW_SETTING_VEHICLE_SCREENS_HUD_AUTO_BRIGHTNESS -> {
            val hudAutoBrightness by UniversalCanRepository.hudAutoBrightnessState.collectAsStateWithLifecycle()
            NewSettingsToggleRow(
                label = stringResource(R.string.car_settings_hud_auto_brightness_title),
                description = descWithLocation(stringResource(R.string.car_settings_hud_auto_brightness_desc)),
                active = hudAutoBrightness is MbCanBinaryState.On,
                enabled = mbCanOk,
                settingId = settingId,
                onClick = { toggleProp(MbCanKnownVehiclePropertyId.HUD_AUTO_BRIGHTNESS) },
            )
        }
        NEW_SETTING_VEHICLE_SCREENS_ICM_AUTO_BRIGHTNESS -> {
            val icmBrightnessMode by UniversalCanRepository.icmBrightnessMode.collectAsStateWithLifecycle()
            val isAuto = icmBrightnessMode == 0
            NewSettingsToggleRow(
                label = stringResource(R.string.car_settings_icm_auto_brightness_title),
                description = descWithLocation(stringResource(R.string.car_settings_icm_auto_brightness_desc)),
                active = isAuto,
                enabled = mbCanOk,
                settingId = settingId,
                onClick = { setProp(MbCanKnownVehiclePropertyId.ICM_BRIGHTNESS_MODE, if (isAuto) 1 else 0) },
            )
        }
        NEW_SETTING_VEHICLE_SCREENS_ICM_MANUAL_BRIGHTNESS -> {
            val icmBrightnessMode by UniversalCanRepository.icmBrightnessMode.collectAsStateWithLifecycle()
            val icmManualBrightness by UniversalCanRepository.icmManualBrightness.collectAsStateWithLifecycle()
            CanIntRangeSliderRow(
                label = stringResource(R.string.car_settings_icm_manual_brightness_title),
                value = icmManualBrightness,
                range = CarSettingsHudDomain.HUD_LEVEL_MIN..CarSettingsHudDomain.HUD_LEVEL_MAX,
                enabled = mbCanOk && icmBrightnessMode != 0,
                description = descWithLocation(),
                settingId = settingId,
                onCommit = { setProp(MbCanKnownVehiclePropertyId.ICM_BRIGHTNESS_MANUAL, it) },
            )
        }
        NEW_SETTING_VEHICLE_SCREENS_OVERSPEED_ALARM -> {
            val overspeedKmh by UniversalCanRepository.overspeedAlarmKmh.collectAsStateWithLifecycle()
            var draggingKmh by remember { mutableStateOf<Int?>(null) }
            val shown = draggingKmh ?: overspeedKmh ?: CarSettingsHudDomain.OVERSPEED_MIN_KMH
            val valueText = if (draggingKmh != null || overspeedKmh != null) "$shown" else "—"
            val stepCount =
                ((CarSettingsHudDomain.OVERSPEED_MAX_KMH - CarSettingsHudDomain.OVERSPEED_MIN_KMH) /
                    CarSettingsHudDomain.OVERSPEED_STEP_KMH) - 1
            NewSettingsSliderRow(
                label = stringResource(R.string.car_settings_overspeed_alarm_title),
                value = shown.toFloat(),
                valueText = valueText,
                valueRange = CarSettingsHudDomain.OVERSPEED_MIN_KMH.toFloat()..CarSettingsHudDomain.OVERSPEED_MAX_KMH.toFloat(),
                steps = stepCount.coerceAtLeast(0),
                enabled = mbCanOk,
                description = descWithLocation(),
                settingId = settingId,
                onValueChange = { raw ->
                    val snapped = CarSettingsHudDomain.OVERSPEED_MIN_KMH +
                        ((raw - CarSettingsHudDomain.OVERSPEED_MIN_KMH) / CarSettingsHudDomain.OVERSPEED_STEP_KMH)
                            .roundToInt() * CarSettingsHudDomain.OVERSPEED_STEP_KMH
                    draggingKmh = snapped.coerceIn(
                        CarSettingsHudDomain.OVERSPEED_MIN_KMH,
                        CarSettingsHudDomain.OVERSPEED_MAX_KMH,
                    )
                },
                onValueChangeFinished = {
                    val picked = draggingKmh ?: return@NewSettingsSliderRow
                    draggingKmh = null
                    CarSettingsHudDomain.encodeOverspeedKmh(picked)?.let { raw ->
                        setProp(MbCanKnownVehiclePropertyId.OVERSPEED_ALARM_SET, raw)
                    }
                },
            )
        }
    }
}

@Composable
private fun PlatformVolumeSliderRow(
    label: String,
    channel: PlatformVolumeChannel,
    value: Int,
    description: String?,
    settingId: String,
    onVolumeChange: (Int) -> Unit,
) {
    val clamped = value.coerceIn(channel.minVal, channel.maxVal)
    NewSettingsSliderRow(
        label = label,
        value = clamped.toFloat(),
        valueText = clamped.toString(),
        valueRange = channel.minVal.toFloat()..channel.maxVal.toFloat(),
        steps = (channel.maxVal - channel.minVal - 1).coerceAtLeast(0),
        description = description,
        settingId = settingId,
        onValueChange = { raw ->
            val target = raw.roundToInt().coerceIn(channel.minVal, channel.maxVal)
            if (target != clamped) {
                onVolumeChange(target)
            }
        },
    )
}

@Composable
private fun CanIntRangeSliderRow(
    label: String,
    value: Int?,
    range: IntRange,
    enabled: Boolean,
    description: String?,
    settingId: String,
    formatValue: (Int) -> String = { it.toString() },
    commitLive: Boolean = false,
    onCommit: (Int) -> Unit,
) {
    var dragging by remember(range) { mutableStateOf<Int?>(null) }
    val shown = dragging ?: value?.coerceIn(range) ?: range.first
    val valueText = when {
        dragging != null -> formatValue(dragging!!)
        value != null -> formatValue(value.coerceIn(range))
        else -> "—"
    }
    NewSettingsSliderRow(
        label = label,
        value = shown.toFloat(),
        valueText = valueText,
        valueRange = range.first.toFloat()..range.last.toFloat(),
        steps = (range.last - range.first - 1).coerceAtLeast(0),
        enabled = enabled,
        description = description,
        settingId = settingId,
        onValueChange = { raw ->
            val picked = raw.roundToInt().coerceIn(range)
            if (commitLive) {
                if (picked != (dragging ?: value)) {
                    dragging = picked
                    onCommit(picked)
                }
            } else {
                dragging = picked
            }
        },
        onValueChangeFinished = {
            val picked = dragging ?: return@NewSettingsSliderRow
            dragging = null
            if (!commitLive) {
                onCommit(picked)
            }
        },
    )
}

@Composable
private fun shadePositionOptions(enabled: Boolean): List<NewSettingsOption<Int>> {
    val closed = stringResource(R.string.car_settings_windows_closed_percent)
    val open = stringResource(R.string.car_settings_windows_open_percent)
    return BodyComfortWrite.SHADE_VALUES.map { raw ->
        val label = when (raw) {
            BodyComfortWrite.SHADE_VALUES.first -> closed
            BodyComfortWrite.SHADE_VALUES.last -> open
            else -> "${(raw - 1) * 10}%"
        }
        NewSettingsOption(raw, label, enabled = enabled)
    }
}

@Composable
private fun windowCommandOptions(android10: Boolean, enabled: Boolean): List<NewSettingsOption<Int>> {
    if (android10) {
        return listOf(
            NewSettingsOption(
                MbCanKnownVehiclePropertyId.WINDOW_A10_CLOSE,
                stringResource(R.string.car_settings_windows_close),
                enabled = enabled,
            ),
            NewSettingsOption(
                MbCanKnownVehiclePropertyId.WINDOW_A10_OPEN,
                stringResource(R.string.car_settings_windows_open_cmd),
                enabled = enabled,
            ),
            NewSettingsOption(
                MbCanKnownVehiclePropertyId.WINDOW_A10_VENT,
                stringResource(R.string.car_settings_windows_vent),
                enabled = enabled,
            ),
        )
    }
    return listOf(
        NewSettingsOption(0, stringResource(R.string.car_settings_windows_closed_percent), enabled = enabled),
        NewSettingsOption(
            BodyComfortDomain.WINDOW_A9_VENT_PERCENT,
            stringResource(R.string.car_settings_windows_vent_percent),
            enabled = enabled,
        ),
        NewSettingsOption(
            BodyComfortDomain.WINDOW_A9_COMFORT_OPEN_PERCENT,
            "80%",
            enabled = enabled,
        ),
        NewSettingsOption(100, stringResource(R.string.car_settings_windows_open_percent), enabled = enabled),
    )
}

@Composable
private fun shadeRoofStatusText(raw: Int?): String =
    if (BodyComfortDomain.shadeRoofTilted(raw)) {
        stringResource(R.string.car_settings_windows_status_tilt)
    } else {
        raw?.takeIf { it in 0..100 }?.let { "$it%" }
            ?: stringResource(R.string.car_settings_windows_status_unknown)
    }

@Composable
private fun windowStatusText(raw: Int?, android10: Boolean): String {
    if (android10) {
        return when {
            raw == 1 -> stringResource(R.string.car_settings_windows_status_closed)
            raw != null && raw in BodyComfortDomain.WINDOW_A10_STATUS_RANGE ->
                stringResource(R.string.car_settings_windows_status_open)
            else -> stringResource(R.string.car_settings_windows_status_unknown)
        }
    }
    return when {
        raw == BodyComfortDomain.WINDOW_RAW_BETWEEN_STOPS ->
            stringResource(R.string.car_settings_windows_status_between)
        raw != null && raw in 0..100 -> "$raw%"
        else -> stringResource(R.string.car_settings_windows_status_unknown)
    }
}
