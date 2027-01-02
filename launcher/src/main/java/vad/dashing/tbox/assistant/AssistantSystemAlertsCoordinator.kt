package vad.dashing.tbox.assistant

import android.content.Context
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import vad.dashing.tbox.CanDataRepository
import vad.dashing.tbox.DclLogRecorder
import vad.dashing.tbox.HeadUnitCanMode
import vad.dashing.tbox.R
import vad.dashing.tbox.mbcan.MbCanSignal
import vad.dashing.tbox.mbcan.UniversalCanRepository
import vad.dashing.tbox.mbcan.isPhoneOnWirelessCharger
import vad.dashing.tbox.assistant.AssistantStatusOverlayWindow.ExternalBubbleAlertLevel
import vad.dashing.tbox.tbm.TbmRepositoryProvider
import vad.dashing.tbox.trip.TripReportData
import vad.dashing.tbox.trip.TripStatsTracker
import vad.dashing.tbox.ui.launcher.LauncherAdasAccMode
import vad.dashing.tbox.ui.launcher.LauncherAdasRepository
import vad.dashing.tbox.ui.launcher.LauncherAlertId
import vad.dashing.tbox.ui.launcher.LauncherAlertSeverity
import vad.dashing.tbox.ui.launcher.LauncherAppConfigStore
import vad.dashing.tbox.ui.launcher.LauncherDevVehicleState
import vad.dashing.tbox.ui.launcher.LauncherSrrSystemState
import vad.dashing.tbox.ui.launcher.LauncherTireRepository
import vad.dashing.tbox.ui.launcher.LauncherVehicleAlert
import vad.dashing.tbox.ui.launcher.LauncherVehicleAlertsRepository
import vad.dashing.tbox.ui.launcher.YandexNavRepository
import vad.dashing.tbox.ui.launcher.YandexNavWindowTracker
import vad.dashing.tbox.ui.launcher.detailDescriptionRes
import vad.dashing.tbox.ui.launcher.isBodyOpenAlert
import vad.dashing.tbox.ui.launcher.mergeTireStateWithCanData
import vad.dashing.tbox.ui.launcher.resolveEffectiveNavSpeedLimit
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt

internal data class SystemAlertAnnouncementItem(
    val key: String,
    val message: String,
    val isSeatBelt: Boolean = false,
    val severity: LauncherAlertSeverity = LauncherAlertSeverity.Warning,
)

internal val LauncherAlertId.isSeatBeltAlert: Boolean
    get() = when (this) {
        LauncherAlertId.SeatBeltDriver,
        LauncherAlertId.SeatBeltPassenger,
        LauncherAlertId.SeatBeltRearLeft,
        LauncherAlertId.SeatBeltRearMid,
        LauncherAlertId.SeatBeltRearRight,
        -> true
        else -> false
    }

internal fun firstSentenceForSpeech(text: String): String {
    val trimmed = text.trim()
    if (trimmed.isEmpty()) return ""
    val endIdx = trimmed.indexOfFirst { it == '.' || it == '!' || it == '?' }
    return if (endIdx in 1 until trimmed.length) {
        trimmed.substring(0, endIdx + 1).trim()
    } else {
        trimmed
    }
}

/**
 * Pure state tracker that decides which warning/error items should be spoken right now.
 *
 * Rules:
 * - On the first snapshot after start (`seeded = false`), non-seatbelt alerts already active
 *   are recorded without speaking so launcher restarts do not recite stale conditions.
 * - Non-seatbelt alerts speak on rising edge (inactive -> active), with a per-key cooldown
 *   to avoid chatter from transient CAN flicker.
 * - Seatbelt alerts are NEVER spoken while stationary or when first unbuckled mid-trip;
 *   they speak only when transitioning from stopped to moving (`startedMoving = true`),
 *   and reset once the vehicle stops again.
 */
