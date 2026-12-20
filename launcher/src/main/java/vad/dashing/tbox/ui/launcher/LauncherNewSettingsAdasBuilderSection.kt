package vad.dashing.tbox.ui.launcher

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import vad.dashing.tbox.CanDataViewModel
import vad.dashing.tbox.R
import vad.dashing.tbox.ui.rememberWrappedOnClick

/**
 * Design tokens specific to the ADAS Panel Builder tab ("Конструктор панелей"),
 * layered on top of [NewSettingsDesign] while keeping 1:1 ADAS panel proportions.
 */
internal object AdasPanelBuilderDesign {
    val CanvasWidth = 344.dp
    val CanvasHeight = 60.dp
    val CanvasSandboxCornerRadius: androidx.compose.ui.unit.Dp
        @Composable get() = rememberFloatingScaledCornerRadius(16.dp)
    val CanvasBackdropPadding = 12.dp

    val PageNavButtonSize = 44.dp
    val PageChipMinHeight = 40.dp
    val PageChipCornerRadius: androidx.compose.ui.unit.Dp
        @Composable get() = rememberFloatingScaledCornerRadius(10.dp)

    val PanelTabMinHeight = 56.dp
    val PanelTabCornerRadius: androidx.compose.ui.unit.Dp
        @Composable get() = rememberFloatingScaledCornerRadius(12.dp)

    val CatalogCardCornerRadius: androidx.compose.ui.unit.Dp
        @Composable get() = rememberFloatingScaledCornerRadius(12.dp)
    val CatalogCardPaddingHorizontal = 10.dp
    val CatalogCardPaddingVertical = 9.dp
    val CatalogBadgeCornerRadius = 8.dp

