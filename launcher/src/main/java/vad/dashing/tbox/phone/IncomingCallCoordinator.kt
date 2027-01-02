package vad.dashing.tbox.phone

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import vad.dashing.tbox.DclLogRecorder
import vad.dashing.tbox.assistant.AssistantOrchestrator
import vad.dashing.tbox.ui.launcher.LauncherDialerOverlayWindow
import vad.dashing.tbox.ui.launcher.LauncherPhonePresetStore
import java.util.concurrent.atomic.AtomicBoolean

internal enum class IncomingCallAnnounceAction {
    IGNORE,
    DEFER_EMPTY,
    ANNOUNCE_NOW,
}

internal class IncomingCallAnnounceTracker {
    private var activeCallDigits: String? = null
    private var announced: Boolean = false

    val hasAnnounced: Boolean
        get() = announced

    fun onIncoming(rawNumber: String): IncomingCallAnnounceAction {
        val digits = CallerIdResolver.normalizeDigits(rawNumber)
        if (announced) {
            val currentDigits = activeCallDigits.orEmpty()
            if (currentDigits.isEmpty()) {
                if (digits.isNotEmpty()) {
                    activeCallDigits = digits
                }
                return IncomingCallAnnounceAction.IGNORE
            }
            if (digits.isEmpty() || CallerIdResolver.phoneNumbersMatch(currentDigits, digits)) {
                return IncomingCallAnnounceAction.IGNORE
            }
            activeCallDigits = digits
            return IncomingCallAnnounceAction.ANNOUNCE_NOW
        }

        if (digits.isEmpty()) {
            activeCallDigits = ""
            return IncomingCallAnnounceAction.DEFER_EMPTY
        }
        activeCallDigits = digits
        announced = true
        return IncomingCallAnnounceAction.ANNOUNCE_NOW
    }

    fun markDeferredAnnounced(): Boolean {
        if (announced || activeCallDigits == null) return false
        announced = true
        return true
    }

    fun reset() {
        activeCallDigits = null
        announced = false
    }
}

internal object IncomingCallCoordinator {
    private const val TAG = "IncomingCallCoord"
    private const val EMPTY_NUMBER_DEFER_MS = 400L
    private const val IDLE_CANCEL_DEBOUNCE_MS = 600L

    private val started = AtomicBoolean(false)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val announceTracker = IncomingCallAnnounceTracker()

    private var pendingAnnounceJob: Job? = null
    private var pendingCancelJob: Job? = null
    private var latestIncomingCallerName: String? = null

    @Volatile
    private var lastCallState: PhoneCallState = PhoneCallState.UNKNOWN

    fun start(context: Context) {
        val appContext = context.applicationContext
        if (!started.compareAndSet(false, true)) return

        scope.launch {
            combine(
                PhoneCallStateRepository.snapshot,
                LauncherDialerOverlayWindow.isShowingFlow,
                PhoneBookStore.snapshotFlow,
                LauncherPhonePresetStore.revisionFlow,
            ) { callSnapshot, dialerShowing, phoneBookSnapshot, _ ->
                Triple(callSnapshot, dialerShowing, phoneBookSnapshot)
            }.collect { (callSnapshot, dialerShowing, phoneBookSnapshot) ->
                handleStateUpdate(
                    context = appContext,
                    callSnapshot = callSnapshot,
                    dialerShowing = dialerShowing,
                    contacts = phoneBookSnapshot?.contacts.orEmpty(),
                )
            }
        }
        Log.i(TAG, "IncomingCallCoordinator started")
    }

