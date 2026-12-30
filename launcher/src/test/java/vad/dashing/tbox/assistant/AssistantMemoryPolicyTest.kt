package vad.dashing.tbox.assistant

import android.content.ComponentCallbacks2
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@Suppress("DEPRECATION")
class AssistantMemoryPolicyTest {
    @Test
    fun shouldUnloadAssistantOnTrimMemory_onlyTriggersOnHighPressure() {
        assertFalse(shouldUnloadAssistantOnTrimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE))
        assertFalse(shouldUnloadAssistantOnTrimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW))
        assertFalse(shouldUnloadAssistantOnTrimMemory(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN))
        assertFalse(shouldUnloadAssistantOnTrimMemory(ComponentCallbacks2.TRIM_MEMORY_BACKGROUND))

        assertTrue(shouldUnloadAssistantOnTrimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL))
        assertTrue(shouldUnloadAssistantOnTrimMemory(ComponentCallbacks2.TRIM_MEMORY_MODERATE))
        assertTrue(shouldUnloadAssistantOnTrimMemory(ComponentCallbacks2.TRIM_MEMORY_COMPLETE))
    }

    @Test
    fun assistantConfig_usesCompactLlmBuffers() {
        assertEquals(1024, AssistantConfig.LLM_CONTEXT_SIZE)
        assertEquals(0, AssistantConfig.LLM_CONTEXT_CHECKPOINTS)
        assertEquals(256, AssistantConfig.LLM_BATCH_SIZE)
        assertEquals(256, AssistantConfig.LLM_UBATCH_SIZE)
        assertEquals(120_000L, AssistantConfig.TTS_IDLE_UNLOAD_TIMEOUT_MS)
    }

    @Test
    fun shouldTriggerBackgroundLlmLoad_onlyWhenDeepSeekUnavailableForUser() {
        assertTrue(
            shouldTriggerBackgroundLlmLoad(
                isUserInvocation = true,
                autoUnloadEnabled = false,
                deepSeekAvailable = false,
                llmAlreadyLoaded = false,
                llmLoadInProgress = false,
                llmModelPresent = true,
            ),
        )
        assertFalse(
            shouldTriggerBackgroundLlmLoad(
                isUserInvocation = true,
                autoUnloadEnabled = false,
                deepSeekAvailable = true,
                llmAlreadyLoaded = false,
                llmLoadInProgress = false,
                llmModelPresent = true,
            ),
        )
        assertFalse(
            shouldTriggerBackgroundLlmLoad(
                isUserInvocation = false,
                autoUnloadEnabled = false,
                deepSeekAvailable = false,
                llmAlreadyLoaded = false,
                llmLoadInProgress = false,
                llmModelPresent = true,
            ),
        )
        assertFalse(
            shouldTriggerBackgroundLlmLoad(
                isUserInvocation = true,
                autoUnloadEnabled = true,
                deepSeekAvailable = false,
                llmAlreadyLoaded = false,
                llmLoadInProgress = false,
                llmModelPresent = true,
            ),
        )
        assertFalse(
            shouldTriggerBackgroundLlmLoad(
                isUserInvocation = true,
                autoUnloadEnabled = false,
                deepSeekAvailable = false,
                llmAlreadyLoaded = true,
                llmLoadInProgress = false,
                llmModelPresent = true,
            ),
        )
        assertFalse(
            shouldTriggerBackgroundLlmLoad(
                isUserInvocation = true,
                autoUnloadEnabled = false,
                deepSeekAvailable = false,
                llmAlreadyLoaded = false,
                llmLoadInProgress = true,
                llmModelPresent = true,
            ),
        )
        assertFalse(
            shouldTriggerBackgroundLlmLoad(
                isUserInvocation = true,
                autoUnloadEnabled = false,
                deepSeekAvailable = false,
                llmAlreadyLoaded = false,
                llmLoadInProgress = false,
                llmModelPresent = false,
            ),
        )
    }

    @Test
    fun shouldSkipLocalTtsOnStartup_requiresEnabledHealthyYandexWithNetworkAndKey() {
        assertTrue(
            AssistantTtsEngine.shouldSkipLocalTtsOnStartup(
                yandexEnabled = true,
                networkAvailable = true,
                hasYandexKey = true,
                lastYandexHealthy = null,
            ),
        )
        assertTrue(
            AssistantTtsEngine.shouldSkipLocalTtsOnStartup(
                yandexEnabled = true,
                networkAvailable = true,
                hasYandexKey = true,
                lastYandexHealthy = true,
            ),
        )
        assertFalse(
            AssistantTtsEngine.shouldSkipLocalTtsOnStartup(
                yandexEnabled = true,
                networkAvailable = true,
                hasYandexKey = true,
                lastYandexHealthy = false,
            ),
        )
        assertFalse(
            AssistantTtsEngine.shouldSkipLocalTtsOnStartup(
                yandexEnabled = false,
                networkAvailable = true,
                hasYandexKey = true,
                lastYandexHealthy = true,
            ),
        )
        assertFalse(
            AssistantTtsEngine.shouldSkipLocalTtsOnStartup(
                yandexEnabled = true,
                networkAvailable = false,
                hasYandexKey = true,
                lastYandexHealthy = true,
            ),
        )
        assertFalse(
            AssistantTtsEngine.shouldSkipLocalTtsOnStartup(
                yandexEnabled = true,
                networkAvailable = true,
                hasYandexKey = false,
                lastYandexHealthy = true,
            ),
        )
    }

    @Test
    fun assistantUiState_hasAnyLoadedTracksPartialModularLoad() {
        assertFalse(AssistantUiState().hasAnyLoaded)
        assertTrue(AssistantUiState(audioLoaded = true, llmLoaded = false, modelsLoaded = false).hasAnyLoaded)
        assertTrue(AssistantUiState(audioLoaded = false, llmLoaded = true, modelsLoaded = false).hasAnyLoaded)
        assertTrue(AssistantUiState(audioLoaded = true, llmLoaded = true, modelsLoaded = true).hasAnyLoaded)
    }
}
