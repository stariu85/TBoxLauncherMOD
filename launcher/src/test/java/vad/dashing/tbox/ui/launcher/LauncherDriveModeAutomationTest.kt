package vad.dashing.tbox.ui.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LauncherDriveModeAutomationTest {

    @Test
    fun speedTargetUsesExclusiveThresholdsWithHysteresisBand() {
        assertEquals(
            SpeedDriveModeTarget.NOR,
            resolveSpeedDriveModeTarget(50.1f, ecoThresholdKmh = 30, norThresholdKmh = 50),
        )
        assertEquals(
            SpeedDriveModeTarget.NONE,
            resolveSpeedDriveModeTarget(50f, ecoThresholdKmh = 30, norThresholdKmh = 50),
        )
        assertEquals(
            SpeedDriveModeTarget.NONE,
            resolveSpeedDriveModeTarget(40f, ecoThresholdKmh = 30, norThresholdKmh = 50),
        )
        assertEquals(
            SpeedDriveModeTarget.NONE,
            resolveSpeedDriveModeTarget(30f, ecoThresholdKmh = 30, norThresholdKmh = 50),
        )
        assertEquals(
            SpeedDriveModeTarget.ECO,
            resolveSpeedDriveModeTarget(29.9f, ecoThresholdKmh = 30, norThresholdKmh = 50),
        )
        assertEquals(
            SpeedDriveModeTarget.ECO,
            resolveSpeedDriveModeTarget(0f, ecoThresholdKmh = 30, norThresholdKmh = 50),
        )
        assertEquals(
            SpeedDriveModeTarget.NONE,
            resolveSpeedDriveModeTarget(null, ecoThresholdKmh = 30, norThresholdKmh = 50),
        )
        assertEquals(
            SpeedDriveModeTarget.NONE,
            resolveSpeedDriveModeTarget(Float.NaN, ecoThresholdKmh = 30, norThresholdKmh = 50),
        )
        // Defensive: invalid thresholds (NOR not above ECO) must never switch modes.
        assertEquals(
            SpeedDriveModeTarget.NONE,
            resolveSpeedDriveModeTarget(100f, ecoThresholdKmh = 60, norThresholdKmh = 50),
        )
    }

    @Test
    fun thresholdNormalizationKeepsNorStrictlyAboveEco() {
        assertEquals(30 to 50, LauncherAppConfigStore.normalizeAutomationDriveModeSpeeds(30, 50))
        assertEquals(0 to 5, LauncherAppConfigStore.normalizeAutomationDriveModeSpeeds(0, 0))
        assertEquals(99 to 100, LauncherAppConfigStore.normalizeAutomationDriveModeSpeeds(100, 100))
        assertEquals(99 to 100, LauncherAppConfigStore.normalizeAutomationDriveModeSpeeds(100, 5))
        assertEquals(0 to 100, LauncherAppConfigStore.normalizeAutomationDriveModeSpeeds(-5, 200))

        for (eco in -10..110 step 5) {
            for (nor in -10..110 step 5) {
                val (e, n) = LauncherAppConfigStore.normalizeAutomationDriveModeSpeeds(eco, nor)
                assertTrue("eco=$e must be in 0..100", e in 0..100)
                assertTrue("nor=$n must be in 5..100", n in 5..100)
                assertTrue("NOR ($n) must be above ECO ($e)", n > e)
            }
        }
    }

    @Test
    fun commandValuesMatchTheExistingDriveModeMapping() {
        val nor = driveModeCommandValuesFor(SpeedDriveModeTarget.NOR)!!
        val eco = driveModeCommandValuesFor(SpeedDriveModeTarget.ECO)!!
        assertEquals(0, nor.standard)
        assertEquals(2, nor.wet6Dct)
        assertEquals(2, eco.standard)
        assertEquals(1, eco.wet6Dct)
        assertNull(driveModeCommandValuesFor(SpeedDriveModeTarget.NONE))
    }

    @Test
    fun onlyEcoNorGuardSkipsOtherManuallySelectedModes() {
        assertTrue(isDriveModeSwitchAllowedByMode("ECO", onlyEcoNor = true))
        assertTrue(isDriveModeSwitchAllowedByMode("NOR", onlyEcoNor = true))
        assertTrue(isDriveModeSwitchAllowedByMode("eco", onlyEcoNor = true))
        assertTrue(isDriveModeSwitchAllowedByMode("nor", onlyEcoNor = true))

        assertFalse(isDriveModeSwitchAllowedByMode("SPT", onlyEcoNor = true))
        assertFalse(isDriveModeSwitchAllowedByMode("SNOW", onlyEcoNor = true))
        assertFalse(isDriveModeSwitchAllowedByMode("MUD", onlyEcoNor = true))
        assertFalse(isDriveModeSwitchAllowedByMode("SAND", onlyEcoNor = true))
        assertFalse(isDriveModeSwitchAllowedByMode("SMART", onlyEcoNor = true))
        assertFalse(isDriveModeSwitchAllowedByMode("", onlyEcoNor = true))

        // With the guard disabled the automation may switch from any mode.
        assertTrue(isDriveModeSwitchAllowedByMode("SPT", onlyEcoNor = false))
        assertTrue(isDriveModeSwitchAllowedByMode("SNOW", onlyEcoNor = false))
        assertTrue(isDriveModeSwitchAllowedByMode("", onlyEcoNor = false))
    }

    @Test
    fun speedStateMachineSwitchesOncePerThresholdCrossing() {
        val machine = SpeedDriveModeStateMachine()

        // The first observation applies the current speed band once.
        assertEquals(SpeedDriveModeTarget.NOR, machine.evaluate(60f, 30, 50))
        assertEquals(SpeedDriveModeTarget.NONE, machine.evaluate(60f, 30, 50))

        assertEquals(SpeedDriveModeTarget.NONE, machine.evaluate(40f, 30, 50))
        assertEquals(SpeedDriveModeTarget.ECO, machine.evaluate(20f, 30, 50))
        assertEquals(SpeedDriveModeTarget.NONE, machine.evaluate(20f, 30, 50))

        assertEquals(SpeedDriveModeTarget.NONE, machine.evaluate(40f, 30, 50))
        assertEquals(SpeedDriveModeTarget.NOR, machine.evaluate(60f, 30, 50))
        assertEquals(SpeedDriveModeTarget.NONE, machine.evaluate(60f, 30, 50))

        // A direct jump across both thresholds takes the direction of travel.
        assertEquals(SpeedDriveModeTarget.ECO, machine.evaluate(10f, 30, 50))
        assertEquals(SpeedDriveModeTarget.NOR, machine.evaluate(90f, 30, 50))
    }

    @Test
    fun speedStateMachineUsesExclusiveBoundariesForCrossings() {
        val machine = SpeedDriveModeStateMachine()
        assertEquals(SpeedDriveModeTarget.NOR, machine.evaluate(60f, 30, 50))

        // Touching a threshold enters the hysteresis band and does not switch.
        assertEquals(SpeedDriveModeTarget.NONE, machine.evaluate(50f, 30, 50))
        assertEquals(SpeedDriveModeTarget.NOR, machine.evaluate(50.1f, 30, 50))
        assertEquals(SpeedDriveModeTarget.NONE, machine.evaluate(30f, 30, 50))
        assertEquals(SpeedDriveModeTarget.ECO, machine.evaluate(29.9f, 30, 50))
        // Staying inside the same band does nothing; touching the boundary leaves it.
        assertEquals(SpeedDriveModeTarget.NONE, machine.evaluate(29.9f, 30, 50))
        assertEquals(SpeedDriveModeTarget.NONE, machine.evaluate(30f, 30, 50))
        assertEquals(SpeedDriveModeTarget.ECO, machine.evaluate(29.9f, 30, 50))
    }

    @Test
    fun speedStateMachineStaysQuietInTheSameBandAfterManualOverride() {
        val machine = SpeedDriveModeStateMachine()
        assertEquals(SpeedDriveModeTarget.NOR, machine.evaluate(60f, 30, 50))

        // The user or another automation selected ECO while the speed did not change.
        repeat(100) {
            assertEquals(SpeedDriveModeTarget.NONE, machine.evaluate(60f, 30, 50))
        }

        // Only a fresh crossing can request NOR again.
        assertEquals(SpeedDriveModeTarget.NONE, machine.evaluate(50f, 30, 50))
        assertEquals(SpeedDriveModeTarget.NOR, machine.evaluate(50.1f, 30, 50))
    }

    @Test
    fun invalidSpeedKeepsLastBandAndResetReappliesCurrentBandOnce() {
        val machine = SpeedDriveModeStateMachine()
        assertEquals(SpeedDriveModeTarget.NOR, machine.evaluate(60f, 30, 50))
        assertEquals(SpeedDriveModeTarget.NONE, machine.evaluate(null, 30, 50))
        assertEquals(SpeedDriveModeTarget.NONE, machine.evaluate(Float.NaN, 30, 50))
        assertEquals(SpeedDriveModeTarget.NONE, machine.evaluate(-1f, 30, 50))
        assertEquals(SpeedDriveModeTarget.NONE, machine.evaluate(60f, 30, 50))
        assertEquals(SpeedDriveModeTarget.ECO, machine.evaluate(20f, 30, 50))

        machine.reset()
        assertEquals(SpeedDriveModeTarget.NOR, machine.evaluate(60f, 30, 50))
        assertEquals(SpeedDriveModeTarget.NONE, machine.evaluate(60f, 30, 50))
    }

    @Test
    fun thresholdChangeIntoCurrentSpeedBandTriggersOnce() {
        val machine = SpeedDriveModeStateMachine()
        assertEquals(SpeedDriveModeTarget.NONE, machine.evaluate(40f, 30, 50))
        assertEquals(SpeedDriveModeTarget.NOR, machine.evaluate(40f, 30, 35))
        assertEquals(SpeedDriveModeTarget.NONE, machine.evaluate(40f, 30, 35))
    }
}
