package vad.dashing.tbox.ui.launcher

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import vad.dashing.tbox.DclLogRecorder
import vad.dashing.tbox.GearboxType
import vad.dashing.tbox.HeadUnitCanMode
import vad.dashing.tbox.PlatformAudioDomain
import vad.dashing.tbox.mbcan.AmbientLightDomain
import vad.dashing.tbox.mbcan.Android10VhalRepository
import vad.dashing.tbox.mbcan.CarSettingsAdasDomain
import vad.dashing.tbox.mbcan.CarSettingsAudioDomain
import vad.dashing.tbox.mbcan.CarSettingsHudDomain
import vad.dashing.tbox.mbcan.MbCanAvailability
import vad.dashing.tbox.mbcan.MbCanBinaryState
import vad.dashing.tbox.mbcan.MbCanCommand
import vad.dashing.tbox.mbcan.MbCanCommandPolicy
import vad.dashing.tbox.mbcan.MbCanCommandRegistry
import vad.dashing.tbox.mbcan.MbCanCommandResult
import vad.dashing.tbox.mbcan.MbCanEngineFacade
import vad.dashing.tbox.mbcan.MbCanKnownAudioPropertyId
import vad.dashing.tbox.mbcan.MbCanKnownVehiclePropertyId
import vad.dashing.tbox.mbcan.MbCanRepository
import vad.dashing.tbox.mbcan.MbCanSignal
import vad.dashing.tbox.mbcan.UniversalCanRepository
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

internal const val CAR_PROFILE_PREF_PREFIX = "car_profile_"

internal object CarProfilePrefKeys {
    // Chassis
    const val DRIVE_MODE = "${CAR_PROFILE_PREF_PREFIX}drive_mode"
    const val DRIVE_MODE_6DCT_WET = "${CAR_PROFILE_PREF_PREFIX}drive_mode_6dct_wet"
    const val EPS_MODE = "${CAR_PROFILE_PREF_PREFIX}eps_mode"
    const val ESC_OFF = "${CAR_PROFILE_PREF_PREFIX}esc_off"

    // Driver Assist
    const val AVH = "${CAR_PROFILE_PREF_PREFIX}avh"
    const val SLA = "${CAR_PROFILE_PREF_PREFIX}sla"
    const val LAS_MODE = "${CAR_PROFILE_PREF_PREFIX}las_mode"
    const val TJA_ICA = "${CAR_PROFILE_PREF_PREFIX}tja_ica"
    const val ACC_TIME_GAP = "${CAR_PROFILE_PREF_PREFIX}acc_time_gap"
    const val HMA = "${CAR_PROFILE_PREF_PREFIX}hma"
    const val BSD = "${CAR_PROFILE_PREF_PREFIX}bsd"
    const val DOW = "${CAR_PROFILE_PREF_PREFIX}dow"
    const val FCW = "${CAR_PROFILE_PREF_PREFIX}fcw"
    const val FCW_SENSITIVITY = "${CAR_PROFILE_PREF_PREFIX}fcw_sensitivity"
    const val LDW_SENSITIVITY = "${CAR_PROFILE_PREF_PREFIX}ldw_sensitivity"

    // Locks & Body
    const val AUTO_LOCK = "${CAR_PROFILE_PREF_PREFIX}auto_lock"
    const val AUTO_UNLOCK = "${CAR_PROFILE_PREF_PREFIX}auto_unlock"
    const val FOLLOW_ME_HOME = "${CAR_PROFILE_PREF_PREFIX}follow_me_home"
    const val DRIVER_UNLOCK = "${CAR_PROFILE_PREF_PREFIX}driver_unlock"
    const val REMOTE_FEEDBACK = "${CAR_PROFILE_PREF_PREFIX}remote_feedback"
    const val WINDOW_AUTOCLOSE = "${CAR_PROFILE_PREF_PREFIX}window_autoclose"

    // Lights
    const val LOW_BEAM_HEIGHT = "${CAR_PROFILE_PREF_PREFIX}low_beam_height"
    const val TURN_FLASH_COUNT = "${CAR_PROFILE_PREF_PREFIX}turn_flash_count"

    // Ambient Light (stored in canonical format: brightness 1..8, 64colour 0..63, switches Boolean)
    const val ATMO_MODE = "${CAR_PROFILE_PREF_PREFIX}atmo_mode"
    const val ATMO_BRIGHTNESS = "${CAR_PROFILE_PREF_PREFIX}atmo_brightness"
    const val ATMO_COLOR = "${CAR_PROFILE_PREF_PREFIX}atmo_color"
    const val ATMO_EFFECT = "${CAR_PROFILE_PREF_PREFIX}atmo_effect"
    const val ATMO_64COLOUR = "${CAR_PROFILE_PREF_PREFIX}atmo_64colour"
    const val ATMO_MUSIC = "${CAR_PROFILE_PREF_PREFIX}atmo_music"
    const val ATMO_WELCOME_LAMP = "${CAR_PROFILE_PREF_PREFIX}atmo_welcome_lamp"

    // Wipers, Mirrors & Comfort
    const val WIPER_SENSITIVITY = "${CAR_PROFILE_PREF_PREFIX}wiper_sensitivity"
    const val MIRROR_AUTOFOLD = "${CAR_PROFILE_PREF_PREFIX}mirror_autofold"
    const val MIRROR_REVERSE_TURN = "${CAR_PROFILE_PREF_PREFIX}mirror_reverse_turn"
    const val PARKING_RADAR = "${CAR_PROFILE_PREF_PREFIX}parking_radar"
    const val WELCOME_SEAT = "${CAR_PROFILE_PREF_PREFIX}welcome_seat"
    const val WIRELESS_CHARGING = "${CAR_PROFILE_PREF_PREFIX}wireless_charging"

    // Climate (persistent comfort preferences only)
    const val HVAC_CUSTOM = "${CAR_PROFILE_PREF_PREFIX}hvac_custom"
    const val HVAC_AQS = "${CAR_PROFILE_PREF_PREFIX}hvac_aqs"
    const val FRAGRANCE_SWITCH = "${CAR_PROFILE_PREF_PREFIX}fragrance_switch"
    const val FRAGRANCE_SMELL = "${CAR_PROFILE_PREF_PREFIX}fragrance_smell"
    const val FRAGRANCE_CONCENTRATION = "${CAR_PROFILE_PREF_PREFIX}fragrance_concentration"
    const val FIRST_BLOWING = "${CAR_PROFILE_PREF_PREFIX}first_blowing"
    const val BT_REDUCE_FAN = "${CAR_PROFILE_PREF_PREFIX}bt_reduce_fan"
    const val AUTO_VENTILATION = "${CAR_PROFILE_PREF_PREFIX}auto_ventilation"

    // HUD, ICM & Head Unit Screen
    const val HUD_SWITCH = "${CAR_PROFILE_PREF_PREFIX}hud_switch"
    const val HUD_HEIGHT = "${CAR_PROFILE_PREF_PREFIX}hud_height"
    const val HUD_BRIGHTNESS = "${CAR_PROFILE_PREF_PREFIX}hud_brightness"
    const val HUD_DISPLAY_MODE = "${CAR_PROFILE_PREF_PREFIX}hud_display_mode"
    const val HUD_AUTO_BRIGHTNESS = "${CAR_PROFILE_PREF_PREFIX}hud_auto_brightness"
    const val ICM_BRIGHTNESS_MODE = "${CAR_PROFILE_PREF_PREFIX}icm_brightness_mode"
    const val ICM_MANUAL_BRIGHTNESS = "${CAR_PROFILE_PREF_PREFIX}icm_manual_brightness"
    const val OVERSPEED_ALARM = "${CAR_PROFILE_PREF_PREFIX}overspeed_alarm"
    const val HU_AUTO_BRIGHTNESS = "${CAR_PROFILE_PREF_PREFIX}hu_auto_brightness"
    const val HU_BRIGHTNESS = "${CAR_PROFILE_PREF_PREFIX}hu_brightness"

    // Audio (persistent sound preferences; volume sliders excluded)
    const val AUDIO_HEADREST = "${CAR_PROFILE_PREF_PREFIX}audio_headrest"
    const val AUDIO_VOLUME_SPEED = "${CAR_PROFILE_PREF_PREFIX}audio_volume_speed"
    const val AUDIO_KEY_TONE = "${CAR_PROFILE_PREF_PREFIX}audio_key_tone"
    const val AUDIO_RADAR_ALARM = "${CAR_PROFILE_PREF_PREFIX}audio_radar_alarm"
    const val AUDIO_EQ_MODE = "${CAR_PROFILE_PREF_PREFIX}audio_eq_mode"
    const val AUDIO_EQ_TREBLE = "${CAR_PROFILE_PREF_PREFIX}audio_eq_treble"
    const val AUDIO_EQ_MID = "${CAR_PROFILE_PREF_PREFIX}audio_eq_mid"
    const val AUDIO_EQ_BASS = "${CAR_PROFILE_PREF_PREFIX}audio_eq_bass"
    const val AUDIO_BALANCE = "${CAR_PROFILE_PREF_PREFIX}audio_balance"
    const val AUDIO_FADER = "${CAR_PROFILE_PREF_PREFIX}audio_fader"
}

internal sealed class VehiclePlatformApplyAction {
    data class SetHeadrestMode(val mode: Int) : VehiclePlatformApplyAction()
    data class SetHuAutoBrightness(val enabled: Boolean) : VehiclePlatformApplyAction()
    data class SetHuBrightness(val level: Int) : VehiclePlatformApplyAction()
}

internal sealed class VehicleCanApplyAction {
    data class ExecuteCommand(val command: MbCanCommand) : VehicleCanApplyAction()
    data class SetSlaEnabled(val enabled: Boolean) : VehicleCanApplyAction()
}

internal data class VehicleProfileApplyPlan(
    val platformActions: List<VehiclePlatformApplyAction>,
    val canActions: List<VehicleCanApplyAction>,
)

