package vad.dashing.tbox.ui.launcher

import android.content.Context
import android.graphics.Rect
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.unit.IntOffset
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import vad.dashing.tbox.CanDataViewModel
import vad.dashing.tbox.R
import vad.dashing.tbox.SettingsViewModel
import vad.dashing.tbox.TboxViewModel
import vad.dashing.tbox.phone.dialPhoneNumberOrRequestPermission
import vad.dashing.tbox.tbm.TbmAutomationItem
import vad.dashing.tbox.tbm.TbmRepositoryProvider
import vad.dashing.tbox.ui.LaunchableAppEntry
import vad.dashing.tbox.ui.clickableWithSound
import vad.dashing.tbox.ui.combinedClickableWithSound
import vad.dashing.tbox.ui.rememberLaunchableAppEntries
import vad.dashing.tbox.ui.theme.tboxCaption

private const val HOME_PAGE_INDICATOR_AUTO_HIDE_MS = 5_000L
private const val PROGRAM_WINDOW_PLACEHOLDER_TITLE_FONT_SIZE_SP = 24f

internal fun resolveProgramWindowPlaceholderTitleAlpha(
    floatingUiEnabled: Boolean,
    floatingSurfaceAlpha: Float,
): Float = if (floatingUiEnabled) {
    val rawPanelAlpha = floatingSurfaceAlpha.coerceIn(0f, 1f)
    (1f - (1f - rawPanelAlpha) * 0.40f).coerceIn(0.10f, 0.96f)
} else {
    1f
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LauncherRightPanel(
    canViewModel: CanDataViewModel,
    settingsViewModel: SettingsViewModel,
    @Suppress("UNUSED_PARAMETER") tboxViewModel: TboxViewModel,
    @Suppress("UNUSED_PARAMETER") onOpenApps: () -> Unit = {},
    configRevision: Int = 0,
    onConfigChanged: () -> Unit = {},
    isDragMode: Boolean = false,
    onSetDragMode: (Boolean) -> Unit = {},
    renderWallpaper: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val iconRevision by settingsViewModel.launcherAppIconRevision.collectAsStateWithLifecycle()
    val rawApps = rememberLaunchableAppEntries(settingsViewModel, iconRevision)
    val priority = remember(context) { LauncherOemAppSort.loadPriorityPackages(context) }
    val homeStoreRevision by LauncherHomeStore.revisionFlow.collectAsStateWithLifecycle()
    val homeCurrentPageRevision by LauncherAppConfigStore.homeCurrentPageRevisionFlow.collectAsStateWithLifecycle()
    val homeAutoPageSwitchRevision by LauncherAppConfigStore.homeAutoPageSwitchRevisionFlow.collectAsStateWithLifecycle()
    val splitPresetsRevision by LauncherSplitPresetStore.revisionFlow.collectAsStateWithLifecycle()
    val initialHomePage = remember(context) {
        LauncherAppConfigStore.homeCurrentPage(context)
    }
    val pagerState = rememberPagerState(
        initialPage = initialHomePage,
        pageCount = { HOME_PAGE_COUNT },
    )
    val autoPageRules = remember(context, configRevision, homeAutoPageSwitchRevision) {
        LauncherAppConfigStore.homeAutoPageRules(context)
    }
    val gearBoxMode by canViewModel.gearBoxMode.collectAsStateWithLifecycle()
    val gearBoxCurrentGear by canViewModel.gearBoxCurrentGear.collectAsStateWithLifecycle()
    val isManualGearbox by canViewModel.isManualGearbox.collectAsStateWithLifecycle()
    val huGearMode by vad.dashing.tbox.mbcan.UniversalCanRepository.huGearModeState.collectAsStateWithLifecycle()
    val reverseGearSwitch by vad.dashing.tbox.mbcan.UniversalCanRepository.reverseGearSwitchState.collectAsStateWithLifecycle()
    val parsedGear = LauncherDevVehicleState.gearSlotOverride
        ?: resolveActiveGearSlot(
            gearBoxMode = gearBoxMode,
            gearBoxCurrentGear = gearBoxCurrentGear,
            isManualGearbox = isManualGearbox,
            huGearMode = huGearMode,
            reverseGearSwitch = reverseGearSwitch,
        )
    var latchedGear by remember { mutableStateOf<Char?>(null) }
    SideEffect {
        if (parsedGear != null) latchedGear = parsedGear
    }
    val activeGear = parsedGear ?: latchedGear
    var autoPageWasInDrive by remember { mutableStateOf(false) }
    var autoPagePreviousPhase by remember { mutableStateOf<SmartAdasGearPhase?>(null) }
    var autoPageManuallySwiped by remember { mutableStateOf(false) }
    var lastAutoTargetPage by remember { mutableIntStateOf(initialHomePage) }
    val currentHomePage = pagerState.currentPage.coerceIn(0, HOME_PAGE_COUNT - 1)
    var pageIndicatorVisible by remember { mutableStateOf(true) }
    LaunchedEffect(currentHomePage) {
        pageIndicatorVisible = true
        delay(HOME_PAGE_INDICATOR_AUTO_HIDE_MS)
        pageIndicatorVisible = false
    }
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.settledPage }
            .distinctUntilChanged()
            .collect { settled ->
                LauncherAppConfigStore.setHomeCurrentPage(context, settled)
            }
    }
    LaunchedEffect(pagerState, context) {
        snapshotFlow { pagerState.isScrollInProgress }
            .distinctUntilChanged()
            .collect { scrolling ->
                if (scrolling) {
                    LauncherVirtualDisplayManager.onDesktopPageScrollStarted(context)
                } else {
                    LauncherVirtualDisplayManager.onDesktopPageSettled(
                        context = context,
                        pageIndex = pagerState.currentPage.coerceIn(0, HOME_PAGE_COUNT - 1),
                    )
                }
            }
    }
    LaunchedEffect(pagerState.currentPage, pagerState.isScrollInProgress) {
        if (!pagerState.isScrollInProgress && pagerState.currentPage != lastAutoTargetPage) {
            autoPageManuallySwiped = true
        }
    }
    LaunchedEffect(activeGear, autoPageRules, isDragMode) {
        if (!autoPageRules.enabled) {
            autoPageWasInDrive = false
            autoPagePreviousPhase = null
            autoPageManuallySwiped = false
            return@LaunchedEffect
        }
        if (isDragMode) return@LaunchedEffect
        val transition = resolveSmartAdasPanelPage(
            rules = autoPageRules,
            pageCount = HOME_PAGE_COUNT,
            activeGear = activeGear,
            wasInDrive = autoPageWasInDrive,
            previousPhase = autoPagePreviousPhase,
            currentPage = pagerState.currentPage,
            manuallySwipedInPhase = autoPageManuallySwiped,
        )
        val phaseChanged = autoPagePreviousPhase != null && autoPagePreviousPhase != transition.nextPhase
        if (phaseChanged) {
            autoPageManuallySwiped = false
        }
        autoPageWasInDrive = transition.nextWasInDrive
        autoPagePreviousPhase = transition.nextPhase
        if (transition.targetPage != pagerState.currentPage) {
            lastAutoTargetPage = transition.targetPage
            pagerState.animateScrollToPage(transition.targetPage)
            LauncherAppConfigStore.setHomeCurrentPage(context, transition.targetPage)
        }
    }
    LaunchedEffect(homeCurrentPageRevision) {
        val storedPage = LauncherAppConfigStore.homeCurrentPage(context)
        if (storedPage != pagerState.currentPage && storedPage != pagerState.targetPage) {
            pagerState.animateScrollToPage(storedPage)
        }
    }
    var pickerPageIndex by remember { mutableIntStateOf(initialHomePage) }
    val allHomeItems = remember(context, configRevision, homeStoreRevision) {
        LauncherHomeStore.loadAllPagesItems(context)
    }
    val allProgramWindowIds = remember(allHomeItems) {
        allHomeItems
            .filterIsInstance<LauncherHomeItem.ProgramWindow>()
            .mapTo(mutableSetOf()) { it.windowId }
    }
    LaunchedEffect(allProgramWindowIds) {
        LauncherVirtualDisplayManager.syncProgramWindowWidgets(allProgramWindowIds)
    }
    val homeItems = remember(context, configRevision, homeStoreRevision, pickerPageIndex) {
        LauncherHomeStore.loadItems(context, page = pickerPageIndex)
    }
    val autostartKey = remember(context, configRevision, homeStoreRevision) {
        LauncherHomeStore.autostartKey(context)
    }
    val splitPresets = remember(context, configRevision, splitPresetsRevision) {
        LauncherSplitPresetStore.loadPresets(context)
    }
    val validSplitIds = remember(splitPresets) { splitPresets.mapTo(mutableSetOf()) { it.id } }
    LaunchedEffect(allHomeItems, validSplitIds) {
        if (allHomeItems.any { it is LauncherHomeItem.Split && it.presetId !in validSplitIds }) {
            LauncherHomeStore.removeOrphanSplitReferences(context, validSplitIds)
            onConfigChanged()
        }
    }
    val visibleApps = rawApps
    val pickerApps = remember(visibleApps, priority) { LauncherOemAppSort.sortEntries(visibleApps, priority) }
    val appsByPackage = remember(visibleApps) { visibleApps.associateBy { it.packageName } }

    val scope = rememberCoroutineScope()
    val tbmRepository = remember(context) { TbmRepositoryProvider.get(context) }
    val tbmAutomations by tbmRepository.automations.collectAsStateWithLifecycle()

    val customWidgetRevision by LauncherCustomWidgetStore.revisionFlow.collectAsStateWithLifecycle()
    val customWidgets = remember(context, configRevision, customWidgetRevision, homeStoreRevision) {
        LauncherCustomWidgetStore.loadWidgets(context)
    }
    val customWidgetsById = remember(customWidgets) {
        customWidgets.associateBy { it.id }
    }
    val destinationPresetsRevision by LauncherDestinationPresetStore.revisionFlow.collectAsStateWithLifecycle()
    val destinationPresets = remember(context, configRevision, destinationPresetsRevision) {
        LauncherDestinationPresetStore.loadPresets(context)
    }
    val destinationPresetsById = remember(destinationPresets) {
        destinationPresets.associateBy { it.id }
    }
    val phonePresetsRevision by LauncherPhonePresetStore.revisionFlow.collectAsStateWithLifecycle()
    val phonePresets = remember(context, configRevision, phonePresetsRevision) {
        LauncherPhonePresetStore.loadPresets(context)
    }
    val phonePresetsById = remember(phonePresets) {
        phonePresets.associateBy { it.id }
    }

    var addMenuVisible by remember { mutableStateOf(false) }
    var appPickerVisible by remember { mutableStateOf(false) }
    var programWindowPickerVisible by remember { mutableStateOf(false) }
    var widgetPickerVisible by remember { mutableStateOf(false) }
    var appWidgetPickerVisible by remember { mutableStateOf(false) }
    var splitCreateVisible by remember { mutableStateOf(false) }
    var splitEditPreset by remember { mutableStateOf<LauncherSplitPreset?>(null) }
    var destinationPickerVisible by remember { mutableStateOf(false) }
    var destinationDialogVisible by remember { mutableStateOf(false) }
    var destinationEditSlot by remember { mutableIntStateOf(-1) }
    var phonePickerVisible by remember { mutableStateOf(false) }
    var phoneCreateDialogVisible by remember { mutableStateOf(false) }
    var phoneEditPreset by remember { mutableStateOf<LauncherPhonePreset?>(null) }
    var contextMenuItemKey by remember { mutableStateOf<String?>(null) }
    var selectedItemKey by remember { mutableStateOf<String?>(null) }
    var replaceIndex by remember { mutableIntStateOf(-1) }
    var settingsIndex by remember { mutableIntStateOf(-1) }
    LaunchedEffect(isDragMode) {
        if (!isDragMode) selectedItemKey = null
    }
    val vehicleStatusDialogVisible = LauncherVehicleStatusDialogState.isVisible

    var tbmAutomationPickerVisible by remember { mutableStateOf(false) }
    var tbmAutomationLoading by remember { mutableStateOf(false) }
    var tbmAutomationError by remember { mutableStateOf<String?>(null) }
    var selectedTbmAutomation by remember { mutableStateOf<TbmAutomationItem?>(null) }
    var tbmIconPickerVisible by remember { mutableStateOf(false) }
    var changeIconSlotIndex by remember { mutableIntStateOf(-1) }

    val gridColumnsRevision by LauncherAppConfigStore.gridColumnsRevisionFlow.collectAsStateWithLifecycle()
    val gridRowsRevision by LauncherAppConfigStore.gridRowsRevisionFlow.collectAsStateWithLifecycle()
    val gridCellSpacingRevision by LauncherAppConfigStore.gridCellSpacingRevisionFlow.collectAsStateWithLifecycle()
    val floatingCornerRadiusRevision by LauncherAppConfigStore.floatingUiCornerRadiusRevisionFlow.collectAsStateWithLifecycle()
    val desktopCornerRadiusDp = remember(context, floatingCornerRadiusRevision) { LauncherAppConfigStore.floatingUiCornerRadiusDp(context) }
    val homeIconScaleRevision by LauncherAppConfigStore.homeIconScaleRevisionFlow.collectAsStateWithLifecycle()

    val wallpaperRevision by LauncherAppConfigStore.wallpaperRevisionFlow.collectAsStateWithLifecycle()
    val wallpaperDarkRevision by LauncherAppConfigStore.wallpaperDarkRevisionFlow.collectAsStateWithLifecycle()
    val wallpaperLightRevision by LauncherAppConfigStore.wallpaperLightRevisionFlow.collectAsStateWithLifecycle()
    val isDarkTheme = LauncherThemeState.darkTheme
    val activeWallpaperRevision = if (isDarkTheme) wallpaperDarkRevision else wallpaperLightRevision
    val activeWallpaperUri = remember(context, isDarkTheme, activeWallpaperRevision) {
        if (isDarkTheme) {
            LauncherAppConfigStore.wallpaperDarkUri(context)
        } else {
            LauncherAppConfigStore.wallpaperLightUri(context)
        }
    }
    val wallpaperScaleMode = remember(context, wallpaperRevision) {
        LauncherAppConfigStore.wallpaperScaleMode(context)
    }

    val anyLocalDialog = addMenuVisible || appPickerVisible || programWindowPickerVisible ||
        widgetPickerVisible || appWidgetPickerVisible ||
        splitCreateVisible || destinationPickerVisible || destinationDialogVisible || destinationEditSlot >= 0 ||
        phonePickerVisible || phoneCreateDialogVisible || phoneEditPreset != null ||
        vehicleStatusDialogVisible ||
        tbmAutomationPickerVisible || tbmIconPickerVisible ||
        contextMenuItemKey != null || replaceIndex >= 0 || settingsIndex >= 0
    LaunchedEffect(anyLocalDialog) {
        LauncherOverlayElevator.setHoldSource("right_panel_dialog", anyLocalDialog)
    }
    LaunchedEffect(currentHomePage, anyLocalDialog) {
        if (!anyLocalDialog) {
            pickerPageIndex = currentHomePage
        }
    }

    var pickerSlotIndex by remember { mutableIntStateOf(-1) }
    val desktopFullToastMsg = stringResource(R.string.widget_builder_desktop_full_toast)

    LauncherAppPickerDialog(
        visible = appPickerVisible || replaceIndex >= 0,
        title = stringResource(R.string.launcher_grid_pick_app),
        apps = pickerApps,
        onDismiss = {
            appPickerVisible = false
            replaceIndex = -1
            pickerSlotIndex = -1
        },
        onPick = { app ->
            if (replaceIndex >= 0) {
                LauncherHomeStore.replaceAtSlot(context, replaceIndex, LauncherHomeItem.App(app.packageName, replaceIndex), page = pickerPageIndex)
            } else {
                val added = LauncherHomeStore.addApp(context, app.packageName, targetSlot = pickerSlotIndex, page = pickerPageIndex)
                if (!added) {
                    Toast.makeText(context, desktopFullToastMsg, Toast.LENGTH_SHORT).show()
                }
            }
            onConfigChanged()
            appPickerVisible = false
            replaceIndex = -1
            pickerSlotIndex = -1
        },
    )

    LauncherAppPickerDialog(
        visible = programWindowPickerVisible,
        title = stringResource(R.string.home_program_window_picker_title),
        apps = pickerApps,
        onDismiss = {
            programWindowPickerVisible = false
            pickerSlotIndex = -1
        },
        onPick = { app ->
            val added = LauncherHomeStore.addProgramWindow(
                context = context,
                packageName = app.packageName,
                targetSlot = pickerSlotIndex,
                page = pickerPageIndex,
            )
            if (!added) {
                val message = if (
                    LauncherHomeStore.countProgramWindows(context) >=
                    LauncherHomeStore.MAX_PROGRAM_WINDOWS
                ) {
                    R.string.home_program_window_limit_reached
                } else {
                    R.string.home_program_window_no_space
                }
                Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
            }
            onConfigChanged()
            programWindowPickerVisible = false
            pickerSlotIndex = -1
        },
    )

    LauncherSplitPresetCreateDialog(
        visible = splitCreateVisible,
        apps = pickerApps,
        initialPreset = splitEditPreset,
        pinToHomeOnSave = false,
        onDismiss = {
            splitCreateVisible = false
            splitEditPreset = null
        },
        onSaved = {
            if (splitEditPreset == null) {
                val latestPreset = LauncherSplitPresetStore.loadPresets(context).lastOrNull()
                if (latestPreset != null) {
                    val added = LauncherHomeStore.addSplit(context, latestPreset.id, targetSlot = pickerSlotIndex, page = pickerPageIndex)
                    if (!added) {
                        Toast.makeText(context, desktopFullToastMsg, Toast.LENGTH_SHORT).show()
                    }
                }
            }
            onConfigChanged()
            pickerSlotIndex = -1
        },
    )

    val editDestinationItem = remember(homeItems, destinationEditSlot) {
        if (destinationEditSlot >= 0) {
            homeItems.firstOrNull { it.slotIndex == destinationEditSlot } as? LauncherHomeItem.Destination
        } else {
            null
        }
    }
    val editDestinationPreset = editDestinationItem?.presetId?.let { destinationPresetsById[it] }

    LauncherDestinationShortcutDialog(
        visible = destinationDialogVisible || destinationEditSlot >= 0,
        initialTitle = editDestinationPreset?.title ?: editDestinationItem?.title,
        initialUrl = editDestinationPreset?.url ?: editDestinationItem?.url,
        initialIconName = editDestinationPreset?.iconName ?: editDestinationItem?.iconName ?: "house",
        initialColorHue = editDestinationPreset?.colorHue ?: editDestinationItem?.colorHue,
        initialOpenInProgramWindow = editDestinationPreset?.openInProgramWindow
            ?: editDestinationItem?.openInProgramWindow
            ?: false,
        onDismiss = {
            destinationDialogVisible = false
            destinationEditSlot = -1
            pickerSlotIndex = -1
        },
        onSave = { iconName, title, url, colorHue, openInProgramWindow ->
            if (destinationEditSlot >= 0) {
                val presetId = editDestinationItem?.presetId
                if (!presetId.isNullOrBlank()) {
                    val saved = LauncherDestinationPresetStore.upsertPreset(
                        context = context,
                        preset = LauncherDestinationPreset(
                            id = presetId,
                            title = title,
                            url = url,
                            iconName = iconName,
                            colorHue = colorHue,
                            openInProgramWindow = openInProgramWindow,
                        ),
                    )
                    LauncherHomeStore.syncDestinationPresetSnapshots(context, saved)
                } else {
                    LauncherHomeStore.updateDestination(
                        context = context,
                        slotIndex = destinationEditSlot,
                        title = title,
                        url = url,
                        iconName = iconName,
                        colorHue = colorHue,
                        openInProgramWindow = openInProgramWindow,
                        page = pickerPageIndex,
                    )
                }
            } else {
                val saved = LauncherDestinationPresetStore.upsertPreset(
                    context = context,
                    preset = LauncherDestinationPreset(
                        id = LauncherDestinationPresetStore.newId(),
                        title = title,
                        url = url,
                        iconName = iconName,
                        colorHue = colorHue,
                        openInProgramWindow = openInProgramWindow,
                    ),
                )
                val added = LauncherHomeStore.addDestinationPreset(
                    context = context,
                    preset = saved,
                    targetSlot = pickerSlotIndex,
                    page = pickerPageIndex,
                )
                if (!added) {
                    Toast.makeText(context, desktopFullToastMsg, Toast.LENGTH_SHORT).show()
                }
            }
            destinationDialogVisible = false
            destinationEditSlot = -1
            pickerSlotIndex = -1
            onConfigChanged()
        },
    )

    LauncherPhonePresetDialog(
        visible = phoneCreateDialogVisible || phoneEditPreset != null,
        initialPreset = phoneEditPreset,
        onDismiss = {
            phoneCreateDialogVisible = false
            phoneEditPreset = null
            pickerSlotIndex = -1
        },
        onSave = { iconName, name, number, showNumber, colorHue ->
            val editing = phoneEditPreset
            val saved = LauncherPhonePresetStore.upsertPreset(
                context = context,
                preset = LauncherPhonePreset(
                    id = editing?.id ?: LauncherPhonePresetStore.newId(),
                    name = name,
                    number = number,
                    showNumber = showNumber,
                    iconName = iconName,
                    colorHue = colorHue,
                ),
            )
            if (editing != null) {
                LauncherHomeStore.syncPhonePresetSnapshots(context, saved)
            } else {
                val added = LauncherHomeStore.addPhoneContact(
                    context = context,
                    preset = saved,
                    targetSlot = pickerSlotIndex,
                    page = pickerPageIndex,
                )
                if (!added) {
                    Toast.makeText(context, desktopFullToastMsg, Toast.LENGTH_SHORT).show()
                }
            }
            phoneCreateDialogVisible = false
            phoneEditPreset = null
            pickerSlotIndex = -1
            onConfigChanged()
        },
    )

    LauncherTbmAutomationPickerDialog(
        visible = tbmAutomationPickerVisible,
        isLoading = tbmAutomationLoading,
        automations = tbmAutomations,
        errorMessage = tbmAutomationError,
        onDismiss = {
            tbmAutomationPickerVisible = false
        },
        onPick = { automation ->
            selectedTbmAutomation = automation
            tbmAutomationPickerVisible = false
            tbmIconPickerVisible = true
        },
    )

    LauncherTbmAutomationEditDialog(
        visible = tbmIconPickerVisible || changeIconSlotIndex >= 0,
        initialAutomationName = if (changeIconSlotIndex >= 0) {
            (homeItems.firstOrNull { it.slotIndex == changeIconSlotIndex } as? LauncherHomeItem.TbmAutomation)?.automationName ?: ""
        } else {
            selectedTbmAutomation?.name ?: ""
        },
        initialIconName = if (changeIconSlotIndex >= 0) {
            (homeItems.firstOrNull { it.slotIndex == changeIconSlotIndex } as? LauncherHomeItem.TbmAutomation)?.iconName ?: "play"
        } else "play",
        onDismiss = {
            tbmIconPickerVisible = false
            changeIconSlotIndex = -1
            selectedTbmAutomation = null
        },
        onSave = { iconName, customTitle ->
            if (changeIconSlotIndex >= 0) {
                LauncherHomeStore.updateTbmAutomation(context, changeIconSlotIndex, iconName, customTitle, page = pickerPageIndex)
            } else {
                selectedTbmAutomation?.let { auto ->
                    val added = LauncherHomeStore.addTbmAutomation(
                        context = context,
                        automationId = auto.id,
                        automationName = customTitle,
                        iconName = iconName,
                        targetSlot = pickerSlotIndex,
                        page = pickerPageIndex,
                    )
                    if (!added) {
                        Toast.makeText(context, desktopFullToastMsg, Toast.LENGTH_SHORT).show()
                    }
                }
            }
            onConfigChanged()
            tbmIconPickerVisible = false
            changeIconSlotIndex = -1
            selectedTbmAutomation = null
            pickerSlotIndex = -1
        },
    )

    if (addMenuVisible) {
        LauncherDarkAlertDialog(
            onDismissRequest = { addMenuVisible = false },
            maxWidth = LAUNCHER_ENLARGED_DIALOG_MAX_WIDTH,
            title = { Text(stringResource(R.string.launcher_home_add_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = stringResource(R.string.launcher_home_add_app),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable {
                                addMenuVisible = false
                                appPickerVisible = true
                            }
                            .padding(12.dp),
                        color = LauncherColors.TextPrimary,
                    )
                    Text(
                        text = stringResource(R.string.launcher_home_add_split),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable {
                                addMenuVisible = false
                                splitEditPreset = null
                                splitCreateVisible = true
                            }
                            .padding(12.dp),
                        color = LauncherColors.TextPrimary,
                    )
                    Text(
                        text = stringResource(R.string.launcher_home_add_destination),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable {
                                addMenuVisible = false
                                destinationPickerVisible = true
                            }
                            .padding(12.dp),
                        color = LauncherColors.TextPrimary,
                    )
                    Text(
                        text = stringResource(R.string.launcher_home_add_phone),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable {
                                addMenuVisible = false
                                phonePickerVisible = true
                            }
                            .padding(12.dp),
                        color = LauncherColors.TextPrimary,
                    )
                    Text(
                        text = stringResource(R.string.launcher_home_add_dialer),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable {
                                addMenuVisible = false
                                val added = LauncherHomeStore.addDialer(
                                    context = context,
                                    targetSlot = pickerSlotIndex,
                                    page = pickerPageIndex,
                                )
                                if (!added) {
                                    Toast.makeText(context, desktopFullToastMsg, Toast.LENGTH_SHORT).show()
                                }
                                onConfigChanged()
                                pickerSlotIndex = -1
                            }
                            .padding(12.dp),
                        color = LauncherColors.TextPrimary,
                    )
                    val notConnectedMsg = stringResource(R.string.launcher_tbm_automations_not_connected)
                    Text(
                        text = stringResource(R.string.launcher_home_add_tbm_automation),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable {
                                addMenuVisible = false
                                tbmAutomationPickerVisible = true
                                tbmAutomationLoading = true
                                tbmAutomationError = null
                                scope.launch {
                                    val res = tbmRepository.refreshAutomations()
                                    tbmAutomationLoading = false
                                    if (res.isFailure) {
                                        val errText = res.exceptionOrNull()?.message?.takeIf { it.isNotBlank() } ?: notConnectedMsg
                                        tbmAutomationError = errText
                                    }
                                }
                            }
                            .padding(12.dp),
                        color = LauncherColors.TextPrimary,
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable {
                                addMenuVisible = false
                                programWindowPickerVisible = true
                            }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.home_add_program_window),
                            color = LauncherColors.TextPrimary,
                            fontWeight = FontWeight.Medium,
                        )
                        Text(
                            text = stringResource(R.string.home_add_program_window_desc),
                            color = LauncherColors.TextMuted,
                            fontSize = 11.sp,
                            lineHeight = 14.sp,
                        )
                    }
                    Text(
                        text = stringResource(R.string.home_add_widget),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable {
                                addMenuVisible = false
                                widgetPickerVisible = true
                            }
                            .padding(12.dp),
                        color = LauncherColors.AccentCyan,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { addMenuVisible = false }) {
                    Text(stringResource(R.string.action_done))
                }
            },
        )
    }

    if (destinationPickerVisible) {
        LauncherDarkAlertDialog(
            onDismissRequest = {
                destinationPickerVisible = false
                pickerSlotIndex = -1
            },
            title = { Text(stringResource(R.string.contacts_picker_destination_title)) },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = stringResource(R.string.contacts_picker_new_destination),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(LauncherColors.AccentCyan.copy(alpha = 0.16f))
                            .clickable {
                                destinationPickerVisible = false
                                destinationDialogVisible = true
                            }
                            .padding(12.dp),
                        color = LauncherColors.AccentCyan,
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (destinationPresets.isNotEmpty()) {
                        Text(
                            text = stringResource(R.string.new_settings_contacts_destinations_title),
                            color = LauncherColors.TextMuted,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                        destinationPresets.forEach { preset ->
                            val tint = destinationContentColor(preset.colorHue, LauncherThemeState.darkTheme)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(LauncherColors.CardDark)
                                    .clickable {
                                        val added = LauncherHomeStore.addDestinationPreset(
                                            context = context,
                                            preset = preset,
                                            targetSlot = pickerSlotIndex,
                                            page = pickerPageIndex,
                                        )
                                        if (!added) {
                                            Toast.makeText(context, desktopFullToastMsg, Toast.LENGTH_SHORT).show()
                                        }
                                        onConfigChanged()
                                        destinationPickerVisible = false
                                        pickerSlotIndex = -1
                                    }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    painter = painterResource(destinationIconRes(preset.iconName)),
                                    contentDescription = null,
                                    tint = tint,
                                    modifier = Modifier.size(20.dp),
                                )
                                Text(
                                    text = preset.title,
                                    color = LauncherColors.TextPrimary,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Icon(
                                    imageVector = Icons.Filled.Add,
                                    contentDescription = null,
                                    tint = LauncherColors.AccentCyan,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                    Text(
                        text = stringResource(R.string.contacts_open_settings_action),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(LauncherColors.CardDarkElevated)
                            .clickable {
                                destinationPickerVisible = false
                                pickerSlotIndex = -1
                                onSetDragMode(false)
                                openContactsSettings(
                                    context = context,
                                    subcategoryId = NEW_SETTINGS_SUBCATEGORY_CONTACTS_DESTINATIONS_ID,
                                )
                            }
                            .padding(12.dp),
                        color = LauncherColors.TextSecondary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        destinationPickerVisible = false
                        pickerSlotIndex = -1
                    },
                ) {
                    Text(stringResource(R.string.action_done))
                }
            },
        )
    }

    if (phonePickerVisible) {
        LauncherDarkAlertDialog(
            onDismissRequest = {
                phonePickerVisible = false
                pickerSlotIndex = -1
            },
            title = { Text(stringResource(R.string.contacts_picker_phone_title)) },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = stringResource(R.string.contacts_picker_new_phone),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(LauncherColors.AccentCyan.copy(alpha = 0.16f))
                            .clickable {
                                phonePickerVisible = false
                                phoneEditPreset = null
                                phoneCreateDialogVisible = true
                            }
                            .padding(12.dp),
                        color = LauncherColors.AccentCyan,
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (phonePresets.isNotEmpty()) {
                        Text(
                            text = stringResource(R.string.new_settings_contacts_phones_title),
                            color = LauncherColors.TextMuted,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                        phonePresets.forEach { preset ->
                            val tint = destinationContentColor(preset.colorHue, LauncherThemeState.darkTheme)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(LauncherColors.CardDark)
                                    .clickable {
                                        val added = LauncherHomeStore.addPhoneContact(
                                            context = context,
                                            preset = preset,
                                            targetSlot = pickerSlotIndex,
                                            page = pickerPageIndex,
                                        )
                                        if (!added) {
                                            Toast.makeText(context, desktopFullToastMsg, Toast.LENGTH_SHORT).show()
                                        }
                                        onConfigChanged()
                                        phonePickerVisible = false
                                        pickerSlotIndex = -1
                                    }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    painter = painterResource(phoneIconRes(preset.iconName)),
                                    contentDescription = null,
                                    tint = tint,
                                    modifier = Modifier.size(20.dp),
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = preset.name,
                                        color = LauncherColors.TextPrimary,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = preset.number,
                                        color = LauncherColors.TextMuted,
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Icon(
                                    imageVector = Icons.Filled.Add,
                                    contentDescription = null,
                                    tint = LauncherColors.AccentCyan,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                    Text(
                        text = stringResource(R.string.contacts_open_settings_action),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(LauncherColors.CardDarkElevated)
                            .clickable {
                                phonePickerVisible = false
                                pickerSlotIndex = -1
                                onSetDragMode(false)
                                openContactsSettings(
                                    context = context,
                                    subcategoryId = NEW_SETTINGS_SUBCATEGORY_CONTACTS_PHONES_ID,
                                )
                            }
                            .padding(12.dp),
                        color = LauncherColors.TextSecondary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        phonePickerVisible = false
                        pickerSlotIndex = -1
                    },
                ) {
                    Text(stringResource(R.string.action_done))
                }
            },
        )
    }

    if (widgetPickerVisible) {
        val desktopFullMsg = stringResource(R.string.widget_builder_desktop_full_toast)
        val desktopAddedFmt = stringResource(R.string.widget_builder_added_to_desktop_toast, "__NAME__")
        LauncherDarkAlertDialog(
            onDismissRequest = {
                widgetPickerVisible = false
                pickerSlotIndex = -1
            },
            title = { Text(stringResource(R.string.home_add_widget_dialog_title)) },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = stringResource(R.string.home_add_widget_create_new),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(LauncherColors.AccentCyan.copy(alpha = 0.16f))
                            .clickable {
                                widgetPickerVisible = false
                                pickerSlotIndex = -1
                                onSetDragMode(false)
                                openWidgetBuilderSettings(context)
                            }
                            .padding(12.dp),
                        color = LauncherColors.AccentCyan,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = stringResource(R.string.home_add_widget_android),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(LauncherColors.CardDark)
                            .clickable {
                                widgetPickerVisible = false
                                appWidgetPickerVisible = true
                            }
                            .padding(12.dp),
                        color = LauncherColors.TextPrimary,
                        fontWeight = FontWeight.Medium,
                    )
                    if (customWidgets.isNotEmpty()) {
                        Text(
                            text = stringResource(R.string.widget_builder_saved_title),
                            color = LauncherColors.TextMuted,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                        customWidgets.forEach { w ->
                            val kindLabelRes = when (w.kind) {
                                CustomWidgetKind.TELEMETRY -> R.string.widget_builder_kind_telemetry
                                CustomWidgetKind.CONTROLS -> R.string.widget_builder_kind_controls
                                CustomWidgetKind.HYBRID -> R.string.widget_builder_kind_hybrid
                                CustomWidgetKind.LIST -> R.string.widget_builder_kind_list
                                CustomWidgetKind.APP_WIDGET -> R.string.widget_builder_kind_app_widget
                                CustomWidgetKind.MEDIA_PLAYER -> R.string.widget_builder_kind_media_player
                                CustomWidgetKind.CAMD_CAMERA -> R.string.widget_builder_kind_camd_camera
                                CustomWidgetKind.TRIP_TRACK,
                                CustomWidgetKind.VEHICLE_STATUS,
                                CustomWidgetKind.ODOMETER,
                                CustomWidgetKind.FUEL,
                                CustomWidgetKind.TEMPERATURE,
                                CustomWidgetKind.SETTINGS,
                                -> R.string.widget_builder_kind_standard
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(LauncherColors.CardDark)
                                    .clickable {
                                        val ok = LauncherHomeStore.addCustomWidget(
                                            context = context,
                                            widgetId = w.id,
                                            spanX = w.defaultSpanX,
                                            spanY = w.defaultSpanY,
                                            targetSlot = pickerSlotIndex,
                                            page = pickerPageIndex,
                                        )
                                        if (ok) {
                                            onConfigChanged()
                                            Toast.makeText(
                                                context,
                                                desktopAddedFmt.replace("__NAME__", w.name),
                                                Toast.LENGTH_SHORT,
                                            ).show()
                                        } else {
                                            Toast.makeText(context, desktopFullMsg, Toast.LENGTH_SHORT).show()
                                        }
                                        widgetPickerVisible = false
                                        pickerSlotIndex = -1
                                    }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = w.name,
                                        color = LauncherColors.TextPrimary,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = "${stringResource(kindLabelRes)} · ${w.defaultSpanX}×${w.defaultSpanY}",
                                        color = LauncherColors.TextMuted,
                                        fontSize = 11.sp,
                                    )
                                }
                                Icon(
                                    imageVector = Icons.Filled.Add,
                                    contentDescription = null,
                                    tint = LauncherColors.AccentCyan,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        widgetPickerVisible = false
                        pickerSlotIndex = -1
                    },
                ) {
                    Text(stringResource(R.string.action_done))
                }
            },
        )
    }

    run {
        val desktopFullMsg = stringResource(R.string.widget_builder_desktop_full_toast)
        val desktopAddedFmt = stringResource(R.string.widget_builder_added_to_desktop_toast, "__NAME__")
        LauncherAppWidgetPickerDialog(
            visible = appWidgetPickerVisible,
            onDismiss = {
                appWidgetPickerVisible = false
                pickerSlotIndex = -1
            },
            onPicked = { spec ->
                val ok = LauncherHomeStore.addCustomWidget(
                    context = context,
                    widgetId = spec.id,
                    spanX = spec.defaultSpanX,
                    spanY = spec.defaultSpanY,
                    targetSlot = pickerSlotIndex,
                    page = pickerPageIndex,
                )
                if (ok) {
                    onConfigChanged()
                    Toast.makeText(
                        context,
                        desktopAddedFmt.replace("__NAME__", spec.name),
                        Toast.LENGTH_SHORT,
                    ).show()
                } else {
                    Toast.makeText(context, desktopFullMsg, Toast.LENGTH_SHORT).show()
                }
                appWidgetPickerVisible = false
                pickerSlotIndex = -1
            },
        )
    }

    val settingsItem = if (settingsIndex >= 0) homeItems.firstOrNull { it.slotIndex == settingsIndex } as? LauncherHomeItem.App else null
    LauncherRightPanelAppSettingsDialog(
        settingsItem = settingsItem,
        settingsIndex = settingsIndex,
        appsByPackage = appsByPackage,
        context = context,
        onConfigChanged = onConfigChanged,
        onDismiss = { settingsIndex = -1 },
        onReplace = {
            replaceIndex = settingsIndex
            settingsIndex = -1
        },
    )

    if (vehicleStatusDialogVisible) {
        LauncherVehicleStatusDialog(
            onDismissRequest = { LauncherVehicleStatusDialogState.hide() },
        )
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .then(if (renderWallpaper) Modifier.background(LauncherColors.CanvasDark) else Modifier)
            .onGloballyPositioned { coordinates ->
                val rect = coordinates.boundsInWindow()
                LauncherEmbeddedBoundsState.embeddedZoneBounds = Rect(
                    rect.left.toInt(),
                    rect.top.toInt(),
                    rect.right.toInt(),
                    rect.bottom.toInt(),
                )
            },
    ) {
        if (renderWallpaper) {
            LauncherDesktopWallpaperLayer(
                activeWallpaperUri = activeWallpaperUri,
                wallpaperRevision = activeWallpaperRevision,
                isDarkTheme = isDarkTheme,
                scaleMode = wallpaperScaleMode,
                modifier = Modifier.fillMaxSize(),
            )
        }

        val floatingUiRevision by LauncherAppConfigStore.experimentalFloatingUiRevisionFlow
            .collectAsStateWithLifecycle()
        val floatingUiEnabled = remember(context, floatingUiRevision) {
            LauncherAppConfigStore.experimentalFloatingUi(context)
        }
        val cardBorderRevision by LauncherAppConfigStore.floatingUiCardBorderRevisionFlow
            .collectAsStateWithLifecycle()
        val cardBorderEnabled = remember(context, cardBorderRevision) {
            LauncherAppConfigStore.floatingUiCardBorder(context)
        }
        val desktopCardBorderEnabled = resolveRightPanelTopWidgetBorderEnabled(
            floatingUiEnabled = floatingUiEnabled,
            cardBorderEnabled = cardBorderEnabled,
        )

        val vdUiState by LauncherVirtualDisplayManager.uiState.collectAsStateWithLifecycle()
        val hideDesktopContentForFloatingVd = shouldHideDesktopContentForVisibleVd(
            floatingUiEnabled = floatingUiEnabled,
            state = vdUiState,
        )

        val gridPadStartDp = 10.dp
        val gridPadEndDp = if (floatingUiEnabled) FLOATING_CARD_OUTER_MARGIN else 10.dp
        val gridPadTopDp = if (floatingUiEnabled) FLOATING_CARD_OUTER_MARGIN else 10.dp
        val gridPadBottomDp = if (floatingUiEnabled) FLOATING_CARD_OUTER_MARGIN else 10.dp

        Column(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    alpha = if (hideDesktopContentForFloatingVd) 0f else 1f
                },
        ) {
            val density = LocalDensity.current
            val viewConfiguration = LocalViewConfiguration.current
            val latestContext by rememberUpdatedState(context)
            val gridPadStartPx = with(density) { gridPadStartDp.toPx() }
            val gridPadEndPx = with(density) { gridPadEndDp.toPx() }
            val gridPadTopPx = with(density) { gridPadTopDp.toPx() }
            val gridPadBottomPx = with(density) { gridPadBottomDp.toPx() }

            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .onGloballyPositioned { coordinates ->
                        val rect = coordinates.boundsInWindow()
                        LauncherEmbeddedBoundsState.dockGridTopPx =
                            (rect.top + gridPadTopPx).roundToInt()
                    },
            ) {
                val pagerWidthPx = with(density) { maxWidth.toPx() }
                val pagerHeightPx = with(density) { maxHeight.toPx() }
                val gridAvailWidthPx = (pagerWidthPx - gridPadStartPx - gridPadEndPx).coerceAtLeast(1f)
                val gridAvailHeightPx = (pagerHeightPx - gridPadTopPx - gridPadBottomPx).coerceAtLeast(1f)
                val longSwipeThresholdPx = remember(gridAvailWidthPx, density) {
                    maxOf(with(density) { 160.dp.toPx() }, gridAvailWidthPx * 0.22f)
                }
                val activationSlopPx = remember(viewConfiguration) {
                    viewConfiguration.touchSlop * 2f
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(pagerState, longSwipeThresholdPx, activationSlopPx) {
                            awaitEachGesture {
                                val down = awaitFirstDown(
                                    requireUnconsumed = false,
                                    pass = PointerEventPass.Main,
                                )
                                val startPage = pagerState.currentPage.coerceIn(0, HOME_PAGE_COUNT - 1)
                                var totalDx = 0f
                                var totalDy = 0f
                                var draggingPage = false
                                var cancelled = false
                                while (true) {
                                    val event = awaitPointerEvent(pass = PointerEventPass.Main)
                                    val change = event.changes.firstOrNull { it.id == down.id }
                                    if (change == null) {
                                        cancelled = true
                                        break
                                    }
                                    if (!change.pressed) {
                                        break
                                    }
                                    if (!draggingPage && change.isConsumed) {
                                        cancelled = true
                                        break
                                    }
                                    val delta = change.positionChange()
                                    totalDx += delta.x
                                    totalDy += delta.y
                                    if (!draggingPage) {
                                        if (abs(totalDy) > activationSlopPx && abs(totalDy) > abs(totalDx)) {
                                            cancelled = true
                                            break
                                        }
                                        if (abs(totalDx) > activationSlopPx && abs(totalDx) > abs(totalDy) * 1.4f) {
                                            draggingPage = true
                                            selectedItemKey = null
                                            LauncherVirtualDisplayManager.onDesktopPageScrollStarted(
                                                latestContext,
                                            )
                                        }
                                    }
                                    if (draggingPage) {
                                        change.consume()
                                        pagerState.dispatchRawDelta(-delta.x)
                                    }
                                }
                                if (draggingPage) {
                                    val targetPage = if (cancelled) {
                                        startPage
                                    } else {
                                        resolveHomePageSwipeTarget(
                                            currentPage = startPage,
                                            pageCount = HOME_PAGE_COUNT,
                                            totalDragX = totalDx,
                                            longSwipeThresholdPx = longSwipeThresholdPx,
                                        )
                                    }
                                    scope.launch {
                                        pagerState.animateScrollToPage(targetPage)
                                        LauncherAppConfigStore.setHomeCurrentPage(latestContext, targetPage)
                                        LauncherVirtualDisplayManager.onDesktopPageSettled(
                                            context = latestContext,
                                            pageIndex = targetPage,
                                        )
                                    }
                                }
                            }
                        },
                ) {
                    HorizontalPager(
                        state = pagerState,
                        userScrollEnabled = false,
                        beyondViewportPageCount = 0,
                        modifier = Modifier.fillMaxSize(),
                    ) { pageIndex ->
                        val pageHomeItems = remember(context, configRevision, homeStoreRevision, pageIndex) {
                            LauncherHomeStore.loadItems(context, page = pageIndex)
                        }
                        val activePageHomeItems = remember(pageHomeItems, validSplitIds) {
                            pageHomeItems.filterNot { it is LauncherHomeItem.Split && it.presetId !in validSplitIds }
                        }
                        val pageGridColumns = remember(context, gridColumnsRevision, pageIndex) {
                            LauncherAppConfigStore.gridColumns(context, page = pageIndex)
                        }
                        val pageGridRows = remember(context, gridRowsRevision, pageIndex) {
                            LauncherAppConfigStore.gridRows(context, page = pageIndex)
                        }
                        val pageGridCellSpacingDp = remember(context, gridCellSpacingRevision, pageIndex) {
                            LauncherAppConfigStore.gridCellSpacingDp(context, page = pageIndex)
                        }
                        val pageHomeIconScale = remember(context, homeIconScaleRevision, pageIndex) {
                            LauncherAppConfigStore.homeIconScale(context, page = pageIndex)
                        }
                        val hasShortcuts = activePageHomeItems.isNotEmpty()
                        val colGapDp = pageGridCellSpacingDp.dp
                        val rowGapDp = pageGridCellSpacingDp.dp
                        val colGapPx = with(density) { colGapDp.toPx() }
                        val rowGapPx = with(density) { rowGapDp.toPx() }
                        val geometry = computeDesktopGridGeometry(
                            availWidthPx = gridAvailWidthPx,
                            availHeightPx = gridAvailHeightPx,
                            gridColumns = pageGridColumns,
                            gridRows = pageGridRows,
                            colGapPx = colGapPx,
                            rowGapPx = rowGapPx,
                        )
                        val cellWidthPx = geometry.cellWidthPx
                        val cellHeightPx = geometry.cellHeightPx
                        val cellWidthDp = with(density) { cellWidthPx.toDp() }
                        val cellHeightDp = with(density) { cellHeightPx.toDp() }
                        val totalRows = geometry.totalRows

                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .clipToBounds(),
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(
                                        start = gridPadStartDp,
                                        end = gridPadEndDp,
                                        top = gridPadTopDp,
                                        bottom = gridPadBottomDp,
                                    )
                                    .combinedClickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null,
                                        onClick = { if (isDragMode) selectedItemKey = null },
                                        onLongClick = { onSetDragMode(true) },
                                    ),
                            ) {
                                if (isDragMode) {
                                    val occupiedCells = remember(activePageHomeItems, pageGridColumns) {
                                        activePageHomeItems.flatMap { homeItemOccupiedCells2D(it, pageGridColumns) }.toSet()
                                    }
                                    val addIconSizeDp = minOf(
                                        (22f * pageHomeIconScale).dp,
                                        minOf(cellWidthDp, cellHeightDp) * 0.55f,
                                    ).coerceAtLeast(12.dp)
                                    for (r in 0 until totalRows) {
                                        for (c in 0 until pageGridColumns) {
                                            val cellXPx = c * (cellWidthPx + colGapPx)
                                            val cellYPx = r * (cellHeightPx + rowGapPx)
                                            val isOccupied = (c to r) in occupiedCells
                                            Box(
                                                modifier = Modifier
                                                    .offset { IntOffset(cellXPx.roundToInt(), cellYPx.roundToInt()) }
                                                    .size(width = cellWidthDp, height = cellHeightDp)
                                                    .border(
                                                        width = 0.8.dp,
                                                        color = if (isOccupied) Color.Transparent else Color.White.copy(alpha = 0.14f),
                                                        shape = RoundedCornerShape(desktopCornerRadiusDp.dp),
                                                    )
                                                    .then(
                                                        if (!isOccupied) {
                                                            Modifier.clickableWithSound {
                                                                LauncherOverlayElevator.bringLauncherToFront(context)
                                                                pickerPageIndex = pageIndex
                                                                pickerSlotIndex = r * pageGridColumns + c
                                                                addMenuVisible = true
                                                            }
                                                        } else {
                                                            Modifier
                                                        },
                                                    ),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                if (!isOccupied) {
                                                    Icon(
                                                        imageVector = Icons.Filled.Add,
                                                        contentDescription = "Добавить иконку",
                                                        tint = LauncherColors.AccentCyan.copy(alpha = 0.8f),
                                                        modifier = Modifier.size(addIconSizeDp),
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }

                                activePageHomeItems.forEach { item ->
                                    androidx.compose.runtime.key(item.key) {
                                        val col = homeItemCol(item, pageGridColumns)
                                        val row = homeItemRow(item, pageGridColumns)
                                        val sx = homeItemSpanX(item, pageGridColumns)
                                        val sy = homeItemSpanY(item)
                                        val baseXPx = col * (cellWidthPx + colGapPx)
                                        val baseYPx = row * (cellHeightPx + rowGapPx)
                                        val baseWPx = sx * cellWidthPx + (sx - 1) * colGapPx
                                        val baseHPx = sy * cellHeightPx + (sy - 1) * rowGapPx

                                        val customSpec = if (item is LauncherHomeItem.CustomWidget) {
                                            customWidgetsById[item.widgetId]
                                        } else {
                                            null
                                        }

                                        LauncherDesktopGridItemView(
                                            item = item,
                                            pageIndex = pageIndex,
                                            programWindowOverlayAllowed = pageIndex == currentHomePage &&
                                                !hideDesktopContentForFloatingVd,
                                            programWindowHiddenByMainVd = hideDesktopContentForFloatingVd,
                                            programWindowPastViewportLeft =
                                                gridPadStartPx + baseXPx +
                                                    (pageIndex - currentHomePage -
                                                        pagerState.currentPageOffsetFraction) *
                                                    pagerWidthPx < 0f,
                                            programWindowPastViewportVertical =
                                                item is LauncherHomeItem.ProgramWindow && (
                                                    !programWindowFitsVertically(item, pageGridRows) ||
                                                        baseYPx < -1f ||
                                                        baseYPx + baseHPx > gridAvailHeightPx + 1f
                                                    ),
                                            col = col,
                                            row = row,
                                            spanX = sx,
                                            spanY = sy,
                                            baseXPx = baseXPx,
                                            baseYPx = baseYPx,
                                            baseWPx = baseWPx,
                                            baseHPx = baseHPx,
                                            cellWidthPx = cellWidthPx,
                                            cellHeightPx = cellHeightPx,
                                            colGapPx = colGapPx,
                                            rowGapPx = rowGapPx,
                                            gridColumns = pageGridColumns,
                                            totalRows = totalRows,
                                            homeItems = activePageHomeItems,
                                            autostartKey = autostartKey,
                                            appsByPackage = appsByPackage,
                                            splitPresets = splitPresets,
                                            destinationPresetsById = destinationPresetsById,
                                            phonePresetsById = phonePresetsById,
                                            visibleApps = visibleApps,
                                            customSpec = customSpec,
                                            canViewModel = canViewModel,
                                            isDragMode = isDragMode,
                                            isSelected = selectedItemKey == item.key && pickerPageIndex == pageIndex,
                                            iconScale = pageHomeIconScale,
                                            cornerRadiusDp = desktopCornerRadiusDp,
                                            borderEnabled = desktopCardBorderEnabled,
                                            context = context,
                                            onEnableDragMode = {
                                                pickerPageIndex = pageIndex
                                                onSetDragMode(true)
                                                selectedItemKey = item.key
                                            },
                                            onSelect = {
                                                pickerPageIndex = pageIndex
                                                selectedItemKey = item.key
                                            },
                                            onOpenContextMenu = {
                                                pickerPageIndex = pageIndex
                                                selectedItemKey = item.key
                                                contextMenuItemKey = item.key
                                            },
                                            onMoveItem2D = { targetCol, targetRow ->
                                                LauncherHomeStore.moveItem2D(
                                                    context = context,
                                                    item = item,
                                                    targetCol = targetCol,
                                                    targetRow = targetRow,
                                                    page = pageIndex,
                                                    maxRows = pageGridRows,
                                                )
                                                onConfigChanged()
                                            },
                                            onResizeItem2D = { nextSpanX, nextSpanY ->
                                                LauncherHomeStore.resizeItem2D(
                                                    context = context,
                                                    item = item,
                                                    newSpanX = nextSpanX,
                                                    newSpanY = nextSpanY,
                                                    maxRows = pageGridRows,
                                                    page = pageIndex,
                                                )
                                                onConfigChanged()
                                            },
                                            onRemoveItem = {
                                                LauncherHomeStore.removeItem(context, item, page = pageIndex)
                                                onConfigChanged()
                                            },
                                        )
                                    }
                                }

                                if (!hasShortcuts) {
                                    Text(
                                        text = stringResource(R.string.launcher_grid_empty_hint),
                                        color = Color.White.copy(alpha = 0.6f),
                                        fontSize = 14.sp,
                                        lineHeight = 20.sp,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier
                                            .align(Alignment.Center)
                                            .padding(horizontal = 32.dp, vertical = 16.dp),
                                    )
                                }
                            }
                        }
                    }

                    // Subtle bottom page indicators (3 pages), auto-hidden after a page switch
                    LauncherFadeVisibility(
                        visible = pageIndicatorVisible,
                        modifier = Modifier.align(Alignment.BottomCenter),
                    ) {
                        Row(
                            modifier = Modifier
                                .padding(bottom = 2.dp + gridPadBottomDp)
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = if (isDragMode) 0.38f else 0.22f))
                                .padding(horizontal = 8.dp, vertical = 5.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            for (i in 0 until HOME_PAGE_COUNT) {
                                val selected = i == currentHomePage
                                Box(
                                    modifier = Modifier
                                        .size(width = if (selected) 18.dp else 7.dp, height = 7.dp)
                                        .clip(CircleShape)
                                        .background(
                                            if (selected) LauncherColors.AccentCyan
                                            else Color.White.copy(alpha = 0.45f),
                                        )
                                        .clickable(
                                            interactionSource = remember { MutableInteractionSource() },
                                            indication = null,
                                        ) {
                                            scope.launch {
                                                pagerState.animateScrollToPage(i)
                                                LauncherAppConfigStore.setHomeCurrentPage(context, i)
                                            }
                                        },
                                )
                            }
                        }
                    }
                }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .onGloballyPositioned { coordinates ->
                    val rect = coordinates.boundsInWindow()
                    LauncherEmbeddedBoundsState.rightFooterBottomPx = rect.bottom.toInt()
                },
        )

        LauncherRightPanelContextMenu(
            contextMenuItemKey = contextMenuItemKey,
            homeItems = homeItems,
            pageIndex = pickerPageIndex,
            splitPresets = splitPresets,
            phonePresetsById = phonePresetsById,
            customWidgetsById = customWidgetsById,
            autostartKey = autostartKey,
            context = context,
            onConfigChanged = onConfigChanged,
            onClear = { contextMenuItemKey = null },
            onOpenSettings = { settingsIndex = it },
            onOpenSplitEditor = {
                splitEditPreset = it
                splitCreateVisible = true
            },
            onOpenDestinationEditor = { destinationEditSlot = it },
            onOpenPhoneEditor = { phoneEditPreset = it },
            onOpenTbmIconPicker = {
                changeIconSlotIndex = it
                tbmIconPickerVisible = true
            },
            onOpenWidgetBuilder = { widgetId ->
                onSetDragMode(false)
                openWidgetBuilderSettings(context, widgetId)
            },
            onStartMove = { key ->
                onSetDragMode(true)
                selectedItemKey = key
            },
        )
    }
}

internal fun resolveHomePageSwipeTarget(
    currentPage: Int,
    pageCount: Int,
    totalDragX: Float,
    longSwipeThresholdPx: Float,
): Int {
    if (pageCount <= 1) return 0
    val safeCurrent = currentPage.coerceIn(0, pageCount - 1)
    val safeThreshold = longSwipeThresholdPx.coerceAtLeast(1f)
    return when {
        totalDragX <= -safeThreshold && safeCurrent < pageCount - 1 -> safeCurrent + 1
        totalDragX >= safeThreshold && safeCurrent > 0 -> safeCurrent - 1
        else -> safeCurrent
    }
}

internal data class DesktopGridGeometry(
    val cellWidthPx: Float,
    val cellHeightPx: Float,
    val colGapPx: Float,
    val rowGapPx: Float,
    val totalRows: Int,
    val canvasHeightPx: Float,
)

internal fun computeDesktopGridGeometry(
    availWidthPx: Float,
    availHeightPx: Float,
    gridColumns: Int,
    gridRows: Int,
    @Suppress("UNUSED_PARAMETER") maxOccupiedRowEnd: Int = 0,
    colGapPx: Float,
    rowGapPx: Float,
): DesktopGridGeometry {
    val safeCols = gridColumns.coerceAtLeast(1)
    val safeRows = gridRows.coerceAtLeast(1)
    val safeWidth = availWidthPx.coerceAtLeast(1f)
    val safeHeight = availHeightPx.coerceAtLeast(1f)
    val safeColGap = colGapPx.coerceAtLeast(0f)
    val safeRowGap = rowGapPx.coerceAtLeast(0f)

    val cellWidthPx = ((safeWidth - safeColGap * (safeCols - 1)) / safeCols).coerceAtLeast(1f)
    val cellHeightPx = ((safeHeight - safeRowGap * (safeRows - 1)) / safeRows).coerceAtLeast(1f)
    return DesktopGridGeometry(
        cellWidthPx = cellWidthPx,
        cellHeightPx = cellHeightPx,
        colGapPx = safeColGap,
        rowGapPx = safeRowGap,
        totalRows = safeRows,
        canvasHeightPx = safeHeight,
    )
}

@Composable
internal fun LauncherDesktopEditPanel(
    floatingUiEnabled: Boolean,
    borderEnabled: Boolean,
    onOpenWallpaper: () -> Unit,
    onDone: () -> Unit,
    onConfigChanged: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val isDark = LauncherThemeState.darkTheme
    val ambilightState = LocalLauncherAmbilightState.current
    val homeCurrentPageRevision by LauncherAppConfigStore.homeCurrentPageRevisionFlow.collectAsStateWithLifecycle()
    val currentPage = remember(context, homeCurrentPageRevision) {
        LauncherAppConfigStore.homeCurrentPage(context)
    }
    val gridColumnsRevision by LauncherAppConfigStore.gridColumnsRevisionFlow.collectAsStateWithLifecycle()
    val gridColumns = remember(context, gridColumnsRevision, currentPage) {
        LauncherAppConfigStore.gridColumns(context, page = currentPage)
    }
    val gridRowsRevision by LauncherAppConfigStore.gridRowsRevisionFlow.collectAsStateWithLifecycle()
    val gridRows = remember(context, gridRowsRevision, currentPage) {
        LauncherAppConfigStore.gridRows(context, page = currentPage)
    }
    val gridCellSpacingRevision by LauncherAppConfigStore.gridCellSpacingRevisionFlow.collectAsStateWithLifecycle()
    val gridCellSpacingDp = remember(context, gridCellSpacingRevision, currentPage) {
        LauncherAppConfigStore.gridCellSpacingDp(context, page = currentPage)
    }
    val homeIconScaleRevision by LauncherAppConfigStore.homeIconScaleRevisionFlow.collectAsStateWithLifecycle()
    val homeIconScale = remember(context, homeIconScaleRevision, currentPage) {
        LauncherAppConfigStore.homeIconScale(context, page = currentPage)
    }
    val homeAutoPageSwitchRevision by LauncherAppConfigStore.homeAutoPageSwitchRevisionFlow.collectAsStateWithLifecycle()
    val autoPageSwitchEnabled = remember(context, homeAutoPageSwitchRevision) {
        LauncherAppConfigStore.homeAutoPageSwitchEnabled(context)
    }
    val autoPageParkStart = remember(context, homeAutoPageSwitchRevision) {
        LauncherAppConfigStore.homeAutoPageParkStart(context)
    }
    val autoPageDrive = remember(context, homeAutoPageSwitchRevision) {
        LauncherAppConfigStore.homeAutoPageDrive(context)
    }
    val autoPageParkReturn = remember(context, homeAutoPageSwitchRevision) {
        LauncherAppConfigStore.homeAutoPageParkReturn(context)
    }
    val homeWheelPageSwitchRevision by LauncherAppConfigStore.homeWheelPageSwitchRevisionFlow.collectAsStateWithLifecycle()
    val wheelPageSwitchEnabled = remember(context, homeWheelPageSwitchRevision) {
        LauncherAppConfigStore.homeWheelPageSwitchEnabled(context)
    }
    val wheelPageSwitchPages = remember(context, homeWheelPageSwitchRevision) {
        LauncherAppConfigStore.homeWheelPageSwitchPages(context)
    }
    val floatingCornerRadiusRevision by LauncherAppConfigStore.floatingUiCornerRadiusRevisionFlow
        .collectAsStateWithLifecycle()
    val panelCornerRadius = remember(context, floatingUiEnabled, floatingCornerRadiusRevision) {
        if (floatingUiEnabled) LauncherAppConfigStore.floatingUiCornerRadiusDp(context).dp else 18.dp
    }

    var cardBounds by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
    val outerModifier = if (floatingUiEnabled) {
        modifier.padding(
            start = FLOATING_CARD_OUTER_MARGIN,
            top = FLOATING_CARD_OUTER_MARGIN,
            end = FLOATING_CARD_HALF_GAP,
            bottom = FLOATING_CARD_OUTER_MARGIN,
        )
    } else {
        modifier.padding(10.dp)
    }
    val classicBg = if (isDark) {
        LauncherColors.CardDarkElevated.copy(alpha = 0.94f)
    } else {
        Color.White.copy(alpha = 0.92f)
    }
    val classicBorder = LauncherColors.AccentCyan.copy(alpha = 0.45f)

    Box(
        modifier = outerModifier
            .onGloballyPositioned { coordinates ->
                cardBounds = coordinates.boundsInWindow()
            }
            .floatingDesktopCardSurface(
                floatingUiEnabled = floatingUiEnabled,
                isDarkTheme = isDark,
                ambilightState = ambilightState,
                cardBoundsProvider = { cardBounds },
                cornerRadius = panelCornerRadius,
                borderEnabled = borderEnabled,
                classicBackgroundColor = classicBg,
                classicBorderColor = classicBorder,
            ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Top action buttons: Wallpaper & Done
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(
                    onClick = onOpenWallpaper,
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(LauncherColors.AccentCyan.copy(alpha = 0.14f))
                        .border(1.dp, LauncherColors.AccentCyan.copy(alpha = 0.48f), RoundedCornerShape(12.dp)),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = stringResource(R.string.launcher_wallpaper_button),
                        color = LauncherColors.AccentCyan,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                TextButton(
                    onClick = onDone,
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(LauncherColors.AccentCyan.copy(alpha = 0.24f))
                        .border(1.dp, LauncherColors.AccentCyan.copy(alpha = 0.80f), RoundedCornerShape(12.dp)),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = stringResource(R.string.launcher_app_drawer_done),
                        color = LauncherColors.AccentCyan,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            HorizontalDivider(color = LauncherColors.TextMuted.copy(alpha = 0.22f))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.launcher_grid_edit_on),
                    color = LauncherColors.LeftTextPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = stringResource(R.string.launcher_grid_page_label, currentPage + 1, HOME_PAGE_COUNT),
                    color = LauncherColors.AccentCyan,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                )
            }

            // Quick page switcher (1 / 2 / 3)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (p in 0 until HOME_PAGE_COUNT) {
                    val selected = p == currentPage
                    TextButton(
                        onClick = {
                            LauncherAppConfigStore.setHomeCurrentPage(context, p)
                            onConfigChanged()
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(36.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(
                                if (selected) LauncherColors.AccentCyan.copy(alpha = 0.24f)
                                else Color.White.copy(alpha = 0.08f),
                            )
                            .border(
                                width = 1.dp,
                                color = if (selected) LauncherColors.AccentCyan.copy(alpha = 0.85f)
                                else LauncherColors.TextMuted.copy(alpha = 0.25f),
                                shape = RoundedCornerShape(10.dp),
                            ),
                        contentPadding = PaddingValues(0.dp),
                    ) {
                        Text(
                            text = "${p + 1}",
                            color = if (selected) LauncherColors.AccentCyan else LauncherColors.LeftTextSecondary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }

            // Columns slider (6..16)
            LauncherDesktopEditSliderItem(
                label = stringResource(R.string.launcher_grid_columns_label),
                valueText = gridColumns.toString(),
                value = gridColumns.toFloat(),
                valueRange = GRID_COLUMNS_MIN.toFloat()..GRID_COLUMNS_MAX.toFloat(),
                steps = GRID_COLUMNS_MAX - GRID_COLUMNS_MIN - 1,
                onValueChange = { next ->
                    LauncherAppConfigStore.setGridColumns(context, next.roundToInt(), page = currentPage)
                    onConfigChanged()
                },
            )

            // Rows slider (4..14)
            LauncherDesktopEditSliderItem(
                label = stringResource(R.string.launcher_grid_rows_label),
                valueText = gridRows.toString(),
                value = gridRows.toFloat(),
                valueRange = GRID_ROWS_MIN.toFloat()..GRID_ROWS_MAX.toFloat(),
                steps = GRID_ROWS_MAX - GRID_ROWS_MIN - 1,
                onValueChange = { next ->
                    LauncherAppConfigStore.setGridRows(context, next.roundToInt(), page = currentPage)
                    onConfigChanged()
                },
            )

            // Cell spacing slider (8..60 dp)
            LauncherDesktopEditSliderItem(
                label = stringResource(R.string.launcher_grid_cell_spacing_label),
                valueText = "${gridCellSpacingDp}dp",
                value = gridCellSpacingDp.toFloat(),
                valueRange = GRID_CELL_SPACING_MIN.toFloat()..GRID_CELL_SPACING_MAX.toFloat(),
                steps = GRID_CELL_SPACING_MAX - GRID_CELL_SPACING_MIN - 1,
                onValueChange = { next ->
                    LauncherAppConfigStore.setGridCellSpacingDp(context, next.roundToInt(), page = currentPage)
                    onConfigChanged()
                },
            )

            // Icon size slider
            LauncherDesktopEditSliderItem(
                label = stringResource(R.string.launcher_grid_scale_label),
                valueText = "${(homeIconScale * 100).roundToInt()}%",
                value = homeIconScale,
                valueRange = HOME_ICON_SCALE_MIN..HOME_ICON_SCALE_MAX,
                steps = 23,
                onValueChange = { next ->
                    LauncherAppConfigStore.setHomeIconScale(context, next, page = currentPage)
                    onConfigChanged()
                },
            )

            HorizontalDivider(color = LauncherColors.TextMuted.copy(alpha = 0.22f))

            // Auto page switching toggle (P -> D -> P)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .clickableWithSound {
                        LauncherAppConfigStore.setHomeAutoPageSwitchEnabled(context, !autoPageSwitchEnabled)
                        onConfigChanged()
                    }
                    .padding(vertical = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.launcher_home_auto_page_switch_title),
                    color = LauncherColors.LeftTextPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp),
                )
                Switch(
                    checked = autoPageSwitchEnabled,
                    onCheckedChange = { checked ->
                        LauncherAppConfigStore.setHomeAutoPageSwitchEnabled(context, checked)
                        onConfigChanged()
                    },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = LauncherColors.AccentCyan,
                        uncheckedThumbColor = LauncherColors.LeftTextSecondary,
                        uncheckedTrackColor = Color.White.copy(alpha = 0.14f),
                        uncheckedBorderColor = LauncherColors.TextMuted.copy(alpha = 0.35f),
                    ),
                )
            }

            AnimatedVisibility(visible = autoPageSwitchEnabled) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    LauncherHomeAutoPagePhaseRow(
                        badgeText = "P",
                        badgeColor = AdasPanelBuilderDesign.SmartBadgeParkStartColor,
                        label = stringResource(R.string.launcher_home_auto_page_p_start),
                        selectedPageIndex = autoPageParkStart,
                        onSelectPage = { pageIdx ->
                            LauncherAppConfigStore.setHomeAutoPageParkStart(context, pageIdx)
                            onConfigChanged()
                        },
                    )
                    LauncherHomeAutoPagePhaseRow(
                        badgeText = "P→D",
                        badgeColor = AdasPanelBuilderDesign.SmartBadgeDriveColor,
                        label = stringResource(R.string.launcher_home_auto_page_p_to_d),
                        selectedPageIndex = autoPageDrive,
                        onSelectPage = { pageIdx ->
                            LauncherAppConfigStore.setHomeAutoPageDrive(context, pageIdx)
                            onConfigChanged()
                        },
                    )
                    LauncherHomeAutoPagePhaseRow(
                        badgeText = "D→P",
                        badgeColor = AdasPanelBuilderDesign.SmartBadgeParkReturnColor,
                        label = stringResource(R.string.launcher_home_auto_page_d_to_p),
                        selectedPageIndex = autoPageParkReturn,
                        onSelectPage = { pageIdx ->
                            LauncherAppConfigStore.setHomeAutoPageParkReturn(context, pageIdx)
                            onConfigChanged()
                        },
                    )
                }
            }

            HorizontalDivider(color = LauncherColors.TextMuted.copy(alpha = 0.22f))

            // Cycle desktop pages on left steering wheel joystick press (A9 mbCAN keyCode = 33)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .clickableWithSound {
                        LauncherAppConfigStore.setHomeWheelPageSwitchEnabled(context, !wheelPageSwitchEnabled)
                        onConfigChanged()
                    }
                    .padding(vertical = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.launcher_home_wheel_page_switch_title),
                    color = LauncherColors.LeftTextPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp),
                )
                Switch(
                    checked = wheelPageSwitchEnabled,
                    onCheckedChange = { checked ->
                        LauncherAppConfigStore.setHomeWheelPageSwitchEnabled(context, checked)
                        onConfigChanged()
                    },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = LauncherColors.AccentCyan,
                        uncheckedThumbColor = LauncherColors.LeftTextSecondary,
                        uncheckedTrackColor = Color.White.copy(alpha = 0.14f),
                        uncheckedBorderColor = LauncherColors.TextMuted.copy(alpha = 0.35f),
                    ),
                )
            }

            AnimatedVisibility(visible = wheelPageSwitchEnabled) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = stringResource(R.string.launcher_home_wheel_page_switch_pages_title),
                        color = LauncherColors.LeftTextSecondary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        val pageOptions = listOf(
                            HOME_WHEEL_PAGES_1_2_3 to "1 - 2 - 3",
                            HOME_WHEEL_PAGES_1_2 to "1 - 2",
                            HOME_WHEEL_PAGES_1_3 to "1 - 3",
                            HOME_WHEEL_PAGES_2_3 to "2 - 3",
                        )
                        pageOptions.forEach { (mode, label) ->
                            val selected = wheelPageSwitchPages == mode
                            TextButton(
                                onClick = {
                                    LauncherAppConfigStore.setHomeWheelPageSwitchPages(context, mode)
                                    onConfigChanged()
                                },
                                modifier = Modifier
                                    .weight(if (mode == HOME_WHEEL_PAGES_1_2_3) 1.3f else 1f)
                                    .height(36.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(
                                        if (selected) LauncherColors.AccentCyan.copy(alpha = 0.24f)
                                        else Color.White.copy(alpha = 0.08f),
                                    )
                                    .border(
                                        width = 1.dp,
                                        color = if (selected) LauncherColors.AccentCyan.copy(alpha = 0.85f)
                                        else LauncherColors.TextMuted.copy(alpha = 0.25f),
                                        shape = RoundedCornerShape(10.dp),
                                    ),
                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                            ) {
                                Text(
                                    text = label,
                                    color = if (selected) LauncherColors.AccentCyan else LauncherColors.LeftTextSecondary,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LauncherHomeAutoPagePhaseRow(
    badgeText: String,
    badgeColor: Color,
    label: String,
    selectedPageIndex: Int,
    onSelectPage: (Int) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(Color.White.copy(alpha = 0.06f))
            .border(1.dp, LauncherColors.TextMuted.copy(alpha = 0.22f), RoundedCornerShape(10.dp))
            .padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .padding(end = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(badgeColor.copy(alpha = 0.22f))
                    .border(1.dp, badgeColor, RoundedCornerShape(6.dp))
                    .padding(horizontal = 5.dp, vertical = 2.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = badgeText,
                    color = badgeColor,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                )
            }
            Text(
                text = label,
                color = LauncherColors.LeftTextPrimary,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            for (i in 0 until HOME_PAGE_COUNT) {
                val isSelected = selectedPageIndex == i
                Box(
                    modifier = Modifier
                        .size(width = 30.dp, height = 30.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(
                            if (isSelected) badgeColor.copy(alpha = 0.25f)
                            else Color.White.copy(alpha = 0.08f),
                        )
                        .border(
                            width = if (isSelected) 1.5.dp else 1.dp,
                            color = if (isSelected) badgeColor
                            else LauncherColors.TextMuted.copy(alpha = 0.25f),
                            shape = RoundedCornerShape(8.dp),
                        )
                        .clickableWithSound { onSelectPage(i) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "${i + 1}",
                        color = if (isSelected) badgeColor else LauncherColors.LeftTextSecondary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
    }
}

@Composable
private fun LauncherDesktopEditSliderItem(
    label: String,
    valueText: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    steps: Int,
    onValueChange: (Float) -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.tboxCaption,
                color = LauncherColors.LeftTextSecondary,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = valueText,
                color = LauncherColors.AccentCyan,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
            )
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = valueRange,
            steps = steps,
            modifier = Modifier.fillMaxWidth(),
            colors = SliderDefaults.colors(
                thumbColor = LauncherColors.AccentCyan,
                activeTrackColor = LauncherColors.AccentCyan,
                inactiveTrackColor = LauncherColors.TextMuted.copy(alpha = 0.4f),
            ),
        )
    }
}

internal const val SHOW_FREE_WINDOW_LAUNCH_MODE_OPTION = false

internal fun visibleAppLaunchModes(
    includeFreeWindow: Boolean = SHOW_FREE_WINDOW_LAUNCH_MODE_OPTION,
): List<LauncherAppLaunchMode> = buildList {
    add(LauncherAppLaunchMode.EMBEDDED)
    add(LauncherAppLaunchMode.FULL_WIDTH)
    if (includeFreeWindow) {
        add(LauncherAppLaunchMode.FREE_WINDOW)
    }
    add(LauncherAppLaunchMode.FULLSCREEN)
}

@Composable
private fun LauncherRightPanelAppSettingsDialog(
    settingsItem: LauncherHomeItem.App?,
    settingsIndex: Int,
    appsByPackage: Map<String, LaunchableAppEntry>,
    context: Context,
    onConfigChanged: () -> Unit,
    onDismiss: () -> Unit,
    onReplace: () -> Unit,
) {
    if (settingsItem == null) return
    val forcedFullscreen = LauncherAppConfigStore.isForcedFullscreenPackage(settingsItem.packageName)
    var currentMode by remember(settingsItem.packageName, settingsIndex) {
        mutableStateOf(
            if (forcedFullscreen) {
                LauncherAppLaunchMode.FULLSCREEN
            } else {
                LauncherAppConfigStore.appLaunchMode(context, settingsItem.packageName)
            },
        )
    }
    val appLabel = appsByPackage[settingsItem.packageName]?.label
        ?: settingsItem.packageName.substringAfterLast('.')
    LauncherDarkAlertDialog(
        onDismissRequest = onDismiss,
        maxWidth = LAUNCHER_ENLARGED_DIALOG_MAX_WIDTH,
        textScale = LAUNCHER_DIALOG_TEXT_SCALE,
        title = { Text(stringResource(R.string.launcher_icon_settings_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = appLabel,
                    color = LauncherColors.TextSecondary,
                    fontSize = 14.sp,
                )
                Text(
                    text = stringResource(R.string.launcher_icon_menu_mode_title),
                    color = LauncherColors.TextMuted,
                    fontSize = 12.sp,
                )

                val modeLabels = mapOf(
                    LauncherAppLaunchMode.EMBEDDED to (
                        stringResource(R.string.launcher_icon_menu_mode_embedded) to
                            stringResource(R.string.launcher_icon_menu_mode_embedded_desc)
                    ),
                    LauncherAppLaunchMode.FULL_WIDTH to (
                        stringResource(R.string.launcher_icon_menu_mode_full_width) to
                            stringResource(R.string.launcher_icon_menu_mode_full_width_desc)
                    ),
                    LauncherAppLaunchMode.FREE_WINDOW to (
                        stringResource(R.string.launcher_icon_menu_mode_free_window) to
                            stringResource(R.string.launcher_icon_menu_mode_free_window_desc)
                    ),
                    LauncherAppLaunchMode.FULLSCREEN to (
                        stringResource(R.string.launcher_icon_menu_mode_fullscreen) to
                            stringResource(R.string.launcher_icon_menu_mode_fullscreen_desc)
                    ),
                )
                val modes = visibleAppLaunchModes()
                    .filter { !forcedFullscreen || it == LauncherAppLaunchMode.FULLSCREEN }
                    .mapNotNull { mode ->
                        modeLabels[mode]?.let { labels -> mode to labels }
                    }

                modes.forEach { (mode, titles) ->
                    val selected = currentMode == mode
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(
                                if (selected) LauncherColors.AccentCyan.copy(alpha = 0.15f)
                                else LauncherColors.CardDark,
                            )
                            .border(
                                width = 1.dp,
                                color = if (selected) LauncherColors.AccentCyan else Color.Transparent,
                                shape = RoundedCornerShape(10.dp),
                            )
                            .clickable(enabled = !forcedFullscreen) {
                                currentMode = mode
                                LauncherAppConfigStore.setAppLaunchMode(
                                    context,
                                    settingsItem.packageName,
                                    mode,
                                )
                                onConfigChanged()
                            }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = titles.first,
                                color = if (selected) LauncherColors.AccentCyan else LauncherColors.TextPrimary,
                                fontSize = 13.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                            )
                            Text(
                                text = titles.second,
                                color = LauncherColors.TextMuted,
                                fontSize = 11.sp,
                            )
                        }
                        RadioButton(
                            selected = selected,
                            enabled = !forcedFullscreen,
                            onClick = {
                                currentMode = mode
                                LauncherAppConfigStore.setAppLaunchMode(
                                    context,
                                    settingsItem.packageName,
                                    mode,
                                )
                                onConfigChanged()
                            },
                            colors = RadioButtonDefaults.colors(
                                selectedColor = LauncherColors.AccentCyan,
                                unselectedColor = LauncherColors.TextMuted,
                            ),
                        )
                    }
                }

                if (!forcedFullscreen) {
                    LauncherVirtualDisplayDpiSetting(
                        context = context,
                        packageName = settingsItem.packageName,
                        resetKey = settingsIndex,
                    )
                    LauncherVirtualDisplayResolutionSetting(
                        context = context,
                        packageName = settingsItem.packageName,
                        resetKey = settingsIndex,
                    )
                }

            Text(
                text = stringResource(R.string.launcher_icon_menu_change_app),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .clickable {
                        onReplace()
                    }
                    .padding(vertical = 8.dp, horizontal = 4.dp),
                color = LauncherColors.AccentCyan,
            )
        }
    },
    confirmButton = {
        TextButton(onClick = onDismiss) {
            Text(stringResource(R.string.action_done))
        }
    },
)
}

@Composable
private fun LauncherProgramWindowSwitchSetting(
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .toggleable(
                    value = checked,
                    role = Role.Switch,
                    onValueChange = onCheckedChange,
                )
                .padding(vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                color = LauncherColors.TextPrimary,
                fontSize = 14.sp,
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 8.dp),
            )
            Switch(
                checked = checked,
                onCheckedChange = null,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Color.White,
                    checkedTrackColor = LauncherColors.AccentCyan,
                    uncheckedThumbColor = LauncherColors.TextSecondary,
                    uncheckedTrackColor = Color.White.copy(alpha = 0.14f),
                    uncheckedBorderColor = LauncherColors.TextMuted.copy(alpha = 0.35f),
                ),
            )
        }
        Text(
            text = description,
            color = LauncherColors.TextMuted,
            fontSize = 11.sp,
        )
    }
}

