package vad.dashing.tbox.ui.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LauncherStartupHeatAutomationTest {

    private val allEnabledConfig = StartupHeatConfig(
        windscreenEnabled = true,
        rearMirrorsEnabled = true,
        windscreenDefrostEnabled = true,
        steeringWheelEnabled = true,
        seatFlEnabled = true,
        seatFrEnabled = true,
        seatRlEnabled = true,
        seatRrEnabled = true,
        seatOutsideThresholdC = 10,
        seatInsideThresholdC = 15,
        glassOutsideThresholdC = 3,
    )

    @Test
    fun alreadyRunningEngineEnablesImmediatelyWhenTemperaturesAreAvailable() {
        val machine = StartupHeatStateMachine()

        // Before first draw completes, nothing triggers.
        val beforeReady = machine.evaluate(
            firstDrawComplete = false,
            rpm = 900f,
            outsideTempC = -2f,
            insideTempC = 0f,
            config = allEnabledConfig,
        )
        assertTrue(beforeReady.targetsToEnable.isEmpty())
        assertEquals(StartupHeatPhase.WAITING_LAUNCHER_READY, machine.phase)

        // Launcher is ready while engine is already running and temps are present.
        val ready = machine.evaluate(
            firstDrawComplete = true,
            rpm = 900f,
            outsideTempC = -2f,
            insideTempC = 0f,
            config = allEnabledConfig,
        )
        assertFalse(ready.startEngineDelayTimer)
        assertTrue(ready.completed)
        assertEquals(StartupHeatPhase.COMPLETED, machine.phase)
        assertEquals(
            setOf(
                StartupHeatTarget.FRONT_WINDSCREEN,
                StartupHeatTarget.FRONT_WINDSCREEN_DEFROST,
                StartupHeatTarget.REAR_WINDOW_AND_MIRRORS,
                StartupHeatTarget.STEERING_WHEEL,
                StartupHeatTarget.SEAT_FRONT_LEFT,
                StartupHeatTarget.SEAT_FRONT_RIGHT,
                StartupHeatTarget.SEAT_REAR_LEFT,
                StartupHeatTarget.SEAT_REAR_RIGHT,
            ),
            ready.targetsToEnable.toSet(),
        )

        // Subsequent emissions do not fire again.
        val repeat = machine.evaluate(
            firstDrawComplete = true,
            rpm = 1200f,
            outsideTempC = -10f,
            insideTempC = -10f,
            config = allEnabledConfig,
        )
        assertTrue(repeat.targetsToEnable.isEmpty())
        assertTrue(repeat.completed)
    }

    @Test
    fun alreadyRunningEngineWaitsForMissingTemperaturesPerGroup() {
        val machine = StartupHeatStateMachine()

        // First draw ready, initial RPM null -> waits for initial RPM.
        val waitingRpm = machine.evaluate(
            firstDrawComplete = true,
            rpm = null,
            outsideTempC = null,
            insideTempC = null,
            config = allEnabledConfig,
        )
        assertEquals(StartupHeatPhase.WAITING_INITIAL_RPM, machine.phase)
        assertTrue(waitingRpm.targetsToEnable.isEmpty())

        // Engine already running, temperatures still missing.
        val waitingTemps = machine.evaluate(
            firstDrawComplete = true,
            rpm = 800f,
            outsideTempC = null,
            insideTempC = null,
            config = allEnabledConfig,
        )
        assertEquals(StartupHeatPhase.READY_TO_APPLY, machine.phase)
        assertTrue(waitingTemps.targetsToEnable.isEmpty())
        assertFalse(waitingTemps.completed)

        // Outside temperature arrives first -> glass/mirrors evaluate immediately.
        val glassOnly = machine.evaluate(
            firstDrawComplete = true,
            rpm = 800f,
            outsideTempC = 1f,
            insideTempC = null,
            config = allEnabledConfig,
        )
        assertFalse(glassOnly.completed)
        assertEquals(
            setOf(
                StartupHeatTarget.FRONT_WINDSCREEN,
                StartupHeatTarget.FRONT_WINDSCREEN_DEFROST,
                StartupHeatTarget.REAR_WINDOW_AND_MIRRORS,
            ),
            glassOnly.targetsToEnable.toSet(),
        )

        // Inside temperature arrives -> seats evaluate and session completes.
        val seatsNow = machine.evaluate(
            firstDrawComplete = true,
            rpm = 800f,
            outsideTempC = 1f,
            insideTempC = 5f,
            config = allEnabledConfig,
        )
        assertTrue(seatsNow.completed)
        assertEquals(
            setOf(
                StartupHeatTarget.STEERING_WHEEL,
                StartupHeatTarget.SEAT_FRONT_LEFT,
                StartupHeatTarget.SEAT_FRONT_RIGHT,
                StartupHeatTarget.SEAT_REAR_LEFT,
                StartupHeatTarget.SEAT_REAR_RIGHT,
            ),
            seatsNow.targetsToEnable.toSet(),
        )
    }

    @Test
    fun engineStartedAfterLauncherWaitsForRpmOver100AndFiveSecondDelay() {
        val machine = StartupHeatStateMachine()

        // RPM at exact threshold (100) counts as engine NOT running yet.
        val atThreshold = machine.evaluate(
            firstDrawComplete = true,
            rpm = 100f,
            outsideTempC = -5f,
            insideTempC = -3f,
            config = allEnabledConfig,
        )
        assertEquals(StartupHeatPhase.WAITING_ENGINE_START, machine.phase)
        assertFalse(atThreshold.startEngineDelayTimer)
        assertTrue(atThreshold.targetsToEnable.isEmpty())

        // Engine starts (rpm > 100) -> schedules 5 s delay timer.
        val started = machine.evaluate(
            firstDrawComplete = true,
            rpm = 101f,
            outsideTempC = -5f,
            insideTempC = -3f,
            config = allEnabledConfig,
        )
        assertEquals(StartupHeatPhase.ENGINE_START_DELAY, machine.phase)
        assertTrue(started.startEngineDelayTimer)
        assertTrue(started.targetsToEnable.isEmpty())

        // Engine stalls before 5 s elapses -> cancels delay timer.
        val stalled = machine.evaluate(
            firstDrawComplete = true,
            rpm = 0f,
            outsideTempC = -5f,
            insideTempC = -3f,
            config = allEnabledConfig,
        )
        assertEquals(StartupHeatPhase.WAITING_ENGINE_START, machine.phase)
        assertTrue(stalled.cancelEngineDelayTimer)

        // Engine starts again.
        val restarted = machine.evaluate(
            firstDrawComplete = true,
            rpm = 1100f,
            outsideTempC = null,
            insideTempC = null,
            config = allEnabledConfig,
        )
        assertEquals(StartupHeatPhase.ENGINE_START_DELAY, machine.phase)
        assertTrue(restarted.startEngineDelayTimer)

        // Timer finishes while temps are still absent -> enters READY_TO_APPLY and waits.
        val afterDelayNoTemps = machine.onEngineStartDelayCompleted(
            outsideTempC = null,
            insideTempC = null,
            config = allEnabledConfig,
        )
        assertEquals(StartupHeatPhase.READY_TO_APPLY, machine.phase)
        assertFalse(afterDelayNoTemps.completed)
        assertTrue(afterDelayNoTemps.targetsToEnable.isEmpty())

        // Temps arrive after the delay -> enables selected heaters.
        val tempsArrived = machine.evaluate(
            firstDrawComplete = true,
            rpm = 900f,
            outsideTempC = -5f,
            insideTempC = 10f,
            config = allEnabledConfig,
        )
        assertTrue(tempsArrived.completed)
        assertEquals(8, tempsArrived.targetsToEnable.size)
    }

    @Test
    fun thresholdsAreStrictAndSeatRequiresBothOutsideAndInsideBelowThreshold() {
        val machine = StartupHeatStateMachine()

        // Outside == 3 (not strictly below glass threshold 3) and inside == 15 (not strictly below 15).
        val boundary = machine.evaluate(
            firstDrawComplete = true,
            rpm = 850f,
            outsideTempC = 3f,
            insideTempC = 15f,
            config = allEnabledConfig,
        )
        assertTrue(boundary.completed)
        assertTrue(boundary.targetsToEnable.isEmpty())

        // Outside cold enough for seats (< 10) and glass (< 3), but cabin already warm (20 >= 15).
        machine.reset()
        val warmCabin = machine.evaluate(
            firstDrawComplete = true,
            rpm = 850f,
            outsideTempC = 2f,
            insideTempC = 20f,
            config = allEnabledConfig,
        )
        assertTrue(warmCabin.completed)
        assertEquals(
            setOf(
                StartupHeatTarget.FRONT_WINDSCREEN,
                StartupHeatTarget.FRONT_WINDSCREEN_DEFROST,
                StartupHeatTarget.REAR_WINDOW_AND_MIRRORS,
            ),
            warmCabin.targetsToEnable.toSet(),
        )

        // Only driver seat and windscreen selected; outside 5 (seats ok, glass skipped), inside 10 (seats ok).
        machine.reset()
        val subsetConfig = allEnabledConfig.copy(
            rearMirrorsEnabled = false,
            windscreenDefrostEnabled = false,
            steeringWheelEnabled = false,
            seatFrEnabled = false,
            seatRlEnabled = false,
            seatRrEnabled = false,
        )
        val subset = machine.evaluate(
            firstDrawComplete = true,
            rpm = 850f,
            outsideTempC = 5f,
            insideTempC = 10f,
            config = subsetConfig,
        )
        assertTrue(subset.completed)
        assertEquals(listOf(StartupHeatTarget.SEAT_FRONT_LEFT), subset.targetsToEnable)
    }

    @Test
    fun configClampsTemperatureRangesCorrectly() {
        val clamped = StartupHeatConfig(
            windscreenEnabled = true,
            rearMirrorsEnabled = false,
            seatFlEnabled = true,
            seatFrEnabled = false,
            seatRlEnabled = false,
            seatRrEnabled = false,
            seatOutsideThresholdC = -5,
            seatInsideThresholdC = 40,
            glassOutsideThresholdC = 25,
        ).clamped()
        assertEquals(0, clamped.seatOutsideThresholdC)
        assertEquals(20, clamped.seatInsideThresholdC)
        assertEquals(10, clamped.glassOutsideThresholdC)

        val clampedLow = clamped.copy(glassOutsideThresholdC = -30).clamped()
        assertEquals(-10, clampedLow.glassOutsideThresholdC)
    }

    @Test
    fun steeringWheelUsesSeatTemperatureThresholdsOnly() {
        val machine = StartupHeatStateMachine()
        val steeringOnlyConfig = StartupHeatConfig(
            windscreenEnabled = false,
            rearMirrorsEnabled = false,
            steeringWheelEnabled = true,
            seatFlEnabled = false,
            seatFrEnabled = false,
            seatRlEnabled = false,
            seatRrEnabled = false,
            seatOutsideThresholdC = 10,
            seatInsideThresholdC = 15,
            glassOutsideThresholdC = 3,
        )

        // Outside temp alone is not enough — steering wheel waits for cabin temperature.
        val outsideOnly = machine.evaluate(
            firstDrawComplete = true,
            rpm = 900f,
            outsideTempC = 5f,
            insideTempC = null,
            config = steeringOnlyConfig,
        )
        assertFalse(outsideOnly.completed)
        assertTrue(outsideOnly.targetsToEnable.isEmpty())

        // Both temps below seat thresholds (even though outside 5 >= glass threshold 3) -> turns on.
        val enabled = machine.evaluate(
            firstDrawComplete = true,
            rpm = 900f,
            outsideTempC = 5f,
            insideTempC = 14f,
            config = steeringOnlyConfig,
        )
        assertTrue(enabled.completed)
        assertEquals(listOf(StartupHeatTarget.STEERING_WHEEL), enabled.targetsToEnable)

        // Cold outside (below glass threshold too), but warm cabin (>= seat inside threshold) -> off.
        machine.reset()
        val warmCabin = machine.evaluate(
            firstDrawComplete = true,
            rpm = 900f,
            outsideTempC = -5f,
            insideTempC = 15f,
            config = steeringOnlyConfig,
        )
        assertTrue(warmCabin.completed)
        assertTrue(warmCabin.targetsToEnable.isEmpty())
    }

    @Test
    fun disablingInsideTempIgnoresCabinTemperatureAndDoesNotWaitForIt() {
        val machine = StartupHeatStateMachine()
        val outsideOnlySeatsConfig = allEnabledConfig.copy(
            windscreenEnabled = false,
            windscreenDefrostEnabled = false,
            rearMirrorsEnabled = false,
            seatUseInsideTemp = false,
        )

        // Inside temperature is absent, yet seats and steering wheel trigger immediately.
        val missingInside = machine.evaluate(
            firstDrawComplete = true,
            rpm = 900f,
            outsideTempC = 5f,
            insideTempC = null,
            config = outsideOnlySeatsConfig,
        )
        assertTrue(missingInside.completed)
        assertEquals(
            setOf(
                StartupHeatTarget.STEERING_WHEEL,
                StartupHeatTarget.SEAT_FRONT_LEFT,
                StartupHeatTarget.SEAT_FRONT_RIGHT,
                StartupHeatTarget.SEAT_REAR_LEFT,
                StartupHeatTarget.SEAT_REAR_RIGHT,
            ),
            missingInside.targetsToEnable.toSet(),
        )

        // Warm cabin temperature above threshold is ignored when outside is cold enough.
        machine.reset()
        val warmCabin = machine.evaluate(
            firstDrawComplete = true,
            rpm = 900f,
            outsideTempC = 9f,
            insideTempC = 30f,
            config = outsideOnlySeatsConfig,
        )
        assertTrue(warmCabin.completed)
        assertEquals(5, warmCabin.targetsToEnable.size)

        // Outside threshold remains strict (<) even when cabin temperature is ignored.
        machine.reset()
        val outsideBoundary = machine.evaluate(
            firstDrawComplete = true,
            rpm = 900f,
            outsideTempC = 10f,
            insideTempC = -5f,
            config = outsideOnlySeatsConfig,
        )
        assertTrue(outsideBoundary.completed)
        assertTrue(outsideBoundary.targetsToEnable.isEmpty())
    }

    @Test
    fun windscreenDefrostUsesGlassOutsideTemperatureThresholdOnly() {
        val machine = StartupHeatStateMachine()
        val defrostOnlyConfig = StartupHeatConfig(
            windscreenEnabled = false,
            rearMirrorsEnabled = false,
            windscreenDefrostEnabled = true,
            steeringWheelEnabled = false,
            seatFlEnabled = false,
            seatFrEnabled = false,
            seatRlEnabled = false,
            seatRrEnabled = false,
            seatOutsideThresholdC = 10,
            seatInsideThresholdC = 15,
            glassOutsideThresholdC = 3,
        )

        // At glass threshold (3 °C) it stays off (strict <), even without cabin temperature.
        val atThreshold = machine.evaluate(
            firstDrawComplete = true,
            rpm = 900f,
            outsideTempC = 3f,
            insideTempC = null,
            config = defrostOnlyConfig,
        )
        assertTrue(atThreshold.completed)
        assertTrue(atThreshold.targetsToEnable.isEmpty())

        // Below glass threshold it enables immediately without waiting for cabin temperature.
        machine.reset()
        val coldOutside = machine.evaluate(
            firstDrawComplete = true,
            rpm = 900f,
            outsideTempC = 2f,
            insideTempC = null,
            config = defrostOnlyConfig,
        )
        assertTrue(coldOutside.completed)
        assertEquals(listOf(StartupHeatTarget.FRONT_WINDSCREEN_DEFROST), coldOutside.targetsToEnable)
    }

    @Test
    fun staggerDelayWaitsOneSecondBetweenSentCommands() {
        assertEquals(0L, resolveStartupHeatStaggerDelayMs(lastSentAtMs = null, nowMs = 5_000L))
        assertEquals(1_000L, resolveStartupHeatStaggerDelayMs(lastSentAtMs = 5_000L, nowMs = 5_000L))
        assertEquals(750L, resolveStartupHeatStaggerDelayMs(lastSentAtMs = 5_000L, nowMs = 5_250L))
        assertEquals(0L, resolveStartupHeatStaggerDelayMs(lastSentAtMs = 5_000L, nowMs = 6_000L))
        assertEquals(0L, resolveStartupHeatStaggerDelayMs(lastSentAtMs = 5_000L, nowMs = 7_500L))
    }
}
