package vad.dashing.tbox.assistant

/**
 * Expands compact UI units, vehicle status abbreviations, and numeric values into natural spoken
 * words for offline TTS (`Supertonic 3`), keeping the displayed UI text concise.
 *
 * Russian/English unit nouns are first inflected for the preceding number while it is still in
 * digit form, then numeric values are spelled out as words so compact multilingual TTS backends
 * do not skip or rush digits.
 */
internal object AssistantSpeechNormalizer {

    private val CYRILLIC_REGEX = Regex("[А-Яа-яЁё]")
    private val LATIN_REGEX = Regex("[A-Za-z]")

    private const val NUM = """([−-]?\d+(?:[.,]\d+)?)"""
    private const val NOT_LETTER = """(?![\p{L}])"""
    private const val NOT_LETTER_BEFORE = """(?<![\p{L}])"""
    // Consumes an abbreviation dot only when it is NOT acting as a sentence terminator.
    private const val OPT_ABBR_DOT = """(?:\.(?!\s*(?:$|[А-ЯЁA-Z])))?"""

    fun detectLanguage(text: String, defaultLang: String = "ru"): String = when {
        CYRILLIC_REGEX.containsMatchIn(text) -> "ru"
        LATIN_REGEX.containsMatchIn(text) -> "en"
        else -> defaultLang
    }

    private data class PluralForms(
        val one: String,
        val few: String,
        val many: String,
    ) {
        fun forRuNumber(rawNum: String): String {
            val normalized = rawNum.replace('−', '-').replace(',', '.')
            if (normalized.contains('.')) return few
            val absVal = normalized.trimStart('-').toLongOrNull() ?: return many
            val mod100 = absVal % 100L
            val mod10 = absVal % 10L
            return when {
                mod100 in 11L..19L -> many
                mod10 == 1L -> one
                mod10 in 2L..4L -> few
                else -> many
            }
        }

        fun forEnNumber(rawNum: String): String {
            val normalized = rawNum.replace('−', '-').replace(',', '.')
            val absVal = normalized.trimStart('-').toDoubleOrNull() ?: return many
            return if (absVal == 1.0) one else many
        }
    }

    private data class UnitRule(
        val regex: Regex,
        val ru: PluralForms,
        val en: PluralForms,
    )

    private fun ciRegex(pattern: String): Regex = Regex("(?iu)$pattern")

    // Separators & compact vehicle status patterns.
    private val LINE_BREAK_REGEX = Regex("""\s*\r?\n\s*""")
    private val BULLET_SEP_REGEX = Regex("""\s*[·•]\s*""")
    private val TIRE_PAIR_REGEX = Regex("""$NUM\s*/\s*$NUM\s*(°[CСF]?|[℃℉])""")
    private val PAREN_BAR_REGEX = ciRegex("""\(\s*бар\s*\)""")
    private val PAREN_L100_REGEX = ciRegex("""\(\s*л\s*/\s*100(?:\s*км)?\s*\)""")
    private val PAREN_BAR_EN_REGEX = ciRegex("""\(\s*bar\s*\)""")
    private val PAREN_L100_EN_REGEX = ciRegex("""\(\s*l\s*/\s*100(?:\s*km)?\s*\)""")

    // Vehicle abbreviations (RU).
    private val PM25_REGEX = ciRegex("""(?<![\p{L}\d])PM\s*2[.,]5(?![\p{L}\d])""")
    private val MISSING_DASH_RU_REGEX = ciRegex("""(салон|улица)\s*[—–-](?=\s|$|[,.;:/])""")
    private val DOOR_POS_RU_REGEX = Regex("""(?u)${NOT_LETTER_BEFORE}([Дд]верь)\s+(ПЛ|ПП|ЗЛ|ЗП)$NOT_LETTER""")
    private val BELT_POS_RU_REGEX = Regex("""(?u)${NOT_LETTER_BEFORE}([Рр]емень)\s+(ПЛ|ПП|ЗЛ|ЗП|ЗЦ)$NOT_LETTER""")
    private val POS_RU_REGEX = Regex("""${NOT_LETTER_BEFORE}(ПЛ|ПП|ЗЛ|ЗП|ЗЦ)$NOT_LETTER""")
    private val TEMP_ABBR_RU_REGEX = ciRegex("""${NOT_LETTER_BEFORE}темп(?:\.|(?![\p{L}]))(:)?""")
    private val ENGINE_ABBR_RU_REGEX = ciRegex("""${NOT_LETTER_BEFORE}двиг\.""")
    private val AVG_ABBR_RU_REGEX = ciRegex("""${NOT_LETTER_BEFORE}ср\.""")
    private val AKB_RU_REGEX = Regex("""${NOT_LETTER_BEFORE}АКБ$NOT_LETTER""")
    private val KPP_RU_REGEX = Regex("""${NOT_LETTER_BEFORE}КПП$NOT_LETTER""")
    private val DO_TO_RU_REGEX = Regex("""(?u)${NOT_LETTER_BEFORE}([Дд]о|[Пп]осле|[Дд]ля)\s+ТО$NOT_LETTER""")
    private val TO_RU_REGEX = Regex("""${NOT_LETTER_BEFORE}ТО$NOT_LETTER""")
    private val ON_RU_REGEX = ciRegex("""${NOT_LETTER_BEFORE}вкл\.?$NOT_LETTER""")
    private val OFF_RU_REGEX = ciRegex("""${NOT_LETTER_BEFORE}выкл\.?$NOT_LETTER""")
    private val BAR_CELSIUS_REGEX = ciRegex("""бар\s*/\s*°[CС]|бар\s*/\s*℃""")
    private val BAR_CELSIUS_EN_REGEX = ciRegex("""bar\s*/\s*°C|bar\s*/\s*℃""")

