package vad.dashing.tbox.ui.launcher

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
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
import vad.dashing.tbox.assistant.AssistantLearnedActionFormatter
import vad.dashing.tbox.assistant.AssistantLearnedCommandStore
import vad.dashing.tbox.assistant.AssistantModelStore
import vad.dashing.tbox.assistant.AssistantNativeLoader
import vad.dashing.tbox.assistant.AssistantOrchestrator
import vad.dashing.tbox.assistant.AssistantPermissionActivity
import vad.dashing.tbox.assistant.AssistantStage
import vad.dashing.tbox.assistant.AssistantSystemAlertsCoordinator
import vad.dashing.tbox.assistant.AssistantTrainingMode
import vad.dashing.tbox.assistant.AssistantTtsEngine
import vad.dashing.tbox.assistant.AssistantTtsModel
import vad.dashing.tbox.assistant.AssistantCloudKeys
import vad.dashing.tbox.assistant.AssistantTtsStore
import vad.dashing.tbox.assistant.AssistantWheelButtonMode
import vad.dashing.tbox.assistant.LearnedCommand
import vad.dashing.tbox.assistant.YandexSpeechKitVoice

@Composable
internal fun NewSettingsAssistantSection(
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val assistantState by AssistantOrchestrator.state.collectAsStateWithLifecycle()
    val modelsState by AssistantModelStore.state.collectAsStateWithLifecycle()
    val ttsStoreState by AssistantTtsStore.state.collectAsStateWithLifecycle()
    val ttsEngineState by AssistantTtsEngine.state.collectAsStateWithLifecycle()

    var hasMicPermission by remember(context) {
        mutableStateOf(AssistantOrchestrator.hasRecordAudioPermission(context))
    }
    var mailRuUrl by remember(context) {
        mutableStateOf(AssistantConfig.getModelsMailRuUrl(context))
    }
    var autoUnloadEnabled by remember(context) {
        mutableStateOf(AssistantConfig.isAutoUnloadEnabled(context))
    }
    var autoLoadOnStartupEnabled by remember(context) {
        mutableStateOf(AssistantConfig.isAutoLoadOnStartupEnabled(context))
    }
    var wheelButtonEnabled by remember(context) {
        mutableStateOf(AssistantConfig.isWheelButtonEnabled(context))
    }
    var wheelButtonMode by remember(context) {
        mutableStateOf(AssistantConfig.getWheelButtonMode(context))
    }
    var silencePauseSliderMs by remember(context) {
        mutableFloatStateOf(AssistantConfig.getVadMinSilenceMs(context).toFloat())
    }
    var vadThresholdSliderPercent by remember(context) {
        mutableFloatStateOf(AssistantConfig.getVadThresholdPercent(context).toFloat())
    }
    var ttsEnabled by remember(context) {
        mutableStateOf(AssistantConfig.isTtsEnabled(context))
    }
    var announceIncomingCallEnabled by remember(context) {
        mutableStateOf(AssistantConfig.isAnnounceIncomingCallEnabled(context))
    }
    var selectedTtsModel by remember(context) {
        mutableStateOf(AssistantConfig.getSelectedTtsModel(context))
    }
    var selectedTtsVoiceId by remember(context, selectedTtsModel) {
        mutableStateOf(AssistantConfig.getSelectedTtsVoiceId(context, selectedTtsModel))
    }
    var yandexTtsEnabled by remember(context) {
        mutableStateOf(AssistantConfig.isYandexTtsEnabled(context))
    }
    var modelsSectionExpanded by remember { mutableStateOf(false) }
    var ttsModelSectionExpanded by remember { mutableStateOf(false) }
    var testCommandText by remember { mutableStateOf("") }

    val isRussian = remember {
        Locale.getDefault().language.equals("ru", ignoreCase = true)
    }

    LaunchedEffect(context) {
        AssistantModelStore.refresh(context)
        AssistantTtsStore.refresh(context)
        yandexTtsEnabled = AssistantConfig.isYandexTtsEnabled(context)
        hasMicPermission = AssistantOrchestrator.hasRecordAudioPermission(context)
    }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasMicPermission = AssistantOrchestrator.hasRecordAudioPermission(context)
                yandexTtsEnabled = AssistantConfig.isYandexTtsEnabled(context)
                AssistantModelStore.refresh(context)
                AssistantTtsStore.refresh(context)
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
        assistantState.modelsLoaded -> stringResource(R.string.assistant_status_ram_all)
        assistantState.audioLoaded && assistantState.llmLoading ->
            stringResource(R.string.assistant_status_ram_base_loading_llm)
        assistantState.audioLoaded -> stringResource(R.string.assistant_status_ram_base)
        assistantState.llmLoaded -> stringResource(R.string.assistant_status_ram_llm)
        else -> stringResource(R.string.assistant_status_ready_idle)
    }

    val statusBadgeValue = when {
        assistantState.modelsLoaded -> "RAM"
        assistantState.audioLoaded && assistantState.llmLoading -> "STT→RAM"
        assistantState.audioLoaded -> "STT"
        assistantState.llmLoaded -> "LLM"
        else -> "${modelsState.completedCount}/${modelsState.totalCount}"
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
                value = statusBadgeValue,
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
                if (modelsState.isReady && !assistantState.modelsLoaded && !assistantState.isBusy && !assistantState.llmLoading) {
                    NewSettingsActionButton(
                        label = stringResource(R.string.assistant_preload_button),
                        onClick = { AssistantOrchestrator.preloadModels(context) },
                        style = NewSettingsButtonStyle.Secondary,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            NewSettingsToggleRow(
                label = stringResource(R.string.assistant_auto_load_on_startup_title),
                description = stringResource(R.string.assistant_auto_load_on_startup_desc),
                active = autoLoadOnStartupEnabled,
                onClick = {
                    val next = !autoLoadOnStartupEnabled
                    autoLoadOnStartupEnabled = next
                    AssistantConfig.setAutoLoadOnStartupEnabled(context, next)
                    DclLogRecorder.log("Assistant", "Config changed: autoLoadOnStartupEnabled=$next")
                },
            )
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
            AnimatedVisibility(visible = wheelButtonEnabled) {
                NewSettingsOptionGroup(
                    title = stringResource(R.string.assistant_wheel_button_mode_title),
                    description = stringResource(
                        if (wheelButtonMode == AssistantWheelButtonMode.LONG_PRESS) {
                            R.string.assistant_wheel_button_mode_long_desc
                        } else {
                            R.string.assistant_wheel_button_mode_single_desc
                        },
                    ),
                    options = listOf(
                        NewSettingsOption(
                            value = AssistantWheelButtonMode.SINGLE_PRESS,
                            label = stringResource(R.string.assistant_wheel_button_mode_single),
                        ),
                        NewSettingsOption(
                            value = AssistantWheelButtonMode.LONG_PRESS,
                            label = stringResource(R.string.assistant_wheel_button_mode_long),
                        ),
                    ),
                    selectedValue = wheelButtonMode,
                    singleRowSegmented = true,
                    onSelect = { mode ->
                        if (wheelButtonMode != mode) {
                            wheelButtonMode = mode
                            AssistantConfig.setWheelButtonMode(context, mode)
                            DclLogRecorder.log("Assistant", "Config changed: wheelButtonMode=${mode.storageKey}")
                        }
                    },
                )
            }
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

        NewSettingsSectionCard {
            val modelsStatusText = when {
                modelsState.isDownloading -> stringResource(R.string.assistant_download_status_downloading)
                modelsState.isReady -> stringResource(R.string.assistant_download_status_downloaded)
                modelsState.completedCount > 0 -> stringResource(
                    R.string.assistant_download_status_partial,
                    modelsState.completedCount,
                    modelsState.totalCount,
                )
                else -> stringResource(R.string.assistant_download_status_not_downloaded)
            }
            val modelsStatusColor = when {
                modelsState.isDownloading -> NewSettingsDesign.AccentColor
                modelsState.isReady -> NewSettingsDesign.SuccessColor
                else -> NewSettingsDesign.TextMutedColor
            }
            ExpandableStatusHeader(
                title = stringResource(R.string.assistant_models_title),
                description = stringResource(R.string.assistant_models_desc),
                statusText = modelsStatusText,
                statusColor = modelsStatusColor,
                expanded = modelsSectionExpanded,
                onClick = { modelsSectionExpanded = !modelsSectionExpanded },
            )
            AnimatedVisibility(visible = modelsSectionExpanded) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(NewSettingsDesign.CardRowListSpacing),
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
            }
        }

        NewSettingsSectionCard(
            title = stringResource(R.string.assistant_tts_title),
        ) {
            NewSettingsToggleRow(
                label = stringResource(R.string.assistant_tts_enable_title),
                description = stringResource(R.string.assistant_tts_enable_desc),
                active = ttsEnabled,
                onClick = {
                    val next = !ttsEnabled
                    ttsEnabled = next
                    AssistantConfig.setTtsEnabled(context, next)
                    if (!next) {
                        AssistantTtsEngine.stop()
                    }
                    DclLogRecorder.log("Assistant", "Config changed: ttsEnabled=$next")
                },
            )

            val selectedTtsReady = ttsStoreState.statusOf(selectedTtsModel).isInstalled
            val canEnableAnnounce = modelsState.isReady && (selectedTtsReady || yandexTtsEnabled)
            NewSettingsToggleRow(
                label = stringResource(R.string.assistant_announce_call_title),
                description = stringResource(
                    if (canEnableAnnounce) R.string.assistant_announce_call_desc
                    else R.string.assistant_announce_call_need_models,
                ),
                active = announceIncomingCallEnabled && canEnableAnnounce,
                enabled = canEnableAnnounce || announceIncomingCallEnabled,
                onClick = {
                    val next = if (!canEnableAnnounce) false else !announceIncomingCallEnabled
                    announceIncomingCallEnabled = next
                    AssistantConfig.setAnnounceIncomingCallEnabled(context, next)
                    DclLogRecorder.log("Assistant", "Config changed: announceIncomingCallEnabled=$next")
                },
            )

            AnimatedVisibility(visible = ttsEnabled) {
                val modelStatus = ttsStoreState.statusOf(selectedTtsModel)
                val coreLibsReady = remember(modelsState.totalDownloadedBytes, modelsState.completedCount) {
                    AssistantNativeLoader.areLibrariesReady(context)
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(NewSettingsDesign.OptionGroupSpacing),
                ) {
                    val ttsStatusText = when {
                        modelStatus.isDownloading -> stringResource(R.string.assistant_download_status_downloading)
                        modelStatus.isInstalled -> stringResource(R.string.assistant_download_status_downloaded)
                        else -> stringResource(R.string.assistant_download_status_not_downloaded)
                    }
                    val ttsStatusColor = when {
                        modelStatus.isDownloading -> NewSettingsDesign.AccentColor
                        modelStatus.isInstalled -> NewSettingsDesign.SuccessColor
                        else -> NewSettingsDesign.TextMutedColor
                    }
                    val selectedVoiceLabel = selectedTtsModel.voices
                        .firstOrNull { it.id == selectedTtsVoiceId }
                        ?.let { if (isRussian) it.labelRu else it.labelEn }
                    val selectedModelTitle = if (isRussian) selectedTtsModel.titleRu else selectedTtsModel.titleEn
                    val ttsSummary = if (selectedVoiceLabel != null) {
                        "$selectedModelTitle · $selectedVoiceLabel"
                    } else {
                        selectedModelTitle
                    }
                    ExpandableStatusHeader(
                        title = stringResource(R.string.assistant_tts_model_label),
                        description = ttsSummary,
                        statusText = ttsStatusText,
                        statusColor = ttsStatusColor,
                        expanded = ttsModelSectionExpanded,
                        useSurfaceContainer = true,
                        onClick = { ttsModelSectionExpanded = !ttsModelSectionExpanded },
                    )

                    AnimatedVisibility(visible = ttsModelSectionExpanded) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(NewSettingsDesign.OptionGroupSpacing),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(NewSettingsDesign.OptionGroupSpacing),
                            ) {
                        AssistantTtsModel.entries.forEach { model ->
                            val isSelected = model == selectedTtsModel
                            val status = ttsStoreState.statusOf(model)
                            val badge = if (status.isInstalled) {
                                stringResource(
                                    R.string.assistant_tts_model_ready,
                                    AssistantModelStore.formatBytes(status.sizeBytes),
                                )
                            } else {
                                stringResource(
                                    R.string.assistant_tts_model_missing,
                                    AssistantModelStore.formatBytes(model.approxSizeBytes),
                                )
                            }
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(NewSettingsDesign.ControlRowCornerRadius))
                                    .background(
                                        if (isSelected) {
                                            NewSettingsDesign.AccentColor.copy(alpha = 0.16f)
                                        } else {
                                            NewSettingsDesign.resolvedSurfaceColor()
                                        },
                                    )
                                    .border(
                                        width = if (isSelected) 1.5.dp else 1.dp,
                                        color = if (isSelected) {
                                            NewSettingsDesign.AccentColor
                                        } else {
                                            NewSettingsDesign.BorderColor.copy(alpha = 0.35f)
                                        },
                                        shape = RoundedCornerShape(NewSettingsDesign.ControlRowCornerRadius),
                                    )
                                    .clickable {
                                        if (selectedTtsModel != model) {
                                            AssistantTtsEngine.stop()
                                            selectedTtsModel = model
                                            selectedTtsVoiceId = AssistantConfig.getSelectedTtsVoiceId(context, model)
                                            AssistantConfig.setSelectedTtsModel(context, model)
                                            DclLogRecorder.log("Assistant", "Config changed: ttsModel=${model.id}")
                                        }
                                    }
                                    .padding(
                                        horizontal = NewSettingsDesign.ControlRowPaddingHorizontal,
                                        vertical = NewSettingsDesign.ControlRowPaddingVertical,
                                    ),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = if (isRussian) model.titleRu else model.titleEn,
                                    color = NewSettingsDesign.TextPrimaryColor,
                                    fontSize = NewSettingsDesign.ControlLabelSize,
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = if (isRussian) model.descriptionRu else model.descriptionEn,
                                    color = NewSettingsDesign.TextMutedColor,
                                    fontSize = NewSettingsDesign.HelperTextSize,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = badge,
                                    color = if (status.isInstalled) {
                                        NewSettingsDesign.SuccessColor
                                    } else {
                                        NewSettingsDesign.TextMutedColor
                                    },
                                    fontSize = NewSettingsDesign.HelperTextSize,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                )
                            }
                        }
                    }

                    if (!coreLibsReady) {
                        NewSettingsHelperText(
                            text = stringResource(R.string.assistant_tts_libs_missing_hint),
                            color = NewSettingsDesign.DangerColor,
                        )
                    }

                    if (!modelStatus.isInstalled || modelStatus.isDownloading) {
                        NewSettingsHelperText(
                            text = stringResource(
                                R.string.assistant_tts_download_hint,
                                selectedTtsModel.zipFileName,
                            ),
                        )
                    }

                    if (modelStatus.isDownloading) {
                        val totalBytes = modelStatus.totalBytes ?: selectedTtsModel.approxSizeBytes
                        Text(
                            text = if (totalBytes > 0L) {
                                stringResource(
                                    R.string.assistant_tts_downloading_file,
                                    selectedTtsModel.zipFileName,
                                    AssistantModelStore.formatBytes(modelStatus.downloadedBytes),
                                    AssistantModelStore.formatBytes(totalBytes),
                                )
                            } else {
                                stringResource(R.string.assistant_tts_preparing)
                            },
                            color = NewSettingsDesign.TextSecondaryColor,
                            fontSize = NewSettingsDesign.HelperTextSize,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = NewSettingsDesign.HelperTextPaddingHorizontal),
                        )
                        val progress = modelStatus.progressFraction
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

                    if (!modelStatus.errorMessage.isNullOrBlank()) {
                        NewSettingsHelperText(
                            text = modelStatus.errorMessage,
                            color = NewSettingsDesign.DangerColor,
                        )
                    }

                    if (!ttsEngineState.errorMessage.isNullOrBlank()) {
                        NewSettingsHelperText(
                            text = ttsEngineState.errorMessage.orEmpty(),
                            color = NewSettingsDesign.DangerColor,
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(NewSettingsDesign.OptionGroupSpacing),
                    ) {
                        if (modelStatus.isDownloading) {
                            NewSettingsActionButton(
                                label = stringResource(R.string.assistant_tts_cancel_button),
                                onClick = { AssistantTtsStore.cancelDownload() },
                                style = NewSettingsButtonStyle.Danger,
                                modifier = Modifier.weight(1f),
                            )
                        } else if (!modelStatus.isInstalled) {
                            NewSettingsActionButton(
                                label = stringResource(
                                    R.string.assistant_tts_download_button,
                                    if (isRussian) selectedTtsModel.titleRu else selectedTtsModel.titleEn,
                                ),
                                onClick = {
                                    AssistantTtsStore.startDownload(context, selectedTtsModel, mailRuUrl)
                                },
                                style = NewSettingsButtonStyle.Primary,
                                enabled = !ttsStoreState.isDownloading,
                                modifier = Modifier.weight(1f),
                            )
                        } else {
                            NewSettingsActionButton(
                                label = stringResource(R.string.assistant_tts_delete_button),
                                onClick = { AssistantTtsStore.deleteModel(context, selectedTtsModel) },
                                style = NewSettingsButtonStyle.Danger,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }

                    NewSettingsGroupTitle(title = stringResource(R.string.assistant_tts_voices_label))

                    if (!modelStatus.isInstalled) {
                        NewSettingsHelperText(
                            text = stringResource(R.string.assistant_tts_voices_need_download),
                        )
                    } else if (ttsEngineState.isLoading) {
                        NewSettingsHelperText(
                            text = stringResource(R.string.assistant_tts_loading_voice),
                            color = NewSettingsDesign.AccentColor,
                        )
                    }

                    selectedTtsModel.voices.forEach { voice ->
                        val isVoiceSelected = voice.id == selectedTtsVoiceId
                        val isVoiceActive = ttsEngineState.isVoiceActive(selectedTtsModel, voice.id)
                        val isVoiceBusy = isVoiceActive && (ttsEngineState.isLoading || ttsEngineState.isSynthesizing)
                        val isVoicePlaying = isVoiceActive && ttsEngineState.isPlaying
                        val canPlay = modelStatus.isInstalled && coreLibsReady

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(NewSettingsDesign.ControlRowCornerRadius))
                                .background(
                                    if (isVoiceSelected) {
                                        NewSettingsDesign.AccentColor.copy(alpha = 0.14f)
                                    } else {
                                        NewSettingsDesign.resolvedSurfaceColor()
                                    },
                                )
                                .border(
                                    width = if (isVoiceSelected) 1.dp else 0.dp,
                                    color = if (isVoiceSelected) {
                                        NewSettingsDesign.AccentColor
                                    } else {
                                        NewSettingsDesign.resolvedSurfaceColor()
                                    },
                                    shape = RoundedCornerShape(NewSettingsDesign.ControlRowCornerRadius),
                                )
                                .clickable {
                                    selectedTtsVoiceId = voice.id
                                    AssistantConfig.setSelectedTtsVoiceId(context, selectedTtsModel, voice.id)
                                    DclLogRecorder.log(
                                        "Assistant",
                                        "Config changed: ttsVoice=${selectedTtsModel.id}:${voice.id}",
                                    )
                                }
                                .padding(
                                    start = NewSettingsDesign.ControlRowPaddingHorizontal,
                                    end = 8.dp,
                                    top = 8.dp,
                                    bottom = 8.dp,
                                ),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(16.dp)
                                        .clip(CircleShape)
                                        .border(
                                            width = if (isVoiceSelected) 5.dp else 1.5.dp,
                                            color = if (isVoiceSelected) {
                                                NewSettingsDesign.AccentColor
                                            } else {
                                                NewSettingsDesign.TextMutedColor
                                            },
                                            shape = CircleShape,
                                        ),
                                )
                                Text(
                                    text = if (isRussian) voice.labelRu else voice.labelEn,
                                    color = if (isVoiceSelected) {
                                        NewSettingsDesign.TextPrimaryColor
                                    } else {
                                        NewSettingsDesign.TextSecondaryColor
                                    },
                                    fontSize = NewSettingsDesign.ControlLabelSize,
                                    fontWeight = if (isVoiceSelected) FontWeight.SemiBold else FontWeight.Normal,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }

                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(CircleShape)
                                    .background(
                                        when {
                                            isVoiceActive -> NewSettingsDesign.DangerColor.copy(alpha = 0.2f)
                                            canPlay -> NewSettingsDesign.AccentColor.copy(alpha = 0.18f)
                                            else -> NewSettingsDesign.BorderColor.copy(alpha = 0.2f)
                                        },
                                    )
                                    .clickable(enabled = canPlay || isVoiceActive) {
                                        AssistantTtsEngine.previewVoice(context, selectedTtsModel, voice)
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                when {
                                    isVoiceBusy -> {
                                        CircularProgressIndicator(
                                            color = NewSettingsDesign.AccentColor,
                                            strokeWidth = 2.dp,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                    isVoicePlaying -> {
                                        Box(
                                            modifier = Modifier
                                                .size(12.dp)
                                                .clip(RoundedCornerShape(2.dp))
                                                .background(NewSettingsDesign.DangerColor),
                                        )
                                    }
                                    else -> {
                                        Icon(
                                            imageVector = Icons.Filled.PlayArrow,
                                            contentDescription = stringResource(R.string.assistant_tts_play_cd),
                                            tint = if (canPlay) {
                                                NewSettingsDesign.AccentColor
                                            } else {
                                                NewSettingsDesign.TextMutedColor.copy(alpha = 0.5f)
                                            },
                                            modifier = Modifier.size(22.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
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
                    enabled = assistantState.llmLoaded && !assistantState.isBusy,
                    modifier = Modifier.weight(1f),
                )
                NewSettingsActionButton(
                    label = stringResource(R.string.assistant_unload_button),
                    onClick = { AssistantOrchestrator.unloadModels() },
                    style = NewSettingsButtonStyle.Secondary,
                    enabled = assistantState.hasAnyLoaded || assistantState.llmLoading,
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
    }
}

@Composable
internal fun NewSettingsAssistantOnlineSection(
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val ttsEngineState by AssistantTtsEngine.state.collectAsStateWithLifecycle()
    val cloudKeysStatus by AssistantCloudKeys.status.collectAsStateWithLifecycle()
    val coroutineScope = rememberCoroutineScope()

    var yandexTtsEnabled by remember(context) {
        mutableStateOf(AssistantConfig.isYandexTtsEnabled(context))
    }
    var selectedYandexVoice by remember(context) {
        mutableStateOf(AssistantConfig.getYandexTtsVoice(context))
    }
    var manualDeepSeekKey by remember(context) {
        mutableStateOf(AssistantCloudKeys.getManualDeepSeekKey(context))
    }
    var manualYandexKey by remember(context) {
        mutableStateOf(AssistantCloudKeys.getManualYandexKey(context))
    }

    val isRussian = remember {
        Locale.getDefault().language.equals("ru", ignoreCase = true)
    }

    LaunchedEffect(context) {
        AssistantCloudKeys.refreshStatusFromCache(context)
    }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                yandexTtsEnabled = AssistantConfig.isYandexTtsEnabled(context)
                AssistantCloudKeys.refreshStatusFromCache(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    @Suppress("DEPRECATION")
    val clipboardManager = LocalClipboardManager.current

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(NewSettingsDesign.ContentSectionSpacing),
    ) {
        NewSettingsSectionCard {
            NewSettingsToggleRow(
                label = stringResource(R.string.assistant_yandex_tts_enable_title),
                description = stringResource(R.string.assistant_yandex_tts_enable_desc),
                active = yandexTtsEnabled,
                onClick = {
                    val next = !yandexTtsEnabled
                    yandexTtsEnabled = next
                    AssistantConfig.setYandexTtsEnabled(context, next)
                    if (next) {
                        coroutineScope.launch {
                            AssistantCloudKeys.refresh(context)
                        }
                    } else {
                        AssistantTtsEngine.stop()
                    }
                    DclLogRecorder.log("Assistant", "Config changed: yandexTtsEnabled=$next")
                },
            )

            val keysStatusText = when {
                cloudKeysStatus.isLoading -> stringResource(R.string.assistant_cloud_keys_status_loading)
                cloudKeysStatus.hasDeepSeekKey || cloudKeysStatus.hasYandexKey -> stringResource(
                    R.string.assistant_cloud_keys_status_ok,
                    if (cloudKeysStatus.hasDeepSeekKey) "✓" else "—",
                    if (cloudKeysStatus.hasYandexKey) "✓" else "—",
                )
                else -> stringResource(R.string.assistant_cloud_keys_status_missing)
            }
            NewSettingsHelperText(
                text = keysStatusText,
                color = if (cloudKeysStatus.hasYandexKey) {
                    NewSettingsDesign.SuccessColor
                } else {
                    NewSettingsDesign.TextMutedColor
                },
            )
            if (!cloudKeysStatus.lastError.isNullOrBlank()) {
                NewSettingsHelperText(
                    text = cloudKeysStatus.lastError.orEmpty(),
                    color = NewSettingsDesign.DangerColor,
                )
            }
            NewSettingsActionButton(
                label = stringResource(R.string.assistant_cloud_keys_refresh_button),
                onClick = {
                    coroutineScope.launch {
                        AssistantCloudKeys.refresh(context)
                    }
                },
                style = NewSettingsButtonStyle.Secondary,
                enabled = !cloudKeysStatus.isLoading,
                modifier = Modifier.fillMaxWidth(),
            )

            AnimatedVisibility(visible = yandexTtsEnabled) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(NewSettingsDesign.OptionGroupSpacing),
                ) {
                    NewSettingsGroupTitle(title = stringResource(R.string.assistant_yandex_tts_voices_label))
                    YandexSpeechKitVoice.entries.forEach { voice ->
                        val isVoiceSelected = voice == selectedYandexVoice
                        val voiceKey = AssistantTtsEngine.yandexVoiceKey(voice)
                        val isVoiceActive = ttsEngineState.activeVoiceKey == voiceKey
                        val isVoiceBusy = isVoiceActive && (ttsEngineState.isLoading || ttsEngineState.isSynthesizing)
                        val isVoicePlaying = isVoiceActive && ttsEngineState.isPlaying

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(NewSettingsDesign.ControlRowCornerRadius))
                                .background(
                                    if (isVoiceSelected) {
                                        NewSettingsDesign.AccentColor.copy(alpha = 0.14f)
                                    } else {
                                        NewSettingsDesign.resolvedSurfaceColor()
                                    },
                                )
                                .border(
                                    width = if (isVoiceSelected) 1.dp else 0.dp,
                                    color = if (isVoiceSelected) {
                                        NewSettingsDesign.AccentColor
                                    } else {
                                        NewSettingsDesign.resolvedSurfaceColor()
                                    },
                                    shape = RoundedCornerShape(NewSettingsDesign.ControlRowCornerRadius),
                                )
                                .clickable {
                                    selectedYandexVoice = voice
                                    AssistantConfig.setYandexTtsVoice(context, voice)
                                    DclLogRecorder.log("Assistant", "Config changed: yandexVoice=${voice.id}")
                                }
                                .padding(
                                    start = NewSettingsDesign.ControlRowPaddingHorizontal,
                                    end = 8.dp,
                                    top = 8.dp,
                                    bottom = 8.dp,
                                ),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(16.dp)
                                        .clip(CircleShape)
                                        .border(
                                            width = if (isVoiceSelected) 5.dp else 1.5.dp,
                                            color = if (isVoiceSelected) {
                                                NewSettingsDesign.AccentColor
                                            } else {
                                                NewSettingsDesign.TextMutedColor
                                            },
                                            shape = CircleShape,
                                        ),
                                )
                                Text(
                                    text = if (isRussian) voice.labelRu else voice.labelEn,
                                    color = if (isVoiceSelected) {
                                        NewSettingsDesign.TextPrimaryColor
                                    } else {
                                        NewSettingsDesign.TextSecondaryColor
                                    },
                                    fontSize = NewSettingsDesign.ControlLabelSize,
                                    fontWeight = if (isVoiceSelected) FontWeight.SemiBold else FontWeight.Normal,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }

                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (isVoiceActive) {
                                            NewSettingsDesign.DangerColor.copy(alpha = 0.2f)
                                        } else {
                                            NewSettingsDesign.AccentColor.copy(alpha = 0.18f)
                                        },
                                    )
                                    .clickable {
                                        AssistantTtsEngine.previewYandexVoice(context, voice)
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                when {
                                    isVoiceBusy -> {
                                        CircularProgressIndicator(
                                            color = NewSettingsDesign.AccentColor,
                                            strokeWidth = 2.dp,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                    isVoicePlaying -> {
                                        Box(
                                            modifier = Modifier
                                                .size(12.dp)
                                                .clip(RoundedCornerShape(2.dp))
                                                .background(NewSettingsDesign.DangerColor),
                                        )
                                    }
                                    else -> {
                                        Icon(
                                            imageVector = Icons.Filled.PlayArrow,
                                            contentDescription = stringResource(R.string.assistant_tts_play_cd),
                                            tint = NewSettingsDesign.AccentColor,
                                            modifier = Modifier.size(22.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        NewSettingsSectionCard(
            title = stringResource(R.string.assistant_cloud_keys_card_title),
            description = stringResource(R.string.assistant_cloud_keys_card_desc),
        ) {
            ApiKeyInputRow(
                label = stringResource(R.string.assistant_cloud_key_deepseek_label),
                placeholder = stringResource(R.string.assistant_cloud_key_deepseek_placeholder),
                value = manualDeepSeekKey,
                onValueChange = { next ->
                    manualDeepSeekKey = next
                    AssistantCloudKeys.setManualDeepSeekKey(context, next)
                },
                onPasteClick = {
                    val clip = clipboardManager.getText()?.text?.trim().orEmpty()
                    if (clip.isNotEmpty()) {
                        manualDeepSeekKey = clip
                        AssistantCloudKeys.setManualDeepSeekKey(context, clip)
                    }
                },
                isManualActive = cloudKeysStatus.hasManualDeepSeekKey,
                hasAnyKey = cloudKeysStatus.hasDeepSeekKey,
            )

            ApiKeyInputRow(
                label = stringResource(R.string.assistant_cloud_key_yandex_label),
                placeholder = stringResource(R.string.assistant_cloud_key_yandex_placeholder),
                value = manualYandexKey,
                onValueChange = { next ->
                    manualYandexKey = next
                    AssistantCloudKeys.setManualYandexKey(context, next)
                },
                onPasteClick = {
                    val clip = clipboardManager.getText()?.text?.trim().orEmpty()
                    if (clip.isNotEmpty()) {
                        manualYandexKey = clip
                        AssistantCloudKeys.setManualYandexKey(context, clip)
                    }
                },
                isManualActive = cloudKeysStatus.hasManualYandexKey,
                hasAnyKey = cloudKeysStatus.hasYandexKey,
            )
        }

        val cloudFallbackMessage = when {
            cloudKeysStatus.hasManualDeepSeekKey -> stringResource(R.string.assistant_cloud_fallback_desc_manual)
            cloudKeysStatus.isLoading -> stringResource(R.string.assistant_cloud_keys_status_loading)
            cloudKeysStatus.hasDeepSeekKey -> stringResource(R.string.assistant_cloud_fallback_desc_ready)
            !cloudKeysStatus.lastError.isNullOrBlank() -> stringResource(
                R.string.assistant_cloud_fallback_desc_error,
                cloudKeysStatus.lastError.orEmpty(),
            )
            else -> stringResource(R.string.assistant_cloud_fallback_desc)
        }
        NewSettingsInfoBanner(
            title = stringResource(R.string.assistant_cloud_fallback_title),
            message = cloudFallbackMessage,
        )
    }
}

@Composable
internal fun NewSettingsAssistantNotificationsSection(
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val ttsStoreState by AssistantTtsStore.state.collectAsStateWithLifecycle()

    var systemNotificationsEnabled by remember(context) {
        mutableStateOf(AssistantConfig.isSystemNotificationsEnabled(context))
    }
    var systemWarningsEnabled by remember(context) {
        mutableStateOf(AssistantConfig.isSystemWarningsNotifyEnabled(context))
    }
    var speedLimitNotifyEnabled by remember(context) {
        mutableStateOf(AssistantConfig.isSpeedLimitNotifyEnabled(context))
    }
    var speedLimitOnChangeEnabled by remember(context) {
        mutableStateOf(AssistantConfig.isSpeedLimitNotifyOnChangeEnabled(context))
    }
    var speedLimitOnExceedEnabled by remember(context) {
        mutableStateOf(AssistantConfig.isSpeedLimitNotifyOnExceedEnabled(context))
    }
    var speedLimitOffsetSliderKmh by remember(context) {
        mutableFloatStateOf(AssistantConfig.getSpeedLimitExceedOffsetKmh(context).toFloat())
    }
    var forgottenPhoneEnabled by remember(context) {
        mutableStateOf(AssistantConfig.isForgottenPhoneEnabled(context))
    }
    var tripEndSummaryEnabled by remember(context) {
        mutableStateOf(AssistantConfig.isTripEndSummaryEnabled(context))
    }
    var selectedTtsModel by remember(context) {
        mutableStateOf(AssistantConfig.getSelectedTtsModel(context))
    }
    var yandexTtsEnabled by remember(context) {
        mutableStateOf(AssistantConfig.isYandexTtsEnabled(context))
    }

    LaunchedEffect(context) {
        AssistantTtsStore.refresh(context)
        selectedTtsModel = AssistantConfig.getSelectedTtsModel(context)
        yandexTtsEnabled = AssistantConfig.isYandexTtsEnabled(context)
    }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                AssistantTtsStore.refresh(context)
                selectedTtsModel = AssistantConfig.getSelectedTtsModel(context)
                yandexTtsEnabled = AssistantConfig.isYandexTtsEnabled(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val ttsReady = ttsStoreState.statusOf(selectedTtsModel).isInstalled || yandexTtsEnabled

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(NewSettingsDesign.ContentSectionSpacing),
    ) {
        NewSettingsSectionCard {
            NewSettingsToggleRow(
                label = stringResource(R.string.assistant_notifications_global_title),
                description = stringResource(R.string.assistant_notifications_global_desc),
                active = systemNotificationsEnabled,
                onClick = {
                    val next = !systemNotificationsEnabled
                    systemNotificationsEnabled = next
                    AssistantConfig.setSystemNotificationsEnabled(context, next)
                    AssistantSystemAlertsCoordinator.syncWpcSubscription(context)
                    DclLogRecorder.log("Assistant", "Config changed: systemNotificationsEnabled=$next")
                },
            )

            if (!ttsReady) {
                NewSettingsHelperText(
                    text = stringResource(R.string.assistant_notifications_tts_missing_hint),
                    color = NewSettingsDesign.DangerColor,
                )
            }
        }

        AnimatedVisibility(visible = systemNotificationsEnabled) {
            NewSettingsSectionCard(
                title = stringResource(R.string.assistant_notifications_groups_title),
            ) {
                NewSettingsToggleRow(
                    label = stringResource(R.string.assistant_notifications_warnings_title),
                    description = stringResource(R.string.assistant_notifications_warnings_desc),
                    active = systemWarningsEnabled,
                    onClick = {
                        val next = !systemWarningsEnabled
                        systemWarningsEnabled = next
                        AssistantConfig.setSystemWarningsNotifyEnabled(context, next)
                        DclLogRecorder.log("Assistant", "Config changed: systemWarningsNotifyEnabled=$next")
                    },
                )

                NewSettingsToggleRow(
                    label = stringResource(R.string.assistant_notifications_speed_limit_title),
                    description = stringResource(R.string.assistant_notifications_speed_limit_desc),
                    active = speedLimitNotifyEnabled,
                    onClick = {
                        val next = !speedLimitNotifyEnabled
                        speedLimitNotifyEnabled = next
                        AssistantConfig.setSpeedLimitNotifyEnabled(context, next)
                        DclLogRecorder.log("Assistant", "Config changed: speedLimitNotifyEnabled=$next")
                    },
                )

                AnimatedVisibility(visible = speedLimitNotifyEnabled) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(NewSettingsDesign.ControlRowCornerRadius))
                            .background(NewSettingsDesign.resolvedSurfaceColor())
                            .padding(
                                horizontal = NewSettingsDesign.ControlRowPaddingHorizontal,
                                vertical = NewSettingsDesign.ControlRowPaddingVertical,
                            ),
                        verticalArrangement = Arrangement.spacedBy(NewSettingsDesign.CardRowListSpacing),
                    ) {
                        NewSettingsToggleRow(
                            label = stringResource(R.string.assistant_notifications_speed_limit_on_change_title),
                            description = stringResource(R.string.assistant_notifications_speed_limit_on_change_desc),
                            active = speedLimitOnChangeEnabled,
                            onClick = {
                                val next = !speedLimitOnChangeEnabled
                                speedLimitOnChangeEnabled = next
                                AssistantConfig.setSpeedLimitNotifyOnChangeEnabled(context, next)
                                DclLogRecorder.log("Assistant", "Config changed: speedLimitNotifyOnChange=$next")
                            },
                        )

                        NewSettingsToggleRow(
                            label = stringResource(R.string.assistant_notifications_speed_limit_on_exceed_title),
                            description = stringResource(R.string.assistant_notifications_speed_limit_on_exceed_desc),
                            active = speedLimitOnExceedEnabled,
                            onClick = {
                                val next = !speedLimitOnExceedEnabled
                                speedLimitOnExceedEnabled = next
                                AssistantConfig.setSpeedLimitNotifyOnExceedEnabled(context, next)
                                DclLogRecorder.log("Assistant", "Config changed: speedLimitNotifyOnExceed=$next")
                            },
                        )

                        val snappedOffset = AssistantConfig.normalizeSpeedLimitExceedOffsetKmh(
                            speedLimitOffsetSliderKmh.roundToInt(),
                        )
                        NewSettingsSliderRow(
                            label = stringResource(R.string.assistant_notifications_speed_limit_offset_title),
                            value = speedLimitOffsetSliderKmh,
                            valueText = "+${stringResource(R.string.launcher_cruise_preset_value, snappedOffset)}",
                            valueRange = AssistantConfig.MIN_SPEED_LIMIT_EXCEED_OFFSET_KMH.toFloat()..
                                AssistantConfig.MAX_SPEED_LIMIT_EXCEED_OFFSET_KMH.toFloat(),
                            steps = AssistantConfig.MAX_SPEED_LIMIT_EXCEED_OFFSET_KMH -
                                AssistantConfig.MIN_SPEED_LIMIT_EXCEED_OFFSET_KMH - 1,
                            description = stringResource(R.string.assistant_notifications_speed_limit_offset_desc),
                            onValueChange = { next ->
                                val normalized = AssistantConfig.normalizeSpeedLimitExceedOffsetKmh(
                                    next.roundToInt(),
                                )
                                speedLimitOffsetSliderKmh = normalized.toFloat()
                                AssistantConfig.setSpeedLimitExceedOffsetKmh(context, normalized)
                            },
                            onValueChangeFinished = {
                                val normalized = AssistantConfig.normalizeSpeedLimitExceedOffsetKmh(
                                    speedLimitOffsetSliderKmh.roundToInt(),
                                )
                                AssistantConfig.setSpeedLimitExceedOffsetKmh(context, normalized)
                                DclLogRecorder.log(
                                    "Assistant",
                                    "Config changed: speedLimitExceedOffsetKmh=$normalized",
                                )
                            },
                        )
                    }
                }

                NewSettingsToggleRow(
                    label = stringResource(R.string.assistant_notifications_forgotten_phone_title),
                    description = stringResource(R.string.assistant_notifications_forgotten_phone_desc),
                    active = forgottenPhoneEnabled,
                    onClick = {
                        val next = !forgottenPhoneEnabled
                        forgottenPhoneEnabled = next
                        AssistantConfig.setForgottenPhoneEnabled(context, next)
                        AssistantSystemAlertsCoordinator.syncWpcSubscription(context)
                        DclLogRecorder.log("Assistant", "Config changed: forgottenPhoneEnabled=$next")
                    },
                )

                NewSettingsToggleRow(
                    label = stringResource(R.string.assistant_notifications_trip_end_title),
                    description = stringResource(R.string.assistant_notifications_trip_end_desc),
                    active = tripEndSummaryEnabled,
                    onClick = {
                        val next = !tripEndSummaryEnabled
                        tripEndSummaryEnabled = next
                        AssistantConfig.setTripEndSummaryEnabled(context, next)
                        DclLogRecorder.log("Assistant", "Config changed: tripEndSummaryEnabled=$next")
                    },
                )
            }
        }
    }
}

@Composable
private fun ExpandableStatusHeader(
    title: String,
    description: String?,
    statusText: String,
    statusColor: androidx.compose.ui.graphics.Color,
    expanded: Boolean,
    useSurfaceContainer: Boolean = false,
    onClick: () -> Unit,
) {
    val containerModifier = if (useSurfaceContainer) {
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(NewSettingsDesign.ControlRowCornerRadius))
            .background(NewSettingsDesign.resolvedSurfaceColor())
            .clickable(onClick = onClick)
            .padding(
                horizontal = NewSettingsDesign.ControlRowPaddingHorizontal,
                vertical = NewSettingsDesign.ControlRowPaddingVertical,
            )
    } else {
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(NewSettingsDesign.ControlRowCornerRadius))
            .clickable(onClick = onClick)
            .padding(vertical = 2.dp)
    }
    Row(
        modifier = containerModifier,
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = NewSettingsDesign.ControlLabelEndPadding),
            verticalArrangement = Arrangement.spacedBy(NewSettingsDesign.SubcategoryDescriptionTopPadding),
        ) {
            Text(
                text = title,
                color = NewSettingsDesign.TextPrimaryColor,
                fontSize = if (useSurfaceContainer) {
                    NewSettingsDesign.ControlLabelSize
                } else {
                    NewSettingsDesign.SubsectionTitleSize
                },
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!description.isNullOrBlank()) {
                Text(
                    text = description,
                    color = NewSettingsDesign.TextMutedColor,
                    fontSize = NewSettingsDesign.HelperTextSize,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(NewSettingsDesign.FavoriteStarLabelSpacing),
        ) {
            Text(
                text = statusText,
                color = statusColor,
                fontSize = NewSettingsDesign.HelperTextSize,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
            )
            Icon(
                imageVector = if (expanded) {
                    Icons.Filled.KeyboardArrowUp
                } else {
                    Icons.Filled.KeyboardArrowDown
                },
                contentDescription = null,
                tint = NewSettingsDesign.TextMutedColor,
            )
        }
    }
}

@Composable
private fun ApiKeyInputRow(
    label: String,
    placeholder: String,
    value: String,
    onValueChange: (String) -> Unit,
    onPasteClick: () -> Unit,
    isManualActive: Boolean,
    hasAnyKey: Boolean,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        NewSettingsGroupTitle(title = label)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(NewSettingsDesign.OptionGroupSpacing),
        ) {
            Box(
                modifier = Modifier
                    .height(52.dp)
                    .clip(RoundedCornerShape(NewSettingsDesign.ActionButtonCornerRadius))
                    .background(NewSettingsDesign.resolvedSurfaceColor())
                    .border(
                        width = 1.dp,
                        color = NewSettingsDesign.BorderColor.copy(alpha = 0.6f),
                        shape = RoundedCornerShape(NewSettingsDesign.ActionButtonCornerRadius),
                    )
                    .clickable(onClick = onPasteClick)
                    .padding(horizontal = NewSettingsDesign.ActionButtonPaddingHorizontal),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(R.string.assistant_cloud_key_paste),
                    color = NewSettingsDesign.TextPrimaryColor,
                    fontSize = NewSettingsDesign.ControlLabelSize,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
            }
            OutlinedTextField(
                value = value,
                onValueChange = onValueChange,
                placeholder = { Text(placeholder) },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                trailingIcon = if (value.isNotEmpty()) {
                    {
                        IconButton(onClick = { onValueChange("") }) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = stringResource(R.string.assistant_cloud_key_clear_cd),
                                tint = NewSettingsDesign.TextMutedColor,
                            )
                        }
                    }
                } else {
                    null
                },
                colors = assistantTextFieldColors(),
                modifier = Modifier.weight(1f),
            )
        }
        val sourceText = when {
            isManualActive -> stringResource(R.string.assistant_cloud_key_source_manual)
            hasAnyKey -> stringResource(R.string.assistant_cloud_key_source_cloud)
            else -> stringResource(R.string.assistant_cloud_key_source_none)
        }
        NewSettingsHelperText(
            text = sourceText,
            color = if (isManualActive || hasAnyKey) {
                NewSettingsDesign.SuccessColor
            } else {
                NewSettingsDesign.TextMutedColor
            },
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

@Composable
internal fun NewSettingsAssistantTrainingSection(
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val assistantState by AssistantOrchestrator.state.collectAsStateWithLifecycle()
    val commands by AssistantLearnedCommandStore.commands.collectAsStateWithLifecycle()
    val isRussian = remember {
        Locale.getDefault().language.equals("ru", ignoreCase = true)
    }

    var expandedCommandId by remember { mutableStateOf<String?>(null) }
    var editingCommand by remember { mutableStateOf<LearnedCommand?>(null) }

    LaunchedEffect(context) {
        AssistantLearnedCommandStore.ensureLoaded(context)
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(NewSettingsDesign.ContentSectionSpacing),
    ) {
        NewSettingsSectionCard(
            title = stringResource(R.string.assistant_training_header_title),
            description = stringResource(R.string.assistant_training_tab_desc),
        ) {
            NewSettingsActionButton(
                label = if (assistantState.isTraining) {
                    stringResource(R.string.assistant_training_stop_button)
                } else {
                    stringResource(R.string.assistant_training_start_button)
                },
                onClick = {
                    if (assistantState.isTraining) {
                        AssistantOrchestrator.cancelTraining()
                    } else {
                        AssistantOrchestrator.startTrainingMode(
                            context = context,
                            mode = AssistantTrainingMode.NEW,
                        )
                    }
                },
                style = if (assistantState.isTraining) {
                    NewSettingsButtonStyle.Danger
                } else {
                    NewSettingsButtonStyle.Primary
                },
                modifier = Modifier.fillMaxWidth(),
            )
            if (assistantState.isTraining && assistantState.statusText.isNotBlank()) {
                NewSettingsHelperText(
                    text = assistantState.statusText,
                    color = NewSettingsDesign.AccentColor,
                )
            }
        }

        if (commands.isEmpty()) {
            NewSettingsInfoBanner(
                title = stringResource(R.string.assistant_training_empty_title),
                message = stringResource(R.string.assistant_training_empty_desc),
            )
        } else {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                commands.forEach { cmd ->
                    val hasMultiple = cmd.actions.size > 1
                    val isExpanded = hasMultiple && expandedCommandId == cmd.id
                    LearnedCommandCard(
                        command = cmd,
                        isRussian = isRussian,
                        expanded = isExpanded,
                        onToggleExpand = {
                            if (hasMultiple) {
                                expandedCommandId = if (isExpanded) null else cmd.id
                            }
                        },
                        onPlay = { AssistantOrchestrator.runLearnedCommand(context, cmd) },
                        onEdit = { editingCommand = cmd },
                        onDeleteCommand = {
                            if (expandedCommandId == cmd.id) expandedCommandId = null
                            AssistantLearnedCommandStore.delete(context, cmd.id)
                        },
                        onDeleteAction = { actionIndex ->
                            AssistantLearnedCommandStore.deleteAction(context, cmd.id, actionIndex)
                        },
                    )
                }
            }
        }
    }

    val targetForEdit = editingCommand
    if (targetForEdit != null) {
        LauncherDarkAlertDialog(
            onDismissRequest = { editingCommand = null },
            title = {
                Text(
                    text = stringResource(R.string.assistant_training_edit_dialog_title),
                    color = NewSettingsDesign.TextPrimaryColor,
                    fontWeight = FontWeight.SemiBold,
                )
            },
            text = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = stringResource(
                            R.string.assistant_training_edit_dialog_message,
                            targetForEdit.phrase,
                        ),
                        color = NewSettingsDesign.TextSecondaryColor,
                    )
                    NewSettingsActionButton(
                        label = stringResource(R.string.assistant_training_edit_phrase_only),
                        onClick = {
                            val cmd = targetForEdit
                            editingCommand = null
                            AssistantOrchestrator.startTrainingMode(
                                context = context,
                                mode = AssistantTrainingMode.EDIT_PHRASE,
                                editCommandId = cmd.id,
                                existingPhrase = cmd.phrase,
                                existingActions = cmd.actions,
                            )
                        },
                        style = NewSettingsButtonStyle.Secondary,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    NewSettingsActionButton(
                        label = stringResource(R.string.assistant_training_edit_actions_only),
                        onClick = {
                            val cmd = targetForEdit
                            editingCommand = null
                            AssistantOrchestrator.startTrainingMode(
                                context = context,
                                mode = AssistantTrainingMode.EDIT_ACTIONS,
                                editCommandId = cmd.id,
                                existingPhrase = cmd.phrase,
                                existingActions = cmd.actions,
                            )
                        },
                        style = NewSettingsButtonStyle.Secondary,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    NewSettingsActionButton(
                        label = stringResource(R.string.assistant_training_edit_both),
                        onClick = {
                            val cmd = targetForEdit
                            editingCommand = null
                            AssistantOrchestrator.startTrainingMode(
                                context = context,
                                mode = AssistantTrainingMode.EDIT_BOTH,
                                editCommandId = cmd.id,
                                existingPhrase = cmd.phrase,
                                existingActions = cmd.actions,
                            )
                        },
                        style = NewSettingsButtonStyle.Primary,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {},
            dismissButton = {
                NewSettingsActionButton(
                    label = stringResource(R.string.assistant_training_cancel),
                    onClick = { editingCommand = null },
                    style = NewSettingsButtonStyle.Secondary,
                )
            },
        )
    }
}

@Composable
private fun LearnedCommandCard(
    command: LearnedCommand,
    isRussian: Boolean,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    onPlay: () -> Unit,
    onEdit: () -> Unit,
    onDeleteCommand: () -> Unit,
    onDeleteAction: (Int) -> Unit,
) {
    val context = LocalContext.current
    val hasMultiple = command.actions.size > 1
    val summary = remember(command.actions, isRussian) {
        AssistantLearnedActionFormatter.formatSummary(context, command.actions, isRussian)
    }
    val cardShape = RoundedCornerShape(NewSettingsDesign.CardCornerRadius)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(cardShape)
            .background(NewSettingsDesign.CardColor)
            .border(
                width = 1.dp,
                color = NewSettingsDesign.BorderColor.copy(alpha = 0.55f),
                shape = cardShape,
            ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(enabled = hasMultiple, onClick = onToggleExpand)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(NewSettingsDesign.AccentColor.copy(alpha = 0.16f))
                    .border(1.dp, NewSettingsDesign.AccentColor.copy(alpha = 0.55f), CircleShape)
                    .clickable(onClick = onPlay),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Filled.PlayArrow,
                    contentDescription = stringResource(R.string.assistant_training_play_cd),
                    tint = NewSettingsDesign.AccentColor,
                    modifier = Modifier.size(22.dp),
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = "«${command.phrase}»",
                    color = NewSettingsDesign.TextPrimaryColor,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.weight(1.1f, fill = false),
            ) {
                Text(
                    text = summary,
                    color = NewSettingsDesign.TextSecondaryColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (hasMultiple) {
                    Icon(
                        imageVector = if (expanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                        contentDescription = null,
                        tint = NewSettingsDesign.TextSecondaryColor,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(NewSettingsDesign.BorderColor.copy(alpha = 0.25f))
                    .clickable(onClick = onEdit),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Filled.Edit,
                    contentDescription = stringResource(R.string.assistant_training_edit_cd),
                    tint = NewSettingsDesign.TextPrimaryColor,
                    modifier = Modifier.size(18.dp),
                )
            }

            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(NewSettingsDesign.DangerColor.copy(alpha = 0.14f))
                    .clickable(onClick = onDeleteCommand),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Filled.Delete,
                    contentDescription = stringResource(R.string.assistant_training_delete_cd),
                    tint = NewSettingsDesign.DangerColor,
                    modifier = Modifier.size(18.dp),
                )
            }
        }

        AnimatedVisibility(visible = expanded) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 66.dp, end = 14.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                HorizontalDivider(color = NewSettingsDesign.BorderColor.copy(alpha = 0.35f))
                command.actions.forEachIndexed { index, action ->
                    val label = AssistantLearnedActionFormatter.format(context, action, isRussian)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(NewSettingsDesign.BorderColor.copy(alpha = 0.14f))
                            .padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "${index + 1}. $label",
                            color = NewSettingsDesign.TextPrimaryColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .clickable { onDeleteAction(index) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = stringResource(R.string.assistant_training_delete_action_cd),
                                tint = NewSettingsDesign.DangerColor,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}
