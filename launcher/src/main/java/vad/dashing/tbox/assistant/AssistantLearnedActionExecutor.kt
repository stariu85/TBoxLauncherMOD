package vad.dashing.tbox.assistant

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.SystemClock
import android.provider.Settings
import androidx.lifecycle.ViewModelProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import com.mengbo.mbCan.defines.MBAudioSource
import vad.dashing.tbox.CanDataViewModel
import vad.dashing.tbox.DclLogRecorder
import vad.dashing.tbox.LauncherHomeActivityHolder
import vad.dashing.tbox.SettingsManager
import vad.dashing.tbox.SettingsViewModel
import vad.dashing.tbox.SettingsViewModelFactory
import vad.dashing.tbox.SharedMediaControlService
import vad.dashing.tbox.STOCK_RADIO_MEDIA_PACKAGE
import vad.dashing.tbox.TboxViewModel
import vad.dashing.tbox.camd.CamdCameraRepository
import vad.dashing.tbox.camd.CamdWidgetCameraMode
import vad.dashing.tbox.connectivity.BluetoothController
import vad.dashing.tbox.connectivity.WifiStaController
import vad.dashing.tbox.mbcan.MbCanCommand
import vad.dashing.tbox.mbcan.MbCanEngineFacade
import vad.dashing.tbox.mbcan.MbCanKnownVehiclePropertyId
import vad.dashing.tbox.mbcan.UniversalCanRepository
import vad.dashing.tbox.ui.launcher.DriverSeatOverlayWindow
import vad.dashing.tbox.ui.launcher.HeadUnitBrightnessRepository
import vad.dashing.tbox.ui.launcher.LauncherAdasQuickSettingsWindow
import vad.dashing.tbox.ui.launcher.LauncherAppDrawerWindow
import vad.dashing.tbox.ui.launcher.LauncherDialerOverlayWindow
import vad.dashing.tbox.ui.launcher.LauncherProfileSwitchCoordinator
import vad.dashing.tbox.ui.launcher.LauncherProfilesStore
import vad.dashing.tbox.ui.launcher.LauncherScreenOffActivity
import vad.dashing.tbox.ui.launcher.LauncherThemeState
import vad.dashing.tbox.ui.launcher.LauncherTopShadeWindow
import vad.dashing.tbox.ui.launcher.LauncherVehicleStatusDialogState
import vad.dashing.tbox.ui.LaunchableAppEntry
import vad.dashing.tbox.ui.launcher.PassengerSeatOverlayWindow
import vad.dashing.tbox.ui.launcher.PlatformAudioRepository
import vad.dashing.tbox.ui.launcher.applySeatMemoryProfile
import vad.dashing.tbox.ui.launcher.dismissForeignFreeformTasks
import vad.dashing.tbox.ui.launcher.executeQuickControlAction
import vad.dashing.tbox.ui.launcher.goLauncherBack
import vad.dashing.tbox.ui.launcher.goLauncherHome
import vad.dashing.tbox.ui.launcher.isTrunkOpenAllowed
import vad.dashing.tbox.ui.launcher.launchLauncherApp
import vad.dashing.tbox.ui.launcher.launchSplitApps
import vad.dashing.tbox.ui.launcher.launchVehicleSettingsWindow
import vad.dashing.tbox.ui.launcher.openNewSettingsDestination
import vad.dashing.tbox.ui.launcher.performUndoLaunch
import vad.dashing.tbox.ui.launcher.resolveProfileFullName
import vad.dashing.tbox.ui.launcher.seekMbCanRadioStation
import vad.dashing.tbox.ui.launcher.switchMbCanAudioSourceToRadio
import vad.dashing.tbox.ui.launcher.toggleMbCanRadioPlayback
import vad.dashing.tbox.ui.sendOpenCloseTrunk
import vad.dashing.tbox.ui.sendSetMbCanProperty
import kotlin.math.abs

internal object AssistantLearnedActionExecutor {

