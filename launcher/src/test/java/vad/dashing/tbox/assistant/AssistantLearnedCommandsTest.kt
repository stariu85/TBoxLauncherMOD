package vad.dashing.tbox.assistant

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AssistantLearnedCommandsTest {

    @Test
    fun dedupKey_matchesExpectedBehaviorForNewActions() {
        assertEquals(
            "launch_app:ru.oneme.app",
            LearnedAction.LaunchApp("ru.oneme.app", "OneMe", "ru.oneme.Main").dedupKey(),
        )
        assertEquals(
            "launch_split:pkg.a:pkg.b",
            LearnedAction.LaunchSplit("pkg.a", "pkg.b", 0.5f, "A + B").dedupKey(),
        )
        assertEquals("wifi_enabled", LearnedAction.WifiEnabled(false).dedupKey())
        assertEquals("bluetooth_enabled", LearnedAction.BluetoothEnabled(true).dedupKey())
        assertEquals("switch_profile", LearnedAction.SwitchProfile(1, "Driver").dedupKey())
        assertEquals("seat_memory", LearnedAction.SeatMemory(2).dedupKey())
        assertEquals("dark_theme", LearnedAction.DarkTheme(true).dedupKey())
        assertEquals("media_volume", LearnedAction.MediaVolume(12).dedupKey())
        assertNull(LearnedAction.SeatAdjustPulse(propertyId = 179, direction = 1, durationMs = 500L).dedupKey())
        assertEquals("open_overlay:app_drawer", LearnedAction.OpenOverlay(LearnedAction.OVERLAY_APP_DRAWER).dedupKey())
        assertNull(LearnedAction.NavAction(LearnedAction.NAV_HOME).dedupKey())
        assertEquals("quick_control:windows", LearnedAction.QuickControl("windows", "Окна").dedupKey())
    }

    @Test
    fun recorder_recordsNewActionsDeduplicatesAndRespectsSuppression() = runBlocking {
        AssistantTrainingRecorder.startSession()
        try {
            AssistantTrainingRecorder.record(LearnedAction.WifiEnabled(true))
            AssistantTrainingRecorder.record(LearnedAction.WifiEnabled(false))
            AssistantTrainingRecorder.record(LearnedAction.NavAction(LearnedAction.NAV_HOME))
            AssistantTrainingRecorder.record(LearnedAction.NavAction(LearnedAction.NAV_BACK))
            AssistantTrainingRecorder.record(LearnedAction.SeatAdjustPulse(179, 1, 400L))
            AssistantTrainingRecorder.record(LearnedAction.SeatAdjustPulse(179, 2, 300L))

            AssistantTrainingRecorder.runSuppressedSuspend {
                AssistantTrainingRecorder.record(LearnedAction.OpenOverlay(LearnedAction.OVERLAY_DIALER))
            }

            val recorded = AssistantTrainingRecorder.steps.value.map { it.action }
            assertEquals(5, recorded.size)
            assertEquals(LearnedAction.WifiEnabled(false), recorded[0])
            assertEquals(LearnedAction.NavAction(LearnedAction.NAV_HOME), recorded[1])
            assertEquals(LearnedAction.NavAction(LearnedAction.NAV_BACK), recorded[2])
            assertEquals(LearnedAction.SeatAdjustPulse(179, 1, 400L), recorded[3])
            assertEquals(LearnedAction.SeatAdjustPulse(179, 2, 300L), recorded[4])
            assertTrue(recorded.none { it is LearnedAction.OpenOverlay })
        } finally {
            AssistantTrainingRecorder.stopAndClear()
        }
    }

    @Test
    fun recorder_mergesConsecutiveSeatAdjustPulsesAndPreservesOrder() {
        AssistantTrainingRecorder.startSession()
        try {
            // Same seat axis & direction back-to-back -> merged into one longer series
            AssistantTrainingRecorder.record(LearnedAction.SeatAdjustPulse(180, 2, 800L))
            AssistantTrainingRecorder.record(LearnedAction.SeatAdjustPulse(180, 2, 1_200L))
            // Different direction -> separate step
            AssistantTrainingRecorder.record(LearnedAction.SeatAdjustPulse(180, 1, 500L))
            // Back to original direction -> separate step (order matters)
            AssistantTrainingRecorder.record(LearnedAction.SeatAdjustPulse(180, 2, 400L))
            // Another axis exceeding MAX_SEAT_ADJUST_DURATION_MS -> clamped to 20s
            AssistantTrainingRecorder.record(LearnedAction.SeatAdjustPulse(179, 2, 15_000L))
            AssistantTrainingRecorder.record(LearnedAction.SeatAdjustPulse(179, 2, 10_000L))

            val recorded = AssistantTrainingRecorder.steps.value.map { it.action }
            assertEquals(4, recorded.size)
            assertEquals(LearnedAction.SeatAdjustPulse(180, 2, 2_000L), recorded[0])
            assertEquals(LearnedAction.SeatAdjustPulse(180, 1, 500L), recorded[1])
            assertEquals(LearnedAction.SeatAdjustPulse(180, 2, 400L), recorded[2])
            assertEquals(
                LearnedAction.SeatAdjustPulse(179, 2, LearnedAction.MAX_SEAT_ADJUST_DURATION_MS),
                recorded[3],
            )
        } finally {
            AssistantTrainingRecorder.stopAndClear()
        }
    }

    @Test
    fun recorder_ignoresInvalidSeatAdjustDirectionAndRecordsMediaControl() {
        AssistantTrainingRecorder.startSession()
        try {
            AssistantTrainingRecorder.record(LearnedAction.SeatAdjustPulse(180, 0, 1_000L))
            AssistantTrainingRecorder.record(LearnedAction.SeatAdjustPulse(180, 3, 1_000L))
            AssistantTrainingRecorder.record(
                LearnedAction.MediaControl(
                    action = LearnedAction.MEDIA_PLAY_PAUSE,
                    targetPackage = "ru.yandex.music",
                    targetLabel = "Яндекс Музыка",
                ),
            )
            AssistantTrainingRecorder.record(
                LearnedAction.MediaControl(
                    action = LearnedAction.MEDIA_NEXT,
                    targetPackage = "ru.yandex.music",
                    targetLabel = "Яндекс Музыка",
                ),
            )
            AssistantTrainingRecorder.record(
                LearnedAction.MediaControl(
                    action = LearnedAction.MEDIA_NEXT,
                    targetPackage = "ru.yandex.music",
                    targetLabel = "Яндекс Музыка",
                ),
            )

            val recorded = AssistantTrainingRecorder.steps.value.map { it.action }
            assertEquals(3, recorded.size)
            assertEquals(
                LearnedAction.MediaControl(LearnedAction.MEDIA_PLAY_PAUSE, "ru.yandex.music", "Яндекс Музыка"),
                recorded[0],
            )
            assertEquals(
                LearnedAction.MediaControl(LearnedAction.MEDIA_NEXT, "ru.yandex.music", "Яндекс Музыка"),
                recorded[1],
            )
            assertEquals(
                LearnedAction.MediaControl(LearnedAction.MEDIA_NEXT, "ru.yandex.music", "Яндекс Музыка"),
                recorded[2],
            )
        } finally {
            AssistantTrainingRecorder.stopAndClear()
        }
    }
}
