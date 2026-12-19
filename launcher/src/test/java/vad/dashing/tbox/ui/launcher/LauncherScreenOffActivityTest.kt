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
    fun formatScreenOffClockDate_formatsAllModesInRussian() {
        val cal = Calendar.getInstance().apply {
            set(Calendar.YEAR, 2026)
            set(Calendar.MONTH, Calendar.DECEMBER)
            set(Calendar.DAY_OF_MONTH, 19)
            set(Calendar.HOUR_OF_DAY, 14)
            set(Calendar.MINUTE, 35)
        }
        val ruLocale = Locale.forLanguageTag("ru")

        assertEquals(
            "Суббота, 19 декабря",
            formatScreenOffClockDate(cal.timeInMillis, ScreenOffDateFormatMode.WEEKDAY_DATE_WORDS, ruLocale),
        )
        assertEquals(
            "19 декабря, суббота",
            formatScreenOffClockDate(cal.timeInMillis, ScreenOffDateFormatMode.DATE_WORDS_WEEKDAY, ruLocale),
        )
        assertEquals(
            "Суббота, 19.12.2026",
            formatScreenOffClockDate(cal.timeInMillis, ScreenOffDateFormatMode.WEEKDAY_DATE_NUMERIC, ruLocale),
        )
        assertEquals(
            "19.12.2026, суббота",
            formatScreenOffClockDate(cal.timeInMillis, ScreenOffDateFormatMode.DATE_NUMERIC_WEEKDAY, ruLocale),
        )
    }

    @Test
    fun formatScreenOffClockDate_formatsAllModesInEnglish() {
        val cal = Calendar.getInstance().apply {
            set(Calendar.YEAR, 2026)
            set(Calendar.MONTH, Calendar.DECEMBER)
            set(Calendar.DAY_OF_MONTH, 19)
            set(Calendar.HOUR_OF_DAY, 14)
            set(Calendar.MINUTE, 35)
        }
        val enLocale = Locale.forLanguageTag("en")

        assertEquals(
            "Saturday, 19 December",
            formatScreenOffClockDate(cal.timeInMillis, ScreenOffDateFormatMode.WEEKDAY_DATE_WORDS, enLocale),
        )
        assertEquals(
            "19 December, Saturday",
            formatScreenOffClockDate(cal.timeInMillis, ScreenOffDateFormatMode.DATE_WORDS_WEEKDAY, enLocale),
        )
        assertEquals(
            "Saturday, 19.12.2026",
            formatScreenOffClockDate(cal.timeInMillis, ScreenOffDateFormatMode.WEEKDAY_DATE_NUMERIC, enLocale),
        )
        assertEquals(
            "19.12.2026, Saturday",
            formatScreenOffClockDate(cal.timeInMillis, ScreenOffDateFormatMode.DATE_NUMERIC_WEEKDAY, enLocale),
        )
    }

    @Test
    fun screenOffDateFormatMode_cyclesAllFourModesAndFallsBackSafely() {
        assertEquals(
            ScreenOffDateFormatMode.DATE_WORDS_WEEKDAY,
            ScreenOffDateFormatMode.WEEKDAY_DATE_WORDS.next(),
        )
        assertEquals(
            ScreenOffDateFormatMode.WEEKDAY_DATE_NUMERIC,
            ScreenOffDateFormatMode.DATE_WORDS_WEEKDAY.next(),
        )
        assertEquals(
            ScreenOffDateFormatMode.DATE_NUMERIC_WEEKDAY,
            ScreenOffDateFormatMode.WEEKDAY_DATE_NUMERIC.next(),
        )
        assertEquals(
            ScreenOffDateFormatMode.WEEKDAY_DATE_WORDS,
            ScreenOffDateFormatMode.DATE_NUMERIC_WEEKDAY.next(),
        )
        assertEquals(
            ScreenOffDateFormatMode.WEEKDAY_DATE_WORDS,
            ScreenOffDateFormatMode.fromCode(-1),
        )
        assertEquals(
            ScreenOffDateFormatMode.DATE_NUMERIC_WEEKDAY,
            ScreenOffDateFormatMode.fromCode(ScreenOffDateFormatMode.DATE_NUMERIC_WEEKDAY.code),
        )
    }

    @Test
    fun formatScreenOffClockDateLines_splitsAndSwapsWeekdayAndDate() {
        val cal = Calendar.getInstance().apply {
            set(Calendar.YEAR, 2026)
            set(Calendar.MONTH, Calendar.DECEMBER)
            set(Calendar.DAY_OF_MONTH, 19)
            set(Calendar.HOUR_OF_DAY, 14)
            set(Calendar.MINUTE, 35)
        }
        val ruLocale = Locale.forLanguageTag("ru")

        assertEquals(
            "Суббота" to "19 декабря",
            formatScreenOffClockDateLines(cal.timeInMillis, ScreenOffDateFormatMode.WEEKDAY_DATE_WORDS, ruLocale),
        )
        assertEquals(
            "19 декабря" to "Суббота",
            formatScreenOffClockDateLines(cal.timeInMillis, ScreenOffDateFormatMode.DATE_WORDS_WEEKDAY, ruLocale),
        )
        assertEquals(
            "Суббота" to "19.12.2026",
            formatScreenOffClockDateLines(cal.timeInMillis, ScreenOffDateFormatMode.WEEKDAY_DATE_NUMERIC, ruLocale),
        )
        assertEquals(
            "19.12.2026" to "Суббота",
            formatScreenOffClockDateLines(cal.timeInMillis, ScreenOffDateFormatMode.DATE_NUMERIC_WEEKDAY, ruLocale),
        )
    }

    @Test
    fun screenOffClockStyle_cyclesInExpectedOrderWithCyanRingLast() {
        assertEquals(ScreenOffClockStyle.DIGITAL_TALL_GLASS, ScreenOffClockStyle.DIGITAL_CLASSIC.next())
        assertEquals(ScreenOffClockStyle.ANALOG_CONCENTRIC_NEON, ScreenOffClockStyle.DIGITAL_TALL_GLASS.next())
        assertEquals(ScreenOffClockStyle.ANALOG_MINIMAL_WHITE, ScreenOffClockStyle.ANALOG_CONCENTRIC_NEON.next())
        assertEquals(ScreenOffClockStyle.ANALOG_STATION_WHITE, ScreenOffClockStyle.ANALOG_MINIMAL_WHITE.next())
        assertEquals(ScreenOffClockStyle.DIGITAL_RING_CYAN, ScreenOffClockStyle.ANALOG_STATION_WHITE.next())
        assertEquals(ScreenOffClockStyle.DIGITAL_CLASSIC, ScreenOffClockStyle.DIGITAL_RING_CYAN.next())
        assertEquals(ScreenOffClockStyle.DIGITAL_RING_CYAN, ScreenOffClockStyle.entries.last())
        assertTrue(ScreenOffClockStyle.ANALOG_CONCENTRIC_NEON.hasSeconds)
        assertEquals(ScreenOffClockStyle.DIGITAL_TALL_GLASS, ScreenOffClockStyle.fromCode(5))
        assertEquals(ScreenOffClockStyle.DIGITAL_CLASSIC, ScreenOffClockStyle.fromCode(999))
    }

    @Test
    fun calculateScreenOffClockAngles_computesExpectedHandsAndRings() {
        val tz = java.util.TimeZone.getTimeZone("UTC")
        val cal = Calendar.getInstance(tz).apply {
            set(Calendar.YEAR, 2026)
            set(Calendar.MONTH, Calendar.DECEMBER)
            set(Calendar.DAY_OF_MONTH, 22)
            set(Calendar.HOUR_OF_DAY, 2)
            set(Calendar.MINUTE, 54)
            set(Calendar.SECOND, 30)
        }

        val angles = calculateScreenOffClockAngles(cal.timeInMillis, tz)

        assertEquals(87.25f, angles.hourDegrees, 0.01f)
        assertEquals(327.0f, angles.minuteDegrees, 0.01f)
        assertEquals(180.0f, angles.secondDegrees, 0.01f)
        assertEquals(87.0f, angles.ringHourSweepDegrees, 0.01f)
        assertEquals(324.0f, angles.ringMinuteSweepDegrees, 0.01f)
    }

    @Test
    fun screenOffAction_isRegisteredAcrossAllCatalogsAndPickers() {
        assertTrue(QUICK_CONTROL_CATALOG.any { it.actionKey == "screen_off" })
        assertTrue(ALL_CLIMATE_DOCK_BUTTONS.any { it.id == "screen_off" })
        assertTrue(LauncherTopBarDescriptors.ALL_BUTTONS.any { it.id == "screen_off" })
        assertEquals("screen_off", EDGE_GESTURE_ACTION_SCREEN_OFF)
    }
}
