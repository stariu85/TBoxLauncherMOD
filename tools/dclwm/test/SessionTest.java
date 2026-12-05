package vad.dashing.dclwm;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Desktop checks for the stack-list parser and the command session. */
public final class SessionTest {
    public static void main(String[] args) {
        int failed = 0;
        failed += check("parser", parser());
        failed += check("uid", uid());
        failed += check("forbidden", forbidden());
        failed += check("list", list());
        failed += check("minimize", minimize());
        failed += check("resize", resize());
        failed += check("dismiss", dismiss());
        failed += check("force_stop", forceStop());
        failed += check("force_stop_launcher_rejected", forceStopLauncherRejected());
        failed += check("launcher", launcherProtected());
        failed += check("arm", arm());
        failed += check("arm_force_restart", armForceRestart());
        failed += check("arm_restart_helper_only", armRestartHelperOnly());
        failed += check("version", versionTest());
        failed += check("restore_freeform", restoreFreeformTest());
        failed += check("restore_freeform_already_freeform", restoreFreeformAlreadyFreeformTest());
        failed += check("restore_freeform_retry_resize", restoreFreeformRetryResizeTest());
        failed += check("restore_freeform_launcher", restoreFreeformLauncherTest());
        failed += check("move_task_to_back", moveTaskToBackTest());
        failed += check("set_windowing_mode", setWindowingModeTest());
        failed += check("set_windowing_mode_already_target", setWindowingModeAlreadyTargetTest());
        failed += check("set_windowing_mode_batch", setWindowingModeBatchTest());
        failed += check("launch_on_display", launchOnDisplayTest());
        failed += check("launch_on_display_timeout_no_retry", launchOnDisplayTimeoutNoRetryTest());
        failed += check("launch_on_display_caches_windowing_mode_unsupported", launchOnDisplayCachesWindowingModeUnsupportedTest());
        failed += check("launch_on_display_launcher_rejected", launchOnDisplayLauncherRejectedTest());
        failed += check("launch_split_on_displays", launchSplitOnDisplaysTest());
        failed += check("launch_split_recreate_only_misplaced", launchSplitRecreateOnlyMisplacedTest());
        failed += check("move_pkg_to_display", movePackageToDisplayTest());
        failed += check("send_key", sendKeyTest());
        failed += check("focus_display", focusDisplayTest());
        failed += check("focus_display_snapshot", focusDisplaySnapshotTest());
        failed += check("focus_display_bad_args_and_missing", focusDisplayBadArgsAndMissingTest());
        failed += check("focus_target_cache", focusTargetCacheTest());
        failed += check("register_vd_agent", registerVdAgentTest());
        failed += check("broken_stack_infos_detection", brokenStackInfosFailureDetectionTest());
        if (failed != 0) {
            System.exit(1);
        }
        System.out.println("OK");
    }

    private static int check(String name, boolean ok) {
        if (!ok) {
            System.out.println("FAIL " + name);
            return 1;
        }
        return 0;
    }

    private static boolean parser() {
        List<WindowTask> tasks = StackListParser.parse(sample(344, 37, 1920, 1000, 0, 0, 1920, 1080));
        if (tasks.size() != 2) {
            return false;
        }
        WindowTask app = tasks.get(0);
        WindowTask home = tasks.get(1);
        WindowTask vd = StackListParser.parse(taskOnDisplay(407, 10, 7, "com.example.vd")).get(0);
        return app.id == 406
                && app.stackId == 4
                && "vad.dashing.tbox".equals(app.packageName)
                && "freeform".equals(app.mode)
                && app.left == 344 && app.bottom == 1000
                && app.visible
                && home.id == 402
                && "fullscreen".equals(home.mode)
                && Protocol.LAUNCHER_PACKAGE.equals(home.packageName)
                && vd.displayId == 7
                && vd.format().contains("display=7");
    }

    private static boolean uid() {
        String text = "package:com.example uid:10\npackage:" + Protocol.LAUNCHER_PACKAGE + " uid:10098\n";
        return LauncherUid.parsePmOutput(text, Protocol.LAUNCHER_PACKAGE) == 10098
                && LauncherUid.parsePmOutput("package:other uid:1\n", Protocol.LAUNCHER_PACKAGE) == -1;
    }

    private static boolean forbidden() {
        Fake am = new Fake();
        String response = new Session(am).handle("LIST", 2000, 10098);
        return "ERR forbidden\n".equals(response) && am.calls.isEmpty();
    }

