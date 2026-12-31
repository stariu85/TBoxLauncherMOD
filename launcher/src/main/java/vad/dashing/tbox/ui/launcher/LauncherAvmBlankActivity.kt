package vad.dashing.tbox.ui.launcher

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.PixelCopy
import android.view.View
import android.view.WindowManager
import android.widget.ImageView
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import vad.dashing.tbox.LauncherHomeActivityHolder
import vad.dashing.tbox.LauncherVehicleSettingsActivity
import vad.dashing.tbox.LauncherWindowState
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Snapshot holder capturing the desktop (Home screen) before launching [LauncherAvmBlankActivity].
 * Retains snapshot in memory so activations of 360 camera reuse the cached desktop snapshot instantly.
 * Captures after initial startup completes (once wallpaper and 3D model are ready) and
 * invalidates/recaptures when theme or desktop wallpaper changes.
 */
object LauncherHomeSnapshotHolder {
    private const val TAG = "LauncherHomeSnapshot"
    internal const val THEME_CHANGE_CAPTURE_DELAY_MS = 2_000L
    internal const val SETTINGS_CLOSE_CAPTURE_DELAY_MS = 500L
    internal const val SNAPSHOT_READY_SETTLE_DELAY_MS = 300L
    internal const val READINESS_FALLBACK_TIMEOUT_MS = 10_000L
    private const val SCREENCAP_TIMEOUT_MS = 3_000L

    private val snapshotScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val screencapExecutor = Executors.newCachedThreadPool { r ->
        Thread(
            {
                LauncherCpuAffinity.applyOptionalServiceBackgroundAffinityOnCurrentThread("dcl-screencap")
                r.run()
            },
            "dcl-screencap",
        ).apply { isDaemon = true }
    }

    @Volatile
    var lastSnapshot: Bitmap? = null
        private set

    @Volatile
    internal var snapshotDarkTheme: Boolean? = null
        private set

    @Volatile
    internal var pendingThemeRefresh: Boolean = false
        private set

    @Volatile
    internal var startupReady: Boolean = false
        private set

    @Volatile
    private var lastThemeChangeElapsedMs: Long = 0L

    private val mainHandler: Handler? by lazy {
        Looper.getMainLooper()?.let { Handler(it) }
    }
    private var themeRefreshRunnable: Runnable? = null

    private fun safeElapsedRealtime(): Long =
        runCatching { SystemClock.elapsedRealtime() }.getOrDefault(0L)

    private fun currentDarkTheme(): Boolean =
        runCatching { LauncherThemeState.darkTheme }.getOrDefault(true)

    internal fun isSnapshotValidForTheme(
        hasBitmap: Boolean,
        snapshotDarkTheme: Boolean?,
        currentDarkTheme: Boolean,
    ): Boolean = hasBitmap && snapshotDarkTheme == currentDarkTheme

    internal fun shouldInvalidateSnapshotForWallpaperChange(
        isDarkWallpaper: Boolean?,
        currentDarkTheme: Boolean,
    ): Boolean = isDarkWallpaper == null || isDarkWallpaper == currentDarkTheme

    internal fun shouldBypassReadinessWait(
        lastChangeElapsedMs: Long,
        nowElapsedMs: Long,
    ): Boolean = lastChangeElapsedMs > 0L && (nowElapsedMs - lastChangeElapsedMs) >= READINESS_FALLBACK_TIMEOUT_MS

    internal fun canCaptureDesktopSnapshot(
        avmActive: Boolean,
        blankActivityShowing: Boolean,
        vehicleSettingsOpen: Boolean,
        firstDrawComplete: Boolean,
        activityAlive: Boolean,
        activityStarted: Boolean,
        startupReady: Boolean = true,
        overlayHoldActive: Boolean = false,
        inHomeOverlayOpen: Boolean = false,
        foreignAppPresent: Boolean = false,
        wallpaperReady: Boolean = true,
        carModelReady: Boolean = true,
    ): Boolean = !avmActive &&
        !blankActivityShowing &&
        !vehicleSettingsOpen &&
        firstDrawComplete &&
        activityAlive &&
        activityStarted &&
        startupReady &&
        !overlayHoldActive &&
        !inHomeOverlayOpen &&
        !foreignAppPresent &&
        wallpaperReady &&
        carModelReady

