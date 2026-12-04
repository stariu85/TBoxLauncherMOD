package vad.dashing.dclwm;

import android.os.IBinder;
import android.os.Parcel;
import android.util.Log;
import android.view.MotionEvent;

import java.util.ArrayDeque;

/**
 * Asynchronous FIFO Binder client for forwarding touch and key events to the uid=1000
 * {@code VdAgent}. Touch and key transactions execute synchronously on {@code dclwm-vd-input}
 * so UI input never blocks and event ordering is strictly preserved, while consecutive
 * {@code ACTION_MOVE} events for the same display are coalesced.
 *
 * <p>{@code VD_TX_FOCUS_DISPLAY} runs on a separate dedicated {@code dclwm-vd-focus} worker
 * with a single coalesced latest-target slot so slow ActivityManager focus transitions never
 * stall touch or key injection.
 */
public final class VdAgentInputClient {
    private static final String TAG = "VdAgentInputClient";
    private static final int MAX_POINTERS = 10;
    private static final int MAX_QUEUE_SIZE = 128;
    public static final int FOCUS_FLAG_REFRESH_CACHE = 1;

    public interface BinderSupplier {
        IBinder getBinder();
    }

    public interface FocusResultListener {
        void onFocusResult(int displayId, boolean ok, String details);
    }

    interface Transport {
        void dispatchInput(Packet packet);

        void dispatchFocus(int displayId, int focusFlags);
    }

    static final class Packet {
        final int txCode;
        final int displayId;
        final int action;
        final int keyCode;
        final long downTime;
        final long eventTime;
        final int metaState;
        final int pointerCount;
        final int[] pointerIds;
        final float[] xs;
        final float[] ys;
        final float[] pressures;
        final float[] sizes;

        private Packet(
                int txCode,
                int displayId,
                int action,
                int keyCode,
                long downTime,
                long eventTime,
                int metaState,
                int pointerCount,
                int[] pointerIds,
                float[] xs,
                float[] ys,
                float[] pressures,
                float[] sizes) {
            this.txCode = txCode;
            this.displayId = displayId;
            this.action = action;
            this.keyCode = keyCode;
            this.downTime = downTime;
            this.eventTime = eventTime;
            this.metaState = metaState;
            this.pointerCount = pointerCount;
            this.pointerIds = pointerIds;
            this.xs = xs;
            this.ys = ys;
            this.pressures = pressures;
            this.sizes = sizes;
        }

        static Packet motion(int displayId, MotionEvent ev, float scaleX, float scaleY) {
            int count = Math.min(ev.getPointerCount(), MAX_POINTERS);
            int[] ids = new int[count];
            float[] xs = new float[count];
            float[] ys = new float[count];
            float[] pressures = new float[count];
            float[] sizes = new float[count];
            for (int i = 0; i < count; i++) {
                ids[i] = ev.getPointerId(i);
                xs[i] = ev.getX(i) * scaleX;
                ys[i] = ev.getY(i) * scaleY;
                pressures[i] = ev.getPressure(i);
                sizes[i] = ev.getSize(i);
            }
            return new Packet(
                    Protocol.VD_TX_FORWARD_MOTION,
                    displayId,
                    ev.getAction(),
                    0,
                    ev.getDownTime(),
                    ev.getEventTime(),
                    ev.getMetaState(),
                    count,
                    ids,
                    xs,
                    ys,
                    pressures,
                    sizes);
        }

        static Packet key(int displayId, int keyCode) {
            return new Packet(
                    Protocol.VD_TX_FORWARD_KEY,
                    displayId,
                    0,
                    keyCode,
                    0L,
                    0L,
                    0,
                    0,
                    null,
                    null,
                    null,
                    null,
                    null);
        }
    }

    private final BinderSupplier binderSupplier;
    private final Transport transport;
    private final Object queueLock = new Object();
    private final ArrayDeque<Packet> queue = new ArrayDeque<Packet>();
    private Thread writerThread;
    private volatile boolean started = false;
    private final Object focusLock = new Object();
    private Thread focusThread;
    private volatile boolean focusStarted = false;
    private int pendingFocusDisplayId = -1;
    private int pendingFocusFlags = 0;
    private volatile FocusResultListener focusResultListener;

    public VdAgentInputClient(BinderSupplier binderSupplier) {
        this(binderSupplier, null);
    }