    private static boolean list() {
        Fake am = new Fake();
        am.outputs.add(sample(344, 37, 1920, 1000, 0, 0, 1920, 1080));
        String response = new Session(am).handle("LIST", 10098, 10098);
        return response.startsWith("OK\n")
                && response.contains("task id=406 stack=4 pkg=vad.dashing.tbox")
                && response.endsWith("END\n")
                && am.calls.size() == 1;
    }

    private static boolean minimize() {
        Fake am = new Fake();
        am.outputs.add(sample(344, 37, 1920, 1000, 0, 0, 1920, 1080));
        am.outputs.add("");
        am.outputs.add(sample(2000, 2000, 2088, 2088, 2000, 2000, 2200, 2200));
        String response = new Session(am).handle("MINIMIZE 406", 0, 10098);
        return "OK\n".equals(response)
                && am.calls.get(1).equals(Arrays.asList(
                        "am", "stack", "resize", "4", "2000", "2000", "2200", "2200"));
    }

    private static boolean resize() {
        Fake am = new Fake();
        am.outputs.add(sample(344, 37, 1920, 1000, 0, 0, 1920, 1080));
        am.outputs.add("");
        am.outputs.add("");
        am.outputs.add(sample(80, 120, 700, 700, 80, 120, 700, 700));
        String response = new Session(am).handle("RESIZE 406 80 120 700 700", 10098, 10098);
        return "OK\n".equals(response)
                && am.calls.get(1).equals(Arrays.asList("am", "stack", "resize", "4", "80", "120", "700", "700"))
                && am.calls.get(2).equals(Arrays.asList("am", "task", "resize", "406", "80", "120", "700", "700"));
    }

    private static boolean dismiss() {
        Fake am = new Fake();
        am.outputs.add(sample(344, 37, 1920, 1000, 0, 0, 1920, 1080));
        am.outputs.add("");
        am.outputs.add(homeOnly());
        String response = new Session(am).handle("DISMISS 406", 0, 10098);
        return "OK\n".equals(response)
                && am.calls.get(1).equals(Arrays.asList("am", "stack", "remove", "4"));
    }

    private static boolean forceStop() {
        Fake am = new Fake();
        am.outputs.add("");
        String response = new Session(am).handle("FORCE_STOP com.example.app", 10098, 10098);
        return "OK\n".equals(response)
                && am.calls.equals(java.util.Collections.singletonList(
                        Arrays.asList("am", "force-stop", "com.example.app")));
    }

    private static boolean forceStopLauncherRejected() {
        Fake am = new Fake();
        String response = new Session(am).handle(
                "FORCE_STOP " + Protocol.LAUNCHER_PACKAGE, 10098, 10098);
        return "ERR launcher\n".equals(response) && am.calls.isEmpty();
    }

    private static boolean launcherProtected() {
        Fake am = new Fake();
        am.outputs.add(sample(344, 37, 1920, 1000, 0, 0, 1920, 1080));
        String response = new Session(am).handle("MINIMIZE 402", 0, 10098);
        return "ERR launcher\n".equals(response) && am.calls.size() == 1;
    }

    private static boolean missing() {
        Fake am = new Fake();
        am.outputs.add(homeOnly());
        String response = new Session(am).handle("DISMISS 406", 0, 10098);
        return "ERR not_found\n".equals(response) && am.calls.size() == 1;
    }

    private static boolean arm() {
        String script = ArmScript.text("/data/local/tmp/dclwm.dex");
        return script.indexOf('\r') < 0
                && script.startsWith("#!/system/bin/sh\n")
                && script.contains("DEX='/data/local/tmp/dclwm.dex'\n")
                && script.contains("echo already > \"$MARK\"")
                && script.contains("setsid /system/bin/app_process /system/bin vad.dashing.dclwm.Helper");
    }

    private static boolean armForceRestart() {
        String script = ArmScript.text("/data/local/tmp/dclwm.dex", true);
        return script.indexOf('\r') < 0
                && !script.contains("echo already > \"$MARK\"")
                && script.contains("VDPID=" + Protocol.VD_PID_FILE)
                && script.contains("kill \"$oldvd\"")
                && script.contains("kill \"$old\"")
                && script.contains("kill -9 \"$old\"");
    }

