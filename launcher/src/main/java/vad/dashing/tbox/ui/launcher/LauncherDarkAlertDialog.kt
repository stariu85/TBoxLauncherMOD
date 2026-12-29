package vad.dashing.tbox.ui.launcher

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.PixelFormat
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.ViewModelStoreOwner
import vad.dashing.tbox.LauncherHomeActivityHolder
import vad.dashing.tbox.ui.ProvideUiClickSounds
import vad.dashing.tbox.ui.theme.TboxAppTheme

internal class LauncherDialogPortalEntry(
    initialContent: @Composable () -> Unit,
) {
    val contentState = mutableStateOf(initialContent)
}

internal class LauncherDialogPortalHostState {
    val entries = mutableStateListOf<LauncherDialogPortalEntry>()

    fun add(entry: LauncherDialogPortalEntry) {
        if (entry !in entries) {
            entries.add(entry)
        }
    }

    fun remove(entry: LauncherDialogPortalEntry) {
        entries.remove(entry)
    }
}

internal val LocalLauncherDialogPortalHost = staticCompositionLocalOf<LauncherDialogPortalHostState?> { null }

@Composable
internal fun LauncherDialogPortalOverlay(host: LauncherDialogPortalHostState) {
    host.entries.forEach { entry ->
        key(entry) {
            entry.contentState.value()
        }
    }
}

internal class LauncherDarkDialogOverlayEntry(
    initialContent: @Composable () -> Unit,
    initialDismissOnBackPress: Boolean,
    initialOnDismissRequest: () -> Unit,
) {
    val contentState = mutableStateOf(initialContent)
    var dismissOnBackPress: Boolean = initialDismissOnBackPress
    var onDismissRequest: () -> Unit = initialOnDismissRequest
}

internal object LauncherDarkDialogOverlayWindow {
    private const val TAG = "LauncherDarkDialogWin"

    private val overlayWindow = ManagedComposeOverlayWindow(TAG)
    private val entries = mutableStateListOf<LauncherDarkDialogOverlayEntry>()

    fun isShowing(): Boolean = overlayWindow.isShowing

    fun hasWindowFocus(): Boolean = overlayWindow.hasWindowFocus()

    fun add(context: Context, entry: LauncherDarkDialogOverlayEntry): Boolean {
        if (entry !in entries) {
            entries.add(entry)
        }
        val shown = ensureShown(context)
        if (!shown) {
            entries.remove(entry)
        }
        return shown
    }

    fun remove(entry: LauncherDarkDialogOverlayEntry) {
        entries.remove(entry)
        if (entries.isEmpty()) {
            hide()
        }
    }

    private fun ensureShown(context: Context): Boolean {
        if (overlayWindow.isShowing) {
            overlayWindow.composeView?.requestFocus()
            return true
        }
        val activity = LauncherHomeActivityHolder.instance ?: context.findActivity()
            ?: return false
        if (activity.isFinishing || activity.isDestroyed) return false
        if (!Settings.canDrawOverlays(activity)) {
            return false
        }

        val type = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        @Suppress("DEPRECATION")
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            type,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.CENTER
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        }

