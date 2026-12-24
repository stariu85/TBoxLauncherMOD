package vad.dashing.tbox.assistant

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import kotlin.math.abs
import kotlin.math.roundToInt
import org.json.JSONObject
import vad.dashing.tbox.CanDataRepository
import vad.dashing.tbox.SharedMediaControlService
import vad.dashing.tbox.mbcan.MbCanBinaryState
import vad.dashing.tbox.mbcan.MbCanKnownVehiclePropertyId
import vad.dashing.tbox.mbcan.MbCanSeatModeState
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
}

internal object AssistantTools {
    fun buildVehicleStateSnapshot(): String {
        val parts = mutableListOf<String>()
        CanDataRepository.outsideTemperature.value?.let {
            parts.add("улица=${it}°C")
        }
        CanDataRepository.insideTemperature.value?.let {
            parts.add("салон=${it}°C")
        }
        val speed = CanDataRepository.carSpeedAccurate.value
            ?: CanDataRepository.carSpeed.value
        speed?.let { parts.add("скорость=${it.roundToInt()}км/ч") }
        CanDataRepository.gearBoxMode.value.takeIf { it.isNotBlank() }?.let {
            parts.add("кпп=$it")
        }
        CanDataRepository.climateSetTemperature1.value?.let { temp ->
            parts.add("климат_вод=${temp}°C")
        }
        CanDataRepository.climateSetTemperature2.value?.let { temp ->
            parts.add("климат_пас=${temp}°C")
        }
        formatBinary(UniversalCanRepository.hvacAcPowerState.value)?.let { parts.add("ac=$it") }
        formatBinary(UniversalCanRepository.hvacAutoState.value)?.let { parts.add("auto=$it") }
        formatBinary(UniversalCanRepository.steeringWheelHeatState.value)?.let { parts.add("руль_обогрев=$it") }
        formatSeat(UniversalCanRepository.frontLeftSeatModeState.value)?.let { parts.add("сид_вод=$it") }
        formatSeat(UniversalCanRepository.frontRightSeatModeState.value)?.let { parts.add("сид_пас=$it") }
        parts.add("тема=${if (LauncherThemeState.darkTheme) "тёмная" else "светлая"}")
        parts.add("громк_медиа=${PlatformAudioRepository.mediaVolume.value}")
        HeadUnitBrightnessRepository.brightnessUiLevel.value?.let { parts.add("яркость=$it") }
        return parts.joinToString(", ")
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
        var applied = 0
        applied += applyBinaryArg(context, args, "power", MbCanKnownVehiclePropertyId.HVAC_POWER)
        applied += applyBinaryArg(context, args, "ac", MbCanKnownVehiclePropertyId.HVAC_POWER)
        applied += applyBinaryArg(context, args, "auto", MbCanKnownVehiclePropertyId.HVAC_AUTO_STATE)
        applied += applyBinaryArg(context, args, "sync", MbCanKnownVehiclePropertyId.HVAC_SYNC_SWITCH)
        applied += applyBinaryArg(context, args, "front_defrost", MbCanKnownVehiclePropertyId.HVAC_DEFROSTER_SWITCH)
        applied += applyBinaryArg(context, args, "rear_defrost", MbCanKnownVehiclePropertyId.HVAC_DEFROSTER_SWITCH)
        applied += applyBinaryArg(context, args, "windscreen_heat", MbCanKnownVehiclePropertyId.FRONT_WINDSCREEN_HEAT_SWITCH)
        applied += applyBinaryArg(context, args, "pm25", MbCanKnownVehiclePropertyId.HVAC_PM25_MONITORING)

        if (args.has("recirc")) {
            val state = args.optString("recirc").lowercase()
            LauncherRecirculationAutomation.onManualToggleRequested()
            when (state) {
                "on" -> {
                    sendSetMbCanProperty(
                        context,
                        MbCanKnownVehiclePropertyId.HVAC_AIR_RECIRCULATION,
                        MbCanKnownVehiclePropertyId.HVAC_AIR_RECIRCULATION_VALUE_ON,
                    )
                    applied++
                }
                "off" -> {
                    sendSetMbCanProperty(
                        context,
                        MbCanKnownVehiclePropertyId.HVAC_AIR_RECIRCULATION,
                        MbCanKnownVehiclePropertyId.HVAC_AIR_RECIRCULATION_VALUE_OFF,
                    )
                    applied++
                }
                "toggle" -> {
                    sendToggleMbCanProperty(context, MbCanKnownVehiclePropertyId.HVAC_AIR_RECIRCULATION)
                    applied++
                }
            }
        }

        if (args.has("driver_temp") && !args.isNull("driver_temp")) {
            val celsius = args.optDouble("driver_temp", Double.NaN).toFloat()
            if (!celsius.isNaN()) {
                sendSetMbCanProperty(
                    context,
                    MbCanKnownVehiclePropertyId.HVAC_TEMPERATURE,
                    AssistantToolSafety.tempCelsiusToRaw(celsius),
                )
                applied++
            }
        }
        if (args.has("pass_temp") && !args.isNull("pass_temp")) {
            val celsius = args.optDouble("pass_temp", Double.NaN).toFloat()
            if (!celsius.isNaN()) {
                sendSetMbCanProperty(
                    context,
                    MbCanKnownVehiclePropertyId.HVAC_FR_TEMPERATURE,
                    AssistantToolSafety.tempCelsiusToRaw(celsius),
                )
                applied++
            }
        }
        if (args.has("temp_delta") && !args.isNull("temp_delta")) {
            val delta = args.optDouble("temp_delta", 0.0).toFloat()
            if (delta != 0f) {
                val curCelsius = CanDataRepository.climateSetTemperature1.value ?: 22.0f
                val nextCelsius = curCelsius + delta.coerceIn(-5f, 5f)
                sendSetMbCanProperty(
                    context,
                    MbCanKnownVehiclePropertyId.HVAC_TEMPERATURE,
                    AssistantToolSafety.tempCelsiusToRaw(nextCelsius),
                )
                applied++
            }
        }
        if (args.has("fan_speed") && !args.isNull("fan_speed")) {
            val speed = args.optInt("fan_speed", -1)
            if (speed in 1..8) {
                sendSetMbCanProperty(context, MbCanKnownVehiclePropertyId.HVAC_FAN_SPEED, speed)
                applied++
            }
        }
        if (args.has("fan_dir")) {
            val dir = when (args.optString("fan_dir").lowercase()) {
                "face" -> MbCanKnownVehiclePropertyId.HVAC_FAN_DIRECTION_FACE
                "foot", "feet" -> MbCanKnownVehiclePropertyId.HVAC_FAN_DIRECTION_FOOT
                "face_foot" -> MbCanKnownVehiclePropertyId.HVAC_FAN_DIRECTION_FACE_FOOT
                "defrost" -> MbCanKnownVehiclePropertyId.HVAC_FAN_DIRECTION_DEFROST
                "defrost_foot" -> MbCanKnownVehiclePropertyId.HVAC_FAN_DIRECTION_DEFROST_FOOT
                else -> null
            }
            if (dir != null) {
                sendSetMbCanProperty(context, MbCanKnownVehiclePropertyId.HVAC_FAN_DIRECTION, dir)
                applied++
            }
        }

        return if (applied > 0) {
            AssistantToolExecutionResult.Executed("set_climate", reply.ifBlank { "Климат обновлён" })
        } else {
            AssistantToolExecutionResult.Failed("set_climate", "Не удалось разобрать параметры климата")
        }
    }

