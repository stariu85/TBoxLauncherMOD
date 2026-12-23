package vad.dashing.tbox.ui.launcher

import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI

class LauncherSynced30FpsClockTest {

    @Test
    fun stepFrame_caps60HzVsyncTo30FpsAndNotifiesListenersSynchronously() {
        val clock = LauncherSynced30FpsClock(frameIntervalNs = VIRTUAL_ROAD_FRAME_INTERVAL_NS)
        val roadTicks = mutableListOf<Pair<Long, Long>>()
        val otherTicks = mutableListOf<Pair<Long, Long>>()

        assertFalse(clock.hasActiveListeners)
        val unregRoad = clock.registerListener(tickDivisor = 1) { frameNs, deltaNs ->
            roadTicks.add(frameNs to deltaNs)
        }
        val unregOther = clock.registerListener(tickDivisor = 1) { frameNs, deltaNs ->
            otherTicks.add(frameNs to deltaNs)
        }
        assertTrue(clock.hasActiveListeners)
        assertEquals(VIRTUAL_ROAD_FRAME_INTERVAL_NS, clock.effectiveIntervalNs)

        // Simulate 60 Hz VSYNC timestamps (16.67 ms apart):
        val vsyncStepNs = 16_666_667L
        val t0 = 1_000_000_000L
        assertFalse(clock.stepFrame(t0)) // Priming frame
        assertFalse(clock.stepFrame(t0 + vsyncStepNs)) // 16.67 ms < 32 ms -> skipped
        assertTrue(clock.stepFrame(t0 + 2 * vsyncStepNs)) // 33.33 ms >= 32 ms -> tick!
        assertFalse(clock.stepFrame(t0 + 3 * vsyncStepNs)) // 16.67 ms < 32 ms -> skipped
        assertTrue(clock.stepFrame(t0 + 4 * vsyncStepNs)) // 33.33 ms >= 32 ms -> tick!

        // Both listeners received the exact same frame timestamps and deltas on the same ticks.
        assertEquals(2, roadTicks.size)
        assertEquals(roadTicks, otherTicks)
        assertEquals(t0 + 2 * vsyncStepNs, roadTicks[0].first)
        assertEquals(2 * vsyncStepNs, roadTicks[0].second)
        assertEquals(t0 + 4 * vsyncStepNs, roadTicks[1].first)

        // Unregistering all listeners stops active state and resets timing.
        unregRoad()
        assertTrue(clock.hasActiveListeners)
        unregOther()
        assertFalse(clock.hasActiveListeners)
    }

    @Test
    fun stepFrame_syncs15FpsPdcToEverySecond30FpsRoadTickOnSameVsync() {
        val clock = LauncherSynced30FpsClock(frameIntervalNs = VIRTUAL_ROAD_FRAME_INTERVAL_NS)
        val roadTicks = mutableListOf<Pair<Long, Long>>()
        val pdcTicks = mutableListOf<Pair<Long, Long>>()

        val unregRoad = clock.registerListener(tickDivisor = 1) { frameNs, deltaNs ->
            roadTicks.add(frameNs to deltaNs)
        }
        val unregPdc = clock.registerListener(tickDivisor = PDC_CLOCK_TICK_DIVISOR) { frameNs, deltaNs ->
            pdcTicks.add(frameNs to deltaNs)
        }
        assertEquals(VIRTUAL_ROAD_FRAME_INTERVAL_NS, clock.effectiveIntervalNs)

        val vsyncStepNs = 16_666_667L
        val t0 = 1_000_000_000L
        assertFalse(clock.stepFrame(t0)) // Prime
        assertTrue(clock.stepFrame(t0 + 2 * vsyncStepNs)) // Tick #1 -> road only
        assertTrue(clock.stepFrame(t0 + 4 * vsyncStepNs)) // Tick #2 -> road + PDC synced!
        assertTrue(clock.stepFrame(t0 + 6 * vsyncStepNs)) // Tick #3 -> road only
        assertTrue(clock.stepFrame(t0 + 8 * vsyncStepNs)) // Tick #4 -> road + PDC synced!

        assertEquals(4, roadTicks.size)
        assertEquals(2, pdcTicks.size)
        // PDC fired on the exact same VSYNC timestamps as road ticks #2 and #4, with full ~66.7ms delta.
        assertEquals(roadTicks[1].first, pdcTicks[0].first)
        assertEquals(4 * vsyncStepNs, pdcTicks[0].second)
        assertEquals(roadTicks[3].first, pdcTicks[1].first)
        assertEquals(4 * vsyncStepNs, pdcTicks[1].second)

        unregRoad()
        // With only PDC left, effective interval doubles to 64 ms (~15 FPS).
        assertEquals(VIRTUAL_ROAD_FRAME_INTERVAL_NS * 2, clock.effectiveIntervalNs)
        unregPdc()
        assertFalse(clock.hasActiveListeners)
    }