private val CAN_INT_PREF_BY_PROPERTY_ID: Map<Int, String> = mapOf(
    MbCanKnownVehiclePropertyId.VEHICLE_DRIVEMODE to CarProfilePrefKeys.DRIVE_MODE,
    MbCanKnownVehiclePropertyId.VEHICLE_DRIVEMODE_6DCT_WET to CarProfilePrefKeys.DRIVE_MODE_6DCT_WET,
    MbCanKnownVehiclePropertyId.VEHICLE_PROPERTY_EPS_MODE to CarProfilePrefKeys.EPS_MODE,
    MbCanKnownVehiclePropertyId.LAS_MODE_SELECTION to CarProfilePrefKeys.LAS_MODE,
    MbCanKnownVehiclePropertyId.ACC_TIME_GAP_SET to CarProfilePrefKeys.ACC_TIME_GAP,
    MbCanKnownVehiclePropertyId.FCW_OPTION to CarProfilePrefKeys.FCW_SENSITIVITY,
    MbCanKnownVehiclePropertyId.LAS_SENSITIVITY_LEVEL to CarProfilePrefKeys.LDW_SENSITIVITY,
    MbCanKnownVehiclePropertyId.HEADLIGHTS_HOMELIGHT_DELAY to CarProfilePrefKeys.FOLLOW_ME_HOME,
    MbCanKnownVehiclePropertyId.DRIVER_UNLOCK_MODE to CarProfilePrefKeys.DRIVER_UNLOCK,
    MbCanKnownVehiclePropertyId.DEFENCES_PROMPT to CarProfilePrefKeys.REMOTE_FEEDBACK,
    MbCanKnownVehiclePropertyId.HIGHBEAM_ADJUST to CarProfilePrefKeys.LOW_BEAM_HEIGHT,
    MbCanKnownVehiclePropertyId.TURN_FLASH_COUNT to CarProfilePrefKeys.TURN_FLASH_COUNT,
    MbCanKnownVehiclePropertyId.ATMO_LIGHT_BRIGHT to CarProfilePrefKeys.ATMO_MODE,
    MbCanKnownVehiclePropertyId.ATMO_LIGHT_COLOR to CarProfilePrefKeys.ATMO_COLOR,
    MbCanKnownVehiclePropertyId.STATIC_EFFECT to CarProfilePrefKeys.ATMO_EFFECT,
    MbCanKnownVehiclePropertyId.WIPER_SENSITIVITY to CarProfilePrefKeys.WIPER_SENSITIVITY,
    MbCanKnownVehiclePropertyId.HVAC_CUSTOM to CarProfilePrefKeys.HVAC_CUSTOM,
    MbCanKnownVehiclePropertyId.FRAGRANCE_SMELL to CarProfilePrefKeys.FRAGRANCE_SMELL,
    MbCanKnownVehiclePropertyId.FRAGRANCE_CONCENTRATION to CarProfilePrefKeys.FRAGRANCE_CONCENTRATION,
    MbCanKnownVehiclePropertyId.HUD_HEIGHT to CarProfilePrefKeys.HUD_HEIGHT,
    MbCanKnownVehiclePropertyId.HUD_BRIGHTNESS to CarProfilePrefKeys.HUD_BRIGHTNESS,
    MbCanKnownVehiclePropertyId.HUD_DISPLAY_MODE to CarProfilePrefKeys.HUD_DISPLAY_MODE,
    MbCanKnownVehiclePropertyId.ICM_BRIGHTNESS_MODE to CarProfilePrefKeys.ICM_BRIGHTNESS_MODE,
    MbCanKnownVehiclePropertyId.ICM_BRIGHTNESS_MANUAL to CarProfilePrefKeys.ICM_MANUAL_BRIGHTNESS,
    MbCanKnownVehiclePropertyId.OVERSPEED_ALARM_SET to CarProfilePrefKeys.OVERSPEED_ALARM,
)

private val CAN_BINARY_PREF_BY_PROPERTY_ID: Map<Int, String> = mapOf(
    MbCanKnownVehiclePropertyId.ESC_OFF_SWITCH to CarProfilePrefKeys.ESC_OFF,
    MbCanKnownVehiclePropertyId.AVH_SWITCH to CarProfilePrefKeys.AVH,
    MbCanKnownVehiclePropertyId.TJA_ICA to CarProfilePrefKeys.TJA_ICA,
    MbCanKnownVehiclePropertyId.HMA_SWITCH to CarProfilePrefKeys.HMA,
    MbCanKnownVehiclePropertyId.BSD_SWITCH to CarProfilePrefKeys.BSD,
    MbCanKnownVehiclePropertyId.DOW_SWITCH to CarProfilePrefKeys.DOW,
    MbCanKnownVehiclePropertyId.DOOR_AUTO_LOCK to CarProfilePrefKeys.AUTO_LOCK,
    MbCanKnownVehiclePropertyId.DOOR_IGNOFF_UNLOCK to CarProfilePrefKeys.AUTO_UNLOCK,
    MbCanKnownVehiclePropertyId.WINDOW_AUTOCLOSE_SWITCH to CarProfilePrefKeys.WINDOW_AUTOCLOSE,
    MbCanKnownVehiclePropertyId.MIRROR_AUTOFOLD to CarProfilePrefKeys.MIRROR_AUTOFOLD,
    MbCanKnownVehiclePropertyId.MIRROR_REVERSE_TURN to CarProfilePrefKeys.MIRROR_REVERSE_TURN,
    MbCanKnownVehiclePropertyId.PARKING_RADAR_SWITCH to CarProfilePrefKeys.PARKING_RADAR,
    MbCanKnownVehiclePropertyId.WELCOME_SEAT to CarProfilePrefKeys.WELCOME_SEAT,
    MbCanKnownVehiclePropertyId.CHG_WIRELESS_SWITCH to CarProfilePrefKeys.WIRELESS_CHARGING,
    MbCanKnownVehiclePropertyId.HVAC_AQS to CarProfilePrefKeys.HVAC_AQS,
    MbCanKnownVehiclePropertyId.FRAGRANCE_SWITCH to CarProfilePrefKeys.FRAGRANCE_SWITCH,
    MbCanKnownVehiclePropertyId.POWER_FIRST_BREATH to CarProfilePrefKeys.FIRST_BLOWING,
    MbCanKnownVehiclePropertyId.BT_REDUCED_WIND_SPEED to CarProfilePrefKeys.BT_REDUCE_FAN,
    MbCanKnownVehiclePropertyId.HVAC_VENTILATION_AUTO_SWITCH to CarProfilePrefKeys.AUTO_VENTILATION,
    MbCanKnownVehiclePropertyId.HUD_SWITCH to CarProfilePrefKeys.HUD_SWITCH,
    MbCanKnownVehiclePropertyId.HUD_AUTO_BRIGHTNESS to CarProfilePrefKeys.HUD_AUTO_BRIGHTNESS,
)

private val CAN_AUDIO_INT_PREF_BY_PROPERTY_ID: Map<Int, String> = mapOf(
    MbCanKnownAudioPropertyId.VOLUME_SPEED to CarProfilePrefKeys.AUDIO_VOLUME_SPEED,
    MbCanKnownAudioPropertyId.VOLUME_KEY to CarProfilePrefKeys.AUDIO_KEY_TONE,
    MbCanKnownAudioPropertyId.VOLUME_RADAR to CarProfilePrefKeys.AUDIO_RADAR_ALARM,
    MbCanKnownAudioPropertyId.EQ_MODE to CarProfilePrefKeys.AUDIO_EQ_MODE,
    MbCanKnownAudioPropertyId.EQ_BAND_TREBLE to CarProfilePrefKeys.AUDIO_EQ_TREBLE,
    MbCanKnownAudioPropertyId.EQ_BAND_MIDDLE to CarProfilePrefKeys.AUDIO_EQ_MID,
    MbCanKnownAudioPropertyId.EQ_BAND_BASS to CarProfilePrefKeys.AUDIO_EQ_BASS,
    MbCanKnownAudioPropertyId.BALANCE to CarProfilePrefKeys.AUDIO_BALANCE,
    MbCanKnownAudioPropertyId.FADER to CarProfilePrefKeys.AUDIO_FADER,
)

private val A9_ONLY_PREF_KEYS: Set<String> = setOf(
    CarProfilePrefKeys.WINDOW_AUTOCLOSE,
    CarProfilePrefKeys.MIRROR_REVERSE_TURN,
    CarProfilePrefKeys.WELCOME_SEAT,
    CarProfilePrefKeys.WIRELESS_CHARGING,
    CarProfilePrefKeys.FRAGRANCE_SWITCH,
    CarProfilePrefKeys.FRAGRANCE_SMELL,
    CarProfilePrefKeys.FRAGRANCE_CONCENTRATION,
    CarProfilePrefKeys.AUDIO_KEY_TONE,
    CarProfilePrefKeys.AUDIO_RADAR_ALARM,
    CarProfilePrefKeys.AUDIO_EQ_MODE,
    CarProfilePrefKeys.AUDIO_EQ_TREBLE,
    CarProfilePrefKeys.AUDIO_EQ_MID,
    CarProfilePrefKeys.AUDIO_EQ_BASS,
    CarProfilePrefKeys.AUDIO_BALANCE,
    CarProfilePrefKeys.AUDIO_FADER,
)

