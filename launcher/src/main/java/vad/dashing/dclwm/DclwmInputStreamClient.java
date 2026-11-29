package vad.dashing.dclwm;

import android.net.LocalSocket;
import android.net.LocalSocketAddress;
import android.os.SystemClock;
import android.util.Log;
import android.view.KeyEvent;
import android.view.MotionEvent;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataOutputStream;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.util.ArrayDeque;

/**
 * Persistent binary input stream client to {@code dclwm} ({@link Protocol#INPUT_STREAM_CMD}).
 *
 * All socket I/O runs on a single dedicated background writer thread so touch handling
 * on the Android Main Thread never blocks. Consecutive {@code ACTION_MOVE} events for the
 * same display are coalesced so input never builds up latency.
 */
public final class DclwmInputStreamClient {
    private static final String TAG = "DclwmInputStream";
    private static final Charset UTF8 = Charset.forName("UTF-8");
    private static final int MAX_POINTERS = 10;
    private static final int MAX_QUEUE_SIZE = 128;
    private static final int CONNECT_TIMEOUT_MS = 1500;
    private static final long RECONNECT_BACKOFF_MS = 500L;

    private static final class Packet {
        final int type;
        final int displayId;
        final int action;
        final int keyCode;
        final long downTime;
        final long eventTime;
        final int metaState;
        final int source;
        final int pointerCount;
        final int[] pointerIds;
        final float[] xs;
        final float[] ys;
        final float[] pressures;
        final float[] sizes;

        private Packet(
                int type,
                int displayId,
                int action,
                int keyCode,
                long downTime,
                long eventTime,
                int metaState,
                int source,
                int pointerCount,
                int[] pointerIds,
                float[] xs,
                float[] ys,
                float[] pressures,
                float[] sizes) {
            this.type = type;
            this.displayId = displayId;
            this.action = action;
            this.keyCode = keyCode;
            this.downTime = downTime;
            this.eventTime = eventTime;
            this.metaState = metaState;
            this.source = source;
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
                    Protocol.INPUT_PACKET_MOTION,
                    displayId,
                    ev.getAction(),
                    0,
                    ev.getDownTime(),
                    ev.getEventTime(),
                    ev.getMetaState(),
                    ev.getSource(),
                    count,
                    ids,
                    xs,
                    ys,
                    pressures,
                    sizes);
        }

        static Packet key(int displayId, int action, int keyCode, long downTime, long eventTime) {
            return new Packet(
                    Protocol.INPUT_PACKET_KEY,
                    displayId,
                    action,
                    keyCode,
                    downTime,
                    eventTime,
                    0,
                    0,
                    0,
                    null,
                    null,
                    null,
                    null,
                    null);
        }