    @Test
    fun pdcOnly_runsAt15FpsAndSleepsBetweenTicksInsteadOfPolling60Hz() {
        val clock = LauncherSynced30FpsClock(frameIntervalNs = VIRTUAL_ROAD_FRAME_INTERVAL_NS)
        val pdcTicks = mutableListOf<Pair<Long, Long>>()

        val unregPdc = clock.registerListener(tickDivisor = PDC_CLOCK_TICK_DIVISOR) { frameNs, deltaNs ->
            pdcTicks.add(frameNs to deltaNs)
        }
        assertEquals(64_000_000L, clock.effectiveIntervalNs)

        val vsyncStepNs = 16_666_667L
        val t0 = 2_000_000_000L
        assertEquals(0L, clock.computeSleepBeforeNextFrameNs(t0))
        assertFalse(clock.stepFrame(t0, t0)) // Prime

        // Immediately after prime/tick, sleep should be ~60 ms (64 ms - 4 ms lead), skipping 3 intermediate VSYNCs.
        val expectedSleepNs = 64_000_000L - LauncherSynced30FpsClock.WAKE_LEAD_NS
        assertEquals(expectedSleepNs, clock.computeSleepBeforeNextFrameNs(t0))

        // Intermediate VSYNCs (16.7ms, 33.3ms, 50.0ms) must not tick.
        assertFalse(clock.stepFrame(t0 + vsyncStepNs, t0 + vsyncStepNs))
        assertFalse(clock.stepFrame(t0 + 2 * vsyncStepNs, t0 + 2 * vsyncStepNs))
        assertFalse(clock.stepFrame(t0 + 3 * vsyncStepNs, t0 + 3 * vsyncStepNs))
        // 4th VSYNC (66.7ms >= 64ms) fires PDC tick cleanly.
        assertTrue(clock.stepFrame(t0 + 4 * vsyncStepNs, t0 + 4 * vsyncStepNs))
        assertEquals(1, pdcTicks.size)
        assertEquals(t0 + 4 * vsyncStepNs, pdcTicks[0].first)
        assertEquals(4 * vsyncStepNs, pdcTicks[0].second)

        unregPdc()
    }

    @Test
    fun stepFrame_wallClockGuardPreventsBackToBackTicksAfterSlowDrawFrame() {
        val clock = LauncherSynced30FpsClock(frameIntervalNs = VIRTUAL_ROAD_FRAME_INTERVAL_NS)
        val ticks = mutableListOf<Long>()
        val unreg = clock.registerListener(tickDivisor = 1) { frameNs, _ -> ticks.add(frameNs) }

        val vsyncStepNs = 16_666_667L
        val f0 = 5_000_000_000L
        val w0 = 5_000_000_000L
        assertFalse(clock.stepFrame(f0, w0)) // Prime

        // Normal first tick after 33.33 ms on both VSYNC and wall clock.
        val f1 = f0 + 2 * vsyncStepNs
        val w1 = w0 + 2 * vsyncStepNs
        assertTrue(clock.stepFrame(f1, w1))
        assertEquals(1, ticks.size)

        // Simulate a slow little-core DrawFrame: VSYNC frameNs jumped by 33.33 ms,
        // but only 21.5 ms of actual wall time elapsed since w1 (< 28 ms wall guard).
        val f2Premature = f1 + 2 * vsyncStepNs
        val w2Premature = w1 + 21_500_000L
        assertFalse(clock.stepFrame(f2Premature, w2Premature))
        assertEquals(1, ticks.size)

        // Once wall time catches up (>= 28 ms after w1), the next VSYNC ticks normally.
        val f3Valid = f1 + 3 * vsyncStepNs
        val w3Valid = w1 + 33_333_334L
        assertTrue(clock.stepFrame(f3Valid, w3Valid))
        assertEquals(2, ticks.size)
        assertEquals(f3Valid, ticks[1])

        unreg()
    }

