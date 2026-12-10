package vad.dashing.tbox.ui.launcher

import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import vad.dashing.tbox.DclLogRecorder
import vad.dashing.tbox.DiagFileLog

internal enum class CarRenderEventKind {
    INITIAL_MOUNT,
    RENDER_RESTARTED,
    SURFACE_RECREATED,
    RECOVERY_TRIGGERED,
    FIRST_FRAME,
    MODEL_READY,
    POST_RESTART_TOP_VIEW_DONE,
    SESSION_DISPOSED,
    FRAME_ERROR,
    MODEL_LOAD_FALLBACK,
    SWAPCHAIN_ERROR,
}

internal data class CarRenderEvent(
    val seq: Int,
    val elapsedRealtimeMs: Long,
    val sessionId: Int,
    val kind: CarRenderEventKind,
    val reason: String,
    val details: String = "",
)

internal data class LauncherCarRenderTrackerState(
    val totalMounts: Int = 0,
    val restartCount: Int = 0,
    val surfaceRecreatedCount: Int = 0,
    val activeSessionId: Int = 0,
    val lastRestartReason: String? = null,
    val lastRestartAtMs: Long = 0L,
    val lastSessionDurationMs: Long = 0L,
    val lastSessionFrames: Int = 0,
    val lastSessionReady: Boolean = false,
    val recentEvents: List<CarRenderEvent> = emptyList(),
)

internal data class HomeCarRenderMountSession(
    val sessionId: Int,
    val isRestart: Boolean,
    val restartReason: String?,
    val startedAtMs: Long,
)

/**
 * Tracks remounts and surface recreations of the home 3D car scene ("render restarted")
 * and records lifecycle/recovery diagnostics into [DiagFileLog] and [DclLogRecorder].
 */
internal object LauncherCarRenderTracker {
    private const val TAG = "Car3DRender"
    private const val MAX_RECENT_EVENTS = 24
    private const val RECOVERY_REASON_TTL_MS = 15_000L
    private const val FRAME_ERROR_LOG_THROTTLE_MS = 5_000L

    private data class ActiveSessionMetrics(
        val sessionId: Int,
        val startedAtMs: Long,
        var frames: Int = 0,
        var firstFrameAtMs: Long = 0L,
        var readyAtMs: Long = 0L,
        var modelReady: Boolean = false,
    )

    private val lock = Any()

    internal var elapsedRealtimeProvider: () -> Long = {
        runCatching { SystemClock.elapsedRealtime() }.getOrDefault(0L)
    }

    private val defaultLogSink: (level: String, tag: String, message: String, error: Throwable?) -> Unit =
        { level, tag, message, error ->
            runCatching {
                when (level) {
                    "E" -> DiagFileLog.e(tag, message, error)
                    "W" -> DiagFileLog.w(tag, message)
                    else -> DiagFileLog.i(tag, message)
                }
            }
            runCatching {
                val suffix = error?.message?.takeIf { it.isNotBlank() }?.let { " err=$it" }.orEmpty()
                DclLogRecorder.log(tag, "$message$suffix")
            }
        }

    internal var logSink: (level: String, tag: String, message: String, error: Throwable?) -> Unit = defaultLogSink

    private val _state = MutableStateFlow(LauncherCarRenderTrackerState())
    val state: StateFlow<LauncherCarRenderTrackerState> = _state.asStateFlow()

    private val _activeModelReady = MutableStateFlow(false)
    val activeModelReady: StateFlow<Boolean> = _activeModelReady.asStateFlow()

    private var eventSeq = 0
    private var mountCount = 0
    private var restartCount = 0
    private var surfaceRecreatedCount = 0
    private var activeSession: ActiveSessionMetrics? = null
    private val supersededSessions = HashMap<Int, ActiveSessionMetrics>()
    private var lastDisposedSession: ActiveSessionMetrics? = null
    private var lastModelRevision: Int? = null

    private var pendingRecoveryEpoch: Int? = null
    private var pendingRecoveryReason: String? = null
    private var pendingRecoveryAtMs: Long = 0L

    private var lastRestartReason: String? = null
    private var lastRestartAtMs: Long = 0L
    private var lastSessionDurationMs: Long = 0L
    private var lastSessionFrames: Int = 0
    private var lastSessionReady: Boolean = false
    private var lastFrameErrorLogAtMs: Long = 0L
    private val recentEvents = ArrayDeque<CarRenderEvent>(MAX_RECENT_EVENTS)