    internal fun computeRemainingRefreshDelayMs(
        lastThemeChangeElapsedMs: Long,
        nowElapsedMs: Long,
        minDelayMs: Long,
    ): Long {
        val elapsed = (nowElapsedMs - lastThemeChangeElapsedMs).coerceAtLeast(0L)
        return (THEME_CHANGE_CAPTURE_DELAY_MS - elapsed).coerceAtLeast(minDelayMs)
    }

    @Synchronized
    fun hasValidSnapshot(): Boolean {
        val bmp = lastSnapshot
        return isSnapshotValidForTheme(
            hasBitmap = bmp != null && !bmp.isRecycled,
            snapshotDarkTheme = snapshotDarkTheme,
            currentDarkTheme = currentDarkTheme(),
        )
    }

    @Synchronized
    fun validSnapshotForCurrentTheme(): Bitmap? {
        val bmp = lastSnapshot ?: return null
        if (bmp.isRecycled) return null
        return if (snapshotDarkTheme == currentDarkTheme()) bmp else null
    }

    /**
     * Called once initial staged warmup finishes and desktop wallpaper/3D model are ready.
     */
    fun onStartupReady(activity: Activity, timedOut: Boolean = false) {
        startupReady = true
        if (timedOut && lastThemeChangeElapsedMs == 0L) {
            lastThemeChangeElapsedMs = (safeElapsedRealtime() - READINESS_FALLBACK_TIMEOUT_MS).coerceAtLeast(1L)
        } else if (lastThemeChangeElapsedMs == 0L) {
            lastThemeChangeElapsedMs = safeElapsedRealtime()
        }
        if (!hasValidSnapshot() || pendingThemeRefresh) {
            pendingThemeRefresh = true
            captureDesktopSnapshotIfReady(activity)
        }
    }

    /**
     * Called when launcher light/dark theme changes.
     * Clears any cached snapshot from the previous theme and schedules a fresh desktop snapshot
     * after [THEME_CHANGE_CAPTURE_DELAY_MS] so the UI, wallpaper and 3D model finish redrawing.
     */
    fun onThemeChanged(darkTheme: Boolean) {
        runCatching {
            Log.i(
                TAG,
                "Theme changed (darkTheme=$darkTheme) -> invalidating stale snapshot and scheduling refresh in ${THEME_CHANGE_CAPTURE_DELAY_MS}ms",
            )
        }
        lastThemeChangeElapsedMs = safeElapsedRealtime()
        pendingThemeRefresh = true
        LauncherDesktopWallpaperReadiness.markNotReady()
        if (snapshotDarkTheme != darkTheme) {
            clearSnapshot(recycleBitmap = !LauncherAvmBlankActivity.isShowing())
        }
        LauncherAvmBlankActivity.onThemeChanged()
        scheduleDesktopSnapshotRefresh(THEME_CHANGE_CAPTURE_DELAY_MS)
    }

    /**
     * Called when desktop wallpaper URI or scale mode changes.
     * Invalidates the cached snapshot if the change affects the currently active theme
     * and schedules recapture once the new wallpaper finishes loading.
     */
    fun onWallpaperChanged(isDarkWallpaper: Boolean? = null) {
        val activeDark = currentDarkTheme()
        if (!shouldInvalidateSnapshotForWallpaperChange(isDarkWallpaper, activeDark)) {
            return
        }
        runCatching {
            Log.i(
                TAG,
                "Wallpaper changed (isDarkWallpaper=$isDarkWallpaper, activeDark=$activeDark) -> invalidating stale snapshot and scheduling refresh",
            )
        }
        lastThemeChangeElapsedMs = safeElapsedRealtime()
        pendingThemeRefresh = true
        LauncherDesktopWallpaperReadiness.markNotReady()
        clearSnapshot(recycleBitmap = !LauncherAvmBlankActivity.isShowing())
        LauncherAvmBlankActivity.onThemeChanged()
        scheduleDesktopSnapshotRefresh(THEME_CHANGE_CAPTURE_DELAY_MS)
    }

    /**
     * Called when desktop wallpaper finishes loading and renders a frame.
     */
    fun onWallpaperReady() {
        if (!startupReady) return
        if (!pendingThemeRefresh && hasValidSnapshot()) return
        val delayMs = computeRemainingRefreshDelayMs(
            lastThemeChangeElapsedMs = lastThemeChangeElapsedMs,
            nowElapsedMs = safeElapsedRealtime(),
            minDelayMs = SNAPSHOT_READY_SETTLE_DELAY_MS,
        )
        scheduleDesktopSnapshotRefresh(delayMs)
    }

