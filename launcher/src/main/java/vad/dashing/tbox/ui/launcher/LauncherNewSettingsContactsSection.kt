package vad.dashing.tbox.ui.launcher

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import vad.dashing.tbox.R
import vad.dashing.tbox.phone.PhoneDialCallActivity
import vad.dashing.tbox.phone.dialPhoneNumberOrRequestPermission
import vad.dashing.tbox.phone.hasCallPhonePermission
import vad.dashing.tbox.phone.normalizeDialPhoneNumber
import vad.dashing.tbox.ui.rememberWrappedOnClick

@Composable
internal fun NewSettingsContactsSection(
    subcategoryId: String,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val isDark = LauncherThemeState.darkTheme
    val destinationsRevision by LauncherDestinationPresetStore.revisionFlow.collectAsStateWithLifecycle()
    val phonesRevision by LauncherPhonePresetStore.revisionFlow.collectAsStateWithLifecycle()

    val destinationPresets = remember(context, destinationsRevision) {
        LauncherDestinationPresetStore.loadPresets(context)
    }
    val phonePresets = remember(context, phonesRevision) {
        LauncherPhonePresetStore.loadPresets(context)
    }

    var showDestinationDialog by remember { mutableStateOf(false) }
    var editingDestination by remember { mutableStateOf<LauncherDestinationPreset?>(null) }

    var showPhoneDialog by remember { mutableStateOf(false) }
    var editingPhone by remember { mutableStateOf<LauncherPhonePreset?>(null) }

    val isPhonesTab = subcategoryId == NEW_SETTINGS_SUBCATEGORY_CONTACTS_PHONES_ID
    val isPhoneBookTab = subcategoryId == NEW_SETTINGS_SUBCATEGORY_CONTACTS_PHONE_BOOK_ID
    val quickDialNumbers = remember(phonePresets) {
        phonePresets.mapNotNull { normalizeDialPhoneNumber(it.number).takeIf(String::isNotEmpty) }.toSet()
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    var permissionCheckTick by remember { mutableIntStateOf(0) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                permissionCheckTick++
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val hasCallPerm = remember(context, permissionCheckTick) { hasCallPhonePermission(context) }

    Column(
        modifier = modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(NewSettingsDesign.ContentSectionSpacing),
    ) {
        if ((isPhonesTab || isPhoneBookTab) && !hasCallPerm) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(NewSettingsDesign.CardCornerRadius))
                    .background(NewSettingsDesign.WarningColor.copy(alpha = 0.14f))
                    .border(
                        1.dp,
                        NewSettingsDesign.WarningColor.copy(alpha = 0.45f),
                        RoundedCornerShape(NewSettingsDesign.CardCornerRadius),
                    )
                    .padding(NewSettingsDesign.CardPadding),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = stringResource(R.string.launcher_permission_call_phone_title),
                        color = NewSettingsDesign.TextPrimaryColor,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = stringResource(R.string.launcher_permission_call_phone_desc),
                        color = NewSettingsDesign.TextSecondaryColor,
                        fontSize = 13.sp,
                    )
                }
                ContactsActionChip(
                    label = stringResource(R.string.launcher_permission_request_action),
                    accent = NewSettingsDesign.WarningColor,
                    onClick = { PhoneDialCallActivity.startPermissionRequest(context) },
                )
            }
        }

        if (!isPhoneBookTab) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Start,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val addClick = rememberWrappedOnClick {
                    if (isPhonesTab) {
                        editingPhone = null
                        showPhoneDialog = true
                    } else {
                        editingDestination = null
                        showDestinationDialog = true
                    }
                }
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(NewSettingsDesign.ActionButtonCornerRadius))
                        .background(NewSettingsDesign.AccentColor.copy(alpha = 0.18f))
                        .border(
                            1.dp,
                            NewSettingsDesign.AccentColor.copy(alpha = 0.55f),
                            RoundedCornerShape(NewSettingsDesign.ActionButtonCornerRadius),
                        )
                        .clickable(onClick = addClick)
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Add,
                        contentDescription = null,
                        tint = NewSettingsDesign.AccentColor,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = stringResource(
                            if (isPhonesTab) R.string.contacts_add_phone else R.string.contacts_add_destination,
                        ),
                        color = NewSettingsDesign.TextPrimaryColor,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }

        if (isPhoneBookTab) {
            NewSettingsPhoneBookTab(
                quickDialNumbers = quickDialNumbers,
                onAddToQuickDial = { name, number ->
                    editingPhone = LauncherPhonePreset(
                        id = "",
                        name = name,
                        number = number,
                    )
                    showPhoneDialog = true
                },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            )
        } else if (!isPhonesTab) {
            if (destinationPresets.isEmpty()) {
                NewSettingsSectionCard {
                    Text(
                        text = stringResource(R.string.contacts_destinations_empty),
                        color = NewSettingsDesign.TextSecondaryColor,
                        fontSize = 16.sp,
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(destinationPresets, key = { it.id }) { preset ->
                        val tint = destinationContentColor(preset.colorHue, isDark)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(NewSettingsDesign.CardCornerRadius))
                                .background(NewSettingsDesign.resolvedCardColor())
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
                                    painter = painterResource(destinationIconRes(preset.iconName)),
                                    contentDescription = null,
                                    tint = tint,
                                    modifier = Modifier.size(26.dp),
                                )
                            }
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = preset.title,
                                    color = NewSettingsDesign.TextPrimaryColor,
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = preset.url,
                                    color = NewSettingsDesign.TextSecondaryColor,
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                ContactsActionChip(
                                    label = stringResource(R.string.contacts_test_route_action),
                                    icon = Icons.Filled.PlayArrow,
                                    accent = NewSettingsDesign.AccentColor,
                                    onClick = {
                                        launchDestinationShortcut(
                                            context = context,
                                            rawUrl = preset.url,
                                            openInProgramWindow = preset.openInProgramWindow,
                                        )
                                    },
                                )
                                ContactsActionIconButton(
                                    icon = Icons.Filled.Edit,
                                    contentDescription = stringResource(R.string.contacts_edit_action),
                                    tint = NewSettingsDesign.TextPrimaryColor,
                                    onClick = {
                                        editingDestination = preset
                                        showDestinationDialog = true
                                    },
                                )
                                ContactsActionIconButton(
                                    icon = Icons.Filled.Delete,
                                    contentDescription = stringResource(R.string.contacts_delete_action),
                                    tint = NewSettingsDesign.DangerColor,
                                    onClick = { deleteDestinationPresetAndCleanup(context, preset.id) },
                                )
                            }
                        }
                    }
                    item { Spacer(modifier = Modifier.size(8.dp)) }
                }
            }
        } else {
            if (phonePresets.isEmpty()) {
                NewSettingsSectionCard {
                    Text(
                        text = stringResource(R.string.contacts_phones_empty),
                        color = NewSettingsDesign.TextSecondaryColor,
                        fontSize = 16.sp,
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(phonePresets, key = { it.id }) { preset ->
                        val tint = destinationContentColor(preset.colorHue, isDark)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(NewSettingsDesign.CardCornerRadius))
                                .background(NewSettingsDesign.resolvedCardColor())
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
                                    modifier = Modifier.size(26.dp),
                                )
                            }
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = preset.name,
                                    color = NewSettingsDesign.TextPrimaryColor,
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.SemiBold,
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
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                ContactsActionChip(
                                    label = stringResource(R.string.contacts_test_call_action),
                                    icon = Icons.Filled.Phone,
                                    accent = NewSettingsDesign.SuccessColor,
                                    onClick = {
                                        dialPhoneNumberOrRequestPermission(context, preset.number)
                                    },
                                )
                                ContactsActionIconButton(
                                    icon = Icons.Filled.Edit,
                                    contentDescription = stringResource(R.string.contacts_edit_action),
                                    tint = NewSettingsDesign.TextPrimaryColor,
                                    onClick = {
                                        editingPhone = preset
                                        showPhoneDialog = true
                                    },
                                )
                                ContactsActionIconButton(
                                    icon = Icons.Filled.Delete,
                                    contentDescription = stringResource(R.string.contacts_delete_action),
                                    tint = NewSettingsDesign.DangerColor,
                                    onClick = { deletePhonePresetAndCleanup(context, preset.id) },
                                )
                            }
                        }
                    }
                    item { Spacer(modifier = Modifier.size(8.dp)) }
                }
            }
        }
    }

    LauncherDestinationShortcutDialog(
        visible = showDestinationDialog,
        initialTitle = editingDestination?.title,
        initialUrl = editingDestination?.url,
        initialIconName = editingDestination?.iconName ?: "house",
        initialColorHue = editingDestination?.colorHue,
        initialOpenInProgramWindow = editingDestination?.openInProgramWindow ?: false,
        onDismiss = {
            showDestinationDialog = false
            editingDestination = null
        },
        onSave = { iconName, title, url, colorHue, openInProgramWindow ->
            val current = editingDestination
            val saved = LauncherDestinationPresetStore.upsertPreset(
                context = context,
                preset = LauncherDestinationPreset(
                    id = current?.id ?: LauncherDestinationPresetStore.newId(),
                    title = title,
                    url = url,
                    iconName = iconName,
                    colorHue = colorHue,
                    openInProgramWindow = openInProgramWindow,
                ),
            )
            LauncherHomeStore.syncDestinationPresetSnapshots(context, saved)
            showDestinationDialog = false
            editingDestination = null
        },
    )

    LauncherPhonePresetDialog(
        visible = showPhoneDialog,
        initialPreset = editingPhone,
        onDismiss = {
            showPhoneDialog = false
            editingPhone = null
        },
        onSave = { iconName, name, number, showNumber, colorHue ->
            val current = editingPhone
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
            showPhoneDialog = false
            editingPhone = null
        },
    )
}

@Composable
internal fun ContactsActionChip(
    label: String,
    accent: Color,
    icon: ImageVector? = null,
    onClick: () -> Unit,
) {
    val wrappedClick = rememberWrappedOnClick(onClick)
    val shape = RoundedCornerShape(rememberFloatingScaledCornerRadius(9.dp))
    Row(
        modifier = Modifier
            .clip(shape)
            .background(accent.copy(alpha = 0.16f))
            .border(1.dp, accent.copy(alpha = 0.45f), shape)
            .clickable(onClick = wrappedClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(16.dp),
            )
        }
        Text(
            text = label,
            color = NewSettingsDesign.TextPrimaryColor,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

@Composable
internal fun ContactsActionIconButton(
    icon: ImageVector,
    contentDescription: String,
    tint: Color,
    onClick: () -> Unit,
) {
    val wrappedClick = rememberWrappedOnClick(onClick)
    val shape = RoundedCornerShape(rememberFloatingScaledCornerRadius(9.dp))
    Box(
        modifier = Modifier
            .size(38.dp)
            .clip(shape)
            .background(NewSettingsDesign.resolvedCardElevatedColor())
            .clickable(onClick = wrappedClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(19.dp),
        )
    }
}
