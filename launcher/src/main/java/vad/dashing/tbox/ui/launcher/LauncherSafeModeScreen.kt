package vad.dashing.tbox.ui.launcher

import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import vad.dashing.tbox.BuildConfig
import vad.dashing.tbox.LauncherSafeMode
import vad.dashing.tbox.LauncherSafeModeLogCollector
import vad.dashing.tbox.R
import vad.dashing.tbox.SafeModeLogCollectionResult
import vad.dashing.tbox.SafeModeTriggerReason
import vad.dashing.tbox.SettingsManager
import vad.dashing.tbox.backup.BackupFileInfo
import vad.dashing.tbox.backup.LauncherBackupManager
import vad.dashing.tbox.update.InstallPermissionHelper
import vad.dashing.tbox.update.UpdateRepository
import vad.dashing.tbox.update.UpdateUiState

private val SafeBg = Color(0xFF141820)
private val SafeCardBg = Color(0xFF1D2430)
private val SafeCardBorder = Color(0xFF2E394B)
private val SafeBannerBg = Color(0xFF241D1B)
private val SafeBannerBorder = Color(0xFFE07A2F)
private val SafeAccentAmber = Color(0xFFF5A623)
private val SafeAccentGreen = Color(0xFF2FA866)
private val SafeAccentBlue = Color(0xFF3A7BD5)
private val SafeDangerRed = Color(0xFFD94A4A)
private val SafeTextPrimary = Color(0xFFF2F5FA)
private val SafeTextSecondary = Color(0xFFA9B4C4)

private data class SafeModeLaunchableApp(
    val label: String,
    val packageName: String,
)

/**
 * Self-contained Safe Mode / Recovery screen.
 *
 * Intentionally avoids ViewModels, 3D Filament, SurfaceView, live wallpapers,
 * LauncherThemeState, and WindowManager overlays so it renders reliably on API 28+.
 */
