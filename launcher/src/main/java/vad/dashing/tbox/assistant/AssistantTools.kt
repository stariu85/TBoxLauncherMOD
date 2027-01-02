package vad.dashing.tbox.assistant

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import org.json.JSONObject
import vad.dashing.tbox.CanDataRepository
import vad.dashing.tbox.DclLogRecorder
import vad.dashing.tbox.HeadUnitCanMode
import vad.dashing.tbox.MIRROR_FOLD_SWITCH_VALUE_FOLD
import vad.dashing.tbox.MIRROR_FOLD_SWITCH_VALUE_UNFOLD
import vad.dashing.tbox.PlatformAudioDomain
import vad.dashing.tbox.SharedMediaControlService
import vad.dashing.tbox.camd.CamdCameraRepository
import vad.dashing.tbox.mbcan.BodyComfortDomain
import vad.dashing.tbox.mbcan.CarSettingsAdasDomain
import vad.dashing.tbox.mbcan.CarSettingsAudioDomain
import vad.dashing.tbox.mbcan.CarSettingsHudDomain
import vad.dashing.tbox.mbcan.CarSettingsLocksLightsDomain
import vad.dashing.tbox.mbcan.FcwSensitivity
import vad.dashing.tbox.mbcan.FollowMeHomeMode
import vad.dashing.tbox.mbcan.HeadlightMode
import vad.dashing.tbox.mbcan.HvacCustomMode
import vad.dashing.tbox.mbcan.MbCanBinaryState
import vad.dashing.tbox.mbcan.MbCanCommand
import vad.dashing.tbox.mbcan.MbCanKnownAudioPropertyId
import vad.dashing.tbox.mbcan.MbCanKnownVehiclePropertyId
import vad.dashing.tbox.mbcan.UniversalCanRepository
import vad.dashing.tbox.phone.PhoneBookContact
import vad.dashing.tbox.phone.PhoneBookSyncManager
import vad.dashing.tbox.phone.dialPhoneNumberOrRequestPermission
import vad.dashing.tbox.tbm.TbmRepositoryProvider
import vad.dashing.tbox.trip.TripReportData
import vad.dashing.tbox.trip.TripStatsTracker
import vad.dashing.tbox.ui.launcher.AccCruiseState
import vad.dashing.tbox.ui.launcher.HeadUnitBrightnessRepository
import vad.dashing.tbox.ui.launcher.HeadUnitDayNightRepository
import vad.dashing.tbox.ui.launcher.LauncherAppConfigStore
import vad.dashing.tbox.ui.launcher.LauncherCruisePresetController
import vad.dashing.tbox.ui.launcher.LauncherDestinationPresetStore
import vad.dashing.tbox.ui.launcher.LauncherGasPedalSportAutomation
import vad.dashing.tbox.ui.launcher.LauncherPhonePreset
import vad.dashing.tbox.ui.launcher.LauncherPhonePresetStore
import vad.dashing.tbox.ui.launcher.LauncherRecirculationAutomation
import vad.dashing.tbox.ui.launcher.computeSmartCruiseTargetSpeed
import vad.dashing.tbox.ui.launcher.isNgpAvailableForCruise
import java.util.Locale
import vad.dashing.tbox.ui.launcher.LauncherAlertId
import vad.dashing.tbox.ui.launcher.LauncherScreenOffActivity
import vad.dashing.tbox.ui.launcher.LauncherThemeState
import vad.dashing.tbox.ui.launcher.LauncherTireRepository
import vad.dashing.tbox.ui.launcher.LauncherVehicleAlertsRepository
import vad.dashing.tbox.ui.launcher.PlatformAudioRepository
import vad.dashing.tbox.ui.launcher.PlatformVolumeChannel
import vad.dashing.tbox.ui.launcher.isTrunkOpenAllowed
import vad.dashing.tbox.ui.launcher.launchDestinationShortcut
import vad.dashing.tbox.ui.launcher.launchLauncherApp
import vad.dashing.tbox.ui.launcher.launchLauncherAppEmbedded
import vad.dashing.tbox.ui.launcher.launchLauncherAppFullscreen
import vad.dashing.tbox.ui.launcher.mergeTireStateWithCanData
import vad.dashing.tbox.ui.sendSetMbCanProperty
import vad.dashing.tbox.ui.sendToggleMbCanProperty

internal data class AssistantToolCall(
    val tool: String,
    val args: JSONObject,
    val reply: String,
)

internal data class AssistantPhoneChoice(
    val id: String,
    val label: String,
    val phoneNumber: String,
    val dialNumber: String,
)

internal sealed interface ContactCallDecision {
    data class Dial(val name: String, val number: String) : ContactCallDecision
    data class Choose(
        val message: String,
        val choices: List<AssistantPhoneChoice>,
    ) : ContactCallDecision
    data class NotFound(val query: String) : ContactCallDecision
}

internal sealed interface AssistantToolExecutionResult {
    data class Executed(val tool: String, val message: String) : AssistantToolExecutionResult
    data class PhoneChoices(
        val tool: String,
        val message: String,
        val choices: List<AssistantPhoneChoice>,
    ) : AssistantToolExecutionResult
    data class CloudDelegation(val query: String, val fallbackReply: String) : AssistantToolExecutionResult
    data class VisionCapture(
        val tool: String,
        val direction: String,
        val question: String,
    ) : AssistantToolExecutionResult
    data class Blocked(val tool: String, val reason: String) : AssistantToolExecutionResult
    data class Failed(val tool: String, val reason: String) : AssistantToolExecutionResult
}

internal object AssistantToolParser {
    val ALLOWED_TOOLS: Set<String> = setOf(
        "set_climate",
        "set_heating",
        "set_drive_mode",
        "set_adas",
        "set_body",
        "set_audio",
        "set_display",
        "open_camera",
        "open_app",
        "navigate_to",
        "call_contact",
        "get_status",
        "delegate_to_cloud",
        "reply_only",
    )

    fun parse(rawOutput: String): Result<AssistantToolCall> = runCatching {
        val cleaned = rawOutput.trim()
        val start = cleaned.indexOf('{')
        val end = cleaned.lastIndexOf('}')
        require(start >= 0 && end > start) { "Ответ модели не содержит JSON" }
        val json = JSONObject(cleaned.substring(start, end + 1))
        val tool = json.optString("tool").trim()
        require(tool in ALLOWED_TOOLS) { "Неизвестный инструмент: $tool" }
        val args = json.optJSONObject("args") ?: JSONObject()
        val reply = json.optString("reply").trim()
        AssistantToolCall(tool = tool, args = args, reply = reply)
    }
}

internal object AssistantToolSafety {
    const val MIN_TEMP_CELSIUS = 16.0f
    const val MAX_TEMP_CELSIUS = 30.0f
    const val MAX_SAFE_TRUNK_SPEED_KMH = 2.0f

    fun clampTempCelsius(value: Float): Float {
        val clamped = value.coerceIn(MIN_TEMP_CELSIUS, MAX_TEMP_CELSIUS)
        return (clamped * 2f).roundToInt() / 2f
    }

    fun tempCelsiusToRaw(celsius: Float): Int {
        val clamped = clampTempCelsius(celsius)
        return (clamped * MbCanKnownVehiclePropertyId.HVAC_TEMPERATURE_RAW_PER_CELSIUS).roundToInt()
            .coerceIn(
                MbCanKnownVehiclePropertyId.HVAC_TEMPERATURE_RAW_MIN,
                MbCanKnownVehiclePropertyId.HVAC_TEMPERATURE_RAW_MAX,
            )
    }

    fun isBodyTargetAllowedAtSpeed(target: String, speedKmh: Float?): Boolean {
        val speed = speedKmh ?: return true
        return when (target) {
            "trunk", "car_wash_mode" -> abs(speed) <= MAX_SAFE_TRUNK_SPEED_KMH
            else -> true
        }
    }

    fun seatHeatToRaw(level: Int): Int = when (level.coerceIn(0, 3)) {
        0 -> 1
        1 -> 2
        2 -> 3
        else -> 4
    }

    fun seatVentToRaw(level: Int): Int = when (level.coerceIn(0, 3)) {
        0 -> 1
        1 -> 5
        2 -> 6
        else -> 7
    }

    fun resolveWindowWriteValue(action: String, percent: Int?, isAndroid10: Boolean): Int? {
        val normalized = action.trim().lowercase()
        if (isAndroid10) {
            return when {
                normalized in setOf("close", "off", "shut") -> MbCanKnownVehiclePropertyId.WINDOW_A10_CLOSE
                normalized in setOf("vent", "tilt", "crack") -> MbCanKnownVehiclePropertyId.WINDOW_A10_VENT
                percent == 0 -> MbCanKnownVehiclePropertyId.WINDOW_A10_CLOSE
                percent != null && percent in 1..40 -> MbCanKnownVehiclePropertyId.WINDOW_A10_VENT
                percent != null && percent > 40 -> MbCanKnownVehiclePropertyId.WINDOW_A10_OPEN
                normalized in setOf("open", "on") -> MbCanKnownVehiclePropertyId.WINDOW_A10_OPEN
                else -> null
            }
        }
        if (percent != null) {
            return BodyComfortDomain.nearestWindowA9Step(percent.coerceIn(0, 100))
        }
        return when (normalized) {
            "close", "off", "shut" -> 0
            "vent", "tilt", "crack" -> BodyComfortDomain.WINDOW_A9_VENT_PERCENT
            "open", "on" -> 100
            else -> null
        }
    }

    fun resolveSunroofWriteValue(action: String, percent: Int?): Int? {
        val normalized = action.trim().lowercase()
        if (normalized in setOf("tilt", "vent", "crack")) {
            return MbCanKnownVehiclePropertyId.SUNROOF_TILT
        }
        if (percent != null) {
            return BodyComfortDomain.percentToWrite(percent.coerceIn(0, 100))
        }
        return when (normalized) {
            "close", "off", "shut" -> BodyComfortDomain.percentToWrite(0)
            "open", "on" -> BodyComfortDomain.percentToWrite(100)
            else -> null
        }
    }

    fun resolveSunshadeWriteValue(action: String, percent: Int?): Int? {
        val normalized = action.trim().lowercase()
        if (percent != null) {
            return BodyComfortDomain.percentToWrite(percent.coerceIn(0, 100))
        }
        return when (normalized) {
            "close", "off", "shut" -> BodyComfortDomain.percentToWrite(0)
            "open", "on" -> BodyComfortDomain.percentToWrite(100)
            "vent", "tilt", "crack" -> BodyComfortDomain.percentToWrite(20)
            else -> null
        }
    }

    fun resolveLightControlValue(state: String): Int? = when (state.trim().lowercase()) {
        "auto" -> HeadlightMode.Auto.rawValue
        "park", "position", "sidelight" -> HeadlightMode.Park.rawValue
        "low", "low_beam", "on" -> HeadlightMode.Low.rawValue
        "off" -> HeadlightMode.Off.rawValue
        else -> null
    }

    fun resolveFollowMeHomeValue(state: String): Int? = when (state.trim().lowercase()) {
        "30", "30s", "sec30", "on" -> FollowMeHomeMode.Sec30.mbCanWriteValue
        "60", "60s", "sec60" -> FollowMeHomeMode.Sec60.mbCanWriteValue
        "off", "0" -> FollowMeHomeMode.Off.mbCanWriteValue
        else -> null
    }

    fun resolveTurnFlashCountValue(count: Int): Int? = when (count) {
        3 -> 1
        5 -> 2
        7 -> 3
        else -> null
    }

    fun resolveLasModeValue(state: String): Int? = when (state.trim().lowercase()) {
        "ldw" -> MbCanKnownVehiclePropertyId.LAS_MODE_LDW
        "lka", "on" -> MbCanKnownVehiclePropertyId.LAS_MODE_LKA
        "off" -> MbCanKnownVehiclePropertyId.LAS_MODE_OFF
        else -> null
    }

    fun resolveFcwSensitivityValue(state: String): Int? = when (state.trim().lowercase()) {
        "far", "high" -> CarSettingsAdasDomain.encodeFcwSensitivityMbCan(FcwSensitivity.Far)
        "standard", "medium", "normal", "mid" -> CarSettingsAdasDomain.encodeFcwSensitivityMbCan(FcwSensitivity.Standard)
        "near", "low" -> CarSettingsAdasDomain.encodeFcwSensitivityMbCan(FcwSensitivity.Near)
        else -> null
    }

    fun resolveHvacCustomModeValue(state: String): Int? = when (state.trim().lowercase()) {
        "eco" -> HvacCustomMode.Eco.mbCanValue
        "comfort", "normal" -> HvacCustomMode.Comfort.mbCanValue
        "strong", "power", "turbo", "sport" -> HvacCustomMode.Strong.mbCanValue
        else -> null
    }

    fun resolveEpsModeValue(state: String): Int? = when (state.trim().lowercase()) {
        "eco", "light" -> 1
        "comfort", "normal" -> 2
        "sport", "spt", "heavy" -> 3
        else -> null
    }

    fun resolveEqModeValue(mode: String): Int? = when (mode.trim().lowercase()) {
        "pop" -> CarSettingsAudioDomain.EQ_MODE_POP
        "rock" -> CarSettingsAudioDomain.EQ_MODE_ROCK
        "jazz" -> CarSettingsAudioDomain.EQ_MODE_JAZZ
        "classic", "classical" -> CarSettingsAudioDomain.EQ_MODE_CLASSIC
        "voice", "vocal" -> CarSettingsAudioDomain.EQ_MODE_VOICE
        "custom", "user" -> CarSettingsAudioDomain.EQ_MODE_CUSTOM
        else -> null
    }

