package vad.dashing.tbox.ui.launcher

import android.app.Application
import android.widget.Toast
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import vad.dashing.tbox.BuildConfig
import vad.dashing.tbox.R
import vad.dashing.tbox.SettingsManager
import vad.dashing.tbox.backup.LauncherBackupManager
import vad.dashing.tbox.ui.requestHeadUnitReboot
import vad.dashing.tbox.update.InstallPermissionHelper
import vad.dashing.tbox.update.UpdateChannel
import vad.dashing.tbox.update.UpdateReleaseInfo
import vad.dashing.tbox.update.UpdateUiState
import vad.dashing.tbox.update.UpdateViewModel
import vad.dashing.tbox.update.UpdateViewModelFactory
import vad.dashing.tbox.update.formatApkSizeMegabytes
import vad.dashing.tbox.update.formatDownloadEta
import vad.dashing.tbox.update.formatDownloadSpeed
import vad.dashing.tbox.usbmount.UsbMountManager

internal const val NEW_SETTING_SYSTEM_REBOOT_HU = "system_reboot_hu"
internal const val NEW_SETTING_SYSTEM_AUTO_BACKUP = "system_auto_backup"
internal const val NEW_SETTING_SYSTEM_BOOT_LOG = "system_boot_log"
internal const val NEW_SETTING_SYSTEM_CREATE_BACKUP = "system_create_backup"
internal const val NEW_SETTING_SYSTEM_RESTORE_BACKUP = "system_restore_backup"
internal const val NEW_SETTING_SYSTEM_USB_MOUNT = "system_usb_mount"
internal const val NEW_SETTING_SYSTEM_USB_REMOUNT = "system_usb_remount"
internal const val NEW_SETTING_SYSTEM_SET_BLACK_WALLPAPER = "system_set_black_wallpaper"
internal const val NEW_SETTING_SYSTEM_OPEN_WALLPAPER_SETTINGS = "system_open_wallpaper_settings"
internal const val NEW_SETTING_SYSTEM_UPDATE_CHECK = "system_update_check"
internal const val NEW_SETTING_SYSTEM_UPDATE_CHANNEL = "system_update_channel"
internal const val NEW_SETTING_SYSTEM_CHECK_UPDATES_NOW = "system_check_updates_now"

private val SYSTEM_NEW_SETTING_IDS = setOf(
    NEW_SETTING_SYSTEM_REBOOT_HU,
    NEW_SETTING_SYSTEM_AUTO_BACKUP,
    NEW_SETTING_SYSTEM_BOOT_LOG,
    NEW_SETTING_SYSTEM_CREATE_BACKUP,
    NEW_SETTING_SYSTEM_RESTORE_BACKUP,
    NEW_SETTING_SYSTEM_USB_MOUNT,
    NEW_SETTING_SYSTEM_USB_REMOUNT,
    NEW_SETTING_SYSTEM_SET_BLACK_WALLPAPER,
    NEW_SETTING_SYSTEM_OPEN_WALLPAPER_SETTINGS,
    NEW_SETTING_SYSTEM_UPDATE_CHECK,
    NEW_SETTING_SYSTEM_UPDATE_CHANNEL,
    NEW_SETTING_SYSTEM_CHECK_UPDATES_NOW,
)

internal fun isSystemNewSettingId(settingId: String): Boolean =
    settingId in SYSTEM_NEW_SETTING_IDS

/**
 * Full single-page System settings section for [LauncherNewSettingsScreen].
 * Renders all system, about, backup, USB mount, wallpaper, and OTA update controls
 * using [NewSettingsDesign] components without subcategory tabs.
 */