@Composable
fun LauncherSafeModeScreen(
    activity: ComponentActivity,
) {
    val appCtx = remember(activity) { activity.applicationContext }
    val scope = rememberCoroutineScope()

    val crashSnapshot = remember(appCtx) { LauncherSafeMode.lastCrashSnapshot(appCtx) }
    var showStacktrace by remember { mutableStateOf(false) }

    var logsCollecting by remember { mutableStateOf(true) }
    var logsResult by remember { mutableStateOf<SafeModeLogCollectionResult?>(null) }
    var logsError by remember { mutableStateOf<String?>(null) }

    var feedbackMessage by remember { mutableStateOf<String?>(null) }
    var feedbackIsError by remember { mutableStateOf(false) }

    var showFullResetDialog by remember { mutableStateOf(false) }
    var showAppPickerDialog by remember { mutableStateOf(false) }
    var showBackupDialog by remember { mutableStateOf(false) }
    var rebootingHu by remember { mutableStateOf(false) }

    val updateRepository = remember(appCtx) {
        runCatching { UpdateRepository(appCtx, SettingsManager(appCtx)) }.getOrNull()
    }
    val otaState by (updateRepository?.uiState?.collectAsState()
        ?: remember { mutableStateOf<UpdateUiState>(UpdateUiState.Idle) })

    fun runLogCollection() {
        logsCollecting = true
        logsError = null
        scope.launch {
            runCatching {
                LauncherSafeModeLogCollector.collect(appCtx)
            }.onSuccess { result ->
                logsResult = result
                logsCollecting = false
            }.onFailure { err ->
                logsError = err.message ?: err.javaClass.simpleName
                logsCollecting = false
            }
        }
    }

    LaunchedEffect(Unit) {
        runLogCollection()
    }

    val subtitleText = when (LauncherSafeMode.triggerReason) {
        SafeModeTriggerReason.CRASH_LOOP -> stringResource(
            R.string.safe_mode_subtitle_crash_loop,
            LauncherSafeMode.consecutiveFailures.coerceAtLeast(LauncherSafeMode.FAILURE_THRESHOLD),
        )
        SafeModeTriggerReason.MANUAL_DEBUG -> stringResource(R.string.safe_mode_subtitle_manual_debug)
        SafeModeTriggerReason.NONE -> stringResource(R.string.safe_mode_subtitle_generic)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SafeBg)
            .padding(horizontal = 24.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // --- Header Banner ---
        Surface(
            color = SafeBannerBg,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.5.dp, SafeBannerBorder),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.Warning,
                    contentDescription = null,
                    tint = SafeAccentAmber,
                    modifier = Modifier.size(40.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${stringResource(R.string.safe_mode_title)}  •  v${BuildConfig.VERSION_NAME}",
                        color = SafeTextPrimary,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = subtitleText,
                        color = SafeAccentAmber,
                        fontSize = 16.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Button(
                        onClick = {
                            if (!rebootingHu) {
                                rebootingHu = true
                                feedbackIsError = false
                                feedbackMessage = activity.getString(R.string.safe_mode_rebooting_hu)
                                scope.launch {
                                    val ok = LauncherSafeMode.rebootSystemIntoNormalMode(appCtx)
                                    if (!ok) {
                                        rebootingHu = false
                                        feedbackIsError = true
                                        feedbackMessage = activity.getString(R.string.safe_mode_reboot_failed)
                                    }
                                }
                            }
                        },
                        enabled = !rebootingHu,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = SafeBannerBorder,
                            contentColor = Color.White,
                        ),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp),
                    ) {
                        Text(
                            text = stringResource(
                                if (rebootingHu) R.string.safe_mode_rebooting_hu
                                else R.string.safe_mode_btn_reboot_normal,
                            ),
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    Button(
                        onClick = { LauncherSafeMode.exitSafeModeAndRestart(activity) },
                        enabled = !rebootingHu,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = SafeAccentGreen,
                            contentColor = Color.White,
                        ),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.safe_mode_btn_normal_start),
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }

        // --- Inline Feedback Banner ---
        feedbackMessage?.let { msg ->
            Surface(
                color = if (feedbackIsError) Color(0xFF361D22) else Color(0xFF1A3128),
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, if (feedbackIsError) SafeDangerRed else SafeAccentGreen),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = msg,
                    color = SafeTextPrimary,
                    fontSize = 16.sp,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                )
            }
        }

        // --- Main Two-Column Content ---
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            horizontalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            // LEFT COLUMN: Diagnostics, Crash Logs & OTA
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                SafeModeCard(title = stringResource(R.string.safe_mode_section_diagnostics)) {
                    Text(
                        text = stringResource(R.string.safe_mode_last_crash_label),
                        color = SafeTextSecondary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    if (crashSnapshot.summary.isBlank()) {
                        Text(
                            text = stringResource(R.string.safe_mode_last_crash_none),
                            color = SafeTextSecondary,
                            fontSize = 14.sp,
                        )
                    } else {
                        Text(
                            text = crashSnapshot.summary,
                            color = Color(0xFFFFB4AB),
                            fontSize = 14.sp,
                            fontFamily = FontFamily.Monospace,
                        )
                        if (crashSnapshot.stacktrace.isNotBlank()) {
                            TextButton(
                                onClick = { showStacktrace = !showStacktrace },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                            ) {
                                Text(
                                    text = stringResource(
                                        if (showStacktrace) R.string.safe_mode_stacktrace_hide
                                        else R.string.safe_mode_stacktrace_show,
                                    ),
                                    color = SafeAccentAmber,
                                    fontSize = 14.sp,
                                )
                            }
                            if (showStacktrace) {
                                Surface(
                                    color = Color(0xFF0E1117),
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(max = 220.dp),
                                ) {
                                    Text(
                                        text = crashSnapshot.stacktrace.take(4096),
                                        color = SafeTextSecondary,
                                        fontSize = 12.sp,
                                        fontFamily = FontFamily.Monospace,
                                        modifier = Modifier
                                            .verticalScroll(rememberScrollState())
                                            .padding(10.dp),
                                    )
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = stringResource(R.string.safe_mode_logs_title),
                        color = SafeTextPrimary,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    when {
                        logsCollecting -> {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = SafeAccentAmber,
                                )
                                Text(
                                    text = stringResource(R.string.safe_mode_logs_collecting),
                                    color = SafeTextSecondary,
                                    fontSize = 14.sp,
                                )
                            }
                        }
                        logsError != null -> {
                            Text(
                                text = stringResource(R.string.safe_mode_logs_error, logsError.orEmpty()),
                                color = Color(0xFFFFB4AB),
                                fontSize = 14.sp,
                            )
                        }
                        logsResult != null -> {
                            val res = logsResult!!
                            Text(
                                text = stringResource(
                                    R.string.safe_mode_logs_saved,
                                    res.collectedFiles.size,
                                    res.displayPath,
                                ),
                                color = Color(0xFF7CE0A6),
                                fontSize = 14.sp,
                            )
                        }
                    }
                    OutlinedButton(
                        onClick = { runLogCollection() },
                        enabled = !logsCollecting,
                        border = BorderStroke(1.dp, SafeCardBorder),
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.safe_mode_logs_recollect),
                            color = SafeTextPrimary,
                            fontSize = 15.sp,
                        )
                    }
                }

                // OTA Update card
                if (updateRepository != null) {
                    SafeModeCard(title = stringResource(R.string.safe_mode_section_ota)) {
                        SafeModeOtaBlock(
                            activity = activity,
                            repository = updateRepository,
                            uiState = otaState,
                            onCheck = { scope.launch { updateRepository.checkForUpdate(force = true) } },
                            onDownload = { scope.launch { updateRepository.downloadAndVerify() } },
                            onCancel = { updateRepository.cancelDownload() },
                            onInstall = {
                                scope.launch { updateRepository.installPreparedApk() }
                            },
                        )
                    }
                }
            }

            // RIGHT COLUMN: Emergency Apps & Recovery Tools
            Column(
                modifier = Modifier
                    .weight(1.1f)
                    .fillMaxHeight()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                SafeModeCard(title = stringResource(R.string.safe_mode_section_apps)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        SafeModePrimaryActionButton(
                            label = stringResource(R.string.safe_mode_btn_open_dclinstall),
                            containerColor = SafeAccentBlue,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                if (!LauncherSafeMode.openDclInstall(activity)) {
                                    feedbackIsError = true
                                    feedbackMessage = activity.getString(
                                        R.string.safe_mode_app_not_found,
                                        "DCLinstall",
                                    )
                                }
                            },
                        )
                        SafeModePrimaryActionButton(
                            label = stringResource(R.string.safe_mode_btn_open_tbox_monitor),
                            containerColor = SafeAccentBlue,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                if (!LauncherSafeMode.openTboxMonitor(activity)) {
                                    feedbackIsError = true
                                    feedbackMessage = activity.getString(
                                        R.string.safe_mode_app_not_found,
                                        "TBox Monitor",
                                    )
                                }
                            },
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        SafeModeSecondaryActionButton(
                            label = stringResource(R.string.safe_mode_btn_open_android_settings),
                            modifier = Modifier.weight(1f),
                            onClick = {
                                if (!LauncherSafeMode.openAndroidSettings(activity)) {
                                    feedbackIsError = true
                                    feedbackMessage = activity.getString(
                                        R.string.safe_mode_app_not_found,
                                        "Android Settings",
                                    )
                                }
                            },
                        )
                        SafeModeSecondaryActionButton(
                            label = stringResource(R.string.safe_mode_btn_launch_any_app),
                            modifier = Modifier.weight(1f),
                            onClick = { showAppPickerDialog = true },
                        )
                    }
                }

                SafeModeCard(title = stringResource(R.string.safe_mode_section_recovery)) {
                    SafeModeRecoveryRow(
                        title = stringResource(R.string.safe_mode_btn_reset_wallpapers),
                        description = stringResource(R.string.safe_mode_btn_reset_wallpapers_desc),
                        onClick = {
                            LauncherSafeMode.resetWallpapersAndTransparency(appCtx)
                            feedbackIsError = false
                            feedbackMessage = activity.getString(R.string.safe_mode_feedback_wallpapers_reset)
                        },
                    )
                    SafeModeRecoveryRow(
                        title = stringResource(R.string.safe_mode_btn_reset_experimental),
                        description = stringResource(R.string.safe_mode_btn_reset_experimental_desc),
                        onClick = {
                            LauncherSafeMode.resetExperimentalSettings(appCtx)
                            feedbackIsError = false
                            feedbackMessage = activity.getString(R.string.safe_mode_feedback_experimental_reset)
                        },
                    )
                    SafeModeRecoveryRow(
                        title = stringResource(R.string.safe_mode_btn_reset_autostart_theme),
                        description = stringResource(R.string.safe_mode_btn_reset_autostart_theme_desc),
                        onClick = {
                            LauncherSafeMode.resetAutostartAndTheme(appCtx)
                            feedbackIsError = false
                            feedbackMessage = activity.getString(R.string.safe_mode_feedback_autostart_theme_reset)
                        },
                    )
                    SafeModeRecoveryRow(
                        title = stringResource(R.string.safe_mode_btn_restore_backup),
                        description = stringResource(R.string.safe_mode_btn_restore_backup_desc),
                        onClick = { showBackupDialog = true },
                    )
                    SafeModeRecoveryRow(
                        title = stringResource(R.string.safe_mode_btn_full_reset),
                        description = stringResource(R.string.safe_mode_btn_full_reset_desc),
                        danger = true,
                        onClick = { showFullResetDialog = true },
                    )
                }
            }
        }
    }

    // --- Full Reset Confirmation Dialog ---
    if (showFullResetDialog) {
        AlertDialog(
            onDismissRequest = { showFullResetDialog = false },
            containerColor = SafeCardBg,
            titleContentColor = SafeTextPrimary,
            textContentColor = SafeTextSecondary,
            title = { Text(stringResource(R.string.safe_mode_confirm_full_reset_title)) },
            text = { Text(stringResource(R.string.safe_mode_confirm_full_reset_message)) },
            confirmButton = {
                Button(
                    onClick = {
                        showFullResetDialog = false
                        scope.launch {
                            LauncherSafeMode.resetAllLauncherSettings(appCtx)
                            feedbackIsError = false
                            feedbackMessage = activity.getString(R.string.safe_mode_feedback_full_reset_done)
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = SafeDangerRed),
                ) {
                    Text(stringResource(R.string.safe_mode_confirm_full_reset_positive))
                }
            },
            dismissButton = {
                TextButton(onClick = { showFullResetDialog = false }) {
                    Text(stringResource(R.string.safe_mode_dialog_cancel), color = SafeTextSecondary)
                }
            },
        )
    }

    // --- Lazy App Picker Dialog ---
    if (showAppPickerDialog) {
        SafeModeAppPickerDialog(
            activity = activity,
            onDismiss = { showAppPickerDialog = false },
            onLaunchError = { label ->
                feedbackIsError = true
                feedbackMessage = activity.getString(R.string.safe_mode_app_not_found, label)
            },
        )
    }

    // --- Lazy Backup Restore Dialog ---
    if (showBackupDialog) {
        SafeModeBackupPickerDialog(
            activity = activity,
            onDismiss = { showBackupDialog = false },
            onRestored = { name ->
                showBackupDialog = false
                feedbackIsError = false
                feedbackMessage = activity.getString(R.string.safe_mode_feedback_backup_restored, name)
            },
            onError = { err ->
                showBackupDialog = false
                feedbackIsError = true
                feedbackMessage = activity.getString(R.string.safe_mode_feedback_backup_failed, err)
            },
        )
    }
}

