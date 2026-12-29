package vad.dashing.tbox.ui.launcher

import android.content.Context
import android.util.Log
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import vad.dashing.tbox.DclLogRecorder
import vad.dashing.tbox.camd.CamdCameraRepository
import vad.dashing.tbox.mbcan.MbCanKnownVehiclePropertyId
import vad.dashing.tbox.ui.sendSetMbCanProperty

internal const val CAMERA_REAR_FOG_OFF_VALUE = 1
internal const val CAMERA_REAR_FOG_ON_VALUE = 2

internal sealed class SavedBrightnessSnapshot {
    data object Auto : SavedBrightnessSnapshot()
    data class Manual(val level: Int) : SavedBrightnessSnapshot()
}

internal sealed class BrightScreenAction {
    data object None : BrightScreenAction()
    data class BoostToMax(val disableAuto: Boolean) : BrightScreenAction()
    data class Restore(val snapshot: SavedBrightnessSnapshot) : BrightScreenAction()
}

internal data class BrightScreenTransition(
    val brightness: BrightScreenAction = BrightScreenAction.None,
    val rearFogOn: Boolean? = null,
)

/**
 * Pure state machine for "Bright screen on cameras".
 *
 * - On the rising edge (`false -> true`), turns the rear fog light on and captures the current
 *   brightness mode/level once (when `canWriteBrightness` is true): auto-brightness takes
 *   precedence (`Auto`), otherwise a manual level below [HeadUnitBrightnessDomain.UI_MAX] is saved
 *   as `Manual(level)`. Already-active overlapping sessions do not overwrite the snapshot or
 *   re-send commands.
 * - On the falling edge (`true -> false`) or [resetForDisable], turns the rear fog light off and
 *   emits [BrightScreenAction.Restore] for the saved snapshot (if any), clearing it.
 */
internal class BrightScreenOnCameraStateMachine {
    private var activeSession: Boolean = false
    private var savedSnapshot: SavedBrightnessSnapshot? = null

    val isSessionActive: Boolean
        get() = activeSession

    val hasSavedSnapshot: Boolean
        get() = savedSnapshot != null

    fun onTriggerChanged(
        cameraActive: Boolean,
        canWriteBrightness: Boolean = true,
        readAutoBrightness: () -> Boolean?,
        readBrightnessLevel: () -> Int?,
    ): BrightScreenTransition {
        if (cameraActive) {
            if (activeSession) return BrightScreenTransition()
            activeSession = true
            val brightnessAction = if (!canWriteBrightness) {
                savedSnapshot = null
                BrightScreenAction.None
            } else {
                val auto = readAutoBrightness()
                if (auto == true) {
                    savedSnapshot = SavedBrightnessSnapshot.Auto
                    BrightScreenAction.BoostToMax(disableAuto = true)
                } else {
                    val level = readBrightnessLevel()
                    if (level != null && level < HeadUnitBrightnessDomain.UI_MAX) {
                        savedSnapshot = SavedBrightnessSnapshot.Manual(level)
                        BrightScreenAction.BoostToMax(disableAuto = false)
                    } else {
                        savedSnapshot = null
                        BrightScreenAction.None
                    }
                }
            }
            return BrightScreenTransition(
                brightness = brightnessAction,
                rearFogOn = true,
            )
        }
        if (!activeSession) return BrightScreenTransition()
        activeSession = false
        val snapshot = savedSnapshot
        savedSnapshot = null
        return BrightScreenTransition(
            brightness = if (snapshot != null) {
                BrightScreenAction.Restore(snapshot)
            } else {
                BrightScreenAction.None
            },
            rearFogOn = false,
        )
    }

    fun clearBrightnessSnapshotOnApplyFailure() {
        savedSnapshot = null
    }

    fun resetForDisable(): BrightScreenTransition {
        val wasActive = activeSession
        activeSession = false
        val snapshot = savedSnapshot
        savedSnapshot = null
        return BrightScreenTransition(
            brightness = if (snapshot != null) {
                BrightScreenAction.Restore(snapshot)
            } else {
                BrightScreenAction.None
            },
            rearFogOn = if (wasActive) false else null,
        )
    }
}

/**
 * Strictly event-driven runtime that temporarily raises launcher-managed head-unit brightness
 * ([HeadUnitBrightnessRepository]) to maximum and turns on the rear fog light
 * ([MbCanKnownVehiclePropertyId.REAR_FOG_LIGHT]) while stock 360 AVM
 * ([LauncherAvmRepository.isAvmActive]) or camd reverse cameras
 * ([CamdCameraRepository.isReverseCamerasOpen]) are active.
 *
 * When exiting cameras (or disabling the automation during an active session), restores the saved
 * brightness state and turns the rear fog light off.
 *
 * Turn-signal and steering-angle side cameras do not set [CamdCameraRepository.isReverseCamerasOpen]
 * and therefore do not affect brightness or rear fog light. All brightness writes use
 * `recordInProfile = false` so temporary camera brightness never overwrites the user's profile.
 */
internal object LauncherBrightScreenOnCameraAutomation {
    private const val TAG = "BrightScreenOnCamera"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val started = AtomicBoolean(false)
    private val lock = Any()
    private val stateMachine = BrightScreenOnCameraStateMachine()
    private var observerJob: Job? = null

    @Volatile
    private var enabled: Boolean = false

    fun start(context: Context) {
        if (!started.compareAndSet(false, true)) return
        val appCtx = context.applicationContext
        applyCurrentSettings(appCtx)

        scope.launch {
            LauncherAppConfigStore.automationsRevisionFlow.collect {
                applyCurrentSettings(appCtx)
            }
        }
    }

