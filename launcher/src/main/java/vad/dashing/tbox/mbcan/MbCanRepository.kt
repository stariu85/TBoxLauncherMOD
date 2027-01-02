package vad.dashing.tbox.mbcan

import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import vad.dashing.tbox.CanDataRepository
import vad.dashing.tbox.DRIVE_MODE_WIDGET_DATA_KEY
import vad.dashing.tbox.FRONT_LEFT_SEAT_HEAT_VENT_SINGLE_WIDGET_DATA_KEY
import vad.dashing.tbox.FRONT_RIGHT_SEAT_HEAT_VENT_SINGLE_WIDGET_DATA_KEY
import vad.dashing.tbox.PARKING_RADAR_WIDGET_DATA_KEY
import vad.dashing.tbox.REAR_LEFT_SEAT_HEAT_WIDGET_DATA_KEY
import vad.dashing.tbox.REAR_RIGHT_SEAT_HEAT_WIDGET_DATA_KEY
import vad.dashing.tbox.WIPER_MAINTENANCE_WIDGET_DATA_KEY
import vad.dashing.tbox.mbcan.MbCanRepository.availability
import vad.dashing.tbox.mbcan.MbCanRepository.clearSource
import vad.dashing.tbox.mbcan.MbCanRepository.enqueueClearSource
import vad.dashing.tbox.mbcan.MbCanRepository.reapplyAllInterests
import vad.dashing.tbox.mbcan.MbCanRepository.setSourceSignals
import vad.dashing.tbox.mbcan.MbCanRepository.setSourceWidgetKeys
import vad.dashing.tbox.mbcan.MbCanRepository.stateApplyDispatcher
import vad.dashing.tbox.ui.decodeHvacTemperatureRaw
import vad.dashing.tbox.ui.launcher.LauncherCpuAffinity
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReference

enum class MbCanSignalCategory { FAST, MEDIUM, SLOW }

enum class MbCanSignal(
    val subscribeDataTypes: Set<String>,
    val category: MbCanSignalCategory = MbCanSignalCategory.SLOW,
) {
    SteeringWheelHeat(setOf("eMBCAN_CFG_VEHICLE")),
    WiperMaintenance(setOf("eMBCAN_CFG_VEHICLE")),
    ParkingRadar(setOf("eMBCAN_CFG_VEHICLE")),
    FrontWindscreenHeat(setOf("eMBCAN_CFG_VEHICLE")),
    HvacDefroster(setOf("eMBCAN_CFG_VEHICLE")),
    HvacAirRecirculation(setOf("eMBCAN_CFG_VEHICLE")),
    HvacAcPower(setOf("eMBCAN_CFG_VEHICLE")),
    HvacAutoState(setOf("eMBCAN_CFG_VEHICLE")),
    HvacSync(setOf("eMBCAN_CFG_VEHICLE")),
    HvacDefrosterFront(setOf("eMBCAN_CFG_VEHICLE")),
    HvacPm25(setOf("eMBCAN_CFG_VEHICLE", "eMBCAN_PM25INFO")),
    WirelessChargingSwitch(setOf("eMBCAN_CFG_VEHICLE")),
    WirelessChargingStatus(setOf("eMBCAN_WPC_STATUS")),
    TjaIca(setOf("eMBCAN_CFG_VEHICLE")),
    /** Vehicle cfg params shown on [vad.dashing.tbox.ui.CarSettingsTab] (poll + push). */
    CarSettingsVehicleParams(setOf("eMBCAN_CFG_VEHICLE"), MbCanSignalCategory.MEDIUM),
    FrontLeftSeatMode(setOf("eMBCAN_CFG_VEHICLE")),
    FrontRightSeatMode(setOf("eMBCAN_CFG_VEHICLE")),
    RearLeftSeatMode(setOf("eMBCAN_CFG_VEHICLE")),
    RearRightSeatMode(setOf("eMBCAN_CFG_VEHICLE")),
    AudioSource(setOf("eMBCAN_CFG_AUDIO"), MbCanSignalCategory.MEDIUM),
    AudioVolume(setOf("eMBCAN_CFG_AUDIO")),
    AudioVolumeSpeed(setOf("eMBCAN_CFG_AUDIO")),
    AudioKeyToneVolume(setOf("eMBCAN_CFG_AUDIO")),
    AudioRadarAlarmVolume(setOf("eMBCAN_CFG_AUDIO")),
    AudioEqMode(setOf("eMBCAN_CFG_AUDIO")),
    AudioEqBass(setOf("eMBCAN_CFG_AUDIO")),
    AudioEqMiddle(setOf("eMBCAN_CFG_AUDIO")),
    AudioEqTreble(setOf("eMBCAN_CFG_AUDIO")),
    AudioBalance(setOf("eMBCAN_CFG_AUDIO")),
    AudioFader(setOf("eMBCAN_CFG_AUDIO")),
    AvhSwitch(setOf("eMBCAN_CFG_VEHICLE")),
    HdcSwitch(setOf("eMBCAN_CFG_VEHICLE")),
    EspOffSwitch(setOf("eMBCAN_CFG_VEHICLE")),
    SlaSpeedLimit(setOf("eMBCAN_CFG_VEHICLE")),
    LasModeSelection(setOf("eMBCAN_CFG_VEHICLE")),
    AccTimeGap(setOf("eMBCAN_CFG_VEHICLE")),
    HmaSwitch(setOf("eMBCAN_CFG_VEHICLE")),
    Bsd(setOf("eMBCAN_CFG_VEHICLE")),
    Dow(setOf("eMBCAN_CFG_VEHICLE")),
    Fcw(setOf("eMBCAN_CFG_VEHICLE")),
    FcwSensitivity(setOf("eMBCAN_CFG_VEHICLE")),
    LdwSensitivity(setOf("eMBCAN_CFG_VEHICLE")),
    AutoLock(setOf("eMBCAN_CFG_VEHICLE")),
    AutoUnlock(setOf("eMBCAN_CFG_VEHICLE")),
    FollowMeHome(setOf("eMBCAN_CFG_VEHICLE")),
    DriverUnlockMode(setOf("eMBCAN_CFG_VEHICLE")),
    RemoteLockFeedback(setOf("eMBCAN_CFG_VEHICLE")),
    LightControl(setOf("eMBCAN_CFG_VEHICLE")),
    RearFogLight(setOf("eMBCAN_CFG_VEHICLE")),
    LowBeamHeight(setOf("eMBCAN_CFG_VEHICLE")),
    TurnFlashCount(setOf("eMBCAN_CFG_VEHICLE")),
    AmbientLight(setOf("eMBCAN_CFG_VEHICLE")),
    WiperSensitivity(setOf("eMBCAN_CFG_VEHICLE")),
    RearWiper(setOf("eMBCAN_CFG_VEHICLE")),
    MirrorAutoFold(setOf("eMBCAN_CFG_VEHICLE")),
    BodyComfort(setOf("eMBCAN_VEHICLE_BCM_STATUS", "eMBCAN_CFG_VEHICLE")),
    HvacCustomMode(setOf("eMBCAN_CFG_VEHICLE")),
    HvacAcMax(setOf("eMBCAN_CFG_VEHICLE")),
    FragranceSwitch(setOf("eMBCAN_CFG_VEHICLE")),
    FragranceSmell(setOf("eMBCAN_CFG_VEHICLE")),
    FragranceConcentration(setOf("eMBCAN_CFG_VEHICLE")),
    FirstBlowing(setOf("eMBCAN_CFG_VEHICLE")),
    BtReduceFan(setOf("eMBCAN_CFG_VEHICLE")),
    AutoVentilation(setOf("eMBCAN_CFG_VEHICLE")),
    HudSwitch(setOf("eMBCAN_CFG_VEHICLE")),
    HudHeight(setOf("eMBCAN_CFG_VEHICLE")),
    HudBrightness(setOf("eMBCAN_CFG_VEHICLE")),
    HudDisplayMode(setOf("eMBCAN_CFG_VEHICLE")),
    HudAutoBrightness(setOf("eMBCAN_CFG_VEHICLE")),
    IcmBrightnessMode(setOf("eMBCAN_CFG_VEHICLE")),
    IcmManualBrightness(setOf("eMBCAN_CFG_VEHICLE")),
    OverspeedAlarm(setOf("eMBCAN_CFG_VEHICLE")),
    EngineRpm(setOf("eMBCAN_VEHICLE_ENGINE"), MbCanSignalCategory.MEDIUM),
    EngineTemperature(setOf("eMBCAN_VEHICLE_ENGINE"), MbCanSignalCategory.MEDIUM),
    CarSpeed(setOf("eMBCAN_VEHICLE_SPEED"), MbCanSignalCategory.FAST),
    SteeringAngle(setOf("eMBCAN_VEHICLE_STEERING_ANGLE"), MbCanSignalCategory.MEDIUM),
}

sealed class MbCanBinaryState {
    data object Unknown : MbCanBinaryState()
    data object Off : MbCanBinaryState()
    data object On : MbCanBinaryState()
    data class Unavailable(val reason: String) : MbCanBinaryState()
}

sealed class MbCanSeatModeState {
    data object Unknown : MbCanSeatModeState()
    data object Off : MbCanSeatModeState()
    data class Heat(val level: Int) : MbCanSeatModeState()
    data class Vent(val level: Int) : MbCanSeatModeState()
    data class Unavailable(val reason: String) : MbCanSeatModeState()
}

data class MbCanCommandResult(
    val success: Boolean,
    val message: String,
    val appliedValue: Int? = null,
)

data class WirelessChargingCanSnapshot(
    val chargStatus: Int = 0,
    val phoneDetectionStatus: Int = 0,
    val superFastCharge: Int = 0,
    val electricity: Float = 0f,
    val foreignBodyWarning: Int = 0,
)

internal fun isWirelessChargingActive(snapshot: WirelessChargingCanSnapshot?): Boolean {
    if (snapshot == null || snapshot.chargStatus == 0) return false
    return snapshot.chargStatus != 1
}

internal fun isPhoneOnWirelessCharger(snapshot: WirelessChargingCanSnapshot?): Boolean {
    if (snapshot == null) return false
    return isWirelessChargingActive(snapshot) || snapshot.phoneDetectionStatus > 0
}

sealed class MbCanCommand {
    data class ToggleProperty(val propertyId: Int) : MbCanCommand()
    data class SetProperty(val propertyId: Int, val value: Int) : MbCanCommand()
    data class ToggleAudioProperty(val propertyId: Int) : MbCanCommand()
    data class SetAudioProperty(val propertyId: Int, val value: Int) : MbCanCommand()
    /** Stock FCW switch updates FCW, AEB and safe-distance warning together. */
    data class SetFcwEnabled(val enabled: Boolean) : MbCanCommand()
    data class RefreshSignal(val signal: MbCanSignal) : MbCanCommand()
}

object MbCanRepository {
    /**
     * Runs [clearSource] after a delay when UI leaves composition ([DisposableEffect] onDispose).
     * A child of [rememberCoroutineScope] launched from onDispose is cancelled with the composition
     * before work runs; this scope is independent of that lifecycle. Debounced so brief navigation
     * does not churn push subscription; [setSourceWidgetKeys] / [setSourceSignals] cancel the timer.
     */
    private const val CLEAR_SOURCE_PUSH_DEBOUNCE_MS = 3 * 60_000L

    private val debouncedClearSourceScope = CoroutineScope(SupervisorJob() + LauncherCpuAffinity.canBusDispatcher)
    private val pendingDebouncedClearJobs = ConcurrentHashMap<String, Job>()

    fun enqueueClearSource(sourceId: String) {
        pendingDebouncedClearJobs.remove(sourceId)?.cancel()
        val job = debouncedClearSourceScope.launch {
            delay(CLEAR_SOURCE_PUSH_DEBOUNCE_MS)
            if (pendingDebouncedClearJobs.remove(sourceId, coroutineContext.job)) {
                clearSource(sourceId)
            }
        }
        pendingDebouncedClearJobs[sourceId] = job
    }

    private fun cancelDebouncedClearSource(sourceId: String) {
        pendingDebouncedClearJobs.remove(sourceId)?.cancel()
    }

    private data class WidgetSignalBinding(
        val widgetKey: String,
        val signal: MbCanSignal
    )

    private val widgetSignalRegistry = listOf(
        WidgetSignalBinding("steeringWheelHeatWidget", MbCanSignal.SteeringWheelHeat),
        WidgetSignalBinding(WIPER_MAINTENANCE_WIDGET_DATA_KEY, MbCanSignal.WiperMaintenance),
        WidgetSignalBinding(PARKING_RADAR_WIDGET_DATA_KEY, MbCanSignal.ParkingRadar),
        WidgetSignalBinding("frontWindscreenHeatWidget", MbCanSignal.FrontWindscreenHeat),
        WidgetSignalBinding("rearWindowMirrorsDefrostWidget", MbCanSignal.HvacDefroster),
        WidgetSignalBinding("hvacAirRecirculationWidget", MbCanSignal.HvacAirRecirculation),
        WidgetSignalBinding("hvacAcWidget", MbCanSignal.HvacAcPower),
        WidgetSignalBinding("hvacAutoWidget", MbCanSignal.HvacAutoState),
        WidgetSignalBinding("hvacDefrosterFrontWidget", MbCanSignal.HvacDefrosterFront),
        WidgetSignalBinding("hvac_pm25", MbCanSignal.HvacPm25),
        WidgetSignalBinding("hvacPm25Widget", MbCanSignal.HvacPm25),
        WidgetSignalBinding(DRIVE_MODE_WIDGET_DATA_KEY, MbCanSignal.CarSettingsVehicleParams),
        WidgetSignalBinding("frontLeftSeatHeatVentWidget", MbCanSignal.FrontLeftSeatMode),
        WidgetSignalBinding("frontRightSeatHeatVentWidget", MbCanSignal.FrontRightSeatMode),
        WidgetSignalBinding(FRONT_LEFT_SEAT_HEAT_VENT_SINGLE_WIDGET_DATA_KEY, MbCanSignal.FrontLeftSeatMode),
        WidgetSignalBinding(FRONT_RIGHT_SEAT_HEAT_VENT_SINGLE_WIDGET_DATA_KEY, MbCanSignal.FrontRightSeatMode),
        WidgetSignalBinding(REAR_LEFT_SEAT_HEAT_WIDGET_DATA_KEY, MbCanSignal.RearLeftSeatMode),
        WidgetSignalBinding(REAR_RIGHT_SEAT_HEAT_WIDGET_DATA_KEY, MbCanSignal.RearRightSeatMode)
    )

    private val signalByWidgetKey: Map<String, MbCanSignal> = widgetSignalRegistry
        .associate { it.widgetKey to it.signal }
    private const val INTERESTS_DEBOUNCE_MS = 350L
    private const val POST_COMMAND_VERIFY_DELAY_MS = 500L
    private const val FRONT_WINDSCREEN_HEAT_RETRY_DELAY_MS = 100L
    private const val POST_MFS_CRUISE_PULSE_DELAY_MS = 50L
    private val MFS_CRUISE_PULSE_PROPERTIES = setOf(
        MbCanKnownVehiclePropertyId.MFS_CRUISE_CONTROL,
        MbCanKnownVehiclePropertyId.MFS_CANCEL,
        MbCanKnownVehiclePropertyId.MFS_RES_PLUS,
        MbCanKnownVehiclePropertyId.MFS_SET_MINUS,
    )
    private const val VEHICLE_CFG_MODULAR = 2
    private const val CFG_VEHICLE_DATA_TYPE = "eMBCAN_CFG_VEHICLE"
    private const val CFG_AUDIO_DATA_TYPE = "eMBCAN_CFG_AUDIO"
    /** Coalesce rapid push updates before applying to [StateFlow]s. */
    private const val PUSH_STATE_COALESCE_MS = 200L
    /** Coalesce debug push logs so runtime logs stay readable. */
    private const val PUSH_DEBUG_LOG_COALESCE_MS = 1_000L

    /**
     * Single-thread dispatcher for streak counters, burst decisions, and [StateFlow] writes so push
     * (Handler → launch) and poll ([MbCanJobManager] IO) never interleave.
     */
    private val stateApplyDispatcher = LauncherCpuAffinity.createCanBusSingleThreadDispatcher("mbcan-state-apply")

    private val cfgPushHandler = Handler(Looper.getMainLooper())
    private val pendingCfgPushes = mutableMapOf<Int, Int>()
    private val lastLoggedBinaryRefresh = mutableMapOf<Int, Pair<Int?, MbCanBinaryState>>()
    private val cfgPushScheduleLock = Any()
    private var cfgPushFlushScheduled = false
    private val flushCfgPushesRunnable = Runnable { flushPendingCfgPushes() }
    private val pendingAudioPushes = mutableMapOf<Int, Int>()
    private val audioPushScheduleLock = Any()
    private var audioPushFlushScheduled = false
    private val flushAudioCfgPushesRunnable = Runnable { flushPendingAudioPushes() }
    private val telemetryPushLock = Any()
    private val pendingTelemetryPushes = mutableMapOf<MbCanSignal, Float?>()
    private var telemetryPushFlushScheduled = false
    private val flushTelemetryPushesRunnable = Runnable { flushPendingTelemetryPushes() }
    private val pendingPushDebugByKey = mutableMapOf<String, Pair<Int, String>>()
    private var pushDebugFlushScheduled = false
    private val flushPushDebugRunnable = Runnable { flushPendingPushDebugLogs() }

    private val sourceSignals = mutableMapOf<String, Set<MbCanSignal>>()
    private val sourceMutex = Mutex()
    @Volatile
    private var boundScope: CoroutineScope? = null
    private val reapplyJobRef = AtomicReference<Job?>(null)

    private val _availability = MutableStateFlow<MbCanAvailability>(MbCanAvailability.Unknown)
    val availability: StateFlow<MbCanAvailability> = _availability.asStateFlow()

