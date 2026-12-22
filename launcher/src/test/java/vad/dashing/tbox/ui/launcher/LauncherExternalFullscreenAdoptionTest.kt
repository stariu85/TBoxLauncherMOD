package vad.dashing.tbox.ui.launcher

import android.content.pm.ApplicationInfo
import android.os.Process
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import vad.dashing.dclwm.WindowTask

class LauncherExternalFullscreenAdoptionTest {

    @Test
    fun onlyVisibleFullscreenTaskOfTheSamePackageOnDefaultDisplayMatches() {
        assertTrue(
            isExternalFullscreenTaskOnDefaultDisplay(
                task(packageName = "ru.yandex.music"),
                packageName = "ru.yandex.music",
            ),
        )
        assertFalse(
            isExternalFullscreenTaskOnDefaultDisplay(
                task(packageName = "ru.yandex.music", mode = "freeform"),
                packageName = "ru.yandex.music",
            ),
        )
        assertFalse(
            isExternalFullscreenTaskOnDefaultDisplay(
                task(packageName = "ru.yandex.music", displayId = 3),
                packageName = "ru.yandex.music",
            ),
        )
        assertFalse(
            isExternalFullscreenTaskOnDefaultDisplay(
                task(packageName = "ru.yandex.music", visible = false),
                packageName = "ru.yandex.music",
            ),
        )
        assertFalse(
            isExternalFullscreenTaskOnDefaultDisplay(
                task(packageName = "ru.yandex.music"),
                packageName = "ru.yandex.navi",
            ),
        )
    }

    @Test
    fun externalFullscreenAppAdoptsAccordingToItsConfiguredWorkAreaMode() {
        val mus = listOf(task("ru.yandex.music"))
        assertEquals(
            ExternalFullscreenAdoptionLayout(fullWidth = false, freeWindow = false),
            resolveExternalFullscreenAdoptionTarget(
                tasks = mus,
                packageName = "ru.yandex.music",
                launchMode = LauncherAppLaunchMode.EMBEDDED,
                isSystemApp = false,
                launcherFullscreenActive = false,
            ),
        )
        assertEquals(
            ExternalFullscreenAdoptionLayout(fullWidth = true, freeWindow = false),
            resolveExternalFullscreenAdoptionTarget(
                tasks = mus,
                packageName = "ru.yandex.music",
                launchMode = LauncherAppLaunchMode.FULL_WIDTH,
                isSystemApp = false,
                launcherFullscreenActive = false,
            ),
        )
        assertEquals(
            ExternalFullscreenAdoptionLayout(fullWidth = false, freeWindow = true),
            resolveExternalFullscreenAdoptionTarget(
                tasks = mus,
                packageName = "ru.yandex.music",
                launchMode = LauncherAppLaunchMode.FREE_WINDOW,
                isSystemApp = false,
                launcherFullscreenActive = false,
            ),
        )
        assertNull(resolveExternalFullscreenAdoptionLayout(LauncherAppLaunchMode.FULLSCREEN))
        assertNull(
            resolveExternalFullscreenAdoptionTarget(
                tasks = mus,
                packageName = "ru.yandex.music",
                launchMode = LauncherAppLaunchMode.FULLSCREEN,
                isSystemApp = false,
                launcherFullscreenActive = false,
            ),
        )
    }

    @Test
    fun systemAppsAndLauncherFullscreenLaunchesAreNeverAdopted() {
        val tasks = listOf(task("ru.yandex.music"))
        assertNull(
            resolveExternalFullscreenAdoptionTarget(
                tasks = tasks,
                packageName = "ru.yandex.music",
                launchMode = LauncherAppLaunchMode.EMBEDDED,
                isSystemApp = true,
                launcherFullscreenActive = false,
            ),
        )
        assertNull(
            resolveExternalFullscreenAdoptionTarget(
                tasks = tasks,
                packageName = "ru.yandex.music",
                launchMode = LauncherAppLaunchMode.EMBEDDED,
                isSystemApp = false,
                launcherFullscreenActive = true,
            ),
        )
        assertNull(
            resolveExternalFullscreenAdoptionTarget(
                tasks = listOf(task("ru.yandex.music", mode = "freeform")),
                packageName = "ru.yandex.music",
                launchMode = LauncherAppLaunchMode.EMBEDDED,
                isSystemApp = false,
                launcherFullscreenActive = false,
            ),
        )
    }

    @Test
    fun systemApplicationClassificationUsesFlagsUidAndOwnUid() {
        val ownUid = 10_123
        assertTrue(
            isSystemApplicationForFullscreenAdoption(
                flags = ApplicationInfo.FLAG_SYSTEM,
                uid = Process.FIRST_APPLICATION_UID + 1,
                ownUid = ownUid,
            ),
        )
        assertTrue(
            isSystemApplicationForFullscreenAdoption(
                flags = ApplicationInfo.FLAG_UPDATED_SYSTEM_APP,
                uid = Process.FIRST_APPLICATION_UID + 1,
                ownUid = ownUid,
            ),
        )
        assertTrue(
            isSystemApplicationForFullscreenAdoption(
                flags = 0,
                uid = Process.FIRST_APPLICATION_UID - 1,
                ownUid = ownUid,
            ),
        )
        assertTrue(
            isSystemApplicationForFullscreenAdoption(
                flags = 0,
                uid = ownUid,
                ownUid = ownUid,
            ),
        )
        assertFalse(
            isSystemApplicationForFullscreenAdoption(
                flags = 0,
                uid = Process.FIRST_APPLICATION_UID + 1,
                ownUid = ownUid,
            ),
        )
    }

    private fun task(
        packageName: String,
        mode: String = "fullscreen",
        displayId: Int = 0,
        visible: Boolean = true,
    ): WindowTask = WindowTask(
        1,
        10,
        packageName,
        "MainActivity",
        mode,
        0,
        0,
        1920,
        1080,
        0,
        0,
        1920,
        1080,
        visible,
        displayId,
    )
}
