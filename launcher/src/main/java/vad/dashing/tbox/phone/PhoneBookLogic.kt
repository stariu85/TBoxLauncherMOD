package vad.dashing.tbox.phone

import java.text.SimpleDateFormat
import java.util.Locale

/**
 * Pure JVM logic for parsing `WtBluetoothDumpHelper` JSON output, grouping multi-number
 * contacts, normalizing call log entries, searching, and persisting [PhoneBookSnapshot].
 */
internal object PhoneBookLogic {
    const val DUMP_BEGIN_MARKER = "TBOX_BT_DUMP_BEGIN"
    const val DUMP_END_MARKER = "TBOX_BT_DUMP_END"

    private const val CACHE_VERSION = 1

    sealed interface DumpParseResult {
        data class Success(
            val rawContacts: List<RawBtContactRow>,
            val rawCallLogs: List<RawBtCallLogRow>,
            val callLogError: String?,
        ) : DumpParseResult

        data class Failure(
            val error: PhoneBookSyncError,
            val detail: String?,
        ) : DumpParseResult
    }

    fun extractPayload(rawOutput: String): String? {
        val start = rawOutput.indexOf(DUMP_BEGIN_MARKER)
        if (start < 0) return null
        val contentStart = start + DUMP_BEGIN_MARKER.length
        val end = rawOutput.indexOf(DUMP_END_MARKER, contentStart)
        if (end < 0) return null
        return rawOutput.substring(contentStart, end).trim().takeIf { it.isNotEmpty() }
    }

    fun parseHelperOutput(rawOutput: String): DumpParseResult {
        val jsonText = extractPayload(rawOutput)
            ?: return DumpParseResult.Failure(
                PhoneBookSyncError.PARSE_ERROR,
                "Missing dump markers",
            )
        val root = runCatching { MiniJson.parse(jsonText) as? Map<*, *> }.getOrNull()
            ?: return DumpParseResult.Failure(
                PhoneBookSyncError.PARSE_ERROR,
                "Invalid dump JSON",
            )

        val ok = root["ok"] as? Boolean ?: false
        if (!ok) {
            val code = (root["error"] as? String).orEmpty()
            val detail = (root["detail"] as? String)?.takeIf { it.isNotBlank() }
            val mapped = when (code) {
                "no_phone" -> PhoneBookSyncError.NO_PHONE
                "not_downloaded" -> PhoneBookSyncError.NOT_DOWNLOADED
                "no_bt_service" -> PhoneBookSyncError.SERVICE_UNAVAILABLE
                else -> PhoneBookSyncError.UNKNOWN
            }
            return DumpParseResult.Failure(mapped, detail ?: code.ifBlank { null })
        }

        val contactsRaw = (root["contacts"] as? List<*>)?.mapNotNull { entry ->
            val map = entry as? Map<*, *> ?: return@mapNotNull null
            RawBtContactRow(
                contactName = (map["n"] as? String).orEmpty(),
                phoneNumber = (map["p"] as? String).orEmpty(),
                stripSeparatorsNumber = (map["s"] as? String).orEmpty(),
                nameLetter = (map["l"] as? String).orEmpty(),
                firstLetter = (map["f"] as? String).orEmpty(),
            )
        }.orEmpty()

        val callLogsRaw = (root["callLogs"] as? List<*>)?.mapNotNull { entry ->
            val map = entry as? Map<*, *> ?: return@mapNotNull null
            val rawType = (map["t"] as? Number)?.toInt() ?: 0
            RawBtCallLogRow(
                callLogName = (map["n"] as? String).orEmpty(),
                phoneNumber = (map["p"] as? String).orEmpty(),
                callLogType = rawType,
                phoneTime = (map["d"] as? String).orEmpty(),
            )
        }.orEmpty()

        val callLogError = (root["callLogError"] as? String)?.takeIf { it.isNotBlank() }
        return DumpParseResult.Success(
            rawContacts = contactsRaw,
            rawCallLogs = callLogsRaw,
            callLogError = callLogError,
        )
    }

