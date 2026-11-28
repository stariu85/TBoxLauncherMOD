package vad.dashing.tbox

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DclLogRecorderSysMetricsTest {

    @Test
    fun formatSysMetricsLine_includesGraphicsPssAndFdsWithLimit() {
        val line = DclLogRecorder.formatSysMetricsLine(
            DclLogRecorder.SysMetricsSample(
                cpuPercentAllCores = 84.1f,
                cpuPercentPerCore = 10.5f,
                cores = 8,
                javaUsedMb = 30L,
                javaMaxMb = 512L,
                nativeAllocMb = 107L,
                graphicsKb = 43_213L, // 42.2 MB
                totalPssKb = 202_752L, // 198 MB
                otherPssKb = 31_744L, // 31 MB
                sysAvailMb = 4476L,
                sysTotalMb = 7622L,
                activeThreads = 44,
                openFds = 168,
                fdSoftLimit = 1024,
                binderRxDelta = 3L,
                binderTxDelta = 5L,
                fps = 29.8f,
                janks = 1,
                maxFrameMs = 18.4f,
                canRxRate = 78.9f,
                canTxRate = 0.0f,
            ),
        )

        assertTrue(line.startsWith("SYS_METRICS "))
        assertTrue(line.contains("javaHeap=30/512MB"))
        assertTrue(line.contains("nativeAlloc=107MB"))
        assertTrue(line.contains("gfx=42.2MB"))
        assertTrue(line.contains("pss=198MB(other=31MB)"))
        assertTrue(line.contains("sysMemAvail=4476/7622MB"))
        assertTrue(line.contains("threads=44"))
        assertTrue(line.contains("fds=168/1024"))
        assertTrue(line.contains("binderRx=3 binderTx=5"))
        assertTrue(line.contains("fps=29.8 jank=1 maxFrameMs=18.4"))
        assertTrue(line.contains("canRx=78.9/s canTx=0.0/s"))
    }

    @Test
    fun formatSysMetricsLine_omitsUnavailableOptionalFieldsAndKeepsZeroGfx() {
        val line = DclLogRecorder.formatSysMetricsLine(
            DclLogRecorder.SysMetricsSample(
                cpuPercentAllCores = 12.0f,
                cpuPercentPerCore = 1.5f,
                cores = 8,
                javaUsedMb = 20L,
                javaMaxMb = 512L,
                nativeAllocMb = 64L,
                graphicsKb = 0L,
                totalPssKb = -1L,
                otherPssKb = -1L,
                sysAvailMb = -1L,
                sysTotalMb = -1L,
                activeThreads = 25,
                openFds = 92,
                fdSoftLimit = -1,
                binderRxDelta = 0L,
                binderTxDelta = 0L,
                fps = 0.0f,
                janks = 0,
                maxFrameMs = 0.0f,
                canRxRate = 0.0f,
                canTxRate = 0.0f,
            ),
        )

        assertTrue(line.contains("gfx=0.0MB"))
        assertFalse(line.contains("pss="))
        assertFalse(line.contains("sysMemAvail="))
        assertTrue(line.contains("fds=92 "))
        assertFalse(line.contains("fds=92/"))
    }

    @Test
    fun parseMemoryStatKb_handlesValidAndInvalidInputs() {
        assertEquals(43_216L, DclLogRecorder.parseMemoryStatKb("43216"))
        assertEquals(0L, DclLogRecorder.parseMemoryStatKb("0"))
        assertEquals(1024L, DclLogRecorder.parseMemoryStatKb("  1024 \n"))
        assertEquals(-1L, DclLogRecorder.parseMemoryStatKb(null))
        assertEquals(-1L, DclLogRecorder.parseMemoryStatKb(""))
        assertEquals(-1L, DclLogRecorder.parseMemoryStatKb("-10"))
        assertEquals(-1L, DclLogRecorder.parseMemoryStatKb("invalid"))
    }

    @Test
    fun parseMaxOpenFilesSoftLimit_parsesLinuxProcLimits() {
        val limits = """
            Limit                     Soft Limit           Hard Limit           Units
            Max cpu time              unlimited            unlimited            seconds
            Max processes             28734                28734                processes
            Max open files            1024                 32768                files
            Max locked memory         65536                65536                bytes
        """.trimIndent()
        assertEquals(1024, DclLogRecorder.parseMaxOpenFilesSoftLimit(limits))

        val unlimitedLimits = """
            Limit                     Soft Limit           Hard Limit           Units
            Max open files            unlimited            unlimited            files
        """.trimIndent()
        assertEquals(-1, DclLogRecorder.parseMaxOpenFilesSoftLimit(unlimitedLimits))
        assertEquals(-1, DclLogRecorder.parseMaxOpenFilesSoftLimit(""))
        assertEquals(-1, DclLogRecorder.parseMaxOpenFilesSoftLimit(null))
    }

    @Test
    fun readOpenFdCount_countsEntriesAndHandlesMissingDirectory() {
        val tempDir = Files.createTempDirectory("dcl_fd_test").toFile()
        try {
            File(tempDir, "0").createNewFile()
            File(tempDir, "1").createNewFile()
            File(tempDir, "2").createNewFile()
            assertEquals(3, DclLogRecorder.readOpenFdCount(tempDir))
        } finally {
            tempDir.deleteRecursively()
        }

        val missingDir = File(tempDir, "does_not_exist")
        assertEquals(-1, DclLogRecorder.readOpenFdCount(missingDir))
    }
}
