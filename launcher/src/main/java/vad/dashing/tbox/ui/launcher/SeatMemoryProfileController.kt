package vad.dashing.tbox.ui.launcher

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import vad.dashing.tbox.DclLogRecorder
import vad.dashing.tbox.R
import vad.dashing.tbox.mbcan.MbCanCommand
import vad.dashing.tbox.mbcan.MbCanKnownVehiclePropertyId
import vad.dashing.tbox.mbcan.UniversalCanRepository
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Applies one stored driver mirror + seat memory slot through the same two stock
 * requests the ADAS profile buttons and memory preset selectors use.
 */
internal suspend fun applySeatMemoryProfile(slot: Int) {
    UniversalCanRepository.execute(
        MbCanCommand.SetProperty(MbCanKnownVehiclePropertyId.MIRROR_SET_DRIVER_MIRROR_LOCATION, slot),
        recordInProfile = false,
    )
    UniversalCanRepository.execute(
        MbCanCommand.SetProperty(MbCanKnownVehiclePropertyId.SEAT_POSITION_CALLOUTREQ, slot),
        recordInProfile = false,
    )
    delay(1000L)
    UniversalCanRepository.execute(
        MbCanCommand.SetProperty(MbCanKnownVehiclePropertyId.MIRROR_SET_DRIVER_MIRROR_LOCATION, 0),
        recordInProfile = false,
    )
    UniversalCanRepository.execute(
        MbCanCommand.SetProperty(MbCanKnownVehiclePropertyId.SEAT_POSITION_CALLOUTREQ, 0),
        recordInProfile = false,
    )
}

/** Outlives the composable so the release-to-0 requests and profile apply still run after a tab/panel closes. */
private val SeatMemoryProfileScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

/**
 * Pure policy helper: decides whether a profile switch request can proceed.
 */
internal fun canStartProfileSwitch(
    isSwitchInProgress: Boolean,
    isStoreBusy: Boolean,
): Boolean = !isSwitchInProgress && !isStoreBusy

/**
 * Process-wide coordinator for driver profile switching. Prevents rapid profile
 * switches while a previous profile's settings are still being saved or applied
 * (including launcher prefs, diffed CAN vehicle settings, and seat/mirror memory).
 */
internal object LauncherProfileSwitchCoordinator {
    private const val TAG = "LauncherProfiles"
    private const val BUSY_TOAST_THROTTLE_MS = 1_200L

    private val switchLock = AtomicBoolean(false)
    private val lastBusyToastMs = AtomicLong(0L)
    private val mainHandler = Handler(Looper.getMainLooper())

    private val _isSwitchingFlow = MutableStateFlow(false)
    val isSwitchingFlow: StateFlow<Boolean> = _isSwitchingFlow.asStateFlow()

    private val _switchingProfileIndexFlow = MutableStateFlow<Int?>(null)
    val switchingProfileIndexFlow: StateFlow<Int?> = _switchingProfileIndexFlow.asStateFlow()

    val isBusyFlow: StateFlow<Boolean> = combine(
        _isSwitchingFlow,
        LauncherProfileSettingsStore.isBusyFlow,
    ) { switching, storeBusy ->
        !canStartProfileSwitch(isSwitchInProgress = switching, isStoreBusy = storeBusy)
    }.stateIn(SeatMemoryProfileScope, SharingStarted.Eagerly, false)

    val isBusy: Boolean
        get() = !canStartProfileSwitch(
            isSwitchInProgress = _isSwitchingFlow.value,
            isStoreBusy = LauncherProfileSettingsStore.isBusy,
        )