    /**
     * Groups rows by contact name (case-insensitive) so each person is shown as one card
     * containing all unique phone numbers. Rows with a blank name stay separate cards
     * titled by their phone number.
     */
    fun groupContacts(rows: List<RawBtContactRow>): List<PhoneBookContact> {
        class MutableGroup(
            val id: String,
            val name: String,
            val displayName: String,
            val sortLetter: String,
            val nameLetter: String,
            val numbers: MutableList<PhoneBookNumber> = mutableListOf(),
            val seenNumbers: MutableSet<String> = mutableSetOf(),
        )

        val groups = LinkedHashMap<String, MutableGroup>()

        for (row in rows) {
            val rawNumber = row.phoneNumber.trim()
            val strippedInput = row.stripSeparatorsNumber.trim()
            val chosenForDial = when {
                rawNumber.isNotEmpty() -> normalizeDialPhoneNumber(rawNumber)
                strippedInput.isNotEmpty() -> normalizeDialPhoneNumber(strippedInput)
                else -> ""
            }.ifBlank {
                normalizeDialPhoneNumber(strippedInput)
            }
            val displayNumber = rawNumber.ifBlank { strippedInput }
            if (displayNumber.isEmpty() && chosenForDial.isEmpty()) continue

            val stripped = strippedInput
                .ifBlank { digitsOnly(chosenForDial.ifBlank { displayNumber }) }
                .ifBlank { displayNumber }
            val numberKey = chosenForDial.ifBlank { digitsOnly(stripped) }.ifBlank { displayNumber }

            val cleanName = row.contactName.trim()
            val groupKey = if (cleanName.isNotEmpty()) {
                "name:${cleanName.lowercase(Locale.ROOT)}"
            } else {
                "num:$numberKey"
            }

            val group = groups.getOrPut(groupKey) {
                val displayName = cleanName.ifBlank { displayNumber }
                val letter = resolveSortLetter(row.firstLetter, displayName)
                MutableGroup(
                    id = groupKey,
                    name = cleanName,
                    displayName = displayName,
                    sortLetter = letter,
                    nameLetter = row.nameLetter.trim(),
                )
            }

            if (group.seenNumbers.add(numberKey)) {
                group.numbers.add(
                    PhoneBookNumber(
                        rawNumber = displayNumber,
                        dialNumber = chosenForDial,
                        strippedNumber = stripped,
                    ),
                )
            }
        }

        return groups.values
            .map { group ->
                PhoneBookContact(
                    id = group.id,
                    name = group.name,
                    displayName = group.displayName,
                    sortLetter = group.sortLetter,
                    nameLetter = group.nameLetter,
                    numbers = group.numbers.toList(),
                )
            }
            .sortedWith(
                compareBy<PhoneBookContact> { sortBucket(it.sortLetter) }
                    .thenBy { it.sortLetter }
                    .thenBy { it.displayName.lowercase(Locale.ROOT) }
                    .thenBy { it.nameLetter.lowercase(Locale.ROOT) },
            )
    }

    fun mapCallLogs(rows: List<RawBtCallLogRow>): List<PhoneBookCallLogEntry> {
        return rows.mapIndexedNotNull { index, row ->
            val number = row.phoneNumber.trim()
            val name = row.callLogName.trim()
            if (number.isEmpty() && name.isEmpty()) return@mapIndexedNotNull null
            val dial = normalizeDialPhoneNumber(number)
            val displayName = name.ifBlank { number }
            val rawTime = row.phoneTime.trim()
            val timeMillis = parseCallLogTimeMillis(rawTime)
            PhoneBookCallLogEntry(
                id = "${index}_${dial.ifBlank { number }}_${rawTime}",
                name = name,
                displayName = displayName,
                phoneNumber = number,
                dialNumber = dial,
                type = PhoneCallLogType.fromRaw(row.callLogType),
                rawType = row.callLogType,
                rawTime = rawTime,
                timeMillis = timeMillis,
            )
        }.sortedWith(
            compareByDescending<PhoneBookCallLogEntry> { it.timeMillis != null }
                .thenByDescending { it.timeMillis ?: Long.MIN_VALUE },
        )
    }

