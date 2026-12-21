package vad.dashing.tbox.ui.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import vad.dashing.dclwm.Protocol
import vad.dashing.dclwm.WindowTask
import vad.dashing.rootsvc.client.RootSvcProtocol

class LauncherAppWidgetClickInterceptorTest {

    @Test
    fun resolveTargetPackagePrefersFillInThenCreatorThenProvider() {
        assertEquals(
            "ru.yandex.yandexmaps",
            resolveAppWidgetTargetPackage(
                fillInComponentPackage = "ru.yandex.yandexmaps",
                fillInPackage = "ru.yandex.yandexnavi",
                creatorPackage = "ru.yandex.music",
                providerPackage = "com.example.widget",
            ),
        )
        assertEquals(
            "ru.yandex.yandexnavi",
            resolveAppWidgetTargetPackage(
                fillInComponentPackage = null,
                fillInPackage = "ru.yandex.yandexnavi",
                creatorPackage = "ru.yandex.music",
                providerPackage = "com.example.widget",
            ),
        )
        assertEquals(
            "ru.yandex.music",
            resolveAppWidgetTargetPackage(
                fillInComponentPackage = "",
                fillInPackage = "   ",
                creatorPackage = "ru.yandex.music",
                providerPackage = "com.example.widget",
            ),
        )
        assertEquals(
            "com.example.widget",
            resolveAppWidgetTargetPackage(
                fillInComponentPackage = null,
                fillInPackage = null,
                creatorPackage = null,
                providerPackage = "com.example.widget",
            ),
        )
        assertNull(
            resolveAppWidgetTargetPackage(
                fillInComponentPackage = null,
                fillInPackage = "",
                creatorPackage = null,
                providerPackage = "",
            ),
        )
    }

    @Test
    fun isInterceptableWidgetTargetPackageProtectsOwnAndSystemPackages() {
        val ownPkg = "ras.dashing.tbox.launcher"
        assertFalse(isInterceptableWidgetTargetPackage(null, ownPkg))
        assertFalse(isInterceptableWidgetTargetPackage("", ownPkg))
        assertFalse(isInterceptableWidgetTargetPackage(ownPkg, ownPkg))
        assertFalse(isInterceptableWidgetTargetPackage(Protocol.LAUNCHER_PACKAGE, ownPkg))
        assertFalse(isInterceptableWidgetTargetPackage(RootSvcProtocol.PACKAGE, ownPkg))
        assertFalse(isInterceptableWidgetTargetPackage("android", ownPkg))
        assertFalse(isInterceptableWidgetTargetPackage("com.android.systemui", ownPkg))
        assertFalse(isInterceptableWidgetTargetPackage("com.android.system.foo", ownPkg))

        assertTrue(isInterceptableWidgetTargetPackage("ru.yandex.yandexnavi", ownPkg))
        assertTrue(isInterceptableWidgetTargetPackage("ru.yandex.music", ownPkg))
    }

    @Test
    fun broadcastOrServiceIntentSenderAlwaysPassesThroughUntouched() {
        for (mode in LauncherAppLaunchMode.entries) {
            for (vd in listOf(true, false)) {
                for (ff in listOf(true, false)) {
                    val plan = resolveWidgetInterceptPlan(
                        isActivity = false,
                        launchMode = mode,
                        virtualDisplayEffective = vd,
                        freeformEnabled = ff,
                    )
                    assertEquals(WidgetInterceptStrategy.PASS_THROUGH, plan.strategy)
                    assertFalse(plan.proactiveUi)
                }
            }
        }
    }