@Composable
private fun SafeModeCard(
    title: String,
    content: @Composable () -> Unit,
) {
    Surface(
        color = SafeCardBg,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, SafeCardBorder),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = title,
                color = SafeTextPrimary,
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
            )
            content()
        }
    }
}

@Composable
private fun SafeModePrimaryActionButton(
    label: String,
    containerColor: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Button(
        onClick = onClick,
        colors = ButtonDefaults.buttonColors(
            containerColor = containerColor,
            contentColor = Color.White,
        ),
        shape = RoundedCornerShape(10.dp),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
        modifier = modifier,
    ) {
        Text(
            text = label,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun SafeModeSecondaryActionButton(
    label: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    OutlinedButton(
        onClick = onClick,
        border = BorderStroke(1.dp, SafeCardBorder),
        shape = RoundedCornerShape(10.dp),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
        modifier = modifier,
    ) {
        Text(
            text = label,
            color = SafeTextPrimary,
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun SafeModeRecoveryRow(
    title: String,
    description: String,
    danger: Boolean = false,
    onClick: () -> Unit,
) {
    Surface(
        color = if (danger) Color(0xFF2B1A1D) else Color(0xFF252E3D),
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, if (danger) SafeDangerRed.copy(alpha = 0.7f) else SafeCardBorder),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = title,
                color = if (danger) Color(0xFFFFB4AB) else SafeTextPrimary,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = description,
                color = SafeTextSecondary,
                fontSize = 13.sp,
            )
        }
    }
}

@Composable
private fun SafeModeOtaBlock(
    activity: ComponentActivity,
    repository: UpdateRepository,
    uiState: UpdateUiState,
    onCheck: () -> Unit,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onInstall: () -> Unit,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        OutlinedButton(
            onClick = onCheck,
            enabled = uiState !is UpdateUiState.Checking &&
                uiState !is UpdateUiState.Downloading &&
                uiState !is UpdateUiState.Verifying,
            border = BorderStroke(1.dp, SafeCardBorder),
            shape = RoundedCornerShape(10.dp),
        ) {
            Text(
                text = stringResource(R.string.safe_mode_ota_check_btn),
                color = SafeTextPrimary,
                fontSize = 15.sp,
            )
        }
        when (uiState) {
            is UpdateUiState.Checking -> {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = SafeAccentAmber,
                )
                Text(
                    text = stringResource(R.string.safe_mode_ota_checking),
                    color = SafeTextSecondary,
                    fontSize = 14.sp,
                )
            }
            is UpdateUiState.UpToDate -> {
                Text(
                    text = stringResource(R.string.safe_mode_ota_up_to_date),
                    color = Color(0xFF7CE0A6),
                    fontSize = 14.sp,
                )
            }
            is UpdateUiState.Available -> {
                Button(
                    onClick = onDownload,
                    colors = ButtonDefaults.buttonColors(containerColor = SafeAccentGreen),
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Text(
                        text = "${stringResource(R.string.safe_mode_ota_download_btn)} (${uiState.info.versionName})",
                        fontSize = 14.sp,
                    )
                }
            }
            is UpdateUiState.WaitingForServer -> {
                Text(
                    text = stringResource(R.string.safe_mode_ota_available, uiState.info.versionName),
                    color = SafeAccentAmber,
                    fontSize = 14.sp,
                )
            }
            is UpdateUiState.Downloading -> {
                val pct = uiState.progress.percent
                Text(
                    text = if (pct != null) {
                        stringResource(R.string.safe_mode_ota_downloading, pct)
                    } else {
                        stringResource(R.string.safe_mode_ota_downloading_indeterminate)
                    },
                    color = SafeAccentAmber,
                    fontSize = 14.sp,
                )
                TextButton(onClick = onCancel) {
                    Text(stringResource(R.string.safe_mode_ota_cancel_btn), color = SafeTextSecondary)
                }
            }
            is UpdateUiState.Verifying -> {
                Text(
                    text = stringResource(R.string.safe_mode_ota_verifying),
                    color = SafeAccentAmber,
                    fontSize = 14.sp,
                )
            }
            is UpdateUiState.ReadyToInstall -> {
                if (repository.canInstallPackages()) {
                    Button(
                        onClick = onInstall,
                        colors = ButtonDefaults.buttonColors(containerColor = SafeAccentGreen),
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Text(
                            text = "${stringResource(R.string.safe_mode_ota_install_btn)} (${uiState.info.versionName})",
                            fontSize = 14.sp,
                        )
                    }
                } else {
                    Button(
                        onClick = {
                            runCatching {
                                val intent = InstallPermissionHelper.createUnknownSourcesSettingsIntent(activity)
                                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                activity.startActivity(intent)
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = SafeAccentAmber),
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.safe_mode_ota_grant_install_btn),
                            color = Color.Black,
                            fontSize = 14.sp,
                        )
                    }
                }
            }
            is UpdateUiState.Error -> {
                Text(
                    text = stringResource(R.string.safe_mode_ota_error, uiState.message),
                    color = Color(0xFFFFB4AB),
                    fontSize = 14.sp,
                )
            }
            UpdateUiState.Idle -> Unit
        }
    }
}

