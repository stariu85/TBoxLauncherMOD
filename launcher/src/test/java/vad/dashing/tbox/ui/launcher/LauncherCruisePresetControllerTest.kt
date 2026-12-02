package vad.dashing.tbox.ui.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LauncherCruisePresetControllerTest {

    @Test
    fun shouldRetriggerConventionalPreset_requiresAtLeast3KmhDifference() {
        assertFalse(shouldRetriggerConventionalPreset(90, 90))
        assertFalse(shouldRetriggerConventionalPreset(90, 88))
        assertFalse(shouldRetriggerConventionalPreset(90, 92))
        assertTrue(shouldRetriggerConventionalPreset(90, 87))
        assertTrue(shouldRetriggerConventionalPreset(90, 78))
        assertTrue(shouldRetriggerConventionalPreset(90, 93))
    }

    @Test
    fun evaluateConventionalCatchUp_withinOneKmhIsReached() {
        assertEquals(
            CcsCatchUpDecision.Reached,
            evaluateConventionalCatchUp(
                targetKmh = 90,
                plateauSpeedKmh = 89.2f,
                previousPlateauSpeedKmh = null,
                previousErrorSign = 0,
            ),
        )
        assertEquals(
            CcsCatchUpDecision.Reached,
            evaluateConventionalCatchUp(
                targetKmh = 90,
                plateauSpeedKmh = 90.8f,
                previousPlateauSpeedKmh = 82.0f,
                previousErrorSign = 1,
            ),
        )
    }

    @Test
    fun evaluateConventionalCatchUp_firstRoundShortfallTriggersCatchUp() {
        val actual = evaluateConventionalCatchUp(
            targetKmh = 90,
            plateauSpeedKmh = 78.3f,
            previousPlateauSpeedKmh = null,
            previousErrorSign = 0,
        )
        assertEquals(CcsCatchUpDecision.CatchUp(actualKmh = 78, errorKmh = 12), actual)
    }

    @Test
    fun evaluateConventionalCatchUp_secondRoundWithProgressContinuesCatchUp() {
        val actual = evaluateConventionalCatchUp(
            targetKmh = 90,
            plateauSpeedKmh = 86.1f,
            previousPlateauSpeedKmh = 78.3f,
            previousErrorSign = 1,
        )
        assertEquals(CcsCatchUpDecision.CatchUp(actualKmh = 86, errorKmh = 4), actual)
    }

    @Test
    fun evaluateConventionalCatchUp_secondRoundWithoutProgressStopsForUphillSafety() {
        val actual = evaluateConventionalCatchUp(
            targetKmh = 90,
            plateauSpeedKmh = 78.8f,
            previousPlateauSpeedKmh = 78.3f,
            previousErrorSign = 1,
        )
        assertEquals(CcsCatchUpDecision.NoProgress, actual)
    }

    @Test
    fun evaluateConventionalCatchUp_overshootTriggersNegativeCatchUpAndChecksDownwardProgress() {
        val round1 = evaluateConventionalCatchUp(
            targetKmh = 80,
            plateauSpeedKmh = 88.2f,
            previousPlateauSpeedKmh = null,
            previousErrorSign = 0,
        )
        assertEquals(CcsCatchUpDecision.CatchUp(actualKmh = 88, errorKmh = -8), round1)

        // Failed to slow down (e.g. steep downhill) -> stop
        val round2NoProgress = evaluateConventionalCatchUp(
            targetKmh = 80,
            plateauSpeedKmh = 88.0f,
            previousPlateauSpeedKmh = 88.2f,
            previousErrorSign = -1,
        )
        assertEquals(CcsCatchUpDecision.NoProgress, round2NoProgress)

        // Slowed down meaningfully -> continue
        val round2Progress = evaluateConventionalCatchUp(
            targetKmh = 80,
            plateauSpeedKmh = 83.0f,
            previousPlateauSpeedKmh = 88.2f,
            previousErrorSign = -1,
        )
        assertEquals(CcsCatchUpDecision.CatchUp(actualKmh = 83, errorKmh = -3), round2Progress)
    }

    @Test
    fun decideConventionalSingleTapStandby_firstEngageCapturesCurrent_resumeKeepsRemembered() {
        assertEquals(
            CcsStandbyEngageAction.ResPlusCaptureCurrent,
            decideConventionalSingleTapStandby(rememberedSetpointKmh = null),
        )
        assertEquals(
            CcsStandbyEngageAction.ResPlusCaptureCurrent,
            decideConventionalSingleTapStandby(rememberedSetpointKmh = 0),
        )
        assertEquals(
            CcsStandbyEngageAction.ResPlusResumeRemembered,
            decideConventionalSingleTapStandby(rememberedSetpointKmh = 100),
        )
    }

    @Test
    fun decideConventionalPresetStandby_firstEngageAlwaysUsesResPlus() {
        assertEquals(
            CcsStandbyEngageAction.ResPlusCaptureCurrent,
            decideConventionalPresetStandby(
                targetKmh = 110,
                rememberedSetpointKmh = null,
                liveSpeedKmh = 75,
            ),
        )
        assertEquals(
            CcsStandbyEngageAction.ResPlusCaptureCurrent,
            decideConventionalPresetStandby(
                targetKmh = 80,
                rememberedSetpointKmh = null,
                liveSpeedKmh = 120,
            ),
        )
    }

    @Test
    fun decideConventionalPresetStandby_choosesCloserStartingPointAfterBrake() {
        // Remembered 110 is closer to target 110 than live 70 -> resume via RES+
        assertEquals(
            CcsStandbyEngageAction.ResPlusResumeRemembered,
            decideConventionalPresetStandby(
                targetKmh = 110,
                rememberedSetpointKmh = 110,
                liveSpeedKmh = 70,
            ),
        )
        // Remembered 100 is closer to target 110 (delta 10) than live 60 (delta 50) -> resume via RES+
        assertEquals(
            CcsStandbyEngageAction.ResPlusResumeRemembered,
            decideConventionalPresetStandby(
                targetKmh = 110,
                rememberedSetpointKmh = 100,
                liveSpeedKmh = 60,
            ),
        )
        // Live 70 is closer to target 80 (delta 10) than remembered 110 (delta 30) -> set current via SET-
        assertEquals(
            CcsStandbyEngageAction.SetMinusCaptureCurrent,
            decideConventionalPresetStandby(
                targetKmh = 80,
                rememberedSetpointKmh = 110,
                liveSpeedKmh = 70,
            ),
        )
        // Equal distance (delta 20 vs 20) -> prefer SET- to lock exact live speed
        assertEquals(
            CcsStandbyEngageAction.SetMinusCaptureCurrent,
            decideConventionalPresetStandby(
                targetKmh = 80,
                rememberedSetpointKmh = 100,
                liveSpeedKmh = 60,
            ),
        )
    }

    @Test
    fun shouldContinueAccCatchUp_allowsLargeErrorAndStopsWhenReachedOrNoProgress() {
        // Large shortfall (> 5 km/h) on first verify round still triggers catch-up
        assertTrue(
            shouldContinueAccCatchUp(
                targetKmh = 130,
                currentKmh = 95,
                previousCheckKmh = null,
                remainingBudget = 80,
            ),
        )
        // Large overshoot (> 5 km/h) on first verify round still triggers catch-up
        assertTrue(
            shouldContinueAccCatchUp(
                targetKmh = 60,
                currentKmh = 82,
                previousCheckKmh = null,
                remainingBudget = 80,
            ),
        )
        // Target reached -> stop
        assertFalse(
            shouldContinueAccCatchUp(
                targetKmh = 130,
                currentKmh = 130,
                previousCheckKmh = 95,
                remainingBudget = 40,
            ),
        )
        // Unknown current speed -> stop
        assertFalse(
            shouldContinueAccCatchUp(
                targetKmh = 130,
                currentKmh = null,
                previousCheckKmh = null,
                remainingBudget = 40,
            ),
        )
        // Progress made -> continue
        assertTrue(
            shouldContinueAccCatchUp(
                targetKmh = 130,
                currentKmh = 124,
                previousCheckKmh = 95,
                remainingBudget = 40,
            ),
        )
        // No progress in same direction -> stop
        assertFalse(
            shouldContinueAccCatchUp(
                targetKmh = 130,
                currentKmh = 95,
                previousCheckKmh = 95,
                remainingBudget = 40,
            ),
        )
        // Budget exhausted -> stop
        assertFalse(
            shouldContinueAccCatchUp(
                targetKmh = 130,
                currentKmh = 124,
                previousCheckKmh = 95,
                remainingBudget = 0,
            ),
        )
    }
}
