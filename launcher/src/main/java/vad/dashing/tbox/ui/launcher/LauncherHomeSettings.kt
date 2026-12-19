package vad.dashing.tbox.ui.launcher

import kotlinx.coroutines.delay
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import vad.dashing.tbox.ui.clickableWithSound
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import vad.dashing.tbox.valueToString
import kotlin.math.roundToInt
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import vad.dashing.tbox.R

@Composable
internal fun LauncherHomeSettingsContent() {
    AvmCameraActionSelector()
    AdasCompassWidgetToggle()
    AdasCompassTextScaleSlider()
    NavSpeedWidgetToggle()
    ClassicSpeedLimitWidgetToggle()
    SpeedLimitWarningSoundToggle()
    SpeedLimitWarningSoundOffsetSlider()
    SpeedLimitWarningSoundChannelSelector()
    NavTrafficLightWidgetToggle()
    NavTrafficLightScaleSlider()
    AdasDistanceTextSizeSlider()
    NavButtonsToggle()
    ClimateControlsToggle()
    ClimateCardBgToggle()
    ResetBottomSlotsButton()
    TopBarLeftIndicatorsToggle()
    LauncherSystemControlsContent()
}

@Composable
internal fun LauncherSystemControlsContent() {
    val context = LocalContext.current
    val systemSettings = rememberLauncherSystemSettings(context)

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(R.string.launcher_vs_volume),
                color = LauncherColors.TextPrimary,
                fontSize = 14.sp,
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "−",
                    color = LauncherColors.AccentCyan,
                    fontSize = 20.sp,
                    modifier = Modifier.clickable { systemSettings.adjustMediaVolume(-1) },
                )
                Text(
                    "${systemSettings.mediaVolume}/${systemSettings.mediaVolumeMax}",
                    color = LauncherColors.TextSecondary,
                    fontSize = 14.sp,
                )
                Text(
                    "+",
                    color = LauncherColors.AccentCyan,
                    fontSize = 20.sp,
                    modifier = Modifier.clickable { systemSettings.adjustMediaVolume(1) },
                )
            }
        }
        Text(
            stringResource(R.string.launcher_vs_brightness),
            color = LauncherColors.TextPrimary,
            fontSize = 14.sp,
        )
        if (systemSettings.brightnessWritable) {
            Slider(
                value = systemSettings.brightnessNorm,
                onValueChange = { systemSettings.applyBrightnessNorm(it) },
                modifier = Modifier.fillMaxWidth(),
                colors = SliderDefaults.colors(
                    thumbColor = LauncherColors.AccentCyan,
                    activeTrackColor = LauncherColors.AccentCyan,
                ),
            )
        } else {
            Text(
                stringResource(R.string.launcher_vs_brightness_locked),
                color = LauncherColors.TextMuted,
                fontSize = 12.sp,
            )
        }
    }
}

@Composable
private fun TopBarLeftIndicatorsToggle() {
    val context = LocalContext.current
    val revision by LauncherAppConfigStore.topBarLeftIndicatorsRevisionFlow.collectAsStateWithLifecycle()
    var visible by remember(context, revision) {
        mutableStateOf(LauncherAppConfigStore.topBarLeftIndicatorsVisible(context))
    }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.launcher_top_bar_left_indicators_title),
                color = LauncherColors.TextPrimary,
                fontSize = 16.sp,
            )
            Switch(
                checked = visible,
                onCheckedChange = { enabled ->
                    visible = enabled
                    LauncherAppConfigStore.setTopBarLeftIndicatorsVisible(context, enabled)
                },
                colors = launcherSwitchColors(),
            )
        }
        Text(
            text = stringResource(R.string.launcher_top_bar_left_indicators_desc),
            color = LauncherColors.TextMuted,
            fontSize = 12.sp,
        )
    }
}

@Composable
internal fun LauncherSettingsOptionButton(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(
                if (selected) LauncherColors.AccentCyan.copy(alpha = 0.22f)
                else LauncherColors.CardDarkElevated,
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = if (selected) LauncherColors.AccentCyan else LauncherColors.TextPrimary,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
        )
    }
}

