package vad.dashing.tbox.ui.launcher

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import vad.dashing.tbox.LauncherHomeActivity
import vad.dashing.tbox.LauncherHomeActivityHolder
import java.io.File
import kotlin.math.ceil

internal data class CornerMaskWallpaperTransform(
    val scaleX: Float,
    val scaleY: Float,
    val translateX: Float,
    val translateY: Float,
)

internal fun computeCornerMaskWallpaperTransform(
    bitmapWidth: Int,
    bitmapHeight: Int,
    isPreCroppedToScreen: Boolean,
    screenLeftPx: Float,
    screenTopPx: Float,
    screenWidthPx: Float,
    screenHeightPx: Float,
    windowLeftPx: Float,
    windowTopPx: Float,
): CornerMaskWallpaperTransform {
    val bmpW = bitmapWidth.coerceAtLeast(1).toFloat()
    val bmpH = bitmapHeight.coerceAtLeast(1).toFloat()
    val scrW = screenWidthPx.coerceAtLeast(1f)
    val scrH = screenHeightPx.coerceAtLeast(1f)
    return if (isPreCroppedToScreen) {
        CornerMaskWallpaperTransform(
            scaleX = scrW / bmpW,
            scaleY = scrH / bmpH,
            translateX = screenLeftPx - windowLeftPx,
            translateY = screenTopPx - windowTopPx,
        )
    } else {
        val scale = maxOf(scrW / bmpW, scrH / bmpH)
        val scaledW = bmpW * scale
        val scaledH = bmpH * scale
        val cropOffsetX = (scrW - scaledW) / 2f
        val cropOffsetY = (scrH - scaledH) / 2f
        CornerMaskWallpaperTransform(
            scaleX = scale,
            scaleY = scale,
            translateX = screenLeftPx + cropOffsetX - windowLeftPx,
            translateY = screenTopPx + cropOffsetY - windowTopPx,
        )
    }
}

internal suspend fun loadCornerMaskWallpaperBitmap(
    context: Context,
    activeWallpaperUri: String,
    isDarkTheme: Boolean,
): Bitmap? = withContext(Dispatchers.IO) {
    val mediaType = if (activeWallpaperUri.substringAfterLast('.', "").lowercase() == "webp") {
        detectWallpaperMediaTypeFromPath(activeWallpaperUri)
    } else {
        detectWallpaperMediaType(activeWallpaperUri)
    }
    val rawBitmap = when (mediaType) {
        WallpaperMediaType.STATIC_IMAGE -> {
            loadWallpaperImageBitmap(context, activeWallpaperUri, isDarkTheme)?.asAndroidBitmap()
        }
        WallpaperMediaType.VIDEO -> {
            val file = File(activeWallpaperUri)
            val poster = extractVideoPosterBitmap(file)?.asAndroidBitmap()
            poster ?: loadWallpaperImageBitmap(context, "", isDarkTheme)?.asAndroidBitmap()
        }
        WallpaperMediaType.ANIMATED_IMAGE -> {
            val file = File(activeWallpaperUri)
            val decoded = if (file.isFile && file.length() > 0L) {
                runCatching {
                    val source = ImageDecoder.createSource(file)
                    ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                        val size = info.size
                        val maxDim = 1920
                        if (size.width > maxDim || size.height > maxDim) {
                            val scale = minOf(
                                maxDim.toFloat() / size.width.coerceAtLeast(1),
                                maxDim.toFloat() / size.height.coerceAtLeast(1),
                            )
                            decoder.setTargetSize(
                                (size.width * scale).toInt().coerceAtLeast(1),
                                (size.height * scale).toInt().coerceAtLeast(1),
                            )
                        }
                        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    }
                }.getOrNull()
            } else {
                null
            }
            decoded ?: loadWallpaperImageBitmap(context, "", isDarkTheme)?.asAndroidBitmap()
        }
    }
    rawBitmap?.let { bmp ->
        createSubtleBlurredBitmapFromAndroidBitmap(bmp)?.asAndroidBitmap() ?: bmp
    }
}

internal object LauncherVirtualDisplayCornerMaskOverlay {

    private const val ADD_VIEW_RETRY_DELAY_MS = 50L
    private const val ADD_VIEW_MAX_RETRIES = 6

