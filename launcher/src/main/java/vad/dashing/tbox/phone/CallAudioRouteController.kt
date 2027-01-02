package vad.dashing.tbox.phone

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.util.Log
import com.mengbo.mbCan.defines.MBAudioSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import vad.dashing.tbox.DclLogRecorder
import vad.dashing.tbox.HeadUnitCanMode
import vad.dashing.tbox.mbcan.MbCanAvailability
import vad.dashing.tbox.mbcan.MbCanEngineFacade
import vad.dashing.tbox.mbcan.MbCanJobManager
import vad.dashing.tbox.mbcan.MbCanKnownAudioPropertyId
import vad.dashing.tbox.mbcan.MbCanRepository
import vad.dashing.tbox.mbcan.MbCanSignal
import vad.dashing.tbox.ui.launcher.LauncherAppConfigStore
import vad.dashing.tbox.ui.launcher.LauncherCpuAffinity
import kotlin.time.Duration.Companion.milliseconds

internal fun shouldSwitchMbCanToHandsfree(callState: PhoneCallState): Boolean =
    callState == PhoneCallState.DIALING ||
        callState == PhoneCallState.ACTIVE ||
        callState == PhoneCallState.HELD

internal fun shouldRestoreMbCanSource(
    callState: PhoneCallState,
    switchedToHandsfree: Boolean,
): Boolean =
    switchedToHandsfree && callState == PhoneCallState.IDLE

internal fun resolveCallStateWhenProxyCallsUnavailable(
    previousState: PhoneCallState,
    observerActive: Boolean,
    proxyLost: Boolean,
    hasCallExtra: Boolean,
    hfpConnected: Boolean,
): PhoneCallState = when {
    hasCallExtra -> previousState
    proxyLost && (observerActive || !hfpConnected) -> PhoneCallState.IDLE
    !hfpConnected && previousState != PhoneCallState.UNKNOWN -> PhoneCallState.IDLE
    previousState != PhoneCallState.UNKNOWN -> previousState
    else -> PhoneCallState.UNKNOWN
}

internal fun resolveDesiredExperimentalRouteActive(
    currentDesired: Boolean,
    callState: PhoneCallState,
    settingEnabled: Boolean,
): Boolean = when {
    !settingEnabled -> false
    shouldSwitchMbCanToHandsfree(callState) -> true
    callState == PhoneCallState.IDLE -> false
    else -> currentDesired
}

internal fun resolveMbCanSourceToSave(
    currentSavedSource: Int?,
    observedSource: Int?,
): Int? {
    if (currentSavedSource != null) return currentSavedSource
    val handsfree = MBAudioSource.eAUDIO_SOURCE_HANDSFREE.value
    return observedSource?.takeIf { it >= 0 && it != handsfree }
}

internal fun resolveCallAudioRestoreTarget(
    savedSource: Int?,
    liveSource: Int?,
): Int? {
    val handsfree = MBAudioSource.eAUDIO_SOURCE_HANDSFREE.value
    if (liveSource != null && liveSource >= 0 && liveSource != handsfree) {
        return null
    }
    if (savedSource != null && savedSource >= 0 && savedSource != handsfree) {
        return savedSource
    }
    return if (liveSource == handsfree) {
        MBAudioSource.eAUDIO_SOURCE_MEDIA.value
    } else {
        null
    }
}

/**
 * Coordinates head-unit audio routing during HFP calls when the stock dialer is disabled:
 * 1. Always switches A9 mbCAN `SOURCE` to `eAUDIO_SOURCE_HANDSFREE` for `DIALING`/`ACTIVE`/`HELD`
 *    and restores the previous source on `IDLE`.
 * 2. When `exp_call_audio_route_activation` is enabled, also requests transient voice call audio
 *    focus, switches `AudioManager.mode` to `MODE_IN_COMMUNICATION`, and activates HFP audio via
 *    `BluetoothHeadsetClient.connectAudio` / `wt.bluetooth.setAudioInHost(true)`.
 *
 * State transitions are serialized with mutexes so rapid call broadcasts can never tear down a
 * newly activated audio route or race between `HANDSFREE` and `RESTORE`.
 */
internal object CallAudioRouteController {
    private const val TAG = "CallAudioRoute"
    private const val MBCAN_RETRY_ATTEMPTS = 3
    private const val MBCAN_RETRY_DELAY_MS = 300L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mbCanMutex = Mutex()
    private val routeMutex = Mutex()

    @Volatile
    private var desiredMbCanHandsfree: Boolean? = null

    @Volatile
    private var savedMbCanSource: Int? = null

    @Volatile
    private var switchedToHandsfree: Boolean = false

    @Volatile
    private var desiredExperimentalRouteActive: Boolean = false

    @Volatile
    private var lastCallStateForLogs: PhoneCallState = PhoneCallState.UNKNOWN

