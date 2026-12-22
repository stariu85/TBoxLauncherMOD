package vad.dashing.tbox.ui.launcher

import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TripReportResetPolicyTest {

    private val zone: ZoneId = ZoneId.of("Europe/Moscow")

    private fun epochMs(year: Int, month: Int, day: Int, hour: Int = 8, minute: Int = 0): Long =
        LocalDateTime.of(year, month, day, hour, minute).atZone(zone).toInstant().toEpochMilli()

    @Test
    fun manualModeNeverAutoResets() {
        val eval = TripReportResetPolicy.evaluate(
            mode = TripReportResetMode.MANUAL,
            lastPeriodKey = "2026-01-01",
            nowEpochMs = epochMs(2026, 12, 23, 9, 0),
            isFreshBoot = true,
            isTripActive = false,
            zoneId = zone,
        )
        assertEquals(TripReportResetPolicy.ResetDecision.KEEP, eval.decision)
        assertNull(eval.periodKey)
        assertNull(TripReportResetPolicy.periodKey(TripReportResetMode.MANUAL, epochMs(2026, 12, 23), zone))
    }

    @Test
    fun dailyModeInitializesBaselineWithoutResetting() {
        val now = epochMs(2026, 12, 22, 18, 30)
        val eval = TripReportResetPolicy.evaluate(
            mode = TripReportResetMode.END_OF_DAY,
            lastPeriodKey = null,
            nowEpochMs = now,
            isFreshBoot = true,
            isTripActive = false,
            zoneId = zone,
        )
        assertEquals(TripReportResetPolicy.ResetDecision.INITIALIZE_BASELINE, eval.decision)
        assertEquals("2026-12-22", eval.periodKey)
    }

    @Test
    fun dailyModeDoesNotResetTwiceOnSameDay() {
        val eval = TripReportResetPolicy.evaluate(
            mode = TripReportResetMode.END_OF_DAY,
            lastPeriodKey = "2026-12-22",
            nowEpochMs = epochMs(2026, 12, 22, 23, 59),
            isFreshBoot = true,
            isTripActive = false,
            zoneId = zone,
        )
        assertEquals(TripReportResetPolicy.ResetDecision.KEEP, eval.decision)
        assertEquals("2026-12-22", eval.periodKey)
    }

    @Test
    fun dailyModeResetsOnFreshBootInNewDayEvenIfEngineAlreadyStarted() {
        val eval = TripReportResetPolicy.evaluate(
            mode = TripReportResetMode.END_OF_DAY,
            lastPeriodKey = "2026-12-22",
            nowEpochMs = epochMs(2026, 12, 23, 7, 15),
            isFreshBoot = true,
            isTripActive = true,
            zoneId = zone,
        )
        assertEquals(TripReportResetPolicy.ResetDecision.RESET, eval.decision)
        assertEquals("2026-12-23", eval.periodKey)
    }

    @Test
    fun dailyModeDefersResetDuringOvernightTripOnSameBoot() {
        val eval = TripReportResetPolicy.evaluate(
            mode = TripReportResetMode.END_OF_DAY,
            lastPeriodKey = "2026-12-22",
            nowEpochMs = epochMs(2026, 12, 23, 0, 20),
            isFreshBoot = false,
            isTripActive = true,
            zoneId = zone,
        )
        assertEquals(TripReportResetPolicy.ResetDecision.DEFER_ACTIVE_TRIP, eval.decision)
        assertEquals("2026-12-22", eval.periodKey)
    }

    @Test
    fun monthlyModeKeepsDataWithinSameMonthAndResetsOnNewMonthBoot() {
        val midMonth = TripReportResetPolicy.evaluate(
            mode = TripReportResetMode.END_OF_MONTH,
            lastPeriodKey = "2026-11",
            nowEpochMs = epochMs(2026, 11, 30, 22, 0),
            isFreshBoot = true,
            isTripActive = false,
            zoneId = zone,
        )
        assertEquals(TripReportResetPolicy.ResetDecision.KEEP, midMonth.decision)
        assertEquals("2026-11", midMonth.periodKey)

        val newMonthOvernightTrip = TripReportResetPolicy.evaluate(
            mode = TripReportResetMode.END_OF_MONTH,
            lastPeriodKey = "2026-11",
            nowEpochMs = epochMs(2026, 12, 1, 0, 10),
            isFreshBoot = false,
            isTripActive = true,
            zoneId = zone,
        )
        assertEquals(TripReportResetPolicy.ResetDecision.DEFER_ACTIVE_TRIP, newMonthOvernightTrip.decision)

        val newMonthBoot = TripReportResetPolicy.evaluate(
            mode = TripReportResetMode.END_OF_MONTH,
            lastPeriodKey = "2026-11",
            nowEpochMs = epochMs(2026, 12, 1, 8, 5),
            isFreshBoot = true,
            isTripActive = false,
            zoneId = zone,
        )
        assertEquals(TripReportResetPolicy.ResetDecision.RESET, newMonthBoot.decision)
        assertEquals("2026-12", newMonthBoot.periodKey)
    }

    @Test
    fun uncalibratedClockBeforeMinValidYearIsIgnored() {
        val unsynced = epochMs(2020, 1, 1, 0, 0)
        assertFalse(TripReportResetPolicy.isValidWallTime(unsynced, zone))
        assertNull(TripReportResetPolicy.periodKey(TripReportResetMode.END_OF_DAY, unsynced, zone))

        val eval = TripReportResetPolicy.evaluate(
            mode = TripReportResetMode.END_OF_DAY,
            lastPeriodKey = "2026-12-22",
            nowEpochMs = unsynced,
            isFreshBoot = true,
            isTripActive = false,
            zoneId = zone,
        )
        assertEquals(TripReportResetPolicy.ResetDecision.KEEP, eval.decision)
        assertEquals("2026-12-22", eval.periodKey)
    }

    @Test
    fun backwardClockJumpDoesNotReset() {
        val eval = TripReportResetPolicy.evaluate(
            mode = TripReportResetMode.END_OF_DAY,
            lastPeriodKey = "2026-12-22",
            nowEpochMs = epochMs(2026, 12, 20, 10, 0),
            isFreshBoot = true,
            isTripActive = false,
            zoneId = zone,
        )
        assertEquals(TripReportResetPolicy.ResetDecision.KEEP, eval.decision)
        assertEquals("2026-12-22", eval.periodKey)
    }

    @Test
    fun malformedBaselineReinitializesWithoutResetting() {
        val eval = TripReportResetPolicy.evaluate(
            mode = TripReportResetMode.END_OF_DAY,
            lastPeriodKey = "2026-12",
            nowEpochMs = epochMs(2026, 12, 23, 9, 0),
            isFreshBoot = true,
            isTripActive = false,
            zoneId = zone,
        )
        assertEquals(TripReportResetPolicy.ResetDecision.INITIALIZE_BASELINE, eval.decision)
        assertEquals("2026-12-23", eval.periodKey)
        assertTrue(TripReportResetPolicy.isPeriodFormatValid(TripReportResetMode.END_OF_DAY, "2026-12-23"))
        assertFalse(TripReportResetPolicy.isPeriodFormatValid(TripReportResetMode.END_OF_DAY, "2026-12"))
    }
}
