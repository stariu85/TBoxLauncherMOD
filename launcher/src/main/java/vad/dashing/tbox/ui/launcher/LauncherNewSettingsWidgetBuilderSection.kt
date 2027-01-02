package vad.dashing.tbox.ui.launcher

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.createBitmap
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import vad.dashing.tbox.CanDataViewModel
import vad.dashing.tbox.R
import vad.dashing.tbox.camd.CAMD_WIDGET_VIDEO_DURATION_INFINITE
import vad.dashing.tbox.camd.CAMD_WIDGET_VIDEO_DURATION_MIN
import vad.dashing.tbox.camd.CamdCameraRepository
import vad.dashing.tbox.camd.CamdConnectionStatus
import vad.dashing.tbox.camd.CamdPreset
import vad.dashing.tbox.camd.clampCamdWidgetVideoDurationMinutes
import vad.dashing.tbox.camd.isCamdWidgetVideoDurationInfinite
import vad.dashing.tbox.SettingsManager
import vad.dashing.tbox.SettingsViewModel
import vad.dashing.tbox.SettingsViewModelFactory
import vad.dashing.tbox.tbm.TbmRepositoryProvider
import vad.dashing.tbox.ui.rememberLaunchableAppEntries
import vad.dashing.tbox.ui.rememberWrappedOnClick

private enum class WidgetBuilderInspectorTab(@param:StringRes val titleRes: Int) {
    GRID(R.string.widget_builder_tab_grid),
    BLOCKS(R.string.widget_builder_tab_blocks),
    STYLE(R.string.widget_builder_tab_style),
}

private enum class WidgetBlockPickerTab(@param:StringRes val titleRes: Int) {
    METRICS(R.string.widget_builder_picker_metrics),
    VEHICLE(R.string.top_shade_category_vehicle),
    CLIMATE(R.string.top_shade_category_climate),
    SYSTEM(R.string.top_shade_category_system),
    PROFILES_AND_TRIPS(R.string.widget_builder_ctrl_cat_profiles_trips),
    CONTACTS(R.string.top_shade_category_contacts),
    SPLITS(R.string.launcher_home_add_split),
    TBM(R.string.top_shade_category_tbm),
    APPS(R.string.top_shade_category_apps),
    MACRO(R.string.widget_builder_picker_macros),
}

