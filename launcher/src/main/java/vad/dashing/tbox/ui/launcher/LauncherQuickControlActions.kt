package vad.dashing.tbox.ui.launcher

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.wifi.WifiManager
import android.provider.Settings
import android.widget.Toast
import vad.dashing.tbox.assistant.AssistantTrainingRecorder
import vad.dashing.tbox.assistant.LearnedAction
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import vad.dashing.tbox.CanDataRepository
import vad.dashing.tbox.DclLogRecorder
import vad.dashing.tbox.MIRROR_FOLD_SWITCH_VALUE_FOLD
import vad.dashing.tbox.MirrorFoldLastCommandStore
import vad.dashing.tbox.R
import vad.dashing.tbox.mbcan.HvacCustomMode
import vad.dashing.tbox.mbcan.MbCanBinaryState
import vad.dashing.tbox.mbcan.MbCanEngineFacade
import vad.dashing.tbox.mbcan.MbCanKnownVehiclePropertyId
import vad.dashing.tbox.mbcan.MbCanSeatModeState
import vad.dashing.tbox.mbcan.MbCanSignal
import vad.dashing.tbox.mbcan.MbCanSignalStateEngine
import vad.dashing.tbox.mbcan.UniversalCanRepository
import vad.dashing.tbox.phone.dialPhoneNumberOrRequestPermission
import vad.dashing.tbox.resolveDriveModeDisplayLabel
import vad.dashing.tbox.tbm.TbmRepositoryProvider
import vad.dashing.tbox.ui.HvacTempZone
import vad.dashing.tbox.ui.LIGHT_CONTROL_AUTO
import vad.dashing.tbox.ui.LIGHT_CONTROL_LOW_BEAM
import vad.dashing.tbox.ui.LIGHT_CONTROL_OFF
import vad.dashing.tbox.ui.LIGHT_CONTROL_POSITION
import vad.dashing.tbox.ui.LaunchableAppEntry
import vad.dashing.tbox.ui.LauncherAppIconLoader
import vad.dashing.tbox.ui.sendAdjustHvacTemperature
import vad.dashing.tbox.ui.sendCycleDriverUnlockMode
import vad.dashing.tbox.ui.sendCycleFcw
import vad.dashing.tbox.ui.sendCycleFrontSeatHeat
import vad.dashing.tbox.ui.sendCycleFrontSeatVent
import vad.dashing.tbox.ui.sendCycleHeadlightsSwitch
import vad.dashing.tbox.ui.sendCycleHomelightDelay
import vad.dashing.tbox.ui.sendCycleHvacCustomMode
import vad.dashing.tbox.ui.sendCycleHvacFanDirection
import vad.dashing.tbox.ui.sendCycleHvacFanSpeed
import vad.dashing.tbox.ui.sendCycleLasSensitivity
import vad.dashing.tbox.ui.sendOpenCloseTrunk
import vad.dashing.tbox.ui.sendSetMbCanProperty
import vad.dashing.tbox.ui.sendToggleAccAutobrake
import vad.dashing.tbox.ui.sendToggleAvh
import vad.dashing.tbox.ui.sendToggleDoorAutoLock
import vad.dashing.tbox.ui.sendToggleDoorIgnOffUnlock
import vad.dashing.tbox.ui.sendToggleEscOff
import vad.dashing.tbox.ui.sendToggleFrontWindscreenHeat
import vad.dashing.tbox.ui.sendToggleHdc
import vad.dashing.tbox.ui.sendToggleHvacAc
import vad.dashing.tbox.ui.sendToggleHvacAirRecirculation
import vad.dashing.tbox.ui.sendToggleHvacAuto
import vad.dashing.tbox.ui.sendToggleHvacDefrosterFront
import vad.dashing.tbox.ui.sendToggleHvacPm25
import vad.dashing.tbox.ui.sendToggleHvacPower
import vad.dashing.tbox.ui.sendToggleHvacSync
import vad.dashing.tbox.ui.sendToggleMbCanProperty
import vad.dashing.tbox.ui.sendToggleMirrorAutofold
import vad.dashing.tbox.ui.sendToggleMirrorFold
import vad.dashing.tbox.ui.sendToggleMirrorReverseTurn
import vad.dashing.tbox.ui.sendToggleParkingRadar
import vad.dashing.tbox.ui.sendToggleRearFogLight
import vad.dashing.tbox.ui.sendToggleRearWindowMirrorsDefrost
import vad.dashing.tbox.ui.sendToggleSteeringWheelHeat
import vad.dashing.tbox.ui.sendToggleWiperMaintenance
import kotlin.math.abs
import kotlin.math.roundToInt

internal val isOperatingWindowsFlow = MutableStateFlow(false)
internal val activeSeatMemorySlotFlow = MutableStateFlow<Int?>(null)

internal enum class QuickControlCategory(@param:StringRes val titleRes: Int) {
    VEHICLE(R.string.top_shade_category_vehicle),
    CLIMATE(R.string.top_shade_category_climate),
    SYSTEM(R.string.top_shade_category_system),
    PROFILES_AND_TRIPS(R.string.widget_builder_ctrl_cat_profiles_trips),
}

internal data class QuickControlCatalogItem(
    val actionKey: String,
    val category: QuickControlCategory,
    @param:StringRes val titleRes: Int,
    val iconResName: String? = null,
    val isSliderOrStepper: Boolean = false,
    val recommendedSpanX: Int = 1,
    val recommendedSpanY: Int = 1,
)