    /**
     * Called when the home 3D car model reaches ready state.
     */
    fun onCarModelReady() {
        if (!startupReady) return
        if (!pendingThemeRefresh && hasValidSnapshot()) return
        val delayMs = computeRemainingRefreshDelayMs(
            lastThemeChangeElapsedMs = lastThemeChangeElapsedMs,
            nowElapsedMs = safeElapsedRealtime(),
            minDelayMs = SNAPSHOT_READY_SETTLE_DELAY_MS,
        )
        scheduleDesktopSnapshotRefresh(delayMs)
    }

    /**
     * Called from [vad.dashing.tbox.LauncherHomeActivity.onResume] when Home is visible without foreign apps.
     */
    @Suppress("UNUSED_PARAMETER")
    fun onHomeResumed(activity: Activity) {
        if (!startupReady) return
        if (pendingThemeRefresh || !hasValidSnapshot()) {
            val delayMs = computeRemainingRefreshDelayMs(
                lastThemeChangeElapsedMs = lastThemeChangeElapsedMs,
                nowElapsedMs = safeElapsedRealtime(),
                minDelayMs = SETTINGS_CLOSE_CAPTURE_DELAY_MS,
            )
            scheduleDesktopSnapshotRefresh(delayMs)
        }
    }

    /**
     * Called when in-window settings or desktop overlays close so a deferred snapshot can be captured.
     */
    fun onDesktopOverlaysClosed() {
        if (!startupReady) return
        if (!pendingThemeRefresh && hasValidSnapshot()) return
        val delayMs = computeRemainingRefreshDelayMs(
            lastThemeChangeElapsedMs = lastThemeChangeElapsedMs,
            nowElapsedMs = safeElapsedRealtime(),
            minDelayMs = SETTINGS_CLOSE_CAPTURE_DELAY_MS,
        )
        scheduleDesktopSnapshotRefresh(delayMs)
    }

    /**
     * Called when 360 camera (AVM) closes so a theme/wallpaper change that occurred during AVM triggers a desktop snapshot.
     */
    fun onAvmClosed() {
        if (!startupReady) return
        if (!pendingThemeRefresh && hasValidSnapshot()) return
        val delayMs = computeRemainingRefreshDelayMs(
            lastThemeChangeElapsedMs = lastThemeChangeElapsedMs,
            nowElapsedMs = safeElapsedRealtime(),
            minDelayMs = THEME_CHANGE_CAPTURE_DELAY_MS,
        )
        scheduleDesktopSnapshotRefresh(delayMs)
    }

    fun scheduleDesktopSnapshotRefresh(delayMs: Long = THEME_CHANGE_CAPTURE_DELAY_MS) {
        val handler = mainHandler ?: return
        handler.post {
            themeRefreshRunnable?.let { handler.removeCallbacks(it) }
            val runnable = Runnable {
                themeRefreshRunnable = null
                captureDesktopSnapshotIfReady()
            }
            themeRefreshRunnable = runnable
            handler.postDelayed(runnable, delayMs)
        }
    }