@Composable
internal fun virtualDisplayDpiScaleWord(dpi: Int): String =
    when (resolveVirtualDisplayDpiScaleLabel(dpi)) {
        VirtualDisplayDpiScaleLabel.SMALL -> stringResource(R.string.launcher_vd_ui_scale_small)
        VirtualDisplayDpiScaleLabel.MEDIUM -> stringResource(R.string.launcher_vd_ui_scale_medium)
        VirtualDisplayDpiScaleLabel.LARGE -> stringResource(R.string.launcher_vd_ui_scale_large)
        VirtualDisplayDpiScaleLabel.EXTRA_LARGE -> stringResource(R.string.launcher_vd_ui_scale_extra_large)
    }

@Composable
private fun AvmCameraActionSelector() {
    val context = LocalContext.current
    val revision by LauncherAppConfigStore.avmCameraActionRevisionFlow
        .collectAsStateWithLifecycle()
    val action = remember(context, revision) {
        LauncherAppConfigStore.avmCameraAction(context)
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = stringResource(R.string.launcher_vs_avm_action_title),
            color = LauncherColors.TextPrimary,
            fontSize = 16.sp,
        )
        Text(
            text = stringResource(R.string.launcher_vs_avm_action_desc),
            color = LauncherColors.TextMuted,
            fontSize = 12.sp,
        )
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            LauncherSettingsOptionButton(
                text = stringResource(R.string.launcher_vs_avm_action_do_nothing),
                selected = action == AVM_CAMERA_ACTION_DO_NOTHING,
                onClick = {
                    LauncherAppConfigStore.setAvmCameraAction(
                        context,
                        AVM_CAMERA_ACTION_DO_NOTHING,
                    )
                },
                modifier = Modifier.fillMaxWidth(),
            )
            LauncherSettingsOptionButton(
                text = stringResource(R.string.launcher_vs_avm_action_close),
                selected = action == AVM_CAMERA_ACTION_CLOSE_APPS,
                onClick = {
                    LauncherAppConfigStore.setAvmCameraAction(
                        context,
                        AVM_CAMERA_ACTION_CLOSE_APPS,
                    )
                },
                modifier = Modifier.fillMaxWidth(),
            )
            LauncherSettingsOptionButton(
                text = stringResource(R.string.launcher_vs_avm_action_minimize),
                selected = action == AVM_CAMERA_ACTION_MINIMIZE_APPS,
                onClick = {
                    LauncherAppConfigStore.setAvmCameraAction(
                        context,
                        AVM_CAMERA_ACTION_MINIMIZE_APPS,
                    )
                },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun ClimateControlsToggle() {
    val context = LocalContext.current
    val climateRevision by LauncherAppConfigStore.climateControlsRevisionFlow.collectAsStateWithLifecycle()
    var climateVisible by remember(context, climateRevision) {
        mutableStateOf(LauncherAppConfigStore.climateControlsVisible(context))
    }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.launcher_climate_visible_title),
                color = LauncherColors.TextPrimary,
                fontSize = 16.sp,
            )
            Switch(
                checked = climateVisible,
                onCheckedChange = { enabled ->
                    climateVisible = enabled
                    LauncherAppConfigStore.setClimateControlsVisible(context, enabled)
                },
                colors = launcherSwitchColors(),
            )
        }
        Text(
            text = stringResource(R.string.launcher_climate_visible_desc),
            color = LauncherColors.TextMuted,
            fontSize = 12.sp,
        )
    }
}

@Composable
private fun NavButtonsToggle() {
    val context = LocalContext.current
    val navButtonsRevision by LauncherAppConfigStore.navButtonsRevisionFlow.collectAsStateWithLifecycle()
    var navButtonsVisible by remember(context, navButtonsRevision) {
        mutableStateOf(LauncherAppConfigStore.navButtonsVisible(context))
    }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.launcher_nav_buttons_title),
                color = LauncherColors.TextPrimary,
                fontSize = 16.sp,
            )
            Switch(
                checked = navButtonsVisible,
                onCheckedChange = { enabled ->
                    navButtonsVisible = enabled
                    LauncherAppConfigStore.setNavButtonsVisible(context, enabled)
                },
                colors = launcherSwitchColors(),
            )
        }
        Text(
            text = stringResource(R.string.launcher_nav_buttons_desc),
            color = LauncherColors.TextMuted,
            fontSize = 12.sp,
        )
    }
}

