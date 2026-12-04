package vad.dashing.dclwm;

/** The one-shot script mb_daemon runs. It starts the helper and returns. */
public final class ArmScript {
    private ArmScript() {
    }

    public static String text(String dexPath) {
        return text(dexPath, false, false, null);
    }

    public static String text(String dexPath, boolean forceRestart) {
        return text(dexPath, forceRestart, forceRestart, null);
    }

    public static String text(String dexPath, boolean forceRestart, String nonce) {
        return text(dexPath, forceRestart, forceRestart, nonce);
    }

    public static String text(
            String dexPath,
            boolean forceRestartHelper,
            boolean forceRestartVdAgent,
            String nonce) {
        String qdex = "'" + dexPath.replace("'", "'\\''") + "'";
        String cleanNonce = (nonce != null && !nonce.isEmpty())
                ? nonce.replaceAll("[^A-Za-z0-9_-]", "")
                : "";
        String suffix = cleanNonce.isEmpty() ? "" : (" " + cleanNonce);
        return "#!/system/bin/sh\n"
                + "DEX=" + qdex + "\n"
                + "PID=" + Protocol.PID_FILE + "\n"
                + "VDPID=" + Protocol.VD_PID_FILE + "\n"
                + "LOG=" + Protocol.LOG_FILE + "\n"
                + "MARK=" + Protocol.ARM_MARKER + "\n"
                + (cleanNonce.isEmpty() ? "" : "rm -f \"$MARK\"\n")
                + (forceRestartVdAgent
                    ? "if [ -f \"$VDPID\" ]; then\n"
                      + "  oldvd=`cat \"$VDPID\"`\n"
                      + "  if kill -0 \"$oldvd\" 2>/dev/null && grep -q \"vad.dashing.dclwm.VdAgent\" \"/proc/$oldvd/cmdline\" 2>/dev/null; then\n"
                      + "    kill \"$oldvd\" 2>/dev/null || true\n"
                      + "    sleep 0.1\n"
                      + "    kill -9 \"$oldvd\" 2>/dev/null || true\n"
                      + "  fi\n"
                      + "  rm -f \"$VDPID\"\n"
                      + "fi\n"
                    : "")
                + "if [ -f \"$PID\" ]; then\n"
                + "  old=`cat \"$PID\"`\n"
                + "  if kill -0 \"$old\" 2>/dev/null && grep -q \"vad.dashing.dclwm.Helper\" \"/proc/$old/cmdline\" 2>/dev/null; then\n"
                + (forceRestartHelper
                    ? "    kill \"$old\" 2>/dev/null || true\n"
                      + "    sleep 0.2\n"
                      + "    kill -9 \"$old\" 2>/dev/null || true\n"
                    : "    echo already" + suffix + " > \"$MARK\"\n"
                      + "    chmod 644 \"$MARK\"\n"
                      + "    rm -f \"$0\" " + Protocol.AUTORUN_FLAG + "\n"
                      + "    setprop " + Protocol.AUTORUN_PROP + " ''\n"
                      + "    exit 0\n")
                + "  fi\n"
                + "  rm -f \"$PID\"\n"
                + "fi\n"
                + "if [ ! -f \"$DEX\" ]; then\n"
                + "  echo missing" + suffix + " > \"$MARK\"\n"
                + "  chmod 644 \"$MARK\"\n"
                + "  rm -f \"$0\" " + Protocol.AUTORUN_FLAG + "\n"
                + "  setprop " + Protocol.AUTORUN_PROP + " ''\n"
                + "  exit 1\n"
                + "fi\n"
                + "if [ -f \"$LOG\" ] && [ \"$(wc -c < \"$LOG\" 2>/dev/null || echo 0)\" -gt 1048576 ]; then\n"
                + "  : > \"$LOG\"\n"
                + "fi\n"
                + ": >> \"$LOG\"\n"
                + "chmod 644 \"$LOG\"\n"
                + "export CLASSPATH=\"$DEX\"\n"
                + "setsid /system/bin/app_process /system/bin vad.dashing.dclwm.Helper >> \"$LOG\" 2>&1 < /dev/null &\n"
                + "i=0\n"
                + "while [ \"$i\" -lt 25 ]; do\n"
                + "  if [ -f \"$PID\" ]; then\n"
                + "    echo started" + suffix + " > \"$MARK\"\n"
                + "    chmod 644 \"$MARK\" \"$LOG\"\n"
                + "    rm -f \"$0\" " + Protocol.AUTORUN_FLAG + "\n"
                + "    setprop " + Protocol.AUTORUN_PROP + " ''\n"
                + "    exit 0\n"
                + "  fi\n"
                + "  i=$((i + 1))\n"
                + "  sleep 0.2\n"
                + "done\n"
                + "echo failed" + suffix + " > \"$MARK\"\n"
                + "chmod 644 \"$MARK\"\n"
                + "rm -f \"$0\" " + Protocol.AUTORUN_FLAG + "\n"
                + "setprop " + Protocol.AUTORUN_PROP + " ''\n"
                + "exit 1\n";
    }

    public static void main(String[] args) {
        String path = args.length == 0 ? "/data/local/tmp/dclwm.dex" : args[0];
        System.out.print(text(path));
    }
}
