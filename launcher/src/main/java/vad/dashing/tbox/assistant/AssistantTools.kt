package vad.dashing.tbox.assistant

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import kotlin.math.abs
import kotlin.math.roundToInt
import org.json.JSONObject
import vad.dashing.tbox.CanDataRepository
import vad.dashing.tbox.HeadUnitCanMode
import vad.dashing.tbox.SharedMediaControlService
import vad.dashing.tbox.mbcan.BodyComfortDomain
import vad.dashing.tbox.mbcan.MbCanBinaryState
import vad.dashing.tbox.mbcan.MbCanKnownVehiclePropertyId
import vad.dashing.tbox.mbcan.UniversalCanRepository
import vad.dashing.tbox.phone.dialPhoneNumberOrRequestPermission
import vad.dashing.tbox.ui.launcher.HeadUnitBrightnessRepository
import vad.dashing.tbox.ui.launcher.LauncherAppConfigStore
import vad.dashing.tbox.ui.launcher.LauncherDestinationPresetStore
import vad.dashing.tbox.ui.launcher.LauncherGasPedalSportAutomation
import vad.dashing.tbox.ui.launcher.LauncherPhonePresetStore
import vad.dashing.tbox.ui.launcher.LauncherRecirculationAutomation
import vad.dashing.tbox.ui.launcher.LauncherScreenOffActivity
import vad.dashing.tbox.ui.launcher.LauncherThemeState
import vad.dashing.tbox.ui.launcher.PlatformAudioRepository
import vad.dashing.tbox.ui.launcher.PlatformVolumeChannel
import vad.dashing.tbox.ui.launcher.isTrunkOpenAllowed
import vad.dashing.tbox.ui.launcher.launchDestinationShortcut
import vad.dashing.tbox.ui.launcher.launchLauncherAppEmbedded
import vad.dashing.tbox.ui.sendSetMbCanProperty
import vad.dashing.tbox.ui.sendToggleMbCanProperty

internal data class AssistantToolCall(
    val tool: String,
    val args: JSONObject,
    val reply: String,
)

internal sealed interface AssistantToolExecutionResult {
    data class Executed(val tool: String, val message: String) : AssistantToolExecutionResult
    data class CloudDelegation(val query: String, val fallbackReply: String) : AssistantToolExecutionResult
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
        setOf("радио", "radio") to
            listOf("com.mengbo.radio", "com.adayo.app.radio"),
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

