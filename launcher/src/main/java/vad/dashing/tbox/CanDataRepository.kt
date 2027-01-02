package vad.dashing.tbox

import android.content.Context
import android.os.SystemClock
import com.mengbo.mbconfig.PropManager
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import vad.dashing.tbox.trip.AverageFuelAccumulator
import vad.dashing.tbox.trip.AverageFuelSnapshot
import vad.dashing.tbox.trip.AverageFuelSource
import vad.dashing.tbox.trip.TripRepository
import vad.dashing.tbox.trip.TripReportData
import vad.dashing.tbox.trip.TripStatsSnapshot
import vad.dashing.tbox.trip.TripStatsTracker
import vad.dashing.tbox.utils.InOutTemperatureNullDebounce
import kotlin.math.roundToInt


data class Wheels(
    val wheel1: Float? = null,
    val wheel2: Float? = null,
    val wheel3: Float? = null,
    val wheel4: Float? = null,
    val wheel1LastTimeNotNull: Long? = null,
    val wheel2LastTimeNotNull: Long? = null,
    val wheel3LastTimeNotNull: Long? = null,
    val wheel4LastTimeNotNull: Long? = null,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is Wheels) return false
        return wheel1 == other.wheel1 &&
            wheel2 == other.wheel2 &&
            wheel3 == other.wheel3 &&
            wheel4 == other.wheel4
    }

    override fun hashCode(): Int {
        var result = wheel1?.hashCode() ?: 0
        result = 31 * result + (wheel2?.hashCode() ?: 0)
        result = 31 * result + (wheel3?.hashCode() ?: 0)
        result = 31 * result + (wheel4?.hashCode() ?: 0)
        return result
    }
}

data class CanFrame(
    val date: Date,
    val rawValue: ByteArray,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (javaClass != other?.javaClass) return false

        other as CanFrame

        if (date != other.date) return false
        if (!rawValue.contentEquals(other.rawValue)) return false

        return true
    }

    override fun hashCode(): Int {
        var result = date.hashCode()
        result = 31 * result + rawValue.contentHashCode()
        return result
    }
}

object CanDataRepository {
    private val _cruiseSetSpeed = MutableStateFlow<UInt?>(null)
    val cruiseSetSpeed: StateFlow<UInt?> = _cruiseSetSpeed.asStateFlow()

    private val _cruiseStatusByte = MutableStateFlow<Int?>(null)
    val cruiseStatusByte: StateFlow<Int?> = _cruiseStatusByte.asStateFlow()

    private val _ccsCruiseStatus = MutableStateFlow<Int?>(null)
    val ccsCruiseStatus: StateFlow<Int?> = _ccsCruiseStatus.asStateFlow()

    private val _wheelsSpeed = MutableStateFlow(Wheels())
    val wheelsSpeed: StateFlow<Wheels> = _wheelsSpeed.asStateFlow()

    private val _wheelsPressure = MutableStateFlow(Wheels())
    val wheelsPressure: StateFlow<Wheels> = _wheelsPressure.asStateFlow()

    private val _wheelsTemperature = MutableStateFlow(Wheels())
    val wheelsTemperature: StateFlow<Wheels> = _wheelsTemperature.asStateFlow()

    private val _climateSetTemperature1 = MutableStateFlow<Float?>(null)
    val climateSetTemperature1: StateFlow<Float?> = _climateSetTemperature1.asStateFlow()
    private val _climateSetTemperature2 = MutableStateFlow<Float?>(null)
    /** Passenger (front-right) climate setpoint, °C. */
    val climateSetTemperature2: StateFlow<Float?> = _climateSetTemperature2.asStateFlow()

    private val _engineRPM = MutableStateFlow<Float?>(null)
    val engineRPM: StateFlow<Float?> = _engineRPM.asStateFlow()

    private val _gasPedalPositionPercent = MutableStateFlow<Float?>(null)
    /** Accelerator pedal position in percent (mbCAN `MBCanVehicleGaspedStatus.fGasPedalPosition`). */
    val gasPedalPositionPercent: StateFlow<Float?> = _gasPedalPositionPercent.asStateFlow()

    private val _param5 = MutableStateFlow<Float?>(null)
    val param5: StateFlow<Float?> = _param5.asStateFlow()

    private val _param1 = MutableStateFlow<Float?>(null)
    val param1: StateFlow<Float?> = _param1.asStateFlow()

    private val _param2 = MutableStateFlow<Float?>(null)
    val param2: StateFlow<Float?> = _param2.asStateFlow()

    private val _param3 = MutableStateFlow<Float?>(null)
    val param3: StateFlow<Float?> = _param3.asStateFlow()

    private val _param4 = MutableStateFlow<Float?>(null)
    val param4: StateFlow<Float?> = _param4.asStateFlow()

    private val _steerAngle = MutableStateFlow<Float?>(null)
    val steerAngle: StateFlow<Float?> = _steerAngle.asStateFlow()

    private val _steerSpeed = MutableStateFlow<Int?>(null)
    val steerSpeed: StateFlow<Int?> = _steerSpeed.asStateFlow()

    private val _engineTemperature = MutableStateFlow<Float?>(null)
    val engineTemperature: StateFlow<Float?> = _engineTemperature.asStateFlow()

    private val _odometer = MutableStateFlow<UInt?>(null)
    val odometer: StateFlow<UInt?> = _odometer.asStateFlow()

    private val _localTripDistanceKm = MutableStateFlow<Float?>(null)
    val localTripDistanceKm: StateFlow<Float?> = _localTripDistanceKm.asStateFlow()

    private val _manualTripDistanceKm = MutableStateFlow<Float?>(null)
    val manualTripDistanceKm: StateFlow<Float?> = _manualTripDistanceKm.asStateFlow()

    private val _localTripDurationSeconds = MutableStateFlow<Long?>(null)
    val localTripDurationSeconds: StateFlow<Long?> = _localTripDurationSeconds.asStateFlow()

    private val _distanceToNextMaintenance = MutableStateFlow<UInt?>(null)
    val distanceToNextMaintenance: StateFlow<UInt?> = _distanceToNextMaintenance.asStateFlow()

    private val _distanceToFuelEmpty = MutableStateFlow<UInt?>(null)
    val distanceToFuelEmpty: StateFlow<UInt?> = _distanceToFuelEmpty.asStateFlow()

    private val _breakingForce = MutableStateFlow<UInt?>(null)
    val breakingForce: StateFlow<UInt?> = _breakingForce.asStateFlow()

    private val _carSpeed = MutableStateFlow<Float?>(null)
    val carSpeed: StateFlow<Float?> = _carSpeed.asStateFlow()

    private val _carSpeedAccurate = MutableStateFlow<Float?>(null)
    val carSpeedAccurate: StateFlow<Float?> = _carSpeedAccurate.asStateFlow()

    private val _voltage = MutableStateFlow<Float?>(null)
    val voltage: StateFlow<Float?> = _voltage.asStateFlow()

    private val _fuelLevelPercentage = MutableStateFlow<UInt?>(null)
    val fuelLevelPercentage: StateFlow<UInt?> = _fuelLevelPercentage.asStateFlow()

    private val _fuelLevelPercentageFiltered = MutableStateFlow<UInt?>(null)
    val fuelLevelPercentageFiltered: StateFlow<UInt?> = _fuelLevelPercentageFiltered.asStateFlow()

    /** Литры в баке после калибровки (см. BackgroundService и пакет fuellevelcalibration). */
    private val _fuelLevelCalibratedLiters = MutableStateFlow<Float?>(null)
    val fuelLevelCalibratedLiters: StateFlow<Float?> = _fuelLevelCalibratedLiters.asStateFlow()

    /** Литры в баке после калибровки с корректировкой по температуре (см. BackgroundService и пакет fuellevelcalibration). */
    private val _fuelLevelCalibratedLitersActual = MutableStateFlow<Float?>(null)
    val fuelLevelCalibratedLitersActual: StateFlow<Float?> = _fuelLevelCalibratedLitersActual.asStateFlow()

    /** Уверенность калибровки, 0…1 (в UI пока не показывается). */
    private val _fuelCalibrationConfidence = MutableStateFlow<Float?>(null)
    val fuelCalibrationConfidence: StateFlow<Float?> = _fuelCalibrationConfidence.asStateFlow()

    private val _currentFuelConsumption = MutableStateFlow<Float?>(null)
    val currentFuelConsumption: StateFlow<Float?> = _currentFuelConsumption.asStateFlow()

    private val _averageFuelConsumption = MutableStateFlow<Float?>(null)
    val averageFuelConsumption: StateFlow<Float?> = _averageFuelConsumption.asStateFlow()

