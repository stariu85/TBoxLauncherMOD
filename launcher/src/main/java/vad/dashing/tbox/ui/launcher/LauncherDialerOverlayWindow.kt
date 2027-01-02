package vad.dashing.tbox.ui.launcher

import android.content.Context
import android.graphics.PixelFormat
import android.graphics.Rect
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import vad.dashing.tbox.assistant.AssistantTrainingRecorder
import vad.dashing.tbox.assistant.LearnedAction
import android.view.Gravity
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import vad.dashing.tbox.LauncherHomeActivity
import vad.dashing.tbox.LauncherHomeActivityHolder
import vad.dashing.tbox.R
import vad.dashing.tbox.api.DclUiStateNotifier
import vad.dashing.tbox.connectivity.BluetoothBondedDevice
import vad.dashing.tbox.connectivity.BluetoothController
import vad.dashing.tbox.phone.CallerIdResolver
import vad.dashing.tbox.phone.IncomingCallOverlayWindow
import vad.dashing.tbox.phone.PhoneBookCallLogEntry
import vad.dashing.tbox.phone.PhoneBookContact
import vad.dashing.tbox.phone.PhoneBookLogic
import vad.dashing.tbox.phone.PhoneBookStore
import vad.dashing.tbox.phone.PhoneBookSyncManager
import vad.dashing.tbox.phone.PhoneBookSyncState
import vad.dashing.tbox.phone.PhoneCallControlResult
import vad.dashing.tbox.phone.PhoneCallLogType
import vad.dashing.tbox.phone.PhoneCallSnapshot
import vad.dashing.tbox.phone.PhoneCallState
import vad.dashing.tbox.phone.PhoneCallStateRepository
import vad.dashing.tbox.phone.dialPhoneNumberOrRequestPermission
import vad.dashing.tbox.phone.normalizeDialPhoneNumber
import vad.dashing.tbox.ui.ProvideUiClickSounds
import vad.dashing.tbox.ui.combinedClickableWithSound
import vad.dashing.tbox.ui.rememberWrappedOnClick
import vad.dashing.tbox.ui.theme.TboxAppTheme

/**
 * System overlay host for the built-in Bluetooth dialer.
 *
 * Positioned over the same embedded zone as [LauncherNewSettingsOverlayWindow].
 */
internal object LauncherDialerOverlayWindow {
    private const val TAG = "LauncherDialerWin"

    private val overlayWindow = ManagedComposeOverlayWindow(TAG)
    private val _isShowingFlow = MutableStateFlow(false)
    val isShowingFlow: StateFlow<Boolean> = _isShowingFlow.asStateFlow()

    fun isShowing(): Boolean = overlayWindow.isShowing

    fun hasWindowFocus(): Boolean = overlayWindow.hasWindowFocus()

    fun toggle(context: Context): Boolean =
        if (isShowing()) {
            hide()
            true
        } else {
            show(context)
        }

