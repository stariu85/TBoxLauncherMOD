package vad.dashing.tbox.mbcan

import vad.dashing.tbox.mbcan.MbCanKnownVehiclePropertyId.HVAC_TEMPERATURE
import vad.dashing.tbox.mbcan.MbCanKnownVehiclePropertyId.SYSTEM_REBOOT


/**
 * Catalog of mbCAN capabilities collected from vendor apps in the mbCAN workspace.
 * These lists are used as a reference/spec and do not imply automatic subscription.
 */
enum class MbCanConfidence {
    CONFIRMED_IN_APP_CALLS,
    DECLARED_IN_API
}

data class MbCanTelemetryParam(
    val domain: String,
    val name: String,
    val dataType: String,
    val confidence: MbCanConfidence
)

data class MbCanControlParam(
    val domain: String,
    val name: String,
    val property: String,
    val confidence: MbCanConfidence
)

sealed class MbCanCommandPolicy {
    data class ToggleBinary(
        val offValue: Int,
        val onValue: Int,
        val unknownFallbackValue: Int = onValue
    ) : MbCanCommandPolicy()

    /** Front windscreen blow (not heated glass) — [MBFrontDefrostingView] / [AcFragment] ib_front_defrosting. */
    data object ToggleHvacFrontDefrost : MbCanCommandPolicy()

    data class SetExact(
        val allowedValues: Set<Int>
    ) : MbCanCommandPolicy()

    data class SetRange(
        val allowedValues: IntRange
    ) : MbCanCommandPolicy()

    /** A9 writes via [MbCanEngineFacade.canSetWindowStatus]; A10 writes VHAL window commands. */
    data object SetWindowPosition : MbCanCommandPolicy()
}

data class MbCanCommandSpec(
    val propertyId: Int,
    val policy: MbCanCommandPolicy,
    val refreshSignal: MbCanSignal? = null
)

object MbCanCatalog {
    val telemetry: List<MbCanTelemetryParam> = listOf(
        MbCanTelemetryParam("Powertrain", "Vehicle speed", "eMBCAN_VEHICLE_SPEED", MbCanConfidence.CONFIRMED_IN_APP_CALLS),
        MbCanTelemetryParam("Powertrain", "Vehicle gear", "eMBCAN_VEHICLE_GEAR", MbCanConfidence.CONFIRMED_IN_APP_CALLS),
        MbCanTelemetryParam("Powertrain", "Vehicle engine", "eMBCAN_VEHICLE_ENGINE", MbCanConfidence.CONFIRMED_IN_APP_CALLS),
        MbCanTelemetryParam("Powertrain", "Vehicle engine+gear", "eMBCAN_VEHICLE_ENGINE_GEAR", MbCanConfidence.CONFIRMED_IN_APP_CALLS),
        MbCanTelemetryParam("Powertrain", "EBS SOC", "eMBCAN_VEHICLE_EBS_SOC", MbCanConfidence.CONFIRMED_IN_APP_CALLS),
        MbCanTelemetryParam("Powertrain", "Consumption", "eMBCAN_VEHICLE_CONSUMPTION", MbCanConfidence.CONFIRMED_IN_APP_CALLS),
        MbCanTelemetryParam("Powertrain", "Inverter status", "eMBCAN_VEHICLE_INVERTER_STATUS", MbCanConfidence.CONFIRMED_IN_APP_CALLS),
        MbCanTelemetryParam("Body/BCM", "Door", "eMBCAN_VEHICLE_DOOR", MbCanConfidence.CONFIRMED_IN_APP_CALLS),
        MbCanTelemetryParam("Body/BCM", "BCM status", "eMBCAN_VEHICLE_BCM_STATUS", MbCanConfidence.CONFIRMED_IN_APP_CALLS),
        MbCanTelemetryParam("Body/BCM", "Seat belt status", "eMBCAN_SEAT_BELT_STATUS", MbCanConfidence.CONFIRMED_IN_APP_CALLS),
        MbCanTelemetryParam("Body/BCM", "Seat status", "eMBCAN_SEAT_STATUS", MbCanConfidence.CONFIRMED_IN_APP_CALLS),
        MbCanTelemetryParam("Body/BCM", "WPC status", "eMBCAN_WPC_STATUS", MbCanConfidence.CONFIRMED_IN_APP_CALLS),
        MbCanTelemetryParam("Climate", "PM2.5", "eMBCAN_PM25INFO", MbCanConfidence.CONFIRMED_IN_APP_CALLS),
        MbCanTelemetryParam("Climate", "AQS status", "eMBCAN_VEHICLE_AQS_STATUS", MbCanConfidence.CONFIRMED_IN_APP_CALLS),
        MbCanTelemetryParam("ADAS", "Radar sensor", "eMBCAN_RADARSENSOR", MbCanConfidence.CONFIRMED_IN_APP_CALLS),
        MbCanTelemetryParam("ADAS", "RCTA alarm", "eMBCAN_RCTA_ALARM", MbCanConfidence.CONFIRMED_IN_APP_CALLS),
        MbCanTelemetryParam("ADAS", "BSD alarm", "eMBCAN_BSD_ALARM", MbCanConfidence.CONFIRMED_IN_APP_CALLS),
        MbCanTelemetryParam("ADAS", "DOW alarm", "eMBCAN_DOW_ALARM", MbCanConfidence.CONFIRMED_IN_APP_CALLS),
        MbCanTelemetryParam("ADAS", "LKA status", "eMBCAN_VEHICLE_LKA_STATUS", MbCanConfidence.CONFIRMED_IN_APP_CALLS),
        MbCanTelemetryParam("ADAS", "FRM info", "eMBCAN_VEHICLE_FRM_INFO", MbCanConfidence.CONFIRMED_IN_APP_CALLS),
        MbCanTelemetryParam("Multimedia", "Audio cfg", "eMBCAN_CFG_AUDIO", MbCanConfidence.CONFIRMED_IN_APP_CALLS),
        MbCanTelemetryParam("Multimedia", "Vehicle cfg", "eMBCAN_CFG_VEHICLE", MbCanConfidence.CONFIRMED_IN_APP_CALLS),
        MbCanTelemetryParam("Multimedia", "DMS cfg", "eMBCAN_CFG_DMS", MbCanConfidence.CONFIRMED_IN_APP_CALLS),
        MbCanTelemetryParam("EV/Charge", "Charging reserve", "eMBCAN_CHARGING_RESERVE", MbCanConfidence.CONFIRMED_IN_APP_CALLS),
        MbCanTelemetryParam("System", "System mode", "eMBCAN_SYSTEMMODE", MbCanConfidence.CONFIRMED_IN_APP_CALLS),
        MbCanTelemetryParam("System", "Hard key", "eMBCAN_HARDKEY", MbCanConfidence.CONFIRMED_IN_APP_CALLS),
        MbCanTelemetryParam("System", "Upgrade progress", "eMBCAN_UPGRADE_PROGRESS", MbCanConfidence.CONFIRMED_IN_APP_CALLS),
        MbCanTelemetryParam("System", "DVR status", "eMBCAN_DVR_STATUS", MbCanConfidence.CONFIRMED_IN_APP_CALLS),
        MbCanTelemetryParam("System", "DVR params", "eMBCAN_VEHICLE_DVR_PARAM", MbCanConfidence.CONFIRMED_IN_APP_CALLS),
        MbCanTelemetryParam("System", "DTC", "eMBCAN_DTC", MbCanConfidence.DECLARED_IN_API),
        MbCanTelemetryParam("System", "External temp raw", "eMBCAN_VEHICLE_EXTERNAL_TEMP_RAW", MbCanConfidence.DECLARED_IN_API),
        MbCanTelemetryParam("System", "ICM drive info", "eMBCAN_VEHICLE_ICM_DRIVE_INFO", MbCanConfidence.DECLARED_IN_API)
    )

