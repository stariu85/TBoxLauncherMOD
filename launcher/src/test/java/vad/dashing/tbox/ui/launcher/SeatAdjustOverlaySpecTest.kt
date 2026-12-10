package vad.dashing.tbox.ui.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import vad.dashing.tbox.R
import vad.dashing.tbox.mbcan.MbCanKnownVehiclePropertyId

class SeatAdjustOverlaySpecTest {

    @Test
    fun driverSpecTargetsDriverSeatCanPropertiesAndUnmirroredIcon() {
        assertEquals(MbCanKnownVehiclePropertyId.DRIVER_SEAT_BACK_FR, DriverSeatAdjustSpec.backrestPropertyId)
        assertEquals(MbCanKnownVehiclePropertyId.DRIVER_SEAT_FR, DriverSeatAdjustSpec.positionPropertyId)
        assertEquals(R.string.seat_adjust_driver_title, DriverSeatAdjustSpec.titleResId)
        assertFalse(DriverSeatAdjustSpec.mirrorIcon)
    }

    @Test
    fun passengerSpecTargetsPassengerSeatCanPropertiesAndMirroredIcon() {
        assertEquals(MbCanKnownVehiclePropertyId.PASSENGER_SEAT_BACK_FR, PassengerSeatAdjustSpec.backrestPropertyId)
        assertEquals(MbCanKnownVehiclePropertyId.PASSENGER_SEAT_FR, PassengerSeatAdjustSpec.positionPropertyId)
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
}
