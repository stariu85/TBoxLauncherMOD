package vad.dashing.tbox.ui.launcher

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LauncherSolarThemeSyncTest {

    @Test
    fun canReadySyncWritesLightThemeWhenLauncherIsAlreadyLight() {
        assertTrue(
            shouldSynchronizeSolarSystemTheme(
                systemDark = false,
                targetDark = false,
                forceSystemWrite = true,
            ),
        )
    }

    @Test
    fun regularSyncSkipsMatchingSystemTheme() {
        assertFalse(
            shouldSynchronizeSolarSystemTheme(
                systemDark = true,
                targetDark = true,
                forceSystemWrite = false,
            ),
        )
    }

    @Test
    fun regularSyncWritesDifferentOrUnknownSystemTheme() {
        assertTrue(
            shouldSynchronizeSolarSystemTheme(
                systemDark = true,
                targetDark = false,
                forceSystemWrite = false,
            ),
        )
        assertTrue(
            shouldSynchronizeSolarSystemTheme(
                systemDark = null,
                targetDark = false,
                forceSystemWrite = false,
            ),
        )
    }
}
