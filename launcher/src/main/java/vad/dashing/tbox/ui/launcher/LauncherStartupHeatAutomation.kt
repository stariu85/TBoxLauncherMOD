package vad.dashing.tbox.ui.launcher

import android.content.Context
import android.os.SystemClock
import android.util.Log
import java.util.ArrayDeque
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import vad.dashing.tbox.CanDataRepository
import vad.dashing.tbox.DclLogRecorder
import vad.dashing.tbox.LauncherHomeActivityHolder
import vad.dashing.tbox.mbcan.MbCanBinaryState
import vad.dashing.tbox.mbcan.MbCanKnownVehiclePropertyId
import vad.dashing.tbox.mbcan.MbCanSeatModeState
import vad.dashing.tbox.mbcan.MbCanSeatSlot
import vad.dashing.tbox.mbcan.MbCanSignal
import vad.dashing.tbox.mbcan.UniversalCanRepository
import vad.dashing.tbox.ui.sendSetMbCanProperty

internal const val STARTUP_HEAT_ENGINE_RPM_THRESHOLD = 100f
internal const val STARTUP_HEAT_ENGINE_START_DELAY_MS = 5_000L
internal const val STARTUP_HEAT_ENABLE_STAGGER_MS = 1_000L
internal const val STARTUP_HEAT_BINARY_ON_VALUE = 2
internal const val SEAT_HEAT_RAW_LEVEL_3 = 4

internal enum class StartupHeatTarget {
    FRONT_WINDSCREEN,
    FRONT_WINDSCREEN_DEFROST,
    REAR_WINDOW_AND_MIRRORS,
    STEERING_WHEEL,
    SEAT_FRONT_LEFT,
    SEAT_FRONT_RIGHT,
    SEAT_REAR_LEFT,
    SEAT_REAR_RIGHT,
}

internal data class StartupHeatConfig(
    val windscreenEnabled: Boolean,
    val rearMirrorsEnabled: Boolean,
    val windscreenDefrostEnabled: Boolean = false,
    val steeringWheelEnabled: Boolean = false,
    val seatFlEnabled: Boolean,
    val seatFrEnabled: Boolean,
    val seatRlEnabled: Boolean,
    val seatRrEnabled: Boolean,
    val seatOutsideThresholdC: Int,
    val seatInsideThresholdC: Int,
    val glassOutsideThresholdC: Int,
    val seatUseInsideTemp: Boolean = true,
) {
    val anyGlassEnabled: Boolean
        get() = windscreenEnabled || windscreenDefrostEnabled || rearMirrorsEnabled

    val anySeatGroupEnabled: Boolean
        get() = steeringWheelEnabled ||
            seatFlEnabled ||
            seatFrEnabled ||
            seatRlEnabled ||
            seatRrEnabled

    val anyElementEnabled: Boolean
        get() = anyGlassEnabled || anySeatGroupEnabled

    fun clamped(): StartupHeatConfig = copy(
        seatOutsideThresholdC = seatOutsideThresholdC.coerceIn(
            AUTOMATION_STARTUP_HEAT_SEAT_TEMP_MIN_C,
            AUTOMATION_STARTUP_HEAT_SEAT_TEMP_MAX_C,
        ),
        seatInsideThresholdC = seatInsideThresholdC.coerceIn(
            AUTOMATION_STARTUP_HEAT_SEAT_TEMP_MIN_C,
            AUTOMATION_STARTUP_HEAT_SEAT_TEMP_MAX_C,
        ),
        glassOutsideThresholdC = glassOutsideThresholdC.coerceIn(
            AUTOMATION_STARTUP_HEAT_GLASS_TEMP_MIN_C,
            AUTOMATION_STARTUP_HEAT_GLASS_TEMP_MAX_C,
        ),
    )
}

internal enum class StartupHeatPhase {
    WAITING_LAUNCHER_READY,
    WAITING_INITIAL_RPM,
    WAITING_ENGINE_START,
    ENGINE_START_DELAY,
    READY_TO_APPLY,
    COMPLETED,
}

internal data class StartupHeatEvaluation(
    val targetsToEnable: List<StartupHeatTarget> = emptyList(),
    val startEngineDelayTimer: Boolean = false,
    val cancelEngineDelayTimer: Boolean = false,
    val completed: Boolean = false,
)