    private class SlotMaskEntry {
        var view: CornerMaskView? = null
        var attachedToken: IBinder? = null
        var lastWinX: Int = Int.MIN_VALUE
        var lastWinY: Int = Int.MIN_VALUE
        var lastWinW: Int = -1
        var lastWinH: Int = -1
        var pendingAddViewRetry: Runnable? = null
    }

    private data class SlotUpdateRequest(
        val context: Context,
        val slot: VirtualDisplaySlot,
        val cardBounds: Rect?,
        val screenBounds: Rect?,
        val cornerRadiusPx: Float,
        val borderEnabled: Boolean,
        val isDarkTheme: Boolean,
        val wallpaperBitmap: Bitmap?,
        val isPreCroppedToScreen: Boolean,
        val visible: Boolean,
    )

    private val entries = VirtualDisplaySlot.entries.associateWith { SlotMaskEntry() }
    private val mainHandler = Handler(Looper.getMainLooper())

    fun updateSlot(
        context: Context,
        slot: VirtualDisplaySlot,
        cardBounds: Rect?,
        screenBounds: Rect?,
        cornerRadiusPx: Float,
        borderEnabled: Boolean,
        isDarkTheme: Boolean,
        wallpaperBitmap: Bitmap?,
        isPreCroppedToScreen: Boolean,
        visible: Boolean,
    ) {
        updateSlot(
            request = SlotUpdateRequest(
                context = context,
                slot = slot,
                cardBounds = cardBounds,
                screenBounds = screenBounds,
                cornerRadiusPx = cornerRadiusPx,
                borderEnabled = borderEnabled,
                isDarkTheme = isDarkTheme,
                wallpaperBitmap = wallpaperBitmap,
                isPreCroppedToScreen = isPreCroppedToScreen,
                visible = visible,
            ),
            addViewRetryCount = 0,
        )
    }