    fun resolveHeadrestValue(mode: String): Int? = when (mode.trim().lowercase()) {
        "only" -> PlatformAudioDomain.HEADREST_ONLY
        "assist", "on" -> PlatformAudioDomain.HEADREST_ASSIST
        "off" -> PlatformAudioDomain.HEADREST_OFF
        else -> null
    }

    fun resolveRadioBandValue(band: String): Int? = when (band.trim().lowercase()) {
        "fm" -> 1
        "am" -> 2
        else -> null
    }

    val WEATHER_STATUS_METRICS = setOf(
        "weather", "weather_tomorrow", "forecast", "meteo", "rain", "snow", "погода", "прогноз",
    )

    val CITY_STATUS_METRICS = setOf(
        "city", "location", "town", "place", "address", "where", "where_am_i", "where_are_we",
        "город", "местоположение", "адрес", "где_мы", "где_я",
    )

    fun resolveKnownStatusMetric(raw: String): String? = when (raw.trim().lowercase().replace('-', '_').replace(' ', '_')) {
        "", "summary", "all", "status", "full", "health", "diagnostics", "report", "car", "vehicle", "overview" -> "summary"
        "alerts", "alert", "errors", "error", "faults", "fault", "warnings", "warning", "dtc", "problems" -> "alerts"
        "outside_temp", "outside_temperature", "outdoor_temp", "exterior_temp", "street_temp", "ambient_temp" -> "outside_temp"
        "inside_temp", "inside_temperature", "cabin_temp", "interior_temp", "salon_temp" -> "inside_temp"
        "engine_temp", "engine_temperature", "coolant", "coolant_temp", "motor_temp" -> "engine_temp"
        "gearbox_temp", "gearbox_oil_temp", "transmission_temp", "oil_temp", "kpp_temp" -> "gearbox_temp"
        "temperatures", "temperature", "temps", "temp" -> "temperatures"
        "tire_pressure", "tires_pressure", "tyre_pressure", "wheel_pressure", "pressure", "tpms" -> "tire_pressure"
        "tire_temp", "tires_temp", "tire_temperature", "tyre_temp", "wheel_temp" -> "tire_temp"
        "tires", "tyres", "wheels" -> "tires"
        "fuel", "fuel_level", "gas", "petrol", "tank" -> "fuel"
        "range", "cruising_range", "distance_to_empty", "dte" -> "range"
        "consumption", "fuel_consumption", "avg_consumption", "mpg" -> "consumption"
        "current_consumption", "instant_consumption", "instant_fuel", "current_fuel_consumption" -> "current_consumption"
        "trip_consumption", "trip_fuel_consumption", "trip_avg_consumption" -> "trip_consumption"
        "overall_consumption", "total_consumption", "lifetime_consumption", "overall_avg_consumption" -> "overall_consumption"
        "battery", "voltage", "battery_voltage", "akb", "volt" -> "battery"
        "odometer", "mileage", "total_distance" -> "odometer"
        "total_stats", "lifetime", "overall_stats", "motor_hours", "total_time" -> "total_stats"
        "maintenance", "service", "to", "next_service" -> "maintenance"
        "air_quality", "air", "pm25", "pm2_5", "aqi" -> "air_quality"
        "trip_time", "trip_duration", "current_trip_time" -> "trip_time"
        "trip", "trip_summary", "current_trip", "drive_summary" -> "trip"
        else -> null
    }

    fun resolveStatusMetric(raw: String): String = resolveKnownStatusMetric(raw) ?: "summary"

    fun resolveMirrorFoldValue(state: String): Int? = when (state.trim().lowercase()) {
        "fold", "on" -> MIRROR_FOLD_SWITCH_VALUE_FOLD
        "unfold", "off" -> MIRROR_FOLD_SWITCH_VALUE_UNFOLD
        else -> null
    }
}

internal object AssistantAppMatcher {
    private val PUNCT_REGEX = Regex("[._\\-/,;:()]+")
    private val MULTI_SPACE_REGEX = Regex("\\s+")

    private val APP_ALIASES: List<Pair<Set<String>, List<String>>> = listOf(
        setOf("яндекс навигатор", "я навигатор", "навигатор", "яндекс нави", "yandex navi", "yandex navigator", "navi") to
            listOf("ru.yandex.yandexnavi", "ru.yandex.yandexmaps"),
        setOf("яндекс карты", "я карты", "карты", "yandex maps") to
            listOf("ru.yandex.yandexmaps", "ru.yandex.yandexnavi"),
        setOf("яндекс музыка", "я музыка", "музыка", "yandex music") to
            listOf("ru.yandex.music"),
        setOf("2гис", "два гис", "дубльгис", "дубль гис", "2gis", "dgis") to
            listOf("ru.dublgis.dgismobile"),
        setOf("ютуб", "youtube", "ютюб") to
            listOf("com.google.android.youtube", "app.revanced.android.youtube"),
        setOf("кинопоиск", "kinopoisk") to
            listOf("ru.kinopoisk"),
        setOf("вк видео", "vk video") to
            listOf("com.vk.vkvideo"),
        setOf("вк", "вконтакте", "vk") to
            listOf("com.vkontakte.android", "com.vk.vkvideo"),
        setOf("телеграм", "телеграмм", "тг", "telegram") to
            listOf("org.telegram.messenger", "org.thunderdog.challegram"),
        setOf("ватсап", "вотсап", "whatsapp") to
            listOf("com.whatsapp"),
        setOf("браузер", "хром", "chrome", "яндекс браузер") to
            listOf("com.yandex.browser", "com.android.chrome"),
        setOf("радио", "radio", "штатное радио", "штатный медиаплеер", "radio app") to
            listOf("com.wt.multimedia.local", "com.mengbo.radio", "com.adayo.app.radio"),
        setOf("настройки", "settings") to
            listOf("com.android.settings"),
        setOf("камера", "камеры", "камеры 360", "360", "круговой обзор", "авм", "avm") to
            listOf("com.mengbo.avm"),
    )

    fun normalize(raw: String): String =
        raw.lowercase()
            .replace('ё', 'е')
            .replace(PUNCT_REGEX, " ")
            .replace(MULTI_SPACE_REGEX, " ")
            .trim()

    fun compact(raw: String): String = normalize(raw).replace(" ", "")

    fun findBestMatch(
        query: String,
        installedApps: List<Pair<String, String>>,
    ): Pair<String, String>? {
        val normQuery = normalize(query)
        val compactQuery = normQuery.replace(" ", "")
        if (normQuery.isBlank() || installedApps.isEmpty()) return null

        // 1. Curated aliases (handles Cyrillic/Latin and dot/space variants deterministically).
        for ((phrases, preferredPackages) in APP_ALIASES) {
            if (normQuery in phrases || compactQuery in phrases.map { it.replace(" ", "") }) {
                for (pkg in preferredPackages) {
                    installedApps.firstOrNull { it.first.equals(pkg, ignoreCase = true) }?.let { return it }
                }
            }
        }

        // 2. Exact normalized or punctuation-insensitive label match.
        installedApps.firstOrNull { normalize(it.second) == normQuery }?.let { return it }
        installedApps.firstOrNull { compact(it.second) == compactQuery }?.let { return it }

        // 3. Normalized or compact substring match on label.
        installedApps.firstOrNull { normalize(it.second).contains(normQuery) }?.let { return it }
        if (compactQuery.length >= 3) {
            installedApps.firstOrNull { compact(it.second).contains(compactQuery) }?.let { return it }
        }

        // 4. All query tokens appear in normalized label or package name (handles "яндекс навигатор" vs "Yandex.Navi").
        val queryTokens = normQuery.split(' ').filter { it.length >= 2 }
        if (queryTokens.isNotEmpty()) {
            installedApps.firstOrNull { (pkg, label) ->
                val haystack = "${normalize(label)} ${normalize(pkg)}"
                queryTokens.all { token -> haystack.contains(token) }
            }?.let { return it }
        }

        // 5. Fallback substring match on package name for sufficiently specific queries.
        if (compactQuery.length >= 4) {
            installedApps.firstOrNull { compact(it.first).contains(compactQuery) }?.let { return it }
        }

        return null
    }
}

internal object AssistantTools {
    fun buildVehicleStateSnapshot(): String {
        val parts = mutableListOf<String>()
        CanDataRepository.insideTemperature.value?.let {
            parts.add("салон=${it}°C")
        }
        val speed = CanDataRepository.carSpeedAccurate.value
            ?: CanDataRepository.carSpeed.value
        speed?.let { parts.add("ск=${it.roundToInt()}") }
        CanDataRepository.gearBoxMode.value.takeIf { it.isNotBlank() }?.let {
            parts.add("кпп=$it")
        }
        CanDataRepository.climateSetTemperature1.value?.let { temp ->
            parts.add("т_вод=${temp}°C")
        }
        CanDataRepository.climateSetTemperature2.value?.let { temp ->
            parts.add("т_пас=${temp}°C")
        }
        formatBinary(UniversalCanRepository.hvacAcPowerState.value)?.let { parts.add("ac=$it") }
        formatBinary(UniversalCanRepository.steeringWheelHeatState.value)?.let { parts.add("руль=$it") }
        parts.add("тема=${if (LauncherThemeState.darkTheme) "т" else "с"}")
        parts.add("гр=${PlatformAudioRepository.mediaVolume.value}")
        return parts.joinToString(",")
    }

    const val SEQUENTIAL_CAN_DELAY_MS = 300L

    /**
     * Expands a window target into individual CAN window property IDs so grouped commands
     * ("все окна", "передние окна", "задние окна") are dispatched sequentially with a delay.
     */
    internal fun resolveWindowPropertySequence(target: String): List<Int> = when (target) {
        "window_fl" -> listOf(MbCanKnownVehiclePropertyId.WINDOW_FL_POS)
        "window_fr" -> listOf(MbCanKnownVehiclePropertyId.WINDOW_FR_POS)
        "window_rl" -> listOf(MbCanKnownVehiclePropertyId.WINDOW_RL_POS)
        "window_rr" -> listOf(MbCanKnownVehiclePropertyId.WINDOW_RR_POS)
        "windows_front" -> listOf(
            MbCanKnownVehiclePropertyId.WINDOW_FL_POS,
            MbCanKnownVehiclePropertyId.WINDOW_FR_POS,
        )
        "windows_rear" -> listOf(
            MbCanKnownVehiclePropertyId.WINDOW_RL_POS,
            MbCanKnownVehiclePropertyId.WINDOW_RR_POS,
        )
        else -> listOf(
            MbCanKnownVehiclePropertyId.WINDOW_FL_POS,
            MbCanKnownVehiclePropertyId.WINDOW_FR_POS,
            MbCanKnownVehiclePropertyId.WINDOW_RL_POS,
            MbCanKnownVehiclePropertyId.WINDOW_RR_POS,
        )
    }

    private class CanCommandPacer(
        private val context: Context,
        private val delayMs: Long = SEQUENTIAL_CAN_DELAY_MS,
    ) {
        private var sentCount = 0

        suspend fun set(propId: Int, value: Int) {
            if (sentCount++ > 0) delay(delayMs)
            sendSetMbCanProperty(context, propId, value)
        }

        suspend fun toggle(propId: Int) {
            if (sentCount++ > 0) delay(delayMs)
            sendToggleMbCanProperty(context, propId)
        }

        suspend fun applyBinaryArg(args: JSONObject, key: String, propId: Int): Int {
            if (!args.has(key) || args.isNull(key)) return 0
            applyBinary(propId, args.optString(key).lowercase())
            return 1
        }

        suspend fun applyBinary(propId: Int, state: String) {
            when (state) {
                "on" -> set(propId, 2)
                "off" -> set(propId, 1)
                else -> toggle(propId)
            }
        }

        suspend fun applyInvertedBinary(propId: Int, state: String) {
            when (state) {
                "on" -> set(propId, 1)
                "off" -> set(propId, 2)
                else -> toggle(propId)
            }
        }
    }

    suspend fun execute(context: Context, call: AssistantToolCall): AssistantToolExecutionResult {
        val appContext = context.applicationContext
        val reply = call.reply
        return when (call.tool) {
            "set_climate" -> executeClimate(appContext, call.args, reply)
            "set_heating" -> executeHeating(appContext, call.args, reply)
            "set_drive_mode" -> executeDriveMode(appContext, call.args, reply)
            "set_adas" -> executeAdas(appContext, call.args, reply)
            "set_body" -> executeBody(appContext, call.args, reply)
            "set_audio" -> executeAudio(appContext, call.args, reply)
            "set_display" -> executeDisplay(appContext, call.args, reply)
            "open_camera" -> executeOpenCamera(appContext, call.args, reply)
            "open_app" -> executeOpenApp(appContext, call.args, reply)
            "navigate_to" -> executeNavigateTo(appContext, call.args, reply)
            "call_contact" -> executeCallContact(appContext, call.args, reply)
            "get_status" -> executeGetStatus(appContext, call.args)
            "delegate_to_cloud" -> {
                val query = call.args.optString("query").trim()
                AssistantToolExecutionResult.CloudDelegation(
                    query = query,
                    fallbackReply = reply.trim(),
                )
            }
            "reply_only" -> AssistantToolExecutionResult.Executed(call.tool, reply.ifBlank { "Готово" })
            else -> AssistantToolExecutionResult.Failed(call.tool, "Неизвестная команда")
        }
    }

    internal fun normalizeCameraDirection(raw: String): String? =
        when (raw.trim().lowercase().replace('ё', 'е')) {
            "front", "forward", "ahead", "вперед", "спереди", "впереди", "перед" -> "front"
            "rear", "back", "behind", "назад", "сзади", "позади", "зад" -> "rear"
            "left", "влево", "налево", "слева" -> "left"
            "right", "вправо", "направо", "справа" -> "right"
            else -> null
        }