internal class SystemAlertAnnouncementTracker(
    private val clock: () -> Long = { SystemClock.elapsedRealtime() },
    private val repeatCooldownMs: Long = DEFAULT_REPEAT_COOLDOWN_MS,
) {
    private var seeded = false
    private var isMoving = false
    private val activeNonSeatBeltKeys = mutableSetOf<String>()
    private val lastAnnouncedAtMs = mutableMapOf<String, Long>()
    private val announcedSeatBeltsThisTrip = mutableSetOf<String>()

    fun evaluate(
        items: List<SystemAlertAnnouncementItem>,
        speedKmh: Float?,
        announcementsEnabled: Boolean,
    ): List<SystemAlertAnnouncementItem> {
        val prevMoving = isMoving
        if (speedKmh != null) {
            isMoving = when {
                !prevMoving && speedKmh >= START_MOVING_SPEED_KMH -> true
                prevMoving && speedKmh <= STOP_MOVING_SPEED_KMH -> false
                else -> prevMoving
            }
        }
        val startedMoving = !prevMoving && isMoving
        if (!isMoving) {
            announcedSeatBeltsThisTrip.clear()
        }

        val currentNonSeatBeltKeys = items.asSequence()
            .filterNot { it.isSeatBelt }
            .map { it.key }
            .toSet()

        if (!seeded) {
            seeded = true
            activeNonSeatBeltKeys.clear()
            activeNonSeatBeltKeys.addAll(currentNonSeatBeltKeys)
            // Still allow seatbelts to speak if the vehicle is already transitioning into motion.
            if (!announcementsEnabled || !startedMoving) {
                return emptyList()
            }
        }

        val now = clock()
        val toSpeak = mutableListOf<SystemAlertAnnouncementItem>()

        if (announcementsEnabled) {
            for (item in items) {
                if (item.message.isBlank()) continue
                if (item.isSeatBelt) {
                    if (startedMoving && item.key !in announcedSeatBeltsThisTrip) {
                        announcedSeatBeltsThisTrip.add(item.key)
                        toSpeak.add(item)
                    }
                } else {
                    val isNew = item.key !in activeNonSeatBeltKeys
                    val lastAt = lastAnnouncedAtMs[item.key]
                    val cooldownPassed = lastAt == null || (now - lastAt) >= repeatCooldownMs
                    if (isNew && cooldownPassed) {
                        lastAnnouncedAtMs[item.key] = now
                        toSpeak.add(item)
                    }
                }
            }
        }

        activeNonSeatBeltKeys.clear()
        activeNonSeatBeltKeys.addAll(currentNonSeatBeltKeys)

        return toSpeak
    }

    fun reset() {
        seeded = false
        isMoving = false
        activeNonSeatBeltKeys.clear()
        lastAnnouncedAtMs.clear()
        announcedSeatBeltsThisTrip.clear()
    }

    companion object {
        const val START_MOVING_SPEED_KMH = 2.0f
        const val STOP_MOVING_SPEED_KMH = 0.5f
        const val DEFAULT_REPEAT_COOLDOWN_MS = 15_000L
    }
}

internal sealed class SpeedLimitAnnouncementEvent {
    data class LimitChanged(val limitKmh: Int) : SpeedLimitAnnouncementEvent()
    data class SpeedExceeded(val limitKmh: Int) : SpeedLimitAnnouncementEvent()
}

internal fun resolveEffectiveSpeedLimitForAnnouncement(
    isYandexWindowOpen: Boolean,
    yandexRawSpeedLimit: String?,
    cameraSpeedLimitKmh: Int?,
): Int? {
    val yandexLimit = yandexRawSpeedLimit
        ?.filter { it.isDigit() }
        ?.toIntOrNull()
        ?.takeIf { it in MIN_VALID_SPEED_LIMIT_KMH..MAX_VALID_SPEED_LIMIT_KMH }
    val cameraLimit = cameraSpeedLimitKmh
        ?.takeIf { it in MIN_VALID_SPEED_LIMIT_KMH..MAX_VALID_SPEED_LIMIT_KMH }
    val effective = resolveEffectiveNavSpeedLimit(
        isYandexWindowOpen = isYandexWindowOpen,
        yandexLimit = yandexLimit?.toString(),
        cameraLimit = cameraLimit?.toString(),
    )
    return effective?.toIntOrNull()
}

private const val MIN_VALID_SPEED_LIMIT_KMH = 5
private const val MAX_VALID_SPEED_LIMIT_KMH = 250

/**
 * Pure state tracker for spoken speed limit change and overspeed notifications.
 *
 * Rules:
 * - Speed limit change is spoken ONLY when a previous non-null limit existed and differs
 *   from the current non-null limit. Brief `null` gaps do not wipe the previous limit, so
 *   `60 -> null -> 60` stays silent.
 * - Overspeed is spoken when rounded speed strictly exceeds `limit + offsetKmh` (same rule
 *   as the existing visual/audio speed warnings). A small reset hysteresis avoids chatter
 *   when cruising right at the threshold.
 */
internal class SpeedLimitAnnouncementTracker(
    private val clock: () -> Long = { SystemClock.elapsedRealtime() },
    private val exceedCooldownMs: Long = DEFAULT_EXCEED_COOLDOWN_MS,
) {
    private var lastKnownLimitKmh: Int? = null
    private var isCurrentlyExceeded = false
    private var exceedAnnouncedForLimitKmh: Int? = null
    private var lastExceedAnnouncedAtMs: Long? = null

    fun evaluate(
        limitKmh: Int?,
        speedKmh: Float?,
        onChangeEnabled: Boolean,
        onExceedEnabled: Boolean,
        offsetKmh: Int,
    ): List<SpeedLimitAnnouncementEvent> {
        val events = mutableListOf<SpeedLimitAnnouncementEvent>()

        if (limitKmh != null) {
            val prev = lastKnownLimitKmh
            if (onChangeEnabled && prev != null && prev != limitKmh) {
                events.add(SpeedLimitAnnouncementEvent.LimitChanged(limitKmh))
            }
            lastKnownLimitKmh = limitKmh
        }

        if (!onExceedEnabled || limitKmh == null || speedKmh == null) {
            isCurrentlyExceeded = false
            exceedAnnouncedForLimitKmh = null
            return events
        }

        val speedInt = speedKmh.roundToInt().coerceAtLeast(0)
        val threshold = limitKmh + offsetKmh
        val now = clock()

        if (speedInt > threshold) {
            val limitChangedWhileExceeded = exceedAnnouncedForLimitKmh != limitKmh
            val lastAt = lastExceedAnnouncedAtMs
            val cooldownPassed = lastAt == null || (now - lastAt) >= exceedCooldownMs
            if ((!isCurrentlyExceeded && cooldownPassed) || limitChangedWhileExceeded) {
                isCurrentlyExceeded = true
                exceedAnnouncedForLimitKmh = limitKmh
                lastExceedAnnouncedAtMs = now
                events.add(SpeedLimitAnnouncementEvent.SpeedExceeded(limitKmh))
            } else {
                isCurrentlyExceeded = true
            }
        } else if (speedInt <= threshold - EXCEED_RESET_HYSTERESIS_KMH) {
            isCurrentlyExceeded = false
            exceedAnnouncedForLimitKmh = null
        }

        return events
    }

    fun reset() {
        lastKnownLimitKmh = null
        isCurrentlyExceeded = false
        exceedAnnouncedForLimitKmh = null
        lastExceedAnnouncedAtMs = null
    }

    companion object {
        const val DEFAULT_EXCEED_COOLDOWN_MS = 30_000L
        const val EXCEED_RESET_HYSTERESIS_KMH = 2
    }
}

