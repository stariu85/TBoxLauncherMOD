package vad.dashing.tbox.ui.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import vad.dashing.tbox.mbcan.MbCanSeatModeState
import vad.dashing.tbox.mbcan.MbCanSeatSlot

class LauncherSeatHeatStepDownAutomationTest {

    private val defaultConfig = SeatHeatStepDownConfig(
        toLevel2Minutes = 5,
        toLevel1Minutes = 10,
        toOffMinutes = 15,
    )

    @Test
    fun enteringMaxHeatArmsFullStepDownSequenceAcrossAllStages() {
        val machine = SeatHeatStepDownStateMachine()
        val slot = MbCanSeatSlot.FrontLeft

        assertEquals(
            SeatHeatStateTransition.NoChange,
            machine.onStateChanged(slot, MbCanSeatModeState.Off, nowElapsedMs = 1_000L, defaultConfig),
        )
        assertEquals(SeatHeatStepDownStage.IDLE, machine.currentStage(slot))

        val armTo2 = machine.onStateChanged(
            slot,
            MbCanSeatModeState.Heat(3),
            nowElapsedMs = 2_000L,
            defaultConfig,
        ) as SeatHeatStateTransition.ArmTimer
        assertEquals(slot, armTo2.timer.slot)
        assertEquals(SeatHeatStepDownStage.WAIT_STEP_TO_2, armTo2.timer.stage)
        assertEquals(5 * 60_000L, armTo2.timer.delayMs)

        // Stage 1 fires: 3 -> 2
        val cmdTo2 = machine.onTimerFired(
            slot,
            expectedStage = armTo2.timer.stage,
            expectedGeneration = armTo2.timer.generation,
            nowElapsedMs = 302_000L,
            config = defaultConfig,
        )
        assertNotNull(cmdTo2)
        assertEquals(MbCanSeatModeState.Heat(2), cmdTo2!!.targetState)
        assertEquals(SEAT_HEAT_RAW_LEVEL_2, cmdTo2.rawValue)
        val timerTo1 = cmdTo2.nextTimer!!
        assertEquals(SeatHeatStepDownStage.WAIT_STEP_TO_1, timerTo1.stage)
        assertEquals(10 * 60_000L, timerTo1.delayMs)

        // Stale Heat(3) before CAN applies level 2 does not restart the cycle.
        assertEquals(
            SeatHeatStateTransition.NoChange,
            machine.onStateChanged(slot, MbCanSeatModeState.Heat(3), nowElapsedMs = 302_500L, defaultConfig),
        )
        assertEquals(SeatHeatStepDownStage.WAIT_STEP_TO_1, machine.currentStage(slot))

        // Echo of Heat(2) confirms our command without cancelling the next timer.
        assertEquals(
            SeatHeatStateTransition.NoChange,
            machine.onStateChanged(slot, MbCanSeatModeState.Heat(2), nowElapsedMs = 303_000L, defaultConfig),
        )
        assertEquals(SeatHeatStepDownStage.WAIT_STEP_TO_1, machine.currentStage(slot))

        // Stage 2 fires: 2 -> 1
        val cmdTo1 = machine.onTimerFired(
            slot,
            expectedStage = timerTo1.stage,
            expectedGeneration = timerTo1.generation,
            nowElapsedMs = 902_000L,
            config = defaultConfig,
        )
        assertNotNull(cmdTo1)
        assertEquals(MbCanSeatModeState.Heat(1), cmdTo1!!.targetState)
        assertEquals(SEAT_HEAT_RAW_LEVEL_1, cmdTo1.rawValue)
        val timerToOff = cmdTo1.nextTimer!!
        assertEquals(SeatHeatStepDownStage.WAIT_STEP_TO_OFF, timerToOff.stage)
        assertEquals(15 * 60_000L, timerToOff.delayMs)

        // Echo of Heat(1) confirms our command without cancelling the off timer.
        assertEquals(
            SeatHeatStateTransition.NoChange,
            machine.onStateChanged(slot, MbCanSeatModeState.Heat(1), nowElapsedMs = 902_500L, defaultConfig),
        )
        assertEquals(SeatHeatStepDownStage.WAIT_STEP_TO_OFF, machine.currentStage(slot))

        // Stage 3 fires: 1 -> Off
        val cmdToOff = machine.onTimerFired(
            slot,
            expectedStage = timerToOff.stage,
            expectedGeneration = timerToOff.generation,
            nowElapsedMs = 1_802_000L,
            config = defaultConfig,
        )
        assertNotNull(cmdToOff)
        assertEquals(MbCanSeatModeState.Off, cmdToOff!!.targetState)
        assertEquals(SEAT_HEAT_RAW_OFF, cmdToOff.rawValue)
        assertNull(cmdToOff.nextTimer)
        assertEquals(SeatHeatStepDownStage.IDLE, machine.currentStage(slot))
    }