@Composable
internal fun NewSettingsSystemSection(
    onOpenRestoreBackupDialog: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val res = LocalResources.current
    val scope = rememberCoroutineScope()
    val manager = remember(context) { SettingsManager(context) }
    val vm: UpdateViewModel = viewModel(
        factory = UpdateViewModelFactory(
            context.applicationContext as Application,
            manager,
        ),
    )

    val uiState by vm.uiState.collectAsStateWithLifecycle()
    val updateChannel by vm.updateChannel.collectAsStateWithLifecycle()
    val updateCheckEnabled by vm.updateCheckEnabled.collectAsStateWithLifecycle()
    val pendingUpdateInfo = vm.peekUpdateInfo()
    val activity = LocalActivity.current
    var canInstall by remember { mutableStateOf(vm.canInstallPackages()) }

    val lifecycleOwner = LocalLifecycleOwner.current
    val activityLifecycleOwner = activity as? LifecycleOwner
    DisposableEffect(lifecycleOwner, activityLifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                canInstall = vm.canInstallPackages()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        if ((activityLifecycleOwner != null) && (activityLifecycleOwner !== lifecycleOwner)) {
            activityLifecycleOwner.lifecycle.addObserver(observer)
        }
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            if ((activityLifecycleOwner != null) && (activityLifecycleOwner !== lifecycleOwner)) {
                activityLifecycleOwner.lifecycle.removeObserver(observer)
            }
        }
    }

    LaunchedEffect(Unit) {
        vm.checkForUpdateOnStartupIfEnabled()
    }

    val packageInfo = remember {
        context.packageManager.getPackageInfo(context.packageName, 0)
    }
    val currentVersionName = remember { packageInfo.versionName.orEmpty() }
    val currentVersionCode = remember {
        packageInfo.longVersionCode
    }

    val rebootAction = rememberHuRebootActionEnabled()

    val autoBackupEnabled by manager.autoBackupEnabledFlow.collectAsStateWithLifecycle(initialValue = false)
    val bootLogRev by LauncherAppConfigStore.bootLogRevisionFlow.collectAsStateWithLifecycle()
    val bootLogEnabled = remember(context, bootLogRev) {
        LauncherAppConfigStore.bootLogEnabled(context)
    }
    var backupStatusMessage by remember { mutableStateOf<String?>(null) }
    var backupIsError by remember { mutableStateOf(false) }

    val usbMountEnabled by manager.usbMountEnabledFlow.collectAsStateWithLifecycle(initialValue = true)
    var isUsbHandlerHidden by remember {
        mutableStateOf(UsbMountManager.isUsbHandlerDisabledOrHidden(context))
    }
    LaunchedEffect(Unit) {
        while (isActive) {
            isUsbHandlerHidden = UsbMountManager.isUsbHandlerDisabledOrHidden(context)
            delay(2000L)
        }
    }
    var remountStatus by remember { mutableStateOf<String?>(null) }
    var remountSuccess by remember { mutableStateOf(false) }
    var isRemounting by remember { mutableStateOf(false) }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(NewSettingsDesign.ContentSectionSpacing),
    ) {
        // 1. About & Head Unit Reboot
        NewSettingsSectionCard(
            title = stringResource(R.string.launcher_standalone_app_name),
        ) {
            NewSettingsValueRow(
                label = stringResource(R.string.new_settings_system_version_label),
                value = "$currentVersionName ($currentVersionCode)",
                accentValue = true,
            )
            NewSettingsValueRow(
                label = stringResource(R.string.new_settings_system_package_label),
                value = context.packageName,
            )
            NewSettingsHelperText(
                text = stringResource(
                    R.string.launcher_standalone_about_body,
                    BuildConfig.VERSION_NAME,
                ),
                color = NewSettingsDesign.TextSecondaryColor,
            )
            NewSettingsActionButton(
                label = stringResource(R.string.button_reboot_hu),
                style = NewSettingsButtonStyle.Danger,
                enabled = rebootAction.enabled,
                settingId = NEW_SETTING_SYSTEM_REBOOT_HU,
                onClick = {
                    rebootAction.onUsed()
                    scope.launch {
                        manager.markHuRebootedAfterUpdate(currentVersionCode)
                        requestHeadUnitReboot(context)
                    }
                },
            )
            if (rebootAction.showUnavailableHint) {
                NewSettingsHelperText(
                    text = stringResource(R.string.update_reboot_hu_unavailable),
                )
            }
        }

        // 2. Backup & Restore
        NewSettingsSectionCard(
            title = stringResource(R.string.settings_backup_title),
            description = stringResource(R.string.settings_backup_desc),
        ) {
            NewSettingsToggleRow(
                label = stringResource(R.string.settings_backup_auto_title),
                description = stringResource(R.string.settings_backup_auto_desc),
                active = autoBackupEnabled,
                settingId = NEW_SETTING_SYSTEM_AUTO_BACKUP,
                onClick = {
                    scope.launch {
                        manager.saveAutoBackupEnabled(!autoBackupEnabled)
                    }
                },
            )
            NewSettingsToggleRow(
                label = stringResource(R.string.settings_boot_log_title),
                description = stringResource(R.string.settings_boot_log_desc),
                active = bootLogEnabled,
                settingId = NEW_SETTING_SYSTEM_BOOT_LOG,
                onClick = {
                    LauncherAppConfigStore.setBootLogEnabled(context, !bootLogEnabled)
                },
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(NewSettingsDesign.OptionGroupSpacing),
            ) {
                NewSettingsActionButton(
                    label = stringResource(R.string.settings_backup_create_button),
                    style = NewSettingsButtonStyle.Primary,
                    settingId = NEW_SETTING_SYSTEM_CREATE_BACKUP,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        scope.launch {
                            LauncherBackupManager.createBackup(context)
                                .onSuccess { file ->
                                    backupIsError = false
                                    backupStatusMessage = res.getString(
                                        R.string.settings_backup_created_success,
                                        file.name,
                                    )
                                    Toast.makeText(context, backupStatusMessage, Toast.LENGTH_LONG).show()
                                }
                                .onFailure { err ->
                                    backupIsError = true
                                    backupStatusMessage = res.getString(
                                        R.string.new_settings_system_backup_create_error,
                                        err.message.orEmpty(),
                                    )
                                    Toast.makeText(context, backupStatusMessage, Toast.LENGTH_LONG).show()
                                }
                        }
                    },
                )
                NewSettingsActionButton(
                    label = stringResource(R.string.settings_backup_restore_button),
                    style = NewSettingsButtonStyle.Secondary,
                    settingId = NEW_SETTING_SYSTEM_RESTORE_BACKUP,
                    modifier = Modifier.weight(1f),
                    onClick = onOpenRestoreBackupDialog,
                )
            }
            backupStatusMessage?.let { status ->
                NewSettingsHelperText(
                    text = status,
                    color = if (backupIsError) NewSettingsDesign.DangerColor else NewSettingsDesign.AccentColor,
                )
            }
        }

        // 3. USB Mount
        NewSettingsSectionCard(
            title = stringResource(R.string.settings_usb_mount_title),
            description = stringResource(R.string.settings_usb_mount_desc),
        ) {
            NewSettingsToggleRow(
                label = stringResource(R.string.settings_usb_mount_switch_title),
                description = stringResource(R.string.settings_usb_mount_switch_desc),
                active = usbMountEnabled && isUsbHandlerHidden,
                enabled = isUsbHandlerHidden,
                settingId = NEW_SETTING_SYSTEM_USB_MOUNT,
                onClick = {
                    scope.launch {
                        manager.saveUsbMountEnabled(!usbMountEnabled)
                    }
                },
            )
            if (!isUsbHandlerHidden) {
                NewSettingsHelperText(
                    text = stringResource(R.string.settings_usb_mount_handler_error),
                    color = NewSettingsDesign.DangerColor,
                )
            }
            if (isUsbHandlerHidden && usbMountEnabled) {
                NewSettingsActionButton(
                    label = if (isRemounting) {
                        stringResource(R.string.settings_usb_mount_remounting)
                    } else {
                        stringResource(R.string.settings_usb_mount_remount_btn)
                    },
                    style = NewSettingsButtonStyle.Secondary,
                    enabled = !isRemounting,
                    settingId = NEW_SETTING_SYSTEM_USB_REMOUNT,
                    onClick = {
                        if (!isRemounting) {
                            isRemounting = true
                            remountStatus = null
                            scope.launch {
                                val result = UsbMountManager.triggerManualRemount(context)
                                isRemounting = false
                                remountSuccess = result.isSuccess
                                remountStatus = if (result.isSuccess) {
                                    res.getString(R.string.settings_usb_mount_remount_ok)
                                } else {
                                    res.getString(
                                        R.string.settings_usb_mount_remount_fail,
                                        result.exceptionOrNull()?.message ?: "",
                                    )
                                }
                            }
                        }
                    },
                )
                remountStatus?.let { status ->
                    NewSettingsHelperText(
                        text = status,
                        color = if (remountSuccess) NewSettingsDesign.AccentColor else NewSettingsDesign.DangerColor,
                    )
                }
            }
        }

        // 4. System Wallpaper
        NewSettingsSectionCard(
            title = stringResource(R.string.launcher_system_wallpaper_title),
            description = stringResource(R.string.launcher_system_wallpaper_desc),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(NewSettingsDesign.OptionGroupSpacing),
            ) {
                NewSettingsActionButton(
                    label = stringResource(R.string.launcher_system_wallpaper_set_button),
                    style = NewSettingsButtonStyle.Primary,
                    settingId = NEW_SETTING_SYSTEM_SET_BLACK_WALLPAPER,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        BlankWallpaperService.setSystemBlackWallpaper(context)
                    },
                )
                NewSettingsActionButton(
                    label = stringResource(R.string.launcher_system_wallpaper_settings_button),
                    style = NewSettingsButtonStyle.Secondary,
                    settingId = NEW_SETTING_SYSTEM_OPEN_WALLPAPER_SETTINGS,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        BlankWallpaperService.openSystemWallpaperSettings(context)
                    },
                )
            }
        }

        // 5. OTA Updates
        NewSettingsSectionCard(
            title = stringResource(R.string.update_tab_title),
        ) {
            NewSettingsToggleRow(
                label = stringResource(R.string.settings_update_check_enabled_title),
                description = stringResource(R.string.settings_update_check_enabled_desc),
                active = updateCheckEnabled,
                settingId = NEW_SETTING_SYSTEM_UPDATE_CHECK,
                onClick = {
                    vm.saveUpdateCheckEnabled(!updateCheckEnabled)
                },
            )
            NewSettingsOptionGroup(
                title = stringResource(R.string.settings_update_channel_title),
                description = stringResource(R.string.settings_update_channel_desc),
                options = listOf(
                    NewSettingsOption(
                        value = UpdateChannel.RELEASE,
                        label = stringResource(R.string.update_channel_release),
                    ),
                    NewSettingsOption(
                        value = UpdateChannel.DEVELOPMENT,
                        label = stringResource(R.string.update_channel_development),
                    ),
                ),
                selectedValue = updateChannel,
                settingId = NEW_SETTING_SYSTEM_UPDATE_CHANNEL,
                onSelect = { channel ->
                    vm.saveUpdateChannel(channel)
                },
            )
            NewSettingsActionButton(
                label = stringResource(R.string.settings_update_check_button),
                style = NewSettingsButtonStyle.Primary,
                settingId = NEW_SETTING_SYSTEM_CHECK_UPDATES_NOW,
                onClick = {
                    vm.checkForUpdate(force = true)
                },
            )

            NewSettingsOtaStatusContent(
                uiState = uiState,
                updateCheckEnabled = updateCheckEnabled,
                pendingUpdateInfo = pendingUpdateInfo,
                canInstall = canInstall,
                onDownload = { vm.downloadAndVerify() },
                onCancelDownload = { vm.cancelDownload() },
                onRetryCheck = { vm.checkForUpdate(force = true) },
                onGrantInstallPermission = {
                    launchSystemSettingsInFreeform(
                        context,
                        InstallPermissionHelper.createUnknownSourcesSettingsIntent(context),
                    )
                },
                onInstallPrepared = { vm.installPreparedApk() },
            )
        }

        // 6. Telegram Group & Project Support
        NewSettingsSectionCard {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = NewSettingsDesign.ControlRowPaddingVertical),
                horizontalArrangement = Arrangement.spacedBy(NewSettingsDesign.ContentSectionSpacing),
                verticalAlignment = Alignment.Top,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(NewSettingsDesign.CardContentSpacing),
                ) {
                    Image(
                        painter = painterResource(R.drawable.group_telegram_qr),
                        contentDescription = stringResource(R.string.launcher_telegram_group),
                        modifier = Modifier.size(180.dp),
                    )
                    Text(
                        text = stringResource(R.string.launcher_telegram_group),
                        color = NewSettingsDesign.TextPrimaryColor,
                        fontSize = NewSettingsDesign.BannerTitleSize,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center,
                    )
                }
                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(NewSettingsDesign.CardContentSpacing),
                ) {
                    Image(
                        painter = painterResource(R.drawable.project_support_qr),
                        contentDescription = stringResource(R.string.launcher_project_support),
                        modifier = Modifier.size(180.dp),
                    )
                    Text(
                        text = stringResource(R.string.launcher_project_support),
                        color = NewSettingsDesign.TextPrimaryColor,
                        fontSize = NewSettingsDesign.BannerTitleSize,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

@Composable
private fun NewSettingsOtaStatusContent(
    uiState: UpdateUiState,
    updateCheckEnabled: Boolean,
    pendingUpdateInfo: UpdateReleaseInfo?,
    canInstall: Boolean,
    onDownload: () -> Unit,
    onCancelDownload: () -> Unit,
    onRetryCheck: () -> Unit,
    onGrantInstallPermission: () -> Unit,
    onInstallPrepared: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(NewSettingsDesign.CardContentSpacing),
    ) {
        when (uiState) {
            UpdateUiState.Idle -> {
                NewSettingsHelperText(
                    text = stringResource(
                        if (updateCheckEnabled) {
                            R.string.update_idle_hint
                        } else {
                            R.string.update_idle_hint_manual_only
                        },
                    ),
                    color = NewSettingsDesign.TextSecondaryColor,
                )
            }
            UpdateUiState.Checking -> {
                Row(
                    modifier = Modifier.padding(horizontal = NewSettingsDesign.HelperTextPaddingHorizontal),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(NewSettingsDesign.HeaderSpacing),
                ) {
                    CircularProgressIndicator(
                        color = NewSettingsDesign.AccentColor,
                        modifier = Modifier.size(22.dp),
                    )
                    Text(
                        text = stringResource(R.string.update_checking),
                        color = NewSettingsDesign.TextPrimaryColor,
                        fontSize = NewSettingsDesign.HelperTextSize,
                    )
                }
            }
            UpdateUiState.UpToDate -> {
                NewSettingsHelperText(
                    text = stringResource(R.string.update_up_to_date),
                    color = NewSettingsDesign.AccentColor,
                )
            }
            is UpdateUiState.Available -> {
                NewSettingsUpdateReleaseDetails(uiState.info)
                NewSettingsActionButton(
                    label = stringResource(R.string.update_download),
                    style = NewSettingsButtonStyle.Primary,
                    onClick = onDownload,
                )
            }
            is UpdateUiState.WaitingForServer -> {
                NewSettingsUpdateReleaseDetails(uiState.info)
                Row(
                    modifier = Modifier.padding(horizontal = NewSettingsDesign.HelperTextPaddingHorizontal),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(NewSettingsDesign.HeaderSpacing),
                ) {
                    CircularProgressIndicator(
                        color = NewSettingsDesign.AccentColor,
                        modifier = Modifier.size(22.dp),
                    )
                    Text(
                        text = stringResource(R.string.update_waiting_for_server),
                        color = NewSettingsDesign.TextPrimaryColor,
                        fontSize = NewSettingsDesign.HelperTextSize,
                    )
                }
                NewSettingsActionButton(
                    label = stringResource(R.string.update_cancel_download),
                    style = NewSettingsButtonStyle.Secondary,
                    onClick = onCancelDownload,
                )
            }
            is UpdateUiState.Downloading -> {
                pendingUpdateInfo?.let { NewSettingsUpdateReleaseDetails(it) }
                val progress = uiState.progress
                val percent = progress.percent
                if (percent != null) {
                    LinearProgressIndicator(
                        progress = { percent / 100f },
                        color = NewSettingsDesign.AccentColor,
                        trackColor = NewSettingsDesign.TextMutedColor.copy(alpha = 0.35f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = NewSettingsDesign.HelperTextPaddingHorizontal),
                    )
                    NewSettingsHelperText(
                        text = stringResource(R.string.update_downloading, percent),
                        color = NewSettingsDesign.TextPrimaryColor,
                    )
                } else {
                    Row(
                        modifier = Modifier.padding(horizontal = NewSettingsDesign.HelperTextPaddingHorizontal),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(NewSettingsDesign.HeaderSpacing),
                    ) {
                        CircularProgressIndicator(
                            color = NewSettingsDesign.AccentColor,
                            modifier = Modifier.size(22.dp),
                        )
                        Text(
                            text = stringResource(R.string.update_downloading_unknown),
                            color = NewSettingsDesign.TextPrimaryColor,
                            fontSize = NewSettingsDesign.HelperTextSize,
                        )
                    }
                }
                progress.speedBytesPerSecond?.takeIf { it > 0L }?.let { speed ->
                    NewSettingsHelperText(
                        text = stringResource(R.string.update_download_speed, formatDownloadSpeed(speed)),
                        color = NewSettingsDesign.TextSecondaryColor,
                    )
                }
                progress.remainingSeconds?.let { seconds ->
                    NewSettingsHelperText(
                        text = stringResource(R.string.update_download_eta, formatDownloadEta(seconds)),
                        color = NewSettingsDesign.TextSecondaryColor,
                    )
                }
                NewSettingsActionButton(
                    label = stringResource(R.string.update_cancel_download),
                    style = NewSettingsButtonStyle.Secondary,
                    onClick = onCancelDownload,
                )
            }
            UpdateUiState.Verifying -> {
                pendingUpdateInfo?.let { NewSettingsUpdateReleaseDetails(it) }
                Row(
                    modifier = Modifier.padding(horizontal = NewSettingsDesign.HelperTextPaddingHorizontal),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(NewSettingsDesign.HeaderSpacing),
                ) {
                    CircularProgressIndicator(
                        color = NewSettingsDesign.AccentColor,
                        modifier = Modifier.size(22.dp),
                    )
                    Text(
                        text = stringResource(R.string.update_verifying),
                        color = NewSettingsDesign.TextPrimaryColor,
                        fontSize = NewSettingsDesign.HelperTextSize,
                    )
                }
            }
            is UpdateUiState.ReadyToInstall -> {
                NewSettingsUpdateReleaseDetails(uiState.info)
                if (!canInstall) {
                    NewSettingsHelperText(
                        text = stringResource(R.string.launcher_update_install_permission_hint),
                        color = NewSettingsDesign.TextSecondaryColor,
                    )
                    NewSettingsActionButton(
                        label = stringResource(R.string.update_grant_install_permission),
                        style = NewSettingsButtonStyle.Secondary,
                        onClick = onGrantInstallPermission,
                    )
                }
                NewSettingsActionButton(
                    label = stringResource(R.string.update_install),
                    style = NewSettingsButtonStyle.Primary,
                    enabled = canInstall,
                    onClick = onInstallPrepared,
                )
            }
            is UpdateUiState.Error -> {
                NewSettingsHelperText(
                    text = resolveUpdateErrorMessage(uiState.message),
                    color = NewSettingsDesign.DangerColor,
                )
                uiState.cachedInfo?.let { NewSettingsUpdateReleaseDetails(it) }
                NewSettingsActionButton(
                    label = stringResource(R.string.update_retry_check),
                    style = NewSettingsButtonStyle.Secondary,
                    onClick = onRetryCheck,
                )
                if (uiState.cachedInfo != null) {
                    NewSettingsActionButton(
                        label = stringResource(R.string.update_download),
                        style = NewSettingsButtonStyle.Primary,
                        onClick = onDownload,
                    )
                }
            }
        }
    }
}

@Composable
private fun NewSettingsUpdateReleaseDetails(info: UpdateReleaseInfo) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(NewSettingsDesign.SubcategoryDescriptionTopPadding),
    ) {
        NewSettingsGroupTitle(
            title = stringResource(
                R.string.update_new_version,
                info.versionName,
                info.versionCode,
            ),
            modifier = Modifier.padding(horizontal = NewSettingsDesign.HelperTextPaddingHorizontal),
        )
        if ((info.apkSizeBytes != null) && (info.apkSizeBytes > 0L)) {
            NewSettingsHelperText(
                text = stringResource(
                    R.string.update_apk_size_mb,
                    formatApkSizeMegabytes(info.apkSizeBytes),
                ),
                color = NewSettingsDesign.TextSecondaryColor,
            )
        }
        if (info.publishedAt.isNotBlank()) {
            NewSettingsHelperText(
                text = stringResource(R.string.update_published_at, info.publishedAt),
                color = NewSettingsDesign.TextSecondaryColor,
            )
        }
        if (info.changelog.isNotBlank()) {
            NewSettingsGroupTitle(
                title = stringResource(R.string.update_changelog),
                modifier = Modifier.padding(horizontal = NewSettingsDesign.HelperTextPaddingHorizontal),
            )
            NewSettingsHelperText(
                text = info.changelog,
                color = NewSettingsDesign.TextSecondaryColor,
            )
        }
    }
}

