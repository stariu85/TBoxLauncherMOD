package vad.dashing.tbox.mbcan

import java.util.Locale
import vad.dashing.tbox.HeadUnitCanMode

/**
 * Shared UI levels and codecs for Car Settings audio controls.
 *
 * Android 9 mbCAN uses zero-based values (0..3) for speed-dependent volume,
 * whereas Android 10 VHAL uses one-based values (1..4).
 */
object CarSettingsAudioDomain {
    const val EQ_MODE_CUSTOM = 255
    const val EQ_MODE_POP = 1
    const val EQ_MODE_ROCK = 2
    const val EQ_MODE_JAZZ = 3
    const val EQ_MODE_CLASSIC = 4
    const val EQ_MODE_VOICE = 5
    val eqModes: Set<Int> = setOf(
        EQ_MODE_CUSTOM,
        EQ_MODE_POP,
        EQ_MODE_ROCK,
        EQ_MODE_JAZZ,
        EQ_MODE_CLASSIC,
        EQ_MODE_VOICE,
    )
    val eqBandUiRange: IntRange = -7..7
    val balanceFaderUiRange: IntRange = -7..7
    private const val BALANCE_FADER_RAW_OFFSET = 7

    const val VOLUME_SPEED_UI_OFF = 1
    const val VOLUME_SPEED_UI_LOW = 2
    const val VOLUME_SPEED_UI_MID = 3
    const val VOLUME_SPEED_UI_HIGH = 4

    val volumeSpeedUiRange: IntRange = VOLUME_SPEED_UI_OFF..VOLUME_SPEED_UI_HIGH

    fun decodeVolumeSpeedMbCan(raw: Int): Int? =
        raw.takeIf { it in 0..3 }?.plus(1)

    fun encodeVolumeSpeedMbCan(uiLevel: Int): Int? =
        uiLevel.takeIf { it in volumeSpeedUiRange }?.minus(1)

    fun decodeVolumeSpeedVhal(raw: Int): Int? =
        raw.takeIf { it in volumeSpeedUiRange }

    fun encodeVolumeSpeedVhal(uiLevel: Int): Int? =
        uiLevel.takeIf { it in volumeSpeedUiRange }

    fun decodeEqMode(raw: Int): Int? = raw.takeIf { it in eqModes }

    fun decodeEqBand(raw: Int): Int? = raw.takeIf { it in eqBandUiRange }

    fun encodeEqBand(uiValue: Int): Int? = uiValue.takeIf { it in eqBandUiRange }

    fun decodeBalanceFader(raw: Int): Int? =
        (raw - BALANCE_FADER_RAW_OFFSET).takeIf { it in balanceFaderUiRange }

    fun encodeBalanceFader(uiValue: Int): Int? =
        uiValue.takeIf { it in balanceFaderUiRange }?.plus(BALANCE_FADER_RAW_OFFSET)
}

/** Normalized ADAS values shared by the Android 9 mbCAN and Android 10 VHAL backends. */
enum class FcwSensitivity {
    Far, Standard, Near
}

enum class LdwSensitivity {
    High, Low
}

/**
 * ACC following distance.
 * Status `FRM_3_TimeGapSet_ICM`: 0 medium, 1 far, 2 near (3 no icon).
 * Request `eTIMEGAPSET1REQ`: 1 medium, 2 far, 3 near (0 Not_Active).
 */
enum class AccTimeGap {
    Near,
    Medium,
    Far,
}

object CarSettingsAdasDomain {
    fun decodeFcwSensitivityMbCan(raw: Int): FcwSensitivity? = decodeFcwSensitivity(raw)

    fun encodeFcwSensitivityMbCan(value: FcwSensitivity): Int = encodeFcwSensitivity(value)

    fun decodeFcwSensitivityVhal(raw: Int): FcwSensitivity? = decodeFcwSensitivity(raw)

    fun encodeFcwSensitivityVhal(value: FcwSensitivity): Int = encodeFcwSensitivity(value)

