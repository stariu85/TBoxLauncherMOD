package vad.dashing.tbox.ui.launcher

import android.util.Log
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Warning
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mengbo.mbCan.defines.MBAudioSource
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import vad.dashing.tbox.CanDataViewModel
import vad.dashing.tbox.DclLogRecorder
import vad.dashing.tbox.LauncherSafeMode
import vad.dashing.tbox.R
import vad.dashing.tbox.TboxViewModel
import vad.dashing.tbox.mbcan.MbCanBinaryState
import vad.dashing.tbox.mbcan.MbCanEngineFacade
import vad.dashing.tbox.mbcan.MbCanKnownAudioPropertyId
import vad.dashing.tbox.mbcan.MbCanKnownRadioCmdType
import vad.dashing.tbox.mbcan.MbCanKnownVehiclePropertyId
import vad.dashing.tbox.mbcan.UniversalCanRepository
import vad.dashing.tbox.ui.sendCycleDriverUnlockMode
import vad.dashing.tbox.ui.sendCycleStaticEffect
import vad.dashing.tbox.ui.sendToggleMbCanProperty
import vad.dashing.tbox.ui.sendToggleWiperMaintenance
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.milliseconds

// --- Experimental setting IDs ---
internal const val NEW_SETTING_SERVICE_EXP_CALL_AUDIO_ROUTE = "service_exp_call_audio_route"
internal const val NEW_SETTING_SERVICE_EXP_ROAD_ANIMATION_FPS = "service_exp_road_animation_fps"
internal const val NEW_SETTING_SERVICE_EXP_APP_MANAGEMENT_ROOT_SVC = "service_exp_app_management_root_svc"
internal const val NEW_SETTING_SERVICE_EXP_LIVE_WALLPAPER_SV = "service_exp_live_wallpaper_sv"
internal const val NEW_SETTING_SERVICE_EXP_VD_MODE = "service_exp_vd_mode"
internal const val NEW_SETTING_SERVICE_EXP_VD_ONE_APP_PER_DISPLAY = "service_exp_vd_one_app_per_display"
internal const val NEW_SETTING_SERVICE_EXP_VD_SURFACE_VIEW = "service_exp_vd_surface_view"
internal const val NEW_SETTING_SERVICE_EXP_VD_UNFOCUS_IME = "service_exp_vd_unfocus_ime"
internal const val NEW_SETTING_SERVICE_EXP_VD_DPI = "service_exp_vd_dpi"
internal const val NEW_SETTING_SERVICE_EXP_YANDEX_NAV_OPT = "service_exp_yandex_nav_opt"
internal const val NEW_SETTING_SERVICE_EXP_PLAYER_LAUNCH_MODE = "service_exp_player_launch_mode"
internal const val NEW_SETTING_SERVICE_EXP_SEAT_MIRROR_MODE = "service_exp_seat_mirror_mode"
internal const val NEW_SETTING_SERVICE_EXP_HOME_MOVE_BACK = "service_exp_home_move_back"
internal const val NEW_SETTING_SERVICE_EXP_HOME_WINDOWING_MODE = "service_exp_home_windowing_mode"
internal const val NEW_SETTING_SERVICE_EXP_PIN_3D_RENDER_CPU45 = "service_exp_pin_3d_render_cpu45"
internal const val NEW_SETTING_SERVICE_EXP_PIN_CAN_BUS_CPU45 = "service_exp_pin_can_bus_cpu45"
internal const val NEW_SETTING_SERVICE_EXP_PIN_RENDER_THREAD_ALWAYS = "service_exp_pin_render_thread_always"
internal const val NEW_SETTING_SERVICE_EXP_PIN_RENDER_THREAD_SMART = "service_exp_pin_render_thread_smart"
internal const val NEW_SETTING_SERVICE_EXP_PIN_SERVICE_BG_CPU05 = "service_exp_pin_service_bg_cpu05"
internal const val NEW_SETTING_SERVICE_EXP_PIN_LIGHT_POLLERS_CPU05 = "service_exp_pin_light_pollers_cpu05"
internal const val NEW_SETTING_SERVICE_EXP_RENDER_NODE_COMPAT = "service_exp_render_node_compat"
internal const val NEW_SETTING_SERVICE_EXP_SAFE_MODE = "service_exp_safe_mode"
internal const val NEW_SETTING_SERVICE_EXP_NEVER_HIDE_LEFT_CAR = "service_exp_never_hide_left_car"
internal const val NEW_SETTING_SERVICE_EXP_ADAS_CAR_GAP = "service_exp_adas_car_gap"
internal const val NEW_SETTING_SERVICE_EXP_WELCOME_LAMP = "service_exp_welcome_lamp"
internal const val NEW_SETTING_SERVICE_EXP_BREATHING_UNLOCK = "service_exp_breathing_unlock"
internal const val NEW_SETTING_SERVICE_EXP_BREATHING_LOCK = "service_exp_breathing_lock"
internal const val NEW_SETTING_SERVICE_EXP_UNLOCK_ANIMATION = "service_exp_unlock_animation"
internal const val NEW_SETTING_SERVICE_EXP_LOCK_ANIMATION = "service_exp_lock_animation"
internal const val NEW_SETTING_SERVICE_EXP_MUSICAL_RHYTHM = "service_exp_musical_rhythm"
internal const val NEW_SETTING_SERVICE_EXP_ATMO_LIGHT_DRIVE_MODE = "service_exp_atmo_light_drive_mode"
internal const val NEW_SETTING_SERVICE_EXP_STATIC_EFFECT = "service_exp_static_effect"
internal const val NEW_SETTING_SERVICE_EXP_WINDOW_AUTOCLOSE = "service_exp_window_autoclose"
internal const val NEW_SETTING_SERVICE_EXP_DOME_DOOR = "service_exp_dome_door"
internal const val NEW_SETTING_SERVICE_EXP_DRIVER_UNLOCK = "service_exp_driver_unlock"
internal const val NEW_SETTING_SERVICE_EXP_DOORKNOB = "service_exp_doorknob"
internal const val NEW_SETTING_SERVICE_EXP_WELCOME_SEAT = "service_exp_welcome_seat"
internal const val NEW_SETTING_SERVICE_EXP_WIRELESS = "service_exp_wireless"
internal const val NEW_SETTING_SERVICE_EXP_ISS = "service_exp_iss"
internal const val NEW_SETTING_SERVICE_EXP_FRAGRANCE = "service_exp_fragrance"
internal const val NEW_SETTING_SERVICE_EXP_VEH_WASH = "service_exp_veh_wash"
internal const val NEW_SETTING_SERVICE_EXP_WIPER_MAINT = "service_exp_wiper_maint"

// --- Simulation setting IDs ---
internal const val NEW_SETTING_SERVICE_SIM_ALL_INDICATORS = "service_sim_all_indicators"
internal const val NEW_SETTING_SERVICE_SIM_DOOR_FL = "service_sim_door_fl"
internal const val NEW_SETTING_SERVICE_SIM_DOOR_FR = "service_sim_door_fr"
internal const val NEW_SETTING_SERVICE_SIM_DOOR_RL = "service_sim_door_rl"
internal const val NEW_SETTING_SERVICE_SIM_DOOR_RR = "service_sim_door_rr"
internal const val NEW_SETTING_SERVICE_SIM_TAILGATE = "service_sim_tailgate"
internal const val NEW_SETTING_SERVICE_SIM_SEATBELT_DRIVER = "service_sim_seatbelt_driver"
internal const val NEW_SETTING_SERVICE_SIM_SEATBELT_PASSENGER = "service_sim_seatbelt_passenger"
internal const val NEW_SETTING_SERVICE_SIM_KEY_BATTERY = "service_sim_key_battery"
internal const val NEW_SETTING_SERVICE_SIM_SPEED = "service_sim_speed"
internal const val NEW_SETTING_SERVICE_SIM_STEER = "service_sim_steer"
internal const val NEW_SETTING_SERVICE_SIM_BATTERY = "service_sim_battery"
internal const val NEW_SETTING_SERVICE_SIM_GEAR = "service_sim_gear"
internal const val NEW_SETTING_SERVICE_SIM_ACC = "service_sim_acc"
internal const val NEW_SETTING_SERVICE_SIM_ACC_FAULT = "service_sim_acc_fault"
internal const val NEW_SETTING_SERVICE_SIM_LDW_TRACKING = "service_sim_ldw_tracking"
internal const val NEW_SETTING_SERVICE_SIM_LANES = "service_sim_lanes"
internal const val NEW_SETTING_SERVICE_SIM_LDW_WARNING = "service_sim_ldw_warning"
internal const val NEW_SETTING_SERVICE_SIM_BSD_LEFT = "service_sim_bsd_left"
internal const val NEW_SETTING_SERVICE_SIM_BSD_RIGHT = "service_sim_bsd_right"
internal const val NEW_SETTING_SERVICE_SIM_FRONT_OBJECT = "service_sim_front_object"
internal const val NEW_SETTING_SERVICE_SIM_FRONT_OBJECT_TYPE = "service_sim_front_object_type"
internal const val NEW_SETTING_SERVICE_SIM_PDC_FRONT = "service_sim_pdc_front"
internal const val NEW_SETTING_SERVICE_SIM_PDC_REAR = "service_sim_pdc_rear"
internal const val NEW_SETTING_SERVICE_SIM_LOW_BEAM = "service_sim_low_beam"
internal const val NEW_SETTING_SERVICE_SIM_HIGH_BEAM = "service_sim_high_beam"
internal const val NEW_SETTING_SERVICE_SIM_TURN_LEFT = "service_sim_turn_left"
internal const val NEW_SETTING_SERVICE_SIM_TURN_RIGHT = "service_sim_turn_right"
internal const val NEW_SETTING_SERVICE_SIM_WIPER = "service_sim_wiper"
internal const val NEW_SETTING_SERVICE_SIM_RAIN = "service_sim_rain"
internal const val NEW_SETTING_SERVICE_SIM_TIRE_FL = "service_sim_tire_fl"
internal const val NEW_SETTING_SERVICE_SIM_TIRE_FR = "service_sim_tire_fr"
internal const val NEW_SETTING_SERVICE_SIM_TIRE_RL = "service_sim_tire_rl"
internal const val NEW_SETTING_SERVICE_SIM_TIRE_RR = "service_sim_tire_rr"
internal const val NEW_SETTING_SERVICE_SIM_RESET = "service_sim_reset"

private val EXPERIMENTAL_NEW_SETTING_IDS = setOf(
    NEW_SETTING_SERVICE_EXP_CALL_AUDIO_ROUTE,
    NEW_SETTING_SERVICE_EXP_ROAD_ANIMATION_FPS,
    NEW_SETTING_SERVICE_EXP_APP_MANAGEMENT_ROOT_SVC,
    NEW_SETTING_SERVICE_EXP_LIVE_WALLPAPER_SV,
    NEW_SETTING_SERVICE_EXP_VD_MODE,
    NEW_SETTING_SERVICE_EXP_VD_ONE_APP_PER_DISPLAY,
    NEW_SETTING_SERVICE_EXP_VD_SURFACE_VIEW,
    NEW_SETTING_SERVICE_EXP_VD_UNFOCUS_IME,
    NEW_SETTING_SERVICE_EXP_VD_DPI,
    NEW_SETTING_SERVICE_EXP_YANDEX_NAV_OPT,
    NEW_SETTING_SERVICE_EXP_PLAYER_LAUNCH_MODE,
    NEW_SETTING_SERVICE_EXP_SEAT_MIRROR_MODE,
    NEW_SETTING_SERVICE_EXP_HOME_MOVE_BACK,
    NEW_SETTING_SERVICE_EXP_HOME_WINDOWING_MODE,
    NEW_SETTING_SERVICE_EXP_PIN_3D_RENDER_CPU45,
    NEW_SETTING_SERVICE_EXP_PIN_CAN_BUS_CPU45,
    NEW_SETTING_SERVICE_EXP_PIN_RENDER_THREAD_ALWAYS,
    NEW_SETTING_SERVICE_EXP_PIN_RENDER_THREAD_SMART,
    NEW_SETTING_SERVICE_EXP_PIN_SERVICE_BG_CPU05,
    NEW_SETTING_SERVICE_EXP_PIN_LIGHT_POLLERS_CPU05,
    NEW_SETTING_SERVICE_EXP_RENDER_NODE_COMPAT,
    NEW_SETTING_SERVICE_EXP_SAFE_MODE,
    NEW_SETTING_SERVICE_EXP_NEVER_HIDE_LEFT_CAR,
    NEW_SETTING_SERVICE_EXP_ADAS_CAR_GAP,
    NEW_SETTING_SERVICE_EXP_WELCOME_LAMP,
    NEW_SETTING_SERVICE_EXP_BREATHING_UNLOCK,
    NEW_SETTING_SERVICE_EXP_BREATHING_LOCK,
    NEW_SETTING_SERVICE_EXP_UNLOCK_ANIMATION,
    NEW_SETTING_SERVICE_EXP_LOCK_ANIMATION,
    NEW_SETTING_SERVICE_EXP_MUSICAL_RHYTHM,
    NEW_SETTING_SERVICE_EXP_ATMO_LIGHT_DRIVE_MODE,
    NEW_SETTING_SERVICE_EXP_STATIC_EFFECT,
    NEW_SETTING_SERVICE_EXP_WINDOW_AUTOCLOSE,
    NEW_SETTING_SERVICE_EXP_DOME_DOOR,
    NEW_SETTING_SERVICE_EXP_DRIVER_UNLOCK,
    NEW_SETTING_SERVICE_EXP_DOORKNOB,
    NEW_SETTING_SERVICE_EXP_WELCOME_SEAT,
    NEW_SETTING_SERVICE_EXP_WIRELESS,
    NEW_SETTING_SERVICE_EXP_ISS,
    NEW_SETTING_SERVICE_EXP_FRAGRANCE,
    NEW_SETTING_SERVICE_EXP_VEH_WASH,
    NEW_SETTING_SERVICE_EXP_WIPER_MAINT,
)