internal enum class TripEndTimeOfDay {
    MORNING,
    AFTERNOON,
    EVENING,
    NIGHT,
}

internal fun resolveTripEndTimeOfDay(hourOfDay: Int): TripEndTimeOfDay = when (hourOfDay) {
    in 6..11 -> TripEndTimeOfDay.MORNING
    in 12..17 -> TripEndTimeOfDay.AFTERNOON
    in 18..22 -> TripEndTimeOfDay.EVENING
    else -> TripEndTimeOfDay.NIGHT
}

internal data class TripEndSummarySnapshot(
    val distanceKm: Float? = null,
    val fuelUsedLiters: Float? = null,
    val fuelCostRub: Float? = null,
    val durationSec: Long? = null,
    val avgSpeedKmh: Float? = null,
    val outsideTempC: Float? = null,
)

/**
 * Builds a consistent trip-end summary from a single data source so distance, duration,
 * fuel volume/cost, and average speed always describe the same period.
 *
 * When TBox Monitor reports an active trip, all trip metrics are derived from it (never mixed
 * with a day/month/manual Trip Report widget). Otherwise, all metrics come from the local
 * [CanDataRepository.tripReportData] snapshot.
 */
internal fun resolveTripEndSummarySnapshot(
    tbmDistanceKm: Float?,
    tbmDurationSec: Long?,
    tbmAvgFuelL100km: Float?,
    overallAvgFuelL100km: Float?,
    localReport: TripReportData,
    fuelPriceRub: Float,
    outsideTempC: Float?,
): TripEndSummarySnapshot {
    val safeTbmDistanceKm = tbmDistanceKm?.takeIf { it.isFinite() && it > 0f }
    val safeTbmDurationSec = tbmDurationSec?.takeIf { it > 0L }
    if (safeTbmDistanceKm != null || safeTbmDurationSec != null) {
        val avgFuel = tbmAvgFuelL100km?.takeIf { it.isFinite() && it > 0f }
            ?: overallAvgFuelL100km?.takeIf { it.isFinite() && it > 0f }
        val fuelUsedLiters = if (safeTbmDistanceKm != null && avgFuel != null) {
            (avgFuel / 100f) * safeTbmDistanceKm
        } else {
            null
        }
        val fuelCostRub = if (fuelUsedLiters != null && fuelPriceRub.isFinite() && fuelPriceRub > 0f) {
            fuelUsedLiters * fuelPriceRub
        } else {
            null
        }
        val avgSpeedKmh = TripStatsTracker.averageSpeedKmh(safeTbmDistanceKm, safeTbmDurationSec)
        return TripEndSummarySnapshot(
            distanceKm = safeTbmDistanceKm,
            fuelUsedLiters = fuelUsedLiters,
            fuelCostRub = fuelCostRub,
            durationSec = safeTbmDurationSec,
            avgSpeedKmh = avgSpeedKmh,
            outsideTempC = outsideTempC,
        )
    }

    val distanceKm = localReport.distanceKm.takeIf { it.isFinite() && it > 0f }
    val durationSec = localReport.movingDurationSeconds.takeIf { it > 0L }
        ?: localReport.engineRunningDurationSeconds.takeIf { it > 0L }
        ?: localReport.totalDurationSeconds.takeIf { it > 0L }
    val fuelUsedLiters = localReport.fuelConsumedLiters?.takeIf { it.isFinite() && it > 0f }
        ?: run {
            val avgFuel = localReport.fuelConsumptionL100Km?.takeIf { it.isFinite() && it > 0f }
                ?: overallAvgFuelL100km?.takeIf { it.isFinite() && it > 0f }
            if (distanceKm != null && avgFuel != null) (avgFuel / 100f) * distanceKm else null
        }
    val fuelCostRub = if (fuelUsedLiters != null && fuelPriceRub.isFinite() && fuelPriceRub > 0f) {
        fuelUsedLiters * fuelPriceRub
    } else {
        null
    }
    val avgSpeedKmh = localReport.movingAverageSpeedKmh?.takeIf { it.isFinite() && it > 0f }
        ?: localReport.averageSpeedKmh?.takeIf { it.isFinite() && it > 0f }
        ?: TripStatsTracker.averageSpeedKmh(distanceKm, durationSec)
    return TripEndSummarySnapshot(
        distanceKm = distanceKm,
        fuelUsedLiters = fuelUsedLiters,
        fuelCostRub = fuelCostRub,
        durationSec = durationSec,
        avgSpeedKmh = avgSpeedKmh,
        outsideTempC = outsideTempC,
    )
}