    private static boolean armRestartHelperOnly() {
        String script = ArmScript.text("/data/local/tmp/dclwm.dex", true, false, "abc123");
        return script.indexOf('\r') < 0
                && !script.contains("echo already")
                && !script.contains("kill \"$oldvd\"")
                && script.contains("kill \"$old\"")
                && script.contains("kill -9 \"$old\"")
                && script.contains("echo started abc123 > \"$MARK\"");
    }

    private static boolean versionTest() {
        Fake am = new Fake();
        String response = new Session(am).handle("VERSION", 10098, 10098);
        return ("OK " + Protocol.VERSION + "\n").equals(response) && am.calls.isEmpty();
    }

    private static boolean restoreFreeformTest() {
        Fake am = new Fake();
        am.outputs.add(sampleWithMode("fullscreen", 0, 0, 1920, 1080, 0, 0, 1920, 1080));
        am.outputs.add("");
        am.outputs.add(sample(344, 57, 684, 1006, 0, 0, 1920, 1080));
        am.outputs.add("");
        am.outputs.add("");
        am.outputs.add(sample(80, 120, 700, 700, 80, 120, 700, 700));
        String response = new Session(am).handle("RESTORE_FREEFORM 406 80 120 700 700", 10098, 10098);
        return "OK\n".equals(response)
                && am.calls.size() == 6
                && am.calls.get(1).equals(Arrays.asList("am", "task", "set-windowing-mode", "406", "5"))
                && am.calls.get(3).equals(Arrays.asList("am", "stack", "resize", "4", "80", "120", "700", "700"))
                && am.calls.get(4).equals(Arrays.asList("am", "task", "resize", "406", "80", "120", "700", "700"));
    }

    private static boolean restoreFreeformAlreadyFreeformTest() {
        Fake am = new Fake();
        am.outputs.add(sample(344, 57, 684, 1006, 0, 0, 1920, 1080));
        am.outputs.add("");
        am.outputs.add("");
        am.outputs.add(sample(344, 57, 1920, 1006, 344, 57, 1920, 1006));
        String response = new Session(am).handle("RESTORE_FREEFORM 406 344 57 1920 1006", 10098, 10098);
        return "OK\n".equals(response)
                && am.calls.size() == 4
                && am.calls.get(1).equals(Arrays.asList("am", "stack", "resize", "4", "344", "57", "1920", "1006"))
                && am.calls.get(2).equals(Arrays.asList("am", "task", "resize", "406", "344", "57", "1920", "1006"));
    }

    private static boolean restoreFreeformRetryResizeTest() {
        Fake am = new Fake();
        am.outputs.add(sampleWithMode("fullscreen", 0, 0, 1920, 1080, 0, 0, 1920, 1080));
        am.outputs.add(""); // set-windowing-mode 5
        am.outputs.add(sample(344, 57, 684, 1006, 0, 0, 1920, 1080)); // re-read stack
        am.outputs.add(""); // stack resize
        am.outputs.add(""); // task resize attempt 0
        am.outputs.add(sample(344, 57, 684, 1006, 0, 0, 1920, 1080)); // verify 0: still narrow split bounds!
        am.outputs.add(""); // task resize retry 1
        am.outputs.add(sample(344, 57, 1920, 1006, 344, 57, 1920, 1006)); // verify 1: resized!
        String response = new Session(am).handle("RESTORE_FREEFORM 406 344 57 1920 1006", 10098, 10098);
        return "OK\n".equals(response)
                && am.calls.size() == 8
                && am.calls.get(6).equals(Arrays.asList("am", "task", "resize", "406", "344", "57", "1920", "1006"));
    }

    private static boolean restoreFreeformLauncherTest() {
        Fake am = new Fake();
        am.outputs.add(sample(344, 37, 1920, 1000, 0, 0, 1920, 1080));
        String response = new Session(am).handle("RESTORE_FREEFORM 402 80 120 700 700", 0, 10098);
        return "ERR launcher\n".equals(response) && am.calls.size() == 1;
    }

    private static boolean moveTaskToBackTest() {
        Fake am = new Fake();
        am.outputs.add(sample(344, 37, 1920, 1000, 0, 0, 1920, 1080));
        am.outputs.add("");
        String response = new Session(am).handle("MOVE_TASK_TO_BACK 406", 0, 10098);
        return "OK\n".equals(response)
                && am.calls.get(1).equals(Arrays.asList("am", "stack", "movetask", "406", "4", "false"));
    }

