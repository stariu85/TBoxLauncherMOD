package vad.dashing.tbox.ui.launcher

import android.Manifest
import kotlinx.coroutines.delay
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import vad.dashing.tbox.valueToString
import kotlin.math.roundToInt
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
import vad.dashing.tbox.SettingsManager
import kotlin.math.roundToInt

@Composable
fun ThemeSettingsContent() {
    val context = LocalContext.current
    val solarDaytime = rememberSolarDaytimeState()

    LaunchedEffect(solarDaytime, LauncherThemeState.autoThemeSolarEnabled) {
        if (LauncherThemeState.autoThemeSolarEnabled && solarDaytime != null) {
            LauncherThemeState.setDarkTheme(context, !solarDaytime)
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        InterfaceStyleSettings()
        LauncherSettingsToggleRow(
            label = stringResource(R.string.launcher_vs_dark_theme),
            active = LauncherThemeState.darkTheme,
            onClick = { LauncherThemeState.setDarkTheme(context, !LauncherThemeState.darkTheme) },
            enabled = !LauncherThemeState.autoThemeSolarEnabled,
        )
        LauncherSettingsToggleRow(
            label = stringResource(R.string.launcher_vs_auto_theme_system),
            active = LauncherThemeState.autoThemeSystemEnabled,
            onClick = {
                LauncherThemeState.setAutoThemeSystemEnabled(
                    context,
                    !LauncherThemeState.autoThemeSystemEnabled,
                )
            },
        )
        Text(
            text = stringResource(R.string.launcher_vs_auto_theme_system_desc),
            color = LauncherColors.TextMuted,
            fontSize = 12.sp,
        )
        val locationPermissionLauncher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.RequestMultiplePermissions(),
        ) { _ -> }

        LauncherSettingsToggleRow(
            label = stringResource(R.string.launcher_vs_auto_theme_solar),
            active = LauncherThemeState.autoThemeSolarEnabled,
            onClick = {
                val next = !LauncherThemeState.autoThemeSolarEnabled
                if (next && !hasLocationPermission(context)) {
                    locationPermissionLauncher.launch(
                        arrayOf(
                            Manifest.permission.ACCESS_FINE_LOCATION,
                            Manifest.permission.ACCESS_COARSE_LOCATION,
                        ),
                    )
                }
                LauncherThemeState.setAutoThemeSolarEnabled(context, next)
            },
        )
        Text(
            text = stringResource(R.string.launcher_vs_auto_theme_solar_desc),
            color = LauncherColors.TextMuted,
            fontSize = 12.sp,
        )
        LauncherSettingsToggleRow(
            label = stringResource(R.string.launcher_vs_theme_button_visible_title),
            active = LauncherThemeState.themeButtonVisible,
            onClick = {
                LauncherThemeState.setThemeButtonVisible(context, !LauncherThemeState.themeButtonVisible)
            },
        )
        Text(
            text = stringResource(R.string.launcher_vs_theme_button_visible_desc),
            color = LauncherColors.TextMuted,
            fontSize = 12.sp,
        )
        WallpaperAmbilightSettings()
        AdasWeatherSettings()
        UiClickSoundsSettingToggle()
    }
}

@Composable
private fun InterfaceStyleSettings() {
    val context = LocalContext.current
    val floatingUiRevision by LauncherAppConfigStore.experimentalFloatingUiRevisionFlow
        .collectAsStateWithLifecycle()
    val mode = remember(context, floatingUiRevision) {
        LauncherAppConfigStore.interfaceStyleMode(context)
    }
    val transparencyRevision by LauncherAppConfigStore.floatingUiPanelTransparencyRevisionFlow
        .collectAsStateWithLifecycle()
    var lightTransparency by remember(context, transparencyRevision) {
        mutableFloatStateOf(
            LauncherAppConfigStore.floatingUiPanelTransparencyLight(context).toFloat(),
        )
    }
    var darkTransparency by remember(context, transparencyRevision) {
        mutableFloatStateOf(
            LauncherAppConfigStore.floatingUiPanelTransparencyDark(context).toFloat(),
        )
    }
    val overlayCornersRevision by LauncherAppConfigStore.experimentalFloatingCornersOverlayRevisionFlow
        .collectAsStateWithLifecycle()
    val overlayCornersEnabled = remember(context, overlayCornersRevision) {
        LauncherAppConfigStore.experimentalFloatingCornersOverlay(context)
    }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = stringResource(R.string.launcher_interface_style_title),
            color = LauncherColors.TextPrimary,
            fontSize = 16.sp,
        )
        Text(
            text = stringResource(R.string.launcher_interface_style_desc),
            color = LauncherColors.TextMuted,
            fontSize = 12.sp,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            LauncherSettingsOptionButton(
                text = stringResource(R.string.launcher_interface_style_classic),
                selected = mode == InterfaceStyleMode.CLASSIC,
                onClick = {
                    LauncherAppConfigStore.setInterfaceStyleMode(
                        context,
                        InterfaceStyleMode.CLASSIC,
                    )
                },
                modifier = Modifier.weight(1f),
            )
            LauncherSettingsOptionButton(
                text = stringResource(R.string.launcher_interface_style_modern),
                selected = mode == InterfaceStyleMode.MODERN,
                onClick = {
                    LauncherAppConfigStore.setInterfaceStyleMode(
                        context,
                        InterfaceStyleMode.MODERN,
                    )
                },
                modifier = Modifier.weight(1f),
            )
        }
        if (mode == InterfaceStyleMode.MODERN) {
            FloatingPanelTransparencySlider(
                title = stringResource(R.string.launcher_floating_ui_panel_transparency_light_title),
                value = lightTransparency,
                enabled = true,
                onValueChange = { snapped ->
                    lightTransparency = snapped.toFloat()
                    LauncherAppConfigStore.setFloatingUiPanelTransparencyLight(context, snapped)
                },
                onValueChangeFinished = {
                    LauncherAppConfigStore.setFloatingUiPanelTransparencyLight(
                        context,
                        normalizeFloatingPanelTransparency(lightTransparency.roundToInt()),
                    )
                },
            )
            FloatingPanelTransparencySlider(
                title = stringResource(R.string.launcher_floating_ui_panel_transparency_dark_title),
                value = darkTransparency,
                enabled = true,
                onValueChange = { snapped ->
                    darkTransparency = snapped.toFloat()
                    LauncherAppConfigStore.setFloatingUiPanelTransparencyDark(context, snapped)
                },
                onValueChangeFinished = {
                    LauncherAppConfigStore.setFloatingUiPanelTransparencyDark(
                        context,
                        normalizeFloatingPanelTransparency(darkTransparency.roundToInt()),
                    )
                },
            )
            Text(
                text = stringResource(R.string.launcher_floating_ui_panel_transparency_desc),
                color = LauncherColors.TextMuted,
                fontSize = 12.sp,
            )
            LauncherSettingsToggleRow(
                label = stringResource(R.string.launcher_floating_ui_corners_title),
                active = overlayCornersEnabled,
                onClick = {
                    LauncherAppConfigStore.setExperimentalFloatingCornersOverlay(
                        context,
                        !overlayCornersEnabled,
                    )
                },
            )
            Text(
                text = stringResource(R.string.launcher_floating_ui_corners_desc),
                color = LauncherColors.TextMuted,
                fontSize = 12.sp,
            )
        }
    }
}

