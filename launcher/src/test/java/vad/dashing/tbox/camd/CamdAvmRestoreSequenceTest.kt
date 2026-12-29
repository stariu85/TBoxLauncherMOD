package vad.dashing.tbox.camd

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CamdAvmRestoreSequenceTest {

    @Test
    fun restoreSequence_retriesAvmOffAfterStatusWhenNeeded() = runBlocking {
        val events = mutableListOf<String>()

        val restored = runCamdAvmRestoreSequence(
            canRestore = { true },
            isRecorderStopped = { true },
            sendAvmOff = { events.add("AVM OFF") },
            refreshStatus = { events.add("STATUS") },
            shouldRetry = { true },
            delayBlock = { events.add("DELAY:$it") },
        )

        assertTrue(restored)
        assertEquals(
            listOf("DELAY:1000", "STATUS", "AVM OFF", "DELAY:1500", "STATUS", "AVM OFF"),
            events,
        )
    }

    @Test
    fun restoreSequence_doesNotRetrySuccessfulAvmOff() = runBlocking {
        val events = mutableListOf<String>()

        val restored = runCamdAvmRestoreSequence(
            canRestore = { true },
            isRecorderStopped = { true },
            sendAvmOff = { events.add("AVM OFF") },
            refreshStatus = { events.add("STATUS") },
            shouldRetry = { false },
            delayBlock = { events.add("DELAY:$it") },
        )

        assertTrue(restored)
        assertEquals(
            listOf("DELAY:1000", "STATUS", "AVM OFF", "DELAY:1500", "STATUS"),
            events,
        )
    }

    @Test
    fun restoreSequence_stopsWhenLowSpeedConditionDisappears() = runBlocking {
        val events = mutableListOf<String>()

        val restored = runCamdAvmRestoreSequence(
            canRestore = { false },
            isRecorderStopped = { true },
            sendAvmOff = { events.add("AVM OFF") },
            refreshStatus = { events.add("STATUS") },
            shouldRetry = { true },
            delayBlock = { events.add("DELAY:$it") },
        )

        assertFalse(restored)
        assertEquals(listOf("DELAY:1000"), events)
    }

    @Test
    fun restoreSequence_waitsForRecorderToStopBeforeSendingAvmOff() = runBlocking {
        val events = mutableListOf<String>()
        var statusChecks = 0

        val restored = runCamdAvmRestoreSequence(
            canRestore = { true },
            isRecorderStopped = { statusChecks >= 3 },
            sendAvmOff = { events.add("AVM OFF") },
            refreshStatus = {
                statusChecks++
                events.add("STATUS#$statusChecks")
            },
            shouldRetry = { false },
            delayBlock = { events.add("DELAY:$it") },
        )

        assertTrue(restored)
        assertEquals(
            listOf(
                "DELAY:1000",
                "STATUS#1",
                "DELAY:500",
                "STATUS#2",
                "DELAY:500",
                "STATUS#3",
                "AVM OFF",
                "DELAY:1500",
                "STATUS#4",
            ),
            events,
        )
    }

    @Test
    fun restoreSequence_abortsWhenRecorderDoesNotStopBeforeTimeout() = runBlocking {
        val events = mutableListOf<String>()
        var timedOut = false

        val restored = runCamdAvmRestoreSequence(
            canRestore = { true },
            isRecorderStopped = { false },
            sendAvmOff = { events.add("AVM OFF") },
            refreshStatus = { events.add("STATUS") },
            shouldRetry = { true },
            onRecorderStopWaitTimeout = { timedOut = true },
            maxRecorderStopPolls = 2,
            delayBlock = { events.add("DELAY:$it") },
        )

        assertFalse(restored)
        assertTrue(timedOut)
        assertEquals(
            listOf("DELAY:1000", "STATUS", "DELAY:500", "STATUS", "DELAY:500", "STATUS"),
            events,
        )
    }

    @Test
    fun restoreSequence_stopsWaitingWhenLowSpeedConditionDisappearsDuringPoll() = runBlocking {
        val events = mutableListOf<String>()
        var checks = 0

        val restored = runCamdAvmRestoreSequence(
            canRestore = { checks < 2 },
            isRecorderStopped = { false },
            sendAvmOff = { events.add("AVM OFF") },
            refreshStatus = {
                checks++
                events.add("STATUS#$checks")
            },
            shouldRetry = { true },
            delayBlock = { events.add("DELAY:$it") },
        )

        assertFalse(restored)
        assertEquals(
            listOf("DELAY:1000", "STATUS#1", "DELAY:500", "STATUS#2"),
            events,
        )
    }
}
