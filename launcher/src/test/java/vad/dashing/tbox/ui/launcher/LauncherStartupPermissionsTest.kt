package vad.dashing.tbox.ui.launcher

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LauncherStartupPermissionsTest {

    @Test
    fun initialVehicleSetupShowsBeforePermissionWarning() {
        assertFalse(
            LauncherStartupPermissionPolicy.shouldShow(
                initialVehicleSetupPending = true,
                dismissed = false,
                missingPermissionCount = 1,
            ),
        )
    }

    @Test
    fun missingPermissionsShowAfterInitialVehicleSetup() {
        assertTrue(
            LauncherStartupPermissionPolicy.shouldShow(
                initialVehicleSetupPending = false,
                dismissed = false,
                missingPermissionCount = 1,
            ),
        )
    }

    @Test
    fun completePermissionsDoNotShowWarning() {
        assertFalse(
            LauncherStartupPermissionPolicy.shouldShow(
                initialVehicleSetupPending = false,
                dismissed = false,
                missingPermissionCount = 0,
            ),
        )
    }

    @Test
    fun dismissedWarningStaysHidden() {
        assertFalse(
            LauncherStartupPermissionPolicy.shouldShow(
                initialVehicleSetupPending = false,
                dismissed = true,
                missingPermissionCount = 1,
            ),
        )
    }
}
