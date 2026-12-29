package vad.dashing.tbox.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneBookLogicTest {

    @Test
    fun a9ReadinessChecksRequireDownloadedAndDoneState() {
        assertTrue(PhoneBookLogic.a9BookReady(downloaded = true, syncState = 2))
        assertFalse(PhoneBookLogic.a9BookReady(downloaded = false, syncState = 2))
        assertFalse(PhoneBookLogic.a9BookReady(downloaded = true, syncState = 1))
        assertFalse(PhoneBookLogic.a9BookReady(downloaded = true, syncState = -1))
        assertFalse(PhoneBookLogic.a9BookReady(downloaded = null, syncState = 2))
        assertFalse(PhoneBookLogic.a9BookReady(downloaded = true, syncState = null))

        assertTrue(PhoneBookLogic.a9CallLogsReady(syncState = 2))
        assertTrue(PhoneBookLogic.a9CallLogsReady(syncState = null))
        assertFalse(PhoneBookLogic.a9CallLogsReady(syncState = 1))
        assertFalse(PhoneBookLogic.a9CallLogsReady(syncState = -1))
    }

    @Test
    fun a9ReloadTrackingRequiresObservedReloadCycleBeforeCompletion() {
        // Still showing previous ready state -> reload not observed and not complete
        assertFalse(PhoneBookLogic.a9SawReload(beforeSize = 529, currentSize = 529, downloaded = true, syncState = 2))
        assertFalse(PhoneBookLogic.a9ReloadComplete(sawReload = false, downloaded = true, syncState = 2))

        // Saw transition: syncState -> -1 / 1, downloaded -> false, size -> 0 or different
        assertTrue(PhoneBookLogic.a9SawReload(beforeSize = 529, currentSize = 529, downloaded = true, syncState = -1))
        assertTrue(PhoneBookLogic.a9SawReload(beforeSize = 529, currentSize = 529, downloaded = true, syncState = 1))
        assertTrue(PhoneBookLogic.a9SawReload(beforeSize = 529, currentSize = 529, downloaded = false, syncState = 2))
        assertTrue(PhoneBookLogic.a9SawReload(beforeSize = 529, currentSize = 0, downloaded = true, syncState = 2))
        assertTrue(PhoneBookLogic.a9SawReload(beforeSize = 529, currentSize = 530, downloaded = true, syncState = 2))

        // Reload in progress is not yet complete
        assertFalse(PhoneBookLogic.a9ReloadComplete(sawReload = true, downloaded = true, syncState = 1))
        assertFalse(PhoneBookLogic.a9ReloadComplete(sawReload = true, downloaded = false, syncState = 2))

        // Returned to downloaded=true and syncState=2 after observing reload
        assertTrue(PhoneBookLogic.a9ReloadComplete(sawReload = true, downloaded = true, syncState = 2))
    }

    @Test
    fun a9ReloadSettledWithoutTransitionWaitsForGraceWindowAndReadyState() {
        // Before grace window -> do not complete yet
        assertFalse(
            PhoneBookLogic.a9ReloadSettledWithoutTransition(
                sawReload = false,
                elapsedMs = 2_999L,
                graceMs = 3_000L,
                downloaded = true,
                syncState = 2,
            ),
        )
        // After grace window with ready state -> fast/unchanged reload may complete
        assertTrue(
            PhoneBookLogic.a9ReloadSettledWithoutTransition(
                sawReload = false,
                elapsedMs = 3_000L,
                graceMs = 3_000L,
                downloaded = true,
                syncState = 2,
            ),
        )
        // Not ready -> never settle
        assertFalse(
            PhoneBookLogic.a9ReloadSettledWithoutTransition(
                sawReload = false,
                elapsedMs = 5_000L,
                graceMs = 3_000L,
                downloaded = false,
                syncState = 2,
            ),
        )
        assertFalse(
            PhoneBookLogic.a9ReloadSettledWithoutTransition(
                sawReload = false,
                elapsedMs = 5_000L,
                graceMs = 3_000L,
                downloaded = true,
                syncState = 1,
            ),
        )
        // Transition already observed -> handled by a9ReloadComplete instead
        assertFalse(
            PhoneBookLogic.a9ReloadSettledWithoutTransition(
                sawReload = true,
                elapsedMs = 5_000L,
                graceMs = 3_000L,
                downloaded = true,
                syncState = 2,
            ),
        )
    }

    @Test
    fun mergeCallLogsOnErrorKeepsCachedLogsOnlyOnErrorForSameDevice() {
        val cached = PhoneBookLogic.mapCallLogs(
            listOf(RawBtCallLogRow("Сергей", "+7 916 123-45-67", 1, "1766910000000", phoneTimeMillis = 1766910000000L)),
        )
        val fresh = PhoneBookLogic.mapCallLogs(
            listOf(RawBtCallLogRow("Анна", "+7 903 777-88-99", 2, "1766913600000", phoneTimeMillis = 1766913600000L)),
        )

        // Error + empty fresh + same device -> preserve cached
        assertEquals(
            cached,
            PhoneBookLogic.mergeCallLogsOnError(
                freshCallLogs = emptyList(),
                callLogError = "syncState=1",
                previousCallLogs = cached,
                sameDevice = true,
            ),
        )
        // Error + different device -> do NOT leak previous phone's call logs
        assertEquals(
            emptyList<PhoneBookCallLogEntry>(),
            PhoneBookLogic.mergeCallLogsOnError(
                freshCallLogs = emptyList(),
                callLogError = "syncState=1",
                previousCallLogs = cached,
                sameDevice = false,
            ),
        )
        // No error + empty fresh -> legitimately empty call log list replaces cache
        assertEquals(
            emptyList<PhoneBookCallLogEntry>(),
            PhoneBookLogic.mergeCallLogsOnError(
                freshCallLogs = emptyList(),
                callLogError = null,
                previousCallLogs = cached,
                sameDevice = true,
            ),
        )
        // Non-empty fresh always wins
        assertEquals(
            fresh,
            PhoneBookLogic.mergeCallLogsOnError(
                freshCallLogs = fresh,
                callLogError = "partial",
                previousCallLogs = cached,
                sameDevice = true,
            ),
        )
    }

    @Test
    fun a9ConsistencyChecksRejectMidSyncSnapshotsAndDisconnects() {
        assertTrue(
            PhoneBookLogic.a9SnapshotConsistent(
                hfpAfter = true,
                downloadedAfter = true,
                syncStateAfter = 2,
                sizeBefore = 529,
                sizeAfter = 529,
                rowCount = 529,
            ),
        )
        assertFalse(
            PhoneBookLogic.a9SnapshotConsistent(
                hfpAfter = false,
                downloadedAfter = true,
                syncStateAfter = 2,
                sizeBefore = 529,
                sizeAfter = 529,
                rowCount = 529,
            ),
        )
        assertFalse(
            PhoneBookLogic.a9SnapshotConsistent(
                hfpAfter = true,
                downloadedAfter = true,
                syncStateAfter = 1,
                sizeBefore = 529,
                sizeAfter = 529,
                rowCount = 529,
            ),
        )
        assertFalse(
            PhoneBookLogic.a9SnapshotConsistent(
                hfpAfter = true,
                downloadedAfter = true,
                syncStateAfter = 2,
                sizeBefore = 529,
                sizeAfter = 530,
                rowCount = 529,
            ),
        )
        assertFalse(
            PhoneBookLogic.a9SnapshotConsistent(
                hfpAfter = true,
                downloadedAfter = true,
                syncStateAfter = 2,
                sizeBefore = 529,
                sizeAfter = 529,
                rowCount = 500,
            ),
        )

        assertTrue(
            PhoneBookLogic.a9CallLogsConsistent(
                syncStateAfter = 2,
                sizeBefore = 12,
                sizeAfter = 12,
                rowCount = 12,
            ),
        )
        assertFalse(
            PhoneBookLogic.a9CallLogsConsistent(
                syncStateAfter = 1,
                sizeBefore = 12,
                sizeAfter = 12,
                rowCount = 12,
            ),
        )
        assertFalse(
            PhoneBookLogic.a9CallLogsConsistent(
                syncStateAfter = 2,
                sizeBefore = 12,
                sizeAfter = 13,
                rowCount = 12,
            ),
        )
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
    fun mapCallLogsUsesEpochMillisAndStripSeparatorsFallback() {
        val logs = PhoneBookLogic.mapCallLogs(
            listOf(
                RawBtCallLogRow(
                    callLogName = "Сергей",
                    phoneNumber = "+7 916 123-45-67",
                    callLogType = 2,
                    phoneTime = "1766910000000",
                    stripSeparatorsNumber = "79161234567",
                    phoneTimeMillis = 1766910000000L,
                ),
                RawBtCallLogRow(
                    callLogName = "",
                    phoneNumber = "",
                    callLogType = 3,
                    phoneTime = "1766913600000",
                    stripSeparatorsNumber = "+79037778899",
                    phoneTimeMillis = 1766913600000L,
                ),
                RawBtCallLogRow(
                    callLogName = "Мама",
                    phoneNumber = "+7 900 111-22-33",
                    callLogType = 1,
                    phoneTime = "2025-12-28 08:00:00",
                ),
            ),
        )
        assertEquals(3, logs.size)
        assertEquals(1766913600000L, logs[0].timeMillis)
        assertEquals("+79037778899", logs[0].phoneNumber)
        assertEquals("+79037778899", logs[0].displayName)
        assertEquals(PhoneCallLogType.MISSED, logs[0].type)
        assertEquals(1766910000000L, logs[1].timeMillis)
        assertEquals(PhoneCallLogType.OUTGOING, logs[1].type)
        assertEquals(PhoneCallLogType.INCOMING, logs[2].type)
        assertNotNull(logs[2].timeMillis)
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
                    RawBtCallLogRow(
                        callLogName = "Дмитрий",
                        phoneNumber = "+7 900 111-22-33",
                        callLogType = 1,
                        phoneTime = "1766917200000",
                        stripSeparatorsNumber = "79001112233",
                        phoneTimeMillis = 1766917200000L,
                    ),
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