    @Test
    fun computePdcWaveforms_produceExpectedBoundsAndSeamlessWrap() {
        assertEquals(0.6f, computePdcPulseValue(0f), 1e-4f)
        assertEquals(1.0f, computePdcPulseValue(PDC_PULSE_HALF_PERIOD_MS), 1e-4f)
        assertEquals(0.6f, computePdcPulseValue(PDC_PULSE_HALF_PERIOD_MS * 2f), 1e-4f)
        assertEquals(0.6f, computePdcPulseValue(PDC_ANIM_WRAP_PERIOD_MS), 1e-4f)

        assertEquals(0f, computePdcStandbyJitterPhase(0f), 1e-4f)
        assertEquals(PI.toFloat(), computePdcStandbyJitterPhase(PDC_STANDBY_JITTER_PERIOD_MS / 2f), 1e-4f)
        assertEquals(0f, computePdcStandbyJitterPhase(PDC_STANDBY_JITTER_PERIOD_MS), 1e-4f)
        assertEquals(0f, computePdcStandbyJitterPhase(PDC_ANIM_WRAP_PERIOD_MS), 1e-4f)
    }

    @Test
    fun car3dListenerHandle_switchesDynamicallyBetween30Fps15FpsAnd1FpsSyncedWithRoadAndPdc() {
        val clock = LauncherSynced30FpsClock(frameIntervalNs = VIRTUAL_ROAD_FRAME_INTERVAL_NS)
        val roadTicks = mutableListOf<Long>()
        val pdcTicks = mutableListOf<Long>()
        val carTicks = mutableListOf<Long>()

        val carHandle = clock.registerListenerWithHandle(tickDivisor = CAR_3D_TRANSITION_TICK_DIVISOR) { frameNs, _ ->
            carTicks.add(frameNs)
        }
        assertEquals(VIRTUAL_ROAD_FRAME_INTERVAL_NS, clock.effectiveIntervalNs) // 30 FPS

        val vsyncStepNs = 16_666_667L
        val t0 = 10_000_000_000L
        assertFalse(clock.stepFrame(t0, t0)) // Prime
        assertTrue(clock.stepFrame(t0 + 2 * vsyncStepNs, t0 + 2 * vsyncStepNs)) // 30 FPS transition tick #1
        assertEquals(1, carTicks.size)

        // Transition ends -> drop 3D car to 15 FPS wakeup (divisor = 2).
        carHandle.setTickDivisor(CAR_3D_WAKEUP_TICK_DIVISOR)
        assertEquals(64_000_000L, clock.effectiveIntervalNs) // 15 FPS when car is sole listener

        // 33.3 ms after last tick must be skipped now that car is at 15 FPS.
        assertFalse(clock.stepFrame(t0 + 4 * vsyncStepNs, t0 + 4 * vsyncStepNs))
        // 66.7 ms after last tick fires car at 15 FPS.
        assertTrue(clock.stepFrame(t0 + 6 * vsyncStepNs, t0 + 6 * vsyncStepNs))
        assertEquals(2, carTicks.size)

        // Add road (30 FPS) and PDC (15 FPS): clock runs at 30 FPS, car & PDC fire on the exact same VSYNCs.
        val unregRoad = clock.registerListener(tickDivisor = 1) { frameNs, _ -> roadTicks.add(frameNs) }
        val unregPdc = clock.registerListener(tickDivisor = PDC_CLOCK_TICK_DIVISOR) { frameNs, _ -> pdcTicks.add(frameNs) }
        assertEquals(VIRTUAL_ROAD_FRAME_INTERVAL_NS, clock.effectiveIntervalNs)

        assertTrue(clock.stepFrame(t0 + 8 * vsyncStepNs, t0 + 8 * vsyncStepNs)) // road only
        assertTrue(clock.stepFrame(t0 + 10 * vsyncStepNs, t0 + 10 * vsyncStepNs)) // road + PDC + 3D car synced!
        assertEquals(2, roadTicks.size)
        assertEquals(1, pdcTicks.size)
        assertEquals(3, carTicks.size)
        assertEquals(roadTicks[1], pdcTicks[0])
        assertEquals(roadTicks[1], carTicks[2])

        // Remove road & PDC, drop car to static (~1 FPS), then escalate back to 30 FPS.
        unregRoad()
        unregPdc()
        carHandle.setTickDivisor(CAR_3D_STATIC_TICK_DIVISOR)
        assertEquals(VIRTUAL_ROAD_FRAME_INTERVAL_NS * CAR_3D_STATIC_TICK_DIVISOR, clock.effectiveIntervalNs)
        carHandle.setTickDivisor(CAR_3D_TRANSITION_TICK_DIVISOR)
        assertEquals(VIRTUAL_ROAD_FRAME_INTERVAL_NS, clock.effectiveIntervalNs)

        carHandle.unregister()
        assertFalse(clock.hasActiveListeners)
    }

