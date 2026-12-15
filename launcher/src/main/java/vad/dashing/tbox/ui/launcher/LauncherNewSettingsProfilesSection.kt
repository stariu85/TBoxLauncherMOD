package vad.dashing.tbox.ui.launcher

import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import vad.dashing.tbox.R
import vad.dashing.tbox.ui.rememberWrappedOnClick

/**
 * Car Settings → Profiles: editor for one driver profile (DRV1..DRV6).
 * Edits are persisted immediately; the seat memory preset selector assigns
 * one of the system memory presets M1..M6 to the profile.
 */
@Composable
internal fun NewSettingsProfilesSection(
    profileIndex: Int,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val profiles = rememberLauncherProfiles()
    val profile = profiles.firstOrNull { it.index == profileIndex } ?: return
    val memoryController = rememberSeatMemoryProfileController()
    val coroutineScope = rememberCoroutineScope()

    var fullNameInput by remember(profile.index) {
        mutableStateOf(resolveProfileFullName(context, profile.fullName, profile.index))
    }
    var shortNameInput by remember(profile.index) {
        mutableStateOf(resolveProfileShortName(profile.shortName, profile.index))
    }
    var selectedMemorySlot by remember(profile.index) {
        mutableStateOf(profile.memorySlot)
    }
    var showIconPicker by remember(profile.index) { mutableStateOf(false) }
    var savingGroup by remember(profile.index) {
        mutableStateOf<LauncherProfileContentGroup?>(null)
    }
    var dirtyGroups by remember(profile.index) {
        mutableStateOf(
            LauncherProfileContentGroup.entries.filter { group ->
                LauncherProfileSettingsStore.hasUnsavedChanges(context, profile.index, group)
            }.toSet()
        )
    }
    var savedGroups by remember(profile.index) {
        mutableStateOf(
            LauncherProfileContentGroup.entries.filter { group ->
                LauncherProfileSettingsStore.hasSnapshot(context, profile.index, group)
            }.toSet()
        )
    }
    var dirtyRefreshToken by remember(profile.index) { mutableStateOf(0) }

    LaunchedEffect(profile.index) {
        while (true) {
            delay(1000L)
            val token = dirtyRefreshToken
            val (latestDirtyGroups, latestSavedGroups) = withContext(Dispatchers.IO) {
                val dirty = LauncherProfileContentGroup.entries.filter { group ->
                    LauncherProfileSettingsStore.hasUnsavedChanges(context, profile.index, group)
                }.toSet()
                val saved = LauncherProfileContentGroup.entries.filter { group ->
                    LauncherProfileSettingsStore.hasSnapshot(context, profile.index, group)
                }.toSet()
                dirty to saved
            }
            if (token == dirtyRefreshToken) {
                dirtyGroups = latestDirtyGroups
                savedGroups = latestSavedGroups
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.Top,
        ) {
            // Top-left: profile icon picker.
            Box(
                modifier = Modifier
                    .size(76.dp)
                    .clip(RoundedCornerShape(NewSettingsDesign.CardCornerRadius))
                    .background(NewSettingsDesign.resolvedCardColor())
                    .border(
                        width = 1.dp,
                        color = NewSettingsDesign.BorderColor.copy(alpha = 0.5f),
                        shape = RoundedCornerShape(NewSettingsDesign.CardCornerRadius),
                    )
                    .clickable { showIconPicker = true },
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    painter = painterResource(
                        LauncherProfilesStore.iconResFor(profile.iconIndex)
                    ),
                    contentDescription = stringResource(R.string.new_settings_profile_icon),
                    modifier = Modifier.size(44.dp),
                    colorFilter = ColorFilter.tint(NewSettingsDesign.TextPrimaryColor),
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = shortNameInput,
                    onValueChange = { value ->
                        val limited = limitProfileShortName(value)
                        shortNameInput = limited
                        LauncherProfilesStore.setShortName(context, profile.index, limited)
                    },
                    label = { Text(stringResource(R.string.new_settings_profile_short_name)) },
                    supportingText = {
                        Text(
                            text = stringResource(
                                R.string.new_settings_profile_short_name_hint,
                                LAUNCHER_PROFILE_SHORT_NAME_MAX_LENGTH,
                            )
                        )
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    colors = profileTextFieldColors(),
                )
                OutlinedTextField(
                    value = fullNameInput,
                    onValueChange = { value ->
                        fullNameInput = value
                        LauncherProfilesStore.setFullName(context, profile.index, value)
                    },
                    label = { Text(stringResource(R.string.new_settings_profile_full_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    colors = profileTextFieldColors(),
                )
            }

            // Top-right: apply this profile.
            Box(
                modifier = Modifier
                    .height(NewSettingsDesign.ActionButtonMinHeight)
                    .clip(RoundedCornerShape(NewSettingsDesign.ActionButtonCornerRadius))
                    .background(NewSettingsDesign.AccentColor)
                    .clickable {
                        val appliedName = resolveProfileFullName(
                            context = context,
                            stored = fullNameInput,
                            index = profile.index,
                        )
                        memoryController.applyProfile(
                            profile = profile.copy(memorySlot = selectedMemorySlot),
                            displayName = appliedName,
                        )
                    }
                    .padding(
                        horizontal = NewSettingsDesign.ActionButtonPaddingHorizontal,
                        vertical = NewSettingsDesign.ControlRowPaddingVertical,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(R.string.new_settings_profile_apply),
                    color = NewSettingsDesign.OnAccentColor,
                    fontSize = NewSettingsDesign.ControlLabelSize,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = stringResource(R.string.new_settings_profile_memory_preset),
                color = NewSettingsDesign.TextPrimaryColor,
                fontSize = NewSettingsDesign.ControlLabelSize,
                fontWeight = FontWeight.SemiBold,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val memoryNoneLabel = stringResource(R.string.new_settings_profile_memory_none)
                for (slot in LAUNCHER_PROFILE_MEMORY_NONE..LAUNCHER_MEMORY_PRESET_COUNT) {
                    val isSelected = selectedMemorySlot == slot
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(56.dp)
                            .clip(RoundedCornerShape(NewSettingsDesign.ControlRowCornerRadius))
                            .background(
                                if (isSelected) NewSettingsDesign.SelectedTintColor
                                else NewSettingsDesign.resolvedCardColor(),
                            )
                            .then(
                                if (isSelected) {
                                    Modifier.border(
                                        width = 1.5.dp,
                                        color = NewSettingsDesign.AccentColor,
                                        shape = RoundedCornerShape(NewSettingsDesign.ControlRowCornerRadius),
                                    )
                                } else {
                                    Modifier
                                }
                            )
                            .clickable {
                                selectedMemorySlot = slot
                                LauncherProfilesStore.setMemorySlot(context, profile.index, slot)
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = if (slot == LAUNCHER_PROFILE_MEMORY_NONE) {
                                memoryNoneLabel
                            } else {
                                "M$slot"
                            },
                            color = if (isSelected) NewSettingsDesign.AccentColor
                            else NewSettingsDesign.TextPrimaryColor,
                            fontSize = if (slot == LAUNCHER_PROFILE_MEMORY_NONE) 16.sp else 20.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }
            Text(
                text = stringResource(R.string.new_settings_profile_memory_preset_hint),
                color = NewSettingsDesign.TextSecondaryColor,
                fontSize = NewSettingsDesign.HelperTextSize,
            )
        }

        NewSettingsSectionCard(compact = true) {
            NewSettingsToggleRow(
                label = stringResource(R.string.new_settings_profile_boot_picker),
                description = stringResource(R.string.new_settings_profile_boot_picker_desc),
                active = profile.showInBootPicker,
                onClick = {
                    LauncherProfilesStore.setShowInBootPicker(
                        context = context,
                        index = profile.index,
                        enabled = !profile.showInBootPicker,
                    )
                },
            )
        }

        NewSettingsSectionCard(
            title = stringResource(R.string.new_settings_profile_current_params_title),
        ) {
            for (group in LauncherProfileContentGroup.entries) {
                val labelRes = launcherProfileContentGroupLabelRes(group)
                val label = stringResource(labelRes)
                ProfileSaveGroupRow(
                    label = label,
                    buttonLabel = stringResource(R.string.new_settings_profile_save_to_profile),
                    saved = group in savedGroups,
                    enabled = savingGroup == null && group in dirtyGroups,
                    onClick = {
                        if (savingGroup != null) return@ProfileSaveGroupRow
                        savingGroup = group
                        coroutineScope.launch {
                            val saved = LauncherProfileSettingsStore.saveGroup(
                                context = context,
                                profileIndex = profile.index,
                                group = group,
                            )
                            val (stillDirty, groupSaved) = withContext(Dispatchers.IO) {
                                val dirty = if (saved) {
                                    LauncherProfileSettingsStore.hasUnsavedChanges(
                                        context = context,
                                        profileIndex = profile.index,
                                        group = group,
                                    )
                                } else {
                                    true
                                }
                                val snapshot = LauncherProfileSettingsStore.hasSnapshot(
                                    context = context,
                                    profileIndex = profile.index,
                                    group = group,
                                )
                                dirty to snapshot
                            }
                            savingGroup = null
                            dirtyRefreshToken++
                            dirtyGroups = if (stillDirty) dirtyGroups + group else dirtyGroups - group
                            savedGroups = if (groupSaved) savedGroups + group else savedGroups - group
                            val toastText = if (saved) {
                                context.getString(
                                    R.string.new_settings_profile_saved_group_toast,
                                    label,
                                )
                            } else {
                                context.getString(R.string.new_settings_profile_save_group_failed)
                            }
                            Toast.makeText(context, toastText, Toast.LENGTH_SHORT).show()
                        }
                    },
                )
            }
        }
    }

    if (showIconPicker) {
        ProfileIconPickerDialog(
            currentIconIndex = profile.iconIndex,
            onSelect = { iconIndex ->
                LauncherProfilesStore.setIcon(context, profile.index, iconIndex)
                showIconPicker = false
            },
            onDismiss = { showIconPicker = false },
        )
    }
}

@Composable
private fun profileTextFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = NewSettingsDesign.TextPrimaryColor,
    unfocusedTextColor = NewSettingsDesign.TextPrimaryColor,
    focusedBorderColor = NewSettingsDesign.AccentColor,
    unfocusedBorderColor = NewSettingsDesign.BorderColor.copy(alpha = 0.6f),
    focusedLabelColor = NewSettingsDesign.AccentColor,
    unfocusedLabelColor = NewSettingsDesign.TextSecondaryColor,
    cursorColor = NewSettingsDesign.AccentColor,
    focusedSupportingTextColor = NewSettingsDesign.TextSecondaryColor,
    unfocusedSupportingTextColor = NewSettingsDesign.TextMutedColor,
)

internal fun launcherProfileContentGroupLabelRes(group: LauncherProfileContentGroup): Int = when (group) {
    LauncherProfileContentGroup.WALLPAPERS -> R.string.new_settings_profile_group_wallpapers
    LauncherProfileContentGroup.BOTTOM_BAR -> R.string.new_settings_profile_group_bottom_bar
    LauncherProfileContentGroup.TOP_BAR -> R.string.new_settings_profile_group_top_bar
    LauncherProfileContentGroup.SHADE -> R.string.new_settings_profile_group_shade
    LauncherProfileContentGroup.ADAS_PANEL -> R.string.new_settings_profile_group_adas_panel
    LauncherProfileContentGroup.HOME -> R.string.new_settings_profile_group_home
}

@Composable
private fun ProfileSaveGroupRow(
    label: String,
    buttonLabel: String,
    saved: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val wrappedOnClick = rememberWrappedOnClick(onClick)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = NewSettingsDesign.ControlRowMinHeight)
            .clip(RoundedCornerShape(NewSettingsDesign.ControlRowCornerRadius))
            .padding(
                horizontal = NewSettingsDesign.ControlRowPaddingHorizontal,
                vertical = NewSettingsDesign.ControlRowPaddingVertical,
            ),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                color = NewSettingsDesign.TextPrimaryColor,
                fontSize = NewSettingsDesign.ControlLabelSize,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (saved) {
                Icon(
                    imageVector = Icons.Filled.Check,
                    contentDescription = stringResource(R.string.new_settings_profile_group_saved),
                    tint = NewSettingsDesign.SuccessColor,
                    modifier = Modifier.size(22.dp),
                )
            }
        }
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(NewSettingsDesign.ActionButtonCornerRadius))
                .background(
                    if (enabled) NewSettingsDesign.AccentColor
                    else NewSettingsDesign.TextMutedColor.copy(alpha = 0.35f),
                )
                .clickable(enabled = enabled, onClick = wrappedOnClick)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = buttonLabel,
                color = if (enabled) NewSettingsDesign.OnAccentColor
                else NewSettingsDesign.TextMutedColor,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
private fun ProfileIconPickerDialog(
    currentIconIndex: Int,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val iconShape = RoundedCornerShape(NewSettingsDesign.ControlRowCornerRadius)
    LauncherDarkAlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stringResource(R.string.new_settings_profile_icon_picker_title),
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
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val columns = 6
                LauncherProfilesStore.profileIconPickerOrder.chunked(columns).forEach { rowIcons ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        rowIcons.forEach { iconIndex ->
                            val isSelected = iconIndex == currentIconIndex
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .aspectRatio(1f)
                                    .clip(iconShape)
                                    .background(
                                        if (isSelected) NewSettingsDesign.SelectedTintColor
                                        else NewSettingsDesign.resolvedSurfaceColor(),
                                    )
                                    .border(
                                        width = if (isSelected) 2.dp else 1.dp,
                                        color = if (isSelected) NewSettingsDesign.AccentColor
                                        else NewSettingsDesign.BorderColor.copy(alpha = 0.35f),
                                        shape = iconShape,
                                    )
                                    .clickable { onSelect(iconIndex) },
                                contentAlignment = Alignment.Center,
                            ) {
                                Image(
                                    painter = painterResource(
                                        LauncherProfilesStore.iconResFor(iconIndex)
                                    ),
                                    contentDescription = null,
                                    modifier = Modifier.size(30.dp),
                                    colorFilter = ColorFilter.tint(
                                        if (isSelected) NewSettingsDesign.AccentColor
                                        else NewSettingsDesign.TextPrimaryColor,
                                    ),
                                )
                            }
                        }
                        repeat(columns - rowIcons.size) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_close))
            }
        },
    )
}
