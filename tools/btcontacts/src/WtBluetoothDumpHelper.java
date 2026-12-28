import android.os.IBinder;
import android.os.Looper;
import dalvik.system.PathClassLoader;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

/**
 * Shell {@code app_process} helper (read-only) for Android 9 head units.
 *
 * Reads contacts and call logs from {@code wt.bluetooth} ({@code com.wt.wtbtservice},
 * {@code com.openos.bluetoothexp.entity.IBluetoothInterface$Stub}).
 *
 * Never calls {@code ActivityThread.systemMain()}, {@code setAutoSyncPhoneBook},
 * or {@code onlyPullCallLog}.
 */
public final class WtBluetoothDumpHelper {
    private static final String SERVICE_NAME = "wt.bluetooth";
    private static final String PACKAGE_NAME = "com.wt.wtbtservice";
    private static final String STUB_CLASS = "com.openos.bluetoothexp.entity.IBluetoothInterface$Stub";

    private static final String BEGIN_MARKER = "TBOX_BT_DUMP_BEGIN";
    private static final String END_MARKER = "TBOX_BT_DUMP_END";

    private static final int PAGE_SIZE = 100;
    private static final int MAX_PAGES = 200; // hard cap: 20,000 rows

    private WtBluetoothDumpHelper() {}

    public static void main(String[] args) {
        int code = 1;
        try {
            if (Looper.myLooper() == null) {
                Looper.prepare();
            }
            IBinder binder = getService(SERVICE_NAME);
            if (binder == null) {
                emitError("no_bt_service", "wt.bluetooth binder is null");
                System.exit(1);
                return;
            }
            Object api = asInterface(PACKAGE_NAME, STUB_CLASS, binder);
            Boolean hfpConnected = tryBoolCall(api, "isHeadsetClientConnected");
            if (Boolean.FALSE.equals(hfpConnected)) {
                emitError("no_phone", "isHeadsetClientConnected=false");
                System.exit(1);
                return;
            }
            Boolean downloaded = tryBoolCall(api, "isPhoneBookDownloaded");
            if (Boolean.FALSE.equals(downloaded)) {
                emitError("not_downloaded", "isPhoneBookDownloaded=false");
                System.exit(1);
                return;
            }

            List<?> contacts = readContacts(api);
            int reportedContactSize = tryIntCall(api, "getContactSize", -1);

            List<?> callLogs = new ArrayList<>();
            int reportedCallLogSize = -1;
            String callLogError = null;
            try {
                reportedCallLogSize = tryIntCall(api, "getCallLogSize", -1);
                Object rawLogs = invokeNoArg(api, "getCallLogs");
                if (rawLogs instanceof List<?>) {
                    callLogs = (List<?>) rawLogs;
                }
            } catch (Throwable t) {
                callLogError = describeError(t);
            }

            emitSuccess(contacts, reportedContactSize, callLogs, reportedCallLogSize, callLogError);
            code = 0;
        } catch (Throwable t) {
            emitError("failed", describeError(t));
            code = 1;
        }
        System.exit(code);
    }

    private static List<?> readContacts(Object api) throws Exception {
        Method byOffset = findMethod(api.getClass(), "getContactsByOffset", int.class, int.class);
        if (byOffset != null) {
            try {
                List<Object> collected = new ArrayList<>();
                int offset = 0;
                for (int page = 0; page < MAX_PAGES; page++) {
                    Object raw = byOffset.invoke(api, offset, PAGE_SIZE);
                    if (!(raw instanceof List<?>)) {
                        break;
                    }
                    List<?> chunk = (List<?>) raw;
                    if (chunk.isEmpty()) {
                        break;
                    }
                    collected.addAll(chunk);
                    offset += chunk.size();
                    if (chunk.size() < PAGE_SIZE) {
                        break;
                    }
                }
                return collected;
            } catch (Throwable ignored) {
                // Fall back to getContacts() if pagination fails on a specific firmware build.
            }
        }
        Object raw = invokeNoArg(api, "getContacts");
        if (raw instanceof List<?>) {
            return (List<?>) raw;
        }
        return new ArrayList<>();
    }

