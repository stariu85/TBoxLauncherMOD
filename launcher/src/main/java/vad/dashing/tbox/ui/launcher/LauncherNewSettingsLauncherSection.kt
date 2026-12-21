package vad.dashing.tbox.ui.launcher

import android.Manifest
import android.app.Activity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import vad.dashing.tbox.LauncherHomeActivityHolder
import vad.dashing.tbox.R
import vad.dashing.tbox.SettingsManager
import vad.dashing.tbox.ui.rememberWrappedOnClick
import kotlin.math.roundToInt

internal const val NEW_SETTING_LAUNCHER_WINDOW_MANAGER_MODE = "launcher_window_manager_mode"
internal const val NEW_SETTING_LAUNCHER_FLOATING_HOME = "launcher_floating_home"
internal const val NEW_SETTING_LAUNCHER_FLOATING_HOME_SIZE = "launcher_floating_home_size"
internal const val NEW_SETTING_LAUNCHER_EDGE_GESTURES = "launcher_edge_gestures"
internal const val NEW_SETTING_LAUNCHER_UI_CLICK_SOUNDS = "launcher_ui_click_sounds"
internal const val NEW_SETTING_LAUNCHER_BOTTOM_BAR_HEIGHT = "launcher_bottom_bar_height"
internal const val NEW_SETTING_LAUNCHER_TOP_BAR_HEIGHT = "launcher_top_bar_height"
internal const val NEW_SETTING_LAUNCHER_CLIMATE_TEMP_COLOR_INDICATION = "launcher_climate_temp_color_indication"
internal const val NEW_SETTING_LAUNCHER_CLIMATE_CONTROLS_SCALE = "launcher_climate_controls_scale"
internal const val NEW_SETTING_LAUNCHER_DOCK_SECOND_ROW = "launcher_dock_second_row"
internal const val NEW_SETTING_LAUNCHER_DOCK_COLUMNS = "launcher_dock_columns"

internal const val NEW_SETTING_LAUNCHER_INTERFACE_STYLE = "launcher_interface_style"
internal const val NEW_SETTING_LAUNCHER_WALLPAPER_AMBILIGHT = "launcher_wallpaper_ambilight"
internal const val NEW_SETTING_LAUNCHER_FLOATING_CORNER_RADIUS = "launcher_floating_corner_radius"
internal const val NEW_SETTING_LAUNCHER_FLOATING_CORNERS = "launcher_floating_corners"
internal const val NEW_SETTING_LAUNCHER_FLOATING_CORNERS_GLES = "launcher_floating_corners_gles"
internal const val NEW_SETTING_LAUNCHER_PANEL_TRANSPARENCY_LIGHT = "launcher_panel_transparency_light"
internal const val NEW_SETTING_LAUNCHER_PANEL_TRANSPARENCY_DARK = "launcher_panel_transparency_dark"
internal const val NEW_SETTING_LAUNCHER_CONTENT_SATURATION_LIGHT = "launcher_content_saturation_light"
internal const val NEW_SETTING_LAUNCHER_CONTENT_SATURATION_DARK = "launcher_content_saturation_dark"
internal const val NEW_SETTING_LAUNCHER_WALLPAPER_ANIMATE_LIVE = "launcher_wallpaper_animate_live"
internal const val NEW_SETTING_LAUNCHER_DARK_THEME = "launcher_dark_theme"
internal const val NEW_SETTING_LAUNCHER_AUTO_THEME_SYSTEM = "launcher_auto_theme_system"
internal const val NEW_SETTING_LAUNCHER_AUTO_THEME_SOLAR = "launcher_auto_theme_solar"
internal const val NEW_SETTING_LAUNCHER_THEME_BUTTON_VISIBLE = "launcher_theme_button_visible"

private val LAUNCHER_THEME_NEW_SETTING_IDS = setOf(
    NEW_SETTING_LAUNCHER_INTERFACE_STYLE,
    NEW_SETTING_LAUNCHER_WALLPAPER_AMBILIGHT,
    NEW_SETTING_LAUNCHER_FLOATING_CORNER_RADIUS,
    NEW_SETTING_LAUNCHER_FLOATING_CORNERS,
    NEW_SETTING_LAUNCHER_FLOATING_CORNERS_GLES,
    NEW_SETTING_LAUNCHER_PANEL_TRANSPARENCY_LIGHT,
    NEW_SETTING_LAUNCHER_CONTENT_SATURATION_LIGHT,
    NEW_SETTING_LAUNCHER_PANEL_TRANSPARENCY_DARK,
    NEW_SETTING_LAUNCHER_CONTENT_SATURATION_DARK,
    NEW_SETTING_LAUNCHER_WALLPAPER_ANIMATE_LIVE,
    NEW_SETTING_LAUNCHER_DARK_THEME,
    NEW_SETTING_LAUNCHER_AUTO_THEME_SYSTEM,
    NEW_SETTING_LAUNCHER_AUTO_THEME_SOLAR,
    NEW_SETTING_LAUNCHER_THEME_BUTTON_VISIBLE,
)

private val LAUNCHER_NEW_SETTING_IDS = setOf(
    NEW_SETTING_LAUNCHER_WINDOW_MANAGER_MODE,
    NEW_SETTING_LAUNCHER_FLOATING_HOME,
    NEW_SETTING_LAUNCHER_FLOATING_HOME_SIZE,
    NEW_SETTING_LAUNCHER_EDGE_GESTURES,
    NEW_SETTING_LAUNCHER_UI_CLICK_SOUNDS,
    NEW_SETTING_LAUNCHER_BOTTOM_BAR_HEIGHT,
    NEW_SETTING_LAUNCHER_TOP_BAR_HEIGHT,
    NEW_SETTING_LAUNCHER_CLIMATE_TEMP_COLOR_INDICATION,
    NEW_SETTING_LAUNCHER_CLIMATE_CONTROLS_SCALE,
    NEW_SETTING_LAUNCHER_DOCK_SECOND_ROW,
    NEW_SETTING_LAUNCHER_DOCK_COLUMNS,
) + LAUNCHER_THEME_NEW_SETTING_IDS

