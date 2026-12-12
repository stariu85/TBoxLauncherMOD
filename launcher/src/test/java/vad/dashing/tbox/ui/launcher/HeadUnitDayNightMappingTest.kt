package vad.dashing.tbox.ui.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HeadUnitDayNightMappingTest {

    @Test
    fun adayoSkinsMapToLightAndDark() {
        assertFalse(HeadUnitDayNightMapping.adayoSkinToDark(0)!!)
        assertTrue(HeadUnitDayNightMapping.adayoSkinToDark(1)!!)
    }

    @Test
    fun unknownAdayoSkinHasNoThemeMapping() {
        assertNull(HeadUnitDayNightMapping.adayoSkinToDark(-1))
        assertNull(HeadUnitDayNightMapping.adayoSkinToDark(2))
    }

    @Test
    fun launcherThemesMapToAdayoSkins() {
        assertEquals(0, HeadUnitDayNightMapping.darkToAdayoSkin(false))
        assertEquals(1, HeadUnitDayNightMapping.darkToAdayoSkin(true))
    }

    @Test
    fun enabledAdayoAutoSkinSelectsAutoMode() {
        assertEquals(
            HeadUnitDayNightMapping.NIGHT_MODE_AUTO,
            HeadUnitDayNightMapping.adayoModeFromSettings(autoSkin = 1, skin = 0),
        )
        assertEquals(
            HeadUnitDayNightMapping.NIGHT_MODE_AUTO,
            HeadUnitDayNightMapping.adayoModeFromSettings(autoSkin = 1, skin = 1),
        )
    }

    @Test
    fun disabledAdayoAutoSkinSelectsManualModeFromSkin() {
        assertEquals(
            HeadUnitDayNightMapping.NIGHT_MODE_LIGHT_MANUAL,
            HeadUnitDayNightMapping.adayoModeFromSettings(autoSkin = 0, skin = 0),
        )
        assertEquals(
            HeadUnitDayNightMapping.NIGHT_MODE_DARK_MANUAL,
            HeadUnitDayNightMapping.adayoModeFromSettings(autoSkin = 0, skin = 1),
        )
    }

    @Test
    fun unknownManualAdayoSkinHasNoNightMode() {
        assertNull(HeadUnitDayNightMapping.adayoModeFromSettings(autoSkin = 0, skin = 2))
    }

    @Test
    fun headUnitContractUsesExpectedKeysActionsAndValues() {
        assertEquals(
            "com.mb.provider.night_mode_auto",
            HeadUnitDayNightMapping.MB_NIGHT_MODE_AUTO_KEY,
        )
        assertEquals("DAY_NIGHT_STATUS", HeadUnitDayNightMapping.DAY_NIGHT_STATUS_KEY)
        assertEquals("auto_skin", HeadUnitDayNightMapping.ADAYO_AUTO_SKIN_KEY)
        assertEquals("adayo_skin", HeadUnitDayNightMapping.ADAYO_SKIN_KEY)
        assertEquals(
            "com.adayo.launcher.SET_THEME",
            HeadUnitDayNightMapping.ADAYO_SET_THEME_ACTION,
        )
        assertEquals("com.adayo.auto.theme", HeadUnitDayNightMapping.ADAYO_AUTO_THEME_ACTION)
        assertEquals("skin", HeadUnitDayNightMapping.ADAYO_SKIN_EXTRA)
        assertEquals(1, HeadUnitDayNightMapping.THEME_LIGHT)
        assertEquals(2, HeadUnitDayNightMapping.THEME_DARK)
        assertEquals(0, HeadUnitDayNightMapping.ADAYO_AUTO_DISABLED)
        assertEquals(1, HeadUnitDayNightMapping.ADAYO_AUTO_ENABLED)
    }
}
