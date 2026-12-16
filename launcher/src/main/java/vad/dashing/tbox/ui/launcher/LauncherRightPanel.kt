package vad.dashing.tbox.ui.launcher

import android.content.Context
import android.graphics.Rect
import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import vad.dashing.tbox.CanDataRepository
import vad.dashing.tbox.CanDataViewModel
import vad.dashing.tbox.R
import vad.dashing.tbox.SettingsViewModel
import vad.dashing.tbox.TboxViewModel
import vad.dashing.tbox.mbcan.UniversalCanRepository
import vad.dashing.tbox.phone.dialPhoneNumberOrRequestPermission
import vad.dashing.tbox.resolveDriveModeDisplayLabel
import vad.dashing.tbox.tbm.TbmAutomationItem
import vad.dashing.tbox.tbm.TbmRepositoryProvider
import vad.dashing.tbox.ui.LaunchableAppEntry
import vad.dashing.tbox.ui.clickableWithSound
import vad.dashing.tbox.ui.combinedClickableWithSound
import vad.dashing.tbox.ui.rememberLaunchableAppEntries
import vad.dashing.tbox.ui.theme.tboxCaption
import vad.dashing.tbox.valueToString

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LauncherRightPanel(
    canViewModel: CanDataViewModel,
    settingsViewModel: SettingsViewModel,
    tboxViewModel: TboxViewModel,
    @Suppress("UNUSED_PARAMETER") onOpenApps: () -> Unit = {},
    configRevision: Int = 0,
    onConfigChanged: () -> Unit = {},
    renderWallpaper: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val odometer by canViewModel.odometer.collectAsStateWithLifecycle()
    val outsideTemp by canViewModel.outsideTemperature.collectAsStateWithLifecycle()
    val insideTemp by canViewModel.insideTemperature.collectAsStateWithLifecycle()
    val distanceToFuelEmpty by canViewModel.distanceToFuelEmpty.collectAsStateWithLifecycle()
    val driveModeRaw by UniversalCanRepository.carSettingsDriveMode.collectAsStateWithLifecycle()
    val driveModeWetRaw by UniversalCanRepository.carSettingsDriveMode6dctWet.collectAsStateWithLifecycle()
    val gearBoxDriveMode by canViewModel.gearBoxDriveMode.collectAsStateWithLifecycle()
    val is6Dct by canViewModel.is6DctGearbox.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        UniversalCanRepository.setSourceSignals(
            "launcher_right_panel",
            setOf(vad.dashing.tbox.mbcan.MbCanSignal.CarSettingsVehicleParams),
        )
    }

    val driveLabel = resolveDriveModeDisplayLabel(
        driveModeRaw = driveModeRaw,
        driveModeWetRaw = driveModeWetRaw,
        gearBoxDriveMode = gearBoxDriveMode,
        is6DCT = is6Dct,
    )
    val iconRevision by settingsViewModel.launcherAppIconRevision.collectAsStateWithLifecycle()
    val rawApps = rememberLaunchableAppEntries(settingsViewModel, iconRevision)
    val priority = remember(context) { LauncherOemAppSort.loadPriorityPackages(context) }
    val homeStoreRevision by LauncherHomeStore.revisionFlow.collectAsStateWithLifecycle()
    val splitPresetsRevision by LauncherSplitPresetStore.revisionFlow.collectAsStateWithLifecycle()
    val homeItems = remember(context, configRevision, homeStoreRevision) {
        LauncherHomeStore.loadItems(context)
    }
    val autostartKey = remember(context, configRevision, homeStoreRevision) {
        LauncherHomeStore.autostartKey(context)
    }
    val splitPresets = remember(context, configRevision, splitPresetsRevision) {
        LauncherSplitPresetStore.loadPresets(context)
    }
    val validSplitIds = remember(splitPresets) { splitPresets.mapTo(mutableSetOf()) { it.id } }
    val activeHomeItems = remember(homeItems, validSplitIds) {
        homeItems.filterNot { it is LauncherHomeItem.Split && it.presetId !in validSplitIds }
    }
    LaunchedEffect(homeItems, validSplitIds) {
        if (homeItems.any { it is LauncherHomeItem.Split && it.presetId !in validSplitIds }) {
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
    val activeTripDistanceKm by tbmRepository.activeTripDistanceKm.collectAsStateWithLifecycle()
    val localTripDistanceKm by canViewModel.localTripDistanceKm.collectAsStateWithLifecycle()
    val displayTripDistanceKm = activeTripDistanceKm ?: localTripDistanceKm
    val fuelLiters by tbmRepository.fuelLiters.collectAsStateWithLifecycle()
    val fuelLevelCalibratedLitersActual by canViewModel.fuelLevelCalibratedLitersActual.collectAsStateWithLifecycle()
    val fuelLevelCalibratedLiters by canViewModel.fuelLevelCalibratedLiters.collectAsStateWithLifecycle()
    val fuelPctFiltered by canViewModel.fuelLevelPercentageFiltered.collectAsStateWithLifecycle()
    val fuelPctRaw by canViewModel.fuelLevelPercentage.collectAsStateWithLifecycle()

    val cruisePresetsRevision by LauncherAppConfigStore.cruisePresetsRevisionFlow.collectAsStateWithLifecycle()
    val tankCapacityLiters = remember(context, cruisePresetsRevision) {
        LauncherAppConfigStore.fuelTankCapacityLiters(context)
    }

    val usedFuelLiters = fuelLiters
        ?: fuelLevelCalibratedLitersActual
        ?: fuelLevelCalibratedLiters
        ?: (fuelPctFiltered ?: fuelPctRaw)?.let { tankCapacityLiters * (it.toFloat() / 100.0f) }

    val freeTankLiters = usedFuelLiters?.let { (tankCapacityLiters - it).coerceIn(0.0f, tankCapacityLiters) }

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
    var isDragMode by remember { mutableStateOf(false) }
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
    val gridColumns = remember(context, gridColumnsRevision) { LauncherAppConfigStore.gridColumns(context) }
    val gridRowsRevision by LauncherAppConfigStore.gridRowsRevisionFlow.collectAsStateWithLifecycle()
    val gridRows = remember(context, gridRowsRevision) { LauncherAppConfigStore.gridRows(context) }
    val gridRowSpacingRevision by LauncherAppConfigStore.gridRowSpacingRevisionFlow.collectAsStateWithLifecycle()
    val gridRowSpacingDp = remember(context, gridRowSpacingRevision) { LauncherAppConfigStore.gridRowSpacingDp(context) }
    val homeIconScaleRevision by LauncherAppConfigStore.homeIconScaleRevisionFlow.collectAsStateWithLifecycle()
    val homeIconScale = remember(context, homeIconScaleRevision) { LauncherAppConfigStore.homeIconScale(context) }

    var wallpaperDialogVisible by rememberSaveable { mutableStateOf(false) }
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

    val anyLocalDialog = addMenuVisible || appPickerVisible || widgetPickerVisible || appWidgetPickerVisible ||
        splitCreateVisible || destinationPickerVisible || destinationDialogVisible || destinationEditSlot >= 0 ||
        phonePickerVisible || phoneCreateDialogVisible || phoneEditPreset != null ||
        vehicleStatusDialogVisible || wallpaperDialogVisible ||
        tbmAutomationPickerVisible || tbmIconPickerVisible ||
        contextMenuItemKey != null || replaceIndex >= 0 || settingsIndex >= 0
    LaunchedEffect(anyLocalDialog) {
        LauncherOverlayElevator.setHoldSource("right_panel_dialog", anyLocalDialog)
    }

    var pickerSlotIndex by remember { mutableIntStateOf(-1) }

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
                LauncherHomeStore.replaceAtSlot(context, replaceIndex, LauncherHomeItem.App(app.packageName, replaceIndex))
            } else {
                LauncherHomeStore.addApp(context, app.packageName, targetSlot = pickerSlotIndex)
            }
            onConfigChanged()
            appPickerVisible = false
            replaceIndex = -1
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
                    LauncherHomeStore.addSplit(context, latestPreset.id, targetSlot = pickerSlotIndex)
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
        onDismiss = {
            destinationDialogVisible = false
            destinationEditSlot = -1
            pickerSlotIndex = -1
        },
        onSave = { iconName, title, url, colorHue ->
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
                    ),
                )
                LauncherHomeStore.addDestinationPreset(
                    context = context,
                    preset = saved,
                    targetSlot = pickerSlotIndex,
                )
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
                LauncherHomeStore.addPhoneContact(
                    context = context,
                    preset = saved,
                    targetSlot = pickerSlotIndex,
                )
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
                LauncherHomeStore.updateTbmAutomation(context, changeIconSlotIndex, iconName, customTitle)
            } else {
                selectedTbmAutomation?.let { auto ->
                    LauncherHomeStore.addTbmAutomation(
                        context = context,
                        automationId = auto.id,
                        automationName = customTitle,
                        iconName = iconName,
                        targetSlot = pickerSlotIndex,
                    )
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
                    Text(stringResource(R.string.action_cancel))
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
                                        LauncherHomeStore.addDestinationPreset(
                                            context = context,
                                            preset = preset,
                                            targetSlot = pickerSlotIndex,
                                        )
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
                                isDragMode = false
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
                    Text(stringResource(R.string.action_cancel))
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
                                        LauncherHomeStore.addPhoneContact(
                                            context = context,
                                            preset = preset,
                                            targetSlot = pickerSlotIndex,
                                        )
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
                                isDragMode = false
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
                    Text(stringResource(R.string.action_cancel))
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
                                isDragMode = false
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
                                CustomWidgetKind.APP_WIDGET -> R.string.widget_builder_kind_app_widget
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
                    Text(stringResource(R.string.action_cancel))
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
    if (settingsItem != null) {
        var currentMode by remember(settingsItem.packageName, settingsIndex) {
            mutableStateOf(LauncherAppConfigStore.appLaunchMode(context, settingsItem.packageName))
        }
        val appLabel = appsByPackage[settingsItem.packageName]?.label
            ?: settingsItem.packageName.substringAfterLast('.')
        LauncherDarkAlertDialog(
            onDismissRequest = { settingsIndex = -1 },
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

                    val modes = listOf(
                        LauncherAppLaunchMode.EMBEDDED to (
                            stringResource(R.string.launcher_icon_menu_mode_embedded) to
                                stringResource(R.string.launcher_icon_menu_mode_embedded_desc)
                        ),
                        LauncherAppLaunchMode.FULL_WIDTH to (
                            stringResource(R.string.launcher_icon_menu_mode_full_width) to
                                stringResource(R.string.launcher_icon_menu_mode_full_width_desc)
                        ),
                        LauncherAppLaunchMode.FULLSCREEN to (
                            stringResource(R.string.launcher_icon_menu_mode_fullscreen) to
                                stringResource(R.string.launcher_icon_menu_mode_fullscreen_desc)
                        ),
                    )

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
                                .clickable {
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

                    if (LauncherVirtualDisplayManager.isOneAppPerDisplayEnabled(context)) {
                        val globalDpiRevision by LauncherAppConfigStore.experimentalVirtualDisplayDpiRevisionFlow
                            .collectAsStateWithLifecycle()
                        val appDpiRevision by LauncherAppConfigStore.experimentalVirtualDisplayAppDpiRevisionFlow
                            .collectAsStateWithLifecycle()
                        val dpiOptions = EXPERIMENTAL_VIRTUAL_DISPLAY_DPIS
                        val densityDpi = remember(
                            context,
                            settingsItem.packageName,
                            globalDpiRevision,
                            appDpiRevision,
                        ) {
                            LauncherAppConfigStore.experimentalVirtualDisplayDpi(
                                context,
                                settingsItem.packageName,
                            )
                        }
                        var dpiPosition by remember(
                            settingsItem.packageName,
                            settingsIndex,
                            globalDpiRevision,
                            appDpiRevision,
                        ) {
                            mutableFloatStateOf(dpiOptions.indexOf(densityDpi).coerceAtLeast(0).toFloat())
                        }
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
                                LauncherAppConfigStore.setExperimentalVirtualDisplayDpi(
                                    context,
                                    settingsItem.packageName,
                                    dpiOptions[index],
                                )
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
                            text = stringResource(R.string.launcher_icon_menu_virtual_display_dpi_desc),
                            color = LauncherColors.TextMuted,
                            fontSize = 11.sp,
                        )
                    }

                    Text(
                        text = stringResource(R.string.launcher_icon_menu_change_app),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable {
                                replaceIndex = settingsIndex
                                settingsIndex = -1
                            }
                            .padding(vertical = 8.dp, horizontal = 4.dp),
                        color = LauncherColors.AccentCyan,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { settingsIndex = -1 }) {
                    Text(stringResource(R.string.action_close))
                }
            },
        )
    }

    if (vehicleStatusDialogVisible) {
        LauncherVehicleStatusDialog(
            onDismissRequest = { LauncherVehicleStatusDialogState.hide() },
        )
    }

    LauncherWallpaperDialog(
        visible = wallpaperDialogVisible,
        onDismissRequest = { wallpaperDialogVisible = false },
    )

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
        val hideDesktopContentForFloatingVd = floatingUiEnabled && vdUiState.hasAnyVisible

        Column(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    alpha = if (hideDesktopContentForFloatingVd) 0f else 1f
                }
                .padding(
                    start = 10.dp,
                    end = if (floatingUiEnabled) FLOATING_CARD_OUTER_MARGIN else 10.dp,
                    top = if (floatingUiEnabled) FLOATING_CARD_OUTER_MARGIN else 10.dp,
                    bottom = 10.dp,
                ),
        ) {
            if (isDragMode) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(68.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(LauncherColors.CardDarkElevated.copy(alpha = 0.90f))
                        .border(1.dp, LauncherColors.AccentCyan.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // Wallpaper and Done Buttons on the left
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TextButton(
                            onClick = { wallpaperDialogVisible = true },
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(LauncherColors.AccentCyan.copy(alpha = 0.15f))
                                .border(1.dp, LauncherColors.AccentCyan.copy(alpha = 0.50f), RoundedCornerShape(8.dp)),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.launcher_wallpaper_button),
                                color = LauncherColors.AccentCyan,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }

                        TextButton(
                            onClick = { isDragMode = false },
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(LauncherColors.AccentCyan.copy(alpha = 0.15f))
                                .border(1.dp, LauncherColors.AccentCyan.copy(alpha = 0.50f), RoundedCornerShape(8.dp)),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.launcher_app_drawer_done),
                                color = LauncherColors.AccentCyan,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }

                    // Column X Slider
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(bottom = 2.dp),
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stringResource(R.string.launcher_grid_columns_label),
                                style = MaterialTheme.typography.tboxCaption,
                                color = LauncherColors.TextSecondary,
                                fontSize = 10.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = gridColumns.toString(),
                                color = LauncherColors.AccentCyan,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        Slider(
                            value = gridColumns.toFloat(),
                            onValueChange = { next ->
                                LauncherAppConfigStore.setGridColumns(context, next.roundToInt())
                                onConfigChanged()
                            },
                            valueRange = GRID_COLUMNS_MIN.toFloat()..GRID_COLUMNS_MAX.toFloat(),
                            steps = GRID_COLUMNS_MAX - GRID_COLUMNS_MIN - 1,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(22.dp),
                            colors = SliderDefaults.colors(
                                thumbColor = LauncherColors.AccentCyan,
                                activeTrackColor = LauncherColors.AccentCyan,
                                inactiveTrackColor = LauncherColors.TextMuted.copy(alpha = 0.4f),
                            ),
                        )
                    }

                    // Row Y Slider
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(bottom = 2.dp),
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stringResource(R.string.launcher_grid_rows_label),
                                style = MaterialTheme.typography.tboxCaption,
                                color = LauncherColors.TextSecondary,
                                fontSize = 10.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = gridRows.toString(),
                                color = LauncherColors.AccentCyan,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        Slider(
                            value = gridRows.toFloat(),
                            onValueChange = { next ->
                                LauncherAppConfigStore.setGridRows(context, next.roundToInt())
                                onConfigChanged()
                            },
                            valueRange = GRID_ROWS_MIN.toFloat()..GRID_ROWS_MAX.toFloat(),
                            steps = GRID_ROWS_MAX - GRID_ROWS_MIN - 1,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(22.dp),
                            colors = SliderDefaults.colors(
                                thumbColor = LauncherColors.AccentCyan,
                                activeTrackColor = LauncherColors.AccentCyan,
                                inactiveTrackColor = LauncherColors.TextMuted.copy(alpha = 0.4f),
                            ),
                        )
                    }

                    // Row Spacing Slider
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(bottom = 2.dp),
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stringResource(R.string.launcher_grid_row_spacing_label),
                                style = MaterialTheme.typography.tboxCaption,
                                color = LauncherColors.TextSecondary,
                                fontSize = 10.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "${gridRowSpacingDp}dp",
                                color = LauncherColors.AccentCyan,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        Slider(
                            value = gridRowSpacingDp.toFloat(),
                            onValueChange = { next ->
                                LauncherAppConfigStore.setGridRowSpacingDp(context, next.roundToInt())
                                onConfigChanged()
                            },
                            valueRange = GRID_ROW_SPACING_MIN.toFloat()..GRID_ROW_SPACING_MAX.toFloat(),
                            steps = GRID_ROW_SPACING_MAX - GRID_ROW_SPACING_MIN - 1,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(22.dp),
                            colors = SliderDefaults.colors(
                                thumbColor = LauncherColors.AccentCyan,
                                activeTrackColor = LauncherColors.AccentCyan,
                                inactiveTrackColor = LauncherColors.TextMuted.copy(alpha = 0.4f),
                            ),
                        )
                    }

                    // Icon Scale Slider
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(bottom = 2.dp),
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stringResource(R.string.launcher_grid_scale_label),
                                style = MaterialTheme.typography.tboxCaption,
                                color = LauncherColors.TextSecondary,
                                fontSize = 10.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "${(homeIconScale * 100).roundToInt()}%",
                                color = LauncherColors.AccentCyan,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        Slider(
                            value = homeIconScale,
                            onValueChange = { next ->
                                LauncherAppConfigStore.setHomeIconScale(context, next)
                                onConfigChanged()
                            },
                            valueRange = HOME_ICON_SCALE_MIN..HOME_ICON_SCALE_MAX,
                            steps = 23,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(22.dp),
                            colors = SliderDefaults.colors(
                                thumbColor = LauncherColors.AccentCyan,
                                activeTrackColor = LauncherColors.AccentCyan,
                                inactiveTrackColor = LauncherColors.TextMuted.copy(alpha = 0.4f),
                            ),
                        )
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    LauncherVehicleStatusSquareCard(
                        onClick = { LauncherVehicleStatusDialogState.show(context) },
                        borderEnabled = desktopCardBorderEnabled,
                    )
                    LauncherOdometerMetricCard(
                        odometerValue = odometer?.let { "${valueToString(it, 0)} ${stringResource(R.string.unit_km)}" } ?: "—",
                        tripValue = displayTripDistanceKm?.let { "${valueToString(it, 1)} ${stringResource(R.string.unit_km)}" } ?: "—",
                        modifier = Modifier.weight(1f),
                        borderEnabled = desktopCardBorderEnabled,
                    )
                    LauncherRangeMetricCard(
                        rangeValue = distanceToFuelEmpty?.let { "${valueToString(it, 0)} ${stringResource(R.string.unit_km)}" } ?: "—",
                        freeTankValue = freeTankLiters?.let { "${valueToString(it, 1)} ${stringResource(R.string.unit_liter)}" } ?: "—",
                        modifier = Modifier.weight(1f),
                        borderEnabled = desktopCardBorderEnabled,
                    )
                    LauncherTempMetricCard(
                        cabinTemp = insideTemp?.let { "${valueToString(it, 1)}°" } ?: "—",
                        outsideTemp = outsideTemp?.let { "${valueToString(it, 1)}°" } ?: "—",
                        modifier = Modifier.weight(1f),
                        borderEnabled = desktopCardBorderEnabled,
                    )
                    LauncherVehicleSettingsButtonsCard(
                        modifier = Modifier.weight(1f),
                        borderEnabled = desktopCardBorderEnabled,
                    )
                }
            }

            Spacer(modifier = Modifier.height(if (floatingUiEnabled) 2.dp else 10.dp))

            val hasShortcuts = activeHomeItems.isNotEmpty()
            val density = LocalDensity.current
            val topPadDp = if (floatingUiEnabled) 12.dp else 4.dp
            val bottomPadDp = if (floatingUiEnabled) 6.dp else 4.dp
            val horizPadDp = 2.dp
            val colGapDp = 4.dp
            val rowGapDp = gridRowSpacingDp.dp
            val cellHeightDp = (60f * homeIconScale).dp

            val totalRows = remember(activeHomeItems, gridColumns, gridRows) {
                val maxOccupiedRow = activeHomeItems.maxOfOrNull { homeItemRow(it, gridColumns) + homeItemSpanY(it) } ?: 0
                maxOf(gridRows, maxOccupiedRow).coerceAtLeast(1)
            }
            val canvasHeightDp = topPadDp + cellHeightDp * totalRows +
                rowGapDp * (totalRows - 1).coerceAtLeast(0) + bottomPadDp

            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .onGloballyPositioned { coordinates ->
                        val rect = coordinates.boundsInWindow()
                        LauncherEmbeddedBoundsState.dockGridTopPx = rect.top.toInt()
                    },
            ) {
                val viewportMinHeightDp = maxHeight
                val horizPadPx = with(density) { horizPadDp.toPx() }
                val topPadPx = with(density) { topPadDp.toPx() }
                val colGapPx = with(density) { colGapDp.toPx() }
                val rowGapPx = with(density) { rowGapDp.toPx() }
                val cellHeightPx = with(density) { cellHeightDp.toPx() }.coerceAtLeast(1f)
                val maxWidthPx = with(density) { maxWidth.toPx() }
                val cellWidthPx = ((maxWidthPx - horizPadPx * 2f - colGapPx * (gridColumns - 1)) / gridColumns)
                    .coerceAtLeast(1f)

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState()),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(maxOf(canvasHeightDp, viewportMinHeightDp))
                            .combinedClickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = { if (isDragMode) selectedItemKey = null },
                                onLongClick = { isDragMode = true },
                            ),
                    ) {
                        if (isDragMode) {
                            val occupiedCells = remember(activeHomeItems, gridColumns) {
                                activeHomeItems.flatMap { homeItemOccupiedCells2D(it, gridColumns) }.toSet()
                            }
                            for (r in 0 until totalRows) {
                                for (c in 0 until gridColumns) {
                                    val cellXPx = horizPadPx + c * (cellWidthPx + colGapPx)
                                    val cellYPx = topPadPx + r * (cellHeightPx + rowGapPx)
                                    val isOccupied = (c to r) in occupiedCells
                                    Box(
                                        modifier = Modifier
                                            .offset { IntOffset(cellXPx.roundToInt(), cellYPx.roundToInt()) }
                                            .size(
                                                width = with(density) { cellWidthPx.toDp() },
                                                height = cellHeightDp,
                                            )
                                            .border(
                                                width = 0.8.dp,
                                                color = if (isOccupied) Color.Transparent else Color.White.copy(alpha = 0.14f),
                                                shape = RoundedCornerShape(12.dp),
                                            )
                                            .then(
                                                if (!isOccupied) {
                                                    Modifier.clickableWithSound {
                                                        LauncherOverlayElevator.bringLauncherToFront(context)
                                                        pickerSlotIndex = r * gridColumns + c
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
                                                modifier = Modifier.size((22 * homeIconScale).dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        activeHomeItems.forEach { item ->
                            androidx.compose.runtime.key(item.key) {
                                val col = homeItemCol(item, gridColumns)
                                val row = homeItemRow(item, gridColumns)
                                val sx = homeItemSpanX(item, gridColumns)
                                val sy = homeItemSpanY(item)
                                val baseXPx = horizPadPx + col * (cellWidthPx + colGapPx)
                                val baseYPx = topPadPx + row * (cellHeightPx + rowGapPx)
                                val baseWPx = sx * cellWidthPx + (sx - 1) * colGapPx
                                val baseHPx = sy * cellHeightPx + (sy - 1) * rowGapPx

                                val customSpec = if (item is LauncherHomeItem.CustomWidget) {
                                    customWidgetsById[item.widgetId]
                                } else {
                                    null
                                }

                                LauncherDesktopGridItemView(
                                    item = item,
                                    col = col,
                                    row = row,
                                    spanX = sx,
                                    spanY = sy,
                                    baseXPx = baseXPx,
                                    baseYPx = baseYPx,
                                    baseWPx = baseWPx,
                                    baseHPx = baseHPx,
                                    horizPadPx = horizPadPx,
                                    topPadPx = topPadPx,
                                    cellWidthPx = cellWidthPx,
                                    cellHeightPx = cellHeightPx,
                                    colGapPx = colGapPx,
                                    rowGapPx = rowGapPx,
                                    gridColumns = gridColumns,
                                    homeItems = activeHomeItems,
                                    autostartKey = autostartKey,
                                    appsByPackage = appsByPackage,
                                    splitPresets = splitPresets,
                                    destinationPresetsById = destinationPresetsById,
                                    phonePresetsById = phonePresetsById,
                                    visibleApps = visibleApps,
                                    customSpec = customSpec,
                                    canViewModel = canViewModel,
                                    isDragMode = isDragMode,
                                    isSelected = selectedItemKey == item.key,
                                    iconScale = homeIconScale,
                                    borderEnabled = desktopCardBorderEnabled,
                                    context = context,
                                    onEnableDragMode = {
                                        isDragMode = true
                                        selectedItemKey = item.key
                                    },
                                    onSelect = { selectedItemKey = item.key },
                                    onOpenContextMenu = {
                                        selectedItemKey = item.key
                                        contextMenuItemKey = item.key
                                    },
                                    onMoveItem2D = { targetCol, targetRow ->
                                        LauncherHomeStore.moveItem2D(context, item, targetCol, targetRow)
                                        onConfigChanged()
                                    },
                                    onResizeItem2D = { nextSpanX, nextSpanY ->
                                        LauncherHomeStore.resizeItem2D(context, item, nextSpanX, nextSpanY)
                                        onConfigChanged()
                                    },
                                    onRemoveItem = {
                                        LauncherHomeStore.removeItem(context, item)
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
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .onGloballyPositioned { coordinates ->
                    val rect = coordinates.boundsInWindow()
                    LauncherEmbeddedBoundsState.rightFooterBottomPx = rect.bottom.toInt()
                },
        )

        // Round Theme Toggle Button in the bottom-left corner
        val themeOffsetRevision by LauncherAppConfigStore.themeButtonOffsetRevisionFlow.collectAsStateWithLifecycle()
        var themeOffsetX by remember(context, themeOffsetRevision) {
            mutableFloatStateOf(LauncherAppConfigStore.themeButtonOffsetX(context))
        }
        var themeOffsetY by remember(context, themeOffsetRevision) {
            mutableFloatStateOf(LauncherAppConfigStore.themeButtonOffsetY(context))
        }

        if (LauncherThemeState.themeButtonVisible) {
            val isDark = LauncherThemeState.darkTheme
            val latestIsDark by rememberUpdatedState(isDark)
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .zIndex(500f)
                    .graphicsLayer {
                        alpha = if (hideDesktopContentForFloatingVd) 0f else 1f
                    }
                    .offset { IntOffset(themeOffsetX.roundToInt(), themeOffsetY.roundToInt()) }
                    .padding(start = 12.dp, bottom = 12.dp)
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(
                        if (isDark) LauncherColors.CardDarkElevated.copy(alpha = 0.90f)
                        else Color.White.copy(alpha = 0.90f)
                    )
                    .border(
                        width = if (isDragMode) 1.5.dp else 1.dp,
                        color = when {
                            isDragMode -> LauncherColors.AccentCyan
                            isDark -> LauncherColors.AccentCyan.copy(alpha = 0.50f)
                            else -> Color.Black.copy(alpha = 0.20f)
                        },
                        shape = CircleShape,
                    )
                    .pointerInput(isDragMode) {
                        if (isDragMode) {
                            detectDragGestures(
                                onDrag = { change, dragAmount ->
                                    change.consume()
                                    themeOffsetX += dragAmount.x
                                    themeOffsetY += dragAmount.y
                                },
                                onDragEnd = {
                                    LauncherAppConfigStore.setThemeButtonOffset(context, themeOffsetX, themeOffsetY)
                                },
                            )
                        } else {
                            detectTapGestures(
                                onTap = { LauncherThemeState.setDarkTheme(context, !latestIsDark) },
                                onLongPress = { isDragMode = true },
                            )
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    painter = painterResource(
                        if (isDark) R.drawable.ic_theme_sun else R.drawable.ic_theme_moon
                    ),
                    contentDescription = if (isDark) "Переключить на светлую тему" else "Переключить на тёмную тему",
                    modifier = Modifier.size(22.dp),
                    colorFilter = ColorFilter.tint(
                        if (isDark) Color(0xFFF59E0B) else Color(0xFF475569)
                    ),
                )
            }
        }

        if (contextMenuItemKey != null) {
            val item = homeItems.firstOrNull { it.key == contextMenuItemKey }
            val appLang = LocalConfiguration.current.locales[0]?.language ?: "en"
            val copySuffix = if (appLang == "ru") " (копия)" else " (copy)"
            LauncherDarkAlertDialog(
                onDismissRequest = { contextMenuItemKey = null },
                title = { Text(stringResource(R.string.launcher_icon_menu_title), color = LauncherColors.TextPrimary) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (item is LauncherHomeItem.App) {
                            Text(
                                text = stringResource(R.string.launcher_icon_menu_configure),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        settingsIndex = item.slotIndex
                                        contextMenuItemKey = null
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
                                        contextMenuItemKey = null
                                        splitEditPreset = splitPresets.firstOrNull { it.id == item.presetId }
                                        splitCreateVisible = true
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
                                        destinationEditSlot = item.slotIndex
                                        contextMenuItemKey = null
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
                                        phoneEditPreset = phonePresetsById[item.presetId]
                                            ?: LauncherPhonePreset(
                                                id = item.presetId,
                                                name = item.name,
                                                number = item.number,
                                                showNumber = item.showNumber,
                                                iconName = item.iconName,
                                                colorHue = item.colorHue,
                                            )
                                        contextMenuItemKey = null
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
                                        changeIconSlotIndex = item.slotIndex
                                        contextMenuItemKey = null
                                        tbmIconPickerVisible = true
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
                                Text(
                                    text = stringResource(R.string.home_widget_edit_builder),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            contextMenuItemKey = null
                                            isDragMode = false
                                            openWidgetBuilderSettings(context, item.widgetId)
                                        }
                                        .padding(12.dp),
                                    color = LauncherColors.AccentCyan,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                if (spec.kind != CustomWidgetKind.APP_WIDGET) {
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
                                                    LauncherHomeStore.addCustomWidget(
                                                        context = context,
                                                        widgetId = copy.id,
                                                        spanX = item.spanX,
                                                        spanY = item.spanY,
                                                    )
                                                    onConfigChanged()
                                                }
                                                contextMenuItemKey = null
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
                                        isDragMode = true
                                        selectedItemKey = item.key
                                        contextMenuItemKey = null
                                    }
                                    .padding(12.dp),
                                color = LauncherColors.TextPrimary,
                            )
                            if (item !is LauncherHomeItem.CustomWidget) {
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
                                            contextMenuItemKey = null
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
                                        LauncherHomeStore.removeItem(context, item)
                                        onConfigChanged()
                                        contextMenuItemKey = null
                                    }
                                    .padding(12.dp),
                                color = LauncherColors.WarningRed,
                            )
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { contextMenuItemKey = null }) {
                        Text(stringResource(R.string.action_cancel), color = LauncherColors.TextSecondary)
                    }
                },
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LauncherDesktopGridItemView(
    item: LauncherHomeItem,
    col: Int,
    row: Int,
    spanX: Int,
    spanY: Int,
    baseXPx: Float,
    baseYPx: Float,
    baseWPx: Float,
    baseHPx: Float,
    horizPadPx: Float,
    topPadPx: Float,
    cellWidthPx: Float,
    cellHeightPx: Float,
    colGapPx: Float,
    rowGapPx: Float,
    gridColumns: Int,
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
    var resizeDragX by remember { mutableFloatStateOf(0f) }
    var resizeDragY by remember { mutableFloatStateOf(0f) }

    val latestOnSelect by rememberUpdatedState(onSelect)
    val latestOnMoveItem2D by rememberUpdatedState(onMoveItem2D)
    val latestOnRemoveItem by rememberUpdatedState(onRemoveItem)

    fun resolveMoveTarget(offsetX: Float, offsetY: Float): Triple<Int, Int, Boolean> {
        val colShift = (offsetX / (cellWidthPx + colGapPx)).roundToInt()
        val rowShift = (offsetY / (cellHeightPx + rowGapPx)).roundToInt()
        val rawTargetRow = row + rowShift
        val draggedAboveGrid = rawTargetRow < 0 && offsetY < -cellHeightPx * (row + 0.6f)
        val clampedCol = (col + colShift).coerceIn(0, (gridColumns - spanX).coerceAtLeast(0))
        val clampedRow = rawTargetRow.coerceAtLeast(0)
        return Triple(clampedCol, clampedRow, draggedAboveGrid)
    }

    val (targetCol, targetRow, rawDraggedAboveGrid) = resolveMoveTarget(moveOffsetX, moveOffsetY)
    val isDraggedAboveGrid = isDraggingMove && rawDraggedAboveGrid
    val canDropMove = !isDraggedAboveGrid && canMoveHomeItem2D(homeItems, item, targetCol, targetRow, gridColumns)

    val maxSpanX = (gridColumns - col).coerceAtLeast(1)
    val maxSpanY = 12
    val snappedSpanX = (((baseWPx + resizeDragX + colGapPx) / (cellWidthPx + colGapPx)).roundToInt())
        .coerceIn(1, maxSpanX)
    val snappedSpanY = (((baseHPx + resizeDragY + rowGapPx) / (cellHeightPx + rowGapPx)).roundToInt())
        .coerceIn(1, maxSpanY)
    val canCommitResize = canPlaceHomeItem2D(
        col = col,
        row = row,
        spanX = snappedSpanX,
        spanY = snappedSpanY,
        gridColumns = gridColumns,
        items = homeItems,
        excluded = setOf(item),
    )

    val baseWDp = with(density) { baseWPx.toDp() }
    val baseHDp = with(density) { baseHPx.toDp() }
    val isCustomWidget = item is LauncherHomeItem.CustomWidget

    // 1) Snap-to-grid move target ghost
    if (isDraggingMove) {
        val ghostXPx = if (isDraggedAboveGrid) baseXPx else horizPadPx + targetCol * (cellWidthPx + colGapPx)
        val ghostYPx = if (isDraggedAboveGrid) baseYPx else topPadPx + targetRow * (cellHeightPx + rowGapPx)
        val ghostColor = if (canDropMove) LauncherColors.AccentCyan else LauncherColors.WarningRed
        Box(
            modifier = Modifier
                .offset { IntOffset(ghostXPx.roundToInt(), ghostYPx.roundToInt()) }
                .size(baseWDp, baseHDp)
                .zIndex(900f)
                .border(2.dp, ghostColor, RoundedCornerShape(14.dp))
                .background(ghostColor.copy(alpha = 0.22f), RoundedCornerShape(14.dp)),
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
    if (isResizing && isCustomWidget) {
        val ghostWPx = snappedSpanX * cellWidthPx + (snappedSpanX - 1) * colGapPx
        val ghostHPx = snappedSpanY * cellHeightPx + (snappedSpanY - 1) * rowGapPx
        val ghostWDp = with(density) { ghostWPx.toDp() }
        val ghostHDp = with(density) { ghostHPx.toDp() }
        val ghostColor = if (canCommitResize) LauncherColors.AccentCyan else LauncherColors.WarningRed
        val ghostShape = RoundedCornerShape((customSpec?.cornerRadiusDp ?: 16).dp)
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
                        width = if (isSelected && isCustomWidget) 1.5.dp else 0.8.dp,
                        color = if (isCustomWidget) {
                            LauncherColors.AccentCyan.copy(alpha = if (isSelected) 0.95f else 0.55f)
                        } else {
                            LauncherColors.AccentCyan.copy(alpha = 0.45f)
                        },
                        shape = RoundedCornerShape(if (isCustomWidget) (customSpec?.cornerRadiusDp ?: 16).dp else 12.dp),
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
                    scaleX = if (isCustomWidget) 1.04f else 1.14f
                    scaleY = if (isCustomWidget) 1.04f else 1.14f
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
                        iconScale = iconScale,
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
                            .clip(RoundedCornerShape(12.dp))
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
                        iconScale = iconScale,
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
                    iconScale = iconScale,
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
                    )
                } else {
                    item
                }
                LauncherDestinationDockIcon(
                    item = resolvedItem,
                    autostart = item.key == autostartKey,
                    iconScale = iconScale,
                    isDragMode = isDragMode,
                    borderEnabled = borderEnabled,
                    onClick = {
                        if (!isDragMode) {
                            launchDestinationShortcut(context, resolvedItem.url)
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
                    iconScale = iconScale,
                    isDragMode = isDragMode,
                    borderEnabled = borderEnabled,
                    onClick = {
                        if (!isDragMode) {
                            dialPhoneNumberOrRequestPermission(context, resolvedNumber)
                        } else {
                            onOpenContextMenu()
                        }
                    },
                    onLongClick = onEnableDragMode,
                    modifier = Modifier.fillMaxWidth(),
                )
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
                            isDragOrEditMode = isDragMode,
                            borderEnabled = borderEnabled,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(RoundedCornerShape(14.dp))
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
        if (isDragMode && isCustomWidget) {
            // Right edge handle -> width (spanX)
            Box(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .size(width = 18.dp, height = 36.dp)
                    .pointerInput(item.key, col, spanX, spanY, cellWidthPx, colGapPx, gridColumns) {
                        detectDragGestures(
                            onDragStart = {
                                onSelect()
                                isResizing = true
                                resizeDragX = 0f
                                resizeDragY = 0f
                            },
                            onDrag = { change, dragAmount ->
                                change.consume()
                                resizeDragX += dragAmount.x
                            },
                            onDragEnd = {
                                val nextX = (((baseWPx + resizeDragX + colGapPx) / (cellWidthPx + colGapPx)).roundToInt())
                                    .coerceIn(1, maxSpanX)
                                val ok = canPlaceHomeItem2D(
                                    col = col,
                                    row = row,
                                    spanX = nextX,
                                    spanY = spanY,
                                    gridColumns = gridColumns,
                                    items = homeItems,
                                    excluded = setOf(item),
                                )
                                isResizing = false
                                resizeDragX = 0f
                                resizeDragY = 0f
                                if (ok && nextX != spanX) {
                                    onResizeItem2D(nextX, spanY)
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

            // Bottom edge handle -> height (spanY)
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .size(width = 36.dp, height = 18.dp)
                    .pointerInput(item.key, row, spanX, spanY, cellHeightPx, rowGapPx) {
                        detectDragGestures(
                            onDragStart = {
                                onSelect()
                                isResizing = true
                                resizeDragX = 0f
                                resizeDragY = 0f
                            },
                            onDrag = { change, dragAmount ->
                                change.consume()
                                resizeDragY += dragAmount.y
                            },
                            onDragEnd = {
                                val nextY = (((baseHPx + resizeDragY + rowGapPx) / (cellHeightPx + rowGapPx)).roundToInt())
                                    .coerceIn(1, maxSpanY)
                                val ok = canPlaceHomeItem2D(
                                    col = col,
                                    row = row,
                                    spanX = spanX,
                                    spanY = nextY,
                                    gridColumns = gridColumns,
                                    items = homeItems,
                                    excluded = setOf(item),
                                )
                                isResizing = false
                                resizeDragX = 0f
                                resizeDragY = 0f
                                if (ok && nextY != spanY) {
                                    onResizeItem2D(spanX, nextY)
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

            // Bottom-right corner handle -> both spanX & spanY
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .size(26.dp)
                    .pointerInput(item.key, col, row, spanX, spanY, cellWidthPx, cellHeightPx, colGapPx, rowGapPx, gridColumns) {
                        detectDragGestures(
                            onDragStart = {
                                onSelect()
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
                                val nextX = (((baseWPx + resizeDragX + colGapPx) / (cellWidthPx + colGapPx)).roundToInt())
                                    .coerceIn(1, maxSpanX)
                                val nextY = (((baseHPx + resizeDragY + rowGapPx) / (cellHeightPx + rowGapPx)).roundToInt())
                                    .coerceIn(1, maxSpanY)
                                val ok = canPlaceHomeItem2D(
                                    col = col,
                                    row = row,
                                    spanX = nextX,
                                    spanY = nextY,
                                    gridColumns = gridColumns,
                                    items = homeItems,
                                    excluded = setOf(item),
                                )
                                isResizing = false
                                resizeDragX = 0f
                                resizeDragY = 0f
                                if (ok && (nextX != spanX || nextY != spanY)) {
                                    onResizeItem2D(nextX, nextY)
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

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LauncherDestinationDockIcon(
    item: LauncherHomeItem.Destination,
    autostart: Boolean = false,
    iconScale: Float = 1f,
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
    val cornerRadius = (16 * iconScale).dp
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
    val cornerRadius = (16 * iconScale).dp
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
    isDragMode: Boolean = false,
    borderEnabled: Boolean = true,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val isDark = LauncherThemeState.darkTheme
    val ambilightState = LocalLauncherAmbilightState.current
    val floatingUiEnabled = ambilightState.floatingUiEnabledState.value
    val cornerRadius = (16 * iconScale).dp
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
private fun LauncherAppDockIcon(
    app: LaunchableAppEntry,
    autostart: Boolean = false,
    iconScale: Float = 1f,
    isDragMode: Boolean = false,
    borderEnabled: Boolean = true,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val isDark = LauncherThemeState.darkTheme
    val ambilightState = LocalLauncherAmbilightState.current
    val floatingUiEnabled = ambilightState.floatingUiEnabledState.value
    val cornerRadius = (16 * iconScale).dp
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
    isDragMode: Boolean = false,
    borderEnabled: Boolean = true,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val isDark = LauncherThemeState.darkTheme
    val ambilightState = LocalLauncherAmbilightState.current
    val floatingUiEnabled = ambilightState.floatingUiEnabledState.value
    val cornerRadius = (16 * iconScale).dp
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
private fun LauncherOdometerMetricCard(
    odometerValue: String,
    tripValue: String,
    modifier: Modifier = Modifier,
    borderEnabled: Boolean = true,
    onResetTrip: () -> Unit = { CanDataRepository.resetLocalTripDistance() },
) {
    val isDark = LauncherThemeState.darkTheme
    val ambilightState = LocalLauncherAmbilightState.current
    val floatingUiEnabled = ambilightState.floatingUiEnabledState.value
    val cardBg = resolveRightPanelTopWidgetBgColor(
        floatingUiEnabled = false,
        isDarkTheme = isDark,
        surfaceAlpha = ambilightState.floatingSurfaceAlphaState.floatValue,
    )
    val cardBorder = if (isDark) {
        LauncherColors.TextMuted.copy(alpha = 0.25f)
    } else {
        Color.Black.copy(alpha = 0.15f)
    }
    val labelColor = LauncherColors.LeftTextSecondary
    val valueColor = LauncherColors.LeftTextPrimary
    var cardBounds by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }

    Row(
        modifier = modifier
            .height(60.dp)
            .onGloballyPositioned { coordinates ->
                cardBounds = coordinates.boundsInWindow()
            }
            .floatingDesktopCardSurface(
                floatingUiEnabled = floatingUiEnabled,
                isDarkTheme = isDark,
                ambilightState = ambilightState,
                cardBoundsProvider = { cardBounds },
                cornerRadius = 16.dp,
                borderEnabled = borderEnabled,
                classicBackgroundColor = cardBg,
                classicBorderColor = cardBorder,
            )
            .pointerInput(Unit) {
                detectTapGestures(
                    onDoubleTap = {
                        onResetTrip()
                    }
                )
            }
            .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.Start,
        ) {
            Text(
                text = stringResource(R.string.launcher_metric_total_distance),
                style = MaterialTheme.typography.tboxCaption,
                color = labelColor,
                fontSize = 10.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = odometerValue,
                color = valueColor,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.End,
        ) {
            Text(
                text = stringResource(R.string.launcher_metric_trip_distance),
                style = MaterialTheme.typography.tboxCaption,
                color = labelColor,
                fontSize = 10.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.End,
            )
            Text(
                text = tripValue,
                color = valueColor,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.End,
            )
        }
    }
}

@Composable
private fun LauncherRangeMetricCard(
    rangeValue: String,
    freeTankValue: String,
    modifier: Modifier = Modifier,
    borderEnabled: Boolean = true,
) {
    val isDark = LauncherThemeState.darkTheme
    val ambilightState = LocalLauncherAmbilightState.current
    val floatingUiEnabled = ambilightState.floatingUiEnabledState.value
    val cardBg = resolveRightPanelTopWidgetBgColor(
        floatingUiEnabled = false,
        isDarkTheme = isDark,
        surfaceAlpha = ambilightState.floatingSurfaceAlphaState.floatValue,
    )
    val cardBorder = if (isDark) {
        LauncherColors.TextMuted.copy(alpha = 0.25f)
    } else {
        Color.Black.copy(alpha = 0.15f)
    }
    val labelColor = LauncherColors.LeftTextSecondary
    val valueColor = LauncherColors.LeftTextPrimary
    var cardBounds by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }

    Row(
        modifier = modifier
            .height(60.dp)
            .onGloballyPositioned { coordinates ->
                cardBounds = coordinates.boundsInWindow()
            }
            .floatingDesktopCardSurface(
                floatingUiEnabled = floatingUiEnabled,
                isDarkTheme = isDark,
                ambilightState = ambilightState,
                cardBoundsProvider = { cardBounds },
                cornerRadius = 16.dp,
                borderEnabled = borderEnabled,
                classicBackgroundColor = cardBg,
                classicBorderColor = cardBorder,
            )
            .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.Start,
        ) {
            Text(
                text = stringResource(R.string.launcher_metric_range),
                style = MaterialTheme.typography.tboxCaption,
                color = labelColor,
                fontSize = 10.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = rangeValue,
                color = valueColor,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.End,
        ) {
            Text(
                text = stringResource(R.string.launcher_metric_free_tank),
                style = MaterialTheme.typography.tboxCaption,
                color = labelColor,
                fontSize = 10.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.End,
            )
            Text(
                text = freeTankValue,
                color = valueColor,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.End,
            )
        }
    }
}

@Composable
private fun LauncherTempMetricCard(
    cabinTemp: String,
    outsideTemp: String,
    modifier: Modifier = Modifier,
    borderEnabled: Boolean = true,
) {
    val isDark = LauncherThemeState.darkTheme
    val ambilightState = LocalLauncherAmbilightState.current
    val floatingUiEnabled = ambilightState.floatingUiEnabledState.value
    val cardBg = resolveRightPanelTopWidgetBgColor(
        floatingUiEnabled = false,
        isDarkTheme = isDark,
        surfaceAlpha = ambilightState.floatingSurfaceAlphaState.floatValue,
    )
    val cardBorder = if (isDark) {
        LauncherColors.TextMuted.copy(alpha = 0.25f)
    } else {
        Color.Black.copy(alpha = 0.15f)
    }
    val labelColor = LauncherColors.LeftTextSecondary
    val valueColor = LauncherColors.LeftTextPrimary
    var cardBounds by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }

    Row(
        modifier = modifier
            .height(60.dp)
            .onGloballyPositioned { coordinates ->
                cardBounds = coordinates.boundsInWindow()
            }
            .floatingDesktopCardSurface(
                floatingUiEnabled = floatingUiEnabled,
                isDarkTheme = isDark,
                ambilightState = ambilightState,
                cardBoundsProvider = { cardBounds },
                cornerRadius = 16.dp,
                borderEnabled = borderEnabled,
                classicBackgroundColor = cardBg,
                classicBorderColor = cardBorder,
            )
            .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.Start,
        ) {
            Text(
                text = stringResource(R.string.launcher_metric_cabin),
                style = MaterialTheme.typography.tboxCaption,
                color = labelColor,
                fontSize = 10.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = cabinTemp,
                color = valueColor,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.End,
        ) {
            Text(
                text = stringResource(R.string.launcher_metric_outside),
                style = MaterialTheme.typography.tboxCaption,
                color = labelColor,
                fontSize = 10.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.End,
            )
            Text(
                text = outsideTemp,
                color = valueColor,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.End,
            )
        }
    }
}

@Suppress("UNUSED")
@Composable
private fun LauncherMetricCard(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    borderEnabled: Boolean = true,
) {
    val isDark = LauncherThemeState.darkTheme
    val ambilightState = LocalLauncherAmbilightState.current
    val floatingUiEnabled = ambilightState.floatingUiEnabledState.value
    val cardBg = resolveRightPanelTopWidgetBgColor(
        floatingUiEnabled = false,
        isDarkTheme = isDark,
        surfaceAlpha = ambilightState.floatingSurfaceAlphaState.floatValue,
    )
    val cardBorder = if (isDark) {
        LauncherColors.TextMuted.copy(alpha = 0.25f)
    } else {
        Color.Black.copy(alpha = 0.15f)
    }
    val labelColor = LauncherColors.LeftTextSecondary
    val valueColor = LauncherColors.LeftTextPrimary
    val stoppedToast = stringResource(R.string.launcher_dcl_logs_stopped_toast)
    val startedToast = stringResource(R.string.launcher_dcl_logs_started_toast)
    var cardBounds by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }

    Column(
        modifier = modifier
            .height(60.dp)
            .onGloballyPositioned { coordinates ->
                cardBounds = coordinates.boundsInWindow()
            }
            .floatingDesktopCardSurface(
                floatingUiEnabled = floatingUiEnabled,
                isDarkTheme = isDark,
                ambilightState = ambilightState,
                cardBoundsProvider = { cardBounds },
                cornerRadius = 16.dp,
                borderEnabled = borderEnabled,
                classicBackgroundColor = cardBg,
                classicBorderColor = cardBorder,
            )
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.tboxCaption,
            color = labelColor,
            fontSize = 10.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = value,
            color = valueColor,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Suppress("UNUSED")
@Composable
private fun LauncherFooterIconPill(
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(20.dp))
            .background(LauncherColors.CardDark)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}



@Composable
private fun LauncherVehicleStatusSquareCard(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    borderEnabled: Boolean = true,
) {
    val status = rememberVehicleHealthStatus()
    val isDark = LauncherThemeState.darkTheme
    val ambilightState = LocalLauncherAmbilightState.current
    val floatingUiEnabled = ambilightState.floatingUiEnabledState.value
    val cardBg = resolveRightPanelTopWidgetBgColor(
        floatingUiEnabled = false,
        isDarkTheme = isDark,
        surfaceAlpha = ambilightState.floatingSurfaceAlphaState.floatValue,
    )
    val cardBorder = if (isDark) {
        LauncherColors.TextMuted.copy(alpha = 0.25f)
    } else {
        Color.Black.copy(alpha = 0.15f)
    }
    var cardBounds by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }

    Box(
        modifier = modifier
            .size(60.dp)
            .onGloballyPositioned { coordinates ->
                cardBounds = coordinates.boundsInWindow()
            }
            .floatingDesktopCardSurface(
                floatingUiEnabled = floatingUiEnabled,
                isDarkTheme = isDark,
                ambilightState = ambilightState,
                cardBoundsProvider = { cardBounds },
                cornerRadius = 16.dp,
                borderEnabled = borderEnabled,
                classicBackgroundColor = cardBg,
                classicBorderColor = cardBorder,
            )
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        when (status) {
            LauncherVehicleHealthStatus.Ok -> {
                Icon(
                    painter = painterResource(R.drawable.ic_status_checked),
                    contentDescription = "Good",
                    modifier = Modifier.size(28.dp),
                    tint = Color(0xFF22C55E),
                )
            }
            LauncherVehicleHealthStatus.Warning -> {
                Icon(
                    painter = painterResource(R.drawable.ic_status_warning),
                    contentDescription = "Warning",
                    modifier = Modifier.size(28.dp),
                    tint = Color.Unspecified,
                )
            }
            LauncherVehicleHealthStatus.Error -> {
                Icon(
                    painter = painterResource(R.drawable.ic_status_error),
                    contentDescription = "Error",
                    modifier = Modifier.size(28.dp),
                    tint = Color.Unspecified,
                )
            }
        }
    }
}

@Composable
private fun LauncherVehicleSettingsButtonsCard(
    modifier: Modifier = Modifier,
    borderEnabled: Boolean = true,
) {
    val context = LocalContext.current
    val isDark = LauncherThemeState.darkTheme
    val ambilightState = LocalLauncherAmbilightState.current
    val floatingUiEnabled = ambilightState.floatingUiEnabledState.value
    val surfaceAlpha = ambilightState.floatingSurfaceAlphaState.floatValue
    val cardBg = resolveRightPanelTopWidgetBgColor(
        floatingUiEnabled = false,
        isDarkTheme = isDark,
        surfaceAlpha = surfaceAlpha,
    )
    val cardBorder = if (isDark) {
        LauncherColors.TextMuted.copy(alpha = 0.25f)
    } else {
        Color.Black.copy(alpha = 0.15f)
    }
    val valueColor = LauncherColors.LeftTextPrimary
    var cardBounds by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }

    Row(
        modifier = modifier
            .height(60.dp)
            .onGloballyPositioned { coordinates ->
                cardBounds = coordinates.boundsInWindow()
            }
            .floatingDesktopCardSurface(
                floatingUiEnabled = floatingUiEnabled,
                isDarkTheme = isDark,
                ambilightState = ambilightState,
                cardBoundsProvider = { cardBounds },
                cornerRadius = 16.dp,
                borderEnabled = borderEnabled,
                classicBackgroundColor = cardBg,
                classicBorderColor = cardBorder,
            )
            .padding(horizontal = 4.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val btnBg = resolveRightPanelTopWidgetButtonBgColor(
            floatingUiEnabled = floatingUiEnabled,
            isDarkTheme = isDark,
            surfaceAlpha = surfaceAlpha,
        )
        val btnBorder = if (isDark) {
            LauncherColors.TextMuted.copy(alpha = 0.35f)
        } else {
            Color.Black.copy(alpha = 0.20f)
        }
        val btnSize = 44.dp
        val iconSize = 21.dp

        // Button 1: Car settings
        Box(
            modifier = Modifier
                .size(btnSize)
                .clip(CircleShape)
                .background(btnBg)
                .border(1.dp, btnBorder, CircleShape)
                .clickable {
                    launchLauncherAppEmbedded(context, "com.mengbo.carsettings")
                },
            contentAlignment = Alignment.Center,
        ) {
            Image(
                painter = painterResource(R.drawable.ic_widget_settings_car),
                contentDescription = stringResource(R.string.launcher_settings_car_btn),
                modifier = Modifier.size(iconSize),
                colorFilter = ColorFilter.tint(valueColor),
            )
        }

        // Button 2: System settings
        Box(
            modifier = Modifier
                .size(btnSize)
                .clip(CircleShape)
                .background(btnBg)
                .border(1.dp, btnBorder, CircleShape)
                .clickable {
                    launchLauncherAppEmbedded(context, "com.mengbo.systemsettings")
                },
            contentAlignment = Alignment.Center,
        ) {
            Image(
                painter = painterResource(R.drawable.ic_widget_settings_system),
                contentDescription = stringResource(R.string.launcher_settings_system_btn),
                modifier = Modifier.size(iconSize),
                colorFilter = ColorFilter.tint(valueColor),
            )
        }

        // Button 3: Launcher settings (DCL)
        Box(
            modifier = Modifier
                .size(btnSize)
                .clip(CircleShape)
                .background(btnBg)
                .border(1.dp, btnBorder, CircleShape)
                .clickable {
                    launchVehicleSettingsWindow(context)
                },
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "DCL",
                color = valueColor,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
            )
        }

        // Button 4: Android settings
        Box(
            modifier = Modifier
                .size(btnSize)
                .clip(CircleShape)
                .background(btnBg)
                .border(1.dp, btnBorder, CircleShape)
                .clickable {
                    launchAndroidSettings(context)
                },
            contentAlignment = Alignment.Center,
        ) {
            Image(
                painter = painterResource(R.drawable.ic_widget_settings_android),
                contentDescription = stringResource(R.string.launcher_settings_android_btn),
                modifier = Modifier.size(iconSize),
                colorFilter = ColorFilter.tint(valueColor),
            )
        }
    }
}
