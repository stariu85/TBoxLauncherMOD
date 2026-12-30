package vad.dashing.tbox.ui.launcher

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import vad.dashing.tbox.LauncherHomeActivityHolder
import vad.dashing.tbox.R
import vad.dashing.tbox.connectivity.BluetoothBondedDevice
import vad.dashing.tbox.connectivity.BluetoothController
import vad.dashing.tbox.connectivity.ConnectivityActionResult
import vad.dashing.tbox.connectivity.WifiStaController
import vad.dashing.tbox.connectivity.WifiStaSsid
import vad.dashing.tbox.ui.rememberWrappedOnClick

internal const val NEW_SETTING_CONNECTIVITY_WIFI = "connectivity_wifi"
internal const val NEW_SETTING_CONNECTIVITY_BLUETOOTH = "connectivity_bluetooth"

private val CONNECTIVITY_NEW_SETTING_IDS = setOf(
    NEW_SETTING_CONNECTIVITY_WIFI,
    NEW_SETTING_CONNECTIVITY_BLUETOOTH,
)

internal fun isConnectivityNewSettingId(settingId: String): Boolean =
    settingId in CONNECTIVITY_NEW_SETTING_IDS

@Composable
internal fun NewSettingsConnectivitySection() {
    val context = LocalContext.current
    val systemSettings = rememberLauncherSystemSettings(context)
    val scope = rememberCoroutineScope()

    var wifiRefreshTick by remember { mutableIntStateOf(0) }
    var savedSsids by remember { mutableStateOf<List<String>>(emptyList()) }
    var wifiFeedback by remember { mutableStateOf<ConnectivityActionResult?>(null) }

    var btRefreshTick by remember { mutableIntStateOf(0) }
    var bondedDevices by remember { mutableStateOf<List<BluetoothBondedDevice>>(emptyList()) }
    var btFeedback by remember { mutableStateOf<ConnectivityActionResult?>(null) }

    LaunchedEffect(wifiRefreshTick, systemSettings.wifiEnabled, systemSettings.wifiAssociated) {
        savedSsids = withContext(Dispatchers.IO) {
            WifiStaController.savedSsids(context)
        }
    }

    LaunchedEffect(
        btRefreshTick,
        systemSettings.bluetoothEnabled,
        systemSettings.bluetoothCanToggle,
        systemSettings.bluetoothConnectedDevices,
    ) {
        bondedDevices = withContext(Dispatchers.IO) {
            BluetoothController.bondedDevices()
        }
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(NewSettingsDesign.ContentSectionSpacing),
    ) {
        NewSettingsSectionCard(compact = true) {
            RenderConnectivityNewSetting(
                settingId = NEW_SETTING_CONNECTIVITY_WIFI,
                showLocationContext = false,
            )

            ConnectivitySubPanel(
                title = stringResource(R.string.connectivity_wifi_saved_title),
                onRefresh = {
                    systemSettings.refresh()
                    wifiRefreshTick++
                },
                onOpenSystemSettings = {
                    openSystemConnectivitySettings(context, Settings.ACTION_WIFI_SETTINGS)
                },
            ) {
                if (systemSettings.wifiAssociated) {
                    NewSettingsActionButton(
                        label = stringResource(R.string.connectivity_action_disconnect) +
                            (systemSettings.wifiSsid?.let { " · $it" } ?: ""),
                        enabled = !systemSettings.wifiBusy && !systemSettings.wifiToggling,
                        onClick = {
                            scope.launch {
                                val res = withContext(Dispatchers.IO) {
                                    WifiStaController.disconnectCurrent(context)
                                }
                                wifiFeedback = res
                                wifiRefreshTick++
                            }
                        },
                    )
                }

                if (savedSsids.isEmpty()) {
                    NewSettingsHelperText(
                        text = stringResource(R.string.connectivity_wifi_saved_empty),
                    )
                } else {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        savedSsids.forEach { ssid ->
                            val isActive = systemSettings.wifiAssociated &&
                                WifiStaSsid.matches(systemSettings.wifiSsid, ssid)
                            val rowEnabled = !systemSettings.wifiBusy && !systemSettings.wifiToggling
                            ConnectivityListItemRow(
                                title = ssid,
                                subtitle = if (isActive) {
                                    stringResource(
                                        R.string.connectivity_wifi_connected_signal,
                                        ssid,
                                        systemSettings.wifiSignalLevel,
                                    )
                                } else {
                                    null
                                },
                                active = isActive,
                                enabled = rowEnabled,
                                actionLabel = stringResource(
                                    if (isActive) R.string.connectivity_action_disconnect
                                    else R.string.connectivity_action_connect,
                                ),
                                onActionClick = {
                                    scope.launch {
                                        val res = withContext(Dispatchers.IO) {
                                            if (isActive) {
                                                WifiStaController.disconnectCurrent(context)
                                            } else {
                                                WifiStaController.connectToSaved(context, ssid)
                                            }
                                        }
                                        wifiFeedback = res
                                        wifiRefreshTick++
                                    }
                                },
                            )
                        }
                    }
                }

                NewSettingsHelperText(
                    text = stringResource(R.string.connectivity_wifi_saved_hint),
                )
                wifiFeedback?.let { result ->
                    ConnectivityFeedbackText(result)
                }
            }

            LauncherWifiApBlock()
        }

        NewSettingsSectionCard(compact = true) {
            RenderConnectivityNewSetting(
                settingId = NEW_SETTING_CONNECTIVITY_BLUETOOTH,
                showLocationContext = false,
            )

            if (!systemSettings.bluetoothCanToggle) {
                // Settings can be hosted in an overlay without ActivityResultRegistryOwner,
                // so open app details instead of calling rememberLauncherForActivityResult.
                NewSettingsInfoBanner(
                    title = stringResource(R.string.launcher_vs_bluetooth),
                    message = stringResource(R.string.connectivity_bt_permission_banner),
                    accentColor = NewSettingsDesign.WarningColor,
                )
                NewSettingsActionButton(
                    label = stringResource(R.string.connectivity_action_open_app_permissions),
                    style = NewSettingsButtonStyle.Primary,
                    onClick = { openAppDetailsSettings(context) },
                )
            }

            ConnectivitySubPanel(
                title = stringResource(R.string.connectivity_bt_paired_title),
                onRefresh = {
                    systemSettings.refresh()
                    btRefreshTick++
                },
                onOpenSystemSettings = {
                    openSystemConnectivitySettings(context, Settings.ACTION_BLUETOOTH_SETTINGS)
                },
            ) {
                if (!systemSettings.bluetoothEnabled && systemSettings.bluetoothCanToggle) {
                    NewSettingsHelperText(
                        text = stringResource(R.string.connectivity_bt_radio_off_hint),
                    )
                }

                if (bondedDevices.isEmpty()) {
                    NewSettingsHelperText(
                        text = stringResource(R.string.connectivity_bt_paired_empty),
                    )
                } else {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        bondedDevices.forEach { device ->
                            val isConnected = systemSettings.bluetoothEnabled &&
                                systemSettings.bluetoothConnectedDevices.any {
                                    it.address.equals(device.address, ignoreCase = true)
                                }
                            val canAct = !systemSettings.bluetoothBusy &&
                                !systemSettings.bluetoothToggling &&
                                systemSettings.bluetoothEnabled &&
                                systemSettings.bluetoothCanToggle
                            ConnectivityListItemRow(
                                title = device.name,
                                subtitle = if (isConnected) {
                                    "${stringResource(R.string.connectivity_status_connected)} · ${device.address}"
                                } else {
                                    device.address
                                },
                                active = isConnected,
                                enabled = canAct,
                                actionLabel = stringResource(
                                    if (isConnected) R.string.connectivity_action_disconnect
                                    else R.string.connectivity_action_connect,
                                ),
                                onActionClick = {
                                    scope.launch {
                                        val res = withContext(Dispatchers.IO) {
                                            if (isConnected) {
                                                BluetoothController.disconnect(context, device.address)
                                            } else {
                                                BluetoothController.connect(context, device.address)
                                            }
                                        }
                                        btFeedback = res
                                        btRefreshTick++
                                    }
                                },
                            )
                        }
                    }
                }

                NewSettingsHelperText(
                    text = stringResource(R.string.connectivity_bt_paired_hint),
                )
                btFeedback?.let { result ->
                    ConnectivityFeedbackText(result)
                }
            }
        }
    }
}

