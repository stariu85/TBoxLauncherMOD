package vad.dashing.dclwm;

import android.content.Context;
import android.content.ContextWrapper;
import android.hardware.display.VirtualDisplay;
import android.media.projection.MediaProjection;
import android.net.Credentials;
import android.net.LocalServerSocket;
import android.net.LocalSocket;
import android.os.Binder;
import android.os.Bundle;
import android.os.DeadObjectException;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Parcel;
import android.os.Process;
import android.os.RemoteException;
import android.system.Os;
import android.view.Display;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.Surface;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.Charset;

/**
 * UID 1000 (system) child daemon spawned by {@link Helper}.
 *
 * <p>On Android 9, {@code InputManagerService.createInputForwarder(displayId)} requires both
 * {@code INJECT_EVENTS} permission and {@code callingUid == displayInfo.ownerUid}. Running this
 * agent under {@code uid=1000} allows creating {@link VirtualDisplay} instances with
 * {@code ownerUid=1000} and {@code packageName="android"}, and forwarding touch/key events into
 * them via {@link InputBridge}.
 */
public final class VdAgent {
    private static final Charset UTF8 = Charset.forName("UTF-8");
    private static final int SYSTEM_UID = 1000;
    private static final int MAX_SLOTS = 10;
    private static final int MAX_POINTERS = 10;
    private static final int SOCKET_TIMEOUT_MS = 2000;
    private static final int VIRTUAL_DISPLAY_FLAG_PUBLIC = 1;
    private static final int VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY = 1 << 3;
    private static final int VIRTUAL_DISPLAY_FLAG_SUPPORTS_TOUCH = 1 << 6;

    private static final class SlotState {
        final int index;
        final String displayName;
        VirtualDisplay virtualDisplay;
        int displayId = -1;
        int width;
        int height;
        int densityDpi;
        Surface currentSurface;

        SlotState(int index, String displayName) {
            this.index = index;
            this.displayName = displayName;
        }
    }

    private static final class MotionScratch {
        final MotionEvent.PointerProperties[] props = new MotionEvent.PointerProperties[MAX_POINTERS];
        final MotionEvent.PointerCoords[] coords = new MotionEvent.PointerCoords[MAX_POINTERS];

        MotionScratch() {
            for (int i = 0; i < MAX_POINTERS; i++) {
                props[i] = new MotionEvent.PointerProperties();
                coords[i] = new MotionEvent.PointerCoords();
            }
        }
    }

    private final Object lock = new Object();
    private final SlotState[] slots = new SlotState[]{
            new SlotState(0, "dcl_vd_primary"),
            new SlotState(1, "dcl_vd_secondary"),
            new SlotState(2, "dcl_vd_app_2"),
            new SlotState(3, "dcl_vd_app_3"),
            new SlotState(4, "dcl_vd_app_4"),
            new SlotState(5, "dcl_vd_app_5"),
            new SlotState(6, "dcl_vd_app_6"),
            new SlotState(7, "dcl_vd_app_7"),
            new SlotState(8, "dcl_vd_app_8"),
            new SlotState(9, "dcl_vd_app_9")
    };
    private final InputBridge inputBridge = new InputBridge();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ThreadLocal<MotionScratch> motionScratch = new ThreadLocal<MotionScratch>() {
        @Override
        protected MotionScratch initialValue() {
            return new MotionScratch();
        }
    };
    private final Context androidPackageContext = new ContextWrapper(null) {
        @Override
        public String getPackageName() {
            return "android";
        }

        @SuppressWarnings("unused")
        public String getOpPackageName() {
            return "android";
        }

        @SuppressWarnings("unused")
        public String getAttributionTag() {
            return null;
        }
    };
    private final VdAgentBinder agentBinder = new VdAgentBinder();

    private volatile int cachedLauncherUid = -1;
    private IBinder linkedClientToken;
    private IBinder.DeathRecipient clientDeathRecipient;

