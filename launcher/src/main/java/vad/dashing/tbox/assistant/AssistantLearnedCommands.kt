package vad.dashing.tbox.assistant

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import vad.dashing.tbox.mbcan.MbCanKnownVehiclePropertyId
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

internal sealed interface LearnedAction {
    data class CanSetProperty(val propertyId: Int, val value: Int) : LearnedAction
    data class CanToggleProperty(val propertyId: Int) : LearnedAction
    data class CanAudioSetProperty(val propertyId: Int, val value: Int) : LearnedAction
    data class CanAudioToggleProperty(val propertyId: Int) : LearnedAction
    data class CanFcwEnabled(val enabled: Boolean) : LearnedAction
    data class CanSlaEnabled(val enabled: Boolean) : LearnedAction
    data class HeadrestMode(val mode: Int) : LearnedAction
    data class HuBrightness(val level: Int) : LearnedAction
    data class HuAutoBrightness(val enabled: Boolean) : LearnedAction
    data class OpenSettings(val categoryId: String, val subcategoryId: String? = null) : LearnedAction
    data object OpenTopShade : LearnedAction
    data class LaunchApp(
        val packageName: String,
        val label: String,
        val activityName: String? = null,
    ) : LearnedAction
    data class LaunchSplit(
        val leftPackage: String,
        val rightPackage: String,
        val leftRatio: Float,
        val label: String,
    ) : LearnedAction
    data class CameraAction(val action: String) : LearnedAction
    data object TrunkOpenClose : LearnedAction
    data class WifiEnabled(val enabled: Boolean) : LearnedAction
    data class BluetoothEnabled(val enabled: Boolean) : LearnedAction
    data class SwitchProfile(val profileIndex: Int, val displayName: String) : LearnedAction
    data class SeatMemory(val slot: Int) : LearnedAction
    data class DarkTheme(val enabled: Boolean) : LearnedAction
    data class MediaVolume(val level: Int) : LearnedAction
    data class SeatAdjustPulse(
        val propertyId: Int,
        val direction: Int,
        val durationMs: Long,
    ) : LearnedAction
    data class OpenOverlay(val overlayId: String) : LearnedAction
    data class NavAction(val action: String) : LearnedAction
    data class QuickControl(val actionKey: String, val label: String) : LearnedAction
    data class MediaControl(
        val action: String,
        val targetPackage: String? = null,
        val targetLabel: String? = null,
    ) : LearnedAction

    fun dedupKey(): String? = when (this) {
        is CanSetProperty -> "can_set:$propertyId"
        is CanToggleProperty -> null
        is CanAudioSetProperty -> "audio_set:$propertyId"
        is CanAudioToggleProperty -> null
        is CanFcwEnabled -> "fcw"
        is CanSlaEnabled -> "sla"
        is HeadrestMode -> "headrest"
        is HuBrightness -> "hu_brightness"
        is HuAutoBrightness -> "hu_auto_brightness"
        is OpenSettings -> "open_settings"
        OpenTopShade -> "open_top_shade"
        is LaunchApp -> "launch_app:$packageName"
        is LaunchSplit -> "launch_split:$leftPackage:$rightPackage"
        is CameraAction -> when (action) {
            CAMERA_AVM_HOLD, CAMERA_AVM_RELEASE -> "camera_avm_hold"
            CAMERA_REC_ON, CAMERA_REC_OFF -> "camera_rec"
            else -> null
        }
        TrunkOpenClose -> "trunk_open_close"
        is WifiEnabled -> "wifi_enabled"
        is BluetoothEnabled -> "bluetooth_enabled"
        is SwitchProfile -> "switch_profile"
        is SeatMemory -> "seat_memory"
        is DarkTheme -> "dark_theme"
        is MediaVolume -> "media_volume"
        is SeatAdjustPulse -> null
        is OpenOverlay -> "open_overlay:$overlayId"
        is NavAction -> null
        is QuickControl -> "quick_control:$actionKey"
        is MediaControl -> null
    }

