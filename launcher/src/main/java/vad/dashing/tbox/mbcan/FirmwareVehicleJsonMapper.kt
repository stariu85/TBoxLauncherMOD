package vad.dashing.tbox.mbcan

import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Runtime loader for Android 10 vehicle JSON tables from firmware.
 *
 * Important: `send.json` / `receive.json` contain numeric IDs only.
 * We deliberately avoid heuristic semantic inference (no guessing).
 * Mapping uses:
 * 1) explicit overrides (empty by default),
 * 2) direct identity when requested id exists in firmware tables.
 */
object FirmwareVehicleJsonMapper {
    private const val TAG = "FirmwareVehicleMapper"
    private const val SEND_JSON_PATH = "/system/etc/adayo/vehicle/send.json"
    private const val RECEIVE_JSON_PATH = "/system/etc/adayo/vehicle/receive.json"

    // Direct VHAL telemetry property ids used by Android10VhalRepository.
    const val VHAL_ENGINE_RPM_PROPERTY_ID = 289_414_951 // R_0900_EMS_1_EngineSpd
    const val VHAL_ENGINE_TEMPERATURE_PROPERTY_ID = 289_414_949 // R_0900_EMS1G_EngineCoolantTemperture
    const val VHAL_CAR_SPEED_PROPERTY_ID = 289_414_964 // R_0900_ICM_1_DisplayVehicleSpeed
    const val VHAL_SLA_ON_OFF_STATUS = 289_415_709 // R_0B00_FCM_2_SLAOnOffsts
    const val VHAL_SLA_ON_OFF_REQ = 289_415_947 // T_0B01_IHU_8_SLAOnOffReq
    const val VHAL_AUDIO_MAIN_VOLUME_ID = 557_849_090 // AUDIO_CURRENT_MAIN_VOLUME
    const val VHAL_AUDIO_VOL_VSC_MOD_REQ_ID = 557_849_227 // AUDIO_VOL_VSC_MOD_REQ

    private data class Tables(
        val sendIds: Set<Int>,
        val receiveIds: Set<Int>,
    )

    @Volatile
    private var cached: Tables? = null
    private val emptyTables = Tables(sendIds = emptySet(), receiveIds = emptySet())