    fun onRecoveryTriggered(epoch: Int, reason: String) {
        val now = elapsedRealtimeProvider()
        val msg = "RECOVERY_TRIGGERED epoch=$epoch reason=$reason"
        synchronized(lock) {
            pendingRecoveryEpoch = epoch
            pendingRecoveryReason = reason
            pendingRecoveryAtMs = now
            appendEventLocked(
                elapsedMs = now,
                sessionId = activeSession?.sessionId ?: 0,
                kind = CarRenderEventKind.RECOVERY_TRIGGERED,
                reason = reason,
                details = "epoch=$epoch",
            )
            publishStateLocked()
        }
        logSink("W", TAG, msg, null)
    }

    fun onHomeContentMounted(
        modelRevision: Int,
        inDriveGear: Boolean,
        steerPreview: Boolean,
    ): HomeCarRenderMountSession {
        val now = elapsedRealtimeProvider()
        val logLevel: String
        val logMsg: String
        val session: HomeCarRenderMountSession

        synchronized(lock) {
            // If Compose mounts the replacement content before disposing the old one (key swap),
            // preserve the outgoing session's metrics until its onDispose arrives.
            val previousActive = activeSession
            if (previousActive != null) {
                supersededSessions[previousActive.sessionId] = previousActive
            }
            val prevMetrics = previousActive ?: lastDisposedSession

            mountCount++
            val sessionId = mountCount
            val isRestart = sessionId > 1

            val pendingAgeMs = now - pendingRecoveryAtMs
            val recoveryReason = pendingRecoveryReason
            val recoveryEpoch = pendingRecoveryEpoch
            val reason = when {
                recoveryReason != null && pendingAgeMs in 0L..RECOVERY_REASON_TTL_MS -> {
                    pendingRecoveryReason = null
                    pendingRecoveryEpoch = null
                    pendingRecoveryAtMs = 0L
                    "surface_recovery:$recoveryReason(epoch=${recoveryEpoch ?: "?"})"
                }
                !isRestart -> "initial_mount"
                lastModelRevision != null && lastModelRevision != modelRevision -> {
                    "revision_changed($lastModelRevision->$modelRevision)"
                }
                else -> "compose_remount"
            }

            lastModelRevision = modelRevision
            val current = ActiveSessionMetrics(
                sessionId = sessionId,
                startedAtMs = now,
            )
            activeSession = current

            if (isRestart) {
                restartCount++
                lastRestartReason = reason
                lastRestartAtMs = now
                val prevId = prevMetrics?.sessionId ?: 0
                val prevUptimeMs = prevMetrics?.let { (now - it.startedAtMs).coerceAtLeast(0L) } ?: 0L
                val prevFrames = prevMetrics?.frames ?: 0
                val prevReady = prevMetrics?.modelReady ?: false
                val details = "rev=$modelRevision inDrive=$inDriveGear steerPreview=$steerPreview " +
                    "prevSession=#$prevId prevUptimeMs=$prevUptimeMs prevFrames=$prevFrames prevReady=$prevReady"
                appendEventLocked(
                    elapsedMs = now,
                    sessionId = sessionId,
                    kind = CarRenderEventKind.RENDER_RESTARTED,
                    reason = reason,
                    details = details,
                )
                logLevel = "W"
                logMsg = "RENDER_RESTARTED restart=#$restartCount session=#$sessionId reason=$reason $details -> reset_to_top_view"
            } else {
                val details = "rev=$modelRevision inDrive=$inDriveGear steerPreview=$steerPreview"
                appendEventLocked(
                    elapsedMs = now,
                    sessionId = sessionId,
                    kind = CarRenderEventKind.INITIAL_MOUNT,
                    reason = reason,
                    details = details,
                )
                logLevel = "I"
                logMsg = "INITIAL_MOUNT session=#$sessionId $details"
            }

            publishStateLocked()
            session = HomeCarRenderMountSession(
                sessionId = sessionId,
                isRestart = isRestart,
                restartReason = if (isRestart) reason else null,
                startedAtMs = now,
            )
        }

        logSink(logLevel, TAG, logMsg, null)
        return session
    }