    private fun updateSlot(request: SlotUpdateRequest, addViewRetryCount: Int) {
        val context = request.context
        val slot = request.slot
        val cardBounds = request.cardBounds
        val cornerRadiusPx = request.cornerRadiusPx
        val entry = entries.getValue(slot)
        cancelAddViewRetry(entry)

        val activity = LauncherHomeActivityHolder.instance ?: (context as? LauncherHomeActivity)
        val token = activity?.window?.decorView?.windowToken
        if (!request.visible ||
            activity == null ||
            activity.isFinishing ||
            activity.isDestroyed ||
            token == null ||
            cardBounds == null ||
            cardBounds.width() <= 4 ||
            cardBounds.height() <= 4 ||
            cornerRadiusPx <= 0.5f
        ) {
            hideSlot(slot)
            return
        }

        val density = activity.resources.displayMetrics.density
        val borderWidthPx = if (request.borderEnabled) {
            FLOATING_CARD_BORDER_WIDTH.value * density
        } else {
            0f
        }
        val shadowSpreadPx = FLOATING_CARD_SHADOW_SPREAD.value * density
        val padPx = if (request.borderEnabled) ceil(borderWidthPx).toInt().coerceAtLeast(1) else 0

        val winLeft = cardBounds.left - padPx
        val winTop = cardBounds.top - padPx
        val winWidth = cardBounds.width() + padPx * 2
        val winHeight = cardBounds.height() + padPx * 2

        val wm = activity.getSystemService(Context.WINDOW_SERVICE) as WindowManager

        if (entry.view != null && entry.attachedToken !== token) {
            removeEntryView(wm, entry)
        }

        val maskView = entry.view ?: CornerMaskView(activity).also { created ->
            val params = createLayoutParams(
                activity = activity,
                slot = slot,
                token = token,
                widthPx = winWidth,
                heightPx = winHeight,
                x = winLeft,
                y = winTop,
            )
            val added = runCatching { wm.addView(created, params) }
                .onFailure { err ->
                    if (err is WindowManager.BadTokenException) {
                        // Expected transient race while the HOME window is being re-created.
                        android.util.Log.w(
                            "VdCornerMask",
                            "addView failed slot=$slot retry=$addViewRetryCount: ${err.message}",
                        )
                    } else {
                        android.util.Log.w(
                            "VdCornerMask",
                            "addView failed slot=$slot retry=$addViewRetryCount: ${err.message}",
                            err,
                        )
                    }
                    vad.dashing.tbox.DclLogRecorder.log(
                        "VD_MASK",
                        "addView failed slot=$slot retry=$addViewRetryCount: ${err.message}",
                    )
                }
                .isSuccess
            if (!added) {
                scheduleAddViewRetry(request, addViewRetryCount, entry)
                return
            }
            entry.view = created
            entry.attachedToken = token
            entry.lastWinX = winLeft
            entry.lastWinY = winTop
            entry.lastWinW = winWidth
            entry.lastWinH = winHeight
        }

        if (entry.lastWinX != winLeft ||
            entry.lastWinY != winTop ||
            entry.lastWinW != winWidth ||
            entry.lastWinH != winHeight
        ) {
            val params = maskView.layoutParams as? WindowManager.LayoutParams
            if (params != null) {
                params.x = winLeft
                params.y = winTop
                params.width = winWidth
                params.height = winHeight
                val applyWindowLayout = {
                    val applied = runCatching { wm.updateViewLayout(maskView, params) }
                        .onFailure { err ->
                            android.util.Log.w(
                                "VdCornerMask",
                                "updateViewLayout failed slot=$slot: ${err.message}",
                                err,
                            )
                            vad.dashing.tbox.DclLogRecorder.log(
                                "VD_MASK",
                                "updateViewLayout failed slot=$slot: ${err.message}",
                            )
                        }
                        .isSuccess
                    if (applied) {
                        entry.lastWinX = params.x
                        entry.lastWinY = params.y
                        entry.lastWinW = params.width
                        entry.lastWinH = params.height
                    }
                    applied
                }
                if (!applyWindowLayout()) {
                    maskView.postOnAnimation {
                        if (entry.view === maskView &&
                            maskView.isAttachedToWindow &&
                            maskView.layoutParams === params
                        ) {
                            applyWindowLayout()
                        }
                    }
                }
            }
        }

        val resolvedScreenBounds = request.screenBounds ?: cardBounds
        val fallbackBgArgb = if (request.isDarkTheme) {
            Color(0xFF0B1120).toArgb()
        } else {
            Color(0xFFF1F5F9).toArgb()
        }
        maskView.updateMaskState(
            cardWidth = cardBounds.width().toFloat(),
            cardHeight = cardBounds.height().toFloat(),
            padPx = padPx.toFloat(),
            cornerRadiusPx = cornerRadiusPx,
            borderEnabled = request.borderEnabled,
            borderWidthPx = borderWidthPx,
            shadowSpreadPx = shadowSpreadPx,
            isDarkTheme = request.isDarkTheme,
            wallpaperBitmap = request.wallpaperBitmap,
            isPreCroppedToScreen = request.isPreCroppedToScreen,
            screenLeftPx = resolvedScreenBounds.left.toFloat(),
            screenTopPx = resolvedScreenBounds.top.toFloat(),
            screenWidthPx = resolvedScreenBounds.width().toFloat(),
            screenHeightPx = resolvedScreenBounds.height().toFloat(),
            windowLeftPx = winLeft.toFloat(),
            windowTopPx = winTop.toFloat(),
            fallbackBgArgb = fallbackBgArgb,
        )
    }

    fun hideSlot(slot: VirtualDisplaySlot) {
        val entry = entries[slot] ?: return
        cancelAddViewRetry(entry)
        val view = entry.view ?: return
        val wm = view.context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
        if (wm != null) {
            removeEntryView(wm, entry)
        } else {
            entry.view = null
            entry.attachedToken = null
        }
    }

    fun hideAll() {
        VirtualDisplaySlot.entries.forEach { hideSlot(it) }
    }

    private fun scheduleAddViewRetry(
        request: SlotUpdateRequest,
        addViewRetryCount: Int,
        entry: SlotMaskEntry,
    ) {
        if (addViewRetryCount >= ADD_VIEW_MAX_RETRIES) return
        val retry = Runnable {
            entry.pendingAddViewRetry = null
            updateSlot(request, addViewRetryCount + 1)
        }
        entry.pendingAddViewRetry = retry
        mainHandler.postDelayed(retry, ADD_VIEW_RETRY_DELAY_MS)
        vad.dashing.tbox.DclLogRecorder.log(
            "VD_MASK",
            "addView retry scheduled slot=${request.slot} attempt=${addViewRetryCount + 1}",
        )
    }

