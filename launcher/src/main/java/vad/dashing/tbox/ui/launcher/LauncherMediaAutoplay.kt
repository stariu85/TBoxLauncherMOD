package vad.dashing.tbox.ui.launcher

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.os.SystemClock
import android.util.Log
import com.mengbo.mbCan.defines.MBAudioProperty
import com.mengbo.mbCan.defines.MBAudioSource
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import vad.dashing.tbox.AppContextHolder
import vad.dashing.tbox.BLUETOOTH_MEDIA_PACKAGE
import vad.dashing.tbox.CanDataRepository
import vad.dashing.tbox.DclLogRecorder
import vad.dashing.tbox.DiagFileLog
import vad.dashing.tbox.HeadUnitCanMode
import vad.dashing.tbox.LauncherSafeMode
import vad.dashing.tbox.STOCK_RADIO_MEDIA_PACKAGE
import vad.dashing.tbox.SharedMediaControlService
import vad.dashing.tbox.TboxRepository
import vad.dashing.tbox.canonicalMediaPlayerPackage
import vad.dashing.tbox.mbcan.MbCanAvailability
import vad.dashing.tbox.mbcan.MbCanEngineFacade
import vad.dashing.tbox.mbcan.MbCanJobManager
import vad.dashing.tbox.mbcan.MbCanKnownAudioPropertyId
import vad.dashing.tbox.mbcan.MbCanKnownRadioCmdType
import vad.dashing.tbox.mbcan.MbCanRepository
import vad.dashing.tbox.mbcan.MbCanSignal
import vad.dashing.tbox.mbcan.UniversalCanRepository
import vad.dashing.tbox.normalizeMediaPlayerPackages
import java.util.concurrent.atomic.AtomicLong

private const val TAG = "MediaAutoplay"
private const val STARTUP_AUTOPLAY_SOURCE_ID = "launcher_startup_autoplay"
private const val STARTUP_AUTOPLAY_RPM_SOURCE_ID = "launcher_startup_autoplay_rpm"
internal const val STARTUP_AUTOPLAY_DELAY_MS = 3_000L
internal const val STARTUP_AUTOPLAY_ENGINE_RPM_THRESHOLD = 100f
private const val BLUETOOTH_CONNECT_WAIT_TIMEOUT_MS = 120_000L
private const val BLUETOOTH_CONNECT_POLL_INTERVAL_MS = 5_000L
private const val RADIO_MBCAN_RETRY_ATTEMPTS = 5
private const val RADIO_MBCAN_RETRY_DELAY_MS = 1_000L
private const val RADIO_SWITCH_STATION_ON_START_DELAY_MS = 250L
private const val AUTOPLAY_SOURCE_CLEANUP_DELAY_MS = 15_000L

// Car/AOSP Bluetooth profiles used by head units acting as sink/handsfree client.
private const val PROFILE_A2DP_SINK = 11
private const val PROFILE_HEADSET_CLIENT = 16

private val startupAutoplayExceptionHandler = CoroutineExceptionHandler { _, throwable ->
    Log.e(TAG, "Startup media autoplay failed: ${throwable.message}", throwable)
    DclLogRecorder.log("MEDIA_AUTOPLAY", "Startup autoplay error: ${throwable.message}")
}

private val startupAutoplayScope = CoroutineScope(
    SupervisorJob() + Dispatchers.Default + startupAutoplayExceptionHandler,
)

@Volatile
private var startupAutoplayJob: Job? = null

private val audioSourceOpGeneration = AtomicLong(0L)

internal fun isStartupAutoplayEligible(
    safeModeActive: Boolean,
    miniPlayerVisible: Boolean,
    autoplayEnabled: Boolean,
    headUnitCanMode: HeadUnitCanMode,
    mediaWidgetAutoplayEnabled: Boolean = false,
): Boolean {
    return !safeModeActive &&
        ((miniPlayerVisible && autoplayEnabled) || mediaWidgetAutoplayEnabled) &&
        headUnitCanMode == HeadUnitCanMode.Android9MbCan
}

