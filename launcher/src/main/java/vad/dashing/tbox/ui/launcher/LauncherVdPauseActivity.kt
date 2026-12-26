package vad.dashing.tbox.ui.launcher

import android.annotation.SuppressLint
import android.app.Activity
import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Display
import android.view.View
import android.view.WindowManager
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import vad.dashing.tbox.DclLogRecorder
import vad.dashing.tbox.LauncherHomeActivityHolder
import kotlin.math.roundToInt

internal enum class VdPauseReason {
    HIDDEN,
    AVM,
    SCREEN_OFF,
    DESKTOP_PAGE_HIDDEN,
    MAIN_VD_VISIBLE,
    OVERLAY_COVERED,
}

@Suppress("DEPRECATION")
internal fun vdPauseActivityWindowFlags(): Int =
    WindowManager.LayoutParams.FLAG_FULLSCREEN or
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
        WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE

/**
 * Pure state machine tracking which secondary virtual displays (`displayId > 0`) should
 * currently be covered by [LauncherVdPauseActivity] and for which [VdPauseReason]s.
 *
 * Separating [VdPauseReason.HIDDEN] (off-screen virtual displays) from [VdPauseReason.AVM]
 * (on-screen virtual displays temporarily paused while stock 360 cameras are active) ensures:
 * - exiting 360 AVM closes pause activities ONLY on on-screen displays while off-screen displays
 *   stay paused;
 * - re-opening any display (`resumeDisplay(displayId, reason = null)`) clears all reasons and
 *   immediately closes its pause activity before the app is brought back.
 */
internal class VdPauseStateTracker {
    private val reasonsByDisplay = LinkedHashMap<Int, MutableSet<VdPauseReason>>()

    fun addReason(displayId: Int, reason: VdPauseReason): Boolean {
        if (displayId <= Display.DEFAULT_DISPLAY) return false
        val existing = reasonsByDisplay[displayId]
        if (existing != null) {
            existing.add(reason)
            return false
        }
        reasonsByDisplay[displayId] = linkedSetOf(reason)
        return true
    }

    fun removeReason(displayId: Int, reason: VdPauseReason?): Boolean {
        if (displayId <= Display.DEFAULT_DISPLAY) return false
        val existing = reasonsByDisplay[displayId] ?: return false
        if (reason == null) {
            reasonsByDisplay.remove(displayId)
            return true
        }
        existing.remove(reason)
        if (existing.isEmpty()) {
            reasonsByDisplay.remove(displayId)
            return true
        }
        return false
    }

    fun removeAllForReason(reason: VdPauseReason): Set<Int> {
        val fullyResumed = LinkedHashSet<Int>()
        val iter = reasonsByDisplay.entries.iterator()
        while (iter.hasNext()) {
            val entry = iter.next()
            entry.value.remove(reason)
            if (entry.value.isEmpty()) {
                fullyResumed.add(entry.key)
                iter.remove()
            }
        }
        return fullyResumed
    }

    fun shouldStayPaused(displayId: Int): Boolean =
        displayId > Display.DEFAULT_DISPLAY && !reasonsByDisplay[displayId].isNullOrEmpty()

    fun isPausedForReason(displayId: Int, reason: VdPauseReason): Boolean =
        reasonsByDisplay[displayId]?.contains(reason) == true

    fun pausedDisplayIds(reason: VdPauseReason? = null): Set<Int> {
        if (reason == null) return reasonsByDisplay.keys.toSet()
        return reasonsByDisplay.filterValues { reason in it }.keys.toSet()
    }

    fun clearDisplay(displayId: Int): Boolean = reasonsByDisplay.remove(displayId) != null

    fun clearAll(): Set<Int> {
        val all = reasonsByDisplay.keys.toSet()
        reasonsByDisplay.clear()
        return all
    }
}

/**
 * Coordinates lightweight [LauncherVdPauseActivity] instances on secondary virtual displays
 * (`displayId > 0`) so third-party apps running inside hidden or AVM-covered virtual displays
 * actually transition to `onStop()` on Android 9 and stop GPU/CPU rendering.
 */
internal object LauncherVdPauseController {
    private const val TAG = "LauncherVdPause"
    internal const val EXTRA_TARGET_DISPLAY_ID = "target_display_id"