    val controls: List<MbCanControlParam> = listOf(
        MbCanControlParam("Powertrain", "Drive mode", "eVEHICLE_DRIVEMODE", MbCanConfidence.CONFIRMED_IN_APP_CALLS),
        MbCanControlParam("Powertrain", "Power mode", "eVEHICLE_POWERMODE", MbCanConfidence.CONFIRMED_IN_APP_CALLS),
        MbCanControlParam("Powertrain", "AVH switch", "eVEHICLE_AVH_SWITCH", MbCanConfidence.CONFIRMED_IN_APP_CALLS),
        MbCanControlParam("Powertrain", "HDC switch", "eVEHICLE_HDC_SWITCH", MbCanConfidence.CONFIRMED_IN_APP_CALLS),
        MbCanControlParam("Powertrain", "ESC off switch", "eVEHICLE_ESCOFF_SWITCH", MbCanConfidence.CONFIRMED_IN_APP_CALLS),
        MbCanControlParam("Powertrain", "ISS switch", "eVEHICLE_ISS_SWITCH", MbCanConfidence.CONFIRMED_IN_APP_CALLS),
        MbCanControlParam("EV/Charge", "Wireless phone charging switch", "eVEHICLE_CHG_WIRELESS_SWITCH", MbCanConfidence.DECLARED_IN_API),
        MbCanControlParam("Body/BCM", "Door auto lock", "eVEHICLE_PROPERTY_DOOR_AUTO_LOCK", MbCanConfidence.CONFIRMED_IN_APP_CALLS),
        MbCanControlParam("Body/BCM", "Ignition-off unlock", "eVEHICLE_PROPERTY_DOOR_IGNOFF_UNLOCK", MbCanConfidence.CONFIRMED_IN_APP_CALLS),
        MbCanControlParam("Body/BCM", "Mirror reverse turn location", "eVEHICLE_SET_MIRROR_REVERSE_TURN_LOC", MbCanConfidence.CONFIRMED_IN_APP_CALLS),
        MbCanControlParam("Climate", "HVAC power", "eVEHICLE_PROPERTY_HVAC_POWER", MbCanConfidence.CONFIRMED_IN_APP_CALLS),
        MbCanControlParam("Climate", "HVAC auto", "eHVAC_AUTO_STATE", MbCanConfidence.CONFIRMED_IN_APP_CALLS),
        MbCanControlParam("Climate", "HVAC fan speed", "eVEHICLE_PROPERTY_HVAC_FAN_SPEED", MbCanConfidence.CONFIRMED_IN_APP_CALLS),
        MbCanControlParam("Climate", "HVAC air recirculation", "eVEHICLE_PROPERTY_HVAC_AIR_RECIRCULATION", MbCanConfidence.DECLARED_IN_API),
        MbCanControlParam("Climate", "PM25 display source", "eVEHICLE_PM25_DISPLAY_TOGGLE", MbCanConfidence.DECLARED_IN_API),
        MbCanControlParam("Climate", "UV lamp request", "eVEHICLE_UV_LAMP_REQ", MbCanConfidence.DECLARED_IN_API),
        MbCanControlParam("Climate", "Sterilize strength request", "eVEHICLE_STERILIZE_STRENGTH_REQ", MbCanConfidence.DECLARED_IN_API),
        MbCanControlParam("Climate", "HVAC front defrost blow", "eVEHICLE_PROPERTY_HVAC_FAN_DIRECTION", MbCanConfidence.CONFIRMED_IN_APP_CALLS),
        MbCanControlParam("Climate", "HVAC temperature (driver)", "eVEHICLE_PROPERTY_HVAC_TEMPERATURE", MbCanConfidence.CONFIRMED_IN_APP_CALLS),
        MbCanControlParam("Climate", "HVAC temperature (passenger)", "eHVAC_FR_TEMPERATURE", MbCanConfidence.CONFIRMED_IN_APP_CALLS),
        MbCanControlParam("Climate", "Fragrance switch", "eVEHICLE_PROPERTY_FRAGRANCE_SWITCH", MbCanConfidence.CONFIRMED_IN_APP_CALLS),
        MbCanControlParam("ADAS", "FCW switch", "eFCW_SWTICH", MbCanConfidence.CONFIRMED_IN_APP_CALLS),
        MbCanControlParam("ADAS", "Auto brake switch", "eVEHICLE_PROPERTY_ACC_AUTOBRAKE_SW", MbCanConfidence.CONFIRMED_IN_APP_CALLS),
        MbCanControlParam("ADAS", "LKA sensitivity", "eVEHICLE_PROPERTY_LAS_SENSITIVITY_LEVEL", MbCanConfidence.CONFIRMED_IN_APP_CALLS),
        MbCanControlParam("Multimedia", "EQ mode", "eAUDIO_PROPERTY_EQMODE", MbCanConfidence.CONFIRMED_IN_APP_CALLS),
        MbCanControlParam("Multimedia", "Media volume key mode", "eAUDIO_PROPERTY_VOLUME_KEY", MbCanConfidence.CONFIRMED_IN_APP_CALLS),
        MbCanControlParam("Multimedia", "Volume vs speed", "eAUDIO_PROPERTY_VOLUME_SPEED", MbCanConfidence.CONFIRMED_IN_APP_CALLS),
        MbCanControlParam("Multimedia", "AVM language", "eAVM_SET_LANG", MbCanConfidence.CONFIRMED_IN_APP_CALLS),
        MbCanControlParam("System", "System reboot", "eSYSTEM_REBOOT", MbCanConfidence.CONFIRMED_IN_APP_CALLS),
        MbCanControlParam("System", "ICM brightness mode", "eVEHICLE_SET_ICM_BRIGHTNESS_MODE", MbCanConfidence.CONFIRMED_IN_APP_CALLS),
        MbCanControlParam("System", "Steering wheel heating switch", "eVEHICLE_SET_MFS_HEAT_SWITCH", MbCanConfidence.CONFIRMED_IN_APP_CALLS),
        MbCanControlParam("System", "Wiper maintenance switch", "eVEHICLE_SET_WIPER_MAINTENANCE_SWITCH", MbCanConfidence.CONFIRMED_IN_APP_CALLS),
        MbCanControlParam("System", "Parking radar switch", "eVEHICLE_SET_PAS_SWITCH", MbCanConfidence.CONFIRMED_IN_APP_CALLS)
    )
}