internal fun resolveSelectedWidgetPlayerPackage(
    defaultMediaPackage: String?,
    selectedMediaPackages: Set<String>,
    fallbackDefault: String = LauncherAppConfigStore.DEFAULT_MEDIA_PACKAGE,
): String? {
    val normalizedDefault = defaultMediaPackage?.let(::canonicalMediaPlayerPackage)
    val normalizedSelected = normalizeMediaPlayerPackages(selectedMediaPackages)
    return when {
        normalizedDefault != null &&
            (normalizedSelected.isEmpty() || normalizedDefault in normalizedSelected) -> normalizedDefault
        normalizedSelected.isNotEmpty() -> normalizedSelected.first()
        else -> canonicalMediaPlayerPackage(fallbackDefault)
    }
}

internal fun resolveSelectedPlayerPackageForScope(
    context: Context,
    scope: MediaPlayerConfigScope,
): String? {
    return resolveSelectedWidgetPlayerPackage(
        defaultMediaPackage = LauncherAppConfigStore.defaultMediaPackage(context, scope),
        selectedMediaPackages = LauncherAppConfigStore.selectedMediaPackages(context, scope),
    )
}

internal data class StartupAutoplayPlan(
    val scope: MediaPlayerConfigScope,
    val targetPackage: String,
    val switchRadioStationOnStart: Boolean,
)

internal fun resolveStartupAutoplayPlan(
    headUnitCanMode: HeadUnitCanMode,
    adasAutoplayActive: Boolean,
    adasDefaultPackage: String?,
    adasSelectedPackages: Set<String>,
    adasSwitchStationOnStart: Boolean,
    widgetAutoplayActive: Boolean,
    widgetDefaultPackage: String?,
    widgetSelectedPackages: Set<String>,
    widgetSwitchStationOnStart: Boolean,
): StartupAutoplayPlan? {
    if (!adasAutoplayActive && !widgetAutoplayActive) return null
    val adasTarget = if (adasAutoplayActive) {
        resolveSelectedWidgetPlayerPackage(adasDefaultPackage, adasSelectedPackages)
    } else {
        null
    }
    val widgetTarget = if (widgetAutoplayActive) {
        resolveSelectedWidgetPlayerPackage(widgetDefaultPackage, widgetSelectedPackages)
    } else {
        null
    }
    return when {
        adasAutoplayActive && !adasTarget.isNullOrBlank() -> {
            val widgetTargetsSamePlayer = widgetAutoplayActive && widgetTarget == adasTarget
            StartupAutoplayPlan(
                scope = MediaPlayerConfigScope.ADAS,
                targetPackage = adasTarget,
                switchRadioStationOnStart = shouldSwitchRadioStationOnStartup(
                    headUnitCanMode = headUnitCanMode,
                    adasAutoplayActive = true,
                    adasSwitchStationOnStart = adasSwitchStationOnStart,
                    widgetAutoplayActive = widgetTargetsSamePlayer,
                    widgetSwitchStationOnStart = widgetSwitchStationOnStart,
                ),
            )
        }
        widgetAutoplayActive && !widgetTarget.isNullOrBlank() -> {
            StartupAutoplayPlan(
                scope = MediaPlayerConfigScope.DESKTOP_WIDGET,
                targetPackage = widgetTarget,
                switchRadioStationOnStart = shouldSwitchRadioStationOnStartup(
                    headUnitCanMode = headUnitCanMode,
                    adasAutoplayActive = false,
                    adasSwitchStationOnStart = false,
                    widgetAutoplayActive = true,
                    widgetSwitchStationOnStart = widgetSwitchStationOnStart,
                ),
            )
        }
        else -> null
    }
}

internal const val RADIO_SEEK_CMD_VALUE = 1

internal fun radioSeekCommand(forward: Boolean): Int =
    if (forward) MbCanKnownRadioCmdType.SEEK_UP else MbCanKnownRadioCmdType.SEEK_DOWN

internal fun radioPauseTargetAudioSource(): Int =
    MBAudioSource.eAUDIO_SOURCE_MEDIA.value

internal fun shouldSwitchRadioStationOnStart(
    switchStationOnStart: Boolean,
    headUnitCanMode: HeadUnitCanMode,
    mediaWidgetSwitchStationOnStart: Boolean = false,
): Boolean {
    return (switchStationOnStart || mediaWidgetSwitchStationOnStart) &&
        headUnitCanMode == HeadUnitCanMode.Android9MbCan
}

