package vad.dashing.tbox.ui.launcher

import android.content.Context
import android.graphics.PixelFormat
import android.os.Build
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.WindowManager
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import vad.dashing.tbox.LauncherHomeActivity
import vad.dashing.tbox.LauncherHomeActivityHolder
import vad.dashing.tbox.R
import vad.dashing.tbox.ui.MyLifecycleOwner
import vad.dashing.tbox.ui.ProvideUiClickSounds
import vad.dashing.tbox.ui.theme.TboxAppTheme

internal data class LauncherTopBarItemDescriptor(
    val id: String,
    val title: String,
    val isButton: Boolean,
    val iconRes: Int? = null,
    val titleRes: Int? = null,
)

internal object LauncherTopBarDescriptors {
    val ALL_INDICATORS = listOf(
        LauncherTopBarItemDescriptor("time", "Время", isButton = false, iconRes = R.drawable.ic_launcher_trip_duration),
        LauncherTopBarItemDescriptor("date", "Дата и день недели", isButton = false, iconRes = R.drawable.ic_notification),
        LauncherTopBarItemDescriptor("connectivity", "Индикаторы связи", isButton = false, iconRes = R.drawable.ic_launcher_bluetooth),
        LauncherTopBarItemDescriptor("temp", "Температура снаружи", isButton = false, iconRes = R.drawable.ic_launcher_temp_up),
        LauncherTopBarItemDescriptor("inside_temp", "Температура в салоне", isButton = false, iconRes = R.drawable.ic_launcher_temp_down),
        LauncherTopBarItemDescriptor("combined_temp", "Температура внутри / снаружи", isButton = false, iconRes = R.drawable.ic_launcher_temp_combined),
        LauncherTopBarItemDescriptor("engine_temp", "Температура двигателя", isButton = false, iconRes = R.drawable.ic_launcher_engine_temp),
        LauncherTopBarItemDescriptor("gearbox_temp", "Температура коробки передач", isButton = false, iconRes = R.drawable.ic_launcher_gearbox_temp),
        LauncherTopBarItemDescriptor("manual_gear", "Передача МКПП (эксперимент)", isButton = false, iconRes = R.drawable.ic_launcher_gearbox_temp, titleRes = R.string.launcher_top_bar_manual_gear_title),
        LauncherTopBarItemDescriptor("fuel", "Бензин / Запас хода", isButton = false, iconRes = R.drawable.ic_launcher_fuel),
        LauncherTopBarItemDescriptor("avg_fuel", "Средний расход", isButton = false, iconRes = R.drawable.ic_launcher_fuel_drop),
        LauncherTopBarItemDescriptor("instant_fuel", "Моментальный расход", isButton = false, iconRes = R.drawable.ic_launcher_fuel_drops),
        LauncherTopBarItemDescriptor("trip_cost", "Стоимость поездки", isButton = false, iconRes = R.drawable.ic_launcher_trip_cost),
        LauncherTopBarItemDescriptor("trip_duration", "Время поездки", isButton = false, iconRes = R.drawable.ic_launcher_trip_duration),
        LauncherTopBarItemDescriptor("trip_distance", "Пробег", isButton = false, iconRes = R.drawable.ic_launcher_trip_distance),
        LauncherTopBarItemDescriptor("air_quality", "Качество воздуха (PM 2.5)", isButton = false, iconRes = R.drawable.ic_launcher_leaf),
        LauncherTopBarItemDescriptor("voltage", "Вольтаж АКБ", isButton = false, iconRes = R.drawable.ic_launcher_battery),
        LauncherTopBarItemDescriptor("cpu", "Нагрузка на ЦП", isButton = false, iconRes = R.drawable.ic_launcher_cpu),
        LauncherTopBarItemDescriptor("ram", "Оперативная память", isButton = false, iconRes = R.drawable.ic_launcher_ram),
        LauncherTopBarItemDescriptor("gps", "Спутники / Геопозиция", isButton = false, iconRes = R.drawable.ic_launcher_satellite),
        LauncherTopBarItemDescriptor("maintenance", "Пробег до ТО", isButton = false, iconRes = R.drawable.ic_launcher_maintenance),
        LauncherTopBarItemDescriptor("vehicle_status", "Статус авто", isButton = false, iconRes = R.drawable.ic_launcher_vehicle_status),
        LauncherTopBarItemDescriptor("camd_rec", "Видеорегистратор", isButton = false, iconRes = R.drawable.ic_camd_rec_active),
        LauncherTopBarItemDescriptor("active_profile", "Активный профиль", isButton = false, iconRes = R.drawable.ic_seat_memory_profile),
    )