internal val QUICK_CONTROL_CATALOG: List<QuickControlCatalogItem> = listOf(
    // Vehicle & ADAS
    QuickControlCatalogItem("avm_camera", QuickControlCategory.VEHICLE, R.string.top_shade_tile_avm_camera, "ic_launcher_avm"),
    QuickControlCatalogItem("mirror_fold", QuickControlCategory.VEHICLE, R.string.top_shade_tile_mirror_fold, "ic_launcher_mirror"),
    QuickControlCatalogItem("headlights", QuickControlCategory.VEHICLE, R.string.top_shade_tile_headlights, "ic_headlights_auto"),
    QuickControlCatalogItem("trunk_door", QuickControlCategory.VEHICLE, R.string.top_shade_tile_trunk_door, "ic_launcher_trunk"),
    QuickControlCatalogItem("windows", QuickControlCategory.VEHICLE, R.string.top_shade_tile_windows, "ic_widget_side_window"),
    QuickControlCatalogItem("acc", QuickControlCategory.VEHICLE, R.string.top_shade_tile_acc, "ic_launcher_cruise"),
    QuickControlCatalogItem("ngp", QuickControlCategory.VEHICLE, R.string.top_shade_tile_ngp, "ic_adas_steering_wheel"),
    QuickControlCatalogItem("adas_dist", QuickControlCategory.VEHICLE, R.string.top_shade_tile_adas_dist),
    QuickControlCatalogItem("smart_acc", QuickControlCategory.VEHICLE, R.string.top_shade_tile_smart_acc),
    QuickControlCatalogItem("ldw", QuickControlCategory.VEHICLE, R.string.top_shade_tile_ldw, "ic_adas_lka"),
    QuickControlCatalogItem("lka", QuickControlCategory.VEHICLE, R.string.top_shade_tile_lka, "ic_adas_lka"),
    QuickControlCatalogItem("fcw", QuickControlCategory.VEHICLE, R.string.top_shade_tile_fcw, "ic_fcw_arcs"),
    QuickControlCatalogItem("bsd", QuickControlCategory.VEHICLE, R.string.top_shade_tile_bsd, "ic_bsd_blindspot"),
    QuickControlCatalogItem("dow", QuickControlCategory.VEHICLE, R.string.top_shade_tile_dow, "ic_dow_door"),
    QuickControlCatalogItem("parking_radar", QuickControlCategory.VEHICLE, R.string.top_shade_tile_parking_radar, "ic_widget_parking_radar"),
    QuickControlCatalogItem("esc_off", QuickControlCategory.VEHICLE, R.string.top_shade_tile_esc_off, "ic_esp_icon"),
    QuickControlCatalogItem("hdc", QuickControlCategory.VEHICLE, R.string.top_shade_tile_hdc, "ic_launcher_hdc"),
    QuickControlCatalogItem("avh", QuickControlCategory.VEHICLE, R.string.top_shade_tile_avh, "ic_hold_brake"),
    QuickControlCatalogItem("hma", QuickControlCategory.VEHICLE, R.string.top_shade_tile_hma, "ic_high_beam_auto"),
    QuickControlCatalogItem("rear_fog", QuickControlCategory.VEHICLE, R.string.top_shade_tile_rear_fog, "ic_launcher_rear_fog"),
    QuickControlCatalogItem("wiper_maintenance", QuickControlCategory.VEHICLE, R.string.top_shade_tile_wiper_maintenance, "ic_wiper"),
    QuickControlCatalogItem("wiper_sensitivity", QuickControlCategory.VEHICLE, R.string.top_shade_tile_wiper_sensitivity, "ic_windshield"),
    QuickControlCatalogItem("drive_mode", QuickControlCategory.VEHICLE, R.string.top_shade_tile_drive_mode),
    QuickControlCatalogItem("acc_autobrake", QuickControlCategory.VEHICLE, R.string.top_shade_tile_acc_autobrake),
    QuickControlCatalogItem("las", QuickControlCategory.VEHICLE, R.string.top_shade_tile_las),
    QuickControlCatalogItem("door_autolock", QuickControlCategory.VEHICLE, R.string.top_shade_tile_door_autolock),
    QuickControlCatalogItem("door_ignoff_unlock", QuickControlCategory.VEHICLE, R.string.top_shade_tile_door_ignoff_unlock),
    QuickControlCatalogItem("mirror_autofold", QuickControlCategory.VEHICLE, R.string.top_shade_tile_mirror_autofold),
    QuickControlCatalogItem("mirror_reverse_turn", QuickControlCategory.VEHICLE, R.string.top_shade_tile_mirror_reverse_turn),
    QuickControlCatalogItem("welcome_lamp", QuickControlCategory.VEHICLE, R.string.top_shade_tile_welcome_lamp),
    QuickControlCatalogItem("wireless_charging", QuickControlCategory.VEHICLE, R.string.top_shade_tile_wireless_charging),
    QuickControlCatalogItem("car_wash_mode", QuickControlCategory.VEHICLE, R.string.top_shade_tile_car_wash_mode),
    QuickControlCatalogItem("welcome_seat", QuickControlCategory.VEHICLE, R.string.top_shade_tile_welcome_seat),
    QuickControlCatalogItem("window_autoclose", QuickControlCategory.VEHICLE, R.string.top_shade_tile_window_autoclose),
    QuickControlCatalogItem("homelight_delay", QuickControlCategory.VEHICLE, R.string.top_shade_tile_homelight_delay),
    QuickControlCatalogItem("driver_unlock_mode", QuickControlCategory.VEHICLE, R.string.top_shade_tile_driver_unlock_mode),

    // Climate & Seats Comfort
    QuickControlCatalogItem("hvac_power", QuickControlCategory.CLIMATE, R.string.top_shade_tile_hvac_power, "ic_widget_hvac_power"),
    QuickControlCatalogItem("hvac_ac", QuickControlCategory.CLIMATE, R.string.top_shade_tile_hvac_ac, "ic_widget_hvac_ac"),
    QuickControlCatalogItem("hvac_custom_mode", QuickControlCategory.CLIMATE, R.string.top_shade_tile_hvac_custom_mode, "ic_widget_hvac_custom_mode"),
    QuickControlCatalogItem("hvac_auto", QuickControlCategory.CLIMATE, R.string.top_shade_tile_hvac_auto),
    QuickControlCatalogItem("hvac_sync", QuickControlCategory.CLIMATE, R.string.top_shade_tile_hvac_sync),
    QuickControlCatalogItem("temp_driver", QuickControlCategory.CLIMATE, R.string.top_shade_tile_temp_driver, isSliderOrStepper = true, recommendedSpanX = 2),
    QuickControlCatalogItem("temp_pass", QuickControlCategory.CLIMATE, R.string.top_shade_tile_temp_pass, isSliderOrStepper = true, recommendedSpanX = 2),
    QuickControlCatalogItem("hvac_heater_level", QuickControlCategory.CLIMATE, R.string.top_shade_tile_hvac_heater_level, isSliderOrStepper = true, recommendedSpanX = 2),
    QuickControlCatalogItem("hvac_pm25", QuickControlCategory.CLIMATE, R.string.top_shade_tile_hvac_pm25, "ic_widget_pm25_on"),
    QuickControlCatalogItem("hvac_fan_speed", QuickControlCategory.CLIMATE, R.string.top_shade_tile_hvac_fan_speed, "ic_widget_fan"),
    QuickControlCatalogItem("hvac_fan_direction", QuickControlCategory.CLIMATE, R.string.top_shade_tile_hvac_fan_direction, "ic_widget_fan_face_feet"),
    QuickControlCatalogItem("seat_heat_left", QuickControlCategory.CLIMATE, R.string.top_shade_tile_seat_heat_left, "ic_widget_seat_heat_left"),
    QuickControlCatalogItem("seat_vent_left", QuickControlCategory.CLIMATE, R.string.top_shade_tile_seat_vent_left, "ic_widget_seat_vent_left"),
    QuickControlCatalogItem("seat_heat_right", QuickControlCategory.CLIMATE, R.string.top_shade_tile_seat_heat_right, "ic_widget_seat_heat_right"),
    QuickControlCatalogItem("seat_vent_right", QuickControlCategory.CLIMATE, R.string.top_shade_tile_seat_vent_right, "ic_widget_seat_vent_right"),
    QuickControlCatalogItem("seat_heat_rear_left", QuickControlCategory.CLIMATE, R.string.top_shade_tile_seat_heat_rear_left, "ic_widget_seat_heat_left"),
    QuickControlCatalogItem("seat_heat_rear_right", QuickControlCategory.CLIMATE, R.string.top_shade_tile_seat_heat_rear_right, "ic_widget_seat_heat_right"),
    QuickControlCatalogItem("hvac_recirc", QuickControlCategory.CLIMATE, R.string.top_shade_tile_hvac_recirc, "ic_widget_hvac_recirc_on"),
    QuickControlCatalogItem("steering_heat", QuickControlCategory.CLIMATE, R.string.top_shade_tile_steering_heat, "ic_widget_steering_wheel_heat"),
    QuickControlCatalogItem("windscreen_heat", QuickControlCategory.CLIMATE, R.string.top_shade_tile_windscreen_heat, "ic_widget_front_windscreen_heat"),
    QuickControlCatalogItem("front_defrost", QuickControlCategory.CLIMATE, R.string.top_shade_tile_front_defrost, "ic_widget_hvac_defroster_front"),
    QuickControlCatalogItem("rear_defrost", QuickControlCategory.CLIMATE, R.string.top_shade_tile_rear_defrost, "ic_widget_rear_window_mirrors_defrost"),

    // System
    QuickControlCatalogItem("brightness", QuickControlCategory.SYSTEM, R.string.top_shade_tile_brightness, isSliderOrStepper = true, recommendedSpanX = 2),
    QuickControlCatalogItem("vol_media", QuickControlCategory.SYSTEM, R.string.top_shade_tile_vol_media, isSliderOrStepper = true, recommendedSpanX = 2),
    QuickControlCatalogItem("vol_phone", QuickControlCategory.SYSTEM, R.string.top_shade_tile_vol_phone, isSliderOrStepper = true, recommendedSpanX = 2),
    QuickControlCatalogItem("vol_navi", QuickControlCategory.SYSTEM, R.string.top_shade_tile_vol_navi, isSliderOrStepper = true, recommendedSpanX = 2),
    QuickControlCatalogItem("vol_voice", QuickControlCategory.SYSTEM, R.string.top_shade_tile_vol_voice, isSliderOrStepper = true, recommendedSpanX = 2),
    QuickControlCatalogItem("headrest_speaker", QuickControlCategory.SYSTEM, R.string.top_shade_tile_headrest_speaker),
    QuickControlCatalogItem("dcl_log", QuickControlCategory.SYSTEM, R.string.top_shade_tile_dcl_log, "menu_icon_log"),
    QuickControlCatalogItem("radio_app", QuickControlCategory.SYSTEM, R.string.top_shade_tile_radio_app, "radio_vtkb246z55e9"),
    QuickControlCatalogItem("car_dialer", QuickControlCategory.SYSTEM, R.string.top_shade_tile_car_dialer, "ic_widget_phone"),
    QuickControlCatalogItem("theme", QuickControlCategory.SYSTEM, R.string.top_shade_tile_theme, "ic_widget_theme"),
    QuickControlCatalogItem("wifi", QuickControlCategory.SYSTEM, R.string.top_shade_tile_wifi, "ic_widget_wifi"),
    QuickControlCatalogItem("screen_off", QuickControlCategory.SYSTEM, R.string.top_shade_tile_screen_off, "ic_widget_screen_off"),
    QuickControlCatalogItem("reboot_hu", QuickControlCategory.SYSTEM, R.string.top_shade_tile_reboot_hu, "ic_widget_reboot"),
    QuickControlCatalogItem("open_vehicle_status", QuickControlCategory.SYSTEM, R.string.widget_action_open_vehicle_status, "ic_widget_settings_car"),
    QuickControlCatalogItem("open_vehicle_settings", QuickControlCategory.SYSTEM, R.string.widget_action_open_vehicle_settings, "ic_settings_sliders"),

    // Profiles, Seat Memory & Trips
    QuickControlCatalogItem("seat_memory_1", QuickControlCategory.PROFILES_AND_TRIPS, R.string.top_shade_tile_seat_memory_1, "ic_seat_memory_drv1"),
    QuickControlCatalogItem("seat_memory_2", QuickControlCategory.PROFILES_AND_TRIPS, R.string.top_shade_tile_seat_memory_2, "ic_seat_memory_drv2"),
    QuickControlCatalogItem("seat_memory_3", QuickControlCategory.PROFILES_AND_TRIPS, R.string.top_shade_tile_seat_memory_3, "ic_seat_memory_drv3"),
    QuickControlCatalogItem("seat_memory_4", QuickControlCategory.PROFILES_AND_TRIPS, R.string.top_shade_tile_seat_memory_4, "ic_seat_memory_profile"),
    QuickControlCatalogItem("seat_memory_5", QuickControlCategory.PROFILES_AND_TRIPS, R.string.top_shade_tile_seat_memory_5, "ic_seat_memory_profile"),
    QuickControlCatalogItem("seat_memory_6", QuickControlCategory.PROFILES_AND_TRIPS, R.string.top_shade_tile_seat_memory_6, "ic_seat_memory_profile"),
    QuickControlCatalogItem("seat_adjust", QuickControlCategory.PROFILES_AND_TRIPS, R.string.top_shade_tile_seat_adjust, "ic_seat_memory_btn"),
    QuickControlCatalogItem("passenger_seat_adjust", QuickControlCategory.PROFILES_AND_TRIPS, R.string.top_shade_tile_passenger_seat_adjust, "ic_seat_memory_btn"),
    QuickControlCatalogItem("seat_mirror_settings", QuickControlCategory.PROFILES_AND_TRIPS, R.string.top_shade_tile_seat_mirror_settings, "ic_settings_sliders"),
    QuickControlCatalogItem("drv_profile_1", QuickControlCategory.PROFILES_AND_TRIPS, R.string.new_settings_sub_profile_1, "ic_seat_memory_profile"),
    QuickControlCatalogItem("drv_profile_2", QuickControlCategory.PROFILES_AND_TRIPS, R.string.new_settings_sub_profile_2, "ic_seat_memory_profile"),
    QuickControlCatalogItem("drv_profile_3", QuickControlCategory.PROFILES_AND_TRIPS, R.string.new_settings_sub_profile_3, "ic_seat_memory_profile"),
    QuickControlCatalogItem("drv_profile_4", QuickControlCategory.PROFILES_AND_TRIPS, R.string.new_settings_sub_profile_4, "ic_seat_memory_profile"),
    QuickControlCatalogItem("drv_profile_5", QuickControlCategory.PROFILES_AND_TRIPS, R.string.new_settings_sub_profile_5, "ic_seat_memory_profile"),
    QuickControlCatalogItem("drv_profile_6", QuickControlCategory.PROFILES_AND_TRIPS, R.string.new_settings_sub_profile_6, "ic_seat_memory_profile"),
    QuickControlCatalogItem("reset_trip_auto", QuickControlCategory.PROFILES_AND_TRIPS, R.string.widget_action_reset_trip_auto),
    QuickControlCatalogItem("reset_trip_manual", QuickControlCategory.PROFILES_AND_TRIPS, R.string.widget_action_reset_trip_manual),
    QuickControlCatalogItem("reset_avg_fuel", QuickControlCategory.PROFILES_AND_TRIPS, R.string.widget_action_reset_avg_fuel),
)

@StringRes
internal fun quickControlTitleRes(actionKey: String): Int? =
    QUICK_CONTROL_CATALOG.firstOrNull { it.actionKey == actionKey }?.titleRes
        ?: topShadeTileTitleResource(actionKey)

internal fun quickControlDisplayTitle(context: Context, actionKey: String, customLabel: String = ""): String {
    if (customLabel.isNotBlank()) return customLabel
    quickControlTitleRes(actionKey)?.let { return context.getString(it) }
    if (actionKey.startsWith("tbm_auto:")) {
        return actionKey.removePrefix("tbm_auto:").substringAfter(':', "").ifBlank { "TBM" }
    }
    if (actionKey.startsWith("app:")) {
        val pkg = actionKey.removePrefix("app:")
        return runCatching {
            val pm = context.packageManager
            val info = pm.getApplicationInfo(pkg, 0)
            pm.getApplicationLabel(info).toString()
        }.getOrDefault(pkg.substringAfterLast('.'))
    }
    if (actionKey.startsWith("split:")) {
        val presetId = actionKey.removePrefix("split:")
        return LauncherSplitPresetStore.loadPresets(context).firstOrNull { it.id == presetId }?.name
            ?.ifBlank { null }
            ?: "Split"
    }
    destinationPresetIdFromActionKey(actionKey)?.let { presetId ->
        return LauncherDestinationPresetStore.getPreset(context, presetId)?.title
            ?: context.getString(R.string.new_settings_sub_contacts_destinations)
    }
    phonePresetIdFromActionKey(actionKey)?.let { presetId ->
        return LauncherPhonePresetStore.getPreset(context, presetId)?.name
            ?: context.getString(R.string.contacts_phone_default_name)
    }
    return actionKey
}

internal fun quickControlRequiredCanSignals(actionKey: String): Set<MbCanSignal> = when (actionKey) {
    "seat_heat_left", "seat_vent_left" -> setOf(MbCanSignal.FrontLeftSeatMode)
    "seat_heat_right", "seat_vent_right" -> setOf(MbCanSignal.FrontRightSeatMode)
    "seat_heat_rear_left" -> setOf(MbCanSignal.RearLeftSeatMode)
    "seat_heat_rear_right" -> setOf(MbCanSignal.RearRightSeatMode)
    "steering_heat" -> setOf(MbCanSignal.SteeringWheelHeat)
    "windscreen_heat" -> setOf(MbCanSignal.FrontWindscreenHeat)
    "rear_defrost" -> setOf(MbCanSignal.HvacDefroster)
    "hvac_auto" -> setOf(MbCanSignal.HvacAutoState)
    "hvac_recirc", "recirc" -> setOf(MbCanSignal.HvacAirRecirculation)
    "hvac_power", "hvac_ac", "hvac_fan_speed", "hvac_fan_direction" -> setOf(
        MbCanSignal.HvacAcPower,
        MbCanSignal.HvacCustomMode,
    )
    "hvac_custom_mode" -> setOf(MbCanSignal.HvacCustomMode)
    "hvac_sync" -> setOf(MbCanSignal.HvacSync)
    "hvac_pm25" -> setOf(MbCanSignal.HvacPm25)
    "front_defrost" -> setOf(MbCanSignal.HvacDefrosterFront)
    "wiper_maintenance" -> setOf(MbCanSignal.WiperMaintenance)
    "ngp" -> setOf(MbCanSignal.TjaIca)
    "drive_mode",
    "ldw", "lka", "fcw", "hma", "headlights", "mirror_fold", "esc_off", "bsd", "dow",
    "parking_radar", "hdc", "avh", "rear_fog", "wiper_sensitivity", "acc_autobrake",
    "door_autolock", "door_ignoff_unlock", "mirror_autofold", "mirror_reverse_turn",
    "welcome_lamp", "wireless_charging", "car_wash_mode", "welcome_seat",
    "window_autoclose", "las", "homelight_delay", "driver_unlock_mode" -> setOf(
        MbCanSignal.CarSettingsVehicleParams,
    )
    else -> emptySet()
}

