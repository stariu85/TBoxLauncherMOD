package vad.dashing.tbox.camd

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CamdSnapProtocolTest {

    @Test
    fun formatSnapCommands_respectDefaultsAndConstraints() {
        assertEquals("SNAP 8", CamdSocketClient.formatSnapCommand(8))
        assertEquals("SNAP 9 count=3 interval=500", CamdSocketClient.formatSnapCommand(9, count = 3, intervalMs = 500))
        assertEquals("SNAP 4 count=10 interval=2222", CamdSocketClient.formatSnapCommand(4, count = 99, intervalMs = 5000))
        assertEquals("SNAP preset=dcl_front", CamdSocketClient.formatSnapPresetCommand(" dcl_front "))
        assertEquals(
            "SNAP preset=dcl_rear count=2 interval=200",
            CamdSocketClient.formatSnapPresetCommand("dcl_rear", count = 2, intervalMs = 50),
        )
        assertEquals("SNAP FREE 17", CamdSocketClient.formatSnapFreeCommand(17))
    }

    @Test
    fun computeSnapReadTimeoutMs_waitsAtLeastPerFrameLimit() {
        assertEquals(22_000, CamdSocketClient.computeSnapReadTimeoutMs(count = 1))
        assertEquals(38_000, CamdSocketClient.computeSnapReadTimeoutMs(count = 2, intervalMs = 1000))
    }

    @Test
    fun parseSnapResponse_handlesShotPartialErrorAndLegacyErr() {
        val shotLine =
            "OK state=shot req=17 input=8 n=2 total=2 ttl=60 " +
                "shots=/mnt/camd-ram/shots-10042/17-1-abcdef0123456789.jpg|154321|1280x720|1735800000123," +
                "/mnt/camd-ram/shots-10042/17-2-1234567890abcdef.jpg|150000|1280x720|1735800001123"
        val shotResult = CamdSocketClient.parseSnapResponse(shotLine)
        assertTrue(shotResult is CamdSnapResult.Shot)
        shotResult as CamdSnapResult.Shot
        assertEquals(17, shotResult.reqId)
        assertEquals(8, shotResult.input)
        assertEquals(2, shotResult.total)
        assertEquals(60, shotResult.ttlSeconds)
        assertEquals(2, shotResult.shots.size)
        assertEquals("/mnt/camd-ram/shots-10042/17-1-abcdef0123456789.jpg", shotResult.shots[0].path)
        assertEquals(154321L, shotResult.shots[0].bytes)
        assertEquals(1280, shotResult.shots[0].width)
        assertEquals(720, shotResult.shots[0].height)
        assertEquals(1735800000123L, shotResult.shots[0].timestampMs)

        val partialLine =
            "OK state=partial req=18 input=9 n=1 total=3 ttl=60 error=frame_timeout " +
                "shots=/mnt/camd-ram/shots-10042/18-1-aaaaaaaaaaaaaaaa.jpg|99000|1280x720|1735800002000"
        val partialResult = CamdSocketClient.parseSnapResponse(partialLine)
        assertTrue(partialResult is CamdSnapResult.Partial)
        partialResult as CamdSnapResult.Partial
        assertEquals(18, partialResult.reqId)
        assertEquals("frame_timeout", partialResult.errorCode)
        assertEquals(1, partialResult.shots.size)

        val errorLine = "OK state=error error=busy"
        val errorResult = CamdSocketClient.parseSnapResponse(errorLine)
        assertEquals(CamdSnapResult.Error("busy", errorLine), errorResult)

        val legacyErr = "ERR bad_command"
        assertEquals(
            CamdSnapResult.Error("bad_command", legacyErr),
            CamdSocketClient.parseSnapResponse(legacyErr),
        )
    }
}