    private const val MAX_STATIONARY_SPEED_KMH = 2.0f
    private val ALLOWED_SEAT_ADJUST_PROPERTIES = setOf(
        MbCanKnownVehiclePropertyId.DRIVER_SEAT_BACK_FR,
        MbCanKnownVehiclePropertyId.DRIVER_SEAT_FR,
        MbCanKnownVehiclePropertyId.DRIVER_SEAT_REAR_END_UD,
        MbCanKnownVehiclePropertyId.PASSENGER_SEAT_BACK_FR,
        MbCanKnownVehiclePropertyId.PASSENGER_SEAT_FR,
    )
    private val quickControlScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    suspend fun execute(
        context: Context,
        actions: List<LearnedAction>,
    ): Result<String> {
        if (actions.isEmpty()) {
            return Result.failure(IllegalArgumentException("Нет действий для выполнения"))
        }
        val appContext = context.applicationContext
        val speed = UniversalCanRepository.carSpeedState.value
        val executedLabels = ArrayList<String>(actions.size)

        return AssistantTrainingRecorder.runSuppressedSuspend {
            actions.forEachIndexed { index, action ->
                if (index > 0) {
                    delay(AssistantTools.SEQUENTIAL_CAN_DELAY_MS)
                }
                when (action) {
                    is LearnedAction.CanSetProperty -> {
                        if (action.propertyId == MbCanKnownVehiclePropertyId.SYSTEM_REBOOT) {
                            return@forEachIndexed
                        }
                        if (
                            action.propertyId == MbCanKnownVehiclePropertyId.VEHICLE_VEHWASH_MODESET &&
                            speed != null &&
                            abs(speed) > MAX_STATIONARY_SPEED_KMH
                        ) {
                            return@runSuppressedSuspend Result.failure(
                                IllegalStateException("Недоступно на ходу"),
                            )
                        }
                        sendSetMbCanProperty(
                            context = appContext,
                            propertyId = action.propertyId,
                            value = action.value,
                            recordForTraining = false,
                        )
                    }

                    is LearnedAction.CanToggleProperty -> {
                        if (action.propertyId == MbCanKnownVehiclePropertyId.SYSTEM_REBOOT) {
                            return@forEachIndexed
                        }
                        UniversalCanRepository.execute(
                            MbCanCommand.ToggleProperty(action.propertyId),
                            recordInProfile = false,
                        )
                    }

                    is LearnedAction.CanAudioSetProperty -> {
                        UniversalCanRepository.execute(
                            MbCanCommand.SetAudioProperty(action.propertyId, action.value),
                            recordInProfile = false,
                        )
                    }

                    is LearnedAction.CanAudioToggleProperty -> {
                        UniversalCanRepository.execute(
                            MbCanCommand.ToggleAudioProperty(action.propertyId),
                            recordInProfile = false,
                        )
                    }

                    is LearnedAction.CanFcwEnabled -> {
                        UniversalCanRepository.execute(
                            MbCanCommand.SetFcwEnabled(action.enabled),
                            recordInProfile = false,
                        )
                    }

                    is LearnedAction.CanSlaEnabled -> {
                        UniversalCanRepository.setSlaRecognitionEnabled(
                            enabled = action.enabled,
                            recordInProfile = false,
                        )
                    }

                    is LearnedAction.HeadrestMode -> {
                        PlatformAudioRepository.setHeadrestMode(
                            uiValue = action.mode,
                            recordInProfile = false,
                        )
                    }

                    is LearnedAction.HuBrightness -> {
                        HeadUnitBrightnessRepository.writeBrightnessUiLevel(
                            context = appContext,
                            level = action.level,
                            recordInProfile = false,
                        )
                    }

                    is LearnedAction.HuAutoBrightness -> {
                        HeadUnitBrightnessRepository.writeAutoBrightness(
                            context = appContext,
                            enabled = action.enabled,
                            recordInProfile = false,
                        )
                    }

                    is LearnedAction.OpenSettings -> {
                        withContext(Dispatchers.Main) {
                            openNewSettingsDestination(
                                context = appContext,
                                categoryId = action.categoryId,
                                subcategoryId = action.subcategoryId,
                            )
                        }
                    }

                    LearnedAction.OpenTopShade -> {
                        withContext(Dispatchers.Main) {
                            LauncherTopShadeWindow.show(appContext)
                        }
                    }

                    is LearnedAction.LaunchApp -> {
                        withContext(Dispatchers.Main) {
                            launchLauncherApp(
                                context = appContext,
                                packageName = action.packageName,
                                activityName = action.activityName,
                            )
                        }
                    }

                    is LearnedAction.LaunchSplit -> {
                        withContext(Dispatchers.Main) {
                            launchSplitApps(
                                context = appContext,
                                left = LaunchableAppEntry(action.leftPackage, action.leftPackage, null, null),
                                right = LaunchableAppEntry(action.rightPackage, action.rightPackage, null, null),
                                leftRatio = action.leftRatio,
                            )
                        }
                    }

                    is LearnedAction.CameraAction -> {
                        executeCameraAction(appContext, action.action)
                    }

                    LearnedAction.TrunkOpenClose -> {
                        if (
                            (speed != null && abs(speed) > MAX_STATIONARY_SPEED_KMH) ||
                            !isTrunkOpenAllowed(appContext)
                        ) {
                            return@runSuppressedSuspend Result.failure(
                                IllegalStateException("Переведите КПП в P для багажника"),
                            )
                        }
                        withContext(Dispatchers.Main) {
                            sendOpenCloseTrunk(appContext)
                        }
                    }

                    is LearnedAction.WifiEnabled -> {
                        WifiStaController.setRadioEnabled(appContext, action.enabled)
                    }

                    is LearnedAction.BluetoothEnabled -> {
                        BluetoothController.setEnabled(appContext, action.enabled)
                    }

                    is LearnedAction.SwitchProfile -> {
                        val profile = LauncherProfilesStore.loadProfiles(appContext)
                            .firstOrNull { it.index == action.profileIndex }
                        if (profile != null) {
                            val name = resolveProfileFullName(appContext, profile.fullName, action.profileIndex)
                            withContext(Dispatchers.Main) {
                                LauncherProfileSwitchCoordinator.requestApplyProfile(
                                    context = appContext,
                                    profile = profile,
                                    displayName = name,
                                )
                            }
                        }
                    }

                    is LearnedAction.SeatMemory -> {
                        applySeatMemoryProfile(action.slot)
                    }

                    is LearnedAction.DarkTheme -> {
                        withContext(Dispatchers.Main) {
                            LauncherThemeState.setDarkTheme(appContext, action.enabled)
                        }
                    }

                    is LearnedAction.MediaVolume -> {
                        val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                        if (audioManager != null) {
                            val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                            val target = action.level.coerceIn(0, max)
                            audioManager.setStreamVolume(
                                AudioManager.STREAM_MUSIC,
                                target,
                                AudioManager.FLAG_SHOW_UI,
                            )
                            runCatching { UniversalCanRepository.setAudioVolume(target) }
                        }
                    }

                    is LearnedAction.SeatAdjustPulse -> {
                        if (action.propertyId !in ALLOWED_SEAT_ADJUST_PROPERTIES ||
                            (action.direction != 1 && action.direction != 2)
                        ) {
                            DclLogRecorder.log(
                                "Assistant",
                                "Skipped invalid SeatAdjustPulse: propId=${action.propertyId} dir=${action.direction}",
                            )
                            return@forEachIndexed
                        }
                        val durationMs = action.durationMs.coerceIn(
                            LearnedAction.SEAT_ADJUST_PULSE_INTERVAL_MS,
                            LearnedAction.MAX_SEAT_ADJUST_DURATION_MS,
                        )
                        val startedAtMs = SystemClock.elapsedRealtime()
                        try {
                            while (true) {
                                MbCanEngineFacade.canSetVehicleParam(action.propertyId, action.direction)
                                val elapsed = SystemClock.elapsedRealtime() - startedAtMs
                                val remaining = durationMs - elapsed
                                if (remaining <= 0L) break
                                delay(remaining.coerceAtMost(LearnedAction.SEAT_ADJUST_PULSE_INTERVAL_MS))
                            }
                        } finally {
                            MbCanEngineFacade.canSetVehicleParam(action.propertyId, 0)
                        }
                    }

                    is LearnedAction.OpenOverlay -> {
                        executeOverlayAction(appContext, action.overlayId)
                    }

                    is LearnedAction.NavAction -> {
                        executeNavAction(appContext, action.action)
                    }

                    is LearnedAction.QuickControl -> {
                        withContext(Dispatchers.Main) {
                            executeQuickControlAction(
                                context = appContext,
                                actionKey = action.actionKey,
                                scope = quickControlScope,
                            )
                        }
                    }

                    is LearnedAction.MediaControl -> {
                        executeMediaControl(appContext, action)
                    }
                }
                executedLabels.add(AssistantLearnedActionFormatter.format(appContext, action))
            }
            if (executedLabels.isEmpty()) {
                Result.failure(
                    IllegalStateException("Действие не выполнено — перезапишите команду"),
                )
            } else {
                Result.success(executedLabels.joinToString("; "))
            }
        }
    }