    companion object {
        const val CAMERA_AVM_HOLD = "avm_hold"
        const val CAMERA_AVM_RELEASE = "avm_release"
        const val CAMERA_REC_ON = "rec_on"
        const val CAMERA_REC_OFF = "rec_off"
        const val CAMERA_REC_SOS = "rec_sos"
        const val CAMERA_CLOSE_ALL = "close_all"
        const val CAMERA_DESKTOP_TOGGLE = "desktop_toggle"
        const val CAMERA_WIDGET_ALL_360 = "widget_all_360"
        const val CAMERA_WIDGET_LEFT_RIGHT = "widget_left_right"
        const val CAMERA_WIDGET_UP_DOWN = "widget_up_down"

        const val OVERLAY_APP_DRAWER = "app_drawer"
        const val OVERLAY_ADAS_QUICK = "adas_quick"
        const val OVERLAY_DIALER = "dialer"
        const val OVERLAY_DRIVER_SEAT = "driver_seat"
        const val OVERLAY_PASSENGER_SEAT = "passenger_seat"
        const val OVERLAY_VEHICLE_STATUS = "vehicle_status"
        const val OVERLAY_VEHICLE_SETTINGS = "vehicle_settings"
        const val OVERLAY_SCREEN_OFF = "screen_off"
        const val OVERLAY_ANDROID_WIFI_SETTINGS = "android_wifi_settings"

        const val NAV_HOME = "home"
        const val NAV_BACK = "back"
        const val NAV_UNDO_APP = "undo_app"
        const val NAV_CLOSE_APPS = "close_apps"

        const val MEDIA_PLAY_PAUSE = "play_pause"
        const val MEDIA_NEXT = "next"
        const val MEDIA_PREV = "prev"
        const val MEDIA_LIKE = "like"
        const val MEDIA_SWITCH_RADIO = "switch_radio"

        const val SEAT_ADJUST_PULSE_INTERVAL_MS = 120L
        const val MAX_SEAT_ADJUST_DURATION_MS = 20_000L
    }
}

