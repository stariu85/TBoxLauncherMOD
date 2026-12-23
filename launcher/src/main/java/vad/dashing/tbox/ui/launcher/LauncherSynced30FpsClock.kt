package vad.dashing.tbox.ui.launcher

import android.view.Choreographer
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp as lerpColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Shared ~30 FPS VSYNC-quantized clock so multiple left-panel renderers
 * (e.g., [LauncherVirtualRoad] at 30 FPS, [LauncherPdcOverlay] at 15 FPS via
 * `tickDivisor = 2`, the 3D Filament car model at 30/15 FPS, compass, tire inertia,
 * and status pulses) advance and render on the exact same VSYNC frame instead of
 * staggering into 45–60 FPS redraws.
 *
 * Key optimizations for low-power / Android 9 little-core rendering:
 * - Sleeps via interruptible [withTimeoutOrNull] between ticks instead of polling
 *   [withFrameNanos] at 60 Hz, so `Choreographer#doFrame` and `Recomposer:animation`
 *   stay completely idle on skipped VSYNCs.
 * - Dynamically scales [effectiveIntervalNs] by the minimum active listener `tickDivisor`
 *   (e.g., 15 FPS / ~64 ms sleep when only PDC or pulses are active) and wakes
 *   immediately when a listener escalates to a smaller divisor (e.g., 15 FPS -> 30 FPS).
 * - Enforces a monotonic wall-clock guard alongside VSYNC `frameNs` so delayed VSYNCs
 *   after a slow little-core `DrawFrame` cannot fire back-to-back ticks ~21 ms apart.
 * - Stops completely (0 frame callbacks) when zero listeners are registered.
 * - Optionally caps non-road listeners at 15 FPS while Yandex Navigator is visible in VD.
 *   Listeners with larger divisors, including the static 3D car at ~1 FPS, keep their rate.
 */
internal const val YANDEX_NAV_UI_TICK_DIVISOR = 2