@Composable
private fun FloatingPanelTransparencySlider(
    title: String,
    value: Float,
    enabled: Boolean,
    onValueChange: (Int) -> Unit,
    onValueChangeFinished: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                color = if (enabled) LauncherColors.TextPrimary else LauncherColors.TextMuted,
                fontSize = 16.sp,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "${value.roundToInt()}%",
                color = if (enabled) LauncherColors.TextSecondary else LauncherColors.TextMuted,
                fontSize = 16.sp,
            )
        }
        Slider(
            value = value,
            enabled = enabled,
            onValueChange = { next ->
                onValueChange(normalizeFloatingPanelTransparency(next.roundToInt()))
            },
            onValueChangeFinished = onValueChangeFinished,
            valueRange = FLOATING_PANEL_TRANSPARENCY_MIN.toFloat()..
                FLOATING_PANEL_TRANSPARENCY_MAX.toFloat(),
            steps = FLOATING_PANEL_TRANSPARENCY_MAX - FLOATING_PANEL_TRANSPARENCY_MIN - 1,
            colors = SliderDefaults.colors(
                thumbColor = LauncherColors.AccentCyan,
                activeTrackColor = LauncherColors.AccentCyan,
                inactiveTrackColor = LauncherColors.TextMuted,
            ),
        )
    }
}

@Composable
private fun WallpaperAmbilightSettings() {
    val context = LocalContext.current
    val floatingUiRevision by LauncherAppConfigStore.experimentalFloatingUiRevisionFlow
        .collectAsStateWithLifecycle()
    val isModernInterfaceStyle = remember(context, floatingUiRevision) {
        LauncherAppConfigStore.interfaceStyleMode(context) == InterfaceStyleMode.MODERN
    }
    val ambilightRevision by LauncherAppConfigStore.wallpaperAmbilightRevisionFlow
        .collectAsStateWithLifecycle()
    val ambilightMode = remember(context, ambilightRevision) {
        LauncherAppConfigStore.wallpaperAmbilightMode(context)
    }
    val animateLive = remember(context, ambilightRevision) {
        LauncherAppConfigStore.wallpaperAmbilightAnimateLive(context)
    }
    val ambilightEnabled = ambilightMode != WallpaperAmbilightMode.OFF

    if (!isModernInterfaceStyle) {
        LauncherSettingsToggleRow(
            label = stringResource(R.string.launcher_vs_ambilight_title),
            active = ambilightEnabled,
            onClick = {
                val next = if (ambilightEnabled) {
                    WallpaperAmbilightMode.OFF
                } else {
                    WallpaperAmbilightMode.EDGE_GRADIENT
                }
                LauncherAppConfigStore.setWallpaperAmbilightMode(context, next)
            },
        )
        Text(
            text = stringResource(R.string.launcher_vs_ambilight_desc),
            color = LauncherColors.TextMuted,
            fontSize = 12.sp,
        )
    }

    LauncherSettingsToggleRow(
        label = stringResource(
            if (isModernInterfaceStyle) {
                R.string.launcher_vs_panel_transparency_animate_live_title
            } else {
                R.string.launcher_vs_ambilight_animate_live_title
            },
        ),
        active = animateLive,
        onClick = {
            LauncherAppConfigStore.setWallpaperAmbilightAnimateLive(context, !animateLive)
        },
    )
    Text(
        text = stringResource(
            if (isModernInterfaceStyle) {
                R.string.launcher_vs_panel_transparency_animate_live_desc
            } else {
                R.string.launcher_vs_ambilight_animate_live_desc
            },
        ),
        color = LauncherColors.TextMuted,
        fontSize = 12.sp,
    )
}

@Composable
fun AdasWeatherSettings() {
    val context = LocalContext.current
    LauncherSettingsToggleRow(
        label = stringResource(R.string.launcher_vs_winter_theme),
        active = LauncherThemeState.winterThemeEnabled,
        onClick = {
            LauncherThemeState.setWinterThemeEnabled(context, !LauncherThemeState.winterThemeEnabled)
        },
    )
    Text(
        text = stringResource(R.string.launcher_vs_winter_theme_desc),
        color = LauncherColors.TextMuted,
        fontSize = 12.sp,
    )
    LauncherSettingsToggleRow(
        label = stringResource(R.string.launcher_vs_winter_theme_temp),
        active = LauncherThemeState.winterThemeTempBelowZeroEnabled,
        onClick = {
            LauncherThemeState.setWinterThemeTempBelowZeroEnabled(context, !LauncherThemeState.winterThemeTempBelowZeroEnabled)
        },
    )
    Text(
        text = stringResource(R.string.launcher_vs_winter_theme_temp_desc),
        color = LauncherColors.TextMuted,
        fontSize = 12.sp,
    )
    LauncherSettingsToggleRow(
        label = stringResource(R.string.launcher_vs_rain_theme),
        active = LauncherThemeState.rainThemeEnabled,
        onClick = {
            LauncherThemeState.setRainThemeEnabled(context, !LauncherThemeState.rainThemeEnabled)
        },
    )
    Text(
        text = stringResource(R.string.launcher_vs_rain_theme_desc),
        color = LauncherColors.TextMuted,
        fontSize = 12.sp,
    )

    val isManualWeatherActive = LauncherThemeState.winterThemeEnabled ||
        LauncherThemeState.rainThemeEnabled ||
        LauncherThemeState.winterThemeTempBelowZeroEnabled
    val autoWeatherAvailable = !isManualWeatherActive

    LauncherSettingsToggleRow(
        label = stringResource(R.string.launcher_vs_auto_weather),
        active = LauncherThemeState.autoWeatherEnabled,
        enabled = autoWeatherAvailable,
        onClick = {
            LauncherThemeState.setAutoWeatherEnabled(context, !LauncherThemeState.autoWeatherEnabled)
        },
    )
    Text(
        text = stringResource(R.string.launcher_vs_auto_weather_desc),
        color = LauncherColors.TextMuted,
        fontSize = 12.sp,
    )
}