    private val lock = Any()
    private val tracker = VdPauseStateTracker()
    private val activeInstances = HashMap<Int, MutableList<LauncherVdPauseActivity>>()
    private val pendingFinish = HashSet<LauncherVdPauseActivity>()
    private val mainHandler = Handler(Looper.getMainLooper())

    fun shouldStayPaused(displayId: Int): Boolean = synchronized(lock) {
        tracker.shouldStayPaused(displayId)
    }

    fun isPausedForReason(displayId: Int, reason: VdPauseReason): Boolean = synchronized(lock) {
        tracker.isPausedForReason(displayId, reason)
    }

    fun pausedDisplayIds(reason: VdPauseReason? = null): Set<Int> = synchronized(lock) {
        tracker.pausedDisplayIds(reason)
    }

    fun hasAnyPausedDisplays(): Boolean = synchronized(lock) {
        tracker.pausedDisplayIds().isNotEmpty()
    }

    /**
     * Marks [displayId] as paused for [reason] and launches [LauncherVdPauseActivity] on that
     * display if it is not already covered.
     *
     * Returns `true` if a new pause activity launch was dispatched, `false` if already paused
     * or if [displayId] is invalid (`<= 0`).
     */
    fun pauseDisplay(
        context: Context,
        displayId: Int,
        reason: VdPauseReason,
        source: String = "",
    ): Boolean {
        if (displayId <= Display.DEFAULT_DISPLAY) return false
        val needsLaunch: Boolean
        synchronized(lock) {
            val newlyPaused = tracker.addReason(displayId, reason)
            val hasLiveInstance = activeInstances[displayId]
                ?.any { it !in pendingFinish && !it.isFinishing && !it.isDestroyed } == true
            needsLaunch = newlyPaused && !hasLiveInstance
        }
        if (!needsLaunch) {
            Log.d(TAG, "pauseDisplay skipped (already paused) displayId=$displayId reason=$reason source=$source")
            return false
        }

        val appCtx = context.applicationContext
        val intent = Intent(appCtx, LauncherVdPauseActivity::class.java).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_MULTIPLE_TASK or
                    Intent.FLAG_ACTIVITY_NO_ANIMATION or
                    Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS,
            )
            putExtra(EXTRA_TARGET_DISPLAY_ID, displayId)
        }
        val options = ActivityOptions.makeBasic().apply {
            launchDisplayId = displayId
        }
        val started = runCatching {
            appCtx.startActivity(intent, options.toBundle())
            true
        }.onFailure { err ->
            Log.w(
                TAG,
                "Failed to launch LauncherVdPauseActivity on displayId=$displayId reason=$reason source=$source: ${err.message}",
            )
            DclLogRecorder.log(
                "VD_PAUSE",
                "pauseDisplay FAILED displayId=$displayId reason=$reason source=$source err=${err.javaClass.simpleName}:${err.message}",
            )
            synchronized(lock) {
                tracker.removeReason(displayId, reason)
            }
        }.getOrDefault(false)

        if (started) {
            Log.i(TAG, "Launched LauncherVdPauseActivity displayId=$displayId reason=$reason source=$source")
            DclLogRecorder.log(
                "VD_PAUSE",
                "pauseDisplay displayId=$displayId reason=$reason source=$source",
            )
        }
        return started
    }

    /**
     * Removes [reason] (or ALL reasons when [reason] is `null`) for [displayId].
     * When no pause reasons remain, immediately finishes all live [LauncherVdPauseActivity]
     * instances on that display.
     */
    fun resumeDisplay(
        displayId: Int,
        reason: VdPauseReason? = null,
        source: String = "",
    ): Boolean {
        if (displayId <= Display.DEFAULT_DISPLAY) return false
        val instancesToFinish: List<LauncherVdPauseActivity>
        val becameResumed: Boolean
        synchronized(lock) {
            becameResumed = tracker.removeReason(displayId, reason)
            instancesToFinish = if (!tracker.shouldStayPaused(displayId)) {
                activeInstances[displayId]?.toList().orEmpty()
            } else {
                emptyList()
            }
        }
        if (instancesToFinish.isNotEmpty()) {
            finishActivitiesOnMain(instancesToFinish, displayId, source)
        }
        if (becameResumed || instancesToFinish.isNotEmpty()) {
            Log.i(
                TAG,
                "Resumed displayId=$displayId reason=$reason closed=${instancesToFinish.size} source=$source",
            )
            DclLogRecorder.log(
                "VD_PAUSE",
                "resumeDisplay displayId=$displayId reason=$reason closed=${instancesToFinish.size} source=$source",
            )
        }
        return becameResumed || instancesToFinish.isNotEmpty()
    }

    /**
     * Removes [reason] from all tracked displays and finishes pause activities on displays
     * that no longer have any active pause reason (e.g., closing [VdPauseReason.AVM] while
     * keeping off-screen [VdPauseReason.HIDDEN] displays paused).
     */
    fun resumeAllForReason(
        reason: VdPauseReason,
        source: String = "",
    ): Set<Int> {
        val fullyResumed: Set<Int>
        val toFinish = ArrayList<Pair<Int, List<LauncherVdPauseActivity>>>()
        synchronized(lock) {
            fullyResumed = tracker.removeAllForReason(reason)
            for (displayId in fullyResumed) {
                val list = activeInstances[displayId]?.toList().orEmpty()
                if (list.isNotEmpty()) {
                    toFinish.add(displayId to list)
                }
            }
        }
        for ((displayId, list) in toFinish) {
            finishActivitiesOnMain(list, displayId, source)
        }
        if (fullyResumed.isNotEmpty()) {
            Log.i(TAG, "resumeAllForReason reason=$reason displays=$fullyResumed source=$source")
            DclLogRecorder.log(
                "VD_PAUSE",
                "resumeAllForReason reason=$reason displays=$fullyResumed source=$source",
            )
        }
        return fullyResumed
    }

    fun onDisplayReleased(displayId: Int, source: String = "release") {
        if (displayId <= Display.DEFAULT_DISPLAY) return
        val instancesToFinish: List<LauncherVdPauseActivity>
        synchronized(lock) {
            tracker.clearDisplay(displayId)
            instancesToFinish = activeInstances[displayId]?.toList().orEmpty()
        }
        if (instancesToFinish.isNotEmpty()) {
            finishActivitiesOnMain(instancesToFinish, displayId, source)
        }
    }

    fun clearAll(source: String = "clear_all") {
        val toFinish = ArrayList<Pair<Int, List<LauncherVdPauseActivity>>>()
        synchronized(lock) {
            tracker.clearAll()
            for ((displayId, list) in activeInstances) {
                if (list.isNotEmpty()) {
                    toFinish.add(displayId to list.toList())
                }
            }
        }
        for ((displayId, list) in toFinish) {
            finishActivitiesOnMain(list, displayId, source)
        }
    }

    internal fun registerInstance(displayId: Int, activity: LauncherVdPauseActivity): Boolean {
        synchronized(lock) {
            if (!tracker.shouldStayPaused(displayId)) {
                return false
            }
            val list = activeInstances.getOrPut(displayId) { ArrayList(1) }
            if (!list.contains(activity)) {
                list.add(activity)
            }
            return true
        }
    }

    internal fun unregisterInstance(displayId: Int, activity: LauncherVdPauseActivity) {
        synchronized(lock) {
            pendingFinish.remove(activity)
            val list = activeInstances[displayId] ?: return
            list.remove(activity)
            if (list.isEmpty()) {
                activeInstances.remove(displayId)
            }
        }
    }

    internal fun resetForTesting() {
        synchronized(lock) {
            tracker.clearAll()
            activeInstances.clear()
            pendingFinish.clear()
        }
    }

    private fun finishActivitiesOnMain(
        activities: List<LauncherVdPauseActivity>,
        displayId: Int,
        source: String,
    ) {
        synchronized(lock) {
            pendingFinish.addAll(activities)
        }
        val task = Runnable {
            for (act in activities) {
                if (!act.isFinishing && !act.isDestroyed) {
                    runCatching {
                        act.finishAndRemoveTask()
                        @Suppress("DEPRECATION")
                        act.overridePendingTransition(0, 0)
                    }.onFailure { err ->
                        Log.w(TAG, "Failed to finish pause activity displayId=$displayId source=$source: ${err.message}")
                    }
                }
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            task.run()
        } else {
            mainHandler.post(task)
        }
    }
}