    @Test
    fun yandexNavOptimization_keepsRoad30FpsCapsUi15FpsAndPreservesStaticCar1Fps() {
        val clock = LauncherSynced30FpsClock(frameIntervalNs = VIRTUAL_ROAD_FRAME_INTERVAL_NS)
        val roadTicks = mutableListOf<Long>()
        val uiTicks = mutableListOf<Long>()
        val carTicks = mutableListOf<Long>()

        val unregRoad = clock.registerListener(keepFullRateForRoad = true) { frameNs, _ ->
            roadTicks.add(frameNs)
        }
        val unregUi = clock.registerListener(tickDivisor = 1) { frameNs, _ ->
            uiTicks.add(frameNs)
        }
        val unregCar = clock.registerListener(tickDivisor = CAR_3D_STATIC_TICK_DIVISOR) { frameNs, _ ->
            carTicks.add(frameNs)
        }
        clock.setYandexNavOptimizationActive(true)
        assertEquals(VIRTUAL_ROAD_FRAME_INTERVAL_NS, clock.effectiveIntervalNs)

        val vsyncStepNs = 16_666_667L
        val t0 = 12_000_000_000L
        assertFalse(clock.stepFrame(t0, t0))
        repeat(60) { index ->
            val frameNs = t0 + (index + 1) * 2 * vsyncStepNs
            assertTrue(clock.stepFrame(frameNs, frameNs))
        }

        assertEquals(60, roadTicks.size)
        assertEquals(30, uiTicks.size)
        assertEquals(2, carTicks.size)
        assertEquals(roadTicks[1], uiTicks[0])
        assertEquals(roadTicks[29], carTicks[0])

        clock.setYandexNavOptimizationActive(false)
        repeat(2) { index ->
            val frameNs = t0 + (61 + index) * 2 * vsyncStepNs
            assertTrue(clock.stepFrame(frameNs, frameNs))
        }
        assertEquals(62, roadTicks.size)
        assertEquals(32, uiTicks.size)
        assertEquals(2, carTicks.size)

        unregRoad()
        unregUi()
        assertEquals(
            VIRTUAL_ROAD_FRAME_INTERVAL_NS * CAR_3D_STATIC_TICK_DIVISOR,
            clock.effectiveIntervalNs,
        )
        clock.setYandexNavOptimizationActive(false)
        assertEquals(
            VIRTUAL_ROAD_FRAME_INTERVAL_NS * CAR_3D_STATIC_TICK_DIVISOR,
            clock.effectiveIntervalNs,
        )
        unregCar()
        assertFalse(clock.hasActiveListeners)
    }