@Composable
private fun UiClickSoundsSettingToggle() {
    val context = LocalContext.current
    val settingsManager = remember(context) { SettingsManager(context) }
    val uiClickSoundsEnabled by settingsManager.uiClickSoundsEnabledFlow.collectAsStateWithLifecycle(initialValue = true)
    val scope = rememberCoroutineScope()

    LauncherSettingsToggleRow(
        label = stringResource(R.string.launcher_vs_ui_click_sounds),
        active = uiClickSoundsEnabled,
        onClick = {
            scope.launch {
                settingsManager.saveUiClickSoundsEnabled(!uiClickSoundsEnabled)
            }
        },
    )
    Text(
        text = stringResource(R.string.launcher_vs_ui_click_sounds_desc),
        color = LauncherColors.TextMuted,
        fontSize = 12.sp,
    )
}

@Composable
internal fun LauncherHomeSettingsContent() {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    val useNewSettingsViewRevision by LauncherAppConfigStore.useNewSettingsViewRevisionFlow
        .collectAsStateWithLifecycle()
    val isUseNewSettingsView = remember(context, useNewSettingsViewRevision) {
        LauncherAppConfigStore.useNewSettingsView(context)
    }
    LauncherSettingsToggleRow(
        label = stringResource(R.string.launcher_new_settings_view_title),
        active = isUseNewSettingsView,
        onClick = {
            LauncherAppConfigStore.setUseNewSettingsView(context, !isUseNewSettingsView)
        },
    )
    Text(
        text = stringResource(R.string.launcher_new_settings_view_desc),
        color = LauncherColors.TextMuted,
        fontSize = 12.sp,
    )

    WindowManagerModeSelector()

    val miniPlayerRevision by LauncherAppConfigStore.mediaMiniPlayerRevisionFlow
        .collectAsStateWithLifecycle()
    val miniPlayerVisible = remember(context, miniPlayerRevision) {
        LauncherAppConfigStore.mediaMiniPlayerVisible(context)
    }
    LauncherSettingsToggleRow(
        label = stringResource(R.string.launcher_media_mini_player_title),
        active = miniPlayerVisible,
        onClick = {
            LauncherAppConfigStore.setMediaMiniPlayerVisible(context, !miniPlayerVisible)
        },
    )
    Text(
        text = stringResource(R.string.launcher_media_mini_player_desc),
        color = LauncherColors.TextMuted,
        fontSize = 12.sp,
    )

    val showPlayerNameRevision by LauncherAppConfigStore.showPlayerNameInWidgetRevisionFlow
        .collectAsStateWithLifecycle()
    val showPlayerName = remember(context, showPlayerNameRevision) {
        LauncherAppConfigStore.showPlayerNameInWidget(context)
    }
    LauncherSettingsToggleRow(
        label = stringResource(R.string.launcher_show_player_name_in_widget_title),
        active = showPlayerName,
        onClick = {
            LauncherAppConfigStore.setShowPlayerNameInWidget(context, !showPlayerName)
        },
    )
    Text(
        text = stringResource(R.string.launcher_show_player_name_in_widget_desc),
        color = LauncherColors.TextMuted,
        fontSize = 12.sp,
    )

    val enableMediaTextAnimRevision by LauncherAppConfigStore.enableMediaTextAnimationRevisionFlow
        .collectAsStateWithLifecycle()
    val enableMediaTextAnim = remember(context, enableMediaTextAnimRevision) {
        LauncherAppConfigStore.enableMediaTextAnimation(context)
    }
    LauncherSettingsToggleRow(
        label = stringResource(R.string.launcher_enable_media_text_animation_title),
        active = enableMediaTextAnim,
        onClick = {
            LauncherAppConfigStore.setEnableMediaTextAnimation(context, !enableMediaTextAnim)
        },
    )
    Text(
        text = stringResource(R.string.launcher_enable_media_text_animation_desc),
        color = LauncherColors.TextMuted,
        fontSize = 12.sp,
    )

    val disableCoverColorRevision by LauncherAppConfigStore.disableMediaCardCoverColorRevisionFlow
        .collectAsStateWithLifecycle()
    val disableCoverColor = remember(context, disableCoverColorRevision) {
        LauncherAppConfigStore.disableMediaCardCoverColor(context)
    }
    LauncherSettingsToggleRow(
        label = stringResource(R.string.launcher_disable_media_card_cover_color_title),
        active = disableCoverColor,
        onClick = {
            LauncherAppConfigStore.setDisableMediaCardCoverColor(context, !disableCoverColor)
        },
    )
    Text(
        text = stringResource(R.string.launcher_disable_media_card_cover_color_desc),
        color = LauncherColors.TextMuted,
        fontSize = 12.sp,
    )
    MediaCardOpacitySlider()
    MediaCardHeightScaleSlider()
    CarModelScaleSlider()
    CarModelDriveScaleSlider()
    CameraSwitchModeSelector()
    TrunkLongPressToggle()
    AvmCameraActionSelector()
    PdcVisualModeSelector()
    AdasPanelToggle()
    AdasCompassWidgetToggle()
    NavSpeedWidgetToggle()
    ClassicSpeedLimitWidgetToggle()
    SpeedLimitWarningSoundToggle()
    TsrSystemToggle()
    NavTrafficLightWidgetToggle()
    NavTrafficLightScaleSlider()
    AdasDistanceTextSizeSlider()
    NavButtonsToggle()
    FloatingHomeToggle()
    FloatingHomeSizeSlider()
    EdgeGesturesSettings()
    ClimateControlsToggle()
    ClimateCardBgToggle()
    ClimateTempColorIndicationToggle()
    ClimateControlsScaleSlider()
    DockSecondRowToggle()
    DockColumnsSlider()
    ResetBottomSlotsButton()
    TopBarHeightSlider()
    TopBarLeftIndicatorsToggle()
    IgnoreIdleFuelToggle()
    BottomBarHeightSlider()
    HiddenAppsSettings()
    LauncherSystemControlsContent()
}

