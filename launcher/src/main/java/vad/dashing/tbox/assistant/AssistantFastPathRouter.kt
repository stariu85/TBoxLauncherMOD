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
    private const val MAX_COMPOUND_CLAUSES = 4
    private val MULTI_CLAUSE_MARKERS = listOf(" и ", " потом ", " затем ", " а также ", " или ", " но ", " если ", " когда ", " чтобы ", " потому ")
    private val COMPOUND_SPLIT_REGEX = Regex("\\s+(?:и|а\\s+также|затем|потом)\\s+|,\\s*")
    private val NUMBER_REGEX = Regex("\\b(\\d{1,3})\\b")
    private val ACC_ABBREV_REGEX = Regex("(?:^|\\s)(?:acc|асс)(?:\\s|$)")
    private val OPEN_APP_PREFIX_REGEX = Regex("^(?:открой|открыть|запусти|запустить|включи|включить)\\s+(.+)$")

    private val LEADING_ACTION_VERBS = setOf(
        "открой", "открыть", "закрой", "закрыть",
        "приоткрой", "приоткрыть", "проветри", "опусти", "подними",
        "включи", "включить", "выключи", "выключить", "отключи", "отключить",
        "сложи", "разложи",
    )
    private val STANDALONE_AUDIO_CLIMATE_KEYWORDS = setOf(
        "пауза", "стоп", "играй", "продолжи", "дальше",
        "громче", "тише", "теплее", "холоднее", "прохладнее", "жарче",
    )
    private val RADIO_OPEN_PHRASES = setOf(
        "радио",
        "включи радио",
        "включить радио",
        "открой радио",
        "открыть радио",
        "запусти радио",
        "запустить радио",
        "штатное радио",
        "открой штатное радио",
        "включи штатное радио",
        "radio",
        "open radio",
        "turn on radio",
        "start radio",
        "launch radio",
        "open the radio",
        "turn on the radio",
    )
    private val POSITION_MARKERS = listOf(
        "водит", "пассаж", "передн", "задн", "лев", "прав", "все",
    )
    private val TARGET_NOUN_MARKERS = listOf(
        "окн", "стекл", "люк", "шторк", "сиден", "кресл", "рул", "зеркал", "багаж",
        "темпер", "климат", "кондиц", "кондей", "музык", "звук", "громк", "ярк",
        "экран", "режим", "камер", "подогрев", "обогрев", "вентил", "дворник",
        "проекц", "hud", "приборк", "фар", "птф", "зарядк", "парктроник", "автохолд",
        "регистратор", "эквалайзер", "подголовник", "радио",
    )
    private val ENTITY_NOUN_MARKERS = listOf(
        "окн", "стекл", "люк", "шторк", "сиден", "кресл", "рул", "зеркал", "багаж",
        "темпер", "климат", "кондиц", "кондей", "музык", "звук", "громк", "ярк",
        "экран", "режим", "камер", "дворник", "проекц", "hud", "приборк", "фар", "птф",
    )

    private val VEHICLE_NOUN_BLACKLIST = listOf(
        "окн", "стекл", "люк", "шторк", "багаж", "зеркал", "климат", "кондиц", "кондей",
        "подогрев", "обогрев", "вентил", "сиден", "кресл", "рул", "громк", "звук", "ярк",
        "экран", "темпер", "режим", "тем", "обдув", "свет", "фар", "птф", "мойк",
        "проекц", "hud", "приборк", "icm", "дворник", "щетк", "регистратор", "зарядк",
        "парктроник", "автохолд", "эквалайзер", "подголовник", "автоярк", "иониз",
        "рециркул", "синхрон", "разблокир", "автозапир", "автоотпир", "автосклад",
        "esp", "ngp", "tja", "bsd", "dow", "ldw", "lka", "hma", "fcw", "aeb", "hdc", "avh",
        "круиз", "cruise",
        "бас", "баланс", "фейдер", "сопровожден", "поворотник", "корректор", "габарит",
        "датчик", "ошибк", "пробег", "аккумулятор", "акб", "напряжен", "бензин", "топлив",
        "шин", "давлен", "расход", "запас", "поездк",
    )

    fun route(
        rawText: String,
        hasInstalledApp: (String) -> Boolean = { false },
    ): AssistantFastPathMatch? {
        val text = AssistantAppMatcher.normalize(rawText)
        if (text.isBlank()) return null

        routeLookCamera(rawText)?.let { return it }
        routeStatusQuery(text)?.let { return it }
        routeSmallTalk(text)?.let { return it }
        routeWeatherOrCityQuery(rawText, text)?.let { return it }
        routeGeneralKnowledgeToCloud(rawText, text)?.let { return it }

        if (rawText.contains('?')) return null
        if (MULTI_CLAUSE_MARKERS.any { " $text ".contains(it) }) return null
        return routeSingleNormalized(text, hasInstalledApp)
    }

    /**
     * Routes either a single unambiguous command or a compound utterance joined by "и",
     * "затем", "потом", "а также", or commas (e.g. "закрой водительское окно и открой пассажирское").
     * Returns null if any clause cannot be resolved deterministically.
     */
    fun routeAll(
        rawText: String,
        hasInstalledApp: (String) -> Boolean = { false },
    ): List<AssistantFastPathMatch>? {
        route(rawText, hasInstalledApp)?.let { return listOf(it) }
        val expandedClauses = splitAndExpandCompoundClauses(rawText)
        if (expandedClauses.size < 2) return null
        val matches = mutableListOf<AssistantFastPathMatch>()
        for (clause in expandedClauses) {
            val match = routeSingleNormalized(clause, hasInstalledApp) ?: return null
            matches += match
        }
        return matches.takeIf { it.size >= 2 }
    }

    /**
     * Splits a compound command into normalized, elliptically expanded clauses for sequential execution.
     * Preserves single idiomatic phrases such as airflow modes ("в лицо и ноги").
     */
    fun splitAndExpandCompoundClauses(rawText: String): List<String> {
        if (rawText.contains('?')) return emptyList()
        val normalizedFull = AssistantAppMatcher.normalize(rawText)
        if (normalizedFull.isBlank()) return emptyList()
        if (isAirflowComboPhrase(normalizedFull)) return emptyList()

        val lowered = rawText.lowercase().replace('ё', 'е')
        val rawParts = lowered.split(COMPOUND_SPLIT_REGEX)
            .map { AssistantAppMatcher.normalize(it) }
            .filter { it.isNotBlank() }
        if (rawParts.size !in 2..MAX_COMPOUND_CLAUSES) return emptyList()
        if (rawParts.any { it.length < 2 || it.split(' ').size > 6 }) return emptyList()

        return expandEllipticalClauses(rawParts)
    }

    private fun isAirflowComboPhrase(text: String): Boolean {
        val hasFeet = text.contains("ног")
        if (!hasFeet) return false
        return text.contains("лиц") || text.contains("лобов") || text.contains("стекл")
    }

    private fun expandEllipticalClauses(parts: List<String>): List<String> {
        val verbByIdx = parts.map { part ->
            part.substringBefore(' ').takeIf { it in LEADING_ACTION_VERBS }
        }
        val nounByIdx = parts.map { part ->
            when {
                part.contains("окн") || part.contains("стекл") -> "окно"
                part.contains("сиден") || part.contains("кресл") -> "сиденье"
                else -> null
            }
        }
        val heatingByIdx = parts.map { part ->
            when {
                part.contains("подогрев") -> "подогрев"
                part.contains("обогрев") -> "обогрев"
                part.contains("вентил") -> "вентиляция"
                else -> null
            }
        }

        val result = parts.toMutableList()
        var lastVerb: String? = null
        var lastHeating: String? = null
        for (i in result.indices) {
            val part = result[i]
            val ownVerb = verbByIdx[i]
            val ownHeating = heatingByIdx[i]
            val hasStandaloneKeyword = part.split(' ').any { it in STANDALONE_AUDIO_CLIMATE_KEYWORDS }
            if (ownVerb == null && lastVerb != null && !hasStandaloneKeyword) {
                val hasPos = POSITION_MARKERS.any { part.contains(it) }
                val hasNoun = TARGET_NOUN_MARKERS.any { part.contains(it) }
                if (hasPos || hasNoun) {
                    val heatPrefix = if (ownHeating == null && lastHeating != null &&
                        (nounByIdx[i] == "сиденье" || hasPos)
                    ) {
                        "$lastHeating "
                    } else {
                        ""
                    }
                    result[i] = "$lastVerb $heatPrefix$part"
                }
            }
            if (ownVerb != null) lastVerb = ownVerb
            if (ownHeating != null) lastHeating = ownHeating
        }

        for (i in result.indices) {
            val part = result[i]
            val hasPos = POSITION_MARKERS.any { part.contains(it) }
            val hasEntityNoun = ENTITY_NOUN_MARKERS.any { part.contains(it) }
            if (!hasPos || hasEntityNoun) continue
            val donorIdx = listOfNotNull(i - 1, i + 1)
                .firstOrNull { it in parts.indices && nounByIdx[it] != null }
                ?: continue
            val donorNoun = nounByIdx[donorIdx] ?: continue
            val donorHeating = heatingByIdx[donorIdx]
            val updated = if (donorNoun == "сиденье" && donorHeating != null &&
                !part.contains("подогрев") && !part.contains("обогрев") && !part.contains("вентил")
            ) {
                val ownVerb = verbByIdx[i]
                if (ownVerb != null) {
                    "$ownVerb $donorHeating ${part.removePrefix("$ownVerb ").trim()} $donorNoun"
                } else {
                    "$donorHeating $part $donorNoun"
                }
            } else {
                "$part $donorNoun"
            }
            result[i] = updated
        }
        return result
    }

    private fun routeSingleNormalized(
        text: String,
        hasInstalledApp: (String) -> Boolean,
    ): AssistantFastPathMatch? {
        if (text.split(' ').size > 6) return null
        routeWindowOrRoof(text)?.let { return it }
        routeAudio(text)?.let { return it }
        routeCamera(text)?.let { return it }
        routeHeating(text)?.let { return it }
        routeClimate(text)?.let { return it }
        routeAdas(text)?.let { return it }
        routeBodySimple(text)?.let { return it }
        routeDisplay(text)?.let { return it }
        routeDriveMode(text)?.let { return it }
        routeOpenApp(text, hasInstalledApp)?.let { return it }
        return null
    }

    private val SMALL_TALK_PUNCT_REGEX = Regex("[?!«»\"']+")
    private val MULTI_SPACE_REGEX = Regex("\\s+")

    private val LOOK_CAMERA_RU_REGEX = Regex(
        "^(?:(?:а|ну|пожалуйста)[,\\s]+)*(?:посмотри(?:\\s+ка)?|глянь(?:\\s+ка)?|проверь|сфоткай\\s+и\\s+посмотри)\\s+(?:в\\s+|на\\s+|через\\s+|с\\s+|по\\s+)?(вперед|вперёд|спереди|впереди|переднюю\\s+камеру|передней\\s+камерой|переднюю|перед|назад|сзади|позади|заднюю\\s+камеру|задней\\s+камерой|заднюю|зад|влево|налево|слева|левую\\s+камеру|левой\\s+камерой|левую|вправо|направо|справа|правую\\s+камеру|правой\\s+камерой|правую)(?:\\s+камер[ауыеой]+)?(?:[\\s,.:;\\-–—]+(.*))?$",
        setOf(RegexOption.IGNORE_CASE),
    )

    private val LOOK_CAMERA_EN_REGEX = Regex(
        "^(?:please[,\\s]+)?(?:look|check|see)\\s+(?:to\\s+the\\s+|at\\s+the\\s+|on\\s+the\\s+|the\\s+|in\\s+the\\s+)?(front|forward|ahead|back|rear|behind|left|right)(?:\\s+camera)?(?:[\\s,.:;\\-–—]+(.*))?$",
        setOf(RegexOption.IGNORE_CASE),
    )

    private val LOOK_QUESTION_LEAD_CLEANUP_REGEX = Regex(
        "^(?:(?:и|а|ну|пожалуйста)\\s+)?(?:(?:скажи|ответь|подскажи|расскажи|проверь|посмотри|определи|опиши)(?:\\s+мне)?[,\\s:–—-]+)?",
        setOf(RegexOption.IGNORE_CASE),
    )

    private val LOOK_QUESTION_EN_LEAD_CLEANUP_REGEX = Regex(
        "^(?:(?:and|please)\\s+)?(?:(?:tell\\s+me|say|check|describe|see)[,\\s:–—-]+)?",
        setOf(RegexOption.IGNORE_CASE),
    )

    internal fun routeLookCamera(rawText: String): AssistantFastPathMatch? {
        val trimmed = rawText.trim()
        if (trimmed.isBlank()) return null

        val ruMatch = LOOK_CAMERA_RU_REGEX.matchEntire(trimmed)
        if (ruMatch != null) {
            val rawDir = ruMatch.groupValues[1].lowercase().replace('ё', 'е')
            val direction = when {
                rawDir.startsWith("перед") || rawDir.startsWith("вперед") || rawDir.startsWith("сперед") -> "front"
                rawDir.startsWith("назад") || rawDir.startsWith("сзад") || rawDir.startsWith("позад") || rawDir.startsWith("зад") -> "rear"
                rawDir.startsWith("влев") || rawDir.startsWith("налев") || rawDir.startsWith("слев") || rawDir.startsWith("лев") -> "left"
                rawDir.startsWith("вправ") || rawDir.startsWith("направ") || rawDir.startsWith("справ") || rawDir.startsWith("прав") -> "right"
                else -> return null
            }
            val rawQuestion = ruMatch.groupValues.getOrNull(2).orEmpty().trim()
            val question = rawQuestion
                .replace(LOOK_QUESTION_LEAD_CLEANUP_REGEX, "")
                .trim(' ', ',', '.', ':', ';', '-', '–', '—')
            val args = linkedMapOf(
                "action" to "snap",
                "direction" to direction,
            )
            if (question.isNotBlank()) {
                args["question"] = question
            }
            return AssistantFastPathMatch(
                tool = "open_camera",
                stringArgs = args,
                reply = "",
            )
        }

        val enMatch = LOOK_CAMERA_EN_REGEX.matchEntire(trimmed)
        if (enMatch != null) {
            val rawDir = enMatch.groupValues[1].lowercase()
            val direction = when (rawDir) {
                "front", "forward", "ahead" -> "front"
                "back", "rear", "behind" -> "rear"
                "left" -> "left"
                "right" -> "right"
                else -> return null
            }
            val rawQuestion = enMatch.groupValues.getOrNull(2).orEmpty().trim()
            val question = rawQuestion
                .replace(LOOK_QUESTION_EN_LEAD_CLEANUP_REGEX, "")
                .trim(' ', ',', '.', ':', ';', '-', '–', '—')
            val args = linkedMapOf(
                "action" to "snap",
                "direction" to direction,
            )
            if (question.isNotBlank()) {
                args["question"] = question
            }
            return AssistantFastPathMatch(
                tool = "open_camera",
                stringArgs = args,
                reply = "",
            )
        }

        return null
    }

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
            "как ты",
            "как поживаешь",
            "как настроение",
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

    private fun statusMatch(metric: String): AssistantFastPathMatch =
        AssistantFastPathMatch(
            tool = "get_status",
            stringArgs = mapOf("metric" to metric),
            reply = "Проверяю датчики",
        )

    private val WEATHER_OTHER_CITY_REGEX = Regex(
        "(?:^|\\s)(?:в|во|in)\\s+(?!этом|нашем|моем|текущем|городе|машине|салоне|улице|этой|здесь|сейчас|нашей|округе|районе)[а-яa-zё]{3,}",
    )

    private val CLOUD_EXTRA_BLOCKERS = listOf(
        "машин", "авто", "двер", "капот", "радио", "музык", "трек", "песн",
        "навигат", "маршрут", "позвон", "звон", "камер", "видеорегистр", "чек",
        "колес", "аккум", "антифриз", "мотор", "двиг", "коробк", "кпп", "вариат",
        "масл", "салон", "подвеск", "тормоз", "бампер", "багаж",
    )

    private val CLOUD_ACTION_PREFIX_BLOCKERS = listOf(
        "включи", "включить", "выключи", "выключить", "отключи", "отключить",
        "открой", "открыть", "закрой", "закрыть", "приоткрой", "приоткрыть",
        "запусти", "запустить", "поставь", "установи", "сделай", "убавь", "прибавь",
        "подними", "опусти", "сложи", "разложи", "позвони", "набери", "проложи", "построй",
        "turn on", "turn off", "open", "close", "start", "launch", "call", "navigate",
    )

    private val CITY_EXACT_PHRASES = setOf(
        "где мы", "где мы сейчас", "где я", "где я сейчас",
        "какой город", "какой это город", "что за город", "наш город",
        "мое местоположение", "наше местоположение", "где находимся", "где мы находимся",
        "what city", "which city", "where are we", "where am i", "my location", "current city",
    )

    private val CITY_SUBSTR_CUES = listOf(
        "в каком городе", "в каком мы городе", "какой это город", "какой сейчас город",
        "что за город", "как называется этот город", "как называется город",
        "мое местоположение", "наше местоположение", "текущее местоположение",
        "what city are we", "what city am i", "which city are we", "which city am i",
        "what is this city", "what's this city", "current location",
    )

    private val WEATHER_EXACT_PHRASES = setOf(
        "погода", "какая погода", "погода сейчас", "погода сегодня", "погода на улице",
        "какая сейчас погода", "какая сегодня погода", "прогноз", "прогноз погоды",
        "weather", "forecast", "current weather", "today's weather", "todays weather",
        "what is the weather", "whats the weather", "what's the weather",
    )

    private val WEATHER_SUBSTR_CUES = listOf(
        "погода", "прогноз погод", "будет ли дождь", "будет ли снег",
        "пойдет ли дождь", "пойдет ли снег", "ожидается ли дождь", "ожидается ли снег",
        "weather", "forecast", "will it rain", "will it snow",
    )

    private val GENERAL_KNOWLEDGE_PREFIXES = listOf(
        "расскажи о ", "расскажи про ", "расскажи мне ", "расскажи ",
        "кто такой ", "кто такая ", "кто такие ", "кто был ",
        "что такое ", "что означает ", "что значит ",
        "почему ", "зачем ", "объясни ", "переведи ",
        "подскажи рецепт", "рецепт ", "какая столица", "столица ",
        "посоветуй ", "придумай ", "сочини ", "посчитай ", "сколько будет ",
        "сколько времени", "который час", "какое сегодня число",
        "какой сегодня день", "какая сегодня дата", "какой день недели", "какой сейчас год",
        "tell me about ", "tell me a ", "tell me ",
        "who is ", "who was ", "who are ",
        "what is ", "what are ", "what does ",
        "why is ", "why are ", "why do ",
        "explain ", "translate ", "capital of ",
        "what time is it", "what date is", "what day is",
    )

    private val GENERAL_KNOWLEDGE_SUBSTRINGS = listOf(
        "анекдот", "шутк", "интересный факт", "расскажи факт", "стих", "сказк",
        "tell a joke", "joke", "fun fact",
    )

    private fun cleanForRouting(text: String): String = text
        .replace(SMALL_TALK_PUNCT_REGEX, " ")
        .replace(MULTI_SPACE_REGEX, " ")
        .trim()

    private fun routeWeatherOrCityQuery(rawText: String, text: String): AssistantFastPathMatch? {
        val cleaned = cleanForRouting(text)
        if (cleaned.isBlank()) return null

        val isCityQuery = cleaned in CITY_EXACT_PHRASES ||
            CITY_SUBSTR_CUES.any { cleaned.contains(it) }
        if (isCityQuery) {
            return AssistantFastPathMatch(
                tool = "get_status",
                stringArgs = mapOf("metric" to "city"),
                reply = "Определяю город",
            )
        }

        val isWeatherQuery = cleaned in WEATHER_EXACT_PHRASES ||
            WEATHER_SUBSTR_CUES.any { cleaned.contains(it) }
        if (isWeatherQuery && !cleaned.contains("за бортом") && !cleaned.contains("в салоне")) {
            if (WEATHER_OTHER_CITY_REGEX.containsMatchIn(cleaned)) {
                return AssistantFastPathMatch(
                    tool = "delegate_to_cloud",
                    stringArgs = mapOf("query" to rawText.trim()),
                    reply = "",
                )
            }
            val isTomorrow = cleaned.contains("завтра") || cleaned.contains("tomorrow")
            return AssistantFastPathMatch(
                tool = "get_status",
                stringArgs = mapOf("metric" to if (isTomorrow) "weather_tomorrow" else "weather"),
                reply = "Проверяю погоду",
            )
        }
        return null
    }

    private fun hasCloudVehicleBlocker(cleaned: String): Boolean {
        val words = cleaned.split(' ')
        for (marker in VEHICLE_NOUN_BLACKLIST) {
            if (marker.length <= 3) {
                if (words.any { it.startsWith(marker) }) return true
            } else if (cleaned.contains(marker)) {
                return true
            }
        }
        return CLOUD_EXTRA_BLOCKERS.any { marker ->
            if (marker.length <= 3) {
                words.any { it.startsWith(marker) }
            } else {
                cleaned.contains(marker)
            }
        }
    }

    private fun routeGeneralKnowledgeToCloud(rawText: String, text: String): AssistantFastPathMatch? {
        val cleaned = cleanForRouting(text)
        if (cleaned.isBlank()) return null
        if (CLOUD_ACTION_PREFIX_BLOCKERS.any { cleaned.startsWith("$it ") || cleaned == it }) {
            return null
        }
        if (hasCloudVehicleBlocker(cleaned)) {
            return null
        }
        val matchesPrefix = GENERAL_KNOWLEDGE_PREFIXES.any { cleaned.startsWith(it) || cleaned == it.trim() }
        val matchesSubstring = GENERAL_KNOWLEDGE_SUBSTRINGS.any { cleaned.contains(it) }
        if (!matchesPrefix && !matchesSubstring) return null
        return AssistantFastPathMatch(
            tool = "delegate_to_cloud",
            stringArgs = mapOf("query" to rawText.trim()),
            reply = "",
        )
    }

    private fun routeStatusQuery(text: String): AssistantFastPathMatch? {
        val cleaned = text
            .replace(SMALL_TALK_PUNCT_REGEX, " ")
            .replace(MULTI_SPACE_REGEX, " ")
            .trim()
        if (cleaned.isBlank()) return null

        // Full car status / "как дела?" report (errors + all sensors).
        if (cleaned in SUMMARY_STATUS_PHRASES ||
            cleaned.contains("как дела у машин") ||
            cleaned.contains("как дела с машин") ||
            cleaned.contains("состояние машин") ||
            cleaned.contains("статус машин") ||
            cleaned.contains("что с машин") ||
            cleaned.contains("что по машин") ||
            cleaned.contains("что по датчик") ||
            cleaned.contains("сводка по машин") ||
            cleaned.contains("сводка по датчик") ||
            cleaned.contains("отчет по машин") ||
            cleaned.contains("отчет по датчик") ||
            cleaned.contains("проверь машин") ||
            cleaned.contains("проверь датчик") ||
            cleaned.contains("диагностик")
        ) {
            return statusMatch("summary")
        }

        // Skip action commands so "включи подогрев", "поставь температуру 22", etc. never hit status.
        if (STATUS_ACTION_BLOCKERS.any { cleaned.startsWith("$it ") || cleaned == it }) {
            return null
        }
        val hasQueryCue = STATUS_QUERY_CUES.any { cleaned.contains(it) }
        val isShortMetricPhrase = cleaned.split(' ').size <= 4

        // Alerts / errors
        if (cleaned.contains("ошибк") || cleaned.contains("предупрежден") || cleaned.contains("неисправн") || cleaned.contains("чек")) {
            if (hasQueryCue || isShortMetricPhrase || cleaned.contains("есть ли")) {
                return statusMatch("alerts")
            }
        }
        // Tire pressure / temperature
        if (cleaned.contains("шин") || cleaned.contains("колес") || cleaned.contains("давлен")) {
            if (cleaned.contains("температур") || cleaned.contains("градус") || cleaned.contains("нагрев")) {
                return statusMatch("tire_temp")
            }
            if (cleaned.contains("давлен") || cleaned.contains("бар") || cleaned.contains("атмосфер") || cleaned.contains("накач") || cleaned.contains("спущен")) {
                return statusMatch("tire_pressure")
            }
            if (hasQueryCue || isShortMetricPhrase) {
                return statusMatch("tires")
            }
        }
        // Temperatures
        if (cleaned.contains("температур") || cleaned.contains("сколько градусов") || cleaned.contains("как тепло") || cleaned.contains("как холодно") || cleaned.contains("какая погода за бортом")) {
            return when {
                cleaned.contains("улиц") || cleaned.contains("борт") || cleaned.contains("снаруж") -> statusMatch("outside_temp")
                cleaned.contains("салон") || cleaned.contains("внутр") || cleaned.contains("машин") -> statusMatch("inside_temp")
                cleaned.contains("двиг") || cleaned.contains("мотор") || cleaned.contains("антифриз") || cleaned.contains("охлажда") -> statusMatch("engine_temp")
                cleaned.contains("кпп") || cleaned.contains("коробк") || cleaned.contains("масл") || cleaned.contains("вариат") || cleaned.contains("трансмисс") -> statusMatch("gearbox_temp")
                else -> statusMatch("temperatures")
            }
        }
        if (cleaned.contains("за бортом") && (hasQueryCue || cleaned.contains("холодно") || cleaned.contains("тепло") || cleaned.contains("градус"))) {
            return statusMatch("outside_temp")
        }
        val isCurrentTripCue = cleaned.contains("поездк") ||
            cleaned.contains("в пути") ||
            cleaned.contains("еду") ||
            cleaned.contains("едем") ||
            cleaned.contains("за рулем")
        val isOverallCue = cleaned.contains("общ") ||
            cleaned.contains("за все время") ||
            cleaned.contains("за всё время") ||
            cleaned.contains("всего") ||
            cleaned.contains("за всю историю")
        val isCurrentConsumptionCue = cleaned.contains("текущ") ||
            cleaned.contains("мгновенн") ||
            cleaned.contains("моментальн") ||
            cleaned.contains("сейчас")

        // Fuel consumption (split current / trip / overall)
        if (cleaned.contains("расход")) {
            if (isCurrentConsumptionCue) {
                return statusMatch("current_consumption")
            }
            if (isOverallCue) {
                return statusMatch("overall_consumption")
            }
            if (isCurrentTripCue) {
                return statusMatch("trip_consumption")
            }
            if (hasQueryCue || isShortMetricPhrase) {
                return statusMatch("consumption")
            }
        }
        // Cruising range
        if (cleaned.contains("запас хода") || cleaned.contains("на сколько хватит") || cleaned.contains("сколько осталось проехать") || cleaned.contains("до заправки")) {
            return statusMatch("range")
        }
        // Fuel level
        if ((cleaned.contains("топлив") || cleaned.contains("бензин") || cleaned.contains("бак")) && (hasQueryCue || isShortMetricPhrase)) {
            return statusMatch("fuel")
        }
        // Battery voltage
        if ((cleaned.contains("акб") || cleaned.contains("аккумулятор") || cleaned.contains("напряжен") || cleaned.contains("вольт") || cleaned.contains("заряд аккум")) && (hasQueryCue || isShortMetricPhrase)) {
            return statusMatch("battery")
        }
        // Maintenance / TO
        if (cleaned.contains("до то") || cleaned.contains("до следующего то") || cleaned.contains("когда то") || cleaned.contains("обслуживан") || cleaned.contains("техобслуживан")) {
            return statusMatch("maintenance")
        }
        // Lifetime / overall stats and motor hours
        if (cleaned.contains("моточас") ||
            cleaned.contains("общие данные") ||
            cleaned.contains("общая статистика") ||
            ((cleaned.contains("общее время") || cleaned.contains("время работы")) && !isCurrentTripCue)
        ) {
            return statusMatch("total_stats")
        }
        // Current trip duration (separate from lifetime time/odometer)
        if (cleaned.contains("время поездк") ||
            cleaned.contains("длительность поездк") ||
            cleaned.contains("сколько едем") ||
            cleaned.contains("сколько еду") ||
            cleaned.contains("сколько я еду") ||
            cleaned.contains("время в пути") ||
            cleaned.contains("сколько в пути")
        ) {
            return statusMatch("trip_time")
        }
        // Trip distance vs lifetime odometer
        if ((cleaned.contains("пробег") || cleaned.contains("проехал") || cleaned.contains("километраж")) && isCurrentTripCue) {
            return statusMatch("trip")
        }
        if (cleaned.contains("пробег") || cleaned.contains("одометр") || cleaned.contains("километраж")) {
            if (isOverallCue || hasQueryCue || isShortMetricPhrase) {
                return statusMatch("odometer")
            }
        }
        // General lifetime cue
        if (cleaned.contains("за все время") || cleaned.contains("за всё время")) {
            return statusMatch("total_stats")
        }
        // Air quality
        if (cleaned.contains("качество воздуха") || cleaned.contains("pm25") || cleaned.contains("pm 2 5") || cleaned.contains("pm2 5") || cleaned.contains("пм25") || cleaned.contains("загазован") || cleaned.contains("воздух в салоне")) {
            return statusMatch("air_quality")
        }
        // Trip summary
        if (cleaned.contains("сводка поездк") ||
            cleaned.contains("итоги поездк") ||
            cleaned.contains("статистика поездк") ||
            cleaned.contains("сколько проехал") ||
            cleaned.contains("средняя скорость") ||
            cleaned.contains("текущая поездк") ||
            cleaned.contains("эта поездк") ||
            cleaned.contains("данная поездк")
        ) {
            return statusMatch("trip")
        }
        return null
    }

    private val SUMMARY_STATUS_PHRASES = setOf(
        "как дела",
        "ну как дела",
        "привет как дела",
        "а как дела",
        "как у нас дела",
        "как наши дела",
        "как дела у машины",
        "как дела в машине",
        "как дела с машиной",
        "как там машина",
        "как машина",
        "как себя чувствует машина",
        "все ли в порядке",
        "все ли в порядке с машиной",
        "все ок с машиной",
        "статус авто",
        "статус автомобиля",
        "состояние авто",
        "состояние автомобиля",
        "полный отчет",
        "общая сводка",
        "покажи датчики",
        "данные датчиков",
    )

    private val STATUS_QUERY_CUES = listOf(
        "какая", "какое", "какой", "какие", "сколько", "покажи", "скажи",
        "проверь", "выведи", "озвучь", "подскажи", "узнай", "есть", "что с", "что по",
    )

    private val STATUS_ACTION_BLOCKERS = listOf(
        "включи", "включить", "выключи", "выключить", "отключи", "отключить",
        "поставь", "установи", "сделай", "убавь", "прибавь", "подними", "опусти",
        "открой", "открыть", "закрой", "закрыть", "переключи", "очисти",
    )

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
        if (text in setOf(
                "пауза",
                "стоп музыка",
                "пауза музыка",
                "останови музыку",
                "выключи музыку",
                "выключить музыку",
                "поставь музыку на паузу",
                "музыку на паузу",
            )
        ) {
            return AssistantFastPathMatch("set_audio", stringArgs = mapOf("action" to "pause"), reply = "Пауза")
        }
        if (text in setOf(
                "играй",
                "продолжи",
                "продолжи музыку",
                "включи музыку",
                "включить музыку",
                "запусти музыку",
                "возобнови музыку",
                "верни музыку",
                "включи музыку пауза",
            )
        ) {
            return AssistantFastPathMatch("set_audio", stringArgs = mapOf("action" to "play"), reply = "Воспроизведение")
        }
        if (text in setOf("следующий трек", "дальше", "переключи трек", "след трек", "следующая песня")) {
            return AssistantFastPathMatch("set_audio", stringArgs = mapOf("action" to "next"), reply = "Следующий трек")
        }
        if (text in setOf("предыдущий трек", "предыдущая песня", "трек назад")) {
            return AssistantFastPathMatch("set_audio", stringArgs = mapOf("action" to "prev"), reply = "Предыдущий трек")
        }
        if (text in setOf("поставь лайк", "лайк", "мне нравится", "сними лайк", "убери лайк", "лайк поставь", "лайк сними", "нравится это")) {
            return AssistantFastPathMatch("set_audio", stringArgs = mapOf("action" to "like"), reply = "Лайк переключён")
        }
        if (text.contains("подголовник")) {
            val mode = when {
                text.contains("выкл") || text.contains("откл") -> "off"
                text.contains("ассистент") || text.contains("assist") -> "assist"
                text.contains("только") || text.contains("only") -> "only"
                else -> return null
            }
            val label = when (mode) {
                "only" -> "только подголовник"
                "assist" -> "ассистент"
                else -> "выкл"
            }
            return AssistantFastPathMatch("set_audio", stringArgs = mapOf("headrest" to mode), reply = "Динамик подголовника: $label")
        }
        if (text.contains("эквалайзер")) {
            val (mode, label) = when {
                text.contains("поп") || text.contains("pop") -> "pop" to "Поп"
                text.contains("рок") || text.contains("rock") -> "rock" to "Рок"
                text.contains("джаз") || text.contains("jazz") -> "jazz" to "Джаз"
                text.contains("классик") || text.contains("classic") -> "classic" to "Классика"
                text.contains("голос") || text.contains("voice") || text.contains("вокал") -> "voice" to "Голос"
                text.contains("свой") || text.contains("польз") || text.contains("custom") -> "custom" to "Свой"
                else -> return null
            }
            return AssistantFastPathMatch("set_audio", stringArgs = mapOf("eq_mode" to mode), reply = "Эквалайзер: $label")
        }
        if (text.contains("бас") || text.contains("низкие частоты") || text.contains("низы")) {
            val level = extractSignedLevel(text)?.takeIf { it in -7..7 } ?: return null
            return AssistantFastPathMatch("set_audio", intArgs = mapOf("eq_bass" to level), reply = "Бас: $level")
        }
        if (text.contains("средние частоты") || text.contains("середин")) {
            val level = extractSignedLevel(text)?.takeIf { it in -7..7 } ?: return null
            return AssistantFastPathMatch("set_audio", intArgs = mapOf("eq_middle" to level), reply = "Средние: $level")
        }
        if (text.contains("высокие частоты") || text.contains("требл") || text.contains("верхи")) {
            val level = extractSignedLevel(text)?.takeIf { it in -7..7 } ?: return null
            return AssistantFastPathMatch("set_audio", intArgs = mapOf("eq_treble" to level), reply = "Высокие: $level")
        }
        if (text.contains("баланс")) {
            val level = extractSignedLevel(text)?.takeIf { it in -7..7 } ?: return null
            return AssistantFastPathMatch("set_audio", intArgs = mapOf("balance" to level), reply = "Баланс: $level")
        }
        if (text.contains("фейдер")) {
            val level = extractSignedLevel(text)?.takeIf { it in -7..7 } ?: return null
            return AssistantFastPathMatch("set_audio", intArgs = mapOf("fader" to level), reply = "Фейдер: $level")
        }
        if (text.contains("скорост") && text.contains("громк")) {
            val level = when {
                text.contains("выкл") || text.contains("откл") -> 1
                text.contains("низк") -> 2
                text.contains("средн") -> 3
                text.contains("высок") -> 4
                else -> NUMBER_REGEX.find(text)?.groupValues?.getOrNull(1)?.toIntOrNull()?.takeIf { it in 1..4 } ?: return null
            }
            return AssistantFastPathMatch("set_audio", intArgs = mapOf("volume_speed" to level), reply = "Громкость по скорости: $level")
        }
        if (text.contains("звук клавиш") || text.contains("громкость клавиш") || text.contains("звук кнопок")) {
            val level = when {
                text.contains("выкл") || text.contains("откл") -> 0
                text.contains("низк") -> 1
                text.contains("средн") -> 2
                text.contains("высок") -> 3
                else -> NUMBER_REGEX.find(text)?.groupValues?.getOrNull(1)?.toIntOrNull()?.takeIf { it in 0..3 } ?: return null
            }
            return AssistantFastPathMatch("set_audio", intArgs = mapOf("key_tone" to level), reply = "Звук клавиш: $level")
        }
        if (text.contains("громкость парктроник") || (text.contains("парктроник") && (text.contains("тише") || text.contains("громче") || text.contains("низк") || text.contains("средн") || text.contains("высок")))) {
            val level = when {
                text.contains("низк") || text.contains("тише") -> 1
                text.contains("средн") -> 2
                text.contains("высок") || text.contains("громче") -> 3
                else -> NUMBER_REGEX.find(text)?.groupValues?.getOrNull(1)?.toIntOrNull()?.takeIf { it in 1..3 } ?: return null
            }
            return AssistantFastPathMatch("set_audio", intArgs = mapOf("radar_volume" to level), reply = "Громкость парктроника: $level")
        }
        if (text.contains("радио") || text.contains("radio") || text in setOf("переключи на fm", "переключи на am", "fm вкл", "am вкл")) {
            val band = when {
                Regex("\\b(fm|фм)\\b").containsMatchIn(text) -> "fm"
                Regex("\\b(am|ам)\\b").containsMatchIn(text) -> "am"
                else -> null
            }
            if (band != null) {
                return AssistantFastPathMatch(
                    "set_audio",
                    stringArgs = mapOf("radio_band" to band),
                    reply = "Радио: ${band.uppercase()}",
                )
            }
            if (text in RADIO_OPEN_PHRASES) {
                return AssistantFastPathMatch(
                    tool = "open_app",
                    stringArgs = mapOf("query" to "радио"),
                    reply = "Открываю радио",
                )
            }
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
        if (text.contains("аварийн") && (text.contains("сохран") || text.contains("запис")) || text.contains("sos сохран")) {
            return AssistantFastPathMatch("open_camera", stringArgs = mapOf("action" to "rec_sos"), reply = "Сохраняю аварийную запись")
        }
        if (text.contains("регистратор")) {
            val action = when {
                text.contains("выкл") || text.contains("откл") || text.contains("останов") -> "rec_off"
                text.contains("вкл") || text.contains("начн") || text.contains("запуст") -> "rec_on"
                else -> return null
            }
            return AssistantFastPathMatch(
                "open_camera",
                stringArgs = mapOf("action" to action),
                reply = if (action == "rec_on") "Включаю регистратор" else "Выключаю регистратор",
            )
        }
        if (text.contains("все камер") && (text.contains("закр") || text.contains("убер") || text.contains("скрой") || text.contains("выкл"))) {
            return AssistantFastPathMatch("open_camera", stringArgs = mapOf("action" to "close_all"), reply = "Закрываю окна камер")
        }
        if ((text.contains("штатн") && (text.contains("avm") || text.contains("кругов") || text.contains("360")))) {
            val action = when {
                text.contains("выкл") || text.contains("откл") || text.contains("удерж") || text.contains("держи") -> "avm_hold"
                text.contains("вкл") || text.contains("верн") || text.contains("отпуст") -> "avm_release"
                else -> return null
            }
            return AssistantFastPathMatch(
                "open_camera",
                stringArgs = mapOf("action" to action),
                reply = if (action == "avm_hold") "Отключаю штатный AVM" else "Возвращаю штатный AVM",
            )
        }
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
        if (text.contains("ac max") || text.contains("ас макс") || text.contains("максимальный кондиционер") || text.contains("максимальное охлаждение")) {
            val finalState = state ?: "on"
            return AssistantFastPathMatch(
                tool = "set_climate",
                stringArgs = mapOf("ac_max" to finalState),
                reply = if (finalState == "off") "AC MAX выключен" else "AC MAX включён",
            )
        }
        if (text.contains("автоклимат") || (text.contains("авто") && text.contains("климат"))) {
            val finalState = state ?: "on"
            return AssistantFastPathMatch(
                tool = "set_climate",
                stringArgs = mapOf("auto" to finalState),
                reply = if (finalState == "off") "Авто-климат выключен" else "Авто-климат включён",
            )
        }
        if (text.contains("рециркул") || text.contains("циркуляц") || text.contains("внутренний воздух") || text.contains("наружный воздух")) {
            val recircState = when {
                text.contains("наружн") || text.contains("улиц") -> "off"
                text.contains("внутрен") -> "on"
                state != null -> state
                else -> "on"
            }
            return AssistantFastPathMatch(
                tool = "set_climate",
                stringArgs = mapOf("recirc" to recircState),
                reply = if (recircState == "off") "Рециркуляция выключена" else "Рециркуляция включена",
            )
        }
        if (text.contains("синхрониз") && (text.contains("климат") || text.contains("темпер") || state != null)) {
            val finalState = state ?: "on"
            return AssistantFastPathMatch(
                tool = "set_climate",
                stringArgs = mapOf("sync" to finalState),
                reply = if (finalState == "off") "Синхронизация выключена" else "Синхронизация включена",
            )
        }
        if (text.contains("лобов") && (text.contains("обдув") || text.contains("размороз") || text.contains("проду"))) {
            val finalState = state ?: "on"
            return AssistantFastPathMatch(
                tool = "set_climate",
                stringArgs = mapOf("front_defrost" to finalState),
                reply = if (finalState == "off") "Обдув лобового выключен" else "Обдув лобового включён",
            )
        }
        if (text.contains("лобов") && (text.contains("обогрев") || text.contains("подогрев") || text.contains("прогре"))) {
            val finalState = state ?: "on"
            return AssistantFastPathMatch(
                tool = "set_climate",
                stringArgs = mapOf("windscreen_heat" to finalState),
                reply = if (finalState == "off") "Обогрев лобового выключен" else "Обогрев лобового включён",
            )
        }
        if (text.contains("задн") && (text.contains("обогрев") || text.contains("подогрев") || text.contains("прогре") || text.contains("размороз")) && !text.contains("сиден")) {
            val finalState = state ?: "on"
            return AssistantFastPathMatch(
                tool = "set_climate",
                stringArgs = mapOf("rear_defrost" to finalState),
                reply = if (finalState == "off") "Обогрев заднего стекла выключен" else "Обогрев заднего стекла включён",
            )
        }
        if (text.contains("иониз") || text.contains("очистк") && text.contains("воздух") || text.contains("очисти воздух")) {
            val finalState = state ?: "on"
            return AssistantFastPathMatch(
                tool = "set_climate",
                stringArgs = mapOf("aqs" to finalState),
                reply = if (finalState == "off") "Ионизация выключена" else "Ионизация включена",
            )
        }
        if (text.contains("авто") && text.contains("вентил") || text.contains("автопроветрив")) {
            val finalState = state ?: "on"
            return AssistantFastPathMatch(
                tool = "set_climate",
                stringArgs = mapOf("auto_ventilation" to finalState),
                reply = if (finalState == "off") "Авто-вентиляция выключена" else "Авто-вентиляция включена",
            )
        }
        if (text.contains("перв") && (text.contains("обдув") || text.contains("продув"))) {
            val finalState = state ?: "on"
            return AssistantFastPathMatch(
                tool = "set_climate",
                stringArgs = mapOf("first_blowing" to finalState),
                reply = if (finalState == "off") "Первое обдувание выключено" else "Первое обдувание включено",
            )
        }
        if (text.contains("снижен") && (text.contains("обдув") || text.contains("вентил")) || (text.contains("обдув") && text.contains("звонк"))) {
            val finalState = state ?: "on"
            return AssistantFastPathMatch(
                tool = "set_climate",
                stringArgs = mapOf("bt_reduce_fan" to finalState),
                reply = if (finalState == "off") "Снижение обдува при звонке выкл" else "Снижение обдува при звонке вкл",
            )
        }
        if (text.contains("режим") && text.contains("климат")) {
            val (mode, label) = when {
                text.contains("эко") || text.contains("eco") -> "eco" to "Эко"
                text.contains("комфорт") || text.contains("comfort") -> "comfort" to "Комфорт"
                text.contains("сильн") || text.contains("мощн") || text.contains("турбо") || text.contains("strong") -> "strong" to "Сильный"
                else -> return null
            }
            return AssistantFastPathMatch(
                tool = "set_climate",
                stringArgs = mapOf("custom_mode" to mode),
                reply = "Режим климата: $label",
            )
        }
        if (text.contains("вентил") || (text.contains("обдув") && !text.contains("лобов"))) {
            val speed = NUMBER_REGEX.find(text)?.groupValues?.getOrNull(1)?.toIntOrNull()
            if (speed != null && speed in 1..8) {
                return AssistantFastPathMatch(
                    tool = "set_climate",
                    intArgs = mapOf("fan_speed" to speed),
                    reply = "Скорость обдува: $speed",
                )
            }
            val hasFace = text.contains("лиц")
            val hasFoot = text.contains("ног")
            val hasGlass = text.contains("стекл") || text.contains("лобов")
            val (dir, label) = when {
                hasGlass && hasFoot -> "defrost_foot" to "на лобовое и в ноги"
                hasFace && hasFoot -> "face_foot" to "в лицо и ноги"
                hasFace -> "face" to "в лицо"
                hasFoot -> "foot" to "в ноги"
                hasGlass -> "defrost" to "на лобовое"
                else -> null to null
            }
            if (dir != null && label != null) {
                return AssistantFastPathMatch(
                    tool = "set_climate",
                    stringArgs = mapOf("fan_dir" to dir),
                    reply = "Обдув $label",
                )
            }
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

    private fun routeAdas(text: String): AssistantFastPathMatch? {
        val state = when {
            text.contains("выкл") || text.contains("откл") -> "off"
            text.contains("вкл") -> "on"
            else -> null
        }
        if (text.contains("парктроник") || text.contains("датчик") && text.contains("парковк")) {
            val finalState = state ?: return null
            return AssistantFastPathMatch("set_adas", stringArgs = mapOf("target" to "parking_radar", "state" to finalState), reply = if (finalState == "off") "Парктроник выключен" else "Парктроник включён")
        }
        if (text.contains("автохолд") || text.contains("auto hold") || text.contains("автоудержан")) {
            val finalState = state ?: return null
            return AssistantFastPathMatch("set_adas", stringArgs = mapOf("target" to "avh", "state" to finalState), reply = if (finalState == "off") "Auto Hold выключен" else "Auto Hold включён")
        }
        if (text.contains("спуск") && text.contains("гор") || Regex("\\bhdc\\b").containsMatchIn(text)) {
            val finalState = state ?: return null
            return AssistantFastPathMatch("set_adas", stringArgs = mapOf("target" to "hdc", "state" to finalState), reply = if (finalState == "off") "HDC выключен" else "HDC включён")
        }
        if (Regex("\\besp\\b|\\besc\\b").containsMatchIn(text) || text.contains("стабилизац")) {
            val escOffState = when (state) {
                "off" -> "on" // "отключи ESP" -> ESC_OFF = on
                "on" -> "off" // "включи ESP" -> ESC_OFF = off
                else -> return null
            }
            return AssistantFastPathMatch("set_adas", stringArgs = mapOf("target" to "esc_off", "state" to escOffState), reply = if (escOffState == "on") "ESP отключена" else "ESP включена")
        }
        val hasCruiseWord = text.contains("круиз") || text.contains("cruise")
        if (hasCruiseWord && (text.contains("умн") || text.contains("смарт") || text.contains("smart"))) {
            val finalState = state ?: return null
            return AssistantFastPathMatch(
                "set_adas",
                stringArgs = mapOf("target" to "smart_cruise", "state" to finalState),
                reply = if (finalState == "off") "Умный круиз выключен" else "Включаю умный круиз",
            )
        }
        if (Regex("\\bngp\\b|\\btja\\b|\\bica\\b").containsMatchIn(text) || text.contains("интеллектуальный круиз")) {
            val finalState = state ?: return null
            return AssistantFastPathMatch("set_adas", stringArgs = mapOf("target" to "ngp", "state" to finalState), reply = if (finalState == "off") "NGP выключен" else "NGP включён")
        }
        if (hasCruiseWord || ACC_ABBREV_REGEX.containsMatchIn(text)) {
            val finalState = state ?: return null
            return AssistantFastPathMatch(
                "set_adas",
                stringArgs = mapOf("target" to "cruise", "state" to finalState),
                reply = if (finalState == "off") "Круиз-контроль выключен" else "Включаю круиз-контроль",
            )
        }
        if (text.contains("слепы") && text.contains("зон") || Regex("\\bbsd\\b").containsMatchIn(text)) {
            val finalState = state ?: return null
            return AssistantFastPathMatch("set_adas", stringArgs = mapOf("target" to "bsd", "state" to finalState), reply = if (finalState == "off") "BSD выключен" else "BSD включён")
        }
        if (Regex("\\bdow\\b").containsMatchIn(text) || (text.contains("предупрежд") && text.contains("двер"))) {
            val finalState = state ?: return null
            return AssistantFastPathMatch("set_adas", stringArgs = mapOf("target" to "dow", "state" to finalState), reply = if (finalState == "off") "DOW выключен" else "DOW включён")
        }
        if (Regex("\\bhma\\b").containsMatchIn(text) || text.contains("адаптивный дальний") || text.contains("умный дальний")) {
            val finalState = state ?: return null
            return AssistantFastPathMatch("set_adas", stringArgs = mapOf("target" to "hma", "state" to finalState), reply = if (finalState == "off") "Автодальний выключен" else "Автодальний включён")
        }
        if (Regex("\\baeb\\b").containsMatchIn(text) || text.contains("автоторможен")) {
            val finalState = state ?: return null
            return AssistantFastPathMatch("set_adas", stringArgs = mapOf("target" to "aeb", "state" to finalState), reply = if (finalState == "off") "AEB выключен" else "AEB включён")
        }
        if (text.contains("контроль дистанц") || text.contains("предупреждение о дистанц")) {
            val finalState = state ?: return null
            return AssistantFastPathMatch("set_adas", stringArgs = mapOf("target" to "distance_warning", "state" to finalState), reply = if (finalState == "off") "Контроль дистанции выкл" else "Контроль дистанции вкл")
        }
        if (Regex("\\bfcw\\b").containsMatchIn(text) || text.contains("столкновен")) {
            val sens = when {
                text.contains("далек") -> "far"
                text.contains("стандарт") || text.contains("средн") -> "standard"
                text.contains("близк") -> "near"
                else -> null
            }
            if (sens != null) {
                val label = when (sens) {
                    "far" -> "далеко"
                    "near" -> "близко"
                    else -> "стандарт"
                }
                return AssistantFastPathMatch("set_adas", stringArgs = mapOf("target" to "fcw_sensitivity", "state" to sens), reply = "Чувствительность FCW: $label")
            }
            val finalState = state ?: return null
            return AssistantFastPathMatch("set_adas", stringArgs = mapOf("target" to "fcw", "state" to finalState), reply = if (finalState == "off") "FCW выключен" else "FCW включён")
        }
        if (Regex("\\bldw\\b").containsMatchIn(text) && text.contains("чувств") || (Regex("\\bldw\\b").containsMatchIn(text) && (text.contains("высок") || text.contains("низк")))) {
            val sens = when {
                text.contains("высок") -> "high"
                text.contains("низк") -> "low"
                else -> return null
            }
            return AssistantFastPathMatch("set_adas", stringArgs = mapOf("target" to "ldw_sensitivity", "state" to sens), reply = if (sens == "high") "Чувствительность LDW: высокая" else "Чувствительность LDW: низкая")
        }
        if (Regex("\\bldw\\b").containsMatchIn(text) || text.contains("выход") && text.contains("полос")) {
            val finalState = state ?: return null
            return AssistantFastPathMatch("set_adas", stringArgs = mapOf("target" to "ldw", "state" to finalState), reply = if (finalState == "off") "LDW выключен" else "LDW включён")
        }
        if (text.contains("удержан") && text.contains("полос") || Regex("\\blka\\b").containsMatchIn(text)) {
            val lasState = when {
                text.contains("выкл") || text.contains("откл") -> "off"
                text.contains("ldw") -> "ldw"
                else -> "lka"
            }
            return AssistantFastPathMatch(
                "set_adas",
                stringArgs = mapOf("target" to "las_mode", "state" to lasState),
                reply = when (lasState) {
                    "off" -> "Удержание в полосе выкл"
                    "ldw" -> "Режим полосы: LDW"
                    else -> "Удержание в полосе: LKA"
                },
            )
        }
        return null
    }

    private fun routeBodySimple(text: String): AssistantFastPathMatch? {
        val state = when {
            text.contains("выкл") || text.contains("откл") -> "off"
            text.contains("вкл") -> "on"
            else -> null
        }
        if (text.contains("багаж")) {
            return AssistantFastPathMatch(
                tool = "set_body",
                stringArgs = mapOf("target" to "trunk", "state" to "open_close"),
                reply = "Команда багажнику отправлена",
            )
        }
        if (text.contains("автосклад") && text.contains("зеркал")) {
            val finalState = state ?: "on"
            return AssistantFastPathMatch(
                tool = "set_body",
                stringArgs = mapOf("target" to "mirror_autofold", "state" to finalState),
                reply = if (finalState == "off") "Автоскладывание зеркал выкл" else "Автоскладывание зеркал вкл",
            )
        }
        if (text.contains("зеркал")) {
            val mirrorState = when {
                text.contains("разлож") || text.contains("откр") -> "unfold"
                text.contains("слож") || text.contains("закр") -> "fold"
                else -> "toggle"
            }
            return AssistantFastPathMatch(
                tool = "set_body",
                stringArgs = mapOf("target" to "mirrors", "state" to mirrorState),
                reply = when (mirrorState) {
                    "fold" -> "Складываю зеркала"
                    "unfold" -> "Раскладываю зеркала"
                    else -> "Переключаю зеркала"
                },
            )
        }
        if (text.contains("задн") && (text.contains("птф") || text.contains("противотуман"))) {
            val finalState = state ?: "on"
            return AssistantFastPathMatch(
                tool = "set_body",
                stringArgs = mapOf("target" to "rear_fog", "state" to finalState),
                reply = if (finalState == "off") "Задняя ПТФ выключена" else "Задняя ПТФ включена",
            )
        }
        if (text.contains("корректор") && text.contains("фар") || text.contains("высота ближн")) {
            val level = NUMBER_REGEX.find(text)?.groupValues?.getOrNull(1)?.toIntOrNull()?.takeIf { it in 1..4 } ?: return null
            return AssistantFastPathMatch(
                tool = "set_body",
                stringArgs = mapOf("target" to "low_beam_height"),
                intArgs = mapOf("level" to level),
                reply = "Корректор фар: $level",
            )
        }
        if (text.contains("сопровожден") || text.contains("follow me home")) {
            val fmh = when {
                text.contains("выкл") || text.contains("откл") -> "off"
                text.contains("60") || text.contains("минут") -> "60s"
                text.contains("30") || text.contains("полмин") -> "30s"
                else -> return null
            }
            return AssistantFastPathMatch(
                tool = "set_body",
                stringArgs = mapOf("target" to "follow_me_home", "state" to fmh),
                reply = when (fmh) {
                    "30s" -> "Сопровождение домой: 30 сек"
                    "60s" -> "Сопровождение домой: 60 сек"
                    else -> "Сопровождение домой выкл"
                },
            )
        }
        if (text.contains("поворотник") && (text.contains("миган") || text.contains("вспыш"))) {
            val count = when {
                text.contains("3") || text.contains("три") -> 3
                text.contains("5") || text.contains("пят") -> 5
                text.contains("7") || text.contains("сем") -> 7
                else -> return null
            }
            return AssistantFastPathMatch(
                tool = "set_body",
                stringArgs = mapOf("target" to "turn_flashes"),
                intArgs = mapOf("level" to count),
                reply = "Поворотник: $count миганий",
            )
        }
        if (text.contains("фар") || text.contains("габарит") || text.contains("ближн")) {
            val mode = when {
                text.contains("авто") -> "auto"
                text.contains("габарит") -> "park"
                text.contains("ближн") -> "low"
                text.contains("выкл") || text.contains("откл") -> "off"
                else -> return null
            }
            val label = when (mode) {
                "auto" -> "авто"
                "park" -> "габариты"
                "low" -> "ближний"
                else -> "выкл"
            }
            return AssistantFastPathMatch(
                tool = "set_body",
                stringArgs = mapOf("target" to "light_control", "state" to mode),
                reply = "Режим фар: $label",
            )
        }
        if (text.contains("беспроводн") && text.contains("зарядк")) {
            val finalState = state ?: "on"
            return AssistantFastPathMatch(
                tool = "set_body",
                stringArgs = mapOf("target" to "wireless_charging", "state" to finalState),
                reply = if (finalState == "off") "Беспроводная зарядка выкл" else "Беспроводная зарядка вкл",
            )
        }
        if (text.contains("автозапир")) {
            val finalState = state ?: "on"
            return AssistantFastPathMatch(
                tool = "set_body",
                stringArgs = mapOf("target" to "door_autolock", "state" to finalState),
                reply = if (finalState == "off") "Автозапирание выкл" else "Автозапирание вкл",
            )
        }
        if (text.contains("автоотпир")) {
            val finalState = state ?: "on"
            return AssistantFastPathMatch(
                tool = "set_body",
                stringArgs = mapOf("target" to "door_autounlock", "state" to finalState),
                reply = if (finalState == "off") "Автоотпирание выкл" else "Автоотпирание вкл",
            )
        }
        if (text.contains("разблокир") && (text.contains("водит") || text.contains("все двер"))) {
            val mode = if (text.contains("все")) "all" else "driver"
            return AssistantFastPathMatch(
                tool = "set_body",
                stringArgs = mapOf("target" to "unlock_mode", "state" to mode),
                reply = if (mode == "driver") "Разблокировка: только водительская" else "Разблокировка: все двери",
            )
        }
        if (text.contains("обратн") && text.contains("запир") || text.contains("подтвержд") && text.contains("запир")) {
            val mode = when {
                text.contains("свет") && (text.contains("звук") || text.contains("сигнал")) -> "light_horn"
                text.contains("звук") || text.contains("сигнал") -> "horn"
                text.contains("свет") -> "light"
                else -> return null
            }
            val label = when (mode) {
                "light_horn" -> "свет и звук"
                "horn" -> "звук"
                else -> "свет"
            }
            return AssistantFastPathMatch(
                tool = "set_body",
                stringArgs = mapOf("target" to "lock_feedback", "state" to mode),
                reply = "Подтверждение запирания: $label",
            )
        }
        if (text.contains("дворник") && text.contains("сервис")) {
            val finalState = state ?: "on"
            return AssistantFastPathMatch(
                tool = "set_body",
                stringArgs = mapOf("target" to "wiper_maintenance", "state" to finalState),
                reply = if (finalState == "off") "Сервисный режим дворников выкл" else "Сервисный режим дворников вкл",
            )
        }
        if (text.contains("дворник") && text.contains("задн")) {
            val finalState = state ?: "on"
            return AssistantFastPathMatch(
                tool = "set_body",
                stringArgs = mapOf("target" to "rear_wiper", "state" to finalState),
                reply = if (finalState == "off") "Задний дворник выкл" else "Задний дворник вкл",
            )
        }
        if (text.contains("дворник") && text.contains("чувств")) {
            val level = NUMBER_REGEX.find(text)?.groupValues?.getOrNull(1)?.toIntOrNull()?.takeIf { it in 1..4 } ?: return null
            return AssistantFastPathMatch(
                tool = "set_body",
                stringArgs = mapOf("target" to "wiper_sensitivity"),
                intArgs = mapOf("level" to level),
                reply = "Чувствительность дворников: $level",
            )
        }
        if (text.contains("режим") && text.contains("мойк")) {
            val finalState = state ?: "on"
            return AssistantFastPathMatch(
                tool = "set_body",
                stringArgs = mapOf("target" to "car_wash_mode", "state" to finalState),
                reply = if (finalState == "off") "Режим мойки выкл" else "Режим мойки вкл",
            )
        }
        return null
    }

    private fun routeDisplay(text: String): AssistantFastPathMatch? {
        val state = when {
            text.contains("выкл") || text.contains("откл") -> "off"
            text.contains("вкл") -> "on"
            else -> null
        }
        if (text in setOf("выключи экран", "выключить экран", "погаси экран")) {
            return AssistantFastPathMatch("set_display", boolArgs = mapOf("screen_off" to true), reply = "Выключаю экран")
        }
        if (text.contains("темн") && text.contains("тем")) {
            return AssistantFastPathMatch("set_display", stringArgs = mapOf("theme" to "dark"), reply = "Тёмная тема")
        }
        if (text.contains("светл") && text.contains("тем")) {
            return AssistantFastPathMatch("set_display", stringArgs = mapOf("theme" to "light"), reply = "Светлая тема")
        }
        if ((text.contains("авто") && text.contains("тем"))) {
            return AssistantFastPathMatch("set_display", stringArgs = mapOf("theme" to "auto"), reply = "Автоматическая тема")
        }
        if (text.contains("hud") || text.contains("проекц")) {
            if (text.contains("автоярк")) {
                val finalState = state ?: "on"
                return AssistantFastPathMatch("set_display", stringArgs = mapOf("hud_auto_brightness" to finalState), reply = if (finalState == "off") "Автояркость HUD выкл" else "Автояркость HUD вкл")
            }
            if (text.contains("высот") || text.contains("выше") || text.contains("ниже")) {
                val level = NUMBER_REGEX.find(text)?.groupValues?.getOrNull(1)?.toIntOrNull()?.takeIf { it in 1..10 } ?: return null
                return AssistantFastPathMatch("set_display", intArgs = mapOf("hud_height" to level), reply = "Высота HUD: $level")
            }
            if (text.contains("ярк")) {
                val level = NUMBER_REGEX.find(text)?.groupValues?.getOrNull(1)?.toIntOrNull()?.takeIf { it in 1..10 } ?: return null
                return AssistantFastPathMatch("set_display", intArgs = mapOf("hud_brightness" to level), reply = "Яркость HUD: $level")
            }
            if (text.contains("снег") || text.contains("снеж") || text.contains("зимн")) {
                return AssistantFastPathMatch("set_display", stringArgs = mapOf("hud_mode" to "snow"), reply = "Режим HUD: снег")
            }
            if (text.contains("стандарт") || text.contains("обычн")) {
                return AssistantFastPathMatch("set_display", stringArgs = mapOf("hud_mode" to "standard"), reply = "Режим HUD: стандарт")
            }
            if (state != null) {
                return AssistantFastPathMatch("set_display", stringArgs = mapOf("hud_power" to state), reply = if (state == "off") "HUD выключен" else "HUD включён")
            }
        }
        if (text.contains("приборк") || text.contains("приборной") || text.contains("icm")) {
            if (text.contains("авто")) {
                return AssistantFastPathMatch("set_display", stringArgs = mapOf("icm_brightness_mode" to "auto"), reply = "Яркость приборки: авто")
            }
            if (text.contains("ручн")) {
                return AssistantFastPathMatch("set_display", stringArgs = mapOf("icm_brightness_mode" to "manual"), reply = "Яркость приборки: ручная")
            }
            val level = NUMBER_REGEX.find(text)?.groupValues?.getOrNull(1)?.toIntOrNull()?.takeIf { it in 1..10 } ?: return null
            return AssistantFastPathMatch("set_display", intArgs = mapOf("icm_brightness" to level), reply = "Яркость приборки: $level")
        }
        if (text.contains("автоярк")) {
            val finalState = state ?: "on"
            return AssistantFastPathMatch(
                "set_display",
                stringArgs = mapOf("auto_brightness" to finalState),
                reply = if (finalState == "off") "Автояркость экрана выкл" else "Автояркость экрана вкл",
            )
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
        if (text.contains("eps") || (text.contains("рул") && (text.contains("режим") || text.contains("легк") || text.contains("тяжел")))) {
            val (epsMode, label) = when {
                text.contains("спорт") || text.contains("тяжел") || text.contains("spt") -> "sport" to "Спорт"
                text.contains("эко") || text.contains("легк") || text.contains("eco") -> "eco" to "Эко"
                text.contains("комфорт") || text.contains("нормал") -> "comfort" to "Комфорт"
                else -> return null
            }
            return AssistantFastPathMatch(
                tool = "set_drive_mode",
                stringArgs = mapOf("eps_mode" to epsMode),
                reply = "Режим руля: $label",
            )
        }
        if (!text.contains("режим")) return null
        if (text.contains("фар") || text.contains("климат") || text.contains("мойк") || text.contains("дворник") ||
            text.contains("hud") || text.contains("проекц") || text.contains("полос") || text.contains("разблокир")
        ) {
            return null
        }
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

    private fun extractSignedLevel(text: String): Int? {
        val signedMatch = Regex("(?:минус\\s+|-)(\\d{1,2})\\b").find(text)
        if (signedMatch != null) {
            return signedMatch.groupValues[1].toIntOrNull()?.let { -it }
        }
        val plusMatch = Regex("(?:плюс\\s+|\\+)?(\\d{1,2})\\b").find(text)
        return plusMatch?.groupValues?.getOrNull(1)?.toIntOrNull()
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