    /**
     * Explicit verified translations between legacy mbCAN ids and firmware ids.
     */
    private val explicitWriteIdMap: Map<Int, Int> = mapOf(
        // MBVehicleProperty.eVEHICLE_SET_MFS_HEAT_SWITCH
        MbCanKnownVehiclePropertyId.STEERING_WHEEL_HEAT_SWITCH to 289412679, // T_0401_SET_MFS_Heat
        // MBVehicleProperty.eVEHICLE_SET_WIPER_MAINTENANCE_SWITCH
        MbCanKnownVehiclePropertyId.WIPER_MAINTENANCE_SWITCH to 289412682, // T_0401_SET_Wiper_Maintenance
        // MBVehicleProperty.eVEHICLE_SET_PAS_SWITCH
        MbCanKnownVehiclePropertyId.PARKING_RADAR_SWITCH to 289415942, // T_0B01_SET_PAS_Switch
        // Chassis / ADAS
        MbCanKnownVehiclePropertyId.AVH_SWITCH to 289415945, // T_0B01_AVH_ON_OFF
        MbCanKnownVehiclePropertyId.HDC_SWITCH to 289415944, // T_0B01_HDC_ON_OFF
        MbCanKnownVehiclePropertyId.ESC_OFF_SWITCH to 289415943, // T_0B01_ESCOFF_ON_OFF
        MbCanKnownVehiclePropertyId.LIGHT_CONTROL to 289412613, // T_0405_SET_Lightcontrol
        MbCanKnownVehiclePropertyId.REAR_FOG_LIGHT to 289412612, // T_0405_SET_Rearfoglight
        MbCanKnownVehiclePropertyId.DOOR_AUTO_LOCK to 289412661,
        MbCanKnownVehiclePropertyId.DOOR_IGNOFF_UNLOCK to 289412660,
        MbCanKnownVehiclePropertyId.HEADLIGHTS_HOMELIGHT_DELAY to 289412656,
        MbCanKnownVehiclePropertyId.DRIVER_UNLOCK_MODE to 289412608,
        MbCanKnownVehiclePropertyId.DEFENCES_PROMPT to 289412668,
        MbCanKnownVehiclePropertyId.WIPER_SENSITIVITY to 289412688,
        MbCanKnownVehiclePropertyId.REAR_WIPER to 289412681,
        MbCanKnownVehiclePropertyId.MIRROR_AUTOFOLD to 289412657, // T_0401_IHU_1_DVD_SET_Mirror_Fold
        MbCanKnownVehiclePropertyId.HIGHBEAM_ADJUST to 289412610,
        MbCanKnownVehiclePropertyId.TURN_FLASH_COUNT to 289412665,
        MbCanKnownVehiclePropertyId.ACC_TIME_GAP_SET to 289415938, // T_0B01_IHU_8_TimeGapSet1Req
        MbCanKnownVehiclePropertyId.BSD_SWITCH to 289415055, // T_0901_IHU_3_BSDSwitch
        MbCanKnownVehiclePropertyId.DOW_SWITCH to 289415065,
        MbCanKnownVehiclePropertyId.FCW_SWITCH to 289415937,
        MbCanKnownVehiclePropertyId.ACC_AUTOBRAKE_SW to 289415941,
        MbCanKnownVehiclePropertyId.SAFE_DISTANCE_WARNING to 289415940,
        MbCanKnownVehiclePropertyId.FCW_OPTION to 289415936,
        MbCanKnownVehiclePropertyId.LAS_SENSITIVITY_LEVEL to 289415949,
        MbCanKnownVehiclePropertyId.VEHICLE_TSR_SWITCH to VHAL_SLA_ON_OFF_REQ,
        // HVAC
        MbCanKnownVehiclePropertyId.HVAC_CUSTOM to 289415317, // T_0201_SET_IPMCustom_Air_Conditioning
        MbCanKnownVehiclePropertyId.HVAC_AC_MAX to 289412714, // T_0401_SET_IHU_ACMAXReq
        MbCanKnownVehiclePropertyId.FRONT_WINDSCREEN_HEAT_SWITCH to 289415309, // T_0201_SET_FrontWindscreenHeatiReq
        MbCanKnownVehiclePropertyId.HVAC_FAN_DIRECTION to 289415298, // T_0201_IHU_5_ModeAdjust_Req
        MbCanKnownVehiclePropertyId.HVAC_DEFROSTER_SWITCH to 289415299, // T_0201_IHU_5_RearDefrostSwitch_Req
        MbCanKnownVehiclePropertyId.HVAC_AIR_RECIRCULATION to 289415302, // T_0201_IHU_5_CirculationMode_Req
        MbCanKnownVehiclePropertyId.HVAC_POWER to 289415300, // T_0201_IHU_5_ACRequestCommand
        MbCanKnownVehiclePropertyId.HVAC_AUTO_STATE to 289415311, // T_0201_IHU_5_AutoState
        MbCanKnownVehiclePropertyId.HVAC_SYNC_SWITCH to 289415308, // T_0201_IHU_5_SyncSwtich_Req
        MbCanKnownVehiclePropertyId.HVAC_AQS to 289415310, // T_0201_IHU_5_AnionPurify_Req
        MbCanKnownVehiclePropertyId.HVAC_PM25_MONITORING to 289415310, // T_0201_SET_PM25_MonitoringReq
        MbCanKnownVehiclePropertyId.POWER_FIRST_BREATH to 289412677,
        MbCanKnownVehiclePropertyId.BT_REDUCED_WIND_SPEED to 289412667,
        MbCanKnownVehiclePropertyId.HVAC_VENTILATION_AUTO_SWITCH to 289412704,
        // HUD / Screens
        MbCanKnownVehiclePropertyId.HUD_SWITCH to 289412716,
        MbCanKnownVehiclePropertyId.HUD_HEIGHT to 289412717,
        MbCanKnownVehiclePropertyId.HUD_BRIGHTNESS to 289412719,
        MbCanKnownVehiclePropertyId.HUD_DISPLAY_MODE to 289412718,
        MbCanKnownVehiclePropertyId.HUD_AUTO_BRIGHTNESS to 289412723,
        MbCanKnownVehiclePropertyId.ICM_BRIGHTNESS_MODE to 289415088, // T_0901_IHU_SET_ICMBrightnessMode
        MbCanKnownVehiclePropertyId.ICM_BRIGHTNESS_MANUAL to 289415087, // T_0901_IHU_ICMBrightnessManualAdj
        MbCanKnownVehiclePropertyId.OVERSPEED_ALARM_SET to 289415091, // T_0901_IHU_21_OverspeedAlarm_Set
        // Ambient light
        MbCanKnownVehiclePropertyId.STATIC_EFFECT to 289_412_623,
        MbCanKnownVehiclePropertyId.ATMO_LIGHT_BRIGHT to 289_412_624,
        MbCanKnownVehiclePropertyId.ATMO_LIGHT_COLOR to 289_412_625,
        MbCanKnownVehiclePropertyId.ATMO_LIGHT_BRIGHTNESS to 289_412_626,
        MbCanKnownVehiclePropertyId.SET_64COLOUR to 289_412_627,
        MbCanKnownVehiclePropertyId.WELCOME_LAMP to 289_412_618,
        MbCanKnownVehiclePropertyId.ATMO_LIGHT_ASSOCIATE_DRIVING_MODE to 289_412_619,
        MbCanKnownVehiclePropertyId.MUSICAL_RHYTHM to 289_412_620,
        // Windows / Sunshade / Sunroof
        MbCanKnownVehiclePropertyId.SUNSHADE_POS to 289412652, // T_0403_SET_Abat_VentCMD
        MbCanKnownVehiclePropertyId.SUNROOF_CONTROL to 289412653, // T_0403_SET_PSRFCMD
        MbCanKnownVehiclePropertyId.WINDOW_FL_POS to 289415306, // T_0201_IHU_5_FLWindowCon_Req
        MbCanKnownVehiclePropertyId.WINDOW_FR_POS to 289415307, // T_0201_IHU_5_FRWindowCon_Req
        MbCanKnownVehiclePropertyId.WINDOW_RL_POS to 289415305, // T_0201_IHU_5_LRWindowCon_Req
        MbCanKnownVehiclePropertyId.WINDOW_RR_POS to 289415312, // T_0201_IHU_5_RRWindowCon_Req
        // Seat controls
        MbCanKnownVehiclePropertyId.FRONT_LEFT_SEAT_HEAT_VENT_SWITCH to 289415316, // T_0201_SET_FLSeatHeatVentSwReq
        MbCanKnownVehiclePropertyId.FRONT_RIGHT_SEAT_HEAT_VENT_SWITCH to 289415315, // T_0201_SET_FRSeatHeatVentSwReq
        MbCanKnownVehiclePropertyId.REAR_LEFT_SEAT_HEAT_SWITCH to 289415345, // T_0203_SET_LRSeatHeatVentSwReq
        MbCanKnownVehiclePropertyId.REAR_RIGHT_SEAT_HEAT_SWITCH to 289415344, // T_0203_SET_RRSeatHeatVentSwReq
        MbCanKnownVehiclePropertyId.SEAT_POSITION_STOREREQ to MbCanKnownVehiclePropertyId.SEAT_POSITION_STOREREQ,
        MbCanKnownVehiclePropertyId.SEAT_POSITION_CALLOUTREQ to MbCanKnownVehiclePropertyId.SEAT_POSITION_CALLOUTREQ,
        MbCanKnownVehiclePropertyId.MIRROR_SET_DRIVER_MIRROR_LOCATION to MbCanKnownVehiclePropertyId.MIRROR_SET_DRIVER_MIRROR_LOCATION,
        // Mirror location controls
        MbCanKnownVehiclePropertyId.MIRROR_SET_LMIRROR_LR_LOCATION to MbCanKnownVehiclePropertyId.MIRROR_SET_LMIRROR_LR_LOCATION,
        MbCanKnownVehiclePropertyId.MIRROR_SET_LMIRROR_UD_LOCATION to MbCanKnownVehiclePropertyId.MIRROR_SET_LMIRROR_UD_LOCATION,
        MbCanKnownVehiclePropertyId.MIRROR_SET_RMIRROR_LR_LOCATION to MbCanKnownVehiclePropertyId.MIRROR_SET_RMIRROR_LR_LOCATION,
        MbCanKnownVehiclePropertyId.MIRROR_SET_RMIRROR_UD_LOCATION to MbCanKnownVehiclePropertyId.MIRROR_SET_RMIRROR_UD_LOCATION,
        // Car settings (drive/eps)
        MbCanKnownVehiclePropertyId.VEHICLE_PROPERTY_EPS_MODE to 289412662, // T_0401_IHU_1_DVD_SET_EPSmode
        MbCanKnownVehiclePropertyId.VEHICLE_DRIVEMODE to 289412695, // T_0401_IHU_9_DriveMode
        MbCanKnownVehiclePropertyId.VEHICLE_DRIVEMODE_6DCT_WET to 289412692, // T_0401_IHU_9_DriveMode_6DCT_Wet
        // MBVehicleProperty.eVEHICLE_PROPERTY_TJA_ICA
        MbCanKnownVehiclePropertyId.TJA_ICA to 289415939, // T_0B01_IHU_8_TJA_ICA_ON_OFF
        // MBVehicleProperty.eVEHICLE_PROPERTY_LAS_MODE_SELECTION
        MbCanKnownVehiclePropertyId.LAS_MODE_SELECTION to 289415946, // T_0B01_IHU_8_LDWLKA_LaneAssit_TypeReq
        // MBVehicleProperty.eVEHICLE_PROPERTY_ID_HEADLIGHTS_SWITCH (HMA, 19)
        MbCanKnownVehiclePropertyId.HMA_SWITCH to 289415948, // T_0B01_IHU_8_HMAOnOffReq
        // MBVehicleProperty.eVEHICLE_TSR_SWITCH (legacy)
        MbCanKnownVehiclePropertyId.TSR_SWITCH to 289415948,
    )