internal fun formatTripEndDecimal(value: Float): String =
    String.format(Locale.US, "%.1f", value)

internal fun formatTripEndTemp(value: Float): String =
    if (value % 1f == 0f) value.toInt().toString() else formatTripEndDecimal(value)

internal data class EngineStoppedAnnouncement(
    val bubbleText: String,
    val speechText: String,
    val alertLevel: ExternalBubbleAlertLevel,
    val autoHideMs: Int,
)

internal fun buildEngineStoppedAnnouncement(
    forgottenPhoneText: String?,
    tripSummaryLines: List<String>,
    phoneOnlyAutoHideMs: Int = 5_000,
    tripSummaryAutoHideMs: Int = 12_000,
): EngineStoppedAnnouncement? {
    val cleanPhoneText = forgottenPhoneText?.trim()?.takeIf { it.isNotEmpty() }
    val cleanTripLines = tripSummaryLines.map { it.trim() }.filter { it.isNotEmpty() }
    if (cleanPhoneText == null && cleanTripLines.isEmpty()) return null

    val bubbleLines = buildList {
        if (cleanPhoneText != null) add(cleanPhoneText)
        addAll(cleanTripLines)
    }
    val speechText = bubbleLines
        .joinToString(". ") { it.trimEnd('.', '!', '?') }
        .replace(" — ", " ")
        .let { if (it.isNotEmpty()) "$it." else "" }

    return EngineStoppedAnnouncement(
        bubbleText = bubbleLines.joinToString("\n"),
        speechText = speechText,
        alertLevel = if (cleanPhoneText != null) {
            ExternalBubbleAlertLevel.WARNING
        } else {
            ExternalBubbleAlertLevel.NONE
        },
        autoHideMs = if (cleanTripLines.isNotEmpty()) {
            tripSummaryAutoHideMs
        } else {
            phoneOnlyAutoHideMs
        },
    )
}

private enum class PendingSpeechCategory {
    SYSTEM_WARNING,
    SPEED_LIMIT_CHANGE,
    SPEED_LIMIT_EXCEED,
    TRIP_END_SUMMARY,
}

private data class PendingSpeech(
    val text: String,
    val category: PendingSpeechCategory,
    val speedLimitKmh: Int? = null,
    val alertLevel: ExternalBubbleAlertLevel = ExternalBubbleAlertLevel.NONE,
)

private data class SystemAlertsSnapshot(
    val alerts: List<LauncherVehicleAlert>,
    val srrFault: Boolean,
    val accFault: Boolean,
    val lowPressureCorners: List<Int>,
    val lowTempCorners: List<Int>,
    val speedKmh: Float?,
)

private data class SpeedLimitSnapshot(
    val effectiveLimitKmh: Int?,
    val speedKmh: Float?,
)

/**
 * Monitors the same warning/error sources displayed in `LauncherVehicleStatusDialog`
 * plus speed limit sources (navigation widget and ADAS/TSR camera signs), and announces
 * them via [AssistantTtsEngine] when enabled in Assistant -> Notifications.
 */
internal object AssistantSystemAlertsCoordinator {
    private const val TAG = "AssistantAlertsCoord"
    private const val BATCH_DEBOUNCE_MS = 350L
    private const val BUSY_RETRY_DELAY_MS = 1_500L
    private const val NOTIFICATION_BUBBLE_AUTO_HIDE_MS = 5_000
    private const val TRIP_END_SUMMARY_BUBBLE_AUTO_HIDE_MS = 12_000
    private const val TRIP_END_SUMMARY_COOLDOWN_MS = 10_000L
    private const val FORGOTTEN_PHONE_COOLDOWN_MS = 10_000L
    private const val WPC_SIGNAL_SOURCE = "assistant_forgotten_phone_wpc"
    private const val NOTIFICATION_BUBBLE_OWNER = "vad.dashing.tbox.assistant.notification"
    private const val MAX_QUEUED_PHRASES = 8

    private val started = AtomicBoolean(false)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val tracker = SystemAlertAnnouncementTracker()
    private val speedLimitTracker = SpeedLimitAnnouncementTracker()

    @Volatile
    private var lastTripEndAnnouncedElapsedMs: Long = 0L

    @Volatile
    private var lastForgottenPhoneAnnouncedElapsedMs: Long = 0L

    private val pendingQueue = ArrayDeque<PendingSpeech>()
    private var flushJob: Job? = null