/**
 * Super lightweight opaque Activity launched on secondary virtual displays (`displayId > 0`)
 * to push apps running inside hidden or AVM-covered virtual displays into `onStop()` on Android 9.
 * Its background is a static frosted wallpaper (the same full-screen blur the floating panels
 * draw), not black: the page-hide cover must not look like a black flash while paging.
 *
 * Refuses to stay open on [Display.DEFAULT_DISPLAY] (`0`) as a safety guard so it can never
 * accidentally cover the launcher desktop.
 */
@Suppress("DEPRECATION")
class LauncherVdPauseActivity : Activity() {

    private var boundDisplayId: Int = Display.DEFAULT_DISPLAY
    private val mainHandler = Handler(Looper.getMainLooper())
    private var lastReleaseTrigger: String = "resume"

    private val releaseFocusImmediateRunnable = Runnable {
        dispatchReleaseFocus(
            suffix = lastReleaseTrigger,
            onlyIfStillNeeded = false,
            allowStartActivityFallback = false,
        )
    }
    private val releaseFocusRetry1Runnable = Runnable {
        dispatchReleaseFocus(
            suffix = "${lastReleaseTrigger}_retry1",
            onlyIfStillNeeded = true,
            allowStartActivityFallback = false,
        )
    }
    private val releaseFocusRetry2Runnable = Runnable {
        dispatchReleaseFocus(
            suffix = "${lastReleaseTrigger}_retry2",
            onlyIfStillNeeded = true,
            allowStartActivityFallback = true,
        )
    }