    fun execute(context: Context, call: AssistantToolCall): AssistantToolExecutionResult {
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
            "open_camera" -> {
                launchLauncherAppEmbedded(appContext, "com.mengbo.avm")
                AssistantToolExecutionResult.Executed(call.tool, reply.ifBlank { "Открываю камеры 360" })
            }
            "open_app" -> executeOpenApp(appContext, call.args, reply)
            "navigate_to" -> executeNavigateTo(appContext, call.args, reply)
            "call_contact" -> executeCallContact(appContext, call.args, reply)
            "delegate_to_cloud" -> {
                val query = call.args.optString("query").trim()
                AssistantToolExecutionResult.CloudDelegation(
                    query = query,
                    fallbackReply = reply.ifBlank { "Передаю запрос в облако" },
                )
            }
            "reply_only" -> AssistantToolExecutionResult.Executed(call.tool, reply.ifBlank { "Готово" })
            else -> AssistantToolExecutionResult.Failed(call.tool, "Неизвестная команда")
        }
    }

    private fun executeClimate(context: Context, args: JSONObject, reply: String): AssistantToolExecutionResult {
        val actions = mutableListOf<String>()
        if (applyBinaryArg(context, args, "power", MbCanKnownVehiclePropertyId.HVAC_POWER) > 0) {
            actions += "Климат ${formatActionState(args.optString("power"))}"
        }
        if (applyBinaryArg(context, args, "ac", MbCanKnownVehiclePropertyId.HVAC_POWER) > 0) {
            actions += "Кондиционер ${formatActionState(args.optString("ac"))}"
        }
        if (applyBinaryArg(context, args, "auto", MbCanKnownVehiclePropertyId.HVAC_AUTO_STATE) > 0) {
            actions += "Авто-климат ${formatActionState(args.optString("auto"))}"
        }
        if (applyBinaryArg(context, args, "sync", MbCanKnownVehiclePropertyId.HVAC_SYNC_SWITCH) > 0) {
            actions += "Синхронизация ${formatActionState(args.optString("sync"))}"
        }
        if (applyBinaryArg(context, args, "front_defrost", MbCanKnownVehiclePropertyId.HVAC_DEFROSTER_SWITCH) > 0) {
            actions += "Обдув лобового ${formatActionState(args.optString("front_defrost"))}"
        }
        if (applyBinaryArg(context, args, "rear_defrost", MbCanKnownVehiclePropertyId.HVAC_DEFROSTER_SWITCH) > 0) {
            actions += "Обогрев заднего стекла ${formatActionState(args.optString("rear_defrost"))}"
        }
        if (applyBinaryArg(context, args, "windscreen_heat", MbCanKnownVehiclePropertyId.FRONT_WINDSCREEN_HEAT_SWITCH) > 0) {
            actions += "Обогрев лобового ${formatActionState(args.optString("windscreen_heat"))}"
        }
        if (applyBinaryArg(context, args, "pm25", MbCanKnownVehiclePropertyId.HVAC_PM25_MONITORING) > 0) {
            actions += "Очистка воздуха ${formatActionState(args.optString("pm25"))}"
        }

        if (args.has("recirc") && !args.isNull("recirc")) {
            val state = args.optString("recirc").lowercase()
            LauncherRecirculationAutomation.onManualToggleRequested()
            when (state) {
                "on" -> {
                    sendSetMbCanProperty(
                        context,
                        MbCanKnownVehiclePropertyId.HVAC_AIR_RECIRCULATION,
                        MbCanKnownVehiclePropertyId.HVAC_AIR_RECIRCULATION_VALUE_ON,
                    )
                    actions += "Рециркуляция вкл"
                }
                "off" -> {
                    sendSetMbCanProperty(
                        context,
                        MbCanKnownVehiclePropertyId.HVAC_AIR_RECIRCULATION,
                        MbCanKnownVehiclePropertyId.HVAC_AIR_RECIRCULATION_VALUE_OFF,
                    )
                    actions += "Рециркуляция выкл"
                }
                "toggle" -> {
                    sendToggleMbCanProperty(context, MbCanKnownVehiclePropertyId.HVAC_AIR_RECIRCULATION)
                    actions += "Рециркуляция переключена"
                }
            }
        }

        if (args.has("driver_temp") && !args.isNull("driver_temp")) {
            val celsius = args.optDouble("driver_temp", Double.NaN).toFloat()
            if (!celsius.isNaN()) {
                val clamped = AssistantToolSafety.clampTempCelsius(celsius)
                sendSetMbCanProperty(
                    context,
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
                sendSetMbCanProperty(
                    context,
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
                sendSetMbCanProperty(
                    context,
                    MbCanKnownVehiclePropertyId.HVAC_TEMPERATURE,
                    AssistantToolSafety.tempCelsiusToRaw(nextCelsius),
                )
                actions += "Температура ${formatTempCelsius(nextCelsius)}"
            }
        }
        if (args.has("fan_speed") && !args.isNull("fan_speed")) {
            val speed = args.optInt("fan_speed", -1)
            if (speed in 1..8) {
                sendSetMbCanProperty(context, MbCanKnownVehiclePropertyId.HVAC_FAN_SPEED, speed)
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
                sendSetMbCanProperty(context, MbCanKnownVehiclePropertyId.HVAC_FAN_DIRECTION, dir)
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

    private fun executeHeating(context: Context, args: JSONObject, reply: String): AssistantToolExecutionResult {
        val actions = mutableListOf<String>()
        if (applyBinaryArg(context, args, "steering_wheel", MbCanKnownVehiclePropertyId.STEERING_WHEEL_HEAT_SWITCH) > 0) {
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
                sendSetMbCanProperty(context, propId, rawValue)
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

    private fun executeDriveMode(context: Context, args: JSONObject, reply: String): AssistantToolExecutionResult {
        val mode = args.optString("mode").lowercase()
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
        sendSetMbCanProperty(context, MbCanKnownVehiclePropertyId.VEHICLE_DRIVEMODE, std)
        if (!LauncherAppConfigStore.isManualGearbox(context)) {
            sendSetMbCanProperty(context, MbCanKnownVehiclePropertyId.VEHICLE_DRIVEMODE_6DCT_WET, wet)
        }
        return AssistantToolExecutionResult.Executed("set_drive_mode", reply.ifBlank { "Режим: $label" })
    }

    private fun executeAdas(context: Context, args: JSONObject, reply: String): AssistantToolExecutionResult {
        val target = args.optString("target").lowercase()
        val state = args.optString("state", "toggle").lowercase()
        val (propId, label) = when (target) {
            "parking_radar" -> MbCanKnownVehiclePropertyId.PARKING_RADAR_SWITCH to "Парктроник"
            "avh" -> MbCanKnownVehiclePropertyId.AVH_SWITCH to "Auto Hold"
            "hdc" -> MbCanKnownVehiclePropertyId.HDC_SWITCH to "Помощь при спуске"
            "esc_off" -> MbCanKnownVehiclePropertyId.ESC_OFF_SWITCH to "ESC Off"
            "fcw" -> MbCanKnownVehiclePropertyId.FCW_SWITCH to "FCW"
            "bsd" -> MbCanKnownVehiclePropertyId.BSD_SWITCH to "Контроль слепых зон"
            "dow" -> MbCanKnownVehiclePropertyId.DOW_SWITCH to "DOW"
            "ldw" -> MbCanKnownVehiclePropertyId.LDW_SWITCH to "LDW"
            "lka", "las" -> MbCanKnownVehiclePropertyId.LAS_MODE_SELECTION to "Удержание в полосе"
            "hma" -> MbCanKnownVehiclePropertyId.HMA_SWITCH to "Автодальний"
            else -> return AssistantToolExecutionResult.Failed("set_adas", "Неизвестная система: $target")
        }
        if (target == "parking_radar") {
            when (state) {
                "on" -> sendSetMbCanProperty(context, propId, MbCanKnownVehiclePropertyId.PARKING_RADAR_SWITCH_VALUE_ON)
                "off" -> sendSetMbCanProperty(context, propId, MbCanKnownVehiclePropertyId.PARKING_RADAR_SWITCH_VALUE_OFF)
                else -> sendToggleMbCanProperty(context, propId)
            }
        } else {
            applyBinaryValue(context, propId, state)
        }
        return AssistantToolExecutionResult.Executed(
            "set_adas",
            reply.ifBlank { "$label ${formatActionState(state)}" },
        )
    }

    private fun executeBody(context: Context, args: JSONObject, reply: String): AssistantToolExecutionResult {
        val target = args.optString("target").lowercase()
        val state = args.optString("state", "toggle").lowercase()
        val speed = CanDataRepository.carSpeedAccurate.value ?: CanDataRepository.carSpeed.value
        if (!AssistantToolSafety.isBodyTargetAllowedAtSpeed(target, speed)) {
            return AssistantToolExecutionResult.Blocked("set_body", "Недоступно на ходу")
        }
        return when (target) {
            "mirrors" -> {
                val propId = MbCanKnownVehiclePropertyId.MIRROR_FOLD_SWITCH
                val msg = when (state) {
                    "fold", "on" -> {
                        sendSetMbCanProperty(context, propId, 2)
                        "Складываю зеркала"
                    }
                    "unfold", "off" -> {
                        sendSetMbCanProperty(context, propId, 1)
                        "Раскладываю зеркала"
                    }
                    else -> {
                        sendToggleMbCanProperty(context, propId)
                        "Зеркала переключены"
                    }
                }
                AssistantToolExecutionResult.Executed("set_body", reply.ifBlank { msg })
            }
            "trunk" -> {
                if (!isTrunkOpenAllowed(context)) {
                    return AssistantToolExecutionResult.Blocked("set_body", "Переведите КПП в P для багажника")
                }
                val msg = if (state == "pause") {
                    sendSetMbCanProperty(
                        context,
                        MbCanKnownVehiclePropertyId.VEHICLE_PLG_CONTROL,
                        MbCanKnownVehiclePropertyId.VEHICLE_PLG_CONTROL_PAUSE,
                    )
                    "Багажник остановлен"
                } else {
                    sendSetMbCanProperty(
                        context,
                        MbCanKnownVehiclePropertyId.VEHICLE_PLG_CONTROL,
                        MbCanKnownVehiclePropertyId.VEHICLE_PLG_CONTROL_OPEN_CLOSE,
                    )
                    when (state) {
                        "open" -> "Открываю багажник"
                        "close" -> "Закрываю багажник"
                        else -> "Переключаю багажник"
                    }
                }
                AssistantToolExecutionResult.Executed("set_body", reply.ifBlank { msg })
            }
            "rear_fog" -> {
                applyBinaryValue(context, MbCanKnownVehiclePropertyId.REAR_FOG_LIGHT, state)
                AssistantToolExecutionResult.Executed(
                    "set_body",
                    reply.ifBlank { "Задняя ПТФ ${formatActionState(state)}" },
                )
            }
            "wireless_charging" -> {
                applyBinaryValue(context, MbCanKnownVehiclePropertyId.CHG_WIRELESS_SWITCH, state)
                AssistantToolExecutionResult.Executed(
                    "set_body",
                    reply.ifBlank { "Беспроводная зарядка ${formatActionState(state)}" },
                )
            }
            "door_autolock" -> {
                applyBinaryValue(context, MbCanKnownVehiclePropertyId.DOOR_AUTO_LOCK, state)
                AssistantToolExecutionResult.Executed(
                    "set_body",
                    reply.ifBlank { "Автоблокировка ${formatActionState(state)}" },
                )
            }
            "car_wash_mode" -> {
                applyBinaryValue(context, MbCanKnownVehiclePropertyId.VEHICLE_VEHWASH_MODESET, state)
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
                val (props, label) = when (target) {
                    "window_fl" -> listOf(MbCanKnownVehiclePropertyId.WINDOW_FL_POS) to "Окно водителя"
                    "window_fr" -> listOf(MbCanKnownVehiclePropertyId.WINDOW_FR_POS) to "Окно пассажира"
                    "window_rl" -> listOf(MbCanKnownVehiclePropertyId.WINDOW_RL_POS) to "Заднее левое окно"
                    "window_rr" -> listOf(MbCanKnownVehiclePropertyId.WINDOW_RR_POS) to "Заднее правое окно"
                    "windows_front" -> listOf(
                        MbCanKnownVehiclePropertyId.WINDOW_FL_POS,
                        MbCanKnownVehiclePropertyId.WINDOW_FR_POS,
                    ) to "Передние окна"
                    "windows_rear" -> listOf(
                        MbCanKnownVehiclePropertyId.WINDOW_RL_POS,
                        MbCanKnownVehiclePropertyId.WINDOW_RR_POS,
                    ) to "Задние окна"
                    else -> listOf(MbCanKnownVehiclePropertyId.WINDOW_POS) to "Все окна"
                }
                for (propId in props) {
                    sendSetMbCanProperty(context, propId, writeValue)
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

    private fun executeAudio(context: Context, args: JSONObject, reply: String): AssistantToolExecutionResult {
        val action = args.optString("action").lowercase()
        if (action.isNotBlank()) {
            val actionReply = when (action) {
                "play" -> {
                    SharedMediaControlService.playPause(context, emptySet())
                    "Воспроизведение"
                }
                "pause" -> {
                    SharedMediaControlService.playPause(context, emptySet())
                    "Пауза"
                }
                "next" -> {
                    SharedMediaControlService.skipToNext(emptySet())
                    "Следующий трек"
                }
                "prev", "previous" -> {
                    SharedMediaControlService.skipToPrevious(emptySet())
                    "Предыдущий трек"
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
            else -> return AssistantToolExecutionResult.Failed("set_audio", "Не указана громкость")
        }.coerceIn(channel.minVal, channel.maxVal)

        PlatformAudioRepository.setChannelVolume(context, channel, target)
        return AssistantToolExecutionResult.Executed(
            "set_audio",
            reply.ifBlank { "Громкость $channelLabel: $target" },
        )
    }

    private fun executeDisplay(context: Context, args: JSONObject, reply: String): AssistantToolExecutionResult {
        val actions = mutableListOf<String>()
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
                "toggle" -> {
                    val nextDark = !LauncherThemeState.darkTheme
                    LauncherThemeState.setDarkTheme(context, nextDark)
                    actions += if (nextDark) "Тёмная тема" else "Светлая тема"
                }
            }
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

    private fun executeOpenApp(context: Context, args: JSONObject, reply: String): AssistantToolExecutionResult {
        val query = args.optString("query").trim()
        if (query.isBlank()) {
            return AssistantToolExecutionResult.Failed("open_app", "Не указано название приложения")
        }
        val match = matchInstalledApp(context, query)
            ?: return AssistantToolExecutionResult.Failed("open_app", "Приложение «$query» не найдено")
        launchLauncherAppEmbedded(context, match.first)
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

    private fun executeCallContact(context: Context, args: JSONObject, reply: String): AssistantToolExecutionResult {
        val query = args.optString("query").trim().lowercase()
        if (query.isBlank()) {
            return AssistantToolExecutionResult.Failed("call_contact", "Не указан контакт")
        }
        val contacts = LauncherPhonePresetStore.loadPresets(context)
        val match = contacts.firstOrNull { it.name.lowercase() == query }
            ?: contacts.firstOrNull { it.name.lowercase().contains(query) }
            ?: return AssistantToolExecutionResult.Failed("call_contact", "Контакт «$query» не найден")
        dialPhoneNumberOrRequestPermission(context, match.number)
        return AssistantToolExecutionResult.Executed("call_contact", reply.ifBlank { "Звоню: ${match.name}" })
    }

    private fun applyBinaryArg(context: Context, args: JSONObject, key: String, propId: Int): Int {
        if (!args.has(key) || args.isNull(key)) return 0
        applyBinaryValue(context, propId, args.optString(key).lowercase())
        return 1
    }

    private fun applyBinaryValue(context: Context, propId: Int, state: String) {
        when (state) {
            "on" -> sendSetMbCanProperty(context, propId, 2)
            "off" -> sendSetMbCanProperty(context, propId, 1)
            else -> sendToggleMbCanProperty(context, propId)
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
}
