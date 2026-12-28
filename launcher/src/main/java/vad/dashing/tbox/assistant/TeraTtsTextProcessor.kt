package vad.dashing.tbox.assistant

import java.io.BufferedReader
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.io.InputStreamReader
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.text.Normalizer
import java.util.Locale
import java.util.zip.GZIPInputStream

internal data class NpyFloatArray(
    val shape: LongArray,
    val data: FloatArray,
)

/**
 * Pure-Kotlin preprocessing, number-to-words expansion, streaming RUAccent dictionary lookup,
 * and NumPy `.npy` parsing for `TeraSpace/TeraTTSv2`.
 */
internal object TeraTtsTextProcessor {
    private val CYRILLIC_REGEX = Regex("[А-Яа-яЁё]")
    private val LATIN_REGEX = Regex("[A-Za-z]")
    private val PUNCT_NEEDS_SPACE_REGEX = Regex("""[,.!?;:…](?=[^\s<])""")
    private val NUMBER_NEEDS_SPACE_REGEX = Regex("""(?<=\d)(?=[A-Za-zА-Яа-яЁё])""")
    private val NUMBER_REGEX = Regex("""(?<![\w.])[−-]?\d+(?:[.,]\d+)?(?![\w.])""")
    private val WORD_REGEX = Regex("[A-Za-zА-Яа-яЁё]+")
    private val JSON_PAIR_REGEX = Regex("""^\s*"((?:\\.|[^"\\])*)"\s*:\s*"((?:\\.|[^"\\])*)"\s*,?\s*$""")
    private val JSON_INT_REGEX = Regex("-?\\d+")
    private val NPY_SHAPE_REGEX = Regex("""'shape'\s*:\s*\(([^)]*)\)""")
    private val NPY_DESCR_REGEX = Regex("""'descr'\s*:\s*'([^']+)'""")

    private const val INDEXER_EXPECTED_SIZE = 65_536

    fun detectLanguage(text: String, defaultLang: String = "ru"): String = when {
        CYRILLIC_REGEX.containsMatchIn(text) -> "ru"
        LATIN_REGEX.containsMatchIn(text) -> "en"
        else -> defaultLang
    }

    fun parseUnicodeIndexerJson(jsonText: String): IntArray {
        val result = IntArray(INDEXER_EXPECTED_SIZE)
        var count = 0
        val matcher = JSON_INT_REGEX.findAll(jsonText)
        for (m in matcher) {
            if (count >= INDEXER_EXPECTED_SIZE) {
                throw IllegalArgumentException("unicode_indexer.json exceeds $INDEXER_EXPECTED_SIZE entries")
            }
            result[count++] = m.value.toInt()
        }
        if (count != INDEXER_EXPECTED_SIZE) {
            throw IllegalArgumentException("unicode_indexer.json must have $INDEXER_EXPECTED_SIZE entries, got $count")
        }
        return result
    }

    fun loadNpyFloat32(file: File): NpyFloatArray {
        FileInputStream(file).use { input ->
            return parseNpyFloat32(input)
        }
    }

