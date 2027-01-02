package vad.dashing.tbox.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import vad.dashing.tbox.assistant.AssistantStatusOverlayWindow.ExternalBubbleAlertLevel
import vad.dashing.tbox.mbcan.WirelessChargingCanSnapshot
import vad.dashing.tbox.mbcan.isPhoneOnWirelessCharger

class AssistantSystemAlertsCoordinatorTest {

    @Test
    fun firstSentenceForSpeech_returnsFirstSentenceOnly() {
        assertEquals(
            "Водитель не пристёгнут.",
            firstSentenceForSpeech("Водитель не пристёгнут. Зафиксируйте ремень безопасности."),
        )
        assertEquals(
            "Критический сбой высоковольтной системы HV.",
            firstSentenceForSpeech("Критический сбой высоковольтной системы HV. Требуется остановка!"),
        )
        assertEquals(
            "Низкое давление: переднее левое",
            firstSentenceForSpeech("Низкое давление: переднее левое"),
        )
    }

    @Test
    fun tracker_seedsInitialNonSeatBeltAlertsAndSpeaksOnRisingEdge() {
        var fakeClockMs = 1_000L
        val tracker = SystemAlertAnnouncementTracker(
            clock = { fakeClockMs },
            repeatCooldownMs = 10_000L,
        )
        val fuel = SystemAlertAnnouncementItem(key = "alert:LowFuel", message = "Мало топлива.")
        val srr = SystemAlertAnnouncementItem(key = "srr_fault", message = "Ошибка боковых радаров.")

        // Initial snapshot seeds already-active non-seatbelt alerts without speaking.
        assertTrue(tracker.evaluate(listOf(fuel), speedKmh = 0f, announcementsEnabled = true).isEmpty())

        // Still active: do not repeat.
        fakeClockMs += 2_000L
        assertTrue(tracker.evaluate(listOf(fuel), speedKmh = 0f, announcementsEnabled = true).isEmpty())

        // New alert appears: spoken immediately.
        val spoken = tracker.evaluate(listOf(fuel, srr), speedKmh = 0f, announcementsEnabled = true)
        assertEquals(listOf(srr), spoken)

        // Clears and immediately returns within cooldown: suppressed.
        tracker.evaluate(listOf(fuel), speedKmh = 0f, announcementsEnabled = true)
        fakeClockMs += 2_000L
        assertTrue(tracker.evaluate(listOf(fuel, srr), speedKmh = 0f, announcementsEnabled = true).isEmpty())

        // Clears and returns after cooldown: spoken again.
        tracker.evaluate(listOf(fuel), speedKmh = 0f, announcementsEnabled = true)
        fakeClockMs += 11_000L
        assertEquals(
            listOf(srr),
            tracker.evaluate(listOf(fuel, srr), speedKmh = 0f, announcementsEnabled = true),
        )
    }

    @Test
    fun tracker_announcesSeatBeltsOnlyWhenStartingToMoveAndResetsAfterStop() {
        val tracker = SystemAlertAnnouncementTracker(clock = { 1_000L })
        val driverBelt = SystemAlertAnnouncementItem(
            key = "alert:SeatBeltDriver",
            message = "Водитель не пристёгнут.",
            isSeatBelt = true,
        )
        val passBelt = SystemAlertAnnouncementItem(
            key = "alert:SeatBeltPassenger",
            message = "Передний пассажир не пристёгнут.",
            isSeatBelt = true,
        )

        // Stationary: never spoken.
        assertTrue(tracker.evaluate(listOf(driverBelt), speedKmh = 0f, announcementsEnabled = true).isEmpty())
        assertTrue(tracker.evaluate(listOf(driverBelt, passBelt), speedKmh = 1.0f, announcementsEnabled = true).isEmpty())

        // Transition stopped -> moving: both unfastened seatbelts announced once.
        assertEquals(
            listOf(driverBelt, passBelt),
            tracker.evaluate(listOf(driverBelt, passBelt), speedKmh = 3.0f, announcementsEnabled = true),
        )

        // Continuing to move: does not repeat.
        assertTrue(
            tracker.evaluate(listOf(driverBelt, passBelt), speedKmh = 20.0f, announcementsEnabled = true).isEmpty(),
        )

        // Full stop resets trip tracking.
        assertTrue(
            tracker.evaluate(listOf(driverBelt), speedKmh = 0f, announcementsEnabled = true).isEmpty(),
        )

        // Starting to move again reminds about remaining unfastened seatbelt.
        assertEquals(
            listOf(driverBelt),
            tracker.evaluate(listOf(driverBelt), speedKmh = 2.5f, announcementsEnabled = true),
        )
    }

