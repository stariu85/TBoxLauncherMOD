package vad.dashing.tbox.ui.launcher

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.format.DateFormat
import android.util.Log
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import vad.dashing.tbox.R
import vad.dashing.tbox.assistant.AssistantTrainingRecorder
import vad.dashing.tbox.assistant.LearnedAction
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Fullscreen pure-black activity shown when the user triggers "Screen off".
 *
 * Launching an opaque Activity on top of [vad.dashing.tbox.LauncherHomeActivity] (or any
 * active app) lets Android transition underlying activities to `onStop()` so background
 * rendering stops, while visible virtual displays are paused via [VdPauseReason.SCREEN_OFF].
 * Displays selectable clock faces (tapping the clock cycles designs) together with weekday and
 * date (tapping the date cycles numeric/month-word format and weekday/date order without
 * dismissing). Closes immediately on tap elsewhere or Back press.
 */
@Suppress("DEPRECATION")
class LauncherScreenOffActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!shouldBeShowing) {
            Log.w(TAG, "LauncherScreenOffActivity created but shouldBeShowing is false -> finishing immediately")
            finish()
            overridePendingTransition(0, 0)
            return
        }
        instance = this
        _isShowingFlow.value = true
        overridePendingTransition(0, 0)
        applyScreenOffWindowFlags()

        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    finish()
                }
            },
        )

        setContent {
            ScreenOffClockScreen(
                onDismiss = { finish() },
            )
        }
    }

    override fun onResume() {
        super.onResume()
        if (!shouldBeShowing) {
            finish()
            overridePendingTransition(0, 0)
            return
        }
        overridePendingTransition(0, 0)
        applyScreenOffWindowFlags()
        LauncherOverlayBar.hide()
        LauncherEdgeGestureOverlay.hide()
        LauncherVirtualDisplaySplitHandleOverlay.hide()
        LauncherVirtualDisplayFreeWindowHandleOverlay.hide()
        LauncherVirtualDisplayProgramWindowCloseOverlay.hideAll()
        LauncherVirtualDisplayCornerMaskOverlay.hideAll()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            applyScreenOffWindowFlags()
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        applyScreenOffWindowFlags()
    }

    override fun finish() {
        super.finish()
        overridePendingTransition(0, 0)
    }

    override fun onDestroy() {
        val isActiveInstance = instance === this
        if (isActiveInstance) {
            instance = null
            shouldBeShowing = false
            _isShowingFlow.value = false
            cleanupOnExit(applicationContext)
        }
        super.onDestroy()
        Log.i(TAG, "LauncherScreenOffActivity destroyed")
    }

    private fun applyScreenOffWindowFlags() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    companion object {
        private const val TAG = "LauncherScreenOffAct"

        @Volatile
        private var instance: LauncherScreenOffActivity? = null

        @Volatile
        private var shouldBeShowing: Boolean = false

        private val activeSession = AtomicBoolean(false)
        private val mainHandler = Handler(Looper.getMainLooper())

        private val _isShowingFlow = MutableStateFlow(false)
        val isShowingFlow: StateFlow<Boolean> = _isShowingFlow.asStateFlow()

        fun isShowing(): Boolean = shouldBeShowing || instance != null

        internal fun activeTaskId(): Int? =
            instance?.takeIf { !it.isFinishing && !it.isDestroyed }?.taskId

        fun show(context: Context) {
            val appCtx = context.applicationContext
            if (AssistantTrainingRecorder.isRecording) {
                AssistantTrainingRecorder.record(
                    LearnedAction.OpenOverlay(LearnedAction.OVERLAY_SCREEN_OFF),
                )
            }
            val startAction = Runnable {
                shouldBeShowing = true
                _isShowingFlow.value = true
                activeSession.set(true)

                LauncherTopShadeWindow.hide(appCtx)
                LauncherOverlayBar.hide()
                LauncherEdgeGestureOverlay.hide()
                LauncherVirtualDisplaySplitHandleOverlay.hide()
                LauncherVirtualDisplayFreeWindowHandleOverlay.hide()
                LauncherVirtualDisplayProgramWindowCloseOverlay.hideAll()
                LauncherVirtualDisplayCornerMaskOverlay.hideAll()
                LauncherVirtualDisplayManager.pauseVisibleForScreenOff(appCtx)

                val act = instance
                if (act != null && !act.isFinishing && !act.isDestroyed) {
                    return@Runnable
                }

                val intent = Intent(appCtx, LauncherScreenOffActivity::class.java).apply {
                    addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_NO_ANIMATION or
                            Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or
                            Intent.FLAG_ACTIVITY_SINGLE_TOP,
                    )
                }
                runCatching {
                    appCtx.startActivity(intent)
                    Log.i(TAG, "Starting LauncherScreenOffActivity")
                }.onFailure { e ->
                    Log.e(TAG, "Failed to start LauncherScreenOffActivity", e)
                    shouldBeShowing = false
                    _isShowingFlow.value = false
                    cleanupOnExit(appCtx)
                }
            }
            if (Looper.myLooper() == Looper.getMainLooper()) {
                startAction.run()
            } else {
                mainHandler.post(startAction)
            }
        }

        fun hide(context: Context? = null) {
            shouldBeShowing = false
            _isShowingFlow.value = false
            val act = instance
            if (act != null && !act.isFinishing && !act.isDestroyed) {
                act.runOnUiThread {
                    if (!act.isFinishing && !act.isDestroyed) {
                        runCatching {
                            act.finish()
                            act.overridePendingTransition(0, 0)
                            Log.i(TAG, "Hiding LauncherScreenOffActivity")
                        }.onFailure { e ->
                            Log.e(TAG, "Failed to finish LauncherScreenOffActivity", e)
                        }
                    }
                }
            } else {
                val appCtx = context?.applicationContext ?: act?.applicationContext
                if (appCtx != null) {
                    if (Looper.myLooper() == Looper.getMainLooper()) {
                        cleanupOnExit(appCtx)
                    } else {
                        mainHandler.post { cleanupOnExit(appCtx) }
                    }
                }
            }
        }

        private fun cleanupOnExit(appCtx: Context) {
            if (!activeSession.compareAndSet(true, false)) return
            LauncherVirtualDisplayManager.resumeVisibleAfterScreenOff()
            LauncherOverlayBar.ensureShowing(appCtx)
            LauncherEdgeGestureOverlay.ensureShowing(appCtx)
            LauncherVirtualDisplayFocusController.syncHostWindowFocus(appCtx, reason = "screen_off_closed")
        }
    }
}

