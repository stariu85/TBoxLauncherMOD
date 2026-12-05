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
}
