package vad.dashing.tbox.ui.launcher

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import vad.dashing.tbox.mbcan.decodeMbCanParkingBrake

class LauncherDriveViewConditionTest {

    @Test
    fun topViewByDefaultInDriveAndParkModeOnPark() {
        assertFalse(isDriveViewActive(speedKmh = 0f, pasObstacle = false, isParkGear = true, isDriveGear = false, accActive = false, cameraSwitchMode = CAMERA_SWITCH_MODE_DRIVE_AND_PARK))
    }

    @Test
    fun driveViewInDriveAndParkModeWhenInDriveGear() {
        assertTrue(isDriveViewActive(speedKmh = 0f, pasObstacle = true, isParkGear = false, isDriveGear = true, accActive = false, cameraSwitchMode = CAMERA_SWITCH_MODE_DRIVE_AND_PARK))
        assertTrue(isDriveViewActive(speedKmh = 10f, pasObstacle = true, isParkGear = false, isDriveGear = true, accActive = false, cameraSwitchMode = CAMERA_SWITCH_MODE_DRIVE_AND_PARK))
    }

    @Test
    fun topViewInSmartModeWhenPasObstacleDetectedOrPark() {
        assertFalse(isDriveViewActive(speedKmh = 25f, pasObstacle = true, isParkGear = false, isDriveGear = true, accActive = false, cameraSwitchMode = CAMERA_SWITCH_MODE_PAS_AND_PARK))
        assertFalse(isDriveViewActive(speedKmh = 25f, pasObstacle = false, isParkGear = true, isDriveGear = false, accActive = false, cameraSwitchMode = CAMERA_SWITCH_MODE_PAS_AND_PARK))
    }

    @Test
    fun topViewWhenBodyDoorOrTrunkOpen() {
        assertFalse(isDriveViewActive(speedKmh = 25f, pasObstacle = false, hasBodyOpen = true, isParkGear = false, isDriveGear = true, accActive = false, cameraSwitchMode = CAMERA_SWITCH_MODE_PAS_AND_PARK))
        assertFalse(isDriveViewActive(speedKmh = 25f, pasObstacle = false, hasBodyOpen = true, isParkGear = false, isDriveGear = true, accActive = false, cameraSwitchMode = CAMERA_SWITCH_MODE_DRIVE_AND_PARK))
    }

    @Test
    fun smartModeSpeed20KmhThresholdTest() {
        assertFalse(isDriveViewActive(speedKmh = 15f, pasObstacle = false, cameraSwitchMode = CAMERA_SWITCH_MODE_PAS_AND_PARK, currentSmartDriveView = false))
        assertTrue(isDriveViewActive(speedKmh = 20f, pasObstacle = false, cameraSwitchMode = CAMERA_SWITCH_MODE_PAS_AND_PARK, currentSmartDriveView = true))
    }

    @Test
    fun driveViewWhenMovingAtSpeed() {
        assertTrue(isDriveViewActive(speedKmh = 20f, pasObstacle = false, isParkGear = false, isDriveGear = true, accActive = false))
    }

    @Test
    fun driveViewWhenAccActiveEvenAtZeroSpeedNotInPark() {
        assertTrue(isDriveViewActive(speedKmh = 0f, pasObstacle = true, isParkGear = false, isDriveGear = false, accActive = true))
    }

    @Test
    fun driveViewWhenRacingActiveNotInPark() {
        assertTrue(isDriveViewActive(speedKmh = 0f, pasObstacle = true, isParkGear = false, isDriveGear = false, accActive = false, racing = true))
    }

