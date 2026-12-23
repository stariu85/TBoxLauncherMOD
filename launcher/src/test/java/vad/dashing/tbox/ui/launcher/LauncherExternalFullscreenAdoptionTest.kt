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

    @Test
    fun vdPauseActivityTaskMatchesOnlyOwnPauseActivity() {
        val ownPkg = "ras.dashing.tbox.launcher"
        assertTrue(
            isVdPauseActivityTask(
                task(
                    packageName = ownPkg,
                    activity = "vad.dashing.tbox.ui.launcher.LauncherVdPauseActivity",
                    displayId = 43,
                ),
                ownPackage = ownPkg,
            ),
        )
        assertFalse(
            isVdPauseActivityTask(
                task(
                    packageName = ownPkg,
                    activity = "vad.dashing.tbox.LauncherHomeActivity",
                    displayId = 0,
                ),
                ownPackage = ownPkg,
            ),
        )
        assertFalse(
            isVdPauseActivityTask(
                task(
                    packageName = "ru.yandex.music",
                    activity = "LauncherVdPauseActivity",
                    displayId = 43,
                ),
                ownPackage = ownPkg,
            ),
        )
    }

    @Test
    fun hiddenVirtualDisplayTaskAwakeRequiresVisibleAppAbovePauseActivity() {
        val ownPkg = "ras.dashing.tbox.launcher"
        val pauseActivity = "vad.dashing.tbox.ui.launcher.LauncherVdPauseActivity"

        // Widget click resumed Yandex Music above LauncherVdPauseActivity on hidden Display #43.
        val awakeAboveStoppedPause = listOf(
            task("ru.yandex.music", displayId = 43, visible = true),
            task(ownPkg, activity = pauseActivity, displayId = 43, visible = false),
        )
        assertTrue(
            isHiddenVirtualDisplayTaskAwake(
                tasks = awakeAboveStoppedPause,
                packageName = "ru.yandex.music",
                hiddenDisplayId = 43,
                ownPackage = ownPkg,
                nowMs = 1_100L,
                hiddenAtMs = 1_000L,
            ),
        )

        // Even if stack ordering differed, stopped pause + visible app confirms app is on top.
        val reversedStoppedPause = listOf(
            task(ownPkg, activity = pauseActivity, displayId = 43, visible = false),
            task("ru.yandex.music", displayId = 43, visible = true),
        )
        assertTrue(
            isHiddenVirtualDisplayTaskAwake(
                tasks = reversedStoppedPause,
                packageName = "ru.yandex.music",
                hiddenDisplayId = 43,
                ownPackage = ownPkg,
                nowMs = 1_100L,
                hiddenAtMs = 1_000L,
            ),
        )

        // Normal paused state (e.g., Play/Pause/Next widget click): app stays visible=false under pause.
        val normalPaused = listOf(
            task(ownPkg, activity = pauseActivity, displayId = 43, visible = true),
            task("ru.yandex.music", displayId = 43, visible = false),
        )
        assertFalse(
            isHiddenVirtualDisplayTaskAwake(
                tasks = normalPaused,
                packageName = "ru.yandex.music",
                hiddenDisplayId = 43,
                ownPackage = ownPkg,
                nowMs = 10_000L,
                hiddenAtMs = 1_000L,
            ),
        )

        // Mid-hide transition: pause activity is already on top and visible while app is stopping.
        val midHideTransition = listOf(
            task(ownPkg, activity = pauseActivity, displayId = 43, visible = true),
            task("ru.yandex.music", displayId = 43, visible = true),
        )
        assertFalse(
            isHiddenVirtualDisplayTaskAwake(
                tasks = midHideTransition,
                packageName = "ru.yandex.music",
                hiddenDisplayId = 43,
                ownPackage = ownPkg,
                nowMs = 10_000L,
                hiddenAtMs = 1_000L,
            ),
        )

        // No pause task yet right after hideAll(deferPauseMs): must respect settle grace window.
        val noPauseTaskYet = listOf(
            task("ru.yandex.music", displayId = 43, visible = true),
        )
        assertFalse(
            isHiddenVirtualDisplayTaskAwake(
                tasks = noPauseTaskYet,
                packageName = "ru.yandex.music",
                hiddenDisplayId = 43,
                ownPackage = ownPkg,
                nowMs = 1_400L,
                hiddenAtMs = 1_000L,
            ),
        )
        assertTrue(
            isHiddenVirtualDisplayTaskAwake(
                tasks = noPauseTaskYet,
                packageName = "ru.yandex.music",
                hiddenDisplayId = 43,
                ownPackage = ownPkg,
                nowMs = 1_000L + HIDDEN_VD_PAUSE_ABSENT_GRACE_MS,
                hiddenAtMs = 1_000L,
            ),
        )

        // Invalid default display id is never treated as a hidden VD.
        assertFalse(
            isHiddenVirtualDisplayTaskAwake(
                tasks = listOf(task("ru.yandex.music", displayId = 0, visible = true)),
                packageName = "ru.yandex.music",
                hiddenDisplayId = 0,
                ownPackage = ownPkg,
                nowMs = 10_000L,
                hiddenAtMs = 1_000L,
            ),
        )
    }

    @Test
    fun recoveryActionResolvesDefaultDisplayAdoptionAndHiddenVdReveal() {
        val ownPkg = "ras.dashing.tbox.launcher"
        val pauseActivity = "vad.dashing.tbox.ui.launcher.LauncherVdPauseActivity"

        val hiddenAwakeTasks = listOf(
            task("ru.yandex.music", displayId = 43, visible = true),
            task(ownPkg, activity = pauseActivity, displayId = 43, visible = false),
        )
        assertEquals(
            ExternalAppRecoveryAction.RevealHiddenVirtualDisplay(43),
            resolveExternalAppRecoveryAction(
                tasks = hiddenAwakeTasks,
                packageName = "ru.yandex.music",
                launchMode = LauncherAppLaunchMode.EMBEDDED,
                isSystemApp = false,
                launcherFullscreenActive = false,
                hiddenDisplayId = 43,
                hiddenAtMs = 1_000L,
                ownPackage = ownPkg,
                nowMs = 2_000L,
            ),
        )

        // Display 0 fullscreen adoption takes priority if task actually landed on default display.
        val bothTasks = listOf(
            task("ru.yandex.music", displayId = 0, visible = true, mode = "fullscreen"),
            task("ru.yandex.music", displayId = 43, visible = true),
        )
        assertEquals(
            ExternalAppRecoveryAction.AdoptFromDefaultDisplay(
                ExternalFullscreenAdoptionLayout(fullWidth = true, freeWindow = false),
            ),
            resolveExternalAppRecoveryAction(
                tasks = bothTasks,
                packageName = "ru.yandex.music",
                launchMode = LauncherAppLaunchMode.FULL_WIDTH,
                isSystemApp = false,
                launcherFullscreenActive = false,
                hiddenDisplayId = 43,
                hiddenAtMs = 1_000L,
                ownPackage = ownPkg,
                nowMs = 2_000L,
            ),
        )

        // FULLSCREEN mode, system apps, and active launcher fullscreen are never revealed.
        assertNull(
            resolveExternalAppRecoveryAction(
                tasks = hiddenAwakeTasks,
                packageName = "ru.yandex.music",
                launchMode = LauncherAppLaunchMode.FULLSCREEN,
                isSystemApp = false,
                launcherFullscreenActive = false,
                hiddenDisplayId = 43,
                hiddenAtMs = 1_000L,
                ownPackage = ownPkg,
                nowMs = 2_000L,
            ),
        )
        assertNull(
            resolveExternalAppRecoveryAction(
                tasks = hiddenAwakeTasks,
                packageName = "ru.yandex.music",
                launchMode = LauncherAppLaunchMode.EMBEDDED,
                isSystemApp = true,
                launcherFullscreenActive = false,
                hiddenDisplayId = 43,
                hiddenAtMs = 1_000L,
                ownPackage = ownPkg,
                nowMs = 2_000L,
            ),
        )
        assertNull(
            resolveExternalAppRecoveryAction(
                tasks = hiddenAwakeTasks,
                packageName = "ru.yandex.music",
                launchMode = LauncherAppLaunchMode.EMBEDDED,
                isSystemApp = false,
                launcherFullscreenActive = true,
                hiddenDisplayId = 43,
                hiddenAtMs = 1_000L,
                ownPackage = ownPkg,
                nowMs = 2_000L,
            ),
        )
    }

    @Test
    fun packageAdoptionSuppressionChecksDeadlineWindow() {
        assertFalse(isPackageAdoptionSuppressed(suppressedUntilMs = null, nowMs = 1_000L))
        assertTrue(isPackageAdoptionSuppressed(suppressedUntilMs = 6_000L, nowMs = 1_000L))
        assertTrue(isPackageAdoptionSuppressed(suppressedUntilMs = 6_000L, nowMs = 5_999L))
        assertFalse(isPackageAdoptionSuppressed(suppressedUntilMs = 6_000L, nowMs = 6_000L))
        assertFalse(isPackageAdoptionSuppressed(suppressedUntilMs = 6_000L, nowMs = 7_000L))
    }

    @Test
    fun suppressedPackageIsNeitherAdoptedNorRevealed() {
        val ownPkg = "ras.dashing.tbox.launcher"
        val display0Tasks = listOf(task("ru.yandex.yandexnavi", displayId = 0, visible = true))
        val hiddenAwakeTasks = listOf(task("ru.yandex.yandexnavi", displayId = 40, visible = true))

        assertNull(
            resolveExternalAppRecoveryAction(
                tasks = display0Tasks,
                packageName = "ru.yandex.yandexnavi",
                launchMode = LauncherAppLaunchMode.EMBEDDED,
                isSystemApp = false,
                launcherFullscreenActive = false,
                hiddenDisplayId = null,
                hiddenAtMs = 0L,
                ownPackage = ownPkg,
                nowMs = 2_000L,
                suppressed = true,
            ),
        )
        assertNull(
            resolveExternalAppRecoveryAction(
                tasks = hiddenAwakeTasks,
                packageName = "ru.yandex.yandexnavi",
                launchMode = LauncherAppLaunchMode.EMBEDDED,
                isSystemApp = false,
                launcherFullscreenActive = false,
                hiddenDisplayId = 40,
                hiddenAtMs = 1_000L,
                ownPackage = ownPkg,
                nowMs = 2_000L,
                suppressed = true,
            ),
        )
        assertEquals(
            ExternalAppRecoveryAction.AdoptFromDefaultDisplay(
                ExternalFullscreenAdoptionLayout(fullWidth = false, freeWindow = false),
            ),
            resolveExternalAppRecoveryAction(
                tasks = display0Tasks,
                packageName = "ru.yandex.yandexnavi",
                launchMode = LauncherAppLaunchMode.EMBEDDED,
                isSystemApp = false,
                launcherFullscreenActive = false,
                hiddenDisplayId = null,
                hiddenAtMs = 0L,
                ownPackage = ownPkg,
                nowMs = 2_000L,
                suppressed = false,
            ),
        )
    }

    private fun task(
        packageName: String,
        mode: String = "fullscreen",
        displayId: Int = 0,
        visible: Boolean = true,
        activity: String = "MainActivity",
    ): WindowTask = WindowTask(
        1,
        10,
        packageName,
        activity,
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
