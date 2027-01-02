package vad.dashing.tbox.camd

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CamdCameraWidgetControllerTest {

    @Test
    fun sanitizeCamdPresetForFileNameCleansSpecialCharactersAndDefaultsToFront() {
        assertEquals("front", sanitizeCamdPresetForFileName(""))
        assertEquals("front", sanitizeCamdPresetForFileName("   "))
        assertEquals("dcl_rear_cam", sanitizeCamdPresetForFileName("  DCL Rear-Cam! "))
        assertEquals("8", sanitizeCamdPresetForFileName("8"))
    }

    @Test
    fun buildCamdWidgetPhotoFileNameUsesExpectedPrefixAndExtension() {
        val fileName = buildCamdWidgetPhotoFileName("dcl_front", 1_700_000_000_000L)
        assertTrue(fileName.startsWith("dcl_cam_dcl_front_"))
        assertTrue(fileName.endsWith(".jpg"))
    }

    @Test
    fun resolveCamdWidgetOpenCommandHandlesEmptyNumericAndNamedPresets() {
        val bounds = CamdWindowBounds(x = 0.1f, y = 0.2f, w = 0.5f, h = 0.4f)
        val presets = listOf(
            CamdPreset(cameraId = 8, name = "dcl_front", isBuiltin = false),
            CamdPreset(cameraId = 9, name = "dcl_rear", isBuiltin = false),
        )

        val defaultCmd = resolveCamdWidgetOpenCommand("", bounds, presets)
        assertEquals(CamdCameraRepository.CAMERA_ID_FRONT, defaultCmd.resolvedCameraId)
        assertEquals("OPEN 8 0.1000 0.2000 0.5000 0.4000", defaultCmd.command)

        val numericCmd = resolveCamdWidgetOpenCommand("9", bounds, presets)
        assertEquals(9, numericCmd.resolvedCameraId)
        assertEquals("OPEN 9 0.1000 0.2000 0.5000 0.4000", numericCmd.command)

        val namedCmd = resolveCamdWidgetOpenCommand("dcl_rear", bounds, presets)
        assertEquals(9, namedCmd.resolvedCameraId)
        assertEquals("OPEN preset=dcl_rear 0.1000 0.2000 0.5000 0.4000", namedCmd.command)

        val unknownPresetCmd = resolveCamdWidgetOpenCommand("custom_view", bounds, presets)
        assertNull(unknownPresetCmd.resolvedCameraId)
        assertEquals("OPEN preset=custom_view 0.1000 0.2000 0.5000 0.4000", unknownPresetCmd.command)
    }

    @Test
    fun computeCenteredFillCropCropsLargerAxisAndCentersFrame() {
        val frameAspect = 16f / 9f

        // Matching aspect -> full frame
        val matching = computeCenteredFillCrop(frameAspect, 1280f, 720f)
        assertTrue(isFullFrameCrop(matching))

        // Wider widget (3:1) -> fill width (cw = 1), crop top & bottom evenly
        val wider = computeCenteredFillCrop(frameAspect, 600f, 200f)
        assertEquals(1f, wider.cw, 0.001f)
        assertEquals(0f, wider.cx, 0.001f)
        assertEquals(frameAspect / 3f, wider.ch, 0.001f)
        assertEquals((1f - wider.ch) / 2f, wider.cy, 0.001f)
        assertFalse(isFullFrameCrop(wider))

        // Taller/square widget (1:1) -> fill height (ch = 1), crop left & right evenly
        val square = computeCenteredFillCrop(frameAspect, 300f, 300f)
        assertEquals(1f, square.ch, 0.001f)
        assertEquals(0f, square.cy, 0.001f)
        assertEquals(1f / frameAspect, square.cw, 0.001f)
        assertEquals((1f - square.cw) / 2f, square.cx, 0.001f)
        assertFalse(isFullFrameCrop(square))

        // Raw camera OPEN command includes centered crop=; preset command never mixes preset= with crop=
        val bounds = CamdWindowBounds(x = 0.1f, y = 0.2f, w = 0.3f, h = 0.3f)
        val presets = listOf(CamdPreset(cameraId = 8, name = "dcl_front", isBuiltin = false))
        val rawSquareCmd = resolveCamdWidgetOpenCommand(
            presetOrId = "8",
            bounds = bounds,
            availablePresets = presets,
            targetWidthPx = 300f,
            targetHeightPx = 300f,
            frameAspect = frameAspect,
        )
        assertEquals(
            "OPEN 8 0.1000 0.2000 0.3000 0.3000 crop=0.2188,0.0000,0.5625,1.0000",
            rawSquareCmd.command,
        )
        val presetSquareCmd = resolveCamdWidgetOpenCommand(
            presetOrId = "dcl_front",
            bounds = bounds,
            availablePresets = presets,
            targetWidthPx = 300f,
            targetHeightPx = 300f,
            frameAspect = frameAspect,
        )
        assertEquals(
            "OPEN preset=dcl_front 0.1000 0.2000 0.3000 0.3000",
            presetSquareCmd.command,
        )
    }

    @Test
    fun videoDurationClampingAndInfiniteDetectionWorkCorrectly() {
        assertEquals(1, clampCamdWidgetVideoDurationMinutes(0))
        assertEquals(1, clampCamdWidgetVideoDurationMinutes(-10))
        assertEquals(5, clampCamdWidgetVideoDurationMinutes(5))
        assertEquals(30, clampCamdWidgetVideoDurationMinutes(30))
        assertEquals(31, clampCamdWidgetVideoDurationMinutes(31))
        assertEquals(31, clampCamdWidgetVideoDurationMinutes(120))

        assertFalse(isCamdWidgetVideoDurationInfinite(1))
        assertFalse(isCamdWidgetVideoDurationInfinite(30))
        assertTrue(isCamdWidgetVideoDurationInfinite(31))
        assertTrue(isCamdWidgetVideoDurationInfinite(99))
    }

    @Test
    fun shouldStopWidgetVideoForStockAvmSettingsMatchesAvmRules() {
        assertTrue(shouldStopWidgetVideoForStockAvmSettings(isAvmActive = true, autoAvmEnabled = false, autoAvmHoldOff = null))
        assertTrue(shouldStopWidgetVideoForStockAvmSettings(isAvmActive = false, autoAvmEnabled = true, autoAvmHoldOff = false))
        assertFalse(shouldStopWidgetVideoForStockAvmSettings(isAvmActive = false, autoAvmEnabled = true, autoAvmHoldOff = true))
        assertFalse(shouldStopWidgetVideoForStockAvmSettings(isAvmActive = false, autoAvmEnabled = true, autoAvmHoldOff = null))
        assertFalse(shouldStopWidgetVideoForStockAvmSettings(isAvmActive = false, autoAvmEnabled = false, autoAvmHoldOff = false))
    }

    @Test
    fun selectFilesToDeleteForRetentionKeepsLatestTwenty() {
        val underLimit = (1..20).map { i ->
            CamdMediaEntry(id = "$i", name = "file_$i.jpg", lastModifiedMs = i.toLong())
        }
        assertTrue(selectFilesToDeleteForRetention(underLimit).isEmpty())

        val overLimit = (1..25).map { i ->
            CamdMediaEntry(id = "$i", name = "file_%02d.jpg".format(i), lastModifiedMs = i.toLong())
        }
        val toDelete = selectFilesToDeleteForRetention(overLimit)
        assertEquals(5, toDelete.size)
        assertEquals(listOf("5", "4", "3", "2", "1"), toDelete.map { it.id })
    }

    @Test
    fun shouldShowCamdWidgetVideoRequiresAllConditionsAndHidesWhenAvmActive() {
        assertTrue(
            shouldShowCamdWidgetVideo(
                isInstalled = true,
                isAvmActive = false,
                isDesktopCamerasOpen = false,
                isReverseCamerasOpen = false,
                hasTurnSignalCamera = false,
                isPageActive = true,
                isLifecycleResumed = true,
            ),
        )
        assertFalse(
            shouldShowCamdWidgetVideo(
                isInstalled = true,
                isAvmActive = true,
                isDesktopCamerasOpen = false,
                isReverseCamerasOpen = false,
                hasTurnSignalCamera = false,
                isPageActive = true,
                isLifecycleResumed = true,
            ),
        )
        assertFalse(
            shouldShowCamdWidgetVideo(
                isInstalled = false,
                isAvmActive = false,
                isDesktopCamerasOpen = false,
                isReverseCamerasOpen = false,
                hasTurnSignalCamera = false,
                isPageActive = true,
                isLifecycleResumed = true,
            ),
        )
        assertFalse(
            shouldShowCamdWidgetVideo(
                isInstalled = true,
                isAvmActive = false,
                isDesktopCamerasOpen = true,
                isReverseCamerasOpen = false,
                hasTurnSignalCamera = false,
                isPageActive = true,
                isLifecycleResumed = true,
            ),
        )
        assertFalse(
            shouldShowCamdWidgetVideo(
                isInstalled = true,
                isAvmActive = false,
                isDesktopCamerasOpen = false,
                isReverseCamerasOpen = true,
                hasTurnSignalCamera = false,
                isPageActive = true,
                isLifecycleResumed = true,
            ),
        )
        assertFalse(
            shouldShowCamdWidgetVideo(
                isInstalled = true,
                isAvmActive = false,
                isDesktopCamerasOpen = false,
                isReverseCamerasOpen = false,
                hasTurnSignalCamera = true,
                isPageActive = true,
                isLifecycleResumed = true,
            ),
        )
        assertFalse(
            shouldShowCamdWidgetVideo(
                isInstalled = true,
                isAvmActive = false,
                isDesktopCamerasOpen = false,
                isReverseCamerasOpen = false,
                hasTurnSignalCamera = false,
                isPageActive = false,
                isLifecycleResumed = true,
            ),
        )
        assertFalse(
            shouldShowCamdWidgetVideo(
                isInstalled = true,
                isAvmActive = false,
                isDesktopCamerasOpen = false,
                isReverseCamerasOpen = false,
                hasTurnSignalCamera = false,
                isPageActive = true,
                isLifecycleResumed = false,
            ),
        )
    }
}