    @Test
    fun manualMotionModeFullLifecycle() {
        // 1. After startup, stationary -> top view
        var latched = nextManualMotionDriveViewState(
            currentActive = false,
            speedKmh = 0f,
            hasBodyOpen = false,
            isParkingBrakeOn = false,
            isStartupGracePeriod = false,
        )
        assertFalse(latched)
        assertFalse(
            isDriveViewActive(
                speedKmh = 0f,
                cameraSwitchMode = CAMERA_SWITCH_MODE_DRIVE_AND_PARK,
                isManualGearbox = true,
                isParkingBrakeOn = false,
                currentManualMotionDriveView = latched,
            ),
        )

        // 2. Start moving -> switches to rear/drive view
        latched = nextManualMotionDriveViewState(
            currentActive = latched,
            speedKmh = 2f,
            hasBodyOpen = false,
            isParkingBrakeOn = false,
        )
        assertTrue(latched)
        assertTrue(
            isDriveViewActive(
                speedKmh = 2f,
                cameraSwitchMode = CAMERA_SWITCH_MODE_DRIVE_AND_PARK,
                isManualGearbox = true,
                isParkingBrakeOn = false,
                currentManualMotionDriveView = latched,
            ),
        )

        // 3. Stop at traffic light (speed = 0, no door open, no parking brake) -> stays in rear/drive view
        latched = nextManualMotionDriveViewState(
            currentActive = latched,
            speedKmh = 0f,
            hasBodyOpen = false,
            isParkingBrakeOn = false,
        )
        assertTrue(latched)
        assertTrue(
            isDriveViewActive(
                speedKmh = 0f,
                cameraSwitchMode = CAMERA_SWITCH_MODE_DRIVE_AND_PARK,
                isManualGearbox = true,
                isParkingBrakeOn = false,
                currentManualMotionDriveView = latched,
            ),
        )

        // 4. Open door/trunk -> switches back to top view and clears latch
        latched = nextManualMotionDriveViewState(
            currentActive = latched,
            speedKmh = 0f,
            hasBodyOpen = true,
            isParkingBrakeOn = false,
        )
        assertFalse(latched)
        assertFalse(
            isDriveViewActive(
                speedKmh = 0f,
                hasBodyOpen = true,
                cameraSwitchMode = CAMERA_SWITCH_MODE_DRIVE_AND_PARK,
                isManualGearbox = true,
                isParkingBrakeOn = false,
                currentManualMotionDriveView = latched,
            ),
        )

        // 5. Close door/trunk while stationary -> stays in top view until moving again
        latched = nextManualMotionDriveViewState(
            currentActive = latched,
            speedKmh = 0f,
            hasBodyOpen = false,
            isParkingBrakeOn = false,
        )
        assertFalse(latched)

        // 6. Start moving again -> back to rear/drive view
        latched = nextManualMotionDriveViewState(
            currentActive = latched,
            speedKmh = 3f,
            hasBodyOpen = false,
            isParkingBrakeOn = false,
        )
        assertTrue(latched)

        // 7. Engage parking brake -> immediately back to top view and clears latch
        assertFalse(
            isDriveViewActive(
                speedKmh = 0f,
                cameraSwitchMode = CAMERA_SWITCH_MODE_DRIVE_AND_PARK,
                isManualGearbox = true,
                isParkingBrakeOn = true,
                currentManualMotionDriveView = latched,
            ),
        )
        latched = nextManualMotionDriveViewState(
            currentActive = latched,
            speedKmh = 0f,
            hasBodyOpen = false,
            isParkingBrakeOn = true,
        )
        assertFalse(latched)

        // 8. Release parking brake while still stopped -> stays in top view
        latched = nextManualMotionDriveViewState(
            currentActive = latched,
            speedKmh = 0f,
            hasBodyOpen = false,
            isParkingBrakeOn = false,
        )
        assertFalse(latched)

        // 9. Gain speed again -> switches back to rear/drive view
        latched = nextManualMotionDriveViewState(
            currentActive = latched,
            speedKmh = 1.5f,
            hasBodyOpen = false,
            isParkingBrakeOn = false,
        )
        assertTrue(latched)
        assertTrue(
            isDriveViewActive(
                speedKmh = 1.5f,
                cameraSwitchMode = CAMERA_SWITCH_MODE_DRIVE_AND_PARK,
                isManualGearbox = true,
                isParkingBrakeOn = false,
                currentManualMotionDriveView = latched,
            ),
        )
    }

    @Test
    fun manualMotionModeRespectsStartupGracePeriod() {
        val latched = nextManualMotionDriveViewState(
            currentActive = false,
            speedKmh = 10f,
            hasBodyOpen = false,
            isParkingBrakeOn = false,
            isStartupGracePeriod = true,
        )
        assertFalse(latched)
    }