    public static void main(String[] args) {
        writePid();
        dropToSystemUid();
        if (Process.myUid() != SYSTEM_UID) {
            System.err.println("vdagent failed to drop uid, current=" + Process.myUid());
            System.exit(1);
            return;
        }
        if (Looper.myLooper() == null) {
            Looper.prepareMainLooper();
        }
        final VdAgent agent = new VdAgent();
        final LocalServerSocket server;
        try {
            server = new LocalServerSocket(Protocol.VD_SOCKET);
        } catch (Exception error) {
            System.err.println("vdagent bind failed: " + error.getMessage());
            System.exit(1);
            return;
        }
        System.err.println("vdagent listening uid=" + Process.myUid() + " pid=" + Process.myPid());

        Thread socketThread = new Thread(new Runnable() {
            @Override
            public void run() {
                agent.serveLoop(server);
            }
        }, "dclwm-vd-ctl");
        socketThread.setDaemon(true);
        socketThread.start();

        Thread initialPush = new Thread(new Runnable() {
            @Override
            public void run() {
                String res = agent.pushBinderToLauncher();
                System.err.println("vdagent initial pushBinder: " + res.trim());
            }
        }, "dclwm-vd-init-push");
        initialPush.setDaemon(true);
        initialPush.start();

        Looper.loop();
    }

    private static void dropToSystemUid() {
        if (Process.myUid() == SYSTEM_UID) {
            return;
        }
        try {
            Os.setgid(SYSTEM_UID);
            Os.setuid(SYSTEM_UID);
        } catch (Throwable err) {
            System.err.println("vdagent Os.setuid failed: " + unwrap(err));
            try {
                Method setGid = Process.class.getDeclaredMethod("setGid", int.class);
                setGid.setAccessible(true);
                setGid.invoke(null, SYSTEM_UID);
                Method setUid = Process.class.getDeclaredMethod("setUid", int.class);
                setUid.setAccessible(true);
                setUid.invoke(null, SYSTEM_UID);
            } catch (Throwable fallbackErr) {
                System.err.println("vdagent Process.setUid fallback failed: " + unwrap(fallbackErr));
            }
        }
    }

    private static void writePid() {
        FileOutputStream out = null;
        try {
            File f = new File(Protocol.VD_PID_FILE);
            out = new FileOutputStream(f);
            out.write(Integer.toString(Process.myPid()).getBytes(UTF8));
            out.write('\n');
            out.flush();
            f.setReadable(true, false);
        } catch (Exception error) {
            System.err.println("vdagent pid write failed: " + error.getMessage());
        } finally {
            if (out != null) {
                try {
                    out.close();
                } catch (Exception ignored) {
                }
            }
        }
    }

    private void serveLoop(LocalServerSocket server) {
        while (true) {
            LocalSocket client = null;
            try {
                client = server.accept();
                client.setSoTimeout(SOCKET_TIMEOUT_MS);
                int peer = peerUid(client);
                if (peer != 0 && peer != SYSTEM_UID) {
                    writeResponse(client, "ERR forbidden\n");
                    continue;
                }
                String cmd = readLine(new BufferedInputStream(client.getInputStream())).trim();
                if ("PING".equals(cmd)) {
                    writeResponse(client, "OK " + Protocol.VERSION + "\n");
                } else if ("PUSH_BINDER".equals(cmd)) {
                    String resp = pushBinderToLauncher();
                    writeResponse(client, resp);
                    if (isDeadSystemResponse(resp)) {
                        try {
                            client.close();
                        } catch (Exception ignored) {
                        }
                        client = null;
                        System.err.println("vdagent fatal dead system binder on PUSH_BINDER -> exiting for restart");
                        System.err.flush();
                        System.exit(10);
                    }
                } else {
                    writeResponse(client, "ERR unknown\n");
                }
            } catch (Exception error) {
                System.err.println("vdagent ctl error: " + error.getMessage());
            } finally {
                if (client != null) {
                    try {
                        client.close();
                    } catch (Exception ignored) {
                    }
                }
            }
        }
    }

    private static void writeResponse(LocalSocket client, String resp) throws Exception {
        OutputStream out = client.getOutputStream();
        out.write(resp.getBytes(UTF8));
        try {
            client.shutdownOutput();
        } catch (Exception ignored) {
        }
    }

    private static int peerUid(LocalSocket client) {
        try {
            Credentials creds = client.getPeerCredentials();
            return creds == null ? -1 : creds.getUid();
        } catch (Exception ignored) {
            return -1;
        }
    }

