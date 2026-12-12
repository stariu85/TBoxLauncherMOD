package vad.dashing.tbox.ui.launcher

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Test

class LauncherContentSaturationTest {

    @Test
    fun normalizeContentSaturation_clampsToSupportedRange() {
        assertEquals(-50, normalizeContentSaturation(-100))
        assertEquals(-50, normalizeContentSaturation(-50))
        assertEquals(0, normalizeContentSaturation(0))
        assertEquals(50, normalizeContentSaturation(50))
        assertEquals(50, normalizeContentSaturation(100))
    }

    @Test
    fun adjustLauncherContentColor_zeroPreservesColorAndAlpha() {
        val color = Color(0x805C6675)
        assertEquals(color, adjustLauncherContentColor(color, 0))
    }

    @Test
    fun adjustLauncherContentColor_lightensAndDarkensWithoutChangingAlpha() {
        val color = Color(0x805C6675)
        val lighter = adjustLauncherContentColor(color, 50)
        val darker = adjustLauncherContentColor(color, -50)

        assertEquals(0.68235296f, lighter.red, 0.0001f)
        assertEquals(0.7019608f, lighter.green, 0.0001f)
        assertEquals(0.7294118f, lighter.blue, 0.0001f)
        assertEquals(color.alpha, lighter.alpha, 0f)

        assertEquals(0.18039216f, darker.red, 0.0001f)
        assertEquals(0.2f, darker.green, 0.0001f)
        assertEquals(0.23137255f, darker.blue, 0.0001f)
        assertEquals(color.alpha, darker.alpha, 0f)
    }

    @Test
    fun dockActiveClimateColors_ignoreContentSaturation() {
        LauncherThemeState.setContentSaturationDark(50)
        try {
            assertEquals(Color(0xFF4FC3F7), HvacOnColor)
            assertEquals(Color(0xFFF97316), SeatHeatOnColor)
            assertEquals(Color(0xFF3B82F6), HvacTempColdColor)
            assertEquals(Color(0xFFEF4444), HvacTempHotColor)
        } finally {
            LauncherThemeState.setContentSaturationDark(0)
        }
    }

    @Test
    fun dockInactiveClimateColor_followsContentSaturation() {
        LauncherThemeState.setContentSaturationDark(-50)
        try {
            assertEquals(
                adjustLauncherContentColor(LauncherColors.BaseTextSecondary, -50),
                HvacOffColor,
            )
        } finally {
            LauncherThemeState.setContentSaturationDark(0)
        }
    }

    @Test
    fun newSettingsPaletteUsesUnadjustedBaseColors() {
        assertEquals(LauncherColors.BaseAccentCyan, NewSettingsDesign.AccentColor)
        assertEquals(LauncherColors.BaseTextPrimary, NewSettingsDesign.TextPrimaryColor)
        assertEquals(LauncherColors.BaseTextSecondary, NewSettingsDesign.TextSecondaryColor)
        assertEquals(LauncherColors.BaseTextMuted, NewSettingsDesign.TextMutedColor)
        assertEquals(LauncherColors.BaseWarningRed, NewSettingsDesign.DangerColor)
        assertEquals(LauncherColors.BaseWarningAmber, NewSettingsDesign.WarningColor)
    }

    @Test
    fun adjustLauncherContentColor_adjustsColoredElements() {
        val lighterRed = adjustLauncherContentColor(Color.Red, 50)
        assertEquals(1f, lighterRed.red, 0f)
        assertEquals(0.5019608f, lighterRed.green, 0.0001f)
        assertEquals(0.5019608f, lighterRed.blue, 0.0001f)

        val darkerRed = adjustLauncherContentColor(Color.Red, -50)
        assertEquals(0.5019608f, darkerRed.red, 0.0001f)
        assertEquals(0f, darkerRed.green, 0f)
        assertEquals(0f, darkerRed.blue, 0f)
    }
}