/**
 * Renders an individual System setting inside the Favorites section.
 */
@Composable
internal fun RenderSystemNewSetting(
    settingId: String,
    showLocationContext: Boolean,
    onOpenRestoreBackupDialog: () -> Unit,
) {
    val context = LocalContext.current
    val res = LocalResources.current
    val scope = rememberCoroutineScope()
    val manager = remember(context) { SettingsManager(context) }
    val systemPrefix = stringResource(R.string.new_settings_category_system)

    fun descWithLocation(baseDesc: String? = null): String? = when {
        !showLocationContext -> baseDesc
        baseDesc.isNullOrBlank() -> systemPrefix
        else -> "$systemPrefix • $baseDesc"
    }

    when (settingId) {
        NEW_SETTING_SYSTEM_REBOOT_HU -> {
            val rebootAction = rememberHuRebootActionEnabled()
            val packageInfo = remember {
                context.packageManager.getPackageInfo(context.packageName, 0)
            }
            val currentVersionCode = remember {
                packageInfo.longVersionCode
            }
            NewSettingsActionButton(
                label = stringResource(R.string.button_reboot_hu),
                style = NewSettingsButtonStyle.Danger,
                enabled = rebootAction.enabled,
                settingId = NEW_SETTING_SYSTEM_REBOOT_HU,
                onClick = {
                    rebootAction.onUsed()
                    scope.launch {
                        manager.markHuRebootedAfterUpdate(currentVersionCode)
                        requestHeadUnitReboot(context)
                    }
                },
            )
        }

        NEW_SETTING_SYSTEM_AUTO_BACKUP -> {
            val autoBackupEnabled by manager.autoBackupEnabledFlow.collectAsStateWithLifecycle(initialValue = false)
            NewSettingsToggleRow(
                label = stringResource(R.string.settings_backup_auto_title),
                description = descWithLocation(stringResource(R.string.settings_backup_auto_desc)),
                active = autoBackupEnabled,
                settingId = NEW_SETTING_SYSTEM_AUTO_BACKUP,
                onClick = {
                    scope.launch {
                        manager.saveAutoBackupEnabled(!autoBackupEnabled)
                    }
                },
            )
        }

        NEW_SETTING_SYSTEM_BOOT_LOG -> {
            val bootLogRev by LauncherAppConfigStore.bootLogRevisionFlow.collectAsStateWithLifecycle()
            val bootLogEnabled = remember(context, bootLogRev) {
                LauncherAppConfigStore.bootLogEnabled(context)
            }
            NewSettingsToggleRow(
                label = stringResource(R.string.settings_boot_log_title),
                description = descWithLocation(stringResource(R.string.settings_boot_log_desc)),
                active = bootLogEnabled,
                settingId = NEW_SETTING_SYSTEM_BOOT_LOG,
                onClick = {
                    LauncherAppConfigStore.setBootLogEnabled(context, !bootLogEnabled)
                },
            )
        }

        NEW_SETTING_SYSTEM_CREATE_BACKUP -> {
            NewSettingsActionButton(
                label = stringResource(R.string.settings_backup_create_button),
                style = NewSettingsButtonStyle.Primary,
                settingId = NEW_SETTING_SYSTEM_CREATE_BACKUP,
                onClick = {
                    scope.launch {
                        LauncherBackupManager.createBackup(context)
                            .onSuccess { file ->
                                val msg = res.getString(
                                    R.string.settings_backup_created_success,
                                    file.name,
                                )
                                Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                            }
                            .onFailure { err ->
                                val msg = res.getString(
                                    R.string.new_settings_system_backup_create_error,
                                    err.message.orEmpty(),
                                )
                                Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                            }
                    }
                },
            )
        }

        NEW_SETTING_SYSTEM_RESTORE_BACKUP -> {
            NewSettingsActionButton(
                label = stringResource(R.string.settings_backup_restore_button),
                style = NewSettingsButtonStyle.Secondary,
                settingId = NEW_SETTING_SYSTEM_RESTORE_BACKUP,
                onClick = onOpenRestoreBackupDialog,
            )
        }

        NEW_SETTING_SYSTEM_USB_MOUNT -> {
            val usbMountEnabled by manager.usbMountEnabledFlow.collectAsStateWithLifecycle(initialValue = true)
            var isUsbHandlerHidden by remember {
                mutableStateOf(UsbMountManager.isUsbHandlerDisabledOrHidden(context))
            }
            LaunchedEffect(Unit) {
                while (isActive) {
                    isUsbHandlerHidden = UsbMountManager.isUsbHandlerDisabledOrHidden(context)
                    delay(2000L)
                }
            }
            NewSettingsToggleRow(
                label = stringResource(R.string.settings_usb_mount_switch_title),
                description = descWithLocation(stringResource(R.string.settings_usb_mount_switch_desc)),
                active = usbMountEnabled && isUsbHandlerHidden,
                enabled = isUsbHandlerHidden,
                settingId = NEW_SETTING_SYSTEM_USB_MOUNT,
                onClick = {
                    scope.launch {
                        manager.saveUsbMountEnabled(!usbMountEnabled)
                    }
                },
            )
        }

        NEW_SETTING_SYSTEM_USB_REMOUNT -> {
            var isRemounting by remember { mutableStateOf(false) }
            NewSettingsActionButton(
                label = if (isRemounting) {
                    stringResource(R.string.settings_usb_mount_remounting)
                } else {
                    stringResource(R.string.settings_usb_mount_remount_btn)
                },
                style = NewSettingsButtonStyle.Secondary,
                enabled = !isRemounting,
                settingId = NEW_SETTING_SYSTEM_USB_REMOUNT,
                onClick = {
                    if (!isRemounting) {
                        isRemounting = true
                        scope.launch {
                            val result = UsbMountManager.triggerManualRemount(context)
                            isRemounting = false
                            val msg = if (result.isSuccess) {
                                res.getString(R.string.settings_usb_mount_remount_ok)
                            } else {
                                res.getString(
                                    R.string.settings_usb_mount_remount_fail,
                                    result.exceptionOrNull()?.message ?: "",
                                )
                            }
                            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                        }
                    }
                },
            )
        }

        NEW_SETTING_SYSTEM_SET_BLACK_WALLPAPER -> {
            NewSettingsActionButton(
                label = stringResource(R.string.launcher_system_wallpaper_set_button),
                style = NewSettingsButtonStyle.Primary,
                settingId = NEW_SETTING_SYSTEM_SET_BLACK_WALLPAPER,
                onClick = {
                    BlankWallpaperService.setSystemBlackWallpaper(context)
                },
            )
        }

        NEW_SETTING_SYSTEM_OPEN_WALLPAPER_SETTINGS -> {
            NewSettingsActionButton(
                label = stringResource(R.string.launcher_system_wallpaper_settings_button),
                style = NewSettingsButtonStyle.Secondary,
                settingId = NEW_SETTING_SYSTEM_OPEN_WALLPAPER_SETTINGS,
                onClick = {
                    BlankWallpaperService.openSystemWallpaperSettings(context)
                },
            )
        }

        NEW_SETTING_SYSTEM_UPDATE_CHECK -> {
            val vm: UpdateViewModel = viewModel(
                factory = UpdateViewModelFactory(
                    context.applicationContext as Application,
                    manager,
                ),
            )
            val updateCheckEnabled by vm.updateCheckEnabled.collectAsStateWithLifecycle()
            NewSettingsToggleRow(
                label = stringResource(R.string.settings_update_check_enabled_title),
                description = descWithLocation(stringResource(R.string.settings_update_check_enabled_desc)),
                active = updateCheckEnabled,
                settingId = NEW_SETTING_SYSTEM_UPDATE_CHECK,
                onClick = {
                    vm.saveUpdateCheckEnabled(!updateCheckEnabled)
                },
            )
        }

        NEW_SETTING_SYSTEM_UPDATE_CHANNEL -> {
            val vm: UpdateViewModel = viewModel(
                factory = UpdateViewModelFactory(
                    context.applicationContext as Application,
                    manager,
                ),
            )
            val updateChannel by vm.updateChannel.collectAsStateWithLifecycle()
            NewSettingsOptionGroup(
                title = stringResource(R.string.settings_update_channel_title),
                description = descWithLocation(stringResource(R.string.settings_update_channel_desc)),
                options = listOf(
                    NewSettingsOption(
                        value = UpdateChannel.RELEASE,
                        label = stringResource(R.string.update_channel_release),
                    ),
                    NewSettingsOption(
                        value = UpdateChannel.DEVELOPMENT,
                        label = stringResource(R.string.update_channel_development),
                    ),
                ),
                selectedValue = updateChannel,
                settingId = NEW_SETTING_SYSTEM_UPDATE_CHANNEL,
                onSelect = { channel ->
                    vm.saveUpdateChannel(channel)
                },
            )
        }

        NEW_SETTING_SYSTEM_CHECK_UPDATES_NOW -> {
            val vm: UpdateViewModel = viewModel(
                factory = UpdateViewModelFactory(
                    context.applicationContext as Application,
                    manager,
                ),
            )
            NewSettingsActionButton(
                label = stringResource(R.string.settings_update_check_button),
                style = NewSettingsButtonStyle.Primary,
                settingId = NEW_SETTING_SYSTEM_CHECK_UPDATES_NOW,
                onClick = {
                    vm.checkForUpdate(force = true)
                },
            )
        }
    }
}

