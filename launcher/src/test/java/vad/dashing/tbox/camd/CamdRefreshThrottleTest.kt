package vad.dashing.tbox.camd

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CamdRefreshThrottleTest {

    @Test
    fun passiveStatusRefresh_skipsDuplicateBurstWithinCooldownWhenConnected() {
        assertTrue(
            CamdCameraRepository.shouldSkipPassiveStatusRefresh(
                forceLog = false,
                isConnected = true,
                nowMs = 10_500L,
                lastRefreshMs = 10_000L,
                cooldownMs = 1_500L,
            ),
        )
        assertFalse(
            CamdCameraRepository.shouldSkipPassiveStatusRefresh(
                forceLog = false,
                isConnected = true,
                nowMs = 11_500L,
                lastRefreshMs = 10_000L,
                cooldownMs = 1_500L,
            ),
        )
        assertFalse(
            CamdCameraRepository.shouldSkipPassiveStatusRefresh(
                forceLog = true,
                isConnected = true,
                nowMs = 10_050L,
                lastRefreshMs = 10_000L,
                cooldownMs = 1_500L,
            ),
        )
        assertFalse(
            CamdCameraRepository.shouldSkipPassiveStatusRefresh(
                forceLog = false,
                isConnected = false,
                nowMs = 10_050L,
                lastRefreshMs = 10_000L,
                cooldownMs = 1_500L,
            ),
        )
    }

    @Test
    fun passivePresetsRefresh_reusesFreshCacheWithinCooldown() {
        assertFalse(
            CamdCameraRepository.shouldFetchPresetsForRefresh(
                requestedFetchPresets = true,
                forceLog = false,
                hasCachedPresets = true,
                nowMs = 20_000L,
                lastPresetsMs = 10_000L,
                cooldownMs = 15_000L,
            ),
        )
        assertTrue(
            CamdCameraRepository.shouldFetchPresetsForRefresh(
                requestedFetchPresets = true,
                forceLog = false,
                hasCachedPresets = true,
                nowMs = 25_000L,
                lastPresetsMs = 10_000L,
                cooldownMs = 15_000L,
            ),
        )
        assertTrue(
            CamdCameraRepository.shouldFetchPresetsForRefresh(
                requestedFetchPresets = true,
                forceLog = false,
                hasCachedPresets = false,
                nowMs = 10_100L,
                lastPresetsMs = 10_000L,
                cooldownMs = 15_000L,
            ),
        )
        assertTrue(
            CamdCameraRepository.shouldFetchPresetsForRefresh(
                requestedFetchPresets = true,
                forceLog = true,
                hasCachedPresets = true,
                nowMs = 10_100L,
                lastPresetsMs = 10_000L,
                cooldownMs = 15_000L,
            ),
        )
        assertFalse(
            CamdCameraRepository.shouldFetchPresetsForRefresh(
                requestedFetchPresets = false,
                forceLog = true,
                hasCachedPresets = false,
                nowMs = 50_000L,
                lastPresetsMs = 0L,
                cooldownMs = 15_000L,
            ),
        )
    }
}
