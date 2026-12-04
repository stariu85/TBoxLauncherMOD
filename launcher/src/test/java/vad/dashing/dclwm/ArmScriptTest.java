package vad.dashing.dclwm;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public final class ArmScriptTest {
    @Test
    public void restartHelperOnlyKeepsVdAgentAliveAndSkipsAlreadyBranch() {
        String script = ArmScript.text("/data/local/tmp/dclwm.dex", true, false, "abc123");

        assertTrue(script.contains("kill \"$old\""));
        assertTrue(script.contains("kill -9 \"$old\""));
        assertFalse(script.contains("kill \"$oldvd\""));
        assertFalse(script.contains("echo already"));
        assertTrue(script.contains("echo started abc123 > \"$MARK\""));
        assertTrue(script.contains("1048576"));
    }

    @Test
    public void fullRestartKillsBothHelperAndVdAgent() {
        String script = ArmScript.text("/data/local/tmp/dclwm.dex", true, "n9");

        assertTrue(script.contains("kill \"$old\""));
        assertTrue(script.contains("kill \"$oldvd\""));
        assertFalse(script.contains("echo already"));
        assertTrue(script.contains("echo started n9 > \"$MARK\""));
    }

    @Test
    public void nonForceRestartKeepsAlreadyBranch() {
        String script = ArmScript.text("/data/local/tmp/dclwm.dex", false, "n1");

        assertFalse(script.contains("kill \"$old\""));
        assertFalse(script.contains("kill \"$oldvd\""));
        assertTrue(script.contains("echo already n1 > \"$MARK\""));
    }
}