private val SIMULATION_NEW_SETTING_IDS = setOf(
    NEW_SETTING_SERVICE_SIM_ALL_INDICATORS,
    NEW_SETTING_SERVICE_SIM_DOOR_FL,
    NEW_SETTING_SERVICE_SIM_DOOR_FR,
    NEW_SETTING_SERVICE_SIM_DOOR_RL,
    NEW_SETTING_SERVICE_SIM_DOOR_RR,
    NEW_SETTING_SERVICE_SIM_TAILGATE,
    NEW_SETTING_SERVICE_SIM_SEATBELT_DRIVER,
    NEW_SETTING_SERVICE_SIM_SEATBELT_PASSENGER,
    NEW_SETTING_SERVICE_SIM_KEY_BATTERY,
    NEW_SETTING_SERVICE_SIM_SPEED,
    NEW_SETTING_SERVICE_SIM_STEER,
    NEW_SETTING_SERVICE_SIM_BATTERY,
    NEW_SETTING_SERVICE_SIM_GEAR,
    NEW_SETTING_SERVICE_SIM_ACC,
    NEW_SETTING_SERVICE_SIM_ACC_FAULT,
    NEW_SETTING_SERVICE_SIM_LDW_TRACKING,
    NEW_SETTING_SERVICE_SIM_LANES,
    NEW_SETTING_SERVICE_SIM_LDW_WARNING,
    NEW_SETTING_SERVICE_SIM_BSD_LEFT,
    NEW_SETTING_SERVICE_SIM_BSD_RIGHT,
    NEW_SETTING_SERVICE_SIM_FRONT_OBJECT,
    NEW_SETTING_SERVICE_SIM_FRONT_OBJECT_TYPE,
    NEW_SETTING_SERVICE_SIM_PDC_FRONT,
    NEW_SETTING_SERVICE_SIM_PDC_REAR,
    NEW_SETTING_SERVICE_SIM_LOW_BEAM,
    NEW_SETTING_SERVICE_SIM_HIGH_BEAM,
    NEW_SETTING_SERVICE_SIM_TURN_LEFT,
    NEW_SETTING_SERVICE_SIM_TURN_RIGHT,
    NEW_SETTING_SERVICE_SIM_WIPER,
    NEW_SETTING_SERVICE_SIM_RAIN,
    NEW_SETTING_SERVICE_SIM_TIRE_FL,
    NEW_SETTING_SERVICE_SIM_TIRE_FR,
    NEW_SETTING_SERVICE_SIM_TIRE_RL,
    NEW_SETTING_SERVICE_SIM_TIRE_RR,
    NEW_SETTING_SERVICE_SIM_RESET,
)

internal fun isServiceNewSettingId(settingId: String): Boolean =
    (settingId in EXPERIMENTAL_NEW_SETTING_IDS) || (settingId in SIMULATION_NEW_SETTING_IDS)

/**
 * First tab of the hidden Service category ("Служебное -> Экспериментальное").
 */
@Composable
internal fun NewSettingsExperimentalSection(
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val vdRevision by LauncherAppConfigStore.experimentalVirtualDisplayModeRevisionFlow
        .collectAsStateWithLifecycle()
    val virtualDisplayEnabled = remember(context, vdRevision) {
        LauncherAppConfigStore.experimentalVirtualDisplayMode(context)
    }
    val fallbackActive by LauncherVirtualDisplayManager.freeformFallbackActiveFlow
        .collectAsStateWithLifecycle()

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(NewSettingsDesign.ContentSectionSpacing),
    ) {
        NewSettingsInfoBanner(
            title = stringResource(R.string.launcher_vs_section_experimental),
            message = stringResource(R.string.launcher_vs_exp_note),
            icon = Icons.Filled.Build,
        )

        NewSettingsSectionCard {
            RenderServiceNewSetting(NEW_SETTING_SERVICE_EXP_CALL_AUDIO_ROUTE, showLocationContext = false)
        }

        NewSettingsSectionCard {
            RenderServiceNewSetting(NEW_SETTING_SERVICE_EXP_ROAD_ANIMATION_FPS, showLocationContext = false)
        }

        NewSettingsSectionCard {
            RenderServiceNewSetting(NEW_SETTING_SERVICE_EXP_APP_MANAGEMENT_ROOT_SVC, showLocationContext = false)
        }

        // 1. Display & Windows
        NewSettingsSectionCard(
            title = stringResource(R.string.new_settings_service_exp_display_group),
        ) {
            RenderServiceNewSetting(NEW_SETTING_SERVICE_EXP_LIVE_WALLPAPER_SV, showLocationContext = false)
            RenderServiceNewSetting(NEW_SETTING_SERVICE_EXP_YANDEX_NAV_OPT, showLocationContext = false)
            RenderServiceNewSetting(NEW_SETTING_SERVICE_EXP_NEVER_HIDE_LEFT_CAR, showLocationContext = false)
            RenderServiceNewSetting(NEW_SETTING_SERVICE_EXP_HOME_MOVE_BACK, showLocationContext = false)
            RenderServiceNewSetting(NEW_SETTING_SERVICE_EXP_HOME_WINDOWING_MODE, showLocationContext = false)
        }

        // 2. Virtual Displays
        NewSettingsSectionCard(
            title = stringResource(R.string.new_settings_service_exp_vd_group),
        ) {
            RenderServiceNewSetting(NEW_SETTING_SERVICE_EXP_VD_MODE, showLocationContext = false)
            if (virtualDisplayEnabled && fallbackActive) {
                NewSettingsHelperText(
                    text = stringResource(R.string.launcher_vd_root_unavailable_warning),
                    color = NewSettingsDesign.WarningColor,
                )
            }
            RenderServiceNewSetting(NEW_SETTING_SERVICE_EXP_VD_ONE_APP_PER_DISPLAY, showLocationContext = false)
            RenderServiceNewSetting(NEW_SETTING_SERVICE_EXP_VD_SURFACE_VIEW, showLocationContext = false)
            RenderServiceNewSetting(NEW_SETTING_SERVICE_EXP_VD_UNFOCUS_IME, showLocationContext = false)
            RenderServiceNewSetting(NEW_SETTING_SERVICE_EXP_VD_DPI, showLocationContext = false)
        }

        // 3. App Launching
        NewSettingsSectionCard(
            title = stringResource(R.string.new_settings_service_exp_launch_group),
        ) {
            RenderServiceNewSetting(NEW_SETTING_SERVICE_EXP_PLAYER_LAUNCH_MODE, showLocationContext = false)
            RenderServiceNewSetting(NEW_SETTING_SERVICE_EXP_SEAT_MIRROR_MODE, showLocationContext = false)
        }

        // 4. Performance & CPU
        NewSettingsSectionCard(
            title = stringResource(R.string.new_settings_service_exp_perf_group),
        ) {
            RenderServiceNewSetting(NEW_SETTING_SERVICE_EXP_PIN_3D_RENDER_CPU45, showLocationContext = false)
            RenderServiceNewSetting(NEW_SETTING_SERVICE_EXP_PIN_CAN_BUS_CPU45, showLocationContext = false)
            RenderServiceNewSetting(NEW_SETTING_SERVICE_EXP_PIN_RENDER_THREAD_ALWAYS, showLocationContext = false)
            RenderServiceNewSetting(NEW_SETTING_SERVICE_EXP_PIN_RENDER_THREAD_SMART, showLocationContext = false)
            RenderServiceNewSetting(NEW_SETTING_SERVICE_EXP_PIN_SERVICE_BG_CPU05, showLocationContext = false)
            RenderServiceNewSetting(NEW_SETTING_SERVICE_EXP_PIN_LIGHT_POLLERS_CPU05, showLocationContext = false)
            RenderServiceNewSetting(NEW_SETTING_SERVICE_EXP_RENDER_NODE_COMPAT, showLocationContext = false)
        }

        // 5. Recovery & Debugging
        NewSettingsSectionCard(
            title = stringResource(R.string.new_settings_service_exp_recovery_group),
        ) {
            RenderServiceNewSetting(NEW_SETTING_SERVICE_EXP_SAFE_MODE, showLocationContext = false)
        }

        NewSettingsSectionCard(
            title = stringResource(R.string.new_settings_service_exp_profiles_group),
        ) {
            NewSettingsActionButton(
                label = stringResource(R.string.new_settings_service_exp_show_welcome_window),
                style = NewSettingsButtonStyle.Secondary,
                onClick = {
                    LauncherProfilesWelcomeWindow.show(context, force = true)
                },
            )
            NewSettingsHelperText(
                text = stringResource(R.string.new_settings_service_exp_show_welcome_window_desc),
            )
        }

        // 6. Experimental ADAS
        NewSettingsSectionCard(
            title = stringResource(R.string.new_settings_service_exp_adas_group),
        ) {
            RenderServiceNewSetting(NEW_SETTING_SERVICE_EXP_ADAS_CAR_GAP, showLocationContext = false)
        }

        // 7. Radio CAN Tests
        NewSettingsExperimentalRadioCard()

        // 8. OEM CAN Switches
        NewSettingsSectionCard(
            title = stringResource(R.string.new_settings_service_exp_oem_group),
            compact = true,
        ) {
            RenderServiceNewSetting(NEW_SETTING_SERVICE_EXP_WELCOME_LAMP, showLocationContext = false)
            RenderServiceNewSetting(NEW_SETTING_SERVICE_EXP_BREATHING_UNLOCK, showLocationContext = false)
            RenderServiceNewSetting(NEW_SETTING_SERVICE_EXP_BREATHING_LOCK, showLocationContext = false)
            RenderServiceNewSetting(NEW_SETTING_SERVICE_EXP_UNLOCK_ANIMATION, showLocationContext = false)
            RenderServiceNewSetting(NEW_SETTING_SERVICE_EXP_LOCK_ANIMATION, showLocationContext = false)
            RenderServiceNewSetting(NEW_SETTING_SERVICE_EXP_MUSICAL_RHYTHM, showLocationContext = false)
            RenderServiceNewSetting(NEW_SETTING_SERVICE_EXP_ATMO_LIGHT_DRIVE_MODE, showLocationContext = false)
            RenderServiceNewSetting(NEW_SETTING_SERVICE_EXP_STATIC_EFFECT, showLocationContext = false)
            RenderServiceNewSetting(NEW_SETTING_SERVICE_EXP_WINDOW_AUTOCLOSE, showLocationContext = false)
            RenderServiceNewSetting(NEW_SETTING_SERVICE_EXP_DOME_DOOR, showLocationContext = false)
            RenderServiceNewSetting(NEW_SETTING_SERVICE_EXP_DRIVER_UNLOCK, showLocationContext = false)
            RenderServiceNewSetting(NEW_SETTING_SERVICE_EXP_DOORKNOB, showLocationContext = false)
            RenderServiceNewSetting(NEW_SETTING_SERVICE_EXP_WELCOME_SEAT, showLocationContext = false)
            RenderServiceNewSetting(NEW_SETTING_SERVICE_EXP_WIRELESS, showLocationContext = false)
            RenderServiceNewSetting(NEW_SETTING_SERVICE_EXP_ISS, showLocationContext = false)
            RenderServiceNewSetting(NEW_SETTING_SERVICE_EXP_FRAGRANCE, showLocationContext = false)
            RenderServiceNewSetting(NEW_SETTING_SERVICE_EXP_VEH_WASH, showLocationContext = false)
            RenderServiceNewSetting(NEW_SETTING_SERVICE_EXP_WIPER_MAINT, showLocationContext = false)
        }
    }
}