    VdAgentInputClient(BinderSupplier binderSupplier, Transport customTransport) {
        this.binderSupplier = binderSupplier;
        this.transport = customTransport != null ? customTransport : new BinderTransport();
    }

    public void setFocusResultListener(FocusResultListener listener) {
        this.focusResultListener = listener;
    }

    public void sendMotionEvent(int displayId, MotionEvent ev, float scaleX, float scaleY) {
        if (displayId <= 0 || ev == null) {
            return;
        }
        Packet packet = Packet.motion(displayId, ev, scaleX, scaleY);
        enqueue(packet, ev.getActionMasked() == MotionEvent.ACTION_MOVE);
    }

    public void sendKeyClick(int displayId, int keyCode) {
        if (displayId <= 0 || keyCode <= 0) {
            return;
        }
        enqueue(Packet.key(displayId, keyCode), false);
    }

    public void focusDisplay(int displayId) {
        focusDisplay(displayId, false);
    }

    public void focusDisplay(int displayId, boolean refreshCache) {
        if (displayId <= 0) {
            return;
        }
        int flags = refreshCache ? FOCUS_FLAG_REFRESH_CACHE : 0;
        synchronized (focusLock) {
            ensureFocusWorkerStartedLocked();
            if (pendingFocusDisplayId == displayId) {
                pendingFocusFlags |= flags;
            } else {
                pendingFocusDisplayId = displayId;
                pendingFocusFlags = flags;
            }
            focusLock.notifyAll();
        }
    }

    public void close() {
        synchronized (queueLock) {
            started = false;
            queue.clear();
            queueLock.notifyAll();
        }
        synchronized (focusLock) {
            focusStarted = false;
            pendingFocusDisplayId = -1;
            pendingFocusFlags = 0;
            focusLock.notifyAll();
        }
    }

    private void enqueue(Packet packet, boolean isMove) {
        synchronized (queueLock) {
            ensureWriterStartedLocked();
            if (isMove && !queue.isEmpty()) {
                Packet last = queue.peekLast();
                if (last != null
                        && last.txCode == Protocol.VD_TX_FORWARD_MOTION
                        && last.displayId == packet.displayId
                        && (last.action & MotionEvent.ACTION_MASK) == MotionEvent.ACTION_MOVE) {
                    queue.removeLast();
                }
            }
            if (queue.size() >= MAX_QUEUE_SIZE) {
                queue.pollFirst();
            }
            queue.addLast(packet);
            queueLock.notifyAll();
        }
    }

    private void ensureWriterStartedLocked() {
        if (started && writerThread != null && writerThread.isAlive()) {
            return;
        }
        started = true;
        writerThread = new Thread(new Runnable() {
            @Override
            public void run() {
                runWriterLoop();
            }
        }, "dclwm-vd-input");
        writerThread.setDaemon(true);
        writerThread.start();
    }

    private void ensureFocusWorkerStartedLocked() {
        if (focusStarted && focusThread != null && focusThread.isAlive()) {
            return;
        }
        focusStarted = true;
        focusThread = new Thread(new Runnable() {
            @Override
            public void run() {
                runFocusLoop();
            }
        }, "dclwm-vd-focus");
        focusThread.setDaemon(true);
        focusThread.start();
    }

    private void runWriterLoop() {
        while (true) {
            Packet packet;
            synchronized (queueLock) {
                while (started && queue.isEmpty()) {
                    try {
                        queueLock.wait();
                    } catch (InterruptedException ignored) {
                        if (!started) {
                            break;
                        }
                    }
                }
                if (!started) {
                    break;
                }
                packet = queue.pollFirst();
            }
            if (packet == null) {
                continue;
            }
            transport.dispatchInput(packet);
        }
    }

    private void runFocusLoop() {
        while (true) {
            int displayId;
            int flags;
            synchronized (focusLock) {
                while (focusStarted && pendingFocusDisplayId <= 0) {
                    try {
                        focusLock.wait();
                    } catch (InterruptedException ignored) {
                        if (!focusStarted) {
                            break;
                        }
                    }
                }
                if (!focusStarted) {
                    break;
                }
                displayId = pendingFocusDisplayId;
                flags = pendingFocusFlags;
                pendingFocusDisplayId = -1;
                pendingFocusFlags = 0;
            }
            if (displayId <= 0) {
                continue;
            }
            transport.dispatchFocus(displayId, flags);
        }
    }

