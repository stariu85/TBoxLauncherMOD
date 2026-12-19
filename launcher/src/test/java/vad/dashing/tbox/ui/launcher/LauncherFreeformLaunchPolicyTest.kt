package vad.dashing.tbox.ui.launcher

import android.content.Intent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import vad.dashing.dclwm.WindowTask

class LauncherFreeformLaunchPolicyTest {

    @Test
    fun deferReusedTaskStart_onlyWhenHomeWindowingModeNonFullscreenOnMainThread() {
        assertTrue(
            shouldDeferReusedTaskStartUntilRestore(
                isHomeWindowingMode = true,
                isFullscreenLaunch = false,
                isMainThread = true,
            ),
        )
        assertFalse(
            shouldDeferReusedTaskStartUntilRestore(
                isHomeWindowingMode = false,
                isFullscreenLaunch = false,
                isMainThread = true,
            ),
        )
        assertFalse(
            shouldDeferReusedTaskStartUntilRestore(
                isHomeWindowingMode = true,
                isFullscreenLaunch = true,
                isMainThread = true,
            ),
        )
        assertFalse(
            shouldDeferReusedTaskStartUntilRestore(
                isHomeWindowingMode = true,
                isFullscreenLaunch = false,
                isMainThread = false,
            ),
        )
    }

    @Test
    fun pinBoundsAfterReusedTask_skippedWhenDclwmRestoreSucceeded() {
        assertFalse(
            shouldPinBoundsAfterReusedTask(
                isHomeWindowingMode = true,
                restoreSucceeded = true,
            ),
        )
        assertTrue(
            shouldPinBoundsAfterReusedTask(
                isHomeWindowingMode = true,
                restoreSucceeded = false,
            ),
        )
        assertTrue(
            shouldPinBoundsAfterReusedTask(
                isHomeWindowingMode = false,
                restoreSucceeded = true,
            ),
        )
    }

    @Test
    fun selectTasksToSwitchToFullscreen_filtersLauncherProtectedLaunchingAndAlreadyFullscreen() {
        val launcherPkg = "ras.dashing.tbox.launcher"
        val protectedPkgs = setOf("com.android.systemui")
        val tasks = listOf(
            WindowTask(16858, 0, launcherPkg, "Home", "fullscreen", 0, 0, 1920, 1080, 0, 0, 1920, 1080, true),
            WindowTask(16885, 4, "ru.yandex.yandexnavi", "Nav", "freeform", 344, 57, 684, 1006, 0, 0, 1920, 1080, true),
            WindowTask(16887, 5, "com.vk.vkvideo", "Main", "freeform", 684, 57, 1920, 1006, 0, 0, 1920, 1080, true),
            WindowTask(16888, 6, "com.example.alreadyfs", "Main", "fullscreen", 0, 0, 1920, 1080, 0, 0, 1920, 1080, false),
            WindowTask(16889, 7, "com.android.systemui", "Sys", "freeform", 0, 0, 1920, 57, 0, 0, 1920, 57, true),
            WindowTask(16890, 8, "com.example.launching", "Main", "freeform", 344, 57, 1920, 1006, 0, 0, 1920, 1080, true),
            WindowTask(16891, 9, "com.example.extend", "Main", "extend", 344, 57, 1920, 1006, 0, 0, 1920, 1080, true),
        )

        val selected = selectTasksToSwitchToFullscreen(
            tasks = tasks,
            launcherPackage = launcherPkg,
            protectedPackages = protectedPkgs,
            isLaunching = { it == "com.example.launching" },
        )

        assertEquals(listOf(16885, 16887, 16891), selected.map { it.id })
    }

    @Test
    fun freeformIntentPolicy_doesNotAddLauncherCategoryOrResetFlagToActionView() {
        assertTrue(shouldAddLauncherCategoryForFreeformIntent(Intent.ACTION_MAIN, hasCategories = false))
        assertTrue(shouldAddLauncherCategoryForFreeformIntent(null, hasCategories = false))
        assertFalse(shouldAddLauncherCategoryForFreeformIntent(Intent.ACTION_MAIN, hasCategories = true))
        assertFalse(shouldAddLauncherCategoryForFreeformIntent(Intent.ACTION_VIEW, hasCategories = false))

        assertEquals(
            Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP,
            resolveFreeformLaunchFlags(Intent.ACTION_VIEW, launchAdjacent = false),
        )
        assertEquals(
            Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP or
                Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT,
            resolveFreeformLaunchFlags(Intent.ACTION_VIEW, launchAdjacent = true),
        )
        assertEquals(
            Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED,
            resolveFreeformLaunchFlags(Intent.ACTION_MAIN, launchAdjacent = false),
        )
        assertEquals(
            Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED or
                Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT,
            resolveFreeformLaunchFlags(Intent.ACTION_MAIN, launchAdjacent = true),
        )
    }
}