    private val _gearBoxMode = MutableStateFlow("")
    val gearBoxMode: StateFlow<String> = _gearBoxMode.asStateFlow()

    private val _gearBoxCurrentGear = MutableStateFlow<Int?>(null)
    val gearBoxCurrentGear: StateFlow<Int?> = _gearBoxCurrentGear.asStateFlow()

    private val _gearBoxPreparedGear = MutableStateFlow<Int?>(null)
    val gearBoxPreparedGear: StateFlow<Int?> = _gearBoxPreparedGear.asStateFlow()

    private val _gearBoxChangeGear = MutableStateFlow<Boolean?>(null)
    val gearBoxChangeGear: StateFlow<Boolean?> = _gearBoxChangeGear.asStateFlow()

    private val _gearBoxOilTemperature = MutableStateFlow<Int?>(null)
    val gearBoxOilTemperature: StateFlow<Int?> = _gearBoxOilTemperature.asStateFlow()

    private val _gearBoxDriveMode = MutableStateFlow<String>("")
    val gearBoxDriveMode: StateFlow<String> = _gearBoxDriveMode.asStateFlow()

    private val _gearBoxWork = MutableStateFlow<String>("")
    val gearBoxWork: StateFlow<String> = _gearBoxWork.asStateFlow()

    private val _maxGearSeen = MutableStateFlow(0)
    val maxGearSeen: StateFlow<Int> = _maxGearSeen.asStateFlow()

    private val initialGearboxType: GearboxType =
        AppContextHolder.appContextOrNull?.let { ctx ->
            runCatching { vad.dashing.tbox.ui.launcher.LauncherAppConfigStore.gearboxType(ctx) }
                .getOrNull()
        } ?: gearboxTypeBySystemConfig()

    private val _gearboxType = MutableStateFlow(initialGearboxType)
    val gearboxType: StateFlow<GearboxType> = _gearboxType.asStateFlow()

    private val _is6DctGearbox = MutableStateFlow(initialGearboxType == GearboxType.DCT_6)
    val is6DctGearbox: StateFlow<Boolean> = _is6DctGearbox.asStateFlow()

    private val _isManualGearbox = MutableStateFlow(initialGearboxType == GearboxType.MANUAL)
    val isManualGearbox: StateFlow<Boolean> = _isManualGearbox.asStateFlow()

    private val _frontLeftSeatMode = MutableStateFlow<UInt?>(null)
    val frontLeftSeatMode: StateFlow<UInt?> = _frontLeftSeatMode.asStateFlow()

    private val _frontRightSeatMode = MutableStateFlow<UInt?>(null)
    val frontRightSeatMode: StateFlow<UInt?> = _frontRightSeatMode.asStateFlow()

    private val _outsideTemperature = MutableStateFlow<Float?>(null)
    val outsideTemperature: StateFlow<Float?> = _outsideTemperature.asStateFlow()
    private var outsideTemperatureLastTimeNotNull: Long? = null

    private val _insideTemperature = MutableStateFlow<Float?>(null)
    val insideTemperature: StateFlow<Float?> = _insideTemperature.asStateFlow()
    private var insideTemperatureLastTimeNotNull: Long? = null

    private val _outsideAirQuality = MutableStateFlow<UInt?>(null)
    val outsideAirQuality: StateFlow<UInt?> = _outsideAirQuality.asStateFlow()

    private val _insideAirQuality = MutableStateFlow<UInt?>(null)
    val insideAirQuality: StateFlow<UInt?> = _insideAirQuality.asStateFlow()

    private val _isWindowsBlocked = MutableStateFlow<Boolean?>(null)
    val isWindowsBlocked: StateFlow<Boolean?> = _isWindowsBlocked.asStateFlow()

    private val _rainSensorDetected = MutableStateFlow(false)
    val rainSensorDetected: StateFlow<Boolean> = _rainSensorDetected.asStateFlow()

    private val _canFramesStructured = MutableStateFlow<Map<String, List<CanFrame>>>(emptyMap())
    val canFramesStructured: StateFlow<Map<String, List<CanFrame>>> = _canFramesStructured.asStateFlow()

    private val _motorHoursTrip = MutableStateFlow<Float?>(null)
    val motorHoursTrip: StateFlow<Float?> = _motorHoursTrip.asStateFlow()

    private val _tripStartTimestampMs = MutableStateFlow<Long>(System.currentTimeMillis())
    val tripStartTimestampMs: StateFlow<Long> = _tripStartTimestampMs.asStateFlow()

    private val _tripMovingDurationSeconds = MutableStateFlow<Long>(0L)
    val tripMovingDurationSeconds: StateFlow<Long> = _tripMovingDurationSeconds.asStateFlow()

    private val _tripIdleDurationSeconds = MutableStateFlow<Long>(0L)
    val tripIdleDurationSeconds: StateFlow<Long> = _tripIdleDurationSeconds.asStateFlow()

    private val _tripMaxSpeedKmh = MutableStateFlow<Float?>(null)
    val tripMaxSpeedKmh: StateFlow<Float?> = _tripMaxSpeedKmh.asStateFlow()

    private val _tripAverageSpeedKmh = MutableStateFlow<Float?>(null)
    val tripAverageSpeedKmh: StateFlow<Float?> = _tripAverageSpeedKmh.asStateFlow()

    private val _tripMovingAverageSpeedKmh = MutableStateFlow<Float?>(null)
    val tripMovingAverageSpeedKmh: StateFlow<Float?> = _tripMovingAverageSpeedKmh.asStateFlow()

    private val _tripMaxRpm = MutableStateFlow<Float?>(null)
    val tripMaxRpm: StateFlow<Float?> = _tripMaxRpm.asStateFlow()

    private val _tripMaxEngineTemp = MutableStateFlow<Float?>(null)
    val tripMaxEngineTemp: StateFlow<Float?> = _tripMaxEngineTemp.asStateFlow()

    private val _tripMaxGearboxTemp = MutableStateFlow<Int?>(null)
    val tripMaxGearboxTemp: StateFlow<Int?> = _tripMaxGearboxTemp.asStateFlow()

    private val _tripFuelConsumedLiters = MutableStateFlow<Float?>(null)
    val tripFuelConsumedLiters: StateFlow<Float?> = _tripFuelConsumedLiters.asStateFlow()

    private val _tripIdleFuelConsumedLiters = MutableStateFlow<Float>(0f)
    val tripIdleFuelConsumedLiters: StateFlow<Float> = _tripIdleFuelConsumedLiters.asStateFlow()

    private val _tripAverageFuelConsumption = MutableStateFlow<Float?>(null)
    val tripAverageFuelConsumption: StateFlow<Float?> = _tripAverageFuelConsumption.asStateFlow()

    private val _tripReportData = MutableStateFlow(TripReportData())
    val tripReportData: StateFlow<TripReportData> = _tripReportData.asStateFlow()

    private val _manualTripDurationSeconds = MutableStateFlow<Long>(0L)
    val manualTripDurationSeconds: StateFlow<Long> = _manualTripDurationSeconds.asStateFlow()

    private val _manualTripAverageSpeedKmh = MutableStateFlow<Float?>(null)
    val manualTripAverageSpeedKmh: StateFlow<Float?> = _manualTripAverageSpeedKmh.asStateFlow()

    private val _manualTripMaxSpeedKmh = MutableStateFlow<Float?>(null)
    val manualTripMaxSpeedKmh: StateFlow<Float?> = _manualTripMaxSpeedKmh.asStateFlow()

    private val _manualTripFuelConsumedLiters = MutableStateFlow<Float?>(null)
    val manualTripFuelConsumedLiters: StateFlow<Float?> = _manualTripFuelConsumedLiters.asStateFlow()

    private val tripFuelLock = Any()
    private val averageFuelAccumulator = AverageFuelAccumulator()
    private val tripStatsTracker = TripStatsTracker()
    private var accumulatedTripDistanceKm: Float = 0f
    private var accumulatedManualTripDistanceKm: Float = 0f
    private var previousAvgConsumption: Float? = null
    private var tripStartTimeMs: Long = System.currentTimeMillis()
    private var lastIdleCheckMs: Long = 0L

