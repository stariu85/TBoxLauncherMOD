package vad.dashing.tbox.ui.launcher

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Settings
import android.util.Log
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import vad.dashing.tbox.DclLogRecorder
import vad.dashing.tbox.MediaControlNotificationListenerService
import vad.dashing.tbox.R
import vad.dashing.tbox.phone.PhoneDialCallActivity
import vad.dashing.tbox.phone.hasCallPhonePermission
import vad.dashing.tbox.ui.rememberWrappedOnClick
import vad.dashing.tbox.ui.theme.tboxBody
import vad.dashing.tbox.ui.theme.tboxButton
import vad.dashing.tbox.ui.theme.tboxHeadline
import vad.dashing.tbox.update.DclInstallManager
import vad.dashing.tbox.update.InstallPermissionHelper

internal enum class LauncherStartupPermission(
    @StringRes val titleRes: Int,
    @StringRes val descriptionRes: Int,
) {
    WRITE_SETTINGS(
        R.string.launcher_permission_write_settings_title,
        R.string.launcher_permission_write_settings_desc,
    ),
    SECURE_SETTINGS(
        R.string.launcher_permission_secure_settings_title,
        R.string.launcher_permission_secure_settings_desc,
    ),
    ACTIVITY_STACKS(
        R.string.launcher_permission_activity_stacks_title,
        R.string.launcher_permission_activity_stacks_desc,
    ),
    ACTIVITY_EMBEDDING(
        R.string.launcher_permission_activity_embedding_title,
        R.string.launcher_permission_activity_embedding_desc,
    ),
    READ_LOGS(
        R.string.launcher_permission_read_logs_title,
        R.string.launcher_permission_read_logs_desc,
    ),
    OVERLAY(
        R.string.launcher_permission_overlay_title,
        R.string.launcher_permission_overlay_desc,
    ),
    INSTALL_PACKAGES(
        R.string.launcher_permission_install_packages_title,
        R.string.launcher_permission_install_packages_desc,
    ),
    LOCATION(
        R.string.launcher_permission_location_title,
        R.string.launcher_permission_location_desc,
    ),
    NOTIFICATIONS(
        R.string.launcher_permission_notifications_title,
        R.string.launcher_permission_notifications_desc,
    ),
    STORAGE(
        R.string.launcher_permission_storage_title,
        R.string.launcher_permission_storage_desc,
    ),
    CALL_PHONE(
        R.string.launcher_permission_call_phone_title,
        R.string.launcher_permission_call_phone_desc,
    ),
}

internal object LauncherStartupPermissionChecker {
    fun missing(context: Context): List<LauncherStartupPermission> =
        LauncherStartupPermission.entries.filterNot { permission ->
            when (permission) {
                LauncherStartupPermission.WRITE_SETTINGS ->
                    HeadUnitDayNightMapping.usesAdayoKeys() || Settings.System.canWrite(context)
                LauncherStartupPermission.SECURE_SETTINGS -> hasPermission(
                    context,
                    Manifest.permission.WRITE_SECURE_SETTINGS,
                )
                LauncherStartupPermission.ACTIVITY_STACKS -> hasPermission(
                    context,
                    "android.permission.MANAGE_ACTIVITY_STACKS",
                )
                LauncherStartupPermission.ACTIVITY_EMBEDDING -> hasPermission(
                    context,
                    "android.permission.ACTIVITY_EMBEDDING",
                )
                LauncherStartupPermission.READ_LOGS -> hasPermission(
                    context,
                    Manifest.permission.READ_LOGS,
                )
                LauncherStartupPermission.OVERLAY -> Settings.canDrawOverlays(context)
                LauncherStartupPermission.INSTALL_PACKAGES ->
                    InstallPermissionHelper.canInstallPackages(context)
                LauncherStartupPermission.LOCATION -> hasLocationPermission(context)
                LauncherStartupPermission.NOTIFICATIONS -> isNotificationListenerEnabled(
                    context,
                    ComponentName(context, MediaControlNotificationListenerService::class.java),
                )
                LauncherStartupPermission.STORAGE -> DclLogRecorder.hasStoragePermission(context)
                LauncherStartupPermission.CALL_PHONE -> hasCallPhonePermission(context)
            }
        }