private val SIGNAL_BY_PREF_KEY: Map<String, MbCanSignal> = mapOf(
    CarProfilePrefKeys.DRIVE_MODE to MbCanSignal.CarSettingsVehicleParams,
    CarProfilePrefKeys.DRIVE_MODE_6DCT_WET to MbCanSignal.CarSettingsVehicleParams,
    CarProfilePrefKeys.EPS_MODE to MbCanSignal.CarSettingsVehicleParams,
    CarProfilePrefKeys.ESC_OFF to MbCanSignal.EspOffSwitch,
    CarProfilePrefKeys.AVH to MbCanSignal.AvhSwitch,
    CarProfilePrefKeys.SLA to MbCanSignal.SlaSpeedLimit,
    CarProfilePrefKeys.LAS_MODE to MbCanSignal.LasModeSelection,
    CarProfilePrefKeys.TJA_ICA to MbCanSignal.TjaIca,
    CarProfilePrefKeys.ACC_TIME_GAP to MbCanSignal.AccTimeGap,
    CarProfilePrefKeys.HMA to MbCanSignal.HmaSwitch,
    CarProfilePrefKeys.BSD to MbCanSignal.Bsd,
    CarProfilePrefKeys.DOW to MbCanSignal.Dow,
    CarProfilePrefKeys.FCW to MbCanSignal.Fcw,
    CarProfilePrefKeys.FCW_SENSITIVITY to MbCanSignal.FcwSensitivity,
    CarProfilePrefKeys.LDW_SENSITIVITY to MbCanSignal.LdwSensitivity,
    CarProfilePrefKeys.AUTO_LOCK to MbCanSignal.AutoLock,
    CarProfilePrefKeys.AUTO_UNLOCK to MbCanSignal.AutoUnlock,
    CarProfilePrefKeys.FOLLOW_ME_HOME to MbCanSignal.FollowMeHome,
    CarProfilePrefKeys.DRIVER_UNLOCK to MbCanSignal.DriverUnlockMode,
    CarProfilePrefKeys.REMOTE_FEEDBACK to MbCanSignal.RemoteLockFeedback,
    CarProfilePrefKeys.LOW_BEAM_HEIGHT to MbCanSignal.LowBeamHeight,
    CarProfilePrefKeys.TURN_FLASH_COUNT to MbCanSignal.TurnFlashCount,
    CarProfilePrefKeys.ATMO_MODE to MbCanSignal.AmbientLight,
    CarProfilePrefKeys.ATMO_BRIGHTNESS to MbCanSignal.AmbientLight,
    CarProfilePrefKeys.ATMO_COLOR to MbCanSignal.AmbientLight,
    CarProfilePrefKeys.ATMO_EFFECT to MbCanSignal.AmbientLight,
    CarProfilePrefKeys.ATMO_64COLOUR to MbCanSignal.AmbientLight,
    CarProfilePrefKeys.ATMO_MUSIC to MbCanSignal.AmbientLight,
    CarProfilePrefKeys.ATMO_WELCOME_LAMP to MbCanSignal.AmbientLight,
    CarProfilePrefKeys.WIPER_SENSITIVITY to MbCanSignal.WiperSensitivity,
    CarProfilePrefKeys.MIRROR_AUTOFOLD to MbCanSignal.MirrorAutoFold,
    CarProfilePrefKeys.PARKING_RADAR to MbCanSignal.ParkingRadar,
    CarProfilePrefKeys.WIRELESS_CHARGING to MbCanSignal.WirelessChargingSwitch,
    CarProfilePrefKeys.HVAC_CUSTOM to MbCanSignal.HvacCustomMode,
    CarProfilePrefKeys.HVAC_AQS to MbCanSignal.HvacPm25,
    CarProfilePrefKeys.FRAGRANCE_SWITCH to MbCanSignal.FragranceSwitch,
    CarProfilePrefKeys.FRAGRANCE_SMELL to MbCanSignal.FragranceSmell,
    CarProfilePrefKeys.FRAGRANCE_CONCENTRATION to MbCanSignal.FragranceConcentration,
    CarProfilePrefKeys.FIRST_BLOWING to MbCanSignal.FirstBlowing,
    CarProfilePrefKeys.BT_REDUCE_FAN to MbCanSignal.BtReduceFan,
    CarProfilePrefKeys.AUTO_VENTILATION to MbCanSignal.AutoVentilation,
    CarProfilePrefKeys.HUD_SWITCH to MbCanSignal.HudSwitch,
    CarProfilePrefKeys.HUD_HEIGHT to MbCanSignal.HudHeight,
    CarProfilePrefKeys.HUD_BRIGHTNESS to MbCanSignal.HudBrightness,
    CarProfilePrefKeys.HUD_DISPLAY_MODE to MbCanSignal.HudDisplayMode,
    CarProfilePrefKeys.HUD_AUTO_BRIGHTNESS to MbCanSignal.HudAutoBrightness,
    CarProfilePrefKeys.ICM_BRIGHTNESS_MODE to MbCanSignal.IcmBrightnessMode,
    CarProfilePrefKeys.ICM_MANUAL_BRIGHTNESS to MbCanSignal.IcmManualBrightness,
    CarProfilePrefKeys.OVERSPEED_ALARM to MbCanSignal.OverspeedAlarm,
    CarProfilePrefKeys.AUDIO_VOLUME_SPEED to MbCanSignal.AudioVolumeSpeed,
    CarProfilePrefKeys.AUDIO_KEY_TONE to MbCanSignal.AudioKeyToneVolume,
    CarProfilePrefKeys.AUDIO_RADAR_ALARM to MbCanSignal.AudioRadarAlarmVolume,
    CarProfilePrefKeys.AUDIO_EQ_MODE to MbCanSignal.AudioEqMode,
    CarProfilePrefKeys.AUDIO_EQ_TREBLE to MbCanSignal.AudioEqTreble,
    CarProfilePrefKeys.AUDIO_EQ_MID to MbCanSignal.AudioEqMiddle,
    CarProfilePrefKeys.AUDIO_EQ_BASS to MbCanSignal.AudioEqBass,
    CarProfilePrefKeys.AUDIO_BALANCE to MbCanSignal.AudioBalance,
    CarProfilePrefKeys.AUDIO_FADER to MbCanSignal.AudioFader,
)

private val PLATFORM_PREF_KEYS: Set<String> = setOf(
    CarProfilePrefKeys.AUDIO_HEADREST,
    CarProfilePrefKeys.HU_AUTO_BRIGHTNESS,
    CarProfilePrefKeys.HU_BRIGHTNESS,
)

internal fun collectRequiredCanSignals(
    savedValues: Map<String, Any?>,
    isAndroid10: Boolean,
): Set<MbCanSignal> {
    val signals = linkedSetOf<MbCanSignal>()
    for (key in savedValues.keys) {
        if (isAndroid10 && key in A9_ONLY_PREF_KEYS) continue
        SIGNAL_BY_PREF_KEY[key]?.let { signals += it }
    }
    return signals
}

internal fun resolveRecordedEntryForCanCommand(
    command: MbCanCommand,
    appliedValue: Int?,
    isAndroid10: Boolean,
): Pair<String, Any>? = when (command) {
    is MbCanCommand.SetFcwEnabled -> CarProfilePrefKeys.FCW to command.enabled
    is MbCanCommand.SetAudioProperty -> {
        val prefKey = CAN_AUDIO_INT_PREF_BY_PROPERTY_ID[command.propertyId] ?: return null
        val value = appliedValue ?: command.value
        prefKey to value
    }
    is MbCanCommand.SetProperty -> resolveRecordedVehicleProperty(
        propertyId = command.propertyId,
        rawValue = appliedValue ?: command.value,
        isAndroid10 = isAndroid10,
        fromToggle = false,
    )
    is MbCanCommand.ToggleProperty -> {
        val value = appliedValue ?: return null
        resolveRecordedVehicleProperty(
            propertyId = command.propertyId,
            rawValue = value,
            isAndroid10 = isAndroid10,
            fromToggle = true,
        )
    }
    is MbCanCommand.ToggleAudioProperty,
    is MbCanCommand.RefreshSignal,
    -> null
}

private fun resolveRecordedVehicleProperty(
    propertyId: Int,
    rawValue: Int,
    isAndroid10: Boolean,
    fromToggle: Boolean,
): Pair<String, Any>? {
    when (propertyId) {
        MbCanKnownVehiclePropertyId.VEHICLE_TSR_SWITCH -> {
            val enabled = when (rawValue) {
                2 -> true
                1, 0 -> false
                else -> return null
            }
            return CarProfilePrefKeys.SLA to enabled
        }
        MbCanKnownVehiclePropertyId.FCW_SWITCH -> {
            val enabled = when (rawValue) {
                2 -> true
                1 -> false
                else -> return null
            }
            return CarProfilePrefKeys.FCW to enabled
        }
        MbCanKnownVehiclePropertyId.ATMO_LIGHT_BRIGHTNESS -> {
            val level = AmbientLightDomain.brightnessLevelFromRaw(rawValue, isAndroid10) ?: return null
            return CarProfilePrefKeys.ATMO_BRIGHTNESS to level
        }
        MbCanKnownVehiclePropertyId.SET_64COLOUR -> {
            val canonical = if (isAndroid10) {
                (rawValue - 1).takeIf { it in AmbientLightDomain.COLOUR64_A9 }
            } else {
                rawValue.takeIf { it in AmbientLightDomain.COLOUR64_A9 }
            } ?: return null
            return CarProfilePrefKeys.ATMO_64COLOUR to canonical
        }
        MbCanKnownVehiclePropertyId.MUSICAL_RHYTHM,
        MbCanKnownVehiclePropertyId.WELCOME_LAMP,
        -> {
            val prefKey = if (propertyId == MbCanKnownVehiclePropertyId.MUSICAL_RHYTHM) {
                CarProfilePrefKeys.ATMO_MUSIC
            } else {
                CarProfilePrefKeys.ATMO_WELCOME_LAMP
            }
            val enabled = decodeAmbientSwitchEnabled(rawValue, isAndroid10, fromToggle) ?: return null
            return prefKey to enabled
        }
    }

    CAN_INT_PREF_BY_PROPERTY_ID[propertyId]?.let { prefKey ->
        return prefKey to rawValue
    }

    CAN_BINARY_PREF_BY_PROPERTY_ID[propertyId]?.let { prefKey ->
        val policy = (MbCanCommandRegistry.get(propertyId)?.policy as? MbCanCommandPolicy.ToggleBinary)
            ?: return null
        val enabled = when (rawValue) {
            policy.onValue -> true
            policy.offValue -> false
            else -> return null
        }
        return prefKey to enabled
    }

    return null
}

private fun decodeAmbientSwitchEnabled(
    rawValue: Int,
    isAndroid10: Boolean,
    fromToggle: Boolean,
): Boolean? {
    if (isAndroid10 && !fromToggle) {
        return when (rawValue) {
            AmbientLightDomain.SWITCH_A10_ON -> true
            AmbientLightDomain.SWITCH_A10_OFF -> false
            AmbientLightDomain.SWITCH_A9_ON -> true
            else -> null
        }
    }
    return when (rawValue) {
        AmbientLightDomain.SWITCH_A9_ON -> true
        AmbientLightDomain.SWITCH_A9_OFF -> false
        AmbientLightDomain.SWITCH_A10_OFF -> false
        else -> null
    }
}

private fun encodeCanonicalBinaryProperty(propertyId: Int, enabled: Boolean): Int? {
    val policy = (MbCanCommandRegistry.get(propertyId)?.policy as? MbCanCommandPolicy.ToggleBinary)
        ?: return null
    return if (enabled) policy.onValue else policy.offValue
}

private fun encodeAmbientSwitchRaw(enabled: Boolean, isAndroid10: Boolean): Int =
    if (isAndroid10) {
        if (enabled) AmbientLightDomain.SWITCH_A10_ON else AmbientLightDomain.SWITCH_A10_OFF
    } else {
        if (enabled) AmbientLightDomain.SWITCH_A9_ON else AmbientLightDomain.SWITCH_A9_OFF
    }