    fun parseNpyFloat32(input: InputStream): NpyFloatArray {
        val bytes = input.readBytes()
        require(bytes.size >= 10) { "NPY file is too small (${bytes.size} bytes)" }
        val magic = byteArrayOf(0x93.toByte(), 'N'.code.toByte(), 'U'.code.toByte(), 'M'.code.toByte(), 'P'.code.toByte(), 'Y'.code.toByte())
        for (i in magic.indices) {
            require(bytes[i] == magic[i]) { "Invalid NPY magic header" }
        }
        val major = bytes[6].toInt() and 0xFF
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val headerLen: Int
        val headerStart: Int
        when (major) {
            1 -> {
                headerLen = buf.getShort(8).toInt() and 0xFFFF
                headerStart = 10
            }
            2, 3 -> {
                require(bytes.size >= 12) { "Truncated NPY v$major header" }
                headerLen = buf.getInt(8)
                headerStart = 12
            }
            else -> throw IllegalArgumentException("Unsupported NPY version $major")
        }
        val dataStart = headerStart + headerLen
        require(dataStart <= bytes.size) { "NPY header length exceeds file size" }
        val header = String(bytes, headerStart, headerLen, Charsets.US_ASCII)
        val descr = NPY_DESCR_REGEX.find(header)?.groupValues?.get(1)
            ?: throw IllegalArgumentException("Missing NPY descr in header: $header")
        require(descr == "<f4" || descr == "f4" || descr == "|f4") {
            "Expected float32 (<f4) NPY array, got $descr"
        }
        val shapeStr = NPY_SHAPE_REGEX.find(header)?.groupValues?.get(1).orEmpty()
        val shape = shapeStr
            .split(',')
            .mapNotNull { it.trim().takeIf(String::isNotEmpty)?.toLongOrNull() }
            .toLongArray()
        require(shape.isNotEmpty()) { "Invalid NPY shape: $header" }
        val expectedCount = shape.fold(1L) { acc, d -> acc * d }
        val payloadBytes = bytes.size - dataStart
        require(payloadBytes == expectedCount.toInt() * 4) {
            "NPY float32 payload mismatch: expected ${expectedCount * 4} bytes, got $payloadBytes"
        }
        val floats = FloatArray(expectedCount.toInt())
        buf.position(dataStart)
        buf.asFloatBuffer().get(floats)
        return NpyFloatArray(shape = shape, data = floats)
    }

    fun prepareTextForModel(
        rawText: String,
        lang: String,
        indexer: IntArray,
        accentizer: RuAccentStreamingDictionary?,
    ): String {
        val cleaned = rawText
            .replace("\r", " ")
            .replace("\n", ". ")
            .trim()
        if (cleaned.isEmpty()) return ""

        var text = Normalizer.normalize(cleaned, Normalizer.Form.NFC)
        text = addPunctuationSpaces(text)
        text = NUMBER_NEEDS_SPACE_REGEX.replace(text, " ")
        text = skipUnsupportedCharacters(text, indexer, preserveDigits = true)
        text = expandNumbers(text, lang)
        text = skipUnsupportedCharacters(text, indexer, preserveDigits = false)
        if (lang == "ru" && accentizer != null && !text.contains('+')) {
            text = accentizer.annotate(text)
        }
        return Normalizer.normalize(text, Normalizer.Form.NFKD)
    }

    fun encodeTokenIds(modelText: String, indexer: IntArray): LongArray {
        val ids = ArrayList<Long>(modelText.length)
        var i = 0
        while (i < modelText.length) {
            val ch = modelText[i]
            val code = ch.code
            val token = if (code < indexer.size) indexer[code] else -1
            if (token >= 0) {
                ids.add(token.toLong())
            }
            i++
        }
        return ids.toLongArray()
    }

    private fun addPunctuationSpaces(text: String): String =
        PUNCT_NEEDS_SPACE_REGEX.replace(text) { m ->
            val p = m.value
            val idx = m.range.first
            val prev = if (idx > 0) text[idx - 1] else '\u0000'
            val next = if (idx + 1 < text.length) text[idx + 1] else '\u0000'
            if ((p == "." || p == ",") && prev.isDigit() && next.isDigit()) p else "$p "
        }

    private fun skipUnsupportedCharacters(
        text: String,
        indexer: IntArray,
        preserveDigits: Boolean,
    ): String {
        val sb = StringBuilder(text.length)
        for (ch in text) {
            val encoded = Normalizer.normalize(ch.toString(), Normalizer.Form.NFKD)
            val supported = encoded.isNotEmpty() && encoded.all { item ->
                item.code < indexer.size && indexer[item.code] >= 0
            }
            if (supported || (preserveDigits && ch.isDigit())) {
                sb.append(ch)
            }
        }
        return sb.toString()
    }