    private val _steeringWheelHeatState = MutableStateFlow<MbCanBinaryState>(MbCanBinaryState.Unknown)
    val steeringWheelHeatState: StateFlow<MbCanBinaryState> = _steeringWheelHeatState.asStateFlow()
    private val _wiperMaintenanceState = MutableStateFlow<MbCanBinaryState>(MbCanBinaryState.Unknown)
    val wiperMaintenanceState: StateFlow<MbCanBinaryState> = _wiperMaintenanceState.asStateFlow()
    private val _parkingRadarState = MutableStateFlow<MbCanBinaryState>(MbCanBinaryState.Unknown)
    val parkingRadarState: StateFlow<MbCanBinaryState> = _parkingRadarState.asStateFlow()
    private val _frontWindscreenHeatState = MutableStateFlow<MbCanBinaryState>(MbCanBinaryState.Unknown)
    val frontWindscreenHeatState: StateFlow<MbCanBinaryState> = _frontWindscreenHeatState.asStateFlow()
    private val _hvacDefrosterState = MutableStateFlow<MbCanBinaryState>(MbCanBinaryState.Unknown)
    val hvacDefrosterState: StateFlow<MbCanBinaryState> = _hvacDefrosterState.asStateFlow()
    private val _hvacAirRecirculationState = MutableStateFlow<MbCanBinaryState>(MbCanBinaryState.Unknown)
    val hvacAirRecirculationState: StateFlow<MbCanBinaryState> = _hvacAirRecirculationState.asStateFlow()
    private val _hvacAcPowerState = MutableStateFlow<MbCanBinaryState>(MbCanBinaryState.Unknown)
    val hvacAcPowerState: StateFlow<MbCanBinaryState> = _hvacAcPowerState.asStateFlow()
    private val _hvacAutoState = MutableStateFlow<MbCanBinaryState>(MbCanBinaryState.Unknown)
    val hvacAutoState: StateFlow<MbCanBinaryState> = _hvacAutoState.asStateFlow()
    private val _hvacSyncState = MutableStateFlow<MbCanBinaryState>(MbCanBinaryState.Unknown)
    val hvacSyncState: StateFlow<MbCanBinaryState> = _hvacSyncState.asStateFlow()
    private val _hvacPm25State = MutableStateFlow<MbCanBinaryState>(MbCanBinaryState.Unknown)
    val hvacPm25State: StateFlow<MbCanBinaryState> = _hvacPm25State.asStateFlow()

    fun updateHvacPm25StateFromCan(state: MbCanBinaryState) {
        _hvacPm25State.value = state
    }
    private val _hvacDefrosterFrontState = MutableStateFlow<MbCanBinaryState>(MbCanBinaryState.Unknown)
    val hvacDefrosterFrontState: StateFlow<MbCanBinaryState> = _hvacDefrosterFrontState.asStateFlow()
    private val _wirelessChargingState = MutableStateFlow<MbCanBinaryState>(MbCanBinaryState.Unknown)
    val wirelessChargingState: StateFlow<MbCanBinaryState> = _wirelessChargingState.asStateFlow()
    private val _wpcStatus = MutableStateFlow<WirelessChargingCanSnapshot?>(null)
    val wpcStatus: StateFlow<WirelessChargingCanSnapshot?> = _wpcStatus.asStateFlow()

    fun updateWpcStatusFromCan(snapshot: WirelessChargingCanSnapshot?) {
        if (_wpcStatus.value != snapshot) {
            _wpcStatus.value = snapshot
        }
    }
    private val _tjaIcaState = MutableStateFlow<MbCanBinaryState>(MbCanBinaryState.Unknown)
    val tjaIcaState: StateFlow<MbCanBinaryState> = _tjaIcaState.asStateFlow()
    private val _frontLeftSeatModeState = MutableStateFlow<MbCanSeatModeState>(MbCanSeatModeState.Unknown)
    val frontLeftSeatModeState: StateFlow<MbCanSeatModeState> = _frontLeftSeatModeState.asStateFlow()
    private val _frontRightSeatModeState = MutableStateFlow<MbCanSeatModeState>(MbCanSeatModeState.Unknown)
    val frontRightSeatModeState: StateFlow<MbCanSeatModeState> = _frontRightSeatModeState.asStateFlow()
    private val _rearLeftSeatModeState = MutableStateFlow<MbCanSeatModeState>(MbCanSeatModeState.Unknown)
    val rearLeftSeatModeState: StateFlow<MbCanSeatModeState> = _rearLeftSeatModeState.asStateFlow()
    private val _rearRightSeatModeState = MutableStateFlow<MbCanSeatModeState>(MbCanSeatModeState.Unknown)
    val rearRightSeatModeState: StateFlow<MbCanSeatModeState> = _rearRightSeatModeState.asStateFlow()
    private val _audioVolumeSpeedState = MutableStateFlow<MbCanBinaryState>(MbCanBinaryState.Unknown)
    val audioVolumeSpeedState: StateFlow<MbCanBinaryState> = _audioVolumeSpeedState.asStateFlow()
    private val _audioVolumeSpeedModeState = MutableStateFlow<Int?>(null)
    val audioVolumeSpeedModeState: StateFlow<Int?> = _audioVolumeSpeedModeState.asStateFlow()
    private val _audioKeyToneVolume = MutableStateFlow<Int?>(null)
    val audioKeyToneVolume: StateFlow<Int?> = _audioKeyToneVolume.asStateFlow()
    private val _audioRadarAlarmVolume = MutableStateFlow<Int?>(null)
    val audioRadarAlarmVolume: StateFlow<Int?> = _audioRadarAlarmVolume.asStateFlow()
    private val _audioEqMode = MutableStateFlow<Int?>(null)
    val audioEqMode: StateFlow<Int?> = _audioEqMode.asStateFlow()
    private val _audioEqBass = MutableStateFlow<Int?>(null)
    val audioEqBass: StateFlow<Int?> = _audioEqBass.asStateFlow()
    private val _audioEqMiddle = MutableStateFlow<Int?>(null)
    val audioEqMiddle: StateFlow<Int?> = _audioEqMiddle.asStateFlow()
    private val _audioEqTreble = MutableStateFlow<Int?>(null)
    val audioEqTreble: StateFlow<Int?> = _audioEqTreble.asStateFlow()
    private val _audioBalance = MutableStateFlow<Int?>(null)
    val audioBalance: StateFlow<Int?> = _audioBalance.asStateFlow()
    private val _audioFader = MutableStateFlow<Int?>(null)
    val audioFader: StateFlow<Int?> = _audioFader.asStateFlow()
    private val _audioSourceState = MutableStateFlow<Int?>(null)
    val audioSourceState: StateFlow<Int?> = _audioSourceState.asStateFlow()
    private val _audioVolumeState = MutableStateFlow<Int?>(null)
    val audioVolumeState: StateFlow<Int?> = _audioVolumeState.asStateFlow()
    private val _audioVolumeLastNonZeroInSession = MutableStateFlow<Int?>(null)
    val audioVolumeLastNonZeroInSession: StateFlow<Int?> = _audioVolumeLastNonZeroInSession.asStateFlow()
    private val _lasModeRaw = MutableStateFlow<Int?>(null)
    val lasModeRaw: StateFlow<Int?> = _lasModeRaw.asStateFlow()

    private val _avhState = MutableStateFlow<MbCanBinaryState>(MbCanBinaryState.Unknown)
    val avhState: StateFlow<MbCanBinaryState> = _avhState.asStateFlow()
    private val _hdcState = MutableStateFlow<MbCanBinaryState>(MbCanBinaryState.Unknown)
    val hdcState: StateFlow<MbCanBinaryState> = _hdcState.asStateFlow()
    private val _espOffState = MutableStateFlow<MbCanBinaryState>(MbCanBinaryState.Unknown)
    val espOffState: StateFlow<MbCanBinaryState> = _espOffState.asStateFlow()
    private val _slaOnOffState = MutableStateFlow<MbCanBinaryState>(MbCanBinaryState.Unknown)
    val slaOnOffState: StateFlow<MbCanBinaryState> = _slaOnOffState.asStateFlow()
    private val _accTimeGap = MutableStateFlow<AccTimeGap?>(null)
    val accTimeGap: StateFlow<AccTimeGap?> = _accTimeGap.asStateFlow()
    private val _hmaState = MutableStateFlow<MbCanBinaryState>(MbCanBinaryState.Unknown)
    val hmaState: StateFlow<MbCanBinaryState> = _hmaState.asStateFlow()
    private val _bsdState = MutableStateFlow<MbCanBinaryState>(MbCanBinaryState.Unknown)
    val bsdState: StateFlow<MbCanBinaryState> = _bsdState.asStateFlow()
    private val _dowState = MutableStateFlow<MbCanBinaryState>(MbCanBinaryState.Unknown)
    val dowState: StateFlow<MbCanBinaryState> = _dowState.asStateFlow()
    private val _fcwState = MutableStateFlow<MbCanBinaryState>(MbCanBinaryState.Unknown)
    val fcwState: StateFlow<MbCanBinaryState> = _fcwState.asStateFlow()
    private val _fcwSensitivity = MutableStateFlow<FcwSensitivity?>(null)
    val fcwSensitivity: StateFlow<FcwSensitivity?> = _fcwSensitivity.asStateFlow()
    private val _ldwSensitivity = MutableStateFlow<LdwSensitivity?>(null)
    val ldwSensitivity: StateFlow<LdwSensitivity?> = _ldwSensitivity.asStateFlow()

    private val _autoLockState = MutableStateFlow<MbCanBinaryState>(MbCanBinaryState.Unknown)
    val autoLockState: StateFlow<MbCanBinaryState> = _autoLockState.asStateFlow()
    private val _autoUnlockState = MutableStateFlow<MbCanBinaryState>(MbCanBinaryState.Unknown)
    val autoUnlockState: StateFlow<MbCanBinaryState> = _autoUnlockState.asStateFlow()
    private val _followMeHomeMode = MutableStateFlow<FollowMeHomeMode?>(null)
    val followMeHomeMode: StateFlow<FollowMeHomeMode?> = _followMeHomeMode.asStateFlow()
    private val _driverUnlockMode = MutableStateFlow<Int?>(null)
    val driverUnlockMode: StateFlow<Int?> = _driverUnlockMode.asStateFlow()
    private val _remoteLockFeedback = MutableStateFlow<Int?>(null)
    val remoteLockFeedback: StateFlow<Int?> = _remoteLockFeedback.asStateFlow()

    private val _headlightModeRaw = MutableStateFlow<Int?>(null)
    val headlightModeRaw: StateFlow<Int?> = _headlightModeRaw.asStateFlow()
    private val _rearFogState = MutableStateFlow<MbCanBinaryState>(MbCanBinaryState.Unknown)
    val rearFogState: StateFlow<MbCanBinaryState> = _rearFogState.asStateFlow()
    private val _lowBeamHeight = MutableStateFlow<Int?>(null)
    val lowBeamHeight: StateFlow<Int?> = _lowBeamHeight.asStateFlow()
    private val _turnFlashCount = MutableStateFlow<Int?>(null)
    val turnFlashCount: StateFlow<Int?> = _turnFlashCount.asStateFlow()

    private val _atmoLightMode = MutableStateFlow<Int?>(null)
    val atmoLightMode: StateFlow<Int?> = _atmoLightMode.asStateFlow()
    private val _atmoLightBrightness = MutableStateFlow<Int?>(null)
    val atmoLightBrightness: StateFlow<Int?> = _atmoLightBrightness.asStateFlow()
    private val _atmoLightColor = MutableStateFlow<Int?>(null)
    val atmoLightColor: StateFlow<Int?> = _atmoLightColor.asStateFlow()
    private val _atmoLightStaticEffect = MutableStateFlow<Int?>(null)
    val atmoLightStaticEffect: StateFlow<Int?> = _atmoLightStaticEffect.asStateFlow()
    private val _atmoLight64Colour = MutableStateFlow<Int?>(null)
    val atmoLight64Colour: StateFlow<Int?> = _atmoLight64Colour.asStateFlow()
    private val _atmoLightMusicRhythm = MutableStateFlow<Int?>(null)
    val atmoLightMusicRhythm: StateFlow<Int?> = _atmoLightMusicRhythm.asStateFlow()
    private val _atmoLightDriveModeLink = MutableStateFlow<Int?>(null)
    val atmoLightDriveModeLink: StateFlow<Int?> = _atmoLightDriveModeLink.asStateFlow()
    private val _atmoLightWelcomeLamp = MutableStateFlow<Int?>(null)
    val atmoLightWelcomeLamp: StateFlow<Int?> = _atmoLightWelcomeLamp.asStateFlow()

    private val _wiperSensitivity = MutableStateFlow<Int?>(null)
    val wiperSensitivity: StateFlow<Int?> = _wiperSensitivity.asStateFlow()
    private val _rearWiperState = MutableStateFlow<MbCanBinaryState>(MbCanBinaryState.Unknown)
    val rearWiperState: StateFlow<MbCanBinaryState> = _rearWiperState.asStateFlow()
    private val _mirrorAutoFoldState = MutableStateFlow<MbCanBinaryState>(MbCanBinaryState.Unknown)
    val mirrorAutoFoldState: StateFlow<MbCanBinaryState> = _mirrorAutoFoldState.asStateFlow()

    private val _bodyComfortRaw = MutableStateFlow(BodyComfortRawRead())
    val bodyComfortRaw: StateFlow<BodyComfortRawRead> = _bodyComfortRaw.asStateFlow()

    private val _hvacCustomMode = MutableStateFlow<HvacCustomMode?>(null)
    val hvacCustomMode: StateFlow<HvacCustomMode?> = _hvacCustomMode.asStateFlow()
    private val _hvacAcMaxState = MutableStateFlow<MbCanBinaryState>(MbCanBinaryState.Unknown)
    val hvacAcMaxState: StateFlow<MbCanBinaryState> = _hvacAcMaxState.asStateFlow()
    private val _fragranceSwitchState = MutableStateFlow<MbCanBinaryState>(MbCanBinaryState.Unknown)
    val fragranceSwitchState: StateFlow<MbCanBinaryState> = _fragranceSwitchState.asStateFlow()
    private val _fragranceSmell = MutableStateFlow<Int?>(null)
    val fragranceSmell: StateFlow<Int?> = _fragranceSmell.asStateFlow()
    private val _fragranceConcentration = MutableStateFlow<Int?>(null)
    val fragranceConcentration: StateFlow<Int?> = _fragranceConcentration.asStateFlow()
    private val _firstBlowingState = MutableStateFlow<MbCanBinaryState>(MbCanBinaryState.Unknown)
    val firstBlowingState: StateFlow<MbCanBinaryState> = _firstBlowingState.asStateFlow()
    private val _btReduceFanState = MutableStateFlow<MbCanBinaryState>(MbCanBinaryState.Unknown)
    val btReduceFanState: StateFlow<MbCanBinaryState> = _btReduceFanState.asStateFlow()
    private val _autoVentilationState = MutableStateFlow<MbCanBinaryState>(MbCanBinaryState.Unknown)
    val autoVentilationState: StateFlow<MbCanBinaryState> = _autoVentilationState.asStateFlow()

    private val _hudSwitchState = MutableStateFlow<MbCanBinaryState>(MbCanBinaryState.Unknown)
    val hudSwitchState: StateFlow<MbCanBinaryState> = _hudSwitchState.asStateFlow()
    private val _hudHeight = MutableStateFlow<Int?>(null)
    val hudHeight: StateFlow<Int?> = _hudHeight.asStateFlow()
    private val _hudBrightness = MutableStateFlow<Int?>(null)
    val hudBrightness: StateFlow<Int?> = _hudBrightness.asStateFlow()
    private val _hudDisplayMode = MutableStateFlow<Int?>(null)
    val hudDisplayMode: StateFlow<Int?> = _hudDisplayMode.asStateFlow()
    private val _hudAutoBrightnessState = MutableStateFlow<MbCanBinaryState>(MbCanBinaryState.Unknown)
    val hudAutoBrightnessState: StateFlow<MbCanBinaryState> = _hudAutoBrightnessState.asStateFlow()
    private val _icmBrightnessMode = MutableStateFlow<Int?>(null)
    val icmBrightnessMode: StateFlow<Int?> = _icmBrightnessMode.asStateFlow()
    private val _icmManualBrightness = MutableStateFlow<Int?>(null)
    val icmManualBrightness: StateFlow<Int?> = _icmManualBrightness.asStateFlow()
    private val _overspeedAlarmKmh = MutableStateFlow<Int?>(null)
    val overspeedAlarmKmh: StateFlow<Int?> = _overspeedAlarmKmh.asStateFlow()

    private fun <T> MutableStateFlow<T?>.holdLastKnown(value: T?) {
        if (value != null) {
            this.value = value
        }
    }

    fun updateLasModeRaw(raw: Int?) {
        val valid = raw?.takeIf { it in 1..3 }
        if (valid != null) {
            _lasModeRaw.value = valid
        }
    }