internal fun buildVehicleProfileApplyPlan(
    savedValues: Map<String, Any?>,
    isAndroid10: Boolean,
    isManualGearbox: Boolean,
    ambientDriveModeLinkEnabled: Boolean,
    liveValues: Map<String, Any?> = emptyMap(),
    previousSavedValues: Map<String, Any?>? = null,
    onlyWhenLiveKnownAndMismatched: Boolean = false,
): VehicleProfileApplyPlan {
    val platformActions = mutableListOf<VehiclePlatformApplyAction>()
    val canActions = mutableListOf<VehicleCanApplyAction>()

    fun intOf(key: String): Int? = (savedValues[key] as? Number)?.toInt()
    fun boolOf(key: String): Boolean? = savedValues[key] as? Boolean

    fun shouldApply(key: String, targetCanonicalValue: Any): Boolean {
        val live = liveValues[key]
        if (live != null) {
            return live != targetCanonicalValue
        }
        if (onlyWhenLiveKnownAndMismatched) {
            return false
        }
        if (previousSavedValues != null) {
            return previousSavedValues[key] != targetCanonicalValue
        }
        return true
    }

    fun addSetInt(key: String, propertyId: Int) {
        val value = intOf(key) ?: return
        if (!shouldApply(key, value)) return
        canActions += VehicleCanApplyAction.ExecuteCommand(MbCanCommand.SetProperty(propertyId, value))
    }

    fun addSetBinary(key: String, propertyId: Int) {
        val enabled = boolOf(key) ?: return
        if (!shouldApply(key, enabled)) return
        val raw = encodeCanonicalBinaryProperty(propertyId, enabled) ?: return
        canActions += VehicleCanApplyAction.ExecuteCommand(MbCanCommand.SetProperty(propertyId, raw))
    }

    fun addSetAudioInt(key: String, propertyId: Int) {
        val value = intOf(key) ?: return
        if (!shouldApply(key, value)) return
        canActions += VehicleCanApplyAction.ExecuteCommand(MbCanCommand.SetAudioProperty(propertyId, value))
    }

    // --- Platform (non-CAN) settings ---
    intOf(CarProfilePrefKeys.AUDIO_HEADREST)
        ?.takeIf { it in PlatformAudioDomain.headrestUiValues }
        ?.let { mode ->
            if (shouldApply(CarProfilePrefKeys.AUDIO_HEADREST, mode)) {
                platformActions += VehiclePlatformApplyAction.SetHeadrestMode(mode)
            }
        }
    val huAutoBrightness = boolOf(CarProfilePrefKeys.HU_AUTO_BRIGHTNESS)
    if (huAutoBrightness != null && shouldApply(CarProfilePrefKeys.HU_AUTO_BRIGHTNESS, huAutoBrightness)) {
        platformActions += VehiclePlatformApplyAction.SetHuAutoBrightness(huAutoBrightness)
    }
    if (huAutoBrightness != true) {
        intOf(CarProfilePrefKeys.HU_BRIGHTNESS)
            ?.takeIf { it in HeadUnitBrightnessDomain.UI_MIN..HeadUnitBrightnessDomain.UI_MAX }
            ?.let { level ->
                if (shouldApply(CarProfilePrefKeys.HU_BRIGHTNESS, level)) {
                    platformActions += VehiclePlatformApplyAction.SetHuBrightness(level)
                }
            }
    }

    // --- 1. Chassis ---
    addSetInt(CarProfilePrefKeys.DRIVE_MODE, MbCanKnownVehiclePropertyId.VEHICLE_DRIVEMODE)
    if (!isManualGearbox) {
        addSetInt(CarProfilePrefKeys.DRIVE_MODE_6DCT_WET, MbCanKnownVehiclePropertyId.VEHICLE_DRIVEMODE_6DCT_WET)
    }
    addSetInt(CarProfilePrefKeys.EPS_MODE, MbCanKnownVehiclePropertyId.VEHICLE_PROPERTY_EPS_MODE)
    addSetBinary(CarProfilePrefKeys.ESC_OFF, MbCanKnownVehiclePropertyId.ESC_OFF_SWITCH)

    // --- 2. Driver Assist ---
    addSetBinary(CarProfilePrefKeys.AVH, MbCanKnownVehiclePropertyId.AVH_SWITCH)
    boolOf(CarProfilePrefKeys.SLA)?.let { enabled ->
        if (shouldApply(CarProfilePrefKeys.SLA, enabled)) {
            canActions += VehicleCanApplyAction.SetSlaEnabled(enabled)
        }
    }
    addSetInt(CarProfilePrefKeys.LAS_MODE, MbCanKnownVehiclePropertyId.LAS_MODE_SELECTION)
    addSetBinary(CarProfilePrefKeys.TJA_ICA, MbCanKnownVehiclePropertyId.TJA_ICA)
    addSetInt(CarProfilePrefKeys.ACC_TIME_GAP, MbCanKnownVehiclePropertyId.ACC_TIME_GAP_SET)
    addSetBinary(CarProfilePrefKeys.HMA, MbCanKnownVehiclePropertyId.HMA_SWITCH)
    addSetBinary(CarProfilePrefKeys.BSD, MbCanKnownVehiclePropertyId.BSD_SWITCH)
    addSetBinary(CarProfilePrefKeys.DOW, MbCanKnownVehiclePropertyId.DOW_SWITCH)
    boolOf(CarProfilePrefKeys.FCW)?.let { enabled ->
        if (shouldApply(CarProfilePrefKeys.FCW, enabled)) {
            canActions += VehicleCanApplyAction.ExecuteCommand(MbCanCommand.SetFcwEnabled(enabled))
        }
    }
    addSetInt(CarProfilePrefKeys.FCW_SENSITIVITY, MbCanKnownVehiclePropertyId.FCW_OPTION)
    addSetInt(CarProfilePrefKeys.LDW_SENSITIVITY, MbCanKnownVehiclePropertyId.LAS_SENSITIVITY_LEVEL)

    // --- 3. Locks & Body ---
    addSetBinary(CarProfilePrefKeys.AUTO_LOCK, MbCanKnownVehiclePropertyId.DOOR_AUTO_LOCK)
    addSetBinary(CarProfilePrefKeys.AUTO_UNLOCK, MbCanKnownVehiclePropertyId.DOOR_IGNOFF_UNLOCK)
    addSetInt(CarProfilePrefKeys.FOLLOW_ME_HOME, MbCanKnownVehiclePropertyId.HEADLIGHTS_HOMELIGHT_DELAY)
    addSetInt(CarProfilePrefKeys.DRIVER_UNLOCK, MbCanKnownVehiclePropertyId.DRIVER_UNLOCK_MODE)
    addSetInt(CarProfilePrefKeys.REMOTE_FEEDBACK, MbCanKnownVehiclePropertyId.DEFENCES_PROMPT)
    if (!isAndroid10) {
        addSetBinary(CarProfilePrefKeys.WINDOW_AUTOCLOSE, MbCanKnownVehiclePropertyId.WINDOW_AUTOCLOSE_SWITCH)
    }

    // --- 4. Lights ---
    addSetInt(CarProfilePrefKeys.LOW_BEAM_HEIGHT, MbCanKnownVehiclePropertyId.HIGHBEAM_ADJUST)
    addSetInt(CarProfilePrefKeys.TURN_FLASH_COUNT, MbCanKnownVehiclePropertyId.TURN_FLASH_COUNT)

    // --- 5. Ambient Light (mode first, then dependent attributes) ---
    val atmoMode = intOf(CarProfilePrefKeys.ATMO_MODE)
    if (atmoMode != null && shouldApply(CarProfilePrefKeys.ATMO_MODE, atmoMode)) {
        canActions += VehicleCanApplyAction.ExecuteCommand(
            MbCanCommand.SetProperty(MbCanKnownVehiclePropertyId.ATMO_LIGHT_BRIGHT, atmoMode),
        )
    }
    boolOf(CarProfilePrefKeys.ATMO_WELCOME_LAMP)?.let { enabled ->
        if (shouldApply(CarProfilePrefKeys.ATMO_WELCOME_LAMP, enabled)) {
            canActions += VehicleCanApplyAction.ExecuteCommand(
                MbCanCommand.SetProperty(
                    MbCanKnownVehiclePropertyId.WELCOME_LAMP,
                    encodeAmbientSwitchRaw(enabled, isAndroid10),
                ),
            )
        }
    }
    if (atmoMode != AmbientLightDomain.MODE_OFF) {
        intOf(CarProfilePrefKeys.ATMO_BRIGHTNESS)?.let { level ->
            if (shouldApply(CarProfilePrefKeys.ATMO_BRIGHTNESS, level)) {
                AmbientLightDomain.brightnessRawForLevel(level, isAndroid10)?.let { raw ->
                    canActions += VehicleCanApplyAction.ExecuteCommand(
                        MbCanCommand.SetProperty(MbCanKnownVehiclePropertyId.ATMO_LIGHT_BRIGHTNESS, raw),
                    )
                }
            }
        }
        addSetInt(CarProfilePrefKeys.ATMO_EFFECT, MbCanKnownVehiclePropertyId.STATIC_EFFECT)
        boolOf(CarProfilePrefKeys.ATMO_MUSIC)?.let { enabled ->
            if (shouldApply(CarProfilePrefKeys.ATMO_MUSIC, enabled)) {
                canActions += VehicleCanApplyAction.ExecuteCommand(
                    MbCanCommand.SetProperty(
                        MbCanKnownVehiclePropertyId.MUSICAL_RHYTHM,
                        encodeAmbientSwitchRaw(enabled, isAndroid10),
                    ),
                )
            }
        }
        if (!ambientDriveModeLinkEnabled) {
            addSetInt(CarProfilePrefKeys.ATMO_COLOR, MbCanKnownVehiclePropertyId.ATMO_LIGHT_COLOR)
        }
        intOf(CarProfilePrefKeys.ATMO_64COLOUR)
            ?.takeIf { it in AmbientLightDomain.COLOUR64_A9 }
            ?.let { canonical ->
                if (shouldApply(CarProfilePrefKeys.ATMO_64COLOUR, canonical)) {
                    val raw = if (isAndroid10) canonical + 1 else canonical
                    canActions += VehicleCanApplyAction.ExecuteCommand(
                        MbCanCommand.SetProperty(MbCanKnownVehiclePropertyId.SET_64COLOUR, raw),
                    )
                }
            }
    }

    // --- 6. Wipers, Mirrors & Comfort ---
    addSetInt(CarProfilePrefKeys.WIPER_SENSITIVITY, MbCanKnownVehiclePropertyId.WIPER_SENSITIVITY)
    addSetBinary(CarProfilePrefKeys.MIRROR_AUTOFOLD, MbCanKnownVehiclePropertyId.MIRROR_AUTOFOLD)
    if (!isAndroid10) {
        addSetBinary(CarProfilePrefKeys.MIRROR_REVERSE_TURN, MbCanKnownVehiclePropertyId.MIRROR_REVERSE_TURN)
    }
    addSetBinary(CarProfilePrefKeys.PARKING_RADAR, MbCanKnownVehiclePropertyId.PARKING_RADAR_SWITCH)
    if (!isAndroid10) {
        addSetBinary(CarProfilePrefKeys.WELCOME_SEAT, MbCanKnownVehiclePropertyId.WELCOME_SEAT)
        addSetBinary(CarProfilePrefKeys.WIRELESS_CHARGING, MbCanKnownVehiclePropertyId.CHG_WIRELESS_SWITCH)
    }

    // --- 7. Climate (persistent comfort preferences) ---
    addSetInt(CarProfilePrefKeys.HVAC_CUSTOM, MbCanKnownVehiclePropertyId.HVAC_CUSTOM)
    addSetBinary(CarProfilePrefKeys.HVAC_AQS, MbCanKnownVehiclePropertyId.HVAC_AQS)
    addSetBinary(CarProfilePrefKeys.FIRST_BLOWING, MbCanKnownVehiclePropertyId.POWER_FIRST_BREATH)
    addSetBinary(CarProfilePrefKeys.BT_REDUCE_FAN, MbCanKnownVehiclePropertyId.BT_REDUCED_WIND_SPEED)
    addSetBinary(CarProfilePrefKeys.AUTO_VENTILATION, MbCanKnownVehiclePropertyId.HVAC_VENTILATION_AUTO_SWITCH)
    if (!isAndroid10) {
        val fragranceSwitch = boolOf(CarProfilePrefKeys.FRAGRANCE_SWITCH)
        if (fragranceSwitch != null && shouldApply(CarProfilePrefKeys.FRAGRANCE_SWITCH, fragranceSwitch)) {
            encodeCanonicalBinaryProperty(MbCanKnownVehiclePropertyId.FRAGRANCE_SWITCH, fragranceSwitch)?.let { raw ->
                canActions += VehicleCanApplyAction.ExecuteCommand(
                    MbCanCommand.SetProperty(MbCanKnownVehiclePropertyId.FRAGRANCE_SWITCH, raw),
                )
            }
        }
        if (fragranceSwitch != false) {
            addSetInt(CarProfilePrefKeys.FRAGRANCE_SMELL, MbCanKnownVehiclePropertyId.FRAGRANCE_SMELL)
            addSetInt(CarProfilePrefKeys.FRAGRANCE_CONCENTRATION, MbCanKnownVehiclePropertyId.FRAGRANCE_CONCENTRATION)
        }
    }

    // --- 8. HUD & ICM ---
    addSetBinary(CarProfilePrefKeys.HUD_SWITCH, MbCanKnownVehiclePropertyId.HUD_SWITCH)
    addSetInt(CarProfilePrefKeys.HUD_HEIGHT, MbCanKnownVehiclePropertyId.HUD_HEIGHT)
    addSetInt(CarProfilePrefKeys.HUD_BRIGHTNESS, MbCanKnownVehiclePropertyId.HUD_BRIGHTNESS)
    addSetInt(CarProfilePrefKeys.HUD_DISPLAY_MODE, MbCanKnownVehiclePropertyId.HUD_DISPLAY_MODE)
    addSetBinary(CarProfilePrefKeys.HUD_AUTO_BRIGHTNESS, MbCanKnownVehiclePropertyId.HUD_AUTO_BRIGHTNESS)
    val icmMode = intOf(CarProfilePrefKeys.ICM_BRIGHTNESS_MODE)
    if (icmMode != null && shouldApply(CarProfilePrefKeys.ICM_BRIGHTNESS_MODE, icmMode)) {
        canActions += VehicleCanApplyAction.ExecuteCommand(
            MbCanCommand.SetProperty(MbCanKnownVehiclePropertyId.ICM_BRIGHTNESS_MODE, icmMode),
        )
    }
    if (icmMode != 0) {
        addSetInt(CarProfilePrefKeys.ICM_MANUAL_BRIGHTNESS, MbCanKnownVehiclePropertyId.ICM_BRIGHTNESS_MANUAL)
    }
    intOf(CarProfilePrefKeys.OVERSPEED_ALARM)
        ?.takeIf { it in CarSettingsHudDomain.OVERSPEED_RAW_RANGE }
        ?.let { raw ->
            if (shouldApply(CarProfilePrefKeys.OVERSPEED_ALARM, raw)) {
                canActions += VehicleCanApplyAction.ExecuteCommand(
                    MbCanCommand.SetProperty(MbCanKnownVehiclePropertyId.OVERSPEED_ALARM_SET, raw),
                )
            }
        }

    // --- 9. Audio CAN ---
    addSetAudioInt(CarProfilePrefKeys.AUDIO_VOLUME_SPEED, MbCanKnownAudioPropertyId.VOLUME_SPEED)
    if (!isAndroid10) {
        addSetAudioInt(CarProfilePrefKeys.AUDIO_KEY_TONE, MbCanKnownAudioPropertyId.VOLUME_KEY)
        addSetAudioInt(CarProfilePrefKeys.AUDIO_RADAR_ALARM, MbCanKnownAudioPropertyId.VOLUME_RADAR)
        val eqMode = intOf(CarProfilePrefKeys.AUDIO_EQ_MODE)
        if (eqMode != null && shouldApply(CarProfilePrefKeys.AUDIO_EQ_MODE, eqMode)) {
            canActions += VehicleCanApplyAction.ExecuteCommand(
                MbCanCommand.SetAudioProperty(MbCanKnownAudioPropertyId.EQ_MODE, eqMode),
            )
        }
        if (eqMode == null || eqMode == CarSettingsAudioDomain.EQ_MODE_CUSTOM) {
            addSetAudioInt(CarProfilePrefKeys.AUDIO_EQ_TREBLE, MbCanKnownAudioPropertyId.EQ_BAND_TREBLE)
            addSetAudioInt(CarProfilePrefKeys.AUDIO_EQ_MID, MbCanKnownAudioPropertyId.EQ_BAND_MIDDLE)
            addSetAudioInt(CarProfilePrefKeys.AUDIO_EQ_BASS, MbCanKnownAudioPropertyId.EQ_BAND_BASS)
        }
        addSetAudioInt(CarProfilePrefKeys.AUDIO_BALANCE, MbCanKnownAudioPropertyId.BALANCE)
        addSetAudioInt(CarProfilePrefKeys.AUDIO_FADER, MbCanKnownAudioPropertyId.FADER)
    }

    return VehicleProfileApplyPlan(
        platformActions = platformActions,
        canActions = canActions,
    )
}

