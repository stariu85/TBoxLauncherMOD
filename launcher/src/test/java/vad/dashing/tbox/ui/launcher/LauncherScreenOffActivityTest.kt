package vad.dashing.tbox.ui.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.Locale

class LauncherScreenOffActivityTest {

    @Test
    fun formatScreenOffClockTime_formats24HourWithoutSeconds() {
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 8)
            set(Calendar.MINUTE, 5)
            set(Calendar.SECOND, 42)
        }

        val formatted = formatScreenOffClockTime(
            timeMillis = cal.timeInMillis,
            is24Hour = true,
            locale = Locale.US,
        )

        assertEquals("08:05", formatted)
        assertEquals(1, formatted.count { it == ':' })
    }

    @Test
    fun formatScreenOffClockTime_formats12HourWithoutSeconds() {
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 17)
            set(Calendar.MINUTE, 30)
            set(Calendar.SECOND, 59)
        }

        val formatted = formatScreenOffClockTime(
            timeMillis = cal.timeInMillis,
            is24Hour = false,
            locale = Locale.US,
        )

        assertEquals("5:30", formatted)
        assertEquals(1, formatted.count { it == ':' })
    }

    @Test
    fun screenOffAction_isRegisteredAcrossAllCatalogsAndPickers() {
        assertTrue(QUICK_CONTROL_CATALOG.any { it.actionKey == "screen_off" })
        assertTrue(ALL_CLIMATE_DOCK_BUTTONS.any { it.id == "screen_off" })
        assertTrue(LauncherTopBarDescriptors.ALL_BUTTONS.any { it.id == "screen_off" })
        assertEquals("screen_off", EDGE_GESTURE_ACTION_SCREEN_OFF)
    }
}