internal fun recallSeatMemorySlot(context: Context, slot: Int, scope: CoroutineScope) {
    if (AssistantTrainingRecorder.isRecording) {
        AssistantTrainingRecorder.record(LearnedAction.SeatMemory(slot))
    }
    activeSeatMemorySlotFlow.value = slot
    Toast.makeText(context, context.getString(R.string.top_shade_seat_memory_toast, slot), Toast.LENGTH_SHORT).show()
    scope.launch(Dispatchers.IO) {
        applySeatMemoryProfile(slot)
        delay(1500L)
        activeSeatMemorySlotFlow.value = null
    }
}

internal fun applyDriverProfileQuick(context: Context, profileIndex: Int, scope: CoroutineScope) {
    val profiles = LauncherProfilesStore.loadProfiles(context)
    val profile = profiles.firstOrNull { it.index == profileIndex } ?: return
    val name = resolveProfileFullName(context, profile.fullName, profileIndex)
    LauncherProfileSwitchCoordinator.requestApplyProfile(
        context = context,
        profile = profile,
        displayName = name,
    )
}

internal fun triggerSequentialWindows(targetPercent: Int, scope: CoroutineScope) {
    scope.launch(Dispatchers.IO) {
        isOperatingWindowsFlow.value = true
        try {
            sendSequentialWindowCommands(targetPercent)
        } finally {
            isOperatingWindowsFlow.value = false
        }
    }
}

internal data class ResolvedQuickControlState(
    val isActive: Boolean = false,
    val activeColor: Color = LauncherColors.AccentBlue,
    val seatMode: MbCanSeatModeState = MbCanSeatModeState.Unknown,
    val headrestMode: Int = 3,
    val hvacFanSpeed: Int = 0,
    val hvacFanDirection: Int = MbCanKnownVehiclePropertyId.HVAC_FAN_DIRECTION_FOOT,
    val isRecircOn: Boolean = false,
    val isPm25On: Boolean = false,
    val hvacCustomMode: HvacCustomMode? = null,
    val temp: Float? = null,
    val vehicleControls: LauncherVehicleControlSnapshot = LauncherVehicleControlSnapshot(),
    val adas: LauncherAdasState = LauncherAdasState(),
    val tboxCruise: UInt? = null,
    val driveModeText: String = "",
)