    @Test
    fun resolveCar3dTickDivisor_selects30FpsForTransitionOrWarmupOrBodyAnim15FpsForWakeupAnd1FpsForStatic() {
        assertEquals(
            CAR_3D_TRANSITION_TICK_DIVISOR,
            resolveCar3dTickDivisor(isCameraSwitching = true, isInitializing = false, isDynamic = true),
        )
        assertEquals(
            CAR_3D_TRANSITION_TICK_DIVISOR,
            resolveCar3dTickDivisor(isCameraSwitching = false, isInitializing = true, isDynamic = true),
        )
        assertEquals(
            CAR_3D_TRANSITION_TICK_DIVISOR,
            resolveCar3dTickDivisor(
                isCameraSwitching = false,
                isInitializing = false,
                isDynamic = true,
                isBodyAnimating = true,
            ),
        )
        assertEquals(
            CAR_3D_WAKEUP_TICK_DIVISOR,
            resolveCar3dTickDivisor(isCameraSwitching = false, isInitializing = false, isDynamic = true),
        )
        assertEquals(
            CAR_3D_STATIC_TICK_DIVISOR,
            resolveCar3dTickDivisor(isCameraSwitching = false, isInitializing = false, isDynamic = false),
        )
    }

    @Test
    fun hasDoorOrTrunkStateChanged_detectsOnlyDoorsAndTailgate() {
        val base = LauncherCarRigState()
        assertFalse(hasDoorOrTrunkStateChanged(base, base))
        assertFalse(hasDoorOrTrunkStateChanged(base.copy(speedKmh = 40f, steeringDeg = 12f, sunroofOpen = true), base))
        assertTrue(hasDoorOrTrunkStateChanged(base.copy(doorFlOpen = true), base))
        assertTrue(hasDoorOrTrunkStateChanged(base.copy(doorFrOpen = true), base))
        assertTrue(hasDoorOrTrunkStateChanged(base.copy(doorRlOpen = true), base))
        assertTrue(hasDoorOrTrunkStateChanged(base.copy(doorRrOpen = true), base))
        assertTrue(hasDoorOrTrunkStateChanged(base.copy(tailgateOpen = true), base))
    }

    @Test
    fun syncedFloatTweenDriver_stepsToTargetAndFinishesCleanly() {
        val driver = SyncedFloatTweenDriver(0f)
        assertTrue(driver.isFinished)

        assertTrue(driver.retarget(100f, durationMillis = 200, newEasing = androidx.compose.animation.core.LinearEasing))
        assertFalse(driver.isFinished)

        assertEquals(50f, driver.step(100_000_000L), 1e-3f)
        assertFalse(driver.isFinished)

        assertEquals(100f, driver.step(100_000_000L), 1e-3f)
        assertTrue(driver.isFinished)
    }

    @Test
    fun computeSyncedPulseValue_oscillatesSymmetricallyAndWraps() {
        val easing = androidx.compose.animation.core.LinearEasing
        assertEquals(0.35f, computeSyncedPulseValue(0f, 400, 0.35f, 0.95f, easing), 1e-4f)
        assertEquals(0.65f, computeSyncedPulseValue(200f, 400, 0.35f, 0.95f, easing), 1e-4f)
        assertEquals(0.95f, computeSyncedPulseValue(400f, 400, 0.35f, 0.95f, easing), 1e-4f)
        assertEquals(0.65f, computeSyncedPulseValue(600f, 400, 0.35f, 0.95f, easing), 1e-4f)
        assertEquals(0.35f, computeSyncedPulseValue(800f, 400, 0.35f, 0.95f, easing), 1e-4f)
    }

    @Test
    fun syncedSpring1D_approachesTargetAndSettlesAt30Fps() {
        val spring = SyncedSpring1D(stiffness = 10f, dampingRatio = 0.38f)
        var stillMoving = true
        repeat(300) {
            stillMoving = spring.step(target = 20f, dtSec = 1f / 30f)
        }
        assertFalse(stillMoving)
        assertEquals(20f, spring.position, 1e-3f)
        assertEquals(0f, spring.velocity, 1e-3f)
    }