    private static void emitSuccess(
            List<?> contacts,
            int reportedContactSize,
            List<?> callLogs,
            int reportedCallLogSize,
            String callLogError) {
        StringBuilder sb = new StringBuilder(Math.max(256, contacts.size() * 128 + callLogs.size() * 96));
        sb.append("{\"ok\":true");
        sb.append(",\"reportedContactSize\":").append(reportedContactSize);
        sb.append(",\"reportedCallLogSize\":").append(reportedCallLogSize);
        sb.append(",\"contacts\":[");
        boolean first = true;
        for (Object item : contacts) {
            if (item == null) continue;
            if (!first) sb.append(',');
            first = false;
            sb.append("{\"n\":");
            appendJsonString(sb, readString(item, "contactName", "getContactName"));
            sb.append(",\"p\":");
            appendJsonString(sb, readString(item, "phoneNumber", "getPhoneNumber"));
            sb.append(",\"s\":");
            appendJsonString(sb, readString(item, "stripSeparatorsNumber", "getStripSeparatorsNumber"));
            sb.append(",\"l\":");
            appendJsonString(sb, readString(item, "nameLetter", "getNameLetter"));
            sb.append(",\"f\":");
            appendJsonString(sb, readString(item, "firstLetter", "getFirstLetter"));
            sb.append('}');
        }
        sb.append("],\"callLogs\":[");
        first = true;
        for (Object item : callLogs) {
            if (item == null) continue;
            if (!first) sb.append(',');
            first = false;
            sb.append("{\"n\":");
            appendJsonString(sb, readString(item, "callLogName", "getCallLogName"));
            sb.append(",\"p\":");
            appendJsonString(sb, readString(item, "phoneNumber", "getPhoneNumber"));
            sb.append(",\"t\":").append(readInt(item, "callLogType", "getCallLogType", 0));
            sb.append(",\"d\":");
            appendJsonString(sb, readString(item, "phoneTime", "getPhoneTime"));
            sb.append('}');
        }
        sb.append(']');
        if (callLogError != null) {
            sb.append(",\"callLogError\":");
            appendJsonString(sb, callLogError);
        }
        sb.append('}');
        System.out.println(BEGIN_MARKER);
        System.out.println(sb.toString());
        System.out.println(END_MARKER);
    }

    private static void emitError(String error, String detail) {
        StringBuilder sb = new StringBuilder(128);
        sb.append("{\"ok\":false,\"error\":");
        appendJsonString(sb, error);
        if (detail != null && !detail.isEmpty()) {
            sb.append(",\"detail\":");
            appendJsonString(sb, detail);
        }
        sb.append('}');
        System.out.println(BEGIN_MARKER);
        System.out.println(sb.toString());
        System.out.println(END_MARKER);
    }

    private static Object asInterface(String packageName, String stubClass, IBinder binder)
            throws Exception {
        String apk = packagePath(packageName);
        if (apk == null) {
            throw new IllegalStateException("no-apk:" + packageName);
        }
        PathClassLoader loader = new PathClassLoader(apk, WtBluetoothDumpHelper.class.getClassLoader());
        Class<?> stub = Class.forName(stubClass, true, loader);
        Method asInterface = stub.getMethod("asInterface", IBinder.class);
        Object api = asInterface.invoke(null, binder);
        if (api == null) {
            throw new IllegalStateException("asInterface-null");
        }
        return api;
    }

    private static IBinder getService(String name) throws Exception {
        Class<?> manager = Class.forName("android.os.ServiceManager");
        Method method = manager.getMethod("getService", String.class);
        return (IBinder) method.invoke(null, name);
    }