        static Packet evict(int displayId) {
            return new Packet(
                    Protocol.INPUT_PACKET_EVICT_DISPLAY,
                    displayId,
                    0,
                    0,
                    0L,
                    0L,
                    0,
                    0,
                    0,
                    null,
                    null,
                    null,
                    null,
                    null);
        }
    }

    private final Object queueLock = new Object();
    private final ArrayDeque<Packet> queue = new ArrayDeque<Packet>();
    private Thread writerThread;
    private volatile boolean started = false;
    private LocalSocket socket;
    private DataOutputStream out;
    private long lastConnectAttemptMs = 0L;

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
        long now = SystemClock.uptimeMillis();
        enqueue(Packet.key(displayId, KeyEvent.ACTION_DOWN, keyCode, now, now), false);
        enqueue(Packet.key(displayId, KeyEvent.ACTION_UP, keyCode, now, now + 10L), false);
    }

    public void evictDisplay(int displayId) {
        if (displayId <= 0) {
            return;
        }
        enqueue(Packet.evict(displayId), false);
    }

    public void close() {
        synchronized (queueLock) {
            started = false;
            queue.clear();
            queueLock.notifyAll();
        }
        closeSocketQuietly();
    }

    private void enqueue(Packet packet, boolean isMove) {
        synchronized (queueLock) {
            ensureWriterStartedLocked();
            if (isMove && !queue.isEmpty()) {
                Packet last = queue.peekLast();
                if (last != null
                        && last.type == Protocol.INPUT_PACKET_MOTION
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
        }, "dclwm-input-writer");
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
            if (!writePacket(packet)) {
                // One fast reconnect retry for non-MOVE packets (e.g. ACTION_DOWN / KEY)
                if (!(packet.type == Protocol.INPUT_PACKET_MOTION
                        && (packet.action & MotionEvent.ACTION_MASK) == MotionEvent.ACTION_MOVE)) {
                    writePacket(packet);
                }
            }
        }
        closeSocketQuietly();
    }

    private boolean writePacket(Packet p) {
        if (!ensureConnected()) {
            return false;
        }
        try {
            DataOutputStream dos = this.out;
            if (dos == null) {
                return false;
            }
            dos.writeByte(p.type);
            if (p.type == Protocol.INPUT_PACKET_MOTION) {
                dos.writeInt(p.displayId);
                dos.writeInt(p.action);
                dos.writeLong(p.downTime);
                dos.writeLong(p.eventTime);
                dos.writeInt(p.metaState);
                dos.writeInt(p.source);
                dos.writeInt(p.pointerCount);
                for (int i = 0; i < p.pointerCount; i++) {
                    dos.writeInt(p.pointerIds[i]);
                    dos.writeFloat(p.xs[i]);
                    dos.writeFloat(p.ys[i]);
                    dos.writeFloat(p.pressures[i]);
                    dos.writeFloat(p.sizes[i]);
                }
            } else if (p.type == Protocol.INPUT_PACKET_KEY) {
                dos.writeInt(p.displayId);
                dos.writeInt(p.action);
                dos.writeInt(p.keyCode);
                dos.writeLong(p.downTime);
                dos.writeLong(p.eventTime);
            } else if (p.type == Protocol.INPUT_PACKET_EVICT_DISPLAY) {
                dos.writeInt(p.displayId);
            }
            dos.flush();
            return true;
        } catch (Exception err) {
            Log.w(TAG, "writePacket failed, reconnecting: " + err.getMessage());
            closeSocketQuietly();
            return false;
        }
    }

    private boolean ensureConnected() {
        if (socket != null && out != null) {
            return true;
        }
        long now = SystemClock.uptimeMillis();
        if (now - lastConnectAttemptMs < RECONNECT_BACKOFF_MS) {
            return false;
        }
        lastConnectAttemptMs = now;
        LocalSocket s = new LocalSocket();
        try {
            s.connect(new LocalSocketAddress(Protocol.SOCKET, LocalSocketAddress.Namespace.ABSTRACT));
            s.setSoTimeout(CONNECT_TIMEOUT_MS);
            BufferedOutputStream bos = new BufferedOutputStream(s.getOutputStream(), 4096);
            bos.write((Protocol.INPUT_STREAM_CMD + "\n").getBytes(UTF8));
            bos.flush();
            String resp = readLine(new BufferedInputStream(s.getInputStream()));
            if (!"OK".equals(resp)) {
                Log.w(TAG, "INPUT_STREAM handshake failed: " + resp);
                s.close();
                return false;
            }
            s.setSoTimeout(0);
            this.socket = s;
            this.out = new DataOutputStream(bos);
            Log.i(TAG, "Connected persistent INPUT_STREAM to dclwm");
            return true;
        } catch (Exception err) {
            Log.w(TAG, "Failed connecting INPUT_STREAM: " + err.getMessage());
            try {
                s.close();
            } catch (Exception ignored) {
            }
            return false;
        }
    }

    private void closeSocketQuietly() {
        DataOutputStream dos = this.out;
        this.out = null;
        LocalSocket s = this.socket;
        this.socket = null;
        if (dos != null) {
            try {
                dos.close();
            } catch (Exception ignored) {
            }
        }
        if (s != null) {
            try {
                s.close();
            } catch (Exception ignored) {
            }
        }
    }

    private static String readLine(InputStream in) throws Exception {
        StringBuilder sb = new StringBuilder();
        while (sb.length() < 128) {
            int b = in.read();
            if (b < 0 || b == '\n') {
                break;
            }
            if (b != '\r') {
                sb.append((char) b);
            }
        }
        return sb.toString().trim();
    }
}
