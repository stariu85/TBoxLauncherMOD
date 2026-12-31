package vad.dashing.tbox.ui.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import vad.dashing.rootsvc.client.FallbackContract
import vad.dashing.rootsvc.client.RootSvcProtocol
import vad.dashing.rootsvc.client.RootSvcResult

class RootSvcDclwmBridgeTest {

    @Test
    fun acceptsOnlyRootsvcWithDclwmSupport() {
        assertTrue(isRootSvcVersionAtLeast("1.1.0", 1, 1, 0))
        assertTrue(isRootSvcVersionAtLeast("1.2.0", 1, 1, 0))
        assertTrue(isRootSvcVersionAtLeast("2.0.0", 1, 1, 0))
        assertFalse(isRootSvcVersionAtLeast("1.0.9", 1, 1, 0))
        assertFalse(isRootSvcVersionAtLeast("1.1", 1, 1, 0))
        assertFalse(isRootSvcVersionAtLeast("invalid", 1, 1, 0))
    }

    @Test
    fun unavailableOrUnsupportedServiceAllowsLegacyFallback() {
        assertTrue(FallbackContract.shouldFallback(
            RootSvcResult.unavailable("connect"),
            RootSvcProtocol.CMD_VD_ENSURE_AGENT,
        ))
        assertTrue(FallbackContract.shouldFallback(
            RootSvcResult.rejected("1", RootSvcProtocol.ERR_UNSUPPORTED, null, null),
            RootSvcProtocol.CMD_VD_ENSURE_AGENT,
        ))
        assertTrue(FallbackContract.shouldFallback(
            RootSvcResult.rejected("1", RootSvcProtocol.ERR_UNKNOWN_CMD, null, null),
            RootSvcProtocol.CMD_WM_LIST,
        ))
    }

    @Test
    fun rejectedOrUnknownVdOperationDoesNotRepeatThroughLegacy() {
        assertFalse(FallbackContract.shouldFallback(
            RootSvcResult.rejected("1", RootSvcProtocol.ERR_FORBIDDEN, null, null),
            RootSvcProtocol.CMD_VD_ENSURE_AGENT,
        ))
        assertFalse(FallbackContract.shouldFallback(
            RootSvcResult.unknownOutcome("1", "result_timeout"),
            RootSvcProtocol.CMD_VD_ENSURE_AGENT,
        ))
    }

    @Test
    fun dclwmRecoveryDelayUsesExponentialBackoffWithCap() {
        assertEquals(10_000L, nextDclwmRecoveryDelayMs(0))
        assertEquals(15_000L, nextDclwmRecoveryDelayMs(1))
        assertEquals(22_500L, nextDclwmRecoveryDelayMs(2))
        assertEquals(30_000L, nextDclwmRecoveryDelayMs(3))
        assertEquals(30_000L, nextDclwmRecoveryDelayMs(10))
    }

    @Test
    fun rootSvcProbeStatusLoggingDeduplicatesRepeatedValues() {
        assertTrue(shouldLogRootSvcProbeStatus(null, "allowFallback=true detail=unavailable"))
        assertFalse(shouldLogRootSvcProbeStatus("allowFallback=true detail=unavailable", "allowFallback=true detail=unavailable"))
        assertTrue(shouldLogRootSvcProbeStatus("allowFallback=true detail=unavailable", "allowFallback=false detail=forbidden"))
    }

    @Test
    fun readOnlyRootSvcCommandsAllowFallbackOnUnknownOutcome() {
        assertTrue(
            FallbackContract.shouldFallback(
                RootSvcResult.unknownOutcome("1", "result_timeout"),
                RootSvcProtocol.CMD_WM_LIST,
            ),
        )
        assertTrue(
            FallbackContract.shouldFallback(
                RootSvcResult.unknownOutcome("1", "result_timeout"),
                RootSvcProtocol.CMD_HELLO,
            ),
        )
    }

    @Test
    fun invalidHelloResponseAllowsLegacyFallback() {
        val nonJson = parseRootSvcDclwmHello("not-json")
        assertFalse(nonJson.compatible)
        assertTrue(nonJson.allowFallback)

        val empty = parseRootSvcDclwmHello("")
        assertFalse(empty.compatible)
        assertTrue(empty.allowFallback)
    }

    @Test
    fun failureDetailPreservesExceptionMessage() {
        val failed = RootSvcResult.failed(
            "diag-1",
            null,
            null,
            null,
            null,
            "DeadObjectException",
            "{\"ok\":false,\"err\":\"failed\",\"msg\":\"DeadObjectException\"}",
        )
        assertEquals("failed (DeadObjectException)", formatRootSvcFailureDetail(failed))
        assertTrue(isDeadSystemBinderFailure(formatRootSvcFailureDetail(failed)))
    }

    @Test
    fun deadSystemBinderDetectorMatchesExpectedErrorsOnly() {
        assertTrue(isDeadSystemBinderFailure("DeadObjectException"))
        assertTrue(isDeadSystemBinderFailure("failed (DeadSystemException)"))
        assertTrue(isDeadSystemBinderFailure("android.os.DeadObjectException"))
        assertTrue(isDeadSystemBinderFailure("binder died"))
        assertFalse(isDeadSystemBinderFailure("forbidden"))
        assertFalse(isDeadSystemBinderFailure("timeout"))
        assertFalse(isDeadSystemBinderFailure(null))
    }

    @Test
    fun vdAgentRecoveryCooldownPreventsTightKillLoop() {
        assertTrue(shouldAttemptVdAgentRecovery(lastAttemptElapsedMs = 0L, nowElapsedMs = 1_000L, cooldownMs = 15_000L))
        assertFalse(shouldAttemptVdAgentRecovery(lastAttemptElapsedMs = 10_000L, nowElapsedMs = 24_999L, cooldownMs = 15_000L))
        assertTrue(shouldAttemptVdAgentRecovery(lastAttemptElapsedMs = 10_000L, nowElapsedMs = 25_000L, cooldownMs = 15_000L))
    }

    @Test
    fun restartStaleVdAgentScriptTargetsOnlyVdAgentCmdline() {
        val script = buildRestartStaleVdAgentScript()
        assertTrue(script.contains("/proc/[0-9]*"))
        assertTrue(script.contains("sh\\ *|*/sh\\ *) continue ;;"))
        assertTrue(script.contains("app_process\\ *vad.dashing.dclwm.VdAgent*"))
        assertTrue(script.contains("kill -9"))
        assertTrue(script.contains("\"\$pid\" = \"\$\$\""))
        assertFalse(script.contains("ServiceMain"))
    }
}