internal fun shouldSwitchRadioStationOnStartup(
    headUnitCanMode: HeadUnitCanMode,
    adasAutoplayActive: Boolean,
    adasSwitchStationOnStart: Boolean,
    widgetAutoplayActive: Boolean,
    widgetSwitchStationOnStart: Boolean,
): Boolean {
    return shouldSwitchRadioStationOnStart(
        switchStationOnStart = adasAutoplayActive && adasSwitchStationOnStart,
        headUnitCanMode = headUnitCanMode,
        mediaWidgetSwitchStationOnStart = widgetAutoplayActive && widgetSwitchStationOnStart,
    )
}

internal fun shouldAutoplayAfterEngineStartOnStartup(
    adasAutoplayActive: Boolean,
    adasAfterEngineStart: Boolean,
    widgetAutoplayActive: Boolean,
    widgetAfterEngineStart: Boolean,
): Boolean {
    return (adasAutoplayActive && adasAfterEngineStart) ||
        (widgetAutoplayActive && widgetAfterEngineStart)
}

internal enum class StartupAutoplayEngineGateAction {
    WAIT_INITIAL_RPM,
    WAIT_ENGINE_START,
    WAIT_STARTUP_DELAY,
    PLAY_NOW,
}

internal class StartupAutoplayEngineGate {
    private var initialRpmObserved: Boolean = false

    var startedWithEngineOff: Boolean = false
        private set

    fun evaluate(
        rpm: Float?,
        elapsedSinceReadyMs: Long,
        delayMs: Long = STARTUP_AUTOPLAY_DELAY_MS,
    ): StartupAutoplayEngineGateAction {
        val validRpm = rpm?.takeIf { it.isFinite() && it >= 0f }
        val engineRunning = validRpm != null && validRpm > STARTUP_AUTOPLAY_ENGINE_RPM_THRESHOLD

        if (!initialRpmObserved) {
            if (validRpm == null) return StartupAutoplayEngineGateAction.WAIT_INITIAL_RPM
            initialRpmObserved = true
            startedWithEngineOff = !engineRunning
        }

        return if (startedWithEngineOff) {
            if (engineRunning) {
                StartupAutoplayEngineGateAction.PLAY_NOW
            } else {
                StartupAutoplayEngineGateAction.WAIT_ENGINE_START
            }
        } else {
            if (elapsedSinceReadyMs >= delayMs) {
                StartupAutoplayEngineGateAction.PLAY_NOW
            } else {
                StartupAutoplayEngineGateAction.WAIT_STARTUP_DELAY
            }
        }
    }
}

private enum class StartupEngineWaitOutcome {
    PLAY_AFTER_ENGINE_START,
    PLAY_NOW_AFTER_LATE_RPM,
    WAIT_STARTUP_DELAY,
    CANCELLED,
}

internal fun seekMbCanRadioStation(forward: Boolean) {
    val cmdType = radioSeekCommand(forward)
    startupAutoplayScope.launch(LauncherCpuAffinity.canBusDispatcher) {
        val result = MbCanEngineFacade.canRadioSet(cmdType, RADIO_SEEK_CMD_VALUE)
        Log.i(TAG, "canRadioSet(cmdType=$cmdType, value=$RADIO_SEEK_CMD_VALUE) result=$result")
        DclLogRecorder.log(
            "MEDIA_RADIO",
            "seekMbCanRadioStation forward=$forward cmdType=$cmdType value=$RADIO_SEEK_CMD_VALUE result=$result",
        )
    }
}

internal fun switchMbCanAudioSourceToRadio(context: Context? = null) {
    startupAutoplayScope.launch {
        switchMbCanAudioSourceToRadioSuspending(maxAttempts = 2, context = context)
    }
}

internal fun pauseMbCanRadioAudioSource() {
    val targetSource = radioPauseTargetAudioSource()
    val opGeneration = audioSourceOpGeneration.incrementAndGet()
    startupAutoplayScope.launch {
        switchMbCanAudioSourceSuspending(
            targetSource = targetSource,
            sourceLabel = "MEDIA",
            maxAttempts = 2,
            opGeneration = opGeneration,
        )
    }
}

internal fun toggleMbCanRadioPlayback(
    currentlyPlaying: Boolean,
    context: Context? = null,
) {
    if (currentlyPlaying) {
        pauseMbCanRadioAudioSource()
    } else {
        switchMbCanAudioSourceToRadio(context = context)
    }
}

