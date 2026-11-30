package vad.dashing.tbox.ui.launcher

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.SurfaceTexture
import android.view.MotionEvent
import android.view.Surface
import android.view.TextureView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/**
 * Renders active experimental Virtual Display surfaces inside the content row
 * (between top header bar and bottom dock/climate bar).
 *
 * - EMBEDDED: Primary VD over the right work zone (left ADAS panel remains interactive).
 * - FULL_WIDTH: Primary VD across the entire width between top and bottom bars.
 * - SPLIT: Primary VD (left pane) + Secondary VD (right pane) over the right work zone.
 * - HIDDEN: Renders nothing (displays stay alive with {@code setSurface(null)}).
 */
@Composable
internal fun LauncherVirtualDisplayOverlay(
    adasPanelVisible: Boolean,
    sidebarWidth: Dp,
    modifier: Modifier = Modifier,
) {
    val state by LauncherVirtualDisplayManager.uiState.collectAsStateWithLifecycle()
    if (!state.hasAnyVisible) return

    val startPadding = when {
        state.mode == VirtualDisplayLayoutMode.FULL_WIDTH -> 0.dp
        adasPanelVisible -> sidebarWidth
        else -> 0.dp
    }

    val isSplit = state.mode == VirtualDisplayLayoutMode.SPLIT
    val leftWeight = if (isSplit) state.splitLeftRatio.coerceIn(0.2f, 0.8f) else 1f
    val rightWeight = (1f - leftWeight).coerceAtLeast(0.2f)

    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(start = startPadding),
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black),
        ) {
            key(VirtualDisplaySlot.PRIMARY) {
                VirtualDisplaySurfaceHost(
                    slot = VirtualDisplaySlot.PRIMARY,
                    modifier = Modifier
                        .weight(leftWeight)
                        .fillMaxHeight(),
                )
            }
            if (isSplit) {
                key(VirtualDisplaySlot.SECONDARY) {
                    VirtualDisplaySurfaceHost(
                        slot = VirtualDisplaySlot.SECONDARY,
                        modifier = Modifier
                            .weight(rightWeight)
                            .fillMaxHeight(),
                    )
                }
            }
        }
    }
}

@Composable
private fun VirtualDisplaySurfaceHost(
    slot: VirtualDisplaySlot,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val resolutionRevision by LauncherAppConfigStore.experimentalVirtualDisplayResolutionRevisionFlow
        .collectAsStateWithLifecycle()
    val resolutionPercent = remember(context, resolutionRevision) {
        LauncherAppConfigStore.experimentalVirtualDisplayResolutionPercent(context)
    }
    AndroidView(
        factory = { ctx -> VirtualDisplayTextureView(ctx, slot, resolutionPercent) },
        modifier = modifier,
        update = { view -> view.updateResolutionPercent(resolutionPercent) },
    )
}

@SuppressLint("ViewConstructor")
private class VirtualDisplayTextureView(
    context: Context,
    private val slot: VirtualDisplaySlot,
    private var resolutionPercent: Int,
) : TextureView(context), TextureView.SurfaceTextureListener {

    private var boundSurface: Surface? = null

    init {
        isOpaque = true
        isFocusable = true
        isFocusableInTouchMode = true
        surfaceTextureListener = this
    }

    override fun onSurfaceTextureAvailable(surfaceTexture: SurfaceTexture, width: Int, height: Int) {
        val w = scaleVirtualDisplayDimension(width, resolutionPercent)
        val h = scaleVirtualDisplayDimension(height, resolutionPercent)
        surfaceTexture.setDefaultBufferSize(w, h)
        val surface = Surface(surfaceTexture)
        boundSurface = surface
        LauncherVirtualDisplayManager.attachSurface(context, slot, surface, w, h)
    }

    override fun onSurfaceTextureSizeChanged(surfaceTexture: SurfaceTexture, width: Int, height: Int) {
        val w = scaleVirtualDisplayDimension(width, resolutionPercent)
        val h = scaleVirtualDisplayDimension(height, resolutionPercent)
        surfaceTexture.setDefaultBufferSize(w, h)
        LauncherVirtualDisplayManager.resizeSurface(context, slot, w, h)
    }

    fun updateResolutionPercent(percent: Int) {
        if (resolutionPercent == percent) return
        resolutionPercent = percent
        val texture = surfaceTexture ?: return
        if (boundSurface == null || width <= 0 || height <= 0) return
        val w = scaleVirtualDisplayDimension(width, percent)
        val h = scaleVirtualDisplayDimension(height, percent)
        texture.setDefaultBufferSize(w, h)
        LauncherVirtualDisplayManager.resizeSurface(context, slot, w, h)
    }

    override fun onSurfaceTextureDestroyed(surfaceTexture: SurfaceTexture): Boolean {
        val surf = boundSurface
        boundSurface = null
        if (surf != null) {
            LauncherVirtualDisplayManager.detachSurfaceIfMatches(slot, surf)
        }
        return true
    }

    override fun onSurfaceTextureUpdated(surfaceTexture: SurfaceTexture) = Unit

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            parent?.requestDisallowInterceptTouchEvent(true)
        }
        LauncherVirtualDisplayManager.dispatchTouch(slot, event, width, height)
        return true
    }
}
