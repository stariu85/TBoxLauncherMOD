package vad.dashing.tbox

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DclLogRecorderRadioTestTest {

    private fun sampleSnapshot(
        audioSource: Int? = 2,
        freq: Int? = 10120,
        status: Int? = 0,
        fmParam: Int? = 10120,
    ) = DclLogRecorder.RadioTestSnapshot(
        audioSource = audioSource,
        freqInfoFreq = freq,
        freqInfoStatus = status,
        freqInfoValid = 1,
        freqInfoLevel = 45,
        freqInfoRev = 0,
        progLevel = 45,
        progRadioType = 1,
        progNoise = 12,
        progMultiPath = 3,
        progFreDeviation = 0,
        progRev = 0,
        fmParam = fmParam,
        fmBytesHex = "00 00 27 88",
        amParam = 531,
        amBytesHex = "00 00 02 13",
        mode154 = 1,
        research155 = 0,
        srcMode156 = 2,
        freqSts161 = 1,
    )

    @Test
    fun formatRadioTestActionBlock_includesButtonCommandReturnAndDiff() {
        val before = sampleSnapshot(audioSource = 1, freq = 10120, status = 0, fmParam = 10120)
        val after = sampleSnapshot(audioSource = 2, freq = 10240, status = 1, fmParam = 10240)

        val block = DclLogRecorder.formatRadioTestActionBlock(
            timestamp = "2026-12-17 14:30:00.123",
            buttonLabel = "SEEK_UP (2) — Поиск ▶",
            command = "canRadioSet(cmdType=2 [SEEK_UP], value=1)",
            huReturn = "canRadioSet(SEEK_UP=2, value=1) -> 0",
            execDurationMs = 3.45,
            mbCanAvailability = "Available",
            before = before,
            after = after,
        )

        assertTrue(block.contains("[BUTTON_PRESS]"))
        assertTrue(block.contains("Button: \"SEEK_UP (2) — Поиск ▶\""))
        assertTrue(block.contains("Command: canRadioSet(cmdType=2 [SEEK_UP], value=1)"))
        assertTrue(block.contains("HU Return: canRadioSet(SEEK_UP=2, value=1) -> 0 (exec=3.45 ms, mbCAN=Available)"))
        assertTrue(block.contains("HU Telemetry BEFORE:"))
        assertTrue(block.contains("HU Telemetry AFTER (+120 ms):"))
        assertTrue(block.contains("Changes (BEFORE -> AFTER):"))
        assertTrue(block.contains("AudioSource(1): 1 (eAUDIO_SOURCE_MEDIA) -> 2 (eAUDIO_SOURCE_RADIO)"))
        assertTrue(block.contains("FreqInfo(19).freq: 10120 -> 10240"))
        assertTrue(block.contains("FreqInfo(19).status: 0 -> 1"))
        assertTrue(block.contains("FM(158).param: 10120 -> 10240"))
    }

    @Test
    fun formatRadioTestActionBlock_handlesReadOnlyWithoutBefore() {
        val after = sampleSnapshot()

        val block = DclLogRecorder.formatRadioTestActionBlock(
            timestamp = "2026-12-17 14:30:05.000",
            buttonLabel = "Прочитать CAN (19 / 30 / 158 / 159)",
            command = "readExperimentalRadioSnapshot()",
            huReturn = "Read CAN snapshot",
            execDurationMs = 1.10,
            mbCanAvailability = "Available",
            before = null,
            after = after,
        )

        assertTrue(block.contains("HU Telemetry:"))
        assertFalse(block.contains("HU Telemetry BEFORE:"))
        assertFalse(block.contains("Changes (BEFORE -> AFTER):"))
    }

    @Test
    fun formatRadioTestActionBlock_reportsNoChangesWhenTelemetryIdentical() {
        val snap = sampleSnapshot()
        val block = DclLogRecorder.formatRadioTestActionBlock(
            timestamp = "2026-12-17 14:30:10.000",
            buttonLabel = "PARAM (10)",
            command = "canRadioSet(cmdType=10 [PARAM], value=1)",
            huReturn = "canRadioSet(PARAM=10, value=1) -> -1",
            execDurationMs = 2.00,
            mbCanAvailability = "Available",
            before = snap,
            after = snap,
        )

        assertTrue(block.contains("(no changes detected in CAN telemetry after 120 ms)"))
    }

    @Test
    fun formatRadioTestSelectionAndAsyncPushBlocks_formatCleanly() {
        val selectBlock = DclLogRecorder.formatRadioTestSelectionBlock(
            timestamp = "2026-12-17 14:31:00.000",
            controlLabel = "Аргумент value для canRadioSet(cmd, value)",
            selectedValue = "2",
            previousValue = "1",
        )
        assertTrue(selectBlock.contains("[UI_SELECT]"))
        assertTrue(selectBlock.contains("Selected value: 2 (was: 1)"))

        val pushBlock = DclLogRecorder.formatRadioTestAsyncPushBlock(
            timestamp = "2026-12-17 14:31:01.250",
            source = "eMBCAN_CFG_VEHICLE",
            modular = 4,
            rev = 0,
            item = 158,
            itemName = "eVEHICLE_FMRADIO_FREQUANCE_VALUE",
            value = 10120,
            prevValue = 10050,
        )
        assertTrue(pushBlock.contains("[HU_ASYNC_PUSH]"))
        assertTrue(pushBlock.contains("Property: 158 (eVEHICLE_FMRADIO_FREQUANCE_VALUE) | value=10120 (prev=10050)"))
    }

    @Test
    fun radioTestLogging_isInactiveByDefault() {
        assertFalse(DclLogRecorder.isRadioTestLoggingActive())
        DclLogRecorder.logRadioTestUiSelection("cmdValue", "2", "1")
        DclLogRecorder.logRadioTestAsyncPush("eMBCAN_CFG_AUDIO", 1, 0, 1, "SOURCE", 2, 1)
        DclLogRecorder.logRadioTestAction(
            buttonLabel = "test",
            command = "cmd",
            huReturn = "0",
            execDurationMs = 1.0,
            mbCanAvailability = "Unknown",
            before = null,
            after = null,
        )
        assertFalse(DclLogRecorder.isRadioTestLoggingActive())
    }
}