    fun start(context: Context) {
        val appContext = context.applicationContext
        if (!started.compareAndSet(false, true)) return

        val speedFlow = combine(
            CanDataRepository.carSpeedAccurate,
            CanDataRepository.carSpeed,
            UniversalCanRepository.carSpeedState,
        ) { accurate, regular, universal ->
            accurate ?: regular ?: universal
        }

        scope.launch {
            val baseAlertsFlow = combine(
                LauncherVehicleAlertsRepository.state,
                LauncherAdasRepository.state,
                LauncherTireRepository.state,
                CanDataRepository.wheelsPressure,
                CanDataRepository.wheelsTemperature,
            ) { alertsState, adasState, tiresState, wheelsPressure, wheelsTemperature ->
                val threshold = LauncherAppConfigStore.tirePressureLowThreshold(appContext)
                val allowLowTemp = LauncherAppConfigStore.tireLowTempAlertEnabled(appContext)
                val effectiveTires = mergeTireStateWithCanData(tiresState, wheelsPressure, wheelsTemperature)
                val simShowAll = LauncherDevVehicleState.showAllIndicators
                val alerts = if (simShowAll) {
                    alertsState.alerts
                } else {
                    alertsState.alerts.filterNot { it.id.isBodyOpenAlert }
                }
                val adas = LauncherDevVehicleState.adasStateOrNull() ?: adasState
                val corners = listOf(
                    effectiveTires.fl,
                    effectiveTires.fr,
                    effectiveTires.rl,
                    effectiveTires.rr,
                )
                val lowPressure = corners.mapIndexedNotNull { idx, wheel ->
                    if (wheel.isLowPressure(threshold)) idx else null
                }
                val lowTemp = if (allowLowTemp) {
                    corners.mapIndexedNotNull { idx, wheel ->
                        if (wheel.isLowTemperature()) idx else null
                    }
                } else {
                    emptyList()
                }
                SystemAlertsSnapshot(
                    alerts = alerts,
                    srrFault = adas.srrSystem == LauncherSrrSystemState.Fault,
                    accFault = adas.accMode == LauncherAdasAccMode.Fault,
                    lowPressureCorners = lowPressure,
                    lowTempCorners = lowTemp,
                    speedKmh = null,
                )
            }

            combine(baseAlertsFlow, speedFlow) { snapshot, speedKmh ->
                snapshot.copy(speedKmh = speedKmh)
            }.collect { snapshot ->
                handleSnapshot(appContext, snapshot)
            }
        }

        scope.launch {
            combine(
                YandexNavRepository.state,
                YandexNavWindowTracker.isWindowOpen,
                LauncherAdasRepository.state,
                speedFlow,
            ) { navState, isYandexOpen, adasState, speedKmh ->
                val adas = LauncherDevVehicleState.adasStateOrNull() ?: adasState
                val cameraLimit = adas.speedLimitKmh ?: adas.tsr.speedLimitKmh.takeIf { adas.tsr.valid }
                val effectiveLimit = resolveEffectiveSpeedLimitForAnnouncement(
                    isYandexWindowOpen = isYandexOpen,
                    yandexRawSpeedLimit = navState.speedLimit,
                    cameraSpeedLimitKmh = cameraLimit,
                )
                SpeedLimitSnapshot(
                    effectiveLimitKmh = effectiveLimit,
                    speedKmh = speedKmh,
                )
            }.collect { snapshot ->
                handleSpeedLimitSnapshot(appContext, snapshot)
            }
        }
        scope.launch {
            UniversalCanRepository.mode.collect {
                syncWpcSubscription(appContext)
            }
        }
        Log.i(TAG, "AssistantSystemAlertsCoordinator started")
    }

    fun syncWpcSubscription(context: Context) {
        val appContext = context.applicationContext
        val shouldWatch = AssistantConfig.shouldAnnounceForgottenPhone(appContext) &&
            UniversalCanRepository.mode.value == HeadUnitCanMode.Android9MbCan
        if (shouldWatch) {
            scope.launch {
                UniversalCanRepository.setSourceSignals(
                    WPC_SIGNAL_SOURCE,
                    setOf(MbCanSignal.WirelessChargingStatus),
                )
                UniversalCanRepository.refreshSignalsNow(listOf(MbCanSignal.WirelessChargingStatus))
            }
        } else {
            UniversalCanRepository.enqueueClearSource(WPC_SIGNAL_SOURCE)
        }
    }

    fun onEngineStopped(context: Context) {
        val appContext = context.applicationContext
        val nowElapsed = SystemClock.elapsedRealtime()
        val phoneCooldownPassed = lastForgottenPhoneAnnouncedElapsedMs == 0L ||
            (nowElapsed - lastForgottenPhoneAnnouncedElapsedMs) >= FORGOTTEN_PHONE_COOLDOWN_MS
        val tripCooldownPassed = lastTripEndAnnouncedElapsedMs == 0L ||
            (nowElapsed - lastTripEndAnnouncedElapsedMs) >= TRIP_END_SUMMARY_COOLDOWN_MS

        val wantPhone = AssistantConfig.shouldAnnounceForgottenPhone(appContext) &&
            phoneCooldownPassed &&
            isPhoneOnWirelessCharger(UniversalCanRepository.wpcStatus.value)
        val wantTrip = AssistantConfig.shouldAnnounceTripEndSummary(appContext) &&
            tripCooldownPassed
        if (!wantPhone && !wantTrip) return

        scope.launch {
            val includePhone = wantPhone && AssistantConfig.shouldAnnounceForgottenPhone(appContext)
            val phoneText = if (includePhone) {
                appContext.getString(R.string.assistant_notifications_forgotten_phone_speech)
            } else {
                null
            }
            val tripLines = if (wantTrip && AssistantConfig.shouldAnnounceTripEndSummary(appContext)) {
                val snapshot = captureTripEndSummarySnapshot(appContext)
                if (snapshot.distanceKm != null || snapshot.durationSec != null) {
                    val hourOfDay = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
                    formatTripEndSummaryLines(appContext, snapshot, hourOfDay)
                } else {
                    emptyList()
                }
            } else {
                emptyList()
            }
            if (phoneText == null && tripLines.isEmpty()) return@launch
            val announcedAt = SystemClock.elapsedRealtime()
            if (phoneText != null) {
                lastForgottenPhoneAnnouncedElapsedMs = announcedAt
            }
            if (tripLines.isNotEmpty()) {
                lastTripEndAnnouncedElapsedMs = announcedAt
            }
            showAndSpeakEngineStoppedAnnouncement(
                context = appContext,
                forgottenPhoneText = phoneText,
                tripSummaryLines = tripLines,
            )
        }
    }