internal data class LearnedCommand(
    val id: String,
    val phrase: String,
    val normalizedPhrase: String,
    val actions: List<LearnedAction>,
    val createdAtMs: Long,
) {
    companion object {
        fun fromJson(obj: JSONObject): LearnedCommand? {
            val id = obj.optString("id").trim()
            if (id.isEmpty()) return null
            val phrase = obj.optString("phrase").trim()
            if (phrase.isEmpty()) return null
            val normalized = obj.optString("normalizedPhrase").trim().ifEmpty {
                AssistantLearnedCommandMatcher.normalizePhrase(phrase)
            }
            val arr = obj.optJSONArray("actions") ?: return null
            val parsedActions = buildList {
                for (i in 0 until arr.length()) {
                    val item = arr.optJSONObject(i) ?: continue
                    val parsed = decodeAction(item) ?: continue
                    add(parsed)
                }
            }
            if (parsedActions.isEmpty()) return null
            return LearnedCommand(
                id = id,
                phrase = phrase,
                normalizedPhrase = normalized,
                actions = parsedActions,
                createdAtMs = obj.optLong("createdAtMs", 0L),
            )
        }

        private fun decodeAction(obj: JSONObject): LearnedAction? = when (obj.optString("type")) {
            "can_set" -> if (obj.has("propertyId") && obj.has("value")) {
                LearnedAction.CanSetProperty(obj.getInt("propertyId"), obj.getInt("value"))
            } else null
            "can_toggle" -> if (obj.has("propertyId")) {
                LearnedAction.CanToggleProperty(obj.getInt("propertyId"))
            } else null
            "audio_set" -> if (obj.has("propertyId") && obj.has("value")) {
                LearnedAction.CanAudioSetProperty(obj.getInt("propertyId"), obj.getInt("value"))
            } else null
            "audio_toggle" -> if (obj.has("propertyId")) {
                LearnedAction.CanAudioToggleProperty(obj.getInt("propertyId"))
            } else null
            "fcw" -> LearnedAction.CanFcwEnabled(obj.optBoolean("enabled", false))
            "sla" -> LearnedAction.CanSlaEnabled(obj.optBoolean("enabled", false))
            "headrest" -> LearnedAction.HeadrestMode(obj.optInt("mode", 0))
            "hu_brightness" -> LearnedAction.HuBrightness(obj.optInt("level", 5))
            "hu_auto_brightness" -> LearnedAction.HuAutoBrightness(obj.optBoolean("enabled", false))
            "open_settings" -> {
                val categoryId = obj.optString("categoryId").trim()
                if (categoryId.isEmpty()) null else {
                    val sub = obj.optString("subcategoryId").trim().ifEmpty { null }
                    LearnedAction.OpenSettings(categoryId = categoryId, subcategoryId = sub)
                }
            }
            "open_top_shade" -> LearnedAction.OpenTopShade
            "launch_app" -> {
                val pkg = obj.optString("packageName").trim()
                if (pkg.isEmpty()) null else {
                    val label = obj.optString("label").trim().ifEmpty { pkg }
                    val activity = obj.optString("activityName").trim().ifEmpty { null }
                    LearnedAction.LaunchApp(packageName = pkg, label = label, activityName = activity)
                }
            }
            "launch_split" -> {
                val left = obj.optString("leftPackage").trim()
                val right = obj.optString("rightPackage").trim()
                if (left.isEmpty() || right.isEmpty()) null else {
                    val ratio = obj.optDouble("leftRatio", 0.5).toFloat().coerceIn(0.2f, 0.8f)
                    val label = obj.optString("label").trim().ifEmpty { "$left + $right" }
                    LearnedAction.LaunchSplit(left, right, ratio, label)
                }
            }
            "camera" -> {
                val act = obj.optString("action").trim()
                if (act.isEmpty()) null else LearnedAction.CameraAction(act)
            }
            "trunk_open_close" -> LearnedAction.TrunkOpenClose
            "wifi_enabled" -> LearnedAction.WifiEnabled(obj.optBoolean("enabled", false))
            "bluetooth_enabled" -> LearnedAction.BluetoothEnabled(obj.optBoolean("enabled", false))
            "switch_profile" -> if (obj.has("profileIndex")) {
                val idx = obj.getInt("profileIndex")
                val name = obj.optString("displayName").trim().ifEmpty { "#$idx" }
                LearnedAction.SwitchProfile(idx, name)
            } else null
            "seat_memory" -> if (obj.has("slot")) {
                LearnedAction.SeatMemory(obj.getInt("slot"))
            } else null
            "dark_theme" -> LearnedAction.DarkTheme(obj.optBoolean("enabled", true))
            "media_volume" -> if (obj.has("level")) {
                LearnedAction.MediaVolume(obj.getInt("level"))
            } else null
            "seat_adjust_pulse" -> if (obj.has("propertyId") && obj.has("direction")) {
                LearnedAction.SeatAdjustPulse(
                    propertyId = obj.getInt("propertyId"),
                    direction = obj.getInt("direction"),
                    durationMs = obj.optLong("durationMs", 600L)
                        .coerceIn(
                            LearnedAction.SEAT_ADJUST_PULSE_INTERVAL_MS,
                            LearnedAction.MAX_SEAT_ADJUST_DURATION_MS,
                        ),
                )
            } else null
            "open_overlay" -> {
                val id = obj.optString("overlayId").trim()
                if (id.isEmpty()) null else LearnedAction.OpenOverlay(id)
            }
            "nav_action" -> {
                val act = obj.optString("action").trim()
                if (act.isEmpty()) null else LearnedAction.NavAction(act)
            }
            "media_control" -> {
                val act = obj.optString("action").trim()
                if (act.isEmpty()) null else {
                    val pkg = obj.optString("targetPackage").trim().ifEmpty { null }
                    val label = obj.optString("targetLabel").trim().ifEmpty { null }
                    LearnedAction.MediaControl(act, pkg, label)
                }
            }
            "quick_control" -> {
                val key = obj.optString("actionKey").trim()
                if (key.isEmpty()) null else {
                    val label = obj.optString("label").trim().ifEmpty { key }
                    LearnedAction.QuickControl(key, label)
                }
            }
            else -> null
        }
    }

    fun toJson(): JSONObject {
        val obj = JSONObject()
        obj.put("id", id)
        obj.put("phrase", phrase)
        obj.put("normalizedPhrase", normalizedPhrase)
        obj.put("createdAtMs", createdAtMs)
        val arr = JSONArray()
        for (action in actions) {
            arr.put(encodeAction(action))
        }
        obj.put("actions", arr)
        return obj
    }

    private fun encodeAction(action: LearnedAction): JSONObject {
        val obj = JSONObject()
        when (action) {
            is LearnedAction.CanSetProperty -> {
                obj.put("type", "can_set")
                obj.put("propertyId", action.propertyId)
                obj.put("value", action.value)
            }
            is LearnedAction.CanToggleProperty -> {
                obj.put("type", "can_toggle")
                obj.put("propertyId", action.propertyId)
            }
            is LearnedAction.CanAudioSetProperty -> {
                obj.put("type", "audio_set")
                obj.put("propertyId", action.propertyId)
                obj.put("value", action.value)
            }
            is LearnedAction.CanAudioToggleProperty -> {
                obj.put("type", "audio_toggle")
                obj.put("propertyId", action.propertyId)
            }
            is LearnedAction.CanFcwEnabled -> {
                obj.put("type", "fcw")
                obj.put("enabled", action.enabled)
            }
            is LearnedAction.CanSlaEnabled -> {
                obj.put("type", "sla")
                obj.put("enabled", action.enabled)
            }
            is LearnedAction.HeadrestMode -> {
                obj.put("type", "headrest")
                obj.put("mode", action.mode)
            }
            is LearnedAction.HuBrightness -> {
                obj.put("type", "hu_brightness")
                obj.put("level", action.level)
            }
            is LearnedAction.HuAutoBrightness -> {
                obj.put("type", "hu_auto_brightness")
                obj.put("enabled", action.enabled)
            }
            is LearnedAction.OpenSettings -> {
                obj.put("type", "open_settings")
                obj.put("categoryId", action.categoryId)
                if (!action.subcategoryId.isNullOrBlank()) {
                    obj.put("subcategoryId", action.subcategoryId)
                }
            }
            LearnedAction.OpenTopShade -> {
                obj.put("type", "open_top_shade")
            }
            is LearnedAction.LaunchApp -> {
                obj.put("type", "launch_app")
                obj.put("packageName", action.packageName)
                obj.put("label", action.label)
                if (!action.activityName.isNullOrBlank()) {
                    obj.put("activityName", action.activityName)
                }
            }
            is LearnedAction.LaunchSplit -> {
                obj.put("type", "launch_split")
                obj.put("leftPackage", action.leftPackage)
                obj.put("rightPackage", action.rightPackage)
                obj.put("leftRatio", action.leftRatio.toDouble())
                obj.put("label", action.label)
            }
            is LearnedAction.CameraAction -> {
                obj.put("type", "camera")
                obj.put("action", action.action)
            }
            LearnedAction.TrunkOpenClose -> {
                obj.put("type", "trunk_open_close")
            }
            is LearnedAction.WifiEnabled -> {
                obj.put("type", "wifi_enabled")
                obj.put("enabled", action.enabled)
            }
            is LearnedAction.BluetoothEnabled -> {
                obj.put("type", "bluetooth_enabled")
                obj.put("enabled", action.enabled)
            }
            is LearnedAction.SwitchProfile -> {
                obj.put("type", "switch_profile")
                obj.put("profileIndex", action.profileIndex)
                obj.put("displayName", action.displayName)
            }
            is LearnedAction.SeatMemory -> {
                obj.put("type", "seat_memory")
                obj.put("slot", action.slot)
            }
            is LearnedAction.DarkTheme -> {
                obj.put("type", "dark_theme")
                obj.put("enabled", action.enabled)
            }
            is LearnedAction.MediaVolume -> {
                obj.put("type", "media_volume")
                obj.put("level", action.level)
            }
            is LearnedAction.SeatAdjustPulse -> {
                obj.put("type", "seat_adjust_pulse")
                obj.put("propertyId", action.propertyId)
                obj.put("direction", action.direction)
                obj.put("durationMs", action.durationMs)
            }
            is LearnedAction.OpenOverlay -> {
                obj.put("type", "open_overlay")
                obj.put("overlayId", action.overlayId)
            }
            is LearnedAction.NavAction -> {
                obj.put("type", "nav_action")
                obj.put("action", action.action)
            }
            is LearnedAction.QuickControl -> {
                obj.put("type", "quick_control")
                obj.put("actionKey", action.actionKey)
                obj.put("label", action.label)
            }
            is LearnedAction.MediaControl -> {
                obj.put("type", "media_control")
                obj.put("action", action.action)
                if (!action.targetPackage.isNullOrBlank()) {
                    obj.put("targetPackage", action.targetPackage)
                }
                if (!action.targetLabel.isNullOrBlank()) {
                    obj.put("targetLabel", action.targetLabel)
                }
            }
        }
        return obj
    }
}