    private fun decodeFcwSensitivity(raw: Int): FcwSensitivity? = when (raw) {
        3 -> FcwSensitivity.Far
        1 -> FcwSensitivity.Standard
        2 -> FcwSensitivity.Near
        else -> null
    }

    private fun encodeFcwSensitivity(value: FcwSensitivity): Int = when (value) {
        FcwSensitivity.Far -> 3
        FcwSensitivity.Standard -> 1
        FcwSensitivity.Near -> 2
    }

    fun decodeLdwSensitivityMbCan(raw: Int): LdwSensitivity? = when (raw) {
        1 -> LdwSensitivity.High
        0 -> LdwSensitivity.Low
        else -> null
    }

    fun decodeLdwSensitivityVhal(raw: Int): LdwSensitivity? = when (raw) {
        1 -> LdwSensitivity.High
        0 -> LdwSensitivity.Low
        else -> null
    }

    fun encodeLdwSensitivityVhal(value: LdwSensitivity): Int = when (value) {
        LdwSensitivity.High -> 1
        LdwSensitivity.Low -> 0
    }

    fun decodeAccTimeGapStatus(raw: Int): AccTimeGap? = when (raw) {
        0 -> AccTimeGap.Medium
        1 -> AccTimeGap.Far
        2 -> AccTimeGap.Near
        else -> null
    }

    fun decodeAccTimeGapRequest(raw: Int): AccTimeGap? = when (raw) {
        1 -> AccTimeGap.Medium
        2 -> AccTimeGap.Far
        3 -> AccTimeGap.Near
        else -> null
    }

    fun encodeAccTimeGapRequest(value: AccTimeGap): Int = when (value) {
        AccTimeGap.Medium -> 1
        AccTimeGap.Far -> 2
        AccTimeGap.Near -> 3
    }
}

/** Normalized follow-me-home values used by Car Settings across mbCAN and VHAL backends. */
enum class FollowMeHomeMode(val mbCanWriteValue: Int, val vhalWriteValue: Int) {
    Sec30(mbCanWriteValue = 30, vhalWriteValue = 1),
    Sec60(mbCanWriteValue = 60, vhalWriteValue = 2),
    Off(mbCanWriteValue = 3, vhalWriteValue = 3);

    companion object {
        fun fromMbCanRaw(raw: Int): FollowMeHomeMode? = entries.firstOrNull { it.mbCanWriteValue == raw }
        fun fromVhalRaw(raw: Int): FollowMeHomeMode? = entries.firstOrNull { it.vhalWriteValue == raw }
    }
}

object CarSettingsLocksLightsDomain {
    const val REMOTE_LOCK_FEEDBACK_LIGHT = 1
    const val REMOTE_LOCK_FEEDBACK_HORN = 2
    const val REMOTE_LOCK_FEEDBACK_LIGHT_HORN = 3

    fun decodeRemoteLockFeedbackVhal(raw: Int): Int? = when (raw) {
        0 -> REMOTE_LOCK_FEEDBACK_LIGHT_HORN
        1 -> REMOTE_LOCK_FEEDBACK_LIGHT
        2 -> REMOTE_LOCK_FEEDBACK_HORN
        else -> null
    }

    fun encodeRemoteLockFeedbackVhal(mbCanValue: Int): Int? = when (mbCanValue) {
        REMOTE_LOCK_FEEDBACK_LIGHT -> 2
        REMOTE_LOCK_FEEDBACK_HORN -> 3
        REMOTE_LOCK_FEEDBACK_LIGHT_HORN -> 1
        else -> null
    }

    /** A10 feedback 0..3 is inverse of UI levels 1..4. */
    fun decodeLowBeamHeightVhal(raw: Int): Int? = (4 - raw).takeIf { it in 1..4 }
    fun encodeLowBeamHeightVhal(uiLevel: Int): Int? = (5 - uiLevel).takeIf { uiLevel in 1..4 }

    /** A10 status R_0404_CEM_2_BlankingnumberSts is 0/1/2; writes use 1/2/3. */
    fun decodeTurnFlashCountVhal(raw: Int): Int? = (raw + 1).takeIf { it in 1..3 }

