package vad.dashing.tbox.assistant

internal data class AssistantFastPathMatch(
    val tool: String,
    val stringArgs: Map<String, String> = emptyMap(),
    val intArgs: Map<String, Int> = emptyMap(),
    val boolArgs: Map<String, Boolean> = emptyMap(),
    val reply: String,
)

/**
 * Deterministic zero-latency router for unambiguous, high-frequency vehicle commands.
 * Free-form, multi-clause, or conversational utterances return null and fall through to Qwen3.
 */
internal object AssistantFastPathRouter {
    private val MULTI_CLAUSE_MARKERS = listOf(" и ", " потом ", " или ", " но ", " если ", " когда ", " чтобы ", " потому ")
    private val NUMBER_REGEX = Regex("\\b(\\d{1,3})\\b")
    private val OPEN_APP_PREFIX_REGEX = Regex("^(?:открой|открыть|запусти|запустить|включи|включить)\\s+(.+)$")

    private val VEHICLE_NOUN_BLACKLIST = listOf(
        "окн", "стекл", "люк", "шторк", "багаж", "зеркал", "климат", "кондиц", "кондей",
        "подогрев", "обогрев", "вентил", "сиден", "кресл", "рул", "громк", "звук", "ярк",
        "экран", "темпер", "режим", "тем", "обдув", "свет", "фар", "птф", "мойк",
    )

    fun route(
        rawText: String,
        hasInstalledApp: (String) -> Boolean = { false },
    ): AssistantFastPathMatch? {
        val text = AssistantAppMatcher.normalize(rawText)
        if (text.isBlank()) return null

        routeSmallTalk(text)?.let { return it }

        if (rawText.contains('?')) return null
        if (MULTI_CLAUSE_MARKERS.any { " $text ".contains(it) }) return null
        if (text.split(' ').size > 6) return null

        routeWindowOrRoof(text)?.let { return it }
        routeAudio(text)?.let { return it }
        routeCamera(text)?.let { return it }
        routeHeating(text)?.let { return it }
        routeClimate(text)?.let { return it }
        routeBodySimple(text)?.let { return it }
        routeDisplay(text)?.let { return it }
        routeDriveMode(text)?.let { return it }
        routeOpenApp(text, hasInstalledApp)?.let { return it }
        return null
    }

    private val SMALL_TALK_PUNCT_REGEX = Regex("[?!«»\"']+")
    private val MULTI_SPACE_REGEX = Regex("\\s+")

    private fun routeSmallTalk(text: String): AssistantFastPathMatch? {
        val cleaned = text
            .replace(SMALL_TALK_PUNCT_REGEX, " ")
            .replace(MULTI_SPACE_REGEX, " ")
            .trim()
        val reply = when (cleaned) {
            "привет",
            "привет помощник",
            "привет ассистент",
            "здравствуй",
            "здравствуйте",
            "доброе утро",
            "добрый день",
            "добрый вечер",
            "хай",
            "салют",
            -> "Привет! Чем помочь?"
            "как дела",
            "как ты",
            "как поживаешь",
            "как настроение",
            "ну как дела",
            "привет как дела",
            "а как дела",
            "как сам",
            -> "Всё хорошо, готов помочь."
            "ты здесь",
            "ты тут",
            "ты меня слышишь",
            "ты работаешь",
            "прием",
            "ау",
            -> "Да, слушаю."
            "кто ты",
            "как тебя зовут",
            "ты кто",
            -> "Я голосовой ассистент Jetour Dashing."
            "что ты умеешь",
            "что можешь",
            "помощь",
            -> "Управляю климатом, окнами, медиа и ассистентами."
            "спасибо",
            "спасибо большое",
            "большое спасибо",
            "благодарю",
            "молодец",
            "красавчик",
            -> "Пожалуйста, рад помочь!"
            "отмена",
            "ничего",
            "ничего не надо",
            "не надо",
            "забудь",
            "отбой",
            -> "Хорошо."
            else -> return null
        }
        return AssistantFastPathMatch(tool = "reply_only", reply = reply)
    }