internal enum class AssistantTrainingMode {
    NEW,
    EDIT_PHRASE,
    EDIT_ACTIONS,
    EDIT_BOTH,
}

internal data class RecordedTrainingStep(
    val id: String,
    val action: LearnedAction,
    val selected: Boolean = true,
)

internal object AssistantTrainingRecorder {
    @Volatile
    var isRecording: Boolean = false
        private set

    private val suppressionDepth = AtomicInteger(0)
    private val _steps = MutableStateFlow<List<RecordedTrainingStep>>(emptyList())
    val steps: StateFlow<List<RecordedTrainingStep>> = _steps.asStateFlow()

    fun startSession() {
        _steps.value = emptyList()
        isRecording = true
    }

    fun pauseRecording() {
        isRecording = false
    }

    fun stopAndClear() {
        isRecording = false
        _steps.value = emptyList()
    }

    fun record(action: LearnedAction) {
        if (!isRecording || suppressionDepth.get() > 0) return
        synchronized(this) {
            if (!isRecording || suppressionDepth.get() > 0) return
            val current = _steps.value.toMutableList()
            if (action is LearnedAction.SeatAdjustPulse) {
                if (action.direction != 1 && action.direction != 2) {
                    return
                }
                val normalized = action.copy(
                    durationMs = action.durationMs.coerceIn(
                        LearnedAction.SEAT_ADJUST_PULSE_INTERVAL_MS,
                        LearnedAction.MAX_SEAT_ADJUST_DURATION_MS,
                    ),
                )
                val lastIdx = current.lastIndex
                val lastAction = if (lastIdx >= 0) current[lastIdx].action else null
                if (lastAction is LearnedAction.SeatAdjustPulse &&
                    lastAction.propertyId == normalized.propertyId &&
                    lastAction.direction == normalized.direction
                ) {
                    val mergedDuration = (lastAction.durationMs + normalized.durationMs)
                        .coerceAtMost(LearnedAction.MAX_SEAT_ADJUST_DURATION_MS)
                    current[lastIdx] = current[lastIdx].copy(
                        action = lastAction.copy(durationMs = mergedDuration),
                    )
                    _steps.value = current
                    return
                }
                current.add(
                    RecordedTrainingStep(
                        id = UUID.randomUUID().toString(),
                        action = normalized,
                        selected = true,
                    ),
                )
                _steps.value = current
                return
            }
            val key = action.dedupKey()
            if (key != null) {
                val existingIdx = current.indexOfFirst { it.action.dedupKey() == key }
                if (existingIdx >= 0) {
                    current[existingIdx] = current[existingIdx].copy(action = action)
                    _steps.value = current
                    return
                }
            }
            current.add(
                RecordedTrainingStep(
                    id = UUID.randomUUID().toString(),
                    action = action,
                    selected = true,
                ),
            )
            _steps.value = current
        }
    }