@Composable
internal fun NewSettingsLauncherWidgetBuilderSection(
    canViewModel: CanDataViewModel,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val widgetStoreRevision by LauncherCustomWidgetStore.revisionFlow.collectAsStateWithLifecycle()
    val homeRevision by LauncherHomeStore.revisionFlow.collectAsStateWithLifecycle()
    val pendingNavVersion by LauncherNewSettingsNavigationState.pendingNavVersionFlow.collectAsStateWithLifecycle()

    val savedWidgets = remember(context, widgetStoreRevision) {
        LauncherCustomWidgetStore.loadWidgets(context)
    }
    val homeItems = remember(context, homeRevision) {
        LauncherHomeStore.loadAllPagesItems(context)
    }
    val topShadeTiles = remember(context, widgetStoreRevision) {
        LauncherTopShadeConfigStore.getTiles(context)
    }

    var editingWidgetId by remember { mutableStateOf<String?>(null) }
    var selectedBlockId by remember { mutableStateOf<String?>(null) }
    var activeInspectorTab by remember { mutableStateOf(WidgetBuilderInspectorTab.GRID) }

    var previewSpanX by remember { mutableIntStateOf(3) }
    var previewSpanY by remember { mutableIntStateOf(2) }

    var showRenameDialog by remember { mutableStateOf(false) }
    var showBlockPickerModal by remember { mutableStateOf(false) }
    var showAppWidgetPicker by remember { mutableStateOf(false) }
    var deleteConfirmWidget by remember { mutableStateOf<CustomWidgetSpec?>(null) }

    // Open requested widget directly if launched from desktop context menu
    LaunchedEffect(pendingNavVersion, savedWidgets) {
        val requestedId = LauncherNewSettingsNavigationState.consumePendingEditWidgetId()
        if (!requestedId.isNullOrBlank()) {
            val found = savedWidgets.firstOrNull { it.id == requestedId }
            if (found != null && found.isEditable()) {
                editingWidgetId = found.id
                previewSpanX = found.defaultSpanX.coerceIn(1, 6)
                previewSpanY = found.defaultSpanY.coerceIn(1, 4)
                selectedBlockId = found.blocks.firstOrNull()?.id
                activeInspectorTab = if (found.blocks.isNotEmpty()) {
                    WidgetBuilderInspectorTab.BLOCKS
                } else {
                    WidgetBuilderInspectorTab.GRID
                }
            }
        }
    }

    val editingWidget = remember(savedWidgets, editingWidgetId) {
        editingWidgetId?.let { id -> savedWidgets.firstOrNull { it.id == id } }
    }
    LaunchedEffect(editingWidgetId, savedWidgets) {
        if (editingWidgetId != null && editingWidget == null) {
            editingWidgetId = null
        }
    }

    val appLang = LocalConfiguration.current.locales[0]?.language ?: "en"
    val copySuffix = if (appLang == "ru") " (копия)" else " (copy)"
    val desktopAddedFmt = stringResource(R.string.widget_builder_added_to_desktop_toast, "__NAME__")
    val shadeAddedFmt = stringResource(R.string.widget_builder_added_to_shade_toast, "__NAME__")
    val desktopFullToast = stringResource(R.string.widget_builder_desktop_full_toast)
    val shadeFullToast = stringResource(R.string.widget_builder_shade_full_toast)

    val addWidgetToDesktop: (CustomWidgetSpec) -> Unit = { spec ->
        val added = LauncherHomeStore.addCustomWidget(
            context = context,
            widgetId = spec.id,
            spanX = spec.defaultSpanX,
            spanY = spec.defaultSpanY,
        )
        Toast.makeText(
            context,
            if (added) desktopAddedFmt.replace("__NAME__", spec.name) else desktopFullToast,
            Toast.LENGTH_SHORT,
        ).show()
    }

    val addWidgetToShade: (CustomWidgetSpec) -> Unit = { spec ->
        val added = LauncherTopShadeConfigStore.addCustomWidget(context, spec)
        Toast.makeText(
            context,
            if (added) shadeAddedFmt.replace("__NAME__", spec.name) else shadeFullToast,
            Toast.LENGTH_SHORT,
        ).show()
    }

    val updateEditingWidget: (CustomWidgetSpec) -> Unit = { updated ->
        LauncherCustomWidgetStore.upsertWidget(context, updated)
    }

    val createBlankWidget: (CustomWidgetKind, String) -> Unit = { kind, defaultName ->
        val now = System.currentTimeMillis()
        val id = LauncherCustomWidgetStore.newId()
        val spec = CustomWidgetSpec(
            id = id,
            name = defaultName,
            kind = kind,
            defaultSpanX = if (kind == CustomWidgetKind.TELEMETRY || kind == CustomWidgetKind.LIST) 3 else 2,
            defaultSpanY = 2,
            internalCols = when (kind) {
                CustomWidgetKind.TELEMETRY -> 2
                CustomWidgetKind.LIST -> 1
                else -> 2
            },
            internalRows = 2,
            createdAtMs = now,
            updatedAtMs = now,
        )
        val saved = LauncherCustomWidgetStore.upsertWidget(context, spec)
        editingWidgetId = saved.id
        previewSpanX = saved.defaultSpanX
        previewSpanY = saved.defaultSpanY
        selectedBlockId = null
        activeInspectorTab = WidgetBuilderInspectorTab.GRID
    }

    Box(modifier = modifier) {
        LauncherAppWidgetPickerDialog(
        visible = showAppWidgetPicker,
        onDismiss = { showAppWidgetPicker = false },
        onPicked = { spec ->
            showAppWidgetPicker = false
            editingWidgetId = spec.id
            previewSpanX = spec.defaultSpanX.coerceIn(1, 6)
            previewSpanY = spec.defaultSpanY.coerceIn(1, 4)
            selectedBlockId = null
        },
    )

    if (deleteConfirmWidget != null) {
        val target = deleteConfirmWidget!!
        LauncherDarkAlertDialog(
            onDismissRequest = { deleteConfirmWidget = null },
            title = { Text(stringResource(R.string.widget_builder_delete)) },
            text = {
                Text(
                    text = target.name,
                    color = NewSettingsDesign.TextSecondaryColor,
                    fontSize = 15.sp,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        LauncherCustomWidgetStore.deleteWidget(context, target.id)
                        if (editingWidgetId == target.id) editingWidgetId = null
                        deleteConfirmWidget = null
                    },
                ) {
                    Text(
                        text = stringResource(R.string.widget_builder_delete),
                        color = NewSettingsDesign.DangerColor,
                        fontWeight = FontWeight.Bold,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteConfirmWidget = null }) {
                    Text(stringResource(R.string.action_cancel), color = NewSettingsDesign.TextSecondaryColor)
                }
            },
        )
    }

    if (showRenameDialog && editingWidget != null) {
        var nameInput by remember(editingWidget.id, editingWidget.name) {
            mutableStateOf(editingWidget.name)
        }
        LauncherDarkAlertDialog(
            onDismissRequest = { showRenameDialog = false },
            title = { Text(stringResource(R.string.widget_builder_rename_title)) },
            text = {
                OutlinedTextField(
                    value = nameInput,
                    onValueChange = { nameInput = it },
                    singleLine = true,
                    placeholder = { Text(stringResource(R.string.widget_builder_rename_hint)) },
                    colors = widgetBuilderTextFieldColors(),
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val trimmed = nameInput.trim()
                        if (trimmed.isNotEmpty()) {
                            updateEditingWidget(editingWidget.copy(name = trimmed))
                        }
                        showRenameDialog = false
                    },
                ) {
                    Text(stringResource(R.string.action_save), color = NewSettingsDesign.AccentColor)
                }
            },
            dismissButton = {
                TextButton(onClick = { showRenameDialog = false }) {
                    Text(stringResource(R.string.action_cancel), color = NewSettingsDesign.TextSecondaryColor)
                }
            },
        )
    }

    if (showBlockPickerModal && editingWidget != null) {
        WidgetBlockPickerDialog(
            listMode = editingWidget.kind == CustomWidgetKind.LIST,
            onDismiss = { showBlockPickerModal = false },
            onAddBlock = { newBlock ->
                val isListWidget = editingWidget.kind == CustomWidgetKind.LIST
                if (isListWidget && !newBlock.type.isAllowedInListWidget()) {
                    return@WidgetBlockPickerDialog
                }
                val nextBlock = if (isListWidget) {
                    newBlock.copy(colSpan = 1, style = CustomWidgetBlockStyle.AUTO)
                } else {
                    val clampedSpan = newBlock.colSpan.coerceIn(1, editingWidget.internalCols)
                    newBlock.copy(colSpan = clampedSpan)
                }
                updateEditingWidget(editingWidget.copy(blocks = editingWidget.blocks + nextBlock))
                selectedBlockId = nextBlock.id
                activeInspectorTab = WidgetBuilderInspectorTab.BLOCKS
                showBlockPickerModal = false
            },
        )
    }

    if (editingWidget == null) {
        WidgetBuilderLibraryView(
            savedWidgets = savedWidgets,
            homeItems = homeItems,
            topShadeTiles = topShadeTiles,
            onCreateBlank = createBlankWidget,
            onOpenAppWidgetPicker = { showAppWidgetPicker = true },
            onUseTemplate = { tpl, localizedName ->
                val now = System.currentTimeMillis()
                val spec = tpl.build(LauncherCustomWidgetStore.newId(), localizedName, now)
                val saved = LauncherCustomWidgetStore.upsertWidget(context, spec)
                editingWidgetId = saved.id
                previewSpanX = saved.defaultSpanX.coerceIn(1, 6)
                previewSpanY = saved.defaultSpanY.coerceIn(1, 4)
                selectedBlockId = saved.blocks.firstOrNull()?.id
                activeInspectorTab = WidgetBuilderInspectorTab.BLOCKS
            },
            onEdit = { w ->
                if (w.isEditable()) {
                    editingWidgetId = w.id
                    previewSpanX = w.defaultSpanX.coerceIn(1, 6)
                    previewSpanY = w.defaultSpanY.coerceIn(1, 4)
                    selectedBlockId = w.blocks.firstOrNull()?.id
                    activeInspectorTab = if (w.blocks.isNotEmpty()) {
                        WidgetBuilderInspectorTab.BLOCKS
                    } else {
                        WidgetBuilderInspectorTab.GRID
                    }
                }
            },
            onDuplicate = { w ->
                if (w.isDuplicatable()) {
                    val copy = LauncherCustomWidgetStore.duplicateWidget(context, w.id, copySuffix)
                    if (copy != null) {
                        editingWidgetId = copy.id
                        previewSpanX = copy.defaultSpanX.coerceIn(1, 6)
                        previewSpanY = copy.defaultSpanY.coerceIn(1, 4)
                        selectedBlockId = copy.blocks.firstOrNull()?.id
                    }
                }
            },
            onDelete = { w ->
                if (w.isDeletable()) {
                    deleteConfirmWidget = w
                }
            },
            onAddToDesktop = addWidgetToDesktop,
            onAddToShade = addWidgetToShade,
            modifier = Modifier.fillMaxSize(),
        )
    } else {
        WidgetBuilderEditorView(
            widget = editingWidget,
            canViewModel = canViewModel,
            previewSpanX = previewSpanX,
            previewSpanY = previewSpanY,
            selectedBlockId = selectedBlockId,
            activeTab = activeInspectorTab,
            onBack = { editingWidgetId = null },
            onRenameClick = { showRenameDialog = true },
            onChangePreviewSpan = { sx, sy ->
                previewSpanX = sx
                previewSpanY = sy
            },
            onAddToDesktop = { addWidgetToDesktop(editingWidget) },
            onAddToShade = { addWidgetToShade(editingWidget) },
            onOpenBlockPicker = { showBlockPickerModal = true },
            onSelectBlock = { blockId ->
                selectedBlockId = blockId
                activeInspectorTab = WidgetBuilderInspectorTab.BLOCKS
            },
            onSelectTab = { activeInspectorTab = it },
            onUpdateWidget = updateEditingWidget,
            modifier = Modifier.fillMaxSize(),
        )
    }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WidgetBuilderLibraryView(
    savedWidgets: List<CustomWidgetSpec>,
    homeItems: List<LauncherHomeItem>,
    topShadeTiles: List<TopShadeTileSpec>,
    onCreateBlank: (CustomWidgetKind, String) -> Unit,
    onOpenAppWidgetPicker: () -> Unit,
    onUseTemplate: (CustomWidgetTemplateSpec, String) -> Unit,
    onEdit: (CustomWidgetSpec) -> Unit,
    onDuplicate: (CustomWidgetSpec) -> Unit,
    onDelete: (CustomWidgetSpec) -> Unit,
    onAddToDesktop: (CustomWidgetSpec) -> Unit,
    onAddToShade: (CustomWidgetSpec) -> Unit,
    modifier: Modifier = Modifier,
) {
    val desktopWidgetIds = remember(homeItems) {
        homeItems.filterIsInstance<LauncherHomeItem.CustomWidget>().map { it.widgetId }.toSet()
    }
    val shadeWidgetIds = remember(topShadeTiles) {
        topShadeTiles.mapNotNull {
            if (it.type == TopShadeTileType.CUSTOM_WIDGET) {
                LauncherCustomWidgetStore.widgetIdFromTopShadeActionKey(it.actionKey)
            } else {
                null
            }
        }.toSet()
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(NewSettingsDesign.ContentSectionSpacing),
    ) {
        // Quick create buttons
        NewSettingsSectionCard(compact = false) {
            val telemetryName = stringResource(R.string.widget_builder_kind_telemetry)
            val controlsName = stringResource(R.string.widget_builder_kind_controls)
            val hybridName = stringResource(R.string.widget_builder_kind_hybrid)
            val listName = stringResource(R.string.widget_builder_kind_list)

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                WidgetBuilderMiniActionPill(
                    label = stringResource(R.string.widget_builder_create_telemetry),
                    primary = true,
                    onClick = { onCreateBlank(CustomWidgetKind.TELEMETRY, telemetryName) },
                )
                WidgetBuilderMiniActionPill(
                    label = stringResource(R.string.widget_builder_create_controls),
                    primary = true,
                    onClick = { onCreateBlank(CustomWidgetKind.CONTROLS, controlsName) },
                )
                WidgetBuilderMiniActionPill(
                    label = stringResource(R.string.widget_builder_create_hybrid),
                    primary = true,
                    onClick = { onCreateBlank(CustomWidgetKind.HYBRID, hybridName) },
                )
                WidgetBuilderMiniActionPill(
                    label = stringResource(R.string.widget_builder_create_list),
                    primary = true,
                    onClick = { onCreateBlank(CustomWidgetKind.LIST, listName) },
                )
                WidgetBuilderMiniActionPill(
                    label = stringResource(R.string.widget_builder_create_app_widget),
                    primary = false,
                    onClick = onOpenAppWidgetPicker,
                )
            }
        }

        // Split library into user-created widgets (left) and built-in standard widgets (right)
        val userWidgets = remember(savedWidgets) { savedWidgets.filterNot { it.isBuiltIn() } }
        val standardWidgets = remember(savedWidgets) { savedWidgets.filter { it.isBuiltIn() } }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(NewSettingsDesign.ContentSectionSpacing),
            verticalAlignment = Alignment.Top,
        ) {
            // My saved widgets (manual / user-added)
            NewSettingsSectionCard(
                modifier = Modifier.weight(1f),
                title = stringResource(R.string.widget_builder_saved_title),
                compact = false,
            ) {
                if (userWidgets.isEmpty()) {
                    NewSettingsHelperText(text = stringResource(R.string.widget_builder_saved_empty))
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        userWidgets.forEach { w ->
                            WidgetBuilderSavedWidgetCard(
                                widget = w,
                                onDesktop = w.id in desktopWidgetIds,
                                inShade = w.id in shadeWidgetIds,
                                onAddToDesktop = { onAddToDesktop(w) },
                                onAddToShade = { onAddToShade(w) },
                                onEdit = { onEdit(w) },
                                onDuplicate = { onDuplicate(w) },
                                onDelete = { onDelete(w) },
                            )
                        }
                    }
                }
            }

            // Standard built-in widgets (media player, vehicle status, odometer, fuel, temperature, settings)
            NewSettingsSectionCard(
                modifier = Modifier.weight(1f),
                title = stringResource(R.string.widget_builder_standard_title),
                compact = false,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    standardWidgets.forEach { w ->
                        WidgetBuilderSavedWidgetCard(
                            widget = w,
                            onDesktop = w.id in desktopWidgetIds,
                            inShade = w.id in shadeWidgetIds,
                            onAddToDesktop = { onAddToDesktop(w) },
                            onAddToShade = { onAddToShade(w) },
                            onEdit = { onEdit(w) },
                            onDuplicate = { onDuplicate(w) },
                            onDelete = { onDelete(w) },
                        )
                    }
                }
            }
        }

        // Ready templates
        NewSettingsSectionCard(
            title = stringResource(R.string.widget_builder_templates_title),
            compact = false,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                CustomWidgetTemplates.all.chunked(2).forEach { pair ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        pair.forEach { tpl ->
                            val tplName = stringResource(tpl.nameRes)
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(NewSettingsDesign.ControlRowCornerRadius))
                                    .background(NewSettingsDesign.resolvedSurfaceColor())
                                    .border(
                                        1.dp,
                                        NewSettingsDesign.AccentColor.copy(alpha = 0.25f),
                                        RoundedCornerShape(NewSettingsDesign.ControlRowCornerRadius),
                                    )
                                    .clickable(onClick = rememberWrappedOnClick { onUseTemplate(tpl, tplName) })
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = tplName,
                                    color = NewSettingsDesign.TextPrimaryColor,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = stringResource(tpl.descriptionRes),
                                    color = NewSettingsDesign.TextSecondaryColor,
                                    fontSize = 13.sp,
                                    lineHeight = 16.sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        if (pair.size == 1) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WidgetBuilderSavedWidgetCard(
    widget: CustomWidgetSpec,
    onDesktop: Boolean,
    inShade: Boolean,
    onAddToDesktop: () -> Unit,
    onAddToShade: () -> Unit,
    onEdit: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit,
) {
    val kindLabelRes = when (widget.kind) {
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

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(NewSettingsDesign.ControlRowCornerRadius))
            .background(NewSettingsDesign.resolvedSurfaceColor())
            .border(
                1.dp,
                NewSettingsDesign.BorderColor.copy(alpha = 0.25f),
                RoundedCornerShape(NewSettingsDesign.ControlRowCornerRadius),
            )
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = widget.name,
                    color = NewSettingsDesign.TextPrimaryColor,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val infoText = if (
                    widget.kind == CustomWidgetKind.APP_WIDGET ||
                    widget.isBuiltIn()
                ) {
                    "${stringResource(kindLabelRes)} · ${widget.defaultSpanX}×${widget.defaultSpanY}"
                } else {
                    "${stringResource(kindLabelRes)} · ${widget.defaultSpanX}×${widget.defaultSpanY} · ${widget.blocks.size}"
                }
                Text(
                    text = infoText,
                    color = NewSettingsDesign.TextMutedColor,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (!widget.supportsTopShade()) {
                    WidgetBuilderStatusChip(
                        text = stringResource(R.string.widget_builder_desktop_only_badge),
                        color = NewSettingsDesign.WarningColor,
                    )
                }
                if (onDesktop) {
                    WidgetBuilderStatusChip(
                        text = stringResource(R.string.widget_builder_badge_desktop),
                        color = NewSettingsDesign.AccentColor,
                    )
                }
                if (inShade) {
                    WidgetBuilderStatusChip(
                        text = stringResource(R.string.widget_builder_badge_shade),
                        color = NewSettingsDesign.SuccessColor,
                    )
                }
            }
        }

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            WidgetBuilderMiniActionPill(
                label = stringResource(R.string.widget_builder_add_to_desktop),
                primary = true,
                onClick = onAddToDesktop,
            )
            if (widget.supportsTopShade()) {
                WidgetBuilderMiniActionPill(
                    label = stringResource(R.string.widget_builder_add_to_shade),
                    primary = false,
                    onClick = onAddToShade,
                )
            }
            if (widget.isEditable()) {
                WidgetBuilderMiniActionPill(
                    label = stringResource(R.string.widget_builder_edit),
                    primary = false,
                    onClick = onEdit,
                )
            }
            if (widget.isDuplicatable()) {
                WidgetBuilderMiniActionPill(
                    label = stringResource(R.string.widget_builder_duplicate),
                    primary = false,
                    onClick = onDuplicate,
                )
            }
            if (widget.isDeletable()) {
                WidgetBuilderMiniActionPill(
                    label = stringResource(R.string.widget_builder_delete),
                    primary = false,
                    danger = true,
                    onClick = onDelete,
                )
            }
        }
    }
}

