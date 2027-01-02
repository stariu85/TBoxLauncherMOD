package vad.dashing.tbox

import android.app.ActivityOptions
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ComponentName
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import android.util.Log
import android.view.Display
import androidx.core.app.NotificationCompat
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.mengbo.mbCan.defines.MBAudioSource
import vad.dashing.tbox.assistant.AssistantConfig
import vad.dashing.tbox.assistant.AssistantOrchestrator
import vad.dashing.tbox.assistant.AssistantWheelButtonMode
import vad.dashing.tbox.mbcan.CcsRememberedSetpoint
import vad.dashing.tbox.mbcan.MbCanAvailability
import vad.dashing.tbox.mbcan.MbCanCommand
import vad.dashing.tbox.mbcan.MbCanDiagnostics
import vad.dashing.tbox.mbcan.MbCanEngineFacade
import vad.dashing.tbox.mbcan.MbCanKnownAudioPropertyId
import vad.dashing.tbox.mbcan.MbCanRepository
import vad.dashing.tbox.mbcan.UniversalCanRepository
import vad.dashing.tbox.phone.PhoneCallControlResult
import vad.dashing.tbox.phone.PhoneCallState
import vad.dashing.tbox.phone.PhoneCallStateRepository
import vad.dashing.tbox.tbm.TbmRepositoryProvider
import vad.dashing.tbox.ui.launcher.HOME_PAGE_COUNT
import vad.dashing.tbox.ui.launcher.LauncherAppConfigStore
import vad.dashing.tbox.ui.launcher.LauncherCpuAffinity
import vad.dashing.tbox.ui.launcher.LauncherEmbeddedBoundsState
import vad.dashing.tbox.ui.launcher.LauncherOemDelegate
import vad.dashing.tbox.ui.launcher.LauncherOemFullscreenPolicy
import vad.dashing.tbox.ui.launcher.YandexNavRepository
import vad.dashing.tbox.ui.launcher.isFreeformEnabled
import vad.dashing.tbox.ui.launcher.seekMbCanRadioStation
import vad.dashing.tbox.ui.launcher.tryLaunchIntentInBounds

/**
 * Thin foreground service for the standalone launcher.
 * Handles app launch (freeform/embedded), mbCAN, and TBox UDP via tbox-proxy.
 */