    fun toggleStepSelection(stepId: String) {
        synchronized(this) {
            _steps.value = _steps.value.map { step ->
                if (step.id == stepId) step.copy(selected = !step.selected) else step
            }
        }
    }

    fun selectedActions(): List<LearnedAction> =
        _steps.value.filter { it.selected }.map { it.action }

    suspend fun <T> runSuppressedSuspend(block: suspend () -> T): T {
        suppressionDepth.incrementAndGet()
        return try {
            block()
        } finally {
            suppressionDepth.decrementAndGet()
        }
    }
}

internal object AssistantLearnedCommandMatcher {
    private val START_TRIGGERS = setOf(
        "режим обучения",
        "включи режим обучения",
        "включить режим обучения",
        "запусти режим обучения",
        "запустить режим обучения",
        "обучение",
        "training mode",
        "start training mode",
        "enable training mode",
        "learn mode",
    )
    private val STOP_TRIGGERS = setOf(
        "стоп обучение",
        "заверши обучение",
        "завершить обучение",
        "готово обучение",
        "stop training",
        "finish training",
        "end training",
    )
    private val CANCEL_TRIGGERS = setOf(
        "отмена обучения",
        "отмени обучение",
        "отменить обучение",
        "выйди из режима обучения",
        "cancel training",
        "exit training mode",
    )
    private val EXTRA_PUNCT_REGEX = Regex("[!?«»\"'—–]+")

    fun normalizePhrase(raw: String): String =
        AssistantAppMatcher.normalize(raw.replace(EXTRA_PUNCT_REGEX, " "))

    fun isTrainingTrigger(raw: String): Boolean =
        normalizePhrase(raw) in START_TRIGGERS

    fun isTrainingStopTrigger(raw: String): Boolean =
        normalizePhrase(raw) in STOP_TRIGGERS

    fun isTrainingCancelTrigger(raw: String): Boolean =
        normalizePhrase(raw) in CANCEL_TRIGGERS

    fun isReservedTrainingPhrase(raw: String): Boolean {
        val norm = normalizePhrase(raw)
        return norm in START_TRIGGERS || norm in STOP_TRIGGERS || norm in CANCEL_TRIGGERS
    }

    fun findBestMatch(userText: String, commands: List<LearnedCommand>): LearnedCommand? {
        if (commands.isEmpty()) return null
        val norm = normalizePhrase(userText)
        if (norm.isEmpty()) return null
        return commands.firstOrNull { it.normalizedPhrase == norm }
    }
}

internal object AssistantLearnedCommandStore {
    private const val PREFS_NAME = "tbox_assistant_learned_commands"
    private const val KEY_COMMANDS_JSON = "commands_json"

    private val _commands = MutableStateFlow<List<LearnedCommand>>(emptyList())
    val commands: StateFlow<List<LearnedCommand>> = _commands.asStateFlow()

    @Volatile
    private var loaded: Boolean = false

