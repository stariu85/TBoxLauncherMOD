package vad.dashing.tbox.ui.launcher

import android.content.Context
import android.graphics.PixelFormat
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import vad.dashing.tbox.LauncherHomeActivity
import vad.dashing.tbox.LauncherHomeActivityHolder
import vad.dashing.tbox.phone.dialPhoneNumberOrRequestPermission
import vad.dashing.tbox.tbm.TbmRepositoryProvider
import vad.dashing.tbox.ui.LaunchableAppEntry
import vad.dashing.tbox.ui.MyLifecycleOwner
import vad.dashing.tbox.ui.ProvideUiClickSounds
import vad.dashing.tbox.ui.rememberPlaySystemClickSound
import vad.dashing.tbox.ui.theme.TboxAppTheme

/**
 * Three thin system overlay touch strips for edge swipe gestures (Left, Right, Bottom).
 *
 * Each strip is placed along its respective edge and occupies configured width (5-50dp).
 * The center of the screen remains 100% uncovered, allowing all touches on the launcher UI
 * and external apps to pass through without any interference.
 */
internal object LauncherEdgeGestureOverlay {
    private const val TAG = "LauncherEdgeOverlay"

    @Volatile
    private var leftView: ComposeView? = null
    @Volatile
    private var rightView: ComposeView? = null
    @Volatile
    private var bottomView: ComposeView? = null
    @Volatile
    private var topView: ComposeView? = null

    private var leftOwner: MyLifecycleOwner? = null
    private var rightOwner: MyLifecycleOwner? = null
    private var bottomOwner: MyLifecycleOwner? = null
    private var topOwner: MyLifecycleOwner? = null

    private var windowManager: WindowManager? = null
    private var revisionJob: Job? = null
    internal val overlayScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    internal val homeSwipeRestartTracker = EdgeHomeSwipeRestartTracker()

    fun isShowing(): Boolean = leftView != null || rightView != null || bottomView != null || topView != null

    fun ensureShowing(context: Context) {
        if (isShowing()) return
        show(context)
    }

    fun show(context: Context): Boolean {
        val activity = LauncherHomeActivityHolder.instance ?: (context as? LauncherHomeActivity)
            ?: return false
        if (activity.isFinishing || activity.isDestroyed) return false
        if (!LauncherAppConfigStore.edgeGesturesEnabled(activity)) {
            hide()
            return false
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(activity)) {
            Log.w(TAG, "SYSTEM_ALERT_WINDOW is not granted")
            return false
        }

        val wm = activity.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        windowManager = wm

        startObservingRevisions(activity)
        updateStrips(activity)
        return isShowing()
    }

    private fun startObservingRevisions(activity: LauncherHomeActivity) {
        if (revisionJob?.isActive == true) return
        revisionJob = overlayScope.launch {
            LauncherAppConfigStore.edgeGesturesRevisionFlow.collect {
                val act = LauncherHomeActivityHolder.instance ?: activity
                if (!act.isFinishing && !act.isDestroyed) {
                    updateStrips(act)
                }
            }
        }
    }