@Composable
private fun ClimateCardBgToggle() {
    val context = LocalContext.current
    val climateCardBgRevision by LauncherAppConfigStore.climateCardBgRevisionFlow.collectAsStateWithLifecycle()
    var climateCardBgVisible by remember(context, climateCardBgRevision) {
        mutableStateOf(LauncherAppConfigStore.climateCardBgVisible(context))
    }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.launcher_climate_card_bg_title),
                color = LauncherColors.TextPrimary,
                fontSize = 16.sp,
            )
            Switch(
                checked = climateCardBgVisible,
                onCheckedChange = { enabled ->
                    climateCardBgVisible = enabled
                    LauncherAppConfigStore.setClimateCardBgVisible(context, enabled)
                },
                colors = launcherSwitchColors(),
            )
        }
        Text(
            text = stringResource(R.string.launcher_climate_card_bg_desc),
            color = LauncherColors.TextMuted,
            fontSize = 12.sp,
        )
    }
}

@Composable
private fun ResetBottomSlotsButton() {
    val context = LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = stringResource(R.string.launcher_reset_bottom_slots_title),
            color = LauncherColors.TextPrimary,
            fontSize = 16.sp,
        )
        Text(
            text = stringResource(R.string.launcher_reset_bottom_slots_desc),
            color = LauncherColors.TextMuted,
            fontSize = 12.sp,
        )
        TextButton(
            onClick = {
                LauncherAppConfigStore.resetBottomSlotsToDefault(context)
            },
        ) {
            Text(
                text = stringResource(R.string.launcher_reset_bottom_slots_button),
                color = LauncherColors.AccentCyan,
            )
        }
    }
}

@Composable
private fun AdasDistanceTextSizeSlider() {
    val context = LocalContext.current
    val revision by LauncherAppConfigStore.adasDistanceTextSizeRevisionFlow.collectAsStateWithLifecycle()
    var sizeSp by remember(context, revision) {
        mutableFloatStateOf(LauncherAppConfigStore.adasDistanceTextSize(context).toFloat())
    }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.launcher_adas_distance_text_size_title),
                color = LauncherColors.TextPrimary,
                fontSize = 16.sp,
            )
            Text(
                text = "${sizeSp.roundToInt()} sp",
                color = LauncherColors.TextSecondary,
                fontSize = 16.sp,
            )
        }
        Text(
            text = stringResource(R.string.launcher_adas_distance_text_size_desc),
            color = LauncherColors.TextMuted,
            fontSize = 12.sp,
        )
        Slider(
            value = sizeSp,
            onValueChange = { next ->
                sizeSp = next
                LauncherAppConfigStore.setAdasDistanceTextSize(context, next.roundToInt())
            },
            valueRange = ADAS_DISTANCE_TEXT_SIZE_MIN.toFloat()..ADAS_DISTANCE_TEXT_SIZE_MAX.toFloat(),
            colors = SliderDefaults.colors(
                thumbColor = LauncherColors.AccentCyan,
                activeTrackColor = LauncherColors.AccentCyan,
                inactiveTrackColor = LauncherColors.TextMuted,
            ),
        )
    }
}

@Composable
private fun AdasIconScaleSlider() {
    val context = LocalContext.current
    val revision by LauncherAppConfigStore.adasIconScaleRevisionFlow.collectAsStateWithLifecycle()
    var scalePercent by remember(context, revision) {
        mutableFloatStateOf(LauncherAppConfigStore.adasIconScale(context).toFloat())
    }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.launcher_adas_icon_scale_title),
                color = LauncherColors.TextPrimary,
                fontSize = 16.sp,
            )
            Text(
                text = "${scalePercent.roundToInt()}%",
                color = LauncherColors.TextSecondary,
                fontSize = 16.sp,
            )
        }
        Text(
            text = stringResource(R.string.launcher_adas_icon_scale_desc),
            color = LauncherColors.TextMuted,
            fontSize = 12.sp,
        )
        Slider(
            value = scalePercent,
            onValueChange = { next ->
                val snapped = ((next / 10f).roundToInt() * 10f).coerceIn(
                    ADAS_ICON_SCALE_MIN.toFloat(),
                    ADAS_ICON_SCALE_MAX.toFloat()
                )
                scalePercent = snapped
                LauncherAppConfigStore.setAdasIconScale(context, snapped.roundToInt())
            },
            valueRange = ADAS_ICON_SCALE_MIN.toFloat()..ADAS_ICON_SCALE_MAX.toFloat(),
            steps = ((ADAS_ICON_SCALE_MAX - ADAS_ICON_SCALE_MIN) / 10) - 1,
            colors = SliderDefaults.colors(
                thumbColor = LauncherColors.AccentCyan,
                activeTrackColor = LauncherColors.AccentCyan,
                inactiveTrackColor = LauncherColors.TextMuted,
            ),
        )
    }
}