    private fun hasPermission(context: Context, permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
}

internal object LauncherStartupPermissionPolicy {
    fun shouldShow(
        initialVehicleSetupPending: Boolean,
        dismissed: Boolean,
        missingPermissionCount: Int,
    ): Boolean = !initialVehicleSetupPending && !dismissed && missingPermissionCount > 0
}

@Composable
internal fun LauncherStartupPermissionsDialog(
    initialVehicleSetupPending: Boolean,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    var refreshRevision by remember { mutableIntStateOf(0) }
    var dismissed by remember { mutableStateOf(false) }
    var downloading by remember { mutableStateOf(false) }
    var errorMessageRes by remember { mutableStateOf<Int?>(null) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refreshRevision++
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val missingPermissions = remember(context, refreshRevision, initialVehicleSetupPending) {
        LauncherStartupPermissionChecker.missing(context)
    }
    val dclInstalled = remember(context, refreshRevision, initialVehicleSetupPending) {
        DclInstallManager.isInstalled(context, forceRefresh = true)
    }
    val visible = LauncherStartupPermissionPolicy.shouldShow(
        initialVehicleSetupPending = initialVehicleSetupPending,
        dismissed = dismissed,
        missingPermissionCount = missingPermissions.size,
    )
    if (!visible) return

    LauncherDarkAlertDialog(
        onDismissRequest = {
            if (!downloading) dismissed = true
        },
        title = {
            Text(
                text = stringResource(R.string.launcher_startup_permissions_title),
                style = MaterialTheme.typography.tboxHeadline,
                color = LauncherColors.TextPrimary,
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = stringResource(R.string.launcher_startup_permissions_body),
                    style = MaterialTheme.typography.tboxBody,
                    color = LauncherColors.TextPrimary,
                )
                missingPermissions.forEach { permission ->
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stringResource(permission.titleRes),
                                color = LauncherColors.TextPrimary,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.weight(1f),
                            )
                            if (permission == LauncherStartupPermission.CALL_PHONE) {
                                TextButton(
                                    onClick = rememberWrappedOnClick {
                                        PhoneDialCallActivity.startPermissionRequest(context)
                                    },
                                ) {
                                    Text(
                                        text = stringResource(R.string.launcher_permission_request_action),
                                        color = LauncherColors.AccentCyan,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                            }
                        }
                        Text(
                            text = stringResource(permission.descriptionRes),
                            color = LauncherColors.TextSecondary,
                            fontSize = 12.sp,
                        )
                    }
                }
                Text(
                    text = stringResource(R.string.launcher_dclinstall_explanation),
                    style = MaterialTheme.typography.tboxBody,
                    color = LauncherColors.TextPrimary,
                )
                errorMessageRes?.let { messageRes ->
                    Text(
                        text = stringResource(messageRes),
                        style = MaterialTheme.typography.tboxBody,
                        color = LauncherColors.WarningRed,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !downloading,
                onClick = rememberWrappedOnClick {
                    errorMessageRes = null
                    if (dclInstalled) {
                        if (!DclInstallManager.open(context)) {
                            errorMessageRes = R.string.launcher_dclinstall_open_error
                        }
                    } else if (!InstallPermissionHelper.canInstallPackages(context)) {
                        errorMessageRes = R.string.launcher_dclinstall_install_permission_hint
                        launchSystemSettingsInFreeform(
                            context,
                            InstallPermissionHelper.createUnknownSourcesSettingsIntent(context),
                        )
                    } else {
                        scope.launch {
                            downloading = true
                            try {
                                DclInstallManager.downloadAndInstall(context)
                            } catch (error: CancellationException) {
                                throw error
                            } catch (error: Exception) {
                                Log.e("LauncherPermissions", "DCLinstall download failed", error)
                                errorMessageRes = R.string.launcher_dclinstall_download_error
                            } finally {
                                downloading = false
                            }
                        }
                    }
                },
            ) {
                Text(
                    text = stringResource(
                        when {
                            downloading -> R.string.launcher_dclinstall_downloading
                            dclInstalled -> R.string.launcher_dclinstall_open
                            else -> R.string.launcher_dclinstall_download_install
                        },
                    ),
                    color = LauncherColors.AccentCyan,
                    style = MaterialTheme.typography.tboxButton,
                )
            }
        },
        dismissButton = {
            TextButton(
                enabled = !downloading,
                onClick = { dismissed = true },
            ) {
                Text(
                    text = stringResource(R.string.update_reboot_hu_later),
                    color = LauncherColors.TextSecondary,
                    style = MaterialTheme.typography.tboxButton,
                )
            }
        },
    )
}