class BackgroundService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var tboxLink: TboxLinkManager? = null
    @Volatile
    private var canBoundByService: Boolean = false
    private val lastLeftWheelPressElapsedMs = AtomicLong(-1L)
    private val lastRightWheelBtnElapsedMs = AtomicLong(-1L)
    private val rightWheelPressDownElapsedMs = AtomicLong(-1L)
    private val rightWheelLongPressLock = Any()
    private var rightWheelLongPressJob: Job? = null
    private val lastIncomingCallWheelElapsedMs = AtomicLong(-1L)
    private val incomingCallWheelPressDownElapsedMs = AtomicLong(-1L)
    private val incomingCallWheelLongPressLock = Any()
    private var incomingCallWheelLongPressJob: Job? = null
    private val lastRightWheelJoySeekElapsedMs = AtomicLong(-1L)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        vad.dashing.tbox.ui.launcher.LauncherHistoryTracker.clearHistory(applicationContext)
        vad.dashing.tbox.ui.launcher.LauncherAccessibilityHelper.ensureNavBackServiceEnabled(applicationContext)
        startAsForeground()
        DclLogRecorder.log("BACKGROUND_SERVICE", "BackgroundService onCreate: startAsForeground done")
        YandexNavRepository.start(applicationContext)
        PhoneCallStateRepository.start(applicationContext)
        vad.dashing.tbox.phone.IncomingCallCoordinator.start(applicationContext)
        vad.dashing.tbox.assistant.AssistantSystemAlertsCoordinator.start(applicationContext)
        scope.launch(Dispatchers.IO) {
            MbCanEngineFacade.ensureInitialized()
            MbCanEngineFacade.setTurnLightCallback { left, right ->
                vad.dashing.tbox.camd.CamdCameraRepository.onTurnLightSignal(applicationContext, left, right)
            }
            MbCanEngineFacade.setHardKeyCallback { keyCode, keyAction, _ ->
                onHardKeyEvent(keyCode, keyAction)
            }
        }
        vad.dashing.tbox.camd.CamdCameraRepository.startSideCamerasMonitor(applicationContext)
        vad.dashing.tbox.ui.launcher.LauncherAmbientDriveModeController.start(applicationContext)
        scope.launch {
            UniversalCanRepository.syncModeFromAppConfig(applicationContext)
            DclLogRecorder.log("BACKGROUND_SERVICE", "Triggering UniversalCanRepository.bind")
            UniversalCanRepository.bind(UniversalCanRepository.appScope)
            canBoundByService = true
        }
        scope.launch {
            val tbmRepo = TbmRepositoryProvider.get(applicationContext)
            tbmRepo.startHealthMonitoring()
            DclLogRecorder.log("BACKGROUND_SERVICE", "TbmRepository health monitoring started")
        }
        tboxLink = TboxLinkManager(applicationContext).also { it.start() }
        DclLogRecorder.log("BACKGROUND_SERVICE", "TboxLinkManager started")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null) return START_STICKY
        when (intent.action) {
            ACTION_START -> Unit
            ACTION_STOP -> {
                stopSelf()
            }
            ACTION_LAUNCH_APP -> {
                val pkg = intent.getStringExtra(EXTRA_LAUNCH_PACKAGE).orEmpty()
                val component = intent.getStringExtra(EXTRA_LAUNCH_COMPONENT)
                    ?.let { ComponentName.unflattenFromString(it) }
                val preferEmbedded = intent.getBooleanExtra(EXTRA_LAUNCH_EMBEDDED, true)
                val forceFullscreen = intent.getBooleanExtra(EXTRA_LAUNCH_FULLSCREEN, false)
                launchExternalAppFromService(pkg, component, preferEmbedded, forceFullscreen)
            }
            ACTION_MBCAN_COMMAND -> {
                scope.launch {
                    val commandType = intent.getStringExtra(EXTRA_MBCAN_COMMAND_TYPE).orEmpty()
                    val propertyId = intent.getIntExtra(EXTRA_MBCAN_PROPERTY_ID, Int.MIN_VALUE)
                    val propertyValue = intent.getIntExtra(EXTRA_MBCAN_VALUE, 0)
                    when (commandType) {
                        MBCAN_COMMAND_TOGGLE_PROPERTY -> {
                            if (propertyId != Int.MIN_VALUE) {
                                UniversalCanRepository.execute(MbCanCommand.ToggleProperty(propertyId))
                            }
                        }
                        MBCAN_COMMAND_SET_PROPERTY -> {
                            if (propertyId != Int.MIN_VALUE) {
                                UniversalCanRepository.execute(
                                    MbCanCommand.SetProperty(propertyId, propertyValue),
                                )
                            }
                        }
                        MBCAN_COMMAND_SET_DRIVER_WINDOW -> {
                            MbCanEngineFacade.setDriverWindowPosition(propertyValue)
                        }
                        MBCAN_COMMAND_SET_WINDOW -> {
                            MbCanEngineFacade.setWindowPosition(
                                windowIndex = propertyId,
                                positionPercent = propertyValue,
                            )
                        }
                        else -> MbCanDiagnostics.log("WARN", "unknown command type=$commandType")
                    }
                }
            }
            ACTION_TBOX_REBOOT,
            ACTION_TRIP_FINISH_AND_START,
            ACTION_TOGGLE_HIDE_OTHER_FLOATING_PANELS,
            ACTION_TOGGLE_FLOATING_PANELS_ENABLED,
            -> {
                Log.d(TAG, "Ignored TBox-only action=${intent.action}")
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        cancelRightWheelLongPressTimer()
        cancelIncomingCallWheelLongPressTimer()
        MbCanEngineFacade.setTurnLightCallback(null)
        MbCanEngineFacade.setHardKeyCallback(null)
        runCatching {
            val tbmRepo = TbmRepositoryProvider.get(applicationContext)
            tbmRepo.stopPolling()
            tbmRepo.stopHealthMonitoring()
        }
        if (canBoundByService) {
            canBoundByService = false
            UniversalCanRepository.appScope.launch {
                runCatching { UniversalCanRepository.unbind() }
            }
        }
        tboxLink?.stop()
        tboxLink = null
        scope.cancel()
        super.onDestroy()
    }

    private fun startAsForeground() {
        val channelId = "launcher_service"
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(
                NotificationChannel(
                    channelId,
                    getString(R.string.launcher_standalone_app_name),
                    NotificationManager.IMPORTANCE_LOW,
                ),
            )
        }
        val pending = PendingIntent.getActivity(
            this,
            0,
            Intent(this, LauncherHomeActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val notification: Notification = NotificationCompat.Builder(this, channelId)
            .setContentTitle(getString(R.string.launcher_standalone_app_name))
            .setContentText(getString(R.string.launcher_standalone_service_running))
            .setSmallIcon(R.drawable.ic_notification)
            .setContentIntent(pending)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE,
            )
        } else {
            @Suppress("DEPRECATION")
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun tryLaunchEmbedded(
        packageName: String,
        component: ComponentName?,
    ): Boolean {
        val bounds = LauncherEmbeddedBoundsState.embeddedBounds() ?: return false
        if (!isFreeformEnabled(this)) return false
        val launch = buildLaunchIntent(packageName, component) ?: return false
        val ok = tryLaunchIntentInBounds(this, packageName, launch, bounds)
        if (ok) {
            LastAppTracker.recordLaunch(this, packageName)
            Log.w(TAG, "embedded OK pkg=$packageName bounds=$bounds")
        }
        return ok
    }

    private fun tryLaunchFullscreenFreeform(
        packageName: String,
        component: ComponentName?,
    ): Boolean {
        val bounds = LauncherEmbeddedBoundsState.fullScreenBounds() ?: return false
        if (!isFreeformEnabled(this)) return false
        val launch = buildLaunchIntent(packageName, component) ?: return false
        val ok = tryLaunchIntentInBounds(this, packageName, launch, bounds)
        if (ok) {
            LastAppTracker.recordLaunch(this, packageName)
            Log.w(TAG, "fullscreen freeform OK pkg=$packageName")
        }
        return ok
    }

    private fun buildLaunchIntent(
        packageName: String,
        component: ComponentName?,
    ): Intent? = when {
        component != null -> Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
            setComponent(component)
        }
        packageName.isNotBlank() -> packageManager.getLaunchIntentForPackage(packageName)
        else -> null
    }

    private fun launchExternalAppFromService(
        packageName: String,
        component: ComponentName?,
        preferEmbedded: Boolean = true,
        forceFullscreen: Boolean = false,
    ) {
        if (LauncherAppConfigStore.isForcedFullscreenPackage(packageName)) {
            val launch = buildLaunchIntent(packageName, component) ?: return
            launch.addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED,
            )
            val opts = ActivityOptions.makeBasic()
                .setLaunchDisplayId(Display.DEFAULT_DISPLAY)
                .toBundle()
            runCatching { startActivity(launch, opts) }
                .onSuccess {
                    if (packageName.isNotBlank()) LastAppTracker.recordLaunch(this, packageName)
                    LauncherForegroundHandoff.requestLauncherHandoff()
                }
                .onFailure {
                    Log.w(TAG, "Forced fullscreen startActivity failed pkg=$packageName", it)
                }
            return
        }
        if (forceFullscreen) {
            if (tryLaunchFullscreenFreeform(packageName, component)) {
                LauncherForegroundHandoff.requestLauncherHandoff()
                return
            }
            if (!LauncherOemFullscreenPolicy.allowsDirectFullscreen(this, packageName)) {
                LauncherOemDelegate.notifyFullscreenBlocked(this, packageName)
                LauncherForegroundHandoff.restoreLauncherWindow()
                return
            }
        } else if (preferEmbedded && tryLaunchEmbedded(packageName, component)) {
            return
        }

        if (!LauncherOemFullscreenPolicy.allowsDirectFullscreen(this, packageName)) {
            if (tryLaunchEmbedded(packageName, component)) return
            LauncherOemDelegate.notifyFullscreenBlocked(this, packageName)
            LauncherForegroundHandoff.restoreLauncherWindow()
            return
        }

        if (component != null) {
            val launcherApps = getSystemService(android.content.pm.LauncherApps::class.java)
            if (launcherApps != null) {
                val viaLauncherApps = runCatching {
                    launcherApps.startMainActivity(
                        component,
                        android.os.Process.myUserHandle(),
                        null,
                        null,
                    )
                }.isSuccess
                if (viaLauncherApps) {
                    if (packageName.isNotBlank()) LastAppTracker.recordLaunch(this, packageName)
                    LauncherForegroundHandoff.requestLauncherHandoff()
                    return
                }
            }
        }

        val launch = buildLaunchIntent(packageName, component) ?: return
        launch.addFlags(
            Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED,
        )
        try {
            startActivity(launch)
            if (packageName.isNotBlank()) LastAppTracker.recordLaunch(this, packageName)
            LauncherForegroundHandoff.requestLauncherHandoff()
        } catch (e: Exception) {
            Log.w(TAG, "startActivity failed pkg=$packageName", e)
        }
    }

    private fun onHardKeyEvent(keyCode: Int, keyAction: Int) {
        val now = SystemClock.elapsedRealtime()
        val radioSeekForward = resolveRadioWheelSeekDirection(keyCode, keyAction)
        when {
            isLeftWheelPress(keyCode, keyAction) -> {
                if (!acceptHardKeyPress(lastLeftWheelPressElapsedMs, now)) return
                scope.launch(Dispatchers.IO) {
                    if (!LauncherAppConfigStore.homeWheelPageSwitchEnabled(applicationContext)) return@launch
                    val nextPage = LauncherAppConfigStore.cycleHomeCurrentPage(applicationContext)
                    Log.i(TAG, "Left wheel press ($keyCode): switched desktop page to ${nextPage + 1}/$HOME_PAGE_COUNT")
                }
            }
            isRightWheelBottomPress(keyCode, keyAction) -> {
                if (!acceptHardKeyPress(lastRightWheelBtnElapsedMs, now)) return
                handleRightWheelBottomPressed(keyCode, now)
            }
            isRightWheelBottomRelease(keyCode, keyAction) -> {
                handleRightWheelBottomReleased()
            }
            isRightWheelJoyPress(keyCode, keyAction) -> {
                handleIncomingCallWheelPressed(keyCode, now)
            }
            isRightWheelJoyRelease(keyCode, keyAction) -> {
                handleIncomingCallWheelReleased(keyCode)
            }
            radioSeekForward != null -> {
                if (!acceptHardKeyPress(lastRightWheelJoySeekElapsedMs, now)) return
                scope.launch(LauncherCpuAffinity.canBusDispatcher) {
                    val canMode = LauncherAppConfigStore.headUnitCanMode(applicationContext)
                    if (canMode != HeadUnitCanMode.Android9MbCan) return@launch
                    if (MbCanEngineFacade.availability !is MbCanAvailability.Available) return@launch
                    val liveSource = MbCanEngineFacade.canGetAudioParam(MbCanKnownAudioPropertyId.SOURCE)
                    if (liveSource != null) {
                        MbCanRepository.notifyAudioSourceChanged(liveSource)
                    }
                    if (!shouldInterceptRadioWheelSeek(canMode, liveSource)) return@launch
                    Log.i(TAG, "Right wheel joy ($keyCode): radio active -> seek forward=$radioSeekForward")
                    DclLogRecorder.log(
                        "MEDIA_RADIO",
                        "Wheel key ($keyCode) pressed: radio seek forward=$radioSeekForward",
                    )
                    seekMbCanRadioStation(forward = radioSeekForward)
                }
            }
        }
    }

    private fun handleRightWheelBottomPressed(keyCode: Int, pressElapsedMs: Long) {
        if (!AssistantConfig.isWheelButtonEnabled(applicationContext)) return
        when (AssistantConfig.getWheelButtonMode(applicationContext)) {
            AssistantWheelButtonMode.SINGLE_PRESS -> {
                cancelRightWheelLongPressTimer()
                scope.launch(Dispatchers.IO) {
                    Log.i(TAG, "Right wheel bottom press ($keyCode): toggling assistant")
                    DclLogRecorder.log("Assistant", "Wheel button ($keyCode) pressed: toggling assistant")
                    withContext(Dispatchers.Main.immediate) {
                        AssistantOrchestrator.toggleListening(applicationContext)
                    }
                }
            }
            AssistantWheelButtonMode.LONG_PRESS -> {
                // OEM A9 mbCAN delivers only PRESSED (0) and RELEASED (1) for keyCode 582;
                // long press is detected by holding the button for WHEEL_BUTTON_LONG_PRESS_MS.
                synchronized(rightWheelLongPressLock) {
                    rightWheelLongPressJob?.cancel()
                    rightWheelPressDownElapsedMs.set(pressElapsedMs)
                    rightWheelLongPressJob = scope.launch(Dispatchers.IO) {
                        delay(AssistantConfig.WHEEL_BUTTON_LONG_PRESS_MS)
                        if (!rightWheelPressDownElapsedMs.compareAndSet(pressElapsedMs, -1L)) return@launch
                        if (!AssistantConfig.isWheelButtonEnabled(applicationContext)) return@launch
                        if (AssistantConfig.getWheelButtonMode(applicationContext) != AssistantWheelButtonMode.LONG_PRESS) {
                            return@launch
                        }
                        Log.i(TAG, "Right wheel bottom long press ($keyCode): toggling assistant")
                        DclLogRecorder.log(
                            "Assistant",
                            "Wheel button ($keyCode) long-pressed (${AssistantConfig.WHEEL_BUTTON_LONG_PRESS_MS}ms): toggling assistant",
                        )
                        withContext(Dispatchers.Main.immediate) {
                            AssistantOrchestrator.toggleListening(applicationContext)
                        }
                    }
                }
            }
        }
    }

    private fun handleRightWheelBottomReleased() {
        cancelRightWheelLongPressTimer()
    }

    private fun cancelRightWheelLongPressTimer() {
        synchronized(rightWheelLongPressLock) {
            rightWheelPressDownElapsedMs.set(-1L)
            rightWheelLongPressJob?.cancel()
            rightWheelLongPressJob = null
        }
    }

    private fun handleIncomingCallWheelPressed(keyCode: Int, pressElapsedMs: Long) {
        if (!shouldInterceptIncomingCallWheel(PhoneCallStateRepository.snapshot.value.callState)) {
            return
        }
        synchronized(incomingCallWheelLongPressLock) {
            // Ignore repeat PRESSED frames while the wheel is already held down.
            if (incomingCallWheelPressDownElapsedMs.get() >= 0L) return
            if (!acceptHardKeyPress(lastIncomingCallWheelElapsedMs, pressElapsedMs)) return
            incomingCallWheelLongPressJob?.cancel()
            incomingCallWheelPressDownElapsedMs.set(pressElapsedMs)
            incomingCallWheelLongPressJob = scope.launch(Dispatchers.IO) {
                delay(INCOMING_CALL_WHEEL_LONG_PRESS_MS)
                val fired = synchronized(incomingCallWheelLongPressLock) {
                    incomingCallWheelPressDownElapsedMs.compareAndSet(pressElapsedMs, -1L)
                }
                if (!fired) return@launch
                if (!shouldInterceptIncomingCallWheel(PhoneCallStateRepository.snapshot.value.callState)) {
                    return@launch
                }
                AssistantOrchestrator.cancelIncomingCallAnnouncement()
                val res = PhoneCallStateRepository.rejectCall(applicationContext)
                Log.i(TAG, "Incoming call wheel ($keyCode) long-press: reject -> ${res::class.java.simpleName}")
                DclLogRecorder.log(
                    "CALL_WHEEL",
                    "Wheel ($keyCode) long-press (${INCOMING_CALL_WHEEL_LONG_PRESS_MS}ms): reject -> ${res::class.java.simpleName}" +
                        if (res is PhoneCallControlResult.Failure) " (${res.message})" else "",
                )
            }
        }
    }

    private fun handleIncomingCallWheelReleased(keyCode: Int) {
        val downAt = synchronized(incomingCallWheelLongPressLock) {
            incomingCallWheelLongPressJob?.cancel()
            incomingCallWheelLongPressJob = null
            incomingCallWheelPressDownElapsedMs.getAndSet(-1L)
        }
        if (downAt < 0L) return
        if (!shouldInterceptIncomingCallWheel(PhoneCallStateRepository.snapshot.value.callState)) {
            return
        }
        scope.launch(Dispatchers.IO) {
            AssistantOrchestrator.cancelIncomingCallAnnouncement()
            val res = PhoneCallStateRepository.answerCall(applicationContext)
            Log.i(TAG, "Incoming call wheel ($keyCode) press: answer -> ${res::class.java.simpleName}")
            DclLogRecorder.log(
                "CALL_WHEEL",
                "Wheel ($keyCode) press: answer -> ${res::class.java.simpleName}" +
                    if (res is PhoneCallControlResult.Failure) " (${res.message})" else "",
            )
        }
    }

    private fun cancelIncomingCallWheelLongPressTimer() {
        synchronized(incomingCallWheelLongPressLock) {
            incomingCallWheelPressDownElapsedMs.set(-1L)
            incomingCallWheelLongPressJob?.cancel()
            incomingCallWheelLongPressJob = null
        }
    }

    companion object {
        private const val TAG = "LauncherService"
        private const val NOTIFICATION_ID = 1601

        /** A9 mbCAN hardkey status: 1 = released (0 = PRESSED in CcsRememberedSetpoint). */
        internal const val HARDKEY_STATUS_RELEASED = 1

        /** A9 mbCAN: left steering wheel joystick press (WHEEL_LEFT_JOY_PRESS). */
        internal const val HARDKEY_WHEEL_LEFT_JOY_PRESS = 33

        /** A9 mbCAN: right steering wheel bottom button (WHEEL_RIGHT_BTN_BOTTOM). */
        internal const val HARDKEY_WHEEL_RIGHT_BTN_BOTTOM = 582

        /** A9 mbCAN: right steering wheel joystick left (WHEEL_RIGHT_JOY_LEFT). */
        internal const val HARDKEY_WHEEL_RIGHT_JOY_LEFT = 163

        /** A9 mbCAN: right steering wheel joystick right (WHEEL_RIGHT_JOY_RIGHT). */
        internal const val HARDKEY_WHEEL_RIGHT_JOY_RIGHT = 165

        /** A9 mbCAN: right steering wheel joystick/scroll wheel press (WHEEL_RIGHT_JOY_PRESS). */
        internal const val HARDKEY_WHEEL_RIGHT_JOY_PRESS = 28

        /** Hold duration on the right wheel during an incoming call to reject instead of answer. */
        internal const val INCOMING_CALL_WHEEL_LONG_PRESS_MS = 500L

        internal fun isLeftWheelPress(keyCode: Int, keyAction: Int): Boolean =
            keyCode == HARDKEY_WHEEL_LEFT_JOY_PRESS &&
                keyAction == CcsRememberedSetpoint.HARDKEY_STATUS_PRESSED

        internal fun isRightWheelBottomPress(keyCode: Int, keyAction: Int): Boolean =
            keyCode == HARDKEY_WHEEL_RIGHT_BTN_BOTTOM &&
                keyAction == CcsRememberedSetpoint.HARDKEY_STATUS_PRESSED

        internal fun isRightWheelBottomRelease(keyCode: Int, keyAction: Int): Boolean =
            keyCode == HARDKEY_WHEEL_RIGHT_BTN_BOTTOM &&
                keyAction == HARDKEY_STATUS_RELEASED

        internal fun isRightWheelJoyPress(keyCode: Int, keyAction: Int): Boolean =
            keyCode == HARDKEY_WHEEL_RIGHT_JOY_PRESS &&
                keyAction == CcsRememberedSetpoint.HARDKEY_STATUS_PRESSED

        internal fun isRightWheelJoyRelease(keyCode: Int, keyAction: Int): Boolean =
            keyCode == HARDKEY_WHEEL_RIGHT_JOY_PRESS &&
                keyAction == HARDKEY_STATUS_RELEASED

        internal fun shouldInterceptIncomingCallWheel(callState: PhoneCallState): Boolean =
            callState == PhoneCallState.INCOMING

        /**
         * Returns `true` for next station (`SEEK_UP`), `false` for previous station (`SEEK_DOWN`),
         * or `null` when the event is not a press of the right steering wheel left/right joystick.
         */
        internal fun resolveRadioWheelSeekDirection(keyCode: Int, keyAction: Int): Boolean? {
            if (keyAction != CcsRememberedSetpoint.HARDKEY_STATUS_PRESSED) return null
            return when (keyCode) {
                HARDKEY_WHEEL_RIGHT_JOY_LEFT -> false
                HARDKEY_WHEEL_RIGHT_JOY_RIGHT -> true
                else -> null
            }
        }

        internal fun shouldInterceptRadioWheelSeek(
            headUnitCanMode: HeadUnitCanMode,
            audioSource: Int?,
        ): Boolean =
            headUnitCanMode == HeadUnitCanMode.Android9MbCan &&
                audioSource == MBAudioSource.eAUDIO_SOURCE_RADIO.value

        internal fun acceptLeftWheelPress(
            lastElapsedMs: AtomicLong,
            nowElapsedMs: Long,
            debounceMs: Long = CcsRememberedSetpoint.HARDKEY_DEBOUNCE_MS,
        ): Boolean = acceptHardKeyPress(lastElapsedMs, nowElapsedMs, debounceMs)

        internal fun acceptHardKeyPress(
            lastElapsedMs: AtomicLong,
            nowElapsedMs: Long,
            debounceMs: Long = CcsRememberedSetpoint.HARDKEY_DEBOUNCE_MS,
        ): Boolean {
            while (true) {
                val prev = lastElapsedMs.get()
                if (prev >= 0L && nowElapsedMs - prev < debounceMs) return false
                if (lastElapsedMs.compareAndSet(prev, nowElapsedMs)) return true
            }
        }

        const val ACTION_START = "vad.dashing.tbox.START"
        const val ACTION_STOP = "vad.dashing.tbox.STOP"
        const val ACTION_TBOX_REBOOT = "vad.dashing.tbox.TBOX_REBOOT"
        const val ACTION_TRIP_FINISH_AND_START = "vad.dashing.tbox.TRIP_FINISH_AND_START"
        const val ACTION_LAUNCH_APP = "vad.dashing.tbox.LAUNCH_APP"
        const val EXTRA_LAUNCH_PACKAGE = "vad.dashing.tbox.EXTRA_LAUNCH_PACKAGE"
        const val EXTRA_LAUNCH_COMPONENT = "vad.dashing.tbox.EXTRA_LAUNCH_COMPONENT"
        const val EXTRA_LAUNCH_EMBEDDED = "vad.dashing.tbox.EXTRA_LAUNCH_EMBEDDED"
        const val EXTRA_LAUNCH_FULLSCREEN = "vad.dashing.tbox.EXTRA_LAUNCH_FULLSCREEN"
        const val ACTION_TOGGLE_HIDE_OTHER_FLOATING_PANELS =
            "vad.dashing.tbox.TOGGLE_HIDE_OTHER_FLOATING_PANELS"
        const val EXTRA_FLOATING_PANEL_ORIGIN_ID = "vad.dashing.tbox.EXTRA_FLOATING_PANEL_ORIGIN_ID"
        const val EXTRA_FLOATING_HIDE_EXCLUDE_ORIGIN =
            "vad.dashing.tbox.EXTRA_FLOATING_HIDE_EXCLUDE_ORIGIN"
        const val ACTION_TOGGLE_FLOATING_PANELS_ENABLED =
            "vad.dashing.tbox.TOGGLE_FLOATING_PANELS_ENABLED"
        const val EXTRA_TOGGLE_FLOATING_ENABLED_ALL =
            "vad.dashing.tbox.EXTRA_TOGGLE_FLOATING_ENABLED_ALL"
        const val ACTION_MBCAN_COMMAND = "vad.dashing.tbox.ACTION_MBCAN_COMMAND"
        const val EXTRA_MBCAN_COMMAND_TYPE = "vad.dashing.tbox.EXTRA_MBCAN_COMMAND_TYPE"
        const val EXTRA_MBCAN_PROPERTY_ID = "vad.dashing.tbox.EXTRA_MBCAN_PROPERTY_ID"
        const val EXTRA_MBCAN_VALUE = "vad.dashing.tbox.EXTRA_MBCAN_VALUE"
        const val MBCAN_COMMAND_TOGGLE_PROPERTY = "TOGGLE_PROPERTY"
        const val MBCAN_COMMAND_SET_PROPERTY = "SET_PROPERTY"
        const val MBCAN_COMMAND_SET_DRIVER_WINDOW = "SET_DRIVER_WINDOW"
        const val MBCAN_COMMAND_SET_WINDOW = "SET_WINDOW"
    }
}