@Composable
internal fun LauncherSystemControlsContent() {
    val context = LocalContext.current
    val settingsManager = remember(context) { SettingsManager(context) }
    val uiClickSoundsEnabled by settingsManager.uiClickSoundsEnabledFlow.collectAsStateWithLifecycle(initialValue = true)
    val clickSoundScope = rememberCoroutineScope()
    val systemSettings = rememberLauncherSystemSettings(context)

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        LauncherSettingsToggleRow(
            label = stringResource(R.string.launcher_vs_ui_click_sounds),
            active = uiClickSoundsEnabled,
            onClick = {
                clickSoundScope.launch {
                    settingsManager.saveUiClickSoundsEnabled(!uiClickSoundsEnabled)
                }
            },
        )
        Text(
            text = stringResource(R.string.launcher_vs_ui_click_sounds_desc),
            color = LauncherColors.TextMuted,
            fontSize = 12.sp,
        )
        LauncherSettingsToggleRow(
            label = stringResource(R.string.launcher_vs_wifi) +
                (systemSettings.wifiSsid?.let { " · $it" } ?: ""),
            active = systemSettings.wifiEnabled,
            onClick = { systemSettings.applyWifiEnabled(!systemSettings.wifiEnabled) },
        )
        LauncherWifiApBlock()
        LauncherSettingsToggleRow(
            label = stringResource(R.string.launcher_vs_bluetooth) +
                (systemSettings.bluetoothName?.let { " · $it" } ?: ""),
            active = systemSettings.bluetoothEnabled,
            onClick = { systemSettings.applyBluetoothEnabled(!systemSettings.bluetoothEnabled) },
        )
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
private fun MediaCardOpacitySlider() {
    val context = LocalContext.current
    val revision by LauncherAppConfigStore.mediaCardAlphaRevisionFlow.collectAsStateWithLifecycle()
    var alpha by remember(context, revision) {
        mutableFloatStateOf(LauncherAppConfigStore.mediaCardAlpha(context))
    }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.launcher_media_card_opacity_title),
                color = LauncherColors.TextPrimary,
                fontSize = 16.sp,
            )
            Text(
                text = "${(alpha * 100f).roundToInt()}%",
                color = LauncherColors.TextSecondary,
                fontSize = 16.sp,
            )
        }
        Text(
            text = stringResource(R.string.launcher_media_card_opacity_desc),
            color = LauncherColors.TextMuted,
            fontSize = 12.sp,
        )
        Slider(
            value = alpha,
            onValueChange = { next -> alpha = next },
            onValueChangeFinished = {
                LauncherAppConfigStore.setMediaCardAlpha(context, alpha)
            },
            valueRange = MEDIA_CARD_ALPHA_MIN..MEDIA_CARD_ALPHA_MAX,
            colors = SliderDefaults.colors(
                thumbColor = LauncherColors.AccentCyan,
                activeTrackColor = LauncherColors.AccentCyan,
                inactiveTrackColor = LauncherColors.TextMuted,
            ),
        )
    }
}

@Composable
private fun MediaCardHeightScaleSlider() {
    val context = LocalContext.current
    val revision by LauncherAppConfigStore.mediaCardHeightScaleRevisionFlow.collectAsStateWithLifecycle()
    var scale by remember(context, revision) {
        mutableFloatStateOf(LauncherAppConfigStore.mediaCardHeightScale(context))
    }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.launcher_media_card_height_scale_title),
                color = LauncherColors.TextPrimary,
                fontSize = 16.sp,
            )
            Text(
                text = "${(scale * 100f).roundToInt()}%",
                color = LauncherColors.TextSecondary,
                fontSize = 16.sp,
            )
        }
        Text(
            text = stringResource(R.string.launcher_media_card_height_scale_desc),
            color = LauncherColors.TextMuted,
            fontSize = 12.sp,
        )
        Slider(
            value = scale,
            onValueChange = { next -> scale = next },
            onValueChangeFinished = {
                LauncherAppConfigStore.setMediaCardHeightScale(context, scale)
            },
            valueRange = MEDIA_CARD_HEIGHT_SCALE_MIN..MEDIA_CARD_HEIGHT_SCALE_MAX,
            colors = SliderDefaults.colors(
                thumbColor = LauncherColors.AccentCyan,
                activeTrackColor = LauncherColors.AccentCyan,
                inactiveTrackColor = LauncherColors.TextMuted,
            ),
        )
    }
}

@Composable
private fun TopBarHeightSlider() {
    val context = LocalContext.current
    val revision by LauncherAppConfigStore.topBarHeightRevisionFlow.collectAsStateWithLifecycle()
    var heightDp by remember(context, revision) {
        mutableFloatStateOf(LauncherAppConfigStore.topBarHeightDp(context).toFloat())
    }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.launcher_top_bar_height_title),
                color = LauncherColors.TextPrimary,
                fontSize = 16.sp,
            )
            Text(
                text = "${heightDp.roundToInt()} dp",
                color = LauncherColors.TextSecondary,
                fontSize = 16.sp,
            )
        }
        Text(
            text = stringResource(R.string.launcher_top_bar_height_desc),
            color = LauncherColors.TextMuted,
            fontSize = 12.sp,
        )
        Slider(
            value = heightDp,
            onValueChange = { next ->
                heightDp = next
                LauncherAppConfigStore.setTopBarHeightDp(context, next.roundToInt())
            },
            valueRange = TOP_BAR_HEIGHT_MIN.toFloat()..TOP_BAR_HEIGHT_MAX.toFloat(),
            colors = SliderDefaults.colors(
                thumbColor = LauncherColors.AccentCyan,
                activeTrackColor = LauncherColors.AccentCyan,
                inactiveTrackColor = LauncherColors.TextMuted,
            ),
        )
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
private fun IgnoreIdleFuelToggle() {
    val context = LocalContext.current
    val revision by LauncherAppConfigStore.ignoreIdleFuelRevisionFlow.collectAsStateWithLifecycle()
    var ignore by remember(context, revision) {
        mutableStateOf(LauncherAppConfigStore.ignoreIdleFuel(context))
    }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.launcher_ignore_idle_fuel_title),
                color = LauncherColors.TextPrimary,
                fontSize = 16.sp,
            )
            Switch(
                checked = ignore,
                onCheckedChange = { enabled ->
                    ignore = enabled
                    LauncherAppConfigStore.setIgnoreIdleFuel(context, enabled)
                },
                colors = launcherSwitchColors(),
            )
        }
        Text(
            text = stringResource(R.string.launcher_ignore_idle_fuel_desc),
            color = LauncherColors.TextMuted,
            fontSize = 12.sp,
        )
    }
}

@Composable
private fun BottomBarHeightSlider() {
    val context = LocalContext.current
    val revision by LauncherAppConfigStore.bottomBarHeightRevisionFlow.collectAsStateWithLifecycle()
    var heightDp by remember(context, revision) {
        mutableFloatStateOf(LauncherAppConfigStore.bottomBarHeightDp(context).toFloat())
    }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.launcher_bottom_bar_height_title),
                color = LauncherColors.TextPrimary,
                fontSize = 16.sp,
            )
            Text(
                text = "${heightDp.roundToInt()} dp",
                color = LauncherColors.TextSecondary,
                fontSize = 16.sp,
            )
        }
        Text(
            text = stringResource(R.string.launcher_bottom_bar_height_desc),
            color = LauncherColors.TextMuted,
            fontSize = 12.sp,
        )
        Slider(
            value = heightDp,
            onValueChange = { next ->
                heightDp = next
                LauncherAppConfigStore.setBottomBarHeightDp(context, next.roundToInt())
            },
            valueRange = BOTTOM_BAR_HEIGHT_MIN.toFloat()..BOTTOM_BAR_HEIGHT_MAX.toFloat(),
            colors = SliderDefaults.colors(
                thumbColor = LauncherColors.AccentCyan,
                activeTrackColor = LauncherColors.AccentCyan,
                inactiveTrackColor = LauncherColors.TextMuted,
            ),
        )
    }
}

