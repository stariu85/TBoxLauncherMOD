package vad.dashing.tbox.phone

import org.junit.Assert.assertEquals
import org.junit.Test

class IncomingCallBubbleLayoutTest {

    @Test
    fun bubbleFittingInsideUsableBounds_centersWithinUsableZone() {
        val range = calculateIncomingCallBubbleXRange(
            usableLeft = 447,
            usableRight = 1920,
            screenWidthPx = 1920,
            windowWidthPx = 900,
            marginHPx = 28,
        )

        assertEquals(419, range.minX)
        assertEquals(1048, range.maxX)
        assertEquals(733, range.centeredX)
    }

    @Test
    fun bubbleWiderThanUsableBounds_centersAcrossFullScreen() {
        val range = calculateIncomingCallBubbleXRange(
            usableLeft = 447,
            usableRight = 1920,
            screenWidthPx = 1920,
            windowWidthPx = 1700,
            marginHPx = 28,
        )

        assertEquals(-28, range.minX)
        assertEquals(248, range.maxX)
        assertEquals(110, range.centeredX)
    }

    @Test
    fun fullScreenBubble_keepsSymmetricMargins() {
        val range = calculateIncomingCallBubbleXRange(
            usableLeft = 447,
            usableRight = 1920,
            screenWidthPx = 1920,
            windowWidthPx = 1920,
            marginHPx = 28,
        )

        assertEquals(-28, range.minX)
        assertEquals(28, range.maxX)
        assertEquals(0, range.centeredX)
    }
}