internal fun resolveStartupHeatStaggerDelayMs(
    lastSentAtMs: Long?,
    nowMs: Long,
    intervalMs: Long = STARTUP_HEAT_ENABLE_STAGGER_MS,
): Long {
    if (lastSentAtMs == null || intervalMs <= 0L) return 0L
    val elapsed = (nowMs - lastSentAtMs).coerceAtLeast(0L)
    return (intervalMs - elapsed).coerceAtLeast(0L)
}

/**
 * Pure event-driven state machine for enabling selected heaters once at system startup.
 *
 * Scenarios:
 * - If the launcher finishes loading while the engine is already running (`rpm > 100`),
 *   heaters are enabled immediately once the required temperature readings arrive.
 * - If the launcher finishes loading before the engine starts (`rpm <= 100`), it waits for
 *   `rpm > 100`, waits [STARTUP_HEAT_ENGINE_START_DELAY_MS] (5 s), and then enables heaters
 *   once the required temperature readings arrive.
 * - Each group (glass/mirrors and seats) is evaluated at most once per startup session.
 */
internal class StartupHeatStateMachine {
    var phase: StartupHeatPhase = StartupHeatPhase.WAITING_LAUNCHER_READY
        private set

    private var glassEvaluated: Boolean = false
    private var seatsEvaluated: Boolean = false

    fun reset() {
        phase = StartupHeatPhase.WAITING_LAUNCHER_READY
        glassEvaluated = false
        seatsEvaluated = false
    }

    fun evaluate(
        firstDrawComplete: Boolean,
        rpm: Float?,
        outsideTempC: Float?,
        insideTempC: Float?,
        config: StartupHeatConfig,
    ): StartupHeatEvaluation {
        if (phase == StartupHeatPhase.COMPLETED) {
            return StartupHeatEvaluation(completed = true)
        }
        val clamped = config.clamped()
        if (!clamped.anyElementEnabled) {
            return StartupHeatEvaluation()
        }

        val validRpm = rpm?.takeIf { it.isFinite() && it >= 0f }
        val engineRunning = validRpm != null && validRpm > STARTUP_HEAT_ENGINE_RPM_THRESHOLD

        if (phase == StartupHeatPhase.WAITING_LAUNCHER_READY) {
            if (!firstDrawComplete) return StartupHeatEvaluation()
            phase = StartupHeatPhase.WAITING_INITIAL_RPM
        }

        if (phase == StartupHeatPhase.WAITING_INITIAL_RPM) {
            if (validRpm == null) return StartupHeatEvaluation()
            phase = if (engineRunning) {
                StartupHeatPhase.READY_TO_APPLY
            } else {
                StartupHeatPhase.WAITING_ENGINE_START
            }
        }

        if (phase == StartupHeatPhase.WAITING_ENGINE_START) {
            if (!engineRunning) return StartupHeatEvaluation()
            phase = StartupHeatPhase.ENGINE_START_DELAY
            return StartupHeatEvaluation(startEngineDelayTimer = true)
        }

        if (phase == StartupHeatPhase.ENGINE_START_DELAY) {
            if (validRpm != null && !engineRunning) {
                phase = StartupHeatPhase.WAITING_ENGINE_START
                return StartupHeatEvaluation(cancelEngineDelayTimer = true)
            }
            return StartupHeatEvaluation()
        }

        val targets = mutableListOf<StartupHeatTarget>()
        val validOutside = outsideTempC?.takeIf { it.isFinite() }
        val validInside = insideTempC?.takeIf { it.isFinite() }

        if (!glassEvaluated) {
            if (!clamped.anyGlassEnabled) {
                glassEvaluated = true
            } else if (validOutside != null) {
                glassEvaluated = true
                if (validOutside < clamped.glassOutsideThresholdC) {
                    if (clamped.windscreenEnabled) targets.add(StartupHeatTarget.FRONT_WINDSCREEN)
                    if (clamped.windscreenDefrostEnabled) {
                        targets.add(StartupHeatTarget.FRONT_WINDSCREEN_DEFROST)
                    }
                    if (clamped.rearMirrorsEnabled) {
                        targets.add(StartupHeatTarget.REAR_WINDOW_AND_MIRRORS)
                    }
                }
            }
        }

        if (!seatsEvaluated) {
            if (!clamped.anySeatGroupEnabled) {
                seatsEvaluated = true
            } else if (validOutside != null && (!clamped.seatUseInsideTemp || validInside != null)) {
                seatsEvaluated = true
                val insideOk = !clamped.seatUseInsideTemp ||
                    (validInside != null && validInside < clamped.seatInsideThresholdC)
                if (validOutside < clamped.seatOutsideThresholdC && insideOk) {
                    if (clamped.steeringWheelEnabled) targets.add(StartupHeatTarget.STEERING_WHEEL)
                    if (clamped.seatFlEnabled) targets.add(StartupHeatTarget.SEAT_FRONT_LEFT)
                    if (clamped.seatFrEnabled) targets.add(StartupHeatTarget.SEAT_FRONT_RIGHT)
                    if (clamped.seatRlEnabled) targets.add(StartupHeatTarget.SEAT_REAR_LEFT)
                    if (clamped.seatRrEnabled) targets.add(StartupHeatTarget.SEAT_REAR_RIGHT)
                }
            }
        }

        val finished = glassEvaluated && seatsEvaluated
        if (finished) {
            phase = StartupHeatPhase.COMPLETED
        }
        return StartupHeatEvaluation(
            targetsToEnable = targets,
            completed = finished,
        )
    }