object MbCanKnownVehiclePropertyId {
    // MBVehicleProperty.eVEHICLE_SET_MFS_HEAT_SWITCH.
    const val STEERING_WHEEL_HEAT_SWITCH = 188
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eVEHICLE_SET_WIPER_MAINTENANCE_SWITCH]. */
    const val WIPER_MAINTENANCE_SWITCH = 185
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eVEHICLE_WIPER_SENSITIVITY]. */
    const val WIPER_SENSITIVITY = 191
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eVEHICLE_SET_PAS_SWITCH]. */
    const val PARKING_RADAR_SWITCH = 218
    /** [canSetVehicleParam] value: parking radar on. */
    const val PARKING_RADAR_SWITCH_VALUE_ON = 2
    /** Same property: parking radar off. */
    const val PARKING_RADAR_SWITCH_VALUE_OFF = 1
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eVHEICEL_FRONTWINDSCREEN_HEAT] */
    const val FRONT_WINDSCREEN_HEAT_SWITCH = 316
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eVEHICLE_PROPERTY_HVAC_DEFROSTER] — rear window + mirrors. */
    const val HVAC_DEFROSTER_SWITCH = 41
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eVEHICLE_PROPERTY_HVAC_AIR_RECIRCULATION] — property id. */
    const val HVAC_AIR_RECIRCULATION = 39
    /** [canSetVehicleParam]/[canGetVehicleParam] value: recirculation on. */
    const val HVAC_AIR_RECIRCULATION_VALUE_ON = 1
    /** Same property: recirculation off. */
    const val HVAC_AIR_RECIRCULATION_VALUE_OFF = 2
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eVEHICLE_PROPERTY_HVAC_TEMPERATURE] — driver zone; raw = °C × 10. */
    const val HVAC_TEMPERATURE = 37
    /**
     * [com.mengbo.mbCan.defines.MBVehicleProperty.eHVAC_FR_TEMPERATURE] — passenger (front-right) zone;
     * raw = °C × 10 (same scale as [HVAC_TEMPERATURE]). Confirmed in OEM MB_ACSettings.
     */
    const val HVAC_FR_TEMPERATURE = 111
    /** OEM AC range: Lo=16.0°C … Hi=30.0°C, step 0.5°C → raw step 5. */
    const val HVAC_TEMPERATURE_RAW_MIN = 160
    const val HVAC_TEMPERATURE_RAW_MAX = 300
    const val HVAC_TEMPERATURE_RAW_STEP = 5
    const val HVAC_TEMPERATURE_RAW_PER_CELSIUS = 10
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eVEHICLE_PROPERTY_HVAC_POWER] — AC compressor; 1 off, 2 on. */
    const val HVAC_POWER = 36
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eHVAC_AUTO_STATE] — AUTO mode; 1 off, 2 on. */
    const val HVAC_AUTO_STATE = 110
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eSYNCSWTICH_REQ] — dual/sync mode; 1 off, 2 on. */
    const val HVAC_SYNC_SWITCH = 94
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eVEHICLE_PROPERTY_HVAC_AQS] — AQS / PM2.5 air purifier switch; 1 off, 2 on. */
    const val HVAC_AQS = 42
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eVEHICLE_SET_PM25_MONITORING] — PM2.5 air purifier switch; 1 off, 2 on. */
    const val HVAC_PM25_MONITORING = 166
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eVEHICLE_PROPERTY_HVAC_FAN_DIRECTION] — blow mode. */
    const val HVAC_FAN_DIRECTION = 40
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eVEHICLE_PROPERTY_HVAC_FAN_SPEED]. */
    const val HVAC_FAN_SPEED = 38
    /** mbCAN blow modes (Android 9 [MBFrontDefrostingView]). */
    const val HVAC_FAN_DIRECTION_FACE = 1
    const val HVAC_FAN_DIRECTION_FOOT = 2
    const val HVAC_FAN_DIRECTION_FACE_FOOT = 3
    const val HVAC_FAN_DIRECTION_DEFROST = 4
    const val HVAC_FAN_DIRECTION_DEFROST_FOOT = 5
    /** VHAL blow modes (Android 10 [AcFragment.mWindModeIds]). */
    const val HVAC_FAN_DIRECTION_VHAL_FACE = 0
    const val HVAC_FAN_DIRECTION_VHAL_DEFROST_FOOT = 3
    const val HVAC_FAN_DIRECTION_VHAL_DEFROST = 4
    /**
     * [com.mengbo.mbCan.defines.MBVehicleProperty.eVEHICLE_PLG_CONTROL] — power liftgate.
     * Stock [MBVehicleManager.openClosePlgControl]: write 1, then reset to 0 after ~100ms.
     */
    const val VEHICLE_PLG_CONTROL = 134
    const val VEHICLE_PLG_CONTROL_RESET = 0
    const val VEHICLE_PLG_CONTROL_OPEN_CLOSE = 1
    const val VEHICLE_PLG_CONTROL_PAUSE = 2
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eVEHICLE_CHG_WIRELESS_SWITCH] — 1 off, 2 on. */
    const val CHG_WIRELESS_SWITCH = 264
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eVEHICLE_PROPERTY_STEERING_MODE] — 0–6. */
    const val VEHICLE_PROPERTY_STEERING_MODE = 24
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eVEHICLE_PROPERTY_EPS_MODE] — 0–6. */
    const val VEHICLE_PROPERTY_EPS_MODE = 25
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eSYSTEM_MODE] — 0–6. */
    const val SYSTEM_MODE = 73
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eSYSTEM_REBOOT] — head unit reboot via [canSetVehicleParam]. */
    const val SYSTEM_REBOOT = 74
    /** Value written to [SYSTEM_REBOOT] to request HU reboot. */
    const val SYSTEM_REBOOT_VALUE = 1
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eVEHICLE_DRIVEMODE] — 0–6. */
    const val VEHICLE_DRIVEMODE = 145
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eVEHICLE_POWERMODE] — 0–6. */
    const val VEHICLE_POWERMODE = 147
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eVEHICLE_DRIVEMODE_6DCT_WET] — 0–6. */
    const val VEHICLE_DRIVEMODE_6DCT_WET = 149
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eVEHICLE_PM25_DISPLAY_TOGGLE] — 1 inside, 2 outside. */
    const val VEHICLE_PM25_DISPLAY_TOGGLE = 163
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eVEHICLE_UV_LAMP_REQ] — 1 off, 2 on, 3 auto. */
    const val VEHICLE_UV_LAMP_REQ = 164
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eVEHICLE_STERILIZE_STRENGTH_REQ] — 1 low, 2 medium, 3 high. */
    const val VEHICLE_STERILIZE_STRENGTH_REQ = 165
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eSOURCE_STATION_MODE] — 1 off, 2 on. */
    const val SOURCE_STATION_MODE = 127
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eVEHICLE_VEHWASH_MODESET] — 1 off, 2 on. */
    const val VEHICLE_VEHWASH_MODESET = 252
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eVEHICEL_BRAKE_PEDA_FEEL_MODE] — 0–6. */
    const val VEHICEL_BRAKE_PEDA_FEEL_MODE = 300
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eVEHICLE_REARFOGLIGHT] — 1 off, 2 on. */
    const val REAR_FOG_LIGHT = 136
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eVEHICLE_TSR_SWITCH] — 1 off, 2 on. */
    const val TSR_SWITCH = 235
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eVEHICLE_LIGHTCONTROL] — 4 off, 2 position, 3 low, 1 auto. */
    const val LIGHT_CONTROL = 135
    const val FRONT_LEFT_SEAT_HEAT_VENT_SWITCH = 138
    const val FRONT_RIGHT_SEAT_HEAT_VENT_SWITCH = 139
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eVHEICEL_SEAT_LR_HEATVENTSW] — rear heat only (values 1–4). */
    const val REAR_LEFT_SEAT_HEAT_SWITCH = 318
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eVHEICEL_SEAT_RR_HEATVENTSW] — rear heat only (values 1–4). */
    const val REAR_RIGHT_SEAT_HEAT_SWITCH = 319

    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eVEHICLE_PROPERTY_DOOR_AUTO_LOCK] — 1 off, 2 on. */
    const val DOOR_AUTO_LOCK = 1
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eVEHICLE_PROPERTY_DOOR_IGNOFF_UNLOCK] — 1 on, 2 off. */
    const val DOOR_IGNOFF_UNLOCK = 2
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eVEHICLE_PROPERTY_MIRROR_AUTOFOLD_SW] — 1 off, 2 on. */
    const val MIRROR_AUTOFOLD = 4
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eVEHICLE_SET_MIRROR_FOLD_SWITCH] — 1 fold, 2 unfold. */
    const val MIRROR_FOLD_SWITCH = 230
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eVEHICLE_PROPERTY_MIRROR_REVERSE_TURN] — 1 off, 2 on. */
    const val MIRROR_REVERSE_TURN = 5
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eVEHICLE_PROPERTY_HEADLIGHTS_HOMELIGHT_DELAY] — 0/1/2/3. */
    const val HEADLIGHTS_HOMELIGHT_DELAY = 7
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eVEHICLE_PROPERTY_LAS_MODE_SELECTION] — 1=LDW, 2=LKA, 3=OFF. */
    const val LAS_MODE_SELECTION = 17
    const val LAS_MODE_LDW = 1
    const val LAS_MODE_LKA = 2
    const val LAS_MODE_OFF = 3
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eDVD_LDWSWITCH] — 1 off, 2 on. */
    const val LDW_SWITCH = 80
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eVEHICLE_PROPERTY_LAS_SENSITIVITY_LEVEL] — 0–1. */
    const val LAS_SENSITIVITY_LEVEL = 16
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eVEHICLE_PROPERTY_ID_HEADLIGHTS_SWITCH] — 0–3. */
    const val HEADLIGHTS_SWITCH = 19
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eVEHICLE_PROPERTY_ACC_AUTOBRAKE_SW] — 1 off, 2 on. */
    const val ACC_AUTOBRAKE_SW = 20
    /**
     * Steering-wheel cruise / ACC keys. OEM [HardKeyService] pulses value 1
     * (`eVEHICLE_MFS_CRUISE_CONTROL` = SET/on).
     */
    const val MFS_CRUISE_CONTROL = 210
    const val MFS_SPEED_LIMIT = 211
    const val MFS_CANCEL = 212
    const val MFS_RES_PLUS = 213
    const val MFS_SET_MINUS = 214
    const val MFS_TIME_GAP = 217
    const val TJA_ICA = 23
    const val TJA_ICA_SWITCH = 23
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eFCW_SWTICH] — 1 off, 2 on. */
    const val FCW_SWITCH = 96
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eFCW_OPTION] — 1 near, 2 medium, 3 far. */
    const val FCW_OPTION = 97
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eVEHICLE_PROPERTY_SAFE_DISTANCE_WARNING] — 1 off, 2 on. */
    const val SAFE_DISTANCE_WARNING = 22
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eVEHICLE_PROPERTY_BLIND_AREA_DETECTION] — 1 off, 2 on. */
    const val BSD_SWITCH = 15
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eVEHICLE_PROPERTY_DOOR_OPEN_WARNING] — 1 off, 2 on. */
    const val DOW_SWITCH = 13
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eVEHICLE_SMART_HIGHBEAM_SWITCH] — 1 off, 2 on. */
    const val HMA_SWITCH = 19
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eVEHICLE_HDC_SWITCH] — 1 off, 2 on. */
    const val HDC_SWITCH = 143
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eVEHICLE_ESCOFF_SWITCH] — 1 off, 2 on (ESC off active). */
    const val ESC_OFF_SWITCH = 144
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eVEHICLE_AVH_SWITCH] — 1 off, 2 on. */
    const val AVH_SWITCH = 142

    // --- Experimental / OEM body & light effects (launcher «Экспериментальные») ---
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eVEHICLE_PROPERTY_MUSICAL_RHYTHM] — 1 off, 2 on. */
    const val MUSICAL_RHYTHM = 30
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eVEHICLE_PROPERTY_ATMO_LIGHT_ASSOCIATE_DRIVING_MODE] — 1 off, 2 on. */
    const val ATMO_LIGHT_ASSOCIATE_DRIVING_MODE = 31
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eVEHICLE_PROPERTY_WELCOME_LAMP] — 1 off, 2 on. */
    const val WELCOME_LAMP = 32
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eVEHICLE_PROPERTY_FRAGRANCE_SWITCH] — 1 off, 2 on. */
    const val FRAGRANCE_SWITCH = 33
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eVEHICLE_PROPERTY_BREATHING_UNLOCK] — 1 off, 2 on. */
    const val BREATHING_UNLOCK = 48
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eVEHICLE_PROPERTY_BREATHING_LOCK] — 1 off, 2 on. */
    const val BREATHING_LOCK = 49
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eVEHICLE_DRIVER_UNLOCKMODE] — 1 driver door, 2 all doors. */
    const val DRIVER_UNLOCK_MODE = 131
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eVEHICLE_DOORKONB_SWITCH] — 1 off, 2 on. */
    const val DOORKNOB_SWITCH = 133
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eVEHICLE_ISS_SWITCH] — 1 off, 2 on. */
    const val ISS_SWITCH = 148
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eVEHICLE_SET_STATIC_EFFECT] — 0 off, 1 mono, 3 full-color. */
    const val STATIC_EFFECT = 169
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eVEHICLE_SET_WELCOME_SEAT] — 1 off, 2 on. */
    const val WELCOME_SEAT = 190
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eVEHICLE_MIRROR_SET_DRIVER_MIRROR_LOCATION] — driver mirror / seat location preset slot (1..6, 0 stop). */
    const val MIRROR_SET_DRIVER_MIRROR_LOCATION = 198
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eVEHICLE_SEAT_POSITION_STOREREQ] — store preset slot (1..6). */
    const val SEAT_POSITION_STOREREQ = 270
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eVEHICLE_SEAT_POSITION_CALLOUTREQ] — callout preset slot (1..6). */
    const val SEAT_POSITION_CALLOUTREQ = 271
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eVEHICLE_MIRROR_SET_LMIRROR_LR_LOCATON] — 1 left, 2 right, 0 stop. */
    const val MIRROR_SET_LMIRROR_LR_LOCATION = 200
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eVEHICLE_MIRROR_SET_LMIRROR_UD_LOCATON] — 1 up, 2 down, 0 stop. */
    const val MIRROR_SET_LMIRROR_UD_LOCATION = 201
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eVEHICLE_MIRROR_SET_RMIRROR_LR_LOCATON] — 1 left, 2 right, 0 stop. */
    const val MIRROR_SET_RMIRROR_LR_LOCATION = 202
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eVEHICLE_MIRROR_SET_RMIRROR_UD_LOCATON] — 1 up, 2 down, 0 stop. */
    const val MIRROR_SET_RMIRROR_UD_LOCATION = 203
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eVEHICLE_SET_DRIVER_SEAT_BACK_FR] — driver seat back incline. */
    const val DRIVER_SEAT_BACK_FR = 173
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eVEHICLE_SET_DRIVER_SEAT_FR] — driver seat forward/backward. */
    const val DRIVER_SEAT_FR = 174
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eVEHICLE_SET_DRIVER_SEAT_REARENDUD] — driver seat rear edge/height, 1 up, 2 down, 0 stop. */
    const val DRIVER_SEAT_REAR_END_UD = 176
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eVEHICLE_SET_PASSENGER_SEAT_BACK_FR] — passenger seat back incline. */
    const val PASSENGER_SEAT_BACK_FR = 179
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eVEHICLE_SET_PASSENGER_SEAT_FR] — passenger seat forward/backward. */
    const val PASSENGER_SEAT_FR = 180
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eVEHICLE_UNLOCK_ANIMATION] — 1 off, 2 on. */
    const val UNLOCK_ANIMATION = 206
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eVEHICLE_LOCK_ANIMATION] — 1 off, 2 on. */
    const val LOCK_ANIMATION = 207
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eVEHICLE_WINDOW_AUTOCLOSE_SWITCH] — 1 off, 2 on. */
    const val WINDOW_AUTOCLOSE_SWITCH = 243
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eVEHICLE_LIGHT_DOME_DOORCTRL_SWITCH] — 1 off, 2 on. */
    const val LIGHT_DOME_DOORCTRL_SWITCH = 245

    // --- Car Settings properties (ported from TBox preRelease) ---
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eVEHICLE_PROPERTY_TSR_SPEED_LIMIT_SIGN] — SLA/TSR; 1 off, 2 on. */
    const val VEHICLE_TSR_SWITCH = 18
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eTIMEGAPSET1REQ] — 1 medium, 2 far, 3 near. */
    const val ACC_TIME_GAP_SET = 95
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eVEHICLE_PROPERTY_DEFENCES_PROMPT] — 1 light, 2 horn, 3 light+horn. */
    const val DEFENCES_PROMPT = 3
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eVEHICLE_HIGHBEAM_ADJUST] — low beam height 1..4. */
    const val HIGHBEAM_ADJUST = 129
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eVEHICLE_PROPERTY_TURN_FLASH_COUNT] — 1=3, 2=5, 3=7 flashes. */
    const val TURN_FLASH_COUNT = 8
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eVEHICLE_SET_REAR_WIPER] — 1 off, 2 on. */
    const val REAR_WIPER = 186
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eVEHICLE_PROPERTY_ATMO_LIGHT_BRIGHT] — 0 on, 1 off, 2 forced. */
    const val ATMO_LIGHT_BRIGHT = 26
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eVEHICLE_PROPERTY_BRIGHTNESS] — ambient brightness. */
    const val ATMO_LIGHT_BRIGHTNESS = 27
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eVEHICLE_PROPERTY_ATMO_LIGHT_COLOR] — 8-color preset 1..8. */
    const val ATMO_LIGHT_COLOR = 28
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eVEHICLE_SET_64COLOUR] — 64-color palette. */
    const val SET_64COLOUR = 168
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eVEHICLE_PROPERTY_SUNROOF_CONTROL] — 1..11, 12 tilt. */
    const val SUNROOF_CONTROL = 45
    const val SUNROOF_TILT = 12
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eVEHICLE_PROPERTY_SUNSHADE_POS] — 1..11. */
    const val SUNSHADE_POS = 46
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eVEHICLE_PROPERTY_WINDOW_POS] — all windows. */
    const val WINDOW_POS = 47
    const val WINDOW_FR_POS = 55
    const val WINDOW_FL_POS = 56
    const val WINDOW_RR_POS = 57
    const val WINDOW_RL_POS = 58
    const val WINDOW_A10_CLOSE = 1
    const val WINDOW_A10_OPEN = 2
    const val WINDOW_A10_VENT = 3
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eHVAC_CUSTOM] — 1 ECO, 2 Comfort, 3 Strong. */
    const val HVAC_CUSTOM = 140
    const val HVAC_CUSTOM_ECO = 1
    const val HVAC_CUSTOM_COMFORT = 2
    const val HVAC_CUSTOM_STRONG = 3
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eVEHICLE_SET_RRM_ACMAX_REQ] — 1 off, 2 on. */
    const val HVAC_AC_MAX = 228
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eVEHICLE_PROPERTY_FRAGRANCE_SMELL] — 1 Meteor, 2 Boss, 3 Tea. */
    const val FRAGRANCE_SMELL = 34
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eVEHICLE_PROPERTY_FRAGRANCE_CONCENTRATION] — 1..3. */
    const val FRAGRANCE_CONCENTRATION = 35
    /** First blowing after vehicle start: mbCAN 1 off / 2 on. */
    const val POWER_FIRST_BREATH = 53
    /** Reduce fan speed while Bluetooth is active: mbCAN 1 off / 2 on. */
    const val BT_REDUCED_WIND_SPEED = 51
    /** Automatic ventilation: mbCAN 1 off / 2 on. */
    const val HVAC_VENTILATION_AUTO_SWITCH = 141
    /** HUD master switch: mbCAN 1 off / 2 on. */
    const val HUD_SWITCH = 220
    /** HUD height level, 1..10. */
    const val HUD_HEIGHT = 221
    /** HUD brightness level, 1..10. */
    const val HUD_BRIGHTNESS = 222
    /** HUD display mode: 1 standard, 2 snow. */
    const val HUD_DISPLAY_MODE = 223
    /** HUD automatic brightness: mbCAN 1 off / 2 on. */
    const val HUD_AUTO_BRIGHTNESS = 227
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eVEHICLE_SET_ICM_BRIGHTNESS_MODE] — 0 auto / 1 manual. */
    const val ICM_BRIGHTNESS_MODE = 208
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eVEHICLE_ICM_BRIGHTNESS_MANUAL_ADJ] — manual level 1..10. */
    const val ICM_BRIGHTNESS_MANUAL = 209
    /** Overspeed alarm threshold, raw 0..28 -> 30..170 km/h step 5. */
    const val OVERSPEED_ALARM_SET = 296

    // --- Radio properties (experimental CAN tests / MBVehicleProperty) ---
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eVEHICLE_SET_RADIO_FREQUANCE_MODE] */
    const val SET_RADIO_FREQUANCE_MODE = 154
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eVEHICLE_SET_RADIO_RESEARCH_STS] */
    const val SET_RADIO_RESEARCH_STS = 155
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eVEHICLE_SET_RADIO_SOURCE_STATION_MODE] */
    const val SET_RADIO_SOURCE_STATION_MODE = 156
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eVEHICLE_FMRADIO_FREQUANCE_VALUE] */
    const val FMRADIO_FREQUANCE_VALUE = 158
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eVEHICLE_AMRADIO_FREQUANCE_VALUE] */
    const val AMRADIO_FREQUANCE_VALUE = 159
    /** [com.mengbo.mbCan.defines.MBVehicleProperty.eVEHICLE_SET_FREQUENCY_STS] */
    const val SET_FREQUENCY_STS = 161
}

