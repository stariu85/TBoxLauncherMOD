package vad.dashing.tbox.camd

import java.util.Collections
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import vad.dashing.tbox.mbcan.TurnSignalSide

class CamdSideCameraReconcilerTest {

    private suspend fun awaitCondition(
        timeoutMs: Long = 2_000L,
        pollMs: Long = 10L,
        predicate: () -> Boolean,
    ) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (predicate()) return
            delay(pollMs)
        }
        assertTrue("Condition was not satisfied within ${timeoutMs}ms", predicate())
    }

    @Test
    fun stockAvmArrivesDuringOpenDebounce_preventsOpenAndClose() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val events = Collections.synchronizedList(mutableListOf<String>())
            val reconciler = CamdSideCameraReconciler(
                scope = scope,
                openDebounceMs = 80L,
                switchDebounceMs = 80L,
                closeDebounceMs = 20L,
                canStillOpen = { true },
                openCamera = { target ->
                    events.add("OPEN:${target.side}:${target.targetInputId}")
                    target.targetInputId
                },
                closeCamera = { id ->
                    events.add("CLOSE:$id")
                },
                onAppliedStateChanged = {},
            )

            // 08:57:15 scenario: turn signal arrives, then stock AVM activates 20ms later
            reconciler.submit(
                SideCameraDesired(
                    target = SideCameraTarget(TurnSignalSide.Left, false, "dcl_left_blind_zone", 9),
                ),
            )
            delay(20L)
            reconciler.submit(SideCameraDesired(target = null, immediateClose = true))

            delay(150L)
            assertEquals(emptyList<String>(), events)
            assertNull(reconciler.currentApplied())
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun canStillOpenBecomesFalseBeforeSend_abortsOpen() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val events = Collections.synchronizedList(mutableListOf<String>())
            val allowOpen = java.util.concurrent.atomic.AtomicBoolean(true)
            val reconciler = CamdSideCameraReconciler(
                scope = scope,
                openDebounceMs = 40L,
                switchDebounceMs = 40L,
                closeDebounceMs = 15L,
                canStillOpen = { allowOpen.get() },
                openCamera = { target ->
                    events.add("OPEN:${target.side}:${target.targetInputId}")
                    target.targetInputId
                },
                closeCamera = { id -> events.add("CLOSE:$id") },
                onAppliedStateChanged = {},
            )

            reconciler.submit(
                SideCameraDesired(
                    target = SideCameraTarget(TurnSignalSide.Left, false, "dcl_left_blind_zone", 9),
                ),
            )
            delay(10L)
            allowOpen.set(false)

            delay(120L)
            assertEquals(emptyList<String>(), events)
            assertNull(reconciler.currentApplied())
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun slowOpenFollowedByImmediateClose_sendsSingleCloseAndNotifiesIdle() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val events = Collections.synchronizedList(mutableListOf<String>())
            val openStarted = CompletableDeferred<Unit>()
            val finishOpen = CompletableDeferred<Int>()
            val closedToIdle = CompletableDeferred<Unit>()

            val reconciler = CamdSideCameraReconciler(
                scope = scope,
                openDebounceMs = 20L,
                switchDebounceMs = 20L,
                closeDebounceMs = 15L,
                canStillOpen = { true },
                openCamera = { target ->
                    events.add("OPEN:${target.side}:${target.targetInputId}")
                    openStarted.complete(Unit)
                    finishOpen.await()
                },
                closeCamera = { id ->
                    events.add("CLOSE:$id")
                },
                onAppliedStateChanged = {},
                onClosedToIdle = {
                    events.add("IDLE")
                    closedToIdle.complete(Unit)
                },
            )

            // 08:57:29 scenario: OPEN is slow in-flight, target becomes null while waiting
            reconciler.submit(
                SideCameraDesired(
                    target = SideCameraTarget(TurnSignalSide.Left, false, "dcl_left_blind_zone", 9),
                ),
            )
            openStarted.await()

            reconciler.submit(SideCameraDesired(target = null, immediateClose = true))
            reconciler.submit(SideCameraDesired(target = null, immediateClose = true))

            finishOpen.complete(9)
            closedToIdle.await()
            delay(60L)

            assertEquals(listOf("OPEN:Left:9", "CLOSE:9", "IDLE"), events)
            assertNull(reconciler.currentApplied())
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun rapidLeftToRightWithinDebounce_coalescesToSingleRightOpen() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val events = Collections.synchronizedList(mutableListOf<String>())
            val reconciler = CamdSideCameraReconciler(
                scope = scope,
                openDebounceMs = 80L,
                switchDebounceMs = 80L,
                closeDebounceMs = 20L,
                canStillOpen = { true },
                openCamera = { target ->
                    events.add("OPEN:${target.side}:${target.targetInputId}")
                    target.targetInputId
                },
                closeCamera = { id -> events.add("CLOSE:$id") },
                onAppliedStateChanged = {},
            )

            // 08:58:57 scenario: left -> right within 25ms (< 80ms debounce)
            reconciler.submit(
                SideCameraDesired(
                    target = SideCameraTarget(TurnSignalSide.Left, false, "dcl_left_blind_zone", 9),
                ),
            )
            delay(25L)
            reconciler.submit(
                SideCameraDesired(
                    target = SideCameraTarget(TurnSignalSide.Right, false, "dcl_right_blind_zone", 9),
                ),
            )

            awaitCondition { reconciler.currentApplied()?.side == TurnSignalSide.Right }
            delay(100L)

            assertEquals(listOf("OPEN:Right:9"), events)
            assertEquals(9, reconciler.currentApplied()?.inputId)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun switchLeftToRightOnSameInput9WithDifferentPresets_closesBeforeReopening() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val events = Collections.synchronizedList(mutableListOf<String>())
            val reconciler = CamdSideCameraReconciler(
                scope = scope,
                openDebounceMs = 20L,
                switchDebounceMs = 30L,
                closeDebounceMs = 15L,
                canStillOpen = { true },
                openCamera = { target ->
                    events.add("OPEN:${target.side}:${target.targetInputId}")
                    target.targetInputId
                },
                closeCamera = { id -> events.add("CLOSE:$id") },
                onAppliedStateChanged = {},
            )

            reconciler.submit(
                SideCameraDesired(
                    target = SideCameraTarget(TurnSignalSide.Left, false, "dcl_left_blind_zone", 9),
                ),
            )
            awaitCondition { reconciler.currentApplied()?.side == TurnSignalSide.Left }

            reconciler.submit(
                SideCameraDesired(
                    target = SideCameraTarget(TurnSignalSide.Right, false, "dcl_right_blind_zone", 9),
                ),
            )
            awaitCondition { reconciler.currentApplied()?.side == TurnSignalSide.Right }
            delay(80L)

            assertEquals(listOf("OPEN:Left:9", "CLOSE:9", "OPEN:Right:9"), events)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun switchLeftToRightOnDifferentInputs_closesOldInputBeforeOpeningNew() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val events = Collections.synchronizedList(mutableListOf<String>())
            val reconciler = CamdSideCameraReconciler(
                scope = scope,
                openDebounceMs = 20L,
                switchDebounceMs = 30L,
                closeDebounceMs = 15L,
                canStillOpen = { true },
                openCamera = { target ->
                    events.add("OPEN:${target.side}:${target.targetInputId}")
                    target.targetInputId
                },
                closeCamera = { id -> events.add("CLOSE:$id") },
                onAppliedStateChanged = {},
            )

            reconciler.submit(
                SideCameraDesired(
                    target = SideCameraTarget(TurnSignalSide.Left, true, "dcl_left_side", 4),
                ),
            )
            awaitCondition { reconciler.currentApplied()?.inputId == 4 }

            reconciler.submit(
                SideCameraDesired(
                    target = SideCameraTarget(TurnSignalSide.Right, true, "dcl_right_side", 5),
                ),
            )
            awaitCondition { reconciler.currentApplied()?.inputId == 5 }
            delay(80L)

            assertEquals(listOf("OPEN:Left:4", "CLOSE:4", "OPEN:Right:5"), events)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun autoAvmDeferral_deceleratingBelowOnSpeed_waitsForCameraToCloseThenEnablesStockAvm() {
        // Stock AVM was OFF (holdOff=true); turn signal camera is OPEN while speed drops < 2 km/h
        val deferred = CamdCameraRepository.resolveAutoAvmTransition(
            speed = 1.0f,
            activeGear = 'D',
            onSpeed = 2,
            offSpeed = 20,
            lastAppliedHoldOff = true,
            pendingHoldOff = null,
            isCameraActive = true,
        )
        assertTrue(deferred.deferred)
        assertNull(deferred.applyHoldOff)
        assertEquals(false, deferred.nextPendingHoldOff)
        assertEquals(true, deferred.nextLastAppliedHoldOff)

        // Camera closes while speed is still low -> now apply holdOff=false (enable stock AVM)
        val applied = CamdCameraRepository.resolveAutoAvmTransition(
            speed = 1.0f,
            activeGear = 'D',
            onSpeed = 2,
            offSpeed = 20,
            lastAppliedHoldOff = deferred.nextLastAppliedHoldOff,
            pendingHoldOff = deferred.nextPendingHoldOff,
            isCameraActive = false,
        )
        assertFalse(applied.deferred)
        assertEquals(false, applied.applyHoldOff)
        assertNull(applied.nextPendingHoldOff)
        assertEquals(false, applied.nextLastAppliedHoldOff)
    }

    @Test
    fun autoAvmDeferral_acceleratingAboveOffSpeed_waitsForCameraToCloseThenDisablesStockAvm() {
        // Stock AVM was ON (holdOff=false); turn signal camera is OPEN while speed rises > 20 km/h
        val deferred = CamdCameraRepository.resolveAutoAvmTransition(
            speed = 22.0f,
            activeGear = 'D',
            onSpeed = 2,
            offSpeed = 20,
            lastAppliedHoldOff = false,
            pendingHoldOff = null,
            isCameraActive = true,
        )
        assertTrue(deferred.deferred)
        assertNull(deferred.applyHoldOff)
        assertEquals(true, deferred.nextPendingHoldOff)
        assertEquals(false, deferred.nextLastAppliedHoldOff)

        // Camera closes even if speed dipped into hysteresis band (15 km/h) -> applies pending holdOff=true
        val applied = CamdCameraRepository.resolveAutoAvmTransition(
            speed = 15.0f,
            activeGear = 'D',
            onSpeed = 2,
            offSpeed = 20,
            lastAppliedHoldOff = deferred.nextLastAppliedHoldOff,
            pendingHoldOff = deferred.nextPendingHoldOff,
            isCameraActive = false,
        )
        assertFalse(applied.deferred)
        assertEquals(true, applied.applyHoldOff)
        assertNull(applied.nextPendingHoldOff)
        assertEquals(true, applied.nextLastAppliedHoldOff)
    }

    @Test
    fun autoAvmDeferral_oppositeThresholdBeforeClose_cancelsPendingTransition() {
        val deferred = CamdCameraRepository.resolveAutoAvmTransition(
            speed = 1.0f,
            activeGear = 'D',
            onSpeed = 2,
            offSpeed = 20,
            lastAppliedHoldOff = true,
            pendingHoldOff = null,
            isCameraActive = true,
        )
        assertEquals(false, deferred.nextPendingHoldOff)

        // Before camera closes, driver accelerates back above offSpeed (22 km/h) -> matches lastAppliedHoldOff=true
        val cancelled = CamdCameraRepository.resolveAutoAvmTransition(
            speed = 22.0f,
            activeGear = 'D',
            onSpeed = 2,
            offSpeed = 20,
            lastAppliedHoldOff = deferred.nextLastAppliedHoldOff,
            pendingHoldOff = deferred.nextPendingHoldOff,
            isCameraActive = true,
        )
        assertFalse(cancelled.deferred)
        assertNull(cancelled.applyHoldOff)
        assertNull(cancelled.nextPendingHoldOff)
        assertEquals(true, cancelled.nextLastAppliedHoldOff)
    }

    @Test
    fun autoAvmDeferral_reverseOnlyModeInReverseGear_enablesImmediately() {
        val decision = CamdCameraRepository.resolveAutoAvmTransition(
            speed = 0f,
            activeGear = 'R',
            onSpeed = 0,
            offSpeed = 20,
            lastAppliedHoldOff = true,
            pendingHoldOff = null,
            isCameraActive = true,
        )
        assertFalse(decision.deferred)
        assertEquals(false, decision.applyHoldOff)
    }

    @Test
    fun reconcilerWithDeferredAutoAvm_appliesAvmStrictlyAfterClose() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val events = Collections.synchronizedList(mutableListOf<String>())
            var lastAppliedHoldOff: Boolean? = false // Stock AVM ON
            var pendingHoldOff: Boolean? = null
            var currentSpeed = 10f
            val avmAppliedAfterClose = CompletableDeferred<Unit>()

            lateinit var reconciler: CamdSideCameraReconciler
            fun evaluateAutoAvm() {
                val decision = CamdCameraRepository.resolveAutoAvmTransition(
                    speed = currentSpeed,
                    activeGear = 'D',
                    onSpeed = 2,
                    offSpeed = 20,
                    lastAppliedHoldOff = lastAppliedHoldOff,
                    pendingHoldOff = pendingHoldOff,
                    isCameraActive = reconciler.hasActiveOrPendingCamera(),
                )
                pendingHoldOff = decision.nextPendingHoldOff
                if (decision.applyHoldOff != null) {
                    lastAppliedHoldOff = decision.nextLastAppliedHoldOff
                    events.add("AVM_HOLD:${decision.applyHoldOff}")
                    avmAppliedAfterClose.complete(Unit)
                }
            }

            reconciler = CamdSideCameraReconciler(
                scope = scope,
                openDebounceMs = 20L,
                switchDebounceMs = 20L,
                closeDebounceMs = 15L,
                canStillOpen = { true },
                openCamera = { target ->
                    events.add("OPEN:${target.side}:${target.targetInputId}")
                    target.targetInputId
                },
                closeCamera = { id ->
                    events.add("CLOSE:$id")
                },
                onAppliedStateChanged = {},
                onClosedToIdle = { evaluateAutoAvm() },
            )

            // Turn signal camera opens at 10 km/h
            reconciler.submit(
                SideCameraDesired(
                    target = SideCameraTarget(TurnSignalSide.Right, false, "dcl_right_blind_zone", 9),
                ),
            )
            awaitCondition { reconciler.currentApplied()?.side == TurnSignalSide.Right }

            // Car accelerates past 20 km/h while turn signal camera is open -> AVM OFF must be deferred
            currentSpeed = 25f
            evaluateAutoAvm()
            assertEquals(true, pendingHoldOff)
            assertEquals(listOf("OPEN:Right:9"), events)

            // Turn signal turns off -> camera closes -> deferred AVM_HOLD:true runs AFTER CLOSE:9
            reconciler.submit(SideCameraDesired(target = null, immediateClose = false))
            avmAppliedAfterClose.await()

            assertEquals(listOf("OPEN:Right:9", "CLOSE:9", "AVM_HOLD:true"), events)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun stockAvmMinSpeedHysteresis_preventsBoundaryChatter() {
        // Closed camera requires speed >= minSpeed + 1 km/h (6 km/h) to open
        assertTrue(
            CamdCameraRepository.shouldCloseCamerasForStockAvm(
                disableStockAvm = false,
                activeGear = 'D',
                speed = 5.5f,
                minSpeed = 5f,
                minSpeedHysteresisKmh = CamdCameraRepository.STOCK_AVM_MIN_SPEED_OPEN_HYSTERESIS_KMH,
            ),
        )
        assertFalse(
            CamdCameraRepository.shouldCloseCamerasForStockAvm(
                disableStockAvm = false,
                activeGear = 'D',
                speed = 6.0f,
                minSpeed = 5f,
                minSpeedHysteresisKmh = CamdCameraRepository.STOCK_AVM_MIN_SPEED_OPEN_HYSTERESIS_KMH,
            ),
        )
        // Once open (hysteresis = 0), stays open at 5.2 km/h until speed drops below 5 km/h
        assertFalse(
            CamdCameraRepository.shouldCloseCamerasForStockAvm(
                disableStockAvm = false,
                activeGear = 'D',
                speed = 5.2f,
                minSpeed = 5f,
                minSpeedHysteresisKmh = 0f,
            ),
        )
        assertTrue(
            CamdCameraRepository.shouldCloseCamerasForStockAvm(
                disableStockAvm = false,
                activeGear = 'D',
                speed = 4.9f,
                minSpeed = 5f,
                minSpeedHysteresisKmh = 0f,
            ),
        )
    }
}