    private fun routeWindowOrRoof(text: String): AssistantFastPathMatch? {
        val hasWindow = text.contains("окн") || text.contains("стекл")
        val hasSunshade = text.contains("шторк")
        val hasSunroof = text.contains("люк") && !hasSunshade
        if (!hasWindow && !hasSunshade && !hasSunroof) return null

        val percent = extractPercent(text)
        val action = when {
            text.contains("приоткр") || text.contains("проветр") || text.contains("щел") ->
                if (hasSunroof) "tilt" else "vent"
            text.contains("закр") || text.contains("подним") || text.contains("убер") -> "close"
            text.contains("откр") || text.contains("опуст") -> "open"
            percent != null -> if (percent == 0) "close" else "open"
            else -> return null
        }

        val intArgs = if (percent != null) mapOf("percent" to percent) else emptyMap()
        if (hasSunshade) {
            val reply = when (action) {
                "close" -> "Закрываю шторку люка"
                "vent" -> "Приоткрываю шторку люка"
                else -> "Открываю шторку люка"
            }
            return AssistantFastPathMatch(
                tool = "set_body",
                stringArgs = mapOf("target" to "sunshade", "state" to action),
                intArgs = intArgs,
                reply = reply,
            )
        }
        if (hasSunroof) {
            val reply = when (action) {
                "close" -> "Закрываю люк"
                "tilt" -> "Приоткрываю люк"
                else -> "Открываю люк"
            }
            return AssistantFastPathMatch(
                tool = "set_body",
                stringArgs = mapOf("target" to "sunroof", "state" to action),
                intArgs = intArgs,
                reply = reply,
            )
        }

        val isDriver = text.contains("водит")
        val isPassenger = text.contains("пассаж")
        val isFront = text.contains("передн")
        val isRear = text.contains("задн")
        val isLeft = text.contains("лев")
        val isRight = text.contains("прав")

        val (target, targetName) = when {
            isDriver || (isFront && isLeft) -> "window_fl" to "водительское окно"
            isPassenger || (isFront && isRight) -> "window_fr" to "переднее правое окно"
            isRear && isLeft -> "window_rl" to "заднее левое окно"
            isRear && isRight -> "window_rr" to "заднее правое окно"
            isFront -> "windows_front" to "передние окна"
            isRear -> "windows_rear" to "задние окна"
            text.contains("все") || text.contains("окон") || text.contains("окна") || text.contains("стекла") ->
                "windows" to "все окна"
            isLeft -> "window_fl" to "левое переднее окно"
            isRight -> "window_fr" to "правое переднее окно"
            else -> return null
        }

        val verb = when (action) {
            "close" -> "Закрываю"
            "vent" -> "Приоткрываю"
            else -> "Открываю"
        }
        return AssistantFastPathMatch(
            tool = "set_body",
            stringArgs = mapOf("target" to target, "state" to action),
            intArgs = intArgs,
            reply = "$verb $targetName",
        )
    }

    private fun routeAudio(text: String): AssistantFastPathMatch? {
        if (text in setOf("без звука", "выключи звук", "выключить звук", "мут", "заглуши звук")) {
            return AssistantFastPathMatch("set_audio", stringArgs = mapOf("action" to "mute"), reply = "Звук выключен")
        }
        if (text in setOf("включи звук", "включить звук", "верни звук")) {
            return AssistantFastPathMatch("set_audio", stringArgs = mapOf("action" to "unmute"), reply = "Звук включён")
        }
        if (text in setOf("пауза", "стоп музыка", "останови музыку")) {
            return AssistantFastPathMatch("set_audio", stringArgs = mapOf("action" to "pause"), reply = "Пауза")
        }
        if (text in setOf("играй", "продолжи", "продолжи музыку", "включи музыку пауза")) {
            return AssistantFastPathMatch("set_audio", stringArgs = mapOf("action" to "play"), reply = "Воспроизведение")
        }
        if (text in setOf("следующий трек", "дальше", "переключи трек", "след трек", "следующая песня")) {
            return AssistantFastPathMatch("set_audio", stringArgs = mapOf("action" to "next"), reply = "Следующий трек")
        }
        if (text in setOf("предыдущий трек", "предыдущая песня", "трек назад")) {
            return AssistantFastPathMatch("set_audio", stringArgs = mapOf("action" to "prev"), reply = "Предыдущий трек")
        }

        val channel = when {
            text.contains("навиг") -> "navi"
            text.contains("телефон") || text.contains("звонк") -> "phone"
            text.contains("голос") || text.contains("ассистент") -> "voice"
            else -> "media"
        }

        val hasVolumeWord = text.contains("громк") || text.contains("звук")
        if (text.contains("громче") || (hasVolumeWord && (text.contains("прибав") || text.contains("добав") || text.contains("увелич")))) {
            return AssistantFastPathMatch(
                tool = "set_audio",
                stringArgs = mapOf("channel" to channel),
                intArgs = mapOf("delta" to 3),
                reply = "Делаю громче",
            )
        }
        if (text.contains("тише") || (hasVolumeWord && (text.contains("убав") || text.contains("уменьш")))) {
            return AssistantFastPathMatch(
                tool = "set_audio",
                stringArgs = mapOf("channel" to channel),
                intArgs = mapOf("delta" to -3),
                reply = "Делаю тише",
            )
        }
        if (hasVolumeWord) {
            val vol = NUMBER_REGEX.find(text)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: return null
            if (vol !in 0..30) return null
            return AssistantFastPathMatch(
                tool = "set_audio",
                stringArgs = mapOf("channel" to channel),
                intArgs = mapOf("volume" to vol),
                reply = "Громкость: $vol",
            )
        }
        return null
    }