class LauncherSynced30FpsClock(
    internal val frameIntervalNs: Long = VIRTUAL_ROAD_FRAME_INTERVAL_NS,
    private val wallClockNanos: () -> Long = { System.nanoTime() },
    private val awaitDirectFrameNanos: suspend () -> Long = ::awaitChoreographerFrameNanos,
) {
    interface ListenerHandle {
        fun setTickDivisor(newDivisor: Int)
        fun unregister()
    }

    private class ListenerEntry(
        var tickDivisor: Int,
        val keepRunningWhenStopped: Boolean,
        val keepFullRateForRoad: Boolean,
        val minIntervalNs: Long,
        val onTick: (frameNs: Long, deltaNs: Long) -> Unit,
        var ticksSinceDispatch: Int = 0,
        var accumulatedDeltaNs: Long = 0L,
    )

    private val listeners = LinkedHashSet<ListenerEntry>()
    private val hasActiveListenersState = mutableStateOf(false)
    private val hasUnstoppableListenersState = mutableStateOf(false)
    private val wakeSignal = Channel<Unit>(Channel.CONFLATED)
    private var minActiveDivisor: Int = 1
    private var minActiveIntervalNs: Long = frameIntervalNs
    private var yandexNavOptimizationActive: Boolean = false
    private var lastTickFrameNs: Long = 0L
    private var lastTickWallNs: Long = 0L

    val hasActiveListeners: Boolean get() = hasActiveListenersState.value
    val hasUnstoppableListeners: Boolean get() = hasUnstoppableListenersState.value

    internal val effectiveIntervalNs: Long
        get() = minActiveIntervalNs

    fun registerListener(
        tickDivisor: Int = 1,
        keepRunningWhenStopped: Boolean = false,
        keepFullRateForRoad: Boolean = false,
        minIntervalNs: Long = 0L,
        onTick: (frameNs: Long, deltaNs: Long) -> Unit,
    ): () -> Unit {
        val handle = registerListenerWithHandle(
            tickDivisor = tickDivisor,
            keepRunningWhenStopped = keepRunningWhenStopped,
            keepFullRateForRoad = keepFullRateForRoad,
            minIntervalNs = minIntervalNs,
            onTick = onTick,
        )
        return handle::unregister
    }

    fun registerListenerWithHandle(
        tickDivisor: Int = 1,
        keepRunningWhenStopped: Boolean = false,
        keepFullRateForRoad: Boolean = false,
        minIntervalNs: Long = 0L,
        onTick: (frameNs: Long, deltaNs: Long) -> Unit,
    ): ListenerHandle {
        val entry = ListenerEntry(
            tickDivisor = tickDivisor.coerceAtLeast(1),
            keepRunningWhenStopped = keepRunningWhenStopped,
            keepFullRateForRoad = keepFullRateForRoad,
            minIntervalNs = minIntervalNs.coerceAtLeast(0L),
            onTick = onTick,
        )
        val prevMinIntervalNs = minActiveIntervalNs
        val wasEmpty = listeners.isEmpty()
        listeners.add(entry)
        recomputeListenerState()
        if (!wasEmpty && minActiveIntervalNs < prevMinIntervalNs) {
            wakeNow()
        }
        return object : ListenerHandle {
            override fun setTickDivisor(newDivisor: Int) {
                val coerced = newDivisor.coerceAtLeast(1)
                if (entry.tickDivisor == coerced) return
                if (!listeners.contains(entry)) return
                val previousMinInterval = minActiveIntervalNs
                entry.tickDivisor = coerced
                recomputeListenerState()
                if (minActiveIntervalNs < previousMinInterval) {
                    wakeNow()
                }
            }

            override fun unregister() {
                if (listeners.remove(entry)) {
                    recomputeListenerState()
                    if (listeners.isEmpty()) {
                        reset()
                    }
                }
            }
        }
    }

    fun setYandexNavOptimizationActive(active: Boolean) {
        if (yandexNavOptimizationActive == active) return
        val previousMinInterval = minActiveIntervalNs
        yandexNavOptimizationActive = active
        recomputeListenerState()
        if (minActiveIntervalNs < previousMinInterval) {
            wakeNow()
        }
    }

    internal fun wakeNow() {
        wakeSignal.trySend(Unit)
    }

    private fun effectiveTickDivisor(entry: ListenerEntry): Int =
        if (yandexNavOptimizationActive && !entry.keepFullRateForRoad) {
            maxOf(entry.tickDivisor, YANDEX_NAV_UI_TICK_DIVISOR)
        } else {
            entry.tickDivisor
        }

    private fun effectiveListenerIntervalNs(entry: ListenerEntry): Long {
        val divisorIntervalNs = frameIntervalNs * effectiveTickDivisor(entry)
        return maxOf(divisorIntervalNs, entry.minIntervalNs)
    }

    private fun recomputeListenerState() {
        hasActiveListenersState.value = listeners.isNotEmpty()
        var minDiv = Int.MAX_VALUE
        var minInterval = Long.MAX_VALUE
        var hasUnstoppable = false
        for (entry in listeners) {
            val effectiveDivisor = effectiveTickDivisor(entry)
            val listenerInterval = effectiveListenerIntervalNs(entry)
            if (effectiveDivisor < minDiv) {
                minDiv = effectiveDivisor
            }
            if (listenerInterval < minInterval) {
                minInterval = listenerInterval
            }
            if (entry.keepRunningWhenStopped) {
                hasUnstoppable = true
            }
        }
        minActiveDivisor = if (minDiv == Int.MAX_VALUE) 1 else minDiv
        minActiveIntervalNs = if (minInterval == Long.MAX_VALUE) frameIntervalNs else minInterval
        hasUnstoppableListenersState.value = hasUnstoppable
    }

    internal fun reset() {
        lastTickFrameNs = 0L
        lastTickWallNs = 0L
        for (entry in listeners) {
            entry.ticksSinceDispatch = 0
            entry.accumulatedDeltaNs = 0L
        }
    }

    /**
     * Returns how long [runWhileActive] can sleep before calling [withFrameNanos],
     * leaving [WAKE_LEAD_NS] margin to catch the exact target VSYNC without waking
     * `Choreographer` on intermediate skipped VSYNCs.
     */
    internal fun computeSleepBeforeNextFrameNs(wallNowNs: Long): Long {
        if (lastTickWallNs == 0L) return 0L
        val elapsedWallNs = (wallNowNs - lastTickWallNs).coerceAtLeast(0L)
        val remainingNs = effectiveIntervalNs - elapsedWallNs - WAKE_LEAD_NS
        return if (remainingNs > 0L) remainingNs else 0L
    }

    /**
     * Advances the clock on a VSYNC [frameNs] observed at monotonic [wallNowNs].
     * Returns `true` when both the VSYNC interval and monotonic wall-clock guard are
     * satisfied and at least one listener was notified synchronously.
     */
    internal fun stepFrame(
        frameNs: Long,
        wallNowNs: Long = frameNs,
    ): Boolean {
        if (lastTickFrameNs == 0L) {
            lastTickFrameNs = frameNs
            lastTickWallNs = wallNowNs
            return false
        }
        val targetIntervalNs = effectiveIntervalNs
        val deltaFrameNs = frameNs - lastTickFrameNs
        if (deltaFrameNs < targetIntervalNs) {
            return false
        }
        val wallMinIntervalNs = (targetIntervalNs - WALL_GUARD_SLACK_NS).coerceAtLeast(0L)
        val deltaWallNs = wallNowNs - lastTickWallNs
        if (deltaWallNs < wallMinIntervalNs) {
            return false
        }
        lastTickFrameNs = frameNs
        lastTickWallNs = wallNowNs
        if (listeners.isEmpty()) return false

        val stepTicks = minActiveDivisor
        val useDeltaTiming = minActiveIntervalNs != frameIntervalNs * minActiveDivisor
        val snapshot = listeners.toTypedArray()
        var dispatchedAny = false
        for (entry in snapshot) {
            entry.ticksSinceDispatch += stepTicks
            entry.accumulatedDeltaNs += deltaFrameNs
            val shouldDispatch = if (entry.minIntervalNs > 0L || useDeltaTiming) {
                entry.accumulatedDeltaNs >= effectiveListenerIntervalNs(entry)
            } else {
                entry.ticksSinceDispatch >= effectiveTickDivisor(entry)
            }
            if (shouldDispatch) {
                val listenerDeltaNs = entry.accumulatedDeltaNs
                entry.ticksSinceDispatch = 0
                entry.accumulatedDeltaNs = 0L
                entry.onTick(frameNs, listenerDeltaNs)
                dispatchedAny = true
            }
        }
        return dispatchedAny
    }

    internal suspend fun runWhileActive(useDirectChoreographer: Boolean = false) {
        reset()
        try {
            while (currentCoroutineContext().isActive) {
                wakeSignal.tryReceive()
                val sleepNs = computeSleepBeforeNextFrameNs(wallClockNanos())
                if (sleepNs >= MIN_SLEEP_NS) {
                    withTimeoutOrNull(sleepNs / 1_000_000L) {
                        wakeSignal.receive()
                    }
                }
                if (useDirectChoreographer) {
                    val frameNs = awaitDirectFrameNanos()
                    stepFrame(frameNs, wallClockNanos())
                } else {
                    withFrameNanos { frameNs ->
                        stepFrame(frameNs, wallClockNanos())
                    }
                }
            }
        } finally {
            reset()
        }
    }

    internal companion object {
        internal const val WAKE_LEAD_NS = 4_000_000L
        internal const val WALL_GUARD_SLACK_NS = 4_000_000L
        private const val MIN_SLEEP_NS = 1_000_000L
    }
}