@Composable
private fun SafeModeAppPickerDialog(
    activity: ComponentActivity,
    onDismiss: () -> Unit,
    onLaunchError: (String) -> Unit,
) {
    var loading by remember { mutableStateOf(true) }
    var apps by remember { mutableStateOf<List<SafeModeLaunchableApp>>(emptyList()) }

    LaunchedEffect(Unit) {
        apps = withContext(Dispatchers.IO) {
            runCatching {
                val pm = activity.packageManager
                val query = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                @Suppress("DEPRECATION")
                val resolved = pm.queryIntentActivities(query, PackageManager.MATCH_ALL)
                resolved
                    .mapNotNull { info ->
                        val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
                        if (pkg == activity.packageName) return@mapNotNull null
                        val label = runCatching { info.loadLabel(pm).toString() }.getOrNull()
                            ?.takeIf { it.isNotBlank() } ?: pkg
                        SafeModeLaunchableApp(label = label, packageName = pkg)
                    }
                    .distinctBy { it.packageName }
                    .sortedBy { it.label.lowercase() }
            }.getOrDefault(emptyList())
        }
        loading = false
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SafeCardBg,
        titleContentColor = SafeTextPrimary,
        textContentColor = SafeTextSecondary,
        title = { Text(stringResource(R.string.safe_mode_dialog_apps_title)) },
        text = {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 120.dp, max = 380.dp),
            ) {
                when {
                    loading -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.align(Alignment.Center),
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp,
                                color = SafeAccentAmber,
                            )
                            Text(stringResource(R.string.safe_mode_dialog_apps_loading))
                        }
                    }
                    apps.isEmpty() -> {
                        Text(
                            text = stringResource(R.string.safe_mode_dialog_apps_empty),
                            modifier = Modifier.align(Alignment.Center),
                        )
                    }
                    else -> {
                        LazyColumn(
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            items(apps, key = { it.packageName }) { app ->
                                Surface(
                                    color = Color(0xFF252E3D),
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            val launchIntent = activity.packageManager
                                                .getLaunchIntentForPackage(app.packageName)
                                                ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                            val ok = launchIntent != null && runCatching {
                                                activity.startActivity(launchIntent)
                                                true
                                            }.getOrDefault(false)
                                            onDismiss()
                                            if (!ok) {
                                                onLaunchError(app.label)
                                            }
                                        },
                                ) {
                                    Column(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    ) {
                                        Text(
                                            text = app.label,
                                            color = SafeTextPrimary,
                                            fontSize = 16.sp,
                                            fontWeight = FontWeight.Medium,
                                        )
                                        Text(
                                            text = app.packageName,
                                            color = SafeTextSecondary,
                                            fontSize = 12.sp,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.safe_mode_dialog_close), color = SafeTextPrimary)
            }
        },
    )
}