@Composable
internal fun rememberResolvedQuickControlState(
    actionKey: String,
    context: Context,
): ResolvedQuickControlState {
    return when (actionKey) {
        "brightness", "vol_media", "vol_phone", "vol_navi", "vol_voice",
        "seat_adjust", "passenger_seat_adjust", "seat_mirror_settings", "dcl_log", "car_dialer",
        "radio_app", "screen_off", "reboot_hu", "avm_camera",
        "reset_trip_auto", "reset_trip_manual", "reset_avg_fuel",
        "open_vehicle_status", "open_vehicle_settings" -> ResolvedQuickControlState()

        "theme" -> ResolvedQuickControlState(isActive = LauncherThemeState.darkTheme)
        "wifi" -> {
            val enabled = remember(context) {
                (context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager)?.isWifiEnabled == true
            }
            ResolvedQuickControlState(isActive = enabled)
        }
        "headrest_speaker" -> {
            val headrestMode by PlatformAudioRepository.headrestMode.collectAsStateWithLifecycle()
            ResolvedQuickControlState(isActive = headrestMode != 3, headrestMode = headrestMode)
        }
        "seat_heat_left" -> {
            val mode by UniversalCanRepository.frontLeftSeatModeState.collectAsStateWithLifecycle()
            ResolvedQuickControlState(
                isActive = mode is MbCanSeatModeState.Heat && (mode as MbCanSeatModeState.Heat).level > 0,
                activeColor = SeatHeatOnColor,
                seatMode = mode,
            )
        }
        "seat_vent_left" -> {
            val mode by UniversalCanRepository.frontLeftSeatModeState.collectAsStateWithLifecycle()
            ResolvedQuickControlState(
                isActive = mode is MbCanSeatModeState.Vent && (mode as MbCanSeatModeState.Vent).level > 0,
                activeColor = HvacOnColor,
                seatMode = mode,
            )
        }
        "seat_heat_right" -> {
            val mode by UniversalCanRepository.frontRightSeatModeState.collectAsStateWithLifecycle()
            ResolvedQuickControlState(
                isActive = mode is MbCanSeatModeState.Heat && (mode as MbCanSeatModeState.Heat).level > 0,
                activeColor = SeatHeatOnColor,
                seatMode = mode,
            )
        }
        "seat_vent_right" -> {
            val mode by UniversalCanRepository.frontRightSeatModeState.collectAsStateWithLifecycle()
            ResolvedQuickControlState(
                isActive = mode is MbCanSeatModeState.Vent && (mode as MbCanSeatModeState.Vent).level > 0,
                activeColor = HvacOnColor,
                seatMode = mode,
            )
        }
        "seat_heat_rear_left" -> {
            val mode by UniversalCanRepository.rearLeftSeatModeState.collectAsStateWithLifecycle()
            ResolvedQuickControlState(
                isActive = mode is MbCanSeatModeState.Heat && (mode as MbCanSeatModeState.Heat).level > 0,
                activeColor = SeatHeatOnColor,
                seatMode = mode,
            )
        }
        "seat_heat_rear_right" -> {
            val mode by UniversalCanRepository.rearRightSeatModeState.collectAsStateWithLifecycle()
            ResolvedQuickControlState(
                isActive = mode is MbCanSeatModeState.Heat && (mode as MbCanSeatModeState.Heat).level > 0,
                activeColor = SeatHeatOnColor,
                seatMode = mode,
            )
        }
        "steering_heat" -> {
            val state by UniversalCanRepository.steeringWheelHeatState.collectAsStateWithLifecycle()
            ResolvedQuickControlState(isActive = state is MbCanBinaryState.On, activeColor = SeatHeatOnColor)
        }
        "windscreen_heat" -> {
            val state by UniversalCanRepository.frontWindscreenHeatState.collectAsStateWithLifecycle()
            ResolvedQuickControlState(isActive = state is MbCanBinaryState.On, activeColor = SeatHeatOnColor)
        }
        "rear_defrost" -> {
            val state by UniversalCanRepository.hvacDefrosterState.collectAsStateWithLifecycle()
            ResolvedQuickControlState(isActive = state is MbCanBinaryState.On, activeColor = SeatHeatOnColor)
        }
        "hvac_auto" -> {
            val state by UniversalCanRepository.hvacAutoState.collectAsStateWithLifecycle()
            ResolvedQuickControlState(isActive = state is MbCanBinaryState.On, activeColor = HvacOnColor)
        }
        "hvac_recirc", "recirc" -> {
            val state by UniversalCanRepository.hvacAirRecirculationState.collectAsStateWithLifecycle()
            val isOn = state is MbCanBinaryState.On
            ResolvedQuickControlState(isActive = isOn, activeColor = HvacOnColor, isRecircOn = isOn)
        }
        "hvac_power" -> {
            val hvacPower by UniversalCanRepository.hvacAcPowerState.collectAsStateWithLifecycle()
            val hvacFanSpeed by UniversalCanRepository.hvacFanSpeedRawState.collectAsStateWithLifecycle()
            ResolvedQuickControlState(
                isActive = hvacPower is MbCanBinaryState.On || hvacFanSpeed > 0,
                activeColor = HvacOnColor,
            )
        }
        "hvac_ac" -> {
            val hvacAc by UniversalCanRepository.hvacAcPowerState.collectAsStateWithLifecycle()
            ResolvedQuickControlState(isActive = hvacAc is MbCanBinaryState.On, activeColor = HvacOnColor)
        }
        "hvac_custom_mode" -> {
            val customMode by UniversalCanRepository.hvacCustomMode.collectAsStateWithLifecycle()
            val color = when (customMode) {
                HvacCustomMode.Eco -> Color(0xFF22C55E)
                HvacCustomMode.Comfort -> HvacOnColor
                HvacCustomMode.Strong -> SeatHeatOnColor
                null -> LauncherColors.AccentBlue
            }
            ResolvedQuickControlState(
                isActive = customMode != null,
                activeColor = color,
                hvacCustomMode = customMode,
            )
        }
        "hvac_sync" -> {
            val hvacSync by UniversalCanRepository.hvacSyncState.collectAsStateWithLifecycle()
            val driverTemp by CanDataRepository.climateSetTemperature1.collectAsStateWithLifecycle()
            val passTemp by CanDataRepository.climateSetTemperature2.collectAsStateWithLifecycle()
            val isSyncOn = hvacSync is MbCanBinaryState.On || (
                hvacSync !is MbCanBinaryState.Off &&
                    driverTemp != null &&
                    passTemp != null &&
                    abs(driverTemp!! - passTemp!!) < 0.1f
                )
            ResolvedQuickControlState(isActive = isSyncOn, activeColor = HvacOnColor)
        }
        "hvac_pm25" -> {
            val hvacPm25 by UniversalCanRepository.hvacPm25State.collectAsStateWithLifecycle()
            val isOn = hvacPm25 is MbCanBinaryState.On
            ResolvedQuickControlState(isActive = isOn, activeColor = Color(0xFF22C55E), isPm25On = isOn)
        }
        "hvac_fan_speed" -> {
            val hvacFanSpeed by UniversalCanRepository.hvacFanSpeedRawState.collectAsStateWithLifecycle()
            val hvacAc by UniversalCanRepository.hvacAcPowerState.collectAsStateWithLifecycle()
            ResolvedQuickControlState(
                isActive = hvacFanSpeed > 0,
                activeColor = if (hvacAc is MbCanBinaryState.On) HvacOnColor else SeatHeatOnColor,
                hvacFanSpeed = hvacFanSpeed,
            )
        }
        "hvac_fan_direction" -> {
            val dir by UniversalCanRepository.hvacFanDirectionRawState.collectAsStateWithLifecycle()
            val speedRaw by UniversalCanRepository.hvacFanSpeedRawState.collectAsStateWithLifecycle()
            ResolvedQuickControlState(
                isActive = MbCanSignalStateEngine.isHvacFanDirectionActive(speedRaw, dir),
                activeColor = HvacOnColor,
                hvacFanDirection = dir ?: MbCanKnownVehiclePropertyId.HVAC_FAN_DIRECTION_FOOT,
            )
        }
        "front_defrost" -> {
            val hvacDefrost by UniversalCanRepository.hvacDefrosterFrontState.collectAsStateWithLifecycle()
            ResolvedQuickControlState(isActive = hvacDefrost is MbCanBinaryState.On, activeColor = HvacOnColor)
        }
        "temp_driver", "hvac_heater_level" -> {
            val driverTemp by CanDataRepository.climateSetTemperature1.collectAsStateWithLifecycle()
            ResolvedQuickControlState(temp = driverTemp)
        }
        "temp_pass" -> {
            val passTemp by CanDataRepository.climateSetTemperature2.collectAsStateWithLifecycle()
            ResolvedQuickControlState(temp = passTemp)
        }
        "trunk_door" -> {
            val vehicleBody by LauncherVehicleBodyRepository.state.collectAsStateWithLifecycle()
            ResolvedQuickControlState(isActive = vehicleBody.tailgateOpen)
        }
        "windows" -> {
            val isOperatingWindows by isOperatingWindowsFlow.collectAsStateWithLifecycle()
            ResolvedQuickControlState(isActive = isOperatingWindows, activeColor = Color(0xFF10B981))
        }
        "seat_memory_1", "seat_memory_2", "seat_memory_3",
        "seat_memory_4", "seat_memory_5", "seat_memory_6" -> {
            val activeSlot by activeSeatMemorySlotFlow.collectAsStateWithLifecycle()
            val slotNum = actionKey.removePrefix("seat_memory_").toIntOrNull()
            ResolvedQuickControlState(isActive = activeSlot == slotNum, activeColor = Color(0xFF10B981))
        }
        "drv_profile_1", "drv_profile_2", "drv_profile_3",
        "drv_profile_4", "drv_profile_5", "drv_profile_6" -> {
            val activeProfile = rememberActiveLauncherProfileIndex()
            val profileNum = actionKey.removePrefix("drv_profile_").toIntOrNull()
            ResolvedQuickControlState(isActive = activeProfile == profileNum, activeColor = Color(0xFF10B981))
        }
        "wiper_maintenance" -> {
            val wiperMaintenance by UniversalCanRepository.wiperMaintenanceState.collectAsStateWithLifecycle()
            ResolvedQuickControlState(
                isActive = wiperMaintenance is MbCanBinaryState.On,
                activeColor = LauncherColors.AccentCyan,
            )
        }
        "drive_mode" -> {
            val driveModeRaw by UniversalCanRepository.carSettingsDriveMode.collectAsStateWithLifecycle()
            val driveModeWetRaw by UniversalCanRepository.carSettingsDriveMode6dctWet.collectAsStateWithLifecycle()
            val gearBoxDriveMode by CanDataRepository.gearBoxDriveMode.collectAsStateWithLifecycle()
            val is6Dct by CanDataRepository.is6DctGearbox.collectAsStateWithLifecycle()
            val resolvedDriveMode = remember(driveModeRaw, driveModeWetRaw, gearBoxDriveMode, is6Dct) {
                resolveDriveModeDisplayLabel(driveModeRaw, driveModeWetRaw, gearBoxDriveMode, is6Dct).uppercase()
            }
            val color = when (resolvedDriveMode) {
                "ECO" -> Color(0xFF10B981)
                "SPT", "SPORT" -> Color(0xFFEF4444)
                "SNOW", "СНЕГ" -> Color(0xFF38BDF8)
                else -> Color(0xFF3B82F6)
            }
            ResolvedQuickControlState(isActive = true, activeColor = color, driveModeText = resolvedDriveMode)
        }
        "acc" -> {
            val adasLive by LauncherAdasRepository.state.collectAsStateWithLifecycle()
            val adas = LauncherDevVehicleState.adasStateOrNull() ?: adasLive
            val tboxCruise by CanDataRepository.cruiseSetSpeed.collectAsStateWithLifecycle()
            val accActive = adas.accActive || (tboxCruise ?: 0u) > 0u
            val accStandby = adas.accStandby
            ResolvedQuickControlState(
                isActive = accActive || accStandby,
                activeColor = if (accActive) Color(0xFF10B981) else Color(0xFF38BDF8),
                adas = adas,
                tboxCruise = tboxCruise,
            )
        }
        "ngp" -> {
            val adasLive by LauncherAdasRepository.state.collectAsStateWithLifecycle()
            val adas = LauncherDevVehicleState.adasStateOrNull() ?: adasLive
            val tjaIcaState by UniversalCanRepository.tjaIcaState.collectAsStateWithLifecycle()
            val ngpActive = adas.tja == LauncherAdasAssistIcon.Active
            val ngpStandby = tjaIcaState is MbCanBinaryState.On || adas.tja == LauncherAdasAssistIcon.Dark
            val ngpUnavailable = tjaIcaState is MbCanBinaryState.Unavailable
            val color = when {
                ngpUnavailable -> Color(0xFFEF4444)
                ngpActive -> Color(0xFF10B981)
                else -> Color(0xFF38BDF8)
            }
            ResolvedQuickControlState(
                isActive = ngpActive || ngpStandby || ngpUnavailable,
                activeColor = color,
                adas = adas,
            )
        }
        "adas_dist" -> {
            val adasLive by LauncherAdasRepository.state.collectAsStateWithLifecycle()
            val adas = LauncherDevVehicleState.adasStateOrNull() ?: adasLive
            ResolvedQuickControlState(
                isActive = true,
                activeColor = LauncherColors.AccentCyan,
                adas = adas,
            )
        }
        "smart_acc" -> {
            val adasLive by LauncherAdasRepository.state.collectAsStateWithLifecycle()
            val adas = LauncherDevVehicleState.adasStateOrNull() ?: adasLive
            val isSmartActive by LauncherCruisePresetController.isSmartSpeedLimitActive.collectAsStateWithLifecycle()
            val cruiseState by LauncherCruisePresetController.accCruiseState.collectAsStateWithLifecycle()
            ResolvedQuickControlState(
                isActive = isSmartActive && (cruiseState == AccCruiseState.Active || cruiseState == AccCruiseState.Override),
                activeColor = Color(0xFF10B981),
                adas = adas,
            )
        }
        "ldw", "lka", "fcw", "hma" -> {
            val vehicleControls = rememberLauncherVehicleControlSnapshot(enabled = true)
            val adasLive by LauncherAdasRepository.state.collectAsStateWithLifecycle()
            val adas = LauncherDevVehicleState.adasStateOrNull() ?: adasLive
            val currentLasMode = vehicleControls.lasMode ?: adas.lasMode
            val active = when (actionKey) {
                "ldw" -> currentLasMode == 1
                "lka" -> currentLasMode == 2
                "fcw" -> vehicleControls.fcw == true || adas.fcwActive
                "hma" -> vehicleControls.hmaOn == true || adas.hma == LauncherAdasAssistIcon.Active
                else -> false
            }
            val color = when (actionKey) {
                "ldw", "lka" -> if (vehicleControls.lasSensitivity == 1) Color(0xFFF97316) else Color(0xFF10B981)
                "fcw" -> when (vehicleControls.fcwOption) {
                    1 -> Color(0xFF10B981)
                    2 -> Color(0xFF3B82F6)
                    3 -> Color(0xFFEF4444)
                    else -> Color(0xFF10B981)
                }
                else -> Color(0xFF10B981)
            }
            ResolvedQuickControlState(
                isActive = active,
                activeColor = color,
                vehicleControls = vehicleControls,
                adas = adas,
            )
        }
        "headlights", "mirror_fold", "esc_off", "bsd", "dow", "parking_radar", "hdc", "avh",
        "rear_fog", "wiper_sensitivity", "acc_autobrake", "door_autolock", "door_ignoff_unlock",
        "mirror_autofold", "mirror_reverse_turn", "welcome_lamp", "wireless_charging",
        "car_wash_mode", "welcome_seat", "window_autoclose", "las", "homelight_delay",
        "driver_unlock_mode" -> {
            val vehicleControls = rememberLauncherVehicleControlSnapshot(enabled = true)
            val isMirrorFolded = if (actionKey == "mirror_fold") {
                MirrorFoldLastCommandStore.readLastValue() == MIRROR_FOLD_SWITCH_VALUE_FOLD
            } else false
            val isEscOff = vehicleControls.escOff == true
            val active = when (actionKey) {
                "mirror_fold" -> isMirrorFolded
                "bsd" -> vehicleControls.bsd == true
                "dow" -> vehicleControls.dow == true
                "parking_radar" -> vehicleControls.parkingRadar == true
                "esc_off" -> true
                "hdc" -> vehicleControls.hdc == true
                "avh" -> vehicleControls.avh == true
                "rear_fog" -> vehicleControls.rearFogLight == true
                "wiper_sensitivity" -> true
                "acc_autobrake" -> vehicleControls.accAutobrake == true
                "door_autolock" -> vehicleControls.doorAutoLock == true
                "door_ignoff_unlock" -> vehicleControls.doorIgnOffUnlock == true
                "mirror_autofold" -> vehicleControls.mirrorAutofold == true
                "mirror_reverse_turn" -> vehicleControls.mirrorReverseTurn == true
                "welcome_lamp" -> vehicleControls.welcomeLamp == true
                "wireless_charging" -> vehicleControls.wirelessCharging == true
                "car_wash_mode" -> vehicleControls.vehWashMode == true
                "welcome_seat" -> vehicleControls.welcomeSeat == true
                "window_autoclose" -> vehicleControls.windowAutoclose == true
                "las" -> ((vehicleControls.lasSensitivity ?: 0) > 0) || ((vehicleControls.lasMode ?: 0) > 0)
                "homelight_delay" -> (vehicleControls.homelightDelay ?: 0) > 0
                "driver_unlock_mode" -> (vehicleControls.driverUnlockMode ?: 0) > 0
                else -> false
            }
            val color = when (actionKey) {
                "esc_off" -> if (isEscOff) Color(0xFFEF4444) else Color(0xFF10B981)
                "rear_fog" -> Color(0xFFF97316)
                "wiper_sensitivity" -> when (vehicleControls.wiperSensitivity ?: 1) {
                    1 -> Color(0xFFEF4444)
                    2 -> Color(0xFFEAB308)
                    3 -> Color(0xFF3B82F6)
                    4 -> Color(0xFF22C55E)
                    else -> Color(0xFFEF4444)
                }
                "mirror_fold", "bsd", "dow", "parking_radar", "hdc", "avh" -> Color(0xFF10B981)
                else -> LauncherColors.AccentBlue
            }
            ResolvedQuickControlState(
                isActive = active,
                activeColor = color,
                vehicleControls = vehicleControls,
            )
        }
        else -> ResolvedQuickControlState()
    }
}

