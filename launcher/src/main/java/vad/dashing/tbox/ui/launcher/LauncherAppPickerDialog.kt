package vad.dashing.tbox.ui.launcher

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import vad.dashing.tbox.R
import vad.dashing.tbox.ui.LaunchableAppEntry
import vad.dashing.tbox.ui.theme.tboxCaption
import java.util.UUID
import kotlin.math.roundToInt

private const val APP_PICKER_LIST_SCALE = 1.3f

@Composable
internal fun LauncherAppPickerMultiSelectDialog(
    visible: Boolean,
    title: String,
    apps: List<LaunchableAppEntry>,
    initialSelectedPackages: Set<String>,
    onDismiss: () -> Unit,
    onConfirm: (Set<String>) -> Unit,
) {
    if (!visible) return
    var selectedSet by remember(initialSelectedPackages) {
        mutableStateOf(
            if (initialSelectedPackages.isNotEmpty()) initialSelectedPackages
            else apps.firstOrNull()?.packageName?.let { setOf(it) } ?: emptySet()
        )
    }

    LauncherDarkAlertDialog(
        onDismissRequest = { /* user requested close only via done button */ },
        title = { Text(title) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                apps.forEach { app ->
                    val isChecked = app.packageName in selectedSet
                    val toggleCheck = {
                        selectedSet = if (isChecked) {
                            if (selectedSet.size > 1) selectedSet - app.packageName else selectedSet
                        } else {
                            selectedSet + app.packageName
                        }
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(onClick = toggleCheck)
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (app.icon != null) {
                            Image(
                                bitmap = app.icon,
                                contentDescription = app.label,
                                modifier = Modifier.size(32.dp),
                                contentScale = ContentScale.Fit,
                            )
                        }
                        Text(
                            text = app.label,
                            color = LauncherColors.TextPrimary,
                            fontSize = 14.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Checkbox(
                            checked = isChecked,
                            onCheckedChange = { toggleCheck() },
                            colors = CheckboxDefaults.colors(
                                checkedColor = LauncherColors.AccentCyan,
                                uncheckedColor = LauncherColors.TextMuted,
                                checkmarkColor = Color.Black,
                            ),
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onConfirm(selectedSet)
                    onDismiss()
                }
            ) {
                Text(
                    text = stringResource(R.string.launcher_app_drawer_done),
                    color = LauncherColors.AccentCyan,
                    fontWeight = FontWeight.Bold,
                )
            }
        },
    )
}

@Composable
internal fun LauncherAppPickerDialog(
    visible: Boolean,
    title: String,
    apps: List<LaunchableAppEntry>,
    onDismiss: () -> Unit,
    onPick: (LaunchableAppEntry) -> Unit,
) {
    if (!visible) return
    LauncherDarkAlertDialog(
        onDismissRequest = onDismiss,
        maxWidth = LAUNCHER_ENLARGED_DIALOG_MAX_WIDTH,
        title = { Text(title) },
        text = {
            CompositionLocalProvider(
                LocalDensity provides Density(
                    density = LocalDensity.current.density * APP_PICKER_LIST_SCALE,
                    fontScale = LocalDensity.current.fontScale,
                ),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    apps.forEach { app ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    onPick(app)
                                    onDismiss()
                                }
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            if (app.icon != null) {
                                Image(
                                    bitmap = app.icon,
                                    contentDescription = app.label,
                                    modifier = Modifier.size(32.dp),
                                    contentScale = ContentScale.Fit,
                                )
                            }
                            Text(
                                text = app.label,
                                color = LauncherColors.TextPrimary,
                                fontSize = 14.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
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
private fun rememberSplitPaneWidthsDp(ratio: Float): Pair<Int, Int> {
    val density = LocalDensity.current.density
    val screenWidthDp = LocalConfiguration.current.screenWidthDp
    val splitBoundsPx = LauncherEmbeddedBoundsState.splitBounds()?.width()
    val totalWidthDp = remember(splitBoundsPx, density, screenWidthDp) {
        if (splitBoundsPx != null && splitBoundsPx > 0) {
            (splitBoundsPx / density).roundToInt()
        } else {
            screenWidthDp
        }
    }
    val leftDp = (totalWidthDp * ratio).roundToInt()
    val rightDp = (totalWidthDp - leftDp).coerceAtLeast(0)
    return leftDp to rightDp
}

@Composable
internal fun LauncherSplitPresetCreateDialog(
    visible: Boolean,
    apps: List<LaunchableAppEntry>,
    initialPreset: LauncherSplitPreset? = null,
    pinToHomeOnSave: Boolean = true,
    onDismiss: () -> Unit,
    onSaved: () -> Unit = {},
) {
    val context = LocalContext.current
    val newPresetName = stringResource(R.string.launcher_split_new_preset)
    if (!visible) return

    var editing by remember(visible, initialPreset?.id) {
        mutableStateOf(
            initialPreset ?: LauncherSplitPreset(
                id = UUID.randomUUID().toString(),
                name = newPresetName,
                leftPackage = "",
                rightPackage = "",
            ),
        )
    }
    var pickSide by remember { mutableStateOf<String?>(null) }

    val draft = editing
    var name by remember(draft.id) { mutableStateOf(draft.name) }
    var ratio by remember(draft.id) { mutableFloatStateOf(draft.leftRatio) }
    val leftLabel = apps.firstOrNull { it.packageName == draft.leftPackage }?.label ?: draft.leftPackage
    val rightLabel = apps.firstOrNull { it.packageName == draft.rightPackage }?.label ?: draft.rightPackage
    val (leftDp, rightDp) = rememberSplitPaneWidthsDp(ratio)
    val leftPct = (ratio * 100).roundToInt()
    val rightPct = 100 - leftPct

    LauncherDarkAlertDialog(
        onDismissRequest = onDismiss,
        textScale = LAUNCHER_DIALOG_TEXT_SCALE,
        title = {
            Text(
                if (initialPreset != null) stringResource(R.string.launcher_split_edit_preset)
                else stringResource(R.string.launcher_home_add_split),
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.launcher_split_preset_name)) },
                )
                LauncherSplitPickRow(
                    stringResource(R.string.launcher_split_left),
                    leftLabel.takeIf { draft.leftPackage.isNotBlank() }
                        ?.let { LaunchableAppEntry(draft.leftPackage, it, null, null) },
                    { pickSide = "left" },
                )
                LauncherSplitPickRow(
                    stringResource(R.string.launcher_split_right),
                    rightLabel.takeIf { draft.rightPackage.isNotBlank() }
                        ?.let { LaunchableAppEntry(draft.rightPackage, it, null, null) },
                    { pickSide = "right" },
                )
                Text(
                    "${stringResource(R.string.launcher_split_ratio)}: $leftPct% ($leftDp dp) / $rightPct% ($rightDp dp)",
                    fontSize = 12.sp,
                    color = LauncherColors.TextSecondary,
                )
                Slider(value = ratio, onValueChange = { ratio = it }, valueRange = 0.2f..0.8f)
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    if (name.isBlank() || draft.leftPackage.isBlank() || draft.rightPackage.isBlank()) return@TextButton
                    val saved = draft.copy(name = name, leftRatio = ratio)
                    LauncherSplitPresetStore.upsertPreset(context, saved)
                    if (pinToHomeOnSave) {
                        LauncherHomeStore.addSplit(context, saved.id)
                    }
                    onSaved()
                    onDismiss()
                },
                enabled = name.isNotBlank() && draft.leftPackage.isNotBlank() && draft.rightPackage.isNotBlank(),
            ) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )

    if (pickSide != null) {
        LauncherAppPickerDialog(
            visible = true,
            title = if (pickSide == "left") stringResource(R.string.launcher_split_pick_left)
            else stringResource(R.string.launcher_split_pick_right),
            apps = apps,
            onDismiss = { pickSide = null },
            onPick = { entry ->
                editing = if (pickSide == "left") {
                    editing.copy(leftPackage = entry.packageName)
                } else {
                    editing.copy(rightPackage = entry.packageName)
                }
                pickSide = null
            },
        )
    }
}

@Composable
internal fun LauncherSplitPresetsDialog(
    visible: Boolean,
    apps: List<LaunchableAppEntry>,
    configRevision: Int,
    onDismiss: () -> Unit,
    onPresetsChanged: () -> Unit,
    onPinToHome: (String) -> Unit = {},
) {
    val context = LocalContext.current
    val newPresetName = stringResource(R.string.launcher_split_new_preset)
    if (!visible) return
    var presets by remember(context, configRevision) { mutableStateOf(LauncherSplitPresetStore.loadPresets(context)) }
    var editing by remember { mutableStateOf<LauncherSplitPreset?>(null) }
    var pickSide by remember { mutableStateOf<String?>(null) }

    if (editing != null) {
        val draft = editing!!
        var name by remember(draft.id) { mutableStateOf(draft.name) }
        var ratio by remember(draft.id) { mutableFloatStateOf(draft.leftRatio) }
        val leftLabel = apps.firstOrNull { it.packageName == draft.leftPackage }?.label ?: draft.leftPackage
        val rightLabel = apps.firstOrNull { it.packageName == draft.rightPackage }?.label ?: draft.rightPackage
        val (leftDp, rightDp) = rememberSplitPaneWidthsDp(ratio)
        val leftPct = (ratio * 100).roundToInt()
        val rightPct = 100 - leftPct

        LauncherDarkAlertDialog(
            onDismissRequest = { editing = null },
            textScale = LAUNCHER_DIALOG_TEXT_SCALE,
            title = { Text(stringResource(R.string.launcher_split_edit_preset)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text(stringResource(R.string.launcher_split_preset_name)) })
                    LauncherSplitPickRow(stringResource(R.string.launcher_split_left), leftLabel.takeIf { draft.leftPackage.isNotBlank() }?.let { LaunchableAppEntry(draft.leftPackage, it, null, null) }, { pickSide = "left" })
                    LauncherSplitPickRow(stringResource(R.string.launcher_split_right), rightLabel.takeIf { draft.rightPackage.isNotBlank() }?.let { LaunchableAppEntry(draft.rightPackage, it, null, null) }, { pickSide = "right" })
                    Text("${stringResource(R.string.launcher_split_ratio)}: $leftPct% ($leftDp dp) / $rightPct% ($rightDp dp)", fontSize = 12.sp, color = LauncherColors.TextSecondary)
                    Slider(value = ratio, onValueChange = { ratio = it }, valueRange = 0.2f..0.8f)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (name.isNotBlank() && draft.leftPackage.isNotBlank() && draft.rightPackage.isNotBlank()) {
                        val saved = draft.copy(name = name, leftRatio = ratio)
                        LauncherSplitPresetStore.upsertPreset(context, saved)
                        presets = LauncherSplitPresetStore.loadPresets(context)
                        onPresetsChanged()
                        editing = null
                    }
                }) { Text(stringResource(R.string.action_save)) }
            },
            dismissButton = { TextButton(onClick = { editing = null }) { Text(stringResource(R.string.action_cancel)) } },
        )

        if (pickSide != null) {
            LauncherAppPickerDialog(
                visible = true,
                title = if (pickSide == "left") stringResource(R.string.launcher_split_pick_left)
                else stringResource(R.string.launcher_split_pick_right),
                apps = apps,
                onDismiss = { pickSide = null },
                onPick = { entry ->
                    editing = if (pickSide == "left") {
                        editing!!.copy(leftPackage = entry.packageName)
                    } else {
                        editing!!.copy(rightPackage = entry.packageName)
                    }
                    pickSide = null
                },
            )
        }

        return
    }

    LauncherDarkAlertDialog(
        onDismissRequest = onDismiss,
        textScale = LAUNCHER_DIALOG_TEXT_SCALE,
        title = { Text(stringResource(R.string.launcher_split_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (presets.isEmpty()) {
                    Text(stringResource(R.string.launcher_split_no_presets), fontSize = 13.sp, color = LauncherColors.TextSecondary)
                }
                presets.forEach { preset ->
                    val (leftDp, rightDp) = rememberSplitPaneWidthsDp(preset.leftRatio)
                    val leftPct = (preset.leftRatio * 100).roundToInt()
                    val rightPct = 100 - leftPct
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(LauncherColors.CardDark)
                            .clickable { launchSplitPreset(context, preset, apps) }
                            .padding(10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(preset.name, color = LauncherColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                            Text(
                                "$leftPct% ($leftDp dp) / $rightPct% ($rightDp dp) · ${preset.leftPackage.substringAfterLast('.')} | ${preset.rightPackage.substringAfterLast('.')}",
                                color = LauncherColors.TextMuted,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        TextButton(onClick = { editing = preset }) { Text("✎") }
                        TextButton(onClick = { onPinToHome(preset.id) }) { Text("+") }
                        TextButton(onClick = {
                            LauncherSplitPresetStore.deletePreset(context, preset.id)
                            presets = LauncherSplitPresetStore.loadPresets(context)
                            onPresetsChanged()
                        }) { Text("✕") }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                editing = LauncherSplitPreset(
                    id = UUID.randomUUID().toString(),
                    name = newPresetName,
                    leftPackage = "",
                    rightPackage = "",
                )
            }) { Text(stringResource(R.string.launcher_split_add_preset)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@Composable
internal fun LauncherSplitModeDialog(
    visible: Boolean,
    apps: List<LaunchableAppEntry>,
    onDismiss: () -> Unit,
    onLaunch: (LaunchableAppEntry, LaunchableAppEntry) -> Unit,
) {
    if (!visible || apps.size < 2) return
    var left by remember(visible) { mutableStateOf<LaunchableAppEntry?>(apps.firstOrNull()) }
    var right by remember(visible) { mutableStateOf<LaunchableAppEntry?>(apps.getOrNull(1)) }
    var pickingSide by remember { mutableStateOf<String?>(null) }

    if (pickingSide != null) {
        LauncherAppPickerDialog(
            visible = true,
            title = if (pickingSide == "left") {
                stringResource(R.string.launcher_split_pick_left)
            } else {
                stringResource(R.string.launcher_split_pick_right)
            },
            apps = apps,
            onDismiss = { pickingSide = null },
            onPick = { entry ->
                if (pickingSide == "left") left = entry else right = entry
                pickingSide = null
            },
        )
    }

    LauncherDarkAlertDialog(
        onDismissRequest = onDismiss,
        textScale = LAUNCHER_DIALOG_TEXT_SCALE,
        title = { Text(stringResource(R.string.launcher_split_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = stringResource(R.string.launcher_split_hint),
                    style = MaterialTheme.typography.tboxCaption,
                    color = LauncherColors.TextSecondary,
                    fontSize = 13.sp,
                )
                LauncherSplitPickRow(
                    label = stringResource(R.string.launcher_split_left),
                    app = left,
                    onClick = { pickingSide = "left" },
                )
                LauncherSplitPickRow(
                    label = stringResource(R.string.launcher_split_right),
                    app = right,
                    onClick = { pickingSide = "right" },
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val l = left
                    val r = right
                    if (l != null && r != null && l.packageName != r.packageName) {
                        onLaunch(l, r)
                        onDismiss()
                    }
                },
                enabled = left != null && right != null && left?.packageName != right?.packageName,
            ) {
                Text(stringResource(R.string.launcher_split_launch))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}

@Composable
private fun LauncherSplitPickRow(
    label: String,
    app: LaunchableAppEntry?,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(LauncherColors.CardDark)
            .clickable(onClick = onClick)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, color = LauncherColors.TextSecondary, fontSize = 13.sp)
        Text(
            text = app?.label ?: "—",
            color = LauncherColors.TextPrimary,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