    private fun applyCurrentSettings(context: Context) {
        val nextEnabled = LauncherAppConfigStore.automationBrightScreenOnCameraEnabled(context)
        val shouldStart: Boolean
        val disableTransition: BrightScreenTransition?
        synchronized(lock) {
            val wasEnabled = enabled
            enabled = nextEnabled
            shouldStart = !wasEnabled && nextEnabled
            disableTransition = if (wasEnabled && !nextEnabled) {
                observerJob?.cancel()
                observerJob = null
                stateMachine.resetForDisable()
            } else {
                null
            }
        }

        if (shouldStart) {
            startObserver(context)
        } else if (disableTransition != null) {
            applyTransition(context, disableTransition)
        }
    }

    private fun startObserver(context: Context) {
        LauncherAvmRepository.startObserving(context)
        synchronized(lock) {
            if (!enabled) return
            observerJob?.cancel()
            observerJob = scope.launch {
                combine(
                    LauncherAvmRepository.isAvmActive,
                    CamdCameraRepository.isReverseCamerasOpen,
                ) { avmActive, camdReverseOpen ->
                    avmActive || camdReverseOpen
                }
                    .distinctUntilChanged()
                    .collect { cameraActive ->
                        runCatching { onCameraTriggerChanged(context, cameraActive) }
                            .onFailure { err ->
                                Log.w(TAG, "onCameraTriggerChanged failed: ${err.message}", err)
                            }
                    }
            }
        }
    }

    private fun onCameraTriggerChanged(context: Context, cameraActive: Boolean) {
        val canWriteBrightness = if (cameraActive) {
            HeadUnitBrightnessRepository.canWrite(context).also { canWrite ->
                if (!canWrite) {
                    Log.w(TAG, "Cannot write HU brightness (missing permission or service unavailable)")
                }
            }
        } else {
            true
        }
        val transition = synchronized(lock) {
            if (!enabled) return
            stateMachine.onTriggerChanged(
                cameraActive = cameraActive,
                canWriteBrightness = canWriteBrightness,
                readAutoBrightness = { HeadUnitBrightnessRepository.readAutoBrightness(context) },
                readBrightnessLevel = { HeadUnitBrightnessRepository.readBrightnessUiLevel(context) },
            )
        }

        applyTransition(context, transition)
    }

    private fun applyTransition(context: Context, transition: BrightScreenTransition) {
        when (val action = transition.brightness) {
            BrightScreenAction.None -> Unit
            is BrightScreenAction.BoostToMax -> boostBrightness(context, action.disableAuto)
            is BrightScreenAction.Restore -> restoreBrightness(context, action.snapshot)
        }
        transition.rearFogOn?.let { turnOn ->
            setRearFogLight(context, turnOn)
        }
    }

    private fun setRearFogLight(context: Context, turnOn: Boolean) {
        val rawValue = if (turnOn) CAMERA_REAR_FOG_ON_VALUE else CAMERA_REAR_FOG_OFF_VALUE
        sendSetMbCanProperty(
            context,
            MbCanKnownVehiclePropertyId.REAR_FOG_LIGHT,
            rawValue,
            recordForTraining = false,
        )
        Log.i(TAG, "camera rearFog -> ${if (turnOn) "ON" else "OFF"} (value=$rawValue)")
        DclLogRecorder.log(
            "AUTOMATION",
            "brightScreenOnCamera rearFog=${if (turnOn) "ON" else "OFF"} value=$rawValue",
        )
    }

    private fun boostBrightness(context: Context, disableAuto: Boolean) {
        val autoDisabled = if (disableAuto) {
            HeadUnitBrightnessRepository.writeAutoBrightness(
                context,
                enabled = false,
                recordInProfile = false,
            )
        } else {
            true
        }
        val levelWritten = if (autoDisabled) {
            HeadUnitBrightnessRepository.writeBrightnessUiLevel(
                context,
                HeadUnitBrightnessDomain.UI_MAX,
                recordInProfile = false,
            )
        } else {
            false
        }
        val nothingChanged = if (disableAuto) !autoDisabled else !levelWritten
        if (nothingChanged) {
            synchronized(lock) { stateMachine.clearBrightnessSnapshotOnApplyFailure() }
            Log.w(TAG, "Failed to apply max brightness on camera (disableAuto=$disableAuto)")
            return
        }
        Log.i(
            TAG,
            "camera ON -> boosted brightness to max (disabledAuto=$disableAuto levelWritten=$levelWritten)",
        )
        DclLogRecorder.log(
            "AUTOMATION",
            "brightScreenOnCamera ON disabledAuto=$disableAuto levelWritten=$levelWritten",
        )
    }

    private fun restoreBrightness(context: Context, snapshot: SavedBrightnessSnapshot) {
        if (!HeadUnitBrightnessRepository.canWrite(context)) {
            Log.w(TAG, "Cannot restore HU brightness ($snapshot): write unavailable")
            return
        }
        val success = when (snapshot) {
            SavedBrightnessSnapshot.Auto ->
                HeadUnitBrightnessRepository.writeAutoBrightness(
                    context,
                    enabled = true,
                    recordInProfile = false,
                )
            is SavedBrightnessSnapshot.Manual ->
                HeadUnitBrightnessRepository.writeBrightnessUiLevel(
                    context,
                    snapshot.level,
                    recordInProfile = false,
                )
        }
        Log.i(TAG, "camera OFF -> restore $snapshot success=$success")
        DclLogRecorder.log("AUTOMATION", "brightScreenOnCamera OFF restore=$snapshot success=$success")
    }
}