/**
 * Records explicit user-initiated vehicle setting changes into `tbox_launcher_app_config`
 * (under `car_profile_*`, managed by [LauncherProfileContentGroup.VEHICLE_PARAMS]),
 * replays ONLY changed/mismatched vehicle settings on profile switch, and reconciles
 * live CAN mismatches on cold boot (e.g. ESC reset by vehicle ECU after ignition cycle).
 */
internal object LauncherVehicleProfileController {
    private const val TAG = "LauncherVehicleProfile"
    private const val APP_CONFIG_PREFS = "tbox_launcher_app_config"
    private const val PROFILE_SWITCH_CAN_WAIT_TIMEOUT_MS = 4_000L
    private const val PROFILE_SWITCH_TOTAL_TIMEOUT_MS = 15_000L
    private const val BOOT_CAN_WAIT_TIMEOUT_MS = 25_000L
    private const val BOOT_CAN_SETTLE_DELAY_MS = 1_500L
    private const val BOOT_CAN_RETRY_DELAY_MS = 2_500L
    private const val CAN_COMMAND_SPACING_MS = 35L

    private val bootScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val canApplyMutex = Mutex()
    private val applyGeneration = AtomicLong(0L)
    private val bootReconciliationScheduled = AtomicBoolean(false)

    private fun appPrefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(APP_CONFIG_PREFS, Context.MODE_PRIVATE)

    internal fun readSavedCarProfileValues(context: Context): Map<String, Any?> =
        appPrefs(context).all.filterKeys { it.startsWith(CAR_PROFILE_PREF_PREFIX) }

    private fun writeIntIfChanged(context: Context, key: String, value: Int) {
        val prefs = appPrefs(context)
        if (prefs.contains(key) && prefs.all[key] == value) return
        prefs.edit().putInt(key, value).apply()
        log("Recorded $key=$value")
    }

    private fun writeBooleanIfChanged(context: Context, key: String, value: Boolean) {
        val prefs = appPrefs(context)
        if (prefs.contains(key) && prefs.all[key] == value) return
        prefs.edit().putBoolean(key, value).apply()
        log("Recorded $key=$value")
    }

    fun recordCanCommand(
        context: Context,
        command: MbCanCommand,
        result: MbCanCommandResult,
        mode: HeadUnitCanMode,
    ) {
        if (!result.success || LauncherProfileSettingsStore.isSyncSuppressed()) return
        val entry = resolveRecordedEntryForCanCommand(
            command = command,
            appliedValue = result.appliedValue,
            isAndroid10 = mode == HeadUnitCanMode.Android10Vhal,
        ) ?: return
        when (val value = entry.second) {
            is Int -> writeIntIfChanged(context, entry.first, value)
            is Boolean -> writeBooleanIfChanged(context, entry.first, value)
        }
    }

    fun recordSlaRecognition(context: Context, enabled: Boolean, success: Boolean) {
        if (!success || LauncherProfileSettingsStore.isSyncSuppressed()) return
        writeBooleanIfChanged(context, CarProfilePrefKeys.SLA, enabled)
    }

    fun recordHeadrestMode(context: Context, mode: Int) {
        if (LauncherProfileSettingsStore.isSyncSuppressed()) return
        if (mode !in PlatformAudioDomain.headrestUiValues) return
        writeIntIfChanged(context, CarProfilePrefKeys.AUDIO_HEADREST, mode)
    }

    fun recordHuAutoBrightness(context: Context, enabled: Boolean) {
        if (LauncherProfileSettingsStore.isSyncSuppressed()) return
        writeBooleanIfChanged(context, CarProfilePrefKeys.HU_AUTO_BRIGHTNESS, enabled)
    }

    fun recordHuBrightness(context: Context, level: Int) {
        if (LauncherProfileSettingsStore.isSyncSuppressed()) return
        if (level !in HeadUnitBrightnessDomain.UI_MIN..HeadUnitBrightnessDomain.UI_MAX) return
        writeIntIfChanged(context, CarProfilePrefKeys.HU_BRIGHTNESS, level)
    }

