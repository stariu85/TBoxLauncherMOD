package vad.dashing.tbox.ui.launcher

import android.content.Context
import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import vad.dashing.tbox.CanDataRepository
import vad.dashing.tbox.DiagFileLog
import vad.dashing.tbox.mbcan.CcsRememberedSetpoint
import vad.dashing.tbox.mbcan.MbCanBinaryState
import vad.dashing.tbox.mbcan.MbCanCommand
import vad.dashing.tbox.mbcan.MbCanDiagnostics
import vad.dashing.tbox.mbcan.MbCanEngineFacade
import vad.dashing.tbox.mbcan.MbCanKnownVehiclePropertyId
import vad.dashing.tbox.mbcan.UniversalCanRepository
import vad.dashing.tbox.ui.sendToggleTjaIca
import kotlin.math.abs

enum class AccCruiseState {
    Off,
    Standby,
    Active,
    Override,
    Fault,
}

internal fun shouldContinueAccCatchUp(
    targetKmh: Int,
    currentKmh: Int?,
    previousCheckKmh: Int?,
    remainingBudget: Int,
): Boolean {
    if (remainingBudget <= 0) return false
    if (currentKmh == null || currentKmh == targetKmh) return false
    if (previousCheckKmh != null) {
        val prevError = targetKmh - previousCheckKmh
        val curError = targetKmh - currentKmh
        val sameDirection = (prevError > 0 && curError > 0) || (prevError < 0 && curError < 0)
        if (sameDirection && abs(curError) >= abs(prevError)) {
            return false
        }
    }
    return true
}

internal enum class CcsStandbyEngageAction {
    ResPlusResumeRemembered,
    SetMinusCaptureCurrent,
}

internal fun decideConventionalSingleTapStandby(
    rememberedSetpointKmh: Int?,
): CcsStandbyEngageAction = if (rememberedSetpointKmh != null && rememberedSetpointKmh > 0) {
    CcsStandbyEngageAction.ResPlusResumeRemembered
} else {
    CcsStandbyEngageAction.SetMinusCaptureCurrent
}

internal fun isNgpAvailableForCruise(
    isConventionalCruise: Boolean,
    tjaIcaState: MbCanBinaryState,
): Boolean = !isConventionalCruise && tjaIcaState !is MbCanBinaryState.Unavailable

internal fun computeSmartCruiseTargetSpeed(
    speedLimitKmh: Int,
    speedOffsetKmh: Int,
): Int = (speedLimitKmh + speedOffsetKmh).coerceIn(30, 160)

/**
 * Steering wheel MFS preset controller for Cruise / ACC speed stepping.
 */
internal object LauncherCruisePresetController {
    private const val TAG = "CruisePreset"
    private const val POST_CONVERGE_VERIFY_MS = 1000L
    private const val MAX_PULSES = 160
    private const val MAX_CONVENTIONAL_TOTAL_PULSES = 160
    private const val ACC_VERIFY_MAX_ROUNDS = 3
    private const val SMART_ACC_DEACTIVATE_DELAY_MS = 3000L
    internal const val SMART_CRUISE_SPEED_LIMIT_DELAY_MS = 2_000L
    private const val CCS_ENGAGE_TIMEOUT_MS = 4000L
    private const val CCS_STATE_POLL_MS = 50L
    private const val CCS_POST_ENABLE_DELAY_MS = 200L
    private const val CCS_POST_ENGAGE_DELAY_MS = 1_000L
    private const val CCS_PULSE_WINDOW_EXTENSION_MS = 3_000L
    private const val CCS_PRESET_TIMEOUT_MS = 30_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val mutex = Mutex()
    private var adjustJob: Job? = null
    private var smartAccExitJob: Job? = null
    private var smartCruiseSpeedLimitJob: Job? = null

    private val _adjustingTargetSpeed = MutableStateFlow<Int?>(null)
    val adjustingTargetSpeed: StateFlow<Int?> = _adjustingTargetSpeed.asStateFlow()

    private val _isSmartSpeedLimitActive = MutableStateFlow(false)
    val isSmartSpeedLimitActive: StateFlow<Boolean> = _isSmartSpeedLimitActive.asStateFlow()

    private val _isSmartAccDeactivating = MutableStateFlow(false)
    val isSmartAccDeactivating: StateFlow<Boolean> = _isSmartAccDeactivating.asStateFlow()

    private var wasSmartActiveBeforeOverride = false
    private var lastKnownSpeedLimit: Int? = null

    fun setSmartSpeedLimitActive(active: Boolean) {
        smartAccExitJob?.cancel()
        smartAccExitJob = null
        if (!active) {
            smartCruiseSpeedLimitJob?.cancel()
            smartCruiseSpeedLimitJob = null
        }
        _isSmartAccDeactivating.value = false
        val changed = _isSmartSpeedLimitActive.value != active
        _isSmartSpeedLimitActive.value = active
        if (!active) {
            wasSmartActiveBeforeOverride = false
        }
        DiagFileLog.i(TAG, "Smart speed limit active set to $active")
        if (changed) {
            val ctx = vad.dashing.tbox.AppContextHolder.appContextOrNull
            if (ctx != null) {
                vad.dashing.tbox.api.DclUiStateNotifier.notifyUiStateChanged(ctx, immediate = false)
            }
        }
    }

    private var rememberedSetpointKmh: Int? = null
    private var conventionalCruiseStandby = false
    private var lastSeenTboxSpeed: UInt? = null

    private fun isConventionalCruise(): Boolean {
        val ctx = vad.dashing.tbox.AppContextHolder.appContextOrNull ?: return false
        return LauncherAppConfigStore.isConventionalCruise(ctx)
    }

    private fun conventionalPulseOffMs(): Long {
        val ctx = vad.dashing.tbox.AppContextHolder.appContextOrNull
            ?: return CCS_PULSE_OFF_DEFAULT_MS
        return LauncherAppConfigStore.ccsPulseOffMs(ctx)
    }

    private fun logDiag(message: String) {
        DiagFileLog.i(TAG, message)
        MbCanDiagnostics.log("INFO", TAG, message)
    }

    private suspend fun waitPredicate(timeoutMs: Long, predicate: () -> Boolean): Boolean {
        val start = SystemClock.uptimeMillis()
        while (SystemClock.uptimeMillis() - start < timeoutMs) {
            if (predicate()) return true
            delay(CCS_STATE_POLL_MS)
        }
        return predicate()
    }