    @Test
    fun keepRunningWhenStopped_tracksUnstoppableListenersAndTicksViaDirectFrameProvider() {
        var fakeFrameNs = 1_000_000_000L
        val directTicks = mutableListOf<Long>()
        val clock = LauncherSynced30FpsClock(
            frameIntervalNs = VIRTUAL_ROAD_FRAME_INTERVAL_NS,
            wallClockNanos = { fakeFrameNs },
            awaitDirectFrameNanos = {
                fakeFrameNs += VIRTUAL_ROAD_FRAME_INTERVAL_NS
                fakeFrameNs
            },
        )

        assertFalse(clock.hasUnstoppableListeners)
        val regularUnreg = clock.registerListener(tickDivisor = 1) { _, _ -> }
        assertFalse(clock.hasUnstoppableListeners)

        val unstoppableHandle = clock.registerListenerWithHandle(
            tickDivisor = 1,
            keepRunningWhenStopped = true,
        ) { frameNs, _ ->
            directTicks.add(frameNs)
        }
        assertTrue(clock.hasUnstoppableListeners)

        runBlocking {
            val job = launch {
                clock.runWhileActive(useDirectChoreographer = true)
            }
            while (directTicks.size < 2) {
                yield()
            }
            job.cancel()
            job.join()
        }
        assertTrue(directTicks.size >= 2)

        unstoppableHandle.unregister()
        assertFalse(clock.hasUnstoppableListeners)
        regularUnreg()
        assertFalse(clock.hasActiveListeners)
    }

    @Test
    fun shouldRunSynced30FpsClock_stopsWhenPausedEvenWithActiveListeners() {
        assertFalse(shouldRunSynced30FpsClock(hasActiveListeners = false, paused = false))
        assertFalse(shouldRunSynced30FpsClock(hasActiveListeners = false, paused = true))
        assertTrue(shouldRunSynced30FpsClock(hasActiveListeners = true, paused = false))
        assertFalse(shouldRunSynced30FpsClock(hasActiveListeners = true, paused = true))
    }

    @Test
    fun computeSyncedBlinkPatternActive_matches5FlashBurstAndPauseCycle() {
        // 5 flashes of 200ms ON / 200ms OFF (= 2000ms burst) + 1000ms pause = 3000ms cycle
        assertTrue(computeSyncedBlinkPatternActive(0f, 200, 200, 5, 1000))
        assertTrue(computeSyncedBlinkPatternActive(199f, 200, 200, 5, 1000))
        assertFalse(computeSyncedBlinkPatternActive(200f, 200, 200, 5, 1000))
        assertFalse(computeSyncedBlinkPatternActive(399f, 200, 200, 5, 1000))
        assertTrue(computeSyncedBlinkPatternActive(400f, 200, 200, 5, 1000))
        assertTrue(computeSyncedBlinkPatternActive(1600f, 200, 200, 5, 1000)) // 5th flash ON
        assertFalse(computeSyncedBlinkPatternActive(1800f, 200, 200, 5, 1000)) // 5th flash OFF
        assertFalse(computeSyncedBlinkPatternActive(2500f, 200, 200, 5, 1000)) // pause
        assertTrue(computeSyncedBlinkPatternActive(3000f, 200, 200, 5, 1000)) // next cycle ON
    }