    @Test
    fun passThroughWatcherAdoptsNonActivityLaunchesOnlyWhenAppTargetsWindowMode() {
        assertEquals(
            WidgetPassThroughWatch.ADOPT_VD,
            resolveWidgetPassThroughWatch(
                launchMode = LauncherAppLaunchMode.EMBEDDED,
                virtualDisplayEffective = true,
                freeformEnabled = true,
            ),
        )
        assertEquals(
            WidgetPassThroughWatch.ADOPT_VD,
            resolveWidgetPassThroughWatch(
                launchMode = LauncherAppLaunchMode.FULL_WIDTH,
                virtualDisplayEffective = true,
                freeformEnabled = false,
            ),
        )
        assertEquals(
            WidgetPassThroughWatch.NONE,
            resolveWidgetPassThroughWatch(
                launchMode = LauncherAppLaunchMode.FULLSCREEN,
                virtualDisplayEffective = true,
                freeformEnabled = true,
            ),
        )
        assertEquals(
            WidgetPassThroughWatch.ADOPT_FREEFORM,
            resolveWidgetPassThroughWatch(
                launchMode = LauncherAppLaunchMode.EMBEDDED,
                virtualDisplayEffective = false,
                freeformEnabled = true,
            ),
        )
        assertEquals(
            WidgetPassThroughWatch.NONE,
            resolveWidgetPassThroughWatch(
                launchMode = LauncherAppLaunchMode.EMBEDDED,
                virtualDisplayEffective = false,
                freeformEnabled = false,
            ),
        )
    }

    @Test
    fun activityIntentSenderHonorsAppLaunchModeInVirtualDisplayAndFreeform() {
        val vdEmbedded = resolveWidgetInterceptPlan(
            isActivity = true,
            launchMode = LauncherAppLaunchMode.EMBEDDED,
            virtualDisplayEffective = true,
            freeformEnabled = true,
        )
        assertEquals(WidgetInterceptStrategy.VIRTUAL_DISPLAY, vdEmbedded.strategy)
        assertFalse(vdEmbedded.fullWidth)
        assertTrue(vdEmbedded.proactiveUi)

        val vdFullWidth = resolveWidgetInterceptPlan(
            isActivity = true,
            launchMode = LauncherAppLaunchMode.FULL_WIDTH,
            virtualDisplayEffective = true,
            freeformEnabled = true,
        )
        assertEquals(WidgetInterceptStrategy.VIRTUAL_DISPLAY, vdFullWidth.strategy)
        assertTrue(vdFullWidth.fullWidth)
        assertTrue(vdFullWidth.proactiveUi)

        val vdFullscreen = resolveWidgetInterceptPlan(
            isActivity = true,
            launchMode = LauncherAppLaunchMode.FULLSCREEN,
            virtualDisplayEffective = true,
            freeformEnabled = true,
        )
        assertEquals(WidgetInterceptStrategy.FULLSCREEN_PREPARE, vdFullscreen.strategy)
        assertTrue(vdFullscreen.proactiveUi)

        val ffEmbedded = resolveWidgetInterceptPlan(
            isActivity = true,
            launchMode = LauncherAppLaunchMode.EMBEDDED,
            virtualDisplayEffective = false,
            freeformEnabled = true,
        )
        assertEquals(WidgetInterceptStrategy.FREEFORM, ffEmbedded.strategy)
        assertFalse(ffEmbedded.fullWidth)
        assertTrue(ffEmbedded.proactiveUi)

        val ffFullWidth = resolveWidgetInterceptPlan(
            isActivity = true,
            launchMode = LauncherAppLaunchMode.FULL_WIDTH,
            virtualDisplayEffective = false,
            freeformEnabled = true,
        )
        assertEquals(WidgetInterceptStrategy.FREEFORM, ffFullWidth.strategy)
        assertTrue(ffFullWidth.fullWidth)
        assertTrue(ffFullWidth.proactiveUi)

        val ffFullscreen = resolveWidgetInterceptPlan(
            isActivity = true,
            launchMode = LauncherAppLaunchMode.FULLSCREEN,
            virtualDisplayEffective = false,
            freeformEnabled = true,
        )
        assertEquals(WidgetInterceptStrategy.PASS_THROUGH, ffFullscreen.strategy)
        assertFalse(ffFullscreen.proactiveUi)

        val ffDisabled = resolveWidgetInterceptPlan(
            isActivity = true,
            launchMode = LauncherAppLaunchMode.EMBEDDED,
            virtualDisplayEffective = false,
            freeformEnabled = false,
        )
        assertEquals(WidgetInterceptStrategy.PASS_THROUGH, ffDisabled.strategy)
        assertFalse(ffDisabled.proactiveUi)
    }