    // Compound & single numeric units (ordered from longest / most specific to shortest).
    private val NUMERIC_UNIT_RULES: List<UnitRule> = listOf(
        // Fuel consumption
        UnitRule(
            Regex("""$NUM\s*[лl]\s*/\s*100(?:\s*(?:км|km))?$NOT_LETTER""", RegexOption.IGNORE_CASE),
            PluralForms("литр на сто километров", "литра на сто километров", "литров на сто километров"),
            PluralForms("liter per hundred kilometers", "liters per hundred kilometers", "liters per hundred kilometers"),
        ),
        // Speed
        UnitRule(
            Regex("""$NUM\s*(?:км\s*/\s*ч|km\s*/\s*h|kmh)$NOT_LETTER""", RegexOption.IGNORE_CASE),
            PluralForms("километр в час", "километра в час", "километров в час"),
            PluralForms("kilometer per hour", "kilometers per hour", "kilometers per hour"),
        ),
        UnitRule(
            Regex("""$NUM\s*mph$NOT_LETTER""", RegexOption.IGNORE_CASE),
            PluralForms("миля в час", "мили в час", "миль в час"),
            PluralForms("mile per hour", "miles per hour", "miles per hour"),
        ),
        UnitRule(
            Regex("""$NUM\s*(?:м\s*/\s*с|m\s*/\s*s)$NOT_LETTER""", RegexOption.IGNORE_CASE),
            PluralForms("метр в секунду", "метра в секунду", "метров в секунду"),
            PluralForms("meter per second", "meters per second", "meters per second"),
        ),
        // Engine speed
        UnitRule(
            Regex("""$NUM\s*(?:об\s*/\s*мин|rpm)$NOT_LETTER""", RegexOption.IGNORE_CASE),
            PluralForms("оборот в минуту", "оборота в минуту", "оборотов в минуту"),
            PluralForms("revolution per minute", "revolutions per minute", "revolutions per minute"),
        ),
        // Energy & battery capacity
        UnitRule(
            Regex("""$NUM\s*(?:кВт[·\s-]*ч|kWh)$NOT_LETTER""", RegexOption.IGNORE_CASE),
            PluralForms("киловатт-час", "киловатт-часа", "киловатт-часов"),
            PluralForms("kilowatt hour", "kilowatt hours", "kilowatt hours"),
        ),
        UnitRule(
            Regex("""$NUM\s*(?:А[·\s-]*ч|Ah)$NOT_LETTER""", RegexOption.IGNORE_CASE),
            PluralForms("ампер-час", "ампер-часа", "ампер-часов"),
            PluralForms("amp hour", "amp hours", "amp hours"),
        ),
        // Temperature (note both Latin C and Cyrillic С)
        UnitRule(
            Regex("""$NUM\s*(?:°\s*[CС]|℃)$NOT_LETTER"""),
            PluralForms("градус Цельсия", "градуса Цельсия", "градусов Цельсия"),
            PluralForms("degree Celsius", "degrees Celsius", "degrees Celsius"),
        ),
        UnitRule(
            Regex("""$NUM\s*(?:°\s*F|℉)$NOT_LETTER"""),
            PluralForms("градус Фаренгейта", "градуса Фаренгейта", "градусов Фаренгейта"),
            PluralForms("degree Fahrenheit", "degrees Fahrenheit", "degrees Fahrenheit"),
        ),
        UnitRule(
            Regex("""$NUM\s*°"""),
            PluralForms("градус", "градуса", "градусов"),
            PluralForms("degree", "degrees", "degrees"),
        ),
        // Pressure
        UnitRule(
            Regex("""$NUM\s*(?:МПа|MPa)$NOT_LETTER"""),
            PluralForms("мегапаскаль", "мегапаскаля", "мегапаскалей"),
            PluralForms("megapascal", "megapascals", "megapascals"),
        ),
        UnitRule(
            Regex("""$NUM\s*(?:кПа|kPa)$NOT_LETTER"""),
            PluralForms("килопаскаль", "килопаскаля", "килопаскалей"),
            PluralForms("kilopascal", "kilopascals", "kilopascals"),
        ),
        UnitRule(
            Regex("""$NUM\s*(?:бар|bar)$NOT_LETTER""", RegexOption.IGNORE_CASE),
            PluralForms("бар", "бара", "бар"),
            PluralForms("bar", "bar", "bar"),
        ),
        UnitRule(
            Regex("""$NUM\s*psi$NOT_LETTER""", RegexOption.IGNORE_CASE),
            PluralForms("пи эс ай", "пи эс ай", "пи эс ай"),
            PluralForms("p s i", "p s i", "p s i"),
        ),
        // Distance & length
        UnitRule(
            Regex("""$NUM\s*(?:км|km)$NOT_LETTER""", RegexOption.IGNORE_CASE),
            PluralForms("километр", "километра", "километров"),
            PluralForms("kilometer", "kilometers", "kilometers"),
        ),
        UnitRule(
            Regex("""$NUM\s*(?:мм|mm)$NOT_LETTER""", RegexOption.IGNORE_CASE),
            PluralForms("миллиметр", "миллиметра", "миллиметров"),
            PluralForms("millimeter", "millimeters", "millimeters"),
        ),
        UnitRule(
            Regex("""$NUM\s*(?:см|cm)$NOT_LETTER""", RegexOption.IGNORE_CASE),
            PluralForms("сантиметр", "сантиметра", "сантиметров"),
            PluralForms("centimeter", "centimeters", "centimeters"),
        ),
        UnitRule(
            Regex("""$NUM\s*(?:м|m)$NOT_LETTER"""),
            PluralForms("метр", "метра", "метров"),
            PluralForms("meter", "meters", "meters"),
        ),
        // Time
        UnitRule(
            Regex("""$NUM\s*(?:мс|ms)$NOT_LETTER""", RegexOption.IGNORE_CASE),
            PluralForms("миллисекунда", "миллисекунды", "миллисекунд"),
            PluralForms("millisecond", "milliseconds", "milliseconds"),
        ),
        UnitRule(
            Regex("""$NUM\s*(?:сек|sec)$OPT_ABBR_DOT$NOT_LETTER""", RegexOption.IGNORE_CASE),
            PluralForms("секунда", "секунды", "секунд"),
            PluralForms("second", "seconds", "seconds"),
        ),
        UnitRule(
            Regex("""$NUM\s*(?:мин|min)$OPT_ABBR_DOT$NOT_LETTER""", RegexOption.IGNORE_CASE),
            PluralForms("минута", "минуты", "минут"),
            PluralForms("minute", "minutes", "minutes"),
        ),
        UnitRule(
            Regex("""$NUM\s*(?:ч|h)$OPT_ABBR_DOT$NOT_LETTER""", RegexOption.IGNORE_CASE),
            PluralForms("час", "часа", "часов"),
            PluralForms("hour", "hours", "hours"),
        ),
        UnitRule(
            Regex("""$NUM\s*(?:с|s)$OPT_ABBR_DOT$NOT_LETTER"""),
            PluralForms("секунда", "секунды", "секунд"),
            PluralForms("second", "seconds", "seconds"),
        ),
        // Power / Electrical / Frequency / Sound
        UnitRule(
            Regex("""$NUM\s*(?:кВт|kW)$NOT_LETTER""", RegexOption.IGNORE_CASE),
            PluralForms("киловатт", "киловатта", "киловатт"),
            PluralForms("kilowatt", "kilowatts", "kilowatts"),
        ),
        UnitRule(
            Regex("""$NUM\s*(?:Вт|W)$NOT_LETTER"""),
            PluralForms("ватт", "ватта", "ватт"),
            PluralForms("watt", "watts", "watts"),
        ),
        UnitRule(
            Regex("""$NUM\s*(?:мВ|mV)$NOT_LETTER"""),
            PluralForms("милливольт", "милливольта", "милливольт"),
            PluralForms("millivolt", "millivolts", "millivolts"),
        ),
        UnitRule(
            Regex("""$NUM\s*(?:мА|mA)$NOT_LETTER"""),
            PluralForms("миллиампер", "миллиампера", "миллиампер"),
            PluralForms("milliamp", "milliamps", "milliamps"),
        ),
        UnitRule(
            Regex("""$NUM\s*[ВV]$NOT_LETTER"""),
            PluralForms("вольт", "вольта", "вольт"),
            PluralForms("volt", "volts", "volts"),
        ),
        UnitRule(
            Regex("""$NUM\s*[АA]$NOT_LETTER"""),
            PluralForms("ампер", "ампера", "ампер"),
            PluralForms("amp", "amps", "amps"),
        ),
        UnitRule(
            Regex("""$NUM\s*(?:МГц|MHz)$NOT_LETTER""", RegexOption.IGNORE_CASE),
            PluralForms("мегагерц", "мегагерца", "мегагерц"),
            PluralForms("megahertz", "megahertz", "megahertz"),
        ),
        UnitRule(
            Regex("""$NUM\s*(?:кГц|kHz)$NOT_LETTER""", RegexOption.IGNORE_CASE),
            PluralForms("килогерц", "килогерца", "килогерц"),
            PluralForms("kilohertz", "kilohertz", "kilohertz"),
        ),
        UnitRule(
            Regex("""$NUM\s*(?:Гц|Hz)$NOT_LETTER""", RegexOption.IGNORE_CASE),
            PluralForms("герц", "герца", "герц"),
            PluralForms("hertz", "hertz", "hertz"),
        ),
        UnitRule(
            Regex("""$NUM\s*(?:дБ|dB)$NOT_LETTER"""),
            PluralForms("децибел", "децибела", "децибел"),
            PluralForms("decibel", "decibels", "decibels"),
        ),
        // Volume / Mass / Percent / Currency / Data / Frame rate
        UnitRule(
            Regex("""$NUM\s*(?:мл|ml)$NOT_LETTER""", RegexOption.IGNORE_CASE),
            PluralForms("миллилитр", "миллилитра", "миллилитров"),
            PluralForms("milliliter", "milliliters", "milliliters"),
        ),
        UnitRule(
            Regex("""$NUM\s*(?:л|l)$NOT_LETTER"""),
            PluralForms("литр", "литра", "литров"),
            PluralForms("liter", "liters", "liters"),
        ),
        UnitRule(
            Regex("""$NUM\s*(?:кг|kg)$NOT_LETTER""", RegexOption.IGNORE_CASE),
            PluralForms("килограмм", "килограмма", "килограммов"),
            PluralForms("kilogram", "kilograms", "kilograms"),
        ),
        UnitRule(
            Regex("""$NUM\s*(?:г|g)$NOT_LETTER"""),
            PluralForms("грамм", "грамма", "граммов"),
            PluralForms("gram", "grams", "grams"),
        ),
        UnitRule(
            Regex("""$NUM\s*%"""),
            PluralForms("процент", "процента", "процентов"),
            PluralForms("percent", "percent", "percent"),
        ),
        UnitRule(
            Regex("""$NUM\s*(?:руб$OPT_ABBR_DOT|₽|RUB)$NOT_LETTER""", RegexOption.IGNORE_CASE),
            PluralForms("рубль", "рубля", "рублей"),
            PluralForms("ruble", "rubles", "rubles"),
        ),
        UnitRule(
            Regex("""$NUM\s*(?:ГБ|GB)$NOT_LETTER""", RegexOption.IGNORE_CASE),
            PluralForms("гигабайт", "гигабайта", "гигабайт"),
            PluralForms("gigabyte", "gigabytes", "gigabytes"),
        ),
        UnitRule(
            Regex("""$NUM\s*(?:МБ|MB)$NOT_LETTER""", RegexOption.IGNORE_CASE),
            PluralForms("мегабайт", "мегабайта", "мегабайт"),
            PluralForms("megabyte", "megabytes", "megabytes"),
        ),
        UnitRule(
            Regex("""$NUM\s*(?:КБ|KB)$NOT_LETTER""", RegexOption.IGNORE_CASE),
            PluralForms("килобайт", "килобайта", "килобайт"),
            PluralForms("kilobyte", "kilobytes", "kilobytes"),
        ),
        UnitRule(
            Regex("""$NUM\s*[БB]$NOT_LETTER"""),
            PluralForms("байт", "байта", "байт"),
            PluralForms("byte", "bytes", "bytes"),
        ),
        UnitRule(
            Regex("""$NUM\s*FPS$NOT_LETTER""", RegexOption.IGNORE_CASE),
            PluralForms("кадр в секунду", "кадра в секунду", "кадров в секунду"),
            PluralForms("frame per second", "frames per second", "frames per second"),
        ),
    )

