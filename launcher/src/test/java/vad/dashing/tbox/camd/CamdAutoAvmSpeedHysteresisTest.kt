package vad.dashing.tbox.camd

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import vad.dashing.tbox.ui.launcher.clampAutoAvmSpeedRange

class CamdAutoAvmSpeedHysteresisTest {

    private fun resolveTargetHoldOff(
        speed: Float?,
        activeGear: Char? = null,
        onSpeed: Int = 2,
        offSpeed: Int = 20,
    ): Boolean? {
        return CamdCameraRepository.resolveAutoAvmHoldOff(
            speed = speed,
            activeGear = activeGear,
            onSpeed = onSpeed,
            offSpeed = offSpeed,
        )
    }

    private fun clampAndAdjustSliderRange(
        rawStart: Float,
        rawEnd: Float,
        currentOn: Int,
        @Suppress("UNUSED_PARAMETER") currentOff: Int,
        minOnSpeed: Int = 0,
    ): Pair<Int, Int> {
        return clampAutoAvmSpeedRange(
            rawStart = rawStart,
            rawEnd = rawEnd,
            currentOn = currentOn,
            minOnSpeed = minOnSpeed,
        )
    }

    @Test
    fun targetHoldOff_defaultThresholds() {
        assertEquals(true, resolveTargetHoldOff(20.1f))
        assertEquals(false, resolveTargetHoldOff(1.9f))
        assertNull(resolveTargetHoldOff(10f))
    }

    @Test
    fun targetHoldOff_customThresholds() {
        // Custom: activate below 5 km/h, deactivate above 15 km/h
        assertEquals(true, resolveTargetHoldOff(15.1f, onSpeed = 5, offSpeed = 15))
        assertEquals(false, resolveTargetHoldOff(4.9f, onSpeed = 5, offSpeed = 15))
        assertNull(resolveTargetHoldOff(10f, onSpeed = 5, offSpeed = 15))
        assertNull(resolveTargetHoldOff(5.0f, onSpeed = 5, offSpeed = 15))
        assertNull(resolveTargetHoldOff(15.0f, onSpeed = 5, offSpeed = 15))
    }

    @Test
    fun targetHoldOff_reverseOnlyMode() {
        // onSpeed = 0 means "R" mode: AVM is enabled only in R, otherwise disabled
        // In R gear: holdOff = false (enable OEM AVM)
        assertEquals(false, resolveTargetHoldOff(speed = 0f, activeGear = 'R', onSpeed = 0, offSpeed = 20))
        assertEquals(false, resolveTargetHoldOff(speed = 15f, activeGear = 'R', onSpeed = 0, offSpeed = 20))

        // In other gears (P, D, N, etc.): holdOff = true (disable OEM AVM)
        assertEquals(true, resolveTargetHoldOff(speed = 0f, activeGear = 'P', onSpeed = 0, offSpeed = 20))
        assertEquals(true, resolveTargetHoldOff(speed = 0f, activeGear = 'D', onSpeed = 0, offSpeed = 20))
        assertEquals(true, resolveTargetHoldOff(speed = 5f, activeGear = 'D', onSpeed = 0, offSpeed = 20))
        assertEquals(true, resolveTargetHoldOff(speed = 0f, activeGear = 'N', onSpeed = 0, offSpeed = 20))
        assertEquals(true, resolveTargetHoldOff(speed = 0f, activeGear = null, onSpeed = 0, offSpeed = 20))
    }

    @Test
    fun sliderRange_minimumDifferenceEnforced() {
        // Attempting to move left thumb onto right thumb (right at 20, drag left to 20)
        val (on1, off1) = clampAndAdjustSliderRange(20f, 20f, currentOn = 2, currentOff = 20)
        assertEquals(19, on1)
        assertEquals(20, off1)
        assertEquals(1, off1 - on1)

        // Attempting to move right thumb onto left thumb (left at 5, drag right to 5)
        val (on2, off2) = clampAndAdjustSliderRange(5f, 5f, currentOn = 5, currentOff = 20)
        assertEquals(5, on2)
        assertEquals(6, off2)
        assertEquals(1, off2 - on2)
    }

    @Test
    fun sliderRange_boundsClampedWithin0And30() {
        // Extreme left / right
        val (onLow, offLow) = clampAndAdjustSliderRange(-5f, 0f, currentOn = 2, currentOff = 20)
        assertEquals(0, onLow)
        assertEquals(1, offLow)

        val (onHigh, offHigh) = clampAndAdjustSliderRange(35f, 40f, currentOn = 2, currentOff = 20)
        assertEquals(29, onHigh)
        assertEquals(30, offHigh)
    }