    fun onEngineStartDelayCompleted(
        outsideTempC: Float?,
        insideTempC: Float?,
        config: StartupHeatConfig,
    ): StartupHeatEvaluation {
        if (phase != StartupHeatPhase.ENGINE_START_DELAY) {
            return StartupHeatEvaluation(completed = phase == StartupHeatPhase.COMPLETED)
        }
        phase = StartupHeatPhase.READY_TO_APPLY
        return evaluate(
            firstDrawComplete = true,
            rpm = null,
            outsideTempC = outsideTempC,
            insideTempC = insideTempC,
            config = config,
        )
    }
}

/**
 * Event-driven runtime for "Enable heaters on startup".
 *
 * Subscribes to launcher ready state, engine RPM, and outside/inside temperature flows only while
 * the automation is enabled and has not completed for the current startup session.
 */
internal object LauncherStartupHeatAutomation {
    private const val TAG = "StartupHeatAutomation"
    private const val SOURCE_INTEREST_ID = "automation_startup_heat"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val started = AtomicBoolean(false)
    private val lock = Any()
    private val stateMachine = StartupHeatStateMachine()
    private val observerJobs = mutableListOf<Job>()
    private val pendingTargetsToEnable = ArrayDeque<StartupHeatTarget>()
    private var engineDelayJob: Job? = null
    private var enableSequenceJob: Job? = null
    private var lastEnabledAtMs: Long? = null
    private var observersActive = false
    private var registeredSignals: Set<MbCanSignal> = emptySet()

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var enabled: Boolean = false

    @Volatile
    private var config: StartupHeatConfig = StartupHeatConfig(
        windscreenEnabled = false,
        rearMirrorsEnabled = false,
        steeringWheelEnabled = false,
        seatFlEnabled = false,
        seatFrEnabled = false,
        seatRlEnabled = false,
        seatRrEnabled = false,
        seatOutsideThresholdC = AUTOMATION_STARTUP_HEAT_SEAT_OUTSIDE_TEMP_DEFAULT_C,
        seatInsideThresholdC = AUTOMATION_STARTUP_HEAT_SEAT_INSIDE_TEMP_DEFAULT_C,
        glassOutsideThresholdC = AUTOMATION_STARTUP_HEAT_GLASS_OUTSIDE_TEMP_DEFAULT_C,
    )

    fun start(context: Context) {
        if (!started.compareAndSet(false, true)) return
        val appCtx = context.applicationContext
        appContext = appCtx
        applyCurrentSettings(appCtx)

        scope.launch {
            LauncherAppConfigStore.automationsRevisionFlow.collect {
                applyCurrentSettings(appCtx)
            }
        }
    }