@Composable
private fun CarModelScaleSlider() {
    val context = LocalContext.current
    val scaleRevision by LauncherAppConfigStore.carModelScaleRevisionFlow.collectAsStateWithLifecycle()
    var scale by remember(context, scaleRevision) {
        mutableFloatStateOf(LauncherAppConfigStore.carModelScale(context))
    }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.launcher_car_model_scale_title),
                color = LauncherColors.TextPrimary,
                fontSize = 16.sp,
            )
            Text(
                text = "${(scale * 100f).roundToInt()}%",
                color = LauncherColors.TextSecondary,
                fontSize = 16.sp,
            )
        }
        Text(
            text = stringResource(R.string.launcher_car_model_scale_desc),
            color = LauncherColors.TextMuted,
            fontSize = 12.sp,
        )
        Slider(
            value = scale,
            onValueChange = { next ->
                scale = next
                LauncherAppConfigStore.setCarModelScale(context, next)
            },
            valueRange = CAR_MODEL_SCALE_MIN..CAR_MODEL_SCALE_MAX,
            colors = SliderDefaults.colors(
                thumbColor = LauncherColors.AccentCyan,
                activeTrackColor = LauncherColors.AccentCyan,
                inactiveTrackColor = LauncherColors.TextMuted,
            ),
        )
    }
}

@Composable
private fun CarModelDriveScaleSlider() {
    val context = LocalContext.current
    val driveScaleRevision by LauncherAppConfigStore.carModelDriveScaleRevisionFlow.collectAsStateWithLifecycle()
    var scale by remember(context, driveScaleRevision) {
        mutableFloatStateOf(LauncherAppConfigStore.carModelDriveScale(context))
    }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.launcher_car_model_drive_scale_title),
                color = LauncherColors.TextPrimary,
                fontSize = 16.sp,
            )
            Text(
                text = "${(scale * 100f).roundToInt()}%",
                color = LauncherColors.TextSecondary,
                fontSize = 16.sp,
            )
        }
        Text(
            text = stringResource(R.string.launcher_car_model_drive_scale_desc),
            color = LauncherColors.TextMuted,
            fontSize = 12.sp,
        )
        Slider(
            value = scale,
            onValueChange = { next ->
                val rounded = (next * 100f).roundToInt() / 100f
                scale = rounded
                LauncherAppConfigStore.setCarModelDriveScale(context, rounded)
            },
            valueRange = CAR_MODEL_DRIVE_SCALE_MIN..CAR_MODEL_DRIVE_SCALE_MAX,
            steps = 99,
            colors = SliderDefaults.colors(
                thumbColor = LauncherColors.AccentCyan,
                activeTrackColor = LauncherColors.AccentCyan,
                inactiveTrackColor = LauncherColors.TextMuted,
            ),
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
private fun WindowManagerModeSelector() {
    val context = LocalContext.current
    val vdRevision by LauncherAppConfigStore.experimentalVirtualDisplayModeRevisionFlow
        .collectAsStateWithLifecycle()
    val mode = remember(context, vdRevision) {
        LauncherAppConfigStore.windowManagerMode(context)
    }
    val fallbackActive by LauncherVirtualDisplayManager.freeformFallbackActiveFlow
        .collectAsStateWithLifecycle()
    val dpiRevision by LauncherAppConfigStore.experimentalVirtualDisplayDpiRevisionFlow
        .collectAsStateWithLifecycle()
    val densityDpi = remember(context, dpiRevision) {
        LauncherAppConfigStore.experimentalVirtualDisplayDpi(context)
    }
    val dpiOptions = EXPERIMENTAL_VIRTUAL_DISPLAY_DPIS
    var dpiPosition by remember(context, dpiRevision) {
        mutableFloatStateOf(dpiOptions.indexOf(densityDpi).coerceAtLeast(0).toFloat())
    }
    val selectedDpi = dpiOptions[dpiPosition.roundToInt().coerceIn(dpiOptions.indices)]

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = stringResource(R.string.launcher_window_manager_title),
            color = LauncherColors.TextPrimary,
            fontSize = 16.sp,
        )
        Text(
            text = stringResource(R.string.launcher_window_manager_desc),
            color = LauncherColors.TextMuted,
            fontSize = 12.sp,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            LauncherSettingsOptionButton(
                text = stringResource(R.string.launcher_window_manager_overlay),
                selected = mode == WindowManagerMode.OVERLAY_LAYERS,
                onClick = {
                    LauncherAppConfigStore.setWindowManagerMode(
                        context,
                        WindowManagerMode.OVERLAY_LAYERS,
                    )
                },
                modifier = Modifier.weight(1f),
            )
            LauncherSettingsOptionButton(
                text = stringResource(R.string.launcher_window_manager_virtual_displays),
                selected = mode == WindowManagerMode.VIRTUAL_DISPLAYS,
                onClick = {
                    LauncherAppConfigStore.setWindowManagerMode(
                        context,
                        WindowManagerMode.VIRTUAL_DISPLAYS,
                    )
                },
                modifier = Modifier.weight(1f),
            )
        }
        if (mode == WindowManagerMode.VIRTUAL_DISPLAYS) {
            if (fallbackActive) {
                Text(
                    text = stringResource(R.string.launcher_vd_root_unavailable_warning),
                    color = LauncherColors.WarningAmber,
                    fontSize = 12.sp,
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.launcher_vd_default_ui_scale_title),
                        color = LauncherColors.TextPrimary,
                        fontSize = 16.sp,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = virtualDisplayDpiScaleWord(selectedDpi),
                        color = LauncherColors.TextSecondary,
                        fontSize = 16.sp,
                    )
                }
                Text(
                    text = stringResource(R.string.launcher_vd_default_ui_scale_desc),
                    color = LauncherColors.TextMuted,
                    fontSize = 12.sp,
                )
                Slider(
                    value = dpiPosition,
                    onValueChange = { dpiPosition = it.roundToInt().toFloat() },
                    onValueChangeFinished = {
                        val index = dpiPosition.roundToInt().coerceIn(dpiOptions.indices)
                        LauncherAppConfigStore.setExperimentalVirtualDisplayDpi(
                            context,
                            dpiOptions[index],
                        )
                    },
                    valueRange = 0f..dpiOptions.lastIndex.toFloat(),
                    steps = dpiOptions.size - 2,
                    colors = SliderDefaults.colors(
                        thumbColor = LauncherColors.AccentCyan,
                        activeTrackColor = LauncherColors.AccentCyan,
                        inactiveTrackColor = LauncherColors.TextMuted,
                    ),
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    dpiOptions.forEach { optionDpi ->
                        val isSelected = optionDpi == selectedDpi
                        Text(
                            text = virtualDisplayDpiScaleWord(optionDpi),
                            color = if (isSelected) LauncherColors.AccentCyan else LauncherColors.TextMuted,
                            fontSize = 11.sp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                        )
                    }
                }
            }
        }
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
private fun CameraSwitchModeSelector() {
    val context = LocalContext.current
    val revision by LauncherAppConfigStore.cameraSwitchModeRevisionFlow
        .collectAsStateWithLifecycle()
    val mode = remember(context, revision) {
        LauncherAppConfigStore.cameraSwitchMode(context)
    }
    val gearboxRevision by LauncherAppConfigStore.gearboxTypeRevisionFlow
        .collectAsStateWithLifecycle()
    val isManualGearbox = remember(context, gearboxRevision) {
        LauncherAppConfigStore.isManualGearbox(context)
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = stringResource(R.string.launcher_camera_switch_mode_title),
            color = LauncherColors.TextPrimary,
            fontSize = 16.sp,
        )
        Text(
            text = stringResource(R.string.launcher_camera_switch_mode_desc),
            color = LauncherColors.TextMuted,
            fontSize = 12.sp,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            LauncherSettingsOptionButton(
                text = stringResource(R.string.launcher_camera_switch_mode_pas),
                selected = mode == CAMERA_SWITCH_MODE_PAS_AND_PARK,
                onClick = {
                    LauncherAppConfigStore.setCameraSwitchMode(
                        context,
                        CAMERA_SWITCH_MODE_PAS_AND_PARK,
                    )
                },
                modifier = Modifier.weight(1f),
            )
            LauncherSettingsOptionButton(
                text = stringResource(
                    if (isManualGearbox) {
                        R.string.launcher_camera_switch_mode_motion
                    } else {
                        R.string.launcher_camera_switch_mode_drive
                    },
                ),
                selected = mode == CAMERA_SWITCH_MODE_DRIVE_AND_PARK,
                onClick = {
                    LauncherAppConfigStore.setCameraSwitchMode(
                        context,
                        CAMERA_SWITCH_MODE_DRIVE_AND_PARK,
                    )
                },
                modifier = Modifier.weight(1f),
            )
        }
    }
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
private fun PdcVisualModeSelector() {
    val context = LocalContext.current
    val revision by LauncherAppConfigStore.pdcVisualModeRevisionFlow
        .collectAsStateWithLifecycle()
    val mode = remember(context, revision) {
        LauncherAppConfigStore.pdcVisualMode(context)
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = stringResource(R.string.launcher_pdc_visual_mode_title),
            color = LauncherColors.TextPrimary,
            fontSize = 16.sp,
        )
        Text(
            text = stringResource(R.string.launcher_pdc_visual_mode_desc),
            color = LauncherColors.TextMuted,
            fontSize = 12.sp,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            LauncherSettingsOptionButton(
                text = stringResource(R.string.launcher_pdc_visual_mode_arcs),
                selected = mode == PDC_VISUAL_ARCS,
                onClick = {
                    LauncherAppConfigStore.setPdcVisualMode(context, PDC_VISUAL_ARCS)
                },
                modifier = Modifier.weight(1f),
            )
            LauncherSettingsOptionButton(
                text = stringResource(R.string.launcher_pdc_visual_mode_classic),
                selected = mode == PDC_VISUAL_CLASSIC,
                onClick = {
                    LauncherAppConfigStore.setPdcVisualMode(context, PDC_VISUAL_CLASSIC)
                },
                modifier = Modifier.weight(1f),
            )
            LauncherSettingsOptionButton(
                text = stringResource(R.string.launcher_pdc_visual_mode_off),
                selected = mode == PDC_VISUAL_OFF,
                onClick = {
                    LauncherAppConfigStore.setPdcVisualMode(context, PDC_VISUAL_OFF)
                },
                modifier = Modifier.weight(1f),
            )
        }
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
private fun ClimateControlsScaleSlider() {
    val context = LocalContext.current
    val climateRevision by LauncherAppConfigStore.climateControlsRevisionFlow.collectAsStateWithLifecycle()
    var scale by remember(context, climateRevision) {
        mutableFloatStateOf(LauncherAppConfigStore.climateControlsScale(context))
    }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.launcher_climate_scale_title),
                color = LauncherColors.TextPrimary,
                fontSize = 16.sp,
            )
            Text(
                text = "${(scale * 100f).roundToInt()}%",
                color = LauncherColors.TextSecondary,
                fontSize = 16.sp,
            )
        }
        Text(
            text = stringResource(R.string.launcher_climate_scale_desc),
            color = LauncherColors.TextMuted,
            fontSize = 12.sp,
        )
        Slider(
            value = scale,
            onValueChange = { next ->
                scale = next
                LauncherAppConfigStore.setClimateControlsScale(context, next)
            },
            valueRange = CLIMATE_SCALE_MIN..CLIMATE_SCALE_MAX,
            colors = SliderDefaults.colors(
                thumbColor = LauncherColors.AccentCyan,
                activeTrackColor = LauncherColors.AccentCyan,
                inactiveTrackColor = LauncherColors.TextMuted,
            ),
        )
    }
}