    /** CAN 1/2/3 -> 3/5/7 flashes. */
    fun turnFlashCountBlinks(raw: Int): Int? = when (raw) {
        1 -> 3
        2 -> 5
        3 -> 7
        else -> null
    }
}

/** Headlight / light-control mode (mbCAN eVEHICLE_LIGHTCONTROL / VHAL Lightcontrol). */
enum class HeadlightMode(val rawValue: Int, val label: String) {
    Auto(1, "AUTO"),
    Park(2, "PARK"),
    Low(3, "LOW"),
    Off(4, "OFF");

    companion object {
        /** Stock capsule / radio UI order: OFF, PARK, LOW, AUTO. */
        val settingsOrder: List<HeadlightMode> = listOf(Off, Park, Low, Auto)
    }
}

/** Normalized HUD and overspeed values shared by the Android 9 and Android 10 backends. */
object CarSettingsHudDomain {
    const val HUD_LEVEL_MIN = 1
    const val HUD_LEVEL_MAX = 10
    const val HUD_MODE_STANDARD = 1
    const val HUD_MODE_SNOW = 2

    /** Stock CarSet5 formula: raw = (km/h - 30) / 5. */
    const val OVERSPEED_MIN_KMH = 30
    const val OVERSPEED_MAX_KMH = 230
    const val OVERSPEED_STEP_KMH = 5
    val OVERSPEED_RAW_RANGE: IntRange = 0..40

    fun decodeOverspeedKmh(raw: Int): Int? =
        raw.takeIf { it in OVERSPEED_RAW_RANGE }?.let { it * OVERSPEED_STEP_KMH + OVERSPEED_MIN_KMH }

    fun encodeOverspeedKmh(kmh: Int): Int? {
        if (kmh < OVERSPEED_MIN_KMH || (kmh - OVERSPEED_MIN_KMH) % OVERSPEED_STEP_KMH != 0) return null
        return ((kmh - OVERSPEED_MIN_KMH) / OVERSPEED_STEP_KMH).takeIf { it in OVERSPEED_RAW_RANGE }
    }
}

/** Ambient (atmosphere) light value tables. */
object AmbientLightDomain {
    /** CFG 26 / ControlSwitch: backlight. */
    const val MODE_ON = 0
    /** CFG 26 / ControlSwitch: off. */
    const val MODE_OFF = 1
    /** CFG 26 / ControlSwitch: forced. */
    const val MODE_FORCE = 2

    const val BRIGHTNESS_LEVEL_MIN = 1
    const val BRIGHTNESS_LEVEL_MAX = 8
    const val BRIGHTNESS_RAW_MIN = 0
    const val BRIGHTNESS_RAW_MAX = 8

    val COLOR_RANGE = 1..8
    const val COLOR_BLUE = 1
    const val COLOR_CYAN = 2
    const val COLOR_GREEN = 3
    const val COLOR_YELLOW = 4
    const val COLOR_ORANGE = 5
    const val COLOR_RED = 6
    const val COLOR_PINK = 7
    const val COLOR_VIOLET = 8

    const val EFFECT_OFF = 0
    const val EFFECT_MONO_BREATHING = 1
    const val EFFECT_MULTI_BREATHING = 3

    val COLOUR64_A9 = 0..63
    val COLOUR64_A10 = 1..64
    val COLOUR64_RANGE = 0..64

    val SWITCH_RANGE = 0..2
    const val SWITCH_A9_OFF = 1
    const val SWITCH_A9_ON = 2
    const val SWITCH_A10_OFF = 0
    const val SWITCH_A10_ON = 1

    fun decodeMode(raw: Int?): Int? =
        raw?.takeIf { it == MODE_OFF || it == MODE_ON || it == MODE_FORCE }

    fun decodeBrightness(raw: Int?): Int? = raw?.takeIf { it in BRIGHTNESS_RAW_MIN..BRIGHTNESS_RAW_MAX }
    fun decodeColor(raw: Int?): Int? = raw?.takeIf { it in COLOR_RANGE }