    private fun latestBinaryState(propertyId: Int): MbCanBinaryState = when (propertyId) {
        MbCanKnownVehiclePropertyId.STEERING_WHEEL_HEAT_SWITCH -> _steeringWheelHeatState.value
        MbCanKnownVehiclePropertyId.WIPER_MAINTENANCE_SWITCH -> _wiperMaintenanceState.value
        MbCanKnownVehiclePropertyId.PARKING_RADAR_SWITCH -> _parkingRadarState.value
        MbCanKnownVehiclePropertyId.FRONT_WINDSCREEN_HEAT_SWITCH -> _frontWindscreenHeatState.value
        MbCanKnownVehiclePropertyId.HVAC_DEFROSTER_SWITCH -> _hvacDefrosterState.value
        MbCanKnownVehiclePropertyId.HVAC_AIR_RECIRCULATION -> _hvacAirRecirculationState.value
        MbCanKnownVehiclePropertyId.HVAC_POWER -> _hvacAcPowerState.value
        MbCanKnownVehiclePropertyId.HVAC_AUTO_STATE -> _hvacAutoState.value
        MbCanKnownVehiclePropertyId.HVAC_SYNC_SWITCH -> _hvacSyncState.value
        MbCanKnownVehiclePropertyId.HVAC_AQS,
        MbCanKnownVehiclePropertyId.HVAC_PM25_MONITORING -> _hvacPm25State.value
        MbCanKnownVehiclePropertyId.HVAC_FAN_DIRECTION -> _hvacDefrosterFrontState.value
        MbCanKnownVehiclePropertyId.CHG_WIRELESS_SWITCH -> _wirelessChargingState.value
        MbCanKnownVehiclePropertyId.TJA_ICA -> _tjaIcaState.value
        MbCanKnownVehiclePropertyId.AVH_SWITCH -> _avhState.value
        MbCanKnownVehiclePropertyId.HDC_SWITCH -> _hdcState.value
        MbCanKnownVehiclePropertyId.ESC_OFF_SWITCH -> _espOffState.value
        MbCanKnownVehiclePropertyId.VEHICLE_TSR_SWITCH -> _slaOnOffState.value
        MbCanKnownVehiclePropertyId.HMA_SWITCH -> _hmaState.value
        MbCanKnownVehiclePropertyId.BSD_SWITCH -> _bsdState.value
        MbCanKnownVehiclePropertyId.DOW_SWITCH -> _dowState.value
        MbCanKnownVehiclePropertyId.FCW_SWITCH -> _fcwState.value
        MbCanKnownVehiclePropertyId.DOOR_AUTO_LOCK -> _autoLockState.value
        MbCanKnownVehiclePropertyId.DOOR_IGNOFF_UNLOCK -> _autoUnlockState.value
        MbCanKnownVehiclePropertyId.REAR_FOG_LIGHT -> _rearFogState.value
        MbCanKnownVehiclePropertyId.REAR_WIPER -> _rearWiperState.value
        MbCanKnownVehiclePropertyId.MIRROR_AUTOFOLD -> _mirrorAutoFoldState.value
        MbCanKnownVehiclePropertyId.HVAC_AC_MAX -> _hvacAcMaxState.value
        MbCanKnownVehiclePropertyId.FRAGRANCE_SWITCH -> _fragranceSwitchState.value
        MbCanKnownVehiclePropertyId.POWER_FIRST_BREATH -> _firstBlowingState.value
        MbCanKnownVehiclePropertyId.BT_REDUCED_WIND_SPEED -> _btReduceFanState.value
        MbCanKnownVehiclePropertyId.HVAC_VENTILATION_AUTO_SWITCH -> _autoVentilationState.value
        MbCanKnownVehiclePropertyId.HUD_SWITCH -> _hudSwitchState.value
        MbCanKnownVehiclePropertyId.HUD_AUTO_BRIGHTNESS -> _hudAutoBrightnessState.value
        MbCanKnownVehiclePropertyId.MUSICAL_RHYTHM ->
            when (_atmoLightMusicRhythm.value) {
                AmbientLightDomain.SWITCH_A9_ON -> MbCanBinaryState.On
                AmbientLightDomain.SWITCH_A9_OFF -> MbCanBinaryState.Off
                else -> MbCanBinaryState.Unknown
            }
        MbCanKnownVehiclePropertyId.ATMO_LIGHT_ASSOCIATE_DRIVING_MODE ->
            when (_atmoLightDriveModeLink.value) {
                AmbientLightDomain.SWITCH_A9_ON -> MbCanBinaryState.On
                AmbientLightDomain.SWITCH_A9_OFF -> MbCanBinaryState.Off
                else -> MbCanBinaryState.Unknown
            }
        MbCanKnownVehiclePropertyId.WELCOME_LAMP ->
            when (_atmoLightWelcomeLamp.value) {
                AmbientLightDomain.SWITCH_A9_ON -> MbCanBinaryState.On
                AmbientLightDomain.SWITCH_A9_OFF -> MbCanBinaryState.Off
                else -> MbCanBinaryState.Unknown
            }
        else -> MbCanBinaryState.Unknown
    }
    private val _engineRpmState = MutableStateFlow<Float?>(null)
    val engineRpmState: StateFlow<Float?> = _engineRpmState.asStateFlow()
    private val _engineTemperatureState = MutableStateFlow<Float?>(null)
    val engineTemperatureState: StateFlow<Float?> = _engineTemperatureState.asStateFlow()
    private val _carSpeedState = MutableStateFlow<Float?>(null)
    val carSpeedState: StateFlow<Float?> = _carSpeedState.asStateFlow()

    private val _bcmLowBeamState = MutableStateFlow<Boolean?>(null)
    val bcmLowBeamState: StateFlow<Boolean?> = _bcmLowBeamState.asStateFlow()

    private val _bcmHighBeamState = MutableStateFlow<Boolean?>(null)
    val bcmHighBeamState: StateFlow<Boolean?> = _bcmHighBeamState.asStateFlow()

    private val _bcmHmaOnState = MutableStateFlow<Boolean?>(null)
    val bcmHmaOnState: StateFlow<Boolean?> = _bcmHmaOnState.asStateFlow()

    private val _bcmWiperStatusState = MutableStateFlow<Int?>(null)
    val bcmWiperStatusState: StateFlow<Int?> = _bcmWiperStatusState.asStateFlow()

    private val _huGearModeState = MutableStateFlow<String?>(null)
    val huGearModeState: StateFlow<String?> = _huGearModeState.asStateFlow()

    private val _huGearRawState = MutableStateFlow<Int?>(null)
    val huGearRawState: StateFlow<Int?> = _huGearRawState.asStateFlow()

    private val _reverseGearSwitchState = MutableStateFlow<Boolean?>(null)
    val reverseGearSwitchState: StateFlow<Boolean?> = _reverseGearSwitchState.asStateFlow()

    private val _reverseGearSwitchRawState = MutableStateFlow<Int?>(null)
    val reverseGearSwitchRawState: StateFlow<Int?> = _reverseGearSwitchRawState.asStateFlow()

    @Volatile
    private var lastLoggedHuGearRaw: Int? = null
    @Volatile
    private var lastLoggedHuGearValid: Int? = null
    @Volatile
    private var lastLoggedReverseGearRaw: Int? = null

    fun scheduleBcmLightPush(lowBeam: Boolean, highBeam: Boolean, hmaOn: Boolean) {
        _bcmLowBeamState.value = lowBeam
        _bcmHighBeamState.value = highBeam
        _bcmHmaOnState.value = hmaOn
        recordPushDebugEvent("telemetry/bcm_lights", "low=$lowBeam high=$highBeam hma=$hmaOn")
    }

    fun scheduleBcmWiperPush(wiperStatus: Int) {
        _bcmWiperStatusState.value = wiperStatus
        recordPushDebugEvent("telemetry/bcm_wiper", "wiper=$wiperStatus")
    }

    fun scheduleHuGearPush(raw: Int, validSts: Int? = null, source: String = "poll") {
        val decoded = VehicleGearDomain.decodePrndBitmask(raw)
        _huGearRawState.value = raw
        if (_huGearModeState.value != decoded) {
            _huGearModeState.value = decoded
        }
        val rawChanged = lastLoggedHuGearRaw != raw
        val validChanged = validSts != null && lastLoggedHuGearValid != validSts
        if (rawChanged || validChanged) {
            lastLoggedHuGearRaw = raw
            if (validSts != null) {
                lastLoggedHuGearValid = validSts
            }
            vad.dashing.tbox.DiagFileLog.i(
                "GearRaw",
                "a9 gear src=$source raw=$raw valid=${validSts ?: lastLoggedHuGearValid} decoded=$decoded",
            )
            recordPushDebugEvent("telemetry/hu_gear", "src=$source raw=$raw valid=$validSts decoded=$decoded")
        }
    }

    fun scheduleReverseGearSwitchPush(raw: Int, source: String = "poll") {
        val decoded = VehicleGearDomain.decodeReverseGearSwitch(raw)
        _reverseGearSwitchRawState.value = raw
        if (_reverseGearSwitchState.value != decoded) {
            _reverseGearSwitchState.value = decoded
        }
        if (lastLoggedReverseGearRaw != raw) {
            lastLoggedReverseGearRaw = raw
            vad.dashing.tbox.DiagFileLog.i(
                "GearRaw",
                "a9 revSw src=$source raw=$raw decoded=$decoded",
            )
            recordPushDebugEvent("telemetry/reverse_switch", "src=$source raw=$raw decoded=$decoded")
        }
    }

    private val _carSettingsEpsMode = MutableStateFlow<Int?>(null)
    val carSettingsEpsMode: StateFlow<Int?> = _carSettingsEpsMode.asStateFlow()
    private val _carSettingsDriveMode = MutableStateFlow<Int?>(null)
    val carSettingsDriveMode: StateFlow<Int?> = _carSettingsDriveMode.asStateFlow()
    private val _carSettingsDriveMode6dctWet = MutableStateFlow<Int?>(null)
    val carSettingsDriveMode6dctWet: StateFlow<Int?> = _carSettingsDriveMode6dctWet.asStateFlow()

    private val carSettingsCfgVehicleIds: Set<Int> = setOf(
        MbCanKnownVehiclePropertyId.VEHICLE_PROPERTY_EPS_MODE,
        MbCanKnownVehiclePropertyId.VEHICLE_DRIVEMODE,
        MbCanKnownVehiclePropertyId.VEHICLE_DRIVEMODE_6DCT_WET,
        MbCanKnownVehiclePropertyId.DOOR_AUTO_LOCK,
        MbCanKnownVehiclePropertyId.DOOR_IGNOFF_UNLOCK,
        MbCanKnownVehiclePropertyId.HEADLIGHTS_HOMELIGHT_DELAY,
        MbCanKnownVehiclePropertyId.DRIVER_UNLOCK_MODE,
        MbCanKnownVehiclePropertyId.DEFENCES_PROMPT,
        MbCanKnownVehiclePropertyId.WIPER_SENSITIVITY,
        MbCanKnownVehiclePropertyId.REAR_WIPER,
        MbCanKnownVehiclePropertyId.MIRROR_AUTOFOLD,
        MbCanKnownVehiclePropertyId.HIGHBEAM_ADJUST,
        MbCanKnownVehiclePropertyId.TURN_FLASH_COUNT,
    )

    private val ambientLightCfgVehicleIds: Set<Int> = setOf(
        MbCanKnownVehiclePropertyId.ATMO_LIGHT_BRIGHT,
        MbCanKnownVehiclePropertyId.ATMO_LIGHT_BRIGHTNESS,
        MbCanKnownVehiclePropertyId.ATMO_LIGHT_COLOR,
        MbCanKnownVehiclePropertyId.STATIC_EFFECT,
        MbCanKnownVehiclePropertyId.SET_64COLOUR,
        MbCanKnownVehiclePropertyId.MUSICAL_RHYTHM,
        MbCanKnownVehiclePropertyId.ATMO_LIGHT_ASSOCIATE_DRIVING_MODE,
        MbCanKnownVehiclePropertyId.WELCOME_LAMP,
    )

    private val stateEngine = MbCanSignalStateEngine(
        steeringFlow = _steeringWheelHeatState,
        wiperMaintenanceFlow = _wiperMaintenanceState,
        parkingRadarFlow = _parkingRadarState,
        windshieldHeatFlow = _frontWindscreenHeatState,
        hvacDefrosterFlow = _hvacDefrosterState,
        hvacAirRecirculationFlow = _hvacAirRecirculationState,
        hvacAcPowerFlow = _hvacAcPowerState,
        hvacAutoStateFlow = _hvacAutoState,
        hvacSyncFlow = _hvacSyncState,
        hvacDefrosterFrontFlow = _hvacDefrosterFrontState,
        wirelessChargingFlow = _wirelessChargingState,
        tjaIcaFlow = _tjaIcaState,
        volumeSpeedFlow = _audioVolumeSpeedState,
        frontLeftSeatFlow = _frontLeftSeatModeState,
        frontRightSeatFlow = _frontRightSeatModeState,
        rearLeftSeatFlow = _rearLeftSeatModeState,
        rearRightSeatFlow = _rearRightSeatModeState
    )

    suspend fun bind(scope: CoroutineScope) {
        try {
            boundScope = scope
            _availability.value = withContext(LauncherCpuAffinity.canBusDispatcher) { MbCanEngineFacade.probeAvailability() }
            MbCanDiagnostics.log("DEBUG", "bind() availability=${_availability.value}")
            android.util.Log.i("TBoxCan", "bind() availability=${_availability.value}")
            MbCanJobManager.attach(scope)
            scheduleReapplyAllInterests()
            flushPendingCfgPushes()
            flushPendingAudioPushes()
            flushPendingTelemetryPushes()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            MbCanDiagnostics.log("ERROR", "bind() failed: ${e.message}")
            android.util.Log.w("TBoxCan", "bind() failed", e)
        }
    }