    private fun cancelAddViewRetry(entry: SlotMaskEntry) {
        entry.pendingAddViewRetry?.let(mainHandler::removeCallbacks)
        entry.pendingAddViewRetry = null
    }

    private fun removeEntryView(wm: WindowManager, entry: SlotMaskEntry) {
        val view = entry.view ?: return
        runCatching { wm.removeViewImmediate(view) }
        entry.view = null
        entry.attachedToken = null
        entry.lastWinX = Int.MIN_VALUE
        entry.lastWinY = Int.MIN_VALUE
        entry.lastWinW = -1
        entry.lastWinH = -1
    }

    @Suppress("DEPRECATION")
    private fun createLayoutParams(
        activity: LauncherHomeActivity,
        slot: VirtualDisplaySlot,
        token: IBinder,
        widthPx: Int,
        heightPx: Int,
        x: Int,
        y: Int,
    ): WindowManager.LayoutParams {
        return WindowManager.LayoutParams(
            widthPx,
            heightPx,
            WindowManager.LayoutParams.TYPE_APPLICATION_SUB_PANEL,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT,
        ).apply {
            this.token = token
            gravity = Gravity.TOP or Gravity.START
            this.x = x
            this.y = y
            packageName = activity.packageName
            title = "VdCornerMask_${slot.name}"
        }
    }
}

@SuppressLint("ViewConstructor")
private class CornerMaskView(context: Context) : View(context) {

