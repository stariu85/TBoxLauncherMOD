package vad.dashing.tbox.phone

import java.text.SimpleDateFormat
import java.util.Locale

/**
 * Pure JVM logic for A9 `wt.bluetooth` phone book readiness checks, reload tracking,
 * grouping multi-number contacts, normalizing call log entries, searching, and cache JSON.
 */
internal object PhoneBookLogic {
    const val A9_SYNC_STATE_DONE = 2
    private const val CACHE_VERSION = 1

    fun a9BookReady(downloaded: Boolean?, syncState: Int?): Boolean =
        downloaded == true && syncState == A9_SYNC_STATE_DONE

    fun a9CallLogsReady(syncState: Int?): Boolean =
        syncState == null || syncState == A9_SYNC_STATE_DONE

    fun a9SawReload(
        beforeSize: Int,
        currentSize: Int,
        downloaded: Boolean?,
        syncState: Int?,
    ): Boolean =
        currentSize == 0 ||
            currentSize != beforeSize ||
            downloaded == false ||
            (syncState != null && syncState != A9_SYNC_STATE_DONE)

    fun a9ReloadComplete(
        sawReload: Boolean,
        downloaded: Boolean?,
        syncState: Int?,
    ): Boolean = sawReload && a9BookReady(downloaded, syncState)

    /**
     * Allows a reload request to complete once [graceMs] has passed with the book still ready,
     * so fast reloads between polls or unchanged phone books do not hit the full 30 s timeout.
     */
    fun a9ReloadSettledWithoutTransition(
        sawReload: Boolean,
        elapsedMs: Long,
        graceMs: Long,
        downloaded: Boolean?,
        syncState: Int?,
    ): Boolean = !sawReload && elapsedMs >= graceMs && a9BookReady(downloaded, syncState)

    /**
     * Keeps previously cached call logs when reading fresh call logs failed for the same phone,
     * while still accepting an empty list when the read itself succeeded (`callLogError == null`).
     */
    fun mergeCallLogsOnError(
        freshCallLogs: List<PhoneBookCallLogEntry>,
        callLogError: String?,
        previousCallLogs: List<PhoneBookCallLogEntry>?,
        sameDevice: Boolean,
    ): List<PhoneBookCallLogEntry> =
        if (callLogError != null && freshCallLogs.isEmpty() && sameDevice && !previousCallLogs.isNullOrEmpty()) {
            previousCallLogs
        } else {
            freshCallLogs
        }

    fun a9SnapshotConsistent(
        hfpAfter: Boolean,
        downloadedAfter: Boolean?,
        syncStateAfter: Int?,
        sizeBefore: Int,
        sizeAfter: Int,
        rowCount: Int,
    ): Boolean {
        if (!hfpAfter) return false
        if (!a9BookReady(downloadedAfter, syncStateAfter)) return false
        if (sizeBefore >= 0 && sizeAfter >= 0) {
            return sizeAfter == sizeBefore && rowCount == sizeAfter
        }
        return true
    }

    fun a9CallLogsConsistent(
        syncStateAfter: Int?,
        sizeBefore: Int,
        sizeAfter: Int,
        rowCount: Int,
    ): Boolean {
        if (!a9CallLogsReady(syncStateAfter)) return false
        if (sizeBefore >= 0 && sizeAfter >= 0) {
            return sizeAfter == sizeBefore && rowCount == sizeAfter
        }
        return true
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
            val number = row.phoneNumber.trim().ifBlank { row.stripSeparatorsNumber.trim() }
            val name = row.callLogName.trim()
            if (number.isEmpty() && name.isEmpty()) return@mapIndexedNotNull null
            val dial = normalizeDialPhoneNumber(number)
                .ifBlank { normalizeDialPhoneNumber(row.stripSeparatorsNumber) }
            val displayName = name.ifBlank { number }
            val rawTime = row.phoneTime.trim()
            val timeMillis = row.phoneTimeMillis?.takeIf { it > 0L } ?: parseCallLogTimeMillis(rawTime)
            PhoneBookCallLogEntry(
                id = "${index}_${dial.ifBlank { number }}_${timeMillis ?: rawTime}",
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
