package vad.dashing.tbox.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import vad.dashing.tbox.ui.launcher.LauncherAppLaunchMode
import vad.dashing.tbox.ui.launcher.VirtualDisplayLayoutMode
import vad.dashing.tbox.ui.launcher.VirtualDisplayUiState

class DclVirtualDisplayApiPolicyTest {

    private val splitState = VirtualDisplayUiState(
        mode = VirtualDisplayLayoutMode.SPLIT,
        splitLeftRatio = 0.36f,
        primaryPackage = "ru.yandex.yandexnavi",
        secondaryPackage = "vad.dashing.tbox",
    )

    @Test
    fun splitState_exposesBothPackagesAndRatio() {
        val state = resolveDclVirtualDisplayApiState(
            virtualDisplayModeEffective = true,
            state = splitState,
        )

        assertTrue(state.splitVisible)
        assertEquals("ru.yandex.yandexnavi", state.leftPackage)
        assertEquals("vad.dashing.tbox", state.rightPackage)
        assertEquals(0.36f, state.splitRatio, 0.0f)
    }

    @Test
    fun splitState_requiresEffectiveVirtualDisplayModeAndBothPackages() {
        assertFalse(
            resolveDclVirtualDisplayApiState(
                virtualDisplayModeEffective = false,
                state = splitState,
            ).splitVisible,
        )
        assertFalse(
            resolveDclVirtualDisplayApiState(
                virtualDisplayModeEffective = true,
                state = splitState.copy(secondaryPackage = null),
            ).splitVisible,
        )
        assertFalse(
            resolveDclVirtualDisplayApiState(
                virtualDisplayModeEffective = true,
                state = splitState.copy(mode = VirtualDisplayLayoutMode.EMBEDDED),
            ).splitVisible,
        )
    }

    @Test
    fun embeddedLaunch_preservesSplitForEitherParticipant() {
        val state = resolveDclVirtualDisplayApiState(
            virtualDisplayModeEffective = true,
            state = splitState,
        )

        assertTrue(
            shouldPreserveVirtualDisplaySplit(
                packageName = "ru.yandex.yandexnavi",
                launchMode = LauncherAppLaunchMode.EMBEDDED,
                state = state,
            ),
        )
        assertTrue(
            shouldPreserveVirtualDisplaySplit(
                packageName = "vad.dashing.tbox",
                launchMode = LauncherAppLaunchMode.EMBEDDED,
                state = state,
            ),
        )
    }

    @Test
    fun explicitModeChangeOrAnotherPackage_doesNotPreserveSplit() {
        val state = resolveDclVirtualDisplayApiState(
            virtualDisplayModeEffective = true,
            state = splitState,
        )

        assertFalse(
            shouldPreserveVirtualDisplaySplit(
                packageName = "vad.dashing.tbox",
                launchMode = LauncherAppLaunchMode.FULL_WIDTH,
                state = state,
            ),
        )
        assertFalse(
            shouldPreserveVirtualDisplaySplit(
                packageName = "vad.dashing.tbox",
                launchMode = LauncherAppLaunchMode.FULLSCREEN,
                state = state,
            ),
        )
        assertFalse(
            shouldPreserveVirtualDisplaySplit(
                packageName = "com.example.other",
                launchMode = LauncherAppLaunchMode.EMBEDDED,
                state = state,
            ),
        )
        assertFalse(
            shouldPreserveVirtualDisplaySplit(
                packageName = "vad.dashing.tbox",
                launchMode = LauncherAppLaunchMode.EMBEDDED,
                state = DclVirtualDisplayApiState.INACTIVE,
            ),
        )
    }

