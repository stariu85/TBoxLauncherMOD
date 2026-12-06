package vad.dashing.tbox.ui.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LauncherCruisePresetControllerTest {

    @Test
    fun decideConventionalSingleTapStandby_firstEngageUsesSetMinus_resumeUsesResPlus() {
        assertEquals(
            CcsStandbyEngageAction.SetMinusCaptureCurrent,
            decideConventionalSingleTapStandby(rememberedSetpointKmh = null),
        )
        assertEquals(
            CcsStandbyEngageAction.SetMinusCaptureCurrent,
            decideConventionalSingleTapStandby(rememberedSetpointKmh = 0),
        )
        assertEquals(
            CcsStandbyEngageAction.ResPlusResumeRemembered,
            decideConventionalSingleTapStandby(rememberedSetpointKmh = 100),
        )
    }

    @Test
    fun shouldContinueAccCatchUp_allowsLargeErrorAndStopsWhenReachedOrNoProgress() {
        assertTrue(
            shouldContinueAccCatchUp(
                targetKmh = 130,
                currentKmh = 95,
                previousCheckKmh = null,
                remainingBudget = 80,
            ),
        )
        assertTrue(
            shouldContinueAccCatchUp(
                targetKmh = 60,
                currentKmh = 82,
                previousCheckKmh = null,
                remainingBudget = 80,
            ),
        )
        assertFalse(
            shouldContinueAccCatchUp(
                targetKmh = 130,
                currentKmh = 130,
                previousCheckKmh = 95,
                remainingBudget = 40,
            ),
        )
        assertFalse(
            shouldContinueAccCatchUp(
                targetKmh = 130,
                currentKmh = null,
                previousCheckKmh = null,
                remainingBudget = 40,
            ),
        )
        assertTrue(
            shouldContinueAccCatchUp(
                targetKmh = 130,
                currentKmh = 124,
                previousCheckKmh = 95,
                remainingBudget = 40,
            ),
        )
        assertFalse(
            shouldContinueAccCatchUp(
                targetKmh = 130,
                currentKmh = 95,
                previousCheckKmh = 95,
                remainingBudget = 40,
            ),
        )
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
