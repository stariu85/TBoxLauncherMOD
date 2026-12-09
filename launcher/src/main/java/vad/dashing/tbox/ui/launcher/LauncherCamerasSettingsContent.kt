package vad.dashing.tbox.ui.launcher

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import vad.dashing.tbox.R
import vad.dashing.tbox.camd.CamdCameraRepository
import vad.dashing.tbox.camd.CamdConnectionStatus
import vad.dashing.tbox.mbcan.TurnSignalSide

@Composable
fun LauncherCamerasSettingsContent(
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val status by CamdCameraRepository.status.collectAsStateWithLifecycle()
    val isInstalled = status !is CamdConnectionStatus.NotInstalled
    val activeCamera by CamdCameraRepository.activeTurnSignalCamera.collectAsStateWithLifecycle()
    val activeSide by CamdCameraRepository.activeTurnSignalSideFlow.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        CamdCameraRepository.refreshStatus(context)
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OutlinedButton(
                modifier = Modifier.weight(1f),
                onClick = {
                    CamdCameraRepository.toggleDesktopCameras(context)
                },
                enabled = isInstalled,
            ) {
                Text(
                    text = stringResource(R.string.camd_test_desktop_cameras_btn),
                    fontSize = 13.sp,
                    color = if (isInstalled) LauncherColors.AccentCyan else LauncherColors.TextMuted,
                )
            }
            OutlinedButton(
                modifier = Modifier.weight(1f),
                onClick = {
                    scope.launch {
                        CamdCameraRepository.closeAll(context)
                    }
                },
                enabled = isInstalled,
            ) {
                Text(
                    text = stringResource(R.string.camd_close_all_cameras_btn),
                    fontSize = 13.sp,
                    color = if (isInstalled) LauncherColors.TextPrimary else LauncherColors.TextMuted,
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val isLeftActive =
                activeSide == TurnSignalSide.Left || activeCamera == CamdCameraRepository.CAMERA_ID_LEFT
            OutlinedButton(
                modifier = Modifier.weight(1f),
                onClick = {
                    CamdCameraRepository.testSideCamera(context, CamdCameraRepository.CAMERA_ID_LEFT)
                },
                enabled = isInstalled,
            ) {
                Text(
                    text = stringResource(R.string.camd_test_side_left_btn),
                    fontSize = 13.sp,
                    color = if (isLeftActive) Color(0xFF10B981) else if (isInstalled) LauncherColors.AccentCyan else LauncherColors.TextMuted,
                )
            }

            val isRightActive =
                activeSide == TurnSignalSide.Right || activeCamera == CamdCameraRepository.CAMERA_ID_RIGHT
            OutlinedButton(
                modifier = Modifier.weight(1f),
                onClick = {
                    CamdCameraRepository.testSideCamera(context, CamdCameraRepository.CAMERA_ID_RIGHT)
                },
                enabled = isInstalled,
            ) {
                Text(
                    text = stringResource(R.string.camd_test_side_right_btn),
                    fontSize = 13.sp,
                    color = if (isRightActive) Color(0xFF10B981) else if (isInstalled) LauncherColors.AccentCyan else LauncherColors.TextMuted,
                )
            }
        }
    }
}
