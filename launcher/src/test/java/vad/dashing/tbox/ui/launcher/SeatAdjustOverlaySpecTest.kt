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
        assertTrue(DriverSeatAdjustSpec.mirrorIcon)
        assertFalse(DriverSeatAdjustSpec.mirrorSeat)
    }

    @Test
    fun passengerSpecTargetsPassengerSeatCanPropertiesAndMirroredIcon() {
        assertEquals(MbCanKnownVehiclePropertyId.PASSENGER_SEAT_BACK_FR, PassengerSeatAdjustSpec.backrestPropertyId)
        assertEquals(MbCanKnownVehiclePropertyId.PASSENGER_SEAT_FR, PassengerSeatAdjustSpec.positionPropertyId)
        assertNull(PassengerSeatAdjustSpec.heightPropertyId)
        assertEquals(R.string.seat_adjust_passenger_title, PassengerSeatAdjustSpec.titleResId)
        assertFalse(PassengerSeatAdjustSpec.mirrorIcon)
        assertTrue(PassengerSeatAdjustSpec.mirrorSeat)
    }

    @Test
    fun resolveSeatTouchZoneSplitsBackrestAndBase() {
        val viewWidth = 380f
        val viewHeight = 425f
        fun zone(svgX: Float, svgY: Float, mirrored: Boolean = false): SeatTouchZone = resolveSeatTouchZone(
            localX = (svgX - SEAT_VIEW_LEFT) / SEAT_VIEW_WIDTH * viewWidth,
            localY = (svgY - SEAT_VIEW_TOP) / SEAT_VIEW_HEIGHT * viewHeight,
            viewWidth = viewWidth,
            viewHeight = viewHeight,
            mirrored = mirrored,
        )
        assertEquals(SeatTouchZone.Backrest, zone(700f, 300f))
        assertEquals(SeatTouchZone.Backrest, zone(750f, 700f))
        assertEquals(SeatTouchZone.Base, zone(350f, 750f))
        assertEquals(SeatTouchZone.None, zone(100f, 100f))
        assertEquals(SeatTouchZone.None, zone(900f, 900f))
        // Passenger seat is mirrored: the same local point on the left now hits the backrest.
        assertEquals(SeatTouchZone.None, zone(300f, 300f))
        assertEquals(SeatTouchZone.Backrest, zone(300f, 300f, mirrored = true))
    }

    @Test
    fun resolveSeatDragCommandMapsDeadzoneAndDirections() {
        assertEquals(1, resolveSeatDragCommand(-10f, 6f))
        assertEquals(1, resolveSeatDragCommand(-100f, 6f))
        assertEquals(0, resolveSeatDragCommand(-6f, 6f))
        assertEquals(0, resolveSeatDragCommand(0f, 6f))
        assertEquals(0, resolveSeatDragCommand(6f, 6f))
        assertEquals(2, resolveSeatDragCommand(10f, 6f))
        assertEquals(2, resolveSeatDragCommand(100f, 6f))
    }

    @Test
    fun resolveSeatDragFractionClampsToUnitRange() {
        assertEquals(-1f, resolveSeatDragFraction(-200f, 90f), 0f)
        assertEquals(-0.5f, resolveSeatDragFraction(-45f, 90f), 0.0001f)
        assertEquals(0f, resolveSeatDragFraction(0f, 90f), 0f)
        assertEquals(0.5f, resolveSeatDragFraction(45f, 90f), 0.0001f)
        assertEquals(1f, resolveSeatDragFraction(200f, 90f), 0f)
        assertEquals(0f, resolveSeatDragFraction(10f, 0f), 0f)
    }
}
