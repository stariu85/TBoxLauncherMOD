package vad.dashing.tbox.ui.launcher

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LauncherInitialVehicleSetupTest {

    @Test
    fun freshInstallShowsSetup() {
        assertTrue(
            LauncherInitialVehicleSetupPolicy.shouldShow(
                firstInstallTimeMs = 1_000L,
                lastUpdateTimeMs = 1_000L,
                setupCompleted = false,
            )
        )
    }

    @Test
    fun appUpdateDoesNotShowSetup() {
        assertFalse(
            LauncherInitialVehicleSetupPolicy.shouldShow(
                firstInstallTimeMs = 1_000L,
                lastUpdateTimeMs = 2_000L,
                setupCompleted = false,
            )
        )
    }

    @Test
    fun completedSetupDoesNotShowAgain() {
        assertFalse(
            LauncherInitialVehicleSetupPolicy.shouldShow(
                firstInstallTimeMs = 1_000L,
                lastUpdateTimeMs = 1_000L,
                setupCompleted = true,
            )
        )
    }
}