    private var experimentalRouteActive: Boolean = false
    private var didConnectHfpAudio: Boolean = false
    private var savedAudioMode: Int? = null
    private var audioFocusRequest: AudioFocusRequest? = null

    fun onCallStateChanged(context: Context, state: PhoneCallState) {
        val appCtx = context.applicationContext
        lastCallStateForLogs = state
        handleMbCanAudioSource(appCtx, state)
        handleExperimentalCallAudioRoute(appCtx, state)
    }

    private fun handleMbCanAudioSource(context: Context, state: PhoneCallState) {
        if (LauncherAppConfigStore.headUnitCanMode(context) != HeadUnitCanMode.Android9MbCan) {
            return
        }
        val nextDesired = when {
            shouldSwitchMbCanToHandsfree(state) -> true
            shouldRestoreMbCanSource(state, switchedToHandsfree) -> false
            else -> return
        }
        desiredMbCanHandsfree = nextDesired
        scope.launch(LauncherCpuAffinity.canBusDispatcher) {
            mbCanMutex.withLock {
                val targetHandsfree = desiredMbCanHandsfree ?: return@withLock
                if (targetHandsfree) {
                    ensureMbCanHandsfreeLocked(lastCallStateForLogs)
                } else {
                    restoreMbCanSourceIfNeededLocked(lastCallStateForLogs)
                }
            }
        }
    }

    private suspend fun ensureMbCanHandsfreeLocked(state: PhoneCallState) {
        if (MbCanEngineFacade.availability !is MbCanAvailability.Available) {
            Log.w(TAG, "mbCAN unavailable during $state; skipping HANDSFREE switch")
            return
        }
        val handsfree = MBAudioSource.eAUDIO_SOURCE_HANDSFREE.value
        val liveSource = runCatching {
            MbCanEngineFacade.canGetAudioParam(MbCanKnownAudioPropertyId.SOURCE)
        }.getOrNull()
        val observedSource = liveSource?.takeIf { it >= 0 } ?: MbCanRepository.audioSourceState.value
        val nextSaved = resolveMbCanSourceToSave(savedMbCanSource, observedSource)
        if (nextSaved != null) {
            savedMbCanSource = nextSaved
        }
        if (liveSource == handsfree) {
            switchedToHandsfree = true
            return
        }

        val ok = setMbCanAudioSourceWithRetry(
            targetSource = handsfree,
            label = "HANDSFREE",
            expectedDesired = true,
        )
        if (ok) {
            switchedToHandsfree = true
            val readback = runCatching {
                MbCanEngineFacade.canGetAudioParam(MbCanKnownAudioPropertyId.SOURCE)
            }.getOrNull()
            DclLogRecorder.log("CALL_AUDIO", "mbCAN SOURCE after HANDSFREE set -> readback=$readback")
        }
    }

    private suspend fun restoreMbCanSourceIfNeededLocked(state: PhoneCallState) {
        if (!switchedToHandsfree) return
        val saved = savedMbCanSource
        if (MbCanEngineFacade.availability !is MbCanAvailability.Available) {
            Log.w(TAG, "mbCAN unavailable during $state; clearing saved audio source=$saved")
            savedMbCanSource = null
            switchedToHandsfree = false
            desiredMbCanHandsfree = null
            return
        }
        val liveSource = runCatching {
            MbCanEngineFacade.canGetAudioParam(MbCanKnownAudioPropertyId.SOURCE)
        }.getOrNull()?.takeIf { it >= 0 }
        val target = resolveCallAudioRestoreTarget(savedSource = saved, liveSource = liveSource)
        if (target == null) {
            Log.i(TAG, "Skip mbCAN source restore on $state (saved=$saved, live=$liveSource)")
            savedMbCanSource = null
            switchedToHandsfree = false
            desiredMbCanHandsfree = null
            return
        }
        val ok = setMbCanAudioSourceWithRetry(
            targetSource = target,
            label = "RESTORE($target)",
            expectedDesired = false,
        )
        if (ok) {
            Log.i(TAG, "Restored mbCAN audio source to $target on $state")
        }
        savedMbCanSource = null
        switchedToHandsfree = false
        desiredMbCanHandsfree = null
    }

    private suspend fun setMbCanAudioSourceWithRetry(
        targetSource: Int,
        label: String,
        expectedDesired: Boolean,
    ): Boolean {
        repeat(MBCAN_RETRY_ATTEMPTS) { attempt ->
            if (desiredMbCanHandsfree != expectedDesired) return false
            if (MbCanEngineFacade.availability is MbCanAvailability.Unavailable) return false
            val result = MbCanEngineFacade.canSetAudioParam(
                MbCanKnownAudioPropertyId.SOURCE,
                targetSource,
            )
            Log.i(
                TAG,
                "canSetAudioParam(SOURCE, $label=$targetSource) attempt=${attempt + 1} result=$result",
            )
            DclLogRecorder.log(
                "CALL_AUDIO",
                "canSetAudioParam(SOURCE, $label=$targetSource) attempt=${attempt + 1} result=$result",
            )
            if (result != null && result >= 0) {
                if (desiredMbCanHandsfree != expectedDesired) return false
                MbCanRepository.notifyAudioSourceChanged(targetSource)
                MbCanJobManager.requestBurst(MbCanSignal.AudioSource)
                return true
            }
            if (attempt + 1 < MBCAN_RETRY_ATTEMPTS) {
                delay(MBCAN_RETRY_DELAY_MS.milliseconds)
            }
        }
        return false
    }