    /**
     * Suspends until all changed/mismatched platform and CAN vehicle settings
     * for the newly applied profile have been sent (bounded by [PROFILE_SWITCH_TOTAL_TIMEOUT_MS]).
     */
    suspend fun applySavedVehicleSettings(
        context: Context,
        previousSavedValues: Map<String, Any?>? = null,
    ) {
        val appCtx = context.applicationContext
        val generation = applyGeneration.incrementAndGet()
        val savedValues = readSavedCarProfileValues(appCtx)
        if (savedValues.isEmpty()) return

        val isManualGearbox = LauncherAppConfigStore.gearboxType(appCtx) == GearboxType.MANUAL
        val ambientDriveLink = LauncherAppConfigStore.ambientDriveModeLinkEnabled(appCtx)

        withContext(Dispatchers.IO) {
            val completed = withTimeoutOrNull(PROFILE_SWITCH_TOTAL_TIMEOUT_MS) {
                canApplyMutex.withLock {
                    if (applyGeneration.get() != generation) return@withLock
                    applySavedVehicleSettingsInternal(
                        appCtx = appCtx,
                        savedValues = savedValues,
                        previousSavedValues = previousSavedValues,
                        isManualGearbox = isManualGearbox,
                        ambientDriveModeLinkEnabled = ambientDriveLink,
                    )
                }
                true
            }
            if (completed == null) {
                log("Timed out applying vehicle profile settings after ${PROFILE_SWITCH_TOTAL_TIMEOUT_MS}ms")
            }
        }
    }

    /**
     * Runs once after system startup: does NOT replay profile settings blindly,
     * instead waits for CAN data and sends ONLY settings whose live CAN values
     * disagree with the active profile (e.g. ESC reset to ON after reboot).
     */
    fun scheduleBootReconciliation(context: Context) {
        if (!bootReconciliationScheduled.compareAndSet(false, true)) return
        val appCtx = context.applicationContext
        val startGeneration = applyGeneration.get()
        bootScope.launch {
            runCatching {
                runBootReconciliationInternal(appCtx, startGeneration)
            }.onFailure { err ->
                Log.w(TAG, "Boot reconciliation failed", err)
                log("Boot reconciliation failed: ${err.message ?: err.javaClass.simpleName}")
            }
        }
    }

    private suspend fun runBootReconciliationInternal(
        appCtx: Context,
        startGeneration: Long,
    ) {
        LauncherProfileSettingsStore.ensureInitializedAndMigrated(appCtx)
        val startProfileIndex = LauncherProfilesStore.getActiveProfileIndex(appCtx)
        val startProfile = LauncherProfilesStore.loadProfiles(appCtx)
            .firstOrNull { it.index == startProfileIndex }
        if (!shouldReconcileCarSettingsOnBoot(startProfile)) {
            log("Boot reconciliation skipped: applyCarSettingsOnBoot=false for profile=$startProfileIndex")
            return
        }
        val initialSaved = readSavedCarProfileValues(appCtx)
        if (initialSaved.isEmpty()) {
            log("Boot reconciliation skipped: no saved car_profile_* settings for profile=$startProfileIndex")
            return
        }

        val canAvailable = awaitCanAvailability(BOOT_CAN_WAIT_TIMEOUT_MS)
        if (!canAvailable) {
            log("Boot reconciliation skipped: CAN unavailable (${UniversalCanRepository.availability.value})")
            return
        }

        delay(BOOT_CAN_SETTLE_DELAY_MS)
        if (shouldAbortBootReconciliation(appCtx, startGeneration, startProfileIndex)) return

        val savedValues = readSavedCarProfileValues(appCtx)
        if (savedValues.isEmpty()) return
        val isManualGearbox = LauncherAppConfigStore.gearboxType(appCtx) == GearboxType.MANUAL
        val ambientDriveLink = LauncherAppConfigStore.ambientDriveModeLinkEnabled(appCtx)

        val unresolvedKeys = reconcileBootPass(
            appCtx = appCtx,
            targetValues = savedValues,
            startGeneration = startGeneration,
            startProfileIndex = startProfileIndex,
            isManualGearbox = isManualGearbox,
            ambientDriveModeLinkEnabled = ambientDriveLink,
            passName = "pass1",
        )

        if (unresolvedKeys.isNotEmpty()) {
            delay(BOOT_CAN_RETRY_DELAY_MS)
            if (shouldAbortBootReconciliation(appCtx, startGeneration, startProfileIndex)) return
            val retryValues = readSavedCarProfileValues(appCtx).filterKeys { it in unresolvedKeys }
            if (retryValues.isNotEmpty()) {
                reconcileBootPass(
                    appCtx = appCtx,
                    targetValues = retryValues,
                    startGeneration = startGeneration,
                    startProfileIndex = startProfileIndex,
                    isManualGearbox = isManualGearbox,
                    ambientDriveModeLinkEnabled = ambientDriveLink,
                    passName = "pass2",
                )
            }
        }
    }

    private fun shouldAbortBootReconciliation(
        appCtx: Context,
        startGeneration: Long,
        startProfileIndex: Int,
    ): Boolean {
        if (applyGeneration.get() != startGeneration) {
            log("Boot reconciliation cancelled: profile apply already ran")
            return true
        }
        if (LauncherProfilesStore.getActiveProfileIndex(appCtx) != startProfileIndex) {
            log("Boot reconciliation cancelled: active profile changed")
            return true
        }
        if (!LauncherProfilesStore.isApplyCarSettingsOnBootEnabled(appCtx, startProfileIndex)) {
            log("Boot reconciliation cancelled: applyCarSettingsOnBoot disabled for profile=$startProfileIndex")
            return true
        }
        if (LauncherProfileSwitchCoordinator.isBusy) {
            log("Boot reconciliation cancelled: profile switch in progress")
            return true
        }
        return false
    }

    private suspend fun reconcileBootPass(
        appCtx: Context,
        targetValues: Map<String, Any?>,
        startGeneration: Long,
        startProfileIndex: Int,
        isManualGearbox: Boolean,
        ambientDriveModeLinkEnabled: Boolean,
        passName: String,
    ): Set<String> {
        val isAndroid10 = UniversalCanRepository.mode.value == HeadUnitCanMode.Android10Vhal
        val neededSignals = collectRequiredCanSignals(targetValues, isAndroid10)
        if (neededSignals.isNotEmpty()) {
            runCatching { UniversalCanRepository.refreshSignalsNow(neededSignals) }
        }
        if (shouldAbortBootReconciliation(appCtx, startGeneration, startProfileIndex)) return emptySet()

        val liveCanValues = readLiveCanValues(targetValues, isAndroid10)
        val livePlatformValues = readLivePlatformValues(appCtx, targetValues)
        val allLiveValues = liveCanValues + livePlatformValues

        val plan = buildVehicleProfileApplyPlan(
            savedValues = targetValues,
            isAndroid10 = isAndroid10,
            isManualGearbox = isManualGearbox,
            ambientDriveModeLinkEnabled = ambientDriveModeLinkEnabled,
            liveValues = allLiveValues,
            previousSavedValues = null,
            onlyWhenLiveKnownAndMismatched = true,
        )

        val unresolved = targetValues.keys.filter { key ->
            if (isAndroid10 && key in A9_ONLY_PREF_KEYS) return@filter false
            if (key in PLATFORM_PREF_KEYS) return@filter false
            liveCanValues[key] == null
        }.toSet()

        if (plan.platformActions.isEmpty() && plan.canActions.isEmpty()) {
            log(
                "Boot reconciliation ($passName): checked=${targetValues.size} " +
                    "matchedLive=${allLiveValues.size} mismatched=0 unresolved=${unresolved.size}",
            )
            return unresolved
        }

        canApplyMutex.withLock {
            if (shouldAbortBootReconciliation(appCtx, startGeneration, startProfileIndex)) return emptySet()
            val platformApplied = executePlatformActions(appCtx, plan.platformActions)
            val (canApplied, canFailed) = executeCanActions(plan.canActions) {
                shouldAbortBootReconciliation(appCtx, startGeneration, startProfileIndex)
            }
            log(
                "Boot reconciliation ($passName): checked=${targetValues.size} " +
                    "liveKnown=${allLiveValues.size} platformApplied=$platformApplied " +
                    "canApplied=$canApplied canFailed=$canFailed unresolved=${unresolved.size}",
            )
        }
        return unresolved
    }

    private suspend fun applySavedVehicleSettingsInternal(
        appCtx: Context,
        savedValues: Map<String, Any?>,
        previousSavedValues: Map<String, Any?>?,
        isManualGearbox: Boolean,
        ambientDriveModeLinkEnabled: Boolean,
    ) {
        val livePlatformValues = readLivePlatformValues(appCtx, savedValues)
        val initialPlan = buildVehicleProfileApplyPlan(
            savedValues = savedValues,
            isAndroid10 = UniversalCanRepository.mode.value == HeadUnitCanMode.Android10Vhal,
            isManualGearbox = isManualGearbox,
            ambientDriveModeLinkEnabled = ambientDriveModeLinkEnabled,
            liveValues = livePlatformValues,
            previousSavedValues = previousSavedValues,
            onlyWhenLiveKnownAndMismatched = false,
        )

        val platformApplied = executePlatformActions(appCtx, initialPlan.platformActions)

        val hasAnyCanKeys = savedValues.keys.any { it !in PLATFORM_PREF_KEYS }
        if (!hasAnyCanKeys) {
            log("Applied vehicle profile settings: platform=$platformApplied can=0")
            return
        }

        val canAvailable = awaitCanAvailability(PROFILE_SWITCH_CAN_WAIT_TIMEOUT_MS)
        if (!canAvailable) {
            log(
                "Skipped vehicle CAN settings: CAN unavailable (${UniversalCanRepository.availability.value}); " +
                    "platformApplied=$platformApplied",
            )
            return
        }

        val isAndroid10 = UniversalCanRepository.mode.value == HeadUnitCanMode.Android10Vhal
        val neededSignals = collectRequiredCanSignals(savedValues, isAndroid10)
        if (neededSignals.isNotEmpty()) {
            runCatching { UniversalCanRepository.refreshSignalsNow(neededSignals) }
        }
        val liveCanValues = readLiveCanValues(savedValues, isAndroid10)
        val plan = buildVehicleProfileApplyPlan(
            savedValues = savedValues,
            isAndroid10 = isAndroid10,
            isManualGearbox = isManualGearbox,
            ambientDriveModeLinkEnabled = ambientDriveModeLinkEnabled,
            liveValues = liveCanValues + livePlatformValues,
            previousSavedValues = previousSavedValues,
            onlyWhenLiveKnownAndMismatched = false,
        )
        val appliesDriveMode = plan.canActions.any { action ->
            val command = (action as? VehicleCanApplyAction.ExecuteCommand)?.command
            command is MbCanCommand.SetProperty &&
                (command.propertyId == MbCanKnownVehiclePropertyId.VEHICLE_DRIVEMODE ||
                    command.propertyId == MbCanKnownVehiclePropertyId.VEHICLE_DRIVEMODE_6DCT_WET)
        }
        if (appliesDriveMode) {
            LauncherGasPedalSportAutomation.onManualDriveModeSelection()
        }

        if (plan.canActions.isEmpty()) {
            log(
                "Applied vehicle profile settings: platform=$platformApplied " +
                    "canApplied=0 (all ${savedValues.size} saved settings already match)",
            )
            return
        }

        val (canApplied, canFailed) = executeCanActions(plan.canActions)
        log(
            "Applied vehicle profile settings: saved=${savedValues.size} " +
                "liveKnown=${liveCanValues.size} platform=$platformApplied " +
                "canSent=${plan.canActions.size} canApplied=$canApplied canFailed=$canFailed",
        )
    }