    private fun routeCamera(text: String): AssistantFastPathMatch? {
        if (text.contains("камер") && text.contains("360") || text in setOf("круговой обзор", "камера", "камеры", "включи камеры", "открой камеры", "включи камеру", "открой камеру")) {
            return AssistantFastPathMatch("open_camera", stringArgs = mapOf("mode" to "avm_360"), reply = "Открываю камеры 360")
        }
        return null
    }

    private fun routeHeating(text: String): AssistantFastPathMatch? {
        val state = when {
            text.contains("выкл") || text.contains("откл") -> "off"
            text.contains("вкл") -> "on"
            else -> null
        }
        val isSteering = text.contains("рул")
        val isHeat = text.contains("подогрев") || text.contains("обогрев")
        val isVent = text.contains("вентил")
        if (isSteering && (isHeat || state != null)) {
            val finalState = state ?: "on"
            return AssistantFastPathMatch(
                tool = "set_heating",
                stringArgs = mapOf("steering_wheel" to finalState),
                reply = if (finalState == "off") "Обогрев руля выключен" else "Обогрев руля включён",
            )
        }
        if (!isHeat && !isVent) return null
        if (!(text.contains("сиден") || text.contains("кресл") || text.contains("водит") || text.contains("пассаж") || text.contains("все"))) {
            return null
        }
        val seat = when {
            text.contains("все") -> "all"
            text.contains("передн") && !text.contains("лев") && !text.contains("прав") -> "front"
            text.contains("задн") && text.contains("лев") -> "rl"
            text.contains("задн") && text.contains("прав") -> "rr"
            text.contains("пассаж") || text.contains("прав") -> "fr"
            else -> "fl"
        }
        val requestedLevel = NUMBER_REGEX.find(text)?.groupValues?.getOrNull(1)?.toIntOrNull()
        val level = when {
            state == "off" -> 0
            requestedLevel != null -> requestedLevel.coerceIn(0, 3)
            else -> 2
        }
        val key = if (isVent) "vent" else "heat"
        val reply = when {
            level == 0 -> if (isVent) "Вентиляция выключена" else "Подогрев выключен"
            isVent -> "Вентиляция сиденья: $level"
            else -> "Подогрев сиденья: $level"
        }
        return AssistantFastPathMatch(
            tool = "set_heating",
            stringArgs = mapOf("seat" to seat),
            intArgs = mapOf(key to level),
            reply = reply,
        )
    }

    private fun routeClimate(text: String): AssistantFastPathMatch? {
        if (text in setOf("теплее", "сделай теплее", "погорячее", "жарче")) {
            return AssistantFastPathMatch("set_climate", intArgs = mapOf("temp_delta" to 2), reply = "Делаю теплее")
        }
        if (text in setOf("холоднее", "прохладнее", "сделай холоднее", "сделай прохладнее")) {
            return AssistantFastPathMatch("set_climate", intArgs = mapOf("temp_delta" to -2), reply = "Делаю прохладнее")
        }
        val state = when {
            text.contains("выкл") || text.contains("откл") -> "off"
            text.contains("вкл") -> "on"
            else -> null
        }
        if (state != null && (text.contains("климат") || text.contains("кондиц") || text.contains("кондей"))) {
            return AssistantFastPathMatch(
                tool = "set_climate",
                stringArgs = mapOf("power" to state),
                reply = if (state == "off") "Климат выключен" else "Климат включён",
            )
        }
        if (text.contains("темпер") || text.contains("градус")) {
            val temp = NUMBER_REGEX.find(text)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: return null
            if (temp !in 16..30) return null
            val key = if (text.contains("пассаж")) "pass_temp" else "driver_temp"
            return AssistantFastPathMatch(
                tool = "set_climate",
                intArgs = mapOf(key to temp),
                reply = "Температура: $temp°C",
            )
        }
        return null
    }

