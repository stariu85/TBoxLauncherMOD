package vad.dashing.tbox.ui.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LauncherNavTrafficLightTest {

    @Test
    fun timerFontSize_decreasesForThreeDigitValuesToFitInCircle() {
        // Standard scale (1.0f)
        assertEquals(7f, resolveTrafficLightTimerFontSizeSp("100", 1.0f), 0.001f)
        assertEquals(7f, resolveTrafficLightTimerFontSizeSp("120", 1.0f), 0.001f)
        assertEquals(7f, resolveTrafficLightTimerFontSizeSp("999", 1.0f), 0.001f)

        // 1 and 2 digits use 10f
        assertEquals(10f, resolveTrafficLightTimerFontSizeSp("99", 1.0f), 0.001f)
        assertEquals(10f, resolveTrafficLightTimerFontSizeSp("45", 1.0f), 0.001f)
        assertEquals(10f, resolveTrafficLightTimerFontSizeSp("5", 1.0f), 0.001f)
        assertEquals(10f, resolveTrafficLightTimerFontSizeSp("0", 1.0f), 0.001f)
    }

    @Test
    fun timerFontSize_scalesWithWidgetScale() {
        val scale = 1.5f
        assertEquals(10.5f, resolveTrafficLightTimerFontSizeSp("120", scale), 0.001f)
        assertEquals(15.0f, resolveTrafficLightTimerFontSizeSp("30", scale), 0.001f)
    }

    @Test
    fun trafficLightData_hidesAfter180SecondsWithoutUpdate() {
        val lastUpdate = 10_000L

        assertFalse(isTrafficLightDataStale(lastUpdate, currentTimeMs = 60_000L))
        assertFalse(isTrafficLightDataStale(lastUpdate, currentTimeMs = 190_000L))
        assertTrue(isTrafficLightDataStale(lastUpdate, currentTimeMs = 190_001L))
        assertTrue(isTrafficLightDataStale(0L, currentTimeMs = 10_000L))
    }

    @Test
    fun effectiveTimer_usesLatestValueWithoutSeparateTimeout() {
        assertEquals(120, resolveEffectiveTrafficLightTimer(120, lastUpdateMs = 10_000L))
        assertEquals(25, resolveEffectiveTrafficLightTimer(25, lastUpdateMs = 10_000L))
        assertEquals(0, resolveEffectiveTrafficLightTimer(0, lastUpdateMs = 10_000L))
    }

    @Test
    fun effectiveTimer_hidesWhenNullOrUninitializedOrNegative() {
        // null countdown
        assertNull(resolveEffectiveTrafficLightTimer(null, 10_000L))

        // lastUpdateMs <= 0
        assertNull(resolveEffectiveTrafficLightTimer(30, 0L))

        // negative countdown (e.g. -1 indicating no timer)
        assertNull(resolveEffectiveTrafficLightTimer(-1, 10_000L))
    }

    @Test
    fun yandexNavState_trafficLightCountdownDefaults() {
        val defaultState = YandexNavState()
        assertNull(defaultState.trafficLightCountdownSeconds)
        assertEquals(0L, defaultState.trafficLightCountdownLastUpdateMs)
        assertNull(defaultState.trafficLightColor)
    }

    @Test
    fun formatBroadcastDistance_roundsRawFloatsAndAppendsUnits() {
        assertEquals("250 м", YandexNavRepository.formatBroadcastDistance("249.84375"))
        assertEquals("250 м", YandexNavRepository.formatBroadcastDistance("249.84375", "м"))
        assertEquals("1.3 км", YandexNavRepository.formatBroadcastDistance("1260.48291"))
        assertEquals("8.4 км", YandexNavRepository.formatBroadcastDistance("8.412345", "км"))
        assertEquals("150 м", YandexNavRepository.formatBroadcastDistance("150 м"))
        assertNull(YandexNavRepository.formatBroadcastDistance(null))
        assertNull(YandexNavRepository.formatBroadcastDistance("-1"))
    }

    @Test
    fun parseDistanceToMeters_convertsMetersAndKilometers() {
        assertEquals(250f, YandexNavRepository.parseDistanceToMeters("250 м") ?: 0f, 0.1f)
        assertEquals(8400f, YandexNavRepository.parseDistanceToMeters("8,4 км") ?: 0f, 1f)
        assertEquals(1250.5f, YandexNavRepository.parseDistanceToMeters("1250.5", "м") ?: 0f, 0.1f)
        assertNull(YandexNavRepository.parseDistanceToMeters(null))
    }

    @Test
    fun splitDistanceNumberAndUnit_separatesNumberAndUnit() {
        assertEquals("200" to "м", splitDistanceNumberAndUnit("200 м"))
        assertEquals("1.3" to "км", splitDistanceNumberAndUnit("1.3 км"))
        assertEquals("450" to "", splitDistanceNumberAndUnit("450"))
    }
}