private suspend fun awaitChoreographerFrameNanos(): Long =
    suspendCancellableCoroutine { cont ->
        val choreographer = Choreographer.getInstance()
        val callback = Choreographer.FrameCallback { frameTimeNanos ->
            if (cont.isActive) {
                cont.resume(frameTimeNanos)
            }
        }
        cont.invokeOnCancellation {
            choreographer.removeFrameCallback(callback)
        }
        choreographer.postFrameCallback(callback)
    }

/**
 * Provides the shared left-panel [LauncherSynced30FpsClock] to all nested overlays and widgets
 * so animations automatically phase-lock to the road (30 FPS) and PDC (15 FPS) without threading
 * a clock parameter through every composable.
 */
internal val LocalLauncherSynced30FpsClock = staticCompositionLocalOf<LauncherSynced30FpsClock?> { null }

internal fun shouldRunSynced30FpsClock(
    hasActiveListeners: Boolean,
    paused: Boolean = false,
): Boolean = hasActiveListeners && !paused

/**
 * Isolated composable scope that runs [clock] while it has active listeners without
 * causing parent composables (like [LauncherLeftPanel]) to recompose on listener count changes.
 * Automatically pauses the clock while stock 360 AVM is active so 0 VSYNC/Choreographer
 * callbacks wake the launcher while cameras are on screen.
 */
@Composable
internal fun LauncherSynced30FpsClockHost(
    clock: LauncherSynced30FpsClock,
    paused: Boolean = false,
    yandexNavOptimizationActive: Boolean = false,
) {
    SideEffect {
        clock.setYandexNavOptimizationActive(yandexNavOptimizationActive)
    }
    val isAvmActive by LauncherAvmRepository.isAvmActive
        .collectAsStateWithLifecycle(minActiveState = Lifecycle.State.CREATED)
    val active = shouldRunSynced30FpsClock(
        hasActiveListeners = clock.hasActiveListeners,
        paused = paused || isAvmActive,
    )
    val keepRunningWhenStopped = clock.hasUnstoppableListeners
    LaunchedEffect(clock, active, keepRunningWhenStopped) {
        if (active) {
            clock.runWhileActive(useDirectChoreographer = keepRunningWhenStopped)
        }
    }
}