    fun show(context: Context): Boolean {
        if (isShowing()) return true
        val activity = LauncherHomeActivityHolder.instance ?: (context as? LauncherHomeActivity)
            ?: return false
        if (activity.isFinishing || activity.isDestroyed) return false
        if (!Settings.canDrawOverlays(activity)) {
            Log.w(TAG, "SYSTEM_ALERT_WINDOW is not granted")
            return false
        }

        val initialBounds = calculateNewSettingsOverlayBounds(activity)
        val params = WindowManager.LayoutParams(
            initialBounds.width(),
            initialBounds.height(),
            initialBounds.left,
            initialBounds.top,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
        }

        val settingsOpen = LauncherNewSettingsOverlayWindow.isShowing() ||
            LauncherVehicleSettingsOverlayWindow.isShowing() ||
            LauncherVehicleSettingsUiState.open
        if (settingsOpen) {
            closeVehicleSettingsOverlay(
                context = activity,
                restoreHiddenApps = false,
                clearSavedApps = false,
            )
        } else {
            LauncherRightPanelOverlayWindow.hide()
            if (LauncherVirtualDisplayManager.hasVisibleDisplays()) {
                clearClassicTargetBeforeSettings()
                LauncherVirtualDisplayManager.hideForSettings()
                LauncherActiveAppTracker.onHomePressed(activity)
            } else {
                LauncherVirtualDisplayManager.clearSavedStateForSettings()
                hideClassicAppsForNewSettings(activity, source = "dialer_open")
            }
        }

        LauncherProgramWindowSnapshotStore.captureAllNow()
        val shown = overlayWindow.show(
            context = activity,
            params = params,
            viewModelStoreOwner = activity,
            focusableBackHandler = { hide() },
            logWindowFocus = true,
        ) {
            val adasPanelRevision by LauncherAppConfigStore.adasPanelVisibleRevisionFlow
                .collectAsStateWithLifecycle()
            val sidebarWidthRevision by LauncherAppConfigStore.sidebarWidthRevisionFlow
                .collectAsStateWithLifecycle()
            val topBarHeightRevision by LauncherAppConfigStore.topBarHeightRevisionFlow
                .collectAsStateWithLifecycle()
            val bottomBarHeightRevision by LauncherAppConfigStore.bottomBarHeightRevisionFlow
                .collectAsStateWithLifecycle()
            val contentRowBounds by LauncherEmbeddedBoundsState.contentRowBoundsFlow
                .collectAsStateWithLifecycle()
            val leftPanelBounds by LauncherEmbeddedBoundsState.leftPanelBoundsFlow
                .collectAsStateWithLifecycle()

            val adasPanelVisible = remember(activity, adasPanelRevision) {
                LauncherAppConfigStore.adasPanelVisible(activity)
            }
            val floatingUiRevision by LauncherAppConfigStore.experimentalFloatingUiRevisionFlow
                .collectAsStateWithLifecycle()
            val floatingUiEnabled = remember(activity, floatingUiRevision) {
                LauncherAppConfigStore.experimentalFloatingUi(activity)
            }
            val cardBorderRevision by LauncherAppConfigStore.floatingUiCardBorderRevisionFlow
                .collectAsStateWithLifecycle()
            val cardBorderEnabled = remember(activity, cardBorderRevision) {
                LauncherAppConfigStore.floatingUiCardBorder(activity)
            }
            val ambilightState = LauncherActiveAmbilightState.currentState.value
                ?: LauncherAmbilightUiState.Disabled
            var overlayWindowBounds by remember { mutableStateOf(initialBounds) }

            LaunchedEffect(
                adasPanelRevision,
                sidebarWidthRevision,
                topBarHeightRevision,
                bottomBarHeightRevision,
                contentRowBounds,
                leftPanelBounds,
            ) {
                overlayWindowBounds = updateWindowBounds(activity)
            }

            LauncherDevScaleProvider {
                ProvideUiClickSounds {
                    TboxAppTheme(theme = if (LauncherThemeState.darkTheme) 2 else 1) {
                        CompositionLocalProvider(LocalLauncherAmbilightState provides ambilightState) {
                            BackHandler {
                                hide()
                            }
                            LauncherNewSettingsCardContainer(
                                floatingUiEnabled = floatingUiEnabled,
                                cardBorderEnabled = cardBorderEnabled,
                                adasPanelVisible = adasPanelVisible,
                                ambilightState = ambilightState,
                                windowOffsetPx = IntOffset(
                                    overlayWindowBounds.left,
                                    overlayWindowBounds.top,
                                ),
                                modifier = Modifier
                                    .fillMaxSize()
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null,
                                        onClick = {},
                                    ),
                            ) {
                                LauncherDialerScreen(
                                    onClose = { hide() },
                                    onOpenBluetoothSettings = {
                                        hide(restoreHiddenApps = false, clearSavedApps = true)
                                        openBluetoothSettingsOnDesktop(activity)
                                    },
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                        }
                    }
                }
            }
        }

        if (!shown) {
            _isShowingFlow.value = false
            restoreSavedAppsAfterOverlay(activity)
            return false
        }

        _isShowingFlow.value = true
        if (AssistantTrainingRecorder.isRecording) {
            AssistantTrainingRecorder.record(
                LearnedAction.OpenOverlay(LearnedAction.OVERLAY_DIALER),
            )
        }
        DclUiStateNotifier.notifyUiStateChanged(activity, immediate = true)
        overlayWindow.composeView?.requestFocus()
        LauncherOverlayBar.bringToFront()
        LauncherEdgeGestureOverlay.bringToFront()
        LauncherVirtualDisplayFocusController.syncHostWindowFocus(
            activity,
            reason = "dialer_overlay_shown",
        )
        Log.w(TAG, "dialer overlay shown bounds=$initialBounds")
        return true
    }

    private fun updateWindowBounds(context: Context): Rect {
        val bounds = calculateNewSettingsOverlayBounds(context)
        val view = overlayWindow.composeView ?: return bounds
        if (!view.isAttachedToWindow) return bounds
        val params = (view.layoutParams as? WindowManager.LayoutParams) ?: return bounds
        if (params.x == bounds.left &&
            params.y == bounds.top &&
            params.width == bounds.width() &&
            params.height == bounds.height()
        ) {
            return bounds
        }
        params.x = bounds.left
        params.y = bounds.top
        params.width = bounds.width()
        params.height = bounds.height()
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return bounds
        runCatching { wm.updateViewLayout(view, params) }
            .onFailure { Log.w(TAG, "Unable to update dialer overlay bounds: ${it.message}") }
        return bounds
    }

    fun hide(
        restoreHiddenApps: Boolean = true,
        clearSavedApps: Boolean = true,
    ) {
        val wasShowing = overlayWindow.hide()
        _isShowingFlow.value = false
        if (!wasShowing) return
        val activity = LauncherHomeActivityHolder.instance
        if (activity != null) {
            DclUiStateNotifier.notifyUiStateChanged(activity, immediate = true)
        }
        LauncherVirtualDisplayFocusController.syncHostWindowFocus(
            reason = "dialer_overlay_hidden",
        )
        Log.w(TAG, "dialer overlay hidden")
        if (restoreHiddenApps) {
            restoreSavedAppsAfterOverlay(activity)
        } else if (clearSavedApps) {
            clearSavedAppsBeforeSettings()
        }
    }
}

internal fun openBluetoothSettingsOnDesktop(context: Context) {
    openSystemSettingsActionOnDesktop(context, Settings.ACTION_BLUETOOTH_SETTINGS)
}

private enum class DialerTab {
    RECENTS,
    QUICK_DIAL,
    CONTACTS,
}

private data class DialerKeySpec(
    val value: String,
    val letters: String = "",
    val longPressValue: String? = null,
)

private val DIALER_KEYPAD_ROWS = listOf(
    listOf(
        DialerKeySpec("1"),
        DialerKeySpec("2", "ABC"),
        DialerKeySpec("3", "DEF"),
    ),
    listOf(
        DialerKeySpec("4", "GHI"),
        DialerKeySpec("5", "JKL"),
        DialerKeySpec("6", "MNO"),
    ),
    listOf(
        DialerKeySpec("7", "PQRS"),
        DialerKeySpec("8", "TUV"),
        DialerKeySpec("9", "WXYZ"),
    ),
    listOf(
        DialerKeySpec("*"),
        DialerKeySpec("0", "+", longPressValue = "+"),
        DialerKeySpec("#"),
    ),
)

internal fun resolveConnectedBluetoothDeviceLabel(
    connectedDevices: List<BluetoothBondedDevice>,
    headsetClientDeviceName: String?,
    cachedPhoneBookDeviceName: String?,
): String? {
    val liveHumanName = connectedDevices
        .firstOrNull { it.name.isNotBlank() && !it.name.equals(it.address, ignoreCase = true) }
        ?.name
        ?.trim()
    if (!liveHumanName.isNullOrEmpty()) return liveHumanName

    val proxyName = headsetClientDeviceName?.trim()?.takeIf { it.isNotEmpty() }
    if (proxyName != null) return proxyName

    val cachedName = cachedPhoneBookDeviceName?.trim()?.takeIf { it.isNotEmpty() }
    if (cachedName != null) return cachedName

    return connectedDevices.firstOrNull { it.name.isNotBlank() }?.name?.trim()
}

private fun isCallInProgress(state: PhoneCallState): Boolean =
    state == PhoneCallState.INCOMING ||
        state == PhoneCallState.DIALING ||
        state == PhoneCallState.ACTIVE ||
        state == PhoneCallState.HELD

@Composable
private fun LauncherDialerScreen(
    onClose: () -> Unit,
    onOpenBluetoothSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val isDark = LauncherThemeState.darkTheme

    val callSnapshot by PhoneCallStateRepository.snapshot.collectAsStateWithLifecycle()
    val btSnapshot by BluetoothController.snapshot.collectAsStateWithLifecycle()
    val phoneBookSnapshot by PhoneBookStore.snapshotFlow.collectAsStateWithLifecycle()
    val syncState by PhoneBookSyncManager.stateFlow.collectAsStateWithLifecycle()
    val presetRevision by LauncherPhonePresetStore.revisionFlow.collectAsStateWithLifecycle()

    val presets = remember(context, presetRevision) {
        LauncherPhonePresetStore.loadPresets(context)
    }
    val quickDialNumbers = remember(presets) {
        presets.mapNotNull { normalizeDialPhoneNumber(it.number).takeIf(String::isNotEmpty) }.toSet()
    }
    val contacts = phoneBookSnapshot?.contacts.orEmpty()
    val callLogs = phoneBookSnapshot?.callLogs.orEmpty()

    var activeTab by remember { mutableStateOf(DialerTab.RECENTS) }
    var dialInput by remember { mutableStateOf("") }
    var searchQuery by remember { mutableStateOf("") }
    var showKeypadDuringCall by remember { mutableStateOf(false) }
    var actionError by remember { mutableStateOf<String?>(null) }

    var showPresetDialog by remember { mutableStateOf(false) }
    var editingPreset by remember { mutableStateOf<LauncherPhonePreset?>(null) }

    val callActive = isCallInProgress(callSnapshot.callState)

    LaunchedEffect(context) {
        BluetoothController.start(context)
        PhoneCallStateRepository.refreshConnectionState(context, reason = "dialer_open")
        PhoneBookStore.ensureLoaded(context)
        PhoneBookSyncManager.ensureFreshOnOpen(context)
        PhoneCallStateRepository.refreshAudioFlags(context)
    }

    LaunchedEffect(callActive, callSnapshot.callState) {
        if (!callActive) {
            showKeypadDuringCall = false
        } else if (callSnapshot.callState == PhoneCallState.INCOMING) {
            showKeypadDuringCall = false
        }
    }

    val isBusy = syncState is PhoneBookSyncState.Reading || syncState is PhoneBookSyncState.Reloading
    val errorState = syncState as? PhoneBookSyncState.Error
    val dialFailedFallback = stringResource(R.string.dialer_call_action_failed)

    val placeCall: (String) -> Unit = { number ->
        val clean = number.trim()
        if (clean.isNotEmpty()) {
            actionError = null
            dialPhoneNumberOrRequestPermission(context, clean)
        }
    }

    val handleCallActionResult: (PhoneCallControlResult) -> Unit = { result ->
        actionError = when (result) {
            PhoneCallControlResult.Success -> null
            is PhoneCallControlResult.Failure -> result.message.ifBlank { dialFailedFallback }
        }
    }

    val filteredContacts = remember(contacts, searchQuery) {
        PhoneBookLogic.filterContacts(contacts, searchQuery)
    }
    val filteredCallLogs = remember(callLogs, searchQuery) {
        PhoneBookLogic.filterCallLogs(callLogs, searchQuery)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(
                horizontal = NewSettingsDesign.ScreenPaddingHorizontal,
                vertical = NewSettingsDesign.ScreenPaddingVertical,
            ),
        verticalArrangement = Arrangement.spacedBy(NewSettingsDesign.HeaderSpacing),
    ) {
        // Header bar matching LauncherNewSettingsScreen
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(NewSettingsDesign.HeaderSpacing),
        ) {
            Box(
                modifier = Modifier
                    .size(NewSettingsDesign.CloseButtonSize)
                    .clip(CircleShape)
                    .background(NewSettingsDesign.resolvedSurfaceColor())
                    .clickable(onClick = rememberWrappedOnClick(onClose)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = stringResource(R.string.dialer_close_cd),
                    tint = NewSettingsDesign.TextPrimaryColor,
                    modifier = Modifier.size(NewSettingsDesign.CloseIconSize),
                )
            }
            Text(
                text = stringResource(R.string.new_settings_contacts_phone_book_title),
                color = NewSettingsDesign.TextPrimaryColor,
                fontSize = NewSettingsDesign.ScreenTitleSize,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false,
            )
            Spacer(modifier = Modifier.width(4.dp))
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(NewSettingsDesign.TabsSpacing),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                DialerTabButton(
                    label = stringResource(R.string.dialer_tab_recents),
                    selected = activeTab == DialerTab.RECENTS,
                    onClick = { activeTab = DialerTab.RECENTS },
                )
                DialerTabButton(
                    label = stringResource(R.string.dialer_tab_quick_dial),
                    selected = activeTab == DialerTab.QUICK_DIAL,
                    onClick = { activeTab = DialerTab.QUICK_DIAL },
                )
                DialerTabButton(
                    label = stringResource(R.string.dialer_tab_contacts),
                    selected = activeTab == DialerTab.CONTACTS,
                    onClick = { activeTab = DialerTab.CONTACTS },
                )
            }
            val syncClick = rememberWrappedOnClick {
                if (!isBusy) {
                    scope.launch { PhoneBookSyncManager.reloadFromPhone(context) }
                }
            }
            Box(
                modifier = Modifier
                    .size(NewSettingsDesign.CloseButtonSize)
                    .clip(CircleShape)
                    .background(NewSettingsDesign.resolvedSurfaceColor())
                    .clickable(enabled = !isBusy, onClick = syncClick),
                contentAlignment = Alignment.Center,
            ) {
                if (isBusy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        color = NewSettingsDesign.AccentColor,
                        strokeWidth = 2.dp,
                    )
                } else {
                    Icon(
                        imageVector = Icons.Filled.Refresh,
                        contentDescription = stringResource(R.string.dialer_sync_cd),
                        tint = NewSettingsDesign.TextPrimaryColor,
                        modifier = Modifier.size(NewSettingsDesign.CloseIconSize),
                    )
                }
            }
            val resolvedDeviceName = remember(
                callSnapshot.hfpConnected,
                btSnapshot.connected,
                phoneBookSnapshot?.deviceName,
            ) {
                if (!callSnapshot.hfpConnected) {
                    null
                } else {
                    resolveConnectedBluetoothDeviceLabel(
                        connectedDevices = btSnapshot.connected,
                        headsetClientDeviceName = PhoneCallStateRepository.connectedHeadsetClientDeviceName(),
                        cachedPhoneBookDeviceName = phoneBookSnapshot?.deviceName,
                    )
                }
            }
            val deviceLabel = when {
                !callSnapshot.hfpConnected -> stringResource(R.string.dialer_phone_disconnected)
                !resolvedDeviceName.isNullOrBlank() -> resolvedDeviceName
                else -> stringResource(R.string.new_settings_contacts_phone_book_title)
            }
            val statusColor = if (!callSnapshot.hfpConnected) {
                NewSettingsDesign.WarningColor
            } else {
                NewSettingsDesign.SuccessColor
            }
            Row(
                modifier = Modifier
                    .heightIn(min = NewSettingsDesign.CloseButtonSize)
                    .clip(RoundedCornerShape(NewSettingsDesign.TabCornerRadius))
                    .background(NewSettingsDesign.resolvedSurfaceColor())
                    .clickable(onClick = rememberWrappedOnClick(onOpenBluetoothSettings))
                    .padding(horizontal = NewSettingsDesign.TabPaddingHorizontal, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(statusColor),
                )
                Text(
                    text = deviceLabel,
                    color = if (!callSnapshot.hfpConnected) {
                        NewSettingsDesign.WarningColor
                    } else {
                        NewSettingsDesign.TextPrimaryColor
                    },
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(end = 2.dp),
                )
            }
        }

        if (actionError != null) {
            Text(
                text = actionError.orEmpty(),
                color = NewSettingsDesign.DangerColor,
                fontSize = NewSettingsDesign.HelperTextSize,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(NewSettingsDesign.CardCornerRadius))
                    .background(NewSettingsDesign.DangerColor.copy(alpha = 0.14f))
                    .padding(horizontal = NewSettingsDesign.CardPadding, vertical = 9.dp),
            )
        }

        if (errorState != null) {
            PhoneBookErrorBanner(
                error = errorState.kind,
                detail = errorState.detail,
            )
        }

        // Main 2-column workspace: Contacts/Recents/Quick Dial on the left, Keypad/Active Call on the right
        Row(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(top = NewSettingsDesign.WorkspaceTopPadding),
            horizontalArrangement = Arrangement.spacedBy(NewSettingsDesign.WorkspaceColumnGap),
        ) {
            // Left column: Recents / Quick Dial / Contacts
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
                verticalArrangement = Arrangement.spacedBy(NewSettingsDesign.CardContentSpacing + 3.dp),
            ) {
                if (activeTab == DialerTab.CONTACTS || activeTab == DialerTab.RECENTS) {
                    DialerSearchField(
                        query = searchQuery,
                        onQueryChange = { searchQuery = it },
                        placeholder = stringResource(R.string.contacts_phone_book_search_hint),
                        clearContentDescription = stringResource(R.string.contacts_phone_book_clear_search),
                    )
                }

                when (activeTab) {
                    DialerTab.RECENTS -> {
                        if (callLogs.isEmpty()) {
                            EmptyTabMessage(stringResource(R.string.contacts_phone_book_calls_empty))
                        } else if (filteredCallLogs.isEmpty()) {
                            EmptyTabMessage(stringResource(R.string.contacts_phone_book_search_empty))
                        } else {
                            LazyColumn(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                items(filteredCallLogs, key = { it.id }) { entry ->
                                    DialerCallLogRow(
                                        entry = entry,
                                        quickDialNumbers = quickDialNumbers,
                                        onCall = placeCall,
                                        onAddQuickDial = { name, number ->
                                            editingPreset = LauncherPhonePreset(
                                                id = LauncherPhonePresetStore.newId(),
                                                name = name,
                                                number = number,
                                            )
                                            showPresetDialog = true
                                        },
                                    )
                                }
                                item { Spacer(modifier = Modifier.height(6.dp)) }
                            }
                        }
                    }

                    DialerTab.QUICK_DIAL -> {
                        if (presets.isEmpty()) {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth(),
                            ) {
                                EmptyTabMessage(stringResource(R.string.contacts_phones_empty))
                            }
                        } else {
                            LazyColumn(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                items(presets, key = { it.id }) { preset ->
                                    DialerQuickDialRow(
                                        preset = preset,
                                        isDark = isDark,
                                        onCall = { placeCall(preset.number) },
                                        onEdit = {
                                            editingPreset = preset
                                            showPresetDialog = true
                                        },
                                        onDelete = {
                                            deletePhonePresetAndCleanup(context, preset.id)
                                        },
                                    )
                                }
                                item { Spacer(modifier = Modifier.height(6.dp)) }
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.Start,
                        ) {
                            ContactsActionChip(
                                label = stringResource(R.string.contacts_add_phone),
                                icon = Icons.Filled.Add,
                                accent = NewSettingsDesign.AccentColor,
                                onClick = {
                                    editingPreset = null
                                    showPresetDialog = true
                                },
                            )
                        }
                    }

                    DialerTab.CONTACTS -> {
                        if (contacts.isEmpty()) {
                            EmptyTabMessage(stringResource(R.string.contacts_phone_book_empty))
                        } else if (filteredContacts.isEmpty()) {
                            EmptyTabMessage(stringResource(R.string.contacts_phone_book_search_empty))
                        } else {
                            LazyColumn(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                items(filteredContacts, key = { it.id }) { contact ->
                                    DialerContactRow(
                                        contact = contact,
                                        onCall = placeCall,
                                        onAddQuickDial = { name, number ->
                                            editingPreset = LauncherPhonePreset(
                                                id = LauncherPhonePresetStore.newId(),
                                                name = name,
                                                number = number,
                                            )
                                            showPresetDialog = true
                                        },
                                    )
                                }
                                item { Spacer(modifier = Modifier.height(6.dp)) }
                            }
                        }
                    }
                }
            }

            // Right column: Active Call or Keypad
            Box(
                modifier = Modifier
                    .width(510.dp)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(NewSettingsDesign.PanelCornerRadius))
                    .background(NewSettingsDesign.resolvedSurfaceColor())
                    .padding(NewSettingsDesign.CardPadding),
            ) {
                if (callActive && !showKeypadDuringCall) {
                    ActiveCallPanel(
                        snapshot = callSnapshot,
                        presets = presets,
                        contacts = contacts,
                        onAnswer = {
                            handleCallActionResult(PhoneCallStateRepository.answerCall(context))
                        },
                        onDecline = {
                            handleCallActionResult(PhoneCallStateRepository.rejectCall(context))
                        },
                        onHangup = {
                            handleCallActionResult(PhoneCallStateRepository.hangupCall(context))
                        },
                        onToggleMute = {
                            if (PhoneCallStateRepository.toggleMicMute(context) == null) {
                                actionError = dialFailedFallback
                            } else {
                                actionError = null
                            }
                        },
                        onToggleAudioRoute = {
                            if (PhoneCallStateRepository.toggleAudioRoute(context) == null) {
                                actionError = dialFailedFallback
                            } else {
                                actionError = null
                            }
                        },
                        onOpenKeypad = { showKeypadDuringCall = true },
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    KeypadPanel(
                        input = dialInput,
                        callActive = callActive,
                        onAppend = { digit ->
                            dialInput += digit
                            if (callActive) {
                                PhoneCallStateRepository.sendDtmf(context, digit)
                            }
                        },
                        onBackspace = {
                            if (dialInput.isNotEmpty()) {
                                dialInput = dialInput.dropLast(1)
                            }
                        },
                        onClear = { dialInput = "" },
                        onAddQuickDial = {
                            val clean = dialInput.trim()
                            if (clean.isNotEmpty()) {
                                editingPreset = LauncherPhonePreset(
                                    id = LauncherPhonePresetStore.newId(),
                                    name = "",
                                    number = clean,
                                )
                                showPresetDialog = true
                            }
                        },
                        onCall = { placeCall(dialInput) },
                        onBackToCall = { showKeypadDuringCall = false },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
    }

    LauncherPhonePresetDialog(
        visible = showPresetDialog,
        initialPreset = editingPreset,
        onDismiss = {
            showPresetDialog = false
            editingPreset = null
        },
        onSave = { iconName, name, number, showNumber, colorHue ->
            val current = editingPreset
            val saved = LauncherPhonePresetStore.upsertPreset(
                context = context,
                preset = LauncherPhonePreset(
                    id = current?.id ?: LauncherPhonePresetStore.newId(),
                    name = name,
                    number = number,
                    showNumber = showNumber,
                    iconName = iconName,
                    colorHue = colorHue,
                ),
            )
            LauncherHomeStore.syncPhonePresetSnapshots(context, saved)
            showPresetDialog = false
            editingPreset = null
        },
    )
}

@Composable
private fun ActiveCallPanel(
    snapshot: PhoneCallSnapshot,
    presets: List<LauncherPhonePreset>,
    contacts: List<PhoneBookContact>,
    onAnswer: () -> Unit,
    onDecline: () -> Unit,
    onHangup: () -> Unit,
    onToggleMute: () -> Unit,
    onToggleAudioRoute: () -> Unit,
    onOpenKeypad: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val caller = remember(snapshot.number, presets, contacts) {
        CallerIdResolver.resolveCaller(snapshot.number, presets, contacts)
    }
    val unknownCaller = stringResource(R.string.dialer_unknown_caller)
    val title = caller.displayName?.takeIf { it.isNotBlank() }
        ?: caller.phoneNumber.takeIf { it.isNotBlank() }
        ?: unknownCaller
    val stateLabel = when (snapshot.callState) {
        PhoneCallState.INCOMING -> stringResource(R.string.dialer_state_incoming)
        PhoneCallState.DIALING -> stringResource(R.string.dialer_state_dialing)
        PhoneCallState.ACTIVE -> stringResource(R.string.dialer_state_active)
        PhoneCallState.HELD -> stringResource(R.string.dialer_state_held)
        else -> ""
    }

    var nowMs by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(snapshot.callState, snapshot.callStartedAtElapsedMs) {
        if (snapshot.callState == PhoneCallState.ACTIVE && snapshot.callStartedAtElapsedMs > 0L) {
            while (true) {
                nowMs = SystemClock.elapsedRealtime()
                delay(1000L)
            }
        }
    }
    val durationLabel = if (
        snapshot.callState == PhoneCallState.ACTIVE && snapshot.callStartedAtElapsedMs > 0L
    ) {
        CallerIdResolver.formatDuration((nowMs - snapshot.callStartedAtElapsedMs).coerceAtLeast(0L))
    } else {
        null
    }

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(top = 12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .clip(CircleShape)
                    .background(NewSettingsDesign.AccentColor.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_dialer_call),
                    contentDescription = null,
                    tint = if (snapshot.callState == PhoneCallState.INCOMING) {
                        NewSettingsDesign.SuccessColor
                    } else {
                        NewSettingsDesign.AccentColor
                    },
                    modifier = Modifier.size(34.dp),
                )
            }
            Text(
                text = title,
                color = NewSettingsDesign.TextPrimaryColor,
                fontSize = 22.sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (!caller.displayName.isNullOrBlank() && caller.phoneNumber.isNotBlank()) {
                Text(
                    text = caller.phoneNumber,
                    color = NewSettingsDesign.TextSecondaryColor,
                    fontSize = 15.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = if (durationLabel != null) "$stateLabel · $durationLabel" else stateLabel,
                color = if (snapshot.callState == PhoneCallState.INCOMING) {
                    NewSettingsDesign.SuccessColor
                } else {
                    NewSettingsDesign.TextSecondaryColor
                },
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
            )
        }

        if (snapshot.callState == PhoneCallState.INCOMING) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 16.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CallCircleButton(
                    background = NewSettingsDesign.DangerColor,
                    contentDescription = stringResource(R.string.dialer_decline_cd),
                    onClick = onDecline,
                ) {
                    Icon(
                        imageVector = Icons.Filled.Phone,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier
                            .size(30.dp)
                            .rotate(135f),
                    )
                }
                CallCircleButton(
                    background = NewSettingsDesign.SuccessColor,
                    contentDescription = stringResource(R.string.dialer_answer_cd),
                    onClick = onAnswer,
                ) {
                    Icon(
                        imageVector = Icons.Filled.Phone,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(30.dp),
                    )
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CallUtilityButton(
                        label = stringResource(
                            if (snapshot.micMuted) R.string.dialer_muted_label
                            else R.string.dialer_mute_label,
                        ),
                        active = snapshot.micMuted,
                        onClick = onToggleMute,
                        modifier = Modifier.weight(1f),
                    ) {
                        IncomingCallOverlayWindow.MicIcon(
                            muted = snapshot.micMuted,
                            tint = if (snapshot.micMuted) {
                                NewSettingsDesign.OnAccentColor
                            } else {
                                NewSettingsDesign.TextPrimaryColor
                            },
                            modifier = Modifier.size(22.dp),
                        )
                    }
                    CallUtilityButton(
                        label = stringResource(
                            if (snapshot.audioInHost) R.string.dialer_audio_hu_label
                            else R.string.dialer_audio_phone_label,
                        ),
                        active = snapshot.audioInHost,
                        onClick = onToggleAudioRoute,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_dialer_call),
                            contentDescription = null,
                            tint = if (snapshot.audioInHost) {
                                NewSettingsDesign.OnAccentColor
                            } else {
                                NewSettingsDesign.TextPrimaryColor
                            },
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    CallUtilityButton(
                        label = stringResource(R.string.dialer_keypad_label),
                        active = false,
                        onClick = onOpenKeypad,
                        modifier = Modifier.weight(1f),
                    ) {
                        DialerKeypadIcon(
                            tint = NewSettingsDesign.TextPrimaryColor,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
                CallCircleButton(
                    background = NewSettingsDesign.DangerColor,
                    contentDescription = stringResource(R.string.dialer_hangup_cd),
                    onClick = onHangup,
                ) {
                    Icon(
                        imageVector = Icons.Filled.Phone,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier
                            .size(30.dp)
                            .rotate(135f),
                    )
                }
            }
        }
    }
}

@Composable
private fun KeypadPanel(
    input: String,
    callActive: Boolean,
    onAppend: (String) -> Unit,
    onBackspace: () -> Unit,
    onClear: () -> Unit,
    onAddQuickDial: () -> Unit,
    onCall: () -> Unit,
    onBackToCall: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isDark = LauncherThemeState.darkTheme
    val keyRingColor = if (isDark) {
        Color(0xFFB8746C).copy(alpha = 0.72f)
    } else {
        Color(0xFFA85C54).copy(alpha = 0.82f)
    }

    Column(
        modifier = modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Minimalist centered number display with outlined + (left) and backspace (right)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (input.isNotEmpty() && !callActive) {
                val addClick = rememberWrappedOnClick(onAddQuickDial)
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .border(1.4.dp, NewSettingsDesign.AccentColor, CircleShape)
                        .clickable(
                            onClickLabel = stringResource(R.string.contacts_phone_book_add_quick_dial),
                            onClick = addClick,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Filled.Add,
                        contentDescription = stringResource(R.string.contacts_phone_book_add_quick_dial),
                        tint = NewSettingsDesign.AccentColor,
                        modifier = Modifier.size(20.dp),
                    )
                }
            } else {
                Spacer(modifier = Modifier.size(36.dp))
            }

            Text(
                text = input.ifEmpty { stringResource(R.string.dialer_number_hint) },
                color = if (input.isEmpty()) {
                    NewSettingsDesign.TextMutedColor.copy(alpha = 0.7f)
                } else {
                    NewSettingsDesign.TextPrimaryColor
                },
                fontSize = when {
                    input.isEmpty() -> 20.sp
                    input.length > 16 -> 24.sp
                    input.length > 13 -> 28.sp
                    else -> 34.sp
                },
                fontWeight = FontWeight.Light,
                letterSpacing = if (input.isEmpty()) 0.sp else 0.8.sp,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )

            if (input.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .combinedClickableWithSound(
                            onClickLabel = stringResource(R.string.dialer_backspace_cd),
                            onClick = onBackspace,
                            onLongClick = onClear,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    DialerBackspaceIcon(
                        tint = NewSettingsDesign.AccentColor,
                        modifier = Modifier.size(26.dp),
                    )
                }
            } else {
                Spacer(modifier = Modifier.size(36.dp))
            }
        }

        // Circular outline keypad + centered green call button scaled proportionally
        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentAlignment = Alignment.Center,
        ) {
            val horizontalGap = 24.dp
            val verticalGap = 14.dp
            val maxByWidth = (maxWidth - horizontalGap * 2) / 3f
            val maxByHeight = (maxHeight - verticalGap * 4) / 5f
            val keySize = minOf(maxByWidth, maxByHeight).coerceIn(58.dp, 120.dp)
            val digitFontSize = (keySize.value * 0.40f).sp
            val digitLineHeight = (keySize.value * 0.41f).sp
            val lettersFontSize = (keySize.value * 0.112f).coerceAtLeast(9.5f).sp
            val plusSubFontSize = (keySize.value * 0.175f).coerceAtLeast(13f).sp

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(verticalGap),
            ) {
                DIALER_KEYPAD_ROWS.forEach { row ->
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(horizontalGap),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        row.forEach { key ->
                            val isSymbolOnly = key.value == "*" || key.value == "#"
                            Box(
                                modifier = Modifier
                                    .size(keySize)
                                    .clip(CircleShape)
                                    .border(1.5.dp, keyRingColor, CircleShape)
                                    .combinedClickableWithSound(
                                        onClickLabel = key.value,
                                        onClick = { onAppend(key.value) },
                                        onLongClick = key.longPressValue?.let { longVal ->
                                            { onAppend(longVal) }
                                        },
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (isSymbolOnly) {
                                    Text(
                                        text = key.value,
                                        color = NewSettingsDesign.TextPrimaryColor,
                                        fontSize = (keySize.value * 0.42f).sp,
                                        fontWeight = FontWeight.Light,
                                        textAlign = TextAlign.Center,
                                    )
                                } else {
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.Center,
                                    ) {
                                        Text(
                                            text = key.value,
                                            color = NewSettingsDesign.TextPrimaryColor,
                                            fontSize = digitFontSize,
                                            lineHeight = digitLineHeight,
                                            fontWeight = FontWeight.Light,
                                            textAlign = TextAlign.Center,
                                        )
                                        Text(
                                            text = key.letters,
                                            color = NewSettingsDesign.TextPrimaryColor.copy(alpha = 0.80f),
                                            fontSize = if (key.value == "0") plusSubFontSize else lettersFontSize,
                                            lineHeight = if (key.value == "0") plusSubFontSize else lettersFontSize,
                                            fontWeight = if (key.value == "0") FontWeight.Light else FontWeight.Medium,
                                            letterSpacing = if (key.value == "0") 0.sp else 1.4.sp,
                                            maxLines = 1,
                                            softWrap = false,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Bottom action: green circular call button or back-to-call button
                if (callActive) {
                    val backClick = rememberWrappedOnClick(onBackToCall)
                    Box(
                        modifier = Modifier
                            .width(keySize * 3 + horizontalGap * 2)
                            .height(keySize.coerceIn(50.dp, 62.dp))
                            .clip(RoundedCornerShape(NewSettingsDesign.ActionButtonCornerRadius))
                            .background(NewSettingsDesign.SelectedTintColor)
                            .clickable(onClick = backClick),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = stringResource(R.string.dialer_back_to_call_label),
                            color = NewSettingsDesign.AccentColor,
                            fontSize = NewSettingsDesign.ControlLabelSize,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                } else {
                    val callClick = rememberWrappedOnClick(onCall)
                    val callEnabled = input.isNotBlank()
                    Box(
                        modifier = Modifier
                            .size(keySize)
                            .clip(CircleShape)
                            .background(
                                if (callEnabled) NewSettingsDesign.SuccessColor
                                else NewSettingsDesign.SuccessColor.copy(alpha = 0.55f),
                            )
                            .clickable(
                                enabled = callEnabled,
                                onClickLabel = stringResource(R.string.dialer_call_cd),
                                onClick = callClick,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Phone,
                            contentDescription = stringResource(R.string.dialer_call_cd),
                            tint = Color.White,
                            modifier = Modifier.size((keySize.value * 0.42f).dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CallCircleButton(
    background: Color,
    contentDescription: String,
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    val wrappedClick = rememberWrappedOnClick(onClick)
    Box(
        modifier = Modifier
            .size(68.dp)
            .clip(CircleShape)
            .background(background)
            .clickable(onClickLabel = contentDescription, onClick = wrappedClick),
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}

@Composable
private fun DialerSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    placeholder: String,
    clearContentDescription: String,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = NewSettingsDesign.ActionButtonMinHeight)
            .clip(RoundedCornerShape(NewSettingsDesign.ControlRowCornerRadius))
            .background(NewSettingsDesign.resolvedSurfaceColor())
            .padding(
                horizontal = NewSettingsDesign.ControlRowPaddingHorizontal,
                vertical = NewSettingsDesign.ControlRowPaddingVertical,
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = Icons.Filled.Search,
            contentDescription = null,
            tint = NewSettingsDesign.TextMutedColor,
            modifier = Modifier.size(20.dp),
        )
        Box(
            modifier = Modifier.weight(1f),
            contentAlignment = Alignment.CenterStart,
        ) {
            if (query.isEmpty()) {
                Text(
                    text = placeholder,
                    color = NewSettingsDesign.TextMutedColor,
                    fontSize = NewSettingsDesign.OptionChipTextSize,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                singleLine = true,
                textStyle = TextStyle(
                    color = NewSettingsDesign.TextPrimaryColor,
                    fontSize = NewSettingsDesign.OptionChipTextSize,
                    fontWeight = FontWeight.Normal,
                ),
                cursorBrush = SolidColor(NewSettingsDesign.AccentColor),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (query.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .clickable(onClick = rememberWrappedOnClick { onQueryChange("") }),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = clearContentDescription,
                    tint = NewSettingsDesign.TextSecondaryColor,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
private fun DialerBackspaceIcon(
    tint: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(
            width = 1.8.dp.toPx(),
            cap = StrokeCap.Round,
            join = StrokeJoin.Round,
        )
        val path = Path().apply {
            moveTo(w * 0.34f, h * 0.22f)
            lineTo(w * 0.90f, h * 0.22f)
            lineTo(w * 0.90f, h * 0.78f)
            lineTo(w * 0.34f, h * 0.78f)
            lineTo(w * 0.10f, h * 0.50f)
            close()
        }
        drawPath(path = path, color = tint, style = stroke)
        drawLine(
            color = tint,
            start = Offset(w * 0.48f, h * 0.38f),
            end = Offset(w * 0.72f, h * 0.62f),
            strokeWidth = stroke.width,
            cap = StrokeCap.Round,
        )
        drawLine(
            color = tint,
            start = Offset(w * 0.72f, h * 0.38f),
            end = Offset(w * 0.48f, h * 0.62f),
            strokeWidth = stroke.width,
            cap = StrokeCap.Round,
        )
    }
}

@Composable
private fun DialerKeypadIcon(
    tint: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val r = size.minDimension * 0.10f
        val cols = listOf(0.22f, 0.50f, 0.78f)
        val rows = listOf(0.22f, 0.50f, 0.78f)
        rows.forEach { ry ->
            cols.forEach { cx ->
                drawCircle(
                    color = tint,
                    radius = r,
                    center = Offset(size.width * cx, size.height * ry),
                )
            }
        }
    }
}

@Composable
private fun CallUtilityButton(
    label: String,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: @Composable () -> Unit,
) {
    val wrappedClick = rememberWrappedOnClick(onClick)
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(NewSettingsDesign.ControlRowCornerRadius))
            .background(
                if (active) NewSettingsDesign.AccentColor
                else NewSettingsDesign.resolvedCardColor(),
            )
            .clickable(onClick = wrappedClick)
            .padding(vertical = 10.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        icon()
        Text(
            text = label,
            color = if (active) NewSettingsDesign.OnAccentColor else NewSettingsDesign.TextPrimaryColor,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun DialerTabButton(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val wrappedClick = rememberWrappedOnClick(onClick)
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(NewSettingsDesign.TabCornerRadius))
            .background(
                if (selected) NewSettingsDesign.SelectedTintColor
                else NewSettingsDesign.resolvedSurfaceColor(),
            )
            .clickable(onClick = wrappedClick)
            .padding(
                horizontal = NewSettingsDesign.TabPaddingHorizontal,
                vertical = NewSettingsDesign.TabPaddingVertical,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = if (selected) NewSettingsDesign.TextPrimaryColor else NewSettingsDesign.TextSecondaryColor,
            fontSize = NewSettingsDesign.TabTitleSize,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
private fun DialerCallLogRow(
    entry: PhoneBookCallLogEntry,
    quickDialNumbers: Set<String>,
    onCall: (String) -> Unit,
    onAddQuickDial: (name: String, number: String) -> Unit,
) {
    val typeAccent = callLogTypeColor(entry.type)
    val typeLabel = callLogTypeLabel(entry.type)
    val timeLabel = remember(entry.timeMillis, entry.rawTime) {
        entry.timeMillis?.let { formatCallLogTime(it) } ?: entry.rawTime
    }
    val dialTarget = entry.dialNumber.ifBlank { entry.phoneNumber }
    val normalized = normalizeDialPhoneNumber(dialTarget)
    val inQuickDial = normalized.isNotEmpty() && quickDialNumbers.contains(normalized)
    val wrappedCall = rememberWrappedOnClick { onCall(dialTarget) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(NewSettingsDesign.CardCornerRadius))
            .background(NewSettingsDesign.resolvedCardColor())
            .clickable(enabled = dialTarget.isNotBlank(), onClick = wrappedCall)
            .padding(horizontal = NewSettingsDesign.CardPadding, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(NewSettingsDesign.ControlRowCornerRadius))
                .background(typeAccent.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Filled.Phone,
                contentDescription = typeLabel,
                tint = typeAccent,
                modifier = Modifier.size(20.dp),
            )
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = entry.displayName,
                color = NewSettingsDesign.TextPrimaryColor,
                fontSize = 18.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val subtitle = buildString {
                if (entry.name.isNotBlank() && entry.phoneNumber.isNotBlank()) {
                    append(entry.phoneNumber)
                    append(" · ")
                }
                append(typeLabel)
                if (timeLabel.isNotBlank()) {
                    append(" · ")
                    append(timeLabel)
                }
            }
            Text(
                text = subtitle,
                color = if (entry.type == PhoneCallLogType.MISSED) {
                    NewSettingsDesign.DangerColor
                } else {
                    NewSettingsDesign.TextSecondaryColor
                },
                fontSize = 14.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (dialTarget.isNotBlank() && !inQuickDial) {
            ContactsActionIconButton(
                icon = Icons.Filled.Add,
                contentDescription = stringResource(R.string.contacts_phone_book_add_quick_dial),
                tint = NewSettingsDesign.AccentColor,
                onClick = { onAddQuickDial(entry.displayName, dialTarget) },
            )
        }
    }
}

@Composable
private fun DialerQuickDialRow(
    preset: LauncherPhonePreset,
    isDark: Boolean,
    onCall: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val tint = destinationContentColor(preset.colorHue, isDark)
    val wrappedCall = rememberWrappedOnClick(onCall)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(NewSettingsDesign.CardCornerRadius))
            .background(NewSettingsDesign.resolvedCardColor())
            .clickable(onClick = wrappedCall)
            .padding(horizontal = NewSettingsDesign.CardPadding, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(NewSettingsDesign.ControlRowCornerRadius))
                .background(NewSettingsDesign.resolvedCardElevatedColor()),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(phoneIconRes(preset.iconName)),
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(24.dp),
            )
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = preset.name,
                color = NewSettingsDesign.TextPrimaryColor,
                fontSize = 18.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = preset.number,
                color = NewSettingsDesign.TextSecondaryColor,
                fontSize = 14.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        ContactsActionIconButton(
            icon = Icons.Filled.Edit,
            contentDescription = stringResource(R.string.contacts_edit_action),
            tint = NewSettingsDesign.TextPrimaryColor,
            onClick = onEdit,
        )
        ContactsActionIconButton(
            icon = Icons.Filled.Delete,
            contentDescription = stringResource(R.string.contacts_delete_action),
            tint = NewSettingsDesign.DangerColor,
            onClick = onDelete,
        )
    }
}

@Composable
private fun DialerContactRow(
    contact: PhoneBookContact,
    onCall: (String) -> Unit,
    onAddQuickDial: (name: String, number: String) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(NewSettingsDesign.CardCornerRadius))
            .background(NewSettingsDesign.resolvedCardColor())
            .padding(horizontal = NewSettingsDesign.CardPadding, vertical = 11.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(NewSettingsDesign.ControlRowCornerRadius))
                    .background(NewSettingsDesign.AccentColor.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = contact.sortLetter.ifBlank { "#" },
                    color = NewSettingsDesign.AccentColor,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
            Text(
                text = contact.displayName,
                color = NewSettingsDesign.TextPrimaryColor,
                fontSize = 18.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
        contact.numbers.forEachIndexed { index, num ->
            if (index > 0) {
                HorizontalDivider(
                    modifier = Modifier.fillMaxWidth(),
                    thickness = 0.5.dp,
                    color = NewSettingsDesign.TextSecondaryColor.copy(alpha = 0.18f),
                )
            }
            val dialTarget = num.dialNumber.ifBlank { num.rawNumber }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = dialTarget.isNotBlank()) { onCall(dialTarget) }
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = num.rawNumber,
                    color = NewSettingsDesign.TextSecondaryColor,
                    fontSize = 16.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                ContactsActionChip(
                    label = stringResource(R.string.contacts_test_call_action),
                    icon = Icons.Filled.Phone,
                    accent = NewSettingsDesign.SuccessColor,
                    onClick = { onCall(dialTarget) },
                )
                ContactsActionIconButton(
                    icon = Icons.Filled.Add,
                    contentDescription = stringResource(R.string.contacts_phone_book_add_quick_dial),
                    tint = NewSettingsDesign.AccentColor,
                    onClick = { onAddQuickDial(contact.displayName, dialTarget) },
                )
            }
        }
    }
}

@Composable
private fun EmptyTabMessage(text: String) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(NewSettingsDesign.CardCornerRadius))
            .background(NewSettingsDesign.resolvedCardColor())
            .padding(20.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = NewSettingsDesign.TextSecondaryColor,
            fontSize = NewSettingsDesign.HelperTextSize,
            textAlign = TextAlign.Center,
        )
    }
}
