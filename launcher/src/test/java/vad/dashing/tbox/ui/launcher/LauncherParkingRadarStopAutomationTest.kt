package vad.dashing.tbox.ui.launcher

import org.junit.Assert.assertEquals
import org.junit.Test
import vad.dashing.tbox.mbcan.MbCanBinaryState
import vad.dashing.tbox.mbcan.MbCanKnownVehiclePropertyId

class LauncherParkingRadarStopAutomationTest {

    @Test
    fun stoppedTurnsParkingRadarOffAndMovingTurnsItOn() {
        assertEquals(
            ParkingRadarStopAction.TURN_OFF,
            resolveParkingRadarStopAction(0f, MbCanBinaryState.On),
        )
        assertEquals(
            ParkingRadarStopAction.NONE,
            resolveParkingRadarStopAction(0f, MbCanBinaryState.Off),
        )
        assertEquals(
            ParkingRadarStopAction.TURN_ON,
            resolveParkingRadarStopAction(0.51f, MbCanBinaryState.Off),
        )
        assertEquals(
            ParkingRadarStopAction.NONE,
            resolveParkingRadarStopAction(0.51f, MbCanBinaryState.On),
        )
    }

    @Test
    fun thresholdUsesHalfKmhInclusiveForStop() {
        assertEquals(
            ParkingRadarStopAction.TURN_OFF,
            resolveParkingRadarStopAction(0.5f, MbCanBinaryState.On),
        )
        assertEquals(
            ParkingRadarStopAction.NONE,
            resolveParkingRadarStopAction(0.5f, MbCanBinaryState.Off),
        )
        assertEquals(
            ParkingRadarStopAction.TURN_ON,
            resolveParkingRadarStopAction(0.501f, MbCanBinaryState.Off),
        )
    }

    @Test
    fun unknownOrUnavailableRadarStateGetsTheDesiredCommand() {
        assertEquals(
            ParkingRadarStopAction.TURN_OFF,
            resolveParkingRadarStopAction(0f, MbCanBinaryState.Unknown),
        )
        assertEquals(
            ParkingRadarStopAction.TURN_ON,
            resolveParkingRadarStopAction(10f, MbCanBinaryState.Unknown),
        )
        assertEquals(
            ParkingRadarStopAction.TURN_OFF,
            resolveParkingRadarStopAction(0f, MbCanBinaryState.Unavailable("no signal")),
        )
        assertEquals(
            ParkingRadarStopAction.TURN_ON,
            resolveParkingRadarStopAction(10f, MbCanBinaryState.Unavailable("no signal")),
        )
    }

    @Test
    fun missingOrInvalidSpeedIsIgnored() {
        assertEquals(
            ParkingRadarStopAction.NONE,
            resolveParkingRadarStopAction(null, MbCanBinaryState.On),
        )
        assertEquals(
            ParkingRadarStopAction.NONE,
            resolveParkingRadarStopAction(Float.NaN, MbCanBinaryState.On),
        )
        assertEquals(
            ParkingRadarStopAction.NONE,
            resolveParkingRadarStopAction(Float.POSITIVE_INFINITY, MbCanBinaryState.Off),
        )
    }

    @Test
    fun speedSignDoesNotChangeTheStopDecision() {
        assertEquals(
            ParkingRadarStopAction.TURN_OFF,
            resolveParkingRadarStopAction(-0.5f, MbCanBinaryState.On),
        )
        assertEquals(
            ParkingRadarStopAction.TURN_ON,
            resolveParkingRadarStopAction(-1f, MbCanBinaryState.Off),
        )
    }

    @Test
    fun highSpeedAboveTurnOnCutoffDoesNotRequestTurnOn() {
        assertEquals(
            ParkingRadarStopAction.TURN_ON,
            resolveParkingRadarStopAction(PARKING_RADAR_MAX_TURN_ON_SPEED_KMH, MbCanBinaryState.Off),
        )
        assertEquals(
            ParkingRadarStopAction.NONE,
            resolveParkingRadarStopAction(PARKING_RADAR_MAX_TURN_ON_SPEED_KMH + 0.1f, MbCanBinaryState.Off),
        )
        assertEquals(
            ParkingRadarStopAction.NONE,
            resolveParkingRadarStopAction(48.375f, MbCanBinaryState.Off),
        )
    }

