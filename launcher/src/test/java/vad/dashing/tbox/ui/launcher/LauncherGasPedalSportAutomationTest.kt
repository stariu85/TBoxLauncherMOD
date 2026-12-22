package vad.dashing.tbox.ui.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LauncherGasPedalSportAutomationTest {

    @Test
    fun highPedalEntersSportAndLowPedalReturnsToNorAfterDelay() {
        val machine = GasPedalSportStateMachine()
        assertEquals(
            GasPedalSportAction.TURN_ON_SPORT,
            machine.evaluate(
                modeLabel = "NOR",
                pedalPercent = 80f,
                nowElapsedMs = 1_000L,
                enabled = true,
                sportThresholdPercent = 70,
                norThresholdPercent = 20,
                norDelaySeconds = 5,
                onlyEcoNor = true,
            ),
        )
        assertNull(machine.nextNorDeadlineElapsedMs)

        // The automatic SPORT is now visible.
        assertEquals(
            GasPedalSportAction.NONE,
            machine.evaluate("SPT", 80f, 2_000L, true, 70, 20, 5, true),
        )
        assertEquals(
            GasPedalSportAction.NONE,
            machine.evaluate("SPT", 10f, 3_000L, true, 70, 20, 5, true),
        )
        assertEquals(8_000L, machine.nextNorDeadlineElapsedMs)
        assertEquals(
            GasPedalSportAction.NONE,
            machine.evaluate("SPT", 10f, 7_999L, true, 70, 20, 5, true),
        )
        assertEquals(
            GasPedalSportAction.TURN_ON_NOR,
            machine.evaluate("SPT", 10f, 8_000L, true, 70, 20, 5, true),
        )
        assertNull(machine.nextNorDeadlineElapsedMs)

        // Once NOR is observed, the automatic SPORT ownership is released.
        assertEquals(
            GasPedalSportAction.NONE,
            machine.evaluate("NOR", 10f, 9_000L, true, 70, 20, 5, true),
        )
    }

    @Test
    fun pedalRisingBeforeTheDelayExpiresCancelsReturnToNor() {
        val machine = GasPedalSportStateMachine()
        machine.evaluate("NOR", 80f, 1_000L, true, 70, 20, 5, true)
        machine.evaluate("SPT", 80f, 2_000L, true, 70, 20, 5, true)
        machine.evaluate("SPT", 10f, 3_000L, true, 70, 20, 5, true)
        assertEquals(8_000L, machine.nextNorDeadlineElapsedMs)

        assertEquals(
            GasPedalSportAction.NONE,
            machine.evaluate("SPT", 25f, 4_000L, true, 70, 20, 5, true),
        )
        assertNull(machine.nextNorDeadlineElapsedMs)

        // A new low-pedal interval starts a fresh delay.
        machine.evaluate("SPT", 10f, 5_000L, true, 70, 20, 5, true)
        assertEquals(10_000L, machine.nextNorDeadlineElapsedMs)
    }

    @Test
    fun manuallySelectedSportIsNeverSwitchedBackToNor() {
        val machine = GasPedalSportStateMachine()
        // No automatic SPORT ownership ever existed.
        assertEquals(
            GasPedalSportAction.NONE,
            machine.evaluate("SPT", 0f, 1_000L, true, 70, 20, 5, true),
        )
        assertEquals(
            GasPedalSportAction.NONE,
            machine.evaluate("SPT", 0f, 100_000L, true, 70, 20, 5, true),
        )
        assertNull(machine.nextNorDeadlineElapsedMs)

        // A manual selection also cancels an automation-owned SPORT.
        val owned = GasPedalSportStateMachine()
        owned.evaluate("NOR", 80f, 1_000L, true, 70, 20, 5, true)
        owned.evaluate("SPT", 80f, 2_000L, true, 70, 20, 5, true)
        owned.evaluate("SPT", 10f, 3_000L, true, 70, 20, 5, true)
        owned.noteManualDriveModeSelection(4_000L)
        assertNull(owned.nextNorDeadlineElapsedMs)
        assertEquals(
            GasPedalSportAction.NONE,
            owned.evaluate("SPT", 0f, 100_000L, true, 70, 20, 5, true),
        )
    }

    @Test
    fun manualSelectionGraceCoversCanStateLag() {
        val machine = GasPedalSportStateMachine()
        machine.noteManualDriveModeSelection(1_000L)
        // The state still shows the old mode while the manual SPORT command is in flight.
        assertEquals(
            GasPedalSportAction.NONE,
            machine.evaluate("NOR", 80f, 2_500L, true, 70, 20, 5, true),
        )
        // After the grace period the resulting manual SPORT is protected.
        assertEquals(
            GasPedalSportAction.NONE,
            machine.evaluate("SPT", 0f, 4_000L, true, 70, 20, 5, true),
        )
        // Automation resumes after the user leaves the manual SPORT.
        assertEquals(
            GasPedalSportAction.TURN_ON_SPORT,
            machine.evaluate("NOR", 80f, 5_000L, true, 70, 20, 5, true),
        )
    }

    @Test
    fun onlyEcoNorGuardBlocksSportFromOtherManualModes() {
        val guarded = GasPedalSportStateMachine()
        assertEquals(
            GasPedalSportAction.NONE,
            guarded.evaluate("SNOW", 95f, 1_000L, true, 70, 20, 5, true),
        )
        assertEquals(
            GasPedalSportAction.NONE,
            guarded.evaluate("SPT", 95f, 100_000L, true, 70, 20, 5, true),
        )

        val unguarded = GasPedalSportStateMachine()
        assertEquals(
            GasPedalSportAction.TURN_ON_SPORT,
            unguarded.evaluate("SNOW", 95f, 1_000L, true, 70, 20, 5, false),
        )
    }

    @Test
    fun ecoLowPedalDoesNotScheduleNorWithoutReleaseEdge() {
        val machine = GasPedalSportStateMachine()
        // Automation is enabled while the pedal is already below the threshold:
        // there was no crossing, so no NOR transition is scheduled.
        assertEquals(
            GasPedalSportAction.NONE,
            machine.evaluate("ECO", 10f, 1_000L, true, 70, 20, 5, true),
        )
        assertNull(machine.nextNorDeadlineElapsedMs)
        assertEquals(
            GasPedalSportAction.NONE,
            machine.evaluate("ECO", 10f, 100_000L, true, 70, 20, 5, true),
        )
        assertNull(machine.nextNorDeadlineElapsedMs)

        // Reaching the lower threshold arms the release edge; dropping below starts
        // the delay exactly once.
        assertEquals(
            GasPedalSportAction.NONE,
            machine.evaluate("ECO", 20f, 101_000L, true, 70, 20, 5, true),
        )
        assertNull(machine.nextNorDeadlineElapsedMs)
        assertEquals(
            GasPedalSportAction.NONE,
            machine.evaluate("ECO", 10f, 102_000L, true, 70, 20, 5, true),
        )
        assertEquals(107_000L, machine.nextNorDeadlineElapsedMs)
        assertEquals(
            GasPedalSportAction.NONE,
            machine.evaluate("ECO", 10f, 106_999L, true, 70, 20, 5, true),
        )
        assertEquals(
            GasPedalSportAction.TURN_ON_NOR,
            machine.evaluate("ECO", 10f, 107_000L, true, 70, 20, 5, true),
        )
        assertNull(machine.nextNorDeadlineElapsedMs)

        // Staying below the threshold must not start another delay.
        assertEquals(
            GasPedalSportAction.NONE,
            machine.evaluate("ECO", 10f, 120_000L, true, 70, 20, 5, true),
        )
        assertNull(machine.nextNorDeadlineElapsedMs)
    }

    @Test
    fun zeroDelayReleaseEdgeIsImmediateAndOneShot() {
        val immediate = GasPedalSportStateMachine()
        assertEquals(
            GasPedalSportAction.NONE,
            immediate.evaluate("ECO", 20f, 1_000L, true, 70, 20, 0, true),
        )
        assertEquals(
            GasPedalSportAction.TURN_ON_NOR,
            immediate.evaluate("ECO", 10f, 2_000L, true, 70, 20, 0, true),
        )
        assertNull(immediate.nextNorDeadlineElapsedMs)
        assertEquals(
            GasPedalSportAction.NONE,
            immediate.evaluate("ECO", 10f, 3_000L, true, 70, 20, 0, true),
        )
        assertNull(immediate.nextNorDeadlineElapsedMs)
    }

    @Test
    fun returningToEcoWithPedalStillLowDoesNotRetriggerNor() {
        val machine = GasPedalSportStateMachine()
        assertEquals(
            GasPedalSportAction.TURN_ON_SPORT,
            machine.evaluate("NOR", 80f, 1_000L, true, 70, 20, 5, true),
        )
        assertEquals(
            GasPedalSportAction.NONE,
            machine.evaluate("SPT", 80f, 2_000L, true, 70, 20, 5, true),
        )
        assertEquals(
            GasPedalSportAction.NONE,
            machine.evaluate("SPT", 10f, 3_000L, true, 70, 20, 5, true),
        )
        assertEquals(
            GasPedalSportAction.TURN_ON_NOR,
            machine.evaluate("SPT", 10f, 8_000L, true, 70, 20, 5, true),
        )
        assertEquals(
            GasPedalSportAction.NONE,
            machine.evaluate("NOR", 10f, 9_000L, true, 70, 20, 5, true),
        )

        // ECO is selected again while the pedal is still released. The release edge
        // was consumed by the NOR command, so the automation must leave ECO alone.
        assertEquals(
            GasPedalSportAction.NONE,
            machine.evaluate("ECO", 10f, 10_000L, true, 70, 20, 5, true),
        )
        assertNull(machine.nextNorDeadlineElapsedMs)
        assertEquals(
            GasPedalSportAction.NONE,
            machine.evaluate("ECO", 10f, 30_000L, true, 70, 20, 5, true),
        )
        assertNull(machine.nextNorDeadlineElapsedMs)

        // The same applies to a manual ECO selection while the pedal stays low.
        machine.noteManualDriveModeSelection(31_000L)
        assertEquals(
            GasPedalSportAction.NONE,
            machine.evaluate("ECO", 10f, 31_500L, true, 70, 20, 5, true),
        )
        assertEquals(
            GasPedalSportAction.NONE,
            machine.evaluate("ECO", 10f, 40_000L, true, 70, 20, 5, true),
        )
        assertEquals(
            GasPedalSportAction.NONE,
            machine.evaluate("ECO", 10f, 90_000L, true, 70, 20, 5, true),
        )
        assertNull(machine.nextNorDeadlineElapsedMs)
    }

    @Test
    fun manualEcoSelectionCancelsPendingNorSwitch() {
        val machine = GasPedalSportStateMachine()
        assertEquals(
            GasPedalSportAction.NONE,
            machine.evaluate("ECO", 30f, 1_000L, true, 70, 20, 5, true),
        )
        assertEquals(
            GasPedalSportAction.NONE,
            machine.evaluate("ECO", 10f, 2_000L, true, 70, 20, 5, true),
        )
        assertEquals(7_000L, machine.nextNorDeadlineElapsedMs)

        machine.noteManualDriveModeSelection(3_000L)
        assertNull(machine.nextNorDeadlineElapsedMs)
        assertEquals(
            GasPedalSportAction.NONE,
            machine.evaluate("ECO", 10f, 4_000L, true, 70, 20, 5, true),
        )
        assertEquals(
            GasPedalSportAction.NONE,
            machine.evaluate("ECO", 10f, 100_000L, true, 70, 20, 5, true),
        )
        assertNull(machine.nextNorDeadlineElapsedMs)
    }

    @Test
    fun releaseEdgeSurvivesSportObservationLag() {
        val machine = GasPedalSportStateMachine()
        assertEquals(
            GasPedalSportAction.TURN_ON_SPORT,
            machine.evaluate("NOR", 80f, 1_000L, true, 70, 20, 5, true),
        )
        // The pedal is released while CAN still reports the old NOR mode.
        assertEquals(
            GasPedalSportAction.NONE,
            machine.evaluate("NOR", 10f, 2_000L, true, 70, 20, 5, true),
        )
        assertEquals(
            GasPedalSportAction.NONE,
            machine.evaluate("SPT", 10f, 3_000L, true, 70, 20, 5, true),
        )
        assertEquals(8_000L, machine.nextNorDeadlineElapsedMs)
        assertEquals(
            GasPedalSportAction.TURN_ON_NOR,
            machine.evaluate("SPT", 10f, 8_000L, true, 70, 20, 5, true),
        )
    }

    @Test
    fun thresholdNormalizationKeepsSportStrictlyAboveNor() {
        assertEquals(
            70 to 20,
            LauncherAppConfigStore.normalizeAutomationGasPedalThresholds(70, 20),
        )
        assertEquals(
            50 to 49,
            LauncherAppConfigStore.normalizeAutomationGasPedalThresholds(50, 50),
        )
        assertEquals(
            1 to 0,
            LauncherAppConfigStore.normalizeAutomationGasPedalThresholds(0, 0),
        )
        assertEquals(
            100 to 99,
            LauncherAppConfigStore.normalizeAutomationGasPedalThresholds(100, 100),
        )
        for (sport in -10..110 step 5) {
            for (nor in -10..110 step 5) {
                val (s, n) = LauncherAppConfigStore.normalizeAutomationGasPedalThresholds(
                    sport,
                    nor,
                )
                assertTrue("sport=$s must be in 0..100", s in 0..100)
                assertTrue("nor=$n must be in 0..100", n in 0..100)
                assertTrue("SPORT ($s) must be above NOR ($n)", s > n)
            }
        }
        assertEquals(5, AUTOMATION_GAS_PEDAL_NOR_DELAY_DEFAULT_SECONDS)
    }

    @Test
    fun pedalCommandValuesMatchDriveModeMapping() {
        val sport = gasPedalCommandValuesFor(GasPedalSportAction.TURN_ON_SPORT)!!
        val nor = gasPedalCommandValuesFor(GasPedalSportAction.TURN_ON_NOR)!!
        assertEquals(1, sport.standard)
        assertEquals(0, sport.wet6Dct)
        assertEquals(0, nor.standard)
        assertEquals(2, nor.wet6Dct)
        assertNull(gasPedalCommandValuesFor(GasPedalSportAction.NONE))
    }
}
