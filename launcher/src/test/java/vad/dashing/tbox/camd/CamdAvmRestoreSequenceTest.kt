package vad.dashing.tbox.camd

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class CamdAvmRestoreSequenceTest {

    @Test
    fun restoreSequence_retriesAvmOffAfterStatusWhenNeeded() = runBlocking {
        val events = mutableListOf<String>()

        runCamdAvmRestoreSequence(
            canRestore = { true },
            sendAvmOff = { events.add("AVM OFF") },
            refreshStatus = { events.add("STATUS") },
            shouldRetry = { true },
            delayBlock = { events.add("DELAY:$it") },
        )

        assertEquals(
            listOf("DELAY:1000", "AVM OFF", "DELAY:1500", "STATUS", "AVM OFF"),
            events,
        )
    }

    @Test
    fun restoreSequence_doesNotRetrySuccessfulAvmOff() = runBlocking {
        val events = mutableListOf<String>()

        runCamdAvmRestoreSequence(
            canRestore = { true },
            sendAvmOff = { events.add("AVM OFF") },
            refreshStatus = { events.add("STATUS") },
            shouldRetry = { false },
            delayBlock = { events.add("DELAY:$it") },
        )

        assertEquals(
            listOf("DELAY:1000", "AVM OFF", "DELAY:1500", "STATUS"),
            events,
        )
    }

    @Test
    fun restoreSequence_stopsWhenLowSpeedConditionDisappears() = runBlocking {
        val events = mutableListOf<String>()

        runCamdAvmRestoreSequence(
            canRestore = { false },
            sendAvmOff = { events.add("AVM OFF") },
            refreshStatus = { events.add("STATUS") },
            shouldRetry = { true },
            delayBlock = { events.add("DELAY:$it") },
        )

        assertEquals(listOf("DELAY:1000"), events)
    }
}
