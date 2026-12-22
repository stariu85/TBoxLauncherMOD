package vad.dashing.tbox.ui.launcher

import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

/**
 * Pure calendar/policy helpers for per-widget Trip Report auto-reset.
 *
 * Rules:
 * - [TripReportResetMode.MANUAL]: never auto-resets (user resets via double-tap).
 * - [TripReportResetMode.END_OF_DAY]: resets at startup/boot when the local calendar day
 *   advanced past the last recorded day. Never resets mid-trip.
 * - [TripReportResetMode.END_OF_MONTH]: resets at startup/boot when the local calendar month
 *   advanced past the last recorded month. Never resets mid-trip.
 * - Clock sanity guard ignores timestamps before [MIN_VALID_YEAR] so uncalibrated HU RTC
 *   clocks cannot trigger accidental wipes or corrupt baselines.
 */
internal object TripReportResetPolicy {
    const val MIN_VALID_YEAR = 2024

    enum class ResetDecision {
        /** Do nothing and keep the stored baseline/boot marker as-is. */
        KEEP,

        /** Clock is invalid or baseline was missing/malformed: anchor to [periodKey] without wiping. */
        INITIALIZE_BASELINE,

        /** A new day/month started and resetting is allowed: wipe widget data and anchor to [periodKey]. */
        RESET,

        /** A new day/month started, but a trip is currently active on the same boot: defer reset. */
        DEFER_ACTIVE_TRIP,
    }

    data class Evaluation(
        val decision: ResetDecision,
        val periodKey: String? = null,
    )

    private fun localDate(epochMs: Long, zoneId: ZoneId): LocalDate =
        Instant.ofEpochMilli(epochMs).atZone(zoneId).toLocalDate()

    fun isValidWallTime(epochMs: Long, zoneId: ZoneId = ZoneId.systemDefault()): Boolean {
        if (epochMs <= 0L) return false
        return runCatching {
            localDate(epochMs, zoneId).year >= MIN_VALID_YEAR
        }.getOrDefault(false)
    }

    fun periodKey(
        mode: TripReportResetMode,
        epochMs: Long,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): String? {
        if (mode == TripReportResetMode.MANUAL) return null
        if (!isValidWallTime(epochMs, zoneId)) return null
        val date = localDate(epochMs, zoneId)
        return when (mode) {
            TripReportResetMode.MANUAL -> null
            TripReportResetMode.END_OF_DAY -> date.toString()
            TripReportResetMode.END_OF_MONTH -> YearMonth.from(date).toString()
        }
    }

    fun isPeriodFormatValid(mode: TripReportResetMode, periodKey: String?): Boolean {
        if (periodKey.isNullOrBlank()) return false
        return when (mode) {
            TripReportResetMode.MANUAL -> false
            TripReportResetMode.END_OF_DAY -> runCatching { LocalDate.parse(periodKey) }.isSuccess
            TripReportResetMode.END_OF_MONTH -> runCatching { YearMonth.parse(periodKey) }.isSuccess
        }
    }

    fun isPeriodAfter(
        mode: TripReportResetMode,
        currentKey: String,
        lastKey: String,
    ): Boolean = when (mode) {
        TripReportResetMode.MANUAL -> false
        TripReportResetMode.END_OF_DAY -> runCatching {
            LocalDate.parse(currentKey).isAfter(LocalDate.parse(lastKey))
        }.getOrDefault(false)
        TripReportResetMode.END_OF_MONTH -> runCatching {
            YearMonth.parse(currentKey).isAfter(YearMonth.parse(lastKey))
        }.getOrDefault(false)
    }

    fun evaluate(
        mode: TripReportResetMode,
        lastPeriodKey: String?,
        nowEpochMs: Long,
        isFreshBoot: Boolean,
        isTripActive: Boolean,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): Evaluation {
        if (mode == TripReportResetMode.MANUAL) {
            return Evaluation(ResetDecision.KEEP, null)
        }
        val currentKey = periodKey(mode, nowEpochMs, zoneId)
            ?: return Evaluation(ResetDecision.KEEP, lastPeriodKey)
        if (!isPeriodFormatValid(mode, lastPeriodKey)) {
            return Evaluation(ResetDecision.INITIALIZE_BASELINE, currentKey)
        }
        if (!isPeriodAfter(mode, currentKey, lastPeriodKey!!)) {
            return Evaluation(ResetDecision.KEEP, lastPeriodKey)
        }
        return if (!isFreshBoot && isTripActive) {
            Evaluation(ResetDecision.DEFER_ACTIVE_TRIP, lastPeriodKey)
        } else {
            Evaluation(ResetDecision.RESET, currentKey)
        }
    }
}