    val ALL_BUTTONS = listOf(
        LauncherTopBarItemDescriptor("headlights", "Переключатель фар", isButton = true, iconRes = R.drawable.ic_widget_headlights),
        LauncherTopBarItemDescriptor("trunk", "Багажник (двойной тап)", isButton = true, iconRes = R.drawable.ic_launcher_trunk),
        LauncherTopBarItemDescriptor("hdc", "Помощь на спуске", isButton = true, iconRes = R.drawable.ic_launcher_hdc),
        LauncherTopBarItemDescriptor("theme", "Тема (День/Ночь)", isButton = true, iconRes = R.drawable.ic_theme_sun),
        LauncherTopBarItemDescriptor("mirrors", "Складывание зеркал", isButton = true, iconRes = R.drawable.ic_launcher_mirror),
        LauncherTopBarItemDescriptor("autohold", "Auto Hold", isButton = true),
        LauncherTopBarItemDescriptor("pdc", "Парктроники", isButton = true, iconRes = R.drawable.ic_widget_parking_radar),
        LauncherTopBarItemDescriptor("rear_fog", "Задняя ПТФ", isButton = true, iconRes = R.drawable.ic_launcher_rear_fog),
        LauncherTopBarItemDescriptor("esc_off", "ESP Стабилизация", isButton = true, iconRes = R.drawable.ic_esp_icon),
        LauncherTopBarItemDescriptor("avm", "Камеры 360", isButton = true, iconRes = R.drawable.ic_launcher_avm),
        LauncherTopBarItemDescriptor("screen_off", "Экран выкл", isButton = true, iconRes = R.drawable.ic_widget_screen_off),
        LauncherTopBarItemDescriptor("spacer", "Разделитель", isButton = true),
        LauncherTopBarItemDescriptor("spacer_small", "Разделитель малый", isButton = true),
    )
}

/**
 * System overlay window for the top status bar item selection menu.
 */
internal object LauncherTopBarPickerOverlayWindow {
    private const val TAG = "LauncherTopBarPickerOverlay"

    val isShowingState = androidx.compose.runtime.mutableStateOf(false)

    @Volatile
    private var composeView: ComposeView? = null
    private var lifecycleOwner: MyLifecycleOwner? = null
    private var windowManager: WindowManager? = null
    private var dismissCallback: (() -> Unit)? = null

    fun isShowing(): Boolean = composeView != null

    fun show(
        context: Context,
        topBarHeightDp: Int,
        onSelectItem: (String) -> Unit,
        onDismiss: () -> Unit,
    ): Boolean {
        hide()
        val activity = LauncherHomeActivityHolder.instance ?: (context as? LauncherHomeActivity)
            ?: return false
        if (activity.isFinishing || activity.isDestroyed) return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(activity)) {
            Log.w(TAG, "SYSTEM_ALERT_WINDOW is not granted")
            return false
        }

        val owner = MyLifecycleOwner().also {
            it.setCurrentState(Lifecycle.State.CREATED)
            it.setCurrentState(Lifecycle.State.STARTED)
            it.setCurrentState(Lifecycle.State.RESUMED)
        }
        val wm = activity.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val metrics = activity.resources.displayMetrics
        val density = metrics.density
        val topOffsetPx = ((topBarHeightDp + 50) * density).toInt()
        val pickerWidthPx = ((750 * density).toInt()).coerceAtMost(metrics.widthPixels - (32 * density).toInt())
        val maxMenuHeightPx = (metrics.heightPixels - topOffsetPx - (16 * density).toInt())
            .coerceAtLeast((240 * density).toInt())
        val maxMenuHeightDp = (maxMenuHeightPx / density).dp