    private const val PREFS_PERSISTENCE = "tbox_can_data_persistence"
    private const val KEY_AVG_FUEL = "saved_avg_fuel_consumption"
    private const val KEY_TRIP_DIST = "saved_local_trip_distance"
    private const val KEY_MANUAL_TRIP_DIST = "saved_manual_trip_distance"
    private const val KEY_LAST_ODO = "saved_last_odometer"
    private const val KEY_LAST_FUEL = "saved_last_fuel_liters"
    private const val KEY_FUEL_SOURCE = "saved_fuel_source"
    private const val KEY_FUEL_TANK = "saved_fuel_tank_liters"
    private const val KEY_TRIP_START_TIME = "saved_trip_start_time"
    private const val KEY_OVERALL_DIST = "saved_overall_distance_km"
    private const val KEY_OVERALL_FUEL = "saved_overall_fuel_liters"
    private const val KEY_OVERALL_IDLE_FUEL = "saved_overall_idle_fuel_liters"
    private const val KEY_TRIP_MOVING_MS = "saved_trip_moving_ms"
    private const val KEY_TRIP_IDLE_MS = "saved_trip_idle_ms"
    private const val KEY_TRIP_MAX_SPEED = "saved_trip_max_speed"
    private const val KEY_TRIP_MAX_RPM = "saved_trip_max_rpm"
    private const val KEY_TRIP_MAX_ENGINE_TEMP = "saved_trip_max_engine_temp"
    private const val KEY_TRIP_MAX_GEARBOX_TEMP = "saved_trip_max_gearbox_temp"
    private const val KEY_TRIP_START_OVERALL_FUEL = "saved_trip_start_overall_fuel"
    private const val KEY_TRIP_START_IDLE_FUEL = "saved_trip_start_idle_fuel"
    private const val KEY_MANUAL_TRIP_START_TIME = "saved_manual_trip_start_time"
    private const val KEY_MANUAL_TRIP_MOVING_MS = "saved_manual_trip_moving_ms"
    private const val KEY_MANUAL_TRIP_IDLE_MS = "saved_manual_trip_idle_ms"
    private const val KEY_MANUAL_TRIP_MAX_SPEED = "saved_manual_trip_max_speed"
    private const val KEY_MANUAL_TRIP_START_OVERALL_FUEL = "saved_manual_trip_start_overall_fuel"
    private const val KEY_MANUAL_TRIP_START_IDLE_FUEL = "saved_manual_trip_start_idle_fuel"
    private const val KEY_TRIP_END_TIME = "saved_trip_end_time"
    private const val KEY_TRIP_ENGINE_RUNNING_MS = "saved_trip_engine_running_ms"
    private const val KEY_TRIP_ENGINE_START_COUNT = "saved_trip_engine_start_count"
    private const val KEY_TRIP_MIN_OUTSIDE_TEMP = "saved_trip_min_outside_temp"
    private const val KEY_TRIP_MAX_OUTSIDE_TEMP = "saved_trip_max_outside_temp"
    private const val KEY_TRIP_REFUELED_LITERS = "saved_trip_refueled_liters"
    private const val KEY_TRIP_REFUEL_COUNT = "saved_trip_refuel_count"

    private const val MAX_CAN_FRAMES = 5
    private const val MAX_CAN_IDS = 500
    private const val MAX_FRAMES_PER_ID = 10
    private const val CAN_FRAMES_PUBLISH_MIN_INTERVAL_MS = 250L

    private val canFramesLock = Any()
    private val canFramesBuffer = LinkedHashMap<String, ArrayDeque<CanFrame>>()
    private var lastCanFramesPublishMs: Long = 0L

    @Volatile
    private var isPersistedStateLoaded = false

    private fun nowElapsedMs(): Long = try {
        SystemClock.elapsedRealtime()
    } catch (_: Throwable) {
        System.currentTimeMillis()
    }

    init {
        loadPersistedStateIfNeeded()
    }

    private fun loadPersistedStateIfNeeded() {
        if (isPersistedStateLoaded) return
        synchronized(tripFuelLock) {
            if (isPersistedStateLoaded) return
            val context = AppContextHolder.appContextOrNull ?: return
            runCatching {
                val prefs = context.getSharedPreferences(PREFS_PERSISTENCE, Context.MODE_PRIVATE)

                if (prefs.contains(KEY_AVG_FUEL)) {
                    val savedAvg = prefs.getFloat(KEY_AVG_FUEL, -1f)
                    if (savedAvg.isFinite() && savedAvg > 0f && savedAvg < 50f) {
                        previousAvgConsumption = savedAvg
                    }
                }
                if (prefs.contains(KEY_TRIP_DIST)) {
                    val savedDist = prefs.getFloat(KEY_TRIP_DIST, -1f)
                    if (savedDist >= 0f) {
                        accumulatedTripDistanceKm = savedDist
                        _localTripDistanceKm.value = savedDist
                    }
                }
                if (prefs.contains(KEY_MANUAL_TRIP_DIST)) {
                    val savedManualDist = prefs.getFloat(KEY_MANUAL_TRIP_DIST, -1f)
                    if (savedManualDist >= 0f) {
                        accumulatedManualTripDistanceKm = savedManualDist
                        _manualTripDistanceKm.value = savedManualDist
                    }
                } else {
                    _manualTripDistanceKm.value = accumulatedManualTripDistanceKm
                }
                if (prefs.contains(KEY_TRIP_START_TIME)) {
                    val savedStartTime = prefs.getLong(KEY_TRIP_START_TIME, -1L)
                    if (savedStartTime > 0L) {
                        tripStartTimeMs = savedStartTime
                    }
                } else {
                    tripStartTimeMs = System.currentTimeMillis()
                }
                val savedLastFuel = prefs.getFloat(KEY_LAST_FUEL, -1f)
                    .takeIf { it.isFinite() && it >= 0f }
                val savedTank = prefs.getFloat(KEY_FUEL_TANK, -1f)
                    .takeIf { it.isFinite() && it > 0f }
                val savedSource = prefs.getString(KEY_FUEL_SOURCE, null)?.let { name ->
                    runCatching { AverageFuelSource.valueOf(name) }.getOrNull()
                }
                val savedOdo = prefs.getLong(KEY_LAST_ODO, -1L)
                averageFuelAccumulator.restore(
                    AverageFuelSnapshot(
                        distanceKm = prefs.getFloat(KEY_OVERALL_DIST, 0f),
                        consumedLiters = prefs.getFloat(KEY_OVERALL_FUEL, 0f),
                        idleFuelLiters = prefs.getFloat(KEY_OVERALL_IDLE_FUEL, 0f).toDouble(),
                        lastFuelLiters = savedLastFuel,
                        lastFuelSource = savedSource,
                        lastTankLiters = savedTank,
                        lastOdometerKm = savedOdo.takeIf { it >= 0L }?.toUInt(),
                    )
                )
                tripStatsTracker.restore(
                    TripStatsSnapshot(
                        tripStartTimeMs = tripStartTimeMs,
                        tripMovingDurationMs = prefs.getLong(KEY_TRIP_MOVING_MS, 0L),
                        tripIdleDurationMs = prefs.getLong(KEY_TRIP_IDLE_MS, 0L),
                        tripMaxSpeedKmh = prefs.getFloat(KEY_TRIP_MAX_SPEED, -1f).takeIf { it >= 0f },
                        tripMaxRpm = prefs.getFloat(KEY_TRIP_MAX_RPM, -1f).takeIf { it >= 0f },
                        tripMaxEngineTemp = prefs.getFloat(KEY_TRIP_MAX_ENGINE_TEMP, Float.NaN).takeIf { it.isFinite() },
                        tripMaxGearboxTemp = if (prefs.contains(KEY_TRIP_MAX_GEARBOX_TEMP)) {
                            prefs.getInt(KEY_TRIP_MAX_GEARBOX_TEMP, 0)
                        } else {
                            null
                        },
                        tripStartOverallFuelLiters = prefs.getFloat(KEY_TRIP_START_OVERALL_FUEL, 0f),
                        tripStartOverallIdleFuelLiters = prefs.getFloat(KEY_TRIP_START_IDLE_FUEL, 0f).toDouble(),
                        manualTripStartTimeMs = prefs.getLong(KEY_MANUAL_TRIP_START_TIME, tripStartTimeMs),
                        manualTripMovingDurationMs = prefs.getLong(KEY_MANUAL_TRIP_MOVING_MS, 0L),
                        manualTripIdleDurationMs = prefs.getLong(KEY_MANUAL_TRIP_IDLE_MS, 0L),
                        manualTripMaxSpeedKmh = prefs.getFloat(KEY_MANUAL_TRIP_MAX_SPEED, -1f).takeIf { it >= 0f },
                        manualTripStartOverallFuelLiters = prefs.getFloat(KEY_MANUAL_TRIP_START_OVERALL_FUEL, 0f),
                        manualTripStartOverallIdleFuelLiters = prefs.getFloat(KEY_MANUAL_TRIP_START_IDLE_FUEL, 0f).toDouble(),
                        tripEndTimeMs = prefs.getLong(KEY_TRIP_END_TIME, 0L),
                        tripEngineRunningDurationMs = prefs.getLong(KEY_TRIP_ENGINE_RUNNING_MS, 0L),
                        tripEngineStartCount = prefs.getInt(KEY_TRIP_ENGINE_START_COUNT, 0),
                        tripMinOutsideTempC = prefs.getFloat(KEY_TRIP_MIN_OUTSIDE_TEMP, Float.NaN)
                            .takeIf { it.isFinite() },
                        tripMaxOutsideTempC = prefs.getFloat(KEY_TRIP_MAX_OUTSIDE_TEMP, Float.NaN)
                            .takeIf { it.isFinite() },
                        tripRefueledLiters = prefs.getFloat(KEY_TRIP_REFUELED_LITERS, 0f),
                        tripRefuelCount = prefs.getInt(KEY_TRIP_REFUEL_COUNT, 0),
                    ),
                    fallbackNowWallMs = tripStartTimeMs,
                )
                publishAverageFuelConsumptionLocked()
                updateTripDurationLocked()
                publishTripStatsLocked()
                isPersistedStateLoaded = true
            }
        }
    }