    val SmartBadgeParkStartColor = Color(0xFF06B6D4)
    val SmartBadgeDriveColor = Color(0xFF10B981)
    val SmartBadgeParkReturnColor = Color(0xFFF59E0B)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun NewSettingsAdasZonePanelBuilderSection(
    canViewModel: CanDataViewModel,
) {
    val context = LocalContext.current
    val customPanelsRev by LauncherAppConfigStore.customAdasPanelsRevisionFlow.collectAsStateWithLifecycle()
    val adasPanelsRev by LauncherAppConfigStore.adasPanelsRevisionFlow.collectAsStateWithLifecycle()
    val enabledPanelsRev by LauncherAppConfigStore.enabledAdasPanelsRevisionFlow.collectAsStateWithLifecycle()
    val destPresetsRev by LauncherDestinationPresetStore.revisionFlow.collectAsStateWithLifecycle()
    val phonePresetsRev by LauncherPhonePresetStore.revisionFlow.collectAsStateWithLifecycle()

    val panels = remember(context, customPanelsRev) {
        LauncherAppConfigStore.customAdasPanels(context)
    }
    val destinationPresets = remember(context, destPresetsRev) {
        LauncherDestinationPresetStore.loadPresets(context)
    }
    val phonePresets = remember(context, phonePresetsRev) {
        LauncherPhonePresetStore.loadPresets(context)
    }

    var selectedPanelId by rememberSaveable { mutableStateOf<String?>(null) }
    var activePageIdx by rememberSaveable { mutableIntStateOf(0) }
    var selectedSlotIdx by rememberSaveable { mutableStateOf<Int?>(null) }
    var selectedCategoryFilter by rememberSaveable { mutableStateOf<AdasButtonCategory?>(null) }

    var renameTargetPanel by remember { mutableStateOf<CustomAdasPanelSpec?>(null) }
    var deleteTargetPanel by remember { mutableStateOf<CustomAdasPanelSpec?>(null) }

    LaunchedEffect(panels) {
        if (panels.isEmpty()) {
            selectedPanelId = null
            activePageIdx = 0
            selectedSlotIdx = null
        } else if (selectedPanelId == null || panels.none { it.id == selectedPanelId }) {
            selectedPanelId = panels.first().id
            activePageIdx = panels.first().defaultPageIndex.coerceIn(0, panels.first().pages.lastIndex)
            selectedSlotIdx = null
        }
    }

    val activePanel = panels.firstOrNull { it.id == selectedPanelId } ?: panels.firstOrNull()

    LaunchedEffect(activePanel?.id, activePanel?.pages?.size) {
        if (activePanel != null) {
            if (activePageIdx !in activePanel.pages.indices) {
                activePageIdx = activePanel.defaultPageIndex.coerceIn(0, activePanel.pages.lastIndex)
            }
            val btnCount = activePanel.pages.getOrNull(activePageIdx)?.buttons?.size ?: 0
            if (selectedSlotIdx != null && selectedSlotIdx!! !in 0 until btnCount) {
                selectedSlotIdx = null
            }
        }
    }

    fun updatePanel(updated: CustomAdasPanelSpec) {
        LauncherAppConfigStore.upsertCustomAdasPanel(context, updated)
    }

    fun createFromTemplate(template: CustomAdasPanelTemplate, templateName: String) {
        if (panels.size >= MAX_CUSTOM_ADAS_PANELS) {
            Toast.makeText(context, R.string.adas_builder_limit_reached, Toast.LENGTH_SHORT).show()
            return
        }
        val existingNames = panels.map { it.name }.toSet()
        var candidateName = templateName
        var suffix = 2
        while (candidateName in existingNames) {
            candidateName = "$templateName $suffix"
            suffix++
        }
        val created = buildCustomAdasPanelFromTemplate(template = template, name = candidateName)
        val saved = LauncherAppConfigStore.upsertCustomAdasPanel(context, created)
        if (saved != null) {
            val placed = LauncherAppConfigStore.setCustomAdasPanelPlacement(
                context = context,
                panelId = saved.id,
                placement = CustomAdasPanelPlacement.BOTTOM,
            )
            if (!placed) {
                Toast.makeText(context, R.string.adas_builder_placement_full_toast, Toast.LENGTH_LONG).show()
            }
            selectedPanelId = saved.id
            activePageIdx = saved.defaultPageIndex.coerceIn(0, saved.pages.lastIndex)
            selectedSlotIdx = null
        } else {
            Toast.makeText(context, R.string.adas_builder_limit_reached, Toast.LENGTH_SHORT).show()
        }
    }

    // --- 1. Panel switcher header (up to 3 custom panels) ---
    NewSettingsSectionCard(compact = true) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    horizontal = NewSettingsDesign.ControlRowPaddingHorizontal,
                    vertical = NewSettingsDesign.ControlRowPaddingVertical,
                ),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 10.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = stringResource(R.string.adas_builder_panels_count, panels.size, MAX_CUSTOM_ADAS_PANELS),
                    color = NewSettingsDesign.TextPrimaryColor,
                    fontSize = NewSettingsDesign.ControlLabelSize,
                    fontWeight = FontWeight.Bold,
                )
                if (panels.size >= MAX_CUSTOM_ADAS_PANELS) {
                    Text(
                        text = stringResource(R.string.adas_builder_limit_reached),
                        color = NewSettingsDesign.WarningColor,
                        fontSize = NewSettingsDesign.HelperTextSize,
                    )
                }
            }
            val tplEmptyName = stringResource(R.string.adas_builder_tpl_empty_name)
            BuilderPillButton(
                label = stringResource(R.string.adas_builder_new_panel),
                icon = Icons.Filled.Add,
                accent = true,
                enabled = panels.size < MAX_CUSTOM_ADAS_PANELS,
                onClick = { createFromTemplate(CustomAdasPanelTemplate.EMPTY_SINGLE, tplEmptyName) },
            )
        }

        if (panels.isNotEmpty()) {
            val panelRows = remember(panels) { panels.chunked(3) }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        start = NewSettingsDesign.ControlRowPaddingHorizontal,
                        end = NewSettingsDesign.ControlRowPaddingHorizontal,
                        bottom = NewSettingsDesign.ControlRowPaddingVertical,
                    ),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                panelRows.forEach { rowPanels ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        rowPanels.forEach { panel ->
                            val isSelected = activePanel?.id == panel.id
                            val placement = remember(context, panel.id, customPanelsRev, adasPanelsRev, enabledPanelsRev) {
                                LauncherAppConfigStore.customAdasPanelPlacement(context, panel.id)
                            }
                            val placementLabel = when (placement) {
                                CustomAdasPanelPlacement.TOP -> stringResource(R.string.adas_builder_placement_top)
                                CustomAdasPanelPlacement.BOTTOM -> stringResource(R.string.adas_builder_placement_bottom)
                                CustomAdasPanelPlacement.QUICK_MENU -> stringResource(R.string.adas_builder_placement_quick)
                                CustomAdasPanelPlacement.HIDDEN -> stringResource(R.string.adas_builder_placement_hidden)
                            }
                            PanelSelectorTabCard(
                                panel = panel,
                                placementLabel = placementLabel,
                                selected = isSelected,
                                onSelect = {
                                    selectedPanelId = panel.id
                                    activePageIdx = panel.defaultPageIndex.coerceIn(0, panel.pages.lastIndex)
                                    selectedSlotIdx = null
                                },
                                onRename = { renameTargetPanel = panel },
                                onDelete = { deleteTargetPanel = panel },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        repeat(3 - rowPanels.size) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }

    // --- Empty state when 0 custom panels exist ---
    if (activePanel == null) {
        NewSettingsSectionCard {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(NewSettingsDesign.ControlRowPaddingHorizontal),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = stringResource(R.string.adas_builder_empty_title),
                    color = NewSettingsDesign.TextPrimaryColor,
                    fontSize = NewSettingsDesign.SubsectionTitleSize,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = stringResource(R.string.adas_builder_empty_desc),
                    color = NewSettingsDesign.TextSecondaryColor,
                    fontSize = NewSettingsDesign.HelperTextSize,
                )
                Text(
                    text = stringResource(R.string.adas_builder_templates_title),
                    color = NewSettingsDesign.AccentColor,
                    fontSize = NewSettingsDesign.ControlLabelSize,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = 4.dp),
                )
                val tplEmptyName = stringResource(R.string.adas_builder_tpl_empty_name)
                val tplHighwayName = stringResource(R.string.adas_builder_tpl_highway_name)
                val tplCityName = stringResource(R.string.adas_builder_tpl_city_name)
                val tplSmartName = stringResource(R.string.adas_builder_tpl_smart_pdp_name)

                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    TemplateChoiceChip(
                        title = stringResource(R.string.adas_builder_tpl_empty),
                        onClick = { createFromTemplate(CustomAdasPanelTemplate.EMPTY_SINGLE, tplEmptyName) },
                    )
                    TemplateChoiceChip(
                        title = stringResource(R.string.adas_builder_tpl_highway),
                        onClick = { createFromTemplate(CustomAdasPanelTemplate.HIGHWAY_CRUISE, tplHighwayName) },
                    )
                    TemplateChoiceChip(
                        title = stringResource(R.string.adas_builder_tpl_city),
                        onClick = { createFromTemplate(CustomAdasPanelTemplate.CITY_LIGHTS_CAMERAS, tplCityName) },
                    )
                    TemplateChoiceChip(
                        title = stringResource(R.string.adas_builder_tpl_smart_pdp),
                        accent = true,
                        onClick = { createFromTemplate(CustomAdasPanelTemplate.SMART_TRIP_PDP, tplSmartName) },
                    )
                }
            }
        }
    } else {
        // --- 2. Placement card ---
        val currentPlacement = remember(context, activePanel.id, customPanelsRev, adasPanelsRev, enabledPanelsRev) {
            LauncherAppConfigStore.customAdasPanelPlacement(context, activePanel.id)
        }
        NewSettingsSectionCard(compact = true) {
            NewSettingsOptionGroup(
                title = stringResource(R.string.adas_builder_placement_title),
                options = listOf(
                    NewSettingsOption(
                        value = CustomAdasPanelPlacement.TOP,
                        label = stringResource(R.string.adas_builder_placement_top),
                    ),
                    NewSettingsOption(
                        value = CustomAdasPanelPlacement.BOTTOM,
                        label = stringResource(R.string.adas_builder_placement_bottom),
                    ),
                    NewSettingsOption(
                        value = CustomAdasPanelPlacement.QUICK_MENU,
                        label = stringResource(R.string.adas_builder_placement_quick),
                    ),
                    NewSettingsOption(
                        value = CustomAdasPanelPlacement.HIDDEN,
                        label = stringResource(R.string.adas_builder_placement_hidden),
                    ),
                ),
                selectedValue = currentPlacement,
                singleRowSegmented = true,
                onSelect = { nextPlacement ->
                    val ok = LauncherAppConfigStore.setCustomAdasPanelPlacement(
                        context = context,
                        panelId = activePanel.id,
                        placement = nextPlacement,
                    )
                    if (!ok) {
                        Toast.makeText(
                            context,
                            R.string.adas_builder_placement_full_toast,
                            Toast.LENGTH_LONG,
                        ).show()
                    }
                },
            )
        }

        // --- 3. Smart P -> D -> P Rules Card (placed above Live ADAS Canvas) ---
        NewSettingsSectionCard(compact = true) {
            NewSettingsToggleRow(
                label = stringResource(R.string.adas_builder_smart_title),
                description = stringResource(R.string.adas_builder_smart_desc),
                active = activePanel.smartRules.enabled,
                onClick = {
                    val nextEnabled = !activePanel.smartRules.enabled
                    val defaultDriveIdx = if (nextEnabled && activePanel.pages.size >= 2 && activePanel.smartRules.drivePageIndex == 0) {
                        1
                    } else {
                        activePanel.smartRules.drivePageIndex
                    }
                    updatePanel(
                        activePanel.copy(
                            smartRules = activePanel.smartRules.copy(
                                enabled = nextEnabled,
                                drivePageIndex = defaultDriveIdx.coerceIn(0, activePanel.pages.lastIndex),
                            ),
                        ),
                    )
                },
            )

            AnimatedVisibility(visible = activePanel.smartRules.enabled) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            start = NewSettingsDesign.ControlRowPaddingHorizontal,
                            end = NewSettingsDesign.ControlRowPaddingHorizontal,
                            bottom = NewSettingsDesign.ControlRowPaddingVertical,
                        ),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (activePanel.pages.size < 2) {
                        Text(
                            text = stringResource(R.string.adas_builder_smart_single_page_hint),
                            color = NewSettingsDesign.WarningColor,
                            fontSize = NewSettingsDesign.HelperTextSize,
                        )
                    } else {
                        // Canvas test simulator (P -> D -> P)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stringResource(R.string.adas_builder_smart_sim_label),
                                color = NewSettingsDesign.TextSecondaryColor,
                                fontSize = NewSettingsDesign.HelperTextSize,
                                fontWeight = FontWeight.Medium,
                            )
                            SmartSimulatorButton(
                                label = stringResource(R.string.adas_builder_smart_sim_p_start),
                                badgeColor = AdasPanelBuilderDesign.SmartBadgeParkStartColor,
                                onClick = {
                                    activePageIdx = activePanel.smartRules.parkStartPageIndex.coerceIn(0, activePanel.pages.lastIndex)
                                    selectedSlotIdx = null
                                },
                            )
                            SmartSimulatorButton(
                                label = stringResource(R.string.adas_builder_smart_sim_d),
                                badgeColor = AdasPanelBuilderDesign.SmartBadgeDriveColor,
                                onClick = {
                                    activePageIdx = activePanel.smartRules.drivePageIndex.coerceIn(0, activePanel.pages.lastIndex)
                                    selectedSlotIdx = null
                                },
                            )
                            SmartSimulatorButton(
                                label = stringResource(R.string.adas_builder_smart_sim_p_return),
                                badgeColor = AdasPanelBuilderDesign.SmartBadgeParkReturnColor,
                                onClick = {
                                    activePageIdx = activePanel.smartRules.parkReturnPageIndex.coerceIn(0, activePanel.pages.lastIndex)
                                    selectedSlotIdx = null
                                },
                            )
                        }
                    }

                    SmartPhasePagePickerRow(
                        label = stringResource(R.string.adas_builder_smart_phase_p_start),
                        badgeText = "P",
                        badgeColor = AdasPanelBuilderDesign.SmartBadgeParkStartColor,
                        pageCount = activePanel.pages.size,
                        selectedPageIndex = activePanel.smartRules.parkStartPageIndex,
                        onSelectPage = { pageIdx ->
                            updatePanel(
                                activePanel.copy(
                                    smartRules = activePanel.smartRules.copy(parkStartPageIndex = pageIdx),
                                ),
                            )
                        },
                    )
                    SmartPhasePagePickerRow(
                        label = stringResource(R.string.adas_builder_smart_phase_d),
                        badgeText = "D",
                        badgeColor = AdasPanelBuilderDesign.SmartBadgeDriveColor,
                        pageCount = activePanel.pages.size,
                        selectedPageIndex = activePanel.smartRules.drivePageIndex,
                        onSelectPage = { pageIdx ->
                            updatePanel(
                                activePanel.copy(
                                    smartRules = activePanel.smartRules.copy(drivePageIndex = pageIdx),
                                ),
                            )
                        },
                    )
                    SmartPhasePagePickerRow(
                        label = stringResource(R.string.adas_builder_smart_phase_p_return),
                        badgeText = "D→P",
                        badgeColor = AdasPanelBuilderDesign.SmartBadgeParkReturnColor,
                        pageCount = activePanel.pages.size,
                        selectedPageIndex = activePanel.smartRules.parkReturnPageIndex,
                        onSelectPage = { pageIdx ->
                            updatePanel(
                                activePanel.copy(
                                    smartRules = activePanel.smartRules.copy(parkReturnPageIndex = pageIdx),
                                ),
                            )
                        },
                    )

                    NewSettingsToggleRow(
                        label = stringResource(R.string.adas_builder_smart_preserve_swipe),
                        description = stringResource(R.string.adas_builder_smart_preserve_swipe_desc),
                        active = activePanel.smartRules.preserveManualSwipe,
                        onClick = {
                            updatePanel(
                                activePanel.copy(
                                    smartRules = activePanel.smartRules.copy(
                                        preserveManualSwipe = !activePanel.smartRules.preserveManualSwipe,
                                    ),
                                ),
                            )
                        },
                    )
                }
            }
        }

        // --- 4. Live ADAS Canvas & Swipe Pages Card ---
        val safePageIdx = activePageIdx.coerceIn(0, activePanel.pages.lastIndex)
        val currentPage = activePanel.pages[safePageIdx]
        val adasLive by LauncherAdasRepository.state.collectAsStateWithLifecycle()
        val liveAdas = LauncherDevVehicleState.adasStateOrNull() ?: adasLive

        NewSettingsSectionCard(compact = true) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        horizontal = NewSettingsDesign.ControlRowPaddingHorizontal,
                        vertical = NewSettingsDesign.ControlRowPaddingVertical,
                    ),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.adas_builder_live_canvas_title),
                            color = NewSettingsDesign.TextPrimaryColor,
                            fontSize = NewSettingsDesign.GroupTitleSize,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = stringResource(R.string.adas_builder_live_canvas_desc),
                            color = NewSettingsDesign.TextMutedColor,
                            fontSize = NewSettingsDesign.HelperTextSize,
                        )
                    }
                    BuilderPillButton(
                        label = stringResource(R.string.adas_builder_add_page),
                        icon = Icons.Filled.Add,
                        enabled = activePanel.pages.size < MAX_CUSTOM_ADAS_PANEL_PAGES,
                        onClick = {
                            if (activePanel.pages.size < MAX_CUSTOM_ADAS_PANEL_PAGES) {
                                val newPageIdx = activePanel.pages.size
                                val newPage = CustomAdasPanelPageSpec(
                                    id = newCustomAdasPageId(newPageIdx),
                                    buttons = listOf(AdasAtomicButtonId.ACC.id),
                                )
                                updatePanel(activePanel.copy(pages = activePanel.pages + newPage))
                                activePageIdx = newPageIdx
                                selectedSlotIdx = null
                            }
                        },
                    )
                }

                // Swipe-pages strip
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(
                            R.string.adas_builder_pages_title,
                            activePanel.pages.size,
                            MAX_CUSTOM_ADAS_PANEL_PAGES,
                        ),
                        color = NewSettingsDesign.TextSecondaryColor,
                        fontSize = NewSettingsDesign.HelperTextSize,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(end = 4.dp),
                    )
                    activePanel.pages.forEachIndexed { idx, _ ->
                        val isCurrent = idx == safePageIdx
                        val isDefault = activePanel.defaultPageIndex == idx
                        val isParkStart = activePanel.smartRules.enabled && activePanel.smartRules.parkStartPageIndex == idx
                        val isDrive = activePanel.smartRules.enabled && activePanel.smartRules.drivePageIndex == idx
                        val isParkReturn = activePanel.smartRules.enabled && activePanel.smartRules.parkReturnPageIndex == idx

                        SwipePagePill(
                            pageNumber = idx + 1,
                            selected = isCurrent,
                            isDefault = isDefault,
                            isParkStart = isParkStart,
                            isDrive = isDrive,
                            isParkReturn = isParkReturn,
                            onClick = {
                                activePageIdx = idx
                                selectedSlotIdx = null
                            },
                        )
                    }
                }

                // 1:1 ADAS Canvas Sandbox with left/right page arrows
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(AdasPanelBuilderDesign.CanvasSandboxCornerRadius))
                        .background(NewSettingsDesign.resolvedSurfaceColor())
                        .border(
                            1.dp,
                            NewSettingsDesign.BorderColor,
                            RoundedCornerShape(AdasPanelBuilderDesign.CanvasSandboxCornerRadius),
                        )
                        .padding(AdasPanelBuilderDesign.CanvasBackdropPadding),
                    contentAlignment = Alignment.Center,
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (activePanel.pages.size > 1) {
                            CanvasArrowButton(
                                isNext = false,
                                enabled = safePageIdx > 0,
                                onClick = {
                                    activePageIdx = (safePageIdx - 1).coerceAtLeast(0)
                                    selectedSlotIdx = null
                                },
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                        }

                        Box(
                            modifier = Modifier
                                .width(AdasPanelBuilderDesign.CanvasWidth)
                                .height(AdasPanelBuilderDesign.CanvasHeight),
                        ) {
                            CustomAdasPanelPageRow(
                                buttons = currentPage.buttons,
                                activeGear = 'P',
                                canViewModel = canViewModel,
                                adas = liveAdas,
                                onShowTrunkParkWarning = {},
                                previewMode = true,
                                selectedSlotIndex = selectedSlotIdx,
                                onSlotSelected = { clickedIdx ->
                                    selectedSlotIdx = if (selectedSlotIdx == clickedIdx) null else clickedIdx
                                },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }

                        if (activePanel.pages.size > 1) {
                            Spacer(modifier = Modifier.width(12.dp))
                            CanvasArrowButton(
                                isNext = true,
                                enabled = safePageIdx < activePanel.pages.lastIndex,
                                onClick = {
                                    activePageIdx = (safePageIdx + 1).coerceAtMost(activePanel.pages.lastIndex)
                                    selectedSlotIdx = null
                                },
                            )
                        }
                    }
                }

                // Slot manipulation toolbar / contextual hint
                val activeSlot = selectedSlotIdx?.takeIf { it in currentPage.buttons.indices }
                if (activeSlot != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.adas_builder_slot_selected_hint, activeSlot + 1),
                            color = NewSettingsDesign.AccentColor,
                            fontSize = NewSettingsDesign.HelperTextSize,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 8.dp),
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            MiniActionChip(
                                label = stringResource(R.string.adas_builder_slot_left),
                                enabled = activeSlot > 0,
                                onClick = {
                                    val mutable = currentPage.buttons.toMutableList()
                                    val tmp = mutable[activeSlot - 1]
                                    mutable[activeSlot - 1] = mutable[activeSlot]
                                    mutable[activeSlot] = tmp
                                    val updatedPages = activePanel.pages.toMutableList()
                                    updatedPages[safePageIdx] = currentPage.copy(buttons = mutable)
                                    updatePanel(activePanel.copy(pages = updatedPages))
                                    selectedSlotIdx = activeSlot - 1
                                },
                            )
                            MiniActionChip(
                                label = stringResource(R.string.adas_builder_slot_right),
                                enabled = activeSlot < currentPage.buttons.lastIndex,
                                onClick = {
                                    val mutable = currentPage.buttons.toMutableList()
                                    val tmp = mutable[activeSlot + 1]
                                    mutable[activeSlot + 1] = mutable[activeSlot]
                                    mutable[activeSlot] = tmp
                                    val updatedPages = activePanel.pages.toMutableList()
                                    updatedPages[safePageIdx] = currentPage.copy(buttons = mutable)
                                    updatePanel(activePanel.copy(pages = updatedPages))
                                    selectedSlotIdx = activeSlot + 1
                                },
                            )
                            MiniActionChip(
                                label = stringResource(R.string.adas_builder_slot_remove),
                                danger = true,
                                enabled = currentPage.buttons.size > MIN_CUSTOM_ADAS_PANEL_BUTTONS,
                                onClick = {
                                    val mutable = currentPage.buttons.toMutableList()
                                    mutable.removeAt(activeSlot)
                                    val updatedPages = activePanel.pages.toMutableList()
                                    updatedPages[safePageIdx] = currentPage.copy(buttons = mutable)
                                    updatePanel(activePanel.copy(pages = updatedPages))
                                    selectedSlotIdx = null
                                },
                            )
                        }
                    }
                } else {
                    Text(
                        text = stringResource(R.string.adas_builder_slot_add_hint, currentPage.buttons.size),
                        color = NewSettingsDesign.TextMutedColor,
                        fontSize = NewSettingsDesign.HelperTextSize,
                    )
                }

                // Page controls (default page, reorder, delete)
                if (activePanel.pages.size > 1) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val isAlreadyDefault = activePanel.defaultPageIndex == safePageIdx
                        MiniActionChip(
                            label = if (isAlreadyDefault) {
                                stringResource(R.string.adas_builder_page_is_default)
                            } else {
                                stringResource(R.string.adas_builder_page_set_default)
                            },
                            accent = isAlreadyDefault,
                            enabled = !isAlreadyDefault,
                            onClick = {
                                updatePanel(activePanel.copy(defaultPageIndex = safePageIdx))
                            },
                        )
                        MiniActionChip(
                            label = stringResource(R.string.adas_builder_page_move_left),
                            enabled = safePageIdx > 0,
                            onClick = {
                                val updatedPages = activePanel.pages.toMutableList()
                                val tmp = updatedPages[safePageIdx - 1]
                                updatedPages[safePageIdx - 1] = updatedPages[safePageIdx]
                                updatedPages[safePageIdx] = tmp
                                val nextSmart = remapSmartRulesAfterSwap(
                                    rules = activePanel.smartRules,
                                    a = safePageIdx,
                                    b = safePageIdx - 1,
                                )
                                val nextDefault = swapIndex(activePanel.defaultPageIndex, safePageIdx, safePageIdx - 1)
                                updatePanel(
                                    activePanel.copy(
                                        pages = updatedPages,
                                        defaultPageIndex = nextDefault,
                                        smartRules = nextSmart,
                                    ),
                                )
                                activePageIdx = safePageIdx - 1
                            },
                        )
                        MiniActionChip(
                            label = stringResource(R.string.adas_builder_page_move_right),
                            enabled = safePageIdx < activePanel.pages.lastIndex,
                            onClick = {
                                val updatedPages = activePanel.pages.toMutableList()
                                val tmp = updatedPages[safePageIdx + 1]
                                updatedPages[safePageIdx + 1] = updatedPages[safePageIdx]
                                updatedPages[safePageIdx] = tmp
                                val nextSmart = remapSmartRulesAfterSwap(
                                    rules = activePanel.smartRules,
                                    a = safePageIdx,
                                    b = safePageIdx + 1,
                                )
                                val nextDefault = swapIndex(activePanel.defaultPageIndex, safePageIdx, safePageIdx + 1)
                                updatePanel(
                                    activePanel.copy(
                                        pages = updatedPages,
                                        defaultPageIndex = nextDefault,
                                        smartRules = nextSmart,
                                    ),
                                )
                                activePageIdx = safePageIdx + 1
                            },
                        )
                        Spacer(modifier = Modifier.weight(1f))
                        MiniActionChip(
                            label = stringResource(R.string.adas_builder_page_delete),
                            danger = true,
                            onClick = {
                                val updatedPages = activePanel.pages.toMutableList()
                                updatedPages.removeAt(safePageIdx)
                                val nextIdx = safePageIdx.coerceAtMost(updatedPages.lastIndex)
                                updatePanel(
                                    activePanel.copy(
                                        pages = updatedPages,
                                        defaultPageIndex = activePanel.defaultPageIndex.coerceAtMost(updatedPages.lastIndex),
                                    ),
                                )
                                activePageIdx = nextIdx
                                selectedSlotIdx = null
                            },
                        )
                    }
                }
            }
        }

        // --- 5. Button Catalog Card ---
        NewSettingsSectionCard(compact = true) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        horizontal = NewSettingsDesign.ControlRowPaddingHorizontal,
                        vertical = NewSettingsDesign.ControlRowPaddingVertical,
                    ),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = stringResource(R.string.adas_builder_catalog_title),
                        color = NewSettingsDesign.TextPrimaryColor,
                        fontSize = NewSettingsDesign.GroupTitleSize,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = stringResource(R.string.adas_builder_catalog_desc),
                        color = NewSettingsDesign.TextMutedColor,
                        fontSize = NewSettingsDesign.HelperTextSize,
                    )
                }

                // Category filter chips
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CategoryFilterChip(
                        label = stringResource(R.string.adas_builder_cat_all),
                        selected = selectedCategoryFilter == null,
                        onClick = { selectedCategoryFilter = null },
                    )
                    AdasButtonCategory.entries.forEach { cat ->
                        CategoryFilterChip(
                            label = stringResource(cat.titleRes),
                            selected = selectedCategoryFilter == cat,
                            onClick = { selectedCategoryFilter = cat },
                        )
                    }
                }

                val catalogEntries = remember(selectedCategoryFilter, destinationPresets, phonePresets) {
                    buildList {
                        if (selectedCategoryFilter != AdasButtonCategory.CONTACTS) {
                            val atoms = if (selectedCategoryFilter == null) {
                                AdasAtomicButtonId.entries
                            } else {
                                AdasAtomicButtonId.entries.filter { it.category == selectedCategoryFilter }
                            }
                            atoms.forEach { add(AdasCatalogEntry.Atomic(it)) }
                        }
                        if (selectedCategoryFilter == null || selectedCategoryFilter == AdasButtonCategory.CONTACTS) {
                            destinationPresets.forEach { add(AdasCatalogEntry.Destination(it)) }
                            phonePresets.forEach { add(AdasCatalogEntry.Phone(it)) }
                        }
                    }
                }

                fun assignButtonToActivePage(buttonId: String) {
                    val mutable = currentPage.buttons.toMutableList()
                    val targetSlot = selectedSlotIdx?.takeIf { it in mutable.indices }
                    if (targetSlot != null) {
                        mutable[targetSlot] = buttonId
                        val updatedPages = activePanel.pages.toMutableList()
                        updatedPages[safePageIdx] = currentPage.copy(buttons = mutable)
                        updatePanel(activePanel.copy(pages = updatedPages))
                        selectedSlotIdx = null
                    } else if (mutable.size < MAX_CUSTOM_ADAS_PANEL_BUTTONS) {
                        mutable.add(buttonId)
                        val updatedPages = activePanel.pages.toMutableList()
                        updatedPages[safePageIdx] = currentPage.copy(buttons = mutable)
                        updatePanel(activePanel.copy(pages = updatedPages))
                    } else {
                        // If all 4 slots are full and none selected, select slot 0 as visual prompt
                        selectedSlotIdx = 0
                    }
                }

                if (selectedCategoryFilter == AdasButtonCategory.CONTACTS &&
                    destinationPresets.isEmpty() &&
                    phonePresets.isEmpty()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(AdasPanelBuilderDesign.CatalogCardCornerRadius))
                            .background(NewSettingsDesign.resolvedSurfaceColor())
                            .border(1.dp, NewSettingsDesign.BorderColor, RoundedCornerShape(AdasPanelBuilderDesign.CatalogCardCornerRadius))
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.adas_builder_contacts_empty),
                            color = NewSettingsDesign.TextMutedColor,
                            fontSize = NewSettingsDesign.HelperTextSize,
                        )
                        BuilderPillButton(
                            label = stringResource(R.string.contacts_open_settings_action),
                            icon = Icons.Filled.Add,
                            onClick = { openContactsSettings(context) },
                        )
                    }
                } else {
                    val rows = remember(catalogEntries) { catalogEntries.chunked(3) }

                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        rows.forEach { rowItems ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                rowItems.forEach { entry ->
                                    when (entry) {
                                        is AdasCatalogEntry.Atomic -> {
                                            val isOnCurrentPage = entry.atom.id in currentPage.buttons
                                            CatalogButtonCard(
                                                atom = entry.atom,
                                                alreadyOnPage = isOnCurrentPage,
                                                onClick = { assignButtonToActivePage(entry.atom.id) },
                                                modifier = Modifier.weight(1f),
                                            )
                                        }
                                        is AdasCatalogEntry.Destination -> {
                                            val actionKey = destinationPresetActionKey(entry.preset.id)
                                            CatalogContactCard(
                                                title = entry.preset.title,
                                                subtitle = stringResource(R.string.adas_builder_contact_dest_badge),
                                                iconRes = destinationIconRes(entry.preset.iconName),
                                                colorHue = entry.preset.colorHue,
                                                alreadyOnPage = actionKey in currentPage.buttons,
                                                onClick = { assignButtonToActivePage(actionKey) },
                                                modifier = Modifier.weight(1f),
                                            )
                                        }
                                        is AdasCatalogEntry.Phone -> {
                                            val actionKey = phonePresetActionKey(entry.preset.id)
                                            CatalogContactCard(
                                                title = entry.preset.name,
                                                subtitle = entry.preset.number,
                                                iconRes = phoneIconRes(entry.preset.iconName),
                                                colorHue = entry.preset.colorHue,
                                                alreadyOnPage = actionKey in currentPage.buttons,
                                                onClick = { assignButtonToActivePage(actionKey) },
                                                modifier = Modifier.weight(1f),
                                            )
                                        }
                                    }
                                }
                                repeat(3 - rowItems.size) {
                                    Spacer(modifier = Modifier.weight(1f))
                                }
                            }
                        }
                        if (selectedCategoryFilter == AdasButtonCategory.CONTACTS) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 4.dp),
                                horizontalArrangement = Arrangement.End,
                            ) {
                                BuilderPillButton(
                                    label = stringResource(R.string.contacts_open_settings_action),
                                    icon = Icons.Filled.Edit,
                                    onClick = { openContactsSettings(context) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // --- Rename dialog ---
    renameTargetPanel?.let { target ->
        var nameInput by remember(target.id, target.name) { mutableStateOf(target.name) }
        LauncherDarkAlertDialog(
            onDismissRequest = { renameTargetPanel = null },
            title = {
                Text(
                    text = stringResource(R.string.adas_builder_rename_title),
                    color = NewSettingsDesign.TextPrimaryColor,
                    fontWeight = FontWeight.Bold,
                )
            },
            text = {
                OutlinedTextField(
                    value = nameInput,
                    onValueChange = { nameInput = it },
                    singleLine = true,
                    placeholder = { Text(stringResource(R.string.adas_builder_rename_hint)) },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = NewSettingsDesign.TextPrimaryColor,
                        unfocusedTextColor = NewSettingsDesign.TextPrimaryColor,
                        focusedBorderColor = NewSettingsDesign.AccentColor,
                        unfocusedBorderColor = NewSettingsDesign.BorderColor,
                        cursorColor = NewSettingsDesign.AccentColor,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val trimmed = nameInput.trim()
                        if (trimmed.isNotEmpty()) {
                            updatePanel(target.copy(name = trimmed))
                        }
                        renameTargetPanel = null
                    },
                ) {
                    Text(
                        text = stringResource(R.string.action_save),
                        color = NewSettingsDesign.AccentColor,
                        fontWeight = FontWeight.Bold,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { renameTargetPanel = null }) {
                    Text(
                        text = stringResource(R.string.action_cancel),
                        color = NewSettingsDesign.TextSecondaryColor,
                    )
                }
            },
        )
    }

    // --- Delete confirmation dialog ---
    deleteTargetPanel?.let { target ->
        LauncherDarkAlertDialog(
            onDismissRequest = { deleteTargetPanel = null },
            title = {
                Text(
                    text = stringResource(R.string.adas_builder_delete_title),
                    color = NewSettingsDesign.TextPrimaryColor,
                    fontWeight = FontWeight.Bold,
                )
            },
            text = {
                Text(
                    text = stringResource(R.string.adas_builder_delete_desc, target.name),
                    color = NewSettingsDesign.TextSecondaryColor,
                    fontSize = NewSettingsDesign.HelperTextSize,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        LauncherAppConfigStore.deleteCustomAdasPanel(context, target.id)
                        deleteTargetPanel = null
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
                TextButton(onClick = { deleteTargetPanel = null }) {
                    Text(
                        text = stringResource(R.string.action_cancel),
                        color = NewSettingsDesign.TextSecondaryColor,
                    )
                }
            },
        )
    }
}

private fun swapIndex(index: Int, a: Int, b: Int): Int = when (index) {
    a -> b
    b -> a
    else -> index
}

private fun remapSmartRulesAfterSwap(
    rules: CustomAdasSmartRules,
    a: Int,
    b: Int,
): CustomAdasSmartRules = rules.copy(
    parkStartPageIndex = swapIndex(rules.parkStartPageIndex, a, b),
    drivePageIndex = swapIndex(rules.drivePageIndex, a, b),
    parkReturnPageIndex = swapIndex(rules.parkReturnPageIndex, a, b),
)

@Composable
private fun PanelSelectorTabCard(
    panel: CustomAdasPanelSpec,
    placementLabel: String,
    selected: Boolean,
    onSelect: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bg = if (selected) NewSettingsDesign.SelectedTintColor else NewSettingsDesign.resolvedSurfaceColor()
    val border = if (selected) NewSettingsDesign.AccentColor else NewSettingsDesign.BorderColor
    val shape = RoundedCornerShape(AdasPanelBuilderDesign.PanelTabCornerRadius)

    Column(
        modifier = modifier
            .heightIn(min = AdasPanelBuilderDesign.PanelTabMinHeight)
            .clip(shape)
            .background(bg)
            .border(if (selected) 2.dp else 1.dp, border, shape)
            .clickable(onClick = rememberWrappedOnClick(onSelect))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (panel.smartRules.enabled) {
                    Text(
                        text = "⚡",
                        fontSize = 14.sp,
                        color = AdasPanelBuilderDesign.SmartBadgeDriveColor,
                    )
                }
                Text(
                    text = panel.name,
                    color = if (selected) NewSettingsDesign.AccentColor else NewSettingsDesign.TextPrimaryColor,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (selected) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(NewSettingsDesign.resolvedCardElevatedColor())
                            .clickable(onClick = rememberWrappedOnClick(onRename)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Edit,
                            contentDescription = null,
                            tint = NewSettingsDesign.TextPrimaryColor,
                            modifier = Modifier.size(15.dp),
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(NewSettingsDesign.DangerColor.copy(alpha = 0.16f))
                            .clickable(onClick = rememberWrappedOnClick(onDelete)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Delete,
                            contentDescription = null,
                            tint = NewSettingsDesign.DangerColor,
                            modifier = Modifier.size(15.dp),
                        )
                    }
                }
            }
        }
        Text(
            text = "$placementLabel • ${panel.pages.size} стр.",
            color = NewSettingsDesign.TextMutedColor,
            fontSize = 13.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun BuilderPillButton(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    accent: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val bg = when {
        !enabled -> NewSettingsDesign.resolvedSurfaceColor().copy(alpha = 0.4f)
        accent -> NewSettingsDesign.AccentColor
        else -> NewSettingsDesign.resolvedCardElevatedColor()
    }
    val fg = when {
        !enabled -> NewSettingsDesign.TextMutedColor
        accent -> NewSettingsDesign.OnAccentColor
        else -> NewSettingsDesign.TextPrimaryColor
    }
    Row(
        modifier = Modifier
            .heightIn(min = AdasPanelBuilderDesign.PageChipMinHeight)
            .clip(RoundedCornerShape(AdasPanelBuilderDesign.PageChipCornerRadius))
            .background(bg)
            .then(
                if (!accent && enabled) {
                    Modifier.border(1.dp, NewSettingsDesign.BorderColor, RoundedCornerShape(AdasPanelBuilderDesign.PageChipCornerRadius))
                } else {
                    Modifier
                }
            )
            .clickable(enabled = enabled, onClick = rememberWrappedOnClick(onClick))
            .padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = fg,
                modifier = Modifier.size(18.dp),
            )
        }
        Text(
            text = label,
            color = fg,
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun SwipePagePill(
    pageNumber: Int,
    selected: Boolean,
    isDefault: Boolean,
    isParkStart: Boolean,
    isDrive: Boolean,
    isParkReturn: Boolean,
    onClick: () -> Unit,
) {
    val bg = if (selected) NewSettingsDesign.SelectedTintColor else NewSettingsDesign.resolvedCardElevatedColor()
    val border = if (selected) NewSettingsDesign.AccentColor else NewSettingsDesign.BorderColor
    val shape = RoundedCornerShape(AdasPanelBuilderDesign.PageChipCornerRadius)
    Row(
        modifier = Modifier
            .heightIn(min = AdasPanelBuilderDesign.PageChipMinHeight)
            .clip(shape)
            .background(bg)
            .border(if (selected) 2.dp else 1.dp, border, shape)
            .clickable(onClick = rememberWrappedOnClick(onClick))
            .padding(horizontal = 11.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(R.string.adas_builder_page_label, pageNumber),
            color = if (selected) NewSettingsDesign.AccentColor else NewSettingsDesign.TextPrimaryColor,
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
        )
        if (isDefault) {
            Icon(
                imageVector = Icons.Filled.Star,
                contentDescription = null,
                tint = NewSettingsDesign.FavoriteStarActiveColor,
                modifier = Modifier.size(14.dp),
            )
        }
        if (isParkStart) {
            SmartTinyBadge("P", AdasPanelBuilderDesign.SmartBadgeParkStartColor)
        }
        if (isDrive) {
            SmartTinyBadge("D", AdasPanelBuilderDesign.SmartBadgeDriveColor)
        }
        if (isParkReturn) {
            SmartTinyBadge("D→P", AdasPanelBuilderDesign.SmartBadgeParkReturnColor)
        }
    }
}

@Composable
private fun SmartTinyBadge(text: String, color: Color) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(color.copy(alpha = 0.22f))
            .border(1.dp, color, RoundedCornerShape(6.dp))
            .padding(horizontal = 5.dp, vertical = 1.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = color,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
private fun CanvasArrowButton(
    isNext: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(AdasPanelBuilderDesign.PageNavButtonSize)
            .clip(CircleShape)
            .background(
                if (enabled) NewSettingsDesign.resolvedCardElevatedColor()
                else NewSettingsDesign.resolvedSurfaceColor().copy(alpha = 0.4f),
            )
            .border(1.dp, NewSettingsDesign.BorderColor, CircleShape)
            .clickable(enabled = enabled, onClick = rememberWrappedOnClick(onClick)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = if (isNext) {
                Icons.AutoMirrored.Filled.KeyboardArrowRight
            } else {
                Icons.AutoMirrored.Filled.KeyboardArrowLeft
            },
            contentDescription = null,
            tint = if (enabled) NewSettingsDesign.TextPrimaryColor else NewSettingsDesign.TextMutedColor,
            modifier = Modifier.size(24.dp),
        )
    }
}

@Composable
private fun MiniActionChip(
    label: String,
    accent: Boolean = false,
    danger: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val bg = when {
        !enabled -> NewSettingsDesign.resolvedSurfaceColor().copy(alpha = 0.4f)
        danger -> NewSettingsDesign.DangerColor.copy(alpha = 0.16f)
        accent -> NewSettingsDesign.SelectedTintColor
        else -> NewSettingsDesign.resolvedCardElevatedColor()
    }
    val border = when {
        !enabled -> NewSettingsDesign.BorderColor.copy(alpha = 0.4f)
        danger -> NewSettingsDesign.DangerColor
        accent -> NewSettingsDesign.AccentColor
        else -> NewSettingsDesign.BorderColor
    }
    val fg = when {
        !enabled -> NewSettingsDesign.TextMutedColor
        danger -> NewSettingsDesign.DangerColor
        accent -> NewSettingsDesign.AccentColor
        else -> NewSettingsDesign.TextPrimaryColor
    }
    Box(
        modifier = Modifier
            .heightIn(min = 38.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(bg)
            .border(1.dp, border, RoundedCornerShape(9.dp))
            .clickable(enabled = enabled, onClick = rememberWrappedOnClick(onClick))
            .padding(horizontal = 10.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = fg,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun SmartSimulatorButton(
    label: String,
    badgeColor: Color,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .heightIn(min = 36.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(badgeColor.copy(alpha = 0.16f))
            .border(1.dp, badgeColor, RoundedCornerShape(9.dp))
            .clickable(onClick = rememberWrappedOnClick(onClick))
            .padding(horizontal = 10.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = badgeColor,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
private fun SmartPhasePagePickerRow(
    label: String,
    badgeText: String,
    badgeColor: Color,
    pageCount: Int,
    selectedPageIndex: Int,
    onSelectPage: (Int) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(NewSettingsDesign.ControlRowCornerRadius))
            .background(NewSettingsDesign.resolvedSurfaceColor())
            .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .padding(end = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SmartTinyBadge(badgeText, badgeColor)
            Text(
                text = label,
                color = NewSettingsDesign.TextPrimaryColor,
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (i in 0 until pageCount) {
                val isSelected = selectedPageIndex == i
                Box(
                    modifier = Modifier
                        .size(width = 40.dp, height = 36.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(
                            if (isSelected) badgeColor.copy(alpha = 0.25f)
                            else NewSettingsDesign.resolvedCardElevatedColor(),
                        )
                        .border(
                            width = if (isSelected) 1.5.dp else 1.dp,
                            color = if (isSelected) badgeColor else NewSettingsDesign.BorderColor,
                            shape = RoundedCornerShape(8.dp),
                        )
                        .clickable(onClick = rememberWrappedOnClick { onSelectPage(i) }),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "${i + 1}",
                        color = if (isSelected) badgeColor else NewSettingsDesign.TextPrimaryColor,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
    }
}

@Composable
private fun CategoryFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(NewSettingsDesign.OptionChipCornerRadius)
    Box(
        modifier = Modifier
            .heightIn(min = 40.dp)
            .clip(shape)
            .background(
                if (selected) NewSettingsDesign.SelectedTintColor
                else NewSettingsDesign.resolvedSurfaceColor(),
            )
            .border(
                width = if (selected) 1.5.dp else 1.dp,
                color = if (selected) NewSettingsDesign.AccentColor else NewSettingsDesign.BorderColor,
                shape = shape,
            )
            .clickable(onClick = rememberWrappedOnClick(onClick))
            .padding(horizontal = 12.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = if (selected) NewSettingsDesign.AccentColor else NewSettingsDesign.TextPrimaryColor,
            fontSize = 15.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
        )
    }
}

private sealed interface AdasCatalogEntry {
    data class Atomic(val atom: AdasAtomicButtonId) : AdasCatalogEntry
    data class Destination(val preset: LauncherDestinationPreset) : AdasCatalogEntry
    data class Phone(val preset: LauncherPhonePreset) : AdasCatalogEntry
}

@Composable
private fun CatalogContactCard(
    title: String,
    subtitle: String,
    iconRes: Int,
    colorHue: Float?,
    alreadyOnPage: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(AdasPanelBuilderDesign.CatalogCardCornerRadius)
    val contentColor = destinationContentColor(colorHue, LauncherThemeState.darkTheme)
    Row(
        modifier = modifier
            .heightIn(min = 56.dp)
            .clip(shape)
            .background(
                if (alreadyOnPage) NewSettingsDesign.SelectedTintColor
                else NewSettingsDesign.resolvedSurfaceColor(),
            )
            .border(
                width = if (alreadyOnPage) 1.5.dp else 1.dp,
                color = if (alreadyOnPage) NewSettingsDesign.AccentColor else NewSettingsDesign.BorderColor,
                shape = shape,
            )
            .clickable(onClick = rememberWrappedOnClick(onClick))
            .padding(
                horizontal = AdasPanelBuilderDesign.CatalogCardPaddingHorizontal,
                vertical = AdasPanelBuilderDesign.CatalogCardPaddingVertical,
            ),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(AdasPanelBuilderDesign.CatalogBadgeCornerRadius))
                .background(contentColor.copy(alpha = 0.14f))
                .border(
                    1.dp,
                    contentColor.copy(alpha = 0.50f),
                    RoundedCornerShape(AdasPanelBuilderDesign.CatalogBadgeCornerRadius),
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(id = iconRes),
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(20.dp),
            )
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = title,
                color = NewSettingsDesign.TextPrimaryColor,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                color = NewSettingsDesign.TextMutedColor,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun CatalogButtonCard(
    atom: AdasAtomicButtonId,
    alreadyOnPage: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(AdasPanelBuilderDesign.CatalogCardCornerRadius)
    val categoryAccent = when (atom.category) {
        AdasButtonCategory.CRUISE_ADAS -> Color(0xFF10B981)
        AdasButtonCategory.DRIVE_CHASSIS -> Color(0xFF3B82F6)
        AdasButtonCategory.LIGHTS_WIPERS -> Color(0xFFF59E0B)
        AdasButtonCategory.BODY_SEATS -> Color(0xFF8B5CF6)
        AdasButtonCategory.CAMERAS_DVR -> Color(0xFF06B6D4)
        AdasButtonCategory.CONTACTS -> Color(0xFFEC4899)
    }
    Row(
        modifier = modifier
            .heightIn(min = 56.dp)
            .clip(shape)
            .background(
                if (alreadyOnPage) NewSettingsDesign.SelectedTintColor
                else NewSettingsDesign.resolvedSurfaceColor(),
            )
            .border(
                width = if (alreadyOnPage) 1.5.dp else 1.dp,
                color = if (alreadyOnPage) NewSettingsDesign.AccentColor else NewSettingsDesign.BorderColor,
                shape = shape,
            )
            .clickable(onClick = rememberWrappedOnClick(onClick))
            .padding(
                horizontal = AdasPanelBuilderDesign.CatalogCardPaddingHorizontal,
                vertical = AdasPanelBuilderDesign.CatalogCardPaddingVertical,
            ),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(AdasPanelBuilderDesign.CatalogBadgeCornerRadius))
                .background(categoryAccent.copy(alpha = 0.16f))
                .border(1.dp, categoryAccent.copy(alpha = 0.65f), RoundedCornerShape(AdasPanelBuilderDesign.CatalogBadgeCornerRadius))
                .padding(horizontal = 7.dp, vertical = 5.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = atom.shortLabel,
                color = categoryAccent,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
            )
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = stringResource(atom.titleRes),
                color = NewSettingsDesign.TextPrimaryColor,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (atom.requiresCamd) {
                Text(
                    text = stringResource(R.string.adas_builder_badge_camd),
                    color = NewSettingsDesign.AccentColor,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

@Composable
private fun TemplateChoiceChip(
    title: String,
    accent: Boolean = false,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(NewSettingsDesign.OptionChipCornerRadius)
    Box(
        modifier = Modifier
            .heightIn(min = 44.dp)
            .clip(shape)
            .background(
                if (accent) NewSettingsDesign.SelectedTintColor
                else NewSettingsDesign.resolvedCardElevatedColor(),
            )
            .border(
                1.dp,
                if (accent) NewSettingsDesign.AccentColor else NewSettingsDesign.BorderColor,
                shape,
            )
            .clickable(onClick = rememberWrappedOnClick(onClick))
            .padding(horizontal = 14.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = title,
            color = if (accent) NewSettingsDesign.AccentColor else NewSettingsDesign.TextPrimaryColor,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}