/** [com.mengbo.mbCan.defines.MBRadioCmdType] integer ids for [com.mengbo.mbCan.MBCanEngine.canRadioSet]. */
object MbCanKnownRadioCmdType {
    /** [com.mengbo.mbCan.defines.MBRadioCmdType.eMBRADIO_CMDTYPE_BAND] */
    const val BAND = 1
    /** [com.mengbo.mbCan.defines.MBRadioCmdType.eMBRADIO_CMDTYPE_SEEK_UP] */
    const val SEEK_UP = 2
    /** [com.mengbo.mbCan.defines.MBRadioCmdType.eMBRADIO_CMDTYPE_SEEK_DOWN] */
    const val SEEK_DOWN = 3
    /** [com.mengbo.mbCan.defines.MBRadioCmdType.eMBRADIO_CMDTYPE_SEEK_CANCEL] */
    const val SEEK_CANCEL = 4
    /** [com.mengbo.mbCan.defines.MBRadioCmdType.eMBRADIO_CMDTYPE_SEEK_AUTO] */
    const val SEEK_AUTO = 5
    /** [com.mengbo.mbCan.defines.MBRadioCmdType.eMBRADIO_CMDTYPE_SEEK_AUTO_CANCEL] */
    const val SEEK_AUTO_CANCEL = 6
    /** [com.mengbo.mbCan.defines.MBRadioCmdType.eMBRADIO_CMDTYPE_STEP_UP] */
    const val STEP_UP = 7
    /** [com.mengbo.mbCan.defines.MBRadioCmdType.eMBRADIO_CMDTYPE_STEP_DOWN] */
    const val STEP_DOWN = 8
    /** [com.mengbo.mbCan.defines.MBRadioCmdType.eMBRADIO_CMDTYPE_FREQUENCY_CHECK] */
    const val FREQUENCY_CHECK = 9
    /** [com.mengbo.mbCan.defines.MBRadioCmdType.eMBRADIO_CMDTYPE_PARAM] */
    const val PARAM = 10
}