        val shown = overlayWindow.show(
            context = activity,
            params = params,
            viewModelStoreOwner = activity as? ViewModelStoreOwner,
            focusableBackHandler = {
                val top = entries.lastOrNull()
                if (top != null && top.dismissOnBackPress) {
                    top.onDismissRequest()
                }
            },
            logWindowFocus = true,
        ) {
            LauncherDevScaleProvider {
                ProvideUiClickSounds {
                    TboxAppTheme(theme = 2) {
                        Box(modifier = Modifier.fillMaxSize()) {
                            entries.forEach { item ->
                                key(item) {
                                    item.contentState.value()
                                }
                            }
                        }
                    }
                }
            }
        }
        if (shown) {
            overlayWindow.composeView?.requestFocus()
            LauncherVirtualDisplayFocusController.syncHostWindowFocus(
                activity,
                reason = "dark_dialog_overlay_shown",
            )
        }
        return shown
    }

    fun hide() {
        val wasShowing = overlayWindow.hide()
        if (wasShowing) {
            LauncherVirtualDisplayFocusController.syncHostWindowFocus(
                reason = "dark_dialog_overlay_hidden",
            )
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/**
 * Helper to determine if any System Overlay Window (TYPE_APPLICATION_OVERLAY) is currently showing.
 * Standard Android Dialog windows (Layer 1000) drawn by Activity are rendered underneath Layer 2038.
 */
private fun isOverlayMode(): Boolean {
    return LauncherVehicleSettingsOverlayWindow.isShowing() ||
            LauncherNewSettingsOverlayWindow.isShowing() ||
            LauncherDialerOverlayWindow.isShowing() ||
            LauncherVehicleStatusOverlayWindow.isShowing() ||
            LauncherAppPickerOverlayWindow.isShowing() ||
            LauncherDockSlotPickerOverlayWindow.isShowing() ||
            LauncherAppDrawerWindow.isShowing() ||
            LauncherTopBarPickerOverlayWindow.isShowing() ||
            LauncherBsdAlertOverlayWindow.isShowing() ||
            LauncherRightPanelOverlayWindow.isShowing() ||
            LauncherProfilesWelcomeWindow.isShowing() ||
            LauncherTopShadeWindow.isShowing() ||
            LauncherAdasQuickSettingsWindow.isShowing() ||
            DriverSeatOverlayWindow.isShowing() ||
            PassengerSeatOverlayWindow.isShowing()
}

/**
 * AlertDialog styled for the dark right-panel / dock UI.
 *
 * When rendered inside a System Overlay Window (TYPE_APPLICATION_OVERLAY),
 * Android's standard Dialog windows (Layer 1000) are drawn underneath Layer 2038.
 * In overlay mode, this renders into a dedicated full-screen [LauncherDarkDialogOverlayWindow]
 * (above all overlays and independent of nested panes/scroll containers), falling back to
 * [LocalLauncherDialogPortalHost] or an in-tree overlay Box when overlay permission is unavailable.
 */
internal val LAUNCHER_ENLARGED_DIALOG_MAX_WIDTH = 520.dp * 1.3f
internal const val LAUNCHER_DIALOG_TEXT_SCALE = 1.3f

@Composable
internal fun LauncherDarkAlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: @Composable (() -> Unit)? = null,
    icon: @Composable (() -> Unit)? = null,
    title: @Composable (() -> Unit)? = null,
    text: @Composable (() -> Unit)? = null,
    properties: DialogProperties = DialogProperties(),
    maxWidth: Dp = 520.dp,
    textScale: Float = 1f,
) {
    if (isOverlayMode()) {
        val context = LocalContext.current
        val portalHost = LocalLauncherDialogPortalHost.current
        val backdropTokens = LocalNewSettingsBackdropTokens.current
        val innerCornerRadiusOffsetDp = LocalFloatingInnerCornerRadiusOffsetDp.current
        val ambilightState = LocalLauncherAmbilightState.current
        val favoriteController = LocalNewSettingsFavoriteController.current
        val descriptionUnderTitle = LocalNewSettingsDescriptionUnderTitle.current

        val dialogContent: @Composable () -> Unit = {
            CompositionLocalProvider(
                LocalNewSettingsBackdropTokens provides backdropTokens,
                LocalFloatingInnerCornerRadiusOffsetDp provides innerCornerRadiusOffsetDp,
                LocalLauncherAmbilightState provides ambilightState,
                LocalNewSettingsFavoriteController provides favoriteController,
                LocalNewSettingsDescriptionUnderTitle provides descriptionUnderTitle,
            ) {
                LauncherDarkOverlayDialogContent(
                    onDismissRequest = onDismissRequest,
                    confirmButton = confirmButton,
                    modifier = modifier,
                    dismissButton = dismissButton,
                    icon = icon,
                    title = title,
                    text = text,
                    properties = properties,
                    maxWidth = maxWidth,
                    textScale = textScale,
                )
            }
        }

        val overlayEntry = remember {
            LauncherDarkDialogOverlayEntry(
                initialContent = dialogContent,
                initialDismissOnBackPress = properties.dismissOnBackPress,
                initialOnDismissRequest = onDismissRequest,
            )
        }
        val canAttemptOverlayWindow = remember(context) {
            val activity = LauncherHomeActivityHolder.instance ?: context.findActivity()
            activity != null &&
                !activity.isFinishing &&
                !activity.isDestroyed &&
                Settings.canDrawOverlays(activity)
        }
        var overlayWindowFailed by remember(context) { mutableStateOf(false) }

        SideEffect {
            overlayEntry.contentState.value = dialogContent
            overlayEntry.dismissOnBackPress = properties.dismissOnBackPress
            overlayEntry.onDismissRequest = onDismissRequest
        }

        if (canAttemptOverlayWindow && !overlayWindowFailed) {
            DisposableEffect(context, overlayEntry) {
                val shown = LauncherDarkDialogOverlayWindow.add(context, overlayEntry)
                if (!shown) {
                    overlayWindowFailed = true
                }
                onDispose {
                    LauncherDarkDialogOverlayWindow.remove(overlayEntry)
                }
            }
        } else {
            if (portalHost != null) {
                val portalEntry = remember(portalHost) { LauncherDialogPortalEntry(dialogContent) }
                SideEffect {
                    portalEntry.contentState.value = dialogContent
                }
                DisposableEffect(portalHost, portalEntry) {
                    portalHost.add(portalEntry)
                    onDispose {
                        portalHost.remove(portalEntry)
                    }
                }
            } else {
                LauncherDarkOverlayDialogContent(
                    onDismissRequest = onDismissRequest,
                    confirmButton = confirmButton,
                    modifier = modifier,
                    dismissButton = dismissButton,
                    icon = icon,
                    title = title,
                    text = text,
                    properties = properties,
                    maxWidth = maxWidth,
                    textScale = textScale,
                )
            }
        }
    } else {
        Dialog(
            onDismissRequest = onDismissRequest,
            properties = DialogProperties(
                dismissOnBackPress = properties.dismissOnBackPress,
                dismissOnClickOutside = properties.dismissOnClickOutside,
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false,
            ),
        ) {
            val dialogView = LocalView.current
            SideEffect {
                (dialogView.parent as? DialogWindowProvider)?.window?.let { w ->
                    @Suppress("DEPRECATION")
                    w.clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
                    w.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                    @Suppress("DEPRECATION")
                    w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
                    WindowCompat.setDecorFitsSystemWindows(w, false)
                    WindowInsetsControllerCompat(w, w.decorView).apply {
                        hide(WindowInsetsCompat.Type.statusBars())
                        systemBarsBehavior =
                            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    }
                }
            }
            LauncherDarkOverlayDialogContent(
                onDismissRequest = onDismissRequest,
                confirmButton = confirmButton,
                modifier = modifier,
                dismissButton = dismissButton,
                icon = icon,
                title = title,
                text = text,
                properties = properties,
                maxWidth = maxWidth,
                textScale = textScale,
            )
        }
    }
}

@Composable
private fun LauncherDarkOverlayDialogContent(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier,
    dismissButton: @Composable (() -> Unit)?,
    icon: @Composable (() -> Unit)?,
    title: @Composable (() -> Unit)?,
    text: @Composable (() -> Unit)?,
    properties: DialogProperties,
    maxWidth: Dp = 520.dp,
    textScale: Float = 1f,
) {
    if (properties.dismissOnBackPress) {
        BackHandler(onBack = onDismissRequest)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(LauncherColors.DrawerScrim)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                enabled = properties.dismissOnClickOutside,
                onClick = onDismissRequest,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = modifier
                .widthIn(min = 280.dp, max = maxWidth)
                .padding(16.dp)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {}, // Consume click inside dialog card
                ),
            shape = RoundedCornerShape(24.dp),
            color = LauncherColors.CardDark,
            shadowElevation = 12.dp,
        ) {
            LauncherDialogTextScale(textScale) {
            Column(
                modifier = Modifier.padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                if (icon != null) {
                    Box(modifier = Modifier.align(Alignment.CenterHorizontally)) {
                        icon()
                    }
                }
                if (title != null) {
                    CompositionLocalProvider(
                        LocalContentColor provides LauncherColors.TextPrimary,
                    ) {
                        title()
                    }
                }
                if (text != null) {
                    Box(modifier = Modifier.weight(1f, fill = false)) {
                        CompositionLocalProvider(
                            LocalContentColor provides LauncherColors.TextPrimary,
                        ) {
                            text()
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    dismissButton?.invoke()
                    confirmButton()
                }
            }
            }
        }
    }
}

@Composable
private fun LauncherDialogTextScale(
    textScale: Float,
    content: @Composable () -> Unit,
) {
    if (textScale == 1f) {
        content()
        return
    }
    val density = LocalDensity.current
    CompositionLocalProvider(
        LocalDensity provides Density(
            density = density.density,
            fontScale = density.fontScale * textScale,
        ),
    ) {
        content()
    }
}
