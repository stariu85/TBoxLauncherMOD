package vad.dashing.tbox.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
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

    @Test
    fun cardWidth_clampsToMinWidthForShortText() {
        val width = calculateIncomingCallBubbleCardWidthPx(
            minWidthPx = 560,
            maxWidthPx = 1864,
            nonTextWidthPx = 368,
            maxTextWidthPx = 120,
            slackPx = 16,
        )

        assertEquals(560, width)
    }

    @Test
    fun cardWidth_expandsDynamicallyToFitNameNumberAndSlack() {
        val width = calculateIncomingCallBubbleCardWidthPx(
            minWidthPx = 560,
            maxWidthPx = 1864,
            nonTextWidthPx = 368,
            maxTextWidthPx = 280,
            slackPx = 16,
        )

        assertEquals(664, width)
    }

    @Test
    fun cardWidth_clampsToMaxWidthWhenTextExceedsScreen() {
        val width = calculateIncomingCallBubbleCardWidthPx(
            minWidthPx = 560,
            maxWidthPx = 1864,
            nonTextWidthPx = 368,
            maxTextWidthPx = 1700,
            slackPx = 16,
        )

        assertEquals(1864, width)
    }

    @Test
    fun cardWidth_clampsToMaxWidthWhenMinExceedsMax() {
        val width = calculateIncomingCallBubbleCardWidthPx(
            minWidthPx = 560,
            maxWidthPx = 500,
            nonTextWidthPx = 368,
            maxTextWidthPx = 200,
            slackPx = 16,
        )

        assertEquals(500, width)
    }

    @Test
    fun wrapCallerName_staysSingleLineWhenItFits() {
        assertFalse(
            shouldWrapCallerNameByWords(
                text = "Наталька",
                singleLineWidthPx = 240,
                longestWordWidthPx = 240,
                maxTextWidthPx = 280,
            ),
        )
    }

    @Test
    fun wrapCallerName_wrapsByWordsWhenMultipleWordsExceedWidthAndEachFits() {
        assertTrue(
            shouldWrapCallerNameByWords(
                text = "Иван Иванов",
                singleLineWidthPx = 520,
                longestWordWidthPx = 280,
                maxTextWidthPx = 360,
            ),
        )
    }

    @Test
    fun wrapCallerName_doesNotBreakSingleLongWordMidWord() {
        assertFalse(
            shouldWrapCallerNameByWords(
                text = "Оченьдлинноеимя",
                singleLineWidthPx = 520,
                longestWordWidthPx = 520,
                maxTextWidthPx = 360,
            ),
        )
    }

    @Test
    fun wrapCallerName_doesNotWrapWhenOneWordExceedsAvailableWidth() {
        assertFalse(
            shouldWrapCallerNameByWords(
                text = "Иван Оченьдлиннаяфамилия",
                singleLineWidthPx = 700,
                longestWordWidthPx = 500,
                maxTextWidthPx = 360,
            ),
        )
    }
}
