package vad.dashing.tbox.camd

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import vad.dashing.tbox.ui.launcher.LauncherAppConfigStore
import vad.dashing.tbox.ui.launcher.shouldPrepareVirtualDisplaysForFullscreenLaunch
import vad.dashing.tbox.ui.launcher.shouldTrackFullscreenExternalApp

class CamdStockAvmSyncAndRetryTest {

    @Test
    fun statusLogging_triggersOnKeyFieldChangeOrNewLogSession() {
        val base = CamdConnectionStatus.Connected(
            openWindows = emptyList(),
            avmState = "running",
            keepAvm = false,
            rawStatus = "OK avm=running keep_avm=0 rec_enabled=0 rec_active=0",
            recEnabled = false,
            recActive = false,
        )
        val baseSnap = CamdCameraRepository.buildStatusLogSnapshot(base)

        // Same status within the same active log session is suppressed when forceLog=false
        assertFalse(
            CamdCameraRepository.shouldLogStatusUpdate(
                prevSnapshot = baseSnap,
                nextSnapshot = baseSnap,
                forceLog = false,
                activeLogSessionId = 7L,
                lastLoggedSessionId = 7L,
            ),
        )

        // New log session forces a baseline snapshot even if status did not change
        assertTrue(
            CamdCameraRepository.shouldLogStatusUpdate(
                prevSnapshot = baseSnap,
                nextSnapshot = baseSnap,
                forceLog = false,
                activeLogSessionId = 8L,
                lastLoggedSessionId = 7L,
            ),
        )

        // Any change in keep_avm, avmState, recEnabled, or recActive logs immediately
        val keepAvmChanged = CamdCameraRepository.buildStatusLogSnapshot(base.copy(keepAvm = true))
        val avmStateChanged = CamdCameraRepository.buildStatusLogSnapshot(base.copy(avmState = "stopped"))
        val recEnabledChanged = CamdCameraRepository.buildStatusLogSnapshot(base.copy(recEnabled = true))
        val recActiveChanged = CamdCameraRepository.buildStatusLogSnapshot(base.copy(recActive = true))

        assertTrue(
            CamdCameraRepository.shouldLogStatusUpdate(
                prevSnapshot = baseSnap,
                nextSnapshot = keepAvmChanged,
                forceLog = false,
                activeLogSessionId = 7L,
                lastLoggedSessionId = 7L,
            ),
        )
        assertTrue(
            CamdCameraRepository.shouldLogStatusUpdate(
                prevSnapshot = baseSnap,
                nextSnapshot = avmStateChanged,
                forceLog = false,
                activeLogSessionId = 7L,
                lastLoggedSessionId = 7L,
            ),
        )
        assertTrue(
            CamdCameraRepository.shouldLogStatusUpdate(
                prevSnapshot = baseSnap,
                nextSnapshot = recEnabledChanged,
                forceLog = false,
                activeLogSessionId = 7L,
                lastLoggedSessionId = 7L,
            ),
        )
        assertTrue(
            CamdCameraRepository.shouldLogStatusUpdate(
                prevSnapshot = baseSnap,
                nextSnapshot = recActiveChanged,
                forceLog = false,
                activeLogSessionId = 7L,
                lastLoggedSessionId = 7L,
            ),
        )

        val formatted = CamdCameraRepository.formatCamdStatusLogLine(
            base.copy(avmState = "stopped", keepAvm = true, recEnabled = true, recActive = false),
        )
        assertTrue(formatted.contains("avm=stopped"))
        assertTrue(formatted.contains("keep_avm=1"))
        assertTrue(formatted.contains("rec_enabled=1"))
        assertTrue(formatted.contains("rec_active=0"))
    }

    @Test
    fun autoAvmTransition_resyncsWhenCamdKeepAvmDriftsFromLastApplied() {
        // Already applied holdOff=false (stock AVM enabled), but camd reports keep_avm=1 -> must resync
        val resync = CamdCameraRepository.resolveAutoAvmTransition(
            speed = 0f,
            activeGear = 'R',
            onSpeed = 5,
            offSpeed = 20,
            lastAppliedHoldOff = false,
            pendingHoldOff = null,
            isCameraActive = false,
            actualKeepAvm = true,
        )
        assertEquals(false, resync.applyHoldOff)
        assertTrue(resync.isKeepAvmResync)
        assertFalse(resync.deferred)

        // When camd keep_avm matches lastAppliedHoldOff, no redundant command is emitted
        val inSync = CamdCameraRepository.resolveAutoAvmTransition(
            speed = 0f,
            activeGear = 'R',
            onSpeed = 5,
            offSpeed = 20,
            lastAppliedHoldOff = false,
            pendingHoldOff = null,
            isCameraActive = false,
            actualKeepAvm = false,
        )
        assertNull(inSync.applyHoldOff)
        assertFalse(inSync.isKeepAvmResync)
    }

