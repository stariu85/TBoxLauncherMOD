package vad.dashing.dclwm;

import android.os.IBinder;
import android.os.Parcel;
import android.os.SystemClock;
import android.util.Log;
import android.view.MotionEvent;

import java.util.ArrayDeque;

/**
 * Asynchronous FIFO Binder client for forwarding touch and key events to the uid=1000
 * {@code VdAgent}. All Binder transactions execute synchronously on a single daemon writer
 * thread so UI touch events never block and event ordering is strictly preserved, while
 * consecutive {@code ACTION_MOVE} events for the same display are coalesced.
 */
public final class VdAgentInputClient {
    private static final String TAG = "VdAgentInputClient";
    private static final int MAX_POINTERS = 10;
    private static final int MAX_QUEUE_SIZE = 128;

    public interface BinderSupplier {
        IBinder getBinder();
    }

    public interface FocusResultListener {
        void onFocusResult(int displayId, boolean ok, String details);
    }

    private static final class Packet {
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
            long now = SystemClock.uptimeMillis();
            return new Packet(
                    Protocol.VD_TX_FORWARD_KEY,
                    displayId,
                    0,
                    keyCode,
                    now,
                    now,
                    0,
                    0,
                    null,
                    null,
                    null,
                    null,
                    null);
        }

        static Packet focusDisplay(int displayId) {
            long now = SystemClock.uptimeMillis();
            return new Packet(
                    Protocol.VD_TX_FOCUS_DISPLAY,
                    displayId,
                    0,
                    0,
                    now,
                    now,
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
    private final Object queueLock = new Object();
    private final ArrayDeque<Packet> queue = new ArrayDeque<Packet>();
    private Thread writerThread;
    private volatile boolean started = false;
    private volatile FocusResultListener focusResultListener;

    public VdAgentInputClient(BinderSupplier binderSupplier) {
        this.binderSupplier = binderSupplier;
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
        if (displayId <= 0) {
            return;
        }
        enqueue(Packet.focusDisplay(displayId), false);
    }

    public void close() {
        synchronized (queueLock) {
            started = false;
            queue.clear();
            queueLock.notifyAll();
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
            dispatchPacket(packet);
        }
    }

    private void dispatchPacket(Packet p) {
        IBinder binder = binderSupplier.getBinder();
        if (binder == null || !binder.isBinderAlive()) {
            if (p.txCode == Protocol.VD_TX_FOCUS_DISPLAY) {
                notifyFocusResult(p.displayId, false, "binder_unavailable binderNull=" + (binder == null));
            }
            if (p.txCode == Protocol.VD_TX_FORWARD_KEY
                    || p.txCode == Protocol.VD_TX_FOCUS_DISPLAY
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
            } else if (p.txCode == Protocol.VD_TX_FOCUS_DISPLAY) {
                data.writeInt(p.displayId);
            }
            boolean transacted = binder.transact(p.txCode, data, reply, 0);
            if (transacted) {
                reply.readException();
                boolean ok = reply.readInt() != 0;
                if (p.txCode == Protocol.VD_TX_FOCUS_DISPLAY) {
                    String details = reply.dataAvail() > 0 ? reply.readString() : "";
                    notifyFocusResult(p.displayId, ok, details != null ? details : "");
                }
                if (!ok && (p.txCode == Protocol.VD_TX_FORWARD_KEY
                        || p.txCode == Protocol.VD_TX_FOCUS_DISPLAY
                        || (p.action & MotionEvent.ACTION_MASK) == MotionEvent.ACTION_DOWN)) {
                    Log.w(TAG, "VdAgent rejected input tx=" + p.txCode + " displayId=" + p.displayId);
                }
            } else {
                if (p.txCode == Protocol.VD_TX_FOCUS_DISPLAY) {
                    notifyFocusResult(p.displayId, false, "transact_returned_false");
                }
                Log.w(TAG, "VdAgent transact returned false tx=" + p.txCode + " displayId=" + p.displayId);
            }
        } catch (Exception err) {
            if (p.txCode == Protocol.VD_TX_FOCUS_DISPLAY) {
                notifyFocusResult(
                        p.displayId,
                        false,
                        "transact_exception:" + err.getClass().getSimpleName() + ":" + err.getMessage());
            }
            Log.w(TAG, "VdAgent transact failed tx=" + p.txCode + " displayId=" + p.displayId + ": " + err.getMessage());
        } finally {
            reply.recycle();
            data.recycle();
        }
    }

    private void notifyFocusResult(int displayId, boolean ok, String details) {
        FocusResultListener listener = focusResultListener;
        if (listener != null) {
            listener.onFocusResult(displayId, ok, details);
        }
    }
}