/** [com.mengbo.mbCan.defines.MBAudioProperty] integer ids for [com.mengbo.mbCan.MBCanEngine.canGetAudioParam]. */
object MbCanKnownAudioPropertyId {
    /** [com.mengbo.mbCan.defines.MBAudioProperty.eAUDIO_PROPERTY_SOURCE] */
    const val SOURCE = 1
    /** [com.mengbo.mbCan.defines.MBAudioProperty.eAUDIO_PROPERTY_VOLUME] */
    const val VOLUME = 2
    /** `eAUDIO_PROPERTY_BALANCE_BALANCE`: raw 0..14 maps to UI -7..+7. */
    const val BALANCE = 3
    /** `eAUDIO_PROPERTY_BALANCE_FADER`: raw 0..14 maps to UI -7..+7. */
    const val FADER = 4
    /** `eAUDIO_PROPERTY_EQBAND_BASS`: -7..+7. */
    const val EQ_BAND_BASS = 5
    /** `eAUDIO_PROPERTY_EQBAND_MIDDLE`: -7..+7. */
    const val EQ_BAND_MIDDLE = 6
    /** `eAUDIO_PROPERTY_EQBAND_TREBLE`: -7..+7. */
    const val EQ_BAND_TREBLE = 7
    /** `eAUDIO_PROPERTY_EQMODE`: 1 Pop, 2 Rock, 3 Jazz, 4 Classic, 5 Voice, 255 Custom. */
    const val EQ_MODE = 10
    /** `eAUDIO_PROPERTY_VOLUME_RADAS`: 1 Low, 2 Medium, 3 High. */
    const val VOLUME_RADAR = 11
    /** [com.mengbo.mbCan.defines.MBAudioProperty.eAUDIO_PROPERTY_VOLUME_SPEED] */
    const val VOLUME_SPEED = 13
    /** `eAUDIO_PROPERTY_VOLUME_KEY`: 0 Mute, 1 Low, 2 Medium, 3 High. */
    const val VOLUME_KEY = 17
    /** [com.mengbo.mbCan.defines.MBAudioProperty.eAUDIO_AUDIO_HEADREST_SPEAKER] */
    const val HEADREST_SPEAKER = 37
}

data class MbCanAudioCommandSpec(
    val propertyId: Int,
    val policy: MbCanCommandPolicy,
    val refreshSignal: MbCanSignal? = null,
)

object MbCanAudioCommandRegistry {
    private val specsByPropertyId: Map<Int, MbCanAudioCommandSpec> = listOf(
        MbCanAudioCommandSpec(
            propertyId = MbCanKnownAudioPropertyId.VOLUME_SPEED,
            policy = MbCanCommandPolicy.SetExact(allowedValues = setOf(1, 2, 3, 4)),
            refreshSignal = MbCanSignal.AudioVolumeSpeed,
        ),
        MbCanAudioCommandSpec(
            propertyId = MbCanKnownAudioPropertyId.VOLUME_KEY,
            policy = MbCanCommandPolicy.SetExact(allowedValues = setOf(0, 1, 2, 3)),
            refreshSignal = MbCanSignal.AudioKeyToneVolume,
        ),
        MbCanAudioCommandSpec(
            propertyId = MbCanKnownAudioPropertyId.VOLUME_RADAR,
            policy = MbCanCommandPolicy.SetExact(allowedValues = setOf(1, 2, 3)),
            refreshSignal = MbCanSignal.AudioRadarAlarmVolume,
        ),
        MbCanAudioCommandSpec(
            propertyId = MbCanKnownAudioPropertyId.EQ_MODE,
            policy = MbCanCommandPolicy.SetExact(allowedValues = CarSettingsAudioDomain.eqModes),
            refreshSignal = MbCanSignal.AudioEqMode,
        ),
        MbCanAudioCommandSpec(
            propertyId = MbCanKnownAudioPropertyId.EQ_BAND_BASS,
            policy = MbCanCommandPolicy.SetRange(allowedValues = CarSettingsAudioDomain.eqBandUiRange),
            refreshSignal = MbCanSignal.AudioEqBass,
        ),
        MbCanAudioCommandSpec(
            propertyId = MbCanKnownAudioPropertyId.EQ_BAND_MIDDLE,
            policy = MbCanCommandPolicy.SetRange(allowedValues = CarSettingsAudioDomain.eqBandUiRange),
            refreshSignal = MbCanSignal.AudioEqMiddle,
        ),
        MbCanAudioCommandSpec(
            propertyId = MbCanKnownAudioPropertyId.EQ_BAND_TREBLE,
            policy = MbCanCommandPolicy.SetRange(allowedValues = CarSettingsAudioDomain.eqBandUiRange),
            refreshSignal = MbCanSignal.AudioEqTreble,
        ),
        MbCanAudioCommandSpec(
            propertyId = MbCanKnownAudioPropertyId.BALANCE,
            policy = MbCanCommandPolicy.SetRange(allowedValues = CarSettingsAudioDomain.balanceFaderUiRange),
            refreshSignal = MbCanSignal.AudioBalance,
        ),
        MbCanAudioCommandSpec(
            propertyId = MbCanKnownAudioPropertyId.FADER,
            policy = MbCanCommandPolicy.SetRange(allowedValues = CarSettingsAudioDomain.balanceFaderUiRange),
            refreshSignal = MbCanSignal.AudioFader,
        ),
    ).associateBy { it.propertyId }

    fun get(propertyId: Int): MbCanAudioCommandSpec? = specsByPropertyId[propertyId]
}