@Composable
internal fun RenderConnectivityNewSetting(
    settingId: String,
    showLocationContext: Boolean,
) {
    val context = LocalContext.current
    val systemSettings = rememberLauncherSystemSettings(context)
    val locationPrefix = stringResource(R.string.new_settings_category_connectivity)

    fun descWithLocation(base: String? = null): String? = when {
        !showLocationContext -> base
        base.isNullOrBlank() -> locationPrefix
        else -> "$locationPrefix\n$base"
    }

    when (settingId) {
        NEW_SETTING_CONNECTIVITY_WIFI -> {
            val statusText = when {
                systemSettings.wifiToggling -> stringResource(R.string.connectivity_status_toggling)
                !systemSettings.wifiEnabled -> stringResource(R.string.connectivity_status_off)
                systemSettings.wifiAssociated && !systemSettings.wifiSsid.isNullOrBlank() ->
                    stringResource(
                        R.string.connectivity_wifi_connected_signal,
                        systemSettings.wifiSsid.orEmpty(),
                        systemSettings.wifiSignalLevel,
                    )
                else -> stringResource(R.string.connectivity_wifi_not_connected)
            }
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_vs_wifi) +
                    (systemSettings.wifiSsid?.takeIf { systemSettings.wifiAssociated }?.let { " · $it" } ?: ""),
                description = descWithLocation(statusText),
                active = systemSettings.wifiEnabled,
                enabled = !systemSettings.wifiToggling,
                settingId = settingId,
                onClick = { systemSettings.applyWifiEnabled(!systemSettings.wifiEnabled) },
            )
        }

        NEW_SETTING_CONNECTIVITY_BLUETOOTH -> {
            val connectedLabel = systemSettings.bluetoothConnectedDevices
                .joinToString(", ") { it.name }
                .takeIf { it.isNotBlank() }
            val statusText = when {
                !systemSettings.bluetoothCanToggle ->
                    stringResource(R.string.connectivity_bt_permission_missing)
                systemSettings.bluetoothToggling ->
                    stringResource(R.string.connectivity_status_toggling)
                !systemSettings.bluetoothEnabled ->
                    stringResource(R.string.connectivity_status_off)
                connectedLabel != null ->
                    "${stringResource(R.string.connectivity_status_connected)}: $connectedLabel"
                !systemSettings.bluetoothName.isNullOrBlank() ->
                    "${stringResource(R.string.connectivity_status_on)} · ${systemSettings.bluetoothName}"
                else ->
                    stringResource(R.string.connectivity_status_on)
            }
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_vs_bluetooth) +
                    (connectedLabel?.let { " · $it" }
                        ?: systemSettings.bluetoothName?.let { " · $it" }
                        ?: ""),
                description = descWithLocation(statusText),
                active = systemSettings.bluetoothEnabled,
                enabled = !systemSettings.bluetoothToggling && systemSettings.bluetoothCanToggle,
                settingId = settingId,
                onClick = { systemSettings.applyBluetoothEnabled(!systemSettings.bluetoothEnabled) },
            )
        }
    }
}

