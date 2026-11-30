package vad.dashing.tbox.ui.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import vad.dashing.dclwm.Protocol
import vad.dashing.dclwm.WindowTask

class LauncherVirtualDisplayPolicyTest {

    @Test
    fun uiStateVisibilityFlags_matchLayoutMode() {
        val hidden = VirtualDisplayUiState(mode = VirtualDisplayLayoutMode.HIDDEN)
        assertFalse(hidden.hasAnyVisible)
        assertFalse(hidden.isPrimaryVisible)
        assertFalse(hidden.isSecondaryVisible)

        val embedded = VirtualDisplayUiState(
            mode = VirtualDisplayLayoutMode.EMBEDDED,
            primaryPackage = "ru.yandex.yandexnavi",
        )
        assertTrue(embedded.hasAnyVisible)
        assertTrue(embedded.isPrimaryVisible)
        assertFalse(embedded.isSecondaryVisible)

        val fullWidth = VirtualDisplayUiState(
            mode = VirtualDisplayLayoutMode.FULL_WIDTH,
            primaryPackage = "ru.yandex.yandexnavi",
        )
        assertTrue(fullWidth.hasAnyVisible)
        assertTrue(fullWidth.isPrimaryVisible)
        assertFalse(fullWidth.isSecondaryVisible)

        val split = VirtualDisplayUiState(
            mode = VirtualDisplayLayoutMode.SPLIT,
            splitLeftRatio = 0.6f,
            primaryPackage = "ru.yandex.yandexnavi",
            secondaryPackage = "com.vk.vkvideo",
        )
        assertTrue(split.hasAnyVisible)
        assertTrue(split.isPrimaryVisible)
        assertTrue(split.isSecondaryVisible)
    }

    @Test
    fun normalizeVirtualDisplayDimension_clampsMinimumAndAlignsEven() {
        assertEquals(200, normalizeVirtualDisplayDimension(0))
        assertEquals(200, normalizeVirtualDisplayDimension(-50))
        assertEquals(200, normalizeVirtualDisplayDimension(199))
        assertEquals(200, normalizeVirtualDisplayDimension(200))
        assertEquals(200, normalizeVirtualDisplayDimension(201))
        assertEquals(1576, normalizeVirtualDisplayDimension(1577))
        assertEquals(1920, normalizeVirtualDisplayDimension(1920))
    }

    @Test
    fun avmRestore_returnsSameLayoutOnlyOverHiddenCurrentState() {
        val split = VirtualDisplayUiState(
            mode = VirtualDisplayLayoutMode.SPLIT,
            splitLeftRatio = 0.65f,
            primaryPackage = "ru.yandex.yandexnavi",
            secondaryPackage = "com.vk.vkvideo",
            revision = 4L,
        )

        val restored = resolveVirtualDisplayStateAfterAvm(
            savedState = split,
            currentState = split.copy(mode = VirtualDisplayLayoutMode.HIDDEN),
            revision = 9L,
        )

        assertEquals(VirtualDisplayLayoutMode.SPLIT, restored?.mode)
        assertEquals(0.65f, restored?.splitLeftRatio)
        assertEquals("ru.yandex.yandexnavi", restored?.primaryPackage)
        assertEquals("com.vk.vkvideo", restored?.secondaryPackage)
        assertEquals(9L, restored?.revision)

        assertNull(
            resolveVirtualDisplayStateAfterAvm(
                savedState = null,
                currentState = VirtualDisplayUiState(),
                revision = 10L,
            ),
        )
        assertNull(
            resolveVirtualDisplayStateAfterAvm(
                savedState = split,
                currentState = VirtualDisplayUiState(
                    mode = VirtualDisplayLayoutMode.EMBEDDED,
                    primaryPackage = "com.example.newapp",
                ),
                revision = 11L,
            ),
        )
    }

    @Test
    fun scaleVirtualDisplayDimension_matchesFourResolutionSteps() {
        assertEquals(1920, scaleVirtualDisplayDimension(1920, 100))
        assertEquals(1600, scaleVirtualDisplayDimension(1920, 83))
        assertEquals(1280, scaleVirtualDisplayDimension(1920, 67))
        assertEquals(960, scaleVirtualDisplayDimension(1920, 50))

        assertEquals(1080, scaleVirtualDisplayDimension(1080, 100))
        assertEquals(900, scaleVirtualDisplayDimension(1080, 83))
        assertEquals(720, scaleVirtualDisplayDimension(1080, 67))
        assertEquals(540, scaleVirtualDisplayDimension(1080, 50))

        assertEquals(948, scaleVirtualDisplayDimension(949, 100))
        assertEquals(790, scaleVirtualDisplayDimension(949, 83))
        assertEquals(632, scaleVirtualDisplayDimension(949, 67))
        assertEquals(474, scaleVirtualDisplayDimension(949, 50))
    }

    @Test
    fun scaleVirtualDisplayDensity_matchesResolutionAndKeepsMinimum() {
        assertEquals(320, scaleVirtualDisplayDensity(320, 100))
        assertEquals(266, scaleVirtualDisplayDensity(320, 83))
        assertEquals(213, scaleVirtualDisplayDensity(320, 67))
        assertEquals(160, scaleVirtualDisplayDensity(320, 50))
        assertEquals(120, scaleVirtualDisplayDensity(160, 50))
    }

    @Test
    fun experimentalVirtualDisplayResolution_normalizesLegacyValues() {
        assertEquals(listOf(50, 67, 83, 100), EXPERIMENTAL_VIRTUAL_DISPLAY_RESOLUTION_PERCENTS)
        assertEquals(50, normalizeExperimentalVirtualDisplayResolutionPercent(25))
        assertEquals(50, normalizeExperimentalVirtualDisplayResolutionPercent(75))
        assertEquals(50, normalizeExperimentalVirtualDisplayResolutionPercent(50))
        assertEquals(67, normalizeExperimentalVirtualDisplayResolutionPercent(67))
        assertEquals(83, normalizeExperimentalVirtualDisplayResolutionPercent(83))
        assertEquals(100, normalizeExperimentalVirtualDisplayResolutionPercent(100))
        assertEquals(100, normalizeExperimentalVirtualDisplayResolutionPercent(10))
    }

    @Test
    fun scaleVirtualDisplayDimension_unknownPercentKeepsOriginalSize() {
        assertEquals(1576, scaleVirtualDisplayDimension(1577, 10))
        assertEquals(200, scaleVirtualDisplayDimension(100, 50))
    }

    @Test
    fun dclwmProtocolAndWindowTask_supportVirtualDisplayIds() {
        assertEquals(7, Protocol.VERSION)

        val defaultTask = WindowTask(
            1, 2, "com.example.a", "Main", "fullscreen",
            0, 0, 1920, 1080, 0, 0, 1920, 1080, true,
        )
        assertEquals(0, defaultTask.displayId)

        val vdTask = WindowTask(
            3, 4, "com.example.b", "Main", "fullscreen",
            0, 0, 1400, 900, 0, 0, 1400, 900, true, 7,
        )
        assertEquals(7, vdTask.displayId)
    }
}