    fun ensureLoaded(context: Context) {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            val raw = context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_COMMANDS_JSON, null)
            val parsed = if (raw.isNullOrBlank()) {
                emptyList()
            } else {
                runCatching {
                    val arr = JSONArray(raw)
                    buildList {
                        for (i in 0 until arr.length()) {
                            val obj = arr.optJSONObject(i) ?: continue
                            val cmd = LearnedCommand.fromJson(obj) ?: continue
                            add(cmd)
                        }
                    }
                }.getOrDefault(emptyList())
            }
            _commands.value = parsed
            loaded = true
        }
    }

    fun getCommands(context: Context): List<LearnedCommand> {
        ensureLoaded(context)
        return _commands.value
    }

    fun findConflictByPhrase(
        context: Context,
        phrase: String,
        excludeId: String? = null,
    ): LearnedCommand? {
        ensureLoaded(context)
        val norm = AssistantLearnedCommandMatcher.normalizePhrase(phrase)
        if (norm.isBlank()) return null
        return _commands.value.firstOrNull { cmd ->
            cmd.normalizedPhrase == norm && (excludeId == null || cmd.id != excludeId)
        }
    }

    fun createOrReplace(
        context: Context,
        editCommandId: String?,
        phrase: String,
        actions: List<LearnedAction>,
    ): LearnedCommand {
        ensureLoaded(context)
        val id = editCommandId?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString()
        val trimmedPhrase = phrase.trim()
        val normalized = AssistantLearnedCommandMatcher.normalizePhrase(trimmedPhrase)
        val created = LearnedCommand(
            id = id,
            phrase = trimmedPhrase,
            normalizedPhrase = normalized,
            actions = actions,
            createdAtMs = System.currentTimeMillis(),
        )
        val list = _commands.value.toMutableList()
        val byId = list.indexOfFirst { it.id == id }
        if (byId >= 0) {
            list[byId] = created
            list.removeAll { it.id != id && it.normalizedPhrase == normalized }
        } else {
            val byPhrase = list.indexOfFirst { it.normalizedPhrase == normalized }
            if (byPhrase >= 0) {
                list[byPhrase] = created.copy(id = list[byPhrase].id)
            } else {
                list.add(0, created)
            }
        }
        persist(context, list)
        return created
    }

    fun delete(context: Context, id: String) {
        ensureLoaded(context)
        val list = _commands.value.filterNot { it.id == id }
        persist(context, list)
    }

    fun deleteAction(context: Context, commandId: String, actionIndex: Int) {
        ensureLoaded(context)
        val list = _commands.value.mapNotNull { cmd ->
            if (cmd.id != commandId) {
                cmd
            } else {
                if (actionIndex !in cmd.actions.indices) return@mapNotNull cmd
                val remaining = cmd.actions.toMutableList().also { it.removeAt(actionIndex) }
                if (remaining.isEmpty()) null else cmd.copy(actions = remaining)
            }
        }
        persist(context, list)
    }

    private fun persist(context: Context, list: List<LearnedCommand>) {
        _commands.value = list
        val arr = JSONArray()
        for (cmd in list) {
            arr.put(cmd.toJson())
        }
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_COMMANDS_JSON, arr.toString())
            .apply()
    }
}

internal object AssistantLearnedActionFormatter {
    fun formatSummary(
        context: Context,
        actions: List<LearnedAction>,
        isRussian: Boolean = Locale.getDefault().language.equals("ru", ignoreCase = true),
    ): String = when (actions.size) {
        0 -> ""
        1 -> format(context, actions.first(), isRussian)
        else -> {
            val first = format(context, actions.first(), isRussian)
            if (isRussian) "${actions.size} действ.: $first…" else "${actions.size} actions: $first…"
        }
    }

