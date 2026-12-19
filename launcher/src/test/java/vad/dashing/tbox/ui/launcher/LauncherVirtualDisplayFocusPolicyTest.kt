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
}