    @Test
    fun sliderRange_leftCanBeZeroForReverse() {
        val (onR, off) = clampAndAdjustSliderRange(0f, 15f, currentOn = 2, currentOff = 15)
        assertEquals(0, onR)
        assertEquals(15, off)
    }

    @Test
    fun sliderRange_independentMovement() {
        // Moving left thumb from 2 to 7 (right thumb at 20)
        val (on1, off1) = clampAndAdjustSliderRange(7f, 20f, currentOn = 2, currentOff = 20)
        assertEquals(7, on1)
        assertEquals(20, off1)

        // Moving right thumb from 20 to 12 (left thumb at 7)
        val (on2, off2) = clampAndAdjustSliderRange(7f, 12f, currentOn = 7, currentOff = 20)
        assertEquals(7, on2)
        assertEquals(12, off2)
    }

    @Test
    fun targetHoldOff_invalidValues_returnsNull() {
        assertNull(resolveTargetHoldOff(null))
        assertNull(resolveTargetHoldOff(-1f))
        assertNull(resolveTargetHoldOff(Float.NaN))
        assertNull(resolveTargetHoldOff(Float.POSITIVE_INFINITY))
    }

    @Test
    fun hysteresisSimulation_withCustomThresholds() {
        var currentHoldOff: Boolean? = false // Initially at rest: AVM is active
        val onSpeed = 10
        val offSpeed = 25

        val speedSequence = listOf(
            0f to false,     // stationary -> holdOff false
            9.9f to false,   // < 10 km/h -> stays false
            15.0f to false,  // accelerating -> stays false
            25.0f to false,  // boundary -> stays false
            25.1f to true,   // > 25 km/h -> turns off AVM (holdOff true)
            40.0f to true,   // fast driving -> stays true
            20.0f to true,   // decelerating -> stays true
            10.1f to true,   // decelerating in hysteresis -> stays true!
            10.0f to true,   // boundary -> stays true!
            9.5f to false,   // < 10 km/h -> turns on AVM (holdOff false)
            0.0f to false,   // stopped -> stays false
        )

        for ((speed, expectedHoldOff) in speedSequence) {
            val target = resolveTargetHoldOff(speed, onSpeed = onSpeed, offSpeed = offSpeed)
            if (target != null) {
                currentHoldOff = target
            }
            assertEquals("At speed $speed km/h", expectedHoldOff, currentHoldOff)
        }
    }

    @Test
    fun dvrTargetState_whenDvrDisabled_targetRecordingFalse() {
        val state = CamdCameraRepository.resolveDvrTargetState(
            isDvrEnabled = false,
            isAutoDvr = true,
            isAvmActive = false,
            speed = 50f,
            activeGear = 'D',
            autoAvmEnabled = true,
            onSpeed = 5,
            offSpeed = 20,
            disableStockAvm = true,
            isCurrentlyRecording = true,
        )
        assertEquals(false, state.targetRecording)
        assertEquals(false, state.shouldDisableStockAvm)
        assertEquals(false, state.scheduleAvmVerification)
    }

    @Test
    fun dvrTargetState_whenDvrEnabledAndAutoDvrDisabled_disablesStockAvm() {
        // DVR enabled, auto DVR disabled: Stock AVM must be automatically disabled if not already
        val state = CamdCameraRepository.resolveDvrTargetState(
            isDvrEnabled = true,
            isAutoDvr = false,
            isAvmActive = false,
            speed = 0f,
            activeGear = 'D',
            autoAvmEnabled = false,
            onSpeed = 5,
            offSpeed = 20,
            disableStockAvm = false, // Stock AVM was enabled
            isCurrentlyRecording = false,
        )
        assertEquals(true, state.targetRecording)
        assertEquals(true, state.shouldDisableStockAvm)
        assertEquals(false, state.scheduleAvmVerification)
    }

    @Test
    fun dvrTargetState_whenAutoDvrAndAvmIsActive_stopsRecording() {
        // When stock AVM is active on screen, DVR recording must stop
        val state = CamdCameraRepository.resolveDvrTargetState(
            isDvrEnabled = true,
            isAutoDvr = true,
            isAvmActive = true,
            speed = 50f,
            activeGear = 'D',
            autoAvmEnabled = true,
            onSpeed = 5,
            offSpeed = 20,
            disableStockAvm = true,
            isCurrentlyRecording = true,
        )
        assertEquals(false, state.targetRecording)
        assertEquals(false, state.shouldDisableStockAvm)
        assertEquals(false, state.scheduleAvmVerification)
    }