    internal fun expandNumbers(text: String, lang: String): String =
        NUMBER_REGEX.replace(text) { m ->
            val literal = m.value.replace('−', '-')
            val isNegative = literal.startsWith("-")
            val abs = if (isNegative) literal.substring(1) else literal
            val sepIdx = abs.indexOfFirst { it == '.' || it == ',' }
            val result = if (sepIdx >= 0) {
                val intPart = abs.substring(0, sepIdx).toLongOrNull() ?: return@replace m.value
                val fracDigits = abs.substring(sepIdx + 1)
                if (lang == "ru") {
                    "${numberToWordsRu(intPart)} целых ${fracDigits.map { digitToWordRu(it) }.joinToString(" ")}"
                } else {
                    "${numberToWordsEn(intPart)} point ${fracDigits.map { digitToWordEn(it) }.joinToString(" ")}"
                }
            } else {
                val value = abs.toLongOrNull() ?: return@replace m.value
                if (lang == "ru") numberToWordsRu(value) else numberToWordsEn(value)
            }
            val signPrefix = if (isNegative) {
                if (lang == "ru") "минус " else "minus "
            } else {
                ""
            }
            "$signPrefix$result"
        }

    private fun digitToWordRu(ch: Char): String = when (ch) {
        '0' -> "ноль"
        '1' -> "один"
        '2' -> "два"
        '3' -> "три"
        '4' -> "четыре"
        '5' -> "пять"
        '6' -> "шесть"
        '7' -> "семь"
        '8' -> "восемь"
        '9' -> "девять"
        else -> ""
    }

    private fun digitToWordEn(ch: Char): String = when (ch) {
        '0' -> "zero"
        '1' -> "one"
        '2' -> "two"
        '3' -> "three"
        '4' -> "four"
        '5' -> "five"
        '6' -> "six"
        '7' -> "seven"
        '8' -> "eight"
        '9' -> "nine"
        else -> ""
    }

    internal fun numberToWordsRu(n: Long): String {
        if (n == 0L) return "ноль"
        if (n < 0L) return "минус ${numberToWordsRu(-n)}"
        val onesMale = arrayOf("", "один", "два", "три", "четыре", "пять", "шесть", "семь", "восемь", "девять")
        val onesFemale = arrayOf("", "одна", "две", "три", "четыре", "пять", "шесть", "семь", "восемь", "девять")
        val teens = arrayOf(
            "десять", "одиннадцать", "двенадцать", "тринадцать", "четырнадцать",
            "пятнадцать", "шестнадцать", "семнадцать", "восемнадцать", "девятнадцать",
        )
        val tens = arrayOf("", "", "двадцать", "тридцать", "сорок", "пятьдесят", "шестьдесят", "семьдесят", "восемьдесят", "девяносто")
        val hundreds = arrayOf(
            "", "сто", "двести", "триста", "четыреста", "пятьсот",
            "шестьсот", "семьсот", "восемьсот", "девятьсот",
        )

        fun triad(value: Int, female: Boolean): String {
            val parts = ArrayList<String>(3)
            val h = value / 100
            val rem = value % 100
            if (h > 0) parts += hundreds[h]
            if (rem in 10..19) {
                parts += teens[rem - 10]
            } else {
                val t = rem / 10
                val o = rem % 10
                if (t > 0) parts += tens[t]
                if (o > 0) parts += (if (female) onesFemale[o] else onesMale[o])
            }
            return parts.joinToString(" ")
        }

        fun plural(value: Int, one: String, few: String, many: String): String {
            val mod100 = value % 100
            val mod10 = value % 10
            return when {
                mod100 in 11..19 -> many
                mod10 == 1 -> one
                mod10 in 2..4 -> few
                else -> many
            }
        }

        val parts = ArrayList<String>()
        var rest = n
        val billions = (rest / 1_000_000_000L).toInt()
        rest %= 1_000_000_000L
        if (billions > 0) {
            parts += triad(billions, female = false)
            parts += plural(billions, "миллиард", "миллиарда", "миллиардов")
        }
        val millions = (rest / 1_000_000L).toInt()
        rest %= 1_000_000L
        if (millions > 0) {
            parts += triad(millions, female = false)
            parts += plural(millions, "миллион", "миллиона", "миллионов")
        }
        val thousands = (rest / 1_000L).toInt()
        rest %= 1_000L
        if (thousands > 0) {
            parts += triad(thousands, female = true)
            parts += plural(thousands, "тысяча", "тысячи", "тысяч")
        }
        val units = rest.toInt()
        if (units > 0) {
            parts += triad(units, female = false)
        }
        return parts.joinToString(" ")
    }