    private fun captureTripEndSummarySnapshot(context: Context): TripEndSummarySnapshot {
        val tbmRepo = runCatching { TbmRepositoryProvider.get(context) }.getOrNull()
        return resolveTripEndSummarySnapshot(
            tbmDistanceKm = tbmRepo?.activeTripDistanceKm?.value,
            tbmDurationSec = tbmRepo?.activeTripDurationSeconds?.value,
            tbmAvgFuelL100km = tbmRepo?.activeTripAvgFuelL100km?.value,
            overallAvgFuelL100km = CanDataRepository.averageFuelConsumption.value,
            localReport = CanDataRepository.tripReportData.value,
            fuelPriceRub = LauncherAppConfigStore.fuelPriceRub(context),
            outsideTempC = CanDataRepository.outsideTemperature.value,
        )
    }

    private fun formatTripEndSummaryLines(
        context: Context,
        snapshot: TripEndSummarySnapshot,
        hourOfDay: Int,
    ): List<String> = buildList {
        snapshot.distanceKm?.let { km ->
            add(
                context.getString(
                    R.string.assistant_notifications_trip_end_distance,
                    formatTripEndDecimal(km),
                ),
            )
        }
        snapshot.fuelUsedLiters?.let { liters ->
            val litersText = formatTripEndDecimal(liters)
            val costRub = snapshot.fuelCostRub?.roundToInt()?.takeIf { it > 0 }
            if (costRub != null) {
                add(
                    context.getString(
                        R.string.assistant_notifications_trip_end_fuel_with_cost,
                        litersText,
                        costRub,
                    ),
                )
            } else {
                add(
                    context.getString(
                        R.string.assistant_notifications_trip_end_fuel_only,
                        litersText,
                    ),
                )
            }
        }
        snapshot.durationSec?.takeIf { it > 0L }?.let { sec ->
            val h = sec / 3600L
            val m = (sec % 3600L) / 60L
            val durText = when {
                h > 0L -> context.getString(R.string.assistant_notifications_trip_end_duration_h_m, h, m)
                m > 0L -> context.getString(R.string.assistant_notifications_trip_end_duration_m, m)
                else -> context.getString(R.string.assistant_notifications_trip_end_duration_s, sec)
            }
            add(context.getString(R.string.assistant_notifications_trip_end_duration, durText))
        }
        snapshot.avgSpeedKmh?.takeIf { it > 0f }?.let { speed ->
            add(
                context.getString(
                    R.string.assistant_notifications_trip_end_avg_speed,
                    speed.roundToInt(),
                ),
            )
        }
        snapshot.outsideTempC?.let { temp ->
            add(
                context.getString(
                    R.string.assistant_notifications_trip_end_outside_temp,
                    formatTripEndTemp(temp),
                ),
            )
        }
        val wishRes = when (resolveTripEndTimeOfDay(hourOfDay)) {
            TripEndTimeOfDay.MORNING -> R.string.assistant_notifications_trip_end_wish_morning
            TripEndTimeOfDay.AFTERNOON -> R.string.assistant_notifications_trip_end_wish_afternoon
            TripEndTimeOfDay.EVENING -> R.string.assistant_notifications_trip_end_wish_evening
            TripEndTimeOfDay.NIGHT -> R.string.assistant_notifications_trip_end_wish_night
        }
        add(context.getString(wishRes))
    }

    private fun showAndSpeakEngineStoppedAnnouncement(
        context: Context,
        forgottenPhoneText: String?,
        tripSummaryLines: List<String>,
    ) {
        val activePhoneText = forgottenPhoneText?.takeIf {
            AssistantConfig.shouldAnnounceForgottenPhone(context)
        }
        val activeTripLines = if (AssistantConfig.shouldAnnounceTripEndSummary(context)) {
            tripSummaryLines
        } else {
            emptyList()
        }
        val announcement = buildEngineStoppedAnnouncement(
            forgottenPhoneText = activePhoneText,
            tripSummaryLines = activeTripLines,
            phoneOnlyAutoHideMs = NOTIFICATION_BUBBLE_AUTO_HIDE_MS,
            tripSummaryAutoHideMs = TRIP_END_SUMMARY_BUBBLE_AUTO_HIDE_MS,
        ) ?: return

        val assistantBusy = AssistantOrchestrator.state.value.isBusy
        val ttsState = AssistantTtsEngine.state.value
        if (assistantBusy || ttsState.isPlaying || ttsState.isSynthesizing || ttsState.isLoading) {
            scope.launch {
                delay(BUSY_RETRY_DELAY_MS)
                showAndSpeakEngineStoppedAnnouncement(context, activePhoneText, activeTripLines)
            }
            return
        }
        AssistantStatusOverlayWindow.showExternal(
            context = context,
            ownerPackage = NOTIFICATION_BUBBLE_OWNER,
            stage = AssistantStage.RESULT,
            text = announcement.bubbleText,
            transcript = "",
            autoHideMs = announcement.autoHideMs,
            alertLevel = announcement.alertLevel,
        )
        val job = AssistantTtsEngine.speakAsync(
            context = context,
            text = announcement.speechText,
            duckAudio = true,
            ignoreTtsSetting = true,
        )
        if (job != null) {
            DclLogRecorder.log("Assistant", "Engine stopped announcement: ${announcement.speechText}")
        } else {
            DclLogRecorder.log(
                "Assistant",
                "Engine stopped TTS skipped (engine unavailable): ${announcement.speechText}",
            )
        }
    }

