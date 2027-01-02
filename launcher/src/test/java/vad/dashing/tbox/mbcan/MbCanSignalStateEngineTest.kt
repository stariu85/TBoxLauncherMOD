package vad.dashing.tbox.mbcan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MbCanSignalStateEngineTest {

    @Test
    fun decodeHvacFrontDefrostMbCanRaw_onlyDefrostOnlyIsOn() {
        assertEquals(
            MbCanBinaryState.On,
            MbCanSignalStateEngine.decodeHvacFrontDefrostMbCanRaw(
                MbCanKnownVehiclePropertyId.HVAC_FAN_DIRECTION_DEFROST
            )
        )
        assertEquals(
            MbCanBinaryState.Off,
            MbCanSignalStateEngine.decodeHvacFrontDefrostMbCanRaw(
                MbCanKnownVehiclePropertyId.HVAC_FAN_DIRECTION_DEFROST_FOOT
            )
        )
        assertEquals(
            MbCanBinaryState.Off,
            MbCanSignalStateEngine.decodeHvacFrontDefrostMbCanRaw(
                MbCanKnownVehiclePropertyId.HVAC_FAN_DIRECTION_FACE
            )
        )
        assertEquals(
            MbCanBinaryState.Off,
            MbCanSignalStateEngine.decodeHvacFrontDefrostMbCanRaw(
                MbCanKnownVehiclePropertyId.HVAC_FAN_DIRECTION_FOOT
            )
        )
        assertEquals(
            MbCanBinaryState.Off,
            MbCanSignalStateEngine.decodeHvacFrontDefrostMbCanRaw(
                MbCanKnownVehiclePropertyId.HVAC_FAN_DIRECTION_FACE_FOOT
            )
        )
        assertEquals(
            MbCanBinaryState.Unknown,
            MbCanSignalStateEngine.decodeHvacFrontDefrostMbCanRaw(0)
        )
    }

    @Test
    fun isHvacFanDirectionActive_highlightsRegularModesOnlyWhenFanRunning() {
        assertTrue(
            MbCanSignalStateEngine.isHvacFanDirectionActive(
                fanSpeedRaw = 2,
                directionRaw = MbCanKnownVehiclePropertyId.HVAC_FAN_DIRECTION_FACE
            )
        )
        assertTrue(
            MbCanSignalStateEngine.isHvacFanDirectionActive(
                fanSpeedRaw = 1,
                directionRaw = MbCanKnownVehiclePropertyId.HVAC_FAN_DIRECTION_FOOT
            )
        )
        assertTrue(
            MbCanSignalStateEngine.isHvacFanDirectionActive(
                fanSpeedRaw = 3,
                directionRaw = MbCanKnownVehiclePropertyId.HVAC_FAN_DIRECTION_FACE_FOOT
            )
        )
        assertTrue(
            MbCanSignalStateEngine.isHvacFanDirectionActive(
                fanSpeedRaw = 4,
                directionRaw = MbCanKnownVehiclePropertyId.HVAC_FAN_DIRECTION_DEFROST_FOOT
            )
        )
        assertFalse(
            MbCanSignalStateEngine.isHvacFanDirectionActive(
                fanSpeedRaw = 4,
                directionRaw = MbCanKnownVehiclePropertyId.HVAC_FAN_DIRECTION_DEFROST
            )
        )
        assertFalse(
            MbCanSignalStateEngine.isHvacFanDirectionActive(
                fanSpeedRaw = 0,
                directionRaw = MbCanKnownVehiclePropertyId.HVAC_FAN_DIRECTION_DEFROST_FOOT
            )
        )
        assertFalse(
            MbCanSignalStateEngine.isHvacFanDirectionActive(
                fanSpeedRaw = 2,
                directionRaw = null
            )
        )
    }

    @Test
    fun resolveHvacFrontDefrostMbCanToggleTarget_alwaysEnablesDefrostOnlyWhenOff() {
        // When defrost-only is off (including defrost+foot), pressing the button must target HVAC_FAN_DIRECTION_DEFROST (4)
        assertEquals(
            MbCanKnownVehiclePropertyId.HVAC_FAN_DIRECTION_DEFROST,
            MbCanSignalStateEngine.resolveHvacFrontDefrostMbCanToggleTarget(
                MbCanKnownVehiclePropertyId.HVAC_FAN_DIRECTION_FOOT
            )
        )
        assertEquals(
            MbCanKnownVehiclePropertyId.HVAC_FAN_DIRECTION_DEFROST,
            MbCanSignalStateEngine.resolveHvacFrontDefrostMbCanToggleTarget(
                MbCanKnownVehiclePropertyId.HVAC_FAN_DIRECTION_FACE
            )
        )
        assertEquals(
            MbCanKnownVehiclePropertyId.HVAC_FAN_DIRECTION_DEFROST,
            MbCanSignalStateEngine.resolveHvacFrontDefrostMbCanToggleTarget(
                MbCanKnownVehiclePropertyId.HVAC_FAN_DIRECTION_FACE_FOOT
            )
        )
        assertEquals(
            MbCanKnownVehiclePropertyId.HVAC_FAN_DIRECTION_DEFROST,
            MbCanSignalStateEngine.resolveHvacFrontDefrostMbCanToggleTarget(
                MbCanKnownVehiclePropertyId.HVAC_FAN_DIRECTION_DEFROST_FOOT
            )
        )
    }

    @Test
    fun resolveHvacFrontDefrostMbCanToggleTarget_disablesDefrostWhenOn() {
        // When defrost-only is on, pressing the button turns it off to face
        assertEquals(
            MbCanKnownVehiclePropertyId.HVAC_FAN_DIRECTION_FACE,
            MbCanSignalStateEngine.resolveHvacFrontDefrostMbCanToggleTarget(
                MbCanKnownVehiclePropertyId.HVAC_FAN_DIRECTION_DEFROST
            )
        )
    }

    @Test
    fun decodeRearFogMbCanRaw_uses1OffAnd2On() {
        assertEquals(MbCanBinaryState.Off, MbCanSignalStateEngine.decodeRearFogMbCanRaw(1))
        assertEquals(MbCanBinaryState.On, MbCanSignalStateEngine.decodeRearFogMbCanRaw(2))
        assertEquals(MbCanBinaryState.Unknown, MbCanSignalStateEngine.decodeRearFogMbCanRaw(0))
        assertEquals(MbCanBinaryState.Unknown, MbCanSignalStateEngine.decodeRearFogMbCanRaw(-1))
    }
}
