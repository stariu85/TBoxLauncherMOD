package vad.dashing.tbox

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LauncherSafeModeTest {

    @Test
    fun normalStartupAfterStableSessionStaysOutOfSafeMode() {
        val eval = evaluateStartupSafeMode(
            prev = SafeModePersistedState(
                safeModeActive = false,
                consecutiveFailures = 0,
                lastBootId = "boot-1",
                lastStartRealtimeMs = 10_000L,
                lastLaunchStable = true,
                lastVersionCode = 123L,
            ),
            currentBootId = "boot-1",
            nowRealtimeMs = 20_000L,
            currentVersionCode = 123L,
        )
        assertFalse(eval.enterSafeMode)
        assertEquals(SafeModeTriggerReason.NONE, eval.triggerReason)
        assertEquals(0, eval.nextConsecutiveFailures)
        assertFalse(eval.versionUpgraded)
    }

    @Test
    fun entersSafeModeAfterThreeConsecutiveFailedStartupsInLoopWindow() {
        val bootId = "boot-42"
        val version = 123L

        // Startup #1 crashed before reaching stability -> Startup #2 observes 1st failure
        val afterCrash1 = evaluateStartupSafeMode(
            prev = SafeModePersistedState(
                lastBootId = bootId,
                lastStartRealtimeMs = 5_000L,
                lastLaunchStable = false,
                consecutiveFailures = 0,
                lastVersionCode = version,
            ),
            currentBootId = bootId,
            nowRealtimeMs = 10_000L,
            currentVersionCode = version,
        )
        assertFalse(afterCrash1.enterSafeMode)
        assertEquals(1, afterCrash1.nextConsecutiveFailures)

        // Startup #2 crashed -> Startup #3 observes 2nd failure
        val afterCrash2 = evaluateStartupSafeMode(
            prev = SafeModePersistedState(
                lastBootId = bootId,
                lastStartRealtimeMs = 10_000L,
                lastLaunchStable = false,
                consecutiveFailures = afterCrash1.nextConsecutiveFailures,
                lastVersionCode = version,
            ),
            currentBootId = bootId,
            nowRealtimeMs = 16_000L,
            currentVersionCode = version,
        )
        assertFalse(afterCrash2.enterSafeMode)
        assertEquals(2, afterCrash2.nextConsecutiveFailures)

        // Startup #3 crashed -> Startup #4 observes 3rd failure -> enters Safe Mode!
        val afterCrash3 = evaluateStartupSafeMode(
            prev = SafeModePersistedState(
                lastBootId = bootId,
                lastStartRealtimeMs = 16_000L,
                lastLaunchStable = false,
                consecutiveFailures = afterCrash2.nextConsecutiveFailures,
                lastVersionCode = version,
            ),
            currentBootId = bootId,
            nowRealtimeMs = 22_000L,
            currentVersionCode = version,
        )
        assertTrue(afterCrash3.enterSafeMode)
        assertEquals(SafeModeTriggerReason.CRASH_LOOP, afterCrash3.triggerReason)
        assertEquals(3, afterCrash3.nextConsecutiveFailures)
    }

    @Test
    fun resetsCounterWhenDeviceRebootedBetweenStarts() {
        val eval = evaluateStartupSafeMode(
            prev = SafeModePersistedState(
                lastBootId = "boot-old",
                lastStartRealtimeMs = 10_000L,
                lastLaunchStable = false,
                consecutiveFailures = 2,
                lastVersionCode = 123L,
            ),
            currentBootId = "boot-new",
            nowRealtimeMs = 12_000L,
            currentVersionCode = 123L,
        )
        assertFalse(eval.enterSafeMode)
        assertEquals(0, eval.nextConsecutiveFailures)
    }

    @Test
    fun resetsCounterWhenRestartHappensOutsideSixtySecondWindow() {
        val eval = evaluateStartupSafeMode(
            prev = SafeModePersistedState(
                lastBootId = "boot-1",
                lastStartRealtimeMs = 10_000L,
                lastLaunchStable = false,
                consecutiveFailures = 2,
                lastVersionCode = 123L,
            ),
            currentBootId = "boot-1",
            nowRealtimeMs = 80_000L,
            currentVersionCode = 123L,
        )
        assertFalse(eval.enterSafeMode)
        assertEquals(0, eval.nextConsecutiveFailures)
    }

    @Test
    fun versionUpgradeClearsLatchedSafeModeSoFixedUpdateBootsNormally() {
        val eval = evaluateStartupSafeMode(
            prev = SafeModePersistedState(
                safeModeActive = true,
                triggerReason = SafeModeTriggerReason.CRASH_LOOP,
                consecutiveFailures = 3,
                lastBootId = "boot-1",
                lastStartRealtimeMs = 10_000L,
                lastLaunchStable = false,
                lastVersionCode = 123L,
                debugForceSafeMode = false,
            ),
            currentBootId = "boot-1",
            nowRealtimeMs = 15_000L,
            currentVersionCode = 124L,
        )
        assertFalse(eval.enterSafeMode)
        assertEquals(SafeModeTriggerReason.NONE, eval.triggerReason)
        assertEquals(0, eval.nextConsecutiveFailures)
        assertTrue(eval.versionUpgraded)
    }

    @Test
    fun latchedSafeModePersistsAcrossRestartsUntilClearedOrUpgraded() {
        val eval = evaluateStartupSafeMode(
            prev = SafeModePersistedState(
                safeModeActive = true,
                triggerReason = SafeModeTriggerReason.CRASH_LOOP,
                consecutiveFailures = 3,
                lastBootId = "boot-1",
                lastStartRealtimeMs = 10_000L,
                lastLaunchStable = true,
                lastVersionCode = 123L,
            ),
            currentBootId = "boot-2",
            nowRealtimeMs = 5_000L,
            currentVersionCode = 123L,
        )
        assertTrue(eval.enterSafeMode)
        assertEquals(SafeModeTriggerReason.CRASH_LOOP, eval.triggerReason)
        assertEquals(3, eval.nextConsecutiveFailures)
    }

    @Test
    fun manualDebugFlagAlwaysForcesSafeMode() {
        val eval = evaluateStartupSafeMode(
            prev = SafeModePersistedState(
                safeModeActive = false,
                consecutiveFailures = 0,
                lastBootId = "boot-1",
                lastStartRealtimeMs = 10_000L,
                lastLaunchStable = true,
                lastVersionCode = 123L,
                debugForceSafeMode = true,
            ),
            currentBootId = "boot-1",
            nowRealtimeMs = 100_000L,
            currentVersionCode = 124L,
        )
        assertTrue(eval.enterSafeMode)
        assertEquals(SafeModeTriggerReason.MANUAL_DEBUG, eval.triggerReason)
    }

    @Test
    fun pruneOldCrashDirsKeepsOnlyNewestFolders() {
        val tempRoot = Files.createTempDirectory("dcl_crush_test").toFile()
        try {
            val names = listOf(
                "crash_20260101_000001",
                "crash_20260101_000002",
                "crash_20260101_000003",
                "crash_20260101_000004",
                "crash_20260101_000005",
                "unrelated_dir",
            )
            names.forEach { File(tempRoot, it).mkdirs() }

            LauncherSafeModeLogCollector.pruneOldCrashDirs(tempRoot, maxKeep = 2)

            val remaining = tempRoot.listFiles()?.map { it.name }?.toSet().orEmpty()
            assertTrue("unrelated_dir" in remaining)
            assertTrue("crash_20260101_000005" in remaining)
            assertTrue("crash_20260101_000004" in remaining)
            assertFalse("crash_20260101_000001" in remaining)
            assertFalse("crash_20260101_000002" in remaining)
            assertFalse("crash_20260101_000003" in remaining)
        } finally {
            tempRoot.deleteRecursively()
        }
    }
}