internal fun executeQuickControlAction(
    context: Context,
    actionKey: String,
    scope: CoroutineScope,
    onClose: () -> Unit = {},
    isShortcutPackage: Boolean = false,
) {
    when (actionKey) {
        "brightness", "vol_media", "vol_phone", "vol_navi", "vol_voice" -> {
            // Interactive via sliders inside controls
        }
        "headrest_speaker" -> PlatformAudioRepository.cycleHeadrestMode(context)
        "mirror_fold" -> sendToggleMirrorFold(context)
        "seat_heat_left" -> {
            val flSeatMode = UniversalCanRepository.frontLeftSeatModeState.value
            val raw = launcherSeatModeToRaw(flSeatMode)
                ?: runCatching { MbCanEngineFacade.canGetVehicleParam(MbCanKnownVehiclePropertyId.FRONT_LEFT_SEAT_HEAT_VENT_SWITCH) }.getOrNull()
                ?: 1
            sendCycleFrontSeatHeat(context, MbCanKnownVehiclePropertyId.FRONT_LEFT_SEAT_HEAT_VENT_SWITCH, raw)
        }
        "seat_vent_left" -> {
            val flSeatMode = UniversalCanRepository.frontLeftSeatModeState.value
            val raw = launcherSeatModeToRaw(flSeatMode)
                ?: runCatching { MbCanEngineFacade.canGetVehicleParam(MbCanKnownVehiclePropertyId.FRONT_LEFT_SEAT_HEAT_VENT_SWITCH) }.getOrNull()
                ?: 1
            sendCycleFrontSeatVent(context, MbCanKnownVehiclePropertyId.FRONT_LEFT_SEAT_HEAT_VENT_SWITCH, raw)
        }
        "seat_heat_right" -> {
            val frSeatMode = UniversalCanRepository.frontRightSeatModeState.value
            val raw = launcherSeatModeToRaw(frSeatMode)
                ?: runCatching { MbCanEngineFacade.canGetVehicleParam(MbCanKnownVehiclePropertyId.FRONT_RIGHT_SEAT_HEAT_VENT_SWITCH) }.getOrNull()
                ?: 1
            sendCycleFrontSeatHeat(context, MbCanKnownVehiclePropertyId.FRONT_RIGHT_SEAT_HEAT_VENT_SWITCH, raw)
        }
        "seat_vent_right" -> {
            val frSeatMode = UniversalCanRepository.frontRightSeatModeState.value
            val raw = launcherSeatModeToRaw(frSeatMode)
                ?: runCatching { MbCanEngineFacade.canGetVehicleParam(MbCanKnownVehiclePropertyId.FRONT_RIGHT_SEAT_HEAT_VENT_SWITCH) }.getOrNull()
                ?: 1
            sendCycleFrontSeatVent(context, MbCanKnownVehiclePropertyId.FRONT_RIGHT_SEAT_HEAT_VENT_SWITCH, raw)
        }
        "seat_heat_rear_left" -> {
            val rlSeatMode = UniversalCanRepository.rearLeftSeatModeState.value
            val raw = launcherSeatModeToRaw(rlSeatMode)
                ?: runCatching { MbCanEngineFacade.canGetVehicleParam(MbCanKnownVehiclePropertyId.REAR_LEFT_SEAT_HEAT_SWITCH) }.getOrNull()
                ?: 1
            sendCycleFrontSeatHeat(context, MbCanKnownVehiclePropertyId.REAR_LEFT_SEAT_HEAT_SWITCH, raw)
        }
        "seat_heat_rear_right" -> {
            val rrSeatMode = UniversalCanRepository.rearRightSeatModeState.value
            val raw = launcherSeatModeToRaw(rrSeatMode)
                ?: runCatching { MbCanEngineFacade.canGetVehicleParam(MbCanKnownVehiclePropertyId.REAR_RIGHT_SEAT_HEAT_SWITCH) }.getOrNull()
                ?: 1
            sendCycleFrontSeatHeat(context, MbCanKnownVehiclePropertyId.REAR_RIGHT_SEAT_HEAT_SWITCH, raw)
        }
        "temp_driver", "temp_pass", "hvac_heater_level" -> {
            onClose()
            launchClimateAppEmbedded(context)
        }
        "steering_heat" -> sendToggleSteeringWheelHeat(context)
        "windscreen_heat" -> sendToggleFrontWindscreenHeat(context)
        "rear_defrost" -> sendToggleRearWindowMirrorsDefrost(context)
        "hvac_auto" -> sendToggleHvacAuto(context)
        "hvac_recirc", "recirc" -> sendToggleHvacAirRecirculation(context)
        "hvac_power" -> sendToggleHvacPower(context)
        "hvac_ac" -> sendToggleHvacAc(context)
        "hvac_custom_mode" -> sendCycleHvacCustomMode(context, UniversalCanRepository.hvacCustomMode.value)
        "hvac_sync" -> sendToggleHvacSync(context)
        "hvac_pm25" -> sendToggleHvacPm25(context)
        "hvac_fan_speed" -> sendCycleHvacFanSpeed(context)
        "hvac_fan_direction" -> sendCycleHvacFanDirection(context)
        "front_defrost" -> sendToggleHvacDefrosterFront(context)
        "headlights" -> {
            val currentRaw = runCatching { MbCanEngineFacade.canGetVehicleParam(MbCanKnownVehiclePropertyId.LIGHT_CONTROL) }.getOrNull() ?: LIGHT_CONTROL_OFF
            sendCycleHeadlightsSwitch(context, currentRaw)
        }
        "trunk_door" -> {
            if (isTrunkOpenAllowed(context)) {
                sendOpenCloseTrunk(context)
            } else {
                Toast.makeText(context, context.getString(R.string.top_shade_shift_to_p), Toast.LENGTH_SHORT).show()
            }
        }
        "windows" -> {
            if (AssistantTrainingRecorder.isRecording) {
                AssistantTrainingRecorder.record(
                    LearnedAction.QuickControl(actionKey, context.getString(R.string.top_shade_tile_windows)),
                )
            }
            triggerSequentialWindows(0, scope)
        }
        "seat_memory_1", "seat_memory_2", "seat_memory_3",
        "seat_memory_4", "seat_memory_5", "seat_memory_6" -> {
            val slot = actionKey.removePrefix("seat_memory_").toIntOrNull() ?: 1
            recallSeatMemorySlot(context, slot, scope)
        }
        "drv_profile_1", "drv_profile_2", "drv_profile_3",
        "drv_profile_4", "drv_profile_5", "drv_profile_6" -> {
            val profileIdx = actionKey.removePrefix("drv_profile_").toIntOrNull() ?: 1
            onClose()
            applyDriverProfileQuick(context, profileIdx, scope)
        }
        "seat_adjust" -> {
            onClose()
            DriverSeatOverlayWindow.show(context)
        }
        "passenger_seat_adjust" -> {
            onClose()
            PassengerSeatOverlayWindow.show(context)
        }
        "seat_mirror_settings" -> {
            onClose()
            launchMirrorAdjustSettingsEmbedded(context)
        }
        "acc" -> {
            if (AssistantTrainingRecorder.isRecording) {
                AssistantTrainingRecorder.record(LearnedAction.QuickControl("acc", "ACC"))
            }
            LauncherCruisePresetController.launchStatusSingleTap(context)
        }
        "ngp" -> {
            if (AssistantTrainingRecorder.isRecording) {
                AssistantTrainingRecorder.record(
                    LearnedAction.QuickControl("ngp", context.getString(R.string.launcher_cruise_ngp_title)),
                )
            }
            LauncherCruisePresetController.launchNgpWithSetMinus(context)
        }
        "adas_dist" -> {
            if (AssistantTrainingRecorder.isRecording) {
                AssistantTrainingRecorder.record(LearnedAction.QuickControl("adas_dist", "DIST"))
            }
            val adas = LauncherDevVehicleState.adasStateOrNull() ?: LauncherAdasRepository.state.value
            val rawGap = adas.timeGapLevel ?: LauncherDevVehicleState.adasTimeGapLevel
            val nextRaw = when (rawGap) {
                0 -> 1
                1 -> 2
                2 -> 0
                else -> 0
            }
            LauncherCruisePresetController.setTimeGap(context, nextRaw)
        }
        "smart_acc" -> {
            if (AssistantTrainingRecorder.isRecording) {
                AssistantTrainingRecorder.record(
                    LearnedAction.QuickControl(actionKey, actionKey),
                )
            }
            if (LauncherCruisePresetController.isSmartSpeedLimitActive.value) {
                LauncherCruisePresetController.setSmartSpeedLimitActive(false)
            } else {
                val navState = YandexNavRepository.state.value
                val navSpeedVisible = LauncherAppConfigStore.navSpeedVisible(context)
                val rawYandexLimit = navState.speedLimit?.filter { it.isDigit() }?.toIntOrNull()
                val yandexLimit = if (navSpeedVisible) rawYandexLimit else null
                val adas = LauncherDevVehicleState.adasStateOrNull() ?: LauncherAdasRepository.state.value
                val cameraLimit = adas.speedLimitKmh ?: adas.tsr.speedLimitKmh.takeIf { adas.tsr.valid }
                val effectiveLimit = yandexLimit ?: cameraLimit
                val offset = LauncherAppConfigStore.adasAccSpeedOffset(context)
                if (effectiveLimit != null) {
                    LauncherCruisePresetController.applySpeedLimitPreset(context, effectiveLimit + offset)
                } else {
                    Toast.makeText(context, context.getString(R.string.top_shade_speed_limit_unknown), Toast.LENGTH_SHORT).show()
                }
            }
        }
        "ldw" -> {
            val curMode = runCatching { MbCanEngineFacade.canGetVehicleParam(MbCanKnownVehiclePropertyId.LAS_MODE_SELECTION) }.getOrNull()
            if (curMode != 1) {
                sendSetMbCanProperty(context, MbCanKnownVehiclePropertyId.LAS_MODE_SELECTION, 1)
                sendSetMbCanProperty(context, MbCanKnownVehiclePropertyId.LDW_SWITCH, 2)
            } else {
                val curSens = runCatching { MbCanEngineFacade.canGetVehicleParam(MbCanKnownVehiclePropertyId.LAS_SENSITIVITY_LEVEL) }.getOrNull() ?: 0
                if (curSens == 0) {
                    sendSetMbCanProperty(context, MbCanKnownVehiclePropertyId.LAS_SENSITIVITY_LEVEL, 1)
                } else {
                    sendSetMbCanProperty(context, MbCanKnownVehiclePropertyId.LAS_MODE_SELECTION, 3)
                    sendSetMbCanProperty(context, MbCanKnownVehiclePropertyId.LDW_SWITCH, 1)
                }
            }
        }
        "lka" -> {
            val curMode = runCatching { MbCanEngineFacade.canGetVehicleParam(MbCanKnownVehiclePropertyId.LAS_MODE_SELECTION) }.getOrNull()
            if (curMode != 2) {
                sendSetMbCanProperty(context, MbCanKnownVehiclePropertyId.LAS_MODE_SELECTION, 2)
                sendSetMbCanProperty(context, MbCanKnownVehiclePropertyId.LDW_SWITCH, 2)
            } else {
                val curSens = runCatching { MbCanEngineFacade.canGetVehicleParam(MbCanKnownVehiclePropertyId.LAS_SENSITIVITY_LEVEL) }.getOrNull() ?: 0
                if (curSens == 0) {
                    sendSetMbCanProperty(context, MbCanKnownVehiclePropertyId.LAS_SENSITIVITY_LEVEL, 1)
                } else {
                    sendSetMbCanProperty(context, MbCanKnownVehiclePropertyId.LAS_MODE_SELECTION, 3)
                    sendSetMbCanProperty(context, MbCanKnownVehiclePropertyId.LDW_SWITCH, 1)
                }
            }
        }
        "bsd" -> {
            val current = runCatching { MbCanEngineFacade.canGetVehicleParam(MbCanKnownVehiclePropertyId.BSD_SWITCH) }.getOrNull()
            sendSetMbCanProperty(context, MbCanKnownVehiclePropertyId.BSD_SWITCH, if (current == 2) 1 else 2)
        }
        "dow" -> {
            val current = runCatching { MbCanEngineFacade.canGetVehicleParam(MbCanKnownVehiclePropertyId.DOW_SWITCH) }.getOrNull()
            sendSetMbCanProperty(context, MbCanKnownVehiclePropertyId.DOW_SWITCH, if (current == 2) 1 else 2)
        }
        "hma" -> {
            val current = runCatching { MbCanEngineFacade.canGetVehicleParam(MbCanKnownVehiclePropertyId.HMA_SWITCH) }.getOrNull()
            sendSetMbCanProperty(context, MbCanKnownVehiclePropertyId.HMA_SWITCH, if (current == 2) 1 else 2)
        }
        "rear_fog" -> sendToggleRearFogLight(context)
        "wiper_sensitivity" -> {
            val current = runCatching { MbCanEngineFacade.canGetVehicleParam(MbCanKnownVehiclePropertyId.WIPER_SENSITIVITY) }.getOrNull() ?: 1
            val next = if (current >= 4) 1 else current + 1
            sendSetMbCanProperty(context, MbCanKnownVehiclePropertyId.WIPER_SENSITIVITY, next)
        }
        "avh" -> sendToggleAvh(context)
        "hdc" -> sendToggleHdc(context)
        "esc_off" -> sendToggleEscOff(context)
        "parking_radar" -> sendToggleParkingRadar(context)
        "acc_autobrake" -> sendToggleAccAutobrake(context)
        "fcw" -> {
            val currentFc = runCatching { MbCanEngineFacade.canGetVehicleParam(MbCanKnownVehiclePropertyId.FCW_SWITCH) }.getOrNull()
            val currentOpt = runCatching { MbCanEngineFacade.canGetVehicleParam(MbCanKnownVehiclePropertyId.FCW_OPTION) }.getOrNull()
            sendCycleFcw(context, currentFc == 2 || currentFc == 1, currentOpt)
        }
        "las" -> {
            val currentLas = runCatching { MbCanEngineFacade.canGetVehicleParam(MbCanKnownVehiclePropertyId.LAS_SENSITIVITY_LEVEL) }.getOrNull()
            sendCycleLasSensitivity(context, currentLas)
        }
        "homelight_delay" -> {
            val currentDelay = runCatching { MbCanEngineFacade.canGetVehicleParam(MbCanKnownVehiclePropertyId.HEADLIGHTS_HOMELIGHT_DELAY) }.getOrNull()
            sendCycleHomelightDelay(context, currentDelay)
        }
        "driver_unlock_mode" -> {
            val currentMode = runCatching { MbCanEngineFacade.canGetVehicleParam(MbCanKnownVehiclePropertyId.DRIVER_UNLOCK_MODE) }.getOrNull()
            sendCycleDriverUnlockMode(context, currentMode)
        }
        "drive_mode" -> {
            val currentMode = runCatching { MbCanEngineFacade.canGetVehicleParam(MbCanKnownVehiclePropertyId.VEHICLE_DRIVEMODE) }.getOrNull() ?: 1
            val nextMode = when (currentMode) {
                1 -> 2
                2 -> 3
                else -> 1
            }
            sendSetMbCanProperty(context, MbCanKnownVehiclePropertyId.VEHICLE_DRIVEMODE, nextMode)
        }
        "wiper_maintenance" -> sendToggleWiperMaintenance(context)
        "door_autolock" -> sendToggleDoorAutoLock(context)
        "door_ignoff_unlock" -> sendToggleDoorIgnOffUnlock(context)
        "mirror_autofold" -> sendToggleMirrorAutofold(context)
        "mirror_reverse_turn" -> sendToggleMirrorReverseTurn(context)
        "welcome_lamp" -> sendToggleMbCanProperty(context, MbCanKnownVehiclePropertyId.WELCOME_LAMP)
        "wireless_charging" -> sendToggleMbCanProperty(context, MbCanKnownVehiclePropertyId.CHG_WIRELESS_SWITCH)
        "car_wash_mode" -> sendToggleMbCanProperty(context, MbCanKnownVehiclePropertyId.VEHICLE_VEHWASH_MODESET)
        "welcome_seat" -> sendToggleMbCanProperty(context, MbCanKnownVehiclePropertyId.WELCOME_SEAT)
        "window_autoclose" -> sendToggleMbCanProperty(context, MbCanKnownVehiclePropertyId.WINDOW_AUTOCLOSE_SWITCH)
        "dcl_log" -> {
            if (DclLogRecorder.isLoggingActive()) {
                DclLogRecorder.stopLogging("Stopped by user via quick control")
                Toast.makeText(context, context.getString(R.string.top_shade_log_stopped), Toast.LENGTH_SHORT).show()
            } else {
                if (!DclLogRecorder.hasStoragePermission(context)) {
                    DclLogRecorder.openStorageSettings(context)
                } else {
                    DclLogRecorder.startSession(context, durationMs = 300_000L)
                    Toast.makeText(context, context.getString(R.string.top_shade_log_started), Toast.LENGTH_SHORT).show()
                }
            }
        }
        "car_dialer" -> {
            onClose()
            if (!LauncherDialerOverlayWindow.show(context)) {
                launchLauncherAppEmbedded(context, "com.autopai.car.dialer")
            }
        }
        "radio_app" -> {
            onClose()
            launchLauncherAppEmbedded(context, "com.wt.multimedia.local")
        }
        "theme" -> LauncherThemeState.setDarkTheme(context, !LauncherThemeState.darkTheme)
        "wifi" -> {
            runCatching {
                val intent = Intent(Settings.ACTION_WIFI_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
                if (AssistantTrainingRecorder.isRecording) {
                    AssistantTrainingRecorder.record(
                        LearnedAction.OpenOverlay(LearnedAction.OVERLAY_ANDROID_WIFI_SETTINGS),
                    )
                }
                onClose()
            }
        }
        "screen_off" -> {
            onClose()
            LauncherScreenOffActivity.show(context)
        }
        "reboot_hu" -> {
            if (performHeadUnitRebootFromQuickAction(context)) {
                onClose()
            }
        }
        "open_vehicle_status" -> {
            onClose()
            LauncherVehicleStatusDialogState.show(context)
        }
        "open_vehicle_settings" -> {
            onClose()
            launchVehicleSettingsWindow(context)
        }
        "avm_camera" -> {
            onClose()
            launchLauncherAppFullscreen(context, "com.mengbo.avm")
        }
        "reset_trip_auto" -> {
            if (AssistantTrainingRecorder.isRecording) {
                AssistantTrainingRecorder.record(
                    LearnedAction.QuickControl(actionKey, context.getString(R.string.widget_toast_trip_auto_reset)),
                )
            }
            CanDataRepository.resetLocalTripDistance()
            Toast.makeText(context, context.getString(R.string.widget_toast_trip_auto_reset), Toast.LENGTH_SHORT).show()
        }
        "reset_trip_manual" -> {
            if (AssistantTrainingRecorder.isRecording) {
                AssistantTrainingRecorder.record(
                    LearnedAction.QuickControl(actionKey, context.getString(R.string.widget_toast_trip_manual_reset)),
                )
            }
            CanDataRepository.resetManualTripDistance()
            Toast.makeText(context, context.getString(R.string.widget_toast_trip_manual_reset), Toast.LENGTH_SHORT).show()
        }
        "reset_avg_fuel" -> {
            if (AssistantTrainingRecorder.isRecording) {
                AssistantTrainingRecorder.record(
                    LearnedAction.QuickControl(actionKey, context.getString(R.string.widget_toast_avg_fuel_reset)),
                )
            }
            CanDataRepository.resetOverallAverageFuelConsumption()
            Toast.makeText(context, context.getString(R.string.widget_toast_avg_fuel_reset), Toast.LENGTH_SHORT).show()
        }
        else -> {
            when {
                actionKey.startsWith("tbm_auto:") -> {
                    if (AssistantTrainingRecorder.isRecording) {
                        AssistantTrainingRecorder.record(
                            LearnedAction.QuickControl(actionKey, actionKey),
                        )
                    }
                    onClose()
                    val parts = actionKey.removePrefix("tbm_auto:").split(":")
                    val autoId = parts.getOrNull(0) ?: ""
                    if (autoId.isNotBlank()) {
                        val tbmRepo = TbmRepositoryProvider.get(context)
                        scope.launch {
                            tbmRepo.runAutomation(autoId)
                        }
                    }
                }
                actionKey.startsWith("app:") -> {
                    onClose()
                    val pkg = actionKey.removePrefix("app:")
                    if (pkg.isNotBlank()) {
                        launchLauncherAppEmbedded(context, pkg)
                    }
                }
                actionKey.startsWith("split:") -> {
                    onClose()
                    val presetId = actionKey.removePrefix("split:")
                    val preset = LauncherSplitPresetStore.loadPresets(context).firstOrNull { it.id == presetId }
                    if (preset != null) {
                        val leftApp = LaunchableAppEntry(preset.leftPackage, preset.leftPackage, null, null)
                        val rightApp = LaunchableAppEntry(preset.rightPackage, preset.rightPackage, null, null)
                        launchSplitApps(context, leftApp, rightApp, preset.leftRatio)
                    }
                }
                actionKey.startsWith("destination:") -> {
                    if (AssistantTrainingRecorder.isRecording) {
                        AssistantTrainingRecorder.record(
                            LearnedAction.QuickControl(actionKey, actionKey),
                        )
                    }
                    onClose()
                    val url = actionKey.removePrefix("destination:")
                    if (url.isNotBlank()) {
                        launchDestinationShortcut(context, url)
                    }
                }
                destinationPresetIdFromActionKey(actionKey) != null -> {
                    val presetId = destinationPresetIdFromActionKey(actionKey)
                    val preset = presetId?.let { LauncherDestinationPresetStore.getPreset(context, it) }
                    if (preset != null) {
                        if (AssistantTrainingRecorder.isRecording) {
                            AssistantTrainingRecorder.record(
                                LearnedAction.QuickControl(actionKey, preset.title),
                            )
                        }
                        onClose()
                        launchDestinationShortcut(
                            context = context,
                            rawUrl = preset.url,
                            openInProgramWindow = preset.openInProgramWindow,
                        )
                    }
                }
                phonePresetIdFromActionKey(actionKey) != null -> {
                    val presetId = phonePresetIdFromActionKey(actionKey)
                    val preset = presetId?.let { LauncherPhonePresetStore.getPreset(context, it) }
                    if (preset != null) {
                        if (AssistantTrainingRecorder.isRecording) {
                            AssistantTrainingRecorder.record(
                                LearnedAction.QuickControl(actionKey, preset.name),
                            )
                        }
                        onClose()
                        dialPhoneNumberOrRequestPermission(context, preset.number)
                    }
                }
                isShortcutPackage -> {
                    onClose()
                    launchLauncherAppEmbedded(context, actionKey)
                }
            }
        }
    }
}

internal fun executeMacroActions(
    context: Context,
    macroActions: List<String>,
    scope: CoroutineScope,
    onClose: () -> Unit = {},
) {
    if (macroActions.isEmpty()) return
    scope.launch {
        macroActions.forEachIndexed { idx, action ->
            val clean = action.trim()
            if (clean.isNotBlank()) {
                executeQuickControlAction(
                    context = context,
                    actionKey = clean,
                    scope = scope,
                    onClose = if (idx == macroActions.lastIndex) onClose else ({}),
                )
                if (idx < macroActions.lastIndex) {
                    delay(120L)
                }
            }
        }
    }
}

internal fun quickControlIconResName(actionKey: String): String? =
    QUICK_CONTROL_CATALOG.firstOrNull { it.actionKey == actionKey }?.iconResName

@Composable
internal fun QuickControlActionIcon(
    actionKey: String,
    state: ResolvedQuickControlState,
    isDark: Boolean,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val iconTint = if (state.isActive) {
        state.activeColor
    } else {
        if (isDark) Color.White else Color(0xFF374151)
    }

    BoxWithConstraints(modifier = modifier, contentAlignment = Alignment.Center) {
        val iconSize = if (maxWidth < maxHeight) maxWidth else maxHeight
        when {
            actionKey == "brightness" -> Icon(
                imageVector = QuickControlIconBrightnessSun,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(iconSize),
            )
            actionKey == "vol_media" || actionKey == "headrest_speaker" -> Icon(
                imageVector = QuickControlIconVolumeSpeaker,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(iconSize),
            )
            actionKey == "vol_phone" -> Icon(
                imageVector = QuickControlIconPhoneVector,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(iconSize),
            )
            actionKey == "vol_navi" -> Icon(
                imageVector = QuickControlIconNaviVector,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(iconSize),
            )
            actionKey == "vol_voice" -> Icon(
                imageVector = QuickControlIconMicVector,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(iconSize),
            )
            actionKey.startsWith("seat_heat_") -> {
                val raw = launcherSeatModeToRaw(state.seatMode) ?: 1
                LauncherSeatHeatIcon(
                    raw = raw,
                    mirrored = actionKey.endsWith("_right"),
                    badgeText = if (actionKey.contains("_rear_")) "REAR" else null,
                    iconSizeDp = iconSize,
                    seatSizeDp = iconSize * 0.86f,
                )
            }
            actionKey.startsWith("seat_vent_") -> {
                val raw = launcherSeatModeToRaw(state.seatMode) ?: 1
                LauncherSeatVentIcon(
                    raw = raw,
                    mirrored = actionKey.endsWith("_right"),
                    iconSizeDp = iconSize,
                    seatSizeDp = iconSize * 0.86f,
                )
            }
            actionKey == "hvac_auto" || actionKey == "hvac_sync" -> Text(
                text = if (actionKey == "hvac_sync") "SYNC" else "AUTO",
                color = iconTint,
                fontSize = (iconSize.value * 0.42f).sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            )
            actionKey == "hvac_fan_speed" -> Box(
                modifier = Modifier.size(iconSize),
                contentAlignment = Alignment.Center,
            ) {
                LauncherFanSpeedIcon(
                    speedLevel = state.hvacFanSpeed.coerceIn(0, 7),
                    activeColor = state.activeColor,
                    modifier = Modifier.fillMaxSize(),
                )
                Image(
                    painter = painterResource(R.drawable.ic_widget_fan),
                    contentDescription = null,
                    colorFilter = ColorFilter.tint(iconTint),
                    modifier = Modifier.size(iconSize * 0.5f),
                )
            }
            actionKey == "headlights" -> {
                val raw = state.vehicleControls.lightControlRaw ?: LIGHT_CONTROL_OFF
                val (res, tint) = when (raw) {
                    LIGHT_CONTROL_AUTO -> R.drawable.ic_headlights_auto to Color(0xFF22C55E)
                    LIGHT_CONTROL_LOW_BEAM -> R.drawable.ic_headlights_low_beam to Color(0xFF38BDF8)
                    LIGHT_CONTROL_POSITION -> R.drawable.ic_headlights_position to Color(0xFF38BDF8)
                    else -> R.drawable.ic_headlights_off to Color(0xFF6B7280)
                }
                Image(
                    painter = painterResource(res),
                    contentDescription = null,
                    colorFilter = ColorFilter.tint(tint),
                    modifier = Modifier.size(iconSize),
                )
            }
            actionKey == "adas_dist" -> {
                val rawGap = state.adas.timeGapLevel ?: LauncherDevVehicleState.adasTimeGapLevel
                val displayChevronLevel = when (rawGap) {
                    0 -> 3
                    1 -> 2
                    2 -> 1
                    else -> 3 - rawGap.coerceIn(0, 2)
                }
                ThreeChevronsIcon(
                    level = displayChevronLevel,
                    activeColor = state.activeColor,
                    modifier = Modifier.size(iconSize * 0.9f),
                )
            }
            actionKey == "smart_acc" -> {
                val navState = YandexNavRepository.state.collectAsStateWithLifecycle().value
                val navSpeedVisible = LauncherAppConfigStore.navSpeedVisible(context)
                val rawYandexLimit = navState.speedLimit?.filter { it.isDigit() }?.toIntOrNull()
                val yandexLimit = if (navSpeedVisible) rawYandexLimit else null
                val cameraLimit = state.adas.speedLimitKmh ?: state.adas.tsr.speedLimitKmh.takeIf { state.adas.tsr.valid }
                val limitText = (yandexLimit ?: cameraLimit)?.toString() ?: "--"
                Box(
                    modifier = Modifier
                        .size(iconSize * 0.85f)
                        .clip(CircleShape)
                        .background(Color.White)
                        .border(2.dp, Color(0xFFEF4444), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = limitText,
                        color = Color.Black,
                        fontSize = (iconSize.value * 0.36f).sp,
                        fontWeight = FontWeight.ExtraBold,
                    )
                }
            }
            actionKey == "drive_mode" -> Text(
                text = state.driveModeText.ifBlank { "DRV" },
                color = state.activeColor,
                fontSize = (iconSize.value * 0.36f).sp,
                fontWeight = FontWeight.ExtraBold,
            )
            actionKey.startsWith("drv_profile_") -> {
                val idx = actionKey.removePrefix("drv_profile_").toIntOrNull() ?: 1
                val profiles = rememberLauncherProfiles()
                val p = profiles.firstOrNull { it.index == idx }
                val res = LauncherProfilesStore.iconResFor(p?.iconIndex ?: 0)
                Image(
                    painter = painterResource(res),
                    contentDescription = null,
                    colorFilter = ColorFilter.tint(iconTint),
                    modifier = Modifier.size(iconSize * 0.88f),
                )
            }
            destinationPresetIdFromActionKey(actionKey) != null -> {
                val destRev by LauncherDestinationPresetStore.revisionFlow.collectAsStateWithLifecycle()
                val presetId = destinationPresetIdFromActionKey(actionKey)
                val preset = remember(context, destRev, presetId) {
                    presetId?.let { LauncherDestinationPresetStore.getPreset(context, it) }
                }
                val tint = destinationContentColor(preset?.colorHue, isDark)
                Icon(
                    painter = painterResource(destinationIconRes(preset?.iconName ?: "house")),
                    contentDescription = null,
                    tint = tint,
                    modifier = Modifier.size(iconSize * 0.9f),
                )
            }
            phonePresetIdFromActionKey(actionKey) != null -> {
                val phoneRev by LauncherPhonePresetStore.revisionFlow.collectAsStateWithLifecycle()
                val presetId = phonePresetIdFromActionKey(actionKey)
                val preset = remember(context, phoneRev, presetId) {
                    presetId?.let { LauncherPhonePresetStore.getPreset(context, it) }
                }
                val tint = destinationContentColor(preset?.colorHue, isDark)
                Icon(
                    painter = painterResource(phoneIconRes(preset?.iconName ?: "phone")),
                    contentDescription = null,
                    tint = tint,
                    modifier = Modifier.size(iconSize * 0.9f),
                )
            }
            actionKey.startsWith("app:") -> {
                val pkg = actionKey.removePrefix("app:")
                val appIcon by produceState<ImageBitmap?>(initialValue = null, pkg) {
                    value = withContext(Dispatchers.IO) {
                        runCatching { LauncherAppIconLoader.fromPackage(context, pkg, 96) }.getOrNull()
                    }
                }
                if (appIcon != null) {
                    Image(
                        bitmap = appIcon!!,
                        contentDescription = null,
                        modifier = Modifier.size(iconSize * 0.9f),
                    )
                } else {
                    Text(
                        text = pkg.substringAfterLast('.').take(2).uppercase(),
                        color = LauncherColors.AccentCyan,
                        fontSize = (iconSize.value * 0.42f).sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
            else -> {
                val resId = remember(
                    actionKey,
                    state.hvacFanDirection,
                    state.isRecircOn,
                    state.isPm25On,
                ) {
                    val dynamicRes = when (actionKey) {
                        "hvac_fan_direction" -> when (state.hvacFanDirection) {
                            MbCanKnownVehiclePropertyId.HVAC_FAN_DIRECTION_FOOT -> R.drawable.ic_widget_fan_feet
                            MbCanKnownVehiclePropertyId.HVAC_FAN_DIRECTION_FACE_FOOT -> R.drawable.ic_widget_fan_face_feet
                            MbCanKnownVehiclePropertyId.HVAC_FAN_DIRECTION_FACE -> R.drawable.ic_widget_fan_face
                            MbCanKnownVehiclePropertyId.HVAC_FAN_DIRECTION_DEFROST_FOOT -> R.drawable.ic_widget_fan_defrost_feet
                            else -> R.drawable.ic_widget_fan_feet
                        }
                        "hvac_recirc", "recirc" -> if (state.isRecircOn) R.drawable.ic_widget_hvac_recirc_on else R.drawable.ic_widget_hvac_recirc_off
                        "hvac_pm25" -> if (state.isPm25On) R.drawable.ic_widget_pm25_on else R.drawable.ic_widget_pm25_off
                        "hvac_custom_mode" -> R.drawable.ic_widget_hvac_custom_mode
                        "mirror_fold" -> R.drawable.ic_launcher_mirror
                        "screen_off" -> R.drawable.ic_widget_screen_off
                        else -> 0
                    }
                    if (dynamicRes != 0) {
                        dynamicRes
                    } else {
                        quickControlIconResName(actionKey)?.let { name ->
                            context.resources.getIdentifier(name, "drawable", context.packageName).takeIf { it != 0 }
                        } ?: 0
                    }
                }
                if (resId != 0) {
                    Image(
                        painter = painterResource(resId),
                        contentDescription = null,
                        colorFilter = ColorFilter.tint(iconTint),
                        modifier = Modifier
                            .size(iconSize)
                            .then(
                                if (actionKey == "seat_adjust") {
                                    Modifier.graphicsLayer { scaleX = -1f }
                                } else Modifier
                            ),
                    )
                } else {
                    val fallbackText = when {
                        actionKey.startsWith("seat_memory_") -> "M${actionKey.removePrefix("seat_memory_")}"
                        actionKey == "reset_trip_auto" -> "↺A"
                        actionKey == "reset_trip_manual" -> "↺B"
                        actionKey == "reset_avg_fuel" -> "↺L"
                        else -> quickControlDisplayTitle(context, actionKey).take(3).uppercase()
                    }
                    Text(
                        text = fallbackText,
                        color = iconTint,
                        fontSize = (iconSize.value * 0.36f).sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Clip,
                    )
                }
            }
        }
    }
}

@Composable
internal fun rememberQuickControlDynamicSubtitle(
    actionKey: String,
    state: ResolvedQuickControlState,
    defaultTitle: String,
): String {
    return when (actionKey) {
        "fcw" -> {
            val isFcwActive = state.vehicleControls.fcw == true || state.adas.fcwActive
            if (!isFcwActive) stringResource(R.string.top_shade_fcw_off)
            else when (state.vehicleControls.fcwOption) {
                1 -> stringResource(R.string.top_shade_fcw_near)
                2 -> stringResource(R.string.top_shade_fcw_medium)
                3 -> stringResource(R.string.top_shade_fcw_far)
                else -> stringResource(R.string.top_shade_fcw_on)
            }
        }
        "ldw" -> {
            val curMode = state.vehicleControls.lasMode ?: state.adas.lasMode
            if (curMode == 1) {
                stringResource(if (state.vehicleControls.lasSensitivity == 1) R.string.top_shade_ldw_high else R.string.top_shade_ldw_low)
            } else "LDW"
        }
        "lka" -> {
            val curMode = state.vehicleControls.lasMode ?: state.adas.lasMode
            if (curMode == 2) {
                stringResource(if (state.vehicleControls.lasSensitivity == 1) R.string.top_shade_lka_high else R.string.top_shade_lka_low)
            } else "LKA"
        }
        "esc_off" -> stringResource(if (state.vehicleControls.escOff == true) R.string.top_shade_esp_off else R.string.top_shade_esp_on)
        "acc" -> {
            val speed = state.adas.accSetSpeedKmh ?: state.tboxCruise?.toInt()?.takeIf { it > 0 }
            if (speed != null && speed > 0 && (state.adas.accActive || (state.tboxCruise ?: 0u) > 0u)) {
                stringResource(R.string.top_shade_acc_speed, speed)
            } else "ACC"
        }
        "wiper_sensitivity" -> stringResource(R.string.top_shade_wiper_auto, state.vehicleControls.wiperSensitivity ?: 1)
        "drive_mode" -> if (state.driveModeText.isNotBlank()) stringResource(R.string.top_shade_drive_mode_value, state.driveModeText) else defaultTitle
        "hvac_custom_mode" -> when (state.hvacCustomMode) {
            HvacCustomMode.Eco -> stringResource(R.string.top_shade_hvac_power_eco)
            HvacCustomMode.Comfort -> stringResource(R.string.top_shade_hvac_power_comfort)
            HvacCustomMode.Strong -> stringResource(R.string.top_shade_hvac_power_strong)
            null -> defaultTitle
        }
        "hvac_fan_speed" -> if (state.hvacFanSpeed > 0) stringResource(R.string.top_shade_fan_speed_value, state.hvacFanSpeed) else defaultTitle
        "headrest_speaker" -> when (state.headrestMode) {
            1 -> stringResource(R.string.top_shade_headrest_on)
            2 -> stringResource(R.string.top_shade_headrest_assistant)
            else -> stringResource(R.string.top_shade_headrest_off)
        }
        "homelight_delay" -> when (state.vehicleControls.homelightDelay) {
            1 -> stringResource(R.string.top_shade_homelight_30)
            2 -> stringResource(R.string.top_shade_homelight_60)
            3 -> stringResource(R.string.top_shade_homelight_90)
            else -> stringResource(R.string.top_shade_homelight_off)
        }
        "driver_unlock_mode" -> when (state.vehicleControls.driverUnlockMode) {
            1 -> stringResource(R.string.top_shade_doors_all)
            2 -> stringResource(R.string.top_shade_doors_driver)
            else -> stringResource(R.string.top_shade_unlock)
        }
        "seat_memory_1", "seat_memory_2", "seat_memory_3",
        "seat_memory_4", "seat_memory_5", "seat_memory_6" -> "M${actionKey.removePrefix("seat_memory_")}"
        else -> {
            if (actionKey.startsWith("seat_heat_") || actionKey.startsWith("seat_vent_")) {
                val raw = launcherSeatModeToRaw(state.seatMode) ?: 1
                val level = if (actionKey.startsWith("seat_vent_")) ventLevel(raw) else heatLevel(raw)
                if (level > 0) "$defaultTitle $level" else defaultTitle
            } else {
                defaultTitle
            }
        }
    }
}

@Composable
internal fun QuickControlInlineSliderContent(
    actionKey: String,
    label: String,
    isDark: Boolean,
    fontScale: Float,
    iconScale: Float,
    enabled: Boolean,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val textColor = if (isDark) Color.White else Color(0xFF1F2937)
    val subColor = if (isDark) Color.White.copy(alpha = 0.7f) else Color(0xFF4B5563)

    when (actionKey) {
        "brightness" -> {
            val initial = remember {
                runCatching {
                    Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS).toFloat() / 255f
                }.getOrDefault(0.7f)
            }
            val levelState = remember { androidx.compose.runtime.mutableFloatStateOf(initial) }
            val percent = (levelState.floatValue * 100).roundToInt()
            Column(
                modifier = modifier
                    .fillMaxSize()
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.Center,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        Icon(
                            imageVector = QuickControlIconBrightnessSun,
                            contentDescription = null,
                            tint = textColor,
                            modifier = Modifier.size((16f * iconScale).dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = label,
                            color = subColor,
                            fontSize = (12f * fontScale).sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text(
                        text = "$percent%",
                        color = textColor,
                        fontSize = (13f * fontScale).sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Slider(
                    value = levelState.floatValue,
                    enabled = enabled,
                    onValueChange = { newVal ->
                        levelState.floatValue = newVal
                        runCatching {
                            val val255 = (newVal * 255).toInt().coerceIn(10, 255)
                            Settings.System.putInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, val255)
                            (context as? Activity)?.window?.attributes?.let { lp ->
                                lp.screenBrightness = newVal
                                context.window.attributes = lp
                            }
                        }
                    },
                    colors = SliderDefaults.colors(
                        thumbColor = LauncherColors.AccentCyan,
                        activeTrackColor = LauncherColors.AccentCyan,
                        inactiveTrackColor = if (isDark) Color.White.copy(alpha = 0.2f) else Color.Black.copy(alpha = 0.12f),
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(26.dp),
                )
            }
        }
        "vol_media", "vol_phone", "vol_navi", "vol_voice" -> {
            val channel = when (actionKey) {
                "vol_phone" -> PlatformVolumeChannel.Phone
                "vol_navi" -> PlatformVolumeChannel.Navi
                "vol_voice" -> PlatformVolumeChannel.Voice
                else -> PlatformVolumeChannel.Media
            }
            val currentVol by when (channel) {
                PlatformVolumeChannel.Media -> PlatformAudioRepository.mediaVolume.collectAsStateWithLifecycle()
                PlatformVolumeChannel.Phone -> PlatformAudioRepository.phoneVolume.collectAsStateWithLifecycle()
                PlatformVolumeChannel.Navi -> PlatformAudioRepository.naviVolume.collectAsStateWithLifecycle()
                PlatformVolumeChannel.Voice -> PlatformAudioRepository.voiceVolume.collectAsStateWithLifecycle()
            }
            val iconVec = when (channel) {
                PlatformVolumeChannel.Media -> QuickControlIconVolumeSpeaker
                PlatformVolumeChannel.Phone -> QuickControlIconPhoneVector
                PlatformVolumeChannel.Navi -> QuickControlIconNaviVector
                PlatformVolumeChannel.Voice -> QuickControlIconMicVector
            }
            Column(
                modifier = modifier
                    .fillMaxSize()
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.Center,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        Icon(
                            imageVector = iconVec,
                            contentDescription = null,
                            tint = textColor,
                            modifier = Modifier.size((16f * iconScale).dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = label,
                            color = subColor,
                            fontSize = (12f * fontScale).sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text(
                        text = "$currentVol/${channel.maxVal}",
                        color = textColor,
                        fontSize = (13f * fontScale).sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Slider(
                    value = currentVol.toFloat(),
                    valueRange = channel.minVal.toFloat()..channel.maxVal.toFloat(),
                    enabled = enabled,
                    onValueChange = { newVal ->
                        PlatformAudioRepository.setChannelVolume(context, channel, newVal.roundToInt())
                    },
                    colors = SliderDefaults.colors(
                        thumbColor = LauncherColors.AccentCyan,
                        activeTrackColor = LauncherColors.AccentCyan,
                        inactiveTrackColor = if (isDark) Color.White.copy(alpha = 0.2f) else Color.Black.copy(alpha = 0.12f),
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(26.dp),
                )
            }
        }
        "temp_driver", "temp_pass", "hvac_heater_level" -> {
            val driverTemp by CanDataRepository.climateSetTemperature1.collectAsStateWithLifecycle()
            val passTemp by CanDataRepository.climateSetTemperature2.collectAsStateWithLifecycle()
            val zone = if (actionKey == "temp_pass") HvacTempZone.Passenger else HvacTempZone.Driver
            val targetTemp = if (zone == HvacTempZone.Passenger) passTemp else driverTemp
            val blueColor = Color(0xFF3B82F6)
            val redColor = Color(0xFFEF4444)
            val fraction = if (targetTemp != null) ((targetTemp - 16f) / 14f).coerceIn(0f, 1f) else 0.5f
            val valColor = lerp(blueColor, redColor, fraction)
            val step = if (actionKey == "hvac_heater_level") 1.0f else 0.5f
            val displayVal = if (actionKey == "hvac_heater_level") {
                val lvl = if (targetTemp != null) ((targetTemp - 16f).roundToInt() + 1).coerceIn(1, 15) else 8
                "$lvl/15"
            } else {
                formatHvacSetTempAnnotated(targetTemp).text
            }
            Row(
                modifier = modifier
                    .fillMaxSize()
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                IconButton(
                    onClick = { if (enabled) sendAdjustHvacTemperature(context, targetTemp, -step, zone) },
                    modifier = Modifier.size((28f * iconScale).dp),
                ) {
                    Icon(Icons.Filled.KeyboardArrowDown, contentDescription = null, tint = blueColor)
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f)) {
                    Text(
                        text = label,
                        color = subColor,
                        fontSize = (11f * fontScale).sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = displayVal,
                        color = valColor,
                        fontSize = (17f * fontScale).sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
                IconButton(
                    onClick = { if (enabled) sendAdjustHvacTemperature(context, targetTemp, step, zone) },
                    modifier = Modifier.size((28f * iconScale).dp),
                ) {
                    Icon(Icons.Filled.KeyboardArrowUp, contentDescription = null, tint = redColor)
                }
            }
        }
    }
}

internal val QuickControlIconBrightnessSun: ImageVector by lazy {
    ImageVector.Builder(
        name = "BrightnessSun",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        path(fill = SolidColor(Color.White)) {
            moveTo(12f, 7f)
            curveTo(9.24f, 7f, 7f, 9.24f, 7f, 12f)
            curveTo(7f, 14.76f, 9.24f, 17f, 17f, 12f)
            curveTo(17f, 9.24f, 14.76f, 7f, 12f, 7f)
            close()
            moveTo(12f, 2f)
            lineTo(12f, 5f)
            moveTo(12f, 19f)
            lineTo(12f, 22f)
            moveTo(2f, 12f)
            lineTo(5f, 12f)
            moveTo(19f, 12f)
            lineTo(22f, 12f)
        }
    }.build()
}

internal val QuickControlIconVolumeSpeaker: ImageVector by lazy {
    ImageVector.Builder(
        name = "VolumeSpeaker",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        path(fill = SolidColor(Color.White)) {
            moveTo(3f, 9f)
            lineTo(3f, 15f)
            lineTo(7f, 15f)
            lineTo(12f, 19f)
            lineTo(12f, 5f)
            lineTo(7f, 9f)
            close()
            moveTo(16.5f, 12f)
            curveTo(16.5f, 10.23f, 15.48f, 8.71f, 14f, 7.97f)
            lineTo(14f, 16.02f)
            curveTo(15.48f, 15.29f, 16.5f, 13.77f, 16.5f, 12f)
            close()
        }
    }.build()
}

internal val QuickControlIconPhoneVector: ImageVector by lazy {
    ImageVector.Builder(
        name = "PhoneVector",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        path(fill = SolidColor(Color.White)) {
            moveTo(6.62f, 10.79f)
            curveTo(8.06f, 13.62f, 10.38f, 15.94f, 13.21f, 17.38f)
            lineTo(15.41f, 15.18f)
            curveTo(15.69f, 14.9f, 16.08f, 14.82f, 16.43f, 14.93f)
            curveTo(17.55f, 15.3f, 18.75f, 15.5f, 20f, 15.5f)
            curveTo(20.55f, 15.5f, 21f, 15.95f, 21f, 16.5f)
            lineTo(21f, 20f)
            curveTo(21f, 20.55f, 20.55f, 21f, 20f, 21f)
            curveTo(10.61f, 21f, 3f, 13.39f, 3f, 4f)
            curveTo(3f, 3.45f, 3.45f, 3f, 4f, 3f)
            lineTo(7.5f, 3f)
            curveTo(8.05f, 3f, 8.5f, 3.45f, 8.5f, 4f)
            curveTo(8.5f, 5.25f, 8.7f, 6.45f, 9.07f, 7.57f)
            curveTo(9.18f, 7.92f, 9.1f, 8.31f, 8.82f, 8.59f)
            lineTo(6.62f, 10.79f)
            close()
        }
    }.build()
}

internal val QuickControlIconNaviVector: ImageVector by lazy {
    ImageVector.Builder(
        name = "NaviVector",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        path(fill = SolidColor(Color.White)) {
            moveTo(12f, 2f)
            lineTo(4.5f, 20.29f)
            lineTo(5.21f, 21f)
            lineTo(12f, 18f)
            lineTo(18.79f, 21f)
            lineTo(19.5f, 20.29f)
            close()
        }
    }.build()
}

internal val QuickControlIconMicVector: ImageVector by lazy {
    ImageVector.Builder(
        name = "MicVector",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        path(fill = SolidColor(Color.White)) {
            moveTo(12f, 14f)
            curveTo(13.66f, 14f, 15f, 12.66f, 15f, 11f)
            lineTo(15f, 5f)
            curveTo(15f, 3.34f, 13.66f, 2f, 12f, 2f)
            curveTo(10.34f, 2f, 9f, 3.34f, 9f, 5f)
            lineTo(9f, 11f)
            curveTo(9f, 12.66f, 10.34f, 14f, 12f, 14f)
            close()
            moveTo(17f, 11f)
            curveTo(17f, 13.76f, 14.76f, 16f, 12f, 16f)
            curveTo(9.24f, 16f, 7f, 13.76f, 7f, 11f)
            lineTo(5f, 11f)
            curveTo(5f, 14.53f, 7.61f, 17.43f, 11f, 17.9f)
            lineTo(11f, 21f)
            lineTo(13f, 21f)
            lineTo(13f, 17.9f)
            curveTo(16.39f, 17.43f, 19f, 14.53f, 19f, 11f)
            lineTo(17f, 11f)
            close()
        }
    }.build()
}