    private fun executePlatformActions(
        appCtx: Context,
        actions: List<VehiclePlatformApplyAction>,
    ): Int {
        var applied = 0
        for (action in actions) {
            val ok = runCatching {
                when (action) {
                    is VehiclePlatformApplyAction.SetHeadrestMode ->
                        PlatformAudioRepository.setHeadrestMode(action.mode, recordInProfile = false)
                    is VehiclePlatformApplyAction.SetHuAutoBrightness ->
                        HeadUnitBrightnessRepository.canWrite(appCtx) &&
                            HeadUnitBrightnessRepository.writeAutoBrightness(
                                appCtx,
                                action.enabled,
                                recordInProfile = false,
                            )
                    is VehiclePlatformApplyAction.SetHuBrightness ->
                        HeadUnitBrightnessRepository.canWrite(appCtx) &&
                            HeadUnitBrightnessRepository.writeBrightnessUiLevel(
                                appCtx,
                                action.level,
                                recordInProfile = false,
                            )
                }
            }.getOrDefault(defaultValue = false)
            if (ok) applied++
        }
        return applied
    }

    private suspend fun executeCanActions(
        actions: List<VehicleCanApplyAction>,
        shouldStop: () -> Boolean = { false },
    ): Pair<Int, Int> {
        var canApplied = 0
        var canFailed = 0
        actions.forEachIndexed { index, action ->
            if (shouldStop()) return canApplied to canFailed
            if (index > 0) delay(CAN_COMMAND_SPACING_MS)
            if (shouldStop()) return canApplied to canFailed
            val result = runCatching {
                when (action) {
                    is VehicleCanApplyAction.ExecuteCommand ->
                        UniversalCanRepository.execute(action.command, recordInProfile = false)
                    is VehicleCanApplyAction.SetSlaEnabled ->
                        UniversalCanRepository.setSlaRecognitionEnabled(action.enabled, recordInProfile = false)
                }
            }.getOrElse { err ->
                MbCanCommandResult(false, err.message ?: err.javaClass.simpleName)
            }
            if (result.success) {
                canApplied++
            } else {
                canFailed++
                log("Vehicle profile CAN action failed: $action -> ${result.message}")
            }
        }
        return canApplied to canFailed
    }

    private fun readLivePlatformValues(
        appCtx: Context,
        savedValues: Map<String, Any?>,
    ): Map<String, Any?> {
        val result = mutableMapOf<String, Any?>()
        if (CarProfilePrefKeys.AUDIO_HEADREST in savedValues) {
            runCatching { PlatformAudioRepository.readCurrentHeadrestMode() }
                .getOrNull()
                ?.let { result[CarProfilePrefKeys.AUDIO_HEADREST] = it }
        }
        if (CarProfilePrefKeys.HU_AUTO_BRIGHTNESS in savedValues) {
            runCatching { HeadUnitBrightnessRepository.readAutoBrightness(appCtx) }
                .getOrNull()
                ?.let { result[CarProfilePrefKeys.HU_AUTO_BRIGHTNESS] = it }
        }
        if (CarProfilePrefKeys.HU_BRIGHTNESS in savedValues) {
            runCatching { HeadUnitBrightnessRepository.readBrightnessUiLevel(appCtx) }
                .getOrNull()
                ?.let { result[CarProfilePrefKeys.HU_BRIGHTNESS] = it }
        }
        return result
    }