    private suspend fun engageConventionalFromStandby(
        action: CcsStandbyEngageAction,
        captureReason: String,
    ): Boolean {
        val propertyId = when (action) {
            CcsStandbyEngageAction.ResPlusResumeRemembered -> MbCanKnownVehiclePropertyId.MFS_RES_PLUS
            CcsStandbyEngageAction.SetMinusCaptureCurrent -> MbCanKnownVehiclePropertyId.MFS_SET_MINUS
        }
        logDiag("CCS Standby -> action=$action pulse prop=$propertyId")
        CcsRememberedSetpoint.markOurPulse(CCS_PULSE_WINDOW_EXTENSION_MS)
        if (!pulse(propertyId)) {
            logDiag("CCS Standby engage aborted: MFS write failed prop=$propertyId")
            return false
        }
        val becameActive = waitPredicate(CCS_ENGAGE_TIMEOUT_MS) {
            val s = currentAccCruiseState()
            s == AccCruiseState.Active || s == AccCruiseState.Override
        }
        if (becameActive) {
            when (action) {
                CcsStandbyEngageAction.SetMinusCaptureCurrent -> {
                    CcsRememberedSetpoint.captureFromVehicleSpeed(
                        reason = captureReason,
                        presetOwned = captureReason.startsWith("ccs_preset_"),
                    )
                }
                CcsStandbyEngageAction.ResPlusResumeRemembered -> {
                    // ECU resumed previously remembered speed; keep CcsRememberedSetpoint as-is.
                }
            }
            conventionalCruiseStandby = false
        }
        logDiag(
            "CCS Standby engage finished action=$action becameActive=$becameActive " +
                "remembered=${CcsRememberedSetpoint.kmh.value} live=${vehicleSpeedKmh()}",
        )
        return becameActive
    }

    private fun isBrakeActive(): Boolean {
        val breakingForce = CanDataRepository.breakingForce.value ?: 0u
        if (breakingForce > 0u) return true
        if (MbCanEngineFacade.readBrakePedalPressed()) return true
        return false
    }

    private fun computeAccCruiseState(): AccCruiseState {
        val adas = LauncherAdasRepository.state.value
        val tboxCruise = CanDataRepository.cruiseSetSpeed.value
        val isTboxActive = tboxCruise != null && tboxCruise > 0u

        if (isConventionalCruise()) {
            val ccsStatus = CanDataRepository.ccsCruiseStatus.value
            if (ccsStatus != null) {
                return when (ccsStatus) {
                    1 -> {
                        conventionalCruiseStandby = false
                        AccCruiseState.Active
                    }
                    2 -> {
                        conventionalCruiseStandby = true
                        AccCruiseState.Standby
                    }
                    3 -> {
                        conventionalCruiseStandby = false
                        AccCruiseState.Override
                    }
                    else -> {
                        conventionalCruiseStandby = false
                        AccCruiseState.Off
                    }
                }
            }

            // Fallback for packet 0x305 if GaspedStatus is not yet received
            val statusByte = CanDataRepository.cruiseStatusByte.value
            if (statusByte != null && statusByte > 0) {
                val status = statusByte and 0x0F
                when (status) {
                    2 -> {
                        conventionalCruiseStandby = false
                        return AccCruiseState.Active
                    }
                    3 -> {
                        conventionalCruiseStandby = false
                        return AccCruiseState.Override
                    }
                    1 -> {
                        conventionalCruiseStandby = true
                        return AccCruiseState.Standby
                    }
                    0 -> {
                        conventionalCruiseStandby = false
                        return AccCruiseState.Off
                    }
                }
            }

            if (!isTboxActive) {
                conventionalCruiseStandby = false
                lastSeenTboxSpeed = null
                return AccCruiseState.Off
            }

            if (isBrakeActive()) {
                conventionalCruiseStandby = true
            }

            if (tboxCruise != lastSeenTboxSpeed && lastSeenTboxSpeed != null && !isBrakeActive()) {
                conventionalCruiseStandby = false
            }
            lastSeenTboxSpeed = tboxCruise

            return if (conventionalCruiseStandby) AccCruiseState.Standby else AccCruiseState.Active
        }

        return when {
            adas.accMode == LauncherAdasAccMode.Fault -> AccCruiseState.Fault
            adas.accActive -> AccCruiseState.Active
            adas.accOverride -> AccCruiseState.Override
            adas.accStandby -> AccCruiseState.Standby
            adas.accMode == LauncherAdasAccMode.Unknown && isTboxActive -> AccCruiseState.Active
            else -> AccCruiseState.Off
        }
    }

    private val _accCruiseState = MutableStateFlow(computeAccCruiseState())
    val accCruiseState: StateFlow<AccCruiseState> = _accCruiseState.asStateFlow()

    fun currentAccCruiseState(): AccCruiseState = computeAccCruiseState()

    init {
        scope.launch {
            combine(
                LauncherAdasRepository.state,
                CanDataRepository.cruiseSetSpeed,
                CanDataRepository.breakingForce,
                CanDataRepository.cruiseStatusByte,
                CanDataRepository.ccsCruiseStatus,
                LauncherAppConfigStore.cruiseTypeRevisionFlow,
            ) { _ ->
                computeAccCruiseState()
            }.collect { newState ->
                val previousState = _accCruiseState.value
                _accCruiseState.value = newState
                if (previousState != newState) {
                    val ctx = vad.dashing.tbox.AppContextHolder.appContextOrNull
                    if (ctx != null) {
                        vad.dashing.tbox.api.DclUiStateNotifier.notifyUiStateChanged(ctx, immediate = false)
                    }
                }

                if (previousState == AccCruiseState.Active && newState == AccCruiseState.Override) {
                    wasSmartActiveBeforeOverride = _isSmartSpeedLimitActive.value
                    DiagFileLog.i(TAG, "ACC transition Active -> Override (wasSmartActiveBeforeOverride=$wasSmartActiveBeforeOverride)")
                } else if (previousState == AccCruiseState.Override && newState == AccCruiseState.Active) {
                    DiagFileLog.i(TAG, "ACC transition Override -> Active (wasSmartActiveBeforeOverride=$wasSmartActiveBeforeOverride)")
                    if (wasSmartActiveBeforeOverride) {
                        wasSmartActiveBeforeOverride = false
                        val ctx = vad.dashing.tbox.AppContextHolder.appContextOrNull
                        if (ctx != null) {
                            triggerSmartAccOnOverrideExit(ctx)
                        }
                    }
                } else if (newState == AccCruiseState.Off || newState == AccCruiseState.Fault) {
                    wasSmartActiveBeforeOverride = false
                }

                if (newState == AccCruiseState.Active || newState == AccCruiseState.Override) {
                    if (smartAccExitJob?.isActive == true) {
                        DiagFileLog.i(TAG, "ACC returned to $newState before ${SMART_ACC_DEACTIVATE_DELAY_MS}ms timeout -> cancelling smart speed limit deactivation")
                        smartAccExitJob?.cancel()
                        smartAccExitJob = null
                        _isSmartAccDeactivating.value = false
                    }
                } else if ((previousState == AccCruiseState.Active || previousState == AccCruiseState.Override) &&
                    _isSmartSpeedLimitActive.value
                ) {
                    DiagFileLog.i(TAG, "ACC transitioned from $previousState to $newState -> scheduling smart speed limit deactivation in ${SMART_ACC_DEACTIVATE_DELAY_MS}ms")
                    smartAccExitJob?.cancel()
                    _isSmartAccDeactivating.value = true
                    smartAccExitJob = scope.launch {
                        delay(SMART_ACC_DEACTIVATE_DELAY_MS)
                        val currentState = _accCruiseState.value
                        if (currentState != AccCruiseState.Active && currentState != AccCruiseState.Override) {
                            DiagFileLog.i(TAG, "ACC remained in $currentState for ${SMART_ACC_DEACTIVATE_DELAY_MS}ms -> turning off smart speed limit mode")
                            _isSmartSpeedLimitActive.value = false
                        }
                        _isSmartAccDeactivating.value = false
                    }
                }
            }
        }
    }