    private fun handleSpeedLimitSnapshot(context: Context, snapshot: SpeedLimitSnapshot) {
        val onChangeEnabled = AssistantConfig.shouldAnnounceSpeedLimitChange(context)
        val onExceedEnabled = AssistantConfig.shouldAnnounceSpeedLimitExceed(context)
        val offsetKmh = AssistantConfig.getSpeedLimitExceedOffsetKmh(context)
        val events = speedLimitTracker.evaluate(
            limitKmh = snapshot.effectiveLimitKmh,
            speedKmh = snapshot.speedKmh,
            onChangeEnabled = onChangeEnabled,
            onExceedEnabled = onExceedEnabled,
            offsetKmh = offsetKmh,
        )
        if (events.isEmpty()) return

        val hasLimitChanged = events.any { it is SpeedLimitAnnouncementEvent.LimitChanged }
        for (event in events) {
            val item = when (event) {
                is SpeedLimitAnnouncementEvent.LimitChanged -> PendingSpeech(
                    text = context.getString(
                        R.string.assistant_notifications_speed_limit_changed_speech,
                        event.limitKmh,
                    ),
                    category = PendingSpeechCategory.SPEED_LIMIT_CHANGE,
                    speedLimitKmh = event.limitKmh,
                    alertLevel = ExternalBubbleAlertLevel.NONE,
                )
                is SpeedLimitAnnouncementEvent.SpeedExceeded -> PendingSpeech(
                    text = if (hasLimitChanged) {
                        context.getString(R.string.assistant_notifications_speed_limit_exceeded_short_speech)
                    } else {
                        context.getString(
                            R.string.assistant_notifications_speed_limit_exceeded_speech,
                            event.limitKmh,
                        )
                    },
                    category = PendingSpeechCategory.SPEED_LIMIT_EXCEED,
                    speedLimitKmh = event.limitKmh,
                    alertLevel = ExternalBubbleAlertLevel.ERROR,
                )
            }
            enqueueSpeech(item)
        }
        scheduleFlush(context, BATCH_DEBOUNCE_MS)
    }

    private fun handleSnapshot(context: Context, snapshot: SystemAlertsSnapshot) {
        val enabled = AssistantConfig.shouldAnnounceSystemWarnings(context)
        val items = buildAnnouncementItems(context, snapshot)
        val toSpeak = tracker.evaluate(
            items = items,
            speedKmh = snapshot.speedKmh,
            announcementsEnabled = enabled,
        )
        if (toSpeak.isEmpty()) return

        for (item in toSpeak) {
            val alertLevel = when (item.severity) {
                LauncherAlertSeverity.Critical -> ExternalBubbleAlertLevel.ERROR
                LauncherAlertSeverity.Warning -> ExternalBubbleAlertLevel.WARNING
            }
            enqueueSpeech(
                PendingSpeech(
                    text = item.message,
                    category = PendingSpeechCategory.SYSTEM_WARNING,
                    alertLevel = alertLevel,
                ),
            )
        }
        scheduleFlush(context, BATCH_DEBOUNCE_MS)
    }

    private fun enqueueSpeech(item: PendingSpeech) {
        if (pendingQueue.size >= MAX_QUEUED_PHRASES) {
            pendingQueue.removeFirst()
        }
        if (pendingQueue.none { it.text == item.text }) {
            pendingQueue.addLast(item)
        }
    }

