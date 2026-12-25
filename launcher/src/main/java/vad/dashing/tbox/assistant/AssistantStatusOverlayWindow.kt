package vad.dashing.tbox.assistant

import android.content.Context
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import kotlin.math.roundToInt
import vad.dashing.tbox.ui.MyLifecycleOwner
import vad.dashing.tbox.ui.launcher.LauncherAppConfigStore
import vad.dashing.tbox.ui.launcher.LauncherEmbeddedBoundsState

/**
 * Non-blocking status pill shown at the top over launcher/apps while the voice assistant is active.
 */
internal object AssistantStatusOverlayWindow {
    private const val TAG = "AssistantOverlay"
    private const val TOP_MARGIN_BELOW_STATUS_BAR_DP = 16f

    private val mainHandler = Handler(Looper.getMainLooper())
    private var windowManager: WindowManager? = null
    private var composeView: ComposeView? = null
    private var lifecycleOwner: MyLifecycleOwner? = null

    fun show(context: Context) {
        val appContext = context.applicationContext
        mainHandler.post {
            if (composeView != null) return@post
            if (!Settings.canDrawOverlays(appContext)) return@post
            runCatching {
                val wm = appContext.getSystemService(Context.WINDOW_SERVICE) as WindowManager
                val owner = MyLifecycleOwner()
                owner.setCurrentState(Lifecycle.State.RESUMED)

                val view = ComposeView(appContext).apply {
                    setViewTreeLifecycleOwner(owner)
                    setViewTreeSavedStateRegistryOwner(owner)
                    setContent {
                        AssistantStatusPill(
                            onDismiss = { AssistantOrchestrator.cancel() },
                        )
                    }
                }

                val density = appContext.resources.displayMetrics.density
                val topOffsetPx = resolveStatusBarBottomPx(appContext) +
                    (TOP_MARGIN_BELOW_STATUS_BAR_DP * density).roundToInt()

                val params = WindowManager.LayoutParams(
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                    PixelFormat.TRANSLUCENT,
                ).apply {
                    gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                    y = topOffsetPx
                }
                wm.addView(view, params)
                windowManager = wm
                composeView = view
                lifecycleOwner = owner
            }.onFailure { error ->
                Log.w(TAG, "Failed to show assistant overlay", error)
            }
        }
    }

    private fun resolveStatusBarBottomPx(context: Context): Int {
        val measured = LauncherEmbeddedBoundsState.topHeaderBottomPx
        if (measured > 0) return measured
        val density = context.resources.displayMetrics.density
        val configuredPx = (LauncherAppConfigStore.topBarHeightDp(context) * density).roundToInt()
        return if (configuredPx > 0) configuredPx else (51 * density).roundToInt()
    }

    fun hide() {
        mainHandler.post {
            val view = composeView ?: return@post
            val wm = windowManager
            composeView = null
            windowManager = null
            runCatching { wm?.removeView(view) }
            runCatching {
                lifecycleOwner?.destroyAndClear()
            }
            lifecycleOwner = null
        }
    }
}

@Composable
private fun AssistantStatusPill(onDismiss: () -> Unit) {
    val state by AssistantOrchestrator.state.collectAsStateWithLifecycle()
    val accent = when (state.stage) {
        AssistantStage.LISTENING -> Color(0xFF38BDF8)
        AssistantStage.TRANSCRIBING,
        AssistantStage.THINKING,
        AssistantStage.EXECUTING,
        AssistantStage.LOADING_MODELS,
        -> Color(0xFFF59E0B)
        AssistantStage.RESULT -> Color(0xFF22C55E)
        AssistantStage.ERROR -> Color(0xFFEF4444)
        AssistantStage.IDLE -> Color(0xFF94A3B8)
    }

    Row(
        modifier = Modifier
            .widthIn(min = 480.dp, max = 1280.dp)
            .clip(RoundedCornerShape(48.dp))
            .background(Color(0xE6111827))
            .border(2.dp, accent.copy(alpha = 0.65f), RoundedCornerShape(48.dp))
            .clickable(onClick = onDismiss)
            .padding(horizontal = 40.dp, vertical = 28.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Start,
    ) {
        if (state.stage == AssistantStage.LOADING_MODELS ||
            state.stage == AssistantStage.TRANSCRIBING ||
            state.stage == AssistantStage.THINKING ||
            state.stage == AssistantStage.EXECUTING
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(44.dp),
                color = accent,
                strokeWidth = 5.dp,
            )
        } else {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(accent),
            )
        }
        Spacer(modifier = Modifier.width(28.dp))
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val isMultiline = state.statusText.contains('\n')
            Text(
                text = state.statusText.ifBlank { "Ассистент" },
                color = Color.White,
                fontSize = if (isMultiline) 26.sp else 36.sp,
                lineHeight = if (isMultiline) 32.sp else 42.sp,
                fontWeight = if (isMultiline) FontWeight.Medium else FontWeight.SemiBold,
                maxLines = if (isMultiline) 12 else 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (state.lastTranscript.isNotBlank() && state.stage != AssistantStage.LISTENING) {
                Text(
                    text = "«${state.lastTranscript}»",
                    color = Color(0xFFCBD5E1),
                    fontSize = 26.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (state.stage == AssistantStage.RESULT && (state.lastSttMs > 0L || state.lastLlmMs > 0L)) {
                Text(
                    text = buildString {
                        if (state.lastToolName.isNotBlank()) append("${state.lastToolName} · ")
                        if (state.lastSttMs > 0L) append("STT ${state.lastSttMs}мс · ")
                        if (state.lastLlmMs > 0L) append("LLM ${state.lastLlmMs}мс")
                    },
                    color = Color(0xFF94A3B8),
                    fontSize = 22.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