@Composable
internal fun rememberSynced30FpsClock(
    sharedClock: LauncherSynced30FpsClock? = null,
): LauncherSynced30FpsClock {
    val resolved = sharedClock ?: LocalLauncherSynced30FpsClock.current
    if (resolved != null) return resolved
    val localClock = remember { LauncherSynced30FpsClock() }
    LauncherSynced30FpsClockHost(localClock)
    return localClock
}

internal class SyncedFloatTweenDriver(
    initialValue: Float,
) {
    var startValue: Float = initialValue
        private set
    var endValue: Float = initialValue
        private set
    var currentValue: Float = initialValue
        private set
    private var elapsedNs: Long = 0L
    private var durationNs: Long = 0L
    private var easing: Easing = FastOutSlowInEasing
    var isFinished: Boolean = true
        private set

    fun retarget(
        newTarget: Float,
        durationMillis: Int,
        newEasing: Easing,
    ): Boolean {
        if (newTarget == endValue && (!isFinished || abs(newTarget - currentValue) <= 0.0001f)) {
            return !isFinished
        }
        if (durationMillis <= 0 || abs(newTarget - currentValue) <= 0.0001f) {
            startValue = newTarget
            endValue = newTarget
            currentValue = newTarget
            elapsedNs = 0L
            durationNs = 0L
            isFinished = true
            return false
        }
        startValue = currentValue
        endValue = newTarget
        elapsedNs = 0L
        durationNs = durationMillis.toLong() * 1_000_000L
        easing = newEasing
        isFinished = false
        return true
    }

    fun step(deltaNs: Long): Float {
        if (isFinished || durationNs <= 0L) {
            currentValue = endValue
            isFinished = true
            return currentValue
        }
        val clampedDeltaNs = deltaNs.coerceIn(0L, MAX_TWEEN_STEP_NS)
        elapsedNs += clampedDeltaNs
        val fraction = (elapsedNs.toFloat() / durationNs.toFloat()).coerceIn(0f, 1f)
        if (fraction >= 1f) {
            currentValue = endValue
            isFinished = true
        } else {
            val eased = easing.transform(fraction)
            currentValue = startValue + (endValue - startValue) * eased
        }
        return currentValue
    }

    companion object {
        private const val MAX_TWEEN_STEP_NS = 100_000_000L
    }
}

/**
 * Synced replacement for Compose `animateFloatAsState`: runs at 30 FPS (`tickDivisor = 1`)
 * or 15 FPS (`tickDivisor = 2`) on [LauncherSynced30FpsClock] and unregisters immediately
 * once settled (0 FPS when idle).
 */
@Composable
internal fun rememberSyncedFloatAsState(
    targetValue: Float,
    durationMillis: Int = 300,
    easing: Easing = FastOutSlowInEasing,
    tickDivisor: Int = 1,
    sharedClock: LauncherSynced30FpsClock? = null,
    keepFullRate: Boolean = false,
): State<Float> {
    val clock = rememberSynced30FpsClock(sharedClock)
    val state = remember { mutableFloatStateOf(targetValue) }
    val driver = remember { SyncedFloatTweenDriver(targetValue) }
    var isAnimating by remember { mutableStateOf(false) }

    SideEffect {
        val shouldAnimate = driver.retarget(targetValue, durationMillis, easing)
        if (!shouldAnimate && state.floatValue != driver.currentValue) {
            state.floatValue = driver.currentValue
        }
        if (isAnimating != shouldAnimate) {
            isAnimating = shouldAnimate
        }
    }

    DisposableEffect(clock, isAnimating, tickDivisor, keepFullRate) {
        if (!isAnimating) return@DisposableEffect onDispose {}
        val unregister = clock.registerListener(
            tickDivisor = tickDivisor,
            keepFullRateForRoad = keepFullRate,
        ) { _, deltaNs ->
            val next = driver.step(deltaNs)
            state.floatValue = next
            if (driver.isFinished) {
                isAnimating = false
            }
        }
        onDispose { unregister() }
    }

    return state
}

/**
 * Synced replacement for Compose `animateDpAsState` backed by [LauncherSynced30FpsClock].
 */
