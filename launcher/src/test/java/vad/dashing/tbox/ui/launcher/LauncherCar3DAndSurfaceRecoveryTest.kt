package vad.dashing.tbox.ui.launcher

import androidx.lifecycle.Lifecycle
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
}