    internal fun numberToWordsEn(n: Long): String {
        if (n == 0L) return "zero"
        if (n < 0L) return "minus ${numberToWordsEn(-n)}"
        val ones = arrayOf(
            "", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine",
            "ten", "eleven", "twelve", "thirteen", "fourteen", "fifteen", "sixteen",
            "seventeen", "eighteen", "nineteen",
        )
        val tens = arrayOf("", "", "twenty", "thirty", "forty", "fifty", "sixty", "seventy", "eighty", "ninety")

        fun underThousand(value: Int): String {
            val parts = ArrayList<String>(3)
            val h = value / 100
            val rem = value % 100
            if (h > 0) parts += "${ones[h]} hundred"
            if (rem in 1..19) {
                parts += ones[rem]
            } else if (rem >= 20) {
                val t = rem / 10
                val o = rem % 10
                parts += if (o > 0) "${tens[t]} ${ones[o]}" else tens[t]
            }
            return parts.joinToString(" ")
        }

        val parts = ArrayList<String>()
        var rest = n
        val scales = listOf(1_000_000_000L to "billion", 1_000_000L to "million", 1_000L to "thousand")
        for ((div, label) in scales) {
            val chunk = (rest / div).toInt()
            rest %= div
            if (chunk > 0) {
                parts += "${underThousand(chunk)} $label"
            }
        }
        if (rest > 0) parts += underThousand(rest.toInt())
        return parts.joinToString(" ")
    }

    /**
     * Transfers `+` stress marker positions from a lowercase dictionary entry onto [source] casing.
     */
    internal fun transferStressMarkers(source: String, accentedLower: String): String {
        val sb = StringBuilder(source.length + 2)
        var srcIdx = 0
        for (ch in accentedLower) {
            if (ch == '+') {
                sb.append('+')
            } else if (srcIdx < source.length) {
                sb.append(source[srcIdx])
                srcIdx++
            }
        }
        while (srcIdx < source.length) {
            sb.append(source[srcIdx++])
        }
        return sb.toString()
    }

    internal fun matchCapitalization(source: String, target: String): String {
        if (source.length != target.length) return target
        val sb = StringBuilder(target.length)
        for (i in source.indices) {
            sb.append(if (source[i].isUpperCase()) target[i].uppercaseChar() else target[i].lowercaseChar())
        }
        return sb.toString()
    }

    internal fun parseJsonStringPair(line: String): Pair<String, String>? {
        val m = JSON_PAIR_REGEX.matchEntire(line) ?: return null
        return unescapeJsonString(m.groupValues[1]) to unescapeJsonString(m.groupValues[2])
    }

    private fun unescapeJsonString(raw: String): String {
        if (!raw.contains('\\')) return raw
        val sb = StringBuilder(raw.length)
        var i = 0
        while (i < raw.length) {
            val c = raw[i]
            if (c == '\\' && i + 1 < raw.length) {
                when (val next = raw[i + 1]) {
                    '"', '\\', '/' -> sb.append(next)
                    'b' -> sb.append('\b')
                    'f' -> sb.append('\u000C')
                    'n' -> sb.append('\n')
                    'r' -> sb.append('\r')
                    't' -> sb.append('\t')
                    'u' -> {
                        if (i + 5 < raw.length) {
                            val hex = raw.substring(i + 2, i + 6).toIntOrNull(16)
                            if (hex != null) {
                                sb.append(hex.toChar())
                                i += 4
                            }
                        }
                    }
                    else -> sb.append(next)
                }
                i += 2
            } else {
                sb.append(c)
                i++
            }
        }
        return sb.toString()
    }