@Composable
private fun LauncherProgramWindowAutoLaunchSetting(
    context: Context,
    programWindowId: String,
) {
    val revision by LauncherAppConfigStore.experimentalVirtualDisplayProgramWindowAutoLaunchRevisionFlow
        .collectAsStateWithLifecycle()
    val enabled = remember(context, programWindowId, revision) {
        LauncherAppConfigStore.experimentalVirtualDisplayProgramWindowAutoLaunch(
            context,
            programWindowId,
        )
    }
    LauncherProgramWindowSwitchSetting(
        title = stringResource(R.string.launcher_icon_menu_program_window_autolaunch_title),
        description = stringResource(R.string.launcher_icon_menu_program_window_autolaunch_desc),
        checked = enabled,
        onCheckedChange = { checked ->
            LauncherAppConfigStore.setExperimentalVirtualDisplayProgramWindowAutoLaunch(
                context,
                programWindowId,
                checked,
            )
        },
    )
}

@Composable
private fun LauncherProgramWindowShowIconSetting(
    context: Context,
    programWindowId: String,
) {
    val revision by LauncherAppConfigStore.experimentalVirtualDisplayProgramWindowShowIconRevisionFlow
        .collectAsStateWithLifecycle()
    val enabled = remember(context, programWindowId, revision) {
        LauncherAppConfigStore.experimentalVirtualDisplayProgramWindowShowIcon(
            context,
            programWindowId,
        )
    }
    LauncherProgramWindowSwitchSetting(
        title = stringResource(R.string.launcher_icon_menu_program_window_show_icon_title),
        description = stringResource(R.string.launcher_icon_menu_program_window_show_icon_desc),
        checked = enabled,
        onCheckedChange = { checked ->
            LauncherAppConfigStore.setExperimentalVirtualDisplayProgramWindowShowIcon(
                context,
                programWindowId,
                checked,
            )
        },
    )
}