    private fun handleExperimentalCallAudioRoute(context: Context, state: PhoneCallState) {
        val enabled = LauncherAppConfigStore.experimentalCallAudioRoute(context)
        val nextDesired = resolveDesiredExperimentalRouteActive(
            currentDesired = desiredExperimentalRouteActive,
            callState = state,
            settingEnabled = enabled,
        )
        if (nextDesired == desiredExperimentalRouteActive && nextDesired == experimentalRouteActive) {
            return
        }
        desiredExperimentalRouteActive = nextDesired
        scope.launch {
            routeMutex.withLock {
                val shouldBeActive = desiredExperimentalRouteActive
                if (shouldBeActive && !experimentalRouteActive) {
                    activateExperimentalRouteLocked(context, lastCallStateForLogs)
                } else if (!shouldBeActive && experimentalRouteActive) {
                    releaseExperimentalRouteLocked(context, lastCallStateForLogs)
                }
            }
        }
    }

    private fun activateExperimentalRouteLocked(context: Context, state: PhoneCallState) {
        experimentalRouteActive = true
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        if (am != null) {
            runCatching {
                val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build(),
                    )
                    .build()
                val focusRes = am.requestAudioFocus(request)
                audioFocusRequest = request
                Log.i(TAG, "Experimental call audio focus requested on $state: result=$focusRes")
                DclLogRecorder.log("CALL_AUDIO", "requestAudioFocus(VOICE_COMM) on $state -> $focusRes")
            }.onFailure { err ->
                Log.w(TAG, "requestAudioFocus failed: ${err.message}")
            }

            runCatching {
                val prevMode = am.mode
                if (prevMode != AudioManager.MODE_IN_CALL && prevMode != AudioManager.MODE_IN_COMMUNICATION) {
                    am.mode = AudioManager.MODE_IN_COMMUNICATION
                    savedAudioMode = prevMode
                    Log.i(TAG, "Experimental audio mode: $prevMode -> MODE_IN_COMMUNICATION")
                    DclLogRecorder.log("CALL_AUDIO", "audioMode: $prevMode -> MODE_IN_COMMUNICATION")
                }
            }.onFailure { err ->
                Log.w(TAG, "setMode(MODE_IN_COMMUNICATION) failed: ${err.message}")
            }
        }

        val hfpConnected = PhoneCallStateRepository.connectCallAudio(context)
        didConnectHfpAudio = hfpConnected
        PhoneCallStateRepository.refreshAudioFlags(context)
        DclLogRecorder.log(
            "CALL_AUDIO",
            "Experimental call route activated on $state (audioActivated=$hfpConnected)",
        )
    }

    private fun releaseExperimentalRouteLocked(context: Context, state: PhoneCallState) {
        experimentalRouteActive = false
        val prevMode = savedAudioMode
        savedAudioMode = null
        val focusReq = audioFocusRequest
        audioFocusRequest = null
        val disconnectHfp = didConnectHfpAudio
        didConnectHfpAudio = false

        if (disconnectHfp) {
            val disconnected = PhoneCallStateRepository.disconnectCallAudio()
            Log.i(TAG, "Experimental HFP audio disconnect on $state: ok=$disconnected")
            DclLogRecorder.log("CALL_AUDIO", "disconnectCallAudio on $state -> $disconnected")
        }

        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        if (am != null) {
            if (prevMode != null) {
                runCatching {
                    if (am.mode == AudioManager.MODE_IN_COMMUNICATION) {
                        am.mode = prevMode
                        Log.i(TAG, "Experimental audio mode restored to $prevMode on $state")
                        DclLogRecorder.log("CALL_AUDIO", "audioMode restored -> $prevMode")
                    }
                }.onFailure { err ->
                    Log.w(TAG, "restore audio mode failed: ${err.message}")
                }
            }
            if (focusReq != null) {
                runCatching {
                    am.abandonAudioFocusRequest(focusReq)
                    Log.i(TAG, "Experimental call audio focus abandoned on $state")
                    DclLogRecorder.log("CALL_AUDIO", "abandonAudioFocus on $state")
                }.onFailure { err ->
                    Log.w(TAG, "abandonAudioFocusRequest failed: ${err.message}")
                }
            }
        }
    }
}