    private suspend fun executeOpenCamera(context: Context, args: JSONObject, reply: String): AssistantToolExecutionResult {
        val action = args.optString("action").lowercase()
        val mode = args.optString("mode").lowercase()
        return when (action.ifBlank { mode }) {
            "snap", "look" -> {
                val directionRaw = args.optString("direction").ifBlank { mode }
                val direction = normalizeCameraDirection(directionRaw)
                    ?: return AssistantToolExecutionResult.Failed(
                        "open_camera",
                        "Не указано направление камеры (вперёд, назад, влево или вправо)",
                    )
                AssistantToolExecutionResult.VisionCapture(
                    tool = "open_camera",
                    direction = direction,
                    question = args.optString("question").trim(),
                )
            }
            "close_all" -> {
                CamdCameraRepository.closeAll(context)
                AssistantToolExecutionResult.Executed("open_camera", reply.ifBlank { "Закрываю окна камер" })
            }
            "rec_on" -> {
                CamdCameraRepository.setRecorderEnabled(context, true)
                AssistantToolExecutionResult.Executed("open_camera", reply.ifBlank { "Регистратор включён" })
            }
            "rec_off" -> {
                CamdCameraRepository.setRecorderEnabled(context, false)
                AssistantToolExecutionResult.Executed("open_camera", reply.ifBlank { "Регистратор выключен" })
            }
            "rec_sos" -> {
                val res = CamdCameraRepository.triggerRecorderSos(context)
                if (res.isSuccess) {
                    AssistantToolExecutionResult.Executed("open_camera", reply.ifBlank { "Аварийная запись сохранена" })
                } else {
                    AssistantToolExecutionResult.Failed("open_camera", "Не удалось сохранить аварийную запись")
                }
            }
            "avm_hold" -> {
                CamdCameraRepository.setHoldStockAvm(context, true)
                AssistantToolExecutionResult.Executed("open_camera", reply.ifBlank { "Штатный круговой обзор отключён" })
            }
            "avm_release" -> {
                CamdCameraRepository.setHoldStockAvm(context, false)
                AssistantToolExecutionResult.Executed("open_camera", reply.ifBlank { "Штатный круговой обзор возвращён" })
            }
            else -> {
                launchLauncherAppFullscreen(context, "com.mengbo.avm")
                AssistantToolExecutionResult.Executed("open_camera", reply.ifBlank { "Открываю камеры 360" })
            }
        }
    }

    private suspend fun executeClimate(context: Context, args: JSONObject, reply: String): AssistantToolExecutionResult {
        val actions = mutableListOf<String>()
        val can = CanCommandPacer(context)
        if (can.applyBinaryArg(args, "power", MbCanKnownVehiclePropertyId.HVAC_POWER) > 0) {
            actions += "Климат ${formatActionState(args.optString("power"))}"
        }
        if (can.applyBinaryArg(args, "ac", MbCanKnownVehiclePropertyId.HVAC_POWER) > 0) {
            actions += "Кондиционер ${formatActionState(args.optString("ac"))}"
        }
        if (can.applyBinaryArg(args, "ac_max", MbCanKnownVehiclePropertyId.HVAC_AC_MAX) > 0) {
            actions += "AC MAX ${formatActionState(args.optString("ac_max"))}"
        }
        if (can.applyBinaryArg(args, "auto", MbCanKnownVehiclePropertyId.HVAC_AUTO_STATE) > 0) {
            actions += "Авто-климат ${formatActionState(args.optString("auto"))}"
        }
        if (can.applyBinaryArg(args, "sync", MbCanKnownVehiclePropertyId.HVAC_SYNC_SWITCH) > 0) {
            actions += "Синхронизация ${formatActionState(args.optString("sync"))}"
        }
        if (args.has("front_defrost") && !args.isNull("front_defrost")) {
            val state = args.optString("front_defrost").lowercase()
            val value = if (state == "off") {
                MbCanKnownVehiclePropertyId.HVAC_FAN_DIRECTION_FACE
            } else {
                MbCanKnownVehiclePropertyId.HVAC_FAN_DIRECTION_DEFROST
            }
            can.set(MbCanKnownVehiclePropertyId.HVAC_FAN_DIRECTION, value)
            actions += "Обдув лобового ${formatActionState(state)}"
        }
        if (can.applyBinaryArg(args, "rear_defrost", MbCanKnownVehiclePropertyId.HVAC_DEFROSTER_SWITCH) > 0) {
            actions += "Обогрев заднего стекла ${formatActionState(args.optString("rear_defrost"))}"
        }
        if (can.applyBinaryArg(args, "windscreen_heat", MbCanKnownVehiclePropertyId.FRONT_WINDSCREEN_HEAT_SWITCH) > 0) {
            actions += "Обогрев лобового ${formatActionState(args.optString("windscreen_heat"))}"
        }
        if (can.applyBinaryArg(args, "pm25", MbCanKnownVehiclePropertyId.HVAC_PM25_MONITORING) > 0) {
            actions += "Мониторинг PM2.5 ${formatActionState(args.optString("pm25"))}"
        }
        if (can.applyBinaryArg(args, "aqs", MbCanKnownVehiclePropertyId.HVAC_AQS) > 0) {
            actions += "Ионизация / очистка воздуха ${formatActionState(args.optString("aqs"))}"
        }
        if (can.applyBinaryArg(args, "anion", MbCanKnownVehiclePropertyId.HVAC_AQS) > 0) {
            actions += "Ионизация / очистка воздуха ${formatActionState(args.optString("anion"))}"
        }
        if (can.applyBinaryArg(args, "auto_ventilation", MbCanKnownVehiclePropertyId.HVAC_VENTILATION_AUTO_SWITCH) > 0) {
            actions += "Авто-вентиляция ${formatActionState(args.optString("auto_ventilation"))}"
        }
        if (can.applyBinaryArg(args, "first_blowing", MbCanKnownVehiclePropertyId.POWER_FIRST_BREATH) > 0) {
            actions += "Первое обдувание ${formatActionState(args.optString("first_blowing"))}"
        }
        if (can.applyBinaryArg(args, "bt_reduce_fan", MbCanKnownVehiclePropertyId.BT_REDUCED_WIND_SPEED) > 0) {
            actions += "Снижение обдува при звонке ${formatActionState(args.optString("bt_reduce_fan"))}"
        }
        if (args.has("custom_mode") && !args.isNull("custom_mode")) {
            val rawName = args.optString("custom_mode").lowercase()
            val modeVal = AssistantToolSafety.resolveHvacCustomModeValue(rawName)
            if (modeVal != null) {
                can.set(MbCanKnownVehiclePropertyId.HVAC_CUSTOM, modeVal)
                val label = when (modeVal) {
                    HvacCustomMode.Eco.mbCanValue -> "Эко"
                    HvacCustomMode.Comfort.mbCanValue -> "Комфорт"
                    else -> "Сильный"
                }
                actions += "Режим климата: $label"
            }
        }

        if (args.has("recirc") && !args.isNull("recirc")) {
            val state = args.optString("recirc").lowercase()
            LauncherRecirculationAutomation.onManualToggleRequested()
            when (state) {
                "on" -> {
                    can.set(
                        MbCanKnownVehiclePropertyId.HVAC_AIR_RECIRCULATION,
                        MbCanKnownVehiclePropertyId.HVAC_AIR_RECIRCULATION_VALUE_ON,
                    )
                    actions += "Рециркуляция вкл"
                }
                "off" -> {
                    can.set(
                        MbCanKnownVehiclePropertyId.HVAC_AIR_RECIRCULATION,
                        MbCanKnownVehiclePropertyId.HVAC_AIR_RECIRCULATION_VALUE_OFF,
                    )
                    actions += "Рециркуляция выкл"
                }
                "toggle" -> {
                    can.toggle(MbCanKnownVehiclePropertyId.HVAC_AIR_RECIRCULATION)
                    actions += "Рециркуляция переключена"
                }
            }
        }

        if (args.has("driver_temp") && !args.isNull("driver_temp")) {
            val celsius = args.optDouble("driver_temp", Double.NaN).toFloat()
            if (!celsius.isNaN()) {
                val clamped = AssistantToolSafety.clampTempCelsius(celsius)
                can.set(
                    MbCanKnownVehiclePropertyId.HVAC_TEMPERATURE,
                    AssistantToolSafety.tempCelsiusToRaw(clamped),
                )
                actions += "Температура водителя ${formatTempCelsius(clamped)}"
            }
        }
        if (args.has("pass_temp") && !args.isNull("pass_temp")) {
            val celsius = args.optDouble("pass_temp", Double.NaN).toFloat()
            if (!celsius.isNaN()) {
                val clamped = AssistantToolSafety.clampTempCelsius(celsius)
                can.set(
                    MbCanKnownVehiclePropertyId.HVAC_FR_TEMPERATURE,
                    AssistantToolSafety.tempCelsiusToRaw(clamped),
                )
                actions += "Температура пассажира ${formatTempCelsius(clamped)}"
            }
        }
        if (args.has("temp_delta") && !args.isNull("temp_delta")) {
            val delta = args.optDouble("temp_delta", 0.0).toFloat()
            if (delta != 0f) {
                val curCelsius = CanDataRepository.climateSetTemperature1.value ?: 22.0f
                val nextCelsius = AssistantToolSafety.clampTempCelsius(curCelsius + delta.coerceIn(-5f, 5f))
                can.set(
                    MbCanKnownVehiclePropertyId.HVAC_TEMPERATURE,
                    AssistantToolSafety.tempCelsiusToRaw(nextCelsius),
                )
                actions += "Температура ${formatTempCelsius(nextCelsius)}"
            }
        }
        if (args.has("fan_speed") && !args.isNull("fan_speed")) {
            val speed = args.optInt("fan_speed", -1)
            if (speed in 1..8) {
                can.set(MbCanKnownVehiclePropertyId.HVAC_FAN_SPEED, speed)
                actions += "Скорость обдува: $speed"
            }
        }
        if (args.has("fan_dir") && !args.isNull("fan_dir")) {
            val dirName = args.optString("fan_dir").lowercase()
            val dir = when (dirName) {
                "face" -> MbCanKnownVehiclePropertyId.HVAC_FAN_DIRECTION_FACE
                "foot", "feet" -> MbCanKnownVehiclePropertyId.HVAC_FAN_DIRECTION_FOOT
                "face_foot" -> MbCanKnownVehiclePropertyId.HVAC_FAN_DIRECTION_FACE_FOOT
                "defrost" -> MbCanKnownVehiclePropertyId.HVAC_FAN_DIRECTION_DEFROST
                "defrost_foot" -> MbCanKnownVehiclePropertyId.HVAC_FAN_DIRECTION_DEFROST_FOOT
                else -> null
            }
            if (dir != null) {
                can.set(MbCanKnownVehiclePropertyId.HVAC_FAN_DIRECTION, dir)
                val label = when (dirName) {
                    "face" -> "в лицо"
                    "foot", "feet" -> "в ноги"
                    "face_foot" -> "в лицо и ноги"
                    "defrost" -> "на лобовое"
                    "defrost_foot" -> "на лобовое и в ноги"
                    else -> dirName
                }
                actions += "Обдув $label"
            }
        }

        return if (actions.isNotEmpty()) {
            AssistantToolExecutionResult.Executed(
                "set_climate",
                reply.ifBlank { actions.joinToString(", ") },
            )
        } else {
            AssistantToolExecutionResult.Failed("set_climate", "Не удалось разобрать параметры климата")
        }
    }

    private suspend fun executeHeating(context: Context, args: JSONObject, reply: String): AssistantToolExecutionResult {
        val actions = mutableListOf<String>()
        val can = CanCommandPacer(context)
        if (can.applyBinaryArg(args, "steering_wheel", MbCanKnownVehiclePropertyId.STEERING_WHEEL_HEAT_SWITCH) > 0) {
            actions += "Обогрев руля ${formatActionState(args.optString("steering_wheel"))}"
        }

        val hasHeat = args.has("heat") && !args.isNull("heat")
        val hasVent = args.has("vent") && !args.isNull("vent")
        val rawSeatTarget = args.optString("seat").lowercase()
        val seatTarget = if (rawSeatTarget.isBlank() && (hasHeat || hasVent)) "fl" else rawSeatTarget
        val level = when {
            hasHeat -> args.optInt("heat", 0).coerceIn(0, 3)
            hasVent -> args.optInt("vent", 0).coerceIn(0, 3)
            else -> null
        }
        val rawValue: Int? = when {
            hasHeat -> AssistantToolSafety.seatHeatToRaw(level ?: 0)
            hasVent -> AssistantToolSafety.seatVentToRaw(level ?: 0)
            else -> null
        }

        if (rawValue != null && seatTarget.isNotBlank()) {
            val props = when (seatTarget) {
                "fl", "driver" -> listOf(MbCanKnownVehiclePropertyId.FRONT_LEFT_SEAT_HEAT_VENT_SWITCH)
                "fr", "passenger" -> listOf(MbCanKnownVehiclePropertyId.FRONT_RIGHT_SEAT_HEAT_VENT_SWITCH)
                "front" -> listOf(
                    MbCanKnownVehiclePropertyId.FRONT_LEFT_SEAT_HEAT_VENT_SWITCH,
                    MbCanKnownVehiclePropertyId.FRONT_RIGHT_SEAT_HEAT_VENT_SWITCH,
                )
                "rl" -> listOf(MbCanKnownVehiclePropertyId.REAR_LEFT_SEAT_HEAT_SWITCH)
                "rr" -> listOf(MbCanKnownVehiclePropertyId.REAR_RIGHT_SEAT_HEAT_SWITCH)
                "all" -> listOf(
                    MbCanKnownVehiclePropertyId.FRONT_LEFT_SEAT_HEAT_VENT_SWITCH,
                    MbCanKnownVehiclePropertyId.FRONT_RIGHT_SEAT_HEAT_VENT_SWITCH,
                    MbCanKnownVehiclePropertyId.REAR_LEFT_SEAT_HEAT_SWITCH,
                    MbCanKnownVehiclePropertyId.REAR_RIGHT_SEAT_HEAT_SWITCH,
                )
                else -> emptyList()
            }
            var appliedSeats = 0
            for (propId in props) {
                val isRear = propId == MbCanKnownVehiclePropertyId.REAR_LEFT_SEAT_HEAT_SWITCH ||
                    propId == MbCanKnownVehiclePropertyId.REAR_RIGHT_SEAT_HEAT_SWITCH
                // Rear seats support heat only (1..4); skip vent values.
                if (isRear && rawValue > 4) continue
                can.set(propId, rawValue)
                appliedSeats++
            }
            if (appliedSeats > 0) {
                val seatLabel = when (seatTarget) {
                    "fl", "driver" -> "сиденья водителя"
                    "fr", "passenger" -> "сиденья пассажира"
                    "front" -> "передних сидений"
                    "rl" -> "заднего левого сиденья"
                    "rr" -> "заднего правого сиденья"
                    "all" -> "всех сидений"
                    else -> "сиденья"
                }
                val featureLabel = if (hasHeat) "Подогрев" else "Вентиляция"
                actions += if ((level ?: 0) <= 0) {
                    "$featureLabel $seatLabel выкл"
                } else {
                    "$featureLabel $seatLabel: $level"
                }
            }
        }

        return if (actions.isNotEmpty()) {
            AssistantToolExecutionResult.Executed(
                "set_heating",
                reply.ifBlank { actions.joinToString(", ") },
            )
        } else {
            AssistantToolExecutionResult.Failed("set_heating", "Не удалось разобрать параметры обогрева")
        }
    }