    /**
     * Ensures mbCAN is initialized and republishes [availability] without any widget subscriptions.
     * Used so Settings (e.g. "Reboot HU") can enable controls when no mbCAN dashboard widget was shown yet.
     */
    suspend fun warmUpAvailabilityForUi() = withContext(LauncherCpuAffinity.canBusDispatcher) {
        try {
            if (MbCanEngineFacade.isInitialized()) {
                _availability.value = MbCanEngineFacade.availability
                return@withContext
            }
            val availability = MbCanEngineFacade.ensureInitialized()
            _availability.value = availability
            MbCanDiagnostics.log("DEBUG", "warmUpAvailabilityForUi availability=$availability")
            if (availability is MbCanAvailability.Available) {
                MbCanJobManager.onEngineInitialized()
                reapplyAllInterests()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            MbCanDiagnostics.log("ERROR", "warmUpAvailabilityForUi ${e.message}")
        }
    }

    suspend fun unbind() {
        try {
            MbCanDiagnostics.log("DEBUG", "unbind()")
            cfgPushHandler.removeCallbacks(flushCfgPushesRunnable)
            cfgPushHandler.removeCallbacks(flushAudioCfgPushesRunnable)
            cfgPushHandler.removeCallbacks(flushTelemetryPushesRunnable)
            cfgPushHandler.removeCallbacks(flushPushDebugRunnable)
            synchronized(cfgPushScheduleLock) { cfgPushFlushScheduled = false }
            synchronized(audioPushScheduleLock) { audioPushFlushScheduled = false }
            synchronized(telemetryPushLock) {
                telemetryPushFlushScheduled = false
            }
            synchronized(pendingPushDebugByKey) {
                pendingPushDebugByKey.clear()
                pushDebugFlushScheduled = false
            }
            MbCanEngineFacade.syncVehicleCfgCmdListener(false)
            MbCanEngineFacade.syncAudioCfgCmdListener(false)
            MbCanEngineFacade.unregisterSettingsTelemetryBridge()
            reapplyJobRef.getAndSet(null)?.cancel()
            boundScope = null
            MbCanJobManager.detach()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            MbCanDiagnostics.log("ERROR", "unbind() failed: ${e.message}")
        }
    }

    /**
     * Called from [MbCanEngineFacade] [IMBCmdListener.onCmdChanged] (vendor CAN thread).
     * Updates are coalesced on the main thread, then applied on [stateApplyDispatcher].
     */
    fun scheduleVehicleCfgPush(modular: Int, item: Int, value: Int) {
        if (modular != VEHICLE_CFG_MODULAR) return
        when (item) {
            MbCanKnownVehiclePropertyId.STEERING_WHEEL_HEAT_SWITCH,
            MbCanKnownVehiclePropertyId.WIPER_MAINTENANCE_SWITCH,
            MbCanKnownVehiclePropertyId.PARKING_RADAR_SWITCH,
            MbCanKnownVehiclePropertyId.FRONT_WINDSCREEN_HEAT_SWITCH,
            MbCanKnownVehiclePropertyId.HVAC_DEFROSTER_SWITCH,
            MbCanKnownVehiclePropertyId.HVAC_AIR_RECIRCULATION,
            MbCanKnownVehiclePropertyId.HVAC_POWER,
            MbCanKnownVehiclePropertyId.HVAC_AUTO_STATE,
            MbCanKnownVehiclePropertyId.HVAC_SYNC_SWITCH,
            MbCanKnownVehiclePropertyId.HVAC_FAN_DIRECTION,
            MbCanKnownVehiclePropertyId.HVAC_FAN_SPEED,
            MbCanKnownVehiclePropertyId.HVAC_AQS,
            MbCanKnownVehiclePropertyId.HVAC_PM25_MONITORING,
            MbCanKnownVehiclePropertyId.HVAC_TEMPERATURE,
            MbCanKnownVehiclePropertyId.HVAC_FR_TEMPERATURE,
            MbCanKnownVehiclePropertyId.CHG_WIRELESS_SWITCH,
            MbCanKnownVehiclePropertyId.TJA_ICA,
            MbCanKnownVehiclePropertyId.AVH_SWITCH,
            MbCanKnownVehiclePropertyId.HDC_SWITCH,
            MbCanKnownVehiclePropertyId.ESC_OFF_SWITCH,
            MbCanKnownVehiclePropertyId.VEHICLE_TSR_SWITCH,
            MbCanKnownVehiclePropertyId.LAS_MODE_SELECTION,
            MbCanKnownVehiclePropertyId.ACC_TIME_GAP_SET,
            MbCanKnownVehiclePropertyId.HMA_SWITCH,
            MbCanKnownVehiclePropertyId.BSD_SWITCH,
            MbCanKnownVehiclePropertyId.DOW_SWITCH,
            MbCanKnownVehiclePropertyId.FCW_SWITCH,
            MbCanKnownVehiclePropertyId.FCW_OPTION,
            MbCanKnownVehiclePropertyId.LAS_SENSITIVITY_LEVEL,
            MbCanKnownVehiclePropertyId.LIGHT_CONTROL,
            MbCanKnownVehiclePropertyId.REAR_FOG_LIGHT,
            MbCanKnownVehiclePropertyId.SUNSHADE_POS,
            MbCanKnownVehiclePropertyId.SUNROOF_CONTROL,
            MbCanKnownVehiclePropertyId.HVAC_CUSTOM,
            MbCanKnownVehiclePropertyId.HVAC_AC_MAX,
            MbCanKnownVehiclePropertyId.FRAGRANCE_SWITCH,
            MbCanKnownVehiclePropertyId.FRAGRANCE_SMELL,
            MbCanKnownVehiclePropertyId.FRAGRANCE_CONCENTRATION,
            MbCanKnownVehiclePropertyId.POWER_FIRST_BREATH,
            MbCanKnownVehiclePropertyId.BT_REDUCED_WIND_SPEED,
            MbCanKnownVehiclePropertyId.HVAC_VENTILATION_AUTO_SWITCH,
            MbCanKnownVehiclePropertyId.HUD_SWITCH,
            MbCanKnownVehiclePropertyId.HUD_HEIGHT,
            MbCanKnownVehiclePropertyId.HUD_BRIGHTNESS,
            MbCanKnownVehiclePropertyId.HUD_DISPLAY_MODE,
            MbCanKnownVehiclePropertyId.HUD_AUTO_BRIGHTNESS,
            MbCanKnownVehiclePropertyId.ICM_BRIGHTNESS_MODE,
            MbCanKnownVehiclePropertyId.ICM_BRIGHTNESS_MANUAL,
            MbCanKnownVehiclePropertyId.OVERSPEED_ALARM_SET,
            in carSettingsCfgVehicleIds,
            in ambientLightCfgVehicleIds,
            MbCanKnownVehiclePropertyId.FRONT_LEFT_SEAT_HEAT_VENT_SWITCH,
            MbCanKnownVehiclePropertyId.FRONT_RIGHT_SEAT_HEAT_VENT_SWITCH,
            MbCanKnownVehiclePropertyId.REAR_LEFT_SEAT_HEAT_SWITCH,
            MbCanKnownVehiclePropertyId.REAR_RIGHT_SEAT_HEAT_SWITCH -> Unit
            else -> return
        }
        synchronized(pendingCfgPushes) {
            if (pendingCfgPushes[item] == value) return
            pendingCfgPushes[item] = value
        }
        recordPushDebugEvent("cfg_vehicle/$item", "raw=$value")
        synchronized(cfgPushScheduleLock) {
            if (cfgPushFlushScheduled) return
            cfgPushFlushScheduled = true
        }
        cfgPushHandler.postDelayed(flushCfgPushesRunnable, PUSH_STATE_COALESCE_MS)
    }

    private fun flushPendingCfgPushes() {
        synchronized(cfgPushScheduleLock) {
            cfgPushFlushScheduled = false
        }
        val scope = boundScope ?: return
        val snapshot = synchronized(pendingCfgPushes) {
            if (pendingCfgPushes.isEmpty()) return
            pendingCfgPushes.toMap().also { pendingCfgPushes.clear() }
        }
        scope.launch(stateApplyDispatcher) {
            for ((item, raw) in snapshot) {
                when (item) {
                    MbCanKnownVehiclePropertyId.STEERING_WHEEL_HEAT_SWITCH ->
                        stateEngine.applySteeringCandidate(
                            MbCanSignalStateEngine.decodeSteeringWheelHeatRaw(raw)
                        )
                    MbCanKnownVehiclePropertyId.WIPER_MAINTENANCE_SWITCH ->
                        stateEngine.applyWiperMaintenanceCandidate(
                            MbCanSignalStateEngine.decodeSteeringWheelHeatRaw(raw)
                        )
                    MbCanKnownVehiclePropertyId.PARKING_RADAR_SWITCH ->
                        stateEngine.applyParkingRadarCandidate(
                            MbCanSignalStateEngine.decodeSteeringWheelHeatRaw(raw)
                        )
                    MbCanKnownVehiclePropertyId.FRONT_WINDSCREEN_HEAT_SWITCH ->
                        stateEngine.applyWindshieldHeatCandidate(
                            MbCanSignalStateEngine.decodeFrontWindscreenHeatRaw(raw)
                        )
                    MbCanKnownVehiclePropertyId.HVAC_DEFROSTER_SWITCH ->
                        stateEngine.applyHvacDefrosterCandidate(
                            MbCanSignalStateEngine.decodeHvacDefrosterRaw(raw)
                        )
                    MbCanKnownVehiclePropertyId.HVAC_AIR_RECIRCULATION ->
                        stateEngine.applyHvacAirRecirculationCandidate(
                            MbCanSignalStateEngine.decodeHvacAirRecirculationRaw(raw)
                        )
                    MbCanKnownVehiclePropertyId.HVAC_POWER ->
                        stateEngine.applyHvacAcPowerCandidate(
                            MbCanSignalStateEngine.decodeHvacAcPowerRaw(raw)
                        )
                    MbCanKnownVehiclePropertyId.HVAC_AUTO_STATE ->
                        stateEngine.applyHvacAutoStateCandidate(
                            MbCanSignalStateEngine.decodeHvacAutoStateRaw(raw)
                        )
                    MbCanKnownVehiclePropertyId.HVAC_SYNC_SWITCH ->
                        stateEngine.applyHvacSyncCandidate(
                            MbCanSignalStateEngine.decodeHvacSyncRaw(raw)
                        )
                    MbCanKnownVehiclePropertyId.HVAC_AQS,
                    MbCanKnownVehiclePropertyId.HVAC_PM25_MONITORING -> {
                        val decoded = if (raw == 2) MbCanBinaryState.On else if (raw == 1) MbCanBinaryState.Off else MbCanBinaryState.Unknown
                        _hvacPm25State.value = decoded
                    }
                    MbCanKnownVehiclePropertyId.HVAC_FAN_SPEED -> {
                        UniversalCanRepository.updateHvacFanSpeedRaw(raw)
                    }
                    MbCanKnownVehiclePropertyId.HVAC_FAN_DIRECTION -> {
                        UniversalCanRepository.updateHvacFanDirectionRaw(raw)
                        stateEngine.applyHvacDefrosterFrontCandidate(
                            MbCanSignalStateEngine.decodeHvacFrontDefrostMbCanRaw(raw)
                        )
                    }
                    MbCanKnownVehiclePropertyId.HVAC_TEMPERATURE -> {
                        val deg = decodeHvacTemperatureRaw(raw)
                        if (deg != null) {
                            CanDataRepository.updateClimateSetTemperature1(deg)
                        }
                    }
                    MbCanKnownVehiclePropertyId.HVAC_FR_TEMPERATURE -> {
                        val deg = decodeHvacTemperatureRaw(raw)
                        if (deg != null) {
                            CanDataRepository.updateClimateSetTemperature2(deg)
                        }
                    }
                    MbCanKnownVehiclePropertyId.CHG_WIRELESS_SWITCH ->
                        stateEngine.applyWirelessChargingCandidate(
                            MbCanSignalStateEngine.decodeWirelessChargingRaw(raw)
                        )
                    MbCanKnownVehiclePropertyId.TJA_ICA ->
                        stateEngine.applyTjaIcaCandidate(
                            MbCanSignalStateEngine.decodeTjaIcaRaw(raw)
                        )
                    MbCanKnownVehiclePropertyId.AVH_SWITCH ->
                        _avhState.value = MbCanSignalStateEngine.decodeSteeringWheelHeatRaw(raw)
                    MbCanKnownVehiclePropertyId.HDC_SWITCH ->
                        _hdcState.value = MbCanSignalStateEngine.decodeSteeringWheelHeatRaw(raw)
                    MbCanKnownVehiclePropertyId.ESC_OFF_SWITCH ->
                        _espOffState.value = MbCanSignalStateEngine.decodeSteeringWheelHeatRaw(raw)
                    MbCanKnownVehiclePropertyId.VEHICLE_TSR_SWITCH ->
                        _slaOnOffState.value = SlaSpeedLimitDomain.decodeSlaOnOffRaw(raw)
                    MbCanKnownVehiclePropertyId.LAS_MODE_SELECTION ->
                        updateLasModeRaw(raw)
                    MbCanKnownVehiclePropertyId.ACC_TIME_GAP_SET ->
                        _accTimeGap.holdLastKnown(CarSettingsAdasDomain.decodeAccTimeGapRequest(raw))
                    MbCanKnownVehiclePropertyId.HMA_SWITCH ->
                        _hmaState.value = MbCanSignalStateEngine.decodeSteeringWheelHeatRaw(raw)
                    MbCanKnownVehiclePropertyId.BSD_SWITCH ->
                        applyAdasBinaryRaw(raw, _bsdState)
                    MbCanKnownVehiclePropertyId.DOW_SWITCH ->
                        applyAdasBinaryRaw(raw, _dowState)
                    MbCanKnownVehiclePropertyId.FCW_SWITCH ->
                        applyAdasBinaryRaw(raw, _fcwState)
                    MbCanKnownVehiclePropertyId.FCW_OPTION ->
                        _fcwSensitivity.holdLastKnown(CarSettingsAdasDomain.decodeFcwSensitivityMbCan(raw))
                    MbCanKnownVehiclePropertyId.LAS_SENSITIVITY_LEVEL ->
                        _ldwSensitivity.holdLastKnown(CarSettingsAdasDomain.decodeLdwSensitivityMbCan(raw))
                    MbCanKnownVehiclePropertyId.LIGHT_CONTROL ->
                        _headlightModeRaw.holdLastKnown(raw.takeIf { it in 1..4 })
                    MbCanKnownVehiclePropertyId.REAR_FOG_LIGHT ->
                        _rearFogState.value = decodeRearFogMbCanRaw(raw)
                    MbCanKnownVehiclePropertyId.SUNSHADE_POS ->
                        applyShadeRoofCfgPush(item, raw)
                    MbCanKnownVehiclePropertyId.SUNROOF_CONTROL ->
                        applyShadeRoofCfgPush(item, raw)
                    MbCanKnownVehiclePropertyId.HVAC_CUSTOM ->
                        _hvacCustomMode.holdLastKnown(HvacCustomMode.fromMbCanRaw(raw))
                    MbCanKnownVehiclePropertyId.HVAC_AC_MAX ->
                        _hvacAcMaxState.value = MbCanSignalStateEngine.decodeSteeringWheelHeatRaw(raw)
                    MbCanKnownVehiclePropertyId.FRAGRANCE_SWITCH ->
                        _fragranceSwitchState.value = MbCanSignalStateEngine.decodeSteeringWheelHeatRaw(raw)
                    MbCanKnownVehiclePropertyId.FRAGRANCE_SMELL ->
                        _fragranceSmell.holdLastKnown(raw.takeIf { it in 1..3 })
                    MbCanKnownVehiclePropertyId.FRAGRANCE_CONCENTRATION ->
                        _fragranceConcentration.holdLastKnown(raw.takeIf { it in 1..3 })
                    MbCanKnownVehiclePropertyId.POWER_FIRST_BREATH ->
                        _firstBlowingState.value = MbCanSignalStateEngine.decodeSteeringWheelHeatRaw(raw)
                    MbCanKnownVehiclePropertyId.BT_REDUCED_WIND_SPEED ->
                        _btReduceFanState.value = MbCanSignalStateEngine.decodeSteeringWheelHeatRaw(raw)
                    MbCanKnownVehiclePropertyId.HVAC_VENTILATION_AUTO_SWITCH ->
                        _autoVentilationState.value = MbCanSignalStateEngine.decodeSteeringWheelHeatRaw(raw)
                    MbCanKnownVehiclePropertyId.HUD_SWITCH ->
                        _hudSwitchState.value = MbCanSignalStateEngine.decodeSteeringWheelHeatRaw(raw)
                    MbCanKnownVehiclePropertyId.HUD_HEIGHT ->
                        _hudHeight.holdLastKnown(raw.takeIf { it in 1..10 })
                    MbCanKnownVehiclePropertyId.HUD_BRIGHTNESS ->
                        _hudBrightness.holdLastKnown(raw.takeIf { it in 1..10 })
                    MbCanKnownVehiclePropertyId.HUD_DISPLAY_MODE ->
                        _hudDisplayMode.holdLastKnown(raw.takeIf { it in 1..2 })
                    MbCanKnownVehiclePropertyId.HUD_AUTO_BRIGHTNESS ->
                        _hudAutoBrightnessState.value = MbCanSignalStateEngine.decodeSteeringWheelHeatRaw(raw)
                    MbCanKnownVehiclePropertyId.ICM_BRIGHTNESS_MODE ->
                        _icmBrightnessMode.holdLastKnown(raw.takeIf { it in 0..1 })
                    MbCanKnownVehiclePropertyId.ICM_BRIGHTNESS_MANUAL ->
                        _icmManualBrightness.holdLastKnown(raw.takeIf { it in 1..10 })
                    MbCanKnownVehiclePropertyId.OVERSPEED_ALARM_SET ->
                        _overspeedAlarmKmh.holdLastKnown(CarSettingsHudDomain.decodeOverspeedKmh(raw))
                    in carSettingsCfgVehicleIds -> applyCarSettingsVehicleCfgPush(item, raw)
                    in ambientLightCfgVehicleIds -> applyAmbientLightRaw(item, raw)
                    MbCanKnownVehiclePropertyId.FRONT_LEFT_SEAT_HEAT_VENT_SWITCH ->
                        stateEngine.applySeatCandidate(
                            MbCanSeatSlot.FrontLeft,
                            MbCanSignalStateEngine.decodeSeatModeRaw(raw)
                        )
                    MbCanKnownVehiclePropertyId.FRONT_RIGHT_SEAT_HEAT_VENT_SWITCH ->
                        stateEngine.applySeatCandidate(
                            MbCanSeatSlot.FrontRight,
                            MbCanSignalStateEngine.decodeSeatModeRaw(raw)
                        )
                    MbCanKnownVehiclePropertyId.REAR_LEFT_SEAT_HEAT_SWITCH ->
                        stateEngine.applySeatCandidate(
                            MbCanSeatSlot.RearLeft,
                            MbCanSignalStateEngine.decodeRearSeatHeatRaw(raw)
                        )
                    MbCanKnownVehiclePropertyId.REAR_RIGHT_SEAT_HEAT_SWITCH ->
                        stateEngine.applySeatCandidate(
                            MbCanSeatSlot.RearRight,
                            MbCanSignalStateEngine.decodeRearSeatHeatRaw(raw)
                        )
                }
            }
        }
    }

    /**
     * [eMBCAN_CFG_AUDIO] push ([IMBCmdListener.onCmdChanged]); [item] is [com.mengbo.mbCan.defines.MBAudioProperty] id.
     */
    fun scheduleAudioCfgPush(_modular: Int, item: Int, value: Int) {
        when (item) {
            MbCanKnownAudioPropertyId.SOURCE,
            MbCanKnownAudioPropertyId.VOLUME,
            MbCanKnownAudioPropertyId.VOLUME_SPEED,
            MbCanKnownAudioPropertyId.VOLUME_KEY,
            MbCanKnownAudioPropertyId.VOLUME_RADAR,
            MbCanKnownAudioPropertyId.EQ_MODE,
            MbCanKnownAudioPropertyId.EQ_BAND_BASS,
            MbCanKnownAudioPropertyId.EQ_BAND_MIDDLE,
            MbCanKnownAudioPropertyId.EQ_BAND_TREBLE,
            MbCanKnownAudioPropertyId.BALANCE,
            MbCanKnownAudioPropertyId.FADER -> Unit
            else -> return
        }
        synchronized(pendingAudioPushes) {
            if (pendingAudioPushes[item] == value) return
            pendingAudioPushes[item] = value
        }
        recordPushDebugEvent("cfg_audio/$item", "raw=$value")
        synchronized(audioPushScheduleLock) {
            if (audioPushFlushScheduled) return
            audioPushFlushScheduled = true
        }
        cfgPushHandler.postDelayed(flushAudioCfgPushesRunnable, PUSH_STATE_COALESCE_MS)
    }

    /**
     * Called from [MbCanEngineFacade.registerSettingsTelemetryBridge] push callback.
     */
    fun scheduleEngineRpmPush(rpm: Float?) {
        val next = rpm?.coerceAtLeast(0f)
        synchronized(telemetryPushLock) {
            if (pendingTelemetryPushes[MbCanSignal.EngineRpm] == next) return
            pendingTelemetryPushes[MbCanSignal.EngineRpm] = next
            if (!telemetryPushFlushScheduled) {
                telemetryPushFlushScheduled = true
                cfgPushHandler.postDelayed(flushTelemetryPushesRunnable, PUSH_STATE_COALESCE_MS)
            }
        }
        recordPushDebugEvent("telemetry/engine_rpm", "raw=$rpm")
    }

    /**
     * Called from [MbCanEngineFacade.registerSettingsTelemetryBridge] push callback.
     */
    fun scheduleEngineTemperaturePush(temperature: Float?) {
        synchronized(telemetryPushLock) {
            if (pendingTelemetryPushes[MbCanSignal.EngineTemperature] == temperature) return
            pendingTelemetryPushes[MbCanSignal.EngineTemperature] = temperature
            if (!telemetryPushFlushScheduled) {
                telemetryPushFlushScheduled = true
                cfgPushHandler.postDelayed(flushTelemetryPushesRunnable, PUSH_STATE_COALESCE_MS)
            }
        }
        recordPushDebugEvent("telemetry/engine_temp", "raw=$temperature")
    }

    /**
     * Called from [MbCanEngineFacade.registerSettingsTelemetryBridge] push callback.
     */
    fun scheduleCarSpeedPush(speed: Float?) {
        val next = speed?.coerceAtLeast(0f)
        synchronized(telemetryPushLock) {
            if (pendingTelemetryPushes[MbCanSignal.CarSpeed] == next) return
            pendingTelemetryPushes[MbCanSignal.CarSpeed] = next
            if (!telemetryPushFlushScheduled) {
                telemetryPushFlushScheduled = true
                cfgPushHandler.postDelayed(flushTelemetryPushesRunnable, PUSH_STATE_COALESCE_MS)
            }
        }
        recordPushDebugEvent("telemetry/car_speed", "raw=$speed")
    }

    private fun flushPendingAudioPushes() {
        synchronized(audioPushScheduleLock) {
            audioPushFlushScheduled = false
        }
        val scope = boundScope ?: return
        val snapshot = synchronized(pendingAudioPushes) {
            if (pendingAudioPushes.isEmpty()) return
            pendingAudioPushes.toMap().also { pendingAudioPushes.clear() }
        }
        scope.launch(stateApplyDispatcher) {
            for ((item, raw) in snapshot) {
                when (item) {
                    MbCanKnownAudioPropertyId.SOURCE -> _audioSourceState.value = raw
                    MbCanKnownAudioPropertyId.VOLUME -> applyAudioVolumeRaw(raw)
                    MbCanKnownAudioPropertyId.VOLUME_SPEED -> {
                        val mode = CarSettingsAudioDomain.decodeVolumeSpeedMbCan(raw)
                        _audioVolumeSpeedModeState.holdLastKnown(mode)
                        stateEngine.applyVolumeSpeedCandidate(
                            mode?.let(MbCanSignalStateEngine::decodeVolumeSpeedRaw) ?: MbCanBinaryState.Unknown
                        )
                    }
                    MbCanKnownAudioPropertyId.VOLUME_KEY ->
                        _audioKeyToneVolume.holdLastKnown(raw.takeIf { it in 0..3 })
                    MbCanKnownAudioPropertyId.VOLUME_RADAR ->
                        _audioRadarAlarmVolume.holdLastKnown(raw.takeIf { it in 1..3 })
                    MbCanKnownAudioPropertyId.EQ_MODE ->
                        _audioEqMode.holdLastKnown(CarSettingsAudioDomain.decodeEqMode(raw))
                    MbCanKnownAudioPropertyId.EQ_BAND_BASS ->
                        _audioEqBass.holdLastKnown(CarSettingsAudioDomain.decodeEqBand(raw))
                    MbCanKnownAudioPropertyId.EQ_BAND_MIDDLE ->
                        _audioEqMiddle.holdLastKnown(CarSettingsAudioDomain.decodeEqBand(raw))
                    MbCanKnownAudioPropertyId.EQ_BAND_TREBLE ->
                        _audioEqTreble.holdLastKnown(CarSettingsAudioDomain.decodeEqBand(raw))
                    MbCanKnownAudioPropertyId.BALANCE ->
                        _audioBalance.holdLastKnown(CarSettingsAudioDomain.decodeBalanceFader(raw))
                    MbCanKnownAudioPropertyId.FADER ->
                        _audioFader.holdLastKnown(CarSettingsAudioDomain.decodeBalanceFader(raw))
                }
            }
        }
    }

    private fun flushPendingTelemetryPushes() {
        val snapshot = synchronized(telemetryPushLock) {
            telemetryPushFlushScheduled = false
            if (pendingTelemetryPushes.isEmpty()) return
            if (boundScope == null) return
            pendingTelemetryPushes.toMap().also { pendingTelemetryPushes.clear() }
        }
        val scope = boundScope ?: return
        scope.launch(stateApplyDispatcher) {
            snapshot.forEach { (signal, value) ->
                when (signal) {
                    MbCanSignal.EngineRpm -> {
                        val current = _engineRpmState.value
                        if (current == null || value == null || kotlin.math.abs(current - value) >= 15f) {
                            _engineRpmState.value = value
                        }
                    }
                    MbCanSignal.EngineTemperature -> {
                        val current = _engineTemperatureState.value
                        if (current == null || value == null || kotlin.math.abs(current - value) >= 0.5f) {
                            _engineTemperatureState.value = value
                        }
                    }
                    MbCanSignal.CarSpeed -> {
                        val current = _carSpeedState.value
                        if (current == null || value == null || kotlin.math.abs(current - value) >= 0.5f || (value == 0f && current != 0f)) {
                            _carSpeedState.value = value
                        }
                    }
                    else -> Unit
                }
            }
        }
    }

    private fun recordPushDebugEvent(key: String, sample: String) {
        synchronized(pendingPushDebugByKey) {
            val prev = pendingPushDebugByKey[key]
            val nextCount = (prev?.first ?: 0) + 1
            pendingPushDebugByKey[key] = nextCount to sample
            if (pushDebugFlushScheduled) return
            pushDebugFlushScheduled = true
        }
        cfgPushHandler.postDelayed(flushPushDebugRunnable, PUSH_DEBUG_LOG_COALESCE_MS)
    }

    private fun flushPendingPushDebugLogs() {
        val snapshot = synchronized(pendingPushDebugByKey) {
            pushDebugFlushScheduled = false
            if (pendingPushDebugByKey.isEmpty()) return
            pendingPushDebugByKey.toMap().also { pendingPushDebugByKey.clear() }
        }
        val body = snapshot.entries.joinToString("; ") { (key, payload) ->
            "$key count=${payload.first} last=${payload.second}"
        }
        MbCanDiagnostics.log("DEBUG", "push_coalesced[$body]")
    }

    suspend fun setSourceWidgetKeys(sourceId: String, widgetKeys: Set<String>) {
        cancelDebouncedClearSource(sourceId)
        val signals = widgetKeys.mapNotNull { key ->
            widgetKeyToSignal(UniversalCanRepository.normalizeWidgetDataKey(key))
        }.toSet()
        val changed = sourceMutex.withLock {
            val existing = sourceSignals[sourceId]
            if (signals.isEmpty()) {
                if (existing != null) {
                    sourceSignals.remove(sourceId)
                    true
                } else false
            } else {
                if (existing != signals) {
                    sourceSignals[sourceId] = signals
                    true
                } else false
            }
        }
        if (!changed) return

        MbCanDiagnostics.log(
            "DEBUG",
            "setSourceWidgetKeys source=$sourceId widgetKeys=${widgetKeys.joinToString()} signals=${signals.joinToString()}"
        )
        scheduleReapplyAllInterests()
    }

    /**
     * Registers mbCAN interest for a UI surface by explicit [MbCanSignal]s (no widget-key indirection).
     * Merged with widget-derived interests in [reapplyAllInterests].
     */
    suspend fun setSourceSignals(sourceId: String, signals: Set<MbCanSignal>) {
        cancelDebouncedClearSource(sourceId)
        val changed = sourceMutex.withLock {
            val existing = sourceSignals[sourceId]
            if (signals.isEmpty()) {
                if (existing != null) {
                    sourceSignals.remove(sourceId)
                    true
                } else false
            } else {
                if (existing != signals) {
                    sourceSignals[sourceId] = signals
                    true
                } else false
            }
        }
        if (!changed) return

        MbCanDiagnostics.log(
            "DEBUG",
            "setSourceSignals source=$sourceId signals=${signals.joinToString()}"
        )
        scheduleReapplyAllInterests()
    }

    suspend fun clearSource(sourceId: String) {
        val changed = sourceMutex.withLock {
            sourceSignals.remove(sourceId) != null
        }
        if (!changed) return
        MbCanDiagnostics.log("DEBUG", "clearSource source=$sourceId")
        scheduleReapplyAllInterests()
    }

    suspend fun execute(command: MbCanCommand): MbCanCommandResult {
        MbCanDiagnostics.log("DEBUG", "execute command=$command")
        ensureMbCanReadyIfNeeded()
        return when (command) {
            is MbCanCommand.ToggleProperty -> executeToggleViaRegistry(command.propertyId)
            is MbCanCommand.SetProperty -> executeSetViaRegistry(command.propertyId, command.value)
            is MbCanCommand.ToggleAudioProperty -> executeToggleAudioViaRegistry(command.propertyId)
            is MbCanCommand.SetAudioProperty -> executeSetAudioViaRegistry(command.propertyId, command.value)
            is MbCanCommand.SetFcwEnabled -> executeSetFcwEnabled(command.enabled)
            is MbCanCommand.RefreshSignal -> {
                refreshSignal(command.signal)
                MbCanCommandResult(true, "Refresh requested")
            }
        }.also { result ->
            android.util.Log.i("TBoxCan", "execute $command -> ok=${result.success} msg=${result.message}")
        }
    }

    suspend fun refreshSignalsNow(signals: Collection<MbCanSignal>) {
        val unique = signals.distinct()
        if (unique.isEmpty()) return
        ensureMbCanReadyIfNeeded()
        unique.forEach { refreshSignal(it) }
    }

    suspend fun setSlaRecognitionEnabled(enabled: Boolean): MbCanCommandResult {
        return execute(
            MbCanCommand.SetProperty(
                MbCanKnownVehiclePropertyId.VEHICLE_TSR_SWITCH,
                SlaSpeedLimitDomain.encodeSlaSwitchOn(enabled),
            )
        )
    }

    private suspend fun executeSetFcwEnabled(enabled: Boolean): MbCanCommandResult {
        val value = if (enabled) 2 else 1
        val ids = listOf(
            MbCanKnownVehiclePropertyId.FCW_SWITCH,
            MbCanKnownVehiclePropertyId.ACC_AUTOBRAKE_SW,
            MbCanKnownVehiclePropertyId.SAFE_DISTANCE_WARNING,
        )
        val results = ids.map { executeSetViaRegistry(it, value) }
        refreshSignal(MbCanSignal.Fcw)
        val ok = results.all { it.success }
        return MbCanCommandResult(
            success = ok,
            message = "FCW/AEB/distance warning updated",
            appliedValue = if (ok) value else null,
        )
    }

    private suspend fun executeToggleViaRegistry(propertyId: Int): MbCanCommandResult {
        MbCanDiagnostics.log("DEBUG", "executeToggleProperty propertyId=$propertyId")
        val spec = MbCanCommandRegistry.get(propertyId)
            ?: return MbCanCommandResult(false, "No command policy for propertyId=$propertyId")
        if (availability.value !is MbCanAvailability.Available) {
            return MbCanCommandResult(false, "mbCAN unavailable")
        }
        val target = when (val policy = spec.policy) {
            is MbCanCommandPolicy.ToggleHvacFrontDefrost -> {
                val current = MbCanEngineFacade.canGetVehicleParam(propertyId)
                    ?: return MbCanCommandResult(false, "Pre-read failed")
                        .also {
                            MbCanDiagnostics.log("ERROR", "toggle pre-read failed propertyId=$propertyId")
                        }
                MbCanSignalStateEngine.resolveHvacFrontDefrostMbCanToggleTarget(current)
            }
            is MbCanCommandPolicy.ToggleBinary -> {
                val current = MbCanEngineFacade.canGetVehicleParam(propertyId)
                when (current) {
                    policy.onValue -> policy.offValue
                    policy.offValue -> policy.onValue
                    else -> {
                        when (latestBinaryState(propertyId)) {
                            MbCanBinaryState.On -> policy.offValue
                            MbCanBinaryState.Off -> policy.onValue
                            else -> policy.unknownFallbackValue
                        }
                    }
                }
            }
            else -> return MbCanCommandResult(false, "Toggle unsupported by policy for propertyId=$propertyId")
        }
        MbCanDiagnostics.log("DEBUG", "toggle target=$target propertyId=$propertyId")
        return applySetAndVerify(spec, target)
    }

    private suspend fun executeSetViaRegistry(propertyId: Int, value: Int): MbCanCommandResult {
        MbCanDiagnostics.log("DEBUG", "executeSetProperty propertyId=$propertyId value=$value")
        val spec = MbCanCommandRegistry.get(propertyId)
            ?: return MbCanCommandResult(false, "No command policy for propertyId=$propertyId")
        val isAllowed = when (val policy = spec.policy) {
            is MbCanCommandPolicy.SetExact -> value in policy.allowedValues
            is MbCanCommandPolicy.SetRange -> value in policy.allowedValues
            // Explicit on/off writes are valid for binary toggles (e.g. fog-light / FCW / ambient switches).
            is MbCanCommandPolicy.ToggleBinary -> value == policy.offValue || value == policy.onValue
            // Allow explicit blow-mode writes (cycle) while keeping toggle policy for front defrost.
            is MbCanCommandPolicy.ToggleHvacFrontDefrost -> value in setOf(
                MbCanKnownVehiclePropertyId.HVAC_FAN_DIRECTION_FACE,
                MbCanKnownVehiclePropertyId.HVAC_FAN_DIRECTION_FOOT,
                MbCanKnownVehiclePropertyId.HVAC_FAN_DIRECTION_FACE_FOOT,
                MbCanKnownVehiclePropertyId.HVAC_FAN_DIRECTION_DEFROST,
                MbCanKnownVehiclePropertyId.HVAC_FAN_DIRECTION_DEFROST_FOOT,
                MbCanKnownVehiclePropertyId.HVAC_FAN_DIRECTION_VHAL_FACE,
                MbCanKnownVehiclePropertyId.HVAC_FAN_DIRECTION_VHAL_DEFROST_FOOT,
                MbCanKnownVehiclePropertyId.HVAC_FAN_DIRECTION_VHAL_DEFROST,
                1, 2,
            )
            is MbCanCommandPolicy.SetWindowPosition ->
                BodyComfortWrite.isAllowedWindowValue(value, android10 = false)
            else -> return MbCanCommandResult(false, "Set unsupported by policy for propertyId=$propertyId")
        }
        if (!isAllowed) {
            return MbCanCommandResult(false, "Value $value is not allowed for propertyId=$propertyId")
        }
        if (availability.value !is MbCanAvailability.Available) {
            return MbCanCommandResult(false, "mbCAN unavailable")
        }
        return applySetAndVerify(spec, value)
    }

    private suspend fun applySetAndVerify(spec: MbCanCommandSpec, targetValue: Int): MbCanCommandResult {
        val propertyId = spec.propertyId
        val setResult = if (spec.policy is MbCanCommandPolicy.SetWindowPosition) {
            val bytes = BodyComfortWrite.a9WindowBytes(propertyId, targetValue)
            MbCanEngineFacade.canSetWindowStatus(bytes.fr, bytes.fl, bytes.rr, bytes.rl)
        } else {
            MbCanEngineFacade.canSetVehicleParam(propertyId, targetValue)
        } ?: return MbCanCommandResult(false, "Set command failed")
            .also {
                MbCanDiagnostics.log("ERROR", "set failed propertyId=$propertyId value=$targetValue")
            }
        MbCanDiagnostics.log("DEBUG", "set result=$setResult propertyId=$propertyId value=$targetValue")
        if (setResult >= 0 && propertyId in MFS_CRUISE_PULSE_PROPERTIES) {
            delay(POST_MFS_CRUISE_PULSE_DELAY_MS)
            return MbCanCommandResult(true, "MFS pulse set result: $setResult", appliedValue = targetValue)
        }
        var verified = setResult >= 0
        if (setResult >= 0) {
            when (propertyId) {
                MbCanKnownVehiclePropertyId.VEHICLE_DRIVEMODE -> _carSettingsDriveMode.value = targetValue
                MbCanKnownVehiclePropertyId.VEHICLE_DRIVEMODE_6DCT_WET -> _carSettingsDriveMode6dctWet.value = targetValue
                MbCanKnownVehiclePropertyId.LAS_MODE_SELECTION -> updateLasModeRaw(targetValue)
                MbCanKnownVehiclePropertyId.ACC_TIME_GAP_SET ->
                    _accTimeGap.holdLastKnown(CarSettingsAdasDomain.decodeAccTimeGapRequest(targetValue))
                MbCanKnownVehiclePropertyId.HVAC_AQS,
                MbCanKnownVehiclePropertyId.HVAC_PM25_MONITORING -> {
                    val state = if (targetValue == 2) MbCanBinaryState.On else MbCanBinaryState.Off
                    _hvacPm25State.value = state
                    Android10VhalRepository.updateHvacPm25StateFromCan(state)
                }
            }
            spec.refreshSignal?.let { MbCanJobManager.requestBurst(it) }
            if (!BodyComfortWrite.skipsPostSetVerify(propertyId)) {
                delay(POST_COMMAND_VERIFY_DELAY_MS)
                val after = MbCanEngineFacade.canGetVehicleParam(propertyId)
                MbCanDiagnostics.log("DEBUG", "set verify propertyId=$propertyId after=$after")
                if (propertyId == MbCanKnownVehiclePropertyId.FRONT_WINDSCREEN_HEAT_SWITCH) {
                    verified = confirmFrontWindscreenHeatSet(targetValue, after)
                }
                spec.refreshSignal?.let { refreshSignal(it) }
            }
        }
        return MbCanCommandResult(verified, "Set result: $setResult", appliedValue = if (verified) targetValue else null)
    }

    private suspend fun confirmFrontWindscreenHeatSet(targetValue: Int, initialValue: Int?): Boolean {
        if (initialValue == targetValue) return true
        MbCanDiagnostics.log(
            "WARN",
            "front windscreen heat rejected target=$targetValue after=$initialValue; retrying"
        )
        delay(FRONT_WINDSCREEN_HEAT_RETRY_DELAY_MS)
        val retryResult = MbCanEngineFacade.canSetVehicleParam(
            MbCanKnownVehiclePropertyId.FRONT_WINDSCREEN_HEAT_SWITCH,
            targetValue
        )
        MbCanDiagnostics.log("DEBUG", "front windscreen heat retry result=$retryResult target=$targetValue")
        if (retryResult == null || retryResult < 0) return false
        delay(POST_COMMAND_VERIFY_DELAY_MS)
        val afterRetry = MbCanEngineFacade.canGetVehicleParam(
            MbCanKnownVehiclePropertyId.FRONT_WINDSCREEN_HEAT_SWITCH
        )
        MbCanDiagnostics.log("DEBUG", "front windscreen heat retry verify after=$afterRetry")
        return afterRetry == targetValue
    }

    private suspend fun executeToggleAudioViaRegistry(propertyId: Int): MbCanCommandResult {
        MbCanDiagnostics.log("DEBUG", "executeToggleAudioProperty propertyId=$propertyId")
        val spec = MbCanAudioCommandRegistry.get(propertyId)
            ?: return MbCanCommandResult(false, "No audio command policy for propertyId=$propertyId")
        val policy = spec.policy as? MbCanCommandPolicy.ToggleBinary
            ?: return MbCanCommandResult(false, "Toggle unsupported for audio propertyId=$propertyId")
        if (availability.value !is MbCanAvailability.Available) {
            return MbCanCommandResult(false, "mbCAN unavailable")
        }
        val current = MbCanEngineFacade.canGetAudioParam(propertyId)
            ?: return MbCanCommandResult(false, "Pre-read failed")
                .also { MbCanDiagnostics.log("ERROR", "audio toggle pre-read failed propertyId=$propertyId") }
        val target = when (current) {
            policy.onValue -> policy.offValue
            policy.offValue -> policy.onValue
            else -> policy.unknownFallbackValue
        }
        MbCanDiagnostics.log("DEBUG", "audio toggle pre-read current=$current target=$target propertyId=$propertyId")
        return applyAudioSetAndVerify(spec, target)
    }

    private suspend fun executeSetAudioViaRegistry(propertyId: Int, value: Int): MbCanCommandResult {
        MbCanDiagnostics.log("DEBUG", "executeSetAudioProperty propertyId=$propertyId value=$value")
        val spec = MbCanAudioCommandRegistry.get(propertyId)
            ?: return MbCanCommandResult(false, "No audio command policy for propertyId=$propertyId")
        val isAllowed = when (val policy = spec.policy) {
            is MbCanCommandPolicy.SetExact -> value in policy.allowedValues
            is MbCanCommandPolicy.SetRange -> value in policy.allowedValues
            else -> return MbCanCommandResult(false, "Set unsupported for audio propertyId=$propertyId")
        }
        if (!isAllowed) {
            return MbCanCommandResult(false, "Value $value is not allowed for audio propertyId=$propertyId")
        }
        if (availability.value !is MbCanAvailability.Available) {
            return MbCanCommandResult(false, "mbCAN unavailable")
        }
        val encodedValue = when (propertyId) {
            MbCanKnownAudioPropertyId.VOLUME_SPEED -> CarSettingsAudioDomain.encodeVolumeSpeedMbCan(value)
            MbCanKnownAudioPropertyId.EQ_BAND_BASS,
            MbCanKnownAudioPropertyId.EQ_BAND_MIDDLE,
            MbCanKnownAudioPropertyId.EQ_BAND_TREBLE -> CarSettingsAudioDomain.encodeEqBand(value)
            MbCanKnownAudioPropertyId.BALANCE,
            MbCanKnownAudioPropertyId.FADER -> CarSettingsAudioDomain.encodeBalanceFader(value)
            else -> value
        } ?: return MbCanCommandResult(false, "Value $value cannot be encoded for audio propertyId=$propertyId")
        val result = applyAudioSetAndVerify(spec, encodedValue)
        return if (result.success) result.copy(appliedValue = value) else result
    }

    private suspend fun applyAudioSetAndVerify(spec: MbCanAudioCommandSpec, targetValue: Int): MbCanCommandResult {
        val propertyId = spec.propertyId
        val setResult = MbCanEngineFacade.canSetAudioParam(propertyId, targetValue)
            ?: return MbCanCommandResult(false, "Set audio command failed")
                .also { MbCanDiagnostics.log("ERROR", "audio set failed propertyId=$propertyId value=$targetValue") }
        MbCanDiagnostics.log("DEBUG", "audio set result=$setResult propertyId=$propertyId value=$targetValue")
        if (setResult >= 0) {
            spec.refreshSignal?.let { MbCanJobManager.requestBurst(it) }
            delay(POST_COMMAND_VERIFY_DELAY_MS)
            val after = MbCanEngineFacade.canGetAudioParam(propertyId)
            MbCanDiagnostics.log("DEBUG", "audio set verify propertyId=$propertyId after=$after")
            spec.refreshSignal?.let { refreshSignal(it) }
        }
        val ok = setResult >= 0
        return MbCanCommandResult(ok, "Set result: $setResult", appliedValue = if (ok) targetValue else null)
    }

    suspend fun refreshSignal(signal: MbCanSignal) {
        when (signal) {
            MbCanSignal.SteeringWheelHeat -> refreshSteeringWheelHeat()
            MbCanSignal.WiperMaintenance -> refreshWiperMaintenance()
            MbCanSignal.ParkingRadar -> refreshParkingRadar()
            MbCanSignal.FrontWindscreenHeat -> refreshFrontWindscreenHeat()
            MbCanSignal.HvacDefroster -> refreshHvacDefroster()
            MbCanSignal.HvacAirRecirculation -> refreshHvacAirRecirculation()
            MbCanSignal.HvacAcPower -> refreshHvacAcPower()
            MbCanSignal.HvacAutoState -> refreshHvacAutoState()
            MbCanSignal.HvacSync -> refreshHvacSyncState()
            MbCanSignal.HvacDefrosterFront -> refreshHvacDefrosterFront()
            MbCanSignal.HvacPm25 -> refreshHvacPm25()
            MbCanSignal.WirelessChargingSwitch -> refreshWirelessCharging()
            MbCanSignal.WirelessChargingStatus -> refreshWpcStatus()
            MbCanSignal.TjaIca -> refreshTjaIca()
            MbCanSignal.CarSettingsVehicleParams -> refreshCarSettingsVehicleParams()
            MbCanSignal.AudioSource -> refreshAudioSource()
            MbCanSignal.AudioVolume -> refreshAudioVolume()
            MbCanSignal.AudioVolumeSpeed -> refreshAudioVolumeSpeed()
            MbCanSignal.AudioKeyToneVolume,
            MbCanSignal.AudioRadarAlarmVolume -> refreshAudioAlertVolumes()
            MbCanSignal.AudioEqMode,
            MbCanSignal.AudioEqBass,
            MbCanSignal.AudioEqMiddle,
            MbCanSignal.AudioEqTreble,
            MbCanSignal.AudioBalance,
            MbCanSignal.AudioFader -> refreshAudioEqAndBalance()
            MbCanSignal.AvhSwitch -> refreshSimpleBinary(MbCanKnownVehiclePropertyId.AVH_SWITCH, _avhState)
            MbCanSignal.HdcSwitch -> refreshSimpleBinary(MbCanKnownVehiclePropertyId.HDC_SWITCH, _hdcState)
            MbCanSignal.EspOffSwitch -> refreshSimpleBinary(MbCanKnownVehiclePropertyId.ESC_OFF_SWITCH, _espOffState)
            MbCanSignal.SlaSpeedLimit -> refreshSimpleBinary(MbCanKnownVehiclePropertyId.VEHICLE_TSR_SWITCH, _slaOnOffState)
            MbCanSignal.LasModeSelection -> refreshIntVehicleParam(MbCanKnownVehiclePropertyId.LAS_MODE_SELECTION) { updateLasModeRaw(it) }
            MbCanSignal.AccTimeGap -> refreshIntVehicleParam(MbCanKnownVehiclePropertyId.ACC_TIME_GAP_SET) {
                _accTimeGap.holdLastKnown(CarSettingsAdasDomain.decodeAccTimeGapRequest(it))
            }
            MbCanSignal.HmaSwitch -> refreshSimpleBinary(MbCanKnownVehiclePropertyId.HMA_SWITCH, _hmaState)
            MbCanSignal.Bsd -> refreshAdasBinary(MbCanKnownVehiclePropertyId.BSD_SWITCH, _bsdState)
            MbCanSignal.Dow -> refreshAdasBinary(MbCanKnownVehiclePropertyId.DOW_SWITCH, _dowState)
            MbCanSignal.Fcw -> refreshAdasBinary(MbCanKnownVehiclePropertyId.FCW_SWITCH, _fcwState)
            MbCanSignal.FcwSensitivity -> refreshIntVehicleParam(MbCanKnownVehiclePropertyId.FCW_OPTION) {
                _fcwSensitivity.holdLastKnown(CarSettingsAdasDomain.decodeFcwSensitivityMbCan(it))
            }
            MbCanSignal.LdwSensitivity -> refreshIntVehicleParam(MbCanKnownVehiclePropertyId.LAS_SENSITIVITY_LEVEL) {
                _ldwSensitivity.holdLastKnown(CarSettingsAdasDomain.decodeLdwSensitivityMbCan(it))
            }
            MbCanSignal.AutoLock,
            MbCanSignal.AutoUnlock,
            MbCanSignal.FollowMeHome,
            MbCanSignal.DriverUnlockMode,
            MbCanSignal.RemoteLockFeedback,
            MbCanSignal.WiperSensitivity,
            MbCanSignal.RearWiper,
            MbCanSignal.MirrorAutoFold,
            MbCanSignal.LowBeamHeight,
            MbCanSignal.TurnFlashCount -> refreshCertifiedCarSettingsSignal(signal)
            MbCanSignal.LightControl -> refreshIntVehicleParam(MbCanKnownVehiclePropertyId.LIGHT_CONTROL) {
                _headlightModeRaw.holdLastKnown(it.takeIf { v -> v in 1..4 })
            }
            MbCanSignal.RearFogLight -> refreshIntVehicleParam(MbCanKnownVehiclePropertyId.REAR_FOG_LIGHT) {
                _rearFogState.value = decodeRearFogMbCanRaw(it)
            }
            MbCanSignal.AmbientLight -> refreshAmbientLight()
            MbCanSignal.BodyComfort -> refreshBodyComfort()
            MbCanSignal.HvacCustomMode -> refreshIntVehicleParam(MbCanKnownVehiclePropertyId.HVAC_CUSTOM) {
                _hvacCustomMode.holdLastKnown(HvacCustomMode.fromMbCanRaw(it))
            }
            MbCanSignal.HvacAcMax -> refreshSimpleBinary(MbCanKnownVehiclePropertyId.HVAC_AC_MAX, _hvacAcMaxState)
            MbCanSignal.FragranceSwitch -> refreshSimpleBinary(MbCanKnownVehiclePropertyId.FRAGRANCE_SWITCH, _fragranceSwitchState)
            MbCanSignal.FragranceSmell -> refreshIntVehicleParam(MbCanKnownVehiclePropertyId.FRAGRANCE_SMELL) {
                _fragranceSmell.holdLastKnown(it.takeIf { v -> v in 1..3 })
            }
            MbCanSignal.FragranceConcentration -> refreshIntVehicleParam(MbCanKnownVehiclePropertyId.FRAGRANCE_CONCENTRATION) {
                _fragranceConcentration.holdLastKnown(it.takeIf { v -> v in 1..3 })
            }
            MbCanSignal.FirstBlowing -> refreshSimpleBinary(MbCanKnownVehiclePropertyId.POWER_FIRST_BREATH, _firstBlowingState)
            MbCanSignal.BtReduceFan -> refreshSimpleBinary(MbCanKnownVehiclePropertyId.BT_REDUCED_WIND_SPEED, _btReduceFanState)
            MbCanSignal.AutoVentilation -> refreshSimpleBinary(MbCanKnownVehiclePropertyId.HVAC_VENTILATION_AUTO_SWITCH, _autoVentilationState)
            MbCanSignal.HudSwitch -> refreshSimpleBinary(MbCanKnownVehiclePropertyId.HUD_SWITCH, _hudSwitchState)
            MbCanSignal.HudHeight -> refreshIntVehicleParam(MbCanKnownVehiclePropertyId.HUD_HEIGHT) {
                _hudHeight.holdLastKnown(it.takeIf { v -> v in 1..10 })
            }
            MbCanSignal.HudBrightness -> refreshIntVehicleParam(MbCanKnownVehiclePropertyId.HUD_BRIGHTNESS) {
                _hudBrightness.holdLastKnown(it.takeIf { v -> v in 1..10 })
            }
            MbCanSignal.HudDisplayMode -> refreshIntVehicleParam(MbCanKnownVehiclePropertyId.HUD_DISPLAY_MODE) {
                _hudDisplayMode.holdLastKnown(it.takeIf { v -> v in 1..2 })
            }
            MbCanSignal.HudAutoBrightness -> refreshSimpleBinary(MbCanKnownVehiclePropertyId.HUD_AUTO_BRIGHTNESS, _hudAutoBrightnessState)
            MbCanSignal.IcmBrightnessMode -> refreshIntVehicleParam(MbCanKnownVehiclePropertyId.ICM_BRIGHTNESS_MODE) {
                _icmBrightnessMode.holdLastKnown(it.takeIf { v -> v in 0..1 })
            }
            MbCanSignal.IcmManualBrightness -> refreshIntVehicleParam(MbCanKnownVehiclePropertyId.ICM_BRIGHTNESS_MANUAL) {
                _icmManualBrightness.holdLastKnown(it.takeIf { v -> v in 1..10 })
            }
            MbCanSignal.OverspeedAlarm -> refreshIntVehicleParam(MbCanKnownVehiclePropertyId.OVERSPEED_ALARM_SET) {
                _overspeedAlarmKmh.holdLastKnown(CarSettingsHudDomain.decodeOverspeedKmh(it))
            }
            MbCanSignal.FrontLeftSeatMode -> refreshSeatSlot(MbCanSeatSlot.FrontLeft)
            MbCanSignal.FrontRightSeatMode -> refreshSeatSlot(MbCanSeatSlot.FrontRight)
            MbCanSignal.RearLeftSeatMode -> refreshSeatSlot(MbCanSeatSlot.RearLeft)
            MbCanSignal.RearRightSeatMode -> refreshSeatSlot(MbCanSeatSlot.RearRight)
            MbCanSignal.EngineRpm -> refreshEngineRpm()
            MbCanSignal.EngineTemperature -> refreshEngineTemperature()
            MbCanSignal.CarSpeed -> refreshCarSpeed()
            MbCanSignal.SteeringAngle -> refreshSteeringAngle()
        }
    }

    private fun refreshSteeringAngle() {
        // MbCanSignal.SteeringAngle is pushed dynamically via IMBVehicleListener.onSteeringWheel.
        // VEHICLE_PROPERTY_STEERING_MODE (24) is power steering mode (0-6), not steering angle in degrees.
        // Do not overwrite CanDataRepository.steerAngle with property 24.
    }

    private suspend fun refreshBinaryVehicleParam(
        propertyId: Int,
        logName: String,
        decode: (Int) -> MbCanBinaryState,
        applyCandidate: suspend (MbCanBinaryState) -> Unit,
        currentState: () -> MbCanBinaryState,
    ) {
        val (initialized, availability, raw) = withContext(LauncherCpuAffinity.canBusDispatcher) {
            if (!MbCanEngineFacade.isInitialized()) {
                Triple(false, MbCanEngineFacade.probeAvailability(), null)
            } else {
                val avail = MbCanEngineFacade.availability
                val value = if (avail is MbCanAvailability.Available) {
                    MbCanEngineFacade.canGetVehicleParam(propertyId)
                } else {
                    null
                }
                Triple(true, avail, value)
            }
        }
        withContext(stateApplyDispatcher) {
            _availability.value = availability
            if (!initialized) {
                applyCandidate(MbCanBinaryState.Unknown)
                return@withContext
            }
            if (availability !is MbCanAvailability.Available) {
                MbCanDiagnostics.log("WARN", "$logName unavailable=$availability")
                applyCandidate(
                    MbCanBinaryState.Unavailable(
                        reason = (availability as? MbCanAvailability.Unavailable)?.reason ?: "Unavailable"
                    )
                )
                return@withContext
            }
            val decoded = if (raw == null) MbCanBinaryState.Unknown else decode(raw)
            applyCandidate(decoded)
            val afterState = currentState()
            val logEntry = raw to afterState
            if (lastLoggedBinaryRefresh[propertyId] != logEntry) {
                lastLoggedBinaryRefresh[propertyId] = logEntry
                MbCanDiagnostics.log("DEBUG", "$logName raw=$raw state=$afterState")
            }
        }
    }

    private suspend fun refreshSteeringWheelHeat() = refreshBinaryVehicleParam(
        propertyId = MbCanKnownVehiclePropertyId.STEERING_WHEEL_HEAT_SWITCH,
        logName = "refreshSteeringWheelHeat",
        decode = MbCanSignalStateEngine::decodeSteeringWheelHeatRaw,
        applyCandidate = stateEngine::applySteeringCandidate,
        currentState = { _steeringWheelHeatState.value }
    )

    private suspend fun refreshWiperMaintenance() = refreshBinaryVehicleParam(
        propertyId = MbCanKnownVehiclePropertyId.WIPER_MAINTENANCE_SWITCH,
        logName = "refreshWiperMaintenance",
        decode = MbCanSignalStateEngine::decodeSteeringWheelHeatRaw,
        applyCandidate = stateEngine::applyWiperMaintenanceCandidate,
        currentState = { _wiperMaintenanceState.value }
    )

    private suspend fun refreshParkingRadar() = refreshBinaryVehicleParam(
        propertyId = MbCanKnownVehiclePropertyId.PARKING_RADAR_SWITCH,
        logName = "refreshParkingRadar",
        decode = MbCanSignalStateEngine::decodeSteeringWheelHeatRaw,
        applyCandidate = stateEngine::applyParkingRadarCandidate,
        currentState = { _parkingRadarState.value }
    )

    private suspend fun refreshFrontWindscreenHeat() = refreshBinaryVehicleParam(
        propertyId = MbCanKnownVehiclePropertyId.FRONT_WINDSCREEN_HEAT_SWITCH,
        logName = "refreshFrontWindscreenHeat",
        decode = MbCanSignalStateEngine::decodeFrontWindscreenHeatRaw,
        applyCandidate = stateEngine::applyWindshieldHeatCandidate,
        currentState = { _frontWindscreenHeatState.value }
    )

    private suspend fun refreshHvacDefroster() = refreshBinaryVehicleParam(
        propertyId = MbCanKnownVehiclePropertyId.HVAC_DEFROSTER_SWITCH,
        logName = "refreshHvacDefroster",
        decode = MbCanSignalStateEngine::decodeHvacDefrosterRaw,
        applyCandidate = stateEngine::applyHvacDefrosterCandidate,
        currentState = { _hvacDefrosterState.value }
    )

    private suspend fun refreshHvacAirRecirculation() = refreshBinaryVehicleParam(
        propertyId = MbCanKnownVehiclePropertyId.HVAC_AIR_RECIRCULATION,
        logName = "refreshHvacAirRecirculation",
        decode = MbCanSignalStateEngine::decodeHvacAirRecirculationRaw,
        applyCandidate = stateEngine::applyHvacAirRecirculationCandidate,
        currentState = { _hvacAirRecirculationState.value }
    )

    private suspend fun refreshHvacAcPower() = refreshBinaryVehicleParam(
        propertyId = MbCanKnownVehiclePropertyId.HVAC_POWER,
        logName = "refreshHvacAcPower",
        decode = MbCanSignalStateEngine::decodeHvacAcPowerRaw,
        applyCandidate = stateEngine::applyHvacAcPowerCandidate,
        currentState = { _hvacAcPowerState.value }
    )

    private suspend fun refreshHvacAutoState() = refreshBinaryVehicleParam(
        propertyId = MbCanKnownVehiclePropertyId.HVAC_AUTO_STATE,
        logName = "refreshHvacAutoState",
        decode = MbCanSignalStateEngine::decodeHvacAutoStateRaw,
        applyCandidate = stateEngine::applyHvacAutoStateCandidate,
        currentState = { _hvacAutoState.value }
    )

    private suspend fun refreshHvacSyncState() = refreshBinaryVehicleParam(
        propertyId = MbCanKnownVehiclePropertyId.HVAC_SYNC_SWITCH,
        logName = "refreshHvacSyncState",
        decode = MbCanSignalStateEngine::decodeHvacSyncRaw,
        applyCandidate = stateEngine::applyHvacSyncCandidate,
        currentState = { _hvacSyncState.value }
    )

    private suspend fun refreshHvacDefrosterFront() = refreshBinaryVehicleParam(
        propertyId = MbCanKnownVehiclePropertyId.HVAC_FAN_DIRECTION,
        logName = "refreshHvacDefrosterFront",
        decode = MbCanSignalStateEngine::decodeHvacFrontDefrostMbCanRaw,
        applyCandidate = stateEngine::applyHvacDefrosterFrontCandidate,
        currentState = { _hvacDefrosterFrontState.value }
    )

    private suspend fun refreshHvacPm25() {
        val (initialized, availability, raw) = withContext(LauncherCpuAffinity.canBusDispatcher) {
            if (!MbCanEngineFacade.isInitialized()) {
                Triple(false, MbCanEngineFacade.probeAvailability(), null)
            } else {
                val avail = MbCanEngineFacade.availability
                val value = if (avail is MbCanAvailability.Available) {
                    MbCanEngineFacade.canGetVehicleParam(MbCanKnownVehiclePropertyId.HVAC_AQS)
                        ?: MbCanEngineFacade.canGetVehicleParam(MbCanKnownVehiclePropertyId.HVAC_PM25_MONITORING)
                } else {
                    null
                }
                Triple(true, avail, value)
            }
        }
        withContext(stateApplyDispatcher) {
            _availability.value = availability
            if (!initialized) {
                _hvacPm25State.value = MbCanBinaryState.Unknown
                return@withContext
            }
            val decoded = if (raw == 2) MbCanBinaryState.On else if (raw == 1) MbCanBinaryState.Off else MbCanBinaryState.Unknown
            _hvacPm25State.value = decoded
            MbCanDiagnostics.log("DEBUG", "refreshHvacPm25 raw=$raw state=$decoded")
        }
    }

    private suspend fun refreshWirelessCharging() = refreshBinaryVehicleParam(
        propertyId = MbCanKnownVehiclePropertyId.CHG_WIRELESS_SWITCH,
        logName = "refreshWirelessCharging",
        decode = MbCanSignalStateEngine::decodeWirelessChargingRaw,
        applyCandidate = stateEngine::applyWirelessChargingCandidate,
        currentState = { _wirelessChargingState.value }
    )

    private suspend fun refreshWpcStatus() {
        val snapshot = withContext(LauncherCpuAffinity.canBusDispatcher) {
            if (!MbCanEngineFacade.isInitialized() &&
                MbCanEngineFacade.probeAvailability() !is MbCanAvailability.Available
            ) {
                return@withContext null
            }
            MbCanEngineFacade.readWpcStatus()
        } ?: return
        withContext(stateApplyDispatcher) {
            if (_wpcStatus.value != snapshot) {
                vad.dashing.tbox.DiagFileLog.i(
                    "WpcRaw",
                    "poll chargSts=${snapshot.chargStatus} phoneDet=${snapshot.phoneDetectionStatus} " +
                        "fast=${snapshot.superFastCharge} elec=${snapshot.electricity} fod=${snapshot.foreignBodyWarning}",
                )
                _wpcStatus.value = snapshot
            }
        }
    }

    private suspend fun refreshTjaIca() = refreshBinaryVehicleParam(
        propertyId = MbCanKnownVehiclePropertyId.TJA_ICA,
        logName = "refreshTjaIca",
        decode = MbCanSignalStateEngine::decodeTjaIcaRaw,
        applyCandidate = stateEngine::applyTjaIcaCandidate,
        currentState = { _tjaIcaState.value }
    )

    private suspend fun refreshAudioVolumeSpeed() {
        val (initialized, availability, raw) = withContext(LauncherCpuAffinity.canBusDispatcher) {
            if (!MbCanEngineFacade.isInitialized()) {
                Triple(false, MbCanEngineFacade.probeAvailability(), null)
            } else {
                val avail = MbCanEngineFacade.availability
                val value = if (avail is MbCanAvailability.Available) {
                    MbCanEngineFacade.canGetAudioParam(MbCanKnownAudioPropertyId.VOLUME_SPEED)
                } else {
                    null
                }
                Triple(true, avail, value)
            }
        }
        withContext(stateApplyDispatcher) {
            _availability.value = availability
            if (!initialized) {
                _audioVolumeSpeedModeState.value = null
                stateEngine.applyVolumeSpeedCandidate(MbCanBinaryState.Unknown)
                return@withContext
            }
            if (availability !is MbCanAvailability.Available) {
                MbCanDiagnostics.log("WARN", "refreshAudioVolumeSpeed unavailable=$availability")
                _audioVolumeSpeedModeState.value = null
                stateEngine.applyVolumeSpeedCandidate(
                    MbCanBinaryState.Unavailable(
                        reason = (availability as? MbCanAvailability.Unavailable)?.reason ?: "Unavailable"
                    )
                )
                return@withContext
            }
            val mode = raw?.let(CarSettingsAudioDomain::decodeVolumeSpeedMbCan)
            val decoded = mode?.let(MbCanSignalStateEngine::decodeVolumeSpeedRaw) ?: MbCanBinaryState.Unknown
            _audioVolumeSpeedModeState.holdLastKnown(mode)
            stateEngine.applyVolumeSpeedCandidate(decoded)
            MbCanDiagnostics.log(
                "DEBUG",
                "refreshAudioVolumeSpeed raw=$raw mode=${_audioVolumeSpeedModeState.value} " +
                    "state=${_audioVolumeSpeedState.value}"
            )
        }
    }

    fun notifyAudioSourceChanged(source: Int) {
        _audioSourceState.value = source
    }

    private suspend fun refreshAudioSource() {
        val (initialized, availability, raw) = withContext(LauncherCpuAffinity.canBusDispatcher) {
            if (!MbCanEngineFacade.isInitialized()) {
                Triple(false, MbCanEngineFacade.probeAvailability(), null)
            } else {
                val avail = MbCanEngineFacade.availability
                val value = if (avail is MbCanAvailability.Available) {
                    MbCanEngineFacade.canGetAudioParam(MbCanKnownAudioPropertyId.SOURCE)
                } else {
                    null
                }
                Triple(true, avail, value)
            }
        }
        withContext(stateApplyDispatcher) {
            _availability.value = availability
            if (!initialized || availability !is MbCanAvailability.Available) {
                _audioSourceState.value = null
                return@withContext
            }
            _audioSourceState.value = raw
            MbCanDiagnostics.log(
                "DEBUG",
                "refreshAudioSource raw=$raw state=${_audioSourceState.value}"
            )
        }
    }

    private suspend fun refreshAudioVolume() {
        val (initialized, availability, raw) = withContext(LauncherCpuAffinity.canBusDispatcher) {
            if (!MbCanEngineFacade.isInitialized()) {
                Triple(false, MbCanEngineFacade.probeAvailability(), null)
            } else {
                val avail = MbCanEngineFacade.availability
                val value = if (avail is MbCanAvailability.Available) {
                    MbCanEngineFacade.canGetAudioParam(MbCanKnownAudioPropertyId.VOLUME)
                } else {
                    null
                }
                Triple(true, avail, value)
            }
        }
        withContext(stateApplyDispatcher) {
            _availability.value = availability
            if (!initialized) {
                _audioVolumeState.value = null
                return@withContext
            }
            if (availability !is MbCanAvailability.Available) {
                MbCanDiagnostics.log("WARN", "refreshAudioVolume unavailable=$availability")
                _audioVolumeState.value = null
                return@withContext
            }
            applyAudioVolumeRaw(raw)
            MbCanDiagnostics.log(
                "DEBUG",
                "refreshAudioVolume raw=$raw state=${_audioVolumeState.value}"
            )
        }
    }

    private suspend fun refreshEngineRpm() {
        val (initialized, availability, rpm) = withContext(LauncherCpuAffinity.canBusDispatcher) {
            if (!MbCanEngineFacade.isInitialized()) {
                Triple(false, MbCanEngineFacade.probeAvailability(), null)
            } else {
                val avail = MbCanEngineFacade.availability
                val value = if (avail is MbCanAvailability.Available) {
                    MbCanEngineFacade.readVehicleEngineRpm()?.coerceAtLeast(0f)
                } else {
                    null
                }
                Triple(true, avail, value)
            }
        }
        withContext(stateApplyDispatcher) {
            _availability.value = availability
            if (!initialized || availability !is MbCanAvailability.Available) {
                _engineRpmState.value = null
                return@withContext
            }
            _engineRpmState.value = rpm
        }
    }

    private suspend fun refreshEngineTemperature() {
        val (initialized, availability, temp) = withContext(LauncherCpuAffinity.canBusDispatcher) {
            if (!MbCanEngineFacade.isInitialized()) {
                Triple(false, MbCanEngineFacade.probeAvailability(), null)
            } else {
                val avail = MbCanEngineFacade.availability
                val value = if (avail is MbCanAvailability.Available) {
                    MbCanEngineFacade.readVehicleEngineTemperature()
                } else {
                    null
                }
                Triple(true, avail, value)
            }
        }
        withContext(stateApplyDispatcher) {
            _availability.value = availability
            if (!initialized || availability !is MbCanAvailability.Available) {
                _engineTemperatureState.value = null
                return@withContext
            }
            _engineTemperatureState.value = temp
        }
    }

    private suspend fun refreshCarSpeed() {
        val (initialized, availability, newSpeed) = withContext(LauncherCpuAffinity.canBusDispatcher) {
            if (!MbCanEngineFacade.isInitialized()) {
                Triple(false, MbCanEngineFacade.probeAvailability(), null)
            } else {
                val avail = MbCanEngineFacade.availability
                val value = if (avail is MbCanAvailability.Available) {
                    MbCanEngineFacade.readVehicleSpeed()?.coerceAtLeast(0f)
                } else {
                    null
                }
                Triple(true, avail, value)
            }
        }
        withContext(stateApplyDispatcher) {
            _availability.value = availability
            if (!initialized || availability !is MbCanAvailability.Available) {
                _carSpeedState.value = null
                return@withContext
            }
            val current = _carSpeedState.value
            if (current == null || newSpeed == null || kotlin.math.abs(current - newSpeed) >= 0.5f || (newSpeed == 0f && current != 0f)) {
                _carSpeedState.value = newSpeed
            }
        }
    }

    private fun applyAudioVolumeRaw(raw: Int?) {
        val safeValue = raw?.coerceAtLeast(0)
        val previous = _audioVolumeState.value
        if (safeValue != null && safeValue > 0) {
            _audioVolumeLastNonZeroInSession.value = safeValue
        } else if (safeValue == 0 && (previous ?: 0) > 0) {
            _audioVolumeLastNonZeroInSession.value = previous
        }
        _audioVolumeState.value = safeValue
    }

    fun rememberAudioVolumeLastNonZeroInSession(value: Int) {
        if (value > 0) {
            _audioVolumeLastNonZeroInSession.value = value
        }
    }

    fun audioVolumeRestoreCandidate(defaultValue: Int = 10): Int {
        return (_audioVolumeLastNonZeroInSession.value ?: defaultValue).coerceAtLeast(1)
    }

    suspend fun setAudioVolume(value: Int): MbCanCommandResult {
        ensureMbCanReadyIfNeeded()
        if (availability.value !is MbCanAvailability.Available) {
            return MbCanCommandResult(false, "mbCAN unavailable")
        }
        val target = value.coerceAtLeast(0)
        val before = _audioVolumeState.value ?: MbCanEngineFacade.canGetAudioParam(MbCanKnownAudioPropertyId.VOLUME)
        if (target == 0 && (before ?: 0) > 0) {
            _audioVolumeLastNonZeroInSession.value = before
        } else if (target > 0) {
            _audioVolumeLastNonZeroInSession.value = target
        }
        val setResult = MbCanEngineFacade.canSetAudioParam(MbCanKnownAudioPropertyId.VOLUME, target)
            ?: return MbCanCommandResult(false, "Set audio command failed")
        if (setResult >= 0) {
            applyAudioVolumeRaw(target)
            MbCanJobManager.requestBurst(MbCanSignal.AudioVolume)
        }
        return MbCanCommandResult(setResult >= 0, "Set result: $setResult")
    }

    private suspend fun refreshSeatSlot(slot: MbCanSeatSlot) {
        val propertyId = slot.propertyId
        val (initialized, availability, raw) = withContext(LauncherCpuAffinity.canBusDispatcher) {
            if (!MbCanEngineFacade.isInitialized()) {
                Triple(false, MbCanEngineFacade.probeAvailability(), null)
            } else {
                val avail = MbCanEngineFacade.availability
                val value = if (avail is MbCanAvailability.Available) {
                    MbCanEngineFacade.canGetVehicleParam(propertyId)
                } else {
                    null
                }
                Triple(true, avail, value)
            }
        }
        withContext(stateApplyDispatcher) {
            _availability.value = availability
            if (!initialized) {
                stateEngine.applySeatCandidate(slot, MbCanSeatModeState.Unknown)
                return@withContext
            }
            if (availability !is MbCanAvailability.Available) {
                stateEngine.applySeatCandidate(
                    slot,
                    MbCanSeatModeState.Unavailable(
                        reason = (availability as? MbCanAvailability.Unavailable)?.reason ?: "Unavailable"
                    )
                )
                return@withContext
            }
            val decoded = if (raw == null) {
                MbCanSeatModeState.Unknown
            } else {
                when (slot) {
                    MbCanSeatSlot.FrontLeft, MbCanSeatSlot.FrontRight ->
                        MbCanSignalStateEngine.decodeSeatModeRaw(raw)
                    MbCanSeatSlot.RearLeft, MbCanSeatSlot.RearRight ->
                        MbCanSignalStateEngine.decodeRearSeatHeatRaw(raw)
                }
            }
            stateEngine.applySeatCandidate(slot, decoded)
            MbCanDiagnostics.log("DEBUG", "refreshSeatMode tag=${slot.name} raw=$raw state=$decoded")
        }
    }

    private suspend fun ensureMbCanReadyIfNeeded() {
        if (MbCanEngineFacade.isInitialized()) return
        val availability = withContext(LauncherCpuAffinity.canBusDispatcher) { MbCanEngineFacade.ensureInitialized() }
        _availability.value = availability
        MbCanDiagnostics.log("DEBUG", "ensureMbCanReadyIfNeeded availability=$availability")
        if (availability is MbCanAvailability.Available) {
            MbCanJobManager.onEngineInitialized()
            reapplyAllInterests()
        }
    }

    private fun scheduleReapplyAllInterests() {
        val scope = boundScope ?: return
        val nextJob = scope.launch {
            delay(INTERESTS_DEBOUNCE_MS)
            reapplyAllInterests()
        }
        reapplyJobRef.getAndSet(nextJob)?.cancel()
    }

    @Volatile private var lastAppliedMergedSignals: Set<MbCanSignal>? = null

    private suspend fun reapplyAllInterests() {
        val mergedSignals = sourceMutex.withLock { sourceSignals.values.flatten().toSet() }
        if (lastAppliedMergedSignals == mergedSignals) return
        lastAppliedMergedSignals = mergedSignals

        MbCanJobManager.replaceSignals(mergedSignals)
        val needsCfgVehicleListener = mergedSignals.any { signal ->
            signal.subscribeDataTypes.contains(CFG_VEHICLE_DATA_TYPE)
        }
        val needsCfgAudioListener = mergedSignals.any { signal ->
            signal.subscribeDataTypes.contains(CFG_AUDIO_DATA_TYPE)
        }
        val needsSettingsTelemetry = mergedSignals.contains(MbCanSignal.EngineRpm) ||
            mergedSignals.contains(MbCanSignal.EngineTemperature) ||
            mergedSignals.contains(MbCanSignal.CarSpeed) ||
            mergedSignals.contains(MbCanSignal.WirelessChargingStatus)
        MbCanEngineFacade.syncVehicleCfgCmdListener(needsCfgVehicleListener)
        MbCanEngineFacade.syncAudioCfgCmdListener(needsCfgAudioListener)
        if (needsSettingsTelemetry) {
            MbCanEngineFacade.registerSettingsTelemetryBridge()
        } else {
            MbCanEngineFacade.unregisterSettingsTelemetryBridge()
        }
    }

    private fun widgetKeyToSignal(widgetKey: String): MbCanSignal? {
        return signalByWidgetKey[widgetKey]
    }

    /**
     * Whether any widget [dataKey] on a panel needs mbCAN (subscribe/refresh). Used so panels without
     * such widgets never call [setSourceWidgetKeys]/[enqueueClearSource].
     */
    fun widgetConfigsNeedMbCan(dataKeys: Iterable<String>): Boolean {
        return dataKeys.any { raw ->
            UniversalCanRepository.isMeaningfulWidgetDataKey(raw) &&
                widgetKeyToSignal(UniversalCanRepository.normalizeWidgetDataKey(raw)) != null
        }
    }

    private val carSettingsZeroToSixRange = 0..6

    private fun decodeCarSettingsIntZeroToSix(raw: Int): Int? =
        if (raw in carSettingsZeroToSixRange) raw else null

    private fun decodeRearFogMbCanRaw(raw: Int): MbCanBinaryState =
        MbCanSignalStateEngine.decodeRearFogMbCanRaw(raw)

    /** Matches our existing app polarity (`MbCanCatalog.kt` & TopShade): 1 = ON, 2 = OFF. */
    private fun decodeDoorIgnoffUnlockRaw(raw: Int): MbCanBinaryState = when (raw) {
        1 -> MbCanBinaryState.On
        2 -> MbCanBinaryState.Off
        else -> MbCanBinaryState.Unknown
    }

    private fun applyAdasBinaryRaw(raw: Int, target: MutableStateFlow<MbCanBinaryState>) {
        when (raw) {
            2 -> target.value = MbCanBinaryState.On
            1 -> target.value = MbCanBinaryState.Off
            else -> Unit
        }
    }

    private suspend fun refreshSimpleBinary(
        propertyId: Int,
        target: MutableStateFlow<MbCanBinaryState>,
    ) {
        val raw = withContext(LauncherCpuAffinity.canBusDispatcher) {
            if (!MbCanEngineFacade.isInitialized() || MbCanEngineFacade.availability !is MbCanAvailability.Available) {
                null
            } else {
                MbCanEngineFacade.canGetVehicleParam(propertyId)
            }
        }
        withContext(stateApplyDispatcher) {
            when (raw) {
                2 -> target.value = MbCanBinaryState.On
                1 -> target.value = MbCanBinaryState.Off
                else -> Unit
            }
        }
    }

    private suspend fun refreshAdasBinary(
        propertyId: Int,
        target: MutableStateFlow<MbCanBinaryState>,
    ) {
        val raw = withContext(LauncherCpuAffinity.canBusDispatcher) {
            if (!MbCanEngineFacade.isInitialized() || MbCanEngineFacade.availability !is MbCanAvailability.Available) {
                null
            } else {
                MbCanEngineFacade.canGetVehicleParam(propertyId)
            }
        } ?: return
        withContext(stateApplyDispatcher) {
            applyAdasBinaryRaw(raw, target)
        }
    }

    private suspend fun refreshIntVehicleParam(
        propertyId: Int,
        onRaw: (Int) -> Unit,
    ) {
        val raw = withContext(LauncherCpuAffinity.canBusDispatcher) {
            if (!MbCanEngineFacade.isInitialized() || MbCanEngineFacade.availability !is MbCanAvailability.Available) {
                null
            } else {
                MbCanEngineFacade.canGetVehicleParam(propertyId)
            }
        } ?: return
        withContext(stateApplyDispatcher) {
            onRaw(raw)
        }
    }

    private suspend fun refreshAudioAlertVolumes() {
        val pair = withContext(LauncherCpuAffinity.canBusDispatcher) {
            if (!MbCanEngineFacade.isInitialized() || MbCanEngineFacade.availability !is MbCanAvailability.Available) {
                null
            } else {
                MbCanEngineFacade.canGetAudioParam(MbCanKnownAudioPropertyId.VOLUME_KEY) to
                    MbCanEngineFacade.canGetAudioParam(MbCanKnownAudioPropertyId.VOLUME_RADAR)
            }
        } ?: return
        withContext(stateApplyDispatcher) {
            _audioKeyToneVolume.holdLastKnown(pair.first?.takeIf { it in 0..3 })
            _audioRadarAlarmVolume.holdLastKnown(pair.second?.takeIf { it in 1..3 })
        }
    }

    private suspend fun refreshAudioEqAndBalance() {
        val values = withContext(LauncherCpuAffinity.canBusDispatcher) {
            if (!MbCanEngineFacade.isInitialized() || MbCanEngineFacade.availability !is MbCanAvailability.Available) {
                null
            } else {
                listOf(
                    MbCanEngineFacade.canGetAudioParam(MbCanKnownAudioPropertyId.EQ_MODE),
                    MbCanEngineFacade.canGetAudioParam(MbCanKnownAudioPropertyId.EQ_BAND_BASS),
                    MbCanEngineFacade.canGetAudioParam(MbCanKnownAudioPropertyId.EQ_BAND_MIDDLE),
                    MbCanEngineFacade.canGetAudioParam(MbCanKnownAudioPropertyId.EQ_BAND_TREBLE),
                    MbCanEngineFacade.canGetAudioParam(MbCanKnownAudioPropertyId.BALANCE),
                    MbCanEngineFacade.canGetAudioParam(MbCanKnownAudioPropertyId.FADER),
                )
            }
        } ?: return
        withContext(stateApplyDispatcher) {
            _audioEqMode.holdLastKnown(values[0]?.let(CarSettingsAudioDomain::decodeEqMode))
            _audioEqBass.holdLastKnown(values[1]?.let(CarSettingsAudioDomain::decodeEqBand))
            _audioEqMiddle.holdLastKnown(values[2]?.let(CarSettingsAudioDomain::decodeEqBand))
            _audioEqTreble.holdLastKnown(values[3]?.let(CarSettingsAudioDomain::decodeEqBand))
            _audioBalance.holdLastKnown(values[4]?.let(CarSettingsAudioDomain::decodeBalanceFader))
            _audioFader.holdLastKnown(values[5]?.let(CarSettingsAudioDomain::decodeBalanceFader))
        }
    }

    private fun applyCarSettingsVehicleCfgPush(item: Int, raw: Int) {
        when (item) {
            MbCanKnownVehiclePropertyId.VEHICLE_PROPERTY_EPS_MODE ->
                _carSettingsEpsMode.holdLastKnown(decodeCarSettingsIntZeroToSix(raw))
            MbCanKnownVehiclePropertyId.VEHICLE_DRIVEMODE ->
                _carSettingsDriveMode.holdLastKnown(decodeCarSettingsIntZeroToSix(raw))
            MbCanKnownVehiclePropertyId.VEHICLE_DRIVEMODE_6DCT_WET ->
                _carSettingsDriveMode6dctWet.holdLastKnown(decodeCarSettingsIntZeroToSix(raw))
            MbCanKnownVehiclePropertyId.DOOR_AUTO_LOCK ->
                _autoLockState.value = MbCanSignalStateEngine.decodeSteeringWheelHeatRaw(raw)
            MbCanKnownVehiclePropertyId.DOOR_IGNOFF_UNLOCK ->
                _autoUnlockState.value = decodeDoorIgnoffUnlockRaw(raw)
            MbCanKnownVehiclePropertyId.HEADLIGHTS_HOMELIGHT_DELAY ->
                _followMeHomeMode.holdLastKnown(FollowMeHomeMode.fromMbCanRaw(raw))
            MbCanKnownVehiclePropertyId.DRIVER_UNLOCK_MODE ->
                _driverUnlockMode.holdLastKnown(raw.takeIf { it in 1..2 })
            MbCanKnownVehiclePropertyId.DEFENCES_PROMPT ->
                _remoteLockFeedback.holdLastKnown(raw.takeIf { it in 1..3 })
            MbCanKnownVehiclePropertyId.WIPER_SENSITIVITY ->
                _wiperSensitivity.holdLastKnown(raw.takeIf { it in 1..4 })
            MbCanKnownVehiclePropertyId.REAR_WIPER ->
                _rearWiperState.value = MbCanSignalStateEngine.decodeSteeringWheelHeatRaw(raw)
            MbCanKnownVehiclePropertyId.MIRROR_AUTOFOLD ->
                _mirrorAutoFoldState.value = MbCanSignalStateEngine.decodeSteeringWheelHeatRaw(raw)
            MbCanKnownVehiclePropertyId.HIGHBEAM_ADJUST ->
                _lowBeamHeight.holdLastKnown(raw.takeIf { it in 1..4 })
            MbCanKnownVehiclePropertyId.TURN_FLASH_COUNT ->
                _turnFlashCount.holdLastKnown(raw.takeIf { it in 1..3 })
        }
    }

    private fun applyAmbientLightRaw(item: Int, raw: Int?) {
        val value = AmbientLightDomain.decode(item, raw)
        when (item) {
            MbCanKnownVehiclePropertyId.ATMO_LIGHT_BRIGHT -> _atmoLightMode.holdLastKnown(value)
            MbCanKnownVehiclePropertyId.ATMO_LIGHT_BRIGHTNESS -> _atmoLightBrightness.holdLastKnown(value)
            MbCanKnownVehiclePropertyId.ATMO_LIGHT_COLOR -> _atmoLightColor.holdLastKnown(value)
            MbCanKnownVehiclePropertyId.STATIC_EFFECT -> _atmoLightStaticEffect.holdLastKnown(value)
            MbCanKnownVehiclePropertyId.SET_64COLOUR -> _atmoLight64Colour.holdLastKnown(value)
            MbCanKnownVehiclePropertyId.MUSICAL_RHYTHM -> _atmoLightMusicRhythm.holdLastKnown(value)
            MbCanKnownVehiclePropertyId.ATMO_LIGHT_ASSOCIATE_DRIVING_MODE -> _atmoLightDriveModeLink.holdLastKnown(value)
            MbCanKnownVehiclePropertyId.WELCOME_LAMP -> _atmoLightWelcomeLamp.holdLastKnown(value)
        }
    }

    private suspend fun refreshAmbientLight() {
        val readings = withContext(LauncherCpuAffinity.canBusDispatcher) {
            if (!MbCanEngineFacade.isInitialized() || MbCanEngineFacade.availability !is MbCanAvailability.Available) {
                null
            } else {
                ambientLightCfgVehicleIds.associateWith { id -> MbCanEngineFacade.canGetVehicleParam(id) }
            }
        } ?: return
        withContext(stateApplyDispatcher) {
            readings.forEach { (id, raw) -> applyAmbientLightRaw(id, raw) }
        }
    }

    private fun applyShadeRoofCfgPush(item: Int, raw: Int) {
        val value = BodyComfortDomain.sanitizeStatusRaw(raw) ?: return
        if (item == MbCanKnownVehiclePropertyId.SUNROOF_CONTROL) {
            _bodyComfortRaw.value = _bodyComfortRaw.value.copy(sunroof = value)
        } else {
            _bodyComfortRaw.value = _bodyComfortRaw.value.copy(sunshade = value)
        }
    }

    private suspend fun refreshBodyComfort() {
        val triple = withContext(LauncherCpuAffinity.canBusDispatcher) {
            if (!MbCanEngineFacade.isInitialized() || MbCanEngineFacade.availability !is MbCanAvailability.Available) {
                null
            } else {
                Triple(
                    BodyComfortDomain.sanitizeStatusRaw(MbCanEngineFacade.readSunshadeRaw()),
                    BodyComfortDomain.sanitizeStatusRaw(MbCanEngineFacade.readSunroofRaw()),
                    MbCanEngineFacade.readBcmBodyComfort(),
                )
            }
        } ?: return
        withContext(stateApplyDispatcher) {
            val previous = _bodyComfortRaw.value
            val bcm = triple.third
            val fl = if (bcm != null) BodyComfortDomain.nextWindowRaw(bcm.windowFl, previous.windowFl) else previous.windowFl
            val fr = if (bcm != null) BodyComfortDomain.nextWindowRaw(bcm.windowFr, previous.windowFr) else previous.windowFr
            val rl = if (bcm != null) BodyComfortDomain.nextWindowRaw(bcm.windowRl, previous.windowRl) else previous.windowRl
            val rr = if (bcm != null) BodyComfortDomain.nextWindowRaw(bcm.windowRr, previous.windowRr) else previous.windowRr
            _bodyComfortRaw.value = previous.copy(
                sunshade = triple.first ?: previous.sunshade,
                sunroof = triple.second ?: previous.sunroof,
                windowFl = fl,
                windowFr = fr,
                windowRl = rl,
                windowRr = rr,
            )
        }
    }

    private suspend fun refreshCertifiedCarSettingsSignal(signal: MbCanSignal) {
        val propertyId = when (signal) {
            MbCanSignal.AutoLock -> MbCanKnownVehiclePropertyId.DOOR_AUTO_LOCK
            MbCanSignal.AutoUnlock -> MbCanKnownVehiclePropertyId.DOOR_IGNOFF_UNLOCK
            MbCanSignal.FollowMeHome -> MbCanKnownVehiclePropertyId.HEADLIGHTS_HOMELIGHT_DELAY
            MbCanSignal.DriverUnlockMode -> MbCanKnownVehiclePropertyId.DRIVER_UNLOCK_MODE
            MbCanSignal.RemoteLockFeedback -> MbCanKnownVehiclePropertyId.DEFENCES_PROMPT
            MbCanSignal.WiperSensitivity -> MbCanKnownVehiclePropertyId.WIPER_SENSITIVITY
            MbCanSignal.RearWiper -> MbCanKnownVehiclePropertyId.REAR_WIPER
            MbCanSignal.MirrorAutoFold -> MbCanKnownVehiclePropertyId.MIRROR_AUTOFOLD
            MbCanSignal.LowBeamHeight -> MbCanKnownVehiclePropertyId.HIGHBEAM_ADJUST
            MbCanSignal.TurnFlashCount -> MbCanKnownVehiclePropertyId.TURN_FLASH_COUNT
            else -> return
        }
        val raw = withContext(LauncherCpuAffinity.canBusDispatcher) {
            if (!MbCanEngineFacade.isInitialized() || MbCanEngineFacade.availability !is MbCanAvailability.Available) {
                null
            } else {
                MbCanEngineFacade.canGetVehicleParam(propertyId)
            }
        } ?: return
        withContext(stateApplyDispatcher) {
            applyCarSettingsVehicleCfgPush(propertyId, raw)
        }
    }

    private fun clearCarSettingsIntParamFlows() {
        _carSettingsEpsMode.value = null
        _carSettingsDriveMode.value = null
        _carSettingsDriveMode6dctWet.value = null
    }

    private suspend fun refreshCarSettingsVehicleParams() {
        val (initialized, availability, values) = withContext(LauncherCpuAffinity.canBusDispatcher) {
            if (!MbCanEngineFacade.isInitialized()) {
                Triple(false, MbCanEngineFacade.probeAvailability(), null)
            } else {
                val avail = MbCanEngineFacade.availability
                if (avail !is MbCanAvailability.Available) {
                    Triple(true, avail, null)
                } else {
                    fun readInt(id: Int): Int? =
                        MbCanEngineFacade.canGetVehicleParam(id)?.let { decodeCarSettingsIntZeroToSix(it) }
                    val eps = readInt(MbCanKnownVehiclePropertyId.VEHICLE_PROPERTY_EPS_MODE)
                    val drive = readInt(MbCanKnownVehiclePropertyId.VEHICLE_DRIVEMODE)
                    val driveWet = readInt(MbCanKnownVehiclePropertyId.VEHICLE_DRIVEMODE_6DCT_WET)
                    Triple(true, avail, Triple(eps, drive, driveWet))
                }
            }
        }
        withContext(stateApplyDispatcher) {
            _availability.value = availability
            if (!initialized) {
                clearCarSettingsIntParamFlows()
                return@withContext
            }
            if (availability !is MbCanAvailability.Available || values == null) {
                if (MbCanDiagnostics.enabled.value) {
                    MbCanDiagnostics.log("WARN", "refreshCarSettingsVehicleParams unavailable=$availability")
                }
                clearCarSettingsIntParamFlows()
                return@withContext
            }
            _carSettingsEpsMode.holdLastKnown(values.first)
            _carSettingsDriveMode.holdLastKnown(values.second)
            _carSettingsDriveMode6dctWet.holdLastKnown(values.third)
            if (MbCanDiagnostics.enabled.value) {
                MbCanDiagnostics.log("DEBUG", "refreshCarSettingsVehicleParams refreshed")
            }
        }
    }
}
