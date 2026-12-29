package vad.dashing.tbox.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IncomingCallAnnounceTrackerTest {

    @Test
    fun emptyThenRealNumber_defersAndDoesNotRestartAfterAnnounced() {
        val tracker = IncomingCallAnnounceTracker()

        assertEquals(IncomingCallAnnounceAction.DEFER_EMPTY, tracker.onIncoming(""))
        assertTrue(tracker.markDeferredAnnounced())
        assertTrue(tracker.hasAnnounced)

        assertEquals(IncomingCallAnnounceAction.IGNORE, tracker.onIncoming("+79991234567"))
        assertEquals(IncomingCallAnnounceAction.IGNORE, tracker.onIncoming("8 (999) 123-45-67"))
    }

    @Test
    fun emptyReplacedBeforeTimer_announcesImmediatelyWithRealNumber() {
        val tracker = IncomingCallAnnounceTracker()

        assertEquals(IncomingCallAnnounceAction.DEFER_EMPTY, tracker.onIncoming(""))
        assertEquals(IncomingCallAnnounceAction.ANNOUNCE_NOW, tracker.onIncoming("+79991234567"))
        assertFalse(tracker.markDeferredAnnounced())
        assertEquals(IncomingCallAnnounceAction.IGNORE, tracker.onIncoming("89991234567"))
    }

    @Test
    fun differentNumber_restartsAnnouncement() {
        val tracker = IncomingCallAnnounceTracker()

        assertEquals(IncomingCallAnnounceAction.ANNOUNCE_NOW, tracker.onIncoming("+79991111111"))
        assertEquals(IncomingCallAnnounceAction.IGNORE, tracker.onIncoming(""))
        assertEquals(IncomingCallAnnounceAction.ANNOUNCE_NOW, tracker.onIncoming("+79992222222"))
    }

    @Test
    fun reset_allowsFreshAnnouncement() {
        val tracker = IncomingCallAnnounceTracker()

        assertEquals(IncomingCallAnnounceAction.ANNOUNCE_NOW, tracker.onIncoming("+79991111111"))
        tracker.reset()
        assertFalse(tracker.hasAnnounced)
        assertEquals(IncomingCallAnnounceAction.ANNOUNCE_NOW, tracker.onIncoming("+79991111111"))
    }
}
