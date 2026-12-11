package vad.dashing.tbox.ui.launcher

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
}