    @Test
    fun computeSyncedMarqueeStep_scrollsLinearlyAndStopsAfterConfiguredIterations() {
        // 300 px at 30 px/s -> 10_000 ms per pass
        val start = computeSyncedMarqueeStep(
            elapsedScrollMs = 0f,
            cycleDistancePx = 300f,
            velocityPxPerSec = 30f,
            iterations = 1,
            repeatDelayMillis = 3_000,
        )
        assertEquals(0f, start.offsetPx, 1e-3f)
        assertFalse(start.finished)

        val mid = computeSyncedMarqueeStep(
            elapsedScrollMs = 5_000f,
            cycleDistancePx = 300f,
            velocityPxPerSec = 30f,
            iterations = 1,
            repeatDelayMillis = 3_000,
        )
        assertEquals(150f, mid.offsetPx, 1e-3f)
        assertFalse(mid.finished)

        val end = computeSyncedMarqueeStep(
            elapsedScrollMs = 10_000f,
            cycleDistancePx = 300f,
            velocityPxPerSec = 30f,
            iterations = 1,
            repeatDelayMillis = 3_000,
        )
        assertEquals(0f, end.offsetPx, 1e-3f)
        assertTrue(end.finished)

        // Two iterations with 3000 ms repeat delay: pause at 11_500 ms, second pass mid at 18_000 ms, done at 23_000 ms
        val pause = computeSyncedMarqueeStep(
            elapsedScrollMs = 11_500f,
            cycleDistancePx = 300f,
            velocityPxPerSec = 30f,
            iterations = 2,
            repeatDelayMillis = 3_000,
        )
        assertEquals(0f, pause.offsetPx, 1e-3f)
        assertFalse(pause.finished)

        val secondMid = computeSyncedMarqueeStep(
            elapsedScrollMs = 18_000f,
            cycleDistancePx = 300f,
            velocityPxPerSec = 30f,
            iterations = 2,
            repeatDelayMillis = 3_000,
        )
        assertEquals(150f, secondMid.offsetPx, 1e-3f)
        assertFalse(secondMid.finished)

        val secondDone = computeSyncedMarqueeStep(
            elapsedScrollMs = 23_000f,
            cycleDistancePx = 300f,
            velocityPxPerSec = 30f,
            iterations = 2,
            repeatDelayMillis = 3_000,
        )
        assertEquals(0f, secondDone.offsetPx, 1e-3f)
        assertTrue(secondDone.finished)
    }

    @Test
    fun roadAnimation20Fps_ticksEveryThirdVsyncOn60HzAndSleepsBetweenFrames() {
        val clock = LauncherSynced30FpsClock(frameIntervalNs = VIRTUAL_ROAD_FRAME_INTERVAL_NS)
        val roadTicks = mutableListOf<Pair<Long, Long>>()
        val pdcTicks = mutableListOf<Pair<Long, Long>>()
        val carTicks = mutableListOf<Long>()

        val unregRoad = clock.registerListener(
            tickDivisor = resolveRoadAnimationTickDivisor(20),
            minIntervalNs = resolveRoadAnimationMinIntervalNs(20),
        ) { frameNs, deltaNs ->
            roadTicks.add(frameNs to deltaNs)
        }
        val unregPdc = clock.registerListener(tickDivisor = PDC_CLOCK_TICK_DIVISOR) { frameNs, deltaNs ->
            pdcTicks.add(frameNs to deltaNs)
        }
        val unregCar = clock.registerListener(tickDivisor = CAR_3D_STATIC_TICK_DIVISOR) { frameNs, _ ->
            carTicks.add(frameNs)
        }

        assertEquals(VIRTUAL_ROAD_20_FPS_INTERVAL_NS, clock.effectiveIntervalNs)

        val vsyncStepNs = 16_666_667L
        val t0 = 3_000_000_000L
        assertFalse(clock.stepFrame(t0, t0)) // Prime
        assertEquals(
            VIRTUAL_ROAD_20_FPS_INTERVAL_NS - LauncherSynced30FpsClock.WAKE_LEAD_NS,
            clock.computeSleepBeforeNextFrameNs(t0),
        )

        // 1st and 2nd VSYNC (16.7ms, 33.3ms) are skipped; 3rd VSYNC (50.0ms) fires road only.
        assertFalse(clock.stepFrame(t0 + vsyncStepNs, t0 + vsyncStepNs))
        assertFalse(clock.stepFrame(t0 + 2 * vsyncStepNs, t0 + 2 * vsyncStepNs))
        assertTrue(clock.stepFrame(t0 + 3 * vsyncStepNs, t0 + 3 * vsyncStepNs))
        assertEquals(1, roadTicks.size)
        assertEquals(3 * vsyncStepNs, roadTicks[0].second)
        assertEquals(0, pdcTicks.size)

        // Run through 60 VSYNCs (1 second total): road should fire exactly 20 times (every 50 ms),
        // PDC at ~100 ms intervals, and static 1 FPS car once at ~1000 ms.
        for (vsync in 4..60) {
            val frameNs = t0 + vsync * vsyncStepNs
            clock.stepFrame(frameNs, frameNs)
        }
        assertEquals(20, roadTicks.size)
        assertEquals(10, pdcTicks.size)
        assertEquals(6 * vsyncStepNs, pdcTicks[0].second)
        assertEquals(1, carTicks.size)

        // Switching to a 30 FPS transition keeps road throttled by its 20 FPS minIntervalNs.
        val unregTransition = clock.registerListener(tickDivisor = 1) { _, _ -> }
        assertEquals(VIRTUAL_ROAD_FRAME_INTERVAL_NS, clock.effectiveIntervalNs)
        unregTransition()
        assertEquals(VIRTUAL_ROAD_20_FPS_INTERVAL_NS, clock.effectiveIntervalNs)

        unregRoad()
        unregPdc()
        unregCar()
        assertFalse(clock.hasActiveListeners)
    }

