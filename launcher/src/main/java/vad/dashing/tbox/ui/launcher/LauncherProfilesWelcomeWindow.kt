package vad.dashing.tbox.ui.launcher

import android.content.Context
import android.graphics.PixelFormat
import android.os.Build
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import vad.dashing.tbox.LauncherHomeActivity
import vad.dashing.tbox.LauncherHomeActivityHolder
import vad.dashing.tbox.R
import vad.dashing.tbox.ui.ProvideUiClickSounds
import vad.dashing.tbox.ui.rememberWrappedOnClick
import vad.dashing.tbox.ui.theme.TboxAppTheme

/**
 * Startup profile picker shown at boot in Stage 3 when at least one profile is
 * marked "Show in the startup profile picker". Also opened manually from the
 * Service → Experimental section for testing, or in all-profiles mode when
 * tapping the active profile indicator in the top status bar.
 */
internal object LauncherProfilesWelcomeWindow {
    private const val TAG = "ProfilesWelcomeWindow"

    private val overlayWindow = ManagedComposeOverlayWindow(TAG)
    private val _isShowingFlow = MutableStateFlow(false)
    val isShowingFlow: StateFlow<Boolean> = _isShowingFlow.asStateFlow()
    private var showAllProfilesState by mutableStateOf(false)

    fun isShowing(): Boolean = overlayWindow.isShowing

    fun showPicker(context: Context): Boolean =
        show(context = context, force = true, showAllProfiles = true)

    fun show(
        context: Context,
        force: Boolean = false,
        showAllProfiles: Boolean = false,
    ): Boolean {
        showAllProfilesState = showAllProfiles
        if (isShowing()) return true
        if (!force && !showAllProfiles && bootWelcomeProfiles(LauncherProfilesStore.loadProfiles(context)).isEmpty()) {
            return false
        }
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
                    LauncherProfilesWelcomeContent(
                        showAllProfiles = showAllProfilesState,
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
            reason = "profiles_welcome_overlay_shown",
        )
        Log.w(TAG, "profiles welcome overlay shown force=$force showAllProfiles=$showAllProfiles")
        return true
    }

    fun hide() {
        val wasShowing = overlayWindow.hide()
        _isShowingFlow.value = false
        if (wasShowing) {
            LauncherVirtualDisplayFocusController.syncHostWindowFocus(
                reason = "profiles_welcome_overlay_hidden",
            )
        }
    }
}

@Composable
private fun LauncherProfilesWelcomeContent(
    showAllProfiles: Boolean,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val profiles = rememberLauncherProfiles()
    val activeProfileIndex = rememberActiveLauncherProfileIndex()
    val displayProfiles = remember(profiles, showAllProfiles) {
        if (showAllProfiles) profiles else bootWelcomeProfiles(profiles)
    }
    val memoryController = rememberSeatMemoryProfileController()
    val isProfileBusy by LauncherProfileSwitchCoordinator.isBusyFlow.collectAsStateWithLifecycle()
    val shape = RoundedCornerShape(24.dp)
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
                    .width(IntrinsicSize.Max)
                    .padding(
                        start = 32.dp,
                        end = 32.dp,
                        top = if (showAllProfiles) 44.dp else 56.dp,
                        bottom = 28.dp,
                    ),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                Text(
                    text = stringResource(
                        if (showAllProfiles) {
                            R.string.launcher_profiles_picker_title
                        } else {
                            R.string.launcher_profiles_welcome_greeting
                        }
                    ),
                    color = NewSettingsDesign.TextPrimaryColor,
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    lineHeight = 34.sp,
                )

                if (displayProfiles.isEmpty()) {
                    Text(
                        text = stringResource(R.string.launcher_profiles_welcome_empty),
                        color = NewSettingsDesign.TextSecondaryColor,
                        fontSize = 19.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(vertical = 16.dp),
                    )
                } else if (showAllProfiles) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        displayProfiles.chunked(3).forEach { rowProfiles ->
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(20.dp),
                                verticalAlignment = Alignment.Top,
                            ) {
                                rowProfiles.forEach { profile ->
                                    val displayName = resolveProfileFullName(
                                        context = context,
                                        stored = profile.fullName,
                                        index = profile.index,
                                    )
                                    WelcomeProfileButton(
                                        profile = profile,
                                        displayName = displayName,
                                        isActive = activeProfileIndex == profile.index,
                                        enabled = !isProfileBusy,
                                        avatarSize = 128.dp,
                                        iconSize = 74.dp,
                                        onClick = {
                                            if (memoryController.applyProfile(profile, displayName)) {
                                                onDismiss()
                                            }
                                        },
                                    )
                                }
                            }
                        }
                    }
                } else {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(20.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        displayProfiles.forEach { profile ->
                            val displayName = resolveProfileFullName(
                                context = context,
                                stored = profile.fullName,
                                index = profile.index,
                            )
                            WelcomeProfileButton(
                                profile = profile,
                                displayName = displayName,
                                isActive = false,
                                enabled = !isProfileBusy,
                                onClick = {
                                    if (memoryController.applyProfile(profile, displayName)) {
                                        onDismiss()
                                    }
                                },
                            )
                        }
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

@Composable
private fun WelcomeProfileButton(
    profile: LauncherProfile,
    displayName: String,
    isActive: Boolean,
    enabled: Boolean = true,
    avatarSize: Dp = 144.dp,
    iconSize: Dp = 86.dp,
    onClick: () -> Unit,
) {
    val wrappedOnClick = rememberWrappedOnClick(onClick)
    val activeGreen = Color(0xFF10B981)
    val borderColor = if (isActive) activeGreen else NewSettingsDesign.AccentColor.copy(alpha = 0.65f)
    val bgColor = if (isActive) activeGreen.copy(alpha = 0.22f) else NewSettingsDesign.resolvedCardElevatedColor()
    val tintColor = if (isActive) activeGreen else NewSettingsDesign.TextPrimaryColor

    Column(
        modifier = Modifier
            .width(200.dp)
            .alpha(if (enabled) 1f else 0.5f)
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = wrappedOnClick)
            .padding(horizontal = 8.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .size(avatarSize)
                .clip(CircleShape)
                .background(bgColor)
                .border(if (isActive) 3.dp else 2.dp, borderColor, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Image(
                painter = painterResource(
                    LauncherProfilesStore.iconResFor(profile.iconIndex)
                ),
                contentDescription = displayName,
                modifier = Modifier.size(iconSize),
                colorFilter = ColorFilter.tint(tintColor),
            )
        }
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = displayName,
            color = if (isActive) activeGreen else NewSettingsDesign.TextPrimaryColor,
            fontSize = 20.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