    fun updateStrips(context: Context) {
        val activity = LauncherHomeActivityHolder.instance ?: (context as? LauncherHomeActivity)
            ?: return
        val wm = windowManager ?: (activity.getSystemService(Context.WINDOW_SERVICE) as WindowManager).also { windowManager = it }

        if (!LauncherAppConfigStore.edgeGesturesEnabled(activity)) {
            hide()
            return
        }

        val density = activity.resources.displayMetrics.density
        val widthDp = LauncherAppConfigStore.edgeGesturesWidthDp(activity)
        val stripWidthPx = (widthDp * density).toInt().coerceAtLeast(1)

        val leftAction = LauncherAppConfigStore.edgeGestureActionLeft(activity)
        val rightAction = LauncherAppConfigStore.edgeGestureActionRight(activity)
        val bottomAction = LauncherAppConfigStore.edgeGestureActionBottom(activity)
        val topAction = LauncherAppConfigStore.edgeGestureActionTop(activity)

        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        // 1. Left Strip
        if (isActionActive(leftAction)) {
            if (leftView == null) {
                val params = createLayoutParams(type, stripWidthPx, WindowManager.LayoutParams.MATCH_PARENT, Gravity.START or Gravity.TOP)
                addStripView(wm, activity, EDGE_GESTURE_SIDE_LEFT, params)?.let { (view, owner) ->
                    leftView = view
                    leftOwner = owner
                }
            } else {
                val params = leftView?.layoutParams as? WindowManager.LayoutParams
                if (params != null && params.width != stripWidthPx) {
                    params.width = stripWidthPx
                    runCatching { wm.updateViewLayout(leftView, params) }
                }
            }
        } else {
            removeLeftStrip()
        }

        // 2. Right Strip
        if (isActionActive(rightAction)) {
            if (rightView == null) {
                val params = createLayoutParams(type, stripWidthPx, WindowManager.LayoutParams.MATCH_PARENT, Gravity.END or Gravity.TOP)
                addStripView(wm, activity, EDGE_GESTURE_SIDE_RIGHT, params)?.let { (view, owner) ->
                    rightView = view
                    rightOwner = owner
                }
            } else {
                val params = rightView?.layoutParams as? WindowManager.LayoutParams
                if (params != null && params.width != stripWidthPx) {
                    params.width = stripWidthPx
                    runCatching { wm.updateViewLayout(rightView, params) }
                }
            }
        } else {
            removeRightStrip()
        }

        // 3. Bottom Strip
        if (isActionActive(bottomAction)) {
            if (bottomView == null) {
                val params = createLayoutParams(type, WindowManager.LayoutParams.MATCH_PARENT, stripWidthPx, Gravity.START or Gravity.BOTTOM)
                addStripView(wm, activity, EDGE_GESTURE_SIDE_BOTTOM, params)?.let { (view, owner) ->
                    bottomView = view
                    bottomOwner = owner
                }
            } else {
                val params = bottomView?.layoutParams as? WindowManager.LayoutParams
                if (params != null && params.height != stripWidthPx) {
                    params.height = stripWidthPx
                    runCatching { wm.updateViewLayout(bottomView, params) }
                }
            }
        } else {
            removeBottomStrip()
        }

        // 4. Top Strip
        if (isActionActive(topAction)) {
            if (topView == null) {
                val params = createLayoutParams(type, WindowManager.LayoutParams.MATCH_PARENT, stripWidthPx, Gravity.START or Gravity.TOP)
                addStripView(wm, activity, EDGE_GESTURE_SIDE_TOP, params)?.let { (view, owner) ->
                    topView = view
                    topOwner = owner
                }
            } else {
                val params = topView?.layoutParams as? WindowManager.LayoutParams
                if (params != null && params.height != stripWidthPx) {
                    params.height = stripWidthPx
                    runCatching { wm.updateViewLayout(topView, params) }
                }
            }
        } else {
            removeTopStrip()
        }
    }

    private fun createOwner(): MyLifecycleOwner = MyLifecycleOwner().also {
        it.setCurrentState(Lifecycle.State.CREATED)
        it.setCurrentState(Lifecycle.State.STARTED)
        it.setCurrentState(Lifecycle.State.RESUMED)
    }

    private fun createLayoutParams(type: Int, widthPx: Int, heightPx: Int, gravityFlags: Int): WindowManager.LayoutParams =
        WindowManager.LayoutParams(
            widthPx,
            heightPx,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = gravityFlags
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
        }

    private fun addStripView(
        wm: WindowManager,
        activity: LauncherHomeActivity,
        side: Int,
        params: WindowManager.LayoutParams,
    ): Pair<ComposeView, MyLifecycleOwner>? {
        val owner = createOwner()
        val view = ComposeView(activity).apply {
            setViewTreeLifecycleOwner(owner)
            setViewTreeSavedStateRegistryOwner(owner)
            setViewTreeViewModelStoreOwner(activity)
            setContent {
                ProvideUiClickSounds {
                    TboxAppTheme(theme = 2) {
                        EdgeStripContent(activity, side)
                    }
                }
            }
        }
        return runCatching {
            wm.addView(view, params)
            view to owner
        }.onFailure { err ->
            Log.e(TAG, "Failed to add edge gesture strip side=$side", err)
            owner.destroyAndClear()
        }.getOrNull()
    }