internal fun stopMbCanRadioIfPlaying(context: Context? = null) {
    val appCtx = context?.applicationContext ?: AppContextHolder.appContextOrNull ?: return
    if (LauncherAppConfigStore.headUnitCanMode(appCtx) != HeadUnitCanMode.Android9MbCan) return
    val opGeneration = audioSourceOpGeneration.incrementAndGet()
    startupAutoplayScope.launch(LauncherCpuAffinity.canBusDispatcher) {
        val radioSource = MBAudioSource.eAUDIO_SOURCE_RADIO.value
        val cachedSource = MbCanRepository.audioSourceState.value
        val liveOrCachedSource = if (cachedSource == radioSource) {
            cachedSource
        } else if (MbCanEngineFacade.availability is MbCanAvailability.Available) {
            MbCanEngineFacade.canGetAudioParam(MbCanKnownAudioPropertyId.SOURCE)
        } else {
            null
        }
        if (audioSourceOpGeneration.get() != opGeneration) return@launch
        if (liveOrCachedSource == radioSource) {
            Log.i(TAG, "Other player started -> stopping MbCAN radio audio stream")
            DclLogRecorder.log("MEDIA_RADIO", "Other player started -> stopping MbCAN radio stream")
            switchMbCanAudioSourceSuspending(
                targetSource = radioPauseTargetAudioSource(),
                sourceLabel = "MEDIA",
                maxAttempts = 2,
                opGeneration = opGeneration,
            )
        } else if (liveOrCachedSource != null && liveOrCachedSource != cachedSource) {
            MbCanRepository.notifyAudioSourceChanged(liveOrCachedSource)
        }
    }
}

internal suspend fun switchMbCanAudioSourceToRadioSuspending(
    maxAttempts: Int = RADIO_MBCAN_RETRY_ATTEMPTS,
    context: Context? = null,
    switchStationOverride: Boolean? = null,
): Boolean {
    val opGeneration = audioSourceOpGeneration.incrementAndGet()
    val switched = switchMbCanAudioSourceSuspending(
        targetSource = MBAudioSource.eAUDIO_SOURCE_RADIO.value,
        sourceLabel = "RADIO",
        maxAttempts = maxAttempts,
        opGeneration = opGeneration,
    )
    if (!switched || audioSourceOpGeneration.get() != opGeneration) return false

    val appCtx = context?.applicationContext ?: AppContextHolder.appContextOrNull
    val switchStation = switchStationOverride ?: (
        appCtx != null && shouldSwitchRadioStationOnStart(
            switchStationOnStart = LauncherAppConfigStore.mediaRadioSwitchStationOnStart(appCtx),
            headUnitCanMode = LauncherAppConfigStore.headUnitCanMode(appCtx),
            mediaWidgetSwitchStationOnStart =
                LauncherAppConfigStore.mediaWidgetRadioSwitchStationOnStart(appCtx),
        )
    )
    if (switchStation) {
        delay(RADIO_SWITCH_STATION_ON_START_DELAY_MS)
        withContext(LauncherCpuAffinity.canBusDispatcher) {
            if (audioSourceOpGeneration.get() != opGeneration ||
                MbCanRepository.audioSourceState.value != MBAudioSource.eAUDIO_SOURCE_RADIO.value
            ) {
                return@withContext
            }
            val cmdType = radioSeekCommand(forward = true)
            val result = MbCanEngineFacade.canRadioSet(cmdType, RADIO_SEEK_CMD_VALUE)
            Log.i(
                TAG,
                "Radio start station switch canRadioSet(cmdType=$cmdType, value=$RADIO_SEEK_CMD_VALUE) result=$result",
            )
            DclLogRecorder.log(
                "MEDIA_RADIO",
                "radioStartSwitchStation cmdType=$cmdType value=$RADIO_SEEK_CMD_VALUE result=$result",
            )
            DiagFileLog.i(
                "MediaAutoplay",
                "radioStartSwitchStation cmdType=$cmdType value=$RADIO_SEEK_CMD_VALUE result=$result",
            )
        }
    }
    return true
}