    private fun shouldIgnoreIdleFuel(): Boolean = AppContextHolder.appContextOrNull?.let {
        vad.dashing.tbox.ui.launcher.LauncherAppConfigStore.ignoreIdleFuel(it)
    } ?: false

    private fun publishAverageFuelConsumptionLocked() {
        averageFuelAccumulator.averageLitersPer100Km(shouldIgnoreIdleFuel())?.let { calculated ->
            previousAvgConsumption = calculated
        }
        _averageFuelConsumption.setIfChanged(previousAvgConsumption)
    }

    private fun publishTripStatsLocked() {
        val nowWall = System.currentTimeMillis()
        val tripDurSec = ((nowWall - tripStartTimeMs) / 1000L).coerceAtLeast(0L)
        val movingSec = tripStatsTracker.tripMovingDurationSeconds()
        val idleSec = tripStatsTracker.tripIdleDurationSeconds()
        val manualDurSec = tripStatsTracker.manualTripDurationSeconds(nowWall)
        val snapshot = averageFuelAccumulator.snapshot()
        val ignoreIdle = shouldIgnoreIdleFuel()
        val fuelConsumed = tripStatsTracker.tripFuelConsumedLiters(
            overallConsumedFuelLiters = snapshot.consumedLiters,
            overallIdleFuelLiters = snapshot.idleFuelLiters,
            ignoreIdleFuel = ignoreIdle,
            tripDistanceKm = accumulatedTripDistanceKm,
            overallAvgFuelL100km = previousAvgConsumption,
        )
        val averageFuel = tripStatsTracker.tripAverageFuelL100km(
            overallConsumedFuelLiters = snapshot.consumedLiters,
            overallIdleFuelLiters = snapshot.idleFuelLiters,
            ignoreIdleFuel = ignoreIdle,
            tripDistanceKm = accumulatedTripDistanceKm,
            overallAvgFuelL100km = previousAvgConsumption,
        )
        val reportEndMs = tripStatsTracker.tripEndTimeMs()
        val reportTotalSeconds = (
            (if (reportEndMs > 0L) reportEndMs else nowWall) -
                tripStatsTracker.tripStartTimeMs()
            ).coerceAtLeast(0L) / 1000L
        val reportEngineRunningSeconds = tripStatsTracker.tripEngineRunningDurationSeconds()
        val reportRefueledLiters = tripStatsTracker.tripRefueledLiters()
        val reportRefueledCostRub = reportRefueledLiters * (
            AppContextHolder.appContextOrNull?.let {
                vad.dashing.tbox.ui.launcher.LauncherAppConfigStore.fuelPriceRub(it)
            } ?: 0f
            )
        val odometerStartKm = _odometer.value?.let { odometer ->
            (odometer.toFloat() - accumulatedTripDistanceKm).coerceAtLeast(0f).roundToInt()
        }

        _tripStartTimestampMs.setIfChanged(tripStatsTracker.tripStartTimeMs())
        _tripMovingDurationSeconds.setIfChanged(movingSec)
        _tripIdleDurationSeconds.setIfChanged(idleSec)
        _tripMaxSpeedKmh.setIfChanged(tripStatsTracker.tripMaxSpeedKmh())
        _tripAverageSpeedKmh.setIfChanged(
            TripStatsTracker.averageSpeedKmh(accumulatedTripDistanceKm, tripDurSec),
        )
        _tripMovingAverageSpeedKmh.setIfChanged(
            TripStatsTracker.averageSpeedKmh(accumulatedTripDistanceKm, movingSec),
        )
        _tripMaxRpm.setIfChanged(tripStatsTracker.tripMaxRpm())
        _tripMaxEngineTemp.setIfChanged(tripStatsTracker.tripMaxEngineTemp())
        _tripMaxGearboxTemp.setIfChanged(tripStatsTracker.tripMaxGearboxTemp())
        _tripFuelConsumedLiters.setIfChanged(fuelConsumed)
        _tripIdleFuelConsumedLiters.setIfChanged(
            tripStatsTracker.tripIdleFuelLiters(snapshot.idleFuelLiters),
        )
        _tripAverageFuelConsumption.setIfChanged(averageFuel)
        _manualTripDurationSeconds.setIfChanged(manualDurSec)
        _manualTripAverageSpeedKmh.setIfChanged(
            TripStatsTracker.averageSpeedKmh(accumulatedManualTripDistanceKm, manualDurSec),
        )
        _manualTripMaxSpeedKmh.setIfChanged(tripStatsTracker.manualTripMaxSpeedKmh())
        _manualTripFuelConsumedLiters.setIfChanged(
            tripStatsTracker.manualTripFuelConsumedLiters(
                overallConsumedFuelLiters = snapshot.consumedLiters,
                overallIdleFuelLiters = snapshot.idleFuelLiters,
                ignoreIdleFuel = ignoreIdle,
                manualTripDistanceKm = accumulatedManualTripDistanceKm,
                overallAvgFuelL100km = previousAvgConsumption,
            ),
        )
        _tripReportData.setIfChanged(
            TripReportData(
                startTimeMs = tripStatsTracker.tripStartTimeMs(),
                endTimeMs = reportEndMs,
                odometerStartKm = odometerStartKm,
                distanceKm = accumulatedTripDistanceKm,
                movingDurationSeconds = movingSec,
                idleDurationSeconds = idleSec,
                engineRunningDurationSeconds = reportEngineRunningSeconds,
                parkingDurationSeconds = (reportTotalSeconds - reportEngineRunningSeconds)
                    .coerceAtLeast(0L),
                totalDurationSeconds = reportTotalSeconds,
                engineStartCount = tripStatsTracker.tripEngineStartCount(),
                maxSpeedKmh = tripStatsTracker.tripMaxSpeedKmh(),
                maxEngineTempC = tripStatsTracker.tripMaxEngineTemp(),
                minOutsideTempC = tripStatsTracker.tripMinOutsideTempC(),
                maxOutsideTempC = tripStatsTracker.tripMaxOutsideTempC(),
                movingAverageSpeedKmh = TripStatsTracker.averageSpeedKmh(
                    accumulatedTripDistanceKm,
                    movingSec,
                ),
                averageSpeedKmh = TripStatsTracker.averageSpeedKmh(
                    accumulatedTripDistanceKm,
                    reportTotalSeconds,
                ),
                fuelConsumedLiters = fuelConsumed,
                fuelConsumptionL100Km = averageFuel,
                refueledLiters = reportRefueledLiters,
                refueledCostRub = reportRefueledCostRub,
                refuelCount = tripStatsTracker.tripRefuelCount(),
            ),
        )
    }

    private fun buildTripFuelContextLocked(): vad.dashing.tbox.ui.launcher.TripFuelContext {
        val snapshot = averageFuelAccumulator.snapshot()
        return vad.dashing.tbox.ui.launcher.TripFuelContext(
            overallConsumedFuelLiters = snapshot.consumedLiters,
            overallIdleFuelLiters = snapshot.idleFuelLiters,
            ignoreIdleFuel = shouldIgnoreIdleFuel(),
            overallAvgFuelL100km = previousAvgConsumption,
            fuelPriceRub = AppContextHolder.appContextOrNull?.let {
                vad.dashing.tbox.ui.launcher.LauncherAppConfigStore.fuelPriceRub(it)
            } ?: 0f,
            odometerKm = _odometer.value,
        )
    }

    internal fun currentTripFuelContext(): vad.dashing.tbox.ui.launcher.TripFuelContext {
        loadPersistedStateIfNeeded()
        return synchronized(tripFuelLock) {
            buildTripFuelContextLocked()
        }
    }