    fun currentSetSpeedKmh(): Int? {
        if (isConventionalCruise()) {
            val ccsSetpoint = CcsRememberedSetpoint.kmh.value?.takeIf { it > 0 }
            if (ccsSetpoint != null) return ccsSetpoint
            val tboxSpeed = CanDataRepository.cruiseSetSpeed.value?.toInt()?.takeIf { it > 0 }
            if (tboxSpeed != null) return tboxSpeed
        }
        val adasSpeed = LauncherAdasRepository.state.value.accSetSpeedKmh?.takeIf { it > 0 }
        if (adasSpeed != null) return adasSpeed
        val tboxSpeed = CanDataRepository.cruiseSetSpeed.value?.toInt()?.takeIf { it > 0 }
        if (tboxSpeed != null) return tboxSpeed
        return null
    }

    private fun liveSpeedFloat(): Float? {
        if (isConventionalCruise()) {
            val ccsSpeed = CcsRememberedSetpoint.currentVehicleSpeedKmh()
            if (ccsSpeed != null) return ccsSpeed
        }
        return CanDataRepository.carSpeedAccurate.value
            ?: CanDataRepository.carSpeed.value
            ?: UniversalCanRepository.carSpeedState.value
    }

    fun vehicleSpeedKmh(): Int {
        val raw = liveSpeedFloat() ?: 0f
        return if (raw.isFinite()) kotlin.math.round(raw).toInt().coerceIn(0, 260) else 0
    }

    private fun getRememberedSetpoint(context: Context): Int? {
        val canSpeed = currentSetSpeedKmh()
        if (canSpeed != null && canSpeed >= 30) {
            rememberedSetpointKmh = canSpeed
            return canSpeed
        }
        if (rememberedSetpointKmh != null && rememberedSetpointKmh!! >= 30) {
            return rememberedSetpointKmh
        }
        val saved = LauncherAppConfigStore.lastCruiseSpeedKmh(context)
        if (saved >= 30) return saved
        return null
    }

    private fun updateRememberedSetpoint(context: Context, speedKmh: Int) {
        val valid = speedKmh.coerceIn(30, 160)
        rememberedSetpointKmh = valid
        LauncherAppConfigStore.setLastCruiseSpeedKmh(context, valid)
    }

    private fun launchExclusive(block: suspend () -> Unit) {
        adjustJob?.cancel()
        _adjustingTargetSpeed.value = null
        adjustJob = scope.launch {
            mutex.withLock {
                block()
            }
        }
    }