        val params = WindowManager.LayoutParams(
            pickerWidthPx,
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
            WindowManager.LayoutParams.FLAG_DIM_BEHIND or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = topOffsetPx
            dimAmount = 0.40f
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
        }

        val dismiss = {
            onDismiss()
            hide()
        }

        val activeItems = LauncherAppConfigStore.topBarItems(activity) + LauncherAppConfigStore.topBarRightItems(activity)

        val view = ComposeView(activity).apply {
            isFocusable = true
            isFocusableInTouchMode = true
            setOnKeyListener { _, keyCode, event ->
                if (keyCode != KeyEvent.KEYCODE_BACK) return@setOnKeyListener false
                if (event.action == KeyEvent.ACTION_UP) dismiss()
                true
            }
            setOnTouchListener { _, event ->
                if (event.action == MotionEvent.ACTION_OUTSIDE) {
                    dismiss()
                    true
                } else {
                    false
                }
            }
            setViewTreeLifecycleOwner(owner)
            setViewTreeSavedStateRegistryOwner(owner)
            setViewTreeViewModelStoreOwner(activity)
            setContent {
                ProvideUiClickSounds {
                    val isDark = LauncherThemeState.darkTheme
                    TboxAppTheme(theme = if (isDark) 2 else 1) {
                        LauncherTopBarPickerContent(
                            activeItems = activeItems,
                            maxHeight = maxMenuHeightDp,
                            onSelectItem = { itemId ->
                                onSelectItem(itemId)
                                dismiss()
                            },
                            onDismiss = dismiss,
                        )
                    }
                }
            }
        }