@Composable
private fun LauncherProgramWindowTransparentBackgroundSetting(
    context: Context,
    programWindowId: String,
) {
    val revision by
        LauncherAppConfigStore.experimentalVirtualDisplayProgramWindowTransparentBackgroundRevisionFlow
            .collectAsStateWithLifecycle()
    val enabled = remember(context, programWindowId, revision) {
        LauncherAppConfigStore.experimentalVirtualDisplayProgramWindowTransparentBackground(
            context,
            programWindowId,
        )
    }
    LauncherProgramWindowSwitchSetting(
        title = stringResource(R.string.launcher_icon_menu_program_window_transparent_background_title),
        description = stringResource(
            R.string.launcher_icon_menu_program_window_transparent_background_desc,
        ),
        checked = enabled,
        onCheckedChange = { checked ->
            LauncherAppConfigStore.setExperimentalVirtualDisplayProgramWindowTransparentBackground(
                context,
                programWindowId,
                checked,
            )
        },
    )
}

@Composable
private fun LauncherVirtualDisplayDpiSetting(
    context: Context,
    packageName: String,
    resetKey: Any?,
    programWindowId: String? = null,
) {
    if (!LauncherVirtualDisplayManager.isOneAppPerDisplayEnabled(context)) return
    val globalDpiRevision by LauncherAppConfigStore.experimentalVirtualDisplayDpiRevisionFlow
        .collectAsStateWithLifecycle()
    val appDpiRevision by LauncherAppConfigStore.experimentalVirtualDisplayAppDpiRevisionFlow
        .collectAsStateWithLifecycle()
    val programWindowDpiRevision by
        LauncherAppConfigStore.experimentalVirtualDisplayProgramWindowDpiRevisionFlow
            .collectAsStateWithLifecycle()
    val dpiOptions = EXPERIMENTAL_VIRTUAL_DISPLAY_DPIS
    val densityDpi = remember(
        context,
        packageName,
        programWindowId,
        globalDpiRevision,
        appDpiRevision,
        programWindowDpiRevision,
    ) {
        if (!programWindowId.isNullOrBlank()) {
            LauncherAppConfigStore.experimentalVirtualDisplayProgramWindowDpi(
                context,
                programWindowId,
                packageName,
            )
        } else {
            LauncherAppConfigStore.experimentalVirtualDisplayDpi(context, packageName)
        }
    }
    var dpiPosition by remember(
        packageName,
        resetKey,
        programWindowId,
        globalDpiRevision,
        appDpiRevision,
        programWindowDpiRevision,
    ) {
        mutableFloatStateOf(dpiOptions.indexOf(densityDpi).coerceAtLeast(0).toFloat())
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.launcher_icon_menu_virtual_display_dpi_title),
                color = LauncherColors.TextPrimary,
                fontSize = 14.sp,
            )
            Text(
                text = virtualDisplayDpiScaleWord(dpiOptions[dpiPosition.roundToInt()]),
                color = LauncherColors.TextSecondary,
                fontSize = 14.sp,
            )
        }
        Slider(
            value = dpiPosition,
            onValueChange = { dpiPosition = it.roundToInt().toFloat() },
            onValueChangeFinished = {
                val index = dpiPosition.roundToInt().coerceIn(dpiOptions.indices)
                if (!programWindowId.isNullOrBlank()) {
                    LauncherAppConfigStore.setExperimentalVirtualDisplayProgramWindowDpi(
                        context,
                        programWindowId,
                        dpiOptions[index],
                    )
                } else {
                    LauncherAppConfigStore.setExperimentalVirtualDisplayDpi(
                        context,
                        packageName,
                        dpiOptions[index],
                    )
                }
            },
            valueRange = 0f..dpiOptions.lastIndex.toFloat(),
            steps = dpiOptions.size - 2,
            colors = SliderDefaults.colors(
                thumbColor = LauncherColors.AccentCyan,
                activeTrackColor = LauncherColors.AccentCyan,
                inactiveTrackColor = LauncherColors.TextMuted,
            ),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            dpiOptions.forEach { optionDpi ->
                val isSelected = optionDpi == dpiOptions[dpiPosition.roundToInt()]
                Text(
                    text = virtualDisplayDpiScaleWord(optionDpi),
                    color = if (isSelected) LauncherColors.AccentCyan else LauncherColors.TextMuted,
                    fontSize = 11.sp,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                )
            }
        }
        Text(
            text = stringResource(
                if (!programWindowId.isNullOrBlank()) {
                    R.string.launcher_icon_menu_virtual_display_window_dpi_desc
                } else {
                    R.string.launcher_icon_menu_virtual_display_dpi_desc
                },
            ),
            color = LauncherColors.TextMuted,
            fontSize = 11.sp,
        )
    }
}