    private fun captureDesktopSnapshotIfReady(activityOverride: Activity? = null) {
        val act = activityOverride ?: LauncherHomeActivityHolder.instance
        val nowMs = safeElapsedRealtime()
        val readinessTimedOut = shouldBypassReadinessWait(lastThemeChangeElapsedMs, nowMs)
        val requiresCarModel = act != null &&
            LauncherAppConfigStore.adasPanelVisible(act) &&
            LauncherAppConfigStore.carModelVisible(act)
        val wallpaperReady = LauncherDesktopWallpaperReadiness.isReady.value || readinessTimedOut
        val carModelReady = !requiresCarModel || LauncherCarRenderTracker.activeModelReady.value || readinessTimedOut
        val inHomeOverlayOpen = LauncherNewSettingsOverlayWindow.isShowing() ||
            LauncherDialerOverlayWindow.isShowing() ||
            LauncherVehicleSettingsOverlayWindow.isShowing() ||
            LauncherVehicleSettingsActivity.isOpen() ||
            LauncherAppDrawerWindow.isShowing() ||
            LauncherTopShadeWindow.isShowing()
        val foreignAppPresent = act != null &&
            (LauncherWindowState.hiddenForExternalApp || findForeignAppTask(act) != null)
        val lifecycleState = (act as? LifecycleOwner)?.lifecycle?.currentState
        val canCapture = canCaptureDesktopSnapshot(
            avmActive = LauncherAvmRepository.isAvmActive.value,
            blankActivityShowing = LauncherAvmBlankActivity.isShowing() || LauncherScreenOffActivity.isShowing(),
            vehicleSettingsOpen = LauncherVehicleSettingsUiState.open,
            firstDrawComplete = LauncherHomeActivityHolder.isFirstDrawComplete,
            activityAlive = act != null && !act.isFinishing && !act.isDestroyed,
            activityStarted = lifecycleState?.isAtLeast(Lifecycle.State.STARTED) == true,
            startupReady = startupReady,
            overlayHoldActive = LauncherOverlayElevator.overlayHoldActive,
            inHomeOverlayOpen = inHomeOverlayOpen,
            foreignAppPresent = foreignAppPresent,
            wallpaperReady = wallpaperReady,
            carModelReady = carModelReady,
        )
        if (!canCapture || act == null) {
            Log.i(
                TAG,
                "Deferring desktop snapshot (avm=${LauncherAvmRepository.isAvmActive.value}, " +
                    "blank=${LauncherAvmBlankActivity.isShowing()}, settings=${LauncherVehicleSettingsUiState.open}, " +
                    "overlayHold=${LauncherOverlayElevator.overlayHoldActive}, overlay=$inHomeOverlayOpen, " +
                    "foreign=$foreignAppPresent, wallpaperReady=$wallpaperReady, carModelReady=$carModelReady, " +
                    "startupReady=$startupReady, started=$lifecycleState)",
            )
            return
        }
        val targetDarkTheme = currentDarkTheme()
        captureViaPixelCopy(
            activity = act,
            targetDarkTheme = targetDarkTheme,
            allowScreencapFallback = false,
            onComplete = {},
        )
    }

    fun captureSnapshot(activity: Activity?, onComplete: () -> Unit) {
        if (hasValidSnapshot()) {
            Log.i(TAG, "Reusing cached screen snapshot")
            mainHandler?.post { onComplete() } ?: onComplete()
            return
        }

        val targetDarkTheme = currentDarkTheme()
        val act = activity ?: LauncherHomeActivityHolder.instance
        if (act != null && !act.isFinishing && !act.isDestroyed) {
            captureViaPixelCopy(
                activity = act,
                targetDarkTheme = targetDarkTheme,
                allowScreencapFallback = true,
                onComplete = onComplete,
            )
        } else {
            launchScreencapFallback(targetDarkTheme, onComplete)
        }
    }

    private fun launchScreencapFallback(targetDarkTheme: Boolean, onComplete: () -> Unit) {
        snapshotScope.launch {
            val bitmap = captureViaScreencap()
            if (bitmap != null) {
                if (currentDarkTheme() == targetDarkTheme) {
                    updateSnapshot(bitmap, targetDarkTheme, markDesktopCaptured = false)
                } else {
                    bitmap.recycle()
                }
            }
            mainHandler?.post { onComplete() } ?: onComplete()
        }
    }