    @Test
    fun duplicateMaxHeatAndUnknownStatesDoNotRestartOrCancelTimer() {
        val machine = SeatHeatStepDownStateMachine()
        val slot = MbCanSeatSlot.RearLeft

        assertTrue(
            machine.onStateChanged(slot, MbCanSeatModeState.Heat(3), nowElapsedMs = 1_000L, defaultConfig)
                is SeatHeatStateTransition.ArmTimer,
        )
        assertEquals(
            SeatHeatStateTransition.NoChange,
            machine.onStateChanged(slot, MbCanSeatModeState.Heat(3), nowElapsedMs = 5_000L, defaultConfig),
        )
        assertEquals(
            SeatHeatStateTransition.NoChange,
            machine.onStateChanged(slot, MbCanSeatModeState.Unknown, nowElapsedMs = 6_000L, defaultConfig),
        )
        assertEquals(
            SeatHeatStateTransition.NoChange,
            machine.onStateChanged(
                slot,
                MbCanSeatModeState.Unavailable("bus"),
                nowElapsedMs = 7_000L,
                defaultConfig,
            ),
        )
        assertEquals(SeatHeatStepDownStage.WAIT_STEP_TO_2, machine.currentStage(slot))
    }

    @Test
    fun manualNonMaxLevelsDoNotArmAndCancelPendingTimer() {
        val machine = SeatHeatStepDownStateMachine()
        val slot = MbCanSeatSlot.FrontRight

        // Directly turning on heat 2 or heat 1 does not arm automation.
        assertEquals(
            SeatHeatStateTransition.NoChange,
            machine.onStateChanged(slot, MbCanSeatModeState.Heat(2), nowElapsedMs = 1_000L, defaultConfig),
        )
        assertEquals(
            SeatHeatStateTransition.NoChange,
            machine.onStateChanged(slot, MbCanSeatModeState.Heat(1), nowElapsedMs = 2_000L, defaultConfig),
        )
        assertEquals(SeatHeatStepDownStage.IDLE, machine.currentStage(slot))

        // Arm from max heat, then cancel via manual vent/off/lower level.
        machine.onStateChanged(slot, MbCanSeatModeState.Heat(3), nowElapsedMs = 3_000L, defaultConfig)
        val cancel = machine.onStateChanged(slot, MbCanSeatModeState.Vent(2), nowElapsedMs = 4_000L, defaultConfig)
        assertEquals(SeatHeatStateTransition.CancelTimer(slot), cancel)
        assertEquals(SeatHeatStepDownStage.IDLE, machine.currentStage(slot))

        // Re-arm and cancel during echo window by manual Off.
        val arm = machine.onStateChanged(slot, MbCanSeatModeState.Heat(3), nowElapsedMs = 5_000L, defaultConfig)
            as SeatHeatStateTransition.ArmTimer
        machine.onTimerFired(slot, arm.timer.stage, arm.timer.generation, nowElapsedMs = 305_000L, defaultConfig)
        assertEquals(
            SeatHeatStateTransition.CancelTimer(slot),
            machine.onStateChanged(slot, MbCanSeatModeState.Off, nowElapsedMs = 306_000L, defaultConfig),
        )
        assertEquals(SeatHeatStepDownStage.IDLE, machine.currentStage(slot))
    }

