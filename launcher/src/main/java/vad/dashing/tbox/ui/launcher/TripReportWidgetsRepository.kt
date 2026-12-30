package vad.dashing.tbox.ui.launcher

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import java.io.File
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import vad.dashing.tbox.CanDataRepository
import vad.dashing.tbox.trip.TripReportData
import vad.dashing.tbox.trip.TripStatsSnapshot
import vad.dashing.tbox.trip.TripStatsTracker

internal data class TripFuelContext(
    val overallConsumedFuelLiters: Float = 0f,
    val overallIdleFuelLiters: Double = 0.0,
    val ignoreIdleFuel: Boolean = false,
    val overallAvgFuelL100km: Float? = null,
    val fuelPriceRub: Float = 0f,
    val odometerKm: UInt? = null,
)

internal data class TripSeedSnapshot(
    val trackerSnapshot: TripStatsSnapshot,
    val accumulatedDistanceKm: Float,
    val fuelContext: TripFuelContext,
)

/**
 * Holds independent trip statistics and auto-reset state for each `trip_report` custom widget.
 *
 * Each widget instance has its own [TripStatsTracker], accumulated distance, reset mode
 * ([TripReportResetMode]), last reset calendar period key, and kernel boot id marker.
 *
 * Auto-reset runs only at startup/boot (or when valid system time arrives after boot), never on
 * a midnight timer, so an overnight trip in progress is never wiped.
 */
internal object TripReportWidgetsRepository {
    private const val TAG = "TripReportWidgets"
    private const val PREFS_NAME = "tbox_trip_report_widgets"
    private const val KEY_STATES_JSON = "states_json"
    private const val SAVE_MIN_INTERVAL_MS = 15_000L

    private class WidgetTripState(
        val widgetId: String,
        var mode: TripReportResetMode,
        val tracker: TripStatsTracker,
        var accumulatedDistanceKm: Float,
        var lastPeriodKey: String?,
        var lastCheckedBootId: String,
        val reportFlow: MutableStateFlow<TripReportData>,
    )

    private val lock = Any()
    private val states = linkedMapOf<String, WidgetTripState>()

    @Volatile
    private var isLoaded = false

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var timeReceiverRegistered = false

    private var lastSaveElapsedMs: Long = 0L

    fun start(context: Context) {
        val ctx = context.applicationContext
        appContext = ctx
        registerTimeChangedReceiver(ctx)

        val widgets = LauncherCustomWidgetStore.loadWidgets(ctx)
        val seed = CanDataRepository.currentTripSeed()
        val isTripActive = isTripActiveNow()
        val nowWallMs = System.currentTimeMillis()
        val bootId = currentBootId()

        synchronized(lock) {
            ensureLoadedLocked(ctx)
            syncWidgetsLocked(
                widgets = widgets,
                seed = seed,
                nowWallMs = nowWallMs,
                bootId = bootId,
            )
            evaluateAutoResetsLocked(
                fuelContext = seed.fuelContext,
                nowWallMs = nowWallMs,
                bootId = bootId,
                isTripActive = isTripActive,
                engineRunning = CanDataRepository.isEngineRunning(),
            )
            saveLocked(ctx, immediate = true)
        }
    }

    fun reportFlow(context: Context, widgetId: String): StateFlow<TripReportData> {
        val ctx = context.applicationContext
        appContext = ctx
        synchronized(lock) {
            ensureLoadedLocked(ctx)
            states[widgetId]?.let { return it.reportFlow.asStateFlow() }
        }
        val spec = LauncherCustomWidgetStore.getWidget(ctx, widgetId)
        val seed = CanDataRepository.currentTripSeed()
        val nowWallMs = System.currentTimeMillis()
        val bootId = currentBootId()
        synchronized(lock) {
            ensureLoadedLocked(ctx)
            states[widgetId]?.let { return it.reportFlow.asStateFlow() }
            if (spec != null && LauncherTripReportExport.isTripReportWidget(spec)) {
                val created = createSeededStateLocked(
                    widgetId = spec.id,
                    mode = spec.tripReportResetMode,
                    seed = seed,
                    nowWallMs = nowWallMs,
                    bootId = bootId,
                )
                states[spec.id] = created
                saveLocked(ctx, immediate = true)
                return created.reportFlow.asStateFlow()
            }
            return MutableStateFlow(TripReportData()).asStateFlow()
        }
    }