    private fun readConfig(context: Context): StartupHeatConfig = StartupHeatConfig(
        windscreenEnabled = LauncherAppConfigStore.automationStartupHeatWindscreenEnabled(context),
        rearMirrorsEnabled = LauncherAppConfigStore.automationStartupHeatRearMirrorsEnabled(context),
        windscreenDefrostEnabled =
            LauncherAppConfigStore.automationStartupHeatWindscreenDefrostEnabled(context),
        steeringWheelEnabled =
            LauncherAppConfigStore.automationStartupHeatSteeringWheelEnabled(context),
        seatFlEnabled = LauncherAppConfigStore.automationStartupHeatSeatFlEnabled(context),
        seatFrEnabled = LauncherAppConfigStore.automationStartupHeatSeatFrEnabled(context),
        seatRlEnabled = LauncherAppConfigStore.automationStartupHeatSeatRlEnabled(context),
        seatRrEnabled = LauncherAppConfigStore.automationStartupHeatSeatRrEnabled(context),
        seatOutsideThresholdC = LauncherAppConfigStore.automationStartupHeatSeatOutsideTempC(context),
        seatInsideThresholdC = LauncherAppConfigStore.automationStartupHeatSeatInsideTempC(context),
        glassOutsideThresholdC =
            LauncherAppConfigStore.automationStartupHeatGlassOutsideTempC(context),
        seatUseInsideTemp = LauncherAppConfigStore.automationStartupHeatSeatUseInsideTemp(context),
    ).clamped()

    private fun requiredSignals(cfg: StartupHeatConfig): Set<MbCanSignal> {
        if (!cfg.anyElementEnabled) return emptySet()
        val signals = mutableSetOf(MbCanSignal.EngineRpm)
        if (cfg.windscreenEnabled) signals.add(MbCanSignal.FrontWindscreenHeat)
        if (cfg.windscreenDefrostEnabled) signals.add(MbCanSignal.HvacDefrosterFront)
        if (cfg.rearMirrorsEnabled) signals.add(MbCanSignal.HvacDefroster)
        if (cfg.steeringWheelEnabled) signals.add(MbCanSignal.SteeringWheelHeat)
        if (cfg.seatFlEnabled) signals.add(MbCanSignal.FrontLeftSeatMode)
        if (cfg.seatFrEnabled) signals.add(MbCanSignal.FrontRightSeatMode)
        if (cfg.seatRlEnabled) signals.add(MbCanSignal.RearLeftSeatMode)
        if (cfg.seatRrEnabled) signals.add(MbCanSignal.RearRightSeatMode)
        return signals
    }

    private fun applyCurrentSettings(context: Context) {
        val nextEnabled = LauncherAppConfigStore.automationStartupHeatEnabled(context)
        val nextConfig = readConfig(context)
        var evaluation: StartupHeatEvaluation? = null
        var signalsToRegister: Set<MbCanSignal>? = null
        var shouldStartObservers = false

        synchronized(lock) {
            val wasEnabled = enabled
            enabled = nextEnabled
            config = nextConfig

            if (!nextEnabled) {
                stopObserversLocked()
                cancelEnableSequenceLocked()
                stateMachine.reset()
                if (registeredSignals.isNotEmpty()) {
                    registeredSignals = emptySet()
                    signalsToRegister = emptySet()
                }
                return@synchronized
            }

            if (!wasEnabled) {
                cancelEnableSequenceLocked()
                stateMachine.reset()
            }

            if (stateMachine.phase == StartupHeatPhase.COMPLETED || !nextConfig.anyElementEnabled) {
                stopObserversLocked()
                val queueBusy = enableSequenceJob?.isActive == true || pendingTargetsToEnable.isNotEmpty()
                if (!queueBusy && registeredSignals.isNotEmpty()) {
                    registeredSignals = emptySet()
                    signalsToRegister = emptySet()
                }
                return@synchronized
            }

            val desiredSignals = requiredSignals(nextConfig)
            if (desiredSignals != registeredSignals) {
                registeredSignals = desiredSignals
                signalsToRegister = desiredSignals
            }
            if (!observersActive) {
                shouldStartObservers = true
            }
            evaluation = evaluateLocked()
        }

        signalsToRegister?.let(::registerSourceInterest)
        if (shouldStartObservers) {
            startObservers()
        }
        evaluation?.let(::handleEvaluation)
    }

    private fun registerSourceInterest(signals: Set<MbCanSignal>) {
        scope.launch {
            runCatching {
                UniversalCanRepository.setSourceSignals(SOURCE_INTEREST_ID, signals)
            }.onFailure { err ->
                Log.w(TAG, "setSourceSignals failed: ${err.message}", err)
            }
        }
    }