internal fun isLauncherNewSettingId(settingId: String): Boolean =
    settingId in LAUNCHER_NEW_SETTING_IDS

@Composable
internal fun NewSettingsLauncherGeneralSection() {
    // 2, 25, 26, 27, 40
    NewSettingsSectionCard(compact = true) {
        RenderLauncherNewSetting(
            settingId = NEW_SETTING_LAUNCHER_WINDOW_MANAGER_MODE,
            showLocationContext = false,
        )
        RenderLauncherNewSetting(
            settingId = NEW_SETTING_LAUNCHER_FLOATING_HOME,
            showLocationContext = false,
        )
        RenderLauncherNewSetting(
            settingId = NEW_SETTING_LAUNCHER_FLOATING_HOME_SIZE,
            showLocationContext = false,
        )
        RenderLauncherNewSetting(
            settingId = NEW_SETTING_LAUNCHER_EDGE_GESTURES,
            showLocationContext = false,
        )
        RenderLauncherNewSetting(
            settingId = NEW_SETTING_LAUNCHER_UI_CLICK_SOUNDS,
            showLocationContext = false,
        )
    }

    // Top and bottom panel settings: 38, 35, 30, 31, 32, 33
    NewSettingsSubsectionHeader(
        title = stringResource(R.string.new_settings_launcher_bars_group),
    )

    NewSettingsSectionCard(compact = true) {
        RenderLauncherNewSetting(
            settingId = NEW_SETTING_LAUNCHER_BOTTOM_BAR_HEIGHT,
            showLocationContext = false,
        )
        RenderLauncherNewSetting(
            settingId = NEW_SETTING_LAUNCHER_TOP_BAR_HEIGHT,
            showLocationContext = false,
        )
        RenderLauncherNewSetting(
            settingId = NEW_SETTING_LAUNCHER_CLIMATE_TEMP_COLOR_INDICATION,
            showLocationContext = false,
        )
        RenderLauncherNewSetting(
            settingId = NEW_SETTING_LAUNCHER_CLIMATE_CONTROLS_SCALE,
            showLocationContext = false,
        )
        RenderLauncherNewSetting(
            settingId = NEW_SETTING_LAUNCHER_DOCK_SECOND_ROW,
            showLocationContext = false,
        )
        RenderLauncherNewSetting(
            settingId = NEW_SETTING_LAUNCHER_DOCK_COLUMNS,
            showLocationContext = false,
        )
    }
}

@Composable
internal fun NewSettingsLauncherThemeSection() {
    val context = LocalContext.current
    val floatingUiRevision by LauncherAppConfigStore.experimentalFloatingUiRevisionFlow
        .collectAsStateWithLifecycle()
    val isModernInterfaceStyle = remember(context, floatingUiRevision) {
        LauncherAppConfigStore.interfaceStyleMode(context) == InterfaceStyleMode.MODERN
    }

    // Appearance: 1, 9, 4, 2, 3, 10
    NewSettingsSectionCard(compact = true) {
        RenderLauncherNewSetting(
            settingId = NEW_SETTING_LAUNCHER_INTERFACE_STYLE,
            showLocationContext = false,
        )
        AnimatedVisibility(visible = !isModernInterfaceStyle) {
            RenderLauncherNewSetting(
                settingId = NEW_SETTING_LAUNCHER_WALLPAPER_AMBILIGHT,
                showLocationContext = false,
            )
        }
        AnimatedVisibility(visible = isModernInterfaceStyle) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(NewSettingsDesign.CardRowListSpacing),
            ) {
                RenderLauncherNewSetting(
                    settingId = NEW_SETTING_LAUNCHER_FLOATING_CORNER_RADIUS,
                    showLocationContext = false,
                )
                RenderLauncherNewSetting(
                    settingId = NEW_SETTING_LAUNCHER_FLOATING_CORNERS,
                    showLocationContext = false,
                )
                RenderLauncherNewSetting(
                    settingId = NEW_SETTING_LAUNCHER_FLOATING_CORNERS_GLES,
                    showLocationContext = false,
                )
                RenderLauncherNewSetting(
                    settingId = NEW_SETTING_LAUNCHER_PANEL_TRANSPARENCY_LIGHT,
                    showLocationContext = false,
                )
                RenderLauncherNewSetting(
                    settingId = NEW_SETTING_LAUNCHER_CONTENT_SATURATION_LIGHT,
                    showLocationContext = false,
                )
                RenderLauncherNewSetting(
                    settingId = NEW_SETTING_LAUNCHER_PANEL_TRANSPARENCY_DARK,
                    showLocationContext = false,
                )
                RenderLauncherNewSetting(
                    settingId = NEW_SETTING_LAUNCHER_CONTENT_SATURATION_DARK,
                    showLocationContext = false,
                )
            }
        }
        RenderLauncherNewSetting(
            settingId = NEW_SETTING_LAUNCHER_WALLPAPER_ANIMATE_LIVE,
            showLocationContext = false,
        )
    }

    // Theme subsection: 5, 6, 7, 8
    NewSettingsSubsectionHeader(
        title = stringResource(R.string.new_settings_launcher_theme_title),
    )

    NewSettingsSectionCard(compact = true) {
        RenderLauncherNewSetting(
            settingId = NEW_SETTING_LAUNCHER_DARK_THEME,
            showLocationContext = false,
        )
        RenderLauncherNewSetting(
            settingId = NEW_SETTING_LAUNCHER_AUTO_THEME_SYSTEM,
            showLocationContext = false,
        )
        RenderLauncherNewSetting(
            settingId = NEW_SETTING_LAUNCHER_AUTO_THEME_SOLAR,
            showLocationContext = false,
        )
        RenderLauncherNewSetting(
            settingId = NEW_SETTING_LAUNCHER_THEME_BUTTON_VISIBLE,
            showLocationContext = false,
        )
    }
}