    private fun captureViaScreencap(): Bitmap? {
        var process: Process? = null
        return try {
            process = ProcessBuilder("screencap", "-p")
                .redirectErrorStream(false)
                .start()
            val proc = process
            runCatching { proc.outputStream.close() }
            val bitmapFuture = screencapExecutor.submit<Bitmap?> {
                proc.inputStream.buffered().use { input ->
                    BitmapFactory.decodeStream(input)
                }
            }
            val stderrFuture = screencapExecutor.submit {
                runCatching {
                    proc.errorStream.use { err ->
                        val buf = ByteArray(1024)
                        while (err.read(buf) > 0) {
                            // Drain stderr to avoid child pipe deadlock.
                        }
                    }
                }
            }
            val finished = proc.waitFor(SCREENCAP_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            if (!finished) {
                proc.destroyForcibly()
                bitmapFuture.cancel(true)
                stderrFuture.cancel(true)
                Log.w(TAG, "screencap timed out after ${SCREENCAP_TIMEOUT_MS}ms")
                return null
            }
            val bitmap = runCatching { bitmapFuture.get(500L, TimeUnit.MILLISECONDS) }.getOrNull()
            runCatching { stderrFuture.get(200L, TimeUnit.MILLISECONDS) }
            if (bitmap != null && bitmap.width > 0 && bitmap.height > 0) {
                Log.i(TAG, "Captured screen snapshot via screencap ${bitmap.width}x${bitmap.height}")
                bitmap
            } else {
                bitmap?.recycle()
                null
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed screencap execution", e)
            process?.destroyForcibly()
            null
        } finally {
            process?.let { p ->
                runCatching { p.inputStream.close() }
                runCatching { p.errorStream.close() }
                runCatching { p.outputStream.close() }
                if (p.isAlive) {
                    runCatching { p.destroyForcibly() }
                }
            }
        }
    }

    private fun captureViaPixelCopy(
        activity: Activity?,
        targetDarkTheme: Boolean,
        allowScreencapFallback: Boolean,
        onComplete: () -> Unit,
    ) {
        val act = activity ?: LauncherHomeActivityHolder.instance ?: run {
            onComplete()
            return
        }
        if (act.isFinishing || act.isDestroyed) {
            onComplete()
            return
        }
        val window = act.window ?: run {
            onComplete()
            return
        }
        val view = window.decorView
        val width = view.width
        val height = view.height
        if (!view.isAttachedToWindow || width <= 0 || height <= 0) {
            if (allowScreencapFallback) {
                launchScreencapFallback(targetDarkTheme, onComplete)
            } else {
                Log.w(TAG, "Skipping PixelCopy: decorView not ready (${width}x${height}, attached=${view.isAttachedToWindow})")
                onComplete()
            }
            return
        }

        val handler = mainHandler ?: run {
            if (allowScreencapFallback) {
                launchScreencapFallback(targetDarkTheme, onComplete)
            } else {
                onComplete()
            }
            return
        }

        if (!isPixelCopySafeOnApiLevel()) {
            captureViaSoftwareDraw(
                activity = act,
                view = view,
                targetDarkTheme = targetDarkTheme,
                allowScreencapFallback = allowScreencapFallback,
                handler = handler,
                onComplete = onComplete,
            )
            return
        }

        var allocatedBitmap: Bitmap? = null
        runCatching {
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            allocatedBitmap = bitmap
            PixelCopy.request(
                window,
                bitmap,
                { copyResult ->
                    if (copyResult == PixelCopy.SUCCESS) {
                        if (currentDarkTheme() == targetDarkTheme) {
                            updateSnapshot(bitmap, targetDarkTheme, markDesktopCaptured = true)
                            Log.i(TAG, "Captured desktop PixelCopy snapshot ${width}x${height} (darkTheme=$targetDarkTheme)")
                        } else {
                            Log.i(TAG, "Discarding PixelCopy snapshot: theme changed while capture was in flight")
                            bitmap.recycle()
                        }
                        onComplete()
                    } else {
                        bitmap.recycle()
                        if (allowScreencapFallback) {
                            Log.w(TAG, "PixelCopy failed with result=$copyResult, trying screencap fallback")
                            launchScreencapFallback(targetDarkTheme, onComplete)
                        } else {
                            Log.w(TAG, "Scheduled desktop PixelCopy failed with result=$copyResult (will retry when desktop is visible)")
                            onComplete()
                        }
                    }
                },
                handler,
            )
        }.onFailure { e ->
            allocatedBitmap?.let { bmp ->
                if (!bmp.isRecycled) bmp.recycle()
            }
            if (allowScreencapFallback) {
                Log.e(TAG, "Failed to request PixelCopy snapshot, trying screencap fallback", e)
                launchScreencapFallback(targetDarkTheme, onComplete)
            } else {
                Log.w(TAG, "Failed to request scheduled PixelCopy snapshot (will retry when desktop is visible)", e)
                onComplete()
            }
        }
    }

    /**
     * API 28-safe desktop snapshot that avoids [PixelCopy.request] (which triggers Android 9's
     * SurfaceFlinger `GET_LAST_QUEUED_BUFFER` null-Fence race). Draws the cached video wallpaper
     * poster underneath so a `SurfaceView`/`TextureView` wallpaper does not leave a blank hole,
     * then draws the Activity's Compose/View hierarchy on top.
     */
    private fun captureViaSoftwareDraw(
        activity: Activity,
        view: View,
        targetDarkTheme: Boolean,
        allowScreencapFallback: Boolean,
        handler: Handler,
        onComplete: () -> Unit,
    ) {
        val drawTask = Runnable {
            if (activity.isFinishing || activity.isDestroyed || !view.isAttachedToWindow) {
                if (allowScreencapFallback) {
                    launchScreencapFallback(targetDarkTheme, onComplete)
                } else {
                    onComplete()
                }
                return@Runnable
            }
            val width = view.width
            val height = view.height
            if (width <= 0 || height <= 0) {
                if (allowScreencapFallback) {
                    launchScreencapFallback(targetDarkTheme, onComplete)
                } else {
                    onComplete()
                }
                return@Runnable
            }
            var allocatedBitmap: Bitmap? = null
            runCatching {
                val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                allocatedBitmap = bitmap
                val canvas = Canvas(bitmap)
                canvas.drawColor(LauncherAvmBlankActivity.getThemeBackgroundColor(activity))
                drawCachedVideoWallpaperBackdrop(
                    context = activity,
                    canvas = canvas,
                    width = width,
                    height = height,
                    targetDarkTheme = targetDarkTheme,
                )
                view.draw(canvas)
                if (currentDarkTheme() == targetDarkTheme) {
                    updateSnapshot(bitmap, targetDarkTheme, markDesktopCaptured = true)
                    Log.i(TAG, "Captured desktop software snapshot ${width}x${height} (darkTheme=$targetDarkTheme)")
                } else {
                    Log.i(TAG, "Discarding software snapshot: theme changed while capture was in flight")
                    bitmap.recycle()
                }
                onComplete()
            }.onFailure { e ->
                allocatedBitmap?.let { bmp ->
                    if (!bmp.isRecycled) bmp.recycle()
                }
                if (allowScreencapFallback) {
                    Log.e(TAG, "Failed software desktop snapshot, trying screencap fallback", e)
                    launchScreencapFallback(targetDarkTheme, onComplete)
                } else {
                    Log.w(TAG, "Failed scheduled software desktop snapshot", e)
                    onComplete()
                }
            }
        }
        if (Looper.myLooper() == handler.looper) {
            drawTask.run()
        } else {
            handler.post(drawTask)
        }
    }

    private fun drawCachedVideoWallpaperBackdrop(
        context: Context,
        canvas: Canvas,
        width: Int,
        height: Int,
        targetDarkTheme: Boolean,
    ) {
        runCatching {
            val uri = if (targetDarkTheme) {
                LauncherAppConfigStore.wallpaperDarkUri(context)
            } else {
                LauncherAppConfigStore.wallpaperLightUri(context)
            }
            if (uri.isBlank() || detectWallpaperMediaType(uri) != WallpaperMediaType.VIDEO) return
            val poster = LiveWallpaperPosterCache.get(File(uri))
                ?.asAndroidBitmap()
                ?.takeUnless { it.isRecycled || it.width <= 0 || it.height <= 0 }
                ?: return
            val scaleMode = LauncherAppConfigStore.wallpaperScaleMode(context)
            val params = computeDrawableMatrixParams(
                viewWidth = width,
                viewHeight = height,
                drawableWidth = poster.width,
                drawableHeight = poster.height,
                scaleMode = scaleMode,
            )
            val matrix = Matrix().apply {
                setScale(params.scaleX, params.scaleY)
                postTranslate(params.translateX, params.translateY)
            }
            canvas.drawBitmap(poster, matrix, Paint(Paint.FILTER_BITMAP_FLAG))
        }
    }

    @Synchronized
    private fun updateSnapshot(
        newBitmap: Bitmap,
        darkTheme: Boolean,
        markDesktopCaptured: Boolean,
    ) {
        // Do not eagerly recycle the previous bitmap: ImageView / RenderThread may still draw it.
        lastSnapshot = newBitmap
        snapshotDarkTheme = darkTheme
        if (markDesktopCaptured && currentDarkTheme() == darkTheme) {
            pendingThemeRefresh = false
        }
    }

    @Suppress("UNUSED_PARAMETER")
    @Synchronized
    fun clearSnapshot(recycleBitmap: Boolean = !LauncherAvmBlankActivity.isShowing()) {
        // Detach reference and let GC collect safely once RenderThread finishes using any drawn frame.
        lastSnapshot = null
        snapshotDarkTheme = null
    }
}

/**
 * Super lightweight activity launched when 360 Camera (AVM) starts.
 *
 * Placed on top of the Activity task stack, forcing Android's ActivityManager to transition
 * background applications (e.g. Yandex Music, Navigation) into `onStop()`.
 * Displays a snapshot of the Home screen if available.
 */
@Suppress("DEPRECATION")
class LauncherAvmBlankActivity : Activity() {

    private var snapshotImageView: ImageView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!shouldBeShowing) {
            Log.w(TAG, "LauncherAvmBlankActivity created but shouldBeShowing is false -> finishing immediately")
            finish()
            overridePendingTransition(0, 0)
            return
        }
        instance = this
        overridePendingTransition(0, 0)

        window.addFlags(
            WindowManager.LayoutParams.FLAG_FULLSCREEN or
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
        )

        val snapshot = LauncherHomeSnapshotHolder.validSnapshotForCurrentTheme()
        if (snapshot != null && !snapshot.isRecycled) {
            val imageView = ImageView(this).apply {
                scaleType = ImageView.ScaleType.FIT_XY
                setImageBitmap(snapshot)
            }
            snapshotImageView = imageView
            setContentView(imageView)
            Log.i(TAG, "LauncherAvmBlankActivity created with home snapshot background")
        } else {
            val bgColor = getThemeBackgroundColor(this)
            val bgView = View(this).apply {
                setBackgroundColor(bgColor)
            }
            setContentView(bgView)
            Log.i(TAG, "LauncherAvmBlankActivity created with theme background color")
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
    }

    override fun onPause() {
        super.onPause()
        overridePendingTransition(0, 0)
    }

    override fun onDestroy() {
        snapshotImageView?.setImageDrawable(null)
        snapshotImageView = null
        if (instance == this) {
            instance = null
        }
        super.onDestroy()
        Log.i(TAG, "LauncherAvmBlankActivity destroyed")
    }

    override fun finish() {
        super.finish()
        overridePendingTransition(0, 0)
    }

    @Suppress("MissingSuperCall", "DEPRECATION", "OVERRIDE_DEPRECATION", "GestureBackNavigation")
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        // Prevent closing via back press while AVM camera is active
    }