    /**
     * Returns the current [TripReportData] snapshot from a placed "Trip report" widget,
     * preferring [TripReportResetMode.END_OF_DAY], then [TripReportResetMode.MANUAL],
     * then [TripReportResetMode.END_OF_MONTH]. Returns null when no trip-report widget
     * is placed on the desktop or in the top shade.
     */
    fun preferredReportSnapshot(context: Context): TripReportData? {
        val ctx = context.applicationContext
        val activeWidgets = LauncherTripReportExport.activeTripReportWidgets(ctx)
        if (activeWidgets.isEmpty()) return null
        val selected = activeWidgets.minByOrNull { spec ->
            when (spec.tripReportResetMode) {
                TripReportResetMode.END_OF_DAY -> 0
                TripReportResetMode.MANUAL -> 1
                TripReportResetMode.END_OF_MONTH -> 2
            }
        } ?: return null
        return reportFlow(ctx, selected.id).value
    }

    fun initNewWidget(context: Context, spec: CustomWidgetSpec) {
        if (!LauncherTripReportExport.isTripReportWidget(spec)) return
        val ctx = context.applicationContext
        appContext = ctx
        val fuelContext = CanDataRepository.currentTripFuelContext()
        val engineRunning = CanDataRepository.isEngineRunning()
        val nowWallMs = System.currentTimeMillis()
        val bootId = currentBootId()
        synchronized(lock) {
            ensureLoadedLocked(ctx)
            val created = createFreshStateLocked(
                widgetId = spec.id,
                mode = spec.tripReportResetMode,
                fuelContext = fuelContext,
                engineRunning = engineRunning,
                nowWallMs = nowWallMs,
                bootId = bootId,
            )
            states[spec.id] = created
            saveLocked(ctx, immediate = true)
        }
    }

    fun syncWidgets(context: Context, widgets: List<CustomWidgetSpec>) {
        val ctx = context.applicationContext
        appContext = ctx
        val seed = CanDataRepository.currentTripSeed()
        val nowWallMs = System.currentTimeMillis()
        val bootId = currentBootId()
        synchronized(lock) {
            ensureLoadedLocked(ctx)
            val changed = syncWidgetsLocked(
                widgets = widgets,
                seed = seed,
                nowWallMs = nowWallMs,
                bootId = bootId,
            )
            if (changed) {
                saveLocked(ctx, immediate = true)
            }
        }
    }

    fun removeWidget(context: Context, widgetId: String) {
        val ctx = context.applicationContext
        appContext = ctx
        synchronized(lock) {
            ensureLoadedLocked(ctx)
            if (states.remove(widgetId) != null) {
                saveLocked(ctx, immediate = true)
            }
        }
    }

    fun resetWidget(context: Context, widgetId: String) {
        val ctx = context.applicationContext
        appContext = ctx
        val fuelContext = CanDataRepository.currentTripFuelContext()
        val engineRunning = CanDataRepository.isEngineRunning()
        val nowWallMs = System.currentTimeMillis()
        val bootId = currentBootId()
        synchronized(lock) {
            ensureLoadedLocked(ctx)
            val state = states[widgetId] ?: return
            resetStateLocked(
                state = state,
                fuelContext = fuelContext,
                engineRunning = engineRunning,
                nowWallMs = nowWallMs,
                bootId = bootId,
                nextPeriodKey = TripReportResetPolicy.periodKey(state.mode, nowWallMs),
            )
            saveLocked(ctx, immediate = true)
            Log.i(TAG, "Manual reset completed for widget=$widgetId mode=${state.mode}")
        }
    }

