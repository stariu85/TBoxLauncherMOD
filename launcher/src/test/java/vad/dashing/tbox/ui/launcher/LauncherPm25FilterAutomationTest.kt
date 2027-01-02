package vad.dashing.tbox.ui.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LauncherPm25FilterAutomationTest {

    @Test
    fun resolvePm25FilterTarget_usesExclusiveThresholdsWithHysteresisBand() {
        assertEquals(Pm25FilterTarget.ON, resolvePm25FilterTarget(51, offThreshold = 25, onThreshold = 50))
        assertEquals(Pm25FilterTarget.NONE, resolvePm25FilterTarget(50, offThreshold = 25, onThreshold = 50))
        assertEquals(Pm25FilterTarget.NONE, resolvePm25FilterTarget(35, offThreshold = 25, onThreshold = 50))
        assertEquals(Pm25FilterTarget.NONE, resolvePm25FilterTarget(25, offThreshold = 25, onThreshold = 50))
        assertEquals(Pm25FilterTarget.OFF, resolvePm25FilterTarget(24, offThreshold = 25, onThreshold = 50))
        assertEquals(Pm25FilterTarget.OFF, resolvePm25FilterTarget(1, offThreshold = 25, onThreshold = 50))

        assertEquals(Pm25FilterTarget.NONE, resolvePm25FilterTarget(null, offThreshold = 25, onThreshold = 50))
        assertEquals(Pm25FilterTarget.NONE, resolvePm25FilterTarget(0, offThreshold = 25, onThreshold = 50))
        assertEquals(Pm25FilterTarget.NONE, resolvePm25FilterTarget(-5, offThreshold = 25, onThreshold = 50))

        // Defensive: invalid thresholds (on <= off) must never trigger.
        assertEquals(Pm25FilterTarget.NONE, resolvePm25FilterTarget(100, offThreshold = 60, onThreshold = 50))
        assertEquals(Pm25FilterTarget.NONE, resolvePm25FilterTarget(10, offThreshold = 50, onThreshold = 50))
    }

    @Test
    fun thresholdNormalization_keepsOnStrictlyAboveOffWithin1To200() {
        assertEquals(25 to 50, LauncherAppConfigStore.normalizeAutomationPm25FilterThresholds(25, 50))
        assertEquals(1 to 2, LauncherAppConfigStore.normalizeAutomationPm25FilterThresholds(1, 1))
        assertEquals(1 to 2, LauncherAppConfigStore.normalizeAutomationPm25FilterThresholds(-10, 0))
        assertEquals(199 to 200, LauncherAppConfigStore.normalizeAutomationPm25FilterThresholds(200, 200))
        assertEquals(199 to 200, LauncherAppConfigStore.normalizeAutomationPm25FilterThresholds(250, 300))
        assertEquals(80 to 81, LauncherAppConfigStore.normalizeAutomationPm25FilterThresholds(80, 40))

        for (off in -5..205 step 15) {
            for (on in -5..205 step 15) {
                val (normOff, normOn) = LauncherAppConfigStore.normalizeAutomationPm25FilterThresholds(off, on)
                assertTrue("off=$normOff must be in 1..200", normOff in 1..200)
                assertTrue("on=$normOn must be in 1..200", normOn in 1..200)
                assertTrue("on ($normOn) must be above off ($normOff)", normOn > normOff)
            }
        }
    }

    @Test
    fun commandValues_matchHvacAqsMapping() {
        assertEquals(2, pm25FilterCommandValueFor(Pm25FilterTarget.ON))
        assertEquals(1, pm25FilterCommandValueFor(Pm25FilterTarget.OFF))
        assertNull(pm25FilterCommandValueFor(Pm25FilterTarget.NONE))
    }

    @Test
    fun stateMachine_switchesOncePerCrossingAndIgnoresInvalidReadings() {
        val machine = Pm25FilterStateMachine()

        // First valid reading applies the band once.
        assertEquals(Pm25FilterTarget.ON, machine.evaluate(60, offThreshold = 25, onThreshold = 50))
        assertEquals(Pm25FilterTarget.NONE, machine.evaluate(65, offThreshold = 25, onThreshold = 50))

        // Invalid readings keep the last known band.
        assertEquals(Pm25FilterTarget.NONE, machine.evaluate(null, offThreshold = 25, onThreshold = 50))
        assertEquals(Pm25FilterTarget.NONE, machine.evaluate(0, offThreshold = 25, onThreshold = 50))
        assertEquals(Pm25FilterTarget.NONE, machine.evaluate(65, offThreshold = 25, onThreshold = 50))

        // Hysteresis band does nothing, crossing below off turns filter off once.
        assertEquals(Pm25FilterTarget.NONE, machine.evaluate(40, offThreshold = 25, onThreshold = 50))
        assertEquals(Pm25FilterTarget.NONE, machine.evaluate(25, offThreshold = 25, onThreshold = 50))
        assertEquals(Pm25FilterTarget.OFF, machine.evaluate(24, offThreshold = 25, onThreshold = 50))
        assertEquals(Pm25FilterTarget.NONE, machine.evaluate(10, offThreshold = 25, onThreshold = 50))

        // Threshold lowered below current reading triggers ON once.
        assertEquals(Pm25FilterTarget.ON, machine.evaluate(10, offThreshold = 5, onThreshold = 8))
        assertEquals(Pm25FilterTarget.NONE, machine.evaluate(10, offThreshold = 5, onThreshold = 8))

        // Reset reapplies current band once.
        machine.reset()
        assertEquals(Pm25FilterTarget.ON, machine.evaluate(10, offThreshold = 5, onThreshold = 8))
    }
}