    private fun routeBodySimple(text: String): AssistantFastPathMatch? {
        if (text.contains("багаж")) {
            return AssistantFastPathMatch(
                tool = "set_body",
                stringArgs = mapOf("target" to "trunk", "state" to "open_close"),
                reply = "Команда багажнику отправлена",
            )
        }
        if (text.contains("зеркал")) {
            val state = when {
                text.contains("разлож") || text.contains("откр") -> "unfold"
                text.contains("слож") || text.contains("закр") -> "fold"
                else -> "toggle"
            }
            return AssistantFastPathMatch(
                tool = "set_body",
                stringArgs = mapOf("target" to "mirrors", "state" to state),
                reply = when (state) {
                    "fold" -> "Складываю зеркала"
                    "unfold" -> "Раскладываю зеркала"
                    else -> "Переключаю зеркала"
                },
            )
        }
        return null
    }

    private fun routeDisplay(text: String): AssistantFastPathMatch? {
        if (text in setOf("выключи экран", "выключить экран", "погаси экран")) {
            return AssistantFastPathMatch("set_display", boolArgs = mapOf("screen_off" to true), reply = "Выключаю экран")
        }
        if (text.contains("темн") && text.contains("тем")) {
            return AssistantFastPathMatch("set_display", stringArgs = mapOf("theme" to "dark"), reply = "Тёмная тема")
        }
        if (text.contains("светл") && text.contains("тем")) {
            return AssistantFastPathMatch("set_display", stringArgs = mapOf("theme" to "light"), reply = "Светлая тема")
        }
        if (text.contains("ярк")) {
            val level = NUMBER_REGEX.find(text)?.groupValues?.getOrNull(1)?.toIntOrNull()
            if (level != null && level in 1..10) {
                return AssistantFastPathMatch("set_display", intArgs = mapOf("brightness" to level), reply = "Яркость: $level")
            }
        }
        return null
    }

    private fun routeDriveMode(text: String): AssistantFastPathMatch? {
        if (!text.contains("режим")) return null
        val (mode, label) = when {
            text.contains("спорт") -> "sport" to "Спорт"
            text.contains("эко") -> "eco" to "Эко"
            text.contains("комфорт") || text.contains("нормал") -> "normal" to "Нормальный"
            text.contains("снег") -> "snow" to "Снег"
            text.contains("гряз") -> "mud" to "Грязь"
            text.contains("песок") -> "sand" to "Песок"
            text.contains("смарт") || text.contains("умн") -> "smart" to "Смарт"
            else -> return null
        }
        return AssistantFastPathMatch(
            tool = "set_drive_mode",
            stringArgs = mapOf("mode" to mode),
            reply = "Режим: $label",
        )
    }

    private fun routeOpenApp(
        text: String,
        hasInstalledApp: (String) -> Boolean,
    ): AssistantFastPathMatch? {
        val match = OPEN_APP_PREFIX_REGEX.matchEntire(text) ?: return null
        val candidate = match.groupValues[1].trim()
        if (candidate.length < 2) return null
        if (VEHICLE_NOUN_BLACKLIST.any { candidate.contains(it) }) return null
        if (!hasInstalledApp(candidate)) return null
        return AssistantFastPathMatch(
            tool = "open_app",
            stringArgs = mapOf("query" to candidate),
            reply = "Открываю $candidate",
        )
    }

    private fun extractPercent(text: String): Int? {
        if (!text.contains('%') && !text.contains("процент") && !text.contains("на ")) return null
        val value = NUMBER_REGEX.find(text)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: return null
        return value.takeIf { it in 0..100 }
    }
}