    private val wallpaperPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }

    private val tlPath = Path()
    private val trPath = Path()
    private val brPath = Path()
    private val blPath = Path()
    private val borderRect = RectF()
    private val shaderMatrix = Matrix()

    private var tlShadowShader: Shader? = null
    private var trShadowShader: Shader? = null
    private var brShadowShader: Shader? = null
    private var blShadowShader: Shader? = null

    private var cardWidth = 0f
    private var cardHeight = 0f
    private var padPx = 0f
    private var cornerRadiusPx = 0f
    private var borderEnabled = false
    private var borderWidthPx = 0f
    private var borderCornerRadiusPx = 0f
    private var shadowSpreadPx = 0f
    private var isDarkTheme = true
    private var fallbackBgArgb = android.graphics.Color.BLACK

    private var lastBitmap: Bitmap? = null
    private var lastShader: BitmapShader? = null
    private var lastIsPreCropped = false
    private var lastScreenLeft = Float.NaN
    private var lastScreenTop = Float.NaN
    private var lastScreenWidth = Float.NaN
    private var lastScreenHeight = Float.NaN
    private var lastWinLeft = Float.NaN
    private var lastWinTop = Float.NaN

    init {
        setWillNotDraw(false)
    }

    fun updateMaskState(
        cardWidth: Float,
        cardHeight: Float,
        padPx: Float,
        cornerRadiusPx: Float,
        borderEnabled: Boolean,
        borderWidthPx: Float,
        shadowSpreadPx: Float,
        isDarkTheme: Boolean,
        wallpaperBitmap: Bitmap?,
        isPreCroppedToScreen: Boolean,
        screenLeftPx: Float,
        screenTopPx: Float,
        screenWidthPx: Float,
        screenHeightPx: Float,
        windowLeftPx: Float,
        windowTopPx: Float,
        fallbackBgArgb: Int,
    ) {
        val geometryChanged = this.cardWidth != cardWidth ||
            this.cardHeight != cardHeight ||
            this.padPx != padPx ||
            this.cornerRadiusPx != cornerRadiusPx ||
            this.borderEnabled != borderEnabled ||
            this.borderWidthPx != borderWidthPx ||
            this.shadowSpreadPx != shadowSpreadPx ||
            this.isDarkTheme != isDarkTheme

        val transformChanged = this.lastBitmap !== wallpaperBitmap ||
            this.lastIsPreCropped != isPreCroppedToScreen ||
            this.lastScreenLeft != screenLeftPx ||
            this.lastScreenTop != screenTopPx ||
            this.lastScreenWidth != screenWidthPx ||
            this.lastScreenHeight != screenHeightPx ||
            this.lastWinLeft != windowLeftPx ||
            this.lastWinTop != windowTopPx

        val fallbackChanged = this.fallbackBgArgb != fallbackBgArgb

        if (!geometryChanged && !transformChanged && !fallbackChanged) return

        this.cardWidth = cardWidth
        this.cardHeight = cardHeight
        this.padPx = padPx
        this.cornerRadiusPx = cornerRadiusPx
        this.borderEnabled = borderEnabled
        this.borderWidthPx = borderWidthPx
        this.shadowSpreadPx = shadowSpreadPx
        this.isDarkTheme = isDarkTheme
        this.fallbackBgArgb = fallbackBgArgb

        if (geometryChanged) {
            rebuildGeometry()
        }
        if (transformChanged || fallbackChanged) {
            rebuildWallpaperShader(
                bitmap = wallpaperBitmap,
                isPreCroppedToScreen = isPreCroppedToScreen,
                screenLeftPx = screenLeftPx,
                screenTopPx = screenTopPx,
                screenWidthPx = screenWidthPx,
                screenHeightPx = screenHeightPx,
                windowLeftPx = windowLeftPx,
                windowTopPx = windowTopPx,
            )
        }
        invalidate()
    }

    private fun rebuildGeometry() {
        val cLeft = padPx
        val cTop = padPx
        val cRight = padPx + cardWidth
        val cBottom = padPx + cardHeight
        val r = cornerRadiusPx.coerceIn(0f, minOf(cardWidth, cardHeight) / 2f)

        tlPath.reset()
        trPath.reset()
        brPath.reset()
        blPath.reset()

        if (r > 0.5f) {
            tlPath.moveTo(cLeft, cTop)
            tlPath.lineTo(cLeft + r, cTop)
            tlPath.arcTo(RectF(cLeft, cTop, cLeft + 2f * r, cTop + 2f * r), 270f, -90f, false)
            tlPath.close()

            trPath.moveTo(cRight, cTop)
            trPath.lineTo(cRight, cTop + r)
            trPath.arcTo(RectF(cRight - 2f * r, cTop, cRight, cTop + 2f * r), 0f, -90f, false)
            trPath.close()

            brPath.moveTo(cRight, cBottom)
            brPath.lineTo(cRight - r, cBottom)
            brPath.arcTo(RectF(cRight - 2f * r, cBottom - 2f * r, cRight, cBottom), 90f, -90f, false)
            brPath.close()

            blPath.moveTo(cLeft, cBottom)
            blPath.lineTo(cLeft, cBottom - r)
            blPath.arcTo(RectF(cLeft, cBottom - 2f * r, cLeft + 2f * r, cBottom), 180f, -90f, false)
            blPath.close()
        }

        val spread = shadowSpreadPx.coerceAtLeast(1f)
        val totalShadowRadius = (r + spread).coerceAtLeast(1f)
        val startFrac = (r / totalShadowRadius).coerceIn(0f, 0.99f)
        val stop1 = startFrac + (1f - startFrac) * 0.28f
        val stop2 = startFrac + (1f - startFrac) * 0.60f
        val shadowBase = if (isDarkTheme) Color.Black else Color(0xFF0F172A)
        val peakAlpha = if (isDarkTheme) {
            FLOATING_CARD_SHADOW_ALPHA_DARK
        } else {
            FLOATING_CARD_SHADOW_ALPHA_LIGHT
        }
        val colors = intArrayOf(
            shadowBase.copy(alpha = peakAlpha).toArgb(),
            shadowBase.copy(alpha = peakAlpha).toArgb(),
            shadowBase.copy(alpha = peakAlpha * 0.56f).toArgb(),
            shadowBase.copy(alpha = peakAlpha * 0.20f).toArgb(),
            android.graphics.Color.TRANSPARENT,
        )
        val positions = floatArrayOf(0f, startFrac, stop1, stop2, 1f)

        tlShadowShader = RadialGradient(
            cLeft + r,
            cTop + r,
            totalShadowRadius,
            colors,
            positions,
            Shader.TileMode.CLAMP,
        )
        trShadowShader = RadialGradient(
            cRight - r,
            cTop + r,
            totalShadowRadius,
            colors,
            positions,
            Shader.TileMode.CLAMP,
        )
        brShadowShader = RadialGradient(
            cRight - r,
            cBottom - r,
            totalShadowRadius,
            colors,
            positions,
            Shader.TileMode.CLAMP,
        )
        blShadowShader = RadialGradient(
            cLeft + r,
            cBottom - r,
            totalShadowRadius,
            colors,
            positions,
            Shader.TileMode.CLAMP,
        )

        val halfBorder = borderWidthPx / 2f
        borderRect.set(
            cLeft - halfBorder,
            cTop - halfBorder,
            cRight + halfBorder,
            cBottom + halfBorder,
        )
        borderCornerRadiusPx = r + halfBorder
        borderPaint.strokeWidth = borderWidthPx
        borderPaint.color = if (isDarkTheme) {
            Color.White.copy(alpha = 0.20f).toArgb()
        } else {
            Color(0xFF0F172A).copy(alpha = 0.16f).toArgb()
        }
    }

    private fun rebuildWallpaperShader(
        bitmap: Bitmap?,
        isPreCroppedToScreen: Boolean,
        screenLeftPx: Float,
        screenTopPx: Float,
        screenWidthPx: Float,
        screenHeightPx: Float,
        windowLeftPx: Float,
        windowTopPx: Float,
    ) {
        val validBitmap = bitmap?.takeIf { !it.isRecycled && it.width > 0 && it.height > 0 }
        if (validBitmap == null) {
            lastBitmap = null
            lastShader = null
            wallpaperPaint.shader = null
            wallpaperPaint.color = fallbackBgArgb
        } else {
            val shader = if (lastBitmap === validBitmap && lastShader != null) {
                lastShader!!
            } else {
                BitmapShader(validBitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).also {
                    lastShader = it
                }
            }
            val transform = computeCornerMaskWallpaperTransform(
                bitmapWidth = validBitmap.width,
                bitmapHeight = validBitmap.height,
                isPreCroppedToScreen = isPreCroppedToScreen,
                screenLeftPx = screenLeftPx,
                screenTopPx = screenTopPx,
                screenWidthPx = screenWidthPx,
                screenHeightPx = screenHeightPx,
                windowLeftPx = windowLeftPx,
                windowTopPx = windowTopPx,
            )
            shaderMatrix.reset()
            shaderMatrix.setScale(transform.scaleX, transform.scaleY)
            shaderMatrix.postTranslate(transform.translateX, transform.translateY)
            shader.setLocalMatrix(shaderMatrix)
            wallpaperPaint.shader = shader
            lastBitmap = validBitmap
        }
        lastIsPreCropped = isPreCroppedToScreen
        lastScreenLeft = screenLeftPx
        lastScreenTop = screenTopPx
        lastScreenWidth = screenWidthPx
        lastScreenHeight = screenHeightPx
        lastWinLeft = windowLeftPx
        lastWinTop = windowTopPx
    }

    override fun onDraw(canvas: Canvas) {
        if (cardWidth <= 0f || cardHeight <= 0f) return
        if (cornerRadiusPx > 0.5f) {
            canvas.drawPath(tlPath, wallpaperPaint)
            canvas.drawPath(trPath, wallpaperPaint)
            canvas.drawPath(brPath, wallpaperPaint)
            canvas.drawPath(blPath, wallpaperPaint)

            tlShadowShader?.let {
                shadowPaint.shader = it
                canvas.drawPath(tlPath, shadowPaint)
            }
            trShadowShader?.let {
                shadowPaint.shader = it
                canvas.drawPath(trPath, shadowPaint)
            }
            brShadowShader?.let {
                shadowPaint.shader = it
                canvas.drawPath(brPath, shadowPaint)
            }
            blShadowShader?.let {
                shadowPaint.shader = it
                canvas.drawPath(blPath, shadowPaint)
            }
        }
        if (borderEnabled && borderWidthPx > 0f) {
            canvas.drawRoundRect(
                borderRect,
                borderCornerRadiusPx,
                borderCornerRadiusPx,
                borderPaint,
            )
        }
    }
}