    @Test
    fun controller_startedAtCruisingSpeed_neverSpamsTurnOn() {
        val controller = ParkingRadarStopController()
        assertEquals(
            ParkingRadarStopAction.NONE,
            controller.evaluate(48.0f, MbCanBinaryState.Off, nowUptimeMs = 1_000L),
        )
        assertEquals(
            ParkingRadarStopAction.NONE,
            controller.evaluate(45.0f, MbCanBinaryState.Off, nowUptimeMs = 5_000L),
        )
        // Even if cruising slows down to 12 km/h without stopping, already settled in MOVING.
        assertEquals(
            ParkingRadarStopAction.NONE,
            controller.evaluate(12.0f, MbCanBinaryState.Off, nowUptimeMs = 10_000L),
        )
    }

    @Test
    fun controller_hysteresisAndBoundedRetriesPerTransition() {
        val controller = ParkingRadarStopController()
        // Stop -> sends TURN_OFF at most 2 times if ECU keeps reporting On.
        assertEquals(
            ParkingRadarStopAction.TURN_OFF,
            controller.evaluate(0.0f, MbCanBinaryState.On, nowUptimeMs = 1_000L),
        )
        assertEquals(
            ParkingRadarStopAction.NONE,
            controller.evaluate(0.0f, MbCanBinaryState.On, nowUptimeMs = 2_000L),
        )
        assertEquals(
            ParkingRadarStopAction.TURN_OFF,
            controller.evaluate(0.0f, MbCanBinaryState.On, nowUptimeMs = 4_500L),
        )
        assertEquals(
            ParkingRadarStopAction.NONE,
            controller.evaluate(0.0f, MbCanBinaryState.On, nowUptimeMs = 10_000L),
        )

        // Sub-hysteresis jitter (0.8 km/h < 1.5 km/h) stays in STOPPED and does not trigger TURN_ON.
        assertEquals(
            ParkingRadarStopAction.NONE,
            controller.evaluate(0.8f, MbCanBinaryState.Off, nowUptimeMs = 11_000L),
        )

        // Start moving (>= 1.5 km/h and <= 20 km/h) -> sends TURN_ON at most 2 times.
        assertEquals(
            ParkingRadarStopAction.TURN_ON,
            controller.evaluate(3.0f, MbCanBinaryState.Off, nowUptimeMs = 12_000L),
        )
        assertEquals(
            ParkingRadarStopAction.NONE,
            controller.evaluate(6.0f, MbCanBinaryState.Off, nowUptimeMs = 13_000L),
        )
        assertEquals(
            ParkingRadarStopAction.TURN_ON,
            controller.evaluate(10.0f, MbCanBinaryState.Off, nowUptimeMs = 15_500L),
        )
        // Third attempt is suppressed.
        assertEquals(
            ParkingRadarStopAction.NONE,
            controller.evaluate(14.0f, MbCanBinaryState.Off, nowUptimeMs = 20_000L),
        )

        // Next full stop resets transition budget.
        assertEquals(
            ParkingRadarStopAction.TURN_OFF,
            controller.evaluate(0.0f, MbCanBinaryState.On, nowUptimeMs = 25_000L),
        )
    }

    @Test
    fun controller_acceleratingPastCutoffStopsRetryingTurnOn() {
        val controller = ParkingRadarStopController()
        // Begin stopped with radar off.
        assertEquals(
            ParkingRadarStopAction.NONE,
            controller.evaluate(0.0f, MbCanBinaryState.Off, nowUptimeMs = 1_000L),
        )
        // First TURN_ON attempt at low speed.
        assertEquals(
            ParkingRadarStopAction.TURN_ON,
            controller.evaluate(5.0f, MbCanBinaryState.Off, nowUptimeMs = 2_000L),
        )
        // Car accelerates past 20 km/h before retry cooldown expires -> phase settles, no second try.
        assertEquals(
            ParkingRadarStopAction.NONE,
            controller.evaluate(25.0f, MbCanBinaryState.Off, nowUptimeMs = 6_000L),
        )
        assertEquals(
            ParkingRadarStopAction.NONE,
            controller.evaluate(15.0f, MbCanBinaryState.Off, nowUptimeMs = 10_000L),
        )
    }

    @Test
    fun parkingRadarSignalUsesSlowPollingCategory() {
        assertEquals(
            vad.dashing.tbox.mbcan.MbCanSignalCategory.SLOW,
            vad.dashing.tbox.mbcan.MbCanSignal.ParkingRadar.category,
        )
    }

    @Test
    fun parkingRadarCommandValuesAreCorrect() {
        assertEquals(2, MbCanKnownVehiclePropertyId.PARKING_RADAR_SWITCH_VALUE_ON)
        assertEquals(1, MbCanKnownVehiclePropertyId.PARKING_RADAR_SWITCH_VALUE_OFF)
    }
}