    private static boolean setWindowingModeTest() {
        Fake am = new Fake();
        am.outputs.add(sample(344, 37, 1920, 1000, 0, 0, 1920, 1080));
        am.outputs.add("");
        String response = new Session(am).handle("SET_WINDOWING_MODE 406 1", 0, 10098);
        return "OK\n".equals(response)
                && am.calls.get(1).equals(Arrays.asList("am", "task", "set-windowing-mode", "406", "1"));
    }

    private static boolean setWindowingModeAlreadyTargetTest() {
        Fake am = new Fake();
        am.outputs.add(sampleWithMode("fullscreen", 0, 0, 1920, 1080, 0, 0, 1920, 1080));
        String response = new Session(am).handle("SET_WINDOWING_MODE 406 1", 0, 10098);
        return "OK\n".equals(response) && am.calls.size() == 1;
    }

    private static boolean setWindowingModeBatchTest() {
        Fake am = new Fake();
        String multi = "Stack id=4 bounds=[344,57][684,1006] displayId=0 userId=0\n"
                + " configuration={mWindowingMode=freeform mActivityType=standard}\n"
                + "  taskId=406: ru.yandex.yandexnavi/ru.yandex.yandexnavi.Main bounds=[344,57][684,1006] userId=0 visible=true\n"
                + "Stack id=5 bounds=[684,57][1920,1006] displayId=0 userId=0\n"
                + " configuration={mWindowingMode=freeform mActivityType=standard}\n"
                + "  taskId=407: com.vk.vkvideo/com.vk.vkvideo.Main bounds=[684,57][1920,1006] userId=0 visible=true\n"
                + "Stack id=6 bounds=[0,0][1920,1080] displayId=0 userId=0\n"
                + " configuration={mWindowingMode=fullscreen mActivityType=standard}\n"
                + "  taskId=408: com.example.alreadyfs/com.example.Main bounds=[0,0][1920,1080] userId=0 visible=false\n"
                + homeOnly();
        am.outputs.add(multi);
        am.outputs.add("");
        am.outputs.add("");
        String response = new Session(am).handle("SET_WINDOWING_MODE_BATCH 1 406 407 408 402 999", 10098, 10098);
        return "OK 2\n".equals(response)
                && am.calls.size() == 3
                && am.calls.get(1).equals(Arrays.asList("am", "task", "set-windowing-mode", "406", "1"))
                && am.calls.get(2).equals(Arrays.asList("am", "task", "set-windowing-mode", "407", "1"));
    }

    private static boolean launchOnDisplayTest() {
        Fake am = new Fake();
        am.outputs.add(sample(344, 37, 1920, 1000, 0, 0, 1920, 1080)); // before: task 406 on display 0 freeform
        am.outputs.add(""); // set-windowing-mode 406 1
        am.outputs.add(""); // move-stack 4 7
        am.outputs.add(""); // am start --display 7 ...
        String onDisplay7 = "Stack id=4 bounds=[0,0][1576,947] displayId=7 userId=0\n"
                + " configuration={mWindowingMode=fullscreen mActivityType=standard}\n"
                + "  taskId=406: vad.dashing.tbox/vad.dashing.tbox.MainActivity bounds=[0,0][1576,947] userId=0 visible=true\n"
                + homeOnly();
        am.outputs.add(onDisplay7); // after check
        String response = new Session(am).handle(
                "LAUNCH_ON_DISPLAY 7 vad.dashing.tbox vad.dashing.tbox/vad.dashing.tbox.MainActivity",
                10098,
                10098);
        return "OK\n".equals(response)
                && am.calls.size() == 5
                && am.calls.get(1).equals(Arrays.asList("am", "task", "set-windowing-mode", "406", "1"))
                && am.calls.get(2).equals(Arrays.asList("am", "display", "move-stack", "4", "7"))
                && am.calls.get(3).equals(Arrays.asList(
                        "am", "start", "--display", "7", "--windowingMode", "1", "-f", "0x10200000",
                        "-n", "vad.dashing.tbox/vad.dashing.tbox.MainActivity"));
    }