    fun launchEngageToTarget(
        context: Context,
        targetKmh: Int,
        increaseIntervalMs: Long = LauncherAppConfigStore.cruiseIncreaseIntervalMs(context),
        decreaseIntervalMs: Long = LauncherAppConfigStore.cruiseDecreaseIntervalMs(context),
        isFromSpeedLimit: Boolean = false,
    ) {
        setSmartSpeedLimitActive(isFromSpeedLimit)
        if (isConventionalCruise()) {
            conventionalCruiseStandby = false
        }
        val target = targetKmh.coerceIn(30, 160)
        val ngpOn = UniversalCanRepository.tjaIcaState.value is MbCanBinaryState.On
        val ngpConfig = LauncherAppConfigStore.ngpEnabled(context)
        val ngp = ngpOn || ngpConfig
        if (!isConventionalCruise()) {
            updateRememberedSetpoint(context, target)
        }

        if (LauncherDevVehicleState.simulateEnabled) {
            updateRememberedSetpoint(context, target)
            CanDataRepository.updateCruiseSetSpeed(target.toUInt())
            LauncherDevVehicleState.adasCruiseActive = true
            if (ngp) {
                LauncherDevVehicleState.adasLanesActive = true
                LauncherDevVehicleState.adasLkaActive = true
            }
            LauncherAdasRepository.triggerTimeGapFlash(3000L)
            return
        }

        launchExclusive {
            _adjustingTargetSpeed.value = target
            try {
                var state = currentAccCruiseState()
                if (state == AccCruiseState.Fault) {
                    DiagFileLog.w(TAG, "Cruise state is Fault (ACCMode 9), ignoring click")
                    return@launchExclusive
                }

                val conventional = isConventionalCruise()
                val conventionalDeadline = SystemClock.uptimeMillis() + CCS_PRESET_TIMEOUT_MS
                val currentSpeed = currentSetSpeedKmh()

                if (state == AccCruiseState.Active && currentSpeed == target) {
                    if (isFromSpeedLimit) {
                        DiagFileLog.i(TAG, "Already active at target limit $target km/h (isFromSpeedLimit), ignoring MFS_CANCEL")
                        return@launchExclusive
                    }
                    DiagFileLog.i(TAG, "Already active at target $target km/h -> pulse MFS_CANCEL")
                    if (conventional) {
                        CcsRememberedSetpoint.markOurPulse()
                    }
                    pulse(MbCanKnownVehiclePropertyId.MFS_CANCEL)
                    return@launchExclusive
                }

                // Enable: Off -> Standby
                if (state == AccCruiseState.Off) {
                    logDiag("Cruise Off -> pulse MFS_CRUISE_CONTROL")
                    if (conventional) {
                        CcsRememberedSetpoint.clear("ccs_preset_from_off")
                        CcsRememberedSetpoint.markOurPulse(CCS_PULSE_WINDOW_EXTENSION_MS)
                    }
                    if (!pulse(MbCanKnownVehiclePropertyId.MFS_CRUISE_CONTROL) && conventional) {
                        logDiag("CCS preset aborted: enable write failed target=$target")
                        return@launchExclusive
                    }

                    if (conventional) {
                        val waitStart = SystemClock.uptimeMillis()
                        while (SystemClock.uptimeMillis() - waitStart < CCS_ENGAGE_TIMEOUT_MS) {
                            delay(CCS_STATE_POLL_MS)
                            state = currentAccCruiseState()
                            if (state == AccCruiseState.Standby ||
                                state == AccCruiseState.Active ||
                                state == AccCruiseState.Override
                            ) {
                                break
                            }
                        }
                        if (state == AccCruiseState.Standby) {
                            delay(CCS_POST_ENABLE_DELAY_MS)
                        } else if (state == AccCruiseState.Active || state == AccCruiseState.Override) {
                            if (!CcsRememberedSetpoint.hasSetpoint()) {
                                CcsRememberedSetpoint.captureFromVehicleSpeed(
                                    reason = "ccs_preset_immediate_active",
                                    presetOwned = true,
                                )
                            }
                            if ((currentSetSpeedKmh() ?: vehicleSpeedKmh().coerceAtLeast(30)) != target) {
                                CcsRememberedSetpoint.markOurPulse(CCS_PULSE_WINDOW_EXTENSION_MS)
                                delay(CCS_POST_ENGAGE_DELAY_MS)
                            }
                        }
                    } else {
                        val waitStart = SystemClock.uptimeMillis()
                        while (SystemClock.uptimeMillis() - waitStart < 4000L) {
                            delay(100L)
                            state = currentAccCruiseState()
                            if (state == AccCruiseState.Standby || state == AccCruiseState.Active) break
                        }
                    }
                }

                // Activate: Standby -> Active
                if (state == AccCruiseState.Standby) {
                    if (conventional) {
                        val becameActive = engageConventionalFromStandby(
                            action = CcsStandbyEngageAction.SetMinusCaptureCurrent,
                            captureReason = "ccs_preset_set_minus_engage",
                        )
                        if (becameActive && (currentSetSpeedKmh() ?: vehicleSpeedKmh().coerceAtLeast(30)) != target) {
                            CcsRememberedSetpoint.markOurPulse(CCS_PULSE_WINDOW_EXTENSION_MS)
                            delay(CCS_POST_ENGAGE_DELAY_MS)
                        }
                    } else {
                        logDiag("Cruise Standby -> pulse MFS_SET_MINUS")
                        pulse(MbCanKnownVehiclePropertyId.MFS_SET_MINUS)
                        delay(250L)
                    }
                    state = currentAccCruiseState()
                }

                if (conventional && state != AccCruiseState.Active && state != AccCruiseState.Override) {
                    logDiag("CCS did not enter Active (state=$state), aborting preset target=$target")
                    return@launchExclusive
                }

                if (conventional) {
                    updateRememberedSetpoint(context, target)
                }

                // Enable NGP if configured (ACC only)
                if (!conventional && ngpConfig && !ngpOn) {
                    UniversalCanRepository.execute(
                        MbCanCommand.SetProperty(MbCanKnownVehiclePropertyId.TJA_ICA, 2),
                        recordInProfile = false,
                    )
                }

                val ccsOffMs = if (conventional) conventionalPulseOffMs() else increaseIntervalMs
                val effectiveIncDelay = if (conventional) ccsOffMs else increaseIntervalMs
                val effectiveDecDelay = if (conventional) ccsOffMs else decreaseIntervalMs

                if (conventional) {
                    logDiag(
                        "CCS engage start target=$target state=$state remembered=${currentSetSpeedKmh()} " +
                            "mbCan=${UniversalCanRepository.carSpeedState.value} " +
                            "tboxAcc=${CanDataRepository.carSpeedAccurate.value} " +
                            "tboxSpd=${CanDataRepository.carSpeed.value} offMs=$ccsOffMs",
                    )
                }

                // Stepping loop
                val maxAllowedPulses = if (conventional) MAX_CONVENTIONAL_TOTAL_PULSES else MAX_PULSES
                val totalPulses = stepToTarget(
                    target = target,
                    conventional = conventional,
                    increaseDelayMs = effectiveIncDelay,
                    decreaseDelayMs = effectiveDecDelay,
                    maxPulses = maxAllowedPulses,
                    deadlineElapsedMs = if (conventional) conventionalDeadline else null,
                )

                logDiag("Stepping loop finished. Target=$target, pulses=$totalPulses, now=${currentSetSpeedKmh()}")

                if (!conventional) {
                    // Post-converge verify & catch-up (ACC only)
                    var usedPulses = totalPulses
                    var previousCheck: Int? = null
                    for (round in 1..ACC_VERIFY_MAX_ROUNDS) {
                        delay(POST_CONVERGE_VERIFY_MS)
                        val cs = currentAccCruiseState()
                        if (cs != AccCruiseState.Active && cs != AccCruiseState.Override) break
                        val postCheck = currentSetSpeedKmh()
                        val remainingBudget = (MAX_PULSES - usedPulses).coerceAtLeast(0)
                        if (!shouldContinueAccCatchUp(
                                targetKmh = target,
                                currentKmh = postCheck,
                                previousCheckKmh = previousCheck,
                                remainingBudget = remainingBudget,
                            )
                        ) {
                            break
                        }
                        DiagFileLog.i(
                            TAG,
                            "Post-converge catch-up round=$round: current=$postCheck, target=$target, budget=$remainingBudget",
                        )
                        val sent = stepToTarget(
                            target = target,
                            conventional = false,
                            increaseDelayMs = effectiveIncDelay,
                            decreaseDelayMs = effectiveDecDelay,
                            maxPulses = remainingBudget,
                        )
                        usedPulses += sent
                        if (sent == 0) break
                        previousCheck = postCheck
                    }
                }
            } finally {
                _adjustingTargetSpeed.value = null
            }
        }
    }

