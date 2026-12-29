package vad.dashing.tbox.ui.launcher

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import vad.dashing.tbox.R
import vad.dashing.tbox.phone.PhoneBookCallLogEntry
import vad.dashing.tbox.phone.PhoneBookContact
import vad.dashing.tbox.phone.PhoneBookLogic
import vad.dashing.tbox.phone.PhoneBookStore
import vad.dashing.tbox.phone.PhoneBookSyncError
import vad.dashing.tbox.phone.PhoneBookSyncManager
import vad.dashing.tbox.phone.PhoneBookSyncState
import vad.dashing.tbox.phone.PhoneCallLogType
import vad.dashing.tbox.phone.dialPhoneNumberOrRequestPermission
import vad.dashing.tbox.phone.normalizeDialPhoneNumber
import vad.dashing.tbox.ui.rememberWrappedOnClick
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class PhoneBookInnerTab {
    CONTACTS,
    CALL_LOGS,
}

@Composable
internal fun NewSettingsPhoneBookTab(
    quickDialNumbers: Set<String>,
    onAddToQuickDial: (name: String, number: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snapshot by PhoneBookStore.snapshotFlow.collectAsStateWithLifecycle()
    val syncState by PhoneBookSyncManager.stateFlow.collectAsStateWithLifecycle()

    var innerTab by remember { mutableStateOf(PhoneBookInnerTab.CONTACTS) }
    var searchQuery by remember { mutableStateOf("") }

    LaunchedEffect(context) {
        PhoneBookStore.ensureLoaded(context)
        PhoneBookSyncManager.ensureFreshOnOpen(context)
    }

    val isReading = syncState is PhoneBookSyncState.Reading
    val isReloading = syncState is PhoneBookSyncState.Reloading
    val isBusy = isReading || isReloading
    val errorState = syncState as? PhoneBookSyncState.Error

    val contacts = snapshot?.contacts.orEmpty()
    val callLogs = snapshot?.callLogs.orEmpty()

    val filteredContacts = remember(contacts, searchQuery) {
        PhoneBookLogic.filterContacts(contacts, searchQuery)
    }
    val filteredCallLogs = remember(callLogs, searchQuery) {
        PhoneBookLogic.filterCallLogs(callLogs, searchQuery)
    }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val refreshClick = rememberWrappedOnClick {
                if (!isBusy) {
                    scope.launch { PhoneBookSyncManager.sync(context) }
                }
            }
            val reloadClick = rememberWrappedOnClick {
                if (!isBusy) {
                    scope.launch { PhoneBookSyncManager.reloadFromPhone(context) }
                }
            }
            PhoneBookActionButton(
                label = stringResource(
                    if (isReading) R.string.contacts_phone_book_reading
                    else R.string.contacts_phone_book_sync_action,
                ),
                loading = isReading,
                enabled = !isBusy,
                accent = NewSettingsDesign.AccentColor,
                onClick = refreshClick,
            )
            PhoneBookActionButton(
                label = stringResource(
                    if (isReloading) R.string.contacts_phone_book_reloading
                    else R.string.contacts_phone_book_reload_action,
                ),
                loading = isReloading,
                enabled = !isBusy,
                accent = NewSettingsDesign.TextSecondaryColor,
                onClick = reloadClick,
            )

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                val currentSnapshot = snapshot
                if (currentSnapshot != null) {
                    val timeLabel = remember(currentSnapshot.syncedAtMs) {
                        formatSyncTime(currentSnapshot.syncedAtMs)
                    }
                    val meta = buildString {
                        append(
                            stringResource(
                                R.string.contacts_phone_book_meta,
                                currentSnapshot.contacts.size,
                                currentSnapshot.rawContactRows,
                                timeLabel,
                            ),
                        )
                        currentSnapshot.deviceName?.takeIf { it.isNotBlank() }?.let { dev ->
                            append(" · ")
                            append(dev)
                        }
                    }
                    Text(
                        text = meta,
                        color = NewSettingsDesign.TextSecondaryColor,
                        fontSize = 13.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                } else {
                    Text(
                        text = stringResource(R.string.contacts_phone_book_never_synced),
                        color = NewSettingsDesign.TextSecondaryColor,
                        fontSize = 13.sp,
                    )
                }
            }
        }

        if (errorState != null) {
            PhoneBookErrorBanner(
                error = errorState.kind,
                detail = errorState.detail,
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PhoneBookSegmentButton(
                label = stringResource(R.string.contacts_phone_book_tab_contacts, contacts.size),
                selected = innerTab == PhoneBookInnerTab.CONTACTS,
                onClick = { innerTab = PhoneBookInnerTab.CONTACTS },
            )
            PhoneBookSegmentButton(
                label = stringResource(R.string.contacts_phone_book_tab_calls, callLogs.size),
                selected = innerTab == PhoneBookInnerTab.CALL_LOGS,
                onClick = { innerTab = PhoneBookInnerTab.CALL_LOGS },
            )
        }

        if (snapshot != null) {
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

        when (innerTab) {
            PhoneBookInnerTab.CONTACTS -> {
                if (contacts.isEmpty()) {
                    NewSettingsSectionCard {
                        Text(
                            text = stringResource(R.string.contacts_phone_book_empty),
                            color = NewSettingsDesign.TextSecondaryColor,
                            fontSize = 15.sp,
                        )
                    }
                } else if (filteredContacts.isEmpty()) {
                    NewSettingsSectionCard {
                        Text(
                            text = stringResource(R.string.contacts_phone_book_search_empty),
                            color = NewSettingsDesign.TextSecondaryColor,
                            fontSize = 15.sp,
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(filteredContacts, key = { it.id }) { contact ->
                            PhoneBookContactCard(
                                contact = contact,
                                quickDialNumbers = quickDialNumbers,
                                onCall = { number ->
                                    dialPhoneNumberOrRequestPermission(context, number)
                                },
                                onAddQuickDial = { name, number ->
                                    onAddToQuickDial(name, number)
                                },
                            )
                        }
                        item { Spacer(modifier = Modifier.size(8.dp)) }
                    }
                }
            }

            PhoneBookInnerTab.CALL_LOGS -> {
                val callLogError = snapshot?.callLogError
                if (callLogError != null) {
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
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Warning,
                            contentDescription = null,
                            tint = NewSettingsDesign.WarningColor,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = stringResource(R.string.contacts_phone_book_calls_error, callLogError),
                            color = NewSettingsDesign.TextPrimaryColor,
                            fontSize = 13.sp,
                        )
                    }
                }

                if (callLogs.isEmpty()) {
                    NewSettingsSectionCard {
                        Text(
                            text = stringResource(R.string.contacts_phone_book_calls_empty),
                            color = NewSettingsDesign.TextSecondaryColor,
                            fontSize = 15.sp,
                        )
                    }
                } else if (filteredCallLogs.isEmpty()) {
                    NewSettingsSectionCard {
                        Text(
                            text = stringResource(R.string.contacts_phone_book_search_empty),
                            color = NewSettingsDesign.TextSecondaryColor,
                            fontSize = 15.sp,
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(filteredCallLogs, key = { it.id }) { entry ->
                            PhoneBookCallLogCard(
                                entry = entry,
                                quickDialNumbers = quickDialNumbers,
                                onCall = { number ->
                                    dialPhoneNumberOrRequestPermission(context, number)
                                },
                                onAddQuickDial = { name, number ->
                                    onAddToQuickDial(name, number)
                                },
                            )
                        }
                        item { Spacer(modifier = Modifier.size(8.dp)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun PhoneBookContactCard(
    contact: PhoneBookContact,
    quickDialNumbers: Set<String>,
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
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (contact.numbers.size > 1) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(NewSettingsDesign.resolvedCardElevatedColor())
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                ) {
                    Text(
                        text = stringResource(
                            R.string.contacts_phone_book_numbers_count,
                            contact.numbers.size,
                        ),
                        color = NewSettingsDesign.TextSecondaryColor,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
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
            val normalizedKey = normalizeDialPhoneNumber(dialTarget)
            val alreadyInQuickDial = normalizedKey.isNotEmpty() && quickDialNumbers.contains(normalizedKey)
            Row(
                modifier = Modifier.fillMaxWidth(),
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
                    icon = if (alreadyInQuickDial) Icons.Filled.Check else Icons.Filled.Add,
                    contentDescription = stringResource(
                        if (alreadyInQuickDial) R.string.contacts_phone_book_in_quick_dial
                        else R.string.contacts_phone_book_add_quick_dial,
                    ),
                    tint = if (alreadyInQuickDial) {
                        NewSettingsDesign.SuccessColor
                    } else {
                        NewSettingsDesign.AccentColor
                    },
                    onClick = {
                        onAddQuickDial(contact.displayName, dialTarget)
                    },
                )
            }
        }
    }
}

@Composable
private fun PhoneBookCallLogCard(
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
    val normalizedKey = normalizeDialPhoneNumber(dialTarget)
    val alreadyInQuickDial = normalizedKey.isNotEmpty() && quickDialNumbers.contains(normalizedKey)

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
        if (dialTarget.isNotBlank()) {
            ContactsActionChip(
                label = stringResource(R.string.contacts_test_call_action),
                icon = Icons.Filled.Phone,
                accent = NewSettingsDesign.SuccessColor,
                onClick = { onCall(dialTarget) },
            )
            ContactsActionIconButton(
                icon = if (alreadyInQuickDial) Icons.Filled.Check else Icons.Filled.Add,
                contentDescription = stringResource(
                    if (alreadyInQuickDial) R.string.contacts_phone_book_in_quick_dial
                    else R.string.contacts_phone_book_add_quick_dial,
                ),
                tint = if (alreadyInQuickDial) {
                    NewSettingsDesign.SuccessColor
                } else {
                    NewSettingsDesign.AccentColor
                },
                onClick = { onAddQuickDial(entry.displayName, dialTarget) },
            )
        }
    }
}

@Composable
private fun PhoneBookSegmentButton(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val wrappedClick = rememberWrappedOnClick(onClick)
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(
                if (selected) NewSettingsDesign.AccentColor.copy(alpha = 0.20f)
                else NewSettingsDesign.resolvedCardColor(),
            )
            .border(
                width = 1.dp,
                color = if (selected) NewSettingsDesign.AccentColor.copy(alpha = 0.65f)
                else NewSettingsDesign.TextSecondaryColor.copy(alpha = 0.2f),
                shape = RoundedCornerShape(10.dp),
            )
            .clickable(onClick = wrappedClick)
            .padding(horizontal = 14.dp, vertical = 9.dp),
    ) {
        Text(
            text = label,
            color = if (selected) NewSettingsDesign.TextPrimaryColor else NewSettingsDesign.TextSecondaryColor,
            fontSize = 14.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
        )
    }
}

@Composable
internal fun PhoneBookErrorBanner(
    error: PhoneBookSyncError,
    detail: String?,
) {
    val context = LocalContext.current
    val message = remember(context, error) { syncErrorMessage(context, error) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(NewSettingsDesign.CardCornerRadius))
            .background(NewSettingsDesign.DangerColor.copy(alpha = 0.14f))
            .border(
                1.dp,
                NewSettingsDesign.DangerColor.copy(alpha = 0.45f),
                RoundedCornerShape(NewSettingsDesign.CardCornerRadius),
            )
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(
            imageVector = Icons.Filled.Warning,
            contentDescription = null,
            tint = NewSettingsDesign.DangerColor,
            modifier = Modifier.size(20.dp),
        )
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = message,
                color = NewSettingsDesign.TextPrimaryColor,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
            )
            if (!detail.isNullOrBlank()) {
                Text(
                    text = detail,
                    color = NewSettingsDesign.TextSecondaryColor,
                    fontSize = 12.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun PhoneBookActionButton(
    label: String,
    loading: Boolean,
    enabled: Boolean,
    accent: Color,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(NewSettingsDesign.ActionButtonCornerRadius))
            .background(accent.copy(alpha = if (enabled) 0.18f else 0.10f))
            .border(
                1.dp,
                accent.copy(alpha = if (enabled) 0.55f else 0.30f),
                RoundedCornerShape(NewSettingsDesign.ActionButtonCornerRadius),
            )
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (loading) {
            CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                color = accent,
                strokeWidth = 2.dp,
            )
        } else {
            Icon(
                imageVector = Icons.Filled.Refresh,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(19.dp),
            )
        }
        Text(
            text = label,
            color = NewSettingsDesign.TextPrimaryColor,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun syncErrorMessage(context: Context, error: PhoneBookSyncError): String = when (error) {
    PhoneBookSyncError.NO_PHONE ->
        context.getString(R.string.contacts_phone_book_err_no_phone)
    PhoneBookSyncError.NOT_DOWNLOADED ->
        context.getString(R.string.contacts_phone_book_err_not_downloaded)
    PhoneBookSyncError.SERVICE_UNAVAILABLE ->
        context.getString(R.string.contacts_phone_book_err_service_unavailable)
    PhoneBookSyncError.SYNC_REJECTED ->
        context.getString(R.string.contacts_phone_book_err_sync_rejected)
    PhoneBookSyncError.SYNC_TIMEOUT ->
        context.getString(R.string.contacts_phone_book_err_sync_timeout)
    PhoneBookSyncError.UNKNOWN ->
        context.getString(R.string.contacts_phone_book_err_unknown)
}

@Composable
internal fun callLogTypeColor(type: PhoneCallLogType): Color = when (type) {
    PhoneCallLogType.INCOMING -> NewSettingsDesign.SuccessColor
    PhoneCallLogType.OUTGOING -> NewSettingsDesign.AccentColor
    PhoneCallLogType.MISSED -> NewSettingsDesign.DangerColor
    PhoneCallLogType.UNKNOWN -> NewSettingsDesign.TextSecondaryColor
}

@Composable
internal fun callLogTypeLabel(type: PhoneCallLogType): String = when (type) {
    PhoneCallLogType.INCOMING -> stringResource(R.string.contacts_phone_book_call_incoming)
    PhoneCallLogType.OUTGOING -> stringResource(R.string.contacts_phone_book_call_outgoing)
    PhoneCallLogType.MISSED -> stringResource(R.string.contacts_phone_book_call_missed)
    PhoneCallLogType.UNKNOWN -> stringResource(R.string.contacts_phone_book_call_unknown)
}

private fun formatSyncTime(epochMs: Long): String {
    if (epochMs <= 0L) return "—"
    return SimpleDateFormat("dd.MM HH:mm", Locale.getDefault()).format(Date(epochMs))
}

internal fun formatCallLogTime(epochMs: Long): String =
    SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault()).format(Date(epochMs))