    private static boolean launchOnDisplayTimeoutNoRetryTest() {
        final List<List<String>> calls = new ArrayList<List<String>>();
        Am failingAm = new Am() {
            @Override
            public String run(String... args) throws AmFailure {
                calls.add(Arrays.asList(args));
                if (args.length >= 2 && "start".equals(args[1])) {
                    throw new AmFailure("timeout");
                }
                return homeOnly();
            }
        };
        String response = new Session(failingAm).handle(
                "LAUNCH_ON_DISPLAY 7 ru.vk.store ru.vk.store/ru.vk.store.DefaultIconAlias",
                10098,
                10098);
        return "ERR am timeout\n".equals(response)
                && calls.size() == 2
                && calls.get(1).equals(Arrays.asList(
                        "am", "start", "--display", "7", "--windowingMode", "1", "-f", "0x10200000",
                        "-n", "ru.vk.store/ru.vk.store.DefaultIconAlias"));
    }

    private static boolean launchOnDisplayCachesWindowingModeUnsupportedTest() {
        final List<List<String>> calls = new ArrayList<List<String>>();
        Am rejectingWindowingModeAm = new Am() {
            @Override
            public String run(String... args) throws AmFailure {
                List<String> list = Arrays.asList(args);
                calls.add(list);
                if (list.contains("--windowingMode")) {
                    throw new AmFailure("Error: Unknown option: --windowingMode");
                }
                if (args.length >= 2 && "start".equals(args[1])) {
                    return "";
                }
                return homeOnly();
            }
        };
        Session s = new Session(rejectingWindowingModeAm);
        String first = s.handle("LAUNCH_ON_DISPLAY 7 ru.vk.store ru.vk.store/Main", 10098, 10098);
        int afterFirst = calls.size();
        String second = s.handle("LAUNCH_ON_DISPLAY 7 ru.vk.store ru.vk.store/Main", 10098, 10098);
        // First launch: list, start(--windowingMode -> fail), start(fallback), list = 4 calls.
        // Second launch: list, start(direct without --windowingMode), list = 3 calls.
        return "OK\n".equals(first)
                && "OK\n".equals(second)
                && afterFirst == 4
                && calls.size() == 7
                && calls.get(5).equals(Arrays.asList(
                        "am", "start", "--display", "7", "-f", "0x10200000", "-n", "ru.vk.store/Main"));
    }

    private static boolean launchOnDisplayLauncherRejectedTest() {
        Fake am = new Fake();
        String response = new Session(am).handle(
                "LAUNCH_ON_DISPLAY 7 " + Protocol.LAUNCHER_PACKAGE,
                10098,
                10098);
        return "ERR launcher\n".equals(response) && am.calls.isEmpty();
    }

    private static boolean movePackageToDisplayTest() {
        Fake am = new Fake();
        String onDisplay7 = "Stack id=4 bounds=[0,0][1576,947] displayId=7 userId=0\n"
                + " configuration={mWindowingMode=fullscreen mActivityType=standard}\n"
                + "  taskId=406: vad.dashing.tbox/vad.dashing.tbox.MainActivity bounds=[0,0][1576,947] userId=0 visible=true\n"
                + homeOnly();
        am.outputs.add(onDisplay7);
        am.outputs.add(""); // move-stack 4 0
        String response = new Session(am).handle("MOVE_PKG_TO_DISPLAY vad.dashing.tbox 0", 10098, 10098);
        return "OK\n".equals(response)
                && am.calls.size() == 2
                && am.calls.get(1).equals(Arrays.asList("am", "display", "move-stack", "4", "0"));
    }

    private static boolean launchSplitOnDisplaysTest() {
        Fake am = new Fake();
        String left = "ru.yandex.yandexnavi";
        String right = "com.vk.vkvideo";
        am.outputs.add(taskOnDisplay(406, 10, 1, left) + taskOnDisplay(407, 10, 1, right) + homeOnly());
        am.outputs.add("");
        am.outputs.add("");
        am.outputs.add(taskOnDisplay(406, 10, 1, left) + taskOnDisplay(407, 11, 2, right) + homeOnly());
        String response = new Session(am).handle(
                "LAUNCH_SPLIT_ON_DISPLAYS 1 " + left + " " + left + "/Main 2 " + right + " " + right + "/Main",
                10098,
                10098);
        return "OK\n".equals(response)
                && am.calls.size() == 4
                && am.calls.get(1).equals(Arrays.asList(
                        "am", "start", "--display", "1", "--windowingMode", "1", "-f", "0x10200000",
                        "-n", left + "/Main"))
                && am.calls.get(2).equals(Arrays.asList(
                        "am", "start", "--display", "2", "--windowingMode", "1", "-f", "0x10200000",
                        "-n", right + "/Main"));
    }