        return runCatching {
            lifecycleOwner = owner
            windowManager = wm
            dismissCallback = onDismiss
            wm.addView(view, params)
            composeView = view
            view.requestFocus()
            runCatching { LauncherOverlayBar.bringToFront() }
            runCatching { LauncherEdgeGestureOverlay.bringToFront() }
            isShowingState.value = true
            LauncherVirtualDisplayFocusController.syncHostWindowFocus(activity, reason = "top_bar_picker_overlay_shown")
            Log.w(TAG, "top bar picker overlay shown")
            true
        }.onFailure {
            Log.e(TAG, "Unable to add top bar picker overlay", it)
            isShowingState.value = false
            lifecycleOwner = null
            windowManager = null
            dismissCallback = null
            runCatching { owner.setCurrentState(Lifecycle.State.DESTROYED) }
            runCatching { owner.clear() }
        }.getOrDefault(false)
    }

    fun hide() {
        val view = composeView ?: return
        composeView = null
        isShowingState.value = false
        val cb = dismissCallback
        dismissCallback = null
        runCatching { windowManager?.removeViewImmediate(view) }
            .onFailure { Log.w(TAG, "Unable to remove top bar picker overlay", it) }
        windowManager = null
        lifecycleOwner?.let { owner ->
            owner.setCurrentState(Lifecycle.State.DESTROYED)
            owner.clear()
        }
        lifecycleOwner = null
        cb?.invoke()
        LauncherVirtualDisplayFocusController.syncHostWindowFocus(reason = "top_bar_picker_overlay_hidden")
        Log.w(TAG, "top bar picker overlay hidden")
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LauncherTopBarPickerContent(
    activeItems: List<String>,
    maxHeight: Dp = Dp.Unspecified,
    onSelectItem: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val isDark = LauncherThemeState.darkTheme
    val popupBg = if (isDark) Color(0xF218202A) else Color(0xF2E5E7EB)
    val popupBorder = if (isDark) Color(0x5038BDF8) else Color(0x3094A3B8)
    val cardBg = if (isDark) Color(0xFF222E3C) else Color(0xFFD1D5DB)
    val buttonCircleBg = if (isDark) Color(0xFF2D3B4E) else Color(0xFFCBD5E1)
    val buttonCircleBorder = if (isDark) Color(0x6038BDF8) else Color(0x4094A3B8)

    val context = LocalContext.current
    val isCamdInstalled = remember(context) { vad.dashing.tbox.camd.CamdSocketClient.isInstalled(context) }
    val isManualGearbox = remember(context) { LauncherAppConfigStore.isManualGearbox(context) }

    val availableButtons = LauncherTopBarDescriptors.ALL_BUTTONS.filter { desc ->
        desc.id.startsWith("spacer") || !activeItems.contains(desc.id)
    }
    val availableIndicators = LauncherTopBarDescriptors.ALL_INDICATORS.filter { desc ->
        when {
            desc.id == "camd_rec" && !isCamdInstalled -> false
            desc.id == "manual_gear" && !isManualGearbox -> false
            else -> !activeItems.contains(desc.id)
        }
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = popupBg,
        border = BorderStroke(1.dp, popupBorder),
        shadowElevation = 12.dp,
        modifier = Modifier
            .fillMaxWidth()
            .then(if (maxHeight != Dp.Unspecified) Modifier.heightIn(max = maxHeight) else Modifier)
            .padding(8.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Добавить в статус-бар",
                    color = LauncherColors.TextPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                )
                IconButton(onClick = onDismiss, modifier = Modifier.size(30.dp)) {
                    Icon(Icons.Filled.Close, contentDescription = "Закрыть", tint = LauncherColors.TextMuted)
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                var cellular4gVisible by remember {
                    mutableStateOf(LauncherAppConfigStore.topBarCellularNetworkTypeVisible(context))
                }
                var modemCellularVisible by remember {
                    mutableStateOf(LauncherAppConfigStore.topBarModemCellularVisible(context))
                }
                var borderEnabled by remember {
                    mutableStateOf(LauncherAppConfigStore.topBarIndicatorsBorderEnabled(context))
                }
                var backgroundEnabled by remember {
                    mutableStateOf(LauncherAppConfigStore.topBarIndicatorsBackgroundEnabled(context))
                }
                var timeSignalBorderEnabled by remember {
                    mutableStateOf(LauncherAppConfigStore.topBarTimeSignalBorderEnabled(context))
                }

                // Toggle for 4G network indicator TBox
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(cardBg)
                        .clickable {
                            val next = !cellular4gVisible
                            cellular4gVisible = next
                            LauncherAppConfigStore.setTopBarCellularNetworkTypeVisible(context, next)
                        }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Показатель 4G (TBox)",
                        color = LauncherColors.TextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    Switch(
                        checked = cellular4gVisible,
                        onCheckedChange = { checked ->
                            cellular4gVisible = checked
                            LauncherAppConfigStore.setTopBarCellularNetworkTypeVisible(context, checked)
                        },
                        colors = launcherSwitchColors(),
                    )
                }

                // Toggle for 4G network indicator Wi-Fi modem (TBM API)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(cardBg)
                        .clickable {
                            val next = !modemCellularVisible
                            modemCellularVisible = next
                            LauncherAppConfigStore.setTopBarModemCellularVisible(context, next)
                        }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Показатель 4G (Wi-Fi модем TBM)",
                        color = LauncherColors.TextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    Switch(
                        checked = modemCellularVisible,
                        onCheckedChange = { checked ->
                            modemCellularVisible = checked
                            LauncherAppConfigStore.setTopBarModemCellularVisible(context, checked)
                        },
                        colors = launcherSwitchColors(),
                    )
                }

                // Toggle for indicators border
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(cardBg)
                        .clickable {
                            val next = !borderEnabled
                            borderEnabled = next
                            LauncherAppConfigStore.setTopBarIndicatorsBorderEnabled(context, next)
                        }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Обводка показателей",
                        color = LauncherColors.TextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    Switch(
                        checked = borderEnabled,
                        onCheckedChange = { checked ->
                            borderEnabled = checked
                            LauncherAppConfigStore.setTopBarIndicatorsBorderEnabled(context, checked)
                        },
                        colors = launcherSwitchColors(),
                    )
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(cardBg)
                        .clickable {
                            val next = !backgroundEnabled
                            backgroundEnabled = next
                            LauncherAppConfigStore.setTopBarIndicatorsBackgroundEnabled(context, next)
                        }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Подложка под виджетами",
                        color = LauncherColors.TextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    Switch(
                        checked = backgroundEnabled,
                        onCheckedChange = { checked ->
                            backgroundEnabled = checked
                            LauncherAppConfigStore.setTopBarIndicatorsBackgroundEnabled(context, checked)
                        },
                        colors = launcherSwitchColors(),
                    )
                }

                // Toggle for time and signal border
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(cardBg)
                        .clickable {
                            val next = !timeSignalBorderEnabled
                            timeSignalBorderEnabled = next
                            LauncherAppConfigStore.setTopBarTimeSignalBorderEnabled(context, next)
                        }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Обводка у времени и сигнала",
                        color = LauncherColors.TextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    Switch(
                        checked = timeSignalBorderEnabled,
                        onCheckedChange = { checked ->
                            timeSignalBorderEnabled = checked
                            LauncherAppConfigStore.setTopBarTimeSignalBorderEnabled(context, checked)
                        },
                        colors = launcherSwitchColors(),
                    )
                }

                // Section 1: Кнопки
                Text(
                    text = "Кнопки",
                    color = LauncherColors.TextSecondary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                )

                if (availableButtons.isEmpty()) {
                    Text(
                        text = "Все кнопки уже добавлены",
                        color = LauncherColors.TextMuted,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(vertical = 4.dp),
                    )
                } else {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        availableButtons.forEach { desc ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(cardBg)
                                    .clickable { onSelectItem(desc.id) }
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(32.dp)
                                        .clip(CircleShape)
                                        .background(buttonCircleBg)
                                        .border(1.dp, buttonCircleBorder, CircleShape),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (desc.iconRes != null) {
                                        Image(
                                            painter = painterResource(desc.iconRes),
                                            contentDescription = desc.title,
                                            modifier = Modifier.size(18.dp),
                                            colorFilter = ColorFilter.tint(LauncherColors.TextPrimary),
                                        )
                                    } else if (desc.id == "autohold") {
                                        Text(
                                            text = "HOLD",
                                            color = LauncherColors.TextPrimary,
                                            fontSize = 8.sp,
                                            fontWeight = FontWeight.Bold,
                                            textAlign = TextAlign.Center,
                                            maxLines = 1,
                                            softWrap = false,
                                            style = TextStyle(
                                                platformStyle = PlatformTextStyle(includeFontPadding = false),
                                            ),
                                        )
                                    } else if (desc.id == "spacer") {
                                        Box(
                                            modifier = Modifier
                                                .width(4.dp)
                                                .height(16.dp)
                                                .clip(RoundedCornerShape(2.dp))
                                                .background(LauncherColors.TextPrimary),
                                        )
                                    } else if (desc.id == "spacer_small") {
                                        Box(
                                            modifier = Modifier
                                                .width(2.dp)
                                                .height(16.dp)
                                                .clip(RoundedCornerShape(1.dp))
                                                .background(LauncherColors.TextPrimary),
                                        )
                                    }
                                }
                                Text(
                                    text = desc.title,
                                    color = LauncherColors.TextPrimary,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                )
                            }
                        }
                    }
                }

                // Separator line
                HorizontalDivider(
                    color = popupBorder.copy(alpha = 0.5f),
                    thickness = 1.dp,
                    modifier = Modifier.padding(vertical = 4.dp),
                )

                // Section 2: Показатели
                Text(
                    text = "Показатели",
                    color = LauncherColors.TextSecondary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                )

                if (availableIndicators.isEmpty()) {
                    Text(
                        text = "Все показатели уже добавлены",
                        color = LauncherColors.TextMuted,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(vertical = 4.dp),
                    )
                } else {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        availableIndicators.forEach { desc ->
                            val label = desc.titleRes?.let { stringResource(it) } ?: desc.title
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(cardBg)
                                    .clickable { onSelectItem(desc.id) }
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                            ) {
                                desc.iconRes?.let { res ->
                                    Image(
                                        painter = painterResource(res),
                                        contentDescription = label,
                                        modifier = Modifier.size(18.dp),
                                        colorFilter = ColorFilter.tint(LauncherColors.TextPrimary),
                                    )
                                }
                                Text(
                                    text = label,
                                    color = LauncherColors.TextPrimary,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