    @Test
    fun resolveKeepAvmDesyncTarget_respectsCooldownCameraAndDvrGuards() {
        // Desired stock AVM ON (holdOff=false), camd holds keep_avm=1 -> resync to false
        assertEquals(
            false,
            CamdCameraRepository.resolveKeepAvmDesyncTarget(
                desiredHoldOff = false,
                actualKeepAvm = true,
                isCameraActive = false,
                isRecorderBlockingAvmRestore = false,
                nowMs = 10_000L,
                lastAttemptHoldOff = null,
                lastAttemptAtMs = 0L,
            ),
        )

        // Suppressed within cooldown window for same direction
        assertNull(
            CamdCameraRepository.resolveKeepAvmDesyncTarget(
                desiredHoldOff = false,
                actualKeepAvm = true,
                isCameraActive = false,
                isRecorderBlockingAvmRestore = false,
                nowMs = 14_999L,
                lastAttemptHoldOff = false,
                lastAttemptAtMs = 10_000L,
            ),
        )

        // Allowed again once cooldown elapses
        assertEquals(
            false,
            CamdCameraRepository.resolveKeepAvmDesyncTarget(
                desiredHoldOff = false,
                actualKeepAvm = true,
                isCameraActive = false,
                isRecorderBlockingAvmRestore = false,
                nowMs = 15_000L,
                lastAttemptHoldOff = false,
                lastAttemptAtMs = 10_000L,
            ),
        )

        // Blocked while DVR is stopping/recording before AVM restore
        assertNull(
            CamdCameraRepository.resolveKeepAvmDesyncTarget(
                desiredHoldOff = false,
                actualKeepAvm = true,
                isCameraActive = false,
                isRecorderBlockingAvmRestore = true,
                nowMs = 20_000L,
                lastAttemptHoldOff = null,
                lastAttemptAtMs = 0L,
            ),
        )

        // Blocked while a CAMD camera window is open
        assertNull(
            CamdCameraRepository.resolveKeepAvmDesyncTarget(
                desiredHoldOff = false,
                actualKeepAvm = true,
                isCameraActive = true,
                isRecorderBlockingAvmRestore = false,
                nowMs = 20_000L,
                lastAttemptHoldOff = null,
                lastAttemptAtMs = 0L,
            ),
        )
    }

    @Test
    fun reverseAvmRetrySequence_releasesKeepAvmFirstAndStopsWhenAvmActivates() = runBlocking {
        val events = mutableListOf<String>()
        var keepAvm = true
        var avmActive = false

        val exhausted = CamdCameraRepository.runReverseAvmRetrySequence(
            shouldContinue = { !avmActive },
            ensureStockAvmReleased = {
                if (keepAvm) {
                    events.add("AVM_OFF")
                    keepAvm = false
                    // Simulate OEM AVM waking up on its own once keep_avm=0 is applied
                    avmActive = true
                    true
                } else {
                    false
                }
            },
            invokeStockAvm = { attempt, _, _ -> events.add("LAUNCH#$attempt") },
            onExhausted = { events.add("EXHAUSTED:$it") },
            delayFn = { events.add("DELAY:$it") },
        )

        assertFalse(exhausted)
        assertEquals(listOf("AVM_OFF"), events)
    }

    @Test
    fun reverseAvmRetrySequence_usesBoundedBackoffAndReportsExhausted() = runBlocking {
        val events = mutableListOf<String>()

        val exhausted = CamdCameraRepository.runReverseAvmRetrySequence(
            shouldContinue = { true },
            ensureStockAvmReleased = { false },
            invokeStockAvm = { attempt, total, waitMs ->
                events.add("LAUNCH:$attempt/$total@${waitMs}ms")
            },
            onExhausted = { total -> events.add("EXHAUSTED:$total") },
            delayFn = { waitMs -> events.add("DELAY:$waitMs") },
        )

        assertTrue(exhausted)
        assertEquals(
            listOf(
                "DELAY:1500",
                "LAUNCH:1/3@1500ms",
                "DELAY:3000",
                "LAUNCH:2/3@3000ms",
                "DELAY:5000",
                "LAUNCH:3/3@5000ms",
                "EXHAUSTED:3",
            ),
            events,
        )
    }

    @Test
    fun reverseAvmRetrySequence_stopsEarlyWhenConditionClearsAfterFirstAttempt() = runBlocking {
        val events = mutableListOf<String>()
        var active = true

        val exhausted = CamdCameraRepository.runReverseAvmRetrySequence(
            shouldContinue = { active },
            ensureStockAvmReleased = { false },
            invokeStockAvm = { attempt, _, _ ->
                events.add("LAUNCH:$attempt")
                active = false
            },
            onExhausted = { events.add("EXHAUSTED:$it") },
            delayFn = { events.add("DELAY:$it") },
        )

        assertFalse(exhausted)
        assertEquals(listOf("DELAY:1500", "LAUNCH:1"), events)
    }

    @Test
    fun stockAvmLaunch_skipsFullscreenExternalTrackingAndVdHideAll() {
        assertFalse(shouldTrackFullscreenExternalApp(LauncherAppConfigStore.STOCK_AVM_PACKAGE))
        assertFalse(shouldPrepareVirtualDisplaysForFullscreenLaunch(LauncherAppConfigStore.STOCK_AVM_PACKAGE))

        assertTrue(shouldTrackFullscreenExternalApp("ru.yandex.yandexnavi"))
        assertTrue(shouldPrepareVirtualDisplaysForFullscreenLaunch("ru.yandex.yandexnavi"))
    }
}
