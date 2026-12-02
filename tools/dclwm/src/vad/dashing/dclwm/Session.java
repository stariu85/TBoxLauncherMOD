package vad.dashing.dclwm;

import java.io.ByteArrayOutputStream;
import java.io.FileDescriptor;
import java.io.FileInputStream;
import java.io.InputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * One text command from the launcher. The caller has already checked that the
 * socket peer is root or the launcher uid.
 */
public final class Session {
    private static final int VERIFY_RETRIES = 2;
    private static final long VERIFY_RETRY_SLEEP_MS = 50L;
    private static final int DISPLAY_VERIFY_RETRIES = 3;
    private static final long DISPLAY_VERIFY_SLEEP_MS = 75L;
    private static final Object MISSING_METHOD = new Object();
    private static final Map<String, Object> METHOD_CACHE = new HashMap<String, Object>();
    private static volatile Constructor<?> cachedRectCtor;

    interface FocusDelegate {
        boolean focus(int taskId, int stackId);
    }

    private final Am am;
    private final DisplayInputDelegate inputDelegate;
    private final VdAgentDelegate vdAgentDelegate;
    private final TaskRemoveDelegate taskRemoveDelegate;
    private final FocusDelegate focusDelegate;
    private final Object amMutationLock = new Object();

    public Session(Am am) {
        this(am, null, null, null, null);
    }

    public Session(Am am, DisplayInputDelegate inputDelegate) {
        this(am, inputDelegate, null, null, null);
    }

    public Session(Am am, DisplayInputDelegate inputDelegate, VdAgentDelegate vdAgentDelegate) {
        this(am, inputDelegate, vdAgentDelegate, null, null);
    }

    Session(Am am, TaskRemoveDelegate taskRemoveDelegate) {
        this(am, null, null, taskRemoveDelegate, null);
    }

    Session(Am am, FocusDelegate focusDelegate) {
        this(am, null, null, null, focusDelegate);
    }

    private Session(
            Am am,
            DisplayInputDelegate inputDelegate,
            VdAgentDelegate vdAgentDelegate,
            TaskRemoveDelegate taskRemoveDelegate,
            FocusDelegate focusDelegate) {
        this.am = am;
        this.inputDelegate = inputDelegate;
        this.vdAgentDelegate = vdAgentDelegate;
        this.taskRemoveDelegate = taskRemoveDelegate;
        this.focusDelegate = focusDelegate;
    }

    public String handle(String line, int peerUid, int launcherUid) {
        if (!isAllowed(peerUid, launcherUid)) {
            return "ERR forbidden\n";
        }
        if (line == null) {
            return "ERR bad_args\n";
        }
        String trimmed = line.trim();
        if (trimmed.isEmpty() || trimmed.indexOf('\n') >= 0 || trimmed.indexOf('\r') >= 0) {
            return "ERR bad_args\n";
        }
        String[] parts = trimmed.split(" ");
        String op = parts[0];
        try {
            if ("PING".equals(op) && parts.length == 1) {
                return "OK\n";
            }
            if ("VERSION".equals(op) && parts.length == 1) {
                return "OK " + Protocol.VERSION + "\n";
            }
            if ("LIST".equals(op) && parts.length == 1) {
                return list();
            }
            if ("RESIZE".equals(op) && parts.length == 6) {
                synchronized (amMutationLock) {
                    return resize(
                            parseId(parts[1]),
                            parseCoord(parts[2]),
                            parseCoord(parts[3]),
                            parseCoord(parts[4]),
                            parseCoord(parts[5]));
                }
            }
            if ("RESTORE_FREEFORM".equals(op) && parts.length == 6) {
                synchronized (amMutationLock) {
                    return restoreFreeform(
                            parseId(parts[1]),
                            parseCoord(parts[2]),
                            parseCoord(parts[3]),
                            parseCoord(parts[4]),
                            parseCoord(parts[5]));
                }
            }
            if ("MINIMIZE".equals(op) && parts.length == 2) {
                synchronized (amMutationLock) {
                    return minimize(parseId(parts[1]));
                }
            }
            if ("DISMISS".equals(op) && parts.length == 2) {
                synchronized (amMutationLock) {
                    return dismiss(parseId(parts[1]));
                }
            }
            if ("FORCE_STOP".equals(op) && parts.length == 2) {
                synchronized (amMutationLock) {
                    return forceStop(parts[1]);
                }
            }
            if ("MOVE_TASK_TO_BACK".equals(op) && (parts.length == 1 || parts.length == 2)) {
                synchronized (amMutationLock) {
                    if (parts.length == 2) {
                        return moveTaskToBack(parseId(parts[1]));
                    } else {
                        return moveForeignTasksToBack();
                    }
                }
            }
            if ("SET_WINDOWING_MODE".equals(op) && (parts.length == 1 || parts.length == 2 || parts.length == 3)) {
                synchronized (amMutationLock) {
                    int mode = 1; // 1 = WINDOWING_MODE_FULLSCREEN
                    if (parts.length == 3) {
                        return setTaskWindowingMode(parseId(parts[1]), parseWindowingMode(parts[2]));
                    } else if (parts.length == 2) {
                        return setTaskWindowingMode(parseId(parts[1]), mode);
                    } else {
                        return setForeignTasksWindowingMode(mode);
                    }
                }
            }
            if ("SET_WINDOWING_MODE_BATCH".equals(op) && parts.length >= 3 && parts.length <= 66) {
                synchronized (amMutationLock) {
                    int mode = parseWindowingMode(parts[1]);
                    int[] taskIds = new int[parts.length - 2];
                    for (int i = 0; i < taskIds.length; i++) {
                        taskIds[i] = parseId(parts[i + 2]);
                    }
                    return setTasksWindowingModeBatch(mode, taskIds);
                }
            }
            if ("DONT_OVERRIDE_DISPLAY".equals(op) && parts.length == 2) {
                return dontOverrideDisplay(parseDisplayId(parts[1]));
            }
            if ("LAUNCH_ON_DISPLAY".equals(op) && (parts.length == 3 || parts.length == 4)) {
                synchronized (amMutationLock) {
                    int displayId = parseDisplayId(parts[1]);
                    String pkg = parts[2];
                    String component = parts.length == 4 ? parts[3] : null;
                    return launchOnDisplay(displayId, pkg, component);
                }
            }
            if ("LAUNCH_SPLIT_ON_DISPLAYS".equals(op) && parts.length == 7) {
                synchronized (amMutationLock) {
                    return launchSplitOnDisplays(
                            parseDisplayId(parts[1]), parts[2], nullableComponent(parts[3]),
                            parseDisplayId(parts[4]), parts[5], nullableComponent(parts[6]));
                }
            }
            if ("MOVE_PKG_TO_DISPLAY".equals(op) && parts.length == 3) {
                synchronized (amMutationLock) {
                    return movePackageToDisplay(parts[1], parseDisplayId(parts[2]));
                }
            }
            if ("SEND_KEY".equals(op) && parts.length == 3) {
                return sendKey(parseDisplayId(parts[1]), parseId(parts[2]));
            }
            if ("FOCUS_DISPLAY".equals(op) && parts.length == 2) {
                return focusDisplayCommand(parseDisplayId(parts[1]));
            }
            if (Protocol.REGISTER_VD_AGENT_CMD.equals(op) && parts.length == 1) {
                return registerVdAgent();
            }
            return "ERR unknown\n";
        } catch (NumberFormatException bad) {
            return "ERR bad_args\n";
        } catch (AmFailure failure) {
            return "ERR am " + failure.getMessage() + "\n";
        }
    }

    static boolean isAllowed(int peerUid, int launcherUid) {
        if (peerUid == 0) {
            return true;
        }
        return launcherUid >= 0 && peerUid == launcherUid;
    }

    private static int parseId(String text) {
        int value = Integer.parseInt(text);
        if (value < 0) {
            throw new NumberFormatException(text);
        }
        return value;
    }

    private static int parseCoord(String text) {
        int value = Integer.parseInt(text);
        if (value < -100 || value > 4000) {
            throw new NumberFormatException(text);
        }
        return value;
    }

    private static int parseWindowingMode(String text) {
        int value = Integer.parseInt(text);
        if (value < 0 || value > 15) {
            throw new NumberFormatException(text);
        }
        return value;
    }

    private static int parseDisplayId(String text) {
        int value = Integer.parseInt(text);
        if (value < 0 || value > 10000) {
            throw new NumberFormatException(text);
        }
        return value;
    }

    private static boolean isSafeToken(String token) {
        if (token == null || token.isEmpty() || token.length() > 256) {
            return false;
        }
        for (int i = 0; i < token.length(); i++) {
            char c = token.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z')
                    || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9')
                    || c == '.' || c == '_' || c == '$' || c == '/' || c == '-';
            if (!ok) {
                return false;
            }
        }
        return true;
    }

    private String list() throws AmFailure {
        List<WindowTask> tasks = read();
        StringBuilder out = new StringBuilder("OK\n");
        for (int i = 0; i < tasks.size(); i++) {
            out.append(tasks.get(i).format()).append('\n');
        }
        out.append("END\n");
        return out.toString();
    }

    private String resize(int taskId, int left, int top, int right, int bottom) throws AmFailure {
        if (left >= right || top >= bottom) {
            return "ERR bad_args\n";
        }
        WindowTask task = StackListParser.find(read(), taskId);
        String rejected = reject(task);
        if (rejected != null) {
            return rejected;
        }
        moveStack(task.stackId, left, top, right, bottom);
        applyResizeTask(taskId, left, top, right, bottom);
        for (int attempt = 0; attempt <= VERIFY_RETRIES; attempt++) {
            if (attempt > 0) {
                sleepQuietly(VERIFY_RETRY_SLEEP_MS);
                applyResizeTask(taskId, left, top, right, bottom);
            }
            WindowTask after = StackListParser.find(read(), taskId);
            if (after != null
                    && after.left == left && after.top == top
                    && after.right == right && after.bottom == bottom) {
                return "OK\n";
            }
        }
        return "ERR am bounds\n";
    }

