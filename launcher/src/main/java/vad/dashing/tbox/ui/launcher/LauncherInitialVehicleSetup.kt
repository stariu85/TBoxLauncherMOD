package vad.dashing.tbox.ui.launcher

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import vad.dashing.tbox.GearboxType
import vad.dashing.tbox.R
import vad.dashing.tbox.ui.rememberWrappedOnClick
import vad.dashing.tbox.ui.theme.tboxButton
import vad.dashing.tbox.ui.theme.tboxHeadline

internal object LauncherInitialVehicleSetupPolicy {
    fun shouldShow(
        firstInstallTimeMs: Long,
        lastUpdateTimeMs: Long,
        setupCompleted: Boolean,
    ): Boolean = !setupCompleted && firstInstallTimeMs == lastUpdateTimeMs
}

@Composable
internal fun LauncherInitialVehicleSetupDialog(
    onCompleted: () -> Unit,
) {
    val context = LocalContext.current
    var visible by remember {
        mutableStateOf(LauncherAppConfigStore.initialVehicleSetupRequired(context))
    }
    var selectedGearbox by remember {
        mutableStateOf(LauncherAppConfigStore.gearboxType(context))
    }
    var selectedCruiseType by remember {
        mutableIntStateOf(LauncherAppConfigStore.cruiseType(context))
    }

    if (!visible) return

    LauncherDarkAlertDialog(
        onDismissRequest = {},
        properties = DialogProperties(
            dismissOnBackPress = false,
            dismissOnClickOutside = false,
        ),
        title = {
            Text(
                text = stringResource(R.string.launcher_initial_vehicle_setup_title),
                style = MaterialTheme.typography.tboxHeadline,
                color = LauncherColors.TextPrimary,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(
                    text = stringResource(R.string.launcher_initial_vehicle_setup_welcome),
                    color = LauncherColors.TextPrimary,
                    fontSize = 14.sp,
                )
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = stringResource(R.string.launcher_gearbox_type_title),
                        color = LauncherColors.TextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        LauncherSettingsOptionButton(
                            text = "7DCT",
                            selected = selectedGearbox == GearboxType.DCT_7,
                            onClick = { selectedGearbox = GearboxType.DCT_7 },
                            modifier = Modifier.weight(1f),
                        )
                        LauncherSettingsOptionButton(
                            text = "6DCT",
                            selected = selectedGearbox == GearboxType.DCT_6,
                            onClick = { selectedGearbox = GearboxType.DCT_6 },
                            modifier = Modifier.weight(1f),
                        )
                        LauncherSettingsOptionButton(
                            text = "Manual",
                            selected = selectedGearbox == GearboxType.MANUAL,
                            onClick = { selectedGearbox = GearboxType.MANUAL },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = stringResource(R.string.launcher_cruise_type_title),
                        color = LauncherColors.TextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        LauncherSettingsOptionButton(
                            text = stringResource(R.string.launcher_cruise_type_adaptive),
                            selected = selectedCruiseType == CRUISE_TYPE_ADAPTIVE,
                            onClick = { selectedCruiseType = CRUISE_TYPE_ADAPTIVE },
                            modifier = Modifier.weight(1f),
                        )
                        LauncherSettingsOptionButton(
                            text = stringResource(R.string.launcher_cruise_type_conventional),
                            selected = selectedCruiseType == CRUISE_TYPE_CONVENTIONAL,
                            onClick = { selectedCruiseType = CRUISE_TYPE_CONVENTIONAL },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = rememberWrappedOnClick {
                    LauncherAppConfigStore.completeInitialVehicleSetup(
                        context = context,
                        gearboxType = selectedGearbox,
                        cruiseType = selectedCruiseType,
                    )
                    visible = false
                    onCompleted()
                },
            ) {
                Text(
                    text = stringResource(R.string.launcher_initial_vehicle_setup_continue),
                    color = LauncherColors.AccentCyan,
                    style = MaterialTheme.typography.tboxButton,
                )
            }
        },
    )
}
