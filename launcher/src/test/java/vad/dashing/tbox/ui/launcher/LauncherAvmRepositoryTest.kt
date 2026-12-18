package vad.dashing.tbox.ui.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import vad.dashing.tbox.ui.launcher.AvmObservationStateTracker.TransitionAction

class LauncherAvmRepositoryTest {

    @Test
    fun repeatedInitialSyncAfterObserverRegistered_doesNotSwallowAvmTurnOn() {
        val tracker = AvmObservationStateTracker()

        assertEquals(TransitionAction.NONE, tracker.syncInitialIfNeeded(active = false))
        tracker.markObserverRegistered()
        assertTrue(tracker.initialStateSynced)
        assertTrue(tracker.observerRegistered)
        assertFalse(tracker.isAvmActive)

        // Simulates repeated startObserving() call (e.g. from CAN turn signal) right after
        // Settings.Global.avm_state became active, before ContentObserver.onChange arrives.
        assertEquals(TransitionAction.NONE, tracker.syncInitialIfNeeded(active = true))
        assertFalse(tracker.isAvmActive)

        // ContentObserver.onChange must still see false -> true and trigger TURNED_ON actions.
        assertEquals(TransitionAction.TURNED_ON, tracker.onObservedStateChange(active = true))
        assertTrue(tracker.isAvmActive)

        // Duplicate onChange with the same active state is ignored.
        assertEquals(TransitionAction.NONE, tracker.onObservedStateChange(active = true))

        // Exiting AVM triggers TURNED_OFF.
        assertEquals(TransitionAction.TURNED_OFF, tracker.onObservedStateChange(active = false))
        assertFalse(tracker.isAvmActive)
    }

    @Test
    fun repeatedInitialSyncBeforeRegistrationRetry_doesNotSwallowAvmTurnOn() {
        val tracker = AvmObservationStateTracker()

        // First cold start synced baseline=false, but observer registration failed (not marked).
        assertEquals(TransitionAction.NONE, tracker.syncInitialIfNeeded(active = false))
        assertTrue(tracker.initialStateSynced)
        assertFalse(tracker.observerRegistered)

        // Retry of startObserving() while avm_state is now true must not overwrite state silently.
        assertEquals(TransitionAction.NONE, tracker.syncInitialIfNeeded(active = true))
        assertFalse(tracker.isAvmActive)

        tracker.markObserverRegistered()
        assertEquals(TransitionAction.TURNED_ON, tracker.onObservedStateChange(active = true))
        assertTrue(tracker.isAvmActive)
    }

    @Test
    fun coldStartWithAvmAlreadyActive_syncsBaselineWithoutTriggeringTurnOnActions() {
        val tracker = AvmObservationStateTracker()

        assertEquals(TransitionAction.INITIAL_SYNC_ONLY, tracker.syncInitialIfNeeded(active = true))
        tracker.markObserverRegistered()
        assertTrue(tracker.isAvmActive)

        assertEquals(TransitionAction.NONE, tracker.onObservedStateChange(active = true))
        assertEquals(TransitionAction.TURNED_OFF, tracker.onObservedStateChange(active = false))
        assertFalse(tracker.isAvmActive)
    }
}
