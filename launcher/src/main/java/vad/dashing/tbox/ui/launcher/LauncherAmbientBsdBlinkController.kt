package vad.dashing.tbox.ui.launcher

import android.content.Context
import android.os.SystemClock
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import vad.dashing.tbox.DclLogRecorder
import vad.dashing.tbox.mbcan.AmbientLightDomain
import vad.dashing.tbox.mbcan.MbCanAvailability
import vad.dashing.tbox.mbcan.MbCanCommand
import vad.dashing.tbox.mbcan.MbCanKnownVehiclePropertyId
import vad.dashing.tbox.mbcan.MbCanSignal
import vad.dashing.tbox.mbcan.UniversalCanRepository

internal enum class AmbientBsdBlinkAction {
    NONE,
    START_BLINKING,
    KEEP_BLINKING,
    STOP_AND_RESTORE_ON,
    STOP_WITHOUT_RESTORE,
}

internal fun resolveAmbientBsdBlinkAction(
    blinkEnabled: Boolean,
    canAvailable: Boolean,
    atmoLightMode: Int?,
    hasBsdAlert: Boolean,
    currentlyBlinking: Boolean,
    lastConfirmedForceOn: Boolean,
): AmbientBsdBlinkAction {
    if (!blinkEnabled || !canAvailable) {
        return if (currentlyBlinking && canAvailable && !lastConfirmedForceOn) {
            AmbientBsdBlinkAction.STOP_AND_RESTORE_ON
        } else {
            AmbientBsdBlinkAction.STOP_WITHOUT_RESTORE
        }
    }

    if (currentlyBlinking) {
        return when {
            hasBsdAlert -> AmbientBsdBlinkAction.KEEP_BLINKING
            !lastConfirmedForceOn -> AmbientBsdBlinkAction.STOP_AND_RESTORE_ON
            else -> AmbientBsdBlinkAction.STOP_WITHOUT_RESTORE
        }
    }

    val lightIsOn = atmoLightMode != null && atmoLightMode != AmbientLightDomain.MODE_OFF
    return if (lightIsOn && hasBsdAlert) {
        AmbientBsdBlinkAction.START_BLINKING
    } else {
        AmbientBsdBlinkAction.NONE
    }
}

internal suspend fun runAmbientBsdBlinkLoop(
    stepIntervalMs: Long = 500L,
    maxRestoreRetries: Int = 2,
    restoreRetryDelayMs: Long = 250L,
    shouldRestoreOnStop: () -> Boolean,
    isCanAvailable: () -> Boolean,
    onConfirmedForceOnChanged: (Boolean) -> Unit,
    executeSetMode: suspend (Int) -> Boolean,
    nowMs: () -> Long = { SystemClock.elapsedRealtime() },
    delayBlock: suspend (Long) -> Unit = { delay(it) },
) {
    var confirmedForceOn = false
    onConfirmedForceOnChanged(false)
    try {
        while (currentCoroutineContext().isActive) {
            val offStartedAt = nowMs()
            confirmedForceOn = false
            onConfirmedForceOnChanged(false)
            executeSetMode(AmbientLightDomain.MODE_OFF)
            val offRemaining = stepIntervalMs - (nowMs() - offStartedAt)
            if (offRemaining > 0L) delayBlock(offRemaining)

            if (!currentCoroutineContext().isActive) break

            val onStartedAt = nowMs()
            val onSuccess = executeSetMode(AmbientLightDomain.MODE_FORCE)
            confirmedForceOn = onSuccess
            onConfirmedForceOnChanged(onSuccess)
            val onRemaining = stepIntervalMs - (nowMs() - onStartedAt)
            if (onRemaining > 0L) delayBlock(onRemaining)
        }
    } finally {
        withContext(NonCancellable) {
            if (shouldRestoreOnStop() && !confirmedForceOn && isCanAvailable()) {
                var attempt = 0
                while (attempt <= maxRestoreRetries && isCanAvailable()) {
                    if (executeSetMode(AmbientLightDomain.MODE_FORCE)) {
                        onConfirmedForceOnChanged(true)
                        break
                    }
                    attempt++
                    if (attempt <= maxRestoreRetries) {
                        delayBlock(restoreRetryDelayMs)
                    }
                }
            }
        }
    }
}

/**
 * Blinks ambient lighting between [AmbientLightDomain.MODE_OFF] and
 * [AmbientLightDomain.MODE_FORCE] once per second (500 ms OFF / 500 ms ON) while a red
 * BSD alert ([LauncherRearThreatLevel.Alert]) is active, and guarantees the final state
 * remains ON ([AmbientLightDomain.MODE_FORCE]).
 */
object LauncherAmbientBsdBlinkController {
    private const val SOURCE_ID = "ambient_bsd_blink"
    private const val BLINK_STEP_INTERVAL_MS = 500L
    private const val RESTORE_RETRY_DELAY_MS = 250L
    private const val MAX_RESTORE_RETRIES = 2

    private val REQUIRED_SIGNALS = setOf(MbCanSignal.AmbientLight)

    private data class ObservedInputs(
        val blinkEnabled: Boolean,
        val canAvailable: Boolean,
        val atmoLightMode: Int?,
        val hasBsdAlert: Boolean,
    )

    private val started = AtomicBoolean(false)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val _isBlinkingFlow = MutableStateFlow(false)
    val isBlinkingFlow: StateFlow<Boolean> = _isBlinkingFlow.asStateFlow()

    @Volatile
    private var blinkJob: Job? = null