@Composable
internal fun rememberSyncedDpAsState(
    targetValue: Dp,
    durationMillis: Int = 300,
    easing: Easing = FastOutSlowInEasing,
    tickDivisor: Int = 1,
    sharedClock: LauncherSynced30FpsClock? = null,
): State<Dp> {
    val floatState = rememberSyncedFloatAsState(
        targetValue = targetValue.value,
        durationMillis = durationMillis,
        easing = easing,
        tickDivisor = tickDivisor,
        sharedClock = sharedClock,
    )
    return remember(floatState) {
        derivedStateOf { floatState.value.dp }
    }
}

/**
 * Synced replacement for Compose `animateColorAsState` backed by [LauncherSynced30FpsClock].
 */
@Composable
internal fun rememberSyncedColorAsState(
    targetValue: Color,
    durationMillis: Int = 300,
    easing: Easing = FastOutSlowInEasing,
    tickDivisor: Int = PDC_CLOCK_TICK_DIVISOR,
    sharedClock: LauncherSynced30FpsClock? = null,
): State<Color> {
    val clock = rememberSynced30FpsClock(sharedClock)
    val state = remember { mutableStateOf(targetValue) }
    var fromColor by remember { mutableStateOf(targetValue) }
    var toColor by remember { mutableStateOf(targetValue) }
    val progressDriver = remember { SyncedFloatTweenDriver(1f) }
    var isAnimating by remember { mutableStateOf(false) }

    SideEffect {
        if (targetValue != toColor) {
            fromColor = state.value
            toColor = targetValue
            if (durationMillis <= 0) {
                state.value = targetValue
                progressDriver.retarget(1f, 0, easing)
                isAnimating = false
            } else {
                progressDriver.retarget(0f, 0, easing)
                val shouldAnimate = progressDriver.retarget(1f, durationMillis, easing)
                isAnimating = shouldAnimate
                if (!shouldAnimate) {
                    state.value = targetValue
                }
            }
        }
    }

    DisposableEffect(clock, isAnimating, tickDivisor) {
        if (!isAnimating) return@DisposableEffect onDispose {}
        val unregister = clock.registerListener(tickDivisor = tickDivisor) { _, deltaNs ->
            val progress = progressDriver.step(deltaNs)
            state.value = lerpColor(fromColor, toColor, progress)
            if (progressDriver.isFinished) {
                state.value = toColor
                isAnimating = false
            }
        }
        onDispose { unregister() }
    }

    return state
}

internal fun computeSyncedPulseValue(
    elapsedMs: Float,
    durationMillis: Int,
    initialValue: Float,
    targetValue: Float,
    easing: Easing = FastOutSlowInEasing,
): Float {
    if (durationMillis <= 0) return targetValue
    val periodMs = durationMillis * 2f
    val pos = ((elapsedMs % periodMs) + periodMs) % periodMs
    val rawFraction = if (pos <= durationMillis) {
        pos / durationMillis.toFloat()
    } else {
        (periodMs - pos) / durationMillis.toFloat()
    }
    val eased = easing.transform(rawFraction.coerceIn(0f, 1f))
    return initialValue + (targetValue - initialValue) * eased
}

/**
 * Synced replacement for `rememberInfiniteTransition().animateFloat(..., RepeatMode.Reverse)`.
 * Defaults to 30 FPS (`tickDivisor = 1`), phase-locked with the shared launcher clock,
 * and unregisters completely (0 FPS) when [active] is `false`.
 */
@Composable
internal fun rememberSyncedPulseState(
    active: Boolean,
    initialValue: Float,
    targetValue: Float,
    durationMillis: Int,
    easing: Easing = FastOutSlowInEasing,
    tickDivisor: Int = 1,
    sharedClock: LauncherSynced30FpsClock? = null,
): State<Float> {
    val clock = rememberSynced30FpsClock(sharedClock)
    val state = remember { mutableFloatStateOf(initialValue) }

    DisposableEffect(clock, active, initialValue, targetValue, durationMillis, easing, tickDivisor) {
        if (!active) {
            state.floatValue = initialValue
            return@DisposableEffect onDispose {}
        }
        var elapsedMs = 0f
        state.floatValue = initialValue
        val unregister = clock.registerListener(tickDivisor = tickDivisor) { _, deltaNs ->
            val dtMs = (deltaNs / 1_000_000f).coerceIn(0f, 100f)
            elapsedMs += dtMs
            state.floatValue = computeSyncedPulseValue(
                elapsedMs = elapsedMs,
                durationMillis = durationMillis,
                initialValue = initialValue,
                targetValue = targetValue,
                easing = easing,
            )
        }
        onDispose { unregister() }
    }

    return state
}