@Composable
internal fun RenderLauncherNewSetting(
    settingId: String,
    showLocationContext: Boolean,
) {
    val context = LocalContext.current
    val subcategoryRes = if (settingId in LAUNCHER_THEME_NEW_SETTING_IDS) {
        R.string.new_settings_sub_launcher_theme
    } else {
        R.string.new_settings_sub_launcher_general
    }
    val locationPrefix = "${stringResource(R.string.new_settings_category_launcher)} • ${stringResource(subcategoryRes)}"

    fun descWithLocation(base: String? = null): String? = when {
        !showLocationContext -> base
        base.isNullOrBlank() -> locationPrefix
        else -> "$locationPrefix\n$base"
    }

    when (settingId) {
        // 2. Оконный менеджер
        NEW_SETTING_LAUNCHER_WINDOW_MANAGER_MODE -> {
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

            val options = listOf(
                NewSettingsOption(
                    value = WindowManagerMode.OVERLAY_LAYERS,
                    label = stringResource(R.string.launcher_window_manager_overlay),
                ),
                NewSettingsOption(
                    value = WindowManagerMode.VIRTUAL_DISPLAYS,
                    label = stringResource(R.string.launcher_window_manager_virtual_displays),
                ),
            )
            Column(modifier = Modifier.fillMaxWidth()) {
                NewSettingsOptionGroup(
                    title = stringResource(R.string.launcher_window_manager_title),
                    description = descWithLocation(stringResource(R.string.launcher_window_manager_desc)),
                    options = options,
                    selectedValue = mode,
                    settingId = settingId,
                    onSelect = { selected ->
                        LauncherAppConfigStore.setWindowManagerMode(context, selected)
                    },
                )
                AnimatedVisibility(visible = mode == WindowManagerMode.VIRTUAL_DISPLAYS) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(NewSettingsDesign.CardRowListSpacing),
                    ) {
                        if (fallbackActive) {
                            NewSettingsHelperText(
                                text = stringResource(R.string.launcher_vd_root_unavailable_warning),
                                color = NewSettingsDesign.WarningColor,
                            )
                        }
                        NewSettingsSliderRow(
                            label = stringResource(R.string.launcher_vd_default_ui_scale_title),
                            value = dpiPosition,
                            valueText = virtualDisplayDpiScaleWord(selectedDpi),
                            valueRange = 0f..dpiOptions.lastIndex.toFloat(),
                            steps = dpiOptions.size - 2,
                            description = stringResource(R.string.launcher_vd_default_ui_scale_desc),
                            onValueChange = { dpiPosition = it.roundToInt().toFloat() },
                            onValueChangeFinished = {
                                val index = dpiPosition.roundToInt().coerceIn(dpiOptions.indices)
                                LauncherAppConfigStore.setExperimentalVirtualDisplayDpi(
                                    context,
                                    dpiOptions[index],
                                )
                            },
                        )
                    }
                }
            }
        }

        // 25. Плавающая кнопка Домой
        NEW_SETTING_LAUNCHER_FLOATING_HOME -> {
            val rev by LauncherAppConfigStore.floatingHomeVisibleRevisionFlow
                .collectAsStateWithLifecycle()
            val visible = remember(context, rev) {
                LauncherAppConfigStore.floatingHomeVisible(context)
            }
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_floating_home_visible_title),
                description = descWithLocation(
                    stringResource(R.string.launcher_floating_home_visible_desc),
                ),
                active = visible,
                settingId = settingId,
                onClick = {
                    LauncherAppConfigStore.setFloatingHomeVisible(context, !visible)
                },
            )
        }

        // 26. Размер плавающей кнопки Домой
        NEW_SETTING_LAUNCHER_FLOATING_HOME_SIZE -> {
            val sizeRevision by LauncherAppConfigStore.floatingHomeSizeRevisionFlow
                .collectAsStateWithLifecycle()
            var sizeDp by remember(context, sizeRevision) {
                mutableFloatStateOf(LauncherAppConfigStore.floatingHomeSizeDp(context).toFloat())
            }
            NewSettingsSliderRow(
                label = stringResource(R.string.launcher_floating_home_size_title),
                value = sizeDp,
                valueText = "${sizeDp.roundToInt()} dp",
                valueRange = FLOATING_HOME_SIZE_MIN.toFloat()..FLOATING_HOME_SIZE_MAX.toFloat(),
                description = descWithLocation(
                    stringResource(R.string.launcher_floating_home_size_desc),
                ),
                settingId = settingId,
                onValueChange = { next ->
                    sizeDp = next
                    LauncherAppConfigStore.setFloatingHomeSizeDp(context, next.roundToInt())
                },
            )
        }

        // 27. Жесты по краям экрана
        NEW_SETTING_LAUNCHER_EDGE_GESTURES -> {
            val revision by LauncherAppConfigStore.edgeGesturesRevisionFlow
                .collectAsStateWithLifecycle()
            val enabled = remember(context, revision) {
                LauncherAppConfigStore.edgeGesturesEnabled(context)
            }
            var widthDp by remember(context, revision) {
                mutableFloatStateOf(LauncherAppConfigStore.edgeGesturesWidthDp(context).toFloat())
            }
            val topAction = remember(context, revision) {
                LauncherAppConfigStore.edgeGestureActionTop(context)
            }
            val leftAction = remember(context, revision) {
                LauncherAppConfigStore.edgeGestureActionLeft(context)
            }
            val rightAction = remember(context, revision) {
                LauncherAppConfigStore.edgeGestureActionRight(context)
            }
            val bottomAction = remember(context, revision) {
                LauncherAppConfigStore.edgeGestureActionBottom(context)
            }

            Column(modifier = Modifier.fillMaxWidth()) {
                NewSettingsToggleRow(
                    label = stringResource(R.string.launcher_edge_gestures_title),
                    description = descWithLocation(
                        stringResource(R.string.launcher_edge_gestures_desc),
                    ),
                    active = enabled,
                    settingId = settingId,
                    onClick = {
                        val next = !enabled
                        LauncherAppConfigStore.setEdgeGesturesEnabled(context, next)
                        if (next) {
                            LauncherEdgeGestureOverlay.ensureShowing(context)
                        } else {
                            LauncherEdgeGestureOverlay.hide()
                        }
                    },
                )
                AnimatedVisibility(visible = enabled) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(NewSettingsDesign.CardRowListSpacing),
                    ) {
                        NewSettingsSliderRow(
                            label = stringResource(R.string.launcher_edge_gestures_width),
                            value = widthDp,
                            valueText = "${widthDp.roundToInt()} dp",
                            valueRange = 5f..50f,
                            onValueChange = { widthDp = it },
                            onValueChangeFinished = {
                                LauncherAppConfigStore.setEdgeGesturesWidthDp(
                                    context,
                                    widthDp.roundToInt(),
                                )
                            },
                        )
                        NewSettingsEdgeGestureActionPickerRow(
                            title = stringResource(R.string.launcher_edge_gesture_top),
                            currentAction = topAction,
                            onSelectAction = {
                                LauncherAppConfigStore.setEdgeGestureActionTop(context, it)
                            },
                        )
                        NewSettingsEdgeGestureActionPickerRow(
                            title = stringResource(R.string.launcher_edge_gesture_left),
                            currentAction = leftAction,
                            onSelectAction = {
                                LauncherAppConfigStore.setEdgeGestureActionLeft(context, it)
                            },
                        )
                        NewSettingsEdgeGestureActionPickerRow(
                            title = stringResource(R.string.launcher_edge_gesture_right),
                            currentAction = rightAction,
                            onSelectAction = {
                                LauncherAppConfigStore.setEdgeGestureActionRight(context, it)
                            },
                        )
                        NewSettingsEdgeGestureActionPickerRow(
                            title = stringResource(R.string.launcher_edge_gesture_bottom),
                            currentAction = bottomAction,
                            onSelectAction = {
                                LauncherAppConfigStore.setEdgeGestureActionBottom(context, it)
                            },
                        )
                    }
                }
            }
        }

        // 40. Звук клика UI
        NEW_SETTING_LAUNCHER_UI_CLICK_SOUNDS -> {
            val settingsManager = remember(context) { SettingsManager(context) }
            val uiClickSoundsEnabled by settingsManager.uiClickSoundsEnabledFlow
                .collectAsStateWithLifecycle(initialValue = true)
            val clickSoundScope = rememberCoroutineScope()
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_vs_ui_click_sounds),
                description = descWithLocation(
                    stringResource(R.string.launcher_vs_ui_click_sounds_desc),
                ),
                active = uiClickSoundsEnabled,
                settingId = settingId,
                onClick = {
                    clickSoundScope.launch {
                        settingsManager.saveUiClickSoundsEnabled(!uiClickSoundsEnabled)
                    }
                },
            )
        }

        // 38. Высота нижней панели
        NEW_SETTING_LAUNCHER_BOTTOM_BAR_HEIGHT -> {
            val revision by LauncherAppConfigStore.bottomBarHeightRevisionFlow
                .collectAsStateWithLifecycle()
            var heightDp by remember(context, revision) {
                mutableFloatStateOf(LauncherAppConfigStore.bottomBarHeightDp(context).toFloat())
            }
            NewSettingsSliderRow(
                label = stringResource(R.string.launcher_bottom_bar_height_title),
                value = heightDp,
                valueText = "${heightDp.roundToInt()} dp",
                valueRange = BOTTOM_BAR_HEIGHT_MIN.toFloat()..BOTTOM_BAR_HEIGHT_MAX.toFloat(),
                description = descWithLocation(
                    stringResource(R.string.launcher_bottom_bar_height_desc),
                ),
                settingId = settingId,
                onValueChange = { next ->
                    heightDp = next
                    LauncherAppConfigStore.setBottomBarHeightDp(context, next.roundToInt())
                },
            )
        }

        // 35. Высота верхней панели
        NEW_SETTING_LAUNCHER_TOP_BAR_HEIGHT -> {
            val revision by LauncherAppConfigStore.topBarHeightRevisionFlow
                .collectAsStateWithLifecycle()
            var heightDp by remember(context, revision) {
                mutableFloatStateOf(LauncherAppConfigStore.topBarHeightDp(context).toFloat())
            }
            NewSettingsSliderRow(
                label = stringResource(R.string.launcher_top_bar_height_title),
                value = heightDp,
                valueText = "${heightDp.roundToInt()} dp",
                valueRange = TOP_BAR_HEIGHT_MIN.toFloat()..TOP_BAR_HEIGHT_MAX.toFloat(),
                description = descWithLocation(
                    stringResource(R.string.launcher_top_bar_height_desc),
                ),
                settingId = settingId,
                onValueChange = { next ->
                    heightDp = next
                    LauncherAppConfigStore.setTopBarHeightDp(context, next.roundToInt())
                },
            )
        }

        // 30. Цветовая индикация температуры ACC
        NEW_SETTING_LAUNCHER_CLIMATE_TEMP_COLOR_INDICATION -> {
            val revision by LauncherAppConfigStore.climateTempColorIndicationRevisionFlow
                .collectAsStateWithLifecycle()
            val enabled = remember(context, revision) {
                LauncherAppConfigStore.climateTempColorIndication(context)
            }
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_climate_temp_color_indication_title),
                description = descWithLocation(
                    stringResource(R.string.launcher_climate_temp_color_indication_desc),
                ),
                active = enabled,
                settingId = settingId,
                onClick = {
                    LauncherAppConfigStore.setClimateTempColorIndication(context, !enabled)
                },
            )
        }

        // 31. Размер кнопок климата
        NEW_SETTING_LAUNCHER_CLIMATE_CONTROLS_SCALE -> {
            val climateRevision by LauncherAppConfigStore.climateControlsRevisionFlow
                .collectAsStateWithLifecycle()
            var scale by remember(context, climateRevision) {
                mutableFloatStateOf(LauncherAppConfigStore.climateControlsScale(context))
            }
            NewSettingsSliderRow(
                label = stringResource(R.string.launcher_climate_scale_title),
                value = scale,
                valueText = "${(scale * 100f).roundToInt()}%",
                valueRange = CLIMATE_SCALE_MIN..CLIMATE_SCALE_MAX,
                description = descWithLocation(
                    stringResource(R.string.launcher_climate_scale_desc),
                ),
                settingId = settingId,
                onValueChange = { next ->
                    scale = next
                    LauncherAppConfigStore.setClimateControlsScale(context, next)
                },
            )
        }

        // 32. Второй ряд иконок в доке
        NEW_SETTING_LAUNCHER_DOCK_SECOND_ROW -> {
            val revision by LauncherAppConfigStore.dockSecondRowRevisionFlow
                .collectAsStateWithLifecycle()
            val enabled = remember(context, revision) {
                LauncherAppConfigStore.dockSecondRowEnabled(context)
            }
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_dock_second_row_title),
                description = descWithLocation(
                    stringResource(R.string.launcher_dock_second_row_desc),
                ),
                active = enabled,
                settingId = settingId,
                onClick = {
                    LauncherAppConfigStore.setDockSecondRowEnabled(context, !enabled)
                },
            )
        }

        // 33. Количество слотов в доке
        NEW_SETTING_LAUNCHER_DOCK_COLUMNS -> {
            val revision by LauncherAppConfigStore.dockColumnsRevisionFlow
                .collectAsStateWithLifecycle()
            var columns by remember(context, revision) {
                mutableFloatStateOf(LauncherAppConfigStore.dockColumns(context).toFloat())
            }
            NewSettingsSliderRow(
                label = stringResource(R.string.launcher_dock_columns_title),
                value = columns,
                valueText = "${columns.roundToInt()}",
                valueRange = DOCK_COLUMNS_MIN.toFloat()..DOCK_COLUMNS_MAX.toFloat(),
                steps = DOCK_COLUMNS_MAX - DOCK_COLUMNS_MIN - 1,
                description = descWithLocation(
                    stringResource(R.string.launcher_dock_columns_desc),
                ),
                settingId = settingId,
                onValueChange = { next ->
                    columns = next
                    LauncherAppConfigStore.setDockColumns(context, next.roundToInt())
                },
            )
        }

        // Тема 1. Стиль интерфейса
        NEW_SETTING_LAUNCHER_INTERFACE_STYLE -> {
            val floatingUiRevision by LauncherAppConfigStore.experimentalFloatingUiRevisionFlow
                .collectAsStateWithLifecycle()
            val mode = remember(context, floatingUiRevision) {
                LauncherAppConfigStore.interfaceStyleMode(context)
            }
            val options = listOf(
                NewSettingsOption(
                    value = InterfaceStyleMode.CLASSIC,
                    label = stringResource(R.string.launcher_interface_style_classic),
                ),
                NewSettingsOption(
                    value = InterfaceStyleMode.MODERN,
                    label = stringResource(R.string.launcher_interface_style_modern),
                ),
            )
            NewSettingsOptionGroup(
                title = stringResource(R.string.launcher_interface_style_title),
                description = descWithLocation(stringResource(R.string.launcher_interface_style_desc)),
                options = options,
                selectedValue = mode,
                singleRowSegmented = true,
                settingId = settingId,
                onSelect = { nextMode ->
                    LauncherAppConfigStore.setInterfaceStyleMode(context, nextMode)
                },
            )
        }

        // Тема 9. Подсветка панелей фоном
        NEW_SETTING_LAUNCHER_WALLPAPER_AMBILIGHT -> {
            val ambilightRevision by LauncherAppConfigStore.wallpaperAmbilightRevisionFlow
                .collectAsStateWithLifecycle()
            val ambilightMode = remember(context, ambilightRevision) {
                LauncherAppConfigStore.wallpaperAmbilightMode(context)
            }
            val ambilightEnabled = ambilightMode != WallpaperAmbilightMode.OFF
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_vs_ambilight_title),
                description = descWithLocation(stringResource(R.string.launcher_vs_ambilight_desc)),
                active = ambilightEnabled,
                settingId = settingId,
                onClick = {
                    val next = if (ambilightEnabled) {
                        WallpaperAmbilightMode.OFF
                    } else {
                        WallpaperAmbilightMode.EDGE_GRADIENT
                    }
                    LauncherAppConfigStore.setWallpaperAmbilightMode(context, next)
                },
            )
        }

        // Тема 4а. Радиус скругления углов окон и зоны ADAS
        NEW_SETTING_LAUNCHER_FLOATING_CORNER_RADIUS -> {
            val cornerRadiusRevision by LauncherAppConfigStore.floatingUiCornerRadiusRevisionFlow
                .collectAsStateWithLifecycle()
            var cornerRadiusDp by remember(context, cornerRadiusRevision) {
                mutableFloatStateOf(
                    LauncherAppConfigStore.floatingUiCornerRadiusDp(context).toFloat(),
                )
            }
            NewSettingsSliderRow(
                label = stringResource(R.string.launcher_floating_ui_corner_radius_title),
                value = cornerRadiusDp,
                valueText = "${cornerRadiusDp.roundToInt()}dp",
                valueRange = FLOATING_CARD_CORNER_RADIUS_MIN.toFloat()..
                    FLOATING_CARD_CORNER_RADIUS_MAX.toFloat(),
                steps = FLOATING_CARD_CORNER_RADIUS_MAX - FLOATING_CARD_CORNER_RADIUS_MIN - 1,
                description = descWithLocation(
                    stringResource(R.string.launcher_floating_ui_corner_radius_desc),
                ),
                settingId = settingId,
                onValueChange = { next ->
                    val snapped = normalizeFloatingCardCornerRadius(next.roundToInt())
                    cornerRadiusDp = snapped.toFloat()
                    LauncherAppConfigStore.setFloatingUiCornerRadiusDp(context, snapped)
                },
                onValueChangeFinished = {
                    LauncherAppConfigStore.setFloatingUiCornerRadiusDp(
                        context,
                        normalizeFloatingCardCornerRadius(cornerRadiusDp.roundToInt()),
                    )
                },
            )
        }

        // Тема 4. Скругление углов окон (оверлей)
        NEW_SETTING_LAUNCHER_FLOATING_CORNERS -> {
            val overlayCornersRevision by LauncherAppConfigStore.experimentalFloatingCornersOverlayRevisionFlow
                .collectAsStateWithLifecycle()
            val overlayCornersEnabled = remember(context, overlayCornersRevision) {
                LauncherAppConfigStore.experimentalFloatingCornersOverlay(context)
            }
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_floating_ui_corners_title),
                description = descWithLocation(stringResource(R.string.launcher_floating_ui_corners_desc)),
                active = overlayCornersEnabled,
                settingId = settingId,
                onClick = {
                    LauncherAppConfigStore.setExperimentalFloatingCornersOverlay(
                        context,
                        !overlayCornersEnabled,
                    )
                },
            )
        }

        // Тема 4б. Скругление углов окон (GLES2-шейдер)
        NEW_SETTING_LAUNCHER_FLOATING_CORNERS_GLES -> {
            val glesCornersRevision by LauncherAppConfigStore.experimentalFloatingCornersGlesRevisionFlow
                .collectAsStateWithLifecycle()
            val glesCornersEnabled = remember(context, glesCornersRevision) {
                LauncherAppConfigStore.experimentalFloatingCornersGles(context)
            }
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_vs_exp_floating_corners_gles_title),
                description = descWithLocation(
                    stringResource(R.string.launcher_vs_exp_floating_corners_gles_desc),
                ),
                active = glesCornersEnabled,
                settingId = settingId,
                onClick = {
                    LauncherAppConfigStore.setExperimentalFloatingCornersGles(
                        context,
                        !glesCornersEnabled,
                    )
                },
            )
        }

        // Тема 2. Прозрачность панелей (светлая тема)
        NEW_SETTING_LAUNCHER_PANEL_TRANSPARENCY_LIGHT -> {
            val transparencyRevision by LauncherAppConfigStore.floatingUiPanelTransparencyRevisionFlow
                .collectAsStateWithLifecycle()
            var lightTransparency by remember(context, transparencyRevision) {
                mutableFloatStateOf(
                    LauncherAppConfigStore.floatingUiPanelTransparencyLight(context).toFloat(),
                )
            }
            NewSettingsSliderRow(
                label = stringResource(R.string.launcher_floating_ui_panel_transparency_light_title),
                value = lightTransparency,
                valueText = "${lightTransparency.roundToInt()}%",
                valueRange = FLOATING_PANEL_TRANSPARENCY_MIN.toFloat()..
                    FLOATING_PANEL_TRANSPARENCY_MAX.toFloat(),
                steps = FLOATING_PANEL_TRANSPARENCY_MAX - FLOATING_PANEL_TRANSPARENCY_MIN - 1,
                description = descWithLocation(
                    stringResource(R.string.launcher_floating_ui_panel_transparency_desc),
                ),
                settingId = settingId,
                onValueChange = { next ->
                    val snapped = normalizeFloatingPanelTransparency(next.roundToInt())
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
        }

        // Тема 3. Прозрачность панелей (тёмная тема)
        NEW_SETTING_LAUNCHER_PANEL_TRANSPARENCY_DARK -> {
            val transparencyRevision by LauncherAppConfigStore.floatingUiPanelTransparencyRevisionFlow
                .collectAsStateWithLifecycle()
            var darkTransparency by remember(context, transparencyRevision) {
                mutableFloatStateOf(
                    LauncherAppConfigStore.floatingUiPanelTransparencyDark(context).toFloat(),
                )
            }
            NewSettingsSliderRow(
                label = stringResource(R.string.launcher_floating_ui_panel_transparency_dark_title),
                value = darkTransparency,
                valueText = "${darkTransparency.roundToInt()}%",
                valueRange = FLOATING_PANEL_TRANSPARENCY_MIN.toFloat()..
                    FLOATING_PANEL_TRANSPARENCY_MAX.toFloat(),
                steps = FLOATING_PANEL_TRANSPARENCY_MAX - FLOATING_PANEL_TRANSPARENCY_MIN - 1,
                description = descWithLocation(
                    stringResource(R.string.launcher_floating_ui_panel_transparency_desc),
                ),
                settingId = settingId,
                onValueChange = { next ->
                    val snapped = normalizeFloatingPanelTransparency(next.roundToInt())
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
        }

        NEW_SETTING_LAUNCHER_CONTENT_SATURATION_LIGHT -> {
            val saturationRevision by LauncherAppConfigStore.contentSaturationRevisionFlow
                .collectAsStateWithLifecycle()
            var lightSaturation by remember(context, saturationRevision) {
                mutableFloatStateOf(LauncherAppConfigStore.contentSaturationLight(context).toFloat())
            }
            NewSettingsSliderRow(
                label = stringResource(R.string.launcher_content_saturation_light_title),
                value = lightSaturation,
                valueText = "${lightSaturation.roundToInt()}%",
                valueRange = CONTENT_SATURATION_MIN.toFloat()..CONTENT_SATURATION_MAX.toFloat(),
                steps = CONTENT_SATURATION_MAX - CONTENT_SATURATION_MIN - 1,
                description = descWithLocation(stringResource(R.string.launcher_content_saturation_desc)),
                settingId = settingId,
                onValueChange = { next ->
                    val snapped = normalizeContentSaturation(next.roundToInt())
                    lightSaturation = snapped.toFloat()
                    LauncherAppConfigStore.setContentSaturationLight(context, snapped)
                },
                onValueChangeFinished = {
                    LauncherAppConfigStore.setContentSaturationLight(
                        context,
                        normalizeContentSaturation(lightSaturation.roundToInt()),
                    )
                },
            )
        }

        NEW_SETTING_LAUNCHER_CONTENT_SATURATION_DARK -> {
            val saturationRevision by LauncherAppConfigStore.contentSaturationRevisionFlow
                .collectAsStateWithLifecycle()
            var darkSaturation by remember(context, saturationRevision) {
                mutableFloatStateOf(LauncherAppConfigStore.contentSaturationDark(context).toFloat())
            }
            NewSettingsSliderRow(
                label = stringResource(R.string.launcher_content_saturation_dark_title),
                value = darkSaturation,
                valueText = "${darkSaturation.roundToInt()}%",
                valueRange = CONTENT_SATURATION_MIN.toFloat()..CONTENT_SATURATION_MAX.toFloat(),
                steps = CONTENT_SATURATION_MAX - CONTENT_SATURATION_MIN - 1,
                description = descWithLocation(stringResource(R.string.launcher_content_saturation_desc)),
                settingId = settingId,
                onValueChange = { next ->
                    val snapped = normalizeContentSaturation(next.roundToInt())
                    darkSaturation = snapped.toFloat()
                    LauncherAppConfigStore.setContentSaturationDark(context, snapped)
                },
                onValueChangeFinished = {
                    LauncherAppConfigStore.setContentSaturationDark(
                        context,
                        normalizeContentSaturation(darkSaturation.roundToInt()),
                    )
                },
            )
        }

        // Тема 10. Анимация прозрачности/подсветки при живых обоях + Качество анимации
        NEW_SETTING_LAUNCHER_WALLPAPER_ANIMATE_LIVE -> {
            val floatingUiRevision by LauncherAppConfigStore.experimentalFloatingUiRevisionFlow
                .collectAsStateWithLifecycle()
            val isModernInterfaceStyle = remember(context, floatingUiRevision) {
                LauncherAppConfigStore.interfaceStyleMode(context) == InterfaceStyleMode.MODERN
            }
            val ambilightRevision by LauncherAppConfigStore.wallpaperAmbilightRevisionFlow
                .collectAsStateWithLifecycle()
            val animateLive = remember(context, ambilightRevision) {
                LauncherAppConfigStore.wallpaperAmbilightAnimateLive(context)
            }
            val liveFps = remember(context, ambilightRevision) {
                LauncherAppConfigStore.wallpaperAmbilightAnimateLiveFps(context)
            }
            val fpsOptions = WALLPAPER_AMBILIGHT_LIVE_FPS_OPTIONS
            var fpsIndex by remember(context, ambilightRevision) {
                mutableFloatStateOf(fpsOptions.indexOf(liveFps).coerceAtLeast(0).toFloat())
            }
            val selectedFps = fpsOptions[fpsIndex.roundToInt().coerceIn(fpsOptions.indices)]
            val qualityText = when (selectedFps) {
                4 -> stringResource(R.string.new_settings_launcher_anim_quality_low)
                15 -> stringResource(R.string.new_settings_launcher_anim_quality_high)
                else -> stringResource(R.string.new_settings_launcher_anim_quality_medium)
            }

            Column(modifier = Modifier.fillMaxWidth()) {
                NewSettingsToggleRow(
                    label = stringResource(
                        if (isModernInterfaceStyle) {
                            R.string.launcher_vs_panel_transparency_animate_live_title
                        } else {
                            R.string.launcher_vs_ambilight_animate_live_title
                        },
                    ),
                    description = descWithLocation(
                        stringResource(
                            if (isModernInterfaceStyle) {
                                R.string.launcher_vs_panel_transparency_animate_live_desc
                            } else {
                                R.string.launcher_vs_ambilight_animate_live_desc
                            },
                        ),
                    ),
                    active = animateLive,
                    settingId = settingId,
                    onClick = {
                        LauncherAppConfigStore.setWallpaperAmbilightAnimateLive(context, !animateLive)
                    },
                )
                AnimatedVisibility(visible = animateLive) {
                    NewSettingsSliderRow(
                        label = stringResource(R.string.new_settings_launcher_anim_quality_title),
                        value = fpsIndex,
                        valueText = qualityText,
                        valueRange = 0f..fpsOptions.lastIndex.toFloat(),
                        steps = fpsOptions.size - 2,
                        description = stringResource(R.string.new_settings_launcher_anim_quality_desc),
                        onValueChange = { next ->
                            val snappedIndex = next.roundToInt().coerceIn(fpsOptions.indices)
                            fpsIndex = snappedIndex.toFloat()
                        },
                        onValueChangeFinished = {
                            val snappedIndex = fpsIndex.roundToInt().coerceIn(fpsOptions.indices)
                            LauncherAppConfigStore.setWallpaperAmbilightAnimateLiveFps(
                                context,
                                fpsOptions[snappedIndex],
                            )
                        },
                    )
                }
            }
        }

        // Тема 5. Тёмная тема лаунчера
        NEW_SETTING_LAUNCHER_DARK_THEME -> {
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_vs_dark_theme),
                description = descWithLocation(),
                active = LauncherThemeState.darkTheme,
                enabled = !LauncherThemeState.autoThemeSolarEnabled,
                settingId = settingId,
                onClick = {
                    LauncherThemeState.setDarkTheme(context, !LauncherThemeState.darkTheme)
                },
            )
        }

        // Тема 6. Автоматически по системе
        NEW_SETTING_LAUNCHER_AUTO_THEME_SYSTEM -> {
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_vs_auto_theme_system),
                description = descWithLocation(
                    stringResource(R.string.launcher_vs_auto_theme_system_desc),
                ),
                active = LauncherThemeState.autoThemeSystemEnabled,
                settingId = settingId,
                onClick = {
                    LauncherThemeState.setAutoThemeSystemEnabled(
                        context,
                        !LauncherThemeState.autoThemeSystemEnabled,
                    )
                },
            )
        }

        // Тема 7. Авто-тема по восходу/закату (GPS)
        NEW_SETTING_LAUNCHER_AUTO_THEME_SOLAR -> {
            val solarDaytime = rememberSolarDaytimeState()
            LaunchedEffect(solarDaytime, LauncherThemeState.autoThemeSolarEnabled) {
                if (LauncherThemeState.autoThemeSolarEnabled && (solarDaytime != null)) {
                    LauncherThemeState.setDarkTheme(context, !solarDaytime)
                }
            }
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_vs_auto_theme_solar),
                description = descWithLocation(
                    stringResource(R.string.launcher_vs_auto_theme_solar_desc),
                ),
                active = LauncherThemeState.autoThemeSolarEnabled,
                settingId = settingId,
                onClick = {
                    val next = !LauncherThemeState.autoThemeSolarEnabled
                    if (next && !hasLocationPermission(context)) {
                        val activity = LauncherHomeActivityHolder.instance ?: (context as? Activity)
                        if (activity != null) {
                            ActivityCompat.requestPermissions(
                                activity,
                                arrayOf(
                                    Manifest.permission.ACCESS_FINE_LOCATION,
                                    Manifest.permission.ACCESS_COARSE_LOCATION,
                                ),
                                0,
                            )
                        }
                    }
                    LauncherThemeState.setAutoThemeSolarEnabled(context, next)
                },
            )
        }

        // Тема 8. Кнопка смены темы в левом углу
        NEW_SETTING_LAUNCHER_THEME_BUTTON_VISIBLE -> {
            NewSettingsToggleRow(
                label = stringResource(R.string.launcher_vs_theme_button_visible_title),
                description = descWithLocation(
                    stringResource(R.string.launcher_vs_theme_button_visible_desc),
                ),
                active = LauncherThemeState.themeButtonVisible,
                settingId = settingId,
                onClick = {
                    LauncherThemeState.setThemeButtonVisible(
                        context,
                        !LauncherThemeState.themeButtonVisible,
                    )
                },
            )
        }
    }
}