object MbCanCommandRegistry {
    private val specsByPropertyId: Map<Int, MbCanCommandSpec> = listOf(
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.STEERING_WHEEL_HEAT_SWITCH,
            policy = MbCanCommandPolicy.ToggleBinary(
                offValue = 1,
                onValue = 2,
                unknownFallbackValue = 2
            ),
            refreshSignal = MbCanSignal.SteeringWheelHeat
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.WIPER_MAINTENANCE_SWITCH,
            policy = MbCanCommandPolicy.ToggleBinary(
                offValue = 2,
                onValue = 1,
                unknownFallbackValue = 1
            ),
            refreshSignal = MbCanSignal.WiperMaintenance
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.PARKING_RADAR_SWITCH,
            policy = MbCanCommandPolicy.ToggleBinary(
                offValue = MbCanKnownVehiclePropertyId.PARKING_RADAR_SWITCH_VALUE_OFF,
                onValue = MbCanKnownVehiclePropertyId.PARKING_RADAR_SWITCH_VALUE_ON,
                unknownFallbackValue = MbCanKnownVehiclePropertyId.PARKING_RADAR_SWITCH_VALUE_ON
            ),
            refreshSignal = MbCanSignal.ParkingRadar
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.TSR_SWITCH,
            policy = MbCanCommandPolicy.ToggleBinary(
                offValue = 1,
                onValue = 2,
                unknownFallbackValue = 2
            ),
            refreshSignal = null
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.FRONT_WINDSCREEN_HEAT_SWITCH,
            policy = MbCanCommandPolicy.ToggleBinary(
                offValue = 1,
                onValue = 2,
                unknownFallbackValue = 2
            ),
            refreshSignal = MbCanSignal.FrontWindscreenHeat
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.HVAC_DEFROSTER_SWITCH,
            policy = MbCanCommandPolicy.ToggleBinary(
                offValue = 1,
                onValue = 2,
                unknownFallbackValue = 2
            ),
            refreshSignal = MbCanSignal.HvacDefroster
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.HVAC_AIR_RECIRCULATION,
            policy = MbCanCommandPolicy.ToggleBinary(
                offValue = MbCanKnownVehiclePropertyId.HVAC_AIR_RECIRCULATION_VALUE_OFF,
                onValue = MbCanKnownVehiclePropertyId.HVAC_AIR_RECIRCULATION_VALUE_ON,
                unknownFallbackValue = MbCanKnownVehiclePropertyId.HVAC_AIR_RECIRCULATION_VALUE_OFF,
            ),
            refreshSignal = MbCanSignal.HvacAirRecirculation
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.HVAC_POWER,
            policy = MbCanCommandPolicy.ToggleBinary(
                offValue = 1,
                onValue = 2,
                unknownFallbackValue = 2
            ),
            refreshSignal = MbCanSignal.HvacAcPower
        ),
        MbCanCommandSpec(
            propertyId = HVAC_TEMPERATURE,
            // OEM MBACTempView: raw = °C×10, Lo=160 Hi=300, hard-key ±5.
            policy = MbCanCommandPolicy.SetExact(
                allowedValues = (MbCanKnownVehiclePropertyId.HVAC_TEMPERATURE_RAW_MIN..
                    MbCanKnownVehiclePropertyId.HVAC_TEMPERATURE_RAW_MAX)
                    .filter { it % MbCanKnownVehiclePropertyId.HVAC_TEMPERATURE_RAW_STEP == 0 }
                    .toSet(),
            ),
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.HVAC_FR_TEMPERATURE,
            policy = MbCanCommandPolicy.SetExact(
                allowedValues = (MbCanKnownVehiclePropertyId.HVAC_TEMPERATURE_RAW_MIN..
                    MbCanKnownVehiclePropertyId.HVAC_TEMPERATURE_RAW_MAX)
                    .filter { it % MbCanKnownVehiclePropertyId.HVAC_TEMPERATURE_RAW_STEP == 0 }
                    .toSet(),
            ),
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.HVAC_AUTO_STATE,
            policy = MbCanCommandPolicy.ToggleBinary(
                offValue = 1,
                onValue = 2,
                unknownFallbackValue = 2
            ),
            refreshSignal = MbCanSignal.HvacAutoState
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.HVAC_SYNC_SWITCH,
            policy = MbCanCommandPolicy.ToggleBinary(
                offValue = 1,
                onValue = 2,
                unknownFallbackValue = 2
            ),
            refreshSignal = MbCanSignal.HvacSync
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.HVAC_AQS,
            policy = MbCanCommandPolicy.ToggleBinary(
                offValue = 1,
                onValue = 2,
                unknownFallbackValue = 2
            ),
            refreshSignal = MbCanSignal.HvacPm25
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.HVAC_FAN_DIRECTION,
            policy = MbCanCommandPolicy.ToggleHvacFrontDefrost,
            refreshSignal = MbCanSignal.HvacDefrosterFront
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.HVAC_FAN_SPEED,
            policy = MbCanCommandPolicy.SetExact(allowedValues = (0..7).toSet()),
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.VEHICLE_PLG_CONTROL,
            policy = MbCanCommandPolicy.SetExact(
                allowedValues = setOf(
                    MbCanKnownVehiclePropertyId.VEHICLE_PLG_CONTROL_RESET,
                    MbCanKnownVehiclePropertyId.VEHICLE_PLG_CONTROL_OPEN_CLOSE,
                    MbCanKnownVehiclePropertyId.VEHICLE_PLG_CONTROL_PAUSE,
                ),
            ),
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.CHG_WIRELESS_SWITCH,
            policy = MbCanCommandPolicy.ToggleBinary(
                offValue = 1,
                onValue = 2,
                unknownFallbackValue = 2
            ),
            refreshSignal = MbCanSignal.WirelessChargingSwitch
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.MIRROR_SET_DRIVER_MIRROR_LOCATION,
            policy = MbCanCommandPolicy.SetExact(allowedValues = setOf(0, 1, 2, 3)),
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.SEAT_POSITION_STOREREQ,
            policy = MbCanCommandPolicy.SetExact(allowedValues = setOf(1, 2, 3)),
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.SEAT_POSITION_CALLOUTREQ,
            policy = MbCanCommandPolicy.SetExact(allowedValues = setOf(1, 2, 3)),
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.MIRROR_SET_LMIRROR_LR_LOCATION,
            policy = MbCanCommandPolicy.SetExact(allowedValues = setOf(0, 1, 2)),
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.MIRROR_SET_LMIRROR_UD_LOCATION,
            policy = MbCanCommandPolicy.SetExact(allowedValues = setOf(0, 1, 2)),
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.MIRROR_SET_RMIRROR_LR_LOCATION,
            policy = MbCanCommandPolicy.SetExact(allowedValues = setOf(0, 1, 2)),
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.MIRROR_SET_RMIRROR_UD_LOCATION,
            policy = MbCanCommandPolicy.SetExact(allowedValues = setOf(0, 1, 2)),
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.VEHICLE_PROPERTY_STEERING_MODE,
            policy = MbCanCommandPolicy.SetExact(allowedValues = (0..6).toSet()),
            refreshSignal = MbCanSignal.CarSettingsVehicleParams
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.VEHICLE_PROPERTY_EPS_MODE,
            policy = MbCanCommandPolicy.SetExact(allowedValues = (0..6).toSet()),
            refreshSignal = MbCanSignal.CarSettingsVehicleParams
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.SYSTEM_MODE,
            policy = MbCanCommandPolicy.SetExact(allowedValues = (0..6).toSet()),
            refreshSignal = MbCanSignal.CarSettingsVehicleParams
        ),
        MbCanCommandSpec(
            propertyId = SYSTEM_REBOOT,
            policy = MbCanCommandPolicy.SetExact(
                allowedValues = setOf(MbCanKnownVehiclePropertyId.SYSTEM_REBOOT_VALUE),
            ),
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.VEHICLE_DRIVEMODE,
            policy = MbCanCommandPolicy.SetExact(allowedValues = (0..6).toSet()),
            refreshSignal = MbCanSignal.CarSettingsVehicleParams
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.VEHICLE_POWERMODE,
            policy = MbCanCommandPolicy.SetExact(allowedValues = (0..6).toSet()),
            refreshSignal = MbCanSignal.CarSettingsVehicleParams
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.VEHICLE_DRIVEMODE_6DCT_WET,
            policy = MbCanCommandPolicy.SetExact(allowedValues = (0..6).toSet()),
            refreshSignal = MbCanSignal.CarSettingsVehicleParams
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.VEHICLE_PM25_DISPLAY_TOGGLE,
            policy = MbCanCommandPolicy.SetExact(allowedValues = setOf(1, 2)),
            refreshSignal = MbCanSignal.CarSettingsVehicleParams
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.VEHICLE_UV_LAMP_REQ,
            policy = MbCanCommandPolicy.SetExact(allowedValues = setOf(1, 2, 3)),
            refreshSignal = MbCanSignal.CarSettingsVehicleParams
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.VEHICLE_STERILIZE_STRENGTH_REQ,
            policy = MbCanCommandPolicy.SetExact(allowedValues = setOf(1, 2, 3)),
            refreshSignal = MbCanSignal.CarSettingsVehicleParams
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.VEHICEL_BRAKE_PEDA_FEEL_MODE,
            policy = MbCanCommandPolicy.SetExact(allowedValues = (0..6).toSet()),
            refreshSignal = MbCanSignal.CarSettingsVehicleParams
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.MFS_CRUISE_CONTROL,
            policy = MbCanCommandPolicy.SetExact(allowedValues = setOf(1)),
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.MFS_CANCEL,
            policy = MbCanCommandPolicy.SetExact(allowedValues = setOf(1)),
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.MFS_RES_PLUS,
            policy = MbCanCommandPolicy.SetExact(allowedValues = setOf(1)),
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.MFS_SET_MINUS,
            policy = MbCanCommandPolicy.SetExact(allowedValues = setOf(1)),
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.MFS_TIME_GAP,
            policy = MbCanCommandPolicy.SetExact(allowedValues = setOf(0, 1)),
            refreshSignal = MbCanSignal.CarSettingsVehicleParams
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.TJA_ICA,
            policy = MbCanCommandPolicy.ToggleBinary(
                offValue = 1,
                onValue = 2,
                unknownFallbackValue = 2
            ),
            refreshSignal = MbCanSignal.TjaIca
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.SOURCE_STATION_MODE,
            policy = MbCanCommandPolicy.ToggleBinary(
                offValue = 1,
                onValue = 2,
                unknownFallbackValue = 2
            ),
            refreshSignal = MbCanSignal.CarSettingsVehicleParams
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.VEHICLE_VEHWASH_MODESET,
            policy = MbCanCommandPolicy.ToggleBinary(
                offValue = 1,
                onValue = 2,
                unknownFallbackValue = 2
            ),
            refreshSignal = MbCanSignal.CarSettingsVehicleParams
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.FRONT_LEFT_SEAT_HEAT_VENT_SWITCH,
            policy = MbCanCommandPolicy.SetExact(allowedValues = (1..7).toSet()),
            refreshSignal = MbCanSignal.FrontLeftSeatMode
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.FRONT_RIGHT_SEAT_HEAT_VENT_SWITCH,
            policy = MbCanCommandPolicy.SetExact(allowedValues = (1..7).toSet()),
            refreshSignal = MbCanSignal.FrontRightSeatMode
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.REAR_LEFT_SEAT_HEAT_SWITCH,
            policy = MbCanCommandPolicy.SetExact(allowedValues = (1..4).toSet()),
            refreshSignal = MbCanSignal.RearLeftSeatMode
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.REAR_RIGHT_SEAT_HEAT_SWITCH,
            policy = MbCanCommandPolicy.SetExact(allowedValues = (1..4).toSet()),
            refreshSignal = MbCanSignal.RearRightSeatMode
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.DOOR_AUTO_LOCK,
            policy = MbCanCommandPolicy.ToggleBinary(offValue = 1, onValue = 2, unknownFallbackValue = 2),
            refreshSignal = MbCanSignal.AutoLock,
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.DOOR_IGNOFF_UNLOCK,
            policy = MbCanCommandPolicy.ToggleBinary(offValue = 2, onValue = 1, unknownFallbackValue = 1),
            refreshSignal = MbCanSignal.AutoUnlock,
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.MIRROR_AUTOFOLD,
            policy = MbCanCommandPolicy.ToggleBinary(offValue = 1, onValue = 2, unknownFallbackValue = 2),
            refreshSignal = MbCanSignal.MirrorAutoFold,
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.MIRROR_FOLD_SWITCH,
            policy = MbCanCommandPolicy.SetExact(allowedValues = setOf(1, 2)),
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.MIRROR_REVERSE_TURN,
            policy = MbCanCommandPolicy.ToggleBinary(offValue = 1, onValue = 2, unknownFallbackValue = 2),
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.HEADLIGHTS_HOMELIGHT_DELAY,
            policy = MbCanCommandPolicy.SetExact(allowedValues = setOf(0, 1, 2, 3, 30, 60)),
            refreshSignal = MbCanSignal.FollowMeHome,
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.LAS_MODE_SELECTION,
            policy = MbCanCommandPolicy.SetExact(allowedValues = setOf(1, 2, 3)),
            refreshSignal = MbCanSignal.LasModeSelection,
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.LDW_SWITCH,
            policy = MbCanCommandPolicy.ToggleBinary(offValue = 1, onValue = 2, unknownFallbackValue = 2),
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.LAS_SENSITIVITY_LEVEL,
            policy = MbCanCommandPolicy.SetExact(allowedValues = (0..1).toSet()),
            refreshSignal = MbCanSignal.LdwSensitivity,
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.HEADLIGHTS_SWITCH,
            policy = MbCanCommandPolicy.SetExact(allowedValues = (0..3).toSet()),
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.LIGHT_CONTROL,
            policy = MbCanCommandPolicy.SetExact(allowedValues = setOf(1, 2, 3, 4)),
            refreshSignal = MbCanSignal.LightControl,
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.WIPER_SENSITIVITY,
            policy = MbCanCommandPolicy.SetExact(allowedValues = setOf(1, 2, 3, 4)),
            refreshSignal = MbCanSignal.WiperSensitivity,
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.HMA_SWITCH,
            policy = MbCanCommandPolicy.ToggleBinary(offValue = 1, onValue = 2, unknownFallbackValue = 2),
            refreshSignal = MbCanSignal.HmaSwitch,
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.REAR_FOG_LIGHT,
            policy = MbCanCommandPolicy.ToggleBinary(offValue = 1, onValue = 2, unknownFallbackValue = 2),
            refreshSignal = MbCanSignal.RearFogLight,
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.ACC_AUTOBRAKE_SW,
            policy = MbCanCommandPolicy.ToggleBinary(offValue = 1, onValue = 2, unknownFallbackValue = 2),
            refreshSignal = MbCanSignal.Fcw,
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.SAFE_DISTANCE_WARNING,
            policy = MbCanCommandPolicy.ToggleBinary(offValue = 1, onValue = 2, unknownFallbackValue = 2),
            refreshSignal = MbCanSignal.Fcw,
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.FCW_SWITCH,
            policy = MbCanCommandPolicy.ToggleBinary(offValue = 1, onValue = 2, unknownFallbackValue = 2),
            refreshSignal = MbCanSignal.Fcw,
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.FCW_OPTION,
            policy = MbCanCommandPolicy.SetExact(allowedValues = setOf(0, 1, 2, 3)),
            refreshSignal = MbCanSignal.FcwSensitivity,
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.BSD_SWITCH,
            policy = MbCanCommandPolicy.ToggleBinary(offValue = 1, onValue = 2, unknownFallbackValue = 2),
            refreshSignal = MbCanSignal.Bsd,
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.DOW_SWITCH,
            policy = MbCanCommandPolicy.ToggleBinary(offValue = 1, onValue = 2, unknownFallbackValue = 2),
            refreshSignal = MbCanSignal.Dow,
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.HDC_SWITCH,
            policy = MbCanCommandPolicy.ToggleBinary(offValue = 1, onValue = 2, unknownFallbackValue = 2),
            refreshSignal = MbCanSignal.HdcSwitch,
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.ESC_OFF_SWITCH,
            policy = MbCanCommandPolicy.ToggleBinary(offValue = 1, onValue = 2, unknownFallbackValue = 2),
            refreshSignal = MbCanSignal.EspOffSwitch,
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.AVH_SWITCH,
            policy = MbCanCommandPolicy.ToggleBinary(offValue = 1, onValue = 2, unknownFallbackValue = 2),
            refreshSignal = MbCanSignal.AvhSwitch,
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.MUSICAL_RHYTHM,
            policy = MbCanCommandPolicy.ToggleBinary(offValue = 1, onValue = 2, unknownFallbackValue = 2),
            refreshSignal = MbCanSignal.AmbientLight,
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.ATMO_LIGHT_ASSOCIATE_DRIVING_MODE,
            policy = MbCanCommandPolicy.ToggleBinary(offValue = 1, onValue = 2, unknownFallbackValue = 2),
            refreshSignal = MbCanSignal.AmbientLight,
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.WELCOME_LAMP,
            policy = MbCanCommandPolicy.ToggleBinary(offValue = 1, onValue = 2, unknownFallbackValue = 2),
            refreshSignal = MbCanSignal.AmbientLight,
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.FRAGRANCE_SWITCH,
            policy = MbCanCommandPolicy.ToggleBinary(offValue = 1, onValue = 2, unknownFallbackValue = 2),
            refreshSignal = MbCanSignal.FragranceSwitch,
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.BREATHING_UNLOCK,
            policy = MbCanCommandPolicy.ToggleBinary(offValue = 1, onValue = 2, unknownFallbackValue = 2),
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.BREATHING_LOCK,
            policy = MbCanCommandPolicy.ToggleBinary(offValue = 1, onValue = 2, unknownFallbackValue = 2),
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.DRIVER_UNLOCK_MODE,
            policy = MbCanCommandPolicy.SetExact(allowedValues = setOf(1, 2)),
            refreshSignal = MbCanSignal.DriverUnlockMode,
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.DOORKNOB_SWITCH,
            policy = MbCanCommandPolicy.ToggleBinary(offValue = 1, onValue = 2, unknownFallbackValue = 2),
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.ISS_SWITCH,
            policy = MbCanCommandPolicy.ToggleBinary(offValue = 1, onValue = 2, unknownFallbackValue = 2),
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.STATIC_EFFECT,
            policy = MbCanCommandPolicy.SetExact(allowedValues = setOf(0, 1, 3)),
            refreshSignal = MbCanSignal.AmbientLight,
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.WELCOME_SEAT,
            policy = MbCanCommandPolicy.ToggleBinary(offValue = 1, onValue = 2, unknownFallbackValue = 2),
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.UNLOCK_ANIMATION,
            policy = MbCanCommandPolicy.ToggleBinary(offValue = 1, onValue = 2, unknownFallbackValue = 2),
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.LOCK_ANIMATION,
            policy = MbCanCommandPolicy.ToggleBinary(offValue = 1, onValue = 2, unknownFallbackValue = 2),
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.WINDOW_AUTOCLOSE_SWITCH,
            policy = MbCanCommandPolicy.ToggleBinary(offValue = 1, onValue = 2, unknownFallbackValue = 2),
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.LIGHT_DOME_DOORCTRL_SWITCH,
            policy = MbCanCommandPolicy.ToggleBinary(offValue = 1, onValue = 2, unknownFallbackValue = 2),
        ),
        // --- Car Settings additional command specs ---
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.VEHICLE_TSR_SWITCH,
            policy = MbCanCommandPolicy.ToggleBinary(offValue = 1, onValue = 2, unknownFallbackValue = 2),
            refreshSignal = MbCanSignal.SlaSpeedLimit,
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.ACC_TIME_GAP_SET,
            policy = MbCanCommandPolicy.SetExact(allowedValues = setOf(1, 2, 3)),
            refreshSignal = MbCanSignal.AccTimeGap,
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.DEFENCES_PROMPT,
            policy = MbCanCommandPolicy.SetExact(allowedValues = setOf(1, 2, 3)),
            refreshSignal = MbCanSignal.RemoteLockFeedback,
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.HIGHBEAM_ADJUST,
            policy = MbCanCommandPolicy.SetExact(allowedValues = setOf(1, 2, 3, 4)),
            refreshSignal = MbCanSignal.LowBeamHeight,
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.TURN_FLASH_COUNT,
            policy = MbCanCommandPolicy.SetExact(allowedValues = setOf(1, 2, 3)),
            refreshSignal = MbCanSignal.TurnFlashCount,
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.REAR_WIPER,
            policy = MbCanCommandPolicy.ToggleBinary(offValue = 1, onValue = 2, unknownFallbackValue = 2),
            refreshSignal = MbCanSignal.RearWiper,
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.ATMO_LIGHT_BRIGHT,
            policy = MbCanCommandPolicy.SetExact(
                allowedValues = setOf(
                    AmbientLightDomain.MODE_OFF,
                    AmbientLightDomain.MODE_ON,
                    AmbientLightDomain.MODE_FORCE,
                ),
            ),
            refreshSignal = MbCanSignal.AmbientLight,
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.ATMO_LIGHT_BRIGHTNESS,
            policy = MbCanCommandPolicy.SetRange(
                allowedValues = AmbientLightDomain.BRIGHTNESS_RAW_MIN..AmbientLightDomain.BRIGHTNESS_RAW_MAX,
            ),
            refreshSignal = MbCanSignal.AmbientLight,
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.ATMO_LIGHT_COLOR,
            policy = MbCanCommandPolicy.SetRange(allowedValues = AmbientLightDomain.COLOR_RANGE),
            refreshSignal = MbCanSignal.AmbientLight,
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.SET_64COLOUR,
            policy = MbCanCommandPolicy.SetRange(allowedValues = AmbientLightDomain.COLOUR64_RANGE),
            refreshSignal = MbCanSignal.AmbientLight,
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.SUNSHADE_POS,
            policy = MbCanCommandPolicy.SetRange(allowedValues = BodyComfortWrite.SHADE_VALUES),
            refreshSignal = MbCanSignal.BodyComfort,
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.SUNROOF_CONTROL,
            policy = MbCanCommandPolicy.SetExact(allowedValues = BodyComfortWrite.ROOF_VALUES),
            refreshSignal = MbCanSignal.BodyComfort,
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.WINDOW_POS,
            policy = MbCanCommandPolicy.SetWindowPosition,
            refreshSignal = MbCanSignal.BodyComfort,
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.WINDOW_FL_POS,
            policy = MbCanCommandPolicy.SetWindowPosition,
            refreshSignal = MbCanSignal.BodyComfort,
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.WINDOW_FR_POS,
            policy = MbCanCommandPolicy.SetWindowPosition,
            refreshSignal = MbCanSignal.BodyComfort,
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.WINDOW_RL_POS,
            policy = MbCanCommandPolicy.SetWindowPosition,
            refreshSignal = MbCanSignal.BodyComfort,
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.WINDOW_RR_POS,
            policy = MbCanCommandPolicy.SetWindowPosition,
            refreshSignal = MbCanSignal.BodyComfort,
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.HVAC_CUSTOM,
            policy = MbCanCommandPolicy.SetExact(allowedValues = setOf(1, 2, 3)),
            refreshSignal = MbCanSignal.HvacCustomMode,
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.HVAC_AC_MAX,
            policy = MbCanCommandPolicy.ToggleBinary(offValue = 1, onValue = 2, unknownFallbackValue = 2),
            refreshSignal = MbCanSignal.HvacAcMax,
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.FRAGRANCE_SMELL,
            policy = MbCanCommandPolicy.SetExact(allowedValues = setOf(1, 2, 3)),
            refreshSignal = MbCanSignal.FragranceSmell,
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.FRAGRANCE_CONCENTRATION,
            policy = MbCanCommandPolicy.SetExact(allowedValues = setOf(1, 2, 3)),
            refreshSignal = MbCanSignal.FragranceConcentration,
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.POWER_FIRST_BREATH,
            policy = MbCanCommandPolicy.ToggleBinary(offValue = 1, onValue = 2, unknownFallbackValue = 2),
            refreshSignal = MbCanSignal.FirstBlowing,
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.BT_REDUCED_WIND_SPEED,
            policy = MbCanCommandPolicy.ToggleBinary(offValue = 1, onValue = 2, unknownFallbackValue = 2),
            refreshSignal = MbCanSignal.BtReduceFan,
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.HVAC_VENTILATION_AUTO_SWITCH,
            policy = MbCanCommandPolicy.ToggleBinary(offValue = 1, onValue = 2, unknownFallbackValue = 2),
            refreshSignal = MbCanSignal.AutoVentilation,
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.HUD_SWITCH,
            policy = MbCanCommandPolicy.ToggleBinary(offValue = 1, onValue = 2, unknownFallbackValue = 2),
            refreshSignal = MbCanSignal.HudSwitch,
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.HUD_HEIGHT,
            policy = MbCanCommandPolicy.SetRange(
                allowedValues = CarSettingsHudDomain.HUD_LEVEL_MIN..CarSettingsHudDomain.HUD_LEVEL_MAX,
            ),
            refreshSignal = MbCanSignal.HudHeight,
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.HUD_BRIGHTNESS,
            policy = MbCanCommandPolicy.SetRange(
                allowedValues = CarSettingsHudDomain.HUD_LEVEL_MIN..CarSettingsHudDomain.HUD_LEVEL_MAX,
            ),
            refreshSignal = MbCanSignal.HudBrightness,
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.HUD_DISPLAY_MODE,
            policy = MbCanCommandPolicy.SetExact(
                allowedValues = setOf(
                    CarSettingsHudDomain.HUD_MODE_STANDARD,
                    CarSettingsHudDomain.HUD_MODE_SNOW,
                ),
            ),
            refreshSignal = MbCanSignal.HudDisplayMode,
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.HUD_AUTO_BRIGHTNESS,
            policy = MbCanCommandPolicy.ToggleBinary(offValue = 1, onValue = 2, unknownFallbackValue = 2),
            refreshSignal = MbCanSignal.HudAutoBrightness,
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.ICM_BRIGHTNESS_MODE,
            policy = MbCanCommandPolicy.SetExact(allowedValues = setOf(0, 1)),
            refreshSignal = MbCanSignal.IcmBrightnessMode,
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.ICM_BRIGHTNESS_MANUAL,
            policy = MbCanCommandPolicy.SetRange(
                allowedValues = CarSettingsHudDomain.HUD_LEVEL_MIN..CarSettingsHudDomain.HUD_LEVEL_MAX,
            ),
            refreshSignal = MbCanSignal.IcmManualBrightness,
        ),
        MbCanCommandSpec(
            propertyId = MbCanKnownVehiclePropertyId.OVERSPEED_ALARM_SET,
            policy = MbCanCommandPolicy.SetRange(allowedValues = CarSettingsHudDomain.OVERSPEED_RAW_RANGE),
            refreshSignal = MbCanSignal.OverspeedAlarm,
        ),
    ).associateBy { it.propertyId }

    fun get(propertyId: Int): MbCanCommandSpec? = specsByPropertyId[propertyId]
}