    private final class BinderTransport implements Transport {
        @Override
        public void dispatchInput(Packet p) {
            IBinder binder = binderSupplier.getBinder();
            if (binder == null || !binder.isBinderAlive()) {
                if (p.txCode == Protocol.VD_TX_FORWARD_KEY
                        || (p.action & MotionEvent.ACTION_MASK) == MotionEvent.ACTION_DOWN) {
                    Log.w(TAG, "Cannot dispatch input: VdAgent binder unavailable");
                }
                return;
            }
            Parcel data = Parcel.obtain();
            Parcel reply = Parcel.obtain();
            try {
                data.writeInterfaceToken(Protocol.VD_BINDER_DESCRIPTOR);
                if (p.txCode == Protocol.VD_TX_FORWARD_MOTION) {
                    data.writeInt(p.displayId);
                    data.writeInt(p.action);
                    data.writeLong(p.downTime);
                    data.writeLong(p.eventTime);
                    data.writeInt(p.metaState);
                    data.writeInt(p.pointerCount);
                    for (int i = 0; i < p.pointerCount; i++) {
                        data.writeInt(p.pointerIds[i]);
                        data.writeFloat(p.xs[i]);
                        data.writeFloat(p.ys[i]);
                        data.writeFloat(p.pressures[i]);
                        data.writeFloat(p.sizes[i]);
                    }
                } else if (p.txCode == Protocol.VD_TX_FORWARD_KEY) {
                    data.writeInt(p.displayId);
                    data.writeInt(p.keyCode);
                }
                boolean transacted = binder.transact(p.txCode, data, reply, 0);
                if (transacted) {
                    reply.readException();
                    boolean ok = reply.readInt() != 0;
                    if (!ok && (p.txCode == Protocol.VD_TX_FORWARD_KEY
                            || (p.action & MotionEvent.ACTION_MASK) == MotionEvent.ACTION_DOWN)) {
                        Log.w(TAG, "VdAgent rejected input tx=" + p.txCode + " displayId=" + p.displayId);
                    }
                } else {
                    Log.w(TAG, "VdAgent transact returned false tx=" + p.txCode + " displayId=" + p.displayId);
                }
            } catch (Exception err) {
                Log.w(TAG, "VdAgent transact failed tx=" + p.txCode + " displayId=" + p.displayId + ": " + err.getMessage());
            } finally {
                reply.recycle();
                data.recycle();
            }
        }

        @Override
        public void dispatchFocus(int displayId, int focusFlags) {
            IBinder binder = binderSupplier.getBinder();
            if (binder == null || !binder.isBinderAlive()) {
                notifyFocusResult(displayId, false, "binder_unavailable binderNull=" + (binder == null));
                Log.w(TAG, "Cannot dispatch focus: VdAgent binder unavailable");
                return;
            }
            Parcel data = Parcel.obtain();
            Parcel reply = Parcel.obtain();
            try {
                data.writeInterfaceToken(Protocol.VD_BINDER_DESCRIPTOR);
                data.writeInt(displayId);
                data.writeInt(focusFlags);
                boolean transacted = binder.transact(Protocol.VD_TX_FOCUS_DISPLAY, data, reply, 0);
                if (transacted) {
                    reply.readException();
                    boolean ok = reply.readInt() != 0;
                    String details = reply.dataAvail() > 0 ? reply.readString() : "";
                    notifyFocusResult(displayId, ok, details != null ? details : "");
                    if (!ok) {
                        Log.w(TAG, "VdAgent rejected focus displayId=" + displayId);
                    }
                } else {
                    notifyFocusResult(displayId, false, "transact_returned_false");
                    Log.w(TAG, "VdAgent focus transact returned false displayId=" + displayId);
                }
            } catch (Exception err) {
                notifyFocusResult(
                        displayId,
                        false,
                        "transact_exception:" + err.getClass().getSimpleName() + ":" + err.getMessage());
                Log.w(TAG, "VdAgent focus transact failed displayId=" + displayId + ": " + err.getMessage());
            } finally {
                reply.recycle();
                data.recycle();
            }
        }
    }

    private void notifyFocusResult(int displayId, boolean ok, String details) {
        FocusResultListener listener = focusResultListener;
        if (listener != null) {
            listener.onFocusResult(displayId, ok, details);
        }
    }
}
