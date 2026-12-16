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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

internal fun formatScreenOffClockTime(
    timeMillis: Long,
    is24Hour: Boolean,
    locale: Locale = Locale.getDefault(),
): String {
    val pattern = if (is24Hour) "HH:mm" else "h:mm"
    return SimpleDateFormat(pattern, locale).format(Date(timeMillis))
}

/**
 * Fullscreen pure-black activity shown when the user triggers "Screen off".
 *
 * Launching an opaque Activity on top of [vad.dashing.tbox.LauncherHomeActivity] (or any
 * active app) lets Android transition underlying activities to `onStop()` so background
 * rendering stops, while visible virtual displays are paused via [VdPauseReason.SCREEN_OFF].
 * Displays a centered digital clock (180dp digit height, without seconds) and closes
 * immediately on tap or Back press.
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

        fun show(context: Context) {
            val appCtx = context.applicationContext
            val startAction = Runnable {
                shouldBeShowing = true
                _isShowingFlow.value = true
                activeSession.set(true)

                LauncherTopShadeWindow.hide(appCtx)
                LauncherOverlayBar.hide()
                LauncherEdgeGestureOverlay.hide()
                LauncherVirtualDisplaySplitHandleOverlay.hide()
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
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var is24Hour by remember(context) { mutableStateOf(DateFormat.is24HourFormat(context)) }

    DisposableEffect(context, lifecycleOwner) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                nowMs = System.currentTimeMillis()
                is24Hour = DateFormat.is24HourFormat(context)
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_TIME_TICK)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        }
        runCatching {
            ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
        }

        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                nowMs = System.currentTimeMillis()
                is24Hour = DateFormat.is24HourFormat(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)

        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            runCatching { context.unregisterReceiver(receiver) }
        }
    }

    val timeText = remember(nowMs, is24Hour) {
        formatScreenOffClockTime(
            timeMillis = nowMs,
            is24Hour = is24Hour,
        )
    }

    ScreenOffClockContent(
        timeText = timeText,
        onDismiss = onDismiss,
    )
}

@Composable
private fun ScreenOffClockContent(
    timeText: String,
    onDismiss: () -> Unit,
) {
    val density = LocalDensity.current
    // ~246dp em-size produces ~180dp visible digit height (cap height ~0.73 * em) regardless of system fontScale
    val clockFontSizeSp = remember(density) {
        with(density) { 246.dp.toSp() }
    }

    Box(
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
        )
    }
}

@Preview(
    name = "Screen Off Clock",
    device = "spec:width=1280dp,height=720dp,dpi=240",
)
@Composable
private fun ScreenOffClockPreview() {
    ScreenOffClockContent(
        timeText = "14:35",
        onDismiss = {},
    )
}