    private suspend fun executeDriveMode(context: Context, args: JSONObject, reply: String): AssistantToolExecutionResult {
        val actions = mutableListOf<String>()
        val can = CanCommandPacer(context)
        val mode = args.optString("mode").lowercase()
        if (mode.isNotBlank()) {
            val (std, wet, label) = when (mode) {
                "normal", "nor", "comfort" -> Triple(0, 2, "Нормальный")
                "sport", "spt" -> Triple(1, 0, "Спорт")
                "eco" -> Triple(2, 1, "Эко")
                "snow" -> Triple(3, 3, "Снег")
                "mud" -> Triple(4, 4, "Грязь")
                "sand" -> Triple(5, 5, "Песок")
                "smart" -> Triple(6, 6, "Смарт")
                else -> return AssistantToolExecutionResult.Failed("set_drive_mode", "Неизвестный режим: $mode")
            }
            LauncherGasPedalSportAutomation.onManualDriveModeSelection()
            can.set(MbCanKnownVehiclePropertyId.VEHICLE_DRIVEMODE, std)
            if (!LauncherAppConfigStore.isManualGearbox(context)) {
                can.set(MbCanKnownVehiclePropertyId.VEHICLE_DRIVEMODE_6DCT_WET, wet)
            }
            actions += "Режим: $label"
        }
        if (args.has("eps_mode") && !args.isNull("eps_mode")) {
            val epsRaw = AssistantToolSafety.resolveEpsModeValue(args.optString("eps_mode"))
            if (epsRaw != null) {
                can.set(MbCanKnownVehiclePropertyId.VEHICLE_PROPERTY_EPS_MODE, epsRaw)
                val epsLabel = when (epsRaw) {
                    1 -> "Эко"
                    2 -> "Комфорт"
                    else -> "Спорт"
                }
                actions += "Режим руля (EPS): $epsLabel"
            }
        }
        if (args.has("steering_mode") && !args.isNull("steering_mode")) {
            val steerRaw = AssistantToolSafety.resolveEpsModeValue(args.optString("steering_mode"))
            if (steerRaw != null) {
                can.set(MbCanKnownVehiclePropertyId.VEHICLE_PROPERTY_STEERING_MODE, steerRaw)
                val steerLabel = when (steerRaw) {
                    1 -> "Эко"
                    2 -> "Комфорт"
                    else -> "Спорт"
                }
                actions += "Рулевое управление: $steerLabel"
            }
        }
        return if (actions.isNotEmpty()) {
            AssistantToolExecutionResult.Executed("set_drive_mode", reply.ifBlank { actions.joinToString(", ") })
        } else {
            AssistantToolExecutionResult.Failed("set_drive_mode", "Не указан режим движения")
        }
    }

    private suspend fun executeAdas(context: Context, args: JSONObject, reply: String): AssistantToolExecutionResult {
        val target = args.optString("target").lowercase()
        val state = args.optString("state", "toggle").lowercase()
        val can = CanCommandPacer(context)
        when (target) {
            "cruise", "acc" -> {
                val cruiseState = LauncherCruisePresetController.currentAccCruiseState()
                if (state == "off") {
                    return if (cruiseState == AccCruiseState.Off) {
                        AssistantToolExecutionResult.Executed("set_adas", "Круиз-контроль уже выключен")
                    } else {
                        LauncherCruisePresetController.launchFullOff(context)
                        AssistantToolExecutionResult.Executed("set_adas", "Круиз-контроль выключен")
                    }
                }
                if (cruiseState == AccCruiseState.Fault) {
                    return AssistantToolExecutionResult.Failed("set_adas", "Круиз-контроль в ошибке")
                }
                val isConventional = LauncherAppConfigStore.isConventionalCruise(context)
                val tjaState = UniversalCanRepository.tjaIcaState.value
                val ngpAvailable = isNgpAvailableForCruise(isConventional, tjaState)
                LauncherCruisePresetController.launchEngageCruiseOrNgp(context, preferNgp = ngpAvailable)
                val msg = when {
                    cruiseState == AccCruiseState.Active || cruiseState == AccCruiseState.Override -> {
                        when {
                            ngpAvailable && tjaState !is MbCanBinaryState.On -> "Включаю NGP (круиз уже активен)"
                            ngpAvailable -> "Круиз-контроль (NGP) уже включён"
                            isConventional -> "Круиз-контроль уже включён"
                            else -> "ACC уже включён"
                        }
                    }
                    ngpAvailable -> "Включаю круиз-контроль (NGP)"
                    isConventional -> "Включаю круиз-контроль"
                    else -> "Включаю адаптивный круиз (ACC)"
                }
                return AssistantToolExecutionResult.Executed("set_adas", msg)
            }
            "smart_cruise", "smart_acc" -> {
                val cruiseState = LauncherCruisePresetController.currentAccCruiseState()
                if (state == "off") {
                    return if (cruiseState == AccCruiseState.Off) {
                        LauncherCruisePresetController.setSmartSpeedLimitActive(false)
                        AssistantToolExecutionResult.Executed("set_adas", "Умный круиз уже выключен")
                    } else {
                        LauncherCruisePresetController.launchFullOff(context)
                        AssistantToolExecutionResult.Executed("set_adas", "Умный круиз выключен")
                    }
                }
                if (cruiseState == AccCruiseState.Fault) {
                    return AssistantToolExecutionResult.Failed("set_adas", "Круиз-контроль в ошибке")
                }
                val isConventional = LauncherAppConfigStore.isConventionalCruise(context)
                val ngpAvailable = isNgpAvailableForCruise(isConventional, UniversalCanRepository.tjaIcaState.value)
                val limit = LauncherCruisePresetController.currentEffectiveSpeedLimit(context)
                val offset = LauncherAppConfigStore.adasAccSpeedOffset(context)
                LauncherCruisePresetController.launchSmartCruiseWithSpeedLimit(context)
                val modeLabel = when {
                    ngpAvailable -> "NGP"
                    isConventional -> "круиз-контроль"
                    else -> "ACC"
                }
                val msg = if (limit != null) {
                    val targetSpeed = computeSmartCruiseTargetSpeed(limit, offset)
                    "Включаю $modeLabel, через 2 с скорость $targetSpeed км/ч"
                } else {
                    "Включаю $modeLabel (ограничение скорости не обнаружено)"
                }
                return AssistantToolExecutionResult.Executed("set_adas", msg)
            }
            "lka", "las", "las_mode" -> {
                val lasVal = AssistantToolSafety.resolveLasModeValue(state)
                    ?: return AssistantToolExecutionResult.Failed("set_adas", "Неизвестный режим полосы: $state")
                can.set(MbCanKnownVehiclePropertyId.LAS_MODE_SELECTION, lasVal)
                val msg = when (lasVal) {
                    MbCanKnownVehiclePropertyId.LAS_MODE_LDW -> "Режим полосы: LDW"
                    MbCanKnownVehiclePropertyId.LAS_MODE_LKA -> "Удержание в полосе: LKA"
                    else -> "Удержание в полосе выкл"
                }
                return AssistantToolExecutionResult.Executed("set_adas", reply.ifBlank { msg })
            }
            "fcw_sensitivity" -> {
                val raw = AssistantToolSafety.resolveFcwSensitivityValue(state)
                    ?: return AssistantToolExecutionResult.Failed("set_adas", "Неизвестная чувствительность FCW: $state")
                can.set(MbCanKnownVehiclePropertyId.FCW_OPTION, raw)
                val label = when (state) {
                    "far", "high" -> "далеко"
                    "near", "low" -> "близко"
                    else -> "стандарт"
                }
                return AssistantToolExecutionResult.Executed("set_adas", reply.ifBlank { "Чувствительность FCW: $label" })
            }
            "ldw_sensitivity" -> {
                val raw = when (state) {
                    "high" -> 1
                    "low" -> 0
                    else -> return AssistantToolExecutionResult.Failed("set_adas", "Неизвестная чувствительность LDW: $state")
                }
                can.set(MbCanKnownVehiclePropertyId.LAS_SENSITIVITY_LEVEL, raw)
                val label = if (raw == 1) "высокая" else "низкая"
                return AssistantToolExecutionResult.Executed("set_adas", reply.ifBlank { "Чувствительность LDW: $label" })
            }
        }
        val (propId, label) = when (target) {
            "parking_radar" -> MbCanKnownVehiclePropertyId.PARKING_RADAR_SWITCH to "Парктроник"
            "avh" -> MbCanKnownVehiclePropertyId.AVH_SWITCH to "Auto Hold"
            "hdc" -> MbCanKnownVehiclePropertyId.HDC_SWITCH to "Помощь при спуске"
            "esc_off" -> MbCanKnownVehiclePropertyId.ESC_OFF_SWITCH to "ESC Off"
            "fcw" -> MbCanKnownVehiclePropertyId.FCW_SWITCH to "FCW"
            "aeb" -> MbCanKnownVehiclePropertyId.ACC_AUTOBRAKE_SW to "Автоторможение (AEB)"
            "distance_warning" -> MbCanKnownVehiclePropertyId.SAFE_DISTANCE_WARNING to "Контроль дистанции"
            "ngp", "tja_ica" -> MbCanKnownVehiclePropertyId.TJA_ICA_SWITCH to "NGP (TJA/ICA)"
            "bsd" -> MbCanKnownVehiclePropertyId.BSD_SWITCH to "Контроль слепых зон"
            "dow" -> MbCanKnownVehiclePropertyId.DOW_SWITCH to "DOW"
            "ldw" -> MbCanKnownVehiclePropertyId.LDW_SWITCH to "LDW"
            "hma" -> MbCanKnownVehiclePropertyId.HMA_SWITCH to "Автодальний"
            else -> return AssistantToolExecutionResult.Failed("set_adas", "Неизвестная система: $target")
        }
        if (target == "parking_radar") {
            when (state) {
                "on" -> can.set(propId, MbCanKnownVehiclePropertyId.PARKING_RADAR_SWITCH_VALUE_ON)
                "off" -> can.set(propId, MbCanKnownVehiclePropertyId.PARKING_RADAR_SWITCH_VALUE_OFF)
                else -> can.toggle(propId)
            }
        } else {
            can.applyBinary(propId, state)
        }
        return AssistantToolExecutionResult.Executed(
            "set_adas",
            reply.ifBlank { "$label ${formatActionState(state)}" },
        )
    }