private fun formatRadioBytesHex(bytes: ByteArray?): String = when {
    bytes == null -> "null"
    bytes.isEmpty() -> "empty"
    else -> bytes.joinToString(" ") { "%02X".format(it.toInt() and 0xFF) }
}

private fun readExperimentalRadioSnapshot(): DclLogRecorder.RadioTestSnapshot {
    val audioSource = MbCanEngineFacade.canGetAudioParam(MbCanKnownAudioPropertyId.SOURCE)
    val freqInfo = MbCanEngineFacade.readRadioFrequencyInfo()
    val progState = MbCanEngineFacade.readRadioProgramState()
    val fmParam = MbCanEngineFacade.canGetVehicleParam(MbCanKnownVehiclePropertyId.FMRADIO_FREQUANCE_VALUE)
    val fmBytes = MbCanEngineFacade.canGetVehicleValue(MbCanKnownVehiclePropertyId.FMRADIO_FREQUANCE_VALUE)
    val amParam = MbCanEngineFacade.canGetVehicleParam(MbCanKnownVehiclePropertyId.AMRADIO_FREQUANCE_VALUE)
    val amBytes = MbCanEngineFacade.canGetVehicleValue(MbCanKnownVehiclePropertyId.AMRADIO_FREQUANCE_VALUE)
    val mode154 = MbCanEngineFacade.canGetVehicleParam(MbCanKnownVehiclePropertyId.SET_RADIO_FREQUANCE_MODE)
    val research155 = MbCanEngineFacade.canGetVehicleParam(MbCanKnownVehiclePropertyId.SET_RADIO_RESEARCH_STS)
    val srcMode156 = MbCanEngineFacade.canGetVehicleParam(MbCanKnownVehiclePropertyId.SET_RADIO_SOURCE_STATION_MODE)
    val freqSts161 = MbCanEngineFacade.canGetVehicleParam(MbCanKnownVehiclePropertyId.SET_FREQUENCY_STS)

    return DclLogRecorder.RadioTestSnapshot(
        audioSource = audioSource,
        freqInfoFreq = freqInfo?.frequency,
        freqInfoStatus = freqInfo?.status,
        freqInfoValid = freqInfo?.valid,
        freqInfoLevel = freqInfo?.level,
        freqInfoRev = freqInfo?.rev,
        progLevel = progState?.level,
        progRadioType = progState?.radioType,
        progNoise = progState?.noise,
        progMultiPath = progState?.multiPath,
        progFreDeviation = progState?.freDeviation,
        progRev = progState?.rev,
        fmParam = fmParam,
        fmBytesHex = formatRadioBytesHex(fmBytes),
        amParam = amParam,
        amBytesHex = formatRadioBytesHex(amBytes),
        mode154 = mode154,
        research155 = research155,
        srcMode156 = srcMode156,
        freqSts161 = freqSts161,
    )
}

private fun formatExperimentalRadioTelemetryUi(snapshot: DclLogRecorder.RadioTestSnapshot): String {
    val freqStr = if (snapshot.freqInfoFreq != null) {
        "freq=${snapshot.freqInfoFreq}, st=${snapshot.freqInfoStatus}, valid=${snapshot.freqInfoValid}, lvl=${snapshot.freqInfoLevel}, rev=${snapshot.freqInfoRev}"
    } else {
        "null"
    }
    val progStr = if (snapshot.progLevel != null) {
        "lvl=${snapshot.progLevel}, type=${snapshot.progRadioType}, noise=${snapshot.progNoise}, mp=${snapshot.progMultiPath}, dev=${snapshot.progFreDeviation}"
    } else {
        "null"
    }
    return buildString {
        appendLine("AudioSource(1)=${snapshot.audioSource} | FreqInfo(19)=[$freqStr]")
        appendLine("ProgState(30)=[$progStr]")
        appendLine("FM(158): param=${snapshot.fmParam} bytes=[${snapshot.fmBytesHex}]")
        appendLine("AM(159): param=${snapshot.amParam} bytes=[${snapshot.amBytesHex}]")
        append("154=${snapshot.mode154} | 155=${snapshot.research155} | 156=${snapshot.srcMode156} | 161=${snapshot.freqSts161}")
    }
}

private data class RadioTestExecutionOutcome(
    val resultLine: String,
    val telemetryText: String,
)