    private suspend fun handleStateUpdate(
        context: Context,
        callSnapshot: PhoneCallSnapshot,
        dialerShowing: Boolean,
        contacts: List<PhoneBookContact>,
    ) {
        val state = callSnapshot.callState
        CallAudioRouteController.onCallStateChanged(context, state)
        val isCallActiveOrRinging = (state == PhoneCallState.INCOMING ||
            state == PhoneCallState.ACTIVE ||
            state == PhoneCallState.DIALING ||
            state == PhoneCallState.HELD)

        if (!isCallActiveOrRinging) {
            pendingAnnounceJob?.cancel()
            pendingAnnounceJob = null
            latestIncomingCallerName = null
            if (announceTracker.hasAnnounced || lastCallState == PhoneCallState.INCOMING) {
                if (pendingCancelJob?.isActive != true) {
                    pendingCancelJob = scope.launch {
                        delay(IDLE_CANCEL_DEBOUNCE_MS)
                        pendingCancelJob = null
                        cancelAnnouncementAndReset()
                    }
                }
            } else {
                pendingCancelJob?.cancel()
                pendingCancelJob = null
                announceTracker.reset()
            }
            lastCallState = state
            IncomingCallOverlayWindow.hide()
            return
        }

        pendingCancelJob?.cancel()
        pendingCancelJob = null

        val resolvedContacts = contacts.ifEmpty {
            withContext(Dispatchers.IO) {
                PhoneBookStore.ensureLoaded(context)?.contacts.orEmpty()
            }
        }
        val presets = withContext(Dispatchers.IO) {
            LauncherPhonePresetStore.loadPresets(context)
        }
        val (callerName, _, _) = CallerIdResolver.resolveCaller(
            rawNumber = callSnapshot.number,
            presets = presets,
            contacts = resolvedContacts,
        )

        IncomingCallOverlayWindow.updateCallState(
            snapshot = callSnapshot,
            callerName = callerName,
        )

        if (dialerShowing) {
            IncomingCallOverlayWindow.hide()
        } else {
            IncomingCallOverlayWindow.show(context)
        }

        if (state == PhoneCallState.INCOMING) {
            latestIncomingCallerName = callerName
            when (announceTracker.onIncoming(callSnapshot.number)) {
                IncomingCallAnnounceAction.ANNOUNCE_NOW -> {
                    pendingAnnounceJob?.cancel()
                    pendingAnnounceJob = null
                    startAnnouncement(context, callerName)
                }
                IncomingCallAnnounceAction.DEFER_EMPTY -> {
                    if (pendingAnnounceJob?.isActive != true) {
                        pendingAnnounceJob = scope.launch {
                            delay(EMPTY_NUMBER_DEFER_MS)
                            pendingAnnounceJob = null
                            if (announceTracker.markDeferredAnnounced()) {
                                startAnnouncement(context, latestIncomingCallerName)
                            }
                        }
                    }
                }
                IncomingCallAnnounceAction.IGNORE -> Unit
            }
        } else {
            pendingAnnounceJob?.cancel()
            pendingAnnounceJob = null
            latestIncomingCallerName = null
            if (lastCallState == PhoneCallState.INCOMING || announceTracker.hasAnnounced) {
                cancelAnnouncementAndReset()
            }
            if (state == PhoneCallState.ACTIVE && lastCallState != PhoneCallState.ACTIVE) {
                scope.launch(Dispatchers.IO) {
                    PhoneCallStateRepository.refreshAudioFlags(context)
                }
            }
        }

        lastCallState = state
    }

    private fun startAnnouncement(context: Context, callerName: String?) {
        AssistantOrchestrator.announceIncomingCallAndListen(
            context = context,
            callerName = callerName,
            onAnswer = {
                scope.launch(Dispatchers.IO) {
                    val res = PhoneCallStateRepository.answerCall(context)
                    DclLogRecorder.log(
                        "Assistant",
                        "Incoming call voice answer result: ${res::class.java.simpleName}" +
                            if (res is PhoneCallControlResult.Failure) " (${res.message})" else "",
                    )
                }
            },
            onDecline = {
                scope.launch(Dispatchers.IO) {
                    val res = PhoneCallStateRepository.rejectCall(context)
                    DclLogRecorder.log(
                        "Assistant",
                        "Incoming call voice decline result: ${res::class.java.simpleName}" +
                            if (res is PhoneCallControlResult.Failure) " (${res.message})" else "",
                    )
                }
            },
        ) { status ->
            IncomingCallOverlayWindow.updateAssistantStatus(status)
        }
    }

    private fun cancelAnnouncementAndReset() {
        announceTracker.reset()
        AssistantOrchestrator.cancelIncomingCallAnnouncement()
        IncomingCallOverlayWindow.updateAssistantStatus(null)
    }
}