    @Test
    fun embeddedLaunch_preservesActiveFullWidthForSamePackageInVdAndFreeformModes() {
        val fullWidthVdState = VirtualDisplayUiState(
            mode = VirtualDisplayLayoutMode.FULL_WIDTH,
            primaryPackage = "vad.dashing.tbox",
        )

        assertTrue(
            shouldPreserveActiveFullWidth(
                packageName = "vad.dashing.tbox",
                launchMode = LauncherAppLaunchMode.EMBEDDED,
                virtualDisplayModeEffective = true,
                vdState = fullWidthVdState,
            ),
        )
        assertFalse(
            shouldPreserveActiveFullWidth(
                packageName = "vad.dashing.tbox",
                launchMode = LauncherAppLaunchMode.FULL_WIDTH,
                virtualDisplayModeEffective = true,
                vdState = fullWidthVdState,
            ),
        )
        assertFalse(
            shouldPreserveActiveFullWidth(
                packageName = "vad.dashing.tbox",
                launchMode = LauncherAppLaunchMode.FULLSCREEN,
                virtualDisplayModeEffective = true,
                vdState = fullWidthVdState,
            ),
        )
        assertFalse(
            shouldPreserveActiveFullWidth(
                packageName = "com.example.other",
                launchMode = LauncherAppLaunchMode.EMBEDDED,
                virtualDisplayModeEffective = true,
                vdState = fullWidthVdState,
            ),
        )
        assertFalse(
            shouldPreserveActiveFullWidth(
                packageName = "vad.dashing.tbox",
                launchMode = LauncherAppLaunchMode.EMBEDDED,
                virtualDisplayModeEffective = true,
                vdState = VirtualDisplayUiState(mode = VirtualDisplayLayoutMode.EMBEDDED, primaryPackage = "vad.dashing.tbox"),
            ),
        )
        assertTrue(
            shouldPreserveActiveFullWidth(
                packageName = "com.android.settings",
                launchMode = LauncherAppLaunchMode.EMBEDDED,
                virtualDisplayModeEffective = false,
                vdState = VirtualDisplayUiState(),
                activeAppPackage = "com.android.settings",
                activeLaunchMode = LauncherAppLaunchMode.FULL_WIDTH,
            ),
        )
        assertFalse(
            shouldPreserveActiveFullWidth(
                packageName = "com.android.settings",
                launchMode = LauncherAppLaunchMode.EMBEDDED,
                virtualDisplayModeEffective = false,
                vdState = VirtualDisplayUiState(),
                activeAppPackage = "com.android.settings",
                activeLaunchMode = LauncherAppLaunchMode.EMBEDDED,
            ),
        )
    }

    @Test
    fun resolveEffectiveApiLaunchMode_preservesConfiguredFullWidthOverAppAreaRequest() {
        assertEquals(
            LauncherAppLaunchMode.FULL_WIDTH,
            resolveEffectiveApiLaunchMode(
                requestedMode = LauncherAppLaunchMode.EMBEDDED,
                configuredMode = LauncherAppLaunchMode.FULL_WIDTH,
            ),
        )
        assertEquals(
            LauncherAppLaunchMode.FULLSCREEN,
            resolveEffectiveApiLaunchMode(
                requestedMode = LauncherAppLaunchMode.FULLSCREEN,
                configuredMode = LauncherAppLaunchMode.FULL_WIDTH,
            ),
        )
        assertEquals(
            LauncherAppLaunchMode.EMBEDDED,
            resolveEffectiveApiLaunchMode(
                requestedMode = LauncherAppLaunchMode.EMBEDDED,
                configuredMode = LauncherAppLaunchMode.EMBEDDED,
            ),
        )
    }

    @Test
    fun resolveEffectiveApiLaunchMode_usesConfiguredFreeWindowForAppAreaRequest() {
        assertEquals(
            LauncherAppLaunchMode.FREE_WINDOW,
            resolveEffectiveApiLaunchMode(
                requestedMode = LauncherAppLaunchMode.EMBEDDED,
                configuredMode = LauncherAppLaunchMode.FREE_WINDOW,
            ),
        )
        assertEquals(
            LauncherAppLaunchMode.FULL_WIDTH,
            resolveEffectiveApiLaunchMode(
                requestedMode = LauncherAppLaunchMode.FULL_WIDTH,
                configuredMode = LauncherAppLaunchMode.FREE_WINDOW,
            ),
        )
    }
}