    // Standalone unambiguous abbreviations (when used without a preceding number).
    private val STANDALONE_RU_RULES: List<Pair<Regex, String>> = listOf(
        Regex("""${NOT_LETTER_BEFORE}л\s*/\s*100(?:\s*км)?$NOT_LETTER""", RegexOption.IGNORE_CASE) to "литров на сто километров",
        Regex("""${NOT_LETTER_BEFORE}км\s*/\s*ч$NOT_LETTER""", RegexOption.IGNORE_CASE) to "километров в час",
        Regex("""${NOT_LETTER_BEFORE}м\s*/\s*с$NOT_LETTER""", RegexOption.IGNORE_CASE) to "метров в секунду",
        Regex("""${NOT_LETTER_BEFORE}об\s*/\s*мин$NOT_LETTER""", RegexOption.IGNORE_CASE) to "оборотов в минуту",
        Regex("""${NOT_LETTER_BEFORE}кВт[·\s-]*ч$NOT_LETTER""", RegexOption.IGNORE_CASE) to "киловатт-часов",
        Regex("""${NOT_LETTER_BEFORE}А[·\s-]*ч$NOT_LETTER""", RegexOption.IGNORE_CASE) to "ампер-часов",
        Regex("""°\s*[CС]|℃""") to "градусов Цельсия",
        Regex("""°\s*F|℉""") to "градусов Фаренгейта",
        Regex("""${NOT_LETTER_BEFORE}кПа$NOT_LETTER""") to "килопаскалей",
        Regex("""${NOT_LETTER_BEFORE}МПа$NOT_LETTER""") to "мегапаскалей",
        Regex("""${NOT_LETTER_BEFORE}кВт$NOT_LETTER""", RegexOption.IGNORE_CASE) to "киловатт",
        Regex("""${NOT_LETTER_BEFORE}МГц$NOT_LETTER""", RegexOption.IGNORE_CASE) to "мегагерц",
        Regex("""${NOT_LETTER_BEFORE}кГц$NOT_LETTER""", RegexOption.IGNORE_CASE) to "килогерц",
        Regex("""${NOT_LETTER_BEFORE}дБ$NOT_LETTER""") to "децибел",
        Regex("""${NOT_LETTER_BEFORE}км$NOT_LETTER""", RegexOption.IGNORE_CASE) to "километров",
        Regex("""${NOT_LETTER_BEFORE}мм$NOT_LETTER""", RegexOption.IGNORE_CASE) to "миллиметров",
        Regex("""${NOT_LETTER_BEFORE}см$NOT_LETTER""", RegexOption.IGNORE_CASE) to "сантиметров",
        Regex("""${NOT_LETTER_BEFORE}мл$NOT_LETTER""", RegexOption.IGNORE_CASE) to "миллилитров",
        Regex("""${NOT_LETTER_BEFORE}кг$NOT_LETTER""", RegexOption.IGNORE_CASE) to "килограммов",
        Regex("""${NOT_LETTER_BEFORE}мс$NOT_LETTER""", RegexOption.IGNORE_CASE) to "миллисекунд",
        Regex("""${NOT_LETTER_BEFORE}сек$OPT_ABBR_DOT$NOT_LETTER""", RegexOption.IGNORE_CASE) to "секунд",
        Regex("""${NOT_LETTER_BEFORE}мин$OPT_ABBR_DOT$NOT_LETTER""", RegexOption.IGNORE_CASE) to "минут",
        Regex("""${NOT_LETTER_BEFORE}руб$OPT_ABBR_DOT$NOT_LETTER""", RegexOption.IGNORE_CASE) to "рублей",
        Regex("""₽""") to "рублей",
        Regex("""%""") to "процентов",
        Regex("""°""") to "градусов",
        Regex("""${NOT_LETTER_BEFORE}rpm$NOT_LETTER""", RegexOption.IGNORE_CASE) to "оборотов в минуту",
        Regex("""${NOT_LETTER_BEFORE}psi$NOT_LETTER""", RegexOption.IGNORE_CASE) to "пи эс ай",
    )