    private fun dispatchReleaseFocus(
        suffix: String,
        onlyIfStillNeeded: Boolean,
        allowStartActivityFallback: Boolean,
    ) {
        if (isFinishing || isDestroyed) return
        val displayId = boundDisplayId
        if (displayId <= Display.DEFAULT_DISPLAY) return
        if (!LauncherVdPauseController.shouldStayPaused(displayId)) {
            if (!onlyIfStillNeeded) {
                DclLogRecorder.log(
                    "VD_PAUSE",
                    "releaseFocus skipped (!shouldStayPaused) displayId=$displayId trigger=$suffix",
                )
            }
            return
        }
        LauncherVirtualDisplayFocusController.releaseFocusAfterVdPause(
            context = applicationContext,
            pausedDisplayId = displayId,
            source = "vd_pause_$suffix:$displayId",
            onlyIfStillNeeded = onlyIfStillNeeded,
            allowStartActivityFallback = allowStartActivityFallback,
        )
    }

    private fun scheduleReleaseFocus(trigger: String) {
        lastReleaseTrigger = trigger
        cancelPendingReleaseFocus()
        mainHandler.post(releaseFocusImmediateRunnable)
        mainHandler.postDelayed(releaseFocusRetry1Runnable, RELEASE_FOCUS_RETRY_FIRST_MS)
        mainHandler.postDelayed(releaseFocusRetry2Runnable, RELEASE_FOCUS_RETRY_SECOND_MS)
    }