    private static String packagePath(String packageName) throws Exception {
        Process process = new ProcessBuilder("pm", "path", packageName).redirectErrorStream(true).start();
        String path = null;
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
            String line;
            while ((line = reader.readLine()) != null) {
                line = line.trim();
                if (line.startsWith("package:")) {
                    path = line.substring("package:".length()).trim();
                    break;
                }
            }
        }
        process.waitFor();
        return path;
    }

    private static Method findMethod(Class<?> type, String name, Class<?>... params) {
        try {
            return type.getMethod(name, params);
        } catch (NoSuchMethodException e) {
            return null;
        }
    }

    private static Object invokeNoArg(Object target, String name) throws Exception {
        Method method = target.getClass().getMethod(name);
        return method.invoke(target);
    }

    private static Boolean tryBoolCall(Object target, String name) {
        Method method = findMethod(target.getClass(), name);
        if (method == null) return null;
        try {
            Object value = method.invoke(target);
            return value instanceof Boolean ? (Boolean) value : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static int tryIntCall(Object target, String name, int fallback) {
        Method method = findMethod(target.getClass(), name);
        if (method == null) return fallback;
        try {
            Object value = method.invoke(target);
            return value instanceof Number ? ((Number) value).intValue() : fallback;
        } catch (Throwable ignored) {
            return fallback;
        }
    }

    private static Object readMember(Object target, String fieldName, String getterName) {
        Class<?> cls = target.getClass();
        Method getter = findMethod(cls, getterName);
        if (getter != null) {
            try {
                return getter.invoke(target);
            } catch (Throwable ignored) {
                // Fall back to field lookup.
            }
        }
        try {
            Field field = cls.getField(fieldName);
            return field.get(target);
        } catch (Throwable ignored) {
            // Fall back to declared field walk.
        }
        Class<?> current = cls;
        while (current != null && current != Object.class) {
            try {
                Field field = current.getDeclaredField(fieldName);
                field.setAccessible(true);
                return field.get(target);
            } catch (NoSuchFieldException ignored) {
                current = current.getSuperclass();
            } catch (Throwable ignored) {
                break;
            }
        }
        return null;
    }

    private static String readString(Object target, String fieldName, String getterName) {
        Object value = readMember(target, fieldName, getterName);
        return value == null ? "" : String.valueOf(value);
    }

    private static int readInt(Object target, String fieldName, String getterName, int fallback) {
        Object value = readMember(target, fieldName, getterName);
        if (value instanceof Number) {
            return ((Number) value).intValue();
        }
        if (value instanceof String) {
            try {
                return Integer.parseInt(((String) value).trim());
            } catch (NumberFormatException ignored) {
                return fallback;
            }
        }
        return fallback;
    }

    private static String describeError(Throwable t) {
        Throwable root = t.getCause() != null ? t.getCause() : t;
        String msg = root.getMessage();
        return root.getClass().getSimpleName() + (msg != null && !msg.isEmpty() ? ": " + msg : "");
    }

    /**
     * Appends a JSON string literal with strict ASCII escaping so PTY line-discipline
     * conversions on {@code adbd shell:} can never corrupt UTF-8 or control characters.
     */
    private static void appendJsonString(StringBuilder sb, String value) {
        sb.append('"');
        if (value != null) {
            for (int i = 0; i < value.length(); i++) {
                char c = value.charAt(i);
                switch (c) {
                    case '"': sb.append("\\\""); break;
                    case '\\': sb.append("\\\\"); break;
                    case '\b': sb.append("\\b"); break;
                    case '\f': sb.append("\\f"); break;
                    case '\n': sb.append("\\n"); break;
                    case '\r': sb.append("\\r"); break;
                    case '\t': sb.append("\\t"); break;
                    default:
                        if (c < 0x20 || c > 0x7e) {
                            sb.append(String.format(java.util.Locale.US, "\\u%04x", (int) c));
                        } else {
                            sb.append(c);
                        }
                }
            }
        }
        sb.append('"');
    }
}