@Composable
private fun NewSettingsExperimentalRadioCard() {
    val scope = rememberCoroutineScope()
    var selectedCmdValue by remember { mutableIntStateOf(1) }
    var busy by remember { mutableStateOf(false) }
    var lastActionText by remember { mutableStateOf<String?>(null) }
    var telemetryText by remember { mutableStateOf<String?>(null) }

    val readCanLabel = stringResource(R.string.new_settings_service_exp_radio_read_can)
    val sourceRadioLabel = stringResource(R.string.new_settings_service_exp_radio_source_radio)
    val cmdValueTitle = stringResource(R.string.new_settings_service_exp_radio_cmd_value_title)
    val cmdBandLabel = stringResource(R.string.new_settings_service_exp_radio_cmd_band)
    val cmdSeekUpLabel = stringResource(R.string.new_settings_service_exp_radio_cmd_seek_up)
    val cmdSeekDownLabel = stringResource(R.string.new_settings_service_exp_radio_cmd_seek_down)
    val cmdStepUpLabel = stringResource(R.string.new_settings_service_exp_radio_cmd_step_up)
    val cmdStepDownLabel = stringResource(R.string.new_settings_service_exp_radio_cmd_step_down)
    val cmdSeekCancelLabel = stringResource(R.string.new_settings_service_exp_radio_cmd_seek_cancel)
    val cmdSeekAutoLabel = stringResource(R.string.new_settings_service_exp_radio_cmd_seek_auto)
    val cmdFreqCheckLabel = stringResource(R.string.new_settings_service_exp_radio_cmd_freq_check)
    val cmdParamLabel = stringResource(R.string.new_settings_service_exp_radio_cmd_param)
    val propFmReadLabel = stringResource(R.string.new_settings_service_exp_radio_prop_fm_read)
    val propAmReadLabel = stringResource(R.string.new_settings_service_exp_radio_prop_am_read)
    val propFmSet1012Label = stringResource(R.string.new_settings_service_exp_radio_prop_fm_set, 1012)
    val propFmSet10120Label = stringResource(R.string.new_settings_service_exp_radio_prop_fm_set, 10120)
    val propAmSet531Label = stringResource(R.string.new_settings_service_exp_radio_prop_am_set, 531)
    val propAmSet1008Label = stringResource(R.string.new_settings_service_exp_radio_prop_am_set, 1008)

    fun runRadioTest(
        buttonLabel: String,
        commandDesc: String,
        captureBefore: Boolean = true,
        action: () -> String,
    ) {
        if (busy) return
        busy = true
        scope.launch {
            val outcome = withContext(LauncherCpuAffinity.canBusDispatcher) {
                val shouldWriteSeparateLog = DclLogRecorder.isRadioTestLoggingActive()
                val beforeSnapshot = if (captureBefore && shouldWriteSeparateLog) {
                    runCatching { readExperimentalRadioSnapshot() }.getOrNull()
                } else {
                    null
                }
                val startNs = System.nanoTime()
                val res = runCatching { action() }
                    .getOrElse { "ERR: ${it.javaClass.simpleName}: ${it.message}" }
                val execDurationMs = (System.nanoTime() - startNs) / 1_000_000.0
                val mbCanAvail = MbCanEngineFacade.availability.toString()

                delay(120.milliseconds)

                var telemetryError: String? = null
                val afterSnapshot = runCatching { readExperimentalRadioSnapshot() }
                    .onFailure { telemetryError = "${it.javaClass.simpleName}: ${it.message}" }
                    .getOrNull()

                if (shouldWriteSeparateLog) {
                    DclLogRecorder.logRadioTestAction(
                        buttonLabel = buttonLabel,
                        command = commandDesc,
                        huReturn = res,
                        execDurationMs = execDurationMs,
                        mbCanAvailability = mbCanAvail,
                        before = beforeSnapshot,
                        after = afterSnapshot,
                        telemetryError = telemetryError,
                    )
                }

                val uiTelemetry = if (afterSnapshot != null) {
                    formatExperimentalRadioTelemetryUi(afterSnapshot)
                } else {
                    "telemetry ERR: ${telemetryError ?: "unknown"}"
                }
                RadioTestExecutionOutcome(
                    resultLine = res,
                    telemetryText = uiTelemetry,
                )
            }
            Log.i("TBoxRadioTest", "[$buttonLabel] ${outcome.resultLine} | ${outcome.telemetryText.replace('\n', ';')}")
            DclLogRecorder.log("RADIO_TEST", "[$buttonLabel] ${outcome.resultLine} | ${outcome.telemetryText.replace('\n', ';')}")
            lastActionText = outcome.resultLine
            telemetryText = outcome.telemetryText
            busy = false
        }
    }

    fun sendRadioCmd(buttonLabel: String, cmdName: String, cmdType: Int) {
        val argValue = selectedCmdValue
        runRadioTest(
            buttonLabel = buttonLabel,
            commandDesc = "canRadioSet(cmdType=$cmdType [$cmdName], value=$argValue)",
        ) {
            val res = MbCanEngineFacade.canRadioSet(cmdType, argValue)
            "canRadioSet($cmdName=$cmdType, value=$argValue) -> $res"
        }
    }

    fun readVehicleRadioProp(buttonLabel: String, propName: String, propId: Int) {
        runRadioTest(
            buttonLabel = buttonLabel,
            commandDesc = "canGetVehicleParam($propId [$propName]) + canGetVehicleValue($propId)",
        ) {
            val param = MbCanEngineFacade.canGetVehicleParam(propId)
            val bytes = MbCanEngineFacade.canGetVehicleValue(propId)
            "$propName($propId): param=$param bytes=[${formatRadioBytesHex(bytes)}]"
        }
    }

    fun writeVehicleRadioProp(buttonLabel: String, propName: String, propId: Int, value: Int) {
        runRadioTest(
            buttonLabel = buttonLabel,
            commandDesc = "canSetVehicleParam(propId=$propId [$propName], value=$value)",
        ) {
            val res = MbCanEngineFacade.canSetVehicleParam(propId, value)
            "canSetVehicleParam($propName=$propId, value=$value) -> $res"
        }
    }

    NewSettingsSectionCard(
        title = stringResource(R.string.new_settings_service_exp_radio_group),
        description = stringResource(R.string.new_settings_service_exp_radio_desc),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(NewSettingsDesign.OptionGroupSpacing),
        ) {
            NewSettingsActionButton(
                label = readCanLabel,
                style = NewSettingsButtonStyle.Primary,
                enabled = !busy,
                modifier = Modifier.weight(1f),
                onClick = {
                    runRadioTest(
                        buttonLabel = readCanLabel,
                        commandDesc = "readExperimentalRadioSnapshot() [Audio=1, DataType=19/30, Props=154/155/156/158/159/161]",
                        captureBefore = false,
                    ) { "Read CAN snapshot" }
                },
            )
            NewSettingsActionButton(
                label = sourceRadioLabel,
                enabled = !busy,
                modifier = Modifier.weight(1f),
                onClick = {
                    val src = MBAudioSource.eAUDIO_SOURCE_RADIO.value
                    runRadioTest(
                        buttonLabel = sourceRadioLabel,
                        commandDesc = "canSetAudioParam(propId=${MbCanKnownAudioPropertyId.SOURCE} [SOURCE], value=$src [eAUDIO_SOURCE_RADIO])",
                    ) {
                        val res = MbCanEngineFacade.canSetAudioParam(MbCanKnownAudioPropertyId.SOURCE, src)
                        "canSetAudioParam(SOURCE, $src) -> $res"
                    }
                },
            )
        }

        NewSettingsOptionGroup(
            title = cmdValueTitle,
            options = listOf(0, 1, 2).map { value ->
                NewSettingsOption(value = value, label = value.toString())
            },
            selectedValue = selectedCmdValue,
            onSelect = { newValue ->
                val prev = selectedCmdValue
                selectedCmdValue = newValue
                if (prev != newValue) {
                    DclLogRecorder.logRadioTestUiSelection(
                        controlLabel = cmdValueTitle,
                        selectedValue = newValue.toString(),
                        previousValue = prev.toString(),
                    )
                }
            },
        )

        NewSettingsActionButton(
            label = cmdBandLabel,
            enabled = !busy,
            onClick = { sendRadioCmd(cmdBandLabel, "BAND", MbCanKnownRadioCmdType.BAND) },
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(NewSettingsDesign.OptionGroupSpacing),
        ) {
            NewSettingsActionButton(
                label = cmdSeekUpLabel,
                enabled = !busy,
                modifier = Modifier.weight(1f),
                onClick = { sendRadioCmd(cmdSeekUpLabel, "SEEK_UP", MbCanKnownRadioCmdType.SEEK_UP) },
            )
            NewSettingsActionButton(
                label = cmdSeekDownLabel,
                enabled = !busy,
                modifier = Modifier.weight(1f),
                onClick = { sendRadioCmd(cmdSeekDownLabel, "SEEK_DOWN", MbCanKnownRadioCmdType.SEEK_DOWN) },
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(NewSettingsDesign.OptionGroupSpacing),
        ) {
            NewSettingsActionButton(
                label = cmdStepUpLabel,
                enabled = !busy,
                modifier = Modifier.weight(1f),
                onClick = { sendRadioCmd(cmdStepUpLabel, "STEP_UP", MbCanKnownRadioCmdType.STEP_UP) },
            )
            NewSettingsActionButton(
                label = cmdStepDownLabel,
                enabled = !busy,
                modifier = Modifier.weight(1f),
                onClick = { sendRadioCmd(cmdStepDownLabel, "STEP_DOWN", MbCanKnownRadioCmdType.STEP_DOWN) },
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(NewSettingsDesign.OptionGroupSpacing),
        ) {
            NewSettingsActionButton(
                label = cmdSeekCancelLabel,
                enabled = !busy,
                modifier = Modifier.weight(1f),
                onClick = { sendRadioCmd(cmdSeekCancelLabel, "SEEK_CANCEL", MbCanKnownRadioCmdType.SEEK_CANCEL) },
            )
            NewSettingsActionButton(
                label = cmdSeekAutoLabel,
                enabled = !busy,
                modifier = Modifier.weight(1f),
                onClick = { sendRadioCmd(cmdSeekAutoLabel, "SEEK_AUTO", MbCanKnownRadioCmdType.SEEK_AUTO) },
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(NewSettingsDesign.OptionGroupSpacing),
        ) {
            NewSettingsActionButton(
                label = cmdFreqCheckLabel,
                enabled = !busy,
                modifier = Modifier.weight(1f),
                onClick = { sendRadioCmd(cmdFreqCheckLabel, "FREQUENCY_CHECK", MbCanKnownRadioCmdType.FREQUENCY_CHECK) },
            )
            NewSettingsActionButton(
                label = cmdParamLabel,
                enabled = !busy,
                modifier = Modifier.weight(1f),
                onClick = { sendRadioCmd(cmdParamLabel, "PARAM", MbCanKnownRadioCmdType.PARAM) },
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(NewSettingsDesign.OptionGroupSpacing),
        ) {
            NewSettingsActionButton(
                label = propFmReadLabel,
                enabled = !busy,
                modifier = Modifier.weight(1f),
                onClick = {
                    readVehicleRadioProp(
                        propFmReadLabel,
                        "eVEHICLE_FMRADIO_FREQUANCE_VALUE",
                        MbCanKnownVehiclePropertyId.FMRADIO_FREQUANCE_VALUE,
                    )
                },
            )
            NewSettingsActionButton(
                label = propAmReadLabel,
                enabled = !busy,
                modifier = Modifier.weight(1f),
                onClick = {
                    readVehicleRadioProp(
                        propAmReadLabel,
                        "eVEHICLE_AMRADIO_FREQUANCE_VALUE",
                        MbCanKnownVehiclePropertyId.AMRADIO_FREQUANCE_VALUE,
                    )
                },
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(NewSettingsDesign.OptionGroupSpacing),
        ) {
            NewSettingsActionButton(
                label = propFmSet1012Label,
                enabled = !busy,
                modifier = Modifier.weight(1f),
                onClick = {
                    writeVehicleRadioProp(
                        propFmSet1012Label,
                        "eVEHICLE_FMRADIO_FREQUANCE_VALUE",
                        MbCanKnownVehiclePropertyId.FMRADIO_FREQUANCE_VALUE,
                        1012,
                    )
                },
            )
            NewSettingsActionButton(
                label = propFmSet10120Label,
                enabled = !busy,
                modifier = Modifier.weight(1f),
                onClick = {
                    writeVehicleRadioProp(
                        propFmSet10120Label,
                        "eVEHICLE_FMRADIO_FREQUANCE_VALUE",
                        MbCanKnownVehiclePropertyId.FMRADIO_FREQUANCE_VALUE,
                        10120,
                    )
                },
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(NewSettingsDesign.OptionGroupSpacing),
        ) {
            NewSettingsActionButton(
                label = propAmSet531Label,
                enabled = !busy,
                modifier = Modifier.weight(1f),
                onClick = {
                    writeVehicleRadioProp(
                        propAmSet531Label,
                        "eVEHICLE_AMRADIO_FREQUANCE_VALUE",
                        MbCanKnownVehiclePropertyId.AMRADIO_FREQUANCE_VALUE,
                        531,
                    )
                },
            )
            NewSettingsActionButton(
                label = propAmSet1008Label,
                enabled = !busy,
                modifier = Modifier.weight(1f),
                onClick = {
                    writeVehicleRadioProp(
                        propAmSet1008Label,
                        "eVEHICLE_AMRADIO_FREQUANCE_VALUE",
                        MbCanKnownVehiclePropertyId.AMRADIO_FREQUANCE_VALUE,
                        1008,
                    )
                },
            )
        }

        NewSettingsHelperText(
            text = lastActionText ?: stringResource(R.string.new_settings_service_exp_radio_last_action_idle),
            color = if (lastActionText != null) NewSettingsDesign.AccentColor else NewSettingsDesign.TextMutedColor,
        )
        NewSettingsHelperText(
            text = telemetryText ?: stringResource(R.string.new_settings_service_exp_radio_telemetry_idle),
            color = NewSettingsDesign.TextSecondaryColor,
        )
    }
}

/**
 * Second tab of the hidden Service category ("Служебное -> Симуляция").
 */
@Composable
internal fun NewSettingsSimulationSection(
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(NewSettingsDesign.ContentSectionSpacing),
    ) {
        NewSettingsInfoBanner(
            title = stringResource(R.string.launcher_vs_section_simulation),
            message = stringResource(R.string.launcher_vs_sim_hint),
            icon = Icons.Filled.Warning,
            accentColor = NewSettingsDesign.DangerColor,
        )

        // 1. Body, indicators & motion
        NewSettingsSectionCard(
            title = stringResource(R.string.new_settings_service_sim_body_group),
        ) {
            RenderServiceNewSetting(NEW_SETTING_SERVICE_SIM_ALL_INDICATORS, showLocationContext = false)
            RenderServiceNewSetting(NEW_SETTING_SERVICE_SIM_DOOR_FL, showLocationContext = false)
            RenderServiceNewSetting(NEW_SETTING_SERVICE_SIM_DOOR_FR, showLocationContext = false)
            RenderServiceNewSetting(NEW_SETTING_SERVICE_SIM_DOOR_RL, showLocationContext = false)
            RenderServiceNewSetting(NEW_SETTING_SERVICE_SIM_DOOR_RR, showLocationContext = false)
            RenderServiceNewSetting(NEW_SETTING_SERVICE_SIM_TAILGATE, showLocationContext = false)
            RenderServiceNewSetting(NEW_SETTING_SERVICE_SIM_SEATBELT_DRIVER, showLocationContext = false)
            RenderServiceNewSetting(NEW_SETTING_SERVICE_SIM_SEATBELT_PASSENGER, showLocationContext = false)
            RenderServiceNewSetting(NEW_SETTING_SERVICE_SIM_KEY_BATTERY, showLocationContext = false)
            RenderServiceNewSetting(NEW_SETTING_SERVICE_SIM_SPEED, showLocationContext = false)
            RenderServiceNewSetting(NEW_SETTING_SERVICE_SIM_STEER, showLocationContext = false)
            RenderServiceNewSetting(NEW_SETTING_SERVICE_SIM_BATTERY, showLocationContext = false)
            RenderServiceNewSetting(NEW_SETTING_SERVICE_SIM_GEAR, showLocationContext = false)
        }

        // 2. ADAS & PDC
        NewSettingsSectionCard(
            title = stringResource(R.string.launcher_vs_sim_adas_header),
        ) {
            RenderServiceNewSetting(NEW_SETTING_SERVICE_SIM_ACC, showLocationContext = false)
            RenderServiceNewSetting(NEW_SETTING_SERVICE_SIM_ACC_FAULT, showLocationContext = false)
            RenderServiceNewSetting(NEW_SETTING_SERVICE_SIM_LDW_TRACKING, showLocationContext = false)
            RenderServiceNewSetting(NEW_SETTING_SERVICE_SIM_LANES, showLocationContext = false)
            RenderServiceNewSetting(NEW_SETTING_SERVICE_SIM_LDW_WARNING, showLocationContext = false)
            RenderServiceNewSetting(NEW_SETTING_SERVICE_SIM_BSD_LEFT, showLocationContext = false)
            RenderServiceNewSetting(NEW_SETTING_SERVICE_SIM_BSD_RIGHT, showLocationContext = false)
            RenderServiceNewSetting(NEW_SETTING_SERVICE_SIM_FRONT_OBJECT, showLocationContext = false)
            RenderServiceNewSetting(NEW_SETTING_SERVICE_SIM_FRONT_OBJECT_TYPE, showLocationContext = false)
            RenderServiceNewSetting(NEW_SETTING_SERVICE_SIM_PDC_FRONT, showLocationContext = false)
            RenderServiceNewSetting(NEW_SETTING_SERVICE_SIM_PDC_REAR, showLocationContext = false)
            NewSettingsSimulationPdcChannelsBlock()
        }

        // 3. Lights & wipers
        NewSettingsSectionCard(
            title = stringResource(R.string.launcher_vs_sim_lights_header),
        ) {
            RenderServiceNewSetting(NEW_SETTING_SERVICE_SIM_LOW_BEAM, showLocationContext = false)
            RenderServiceNewSetting(NEW_SETTING_SERVICE_SIM_HIGH_BEAM, showLocationContext = false)
            RenderServiceNewSetting(NEW_SETTING_SERVICE_SIM_TURN_LEFT, showLocationContext = false)
            RenderServiceNewSetting(NEW_SETTING_SERVICE_SIM_TURN_RIGHT, showLocationContext = false)
            RenderServiceNewSetting(NEW_SETTING_SERVICE_SIM_WIPER, showLocationContext = false)
            RenderServiceNewSetting(NEW_SETTING_SERVICE_SIM_RAIN, showLocationContext = false)
        }

        // 4. Tire pressure
        NewSettingsSectionCard(
            title = stringResource(R.string.new_settings_service_sim_tires_group),
        ) {
            RenderServiceNewSetting(NEW_SETTING_SERVICE_SIM_TIRE_FL, showLocationContext = false)
            RenderServiceNewSetting(NEW_SETTING_SERVICE_SIM_TIRE_FR, showLocationContext = false)
            RenderServiceNewSetting(NEW_SETTING_SERVICE_SIM_TIRE_RL, showLocationContext = false)
            RenderServiceNewSetting(NEW_SETTING_SERVICE_SIM_TIRE_RR, showLocationContext = false)
        }

        // 5. Reset
        NewSettingsSectionCard {
            RenderServiceNewSetting(NEW_SETTING_SERVICE_SIM_RESET, showLocationContext = false)
        }
    }
}

@Composable
private fun NewSettingsSimulationPdcChannelsBlock() {
    var expanded by remember { mutableStateOf(false) }
    NewSettingsValueRow(
        label = stringResource(R.string.launcher_vs_sim_pdc_channels),
        value = stringResource(
            if (expanded) R.string.new_settings_service_sim_pdc_expanded
            else R.string.new_settings_service_sim_pdc_collapsed,
        ),
        accentValue = expanded,
        onClick = { expanded = !expanded },
    )
    if (!expanded) return

    val channels = listOf(
        LauncherPdcChannel.FrontSideLeft to R.string.launcher_pdc_fsl,
        LauncherPdcChannel.FrontLeft to R.string.launcher_pdc_fl,
        LauncherPdcChannel.FrontMidLeft to R.string.launcher_pdc_fml,
        LauncherPdcChannel.FrontMidRight to R.string.launcher_pdc_fmr,
        LauncherPdcChannel.FrontRight to R.string.launcher_pdc_fr,
        LauncherPdcChannel.FrontSideRight to R.string.launcher_pdc_fsr,
        LauncherPdcChannel.RearSideLeft to R.string.launcher_pdc_rsl,
        LauncherPdcChannel.RearLeft to R.string.launcher_pdc_rl,
        LauncherPdcChannel.RearMidLeft to R.string.launcher_pdc_rml,
        LauncherPdcChannel.RearMidRight to R.string.launcher_pdc_rmr,
        LauncherPdcChannel.RearRight to R.string.launcher_pdc_rr,
        LauncherPdcChannel.RearSideRight to R.string.launcher_pdc_rsr,
    )
    channels.forEach { (channel, labelRes) ->
        val value = LauncherDevVehicleState.pdcChannelValue(channel)
        NewSettingsSliderRow(
            label = stringResource(labelRes),
            value = value,
            valueText = "${value.roundToInt()} см",
            valueRange = 0f..150f,
            onValueChange = { LauncherDevVehicleState.setPdcChannel(channel, it) },
        )
    }
}

@Composable
internal fun RenderServiceNewSetting(
    settingId: String,
    showLocationContext: Boolean,
) {
    val context = LocalContext.current
    val serviceCategoryTitle = stringResource(R.string.new_settings_category_service)
    val tabTitle = stringResource(
        if (settingId in SIMULATION_NEW_SETTING_IDS) {
            R.string.launcher_vs_section_simulation
        } else {
            R.string.launcher_vs_section_experimental
        },
    )
    val locationPrefix = "$serviceCategoryTitle • $tabTitle"

    fun descWithLocation(base: String? = null): String? = when {
        !showLocationContext -> base
        base.isNullOrBlank() -> locationPrefix
        else -> "$locationPrefix\n$base"
    }

    when (settingId) {
        NEW_SETTING_SERVICE_EXP_CALL_AUDIO_ROUTE -> {
            val rev by LauncherAppConfigStore.experimentalCallAudioRouteRevisionFlow
                .collectAsStateWithLifecycle()
            val active = remember(context, rev) {
                LauncherAppConfigStore.experimentalCallAudioRoute(context)
            }
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_vs_exp_call_audio_route_title),
                description = descWithLocation(
                    stringResource(R.string.launcher_vs_exp_call_audio_route_desc),
                ),
                active = active,
                settingId = settingId,
                onClick = {
                    LauncherAppConfigStore.setExperimentalCallAudioRoute(context, !active)
                },
            )
        }

        // --- Experimental: Root service app management ---
        NEW_SETTING_SERVICE_EXP_ROAD_ANIMATION_FPS -> {
            val rev by LauncherAppConfigStore.experimentalRoadAnimationFpsRevisionFlow
                .collectAsStateWithLifecycle()
            val selectedFps = remember(context, rev) {
                LauncherAppConfigStore.experimentalRoadAnimationFps(context)
            }
            val options = EXPERIMENTAL_ROAD_ANIMATION_FPS_OPTIONS.map { fps ->
                NewSettingsOption(
                    value = fps,
                    label = stringResource(R.string.launcher_vs_exp_road_animation_fps_option, fps),
                )
            }
            NewSettingsOptionGroup(
                title = stringResource(R.string.launcher_vs_exp_road_animation_fps_title),
                description = descWithLocation(
                    stringResource(R.string.launcher_vs_exp_road_animation_fps_desc),
                ),
                options = options,
                selectedValue = selectedFps,
                singleRowSegmented = true,
                settingId = settingId,
                onSelect = { fps ->
                    LauncherAppConfigStore.setExperimentalRoadAnimationFps(context, fps)
                },
            )
        }

        NEW_SETTING_SERVICE_EXP_APP_MANAGEMENT_ROOT_SVC -> {
            val rev by LauncherAppConfigStore.experimentalAppManagementViaRootServiceRevisionFlow
                .collectAsStateWithLifecycle()
            val active = remember(context, rev) {
                LauncherAppConfigStore.experimentalAppManagementViaRootService(context)
            }
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_vs_exp_app_management_root_svc_title),
                description = descWithLocation(
                    stringResource(R.string.launcher_vs_exp_app_management_root_svc_desc),
                ),
                active = active,
                settingId = settingId,
                onClick = {
                    LauncherAppConfigStore.setExperimentalAppManagementViaRootService(context, !active)
                },
            )
        }

        // --- Experimental: Display & Windows ---
        NEW_SETTING_SERVICE_EXP_LIVE_WALLPAPER_SV -> {
            val rev by LauncherAppConfigStore.experimentalLiveWallpaperSurfaceViewRevisionFlow
                .collectAsStateWithLifecycle()
            val active = remember(context, rev) {
                LauncherAppConfigStore.experimentalLiveWallpaperSurfaceView(context)
            }
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_vs_exp_live_wallpaper_surface_view_title),
                description = descWithLocation(
                    stringResource(R.string.launcher_vs_exp_live_wallpaper_surface_view_desc),
                ),
                active = active,
                settingId = settingId,
                onClick = {
                    LauncherAppConfigStore.setExperimentalLiveWallpaperSurfaceView(context, !active)
                },
            )
        }

        NEW_SETTING_SERVICE_EXP_YANDEX_NAV_OPT -> {
            val rev by LauncherAppConfigStore.experimentalYandexNavUiOptimizationRevisionFlow
                .collectAsStateWithLifecycle()
            val active = remember(context, rev) {
                LauncherAppConfigStore.experimentalYandexNavUiOptimization(context)
            }
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_vs_exp_yandex_nav_ui_optimization_title),
                description = descWithLocation(
                    stringResource(R.string.launcher_vs_exp_yandex_nav_ui_optimization_desc),
                ),
                active = active,
                settingId = settingId,
                onClick = {
                    LauncherAppConfigStore.setExperimentalYandexNavUiOptimization(context, !active)
                },
            )
        }

        NEW_SETTING_SERVICE_EXP_NEVER_HIDE_LEFT_CAR -> {
            val rev by LauncherAppConfigStore.experimentalNeverHideLeftCarModelRevisionFlow
                .collectAsStateWithLifecycle()
            val active = remember(context, rev) {
                LauncherAppConfigStore.experimentalNeverHideLeftCarModel(context)
            }
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_vs_exp_never_hide_left_car_model_title),
                description = descWithLocation(
                    stringResource(R.string.launcher_vs_exp_never_hide_left_car_model_desc),
                ),
                active = active,
                settingId = settingId,
                onClick = {
                    LauncherAppConfigStore.setExperimentalNeverHideLeftCarModel(context, !active)
                },
            )
        }

        NEW_SETTING_SERVICE_EXP_HOME_MOVE_BACK -> {
            val rev by LauncherAppConfigStore.experimentalHomeMoveTaskToBackRevisionFlow
                .collectAsStateWithLifecycle()
            val active = remember(context, rev) {
                LauncherAppConfigStore.experimentalHomeMoveTaskToBack(context)
            }
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_vs_exp_home_move_task_to_back_title),
                description = descWithLocation(
                    stringResource(R.string.launcher_vs_exp_home_move_task_to_back_desc),
                ),
                active = active,
                settingId = settingId,
                onClick = {
                    val next = !active
                    LauncherAppConfigStore.setExperimentalHomeMoveTaskToBack(context, next)
                    if (next) {
                        startDclwmStorageWatcher(context.applicationContext)
                    } else {
                        stopDclwmStorageWatcherIfUnused(context.applicationContext)
                    }
                },
            )
        }

        NEW_SETTING_SERVICE_EXP_HOME_WINDOWING_MODE -> {
            val rev by LauncherAppConfigStore.experimentalHomeWindowingModeRevisionFlow
                .collectAsStateWithLifecycle()
            val active = remember(context, rev) {
                LauncherAppConfigStore.experimentalHomeWindowingMode(context)
            }
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_vs_exp_home_windowing_mode_title),
                description = descWithLocation(
                    stringResource(R.string.launcher_vs_exp_home_windowing_mode_desc),
                ),
                active = active,
                settingId = settingId,
                onClick = {
                    val next = !active
                    LauncherAppConfigStore.setExperimentalHomeWindowingMode(context, next)
                    if (next) {
                        startDclwmStorageWatcher(context.applicationContext)
                    } else {
                        stopDclwmStorageWatcherIfUnused(context.applicationContext)
                    }
                },
            )
        }

        // --- Experimental: Virtual Displays ---
        NEW_SETTING_SERVICE_EXP_VD_MODE -> {
            val rev by LauncherAppConfigStore.experimentalVirtualDisplayModeRevisionFlow
                .collectAsStateWithLifecycle()
            val active = remember(context, rev) {
                LauncherAppConfigStore.experimentalVirtualDisplayMode(context)
            }
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_vs_exp_virtual_display_title),
                description = descWithLocation(
                    stringResource(R.string.launcher_vs_exp_virtual_display_desc),
                ),
                active = active,
                settingId = settingId,
                onClick = {
                    val next = !active
                    LauncherVirtualDisplayManager.resetFreeformFallback()
                    LauncherAppConfigStore.setExperimentalVirtualDisplayMode(context, next)
                    if (next) {
                        startDclwmStorageWatcher(context.applicationContext)
                    } else {
                        LauncherVirtualDisplayManager.releaseAll()
                        stopDclwmStorageWatcherIfUnused(context.applicationContext)
                    }
                },
            )
        }

        NEW_SETTING_SERVICE_EXP_VD_ONE_APP_PER_DISPLAY -> {
            val rev by LauncherAppConfigStore.experimentalVirtualDisplayOneAppPerDisplayRevisionFlow
                .collectAsStateWithLifecycle()
            val active = remember(context, rev) {
                LauncherAppConfigStore.experimentalVirtualDisplayOneAppPerDisplay(context)
            }
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_vs_exp_virtual_display_one_app_per_display_title),
                description = descWithLocation(
                    stringResource(R.string.launcher_vs_exp_virtual_display_one_app_per_display_desc),
                ),
                active = active,
                settingId = settingId,
                onClick = {
                    LauncherAppConfigStore.setExperimentalVirtualDisplayOneAppPerDisplay(context, !active)
                    LauncherVirtualDisplayManager.releaseAll()
                },
            )
        }

        NEW_SETTING_SERVICE_EXP_VD_SURFACE_VIEW -> {
            val rev by LauncherAppConfigStore.experimentalVirtualDisplaySurfaceViewRevisionFlow
                .collectAsStateWithLifecycle()
            val active = remember(context, rev) {
                LauncherAppConfigStore.experimentalVirtualDisplaySurfaceView(context)
            }
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_vs_exp_virtual_display_surface_view_title),
                description = descWithLocation(
                    stringResource(R.string.launcher_vs_exp_virtual_display_surface_view_desc),
                ),
                active = active,
                settingId = settingId,
                onClick = {
                    LauncherAppConfigStore.setExperimentalVirtualDisplaySurfaceView(context, !active)
                },
            )
        }

        NEW_SETTING_SERVICE_EXP_VD_UNFOCUS_IME -> {
            val rev by LauncherAppConfigStore.experimentalVirtualDisplayUnfocusImeRevisionFlow
                .collectAsStateWithLifecycle()
            val active = remember(context, rev) {
                LauncherAppConfigStore.experimentalVirtualDisplayUnfocusIme(context)
            }
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_vs_exp_virtual_display_unfocus_ime_title),
                description = descWithLocation(
                    stringResource(R.string.launcher_vs_exp_virtual_display_unfocus_ime_desc),
                ),
                active = active,
                settingId = settingId,
                onClick = {
                    val next = !active
                    if (next) {
                        LauncherAccessibilityHelper.ensureNavBackServiceEnabled(context)
                    }
                    LauncherAppConfigStore.setExperimentalVirtualDisplayUnfocusIme(context, next)
                },
            )
        }

        NEW_SETTING_SERVICE_EXP_VD_DPI -> {
            val dpiRevision by LauncherAppConfigStore.experimentalVirtualDisplayDpiRevisionFlow
                .collectAsStateWithLifecycle()
            val densityDpi = remember(context, dpiRevision) {
                LauncherAppConfigStore.experimentalVirtualDisplayDpi(context)
            }
            val dpiOptions = EXPERIMENTAL_VIRTUAL_DISPLAY_DPIS
            var dpiPosition by remember(context, dpiRevision) {
                mutableFloatStateOf(dpiOptions.indexOf(densityDpi).coerceAtLeast(0).toFloat())
            }
            val currentDpi = dpiOptions[dpiPosition.roundToInt().coerceIn(dpiOptions.indices)]
            NewSettingsSliderRow(
                label = stringResource(R.string.launcher_vs_exp_virtual_display_dpi_title),
                value = dpiPosition,
                valueText = currentDpi.toString(),
                valueRange = 0f..dpiOptions.lastIndex.toFloat(),
                steps = dpiOptions.size - 2,
                description = descWithLocation(
                    stringResource(R.string.launcher_vs_exp_virtual_display_dpi_desc),
                ),
                settingId = settingId,
                onValueChange = { dpiPosition = it.roundToInt().toFloat() },
                onValueChangeFinished = {
                    val index = dpiPosition.roundToInt().coerceIn(dpiOptions.indices)
                    LauncherAppConfigStore.setExperimentalVirtualDisplayDpi(context, dpiOptions[index])
                },
            )
        }

        // --- Experimental: App Launching ---
        NEW_SETTING_SERVICE_EXP_PLAYER_LAUNCH_MODE -> {
            val rev by LauncherAppConfigStore.experimentalPlayerLaunchModeRevisionFlow
                .collectAsStateWithLifecycle()
            val currentMode = remember(context, rev) {
                LauncherAppConfigStore.experimentalPlayerLaunchMode(context)
            }
            val options = ExperimentalPlayerLaunchMode.entries.map { mode ->
                val labelRes = when (mode) {
                    ExperimentalPlayerLaunchMode.DISABLED -> R.string.launcher_exp_player_mode_disabled
                    ExperimentalPlayerLaunchMode.MICRO_WINDOW -> R.string.launcher_exp_player_mode_micro_window
                    ExperimentalPlayerLaunchMode.MEDIA_BROWSER_SERVICE -> R.string.launcher_exp_player_mode_media_browser_service
                    ExperimentalPlayerLaunchMode.MEDIA_BUTTON_BROADCAST -> R.string.launcher_exp_player_mode_media_button_broadcast
                    ExperimentalPlayerLaunchMode.NO_ANIMATION_RAPID_CLOSE -> R.string.launcher_exp_player_mode_no_animation_rapid_close
                }
                NewSettingsOption(value = mode, label = stringResource(labelRes))
            }
            NewSettingsOptionGroup(
                title = stringResource(R.string.launcher_vs_exp_player_launch_title),
                description = descWithLocation(stringResource(R.string.launcher_vs_exp_player_launch_desc)),
                options = options,
                selectedValue = currentMode,
                singleRowSegmented = false,
                settingId = settingId,
                onSelect = { mode ->
                    val nextMode = if (currentMode == mode) {
                        ExperimentalPlayerLaunchMode.MEDIA_BUTTON_BROADCAST
                    } else {
                        mode
                    }
                    LauncherAppConfigStore.setExperimentalPlayerLaunchMode(context, nextMode)
                },
            )
        }

        NEW_SETTING_SERVICE_EXP_SEAT_MIRROR_MODE -> {
            val rev by LauncherAppConfigStore.seatMirrorLaunchModeRevisionFlow
                .collectAsStateWithLifecycle()
            val currentMode = remember(context, rev) {
                LauncherAppConfigStore.seatMirrorLaunchMode(context)
            }
            val options = SeatAndMirrorLaunchMode.entries.map { mode ->
                val labelRes = when (mode) {
                    SeatAndMirrorLaunchMode.EMBEDDED -> R.string.launcher_exp_seat_mirror_mode_embedded
                    SeatAndMirrorLaunchMode.FULLSCREEN -> R.string.launcher_exp_seat_mirror_mode_fullscreen
                    SeatAndMirrorLaunchMode.OVERLAY -> R.string.launcher_exp_seat_mirror_mode_overlay
                }
                NewSettingsOption(value = mode, label = stringResource(labelRes))
            }
            NewSettingsOptionGroup(
                title = stringResource(R.string.launcher_vs_exp_seat_mirror_launch_title),
                description = descWithLocation(stringResource(R.string.launcher_vs_exp_seat_mirror_launch_desc)),
                options = options,
                selectedValue = currentMode,
                settingId = settingId,
                onSelect = { mode ->
                    val nextMode = if (currentMode == mode) {
                        SeatAndMirrorLaunchMode.EMBEDDED
                    } else {
                        mode
                    }
                    LauncherAppConfigStore.setSeatMirrorLaunchMode(context, nextMode)
                },
            )
        }

        // --- Experimental: Performance & CPU ---
        NEW_SETTING_SERVICE_EXP_PIN_3D_RENDER_CPU45 -> {
            val rev by LauncherAppConfigStore.experimentalPin3dRenderCpu45RevisionFlow
                .collectAsStateWithLifecycle()
            val active = remember(context, rev) {
                LauncherAppConfigStore.experimentalPin3dRenderCpu45(context)
            }
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_vs_exp_pin_3d_render_cpu45_title),
                description = descWithLocation(stringResource(R.string.launcher_vs_exp_pin_3d_render_cpu45_desc)),
                active = active,
                settingId = settingId,
                onClick = {
                    val next = !active
                    LauncherAppConfigStore.setExperimentalPin3dRenderCpu45(context, next)
                    LauncherCpuAffinity.setPin3dRenderToCpu45(next)
                },
            )
        }

        NEW_SETTING_SERVICE_EXP_PIN_CAN_BUS_CPU45 -> {
            val rev by LauncherAppConfigStore.experimentalPinCanBusCpu45RevisionFlow
                .collectAsStateWithLifecycle()
            val active = remember(context, rev) {
                LauncherAppConfigStore.experimentalPinCanBusCpu45(context)
            }
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_vs_exp_pin_can_bus_cpu45_title),
                description = descWithLocation(stringResource(R.string.launcher_vs_exp_pin_can_bus_cpu45_desc)),
                active = active,
                settingId = settingId,
                onClick = {
                    val next = !active
                    LauncherAppConfigStore.setExperimentalPinCanBusCpu45(context, next)
                    LauncherCpuAffinity.setPinCanBusToCpu45(next)
                },
            )
        }

        NEW_SETTING_SERVICE_EXP_PIN_RENDER_THREAD_ALWAYS -> {
            val rev by LauncherAppConfigStore.experimentalPinRenderThreadRevisionFlow
                .collectAsStateWithLifecycle()
            val active = remember(context, rev) {
                LauncherAppConfigStore.experimentalPinRenderThreadAlwaysCpu05(context)
            }
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_vs_exp_pin_render_thread_always_title),
                description = descWithLocation(stringResource(R.string.launcher_vs_exp_pin_render_thread_always_desc)),
                active = active,
                settingId = settingId,
                onClick = {
                    LauncherAppConfigStore.setExperimentalPinRenderThreadAlwaysCpu05(context, !active)
                },
            )
        }

        NEW_SETTING_SERVICE_EXP_PIN_RENDER_THREAD_SMART -> {
            val rev by LauncherAppConfigStore.experimentalPinRenderThreadRevisionFlow
                .collectAsStateWithLifecycle()
            val active = remember(context, rev) {
                LauncherAppConfigStore.experimentalPinRenderThreadSmartCpu05(context)
            }
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_vs_exp_pin_render_thread_smart_title),
                description = descWithLocation(stringResource(R.string.launcher_vs_exp_pin_render_thread_smart_desc)),
                active = active,
                settingId = settingId,
                onClick = {
                    LauncherAppConfigStore.setExperimentalPinRenderThreadSmartCpu05(context, !active)
                },
            )
        }

        NEW_SETTING_SERVICE_EXP_PIN_SERVICE_BG_CPU05 -> {
            val rev by LauncherAppConfigStore.experimentalPinServiceBgThreadsCpu05RevisionFlow
                .collectAsStateWithLifecycle()
            val active = remember(context, rev) {
                LauncherAppConfigStore.experimentalPinServiceBgThreadsCpu05(context)
            }
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_vs_exp_pin_service_bg_threads_title),
                description = descWithLocation(stringResource(R.string.launcher_vs_exp_pin_service_bg_threads_desc)),
                active = active,
                settingId = settingId,
                onClick = {
                    val next = !active
                    LauncherAppConfigStore.setExperimentalPinServiceBgThreadsCpu05(context, next)
                    LauncherCpuAffinity.setPinServiceBgThreadsToCpu05(next)
                },
            )
        }

        NEW_SETTING_SERVICE_EXP_PIN_LIGHT_POLLERS_CPU05 -> {
            val rev by LauncherAppConfigStore.experimentalPinLightPollersCpu05RevisionFlow
                .collectAsStateWithLifecycle()
            val active = remember(context, rev) {
                LauncherAppConfigStore.experimentalPinLightPollersCpu05(context)
            }
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_vs_exp_pin_light_pollers_title),
                description = descWithLocation(stringResource(R.string.launcher_vs_exp_pin_light_pollers_desc)),
                active = active,
                settingId = settingId,
                onClick = {
                    val next = !active
                    LauncherAppConfigStore.setExperimentalPinLightPollersCpu05(context, next)
                    LauncherCpuAffinity.setPinLightPollersToCpu05(next)
                },
            )
        }

        NEW_SETTING_SERVICE_EXP_RENDER_NODE_COMPAT -> {
            val rev by LauncherAppConfigStore.experimentalEnableApi28RenderNodeCompatRevisionFlow
                .collectAsStateWithLifecycle()
            val active = remember(context, rev) {
                LauncherAppConfigStore.experimentalEnableApi28RenderNodeCompat(context)
            }
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_vs_exp_enable_api28_render_node_compat_title),
                description = descWithLocation(
                    stringResource(R.string.launcher_vs_exp_enable_api28_render_node_compat_desc),
                ),
                active = active,
                settingId = settingId,
                onClick = {
                    LauncherAppConfigStore.setExperimentalEnableApi28RenderNodeCompat(context, !active)
                },
            )
        }

        NEW_SETTING_SERVICE_EXP_SAFE_MODE -> {
            val rev by LauncherSafeMode.debugForceSafeModeRevisionFlow.collectAsStateWithLifecycle()
            val active = remember(context, rev) {
                LauncherSafeMode.isDebugForceSafeModeEnabled(context)
            }
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_vs_exp_safe_mode_title),
                description = descWithLocation(
                    stringResource(R.string.launcher_vs_exp_safe_mode_desc),
                ),
                active = active,
                settingId = settingId,
                onClick = {
                    LauncherSafeMode.setDebugForceSafeModeEnabled(context, !active)
                },
            )
            if (active) {
                NewSettingsActionButton(
                    label = stringResource(R.string.launcher_vs_exp_safe_mode_restart_now),
                    style = NewSettingsButtonStyle.Secondary,
                    onClick = {
                        LauncherSafeMode.restartIntoSafeModeNow(context)
                    },
                )
            }
        }

        // --- Experimental: ADAS ---
        NEW_SETTING_SERVICE_EXP_ADAS_CAR_GAP -> {
            val carGapRev by LauncherAppConfigStore.adasLeadCarMinDistGapDpRevisionFlow
                .collectAsStateWithLifecycle()
            var carGapDp by remember(context, carGapRev) {
                mutableFloatStateOf(LauncherAppConfigStore.adasLeadCarMinDistGapDp(context))
            }
            NewSettingsSliderRow(
                label = stringResource(R.string.new_settings_service_exp_adas_lead_gap),
                value = carGapDp,
                valueText = "${carGapDp.roundToInt()} dp",
                valueRange = 6f..80f,
                description = descWithLocation(),
                settingId = settingId,
                onValueChange = { newValue ->
                    val rounded = newValue.roundToInt().toFloat()
                    carGapDp = rounded
                    LauncherAppConfigStore.setAdasLeadCarMinDistGapDp(context, rounded)
                },
            )
        }

        // --- Experimental: OEM Vehicle CAN ---
        NEW_SETTING_SERVICE_EXP_WELCOME_LAMP -> {
            val controls = rememberLauncherVehicleControlSnapshot(enabled = true, includeExperimental = true)
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_vs_exp_welcome_lamp),
                description = descWithLocation(),
                active = controls.welcomeLamp == true,
                settingId = settingId,
                onClick = { sendToggleMbCanProperty(context, MbCanKnownVehiclePropertyId.WELCOME_LAMP) },
            )
        }

        NEW_SETTING_SERVICE_EXP_BREATHING_UNLOCK -> {
            val controls = rememberLauncherVehicleControlSnapshot(enabled = true, includeExperimental = true)
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_vs_exp_breathing_unlock),
                description = descWithLocation(),
                active = controls.breathingUnlock == true,
                settingId = settingId,
                onClick = { sendToggleMbCanProperty(context, MbCanKnownVehiclePropertyId.BREATHING_UNLOCK) },
            )
        }

        NEW_SETTING_SERVICE_EXP_BREATHING_LOCK -> {
            val controls = rememberLauncherVehicleControlSnapshot(enabled = true, includeExperimental = true)
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_vs_exp_breathing_lock),
                description = descWithLocation(),
                active = controls.breathingLock == true,
                settingId = settingId,
                onClick = { sendToggleMbCanProperty(context, MbCanKnownVehiclePropertyId.BREATHING_LOCK) },
            )
        }

        NEW_SETTING_SERVICE_EXP_UNLOCK_ANIMATION -> {
            val controls = rememberLauncherVehicleControlSnapshot(enabled = true, includeExperimental = true)
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_vs_exp_unlock_animation),
                description = descWithLocation(),
                active = controls.unlockAnimation == true,
                settingId = settingId,
                onClick = { sendToggleMbCanProperty(context, MbCanKnownVehiclePropertyId.UNLOCK_ANIMATION) },
            )
        }

        NEW_SETTING_SERVICE_EXP_LOCK_ANIMATION -> {
            val controls = rememberLauncherVehicleControlSnapshot(enabled = true, includeExperimental = true)
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_vs_exp_lock_animation),
                description = descWithLocation(),
                active = controls.lockAnimation == true,
                settingId = settingId,
                onClick = { sendToggleMbCanProperty(context, MbCanKnownVehiclePropertyId.LOCK_ANIMATION) },
            )
        }

        NEW_SETTING_SERVICE_EXP_MUSICAL_RHYTHM -> {
            val controls = rememberLauncherVehicleControlSnapshot(enabled = true, includeExperimental = true)
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_vs_exp_musical_rhythm),
                description = descWithLocation(),
                active = controls.musicalRhythm == true,
                settingId = settingId,
                onClick = { sendToggleMbCanProperty(context, MbCanKnownVehiclePropertyId.MUSICAL_RHYTHM) },
            )
        }

        NEW_SETTING_SERVICE_EXP_ATMO_LIGHT_DRIVE_MODE -> {
            val controls = rememberLauncherVehicleControlSnapshot(enabled = true, includeExperimental = true)
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_vs_exp_atmo_light_drive_mode),
                description = descWithLocation(),
                active = controls.atmoLightAssociateDrivingMode == true,
                settingId = settingId,
                onClick = {
                    sendToggleMbCanProperty(context, MbCanKnownVehiclePropertyId.ATMO_LIGHT_ASSOCIATE_DRIVING_MODE)
                },
            )
        }

        NEW_SETTING_SERVICE_EXP_STATIC_EFFECT -> {
            val controls = rememberLauncherVehicleControlSnapshot(enabled = true, includeExperimental = true)
            val dash = stringResource(R.string.launcher_vs_value_unknown)
            val valueText = when (controls.staticEffect) {
                0 -> stringResource(R.string.launcher_vs_exp_static_off)
                1 -> stringResource(R.string.launcher_vs_exp_static_mono)
                3 -> stringResource(R.string.launcher_vs_exp_static_full)
                else -> dash
            }
            NewSettingsValueRow(
                label = stringResource(R.string.launcher_vs_exp_static_effect),
                value = valueText,
                description = descWithLocation(),
                accentValue = controls.staticEffect != null && controls.staticEffect != 0,
                settingId = settingId,
                onClick = { sendCycleStaticEffect(context, controls.staticEffect) },
            )
        }

        NEW_SETTING_SERVICE_EXP_WINDOW_AUTOCLOSE -> {
            val controls = rememberLauncherVehicleControlSnapshot(enabled = true, includeExperimental = true)
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_vs_exp_window_autoclose),
                description = descWithLocation(),
                active = controls.windowAutoclose == true,
                settingId = settingId,
                onClick = {
                    sendToggleMbCanProperty(context, MbCanKnownVehiclePropertyId.WINDOW_AUTOCLOSE_SWITCH)
                },
            )
        }

        NEW_SETTING_SERVICE_EXP_DOME_DOOR -> {
            val controls = rememberLauncherVehicleControlSnapshot(enabled = true, includeExperimental = true)
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_vs_exp_dome_door),
                description = descWithLocation(),
                active = controls.domeDoorCtrl == true,
                settingId = settingId,
                onClick = {
                    sendToggleMbCanProperty(context, MbCanKnownVehiclePropertyId.LIGHT_DOME_DOORCTRL_SWITCH)
                },
            )
        }

        NEW_SETTING_SERVICE_EXP_DRIVER_UNLOCK -> {
            val controls = rememberLauncherVehicleControlSnapshot(enabled = true, includeExperimental = true)
            val dash = stringResource(R.string.launcher_vs_value_unknown)
            val valueText = when (controls.driverUnlockMode) {
                1 -> stringResource(R.string.launcher_vs_exp_driver_unlock_driver)
                2 -> stringResource(R.string.launcher_vs_exp_driver_unlock_all)
                else -> dash
            }
            NewSettingsValueRow(
                label = stringResource(R.string.launcher_vs_exp_driver_unlock),
                value = valueText,
                description = descWithLocation(),
                accentValue = controls.driverUnlockMode != null,
                settingId = settingId,
                onClick = { sendCycleDriverUnlockMode(context, controls.driverUnlockMode) },
            )
        }

        NEW_SETTING_SERVICE_EXP_DOORKNOB -> {
            val controls = rememberLauncherVehicleControlSnapshot(enabled = true, includeExperimental = true)
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_vs_exp_doorknob),
                description = descWithLocation(),
                active = controls.doorknob == true,
                settingId = settingId,
                onClick = { sendToggleMbCanProperty(context, MbCanKnownVehiclePropertyId.DOORKNOB_SWITCH) },
            )
        }

        NEW_SETTING_SERVICE_EXP_WELCOME_SEAT -> {
            val controls = rememberLauncherVehicleControlSnapshot(enabled = true, includeExperimental = true)
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_vs_exp_welcome_seat),
                description = descWithLocation(),
                active = controls.welcomeSeat == true,
                settingId = settingId,
                onClick = { sendToggleMbCanProperty(context, MbCanKnownVehiclePropertyId.WELCOME_SEAT) },
            )
        }

        NEW_SETTING_SERVICE_EXP_WIRELESS -> {
            val controls = rememberLauncherVehicleControlSnapshot(enabled = true, includeExperimental = true)
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_vs_exp_wireless),
                description = descWithLocation(),
                active = controls.wirelessCharging == true,
                settingId = settingId,
                onClick = { sendToggleMbCanProperty(context, MbCanKnownVehiclePropertyId.CHG_WIRELESS_SWITCH) },
            )
        }

        NEW_SETTING_SERVICE_EXP_ISS -> {
            val controls = rememberLauncherVehicleControlSnapshot(enabled = true, includeExperimental = true)
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_vs_exp_iss),
                description = descWithLocation(),
                active = controls.iss == true,
                settingId = settingId,
                onClick = { sendToggleMbCanProperty(context, MbCanKnownVehiclePropertyId.ISS_SWITCH) },
            )
        }

        NEW_SETTING_SERVICE_EXP_FRAGRANCE -> {
            val controls = rememberLauncherVehicleControlSnapshot(enabled = true, includeExperimental = true)
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_vs_exp_fragrance),
                description = descWithLocation(),
                active = controls.fragrance == true,
                settingId = settingId,
                onClick = { sendToggleMbCanProperty(context, MbCanKnownVehiclePropertyId.FRAGRANCE_SWITCH) },
            )
        }

        NEW_SETTING_SERVICE_EXP_VEH_WASH -> {
            val controls = rememberLauncherVehicleControlSnapshot(enabled = true, includeExperimental = true)
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_vs_exp_veh_wash),
                description = descWithLocation(),
                active = controls.vehWashMode == true,
                settingId = settingId,
                onClick = {
                    sendToggleMbCanProperty(context, MbCanKnownVehiclePropertyId.VEHICLE_VEHWASH_MODESET)
                },
            )
        }

        NEW_SETTING_SERVICE_EXP_WIPER_MAINT -> {
            val wiperMaintenance by UniversalCanRepository.wiperMaintenanceState.collectAsStateWithLifecycle()
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_vs_exp_wiper_maint),
                description = descWithLocation(),
                active = wiperMaintenance is MbCanBinaryState.On,
                settingId = settingId,
                onClick = { sendToggleWiperMaintenance(context) },
            )
        }

        // --- Simulation ---
        NEW_SETTING_SERVICE_SIM_ALL_INDICATORS -> {
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_vs_sim_all_indicators),
                description = descWithLocation(),
                active = LauncherDevVehicleState.showAllIndicators,
                settingId = settingId,
                onClick = { LauncherDevVehicleState.toggleShowAllIndicators() },
            )
        }

        NEW_SETTING_SERVICE_SIM_DOOR_FL -> {
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_vs_sim_door_fl),
                description = descWithLocation(),
                active = LauncherDevVehicleState.doorFlOpen,
                settingId = settingId,
                onClick = { LauncherDevVehicleState.toggleDoorFl() },
            )
        }

        NEW_SETTING_SERVICE_SIM_DOOR_FR -> {
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_vs_sim_door_fr),
                description = descWithLocation(),
                active = LauncherDevVehicleState.doorFrOpen,
                settingId = settingId,
                onClick = { LauncherDevVehicleState.toggleDoorFr() },
            )
        }

        NEW_SETTING_SERVICE_SIM_DOOR_RL -> {
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_vs_sim_door_rl),
                description = descWithLocation(),
                active = LauncherDevVehicleState.doorRlOpen,
                settingId = settingId,
                onClick = { LauncherDevVehicleState.toggleDoorRl() },
            )
        }

        NEW_SETTING_SERVICE_SIM_DOOR_RR -> {
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_vs_sim_door_rr),
                description = descWithLocation(),
                active = LauncherDevVehicleState.doorRrOpen,
                settingId = settingId,
                onClick = { LauncherDevVehicleState.toggleDoorRr() },
            )
        }

        NEW_SETTING_SERVICE_SIM_TAILGATE -> {
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_vs_sim_tailgate),
                description = descWithLocation(),
                active = LauncherDevVehicleState.tailgateOpen,
                settingId = settingId,
                onClick = { LauncherDevVehicleState.toggleTailgate() },
            )
        }

        NEW_SETTING_SERVICE_SIM_SEATBELT_DRIVER -> {
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_vs_sim_seatbelt_driver),
                description = descWithLocation(),
                active = LauncherDevVehicleState.seatBeltDriver,
                settingId = settingId,
                onClick = { LauncherDevVehicleState.toggleSeatBeltDriver() },
            )
        }

        NEW_SETTING_SERVICE_SIM_SEATBELT_PASSENGER -> {
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_vs_sim_seatbelt_passenger),
                description = descWithLocation(),
                active = LauncherDevVehicleState.seatBeltPassenger,
                settingId = settingId,
                onClick = { LauncherDevVehicleState.toggleSeatBeltPassenger() },
            )
        }

        NEW_SETTING_SERVICE_SIM_KEY_BATTERY -> {
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_vs_sim_key_battery),
                description = descWithLocation(),
                active = LauncherDevVehicleState.keyBatteryLow,
                settingId = settingId,
                onClick = { LauncherDevVehicleState.toggleKeyBatteryLow() },
            )
        }

        NEW_SETTING_SERVICE_SIM_SPEED -> {
            val value = LauncherDevVehicleState.speedKmh
            NewSettingsSliderRow(
                label = stringResource(R.string.launcher_vs_sim_speed),
                value = value,
                valueText = "${value.roundToInt()} км/ч",
                valueRange = 0f..220f,
                description = descWithLocation(),
                settingId = settingId,
                onValueChange = { LauncherDevVehicleState.setSpeed(it) },
            )
        }

        NEW_SETTING_SERVICE_SIM_STEER -> {
            val value = LauncherDevVehicleState.steerAngleDeg
            NewSettingsSliderRow(
                label = stringResource(R.string.launcher_vs_sim_steer),
                value = value,
                valueText = "${value.roundToInt()}°",
                valueRange = -540f..540f,
                description = descWithLocation(),
                settingId = settingId,
                onValueChange = { LauncherDevVehicleState.setSteer(it) },
            )
        }

        NEW_SETTING_SERVICE_SIM_BATTERY -> {
            val value = LauncherDevVehicleState.batteryVoltageOverride ?: 12.6f
            val roundedTenths = (value * 10f).roundToInt() / 10f
            NewSettingsSliderRow(
                label = stringResource(R.string.launcher_vs_sim_battery),
                value = value,
                valueText = "$roundedTenths В",
                valueRange = 9f..16f,
                description = descWithLocation(),
                settingId = settingId,
                onValueChange = { LauncherDevVehicleState.setBatteryVoltage(it) },
            )
        }

        NEW_SETTING_SERVICE_SIM_GEAR -> {
            val currentGear = LauncherDevVehicleState.gearSlotOverride
            val options = buildList {
                add(
                    NewSettingsOption<Char?>(
                        value = null,
                        label = stringResource(R.string.new_settings_service_sim_gear_auto),
                    ),
                )
                SIM_GEAR_SLOTS.forEach { slot ->
                    add(NewSettingsOption<Char?>(value = slot, label = slot.toString()))
                }
            }
            NewSettingsOptionGroup(
                title = stringResource(R.string.launcher_vs_sim_gear),
                description = descWithLocation(),
                options = options,
                selectedValue = currentGear,
                singleRowSegmented = true,
                settingId = settingId,
                onSelect = { slot ->
                    LauncherDevVehicleState.setGearSlot(if (currentGear == slot) null else slot)
                },
            )
        }

        NEW_SETTING_SERVICE_SIM_ACC -> {
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_vs_sim_acc),
                description = descWithLocation(),
                active = LauncherDevVehicleState.adasCruiseActive,
                settingId = settingId,
                onClick = { LauncherDevVehicleState.toggleAdasCruise() },
            )
        }

        NEW_SETTING_SERVICE_SIM_ACC_FAULT -> {
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_vs_sim_acc_fault),
                description = descWithLocation(),
                active = LauncherDevVehicleState.adasAccFault,
                settingId = settingId,
                onClick = { LauncherDevVehicleState.toggleAdasAccFault() },
            )
        }

        NEW_SETTING_SERVICE_SIM_LDW_TRACKING -> {
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_vs_sim_ldw_tracking),
                description = descWithLocation(),
                active = LauncherDevVehicleState.adasLanesActive,
                settingId = settingId,
                onClick = { LauncherDevVehicleState.toggleAdasLanes() },
            )
        }

        NEW_SETTING_SERVICE_SIM_LANES -> {
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_vs_sim_lanes),
                description = descWithLocation(),
                active = LauncherDevVehicleState.adasLkaActive,
                settingId = settingId,
                onClick = { LauncherDevVehicleState.toggleAdasLka() },
            )
        }

        NEW_SETTING_SERVICE_SIM_LDW_WARNING -> {
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_vs_sim_ldw_warning),
                description = descWithLocation(),
                active = LauncherDevVehicleState.adasLdwWarning,
                settingId = settingId,
                onClick = { LauncherDevVehicleState.toggleAdasLdwWarning() },
            )
        }

        NEW_SETTING_SERVICE_SIM_BSD_LEFT -> {
            val level = LauncherDevVehicleState.adasBsdLeft
            val valueText = when (level) {
                LauncherRearThreatLevel.Off -> stringResource(R.string.launcher_vs_sim_threat_off)
                LauncherRearThreatLevel.Caution -> stringResource(R.string.launcher_vs_sim_threat_caution)
                LauncherRearThreatLevel.Alert -> stringResource(R.string.launcher_vs_sim_threat_alert)
            }
            NewSettingsValueRow(
                label = stringResource(R.string.launcher_vs_sim_bsd_left),
                value = valueText,
                description = descWithLocation(),
                accentValue = level != LauncherRearThreatLevel.Off,
                settingId = settingId,
                onClick = { LauncherDevVehicleState.cycleBsdLeft() },
            )
        }

        NEW_SETTING_SERVICE_SIM_BSD_RIGHT -> {
            val level = LauncherDevVehicleState.adasBsdRight
            val valueText = when (level) {
                LauncherRearThreatLevel.Off -> stringResource(R.string.launcher_vs_sim_threat_off)
                LauncherRearThreatLevel.Caution -> stringResource(R.string.launcher_vs_sim_threat_caution)
                LauncherRearThreatLevel.Alert -> stringResource(R.string.launcher_vs_sim_threat_alert)
            }
            NewSettingsValueRow(
                label = stringResource(R.string.launcher_vs_sim_bsd_right),
                value = valueText,
                description = descWithLocation(),
                accentValue = level != LauncherRearThreatLevel.Off,
                settingId = settingId,
                onClick = { LauncherDevVehicleState.cycleBsdRight() },
            )
        }

        NEW_SETTING_SERVICE_SIM_FRONT_OBJECT -> {
            val value = LauncherDevVehicleState.adasFrontObjectM
            NewSettingsSliderRow(
                label = stringResource(R.string.launcher_vs_sim_front_object),
                value = value,
                valueText = "${value.roundToInt()} м",
                valueRange = 0f..120f,
                description = descWithLocation(),
                settingId = settingId,
                onValueChange = { LauncherDevVehicleState.setAdasFrontObject(it) },
            )
        }

        NEW_SETTING_SERVICE_SIM_FRONT_OBJECT_TYPE -> {
            val selected = if (LauncherDevVehicleState.adasFrontObjectM >= 1f) {
                LauncherDevVehicleState.adasFrontObjectType
            } else {
                LauncherAdasFrontObjectType.None
            }
            val options = SIM_FRONT_OBJECT_TYPES.map { type ->
                NewSettingsOption(value = type, label = stringResource(type.labelRes))
            }
            NewSettingsOptionGroup(
                title = stringResource(R.string.launcher_vs_sim_front_object_type),
                description = descWithLocation(),
                options = options,
                selectedValue = selected,
                singleRowSegmented = false,
                settingId = settingId,
                onSelect = { type ->
                    LauncherDevVehicleState.selectAdasFrontObjectType(
                        if (selected == type) LauncherAdasFrontObjectType.None else type,
                    )
                },
            )
        }

        NEW_SETTING_SERVICE_SIM_PDC_FRONT -> {
            val value = LauncherDevVehicleState.pdcFrontGroupValue()
            NewSettingsSliderRow(
                label = stringResource(R.string.launcher_vs_sim_pdc_front),
                value = value,
                valueText = "${value.roundToInt()} см",
                valueRange = 0f..150f,
                description = descWithLocation(),
                settingId = settingId,
                onValueChange = { LauncherDevVehicleState.setPdcFrontGroup(it) },
            )
        }

        NEW_SETTING_SERVICE_SIM_PDC_REAR -> {
            val value = LauncherDevVehicleState.pdcRearGroupValue()
            NewSettingsSliderRow(
                label = stringResource(R.string.launcher_vs_sim_pdc_rear),
                value = value,
                valueText = "${value.roundToInt()} см",
                valueRange = 0f..150f,
                description = descWithLocation(),
                settingId = settingId,
                onValueChange = { LauncherDevVehicleState.setPdcRearGroup(it) },
            )
        }

        NEW_SETTING_SERVICE_SIM_LOW_BEAM -> {
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_vs_sim_low_beam),
                description = descWithLocation(),
                active = LauncherDevVehicleState.lowBeam,
                settingId = settingId,
                onClick = { LauncherDevVehicleState.toggleLowBeam() },
            )
        }

        NEW_SETTING_SERVICE_SIM_HIGH_BEAM -> {
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_vs_sim_high_beam),
                description = descWithLocation(),
                active = LauncherDevVehicleState.highBeam,
                settingId = settingId,
                onClick = { LauncherDevVehicleState.toggleHighBeam() },
            )
        }

        NEW_SETTING_SERVICE_SIM_TURN_LEFT -> {
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_vs_sim_turn_left),
                description = descWithLocation(),
                active = LauncherDevVehicleState.turnLeft,
                settingId = settingId,
                onClick = { LauncherDevVehicleState.toggleTurnLeft() },
            )
        }

        NEW_SETTING_SERVICE_SIM_TURN_RIGHT -> {
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_vs_sim_turn_right),
                description = descWithLocation(),
                active = LauncherDevVehicleState.turnRight,
                settingId = settingId,
                onClick = { LauncherDevVehicleState.toggleTurnRight() },
            )
        }

        NEW_SETTING_SERVICE_SIM_WIPER -> {
            val wiperLabelRes = when (LauncherDevVehicleState.wiperStatus) {
                1 -> R.string.new_settings_service_sim_wiper_auto
                2 -> R.string.new_settings_service_sim_wiper_low
                3 -> R.string.new_settings_service_sim_wiper_high
                else -> R.string.new_settings_service_sim_wiper_off
            }
            NewSettingsToggleRow(
                label = stringResource(wiperLabelRes),
                description = descWithLocation(),
                active = LauncherDevVehicleState.wiperStatus != null && LauncherDevVehicleState.wiperStatus != 0,
                settingId = settingId,
                onClick = { LauncherDevVehicleState.cycleWiperStatus() },
            )
        }

        NEW_SETTING_SERVICE_SIM_RAIN -> {
            val rainState = stringResource(
                if (LauncherDevVehicleState.rainDetected) R.string.new_settings_service_sim_rain_wet
                else R.string.new_settings_service_sim_rain_dry,
            )
            NewSettingsToggleRow(
                label = "${stringResource(R.string.new_settings_service_sim_rain_label)}: $rainState",
                description = descWithLocation(),
                active = LauncherDevVehicleState.rainDetected,
                settingId = settingId,
                onClick = {
                    LauncherDevVehicleState.simulateEnabled = true
                    LauncherDevVehicleState.rainDetected = !LauncherDevVehicleState.rainDetected
                },
            )
        }

        NEW_SETTING_SERVICE_SIM_TIRE_FL -> {
            NewSettingsSimulationTireSlider(
                label = stringResource(R.string.launcher_vs_sim_tire_fl),
                corner = LauncherWheelCorner.FL,
                description = descWithLocation(),
                settingId = settingId,
            )
        }

        NEW_SETTING_SERVICE_SIM_TIRE_FR -> {
            NewSettingsSimulationTireSlider(
                label = stringResource(R.string.launcher_vs_sim_tire_fr),
                corner = LauncherWheelCorner.FR,
                description = descWithLocation(),
                settingId = settingId,
            )
        }

        NEW_SETTING_SERVICE_SIM_TIRE_RL -> {
            NewSettingsSimulationTireSlider(
                label = stringResource(R.string.launcher_vs_sim_tire_rl),
                corner = LauncherWheelCorner.RL,
                description = descWithLocation(),
                settingId = settingId,
            )
        }

        NEW_SETTING_SERVICE_SIM_TIRE_RR -> {
            NewSettingsSimulationTireSlider(
                label = stringResource(R.string.launcher_vs_sim_tire_rr),
                corner = LauncherWheelCorner.RR,
                description = descWithLocation(),
                settingId = settingId,
            )
        }

        NEW_SETTING_SERVICE_SIM_RESET -> {
            NewSettingsActionButton(
                label = stringResource(R.string.launcher_vs_sim_reset),
                style = NewSettingsButtonStyle.Danger,
                settingId = settingId,
                onClick = { LauncherDevVehicleState.resetSimulation() },
            )
        }
    }
}