    private fun cancelPendingReleaseFocus() {
        mainHandler.removeCallbacks(releaseFocusImmediateRunnable)
        mainHandler.removeCallbacks(releaseFocusRetry1Runnable)
        mainHandler.removeCallbacks(releaseFocusRetry2Runnable)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        overridePendingTransition(0, 0)

        val actualDisplayId = resolveActualDisplayId()
        val requestedDisplayId = intent?.getIntExtra(
            LauncherVdPauseController.EXTRA_TARGET_DISPLAY_ID,
            Display.DEFAULT_DISPLAY,
        ) ?: Display.DEFAULT_DISPLAY
        LauncherBinderStormMonitor.record(
            sourceKey = "vd_pause_create:$actualDisplayId",
            detail = "req=$requestedDisplayId",
        )

        if (actualDisplayId <= Display.DEFAULT_DISPLAY) {
            Log.w(
                TAG,
                "LauncherVdPauseActivity landed on default display 0 (requested=$requestedDisplayId) -> finishing immediately",
            )
            DclLogRecorder.log(
                "VD_PAUSE",
                "WARN pause activity landed on display 0 (requested=$requestedDisplayId) -> finishing",
            )
            finishSafely()
            recoverHomeIfMissing()
            return
        }

        boundDisplayId = actualDisplayId
        if (!LauncherVdPauseController.registerInstance(actualDisplayId, this)) {
            Log.i(TAG, "LauncherVdPauseActivity created after resume for displayId=$actualDisplayId -> finishing")
            finishSafely()
            recoverHomeIfMissing()
            return
        }

        // On Android 9 (API 28) window focus is global across all displays and secondary
        // virtual displays (displayId > 0) are checked before DEFAULT_DISPLAY (0). Keep this
        // opaque pause window non-focusable/non-touchable so it still pushes covered VD apps
        // into onStop() without stealing global mCurrentFocus (and breaking IME) on display 0.
        window.addFlags(vdPauseActivityWindowFlags())

        // Snapshot the current ambilight blur bitmap once and render via a static Android View
        // (no Compose Recomposer or state observers on surface-less hidden virtual displays).
        val ambilight = LauncherActiveAmbilightState.currentState.value
        val isDarkTheme = ambilight?.isDarkTheme ?: LauncherThemeState.darkTheme
        val baseColorArgb = (if (isDarkTheme) LauncherColors.CardDarkElevated else Color.White).toArgb()
        val blurBitmap = runCatching {
            ambilight?.fullScreenBlurBitmapState?.value?.asAndroidBitmap()
        }.getOrNull()
        val surfaceAlpha = ambilight?.floatingSurfaceAlphaState?.floatValue
            ?: FLOATING_GLASS_SURFACE_ALPHA
        val tintOverlayArgb = computeVdPauseTintOverlayArgb(
            baseColorArgb = baseColorArgb,
            isDarkTheme = isDarkTheme,
            targetSurfaceAlpha = surfaceAlpha,
        )

        window.setBackgroundDrawable(ColorDrawable(baseColorArgb))
        setContentView(
            VdPauseMatteView(
                context = this,
                baseColorArgb = baseColorArgb,
                blurBitmap = blurBitmap,
                tintOverlayArgb = tintOverlayArgb,
            ),
        )
        Log.i(TAG, "LauncherVdPauseActivity active on displayId=$actualDisplayId")
        DclLogRecorder.log(
            "VD_PAUSE",
            "activity onCreate displayId=$actualDisplayId req=$requestedDisplayId",
        )
        scheduleReleaseFocus(trigger = "on_create")
    }

    override fun onResume() {
        super.onResume()
        overridePendingTransition(0, 0)
        val displayId = boundDisplayId
        val actualDisplayId = resolveActualDisplayId()
        LauncherBinderStormMonitor.record(
            sourceKey = "vd_pause_resume:$actualDisplayId",
            detail = "bound=$displayId",
        )
        if (actualDisplayId <= Display.DEFAULT_DISPLAY ||
            displayId <= Display.DEFAULT_DISPLAY ||
            actualDisplayId != displayId ||
            !LauncherVdPauseController.shouldStayPaused(displayId)
        ) {
            Log.w(
                TAG,
                "LauncherVdPauseActivity resumed on display=$actualDisplayId expected=$displayId -> finishing",
            )
            DclLogRecorder.log(
                "VD_PAUSE",
                "WARN pause activity resumed on display=$actualDisplayId expected=$displayId -> finishing",
            )
            finishSafely()
            if (actualDisplayId <= Display.DEFAULT_DISPLAY) {
                recoverHomeIfMissing()
            }
            return
        }
        DclLogRecorder.log("VD_PAUSE", "activity onResume displayId=$actualDisplayId")
        // Release AMS/InputDispatcher focus right after onResume so this FLAG_NOT_FOCUSABLE
        // pause window cannot remain mFocusedApplicationHandle on Android 9 and trigger an
        // input-dispatch ANR on hardware key events (e.g. steering wheel KEYCODE_MEDIA_NEXT).
        // Do NOT cancel these callbacks in onPause(): on a STATE_OFF virtual display Android 9
        // may pause the pause activity immediately after onResume while keeping it top/focused.
        scheduleReleaseFocus(trigger = "on_resume")
    }

    override fun onPause() {
        super.onPause()
        overridePendingTransition(0, 0)
    }