    @Test
    fun tracker_doesNotSpeakWhenDisabled() {
        val tracker = SystemAlertAnnouncementTracker(clock = { 1_000L })
        val driverBelt = SystemAlertAnnouncementItem(
            key = "alert:SeatBeltDriver",
            message = "Водитель не пристёгнут.",
            isSeatBelt = true,
        )
        val fault = SystemAlertAnnouncementItem(key = "acc_fault", message = "Ошибка радара.")

        assertTrue(tracker.evaluate(emptyList(), speedKmh = 0f, announcementsEnabled = false).isEmpty())
        assertTrue(tracker.evaluate(listOf(driverBelt, fault), speedKmh = 5.0f, announcementsEnabled = false).isEmpty())
    }

    @Test
    fun resolveEffectiveSpeedLimitForAnnouncement_prefersOpenNavigatorAndFallsBackToCamera() {
        assertEquals(
            60,
            resolveEffectiveSpeedLimitForAnnouncement(
                isYandexWindowOpen = true,
                yandexRawSpeedLimit = "60",
                cameraSpeedLimitKmh = 80,
            ),
        )
        assertEquals(
            80,
            resolveEffectiveSpeedLimitForAnnouncement(
                isYandexWindowOpen = false,
                yandexRawSpeedLimit = "60",
                cameraSpeedLimitKmh = 80,
            ),
        )
        assertEquals(
            40,
            resolveEffectiveSpeedLimitForAnnouncement(
                isYandexWindowOpen = true,
                yandexRawSpeedLimit = null,
                cameraSpeedLimitKmh = 40,
            ),
        )
        assertEquals(
            null,
            resolveEffectiveSpeedLimitForAnnouncement(
                isYandexWindowOpen = true,
                yandexRawSpeedLimit = "0",
                cameraSpeedLimitKmh = 300,
            ),
        )
    }

    @Test
    fun speedLimitTracker_speaksChangeOnlyWhenDifferentFromPrevious() {
        val tracker = SpeedLimitAnnouncementTracker(clock = { 1_000L })

        // First seen limit is only stored as previous.
        assertTrue(
            tracker.evaluate(
                limitKmh = 60,
                speedKmh = 50f,
                onChangeEnabled = true,
                onExceedEnabled = false,
                offsetKmh = 20,
            ).isEmpty(),
        )

        // Same limit does not announce.
        assertTrue(
            tracker.evaluate(
                limitKmh = 60,
                speedKmh = 55f,
                onChangeEnabled = true,
                onExceedEnabled = false,
                offsetKmh = 20,
            ).isEmpty(),
        )

        // Brief null gap does not wipe previous limit.
        assertTrue(
            tracker.evaluate(
                limitKmh = null,
                speedKmh = 55f,
                onChangeEnabled = true,
                onExceedEnabled = false,
                offsetKmh = 20,
            ).isEmpty(),
        )
        assertTrue(
            tracker.evaluate(
                limitKmh = 60,
                speedKmh = 55f,
                onChangeEnabled = true,
                onExceedEnabled = false,
                offsetKmh = 20,
            ).isEmpty(),
        )

        // Different limit announces.
        assertEquals(
            listOf(SpeedLimitAnnouncementEvent.LimitChanged(40)),
            tracker.evaluate(
                limitKmh = 40,
                speedKmh = 35f,
                onChangeEnabled = true,
                onExceedEnabled = false,
                offsetKmh = 20,
            ),
        )

        // When disabled, limit still updates silently so re-enabling does not replay old transitions.
        assertTrue(
            tracker.evaluate(
                limitKmh = 90,
                speedKmh = 60f,
                onChangeEnabled = false,
                onExceedEnabled = false,
                offsetKmh = 20,
            ).isEmpty(),
        )
        assertTrue(
            tracker.evaluate(
                limitKmh = 90,
                speedKmh = 60f,
                onChangeEnabled = true,
                onExceedEnabled = false,
                offsetKmh = 20,
            ).isEmpty(),
        )
    }