    fun onOdometerDelta(deltaKm: Float, fuelContext: TripFuelContext) {
        if (deltaKm <= 0f || !deltaKm.isFinite()) return
        val ctx = appContext ?: return
        val nowWallMs = System.currentTimeMillis()
        synchronized(lock) {
            if (!isLoaded || states.isEmpty()) return
            for (state in states.values) {
                state.accumulatedDistanceKm += deltaKm
                publishStateLocked(state, fuelContext, nowWallMs)
            }
            saveLocked(ctx, immediate = false)
        }
    }

    fun onMotionSample(
        nowElapsedMs: Long,
        isEngineRunning: Boolean,
        speedKmh: Float?,
        rpm: Float?,
        fuelContext: TripFuelContext,
    ) {
        val ctx = appContext ?: return
        val nowWallMs = System.currentTimeMillis()
        synchronized(lock) {
            if (!isLoaded || states.isEmpty()) return
            for (state in states.values) {
                state.tracker.onMotionSample(
                    nowElapsedMs = nowElapsedMs,
                    isEngineRunning = isEngineRunning,
                    speedKmh = speedKmh,
                    rpm = rpm,
                )
                publishStateLocked(state, fuelContext, nowWallMs)
            }
            saveLocked(ctx, immediate = false)
        }
    }

    fun onEngineStarted(fuelContext: TripFuelContext) {
        val ctx = appContext ?: return
        val nowWallMs = System.currentTimeMillis()
        synchronized(lock) {
            if (!isLoaded || states.isEmpty()) return
            for (state in states.values) {
                state.tracker.onEngineStarted()
                publishStateLocked(state, fuelContext, nowWallMs)
            }
            saveLocked(ctx, immediate = true)
        }
    }

    fun onEngineStopped(nowWallMs: Long, fuelContext: TripFuelContext) {
        val ctx = appContext ?: return
        synchronized(lock) {
            if (!isLoaded || states.isEmpty()) return
            for (state in states.values) {
                state.tracker.onEngineStopped(nowWallMs)
                publishStateLocked(state, fuelContext, nowWallMs)
            }
            saveLocked(ctx, immediate = true)
        }
    }

    fun onEngineTemperatureSample(tempC: Float) {
        synchronized(lock) {
            if (!isLoaded || states.isEmpty()) return
            for (state in states.values) {
                state.tracker.onEngineTemperatureSample(tempC)
            }
        }
    }

    fun onGearboxTemperatureSample(tempC: Int) {
        synchronized(lock) {
            if (!isLoaded || states.isEmpty()) return
            for (state in states.values) {
                state.tracker.onGearboxTemperatureSample(tempC)
            }
        }
    }

    fun onOutsideTemperatureSample(tempC: Float, fuelContext: TripFuelContext) {
        val nowWallMs = System.currentTimeMillis()
        synchronized(lock) {
            if (!isLoaded || states.isEmpty()) return
            for (state in states.values) {
                state.tracker.onOutsideTemperatureSample(tempC)
                publishStateLocked(state, fuelContext, nowWallMs)
            }
        }
    }

    fun onRefuel(refueledLiters: Float, fuelContext: TripFuelContext) {
        if (refueledLiters <= 0f || !refueledLiters.isFinite()) return
        val ctx = appContext ?: return
        val nowWallMs = System.currentTimeMillis()
        synchronized(lock) {
            if (!isLoaded || states.isEmpty()) return
            for (state in states.values) {
                state.tracker.onRefuel(refueledLiters)
                publishStateLocked(state, fuelContext, nowWallMs)
            }
            saveLocked(ctx, immediate = true)
        }
    }

    fun onOverallAccumulatorReset(fuelContext: TripFuelContext) {
        val ctx = appContext ?: return
        val nowWallMs = System.currentTimeMillis()
        synchronized(lock) {
            if (!isLoaded || states.isEmpty()) return
            for (state in states.values) {
                state.tracker.onOverallAccumulatorReset()
                publishStateLocked(state, fuelContext, nowWallMs)
            }
            saveLocked(ctx, immediate = true)
        }
    }