/**
 * Pure helper computing whether a burst blink pattern (e.g. 5 flashes of 200 ms on / 200 ms off
 * followed by a 1000 ms pause) is currently in the ON phase at [elapsedMs].
 */
internal fun computeSyncedBlinkPatternActive(
    elapsedMs: Float,
    onDurationMs: Int,
    offDurationMs: Int,
    burstCount: Int,
    pauseDurationMs: Int,
): Boolean {
    if (onDurationMs <= 0 || burstCount <= 0) return false
    val flashStepMs = (onDurationMs + offDurationMs.coerceAtLeast(0)).toFloat()
    val burstDurationMs = flashStepMs * burstCount
    val cycleDurationMs = burstDurationMs + pauseDurationMs.coerceAtLeast(0)
    if (cycleDurationMs <= 0f) return false
    val pos = ((elapsedMs % cycleDurationMs) + cycleDurationMs) % cycleDurationMs
    if (pos >= burstDurationMs) return false
    val posInFlash = pos % flashStepMs
    return posInFlash < onDurationMs
}

/**
 * Synced burst blinker (e.g. speed-limit overspeed warning) driven by [LauncherSynced30FpsClock]
 * at 30 FPS (`tickDivisor = 1`) so state flips stay VSYNC-locked to the shared home-screen clock
 * and automatically pause during 360 AVM. Only mutates Compose state when the boolean actually
 * transitions between ON and OFF.
 */
@Composable
internal fun rememberSyncedBlinkPatternState(
    active: Boolean,
    onDurationMs: Int = 200,
    offDurationMs: Int = 200,
    burstCount: Int = 5,
    pauseDurationMs: Int = 1000,
    tickDivisor: Int = 1,
    sharedClock: LauncherSynced30FpsClock? = null,
): State<Boolean> {
    val clock = rememberSynced30FpsClock(sharedClock)
    val state = remember { mutableStateOf(false) }

    DisposableEffect(clock, active, onDurationMs, offDurationMs, burstCount, pauseDurationMs, tickDivisor) {
        if (!active) {
            state.value = false
            return@DisposableEffect onDispose {}
        }
        var elapsedMs = 0f
        state.value = computeSyncedBlinkPatternActive(
            elapsedMs = 0f,
            onDurationMs = onDurationMs,
            offDurationMs = offDurationMs,
            burstCount = burstCount,
            pauseDurationMs = pauseDurationMs,
        )
        val unregister = clock.registerListener(tickDivisor = tickDivisor) { _, deltaNs ->
            val dtMs = (deltaNs / 1_000_000f).coerceIn(0f, 100f)
            elapsedMs += dtMs
            val next = computeSyncedBlinkPatternActive(
                elapsedMs = elapsedMs,
                onDurationMs = onDurationMs,
                offDurationMs = offDurationMs,
                burstCount = burstCount,
                pauseDurationMs = pauseDurationMs,
            )
            if (state.value != next) {
                state.value = next
            }
        }
        onDispose { unregister() }
    }

    return state
}

internal data class SyncedMarqueeStep(
    val offsetPx: Float,
    val finished: Boolean,
)

/**
 * Pure helper computing the horizontal scroll offset (in pixels) for a marquee pass driven
 * by [LauncherSynced30FpsClock].
 */
internal fun computeSyncedMarqueeStep(
    elapsedScrollMs: Float,
    cycleDistancePx: Float,
    velocityPxPerSec: Float,
    iterations: Int,
    repeatDelayMillis: Int,
): SyncedMarqueeStep {
    if (cycleDistancePx <= 0f || velocityPxPerSec <= 0f || iterations <= 0) {
        return SyncedMarqueeStep(offsetPx = 0f, finished = true)
    }
    if (elapsedScrollMs <= 0f) {
        return SyncedMarqueeStep(offsetPx = 0f, finished = false)
    }
    val scrollDurationMs = (cycleDistancePx / velocityPxPerSec) * 1000f
    val repeatGapMs = repeatDelayMillis.coerceAtLeast(0).toFloat()
    val strideMs = scrollDurationMs + repeatGapMs
    if (iterations != Int.MAX_VALUE) {
        val totalDurationMs = iterations * scrollDurationMs +
            (iterations - 1).coerceAtLeast(0) * repeatGapMs
        if (elapsedScrollMs >= totalDurationMs) {
            return SyncedMarqueeStep(offsetPx = 0f, finished = true)
        }
    }
    val cyclePosMs = if (strideMs > 0f) elapsedScrollMs % strideMs else 0f
    if (cyclePosMs >= scrollDurationMs) {
        return SyncedMarqueeStep(offsetPx = 0f, finished = false)
    }
    val offsetPx = (cyclePosMs / scrollDurationMs) * cycleDistancePx
    return SyncedMarqueeStep(offsetPx = offsetPx, finished = false)
}