    private static boolean launchSplitRecreateOnlyMisplacedTest() {
        Fake am = new Fake();
        String left = "ru.yandex.yandexnavi";
        String right = "com.vk.vkvideo";
        String misplaced = taskOnDisplay(406, 10, 1, left) + taskOnDisplay(407, 10, 1, right) + homeOnly();
        String placed = taskOnDisplay(406, 10, 1, left) + taskOnDisplay(407, 11, 2, right) + homeOnly();
        am.outputs.add(misplaced);
        am.outputs.add("");
        am.outputs.add("");
        for (int i = 0; i < 4; i++) {
            am.outputs.add(misplaced);
        }
        am.outputs.add("");
        am.outputs.add(placed);
        final List<Integer> removed = new ArrayList<Integer>();
        Session session = new Session(am, new TaskRemoveDelegate() {
            @Override
            public boolean removeTask(int taskId) {
                removed.add(taskId);
                return true;
            }
        });
        String response = session.handle(
                "LAUNCH_SPLIT_ON_DISPLAYS 1 " + left + " " + left + "/Main 2 " + right + " " + right + "/Main",
                10098,
                10098);
        return "OK recreated=right\n".equals(response)
                && removed.equals(Arrays.asList(407))
                && am.calls.size() == 9
                && am.calls.get(7).equals(Arrays.asList(
                        "am", "start", "--display", "2", "--windowingMode", "1", "-f", "0x10200000",
                        "-n", right + "/Main"));
    }

    private static boolean sendKeyTest() {
        Fake am = new Fake();
        final int[] received = new int[2];
        Session s = new Session(am, new DisplayInputDelegate() {
            @Override
            public boolean sendKey(int displayId, int keyCode) {
                received[0] = displayId;
                received[1] = keyCode;
                return true;
            }
        });
        String response = s.handle("SEND_KEY 7 4", 10098, 10098);
        return "OK\n".equals(response) && received[0] == 7 && received[1] == 4;
    }

    private static boolean focusDisplayTest() {
        Fake am = new Fake();
        String stacks = taskOnDisplay(406, 10, 1, "ru.yandex.yandexnavi")
                + "Stack id=11 bounds=[0,0][800,948] displayId=7 userId=0\n"
                + " configuration={mWindowingMode=fullscreen mActivityType=standard}\n"
                + "  taskId=408: com.example.hidden/com.example.hidden.MainActivity bounds=[0,0][800,948] userId=0 visible=false\n"
                + taskOnDisplay(409, 12, 7, "com.vk.vkvideo")
                + homeOnly();
        am.outputs.add(stacks);
        final int[] focused = new int[2];
        Session s = new Session(am, new Session.FocusDelegate() {
            @Override
            public boolean focus(int taskId, int stackId) {
                focused[0] = taskId;
                focused[1] = stackId;
                return true;
            }
        });
        String response = s.handle("FOCUS_DISPLAY 7", 10098, 10098);
        return "OK\n".equals(response) && focused[0] == 409 && focused[1] == 12;
    }

    private static boolean focusDisplaySnapshotTest() {
        return Session.isFocusDisplayCompatible(7, 7)
                && Session.isFocusDisplayCompatible(-1, 7)
                && !Session.isFocusDisplayCompatible(0, 7)
                && !Session.isFocusDisplayCompatible(8, 7);
    }

    private static boolean focusDisplayBadArgsAndMissingTest() {
        Fake am = new Fake();
        am.outputs.add(taskOnDisplay(406, 10, 1, "ru.yandex.yandexnavi") + homeOnly());
        Session s = new Session(am, new Session.FocusDelegate() {
            @Override
            public boolean focus(int taskId, int stackId) {
                return true;
            }
        });
        String badResp = s.handle("FOCUS_DISPLAY 0", 10098, 10098);
        String missingResp = s.handle("FOCUS_DISPLAY 9", 10098, 10098);
        Session.FocusResult invalidRes = Session.focusDisplayWithDetails(0);
        return "ERR bad_args\n".equals(badResp)
                && "ERR not_found\n".equals(missingResp)
                && !invalidRes.ok
                && invalidRes.details.contains("invalid_displayId=0");
    }