    fun filterContacts(
        contacts: List<PhoneBookContact>,
        query: String,
    ): List<PhoneBookContact> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return contacts
        val lowerQuery = trimmed.lowercase(Locale.ROOT)
        val digitQuery = digitsOnly(trimmed)
        return contacts.filter { contact ->
            contact.displayName.lowercase(Locale.ROOT).contains(lowerQuery) ||
                contact.nameLetter.lowercase(Locale.ROOT).contains(lowerQuery) ||
                contact.numbers.any { number ->
                    number.rawNumber.lowercase(Locale.ROOT).contains(lowerQuery) ||
                        number.strippedNumber.contains(trimmed) ||
                        (digitQuery.isNotEmpty() && digitsOnly(number.strippedNumber).contains(digitQuery))
                }
        }
    }

    fun filterCallLogs(
        callLogs: List<PhoneBookCallLogEntry>,
        query: String,
    ): List<PhoneBookCallLogEntry> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return callLogs
        val lowerQuery = trimmed.lowercase(Locale.ROOT)
        val digitQuery = digitsOnly(trimmed)
        return callLogs.filter { entry ->
            entry.displayName.lowercase(Locale.ROOT).contains(lowerQuery) ||
                entry.phoneNumber.lowercase(Locale.ROOT).contains(lowerQuery) ||
                (digitQuery.isNotEmpty() && digitsOnly(entry.phoneNumber).contains(digitQuery))
        }
    }

    fun parseCallLogTimeMillis(rawTime: String): Long? {
        val trimmed = rawTime.trim()
        if (trimmed.isEmpty()) return null
        trimmed.toLongOrNull()?.let { numeric ->
            return when {
                numeric in 1_000_000_000L..9_999_999_999L -> numeric * 1000L
                numeric in 100_000_000_000L..9_999_999_999_999L -> numeric
                trimmed.length == 14 -> parseDatePattern(trimmed, "yyyyMMddHHmmss")
                else -> null
            }
        }
        val patterns = listOf(
            "yyyy-MM-dd HH:mm:ss",
            "yyyy/MM/dd HH:mm:ss",
            "yyyy-MM-dd'T'HH:mm:ss",
            "dd.MM.yyyy HH:mm:ss",
            "yyyy-MM-dd HH:mm",
            "dd.MM.yyyy HH:mm",
        )
        for (pattern in patterns) {
            parseDatePattern(trimmed, pattern)?.let { return it }
        }
        return null
    }

    private fun parseDatePattern(value: String, pattern: String): Long? =
        runCatching {
            val fmt = SimpleDateFormat(pattern, Locale.US).apply { isLenient = false }
            fmt.parse(value)?.time
        }.getOrNull()

    fun encodeSnapshotJson(snapshot: PhoneBookSnapshot): String {
        val root = LinkedHashMap<String, Any?>()
        root["v"] = CACHE_VERSION
        root["syncedAtMs"] = snapshot.syncedAtMs
        root["rawContactRows"] = snapshot.rawContactRows
        root["deviceAddress"] = snapshot.deviceAddress
        root["deviceName"] = snapshot.deviceName
        root["callLogError"] = snapshot.callLogError
        root["contacts"] = snapshot.contacts.map { c ->
            linkedMapOf(
                "id" to c.id,
                "name" to c.name,
                "displayName" to c.displayName,
                "sortLetter" to c.sortLetter,
                "nameLetter" to c.nameLetter,
                "numbers" to c.numbers.map { n ->
                    linkedMapOf(
                        "raw" to n.rawNumber,
                        "dial" to n.dialNumber,
                        "stripped" to n.strippedNumber,
                    )
                },
            )
        }
        root["callLogs"] = snapshot.callLogs.map { l ->
            linkedMapOf(
                "id" to l.id,
                "name" to l.name,
                "displayName" to l.displayName,
                "number" to l.phoneNumber,
                "dial" to l.dialNumber,
                "rawType" to l.rawType,
                "rawTime" to l.rawTime,
                "timeMillis" to l.timeMillis,
            )
        }
        return MiniJson.stringify(root)
    }

    fun decodeSnapshotJson(jsonText: String): PhoneBookSnapshot? = runCatching {
        val root = MiniJson.parse(jsonText) as? Map<*, *> ?: return null
        val contacts = (root["contacts"] as? List<*>)?.mapNotNull { entry ->
            val map = entry as? Map<*, *> ?: return@mapNotNull null
            val numbers = (map["numbers"] as? List<*>)?.mapNotNull { num ->
                val nMap = num as? Map<*, *> ?: return@mapNotNull null
                val raw = (nMap["raw"] as? String).orEmpty()
                val dial = (nMap["dial"] as? String).orEmpty()
                val stripped = (nMap["stripped"] as? String).orEmpty()
                if (raw.isEmpty() && dial.isEmpty()) return@mapNotNull null
                PhoneBookNumber(rawNumber = raw, dialNumber = dial, strippedNumber = stripped)
            }.orEmpty()
            if (numbers.isEmpty()) return@mapNotNull null
            val name = (map["name"] as? String).orEmpty()
            val displayName = (map["displayName"] as? String).orEmpty().ifBlank {
                name.ifBlank { numbers.first().rawNumber }
            }
            PhoneBookContact(
                id = (map["id"] as? String).orEmpty().ifBlank { displayName },
                name = name,
                displayName = displayName,
                sortLetter = (map["sortLetter"] as? String).orEmpty()
                    .ifBlank { resolveSortLetter("", displayName) },
                nameLetter = (map["nameLetter"] as? String).orEmpty(),
                numbers = numbers,
            )
        }.orEmpty()

        val callLogs = (root["callLogs"] as? List<*>)?.mapNotNull { entry ->
            val map = entry as? Map<*, *> ?: return@mapNotNull null
            val number = (map["number"] as? String).orEmpty()
            val name = (map["name"] as? String).orEmpty()
            if (number.isEmpty() && name.isEmpty()) return@mapNotNull null
            val rawType = (map["rawType"] as? Number)?.toInt() ?: 0
            val rawTime = (map["rawTime"] as? String).orEmpty()
            val timeMillis = (map["timeMillis"] as? Number)?.toLong()
            PhoneBookCallLogEntry(
                id = (map["id"] as? String).orEmpty().ifBlank { "${number}_$rawTime" },
                name = name,
                displayName = (map["displayName"] as? String).orEmpty().ifBlank { name.ifBlank { number } },
                phoneNumber = number,
                dialNumber = (map["dial"] as? String).orEmpty().ifBlank { normalizeDialPhoneNumber(number) },
                type = PhoneCallLogType.fromRaw(rawType),
                rawType = rawType,
                rawTime = rawTime,
                timeMillis = timeMillis,
            )
        }.orEmpty()

        PhoneBookSnapshot(
            contacts = contacts,
            callLogs = callLogs,
            syncedAtMs = (root["syncedAtMs"] as? Number)?.toLong() ?: 0L,
            rawContactRows = (root["rawContactRows"] as? Number)?.toInt() ?: contacts.sumOf { it.numbers.size },
            deviceAddress = (root["deviceAddress"] as? String)?.takeIf { it.isNotBlank() },
            deviceName = (root["deviceName"] as? String)?.takeIf { it.isNotBlank() },
            callLogError = (root["callLogError"] as? String)?.takeIf { it.isNotBlank() },
        )
    }.getOrNull()

    internal fun digitsOnly(input: String): String =
        buildString(input.length) {
            for (c in input) {
                if (c in '0'..'9') append(c)
            }
        }

    private fun resolveSortLetter(rawFirstLetter: String, displayName: String): String {
        val candidate = rawFirstLetter.trim().firstOrNull()
            ?: displayName.trim().firstOrNull()
            ?: return "#"
        return if (candidate.isLetter()) candidate.uppercaseChar().toString() else "#"
    }

    private fun sortBucket(sortLetter: String): Int {
        val c = sortLetter.firstOrNull() ?: return 2
        return if (c.isLetter()) 0 else 1
    }
}