@Composable
private fun AdasCompassWidgetToggle() {
    val context = LocalContext.current
    val revision by LauncherAppConfigStore.adasCompassWidgetRevisionFlow
        .collectAsStateWithLifecycle()
    val enabled = remember(context, revision) {
        LauncherAppConfigStore.adasCompassWidgetEnabled(context)
    }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        LauncherSettingsToggleRow(
            label = stringResource(R.string.launcher_vs_compass_widget),
            active = enabled,
            onClick = {
                LauncherAppConfigStore.setAdasCompassWidgetEnabled(context, !enabled)
            },
        )
        Text(
            text = stringResource(R.string.launcher_adas_compass_widget_desc),
            color = LauncherColors.TextMuted,
            fontSize = 12.sp,
        )
    }
}

@Composable
private fun AdasCompassTextScaleSlider() {
    val context = LocalContext.current
    val widgetRevision by LauncherAppConfigStore.adasCompassWidgetRevisionFlow
        .collectAsStateWithLifecycle()
    val widgetEnabled = remember(context, widgetRevision) {
        LauncherAppConfigStore.adasCompassWidgetEnabled(context)
    }
    if (!widgetEnabled) return

    val scaleRevision by LauncherAppConfigStore.adasCompassTextScaleRevisionFlow
        .collectAsStateWithLifecycle()
    var scalePercent by remember(context, scaleRevision) {
        mutableFloatStateOf(
            LauncherAppConfigStore.adasCompassTextScalePercent(context).toFloat(),
        )
    }
    val displayPercent = scalePercent.roundToInt()
    val valueText = if (displayPercent > 0) "+$displayPercent%" else "$displayPercent%"
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.launcher_adas_compass_text_scale_title),
                color = LauncherColors.TextPrimary,
                fontSize = 16.sp,
            )
            Text(
                text = valueText,
                color = LauncherColors.TextSecondary,
                fontSize = 16.sp,
            )
        }
        Text(
            text = stringResource(R.string.launcher_adas_compass_text_scale_desc),
            color = LauncherColors.TextMuted,
            fontSize = 12.sp,
        )
        Slider(
            value = scalePercent,
            onValueChange = { next ->
                val snapped = LauncherAppConfigStore.snapAdasCompassTextScalePercent(
                    next.roundToInt(),
                )
                scalePercent = snapped.toFloat()
                LauncherAppConfigStore.setAdasCompassTextScalePercent(context, snapped)
            },
            valueRange = ADAS_COMPASS_TEXT_SCALE_MIN_PERCENT.toFloat()..
                ADAS_COMPASS_TEXT_SCALE_MAX_PERCENT.toFloat(),
            steps = (ADAS_COMPASS_TEXT_SCALE_MAX_PERCENT - ADAS_COMPASS_TEXT_SCALE_MIN_PERCENT) /
                ADAS_COMPASS_TEXT_SCALE_STEP_PERCENT - 1,
            colors = SliderDefaults.colors(
                thumbColor = LauncherColors.AccentCyan,
                activeTrackColor = LauncherColors.AccentCyan,
                inactiveTrackColor = LauncherColors.TextMuted,
            ),
        )
    }
}



@Composable
private fun NavSpeedWidgetToggle() {
    val context = LocalContext.current
    val revision by LauncherAppConfigStore.navSpeedRevisionFlow.collectAsStateWithLifecycle()
    val visible = remember(context, revision) { LauncherAppConfigStore.navSpeedVisible(context) }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        LauncherSettingsToggleRow(
            label = stringResource(R.string.launcher_nav_speed_title),
            active = visible,
            onClick = { LauncherAppConfigStore.setNavSpeedVisible(context, !visible) },
        )
        Text(
            text = stringResource(R.string.launcher_nav_speed_desc),
            color = LauncherColors.TextMuted,
            fontSize = 12.sp,
        )
    }
}