@Composable
private fun NewSettingsEdgeGestureActionPickerRow(
    title: String,
    currentAction: String,
    onSelectAction: (String) -> Unit,
) {
    val context = LocalContext.current
    var showPickerDialog by remember { mutableStateOf(false) }

    val labelShade = stringResource(R.string.launcher_edge_action_shade)
    val labelNone = stringResource(R.string.launcher_edge_action_none)
    val labelHome = stringResource(R.string.launcher_edge_action_home)
    val labelBack = stringResource(R.string.launcher_edge_action_back)
    val labelUndo = stringResource(R.string.launcher_edge_action_previous_app)
    val labelClose = stringResource(R.string.launcher_edge_action_close_all)
    val labelScreenOff = stringResource(R.string.top_shade_tile_screen_off)
    val shortcutFormat = stringResource(R.string.launcher_edge_action_shortcut)
    val splitFormat = stringResource(R.string.launcher_edge_action_split)

    val builtInActions = remember(
        labelShade,
        labelNone,
        labelHome,
        labelBack,
        labelUndo,
        labelClose,
        labelScreenOff,
    ) {
        listOf(
            EDGE_GESTURE_ACTION_SHADE to labelShade,
            EDGE_GESTURE_ACTION_NONE to labelNone,
            EDGE_GESTURE_ACTION_HOME to labelHome,
            EDGE_GESTURE_ACTION_BACK to labelBack,
            EDGE_GESTURE_ACTION_PREVIOUS_APP to labelUndo,
            EDGE_GESTURE_ACTION_CLOSE_ALL to labelClose,
            EDGE_GESTURE_ACTION_SCREEN_OFF to labelScreenOff,
        )
    }

    val desktopActions by produceState<List<Pair<String, String>>>(
        initialValue = emptyList(),
        key1 = context,
        key2 = shortcutFormat,
        key3 = splitFormat,
    ) {
        value = withContext(Dispatchers.IO) {
            val desktopItems = LauncherHomeStore.loadAllPagesItems(context)
            val presets = LauncherSplitPresetStore.loadPresets(context)
            val destPresets = LauncherDestinationPresetStore.loadPresets(context).associateBy { it.id }
            val phonePresets = LauncherPhonePresetStore.loadPresets(context).associateBy { it.id }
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
                        val preset = presets.firstOrNull { it.id == item.presetId } ?: return@mapNotNull null
                        preset.name.ifBlank { null }
                            ?: String.format(splitFormat, item.presetId)
                    }
                    is LauncherHomeItem.Destination -> {
                        item.presetId?.let { destPresets[it]?.title } ?: item.title
                    }
                    is LauncherHomeItem.PhoneContact -> {
                        phonePresets[item.presetId]?.name ?: item.name
                    }
                    is LauncherHomeItem.TbmAutomation -> {
                        item.automationName.ifBlank { "TBM: ${item.automationId}" }
                    }
                    is LauncherHomeItem.CustomWidget -> return@mapNotNull null
                    is LauncherHomeItem.ProgramWindow -> return@mapNotNull null
                }
                key to String.format(shortcutFormat, label)
            }
        }
    }

    val allOptions = remember(builtInActions, desktopActions) {
        builtInActions + desktopActions
    }
    val selectedOption = remember(currentAction, allOptions) {
        allOptions.firstOrNull { it.first == currentAction || currentAction.startsWith(it.first) }
    }
    val currentLabel = selectedOption?.second ?: labelNone

    NewSettingsValueRow(
        label = title,
        value = currentLabel,
        accentValue = (selectedOption?.first ?: EDGE_GESTURE_ACTION_NONE) != EDGE_GESTURE_ACTION_NONE,
        onClick = { showPickerDialog = true },
    )

    if (showPickerDialog) {
        LauncherDarkAlertDialog(
            onDismissRequest = { showPickerDialog = false },
            title = {
                Text(
                    text = title,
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
                    verticalArrangement = Arrangement.spacedBy(NewSettingsDesign.CardRowListSpacing),
                ) {
                    allOptions.forEach { (actionKey, label) ->
                        val isSelected = selectedOption?.first == actionKey
                        val wrappedSelectClick = rememberWrappedOnClick {
                            showPickerDialog = false
                            onSelectAction(actionKey)
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(NewSettingsDesign.ControlRowCornerRadius))
                                .background(
                                    if (isSelected) NewSettingsDesign.SelectedTintColor
                                    else NewSettingsDesign.resolvedSurfaceColor(),
                                )
                                .clickable(onClick = wrappedSelectClick)
                                .padding(
                                    horizontal = NewSettingsDesign.ControlRowPaddingHorizontal,
                                    vertical = NewSettingsDesign.ControlRowPaddingVertical,
                                ),
                        ) {
                            Text(
                                text = label,
                                color = if (isSelected) {
                                    NewSettingsDesign.AccentColor
                                } else {
                                    NewSettingsDesign.TextPrimaryColor
                                },
                                fontSize = NewSettingsDesign.OptionChipTextSize,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = rememberWrappedOnClick { showPickerDialog = false },
                ) {
                    Text(
                        text = stringResource(R.string.action_close),
                        color = NewSettingsDesign.AccentColor,
                    )
                }
            },
        )
    }
}
