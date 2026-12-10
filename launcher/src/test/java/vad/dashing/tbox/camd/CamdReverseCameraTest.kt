package vad.dashing.tbox.camd

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CamdReverseCameraTest {

    @Test
    fun resolveReverseCameraLayout_selectsRearOnlyOverAll360WhenReverseTriggered() {
        assertEquals(
            CamdCameraRepository.ReverseCameraLayout.REAR_ONLY,
            CamdCameraRepository.resolveReverseCameraLayout(
                reverseCamerasTriggered = true,
                pdcCamerasTriggered = false,
                reverseRearOnlyEnabled = true,
            ),
        )
        // PDC alert while reversing must keep single rear camera when rear-only mode is selected
        assertEquals(
            CamdCameraRepository.ReverseCameraLayout.REAR_ONLY,
            CamdCameraRepository.resolveReverseCameraLayout(
                reverseCamerasTriggered = true,
                pdcCamerasTriggered = true,
                reverseRearOnlyEnabled = true,
            ),
        )
        // After reverse turns off, lingering PDC obstacle switches layout to 4-camera 360
        assertEquals(
            CamdCameraRepository.ReverseCameraLayout.ALL_360,
            CamdCameraRepository.resolveReverseCameraLayout(
                reverseCamerasTriggered = false,
                pdcCamerasTriggered = true,
                reverseRearOnlyEnabled = true,
            ),
        )
        // Classic 4-camera 360 mode on R
        assertEquals(
            CamdCameraRepository.ReverseCameraLayout.ALL_360,
            CamdCameraRepository.resolveReverseCameraLayout(
                reverseCamerasTriggered = true,
                pdcCamerasTriggered = false,
                reverseRearOnlyEnabled = false,
            ),
        )
        assertEquals(
            CamdCameraRepository.ReverseCameraLayout.NONE,
            CamdCameraRepository.resolveReverseCameraLayout(
                reverseCamerasTriggered = false,
                pdcCamerasTriggered = false,
                reverseRearOnlyEnabled = true,
            ),
        )
    }

    @Test
    fun resolveReverseCamerasTarget_activatesInRAndClosesInPOrHighSpeedD() {
        assertTrue(
            CamdCameraRepository.resolveReverseCamerasTarget(
                currentTriggered = false,
                activeGear = 'R',
                speed = 0f,
                enabled = true,
            ),
        )
        assertTrue(
            CamdCameraRepository.resolveReverseCamerasTarget(
                currentTriggered = true,
                activeGear = 'D',
                speed = 10f,
                enabled = true,
            ),
        )
        assertFalse(
            CamdCameraRepository.resolveReverseCamerasTarget(
                currentTriggered = true,
                activeGear = 'D',
                speed = 15f,
                enabled = true,
            ),
        )
        assertFalse(
            CamdCameraRepository.resolveReverseCamerasTarget(
                currentTriggered = true,
                activeGear = 'P',
                speed = 0f,
                enabled = true,
            ),
        )
        assertFalse(
            CamdCameraRepository.resolveReverseCamerasTarget(
                currentTriggered = true,
                activeGear = 'R',
                speed = 0f,
                enabled = false,
            ),
        )
    }

    @Test
    fun resolveRearOnlyReverseCommandPlan_usesWidgetPresetAndFullWidthBetweenPanelsBounds() {
        // Full width (0..1920), between top (51) and bottom (998) panels on 1920x1080 display:
        // x=0.0000, y=51/1080=0.0472, w=1.0000, h=947/1080=0.8769
        val connectedWithRearPreset = listOf(
            CamdPreset(
                cameraId = CamdCameraRepository.CAMERA_ID_REAR,
                name = "dcl_rear",
                isBuiltin = true,
            ),
        )

        val namedConnectedPlan = CamdCameraRepository.resolveRearOnlyReverseCommandPlan(
            presetName = "dcl_rear",
            connectedPresets = connectedWithRearPreset,
            leftEdge = 0f,
            topEdge = 51f,
            rightEdge = 1920f,
            bottomEdge = 998f,
            dispW = 1920f,
            dispH = 1080f,
        )
        assertEquals("OPEN preset=dcl_rear 0.0000 0.0472 1.0000 0.8769", namedConnectedPlan.primaryCmd)
        assertEquals("OPEN 9 0.0000 0.0472 1.0000 0.8769", namedConnectedPlan.fallbackCmd)

        // When presets haven't loaded yet (connectedPresets == null), still try named preset with fallback
        val namedPendingPlan = CamdCameraRepository.resolveRearOnlyReverseCommandPlan(
            presetName = " dcl_rear ",
            connectedPresets = null,
            leftEdge = 0f,
            topEdge = 51f,
            rightEdge = 1920f,
            bottomEdge = 998f,
            dispW = 1920f,
            dispH = 1080f,
        )
        assertEquals("OPEN preset=dcl_rear 0.0000 0.0472 1.0000 0.8769", namedPendingPlan.primaryCmd)
        assertEquals("OPEN 9 0.0000 0.0472 1.0000 0.8769", namedPendingPlan.fallbackCmd)

        // Missing named preset in connected list falls back immediately to CAMERA_ID_REAR (9)
        val missingNamedPlan = CamdCameraRepository.resolveRearOnlyReverseCommandPlan(
            presetName = "unknown_preset",
            connectedPresets = connectedWithRearPreset,
            leftEdge = 0f,
            topEdge = 51f,
            rightEdge = 1920f,
            bottomEdge = 998f,
            dispW = 1920f,
            dispH = 1080f,
        )
        assertEquals("OPEN 9 0.0000 0.0472 1.0000 0.8769", missingNamedPlan.primaryCmd)
        assertNull(missingNamedPlan.fallbackCmd)

        // Numeric preset (e.g. stock calibrated rear camera 42) uses numeric OPEN id
        val numericPlan = CamdCameraRepository.resolveRearOnlyReverseCommandPlan(
            presetName = "42",
            connectedPresets = connectedWithRearPreset,
            leftEdge = 0f,
            topEdge = 51f,
            rightEdge = 1920f,
            bottomEdge = 998f,
            dispW = 1920f,
            dispH = 1080f,
        )
        assertEquals("OPEN 42 0.0000 0.0472 1.0000 0.8769", numericPlan.primaryCmd)
        assertNull(numericPlan.fallbackCmd)

        // Blank preset ("Default full frame") uses CAMERA_ID_REAR (9)
        val blankPlan = CamdCameraRepository.resolveRearOnlyReverseCommandPlan(
            presetName = "",
            connectedPresets = connectedWithRearPreset,
            leftEdge = 0f,
            topEdge = 51f,
            rightEdge = 1920f,
            bottomEdge = 998f,
            dispW = 1920f,
            dispH = 1080f,
        )
        assertEquals("OPEN 9 0.0000 0.0472 1.0000 0.8769", blankPlan.primaryCmd)
        assertNull(blankPlan.fallbackCmd)
    }
}