@Composable
private fun LauncherVirtualDisplayResolutionSetting(
    context: Context,
    packageName: String,
    resetKey: Any?,
    programWindowId: String? = null,
) {
    if (!LauncherVirtualDisplayManager.isOneAppPerDisplayEnabled(context)) return
    val appResolutionRevision by
        LauncherAppConfigStore.experimentalVirtualDisplayAppResolutionRevisionFlow
            .collectAsStateWithLifecycle()
    val programWindowResolutionRevision by
        LauncherAppConfigStore.experimentalVirtualDisplayProgramWindowResolutionRevisionFlow
            .collectAsStateWithLifecycle()
    val resolutionOptions = EXPERIMENTAL_VIRTUAL_DISPLAY_RESOLUTIONS
    val currentResolution = remember(
        context,
        packageName,
        programWindowId,
        appResolutionRevision,
        programWindowResolutionRevision,
    ) {
        if (!programWindowId.isNullOrBlank()) {
            LauncherAppConfigStore.experimentalVirtualDisplayProgramWindowResolution(
                context,
                programWindowId,
                packageName,
            )
        } else {
            LauncherAppConfigStore.experimentalVirtualDisplayResolution(context, packageName)
        }
    }
    var resolutionPosition by remember(
        packageName,
        resetKey,
        programWindowId,
        appResolutionRevision,
        programWindowResolutionRevision,
    ) {
        mutableFloatStateOf(resolutionOptions.indexOf(currentResolution).coerceAtLeast(0).toFloat())
    }
    val selectedOption = resolutionOptions[resolutionPosition.roundToInt().coerceIn(resolutionOptions.indices)]
    val autoLabel = stringResource(R.string.launcher_icon_menu_virtual_display_resolution_auto)
    val selectedValueText = if (selectedOption == VirtualDisplayResolutionOption.AUTO) {
        autoLabel
    } else {
        "${selectedOption.widthPx}×${selectedOption.heightPx}"
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.launcher_icon_menu_virtual_display_resolution_title),
                color = LauncherColors.TextPrimary,
                fontSize = 14.sp,
            )
            Text(
                text = selectedValueText,
                color = LauncherColors.TextSecondary,
                fontSize = 14.sp,
            )
        }
        Slider(
            value = resolutionPosition,
            onValueChange = { resolutionPosition = it.roundToInt().toFloat() },
            onValueChangeFinished = {
                val index = resolutionPosition.roundToInt().coerceIn(resolutionOptions.indices)
                if (!programWindowId.isNullOrBlank()) {
                    LauncherAppConfigStore.setExperimentalVirtualDisplayProgramWindowResolution(
                        context,
                        programWindowId,
                        resolutionOptions[index],
                    )
                } else {
                    LauncherAppConfigStore.setExperimentalVirtualDisplayResolution(
                        context,
                        packageName,
                        resolutionOptions[index],
                    )
                }
            },
            valueRange = 0f..resolutionOptions.lastIndex.toFloat(),
            steps = resolutionOptions.size - 2,
            colors = SliderDefaults.colors(
                thumbColor = LauncherColors.AccentCyan,
                activeTrackColor = LauncherColors.AccentCyan,
                inactiveTrackColor = LauncherColors.TextMuted,
            ),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            resolutionOptions.forEach { option ->
                val isSelected = option == selectedOption
                val label = if (option == VirtualDisplayResolutionOption.AUTO) {
                    autoLabel
                } else {
                    "${option.heightPx}p"
                }
                Text(
                    text = label,
                    color = if (isSelected) LauncherColors.AccentCyan else LauncherColors.TextMuted,
                    fontSize = 11.sp,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                )
            }
        }
        Text(
            text = stringResource(
                if (!programWindowId.isNullOrBlank()) {
                    R.string.launcher_icon_menu_virtual_display_window_resolution_desc
                } else {
                    R.string.launcher_icon_menu_virtual_display_resolution_desc
                },
            ),
            color = LauncherColors.TextMuted,
            fontSize = 11.sp,
        )
    }
}