@Composable
private fun resolveUpdateErrorMessage(raw: String): String = when {
    raw == "network_unavailable" ->
        "Ошибка сети: нет подключения к интернету на устройстве"

    raw == "Update source URL is not configured" ->
        "Ошибка конфигурации: URL источника обновлений не настроен"

    raw == "APK checksum mismatch" ->
        stringResource(R.string.update_error_verify_checksum)

    raw == "APK package name mismatch" ->
        stringResource(R.string.update_error_verify_package)

    raw == "APK signing certificate mismatch" ->
        stringResource(R.string.update_error_verify_signature)

    raw.startsWith("No update entry for flavor", ignoreCase = true) ->
        "На сервере нет данных для версии: ${raw.substringAfter("flavor ").trim()}"

    raw.contains("UnknownHostException", ignoreCase = true) ||
        raw.contains("Unable to resolve host", ignoreCase = true) ->
        "Ошибка подключения: не удалось разрешить имя сервера (${raw.substringAfter(": ").ifEmpty { raw }})"

    raw.contains("SocketTimeoutException", ignoreCase = true) ||
        raw.contains("timeout", ignoreCase = true) ->
        "Ошибка подключения: превышено время ожидания сервера ($raw)"

    raw.contains("ConnectException", ignoreCase = true) ||
        raw.contains("Failed to connect", ignoreCase = true) ->
        "Ошибка подключения: не удалось соединиться с сервером ($raw)"

    raw.contains("HTTP 404", ignoreCase = true) ->
        "Ошибка сервера: файл не найден (HTTP 404). Проверьте наличие version.json в Облаке Mail.ru"

    raw.contains("HTTP 403", ignoreCase = true) ->
        "Ошибка сервера: доступ к папке запрещён (HTTP 403)"

    raw.contains("HTTP", ignoreCase = true) ->
        "Ошибка сервера: $raw"

    else ->
        stringResource(R.string.update_error_generic, raw)
}
