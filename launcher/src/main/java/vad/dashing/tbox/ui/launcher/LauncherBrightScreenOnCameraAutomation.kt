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

internal sealed class SavedBrightnessSnapshot {
    data object Auto : SavedBrightnessSnapshot()
    data class Manual(val level: Int) : SavedBrightnessSnapshot()
}

internal sealed class BrightScreenAction {
    data object None : BrightScreenAction()
    data class BoostToMax(val disableAuto: Boolean) : BrightScreenAction()
    data class Restore(val snapshot: SavedBrightnessSnapshot) : BrightScreenAction()
}

/**
 * Pure state machine for "Bright screen on cameras".
 *
 * - On the rising edge (`false -> true`), captures the current brightness mode/level once:
 *   auto-brightness takes precedence (`Auto`), otherwise a manual level below [HeadUnitBrightnessDomain.UI_MAX]
 *   is saved as `Manual(level)`. Already-active overlapping sessions do not overwrite the snapshot.
 * - On the falling edge (`true -> false`) or [resetForDisable], emits [BrightScreenAction.Restore]
 *   for the saved snapshot (if any) and clears it.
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
        readAutoBrightness: () -> Boolean?,
        readBrightnessLevel: () -> Int?,
    ): BrightScreenAction {
        if (cameraActive) {
            if (activeSession) return BrightScreenAction.None
            activeSession = true
            val auto = readAutoBrightness()
            if (auto == true) {
                savedSnapshot = SavedBrightnessSnapshot.Auto
                return BrightScreenAction.BoostToMax(disableAuto = true)
            }
            val level = readBrightnessLevel()
            if (level != null && level < HeadUnitBrightnessDomain.UI_MAX) {
                savedSnapshot = SavedBrightnessSnapshot.Manual(level)
                return BrightScreenAction.BoostToMax(disableAuto = false)
            }
            savedSnapshot = null
            return BrightScreenAction.None
        }
        if (!activeSession) return BrightScreenAction.None
        activeSession = false
        val snapshot = savedSnapshot
        savedSnapshot = null
        return if (snapshot != null) {
            BrightScreenAction.Restore(snapshot)
        } else {
            BrightScreenAction.None
        }
    }

    fun clearSnapshotOnApplyFailure() {
        activeSession = false
        savedSnapshot = null
    }

    fun resetForDisable(): BrightScreenAction {
        activeSession = false
        val snapshot = savedSnapshot
        savedSnapshot = null
        return if (snapshot != null) {
            BrightScreenAction.Restore(snapshot)
        } else {
            BrightScreenAction.None
        }
    }
}

/**
 * Strictly event-driven runtime that temporarily raises launcher-managed head-unit brightness
 * ([HeadUnitBrightnessRepository]) to maximum while stock 360 AVM ([LauncherAvmRepository.isAvmActive])
 * or camd reverse cameras ([CamdCameraRepository.isReverseCamerasOpen]) are active.
 *
 * Turn-signal and steering-angle side cameras do not set [CamdCameraRepository.isReverseCamerasOpen]
 * and therefore do not affect brightness. All writes use `recordInProfile = false` so temporary
 * camera brightness never overwrites the user's vehicle profile.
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
        val disableAction: BrightScreenAction
        synchronized(lock) {
            val wasEnabled = enabled
            enabled = nextEnabled
            shouldStart = !wasEnabled && nextEnabled
            disableAction = if (wasEnabled && !nextEnabled) {
                observerJob?.cancel()
                observerJob = null
                stateMachine.resetForDisable()
            } else {
                BrightScreenAction.None
            }
        }

        if (shouldStart) {
            startObserver(context)
        } else if (disableAction is BrightScreenAction.Restore) {
            restoreBrightness(context, disableAction.snapshot)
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
        val action = synchronized(lock) {
            if (!enabled) return
            if (cameraActive && !HeadUnitBrightnessRepository.canWrite(context)) {
                Log.w(TAG, "Cannot write HU brightness (missing permission or service unavailable)")
                return
            }
            stateMachine.onTriggerChanged(
                cameraActive = cameraActive,
                readAutoBrightness = { HeadUnitBrightnessRepository.readAutoBrightness(context) },
                readBrightnessLevel = { HeadUnitBrightnessRepository.readBrightnessUiLevel(context) },
            )
        }

        when (action) {
            BrightScreenAction.None -> Unit
            is BrightScreenAction.BoostToMax -> boostBrightness(context, action.disableAuto)
            is BrightScreenAction.Restore -> restoreBrightness(context, action.snapshot)
        }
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
            synchronized(lock) { stateMachine.clearSnapshotOnApplyFailure() }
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