/**
 * Dependency-free JSON parser/serializer so [PhoneBookLogic] runs unchanged in pure JVM unit tests
 * without Robolectric or `org.json` stubs.
 */
internal object MiniJson {
    fun parse(text: String): Any? = Parser(text).parseRoot()

    fun stringify(value: Any?): String = buildString {
        writeValue(this, value)
    }

    private fun writeValue(sb: StringBuilder, value: Any?) {
        when (value) {
            null -> sb.append("null")
            is Boolean -> sb.append(if (value) "true" else "false")
            is Number -> sb.append(value.toString())
            is String -> writeString(sb, value)
            is Map<*, *> -> {
                sb.append('{')
                var first = true
                for ((k, v) in value) {
                    if (!first) sb.append(',')
                    first = false
                    writeString(sb, k.toString())
                    sb.append(':')
                    writeValue(sb, v)
                }
                sb.append('}')
            }
            is Iterable<*> -> {
                sb.append('[')
                var first = true
                for (item in value) {
                    if (!first) sb.append(',')
                    first = false
                    writeValue(sb, item)
                }
                sb.append(']')
            }
            else -> writeString(sb, value.toString())
        }
    }

    private fun writeString(sb: StringBuilder, value: String) {
        sb.append('"')
        for (c in value) {
            when (c) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> if (c.code < 0x20) {
                    sb.append(String.format(Locale.US, "\\u%04x", c.code))
                } else {
                    sb.append(c)
                }
            }
        }
        sb.append('"')
    }

    private class Parser(private val src: String) {
        private var pos = 0

        fun parseRoot(): Any? {
            skipWhitespace()
            val value = parseValue()
            skipWhitespace()
            if (pos != src.length) {
                throw IllegalArgumentException("Trailing JSON characters at $pos")
            }
            return value
        }

        private fun parseValue(): Any? {
            skipWhitespace()
            if (pos >= src.length) throw IllegalArgumentException("Unexpected end of JSON")
            return when (val c = src[pos]) {
                '{' -> parseObject()
                '[' -> parseArray()
                '"' -> parseString()
                't' -> parseLiteral("true", true)
                'f' -> parseLiteral("false", false)
                'n' -> parseLiteral("null", null)
                else -> if (c == '-' || c in '0'..'9') {
                    parseNumber()
                } else {
                    throw IllegalArgumentException("Unexpected character '$c' at $pos")
                }
            }
        }

        private fun parseObject(): Map<String, Any?> {
            pos++ // '{'
            val map = LinkedHashMap<String, Any?>()
            skipWhitespace()
            if (pos < src.length && src[pos] == '}') {
                pos++
                return map
            }
            while (true) {
                skipWhitespace()
                if (pos >= src.length || src[pos] != '"') {
                    throw IllegalArgumentException("Expected string key at $pos")
                }
                val key = parseString()
                skipWhitespace()
                if (pos >= src.length || src[pos] != ':') {
                    throw IllegalArgumentException("Expected ':' at $pos")
                }
                pos++
                val value = parseValue()
                map[key] = value
                skipWhitespace()
                if (pos >= src.length) throw IllegalArgumentException("Unterminated object")
                when (src[pos]) {
                    ',' -> pos++
                    '}' -> {
                        pos++
                        return map
                    }
                    else -> throw IllegalArgumentException("Expected ',' or '}' at $pos")
                }
            }
        }

        private fun parseArray(): List<Any?> {
            pos++ // '['
            val list = ArrayList<Any?>()
            skipWhitespace()
            if (pos < src.length && src[pos] == ']') {
                pos++
                return list
            }
            while (true) {
                list.add(parseValue())
                skipWhitespace()
                if (pos >= src.length) throw IllegalArgumentException("Unterminated array")
                when (src[pos]) {
                    ',' -> pos++
                    ']' -> {
                        pos++
                        return list
                    }
                    else -> throw IllegalArgumentException("Expected ',' or ']' at $pos")
                }
            }
        }

        private fun parseString(): String {
            pos++ // '"'
            val sb = StringBuilder()
            while (pos < src.length) {
                val c = src[pos++]
                if (c == '"') return sb.toString()
                if (c == '\\') {
                    if (pos >= src.length) throw IllegalArgumentException("Unterminated escape")
                    when (val esc = src[pos++]) {
                        '"' -> sb.append('"')
                        '\\' -> sb.append('\\')
                        '/' -> sb.append('/')
                        'b' -> sb.append('\b')
                        'f' -> sb.append('\u000C')
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        't' -> sb.append('\t')
                        'u' -> {
                            if (pos + 4 > src.length) throw IllegalArgumentException("Invalid \\u escape")
                            val hex = src.substring(pos, pos + 4)
                            pos += 4
                            sb.append(hex.toInt(16).toChar())
                        }
                        else -> throw IllegalArgumentException("Invalid escape '\\$esc'")
                    }
                } else {
                    sb.append(c)
                }
            }
            throw IllegalArgumentException("Unterminated string")
        }

        private fun parseLiteral(literal: String, value: Any?): Any? {
            if (!src.startsWith(literal, pos)) {
                throw IllegalArgumentException("Expected '$literal' at $pos")
            }
            pos += literal.length
            return value
        }

        private fun parseNumber(): Number {
            val start = pos
            if (src[pos] == '-') pos++
            while (pos < src.length && src[pos] in '0'..'9') pos++
            var isFloat = false
            if (pos < src.length && src[pos] == '.') {
                isFloat = true
                pos++
                while (pos < src.length && src[pos] in '0'..'9') pos++
            }
            if (pos < src.length && (src[pos] == 'e' || src[pos] == 'E')) {
                isFloat = true
                pos++
                if (pos < src.length && (src[pos] == '+' || src[pos] == '-')) pos++
                while (pos < src.length && src[pos] in '0'..'9') pos++
            }
            val token = src.substring(start, pos)
            return if (isFloat) token.toDouble() else token.toLong()
        }

        private fun skipWhitespace() {
            while (pos < src.length) {
                when (src[pos]) {
                    ' ', '\t', '\n', '\r' -> pos++
                    else -> return
                }
            }
        }
    }
}
