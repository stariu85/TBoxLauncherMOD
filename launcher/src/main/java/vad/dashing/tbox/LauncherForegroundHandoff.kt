package vad.dashing.tbox

import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View

import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Weak link to the active [LauncherHomeActivity] so [BackgroundService] can hide HOME after
 * starting another app (some head units keep HOME visible even when startActivity succeeds).
 */
object LauncherHomeActivityHolder {
    @Volatile
    var instance: LauncherHomeActivity? = null

    val isResumedFlow = MutableStateFlow(false)

    var isResumed: Boolean
        get() = isResumedFlow.value
        set(value) {
            isResumedFlow.value = value
        }

    val isStartedFlow = MutableStateFlow(false)

    var isStarted: Boolean
        get() = isStartedFlow.value
        set(value) {
            isStartedFlow.value = value
        }

    val firstDrawFlow = MutableStateFlow(false)

    var isFirstDrawComplete: Boolean
        get() = firstDrawFlow.value
        set(value) {
            firstDrawFlow.value = value
        }

    val startupCompleteFlow = MutableStateFlow(false)

    var isStartupComplete: Boolean
        get() = startupCompleteFlow.value
        set(value) {
            startupCompleteFlow.value = value
        }

    val windowFocusedFlow = MutableStateFlow(false)

    var isWindowFocused: Boolean
        get() = windowFocusedFlow.value
        set(value) {
            windowFocusedFlow.value = value
        }
}

/**
 * The launcher is declared as a singleTask HOME activity, but package replacement or a
 * duplicate HOME launch can briefly create overlapping instances. Only the current holder
 * may change or clear the shared HOME state; otherwise an old instance finishing late can
 * reset isStarted/isFirstDrawComplete while the newer instance is already visible and freeze
 * live wallpapers and the 3D car renderer.
 */
internal fun isHomeHolderOwner(currentOwner: Any?, candidate: Any): Boolean =
    currentOwner === candidate

/**
 * A new Home instance may take over the holder when no live owner exists, when it is already
 * the owner, or when the previous owner is finishing/destroyed. A different live owner must
 * not be stolen by a stale instance.
 */
internal fun shouldTakeHomeHolderOwnership(
    currentOwner: Any?,
    candidate: Any,
    currentOwnerAlive: Boolean,
): Boolean = currentOwner == null ||
    currentOwner === candidate ||
    !currentOwnerAlive

object LauncherWindowState {
    val hiddenForExternalAppFlow = MutableStateFlow(false)

    var hiddenForExternalApp: Boolean
        get() = hiddenForExternalAppFlow.value
        set(value) {
            hiddenForExternalAppFlow.value = value
        }
}

object LauncherForegroundHandoff {
    private const val TAG = "LauncherAppLaunch"
    private val mainHandler = Handler(Looper.getMainLooper())
    private var pendingHandoff: Runnable? = null

    fun requestLauncherHandoff(delayMs: Long = 150L) {
        cancelPendingHandoff()
    }

    fun cancelPendingHandoff() {
        pendingHandoff?.let { mainHandler.removeCallbacks(it) }
        pendingHandoff = null
    }

    fun restoreLauncherWindow() {
        cancelPendingHandoff()
        val home = LauncherHomeActivityHolder.instance ?: return
        if (home.isFinishing || home.isDestroyed) return
        runCatching {
            if (home.window.decorView.visibility != View.VISIBLE) {
                home.window.decorView.visibility = View.VISIBLE
            }
            LauncherWindowState.hiddenForExternalApp = false
            Log.w(TAG, "LauncherHomeActivity window restored")
        }.onFailure {
            Log.w(TAG, "restoreLauncherWindow failed", it)
        }
    }
}
