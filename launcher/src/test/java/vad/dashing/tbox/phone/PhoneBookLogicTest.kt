package vad.dashing.tbox.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneBookLogicTest {

    @Test
    fun parseHelperOutputDecodesAsciiEscapedCyrillicAndCallLogs() {
        val raw = """
            WARNING: linker warning noise
            TBOX_BT_DUMP_BEGIN
            {"ok":true,"reportedContactSize":3,"reportedCallLogSize":2,"contacts":[{"n":"\u0410\u043b\u0435\u043a\u0441\u0435\u0439","p":"+7 999 111-22-33","s":"79991112233","l":"A","f":"\u0410"},{"n":"\u0430\u043b\u0435\u043a\u0441\u0435\u0439","p":"+7 (999) 444-55-66","s":"79994445566","l":"A","f":"\u0410"},{"n":"","p":"8-800-555-35-35","s":"88005553535","l":"","f":""}],"callLogs":[{"n":"\u041c\u0430\u043c\u0430","p":"+79001234567","t":1,"d":"2026-12-28 10:15:00"},{"n":"","p":"+79009876543","t":3,"d":"1766917000"}]}
            TBOX_BT_DUMP_END
        """.trimIndent()

        val result = PhoneBookLogic.parseHelperOutput(raw)
        assertTrue(result is PhoneBookLogic.DumpParseResult.Success)
        val ok = result as PhoneBookLogic.DumpParseResult.Success
        assertEquals(3, ok.rawContacts.size)
        assertEquals("Алексей", ok.rawContacts[0].contactName)
        assertEquals(2, ok.rawCallLogs.size)
        assertEquals(1, ok.rawCallLogs[0].callLogType)
        assertEquals(3, ok.rawCallLogs[1].callLogType)
        assertNull(ok.callLogError)
    }

    @Test
    fun parseHelperOutputMapsKnownErrorCodesAndMissingMarkers() {
        val noPhone = PhoneBookLogic.parseHelperOutput(
            "TBOX_BT_DUMP_BEGIN\n{\"ok\":false,\"error\":\"no_phone\"}\nTBOX_BT_DUMP_END",
        ) as PhoneBookLogic.DumpParseResult.Failure
        assertEquals(PhoneBookSyncError.NO_PHONE, noPhone.error)

        val notDownloaded = PhoneBookLogic.parseHelperOutput(
            "TBOX_BT_DUMP_BEGIN\n{\"ok\":false,\"error\":\"not_downloaded\"}\nTBOX_BT_DUMP_END",
        ) as PhoneBookLogic.DumpParseResult.Failure
        assertEquals(PhoneBookSyncError.NOT_DOWNLOADED, notDownloaded.error)

        val noMarkers = PhoneBookLogic.parseHelperOutput("garbage output")
            as PhoneBookLogic.DumpParseResult.Failure
        assertEquals(PhoneBookSyncError.PARSE_ERROR, noMarkers.error)
    }

    @Test
    fun groupContactsCombinesMultipleNumbersAndDeduplicatesSameNumber() {
        val rows = listOf(
            RawBtContactRow("Иван Петров", "+7 999 111-22-33", "79991112233", "IP", "И"),
            RawBtContactRow("иван петров", "+7 (999) 111-22-33", "79991112233", "IP", "И"),
            RawBtContactRow("Иван Петров", "+7 999 444-55-66", "79994445566", "IP", "И"),
            RawBtContactRow("", "8-800-555-35-35", "88005553535", "", ""),
            RawBtContactRow("Борис", "+7 901 000-00-01", "79010000001", "B", "Б"),
        )

        val grouped = PhoneBookLogic.groupContacts(rows)
        assertEquals(3, grouped.size)
        // Sorted: letter buckets first (Б, И), then '#' (number-only contact)
        assertEquals("Борис", grouped[0].displayName)
        assertEquals("Иван Петров", grouped[1].displayName)
        assertEquals(2, grouped[1].numbers.size)
        assertEquals("+79991112233", grouped[1].numbers[0].dialNumber)
        assertEquals("+79994445566", grouped[1].numbers[1].dialNumber)
        assertEquals("", grouped[2].name)
        assertEquals("8-800-555-35-35", grouped[2].displayName)
        assertEquals("#", grouped[2].sortLetter)
    }

    @Test
    fun filterContactsAndCallLogsMatchesNameAndDigits() {
        val contacts = PhoneBookLogic.groupContacts(
            listOf(
                RawBtContactRow("Сергей", "+7 (916) 123-45-67", "79161234567", "S", "С"),
                RawBtContactRow("Анна", "+7 903 777-88-99", "79037778899", "A", "А"),
            ),
        )
        assertEquals(1, PhoneBookLogic.filterContacts(contacts, "серг").size)
        assertEquals(1, PhoneBookLogic.filterContacts(contacts, "77788").size)
        assertEquals(2, PhoneBookLogic.filterContacts(contacts, " ").size)

        val logs = PhoneBookLogic.mapCallLogs(
            listOf(
                RawBtCallLogRow("Сергей", "+7 916 123-45-67", 2, "2026-12-28 08:00:00"),
                RawBtCallLogRow("", "+7 903 777-88-99", 3, "2026-12-28 09:00:00"),
            ),
        )
        // Newest call first
        assertEquals("+7 903 777-88-99", logs[0].phoneNumber)
        assertEquals(PhoneCallLogType.MISSED, logs[0].type)
        assertEquals(PhoneCallLogType.OUTGOING, logs[1].type)
        assertEquals(1, PhoneBookLogic.filterCallLogs(logs, "916123").size)
    }

    @Test
    fun snapshotJsonRoundTripPreservesContactsCallLogsAndMetadata() {
        val original = PhoneBookSnapshot(
            contacts = PhoneBookLogic.groupContacts(
                listOf(
                    RawBtContactRow("Дмитрий \"Дом\"", "+7 900 111-22-33", "79001112233", "D", "Д"),
                    RawBtContactRow("Дмитрий \"Дом\"", "+7 900 444-55-66", "79004445566", "D", "Д"),
                ),
            ),
            callLogs = PhoneBookLogic.mapCallLogs(
                listOf(
                    RawBtCallLogRow("Дмитрий", "+7 900 111-22-33", 1, "2026-12-28 12:30:00"),
                ),
            ),
            syncedAtMs = 1766917200000L,
            rawContactRows = 2,
            deviceAddress = "AA:BB:CC:DD:EE:FF",
            deviceName = "Artem Phone",
            callLogError = "partial",
        )

        val encoded = PhoneBookLogic.encodeSnapshotJson(original)
        val decoded = PhoneBookLogic.decodeSnapshotJson(encoded)
        assertNotNull(decoded)
        assertEquals(original, decoded)
    }
}
