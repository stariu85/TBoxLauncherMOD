package vad.dashing.tbox.ui.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LauncherBrightScreenOnCameraAutomationTest {

    @Test
    fun autoBrightnessIsDisabledOnCameraOnAndRestoredOnCameraOff() {
        val machine = BrightScreenOnCameraStateMachine()

        val boost = machine.onTriggerChanged(
            cameraActive = true,
            readAutoBrightness = { true },
            readBrightnessLevel = { 4 },
        )
        assertEquals(BrightScreenAction.BoostToMax(disableAuto = true), boost)
        assertTrue(machine.isSessionActive)
        assertTrue(machine.hasSavedSnapshot)

        // Repeated true emissions do not overwrite the saved snapshot.
        val repeated = machine.onTriggerChanged(
            cameraActive = true,
            readAutoBrightness = { false },
            readBrightnessLevel = { HeadUnitBrightnessDomain.UI_MAX },
        )
        assertEquals(BrightScreenAction.None, repeated)

        val restore = machine.onTriggerChanged(
            cameraActive = false,
            readAutoBrightness = { false },
            readBrightnessLevel = { HeadUnitBrightnessDomain.UI_MAX },
        )
        assertEquals(BrightScreenAction.Restore(SavedBrightnessSnapshot.Auto), restore)
        assertFalse(machine.isSessionActive)
        assertFalse(machine.hasSavedSnapshot)
    }

    @Test
    fun manualBrightnessLevelIsSavedAndRestoredOnCameraOff() {
        val machine = BrightScreenOnCameraStateMachine()

        val boost = machine.onTriggerChanged(
            cameraActive = true,
            readAutoBrightness = { false },
            readBrightnessLevel = { 3 },
        )
        assertEquals(BrightScreenAction.BoostToMax(disableAuto = false), boost)

        val restore = machine.onTriggerChanged(
            cameraActive = false,
            readAutoBrightness = { false },
            readBrightnessLevel = { HeadUnitBrightnessDomain.UI_MAX },
        )
        assertEquals(BrightScreenAction.Restore(SavedBrightnessSnapshot.Manual(3)), restore)
    }

    @Test
    fun manualMaxBrightnessDoesNotWriteOrRestore() {
        val machine = BrightScreenOnCameraStateMachine()

        val boost = machine.onTriggerChanged(
            cameraActive = true,
            readAutoBrightness = { false },
            readBrightnessLevel = { HeadUnitBrightnessDomain.UI_MAX },
        )
        assertEquals(BrightScreenAction.None, boost)
        assertTrue(machine.isSessionActive)
        assertFalse(machine.hasSavedSnapshot)

        val restore = machine.onTriggerChanged(
            cameraActive = false,
            readAutoBrightness = { false },
            readBrightnessLevel = { HeadUnitBrightnessDomain.UI_MAX },
        )
        assertEquals(BrightScreenAction.None, restore)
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
        assertEquals(BrightScreenAction.BoostToMax(disableAuto = false), boost)

        val restore = machine.onTriggerChanged(
            cameraActive = false,
            readAutoBrightness = { null },
            readBrightnessLevel = { HeadUnitBrightnessDomain.UI_MAX },
        )
        assertEquals(BrightScreenAction.Restore(SavedBrightnessSnapshot.Manual(6)), restore)
    }

    @Test
    fun disableWhileActiveRestoresSnapshotAndClearsSession() {
        val machine = BrightScreenOnCameraStateMachine()

        machine.onTriggerChanged(
            cameraActive = true,
            readAutoBrightness = { true },
            readBrightnessLevel = { 5 },
        )
        val restore = machine.resetForDisable()
        assertEquals(BrightScreenAction.Restore(SavedBrightnessSnapshot.Auto), restore)
        assertFalse(machine.isSessionActive)
        assertFalse(machine.hasSavedSnapshot)
        assertEquals(BrightScreenAction.None, machine.resetForDisable())
    }

    @Test
    fun applyFailureClearsSnapshotSoNextTriggerRetries() {
        val machine = BrightScreenOnCameraStateMachine()

        assertEquals(
            BrightScreenAction.BoostToMax(disableAuto = false),
            machine.onTriggerChanged(
                cameraActive = true,
                readAutoBrightness = { false },
                readBrightnessLevel = { 2 },
            ),
        )
        machine.clearSnapshotOnApplyFailure()
        assertFalse(machine.isSessionActive)
        assertFalse(machine.hasSavedSnapshot)
        assertEquals(
            BrightScreenAction.None,
            machine.onTriggerChanged(
                cameraActive = false,
                readAutoBrightness = { false },
                readBrightnessLevel = { 2 },
            ),
        )
    }
}