    private suspend fun executeBody(context: Context, args: JSONObject, reply: String): AssistantToolExecutionResult {
        val target = args.optString("target").lowercase()
        val state = args.optString("state", "toggle").lowercase()
        val speed = CanDataRepository.carSpeedAccurate.value ?: CanDataRepository.carSpeed.value
        if (!AssistantToolSafety.isBodyTargetAllowedAtSpeed(target, speed)) {
            return AssistantToolExecutionResult.Blocked("set_body", "Недоступно на ходу")
        }
        val can = CanCommandPacer(context)
        return when (target) {
            "mirrors" -> {
                val propId = MbCanKnownVehiclePropertyId.MIRROR_FOLD_SWITCH
                val foldVal = AssistantToolSafety.resolveMirrorFoldValue(state)
                val msg = when (foldVal) {
                    MIRROR_FOLD_SWITCH_VALUE_FOLD -> {
                        can.set(propId, MIRROR_FOLD_SWITCH_VALUE_FOLD)
                        "Складываю зеркала"
                    }
                    MIRROR_FOLD_SWITCH_VALUE_UNFOLD -> {
                        can.set(propId, MIRROR_FOLD_SWITCH_VALUE_UNFOLD)
                        "Раскладываю зеркала"
                    }
                    else -> {
                        can.toggle(propId)
                        "Зеркала переключены"
                    }
                }
                AssistantToolExecutionResult.Executed("set_body", reply.ifBlank { msg })
            }
            "mirror_autofold" -> {
                can.applyBinary(MbCanKnownVehiclePropertyId.MIRROR_AUTOFOLD, state)
                AssistantToolExecutionResult.Executed(
                    "set_body",
                    reply.ifBlank { "Автоскладывание зеркал ${formatActionState(state)}" },
                )
            }
            "trunk" -> {
                if (!isTrunkOpenAllowed(context)) {
                    return AssistantToolExecutionResult.Blocked("set_body", "Переведите КПП в P для багажника")
                }
                val msg = if (state == "pause") {
                    can.set(
                        MbCanKnownVehiclePropertyId.VEHICLE_PLG_CONTROL,
                        MbCanKnownVehiclePropertyId.VEHICLE_PLG_CONTROL_PAUSE,
                    )
                    "Багажник остановлен"
                } else {
                    can.set(
                        MbCanKnownVehiclePropertyId.VEHICLE_PLG_CONTROL,
                        MbCanKnownVehiclePropertyId.VEHICLE_PLG_CONTROL_OPEN_CLOSE,
                    )
                    // Stock MBVehicleManager.openClosePlgControl pulses 1 then resets to 0.
                    can.set(
                        MbCanKnownVehiclePropertyId.VEHICLE_PLG_CONTROL,
                        MbCanKnownVehiclePropertyId.VEHICLE_PLG_CONTROL_RESET,
                    )
                    when (state) {
                        "open" -> "Открываю багажник"
                        "close" -> "Закрываю багажник"
                        else -> "Переключаю багажник"
                    }
                }
                AssistantToolExecutionResult.Executed("set_body", reply.ifBlank { msg })
            }
            "light_control", "headlights" -> {
                val raw = AssistantToolSafety.resolveLightControlValue(state)
                    ?: return AssistantToolExecutionResult.Failed("set_body", "Неизвестный режим фар: $state")
                can.set(MbCanKnownVehiclePropertyId.LIGHT_CONTROL, raw)
                val label = when (raw) {
                    HeadlightMode.Auto.rawValue -> "авто"
                    HeadlightMode.Park.rawValue -> "габариты"
                    HeadlightMode.Low.rawValue -> "ближний"
                    else -> "выкл"
                }
                AssistantToolExecutionResult.Executed("set_body", reply.ifBlank { "Режим фар: $label" })
            }
            "low_beam_height" -> {
                val level = (if (args.has("level") && !args.isNull("level")) args.optInt("level", -1) else state.toIntOrNull() ?: -1)
                    .takeIf { it in 1..4 }
                    ?: return AssistantToolExecutionResult.Failed("set_body", "Уровень корректора фар должен быть 1–4")
                can.set(MbCanKnownVehiclePropertyId.HIGHBEAM_ADJUST, level)
                AssistantToolExecutionResult.Executed("set_body", reply.ifBlank { "Корректор фар: $level" })
            }
            "follow_me_home" -> {
                val raw = AssistantToolSafety.resolveFollowMeHomeValue(state)
                    ?: return AssistantToolExecutionResult.Failed("set_body", "Неизвестный режим сопровождения: $state")
                can.set(MbCanKnownVehiclePropertyId.HEADLIGHTS_HOMELIGHT_DELAY, raw)
                val label = when (raw) {
                    FollowMeHomeMode.Sec30.mbCanWriteValue -> "30 сек"
                    FollowMeHomeMode.Sec60.mbCanWriteValue -> "60 сек"
                    else -> "выкл"
                }
                AssistantToolExecutionResult.Executed("set_body", reply.ifBlank { "Сопровождение домой: $label" })
            }
            "turn_flashes" -> {
                val requested = if (args.has("level") && !args.isNull("level")) args.optInt("level", -1) else state.toIntOrNull() ?: -1
                val raw = AssistantToolSafety.resolveTurnFlashCountValue(requested)
                    ?: return AssistantToolExecutionResult.Failed("set_body", "Допустимо 3, 5 или 7 миганий")
                can.set(MbCanKnownVehiclePropertyId.TURN_FLASH_COUNT, raw)
                val blinks = CarSettingsLocksLightsDomain.turnFlashCountBlinks(raw) ?: requested
                AssistantToolExecutionResult.Executed("set_body", reply.ifBlank { "Поворотник: $blinks миганий" })
            }
            "rear_fog" -> {
                can.applyBinary(MbCanKnownVehiclePropertyId.REAR_FOG_LIGHT, state)
                AssistantToolExecutionResult.Executed(
                    "set_body",
                    reply.ifBlank { "Задняя ПТФ ${formatActionState(state)}" },
                )
            }
            "wireless_charging" -> {
                can.applyBinary(MbCanKnownVehiclePropertyId.CHG_WIRELESS_SWITCH, state)
                AssistantToolExecutionResult.Executed(
                    "set_body",
                    reply.ifBlank { "Беспроводная зарядка ${formatActionState(state)}" },
                )
            }
            "door_autolock" -> {
                can.applyBinary(MbCanKnownVehiclePropertyId.DOOR_AUTO_LOCK, state)
                AssistantToolExecutionResult.Executed(
                    "set_body",
                    reply.ifBlank { "Автозапирание ${formatActionState(state)}" },
                )
            }
            "door_autounlock" -> {
                // DOOR_IGNOFF_UNLOCK is inverted on A9 mbCAN: 1 = on, 2 = off.
                can.applyInvertedBinary(MbCanKnownVehiclePropertyId.DOOR_IGNOFF_UNLOCK, state)
                AssistantToolExecutionResult.Executed(
                    "set_body",
                    reply.ifBlank { "Автоотпирание ${formatActionState(state)}" },
                )
            }
            "unlock_mode" -> {
                val raw = when (state) {
                    "driver", "driver_only" -> 1
                    "all", "all_doors" -> 2
                    else -> return AssistantToolExecutionResult.Failed("set_body", "Неизвестный режим разблокировки: $state")
                }
                can.set(MbCanKnownVehiclePropertyId.DRIVER_UNLOCK_MODE, raw)
                val label = if (raw == 1) "только водительская" else "все двери"
                AssistantToolExecutionResult.Executed("set_body", reply.ifBlank { "Разблокировка: $label" })
            }
            "lock_feedback" -> {
                val raw = when (state) {
                    "light" -> CarSettingsLocksLightsDomain.REMOTE_LOCK_FEEDBACK_LIGHT
                    "horn", "sound" -> CarSettingsLocksLightsDomain.REMOTE_LOCK_FEEDBACK_HORN
                    "light_horn", "both" -> CarSettingsLocksLightsDomain.REMOTE_LOCK_FEEDBACK_LIGHT_HORN
                    else -> return AssistantToolExecutionResult.Failed("set_body", "Неизвестный режим обратной связи: $state")
                }
                can.set(MbCanKnownVehiclePropertyId.DEFENCES_PROMPT, raw)
                val label = when (raw) {
                    CarSettingsLocksLightsDomain.REMOTE_LOCK_FEEDBACK_LIGHT -> "свет"
                    CarSettingsLocksLightsDomain.REMOTE_LOCK_FEEDBACK_HORN -> "звук"
                    else -> "свет и звук"
                }
                AssistantToolExecutionResult.Executed("set_body", reply.ifBlank { "Подтверждение запирания: $label" })
            }
            "wiper_maintenance" -> {
                can.applyBinary(MbCanKnownVehiclePropertyId.WIPER_MAINTENANCE_SWITCH, state)
                AssistantToolExecutionResult.Executed(
                    "set_body",
                    reply.ifBlank { "Сервисный режим дворников ${formatActionState(state)}" },
                )
            }
            "wiper_sensitivity" -> {
                val level = (if (args.has("level") && !args.isNull("level")) args.optInt("level", -1) else state.toIntOrNull() ?: -1)
                    .takeIf { it in 1..4 }
                    ?: return AssistantToolExecutionResult.Failed("set_body", "Чувствительность дворников должна быть 1–4")
                can.set(MbCanKnownVehiclePropertyId.WIPER_SENSITIVITY, level)
                AssistantToolExecutionResult.Executed("set_body", reply.ifBlank { "Чувствительность дворников: $level" })
            }
            "rear_wiper" -> {
                can.applyBinary(MbCanKnownVehiclePropertyId.REAR_WIPER, state)
                AssistantToolExecutionResult.Executed(
                    "set_body",
                    reply.ifBlank { "Задний дворник ${formatActionState(state)}" },
                )
            }
            "car_wash_mode" -> {
                can.applyBinary(MbCanKnownVehiclePropertyId.VEHICLE_VEHWASH_MODESET, state)
                AssistantToolExecutionResult.Executed(
                    "set_body",
                    reply.ifBlank { "Режим мойки ${formatActionState(state)}" },
                )
            }
            "window_fl", "window_fr", "window_rl", "window_rr", "windows", "windows_front", "windows_rear" -> {
                val isAndroid10 = UniversalCanRepository.mode.value == HeadUnitCanMode.Android10Vhal
                val percent = if (args.has("percent") && !args.isNull("percent")) {
                    args.optInt("percent", -1).takeIf { it in 0..100 }
                } else {
                    null
                }
                val writeValue = AssistantToolSafety.resolveWindowWriteValue(state, percent, isAndroid10)
                    ?: return AssistantToolExecutionResult.Failed("set_body", "Не указано действие для окна")
                val props = resolveWindowPropertySequence(target)
                val label = when (target) {
                    "window_fl" -> "Окно водителя"
                    "window_fr" -> "Окно пассажира"
                    "window_rl" -> "Заднее левое окно"
                    "window_rr" -> "Заднее правое окно"
                    "windows_front" -> "Передние окна"
                    "windows_rear" -> "Задние окна"
                    else -> "Все окна"
                }
                for (propId in props) {
                    can.set(propId, writeValue)
                }
                AssistantToolExecutionResult.Executed(
                    "set_body",
                    reply.ifBlank { formatOpeningReply(label, state, percent) },
                )
            }
            "sunroof" -> {
                val percent = if (args.has("percent") && !args.isNull("percent")) {
                    args.optInt("percent", -1).takeIf { it in 0..100 }
                } else {
                    null
                }
                val writeValue = AssistantToolSafety.resolveSunroofWriteValue(state, percent)
                    ?: return AssistantToolExecutionResult.Failed("set_body", "Не указано действие для люка")
                sendSetMbCanProperty(context, MbCanKnownVehiclePropertyId.SUNROOF_CONTROL, writeValue)
                AssistantToolExecutionResult.Executed(
                    "set_body",
                    reply.ifBlank { formatOpeningReply("Люк", state, percent) },
                )
            }
            "sunshade" -> {
                val percent = if (args.has("percent") && !args.isNull("percent")) {
                    args.optInt("percent", -1).takeIf { it in 0..100 }
                } else {
                    null
                }
                val writeValue = AssistantToolSafety.resolveSunshadeWriteValue(state, percent)
                    ?: return AssistantToolExecutionResult.Failed("set_body", "Не указано действие для шторки")
                sendSetMbCanProperty(context, MbCanKnownVehiclePropertyId.SUNSHADE_POS, writeValue)
                AssistantToolExecutionResult.Executed(
                    "set_body",
                    reply.ifBlank { formatOpeningReply("Шторка", state, percent) },
                )
            }
            else -> AssistantToolExecutionResult.Failed("set_body", "Неизвестный узел: $target")
        }
    }