@Composable
private fun ClassicSpeedLimitWidgetToggle() {
    val context = LocalContext.current
    val revision by LauncherAppConfigStore.classicSpeedLimitRevisionFlow.collectAsStateWithLifecycle()
    val enabled = remember(context, revision) {
        LauncherAppConfigStore.classicSpeedLimitVisible(context)
    }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        LauncherSettingsToggleRow(
            label = stringResource(R.string.launcher_classic_speed_limit_title),
            active = enabled,
            onClick = {
                LauncherAppConfigStore.setClassicSpeedLimitVisible(context, !enabled)
            },
        )
        Text(
            text = stringResource(R.string.launcher_classic_speed_limit_desc),
            color = LauncherColors.TextMuted,
            fontSize = 12.sp,
        )
    }
}

@Composable
private fun SpeedLimitWarningSoundToggle() {
    val context = LocalContext.current
    val revision by LauncherAppConfigStore.speedLimitWarningSoundRevisionFlow.collectAsStateWithLifecycle()
    val enabled = remember(context, revision) {
        LauncherAppConfigStore.speedLimitWarningSoundEnabled(context)
    }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        LauncherSettingsToggleRow(
            label = stringResource(R.string.launcher_speed_limit_warning_sound_title),
            active = enabled,
            onClick = {
                val next = !enabled
                LauncherAppConfigStore.setSpeedLimitWarningSoundEnabled(context, next)
                if (!next) {
                    SpeedWarningAudioPlayer.stop()
                }
            },
        )
        Text(
            text = stringResource(R.string.launcher_speed_limit_warning_sound_desc),
            color = LauncherColors.TextMuted,
            fontSize = 12.sp,
        )
    }
}

@Composable
private fun SpeedLimitWarningSoundOffsetSlider() {
    val context = LocalContext.current
    val enabledRevision by LauncherAppConfigStore.speedLimitWarningSoundRevisionFlow
        .collectAsStateWithLifecycle()
    val warningSoundEnabled = remember(context, enabledRevision) {
        LauncherAppConfigStore.speedLimitWarningSoundEnabled(context)
    }
    if (!warningSoundEnabled) return

    val revision by LauncherAppConfigStore.speedLimitWarningSoundOffsetRevisionFlow
        .collectAsStateWithLifecycle()
    var offsetKm by remember(context, revision) {
        mutableFloatStateOf(
            LauncherAppConfigStore.speedLimitWarningSoundOffset(context).toFloat(),
        )
    }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.launcher_speed_limit_warning_sound_offset_title),
                color = LauncherColors.TextPrimary,
                fontSize = 16.sp,
            )
            Text(
                text = "+${stringResource(R.string.launcher_cruise_preset_value, offsetKm.roundToInt())}",
                color = LauncherColors.TextSecondary,
                fontSize = 16.sp,
            )
        }
        Text(
            text = stringResource(R.string.launcher_speed_limit_warning_sound_offset_desc),
            color = LauncherColors.TextMuted,
            fontSize = 12.sp,
        )
        Slider(
            value = offsetKm,
            onValueChange = { next ->
                val snapped = LauncherAppConfigStore.clampSpeedLimitWarningSoundOffset(
                    next.roundToInt(),
                )
                offsetKm = snapped.toFloat()
                LauncherAppConfigStore.setSpeedLimitWarningSoundOffset(context, snapped)
            },
            valueRange = SPEED_LIMIT_WARNING_SOUND_OFFSET_MIN.toFloat()..
                SPEED_LIMIT_WARNING_SOUND_OFFSET_MAX.toFloat(),
            steps = SPEED_LIMIT_WARNING_SOUND_OFFSET_MAX - SPEED_LIMIT_WARNING_SOUND_OFFSET_MIN - 1,
            colors = SliderDefaults.colors(
                thumbColor = LauncherColors.AccentCyan,
                activeTrackColor = LauncherColors.AccentCyan,
                inactiveTrackColor = LauncherColors.TextMuted,
            ),
        )
    }
}

