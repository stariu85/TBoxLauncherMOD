package vad.dashing.tbox.ui.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import vad.dashing.tbox.R
import vad.dashing.tbox.mbcan.MbCanKnownVehiclePropertyId

class SeatAdjustOverlaySpecTest {

    @Test
    fun driverSpecTargetsDriverSeatCanPropertiesAndUnmirroredIcon() {
        assertEquals(MbCanKnownVehiclePropertyId.DRIVER_SEAT_BACK_FR, DriverSeatAdjustSpec.backrestPropertyId)
        assertEquals(MbCanKnownVehiclePropertyId.DRIVER_SEAT_FR, DriverSeatAdjustSpec.positionPropertyId)
        assertEquals(MbCanKnownVehiclePropertyId.DRIVER_SEAT_REAR_END_UD, DriverSeatAdjustSpec.heightPropertyId)
        assertEquals(R.string.seat_adjust_driver_title, DriverSeatAdjustSpec.titleResId)
        assertFalse(DriverSeatAdjustSpec.mirrorIcon)
    }

    @Test
    fun passengerSpecTargetsPassengerSeatCanPropertiesAndMirroredIcon() {
        assertEquals(MbCanKnownVehiclePropertyId.PASSENGER_SEAT_BACK_FR, PassengerSeatAdjustSpec.backrestPropertyId)
        assertEquals(MbCanKnownVehiclePropertyId.PASSENGER_SEAT_FR, PassengerSeatAdjustSpec.positionPropertyId)
        assertNull(PassengerSeatAdjustSpec.heightPropertyId)
        assertEquals(R.string.seat_adjust_passenger_title, PassengerSeatAdjustSpec.titleResId)
        assertTrue(PassengerSeatAdjustSpec.mirrorIcon)
    }

    @Test
    fun resolveSeatSliderCommandMapsDeadzoneAndDirections() {
        assertEquals(1, resolveSeatSliderCommand(-0.16f))
        assertEquals(1, resolveSeatSliderCommand(-1f))
        assertEquals(0, resolveSeatSliderCommand(-0.15f))
        assertEquals(0, resolveSeatSliderCommand(0f))
        assertEquals(0, resolveSeatSliderCommand(0.15f))
        assertEquals(2, resolveSeatSliderCommand(0.16f))
        assertEquals(2, resolveSeatSliderCommand(1f))
    }

    @Test
    fun resolveSeatVerticalSliderValueCoversFullTrack() {
        assertEquals(-1f, resolveSeatVerticalSliderValue(10f, 200f, 10f), 0f)
        assertEquals(0f, resolveSeatVerticalSliderValue(100f, 200f, 10f), 0.0001f)
        assertEquals(1f, resolveSeatVerticalSliderValue(190f, 200f, 10f), 0f)
        assertEquals(-1f, resolveSeatVerticalSliderValue(-20f, 200f, 10f), 0f)
        assertEquals(1f, resolveSeatVerticalSliderValue(220f, 200f, 10f), 0f)
    }
}