    private suspend fun executeAudio(context: Context, args: JSONObject, reply: String): AssistantToolExecutionResult {
        val action = args.optString("action").lowercase()
        if (action.isNotBlank()) {
            val actionReply = when (action) {
                "play" -> {
                    val pkg = SharedMediaControlService.resumeActive(context)
                    DclLogRecorder.log("Assistant", "Media play -> ${pkg ?: "none"}")
                    if (pkg != null) "Воспроизведение" else "Нет активного плеера"
                }
                "pause" -> {
                    val pkg = SharedMediaControlService.pauseActive(context)
                    DclLogRecorder.log("Assistant", "Media pause -> ${pkg ?: "none"}")
                    if (pkg != null) "Пауза" else "Сейчас ничего не играет"
                }
                "next" -> {
                    val pkg = SharedMediaControlService.skipToNextActive(context)
                    DclLogRecorder.log("Assistant", "Media next -> ${pkg ?: "none"}")
                    if (pkg != null) "Следующий трек" else "Нет активного плеера"
                }
                "prev", "previous" -> {
                    val pkg = SharedMediaControlService.skipToPreviousActive(context)
                    DclLogRecorder.log("Assistant", "Media prev -> ${pkg ?: "none"}")
                    if (pkg != null) "Предыдущий трек" else "Нет активного плеера"
                }
                "like", "toggle_like" -> {
                    val pkg = SharedMediaControlService.toggleLikeActive(context)
                    DclLogRecorder.log("Assistant", "Media like -> ${pkg ?: "none"}")
                    if (pkg != null) "Лайк переключён" else "Нет активного плеера с поддержкой лайка"
                }
                "mute" -> {
                    val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                    am?.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_MUTE, 0)
                    "Звук выключен"
                }
                "unmute" -> {
                    val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                    am?.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, 0)
                    "Звук включён"
                }
                else -> "Мультимедиа обновлено"
            }
            return AssistantToolExecutionResult.Executed("set_audio", reply.ifBlank { actionReply })
        }

        val audioActions = mutableListOf<String>()
        if (args.has("headrest") && !args.isNull("headrest")) {
            val modeVal = AssistantToolSafety.resolveHeadrestValue(args.optString("headrest"))
            if (modeVal != null) {
                PlatformAudioRepository.setHeadrestMode(modeVal)
                val label = when (modeVal) {
                    PlatformAudioDomain.HEADREST_ONLY -> "только подголовник"
                    PlatformAudioDomain.HEADREST_ASSIST -> "ассистент"
                    else -> "выкл"
                }
                audioActions += "Динамик подголовника: $label"
            }
        }
        if (args.has("eq_mode") && !args.isNull("eq_mode")) {
            val modeVal = AssistantToolSafety.resolveEqModeValue(args.optString("eq_mode"))
            if (modeVal != null) {
                UniversalCanRepository.execute(MbCanCommand.SetAudioProperty(MbCanKnownAudioPropertyId.EQ_MODE, modeVal))
                val label = when (modeVal) {
                    CarSettingsAudioDomain.EQ_MODE_POP -> "Поп"
                    CarSettingsAudioDomain.EQ_MODE_ROCK -> "Рок"
                    CarSettingsAudioDomain.EQ_MODE_JAZZ -> "Джаз"
                    CarSettingsAudioDomain.EQ_MODE_CLASSIC -> "Классика"
                    CarSettingsAudioDomain.EQ_MODE_VOICE -> "Голос"
                    else -> "Свой"
                }
                audioActions += "Эквалайзер: $label"
            }
        }
        suspend fun applyEqBand(key: String, propId: Int, label: String) {
            if (!args.has(key) || args.isNull(key)) return
            val value = args.optInt(key, Int.MIN_VALUE)
            if (value == Int.MIN_VALUE) return
            val clamped = value.coerceIn(CarSettingsAudioDomain.eqBandUiRange.first, CarSettingsAudioDomain.eqBandUiRange.last)
            UniversalCanRepository.execute(MbCanCommand.SetAudioProperty(propId, clamped))
            audioActions += "$label: $clamped"
        }
        applyEqBand("eq_bass", MbCanKnownAudioPropertyId.EQ_BAND_BASS, "Бас")
        applyEqBand("eq_middle", MbCanKnownAudioPropertyId.EQ_BAND_MIDDLE, "Средние")
        applyEqBand("eq_treble", MbCanKnownAudioPropertyId.EQ_BAND_TREBLE, "Высокие")
        applyEqBand("balance", MbCanKnownAudioPropertyId.BALANCE, "Баланс")
        applyEqBand("fader", MbCanKnownAudioPropertyId.FADER, "Фейдер")

        if (args.has("volume_speed") && !args.isNull("volume_speed")) {
            val raw = args.optInt("volume_speed", -1).takeIf { it in CarSettingsAudioDomain.volumeSpeedUiRange }
            if (raw != null) {
                UniversalCanRepository.execute(MbCanCommand.SetAudioProperty(MbCanKnownAudioPropertyId.VOLUME_SPEED, raw))
                audioActions += "Громкость по скорости: $raw"
            }
        }
        if (args.has("key_tone") && !args.isNull("key_tone")) {
            val raw = args.optInt("key_tone", -1).takeIf { it in 0..3 }
            if (raw != null) {
                UniversalCanRepository.execute(MbCanCommand.SetAudioProperty(MbCanKnownAudioPropertyId.VOLUME_KEY, raw))
                audioActions += "Звук клавиш: $raw"
            }
        }
        if (args.has("radar_volume") && !args.isNull("radar_volume")) {
            val raw = args.optInt("radar_volume", -1).takeIf { it in 1..3 }
            if (raw != null) {
                UniversalCanRepository.execute(MbCanCommand.SetAudioProperty(MbCanKnownAudioPropertyId.VOLUME_RADAR, raw))
                audioActions += "Громкость парктроника: $raw"
            }
        }
        if (args.has("radio_band") && !args.isNull("radio_band")) {
            val bandRaw = AssistantToolSafety.resolveRadioBandValue(args.optString("radio_band"))
            if (bandRaw != null) {
                sendSetMbCanProperty(context, MbCanKnownVehiclePropertyId.SET_RADIO_FREQUANCE_MODE, bandRaw)
                audioActions += if (bandRaw == 1) "Радио: FM" else "Радио: AM"
            }
        }
        if (audioActions.isNotEmpty() && !args.has("volume") && !args.has("delta")) {
            return AssistantToolExecutionResult.Executed("set_audio", reply.ifBlank { audioActions.joinToString(", ") })
        }

        val (channel, channelLabel) = when (args.optString("channel", "media").lowercase()) {
            "navi", "navigation" -> PlatformVolumeChannel.Navi to "навигации"
            "phone", "call" -> PlatformVolumeChannel.Phone to "телефона"
            "voice", "assistant" -> PlatformVolumeChannel.Voice to "голоса"
            else -> PlatformVolumeChannel.Media to "медиа"
        }
        val current = when (channel) {
            PlatformVolumeChannel.Media -> PlatformAudioRepository.mediaVolume.value
            PlatformVolumeChannel.Navi -> PlatformAudioRepository.naviVolume.value
            PlatformVolumeChannel.Phone -> PlatformAudioRepository.phoneVolume.value
            PlatformVolumeChannel.Voice -> PlatformAudioRepository.voiceVolume.value
        }
        val target = when {
            args.has("volume") && !args.isNull("volume") -> args.optInt("volume", current)
            args.has("delta") && !args.isNull("delta") -> current + args.optInt("delta", 0)
            audioActions.isNotEmpty() -> return AssistantToolExecutionResult.Executed(
                "set_audio",
                reply.ifBlank { audioActions.joinToString(", ") },
            )
            else -> return AssistantToolExecutionResult.Failed("set_audio", "Не указана громкость")
        }.coerceIn(channel.minVal, channel.maxVal)

        PlatformAudioRepository.setChannelVolume(context, channel, target)
        audioActions += "Громкость $channelLabel: $target"
        return AssistantToolExecutionResult.Executed(
            "set_audio",
            reply.ifBlank { audioActions.joinToString(", ") },
        )
    }

    private suspend fun executeDisplay(context: Context, args: JSONObject, reply: String): AssistantToolExecutionResult {
        val actions = mutableListOf<String>()
        val can = CanCommandPacer(context)
        if (args.optBoolean("screen_off", false)) {
            LauncherScreenOffActivity.show(context)
            return AssistantToolExecutionResult.Executed("set_display", reply.ifBlank { "Выключаю экран" })
        }
        if (args.has("theme") && !args.isNull("theme")) {
            when (args.optString("theme").lowercase()) {
                "dark" -> {
                    LauncherThemeState.setDarkTheme(context, true)
                    actions += "Тёмная тема"
                }
                "light" -> {
                    LauncherThemeState.setDarkTheme(context, false)
                    actions += "Светлая тема"
                }
                "auto" -> {
                    HeadUnitDayNightRepository.setSystemAuto(context)
                    actions += "Автоматическая тема"
                }
                "toggle" -> {
                    val nextDark = !LauncherThemeState.darkTheme
                    LauncherThemeState.setDarkTheme(context, nextDark)
                    actions += if (nextDark) "Тёмная тема" else "Светлая тема"
                }
            }
        }
        if (args.has("auto_brightness") && !args.isNull("auto_brightness")) {
            val enabled = args.optString("auto_brightness").lowercase() == "on" || args.optBoolean("auto_brightness", false)
            HeadUnitBrightnessRepository.writeAutoBrightness(context, enabled)
            actions += if (enabled) "Автояркость экрана вкл" else "Автояркость экрана выкл"
        }
        val cur = HeadUnitBrightnessRepository.brightnessUiLevel.value ?: 5
        val targetBrightness: Int? = when {
            args.has("brightness") && !args.isNull("brightness") -> args.optInt("brightness", cur)
            args.has("delta") && !args.isNull("delta") -> cur + args.optInt("delta", 0)
            else -> null
        }
        if (targetBrightness != null) {
            val clamped = targetBrightness.coerceIn(1, 10)
            HeadUnitBrightnessRepository.writeBrightnessUiLevel(context, clamped)
            actions += "Яркость: $clamped"
        }
        if (can.applyBinaryArg(args, "hud_power", MbCanKnownVehiclePropertyId.HUD_SWITCH) > 0) {
            actions += "HUD ${formatActionState(args.optString("hud_power"))}"
        }
        if (can.applyBinaryArg(args, "hud_auto_brightness", MbCanKnownVehiclePropertyId.HUD_AUTO_BRIGHTNESS) > 0) {
            actions += "Автояркость HUD ${formatActionState(args.optString("hud_auto_brightness"))}"
        }
        if (args.has("hud_height") && !args.isNull("hud_height")) {
            val level = args.optInt("hud_height", -1)
                .takeIf { it in CarSettingsHudDomain.HUD_LEVEL_MIN..CarSettingsHudDomain.HUD_LEVEL_MAX }
            if (level != null) {
                can.set(MbCanKnownVehiclePropertyId.HUD_HEIGHT, level)
                actions += "Высота HUD: $level"
            }
        }
        if (args.has("hud_brightness") && !args.isNull("hud_brightness")) {
            val level = args.optInt("hud_brightness", -1)
                .takeIf { it in CarSettingsHudDomain.HUD_LEVEL_MIN..CarSettingsHudDomain.HUD_LEVEL_MAX }
            if (level != null) {
                can.set(MbCanKnownVehiclePropertyId.HUD_BRIGHTNESS, level)
                actions += "Яркость HUD: $level"
            }
        }
        if (args.has("hud_mode") && !args.isNull("hud_mode")) {
            val modeRaw = when (args.optString("hud_mode").lowercase()) {
                "standard", "normal" -> CarSettingsHudDomain.HUD_MODE_STANDARD
                "snow", "winter" -> CarSettingsHudDomain.HUD_MODE_SNOW
                else -> null
            }
            if (modeRaw != null) {
                can.set(MbCanKnownVehiclePropertyId.HUD_DISPLAY_MODE, modeRaw)
                val label = if (modeRaw == CarSettingsHudDomain.HUD_MODE_SNOW) "снег" else "стандарт"
                actions += "Режим HUD: $label"
            }
        }
        if (args.has("icm_brightness") && !args.isNull("icm_brightness")) {
            val level = args.optInt("icm_brightness", -1).takeIf { it in 1..10 }
            if (level != null) {
                can.set(MbCanKnownVehiclePropertyId.ICM_BRIGHTNESS_MANUAL, level)
                actions += "Яркость приборки: $level"
            }
        }
        if (args.has("icm_brightness_mode") && !args.isNull("icm_brightness_mode")) {
            val raw = when (args.optString("icm_brightness_mode").lowercase()) {
                "auto" -> 0
                "manual" -> 1
                else -> null
            }
            if (raw != null) {
                can.set(MbCanKnownVehiclePropertyId.ICM_BRIGHTNESS_MODE, raw)
                val label = if (raw == 0) "авто" else "ручная"
                actions += "Яркость приборки: $label"
            }
        }
        return if (actions.isNotEmpty()) {
            AssistantToolExecutionResult.Executed(
                "set_display",
                reply.ifBlank { actions.joinToString(", ") },
            )
        } else {
            AssistantToolExecutionResult.Failed("set_display", "Не удалось разобрать параметры экрана")
        }
    }

    fun matchInstalledApp(context: Context, query: String): Pair<String, String>? {
        val trimmed = query.trim()
        if (trimmed.isBlank()) return null
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = pm.queryIntentActivities(intent, 0).mapNotNull { info ->
            val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
            val label = info.loadLabel(pm).toString()
            pkg to label
        }
        return AssistantAppMatcher.findBestMatch(trimmed, apps)
    }

    internal const val DOCK_RADIO_PACKAGE = "com.wt.multimedia.local"

    private val RADIO_APP_QUERY_ALIASES = setOf(
        "радио",
        "radio",
        "штатное радио",
        "штатный медиаплеер",
        "radio app",
        "fm радио",
        "фм радио",
    )

    internal fun isRadioAppQuery(query: String): Boolean {
        val trimmed = query.trim()
        if (trimmed.equals(DOCK_RADIO_PACKAGE, ignoreCase = true)) return true
        return AssistantAppMatcher.normalize(trimmed) in RADIO_APP_QUERY_ALIASES
    }

    private fun executeOpenApp(context: Context, args: JSONObject, reply: String): AssistantToolExecutionResult {
        val query = args.optString("query").trim()
        if (query.isBlank()) {
            return AssistantToolExecutionResult.Failed("open_app", "Не указано название приложения")
        }
        if (isRadioAppQuery(query)) {
            launchLauncherApp(context, DOCK_RADIO_PACKAGE)
            return AssistantToolExecutionResult.Executed("open_app", reply.ifBlank { "Открываю радио" })
        }
        val match = matchInstalledApp(context, query)
            ?: return AssistantToolExecutionResult.Failed("open_app", "Приложение «$query» не найдено")
        if (match.first.equals(DOCK_RADIO_PACKAGE, ignoreCase = true)) {
            launchLauncherApp(context, match.first)
        } else {
            launchLauncherAppEmbedded(context, match.first)
        }
        return AssistantToolExecutionResult.Executed("open_app", reply.ifBlank { "Открываю ${match.second}" })
    }

    private fun executeNavigateTo(context: Context, args: JSONObject, reply: String): AssistantToolExecutionResult {
        val query = args.optString("query").trim().lowercase()
        if (query.isBlank()) {
            return AssistantToolExecutionResult.Failed("navigate_to", "Не указан адрес")
        }
        val presets = LauncherDestinationPresetStore.loadPresets(context)
        val match = presets.firstOrNull { it.title.lowercase() == query }
            ?: presets.firstOrNull { it.title.lowercase().contains(query) }
            ?: return AssistantToolExecutionResult.Failed("navigate_to", "Адрес «$query» не найден в сохранённых")
        launchDestinationShortcut(context, match.url, match.openInProgramWindow)
        return AssistantToolExecutionResult.Executed("navigate_to", reply.ifBlank { "Строю маршрут: ${match.title}" })
    }

    internal fun resolveContactCallDecision(
        rawQuery: String,
        quickDialPresets: List<LauncherPhonePreset>,
        phoneBookContacts: List<PhoneBookContact>,
        maxChoices: Int = 8,
    ): ContactCallDecision {
        val query = rawQuery.trim().lowercase(Locale.ROOT)
        if (query.isEmpty()) return ContactCallDecision.NotFound(rawQuery.trim())

        // 1. Quick-dial presets always take priority (unambiguous single-number entries).
        val presetMatch = quickDialPresets.firstOrNull { it.name.trim().lowercase(Locale.ROOT) == query }
            ?: quickDialPresets.firstOrNull { it.name.trim().lowercase(Locale.ROOT).contains(query) }
        if (presetMatch != null) {
            return ContactCallDecision.Dial(name = presetMatch.name, number = presetMatch.number)
        }

        // 2. Fallback to the synced Bluetooth phone book.
        val exactContacts = phoneBookContacts.filter { contact ->
            contact.displayName.trim().lowercase(Locale.ROOT) == query ||
                contact.name.trim().lowercase(Locale.ROOT) == query
        }
        val candidates = if (exactContacts.isNotEmpty()) {
            exactContacts
        } else {
            phoneBookContacts.filter { contact ->
                contact.displayName.trim().lowercase(Locale.ROOT).contains(query) ||
                    contact.name.trim().lowercase(Locale.ROOT).contains(query) ||
                    contact.nameLetter.trim().lowercase(Locale.ROOT).contains(query)
            }
        }
        if (candidates.isEmpty()) {
            return ContactCallDecision.NotFound(rawQuery.trim())
        }

        val uniqueChoices = LinkedHashMap<String, AssistantPhoneChoice>()
        val singleContact = candidates.size == 1
        for (contact in candidates) {
            for (number in contact.numbers) {
                val dial = number.dialNumber.ifBlank { number.rawNumber }.trim()
                if (dial.isEmpty()) continue
                val key = "${contact.id}|$dial"
                if (uniqueChoices.containsKey(key)) continue
                uniqueChoices[key] = AssistantPhoneChoice(
                    id = key,
                    label = if (singleContact) contact.displayName else "${contact.displayName} · ${number.rawNumber}",
                    phoneNumber = number.rawNumber,
                    dialNumber = dial,
                )
                if (uniqueChoices.size >= maxChoices) break
            }
            if (uniqueChoices.size >= maxChoices) break
        }

        val choices = uniqueChoices.values.toList()
        return when {
            choices.isEmpty() -> ContactCallDecision.NotFound(rawQuery.trim())
            choices.size == 1 -> ContactCallDecision.Dial(
                name = candidates.first().displayName,
                number = choices.first().dialNumber,
            )
            else -> {
                val message = if (singleContact) {
                    "Выберите телефон: ${candidates.first().displayName}"
                } else {
                    "Выберите телефон"
                }
                ContactCallDecision.Choose(message = message, choices = choices)
            }
        }
    }

    private suspend fun executeCallContact(context: Context, args: JSONObject, reply: String): AssistantToolExecutionResult {
        val rawQuery = args.optString("query").trim()
        if (rawQuery.isBlank()) {
            return AssistantToolExecutionResult.Failed("call_contact", "Не указан контакт")
        }
        val presets = LauncherPhonePresetStore.loadPresets(context)
        val phoneBook = PhoneBookSyncManager.loadFreshContactsForAssistant(context)
        return when (val decision = resolveContactCallDecision(rawQuery, presets, phoneBook)) {
            is ContactCallDecision.Dial -> {
                dialPhoneNumberOrRequestPermission(context, decision.number)
                AssistantToolExecutionResult.Executed("call_contact", reply.ifBlank { "Звоню: ${decision.name}" })
            }
            is ContactCallDecision.Choose -> {
                AssistantToolExecutionResult.PhoneChoices(
                    tool = "call_contact",
                    message = decision.message,
                    choices = decision.choices,
                )
            }
            is ContactCallDecision.NotFound -> {
                AssistantToolExecutionResult.Failed("call_contact", "Контакт «${decision.query}» не найден")
            }
        }
    }

    private fun formatActionState(state: String): String = when (state.lowercase()) {
        "on" -> "вкл"
        "off" -> "выкл"
        else -> "переключено"
    }

    private fun formatTempCelsius(celsius: Float): String =
        if (celsius % 1f == 0f) "${celsius.toInt()}°" else "$celsius°"

    private fun formatOpeningReply(label: String, state: String, percent: Int?): String = when {
        percent != null -> "$label: $percent%"
        state == "open" -> "$label: открываю"
        state == "close" -> "$label: закрываю"
        state == "vent" -> "$label: проветривание"
        state == "tilt" -> "$label: приоткрываю"
        else -> "$label: команда отправлена"
    }

    private fun formatBinary(state: MbCanBinaryState): String? = when (state) {
        MbCanBinaryState.On -> "вкл"
        MbCanBinaryState.Off -> "выкл"
        else -> null
    }

    private suspend fun executeGetStatus(context: Context, args: JSONObject): AssistantToolExecutionResult {
        val rawMetric = args.optString("metric")
            .ifBlank { args.optString("target") }
            .ifBlank { args.optString("sensor") }
            .ifBlank { "summary" }
        val normalizedRaw = rawMetric.trim().lowercase().replace('-', '_').replace(' ', '_')
        if (normalizedRaw in AssistantToolSafety.WEATHER_STATUS_METRICS) {
            val message = AssistantLocationWeatherProvider.answerWeather(
                context = context,
                tomorrow = normalizedRaw == "weather_tomorrow",
            )
            return AssistantToolExecutionResult.Executed("get_status", message)
        }
        if (normalizedRaw in AssistantToolSafety.CITY_STATUS_METRICS) {
            val message = AssistantLocationWeatherProvider.answerCity(context)
            return AssistantToolExecutionResult.Executed("get_status", message)
        }
        val knownMetric = AssistantToolSafety.resolveKnownStatusMetric(rawMetric)
        if (knownMetric == null) {
            DclLogRecorder.log("Assistant", "Unknown get_status metric='$rawMetric', delegating to cloud")
            return AssistantToolExecutionResult.CloudDelegation(query = "", fallbackReply = "")
        }
        val snapshot = captureVehicleStatusSnapshot(context)
        val message = AssistantVehicleStatusFormatter.format(knownMetric, snapshot)
        return AssistantToolExecutionResult.Executed("get_status", message)
    }

    private fun captureVehicleStatusSnapshot(context: Context): VehicleStatusSnapshot {
        runCatching { CanDataRepository.updateTripDuration() }
        val alertLabels = LauncherVehicleAlertsRepository.state.value.alerts.map { alert ->
            runCatching { context.getString(alert.id.assistantLabelRes()) }.getOrDefault(alert.id.name)
        }
        val tires = mergeTireStateWithCanData(
            LauncherTireRepository.state.value,
            CanDataRepository.wheelsPressure.value,
            CanDataRepository.wheelsTemperature.value,
        )
        val fuelPct = CanDataRepository.fuelLevelPercentageFiltered.value
            ?: CanDataRepository.fuelLevelPercentage.value
        val fuelLiters = CanDataRepository.fuelLevelCalibratedLitersActual.value
            ?: CanDataRepository.fuelLevelCalibratedLiters.value
        val tbmRepo = runCatching { TbmRepositoryProvider.get(context) }.getOrNull()
        val localReport: TripReportData = CanDataRepository.tripReportData.value
        val tbmDistanceKm = tbmRepo?.activeTripDistanceKm?.value?.takeIf { it.isFinite() && it > 0f }
        val tbmDurationSec = tbmRepo?.activeTripDurationSeconds?.value?.takeIf { it > 0L }
        val hasTbmTrip = tbmDistanceKm != null || tbmDurationSec != null
        val tripDistanceKm: Float?
        val tripDurationSec: Long?
        val tripAvgSpeedKmh: Float?
        val tripAvgConsumption: Float?
        val tripFuelLiters: Float?
        if (hasTbmTrip) {
            tripDistanceKm = tbmDistanceKm
            tripDurationSec = tbmDurationSec
            tripAvgConsumption = tbmRepo.activeTripAvgFuelL100km.value?.takeIf { it.isFinite() && it > 0f }
                ?: CanDataRepository.averageFuelConsumption.value?.takeIf { it.isFinite() && it > 0f }
            tripAvgSpeedKmh = TripStatsTracker.averageSpeedKmh(tbmDistanceKm, tbmDurationSec)
            tripFuelLiters = if (tbmDistanceKm != null && tripAvgConsumption != null) {
                (tripAvgConsumption / 100f) * tbmDistanceKm
            } else {
                null
            }
        } else {
            tripDistanceKm = localReport.distanceKm.takeIf { it.isFinite() && (it > 0f || localReport.startTimeMs > 0L) }
            tripDurationSec = localReport.movingDurationSeconds.takeIf { it > 0L }
                ?: localReport.engineRunningDurationSeconds.takeIf { it > 0L }
                ?: localReport.totalDurationSeconds.takeIf { it > 0L }
            tripAvgSpeedKmh = localReport.movingAverageSpeedKmh?.takeIf { it.isFinite() && it > 0f }
                ?: localReport.averageSpeedKmh?.takeIf { it.isFinite() && it > 0f }
                ?: TripStatsTracker.averageSpeedKmh(tripDistanceKm, tripDurationSec)
            tripAvgConsumption = localReport.fuelConsumptionL100Km?.takeIf { it.isFinite() && it > 0f }
                ?: CanDataRepository.averageFuelConsumption.value?.takeIf { it.isFinite() && it > 0f }
            tripFuelLiters = localReport.fuelConsumedLiters?.takeIf { it.isFinite() && it > 0f }
                ?: if (tripDistanceKm != null && tripDistanceKm > 0f && tripAvgConsumption != null) {
                    (tripAvgConsumption / 100f) * tripDistanceKm
                } else {
                    null
                }
        }
        return VehicleStatusSnapshot(
            alerts = alertLabels,
            outsideTempC = CanDataRepository.outsideTemperature.value,
            insideTempC = CanDataRepository.insideTemperature.value,
            engineTempC = CanDataRepository.engineTemperature.value,
            gearboxOilTempC = CanDataRepository.gearBoxOilTemperature.value,
            tireFlBar = tires.fl.pressureBar?.takeIf { !tires.fl.calibrating },
            tireFrBar = tires.fr.pressureBar?.takeIf { !tires.fr.calibrating },
            tireRlBar = tires.rl.pressureBar?.takeIf { !tires.rl.calibrating },
            tireRrBar = tires.rr.pressureBar?.takeIf { !tires.rr.calibrating },
            tireFlTempC = tires.fl.temperatureC,
            tireFrTempC = tires.fr.temperatureC,
            tireRlTempC = tires.rl.temperatureC,
            tireRrTempC = tires.rr.temperatureC,
            fuelPercent = fuelPct?.toInt(),
            fuelLiters = fuelLiters,
            rangeKm = CanDataRepository.distanceToFuelEmpty.value?.toInt(),
            currentConsumption = CanDataRepository.currentFuelConsumption.value,
            tripAvgConsumption = tripAvgConsumption,
            overallAvgConsumption = CanDataRepository.averageFuelConsumption.value,
            voltageV = CanDataRepository.voltage.value,
            odometerKm = CanDataRepository.odometer.value?.toInt(),
            totalMotorHours = tbmRepo?.motorHours?.value,
            maintenanceKm = CanDataRepository.distanceToNextMaintenance.value?.toInt(),
            outsidePm25 = CanDataRepository.outsideAirQuality.value?.toInt(),
            insidePm25 = CanDataRepository.insideAirQuality.value?.toInt(),
            tripDistanceKm = tripDistanceKm,
            tripDurationSec = tripDurationSec,
            tripAvgSpeedKmh = tripAvgSpeedKmh,
            tripFuelLiters = tripFuelLiters,
        )
    }
}