@Composable
private fun ConnectivitySubPanel(
    title: String,
    onRefresh: () -> Unit,
    onOpenSystemSettings: () -> Unit,
    content: @Composable () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(NewSettingsDesign.ControlRowCornerRadius))
            .background(NewSettingsDesign.resolvedCardElevatedColor())
            .padding(
                horizontal = NewSettingsDesign.ControlRowPaddingHorizontal,
                vertical = NewSettingsDesign.ControlRowPaddingVertical + 4.dp,
            ),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = title,
                color = NewSettingsDesign.TextPrimaryColor,
                fontSize = NewSettingsDesign.GroupTitleSize,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            ConnectivityCompactButton(
                label = stringResource(R.string.connectivity_action_refresh),
                onClick = onRefresh,
            )
            ConnectivityCompactButton(
                label = stringResource(R.string.connectivity_action_system_settings),
                onClick = onOpenSystemSettings,
            )
        }
        content()
    }
}

@Composable
private fun ConnectivityListItemRow(
    title: String,
    subtitle: String?,
    active: Boolean,
    enabled: Boolean,
    actionLabel: String,
    onActionClick: () -> Unit,
) {
    val shape = RoundedCornerShape(NewSettingsDesign.ControlRowCornerRadius)
    val bgColor = if (active) {
        NewSettingsDesign.SelectedTintColor
    } else {
        NewSettingsDesign.resolvedCardColor()
    }
    val borderColor = if (active) {
        NewSettingsDesign.AccentColor.copy(alpha = 0.65f)
    } else {
        NewSettingsDesign.BorderColor
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(bgColor)
            .border(1.dp, borderColor, shape)
            .then(if (enabled) Modifier.clickable(onClick = onActionClick) else Modifier)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = if (active) NewSettingsDesign.AccentColor else NewSettingsDesign.TextPrimaryColor,
                fontSize = NewSettingsDesign.OptionChipTextSize,
                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Spacer(modifier = Modifier.padding(top = 2.dp))
                Text(
                    text = subtitle,
                    color = NewSettingsDesign.TextMutedColor,
                    fontSize = NewSettingsDesign.HelperTextSize,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        ConnectivityCompactButton(
            label = actionLabel,
            primary = !active,
            enabled = enabled,
            onClick = onActionClick,
        )
    }
}

@Composable
private fun ConnectivityCompactButton(
    label: String,
    onClick: () -> Unit,
    primary: Boolean = false,
    enabled: Boolean = true,
) {
    val wrappedOnClick = rememberWrappedOnClick(onClick)
    val shape = RoundedCornerShape(10.dp)
    val bg = when {
        !enabled -> NewSettingsDesign.resolvedSurfaceColor()
        primary -> NewSettingsDesign.AccentColor
        else -> NewSettingsDesign.resolvedCardColor()
    }
    val fg = when {
        !enabled -> NewSettingsDesign.TextMutedColor
        primary -> NewSettingsDesign.OnAccentColor
        else -> NewSettingsDesign.TextPrimaryColor
    }
    Box(
        modifier = Modifier
            .heightIn(min = 38.dp)
            .clip(shape)
            .background(bg)
            .border(
                width = 1.dp,
                color = if (primary && enabled) NewSettingsDesign.AccentColor else NewSettingsDesign.BorderColor,
                shape = shape,
            )
            .then(if (enabled) Modifier.clickable(onClick = wrappedOnClick) else Modifier)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = fg,
            fontSize = NewSettingsDesign.HelperTextSize,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ConnectivityFeedbackText(result: ConnectivityActionResult) {
    val color = if (result.success) {
        NewSettingsDesign.SuccessColor
    } else {
        NewSettingsDesign.DangerColor
    }
    NewSettingsHelperText(text = result.message, color = color)
}

internal fun openSystemSettingsActionOnDesktop(context: Context, action: String) {
    val intent = Intent(action)
    val resolved = intent.resolveActivity(context.packageManager)
    if (resolved != null && LauncherVirtualDisplayManager.isVirtualDisplayModeEffective(context)) {
        val launchedInVd = runCatching {
            LauncherVirtualDisplayManager.launchSingleApp(
                context = context,
                packageName = resolved.packageName,
                componentName = resolved.flattenToString(),
                fullWidth = false,
            )
        }.getOrDefault(false)
        if (launchedInVd) return
    }
    launchSystemSettingsInFreeform(context, intent)
}

internal fun openSystemConnectivitySettings(context: Context, action: String) {
    val hostContext = LauncherHomeActivityHolder.instance ?: context
    val settingsOpen = LauncherNewSettingsOverlayWindow.isShowing() ||
        LauncherVehicleSettingsOverlayWindow.isShowing() ||
        LauncherVehicleSettingsWindow.isShowing() ||
        LauncherVehicleSettingsUiState.open
    if (settingsOpen) {
        closeVehicleSettingsOverlay(
            context = hostContext,
            restoreHiddenApps = false,
            clearSavedApps = true,
        )
    }
    openSystemSettingsActionOnDesktop(hostContext, action)
}

private fun openAppDetailsSettings(context: Context) {
    runCatching {
        context.startActivity(
            Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", context.packageName, null),
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}