    private static boolean focusTargetCacheTest() {
        Session.invalidateAllFocusTargetCaches();
        Session.putFocusTargetCache(4, 31, 14);
        Session.putFocusTargetCache(5, 32, 15);
        Session.CachedFocusTarget hit = Session.getFreshFocusTarget(4);
        if (hit == null || hit.taskId != 31 || hit.stackId != 14) {
            return false;
        }
        // Expired lookup evicts entry
        Session.CachedFocusTarget expired = Session.getFreshFocusTarget(4, hit.updatedAtMs + 20_000L);
        if (expired != null || Session.getFreshFocusTarget(4) != null) {
            return false;
        }
        // Display 5 still present until invalidated
        if (Session.getFreshFocusTarget(5) == null) {
            return false;
        }
        Session.invalidateFocusTargetCache(5);
        if (Session.getFreshFocusTarget(5) != null) {
            return false;
        }
        Session.putFocusTargetCache(6, 33, 16);
        Session.invalidateAllFocusTargetCaches();
        return Session.getFreshFocusTarget(6) == null;
    }

    private static boolean registerVdAgentTest() {
        Fake am = new Fake();
        final int[] calls = new int[1];
        Session s = new Session(am, null, new VdAgentDelegate() {
            @Override
            public String registerVdAgent() {
                calls[0]++;
                return "OK\n";
            }
        });
        String response = s.handle(Protocol.REGISTER_VD_AGENT_CMD, 10098, 10098);
        return "OK\n".equals(response) && calls[0] == 1;
    }

    private static boolean brokenStackInfosFailureDetectionTest() {
        return Session.isBrokenStackInfosParcelFailure(new OutOfMemoryError("Failed to allocate 31195592 byte allocation"))
                && Session.isBrokenStackInfosParcelFailure(new RuntimeException(new ClassNotFoundException("Invalid name:")))
                && Session.isBrokenStackInfosParcelFailure(new RuntimeException("Class not found when unmarshalling: foo"))
                && !Session.isBrokenStackInfosParcelFailure(new IllegalStateException("transient binder busy"));
    }

    private static String sample(
            int left, int top, int right, int bottom,
            int stackLeft, int stackTop, int stackRight, int stackBottom) {
        return sampleWithMode("freeform", left, top, right, bottom, stackLeft, stackTop, stackRight, stackBottom);
    }

    private static String sampleWithMode(
            String mode,
            int left, int top, int right, int bottom,
            int stackLeft, int stackTop, int stackRight, int stackBottom) {
        return "Stack id=4 bounds=[" + stackLeft + "," + stackTop + "][" + stackRight + "," + stackBottom + "] displayId=0 userId=0\n"
                + " configuration={mWindowingMode=" + mode + " mActivityType=standard}\n"
                + "  taskId=406: vad.dashing.tbox/vad.dashing.tbox.MainActivity bounds=["
                + left + "," + top + "][" + right + "," + bottom + "] userId=0 visible=true "
                + "topActivity=ComponentInfo{vad.dashing.tbox/vad.dashing.tbox.MainActivity}\n"
                + homeOnly();
    }

    private static String taskOnDisplay(int taskId, int stackId, int displayId, String pkg) {
        return "Stack id=" + stackId + " bounds=[0,0][800,948] displayId=" + displayId + " userId=0\n"
                + " configuration={mWindowingMode=fullscreen mActivityType=standard}\n"
                + "  taskId=" + taskId + ": " + pkg + "/" + pkg + ".MainActivity "
                + "bounds=[0,0][800,948] userId=0 visible=true "
                + "topActivity=ComponentInfo{" + pkg + "/" + pkg + ".MainActivity}\n";
    }

    private static String homeOnly() {
        return "Stack id=0 bounds=[0,0][1920,1080] displayId=0 userId=0\n"
                + " configuration={mWindowingMode=fullscreen mActivityType=home}\n"
                + "  taskId=402: " + Protocol.LAUNCHER_PACKAGE + "/vad.dashing.tbox.LauncherHomeActivity "
                + "bounds=[0,0][1920,1080] userId=0 visible=true "
                + "topActivity=ComponentInfo{" + Protocol.LAUNCHER_PACKAGE + "/vad.dashing.tbox.LauncherHomeActivity}\n";
    }

    private static final class Fake implements Am {
        final List<List<String>> calls = new ArrayList<List<String>>();
        final List<String> outputs = new ArrayList<String>();

        @Override
        public String run(String... args) {
            calls.add(Arrays.asList(args));
            return outputs.get(calls.size() - 1);
        }
    }
}
