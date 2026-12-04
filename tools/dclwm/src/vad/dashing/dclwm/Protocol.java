package vad.dashing.dclwm;

/** Shared names for the window helper and the launcher that talks to it. */
public final class Protocol {
    public static final int VERSION = 16;
    public static final String SOCKET = "dclwm";
    public static final String VD_SOCKET = "dclwm_vd";
    public static final String INPUT_STREAM_CMD = "INPUT_STREAM";
    public static final String REGISTER_VD_AGENT_CMD = "REGISTER_VD_AGENT";
    public static final String VD_PROVIDER_AUTHORITY = "ras.dashing.tbox.launcher.api";
    public static final String VD_PROVIDER_METHOD = "registerVdAgent";
    public static final String VD_BINDER_DESCRIPTOR = "vad.dashing.dclwm.IVdAgent";
    public static final int VD_TX_PING = 1;
    public static final int VD_TX_ATTACH_SURFACE = 2;
    public static final int VD_TX_SET_SURFACE_NULL = 3;
    public static final int VD_TX_RESIZE = 4;
    public static final int VD_TX_RELEASE_ALL = 5;
    public static final int VD_TX_FORWARD_MOTION = 6;
    public static final int VD_TX_FORWARD_KEY = 7;
    public static final int VD_TX_RELEASE_SLOT = 8;
    public static final int VD_TX_FOCUS_DISPLAY = 9;
    public static final int INPUT_PACKET_MOTION = 1;
    public static final int INPUT_PACKET_KEY = 2;
    public static final int INPUT_PACKET_EVICT_DISPLAY = 3;
    public static final String LAUNCHER_PACKAGE = "ras.dashing.tbox.launcher";
    /** Off-screen stack rect. A 1x1 resize stays visible: this firmware clamps it to 88 px. */
    public static final int OFF_LEFT = 2000;
    public static final int OFF_TOP = 2000;
    public static final int OFF_RIGHT = 2200;
    public static final int OFF_BOTTOM = 2200;
    public static final String DEX_ASSET = "dclwm.dex";
    public static final String PID_FILE = "/data/local/tmp/dclwm.pid";
    public static final String LOG_FILE = "/data/local/tmp/dclwm.log";
    public static final String VD_PID_FILE = "/data/local/tmp/dclwm_vd.pid";
    public static final String VD_LOG_FILE = "/data/local/tmp/dclwm_vd.log";
    public static final String ARM_MARKER = "/data/local/tmp/dclwm.arm";
    public static final String AUTORUN = "/sdcard/autorun.sh";
    public static final String AUTORUN_FLAG = "/sdcard/autorun.flag";
    public static final String AUTORUN_PROP = "vendor.autorun.sdcard.logfile";

    private Protocol() {
    }
}
