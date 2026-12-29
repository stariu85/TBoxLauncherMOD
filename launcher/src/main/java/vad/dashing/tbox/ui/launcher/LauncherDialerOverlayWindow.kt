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
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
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
                    TboxAppTheme(theme = 2) {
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

private enum class DialerTab {
    RECENTS,
    QUICK_DIAL,
    CONTACTS,
}

private val DIALER_KEYPAD_ROWS = listOf(
    listOf("1", "2", "3"),
    listOf("4", "5", "6"),
    listOf("7", "8", "9"),
    listOf("*", "0", "#"),
)

private fun isCallInProgress(state: PhoneCallState): Boolean =
    state == PhoneCallState.INCOMING ||
        state == PhoneCallState.DIALING ||
        state == PhoneCallState.ACTIVE ||
        state == PhoneCallState.HELD

@Composable
private fun LauncherDialerScreen(
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val isDark = LauncherThemeState.darkTheme

    val callSnapshot by PhoneCallStateRepository.snapshot.collectAsStateWithLifecycle()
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
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Header bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(NewSettingsDesign.AccentColor.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_dialer_call),
                    contentDescription = null,
                    tint = NewSettingsDesign.AccentColor,
                    modifier = Modifier.size(22.dp),
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                val subtitle = when {
                    !callSnapshot.hfpConnected -> stringResource(R.string.dialer_phone_disconnected)
                    !phoneBookSnapshot?.deviceName.isNullOrBlank() -> phoneBookSnapshot?.deviceName.orEmpty()
                    else -> null
                }
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        color = if (!callSnapshot.hfpConnected) {
                            NewSettingsDesign.WarningColor
                        } else {
                            NewSettingsDesign.TextSecondaryColor
                        },
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            val syncClick = rememberWrappedOnClick {
                if (!isBusy) {
                    scope.launch { PhoneBookSyncManager.reloadFromPhone(context) }
                }
            }
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(NewSettingsDesign.resolvedCardColor())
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
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
            val closeClick = rememberWrappedOnClick(onClose)
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(NewSettingsDesign.resolvedCardColor())
                    .clickable(onClick = closeClick),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = stringResource(R.string.dialer_close_cd),
                    tint = NewSettingsDesign.TextPrimaryColor,
                    modifier = Modifier.size(22.dp),
                )
            }
        }

        if (actionError != null) {
            Text(
                text = actionError.orEmpty(),
                color = NewSettingsDesign.DangerColor,
                fontSize = 13.sp,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(NewSettingsDesign.DangerColor.copy(alpha = 0.14f))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            )
        }

        if (errorState != null) {
            PhoneBookErrorBanner(
                error = errorState.kind,
                detail = errorState.detail,
            )
        }

        // Main 2-column content
        Row(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Left column: Active Call or Keypad
            Box(
                modifier = Modifier
                    .width(340.dp)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(NewSettingsDesign.CardCornerRadius))
                    .background(NewSettingsDesign.resolvedCardColor())
                    .padding(16.dp),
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
                        onCall = { placeCall(dialInput) },
                        onBackToCall = { showKeypadDuringCall = false },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }

            // Right column: Recents / Quick Dial / Contacts
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    DialerTabButton(
                        label = stringResource(R.string.dialer_tab_recents),
                        selected = activeTab == DialerTab.RECENTS,
                        onClick = { activeTab = DialerTab.RECENTS },
                        modifier = Modifier.weight(1f),
                    )
                    DialerTabButton(
                        label = stringResource(R.string.dialer_tab_quick_dial),
                        selected = activeTab == DialerTab.QUICK_DIAL,
                        onClick = { activeTab = DialerTab.QUICK_DIAL },
                        modifier = Modifier.weight(1f),
                    )
                    DialerTabButton(
                        label = stringResource(R.string.dialer_tab_contacts),
                        selected = activeTab == DialerTab.CONTACTS,
                        onClick = { activeTab = DialerTab.CONTACTS },
                        modifier = Modifier.weight(1f),
                    )
                }

                if (activeTab == DialerTab.CONTACTS || activeTab == DialerTab.RECENTS) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        singleLine = true,
                        placeholder = {
                            Text(
                                text = stringResource(R.string.contacts_phone_book_search_hint),
                                color = NewSettingsDesign.TextSecondaryColor,
                                fontSize = 14.sp,
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Filled.Search,
                                contentDescription = null,
                                tint = NewSettingsDesign.TextSecondaryColor,
                                modifier = Modifier.size(20.dp),
                            )
                        },
                        trailingIcon = if (searchQuery.isNotEmpty()) {
                            {
                                Icon(
                                    imageVector = Icons.Filled.Close,
                                    contentDescription = stringResource(R.string.contacts_phone_book_clear_search),
                                    tint = NewSettingsDesign.TextSecondaryColor,
                                    modifier = Modifier
                                        .size(20.dp)
                                        .clickable { searchQuery = "" },
                                )
                            }
                        } else {
                            null
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = NewSettingsDesign.TextPrimaryColor,
                            unfocusedTextColor = NewSettingsDesign.TextPrimaryColor,
                            focusedBorderColor = NewSettingsDesign.AccentColor,
                            unfocusedBorderColor = NewSettingsDesign.TextSecondaryColor.copy(alpha = 0.35f),
                        ),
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
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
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
                        if (presets.isEmpty()) {
                            EmptyTabMessage(stringResource(R.string.contacts_phones_empty))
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
                            tint = if (snapshot.micMuted) Color.White else NewSettingsDesign.TextPrimaryColor,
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
                            tint = if (snapshot.audioInHost) Color.White else NewSettingsDesign.TextPrimaryColor,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    CallUtilityButton(
                        label = stringResource(R.string.dialer_keypad_label),
                        active = false,
                        onClick = onOpenKeypad,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(
                            text = "###",
                            color = NewSettingsDesign.TextPrimaryColor,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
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
    onCall: () -> Unit,
    onBackToCall: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Number display
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(NewSettingsDesign.resolvedCardElevatedColor())
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = input.ifEmpty { stringResource(R.string.dialer_number_hint) },
                color = if (input.isEmpty()) {
                    NewSettingsDesign.TextSecondaryColor
                } else {
                    NewSettingsDesign.TextPrimaryColor
                },
                fontSize = if (input.isEmpty()) 16.sp else 24.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (input.isNotEmpty()) {
                val backspaceClick = rememberWrappedOnClick(onBackspace)
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .clickable(onClick = backspaceClick),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "⌫",
                        color = NewSettingsDesign.TextPrimaryColor,
                        fontSize = 20.sp,
                    )
                }
            }
        }

        // Digits grid
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            DIALER_KEYPAD_ROWS.forEach { row ->
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    row.forEach { digit ->
                        val keyClick = rememberWrappedOnClick { onAppend(digit) }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(14.dp))
                                .background(NewSettingsDesign.resolvedCardElevatedColor())
                                .clickable(onClick = keyClick),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = digit,
                                color = NewSettingsDesign.TextPrimaryColor,
                                fontSize = 28.sp,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    }
                }
            }
        }

        // Bottom actions
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(60.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (callActive) {
                val backClick = rememberWrappedOnClick(onBackToCall)
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(16.dp))
                        .background(NewSettingsDesign.AccentColor.copy(alpha = 0.2f))
                        .border(
                            1.dp,
                            NewSettingsDesign.AccentColor.copy(alpha = 0.6f),
                            RoundedCornerShape(16.dp),
                        )
                        .clickable(onClick = backClick),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(R.string.dialer_back_to_call_label),
                        color = NewSettingsDesign.TextPrimaryColor,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            } else {
                if (input.isNotEmpty()) {
                    val clearClick = rememberWrappedOnClick(onClear)
                    Box(
                        modifier = Modifier
                            .width(64.dp)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(16.dp))
                            .background(NewSettingsDesign.resolvedCardElevatedColor())
                            .clickable(onClick = clearClick),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = stringResource(R.string.dialer_backspace_cd),
                            tint = NewSettingsDesign.TextSecondaryColor,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
                val callClick = rememberWrappedOnClick(onCall)
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(16.dp))
                        .background(
                            if (input.isNotBlank()) NewSettingsDesign.SuccessColor
                            else NewSettingsDesign.SuccessColor.copy(alpha = 0.35f),
                        )
                        .clickable(enabled = input.isNotBlank(), onClick = callClick),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Filled.Phone,
                        contentDescription = stringResource(R.string.dialer_call_cd),
                        tint = Color.White,
                        modifier = Modifier.size(28.dp),
                    )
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
            .clip(RoundedCornerShape(12.dp))
            .background(
                if (active) NewSettingsDesign.AccentColor
                else NewSettingsDesign.resolvedCardElevatedColor(),
            )
            .clickable(onClick = wrappedClick)
            .padding(vertical = 10.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        icon()
        Text(
            text = label,
            color = if (active) Color.White else NewSettingsDesign.TextPrimaryColor,
            fontSize = 12.sp,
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
            .clip(RoundedCornerShape(10.dp))
            .background(
                if (selected) NewSettingsDesign.AccentColor.copy(alpha = 0.22f)
                else NewSettingsDesign.resolvedCardColor(),
            )
            .border(
                width = 1.dp,
                color = if (selected) NewSettingsDesign.AccentColor.copy(alpha = 0.65f)
                else NewSettingsDesign.TextSecondaryColor.copy(alpha = 0.2f),
                shape = RoundedCornerShape(10.dp),
            )
            .clickable(onClick = wrappedClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = if (selected) NewSettingsDesign.TextPrimaryColor else NewSettingsDesign.TextSecondaryColor,
            fontSize = 14.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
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
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(10.dp))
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
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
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
                fontSize = 13.sp,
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
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(10.dp))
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
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = preset.number,
                color = NewSettingsDesign.TextSecondaryColor,
                fontSize = 13.sp,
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
            .padding(horizontal = 14.dp, vertical = 12.dp),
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
                    .clip(RoundedCornerShape(10.dp))
                    .background(NewSettingsDesign.AccentColor.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = contact.sortLetter.ifBlank { "#" },
                    color = NewSettingsDesign.AccentColor,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
            Text(
                text = contact.displayName,
                color = NewSettingsDesign.TextPrimaryColor,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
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
                    fontSize = 15.sp,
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
            fontSize = 15.sp,
            textAlign = TextAlign.Center,
        )
    }
}