@Composable
private fun FloatingHomeToggle() {
    val context = LocalContext.current
    val sizeRevision by LauncherAppConfigStore.floatingHomeVisibleRevisionFlow.collectAsStateWithLifecycle()
    var homeVisible by remember(context, sizeRevision) {
        mutableStateOf(LauncherAppConfigStore.floatingHomeVisible(context))
    }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.launcher_floating_home_visible_title),
                color = LauncherColors.TextPrimary,
                fontSize = 16.sp,
            )
            Switch(
                checked = homeVisible,
                onCheckedChange = { enabled ->
                    homeVisible = enabled
                    LauncherAppConfigStore.setFloatingHomeVisible(context, enabled)
                },
                colors = launcherSwitchColors(),
            )
        }
        Text(
            text = stringResource(R.string.launcher_floating_home_visible_desc),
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
private fun ClimateTempColorIndicationToggle() {
    val context = LocalContext.current
    val revision by LauncherAppConfigStore.climateTempColorIndicationRevisionFlow.collectAsStateWithLifecycle()
    var enabledState by remember(context, revision) {
        mutableStateOf(LauncherAppConfigStore.climateTempColorIndication(context))
    }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.launcher_climate_temp_color_indication_title),
                color = LauncherColors.TextPrimary,
                fontSize = 16.sp,
            )
            Switch(
                checked = enabledState,
                onCheckedChange = { enabled ->
                    enabledState = enabled
                    LauncherAppConfigStore.setClimateTempColorIndication(context, enabled)
                },
                colors = launcherSwitchColors(),
            )
        }
        Text(
            text = stringResource(R.string.launcher_climate_temp_color_indication_desc),
            color = LauncherColors.TextMuted,
            fontSize = 12.sp,
        )
    }
}

