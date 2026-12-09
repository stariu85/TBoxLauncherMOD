package vad.dashing.tbox.ui.launcher

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import vad.dashing.tbox.R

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
    NewSettingsSectionCard(compact = true) {
        RenderConnectivityNewSetting(
            settingId = NEW_SETTING_CONNECTIVITY_WIFI,
            showLocationContext = false,
        )
        LauncherWifiApBlock()
        RenderConnectivityNewSetting(
            settingId = NEW_SETTING_CONNECTIVITY_BLUETOOTH,
            showLocationContext = false,
        )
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
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_vs_wifi) +
                    (systemSettings.wifiSsid?.let { " · $it" } ?: ""),
                description = descWithLocation(),
                active = systemSettings.wifiEnabled,
                settingId = settingId,
                onClick = { systemSettings.applyWifiEnabled(!systemSettings.wifiEnabled) },
            )
        }

        NEW_SETTING_CONNECTIVITY_BLUETOOTH -> {
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_vs_bluetooth) +
                    (systemSettings.bluetoothName?.let { " · $it" } ?: ""),
                description = descWithLocation(),
                active = systemSettings.bluetoothEnabled,
                settingId = settingId,
                onClick = { systemSettings.applyBluetoothEnabled(!systemSettings.bluetoothEnabled) },
            )
        }
    }
}