@Composable
private fun WidgetBuilderEditorView(
    widget: CustomWidgetSpec,
    canViewModel: CanDataViewModel,
    previewSpanX: Int,
    previewSpanY: Int,
    selectedBlockId: String?,
    activeTab: WidgetBuilderInspectorTab,
    onBack: () -> Unit,
    onRenameClick: () -> Unit,
    onChangePreviewSpan: (Int, Int) -> Unit,
    onAddToDesktop: () -> Unit,
    onAddToShade: () -> Unit,
    onOpenBlockPicker: () -> Unit,
    onSelectBlock: (String) -> Unit,
    onSelectTab: (WidgetBuilderInspectorTab) -> Unit,
    onUpdateWidget: (CustomWidgetSpec) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val cornerRadiusRevision by LauncherAppConfigStore.floatingUiCornerRadiusRevisionFlow
        .collectAsStateWithLifecycle()
    val previewCornerRadiusDp = remember(context, cornerRadiusRevision) {
        LauncherAppConfigStore.floatingUiCornerRadiusDp(context)
    }
    val mediaWidgetAutoplayRevision by LauncherAppConfigStore.mediaWidgetAutoPlayOnStartRevisionFlow
        .collectAsStateWithLifecycle()
    val mediaWidgetAutoplayEnabled = remember(context, mediaWidgetAutoplayRevision) {
        LauncherAppConfigStore.mediaWidgetAutoPlayOnStart(context)
    }
    val mediaWidgetAutoplayAfterEngineStartRevision by
        LauncherAppConfigStore.mediaWidgetAutoPlayAfterEngineStartRevisionFlow
            .collectAsStateWithLifecycle()
    val mediaWidgetAutoplayAfterEngineStartEnabled =
        remember(context, mediaWidgetAutoplayAfterEngineStartRevision) {
            LauncherAppConfigStore.mediaWidgetAutoPlayAfterEngineStart(context)
        }
    val mediaWidgetRadioSwitchStationRevision by
        LauncherAppConfigStore.mediaWidgetRadioSwitchStationOnStartRevisionFlow
            .collectAsStateWithLifecycle()
    val mediaWidgetRadioSwitchStationEnabled =
        remember(context, mediaWidgetRadioSwitchStationRevision) {
            LauncherAppConfigStore.mediaWidgetRadioSwitchStationOnStart(context)
        }
    val isAppWidget = widget.kind == CustomWidgetKind.APP_WIDGET
    val isMediaPlayerWidget = widget.kind == CustomWidgetKind.MEDIA_PLAYER
    val isCamdCameraWidget = widget.kind == CustomWidgetKind.CAMD_CAMERA
    val isTripTrackWidget = widget.kind == CustomWidgetKind.TRIP_TRACK
    val isListWidget = widget.kind == CustomWidgetKind.LIST
    val isStandardBuiltIn = widget.kind.isStandardDesktopBuiltIn()
    val isBuiltInWidget = isMediaPlayerWidget || isTripTrackWidget || isStandardBuiltIn
    val previewPresets = widget.previewSpanPresets()

    Column(
        modifier = modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Editor toolbar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(NewSettingsDesign.CardCornerRadius))
                .background(NewSettingsDesign.resolvedCardColor())
                .padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(NewSettingsDesign.resolvedSurfaceColor())
                    .clickable(onClick = rememberWrappedOnClick(onBack))
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = null,
                    tint = NewSettingsDesign.TextPrimaryColor,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = stringResource(R.string.widget_builder_back),
                    color = NewSettingsDesign.TextPrimaryColor,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                )
            }

            Row(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(NewSettingsDesign.resolvedSurfaceColor())
                    .then(
                        if (!isBuiltInWidget) {
                            Modifier.clickable(onClick = rememberWrappedOnClick(onRenameClick))
                        } else {
                            Modifier
                        },
                    )
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = widget.name,
                    color = NewSettingsDesign.TextPrimaryColor,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (!isBuiltInWidget) {
                    Icon(
                        imageVector = Icons.Filled.Edit,
                        contentDescription = stringResource(R.string.widget_builder_rename),
                        tint = NewSettingsDesign.AccentColor,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }

            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                previewPresets.forEach { (sx, sy) ->
                    val selected = previewSpanX == sx && previewSpanY == sy
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(
                                if (selected) NewSettingsDesign.AccentColor
                                else NewSettingsDesign.resolvedSurfaceColor(),
                            )
                            .clickable(onClick = rememberWrappedOnClick { onChangePreviewSpan(sx, sy) })
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                    ) {
                        Text(
                            text = "${sx}×${sy}",
                            color = if (selected) NewSettingsDesign.OnAccentColor else NewSettingsDesign.TextSecondaryColor,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }

            WidgetBuilderMiniActionPill(
                label = stringResource(R.string.widget_builder_add_to_desktop),
                primary = true,
                onClick = onAddToDesktop,
            )
            if (widget.supportsTopShade()) {
                WidgetBuilderMiniActionPill(
                    label = stringResource(R.string.widget_builder_add_to_shade),
                    primary = false,
                    onClick = onAddToShade,
                )
            }
        }

        // Split workspace: Interactive Preview (Left) + Inspector (Right)
        Row(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Left: Preview Stage
            Column(
                modifier = Modifier
                    .weight(0.46f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(NewSettingsDesign.CardCornerRadius))
                    .background(NewSettingsDesign.resolvedCardColor())
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "${stringResource(R.string.widget_builder_preview_size)}: ${previewSpanX}×${previewSpanY}",
                        color = NewSettingsDesign.TextSecondaryColor,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    if (!widget.supportsTopShade()) {
                        WidgetBuilderStatusChip(
                            text = stringResource(R.string.widget_builder_desktop_only_badge),
                            color = NewSettingsDesign.WarningColor,
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(
                            if (LauncherThemeState.darkTheme) Color(0xFF0A0D12) else Color(0xFFE5EAF2),
                        )
                        .border(
                            1.dp,
                            NewSettingsDesign.BorderColor.copy(alpha = 0.25f),
                            RoundedCornerShape(14.dp),
                        )
                        .padding(12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    val targetRatio = if (isStandardBuiltIn) {
                        ((previewSpanX * 112f) / (previewSpanY * 72f)).coerceIn(0.65f, 4.6f)
                    } else {
                        ((previewSpanX * 135f) / (previewSpanY * 80f)).coerceIn(0.45f, 3.2f)
                    }
                    LauncherCustomWidgetView(
                        spec = widget,
                        surface = CustomWidgetRenderSurface.PREVIEW,
                        canViewModel = canViewModel,
                        spanX = previewSpanX,
                        spanY = previewSpanY,
                        selectedBlockId = selectedBlockId,
                        onSelectBlock = onSelectBlock,
                        cornerRadiusOverrideDp = previewCornerRadiusDp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(targetRatio, matchHeightConstraintsFirst = targetRatio < 1.6f),
                    )
                }

                if (!isAppWidget && !isBuiltInWidget && !isCamdCameraWidget) {
                    NewSettingsActionButton(
                        label = stringResource(R.string.widget_builder_add_block),
                        style = NewSettingsButtonStyle.Primary,
                        onClick = onOpenBlockPicker,
                    )
                }
            }

            // Right: Inspector
            Column(
                modifier = Modifier
                    .weight(0.54f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(NewSettingsDesign.CardCornerRadius))
                    .background(NewSettingsDesign.resolvedCardColor())
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (isMediaPlayerWidget) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        NewSettingsGroupTitle(title = stringResource(R.string.widget_builder_kind_media_player))
                        val textSizePercent = mediaPlayerScaleToPercent(widget.fontScale)
                        NewSettingsSliderRow(
                            label = stringResource(R.string.widget_builder_media_text_size),
                            value = textSizePercent.toFloat(),
                            valueText = "$textSizePercent%",
                            valueRange = 0f..100f,
                            steps = 19,
                            onValueChange = { next ->
                                val percent = next.roundToInt().coerceIn(0, 100)
                                onUpdateWidget(
                                    widget.copy(fontScale = mediaPlayerPercentToScale(percent)),
                                )
                            },
                        )
                        val controlsSizePercent = mediaPlayerScaleToPercent(widget.iconScale)
                        NewSettingsSliderRow(
                            label = stringResource(R.string.widget_builder_media_controls_size),
                            value = controlsSizePercent.toFloat(),
                            valueText = "$controlsSizePercent%",
                            valueRange = 0f..100f,
                            steps = 19,
                            onValueChange = { next ->
                                val percent = next.roundToInt().coerceIn(0, 100)
                                onUpdateWidget(
                                    widget.copy(iconScale = mediaPlayerPercentToScale(percent)),
                                )
                            },
                        )
                        NewSettingsToggleRow(
                            label = stringResource(
                                R.string.widget_builder_media_autoplay_on_start_title,
                            ),
                            description = stringResource(
                                R.string.widget_builder_media_autoplay_on_start_desc,
                            ),
                            active = mediaWidgetAutoplayEnabled,
                            onClick = {
                                LauncherAppConfigStore.setMediaWidgetAutoPlayOnStart(
                                    context,
                                    !mediaWidgetAutoplayEnabled,
                                )
                            },
                        )
                        AnimatedVisibility(visible = mediaWidgetAutoplayEnabled) {
                            NewSettingsToggleRow(
                                label = stringResource(
                                    R.string.widget_builder_media_autoplay_after_engine_start_title,
                                ),
                                description = stringResource(
                                    R.string.widget_builder_media_autoplay_after_engine_start_desc,
                                ),
                                active = mediaWidgetAutoplayAfterEngineStartEnabled,
                                onClick = {
                                    LauncherAppConfigStore.setMediaWidgetAutoPlayAfterEngineStart(
                                        context,
                                        !mediaWidgetAutoplayAfterEngineStartEnabled,
                                    )
                                },
                            )
                        }
                        NewSettingsToggleRow(
                            label = stringResource(
                                R.string.widget_builder_media_radio_switch_station_on_start_title,
                            ),
                            description = stringResource(
                                R.string.widget_builder_media_radio_switch_station_on_start_desc,
                            ),
                            active = mediaWidgetRadioSwitchStationEnabled,
                            onClick = {
                                LauncherAppConfigStore.setMediaWidgetRadioSwitchStationOnStart(
                                    context,
                                    !mediaWidgetRadioSwitchStationEnabled,
                                )
                            },
                        )
                    }
                } else if (isTripTrackWidget) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        NewSettingsGroupTitle(title = stringResource(R.string.widget_builder_kind_standard))
                        NewSettingsToggleRow(
                            label = stringResource(R.string.widget_builder_trip_track_save_title),
                            description = stringResource(R.string.widget_builder_trip_track_save_desc),
                            active = widget.saveTrackOnTripEnd,
                            onClick = {
                                onUpdateWidget(
                                    widget.copy(saveTrackOnTripEnd = !widget.saveTrackOnTripEnd),
                                )
                            },
                        )
                        NewSettingsHelperText(
                            text = stringResource(R.string.widget_builder_trip_track_hint),
                        )
                    }
                } else if (isCamdCameraWidget) {
                    val camdStatus by CamdCameraRepository.status.collectAsStateWithLifecycle()
                    val availablePresets = (camdStatus as? CamdConnectionStatus.Connected)?.presets.orEmpty()
                    LaunchedEffect(Unit) {
                        CamdCameraRepository.refreshStatus(
                            context = context,
                            fetchPresets = true,
                            forceLog = false,
                        )
                    }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        NewSettingsGroupTitle(title = stringResource(R.string.widget_builder_kind_camd_camera))
                        WidgetBuilderCamdPresetSelectorRow(
                            label = stringResource(R.string.widget_builder_camd_preset_label),
                            currentPreset = widget.camdPreset,
                            availablePresets = availablePresets,
                            defaultPresetLabel = stringResource(R.string.widget_camd_camera_default_preset),
                            onSelectPreset = { nextPreset ->
                                onUpdateWidget(widget.copy(camdPreset = nextPreset))
                            },
                        )
                        NewSettingsToggleRow(
                            label = stringResource(R.string.widget_builder_camd_video_button_title),
                            description = stringResource(R.string.widget_builder_camd_video_button_desc),
                            active = widget.camdShowVideoButton,
                            onClick = {
                                onUpdateWidget(
                                    widget.copy(camdShowVideoButton = !widget.camdShowVideoButton),
                                )
                            },
                        )
                        AnimatedVisibility(visible = widget.camdShowVideoButton) {
                            val durationValue = clampCamdWidgetVideoDurationMinutes(widget.camdVideoDurationMinutes)
                            val durationText = if (isCamdWidgetVideoDurationInfinite(durationValue)) {
                                stringResource(R.string.widget_builder_camd_video_duration_infinite)
                            } else {
                                stringResource(R.string.widget_builder_camd_video_duration_minutes, durationValue)
                            }
                            NewSettingsSliderRow(
                                label = stringResource(R.string.widget_builder_camd_video_duration_title),
                                value = durationValue.toFloat(),
                                valueText = durationText,
                                valueRange = CAMD_WIDGET_VIDEO_DURATION_MIN.toFloat()..
                                    CAMD_WIDGET_VIDEO_DURATION_INFINITE.toFloat(),
                                steps = CAMD_WIDGET_VIDEO_DURATION_INFINITE - CAMD_WIDGET_VIDEO_DURATION_MIN - 1,
                                onValueChange = { next ->
                                    onUpdateWidget(
                                        widget.copy(
                                            camdVideoDurationMinutes = clampCamdWidgetVideoDurationMinutes(
                                                next.roundToInt(),
                                            ),
                                        ),
                                    )
                                },
                            )
                        }
                        NewSettingsToggleRow(
                            label = stringResource(R.string.widget_builder_camd_photo_button_title),
                            description = stringResource(R.string.widget_builder_camd_photo_button_desc),
                            active = widget.camdShowPhotoButton,
                            onClick = {
                                onUpdateWidget(
                                    widget.copy(camdShowPhotoButton = !widget.camdShowPhotoButton),
                                )
                            },
                        )
                        NewSettingsHelperText(
                            text = stringResource(R.string.widget_builder_camd_hint),
                        )
                    }
                } else if (isStandardBuiltIn) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        NewSettingsGroupTitle(title = stringResource(R.string.widget_builder_kind_standard))
                        val textScale = clampStandardWidgetTextScale(widget.fontScale)
                        NewSettingsSliderRow(
                            label = stringResource(R.string.widget_builder_media_text_size),
                            value = textScale,
                            valueText = "${(textScale * 100).roundToInt()}%",
                            valueRange = STANDARD_WIDGET_TEXT_SCALE_MIN..STANDARD_WIDGET_TEXT_SCALE_MAX,
                            steps = 27,
                            onValueChange = { next ->
                                val snapped = ((next * 20f).roundToInt() / 20f)
                                onUpdateWidget(
                                    widget.copy(fontScale = clampStandardWidgetTextScale(snapped)),
                                )
                            },
                        )
                    }
                } else if (isAppWidget) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        NewSettingsGroupTitle(title = stringResource(R.string.widget_builder_kind_app_widget))
                        NewSettingsHelperText(
                            text = "${widget.appWidgetProviderPackage} (${stringResource(R.string.widget_builder_desktop_only_badge)})",
                        )
                        NewSettingsSliderRow(
                            label = stringResource(R.string.launcher_grid_columns_label),
                            value = widget.defaultSpanX.toFloat(),
                            valueText = "${widget.defaultSpanX}",
                            valueRange = 1f..6f,
                            steps = 4,
                            onValueChange = { next ->
                                onUpdateWidget(widget.copy(defaultSpanX = next.roundToInt().coerceIn(1, 6)))
                            },
                        )
                        NewSettingsSliderRow(
                            label = stringResource(R.string.launcher_grid_rows_label),
                            value = widget.defaultSpanY.toFloat(),
                            valueText = "${widget.defaultSpanY}",
                            valueRange = 1f..6f,
                            steps = 4,
                            onValueChange = { next ->
                                onUpdateWidget(widget.copy(defaultSpanY = next.roundToInt().coerceIn(1, 6)))
                            },
                        )
                        NewSettingsSliderRow(
                            label = stringResource(R.string.widget_builder_app_widget_scale),
                            value = widget.appWidgetScale,
                            valueText = "${(widget.appWidgetScale * 100).roundToInt()}%",
                            valueRange = APP_WIDGET_SCALE_MIN..APP_WIDGET_SCALE_MAX,
                            steps = 25,
                            onValueChange = { next ->
                                onUpdateWidget(widget.copy(appWidgetScale = clampAppWidgetScale(next)))
                            },
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            listOf(0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f).forEach { preset ->
                                val isCurrent = kotlin.math.abs(widget.appWidgetScale - preset) < 0.01f
                                WidgetBuilderMiniActionPill(
                                    label = "${(preset * 100).roundToInt()}%",
                                    primary = isCurrent,
                                    onClick = {
                                        onUpdateWidget(widget.copy(appWidgetScale = clampAppWidgetScale(preset)))
                                    },
                                )
                            }
                        }

                        val systemDpi = LocalResources.current.displayMetrics.densityDpi
                            .coerceAtLeast(APP_WIDGET_DPI_MIN)
                        val sliderDpi = (
                            if (widget.appWidgetDpi == APP_WIDGET_DPI_AUTO) systemDpi else widget.appWidgetDpi
                            ).coerceIn(APP_WIDGET_DPI_MIN, APP_WIDGET_DPI_MAX).toFloat()
                        val dpiValueText = if (widget.appWidgetDpi == APP_WIDGET_DPI_AUTO) {
                            stringResource(R.string.widget_builder_app_widget_dpi_auto_value, systemDpi)
                        } else {
                            "${widget.appWidgetDpi} dpi"
                        }
                        NewSettingsSliderRow(
                            label = stringResource(R.string.widget_builder_app_widget_dpi),
                            value = sliderDpi,
                            valueText = dpiValueText,
                            valueRange = APP_WIDGET_DPI_MIN.toFloat()..APP_WIDGET_DPI_MAX.toFloat(),
                            steps = ((APP_WIDGET_DPI_MAX - APP_WIDGET_DPI_MIN) / APP_WIDGET_DPI_STEP) - 1,
                            onValueChange = { next ->
                                val snapped = ((next / APP_WIDGET_DPI_STEP).roundToInt() * APP_WIDGET_DPI_STEP)
                                onUpdateWidget(widget.copy(appWidgetDpi = clampAppWidgetDpi(snapped)))
                            },
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            APP_WIDGET_DPI_PRESETS.forEach { preset ->
                                val isCurrent = widget.appWidgetDpi == preset
                                val label = if (preset == APP_WIDGET_DPI_AUTO) {
                                    stringResource(R.string.widget_builder_app_widget_dpi_auto)
                                } else {
                                    "$preset"
                                }
                                WidgetBuilderMiniActionPill(
                                    label = label,
                                    primary = isCurrent,
                                    onClick = {
                                        onUpdateWidget(widget.copy(appWidgetDpi = clampAppWidgetDpi(preset)))
                                    },
                                )
                            }
                        }
                    }
                } else {
                    // Inspector tabs
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        WidgetBuilderInspectorTab.entries.forEach { tab ->
                            val selected = activeTab == tab
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(
                                        if (selected) NewSettingsDesign.AccentColor
                                        else NewSettingsDesign.resolvedSurfaceColor(),
                                    )
                                    .clickable(onClick = rememberWrappedOnClick { onSelectTab(tab) })
                                    .padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = stringResource(tab.titleRes),
                                    color = if (selected) NewSettingsDesign.OnAccentColor else NewSettingsDesign.TextSecondaryColor,
                                    fontSize = 15.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                )
                            }
                        }
                    }

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        when (activeTab) {
                            WidgetBuilderInspectorTab.GRID -> {
                                if (isListWidget) {
                                    NewSettingsHelperText(
                                        text = stringResource(R.string.widget_builder_list_hint),
                                    )
                                }
                                NewSettingsSliderRow(
                                    label = stringResource(
                                        if (isListWidget) {
                                            R.string.widget_builder_list_columns
                                        } else {
                                            R.string.widget_builder_grid_cols
                                        },
                                    ),
                                    value = widget.internalCols.toFloat(),
                                    valueText = "${widget.internalCols}",
                                    valueRange = 1f..6f,
                                    steps = 4,
                                    onValueChange = { next ->
                                        onUpdateWidget(widget.copy(internalCols = next.roundToInt().coerceIn(1, 6)))
                                    },
                                )
                                if (!isListWidget) {
                                    NewSettingsSliderRow(
                                        label = stringResource(R.string.widget_builder_grid_rows),
                                        value = widget.internalRows.toFloat(),
                                        valueText = "${widget.internalRows}",
                                        valueRange = 1f..6f,
                                        steps = 4,
                                        onValueChange = { next ->
                                            onUpdateWidget(widget.copy(internalRows = next.roundToInt().coerceIn(1, 6)))
                                        },
                                    )
                                }
                                NewSettingsSliderRow(
                                    label = "${stringResource(R.string.launcher_grid_columns_label)} (default)",
                                    value = widget.defaultSpanX.toFloat(),
                                    valueText = "${widget.defaultSpanX}",
                                    valueRange = 1f..6f,
                                    steps = 4,
                                    onValueChange = { next ->
                                        onUpdateWidget(widget.copy(defaultSpanX = next.roundToInt().coerceIn(1, 6)))
                                    },
                                )
                                NewSettingsSliderRow(
                                    label = "${stringResource(R.string.launcher_grid_rows_label)} (default)",
                                    value = widget.defaultSpanY.toFloat(),
                                    valueText = "${widget.defaultSpanY}",
                                    valueRange = 1f..6f,
                                    steps = 4,
                                    onValueChange = { next ->
                                        onUpdateWidget(widget.copy(defaultSpanY = next.roundToInt().coerceIn(1, 6)))
                                    },
                                )
                                NewSettingsToggleRow(
                                    label = stringResource(R.string.widget_builder_show_header),
                                    active = widget.showHeader,
                                    onClick = { onUpdateWidget(widget.copy(showHeader = !widget.showHeader)) },
                                )
                                NewSettingsSliderRow(
                                    label = stringResource(R.string.widget_builder_widget_padding),
                                    value = widget.paddingDp.toFloat(),
                                    valueText = "${widget.paddingDp}dp",
                                    valueRange = 2f..20f,
                                    steps = 17,
                                    onValueChange = { next ->
                                        onUpdateWidget(widget.copy(paddingDp = next.roundToInt().coerceIn(2, 20)))
                                    },
                                )
                            }

                            WidgetBuilderInspectorTab.BLOCKS -> {
                                WidgetBuilderBlocksInspector(
                                    widget = widget,
                                    selectedBlockId = selectedBlockId,
                                    onSelectBlock = onSelectBlock,
                                    onUpdateWidget = onUpdateWidget,
                                )
                            }

                            WidgetBuilderInspectorTab.STYLE -> {
                                NewSettingsOptionGroup(
                                    title = stringResource(R.string.widget_builder_bg_mode),
                                    options = listOf(
                                        NewSettingsOption(
                                            CustomWidgetBgMode.THEME_GLASS,
                                            stringResource(R.string.widget_builder_bg_theme_glass),
                                        ),
                                        NewSettingsOption(
                                            CustomWidgetBgMode.DARK_SOLID,
                                            stringResource(R.string.widget_builder_bg_dark_solid),
                                        ),
                                        NewSettingsOption(
                                            CustomWidgetBgMode.TRANSPARENT,
                                            stringResource(R.string.widget_builder_bg_transparent),
                                        ),
                                        NewSettingsOption(
                                            CustomWidgetBgMode.ACCENT_TINT,
                                            stringResource(R.string.widget_builder_bg_accent_tint),
                                        ),
                                    ),
                                    selectedValue = widget.bgMode,
                                    singleRowSegmented = false,
                                    onSelect = { nextBg -> onUpdateWidget(widget.copy(bgMode = nextBg)) },
                                )
                                NewSettingsSliderRow(
                                    label = stringResource(R.string.widget_builder_font_scale),
                                    value = widget.fontScale,
                                    valueText = "${(widget.fontScale * 100).roundToInt()}%",
                                    valueRange = 0.7f..1.5f,
                                    steps = 15,
                                    onValueChange = { next ->
                                        onUpdateWidget(widget.copy(fontScale = next))
                                    },
                                )
                                NewSettingsSliderRow(
                                    label = stringResource(R.string.widget_builder_icon_scale),
                                    value = widget.iconScale,
                                    valueText = "${(widget.iconScale * 100).roundToInt()}%",
                                    valueRange = 0.7f..1.5f,
                                    steps = 15,
                                    onValueChange = { next ->
                                        onUpdateWidget(widget.copy(iconScale = next))
                                    },
                                )
                                NewSettingsToggleRow(
                                    label = stringResource(R.string.widget_builder_show_border),
                                    active = widget.showBorder,
                                    onClick = { onUpdateWidget(widget.copy(showBorder = !widget.showBorder)) },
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
private fun WidgetBuilderBlocksInspector(
    widget: CustomWidgetSpec,
    selectedBlockId: String?,
    onSelectBlock: (String) -> Unit,
    onUpdateWidget: (CustomWidgetSpec) -> Unit,
) {
    val context = LocalContext.current
    val isListWidget = widget.kind == CustomWidgetKind.LIST
    if (widget.blocks.isEmpty()) {
        NewSettingsHelperText(text = stringResource(R.string.widget_builder_block_empty))
        return
    }
    if (isListWidget) {
        NewSettingsHelperText(text = stringResource(R.string.widget_builder_list_hint))
    }
    if (LauncherTripReportExport.isTripReportWidget(widget)) {
        NewSettingsToggleRow(
            label = stringResource(R.string.widget_builder_trip_report_reset_daily_title),
            description = stringResource(R.string.widget_builder_trip_report_reset_daily_desc),
            active = widget.tripReportResetMode == TripReportResetMode.END_OF_DAY,
            onClick = {
                val nextMode = if (widget.tripReportResetMode == TripReportResetMode.END_OF_DAY) {
                    TripReportResetMode.MANUAL
                } else {
                    TripReportResetMode.END_OF_DAY
                }
                onUpdateWidget(widget.copy(tripReportResetMode = nextMode))
            },
        )
        NewSettingsToggleRow(
            label = stringResource(R.string.widget_builder_trip_report_reset_monthly_title),
            description = stringResource(R.string.widget_builder_trip_report_reset_monthly_desc),
            active = widget.tripReportResetMode == TripReportResetMode.END_OF_MONTH,
            onClick = {
                val nextMode = if (widget.tripReportResetMode == TripReportResetMode.END_OF_MONTH) {
                    TripReportResetMode.MANUAL
                } else {
                    TripReportResetMode.END_OF_MONTH
                }
                onUpdateWidget(widget.copy(tripReportResetMode = nextMode))
            },
        )
        if (widget.tripReportResetMode == TripReportResetMode.MANUAL) {
            NewSettingsHelperText(
                text = stringResource(R.string.widget_builder_trip_report_reset_manual_hint),
            )
        }
    }

    val activeBlock = widget.blocks.firstOrNull { it.id == selectedBlockId } ?: widget.blocks.first()
    val activeIdx = widget.blocks.indexOfFirst { it.id == activeBlock.id }.coerceAtLeast(0)

    // Quick block selector strip
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        widget.blocks.forEachIndexed { idx, block ->
            val isSel = block.id == activeBlock.id
            val label = resolveWidgetBlockDisplayLabel(context, block)
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(
                        if (isSel) NewSettingsDesign.AccentColor
                        else NewSettingsDesign.resolvedSurfaceColor(),
                    )
                    .clickable(onClick = rememberWrappedOnClick { onSelectBlock(block.id) })
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            ) {
                Text(
                    text = "${idx + 1}. $label",
                    color = if (isSel) NewSettingsDesign.OnAccentColor else NewSettingsDesign.TextSecondaryColor,
                    fontSize = 13.sp,
                    fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }

    val replaceBlock: (CustomWidgetBlockSpec) -> Unit = { updatedBlock ->
        val updatedList = widget.blocks.map { if (it.id == updatedBlock.id) updatedBlock else it }
        onUpdateWidget(widget.copy(blocks = updatedList))
    }

    // Reorder + Delete row
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(
            onClick = {
                if (activeIdx > 0) {
                    val mutable = widget.blocks.toMutableList()
                    val moved = mutable.removeAt(activeIdx)
                    mutable.add(activeIdx - 1, moved)
                    onUpdateWidget(widget.copy(blocks = mutable))
                }
            },
            enabled = activeIdx > 0,
            modifier = Modifier
                .clip(RoundedCornerShape(10.dp))
                .background(NewSettingsDesign.resolvedSurfaceColor()),
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                contentDescription = null,
                tint = if (activeIdx > 0) NewSettingsDesign.TextPrimaryColor else NewSettingsDesign.TextMutedColor,
            )
        }
        IconButton(
            onClick = {
                if (activeIdx < widget.blocks.lastIndex) {
                    val mutable = widget.blocks.toMutableList()
                    val moved = mutable.removeAt(activeIdx)
                    mutable.add(activeIdx + 1, moved)
                    onUpdateWidget(widget.copy(blocks = mutable))
                }
            },
            enabled = activeIdx < widget.blocks.lastIndex,
            modifier = Modifier
                .clip(RoundedCornerShape(10.dp))
                .background(NewSettingsDesign.resolvedSurfaceColor()),
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = if (activeIdx < widget.blocks.lastIndex) NewSettingsDesign.TextPrimaryColor else NewSettingsDesign.TextMutedColor,
            )
        }
        Spacer(modifier = Modifier.weight(1f))
        WidgetBuilderMiniActionPill(
            label = stringResource(R.string.widget_builder_delete),
            primary = false,
            danger = true,
            onClick = {
                val filtered = widget.blocks.filterNot { it.id == activeBlock.id }
                onUpdateWidget(widget.copy(blocks = filtered))
                filtered.firstOrNull()?.let { onSelectBlock(it.id) }
            },
        )
    }

    // colSpan
    if (!isListWidget && widget.internalCols > 1) {
        NewSettingsOptionGroup(
            title = stringResource(R.string.widget_builder_block_span),
            options = (1..widget.internalCols).map { span ->
                NewSettingsOption(span, "$span/${widget.internalCols}")
            },
            selectedValue = activeBlock.colSpan.coerceIn(1, widget.internalCols),
            singleRowSegmented = true,
            onSelect = { span -> replaceBlock(activeBlock.copy(colSpan = span)) },
        )
    }

    // Block style
    if (!isListWidget) {
        NewSettingsOptionGroup(
            title = stringResource(R.string.widget_builder_block_style),
            options = listOf(
                NewSettingsOption(CustomWidgetBlockStyle.AUTO, stringResource(R.string.widget_style_auto)),
                NewSettingsOption(CustomWidgetBlockStyle.COMPACT, stringResource(R.string.widget_style_compact)),
                NewSettingsOption(CustomWidgetBlockStyle.VALUE_LARGE, stringResource(R.string.widget_style_large)),
                NewSettingsOption(CustomWidgetBlockStyle.PROGRESS, stringResource(R.string.widget_style_progress)),
                NewSettingsOption(CustomWidgetBlockStyle.PILL_BUTTON, stringResource(R.string.widget_style_pill)),
                NewSettingsOption(CustomWidgetBlockStyle.SLIDER, stringResource(R.string.widget_style_slider)),
            ),
            selectedValue = activeBlock.style,
            singleRowSegmented = false,
            onSelect = { nextStyle -> replaceBlock(activeBlock.copy(style = nextStyle)) },
        )
    }

    // Custom label
    var customLabelInput by remember(activeBlock.id, activeBlock.customLabel) {
        mutableStateOf(activeBlock.customLabel)
    }
    OutlinedTextField(
        value = customLabelInput,
        onValueChange = { next ->
            customLabelInput = next
            replaceBlock(activeBlock.copy(customLabel = next))
        },
        singleLine = true,
        label = { Text(stringResource(R.string.widget_builder_block_label_custom)) },
        placeholder = { Text(stringResource(R.string.widget_builder_block_label_hint)) },
        colors = widgetBuilderTextFieldColors(),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp),
    )

    // Macro steps editor if MACRO block
    if (activeBlock.type == CustomWidgetBlockType.MACRO) {
        var showAddMacroStep by remember { mutableStateOf(false) }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(NewSettingsDesign.resolvedSurfaceColor())
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = stringResource(R.string.widget_builder_macro_actions, activeBlock.macroActions.size),
                color = NewSettingsDesign.TextPrimaryColor,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
            )
            activeBlock.macroActions.forEachIndexed { idx, actionKey ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "${idx + 1}. ${quickControlDisplayTitle(context, actionKey)}",
                        color = NewSettingsDesign.TextSecondaryColor,
                        fontSize = 14.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(
                        onClick = {
                            val nextSteps = activeBlock.macroActions.toMutableList().apply { removeAt(idx) }
                            replaceBlock(activeBlock.copy(macroActions = nextSteps))
                        },
                        modifier = Modifier.size(30.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Delete,
                            contentDescription = stringResource(R.string.widget_builder_delete),
                            tint = NewSettingsDesign.DangerColor,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
            WidgetBuilderMiniActionPill(
                label = stringResource(R.string.widget_builder_macro_add_action),
                primary = false,
                onClick = { showAddMacroStep = true },
            )
        }

        if (showAddMacroStep) {
            MacroActionStepPickerDialog(
                onDismiss = { showAddMacroStep = false },
                onPickAction = { actionKey ->
                    replaceBlock(activeBlock.copy(macroActions = activeBlock.macroActions + actionKey))
                    showAddMacroStep = false
                },
            )
        }
    }
}

@Composable
private fun resolveWidgetBlockDisplayLabel(context: Context, block: CustomWidgetBlockSpec): String {
    if (block.customLabel.isNotBlank()) return block.customLabel
    return when (block.type) {
        CustomWidgetBlockType.METRIC -> CustomWidgetMetricCatalog.find(block.key)?.let { context.getString(it.shortLabelRes) } ?: block.key
        CustomWidgetBlockType.ACTION -> quickControlDisplayTitle(context, block.key)
        CustomWidgetBlockType.TPMS_QUAD -> context.getString(R.string.widget_block_tpms_quad_title)
        CustomWidgetBlockType.CLOCK_DATE -> context.getString(R.string.widget_block_clock_date_title)
        CustomWidgetBlockType.MACRO -> context.getString(R.string.widget_block_macro_default_title)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WidgetBlockPickerDialog(
    onDismiss: () -> Unit,
    onAddBlock: (CustomWidgetBlockSpec) -> Unit,
    listMode: Boolean = false,
) {
    val context = LocalContext.current
    var selectedTab by remember { mutableStateOf(WidgetBlockPickerTab.METRICS) }

    val settingsManager = remember(context) { SettingsManager(context) }
    val settingsViewModel = remember(context) {
        SettingsViewModelFactory(settingsManager).create(SettingsViewModel::class.java)
    }
    val iconRevision by settingsViewModel.launcherAppIconRevision.collectAsStateWithLifecycle()
    val visibleApps = rememberLaunchableAppEntries(settingsViewModel, iconRevision)
    val priority = remember(context) { LauncherOemAppSort.loadPriorityPackages(context) }
    val sortedApps = remember(visibleApps, priority) { LauncherOemAppSort.sortEntries(visibleApps, priority) }
    val splitPresets = remember(context) { LauncherSplitPresetStore.loadPresets(context) }
    val tbmRepository = remember(context) { TbmRepositoryProvider.get(context) }
    val tbmAutomations by tbmRepository.automations.collectAsStateWithLifecycle()
    val destPresetsRev by LauncherDestinationPresetStore.revisionFlow.collectAsStateWithLifecycle()
    val phonePresetsRev by LauncherPhonePresetStore.revisionFlow.collectAsStateWithLifecycle()
    val destinationPresets = remember(context, destPresetsRev) {
        LauncherDestinationPresetStore.loadPresets(context)
    }
    val phonePresets = remember(context, phonePresetsRev) {
        LauncherPhonePresetStore.loadPresets(context)
    }

    LaunchedEffect(Unit) {
        tbmRepository.refreshAutomations()
    }

    var macroTitle by remember { mutableStateOf("") }
    val macroSteps = remember { mutableStateListOf<String>() }
    var showMacroStepPicker by remember { mutableStateOf(false) }

    if (showMacroStepPicker) {
        MacroActionStepPickerDialog(
            onDismiss = { showMacroStepPicker = false },
            onPickAction = { key ->
                macroSteps.add(key)
                showMacroStepPicker = false
            },
        )
    }

    val availableTabs = remember(splitPresets, tbmAutomations, sortedApps, listMode) {
        if (listMode) {
            listOf(WidgetBlockPickerTab.METRICS)
        } else {
            buildList {
                add(WidgetBlockPickerTab.METRICS)
                add(WidgetBlockPickerTab.VEHICLE)
                add(WidgetBlockPickerTab.CLIMATE)
                add(WidgetBlockPickerTab.SYSTEM)
                add(WidgetBlockPickerTab.PROFILES_AND_TRIPS)
                add(WidgetBlockPickerTab.CONTACTS)
                if (splitPresets.isNotEmpty()) add(WidgetBlockPickerTab.SPLITS)
                if (tbmAutomations.isNotEmpty()) add(WidgetBlockPickerTab.TBM)
                if (sortedApps.isNotEmpty()) add(WidgetBlockPickerTab.APPS)
                add(WidgetBlockPickerTab.MACRO)
            }
        }
    }
    val effectiveTab = if (selectedTab in availableTabs) selectedTab else WidgetBlockPickerTab.METRICS

    val newBlockId: () -> String = { "blk_${System.currentTimeMillis() % 1000000}" }

    val scale = 1.3f
    val cardCorner = (10f * scale).dp
    val cardPadH = (12f * scale).dp
    val cardPadV = (10f * scale).dp
    val itemTitleSize = (14f * scale).sp
    val itemSubtitleSize = (11f * scale).sp
    val catTitleSize = (13f * scale).sp
    val addIconSize = (18f * scale).dp
    val gridSpacing = 10.dp
    val gridColumns = GridCells.Adaptive(minSize = 180.dp)
    val isDark = LauncherThemeState.darkTheme

    @Composable
    fun ControlCategoryGrid(
        category: QuickControlCategory,
        modifier: Modifier = Modifier,
        includeClockDate: Boolean = false,
    ) {
        val ctrls = remember(category) {
            QUICK_CONTROL_CATALOG.filter { item -> item.category == category }
        }
        LazyVerticalGrid(
            columns = gridColumns,
            modifier = modifier,
            horizontalArrangement = Arrangement.spacedBy(gridSpacing),
            verticalArrangement = Arrangement.spacedBy(gridSpacing),
            contentPadding = PaddingValues(bottom = gridSpacing),
        ) {
            if (includeClockDate) {
                item(key = "sys_clock_date") {
                    WidgetPickerCard(
                        title = stringResource(R.string.widget_block_clock_date_title),
                        isDark = isDark,
                        onClick = {
                            onAddBlock(
                                CustomWidgetBlockSpec(
                                    id = newBlockId(),
                                    type = CustomWidgetBlockType.CLOCK_DATE,
                                    key = "clock_date",
                                    colSpan = 2,
                                ),
                            )
                        },
                        leadingIcon = {
                            Icon(
                                painter = painterResource(R.drawable.ic_destination_clock),
                                contentDescription = null,
                                tint = if (isDark) Color.White else Color(0xFF374151),
                                modifier = Modifier.size(30.dp),
                            )
                        },
                    )
                }
            }
            gridItems(ctrls, key = { "c_${it.actionKey}" }) { item ->
                val hasIcon = remember(context, item.actionKey) {
                    quickControlHasIcon(context, item.actionKey)
                }
                WidgetPickerCard(
                    title = stringResource(item.titleRes),
                    isDark = isDark,
                    onClick = {
                        onAddBlock(
                            CustomWidgetBlockSpec(
                                id = newBlockId(),
                                type = CustomWidgetBlockType.ACTION,
                                key = item.actionKey,
                                style = if (item.isSliderOrStepper) {
                                    CustomWidgetBlockStyle.SLIDER
                                } else {
                                    CustomWidgetBlockStyle.AUTO
                                },
                            ),
                        )
                    },
                    leadingIcon = if (hasIcon) {
                        {
                            QuickControlActionIcon(
                                actionKey = item.actionKey,
                                state = ResolvedQuickControlState(
                                    isActive = false,
                                    activeColor = LauncherColors.AccentCyan,
                                ),
                                isDark = isDark,
                                modifier = Modifier.size(32.dp),
                            )
                        }
                    } else {
                        null
                    },
                )
            }
        }
    }

    LauncherDarkAlertDialog(
        onDismissRequest = onDismiss,
        maxWidth = 676.dp,
        modifier = Modifier.fillMaxWidth(0.95f),
        title = {
            Text(
                text = stringResource(R.string.widget_builder_picker_title),
                fontSize = 21.sp,
                fontWeight = FontWeight.SemiBold,
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 442.dp, max = 650.dp),
                verticalArrangement = Arrangement.spacedBy(13.dp),
            ) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    availableTabs.forEach { tab ->
                        val isSel = effectiveTab == tab
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(cardCorner))
                                .background(
                                    if (isSel) LauncherColors.AccentCyan else LauncherColors.CardDark,
                                )
                                .clickable { selectedTab = tab }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = stringResource(tab.titleRes),
                                color = if (isSel) LauncherColors.CanvasDark else LauncherColors.TextPrimary,
                                fontSize = 16.sp,
                                fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                when (effectiveTab) {
                    WidgetBlockPickerTab.METRICS -> {
                        LazyVerticalGrid(
                            columns = gridColumns,
                            modifier = Modifier.weight(1f),
                            horizontalArrangement = Arrangement.spacedBy(gridSpacing),
                            verticalArrangement = Arrangement.spacedBy(gridSpacing),
                            contentPadding = PaddingValues(bottom = gridSpacing),
                        ) {
                            if (listMode) {
                                item(key = "list_clock_date") {
                                    WidgetPickerCard(
                                        title = stringResource(R.string.widget_block_clock_date_title),
                                        isDark = isDark,
                                        onClick = {
                                            onAddBlock(
                                                CustomWidgetBlockSpec(
                                                    id = newBlockId(),
                                                    type = CustomWidgetBlockType.CLOCK_DATE,
                                                    key = "clock_date",
                                                    colSpan = 1,
                                                ),
                                            )
                                        },
                                        leadingIcon = {
                                            Icon(
                                                painter = painterResource(R.drawable.ic_destination_clock),
                                                contentDescription = null,
                                                tint = if (isDark) Color.White else Color(0xFF374151),
                                                modifier = Modifier.size(30.dp),
                                            )
                                        },
                                    )
                                }
                            }
                            CustomWidgetMetricCategory.entries.forEach { cat ->
                                val itemsInCat = CustomWidgetMetricCatalog.metrics.filter { m ->
                                    m.category == cat
                                }
                                if (itemsInCat.isNotEmpty()) {
                                    item(
                                        key = "cat_${cat.name}",
                                        span = { GridItemSpan(maxLineSpan) },
                                    ) {
                                        Text(
                                            text = stringResource(cat.titleRes),
                                            color = LauncherColors.AccentCyan,
                                            fontSize = catTitleSize,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(top = 6.dp),
                                        )
                                    }
                                    gridItems(itemsInCat, key = { "m_${it.key}" }) { m ->
                                        WidgetPickerCard(
                                            title = stringResource(m.titleRes),
                                            subtitle = if (m.resetActionKey != null) {
                                                stringResource(R.string.widget_builder_reset_hint)
                                            } else {
                                                null
                                            },
                                            isDark = isDark,
                                            onClick = {
                                                onAddBlock(
                                                    CustomWidgetBlockSpec(
                                                        id = newBlockId(),
                                                        type = CustomWidgetBlockType.METRIC,
                                                        key = m.key,
                                                    ),
                                                )
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }

                    WidgetBlockPickerTab.VEHICLE -> ControlCategoryGrid(QuickControlCategory.VEHICLE, modifier = Modifier.weight(1f))
                    WidgetBlockPickerTab.CLIMATE -> ControlCategoryGrid(QuickControlCategory.CLIMATE, modifier = Modifier.weight(1f))
                    WidgetBlockPickerTab.SYSTEM -> ControlCategoryGrid(QuickControlCategory.SYSTEM, modifier = Modifier.weight(1f), includeClockDate = true)
                    WidgetBlockPickerTab.PROFILES_AND_TRIPS -> ControlCategoryGrid(QuickControlCategory.PROFILES_AND_TRIPS, modifier = Modifier.weight(1f))

                    WidgetBlockPickerTab.CONTACTS -> {
                        LazyVerticalGrid(
                            columns = gridColumns,
                            modifier = Modifier.weight(1f),
                            horizontalArrangement = Arrangement.spacedBy(gridSpacing),
                            verticalArrangement = Arrangement.spacedBy(gridSpacing),
                            contentPadding = PaddingValues(bottom = gridSpacing),
                        ) {
                            if (destinationPresets.isNotEmpty()) {
                                item(
                                    key = "ccat_dest_presets",
                                    span = { GridItemSpan(maxLineSpan) },
                                ) {
                                    Text(
                                        text = stringResource(R.string.widget_builder_contacts_destinations),
                                        color = LauncherColors.AccentCyan,
                                        fontSize = catTitleSize,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(top = 6.dp),
                                    )
                                }
                                gridItems(destinationPresets, key = { "dst_${it.id}" }) { preset ->
                                    WidgetPickerCard(
                                        title = preset.title,
                                        subtitle = preset.url,
                                        isDark = isDark,
                                        onClick = {
                                            onAddBlock(
                                                CustomWidgetBlockSpec(
                                                    id = newBlockId(),
                                                    type = CustomWidgetBlockType.ACTION,
                                                    key = destinationPresetActionKey(preset.id),
                                                ),
                                            )
                                        },
                                        leadingIcon = {
                                            Icon(
                                                painter = painterResource(destinationIconRes(preset.iconName)),
                                                contentDescription = null,
                                                tint = destinationContentColor(preset.colorHue, isDark),
                                                modifier = Modifier.size(30.dp),
                                            )
                                        },
                                    )
                                }
                            }

                            if (phonePresets.isNotEmpty()) {
                                item(
                                    key = "ccat_phone_presets",
                                    span = { GridItemSpan(maxLineSpan) },
                                ) {
                                    Text(
                                        text = stringResource(R.string.widget_builder_contacts_phones),
                                        color = LauncherColors.AccentCyan,
                                        fontSize = catTitleSize,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(top = 6.dp),
                                    )
                                }
                                gridItems(phonePresets, key = { "ph_${it.id}" }) { preset ->
                                    WidgetPickerCard(
                                        title = preset.name,
                                        subtitle = preset.number,
                                        isDark = isDark,
                                        onClick = {
                                            onAddBlock(
                                                CustomWidgetBlockSpec(
                                                    id = newBlockId(),
                                                    type = CustomWidgetBlockType.ACTION,
                                                    key = phonePresetActionKey(preset.id),
                                                ),
                                            )
                                        },
                                        leadingIcon = {
                                            Icon(
                                                painter = painterResource(phoneIconRes(preset.iconName)),
                                                contentDescription = null,
                                                tint = destinationContentColor(preset.colorHue, isDark),
                                                modifier = Modifier.size(30.dp),
                                            )
                                        },
                                    )
                                }
                            }

                            item(
                                key = "ccat_contacts_link",
                                span = { GridItemSpan(maxLineSpan) },
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(cardCorner))
                                        .background(LauncherColors.AccentCyan.copy(alpha = 0.14f))
                                        .border(
                                            1.dp,
                                            LauncherColors.AccentCyan.copy(alpha = 0.45f),
                                            RoundedCornerShape(cardCorner),
                                        )
                                        .clickable {
                                            onDismiss()
                                            openContactsSettings(context)
                                        }
                                        .padding(horizontal = cardPadH, vertical = cardPadV),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = if (destinationPresets.isEmpty() && phonePresets.isEmpty()) {
                                            stringResource(R.string.widget_builder_contacts_empty_hint)
                                        } else {
                                            stringResource(R.string.contacts_open_settings_action)
                                        },
                                        color = LauncherColors.AccentCyan,
                                        fontSize = catTitleSize,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }
                    }

                    WidgetBlockPickerTab.SPLITS -> {
                        LazyVerticalGrid(
                            columns = gridColumns,
                            modifier = Modifier.weight(1f),
                            horizontalArrangement = Arrangement.spacedBy(gridSpacing),
                            verticalArrangement = Arrangement.spacedBy(gridSpacing),
                            contentPadding = PaddingValues(bottom = gridSpacing),
                        ) {
                            gridItems(splitPresets, key = { "sp_${it.id}" }) { preset ->
                                WidgetPickerCard(
                                    title = preset.name,
                                    isDark = isDark,
                                    onClick = {
                                        onAddBlock(
                                            CustomWidgetBlockSpec(
                                                id = newBlockId(),
                                                type = CustomWidgetBlockType.ACTION,
                                                key = "split:${preset.id}",
                                                customLabel = preset.name,
                                            ),
                                        )
                                    },
                                )
                            }
                        }
                    }

                    WidgetBlockPickerTab.TBM -> {
                        LazyVerticalGrid(
                            columns = gridColumns,
                            modifier = Modifier.weight(1f),
                            horizontalArrangement = Arrangement.spacedBy(gridSpacing),
                            verticalArrangement = Arrangement.spacedBy(gridSpacing),
                            contentPadding = PaddingValues(bottom = gridSpacing),
                        ) {
                            gridItems(tbmAutomations, key = { "tbm_${it.id}" }) { auto ->
                                WidgetPickerCard(
                                    title = auto.name,
                                    isDark = isDark,
                                    onClick = {
                                        onAddBlock(
                                            CustomWidgetBlockSpec(
                                                id = newBlockId(),
                                                type = CustomWidgetBlockType.ACTION,
                                                key = "tbm_auto:${auto.id}:${auto.name}",
                                                customLabel = auto.name,
                                            ),
                                        )
                                    },
                                )
                            }
                        }
                    }

                    WidgetBlockPickerTab.APPS -> {
                        LazyVerticalGrid(
                            columns = gridColumns,
                            modifier = Modifier.weight(1f),
                            horizontalArrangement = Arrangement.spacedBy(gridSpacing),
                            verticalArrangement = Arrangement.spacedBy(gridSpacing),
                            contentPadding = PaddingValues(bottom = gridSpacing),
                        ) {
                            gridItems(sortedApps, key = { "app_${it.packageName}" }) { app ->
                                WidgetPickerCard(
                                    title = app.label,
                                    isDark = isDark,
                                    onClick = {
                                        onAddBlock(
                                            CustomWidgetBlockSpec(
                                                id = newBlockId(),
                                                type = CustomWidgetBlockType.ACTION,
                                                key = "app:${app.packageName}",
                                                customLabel = app.label,
                                            ),
                                        )
                                    },
                                    leadingIcon = if (app.icon != null) {
                                        {
                                            Image(
                                                bitmap = app.icon,
                                                contentDescription = app.label,
                                                modifier = Modifier.size(34.dp),
                                                contentScale = ContentScale.Fit,
                                            )
                                        }
                                    } else {
                                        null
                                    },
                                )
                            }
                        }
                    }

                    WidgetBlockPickerTab.MACRO -> {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(13.dp),
                        ) {
                            OutlinedTextField(
                                value = macroTitle,
                                onValueChange = { macroTitle = it },
                                singleLine = true,
                                textStyle = LocalTextStyle.current.copy(fontSize = itemTitleSize),
                                label = { Text(stringResource(R.string.widget_builder_macro_title), fontSize = 16.sp) },
                                placeholder = { Text(stringResource(R.string.widget_block_macro_default_title), fontSize = itemTitleSize) },
                                colors = widgetBuilderTextFieldColors(),
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Text(
                                text = stringResource(R.string.widget_builder_macro_actions, macroSteps.size),
                                color = LauncherColors.TextSecondary,
                                fontSize = catTitleSize,
                                fontWeight = FontWeight.SemiBold,
                            )
                            macroSteps.forEachIndexed { idx, actionKey ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(cardCorner))
                                        .background(LauncherColors.CardDark)
                                        .padding(horizontal = cardPadH, vertical = 10.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "${idx + 1}. ${quickControlDisplayTitle(context, actionKey)}",
                                        color = LauncherColors.TextPrimary,
                                        fontSize = itemTitleSize,
                                        modifier = Modifier.weight(1f),
                                    )
                                    IconButton(
                                        onClick = { macroSteps.removeAt(idx) },
                                        modifier = Modifier.size(36.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Delete,
                                            contentDescription = null,
                                            tint = LauncherColors.WarningRed,
                                            modifier = Modifier.size(21.dp),
                                        )
                                    }
                                }
                            }
                            WidgetBuilderMiniActionPill(
                                label = stringResource(R.string.widget_builder_macro_add_action),
                                primary = false,
                                scale = scale,
                                onClick = { showMacroStepPicker = true },
                            )
                            if (macroSteps.isNotEmpty()) {
                                WidgetBuilderMiniActionPill(
                                    label = stringResource(R.string.widget_builder_macro_create_btn),
                                    primary = true,
                                    scale = scale,
                                    onClick = {
                                        onAddBlock(
                                            CustomWidgetBlockSpec(
                                                id = newBlockId(),
                                                type = CustomWidgetBlockType.MACRO,
                                                key = "macro_${System.currentTimeMillis() % 10000}",
                                                customLabel = macroTitle.trim(),
                                                style = CustomWidgetBlockStyle.PILL_BUTTON,
                                                macroActions = macroSteps.toList(),
                                            ),
                                        )
                                    },
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel), fontSize = 18.sp)
            }
        },
    )
}

@Composable
private fun WidgetPickerCard(
    title: String,
    isDark: Boolean,
    onClick: () -> Unit,
    subtitle: String? = null,
    leadingIcon: (@Composable () -> Unit)? = null,
) {
    val shape = RoundedCornerShape(18.dp)
    val borderColor = if (isDark) Color.White.copy(alpha = 0.12f) else Color.Black.copy(alpha = 0.08f)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 90.dp)
            .clip(shape)
            .background(LauncherColors.CardDark)
            .border(1.dp, borderColor, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .size(24.dp)
                .background(LauncherColors.AccentCyan.copy(alpha = 0.16f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Filled.Add,
                contentDescription = null,
                tint = LauncherColors.AccentCyan,
                modifier = Modifier.size(15.dp),
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.CenterStart)
                .padding(end = 26.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (leadingIcon != null) {
                Box(
                    modifier = Modifier.size(34.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    leadingIcon()
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = title,
                    color = LauncherColors.TextPrimary,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Start,
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        color = LauncherColors.TextMuted,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

private fun quickControlHasIcon(context: Context, actionKey: String): Boolean {
    if (actionKey in setOf(
            "brightness",
            "vol_media",
            "vol_phone",
            "vol_navi",
            "vol_voice",
            "headrest_speaker",
            "hvac_fan_speed",
            "adas_dist",
            "smart_acc",
            "headlights",
            "mirror_fold",
            "screen_off",
            "hvac_fan_direction",
            "hvac_recirc",
            "recirc",
            "hvac_pm25",
            "hvac_custom_mode",
        )
    ) {
        return true
    }
    if (actionKey.startsWith("seat_heat_") ||
        actionKey.startsWith("seat_vent_") ||
        actionKey.startsWith("drv_profile_")
    ) {
        return true
    }
    val resName = quickControlIconResName(actionKey) ?: return false
    return context.resources.getIdentifier(resName, "drawable", context.packageName) != 0
}

@Composable
private fun MacroActionStepPickerDialog(
    onDismiss: () -> Unit,
    onPickAction: (String) -> Unit,
) {
    val context = LocalContext.current
    val destPresetsRev by LauncherDestinationPresetStore.revisionFlow.collectAsStateWithLifecycle()
    val phonePresetsRev by LauncherPhonePresetStore.revisionFlow.collectAsStateWithLifecycle()
    val destinationPresets = remember(context, destPresetsRev) {
        LauncherDestinationPresetStore.loadPresets(context)
    }
    val phonePresets = remember(context, phonePresetsRev) {
        LauncherPhonePresetStore.loadPresets(context)
    }

    LauncherDarkAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.widget_builder_macro_add_action)) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 260.dp, max = 420.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    val items = QUICK_CONTROL_CATALOG.filter { !it.isSliderOrStepper }
                    items(items, key = { it.actionKey }) { item ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(LauncherColors.CardDark)
                                .clickable { onPickAction(item.actionKey) }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stringResource(item.titleRes),
                                color = LauncherColors.TextPrimary,
                                fontSize = 14.sp,
                                modifier = Modifier.weight(1f),
                            )
                            Icon(Icons.Filled.Add, contentDescription = null, tint = LauncherColors.AccentCyan, modifier = Modifier.size(18.dp))
                        }
                    }
                    if (destinationPresets.isNotEmpty()) {
                        item(key = "macro_cat_dest") {
                            Text(
                                text = stringResource(R.string.widget_builder_contacts_destinations),
                                color = LauncherColors.AccentCyan,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                        items(destinationPresets, key = { "mdst_${it.id}" }) { preset ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(LauncherColors.CardDark)
                                    .clickable { onPickAction(destinationPresetActionKey(preset.id)) }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = preset.title,
                                    color = LauncherColors.TextPrimary,
                                    fontSize = 14.sp,
                                    modifier = Modifier.weight(1f),
                                )
                                Icon(Icons.Filled.Add, contentDescription = null, tint = LauncherColors.AccentCyan, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                    if (phonePresets.isNotEmpty()) {
                        item(key = "macro_cat_phone") {
                            Text(
                                text = stringResource(R.string.widget_builder_contacts_phones),
                                color = LauncherColors.AccentCyan,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                        items(phonePresets, key = { "mph_${it.id}" }) { preset ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(LauncherColors.CardDark)
                                    .clickable { onPickAction(phonePresetActionKey(preset.id)) }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "${preset.name} (${preset.number})",
                                    color = LauncherColors.TextPrimary,
                                    fontSize = 14.sp,
                                    modifier = Modifier.weight(1f),
                                )
                                Icon(Icons.Filled.Add, contentDescription = null, tint = LauncherColors.AccentCyan, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}

@Composable
internal fun LauncherAppWidgetPickerDialog(
    visible: Boolean,
    onDismiss: () -> Unit,
    onPicked: (CustomWidgetSpec) -> Unit,
) {
    if (!visible) return
    val context = LocalContext.current
    var search by remember { mutableStateOf("") }
    var isBinding by remember { mutableStateOf(false) }

    val providersState by produceState<List<InstalledAppWidgetEntry>?>(initialValue = null, visible) {
        value = withContext(Dispatchers.IO) {
            LauncherAppWidgetManager.getInstalledProviders(context)
        }
    }
    val gridCols = remember(context) { LauncherAppConfigStore.gridColumns(context) }

    LauncherDarkAlertDialog(
        onDismissRequest = { if (!isBinding) onDismiss() },
        title = { Text(stringResource(R.string.widget_builder_app_widget_picker_title)) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 320.dp, max = 500.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = search,
                    onValueChange = { search = it },
                    singleLine = true,
                    leadingIcon = {
                        Icon(Icons.Filled.Search, contentDescription = null, tint = LauncherColors.TextMuted)
                    },
                    placeholder = { Text(stringResource(R.string.widget_builder_app_widget_search)) },
                    colors = widgetBuilderTextFieldColors(),
                    modifier = Modifier.fillMaxWidth(),
                )

                val list = providersState
                when {
                    list == null -> {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                            contentAlignment = Alignment.Center,
                        ) {
                            CircularProgressIndicator(color = LauncherColors.AccentCyan)
                        }
                    }
                    list.isEmpty() -> {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = stringResource(R.string.widget_builder_app_widget_empty),
                                color = LauncherColors.TextMuted,
                                fontSize = 14.sp,
                            )
                        }
                    }
                    else -> {
                        val q = search.trim().lowercase()
                        val filtered = remember(list, q) {
                            if (q.isEmpty()) list
                            else list.filter {
                                it.widgetLabel.lowercase().contains(q) ||
                                    it.appLabel.lowercase().contains(q) ||
                                    it.packageName.lowercase().contains(q)
                            }
                        }
                        LazyColumn(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            contentPadding = PaddingValues(bottom = 8.dp),
                        ) {
                            items(
                                items = filtered,
                                key = { "${it.packageName}/${it.className}" },
                            ) { entry ->
                                val (sugX, sugY) = remember(entry, gridCols) {
                                    LauncherAppWidgetManager.calculateSuggestedSpan(
                                        minWidthDp = entry.minWidthDp,
                                        minHeightDp = entry.minHeightDp,
                                        maxCols = gridCols.coerceAtLeast(1),
                                    )
                                }
                                val previewBitmap = rememberAppWidgetPreviewBitmap(context, entry)

                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(LauncherColors.CardDark)
                                        .clickable(enabled = !isBinding) {
                                            isBinding = true
                                            LauncherAppWidgetManager.bindFromSettingsOrDesktop(
                                                context = context,
                                                entry = entry,
                                            ) { boundId ->
                                                isBinding = false
                                                if (boundId != null && boundId > 0) {
                                                    val now = System.currentTimeMillis()
                                                    val spec = CustomWidgetSpec(
                                                        id = LauncherCustomWidgetStore.newId(),
                                                        name = entry.widgetLabel.ifBlank { entry.appLabel },
                                                        kind = CustomWidgetKind.APP_WIDGET,
                                                        defaultSpanX = sugX,
                                                        defaultSpanY = sugY,
                                                        internalCols = 1,
                                                        internalRows = 1,
                                                        showHeader = false,
                                                        appWidgetId = boundId,
                                                        appWidgetProviderPackage = entry.packageName,
                                                        appWidgetProviderClass = entry.className,
                                                        createdAtMs = now,
                                                        updatedAtMs = now,
                                                    )
                                                    val saved = LauncherCustomWidgetStore.upsertWidget(context, spec)
                                                    onPicked(saved)
                                                } else {
                                                    Toast.makeText(
                                                        context,
                                                        R.string.widget_builder_app_widget_bind_failed,
                                                        Toast.LENGTH_SHORT,
                                                    ).show()
                                                }
                                            }
                                        }
                                        .padding(10.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(width = 84.dp, height = 56.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(LauncherColors.SurfaceDark),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        if (previewBitmap != null) {
                                            Image(
                                                bitmap = previewBitmap,
                                                contentDescription = entry.widgetLabel,
                                                modifier = Modifier
                                                    .fillMaxSize()
                                                    .padding(4.dp),
                                                contentScale = ContentScale.Fit,
                                            )
                                        } else {
                                            Icon(
                                                imageVector = Icons.Filled.Build,
                                                contentDescription = null,
                                                tint = LauncherColors.AccentCyan,
                                                modifier = Modifier.size(26.dp),
                                            )
                                        }
                                    }

                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(2.dp),
                                    ) {
                                        Text(
                                            text = entry.widgetLabel,
                                            color = LauncherColors.TextPrimary,
                                            fontSize = 15.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = "${entry.appLabel} · ${sugX}×${sugY}",
                                            color = LauncherColors.TextMuted,
                                            fontSize = 12.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }

                                    Icon(
                                        imageVector = Icons.Filled.Add,
                                        contentDescription = null,
                                        tint = LauncherColors.AccentCyan,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !isBinding,
                onClick = onDismiss,
            ) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}

@Composable
private fun rememberAppWidgetPreviewBitmap(
    context: Context,
    entry: InstalledAppWidgetEntry,
): ImageBitmap? {
    val bmp by produceState<ImageBitmap?>(
        initialValue = null,
        key1 = "${entry.packageName}/${entry.className}",
    ) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val drawable = LauncherAppWidgetManager.loadPreviewDrawable(context, entry.providerInfo)
                    ?: context.packageManager.getApplicationIcon(entry.packageName)
                drawableToBoundedImageBitmap(drawable)
            }.getOrNull()
        }
    }
    return bmp
}

private fun drawableToBoundedImageBitmap(
    drawable: Drawable,
): ImageBitmap? = runCatching {
    val maxWidth = 220
    val maxHeight = 140
    if (drawable is BitmapDrawable && drawable.bitmap != null && !drawable.bitmap.isRecycled) {
        val raw = drawable.bitmap
        val scale = minOf(
            maxWidth.toFloat() / raw.width.coerceAtLeast(1),
            maxHeight.toFloat() / raw.height.coerceAtLeast(1),
            1f,
        )
        val w = (raw.width * scale).roundToInt().coerceAtLeast(1)
        val h = (raw.height * scale).roundToInt().coerceAtLeast(1)
        val scaled = if (w != raw.width || h != raw.height) {
            Bitmap.createScaledBitmap(raw, w, h, true)
        } else {
            raw
        }
        return scaled.asImageBitmap()
    }
    val iw = drawable.intrinsicWidth.takeIf { it > 0 } ?: 128
    val ih = drawable.intrinsicHeight.takeIf { it > 0 } ?: 128
    val scale = minOf(maxWidth.toFloat() / iw, maxHeight.toFloat() / ih, 1f)
    val w = (iw * scale).roundToInt().coerceAtLeast(1)
    val h = (ih * scale).roundToInt().coerceAtLeast(1)
    val bitmap = createBitmap(w, h)
    val canvas = Canvas(bitmap)
    drawable.setBounds(0, 0, w, h)
    drawable.draw(canvas)
    bitmap.asImageBitmap()
}.getOrNull()

@Composable
private fun WidgetBuilderMiniActionPill(
    label: String,
    primary: Boolean,
    onClick: () -> Unit,
    danger: Boolean = false,
    scale: Float = 1f,
) {
    val wrappedOnClick = rememberWrappedOnClick(onClick)
    val bg = when {
        danger -> NewSettingsDesign.DangerColor.copy(alpha = 0.16f)
        primary -> NewSettingsDesign.AccentColor
        else -> NewSettingsDesign.resolvedCardElevatedColor()
    }
    val fg = when {
        danger -> NewSettingsDesign.DangerColor
        primary -> NewSettingsDesign.OnAccentColor
        else -> NewSettingsDesign.TextPrimaryColor
    }
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape((9f * scale).dp))
            .background(bg)
            .clickable(onClick = wrappedOnClick)
            .padding(horizontal = (12f * scale).dp, vertical = (7f * scale).dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = fg,
            fontSize = (14f * scale).sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun WidgetBuilderStatusChip(
    text: String,
    color: Color,
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(color.copy(alpha = 0.16f))
            .border(1.dp, color.copy(alpha = 0.45f), RoundedCornerShape(6.dp))
            .padding(horizontal = 7.dp, vertical = 3.dp),
    ) {
        Text(
            text = text,
            color = color,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
    }
}

@Composable
private fun widgetBuilderTextFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = NewSettingsDesign.TextPrimaryColor,
    unfocusedTextColor = NewSettingsDesign.TextPrimaryColor,
    focusedBorderColor = NewSettingsDesign.AccentColor,
    unfocusedBorderColor = NewSettingsDesign.BorderColor.copy(alpha = 0.6f),
    focusedLabelColor = NewSettingsDesign.AccentColor,
    unfocusedLabelColor = NewSettingsDesign.TextSecondaryColor,
    cursorColor = NewSettingsDesign.AccentColor,
    focusedPlaceholderColor = NewSettingsDesign.TextMutedColor,
    unfocusedPlaceholderColor = NewSettingsDesign.TextMutedColor,
)

@Composable
private fun WidgetBuilderCamdPresetSelectorRow(
    label: String,
    currentPreset: String,
    availablePresets: List<CamdPreset>,
    defaultPresetLabel: String,
    onSelectPreset: (String) -> Unit,
) {
    var showPickerDialog by remember { mutableStateOf(false) }

    val options = remember(availablePresets, currentPreset, defaultPresetLabel) {
        buildList {
            val seen = HashSet<String>()
            add("" to defaultPresetLabel)
            seen.add("")
            availablePresets.forEach { preset ->
                if (seen.add(preset.name)) {
                    add(preset.name to "${preset.name} (#${preset.cameraId})")
                }
            }
            val rawCameras = listOf(
                CamdCameraRepository.CAMERA_ID_FRONT.toString() to "#${CamdCameraRepository.CAMERA_ID_FRONT} (front)",
                CamdCameraRepository.CAMERA_ID_REAR.toString() to "#${CamdCameraRepository.CAMERA_ID_REAR} (rear)",
                CamdCameraRepository.CAMERA_ID_LEFT.toString() to "#${CamdCameraRepository.CAMERA_ID_LEFT} (left)",
                CamdCameraRepository.CAMERA_ID_RIGHT.toString() to "#${CamdCameraRepository.CAMERA_ID_RIGHT} (right)",
                CamdCameraRepository.CAMERA_ID_STOCK_FRONT.toString() to "#${CamdCameraRepository.CAMERA_ID_STOCK_FRONT} (stock front)",
                CamdCameraRepository.CAMERA_ID_STOCK_RIGHT.toString() to "#${CamdCameraRepository.CAMERA_ID_STOCK_RIGHT} (stock right)",
                CamdCameraRepository.CAMERA_ID_STOCK_REAR.toString() to "#${CamdCameraRepository.CAMERA_ID_STOCK_REAR} (stock rear)",
                CamdCameraRepository.CAMERA_ID_STOCK_LEFT.toString() to "#${CamdCameraRepository.CAMERA_ID_STOCK_LEFT} (stock left)",
                CamdCameraRepository.CAMERA_ID_STOCK_WIDE_FRONT.toString() to "#${CamdCameraRepository.CAMERA_ID_STOCK_WIDE_FRONT} (wide front)",
                CamdCameraRepository.CAMERA_ID_STOCK_WIDE_REAR.toString() to "#${CamdCameraRepository.CAMERA_ID_STOCK_WIDE_REAR} (wide rear)",
            )
            rawCameras.forEach { (key, title) ->
                if (seen.add(key)) {
                    add(key to title)
                }
            }
            if (currentPreset.isNotBlank() && seen.add(currentPreset)) {
                add(currentPreset to currentPreset)
            }
        }
    }

    val currentLabel = remember(currentPreset, options, defaultPresetLabel) {
        options.firstOrNull { it.first == currentPreset }?.second ?: defaultPresetLabel
    }

    NewSettingsValueRow(
        label = label,
        value = currentLabel,
        accentValue = currentPreset.isNotBlank(),
        onClick = { showPickerDialog = true },
    )

    if (showPickerDialog) {
        LauncherDarkAlertDialog(
            onDismissRequest = { showPickerDialog = false },
            title = {
                Text(
                    text = label,
                    color = NewSettingsDesign.TextPrimaryColor,
                    fontSize = NewSettingsDesign.BannerTitleSize,
                    fontWeight = FontWeight.Bold,
                )
            },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(NewSettingsDesign.CardRowListSpacing),
                ) {
                    options.forEach { (presetKey, presetLabel) ->
                        val isSelected = presetKey == currentPreset
                        val wrappedSelectClick = rememberWrappedOnClick {
                            showPickerDialog = false
                            onSelectPreset(presetKey)
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(NewSettingsDesign.ControlRowCornerRadius))
                                .background(
                                    if (isSelected) NewSettingsDesign.SelectedTintColor
                                    else NewSettingsDesign.resolvedSurfaceColor(),
                                )
                                .clickable(onClick = wrappedSelectClick)
                                .padding(
                                    horizontal = NewSettingsDesign.ControlRowPaddingHorizontal,
                                    vertical = NewSettingsDesign.ControlRowPaddingVertical,
                                ),
                        ) {
                            Text(
                                text = presetLabel,
                                color = if (isSelected) {
                                    NewSettingsDesign.AccentColor
                                } else {
                                    NewSettingsDesign.TextPrimaryColor
                                },
                                fontSize = NewSettingsDesign.OptionChipTextSize,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = rememberWrappedOnClick { showPickerDialog = false },
                ) {
                    Text(
                        text = stringResource(R.string.action_close),
                        color = NewSettingsDesign.AccentColor,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            },
        )
    }
}

