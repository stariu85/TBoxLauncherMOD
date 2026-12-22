package vad.dashing.tbox.ui.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HeadUnitBrightnessRepositoryTest {

    @Test
    fun a9AutoBrightnessUsesSystemScreenBrightnessModeValues() {
        assertEquals(1, HeadUnitBrightnessDomain.encodeAutoBrightnessMode(enabled = true))
        assertEquals(0, HeadUnitBrightnessDomain.encodeAutoBrightnessMode(enabled = false))
        assertTrue(HeadUnitBrightnessDomain.decodeAutoBrightnessMode(1))
        assertFalse(HeadUnitBrightnessDomain.decodeAutoBrightnessMode(0))
        assertFalse(HeadUnitBrightnessDomain.decodeAutoBrightnessMode(2))
    }

    @Test
    fun a9AutoBrightnessObservesOnlyBrightnessAndSystemMode() {
        assertEquals(
            setOf("screen_brightness", "screen_brightness_mode"),
            HeadUnitBrightnessDomain.a9ObservedSettingKeys(),
        )
        assertFalse(
            HeadUnitBrightnessDomain.A9_LEGACY_AUTO_BRIGHTNESS_KEY in
                HeadUnitBrightnessDomain.a9ObservedSettingKeys(),
        )
        assertEquals(
            "screen_brightness_mode",
            HeadUnitBrightnessRepository.SCREEN_BRIGHTNESS_MODE_KEY,
        )
    }

    @Test
    fun legacyAutoBrightnessFlagIsMirroredWithVendorValues() {
        assertEquals(2, HeadUnitBrightnessDomain.legacyAutoBrightnessValue(enabled = true))
        assertEquals(1, HeadUnitBrightnessDomain.legacyAutoBrightnessValue(enabled = false))
    }

    @Test
    fun manualBrightnessRoundTripsForEveryUiLevel() {
        for (level in HeadUnitBrightnessDomain.UI_MIN..HeadUnitBrightnessDomain.UI_MAX) {
            val raw = HeadUnitBrightnessDomain.encodeRawLevel(level)
            assertEquals(level * 10, raw)
            assertEquals(level, HeadUnitBrightnessDomain.decodeUiLevel(raw))
        }
    }
}
