package vad.dashing.tbox.ui.launcher

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PixelFormat
import android.graphics.SurfaceTexture
import android.view.MotionEvent
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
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
            key(state.primarySlot) {
                VirtualDisplaySurfaceHost(
                    slot = state.primarySlot,
                    packageName = state.primaryPackage,
                    modifier = Modifier
                        .weight(leftWeight)
                        .fillMaxHeight(),
                )
            }
            if (isSplit) {
                key(state.secondarySlot) {
                    VirtualDisplaySurfaceHost(
                        slot = state.secondarySlot,
                        packageName = state.secondaryPackage,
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
    packageName: String?,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val dpiRevision by LauncherAppConfigStore.experimentalVirtualDisplayDpiRevisionFlow
        .collectAsStateWithLifecycle()
    val appDpiRevision by LauncherAppConfigStore.experimentalVirtualDisplayAppDpiRevisionFlow
        .collectAsStateWithLifecycle()
    val oneAppPerDisplayRevision by LauncherAppConfigStore.experimentalVirtualDisplayOneAppPerDisplayRevisionFlow
        .collectAsStateWithLifecycle()
    val densityDpi = remember(
        context,
        packageName,
        dpiRevision,
        appDpiRevision,
        oneAppPerDisplayRevision,
    ) {
        if (packageName.isNullOrBlank()) {
            LauncherAppConfigStore.experimentalVirtualDisplayDpi(context)
        } else {
            LauncherAppConfigStore.experimentalVirtualDisplayDpi(context, packageName)
        }
    }
    val surfaceViewRevision by LauncherAppConfigStore.experimentalVirtualDisplaySurfaceViewRevisionFlow
        .collectAsStateWithLifecycle()
    val useSurfaceView = remember(context, surfaceViewRevision) {
        LauncherAppConfigStore.experimentalVirtualDisplaySurfaceView(context)
    }
    key(useSurfaceView) {
        if (useSurfaceView) {
            AndroidView(
                factory = { ctx -> VirtualDisplaySurfaceView(ctx, slot, densityDpi) },
                modifier = modifier,
                update = { view -> view.updateDensityDpi(densityDpi) },
            )
        } else {
            AndroidView(
                factory = { ctx -> VirtualDisplayTextureView(ctx, slot, densityDpi) },
                modifier = modifier,
                update = { view -> view.updateDensityDpi(densityDpi) },
            )
        }
    }
}

@SuppressLint("ViewConstructor")
private class VirtualDisplayTextureView(
    context: Context,
    private val slot: VirtualDisplaySlot,
    private var densityDpi: Int,
) : TextureView(context), TextureView.SurfaceTextureListener {

    private var boundSurface: Surface? = null

    init {
        isOpaque = true
        isFocusable = true
        isFocusableInTouchMode = true
        surfaceTextureListener = this
    }

    override fun onSurfaceTextureAvailable(surfaceTexture: SurfaceTexture, width: Int, height: Int) {
        val w = normalizeVirtualDisplayDimension(width)
        val h = normalizeVirtualDisplayDimension(height)
        surfaceTexture.setDefaultBufferSize(w, h)
        val surface = Surface(surfaceTexture)
        boundSurface = surface
        LauncherVirtualDisplayManager.attachSurface(context, slot, surface, w, h)
    }

    override fun onSurfaceTextureSizeChanged(surfaceTexture: SurfaceTexture, width: Int, height: Int) {
        val w = normalizeVirtualDisplayDimension(width)
        val h = normalizeVirtualDisplayDimension(height)
        surfaceTexture.setDefaultBufferSize(w, h)
        LauncherVirtualDisplayManager.resizeSurface(context, slot, w, h)
    }

    fun updateDensityDpi(dpi: Int) {
        if (densityDpi == dpi) return
        densityDpi = dpi
        if (boundSurface == null || width <= 0 || height <= 0) return
        LauncherVirtualDisplayManager.resizeSurface(context, slot, width, height)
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

@SuppressLint("ViewConstructor")
private class VirtualDisplaySurfaceView(
    context: Context,
    private val slot: VirtualDisplaySlot,
    private var densityDpi: Int,
) : SurfaceView(context), SurfaceHolder.Callback {

    private var boundSurface: Surface? = null
    private var bufferWidth = 0
    private var bufferHeight = 0

    init {
        holder.setFormat(PixelFormat.OPAQUE)
        setZOrderOnTop(true)
        isFocusable = true
        isFocusableInTouchMode = true
        holder.addCallback(this)
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        updateSurface(holder, width, height)
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        updateSurface(holder, width, height)
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        val surface = boundSurface
        boundSurface = null
        bufferWidth = 0
        bufferHeight = 0
        if (surface != null) {
            LauncherVirtualDisplayManager.detachSurfaceIfMatches(slot, surface)
        }
    }

    fun updateDensityDpi(dpi: Int) {
        if (densityDpi == dpi) return
        densityDpi = dpi
        if (boundSurface == null || bufferWidth <= 0 || bufferHeight <= 0) return
        LauncherVirtualDisplayManager.resizeSurface(context, slot, bufferWidth, bufferHeight)
    }

    private fun updateSurface(holder: SurfaceHolder, surfaceWidth: Int, surfaceHeight: Int) {
        if (surfaceWidth <= 0 || surfaceHeight <= 0) return
        val surface = holder.surface
        if (!surface.isValid) return

        val w = normalizeVirtualDisplayDimension(surfaceWidth)
        val h = normalizeVirtualDisplayDimension(surfaceHeight)
        val sizeChanged = bufferWidth != w || bufferHeight != h
        val surfaceChanged = boundSurface !== surface
        bufferWidth = w
        bufferHeight = h
        boundSurface = surface
        when {
            surfaceChanged -> LauncherVirtualDisplayManager.attachSurface(context, slot, surface, w, h)
            sizeChanged -> LauncherVirtualDisplayManager.resizeSurface(context, slot, w, h)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            parent?.requestDisallowInterceptTouchEvent(true)
        }
        LauncherVirtualDisplayManager.dispatchTouch(slot, event, width, height)
        return true
    }
}