/**
 * Synced 15 FPS (configurable via [tickDivisor]) replacement for Compose `Modifier.basicMarquee`
 * (which otherwise runs a 60 FPS `Animatable` loop). Draws scrolled text directly in [Canvas]
 * (`DrawScope`) without mutating `graphicsLayer` positional properties, avoiding recompositions
 * and AccessibilityService `onLayoutChange` overhead. Stays at 0 FPS when text fits, during
 * [initialDelayMillis], and once [iterations] complete.
 */
@Composable
internal fun SyncedMarqueeText(
    text: String,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
    fontSize: TextUnit = TextUnit.Unspecified,
    enabled: Boolean = true,
    iterations: Int = 1,
    initialDelayMillis: Int = 1_500,
    repeatDelayMillis: Int = 3_000,
    velocity: Dp = 30.dp,
    tickDivisor: Int = PDC_CLOCK_TICK_DIVISOR,
    sharedClock: LauncherSynced30FpsClock? = null,
) {
    val clock = rememberSynced30FpsClock(sharedClock)
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()
    val resolvedStyle = remember(style, color, fontSize) {
        if (fontSize != TextUnit.Unspecified) {
            style.copy(color = color, fontSize = fontSize)
        } else {
            style.copy(color = color)
        }
    }

    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val containerWidthPx = with(density) { maxWidth.toPx() }
        val fullLayout = remember(text, resolvedStyle) {
            textMeasurer.measure(
                text = text,
                style = resolvedStyle,
                maxLines = 1,
                softWrap = false,
            )
        }
        val textWidthPx = fullLayout.size.width.toFloat()
        val overflows = containerWidthPx > 1f && textWidthPx > containerWidthPx + 1f
        val spacingPx = (containerWidthPx / 3f).coerceAtLeast(with(density) { 24.dp.toPx() })
        val cycleDistancePx = textWidthPx + spacingPx
        val velocityPxPerSec = with(density) { velocity.toPx() }.coerceAtLeast(1f)

        var isScrolling by remember(text, enabled, overflows) { mutableStateOf(false) }
        val offsetPxState = remember(text, enabled, overflows) { mutableFloatStateOf(0f) }

        LaunchedEffect(text, enabled, overflows, initialDelayMillis, iterations) {
            isScrolling = false
            offsetPxState.floatValue = 0f
            if (!enabled || !overflows || iterations <= 0) return@LaunchedEffect
            if (initialDelayMillis > 0) {
                delay(initialDelayMillis.toLong())
            }
            isScrolling = true
        }

        DisposableEffect(
            clock,
            isScrolling,
            cycleDistancePx,
            velocityPxPerSec,
            iterations,
            repeatDelayMillis,
            tickDivisor,
        ) {
            if (!isScrolling) return@DisposableEffect onDispose {}
            var elapsedScrollMs = 0f
            offsetPxState.floatValue = 0f
            val unregister = clock.registerListener(tickDivisor = tickDivisor) { _, deltaNs ->
                val dtMs = (deltaNs / 1_000_000f).coerceIn(0f, 150f)
                elapsedScrollMs += dtMs
                val step = computeSyncedMarqueeStep(
                    elapsedScrollMs = elapsedScrollMs,
                    cycleDistancePx = cycleDistancePx,
                    velocityPxPerSec = velocityPxPerSec,
                    iterations = iterations,
                    repeatDelayMillis = repeatDelayMillis,
                )
                offsetPxState.floatValue = step.offsetPx
                if (step.finished) {
                    isScrolling = false
                }
            }
            onDispose { unregister() }
        }

        if (isScrolling) {
            val lineHeightDp = with(density) { fullLayout.size.height.toDp() }
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(lineHeightDp),
            ) {
                clipRect {
                    val offset = offsetPxState.floatValue
                    drawText(
                        textLayoutResult = fullLayout,
                        topLeft = Offset(-offset, 0f),
                    )
                    if (offset > 0f) {
                        drawText(
                            textLayoutResult = fullLayout,
                            topLeft = Offset(cycleDistancePx - offset, 0f),
                        )
                    }
                }
            }
        } else {
            Text(
                text = text,
                style = resolvedStyle,
                color = color,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/**
 * Synced 30 FPS replacement for Compose `AnimatedContent` (fade or horizontal slide + fade).
 * Runs on [LauncherSynced30FpsClock] only while transitioning and unregisters immediately
 * once settled (0 FPS when idle).
 */
@Composable
internal fun <T> SyncedAnimatedContent(
    targetState: T,
    modifier: Modifier = Modifier,
    durationMillis: Int = 220,
    easing: Easing = FastOutSlowInEasing,
    tickDivisor: Int = 1,
    sharedClock: LauncherSynced30FpsClock? = null,
    keepFullRate: Boolean = false,
    slideDirection: ((initialState: T, targetState: T) -> Int)? = null,
    content: @Composable (T) -> Unit,
) {
    val clock = rememberSynced30FpsClock(sharedClock)
    var currentState by remember { mutableStateOf(targetState) }
    var previousState by remember { mutableStateOf<T?>(null) }
    var direction by remember { mutableIntStateOf(0) }
    val progressState = remember { mutableFloatStateOf(1f) }
    val driver = remember { SyncedFloatTweenDriver(1f) }
    var isAnimating by remember { mutableStateOf(false) }

    SideEffect {
        if (targetState != currentState) {
            val old = currentState
            previousState = old
            currentState = targetState
            direction = slideDirection?.invoke(old, targetState) ?: 0
            progressState.floatValue = 0f
            driver.retarget(0f, 0, easing)
            val shouldAnimate = driver.retarget(1f, durationMillis, easing)
            isAnimating = shouldAnimate
            if (!shouldAnimate) {
                previousState = null
                progressState.floatValue = 1f
            }
        }
    }

    DisposableEffect(clock, isAnimating, tickDivisor, keepFullRate) {
        if (!isAnimating) return@DisposableEffect onDispose {}
        val unregister = clock.registerListener(
            tickDivisor = tickDivisor,
            keepFullRateForRoad = keepFullRate,
        ) { _, deltaNs ->
            val next = driver.step(deltaNs)
            progressState.floatValue = next
            if (driver.isFinished) {
                previousState = null
                progressState.floatValue = 1f
                isAnimating = false
            }
        }
        onDispose { unregister() }
    }

    Box(
        modifier = modifier.clipToBounds(),
        contentAlignment = Alignment.Center,
    ) {
        val exiting = previousState
        if (exiting != null) {
            key(exiting) {
                Box(
                    modifier = Modifier
                        .graphicsLayer { alpha = (1f - progressState.floatValue).coerceIn(0f, 1f) }
                        .drawWithContent {
                            val dir = direction
                            if (dir != 0) {
                                translate(left = -dir * progressState.floatValue * size.width) {
                                    this@drawWithContent.drawContent()
                                }
                            } else {
                                drawContent()
                            }
                        },
                ) {
                    content(exiting)
                }
            }
        }
        key(currentState) {
            Box(
                modifier = if (exiting != null) {
                    Modifier
                        .graphicsLayer { alpha = progressState.floatValue.coerceIn(0f, 1f) }
                        .drawWithContent {
                            val dir = direction
                            if (dir != 0) {
                                translate(left = dir * (1f - progressState.floatValue) * size.width) {
                                    this@drawWithContent.drawContent()
                                }
                            } else {
                                drawContent()
                            }
                        }
                } else {
                    Modifier
                },
            ) {
                content(currentState)
            }
        }
    }
}

/**
 * Lightweight 1D damped harmonic spring stepped synchronously on [LauncherSynced30FpsClock]
 * (30 FPS) to replace 60 FPS Compose `Animatable.animateTo(spring(...))` loops.
 */
internal class SyncedSpring1D(
    val stiffness: Float,
    dampingRatio: Float,
) {
    var position: Float = 0f
    var velocity: Float = 0f
    private val dampingCoeff: Float = 2f * dampingRatio * sqrt(stiffness)

    /** Returns `true` if still moving, `false` once snapped and settled at [target]. */
    fun step(target: Float, dtSec: Float): Boolean {
        val dt = dtSec.coerceIn(0f, 0.05f)
        if (dt <= 0f) return abs(target - position) >= SETTLE_EPSILON || abs(velocity) >= SETTLE_EPSILON
        val force = (target - position) * stiffness - velocity * dampingCoeff
        velocity += force * dt
        position += velocity * dt
        if (abs(target - position) < SETTLE_EPSILON && abs(velocity) < SETTLE_EPSILON) {
            position = target
            velocity = 0f
            return false
        }
        return true
    }

    companion object {
        private const val SETTLE_EPSILON = 0.05f
    }
}