@Composable
private fun FloatingHomeSizeSlider() {
    val context = LocalContext.current
    val sizeRevision by LauncherAppConfigStore.floatingHomeSizeRevisionFlow.collectAsStateWithLifecycle()
    var sizeDp by remember(context, sizeRevision) {
        mutableFloatStateOf(LauncherAppConfigStore.floatingHomeSizeDp(context).toFloat())
    }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.launcher_floating_home_size_title),
                color = LauncherColors.TextPrimary,
                fontSize = 16.sp,
            )
            Text(
                text = "${sizeDp.roundToInt()} dp",
                color = LauncherColors.TextSecondary,
                fontSize = 16.sp,
            )
        }
        Text(
            text = stringResource(R.string.launcher_floating_home_size_desc),
            color = LauncherColors.TextMuted,
            fontSize = 12.sp,
        )
        Slider(
            value = sizeDp,
            onValueChange = { next ->
                sizeDp = next
                LauncherAppConfigStore.setFloatingHomeSizeDp(context, next.roundToInt())
            },
            valueRange = FLOATING_HOME_SIZE_MIN.toFloat()..FLOATING_HOME_SIZE_MAX.toFloat(),
            colors = SliderDefaults.colors(
                thumbColor = LauncherColors.AccentCyan,
                activeTrackColor = LauncherColors.AccentCyan,
                inactiveTrackColor = LauncherColors.TextMuted,
            ),
        )
    }
}

@Composable
private fun EdgeGesturesSettings() {
    val context = LocalContext.current
    val revision by LauncherAppConfigStore.edgeGesturesRevisionFlow.collectAsStateWithLifecycle()
    val enabled = remember(context, revision) { LauncherAppConfigStore.edgeGesturesEnabled(context) }
    var widthDp by remember(context, revision) { mutableFloatStateOf(LauncherAppConfigStore.edgeGesturesWidthDp(context).toFloat()) }
    val leftAction = remember(context, revision) { LauncherAppConfigStore.edgeGestureActionLeft(context) }
    val rightAction = remember(context, revision) { LauncherAppConfigStore.edgeGestureActionRight(context) }
    val bottomAction = remember(context, revision) { LauncherAppConfigStore.edgeGestureActionBottom(context) }
    val topAction = remember(context, revision) { LauncherAppConfigStore.edgeGestureActionTop(context) }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = stringResource(R.string.launcher_edge_gestures_title),
            color = LauncherColors.TextPrimary,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
        )
        Text(
            text = stringResource(R.string.launcher_edge_gestures_desc),
            color = LauncherColors.TextMuted,
            fontSize = 12.sp,
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.launcher_edge_gestures_enabled),
                color = LauncherColors.TextPrimary,
                fontSize = 16.sp,
            )
            Switch(
                checked = enabled,
                onCheckedChange = { next ->
                    LauncherAppConfigStore.setEdgeGesturesEnabled(context, next)
                    if (next) {
                        LauncherEdgeGestureOverlay.ensureShowing(context)
                    } else {
                        LauncherEdgeGestureOverlay.hide()
                    }
                },
                colors = launcherSwitchColors(),
            )
        }

        if (enabled) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.launcher_edge_gestures_width),
                        color = LauncherColors.TextPrimary,
                        fontSize = 16.sp,
                    )
                    Text(
                        text = "${widthDp.roundToInt()} dp",
                        color = LauncherColors.TextSecondary,
                        fontSize = 16.sp,
                    )
                }
                Slider(
                    value = widthDp,
                    onValueChange = { widthDp = it },
                    onValueChangeFinished = {
                        LauncherAppConfigStore.setEdgeGesturesWidthDp(context, widthDp.roundToInt())
                    },
                    valueRange = 5f..50f,
                    colors = SliderDefaults.colors(
                        thumbColor = LauncherColors.AccentCyan,
                        activeTrackColor = LauncherColors.AccentCyan,
                        inactiveTrackColor = LauncherColors.TextMuted,
                    ),
                )
            }

            EdgeGestureActionPicker(
                title = "Жест сверху (Свайп вниз)",
                currentAction = topAction,
                onSelectAction = { LauncherAppConfigStore.setEdgeGestureActionTop(context, it) },
            )

            EdgeGestureActionPicker(
                title = stringResource(R.string.launcher_edge_gesture_left),
                currentAction = leftAction,
                onSelectAction = { LauncherAppConfigStore.setEdgeGestureActionLeft(context, it) },
            )

            EdgeGestureActionPicker(
                title = stringResource(R.string.launcher_edge_gesture_right),
                currentAction = rightAction,
                onSelectAction = { LauncherAppConfigStore.setEdgeGestureActionRight(context, it) },
            )

            EdgeGestureActionPicker(
                title = stringResource(R.string.launcher_edge_gesture_bottom),
                currentAction = bottomAction,
                onSelectAction = { LauncherAppConfigStore.setEdgeGestureActionBottom(context, it) },
            )
        }
    }
}