    private static String readLine(InputStream in) throws Exception {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        while (buf.size() < 256) {
            int b = in.read();
            if (b < 0 || b == '\n') {
                break;
            }
            if (b != '\r') {
                buf.write(b);
            }
        }
        return new String(buf.toByteArray(), UTF8);
    }

    String pushBinderToLauncher() {
        Object iam = null;
        IBinder token = new Binder();
        boolean acquired = false;
        try {
            Class<?> amClass = Class.forName("android.app.ActivityManager");
            iam = amClass.getMethod("getService").invoke(null);
            if (iam == null) {
                return "ERR iam_null\n";
            }
            Object holder = invokeGetContentProviderExternal(iam, Protocol.VD_PROVIDER_AUTHORITY, token);
            if (holder == null) {
                return "ERR holder_null\n";
            }
            acquired = true;
            Field providerField = holder.getClass().getField("provider");
            providerField.setAccessible(true);
            Object provider = providerField.get(holder);
            if (provider == null) {
                return "ERR provider_null\n";
            }
            Bundle extras = new Bundle();
            extras.putBinder("vd_binder", agentBinder);
            extras.putInt("version", Protocol.VERSION);
            Bundle result = invokeContentProviderCall(
                    provider,
                    Protocol.VD_PROVIDER_AUTHORITY,
                    Protocol.VD_PROVIDER_METHOD,
                    extras);
            String status = result != null ? result.getString("status") : null;
            if ("ok".equals(status)) {
                System.err.println("vdagent pushBinder OK");
                return "OK\n";
            }
            String errCode = result != null ? result.getString("errorCode") : "null_result";
            String errMsg = result != null ? result.getString("message") : "";
            System.err.println("vdagent pushBinder rejected: " + errCode + " " + errMsg);
            return "ERR " + errCode + "\n";
        } catch (Throwable err) {
            Throwable root = unwrap(err);
            System.err.println("vdagent pushBinder exception: " + root);
            return "ERR " + root.getClass().getSimpleName() + "\n";
        } finally {
            if (acquired && iam != null) {
                try {
                    invokeRemoveContentProviderExternal(iam, Protocol.VD_PROVIDER_AUTHORITY, token);
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private static Object invokeGetContentProviderExternal(Object iam, String authority, IBinder token) throws Exception {
        Class<?> iface;
        try {
            iface = Class.forName("android.app.IActivityManager");
        } catch (Throwable ignored) {
            iface = iam.getClass();
        }
        Method[] methods = iface.getMethods();
        for (Method m : methods) {
            if (!"getContentProviderExternal".equals(m.getName())) {
                continue;
            }
            Class<?>[] p = m.getParameterTypes();
            if (p.length == 3 && p[0] == String.class && p[1] == int.class && p[2] == IBinder.class) {
                m.setAccessible(true);
                return m.invoke(iam, authority, 0, token);
            }
            if (p.length == 4 && p[0] == String.class && p[1] == int.class && p[2] == IBinder.class && p[3] == String.class) {
                m.setAccessible(true);
                return m.invoke(iam, authority, 0, token, "dclwm_vd");
            }
        }
        throw new NoSuchMethodException("IActivityManager.getContentProviderExternal");
    }

    private static void invokeRemoveContentProviderExternal(Object iam, String authority, IBinder token) throws Exception {
        Class<?> iface;
        try {
            iface = Class.forName("android.app.IActivityManager");
        } catch (Throwable ignored) {
            iface = iam.getClass();
        }
        for (Method m : iface.getMethods()) {
            if (!"removeContentProviderExternal".equals(m.getName())) {
                continue;
            }
            Class<?>[] p = m.getParameterTypes();
            if (p.length == 2 && p[0] == String.class && p[1] == IBinder.class) {
                m.setAccessible(true);
                m.invoke(iam, authority, token);
                return;
            }
        }
    }

    private static Bundle invokeContentProviderCall(
            Object provider,
            String authority,
            String methodName,
            Bundle extras) throws Exception {
        Class<?> iface;
        try {
            iface = Class.forName("android.content.IContentProvider");
        } catch (Throwable ignored) {
            iface = provider.getClass();
        }
        for (Method m : iface.getMethods()) {
            if (!"call".equals(m.getName())) {
                continue;
            }
            Class<?>[] p = m.getParameterTypes();
            if (p.length == 4
                    && p[0] == String.class && p[1] == String.class
                    && p[2] == String.class && p[3] == Bundle.class) {
                m.setAccessible(true);
                return (Bundle) m.invoke(provider, "android", methodName, null, extras);
            }
            if (p.length == 5
                    && p[0] == String.class && p[1] == String.class
                    && p[2] == String.class && p[3] == String.class && p[4] == Bundle.class) {
                m.setAccessible(true);
                return (Bundle) m.invoke(provider, "android", authority, methodName, null, extras);
            }
            if (p.length == 5
                    && p[1] == String.class && p[2] == String.class
                    && p[3] == String.class && p[4] == Bundle.class) {
                Object attrSource = buildAttributionSource(p[0]);
                if (attrSource != null) {
                    m.setAccessible(true);
                    return (Bundle) m.invoke(provider, attrSource, authority, methodName, null, extras);
                }
            }
        }
        throw new NoSuchMethodException("IContentProvider.call");
    }

    private static Object buildAttributionSource(Class<?> attrClass) {
        try {
            Class<?> builderCls = Class.forName("android.content.AttributionSource$Builder");
            Constructor<?> ctor = builderCls.getConstructor(int.class);
            Object builder = ctor.newInstance(SYSTEM_UID);
            Method setPkg = builderCls.getMethod("setPackageName", String.class);
            setPkg.invoke(builder, "android");
            Method build = builderCls.getMethod("build");
            Object result = build.invoke(builder);
            if (attrClass.isInstance(result)) {
                return result;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private int attachSurface(
            int slotIndex,
            IBinder clientToken,
            Surface surface,
            int width,
            int height,
            int densityDpi) {
        if (slotIndex < 0 || slotIndex >= MAX_SLOTS) {
            if (surface != null) {
                surface.release();
            }
            return -1;
        }
        int displayId;
        boolean newlyCreated = false;
        synchronized (lock) {
            linkClientDeathLocked(clientToken);
            SlotState slot = slots[slotIndex];
            Surface prevSurface = slot.currentSurface;
            if (slot.virtualDisplay == null) {
                VirtualDisplay created = createSystemVirtualDisplay(slot.displayName, width, height, densityDpi, surface);
                if (created == null) {
                    if (surface != null) {
                        surface.release();
                    }
                    System.err.println("vdagent createVirtualDisplay failed slot=" + slotIndex);
                    return -1;
                }
                slot.virtualDisplay = created;
                Display disp = created.getDisplay();
                slot.displayId = disp != null ? disp.getDisplayId() : -1;
                slot.width = width;
                slot.height = height;
                slot.densityDpi = densityDpi;
                slot.currentSurface = surface;
                displayId = slot.displayId;
                newlyCreated = true;
            } else {
                try {
                    slot.virtualDisplay.setSurface(surface);
                } catch (Throwable err) {
                    System.err.println("vdagent setSurface failed slot=" + slotIndex + ": " + unwrap(err));
                    exitIfSystemServerDead("attachSurface.setSurface", err);
                }
                slot.currentSurface = surface;
                if (slot.width != width || slot.height != height || slot.densityDpi != densityDpi) {
                    try {
                        slot.virtualDisplay.resize(width, height, densityDpi);
                    } catch (Throwable err) {
                        System.err.println("vdagent resize failed slot=" + slotIndex + ": " + unwrap(err));
                        exitIfSystemServerDead("attachSurface.resize", err);
                    }
                    slot.width = width;
                    slot.height = height;
                    slot.densityDpi = densityDpi;
                }
                if (prevSurface != null && prevSurface != surface) {
                    try {
                        prevSurface.release();
                    } catch (Throwable ignored) {
                    }
                }
                displayId = slot.displayId;
            }
        }
        if (displayId > 0) {
            Session.invalidateFocusTargetCache(displayId);
            if (newlyCreated) {
                Session.applyDontOverrideDisplayInfo(displayId);
                inputBridge.warmUp(displayId);
            }
            System.err.println("vdagent attachSurface slot=" + slotIndex + " displayId=" + displayId
                    + " " + width + "x" + height + "@" + densityDpi + " newlyCreated=" + newlyCreated);
        }
        return displayId;
    }

    private void setSurfaceNull(int slotIndex) {
        if (slotIndex < 0 || slotIndex >= MAX_SLOTS) {
            return;
        }
        int displayId;
        synchronized (lock) {
            SlotState slot = slots[slotIndex];
            displayId = slot.displayId;
            detachSurfaceLocked(slot);
        }
        if (displayId > 0) {
            Session.invalidateFocusTargetCache(displayId);
        }
    }

    private void resizeSlot(int slotIndex, int width, int height, int densityDpi) {
        if (slotIndex < 0 || slotIndex >= MAX_SLOTS) {
            return;
        }
        synchronized (lock) {
            SlotState slot = slots[slotIndex];
            if (slot.virtualDisplay == null) {
                return;
            }
            if (slot.width == width && slot.height == height && slot.densityDpi == densityDpi) {
                return;
            }
            try {
                slot.virtualDisplay.resize(width, height, densityDpi);
                slot.width = width;
                slot.height = height;
                slot.densityDpi = densityDpi;
                System.err.println("vdagent resize slot=" + slotIndex + " displayId=" + slot.displayId
                        + " -> " + width + "x" + height + "@" + densityDpi);
            } catch (Throwable err) {
                System.err.println("vdagent resize failed slot=" + slotIndex + ": " + unwrap(err));
                exitIfSystemServerDead("resizeSlot", err);
            }
        }
    }

    private void releaseSlot(int slotIndex) {
        if (slotIndex < 0 || slotIndex >= MAX_SLOTS) {
            return;
        }
        synchronized (lock) {
            releaseSlotLocked(slots[slotIndex]);
        }
        System.err.println("vdagent releaseSlot slot=" + slotIndex);
    }

    private void releaseAllSlots() {
        synchronized (lock) {
            unlinkClientDeathLocked();
            for (int i = 0; i < MAX_SLOTS; i++) {
                releaseSlotLocked(slots[i]);
            }
        }
        Session.invalidateAllFocusTargetCaches();
        System.err.println("vdagent releaseAllSlots");
    }

    private void releaseSlotLocked(SlotState slot) {
        detachSurfaceLocked(slot);
        if (slot.displayId > 0) {
            inputBridge.evictDisplay(slot.displayId);
            Session.invalidateFocusTargetCache(slot.displayId);
        }
        if (slot.virtualDisplay != null) {
            try {
                slot.virtualDisplay.release();
            } catch (Throwable ignored) {
            }
            slot.virtualDisplay = null;
        }
        slot.displayId = -1;
        slot.width = 0;
        slot.height = 0;
        slot.densityDpi = 0;
    }

    private void onClientDied() {
        System.err.println("vdagent client died, detaching all surfaces");
        synchronized (lock) {
            unlinkClientDeathLocked();
            for (int i = 0; i < MAX_SLOTS; i++) {
                detachSurfaceLocked(slots[i]);
            }
        }
        Session.invalidateAllFocusTargetCaches();
    }

    private void detachSurfaceLocked(SlotState slot) {
        if (slot.virtualDisplay != null) {
            try {
                slot.virtualDisplay.setSurface(null);
            } catch (Throwable err) {
                System.err.println("vdagent setSurface(null) failed slot=" + slot.index + ": " + unwrap(err));
                exitIfSystemServerDead("detachSurfaceLocked", err);
            }
        }
        if (slot.currentSurface != null) {
            try {
                slot.currentSurface.release();
            } catch (Throwable ignored) {
            }
            slot.currentSurface = null;
        }
    }

    private void linkClientDeathLocked(IBinder token) {
        if (token == null || token == linkedClientToken) {
            return;
        }
        unlinkClientDeathLocked();
        IBinder.DeathRecipient recipient = new IBinder.DeathRecipient() {
            @Override
            public void binderDied() {
                onClientDied();
            }
        };
        try {
            token.linkToDeath(recipient, 0);
            linkedClientToken = token;
            clientDeathRecipient = recipient;
        } catch (RemoteException dead) {
            System.err.println("vdagent client already dead");
        }
    }

    private void unlinkClientDeathLocked() {
        if (linkedClientToken != null && clientDeathRecipient != null) {
            try {
                linkedClientToken.unlinkToDeath(clientDeathRecipient, 0);
            } catch (Throwable ignored) {
            }
        }
        linkedClientToken = null;
        clientDeathRecipient = null;
    }

    private VirtualDisplay createSystemVirtualDisplay(
            String name,
            int width,
            int height,
            int densityDpi,
            Surface surface) {
        int fullFlags = VIRTUAL_DISPLAY_FLAG_PUBLIC
                | VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY
                | VIRTUAL_DISPLAY_FLAG_SUPPORTS_TOUCH;
        VirtualDisplay vd = tryCreateVirtualDisplayWithFlags(name, width, height, densityDpi, surface, fullFlags);
        if (vd != null) {
            return vd;
        }
        int fallbackFlags = VIRTUAL_DISPLAY_FLAG_PUBLIC | VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY;
        return tryCreateVirtualDisplayWithFlags(name, width, height, densityDpi, surface, fallbackFlags);
    }

    private VirtualDisplay tryCreateVirtualDisplayWithFlags(
            String name,
            int width,
            int height,
            int densityDpi,
            Surface surface,
            int flags) {
        try {
            Class<?> dmgClass = Class.forName("android.hardware.display.DisplayManagerGlobal");
            Object dmg = dmgClass.getMethod("getInstance").invoke(null);
            if (dmg == null) {
                return null;
            }
            // Android 8.1 / 9 / 10 signature
            for (Method m : dmgClass.getMethods()) {
                if (!"createVirtualDisplay".equals(m.getName())) {
                    continue;
                }
                Class<?>[] p = m.getParameterTypes();
                if (p.length == 11
                        && p[0] == Context.class
                        && p[1] == MediaProjection.class
                        && p[2] == String.class
                        && p[3] == int.class && p[4] == int.class && p[5] == int.class
                        && p[6] == Surface.class
                        && p[7] == int.class
                        && p[8] == VirtualDisplay.Callback.class
                        && p[9] == Handler.class
                        && p[10] == String.class) {
                    m.setAccessible(true);
                    return (VirtualDisplay) m.invoke(
                            dmg,
                            androidPackageContext,
                            null,
                            name,
                            width,
                            height,
                            densityDpi,
                            surface,
                            flags,
                            null,
                            mainHandler,
                            null);
                }
            }
            // Android 11+ VirtualDisplayConfig signature fallback
            Class<?> configClass = Class.forName("android.hardware.display.VirtualDisplayConfig");
            Class<?> builderClass = Class.forName("android.hardware.display.VirtualDisplayConfig$Builder");
            Constructor<?> builderCtor = builderClass.getConstructor(String.class, int.class, int.class, int.class);
            Object builder = builderCtor.newInstance(name, width, height, densityDpi);
            builderClass.getMethod("setFlags", int.class).invoke(builder, flags);
            builderClass.getMethod("setSurface", Surface.class).invoke(builder, surface);
            Object config = builderClass.getMethod("build").invoke(builder);
            for (Method m : dmgClass.getMethods()) {
                if (!"createVirtualDisplay".equals(m.getName())) {
                    continue;
                }
                Class<?>[] p = m.getParameterTypes();
                if (p.length == 5
                        && p[0] == Context.class && p[1] == MediaProjection.class
                        && p[2] == configClass && p[3] == VirtualDisplay.Callback.class
                        && p[4] == Handler.class) {
                    m.setAccessible(true);
                    return (VirtualDisplay) m.invoke(dmg, androidPackageContext, null, config, null, mainHandler);
                }
                if (p.length == 6
                        && p[0] == Context.class && p[1] == MediaProjection.class
                        && p[2] == configClass && p[3] == VirtualDisplay.Callback.class
                        && p[4] == Handler.class && p[5] == Context.class) {
                    m.setAccessible(true);
                    return (VirtualDisplay) m.invoke(dmg, androidPackageContext, null, config, null, mainHandler, null);
                }
            }
        } catch (Throwable err) {
            System.err.println("vdagent createVirtualDisplay flags=" + flags + " failed: " + unwrap(err));
            exitIfSystemServerDead("createVirtualDisplay", err);
        }
        return null;
    }

    private static boolean isDeadSystemResponse(String resp) {
        if (resp == null) {
            return false;
        }
        return resp.contains("DeadObjectException") || resp.contains("DeadSystemException");
    }

    private static boolean isDeadSystemError(Throwable err) {
        Throwable cur = err;
        int depth = 0;
        while (cur != null && depth < 8) {
            if (cur instanceof DeadObjectException) {
                return true;
            }
            String name = cur.getClass().getName();
            if (name.endsWith("DeadSystemException") || name.endsWith("DeadObjectException")) {
                return true;
            }
            cur = cur.getCause();
            depth++;
        }
        return false;
    }

    private static void exitIfSystemServerDead(String where, Throwable err) {
        if (!isDeadSystemError(err)) {
            return;
        }
        System.err.println("vdagent fatal dead system binder in " + where + ": " + unwrap(err) + " -> exiting for restart");
        System.err.flush();
        System.exit(10);
    }

    private boolean isAllowedBinderCaller(int callingUid) {
        if (callingUid == 0 || callingUid == SYSTEM_UID) {
            return true;
        }
        int cached = cachedLauncherUid;
        if (cached >= 0 && callingUid == cached) {
            return true;
        }
        try {
            Class<?> appGlobals = Class.forName("android.app.AppGlobals");
            Object pm = appGlobals.getMethod("getPackageManager").invoke(null);
            if (pm != null) {
                Method getPkgs = pm.getClass().getMethod("getPackagesForUid", int.class);
                getPkgs.setAccessible(true);
                String[] pkgs = (String[]) getPkgs.invoke(pm, callingUid);
                if (pkgs != null) {
                    for (String pkg : pkgs) {
                        if (Protocol.LAUNCHER_PACKAGE.equals(pkg)) {
                            cachedLauncherUid = callingUid;
                            return true;
                        }
                    }
                }
            }
        } catch (Throwable err) {
            System.err.println("vdagent caller uid check failed: " + unwrap(err));
        }
        return false;
    }

    private final class VdAgentBinder extends Binder {
        @Override
        protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) throws RemoteException {
            if (code == INTERFACE_TRANSACTION) {
                if (reply != null) {
                    reply.writeString(Protocol.VD_BINDER_DESCRIPTOR);
                }
                return true;
            }
            int callingUid = Binder.getCallingUid();
            if (!isAllowedBinderCaller(callingUid)) {
                throw new SecurityException("Unauthorized caller uid=" + callingUid);
            }
            switch (code) {
                case Protocol.VD_TX_PING: {
                    data.enforceInterface(Protocol.VD_BINDER_DESCRIPTOR);
                    if (reply != null) {
                        reply.writeNoException();
                        reply.writeInt(Protocol.VERSION);
                    }
                    return true;
                }
                case Protocol.VD_TX_ATTACH_SURFACE: {
                    data.enforceInterface(Protocol.VD_BINDER_DESCRIPTOR);
                    int slot = data.readInt();
                    IBinder clientToken = data.readStrongBinder();
                    Surface surface = data.readInt() != 0 ? Surface.CREATOR.createFromParcel(data) : null;
                    int width = data.readInt();
                    int height = data.readInt();
                    int densityDpi = data.readInt();
                    int displayId = attachSurface(slot, clientToken, surface, width, height, densityDpi);
                    if (reply != null) {
                        reply.writeNoException();
                        reply.writeInt(displayId);
                    }
                    return true;
                }
                case Protocol.VD_TX_SET_SURFACE_NULL: {
                    data.enforceInterface(Protocol.VD_BINDER_DESCRIPTOR);
                    int slot = data.readInt();
                    setSurfaceNull(slot);
                    if (reply != null) {
                        reply.writeNoException();
                    }
                    return true;
                }
                case Protocol.VD_TX_RESIZE: {
                    data.enforceInterface(Protocol.VD_BINDER_DESCRIPTOR);
                    int slot = data.readInt();
                    int width = data.readInt();
                    int height = data.readInt();
                    int densityDpi = data.readInt();
                    resizeSlot(slot, width, height, densityDpi);
                    if (reply != null) {
                        reply.writeNoException();
                    }
                    return true;
                }
                case Protocol.VD_TX_RELEASE_SLOT: {
                    data.enforceInterface(Protocol.VD_BINDER_DESCRIPTOR);
                    int slot = data.readInt();
                    releaseSlot(slot);
                    if (reply != null) {
                        reply.writeNoException();
                    }
                    return true;
                }
                case Protocol.VD_TX_RELEASE_ALL: {
                    data.enforceInterface(Protocol.VD_BINDER_DESCRIPTOR);
                    releaseAllSlots();
                    if (reply != null) {
                        reply.writeNoException();
                    }
                    return true;
                }
                case Protocol.VD_TX_FORWARD_MOTION: {
                    data.enforceInterface(Protocol.VD_BINDER_DESCRIPTOR);
                    int displayId = data.readInt();
                    int action = data.readInt();
                    long downTime = data.readLong();
                    long eventTime = data.readLong();
                    int metaState = data.readInt();
                    int pointerCount = data.readInt();
                    boolean ok = false;
                    if (displayId > 0 && pointerCount > 0 && pointerCount <= MAX_POINTERS) {
                        MotionScratch scratch = motionScratch.get();
                        int actionMasked = action & MotionEvent.ACTION_MASK;
                        boolean isRelease = actionMasked == MotionEvent.ACTION_UP
                                || actionMasked == MotionEvent.ACTION_POINTER_UP
                                || actionMasked == MotionEvent.ACTION_CANCEL;
                        for (int i = 0; i < pointerCount; i++) {
                            scratch.props[i].clear();
                            scratch.props[i].id = data.readInt();
                            scratch.props[i].toolType = MotionEvent.TOOL_TYPE_FINGER;
                            scratch.coords[i].clear();
                            scratch.coords[i].x = data.readFloat();
                            scratch.coords[i].y = data.readFloat();
                            float p = data.readFloat();
                            float sz = data.readFloat();
                            scratch.coords[i].pressure = (!isRelease && p <= 0.0f) ? 1.0f : p;
                            scratch.coords[i].size = sz;
                        }
                        MotionEvent ev = MotionEvent.obtain(
                                downTime,
                                eventTime,
                                action,
                                pointerCount,
                                scratch.props,
                                scratch.coords,
                                metaState,
                                0,
                                1.0f,
                                1.0f,
                                0,
                                0,
                                InputDevice.SOURCE_TOUCHSCREEN,
                                0);
                        try {
                            ok = inputBridge.forwardEvent(displayId, ev);
                            if (actionMasked == MotionEvent.ACTION_DOWN) {
                                System.err.println("vdagent motion DOWN display=" + displayId
                                        + " x=" + scratch.coords[0].x + " y=" + scratch.coords[0].y + " ok=" + ok);
                            }
                        } finally {
                            ev.recycle();
                        }
                    }
                    if ((flags & IBinder.FLAG_ONEWAY) == 0 && reply != null) {
                        reply.writeNoException();
                        reply.writeInt(ok ? 1 : 0);
                    }
                    return true;
                }
                case Protocol.VD_TX_FORWARD_KEY: {
                    data.enforceInterface(Protocol.VD_BINDER_DESCRIPTOR);
                    int displayId = data.readInt();
                    int keyCode = data.readInt();
                    boolean ok = inputBridge.sendKey(displayId, keyCode);
                    System.err.println("vdagent key display=" + displayId + " code=" + keyCode + " ok=" + ok);
                    if ((flags & IBinder.FLAG_ONEWAY) == 0 && reply != null) {
                        reply.writeNoException();
                        reply.writeInt(ok ? 1 : 0);
                    }
                    return true;
                }
                case Protocol.VD_TX_FOCUS_DISPLAY: {
                    data.enforceInterface(Protocol.VD_BINDER_DESCRIPTOR);
                    int displayId = data.readInt();
                    int focusFlags = data.dataAvail() > 0 ? data.readInt() : 0;
                    boolean allowCache = (focusFlags & 1) == 0;
                    Session.FocusResult res = Session.focusDisplayWithDetails(displayId, allowCache);
                    System.err.println("vdagent focusDisplay display=" + displayId
                            + " ok=" + res.ok + " " + res.details);
                    if ((flags & IBinder.FLAG_ONEWAY) == 0 && reply != null) {
                        reply.writeNoException();
                        reply.writeInt(res.ok ? 1 : 0);
                        reply.writeString(res.details);
                    }
                    return true;
                }
                default:
                    return super.onTransact(code, data, reply, flags);
            }
        }
    }

    private static Throwable unwrap(Throwable err) {
        if (err instanceof java.lang.reflect.InvocationTargetException && err.getCause() != null) {
            return err.getCause();
        }
        return err;
    }
}