@Composable
private fun NewSettingsSimulationTireSlider(
    label: String,
    corner: LauncherWheelCorner,
    description: String?,
    settingId: String,
) {
    val value = LauncherDevVehicleState.tirePressureOverride[corner] ?: 2.4f
    val rounded = (value * 10f).roundToInt() / 10f
    NewSettingsSliderRow(
        label = label,
        value = value,
        valueText = "$rounded bar",
        valueRange = 0f..4.5f,
        description = description,
        settingId = settingId,
        onValueChange = { LauncherDevVehicleState.setTirePressure(corner, it) },
    )
}

/**
 * Third tab of the hidden Service category ("Служебное -> Старые настройки").
 */
@Composable
internal fun NewSettingsLegacySection(
    canViewModel: CanDataViewModel,
    tboxViewModel: TboxViewModel,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val carPaintRevision by LauncherAppConfigStore.carPaintRevisionFlow
        .collectAsStateWithLifecycle()
    val paintId = remember(context, carPaintRevision) {
        LauncherAppConfigStore.carPaintId(context)
    }
    var expandedSection by remember { mutableStateOf<VehicleSettingsSection?>(null) }

    LauncherVehicleSettingsContent(
        canViewModel = canViewModel,
        tboxViewModel = tboxViewModel,
        paintId = paintId,
        onPaintChanged = { id ->
            LauncherAppConfigStore.setCarPaintId(context, id)
        },
        expandedSection = expandedSection,
        onSectionToggle = { section ->
            expandedSection = if (expandedSection == section) null else section
        },
        scrollable = false,
        modifier = modifier.fillMaxWidth(),
    )
}