    fun colorForDriveMode(driveModeLabel: String?): Int? {
        val normalized = driveModeLabel?.trim()?.uppercase(Locale.ROOT).orEmpty()
        return when (normalized) {
            "ECO", "ЭКО" -> COLOR_GREEN
            "NOR", "NORMAL", "COMFORT", "КОМФОРТ", "НОРМА" -> COLOR_BLUE
            "SPT", "SPORT", "СПОРТ" -> COLOR_RED
            "SNOW", "СНЕГ" -> COLOR_CYAN
            "MUD", "ГРЯЗЬ" -> COLOR_ORANGE
            "SAND", "ПЕСОК" -> COLOR_YELLOW
            else -> null
        }
    }
    fun decodeStaticEffect(raw: Int?): Int? =
        raw?.takeIf { it == EFFECT_OFF || it == EFFECT_MONO_BREATHING || it == EFFECT_MULTI_BREATHING }

    fun decodeColour64(raw: Int?): Int? = raw?.takeIf { it in COLOUR64_RANGE }
    fun decodeSwitch(raw: Int?): Int? = raw?.takeIf { it in SWITCH_RANGE }

    fun brightnessRawForLevel(level: Int, android10: Boolean): Int? {
        if (level !in BRIGHTNESS_LEVEL_MIN..BRIGHTNESS_LEVEL_MAX) return null
        val raw = if (android10) level - 1 else level
        return raw.takeIf { it in BRIGHTNESS_RAW_MIN..BRIGHTNESS_RAW_MAX }
    }

    fun brightnessLevelFromRaw(raw: Int, android10: Boolean): Int? = when {
        android10 && raw in 0..7 -> raw + 1
        !android10 && raw in BRIGHTNESS_LEVEL_MIN..BRIGHTNESS_LEVEL_MAX -> raw
        else -> null
    }

    fun decode(propertyId: Int, raw: Int?): Int? = when (propertyId) {
        MbCanKnownVehiclePropertyId.ATMO_LIGHT_BRIGHT -> decodeMode(raw)
        MbCanKnownVehiclePropertyId.ATMO_LIGHT_BRIGHTNESS -> decodeBrightness(raw)
        MbCanKnownVehiclePropertyId.ATMO_LIGHT_COLOR -> decodeColor(raw)
        MbCanKnownVehiclePropertyId.STATIC_EFFECT -> decodeStaticEffect(raw)
        MbCanKnownVehiclePropertyId.SET_64COLOUR -> decodeColour64(raw)
        MbCanKnownVehiclePropertyId.MUSICAL_RHYTHM,
        MbCanKnownVehiclePropertyId.ATMO_LIGHT_ASSOCIATE_DRIVING_MODE,
        MbCanKnownVehiclePropertyId.WELCOME_LAMP -> decodeSwitch(raw)
        else -> null
    }
}

/** Canonical HVAC custom / energy modes use mbCAN write values 1/2/3. */
enum class HvacCustomMode(val mbCanValue: Int) {
    Eco(MbCanKnownVehiclePropertyId.HVAC_CUSTOM_ECO),
    Comfort(MbCanKnownVehiclePropertyId.HVAC_CUSTOM_COMFORT),
    Strong(MbCanKnownVehiclePropertyId.HVAC_CUSTOM_STRONG);

    companion object {
        fun fromMbCanRaw(raw: Int): HvacCustomMode? =
            entries.firstOrNull { it.mbCanValue == raw }

        /** Stock A10 AcFragment: UI mode = VHAL raw + 1 (raw 0..2 -> 1..3). */
        fun fromVhalRaw(raw: Int): HvacCustomMode? =
            fromMbCanRaw(raw + 1)
    }
}

internal fun nextHvacCustomMode(current: HvacCustomMode?): HvacCustomMode = when (current) {
    HvacCustomMode.Eco -> HvacCustomMode.Comfort
    HvacCustomMode.Comfort -> HvacCustomMode.Strong
    HvacCustomMode.Strong, null -> HvacCustomMode.Eco
}

/** SLA / TSR speed-limit sign recognition switch encoding. */
object SlaSpeedLimitDomain {
    const val SLA_SWITCH_OFF = 1
    const val SLA_SWITCH_ON = 2