    internal fun currentTripSeed(): vad.dashing.tbox.ui.launcher.TripSeedSnapshot {
        loadPersistedStateIfNeeded()
        return synchronized(tripFuelLock) {
            vad.dashing.tbox.ui.launcher.TripSeedSnapshot(
                trackerSnapshot = tripStatsTracker.snapshot(),
                accumulatedDistanceKm = accumulatedTripDistanceKm,
                fuelContext = buildTripFuelContextLocked(),
            )
        }
    }

    private var lastSavePersistedStateMs: Long = 0L
    private const val SAVE_PERSISTED_STATE_MIN_INTERVAL_MS = 15_000L

    private fun savePersistedStateLocked(immediate: Boolean = false) {
        val now = nowElapsedMs()
        if (!immediate && (now - lastSavePersistedStateMs) < SAVE_PERSISTED_STATE_MIN_INTERVAL_MS) {
            return
        }
        lastSavePersistedStateMs = now
        val context = AppContextHolder.appContextOrNull ?: return
        runCatching {
            val prefs = context.getSharedPreferences(PREFS_PERSISTENCE, Context.MODE_PRIVATE)
            val snapshot = averageFuelAccumulator.snapshot()
            val tripSnap = tripStatsTracker.snapshot()
            val editor = prefs.edit()
            previousAvgConsumption?.let { editor.putFloat(KEY_AVG_FUEL, it) } ?: editor.remove(KEY_AVG_FUEL)
            editor.putFloat(KEY_TRIP_DIST, accumulatedTripDistanceKm)
            editor.putFloat(KEY_MANUAL_TRIP_DIST, accumulatedManualTripDistanceKm)
            snapshot.lastOdometerKm?.let { editor.putLong(KEY_LAST_ODO, it.toLong()) } ?: editor.remove(KEY_LAST_ODO)
            snapshot.lastFuelLiters?.let { editor.putFloat(KEY_LAST_FUEL, it) } ?: editor.remove(KEY_LAST_FUEL)
            snapshot.lastFuelSource?.let { editor.putString(KEY_FUEL_SOURCE, it.name) } ?: editor.remove(KEY_FUEL_SOURCE)
            snapshot.lastTankLiters?.let { editor.putFloat(KEY_FUEL_TANK, it) } ?: editor.remove(KEY_FUEL_TANK)
            editor.putLong(KEY_TRIP_START_TIME, tripStartTimeMs)
            editor.putFloat(KEY_OVERALL_DIST, snapshot.distanceKm)
            editor.putFloat(KEY_OVERALL_FUEL, snapshot.consumedLiters)
            editor.putFloat(KEY_OVERALL_IDLE_FUEL, snapshot.idleFuelLiters.toFloat())
            editor.putLong(KEY_TRIP_MOVING_MS, tripSnap.tripMovingDurationMs)
            editor.putLong(KEY_TRIP_IDLE_MS, tripSnap.tripIdleDurationMs)
            tripSnap.tripMaxSpeedKmh?.let { editor.putFloat(KEY_TRIP_MAX_SPEED, it) } ?: editor.remove(KEY_TRIP_MAX_SPEED)
            tripSnap.tripMaxRpm?.let { editor.putFloat(KEY_TRIP_MAX_RPM, it) } ?: editor.remove(KEY_TRIP_MAX_RPM)
            tripSnap.tripMaxEngineTemp?.let { editor.putFloat(KEY_TRIP_MAX_ENGINE_TEMP, it) }
                ?: editor.remove(KEY_TRIP_MAX_ENGINE_TEMP)
            tripSnap.tripMaxGearboxTemp?.let { editor.putInt(KEY_TRIP_MAX_GEARBOX_TEMP, it) }
                ?: editor.remove(KEY_TRIP_MAX_GEARBOX_TEMP)
            editor.putFloat(KEY_TRIP_START_OVERALL_FUEL, tripSnap.tripStartOverallFuelLiters)
            editor.putFloat(KEY_TRIP_START_IDLE_FUEL, tripSnap.tripStartOverallIdleFuelLiters.toFloat())
            editor.putLong(KEY_MANUAL_TRIP_START_TIME, tripSnap.manualTripStartTimeMs)
            editor.putLong(KEY_MANUAL_TRIP_MOVING_MS, tripSnap.manualTripMovingDurationMs)
            editor.putLong(KEY_MANUAL_TRIP_IDLE_MS, tripSnap.manualTripIdleDurationMs)
            tripSnap.manualTripMaxSpeedKmh?.let { editor.putFloat(KEY_MANUAL_TRIP_MAX_SPEED, it) }
                ?: editor.remove(KEY_MANUAL_TRIP_MAX_SPEED)
            editor.putFloat(KEY_MANUAL_TRIP_START_OVERALL_FUEL, tripSnap.manualTripStartOverallFuelLiters)
            editor.putFloat(KEY_MANUAL_TRIP_START_IDLE_FUEL, tripSnap.manualTripStartOverallIdleFuelLiters.toFloat())
            editor.putLong(KEY_TRIP_END_TIME, tripSnap.tripEndTimeMs)
            editor.putLong(KEY_TRIP_ENGINE_RUNNING_MS, tripSnap.tripEngineRunningDurationMs)
            editor.putInt(KEY_TRIP_ENGINE_START_COUNT, tripSnap.tripEngineStartCount)
            tripSnap.tripMinOutsideTempC?.let { editor.putFloat(KEY_TRIP_MIN_OUTSIDE_TEMP, it) }
                ?: editor.remove(KEY_TRIP_MIN_OUTSIDE_TEMP)
            tripSnap.tripMaxOutsideTempC?.let { editor.putFloat(KEY_TRIP_MAX_OUTSIDE_TEMP, it) }
                ?: editor.remove(KEY_TRIP_MAX_OUTSIDE_TEMP)
            editor.putFloat(KEY_TRIP_REFUELED_LITERS, tripSnap.tripRefueledLiters)
            editor.putInt(KEY_TRIP_REFUEL_COUNT, tripSnap.tripRefuelCount)
            editor.apply()
        }
    }

    private val timeFormat: ThreadLocal<SimpleDateFormat> = ThreadLocal.withInitial {
        SimpleDateFormat("HH:mm:ss", Locale.getDefault())
    }

    private fun <T> MutableStateFlow<T>.setIfChanged(newValue: T) {
        if (value != newValue) {
            value = newValue
        }
    }

    /*fun addCanFrame(rawValue: String) {
        val timestamp = timeFormat.format(Date())
        val entry = "$timestamp;$rawValue"

        _canFramesList.update { currentData ->
            (currentData + entry).takeLast(MAX_CAN_FRAMES)
        }
        _canFrameTime.value = Date()
    }*/

    fun updateVoltage(newValue: Float) {
        _voltage.setIfChanged(newValue)
    }

    fun updateCarSpeed(newValue: Float) {
        val current = _carSpeed.value
        if (current == null || kotlin.math.abs(current - newValue) >= 1.0f || (newValue == 0f && current != 0f)) {
            _carSpeed.value = newValue
        }
        updateIdleFuelTracking()
    }

    @Volatile
    private var lastAccurateSpeedPushMs = 0L

    @Volatile
    private var lastIdleFuelTickMs = 0L

    fun updateCarSpeedAccurate(newValue: Float) {
        val current = _carSpeedAccurate.value
        val now = nowElapsedMs()
        if (newValue == current) {
            if (now - lastIdleFuelTickMs >= 500L) {
                lastIdleFuelTickMs = now
                updateIdleFuelTracking()
            }
            return
        }
        val isStopping = (newValue == 0f && (current ?: 0f) != 0f)
        val delta = if (current != null) kotlin.math.abs(current - newValue) else Float.MAX_VALUE
        if (isStopping || delta >= 1.5f || (now - lastAccurateSpeedPushMs >= 80L)) {
            lastAccurateSpeedPushMs = now
            _carSpeedAccurate.setIfChanged(newValue)
        }
        lastIdleFuelTickMs = now
        updateIdleFuelTracking()
    }

    fun updateOdometer(newValue: UInt) {
        loadPersistedStateIfNeeded()
        _odometer.setIfChanged(newValue)
        var deltaKm = 0f
        val fuelContext: vad.dashing.tbox.ui.launcher.TripFuelContext
        synchronized(tripFuelLock) {
            updateTripDurationLocked()
            deltaKm = averageFuelAccumulator.onOdometerSample(newValue, nowElapsedMs())
            if (deltaKm > 0f) {
                accumulatedTripDistanceKm += deltaKm
                accumulatedManualTripDistanceKm += deltaKm
            }
            _localTripDistanceKm.value = accumulatedTripDistanceKm
            _manualTripDistanceKm.value = accumulatedManualTripDistanceKm
            publishAverageFuelConsumptionLocked()
            fuelContext = buildTripFuelContextLocked()
            savePersistedStateLocked()
        }
        if (deltaKm > 0f) {
            vad.dashing.tbox.ui.launcher.TripReportWidgetsRepository.onOdometerDelta(deltaKm, fuelContext)
        }
    }