    @Test
    fun manualReturnToMaxAfterEchoStartsFreshCycleAndStaleTimerIsIgnored() {
        val machine = SeatHeatStepDownStateMachine()
        val slot = MbCanSeatSlot.RearRight

        val firstArm = machine.onStateChanged(slot, MbCanSeatModeState.Heat(3), nowElapsedMs = 1_000L, defaultConfig)
            as SeatHeatStateTransition.ArmTimer
        val cmdTo2 = machine.onTimerFired(
            slot,
            firstArm.timer.stage,
            firstArm.timer.generation,
            nowElapsedMs = 301_000L,
            config = defaultConfig,
        )!!
        val oldTimerTo1 = cmdTo2.nextTimer!!

        // Echo arrives, then user presses max heat again.
        machine.onStateChanged(slot, MbCanSeatModeState.Heat(2), nowElapsedMs = 301_500L, defaultConfig)
        val secondArm = machine.onStateChanged(slot, MbCanSeatModeState.Heat(3), nowElapsedMs = 310_000L, defaultConfig)
            as SeatHeatStateTransition.ArmTimer
        assertEquals(SeatHeatStepDownStage.WAIT_STEP_TO_2, secondArm.timer.stage)

        // Old timer from the previous cycle must be ignored.
        assertNull(
            machine.onTimerFired(
                slot,
                oldTimerTo1.stage,
                oldTimerTo1.generation,
                nowElapsedMs = 901_000L,
                config = defaultConfig,
            ),
        )
        assertEquals(SeatHeatStepDownStage.WAIT_STEP_TO_2, machine.currentStage(slot))
    }

    @Test
    fun seatsAreTrackedIndependentlyAndEchoWindowExpiresCleanly() {
        val machine = SeatHeatStepDownStateMachine()
        val fl = MbCanSeatSlot.FrontLeft
        val rr = MbCanSeatSlot.RearRight

        val flArm = machine.onStateChanged(fl, MbCanSeatModeState.Heat(3), nowElapsedMs = 1_000L, defaultConfig)
            as SeatHeatStateTransition.ArmTimer
        val rrArm = machine.onStateChanged(rr, MbCanSeatModeState.Heat(3), nowElapsedMs = 2_000L, defaultConfig)
            as SeatHeatStateTransition.ArmTimer

        assertEquals(
            SeatHeatStateTransition.CancelTimer(fl),
            machine.onStateChanged(fl, MbCanSeatModeState.Off, nowElapsedMs = 3_000L, defaultConfig),
        )
        assertEquals(SeatHeatStepDownStage.IDLE, machine.currentStage(fl))
        assertEquals(SeatHeatStepDownStage.WAIT_STEP_TO_2, machine.currentStage(rr))

        // If CAN never echoes level 2 within the echo window, a later Heat(3) starts a fresh timer.
        machine.onTimerFired(rr, rrArm.timer.stage, rrArm.timer.generation, nowElapsedMs = 302_000L, defaultConfig)
        val reArm = machine.onStateChanged(
            rr,
            MbCanSeatModeState.Heat(3),
            nowElapsedMs = 302_000L + SeatHeatStepDownStateMachine.COMMAND_ECHO_WINDOW_MS + 1L,
            defaultConfig,
        ) as SeatHeatStateTransition.ArmTimer
        assertEquals(SeatHeatStepDownStage.WAIT_STEP_TO_2, reArm.timer.stage)

        // Cancelled front-left timer does nothing if delivered late.
        assertNull(
            machine.onTimerFired(fl, flArm.timer.stage, flArm.timer.generation, nowElapsedMs = 400_000L, defaultConfig),
        )
    }

    @Test
    fun configClampsMinutesToOneThroughThirtyAndResetClearsAllSeats() {
        val machine = SeatHeatStepDownStateMachine()
        val slot = MbCanSeatSlot.FrontLeft
        val outOfRange = SeatHeatStepDownConfig(
            toLevel2Minutes = 0,
            toLevel1Minutes = 99,
            toOffMinutes = -5,
        )
        val arm = machine.onStateChanged(slot, MbCanSeatModeState.Heat(3), nowElapsedMs = 0L, outOfRange)
            as SeatHeatStateTransition.ArmTimer
        assertEquals(1 * 60_000L, arm.timer.delayMs)

        val cmdTo2 = machine.onTimerFired(slot, arm.timer.stage, arm.timer.generation, 60_000L, outOfRange)!!
        val nextTo1 = cmdTo2.nextTimer!!
        assertEquals(30 * 60_000L, nextTo1.delayMs)

        val cmdTo1 = machine.onTimerFired(
            slot,
            nextTo1.stage,
            nextTo1.generation,
            1_860_000L,
            outOfRange,
        )!!
        val nextToOff = cmdTo1.nextTimer!!
        assertEquals(1 * 60_000L, nextToOff.delayMs)

        machine.reset()
        assertEquals(SeatHeatStepDownStage.IDLE, machine.currentStage(slot))
        assertNull(
            machine.onTimerFired(
                slot,
                nextToOff.stage,
                nextToOff.generation,
                1_920_000L,
                outOfRange,
            ),
        )
    }
}