    fun format(
        context: Context,
        action: LearnedAction,
        isRussian: Boolean = Locale.getDefault().language.equals("ru", ignoreCase = true),
    ): String = when (action) {
        is LearnedAction.CanSetProperty ->
            if (isRussian) "CAN #${action.propertyId} = ${action.value}" else "CAN #${action.propertyId} = ${action.value}"
        is LearnedAction.CanToggleProperty ->
            if (isRussian) "Переключить CAN #${action.propertyId}" else "Toggle CAN #${action.propertyId}"
        is LearnedAction.CanAudioSetProperty ->
            if (isRussian) "Аудио #${action.propertyId} = ${action.value}" else "Audio #${action.propertyId} = ${action.value}"
        is LearnedAction.CanAudioToggleProperty ->
            if (isRussian) "Переключить аудио #${action.propertyId}" else "Toggle audio #${action.propertyId}"
        is LearnedAction.CanFcwEnabled ->
            if (isRussian) "FCW: ${if (action.enabled) "вкл" else "выкл"}" else "FCW: ${if (action.enabled) "on" else "off"}"
        is LearnedAction.CanSlaEnabled ->
            if (isRussian) "SLA: ${if (action.enabled) "вкл" else "выкл"}" else "SLA: ${if (action.enabled) "on" else "off"}"
        is LearnedAction.HeadrestMode ->
            if (isRussian) "Подголовники: режим ${action.mode}" else "Headrest mode ${action.mode}"
        is LearnedAction.HuBrightness ->
            if (isRussian) "Яркость экрана: ${action.level}" else "Brightness: ${action.level}"
        is LearnedAction.HuAutoBrightness ->
            if (isRussian) "Автояркость: ${if (action.enabled) "вкл" else "выкл"}" else "Auto brightness: ${if (action.enabled) "on" else "off"}"
        is LearnedAction.OpenSettings -> {
            val suffix = action.subcategoryId?.takeIf { it.isNotBlank() }?.let { " / $it" }.orEmpty()
            if (isRussian) "Настройки: ${action.categoryId}$suffix" else "Settings: ${action.categoryId}$suffix"
        }
        LearnedAction.OpenTopShade ->
            if (isRussian) "Открыть шторку" else "Open top shade"
        is LearnedAction.LaunchApp ->
            if (isRussian) "Открыть ${action.label}" else "Open ${action.label}"
        is LearnedAction.LaunchSplit ->
            if (isRussian) "Сплит: ${action.label}" else "Split: ${action.label}"
        is LearnedAction.CameraAction -> formatCameraAction(action.action, isRussian)
        LearnedAction.TrunkOpenClose ->
            if (isRussian) "Багажник" else "Trunk"
        is LearnedAction.WifiEnabled ->
            if (isRussian) "Wi-Fi: ${if (action.enabled) "вкл" else "выкл"}" else "Wi-Fi: ${if (action.enabled) "on" else "off"}"
        is LearnedAction.BluetoothEnabled ->
            if (isRussian) "Bluetooth: ${if (action.enabled) "вкл" else "выкл"}" else "Bluetooth: ${if (action.enabled) "on" else "off"}"
        is LearnedAction.SwitchProfile ->
            if (isRussian) "Профиль: ${action.displayName}" else "Profile: ${action.displayName}"
        is LearnedAction.SeatMemory ->
            if (isRussian) "Память сиденья: ${action.slot}" else "Seat memory: ${action.slot}"
        is LearnedAction.DarkTheme ->
            if (isRussian) "Тема: ${if (action.enabled) "тёмная" else "светлая"}" else "Theme: ${if (action.enabled) "dark" else "light"}"
        is LearnedAction.MediaVolume ->
            if (isRussian) "Громкость медиа: ${action.level}" else "Media volume: ${action.level}"
        is LearnedAction.SeatAdjustPulse -> formatSeatAdjustAction(action, isRussian)
        is LearnedAction.OpenOverlay -> formatOverlayAction(action.overlayId, isRussian)
        is LearnedAction.NavAction -> formatNavAction(action.action, isRussian)
        is LearnedAction.QuickControl -> action.label
        is LearnedAction.MediaControl -> formatMediaControlAction(action, isRussian)
    }

    private fun formatOverlayAction(overlayId: String, isRussian: Boolean): String = when (overlayId) {
        LearnedAction.OVERLAY_APP_DRAWER -> if (isRussian) "Все приложения" else "App drawer"
        LearnedAction.OVERLAY_ADAS_QUICK -> if (isRussian) "Быстрые настройки ADAS" else "ADAS quick settings"
        LearnedAction.OVERLAY_DIALER -> if (isRussian) "Звонилка" else "Dialer"
        LearnedAction.OVERLAY_DRIVER_SEAT -> if (isRussian) "Сиденье водителя" else "Driver seat"
        LearnedAction.OVERLAY_PASSENGER_SEAT -> if (isRussian) "Сиденье пассажира" else "Passenger seat"
        LearnedAction.OVERLAY_VEHICLE_STATUS -> if (isRussian) "Состояние авто" else "Vehicle status"
        LearnedAction.OVERLAY_VEHICLE_SETTINGS -> if (isRussian) "Настройки авто" else "Vehicle settings"
        LearnedAction.OVERLAY_SCREEN_OFF -> if (isRussian) "Выключить экран" else "Screen off"
        LearnedAction.OVERLAY_ANDROID_WIFI_SETTINGS -> if (isRussian) "Настройки Wi-Fi" else "Wi-Fi settings"
        else -> if (isRussian) "Окно: $overlayId" else "Overlay: $overlayId"
    }

    private fun formatNavAction(action: String, isRussian: Boolean): String = when (action) {
        LearnedAction.NAV_HOME -> if (isRussian) "Домой" else "Home"
        LearnedAction.NAV_BACK -> if (isRussian) "Назад" else "Back"
        LearnedAction.NAV_UNDO_APP -> if (isRussian) "Предыдущее приложение" else "Previous app"
        LearnedAction.NAV_CLOSE_APPS -> if (isRussian) "Закрыть приложения" else "Close apps"
        else -> action
    }