    @Test
    fun speedLimitTracker_handlesOverspeedOffsetHysteresisAndCooldown() {
        var fakeClockMs = 1_000L
        val tracker = SpeedLimitAnnouncementTracker(
            clock = { fakeClockMs },
            exceedCooldownMs = 30_000L,
        )

        // At threshold (60 + 20 = 80): not exceeded.
        assertTrue(
            tracker.evaluate(60, 80f, onChangeEnabled = false, onExceedEnabled = true, offsetKmh = 20).isEmpty(),
        )

        // Exceeds threshold: announced once.
        assertEquals(
            listOf(SpeedLimitAnnouncementEvent.SpeedExceeded(60)),
            tracker.evaluate(60, 81f, onChangeEnabled = false, onExceedEnabled = true, offsetKmh = 20),
        )

        // Stays above threshold: silent.
        fakeClockMs += 5_000L
        assertTrue(
            tracker.evaluate(60, 85f, onChangeEnabled = false, onExceedEnabled = true, offsetKmh = 20).isEmpty(),
        )

        // Small dip within hysteresis (80 > 80 - 2): still considered exceeded.
        tracker.evaluate(60, 80f, onChangeEnabled = false, onExceedEnabled = true, offsetKmh = 20)
        fakeClockMs += 35_000L
        assertTrue(
            tracker.evaluate(60, 82f, onChangeEnabled = false, onExceedEnabled = true, offsetKmh = 20).isEmpty(),
        )

        // Drops below reset hysteresis (<= 78), then exceeds after cooldown: announced again.
        tracker.evaluate(60, 77f, onChangeEnabled = false, onExceedEnabled = true, offsetKmh = 20)
        assertEquals(
            listOf(SpeedLimitAnnouncementEvent.SpeedExceeded(60)),
            tracker.evaluate(60, 82f, onChangeEnabled = false, onExceedEnabled = true, offsetKmh = 20),
        )

        // Limit drops sharply (60 -> 40) while going 70 (offset 20): announces both change and overspeed.
        assertEquals(
            listOf(
                SpeedLimitAnnouncementEvent.LimitChanged(40),
                SpeedLimitAnnouncementEvent.SpeedExceeded(40),
            ),
            tracker.evaluate(40, 70f, onChangeEnabled = true, onExceedEnabled = true, offsetKmh = 20),
        )
    }

    @Test
    fun normalizeSpeedLimitExceedOffsetKmh_clampsToRange() {
        assertEquals(0, AssistantConfig.normalizeSpeedLimitExceedOffsetKmh(-5))
        assertEquals(0, AssistantConfig.normalizeSpeedLimitExceedOffsetKmh(0))
        assertEquals(15, AssistantConfig.normalizeSpeedLimitExceedOffsetKmh(15))
        assertEquals(30, AssistantConfig.normalizeSpeedLimitExceedOffsetKmh(30))
        assertEquals(30, AssistantConfig.normalizeSpeedLimitExceedOffsetKmh(50))
    }

    @Test
    fun resolveTripEndTimeOfDay_matchesHourBoundaries() {
        assertEquals(TripEndTimeOfDay.MORNING, resolveTripEndTimeOfDay(6))
        assertEquals(TripEndTimeOfDay.MORNING, resolveTripEndTimeOfDay(11))
        assertEquals(TripEndTimeOfDay.AFTERNOON, resolveTripEndTimeOfDay(12))
        assertEquals(TripEndTimeOfDay.AFTERNOON, resolveTripEndTimeOfDay(17))
        assertEquals(TripEndTimeOfDay.EVENING, resolveTripEndTimeOfDay(18))
        assertEquals(TripEndTimeOfDay.EVENING, resolveTripEndTimeOfDay(22))
        assertEquals(TripEndTimeOfDay.NIGHT, resolveTripEndTimeOfDay(23))
        assertEquals(TripEndTimeOfDay.NIGHT, resolveTripEndTimeOfDay(0))
        assertEquals(TripEndTimeOfDay.NIGHT, resolveTripEndTimeOfDay(5))
    }

    @Test
    fun formatTripEndHelpers_formatDecimalAndTemp() {
        assertEquals("18.4", formatTripEndDecimal(18.42f))
        assertEquals("12", formatTripEndTemp(12.0f))
        assertEquals("-3.5", formatTripEndTemp(-3.5f))
    }

    @Test
    fun resolveTripEndSummarySnapshot_usesConsistentTbmMetricsWithoutMixingLocalReport() {
        val staleWidgetLikeReport = vad.dashing.tbox.trip.TripReportData(
            distanceKm = 240f,
            movingDurationSeconds = 18_000L,
            fuelConsumedLiters = 22.5f,
            fuelConsumptionL100Km = 9.4f,
            movingAverageSpeedKmh = 48f,
        )
        val tbmSummary = resolveTripEndSummarySnapshot(
            tbmDistanceKm = 12.0f,
            tbmDurationSec = 1800L,
            tbmAvgFuelL100km = 10.0f,
            overallAvgFuelL100km = 8.0f,
            localReport = staleWidgetLikeReport,
            fuelPriceRub = 60.0f,
            outsideTempC = -2.0f,
        )
        assertEquals(12.0f, tbmSummary.distanceKm!!, 0.001f)
        assertEquals(1.2f, tbmSummary.fuelUsedLiters!!, 0.001f)
        assertEquals(72.0f, tbmSummary.fuelCostRub!!, 0.01f)
        assertEquals(1800L, tbmSummary.durationSec)
        assertEquals(24.0f, tbmSummary.avgSpeedKmh!!, 0.01f)
    }