internal data class VehicleStatusSnapshot(
    val alerts: List<String> = emptyList(),
    val outsideTempC: Float? = null,
    val insideTempC: Float? = null,
    val engineTempC: Float? = null,
    val gearboxOilTempC: Int? = null,
    val tireFlBar: Float? = null,
    val tireFrBar: Float? = null,
    val tireRlBar: Float? = null,
    val tireRrBar: Float? = null,
    val tireFlTempC: Int? = null,
    val tireFrTempC: Int? = null,
    val tireRlTempC: Int? = null,
    val tireRrTempC: Int? = null,
    val fuelPercent: Int? = null,
    val fuelLiters: Float? = null,
    val rangeKm: Int? = null,
    val currentConsumption: Float? = null,
    val tripAvgConsumption: Float? = null,
    val overallAvgConsumption: Float? = null,
    val voltageV: Float? = null,
    val odometerKm: Int? = null,
    val totalMotorHours: Float? = null,
    val maintenanceKm: Int? = null,
    val outsidePm25: Int? = null,
    val insidePm25: Int? = null,
    val tripDistanceKm: Float? = null,
    val tripDurationSec: Long? = null,
    val tripAvgSpeedKmh: Float? = null,
    val tripFuelLiters: Float? = null,
)

internal object AssistantVehicleStatusFormatter {
    private const val NO_DATA = "Нет данных"