    private String restoreFreeform(int taskId, int left, int top, int right, int bottom) throws AmFailure {
        if (left >= right || top >= bottom) {
            return "ERR bad_args\n";
        }
        WindowTask task = StackListParser.find(read(), taskId);
        String rejected = reject(task);
        if (rejected != null) {
            return rejected;
        }
        int targetStackId = task.stackId;
        if (!"freeform".equalsIgnoreCase(task.mode)) {
            if (!applyTaskWindowingMode(taskId, 5, false)) {
                return "ERR failed\n";
            }
            WindowTask updated = StackListParser.find(read(), taskId);
            if (updated != null) {
                targetStackId = updated.stackId;
            }
        }
        moveStack(targetStackId, left, top, right, bottom);
        applyResizeTask(taskId, left, top, right, bottom);
        for (int attempt = 0; attempt <= VERIFY_RETRIES; attempt++) {
            if (attempt > 0) {
                sleepQuietly(VERIFY_RETRY_SLEEP_MS);
                applyResizeTask(taskId, left, top, right, bottom);
            }
            WindowTask after = StackListParser.find(read(), taskId);
            if (after != null
                    && after.left == left && after.top == top
                    && after.right == right && after.bottom == bottom) {
                return "OK\n";
            }
        }
        return "ERR am bounds\n";
    }

    private String minimize(int taskId) throws AmFailure {
        WindowTask task = StackListParser.find(read(), taskId);
        String rejected = reject(task);
        if (rejected != null) {
            return rejected;
        }
        moveStack(task.stackId, Protocol.OFF_LEFT, Protocol.OFF_TOP, Protocol.OFF_RIGHT, Protocol.OFF_BOTTOM);
        for (int attempt = 0; attempt <= VERIFY_RETRIES; attempt++) {
            if (attempt > 0) {
                sleepQuietly(VERIFY_RETRY_SLEEP_MS);
            }
            WindowTask after = StackListParser.find(read(), taskId);
            if (after != null
                    && after.stackLeft == Protocol.OFF_LEFT
                    && after.stackTop == Protocol.OFF_TOP
                    && after.stackRight == Protocol.OFF_RIGHT
                    && after.stackBottom == Protocol.OFF_BOTTOM) {
                return "OK\n";
            }
        }
        return "ERR am bounds\n";
    }

    private String dismiss(int taskId) throws AmFailure {
        WindowTask task = StackListParser.find(read(), taskId);
        String rejected = reject(task);
        if (rejected != null) {
            return rejected;
        }
        am.run("am", "stack", "remove", Integer.toString(task.stackId));
        for (int attempt = 0; attempt <= VERIFY_RETRIES; attempt++) {
            if (attempt > 0) {
                sleepQuietly(VERIFY_RETRY_SLEEP_MS);
            }
            if (StackListParser.find(read(), taskId) == null) {
                return "OK\n";
            }
        }
        return "ERR am still_there\n";
    }

    private String forceStop(String packageName) throws AmFailure {
        if (!isSafeToken(packageName)) {
            return "ERR bad_args\n";
        }
        if (Protocol.LAUNCHER_PACKAGE.equals(packageName)) {
            return "ERR launcher\n";
        }
        if (invokeForceStopPackage("android.app.ActivityManager", packageName)) {
            return "OK\n";
        }
        am.run("am", "force-stop", packageName);
        return "OK\n";
    }

    private static boolean invokeForceStopPackage(String serviceClass, String packageName) {
        try {
            Object svc = getService(serviceClass);
            if (svc == null) {
                return false;
            }
            Method m = findForceStopPackageMethod(svc.getClass());
            if (m == null) {
                return false;
            }
            Class<?>[] params = m.getParameterTypes();
            if (params.length == 2) {
                try {
                    // UserHandle.USER_ALL = -1 (matches `am force-stop <pkg>` default)
                    m.invoke(svc, packageName, -1);
                    return true;
                } catch (Throwable ignored) {
                    m.invoke(svc, packageName, 0);
                    return true;
                }
            }
            if (params.length == 1) {
                m.invoke(svc, packageName);
                return true;
            }
        } catch (Throwable err) {
            System.err.println("forceStopPackage failed pkg=" + packageName + ": " + err);
        }
        return false;
    }

    private static Method findForceStopPackageMethod(Class<?> svcClass) {
        String key = svcClass.getName() + "#forceStopPackage";
        synchronized (METHOD_CACHE) {
            if (METHOD_CACHE.containsKey(key)) {
                Object cached = METHOD_CACHE.get(key);
                return cached == MISSING_METHOD ? null : (Method) cached;
            }
            Method found = null;
            for (Method m : svcClass.getMethods()) {
                if (!"forceStopPackage".equals(m.getName())) {
                    continue;
                }
                Class<?>[] p = m.getParameterTypes();
                if ((p.length == 2 && p[0] == String.class && p[1] == int.class)
                        || (p.length == 1 && p[0] == String.class)) {
                    m.setAccessible(true);
                    found = m;
                    if (p.length == 2) {
                        break;
                    }
                }
            }
            METHOD_CACHE.put(key, found != null ? found : MISSING_METHOD);
            return found;
        }
    }