private suspend fun switchMbCanAudioSourceSuspending(
    targetSource: Int,
    sourceLabel: String,
    maxAttempts: Int,
    opGeneration: Long,
): Boolean {
    return withContext(LauncherCpuAffinity.canBusDispatcher) {
        val propId = MBAudioProperty.eAUDIO_PROPERTY_SOURCE.value
        repeat(maxAttempts.coerceAtLeast(1)) { attempt ->
            if (audioSourceOpGeneration.get() != opGeneration) {
                return@withContext false
            }
            val result = MbCanEngineFacade.canSetAudioParam(propId, targetSource)
            Log.i(TAG, "canSetAudioParam(SOURCE, $sourceLabel) attempt=${attempt + 1} result=$result")
            DclLogRecorder.log(
                "MEDIA_AUTOPLAY",
                "switchMbCanAudioSource($sourceLabel) attempt=${attempt + 1} result=$result",
            )
            DiagFileLog.i("MediaAutoplay", "switchAudioSource($sourceLabel) attempt=${attempt + 1} result=$result")
            if (result != null && result >= 0) {
                if (audioSourceOpGeneration.get() != opGeneration) {
                    return@withContext false
                }
                MbCanRepository.notifyAudioSourceChanged(targetSource)
                MbCanJobManager.requestBurst(MbCanSignal.AudioSource)
                return@withContext true
            }
            if (MbCanEngineFacade.availability is MbCanAvailability.Unavailable) {
                return@withContext false
            }
            if (attempt + 1 < maxAttempts) {
                delay(RADIO_MBCAN_RETRY_DELAY_MS)
            }
        }
        false
    }
}

@Suppress("MissingPermission")
internal fun isBluetoothPhoneConnected(context: Context): Boolean {
    if (SharedMediaControlService.playerStates.value[BLUETOOTH_MEDIA_PACKAGE]?.hasSession == true) {
        return true
    }
    return runCatching {
        val bluetoothManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val adapter = bluetoothManager?.adapter
            ?: @Suppress("DEPRECATION") BluetoothAdapter.getDefaultAdapter()
        if (adapter == null || !adapter.isEnabled) return false

        val profiles = intArrayOf(
            BluetoothProfile.A2DP,
            BluetoothProfile.HEADSET,
            PROFILE_A2DP_SINK,
            PROFILE_HEADSET_CLIENT,
        )
        for (profile in profiles) {
            val state = runCatching { adapter.getProfileConnectionState(profile) }.getOrNull()
            if (state == BluetoothProfile.STATE_CONNECTED) {
                return true
            }
        }

        val adapterConnState = runCatching {
            adapter.javaClass.getMethod("getConnectionState").invoke(adapter) as? Int
        }.getOrNull()
        adapterConnState == BluetoothAdapter.STATE_CONNECTED
    }.getOrDefault(false)
}