    /**
     * Memory-safe streaming lookup over RUAccent's `yo_words.json.gz` and `accents.json.gz`.
     * Instead of loading ~150+ MB of hash entries into Android 9 heap, only the words needed
     * for the utterance are looked up via streaming gzip decompression and cached in memory.
     */
    internal class RuAccentStreamingDictionary(
        private val accentsGz: File,
        private val yoWordsGz: File,
    ) {
        private val ruLocale = Locale.forLanguageTag("ru")
        private val yoCache = HashMap<String, String>()
        private val accentCache = HashMap<String, String>()
        private val missingYo = HashSet<String>()
        private val missingAccents = HashSet<String>()

        fun annotate(text: String): String {
            val matches = WORD_REGEX.findAll(text).toList()
            if (matches.isEmpty()) return text

            val needYo = HashSet<String>()
            for (m in matches) {
                val lower = m.value.lowercase(ruLocale)
                if (lower.any { it in 'а'..'я' || it == 'ё' } && lower !in yoCache && lower !in missingYo) {
                    needYo.add(lower)
                }
            }
            if (needYo.isNotEmpty() && yoWordsGz.isFile) {
                lookupInGzipJson(yoWordsGz, needYo, yoCache, missingYo)
            }

            val needAccent = HashSet<String>()
            val yoWords = matches.map { m ->
                val raw = m.value
                val lower = raw.lowercase(ruLocale)
                val replacement = yoCache[lower]
                val withYo = if (replacement != null) matchCapitalization(raw, replacement) else raw
                val withYoLower = withYo.lowercase(ruLocale)
                if (withYoLower != "о" && withYoLower.any { it in 'а'..'я' || it == 'ё' } &&
                    withYoLower !in accentCache && withYoLower !in missingAccents
                ) {
                    needAccent.add(withYoLower)
                }
                withYo
            }
            if (needAccent.isNotEmpty() && accentsGz.isFile) {
                lookupInGzipJson(accentsGz, needAccent, accentCache, missingAccents)
            }

            val sb = StringBuilder(text.length + matches.size * 2)
            var cursor = 0
            for (i in matches.indices) {
                val m = matches[i]
                sb.append(text, cursor, m.range.first)
                val word = yoWords[i]
                val lower = word.lowercase(ruLocale)
                val finalWord = when {
                    lower == "о" -> "+$word"
                    else -> {
                        val accented = accentCache[lower]
                        if (accented != null && accented != lower) {
                            transferStressMarkers(word, accented)
                        } else {
                            word
                        }
                    }
                }
                sb.append(finalWord)
                cursor = m.range.last + 1
            }
            sb.append(text, cursor, text.length)
            return sb.toString()
        }

        private fun lookupInGzipJson(
            file: File,
            targets: MutableSet<String>,
            foundOut: MutableMap<String, String>,
            missingOut: MutableSet<String>,
        ) {
            if (targets.isEmpty()) return
            runCatching {
                GZIPInputStream(FileInputStream(file).buffered(32 * 1024), 32 * 1024).use { gz ->
                    BufferedReader(InputStreamReader(gz, Charsets.UTF_8), 32 * 1024).use { reader ->
                        var line = reader.readLine()
                        while (line != null && targets.isNotEmpty()) {
                            // Fast pre-check before running regex on millions of lines.
                            val q1 = line.indexOf('"')
                            if (q1 >= 0) {
                                val q2 = line.indexOf('"', q1 + 1)
                                if (q2 > q1 + 1) {
                                    val key = line.substring(q1 + 1, q2)
                                    if (key in targets) {
                                        val pair = parseJsonStringPair(line)
                                        if (pair != null) {
                                            foundOut[pair.first] = pair.second
                                            targets.remove(pair.first)
                                        }
                                    }
                                }
                            }
                            line = reader.readLine()
                        }
                    }
                }
            }
            if (targets.isNotEmpty()) {
                missingOut.addAll(targets)
            }
        }
    }
}