    private suspend fun stepToTarget(
        target: Int,
        conventional: Boolean,
        increaseDelayMs: Long,
        decreaseDelayMs: Long,
        maxPulses: Int,
        deadlineElapsedMs: Long? = null,
    ): Int {
        var current = if (conventional) {
            CcsRememberedSetpoint.kmh.value ?: run {
                logDiag("CCS preset aborted: no remembered setpoint after activation target=$target")
                return 0
            }
        } else {
            currentSetSpeedKmh() ?: vehicleSpeedKmh().coerceAtLeast(30)
        }
        var pulses = 0
        while (current != target && pulses < maxPulses) {
            if (deadlineElapsedMs != null && SystemClock.uptimeMillis() >= deadlineElapsedMs) {
                logDiag("CCS preset deadline reached target=$target remembered=$current pulses=$pulses")
                break
            }
            val cs = currentAccCruiseState()
            if (cs != AccCruiseState.Active && cs != AccCruiseState.Override) {
                logDiag("Cruise no longer active ($cs), stopping stepping loop")
                break
            }

            val increasing = current < target
            val propertyId = if (increasing) {
                MbCanKnownVehiclePropertyId.MFS_RES_PLUS
            } else {
                MbCanKnownVehiclePropertyId.MFS_SET_MINUS
            }
            if (conventional) {
                CcsRememberedSetpoint.markOurPulse(CCS_PULSE_WINDOW_EXTENSION_MS)
            }
            if (!pulse(propertyId)) {
                logDiag("Cruise stepping aborted: MFS write failed prop=$propertyId target=$target")
                break
            }
            if (conventional) {
                CcsRememberedSetpoint.markOurPulse(CCS_PULSE_WINDOW_EXTENSION_MS)
                CcsRememberedSetpoint.nudgeBy(
                    delta = if (increasing) 1 else -1,
                    reason = "preset_stepping",
                    presetOwned = true,
                )
            }
            delay(if (increasing) increaseDelayMs else decreaseDelayMs)

            current = currentSetSpeedKmh() ?: (current + if (increasing) 1 else -1)
            pulses++
        }
        return pulses
    }

    fun launchStatusSingleTap(context: Context) {
        setSmartSpeedLimitActive(false)
        if (LauncherDevVehicleState.simulateEnabled) {
            val active = LauncherDevVehicleState.adasCruiseActive
            if (active) {
                LauncherDevVehicleState.adasCruiseActive = false
            } else {
                LauncherDevVehicleState.adasCruiseActive = true
                val speed = getRememberedSetpoint(context) ?: 90
                CanDataRepository.updateCruiseSetSpeed(speed.toUInt())
            }
            return
        }

        launchExclusive {
            val state = currentAccCruiseState()
            DiagFileLog.i(TAG, "launchStatusSingleTap state=$state")

            when (state) {
                AccCruiseState.Fault -> {
                    DiagFileLog.w(TAG, "Single tap in Fault state, ignored")
                }
                AccCruiseState.Active, AccCruiseState.Override -> {
                    val conventional = isConventionalCruise()
                    logDiag(
                        "Single tap in Active/Override -> " +
                            if (conventional) "pause via MFS_CANCEL (212)" else "turn off via MFS_CRUISE_CONTROL (210)",
                    )
                    currentSetSpeedKmh()?.let { LauncherAppConfigStore.setLastCruiseSpeedKmh(context, it) }
                    _adjustingTargetSpeed.value = null
                    LauncherAdasRepository.clearTimeGapFlash()
                    if (conventional) {
                        CcsRememberedSetpoint.markOurPulse()
                        pulse(MbCanKnownVehiclePropertyId.MFS_CANCEL)
                    } else {
                        pulse(MbCanKnownVehiclePropertyId.MFS_CRUISE_CONTROL)
                    }
                }
                AccCruiseState.Off -> {
                    if (isConventionalCruise()) {
                        logDiag("Single tap in Off (CCS) -> MFS_CRUISE_CONTROL (210), wait Standby/Active, then MFS_SET_MINUS (214)")
                        CcsRememberedSetpoint.clear("ccs_single_tap_off")
                        CcsRememberedSetpoint.markOurPulse(CCS_PULSE_WINDOW_EXTENSION_MS)
                        if (!pulse(MbCanKnownVehiclePropertyId.MFS_CRUISE_CONTROL)) {
                            logDiag("CCS single tap aborted: enable write failed")
                            return@launchExclusive
                        }
                        val enteredReady = waitPredicate(CCS_ENGAGE_TIMEOUT_MS) {
                            val s = currentAccCruiseState()
                            s == AccCruiseState.Standby || s == AccCruiseState.Active || s == AccCruiseState.Override
                        }
                        if (!enteredReady) {
                            DiagFileLog.w(TAG, "CCS enable timeout waiting for Standby/Active")
                            return@launchExclusive
                        }
                        val readyState = currentAccCruiseState()
                        if (readyState == AccCruiseState.Active || readyState == AccCruiseState.Override) {
                            logDiag("CCS became $readyState immediately")
                            CcsRememberedSetpoint.captureFromVehicleSpeed("ccs_single_tap_off_immediate")
                            val speed = (CcsRememberedSetpoint.kmh.value ?: vehicleSpeedKmh()).coerceAtLeast(30)
                            updateRememberedSetpoint(context, speed)
                            conventionalCruiseStandby = false
                            return@launchExclusive
                        }
                        if (readyState == AccCruiseState.Standby) {
                            delay(CCS_POST_ENABLE_DELAY_MS)
                            val becameActive = engageConventionalFromStandby(
                                action = CcsStandbyEngageAction.SetMinusCaptureCurrent,
                                captureReason = "ccs_single_tap_off_set_minus",
                            )
                            if (becameActive) {
                                val speed = (CcsRememberedSetpoint.kmh.value ?: vehicleSpeedKmh()).coerceAtLeast(30)
                                updateRememberedSetpoint(context, speed)
                            }
                        }
                    } else {
                        DiagFileLog.i(TAG, "Single tap in Off -> pulse MFS_CRUISE_CONTROL (210) then delay 500ms -> pulse MFS_SET_MINUS (214)")
                        pulse(MbCanKnownVehiclePropertyId.MFS_CRUISE_CONTROL)
                        delay(500L)
                        pulse(MbCanKnownVehiclePropertyId.MFS_SET_MINUS)
                        val speed = vehicleSpeedKmh().coerceAtLeast(30)
                        updateRememberedSetpoint(context, speed)
                    }
                }
                AccCruiseState.Standby -> {
                    if (isConventionalCruise()) {
                        val remembered = CcsRememberedSetpoint.kmh.value?.takeIf { it > 0 }
                        val action = decideConventionalSingleTapStandby(remembered)
                        val becameActive = engageConventionalFromStandby(
                            action = action,
                            captureReason = if (action == CcsStandbyEngageAction.SetMinusCaptureCurrent) {
                                "ccs_single_tap_standby_set_minus"
                            } else {
                                "ccs_single_tap_standby_res_plus"
                            },
                        )
                        if (becameActive) {
                            val speed = (CcsRememberedSetpoint.kmh.value ?: vehicleSpeedKmh()).coerceAtLeast(30)
                            updateRememberedSetpoint(context, speed)
                        }
                    } else {
                        DiagFileLog.i(TAG, "Single tap in Standby -> pulse MFS_SET_MINUS (214)")
                        pulse(MbCanKnownVehiclePropertyId.MFS_SET_MINUS)
                        val speed = vehicleSpeedKmh().coerceAtLeast(30)
                        updateRememberedSetpoint(context, speed)
                    }
                }
            }
        }
    }