    fun onHomeContentDisposed(sessionId: Int) {
        val now = elapsedRealtimeProvider()
        var disposedLog: String? = null
        synchronized(lock) {
            val metrics = when {
                activeSession?.sessionId == sessionId -> {
                    val m = activeSession
                    activeSession = null
                    m
                }
                else -> supersededSessions.remove(sessionId)
            }
            if (metrics != null) {
                lastDisposedSession = metrics
                val durationMs = (now - metrics.startedAtMs).coerceAtLeast(0L)
                lastSessionDurationMs = durationMs
                lastSessionFrames = metrics.frames
                lastSessionReady = metrics.modelReady
                val details = "durationMs=$durationMs frames=${metrics.frames} ready=${metrics.modelReady}"
                appendEventLocked(
                    elapsedMs = now,
                    sessionId = sessionId,
                    kind = CarRenderEventKind.SESSION_DISPOSED,
                    reason = "disposed",
                    details = details,
                )
                publishStateLocked()
                disposedLog = "SESSION_DISPOSED session=#$sessionId $details"
            }
        }
        disposedLog?.let { logSink("I", TAG, it, null) }
    }

    fun onHomeFrameObserved(sessionId: Int) {
        var firstFrameLog: String? = null
        synchronized(lock) {
            val current = activeSession
            if (current == null || current.sessionId != sessionId) return
            current.frames++
            if (current.firstFrameAtMs == 0L) {
                val now = elapsedRealtimeProvider()
                current.firstFrameAtMs = now
                val latencyMs = (now - current.startedAtMs).coerceAtLeast(0L)
                appendEventLocked(
                    elapsedMs = now,
                    sessionId = sessionId,
                    kind = CarRenderEventKind.FIRST_FRAME,
                    reason = "first_frame",
                    details = "latencyMs=$latencyMs",
                )
                publishStateLocked()
                firstFrameLog = "FIRST_FRAME session=#$sessionId latencyMs=$latencyMs"
            }
        }
        firstFrameLog?.let { logSink("I", TAG, it, null) }
    }

    fun onHomeModelReady(sessionId: Int) {
        var readyLog: String? = null
        synchronized(lock) {
            val current = activeSession
            if (current == null || current.sessionId != sessionId || current.modelReady) return
            val now = elapsedRealtimeProvider()
            current.modelReady = true
            current.readyAtMs = now
            val latencyMs = (now - current.startedAtMs).coerceAtLeast(0L)
            val details = "readyLatencyMs=$latencyMs frames=${current.frames}"
            appendEventLocked(
                elapsedMs = now,
                sessionId = sessionId,
                kind = CarRenderEventKind.MODEL_READY,
                reason = "model_ready",
                details = details,
            )
            publishStateLocked()
            readyLog = "MODEL_READY session=#$sessionId $details"
        }
        if (readyLog != null) {
            logSink("I", TAG, readyLog, null)
            LauncherHomeSnapshotHolder.onCarModelReady()
        }
    }

    fun onHomeSurfaceRecreated(sessionId: Int, reason: String) {
        val now = elapsedRealtimeProvider()
        val msg: String
        synchronized(lock) {
            restartCount++
            surfaceRecreatedCount++
            val fullReason = "surface_recreated:$reason"
            lastRestartReason = fullReason
            lastRestartAtMs = now
            val current = activeSession
            val prevFrames = current?.frames ?: 0
            if (current != null && current.sessionId == sessionId) {
                current.firstFrameAtMs = 0L
                current.modelReady = false
            }
            val details = "surfaceCount=#$surfaceRecreatedCount prevFrames=$prevFrames"
            appendEventLocked(
                elapsedMs = now,
                sessionId = sessionId,
                kind = CarRenderEventKind.SURFACE_RECREATED,
                reason = fullReason,
                details = details,
            )
            publishStateLocked()
            msg = "SURFACE_RECREATED restart=#$restartCount session=#$sessionId reason=$fullReason $details -> reset_to_top_view"
        }
        logSink("W", TAG, msg, null)
    }

    fun onPostRestartTopViewCompleted(sessionId: Int, holdAfterRenderMs: Long) {
        val now = elapsedRealtimeProvider()
        val msg: String
        synchronized(lock) {
            val details = "holdAfterRenderMs=$holdAfterRenderMs"
            appendEventLocked(
                elapsedMs = now,
                sessionId = sessionId,
                kind = CarRenderEventKind.POST_RESTART_TOP_VIEW_DONE,
                reason = "post_restart_top_view_done",
                details = details,
            )
            publishStateLocked()
            msg = "POST_RESTART_TOP_VIEW_DONE session=#$sessionId $details -> allow_active_view"
        }
        logSink("I", TAG, msg, null)
    }