    @Test
    fun avmKeepsTopViewWhenDriveConditionAppearsWhileStationary() {
        assertTrue(
            shouldHoldTopViewForAvm(
                holdRequested = true,
                isAvmActive = true,
                rawDriveView = true,
                speedKmh = 0f,
                accActive = false,
                racing = false,
                forceTopView = false,
            ),
        )
        assertTrue(
            shouldHoldTopViewForAvm(
                holdRequested = true,
                isAvmActive = false,
                rawDriveView = true,
                speedKmh = 0f,
                accActive = false,
                racing = false,
                forceTopView = false,
            ),
        )
    }

    @Test
    fun avmReleasesTopViewWhenVehicleStartsMoving() {
        assertFalse(
            shouldHoldTopViewForAvm(
                holdRequested = true,
                isAvmActive = false,
                rawDriveView = true,
                speedKmh = 1f,
                accActive = false,
                racing = false,
                forceTopView = false,
            ),
        )
    }

    @Test
    fun avmReleasesTopViewForAccAndRacing() {
        assertFalse(
            shouldHoldTopViewForAvm(
                holdRequested = true,
                isAvmActive = false,
                rawDriveView = true,
                speedKmh = 0f,
                accActive = true,
                racing = false,
                forceTopView = false,
            ),
        )
        assertFalse(
            shouldHoldTopViewForAvm(
                holdRequested = true,
                isAvmActive = false,
                rawDriveView = true,
                speedKmh = 0f,
                accActive = false,
                racing = true,
                forceTopView = false,
            ),
        )
    }

    @Test
    fun avmDoesNotForceTopViewWhenDriveViewWasAlreadyVisible() {
        assertFalse(
            shouldHoldTopViewForAvm(
                holdRequested = false,
                isAvmActive = true,
                rawDriveView = true,
                speedKmh = 0f,
                accActive = false,
                racing = false,
                forceTopView = false,
            ),
        )
    }

    @Test
    fun avmDoesNotDeferForcedTopViewWhenParkEngagedFromDriveView() {
        assertTrue(shouldDeferDriveViewForAvm(isAvmActive = true, forceTopView = false))
        assertFalse(shouldDeferDriveViewForAvm(isAvmActive = true, forceTopView = true))
        assertFalse(shouldDeferDriveViewForAvm(isAvmActive = false, forceTopView = true))
    }

    @Test
    fun avmReleasesTopViewWhenDriveConditionClearsOrTopViewIsForced() {
        assertFalse(
            shouldHoldTopViewForAvm(
                holdRequested = true,
                isAvmActive = false,
                rawDriveView = false,
                speedKmh = 0f,
                accActive = false,
                racing = false,
                forceTopView = false,
            ),
        )
        assertFalse(
            shouldHoldTopViewForAvm(
                holdRequested = true,
                isAvmActive = false,
                rawDriveView = true,
                speedKmh = 0f,
                accActive = false,
                racing = false,
                forceTopView = true,
            ),
        )
    }

    @Test
    fun decodeMbCanParkingBrakeHandlesBcmLampAndEpbActuator() {
        assertTrue(decodeMbCanParkingBrake(epbActuatorSts = 2, epbParkLampSts = null, previousOn = false))
        assertTrue(decodeMbCanParkingBrake(epbActuatorSts = null, epbParkLampSts = 2, previousOn = false))
        assertFalse(decodeMbCanParkingBrake(epbActuatorSts = 0, epbParkLampSts = 1, previousOn = true))
        assertFalse(decodeMbCanParkingBrake(epbActuatorSts = null, epbParkLampSts = 1, previousOn = true))
        assertFalse(decodeMbCanParkingBrake(epbActuatorSts = 3, epbParkLampSts = 0, previousOn = true))
        assertTrue(decodeMbCanParkingBrake(epbActuatorSts = null, epbParkLampSts = 0, previousOn = true))
        assertFalse(decodeMbCanParkingBrake(epbActuatorSts = null, epbParkLampSts = null, previousOn = false))
    }
}