internal fun scheduleStartupMediaAutoplay(
    context: Context,
    launcherStartElapsedMs: Long,
) {
    val appContext = context.applicationContext
    val initiallyEligible = isStartupAutoplayEligible(
        safeModeActive = LauncherSafeMode.isActive,
        miniPlayerVisible = LauncherAppConfigStore.mediaMiniPlayerVisible(appContext),
        autoplayEnabled = LauncherAppConfigStore.mediaAutoPlayOnStart(appContext),
        headUnitCanMode = LauncherAppConfigStore.headUnitCanMode(appContext),
        mediaWidgetAutoplayEnabled = LauncherAppConfigStore.mediaWidgetAutoPlayOnStart(appContext),
    )
    if (!initiallyEligible) return
    if (!TboxRepository.tryConsumeMediaAutoPlayOnce()) return

    val readyElapsedMs = SystemClock.elapsedRealtime()
    startupAutoplayJob?.cancel()
    startupAutoplayJob = startupAutoplayScope.launch {
        val btWaitStartElapsedMs = if (shouldWaitForEngineStart(appContext)) {
            when (awaitEngineStartOrStartupDelay(appContext, readyElapsedMs)) {
                StartupEngineWaitOutcome.CANCELLED -> {
                    Log.i(TAG, "Startup autoplay cancelled while waiting for engine start")
                    return@launch
                }

                StartupEngineWaitOutcome.PLAY_AFTER_ENGINE_START -> {
                    Log.i(TAG, "Engine started (rpm > ${STARTUP_AUTOPLAY_ENGINE_RPM_THRESHOLD.toInt()}) -> starting media autoplay")
                    DclLogRecorder.log("MEDIA_AUTOPLAY", "Engine started -> executing startup autoplay")
                    SystemClock.elapsedRealtime()
                }

                StartupEngineWaitOutcome.PLAY_NOW_AFTER_LATE_RPM -> {
                    Log.i(TAG, "Engine already running (late RPM sample) -> starting media autoplay")
                    DclLogRecorder.log("MEDIA_AUTOPLAY", "Engine already running -> executing startup autoplay")
                    launcherStartElapsedMs
                }

                StartupEngineWaitOutcome.WAIT_STARTUP_DELAY -> {
                    val remainingMs = (readyElapsedMs + STARTUP_AUTOPLAY_DELAY_MS - SystemClock.elapsedRealtime())
                        .coerceAtLeast(0L)
                    if (remainingMs > 0L) {
                        Log.i(TAG, "Engine already running; waiting ${remainingMs}ms before media autoplay")
                        DclLogRecorder.log("MEDIA_AUTOPLAY", "Engine running; waiting ${remainingMs}ms before autoplay")
                        delay(remainingMs)
                    }
                    launcherStartElapsedMs
                }
            }
        } else {
            Log.i(TAG, "Launcher ready; waiting ${STARTUP_AUTOPLAY_DELAY_MS}ms before media autoplay")
            DclLogRecorder.log("MEDIA_AUTOPLAY", "Scheduled startup autoplay after ${STARTUP_AUTOPLAY_DELAY_MS}ms delay")
            delay(STARTUP_AUTOPLAY_DELAY_MS)
            launcherStartElapsedMs
        }

        if (!isCurrentlyEligible(appContext)) {
            Log.i(TAG, "Startup autoplay cancelled after delay: settings no longer eligible")
            return@launch
        }

        val adasAutoplayActive = LauncherAppConfigStore.mediaMiniPlayerVisible(appContext) &&
            LauncherAppConfigStore.mediaAutoPlayOnStart(appContext)
        val widgetAutoplayActive = LauncherAppConfigStore.mediaWidgetAutoPlayOnStart(appContext)
        val autoplayPlan = resolveStartupAutoplayPlan(
            headUnitCanMode = LauncherAppConfigStore.headUnitCanMode(appContext),
            adasAutoplayActive = adasAutoplayActive,
            adasDefaultPackage = LauncherAppConfigStore.defaultMediaPackage(
                appContext,
                MediaPlayerConfigScope.ADAS,
            ),
            adasSelectedPackages = LauncherAppConfigStore.selectedMediaPackages(
                appContext,
                MediaPlayerConfigScope.ADAS,
            ),
            adasSwitchStationOnStart =
                LauncherAppConfigStore.mediaRadioSwitchStationOnStart(appContext),
            widgetAutoplayActive = widgetAutoplayActive,
            widgetDefaultPackage = LauncherAppConfigStore.defaultMediaPackage(
                appContext,
                MediaPlayerConfigScope.DESKTOP_WIDGET,
            ),
            widgetSelectedPackages = LauncherAppConfigStore.selectedMediaPackages(
                appContext,
                MediaPlayerConfigScope.DESKTOP_WIDGET,
            ),
            widgetSwitchStationOnStart =
                LauncherAppConfigStore.mediaWidgetRadioSwitchStationOnStart(appContext),
        )
        if (autoplayPlan == null) {
            Log.w(TAG, "Startup autoplay skipped: no selected widget player")
            return@launch
        }

        val targetPackage = autoplayPlan.targetPackage
        val targetScope = autoplayPlan.scope
        Log.i(TAG, "Startup autoplay scope=$targetScope target=$targetPackage")
        DclLogRecorder.log(
            "MEDIA_AUTOPLAY",
            "Executing startup autoplay scope=$targetScope target=$targetPackage",
        )

        when (targetPackage) {
            STOCK_RADIO_MEDIA_PACKAGE -> {
                switchMbCanAudioSourceToRadioSuspending(
                    maxAttempts = RADIO_MBCAN_RETRY_ATTEMPTS,
                    context = appContext,
                    switchStationOverride = autoplayPlan.switchRadioStationOnStart,
                )
            }

            BLUETOOTH_MEDIA_PACKAGE -> {
                runBluetoothStartupAutoplay(
                    appContext = appContext,
                    launcherStartElapsedMs = btWaitStartElapsedMs,
                    targetScope = targetScope,
                )
            }

            else -> {
                val monitorPackages = (
                    LauncherAppConfigStore.selectedMediaPackages(appContext, targetScope) +
                        targetPackage
                    ).toSet()
                SharedMediaControlService.updateSourceSelection(
                    appContext,
                    STARTUP_AUTOPLAY_SOURCE_ID,
                    monitorPackages,
                )
                try {
                    SharedMediaControlService.play(
                        context = appContext,
                        selectedPackages = monitorPackages,
                        preferredPackage = targetPackage,
                    )
                    delay(AUTOPLAY_SOURCE_CLEANUP_DELAY_MS)
                } finally {
                    SharedMediaControlService.clearSourceSelection(STARTUP_AUTOPLAY_SOURCE_ID)
                }
            }
        }
    }
}

