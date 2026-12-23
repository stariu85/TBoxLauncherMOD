package vad.dashing.tbox.ui.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LauncherBrightScreenOnCameraAutomationTest {

    @Test
    fun autoBrightnessIsDisabledAndRearFogEnabledOnCameraOnAndRestoredOnCameraOff() {
        val machine = BrightScreenOnCameraStateMachine()

        val boost = machine.onTriggerChanged(
            cameraActive = true,
            readAutoBrightness = { true },
            readBrightnessLevel = { 4 },
        )
        assertEquals(
            BrightScreenTransition(
                brightness = BrightScreenAction.BoostToMax(disableAuto = true),
                rearFogOn = true,
            ),
            boost,
        )
        assertTrue(machine.isSessionActive)
        assertTrue(machine.hasSavedSnapshot)

        // Repeated true emissions do not overwrite the saved snapshot or re-send rear fog command.
        val repeated = machine.onTriggerChanged(
            cameraActive = true,
            readAutoBrightness = { false },
            readBrightnessLevel = { HeadUnitBrightnessDomain.UI_MAX },
        )
        assertEquals(BrightScreenTransition(BrightScreenAction.None, rearFogOn = null), repeated)

        val restore = machine.onTriggerChanged(
            cameraActive = false,
            readAutoBrightness = { false },
            readBrightnessLevel = { HeadUnitBrightnessDomain.UI_MAX },
        )
        assertEquals(
            BrightScreenTransition(
                brightness = BrightScreenAction.Restore(SavedBrightnessSnapshot.Auto),
                rearFogOn = false,
            ),
            restore,
        )
        assertFalse(machine.isSessionActive)
        assertFalse(machine.hasSavedSnapshot)
    }

    @Test
    fun manualBrightnessLevelIsSavedAndRestoredWithRearFogOnCameraOff() {
        val machine = BrightScreenOnCameraStateMachine()

        val boost = machine.onTriggerChanged(
            cameraActive = true,
            readAutoBrightness = { false },
            readBrightnessLevel = { 3 },
        )
        assertEquals(
            BrightScreenTransition(
                brightness = BrightScreenAction.BoostToMax(disableAuto = false),
                rearFogOn = true,
            ),
            boost,
        )

        val restore = machine.onTriggerChanged(
            cameraActive = false,
            readAutoBrightness = { false },
            readBrightnessLevel = { HeadUnitBrightnessDomain.UI_MAX },
        )
        assertEquals(
            BrightScreenTransition(
                brightness = BrightScreenAction.Restore(SavedBrightnessSnapshot.Manual(3)),
                rearFogOn = false,
            ),
            restore,
        )
    }

    @Test
    fun manualMaxBrightnessStillTogglesRearFogOnAndOff() {
        val machine = BrightScreenOnCameraStateMachine()

        val boost = machine.onTriggerChanged(
            cameraActive = true,
            readAutoBrightness = { false },
            readBrightnessLevel = { HeadUnitBrightnessDomain.UI_MAX },
        )
        assertEquals(
            BrightScreenTransition(brightness = BrightScreenAction.None, rearFogOn = true),
            boost,
        )
        assertTrue(machine.isSessionActive)
        assertFalse(machine.hasSavedSnapshot)

        val restore = machine.onTriggerChanged(
            cameraActive = false,
            readAutoBrightness = { false },
            readBrightnessLevel = { HeadUnitBrightnessDomain.UI_MAX },
        )
        assertEquals(
            BrightScreenTransition(brightness = BrightScreenAction.None, rearFogOn = false),
            restore,
        )
        assertFalse(machine.isSessionActive)
    }

    @Test
    fun unavailableBrightnessWriteStillTogglesRearFogOnAndOff() {
        val machine = BrightScreenOnCameraStateMachine()
        var brightnessReadCount = 0

        val enter = machine.onTriggerChanged(
            cameraActive = true,
            canWriteBrightness = false,
            readAutoBrightness = {
                brightnessReadCount++
                true
            },
            readBrightnessLevel = {
                brightnessReadCount++
                3
            },
        )
        assertEquals(
            BrightScreenTransition(brightness = BrightScreenAction.None, rearFogOn = true),
            enter,
        )
        assertEquals(0, brightnessReadCount)
        assertTrue(machine.isSessionActive)
        assertFalse(machine.hasSavedSnapshot)

        val exit = machine.onTriggerChanged(
            cameraActive = false,
            readAutoBrightness = { false },
            readBrightnessLevel = { 3 },
        )
        assertEquals(
            BrightScreenTransition(brightness = BrightScreenAction.None, rearFogOn = false),
            exit,
        )
        assertFalse(machine.isSessionActive)
    }

    @Test
    fun unknownAutoBrightnessFallsBackToManualLevel() {
        val machine = BrightScreenOnCameraStateMachine()

        val boost = machine.onTriggerChanged(
            cameraActive = true,
            readAutoBrightness = { null },
            readBrightnessLevel = { 6 },
        )
        assertEquals(
            BrightScreenTransition(
                brightness = BrightScreenAction.BoostToMax(disableAuto = false),
                rearFogOn = true,
            ),
            boost,
        )

        val restore = machine.onTriggerChanged(
            cameraActive = false,
            readAutoBrightness = { null },
            readBrightnessLevel = { HeadUnitBrightnessDomain.UI_MAX },
        )
        assertEquals(
            BrightScreenTransition(
                brightness = BrightScreenAction.Restore(SavedBrightnessSnapshot.Manual(6)),
                rearFogOn = false,
            ),
            restore,
        )
    }

    @Test
    fun disableWhileActiveRestoresSnapshotTurnsOffRearFogAndClearsSession() {
        val machine = BrightScreenOnCameraStateMachine()

        machine.onTriggerChanged(
            cameraActive = true,
            readAutoBrightness = { true },
            readBrightnessLevel = { 5 },
        )
        val restore = machine.resetForDisable()
        assertEquals(
            BrightScreenTransition(
                brightness = BrightScreenAction.Restore(SavedBrightnessSnapshot.Auto),
                rearFogOn = false,
            ),
            restore,
        )
        assertFalse(machine.isSessionActive)
        assertFalse(machine.hasSavedSnapshot)

        val secondReset = machine.resetForDisable()
        assertEquals(BrightScreenAction.None, secondReset.brightness)
        assertNull(secondReset.rearFogOn)
    }

    @Test
    fun brightnessApplyFailureClearsSnapshotButKeepsSessionForRearFogOff() {
        val machine = BrightScreenOnCameraStateMachine()

        assertEquals(
            BrightScreenTransition(
                brightness = BrightScreenAction.BoostToMax(disableAuto = false),
                rearFogOn = true,
            ),
            machine.onTriggerChanged(
                cameraActive = true,
                readAutoBrightness = { false },
                readBrightnessLevel = { 2 },
            ),
        )
        machine.clearBrightnessSnapshotOnApplyFailure()
        assertTrue(machine.isSessionActive)
        assertFalse(machine.hasSavedSnapshot)
        assertEquals(
            BrightScreenTransition(
                brightness = BrightScreenAction.None,
                rearFogOn = false,
            ),
            machine.onTriggerChanged(
                cameraActive = false,
                readAutoBrightness = { false },
                readBrightnessLevel = { 2 },
            ),
        )
        assertFalse(machine.isSessionActive)
    }
}