    private fun readLiveCanValues(
        savedValues: Map<String, Any?>,
        isAndroid10: Boolean,
    ): Map<String, Any?> {
        val live = mutableMapOf<String, Any?>()

        fun binaryToBool(state: MbCanBinaryState): Boolean? = when (state) {
            is MbCanBinaryState.On -> true
            is MbCanBinaryState.Off -> false
            else -> null
        }

        fun putIfNotNull(key: String, value: Any?) {
            if (value != null) live[key] = value
        }

        fun readA9DirectBinary(propertyId: Int): Boolean? {
            if (isAndroid10 || !MbCanEngineFacade.isInitialized()) return null
            val raw = runCatching { MbCanEngineFacade.canGetVehicleParam(propertyId) }.getOrNull() ?: return null
            val policy = (MbCanCommandRegistry.get(propertyId)?.policy as? MbCanCommandPolicy.ToggleBinary)
                ?: return null
            return when (raw) {
                policy.onValue -> true
                policy.offValue -> false
                else -> null
            }
        }

        for (key in savedValues.keys) {
            if (key in PLATFORM_PREF_KEYS) continue
            if (isAndroid10 && key in A9_ONLY_PREF_KEYS) continue

            val value: Any? = if (!isAndroid10) {
                when (key) {
                    CarProfilePrefKeys.DRIVE_MODE -> MbCanRepository.carSettingsDriveMode.value
                    CarProfilePrefKeys.DRIVE_MODE_6DCT_WET -> MbCanRepository.carSettingsDriveMode6dctWet.value
                    CarProfilePrefKeys.EPS_MODE -> MbCanRepository.carSettingsEpsMode.value
                    CarProfilePrefKeys.ESC_OFF -> binaryToBool(MbCanRepository.espOffState.value)
                    CarProfilePrefKeys.AVH -> binaryToBool(MbCanRepository.avhState.value)
                    CarProfilePrefKeys.SLA -> binaryToBool(MbCanRepository.slaOnOffState.value)
                    CarProfilePrefKeys.LAS_MODE -> MbCanRepository.lasModeRaw.value
                    CarProfilePrefKeys.TJA_ICA -> binaryToBool(MbCanRepository.tjaIcaState.value)
                    CarProfilePrefKeys.ACC_TIME_GAP -> MbCanRepository.accTimeGap.value
                        ?.let(CarSettingsAdasDomain::encodeAccTimeGapRequest)
                    CarProfilePrefKeys.HMA -> binaryToBool(MbCanRepository.hmaState.value)
                    CarProfilePrefKeys.BSD -> binaryToBool(MbCanRepository.bsdState.value)
                    CarProfilePrefKeys.DOW -> binaryToBool(MbCanRepository.dowState.value)
                    CarProfilePrefKeys.FCW -> binaryToBool(MbCanRepository.fcwState.value)
                    CarProfilePrefKeys.FCW_SENSITIVITY -> MbCanRepository.fcwSensitivity.value
                        ?.let(CarSettingsAdasDomain::encodeFcwSensitivityMbCan)
                    CarProfilePrefKeys.LDW_SENSITIVITY -> MbCanRepository.ldwSensitivity.value
                        ?.let(CarSettingsAdasDomain::encodeLdwSensitivityVhal)
                    CarProfilePrefKeys.AUTO_LOCK -> binaryToBool(MbCanRepository.autoLockState.value)
                    CarProfilePrefKeys.AUTO_UNLOCK -> binaryToBool(MbCanRepository.autoUnlockState.value)
                    CarProfilePrefKeys.FOLLOW_ME_HOME -> MbCanRepository.followMeHomeMode.value?.mbCanWriteValue
                    CarProfilePrefKeys.DRIVER_UNLOCK -> MbCanRepository.driverUnlockMode.value
                    CarProfilePrefKeys.REMOTE_FEEDBACK -> MbCanRepository.remoteLockFeedback.value
                    CarProfilePrefKeys.WINDOW_AUTOCLOSE ->
                        readA9DirectBinary(MbCanKnownVehiclePropertyId.WINDOW_AUTOCLOSE_SWITCH)
                    CarProfilePrefKeys.LOW_BEAM_HEIGHT -> MbCanRepository.lowBeamHeight.value
                    CarProfilePrefKeys.TURN_FLASH_COUNT -> MbCanRepository.turnFlashCount.value
                    CarProfilePrefKeys.ATMO_MODE -> MbCanRepository.atmoLightMode.value
                    CarProfilePrefKeys.ATMO_BRIGHTNESS -> MbCanRepository.atmoLightBrightness.value
                        ?.let { AmbientLightDomain.brightnessLevelFromRaw(it, android10 = false) }
                    CarProfilePrefKeys.ATMO_COLOR -> MbCanRepository.atmoLightColor.value
                    CarProfilePrefKeys.ATMO_EFFECT -> MbCanRepository.atmoLightStaticEffect.value
                    CarProfilePrefKeys.ATMO_64COLOUR -> MbCanRepository.atmoLight64Colour.value
                        ?.takeIf { it in AmbientLightDomain.COLOUR64_A9 }
                    CarProfilePrefKeys.ATMO_MUSIC -> MbCanRepository.atmoLightMusicRhythm.value
                        ?.let { decodeAmbientSwitchEnabled(it, isAndroid10 = false, fromToggle = false) }
                    CarProfilePrefKeys.ATMO_WELCOME_LAMP -> MbCanRepository.atmoLightWelcomeLamp.value
                        ?.let { decodeAmbientSwitchEnabled(it, isAndroid10 = false, fromToggle = false) }
                    CarProfilePrefKeys.WIPER_SENSITIVITY -> MbCanRepository.wiperSensitivity.value
                    CarProfilePrefKeys.MIRROR_AUTOFOLD -> binaryToBool(MbCanRepository.mirrorAutoFoldState.value)
                    CarProfilePrefKeys.MIRROR_REVERSE_TURN ->
                        readA9DirectBinary(MbCanKnownVehiclePropertyId.MIRROR_REVERSE_TURN)
                    CarProfilePrefKeys.PARKING_RADAR -> binaryToBool(MbCanRepository.parkingRadarState.value)
                    CarProfilePrefKeys.WELCOME_SEAT ->
                        readA9DirectBinary(MbCanKnownVehiclePropertyId.WELCOME_SEAT)
                    CarProfilePrefKeys.WIRELESS_CHARGING -> binaryToBool(MbCanRepository.wirelessChargingState.value)
                    CarProfilePrefKeys.HVAC_CUSTOM -> MbCanRepository.hvacCustomMode.value?.mbCanValue
                    CarProfilePrefKeys.HVAC_AQS -> binaryToBool(MbCanRepository.hvacPm25State.value)
                    CarProfilePrefKeys.FRAGRANCE_SWITCH -> binaryToBool(MbCanRepository.fragranceSwitchState.value)
                    CarProfilePrefKeys.FRAGRANCE_SMELL -> MbCanRepository.fragranceSmell.value
                    CarProfilePrefKeys.FRAGRANCE_CONCENTRATION -> MbCanRepository.fragranceConcentration.value
                    CarProfilePrefKeys.FIRST_BLOWING -> binaryToBool(MbCanRepository.firstBlowingState.value)
                    CarProfilePrefKeys.BT_REDUCE_FAN -> binaryToBool(MbCanRepository.btReduceFanState.value)
                    CarProfilePrefKeys.AUTO_VENTILATION -> binaryToBool(MbCanRepository.autoVentilationState.value)
                    CarProfilePrefKeys.HUD_SWITCH -> binaryToBool(MbCanRepository.hudSwitchState.value)
                    CarProfilePrefKeys.HUD_HEIGHT -> MbCanRepository.hudHeight.value
                    CarProfilePrefKeys.HUD_BRIGHTNESS -> MbCanRepository.hudBrightness.value
                    CarProfilePrefKeys.HUD_DISPLAY_MODE -> MbCanRepository.hudDisplayMode.value
                    CarProfilePrefKeys.HUD_AUTO_BRIGHTNESS -> binaryToBool(MbCanRepository.hudAutoBrightnessState.value)
                    CarProfilePrefKeys.ICM_BRIGHTNESS_MODE -> MbCanRepository.icmBrightnessMode.value
                    CarProfilePrefKeys.ICM_MANUAL_BRIGHTNESS -> MbCanRepository.icmManualBrightness.value
                    CarProfilePrefKeys.OVERSPEED_ALARM -> MbCanRepository.overspeedAlarmKmh.value
                        ?.let(CarSettingsHudDomain::encodeOverspeedKmh)
                    CarProfilePrefKeys.AUDIO_VOLUME_SPEED -> MbCanRepository.audioVolumeSpeedModeState.value
                    CarProfilePrefKeys.AUDIO_KEY_TONE -> MbCanRepository.audioKeyToneVolume.value
                    CarProfilePrefKeys.AUDIO_RADAR_ALARM -> MbCanRepository.audioRadarAlarmVolume.value
                    CarProfilePrefKeys.AUDIO_EQ_MODE -> MbCanRepository.audioEqMode.value
                    CarProfilePrefKeys.AUDIO_EQ_TREBLE -> MbCanRepository.audioEqTreble.value
                    CarProfilePrefKeys.AUDIO_EQ_MID -> MbCanRepository.audioEqMiddle.value
                    CarProfilePrefKeys.AUDIO_EQ_BASS -> MbCanRepository.audioEqBass.value
                    CarProfilePrefKeys.AUDIO_BALANCE -> MbCanRepository.audioBalance.value
                    CarProfilePrefKeys.AUDIO_FADER -> MbCanRepository.audioFader.value
                    else -> null
                }
            } else {
                when (key) {
                    CarProfilePrefKeys.DRIVE_MODE -> Android10VhalRepository.carSettingsDriveMode.value
                    CarProfilePrefKeys.DRIVE_MODE_6DCT_WET -> Android10VhalRepository.carSettingsDriveMode6dctWet.value
                    CarProfilePrefKeys.EPS_MODE -> Android10VhalRepository.carSettingsEpsMode.value
                    CarProfilePrefKeys.ESC_OFF -> binaryToBool(Android10VhalRepository.espOffState.value)
                    CarProfilePrefKeys.AVH -> binaryToBool(Android10VhalRepository.avhState.value)
                    CarProfilePrefKeys.SLA -> binaryToBool(Android10VhalRepository.slaOnOffState.value)
                    CarProfilePrefKeys.LAS_MODE -> Android10VhalRepository.lasModeRaw.value
                    CarProfilePrefKeys.TJA_ICA -> binaryToBool(Android10VhalRepository.tjaIcaState.value)
                    CarProfilePrefKeys.ACC_TIME_GAP -> Android10VhalRepository.accTimeGap.value
                        ?.let(CarSettingsAdasDomain::encodeAccTimeGapRequest)
                    CarProfilePrefKeys.HMA -> binaryToBool(Android10VhalRepository.hmaState.value)
                    CarProfilePrefKeys.BSD -> binaryToBool(Android10VhalRepository.bsdState.value)
                    CarProfilePrefKeys.DOW -> binaryToBool(Android10VhalRepository.dowState.value)
                    CarProfilePrefKeys.FCW -> binaryToBool(Android10VhalRepository.fcwState.value)
                    CarProfilePrefKeys.FCW_SENSITIVITY -> Android10VhalRepository.fcwSensitivity.value
                        ?.let(CarSettingsAdasDomain::encodeFcwSensitivityVhal)
                    CarProfilePrefKeys.LDW_SENSITIVITY -> Android10VhalRepository.ldwSensitivity.value
                        ?.let(CarSettingsAdasDomain::encodeLdwSensitivityVhal)
                    CarProfilePrefKeys.AUTO_LOCK -> binaryToBool(Android10VhalRepository.autoLockState.value)
                    CarProfilePrefKeys.AUTO_UNLOCK -> binaryToBool(Android10VhalRepository.autoUnlockState.value)
                    CarProfilePrefKeys.FOLLOW_ME_HOME -> Android10VhalRepository.followMeHomeMode.value?.mbCanWriteValue
                    CarProfilePrefKeys.DRIVER_UNLOCK -> Android10VhalRepository.driverUnlockMode.value
                    CarProfilePrefKeys.REMOTE_FEEDBACK -> Android10VhalRepository.remoteLockFeedback.value
                    CarProfilePrefKeys.LOW_BEAM_HEIGHT -> Android10VhalRepository.lowBeamHeight.value
                    CarProfilePrefKeys.TURN_FLASH_COUNT -> Android10VhalRepository.turnFlashCount.value
                    CarProfilePrefKeys.ATMO_MODE -> Android10VhalRepository.atmoLightMode.value
                    CarProfilePrefKeys.ATMO_BRIGHTNESS -> Android10VhalRepository.atmoLightBrightness.value
                        ?.let { AmbientLightDomain.brightnessLevelFromRaw(it, android10 = true) }
                    CarProfilePrefKeys.ATMO_COLOR -> Android10VhalRepository.atmoLightColor.value
                    CarProfilePrefKeys.ATMO_EFFECT -> Android10VhalRepository.atmoLightStaticEffect.value
                    CarProfilePrefKeys.ATMO_64COLOUR -> Android10VhalRepository.atmoLight64Colour.value
                        ?.let { (it - 1).takeIf { c -> c in AmbientLightDomain.COLOUR64_A9 } }
                    CarProfilePrefKeys.ATMO_MUSIC -> Android10VhalRepository.atmoLightMusicRhythm.value
                        ?.let { decodeAmbientSwitchEnabled(it, isAndroid10 = true, fromToggle = false) }
                    CarProfilePrefKeys.ATMO_WELCOME_LAMP -> Android10VhalRepository.atmoLightWelcomeLamp.value
                        ?.let { decodeAmbientSwitchEnabled(it, isAndroid10 = true, fromToggle = false) }
                    CarProfilePrefKeys.WIPER_SENSITIVITY -> Android10VhalRepository.wiperSensitivity.value
                    CarProfilePrefKeys.MIRROR_AUTOFOLD -> binaryToBool(Android10VhalRepository.mirrorAutoFoldState.value)
                    CarProfilePrefKeys.PARKING_RADAR -> binaryToBool(Android10VhalRepository.parkingRadarState.value)
                    CarProfilePrefKeys.HVAC_CUSTOM -> Android10VhalRepository.hvacCustomMode.value?.mbCanValue
                    CarProfilePrefKeys.HVAC_AQS -> binaryToBool(Android10VhalRepository.hvacPm25State.value)
                    CarProfilePrefKeys.FIRST_BLOWING -> binaryToBool(Android10VhalRepository.firstBlowingState.value)
                    CarProfilePrefKeys.BT_REDUCE_FAN -> binaryToBool(Android10VhalRepository.btReduceFanState.value)
                    CarProfilePrefKeys.AUTO_VENTILATION -> binaryToBool(Android10VhalRepository.autoVentilationState.value)
                    CarProfilePrefKeys.HUD_SWITCH -> binaryToBool(Android10VhalRepository.hudSwitchState.value)
                    CarProfilePrefKeys.HUD_HEIGHT -> Android10VhalRepository.hudHeight.value
                    CarProfilePrefKeys.HUD_BRIGHTNESS -> Android10VhalRepository.hudBrightness.value
                    CarProfilePrefKeys.HUD_DISPLAY_MODE -> Android10VhalRepository.hudDisplayMode.value
                    CarProfilePrefKeys.HUD_AUTO_BRIGHTNESS -> binaryToBool(Android10VhalRepository.hudAutoBrightnessState.value)
                    CarProfilePrefKeys.ICM_BRIGHTNESS_MODE -> Android10VhalRepository.icmBrightnessMode.value
                    CarProfilePrefKeys.ICM_MANUAL_BRIGHTNESS -> Android10VhalRepository.icmManualBrightness.value
                    CarProfilePrefKeys.OVERSPEED_ALARM -> Android10VhalRepository.overspeedAlarmKmh.value
                        ?.let(CarSettingsHudDomain::encodeOverspeedKmh)
                    CarProfilePrefKeys.AUDIO_VOLUME_SPEED -> Android10VhalRepository.audioVolumeSpeedModeState.value
                    else -> null
                }
            }
            putIfNotNull(key, value)
        }
        return live
    }

    private suspend fun awaitCanAvailability(timeoutMs: Long): Boolean {
        val current = UniversalCanRepository.availability.value
        if (current is MbCanAvailability.Available) return true
        val resolved = withTimeoutOrNull(timeoutMs) {
            UniversalCanRepository.availability.first { it is MbCanAvailability.Available }
        }
        return resolved is MbCanAvailability.Available
    }

    private fun log(message: String) {
        Log.i(TAG, message)
        DclLogRecorder.log("PROFILES", message)
    }
}