    /**
     * Separate map for audio properties: MBAudioProperty ordinals collide with MBVehicleProperty
     * (VOLUME=2 collides with DOOR_IGNOFF_UNLOCK=2, VOLUME_SPEED=13 collides with DOW_SWITCH=13).
     */
    private val explicitAudioWriteIdMap: Map<Int, Int> = mapOf(
        MbCanKnownAudioPropertyId.VOLUME to VHAL_AUDIO_MAIN_VOLUME_ID,
        MbCanKnownAudioPropertyId.VOLUME_SPEED to VHAL_AUDIO_VOL_VSC_MOD_REQ_ID,
    )

    private val explicitAudioReadIdMap: Map<Int, Int> = mapOf(
        MbCanKnownAudioPropertyId.VOLUME to VHAL_AUDIO_MAIN_VOLUME_ID,
        MbCanKnownAudioPropertyId.VOLUME_SPEED to VHAL_AUDIO_VOL_VSC_MOD_REQ_ID,
    )

    private val explicitReadIdMap: Map<Int, Int> = mapOf(
        // MBVehicleProperty.eVEHICLE_SET_MFS_HEAT_SWITCH
        MbCanKnownVehiclePropertyId.STEERING_WHEEL_HEAT_SWITCH to 289412111, // R_0400_RBCM_MFS_HeatSts
        // MBVehicleProperty.eVEHICLE_SET_WIPER_MAINTENANCE_SWITCH
        MbCanKnownVehiclePropertyId.WIPER_MAINTENANCE_SWITCH to 289412194, // R_0400_CEM_Wiper_MaintenanceSts
        // MBVehicleProperty.eVEHICLE_SET_PAS_SWITCH
        MbCanKnownVehiclePropertyId.PARKING_RADAR_SWITCH to 289412233, // R_0400_CEM_RAD1_Pas_Switch
        // Chassis / ADAS
        MbCanKnownVehiclePropertyId.AVH_SWITCH to 289412184, // R_0400_ESP_3_AVHSts
        MbCanKnownVehiclePropertyId.HDC_SWITCH to 289412117, // R_0400_ESP_1_HDCCtrlSts
        MbCanKnownVehiclePropertyId.ESC_OFF_SWITCH to 289412118, // R_0400_ESP_1_VDCControlSts
        MbCanKnownVehiclePropertyId.LIGHT_CONTROL to 289412613, // T_0405_SET_Lightcontrol
        MbCanKnownVehiclePropertyId.REAR_FOG_LIGHT to 289412136, // R_0400_CEM_2_RearFogLightSts
        MbCanKnownVehiclePropertyId.DOOR_AUTO_LOCK to 289412149,
        MbCanKnownVehiclePropertyId.DOOR_IGNOFF_UNLOCK to 289412143,
        MbCanKnownVehiclePropertyId.HEADLIGHTS_HOMELIGHT_DELAY to 289412130,
        MbCanKnownVehiclePropertyId.DRIVER_UNLOCK_MODE to 289412214,
        MbCanKnownVehiclePropertyId.DEFENCES_PROMPT to 289412144,
        MbCanKnownVehiclePropertyId.WIPER_SENSITIVITY to 289412140,
        MbCanKnownVehiclePropertyId.REAR_WIPER to 289412193,
        MbCanKnownVehiclePropertyId.MIRROR_AUTOFOLD to 289412131, // R_0400_CEM_2_Mirror_Fold_Sts
        MbCanKnownVehiclePropertyId.HIGHBEAM_ADJUST to 289412261,
        MbCanKnownVehiclePropertyId.TURN_FLASH_COUNT to 289412257,
        MbCanKnownVehiclePropertyId.ACC_TIME_GAP_SET to 289415687, // R_0B00_FRM_3_TimeGapSet_ICM
        MbCanKnownVehiclePropertyId.BSD_SWITCH to 289415723, // R_0B00_SRR_1_BSDState
        MbCanKnownVehiclePropertyId.DOW_SWITCH to 289415729,
        MbCanKnownVehiclePropertyId.FCW_SWITCH to 289415696,
        MbCanKnownVehiclePropertyId.ACC_AUTOBRAKE_SW to 289415698,
        MbCanKnownVehiclePropertyId.SAFE_DISTANCE_WARNING to 289415699,
        MbCanKnownVehiclePropertyId.FCW_OPTION to 289415697,
        MbCanKnownVehiclePropertyId.LAS_SENSITIVITY_LEVEL to 289415707,
        MbCanKnownVehiclePropertyId.VEHICLE_TSR_SWITCH to VHAL_SLA_ON_OFF_STATUS,
        // HVAC
        MbCanKnownVehiclePropertyId.HVAC_CUSTOM to 289415186, // R_0200_CEM_IPM_Custom_Air_Conditioning
        MbCanKnownVehiclePropertyId.HVAC_AC_MAX to 289412209, // R_0400_CEM_IPM_3_ACMAXReq_Sts
        MbCanKnownVehiclePropertyId.FRONT_WINDSCREEN_HEAT_SWITCH to 289412114, // R_0400_RBCM_FGHeat_Request_CommandFeedb
        MbCanKnownVehiclePropertyId.HVAC_FAN_DIRECTION to 289415174, // R_0200_CEM_IPM_FrontBlowModeSts
        MbCanKnownVehiclePropertyId.HVAC_DEFROSTER_SWITCH to 289415177, // R_0200_CEM_IPM_RearDefrosts
        MbCanKnownVehiclePropertyId.HVAC_AIR_RECIRCULATION to 289415172, // R_0200_CEM_IPM_RecyMode
        MbCanKnownVehiclePropertyId.HVAC_POWER to 289415180, // R_0200_CEM_IPM_AC_DisplaySts
        MbCanKnownVehiclePropertyId.HVAC_AUTO_STATE to 289415182, // R_0200_CEM_IPM_FrontAutoACSts
        MbCanKnownVehiclePropertyId.HVAC_SYNC_SWITCH to 289415181, // R_0200_CEM_IPM_SyncSts
        MbCanKnownVehiclePropertyId.HVAC_AQS to 289415191, // R_0200_CEM_IPM_AnionPurify
        MbCanKnownVehiclePropertyId.HVAC_PM25_MONITORING to 289415175, // R_0200_CEM_IPM_PM25_MonitoringSts
        MbCanKnownVehiclePropertyId.POWER_FIRST_BREATH to 289415188,
        MbCanKnownVehiclePropertyId.BT_REDUCED_WIND_SPEED to 289415190,
        MbCanKnownVehiclePropertyId.HVAC_VENTILATION_AUTO_SWITCH to 289415187,
        // HUD / Screens
        MbCanKnownVehiclePropertyId.HUD_SWITCH to 289412235,
        MbCanKnownVehiclePropertyId.HUD_HEIGHT to 289412236,
        MbCanKnownVehiclePropertyId.HUD_BRIGHTNESS to 289412238,
        MbCanKnownVehiclePropertyId.HUD_DISPLAY_MODE to 289412239,
        MbCanKnownVehiclePropertyId.HUD_AUTO_BRIGHTNESS to 289412243,
        MbCanKnownVehiclePropertyId.ICM_BRIGHTNESS_MODE to 289415088,
        MbCanKnownVehiclePropertyId.ICM_BRIGHTNESS_MANUAL to 289415087,
        MbCanKnownVehiclePropertyId.OVERSPEED_ALARM_SET to 289415091,
        // Ambient light
        MbCanKnownVehiclePropertyId.SET_64COLOUR to 289_412_156,
        MbCanKnownVehiclePropertyId.WELCOME_LAMP to 289_412_166,
        MbCanKnownVehiclePropertyId.MUSICAL_RHYTHM to 289_412_168,
        MbCanKnownVehiclePropertyId.ATMO_LIGHT_ASSOCIATE_DRIVING_MODE to 289_412_167,
        MbCanKnownVehiclePropertyId.STATIC_EFFECT to 289_412_158,
        MbCanKnownVehiclePropertyId.ATMO_LIGHT_BRIGHT to 289_412_159,
        MbCanKnownVehiclePropertyId.ATMO_LIGHT_COLOR to 289_412_160,
        MbCanKnownVehiclePropertyId.ATMO_LIGHT_BRIGHTNESS to 289_412_161,
        // Windows / Sunshade / Sunroof
        MbCanKnownVehiclePropertyId.SUNSHADE_POS to 289412302, // R_0402_CEM_Abat_VentCMDSts
        MbCanKnownVehiclePropertyId.SUNROOF_CONTROL to 289412303, // R_0402_CEM_PSRFCMDSts
        MbCanKnownVehiclePropertyId.WINDOW_FL_POS to 289412305, // R_0402_CEM_4_FL_WIN_Position
        MbCanKnownVehiclePropertyId.WINDOW_FR_POS to 289412308, // R_0402_CEM_4_FR_WIN_Position
        MbCanKnownVehiclePropertyId.WINDOW_RL_POS to 289412307, // R_0402_CEM_4_RL_WIN_Position
        MbCanKnownVehiclePropertyId.WINDOW_RR_POS to 289412306, // R_0402_CEM_4_RR_WIN_Position
        // Seat states
        MbCanKnownVehiclePropertyId.FRONT_LEFT_SEAT_HEAT_VENT_SWITCH to 289415193, // R_0200_CEM_IPM_FLSeatHeatVentSwSts
        MbCanKnownVehiclePropertyId.FRONT_RIGHT_SEAT_HEAT_VENT_SWITCH to 289415192, // R_0200_CEM_IPM_FRSeatHeatVentSwSts
        MbCanKnownVehiclePropertyId.REAR_LEFT_SEAT_HEAT_SWITCH to 289415203, // R_0202_RBCM_2_LRSeatHeatVentSwSts
        MbCanKnownVehiclePropertyId.REAR_RIGHT_SEAT_HEAT_SWITCH to 289415202, // R_0202_RBCM_2__RRSeatHeatVentSwSts
        // Car settings (drive/eps)
        MbCanKnownVehiclePropertyId.VEHICLE_PROPERTY_EPS_MODE to 289412124, // R_0400_EPS_1_EPSModeSts
        MbCanKnownVehiclePropertyId.VEHICLE_DRIVEMODE to 289412123, // R_0400_TCU_G_DriverMode_7
        MbCanKnownVehiclePropertyId.VEHICLE_DRIVEMODE_6DCT_WET to 289412692, // T_0401_IHU_9_DriveMode_6DCT_Wet
        // MBVehicleProperty.eVEHICLE_PROPERTY_TJA_ICA
        MbCanKnownVehiclePropertyId.TJA_ICA to 289415716, // R_0B00_FCM_2_TJA_ICA_ON_OFF_Sts
        // MBVehicleProperty.eVEHICLE_PROPERTY_LAS_MODE_SELECTION
        MbCanKnownVehiclePropertyId.LAS_MODE_SELECTION to 289415706, // R_0B00_FCM_2_LDWLKA_LaneAssitfeedback
        // MBVehicleProperty.eVEHICLE_PROPERTY_ID_HEADLIGHTS_SWITCH (HMA, 19)
        MbCanKnownVehiclePropertyId.HMA_SWITCH to 289415702, // R_0B00_FCM_2_HMAOnOffsts
    )