@Composable
private fun ScreenOffClockScreen(
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val dateLocale = Locale.forLanguageTag(stringResource(R.string.top_shade_date_locale))
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var is24Hour by remember(context) { mutableStateOf(DateFormat.is24HourFormat(context)) }
    var isResumed by remember(lifecycleOwner) {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }
    var dateFormatMode by remember(context) {
        mutableStateOf(LauncherAppConfigStore.screenOffDateFormatMode(context))
    }
    var clockStyle by remember(context) {
        mutableStateOf(LauncherAppConfigStore.screenOffClockStyle(context))
    }

    DisposableEffect(context, lifecycleOwner) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                nowMs = System.currentTimeMillis()
                is24Hour = DateFormat.is24HourFormat(context)
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_TIME_TICK)
            addAction(Intent.ACTION_DATE_CHANGED)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        }
        runCatching {
            ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
        }

        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    isResumed = true
                    nowMs = System.currentTimeMillis()
                    is24Hour = DateFormat.is24HourFormat(context)
                    dateFormatMode = LauncherAppConfigStore.screenOffDateFormatMode(context)
                    clockStyle = LauncherAppConfigStore.screenOffClockStyle(context)
                }

                Lifecycle.Event.ON_PAUSE -> {
                    isResumed = false
                }

                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)

        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            runCatching { context.unregisterReceiver(receiver) }
        }
    }

    LaunchedEffect(clockStyle.hasSeconds, isResumed) {
        if (!clockStyle.hasSeconds || !isResumed) return@LaunchedEffect
        while (isActive) {
            val current = System.currentTimeMillis()
            nowMs = current
            val delayToNextSecond = (1_000L - (current % 1_000L)).coerceIn(50L, 1_000L)
            delay(delayToNextSecond)
        }
    }

    val timeText = remember(nowMs, is24Hour) {
        formatScreenOffClockTime(
            timeMillis = nowMs,
            is24Hour = is24Hour,
        )
    }

    val dateText = remember(nowMs, dateFormatMode, dateLocale) {
        formatScreenOffClockDate(
            timeMillis = nowMs,
            mode = dateFormatMode,
            locale = dateLocale,
        )
    }

    val dateLines = remember(nowMs, dateFormatMode, dateLocale) {
        formatScreenOffClockDateLines(
            timeMillis = nowMs,
            mode = dateFormatMode,
            locale = dateLocale,
        )
    }

    val angles = remember(nowMs) {
        calculateScreenOffClockAngles(timeMillis = nowMs)
    }

    ScreenOffClockContent(
        clockStyle = clockStyle,
        timeText = timeText,
        dateText = dateText,
        dateLineTop = dateLines.first,
        dateLineBottom = dateLines.second,
        angles = angles,
        onClockClick = {
            val nextStyle = clockStyle.next()
            clockStyle = nextStyle
            nowMs = System.currentTimeMillis()
            LauncherAppConfigStore.setScreenOffClockStyle(context, nextStyle)
        },
        onDateClick = {
            val nextMode = dateFormatMode.next()
            dateFormatMode = nextMode
            LauncherAppConfigStore.setScreenOffDateFormatMode(context, nextMode)
        },
        onDismiss = onDismiss,
    )
}