@Composable
private fun EdgeGestureActionPicker(
    title: String,
    currentAction: String,
    onSelectAction: (String) -> Unit,
) {
    val context = LocalContext.current
    var expanded by remember { mutableStateOf(false) }

    val labelNone = stringResource(R.string.launcher_edge_action_none)
    val labelHome = stringResource(R.string.launcher_edge_action_home)
    val labelBack = stringResource(R.string.launcher_edge_action_back)
    val labelUndo = stringResource(R.string.launcher_edge_action_previous_app)
    val labelClose = stringResource(R.string.launcher_edge_action_close_all)

    val builtInActions = remember(labelNone, labelHome, labelBack, labelUndo, labelClose) {
        listOf(
            EDGE_GESTURE_ACTION_SHADE to "Панель управления (Шторка)",
            EDGE_GESTURE_ACTION_NONE to labelNone,
            EDGE_GESTURE_ACTION_HOME to labelHome,
            EDGE_GESTURE_ACTION_BACK to labelBack,
            EDGE_GESTURE_ACTION_PREVIOUS_APP to labelUndo,
            EDGE_GESTURE_ACTION_CLOSE_ALL to labelClose,
        )
    }

    val desktopActions by androidx.compose.runtime.produceState<List<Pair<String, String>>>(
        initialValue = emptyList(),
        key1 = context,
    ) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val desktopItems = LauncherHomeStore.loadItems(context)
            val presets = LauncherSplitPresetStore.loadPresets(context)
            val pm = context.packageManager
            desktopItems.mapNotNull { item ->
                val key = "shortcut:${item.key}"
                val label = when (item) {
                    is LauncherHomeItem.App -> {
                        runCatching {
                            val info = pm.getApplicationInfo(item.packageName, 0)
                            pm.getApplicationLabel(info).toString()
                        }.getOrDefault(item.packageName)
                    }
                    is LauncherHomeItem.Split -> {
                        val preset = presets.firstOrNull { it.id == item.presetId }
                        preset?.name?.ifBlank { null } ?: "Сплит: ${item.presetId}"
                    }
                    is LauncherHomeItem.Destination -> item.title
                    is LauncherHomeItem.TbmAutomation -> {
                        item.automationName.ifBlank { "TBM: ${item.automationId}" }
                    }
                }
                key to "Ярлык: $label"
            }
        }
    }

    val allOptions = remember(builtInActions, desktopActions) { builtInActions + desktopActions }
    val currentLabel = remember(currentAction, allOptions, labelNone) {
        allOptions.firstOrNull { it.first == currentAction || currentAction.startsWith(it.first) }?.second
            ?: labelNone
    }

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(text = title, color = LauncherColors.TextPrimary, fontSize = 14.sp)
        Box(modifier = Modifier.fillMaxWidth()) {
            LauncherSettingsOptionButton(
                text = currentLabel,
                selected = true,
                onClick = { expanded = !expanded },
                modifier = Modifier.fillMaxWidth(),
            )
            DropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false },
                modifier = Modifier.background(LauncherColors.CardDark),
            ) {
                allOptions.forEach { (actionKey, label) ->
                    DropdownMenuItem(
                        text = { Text(label, color = LauncherColors.TextPrimary) },
                        onClick = {
                            expanded = false
                            onSelectAction(actionKey)
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun DockSecondRowToggle() {
    val context = LocalContext.current
    val revision by LauncherAppConfigStore.dockSecondRowRevisionFlow.collectAsStateWithLifecycle()
    var enabled by remember(context, revision) {
        mutableStateOf(LauncherAppConfigStore.dockSecondRowEnabled(context))
    }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.launcher_dock_second_row_title),
                color = LauncherColors.TextPrimary,
                fontSize = 16.sp,
            )
            Switch(
                checked = enabled,
                onCheckedChange = { active ->
                    enabled = active
                    LauncherAppConfigStore.setDockSecondRowEnabled(context, active)
                },
                colors = launcherSwitchColors(),
            )
        }
        Text(
            text = stringResource(R.string.launcher_dock_second_row_desc),
            color = LauncherColors.TextMuted,
            fontSize = 12.sp,
        )
    }
}

@Composable
private fun DockColumnsSlider() {
    val context = LocalContext.current
    val revision by LauncherAppConfigStore.dockColumnsRevisionFlow.collectAsStateWithLifecycle()
    var columns by remember(context, revision) {
        mutableFloatStateOf(LauncherAppConfigStore.dockColumns(context).toFloat())
    }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.launcher_dock_columns_title),
                color = LauncherColors.TextPrimary,
                fontSize = 16.sp,
            )
            Text(
                text = "${columns.roundToInt()}",
                color = LauncherColors.TextSecondary,
                fontSize = 16.sp,
            )
        }
        Text(
            text = stringResource(R.string.launcher_dock_columns_desc),
            color = LauncherColors.TextMuted,
            fontSize = 12.sp,
        )
        Slider(
            value = columns,
            onValueChange = { next ->
                columns = next
                LauncherAppConfigStore.setDockColumns(context, next.roundToInt())
            },
            valueRange = DOCK_COLUMNS_MIN.toFloat()..DOCK_COLUMNS_MAX.toFloat(),
            steps = DOCK_COLUMNS_MAX - DOCK_COLUMNS_MIN - 1,
            colors = SliderDefaults.colors(
                thumbColor = LauncherColors.AccentCyan,
                activeTrackColor = LauncherColors.AccentCyan,
                inactiveTrackColor = LauncherColors.TextMuted,
            ),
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
private fun AdasPanelToggle() {
    val context = LocalContext.current
    val revision by LauncherAppConfigStore.adasPanelVisibleRevisionFlow
        .collectAsStateWithLifecycle()
    val visible = remember(context, revision) {
        LauncherAppConfigStore.adasPanelVisible(context)
    }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        LauncherSettingsToggleRow(
            label = stringResource(R.string.launcher_adas_panel_title),
            active = visible,
            onClick = {
                LauncherAppConfigStore.setAdasPanelVisible(context, !visible)
            },
        )
        Text(
            text = stringResource(R.string.launcher_adas_panel_desc),
            color = LauncherColors.TextMuted,
            fontSize = 12.sp,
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
                LauncherAppConfigStore.setSpeedLimitWarningSoundEnabled(context, !enabled)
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
private fun TsrSystemToggle() {
    val context = LocalContext.current
    val revision by LauncherAppConfigStore.tsrSystemRevisionFlow.collectAsStateWithLifecycle()
    val enabled = remember(context, revision) {
        LauncherAppConfigStore.tsrSystemEnabled(context)
    }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        LauncherSettingsToggleRow(
            label = stringResource(R.string.launcher_tsr_system_title),
            active = enabled,
            onClick = {
                LauncherAppConfigStore.setTsrSystemEnabled(context, !enabled)
            },
        )
        Text(
            text = stringResource(R.string.launcher_tsr_system_desc),
            color = LauncherColors.TextMuted,
            fontSize = 12.sp,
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

@Composable
private fun HiddenAppsSettings() {
    val context = LocalContext.current
    var hiddenRevision by remember { mutableStateOf(0) }
    val hidden = remember(context, hiddenRevision) { LauncherAppConfigStore.hiddenPackages(context) }
    if (hidden.isNotEmpty()) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = "Скрытые приложения (${hidden.size})",
                color = LauncherColors.TextPrimary,
                fontSize = 16.sp,
            )
            Text(
                text = "Приложения, скрытые из рабочего стола и поиска",
                color = LauncherColors.TextMuted,
                fontSize = 12.sp,
            )
            TextButton(
                onClick = {
                    LauncherAppConfigStore.unhideAllPackages(context)
                    hiddenRevision++
                },
            ) {
                Text(
                    text = "Показать все скрытые приложения",
                    color = LauncherColors.AccentCyan,
                    fontSize = 13.sp,
                )
            }
        }
    }
}

@Composable
private fun TrunkLongPressToggle() {
    val context = LocalContext.current
    val revision by LauncherAppConfigStore.trunkLongPressRevisionFlow.collectAsStateWithLifecycle()
    val enabled = remember(context, revision) {
        LauncherAppConfigStore.trunkLongPressEnabled(context)
    }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        LauncherSettingsToggleRow(
            label = stringResource(R.string.launcher_trunk_long_press_enabled_title),
            active = enabled,
            onClick = {
                LauncherAppConfigStore.setTrunkLongPressEnabled(context, !enabled)
            },
        )
        Text(
            text = stringResource(R.string.launcher_trunk_long_press_enabled_desc),
            color = LauncherColors.TextMuted,
            fontSize = 12.sp,
        )
    }
}