    fun resolveWritePropertyId(requestedPropertyId: Int): Int? {
        explicitWriteIdMap[requestedPropertyId]?.let { return it }
        val tables = loadTables() ?: return null
        return requestedPropertyId.takeIf { tables.sendIds.contains(it) }
    }

    fun resolveAudioWritePropertyId(requestedPropertyId: Int): Int? =
        explicitAudioWriteIdMap[requestedPropertyId]

    fun resolveAudioReadPropertyId(requestedPropertyId: Int): Int? =
        explicitAudioReadIdMap[requestedPropertyId]

    fun resolveWindowWritePropertyIds(logicalId: Int): List<Int>? {
        if (logicalId == MbCanKnownVehiclePropertyId.WINDOW_POS) {
            return listOf(
                explicitWriteIdMap.getValue(MbCanKnownVehiclePropertyId.WINDOW_FL_POS),
                explicitWriteIdMap.getValue(MbCanKnownVehiclePropertyId.WINDOW_FR_POS),
                explicitWriteIdMap.getValue(MbCanKnownVehiclePropertyId.WINDOW_RL_POS),
                explicitWriteIdMap.getValue(MbCanKnownVehiclePropertyId.WINDOW_RR_POS),
            )
        }
        if (logicalId in BodyComfortWrite.WINDOW_PANE_IDS) {
            return listOf(explicitWriteIdMap.getValue(logicalId))
        }
        return null
    }

