package vad.dashing.tbox.ui.launcher

import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import vad.dashing.tbox.mbcan.AmbientLightDomain

class LauncherAmbientBsdBlinkControllerTest {

    @Test
    fun resolveAction_startsOnlyWhenEnabledCanAvailableLightOnAndBsdAlert() {
        assertEquals(
            AmbientBsdBlinkAction.NONE,
            resolveAmbientBsdBlinkAction(
                blinkEnabled = true,
                canAvailable = true,
                atmoLightMode = AmbientLightDomain.MODE_OFF,
                hasBsdAlert = true,
                currentlyBlinking = false,
                lastConfirmedForceOn = false,
            ),
        )
        assertEquals(
            AmbientBsdBlinkAction.NONE,
            resolveAmbientBsdBlinkAction(
                blinkEnabled = true,
                canAvailable = true,
                atmoLightMode = null,
                hasBsdAlert = true,
                currentlyBlinking = false,
                lastConfirmedForceOn = false,
            ),
        )
        assertEquals(
            AmbientBsdBlinkAction.NONE,
            resolveAmbientBsdBlinkAction(
                blinkEnabled = true,
                canAvailable = true,
                atmoLightMode = AmbientLightDomain.MODE_FORCE,
                hasBsdAlert = false,
                currentlyBlinking = false,
                lastConfirmedForceOn = false,
            ),
        )
        assertEquals(
            AmbientBsdBlinkAction.START_BLINKING,
            resolveAmbientBsdBlinkAction(
                blinkEnabled = true,
                canAvailable = true,
                atmoLightMode = AmbientLightDomain.MODE_ON,
                hasBsdAlert = true,
                currentlyBlinking = false,
                lastConfirmedForceOn = false,
            ),
        )
        assertEquals(
            AmbientBsdBlinkAction.START_BLINKING,
            resolveAmbientBsdBlinkAction(
                blinkEnabled = true,
                canAvailable = true,
                atmoLightMode = AmbientLightDomain.MODE_FORCE,
                hasBsdAlert = true,
                currentlyBlinking = false,
                lastConfirmedForceOn = false,
            ),
        )
    }

    @Test
    fun resolveAction_keepsBlinkingDuringOffPhaseAndRestoresOnStop() {
        // While blinking, temporary MODE_OFF from the blink loop itself must keep blinking
        assertEquals(
            AmbientBsdBlinkAction.KEEP_BLINKING,
            resolveAmbientBsdBlinkAction(
                blinkEnabled = true,
                canAvailable = true,
                atmoLightMode = AmbientLightDomain.MODE_OFF,
                hasBsdAlert = true,
                currentlyBlinking = true,
                lastConfirmedForceOn = false,
            ),
        )

        // Alert ended while light was OFF -> must stop and restore ON
        assertEquals(
            AmbientBsdBlinkAction.STOP_AND_RESTORE_ON,
            resolveAmbientBsdBlinkAction(
                blinkEnabled = true,
                canAvailable = true,
                atmoLightMode = AmbientLightDomain.MODE_OFF,
                hasBsdAlert = false,
                currentlyBlinking = true,
                lastConfirmedForceOn = false,
            ),
        )

        // Alert ended after FORCE ON was already confirmed -> stop without redundant write
        assertEquals(
            AmbientBsdBlinkAction.STOP_WITHOUT_RESTORE,
            resolveAmbientBsdBlinkAction(
                blinkEnabled = true,
                canAvailable = true,
                atmoLightMode = AmbientLightDomain.MODE_FORCE,
                hasBsdAlert = false,
                currentlyBlinking = true,
                lastConfirmedForceOn = true,
            ),
        )

        // Feature toggle disabled during OFF phase -> stop and restore ON
        assertEquals(
            AmbientBsdBlinkAction.STOP_AND_RESTORE_ON,
            resolveAmbientBsdBlinkAction(
                blinkEnabled = false,
                canAvailable = true,
                atmoLightMode = AmbientLightDomain.MODE_OFF,
                hasBsdAlert = true,
                currentlyBlinking = true,
                lastConfirmedForceOn = false,
            ),
        )
    }

    @Test
    fun runBlinkLoop_alternatesOffAndForcedAndEndsOnForcedWhenCancelledInOffPhase() = runBlocking {
        val sentModes = mutableListOf<Int>()
        var fakeTime = 0L
        var offDelayCount = 0
        lateinit var loopJob: kotlinx.coroutines.Job

        loopJob = launch {
            runAmbientBsdBlinkLoop(
                stepIntervalMs = 500L,
                shouldRestoreOnStop = { true },
                isCanAvailable = { true },
                onConfirmedForceOnChanged = {},
                executeSetMode = { mode ->
                    sentModes.add(mode)
                    true
                },
                nowMs = { fakeTime },
                delayBlock = { ms ->
                    fakeTime += ms
                    if (sentModes.lastOrNull() == AmbientLightDomain.MODE_OFF) {
                        offDelayCount++
                        if (offDelayCount == 2) {
                            // Cancel right during the 2nd OFF phase
                            loopJob.cancel()
                        }
                    }
                },
            )
        }
        loopJob.join()

        assertEquals(
            listOf(
                AmbientLightDomain.MODE_OFF,
                AmbientLightDomain.MODE_FORCE,
                AmbientLightDomain.MODE_OFF,
                AmbientLightDomain.MODE_FORCE,
            ),
            sentModes,
        )
    }

    @Test
    fun runBlinkLoop_retriesFinalForcedOnIfRestoreWriteInitiallyFails() = runBlocking {
        val sentModes = mutableListOf<Int>()
        var fakeTime = 0L
        var forceAttempts = 0
        lateinit var loopJob: kotlinx.coroutines.Job

        loopJob = launch {
            runAmbientBsdBlinkLoop(
                stepIntervalMs = 500L,
                maxRestoreRetries = 2,
                restoreRetryDelayMs = 250L,
                shouldRestoreOnStop = { true },
                isCanAvailable = { true },
                onConfirmedForceOnChanged = {},
                executeSetMode = { mode ->
                    sentModes.add(mode)
                    if (mode == AmbientLightDomain.MODE_FORCE) {
                        forceAttempts++
                        forceAttempts >= 2 // First restore attempt fails, retry succeeds
                    } else {
                        true
                    }
                },
                nowMs = { fakeTime },
                delayBlock = { ms ->
                    fakeTime += ms
                    if (sentModes.size == 1) {
                        loopJob.cancel()
                    }
                },
            )
        }
        loopJob.join()

        assertEquals(
            listOf(
                AmbientLightDomain.MODE_OFF,
                AmbientLightDomain.MODE_FORCE,
                AmbientLightDomain.MODE_FORCE,
            ),
            sentModes,
        )
    }
}
