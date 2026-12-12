package vad.dashing.tbox

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TboxRepositoryTest {

    @Test
    fun currentThemePublishesLightAndDarkValues() {
        withOriginalTheme {
            TboxRepository.updateCurrentTheme(1)
            assertEquals(1, TboxRepository.currentTheme.value)

            TboxRepository.updateCurrentTheme(2)
            assertEquals(2, TboxRepository.currentTheme.value)
        }
    }

    @Test
    fun currentThemeRejectsUnsupportedValues() {
        withOriginalTheme {
            listOf(0, 3).forEach { invalidValue ->
                val original = TboxRepository.currentTheme.value
                val error = runCatching {
                    TboxRepository.updateCurrentTheme(invalidValue)
                }.exceptionOrNull()

                assertTrue(error is IllegalArgumentException)
                assertEquals(original, TboxRepository.currentTheme.value)
            }
        }
    }

    private fun withOriginalTheme(block: () -> Unit) {
        val original = TboxRepository.currentTheme.value
        try {
            block()
        } finally {
            TboxRepository.updateCurrentTheme(original)
        }
    }
}