    @Test
    fun dvrTargetState_whenAutoDvrAndSpeedAboveOffSpeed_startsRecording() {
        // Speed 25 km/h > offSpeed (20): AVM is off (holdOff=true) -> DVR records
        val state = CamdCameraRepository.resolveDvrTargetState(
            isDvrEnabled = true,
            isAutoDvr = true,
            isAvmActive = false,
            speed = 25f,
            activeGear = 'D',
            autoAvmEnabled = true,
            onSpeed = 5,
            offSpeed = 20,
            disableStockAvm = false,
            isCurrentlyRecording = false,
        )
        assertEquals(true, state.targetRecording)
        assertEquals(false, state.shouldDisableStockAvm)
        assertEquals(false, state.scheduleAvmVerification)
    }

    @Test
    fun dvrTargetState_whenAutoDvrAndSpeedBelowOnSpeed_stopsRecordingAndSchedulesVerification() {
        // Speed 3 km/h < onSpeed (5): AVM should turn on (holdOff=false).
        // DVR was recording -> must stop and schedule verification that AVM turns on
        val state = CamdCameraRepository.resolveDvrTargetState(
            isDvrEnabled = true,
            isAutoDvr = true,
            isAvmActive = false,
            speed = 3f,
            activeGear = 'D',
            autoAvmEnabled = true,
            onSpeed = 5,
            offSpeed = 20,
            disableStockAvm = false,
            isCurrentlyRecording = true,
        )
        assertEquals(false, state.targetRecording)
        assertEquals(false, state.shouldDisableStockAvm)
        assertEquals(true, state.scheduleAvmVerification)
    }

    @Test
    fun dvrTargetState_whenAutoDvrAndAutoAvmDisabled_stillUsesLowerOnSpeedAndRestoresAvm() {
        // Even if autoAvmEnabled is false, auto-DVR uses the lower AVM speed threshold (onSpeed=5):
        // below onSpeed, DVR turns off first and schedules 1s delayed AVM restore.
        val belowOn = CamdCameraRepository.resolveDvrTargetState(
            isDvrEnabled = true,
            isAutoDvr = true,
            isAvmActive = false,
            speed = 3f,
            activeGear = 'D',
            autoAvmEnabled = false,
            onSpeed = 5,
            offSpeed = 20,
            disableStockAvm = true,
            isCurrentlyRecording = true,
        )
        assertEquals(false, belowOn.targetRecording)
        assertEquals(false, belowOn.shouldDisableStockAvm)
        assertEquals(true, belowOn.scheduleAvmVerification)

        // Reverse-only lower threshold (onSpeed = 0): shifting to R stops DVR and restores AVM.
        val reverseMode = CamdCameraRepository.resolveDvrTargetState(
            isDvrEnabled = true,
            isAutoDvr = true,
            isAvmActive = false,
            speed = 0f,
            activeGear = 'R',
            autoAvmEnabled = false,
            onSpeed = 0,
            offSpeed = 20,
            disableStockAvm = true,
            isCurrentlyRecording = true,
        )
        assertEquals(false, reverseMode.targetRecording)
        assertEquals(true, reverseMode.scheduleAvmVerification)

        // Above offSpeed when stock AVM is manually held off: DVR records.
        val aboveOffWhenAvmHeldOff = CamdCameraRepository.resolveDvrTargetState(
            isDvrEnabled = true,
            isAutoDvr = true,
            isAvmActive = false,
            speed = 25f,
            activeGear = 'D',
            autoAvmEnabled = false,
            onSpeed = 5,
            offSpeed = 20,
            disableStockAvm = true,
            isCurrentlyRecording = false,
        )
        assertEquals(true, aboveOffWhenAvmHeldOff.targetRecording)
        assertEquals(false, aboveOffWhenAvmHeldOff.scheduleAvmVerification)
    }

