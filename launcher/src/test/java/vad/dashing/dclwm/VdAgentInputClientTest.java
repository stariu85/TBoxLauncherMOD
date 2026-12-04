package vad.dashing.dclwm;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

public final class VdAgentInputClientTest {

    @Test
    public void slowFocusDoesNotBlockInputQueue() throws Exception {
        final CountDownLatch focusEntered = new CountDownLatch(1);
        final CountDownLatch releaseFocus = new CountDownLatch(1);
        final CountDownLatch keyDispatched = new CountDownLatch(1);
        final AtomicReference<String> focusThreadName = new AtomicReference<>();
        final AtomicReference<String> inputThreadName = new AtomicReference<>();

        VdAgentInputClient client = new VdAgentInputClient(null, new VdAgentInputClient.Transport() {
            @Override
            public void dispatchInput(VdAgentInputClient.Packet packet) {
                inputThreadName.set(Thread.currentThread().getName());
                if (packet.txCode == Protocol.VD_TX_FORWARD_KEY && packet.displayId == 4 && packet.keyCode == 4) {
                    keyDispatched.countDown();
                }
            }

            @Override
            public void dispatchFocus(int displayId, int focusFlags) {
                focusThreadName.set(Thread.currentThread().getName());
                focusEntered.countDown();
                try {
                    assertTrue(releaseFocus.await(5, TimeUnit.SECONDS));
                } catch (InterruptedException ignored) {
                }
            }
        });

        try {
            client.focusDisplay(4);
            assertTrue("focus worker did not start", focusEntered.await(2, TimeUnit.SECONDS));

            // While focusDisplay is blocked, input must still be dispatched immediately.
            client.sendKeyClick(4, 4);
            assertTrue("key input was blocked by focusDisplay", keyDispatched.await(1, TimeUnit.SECONDS));
            assertEquals("dclwm-vd-focus", focusThreadName.get());
            assertEquals("dclwm-vd-input", inputThreadName.get());
        } finally {
            releaseFocus.countDown();
            client.close();
        }
    }

    @Test
    public void rapidFocusRequestsCoalesceToLatestAndPreserveRefreshForSameDisplay() throws Exception {
        final CountDownLatch firstFocusEntered = new CountDownLatch(1);
        final CountDownLatch releaseFirstFocus = new CountDownLatch(1);
        final CountDownLatch secondFocusDone = new CountDownLatch(1);
        final List<String> recorded = Collections.synchronizedList(new ArrayList<>());

        VdAgentInputClient client = new VdAgentInputClient(null, new VdAgentInputClient.Transport() {
            @Override
            public void dispatchInput(VdAgentInputClient.Packet packet) {
            }

            @Override
            public void dispatchFocus(int displayId, int focusFlags) {
                recorded.add(displayId + ":" + focusFlags);
                if (recorded.size() == 1) {
                    firstFocusEntered.countDown();
                    try {
                        assertTrue(releaseFirstFocus.await(5, TimeUnit.SECONDS));
                    } catch (InterruptedException ignored) {
                    }
                } else {
                    secondFocusDone.countDown();
                }
            }
        });

        try {
            client.focusDisplay(1, false);
            assertTrue(firstFocusEntered.await(2, TimeUnit.SECONDS));

            // Queue multiple switches while display 1 focus is in flight:
            // display 2 (stale) -> display 4 with refresh -> display 4 without refresh (should keep refresh!).
            client.focusDisplay(2, true);
            client.focusDisplay(4, true);
            client.focusDisplay(4, false);

            releaseFirstFocus.countDown();
            assertTrue(secondFocusDone.await(2, TimeUnit.SECONDS));
            assertEquals(2, recorded.size());
            assertEquals("1:0", recorded.get(0));
            assertEquals("4:" + VdAgentInputClient.FOCUS_FLAG_REFRESH_CACHE, recorded.get(1));
        } finally {
            releaseFirstFocus.countDown();
            client.close();
        }
    }
}