    private fun removeLeftStrip() {
        leftView?.let { view ->
            runCatching { windowManager?.removeViewImmediate(view) }
        }
        leftView = null
        leftOwner?.destroyAndClear()
        leftOwner = null
        homeSwipeRestartTracker.reset(EDGE_GESTURE_SIDE_LEFT)
    }

    private fun removeRightStrip() {
        rightView?.let { view ->
            runCatching { windowManager?.removeViewImmediate(view) }
        }
        rightView = null
        rightOwner?.destroyAndClear()
        rightOwner = null
        homeSwipeRestartTracker.reset(EDGE_GESTURE_SIDE_RIGHT)
    }

    private fun removeBottomStrip() {
        bottomView?.let { view ->
            runCatching { windowManager?.removeViewImmediate(view) }
        }
        bottomView = null
        bottomOwner?.destroyAndClear()
        bottomOwner = null
        homeSwipeRestartTracker.reset(EDGE_GESTURE_SIDE_BOTTOM)
    }

    private fun removeTopStrip() {
        topView?.let { view ->
            runCatching { windowManager?.removeViewImmediate(view) }
        }
        topView = null
        topOwner?.destroyAndClear()
        topOwner = null
    }

    fun bringToFront() {
        val wm = windowManager ?: return
        leftView?.let { view ->
            val p = view.layoutParams as? WindowManager.LayoutParams ?: return@let
            runCatching {
                wm.removeViewImmediate(view)
                wm.addView(view, p)
            }
        }
        rightView?.let { view ->
            val p = view.layoutParams as? WindowManager.LayoutParams ?: return@let
            runCatching {
                wm.removeViewImmediate(view)
                wm.addView(view, p)
            }
        }
        bottomView?.let { view ->
            val p = view.layoutParams as? WindowManager.LayoutParams ?: return@let
            runCatching {
                wm.removeViewImmediate(view)
                wm.addView(view, p)
            }
        }
        topView?.let { view ->
            val p = view.layoutParams as? WindowManager.LayoutParams ?: return@let
            runCatching {
                wm.removeViewImmediate(view)
                wm.addView(view, p)
            }
        }
        Log.w(TAG, "Edge gesture overlays brought to front above settings/overlays")
    }

    fun hide() {
        revisionJob?.cancel()
        revisionJob = null
        removeLeftStrip()
        removeRightStrip()
        removeBottomStrip()
        removeTopStrip()
        homeSwipeRestartTracker.reset()
        windowManager = null
        Log.w(TAG, "Edge gesture overlays hidden")
    }
}

internal fun isActionActive(actionKey: String?): Boolean =
    !actionKey.isNullOrBlank() && actionKey != EDGE_GESTURE_ACTION_NONE

private fun edgeSideName(side: Int): String = when (side) {
    EDGE_GESTURE_SIDE_LEFT -> "left"
    EDGE_GESTURE_SIDE_RIGHT -> "right"
    EDGE_GESTURE_SIDE_BOTTOM -> "bottom"
    EDGE_GESTURE_SIDE_TOP -> "top"
    else -> "unknown_$side"
}

