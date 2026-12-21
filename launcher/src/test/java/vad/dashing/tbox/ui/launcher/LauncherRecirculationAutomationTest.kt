package vad.dashing.tbox.ui.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class LauncherRecirculationAutomationTest {

    @Test
    fun automaticActivationSchedulesTurnOffAndRearmsAfterStateGoesOff() {
        val machine = RecirculationAutoOffStateMachine()
        assertEquals(
            RecirculationAutomationAction.NONE,
            machine.evaluate(isOn = false, nowElapsedMs = 1_000L, enabled = true, delaySeconds = 5),
        )
        assertNull(machine.nextDeadlineElapsedMs)

        assertEquals(
            RecirculationAutomationAction.NONE,
            machine.evaluate(isOn = true, nowElapsedMs = 2_000L, enabled = true, delaySeconds = 5),
        )
        assertEquals(7_000L, machine.nextDeadlineElapsedMs)
        assertEquals(
            RecirculationAutomationAction.NONE,
            machine.evaluate(isOn = true, nowElapsedMs = 6_999L, enabled = true, delaySeconds = 5),
        )
        assertEquals(
            RecirculationAutomationAction.TURN_OFF,
            machine.evaluate(isOn = true, nowElapsedMs = 7_000L, enabled = true, delaySeconds = 5),
        )
        assertNull(machine.nextDeadlineElapsedMs)

        // If the state did not change yet, the next evaluation starts a fresh countdown.
        assertEquals(
            RecirculationAutomationAction.NONE,
            machine.evaluate(isOn = true, nowElapsedMs = 7_100L, enabled = true, delaySeconds = 5),
        )
        assertEquals(12_100L, machine.nextDeadlineElapsedMs)

        // Off clears the pending deadline and re-arms the automation.
        assertEquals(
            RecirculationAutomationAction.NONE,
            machine.evaluate(isOn = false, nowElapsedMs = 8_000L, enabled = true, delaySeconds = 5),
        )
        assertNull(machine.nextDeadlineElapsedMs)
        assertEquals(
            RecirculationAutomationAction.NONE,
            machine.evaluate(isOn = true, nowElapsedMs = 9_000L, enabled = true, delaySeconds = 5),
        )
        assertEquals(14_000L, machine.nextDeadlineElapsedMs)
    }

    @Test
    fun manualActivationIsOwnedByUserUntilRecirculationGoesOff() {
        val machine = RecirculationAutoOffStateMachine()
        machine.noteManualToggle(nowElapsedMs = 1_000L, currentlyOn = false)
        assertEquals(
            RecirculationAutomationAction.NONE,
            machine.evaluate(isOn = false, nowElapsedMs = 1_000L, enabled = true, delaySeconds = 1),
        )
        assertEquals(
            RecirculationAutomationAction.NONE,
            machine.evaluate(isOn = true, nowElapsedMs = 1_200L, enabled = true, delaySeconds = 1),
        )
        assertNull(machine.nextDeadlineElapsedMs)
        // Much later the user's own recirculation is still untouched.
        assertEquals(
            RecirculationAutomationAction.NONE,
            machine.evaluate(isOn = true, nowElapsedMs = 60_000L, enabled = true, delaySeconds = 1),
        )
        assertNull(machine.nextDeadlineElapsedMs)

        // After the user turns it off, an automatic activation is handled again.
        assertEquals(
            RecirculationAutomationAction.NONE,
            machine.evaluate(isOn = false, nowElapsedMs = 61_000L, enabled = true, delaySeconds = 4),
        )
        assertEquals(
            RecirculationAutomationAction.NONE,
            machine.evaluate(isOn = true, nowElapsedMs = 62_000L, enabled = true, delaySeconds = 4),
        )
        assertEquals(66_000L, machine.nextDeadlineElapsedMs)
    }

    @Test
    fun autoActivationRightAfterManualOffIsStillHandled() {
        val machine = RecirculationAutoOffStateMachine()
        machine.evaluate(isOn = true, nowElapsedMs = 1_000L, enabled = true, delaySeconds = 5)
        machine.noteManualToggle(nowElapsedMs = 2_000L, currentlyOn = true)
        machine.evaluate(isOn = true, nowElapsedMs = 2_000L, enabled = true, delaySeconds = 5)
        // The user's off command arrives.
        machine.evaluate(isOn = false, nowElapsedMs = 2_200L, enabled = true, delaySeconds = 5)
        assertNull(machine.nextDeadlineElapsedMs)
        // The car turns recirculation on by itself immediately afterwards.
        machine.evaluate(isOn = true, nowElapsedMs = 2_500L, enabled = true, delaySeconds = 5)
        assertNotNull(machine.nextDeadlineElapsedMs)
        assertEquals(7_500L, machine.nextDeadlineElapsedMs)
        assertEquals(
            RecirculationAutomationAction.TURN_OFF,
            machine.evaluate(isOn = true, nowElapsedMs = 7_500L, enabled = true, delaySeconds = 5),
        )
    }

    @Test
    fun disabledAutomationDoesNotScheduleAndUsesTheNewDelayWhenEnabled() {
        val machine = RecirculationAutoOffStateMachine()
        assertEquals(
            RecirculationAutomationAction.NONE,
            machine.evaluate(isOn = true, nowElapsedMs = 1_000L, enabled = false, delaySeconds = 5),
        )
        assertNull(machine.nextDeadlineElapsedMs)

        assertEquals(
            RecirculationAutomationAction.NONE,
            machine.evaluate(isOn = true, nowElapsedMs = 2_000L, enabled = true, delaySeconds = 5),
        )
        assertEquals(7_000L, machine.nextDeadlineElapsedMs)

        machine.invalidateDeadline()
        assertEquals(
            RecirculationAutomationAction.NONE,
            machine.evaluate(isOn = true, nowElapsedMs = 3_000L, enabled = true, delaySeconds = 10),
        )
        assertEquals(13_000L, machine.nextDeadlineElapsedMs)
    }
}