    @Test
    fun roadAnimationHelpers_map15And20And30FpsProperly() {
        assertEquals(2, resolveRoadAnimationTickDivisor(15))
        assertEquals(0L, resolveRoadAnimationMinIntervalNs(15))

        assertEquals(1, resolveRoadAnimationTickDivisor(20))
        assertEquals(VIRTUAL_ROAD_20_FPS_INTERVAL_NS, resolveRoadAnimationMinIntervalNs(20))

        assertEquals(1, resolveRoadAnimationTickDivisor(30))
        assertEquals(0L, resolveRoadAnimationMinIntervalNs(30))

        assertEquals(30, normalizeExperimentalRoadAnimationFps(99))
        assertEquals(15, normalizeExperimentalRoadAnimationFps(15))
        assertEquals(20, normalizeExperimentalRoadAnimationFps(20))
        assertEquals(30, normalizeExperimentalRoadAnimationFps(30))
    }

    @Test
    fun yandexNavOptimization_preservesConfiguredRoad20FpsWhileCappingOtherUi() {
        val clock = LauncherSynced30FpsClock(frameIntervalNs = VIRTUAL_ROAD_FRAME_INTERVAL_NS)
        val roadTicks = mutableListOf<Long>()
        val uiTicks = mutableListOf<Long>()
        val carTicks = mutableListOf<Long>()

        val unregRoad = clock.registerListener(
            tickDivisor = resolveRoadAnimationTickDivisor(20),
            keepFullRateForRoad = true,
            minIntervalNs = resolveRoadAnimationMinIntervalNs(20),
        ) { frameNs, _ ->
            roadTicks.add(frameNs)
        }
        val unregUi = clock.registerListener(tickDivisor = 1) { frameNs, _ ->
            uiTicks.add(frameNs)
        }
        val unregCar = clock.registerListener(tickDivisor = CAR_3D_STATIC_TICK_DIVISOR) { frameNs, _ ->
            carTicks.add(frameNs)
        }

        clock.setYandexNavOptimizationActive(true)
        assertEquals(VIRTUAL_ROAD_20_FPS_INTERVAL_NS, clock.effectiveIntervalNs)

        val vsyncStepNs = 16_666_667L
        val t0 = 14_000_000_000L
        assertFalse(clock.stepFrame(t0, t0))
        for (vsync in 1..60) {
            val frameNs = t0 + vsync * vsyncStepNs
            clock.stepFrame(frameNs, frameNs)
        }

        assertEquals(20, roadTicks.size)
        assertEquals(10, uiTicks.size)
        assertEquals(1, carTicks.size)

        unregRoad()
        unregUi()
        unregCar()
        assertFalse(clock.hasActiveListeners)
    }
}