    fun resolveReadPropertyId(requestedPropertyId: Int): Int? {
        explicitReadIdMap[requestedPropertyId]?.let { return it }
        val tables = loadTables() ?: return null
        return requestedPropertyId.takeIf { tables.receiveIds.contains(it) }
    }

    private fun loadTables(): Tables? {
        cached?.let { return it }
        synchronized(this) {
            cached?.let { return it }
            val sendFile = File(SEND_JSON_PATH)
            val receiveFile = File(RECEIVE_JSON_PATH)
            if (!sendFile.isFile || !receiveFile.isFile) {
                Log.w(TAG, "Vehicle json files not found: $SEND_JSON_PATH / $RECEIVE_JSON_PATH")
                cached = emptyTables
                return emptyTables
            }
            val sendIds = runCatching { parseSendIds(sendFile.readText()) }.getOrElse {
                Log.e(TAG, "Failed to parse send.json: ${it.message}")
                emptySet()
            }
            val receiveIds = runCatching { parseReceiveIds(receiveFile.readText()) }.getOrElse {
                Log.e(TAG, "Failed to parse receive.json: ${it.message}")
                emptySet()
            }
            val tables = Tables(sendIds = sendIds, receiveIds = receiveIds)
            cached = tables
            return tables
        }
    }

    private fun parseSendIds(raw: String): Set<Int> {
        val root = JSONObject(raw)
        val send = root.optJSONArray("SendJSON") ?: JSONArray()
        val ids = linkedSetOf<Int>()
        for (i in 0 until send.length()) {
            val funcObj = send.optJSONObject(i) ?: continue
            val cmdMap = funcObj.optJSONArray("CmdMap") ?: continue
            for (j in 0 until cmdMap.length()) {
                val cmdObj = cmdMap.optJSONObject(j) ?: continue
                val cmdData = cmdObj.optJSONArray("cmdData") ?: continue
                for (k in 0 until cmdData.length()) {
                    val cd = cmdData.optJSONObject(k) ?: continue
                    val sendData = cd.optJSONArray("sendData") ?: continue
                    for (z in 0 until sendData.length()) {
                        val item = sendData.optJSONObject(z) ?: continue
                        item.takeIf { it.has("ID") }?.optInt("ID")?.let { ids.add(it) }
                    }
                }
            }
        }
        return ids
    }

    private fun parseReceiveIds(raw: String): Set<Int> {
        val root = JSONObject(raw)
        val receive = root.optJSONArray("ReceiveJSON") ?: JSONArray()
        val ids = linkedSetOf<Int>()
        for (i in 0 until receive.length()) {
            val funcObj = receive.optJSONObject(i) ?: continue
            val cmdMap = funcObj.optJSONArray("CmdMap") ?: continue
            for (j in 0 until cmdMap.length()) {
                val cmdObj = cmdMap.optJSONObject(j) ?: continue
                val rcvMap = cmdObj.optJSONArray("RcvMap") ?: continue
                for (k in 0 until rcvMap.length()) {
                    val item = rcvMap.optJSONObject(k) ?: continue
                    item.takeIf { it.has("ID") }?.optInt("ID")?.let { ids.add(it) }
                }
            }
        }
        return ids
    }
}