private suspend fun CoroutineScope.runBluetoothStartupAutoplay(
    appContext: Context,
    launcherStartElapsedMs: Long,
    targetScope: MediaPlayerConfigScope,
) {
    val monitorPackages = (
        LauncherAppConfigStore.selectedMediaPackages(appContext, targetScope) +
            BLUETOOTH_MEDIA_PACKAGE
        ).toSet()
    SharedMediaControlService.updateSourceSelection(
        appContext,
        STARTUP_AUTOPLAY_SOURCE_ID,
        monitorPackages,
    )
    try {
        val deadlineMs = launcherStartElapsedMs + BLUETOOTH_CONNECT_WAIT_TIMEOUT_MS
        var connected = isBluetoothPhoneConnected(appContext)
        while (!connected && isActive) {
            if (!isCurrentlyEligible(appContext) ||
                resolveSelectedPlayerPackageForScope(appContext, targetScope) != BLUETOOTH_MEDIA_PACKAGE
            ) {
                Log.i(TAG, "Bluetooth autoplay wait aborted: settings changed")
                return
            }
            val remainingMs = deadlineMs - SystemClock.elapsedRealtime()
            if (remainingMs <= 0L) {
                Log.i(TAG, "Bluetooth autoplay wait timed out after ${BLUETOOTH_CONNECT_WAIT_TIMEOUT_MS}ms")
                DclLogRecorder.log("MEDIA_AUTOPLAY", "Bluetooth connect wait timed out (120s)")
                return
            }
            delay(minOf(BLUETOOTH_CONNECT_POLL_INTERVAL_MS, remainingMs))
            connected = isBluetoothPhoneConnected(appContext)
        }
        if (!connected || !isActive) return
        if (!isCurrentlyEligible(appContext) ||
            resolveSelectedPlayerPackageForScope(appContext, targetScope) != BLUETOOTH_MEDIA_PACKAGE
        ) {
            return
        }

        Log.i(TAG, "Bluetooth phone connected -> starting Bluetooth playback")
        DclLogRecorder.log("MEDIA_AUTOPLAY", "Bluetooth phone connected -> starting playback")
        val updatedMonitorPackages = (
            LauncherAppConfigStore.selectedMediaPackages(appContext, targetScope) +
                BLUETOOTH_MEDIA_PACKAGE
            ).toSet()
        SharedMediaControlService.play(
            context = appContext,
            selectedPackages = updatedMonitorPackages,
            preferredPackage = BLUETOOTH_MEDIA_PACKAGE,
        )
        delay(AUTOPLAY_SOURCE_CLEANUP_DELAY_MS)
    } finally {
        SharedMediaControlService.clearSourceSelection(STARTUP_AUTOPLAY_SOURCE_ID)
    }
}