@Composable
private fun EdgeStripContent(context: Context, side: Int) {
    val revision by LauncherAppConfigStore.edgeGesturesRevisionFlow.collectAsStateWithLifecycle()
    val playSound = rememberPlaySystemClickSound()
    val density = LocalDensity.current
    val thresholdPx = remember(density) { with(density) { 25.dp.toPx() } }

    val actionKey = remember(context, revision, side) {
        when (side) {
            EDGE_GESTURE_SIDE_LEFT -> LauncherAppConfigStore.edgeGestureActionLeft(context)
            EDGE_GESTURE_SIDE_RIGHT -> LauncherAppConfigStore.edgeGestureActionRight(context)
            EDGE_GESTURE_SIDE_BOTTOM -> LauncherAppConfigStore.edgeGestureActionBottom(context)
            EDGE_GESTURE_SIDE_TOP -> LauncherAppConfigStore.edgeGestureActionTop(context)
            else -> EDGE_GESTURE_ACTION_NONE
        }
    }

    if (!isActionActive(actionKey)) return

    fun trigger() {
        playSound()
        if (actionKey == EDGE_GESTURE_ACTION_HOME && isEdgeHomeRestartSide(side)) {
            val shouldRestart = LauncherEdgeGestureOverlay.homeSwipeRestartTracker.recordSwipe(
                side = side,
                nowMs = SystemClock.elapsedRealtime(),
            )
            if (shouldRestart) {
                Log.w(
                    "LauncherEdgeOverlay",
                    "Emergency restart triggered by 3 Home swipes side=${edgeSideName(side)}",
                )
                triggerEmergencyLauncherRestart(
                    context = context.applicationContext,
                    source = "EdgeGesture:triple_home_${edgeSideName(side)}",
                )
                return
            }
        }
        Log.w("LauncherEdgeOverlay", "Gesture triggered side=$side actionKey=$actionKey")
        executeEdgeGesture(context, actionKey)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .notifySplitHandleInteraction()
            .pointerInput(side, actionKey, thresholdPx) {
                var accum = 0f
                when (side) {
                    EDGE_GESTURE_SIDE_LEFT -> {
                        detectHorizontalDragGestures(
                            onDragStart = { accum = 0f },
                            onDragEnd = {
                                if (accum > thresholdPx) trigger()
                                accum = 0f
                            },
                            onDragCancel = { accum = 0f },
                            onHorizontalDrag = { change, dragAmount ->
                                change.consume()
                                accum += dragAmount
                            },
                        )
                    }
                    EDGE_GESTURE_SIDE_RIGHT -> {
                        detectHorizontalDragGestures(
                            onDragStart = { accum = 0f },
                            onDragEnd = {
                                if (accum < -thresholdPx) trigger()
                                accum = 0f
                            },
                            onDragCancel = { accum = 0f },
                            onHorizontalDrag = { change, dragAmount ->
                                change.consume()
                                accum += dragAmount
                            },
                        )
                    }
                    EDGE_GESTURE_SIDE_BOTTOM -> {
                        detectVerticalDragGestures(
                            onDragStart = { accum = 0f },
                            onDragEnd = {
                                if (accum < -thresholdPx) trigger()
                                accum = 0f
                            },
                            onDragCancel = { accum = 0f },
                            onVerticalDrag = { change, dragAmount ->
                                change.consume()
                                accum += dragAmount
                            },
                        )
                    }
                    EDGE_GESTURE_SIDE_TOP -> {
                        detectVerticalDragGestures(
                            onDragStart = { accum = 0f },
                            onDragEnd = {
                                if (accum > thresholdPx) trigger()
                                accum = 0f
                            },
                            onDragCancel = { accum = 0f },
                            onVerticalDrag = { change, dragAmount ->
                                change.consume()
                                accum += dragAmount
                            },
                        )
                    }
                }
            },
    )
}