    private val STANDALONE_EN_RULES: List<Pair<Regex, String>> = listOf(
        Regex("""${NOT_LETTER_BEFORE}l\s*/\s*100(?:\s*km)?$NOT_LETTER""", RegexOption.IGNORE_CASE) to "liters per hundred kilometers",
        Regex("""${NOT_LETTER_BEFORE}(?:km\s*/\s*h|kmh)$NOT_LETTER""", RegexOption.IGNORE_CASE) to "kilometers per hour",
        Regex("""${NOT_LETTER_BEFORE}mph$NOT_LETTER""", RegexOption.IGNORE_CASE) to "miles per hour",
        Regex("""${NOT_LETTER_BEFORE}m\s*/\s*s$NOT_LETTER""", RegexOption.IGNORE_CASE) to "meters per second",
        Regex("""${NOT_LETTER_BEFORE}rpm$NOT_LETTER""", RegexOption.IGNORE_CASE) to "revolutions per minute",
        Regex("""${NOT_LETTER_BEFORE}kWh$NOT_LETTER""", RegexOption.IGNORE_CASE) to "kilowatt hours",
        Regex("""${NOT_LETTER_BEFORE}Ah$NOT_LETTER""", RegexOption.IGNORE_CASE) to "amp hours",
        Regex("""°\s*C|℃""") to "degrees Celsius",
        Regex("""°\s*F|℉""") to "degrees Fahrenheit",
        Regex("""${NOT_LETTER_BEFORE}kPa$NOT_LETTER""") to "kilopascals",
        Regex("""${NOT_LETTER_BEFORE}MPa$NOT_LETTER""") to "megapascals",
        Regex("""${NOT_LETTER_BEFORE}kW$NOT_LETTER""", RegexOption.IGNORE_CASE) to "kilowatts",
        Regex("""${NOT_LETTER_BEFORE}MHz$NOT_LETTER""", RegexOption.IGNORE_CASE) to "megahertz",
        Regex("""${NOT_LETTER_BEFORE}kHz$NOT_LETTER""", RegexOption.IGNORE_CASE) to "kilohertz",
        Regex("""${NOT_LETTER_BEFORE}dB$NOT_LETTER""") to "decibels",
        Regex("""${NOT_LETTER_BEFORE}psi$NOT_LETTER""", RegexOption.IGNORE_CASE) to "p s i",
        Regex("""%""") to "percent",
        Regex("""°""") to "degrees",
    )

