package vad.dashing.tbox.ui.launcher

import org.junit.Assert.assertEquals
import org.junit.Test
import vad.dashing.dclwm.WindowTask

class LauncherVirtualDisplayOrphanTaskPolicyTest {
    @Test
    fun selectsSafeUserTasksAndSkipsOwnAndSystemPackages() {
        val tasks = listOf(
            task(id = 101, packageName = "com.example.app", displayId = 22),
            task(id = 102, packageName = "com.example.app", displayId = 22),
            task(id = 103, packageName = "com.example.app", displayId = 0),
            task(id = 104, packageName = "ras.dashing.tbox.launcher", displayId = 22),
            task(id = 105, packageName = "com.android.systemui", displayId = 22),
            task(id = 106, packageName = "com.example.other", displayId = 22),
        )

        val selected = selectOrphanVdTasksByPackage(
            tasks = tasks,
            ownPackage = "ras.dashing.tbox.launcher",
            safeToForceStop = { pkg -> pkg == "com.example.app" || pkg == "com.example.other" },
        )

        assertEquals(
            mapOf(
                "com.example.app" to listOf(101, 102, 103),
                "com.example.other" to listOf(106),
            ),
            selected,
        )
    }

    private fun task(id: Int, packageName: String, displayId: Int): WindowTask =
        WindowTask(
            id,
            5,
            packageName,
            "MainActivity",
            "fullscreen",
            0,
            0,
            1521,
            932,
            0,
            0,
            1521,
            932,
            true,
            displayId,
        )
}