    fun decodeSlaOnOffRaw(raw: Int): MbCanBinaryState = when (raw) {
        SLA_SWITCH_ON -> MbCanBinaryState.On
        SLA_SWITCH_OFF -> MbCanBinaryState.Off
        else -> MbCanBinaryState.Unknown
    }

    fun decodeSlaOnOffVhalRaw(raw: Int): MbCanBinaryState =
        if (raw == 1) MbCanBinaryState.On else MbCanBinaryState.Off

    fun encodeSlaSwitchOn(on: Boolean): Int = if (on) SLA_SWITCH_ON else SLA_SWITCH_OFF
}

enum class ShadeRoofPosition {
    Closed,
    Open,
    Tilt,
}

enum class WindowPanePosition {
    Closed,
    Open,
    Vent,
}

object BodyComfortDomain {
    const val WINDOW_A9_VENT_PERCENT = 20
    const val WINDOW_A9_COMFORT_OPEN_PERCENT = 80
    const val SUNROOF_STATUS_TILT = 102
    const val ROOF_TILT_PERCENT = 10
    const val WINDOW_RAW_BETWEEN_STOPS = -1
    val WINDOW_A10_STATUS_RANGE: IntRange = 0..4

    fun sanitizeStatusRaw(raw: Int?): Int? =
        raw?.takeIf { it >= 0 && it <= SUNROOF_STATUS_TILT }

    fun shadeRoofTilted(raw: Int?): Boolean =
        raw == MbCanKnownVehiclePropertyId.SUNROOF_TILT || raw == SUNROOF_STATUS_TILT

    fun shadeRoofPercent(raw: Int?): Int? =
        sanitizeStatusRaw(raw)?.takeIf { it in 0..100 && !shadeRoofTilted(it) }

    fun percentToWrite(percent: Int): Int = percent.coerceIn(0, 100) / 10 + 1

    fun nextWindowRaw(raw: Int?, previous: Int?): Int? = when {
        raw == WINDOW_RAW_BETWEEN_STOPS -> if (previous != null) raw else null
        raw != null && raw in 0..100 -> raw
        else -> previous
    }

    fun decodeWindowA10Status(raw: Int?): WindowPanePosition? = when (raw) {
        1 -> WindowPanePosition.Closed
        in WINDOW_A10_STATUS_RANGE -> WindowPanePosition.Open
        else -> null
    }

    val roofTiltWriteValues: Set<Int> =
        setOf(percentToWrite(ROOF_TILT_PERCENT), MbCanKnownVehiclePropertyId.SUNROOF_TILT)

    fun selectedShadeRoofWriteValues(
        raw: Int?,
        lastCommand: Int?,
        allowTilt: Boolean,
    ): Set<Int> {
        val percent = shadeRoofPercent(raw)
        if (percent == null) {
            return if (allowTilt && shadeRoofTilted(raw)) {
                roofTiltWriteValues
            } else {
                setOfNotNull(lastCommand)
            }
        }
        val write = percentToWrite(percent)
        return if (allowTilt && percent == ROOF_TILT_PERCENT) {
            roofTiltWriteValues + write
        } else {
            setOf(write)
        }
    }

    fun selectedWindowWriteValues(
        raw: Int?,
        lastCommand: Int?,
        android10: Boolean,
    ): Set<Int> {
        if (android10) {
            val command = when (decodeWindowA10Status(raw)) {
                WindowPanePosition.Closed -> MbCanKnownVehiclePropertyId.WINDOW_A10_CLOSE
                WindowPanePosition.Open -> MbCanKnownVehiclePropertyId.WINDOW_A10_OPEN
                WindowPanePosition.Vent -> MbCanKnownVehiclePropertyId.WINDOW_A10_VENT
                null -> null
            } ?: return setOfNotNull(lastCommand)
            return setOf(command)
        }
        val percent = sanitizeStatusRaw(raw)?.takeIf { it in 0..100 }
            ?: return setOfNotNull(lastCommand)
        return setOf(nearestWindowA9Step(percent))
    }

