package vad.dashing.rootsvc.client;

/** Wire constants for rootsvc v1. */
public final class RootSvcProtocol {
    public static final int PROTO = 1;
    public static final String SERVER_VERSION = "1.1.2";
    public static final int EXIT_UPGRADE = 42;
    public static final int EXIT_RESTART = 43;
    public static final String SOCKET = "vad.dashing.rootsvc";
    public static final String PACKAGE = "vad.dashing.rootsvc";
    public static final String ENSURE_ACTION = "vad.dashing.rootsvc.ENSURE";
    public static final String ENSURE_EXTRA_FORCE = "force";
    public static final String LOCK_SOCKET = "vad.dashing.mbdaemon.lock";
    public static final int LINE_LIMIT = 16 * 1024;
    public static final int SCRIPT_OUTPUT_LIMIT = 4 * 1024;
    public static final int WORKER_QUEUE_CAPACITY = 8;
    public static final long CONNECT_TIMEOUT_MS = 300L;
    public static final long ACK_TIMEOUT_MS = 1_000L;
    public static final long DEFAULT_RESULT_TIMEOUT_MS = 5_000L;
    public static final long HELPER_TIMEOUT_MS = 15_000L;
    public static final long SCRIPT_MAX_TIMEOUT_MS = 120_000L;
    public static final long IS_UP_CACHE_MS = 5_000L;
    public static final long DOWN_CACHE_MS = 30_000L;
    public static final long BOOT_WAIT_MS = 10_000L;
    public static final long BOOT_WINDOW_MS = 120_000L;
    public static final String ERR_FORBIDDEN = "forbidden";
    public static final String ERR_BAD_ARGS = "bad_args";
    public static final String ERR_UNKNOWN_CMD = "unknown_cmd";
    public static final String ERR_UNSUPPORTED = "unsupported";
    public static final String ERR_BUSY = "busy";
    public static final String ERR_TIMEOUT = "timeout";
    public static final String ERR_FAILED = "failed";
    public static final String ERR_PROTO = "proto";
    public static final String CMD_PING = "ping";
    public static final String CMD_HELLO = "hello";
    public static final String CMD_HELPER_ENSURE = "helper.ensure";
    public static final String CMD_WALLPAPER_SET = "wallpaper.set";
    public static final String CMD_ADMIN_UPGRADE = "admin.upgrade";
    public static final String CMD_SCRIPT_RUN = "script.run";
    public static final String CMD_SVC_CTL = "svc.ctl";
    public static final String CMD_USB_UNLOCK = "usb.unlock";
    public static final String CMD_PKG_APPOPS = "pkg.appops";
    public static final String CMD_SETTINGS_A11Y_ADD = "settings.a11y.add";
    public static final String CMD_SETTINGS_A11Y_REMOVE = "settings.a11y.remove";
    public static final String CMD_VD_ENSURE_AGENT = "vd.ensure_agent";
    public static final String CMD_VD_USE = "vd.use";
    public static final String CMD_VD_LAUNCH = "vd.launch";
    public static final String CMD_VD_LAUNCH_SPLIT = "vd.launch_split";
    public static final String CMD_VD_MOVE_PACKAGE = "vd.move_package";
    public static final String CMD_VD_SEND_KEY = "vd.send_key";
    public static final String CMD_VD_FOCUS = "vd.focus";
    public static final String CMD_VD_INPUT = "vd.input";
    public static final String CMD_VD_ADMIN = "vd.admin";
    public static final String CMD_WM_LIST = "wm.list";
    public static final String CMD_WM_RESIZE = "wm.resize";
    public static final String CMD_WM_RESTORE_FREEFORM = "wm.restore_freeform";
    public static final String CMD_WM_MINIMIZE = "wm.minimize";
    public static final String CMD_WM_DISMISS = "wm.dismiss";
    public static final String CMD_WM_MOVE_TO_BACK = "wm.move_to_back";
    public static final String CMD_WM_SET_WINDOWING_MODE = "wm.set_windowing_mode";
    public static final String CMD_WM_FORCE_STOP = "wm.force_stop";
    public static final String HELLO_DCLWM_PROTOCOL_VERSION = "dclwmProtocolVersion";
    public static final String HELLO_VD_BINDER_VERSION = "vdBinderVersion";
    public static final String HELLO_VD_MULTI_CLIENT = "vdMultiClient";
    public static final String PROVIDER_AUTHORITY = "vad.dashing.rootsvc.api";

    private RootSvcProtocol() {
    }
}