    private static void sleepQuietly(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    private String moveTaskToBack(int taskId) throws AmFailure {
        WindowTask task = StackListParser.find(read(), taskId);
        String rejected = reject(task);
        if (rejected != null) {
            return rejected;
        }
        boolean done = false;
        try {
            Object iam = getService("android.app.ActivityManager");
            if (iam != null) {
                Method moveMethod = findMoveTaskToBackMethod(iam.getClass());
                if (moveMethod != null) {
                    moveMethod.invoke(iam, taskId);
                    done = true;
                }
            }
        } catch (Throwable ignored) {
        }
        if (!done && task != null) {
            try {
                am.run("am", "stack", "movetask", Integer.toString(taskId), Integer.toString(task.stackId), "false");
                done = true;
            } catch (Throwable ignored) {
            }
        }
        return done ? "OK\n" : "ERR failed\n";
    }

    private String moveForeignTasksToBack() throws AmFailure {
        List<WindowTask> tasks = read();
        Object iam = getService("android.app.ActivityManager");
        Method moveMethod = iam != null ? findMoveTaskToBackMethod(iam.getClass()) : null;

        for (int i = 0; i < tasks.size(); i++) {
            WindowTask t = tasks.get(i);
            if (Protocol.LAUNCHER_PACKAGE.equals(t.packageName)) {
                continue;
            }
            if ("freeform".equalsIgnoreCase(t.mode) || t.stackId != 0) {
                boolean moved = false;
                if (moveMethod != null && iam != null) {
                    try {
                        moveMethod.invoke(iam, t.id);
                        moved = true;
                    } catch (Throwable ignored) {
                    }
                }
                if (!moved) {
                    try {
                        am.run("am", "stack", "movetask", Integer.toString(t.id), Integer.toString(t.stackId), "false");
                    } catch (Throwable ignored) {
                    }
                }
            }
        }
        return "OK\n";
    }

    private String setTaskWindowingMode(int taskId, int windowingMode) throws AmFailure {
        WindowTask task = StackListParser.find(read(), taskId);
        String rejected = reject(task);
        if (rejected != null) {
            return rejected;
        }
        if (windowingModeName(windowingMode).equalsIgnoreCase(task.mode)) {
            return "OK\n";
        }
        boolean done = applyTaskWindowingMode(taskId, windowingMode, false);
        return done ? "OK\n" : "ERR failed\n";
    }

    private String setTasksWindowingModeBatch(int windowingMode, int[] taskIds) throws AmFailure {
        List<WindowTask> tasks = read();
        String targetMode = windowingModeName(windowingMode);
        int switched = 0;
        for (int i = 0; i < taskIds.length; i++) {
            int taskId = taskIds[i];
            WindowTask task = StackListParser.find(tasks, taskId);
            if (task == null || Protocol.LAUNCHER_PACKAGE.equals(task.packageName)) {
                continue;
            }
            if (targetMode.equalsIgnoreCase(task.mode)) {
                continue;
            }
            if (applyTaskWindowingMode(taskId, windowingMode, false)) {
                switched++;
            }
        }
        return "OK " + switched + "\n";
    }

    private String setForeignTasksWindowingMode(int windowingMode) throws AmFailure {
        List<WindowTask> tasks = read();
        String targetMode = windowingModeName(windowingMode);
        for (int i = 0; i < tasks.size(); i++) {
            WindowTask t = tasks.get(i);
            if (Protocol.LAUNCHER_PACKAGE.equals(t.packageName)) {
                continue;
            }
            if (targetMode.equalsIgnoreCase(t.mode)) {
                continue;
            }
            if ("freeform".equalsIgnoreCase(t.mode) || t.stackId != 0) {
                applyTaskWindowingMode(t.id, windowingMode, false);
            }
        }
        return "OK\n";
    }

    private boolean applyTaskWindowingMode(int taskId, int windowingMode, boolean toTop) {
        // 1. Try ActivityTaskManager (Android 10+)
        if (invokeSetTaskWindowingMode("android.app.ActivityTaskManager", taskId, windowingMode, toTop)) {
            return true;
        }
        // 2. Try ActivityManager (Android 9 Pie)
        if (invokeSetTaskWindowingMode("android.app.ActivityManager", taskId, windowingMode, toTop)) {
            return true;
        }
        // 3. Fallback to CLI
        try {
            am.run("am", "task", "set-windowing-mode", Integer.toString(taskId), Integer.toString(windowingMode));
            return true;
        } catch (Throwable ignored) {
        }
        try {
            am.run("cmd", "activity", "task", "set-windowing-mode", Integer.toString(taskId), Integer.toString(windowingMode));
            return true;
        } catch (Throwable ignored) {
        }
        return false;
    }

    private static boolean invokeSetTaskWindowingMode(String serviceClass, int taskId, int windowingMode, boolean toTop) {
        try {
            Object svc = getService(serviceClass);
            if (svc == null) {
                return false;
            }
            Method m = findSetTaskWindowingModeMethod(svc.getClass());
            if (m != null) {
                m.invoke(svc, taskId, windowingMode, toTop);
                return true;
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private String dontOverrideDisplay(int displayId) {
        if (displayId <= 0) {
            return "ERR bad_args\n";
        }
        applyDontOverrideDisplayInfo(displayId);
        return "OK\n";
    }

    private String launchOnDisplay(int displayId, String pkg, String component) throws AmFailure {
        if (displayId <= 0 || !isSafeToken(pkg)) {
            return "ERR bad_args\n";
        }
        if (component != null && !isSafeToken(component)) {
            return "ERR bad_args\n";
        }
        if (Protocol.LAUNCHER_PACKAGE.equals(pkg)) {
            return "ERR launcher\n";
        }
        applyDontOverrideDisplayInfo(displayId);

        // If the package already has a running task on another display or in freeform mode,
        // move its stack to the target virtual display and switch it to fullscreen mode first.
        List<WindowTask> before = read();
        for (int i = 0; i < before.size(); i++) {
            WindowTask task = before.get(i);
            if (!pkg.equals(task.packageName)) {
                continue;
            }
            if (!"fullscreen".equalsIgnoreCase(task.mode)) {
                applyTaskWindowingMode(task.id, 1, false);
            }
            if (task.displayId != displayId) {
                moveStackToDisplay(task.stackId, displayId);
            }
        }

        startActivityOnDisplay(displayId, pkg, component);

        // Verify post-launch placement: singleTask apps may have resumed on another display.
        List<WindowTask> after = read();
        for (int i = 0; i < after.size(); i++) {
            WindowTask task = after.get(i);
            if (!pkg.equals(task.packageName)) {
                continue;
            }
            if (!"fullscreen".equalsIgnoreCase(task.mode)) {
                applyTaskWindowingMode(task.id, 1, false);
            }
            if (task.displayId != displayId) {
                moveStackToDisplay(task.stackId, displayId);
            }
        }
        return "OK\n";
    }

    private String launchSplitOnDisplays(
            int leftDisplayId,
            String leftPackage,
            String leftComponent,
            int rightDisplayId,
            String rightPackage,
            String rightComponent) throws AmFailure {
        if (leftDisplayId <= 0 || rightDisplayId <= 0 || leftDisplayId == rightDisplayId
                || !isSafeToken(leftPackage) || !isSafeToken(rightPackage)
                || (leftComponent != null && !isSafeToken(leftComponent))
                || (rightComponent != null && !isSafeToken(rightComponent))) {
            return "ERR bad_args\n";
        }
        if (Protocol.LAUNCHER_PACKAGE.equals(leftPackage) || Protocol.LAUNCHER_PACKAGE.equals(rightPackage)) {
            return "ERR launcher\n";
        }
        SplitTarget left = new SplitTarget(leftDisplayId, leftPackage, leftComponent);
        SplitTarget right = new SplitTarget(rightDisplayId, rightPackage, rightComponent);
        applyDontOverrideDisplayInfo(leftDisplayId);
        applyDontOverrideDisplayInfo(rightDisplayId);

        List<WindowTask> before = read();
        logSplitPlacement("before", before, left, right);
        prepareSplitTask(before, left);
        prepareSplitTask(before, right);
        startActivityOnDisplay(left.displayId, left.packageName, left.component);
        startActivityOnDisplay(right.displayId, right.packageName, right.component);

        SplitPlacement placement = verifySplitPlacement(left, right);
        if (placement.isOk()) {
            return "OK\n";
        }
        logSplitPlacement("placement_failed", placement.tasks, left, right);

        boolean leftRecreated = false;
        boolean rightRecreated = false;
        if (!placement.leftOk) {
            leftRecreated = recreateSplitTask(placement.tasks, left);
        }
        if (!placement.rightOk) {
            List<WindowTask> current = leftRecreated ? read() : placement.tasks;
            rightRecreated = recreateSplitTask(current, right);
        }

        placement = verifySplitPlacement(left, right);
        if (!placement.isOk()) {
            logSplitPlacement("recreate_failed", placement.tasks, left, right);
            return "ERR split left=" + displayPlacement(placement.leftTask)
                    + " right=" + displayPlacement(placement.rightTask) + "\n";
        }
        if (leftRecreated || rightRecreated) {
            String sides = leftRecreated && rightRecreated ? "left,right" : (leftRecreated ? "left" : "right");
            System.err.println("vd split recreated=" + sides);
            return "OK recreated=" + sides + "\n";
        }
        return "OK\n";
    }

    private void prepareSplitTask(List<WindowTask> tasks, SplitTarget target) throws AmFailure {
        WindowTask task = findTaskForPackage(tasks, target.packageName);
        if (task == null) {
            return;
        }
        if (!"fullscreen".equalsIgnoreCase(task.mode)) {
            applyTaskWindowingMode(task.id, 1, false);
        }
        if (task.displayId != target.displayId && isOnlyTaskInStack(tasks, task)) {
            moveStackToDisplay(task.stackId, target.displayId);
        }
    }

    private boolean recreateSplitTask(List<WindowTask> tasks, SplitTarget target) throws AmFailure {
        WindowTask task = findTaskForPackage(tasks, target.packageName);
        if (task != null) {
            System.err.println("vd split remove task=" + task.id + " pkg=" + target.packageName
                    + " actualDisplay=" + task.displayId + " targetDisplay=" + target.displayId);
            boolean removed = taskRemoveDelegate != null
                    ? taskRemoveDelegate.removeTask(task.id)
                    : (invokeRemoveTask("android.app.ActivityTaskManager", task.id)
                            || invokeRemoveTask("android.app.ActivityManager", task.id));
            if (!removed && isOnlyTaskInStack(tasks, task)) {
                am.run("am", "stack", "remove", Integer.toString(task.stackId));
                removed = true;
            }
            if (!removed) {
                System.err.println("vd split remove failed task=" + task.id);
                return false;
            }
        }
        startActivityOnDisplay(target.displayId, target.packageName, target.component);
        return true;
    }

    private SplitPlacement verifySplitPlacement(SplitTarget left, SplitTarget right) throws AmFailure {
        SplitPlacement placement = readSplitPlacement(left, right);
        for (int attempt = 0; attempt < DISPLAY_VERIFY_RETRIES && !placement.isOk(); attempt++) {
            sleepQuietly(DISPLAY_VERIFY_SLEEP_MS);
            placement = readSplitPlacement(left, right);
        }
        return placement;
    }

    private SplitPlacement readSplitPlacement(SplitTarget left, SplitTarget right) throws AmFailure {
        List<WindowTask> tasks = read();
        WindowTask leftTask = findTaskForPackage(tasks, left.packageName);
        WindowTask rightTask = findTaskForPackage(tasks, right.packageName);
        return new SplitPlacement(tasks, leftTask, rightTask, left.displayId, right.displayId);
    }

    private void startActivityOnDisplay(int displayId, String pkg, String component) throws AmFailure {
        String dispStr = Integer.toString(displayId);
        // 0x10200000 = FLAG_ACTIVITY_NEW_TASK | FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
        String flagsHex = "0x10200000";
        if (component != null) {
            try {
                am.run("am", "start", "--display", dispStr, "--windowingMode", "1", "-f", flagsHex, "-n", component);
            } catch (AmFailure firstErr) {
                am.run("am", "start", "--display", dispStr, "-f", flagsHex, "-n", component);
            }
        } else {
            try {
                am.run("am", "start", "--display", dispStr, "--windowingMode", "1", "-f", flagsHex,
                        "-a", "android.intent.action.MAIN", "-c", "android.intent.category.LAUNCHER", "-p", pkg);
            } catch (AmFailure firstErr) {
                am.run("am", "start", "--display", dispStr, "-f", flagsHex,
                        "-a", "android.intent.action.MAIN", "-c", "android.intent.category.LAUNCHER", "-p", pkg);
            }
        }
    }

    private static WindowTask findTaskForPackage(List<WindowTask> tasks, String pkg) {
        WindowTask fallback = null;
        for (int i = 0; i < tasks.size(); i++) {
            WindowTask task = tasks.get(i);
            if (!pkg.equals(task.packageName)) {
                continue;
            }
            if (task.visible) {
                return task;
            }
            if (fallback == null) {
                fallback = task;
            }
        }
        return fallback;
    }

    private static boolean isOnlyTaskInStack(List<WindowTask> tasks, WindowTask target) {
        for (int i = 0; i < tasks.size(); i++) {
            WindowTask task = tasks.get(i);
            if (task.stackId == target.stackId && task.id != target.id) {
                return false;
            }
        }
        return true;
    }

    private static boolean invokeRemoveTask(String serviceClass, int taskId) {
        try {
            Object svc = getService(serviceClass);
            if (svc == null) {
                return false;
            }
            for (Method m : svc.getClass().getMethods()) {
                Class<?>[] p = m.getParameterTypes();
                if ("removeTask".equals(m.getName()) && p.length == 1 && p[0] == int.class) {
                    m.setAccessible(true);
                    Object result = m.invoke(svc, taskId);
                    return !(result instanceof Boolean) || (Boolean) result;
                }
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private static String nullableComponent(String token) {
        return "-".equals(token) ? null : token;
    }

    private static void logSplitPlacement(
            String phase,
            List<WindowTask> tasks,
            SplitTarget left,
            SplitTarget right) {
        WindowTask leftTask = findTaskForPackage(tasks, left.packageName);
        WindowTask rightTask = findTaskForPackage(tasks, right.packageName);
        System.err.println("vd split " + phase
                + " left=" + taskPlacement(leftTask) + " right=" + taskPlacement(rightTask));
    }

    private static String taskPlacement(WindowTask task) {
        return task == null ? "missing" : "task=" + task.id + ",stack=" + task.stackId + ",display=" + task.displayId;
    }

    private static String displayPlacement(WindowTask task) {
        return task == null ? "missing" : Integer.toString(task.displayId);
    }

    private static final class SplitTarget {
        final int displayId;
        final String packageName;
        final String component;

        SplitTarget(int displayId, String packageName, String component) {
            this.displayId = displayId;
            this.packageName = packageName;
            this.component = component;
        }
    }

    private static final class SplitPlacement {
        final List<WindowTask> tasks;
        final WindowTask leftTask;
        final WindowTask rightTask;
        final boolean leftOk;
        final boolean rightOk;

        SplitPlacement(
                List<WindowTask> tasks,
                WindowTask leftTask,
                WindowTask rightTask,
                int leftDisplayId,
                int rightDisplayId) {
            this.tasks = tasks;
            this.leftTask = leftTask;
            this.rightTask = rightTask;
            this.leftOk = leftTask != null && leftTask.displayId == leftDisplayId;
            this.rightOk = rightTask != null && rightTask.displayId == rightDisplayId;
        }

        boolean isOk() {
            return leftOk && rightOk;
        }
    }

    private String movePackageToDisplay(String pkg, int displayId) throws AmFailure {
        if (!isSafeToken(pkg)) {
            return "ERR bad_args\n";
        }
        if (Protocol.LAUNCHER_PACKAGE.equals(pkg)) {
            return "ERR launcher\n";
        }
        List<WindowTask> tasks = read();
        boolean movedAny = false;
        for (int i = 0; i < tasks.size(); i++) {
            WindowTask task = tasks.get(i);
            if (!pkg.equals(task.packageName)) {
                continue;
            }
            if (task.displayId != displayId) {
                if (!"fullscreen".equalsIgnoreCase(task.mode)) {
                    applyTaskWindowingMode(task.id, 1, false);
                }
                moveStackToDisplay(task.stackId, displayId);
            }
            movedAny = true;
        }
        return movedAny ? "OK\n" : "ERR not_found\n";
    }

    private String sendKey(int displayId, int keyCode) {
        if (keyCode <= 0) {
            return "ERR bad_args\n";
        }
        if (inputDelegate != null && inputDelegate.sendKey(displayId, keyCode)) {
            return "OK\n";
        }
        return "ERR failed\n";
    }

    private String registerVdAgent() {
        if (vdAgentDelegate == null) {
            return "ERR unsupported\n";
        }
        String resp = vdAgentDelegate.registerVdAgent();
        if (resp == null || resp.isEmpty()) {
            return "ERR failed\n";
        }
        return resp.endsWith("\n") ? resp : (resp + "\n");
    }

    private void moveStackToDisplay(int stackId, int displayId) throws AmFailure {
        if (invokeMoveStackToDisplay("android.app.ActivityTaskManager", stackId, displayId)
                || invokeMoveStackToDisplay("android.app.ActivityManager", stackId, displayId)) {
            return;
        }
        am.run("am", "display", "move-stack", Integer.toString(stackId), Integer.toString(displayId));
    }

    private static boolean invokeMoveStackToDisplay(String serviceClass, int stackId, int displayId) {
        try {
            Object svc = getService(serviceClass);
            if (svc == null) {
                return false;
            }
            Method m = findMoveStackToDisplayMethod(svc.getClass());
            if (m == null) {
                return false;
            }
            m.setAccessible(true);
            m.invoke(svc, stackId, displayId);
            return true;
        } catch (Throwable ignored) {
        }
        return false;
    }

    static void applyDontOverrideDisplayInfo(int displayId) {
        try {
            Class<?> wmg = Class.forName("android.view.WindowManagerGlobal");
            Object wm = wmg.getMethod("getWindowManagerService").invoke(null);
            if (wm != null) {
                Method m;
                try {
                    Class<?> iwm = Class.forName("android.view.IWindowManager");
                    m = iwm.getMethod("dontOverrideDisplayInfo", int.class);
                } catch (Throwable ignored) {
                    m = wm.getClass().getMethod("dontOverrideDisplayInfo", int.class);
                }
                m.setAccessible(true);
                m.invoke(wm, displayId);
            }
        } catch (Throwable ignored) {
        }
    }

    /** @return an ERR line, or null when the task may be moved */
    private static String reject(WindowTask task) {
        if (task == null) {
            return "ERR not_found\n";
        }
        if (Protocol.LAUNCHER_PACKAGE.equals(task.packageName)) {
            return "ERR launcher\n";
        }
        return null;
    }

    private void moveStack(int stackId, int left, int top, int right, int bottom) throws AmFailure {
        if (invokeResizeStack("android.app.ActivityTaskManager", stackId, left, top, right, bottom)
                || invokeResizeStack("android.app.ActivityManager", stackId, left, top, right, bottom)) {
            return;
        }
        am.run("am", "stack", "resize", Integer.toString(stackId),
                Integer.toString(left), Integer.toString(top),
                Integer.toString(right), Integer.toString(bottom));
    }

    private void applyResizeTask(int taskId, int left, int top, int right, int bottom) throws AmFailure {
        if (invokeResizeTask("android.app.ActivityTaskManager", taskId, left, top, right, bottom)
                || invokeResizeTask("android.app.ActivityManager", taskId, left, top, right, bottom)) {
            return;
        }
        am.run("am", "task", "resize", Integer.toString(taskId),
                Integer.toString(left), Integer.toString(top),
                Integer.toString(right), Integer.toString(bottom));
    }

    private static boolean invokeResizeStack(String serviceClass, int stackId, int left, int top, int right, int bottom) {
        try {
            Object svc = getService(serviceClass);
            if (svc == null) {
                return false;
            }
            Object rect = newRect(left, top, right, bottom);
            Method m = findResizeStackMethod(svc.getClass(), rect.getClass());
            if (m == null) {
                return false;
            }
            int paramCount = m.getParameterTypes().length;
            if (paramCount == 6) {
                m.invoke(svc, stackId, rect, false, true, false, -1);
                return true;
            }
            if (paramCount == 3) {
                m.invoke(svc, stackId, rect, false);
                return true;
            }
            if (paramCount == 2) {
                m.invoke(svc, stackId, rect);
                return true;
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private static boolean invokeResizeTask(String serviceClass, int taskId, int left, int top, int right, int bottom) {
        try {
            Object svc = getService(serviceClass);
            if (svc == null) {
                return false;
            }
            Object rect = newRect(left, top, right, bottom);
            Method m = findResizeTaskMethod(svc.getClass(), rect.getClass());
            if (m == null) {
                return false;
            }
            int paramCount = m.getParameterTypes().length;
            if (paramCount == 3) {
                try {
                    // 2 = RESIZE_MODE_FORCED: force bounds update even during windowing-mode reconfiguration
                    m.invoke(svc, taskId, rect, 2);
                    return true;
                } catch (Throwable ignored) {
                    m.invoke(svc, taskId, rect, 0);
                    return true;
                }
            }
            if (paramCount == 2) {
                m.invoke(svc, taskId, rect);
                return true;
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private static Method findMoveTaskToBackMethod(Class<?> svcClass) {
        String key = svcClass.getName() + "#moveTaskToBack";
        synchronized (METHOD_CACHE) {
            if (METHOD_CACHE.containsKey(key)) {
                Object cached = METHOD_CACHE.get(key);
                return cached == MISSING_METHOD ? null : (Method) cached;
            }
            Method found = null;
            for (Method m : svcClass.getMethods()) {
                if ("moveTaskToBack".equals(m.getName())) {
                    Class<?>[] p = m.getParameterTypes();
                    if (p.length == 1 && p[0] == int.class) {
                        found = m;
                        break;
                    }
                }
            }
            METHOD_CACHE.put(key, found != null ? found : MISSING_METHOD);
            return found;
        }
    }

    private static Method findMoveStackToDisplayMethod(Class<?> svcClass) {
        String key = svcClass.getName() + "#moveStackToDisplay";
        synchronized (METHOD_CACHE) {
            if (METHOD_CACHE.containsKey(key)) {
                Object cached = METHOD_CACHE.get(key);
                return cached == MISSING_METHOD ? null : (Method) cached;
            }
            Method found = null;
            for (Method m : svcClass.getMethods()) {
                if ("moveStackToDisplay".equals(m.getName())) {
                    Class<?>[] p = m.getParameterTypes();
                    if (p.length == 2 && p[0] == int.class && p[1] == int.class) {
                        found = m;
                        break;
                    }
                }
            }
            METHOD_CACHE.put(key, found != null ? found : MISSING_METHOD);
            return found;
        }
    }

    private static Method findSetTaskWindowingModeMethod(Class<?> svcClass) {
        String key = svcClass.getName() + "#setTaskWindowingMode";
        synchronized (METHOD_CACHE) {
            if (METHOD_CACHE.containsKey(key)) {
                Object cached = METHOD_CACHE.get(key);
                return cached == MISSING_METHOD ? null : (Method) cached;
            }
            Method found = null;
            for (Method m : svcClass.getMethods()) {
                if ("setTaskWindowingMode".equals(m.getName())) {
                    Class<?>[] p = m.getParameterTypes();
                    if (p.length == 3 && p[0] == int.class && p[1] == int.class && p[2] == boolean.class) {
                        found = m;
                        break;
                    }
                }
            }
            METHOD_CACHE.put(key, found != null ? found : MISSING_METHOD);
            return found;
        }
    }

    private static Method findResizeStackMethod(Class<?> svcClass, Class<?> rectClass) {
        String key = svcClass.getName() + "#resizeStack";
        synchronized (METHOD_CACHE) {
            if (METHOD_CACHE.containsKey(key)) {
                Object cached = METHOD_CACHE.get(key);
                return cached == MISSING_METHOD ? null : (Method) cached;
            }
            Method found = null;
            for (Method m : svcClass.getMethods()) {
                if (!"resizeStack".equals(m.getName())) {
                    continue;
                }
                Class<?>[] p = m.getParameterTypes();
                if ((p.length == 6 && p[0] == int.class && p[1] == rectClass
                        && p[2] == boolean.class && p[3] == boolean.class && p[4] == boolean.class && p[5] == int.class)
                        || (p.length == 3 && p[0] == int.class && p[1] == rectClass && p[2] == boolean.class)
                        || (p.length == 2 && p[0] == int.class && p[1] == rectClass)) {
                    found = m;
                    break;
                }
            }
            METHOD_CACHE.put(key, found != null ? found : MISSING_METHOD);
            return found;
        }
    }

    private static Method findResizeTaskMethod(Class<?> svcClass, Class<?> rectClass) {
        String key = svcClass.getName() + "#resizeTask";
        synchronized (METHOD_CACHE) {
            if (METHOD_CACHE.containsKey(key)) {
                Object cached = METHOD_CACHE.get(key);
                return cached == MISSING_METHOD ? null : (Method) cached;
            }
            Method found = null;
            for (Method m : svcClass.getMethods()) {
                if (!"resizeTask".equals(m.getName())) {
                    continue;
                }
                Class<?>[] p = m.getParameterTypes();
                if ((p.length == 3 && p[0] == int.class && p[1] == rectClass && p[2] == int.class)
                        || (p.length == 2 && p[0] == int.class && p[1] == rectClass)) {
                    found = m;
                    break;
                }
            }
            METHOD_CACHE.put(key, found != null ? found : MISSING_METHOD);
            return found;
        }
    }

    private List<WindowTask> read() throws AmFailure {
        List<WindowTask> binderTasks = readViaBinder();
        if (binderTasks != null) {
            return binderTasks;
        }
        return StackListParser.parse(am.run("am", "stack", "list"));
    }

    private static List<WindowTask> readViaBinder() {
        List<?> infos = fetchAllStackInfos("android.app.ActivityTaskManager");
        if (infos == null) {
            infos = fetchAllStackInfos("android.app.ActivityManager");
        }
        if (infos == null || infos.isEmpty()) {
            return null;
        }
        try {
            List<WindowTask> tasks = new ArrayList<WindowTask>();
            for (int i = 0; i < infos.size(); i++) {
                Object info = infos.get(i);
                if (info == null) {
                    continue;
                }
                Class<?> infoClass = info.getClass();
                int stackId = infoClass.getField("stackId").getInt(info);
                Object stackBoundsObj = infoClass.getField("bounds").get(info);
                int[] sb = stackBoundsObj != null ? readRect(stackBoundsObj) : new int[]{0, 0, 0, 0};
                int[] taskIds = (int[]) infoClass.getField("taskIds").get(info);
                if (taskIds == null || taskIds.length == 0) {
                    continue;
                }
                String[] taskNames = (String[]) infoClass.getField("taskNames").get(info);
                Object[] taskBounds = null;
                try {
                    taskBounds = (Object[]) infoClass.getField("taskBounds").get(info);
                } catch (Throwable ignored) {
                }
                boolean visible = false;
                try {
                    visible = infoClass.getField("visible").getBoolean(info);
                } catch (Throwable ignored) {
                }
                int displayId = 0;
                try {
                    displayId = infoClass.getField("displayId").getInt(info);
                } catch (Throwable ignored) {
                }
                Object topActivity = null;
                try {
                    topActivity = infoClass.getField("topActivity").get(info);
                } catch (Throwable ignored) {
                }
                String mode = readWindowingMode(infoClass, info);

                for (int j = 0; j < taskIds.length; j++) {
                    int tid = taskIds[j];
                    String rawName = (taskNames != null && j < taskNames.length) ? taskNames[j] : null;
                    String pkg = "unknown";
                    String act = "unknown";
                    if (rawName != null && !rawName.isEmpty()) {
                        int slash = rawName.indexOf('/');
                        if (slash > 0) {
                            pkg = rawName.substring(0, slash);
                            act = slash + 1 < rawName.length() ? rawName.substring(slash + 1) : "unknown";
                        } else {
                            pkg = rawName;
                        }
                    } else if (topActivity != null) {
                        pkg = String.valueOf(topActivity.getClass().getMethod("getPackageName").invoke(topActivity));
                        act = String.valueOf(topActivity.getClass().getMethod("getClassName").invoke(topActivity));
                    }
                    int[] tb = (taskBounds != null && j < taskBounds.length && taskBounds[j] != null)
                            ? readRect(taskBounds[j])
                            : sb;
                    tasks.add(new WindowTask(
                            tid,
                            stackId,
                            pkg,
                            act,
                            mode,
                            tb[0], tb[1], tb[2], tb[3],
                            sb[0], sb[1], sb[2], sb[3],
                            visible,
                            displayId));
                }
            }
            return tasks;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static List<?> fetchAllStackInfos(String serviceClass) {
        return fetchAllStackInfos(serviceClass, null);
    }

    private static List<?> fetchAllStackInfos(String serviceClass, String[] errorOut) {
        try {
            Object svc = getService(serviceClass, errorOut);
            if (svc == null) {
                return null;
            }
            Method m = svc.getClass().getMethod("getAllStackInfos");
            m.setAccessible(true);
            Object result = m.invoke(svc);
            if (result instanceof List) {
                return (List<?>) result;
            }
            if (errorOut != null) {
                errorOut[0] = "unexpected_result=" + (result == null ? "null" : result.getClass().getName());
            }
        } catch (Throwable err) {
            if (errorOut != null) {
                errorOut[0] = String.valueOf(unwrapErr(err));
            }
        }
        return null;
    }

    private static String readWindowingMode(Class<?> infoClass, Object info) {
        try {
            Object config = infoClass.getField("configuration").get(info);
            if (config == null) {
                return "unknown";
            }
            Object winConfig = config.getClass().getField("windowConfiguration").get(config);
            if (winConfig == null) {
                return "unknown";
            }
            int wm = ((Integer) winConfig.getClass().getMethod("getWindowingMode").invoke(winConfig)).intValue();
            return windowingModeName(wm);
        } catch (Throwable ignored) {
            return "unknown";
        }
    }

    private static String windowingModeName(int wm) {
        switch (wm) {
            case 0:
                return "undefined";
            case 1:
                return "fullscreen";
            case 2:
                return "pinned";
            case 3:
                return "split-screen-primary";
            case 4:
                return "split-screen-secondary";
            case 5:
                return "freeform";
            case 11:
                return "extend";
            default:
                return "mode_" + wm;
        }
    }

    private static Object getService(String serviceClass) {
        return getService(serviceClass, null);
    }

    private static Object getService(String serviceClass, String[] errorOut) {
        try {
            Class<?> cls = Class.forName(serviceClass);
            Object svc = cls.getMethod("getService").invoke(null);
            if (svc == null && errorOut != null) {
                errorOut[0] = "getService_returned_null";
            }
            return svc;
        } catch (Throwable err) {
            if (errorOut != null) {
                errorOut[0] = String.valueOf(unwrapErr(err));
            }
            return null;
        }
    }

    private static Throwable unwrapErr(Throwable err) {
        if (err instanceof java.lang.reflect.InvocationTargetException && err.getCause() != null) {
            return err.getCause();
        }
        return err;
    }

    private static Object newRect(int left, int top, int right, int bottom) throws Exception {
        Constructor<?> ctor = cachedRectCtor;
        if (ctor == null) {
            Class<?> rectClass = Class.forName("android.graphics.Rect");
            ctor = rectClass.getConstructor(int.class, int.class, int.class, int.class);
            cachedRectCtor = ctor;
        }
        return ctor.newInstance(left, top, right, bottom);
    }

    static final class FocusResult {
        final boolean ok;
        final String details;

        FocusResult(boolean ok, String details) {
            this.ok = ok;
            this.details = details == null ? "" : details;
        }
    }

    private static final class FocusSnapshot {
        final int displayId;
        final int stackId;
        final int topTaskId;
        final String summary;

        FocusSnapshot(int displayId, int stackId, int topTaskId, String summary) {
            this.displayId = displayId;
            this.stackId = stackId;
            this.topTaskId = topTaskId;
            this.summary = summary;
        }
    }

    private String focusDisplayCommand(int displayId) throws AmFailure {
        if (displayId <= 0) {
            return "ERR bad_args\n";
        }
        if (focusDelegate != null) {
            WindowTask target = findTopTaskForDisplay(read(), displayId);
            if (target == null) {
                return "ERR not_found\n";
            }
            return focusDelegate.focus(target.id, target.stackId) ? "OK\n" : "ERR failed\n";
        }
        FocusResult res = focusDisplayWithDetails(displayId);
        if (!res.ok) {
            System.err.println("focusDisplayCommand failed display=" + displayId + " " + res.details);
            if (res.details.startsWith("no_task_on_display=")
                    || res.details.startsWith("infos_empty")
                    || res.details.startsWith("infos_null")) {
                WindowTask target = findTopTaskForDisplay(read(), displayId);
                if (target == null) {
                    return "ERR not_found\n";
                }
                FocusResult fallback = focusTaskOrStackWithDetails(
                        displayId,
                        target.id,
                        target.stackId,
                        "fallback",
                        describeCurrentFocusSnapshot(),
                        true);
                if (!fallback.ok) {
                    System.err.println("focusDisplayCommand fallback failed display=" + displayId
                            + " " + fallback.details);
                }
                return fallback.ok ? "OK\n" : "ERR failed\n";
            }
            return "ERR failed\n";
        }
        return "OK\n";
    }

    static boolean focusDisplay(int displayId) {
        return focusDisplayWithDetails(displayId).ok;
    }

    static FocusResult focusDisplayWithDetails(int displayId) {
        if (displayId <= 0) {
            String msg = "invalid_displayId=" + displayId;
            System.err.println("focusDisplay " + msg);
            return new FocusResult(false, msg);
        }
        FocusSnapshot beforeFocus = describeCurrentFocusSnapshot();
        String[] atmErr = new String[1];
        List<?> infos = fetchAllStackInfos("android.app.ActivityTaskManager", atmErr);
        String[] amErr = new String[1];
        if (infos == null) {
            infos = fetchAllStackInfos("android.app.ActivityManager", amErr);
        }
        if (infos == null || infos.isEmpty()) {
            StringBuilder fallbackDiag = new StringBuilder();
            List<WindowTask> fallbackTasks = fetchTasksViaAmFallback(fallbackDiag);
            if (fallbackTasks != null && !fallbackTasks.isEmpty()) {
                String fallbackSummary = summarizeWindowTasks(fallbackTasks);
                WindowTask top = findTopTaskForDisplay(fallbackTasks, displayId);
                if (top != null) {
                    return focusTaskOrStackWithDetails(
                            displayId,
                            top.id,
                            top.stackId,
                            fallbackSummary + " (" + fallbackDiag + ")",
                            beforeFocus,
                            true);
                }
                String msg = "no_task_on_display=" + displayId
                        + " stacks=[" + fallbackSummary + "]"
                        + " amFallback=[" + fallbackDiag + "]"
                        + " before=[" + beforeFocus.summary + "]";
                System.err.println("focusDisplay " + msg);
                return new FocusResult(false, msg);
            }
            String prefix = infos == null ? "infos_null" : "infos_empty";
            String msg = prefix + " display=" + displayId
                    + (infos == null ? (" atm=" + atmErr[0] + " am=" + amErr[0]) : "")
                    + " amFallback=[" + fallbackDiag + "]"
                    + " before=[" + beforeFocus.summary + "]";
            System.err.println("focusDisplay " + msg);
            return new FocusResult(false, msg);
        }

        int bestTaskId = -1;
        int bestStackId = -1;
        boolean bestVisible = false;
        int bestPosition = Integer.MIN_VALUE;
        int bestIndex = Integer.MAX_VALUE;
        StringBuilder stackSummary = new StringBuilder();
        StringBuilder stackErrors = new StringBuilder();

        for (int i = 0; i < infos.size(); i++) {
            Object info = infos.get(i);
            if (info == null) {
                continue;
            }
            try {
                Class<?> infoClass = info.getClass();
                int infoDisplayId = infoClass.getField("displayId").getInt(info);
                int stackId = infoClass.getField("stackId").getInt(info);
                int[] taskIds = (int[]) infoClass.getField("taskIds").get(info);
                boolean visible = false;
                try {
                    visible = infoClass.getField("visible").getBoolean(info);
                } catch (Throwable ignored) {
                }
                if (stackSummary.length() > 0) {
                    stackSummary.append(", ");
                }
                stackSummary.append("d=").append(infoDisplayId)
                        .append(" s=").append(stackId)
                        .append(" n=").append(taskIds == null ? -1 : taskIds.length)
                        .append(visible ? "V" : "H");
                if (infoDisplayId != displayId) {
                    continue;
                }
                if (taskIds == null || taskIds.length == 0) {
                    continue;
                }
                int position = Integer.MIN_VALUE;
                try {
                    position = infoClass.getField("position").getInt(info);
                } catch (Throwable ignored) {
                }
                String[] taskNames = null;
                try {
                    taskNames = (String[]) infoClass.getField("taskNames").get(info);
                } catch (Throwable ignored) {
                }
                int candidateTaskId = -1;
                for (int j = taskIds.length - 1; j >= 0; j--) {
                    String rawName = (taskNames != null && j < taskNames.length) ? taskNames[j] : null;
                    if (rawName != null && (Protocol.LAUNCHER_PACKAGE.equals(rawName)
                            || rawName.startsWith(Protocol.LAUNCHER_PACKAGE + "/"))) {
                        continue;
                    }
                    candidateTaskId = taskIds[j];
                    break;
                }
                if (candidateTaskId < 0) {
                    continue;
                }
                boolean better;
                if (bestTaskId < 0) {
                    better = true;
                } else if (visible != bestVisible) {
                    better = visible;
                } else if (position != bestPosition) {
                    better = position > bestPosition;
                } else {
                    better = i < bestIndex;
                }
                if (better) {
                    bestTaskId = candidateTaskId;
                    bestStackId = stackId;
                    bestVisible = visible;
                    bestPosition = position;
                    bestIndex = i;
                }
            } catch (Throwable err) {
                String errText = "idx=" + i + ":" + unwrapErr(err);
                appendAttempt(stackErrors, errText);
                System.err.println("focusDisplay StackInfo read failed display=" + displayId + " " + errText);
            }
        }
        if (bestTaskId < 0) {
            String msg = "no_task_on_display=" + displayId
                    + " stacks=[" + stackSummary + "]"
                    + (stackErrors.length() > 0 ? " stackErrors=[" + stackErrors + "]" : "")
                    + " before=[" + beforeFocus.summary + "]";
            System.err.println("focusDisplay " + msg);
            return new FocusResult(false, msg);
        }
        return focusTaskOrStackWithDetails(
                displayId,
                bestTaskId,
                bestStackId,
                stackSummary.toString(),
                beforeFocus,
                true);
    }

    static WindowTask findTopTaskForDisplay(List<WindowTask> tasks, int targetDisplayId) {
        WindowTask best = null;
        for (int i = 0; i < tasks.size(); i++) {
            WindowTask task = tasks.get(i);
            if (task.displayId != targetDisplayId || Protocol.LAUNCHER_PACKAGE.equals(task.packageName)) {
                continue;
            }
            if (best == null) {
                best = task;
                continue;
            }
            if (task.visible != best.visible) {
                if (task.visible) {
                    best = task;
                }
            } else if (task.stackId == best.stackId) {
                // Within the same stack, taskIds are bottom-to-top in readViaBinder().
                best = task;
            }
        }
        return best;
    }

    private static FocusResult focusTaskOrStackWithDetails(
            int targetDisplayId,
            int taskId,
            int stackId,
            String stackSummary,
            FocusSnapshot beforeFocus,
            boolean logFailures) {
        StringBuilder attempts = new StringBuilder();
        FocusSnapshot[] afterOut = new FocusSnapshot[]{beforeFocus};
        String methodUsed = null;

        if (taskId >= 0) {
            methodUsed = tryFocusMethodsAndVerify(
                    targetDisplayId,
                    new String[]{"android.app.ActivityTaskManager", "android.app.ActivityManager"},
                    new String[]{"setFocusedTask"},
                    taskId,
                    attempts,
                    afterOut);
        }
        if (methodUsed == null && stackId >= 0) {
            methodUsed = tryFocusMethodsAndVerify(
                    targetDisplayId,
                    new String[]{"android.app.ActivityTaskManager", "android.app.ActivityManager"},
                    new String[]{"setFocusedStack", "setFocusedRootTask"},
                    stackId,
                    attempts,
                    afterOut);
        }
        if (methodUsed == null && taskId >= 0) {
            methodUsed = tryMoveTaskToFrontAndVerify(
                    targetDisplayId,
                    new String[]{"android.app.ActivityTaskManager", "android.app.ActivityManager"},
                    taskId,
                    attempts,
                    afterOut);
        }
        if (methodUsed == null) {
            methodUsed = tryWindowManagerSetFocusedDisplay(targetDisplayId, attempts, afterOut);
        }
        FocusSnapshot afterFocus = afterOut[0];
        if (methodUsed != null) {
            String msg = "method=" + methodUsed
                    + " task=" + taskId
                    + " stack=" + stackId
                    + " before=[" + beforeFocus.summary + "]"
                    + " after=[" + afterFocus.summary + "]"
                    + (attempts.length() > 0 ? " attempts=[" + attempts + "]" : "");
            return new FocusResult(true, msg);
        }

        boolean invokedAny = attempts.indexOf("->afterDisplay=") >= 0;
        String reason = invokedAny ? "focus_mismatch" : "all_focus_methods_failed";
        String msg = reason
                + " targetDisplay=" + targetDisplayId
                + " task=" + taskId
                + " stack=" + stackId
                + " before=[" + beforeFocus.summary + "]"
                + " after=[" + afterFocus.summary + "]"
                + " attempts=[" + attempts + "]"
                + " stacks=[" + stackSummary + "]"
                + " amFocus=[" + describeFocusMethods("android.app.ActivityManager") + "]"
                + " atmFocus=[" + describeFocusMethods("android.app.ActivityTaskManager") + "]"
                + " wmFocus=[" + describeWindowManagerFocusMethods() + "]";
        if (logFailures) {
            System.err.println("focusDisplay " + msg);
        }
        return new FocusResult(false, msg);
    }

    private static String tryFocusMethodsAndVerify(
            int targetDisplayId,
            String[] serviceClasses,
            String[] methodNames,
            int arg,
            StringBuilder attempts,
            FocusSnapshot[] afterOut) {
        for (int s = 0; s < serviceClasses.length; s++) {
            for (int m = 0; m < methodNames.length; m++) {
                if (invokeIntFocusMethod(serviceClasses[s], methodNames[m], arg, attempts)) {
                    String candidate = serviceClasses[s] + "#" + methodNames[m] + "(" + arg + ")";
                    FocusSnapshot snapshot = describeCurrentFocusSnapshot();
                    afterOut[0] = snapshot;
                    if (snapshot.displayId < 0 || snapshot.displayId == targetDisplayId) {
                        return candidate;
                    }
                    appendAttempt(attempts, candidate + "->afterDisplay=" + snapshot.displayId);
                }
            }
        }
        return null;
    }

    private static String tryMoveTaskToFrontAndVerify(
            int targetDisplayId,
            String[] serviceClasses,
            int taskId,
            StringBuilder attempts,
            FocusSnapshot[] afterOut) {
        for (int s = 0; s < serviceClasses.length; s++) {
            String serviceClass = serviceClasses[s];
            String[] svcErr = new String[1];
            Object svc = getService(serviceClass, svcErr);
            if (svc == null) {
                appendAttempt(attempts, serviceClass + "#moveTaskToFront:svc=" + svcErr[0]);
                continue;
            }
            Method twoArg = null;
            Method threeArg = null;
            for (Method m : svc.getClass().getMethods()) {
                if (!"moveTaskToFront".equals(m.getName())) {
                    continue;
                }
                Class<?>[] p = m.getParameterTypes();
                if (p.length == 2 && p[0] == int.class && p[1] == int.class) {
                    m.setAccessible(true);
                    twoArg = m;
                } else if (p.length == 3 && p[0] == int.class && p[1] == int.class) {
                    m.setAccessible(true);
                    threeArg = m;
                }
            }
            Method target = twoArg != null ? twoArg : threeArg;
            if (target == null) {
                appendAttempt(attempts, serviceClass + "#moveTaskToFront:missing");
                continue;
            }
            try {
                if (target == twoArg) {
                    target.invoke(svc, taskId, 0);
                } else {
                    target.invoke(svc, taskId, 0, null);
                }
                String candidate = serviceClass + "#moveTaskToFront(" + taskId + ")";
                FocusSnapshot snapshot = describeCurrentFocusSnapshot();
                afterOut[0] = snapshot;
                if (snapshot.displayId < 0 || snapshot.displayId == targetDisplayId) {
                    return candidate;
                }
                appendAttempt(attempts, candidate + "->afterDisplay=" + snapshot.displayId);
            } catch (Throwable err) {
                Throwable root = unwrapErr(err);
                System.err.println("focus " + serviceClass + "#moveTaskToFront(" + taskId + ") failed: " + root);
                appendAttempt(attempts, serviceClass + "#moveTaskToFront(" + taskId + "):err=" + root);
            }
        }
        return null;
    }

    private static String tryWindowManagerSetFocusedDisplay(
            int targetDisplayId,
            StringBuilder attempts,
            FocusSnapshot[] afterOut) {
        Object wm = getWindowManagerService();
        if (wm == null) {
            appendAttempt(attempts, "WMS#setFocusedDisplay:wm=null");
            return null;
        }
        Method m = findSingleIntMethod(wm.getClass(), "setFocusedDisplay");
        if (m == null) {
            appendAttempt(attempts, "WMS#setFocusedDisplay(int):missing");
            return null;
        }
        try {
            m.invoke(wm, targetDisplayId);
            String candidate = "WMS#setFocusedDisplay(" + targetDisplayId + ")";
            FocusSnapshot snapshot = describeCurrentFocusSnapshot();
            afterOut[0] = snapshot;
            if (snapshot.displayId < 0 || snapshot.displayId == targetDisplayId) {
                return candidate;
            }
            appendAttempt(attempts, candidate + "->afterDisplay=" + snapshot.displayId);
        } catch (Throwable err) {
            Throwable root = unwrapErr(err);
            System.err.println("focus WMS#setFocusedDisplay(" + targetDisplayId + ") failed: " + root);
            appendAttempt(attempts, "WMS#setFocusedDisplay(" + targetDisplayId + "):err=" + root);
        }
        return null;
    }

    private static List<WindowTask> fetchTasksViaAmFallback(StringBuilder diag) {
        StringBuilder shellErr = new StringBuilder();
        List<WindowTask> shellTasks = fetchTasksViaAmShellCommand(shellErr);
        if (shellTasks != null && !shellTasks.isEmpty()) {
            appendAttempt(diag, "src=am_shell count=" + shellTasks.size());
            return shellTasks;
        }
        appendAttempt(diag, "am_shell=" + (shellErr.length() > 0 ? shellErr : "empty"));

        StringBuilder execErr = new StringBuilder();
        List<WindowTask> execTasks = fetchTasksViaAmExec(execErr);
        if (execTasks != null && !execTasks.isEmpty()) {
            appendAttempt(diag, "src=am_exec count=" + execTasks.size());
            return execTasks;
        }
        appendAttempt(diag, "am_exec=" + (execErr.length() > 0 ? execErr : "empty"));
        return null;
    }

    private static List<WindowTask> fetchTasksViaAmShellCommand(StringBuilder errOut) {
        Class<?> osClass = null;
        FileDescriptor inFd = null;
        FileDescriptor outRead = null;
        FileDescriptor outWrite = null;
        try {
            String[] svcErr = new String[1];
            Object iam = getService("android.app.ActivityManager", svcErr);
            if (iam == null) {
                errOut.append("iam=").append(svcErr[0]);
                return null;
            }
            Object binder = iam.getClass().getMethod("asBinder").invoke(iam);
            if (binder == null) {
                errOut.append("binder_null");
                return null;
            }
            Method shellMethod = findShellCommandMethod(binder.getClass());
            if (shellMethod == null) {
                errOut.append("shellCommand_missing");
                return null;
            }
            osClass = Class.forName("android.system.Os");
            Class<?> osConstants = Class.forName("android.system.OsConstants");
            int oRdOnly = osConstants.getField("O_RDONLY").getInt(null);
            inFd = (FileDescriptor) osClass.getMethod("open", String.class, int.class, int.class)
                    .invoke(null, "/dev/null", oRdOnly, 0);
            FileDescriptor[] pipe = (FileDescriptor[]) osClass.getMethod("pipe").invoke(null);
            outRead = pipe[0];
            outWrite = pipe[1];

            Class<?> rrClass = Class.forName("android.os.ResultReceiver");
            Class<?> handlerClass = Class.forName("android.os.Handler");
            Object resultReceiver = rrClass.getConstructor(handlerClass).newInstance((Object) null);
            Object shellCallback = null;
            try {
                shellCallback = shellMethod.getParameterTypes()[4].getConstructor().newInstance();
            } catch (Throwable ignored) {
            }

            final ByteArrayOutputStream outBuf = new ByteArrayOutputStream();
            final FileDescriptor readFd = outRead;
            Thread reader = new Thread(new Runnable() {
                @Override
                public void run() {
                    FileInputStream fis = new FileInputStream(readFd);
                    byte[] buf = new byte[4096];
                    try {
                        int n;
                        while ((n = fis.read(buf)) > 0) {
                            if (outBuf.size() < 512 * 1024) {
                                outBuf.write(buf, 0, n);
                            }
                        }
                    } catch (Throwable ignored) {
                    }
                }
            }, "dclwm-am-shell-read");
            reader.setDaemon(true);
            reader.start();

            shellMethod.invoke(
                    binder,
                    inFd,
                    outWrite,
                    outWrite,
                    new String[]{"stack", "list"},
                    shellCallback,
                    resultReceiver);
            closeFdQuietly(osClass, outWrite);
            outWrite = null;
            reader.join(1500L);

            String text = new String(outBuf.toByteArray(), Charset.forName("UTF-8"));
            List<WindowTask> parsed = StackListParser.parse(text);
            if (parsed.isEmpty()) {
                errOut.append("parsed_empty len=").append(text.length());
                if (!text.isEmpty()) {
                    errOut.append(" sample=").append(text.substring(0, Math.min(120, text.length())).replace('\n', '|'));
                }
            }
            return parsed;
        } catch (Throwable err) {
            errOut.append(unwrapErr(err));
            return null;
        } finally {
            closeFdQuietly(osClass, outWrite);
            closeFdQuietly(osClass, outRead);
            closeFdQuietly(osClass, inFd);
        }
    }

    private static List<WindowTask> fetchTasksViaAmExec(StringBuilder errOut) {
        Process proc = null;
        try {
            ProcessBuilder pb = new ProcessBuilder("am", "stack", "list");
            pb.redirectErrorStream(true);
            proc = pb.start();
            final InputStream is = proc.getInputStream();
            final ByteArrayOutputStream outBuf = new ByteArrayOutputStream();
            Thread reader = new Thread(new Runnable() {
                @Override
                public void run() {
                    byte[] buf = new byte[4096];
                    try {
                        int n;
                        while ((n = is.read(buf)) > 0) {
                            if (outBuf.size() < 512 * 1024) {
                                outBuf.write(buf, 0, n);
                            }
                        }
                    } catch (Throwable ignored) {
                    }
                }
            }, "dclwm-am-exec-read");
            reader.setDaemon(true);
            reader.start();
            boolean finished = proc.waitFor(1500L, TimeUnit.MILLISECONDS);
            if (!finished) {
                proc.destroyForcibly();
                errOut.append("timeout");
                return null;
            }
            reader.join(500L);
            int code = proc.exitValue();
            String text = new String(outBuf.toByteArray(), Charset.forName("UTF-8"));
            if (code != 0) {
                errOut.append("exit=").append(code);
                if (!text.isEmpty()) {
                    errOut.append(" out=").append(text.substring(0, Math.min(120, text.length())).replace('\n', '|'));
                }
                return null;
            }
            List<WindowTask> parsed = StackListParser.parse(text);
            if (parsed.isEmpty()) {
                errOut.append("parsed_empty len=").append(text.length());
            }
            return parsed;
        } catch (Throwable err) {
            errOut.append(unwrapErr(err));
            return null;
        } finally {
            if (proc != null) {
                try {
                    proc.destroy();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private static Method findShellCommandMethod(Class<?> binderClass) {
        for (Method m : binderClass.getMethods()) {
            if (!"shellCommand".equals(m.getName())) {
                continue;
            }
            Class<?>[] p = m.getParameterTypes();
            if (p.length == 6
                    && p[0] == FileDescriptor.class
                    && p[1] == FileDescriptor.class
                    && p[2] == FileDescriptor.class
                    && p[3] == String[].class) {
                m.setAccessible(true);
                return m;
            }
        }
        return null;
    }

    private static void closeFdQuietly(Class<?> osClass, FileDescriptor fd) {
        if (osClass == null || fd == null) {
            return;
        }
        try {
            osClass.getMethod("close", FileDescriptor.class).invoke(null, fd);
        } catch (Throwable ignored) {
        }
    }

    private static String summarizeWindowTasks(List<WindowTask> tasks) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < tasks.size(); i++) {
            WindowTask t = tasks.get(i);
            if (sb.length() > 0) {
                sb.append(", ");
            }
            sb.append("d=").append(t.displayId)
                    .append(" s=").append(t.stackId)
                    .append(" t=").append(t.id)
                    .append(" ").append(t.packageName)
                    .append(t.visible ? "V" : "H");
        }
        return sb.toString();
    }

    private static FocusSnapshot describeCurrentFocusSnapshot() {
        String[] atmErr = new String[1];
        Object info = fetchFocusedStackInfo("android.app.ActivityTaskManager", atmErr);
        String source = "ATM";
        String[] amErr = new String[1];
        if (info == null && atmErr[0] != null) {
            info = fetchFocusedStackInfo("android.app.ActivityManager", amErr);
            if (info != null || amErr[0] == null) {
                source = "AM";
            }
        }
        int focusedDisplay = -1;
        int focusedStack = -1;
        int topTask = -1;
        StringBuilder sb = new StringBuilder();
        if (info != null) {
            try {
                Class<?> infoClass = info.getClass();
                focusedDisplay = infoClass.getField("displayId").getInt(info);
                focusedStack = infoClass.getField("stackId").getInt(info);
                int[] taskIds = (int[]) infoClass.getField("taskIds").get(info);
                if (taskIds != null && taskIds.length > 0) {
                    topTask = taskIds[taskIds.length - 1];
                }
                Object topActivity = null;
                try {
                    topActivity = infoClass.getField("topActivity").get(info);
                } catch (Throwable ignored) {
                }
                sb.append(source)
                        .append(":d=").append(focusedDisplay)
                        .append(" s=").append(focusedStack)
                        .append(" t=").append(topTask);
                if (topActivity != null) {
                    String shortTop = String.valueOf(topActivity.getClass().getMethod("flattenToShortString").invoke(topActivity));
                    sb.append(" top=").append(shortTop);
                }
            } catch (Throwable err) {
                sb.append(source).append(":err=").append(unwrapErr(err));
            }
        } else {
            sb.append("stackInfo=null");
            if (atmErr[0] != null) {
                sb.append(" atm=").append(atmErr[0]);
            }
            if (amErr[0] != null) {
                sb.append(" am=").append(amErr[0]);
            }
        }
        String wmState = describeWindowManagerFocusState();
        if (!wmState.isEmpty()) {
            sb.append(" ").append(wmState);
        }
        return new FocusSnapshot(focusedDisplay, focusedStack, topTask, sb.toString());
    }

    private static Object fetchFocusedStackInfo(String serviceClass, String[] errorOut) {
        try {
            Object svc = getService(serviceClass, errorOut);
            if (svc == null) {
                return null;
            }
            Method m = svc.getClass().getMethod("getFocusedStackInfo");
            m.setAccessible(true);
            return m.invoke(svc);
        } catch (Throwable err) {
            if (errorOut != null) {
                errorOut[0] = String.valueOf(unwrapErr(err));
            }
            return null;
        }
    }

    private static String describeWindowManagerFocusState() {
        try {
            Object wm = getWindowManagerService();
            if (wm == null) {
                return "";
            }
            StringBuilder sb = new StringBuilder();
            for (Method m : wm.getClass().getMethods()) {
                String name = m.getName();
                if (m.getParameterTypes().length != 0) {
                    continue;
                }
                if ("getFocusedDisplayId".equals(name) || "getFocusedApp".equals(name)) {
                    try {
                        m.setAccessible(true);
                        Object val = m.invoke(wm);
                        if (sb.length() > 0) {
                            sb.append(' ');
                        }
                        sb.append("wm.").append(name).append('=').append(val);
                    } catch (Throwable err) {
                        if (sb.length() > 0) {
                            sb.append(' ');
                        }
                        sb.append("wm.").append(name).append("=err:").append(unwrapErr(err));
                    }
                }
            }
            return sb.toString();
        } catch (Throwable ignored) {
            return "";
        }
    }

    private static Object getWindowManagerService() {
        try {
            Class<?> wmg = Class.forName("android.view.WindowManagerGlobal");
            return wmg.getMethod("getWindowManagerService").invoke(null);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static String describeWindowManagerFocusMethods() {
        Object wm = getWindowManagerService();
        if (wm == null) {
            return "wm=null";
        }
        StringBuilder sb = new StringBuilder();
        for (Method m : wm.getClass().getMethods()) {
            String name = m.getName();
            if (!name.toLowerCase(Locale.ROOT).contains("focus")) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append(", ");
            }
            sb.append(name).append('(');
            Class<?>[] params = m.getParameterTypes();
            for (int i = 0; i < params.length; i++) {
                if (i > 0) {
                    sb.append(',');
                }
                sb.append(params[i].getSimpleName());
            }
            sb.append(')');
        }
        return sb.length() == 0 ? "none" : sb.toString();
    }

    private static boolean invokeIntFocusMethod(
            String serviceClass,
            String methodName,
            int arg,
            StringBuilder attempts) {
        try {
            String[] svcErr = new String[1];
            Object svc = getService(serviceClass, svcErr);
            if (svc == null) {
                appendAttempt(attempts, serviceClass + "#" + methodName + ":svc=" + svcErr[0]);
                return false;
            }
            Method m = findSingleIntMethod(svc.getClass(), methodName);
            if (m == null) {
                appendAttempt(attempts, serviceClass + "#" + methodName + "(int):missing");
                return false;
            }
            m.invoke(svc, arg);
            return true;
        } catch (Throwable err) {
            Throwable root = unwrapErr(err);
            System.err.println("focus " + serviceClass + "#" + methodName + "(" + arg + ") failed: " + root);
            appendAttempt(attempts, serviceClass + "#" + methodName + "(" + arg + "):err=" + root);
            return false;
        }
    }

    private static void appendAttempt(StringBuilder sb, String entry) {
        if (sb == null) {
            return;
        }
        if (sb.length() > 0) {
            sb.append("; ");
        }
        sb.append(entry);
    }

    private static String describeFocusMethods(String serviceClass) {
        String[] svcErr = new String[1];
        Object svc = getService(serviceClass, svcErr);
        if (svc == null) {
            return "svc=" + svcErr[0];
        }
        StringBuilder sb = new StringBuilder();
        for (Method m : svc.getClass().getMethods()) {
            String name = m.getName();
            if (!name.toLowerCase(Locale.ROOT).contains("focus")) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append(", ");
            }
            sb.append(name).append('(');
            Class<?>[] params = m.getParameterTypes();
            for (int i = 0; i < params.length; i++) {
                if (i > 0) {
                    sb.append(',');
                }
                sb.append(params[i].getSimpleName());
            }
            sb.append(')');
        }
        return sb.length() == 0 ? "none" : sb.toString();
    }

    private static Method findSingleIntMethod(Class<?> svcClass, String methodName) {
        String key = svcClass.getName() + "#" + methodName + "(int)";
        synchronized (METHOD_CACHE) {
            if (METHOD_CACHE.containsKey(key)) {
                Object cached = METHOD_CACHE.get(key);
                return cached == MISSING_METHOD ? null : (Method) cached;
            }
            Method found = null;
            for (Method m : svcClass.getMethods()) {
                if (methodName.equals(m.getName())) {
                    Class<?>[] p = m.getParameterTypes();
                    if (p.length == 1 && p[0] == int.class) {
                        m.setAccessible(true);
                        found = m;
                        break;
                    }
                }
            }
            METHOD_CACHE.put(key, found != null ? found : MISSING_METHOD);
            return found;
        }
    }

    private static int[] readRect(Object rect) throws Exception {
        Class<?> rc = rect.getClass();
        return new int[]{
                rc.getField("left").getInt(rect),
                rc.getField("top").getInt(rect),
                rc.getField("right").getInt(rect),
                rc.getField("bottom").getInt(rect)
        };
    }
}