private suspend fun awaitEngineStartOrStartupDelay(
    appContext: Context,
    readyElapsedMs: Long,
): StartupEngineWaitOutcome {
    val gate = StartupAutoplayEngineGate()
    val initialRpm = CanDataRepository.engineRPM.value
        ?: UniversalCanRepository.engineRpmState.value
    when (gate.evaluate(initialRpm, elapsedSinceReadyMs = SystemClock.elapsedRealtime() - readyElapsedMs)) {
        StartupAutoplayEngineGateAction.WAIT_STARTUP_DELAY ->
            return StartupEngineWaitOutcome.WAIT_STARTUP_DELAY

        StartupAutoplayEngineGateAction.PLAY_NOW ->
            return StartupEngineWaitOutcome.PLAY_NOW_AFTER_LATE_RPM

        StartupAutoplayEngineGateAction.WAIT_INITIAL_RPM,
        StartupAutoplayEngineGateAction.WAIT_ENGINE_START,
        -> Unit
    }

    Log.i(TAG, "Waiting for engine start (rpm > ${STARTUP_AUTOPLAY_ENGINE_RPM_THRESHOLD.toInt()}) before media autoplay")
    DclLogRecorder.log("MEDIA_AUTOPLAY", "Waiting for engine start (initialRpm=$initialRpm) before autoplay")

    runCatching {
        UniversalCanRepository.setSourceSignals(
            STARTUP_AUTOPLAY_RPM_SOURCE_ID,
            setOf(MbCanSignal.EngineRpm),
        )
    }.onFailure { err ->
        Log.w(TAG, "setSourceSignals(EngineRpm) failed: ${err.message}", err)
    }

    return try {
        val configChangedFlow = merge(
            LauncherAppConfigStore.mediaMiniPlayerRevisionFlow,
            LauncherAppConfigStore.mediaAutoPlayOnStartRevisionFlow,
            LauncherAppConfigStore.mediaWidgetAutoPlayOnStartRevisionFlow,
            LauncherAppConfigStore.mediaAutoPlayAfterEngineStartRevisionFlow,
            LauncherAppConfigStore.mediaWidgetAutoPlayAfterEngineStartRevisionFlow,
        ).onStart { emit(0) }

        combine(
            CanDataRepository.engineRPM,
            UniversalCanRepository.engineRpmState,
            configChangedFlow,
        ) { repoRpm, universalRpm, _ ->
            if (!isCurrentlyEligible(appContext)) {
                return@combine StartupEngineWaitOutcome.CANCELLED
            }
            if (!shouldWaitForEngineStart(appContext)) {
                return@combine StartupEngineWaitOutcome.WAIT_STARTUP_DELAY
            }
            val rpm = repoRpm ?: universalRpm
            when (gate.evaluate(rpm, elapsedSinceReadyMs = SystemClock.elapsedRealtime() - readyElapsedMs)) {
                StartupAutoplayEngineGateAction.PLAY_NOW -> {
                    if (gate.startedWithEngineOff) {
                        StartupEngineWaitOutcome.PLAY_AFTER_ENGINE_START
                    } else {
                        StartupEngineWaitOutcome.PLAY_NOW_AFTER_LATE_RPM
                    }
                }

                StartupAutoplayEngineGateAction.WAIT_STARTUP_DELAY ->
                    StartupEngineWaitOutcome.WAIT_STARTUP_DELAY

                StartupAutoplayEngineGateAction.WAIT_INITIAL_RPM,
                StartupAutoplayEngineGateAction.WAIT_ENGINE_START,
                -> null
            }
        }
            .mapNotNull { it }
            .first()
    } finally {
        withContext(NonCancellable) {
            runCatching {
                UniversalCanRepository.setSourceSignals(STARTUP_AUTOPLAY_RPM_SOURCE_ID, emptySet())
            }.onFailure { err ->
                Log.w(TAG, "clear setSourceSignals(EngineRpm) failed: ${err.message}", err)
            }
        }
    }
}

private fun shouldWaitForEngineStart(appContext: Context): Boolean {
    val adasAutoplayActive = LauncherAppConfigStore.mediaMiniPlayerVisible(appContext) &&
        LauncherAppConfigStore.mediaAutoPlayOnStart(appContext)
    val widgetAutoplayActive = LauncherAppConfigStore.mediaWidgetAutoPlayOnStart(appContext)
    return shouldAutoplayAfterEngineStartOnStartup(
        adasAutoplayActive = adasAutoplayActive,
        adasAfterEngineStart = LauncherAppConfigStore.mediaAutoPlayAfterEngineStart(appContext),
        widgetAutoplayActive = widgetAutoplayActive,
        widgetAfterEngineStart = LauncherAppConfigStore.mediaWidgetAutoPlayAfterEngineStart(appContext),
    )
}

private fun isCurrentlyEligible(appContext: Context): Boolean {
    return isStartupAutoplayEligible(
        safeModeActive = LauncherSafeMode.isActive,
        miniPlayerVisible = LauncherAppConfigStore.mediaMiniPlayerVisible(appContext),
        autoplayEnabled = LauncherAppConfigStore.mediaAutoPlayOnStart(appContext),
        headUnitCanMode = LauncherAppConfigStore.headUnitCanMode(appContext),
        mediaWidgetAutoplayEnabled = LauncherAppConfigStore.mediaWidgetAutoPlayOnStart(appContext),
    )
}