@Composable
private fun SpeedLimitWarningSoundChannelSelector() {
    val context = LocalContext.current
    val enabledRevision by LauncherAppConfigStore.speedLimitWarningSoundRevisionFlow
        .collectAsStateWithLifecycle()
    val warningSoundEnabled = remember(context, enabledRevision) {
        LauncherAppConfigStore.speedLimitWarningSoundEnabled(context)
    }
    if (!warningSoundEnabled) return

    val channelRevision by LauncherAppConfigStore.speedLimitWarningSoundChannelRevisionFlow
        .collectAsStateWithLifecycle()
    val channel = remember(context, channelRevision) {
        LauncherAppConfigStore.speedLimitWarningSoundChannel(context)
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = stringResource(R.string.launcher_speed_limit_warning_sound_channel_title),
            color = LauncherColors.TextPrimary,
            fontSize = 16.sp,
        )
        Text(
            text = stringResource(R.string.launcher_speed_limit_warning_sound_channel_desc),
            color = LauncherColors.TextMuted,
            fontSize = 12.sp,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            LauncherSettingsOptionButton(
                text = stringResource(R.string.launcher_speed_limit_warning_sound_channel_media),
                selected = channel == SPEED_LIMIT_WARNING_SOUND_CHANNEL_MEDIA,
                onClick = {
                    LauncherAppConfigStore.setSpeedLimitWarningSoundChannel(
                        context,
                        SPEED_LIMIT_WARNING_SOUND_CHANNEL_MEDIA,
                    )
                    SpeedWarningAudioPlayer.init(context)
                },
                modifier = Modifier.weight(1f),
            )
            LauncherSettingsOptionButton(
                text = stringResource(R.string.launcher_speed_limit_warning_sound_channel_navigation),
                selected = channel == SPEED_LIMIT_WARNING_SOUND_CHANNEL_NAVIGATION,
                onClick = {
                    LauncherAppConfigStore.setSpeedLimitWarningSoundChannel(
                        context,
                        SPEED_LIMIT_WARNING_SOUND_CHANNEL_NAVIGATION,
                    )
                    SpeedWarningAudioPlayer.init(context)
                },
                modifier = Modifier.weight(1f),
            )
        }
        LauncherSettingsOptionButton(
            text = stringResource(R.string.launcher_speed_limit_warning_sound_test_button),
            selected = false,
            onClick = {
                SpeedWarningAudioPlayer.play(context)
            },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun NavTrafficLightWidgetToggle() {
    val context = LocalContext.current
    val revision by LauncherAppConfigStore.navTrafficLightRevisionFlow.collectAsStateWithLifecycle()
    val visible = remember(context, revision) { LauncherAppConfigStore.navTrafficLightVisible(context) }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        LauncherSettingsToggleRow(
            label = stringResource(R.string.launcher_nav_traffic_light_title),
            active = visible,
            onClick = { LauncherAppConfigStore.setNavTrafficLightVisible(context, !visible) },
        )
        Text(
            text = stringResource(R.string.launcher_nav_traffic_light_desc),
            color = LauncherColors.TextMuted,
            fontSize = 12.sp,
        )
    }
}

@Composable
private fun NavTrafficLightScaleSlider() {
    val context = LocalContext.current
    val revision by LauncherAppConfigStore.navTrafficLightScaleRevisionFlow.collectAsStateWithLifecycle()
    var scaleRatio by remember(context, revision) {
        mutableFloatStateOf(LauncherAppConfigStore.navTrafficLightScale(context))
    }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.launcher_nav_traffic_light_scale_title),
                color = LauncherColors.TextPrimary,
                fontSize = 16.sp,
            )
            Text(
                text = "${(scaleRatio * 100).roundToInt()}%",
                color = LauncherColors.TextSecondary,
                fontSize = 16.sp,
            )
        }
        Text(
            text = stringResource(R.string.launcher_nav_traffic_light_scale_desc),
            color = LauncherColors.TextMuted,
            fontSize = 12.sp,
        )
        Slider(
            value = scaleRatio,
            onValueChange = { next ->
                val snapped = ((next * 20f).roundToInt() / 20f).coerceIn(0.5f, 1.5f)
                scaleRatio = snapped
                LauncherAppConfigStore.setNavTrafficLightScale(context, snapped)
            },
            valueRange = 0.5f..1.5f,
            steps = 9,
            colors = SliderDefaults.colors(
                thumbColor = LauncherColors.AccentCyan,
                activeTrackColor = LauncherColors.AccentCyan,
                inactiveTrackColor = LauncherColors.TextMuted,
            ),
        )
    }
}