    private fun getTankCapacityLiters(): Float {
        val context = AppContextHolder.appContextOrNull ?: return 57.0f
        return vad.dashing.tbox.ui.launcher.LauncherAppConfigStore.fuelTankCapacityLiters(context)
    }

    private fun getEffectiveFuelPercentage(): Float? {
        return _fuelLevelPercentageFiltered.value?.toFloat()?.takeIf { it in 0f..100f }
    }

    fun resetLocalTripDistance() {
        loadPersistedStateIfNeeded()
        val engineRunningAtReset = isEngineRunning()
        synchronized(tripFuelLock) {
            accumulatedTripDistanceKm = 0f
            _localTripDistanceKm.value = 0f
            tripStartTimeMs = System.currentTimeMillis()
            val snapshot = averageFuelAccumulator.snapshot()
            tripStatsTracker.resetTrip(
                nowWallMs = tripStartTimeMs,
                overallConsumedFuelLiters = snapshot.consumedLiters,
                overallIdleFuelLiters = snapshot.idleFuelLiters,
                engineRunningAtReset = engineRunningAtReset,
            )
            updateTripDurationLocked()
            publishTripStatsLocked()
            savePersistedStateLocked(immediate = true)
        }
    }

    fun resetOverallAverageFuelConsumption() {
        loadPersistedStateIfNeeded()
        val fuelContext: vad.dashing.tbox.ui.launcher.TripFuelContext
        synchronized(tripFuelLock) {
            averageFuelAccumulator.reset()
            tripStatsTracker.onOverallAccumulatorReset()
            lastIdleCheckMs = 0L
            previousAvgConsumption = null
            _averageFuelConsumption.value = null
            recalculateLocalAverageFuelConsumptionLocked()
            publishTripStatsLocked()
            fuelContext = buildTripFuelContextLocked()
            savePersistedStateLocked(immediate = true)
        }
        vad.dashing.tbox.ui.launcher.TripReportWidgetsRepository.onOverallAccumulatorReset(fuelContext)
    }

    fun resetManualTripDistance() {
        loadPersistedStateIfNeeded()
        synchronized(tripFuelLock) {
            accumulatedManualTripDistanceKm = 0f
            _manualTripDistanceKm.value = 0f
            val snapshot = averageFuelAccumulator.snapshot()
            tripStatsTracker.resetManualTrip(
                nowWallMs = System.currentTimeMillis(),
                overallConsumedFuelLiters = snapshot.consumedLiters,
                overallIdleFuelLiters = snapshot.idleFuelLiters,
            )
            publishTripStatsLocked()
            savePersistedStateLocked(immediate = true)
        }
    }

    fun updateTripDuration() {
        val fuelContext: vad.dashing.tbox.ui.launcher.TripFuelContext
        synchronized(tripFuelLock) {
            updateTripDurationLocked()
            publishTripStatsLocked()
            fuelContext = buildTripFuelContextLocked()
        }
        vad.dashing.tbox.ui.launcher.TripReportWidgetsRepository.refreshDurations(fuelContext)
    }

    private fun updateTripDurationLocked() {
        val durationSec = ((System.currentTimeMillis() - tripStartTimeMs) / 1000L).coerceAtLeast(0L)
        _localTripDurationSeconds.value = durationSec
    }

    fun isEngineRunning(): Boolean {
        val rpm = _engineRPM.value
            ?: vad.dashing.tbox.mbcan.UniversalCanRepository.engineRpmState.value
        if (rpm != null) {
            return rpm > 300f
        }
        val currentCons = _currentFuelConsumption.value
        if (currentCons != null && currentCons > 0f) {
            return true
        }
        return false
    }

    fun isVehicleStationary(): Boolean {
        val speed = _carSpeedAccurate.value
            ?: _carSpeed.value
            ?: vad.dashing.tbox.mbcan.UniversalCanRepository.carSpeedState.value
            ?: 0f
        return speed < 1.0f
    }

    private data class MotionSampleDispatch(
        val nowElapsedMs: Long,
        val isRunning: Boolean,
        val speedKmh: Float?,
        val rpm: Float?,
        val fuelContext: vad.dashing.tbox.ui.launcher.TripFuelContext,
    )

    private fun updateIdleFuelTracking() {
        val dispatch: MotionSampleDispatch
        synchronized(tripFuelLock) {
            dispatch = updateIdleFuelTrackingLocked()
            publishTripStatsLocked()
        }
        vad.dashing.tbox.ui.launcher.TripReportWidgetsRepository.onMotionSample(
            nowElapsedMs = dispatch.nowElapsedMs,
            isEngineRunning = dispatch.isRunning,
            speedKmh = dispatch.speedKmh,
            rpm = dispatch.rpm,
            fuelContext = dispatch.fuelContext,
        )
    }

    private fun updateIdleFuelTrackingLocked(): MotionSampleDispatch {
        val now = nowElapsedMs()
        val isRunning = isEngineRunning()
        val isStationary = isVehicleStationary()
        val currentSpeed = _carSpeedAccurate.value
            ?: _carSpeed.value
            ?: vad.dashing.tbox.mbcan.UniversalCanRepository.carSpeedState.value
        val currentRpm = _engineRPM.value
            ?: vad.dashing.tbox.mbcan.UniversalCanRepository.engineRpmState.value
        tripStatsTracker.onMotionSample(
            nowElapsedMs = now,
            isEngineRunning = isRunning,
            speedKmh = currentSpeed,
            rpm = currentRpm,
        )
        if (isRunning && isStationary) {
            if (lastIdleCheckMs > 0L) {
                val deltaMs = now - lastIdleCheckMs
                if (deltaMs in 20L..5000L) {
                    val currentCons = _currentFuelConsumption.value
                    val rateLitersPerHour = if (currentCons != null && currentCons in 0.3f..5.0f) {
                        currentCons
                    } else {
                        0.8f
                    }
                    val idleFuelDelta = (rateLitersPerHour / 3_600_000.0) * deltaMs
                    averageFuelAccumulator.addIdleFuel(idleFuelDelta)
                }
            }
            lastIdleCheckMs = now
        } else {
            lastIdleCheckMs = 0L
        }
        return MotionSampleDispatch(
            nowElapsedMs = now,
            isRunning = isRunning,
            speedKmh = currentSpeed,
            rpm = currentRpm,
            fuelContext = buildTripFuelContextLocked(),
        )
    }

    private fun recalculateLocalAverageFuelConsumption() {
        loadPersistedStateIfNeeded()
        var motionDispatch: MotionSampleDispatch? = null
        var refueledLiters = 0f
        var refuelFuelContext: vad.dashing.tbox.ui.launcher.TripFuelContext? = null
        synchronized(tripFuelLock) {
            val result = recalculateLocalAverageFuelConsumptionLocked()
            motionDispatch = result.first
            refueledLiters = result.second
            refuelFuelContext = result.third
        }
        motionDispatch?.let { dispatch ->
            vad.dashing.tbox.ui.launcher.TripReportWidgetsRepository.onMotionSample(
                nowElapsedMs = dispatch.nowElapsedMs,
                isEngineRunning = dispatch.isRunning,
                speedKmh = dispatch.speedKmh,
                rpm = dispatch.rpm,
                fuelContext = dispatch.fuelContext,
            )
        }
        if (refueledLiters > 0f) {
            refuelFuelContext?.let { fuelCtx ->
                vad.dashing.tbox.ui.launcher.TripReportWidgetsRepository.onRefuel(
                    refueledLiters = refueledLiters,
                    fuelContext = fuelCtx,
                )
            }
        }
    }