    private fun buildAnnouncementItems(
        context: Context,
        snapshot: SystemAlertsSnapshot,
    ): List<SystemAlertAnnouncementItem> {
        val cornerRes = intArrayOf(
            R.string.launcher_vehicle_status_tire_fl,
            R.string.launcher_vehicle_status_tire_fr,
            R.string.launcher_vehicle_status_tire_rl,
            R.string.launcher_vehicle_status_tire_rr,
        )
        return buildList {
            for (alert in snapshot.alerts) {
                // Skip generic tire alerts when per-corner warnings are available to avoid speaking twice.
                if (alert.id == LauncherAlertId.TirePressure && snapshot.lowPressureCorners.isNotEmpty()) {
                    continue
                }
                if (alert.id == LauncherAlertId.TireTemperature && snapshot.lowTempCorners.isNotEmpty()) {
                    continue
                }
                val raw = context.getString(alert.id.detailDescriptionRes)
                add(
                    SystemAlertAnnouncementItem(
                        key = "alert:${alert.id.name}",
                        message = firstSentenceForSpeech(raw),
                        isSeatBelt = alert.id.isSeatBeltAlert,
                        severity = alert.severity,
                    ),
                )
            }
            for (idx in snapshot.lowPressureCorners) {
                val cornerName = context.getString(cornerRes[idx])
                add(
                    SystemAlertAnnouncementItem(
                        key = "tire_low_pressure:$idx",
                        message = context.getString(
                            R.string.launcher_vehicle_status_tire_low_pressure_title,
                            cornerName,
                        ),
                        severity = LauncherAlertSeverity.Critical,
                    ),
                )
            }
            for (idx in snapshot.lowTempCorners) {
                val cornerName = context.getString(cornerRes[idx])
                add(
                    SystemAlertAnnouncementItem(
                        key = "tire_low_temp:$idx",
                        message = context.getString(
                            R.string.launcher_vehicle_status_tire_low_temp_title,
                            cornerName,
                        ),
                        severity = LauncherAlertSeverity.Warning,
                    ),
                )
            }
            if (snapshot.srrFault) {
                add(
                    SystemAlertAnnouncementItem(
                        key = "srr_fault",
                        message = context.getString(R.string.launcher_vehicle_status_srr_fault_title),
                        severity = LauncherAlertSeverity.Critical,
                    ),
                )
            }
            if (snapshot.accFault) {
                add(
                    SystemAlertAnnouncementItem(
                        key = "acc_fault",
                        message = context.getString(R.string.launcher_vehicle_status_radar_fault_title),
                        severity = LauncherAlertSeverity.Warning,
                    ),
                )
            }
        }
    }

    private fun scheduleFlush(context: Context, delayMs: Long) {
        flushJob?.cancel()
        flushJob = scope.launch {
            delay(delayMs)
            flushQueue(context)
        }
    }

    private fun isSpeechAllowed(context: Context, category: PendingSpeechCategory): Boolean =
        when (category) {
            PendingSpeechCategory.SYSTEM_WARNING -> AssistantConfig.shouldAnnounceSystemWarnings(context)
            PendingSpeechCategory.SPEED_LIMIT_CHANGE -> AssistantConfig.shouldAnnounceSpeedLimitChange(context)
            PendingSpeechCategory.SPEED_LIMIT_EXCEED -> AssistantConfig.shouldAnnounceSpeedLimitExceed(context)
            PendingSpeechCategory.TRIP_END_SUMMARY -> AssistantConfig.shouldAnnounceTripEndSummary(context)
        }

    private fun flushQueue(context: Context) {
        if (pendingQueue.isEmpty()) return
        val allowedItems = pendingQueue.filter { isSpeechAllowed(context, it.category) }
        if (allowedItems.isEmpty()) {
            pendingQueue.clear()
            return
        }
        val assistantBusy = AssistantOrchestrator.state.value.isBusy
        val ttsState = AssistantTtsEngine.state.value
        if (assistantBusy || ttsState.isPlaying || ttsState.isSynthesizing || ttsState.isLoading) {
            scheduleFlush(context, BUSY_RETRY_DELAY_MS)
            return
        }
        val phrase = allowedItems.joinToString(separator = ". ") {
            it.text.trim().trimEnd('.', '!', '?')
        }.let { if (it.isNotEmpty()) "$it." else "" }
        val bubbleSpeedLimit = allowedItems.lastOrNull { it.speedLimitKmh != null }?.speedLimitKmh
        val bubbleSpeedLimitWarning = allowedItems.any {
            it.category == PendingSpeechCategory.SPEED_LIMIT_EXCEED
        }
        val bubbleAlertLevel = when {
            allowedItems.any { it.alertLevel == ExternalBubbleAlertLevel.ERROR } ->
                ExternalBubbleAlertLevel.ERROR
            allowedItems.any { it.alertLevel == ExternalBubbleAlertLevel.WARNING } ->
                ExternalBubbleAlertLevel.WARNING
            else -> ExternalBubbleAlertLevel.NONE
        }
        pendingQueue.clear()
        if (phrase.isEmpty()) return

        AssistantStatusOverlayWindow.showExternal(
            context = context,
            ownerPackage = NOTIFICATION_BUBBLE_OWNER,
            stage = when (bubbleAlertLevel) {
                ExternalBubbleAlertLevel.ERROR -> AssistantStage.ERROR
                ExternalBubbleAlertLevel.WARNING,
                ExternalBubbleAlertLevel.NONE,
                -> AssistantStage.RESULT
            },
            text = phrase,
            transcript = "",
            autoHideMs = NOTIFICATION_BUBBLE_AUTO_HIDE_MS,
            speedLimitKmh = bubbleSpeedLimit,
            speedLimitWarning = bubbleSpeedLimitWarning,
            alertLevel = bubbleAlertLevel,
        )

        val job = AssistantTtsEngine.speakAsync(
            context = context,
            text = phrase,
            duckAudio = true,
            ignoreTtsSetting = true,
        )
        if (job != null) {
            DclLogRecorder.log("Assistant", "Notification announced: $phrase")
        } else {
            DclLogRecorder.log("Assistant", "Notification TTS skipped (engine unavailable): $phrase")
        }
    }
}