    override fun onDestroy() {
        cancelPendingReleaseFocus()
        if (boundDisplayId > Display.DEFAULT_DISPLAY) {
            LauncherVdPauseController.unregisterInstance(boundDisplayId, this)
        }
        super.onDestroy()
    }

    @Suppress("MissingSuperCall", "DEPRECATION", "OVERRIDE_DEPRECATION", "GestureBackNavigation")
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        // Ignore Back while this display is intentionally paused
    }

    private fun resolveActualDisplayId(): Int =
        runCatching { windowManager?.defaultDisplay?.displayId ?: Display.DEFAULT_DISPLAY }
            .getOrDefault(Display.DEFAULT_DISPLAY)

    private fun finishSafely() {
        runCatching { finishAndRemoveTask() }.onFailure { finish() }
        overridePendingTransition(0, 0)
    }

    /**
     * If the system restarted the launcher process just to restore a stale pause activity,
     * the HOME task may not exist anymore. Bring the launcher back after this orphaned
     * activity finishes instead of leaving the remaining tasks on top of the desktop.
     */
    private fun recoverHomeIfMissing() {
        val home = LauncherHomeActivityHolder.instance
        if (home != null && !home.isFinishing && !home.isDestroyed) return
        val homeIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME)
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP,
            )
        }
        val options = ActivityOptions.makeBasic().apply {
            launchDisplayId = Display.DEFAULT_DISPLAY
        }
        runCatching {
            applicationContext.startActivity(homeIntent, options.toBundle())
        }.onFailure { err ->
            Log.w(TAG, "Failed to recover HOME after orphan pause activity: ${err.message}")
        }
    }

    companion object {
        private const val TAG = "LauncherVdPauseAct"
        private const val RELEASE_FOCUS_RETRY_FIRST_MS = 250L
        private const val RELEASE_FOCUS_RETRY_SECOND_MS = 900L
    }
}

internal fun computeVdPauseTintOverlayArgb(
    baseColorArgb: Int,
    isDarkTheme: Boolean,
    targetSurfaceAlpha: Float = FLOATING_GLASS_SURFACE_ALPHA,
): Int {
    val clampedSurfaceAlpha = targetSurfaceAlpha.coerceIn(0.10f, 0.90f)
    val frostScale = (clampedSurfaceAlpha / FLOATING_GLASS_SURFACE_ALPHA).coerceAtMost(1f)
    val frostAlpha = (if (isDarkTheme) 0.04f else 0.08f) * frostScale

    val outAlpha = frostAlpha + clampedSurfaceAlpha * (1f - frostAlpha)
    if (outAlpha <= 0f) return 0

    val bgR = (baseColorArgb ushr 16) and 0xFF
    val bgG = (baseColorArgb ushr 8) and 0xFF
    val bgB = baseColorArgb and 0xFF

    val bgWeight = clampedSurfaceAlpha * (1f - frostAlpha)
    val outR = ((255f * frostAlpha + bgR * bgWeight) / outAlpha).roundToInt().coerceIn(0, 255)
    val outG = ((255f * frostAlpha + bgG * bgWeight) / outAlpha).roundToInt().coerceIn(0, 255)
    val outB = ((255f * frostAlpha + bgB * bgWeight) / outAlpha).roundToInt().coerceIn(0, 255)
    val outA = (outAlpha * 255f).roundToInt().coerceIn(0, 255)
    return (outA shl 24) or (outR shl 16) or (outG shl 8) or outB
}

@SuppressLint("ViewConstructor")
private class VdPauseMatteView(
    context: Context,
    private val baseColorArgb: Int,
    private val blurBitmap: Bitmap?,
    private val tintOverlayArgb: Int,
) : View(context) {

    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val dstRect = Rect()

    override fun onDraw(canvas: Canvas) {
        val w = width
        val h = height
        if (w <= 0 || h <= 0) return
        val bmp = blurBitmap
        if (bmp != null && !bmp.isRecycled) {
            dstRect.set(0, 0, w, h)
            canvas.drawBitmap(bmp, null, dstRect, bitmapPaint)
            canvas.drawColor(tintOverlayArgb)
        } else {
            canvas.drawColor(baseColorArgb)
        }
    }
}