    @Test
    fun unknownIntentSenderTypeUsesWatcherWithoutProactiveUiDismissal() {
        val vdUnknown = resolveWidgetInterceptPlan(
            isActivity = null,
            launchMode = LauncherAppLaunchMode.EMBEDDED,
            virtualDisplayEffective = true,
            freeformEnabled = true,
        )
        assertEquals(WidgetInterceptStrategy.VIRTUAL_DISPLAY, vdUnknown.strategy)
        assertFalse(vdUnknown.proactiveUi)

        val ffUnknown = resolveWidgetInterceptPlan(
            isActivity = null,
            launchMode = LauncherAppLaunchMode.EMBEDDED,
            virtualDisplayEffective = false,
            freeformEnabled = true,
        )
        assertEquals(WidgetInterceptStrategy.FREEFORM, ffUnknown.strategy)
        assertFalse(ffUnknown.proactiveUi)
    }

    @Test
    fun freeWindowModeUsesVdOrEmbeddedFallbackInsteadOfFullWidth() {
        val vdFreeWindow = resolveWidgetInterceptPlan(
            isActivity = true,
            launchMode = LauncherAppLaunchMode.FREE_WINDOW,
            virtualDisplayEffective = true,
            freeformEnabled = true,
        )
        assertEquals(WidgetInterceptStrategy.VIRTUAL_DISPLAY, vdFreeWindow.strategy)
        assertFalse(vdFreeWindow.fullWidth)
        assertTrue(vdFreeWindow.proactiveUi)

        val freeformFreeWindow = resolveWidgetInterceptPlan(
            isActivity = true,
            launchMode = LauncherAppLaunchMode.FREE_WINDOW,
            virtualDisplayEffective = false,
            freeformEnabled = true,
        )
        assertEquals(WidgetInterceptStrategy.FREEFORM, freeformFreeWindow.strategy)
        assertFalse(freeformFreeWindow.fullWidth)
    }

    @Test
    fun defaultDisplayAdoptionIgnoresInvisibleMinimizedAndVirtualDisplayTasks() {
        val tasks = listOf(
            WindowTask(1, 10, "ru.yandex.music", "Player", "fullscreen", 0, 0, 1920, 1080, 0, 0, 1920, 1080, false, 0),
            WindowTask(2, 11, "ru.yandex.music", "Player", "freeform", Protocol.OFF_LEFT, Protocol.OFF_TOP, 2200, 2200, 0, 0, 2200, 2200, true, 0),
            WindowTask(3, 12, "ru.yandex.music", "Player", "fullscreen", 0, 0, 1500, 940, 0, 0, 1500, 940, true, 7),
        )
        assertFalse(shouldAdoptVisibleDefaultDisplayTask(tasks, "ru.yandex.music"))

        val escapedTasks = tasks + WindowTask(
            4, 13, "ru.yandex.music", "Main", "fullscreen", 0, 0, 1920, 1080, 0, 0, 1920, 1080, true, 0,
        )
        assertTrue(shouldAdoptVisibleDefaultDisplayTask(escapedTasks, "ru.yandex.music"))
    }

    @Test
    fun freeformBoundsFixChecksModeAndCoordinatesOnlyForVisibleDefaultDisplayTasks() {
        val alreadyContained = listOf(
            WindowTask(10, 20, "ru.yandex.yandexnavi", "Main", "freeform", 344, 51, 1920, 998, 344, 51, 1920, 998, true, 0),
        )
        assertFalse(shouldFixFreeformBoundsOnDefaultDisplay(alreadyContained, "ru.yandex.yandexnavi", 344, 51, 1920, 998))

        val escapedFullscreen = listOf(
            WindowTask(10, 20, "ru.yandex.yandexnavi", "Main", "fullscreen", 0, 0, 1920, 1080, 0, 0, 1920, 1080, true, 0),
        )
        assertTrue(shouldFixFreeformBoundsOnDefaultDisplay(escapedFullscreen, "ru.yandex.yandexnavi", 344, 51, 1920, 998))

        val wrongSizeFreeform = listOf(
            WindowTask(10, 20, "ru.yandex.yandexnavi", "Main", "freeform", 0, 0, 1920, 1080, 0, 0, 1920, 1080, true, 0),
        )
        assertTrue(shouldFixFreeformBoundsOnDefaultDisplay(wrongSizeFreeform, "ru.yandex.yandexnavi", 344, 51, 1920, 998))
    }
}