    private fun startObservers() {
        synchronized(lock) {
            if (!enabled || stateMachine.phase == StartupHeatPhase.COMPLETED) return
            stopObserversLocked()
            observersActive = true
            observerJobs += scope.launch {
                LauncherHomeActivityHolder.firstDrawFlow.collect { onSignalChanged() }
            }
            observerJobs += scope.launch {
                CanDataRepository.engineRPM.collect { onSignalChanged() }
            }
            observerJobs += scope.launch {
                UniversalCanRepository.engineRpmState.collect { onSignalChanged() }
            }
            observerJobs += scope.launch {
                CanDataRepository.outsideTemperature.collect { onSignalChanged() }
            }
            observerJobs += scope.launch {
                CanDataRepository.insideTemperature.collect { onSignalChanged() }
            }
        }
    }

    private fun onSignalChanged() {
        val evaluation = synchronized(lock) {
            if (!enabled || stateMachine.phase == StartupHeatPhase.COMPLETED) return
            evaluateLocked()
        }
        handleEvaluation(evaluation)
    }

    /** Caller must hold [lock]. */
    private fun evaluateLocked(): StartupHeatEvaluation {
        val rpm = CanDataRepository.engineRPM.value
            ?: UniversalCanRepository.engineRpmState.value
        val evaluation = stateMachine.evaluate(
            firstDrawComplete = LauncherHomeActivityHolder.isFirstDrawComplete,
            rpm = rpm,
            outsideTempC = CanDataRepository.outsideTemperature.value,
            insideTempC = CanDataRepository.insideTemperature.value,
            config = config,
        )
        if (evaluation.cancelEngineDelayTimer) {
            engineDelayJob?.cancel()
            engineDelayJob = null
        }
        if (evaluation.startEngineDelayTimer) {
            engineDelayJob?.cancel()
            engineDelayJob = scope.launch {
                delay(STARTUP_HEAT_ENGINE_START_DELAY_MS)
                onEngineDelayTimerFinished()
            }
        }
        return evaluation
    }

    private fun onEngineDelayTimerFinished() {
        val evaluation = synchronized(lock) {
            if (!enabled) return
            engineDelayJob = null
            stateMachine.onEngineStartDelayCompleted(
                outsideTempC = CanDataRepository.outsideTemperature.value,
                insideTempC = CanDataRepository.insideTemperature.value,
                config = config,
            )
        }
        handleEvaluation(evaluation)
    }

    private fun handleEvaluation(evaluation: StartupHeatEvaluation) {
        val context = appContext
        var clearSignalsNow = false
        synchronized(lock) {
            if (context != null && enabled && evaluation.targetsToEnable.isNotEmpty()) {
                evaluation.targetsToEnable.forEach { target ->
                    if (target !in pendingTargetsToEnable) {
                        pendingTargetsToEnable.addLast(target)
                    }
                }
                if (enableSequenceJob?.isActive != true) {
                    enableSequenceJob = scope.launch {
                        drainPendingTargets(context)
                    }
                }
            }
            if (evaluation.completed) {
                stopObserversLocked()
                val queueBusy = enableSequenceJob?.isActive == true || pendingTargetsToEnable.isNotEmpty()
                if (!queueBusy && registeredSignals.isNotEmpty()) {
                    registeredSignals = emptySet()
                    clearSignalsNow = true
                }
            }
        }
        if (clearSignalsNow) {
            registerSourceInterest(emptySet())
        }
    }

    private suspend fun drainPendingTargets(context: Context) {
        val clearSignalsAfterDrain: Boolean
        while (true) {
            val nextTarget: StartupHeatTarget
            val delayMs: Long
            synchronized(lock) {
                if (!enabled) {
                    pendingTargetsToEnable.clear()
                    enableSequenceJob = null
                    return
                }
                val polled = pendingTargetsToEnable.pollFirst()
                if (polled == null) {
                    enableSequenceJob = null
                    val shouldClearSignals = stateMachine.phase == StartupHeatPhase.COMPLETED &&
                        registeredSignals.isNotEmpty()
                    if (shouldClearSignals) {
                        registeredSignals = emptySet()
                    }
                    // Exit synchronized before dispatching source interest update.
                    clearSignalsAfterDrain = shouldClearSignals
                    break
                }
                nextTarget = polled
                delayMs = resolveStartupHeatStaggerDelayMs(
                    lastSentAtMs = lastEnabledAtMs,
                    nowMs = SystemClock.elapsedRealtime(),
                )
            }
            if (delayMs > 0L) {
                delay(delayMs)
            }
            val stillEnabled = synchronized(lock) { enabled }
            if (!stillEnabled) {
                synchronized(lock) {
                    pendingTargetsToEnable.clear()
                    enableSequenceJob = null
                }
                return
            }
            if (enableTargetIfNeeded(context, nextTarget)) {
                synchronized(lock) {
                    lastEnabledAtMs = SystemClock.elapsedRealtime()
                }
            }
        }
        if (clearSignalsAfterDrain) {
            registerSourceInterest(emptySet())
        }
    }