    fun launchNgpWithSetMinus(context: Context) {
        setSmartSpeedLimitActive(false)
        if (LauncherDevVehicleState.simulateEnabled) {
            LauncherDevVehicleState.toggleAdasLanes()
            LauncherDevVehicleState.adasCruiseActive = LauncherDevVehicleState.adasLanesActive
            return
        }

        sendToggleTjaIca(context)

        launchExclusive {
            val state = currentAccCruiseState()
            DiagFileLog.i(TAG, "launchNgpWithSetMinus state=$state")

            when (state) {
                AccCruiseState.Off -> {
                    DiagFileLog.i(TAG, "NGP tap in Off -> pulse MFS_CRUISE_CONTROL (210) then delay 500ms -> pulse MFS_SET_MINUS (214)")
                    pulse(MbCanKnownVehiclePropertyId.MFS_CRUISE_CONTROL)
                    delay(500L)
                    pulse(MbCanKnownVehiclePropertyId.MFS_SET_MINUS)
                    val speed = vehicleSpeedKmh().coerceAtLeast(30)
                    updateRememberedSetpoint(context, speed)
                }
                AccCruiseState.Standby -> {
                    DiagFileLog.i(TAG, "NGP tap in Standby -> delay 500ms -> pulse MFS_SET_MINUS (214)")
                    delay(500L)
                    pulse(MbCanKnownVehiclePropertyId.MFS_SET_MINUS)
                    val speed = vehicleSpeedKmh().coerceAtLeast(30)
                    updateRememberedSetpoint(context, speed)
                }
                else -> {
                    // Cruise is already active
                }
            }
        }
    }

    /**
     * Idempotently engages cruise control (without toggling it off if already Active/Override).
     * When [preferNgp] is true and NGP is available, also enables TJA/ICA if it is not already On.
     */
    fun launchEngageCruiseOrNgp(
        context: Context,
        preferNgp: Boolean,
        keepSmartSpeedLimit: Boolean = false,
    ) {
        if (!keepSmartSpeedLimit) {
            setSmartSpeedLimitActive(false)
        }
        val appCtx = context.applicationContext
        val conventional = isConventionalCruise()
        val useNgp = preferNgp && isNgpAvailableForCruise(conventional, UniversalCanRepository.tjaIcaState.value)

        if (LauncherDevVehicleState.simulateEnabled) {
            LauncherDevVehicleState.adasCruiseActive = true
            val speed = getRememberedSetpoint(appCtx) ?: 90
            CanDataRepository.updateCruiseSetSpeed(speed.toUInt())
            if (useNgp) {
                LauncherDevVehicleState.adasLanesActive = true
                LauncherDevVehicleState.adasLkaActive = true
            }
            return
        }

        launchExclusive {
            val state = currentAccCruiseState()
            DiagFileLog.i(
                TAG,
                "launchEngageCruiseOrNgp state=$state preferNgp=$preferNgp useNgp=$useNgp conventional=$conventional",
            )
            if (state == AccCruiseState.Fault) {
                DiagFileLog.w(TAG, "Cruise engage ignored: Fault state")
                return@launchExclusive
            }

            if (useNgp && UniversalCanRepository.tjaIcaState.value !is MbCanBinaryState.On) {
                UniversalCanRepository.execute(
                    MbCanCommand.SetProperty(MbCanKnownVehiclePropertyId.TJA_ICA, 2),
                    recordInProfile = false,
                )
            }

            when (state) {
                AccCruiseState.Off -> {
                    if (conventional) {
                        CcsRememberedSetpoint.clear("ccs_voice_off")
                        CcsRememberedSetpoint.markOurPulse(CCS_PULSE_WINDOW_EXTENSION_MS)
                        if (!pulse(MbCanKnownVehiclePropertyId.MFS_CRUISE_CONTROL)) {
                            logDiag("CCS voice engage aborted: enable write failed")
                            return@launchExclusive
                        }
                        val enteredReady = waitPredicate(CCS_ENGAGE_TIMEOUT_MS) {
                            val s = currentAccCruiseState()
                            s == AccCruiseState.Standby || s == AccCruiseState.Active || s == AccCruiseState.Override
                        }
                        if (!enteredReady) {
                            DiagFileLog.w(TAG, "CCS voice enable timeout waiting for Standby/Active")
                            return@launchExclusive
                        }
                        val readyState = currentAccCruiseState()
                        if (readyState == AccCruiseState.Active || readyState == AccCruiseState.Override) {
                            CcsRememberedSetpoint.captureFromVehicleSpeed("ccs_voice_off_immediate")
                            val speed = (CcsRememberedSetpoint.kmh.value ?: vehicleSpeedKmh()).coerceAtLeast(30)
                            updateRememberedSetpoint(appCtx, speed)
                            conventionalCruiseStandby = false
                        } else if (readyState == AccCruiseState.Standby) {
                            delay(CCS_POST_ENABLE_DELAY_MS)
                            val becameActive = engageConventionalFromStandby(
                                action = CcsStandbyEngageAction.SetMinusCaptureCurrent,
                                captureReason = "ccs_voice_off_set_minus",
                            )
                            if (becameActive) {
                                val speed = (CcsRememberedSetpoint.kmh.value ?: vehicleSpeedKmh()).coerceAtLeast(30)
                                updateRememberedSetpoint(appCtx, speed)
                            }
                        }
                    } else {
                        pulse(MbCanKnownVehiclePropertyId.MFS_CRUISE_CONTROL)
                        delay(500L)
                        pulse(MbCanKnownVehiclePropertyId.MFS_SET_MINUS)
                        val speed = vehicleSpeedKmh().coerceAtLeast(30)
                        updateRememberedSetpoint(appCtx, speed)
                    }
                }
                AccCruiseState.Standby -> {
                    if (conventional) {
                        val remembered = CcsRememberedSetpoint.kmh.value?.takeIf { it > 0 }
                        val action = decideConventionalSingleTapStandby(remembered)
                        val becameActive = engageConventionalFromStandby(
                            action = action,
                            captureReason = if (action == CcsStandbyEngageAction.SetMinusCaptureCurrent) {
                                "ccs_voice_standby_set_minus"
                            } else {
                                "ccs_voice_standby_res_plus"
                            },
                        )
                        if (becameActive) {
                            val speed = (CcsRememberedSetpoint.kmh.value ?: vehicleSpeedKmh()).coerceAtLeast(30)
                            updateRememberedSetpoint(appCtx, speed)
                        }
                    } else {
                        if (useNgp) {
                            delay(500L)
                        }
                        pulse(MbCanKnownVehiclePropertyId.MFS_SET_MINUS)
                        val speed = vehicleSpeedKmh().coerceAtLeast(30)
                        updateRememberedSetpoint(appCtx, speed)
                    }
                }
                AccCruiseState.Active, AccCruiseState.Override -> {
                    // Already active — do not toggle off.
                }
            }
        }
    }