@Composable
private fun ScreenOffClockContent(
    clockStyle: ScreenOffClockStyle,
    timeText: String,
    dateText: String,
    dateLineTop: String,
    dateLineBottom: String,
    angles: ScreenOffClockAngles,
    onClockClick: () -> Unit,
    onDateClick: () -> Unit,
    onDismiss: () -> Unit,
) {
    val density = LocalDensity.current
    // ~246dp em-size produces ~180dp visible digit height (cap height ~0.73 * em) regardless of system fontScale
    val clockFontSizeSp = remember(density) {
        with(density) { 246.dp.toSp() }
    }
    val dateFontSizeSp = remember(density) {
        with(density) { 42.dp.toSp() }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss,
            ),
        contentAlignment = Alignment.Center,
    ) {
        val analogClockSize = minOf(430.dp, maxHeight * 0.62f, maxWidth * 0.48f)
        val ringClockSize = minOf(450.dp, maxHeight * 0.68f, maxWidth * 0.44f)
        // 2x taller than classic digital clock's ~180dp visible digit height
        val tallGlassDigitHeight = minOf(360.dp, maxHeight * 0.72f)

        when (clockStyle) {
            ScreenOffClockStyle.DIGITAL_CLASSIC -> {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = timeText,
                        color = Color(0xFFE5E7EB),
                        style = TextStyle(
                            fontFamily = FontFamily.SansSerif,
                            fontWeight = FontWeight.Light,
                            fontSize = clockFontSizeSp,
                            lineHeight = clockFontSizeSp,
                            fontFeatureSettings = "tnum",
                            platformStyle = PlatformTextStyle(includeFontPadding = false),
                            lineHeightStyle = LineHeightStyle(
                                alignment = LineHeightStyle.Alignment.Center,
                                trim = LineHeightStyle.Trim.Both,
                            ),
                        ),
                        maxLines = 1,
                        modifier = Modifier.clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onClockClick,
                        ),
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    ScreenOffDateUnderClockText(
                        dateText = dateText,
                        dateFontSizeSp = dateFontSizeSp,
                        onDateClick = onDateClick,
                    )
                }
            }

            ScreenOffClockStyle.DIGITAL_TALL_GLASS -> {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    ScreenOffTallGlassDigitalClock(
                        timeText = timeText,
                        digitHeight = tallGlassDigitHeight,
                        onClockClick = onClockClick,
                    )
                    Spacer(modifier = Modifier.height(20.dp))
                    ScreenOffDateUnderClockText(
                        dateText = dateText,
                        dateFontSizeSp = dateFontSizeSp,
                        onDateClick = onDateClick,
                    )
                }
            }

            ScreenOffClockStyle.ANALOG_CONCENTRIC_NEON -> {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    ScreenOffConcentricNeonClock(
                        angles = angles,
                        clockSize = analogClockSize,
                        onClockClick = onClockClick,
                    )
                    Spacer(modifier = Modifier.height(24.dp))
                    ScreenOffDateUnderClockText(
                        dateText = dateText,
                        dateFontSizeSp = dateFontSizeSp,
                        onDateClick = onDateClick,
                    )
                }
            }

            ScreenOffClockStyle.ANALOG_MINIMAL_WHITE -> {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    ScreenOffMinimalWhiteClock(
                        angles = angles,
                        clockSize = analogClockSize,
                        onClockClick = onClockClick,
                    )
                    Spacer(modifier = Modifier.height(24.dp))
                    ScreenOffDateUnderClockText(
                        dateText = dateText,
                        dateFontSizeSp = dateFontSizeSp,
                        onDateClick = onDateClick,
                    )
                }
            }

            ScreenOffClockStyle.ANALOG_STATION_WHITE -> {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    ScreenOffStationWhiteClock(
                        angles = angles,
                        clockSize = analogClockSize,
                        onClockClick = onClockClick,
                    )
                    Spacer(modifier = Modifier.height(24.dp))
                    ScreenOffDateUnderClockText(
                        dateText = dateText,
                        dateFontSizeSp = dateFontSizeSp,
                        onDateClick = onDateClick,
                    )
                }
            }

            ScreenOffClockStyle.DIGITAL_RING_CYAN -> {
                ScreenOffCyanRingClockLayout(
                    timeText = timeText,
                    dateLineTop = dateLineTop,
                    dateLineBottom = dateLineBottom,
                    angles = angles,
                    ringSize = ringClockSize,
                    onClockClick = onClockClick,
                    onDateClick = onDateClick,
                )
            }
        }
    }
}

