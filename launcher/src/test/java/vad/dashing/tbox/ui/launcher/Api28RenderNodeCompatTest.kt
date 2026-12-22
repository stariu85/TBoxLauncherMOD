package vad.dashing.tbox.ui.launcher

import android.os.Build
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Api28RenderNodeCompatTest {

    @Test
    fun shouldApplyRenderNodeExemption_onlyMatchesApi28WhenEnabled() {
        assertFalse(
            Api28RenderNodeCompat.shouldApplyRenderNodeExemption(
                sdkInt = Build.VERSION_CODES.O_MR1,
                enabledByUser = true,
            ),
        )
        assertTrue(
            Api28RenderNodeCompat.shouldApplyRenderNodeExemption(
                sdkInt = Build.VERSION_CODES.P,
                enabledByUser = true,
            ),
        )
        assertFalse(
            Api28RenderNodeCompat.shouldApplyRenderNodeExemption(
                sdkInt = Build.VERSION_CODES.Q,
                enabledByUser = true,
            ),
        )
        assertFalse(
            Api28RenderNodeCompat.shouldApplyRenderNodeExemption(
                sdkInt = 34,
                enabledByUser = true,
            ),
        )
    }

    @Test
    fun shouldApplyRenderNodeExemption_enabledByDefault() {
        assertTrue(Api28RenderNodeCompat.shouldApplyRenderNodeExemption(Build.VERSION_CODES.P))
        assertFalse(
            Api28RenderNodeCompat.shouldApplyRenderNodeExemption(
                sdkInt = Build.VERSION_CODES.P,
                enabledByUser = false,
            ),
        )
    }

    @Test
    fun mergeExemptionPrefixes_preservesExistingAndDeduplicates() {
        assertArrayEquals(
            arrayOf(
                "Landroid/view/RenderNode;",
                "Landroid/view/DisplayListCanvas;",
                "Landroid/graphics/Canvas;",
            ),
            Api28RenderNodeCompat.mergeExemptionPrefixes(null),
        )

        assertArrayEquals(
            arrayOf(
                "Lcom/oem/Custom;",
                "Landroid/view/RenderNode;",
                "Landroid/view/DisplayListCanvas;",
                "Landroid/graphics/Canvas;",
            ),
            Api28RenderNodeCompat.mergeExemptionPrefixes(" Lcom/oem/Custom; , Landroid/view/RenderNode; "),
        )

        assertArrayEquals(
            arrayOf("L"),
            Api28RenderNodeCompat.mergeExemptionPrefixes("L"),
        )
    }

    @Test
    fun api28SafeLocationListener_declaresAllFourApi28MethodsDirectly() {
        val listener = createApi28SafeLocationListener { }
        val clazz = listener.javaClass

        val requiredMethods = listOf(
            clazz.getDeclaredMethod("onLocationChanged", android.location.Location::class.java),
            clazz.getDeclaredMethod(
                "onStatusChanged",
                String::class.java,
                Int::class.javaPrimitiveType,
                android.os.Bundle::class.java,
            ),
            clazz.getDeclaredMethod("onProviderEnabled", String::class.java),
            clazz.getDeclaredMethod("onProviderDisabled", String::class.java),
        )
        requiredMethods.forEach { method ->
            assertFalse(
                "Method ${method.name} must be concrete for Android 9 (API 28)",
                java.lang.reflect.Modifier.isAbstract(method.modifiers),
            )
        }

        // Calling provider lifecycle callbacks must not throw AbstractMethodError
        listener.onProviderEnabled("gps")
        listener.onProviderDisabled("gps")
        @Suppress("DEPRECATION")
        listener.onStatusChanged("gps", 0, null)
    }

    @Test
    fun api28RenderNodeCompatEnable0842Migration_enablesOnceAndPreservesLaterManualDisable() {
        val prefs = mutableMapOf(
            LauncherFirstInstallDefaults.KEY_EXP_ENABLE_API28_RENDER_NODE_COMPAT to false,
        )

        val firstRunChanged = LauncherFirstInstallDefaults.applyApi28RenderNodeCompatEnable0842Migration(
            getBoolean = { key, defaultValue -> prefs[key] ?: defaultValue },
            putBoolean = { key, value -> prefs[key] = value },
        )

        assertTrue(firstRunChanged)
        assertTrue(prefs[LauncherFirstInstallDefaults.KEY_EXP_ENABLE_API28_RENDER_NODE_COMPAT]!!)
        assertTrue(prefs[LauncherFirstInstallDefaults.KEY_MIGRATION_ENABLE_API28_RENDER_NODE_COMPAT_0842]!!)

        // User manually disables the toggle after the update
        prefs[LauncherFirstInstallDefaults.KEY_EXP_ENABLE_API28_RENDER_NODE_COMPAT] = false
        val secondRunChanged = LauncherFirstInstallDefaults.applyApi28RenderNodeCompatEnable0842Migration(
            getBoolean = { key, defaultValue -> prefs[key] ?: defaultValue },
            putBoolean = { key, value -> prefs[key] = value },
        )

        assertFalse(secondRunChanged)
        assertFalse(prefs[LauncherFirstInstallDefaults.KEY_EXP_ENABLE_API28_RENDER_NODE_COMPAT]!!)
    }

    @Test
    fun hideAppsOnHomeEnableMigration_enablesOnceClearsExperimentalModesAndPreservesManualChange() {
        val prefs = mutableMapOf(
            LauncherFirstInstallDefaults.KEY_EXP_HIDE_APPS_ON_HOME to false,
            LauncherFirstInstallDefaults.KEY_EXP_HOME_MOVE_TASK_TO_BACK to false,
            LauncherFirstInstallDefaults.KEY_EXP_HOME_WINDOWING_MODE to true,
        )

        val firstRunChanged = LauncherFirstInstallDefaults.applyHideAppsOnHomeEnableMigration(
            getBoolean = { key, defaultValue -> prefs[key] ?: defaultValue },
            putBoolean = { key, value -> prefs[key] = value },
        )

        assertTrue(firstRunChanged)
        assertTrue(prefs[LauncherFirstInstallDefaults.KEY_EXP_HIDE_APPS_ON_HOME]!!)
        assertFalse(prefs[LauncherFirstInstallDefaults.KEY_EXP_HOME_MOVE_TASK_TO_BACK]!!)
        assertFalse(prefs[LauncherFirstInstallDefaults.KEY_EXP_HOME_WINDOWING_MODE]!!)
        assertTrue(prefs[LauncherFirstInstallDefaults.KEY_MIGRATION_ENABLE_HIDE_APPS_ON_HOME]!!)

        // User manually disables "Hide apps on Home" and switches to moveTaskToBack after the update
        prefs[LauncherFirstInstallDefaults.KEY_EXP_HIDE_APPS_ON_HOME] = false
        prefs[LauncherFirstInstallDefaults.KEY_EXP_HOME_MOVE_TASK_TO_BACK] = true

        val secondRunChanged = LauncherFirstInstallDefaults.applyHideAppsOnHomeEnableMigration(
            getBoolean = { key, defaultValue -> prefs[key] ?: defaultValue },
            putBoolean = { key, value -> prefs[key] = value },
        )

        assertFalse(secondRunChanged)
        assertFalse(prefs[LauncherFirstInstallDefaults.KEY_EXP_HIDE_APPS_ON_HOME]!!)
        assertTrue(prefs[LauncherFirstInstallDefaults.KEY_EXP_HOME_MOVE_TASK_TO_BACK]!!)
    }

    @Test
    fun virtualDisplayDefaultEnableMigration_enablesOnceAndPreservesManualSwitchToOverlayLayers() {
        val prefs = mutableMapOf(
            LauncherFirstInstallDefaults.KEY_EXP_VIRTUAL_DISPLAY_MODE to false,
            LauncherFirstInstallDefaults.KEY_EXP_VIRTUAL_DISPLAY_SURFACE_VIEW to false,
            LauncherFirstInstallDefaults.KEY_EXP_VIRTUAL_DISPLAY_ONE_APP_PER_DISPLAY to false,
            LauncherFirstInstallDefaults.KEY_EXP_VIRTUAL_DISPLAY_UNFOCUS_IME to false,
        )

        val firstRunChanged = LauncherFirstInstallDefaults.applyVirtualDisplayDefaultEnableMigration(
            getBoolean = { key, defaultValue -> prefs[key] ?: defaultValue },
            putBoolean = { key, value -> prefs[key] = value },
        )

        assertTrue(firstRunChanged)
        assertTrue(prefs[LauncherFirstInstallDefaults.KEY_EXP_VIRTUAL_DISPLAY_MODE]!!)
        assertTrue(prefs[LauncherFirstInstallDefaults.KEY_EXP_VIRTUAL_DISPLAY_SURFACE_VIEW]!!)
        assertTrue(prefs[LauncherFirstInstallDefaults.KEY_EXP_VIRTUAL_DISPLAY_ONE_APP_PER_DISPLAY]!!)
        assertTrue(prefs[LauncherFirstInstallDefaults.KEY_EXP_VIRTUAL_DISPLAY_UNFOCUS_IME]!!)
        assertTrue(prefs[LauncherFirstInstallDefaults.KEY_MIGRATION_ENABLE_VIRTUAL_DISPLAY_DEFAULT]!!)

        // User manually switches Window Manager back to Overlay layers
        prefs[LauncherFirstInstallDefaults.KEY_EXP_VIRTUAL_DISPLAY_MODE] = false

        val secondRunChanged = LauncherFirstInstallDefaults.applyVirtualDisplayDefaultEnableMigration(
            getBoolean = { key, defaultValue -> prefs[key] ?: defaultValue },
            putBoolean = { key, value -> prefs[key] = value },
        )

        assertFalse(secondRunChanged)
        assertFalse(prefs[LauncherFirstInstallDefaults.KEY_EXP_VIRTUAL_DISPLAY_MODE]!!)
    }

    @Test
    fun modernInterfaceStyleDefaultMigration_enablesOnceAndPreservesManualClassicSwitch() {
        val prefs = mutableMapOf(
            LauncherFirstInstallDefaults.KEY_EXP_FLOATING_UI to false,
            LauncherFirstInstallDefaults.KEY_EXP_FLOATING_CORNERS_GLES to true,
            LauncherFirstInstallDefaults.KEY_EXP_FLOATING_CORNERS_OVERLAY to false,
            LauncherFirstInstallDefaults.KEY_FLOATING_UI_CARD_BORDER to true,
        )

        val firstRunChanged = LauncherFirstInstallDefaults.applyModernInterfaceStyleDefaultMigration(
            getBoolean = { key, defaultValue -> prefs[key] ?: defaultValue },
            putBoolean = { key, value -> prefs[key] = value },
        )

        assertTrue(firstRunChanged)
        assertTrue(prefs[LauncherFirstInstallDefaults.KEY_EXP_FLOATING_UI]!!)
        assertFalse(prefs[LauncherFirstInstallDefaults.KEY_EXP_FLOATING_CORNERS_GLES]!!)
        assertTrue(prefs[LauncherFirstInstallDefaults.KEY_EXP_FLOATING_CORNERS_OVERLAY]!!)
        assertFalse(prefs[LauncherFirstInstallDefaults.KEY_FLOATING_UI_CARD_BORDER]!!)
        assertTrue(prefs[LauncherFirstInstallDefaults.KEY_MIGRATION_ENABLE_MODERN_INTERFACE_STYLE_DEFAULT]!!)

        // User manually switches Interface Style back to Classic
        prefs[LauncherFirstInstallDefaults.KEY_EXP_FLOATING_UI] = false

        val secondRunChanged = LauncherFirstInstallDefaults.applyModernInterfaceStyleDefaultMigration(
            getBoolean = { key, defaultValue -> prefs[key] ?: defaultValue },
            putBoolean = { key, value -> prefs[key] = value },
        )

        assertFalse(secondRunChanged)
        assertFalse(prefs[LauncherFirstInstallDefaults.KEY_EXP_FLOATING_UI]!!)
    }

    @Test
    fun disableLegacyYandexNavWidgetsMigration_disablesAllFourOnceAndPreservesManualEnable() {
        val prefs = LauncherFirstInstallDefaults.LEGACY_YANDEX_NAV_WIDGET_VISIBLE_KEYS
            .associateWith { true }
            .toMutableMap()

        val firstRunChanged = LauncherFirstInstallDefaults.applyDisableLegacyYandexNavWidgetsMigration(
            getBoolean = { key, defaultValue -> prefs[key] ?: defaultValue },
            putBoolean = { key, value -> prefs[key] = value },
        )

        assertTrue(firstRunChanged)
        assertTrue(prefs[LauncherFirstInstallDefaults.KEY_MIGRATION_DISABLE_LEGACY_YANDEX_NAV_WIDGETS]!!)
        for (key in LauncherFirstInstallDefaults.LEGACY_YANDEX_NAV_WIDGET_VISIBLE_KEYS) {
            assertFalse("Expected $key to be disabled", prefs[key]!!)
        }

        // User manually re-enables one widget after update
        prefs["nav_bg_maneuver_visible"] = true

        val secondRunChanged = LauncherFirstInstallDefaults.applyDisableLegacyYandexNavWidgetsMigration(
            getBoolean = { key, defaultValue -> prefs[key] ?: defaultValue },
            putBoolean = { key, value -> prefs[key] = value },
        )

        assertFalse(secondRunChanged)
        assertTrue(prefs["nav_bg_maneuver_visible"]!!)
    }
}