    private fun enableTargetIfNeeded(context: Context, target: StartupHeatTarget): Boolean {
        val (propertyId, value, alreadyOn) = when (target) {
            StartupHeatTarget.FRONT_WINDSCREEN -> Triple(
                MbCanKnownVehiclePropertyId.FRONT_WINDSCREEN_HEAT_SWITCH,
                STARTUP_HEAT_BINARY_ON_VALUE,
                UniversalCanRepository.frontWindscreenHeatState.value is MbCanBinaryState.On,
            )
            StartupHeatTarget.FRONT_WINDSCREEN_DEFROST -> Triple(
                MbCanKnownVehiclePropertyId.HVAC_FAN_DIRECTION,
                MbCanKnownVehiclePropertyId.HVAC_FAN_DIRECTION_DEFROST,
                UniversalCanRepository.hvacDefrosterFrontState.value is MbCanBinaryState.On,
            )
            StartupHeatTarget.REAR_WINDOW_AND_MIRRORS -> Triple(
                MbCanKnownVehiclePropertyId.HVAC_DEFROSTER_SWITCH,
                STARTUP_HEAT_BINARY_ON_VALUE,
                UniversalCanRepository.hvacDefrosterState.value is MbCanBinaryState.On,
            )
            StartupHeatTarget.STEERING_WHEEL -> Triple(
                MbCanKnownVehiclePropertyId.STEERING_WHEEL_HEAT_SWITCH,
                STARTUP_HEAT_BINARY_ON_VALUE,
                UniversalCanRepository.steeringWheelHeatState.value is MbCanBinaryState.On,
            )
            StartupHeatTarget.SEAT_FRONT_LEFT -> Triple(
                MbCanSeatSlot.FrontLeft.propertyId,
                SEAT_HEAT_RAW_LEVEL_3,
                isAlreadyMaxHeat(UniversalCanRepository.frontLeftSeatModeState.value),
            )
            StartupHeatTarget.SEAT_FRONT_RIGHT -> Triple(
                MbCanSeatSlot.FrontRight.propertyId,
                SEAT_HEAT_RAW_LEVEL_3,
                isAlreadyMaxHeat(UniversalCanRepository.frontRightSeatModeState.value),
            )
            StartupHeatTarget.SEAT_REAR_LEFT -> Triple(
                MbCanSeatSlot.RearLeft.propertyId,
                SEAT_HEAT_RAW_LEVEL_3,
                isAlreadyMaxHeat(UniversalCanRepository.rearLeftSeatModeState.value),
            )
            StartupHeatTarget.SEAT_REAR_RIGHT -> Triple(
                MbCanSeatSlot.RearRight.propertyId,
                SEAT_HEAT_RAW_LEVEL_3,
                isAlreadyMaxHeat(UniversalCanRepository.rearRightSeatModeState.value),
            )
        }
        if (alreadyOn) return false
        sendSetMbCanProperty(context, propertyId, value, recordForTraining = false)
        Log.i(TAG, "enabled $target (propertyId=$propertyId value=$value)")
        DclLogRecorder.log("AUTOMATION", "startupHeat $target prop=$propertyId val=$value")
        return true
    }

    private fun isAlreadyMaxHeat(state: MbCanSeatModeState): Boolean =
        state is MbCanSeatModeState.Heat && state.level == SEAT_HEAT_MAX_LEVEL

    /** Caller must hold [lock]. */
    private fun stopObserversLocked() {
        observersActive = false
        observerJobs.forEach { it.cancel() }
        observerJobs.clear()
        engineDelayJob?.cancel()
        engineDelayJob = null
    }

    /** Caller must hold [lock]. */
    private fun cancelEnableSequenceLocked() {
        enableSequenceJob?.cancel()
        enableSequenceJob = null
        pendingTargetsToEnable.clear()
        lastEnabledAtMs = null
    }
}
