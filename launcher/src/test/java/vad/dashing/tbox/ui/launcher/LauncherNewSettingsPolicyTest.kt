package vad.dashing.tbox.ui.launcher

import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LauncherNewSettingsPolicyTest {

    @Test
    fun overlayUsedOnlyWhenNewSettingsEnabledAndVirtualDisplayActiveOrEffective() {
        assertFalse(
            shouldOpenNewSettingsInOverlay(
                useNewSettingsView = false,
                virtualDisplayModeEffective = true,
                hasVisibleVirtualDisplays = true,
            ),
        )
        assertFalse(
            shouldOpenNewSettingsInOverlay(
                useNewSettingsView = true,
                virtualDisplayModeEffective = false,
                hasVisibleVirtualDisplays = false,
            ),
        )
        assertTrue(
            shouldOpenNewSettingsInOverlay(
                useNewSettingsView = true,
                virtualDisplayModeEffective = true,
                hasVisibleVirtualDisplays = false,
            ),
        )
        assertTrue(
            shouldOpenNewSettingsInOverlay(
                useNewSettingsView = true,
                virtualDisplayModeEffective = false,
                hasVisibleVirtualDisplays = true,
            ),
        )
    }

    @Test
    fun designTokensReflectTenPercentScaleReduction() {
        assertEquals(252.dp, NewSettingsDesign.SidebarWidth)
        assertEquals(52.dp, NewSettingsDesign.SidebarItemMinHeight)
        assertEquals(54.dp, NewSettingsDesign.ControlRowMinHeight)
        assertEquals(50.dp, NewSettingsDesign.SwitchWidth)
        assertEquals(29.dp, NewSettingsDesign.SwitchHeight)
        assertEquals(28.sp, NewSettingsDesign.ScreenTitleSize)
        assertEquals(25.sp, NewSettingsDesign.SubcategoryTitleSize)
        assertEquals(20.sp, NewSettingsDesign.CategoryTitleSize)
        assertEquals(20.sp, NewSettingsDesign.ControlLabelSize)
        assertEquals(18.sp, NewSettingsDesign.TabTitleSize)
        assertEquals(15.sp, NewSettingsDesign.HelperTextSize)
    }

    @Test
    fun toggleNewSettingsFavoriteIdAppendsAndRemovesPreservingOrder() {
        val step1 = toggleNewSettingsFavoriteId(emptyList(), "launcher_new_settings_view")
        assertEquals(listOf("launcher_new_settings_view"), step1)

        val step2 = toggleNewSettingsFavoriteId(step1, "proto_launcher_home_toggle_1")
        assertEquals(listOf("launcher_new_settings_view", "proto_launcher_home_toggle_1"), step2)

        val step3 = toggleNewSettingsFavoriteId(step2, "proto_launcher_home_toggle_2")
        assertEquals(
            listOf("launcher_new_settings_view", "proto_launcher_home_toggle_1", "proto_launcher_home_toggle_2"),
            step3,
        )

        val removed = toggleNewSettingsFavoriteId(step3, "proto_launcher_home_toggle_1")
        assertEquals(listOf("launcher_new_settings_view", "proto_launcher_home_toggle_2"), removed)

        val blankIgnored = toggleNewSettingsFavoriteId(removed, "   ")
        assertEquals(removed, blankIgnored)
    }

    @Test
    fun moveNewSettingsFavoriteIdReordersWithinBounds() {
        val initial = listOf("a", "b", "c", "d")
        assertEquals(listOf("b", "c", "a", "d"), moveNewSettingsFavoriteId(initial, 0, 2))
        assertEquals(listOf("d", "a", "b", "c"), moveNewSettingsFavoriteId(initial, 3, 0))
        assertEquals(initial, moveNewSettingsFavoriteId(initial, 1, 1))
        assertEquals(initial, moveNewSettingsFavoriteId(initial, -1, 2))
        assertEquals(initial, moveNewSettingsFavoriteId(initial, 1, 99))
    }

    @Test
    fun backdropTokensFollowPanelTransparencyOnlyWhenFloatingUiEnabled() {
        val classic = resolveNewSettingsBackdropTokens(
            floatingUiEnabled = false,
            panelTransparencyPercent = 70,
        )
        assertFalse(classic.floatingUiEnabled)
        assertEquals(1f, classic.panelSurfaceAlpha, 0.001f)
        assertEquals(1f, classic.surfaceAlpha, 0.001f)
        assertEquals(1f, classic.cardAlpha, 0.001f)
        assertEquals(1f, classic.elevatedAlpha, 0.001f)

        val modernDefault = resolveNewSettingsBackdropTokens(
            floatingUiEnabled = true,
            panelTransparencyPercent = 20,
        )
        assertTrue(modernDefault.floatingUiEnabled)
        assertEquals(0.80f, modernDefault.panelSurfaceAlpha, 0.001f)
        assertTrue(modernDefault.surfaceAlpha in 0.34f..0.85f)
        assertTrue(modernDefault.cardAlpha in 0.46f..0.90f)

        val modernHighTransparency = resolveNewSettingsBackdropTokens(
            floatingUiEnabled = true,
            panelTransparencyPercent = 80,
        )
        assertEquals(0.20f, modernHighTransparency.panelSurfaceAlpha, 0.001f)
        assertTrue(modernHighTransparency.surfaceAlpha < modernDefault.surfaceAlpha)
        assertTrue(modernHighTransparency.cardAlpha < modernDefault.cardAlpha)
    }

    @Test
    fun resolveNewSettingsCategoryOrderPreservesSavedAndAppendsNewDefaults() {
        val defaults = listOf("favorites", "launcher", "vehicle", "media", "appearance", "system")
        assertEquals(defaults, resolveNewSettingsCategoryOrder(emptyList(), defaults))
        assertEquals(
            listOf("vehicle", "favorites", "system", "launcher", "media", "appearance"),
            resolveNewSettingsCategoryOrder(
                savedOrder = listOf("vehicle", "unknown", "favorites", "vehicle", "system"),
                defaultOrder = defaults,
            ),
        )
    }

    @Test
    fun systemSettingIdsAreRecognized() {
        assertTrue(isSystemNewSettingId(NEW_SETTING_SYSTEM_REBOOT_HU))
        assertTrue(isSystemNewSettingId(NEW_SETTING_SYSTEM_AUTO_BACKUP))
        assertTrue(isSystemNewSettingId(NEW_SETTING_SYSTEM_BOOT_LOG))
        assertTrue(isSystemNewSettingId(NEW_SETTING_SYSTEM_CREATE_BACKUP))
        assertTrue(isSystemNewSettingId(NEW_SETTING_SYSTEM_RESTORE_BACKUP))
        assertTrue(isSystemNewSettingId(NEW_SETTING_SYSTEM_USB_MOUNT))
        assertTrue(isSystemNewSettingId(NEW_SETTING_SYSTEM_USB_REMOUNT))
        assertTrue(isSystemNewSettingId(NEW_SETTING_SYSTEM_SET_BLACK_WALLPAPER))
        assertTrue(isSystemNewSettingId(NEW_SETTING_SYSTEM_OPEN_WALLPAPER_SETTINGS))
        assertTrue(isSystemNewSettingId(NEW_SETTING_SYSTEM_UPDATE_CHECK))
        assertTrue(isSystemNewSettingId(NEW_SETTING_SYSTEM_UPDATE_CHANNEL))
        assertTrue(isSystemNewSettingId(NEW_SETTING_SYSTEM_CHECK_UPDATES_NOW))
        assertFalse(isSystemNewSettingId("unknown_system_setting"))
    }

    @Test
    fun serviceCategoryUnlocksAfterFiveVersionTapsAndIsFilteredWhenLocked() {
        assertFalse(shouldUnlockNewSettingsService(0))
        assertFalse(shouldUnlockNewSettingsService(4))
        assertTrue(shouldUnlockNewSettingsService(5))
        assertTrue(shouldUnlockNewSettingsService(7))

        val order = listOf("favorites", "launcher", "vehicle", NEW_SETTINGS_CATEGORY_SERVICE_ID, "system")
        assertEquals(
            listOf("favorites", "launcher", "vehicle", "system"),
            filterVisibleNewSettingsCategoryIds(order, serviceUnlocked = false),
        )
        assertEquals(
            order,
            filterVisibleNewSettingsCategoryIds(order, serviceUnlocked = true),
        )
    }

    @Test
    fun serviceSettingIdsAreRecognized() {
        assertTrue(isServiceNewSettingId(NEW_SETTING_SERVICE_EXP_VD_MODE))
        assertTrue(isServiceNewSettingId(NEW_SETTING_SERVICE_EXP_PIN_3D_RENDER_CPU45))
        assertTrue(isServiceNewSettingId(NEW_SETTING_SERVICE_EXP_WIPER_MAINT))
        assertTrue(isServiceNewSettingId(NEW_SETTING_SERVICE_SIM_ALL_INDICATORS))
        assertTrue(isServiceNewSettingId(NEW_SETTING_SERVICE_SIM_PDC_FRONT))
        assertTrue(isServiceNewSettingId(NEW_SETTING_SERVICE_SIM_RESET))
        assertFalse(isServiceNewSettingId("unknown_service_setting"))
    }
}
