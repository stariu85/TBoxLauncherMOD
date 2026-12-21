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
    fun parkingRadarCommandValuesAreCorrect() {
        assertEquals(2, MbCanKnownVehiclePropertyId.PARKING_RADAR_SWITCH_VALUE_ON)
        assertEquals(1, MbCanKnownVehiclePropertyId.PARKING_RADAR_SWITCH_VALUE_OFF)
    }
}