    private fun executeHeating(context: Context, args: JSONObject, reply: String): AssistantToolExecutionResult {
        var applied = 0
        applied += applyBinaryArg(context, args, "steering_wheel", MbCanKnownVehiclePropertyId.STEERING_WHEEL_HEAT_SWITCH)

        val seatTarget = args.optString("seat").lowercase()
        val hasHeat = args.has("heat") && !args.isNull("heat")
        val hasVent = args.has("vent") && !args.isNull("vent")
        val rawValue: Int? = when {
            hasHeat -> AssistantToolSafety.seatHeatToRaw(args.optInt("heat", 0))
            hasVent -> AssistantToolSafety.seatVentToRaw(args.optInt("vent", 0))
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
            for (propId in props) {
                val isRear = propId == MbCanKnownVehiclePropertyId.REAR_LEFT_SEAT_HEAT_SWITCH ||
                    propId == MbCanKnownVehiclePropertyId.REAR_RIGHT_SEAT_HEAT_SWITCH
                // Rear seats support heat only (1..4); skip vent values.
                if (isRear && rawValue > 4) continue
                sendSetMbCanProperty(context, propId, rawValue)
                applied++
            }
        }

        return if (applied > 0) {
            AssistantToolExecutionResult.Executed("set_heating", reply.ifBlank { "Обогрев обновлён" })
        } else {
            AssistantToolExecutionResult.Failed("set_heating", "Не удалось разобрать параметры обогрева")
        }
    }