@Composable
private fun ScreenOffDateUnderClockText(
    dateText: String,
    dateFontSizeSp: androidx.compose.ui.unit.TextUnit,
    onDateClick: () -> Unit,
) {
    Text(
        text = dateText,
        color = Color(0xFF9CA3AF),
        style = TextStyle(
            fontFamily = FontFamily.SansSerif,
            fontWeight = FontWeight.Light,
            fontSize = dateFontSizeSp,
            lineHeight = dateFontSizeSp,
            fontFeatureSettings = "tnum",
            platformStyle = PlatformTextStyle(includeFontPadding = false),
            lineHeightStyle = LineHeightStyle(
                alignment = LineHeightStyle.Alignment.Center,
                trim = LineHeightStyle.Trim.Both,
            ),
        ),
        maxLines = 1,
        modifier = Modifier
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDateClick,
            )
            .padding(horizontal = 28.dp, vertical = 14.dp),
    )
}

private fun previewAngles(hour: Int, minute: Int, second: Int): ScreenOffClockAngles {
    val cal = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, hour)
        set(Calendar.MINUTE, minute)
        set(Calendar.SECOND, second)
    }
    return calculateScreenOffClockAngles(cal.timeInMillis)
}

@Preview(
    name = "Screen Off - Classic Digital",
    device = "spec:width=1280dp,height=720dp,dpi=240",
)
@Composable
private fun ScreenOffClockPreview() {
    ScreenOffClockContent(
        clockStyle = ScreenOffClockStyle.DIGITAL_CLASSIC,
        timeText = "14:35",
        dateText = "Суббота, 19 декабря",
        dateLineTop = "Суббота",
        dateLineBottom = "19 декабря",
        angles = previewAngles(14, 35, 25),
        onClockClick = {},
        onDateClick = {},
        onDismiss = {},
    )
}

@Preview(
    name = "Screen Off - Tall Glass Digital",
    device = "spec:width=1280dp,height=720dp,dpi=240",
)
@Composable
private fun ScreenOffClockTallGlassPreview() {
    ScreenOffClockContent(
        clockStyle = ScreenOffClockStyle.DIGITAL_TALL_GLASS,
        timeText = "18:07",
        dateText = "Суббота, 19 декабря",
        dateLineTop = "Суббота",
        dateLineBottom = "19 декабря",
        angles = previewAngles(18, 7, 0),
        onClockClick = {},
        onDateClick = {},
        onDismiss = {},
    )
}

@Preview(
    name = "Screen Off - Concentric Neon",
    device = "spec:width=1280dp,height=720dp,dpi=240",
)
@Composable
private fun ScreenOffClockConcentricNeonPreview() {
    ScreenOffClockContent(
        clockStyle = ScreenOffClockStyle.ANALOG_CONCENTRIC_NEON,
        timeText = "03:38",
        dateText = "Суббота, 19 декабря",
        dateLineTop = "Суббота",
        dateLineBottom = "19 декабря",
        angles = previewAngles(3, 38, 32),
        onClockClick = {},
        onDateClick = {},
        onDismiss = {},
    )
}

@Preview(
    name = "Screen Off - Minimal White",
    device = "spec:width=1280dp,height=720dp,dpi=240",
)
@Composable
private fun ScreenOffClockMinimalWhitePreview() {
    ScreenOffClockContent(
        clockStyle = ScreenOffClockStyle.ANALOG_MINIMAL_WHITE,
        timeText = "10:10",
        dateText = "Суббота, 19 декабря",
        dateLineTop = "Суббота",
        dateLineBottom = "19 декабря",
        angles = previewAngles(10, 10, 27),
        onClockClick = {},
        onDateClick = {},
        onDismiss = {},
    )
}

@Preview(
    name = "Screen Off - Station White",
    device = "spec:width=1280dp,height=720dp,dpi=240",
)
@Composable
private fun ScreenOffClockStationWhitePreview() {
    ScreenOffClockContent(
        clockStyle = ScreenOffClockStyle.ANALOG_STATION_WHITE,
        timeText = "10:10",
        dateText = "Суббота, 19 декабря",
        dateLineTop = "Суббота",
        dateLineBottom = "19 декабря",
        angles = previewAngles(10, 10, 0),
        onClockClick = {},
        onDateClick = {},
        onDismiss = {},
    )
}

@Preview(
    name = "Screen Off - Cyan Ring",
    device = "spec:width=1280dp,height=720dp,dpi=240",
)
@Composable
private fun ScreenOffClockCyanRingPreview() {
    ScreenOffClockContent(
        clockStyle = ScreenOffClockStyle.DIGITAL_RING_CYAN,
        timeText = "2:54",
        dateText = "Пятница, 22 декабря",
        dateLineTop = "Пятница",
        dateLineBottom = "22 декабря",
        angles = previewAngles(2, 54, 0),
        onClockClick = {},
        onDateClick = {},
        onDismiss = {},
    )
}