    private fun showToastOnMain(context: Context, message: String) {
        val appCtx = context.applicationContext
        if (Looper.myLooper() == Looper.getMainLooper()) {
            Toast.makeText(appCtx, message, Toast.LENGTH_SHORT).show()
        } else {
            mainHandler.post {
                Toast.makeText(appCtx, message, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun showBusyToastThrottled(context: Context) {
        val now = runCatching { SystemClock.elapsedRealtime() }.getOrElse { System.currentTimeMillis() }
        val prev = lastBusyToastMs.get()
        if (now - prev >= BUSY_TOAST_THROTTLE_MS && lastBusyToastMs.compareAndSet(prev, now)) {
            showToastOnMain(context, context.getString(R.string.new_settings_profile_busy_toast))
        }
    }

    /**
     * Attempts to start switching to [profile]. Returns `false` immediately without
     * interrupting the current operation if another profile switch or save is in progress.
     */
    fun requestApplyProfile(
        context: Context,
        profile: LauncherProfile,
        displayName: String,
        onSlotChanged: ((Int?) -> Unit)? = null,
    ): Boolean {
        val appCtx = context.applicationContext
        if (!canStartProfileSwitch(isSwitchInProgress = switchLock.get(), isStoreBusy = LauncherProfileSettingsStore.isBusy) ||
            !switchLock.compareAndSet(false, true)
        ) {
            val msg = "Blocked rapid profile switch to index=${profile.index} name=\"$displayName\" " +
                "(switching=${switchLock.get()} storeBusy=${LauncherProfileSettingsStore.isBusy})"
            Log.w(TAG, msg)
            DclLogRecorder.log("PROFILES", msg)
            showBusyToastThrottled(appCtx)
            return false
        }
        if (LauncherProfileSettingsStore.isBusy) {
            switchLock.set(false)
            val msg = "Blocked profile switch to index=${profile.index}: store became busy"
            Log.w(TAG, msg)
            DclLogRecorder.log("PROFILES", msg)
            showBusyToastThrottled(appCtx)
            return false
        }

        val slot = profile.memorySlot.takeIf { it in 1..LAUNCHER_MEMORY_PRESET_COUNT }
        _isSwitchingFlow.value = true
        _switchingProfileIndexFlow.value = profile.index
        onSlotChanged?.invoke(slot)
        if (vad.dashing.tbox.assistant.AssistantTrainingRecorder.isRecording) {
            vad.dashing.tbox.assistant.AssistantTrainingRecorder.record(
                vad.dashing.tbox.assistant.LearnedAction.SwitchProfile(profile.index, displayName),
            )
        }

        val requestLog = "applyProfile start index=${profile.index} name=\"$displayName\" memorySlot=${profile.memorySlot}"
        Log.i(TAG, requestLog)
        DclLogRecorder.log("PROFILES", requestLog)
        showToastOnMain(appCtx, appCtx.getString(R.string.new_settings_profile_applied_toast, displayName))

        SeatMemoryProfileScope.launch {
            try {
                val failures = LauncherProfileSettingsStore.applySavedGroups(appCtx, profile.index)
                if (failures.isNotEmpty()) {
                    withContext(Dispatchers.Main.immediate) {
                        LauncherProfilesApplyWarningWindow.show(
                            context = appCtx,
                            profileName = displayName,
                            failures = failures,
                        )
                    }
                }
                if (slot != null) {
                    applySeatMemoryProfile(slot)
                }
            } finally {
                _switchingProfileIndexFlow.value = null
                _isSwitchingFlow.value = false
                switchLock.set(false)
                if (onSlotChanged != null) {
                    withContext(Dispatchers.Main.immediate) {
                        onSlotChanged(null)
                    }
                }
                val doneLog = "applyProfile finished index=${profile.index} name=\"$displayName\""
                Log.i(TAG, doneLog)
                DclLogRecorder.log("PROFILES", doneLog)
            }
        }
        return true
    }
}

/**
 * Shared recall state for the ADAS profile bar, the shade memory tiles and the
 * Car Settings → Seats tab. Keeps the requested slot highlighted while the requests
 * are running, then clears it after the tail delay.
 */
@Stable
internal class SeatMemoryProfileController(
    private val context: Context,
) {
    var activeSlot by mutableStateOf<Int?>(null)
        private set
    private var seatOnlyJob: Job? = null

    fun apply(slot: Int) {
        activeSlot = slot
        seatOnlyJob?.cancel()
        if (vad.dashing.tbox.assistant.AssistantTrainingRecorder.isRecording) {
            vad.dashing.tbox.assistant.AssistantTrainingRecorder.record(
                vad.dashing.tbox.assistant.LearnedAction.SeatMemory(slot),
            )
        }
        Toast.makeText(
            context,
            context.getString(R.string.top_shade_seat_memory_toast, slot),
            Toast.LENGTH_SHORT,
        ).show()
        seatOnlyJob = SeatMemoryProfileScope.launch {
            applySeatMemoryProfile(slot)
            delay(1500L)
            withContext(Dispatchers.Main.immediate) {
                if (activeSlot == slot) activeSlot = null
            }
        }
    }

    fun applyProfile(profile: LauncherProfile, displayName: String): Boolean {
        return LauncherProfileSwitchCoordinator.requestApplyProfile(
            context = context,
            profile = profile,
            displayName = displayName,
            onSlotChanged = { slot -> activeSlot = slot },
        )
    }
}

@Composable
internal fun rememberSeatMemoryProfileController(): SeatMemoryProfileController {
    val context = LocalContext.current
    return remember(context) {
        SeatMemoryProfileController(context.applicationContext)
    }
}