    private fun executeDriveMode(context: Context, args: JSONObject, reply: String): AssistantToolExecutionResult {
        val mode = args.optString("mode").lowercase()
        val (std, wet) = when (mode) {
            "normal", "nor", "comfort" -> 0 to 2
            "sport", "spt" -> 1 to 0
            "eco" -> 2 to 1
            "snow" -> 3 to 3
            "mud" -> 4 to 4
            "sand" -> 5 to 5
            "smart" -> 6 to 6
            else -> return AssistantToolExecutionResult.Failed("set_drive_mode", "Неизвестный режим: $mode")
        }
        LauncherGasPedalSportAutomation.onManualDriveModeSelection()
        sendSetMbCanProperty(context, MbCanKnownVehiclePropertyId.VEHICLE_DRIVEMODE, std)
        if (!LauncherAppConfigStore.isManualGearbox(context)) {
            sendSetMbCanProperty(context, MbCanKnownVehiclePropertyId.VEHICLE_DRIVEMODE_6DCT_WET, wet)
        }
        return AssistantToolExecutionResult.Executed("set_drive_mode", reply.ifBlank { "Режим: $mode" })
    }

    private fun executeAdas(context: Context, args: JSONObject, reply: String): AssistantToolExecutionResult {
        val target = args.optString("target").lowercase()
        val state = args.optString("state", "toggle").lowercase()
        val propId = when (target) {
            "parking_radar" -> MbCanKnownVehiclePropertyId.PARKING_RADAR_SWITCH
            "avh" -> MbCanKnownVehiclePropertyId.AVH_SWITCH
            "hdc" -> MbCanKnownVehiclePropertyId.HDC_SWITCH
            "esc_off" -> MbCanKnownVehiclePropertyId.ESC_OFF_SWITCH
            "fcw" -> MbCanKnownVehiclePropertyId.FCW_SWITCH
            "bsd" -> MbCanKnownVehiclePropertyId.BSD_SWITCH
            "dow" -> MbCanKnownVehiclePropertyId.DOW_SWITCH
            "ldw" -> MbCanKnownVehiclePropertyId.LDW_SWITCH
            "lka", "las" -> MbCanKnownVehiclePropertyId.LAS_MODE_SELECTION
            "hma" -> MbCanKnownVehiclePropertyId.HMA_SWITCH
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
        return AssistantToolExecutionResult.Executed("set_adas", reply.ifBlank { "Ассистент обновлён" })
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
                when (state) {
                    "fold", "on" -> sendSetMbCanProperty(context, propId, 2)
                    "unfold", "off" -> sendSetMbCanProperty(context, propId, 1)
                    else -> sendToggleMbCanProperty(context, propId)
                }
                AssistantToolExecutionResult.Executed("set_body", reply.ifBlank { "Зеркала переключены" })
            }
            "trunk" -> {
                if (!isTrunkOpenAllowed(context)) {
                    return AssistantToolExecutionResult.Blocked("set_body", "Переведите КПП в P для багажника")
                }
                if (state == "pause") {
                    sendSetMbCanProperty(
                        context,
                        MbCanKnownVehiclePropertyId.VEHICLE_PLG_CONTROL,
                        MbCanKnownVehiclePropertyId.VEHICLE_PLG_CONTROL_PAUSE,
                    )
                } else {
                    sendSetMbCanProperty(
                        context,
                        MbCanKnownVehiclePropertyId.VEHICLE_PLG_CONTROL,
                        MbCanKnownVehiclePropertyId.VEHICLE_PLG_CONTROL_OPEN_CLOSE,
                    )
                }
                AssistantToolExecutionResult.Executed("set_body", reply.ifBlank { "Команда багажнику отправлена" })
            }
            "rear_fog" -> {
                applyBinaryValue(context, MbCanKnownVehiclePropertyId.REAR_FOG_LIGHT, state)
                AssistantToolExecutionResult.Executed("set_body", reply.ifBlank { "Задняя ПТФ переключена" })
            }
            "wireless_charging" -> {
                applyBinaryValue(context, MbCanKnownVehiclePropertyId.CHG_WIRELESS_SWITCH, state)
                AssistantToolExecutionResult.Executed("set_body", reply.ifBlank { "Беспроводная зарядка переключена" })
            }
            "door_autolock" -> {
                applyBinaryValue(context, MbCanKnownVehiclePropertyId.DOOR_AUTO_LOCK, state)
                AssistantToolExecutionResult.Executed("set_body", reply.ifBlank { "Автоблокировка переключена" })
            }
            "car_wash_mode" -> {
                applyBinaryValue(context, MbCanKnownVehiclePropertyId.VEHICLE_VEHWASH_MODESET, state)
                AssistantToolExecutionResult.Executed("set_body", reply.ifBlank { "Режим мойки переключён" })
            }
            else -> AssistantToolExecutionResult.Failed("set_body", "Неизвестный узел: $target")
        }
    }

    private fun executeAudio(context: Context, args: JSONObject, reply: String): AssistantToolExecutionResult {
        val action = args.optString("action").lowercase()
        if (action.isNotBlank()) {
            when (action) {
                "play", "pause" -> SharedMediaControlService.playPause(context, emptySet())
                "next" -> SharedMediaControlService.skipToNext(emptySet())
                "prev", "previous" -> SharedMediaControlService.skipToPrevious(emptySet())
                "mute" -> {
                    val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                    am?.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_MUTE, 0)
                }
                "unmute" -> {
                    val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                    am?.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, 0)
                }
            }
            return AssistantToolExecutionResult.Executed("set_audio", reply.ifBlank { "Мультимедиа обновлено" })
        }

        val channel = when (args.optString("channel", "media").lowercase()) {
            "navi", "navigation" -> PlatformVolumeChannel.Navi
            "phone", "call" -> PlatformVolumeChannel.Phone
            "voice", "assistant" -> PlatformVolumeChannel.Voice
            else -> PlatformVolumeChannel.Media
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
        return AssistantToolExecutionResult.Executed("set_audio", reply.ifBlank { "Громкость: $target" })
    }

    private fun executeDisplay(context: Context, args: JSONObject, reply: String): AssistantToolExecutionResult {
        var applied = 0
        if (args.optBoolean("screen_off", false)) {
            LauncherScreenOffActivity.show(context)
            return AssistantToolExecutionResult.Executed("set_display", reply.ifBlank { "Выключаю экран" })
        }
        if (args.has("theme")) {
            when (args.optString("theme").lowercase()) {
                "dark" -> {
                    LauncherThemeState.setDarkTheme(context, true)
                    applied++
                }
                "light" -> {
                    LauncherThemeState.setDarkTheme(context, false)
                    applied++
                }
                "toggle" -> {
                    LauncherThemeState.setDarkTheme(context, !LauncherThemeState.darkTheme)
                    applied++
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
            HeadUnitBrightnessRepository.writeBrightnessUiLevel(
                context,
                targetBrightness.coerceIn(1, 10),
            )
            applied++
        }
        return if (applied > 0) {
            AssistantToolExecutionResult.Executed("set_display", reply.ifBlank { "Экран обновлён" })
        } else {
            AssistantToolExecutionResult.Failed("set_display", "Не удалось разобрать параметры экрана")
        }
    }

    private fun executeOpenApp(context: Context, args: JSONObject, reply: String): AssistantToolExecutionResult {
        val query = args.optString("query").trim().lowercase()
        if (query.isBlank()) {
            return AssistantToolExecutionResult.Failed("open_app", "Не указано название приложения")
        }
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = pm.queryIntentActivities(intent, 0).mapNotNull { info ->
            val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
            val label = info.loadLabel(pm).toString()
            pkg to label
        }
        val match = apps.firstOrNull { it.second.lowercase() == query }
            ?: apps.firstOrNull { it.second.lowercase().contains(query) }
            ?: apps.firstOrNull { it.first.lowercase().contains(query) }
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

    private fun formatBinary(state: MbCanBinaryState): String? = when (state) {
        MbCanBinaryState.On -> "вкл"
        MbCanBinaryState.Off -> "выкл"
        else -> null
    }

    private fun formatSeat(state: MbCanSeatModeState): String? = when (state) {
        MbCanSeatModeState.Off -> "выкл"
        is MbCanSeatModeState.Heat -> "подогрев_${state.level}"
        is MbCanSeatModeState.Vent -> "вент_${state.level}"
        else -> null
    }
}
