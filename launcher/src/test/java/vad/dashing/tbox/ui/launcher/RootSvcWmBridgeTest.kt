package vad.dashing.tbox.ui.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import vad.dashing.dclwm.Protocol
import vad.dashing.dclwm.WindowTask
import vad.dashing.rootsvc.client.RootSvcProtocol

class RootSvcWmBridgeTest {

    @Test
    fun protectedPackagesAndLauncherStacksAreNeverDismissedOrHidden() {
        val ownPackages = setOf(Protocol.LAUNCHER_PACKAGE, RootSvcProtocol.PACKAGE)
        assertFalse(isSafeRootSvcPackageName("ras.dashing.tbox.launcher", "ras.dashing.tbox.launcher"))
        assertFalse(isSafeRootSvcPackageName(RootSvcProtocol.PACKAGE, "ras.dashing.tbox.launcher"))
        assertFalse(isSafeRootSvcPackageName("com.android.systemui", "ras.dashing.tbox.launcher"))
        assertTrue(isSafeRootSvcPackageName("com.mengbo.acsettings", "ras.dashing.tbox.launcher"))

        val tasks = listOf(
            WindowTask(100, 12, "ras.dashing.tbox.launcher", "Home", "fullscreen", 0, 0, 1920, 1080, 0, 0, 1920, 1080, true, 0),
            WindowTask(101, 12, "com.example.shared", "Shared", "freeform", 100, 100, 500, 500, 0, 0, 1920, 1080, true, 0),
            WindowTask(102, 13, "com.mengbo.acsettings", "Main", "fullscreen", 0, 0, 1520, 930, 0, 0, 1520, 930, true, 8),
            WindowTask(103, 14, "com.android.systemui", "SysUI", "fullscreen", 0, 0, 1920, 1080, 0, 0, 1920, 1080, true, 0),
            WindowTask(104, 15, "ru.yandex.yandexnavi", "Splash", "fullscreen", 0, 0, 1920, 1080, 0, 0, 1920, 1080, true, 0),
            WindowTask(105, 16, "com.vk.vkvideo", "Main", "freeform", Protocol.OFF_LEFT, Protocol.OFF_TOP, 2200, 2200, 0, 0, 2200, 2200, true, 0),
        )

        val launcherStacks = collectLauncherStackIds(tasks, ownPackages)
        assertEquals(setOf(12), launcherStacks)

        val toDismiss = selectForeignTasksToDismiss(tasks, ownPackages, launcherStacks)
        assertEquals(listOf(102, 104, 105), toDismiss.map { it.id })

        val toHideOnDefault = selectDefaultDisplayForeignTasksToHide(tasks, ownPackages, launcherStacks)
        assertEquals(listOf(104), toHideOnDefault.map { it.id })
    }
}