    companion object {
        private const val TAG = "LauncherAvmBlankAct"

        @Suppress("UNUSED_PARAMETER")
        internal fun getThemeBackgroundColor(context: Context): Int {
            val isDark = runCatching { LauncherThemeState.darkTheme }.getOrDefault(true)

            return if (isDark) {
                Color.parseColor("#1A1D24")
            } else {
                Color.parseColor("#E5E7EB")
            }
        }

        @Volatile
        private var instance: LauncherAvmBlankActivity? = null

        @Volatile
        private var shouldBeShowing: Boolean = false

        fun isShowing(): Boolean = shouldBeShowing || instance != null

        fun onThemeChanged() {
            val act = instance ?: return
            act.runOnUiThread {
                if (act.isFinishing || act.isDestroyed) return@runOnUiThread
                act.snapshotImageView?.setImageDrawable(null)
                act.snapshotImageView = null
                val bgColor = getThemeBackgroundColor(act)
                val bgView = View(act).apply {
                    setBackgroundColor(bgColor)
                }
                act.setContentView(bgView)
                Log.i(TAG, "Updated live LauncherAvmBlankActivity background for theme change")
            }
        }

        fun show(context: Context) {
            shouldBeShowing = true
            LauncherVirtualDisplayFocusController.syncHostWindowFocus(context, reason = "avm_blank_show")
            val act = instance
            if (act != null && !act.isFinishing && !act.isDestroyed) {
                return
            }
            val intent = Intent(context, LauncherAvmBlankActivity::class.java).apply {
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_NO_ANIMATION or
                        Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP,
                )
            }
            runCatching {
                context.startActivity(intent)
                Log.i(TAG, "Starting LauncherAvmBlankActivity to cover active apps during AVM")
            }.onFailure { e ->
                Log.e(TAG, "Failed to start LauncherAvmBlankActivity", e)
            }
        }

        fun hide() {
            shouldBeShowing = false
            LauncherVirtualDisplayFocusController.syncHostWindowFocus(reason = "avm_blank_hide")
            val act = instance
            instance = null
            if (act != null) {
                runCatching {
                    act.finish()
                    act.overridePendingTransition(0, 0)
                    Log.i(TAG, "Hiding LauncherAvmBlankActivity")
                }.onFailure { e ->
                    Log.e(TAG, "Failed to finish LauncherAvmBlankActivity", e)
                }
            }
        }
    }
}