    private fun formatCameraAction(action: String, isRussian: Boolean): String = when (action) {
        LearnedAction.CAMERA_AVM_HOLD -> if (isRussian) "Удерживать 360" else "Hold AVM 360"
        LearnedAction.CAMERA_AVM_RELEASE -> if (isRussian) "Отпустить 360" else "Release AVM 360"
        LearnedAction.CAMERA_REC_ON -> if (isRussian) "Вкл. видеорегистратор" else "Start DVR recording"
        LearnedAction.CAMERA_REC_OFF -> if (isRussian) "Выкл. видеорегистратор" else "Stop DVR recording"
        LearnedAction.CAMERA_REC_SOS -> if (isRussian) "SOS-запись регистратора" else "DVR SOS recording"
        LearnedAction.CAMERA_CLOSE_ALL -> if (isRussian) "Закрыть камеры" else "Close cameras"
        LearnedAction.CAMERA_DESKTOP_TOGGLE -> if (isRussian) "Камеры на рабочем столе" else "Toggle desktop cameras"
        LearnedAction.CAMERA_WIDGET_ALL_360 -> if (isRussian) "Камера 360" else "360 camera"
        LearnedAction.CAMERA_WIDGET_LEFT_RIGHT -> if (isRussian) "Боковые камеры" else "Side cameras"
        LearnedAction.CAMERA_WIDGET_UP_DOWN -> if (isRussian) "Перед/зад камеры" else "Front/rear cameras"
        else -> if (isRussian) "Камера: $action" else "Camera: $action"
    }

    private fun formatSeatAdjustAction(
        action: LearnedAction.SeatAdjustPulse,
        isRussian: Boolean,
    ): String {
        if (action.direction != 1 && action.direction != 2) {
            return if (isRussian) {
                "Сиденье #${action.propertyId}: неверное направление (перезапишите)"
            } else {
                "Seat #${action.propertyId}: invalid direction (re-record)"
            }
        }
        val durationMs = action.durationMs.coerceIn(
            LearnedAction.SEAT_ADJUST_PULSE_INTERVAL_MS,
            LearnedAction.MAX_SEAT_ADJUST_DURATION_MS,
        )
        val sec = String.format(Locale.US, "%.1f", durationMs / 1000f)
        val pulses = ((durationMs + LearnedAction.SEAT_ADJUST_PULSE_INTERVAL_MS - 1L) /
            LearnedAction.SEAT_ADJUST_PULSE_INTERVAL_MS).coerceAtLeast(1L)
        val dirForwardUp = when (action.propertyId) {
            MbCanKnownVehiclePropertyId.DRIVER_SEAT_REAR_END_UD ->
                if (action.direction == 1) (if (isRussian) "вверх" else "up")
                else (if (isRussian) "вниз" else "down")
            else ->
                if (action.direction == 1) (if (isRussian) "вперёд" else "forward")
                else (if (isRussian) "назад" else "back")
        }
        val target = when (action.propertyId) {
            MbCanKnownVehiclePropertyId.DRIVER_SEAT_BACK_FR ->
                if (isRussian) "Сиденье водителя: спинка $dirForwardUp" else "Driver seat: backrest $dirForwardUp"
            MbCanKnownVehiclePropertyId.DRIVER_SEAT_FR ->
                if (isRussian) "Сиденье водителя: $dirForwardUp" else "Driver seat: $dirForwardUp"
            MbCanKnownVehiclePropertyId.DRIVER_SEAT_REAR_END_UD ->
                if (isRussian) "Сиденье водителя: высота $dirForwardUp" else "Driver seat: height $dirForwardUp"
            MbCanKnownVehiclePropertyId.PASSENGER_SEAT_BACK_FR ->
                if (isRussian) "Сиденье пассажира: спинка $dirForwardUp" else "Passenger seat: backrest $dirForwardUp"
            MbCanKnownVehiclePropertyId.PASSENGER_SEAT_FR ->
                if (isRussian) "Сиденье пассажира: $dirForwardUp" else "Passenger seat: $dirForwardUp"
            else ->
                if (isRussian) "Сиденье #${action.propertyId} ($dirForwardUp)" else "Seat #${action.propertyId} ($dirForwardUp)"
        }
        return if (isRussian) "$target, ${sec} с ($pulses имп.)" else "$target, ${sec} s ($pulses pulses)"
    }

    private fun formatMediaControlAction(
        action: LearnedAction.MediaControl,
        isRussian: Boolean,
    ): String {
        val label = when (action.action) {
            LearnedAction.MEDIA_PLAY_PAUSE -> if (isRussian) "Плей/пауза" else "Play/pause"
            LearnedAction.MEDIA_NEXT -> if (isRussian) "Следующий трек" else "Next track"
            LearnedAction.MEDIA_PREV -> if (isRussian) "Предыдущий трек" else "Previous track"
            LearnedAction.MEDIA_LIKE -> if (isRussian) "Нравится (лайк)" else "Toggle like"
            LearnedAction.MEDIA_SWITCH_RADIO -> if (isRussian) "Включить радио" else "Switch to radio"
            else -> if (isRussian) "Медиа: ${action.action}" else "Media: ${action.action}"
        }
        val target = action.targetLabel?.takeIf { it.isNotBlank() }
        return if (target != null && action.action != LearnedAction.MEDIA_SWITCH_RADIO) {
            "$label ($target)"
        } else {
            label
        }
    }
}