    fun normalizeForSpeech(raw: String, lang: String): String {
        val isRu = lang.equals("ru", ignoreCase = true)
        var text = raw
            .replace('\r', '\n')
            .replace(LINE_BREAK_REGEX, ". ")
            .replace(BULLET_SEP_REGEX, ", ")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (text.isEmpty()) return ""

        // Expand compact tire pair format: `2.3/25°` -> `2.3 бара, 25°` (then `°` expands below).
        text = TIRE_PAIR_REGEX.replace(text) { m ->
            val p = m.groupValues[1]
            val t = m.groupValues[2]
            val deg = m.groupValues[3]
            val barWord = if (isRu) {
                PluralForms("бар", "бара", "бар").forRuNumber(p)
            } else {
                "bar"
            }
            "$p $barWord, $t$deg"
        }

        if (isRu) {
            text = BAR_CELSIUS_REGEX.replace(text, "бар и градусов Цельсия")
            text = PAREN_BAR_REGEX.replace(text, "в барах")
            text = PAREN_L100_REGEX.replace(text, "в литрах на сто километров")
            text = PM25_REGEX.replace(text, "пэ эм два и пять")
            text = MISSING_DASH_RU_REGEX.replace(text) { "${it.groupValues[1]} нет данных" }
            text = DOOR_POS_RU_REGEX.replace(text) { m ->
                val word = m.groupValues[1]
                val pos = when (m.groupValues[2].uppercase()) {
                    "ПЛ" -> "передняя левая"
                    "ПП" -> "передняя правая"
                    "ЗЛ" -> "задняя левая"
                    "ЗП" -> "задняя правая"
                    else -> m.groupValues[2]
                }
                "$word $pos"
            }
            text = BELT_POS_RU_REGEX.replace(text) { m ->
                val word = m.groupValues[1]
                val pos = when (m.groupValues[2].uppercase()) {
                    "ПЛ" -> "передний левый"
                    "ПП" -> "передний правый"
                    "ЗЛ" -> "задний левый"
                    "ЗП" -> "задний правый"
                    "ЗЦ" -> "задний центральный"
                    else -> m.groupValues[2]
                }
                "$word $pos"
            }
            text = POS_RU_REGEX.replace(text) { m ->
                when (m.groupValues[1]) {
                    "ПЛ" -> "переднее левое"
                    "ПП" -> "переднее правое"
                    "ЗЛ" -> "заднее левое"
                    "ЗП" -> "заднее правое"
                    "ЗЦ" -> "заднее центральное"
                    else -> m.groupValues[1]
                }
            }
            text = TEMP_ABBR_RU_REGEX.replace(text) { m ->
                val word = if (m.value.first().isUpperCase()) "Температура" else "температура"
                "$word${m.groupValues[1]}"
            }
            text = ENGINE_ABBR_RU_REGEX.replace(text, "двигатель")
            text = AVG_ABBR_RU_REGEX.replace(text, "средняя")
            text = AKB_RU_REGEX.replace(text, "аккумулятор")
            text = KPP_RU_REGEX.replace(text, "коробка передач")
            text = DO_TO_RU_REGEX.replace(text) { "${it.groupValues[1]} техобслуживания" }
            text = TO_RU_REGEX.replace(text, "техобслуживание")
            text = ON_RU_REGEX.replace(text, "включено")
            text = OFF_RU_REGEX.replace(text, "выключено")
        } else {
            text = BAR_CELSIUS_EN_REGEX.replace(text, "bar and degrees Celsius")
            text = PAREN_BAR_EN_REGEX.replace(text, "in bar")
            text = PAREN_L100_EN_REGEX.replace(text, "in liters per hundred kilometers")
            text = PM25_REGEX.replace(text, "P M two point five")
        }

        // Expand numeric values with attached units using proper plural agreement.
        for (rule in NUMERIC_UNIT_RULES) {
            text = rule.regex.replace(text) { m ->
                val num = m.groupValues[1]
                val unit = if (isRu) rule.ru.forRuNumber(num) else rule.en.forEnNumber(num)
                "$num $unit"
            }
        }

        // Expand remaining standalone unambiguous unit abbreviations.
        val standaloneRules = if (isRu) STANDALONE_RU_RULES else STANDALONE_EN_RULES
        for ((regex, replacement) in standaloneRules) {
            text = regex.replace(text, replacement)
        }

        // Spell out numbers as words so Supertonic 3 reads digits clearly and at an even pace.
        text = spellOutNumbers(text, isRu)

        // Clean up minor punctuation artifacts created by replacements.
        return text
            .replace(Regex("""\s*:\s*\."""), ".")
            .replace(Regex("""\.\s*\."""), ".")
            .replace(Regex("""\s+([,.;:!?])"""), "$1")
            .replace(Regex("""\s+"""), " ")
            .trim()
    }