@Composable
private fun SafeModeBackupPickerDialog(
    activity: ComponentActivity,
    onDismiss: () -> Unit,
    onRestored: (String) -> Unit,
    onError: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var loading by remember { mutableStateOf(true) }
    var restoring by remember { mutableStateOf(false) }
    var backups by remember { mutableStateOf<List<BackupFileInfo>>(emptyList()) }

    LaunchedEffect(Unit) {
        backups = withContext(Dispatchers.IO) {
            runCatching { LauncherBackupManager.listBackupFiles() }.getOrDefault(emptyList())
        }
        loading = false
    }

    AlertDialog(
        onDismissRequest = { if (!restoring) onDismiss() },
        containerColor = SafeCardBg,
        titleContentColor = SafeTextPrimary,
        textContentColor = SafeTextSecondary,
        title = { Text(stringResource(R.string.safe_mode_dialog_backups_title)) },
        text = {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 100.dp, max = 360.dp),
            ) {
                when {
                    loading || restoring -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.align(Alignment.Center),
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp,
                                color = SafeAccentAmber,
                            )
                            Text(
                                text = stringResource(
                                    if (restoring) R.string.safe_mode_dialog_backups_restoring
                                    else R.string.safe_mode_dialog_apps_loading,
                                ),
                            )
                        }
                    }
                    backups.isEmpty() -> {
                        Text(
                            text = stringResource(R.string.safe_mode_dialog_backups_empty),
                            modifier = Modifier.align(Alignment.Center),
                        )
                    }
                    else -> {
                        LazyColumn(
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            items(backups, key = { it.file.absolutePath }) { item ->
                                Surface(
                                    color = Color(0xFF252E3D),
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            restoring = true
                                            scope.launch {
                                                val result = LauncherBackupManager.restoreBackupFromFile(
                                                    activity.applicationContext,
                                                    item.file,
                                                )
                                                restoring = false
                                                result.onSuccess {
                                                    onRestored(item.name)
                                                }.onFailure { err ->
                                                    onError(err.message ?: err.javaClass.simpleName)
                                                }
                                            }
                                        },
                                ) {
                                    Column(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    ) {
                                        Text(
                                            text = item.name,
                                            color = SafeTextPrimary,
                                            fontSize = 15.sp,
                                            fontWeight = FontWeight.Medium,
                                        )
                                        Text(
                                            text = item.formattedDate,
                                            color = SafeTextSecondary,
                                            fontSize = 12.sp,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !restoring,
            ) {
                Text(stringResource(R.string.safe_mode_dialog_close), color = SafeTextPrimary)
            }
        },
    )
}

/**
 * Pure Android View fallback if Compose fails to initialize during Safe Mode.
 */
fun createSafeModeFallbackView(activity: ComponentActivity): View {
    val appCtx = activity.applicationContext
    val density = activity.resources.displayMetrics.density
    fun dp(v: Int): Int = (v * density).toInt()

    val rootScroll = ScrollView(activity).apply {
        setBackgroundColor(android.graphics.Color.parseColor("#141820"))
        layoutParams = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
        )
    }

    val container = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(28), dp(24), dp(28), dp(24))
    }

    val titleView = TextView(activity).apply {
        text = "${activity.getString(R.string.safe_mode_title)} (Fallback UI) • v${BuildConfig.VERSION_NAME}"
        setTextColor(android.graphics.Color.WHITE)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
        setTypeface(null, Typeface.BOLD)
    }
    container.addView(titleView)

    val statusView = TextView(activity).apply {
        text = LauncherSafeMode.lastCrashSnapshot(appCtx).summary
            .ifBlank { activity.getString(R.string.safe_mode_last_crash_none) }
        setTextColor(android.graphics.Color.parseColor("#FFB4AB"))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        setPadding(0, dp(8), 0, dp(16))
    }
    container.addView(statusView)

    fun addActionButton(label: String, bgHex: String, onClick: () -> Unit) {
        val btn = Button(activity).apply {
            text = label
            setTextColor(android.graphics.Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            isAllCaps = false
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                setColor(android.graphics.Color.parseColor(bgHex))
                cornerRadius = dp(10).toFloat()
            }
            val lp = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
            lp.topMargin = dp(10)
            layoutParams = lp
            setPadding(dp(16), dp(14), dp(16), dp(14))
            setOnClickListener { onClick() }
        }
        container.addView(btn)
    }

    addActionButton(activity.getString(R.string.safe_mode_btn_normal_start), "#2FA866") {
        LauncherSafeMode.exitSafeModeAndRestart(activity)
    }
    addActionButton(activity.getString(R.string.safe_mode_btn_reboot_normal), "#E07A2F") {
        statusView.text = activity.getString(R.string.safe_mode_rebooting_hu)
        Thread {
            val ok = runCatching {
                kotlinx.coroutines.runBlocking {
                    LauncherSafeMode.rebootSystemIntoNormalMode(appCtx)
                }
            }.getOrDefault(false)
            if (!ok) {
                Handler(Looper.getMainLooper()).post {
                    statusView.text = activity.getString(R.string.safe_mode_reboot_failed)
                }
            }
        }.apply {
            isDaemon = true
            start()
        }
    }
    addActionButton(activity.getString(R.string.safe_mode_btn_reset_wallpapers), "#2B374B") {
        LauncherSafeMode.resetWallpapersAndTransparency(appCtx)
        statusView.text = activity.getString(R.string.safe_mode_feedback_wallpapers_reset)
    }
    addActionButton(activity.getString(R.string.safe_mode_btn_reset_experimental), "#2B374B") {
        LauncherSafeMode.resetExperimentalSettings(appCtx)
        statusView.text = activity.getString(R.string.safe_mode_feedback_experimental_reset)
    }
    addActionButton(activity.getString(R.string.safe_mode_btn_reset_autostart_theme), "#2B374B") {
        LauncherSafeMode.resetAutostartAndTheme(appCtx)
        statusView.text = activity.getString(R.string.safe_mode_feedback_autostart_theme_reset)
    }
    addActionButton(activity.getString(R.string.safe_mode_btn_open_dclinstall), "#3A7BD5") {
        LauncherSafeMode.openDclInstall(activity)
    }
    addActionButton(activity.getString(R.string.safe_mode_btn_open_tbox_monitor), "#3A7BD5") {
        LauncherSafeMode.openTboxMonitor(activity)
    }
    addActionButton(activity.getString(R.string.safe_mode_btn_open_android_settings), "#2B374B") {
        LauncherSafeMode.openAndroidSettings(activity)
    }

    // Trigger background crash log collection even in fallback view mode
    Thread {
        runCatching {
            kotlinx.coroutines.runBlocking {
                val res = LauncherSafeModeLogCollector.collect(appCtx)
                Handler(Looper.getMainLooper()).post {
                    statusView.text = activity.getString(
                        R.string.safe_mode_logs_saved,
                        res.collectedFiles.size,
                        res.displayPath,
                    )
                }
            }
        }
    }.apply {
        isDaemon = true
        start()
    }

    rootScroll.addView(container)
    return rootScroll
}
