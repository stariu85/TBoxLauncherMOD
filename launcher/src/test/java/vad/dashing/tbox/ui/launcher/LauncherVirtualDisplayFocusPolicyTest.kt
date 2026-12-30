package vad.dashing.tbox.ui.launcher

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LauncherVirtualDisplayFocusPolicyTest {
    @Test
    fun focusMismatchDuringPendingLaunchDoesNotRestoreHostFocus() {
        assertTrue(
            shouldDeferFocusFailureFallback(
                details = "focus_mismatch targetDisplay=29 task=1940",
                launchPending = true,
            ),
        )
    }

    @Test
    fun focusMismatchWithoutPendingLaunchStillUsesRecovery() {
        assertFalse(
            shouldDeferFocusFailureFallback(
                details = "focus_mismatch targetDisplay=29 task=1940",
                launchPending = false,
            ),
        )
    }

    @Test
    fun otherFocusFailuresKeepExistingFallbackBehavior() {
        assertFalse(
            shouldDeferFocusFailureFallback(
                details = "no_task_on_display=29",
                launchPending = true,
            ),
        )
    }

    @Test
    fun restoreHostTaskFocusAfterHiddenVdPause_allowsWhenHomeResumedAndNoVdOrBlockers() {
        assertTrue(
            shouldRestoreHostTaskFocusAfterHiddenVdPause(
                hasVisibleVirtualDisplays = false,
                hiddenForExternalApp = false,
                hasForeignAppOnDefaultDisplay = false,
                isHomeAliveAndResumed = true,
                isAvmBlankShowing = false,
                isScreenOffShowing = false,
            ),
        )
    }

    @Test
    fun restoreHostTaskFocusAfterHiddenVdPause_blocksWhenVdVisibleOrOverlayBlockerActive() {
        assertFalse(
            shouldRestoreHostTaskFocusAfterHiddenVdPause(
                hasVisibleVirtualDisplays = true,
                hiddenForExternalApp = false,
                hasForeignAppOnDefaultDisplay = false,
                isHomeAliveAndResumed = true,
                isAvmBlankShowing = false,
                isScreenOffShowing = false,
            ),
        )
        assertFalse(
            shouldRestoreHostTaskFocusAfterHiddenVdPause(
                hasVisibleVirtualDisplays = false,
                hiddenForExternalApp = true,
                hasForeignAppOnDefaultDisplay = false,
                isHomeAliveAndResumed = true,
                isAvmBlankShowing = false,
                isScreenOffShowing = false,
            ),
        )
        assertFalse(
            shouldRestoreHostTaskFocusAfterHiddenVdPause(
                hasVisibleVirtualDisplays = false,
                hiddenForExternalApp = false,
                hasForeignAppOnDefaultDisplay = true,
                isHomeAliveAndResumed = true,
                isAvmBlankShowing = false,
                isScreenOffShowing = false,
            ),
        )
        assertFalse(
            shouldRestoreHostTaskFocusAfterHiddenVdPause(
                hasVisibleVirtualDisplays = false,
                hiddenForExternalApp = false,
                hasForeignAppOnDefaultDisplay = false,
                isHomeAliveAndResumed = false,
                isAvmBlankShowing = false,
                isScreenOffShowing = false,
            ),
        )
        assertFalse(
            shouldRestoreHostTaskFocusAfterHiddenVdPause(
                hasVisibleVirtualDisplays = false,
                hiddenForExternalApp = false,
                hasForeignAppOnDefaultDisplay = false,
                isHomeAliveAndResumed = true,
                isAvmBlankShowing = true,
                isScreenOffShowing = false,
            ),
        )
        assertFalse(
            shouldRestoreHostTaskFocusAfterHiddenVdPause(
                hasVisibleVirtualDisplays = false,
                hiddenForExternalApp = false,
                hasForeignAppOnDefaultDisplay = false,
                isHomeAliveAndResumed = true,
                isAvmBlankShowing = false,
                isScreenOffShowing = true,
            ),
        )
    }

    @Test
    fun resolvePostVdPauseFocusTarget_prefersScreenOffAndBlocksAvmAndVehicleSettings() {
        assertTrue(
            resolvePostVdPauseFocusTarget(
                hasVisibleVirtualDisplays = true,
                hasActiveUnpausedVirtualDisplay = true,
                unfocusInVdModeEnabled = true,
                isScreenOffShowing = true,
                isAvmBlankShowing = false,
                hiddenForExternalApp = false,
                hasForeignAppOnDefaultDisplay = false,
                isHomeAliveAndVisible = true,
                isOverlayOpen = false,
                isImeVisible = false,
                isInteractiveSplitPickerVisible = false,
            ) == PostVdPauseFocusTarget.SCREEN_OFF_TASK,
        )
        assertTrue(
            resolvePostVdPauseFocusTarget(
                hasVisibleVirtualDisplays = true,
                hasActiveUnpausedVirtualDisplay = true,
                unfocusInVdModeEnabled = true,
                isScreenOffShowing = false,
                isAvmBlankShowing = true,
                hiddenForExternalApp = false,
                hasForeignAppOnDefaultDisplay = false,
                isHomeAliveAndVisible = true,
                isOverlayOpen = false,
                isImeVisible = false,
                isInteractiveSplitPickerVisible = false,
            ) == PostVdPauseFocusTarget.NONE,
        )
        assertTrue(
            resolvePostVdPauseFocusTarget(
                hasVisibleVirtualDisplays = false,
                hasActiveUnpausedVirtualDisplay = false,
                unfocusInVdModeEnabled = false,
                isScreenOffShowing = false,
                isAvmBlankShowing = false,
                hiddenForExternalApp = false,
                hasForeignAppOnDefaultDisplay = false,
                isHomeAliveAndVisible = true,
                isOverlayOpen = false,
                isImeVisible = false,
                isInteractiveSplitPickerVisible = false,
                isVehicleSettingsActivityOpen = true,
            ) == PostVdPauseFocusTarget.NONE,
        )
    }

    @Test
    fun resolvePostVdPauseFocusTarget_routesToActiveVdOrHomeDependingOnFocusModeAndOverlays() {
        assertTrue(
            resolvePostVdPauseFocusTarget(
                hasVisibleVirtualDisplays = true,
                hasActiveUnpausedVirtualDisplay = true,
                unfocusInVdModeEnabled = true,
                isScreenOffShowing = false,
                isAvmBlankShowing = false,
                hiddenForExternalApp = false,
                hasForeignAppOnDefaultDisplay = false,
                isHomeAliveAndVisible = true,
                isOverlayOpen = false,
                isImeVisible = false,
                isInteractiveSplitPickerVisible = false,
            ) == PostVdPauseFocusTarget.ACTIVE_VD,
        )
        assertTrue(
            resolvePostVdPauseFocusTarget(
                hasVisibleVirtualDisplays = true,
                hasActiveUnpausedVirtualDisplay = true,
                unfocusInVdModeEnabled = true,
                isScreenOffShowing = false,
                isAvmBlankShowing = false,
                hiddenForExternalApp = false,
                hasForeignAppOnDefaultDisplay = false,
                isHomeAliveAndVisible = true,
                isOverlayOpen = true,
                isImeVisible = false,
                isInteractiveSplitPickerVisible = false,
            ) == PostVdPauseFocusTarget.HOME_TASK,
        )
        assertTrue(
            resolvePostVdPauseFocusTarget(
                hasVisibleVirtualDisplays = true,
                hasActiveUnpausedVirtualDisplay = true,
                unfocusInVdModeEnabled = true,
                isScreenOffShowing = false,
                isAvmBlankShowing = false,
                hiddenForExternalApp = false,
                hasForeignAppOnDefaultDisplay = false,
                isHomeAliveAndVisible = true,
                isOverlayOpen = false,
                isImeVisible = true,
                isInteractiveSplitPickerVisible = false,
            ) == PostVdPauseFocusTarget.HOME_TASK,
        )
        assertTrue(
            resolvePostVdPauseFocusTarget(
                hasVisibleVirtualDisplays = true,
                hasActiveUnpausedVirtualDisplay = true,
                unfocusInVdModeEnabled = false,
                isScreenOffShowing = false,
                isAvmBlankShowing = false,
                hiddenForExternalApp = false,
                hasForeignAppOnDefaultDisplay = false,
                isHomeAliveAndVisible = true,
                isOverlayOpen = false,
                isImeVisible = false,
                isInteractiveSplitPickerVisible = false,
            ) == PostVdPauseFocusTarget.HOME_TASK,
        )
    }

    @Test
    fun resolvePostVdPauseFocusTarget_fallsBackToHomeWhenOnlyPausedVdExistsAndRespectsExternalApps() {
        assertTrue(
            resolvePostVdPauseFocusTarget(
                hasVisibleVirtualDisplays = true,
                hasActiveUnpausedVirtualDisplay = false,
                unfocusInVdModeEnabled = true,
                isScreenOffShowing = false,
                isAvmBlankShowing = false,
                hiddenForExternalApp = false,
                hasForeignAppOnDefaultDisplay = false,
                isHomeAliveAndVisible = true,
                isOverlayOpen = false,
                isImeVisible = false,
                isInteractiveSplitPickerVisible = false,
            ) == PostVdPauseFocusTarget.HOME_TASK,
        )
        assertTrue(
            resolvePostVdPauseFocusTarget(
                hasVisibleVirtualDisplays = false,
                hasActiveUnpausedVirtualDisplay = false,
                unfocusInVdModeEnabled = false,
                isScreenOffShowing = false,
                isAvmBlankShowing = false,
                hiddenForExternalApp = true,
                hasForeignAppOnDefaultDisplay = false,
                isHomeAliveAndVisible = true,
                isOverlayOpen = false,
                isImeVisible = false,
                isInteractiveSplitPickerVisible = false,
            ) == PostVdPauseFocusTarget.NONE,
        )
        assertTrue(
            resolvePostVdPauseFocusTarget(
                hasVisibleVirtualDisplays = false,
                hasActiveUnpausedVirtualDisplay = false,
                unfocusInVdModeEnabled = false,
                isScreenOffShowing = false,
                isAvmBlankShowing = false,
                hiddenForExternalApp = false,
                hasForeignAppOnDefaultDisplay = true,
                isHomeAliveAndVisible = true,
                isOverlayOpen = false,
                isImeVisible = false,
                isInteractiveSplitPickerVisible = false,
            ) == PostVdPauseFocusTarget.NONE,
        )
    }

    @Test
    fun shouldRestoreLauncherWindowOnFocusSync_preservesHiddenForExternalAppDuringImeEvents() {
        assertFalse(
            shouldRestoreLauncherWindowOnFocusSync(
                reason = "ime_shown",
                hiddenForExternalApp = true,
                isTrackedFullscreen = false,
                overlayOpen = false,
                splitPickerVisible = false,
            ),
        )
        assertFalse(
            shouldRestoreLauncherWindowOnFocusSync(
                reason = "ime_shown",
                hiddenForExternalApp = false,
                isTrackedFullscreen = true,
                overlayOpen = false,
                splitPickerVisible = false,
            ),
        )
        assertFalse(
            shouldRestoreLauncherWindowOnFocusSync(
                reason = "ime_hidden",
                hiddenForExternalApp = true,
                isTrackedFullscreen = false,
                overlayOpen = false,
                splitPickerVisible = false,
            ),
        )
        assertTrue(
            shouldRestoreLauncherWindowOnFocusSync(
                reason = "ime_shown",
                hiddenForExternalApp = true,
                isTrackedFullscreen = true,
                overlayOpen = true,
                splitPickerVisible = false,
            ),
        )
        assertTrue(
            shouldRestoreLauncherWindowOnFocusSync(
                reason = "ime_shown",
                hiddenForExternalApp = false,
                isTrackedFullscreen = false,
                overlayOpen = false,
                splitPickerVisible = false,
            ),
        )
        assertTrue(
            shouldRestoreLauncherWindowOnFocusSync(
                reason = "home_on_resume",
                hiddenForExternalApp = true,
                isTrackedFullscreen = true,
                overlayOpen = false,
                splitPickerVisible = false,
            ),
        )
    }
}
