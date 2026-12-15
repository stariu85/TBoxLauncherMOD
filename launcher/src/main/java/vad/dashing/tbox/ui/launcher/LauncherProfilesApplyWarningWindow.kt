package vad.dashing.tbox.ui.launcher

import android.content.Context
import android.graphics.PixelFormat
import android.os.Build
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import vad.dashing.tbox.DclLogRecorder
import vad.dashing.tbox.LauncherHomeActivity
import vad.dashing.tbox.LauncherHomeActivityHolder
import vad.dashing.tbox.R
import vad.dashing.tbox.ui.ProvideUiClickSounds
import vad.dashing.tbox.ui.rememberWrappedOnClick
import vad.dashing.tbox.ui.theme.TboxAppTheme

/**
 * Shows a warning table when applying a profile could not restore one or more
 * saved parameter groups. Overlay-based so it is visible from the home screen,
 * profile panel, welcome window and settings overlay alike.
 */
internal object LauncherProfilesApplyWarningWindow {
    private const val TAG = "ProfilesApplyWarning"

    private val overlayWindow = ManagedComposeOverlayWindow(TAG)
    private val _isShowingFlow = MutableStateFlow(false)
    val isShowingFlow: StateFlow<Boolean> = _isShowingFlow.asStateFlow()

    fun isShowing(): Boolean = overlayWindow.isShowing

    fun show(
        context: Context,
        profileName: String,
        failures: List<LauncherProfileApplyFailure>,
    ): Boolean {
        if (failures.isEmpty()) return false
        if (isShowing()) hide()
        val activity = LauncherHomeActivityHolder.instance ?: (context as? LauncherHomeActivity)
            ?: return false
        if (activity.isFinishing || activity.isDestroyed) return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(activity)) {
            Log.w(TAG, "SYSTEM_ALERT_WINDOW is not granted")
            return false
        }

        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            type,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.CENTER
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
        }

        val shown = overlayWindow.show(
            context = activity,
            params = params,
            viewModelStoreOwner = activity,
            focusableBackHandler = { hide() },
        ) {
            ProvideUiClickSounds {
                TboxAppTheme(theme = 2) {
                    LauncherProfilesApplyWarningContent(
                        profileName = profileName,
                        failures = failures,
                        onDismiss = { hide() },
                    )
                }
            }
        }

        _isShowingFlow.value = shown
        if (!shown) return false

        overlayWindow.composeView?.requestFocus()
        LauncherOverlayBar.bringToFront()
        LauncherEdgeGestureOverlay.bringToFront()
        LauncherVirtualDisplayFocusController.syncHostWindowFocus(
            activity,
            reason = "profiles_apply_warning_shown",
        )
        val message = "warning shown profile=\"$profileName\" failures=" +
            failures.joinToString(",") { "${it.group?.key ?: "common"}:${it.message}" }
        Log.i("LauncherProfiles", message)
        DclLogRecorder.log("PROFILES", message)
        return true
    }

    fun hide() {
        val wasShowing = overlayWindow.hide()
        _isShowingFlow.value = false
        if (wasShowing) {
            LauncherVirtualDisplayFocusController.syncHostWindowFocus(
                reason = "profiles_apply_warning_hidden",
            )
        }
    }
}

@Composable
private fun LauncherProfilesApplyWarningContent(
    profileName: String,
    failures: List<LauncherProfileApplyFailure>,
    onDismiss: () -> Unit,
) {
    val shape = RoundedCornerShape(24.dp)
    val tableShape = RoundedCornerShape(12.dp)
    val dismissClick = rememberWrappedOnClick(onDismiss)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.56f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = dismissClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .padding(24.dp)
                .widthIn(max = 1100.dp)
                .clip(shape)
                .background(NewSettingsDesign.SurfaceColor)
                .border(1.dp, NewSettingsDesign.BorderColor, shape)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                ),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 32.dp, vertical = 28.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Filled.Warning,
                        contentDescription = null,
                        tint = NewSettingsDesign.WarningColor,
                        modifier = Modifier.size(34.dp),
                    )
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 44.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.launcher_profiles_apply_warning_title),
                            color = NewSettingsDesign.TextPrimaryColor,
                            fontSize = 25.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = stringResource(
                                R.string.launcher_profiles_apply_warning_subtitle,
                                profileName,
                            ),
                            color = NewSettingsDesign.TextSecondaryColor,
                            fontSize = 17.sp,
                        )
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(tableShape)
                        .background(NewSettingsDesign.resolvedCardColor())
                        .border(1.dp, NewSettingsDesign.BorderColor.copy(alpha = 0.7f), tableShape),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.launcher_profiles_apply_warning_column_parameter),
                            color = NewSettingsDesign.TextSecondaryColor,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(0.42f),
                        )
                        Text(
                            text = stringResource(R.string.launcher_profiles_apply_warning_column_reason),
                            color = NewSettingsDesign.TextSecondaryColor,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(0.58f),
                        )
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(1.dp)
                            .background(NewSettingsDesign.BorderColor.copy(alpha = 0.5f)),
                    )
                    failures.forEachIndexed { index, failure ->
                        if (index > 0) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(1.dp)
                                    .background(NewSettingsDesign.BorderColor.copy(alpha = 0.35f)),
                            )
                        }
                        val groupLabel = failure.group?.let { group ->
                            stringResource(launcherProfileContentGroupLabelRes(group))
                        } ?: stringResource(R.string.launcher_profiles_apply_warning_common)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            Text(
                                text = groupLabel,
                                color = NewSettingsDesign.TextPrimaryColor,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(0.42f),
                            )
                            Text(
                                text = failure.message,
                                color = NewSettingsDesign.DangerColor,
                                fontSize = 15.sp,
                                maxLines = 4,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(0.58f),
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(NewSettingsDesign.ActionButtonCornerRadius))
                            .background(NewSettingsDesign.AccentColor)
                            .clickable(onClick = dismissClick)
                            .padding(horizontal = 20.dp, vertical = 10.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = stringResource(R.string.action_close),
                            color = NewSettingsDesign.OnAccentColor,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }

            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(12.dp)
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(NewSettingsDesign.resolvedCardColor())
                    .clickable(onClick = dismissClick),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = stringResource(R.string.action_close),
                    tint = NewSettingsDesign.TextSecondaryColor,
                    modifier = Modifier.size(22.dp),
                )
            }
        }
    }
}