@Composable
fun YandexNavSettingsContent() {
    val context = LocalContext.current
    var isStubInstalled by remember { mutableStateOf(MonjaroStubInstaller.checkInstalled(context)) }

    LaunchedEffect(Unit) {
        while (true) {
            isStubInstalled = MonjaroStubInstaller.checkInstalled(context)
            delay(1500)
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        NavBgManeuverWidgetToggle()
        NavBgTrafficLightWidgetToggle()
        NavBgNextTurnWidgetToggle()
        NavBgLanesWidgetToggle(isStubInstalled)
    }
}

@Composable
private fun NavBgManeuverWidgetToggle() {
    val context = LocalContext.current
    val revision by LauncherAppConfigStore.navBgManeuverRevisionFlow.collectAsStateWithLifecycle()
    val visible = remember(context, revision) { LauncherAppConfigStore.navBgManeuverVisible(context) }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        LauncherSettingsToggleRow(
            label = stringResource(R.string.launcher_nav_bg_maneuver_title),
            active = visible,
            onClick = { LauncherAppConfigStore.setNavBgManeuverVisible(context, !visible) },
        )
        Text(
            text = stringResource(R.string.launcher_nav_bg_maneuver_desc),
            color = LauncherColors.TextMuted,
            fontSize = 12.sp,
        )
    }
}

@Composable
private fun NavBgLanesWidgetToggle(isStubInstalled: Boolean) {
    val context = LocalContext.current
    val revision by LauncherAppConfigStore.navBgLanesRevisionFlow.collectAsStateWithLifecycle()
    val visible = remember(context, revision) { LauncherAppConfigStore.navBgLanesVisible(context) }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        LauncherSettingsToggleRow(
            label = stringResource(R.string.launcher_nav_bg_lanes_title),
            active = visible && isStubInstalled,
            onClick = {
                if (isStubInstalled) {
                    LauncherAppConfigStore.setNavBgLanesVisible(context, !visible)
                } else {
                    MonjaroStubInstaller.install(context)
                }
            },
        )
        Text(
            text = if (!isStubInstalled) {
                stringResource(R.string.launcher_monjaro_stub_required_hint) + " · " + stringResource(R.string.launcher_nav_bg_lanes_desc)
            } else {
                stringResource(R.string.launcher_nav_bg_lanes_desc)
            },
            color = if (!isStubInstalled) Color(0xFFF59E0B) else LauncherColors.TextMuted,
            fontSize = 12.sp,
        )
    }
}

@Composable
private fun NavBgNextTurnWidgetToggle() {
    val context = LocalContext.current
    val revision by LauncherAppConfigStore.navBgNextTurnRevisionFlow.collectAsStateWithLifecycle()
    val visible = remember(context, revision) { LauncherAppConfigStore.navBgNextTurnVisible(context) }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        LauncherSettingsToggleRow(
            label = stringResource(R.string.launcher_nav_bg_next_turn_title),
            active = visible,
            onClick = { LauncherAppConfigStore.setNavBgNextTurnVisible(context, !visible) },
        )
        Text(
            text = stringResource(R.string.launcher_nav_bg_next_turn_desc),
            color = LauncherColors.TextMuted,
            fontSize = 12.sp,
        )
    }
}

@Composable
private fun NavBgTrafficLightWidgetToggle() {
    val context = LocalContext.current
    val revision by LauncherAppConfigStore.navBgTrafficLightRevisionFlow.collectAsStateWithLifecycle()
    val visible = remember(context, revision) { LauncherAppConfigStore.navBgTrafficLightVisible(context) }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        LauncherSettingsToggleRow(
            label = stringResource(R.string.launcher_nav_bg_traffic_light_title),
            active = visible,
            onClick = { LauncherAppConfigStore.setNavBgTrafficLightVisible(context, !visible) },
        )
        Text(
            text = stringResource(R.string.launcher_nav_bg_traffic_light_desc),
            color = LauncherColors.TextMuted,
            fontSize = 12.sp,
        )
    }
}
