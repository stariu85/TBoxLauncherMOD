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
}