    @Test
    fun resolveTripEndSummarySnapshot_fallsBackToLocalReportWhenTbmUnavailable() {
        val localReport = vad.dashing.tbox.trip.TripReportData(
            distanceKm = 20.0f,
            movingDurationSeconds = 1200L,
            fuelConsumedLiters = 2.0f,
            fuelConsumptionL100Km = 10.0f,
            movingAverageSpeedKmh = 60.0f,
        )
        val fallback = resolveTripEndSummarySnapshot(
            tbmDistanceKm = null,
            tbmDurationSec = null,
            tbmAvgFuelL100km = null,
            overallAvgFuelL100km = 8.0f,
            localReport = localReport,
            fuelPriceRub = 55.0f,
            outsideTempC = 5.0f,
        )
        assertEquals(20.0f, fallback.distanceKm!!, 0.001f)
        assertEquals(2.0f, fallback.fuelUsedLiters!!, 0.001f)
        assertEquals(110.0f, fallback.fuelCostRub!!, 0.01f)
        assertEquals(1200L, fallback.durationSec)
        assertEquals(60.0f, fallback.avgSpeedKmh!!, 0.01f)
    }

    @Test
    fun isPhoneOnWirelessCharger_detectsActiveChargingAndPhoneDetectionOnly() {
        assertFalse(isPhoneOnWirelessCharger(null))
        assertFalse(isPhoneOnWirelessCharger(WirelessChargingCanSnapshot()))
        assertFalse(isPhoneOnWirelessCharger(WirelessChargingCanSnapshot(chargStatus = 1, phoneDetectionStatus = 0)))
        assertFalse(isPhoneOnWirelessCharger(WirelessChargingCanSnapshot(chargStatus = 1, foreignBodyWarning = 1)))

        assertTrue(isPhoneOnWirelessCharger(WirelessChargingCanSnapshot(chargStatus = 2)))
        assertTrue(isPhoneOnWirelessCharger(WirelessChargingCanSnapshot(chargStatus = 3)))
        assertTrue(isPhoneOnWirelessCharger(WirelessChargingCanSnapshot(chargStatus = 1, phoneDetectionStatus = 1)))
        assertTrue(isPhoneOnWirelessCharger(WirelessChargingCanSnapshot(chargStatus = 0, phoneDetectionStatus = 1)))
    }

    @Test
    fun buildEngineStoppedAnnouncement_placesForgottenPhoneBeforeTripSummary() {
        assertNull(buildEngineStoppedAnnouncement(null, emptyList()))
        assertNull(buildEngineStoppedAnnouncement("   ", listOf("  ")))

        val phoneOnly = buildEngineStoppedAnnouncement(
            forgottenPhoneText = "Не забудьте телефон на зарядке",
            tripSummaryLines = emptyList(),
        )!!
        assertEquals("Не забудьте телефон на зарядке", phoneOnly.bubbleText)
        assertEquals("Не забудьте телефон на зарядке.", phoneOnly.speechText)
        assertEquals(ExternalBubbleAlertLevel.WARNING, phoneOnly.alertLevel)
        assertEquals(5_000, phoneOnly.autoHideMs)

        val both = buildEngineStoppedAnnouncement(
            forgottenPhoneText = "Не забудьте телефон на зарядке",
            tripSummaryLines = listOf(
                "За поездку вы проехали — 12.0 км",
                "Хорошего вам дня!",
            ),
        )!!
        assertEquals(
            "Не забудьте телефон на зарядке\nЗа поездку вы проехали — 12.0 км\nХорошего вам дня!",
            both.bubbleText,
        )
        assertEquals(
            "Не забудьте телефон на зарядке. За поездку вы проехали 12.0 км. Хорошего вам дня.",
            both.speechText,
        )
        assertEquals(ExternalBubbleAlertLevel.WARNING, both.alertLevel)
        assertEquals(12_000, both.autoHideMs)

        val tripOnly = buildEngineStoppedAnnouncement(
            forgottenPhoneText = null,
            tripSummaryLines = listOf("За поездку вы проехали — 12.0 км"),
        )!!
        assertEquals("За поездку вы проехали — 12.0 км", tripOnly.bubbleText)
        assertEquals("За поездку вы проехали 12.0 км.", tripOnly.speechText)
        assertEquals(ExternalBubbleAlertLevel.NONE, tripOnly.alertLevel)
        assertEquals(12_000, tripOnly.autoHideMs)
    }
}