@Composable
private fun LauncherRightPanelContextMenu(
    contextMenuItemKey: String?,
    homeItems: List<LauncherHomeItem>,
    pageIndex: Int,
    splitPresets: List<LauncherSplitPreset>,
    phonePresetsById: Map<String, LauncherPhonePreset>,
    customWidgetsById: Map<String, CustomWidgetSpec>,
    autostartKey: String?,
    context: Context,
    onConfigChanged: () -> Unit,
    onClear: () -> Unit,
    onOpenSettings: (Int) -> Unit,
    onOpenSplitEditor: (LauncherSplitPreset?) -> Unit,
    onOpenDestinationEditor: (Int) -> Unit,
    onOpenPhoneEditor: (LauncherPhonePreset) -> Unit,
    onOpenTbmIconPicker: (Int) -> Unit,
    onOpenWidgetBuilder: (String) -> Unit,
    onStartMove: (String) -> Unit,
) {
    if (contextMenuItemKey == null) return
    val item = homeItems.firstOrNull { it.key == contextMenuItemKey }
    val appLang = LocalConfiguration.current.locales[0]?.language ?: "en"
    val copySuffix = if (appLang == "ru") " (копия)" else " (copy)"
    val desktopFullMsg = stringResource(R.string.widget_builder_desktop_full_toast)
    LauncherDarkAlertDialog(
        onDismissRequest = onClear,
        maxWidth = LAUNCHER_ENLARGED_DIALOG_MAX_WIDTH,
        textScale = LAUNCHER_DIALOG_TEXT_SCALE,
        title = { Text(stringResource(R.string.launcher_icon_menu_title), color = LauncherColors.TextPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (item is LauncherHomeItem.ProgramWindow) {
                    LauncherProgramWindowAutoLaunchSetting(
                        context = context,
                        programWindowId = item.windowId,
                    )
                    LauncherProgramWindowShowIconSetting(
                        context = context,
                        programWindowId = item.windowId,
                    )
                    LauncherProgramWindowTransparentBackgroundSetting(
                        context = context,
                        programWindowId = item.windowId,
                    )
                    LauncherVirtualDisplayDpiSetting(
                        context = context,
                        packageName = item.packageName,
                        resetKey = item.windowId,
                        programWindowId = item.windowId,
                    )
                    LauncherVirtualDisplayResolutionSetting(
                        context = context,
                        packageName = item.packageName,
                        resetKey = item.windowId,
                        programWindowId = item.windowId,
                    )
                }
                if (item is LauncherHomeItem.App) {
                    Text(
                        text = stringResource(R.string.launcher_icon_menu_configure),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onOpenSettings(item.slotIndex)
                                onClear()
                            }
                            .padding(12.dp),
                        color = LauncherColors.TextPrimary,
                    )
                }
                if (item is LauncherHomeItem.Split) {
                    Text(
                        text = stringResource(R.string.launcher_icon_menu_configure),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onOpenSplitEditor(splitPresets.firstOrNull { it.id == item.presetId })
                                onClear()
                            }
                            .padding(12.dp),
                        color = LauncherColors.TextPrimary,
                    )
                }
                if (item is LauncherHomeItem.Destination) {
                    Text(
                        text = stringResource(R.string.launcher_icon_menu_configure),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onOpenDestinationEditor(item.slotIndex)
                                onClear()
                            }
                            .padding(12.dp),
                        color = LauncherColors.TextPrimary,
                    )
                }
                if (item is LauncherHomeItem.PhoneContact) {
                    Text(
                        text = stringResource(R.string.launcher_icon_menu_configure),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                val preset = phonePresetsById[item.presetId]
                                    ?: LauncherPhonePreset(
                                        id = item.presetId,
                                        name = item.name,
                                        number = item.number,
                                        showNumber = item.showNumber,
                                        iconName = item.iconName,
                                        colorHue = item.colorHue,
                                    )
                                onOpenPhoneEditor(preset)
                                onClear()
                            }
                            .padding(12.dp),
                        color = LauncherColors.TextPrimary,
                    )
                }
                if (item is LauncherHomeItem.TbmAutomation) {
                    Text(
                        text = stringResource(R.string.launcher_icon_menu_change_icon),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onOpenTbmIconPicker(item.slotIndex)
                                onClear()
                            }
                            .padding(12.dp),
                        color = LauncherColors.TextPrimary,
                    )
                }
                if (item is LauncherHomeItem.CustomWidget) {
                    val spec = customWidgetsById[item.widgetId]
                    if (spec != null) {
                        if (spec.kind == CustomWidgetKind.APP_WIDGET) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(LauncherColors.CardDarkElevated.copy(alpha = 0.7f))
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = stringResource(R.string.widget_builder_app_widget_scale),
                                        color = LauncherColors.TextPrimary,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium,
                                    )
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = "${(spec.appWidgetScale * 100).roundToInt()}%",
                                            color = LauncherColors.AccentCyan,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Bold,
                                        )
                                        if (abs(spec.appWidgetScale - 1.0f) >= 0.01f) {
                                            Text(
                                                text = "100%",
                                                color = LauncherColors.AccentCyan,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(6.dp))
                                                    .background(LauncherColors.AccentCyan.copy(alpha = 0.16f))
                                                    .clickable {
                                                        LauncherCustomWidgetStore.updateAppWidgetScale(
                                                            context = context,
                                                            widgetId = spec.id,
                                                            scale = 1.0f,
                                                        )
                                                    }
                                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                                            )
                                        }
                                    }
                                }
                                Slider(
                                    value = spec.appWidgetScale,
                                    onValueChange = { next ->
                                        LauncherCustomWidgetStore.updateAppWidgetScale(
                                            context = context,
                                            widgetId = spec.id,
                                            scale = next,
                                        )
                                    },
                                    valueRange = APP_WIDGET_SCALE_MIN..APP_WIDGET_SCALE_MAX,
                                    steps = 25,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(26.dp),
                                    colors = SliderDefaults.colors(
                                        thumbColor = LauncherColors.AccentCyan,
                                        activeTrackColor = LauncherColors.AccentCyan,
                                        inactiveTrackColor = LauncherColors.TextMuted.copy(alpha = 0.4f),
                                    ),
                                )

                                val systemDpi = LocalResources.current.displayMetrics.densityDpi
                                    .coerceAtLeast(APP_WIDGET_DPI_MIN)
                                val sliderDpi = (
                                    if (spec.appWidgetDpi == APP_WIDGET_DPI_AUTO) systemDpi else spec.appWidgetDpi
                                    ).coerceIn(APP_WIDGET_DPI_MIN, APP_WIDGET_DPI_MAX).toFloat()
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = stringResource(R.string.widget_builder_app_widget_dpi),
                                        color = LauncherColors.TextPrimary,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium,
                                    )
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = if (spec.appWidgetDpi == APP_WIDGET_DPI_AUTO) {
                                                stringResource(R.string.widget_builder_app_widget_dpi_auto_value, systemDpi)
                                            } else {
                                                "${spec.appWidgetDpi} dpi"
                                            },
                                            color = LauncherColors.AccentCyan,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Bold,
                                        )
                                        if (spec.appWidgetDpi != APP_WIDGET_DPI_AUTO) {
                                            Text(
                                                text = stringResource(R.string.widget_builder_app_widget_dpi_auto),
                                                color = LauncherColors.AccentCyan,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(6.dp))
                                                    .background(LauncherColors.AccentCyan.copy(alpha = 0.16f))
                                                    .clickable {
                                                        LauncherCustomWidgetStore.updateAppWidgetDpi(
                                                            context = context,
                                                            widgetId = spec.id,
                                                            dpi = APP_WIDGET_DPI_AUTO,
                                                        )
                                                    }
                                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                                            )
                                        }
                                    }
                                }
                                Slider(
                                    value = sliderDpi,
                                    onValueChange = { next ->
                                        val snapped = ((next / APP_WIDGET_DPI_STEP).roundToInt() * APP_WIDGET_DPI_STEP)
                                        LauncherCustomWidgetStore.updateAppWidgetDpi(
                                            context = context,
                                            widgetId = spec.id,
                                            dpi = snapped,
                                        )
                                    },
                                    valueRange = APP_WIDGET_DPI_MIN.toFloat()..APP_WIDGET_DPI_MAX.toFloat(),
                                    steps = ((APP_WIDGET_DPI_MAX - APP_WIDGET_DPI_MIN) / APP_WIDGET_DPI_STEP) - 1,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(26.dp),
                                    colors = SliderDefaults.colors(
                                        thumbColor = LauncherColors.AccentCyan,
                                        activeTrackColor = LauncherColors.AccentCyan,
                                        inactiveTrackColor = LauncherColors.TextMuted.copy(alpha = 0.4f),
                                    ),
                                )
                            }
                        }
                        if (spec.isEditable()) {
                            Text(
                                text = stringResource(R.string.home_widget_edit_builder),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        onOpenWidgetBuilder(item.widgetId)
                                        onClear()
                                    }
                                    .padding(12.dp),
                                color = LauncherColors.AccentCyan,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        if (spec.isDuplicatable()) {
                            Text(
                                text = stringResource(R.string.home_widget_duplicate),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        val copy = LauncherCustomWidgetStore.duplicateWidget(
                                            context,
                                            item.widgetId,
                                            copySuffix,
                                        )
                                        if (copy != null) {
                                            val added = LauncherHomeStore.addCustomWidget(
                                                context = context,
                                                widgetId = copy.id,
                                                spanX = item.spanX,
                                                spanY = item.spanY,
                                                page = pageIndex,
                                            )
                                            if (added) {
                                                onConfigChanged()
                                            } else {
                                                LauncherCustomWidgetStore.deleteWidget(context, copy.id)
                                                Toast.makeText(context, desktopFullMsg, Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                        onClear()
                                    }
                                    .padding(12.dp),
                                color = LauncherColors.TextPrimary,
                            )
                        }
                    }
                }
                if (item != null) {
                    Text(
                        text = stringResource(R.string.launcher_icon_menu_drag),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onStartMove(item.key)
                                onClear()
                            }
                            .padding(12.dp),
                        color = LauncherColors.TextPrimary,
                    )
                    if (item !is LauncherHomeItem.CustomWidget &&
                        item !is LauncherHomeItem.ProgramWindow
                    ) {
                        val isAutostart = item.key == autostartKey
                        Text(
                            text = stringResource(R.string.launcher_icon_menu_autostart) +
                                if (isAutostart) " ✓" else "",
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    LauncherHomeStore.setAutostartKey(
                                        context,
                                        if (isAutostart) null else item.key,
                                    )
                                    onConfigChanged()
                                    onClear()
                                }
                                .padding(12.dp),
                            color = LauncherColors.TextPrimary,
                        )
                    }
                    Text(
                        text = stringResource(R.string.launcher_icon_menu_remove),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                LauncherHomeStore.removeItem(context, item, page = pageIndex)
                                onConfigChanged()
                                onClear()
                            }
                            .padding(12.dp),
                        color = LauncherColors.WarningRed,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onClear) {
                Text(stringResource(R.string.action_done), color = LauncherColors.TextSecondary)
            }
        },
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LauncherDesktopGridItemView(
    item: LauncherHomeItem,
    pageIndex: Int,
    programWindowOverlayAllowed: Boolean,
    programWindowHiddenByMainVd: Boolean = false,
    programWindowPastViewportLeft: Boolean,
    programWindowPastViewportVertical: Boolean = false,
    col: Int,
    row: Int,
    spanX: Int,
    spanY: Int,
    baseXPx: Float,
    baseYPx: Float,
    baseWPx: Float,
    baseHPx: Float,
    cellWidthPx: Float,
    cellHeightPx: Float,
    colGapPx: Float,
    rowGapPx: Float,
    gridColumns: Int,
    totalRows: Int,
    homeItems: List<LauncherHomeItem>,
    autostartKey: String?,
    appsByPackage: Map<String, LaunchableAppEntry>,
    splitPresets: List<LauncherSplitPreset>,
    destinationPresetsById: Map<String, LauncherDestinationPreset>,
    phonePresetsById: Map<String, LauncherPhonePreset>,
    visibleApps: List<LaunchableAppEntry>,
    customSpec: CustomWidgetSpec?,
    canViewModel: CanDataViewModel,
    isDragMode: Boolean,
    isSelected: Boolean,
    iconScale: Float,
    cornerRadiusDp: Int,
    borderEnabled: Boolean,
    context: Context,
    onEnableDragMode: () -> Unit,
    onSelect: () -> Unit,
    onOpenContextMenu: () -> Unit,
    onMoveItem2D: (targetCol: Int, targetRow: Int) -> Unit,
    onResizeItem2D: (nextSpanX: Int, nextSpanY: Int) -> Unit,
    onRemoveItem: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current

    var isDraggingMove by remember { mutableStateOf(false) }
    var moveOffsetX by remember { mutableFloatStateOf(0f) }
    var moveOffsetY by remember { mutableFloatStateOf(0f) }

    var isResizing by remember { mutableStateOf(false) }
    var resizeAxis by remember { mutableStateOf(WidgetResizeAxis.BOTH) }
    var resizeDragX by remember { mutableFloatStateOf(0f) }
    var resizeDragY by remember { mutableFloatStateOf(0f) }

    val latestOnSelect by rememberUpdatedState(onSelect)
    val latestOnMoveItem2D by rememberUpdatedState(onMoveItem2D)
    val latestOnResizeItem2D by rememberUpdatedState(onResizeItem2D)
    val latestOnRemoveItem by rememberUpdatedState(onRemoveItem)
    val latestHomeItems by rememberUpdatedState(homeItems)
    val latestCustomSpec by rememberUpdatedState(customSpec)

    fun resolveMoveTarget(offsetX: Float, offsetY: Float): Triple<Int, Int, Boolean> {
        val colShift = (offsetX / (cellWidthPx + colGapPx)).roundToInt()
        val rowShift = (offsetY / (cellHeightPx + rowGapPx)).roundToInt()
        val rawTargetRow = row + rowShift
        val draggedAboveGrid = rawTargetRow < 0 && offsetY < -cellHeightPx * (row + 0.6f)
        val clampedCol = (col + colShift).coerceIn(0, (gridColumns - spanX).coerceAtLeast(0))
        val clampedRow = rawTargetRow.coerceIn(0, (totalRows - spanY).coerceAtLeast(0))
        return Triple(clampedCol, clampedRow, draggedAboveGrid)
    }

    val (targetCol, targetRow, rawDraggedAboveGrid) = resolveMoveTarget(moveOffsetX, moveOffsetY)
    val isDraggedAboveGrid = isDraggingMove && rawDraggedAboveGrid
    val canDropMove = !isDraggedAboveGrid && canMoveHomeItem2D(homeItems, item, targetCol, targetRow, gridColumns, maxRows = totalRows)

    val sizeConstraint = customSpec?.sizeConstraint() ?: CustomWidgetSizeConstraint()
    val maxSpanX = (gridColumns - col).coerceAtLeast(1).coerceAtMost(GRID_COLUMNS_MAX)
    val maxSpanY = (totalRows - row).coerceAtLeast(1).coerceAtMost(GRID_ROWS_MAX)
    val latestMaxSpanX by rememberUpdatedState(maxSpanX)
    val latestMaxSpanY by rememberUpdatedState(maxSpanY)

    fun computeResizeSpan(dragX: Float, dragY: Float, axis: WidgetResizeAxis): Pair<Int, Int> {
        val desiredX = (((baseWPx + dragX + colGapPx) / (cellWidthPx + colGapPx)).roundToInt())
            .coerceIn(1, latestMaxSpanX)
        val desiredY = (((baseHPx + dragY + rowGapPx) / (cellHeightPx + rowGapPx)).roundToInt())
            .coerceIn(1, latestMaxSpanY)
        return resolveConstrainedWidgetResizeSpan(
            spec = latestCustomSpec,
            currentSpanX = spanX,
            currentSpanY = spanY,
            desiredSpanX = desiredX,
            desiredSpanY = desiredY,
            maxAvailableSpanX = latestMaxSpanX,
            maxAvailableSpanY = latestMaxSpanY,
            axis = axis,
        )
    }

    val (snappedSpanX, snappedSpanY) = computeResizeSpan(resizeDragX, resizeDragY, resizeAxis)
    val canCommitResize = canPlaceHomeItem2D(
        col = col,
        row = row,
        spanX = snappedSpanX,
        spanY = snappedSpanY,
        gridColumns = gridColumns,
        items = homeItems,
        excluded = setOf(item),
        maxRows = totalRows,
    )

    val baseWDp = with(density) { baseWPx.toDp() }
    val baseHDp = with(density) { baseHPx.toDp() }
    val isCustomWidget = item is LauncherHomeItem.CustomWidget
    val isGridResizable = isCustomWidget || item is LauncherHomeItem.ProgramWindow
    val itemCornerRadiusDp = cornerRadiusDp

    val baseIconSizePx = with(density) { 60.dp.toPx() }.coerceAtLeast(1f)
    val desiredIconPx = with(density) { (60f * iconScale).dp.toPx() }
    val clampedSquareIconPx = minOf(desiredIconPx, minOf(cellWidthPx, cellHeightPx)).coerceAtLeast(1f)
    val effectiveSquareIconScale = clampedSquareIconPx / baseIconSizePx
    val clampedTileHeightPx = minOf(desiredIconPx, cellHeightPx).coerceAtLeast(1f)
    val effectiveTileIconScale = clampedTileHeightPx / baseIconSizePx

    // 1) Snap-to-grid move target ghost
    if (isDraggingMove) {
        val ghostXPx = if (isDraggedAboveGrid) baseXPx else targetCol * (cellWidthPx + colGapPx)
        val ghostYPx = if (isDraggedAboveGrid) baseYPx else targetRow * (cellHeightPx + rowGapPx)
        val ghostColor = if (canDropMove) LauncherColors.AccentCyan else LauncherColors.WarningRed
        Box(
            modifier = Modifier
                .offset { IntOffset(ghostXPx.roundToInt(), ghostYPx.roundToInt()) }
                .size(baseWDp, baseHDp)
                .zIndex(900f)
                .border(2.dp, ghostColor, RoundedCornerShape(itemCornerRadiusDp.dp))
                .background(ghostColor.copy(alpha = 0.22f), RoundedCornerShape(itemCornerRadiusDp.dp)),
            contentAlignment = Alignment.Center,
        ) {
            if (isDraggedAboveGrid) {
                Text(
                    text = stringResource(R.string.launcher_icon_menu_remove),
                    color = Color.White,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .background(LauncherColors.WarningRed.copy(alpha = 0.85f), RoundedCornerShape(6.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
        }
    }

    // 2) Live resize snap ghost preview
    if (isResizing && isGridResizable) {
        val ghostWPx = snappedSpanX * cellWidthPx + (snappedSpanX - 1) * colGapPx
        val ghostHPx = snappedSpanY * cellHeightPx + (snappedSpanY - 1) * rowGapPx
        val ghostWDp = with(density) { ghostWPx.toDp() }
        val ghostHDp = with(density) { ghostHPx.toDp() }
        val ghostColor = if (canCommitResize) LauncherColors.AccentCyan else LauncherColors.WarningRed
        val ghostShape = RoundedCornerShape(itemCornerRadiusDp.dp)
        Box(
            modifier = Modifier
                .offset { IntOffset(baseXPx.roundToInt(), baseYPx.roundToInt()) }
                .size(ghostWDp, ghostHDp)
                .zIndex(950f)
                .border(2.dp, ghostColor, ghostShape)
                .background(ghostColor.copy(alpha = 0.22f), ghostShape)
                .padding(6.dp),
        ) {
            Text(
                text = "${snappedSpanX}×${snappedSpanY}",
                color = Color.White,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .background(ghostColor.copy(alpha = 0.90f), RoundedCornerShape(6.dp))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }
    }

    val renderXPx = if (isDraggingMove) baseXPx + moveOffsetX else baseXPx
    val renderYPx = if (isDraggingMove) baseYPx + moveOffsetY else baseYPx

    Box(
        modifier = Modifier
            .offset { IntOffset(renderXPx.roundToInt(), renderYPx.roundToInt()) }
            .size(baseWDp, baseHDp)
            .zIndex(if (isDraggingMove || isResizing) 1000f else if (isSelected && isDragMode) 20f else 1f)
            .then(
                if (isDragMode) {
                    Modifier.border(
                        width = if (isSelected && isGridResizable) 1.5.dp else 0.8.dp,
                        color = if (isGridResizable) {
                            LauncherColors.AccentCyan.copy(alpha = if (isSelected) 0.95f else 0.55f)
                        } else {
                            LauncherColors.AccentCyan.copy(alpha = 0.45f)
                        },
                        shape = RoundedCornerShape(itemCornerRadiusDp.dp),
                    )
                } else {
                    Modifier
                },
            )
            .then(
                if (isDragMode) {
                    Modifier.pointerInput(
                        item.key,
                        col,
                        row,
                        spanX,
                        spanY,
                        gridColumns,
                        cellWidthPx,
                        cellHeightPx,
                        colGapPx,
                        rowGapPx,
                    ) {
                        detectDragGestures(
                            onDragStart = {
                                latestOnSelect()
                                isDraggingMove = true
                                moveOffsetX = 0f
                                moveOffsetY = 0f
                            },
                            onDrag = { change, dragAmount ->
                                change.consume()
                                moveOffsetX += dragAmount.x
                                moveOffsetY += dragAmount.y
                            },
                            onDragEnd = {
                                val finalOffsetX = moveOffsetX
                                val finalOffsetY = moveOffsetY
                                val hasMoved = abs(finalOffsetX) > 10f || abs(finalOffsetY) > 10f
                                if (hasMoved) {
                                    val (endTargetCol, endTargetRow, endDraggedAboveGrid) =
                                        resolveMoveTarget(finalOffsetX, finalOffsetY)
                                    if (endDraggedAboveGrid) {
                                        latestOnRemoveItem()
                                    } else if (endTargetCol != col || endTargetRow != row) {
                                        latestOnMoveItem2D(endTargetCol, endTargetRow)
                                    }
                                }
                                isDraggingMove = false
                                moveOffsetX = 0f
                                moveOffsetY = 0f
                            },
                            onDragCancel = {
                                isDraggingMove = false
                                moveOffsetX = 0f
                                moveOffsetY = 0f
                            },
                        )
                    }
                } else {
                    Modifier
                },
            )
            .graphicsLayer {
                if (isDraggingMove) {
                    scaleX = if (isGridResizable) 1.04f else 1.14f
                    scaleY = if (isGridResizable) 1.04f else 1.14f
                    shadowElevation = 20f
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        when (item) {
            is LauncherHomeItem.App -> {
                val app = appsByPackage[item.packageName]
                if (app != null) {
                    LauncherAppDockIcon(
                        app = app,
                        autostart = item.key == autostartKey,
                        iconScale = effectiveSquareIconScale,
                        cornerRadiusDp = cornerRadiusDp,
                        isDragMode = isDragMode,
                        borderEnabled = borderEnabled,
                        onClick = {
                            if (!isDragMode) {
                                launchLauncherApp(context, app.packageName, app.activityName)
                            } else {
                                onOpenContextMenu()
                            }
                        },
                        onLongClick = onEnableDragMode,
                    )
                } else if (isDragMode) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(RoundedCornerShape(cornerRadiusDp.dp))
                            .background(LauncherColors.CardDark.copy(alpha = 0.78f))
                            .clickableWithSound { onOpenContextMenu() }
                            .padding(4.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = item.packageName.substringAfterLast('.'),
                            color = LauncherColors.TextMuted,
                            fontSize = 10.sp,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .size(18.dp)
                                .background(LauncherColors.WarningRed, CircleShape)
                                .clickable { onRemoveItem() },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = stringResource(R.string.launcher_icon_menu_remove),
                                tint = Color.White,
                                modifier = Modifier.size(11.dp),
                            )
                        }
                    }
                }
            }
            is LauncherHomeItem.Split -> {
                val preset = splitPresets.firstOrNull { it.id == item.presetId }
                if (preset != null) {
                    LauncherSplitDockIcon(
                        preset = preset,
                        leftApp = appsByPackage[preset.leftPackage],
                        rightApp = appsByPackage[preset.rightPackage],
                        autostart = item.key == autostartKey,
                        iconScale = effectiveSquareIconScale,
                        cornerRadiusDp = cornerRadiusDp,
                        isDragMode = isDragMode,
                        borderEnabled = borderEnabled,
                        onClick = {
                            if (!isDragMode) {
                                launchSplitPreset(context, preset, visibleApps)
                            } else {
                                onOpenContextMenu()
                            }
                        },
                        onLongClick = onEnableDragMode,
                    )
                }
            }
            is LauncherHomeItem.TbmAutomation -> {
                LauncherTbmAutoDockIcon(
                    automationId = item.automationId,
                    name = item.automationName,
                    iconName = item.iconName,
                    autostart = item.key == autostartKey,
                    iconScale = effectiveSquareIconScale,
                    cornerRadiusDp = cornerRadiusDp,
                    isDragMode = isDragMode,
                    borderEnabled = borderEnabled,
                    onClick = {
                        if (!isDragMode) {
                            val tbmRepo = TbmRepositoryProvider.get(context)
                            val execMsg = context.getString(R.string.launcher_tbm_automation_executed, item.automationName)
                            val failMsg = context.getString(R.string.launcher_tbm_automation_failed, item.automationName, "Error")
                            scope.launch {
                                val res = tbmRepo.runAutomation(item.automationId)
                                if (res.getOrDefault(false)) {
                                    Toast.makeText(context, execMsg, Toast.LENGTH_SHORT).show()
                                } else {
                                    Toast.makeText(context, failMsg, Toast.LENGTH_SHORT).show()
                                }
                            }
                        } else {
                            onOpenContextMenu()
                        }
                    },
                    onLongClick = onEnableDragMode,
                )
            }
            is LauncherHomeItem.Destination -> {
                val livePreset = item.presetId?.let { destinationPresetsById[it] }
                val resolvedItem = if (livePreset != null) {
                    item.copy(
                        title = livePreset.title,
                        url = livePreset.url,
                        iconName = livePreset.iconName,
                        colorHue = livePreset.colorHue,
                        openInProgramWindow = livePreset.openInProgramWindow,
                    )
                } else {
                    item
                }
                LauncherDestinationDockIcon(
                    item = resolvedItem,
                    autostart = item.key == autostartKey,
                    iconScale = effectiveTileIconScale,
                    cornerRadiusDp = cornerRadiusDp,
                    isDragMode = isDragMode,
                    borderEnabled = borderEnabled,
                    onClick = {
                        if (!isDragMode) {
                            if (vad.dashing.tbox.assistant.AssistantTrainingRecorder.isRecording) {
                                val actionKey = resolvedItem.presetId
                                    ?.let { destinationPresetActionKey(it) }
                                    ?: "destination:${resolvedItem.url}"
                                vad.dashing.tbox.assistant.AssistantTrainingRecorder.record(
                                    vad.dashing.tbox.assistant.LearnedAction.QuickControl(
                                        actionKey,
                                        resolvedItem.title,
                                    ),
                                )
                            }
                            launchDestinationShortcut(
                                context = context,
                                rawUrl = resolvedItem.url,
                                openInProgramWindow = resolvedItem.openInProgramWindow,
                            )
                        } else {
                            onOpenContextMenu()
                        }
                    },
                    onLongClick = onEnableDragMode,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            is LauncherHomeItem.PhoneContact -> {
                val livePreset = phonePresetsById[item.presetId]
                val resolvedName = livePreset?.name ?: item.name
                val resolvedNumber = livePreset?.number ?: item.number
                val resolvedShowNumber = livePreset?.showNumber ?: item.showNumber
                val resolvedIcon = livePreset?.iconName ?: item.iconName
                val resolvedColorHue = livePreset?.colorHue ?: item.colorHue
                LauncherPhoneDockIcon(
                    name = resolvedName,
                    number = resolvedNumber,
                    showNumber = resolvedShowNumber,
                    iconName = resolvedIcon,
                    colorHue = resolvedColorHue,
                    autostart = item.key == autostartKey,
                    iconScale = effectiveTileIconScale,
                    cornerRadiusDp = cornerRadiusDp,
                    isDragMode = isDragMode,
                    borderEnabled = borderEnabled,
                    onClick = {
                        if (!isDragMode) {
                            if (vad.dashing.tbox.assistant.AssistantTrainingRecorder.isRecording) {
                                val actionKey = phonePresetActionKey(item.presetId)
                                vad.dashing.tbox.assistant.AssistantTrainingRecorder.record(
                                    vad.dashing.tbox.assistant.LearnedAction.QuickControl(
                                        actionKey,
                                        resolvedName,
                                    ),
                                )
                            }
                            dialPhoneNumberOrRequestPermission(context, resolvedNumber)
                        } else {
                            onOpenContextMenu()
                        }
                    },
                    onLongClick = onEnableDragMode,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            is LauncherHomeItem.Dialer -> {
                LauncherDialerDockIcon(
                    autostart = item.key == autostartKey,
                    iconScale = effectiveSquareIconScale,
                    cornerRadiusDp = cornerRadiusDp,
                    isDragMode = isDragMode,
                    borderEnabled = borderEnabled,
                    onClick = {
                        if (!isDragMode) {
                            LauncherDialerOverlayWindow.toggle(context)
                        } else {
                            onOpenContextMenu()
                        }
                    },
                    onLongClick = onEnableDragMode,
                )
            }
            is LauncherHomeItem.ProgramWindow -> {
                val sessions by LauncherVirtualDisplayManager.programWindowSessions
                    .collectAsStateWithLifecycle()
                val session = sessions[item.windowId]?.takeIf { it.packageName == item.packageName }
                val snapshots by LauncherProgramWindowSnapshotStore.snapshots
                    .collectAsStateWithLifecycle()
                val snapshot = snapshots[item.windowId]?.takeIf {
                    session != null && it.packageName == item.packageName
                }
                val app = appsByPackage[item.packageName]
                val showIconRevision by
                    LauncherAppConfigStore.experimentalVirtualDisplayProgramWindowShowIconRevisionFlow
                        .collectAsStateWithLifecycle()
                val showIcon = remember(item.windowId, showIconRevision) {
                    LauncherAppConfigStore.experimentalVirtualDisplayProgramWindowShowIcon(
                        context,
                        item.windowId,
                    )
                }
                val transparentBackgroundRevision by
                    LauncherAppConfigStore
                        .experimentalVirtualDisplayProgramWindowTransparentBackgroundRevisionFlow
                        .collectAsStateWithLifecycle()
                val transparentBackground = remember(item.windowId, transparentBackgroundRevision) {
                    LauncherAppConfigStore.experimentalVirtualDisplayProgramWindowTransparentBackground(
                        context,
                        item.windowId,
                    )
                }
                val ambilightState = LocalLauncherAmbilightState.current
                var closeButtonBounds by remember(item.windowId) { mutableStateOf<Rect?>(null) }
                var matteCardBounds by remember(item.windowId) {
                    mutableStateOf<androidx.compose.ui.geometry.Rect?>(null)
                }
                val embeddedZoneBounds by LauncherEmbeddedBoundsState.embeddedZoneBoundsFlow
                    .collectAsStateWithLifecycle()
                val desktopPageScrolling by LauncherVirtualDisplayManager.desktopPageScrolling
                    .collectAsStateWithLifecycle()
                val surfaceCrossedAdasZone = session != null &&
                    (
                        programWindowPastViewportLeft ||
                            programWindowPastViewportVertical ||
                            closeButtonBounds?.let { bounds ->
                                embeddedZoneBounds?.let {
                                    bounds.left < it.left ||
                                        bounds.top < it.top - 2 ||
                                        bounds.bottom > it.bottom + 2
                                } == true
                            } == true
                        )
                val wantSurfaceHost = !isDragMode &&
                    session != null &&
                    !session.suspended &&
                    programWindowOverlayAllowed &&
                    !desktopPageScrolling &&
                    !surfaceCrossedAdasZone
                val forceImmediateUnmount = session == null ||
                    surfaceCrossedAdasZone ||
                    programWindowHiddenByMainVd ||
                    session.coveredByOverlay
                var wasSurfaceHostMounted by remember(item.windowId, session?.generation) {
                    mutableStateOf(false)
                }
                var hasLiveFirstFrame by remember(item.windowId, session?.generation) {
                    mutableStateOf(false)
                }
                var handoffReadyToUnmount by remember(
                    item.windowId,
                    session?.generation,
                    wantSurfaceHost,
                ) {
                    mutableStateOf(false)
                }
                val surfaceState = resolveProgramWindowSurfaceState(
                    wantSurfaceHost = wantSurfaceHost,
                    wasSurfaceHostMounted = wasSurfaceHostMounted,
                    hasLiveFirstFrame = hasLiveFirstFrame,
                    handoffReadyToUnmount = handoffReadyToUnmount,
                    forceImmediateUnmount = forceImmediateUnmount,
                )
                val shouldMountSurfaceHost = surfaceState.mountSurfaceHost
                val renderBackdropAndSnapshot = surfaceState.renderBackdropAndSnapshot
                val closeButtonSession = session?.takeIf { wantSurfaceHost }
                LaunchedEffect(surfaceState.handoffToSnapshot, item.windowId, session?.generation) {
                    if (surfaceState.handoffToSnapshot) {
                        LauncherProgramWindowSnapshotStore.captureNow(item.windowId)
                        withFrameNanos {}
                        withFrameNanos {}
                        handoffReadyToUnmount = true
                    }
                }
                SideEffect {
                    wasSurfaceHostMounted = shouldMountSurfaceHost
                    if (!shouldMountSurfaceHost) {
                        hasLiveFirstFrame = false
                    }
                }
                val placeholderBackdrop = if (LauncherThemeState.darkTheme) {
                    LauncherColors.CardDark.copy(alpha = 0.06f)
                } else {
                    // A light translucent veil keeps the placeholder soft on bright wallpapers.
                    Color.White.copy(alpha = 0.18f)
                }
                DisposableEffect(item.windowId) {
                    onDispose {
                        LauncherVirtualDisplayProgramWindowCloseOverlay.hideForWindow(item.windowId)
                    }
                }
                SideEffect {
                    val activeSession = closeButtonSession
                    val bounds = closeButtonBounds
                    if (activeSession != null && bounds != null) {
                        LauncherVirtualDisplayProgramWindowCloseOverlay.updateWindow(
                            context = context,
                            windowId = item.windowId,
                            generation = activeSession.generation,
                            bounds = bounds,
                            useDarkTheme = LauncherThemeState.darkTheme,
                        )
                    } else {
                        LauncherVirtualDisplayProgramWindowCloseOverlay.hideForWindow(item.windowId)
                    }
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .onGloballyPositioned { coordinates ->
                            val bounds = coordinates.boundsInWindow()
                            closeButtonBounds = Rect(
                                bounds.left.roundToInt(),
                                bounds.top.roundToInt(),
                                bounds.right.roundToInt(),
                                bounds.bottom.roundToInt(),
                            )
                            matteCardBounds = bounds
                        }
                        .then(
                            if (!renderBackdropAndSnapshot) {
                                // Live opaque SurfaceView covers the entire interior; keep only
                                // the outer drop shadow / border (drawn strictly outside bounds)
                                // and skip rounded clip + frosted glass overdraw underneath.
                                if (!transparentBackground && ambilightState.floatingUiEnabledState.value) {
                                    Modifier.floatingCardDecoration(
                                        isDarkTheme = LauncherThemeState.darkTheme,
                                        cardBackgroundColor = Color.Transparent,
                                        borderEnabled = borderEnabled,
                                        cornerRadius = itemCornerRadiusDp.dp,
                                    )
                                } else if (borderEnabled) {
                                    val borderColor = if (transparentBackground) {
                                        LauncherColors.AccentCyan.copy(alpha = 0.30f)
                                    } else if (LauncherThemeState.darkTheme) {
                                        LauncherColors.TextMuted.copy(alpha = 0.25f)
                                    } else {
                                        Color.Black.copy(alpha = 0.15f)
                                    }
                                    Modifier.border(
                                        width = 1.dp,
                                        color = borderColor,
                                        shape = RoundedCornerShape(itemCornerRadiusDp.dp),
                                    )
                                } else {
                                    Modifier
                                }
                            } else if (!transparentBackground) {
                                Modifier.floatingDesktopCardSurface(
                                    floatingUiEnabled = ambilightState.floatingUiEnabledState.value,
                                    isDarkTheme = LauncherThemeState.darkTheme,
                                    ambilightState = ambilightState,
                                    cardBoundsProvider = { matteCardBounds },
                                    cornerRadius = itemCornerRadiusDp.dp,
                                    borderEnabled = borderEnabled,
                                    classicBackgroundColor = resolveRightPanelTopWidgetBgColor(
                                        floatingUiEnabled = false,
                                        isDarkTheme = LauncherThemeState.darkTheme,
                                        surfaceAlpha = ambilightState.floatingSurfaceAlphaState.floatValue,
                                    ),
                                    classicBorderColor = if (LauncherThemeState.darkTheme) {
                                        LauncherColors.TextMuted.copy(alpha = 0.25f)
                                    } else {
                                        Color.Black.copy(alpha = 0.15f)
                                    },
                                )
                            } else {
                                Modifier
                                    .clip(RoundedCornerShape(itemCornerRadiusDp.dp))
                                    .background(placeholderBackdrop)
                                    .then(
                                        if (borderEnabled) {
                                            Modifier.border(
                                                width = 1.dp,
                                                color = LauncherColors.AccentCyan.copy(alpha = 0.30f),
                                                shape = RoundedCornerShape(itemCornerRadiusDp.dp),
                                            )
                                        } else {
                                            Modifier
                                        },
                                    )
                            },
                        ),
                ) {
                    if (renderBackdropAndSnapshot && snapshot != null) {
                        // Keep the last captured real frame over the frosted matte card while
                        // sliding past the ADAS edge, paging back, dragging, or waiting for the
                        // reattached GL/TextureView host to deliver its first real frame.
                        Image(
                            bitmap = snapshot.imageBitmap,
                            contentDescription = null,
                            contentScale = ContentScale.FillBounds,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else if (session == null || !hasLiveFirstFrame) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .then(
                                    if (!isDragMode && session == null) {
                                        Modifier.combinedClickable(
                                            interactionSource = remember { MutableInteractionSource() },
                                            indication = null,
                                            onClick = {
                                                val opened = LauncherVirtualDisplayManager.openProgramWindow(
                                                    context = context,
                                                    windowId = item.windowId,
                                                    packageName = item.packageName,
                                                    pageIndex = pageIndex,
                                                )
                                                if (!opened) {
                                                    Toast.makeText(
                                                        context,
                                                        R.string.home_program_window_open_failed,
                                                        Toast.LENGTH_SHORT,
                                                    ).show()
                                                }
                                            },
                                            onLongClick = onEnableDragMode,
                                        )
                                    } else {
                                        Modifier
                                    },
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            LauncherProgramWindowPlaceholder(
                                app = app,
                                packageName = item.packageName,
                                iconScale = effectiveSquareIconScale,
                                cornerRadiusDp = itemCornerRadiusDp,
                                borderEnabled = borderEnabled,
                                showIcon = showIcon,
                            )
                        }
                    }

                    // A top-z SurfaceView is not clipped by the pager. Only mount it while
                    // this page actually owns the desktop viewport, is not scrolling, the
                    // session is not paused by LauncherVdPauseActivity, and the card has not
                    // crossed the ADAS edge (plus a short backdrop handoff before unmount).
                    val liveSession = session?.takeIf { shouldMountSurfaceHost }
                    if (liveSession != null) {
                        androidx.compose.runtime.key(liveSession.generation) {
                            VirtualDisplaySurfaceHost(
                                slot = liveSession.slot,
                                packageName = item.packageName,
                                programWindowId = item.windowId,
                                floatingUiEnabled = false,
                                cardBorderEnabled = false,
                                cornerRadius = cornerRadiusDp.dp,
                                // SurfaceView is drawn above Compose and ignores Modifier.clip().
                                // Use the existing GLES rounded-surface path so the widget's
                                // corners match its rounded card background (TextureView mode
                                // falls back to Compose clip automatically).
                                roundingMode = FloatingCornerRoundingMode.GLES_SHADER,
                                isDarkTheme = LauncherThemeState.darkTheme,
                                screenBounds = null,
                                maskBitmap = null,
                                maskBitmapIsPreCropped = false,
                                suppressCornerMask = true,
                                holdUntilFirstRealFrame = true,
                                onFirstRealFrameShown = { hasLiveFirstFrame = true },
                                onSnapshotCaptured = { bitmap ->
                                    LauncherProgramWindowSnapshotStore.put(
                                        windowId = item.windowId,
                                        packageName = item.packageName,
                                        generation = liveSession.generation,
                                        bitmap = bitmap,
                                    )
                                },
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }

                    if (isDragMode) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .clickableWithSound { onOpenContextMenu() },
                        )
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(top = 5.dp, end = 6.dp)
                                .size(20.dp)
                                .background(LauncherColors.WarningRed, CircleShape)
                                .clickable { onRemoveItem() },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = stringResource(R.string.launcher_icon_menu_remove),
                                tint = Color.White,
                                modifier = Modifier.size(12.dp),
                            )
                        }
                    }
                }
            }
            is LauncherHomeItem.CustomWidget -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .then(
                            if (!isDragMode) {
                                Modifier.combinedClickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                    onClick = {},
                                    onLongClick = onEnableDragMode,
                                )
                            } else {
                                Modifier
                            },
                        ),
                ) {
                    if (customSpec != null) {
                        LauncherCustomWidgetView(
                            spec = customSpec,
                            surface = CustomWidgetRenderSurface.DESKTOP,
                            canViewModel = canViewModel,
                            spanX = spanX,
                            spanY = spanY,
                            isDragOrEditMode = isDragMode,
                            isPageActive = programWindowOverlayAllowed,
                            borderEnabled = borderEnabled,
                            cornerRadiusOverrideDp = cornerRadiusDp,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(RoundedCornerShape(cornerRadiusDp.dp))
                                .background(LauncherColors.CardDark.copy(alpha = 0.7f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = stringResource(R.string.widget_builder_app_widget_unavailable),
                                color = LauncherColors.TextMuted,
                                fontSize = 11.sp,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(6.dp),
                            )
                        }
                    }

                    if (isDragMode) {
                        // Intercept taps in edit mode to open context menu safely (incl. AppWidgets)
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .clickableWithSound { onOpenContextMenu() },
                        )

                        // Quick remove pill at TopEnd
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(top = 5.dp, end = 6.dp)
                                .size(20.dp)
                                .background(LauncherColors.WarningRed, CircleShape)
                                .clickable { onRemoveItem() },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = stringResource(R.string.launcher_icon_menu_remove),
                                tint = Color.White,
                                modifier = Modifier.size(12.dp),
                            )
                        }

                        // Quick content zoom pill (- / % / +) on third-party AppWidgets in edit mode
                        if (customSpec != null && customSpec.kind == CustomWidgetKind.APP_WIDGET) {
                            val currentScale = clampAppWidgetScale(customSpec.appWidgetScale)
                            val showPercentLabel = baseWDp >= 115.dp
                            Row(
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .padding(top = 5.dp, start = 6.dp, end = 30.dp)
                                    .height(22.dp)
                                    .clip(CircleShape)
                                    .background(LauncherColors.CardDarkElevated.copy(alpha = 0.90f))
                                    .border(1.dp, LauncherColors.AccentCyan.copy(alpha = 0.65f), CircleShape)
                                    .padding(horizontal = 3.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(20.dp)
                                        .clip(CircleShape)
                                        .clickableWithSound(enabled = currentScale > APP_WIDGET_SCALE_MIN + 0.005f) {
                                            LauncherCustomWidgetStore.updateAppWidgetScale(
                                                context = context,
                                                widgetId = customSpec.id,
                                                scale = currentScale - APP_WIDGET_SCALE_STEP,
                                            )
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = "−",
                                        color = if (currentScale > APP_WIDGET_SCALE_MIN + 0.005f) {
                                            Color.White
                                        } else {
                                            LauncherColors.TextMuted
                                        },
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                                if (showPercentLabel) {
                                    Text(
                                        text = "${(currentScale * 100).roundToInt()}%",
                                        color = LauncherColors.AccentCyan,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(6.dp))
                                            .clickableWithSound {
                                                LauncherCustomWidgetStore.updateAppWidgetScale(
                                                    context = context,
                                                    widgetId = customSpec.id,
                                                    scale = 1.0f,
                                                )
                                            }
                                            .padding(horizontal = 4.dp, vertical = 1.dp),
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .size(20.dp)
                                        .clip(CircleShape)
                                        .clickableWithSound(enabled = currentScale < APP_WIDGET_SCALE_MAX - 0.005f) {
                                            LauncherCustomWidgetStore.updateAppWidgetScale(
                                                context = context,
                                                widgetId = customSpec.id,
                                                scale = currentScale + APP_WIDGET_SCALE_STEP,
                                            )
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = "+",
                                        color = if (currentScale < APP_WIDGET_SCALE_MAX - 0.005f) {
                                            Color.White
                                        } else {
                                            LauncherColors.TextMuted
                                        },
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Direct grid-snapping corner and edge resize handles for CustomWidget on the Desktop grid
        if (isDragMode && isGridResizable) {
            val allowHorizontal = sizeConstraint.canResizeHorizontal()
            val allowVertical = sizeConstraint.canResizeVertical()

            // Right edge handle -> width (spanX)
            if (allowHorizontal) {
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .size(width = 18.dp, height = 36.dp)
                        .pointerInput(item.key, col, row, spanX, spanY, cellWidthPx, colGapPx, gridColumns, totalRows) {
                            detectDragGestures(
                                onDragStart = {
                                    latestOnSelect()
                                    resizeAxis = WidgetResizeAxis.HORIZONTAL
                                    isResizing = true
                                    resizeDragX = 0f
                                    resizeDragY = 0f
                                },
                                onDrag = { change, dragAmount ->
                                    change.consume()
                                    resizeDragX += dragAmount.x
                                },
                                onDragEnd = {
                                    val (nextX, nextY) = computeResizeSpan(resizeDragX, 0f, WidgetResizeAxis.HORIZONTAL)
                                    val ok = canPlaceHomeItem2D(
                                        col = col,
                                        row = row,
                                        spanX = nextX,
                                        spanY = nextY,
                                        gridColumns = gridColumns,
                                        items = latestHomeItems,
                                        excluded = setOf(item),
                                        maxRows = totalRows,
                                    )
                                    isResizing = false
                                    resizeDragX = 0f
                                    resizeDragY = 0f
                                    if (ok && (nextX != spanX || nextY != spanY)) {
                                        latestOnResizeItem2D(nextX, nextY)
                                    }
                                },
                                onDragCancel = {
                                    isResizing = false
                                    resizeDragX = 0f
                                    resizeDragY = 0f
                                },
                            )
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .size(width = 4.dp, height = 22.dp)
                            .background(LauncherColors.AccentCyan, CircleShape),
                    )
                }
            }

            // Bottom edge handle -> height (spanY)
            if (allowVertical) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .size(width = 36.dp, height = 18.dp)
                        .pointerInput(item.key, col, row, spanX, spanY, cellHeightPx, rowGapPx, gridColumns, totalRows) {
                            detectDragGestures(
                                onDragStart = {
                                    latestOnSelect()
                                    resizeAxis = WidgetResizeAxis.VERTICAL
                                    isResizing = true
                                    resizeDragX = 0f
                                    resizeDragY = 0f
                                },
                                onDrag = { change, dragAmount ->
                                    change.consume()
                                    resizeDragY += dragAmount.y
                                },
                                onDragEnd = {
                                    val (nextX, nextY) = computeResizeSpan(0f, resizeDragY, WidgetResizeAxis.VERTICAL)
                                    val ok = canPlaceHomeItem2D(
                                        col = col,
                                        row = row,
                                        spanX = nextX,
                                        spanY = nextY,
                                        gridColumns = gridColumns,
                                        items = latestHomeItems,
                                        excluded = setOf(item),
                                        maxRows = totalRows,
                                    )
                                    isResizing = false
                                    resizeDragX = 0f
                                    resizeDragY = 0f
                                    if (ok && (nextX != spanX || nextY != spanY)) {
                                        latestOnResizeItem2D(nextX, nextY)
                                    }
                                },
                                onDragCancel = {
                                    isResizing = false
                                    resizeDragX = 0f
                                    resizeDragY = 0f
                                },
                            )
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .size(width = 22.dp, height = 4.dp)
                            .background(LauncherColors.AccentCyan, CircleShape),
                    )
                }
            }

            // Bottom-right corner handle -> both spanX & spanY
            if (allowHorizontal && allowVertical) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .size(26.dp)
                        .pointerInput(
                            item.key,
                            col,
                            row,
                            spanX,
                            spanY,
                            cellWidthPx,
                            cellHeightPx,
                            colGapPx,
                            rowGapPx,
                            gridColumns,
                            totalRows,
                        ) {
                            detectDragGestures(
                                onDragStart = {
                                    latestOnSelect()
                                    resizeAxis = WidgetResizeAxis.BOTH
                                    isResizing = true
                                    resizeDragX = 0f
                                    resizeDragY = 0f
                                },
                                onDrag = { change, dragAmount ->
                                    change.consume()
                                    resizeDragX += dragAmount.x
                                    resizeDragY += dragAmount.y
                                },
                                onDragEnd = {
                                    val (nextX, nextY) = computeResizeSpan(resizeDragX, resizeDragY, WidgetResizeAxis.BOTH)
                                    val ok = canPlaceHomeItem2D(
                                        col = col,
                                        row = row,
                                        spanX = nextX,
                                        spanY = nextY,
                                        gridColumns = gridColumns,
                                        items = latestHomeItems,
                                        excluded = setOf(item),
                                        maxRows = totalRows,
                                    )
                                    isResizing = false
                                    resizeDragX = 0f
                                    resizeDragY = 0f
                                    if (ok && (nextX != spanX || nextY != spanY)) {
                                        latestOnResizeItem2D(nextX, nextY)
                                    }
                                },
                                onDragCancel = {
                                    isResizing = false
                                    resizeDragX = 0f
                                    resizeDragY = 0f
                                },
                            )
                        },
                    contentAlignment = Alignment.BottomEnd,
                ) {
                    Box(
                        modifier = Modifier
                            .padding(3.dp)
                            .size(14.dp)
                            .background(LauncherColors.AccentCyan, CircleShape)
                            .border(2.dp, Color.White, CircleShape),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LauncherDestinationDockIcon(
    item: LauncherHomeItem.Destination,
    autostart: Boolean = false,
    iconScale: Float = 1f,
    cornerRadiusDp: Int = FLOATING_CARD_CORNER_RADIUS_DEFAULT,
    isDragMode: Boolean = false,
    borderEnabled: Boolean = true,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isDark = LauncherThemeState.darkTheme
    val contentColor = destinationContentColor(item.colorHue, isDark)
    val ambilightState = LocalLauncherAmbilightState.current
    val floatingUiEnabled = ambilightState.floatingUiEnabledState.value
    val cornerRadius = cornerRadiusDp.dp
    val cardBg = if (isDark) {
        LauncherColors.CardDarkElevated.copy(alpha = 0.40f)
    } else {
        Color.White.copy(alpha = 0.75f)
    }
    val cardBorder = if (isDark) {
        LauncherColors.TextMuted.copy(alpha = 0.25f)
    } else {
        Color.Black.copy(alpha = 0.15f)
    }
    var cardBounds by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }

    Box(
        modifier = modifier
            .height((60 * iconScale).dp)
            .onGloballyPositioned { coordinates ->
                cardBounds = coordinates.boundsInWindow()
            }
            .floatingDesktopCardSurface(
                floatingUiEnabled = floatingUiEnabled,
                isDarkTheme = isDark,
                ambilightState = ambilightState,
                cardBoundsProvider = { cardBounds },
                cornerRadius = cornerRadius,
                borderEnabled = borderEnabled,
                classicBackgroundColor = cardBg,
                classicBorderColor = cardBorder,
            )
            .then(
                if (isDragMode) {
                    Modifier.clickableWithSound(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onClick,
                    )
                } else {
                    Modifier.combinedClickableWithSound(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onClick,
                        onLongClick = onLongClick,
                    )
                }
            ),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                painter = painterResource(destinationIconRes(item.iconName)),
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size((32 * iconScale).dp),
            )
            Text(
                text = item.title,
                color = contentColor,
                fontSize = (14 * iconScale).sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (autostart) {
            LauncherAutostartBadge(Modifier.align(Alignment.TopEnd).padding((3 * iconScale).dp))
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LauncherPhoneDockIcon(
    name: String,
    number: String,
    showNumber: Boolean,
    iconName: String,
    colorHue: Float?,
    autostart: Boolean = false,
    iconScale: Float = 1f,
    cornerRadiusDp: Int = FLOATING_CARD_CORNER_RADIUS_DEFAULT,
    isDragMode: Boolean = false,
    borderEnabled: Boolean = true,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isDark = LauncherThemeState.darkTheme
    val contentColor = destinationContentColor(colorHue, isDark)
    val ambilightState = LocalLauncherAmbilightState.current
    val floatingUiEnabled = ambilightState.floatingUiEnabledState.value
    val cornerRadius = cornerRadiusDp.dp
    val cardBg = if (isDark) {
        LauncherColors.CardDarkElevated.copy(alpha = 0.40f)
    } else {
        Color.White.copy(alpha = 0.75f)
    }
    val cardBorder = if (isDark) {
        LauncherColors.TextMuted.copy(alpha = 0.25f)
    } else {
        Color.Black.copy(alpha = 0.15f)
    }
    var cardBounds by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }

    Box(
        modifier = modifier
            .height((60 * iconScale).dp)
            .onGloballyPositioned { coordinates ->
                cardBounds = coordinates.boundsInWindow()
            }
            .floatingDesktopCardSurface(
                floatingUiEnabled = floatingUiEnabled,
                isDarkTheme = isDark,
                ambilightState = ambilightState,
                cardBoundsProvider = { cardBounds },
                cornerRadius = cornerRadius,
                borderEnabled = borderEnabled,
                classicBackgroundColor = cardBg,
                classicBorderColor = cardBorder,
            )
            .then(
                if (isDragMode) {
                    Modifier.clickableWithSound(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onClick,
                    )
                } else {
                    Modifier.combinedClickableWithSound(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onClick,
                        onLongClick = onLongClick,
                    )
                }
            ),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                painter = painterResource(phoneIconRes(iconName)),
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size((28 * iconScale).dp),
            )
            Column(
                horizontalAlignment = Alignment.Start,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    text = name,
                    color = contentColor,
                    fontSize = (13.5f * iconScale).sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (showNumber && number.isNotBlank()) {
                    Text(
                        text = number,
                        color = contentColor.copy(alpha = 0.78f),
                        fontSize = (10.5f * iconScale).sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        if (autostart) {
            LauncherAutostartBadge(Modifier.align(Alignment.TopEnd).padding((3 * iconScale).dp))
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LauncherTbmAutoDockIcon(
    @Suppress("UNUSED_PARAMETER") automationId: String,
    name: String,
    iconName: String,
    autostart: Boolean = false,
    iconScale: Float = 1f,
    cornerRadiusDp: Int = FLOATING_CARD_CORNER_RADIUS_DEFAULT,
    isDragMode: Boolean = false,
    borderEnabled: Boolean = true,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val isDark = LauncherThemeState.darkTheme
    val ambilightState = LocalLauncherAmbilightState.current
    val floatingUiEnabled = ambilightState.floatingUiEnabledState.value
    val cornerRadius = cornerRadiusDp.dp
    val cardBg = if (isDark) {
        LauncherColors.CardDarkElevated.copy(alpha = 0.40f)
    } else {
        Color.White.copy(alpha = 0.75f)
    }
    val cardBorder = if (isDark) {
        LauncherColors.TextMuted.copy(alpha = 0.25f)
    } else {
        Color.Black.copy(alpha = 0.15f)
    }
    val iconColor = if (isDark) LauncherColors.AccentCyan else Color(0xFF374151)
    var cardBounds by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }

    Box(
        modifier = Modifier
            .size((60 * iconScale).dp)
            .onGloballyPositioned { coordinates ->
                cardBounds = coordinates.boundsInWindow()
            }
            .floatingDesktopCardSurface(
                floatingUiEnabled = floatingUiEnabled,
                isDarkTheme = isDark,
                ambilightState = ambilightState,
                cardBoundsProvider = { cardBounds },
                cornerRadius = cornerRadius,
                borderEnabled = borderEnabled,
                classicBackgroundColor = cardBg,
                classicBorderColor = cardBorder,
            )
            .then(
                if (isDragMode) {
                    Modifier.clickableWithSound(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onClick,
                    )
                } else {
                    Modifier.combinedClickableWithSound(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onClick,
                        onLongClick = onLongClick,
                    )
                }
            ),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.padding(2.dp),
        ) {
            Icon(
                imageVector = resolveTbmIconVector(iconName),
                contentDescription = name.ifBlank { "Автоматизация" },
                tint = iconColor,
                modifier = Modifier.size(((if (name.isNotBlank()) 28f else 34f) * iconScale).dp),
            )
            if (name.isNotBlank()) {
                Text(
                    text = name,
                    color = LauncherColors.TextPrimary,
                    fontSize = (9 * iconScale).sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        if (autostart) {
            LauncherAutostartBadge(Modifier.align(Alignment.TopEnd).padding((3 * iconScale).dp))
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LauncherProgramWindowPlaceholder(
    app: LaunchableAppEntry?,
    packageName: String,
    iconScale: Float,
    cornerRadiusDp: Int,
    borderEnabled: Boolean,
    showIcon: Boolean,
) {
    if (showIcon) {
        LauncherProgramWindowPlaceholderIcon(
            app = app,
            packageName = packageName,
            iconScale = iconScale,
            cornerRadiusDp = cornerRadiusDp,
            borderEnabled = borderEnabled,
        )
    } else {
        LauncherProgramWindowPlaceholderTitle(
            app = app,
            packageName = packageName,
        )
    }
}

@Composable
private fun LauncherProgramWindowPlaceholderIcon(
    app: LaunchableAppEntry?,
    packageName: String,
    iconScale: Float,
    cornerRadiusDp: Int,
    borderEnabled: Boolean,
) {
    val isDark = LauncherThemeState.darkTheme
    val tileColor = if (isDark) {
        LauncherColors.CardDarkElevated.copy(alpha = 0.24f)
    } else {
        Color.White.copy(alpha = 0.50f)
    }
    val borderColor = if (isDark) {
        Color.White.copy(alpha = 0.12f)
    } else {
        Color(0xFF0F172A).copy(alpha = 0.09f)
    }
    Box(
        modifier = Modifier
            .size((60f * iconScale).dp)
            .drawBehind {
                val radius = cornerRadiusDp.dp.toPx().coerceAtMost(minOf(size.width, size.height) / 2f)
                val corner = CornerRadius(radius, radius)
                val centerPoint = center
                val fadeRadius = size.maxDimension * 0.68f
                val softTileColor = tileColor.copy(alpha = tileColor.alpha * 0.72f)
                val faintTileColor = tileColor.copy(alpha = tileColor.alpha * 0.18f)
                drawRoundRect(
                    brush = Brush.radialGradient(
                        colorStops = arrayOf(
                            0f to tileColor,
                            0.34f to softTileColor,
                            0.72f to faintTileColor,
                            1f to tileColor.copy(alpha = 0f),
                        ),
                        center = centerPoint,
                        radius = fadeRadius,
                    ),
                    cornerRadius = corner,
                )
                if (borderEnabled) {
                    val strokeWidth = 1.dp.toPx()
                    val inset = strokeWidth / 2f
                    val softBorderColor = borderColor.copy(alpha = borderColor.alpha * 0.72f)
                    val faintBorderColor = borderColor.copy(alpha = borderColor.alpha * 0.18f)
                    drawRoundRect(
                        brush = Brush.radialGradient(
                            colorStops = arrayOf(
                                0f to borderColor,
                                0.34f to softBorderColor,
                                0.72f to faintBorderColor,
                                1f to borderColor.copy(alpha = 0f),
                            ),
                            center = centerPoint,
                            radius = fadeRadius,
                        ),
                        topLeft = Offset(inset, inset),
                        size = Size(size.width - strokeWidth, size.height - strokeWidth),
                        cornerRadius = CornerRadius(
                            (radius - inset).coerceAtLeast(0f),
                            (radius - inset).coerceAtLeast(0f),
                        ),
                        style = Stroke(width = strokeWidth),
                    )
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        if (app?.icon != null) {
            Image(
                bitmap = app.icon,
                contentDescription = app.label,
                modifier = Modifier.size((39f * iconScale).dp),
                contentScale = ContentScale.Fit,
            )
        } else {
            Box(
                modifier = Modifier
                    .size((36f * iconScale).dp)
                    .background(LauncherColors.AccentCyan.copy(alpha = 0.18f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = (app?.label ?: packageName).take(1).uppercase(),
                    color = LauncherColors.AccentCyan,
                    fontSize = (16f * iconScale).sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

@Composable
private fun LauncherProgramWindowPlaceholderTitle(
    app: LaunchableAppEntry?,
    packageName: String,
) {
    val ambilightState = LocalLauncherAmbilightState.current
    val titleAlpha = resolveProgramWindowPlaceholderTitleAlpha(
        floatingUiEnabled = ambilightState.floatingUiEnabledState.value,
        floatingSurfaceAlpha = ambilightState.floatingSurfaceAlphaState.floatValue,
    )
    val title = remember(app?.label, packageName) {
        app?.label?.takeIf { it.isNotBlank() } ?: packageName
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 24.dp, vertical = 16.dp)
            .graphicsLayer { alpha = titleAlpha },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = title,
            color = LauncherColors.TextPrimary,
            fontSize = PROGRAM_WINDOW_PLACEHOLDER_TITLE_FONT_SIZE_SP.sp,
            fontWeight = FontWeight.Black,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun LauncherAppDockIcon(
    app: LaunchableAppEntry,
    autostart: Boolean = false,
    iconScale: Float = 1f,
    cornerRadiusDp: Int = FLOATING_CARD_CORNER_RADIUS_DEFAULT,
    isDragMode: Boolean = false,
    borderEnabled: Boolean = true,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val isDark = LauncherThemeState.darkTheme
    val ambilightState = LocalLauncherAmbilightState.current
    val floatingUiEnabled = ambilightState.floatingUiEnabledState.value
    val cornerRadius = cornerRadiusDp.dp
    val cardBg = if (isDark) {
        LauncherColors.CardDarkElevated.copy(alpha = 0.40f)
    } else {
        Color.White.copy(alpha = 0.75f)
    }
    val cardBorder = if (isDark) {
        LauncherColors.TextMuted.copy(alpha = 0.25f)
    } else {
        Color.Black.copy(alpha = 0.15f)
    }
    var cardBounds by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }

    Box(
        modifier = Modifier
            .size((60 * iconScale).dp)
            .onGloballyPositioned { coordinates ->
                cardBounds = coordinates.boundsInWindow()
            }
            .floatingDesktopCardSurface(
                floatingUiEnabled = floatingUiEnabled,
                isDarkTheme = isDark,
                ambilightState = ambilightState,
                cardBoundsProvider = { cardBounds },
                cornerRadius = cornerRadius,
                borderEnabled = borderEnabled,
                classicBackgroundColor = cardBg,
                classicBorderColor = cardBorder,
            )
            .then(
                if (isDragMode) {
                    Modifier.clickableWithSound(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onClick,
                    )
                } else {
                    Modifier.combinedClickableWithSound(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onClick,
                        onLongClick = onLongClick,
                    )
                }
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (app.icon != null) {
            Image(
                bitmap = app.icon,
                contentDescription = app.label,
                modifier = Modifier.size((39 * iconScale).dp),
                contentScale = ContentScale.Fit,
            )
        } else {
            Text(
                text = app.label.take(1).uppercase(),
                color = LauncherColors.AccentCyan,
                fontSize = (16 * iconScale).sp,
                fontWeight = FontWeight.Bold,
            )
        }
        if (autostart) {
            LauncherAutostartBadge(Modifier.align(Alignment.TopEnd).padding((3 * iconScale).dp))
        }
    }
}

@Composable
private fun LauncherDialerDockIcon(
    autostart: Boolean = false,
    iconScale: Float = 1f,
    cornerRadiusDp: Int = FLOATING_CARD_CORNER_RADIUS_DEFAULT,
    isDragMode: Boolean = false,
    borderEnabled: Boolean = true,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val isDark = LauncherThemeState.darkTheme
    val ambilightState = LocalLauncherAmbilightState.current
    val floatingUiEnabled = ambilightState.floatingUiEnabledState.value
    val cornerRadius = cornerRadiusDp.dp
    val cardBg = if (isDark) {
        LauncherColors.CardDarkElevated.copy(alpha = 0.40f)
    } else {
        Color.White.copy(alpha = 0.75f)
    }
    val cardBorder = if (isDark) {
        LauncherColors.TextMuted.copy(alpha = 0.25f)
    } else {
        Color.Black.copy(alpha = 0.15f)
    }
    var cardBounds by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }

    Box(
        modifier = Modifier
            .size((60 * iconScale).dp)
            .onGloballyPositioned { coordinates ->
                cardBounds = coordinates.boundsInWindow()
            }
            .floatingDesktopCardSurface(
                floatingUiEnabled = floatingUiEnabled,
                isDarkTheme = isDark,
                ambilightState = ambilightState,
                cardBoundsProvider = { cardBounds },
                cornerRadius = cornerRadius,
                borderEnabled = borderEnabled,
                classicBackgroundColor = cardBg,
                classicBorderColor = cardBorder,
            )
            .then(
                if (isDragMode) {
                    Modifier.clickableWithSound(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onClick,
                    )
                } else {
                    Modifier.combinedClickableWithSound(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onClick,
                        onLongClick = onLongClick,
                    )
                }
            ),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            painter = painterResource(R.drawable.ic_dialer_call),
            contentDescription = stringResource(R.string.launcher_home_add_dialer),
            modifier = Modifier.size((39 * iconScale).dp),
            contentScale = ContentScale.Fit,
        )
        if (autostart) {
            LauncherAutostartBadge(Modifier.align(Alignment.TopEnd).padding((3 * iconScale).dp))
        }
    }
}

@Composable
private fun LauncherAutostartBadge(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .size(15.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(LauncherColors.AccentCyan),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            Icons.Filled.PlayArrow,
            contentDescription = null,
            tint = LauncherColors.SurfaceDark,
            modifier = Modifier.size(11.dp),
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LauncherSplitDockIcon(
    preset: LauncherSplitPreset,
    leftApp: LaunchableAppEntry?,
    rightApp: LaunchableAppEntry?,
    autostart: Boolean = false,
    iconScale: Float = 1f,
    cornerRadiusDp: Int = FLOATING_CARD_CORNER_RADIUS_DEFAULT,
    isDragMode: Boolean = false,
    borderEnabled: Boolean = true,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val isDark = LauncherThemeState.darkTheme
    val ambilightState = LocalLauncherAmbilightState.current
    val floatingUiEnabled = ambilightState.floatingUiEnabledState.value
    val cornerRadius = cornerRadiusDp.dp
    val cardBg = if (isDark) {
        LauncherColors.CardDarkElevated.copy(alpha = 0.40f)
    } else {
        Color.White.copy(alpha = 0.75f)
    }
    val cardBorder = if (isDark) {
        LauncherColors.TextMuted.copy(alpha = 0.25f)
    } else {
        Color.Black.copy(alpha = 0.15f)
    }
    var cardBounds by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }

    Box(
        modifier = Modifier
            .size((60 * iconScale).dp)
            .onGloballyPositioned { coordinates ->
                cardBounds = coordinates.boundsInWindow()
            }
            .floatingDesktopCardSurface(
                floatingUiEnabled = floatingUiEnabled,
                isDarkTheme = isDark,
                ambilightState = ambilightState,
                cardBoundsProvider = { cardBounds },
                cornerRadius = cornerRadius,
                borderEnabled = borderEnabled,
                classicBackgroundColor = cardBg,
                classicBorderColor = cardBorder,
            )
            .then(
                if (isDragMode) {
                    Modifier.clickableWithSound(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onClick,
                    )
                } else {
                    Modifier.combinedClickableWithSound(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onClick,
                        onLongClick = onLongClick,
                    )
                }
            ),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size((34 * iconScale).dp)
                .align(Alignment.CenterStart)
                .offset(x = (7 * iconScale).dp),
            contentAlignment = Alignment.Center,
        ) {
            LauncherMiniIcon(app = leftApp, fallback = preset.leftPackage.substringAfterLast('.'), iconScale = iconScale)
        }
        Box(
            modifier = Modifier
                .size((34 * iconScale).dp)
                .align(Alignment.CenterEnd)
                .offset(x = (-7 * iconScale).dp),
            contentAlignment = Alignment.Center,
        ) {
            LauncherMiniIcon(app = rightApp, fallback = preset.rightPackage.substringAfterLast('.'), iconScale = iconScale)
        }
        Text(
            text = "‖",
            modifier = Modifier.align(Alignment.Center),
            color = LauncherColors.AccentCyan.copy(alpha = 0.7f),
            fontSize = (14 * iconScale).sp,
        )
        if (autostart) {
            LauncherAutostartBadge(Modifier.align(Alignment.TopEnd).padding((3 * iconScale).dp))
        }
    }
}

@Composable
internal fun LauncherMiniIcon(app: LaunchableAppEntry?, fallback: String, iconScale: Float = 1f) {
    if (app?.icon != null) {
        Image(
            bitmap = app.icon,
            contentDescription = app.label,
            modifier = Modifier.size((28 * iconScale).dp),
            contentScale = ContentScale.Fit,
        )
    } else {
        Text(
            text = (app?.label ?: fallback).take(1).uppercase(),
            color = LauncherColors.AccentCyan,
            fontSize = (12 * iconScale).sp,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
private fun LauncherFadeVisibility(
    visible: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = fadeIn(),
        exit = fadeOut(),
    ) {
        content()
    }
}