    /**
     * Enables NGP (when available, falling back to ACC/conventional cruise) and after [delayMs]
     * applies the current effective speed limit plus configured offset.
     */
    fun launchSmartCruiseWithSpeedLimit(
        context: Context,
        delayMs: Long = SMART_CRUISE_SPEED_LIMIT_DELAY_MS,
    ) {
        val appCtx = context.applicationContext
        smartCruiseSpeedLimitJob?.cancel()
        smartCruiseSpeedLimitJob = null
        setSmartSpeedLimitActive(true)
        launchEngageCruiseOrNgp(appCtx, preferNgp = true, keepSmartSpeedLimit = true)
        smartCruiseSpeedLimitJob = scope.launch {
            delay(delayMs.coerceAtLeast(0L))
            if (!_isSmartSpeedLimitActive.value) return@launch
            val state = currentAccCruiseState()
            if (state == AccCruiseState.Fault) {
                DiagFileLog.w(TAG, "Smart cruise speed limit skipped: Fault state")
                return@launch
            }
            val limit = currentEffectiveSpeedLimit(appCtx)
            val offset = LauncherAppConfigStore.adasAccSpeedOffset(appCtx)
            if (limit != null) {
                val rawTarget = limit + offset
                val clampedTarget = computeSmartCruiseTargetSpeed(limit, offset)
                DiagFileLog.i(
                    TAG,
                    "Smart cruise applying speed limit after ${delayMs}ms: limit=$limit offset=$offset target=$clampedTarget",
                )
                applySpeedLimitPreset(appCtx, rawTarget)
            } else {
                DiagFileLog.i(TAG, "Smart cruise speed limit skipped after ${delayMs}ms: limit unknown")
            }
        }
    }

    fun launchStatusSwipeUp(context: Context) {
        setSmartSpeedLimitActive(false)
        if (LauncherDevVehicleState.simulateEnabled) {
            val current = currentSetSpeedKmh() ?: vehicleSpeedKmh().coerceAtLeast(30)
            val next = (current + 1).coerceIn(30, 160)
            CanDataRepository.updateCruiseSetSpeed(next.toUInt())
            LauncherDevVehicleState.adasCruiseActive = true
            return
        }

        launchExclusive {
            val state = currentAccCruiseState()
            DiagFileLog.i(TAG, "launchStatusSwipeUp state=$state")

            when (state) {
                AccCruiseState.Standby -> {
                    logDiag("SwipeUp in Standby -> pulse MFS_RES_PLUS (213)")
                    if (isConventionalCruise()) {
                        CcsRememberedSetpoint.markOurPulse()
                    }
                    pulse(MbCanKnownVehiclePropertyId.MFS_RES_PLUS)
                    if (isConventionalCruise()) {
                        conventionalCruiseStandby = false
                    }
                }
                AccCruiseState.Active, AccCruiseState.Override -> {
                    logDiag("SwipeUp in Active/Override -> pulse MFS_RES_PLUS (213) (+1 km/h)")
                    if (isConventionalCruise()) {
                        CcsRememberedSetpoint.markOurPulse()
                    }
                    val sent = pulse(MbCanKnownVehiclePropertyId.MFS_RES_PLUS)
                    if (isConventionalCruise() && sent) {
                        CcsRememberedSetpoint.nudgeBy(1, "swipe_up")
                    }
                    val cur = currentSetSpeedKmh() ?: getRememberedSetpoint(context) ?: vehicleSpeedKmh()
                    updateRememberedSetpoint(context, (cur + 1).coerceIn(30, 160))
                }
                AccCruiseState.Off, AccCruiseState.Fault -> {
                    DiagFileLog.i(TAG, "SwipeUp in $state -> ignored")
                }
            }
        }
    }

    fun launchStatusSwipeDown(context: Context) {
        setSmartSpeedLimitActive(false)
        if (LauncherDevVehicleState.simulateEnabled) {
            val current = currentSetSpeedKmh() ?: vehicleSpeedKmh().coerceAtLeast(30)
            val next = (current - 1).coerceIn(30, 160)
            CanDataRepository.updateCruiseSetSpeed(next.toUInt())
            LauncherDevVehicleState.adasCruiseActive = true
            return
        }

        launchExclusive {
            val state = currentAccCruiseState()
            DiagFileLog.i(TAG, "launchStatusSwipeDown state=$state")

            when (state) {
                AccCruiseState.Standby -> {
                    if (isConventionalCruise()) {
                        val becameActive = engageConventionalFromStandby(
                            action = CcsStandbyEngageAction.SetMinusCaptureCurrent,
                            captureReason = "swipe_down_standby",
                        )
                        if (becameActive) {
                            val speed = (CcsRememberedSetpoint.kmh.value ?: vehicleSpeedKmh()).coerceAtLeast(30)
                            updateRememberedSetpoint(context, speed)
                        }
                    } else {
                        logDiag("SwipeDown in Standby -> pulse MFS_SET_MINUS (214)")
                        pulse(MbCanKnownVehiclePropertyId.MFS_SET_MINUS)
                        val speed = vehicleSpeedKmh().coerceAtLeast(30)
                        updateRememberedSetpoint(context, speed)
                    }
                }
                AccCruiseState.Active, AccCruiseState.Override -> {
                    logDiag("SwipeDown in Active/Override -> pulse MFS_SET_MINUS (214) (-1 km/h)")
                    if (isConventionalCruise()) {
                        CcsRememberedSetpoint.markOurPulse()
                    }
                    val sent = pulse(MbCanKnownVehiclePropertyId.MFS_SET_MINUS)
                    if (isConventionalCruise() && sent) {
                        CcsRememberedSetpoint.nudgeBy(-1, "swipe_down")
                    }
                    val cur = currentSetSpeedKmh() ?: getRememberedSetpoint(context) ?: vehicleSpeedKmh()
                    updateRememberedSetpoint(context, (cur - 1).coerceIn(30, 160))
                }
                AccCruiseState.Off, AccCruiseState.Fault -> {
                    DiagFileLog.i(TAG, "SwipeDown in $state -> ignored")
                }
            }
        }
    }