    @Volatile
    private var lastConfirmedForceOn: Boolean = false

    @Volatile
    private var restoreOnStop: Boolean = true

    @Volatile
    private var latestCanAvailable: Boolean = false

    fun start(context: Context) {
        if (!started.compareAndSet(false, true)) return
        val appCtx = context.applicationContext

        val blinkEnabledFlow = LauncherAppConfigStore.ambientBsdBlinkRevisionFlow
            .map { LauncherAppConfigStore.ambientBsdBlinkEnabled(appCtx) }
            .distinctUntilChanged()

        val canAvailableFlow = UniversalCanRepository.availability
            .map { it is MbCanAvailability.Available }
            .distinctUntilChanged()

        scope.launch {
            combine(blinkEnabledFlow, canAvailableFlow) { enabled, canAvailable ->
                enabled to canAvailable
            }
                .distinctUntilChanged()
                .collectLatest { (enabled, canAvailable) ->
                    UniversalCanRepository.setSourceSignals(
                        SOURCE_ID,
                        if (enabled) REQUIRED_SIGNALS else emptySet(),
                    )
                    if (enabled && canAvailable) {
                        LauncherAdasRepository.ensureActive()
                    }
                }
        }

        val bsdAlertFlow = combine(
            LauncherAdasRepository.state,
            LauncherDevVehicleState.bsdAlertOverrideFlow,
        ) { adasLive, _ ->
            val currentAdas = LauncherDevVehicleState.adasStateOrNull() ?: adasLive
            currentAdas.rearThreats.bsdLeft == LauncherRearThreatLevel.Alert ||
                currentAdas.rearThreats.bsdRight == LauncherRearThreatLevel.Alert
        }.distinctUntilChanged()

        scope.launch {
            combine(
                blinkEnabledFlow,
                canAvailableFlow,
                UniversalCanRepository.atmoLightMode,
                bsdAlertFlow,
            ) { blinkEnabled, canAvailable, atmoMode, hasBsdAlert ->
                ObservedInputs(
                    blinkEnabled = blinkEnabled,
                    canAvailable = canAvailable,
                    atmoLightMode = atmoMode,
                    hasBsdAlert = hasBsdAlert,
                )
            }
                .distinctUntilChanged()
                .collect { inputs ->
                    latestCanAvailable = inputs.canAvailable
                    val activeJob = blinkJob
                    val currentlyBlinking = activeJob?.isActive == true
                    val action = resolveAmbientBsdBlinkAction(
                        blinkEnabled = inputs.blinkEnabled,
                        canAvailable = inputs.canAvailable,
                        atmoLightMode = inputs.atmoLightMode,
                        hasBsdAlert = inputs.hasBsdAlert,
                        currentlyBlinking = currentlyBlinking,
                        lastConfirmedForceOn = lastConfirmedForceOn,
                    )

                    when (action) {
                        AmbientBsdBlinkAction.NONE,
                        AmbientBsdBlinkAction.KEEP_BLINKING -> Unit

                        AmbientBsdBlinkAction.START_BLINKING -> {
                            restoreOnStop = true
                            _isBlinkingFlow.value = true
                            DclLogRecorder.log("AMBIENT_BSD_BLINK", "Starting BSD ambient blink")
                            val job = scope.launch {
                                try {
                                    runAmbientBsdBlinkLoop(
                                        stepIntervalMs = BLINK_STEP_INTERVAL_MS,
                                        maxRestoreRetries = MAX_RESTORE_RETRIES,
                                        restoreRetryDelayMs = RESTORE_RETRY_DELAY_MS,
                                        shouldRestoreOnStop = { restoreOnStop },
                                        isCanAvailable = { latestCanAvailable },
                                        onConfirmedForceOnChanged = { lastConfirmedForceOn = it },
                                        executeSetMode = { mode ->
                                            val res = UniversalCanRepository.execute(
                                                MbCanCommand.SetProperty(
                                                    MbCanKnownVehiclePropertyId.ATMO_LIGHT_BRIGHT,
                                                    mode,
                                                ),
                                            )
                                            if (!res.success) {
                                                DclLogRecorder.log(
                                                    "AMBIENT_BSD_BLINK",
                                                    "Failed setting ATMO_LIGHT_BRIGHT=$mode: ${res.message}",
                                                )
                                            }
                                            res.success
                                        },
                                    )
                                } catch (_: CancellationException) {
                                    // Normal stop / cancellation handled by finally inside runAmbientBsdBlinkLoop
                                } finally {
                                    _isBlinkingFlow.value = false
                                    DclLogRecorder.log("AMBIENT_BSD_BLINK", "Stopped BSD ambient blink")
                                }
                            }
                            blinkJob = job
                        }

                        AmbientBsdBlinkAction.STOP_AND_RESTORE_ON -> {
                            restoreOnStop = true
                            activeJob?.cancelAndJoin()
                            blinkJob = null
                            _isBlinkingFlow.value = false
                        }

                        AmbientBsdBlinkAction.STOP_WITHOUT_RESTORE -> {
                            restoreOnStop = false
                            activeJob?.cancelAndJoin()
                            blinkJob = null
                            _isBlinkingFlow.value = false
                        }
                    }
                }
        }
    }

    fun onManualModeSelected(mode: Int) {
        if (mode == AmbientLightDomain.MODE_OFF) {
            restoreOnStop = false
            blinkJob?.cancel()
            blinkJob = null
            _isBlinkingFlow.value = false
        }
    }
}
