package vad.dashing.tbox.ui.launcher

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlin.math.roundToInt
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.util.Locale
import vad.dashing.tbox.DclLogRecorder
import vad.dashing.tbox.R
import vad.dashing.tbox.assistant.AssistantConfig
import vad.dashing.tbox.assistant.AssistantModelStore
import vad.dashing.tbox.assistant.AssistantOrchestrator
import vad.dashing.tbox.assistant.AssistantPermissionActivity
import vad.dashing.tbox.assistant.AssistantStage

@Composable
internal fun NewSettingsAssistantSection(
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val assistantState by AssistantOrchestrator.state.collectAsStateWithLifecycle()
    val modelsState by AssistantModelStore.state.collectAsStateWithLifecycle()

    var hasMicPermission by remember(context) {
        mutableStateOf(AssistantOrchestrator.hasRecordAudioPermission(context))
    }
    var mailRuUrl by remember(context) {
        mutableStateOf(AssistantConfig.getModelsMailRuUrl(context))
    }
    var autoUnloadEnabled by remember(context) {
        mutableStateOf(AssistantConfig.isAutoUnloadEnabled(context))
    }
    var wheelButtonEnabled by remember(context) {
        mutableStateOf(AssistantConfig.isWheelButtonEnabled(context))
    }
    var silencePauseSliderMs by remember(context) {
        mutableFloatStateOf(AssistantConfig.getVadMinSilenceMs(context).toFloat())
    }
    var vadThresholdSliderPercent by remember(context) {
        mutableFloatStateOf(AssistantConfig.getVadThresholdPercent(context).toFloat())
    }
    var testCommandText by remember { mutableStateOf("") }

    val isRussian = remember {
        Locale.getDefault().language.equals("ru", ignoreCase = true)
    }

    LaunchedEffect(context) {
        AssistantModelStore.refresh(context)
        hasMicPermission = AssistantOrchestrator.hasRecordAudioPermission(context)
    }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasMicPermission = AssistantOrchestrator.hasRecordAudioPermission(context)
                AssistantModelStore.refresh(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val statusText = when {
        assistantState.statusText.isNotBlank() -> assistantState.statusText
        !modelsState.isReady -> stringResource(
            R.string.assistant_models_ready_summary,
            modelsState.completedCount,
            modelsState.totalCount,
            AssistantModelStore.formatBytes(modelsState.totalDownloadedBytes),
        )
        assistantState.modelsLoaded -> "Готов (модели в ОЗУ)"
        else -> "Готов к запуску"
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(NewSettingsDesign.ContentSectionSpacing),
    ) {
        NewSettingsSectionCard(
            title = stringResource(R.string.assistant_status_title),
        ) {
            NewSettingsValueRow(
                label = statusText,
                value = if (assistantState.modelsLoaded) "RAM" else "${modelsState.completedCount}/${modelsState.totalCount}",
            )
            if (assistantState.lastTranscript.isNotBlank()) {
                NewSettingsHelperText(
                    text = "Распознано: «${assistantState.lastTranscript}»",
                    color = NewSettingsDesign.TextSecondaryColor,
                )
            }
            if (assistantState.lastReply.isNotBlank()) {
                NewSettingsHelperText(
                    text = "Ответ: ${assistantState.lastReply}",
                    color = NewSettingsDesign.TextPrimaryColor,
                )
            }
            if (assistantState.lastSttMs > 0L || assistantState.lastLlmMs > 0L || assistantState.lastToolName.isNotBlank()) {
                val meta = buildString {
                    if (assistantState.lastToolName.isNotBlank()) append("tool=${assistantState.lastToolName}")
                    if (assistantState.lastSttMs > 0L) {
                        if (isNotEmpty()) append(" · ")
                        append("STT ${assistantState.lastSttMs}мс")
                    }
                    if (assistantState.lastLlmMs > 0L) {
                        if (isNotEmpty()) append(" · ")
                        append("LLM ${assistantState.lastLlmMs}мс")
                    }
                }
                NewSettingsHelperText(text = meta)
            }
            if (!assistantState.errorMessage.isNullOrBlank()) {
                NewSettingsHelperText(
                    text = assistantState.errorMessage.orEmpty(),
                    color = NewSettingsDesign.DangerColor,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(NewSettingsDesign.OptionGroupSpacing),
            ) {
                NewSettingsActionButton(
                    label = if (assistantState.isBusy) {
                        stringResource(R.string.assistant_stop_button)
                    } else {
                        stringResource(R.string.assistant_activate_button)
                    },
                    onClick = { AssistantOrchestrator.toggleListening(context) },
                    style = if (assistantState.isBusy) {
                        NewSettingsButtonStyle.Danger
                    } else {
                        NewSettingsButtonStyle.Primary
                    },
                    modifier = Modifier.weight(1f),
                )
                if (modelsState.isReady && !assistantState.modelsLoaded && !assistantState.isBusy) {
                    NewSettingsActionButton(
                        label = stringResource(R.string.assistant_preload_button),
                        onClick = { AssistantOrchestrator.preloadModels(context) },
                        style = NewSettingsButtonStyle.Secondary,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            NewSettingsToggleRow(
                label = stringResource(R.string.assistant_wheel_button_title),
                description = stringResource(R.string.assistant_wheel_button_desc),
                active = wheelButtonEnabled,
                onClick = {
                    val next = !wheelButtonEnabled
                    wheelButtonEnabled = next
                    AssistantConfig.setWheelButtonEnabled(context, next)
                    DclLogRecorder.log("Assistant", "Config changed: wheelButtonEnabled=$next")
                },
            )
        }

        NewSettingsSectionCard {
            NewSettingsValueRow(
                label = stringResource(R.string.assistant_mic_permission_title),
                value = if (hasMicPermission) {
                    stringResource(R.string.assistant_mic_permission_granted)
                } else {
                    stringResource(R.string.assistant_mic_permission_missing)
                },
            )
            if (!hasMicPermission) {
                NewSettingsActionButton(
                    label = stringResource(R.string.launcher_permission_request_action),
                    onClick = { AssistantPermissionActivity.start(context) },
                    style = NewSettingsButtonStyle.Primary,
                )
            }
        }

        NewSettingsSectionCard {
            val silenceMin = AssistantConfig.MIN_VAD_MIN_SILENCE_MS
            val silenceMax = AssistantConfig.MAX_VAD_MIN_SILENCE_MS
            val silenceStep = AssistantConfig.VAD_MIN_SILENCE_STEP_MS
            val snappedSilenceMs = AssistantConfig.normalizeVadMinSilenceMs(silencePauseSliderMs.roundToInt())
            NewSettingsSliderRow(
                label = stringResource(R.string.assistant_silence_pause_title),
                value = snappedSilenceMs.toFloat(),
                valueText = stringResource(
                    R.string.assistant_silence_pause_value,
                    snappedSilenceMs / 1000f,
                ),
                valueRange = silenceMin.toFloat()..silenceMax.toFloat(),
                steps = ((silenceMax - silenceMin) / silenceStep) - 1,
                description = stringResource(R.string.assistant_silence_pause_desc),
                onValueChange = { value ->
                    silencePauseSliderMs = AssistantConfig.normalizeVadMinSilenceMs(value.roundToInt()).toFloat()
                },
                onValueChangeFinished = {
                    val normalized = AssistantConfig.normalizeVadMinSilenceMs(silencePauseSliderMs.roundToInt())
                    silencePauseSliderMs = normalized.toFloat()
                    AssistantConfig.setVadMinSilenceMs(context, normalized)
                    DclLogRecorder.log("Assistant", "Config changed: vadMinSilenceMs=$normalized")
                },
            )
            val thresholdMin = AssistantConfig.MIN_VAD_THRESHOLD_PERCENT
            val thresholdMax = AssistantConfig.MAX_VAD_THRESHOLD_PERCENT
            val thresholdStep = AssistantConfig.VAD_THRESHOLD_STEP_PERCENT
            val snappedThresholdPercent =
                AssistantConfig.normalizeVadThresholdPercent(vadThresholdSliderPercent.roundToInt())
            NewSettingsSliderRow(
                label = stringResource(R.string.assistant_vad_threshold_title),
                value = snappedThresholdPercent.toFloat(),
                valueText = stringResource(
                    R.string.assistant_vad_threshold_value,
                    snappedThresholdPercent / 100f,
                ),
                valueRange = thresholdMin.toFloat()..thresholdMax.toFloat(),
                steps = ((thresholdMax - thresholdMin) / thresholdStep) - 1,
                description = stringResource(R.string.assistant_vad_threshold_desc),
                onValueChange = { value ->
                    vadThresholdSliderPercent =
                        AssistantConfig.normalizeVadThresholdPercent(value.roundToInt()).toFloat()
                },
                onValueChangeFinished = {
                    val normalized =
                        AssistantConfig.normalizeVadThresholdPercent(vadThresholdSliderPercent.roundToInt())
                    vadThresholdSliderPercent = normalized.toFloat()
                    AssistantConfig.setVadThresholdPercent(context, normalized)
                    DclLogRecorder.log("Assistant", "Config changed: vadThreshold=${normalized / 100f}")
                },
            )
        }

        NewSettingsSectionCard(
            title = stringResource(R.string.assistant_models_title),
            description = stringResource(R.string.assistant_models_desc),
        ) {
            NewSettingsHelperText(
                text = stringResource(
                    R.string.assistant_models_ready_summary,
                    modelsState.completedCount,
                    modelsState.totalCount,
                    AssistantModelStore.formatBytes(modelsState.totalDownloadedBytes),
                ),
                color = NewSettingsDesign.TextSecondaryColor,
            )
            NewSettingsHelperText(
                text = stringResource(
                    R.string.assistant_models_free_space,
                    AssistantModelStore.formatBytes(modelsState.freeSpaceBytes),
                ),
            )

            OutlinedTextField(
                value = mailRuUrl,
                onValueChange = { value ->
                    mailRuUrl = value
                    AssistantConfig.setModelsMailRuUrl(context, value)
                },
                label = { Text(stringResource(R.string.assistant_models_url_label)) },
                placeholder = { Text(stringResource(R.string.assistant_models_url_placeholder)) },
                singleLine = true,
                enabled = !modelsState.isDownloading,
                colors = assistantTextFieldColors(),
                modifier = Modifier.fillMaxWidth(),
            )

            if (modelsState.isDownloading) {
                val progress = modelsState.currentProgressFraction
                val currentFile = modelsState.currentFileName.orEmpty()
                val totalBytes = modelsState.currentFileTotalBytes ?: 0L
                Text(
                    text = if (currentFile.isNotBlank()) {
                        "$currentFile · ${AssistantModelStore.formatBytes(modelsState.currentFileDownloadedBytes)} / ${AssistantModelStore.formatBytes(totalBytes)}"
                    } else {
                        "Подготовка загрузки…"
                    },
                    color = NewSettingsDesign.TextSecondaryColor,
                    fontSize = NewSettingsDesign.HelperTextSize,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = NewSettingsDesign.HelperTextPaddingHorizontal),
                )
                if (progress != null) {
                    LinearProgressIndicator(
                        progress = { progress },
                        color = NewSettingsDesign.AccentColor,
                        trackColor = NewSettingsDesign.resolvedSurfaceColor(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp)),
                    )
                } else {
                    LinearProgressIndicator(
                        color = NewSettingsDesign.AccentColor,
                        trackColor = NewSettingsDesign.resolvedSurfaceColor(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp)),
                    )
                }
            }

            if (!modelsState.errorMessage.isNullOrBlank()) {
                NewSettingsHelperText(
                    text = modelsState.errorMessage.orEmpty(),
                    color = NewSettingsDesign.DangerColor,
                )
            }

            modelsState.files.forEach { fileStatus ->
                val statusLabel = when {
                    fileStatus.isDownloading -> stringResource(
                        R.string.assistant_models_file_downloading,
                        AssistantModelStore.formatBytes(fileStatus.downloadedBytes),
                        AssistantModelStore.formatBytes(fileStatus.totalBytes ?: fileStatus.spec.approxSizeBytes),
                    )
                    fileStatus.exists -> stringResource(
                        R.string.assistant_models_file_ready,
                        AssistantModelStore.formatBytes(fileStatus.sizeBytes),
                    )
                    else -> stringResource(
                        R.string.assistant_models_file_missing,
                        AssistantModelStore.formatBytes(fileStatus.spec.approxSizeBytes),
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(NewSettingsDesign.ControlRowCornerRadius))
                        .background(NewSettingsDesign.resolvedSurfaceColor())
                        .padding(
                            horizontal = NewSettingsDesign.ControlRowPaddingHorizontal,
                            vertical = NewSettingsDesign.ControlRowPaddingVertical,
                        ),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                        Text(
                            text = fileStatus.spec.fileName,
                            color = NewSettingsDesign.TextPrimaryColor,
                            fontSize = NewSettingsDesign.ControlLabelSize,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = if (isRussian) fileStatus.spec.descriptionRu else fileStatus.spec.descriptionEn,
                            color = NewSettingsDesign.TextMutedColor,
                            fontSize = NewSettingsDesign.HelperTextSize,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text(
                        text = statusLabel,
                        color = when {
                            fileStatus.isDownloading -> NewSettingsDesign.AccentColor
                            fileStatus.exists -> NewSettingsDesign.SuccessColor
                            else -> NewSettingsDesign.TextMutedColor
                        },
                        fontSize = NewSettingsDesign.HelperTextSize,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(NewSettingsDesign.OptionGroupSpacing),
            ) {
                if (modelsState.isDownloading) {
                    NewSettingsActionButton(
                        label = stringResource(R.string.assistant_models_cancel_button),
                        onClick = { AssistantModelStore.cancelDownload() },
                        style = NewSettingsButtonStyle.Danger,
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    NewSettingsActionButton(
                        label = stringResource(R.string.assistant_models_download_button),
                        onClick = { AssistantModelStore.startDownload(context, mailRuUrl) },
                        style = NewSettingsButtonStyle.Primary,
                        enabled = !modelsState.isReady,
                        modifier = Modifier.weight(1f),
                    )
                }
                if (modelsState.totalDownloadedBytes > 0L && !modelsState.isDownloading) {
                    NewSettingsActionButton(
                        label = stringResource(R.string.assistant_models_delete_button),
                        onClick = { AssistantModelStore.deleteAll(context) },
                        style = NewSettingsButtonStyle.Danger,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        NewSettingsSectionCard(
            title = stringResource(R.string.assistant_memory_title),
        ) {
            NewSettingsToggleRow(
                label = stringResource(R.string.assistant_auto_unload_title),
                description = stringResource(R.string.assistant_auto_unload_desc),
                active = autoUnloadEnabled,
                onClick = {
                    val next = !autoUnloadEnabled
                    autoUnloadEnabled = next
                    AssistantConfig.setAutoUnloadEnabled(context, next)
                },
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(NewSettingsDesign.OptionGroupSpacing),
            ) {
                NewSettingsActionButton(
                    label = stringResource(R.string.assistant_reset_context_button),
                    onClick = { AssistantOrchestrator.resetContext() },
                    style = NewSettingsButtonStyle.Secondary,
                    enabled = assistantState.modelsLoaded && !assistantState.isBusy,
                    modifier = Modifier.weight(1f),
                )
                NewSettingsActionButton(
                    label = stringResource(R.string.assistant_unload_button),
                    onClick = { AssistantOrchestrator.unloadModels() },
                    style = NewSettingsButtonStyle.Secondary,
                    enabled = assistantState.modelsLoaded,
                    modifier = Modifier.weight(1f),
                )
            }
        }

        NewSettingsSectionCard(
            title = stringResource(R.string.assistant_text_test_title),
            description = stringResource(R.string.assistant_text_test_desc),
        ) {
            OutlinedTextField(
                value = testCommandText,
                onValueChange = { testCommandText = it },
                placeholder = { Text(stringResource(R.string.assistant_text_test_placeholder)) },
                singleLine = true,
                enabled = !assistantState.isBusy && assistantState.stage != AssistantStage.LOADING_MODELS,
                colors = assistantTextFieldColors(),
                modifier = Modifier.fillMaxWidth(),
            )
            NewSettingsActionButton(
                label = stringResource(R.string.assistant_text_test_send),
                onClick = {
                    val cmd = testCommandText.trim()
                    if (cmd.isNotEmpty()) {
                        AssistantOrchestrator.runTextCommand(context, cmd)
                    }
                },
                style = NewSettingsButtonStyle.Primary,
                enabled = testCommandText.isNotBlank() && modelsState.isReady && !assistantState.isBusy,
            )
        }

        NewSettingsInfoBanner(
            title = stringResource(R.string.assistant_cloud_fallback_title),
            message = stringResource(R.string.assistant_cloud_fallback_desc),
        )
    }
}

@Composable
private fun assistantTextFieldColors() = OutlinedTextFieldDefaults.colors(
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
