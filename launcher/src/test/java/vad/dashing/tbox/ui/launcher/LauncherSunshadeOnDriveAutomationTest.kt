package vad.dashing.tbox.ui.launcher

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LauncherSunshadeOnDriveAutomationTest {

    @Test
    fun triggersOnlyOnTransitionIntoDriveFromParkReverseOrNeutral() {
        val machine = SunshadeOnDriveStateMachine()

        // Initial reading never triggers, even if already in D.
        assertFalse(machine.onGearChanged('D'))
        assertFalse(machine.onGearChanged('D'))

        // P -> D triggers once.
        assertFalse(machine.onGearChanged('P'))
        assertTrue(machine.onGearChanged('D'))
        assertFalse(machine.onGearChanged('D'))

        // R -> D triggers once.
        assertFalse(machine.onGearChanged('R'))
        assertTrue(machine.onGearChanged('D'))

        // N -> D triggers once.
        assertFalse(machine.onGearChanged('N'))
        assertTrue(machine.onGearChanged('D'))
    }

    @Test
    fun ignoresMissingReadingsAndManualModeReturnToDrive() {
        val machine = SunshadeOnDriveStateMachine()

        assertFalse(machine.onGearChanged('P'))
        // Transient null preserves previous P, so the next D still triggers.
        assertFalse(machine.onGearChanged(null))
        assertTrue(machine.onGearChanged('D'))

        // Returning from manual mode while already driving does not trigger.
        assertFalse(machine.onGearChanged('M'))
        assertFalse(machine.onGearChanged('D'))

        // Reset clears previous gear so the next reading is treated as initial.
        machine.reset()
        assertFalse(machine.onGearChanged('D'))
    }
}