    private suspend fun executeMediaControl(context: Context, action: LearnedAction.MediaControl) {
        val targetPkg = action.targetPackage?.takeIf { it.isNotBlank() }
        if (targetPkg == STOCK_RADIO_MEDIA_PACKAGE) {
            when (action.action) {
                LearnedAction.MEDIA_PLAY_PAUSE -> {
                    val radioPlaying = UniversalCanRepository.audioSourceState.value ==
                        MBAudioSource.eAUDIO_SOURCE_RADIO.value
                    toggleMbCanRadioPlayback(currentlyPlaying = radioPlaying, context = context)
                }
                LearnedAction.MEDIA_NEXT -> seekMbCanRadioStation(forward = true)
                LearnedAction.MEDIA_PREV -> seekMbCanRadioStation(forward = false)
                LearnedAction.MEDIA_SWITCH_RADIO -> switchMbCanAudioSourceToRadio(context)
            }
            return
        }
        val selectedPackages = targetPkg?.let(::setOf).orEmpty()
        val preferred = targetPkg.orEmpty()
        when (action.action) {
            LearnedAction.MEDIA_PLAY_PAUSE -> withContext(Dispatchers.Main) {
                SharedMediaControlService.playPause(
                    context = context,
                    selectedPackages = selectedPackages,
                    preferredPackage = preferred,
                    keepPlayerForeground = false,
                    launchAppIfNeeded = preferred.isNotBlank(),
                )
            }
            LearnedAction.MEDIA_NEXT -> SharedMediaControlService.skipToNext(
                selectedPackages = selectedPackages,
                preferredPackage = preferred,
            )
            LearnedAction.MEDIA_PREV -> SharedMediaControlService.skipToPrevious(
                selectedPackages = selectedPackages,
                preferredPackage = preferred,
            )
            LearnedAction.MEDIA_LIKE -> SharedMediaControlService.toggleLike(
                selectedPackages = selectedPackages,
                preferredPackage = preferred,
            )
            LearnedAction.MEDIA_SWITCH_RADIO -> switchMbCanAudioSourceToRadio(context)
        }
    }

