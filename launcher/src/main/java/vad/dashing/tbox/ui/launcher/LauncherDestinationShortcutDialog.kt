package vad.dashing.tbox.ui.launcher

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import vad.dashing.tbox.R

@Composable
internal fun LauncherDestinationShortcutDialog(
    visible: Boolean,
    initialItem: LauncherHomeItem.Destination? = null,
    onDismiss: () -> Unit,
    onSave: (iconName: String, title: String, url: String, colorHue: Float?, openInProgramWindow: Boolean) -> Unit,
) {
    LauncherDestinationShortcutDialog(
        visible = visible,
        initialTitle = initialItem?.title,
        initialUrl = initialItem?.url,
        initialIconName = initialItem?.iconName ?: "house",
        initialColorHue = initialItem?.colorHue,
        initialOpenInProgramWindow = initialItem?.openInProgramWindow ?: false,
        onDismiss = onDismiss,
        onSave = onSave,
    )
}

@Composable
internal fun LauncherDestinationShortcutDialog(
    visible: Boolean,
    initialTitle: String?,
    initialUrl: String?,
    initialIconName: String = "house",
    initialColorHue: Float? = null,
    initialOpenInProgramWindow: Boolean = false,
    onDismiss: () -> Unit,
    onSave: (iconName: String, title: String, url: String, colorHue: Float?, openInProgramWindow: Boolean) -> Unit,
) {
    if (!visible) return
    val defaultTitle = stringResource(R.string.launcher_destination_default_name)
    @Suppress("DEPRECATION")
    val clipboardManager = LocalClipboardManager.current
    val scrollState = rememberScrollState()
    val titleBringIntoView = remember { BringIntoViewRequester() }
    val linkBringIntoView = remember { BringIntoViewRequester() }
    var titleFocused by remember(visible) { mutableStateOf(false) }
    var linkFocused by remember(visible) { mutableStateOf(false) }
    var selectedIcon by remember(visible, initialIconName) {
        mutableStateOf(initialIconName.ifBlank { "house" })
    }
    val initialIconScrollIndex = remember(visible, initialIconName) {
        val targetKey = initialIconName.ifBlank { "house" }
        val index = LAUNCHER_DESTINATION_ICONS.indexOfFirst { it.key == targetKey }
        if (index >= 15) index else 0
    }
    val iconGridState = rememberLazyGridState(initialFirstVisibleItemIndex = initialIconScrollIndex)
    var colorHue by remember(visible, initialColorHue) {
        mutableStateOf(initialColorHue)
    }
    var title by remember(visible, initialTitle) {
        mutableStateOf(initialTitle ?: defaultTitle)
    }
    var url by remember(visible, initialUrl) {
        mutableStateOf(initialUrl ?: "")
    }
    var openInProgramWindow by remember(visible, initialOpenInProgramWindow) {
        mutableStateOf(initialOpenInProgramWindow)
    }
    val normalizedUrl = normalizeDestinationLink(url)
    val canSave = title.isNotBlank() && normalizedUrl != null
    val darkTheme = LauncherThemeState.darkTheme
    val selectedColor = destinationContentColor(colorHue, darkTheme)
    val automaticColorValue = if (darkTheme) {
        LAUNCHER_DESTINATION_LIGHT_GRAY
    } else {
        LAUNCHER_DESTINATION_GRAPHITE
    }
    val hueGradient = remember {
        (0..360 step 60).map { hue -> destinationHueColor(hue.toFloat()) }
    }
    val density = LocalDensity.current
    val imeBottomPx = WindowInsets.ime.getBottom(density)
    LaunchedEffect(titleFocused, imeBottomPx) {
        if (titleFocused) {
            delay(80)
            titleBringIntoView.bringIntoView()
        }
    }
    LaunchedEffect(linkFocused, imeBottomPx) {
        if (linkFocused) {
            delay(80)
            linkBringIntoView.bringIntoView()
        }
    }

    LauncherDarkAlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stringResource(R.string.launcher_destination_dialog_title),
                color = LauncherColors.TextPrimary,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(scrollState),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = stringResource(R.string.launcher_destination_icon),
                    color = LauncherColors.TextSecondary,
                    fontSize = 12.sp,
                )
                LazyVerticalGrid(
                    state = iconGridState,
                    columns = GridCells.Fixed(5),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 220.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(LAUNCHER_DESTINATION_ICONS, key = { it.key }) { option ->
                        val selected = option.key == selectedIcon
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(
                                    if (selected) LauncherColors.AccentCyan.copy(alpha = 0.25f)
                                    else LauncherColors.CardDarkElevated.copy(alpha = 0.4f)
                                )
                                .border(
                                    width = 1.dp,
                                    color = if (selected) LauncherColors.AccentCyan
                                    else LauncherColors.TextMuted.copy(alpha = 0.2f),
                                    shape = RoundedCornerShape(10.dp),
                                )
                                .clickable { selectedIcon = option.key },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                painter = painterResource(option.drawableRes),
                                contentDescription = option.key,
                                tint = if (selected) LauncherColors.AccentCyan else LauncherColors.TextPrimary,
                                modifier = Modifier.size(26.dp),
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it.take(40) },
                    label = { Text(stringResource(R.string.launcher_destination_name)) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .bringIntoViewRequester(titleBringIntoView)
                        .onFocusChanged { titleFocused = it.isFocused },
                    colors = destinationTextFieldColors(),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = stringResource(R.string.launcher_destination_color),
                        color = LauncherColors.TextSecondary,
                        fontSize = 12.sp,
                        modifier = Modifier.weight(1f),
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        LAUNCHER_DESTINATION_SYSTEM_COLORS.forEach { option ->
                            val selected = colorHue == option.value ||
                                (colorHue == null && option.value == automaticColorValue)
                            Box(
                                modifier = Modifier
                                    .size(20.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(option.color)
                                    .border(
                                        width = if (selected) 2.dp else 1.dp,
                                        color = if (selected) LauncherColors.AccentCyan
                                        else LauncherColors.TextMuted.copy(alpha = 0.4f),
                                        shape = RoundedCornerShape(6.dp),
                                    )
                                    .clickable { colorHue = option.value },
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .size(20.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(selectedColor)
                            .border(2.dp, LauncherColors.AccentCyan, RoundedCornerShape(6.dp)),
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(36.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(12.dp)
                            .align(Alignment.Center)
                            .clip(RoundedCornerShape(6.dp))
                            .background(Brush.horizontalGradient(hueGradient)),
                    )
                    Slider(
                        value = colorHue?.takeIf { it >= 0f } ?: LAUNCHER_DESTINATION_DEFAULT_HUE,
                        onValueChange = { colorHue = it },
                        valueRange = 0f..360f,
                        modifier = Modifier.fillMaxWidth(),
                        colors = SliderDefaults.colors(
                            thumbColor = selectedColor,
                            activeTrackColor = Color.Transparent,
                            inactiveTrackColor = Color.Transparent,
                        ),
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .bringIntoViewRequester(linkBringIntoView),
                ) {
                    OutlinedTextField(
                        value = url,
                        onValueChange = { url = it },
                        label = { Text(stringResource(R.string.launcher_destination_link)) },
                        placeholder = { Text(stringResource(R.string.launcher_destination_link_hint)) },
                        singleLine = true,
                        isError = url.isNotBlank() && normalizedUrl == null,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = if (linkFocused) 36.dp else 0.dp)
                            .onFocusChanged { linkFocused = it.isFocused },
                        colors = destinationTextFieldColors(),
                    )
                    if (linkFocused) {
                        Text(
                            text = stringResource(R.string.launcher_destination_paste),
                            color = LauncherColors.AccentCyan,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .clip(RoundedCornerShape(8.dp))
                                .background(LauncherColors.AccentCyan.copy(alpha = 0.16f))
                                .border(1.dp, LauncherColors.AccentCyan.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
                                .clickable {
                                    clipboardManager.getText()?.text?.let { clip -> url = clip }
                                }
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(LauncherColors.CardDarkElevated.copy(alpha = 0.38f))
                        .clickable { openInProgramWindow = !openInProgramWindow }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = stringResource(R.string.launcher_destination_open_in_program_window),
                        color = LauncherColors.TextPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.weight(1f),
                    )
                    Switch(
                        checked = openInProgramWindow,
                        onCheckedChange = { openInProgramWindow = it },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = LauncherColors.AccentCyan,
                            checkedTrackColor = LauncherColors.AccentCyan.copy(alpha = 0.35f),
                        ),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val link = normalizedUrl ?: return@TextButton
                    onSave(selectedIcon, title.trim(), link, colorHue, openInProgramWindow)
                },
                enabled = canSave,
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
}

@Composable
private fun destinationTextFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = LauncherColors.TextPrimary,
    unfocusedTextColor = LauncherColors.TextPrimary,
    focusedBorderColor = LauncherColors.AccentCyan,
    unfocusedBorderColor = LauncherColors.TextMuted.copy(alpha = 0.4f),
)