    fun launchFullOff(context: Context) {
        setSmartSpeedLimitActive(false)
        if (isConventionalCruise()) {
            conventionalCruiseStandby = false
        }
        adjustJob?.cancel()
        _adjustingTargetSpeed.value = null
        CcsRememberedSetpoint.clear("ccs_full_off")
        LauncherAdasRepository.clearTimeGapFlash()
        if (LauncherDevVehicleState.simulateEnabled) {
            CanDataRepository.updateCruiseSetSpeed(0u)
            LauncherDevVehicleState.adasCruiseActive = false
            LauncherDevVehicleState.adasLanesActive = false
            LauncherDevVehicleState.adasLkaActive = false
            LauncherDevVehicleState.clearTimeGapFlash()
            return
        }
        scope.launch {
            mutex.withLock {
                pulse(MbCanKnownVehiclePropertyId.MFS_CRUISE_CONTROL)
            }
        }
    }

    fun applyPreset(context: Context, targetKmh: Int) {
        setSmartSpeedLimitActive(false)
        launchEngageToTarget(context, targetKmh, isFromSpeedLimit = false)
    }

    fun currentEffectiveSpeedLimit(context: Context): Int? {
        val navState = YandexNavRepository.state.value
        val navSpeedVisible = LauncherAppConfigStore.navSpeedVisible(context)
        val rawYandexLimit = navState.speedLimit?.filter { it.isDigit() }?.toIntOrNull()
        val yandexLimit = if (navSpeedVisible) rawYandexLimit else null
        val tsrSystemEnabled = LauncherAppConfigStore.tsrSystemEnabled(context)
        val classicSpeedLimitVisible = LauncherAppConfigStore.classicSpeedLimitVisible(context)
        val adas = LauncherDevVehicleState.adasStateOrNull() ?: LauncherAdasRepository.state.value
        val rawCameraLimit = adas.speedLimitKmh ?: adas.tsr.speedLimitKmh.takeIf { adas.tsr.valid }
        val cameraLimit = if (tsrSystemEnabled && (classicSpeedLimitVisible || navSpeedVisible)) {
            if (yandexLimit != null) null else rawCameraLimit
        } else null
        val effective = yandexLimit ?: cameraLimit
        if (effective != null) {
            lastKnownSpeedLimit = effective
        }
        return effective ?: lastKnownSpeedLimit
    }

    private fun triggerSmartAccOnOverrideExit(context: Context) {
        val adasAccBySpeedLimitEnabled = LauncherAppConfigStore.adasAccBySpeedLimitEnabled(context)
        if (!adasAccBySpeedLimitEnabled) {
            DiagFileLog.i(TAG, "Override -> Active: adasAccBySpeedLimitEnabled is false, keeping active state only")
            setSmartSpeedLimitActive(true)
            return
        }
        val limit = currentEffectiveSpeedLimit(context) ?: lastKnownSpeedLimit
        val offset = LauncherAppConfigStore.adasAccSpeedOffset(context)
        if (limit != null) {
            val targetSpeed = limit + offset
            DiagFileLog.i(TAG, "Override -> Active: trigger Smart ACC target=$targetSpeed km/h (limit=$limit, offset=$offset)")
            applySpeedLimitPreset(context, targetSpeed)
        } else {
            DiagFileLog.i(TAG, "Override -> Active: no speed limit known, keeping smart speed limit active")
            setSmartSpeedLimitActive(true)
        }
    }

    fun applySpeedLimitPreset(context: Context, targetKmh: Int) {
        val offset = LauncherAppConfigStore.adasAccSpeedOffset(context)
        lastKnownSpeedLimit = targetKmh - offset
        setSmartSpeedLimitActive(true)
        launchEngageToTarget(context, targetKmh, isFromSpeedLimit = true)
    }

    fun setNgpEnabled(context: Context, enabled: Boolean) {
        LauncherAppConfigStore.setNgpEnabled(context, enabled)
        val cruiseActive = currentAccCruiseState() == AccCruiseState.Active
        if (LauncherDevVehicleState.simulateEnabled) {
            LauncherDevVehicleState.adasLanesActive = cruiseActive && enabled
            LauncherDevVehicleState.adasLkaActive = cruiseActive && enabled
            return
        }
        scope.launch {
            UniversalCanRepository.execute(
                MbCanCommand.SetProperty(
                    MbCanKnownVehiclePropertyId.TJA_ICA,
                    if (enabled) 2 else 1,
                )
            )
        }
    }

    fun toggleCruise(context: Context, currentSpeedKmh: Int? = null) {
        val state = currentAccCruiseState()
        if (state == AccCruiseState.Active || state == AccCruiseState.Standby) {
            currentSetSpeedKmh()?.let { LauncherAppConfigStore.setLastCruiseSpeedKmh(context, it) }
            launchFullOff(context)
        } else {
            val targetKmh = (currentSpeedKmh?.takeIf { it >= 30 })
                ?: LauncherAppConfigStore.lastCruiseSpeedKmh(context)
            launchEngageToTarget(context, targetKmh)
        }
    }

    fun setTimeGap(context: Context, level: Int) {
        val validLevel = level.coerceIn(0, 3)
        val storedLevel = if (validLevel in 0..2) validLevel + 1 else validLevel
        LauncherAppConfigStore.setTimeGapLevel(context, storedLevel)
        LauncherAdasRepository.triggerTimeGapFlash(3000L)
        if (LauncherDevVehicleState.simulateEnabled) {
            LauncherDevVehicleState.adasTimeGapLevel = validLevel
            LauncherDevVehicleState.triggerTimeGapFlash(3000L)
            return
        }
        scope.launch {
            mutex.withLock {
                pulse(MbCanKnownVehiclePropertyId.MFS_TIME_GAP)
            }
        }
    }

    private suspend fun pulse(propertyId: Int): Boolean = withContext(Dispatchers.IO) {
        val result = UniversalCanRepository.execute(MbCanCommand.SetProperty(propertyId, 1))
        logDiag(
            "MFS write prop=$propertyId value=1 success=${result.success} " +
                "message=${result.message} state=${currentAccCruiseState()} " +
                "remembered=${CcsRememberedSetpoint.kmh.value} actual=${vehicleSpeedKmh()}",
        )
        result.success
    }
}