    private suspend fun executeOverlayAction(context: Context, overlayId: String) {
        withContext(Dispatchers.Main) {
            val activity = LauncherHomeActivityHolder.instance
            when (overlayId) {
                LearnedAction.OVERLAY_APP_DRAWER -> {
                    if (activity != null) {
                        val settingsVm = ViewModelProvider(
                            activity,
                            SettingsViewModelFactory(SettingsManager(activity)),
                        )[SettingsViewModel::class.java]
                        LauncherAppDrawerWindow.show(activity, settingsVm, onConfigChanged = {})
                    }
                }

                LearnedAction.OVERLAY_ADAS_QUICK -> {
                    if (activity != null) {
                        val canVm = ViewModelProvider(activity)[CanDataViewModel::class.java]
                        val tboxVm = ViewModelProvider(activity)[TboxViewModel::class.java]
                        LauncherAdasQuickSettingsWindow.show(activity, canVm, tboxVm)
                    }
                }

                LearnedAction.OVERLAY_DIALER -> {
                    LauncherDialerOverlayWindow.show(context)
                }

                LearnedAction.OVERLAY_DRIVER_SEAT -> {
                    DriverSeatOverlayWindow.show(context)
                }

                LearnedAction.OVERLAY_PASSENGER_SEAT -> {
                    PassengerSeatOverlayWindow.show(context)
                }

                LearnedAction.OVERLAY_VEHICLE_STATUS -> {
                    LauncherVehicleStatusDialogState.show(context)
                }

                LearnedAction.OVERLAY_VEHICLE_SETTINGS -> {
                    launchVehicleSettingsWindow(context)
                }

                LearnedAction.OVERLAY_SCREEN_OFF -> {
                    LauncherScreenOffActivity.show(context)
                }

                LearnedAction.OVERLAY_ANDROID_WIFI_SETTINGS -> {
                    runCatching {
                        context.startActivity(
                            Intent(Settings.ACTION_WIFI_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                        )
                    }
                }
            }
        }
    }

    private suspend fun executeNavAction(context: Context, action: String) {
        withContext(Dispatchers.Main) {
            when (action) {
                LearnedAction.NAV_HOME ->
                    goLauncherHome(context = context, source = "AssistantLearned")

                LearnedAction.NAV_BACK ->
                    goLauncherBack(context = context, source = "AssistantLearned")

                LearnedAction.NAV_UNDO_APP ->
                    performUndoLaunch(context = context, source = "AssistantLearned")

                LearnedAction.NAV_CLOSE_APPS ->
                    dismissForeignFreeformTasks(context = context, source = "AssistantLearned")
            }
        }
    }

    private suspend fun executeCameraAction(context: Context, action: String) {
        when (action) {
            LearnedAction.CAMERA_AVM_HOLD ->
                CamdCameraRepository.setHoldStockAvm(context, holdOff = true)

            LearnedAction.CAMERA_AVM_RELEASE ->
                CamdCameraRepository.setHoldStockAvm(context, holdOff = false)

            LearnedAction.CAMERA_REC_ON ->
                CamdCameraRepository.setRecorderEnabled(context, enabled = true)

            LearnedAction.CAMERA_REC_OFF ->
                CamdCameraRepository.setRecorderEnabled(context, enabled = false)

            LearnedAction.CAMERA_REC_SOS ->
                CamdCameraRepository.triggerRecorderSos(context)

            LearnedAction.CAMERA_CLOSE_ALL ->
                CamdCameraRepository.closeAll(context)

            LearnedAction.CAMERA_DESKTOP_TOGGLE -> withContext(Dispatchers.Main) {
                CamdCameraRepository.toggleDesktopCameras(context)
            }

            LearnedAction.CAMERA_WIDGET_ALL_360 -> withContext(Dispatchers.Main) {
                CamdCameraRepository.toggleWidgetCameras(context, CamdWidgetCameraMode.ALL_360)
            }

            LearnedAction.CAMERA_WIDGET_LEFT_RIGHT -> withContext(Dispatchers.Main) {
                CamdCameraRepository.toggleWidgetCameras(context, CamdWidgetCameraMode.LEFT_RIGHT)
            }

            LearnedAction.CAMERA_WIDGET_UP_DOWN -> withContext(Dispatchers.Main) {
                CamdCameraRepository.toggleWidgetCameras(context, CamdWidgetCameraMode.UP_DOWN)
            }
        }
    }
}