    private val TIME_REGEX = Regex("""(?<!\d)(\d{1,2}):([0-5]\d)(?!\d)""")
    private val PLUS_DIGITS_REGEX = Regex("""(?<![\p{L}\d])\+(\d{7,})(?!\d)""")
    private val NUMBER_TOKEN_REGEX = Regex("""(?<![\p{L}\d])([−-]?)(\d+)(?:[.,](\d+))?(?![\p{L}\d])""")
    private val RU_FEMININE_NEXT_WORD_REGEX =
        Regex("""^\s+(?:секунд\p{L}*|минут\p{L}*|миллисекунд\p{L}*|мил\p{L}*)""", RegexOption.IGNORE_CASE)

    private val RU_UNITS_M = arrayOf(
        "", "один", "два", "три", "четыре", "пять", "шесть", "семь", "восемь", "девять",
    )
    private val RU_UNITS_F = arrayOf(
        "", "одна", "две", "три", "четыре", "пять", "шесть", "семь", "восемь", "девять",
    )
    private val RU_TEENS = arrayOf(
        "десять", "одиннадцать", "двенадцать", "тринадцать", "четырнадцать",
        "пятнадцать", "шестнадцать", "семнадцать", "восемнадцать", "девятнадцать",
    )
    private val RU_TENS = arrayOf(
        "", "", "двадцать", "тридцать", "сорок", "пятьдесят",
        "шестьдесят", "семьдесят", "восемьдесят", "девяносто",
    )
    private val RU_HUNDREDS = arrayOf(
        "", "сто", "двести", "триста", "четыреста", "пятьсот",
        "шестьсот", "семьсот", "восемьсот", "девятьсот",
    )
    private val RU_DIGITS = arrayOf(
        "ноль", "один", "два", "три", "четыре", "пять", "шесть", "семь", "восемь", "девять",
    )