    fun refreshDurations(fuelContext: TripFuelContext) {
        val nowWallMs = System.currentTimeMillis()
        synchronized(lock) {
            if (!isLoaded || states.isEmpty()) return
            for (state in states.values) {
                publishStateLocked(state, fuelContext, nowWallMs)
            }
        }
    }

    private fun onSystemTimeChanged(context: Context) {
        val ctx = context.applicationContext
        val fuelContext = CanDataRepository.currentTripFuelContext()
        val isTripActive = isTripActiveNow()
        val engineRunning = CanDataRepository.isEngineRunning()
        val nowWallMs = System.currentTimeMillis()
        val bootId = currentBootId()
        synchronized(lock) {
            if (!isLoaded || states.isEmpty()) return
            val changed = evaluateAutoResetsLocked(
                fuelContext = fuelContext,
                nowWallMs = nowWallMs,
                bootId = bootId,
                isTripActive = isTripActive,
                engineRunning = engineRunning,
            )
            if (changed) {
                saveLocked(ctx, immediate = true)
            }
        }
    }

    private fun registerTimeChangedReceiver(context: Context) {
        if (timeReceiverRegistered) return
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                if (ctx != null) {
                    onSystemTimeChanged(ctx)
                }
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction("android.intent.action.TIME_SET")
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        }
        runCatching {
            ContextCompat.registerReceiver(
                context,
                receiver,
                filter,
                ContextCompat.RECEIVER_EXPORTED,
            )
            timeReceiverRegistered = true
        }.onFailure { err ->
            Log.w(TAG, "Failed to register time change receiver: ${err.message}", err)
        }
    }

    private fun isTripActiveNow(): Boolean =
        CanDataRepository.isEngineRunning() || !CanDataRepository.isVehicleStationary()

    private fun syncWidgetsLocked(
        widgets: List<CustomWidgetSpec>,
        seed: TripSeedSnapshot,
        nowWallMs: Long,
        bootId: String,
    ): Boolean {
        val tripWidgets = widgets.filter { LauncherTripReportExport.isTripReportWidget(it) }
        val activeIds = tripWidgets.map { it.id }.toSet()
        var changed = false

        val iterator = states.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            if (entry.key !in activeIds) {
                iterator.remove()
                changed = true
            }
        }

        for (spec in tripWidgets) {
            val existing = states[spec.id]
            if (existing == null) {
                states[spec.id] = createSeededStateLocked(
                    widgetId = spec.id,
                    mode = spec.tripReportResetMode,
                    seed = seed,
                    nowWallMs = nowWallMs,
                    bootId = bootId,
                )
                changed = true
            } else if (existing.mode != spec.tripReportResetMode) {
                existing.mode = spec.tripReportResetMode
                existing.lastPeriodKey = TripReportResetPolicy.periodKey(spec.tripReportResetMode, nowWallMs)
                if (spec.tripReportResetMode == TripReportResetMode.MANUAL ||
                    TripReportResetPolicy.isValidWallTime(nowWallMs)
                ) {
                    existing.lastCheckedBootId = bootId
                }
                changed = true
            }
        }
        return changed
    }

    private fun evaluateAutoResetsLocked(
        fuelContext: TripFuelContext,
        nowWallMs: Long,
        bootId: String,
        isTripActive: Boolean,
        engineRunning: Boolean,
    ): Boolean {
        if (!TripReportResetPolicy.isValidWallTime(nowWallMs)) {
            return false
        }
        var changed = false
        for (state in states.values) {
            if (state.mode == TripReportResetMode.MANUAL) {
                if (state.lastPeriodKey != null || state.lastCheckedBootId != bootId) {
                    state.lastPeriodKey = null
                    state.lastCheckedBootId = bootId
                    changed = true
                }
                continue
            }
            val isFreshBoot = state.lastCheckedBootId != bootId
            val eval = TripReportResetPolicy.evaluate(
                mode = state.mode,
                lastPeriodKey = state.lastPeriodKey,
                nowEpochMs = nowWallMs,
                isFreshBoot = isFreshBoot,
                isTripActive = isTripActive,
            )
            when (eval.decision) {
                TripReportResetPolicy.ResetDecision.RESET -> {
                    resetStateLocked(
                        state = state,
                        fuelContext = fuelContext,
                        engineRunning = engineRunning,
                        nowWallMs = nowWallMs,
                        bootId = bootId,
                        nextPeriodKey = eval.periodKey,
                    )
                    Log.i(
                        TAG,
                        "Auto-reset widget=${state.widgetId} mode=${state.mode} period=${eval.periodKey} freshBoot=$isFreshBoot",
                    )
                    changed = true
                }
                TripReportResetPolicy.ResetDecision.INITIALIZE_BASELINE -> {
                    state.lastPeriodKey = eval.periodKey
                    state.lastCheckedBootId = bootId
                    changed = true
                }
                TripReportResetPolicy.ResetDecision.KEEP -> {
                    if (state.lastCheckedBootId != bootId) {
                        state.lastCheckedBootId = bootId
                        changed = true
                    }
                }
                TripReportResetPolicy.ResetDecision.DEFER_ACTIVE_TRIP -> {
                    Log.i(
                        TAG,
                        "Deferring auto-reset for widget=${state.widgetId} mode=${state.mode}: active trip in progress",
                    )
                }
            }
        }
        return changed
    }

    private fun createFreshStateLocked(
        widgetId: String,
        mode: TripReportResetMode,
        fuelContext: TripFuelContext,
        engineRunning: Boolean,
        nowWallMs: Long,
        bootId: String,
    ): WidgetTripState {
        val tracker = TripStatsTracker(nowWallMs)
        tracker.resetTrip(
            nowWallMs = nowWallMs,
            overallConsumedFuelLiters = fuelContext.overallConsumedFuelLiters,
            overallIdleFuelLiters = fuelContext.overallIdleFuelLiters,
            engineRunningAtReset = engineRunning,
        )
        val report = buildReportData(tracker, 0f, fuelContext, nowWallMs)
        val checkedBootId = if (mode == TripReportResetMode.MANUAL || TripReportResetPolicy.isValidWallTime(nowWallMs)) {
            bootId
        } else {
            ""
        }
        return WidgetTripState(
            widgetId = widgetId,
            mode = mode,
            tracker = tracker,
            accumulatedDistanceKm = 0f,
            lastPeriodKey = TripReportResetPolicy.periodKey(mode, nowWallMs),
            lastCheckedBootId = checkedBootId,
            reportFlow = MutableStateFlow(report),
        )
    }

    private fun createSeededStateLocked(
        widgetId: String,
        mode: TripReportResetMode,
        seed: TripSeedSnapshot,
        nowWallMs: Long,
        bootId: String,
    ): WidgetTripState {
        val tracker = TripStatsTracker(nowWallMs)
        tracker.restore(seed.trackerSnapshot, fallbackNowWallMs = nowWallMs)
        val report = buildReportData(tracker, seed.accumulatedDistanceKm, seed.fuelContext, nowWallMs)
        val checkedBootId = if (mode == TripReportResetMode.MANUAL || TripReportResetPolicy.isValidWallTime(nowWallMs)) {
            bootId
        } else {
            ""
        }
        return WidgetTripState(
            widgetId = widgetId,
            mode = mode,
            tracker = tracker,
            accumulatedDistanceKm = seed.accumulatedDistanceKm,
            lastPeriodKey = TripReportResetPolicy.periodKey(mode, nowWallMs),
            lastCheckedBootId = checkedBootId,
            reportFlow = MutableStateFlow(report),
        )
    }

    private fun resetStateLocked(
        state: WidgetTripState,
        fuelContext: TripFuelContext,
        engineRunning: Boolean,
        nowWallMs: Long,
        bootId: String,
        nextPeriodKey: String?,
    ) {
        state.accumulatedDistanceKm = 0f
        state.tracker.resetTrip(
            nowWallMs = nowWallMs,
            overallConsumedFuelLiters = fuelContext.overallConsumedFuelLiters,
            overallIdleFuelLiters = fuelContext.overallIdleFuelLiters,
            engineRunningAtReset = engineRunning,
        )
        state.lastPeriodKey = nextPeriodKey
        state.lastCheckedBootId = bootId
        publishStateLocked(state, fuelContext, nowWallMs)
    }

    private fun publishStateLocked(
        state: WidgetTripState,
        fuelContext: TripFuelContext,
        nowWallMs: Long,
    ) {
        val next = buildReportData(
            tracker = state.tracker,
            accumulatedDistanceKm = state.accumulatedDistanceKm,
            fuelContext = fuelContext,
            nowWallMs = nowWallMs,
        )
        if (state.reportFlow.value != next) {
            state.reportFlow.value = next
        }
    }

    private fun buildReportData(
        tracker: TripStatsTracker,
        accumulatedDistanceKm: Float,
        fuelContext: TripFuelContext,
        nowWallMs: Long,
    ): TripReportData {
        val movingSec = tracker.tripMovingDurationSeconds()
        val idleSec = tracker.tripIdleDurationSeconds()
        val fuelConsumed = tracker.tripFuelConsumedLiters(
            overallConsumedFuelLiters = fuelContext.overallConsumedFuelLiters,
            overallIdleFuelLiters = fuelContext.overallIdleFuelLiters,
            ignoreIdleFuel = fuelContext.ignoreIdleFuel,
            tripDistanceKm = accumulatedDistanceKm,
            overallAvgFuelL100km = fuelContext.overallAvgFuelL100km,
        )
        val averageFuel = tracker.tripAverageFuelL100km(
            overallConsumedFuelLiters = fuelContext.overallConsumedFuelLiters,
            overallIdleFuelLiters = fuelContext.overallIdleFuelLiters,
            ignoreIdleFuel = fuelContext.ignoreIdleFuel,
            tripDistanceKm = accumulatedDistanceKm,
            overallAvgFuelL100km = fuelContext.overallAvgFuelL100km,
        )
        val reportEndMs = tracker.tripEndTimeMs()
        val reportTotalSeconds = (
            (if (reportEndMs > 0L) reportEndMs else nowWallMs) - tracker.tripStartTimeMs()
            ).coerceAtLeast(0L) / 1000L
        val reportEngineRunningSeconds = tracker.tripEngineRunningDurationSeconds()
        val reportRefueledLiters = tracker.tripRefueledLiters()
        val reportRefueledCostRub = reportRefueledLiters * fuelContext.fuelPriceRub
        val odometerStartKm = fuelContext.odometerKm?.let { odometer ->
            (odometer.toFloat() - accumulatedDistanceKm).coerceAtLeast(0f).roundToInt()
        }
        return TripReportData(
            startTimeMs = tracker.tripStartTimeMs(),
            endTimeMs = reportEndMs,
            odometerStartKm = odometerStartKm,
            distanceKm = accumulatedDistanceKm,
            movingDurationSeconds = movingSec,
            idleDurationSeconds = idleSec,
            engineRunningDurationSeconds = reportEngineRunningSeconds,
            parkingDurationSeconds = (reportTotalSeconds - reportEngineRunningSeconds).coerceAtLeast(0L),
            totalDurationSeconds = reportTotalSeconds,
            engineStartCount = tracker.tripEngineStartCount(),
            maxSpeedKmh = tracker.tripMaxSpeedKmh(),
            maxEngineTempC = tracker.tripMaxEngineTemp(),
            minOutsideTempC = tracker.tripMinOutsideTempC(),
            maxOutsideTempC = tracker.tripMaxOutsideTempC(),
            movingAverageSpeedKmh = TripStatsTracker.averageSpeedKmh(accumulatedDistanceKm, movingSec),
            averageSpeedKmh = TripStatsTracker.averageSpeedKmh(accumulatedDistanceKm, reportTotalSeconds),
            fuelConsumedLiters = fuelConsumed,
            fuelConsumptionL100Km = averageFuel,
            refueledLiters = reportRefueledLiters,
            refueledCostRub = reportRefueledCostRub,
            refuelCount = tracker.tripRefuelCount(),
        )
    }

    private fun ensureLoadedLocked(context: Context) {
        if (isLoaded) return
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_STATES_JSON, null)
        if (!raw.isNullOrBlank()) {
            runCatching {
                val root = JSONObject(raw)
                val nowWallMs = System.currentTimeMillis()
                val keys = root.keys()
                while (keys.hasNext()) {
                    val widgetId = keys.next()
                    val obj = root.optJSONObject(widgetId) ?: continue
                    val mode = runCatching {
                        TripReportResetMode.valueOf(obj.optString("mode", TripReportResetMode.MANUAL.name))
                    }.getOrDefault(TripReportResetMode.MANUAL)
                    val distanceKm = obj.optDouble("distanceKm", 0.0).toFloat()
                        .takeIf { it.isFinite() && it >= 0f } ?: 0f
                    val lastPeriodKey = obj.optString("lastPeriodKey", "").takeIf { it.isNotBlank() }
                    val lastCheckedBootId = obj.optString("lastCheckedBootId", "")
                    val snapshot = decodeSnapshot(obj)
                    val tracker = TripStatsTracker(nowWallMs)
                    tracker.restore(snapshot, fallbackNowWallMs = nowWallMs)
                    val report = buildReportData(tracker, distanceKm, TripFuelContext(), nowWallMs)
                    states[widgetId] = WidgetTripState(
                        widgetId = widgetId,
                        mode = mode,
                        tracker = tracker,
                        accumulatedDistanceKm = distanceKm,
                        lastPeriodKey = lastPeriodKey,
                        lastCheckedBootId = lastCheckedBootId,
                        reportFlow = MutableStateFlow(report),
                    )
                }
            }.onFailure { err ->
                Log.w(TAG, "Failed to parse persisted trip report widgets: ${err.message}", err)
            }
        }
        isLoaded = true
    }

    private fun saveLocked(context: Context, immediate: Boolean) {
        val nowElapsed = SystemClock.elapsedRealtime()
        if (!immediate && (nowElapsed - lastSaveElapsedMs) < SAVE_MIN_INTERVAL_MS) {
            return
        }
        lastSaveElapsedMs = nowElapsed
        runCatching {
            val root = JSONObject()
            for (state in states.values) {
                root.put(state.widgetId, encodeState(state))
            }
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_STATES_JSON, root.toString())
                .apply()
        }.onFailure { err ->
            Log.w(TAG, "Failed to save persisted trip report widgets: ${err.message}", err)
        }
    }

    private fun encodeState(state: WidgetTripState): JSONObject {
        val snap = state.tracker.snapshot()
        return JSONObject()
            .put("mode", state.mode.name)
            .put("distanceKm", state.accumulatedDistanceKm.toDouble())
            .put("lastPeriodKey", state.lastPeriodKey ?: "")
            .put("lastCheckedBootId", state.lastCheckedBootId)
            .put("tripStartTimeMs", snap.tripStartTimeMs)
            .put("tripMovingDurationMs", snap.tripMovingDurationMs)
            .put("tripIdleDurationMs", snap.tripIdleDurationMs)
            .putOpt("tripMaxSpeedKmh", snap.tripMaxSpeedKmh?.toDouble())
            .putOpt("tripMaxRpm", snap.tripMaxRpm?.toDouble())
            .putOpt("tripMaxEngineTemp", snap.tripMaxEngineTemp?.toDouble())
            .putOpt("tripMaxGearboxTemp", snap.tripMaxGearboxTemp)
            .put("tripStartOverallFuelLiters", snap.tripStartOverallFuelLiters.toDouble())
            .put("tripStartOverallIdleFuelLiters", snap.tripStartOverallIdleFuelLiters)
            .put("tripEndTimeMs", snap.tripEndTimeMs)
            .put("tripEngineRunningDurationMs", snap.tripEngineRunningDurationMs)
            .put("tripEngineStartCount", snap.tripEngineStartCount)
            .putOpt("tripMinOutsideTempC", snap.tripMinOutsideTempC?.toDouble())
            .putOpt("tripMaxOutsideTempC", snap.tripMaxOutsideTempC?.toDouble())
            .put("tripRefueledLiters", snap.tripRefueledLiters.toDouble())
            .put("tripRefuelCount", snap.tripRefuelCount)
    }

    private fun decodeSnapshot(obj: JSONObject): TripStatsSnapshot = TripStatsSnapshot(
        tripStartTimeMs = obj.optLong("tripStartTimeMs", 0L),
        tripMovingDurationMs = obj.optLong("tripMovingDurationMs", 0L),
        tripIdleDurationMs = obj.optLong("tripIdleDurationMs", 0L),
        tripMaxSpeedKmh = if (obj.has("tripMaxSpeedKmh") && !obj.isNull("tripMaxSpeedKmh")) {
            obj.optDouble("tripMaxSpeedKmh").toFloat().takeIf { it.isFinite() && it >= 0f }
        } else {
            null
        },
        tripMaxRpm = if (obj.has("tripMaxRpm") && !obj.isNull("tripMaxRpm")) {
            obj.optDouble("tripMaxRpm").toFloat().takeIf { it.isFinite() && it >= 0f }
        } else {
            null
        },
        tripMaxEngineTemp = if (obj.has("tripMaxEngineTemp") && !obj.isNull("tripMaxEngineTemp")) {
            obj.optDouble("tripMaxEngineTemp").toFloat().takeIf { it.isFinite() }
        } else {
            null
        },
        tripMaxGearboxTemp = if (obj.has("tripMaxGearboxTemp") && !obj.isNull("tripMaxGearboxTemp")) {
            obj.optInt("tripMaxGearboxTemp")
        } else {
            null
        },
        tripStartOverallFuelLiters = obj.optDouble("tripStartOverallFuelLiters", 0.0).toFloat()
            .takeIf { it.isFinite() && it >= 0f } ?: 0f,
        tripStartOverallIdleFuelLiters = obj.optDouble("tripStartOverallIdleFuelLiters", 0.0)
            .takeIf { it.isFinite() && it >= 0.0 } ?: 0.0,
        tripEndTimeMs = obj.optLong("tripEndTimeMs", 0L),
        tripEngineRunningDurationMs = obj.optLong("tripEngineRunningDurationMs", 0L),
        tripEngineStartCount = obj.optInt("tripEngineStartCount", 0),
        tripMinOutsideTempC = if (obj.has("tripMinOutsideTempC") && !obj.isNull("tripMinOutsideTempC")) {
            obj.optDouble("tripMinOutsideTempC").toFloat().takeIf { it.isFinite() }
        } else {
            null
        },
        tripMaxOutsideTempC = if (obj.has("tripMaxOutsideTempC") && !obj.isNull("tripMaxOutsideTempC")) {
            obj.optDouble("tripMaxOutsideTempC").toFloat().takeIf { it.isFinite() }
        } else {
            null
        },
        tripRefueledLiters = obj.optDouble("tripRefueledLiters", 0.0).toFloat()
            .takeIf { it.isFinite() && it >= 0f } ?: 0f,
        tripRefuelCount = obj.optInt("tripRefuelCount", 0),
    )

    private fun currentBootId(): String = runCatching {
        File("/proc/sys/kernel/random/boot_id").readText().trim()
    }.getOrDefault("")
}