    private fun recalculateLocalAverageFuelConsumptionLocked(): Triple<
        MotionSampleDispatch,
        Float,
        vad.dashing.tbox.ui.launcher.TripFuelContext?,
        > {
        val motionDispatch = updateIdleFuelTrackingLocked()
        val tankLiters = getTankCapacityLiters()
        val currentPercent = getEffectiveFuelPercentage()
        val calibratedActual = _fuelLevelCalibratedLitersActual.value
            ?.takeIf { it.isFinite() && it >= 0f }
        val calibratedStandard = _fuelLevelCalibratedLiters.value
            ?.takeIf { it.isFinite() && it >= 0f }
        val currentFuelLiters = calibratedActual
            ?: calibratedStandard
            ?: currentPercent?.let { it * (tankLiters / 100f) }
            ?: return Triple(motionDispatch, 0f, null)
        val source = when {
            calibratedActual != null -> AverageFuelSource.CalibratedActual
            calibratedStandard != null -> AverageFuelSource.CalibratedStandard
            else -> AverageFuelSource.FilteredPercent
        }
        val baselinePercent = currentPercent
            ?: (currentFuelLiters / tankLiters * 100f).coerceIn(0f, 100f)
        val refueledLiters = averageFuelAccumulator.onFuelSample(
            litersNow = currentFuelLiters,
            baselinePercentNow = baselinePercent,
            tankLiters = tankLiters,
            source = source,
        )
        var fuelContext: vad.dashing.tbox.ui.launcher.TripFuelContext? = null
        if (refueledLiters > 0f) {
            tripStatsTracker.onRefuel(refueledLiters)
            publishTripStatsLocked()
            fuelContext = buildTripFuelContextLocked()
        }
        publishAverageFuelConsumptionLocked()
        savePersistedStateLocked()
        return Triple(motionDispatch, refueledLiters, fuelContext)
    }

    fun onIgnoreIdleFuelSettingChanged() {
        recalculateLocalAverageFuelConsumption()
    }

    fun onFuelTankCapacityChanged() {
        recalculateLocalAverageFuelConsumption()
    }

    fun updateDistanceToNextMaintenance(newValue: UInt) {
        _distanceToNextMaintenance.setIfChanged(newValue)
    }

    fun updateDistanceToFuelEmpty(newValue: UInt) {
        _distanceToFuelEmpty.setIfChanged(newValue)
        vad.dashing.tbox.ui.launcher.LauncherVehicleAlertsRepository.refresh()
    }

    fun updateBreakingForce(newValue: UInt) {
        _breakingForce.setIfChanged(newValue)
    }

    fun updateFuelLevelPercentage(newValue: UInt) {
        _fuelLevelPercentage.setIfChanged(newValue)
        vad.dashing.tbox.ui.launcher.LauncherVehicleAlertsRepository.refresh()
    }

    fun updateFuelLevelPercentageFiltered(newValue: UInt) {
        _fuelLevelPercentageFiltered.setIfChanged(newValue)
        recalculateLocalAverageFuelConsumption()
        vad.dashing.tbox.ui.launcher.LauncherVehicleAlertsRepository.refresh()
    }

    fun updateFuelLevelCalibratedLiters(newValue: Float?) {
        _fuelLevelCalibratedLiters.setIfChanged(newValue)
        recalculateLocalAverageFuelConsumption()
    }

    fun updateFuelLevelCalibratedLitersActual(newValue: Float?) {
        _fuelLevelCalibratedLitersActual.setIfChanged(newValue)
        recalculateLocalAverageFuelConsumption()
    }

    fun updateFuelCalibrationConfidence(newValue: Float?) {
        _fuelCalibrationConfidence.setIfChanged(newValue)
    }

    fun updateCurrentFuelConsumption(newValue: Float?) {
        _currentFuelConsumption.setIfChanged(newValue)
        updateIdleFuelTracking()
    }

    fun updateAverageFuelConsumption(newValue: Float?) {
        _averageFuelConsumption.setIfChanged(newValue)
    }

    fun updateCruiseSetSpeed(newValue: UInt) {
        _cruiseSetSpeed.setIfChanged(newValue)
    }

    fun updateCruiseStatusByte(newValue: Int) {
        _cruiseStatusByte.setIfChanged(newValue)
    }

    fun updateCcsCruiseStatus(newValue: Int?) {
        _ccsCruiseStatus.setIfChanged(newValue)
    }

    fun updateGasPedalPositionPercent(newValue: Float?) {
        _gasPedalPositionPercent.setIfChanged(newValue)
    }

    fun updateWheelsSpeed(newValue: Wheels) {
        _wheelsSpeed.setIfChanged(newValue)
    }

    fun updateWheelsPressure(newValue: Wheels) {
        _wheelsPressure.setIfChanged(newValue)
    }

    fun updateWheelsTemperature(newValue: Wheels) {
        _wheelsTemperature.setIfChanged(newValue)
    }

    @Volatile
    private var lastEngineRpmPushMs = 0L

    fun updateEngineRPM(newValue: Float) {
        val current = _engineRPM.value
        val wasRunning = current?.let { it > 300f } ?: false
        val isRunning = newValue > 300f
        if (wasRunning != isRunning) {
            TripRepository.setActiveTrip(isRunning)
            val eventTimeMs = System.currentTimeMillis()
            val fuelContext: vad.dashing.tbox.ui.launcher.TripFuelContext
            synchronized(tripFuelLock) {
                if (isRunning) {
                    tripStatsTracker.onEngineStarted()
                } else {
                    tripStatsTracker.onEngineStopped(eventTimeMs)
                }
                publishTripStatsLocked()
                fuelContext = buildTripFuelContextLocked()
                savePersistedStateLocked(immediate = true)
            }
            if (isRunning) {
                vad.dashing.tbox.ui.launcher.TripReportWidgetsRepository.onEngineStarted(fuelContext)
                AppContextHolder.appContextOrNull?.let {
                    vad.dashing.tbox.ui.launcher.TripTrackRepository.onEngineStarted(it)
                }
            } else {
                vad.dashing.tbox.ui.launcher.TripReportWidgetsRepository.onEngineStopped(eventTimeMs, fuelContext)
                AppContextHolder.appContextOrNull?.let {
                    vad.dashing.tbox.ui.launcher.LauncherTripReportExport.onEngineStopped(it)
                    vad.dashing.tbox.ui.launcher.TripTrackRepository.onEngineStopped(it)
                    vad.dashing.tbox.assistant.AssistantSystemAlertsCoordinator.onEngineStopped(it)
                }
            }
        }
        val now = nowElapsedMs()
        if (newValue == current) {
            if (now - lastIdleFuelTickMs >= 500L) {
                lastIdleFuelTickMs = now
                updateIdleFuelTracking()
            }
            return
        }
        val isStopping = (newValue == 0f && (current ?: 0f) != 0f)
        val delta = if (current != null) kotlin.math.abs(current - newValue) else Float.MAX_VALUE
        if (isStopping || delta >= 50f || (now - lastEngineRpmPushMs >= 80L)) {
            lastEngineRpmPushMs = now
            _engineRPM.setIfChanged(newValue)
        }
        lastIdleFuelTickMs = now
        updateIdleFuelTracking()
    }

    fun updateParam5(newValue: Float?) {
        _param5.setIfChanged(newValue)
    }

    fun updateParam1(newValue: Float) {
        _param1.setIfChanged(newValue)
    }

    fun updateParam2(newValue: Float) {
        _param2.setIfChanged(newValue)
    }

    fun updateParam3(newValue: Float) {
        _param3.setIfChanged(newValue)
    }

    fun updateParam4(newValue: Float) {
        _param4.setIfChanged(newValue)
    }

    fun updateSteerAngle(newValue: Float?) {
        val current = _steerAngle.value
        if (current == null || newValue == null || kotlin.math.abs(current - newValue) >= 0.5f) {
            _steerAngle.value = newValue
        }
    }

    fun updateSteerSpeed(newValue: Int) {
        _steerSpeed.setIfChanged(newValue)
    }

    fun updateClimateSetTemperature1(newValue: Float) {
        _climateSetTemperature1.setIfChanged(newValue)
    }

    fun updateClimateSetTemperature2(newValue: Float) {
        _climateSetTemperature2.setIfChanged(newValue)
    }

    fun updateEngineTemperature(newValue: Float) {
        _engineTemperature.setIfChanged(newValue)
        synchronized(tripFuelLock) {
            tripStatsTracker.onEngineTemperatureSample(newValue)
            _tripMaxEngineTemp.setIfChanged(tripStatsTracker.tripMaxEngineTemp())
        }
        vad.dashing.tbox.ui.launcher.TripReportWidgetsRepository.onEngineTemperatureSample(newValue)
    }

    fun updateGearBoxMode(newValue: String) {
        _gearBoxMode.setIfChanged(newValue)
    }

    fun updateGearBoxCurrentGear(newValue: Int) {
        _gearBoxCurrentGear.setIfChanged(newValue)
    }

    fun updateGearBoxChangeGear(newValue: Boolean) {
        _gearBoxChangeGear.setIfChanged(newValue)
    }

    fun updateGearBoxPreparedGear(newValue: Int) {
        _gearBoxPreparedGear.setIfChanged(newValue)
    }