    private val EN_UNITS = arrayOf(
        "", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine",
    )
    private val EN_TEENS = arrayOf(
        "ten", "eleven", "twelve", "thirteen", "fourteen",
        "fifteen", "sixteen", "seventeen", "eighteen", "nineteen",
    )
    private val EN_TENS = arrayOf(
        "", "", "twenty", "thirty", "forty", "fifty",
        "sixty", "seventy", "eighty", "ninety",
    )
    private val EN_DIGITS = arrayOf(
        "zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine",
    )

    private fun spellOutNumbers(input: String, isRu: Boolean): String {
        var text = PLUS_DIGITS_REGEX.replace(input) { m ->
            val prefix = if (isRu) "плюс " else "plus "
            prefix + spellDigitsIndividually(m.groupValues[1], isRu)
        }
        text = TIME_REGEX.replace(text) { m ->
            val hh = m.groupValues[1].toIntOrNull() ?: return@replace m.value
            val mmStr = m.groupValues[2]
            val mm = mmStr.toIntOrNull() ?: return@replace m.value
            if (hh > 23 || mm > 59) return@replace m.value
            val hWords = if (isRu) intToRuWords(hh, feminine = false) else intToEnWords(hh)
            val mWords = when {
                mm == 0 -> if (isRu) "ноль ноль" else "oh oh"
                mm < 10 -> if (isRu) "ноль ${RU_DIGITS[mm]}" else "oh ${EN_DIGITS[mm]}"
                else -> if (isRu) intToRuWords(mm, feminine = false) else intToEnWords(mm)
            }
            "$hWords $mWords"
        }
        return NUMBER_TOKEN_REGEX.replace(text) { m ->
            val sign = m.groupValues[1]
            val intPartRaw = m.groupValues[2]
            val fracPartRaw = m.groupValues[3]
            val isNegative = sign.isNotEmpty()
            val afterMatch = text.substring(m.range.last + 1)

            // Long numeric sequences (e.g. phone numbers, IDs) should be read digit by digit.
            if (fracPartRaw.isEmpty() && intPartRaw.length >= 7) {
                val spoken = spellDigitsIndividually(intPartRaw, isRu)
                return@replace if (isNegative) (if (isRu) "минус $spoken" else "minus $spoken") else spoken
            }

            // Preserve leading zeros when reading very short integer codes isn't intended;
            // parse integer magnitude cleanly.
            val intVal = intPartRaw.toLongOrNull()
            if (intVal == null || intVal > 999_999_999L) {
                val spoken = spellDigitsIndividually(intPartRaw, isRu)
                return@replace if (isNegative) (if (isRu) "минус $spoken" else "minus $spoken") else spoken
            }

            val hasNonZeroFrac = fracPartRaw.isNotEmpty() && fracPartRaw.any { it != '0' }
            val useFeminine = isRu && !hasNonZeroFrac && RU_FEMININE_NEXT_WORD_REGEX.containsMatchIn(afterMatch)
            val signPrefix = if (isNegative) (if (isRu) "минус " else "minus ") else ""

            if (!hasNonZeroFrac) {
                val intWords = if (isRu) {
                    intToRuWords(intVal.toInt(), feminine = useFeminine)
                } else {
                    intToEnWords(intVal.toInt())
                }
                "$signPrefix$intWords"
            } else if (isRu) {
                "$signPrefix${spellRuDecimal(intVal.toInt(), fracPartRaw)}"
            } else {
                val intWords = intToEnWords(intVal.toInt())
                val fracWords = spellEnFractionPart(fracPartRaw)
                "$signPrefix$intWords point $fracWords"
            }
        }
    }