    fun nearestWindowA9Step(percent: Int): Int =
        BodyComfortWrite.WINDOW_A9_PERCENT_STEPS.minBy { step -> kotlin.math.abs(step - percent) }
}

object BodyComfortWrite {
    val SHADE_VALUES: IntRange = 1..11
    val ROOF_VALUES: Set<Int> = (1..11).toSet() + MbCanKnownVehiclePropertyId.SUNROOF_TILT
    val WINDOW_A9_PERCENT_STEPS: List<Int> = listOf(
        0,
        BodyComfortDomain.WINDOW_A9_VENT_PERCENT,
        BodyComfortDomain.WINDOW_A9_COMFORT_OPEN_PERCENT,
        100,
    )
    val WINDOW_A10_COMMANDS: Set<Int> = setOf(
        MbCanKnownVehiclePropertyId.WINDOW_A10_CLOSE,
        MbCanKnownVehiclePropertyId.WINDOW_A10_OPEN,
        MbCanKnownVehiclePropertyId.WINDOW_A10_VENT,
    )
    const val WINDOW_UNCHANGED = -1

    val WINDOW_PANE_IDS: Set<Int> = setOf(
        MbCanKnownVehiclePropertyId.WINDOW_FL_POS,
        MbCanKnownVehiclePropertyId.WINDOW_FR_POS,
        MbCanKnownVehiclePropertyId.WINDOW_RL_POS,
        MbCanKnownVehiclePropertyId.WINDOW_RR_POS,
    )

    val WINDOW_PROPERTY_IDS: Set<Int> =
        WINDOW_PANE_IDS + MbCanKnownVehiclePropertyId.WINDOW_POS

    fun isWindowProperty(propertyId: Int): Boolean = propertyId in WINDOW_PROPERTY_IDS

    fun skipsPostSetVerify(propertyId: Int): Boolean =
        propertyId == MbCanKnownVehiclePropertyId.SUNSHADE_POS ||
            propertyId == MbCanKnownVehiclePropertyId.SUNROOF_CONTROL ||
            isWindowProperty(propertyId)

    fun windowValues(mode: HeadUnitCanMode): List<Int> = when (mode) {
        HeadUnitCanMode.Android9MbCan -> WINDOW_A9_PERCENT_STEPS
        HeadUnitCanMode.Android10Vhal -> WINDOW_A10_COMMANDS.sorted()
    }

    fun isAllowedWindowValue(value: Int, android10: Boolean): Boolean =
        if (android10) value in WINDOW_A10_COMMANDS else value in WINDOW_A9_PERCENT_STEPS

    data class A9WindowBytes(
        val fr: Int,
        val fl: Int,
        val rr: Int,
        val rl: Int,
    )

    fun a9WindowBytes(propertyId: Int, value: Int): A9WindowBytes {
        val leave = WINDOW_UNCHANGED
        return when (propertyId) {
            MbCanKnownVehiclePropertyId.WINDOW_POS -> A9WindowBytes(value, value, value, value)
            MbCanKnownVehiclePropertyId.WINDOW_FR_POS -> A9WindowBytes(value, leave, leave, leave)
            MbCanKnownVehiclePropertyId.WINDOW_FL_POS -> A9WindowBytes(leave, value, leave, leave)
            MbCanKnownVehiclePropertyId.WINDOW_RR_POS -> A9WindowBytes(leave, leave, value, leave)
            MbCanKnownVehiclePropertyId.WINDOW_RL_POS -> A9WindowBytes(leave, leave, leave, value)
            else -> A9WindowBytes(leave, leave, leave, leave)
        }
    }
}

data class BodyComfortBcmRaw(
    val sunRoof: Int?,
    val windowFl: Int?,
    val windowFr: Int?,
    val windowRl: Int?,
    val windowRr: Int?,
)

/** Last bus reads for Car Settings (percent 0..100, roof tilt 102). */
data class BodyComfortRawRead(
    val sunshade: Int? = null,
    val sunroof: Int? = null,
    val windowFl: Int? = null,
    val windowFr: Int? = null,
    val windowRl: Int? = null,
    val windowRr: Int? = null,
)