    fun updateGearBoxOilTemperature(newValue: Int) {
        _gearBoxOilTemperature.setIfChanged(newValue)
        synchronized(tripFuelLock) {
            tripStatsTracker.onGearboxTemperatureSample(newValue)
            _tripMaxGearboxTemp.setIfChanged(tripStatsTracker.tripMaxGearboxTemp())
        }
        vad.dashing.tbox.ui.launcher.TripReportWidgetsRepository.onGearboxTemperatureSample(newValue)
    }

    fun updateGearBoxDriveMode(newValue: String) {
        _gearBoxDriveMode.setIfChanged(newValue)
    }

    fun updateGearBoxWork(newValue: String) {
        _gearBoxWork.setIfChanged(newValue)
    }

    internal fun parseGearboxTypeFromSystemConfigStrings(vararg values: String?): GearboxType {
        val combined = values
            .asSequence()
            .filterNotNull()
            .joinToString(" ")
            .uppercase(Locale.ROOT)

        if (combined.contains("7DCT")) {
            return GearboxType.DCT_7
        }
        if (combined.contains("6MT") ||
            combined.contains("5MT") ||
            combined.contains("MANUAL")
        ) {
            return GearboxType.MANUAL
        }
        if (combined.contains("6DCT")) {
            return GearboxType.DCT_6
        }
        return GearboxType.DCT_7
    }

    fun gearboxTypeBySystemConfig(): GearboxType {
        return try {
            val pm = PropManager.getInstance()
            parseGearboxTypeFromSystemConfigStrings(
                pm.carType,
                pm.config,
                pm.persistConfig,
            )
        } catch (_: Throwable) {
            GearboxType.DCT_7
        }
    }

    fun is6DctBySystemConfig(): Boolean = gearboxTypeBySystemConfig() == GearboxType.DCT_6

    fun setGearboxType(type: GearboxType) {
        _gearboxType.setIfChanged(type)
        _is6DctGearbox.setIfChanged(type == GearboxType.DCT_6)
        _isManualGearbox.setIfChanged(type == GearboxType.MANUAL)
    }

    fun set6DctGearbox(is6Dct: Boolean) {
        setGearboxType(if (is6Dct) GearboxType.DCT_6 else GearboxType.DCT_7)
    }

    fun updateMaxGearSeen(newValue: Int) {
        _maxGearSeen.update { current -> if (newValue > current) newValue else current }
    }

    fun updateFrontLeftSeatMode(newValue: UInt) {
        _frontLeftSeatMode.setIfChanged(newValue)
    }

    fun updateFrontRightSeatMode(newValue: UInt) {
        _frontRightSeatMode.setIfChanged(newValue)
    }

    fun updateOutsideTemperature(newValue: Float?) {
        _outsideTemperature.setIfChanged(newValue)
        trackTripOutsideTemperature(newValue)
    }

    fun applyOutsideTemperatureFromCan(
        decodedCelsius: Float,
        now: Long,
        nullDebounceMs: Long = InOutTemperatureNullDebounce.DEFAULT_NULL_DEBOUNCE_MS,
    ) {
        val resolved = InOutTemperatureNullDebounce.resolveAfterProbe(
            current = _outsideTemperature.value,
            lastTimeNotNull = outsideTemperatureLastTimeNotNull,
            decodedCelsius = decodedCelsius,
            now = now,
            debounceMs = nullDebounceMs,
        )
        outsideTemperatureLastTimeNotNull = resolved.lastTimeNotNull
        _outsideTemperature.setIfChanged(resolved.value)
        trackTripOutsideTemperature(resolved.value)
    }

    private fun trackTripOutsideTemperature(value: Float?) {
        val temp = value?.takeIf { it.isFinite() } ?: return
        val fuelContext: vad.dashing.tbox.ui.launcher.TripFuelContext
        synchronized(tripFuelLock) {
            tripStatsTracker.onOutsideTemperatureSample(temp)
            publishTripStatsLocked()
            fuelContext = buildTripFuelContextLocked()
        }
        vad.dashing.tbox.ui.launcher.TripReportWidgetsRepository.onOutsideTemperatureSample(temp, fuelContext)
    }

    fun updateInsideTemperature(newValue: Float?) {
        _insideTemperature.setIfChanged(newValue)
    }

    fun updateRainSensorDetected(detected: Boolean) {
        _rainSensorDetected.setIfChanged(detected)
    }

    fun applyInsideTemperatureFromCan(
        decodedCelsius: Float,
        now: Long,
        nullDebounceMs: Long = InOutTemperatureNullDebounce.DEFAULT_NULL_DEBOUNCE_MS,
    ) {
        val resolved = InOutTemperatureNullDebounce.resolveAfterProbe(
            current = _insideTemperature.value,
            lastTimeNotNull = insideTemperatureLastTimeNotNull,
            decodedCelsius = decodedCelsius,
            now = now,
            debounceMs = nullDebounceMs,
        )
        insideTemperatureLastTimeNotNull = resolved.lastTimeNotNull
        _insideTemperature.setIfChanged(resolved.value)
    }

    internal fun resetInOutTemperatureStateForTest() {
        outsideTemperatureLastTimeNotNull = null
        insideTemperatureLastTimeNotNull = null
        _outsideTemperature.value = null
        _insideTemperature.value = null
    }

    fun updateOutsideAirQuality(newValue: UInt?) {
        _outsideAirQuality.setIfChanged(newValue)
    }

    fun updateInsideAirQuality(newValue: UInt?) {
        _insideAirQuality.setIfChanged(newValue)
    }

    fun updateIsWindowsBlocked(newValue: Boolean) {
        _isWindowsBlocked.setIfChanged(newValue)
    }

    fun addMotorHoursTrip(newValue: Float) {
        _motorHoursTrip.update { current -> (current ?: 0f) + newValue }
    }

    fun hasCanFramesStructuredSubscribers(): Boolean {
        return _canFramesStructured.subscriptionCount.value > 0
    }

    fun addCanFrameStructured(canId: String, rawValue: ByteArray, maxFrames: Int = MAX_FRAMES_PER_ID) {
        if (_canFramesStructured.subscriptionCount.value <= 0) return
        val nowMs = nowElapsedMs()
        val frame = CanFrame(Date(), rawValue)
        var snapshotToPublish: Map<String, List<CanFrame>>? = null
        synchronized(canFramesLock) {
            val deque = canFramesBuffer.remove(canId) ?: ArrayDeque(maxFrames.coerceAtLeast(1))
            deque.addLast(frame)
            while (deque.size > maxFrames) {
                deque.removeFirst()
            }
            canFramesBuffer[canId] = deque
            while (canFramesBuffer.size > MAX_CAN_IDS) {
                val oldestKey = canFramesBuffer.keys.firstOrNull() ?: break
                canFramesBuffer.remove(oldestKey)
            }
            if (nowMs - lastCanFramesPublishMs >= CAN_FRAMES_PUBLISH_MIN_INTERVAL_MS) {
                lastCanFramesPublishMs = nowMs
                snapshotToPublish = LinkedHashMap<String, List<CanFrame>>(canFramesBuffer.size).apply {
                    for ((k, v) in canFramesBuffer) {
                        put(k, v.toList())
                    }
                }
            }
        }
        snapshotToPublish?.let { _canFramesStructured.value = it }
    }

    fun getFramesForId(canId: String): List<CanFrame> = synchronized(canFramesLock) {
        canFramesBuffer[canId]?.toList() ?: _canFramesStructured.value[canId] ?: emptyList()
    }

    // Получить последний фрейм для конкретного CAN ID
    fun getLastFrameForId(canId: String): CanFrame? = synchronized(canFramesLock) {
        canFramesBuffer[canId]?.lastOrNull() ?: _canFramesStructured.value[canId]?.lastOrNull()
    }

    // Получить все CAN ID
    fun getAllCanIds(): Set<String> = synchronized(canFramesLock) {
        if (canFramesBuffer.isNotEmpty()) canFramesBuffer.keys.toSet() else _canFramesStructured.value.keys
    }

    // Очистить все фреймы для конкретного CAN ID
    fun clearFramesForId(canId: String) {
        val snapshot = synchronized(canFramesLock) {
            canFramesBuffer.remove(canId)
            LinkedHashMap<String, List<CanFrame>>(canFramesBuffer.size).apply {
                for ((k, v) in canFramesBuffer) {
                    put(k, v.toList())
                }
            }
        }
        _canFramesStructured.value = snapshot
    }

    // Очистить все фреймы
    fun clearAllFrames() {
        synchronized(canFramesLock) {
            canFramesBuffer.clear()
            lastCanFramesPublishMs = 0L
        }
        _canFramesStructured.value = emptyMap()
    }

    // Метод для сброса всех данных (при переподключении)
    fun resetConnectionData() {
    }
}