    private fun spellRuDecimal(intVal: Int, rawFrac: String): String {
        val trimmed = rawFrac.trimEnd('0').ifEmpty { "0" }
        val intWords = intToRuWords(intVal, feminine = true)
        val wholeWord = pluralForm(intVal, "целая", "целых", "целых")
        val fracVal = trimmed.toIntOrNull()
        if (trimmed.length > 3 || fracVal == null) {
            return "$intWords $wholeWord ${spellDigitsIndividually(trimmed, isRu = true)}"
        }
        val fracWords = intToRuWords(fracVal, feminine = true)
        val unitWord = when (trimmed.length) {
            1 -> pluralForm(fracVal, "десятая", "десятых", "десятых")
            2 -> pluralForm(fracVal, "сотая", "сотых", "сотых")
            else -> pluralForm(fracVal, "тысячная", "тысячных", "тысячных")
        }
        return "$intWords $wholeWord $fracWords $unitWord"
    }

    private fun spellEnFractionPart(rawFrac: String): String {
        val trimmed = rawFrac.trimEnd('0').ifEmpty { "0" }
        val leadingZeros = trimmed.takeWhile { it == '0' }.length
        if (leadingZeros > 0 || trimmed.length > 2) {
            return spellDigitsIndividually(trimmed, isRu = false)
        }
        val fracVal = trimmed.toIntOrNull() ?: return spellDigitsIndividually(trimmed, isRu = false)
        return intToEnWords(fracVal)
    }

    private fun spellDigitsIndividually(digits: String, isRu: Boolean): String {
        val table = if (isRu) RU_DIGITS else EN_DIGITS
        return digits.mapNotNull { ch ->
            if (ch in '0'..'9') table[ch - '0'] else null
        }.joinToString(" ")
    }

    private fun intToRuWords(value: Int, feminine: Boolean): String {
        if (value == 0) return "ноль"
        val parts = mutableListOf<String>()
        val millions = value / 1_000_000
        val thousands = (value % 1_000_000) / 1_000
        val rest = value % 1_000

        if (millions > 0) {
            parts += triadToRuWords(millions, feminine = false)
            parts += pluralForm(millions, "миллион", "миллиона", "миллионов")
        }
        if (thousands > 0) {
            parts += triadToRuWords(thousands, feminine = true)
            parts += pluralForm(thousands, "тысяча", "тысячи", "тысяч")
        }
        if (rest > 0) {
            parts += triadToRuWords(rest, feminine = feminine)
        }
        return parts.joinToString(" ")
    }

    private fun triadToRuWords(value: Int, feminine: Boolean): String {
        val parts = mutableListOf<String>()
        val h = value / 100
        val rem = value % 100
        if (h > 0) parts += RU_HUNDREDS[h]
        when {
            rem in 10..19 -> parts += RU_TEENS[rem - 10]
            rem > 0 -> {
                val t = rem / 10
                val u = rem % 10
                if (t > 0) parts += RU_TENS[t]
                if (u > 0) parts += if (feminine) RU_UNITS_F[u] else RU_UNITS_M[u]
            }
        }
        return parts.joinToString(" ")
    }

    private fun pluralForm(value: Int, one: String, few: String, many: String): String {
        val mod100 = value % 100
        val mod10 = value % 10
        return when {
            mod100 in 11..19 -> many
            mod10 == 1 -> one
            mod10 in 2..4 -> few
            else -> many
        }
    }

    private fun intToEnWords(value: Int): String {
        if (value == 0) return "zero"
        val parts = mutableListOf<String>()
        val millions = value / 1_000_000
        val thousands = (value % 1_000_000) / 1_000
        val rest = value % 1_000

        if (millions > 0) {
            parts += triadToEnWords(millions)
            parts += "million"
        }
        if (thousands > 0) {
            parts += triadToEnWords(thousands)
            parts += "thousand"
        }
        if (rest > 0) {
            parts += triadToEnWords(rest)
        }
        return parts.joinToString(" ")
    }

    private fun triadToEnWords(value: Int): String {
        val parts = mutableListOf<String>()
        val h = value / 100
        val rem = value % 100
        if (h > 0) {
            parts += EN_UNITS[h]
            parts += "hundred"
        }
        when {
            rem in 10..19 -> parts += EN_TEENS[rem - 10]
            rem > 0 -> {
                val t = rem / 10
                val u = rem % 10
                if (t > 0) parts += EN_TENS[t]
                if (u > 0) parts += EN_UNITS[u]
            }
        }
        return parts.joinToString(" ")
    }
}
