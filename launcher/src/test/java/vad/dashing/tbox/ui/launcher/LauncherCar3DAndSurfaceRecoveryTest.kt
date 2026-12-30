package vad.dashing.tbox.ui.launcher

import androidx.lifecycle.Lifecycle
import dev.romainguy.kotlin.math.Float3
import dev.romainguy.kotlin.math.Quaternion
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class LauncherCar3DAndSurfaceRecoveryTest {

    private var fakeClockMs = 10_000L

    @Before
    fun setUp() {
        fakeClockMs = 10_000L
        LauncherCarSurfaceRecovery.resetForTesting(clock = { fakeClockMs })
    }

    @After
    fun tearDown() {
        LauncherCarSurfaceRecovery.resetForTesting()
    }

    @Test
    fun shouldPauseCar3dScene_staysActiveWhenVisibleIdle() {
        assertFalse(
            shouldPauseCar3dScene(
                topShadeOpen = false,
                isActiveAppFullscreen = false,
                hiddenForExternalApp = false,
                surfaceCovered = false,
                isAvmActive = false,
                carHidden = false,
                isPaintChangeRecent = false,
                isParkEngageRecent = false,
            ),
        )
    }

    @Test
    fun shouldPauseCar3dScene_pausesOnCamerasFullscreenShadeOrCover() {
        assertTrue(
            shouldPauseCar3dScene(
                topShadeOpen = false,
                isActiveAppFullscreen = false,
                hiddenForExternalApp = false,
                surfaceCovered = false,
                isAvmActive = true,
                carHidden = false,
                isPaintChangeRecent = false,
                isParkEngageRecent = false,
            ),
        )
        assertTrue(
            shouldPauseCar3dScene(
                topShadeOpen = false,
                isActiveAppFullscreen = false,
                hiddenForExternalApp = false,
                surfaceCovered = false,
                isAvmActive = false,
                carHidden = true,
                isPaintChangeRecent = false,
                isParkEngageRecent = false,
            ),
        )
        assertTrue(
            shouldPauseCar3dScene(
                topShadeOpen = true,
                isActiveAppFullscreen = false,
                hiddenForExternalApp = false,
                surfaceCovered = false,
                isAvmActive = false,
                carHidden = false,
                isPaintChangeRecent = true,
                isParkEngageRecent = true,
            ),
        )
        assertTrue(
            shouldPauseCar3dScene(
                topShadeOpen = false,
                isActiveAppFullscreen = true,
                hiddenForExternalApp = false,
                surfaceCovered = false,
                isAvmActive = false,
                carHidden = false,
                isPaintChangeRecent = true,
                isParkEngageRecent = true,
            ),
        )
        assertTrue(
            shouldPauseCar3dScene(
                topShadeOpen = false,
                isActiveAppFullscreen = false,
                hiddenForExternalApp = false,
                surfaceCovered = true,
                isAvmActive = false,
                carHidden = false,
                isPaintChangeRecent = true,
                isParkEngageRecent = true,
            ),
        )
        assertTrue(
            shouldPauseCar3dScene(
                topShadeOpen = false,
                isActiveAppFullscreen = false,
                hiddenForExternalApp = false,
                surfaceCovered = false,
                isAvmActive = false,
                carHidden = true,
                isPaintChangeRecent = true,
                isParkEngageRecent = true,
                pauseRender = true,
            ),
        )
    }

    @Test
    fun shouldPauseCar3dScene_allowsBriefParkOrPaintOverrideWhenNotExternallyCovered() {
        assertFalse(
            shouldPauseCar3dScene(
                topShadeOpen = false,
                isActiveAppFullscreen = false,
                hiddenForExternalApp = false,
                surfaceCovered = false,
                isAvmActive = false,
                carHidden = true,
                isPaintChangeRecent = true,
                isParkEngageRecent = false,
            ),
        )
        assertFalse(
            shouldPauseCar3dScene(
                topShadeOpen = false,
                isActiveAppFullscreen = false,
                hiddenForExternalApp = false,
                surfaceCovered = false,
                isAvmActive = true,
                carHidden = true,
                isPaintChangeRecent = false,
                isParkEngageRecent = true,
            ),
        )
    }

    @Test
    fun surfaceRecovery_manualAvmCloseClearsCoverAndRecoversEpoch() {
        LauncherCarSurfaceRecovery.onWindowPackage(
            packageName = "com.mengbo.avm",
            isAvmActive = true,
            ownPackage = "ras.dashing.tbox.launcher",
            hiddenForExternalApp = false,
        )
        assertEquals("com.mengbo.avm", LauncherCarSurfaceRecovery.coveredByFlow.value)
        assertEquals(0, LauncherCarSurfaceRecovery.epoch.value)

        // Manual 360 AVM closes via Settings.Global.avm_state -> OFF without launcher gaining focus
        LauncherCarSurfaceRecovery.onAvmClosed(hiddenForExternalApp = false)

        assertNull(LauncherCarSurfaceRecovery.coveredByFlow.value)
        assertEquals(1, LauncherCarSurfaceRecovery.epoch.value)
    }

    @Test
    fun surfaceRecovery_exitingManualAvmToFreeformAppClearsCoverWhenAvmInactive() {
        LauncherCarSurfaceRecovery.onWindowPackage(
            packageName = "com.mengbo.avm",
            isAvmActive = true,
            ownPackage = "ras.dashing.tbox.launcher",
            hiddenForExternalApp = false,
        )
        assertEquals("com.mengbo.avm", LauncherCarSurfaceRecovery.coveredByFlow.value)

        // SystemUI transient window while AVM is still active must NOT clear cover
        LauncherCarSurfaceRecovery.onWindowPackage(
            packageName = "com.android.systemui",
            isAvmActive = true,
            ownPackage = "ras.dashing.tbox.launcher",
            hiddenForExternalApp = false,
        )
        assertEquals("com.mengbo.avm", LauncherCarSurfaceRecovery.coveredByFlow.value)

        // Focus returns to embedded freeform Yandex Navi after AVM turns off
        LauncherCarSurfaceRecovery.onWindowPackage(
            packageName = "ru.yandex.yandexnavi",
            isAvmActive = false,
            ownPackage = "ras.dashing.tbox.launcher",
            hiddenForExternalApp = false,
        )
        assertNull(LauncherCarSurfaceRecovery.coveredByFlow.value)
        assertEquals(1, LauncherCarSurfaceRecovery.epoch.value)
    }

    @Test
    fun surfaceRecovery_returningToLauncherAlwaysClearsCover() {
        LauncherCarSurfaceRecovery.onWindowPackage(
            packageName = "com.mengbo.avmconfig",
            isAvmActive = false,
            ownPackage = "ras.dashing.tbox.launcher",
            hiddenForExternalApp = false,
        )
        assertEquals("com.mengbo.avmconfig", LauncherCarSurfaceRecovery.coveredByFlow.value)

        LauncherCarSurfaceRecovery.onWindowPackage(
            packageName = "ras.dashing.tbox.launcher",
            isAvmActive = true,
            ownPackage = "ras.dashing.tbox.launcher",
            hiddenForExternalApp = false,
        )
        assertNull(LauncherCarSurfaceRecovery.coveredByFlow.value)
        assertEquals(1, LauncherCarSurfaceRecovery.epoch.value)
    }

    @Test
    fun clearFullscreenAppIfActive_clearsFullscreenAndHiddenFlagsAndPreservesPreviousApp() {
        LauncherActiveAppTracker.clearAll()
        try {
            LauncherActiveAppTracker.onAppLaunched(
                packageName = "com.example.fullscreen",
                taskId = 42,
                topActivityClass = "com.example.fullscreen.MainActivity",
                isFullscreen = true,
                launchMode = LauncherAppLaunchMode.FULLSCREEN,
            )
            assertTrue(LauncherActiveAppTracker.isFullscreen())
            assertTrue(LauncherActiveAppTracker.isFullscreenFlow.value)
            assertTrue(vad.dashing.tbox.LauncherWindowState.hiddenForExternalApp)

            val cleared = LauncherActiveAppTracker.clearFullscreenAppIfActive(reason = "test_back_exit")
            assertTrue(cleared)
            assertFalse(LauncherActiveAppTracker.isFullscreen())
            assertFalse(LauncherActiveAppTracker.isFullscreenFlow.value)
            assertFalse(vad.dashing.tbox.LauncherWindowState.hiddenForExternalApp)
            assertNull(LauncherActiveAppTracker.activeAppPackage())
            assertEquals("com.example.fullscreen", LauncherActiveAppTracker.previousAppPackage())
            assertFalse(
                shouldPauseCar3dScene(
                    topShadeOpen = false,
                    isActiveAppFullscreen = LauncherActiveAppTracker.isFullscreenFlow.value,
                    hiddenForExternalApp = vad.dashing.tbox.LauncherWindowState.hiddenForExternalApp,
                    surfaceCovered = false,
                    isAvmActive = false,
                    carHidden = false,
                    isPaintChangeRecent = false,
                    isParkEngageRecent = false,
                ),
            )
        } finally {
            LauncherActiveAppTracker.clearAll()
        }
    }

    @Test
    fun clearFullscreenAppIfActive_ignoresEmbeddedAndFullWidthApps() {
        LauncherActiveAppTracker.clearAll()
        try {
            LauncherActiveAppTracker.onAppLaunched(
                packageName = "ru.yandex.yandexnavi",
                taskId = 77,
                isFullscreen = false,
                launchMode = LauncherAppLaunchMode.EMBEDDED,
            )
            val cleared = LauncherActiveAppTracker.clearFullscreenAppIfActive(reason = "test_embedded")
            assertFalse(cleared)
            assertEquals("ru.yandex.yandexnavi", LauncherActiveAppTracker.activeAppPackage())
            assertFalse(LauncherActiveAppTracker.isFullscreenFlow.value)
            assertFalse(vad.dashing.tbox.LauncherWindowState.hiddenForExternalApp)
        } finally {
            LauncherActiveAppTracker.clearAll()
        }
    }

    @Test
    fun launcherForegroundReturnGuard_requiresActualDesktopAndActiveApp() {
        val ownPkg = "ras.dashing.tbox.launcher"
        fun evaluate(
            hasFocus: Boolean = true,
            firstDrawComplete: Boolean = true,
            topTaskPackage: String? = ownPkg,
            hasVisibleVirtualDisplays: Boolean = false,
            overlayHoldActive: Boolean = false,
            hasActiveApp: Boolean = true,
        ): Boolean = shouldClearActiveAppOnLauncherForeground(
            hasFocus = hasFocus,
            firstDrawComplete = firstDrawComplete,
            topTaskPackage = topTaskPackage,
            ownPackage = ownPkg,
            hasVisibleVirtualDisplays = hasVisibleVirtualDisplays,
            overlayHoldActive = overlayHoldActive,
            hasActiveApp = hasActiveApp,
        )

        assertTrue(evaluate())
        assertFalse(evaluate(hasFocus = false))
        assertFalse(evaluate(firstDrawComplete = false))
        assertFalse(evaluate(topTaskPackage = "com.example.app"))
        assertFalse(evaluate(hasVisibleVirtualDisplays = true))
        assertFalse(evaluate(overlayHoldActive = true))
        assertFalse(evaluate(hasActiveApp = false))
    }

    @Test
    fun fullscreenReturnGuards_matchOnlyRealHomeReturnAndRespectOverlayHold() {
        val ownPkg = "vad.dashing.tbox"
        val homeCls = "vad.dashing.tbox.LauncherHomeActivity"

        assertTrue(
            shouldClearFullscreenOnHomeResume(
                isTrackedFullscreen = true,
                hiddenForExternalApp = true,
                topTaskPackage = ownPkg,
                ownPackage = ownPkg,
                overlayHoldActive = false,
            ),
        )
        assertFalse(
            shouldClearFullscreenOnHomeResume(
                isTrackedFullscreen = true,
                hiddenForExternalApp = true,
                topTaskPackage = "com.example.fullscreen",
                ownPackage = ownPkg,
                overlayHoldActive = false,
            ),
        )
        assertFalse(
            shouldClearFullscreenOnHomeResume(
                isTrackedFullscreen = true,
                hiddenForExternalApp = true,
                topTaskPackage = ownPkg,
                ownPackage = ownPkg,
                overlayHoldActive = true,
            ),
        )

        assertTrue(
            shouldClearFullscreenOnWindowFocus(
                hasFocus = true,
                isTrackedFullscreen = true,
                hiddenForExternalApp = false,
                overlayHoldActive = false,
            ),
        )
        assertFalse(
            shouldClearFullscreenOnWindowFocus(
                hasFocus = true,
                isTrackedFullscreen = true,
                hiddenForExternalApp = true,
                overlayHoldActive = true,
            ),
        )
        assertFalse(
            shouldClearFullscreenOnWindowFocus(
                hasFocus = false,
                isTrackedFullscreen = true,
                hiddenForExternalApp = true,
                overlayHoldActive = false,
            ),
        )

        assertTrue(
            shouldClearFullscreenOnAccessibilityWindow(
                windowPackage = ownPkg,
                windowClassName = homeCls,
                ownPackage = ownPkg,
                homeActivityClassName = homeCls,
                isTrackedFullscreen = true,
                hiddenForExternalApp = true,
                overlayHoldActive = false,
            ),
        )
        assertFalse(
            shouldClearFullscreenOnAccessibilityWindow(
                windowPackage = ownPkg,
                windowClassName = "android.widget.FrameLayout",
                ownPackage = ownPkg,
                homeActivityClassName = homeCls,
                isTrackedFullscreen = true,
                hiddenForExternalApp = true,
                overlayHoldActive = false,
            ),
        )
        assertFalse(
            shouldClearFullscreenOnAccessibilityWindow(
                windowPackage = ownPkg,
                windowClassName = homeCls,
                ownPackage = ownPkg,
                homeActivityClassName = homeCls,
                isTrackedFullscreen = true,
                hiddenForExternalApp = true,
                overlayHoldActive = true,
            ),
        )
    }

    @Test
    fun resolveCar3dNeverStartedStallTimeoutMs_usesFasterTimeoutAfterModelReady() {
        val initialTimeoutMs = resolveCar3dNeverStartedStallTimeoutMs(modelReady = false)
        val resumeTimeoutMs = resolveCar3dNeverStartedStallTimeoutMs(modelReady = true)
        assertEquals(CAR_3D_INITIAL_START_STALL_TIMEOUT_MS, initialTimeoutMs)
        assertEquals(CAR_3D_RESUME_STALL_TIMEOUT_MS, resumeTimeoutMs)
        assertTrue(resumeTimeoutMs < initialTimeoutMs)
    }

    @Test
    fun shouldWatchdogResumeDesyncedScene_resumesOnlyWhenHostStartedAndNotPaused() {
        assertTrue(
            shouldWatchdogResumeDesyncedScene(
                hostStarted = true,
                sceneResumed = false,
                shouldPause = false,
            ),
        )
        assertFalse(
            shouldWatchdogResumeDesyncedScene(
                hostStarted = true,
                sceneResumed = true,
                shouldPause = false,
            ),
        )
        assertFalse(
            shouldWatchdogResumeDesyncedScene(
                hostStarted = true,
                sceneResumed = false,
                shouldPause = true,
            ),
        )
        assertFalse(
            shouldWatchdogResumeDesyncedScene(
                hostStarted = false,
                sceneResumed = false,
                shouldPause = false,
            ),
        )
    }

    @Test
    fun surfaceRecovery_onAvmClosedRecoversEvenWithoutPriorAccessibilityCover() {
        assertNull(LauncherCarSurfaceRecovery.coveredByFlow.value)
        assertEquals(0, LauncherCarSurfaceRecovery.epoch.value)

        LauncherCarSurfaceRecovery.onAvmClosed(
            hiddenForExternalApp = false,
            deferUntilHomeResume = false,
        )

        assertNull(LauncherCarSurfaceRecovery.coveredByFlow.value)
        assertEquals(1, LauncherCarSurfaceRecovery.epoch.value)
    }

    @Test
    fun surfaceRecovery_ignoresTrailingAvmWindowEventRightAfterAvmClosed() {
        LauncherCarSurfaceRecovery.onWindowPackage(
            packageName = "com.mengbo.avm",
            isAvmActive = true,
            ownPackage = "ras.dashing.tbox.launcher",
            hiddenForExternalApp = false,
        )
        assertEquals("com.mengbo.avm", LauncherCarSurfaceRecovery.coveredByFlow.value)

        LauncherCarSurfaceRecovery.onAvmClosed(
            hiddenForExternalApp = false,
            deferUntilHomeResume = false,
        )
        assertNull(LauncherCarSurfaceRecovery.coveredByFlow.value)
        assertEquals(1, LauncherCarSurfaceRecovery.epoch.value)

        // Trailing closing event from AVM 200ms after avm_state went OFF must not re-cover the car.
        fakeClockMs += 200L
        LauncherCarSurfaceRecovery.onWindowPackage(
            packageName = "com.mengbo.avm",
            isAvmActive = false,
            ownPackage = "ras.dashing.tbox.launcher",
            hiddenForExternalApp = false,
        )
        assertNull(LauncherCarSurfaceRecovery.coveredByFlow.value)

        // After grace period expires, a genuine manual avmconfig open still marks surface covered.
        fakeClockMs += LauncherCarSurfaceRecovery.AVM_CLOSE_TRAILING_WINDOW_GRACE_MS + 100L
        LauncherCarSurfaceRecovery.onWindowPackage(
            packageName = "com.mengbo.avmconfig",
            isAvmActive = false,
            ownPackage = "ras.dashing.tbox.launcher",
            hiddenForExternalApp = false,
        )
        assertEquals("com.mengbo.avmconfig", LauncherCarSurfaceRecovery.coveredByFlow.value)
    }

    @Test
    fun surfaceRecovery_deferredAvmCloseRecoversOnHomeResumeWithoutBurningThrottle() {
        LauncherCarSurfaceRecovery.onWindowPackage(
            packageName = "com.mengbo.avm",
            isAvmActive = true,
            ownPackage = "ras.dashing.tbox.launcher",
            hiddenForExternalApp = false,
        )

        // Blank activity is still finishing while Home is not yet resumed.
        LauncherCarSurfaceRecovery.onAvmClosed(
            hiddenForExternalApp = false,
            deferUntilHomeResume = true,
        )
        assertNull(LauncherCarSurfaceRecovery.coveredByFlow.value)
        assertEquals(0, LauncherCarSurfaceRecovery.epoch.value)

        // 150ms later Home resumes — must recover immediately without hitting the 2.5s throttle.
        fakeClockMs += 150L
        LauncherCarSurfaceRecovery.onHomeResumed(
            hiddenForExternalApp = false,
            isAvmActive = false,
        )
        assertEquals(1, LauncherCarSurfaceRecovery.epoch.value)
    }

    @Test
    fun surfaceRecovery_onHomeWindowFocusedClearsStaleCoverWhenAvmInactive() {
        LauncherCarSurfaceRecovery.onWindowPackage(
            packageName = "com.mengbo.avm",
            isAvmActive = true,
            ownPackage = "ras.dashing.tbox.launcher",
            hiddenForExternalApp = false,
        )
        assertEquals("com.mengbo.avm", LauncherCarSurfaceRecovery.coveredByFlow.value)

        // While AVM is still active, focus notification does not clear cover.
        LauncherCarSurfaceRecovery.onHomeWindowFocused(
            isAvmActive = true,
            hiddenForExternalApp = false,
        )
        assertEquals("com.mengbo.avm", LauncherCarSurfaceRecovery.coveredByFlow.value)
        assertEquals(0, LauncherCarSurfaceRecovery.epoch.value)

        // Once AVM is inactive and Home has window focus, stale cover is cleared and recovered.
        LauncherCarSurfaceRecovery.onHomeWindowFocused(
            isAvmActive = false,
            hiddenForExternalApp = false,
        )
        assertNull(LauncherCarSurfaceRecovery.coveredByFlow.value)
        assertEquals(1, LauncherCarSurfaceRecovery.epoch.value)
    }

    @Test
    fun shouldDispatchSystemHome_skipsRedundantHomeWhenAlreadyResumedWithoutForeignApp() {
        assertFalse(
            shouldDispatchSystemHome(
                fromHomeIntent = false,
                source = "EdgeGesture:home",
                homeAlive = true,
                homeResumed = true,
                hiddenForExternalApp = false,
                hasForeignApp = false,
                hasActiveTrackedApp = false,
                avmBlankShowing = false,
            ),
        )
        assertTrue(
            shouldDispatchSystemHome(
                fromHomeIntent = false,
                source = "EdgeGesture:home",
                homeAlive = true,
                homeResumed = true,
                hiddenForExternalApp = false,
                hasForeignApp = false,
                hasActiveTrackedApp = true,
                avmBlankShowing = false,
            ),
        )
        assertTrue(
            shouldDispatchSystemHome(
                fromHomeIntent = false,
                source = "EdgeGesture:home",
                homeAlive = true,
                homeResumed = false,
                hiddenForExternalApp = false,
                hasForeignApp = false,
                hasActiveTrackedApp = false,
                avmBlankShowing = false,
            ),
        )
        assertTrue(
            shouldDispatchSystemHome(
                fromHomeIntent = false,
                source = "AVM:camera_on",
                homeAlive = true,
                homeResumed = true,
                hiddenForExternalApp = false,
                hasForeignApp = false,
                hasActiveTrackedApp = false,
                avmBlankShowing = false,
            ),
        )
        assertFalse(
            shouldDispatchSystemHome(
                fromHomeIntent = true,
                source = "onNewIntent",
                homeAlive = true,
                homeResumed = false,
                hiddenForExternalApp = false,
                hasForeignApp = true,
                hasActiveTrackedApp = true,
                avmBlankShowing = false,
            ),
        )
    }

    @Test
    fun shouldPauseCar3dScene_neverPausesWhenNeverFreezeRenderEnabledOutsideAvm() {
        assertFalse(
            shouldPauseCar3dScene(
                topShadeOpen = true,
                isActiveAppFullscreen = true,
                hiddenForExternalApp = true,
                surfaceCovered = true,
                isAvmActive = false,
                carHidden = true,
                isPaintChangeRecent = false,
                isParkEngageRecent = false,
                pauseRender = true,
                neverFreezeRender = true,
            ),
        )
    }

    @Test
    fun shouldPauseCar3dScene_pausesOnAvmEvenWhenNeverFreezeRenderEnabled() {
        assertTrue(
            shouldPauseCar3dScene(
                topShadeOpen = false,
                isActiveAppFullscreen = false,
                hiddenForExternalApp = false,
                surfaceCovered = false,
                isAvmActive = true,
                carHidden = false,
                isPaintChangeRecent = false,
                isParkEngageRecent = false,
                pauseRender = false,
                neverFreezeRender = true,
            ),
        )
    }

    @Test
    fun surfaceRecovery_onAvmClosedWithSkipForcedEpochRecoveryClearsCoverWithoutIncrementingEpoch() {
        LauncherCarSurfaceRecovery.onWindowPackage(
            packageName = "com.mengbo.avm",
            isAvmActive = true,
            ownPackage = "ras.dashing.tbox.launcher",
            hiddenForExternalApp = false,
        )
        assertEquals("com.mengbo.avm", LauncherCarSurfaceRecovery.coveredByFlow.value)
        assertEquals(0, LauncherCarSurfaceRecovery.epoch.value)

        LauncherCarSurfaceRecovery.onAvmClosed(skipForcedEpochRecovery = true)

        assertNull(LauncherCarSurfaceRecovery.coveredByFlow.value)
        assertEquals(0, LauncherCarSurfaceRecovery.epoch.value)
    }

    @Test
    fun isInternalAvmOrVdPauseActivity_matchesOnlyOwnPauseAndBlankActivities() {
        val own = "ras.dashing.tbox.launcher"
        assertTrue(
            isInternalAvmOrVdPauseActivity(
                windowPackage = own,
                windowClassName = LauncherAvmBlankActivity::class.java.name,
                ownPackage = own,
            ),
        )
        assertTrue(
            isInternalAvmOrVdPauseActivity(
                windowPackage = own,
                windowClassName = LauncherVdPauseActivity::class.java.name,
                ownPackage = own,
            ),
        )
        assertTrue(
            isInternalAvmOrVdPauseActivity(
                windowPackage = own,
                windowClassName = LauncherScreenOffActivity::class.java.name,
                ownPackage = own,
            ),
        )
        assertFalse(
            isInternalAvmOrVdPauseActivity(
                windowPackage = own,
                windowClassName = vad.dashing.tbox.LauncherHomeActivity::class.java.name,
                ownPackage = own,
            ),
        )
        assertFalse(
            isInternalAvmOrVdPauseActivity(
                windowPackage = "ru.yandex.yandexnavi",
                windowClassName = LauncherVdPauseActivity::class.java.name,
                ownPackage = own,
            ),
        )
    }

    @Test
    fun shouldWatchdogResumeDesyncedScene_resumesWhenNeverFreezeRenderEnabledEvenIfHostStopped() {
        assertTrue(
            shouldWatchdogResumeDesyncedScene(
                hostStarted = false,
                sceneResumed = false,
                shouldPause = false,
                neverFreezeRender = true,
            ),
        )
        assertFalse(
            shouldWatchdogResumeDesyncedScene(
                hostStarted = false,
                sceneResumed = true,
                shouldPause = false,
                neverFreezeRender = true,
            ),
        )
    }

    @Test
    fun adasSceneHostLifecycle_staysActiveOnPauseForFreeformAndPausesOnStopUnlessNeverFreeze() {
        assertFalse(shouldPauseAdasSceneOnHostEvent(Lifecycle.Event.ON_PAUSE, neverPauseOnHostStop = false))
        assertTrue(shouldPauseAdasSceneOnHostEvent(Lifecycle.Event.ON_STOP, neverPauseOnHostStop = false))
        assertFalse(shouldPauseAdasSceneOnHostEvent(Lifecycle.Event.ON_STOP, neverPauseOnHostStop = true))

        assertTrue(canResumeAdasSceneForHostState(Lifecycle.State.STARTED, neverPauseOnHostStop = false))
        assertTrue(canResumeAdasSceneForHostState(Lifecycle.State.RESUMED, neverPauseOnHostStop = false))
        assertFalse(canResumeAdasSceneForHostState(Lifecycle.State.CREATED, neverPauseOnHostStop = false))
        assertTrue(canResumeAdasSceneForHostState(Lifecycle.State.CREATED, neverPauseOnHostStop = true))
        assertFalse(canResumeAdasSceneForHostState(Lifecycle.State.DESTROYED, neverPauseOnHostStop = true))
    }

    @Test
    fun resolveLeftCarHidden_keepsCarVisibleWhenNeverHideEnabled() {
        assertFalse(
            resolveLeftCarHidden(
                neverHideLeftCarModel = true,
                carModelVisible = true,
                isAvmActive = true,
                isReverseCamerasOpen = true,
                isVehicleSettingsOpen = true,
                isQuickSettingsOpen = true,
                isCovered = true,
            ),
        )
        assertTrue(
            resolveLeftCarHidden(
                neverHideLeftCarModel = true,
                carModelVisible = false,
                isAvmActive = false,
                isReverseCamerasOpen = false,
                isVehicleSettingsOpen = false,
                isQuickSettingsOpen = false,
                isCovered = false,
            ),
        )
        assertTrue(
            resolveLeftCarHidden(
                neverHideLeftCarModel = false,
                carModelVisible = true,
                isAvmActive = false,
                isReverseCamerasOpen = false,
                isVehicleSettingsOpen = false,
                isQuickSettingsOpen = false,
                isCovered = true,
            ),
        )
        assertFalse(
            resolveLeftCarHidden(
                neverHideLeftCarModel = false,
                carModelVisible = true,
                isAvmActive = false,
                isReverseCamerasOpen = false,
                isVehicleSettingsOpen = false,
                isQuickSettingsOpen = false,
                isCovered = false,
            ),
        )
        assertFalse(
            resolveLeftCarHidden(
                neverHideLeftCarModel = false,
                carModelVisible = true,
                isAvmActive = true,
                isReverseCamerasOpen = false,
                isVehicleSettingsOpen = false,
                isQuickSettingsOpen = false,
                isCovered = false,
                isVirtualDisplayMode = true,
            ),
        )
        assertTrue(
            resolveLeftCarHidden(
                neverHideLeftCarModel = false,
                carModelVisible = true,
                isAvmActive = true,
                isReverseCamerasOpen = true,
                isVehicleSettingsOpen = false,
                isQuickSettingsOpen = false,
                isCovered = false,
                isVirtualDisplayMode = true,
            ),
        )
        assertTrue(
            resolveLeftCarHidden(
                neverHideLeftCarModel = false,
                carModelVisible = true,
                isAvmActive = true,
                isReverseCamerasOpen = false,
                isVehicleSettingsOpen = false,
                isQuickSettingsOpen = false,
                isCovered = false,
                isVirtualDisplayMode = false,
            ),
        )
    }

    @Test
    fun replaceCarSceneSwapChain_destroysOldBeforeCreatingNew() {
        val events = mutableListOf<String>()
        val ref = java.util.concurrent.atomic.AtomicReference<String?>("sc1")

        val next = replaceCarSceneSwapChain(
            swapChainRef = ref,
            destroyOld = { old ->
                assertEquals(null, ref.get())
                events += "destroy:$old"
            },
            createNew = {
                events += "create:sc2"
                "sc2"
            },
        )

        assertEquals("sc2", next)
        assertEquals("sc2", ref.get())
        assertEquals(listOf("destroy:sc1", "create:sc2"), events)
    }

    @Test
    fun replaceCarSceneSwapChain_clearsRefIfCreateThrowsAfterDestroy() {
        val events = mutableListOf<String>()
        val ref = java.util.concurrent.atomic.AtomicReference<String?>("sc1")

        val threw = runCatching {
            replaceCarSceneSwapChain(
                swapChainRef = ref,
                destroyOld = { old -> events += "destroy:$old" },
                createNew = {
                    events += "create:fail"
                    error("eglCreateWindowSurface failed")
                },
            )
        }.isFailure

        assertTrue(threw)
        assertEquals(null, ref.get())
        assertEquals(listOf("destroy:sc1", "create:fail"), events)
    }

    @Test
    fun resolveCarModelSurfaceRevision_changesOnBothRecoveryEpochAndFloatingUiToggle() {
        val epoch0Classic = resolveCarModelSurfaceRevision(modelRevision = 0, floatingUiEnabled = false)
        val epoch0Modern = resolveCarModelSurfaceRevision(modelRevision = 0, floatingUiEnabled = true)
        val epoch1Classic = resolveCarModelSurfaceRevision(modelRevision = 1, floatingUiEnabled = false)
        val epoch1Modern = resolveCarModelSurfaceRevision(modelRevision = 1, floatingUiEnabled = true)

        assertEquals(4, setOf(epoch0Classic, epoch0Modern, epoch1Classic, epoch1Modern).size)
    }

    @Test
    fun resolveCarModelTapActions_matchesSingleAndDoubleTapForBodyAndTrunk() {
        val doubleTapSettings = resolveCarModelTapActions(
            racing = false,
            launcherSettingsOnDoubleTap = true,
        )
        assertEquals(CarModelTapTarget.QUICK_SETTINGS, doubleTapSettings.onClick)
        assertEquals(CarModelTapTarget.QUICK_SETTINGS, doubleTapSettings.onTrunkClick)
        assertEquals(CarModelTapTarget.LAUNCHER_SETTINGS, doubleTapSettings.onDoubleClick)

        val singleTapSettings = resolveCarModelTapActions(
            racing = false,
            launcherSettingsOnDoubleTap = false,
        )
        assertEquals(CarModelTapTarget.LAUNCHER_SETTINGS, singleTapSettings.onClick)
        assertEquals(CarModelTapTarget.LAUNCHER_SETTINGS, singleTapSettings.onTrunkClick)
        assertEquals(CarModelTapTarget.QUICK_SETTINGS, singleTapSettings.onDoubleClick)

        val racingActions = resolveCarModelTapActions(
            racing = true,
            launcherSettingsOnDoubleTap = true,
        )
        assertEquals(CarModelTapTarget.NONE, racingActions.onClick)
        assertEquals(CarModelTapTarget.NONE, racingActions.onTrunkClick)
        assertEquals(CarModelTapTarget.NONE, racingActions.onDoubleClick)
    }

    @Test
    fun surfaceRecovery_resetsStartupTopViewAndRecordsPendingReason() {
        LauncherCar3DModelTrigger.notifyStartupTopViewDone()
        assertTrue(LauncherCar3DModelTrigger.startupTopViewDone.value)

        LauncherCarSurfaceRecovery.requestRecovery(reason = "manual_test")

        assertEquals(1, LauncherCarSurfaceRecovery.epoch.value)
        assertFalse(LauncherCar3DModelTrigger.startupTopViewDone.value)

        val mount = LauncherCarRenderTracker.onHomeContentMounted(
            modelRevision = 1,
            inDriveGear = true,
            steerPreview = false,
        )
        assertEquals(1, mount.sessionId)
        assertFalse(mount.isRestart)

        LauncherCar3DModelTrigger.notifyStartupTopViewDone()
        fakeClockMs += 3_000L
        LauncherCarSurfaceRecovery.onFramesStalled(neverStarted = false)

        assertEquals(2, LauncherCarSurfaceRecovery.epoch.value)
        assertFalse(LauncherCar3DModelTrigger.startupTopViewDone.value)

        val remount = LauncherCarRenderTracker.onHomeContentMounted(
            modelRevision = 2,
            inDriveGear = true,
            steerPreview = false,
        )
        assertEquals(2, remount.sessionId)
        assertTrue(remount.isRestart)
        assertTrue(remount.restartReason?.contains("frames stalled") == true)
        assertEquals(1, LauncherCarRenderTracker.state.value.restartCount)
    }

    @Test
    fun renderTracker_tracksComposeKeySwapDisposeOrderAndMetrics() {
        val logs = mutableListOf<String>()
        LauncherCarRenderTracker.resetForTesting(
            clock = { fakeClockMs },
            logger = { level, _, message, _ -> logs += "$level:$message" },
        )

        val s1 = LauncherCarRenderTracker.onHomeContentMounted(
            modelRevision = 0,
            inDriveGear = false,
            steerPreview = false,
        )
        assertEquals(1, s1.sessionId)
        assertFalse(s1.isRestart)

        fakeClockMs += 50L
        LauncherCarRenderTracker.onHomeFrameObserved(s1.sessionId)
        fakeClockMs += 50L
        LauncherCarRenderTracker.onHomeFrameObserved(s1.sessionId)
        fakeClockMs += 400L
        LauncherCarRenderTracker.onHomeModelReady(s1.sessionId)

        // Compose key() can mount the replacement session before disposing the old one.
        fakeClockMs += 1_000L
        val s2 = LauncherCarRenderTracker.onHomeContentMounted(
            modelRevision = 1,
            inDriveGear = true,
            steerPreview = false,
        )
        assertEquals(2, s2.sessionId)
        assertTrue(s2.isRestart)
        assertEquals("revision_changed(0->1)", s2.restartReason)
        assertEquals(1, LauncherCarRenderTracker.state.value.restartCount)
        assertEquals(2, LauncherCarRenderTracker.state.value.activeSessionId)

        // Disposing superseded session 1 must not wipe active session 2.
        LauncherCarRenderTracker.onHomeContentDisposed(s1.sessionId)
        assertEquals(2, LauncherCarRenderTracker.state.value.activeSessionId)
        assertEquals(2, LauncherCarRenderTracker.state.value.lastSessionFrames)
        assertTrue(LauncherCarRenderTracker.state.value.lastSessionReady)
        assertEquals(1_500L, LauncherCarRenderTracker.state.value.lastSessionDurationMs)

        // Surface recreation inside session 2 counts as restart and logs SURFACE_RECREATED.
        fakeClockMs += 200L
        LauncherCarRenderTracker.onHomeSurfaceRecreated(s2.sessionId, "native_window_recreated")
        assertEquals(2, LauncherCarRenderTracker.state.value.restartCount)
        assertEquals(1, LauncherCarRenderTracker.state.value.surfaceRecreatedCount)
        assertTrue(logs.any { it.contains("INITIAL_MOUNT") })
        assertTrue(logs.any { it.contains("RENDER_RESTARTED") })
        assertTrue(logs.any { it.contains("SURFACE_RECREATED") })
    }

    @Test
    fun renderTracker_throttlesRepeatedFrameErrors() {
        val errorLogs = mutableListOf<String>()
        LauncherCarRenderTracker.resetForTesting(
            clock = { fakeClockMs },
            logger = { level, _, message, _ ->
                if (level == "E") errorLogs += message
            },
        )

        LauncherCarRenderTracker.onFrameError(1, isHomeScene = true, IllegalStateException("boom1"))
        fakeClockMs += 1_000L
        LauncherCarRenderTracker.onFrameError(1, isHomeScene = true, IllegalStateException("boom2"))
        fakeClockMs += 4_500L
        LauncherCarRenderTracker.onFrameError(1, isHomeScene = true, IllegalStateException("boom3"))

        assertEquals(2, errorLogs.size)
        assertTrue(errorLogs[0].contains("boom1"))
        assertTrue(errorLogs[1].contains("boom3"))
    }

    @Test
    fun resolveCar3dMountStartParams_forcesTopViewOnEveryHomeMountEvenDuringDrive() {
        val initialTop = resolveCar3dMountStartParams(
            currentTransition = 0f,
            cameraAnimEnabled = true,
            startupTopViewDone = false,
            inDriveGear = true,
            steerPreview = false,
            isHomeScene = true,
        )
        assertTrue(initialTop.startInTopView)
        assertEquals(0f, initialTop.initialDriveBlend, 0.0001f)
        assertFalse(initialTop.pendingTopViewResetConfirm)

        // Even on the very first home mount when model was disabled at boot (startupTopViewDone=true),
        // enabling it in settings while driving must start in top view.
        val firstEnableWhileDriving = resolveCar3dMountStartParams(
            currentTransition = 0f,
            cameraAnimEnabled = true,
            startupTopViewDone = true,
            inDriveGear = true,
            steerPreview = false,
            isHomeScene = true,
        )
        assertTrue(firstEnableWhileDriving.startInTopView)
        assertEquals(0f, firstEnableWhileDriving.initialDriveBlend, 0.0001f)
        assertTrue(firstEnableWhileDriving.pendingTopViewResetConfirm)

        val settingsPreview = resolveCar3dMountStartParams(
            currentTransition = 1f,
            cameraAnimEnabled = true,
            startupTopViewDone = true,
            inDriveGear = false,
            steerPreview = false,
            isHomeScene = false,
        )
        assertFalse(settingsPreview.startInTopView)
        assertEquals(0f, settingsPreview.initialDriveBlend, 0.0001f)
        assertFalse(settingsPreview.pendingTopViewResetConfirm)
    }

    @Test
    fun shouldCompleteTopViewHold_waits2SecondsAfterRenderCompletion() {
        // Must NOT fire before render/fade-in completion.
        assertFalse(
            shouldCompleteTopViewHold(
                cameraAnimEnabled = true,
                nowMs = 3_500L,
                renderCompletedTimeMs = 0L,
            ),
        )
        // Once render completes at 2_000L, wait full 2000ms before switching by speed/gear.
        assertFalse(
            shouldCompleteTopViewHold(
                cameraAnimEnabled = true,
                nowMs = 3_999L,
                renderCompletedTimeMs = 2_000L,
            ),
        )
        assertTrue(
            shouldCompleteTopViewHold(
                cameraAnimEnabled = true,
                nowMs = 4_000L,
                renderCompletedTimeMs = 2_000L,
            ),
        )
    }

    @Test
    fun renderTracker_recordsPostRestartTopViewCompletionEvent() {
        LauncherCarRenderTracker.onPostRestartTopViewCompleted(sessionId = 3, holdAfterRenderMs = 2_000L)
        val events = LauncherCarRenderTracker.state.value.recentEvents
        assertTrue(events.any { it.kind == CarRenderEventKind.POST_RESTART_TOP_VIEW_DONE && it.sessionId == 3 })
    }

    private fun rotateVector(q: Quaternion, v: Float3): Float3 {
        val u = Float3(q.x, q.y, q.z)
        val s = q.w
        val dotUv = u.x * v.x + u.y * v.y + u.z * v.z
        val dotUu = u.x * u.x + u.y * u.y + u.z * u.z
        val cross = Float3(
            u.y * v.z - u.z * v.y,
            u.z * v.x - u.x * v.z,
            u.x * v.y - u.y * v.x,
        )
        return Float3(
            2f * dotUv * u.x + (s * s - dotUu) * v.x + 2f * s * cross.x,
            2f * dotUv * u.y + (s * s - dotUu) * v.y + 2f * s * cross.y,
            2f * dotUv * u.z + (s * s - dotUu) * v.z + 2f * s * cross.z,
        )
    }

    @Test
    fun resolveCarTransitionFlipTransform_classicLeavesPoseUntouched() {
        val identity = Quaternion(0f, 0f, 0f, 1f)
        val mid = resolveCarTransitionFlipTransform(
            animMode = CAR_TRANSITION_ANIM_CLASSIC,
            driveBlend = 0.5f,
            baseQuaternion = identity,
            modelScale = 0.378f,
        )
        assertEquals(identity, mid.quaternion)
        assertEquals(0f, mid.offsetY, 0.0001f)
        assertEquals(0f, mid.offsetZ, 0.0001f)
    }

    @Test
    fun resolveCarTransitionFlipTransform_sideFlipRollsAroundForwardAxis() {
        val identity = Quaternion(0f, 0f, 0f, 1f)
        val quarter = resolveCarTransitionFlipTransform(
            animMode = CAR_TRANSITION_ANIM_SIDE_FLIP,
            driveBlend = 0.25f,
            baseQuaternion = identity,
            modelScale = 0.378f,
        )
        val nose = rotateVector(quarter.quaternion, Float3(0f, 0f, -1f))
        val roof = rotateVector(quarter.quaternion, Float3(0f, 1f, 0f))
        assertEquals(0f, nose.x, 0.001f)
        assertEquals(0f, nose.y, 0.001f)
        assertEquals(-1f, nose.z, 0.001f)
        assertEquals(1f, roof.x, 0.001f)
        assertEquals(0f, roof.y, 0.001f)
        assertEquals(0f, roof.z, 0.001f)
        assertEquals(0f, quarter.offsetY, 0.0001f)
        assertEquals(0f, quarter.offsetZ, 0.0001f)
    }

    @Test
    fun resolveCarTransitionFlipTransform_forwardFlipTumblesForwardOverRoofAndLandsCleanly() {
        val identity = Quaternion(0f, 0f, 0f, 1f)
        val scale = 0.378f
        val pivotY = 0.80f * scale

        // Start & end must match base pose with zero offset.
        for (edge in listOf(0f, 1f)) {
            val res = resolveCarTransitionFlipTransform(
                animMode = CAR_TRANSITION_ANIM_FORWARD_FLIP,
                driveBlend = edge,
                baseQuaternion = identity,
                modelScale = scale,
            )
            assertEquals(identity, res.quaternion)
            assertEquals(0f, res.offsetY, 0.0001f)
            assertEquals(0f, res.offsetZ, 0.0001f)
        }

        // At 90 deg (blend=0.25): nose pitches down (-Y), roof pitches forward (-Z), tail lifts (+Y).
        val q90 = resolveCarTransitionFlipTransform(
            animMode = CAR_TRANSITION_ANIM_FORWARD_FLIP,
            driveBlend = 0.25f,
            baseQuaternion = identity,
            modelScale = scale,
        )
        val nose90 = rotateVector(q90.quaternion, Float3(0f, 0f, -1f))
        val roof90 = rotateVector(q90.quaternion, Float3(0f, 1f, 0f))
        assertEquals(0f, nose90.x, 0.001f)
        assertEquals(-1f, nose90.y, 0.001f)
        assertEquals(0f, nose90.z, 0.001f)
        assertEquals(0f, roof90.x, 0.001f)
        assertEquals(0f, roof90.y, 0.001f)
        assertEquals(-1f, roof90.z, 0.001f)

        // Center of body (0, pivotY, 0) stays aligned on Z=0 and lifted above pivotY throughout the flip.
        val center90 = rotateVector(q90.quaternion, Float3(0f, pivotY, 0f))
        assertEquals(0f, center90.z + q90.offsetZ, 0.001f)
        assertTrue(center90.y + q90.offsetY > pivotY)

        // At 180 deg (blend=0.5): upside down, roof points down (-Y), nose points back (+Z).
        val q180 = resolveCarTransitionFlipTransform(
            animMode = CAR_TRANSITION_ANIM_FORWARD_FLIP,
            driveBlend = 0.5f,
            baseQuaternion = identity,
            modelScale = scale,
        )
        val nose180 = rotateVector(q180.quaternion, Float3(0f, 0f, -1f))
        val roof180 = rotateVector(q180.quaternion, Float3(0f, 1f, 0f))
        assertEquals(0f, nose180.y, 0.001f)
        assertEquals(1f, nose180.z, 0.001f)
        assertEquals(-1f, roof180.y, 0.001f)
        val center180 = rotateVector(q180.quaternion, Float3(0f, pivotY, 0f))
        assertEquals(0f, center180.z + q180.offsetZ, 0.001f)
        assertTrue(center180.y + q180.offsetY > pivotY)

        // At 270 deg (blend=0.75): nose points up (+Y), roof points back (+Z).
        val q270 = resolveCarTransitionFlipTransform(
            animMode = CAR_TRANSITION_ANIM_FORWARD_FLIP,
            driveBlend = 0.75f,
            baseQuaternion = identity,
            modelScale = scale,
        )
        val nose270 = rotateVector(q270.quaternion, Float3(0f, 0f, -1f))
        val roof270 = rotateVector(q270.quaternion, Float3(0f, 1f, 0f))
        assertEquals(1f, nose270.y, 0.001f)
        assertEquals(0f, nose270.z, 0.001f)
        assertEquals(0f, roof270.y, 0.001f)
        assertEquals(1f, roof270.z, 0.001f)
        val center270 = rotateVector(q270.quaternion, Float3(0f, pivotY, 0f))
        assertEquals(0f, center270.z + q270.offsetZ, 0.001f)
        assertTrue(center270.y + q270.offsetY > pivotY)
    }

    @Test
    fun resolveCarDriveAwayFrame_exitsUpwardThenAppearsFromBottomAfterRoad() {
        val scale = 1.8f
        val driveScale = 1.25f

        // Phase 1 start: top view at home Z, road hidden.
        val start = resolveCarDriveAwayFrame(0f, scale, driveScale)
        assertEquals(0f, start.cameraDriveBlend, 0.0001f)
        assertEquals(0f, start.modelZ, 0.0001f)
        assertFalse(start.hidden)
        assertEquals(0f, resolveDriveAwayRoadAlpha(0f), 0.0001f)

        // Phase 1 mid: still in top view, moving upward (-Z), road still hidden.
        val midExit = resolveCarDriveAwayFrame(0.20f, scale, driveScale)
        assertEquals(0f, midExit.cameraDriveBlend, 0.0001f)
        assertTrue(midExit.modelZ < -0.5f)
        assertFalse(midExit.hidden)
        assertEquals(0f, resolveDriveAwayRoadAlpha(0.20f), 0.0001f)

        // Phase 1 end: completely off the top edge.
        val endExit = resolveCarDriveAwayFrame(DRIVE_AWAY_EXIT_END, scale, driveScale)
        assertEquals(0f, endExit.cameraDriveBlend, 0.0001f)
        assertTrue(endExit.modelZ < -3.0f)
        assertFalse(endExit.hidden)

        // Phase 2 (cutover): car hidden while camera switches to rear view and road fades in.
        val midCutover = resolveCarDriveAwayFrame(0.46f, scale, driveScale)
        assertEquals(1f, midCutover.cameraDriveBlend, 0.0001f)
        assertTrue(midCutover.hidden)
        assertTrue(midCutover.modelZ > 3.5f)
        val roadMidAlpha = resolveDriveAwayRoadAlpha(0.46f)
        assertTrue(roadMidAlpha > 0.1f && roadMidAlpha < 0.9f)

        // Phase 3 start: road is fully visible, car starts entering from below bottom edge (+Z).
        assertEquals(1f, resolveDriveAwayRoadAlpha(DRIVE_AWAY_ENTER_START), 0.0001f)
        val startEnter = resolveCarDriveAwayFrame(DRIVE_AWAY_ENTER_START, scale, driveScale)
        assertEquals(1f, startEnter.cameraDriveBlend, 0.0001f)
        assertFalse(startEnter.hidden)
        assertTrue(startEnter.modelZ > 3.5f)

        // Phase 3 mid: approaching drive target from +Z.
        val midEnter = resolveCarDriveAwayFrame(0.78f, scale, driveScale)
        assertEquals(1f, midEnter.cameraDriveBlend, 0.0001f)
        assertFalse(midEnter.hidden)
        assertTrue(midEnter.modelZ < startEnter.modelZ && midEnter.modelZ > -0.21f)

        // Phase 3 end: settled exactly on drive view target Z (-0.21f).
        val end = resolveCarDriveAwayFrame(1f, scale, driveScale)
        assertEquals(1f, end.cameraDriveBlend, 0.0001f)
        assertFalse(end.hidden)
        assertEquals(-0.21f, end.modelZ, 0.0001f)
        assertEquals(1f, resolveDriveAwayRoadAlpha(1f), 0.0001f)
    }

    @Test
    fun resolveCar3dPtoDTransitionDurationMs_matchesConfiguredModes() {
        assertEquals(1000, resolveCar3dPtoDTransitionDurationMs(CAR_TRANSITION_ANIM_CLASSIC))
        assertEquals(1000, resolveCar3dPtoDTransitionDurationMs(CAR_TRANSITION_ANIM_SIDE_FLIP))
        assertEquals(1500, resolveCar3dPtoDTransitionDurationMs(CAR_TRANSITION_ANIM_FORWARD_FLIP))
        assertEquals(2000, resolveCar3dPtoDTransitionDurationMs(CAR_TRANSITION_ANIM_DRIVE_AWAY))
    }

    @Test
    fun surfaceRecovery_stallUsesExponentialBackoffAndPausesAtLimit() {
        // Attempt 1 executes immediately.
        LauncherCarSurfaceRecovery.onFramesStalled(neverStarted = false, stallDurationMs = 5_100L)
        assertEquals(1, LauncherCarSurfaceRecovery.epoch.value)

        // Attempt 2 requires 5s backoff.
        fakeClockMs += 4_900L
        LauncherCarSurfaceRecovery.onFramesStalled(neverStarted = false, stallDurationMs = 5_100L)
        assertEquals(1, LauncherCarSurfaceRecovery.epoch.value)
        fakeClockMs += 200L
        LauncherCarSurfaceRecovery.onFramesStalled(neverStarted = false, stallDurationMs = 5_100L)
        assertEquals(2, LauncherCarSurfaceRecovery.epoch.value)

        // Single stray frame does not reset backoff.
        LauncherCarSurfaceRecovery.onFrameObserved()
        fakeClockMs += 10_000L
        LauncherCarSurfaceRecovery.onFramesStalled(neverStarted = false, stallDurationMs = 5_100L)
        assertEquals(2, LauncherCarSurfaceRecovery.epoch.value)

        // Attempt 3 requires 15s.
        fakeClockMs += 5_100L
        LauncherCarSurfaceRecovery.onFramesStalled(neverStarted = false, stallDurationMs = 5_100L)
        assertEquals(3, LauncherCarSurfaceRecovery.epoch.value)

        // Attempt 4 requires 30s.
        fakeClockMs += 30_000L
        LauncherCarSurfaceRecovery.onFramesStalled(neverStarted = false, stallDurationMs = 5_100L)
        assertEquals(4, LauncherCarSurfaceRecovery.epoch.value)

        // Attempt 5 requires 60s.
        fakeClockMs += 60_000L
        LauncherCarSurfaceRecovery.onFramesStalled(neverStarted = false, stallDurationMs = 5_100L)
        assertEquals(5, LauncherCarSurfaceRecovery.epoch.value)

        // Past limit: paused even after a long wait.
        fakeClockMs += 300_000L
        LauncherCarSurfaceRecovery.onFramesStalled(neverStarted = false, stallDurationMs = 5_100L)
        assertEquals(5, LauncherCarSurfaceRecovery.epoch.value)

        // Stable frames reset backoff and allow recovery again.
        repeat(LauncherCarSurfaceRecovery.STALL_RESET_STABLE_FRAMES) {
            LauncherCarSurfaceRecovery.onFrameObserved()
        }
        LauncherCarSurfaceRecovery.onFramesStalled(neverStarted = false, stallDurationMs = 5_100L)
        assertEquals(6, LauncherCarSurfaceRecovery.epoch.value)
    }
}