    fun format(metric: String, s: VehicleStatusSnapshot): String = when (metric) {
        "alerts" -> formatAlerts(s)
        "outside_temp" -> s.outsideTempC?.let { "За бортом ${fmtTemp(it)}C" } ?: "Температура за бортом: $NO_DATA"
        "inside_temp" -> s.insideTempC?.let { "В салоне ${fmtTemp(it)}C" } ?: "Температура в салоне: $NO_DATA"
        "engine_temp" -> s.engineTempC?.let { "Температура двигателя: ${fmtTemp(it)}C" } ?: "Температура двигателя: $NO_DATA"
        "gearbox_temp" -> s.gearboxOilTempC?.let { "Температура масла КПП: $it°C" } ?: "Температура КПП: $NO_DATA"
        "temperatures" -> formatTemperatures(s)
        "tire_pressure" -> formatTirePressure(s)
        "tire_temp" -> formatTireTemp(s)
        "tires" -> formatTiresCompact(s)
        "fuel" -> formatFuel(s)
        "range" -> s.rangeKm?.let { "Запас хода: $it км" } ?: "Запас хода: $NO_DATA"
        "consumption" -> formatConsumption(s)
        "current_consumption" -> formatCurrentConsumption(s)
        "trip_consumption" -> formatTripConsumption(s)
        "overall_consumption" -> formatOverallConsumption(s)
        "battery" -> s.voltageV?.let { "Напряжение АКБ: ${fmt1(it)} В" } ?: "Напряжение АКБ: $NO_DATA"
        "odometer" -> formatOdometer(s)
        "total_stats" -> formatTotalStats(s)
        "maintenance" -> s.maintenanceKm?.let { "До ТО: $it км" } ?: "До ТО: $NO_DATA"
        "air_quality" -> formatAirQuality(s)
        "trip_time" -> formatTripTime(s)
        "trip" -> formatTrip(s)
        else -> formatSummary(s)
    }

    private fun formatSummary(s: VehicleStatusSnapshot): String {
        val lines = mutableListOf<String>()
        lines += if (s.alerts.isEmpty()) {
            "Ошибок нет"
        } else {
            "Ошибки (${s.alerts.size}): ${s.alerts.joinToString(", ")}"
        }
        lines += formatTemperatures(s)
        lines += formatTiresCompact(s)
        val fuelParts = mutableListOf<String>()
        formatFuelCore(s)?.let { fuelParts += it }
        s.currentConsumption?.let { fuelParts += "текущий расход ${fmt1(it)} л/100" }
        s.voltageV?.let { fuelParts += "АКБ ${fmt1(it)} В" }
        lines += if (fuelParts.isNotEmpty()) "Топливо: ${fuelParts.joinToString(" · ")}" else "Топливо: $NO_DATA"

        formatTotalStatsLine(s)?.let { lines += it }

        if (s.insidePm25 != null || s.outsidePm25 != null) {
            lines += "Воздух PM2.5: салон ${s.insidePm25 ?: "—"} / улица ${s.outsidePm25 ?: "—"}"
        }
        formatTripCompact(s)?.let { lines += it }
        return lines.joinToString("\n")
    }

    private fun formatAlerts(s: VehicleStatusSnapshot): String =
        if (s.alerts.isEmpty()) {
            "Ошибок и предупреждений нет"
        } else {
            "Активные предупреждения (${s.alerts.size}): ${s.alerts.joinToString(", ")}"
        }

    private fun formatTemperatures(s: VehicleStatusSnapshot): String {
        val parts = mutableListOf<String>()
        s.outsideTempC?.let { parts += "улица ${fmtTemp(it)}" }
        s.insideTempC?.let { parts += "салон ${fmtTemp(it)}" }
        s.engineTempC?.let { parts += "двиг. ${fmtTemp(it)}" }
        s.gearboxOilTempC?.let { parts += "КПП $it°" }
        return if (parts.isNotEmpty()) "Темп.: ${parts.joinToString(", ")}" else "Температуры: $NO_DATA"
    }

    private fun formatTirePressure(s: VehicleStatusSnapshot): String {
        if (listOf(s.tireFlBar, s.tireFrBar, s.tireRlBar, s.tireRrBar).all { it == null }) {
            return "Давление в шинах: $NO_DATA"
        }
        fun p(v: Float?): String = v?.let { fmt1(it) } ?: "—"
        return "Шины (бар): ПЛ ${p(s.tireFlBar)}, ПП ${p(s.tireFrBar)}, ЗЛ ${p(s.tireRlBar)}, ЗП ${p(s.tireRrBar)}"
    }

    private fun formatTireTemp(s: VehicleStatusSnapshot): String {
        if (listOf(s.tireFlTempC, s.tireFrTempC, s.tireRlTempC, s.tireRrTempC).all { it == null }) {
            return "Температура шин: $NO_DATA"
        }
        fun t(v: Int?): String = v?.let { "$it°" } ?: "—"
        return "Темп. шин: ПЛ ${t(s.tireFlTempC)}, ПП ${t(s.tireFrTempC)}, ЗЛ ${t(s.tireRlTempC)}, ЗП ${t(s.tireRrTempC)}"
    }

    private fun formatTiresCompact(s: VehicleStatusSnapshot): String {
        val hasP = listOf(s.tireFlBar, s.tireFrBar, s.tireRlBar, s.tireRrBar).any { it != null }
        val hasT = listOf(s.tireFlTempC, s.tireFrTempC, s.tireRlTempC, s.tireRrTempC).any { it != null }
        if (!hasP && !hasT) return "Шины: $NO_DATA"
        fun w(p: Float?, t: Int?): String = when {
            p != null && t != null -> "${fmt1(p)}/$t°"
            p != null -> fmt1(p)
            t != null -> "$t°"
            else -> "—"
        }
        return "Шины: ПЛ ${w(s.tireFlBar, s.tireFlTempC)}, ПП ${w(s.tireFrBar, s.tireFrTempC)}, ЗЛ ${w(s.tireRlBar, s.tireRlTempC)}, ЗП ${w(s.tireRrBar, s.tireRrTempC)}"
    }

    private fun formatFuelCore(s: VehicleStatusSnapshot): String? {
        val parts = mutableListOf<String>()
        when {
            s.fuelPercent != null && s.fuelLiters != null -> parts += "${s.fuelPercent}% (${fmt1(s.fuelLiters)} л)"
            s.fuelPercent != null -> parts += "${s.fuelPercent}%"
            s.fuelLiters != null -> parts += "${fmt1(s.fuelLiters)} л"
        }
        s.rangeKm?.let { parts += "ход $it км" }
        return parts.takeIf { it.isNotEmpty() }?.joinToString(" · ")
    }

    private fun formatFuel(s: VehicleStatusSnapshot): String =
        formatFuelCore(s)?.let { "Топливо: $it" } ?: "Топливо: $NO_DATA"

    private fun formatConsumption(s: VehicleStatusSnapshot): String {
        val parts = mutableListOf<String>()
        s.currentConsumption?.let { parts += "текущий ${fmt1(it)}" }
        s.tripAvgConsumption?.let { parts += "за поездку ${fmt1(it)}" }
        return if (parts.isNotEmpty()) {
            "Расход (л/100 км): ${parts.joinToString(", ")}"
        } else {
            "Расход топлива: $NO_DATA"
        }
    }

    private fun formatCurrentConsumption(s: VehicleStatusSnapshot): String =
        s.currentConsumption?.let { "Текущий расход: ${fmt1(it)} л/100 км" }
            ?: "Текущий расход: $NO_DATA"

    private fun formatTripConsumption(s: VehicleStatusSnapshot): String {
        val parts = mutableListOf<String>()
        s.tripAvgConsumption?.let { parts += "${fmt1(it)} л/100 км" }
        s.tripFuelLiters?.takeIf { it > 0f }?.let { parts += "потрачено ${fmt1(it)} л" }
        return if (parts.isNotEmpty()) {
            "Расход за поездку: ${parts.joinToString(" · ")}"
        } else {
            "Расход за поездку: $NO_DATA"
        }
    }

    private fun formatOverallConsumption(s: VehicleStatusSnapshot): String =
        s.overallAvgConsumption?.let { "Общий средний расход: ${fmt1(it)} л/100 км" }
            ?: "Общий средний расход: $NO_DATA"

    private fun formatOdometer(s: VehicleStatusSnapshot): String {
        val parts = mutableListOf<String>()
        s.odometerKm?.let { parts += "общий пробег $it км" }
        s.maintenanceKm?.let { parts += "до ТО $it км" }
        return if (parts.isNotEmpty()) parts.joinToString(" · ") else "Общий пробег: $NO_DATA"
    }

    private fun formatTotalStatsLine(s: VehicleStatusSnapshot): String? {
        val parts = mutableListOf<String>()
        s.odometerKm?.let { parts += "пробег $it км" }
        s.overallAvgConsumption?.let { parts += "ср. расход ${fmt1(it)} л/100" }
        s.totalMotorHours?.takeIf { it > 0f }?.let { parts += "моточасы ${fmt1(it)} ч" }
        s.maintenanceKm?.let { parts += "до ТО $it км" }
        return parts.takeIf { it.isNotEmpty() }?.let { "Всего: ${it.joinToString(" · ")}" }
    }

    private fun formatTotalStats(s: VehicleStatusSnapshot): String =
        formatTotalStatsLine(s) ?: "Общие данные: $NO_DATA"

    private fun formatAirQuality(s: VehicleStatusSnapshot): String =
        if (s.insidePm25 == null && s.outsidePm25 == null) {
            "Качество воздуха: $NO_DATA"
        } else {
            "Воздух PM2.5: салон ${s.insidePm25 ?: "—"}, улица ${s.outsidePm25 ?: "—"}"
        }

    private fun formatDuration(sec: Long): String {
        val h = sec / 3600L
        val m = (sec % 3600L) / 60L
        return when {
            h > 0L -> "$h ч $m мин"
            m > 0L -> "$m мин"
            else -> "$sec сек"
        }
    }

    private fun formatTripTime(s: VehicleStatusSnapshot): String =
        s.tripDurationSec?.takeIf { it > 0L }?.let { "Время поездки: ${formatDuration(it)}" }
            ?: "Время поездки: $NO_DATA"

    private fun formatTripCompact(s: VehicleStatusSnapshot): String? {
        val parts = mutableListOf<String>()
        s.tripDistanceKm?.let { parts += "${fmt1(it)} км" }
        s.tripDurationSec?.takeIf { it > 0L }?.let { parts += formatDuration(it) }
        s.tripAvgSpeedKmh?.takeIf { it > 0f }?.let { parts += "ср. ${it.roundToInt()} км/ч" }
        s.tripAvgConsumption?.takeIf { it > 0f }?.let { parts += "${fmt1(it)} л/100" }
        s.tripFuelLiters?.takeIf { it > 0f }?.let { parts += "${fmt1(it)} л" }
        return parts.takeIf { it.isNotEmpty() }?.let { "Текущая поездка: ${it.joinToString(" · ")}" }
    }

    private fun formatTrip(s: VehicleStatusSnapshot): String =
        formatTripCompact(s) ?: "Текущая поездка: $NO_DATA"

    private fun fmtTemp(value: Float): String =
        if (value % 1f == 0f) "${value.toInt()}°" else "${fmt1(value)}°"

    private fun fmt1(value: Float): String = String.format(Locale.US, "%.1f", value)
}

private fun LauncherAlertId.assistantLabelRes(): Int = when (this) {
    LauncherAlertId.SeatBeltDriver -> vad.dashing.tbox.R.string.launcher_alert_seatbelt_driver
    LauncherAlertId.SeatBeltPassenger -> vad.dashing.tbox.R.string.launcher_alert_seatbelt_passenger
    LauncherAlertId.SeatBeltRearLeft -> vad.dashing.tbox.R.string.launcher_alert_seatbelt_rl
    LauncherAlertId.SeatBeltRearMid -> vad.dashing.tbox.R.string.launcher_alert_seatbelt_rm
    LauncherAlertId.SeatBeltRearRight -> vad.dashing.tbox.R.string.launcher_alert_seatbelt_rr
    LauncherAlertId.DoorDriver -> vad.dashing.tbox.R.string.launcher_alert_door_fl
    LauncherAlertId.DoorPassenger -> vad.dashing.tbox.R.string.launcher_alert_door_fr
    LauncherAlertId.DoorRearLeft -> vad.dashing.tbox.R.string.launcher_alert_door_rl
    LauncherAlertId.DoorRearRight -> vad.dashing.tbox.R.string.launcher_alert_door_rr
    LauncherAlertId.HoodOpen -> vad.dashing.tbox.R.string.launcher_alert_hood
    LauncherAlertId.TrunkOpen -> vad.dashing.tbox.R.string.launcher_alert_trunk
    LauncherAlertId.TirePressure -> vad.dashing.tbox.R.string.launcher_alert_tire
    LauncherAlertId.TireTemperature -> vad.dashing.tbox.R.string.launcher_alert_tire_temperature
    LauncherAlertId.LowFuel -> vad.dashing.tbox.R.string.launcher_alert_fuel
    LauncherAlertId.Speeding -> vad.dashing.tbox.R.string.launcher_alert_speeding
    LauncherAlertId.HighTemperature -> vad.dashing.tbox.R.string.launcher_alert_high_temp
    LauncherAlertId.PressBrake -> vad.dashing.tbox.R.string.launcher_alert_press_brake
    LauncherAlertId.SysFault -> vad.dashing.tbox.R.string.launcher_alert_sys_fault
    LauncherAlertId.BattFault -> vad.dashing.tbox.R.string.launcher_alert_batt_fault
    LauncherAlertId.ChargeFault -> vad.dashing.tbox.R.string.launcher_alert_charge_fault
    LauncherAlertId.HvFaultStop -> vad.dashing.tbox.R.string.launcher_alert_hv_fault
    LauncherAlertId.PowerModeFail -> vad.dashing.tbox.R.string.launcher_alert_power_mode
    LauncherAlertId.LowBatterySoc -> vad.dashing.tbox.R.string.launcher_alert_low_soc
    LauncherAlertId.KeyBatteryLow -> vad.dashing.tbox.R.string.launcher_alert_key_battery
}