    @Test
    fun dvrTargetState_whenAutoAvmEnabled_followsAvmSpeedsEvenIfIsAutoDvrFlagFalse() {
        // When Auto-AVM is enabled, DVR must still only record after AVM turns off (above offSpeed),
        // never overriding Auto-AVM at low speed.
        val parked = CamdCameraRepository.resolveDvrTargetState(
            isDvrEnabled = true,
            isAutoDvr = false,
            isAvmActive = false,
            speed = 0f,
            activeGear = 'P',
            autoAvmEnabled = true,
            onSpeed = 5,
            offSpeed = 20,
            disableStockAvm = false,
            isCurrentlyRecording = false,
        )
        assertEquals(false, parked.targetRecording)
        assertEquals(false, parked.shouldDisableStockAvm)

        val drivingFast = CamdCameraRepository.resolveDvrTargetState(
            isDvrEnabled = true,
            isAutoDvr = false,
            isAvmActive = false,
            speed = 25f,
            activeGear = 'D',
            autoAvmEnabled = true,
            onSpeed = 5,
            offSpeed = 20,
            disableStockAvm = true,
            isCurrentlyRecording = false,
        )
        assertEquals(true, drivingFast.targetRecording)
        assertEquals(false, drivingFast.shouldDisableStockAvm)
    }

    @Test
    fun sliderRange_manualGearboxDisallowsReverseZero() {
        val (on1, off1) = clampAndAdjustSliderRange(0f, 15f, currentOn = 2, currentOff = 15, minOnSpeed = 1)
        assertEquals(1, on1)
        assertEquals(15, off1)

        val (on2, off2) = clampAndAdjustSliderRange(0f, 1f, currentOn = 1, currentOff = 2, minOnSpeed = 1)
        assertEquals(1, on2)
        assertEquals(2, off2)

        // Dragging right thumb down onto left thumb at 1 keeps [1, 2]
        val (on3, off3) = clampAndAdjustSliderRange(1f, 1f, currentOn = 1, currentOff = 5, minOnSpeed = 1)
        assertEquals(1, on3)
        assertEquals(2, off3)
    }

    @Test
    fun isDvrInTargetState_distinguishesStandbyFromActive() {
        // Want recording ON: only recActive satisfies it; STANDBY (recEnabled=true, recActive=false) must NOT skip REC ON
        assertTrue(CamdCameraRepository.isDvrInTargetState(targetRecording = true, recEnabled = true, recActive = true))
        assertTrue(CamdCameraRepository.isDvrInTargetState(targetRecording = true, recEnabled = false, recActive = true))
        assertFalse(CamdCameraRepository.isDvrInTargetState(targetRecording = true, recEnabled = true, recActive = false))
        assertFalse(CamdCameraRepository.isDvrInTargetState(targetRecording = true, recEnabled = false, recActive = false))

        // Want recording OFF: both recEnabled and recActive must be false
        assertTrue(CamdCameraRepository.isDvrInTargetState(targetRecording = false, recEnabled = false, recActive = false))
        assertFalse(CamdCameraRepository.isDvrInTargetState(targetRecording = false, recEnabled = true, recActive = false))
        assertFalse(CamdCameraRepository.isDvrInTargetState(targetRecording = false, recEnabled = true, recActive = true))
        assertFalse(CamdCameraRepository.isDvrInTargetState(targetRecording = false, recEnabled = false, recActive = true))
    }

    @Test
    fun shouldSkipDvrCommandByDedup_handlesSuccessFailureAndDirectionChange() {
        // Direction change (REC OFF -> REC ON) is never skipped
        assertFalse(
            CamdCameraRepository.shouldSkipDvrCommandByDedup(
                targetRecording = true,
                lastRequestedRecording = false,
                lastRequestedAtMs = 10_000L,
                lastRequestSucceeded = true,
                nowMs = 10_100L,
            )
        )

        // Same direction after successful command: skipped within 5000ms, allowed after 5000ms
        assertTrue(
            CamdCameraRepository.shouldSkipDvrCommandByDedup(
                targetRecording = true,
                lastRequestedRecording = true,
                lastRequestedAtMs = 10_000L,
                lastRequestSucceeded = true,
                nowMs = 14_999L,
            )
        )
        assertFalse(
            CamdCameraRepository.shouldSkipDvrCommandByDedup(
                targetRecording = true,
                lastRequestedRecording = true,
                lastRequestedAtMs = 10_000L,
                lastRequestSucceeded = true,
                nowMs = 15_000L,
            )
        )

        // Same direction after camd error response: short 1500ms retry backoff instead of 5000ms
        assertTrue(
            CamdCameraRepository.shouldSkipDvrCommandByDedup(
                targetRecording = true,
                lastRequestedRecording = true,
                lastRequestedAtMs = 10_000L,
                lastRequestSucceeded = false,
                nowMs = 11_499L,
            )
        )
        assertFalse(
            CamdCameraRepository.shouldSkipDvrCommandByDedup(
                targetRecording = true,
                lastRequestedRecording = true,
                lastRequestedAtMs = 10_000L,
                lastRequestSucceeded = false,
                nowMs = 11_500L,
            )
        )
    }
}