internal fun executeEdgeGesture(context: Context, actionKey: String) {
    if (actionKey.isBlank() || actionKey == EDGE_GESTURE_ACTION_NONE) return

    when {
        actionKey == EDGE_GESTURE_ACTION_SHADE -> {
            LauncherTopShadeWindow.toggle(context)
        }
        actionKey == EDGE_GESTURE_ACTION_HOME -> {
            goLauncherHome(context, source = "EdgeGesture:home")
        }
        actionKey == EDGE_GESTURE_ACTION_BACK -> {
            goLauncherBack(
                context = context,
                vehicleSettingsOpen = LauncherVehicleSettingsUiState.open,
                onCloseVehicleSettings = { closeVehicleSettingsOverlay(context) },
                source = "EdgeGesture:back",
            )
        }
        actionKey == EDGE_GESTURE_ACTION_PREVIOUS_APP -> {
            performUndoLaunch(context, source = "EdgeGesture:previous_app")
        }
        actionKey == EDGE_GESTURE_ACTION_CLOSE_ALL -> {
            dismissForeignFreeformTasks(context, source = "EdgeGesture:close_all")
        }
        actionKey == EDGE_GESTURE_ACTION_SCREEN_OFF -> {
            LauncherScreenOffActivity.show(context)
        }
        actionKey.startsWith("shortcut:") -> {
            val key = actionKey.removePrefix("shortcut:")
            val items = LauncherHomeStore.loadAllPagesItems(context)
            val matchingItem = items.firstOrNull { it.key == key || it.key.startsWith(key) }
            if (matchingItem != null) {
                launchHomeItem(context, matchingItem)
            } else {
                when {
                    key.startsWith("app:") -> {
                        val pkg = key.removePrefix("app:").substringBefore("@")
                        launchLauncherApp(context, pkg)
                    }
                    key.startsWith("split:") -> {
                        val presetId = key.removePrefix("split:").substringBefore("@")
                        val preset = LauncherSplitPresetStore.loadPresets(context).firstOrNull { it.id == presetId }
                        if (preset != null) {
                            val leftApp = LaunchableAppEntry(preset.leftPackage, preset.leftPackage, null, null)
                            val rightApp = LaunchableAppEntry(preset.rightPackage, preset.rightPackage, null, null)
                            launchSplitApps(context, leftApp, rightApp, preset.leftRatio)
                        }
                    }
                    key.startsWith(DESTINATION_PRESET_ACTION_PREFIX) -> {
                        val presetId = key.removePrefix(DESTINATION_PRESET_ACTION_PREFIX).substringBefore("@")
                        val preset = LauncherDestinationPresetStore.getPreset(context, presetId)
                        if (preset != null) {
                            launchDestinationShortcut(
                                context = context,
                                rawUrl = preset.url,
                                openInProgramWindow = preset.openInProgramWindow,
                            )
                        }
                    }
                    key.startsWith(PHONE_DIAL_ACTION_PREFIX) -> {
                        val presetId = key.removePrefix(PHONE_DIAL_ACTION_PREFIX).substringBefore("@")
                        val preset = LauncherPhonePresetStore.getPreset(context, presetId)
                        if (preset != null) {
                            dialPhoneNumberOrRequestPermission(context, preset.number)
                        }
                    }
                }
            }
        }
    }
}

private fun launchHomeItem(context: Context, item: LauncherHomeItem) {
    when (item) {
        is LauncherHomeItem.App -> {
            launchLauncherApp(context, item.packageName)
        }
        is LauncherHomeItem.Split -> {
            val preset = LauncherSplitPresetStore.loadPresets(context).firstOrNull { it.id == item.presetId }
            if (preset != null) {
                val leftApp = LaunchableAppEntry(preset.leftPackage, preset.leftPackage, null, null)
                val rightApp = LaunchableAppEntry(preset.rightPackage, preset.rightPackage, null, null)
                launchSplitApps(context, leftApp, rightApp, preset.leftRatio)
            }
        }
        is LauncherHomeItem.Destination -> {
            val livePreset = item.presetId?.let { LauncherDestinationPresetStore.getPreset(context, it) }
            launchDestinationShortcut(
                context = context,
                rawUrl = livePreset?.url ?: item.url,
                openInProgramWindow = livePreset?.openInProgramWindow ?: item.openInProgramWindow,
            )
        }
        is LauncherHomeItem.PhoneContact -> {
            val livePreset = LauncherPhonePresetStore.getPreset(context, item.presetId)
            dialPhoneNumberOrRequestPermission(context, livePreset?.number ?: item.number)
        }
        is LauncherHomeItem.Dialer -> {
            LauncherDialerOverlayWindow.show(context)
        }
        is LauncherHomeItem.TbmAutomation -> {
            val tbmRepo = TbmRepositoryProvider.get(context)
            LauncherEdgeGestureOverlay.overlayScope.launch {
                tbmRepo.runAutomation(item.automationId)
            }
        }
        is LauncherHomeItem.CustomWidget -> Unit
        is LauncherHomeItem.ProgramWindow -> Unit
    }
}