    fun onFrameError(sessionId: Int, isHomeScene: Boolean, error: Throwable) {
        val now = elapsedRealtimeProvider()
        val shouldLog: Boolean
        synchronized(lock) {
            shouldLog = lastFrameErrorLogAtMs == 0L || (now - lastFrameErrorLogAtMs) >= FRAME_ERROR_LOG_THROTTLE_MS
            if (shouldLog) {
                lastFrameErrorLogAtMs = now
                appendEventLocked(
                    elapsedMs = now,
                    sessionId = sessionId,
                    kind = CarRenderEventKind.FRAME_ERROR,
                    reason = error::class.java.simpleName,
                    details = "role=${sceneRole(isHomeScene)} msg=${error.message.orEmpty()}",
                )
                publishStateLocked()
            }
        }
        if (shouldLog) {
            logSink(
                "E",
                TAG,
                "FRAME_ERROR role=${sceneRole(isHomeScene)} session=#$sessionId: ${error.message}",
                error,
            )
        }
    }

    fun onModelInstanceFallback(isHomeScene: Boolean, error: Throwable?) {
        val now = elapsedRealtimeProvider()
        synchronized(lock) {
            appendEventLocked(
                elapsedMs = now,
                sessionId = activeSession?.sessionId ?: 0,
                kind = CarRenderEventKind.MODEL_LOAD_FALLBACK,
                reason = error?.javaClass?.simpleName ?: "null_buffer_instance",
                details = "role=${sceneRole(isHomeScene)} msg=${error?.message.orEmpty()}",
            )
            publishStateLocked()
        }
        logSink(
            "W",
            TAG,
            "MODEL_LOAD_FALLBACK role=${sceneRole(isHomeScene)} err=${error?.message}",
            error,
        )
    }

    fun onSwapChainError(isHomeScene: Boolean, error: Throwable) {
        val now = elapsedRealtimeProvider()
        synchronized(lock) {
            appendEventLocked(
                elapsedMs = now,
                sessionId = activeSession?.sessionId ?: 0,
                kind = CarRenderEventKind.SWAPCHAIN_ERROR,
                reason = error::class.java.simpleName,
                details = "role=${sceneRole(isHomeScene)} msg=${error.message.orEmpty()}",
            )
            publishStateLocked()
        }
        logSink(
            "E",
            TAG,
            "SWAPCHAIN_ERROR role=${sceneRole(isHomeScene)}: ${error.message}",
            error,
        )
    }

    private fun sceneRole(isHomeScene: Boolean): String =
        if (isHomeScene) "home" else "settings_preview"

    private fun appendEventLocked(
        elapsedMs: Long,
        sessionId: Int,
        kind: CarRenderEventKind,
        reason: String,
        details: String,
    ) {
        if (recentEvents.size >= MAX_RECENT_EVENTS) {
            recentEvents.removeFirst()
        }
        recentEvents.addLast(
            CarRenderEvent(
                seq = ++eventSeq,
                elapsedRealtimeMs = elapsedMs,
                sessionId = sessionId,
                kind = kind,
                reason = reason,
                details = details,
            ),
        )
    }

    private fun publishStateLocked() {
        _activeModelReady.value = activeSession?.modelReady == true
        _state.value = LauncherCarRenderTrackerState(
            totalMounts = mountCount,
            restartCount = restartCount,
            surfaceRecreatedCount = surfaceRecreatedCount,
            activeSessionId = activeSession?.sessionId ?: 0,
            lastRestartReason = lastRestartReason,
            lastRestartAtMs = lastRestartAtMs,
            lastSessionDurationMs = lastSessionDurationMs,
            lastSessionFrames = lastSessionFrames,
            lastSessionReady = lastSessionReady,
            recentEvents = recentEvents.toList(),
        )
    }

    internal fun resetForTesting(
        clock: () -> Long = { runCatching { SystemClock.elapsedRealtime() }.getOrDefault(0L) },
        logger: ((level: String, tag: String, message: String, error: Throwable?) -> Unit)? = null,
    ) {
        synchronized(lock) {
            elapsedRealtimeProvider = clock
            logSink = logger ?: defaultLogSink
            eventSeq = 0
            mountCount = 0
            restartCount = 0
            surfaceRecreatedCount = 0
            activeSession = null
            supersededSessions.clear()
            lastDisposedSession = null
            lastModelRevision = null
            pendingRecoveryEpoch = null
            pendingRecoveryReason = null
            pendingRecoveryAtMs = 0L
            lastRestartReason = null
            lastRestartAtMs = 0L
            lastSessionDurationMs = 0L
            lastSessionFrames = 0
            lastSessionReady = false
            lastFrameErrorLogAtMs = 0L
            recentEvents.clear()
            publishStateLocked()
        }
    }
}
