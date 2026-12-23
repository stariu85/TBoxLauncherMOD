package vad.dashing.tbox.ui.launcher

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LauncherFloatingUiShadowTest {

    @Test
    fun evaluateFloatingShadowFalloff_matchesFourStopCurveAndIsMonotonic() {
        assertEquals(1.00f, evaluateFloatingShadowFalloff(0.00f), 1e-4f)
        assertEquals(0.56f, evaluateFloatingShadowFalloff(0.28f), 1e-4f)
        assertEquals(0.20f, evaluateFloatingShadowFalloff(0.60f), 1e-4f)
        assertEquals(0.00f, evaluateFloatingShadowFalloff(1.00f), 1e-4f)

        var prev = evaluateFloatingShadowFalloff(0f)
        for (i in 1..100) {
            val cur = evaluateFloatingShadowFalloff(i / 100f)
            assertTrue("Falloff must be non-increasing at step $i", cur <= prev + 1e-6f)
            prev = cur
        }
    }

    @Test
    fun buildFloatingShadowAtlasPixels_rounded_hasTransparentInteriorAndSymmetricEdges() {
        val r = 16
        val s = 12
        val strip = 4
        val cornerSize = r + s
        val atlasSize = cornerSize * 2 + strip
        val pixels = buildFloatingShadowAtlasPixels(
            outerRadiusPx = r,
            spreadPx = s,
            isDarkTheme = true,
            centerStripPx = strip,
        )
        assertEquals(atlasSize * atlasSize, pixels.size)

        fun alphaAt(x: Int, y: Int): Int = (pixels[y * atlasSize + x] ushr 24) and 0xFF

        // Center of the card interior must be strictly transparent (no interior bleed)
        for (y in cornerSize until cornerSize + strip) {
            for (x in cornerSize until cornerSize + strip) {
                assertEquals("Interior ($x,$y) must be transparent", 0, alphaAt(x, y))
            }
        }
        // Pixel just inside the rounded corner arc must be transparent
        assertEquals(0, alphaAt(s + r - 1, s + r - 1))

        // Pixels immediately outside all 4 straight edges must have strong symmetric shadow
        val topAlpha = alphaAt(cornerSize + 1, s - 1)
        val bottomAlpha = alphaAt(cornerSize + 1, atlasSize - s)
        val leftAlpha = alphaAt(s - 1, cornerSize + 1)
        val rightAlpha = alphaAt(atlasSize - s, cornerSize + 1)
        assertTrue("Expected non-zero shadow right outside card edge", topAlpha > 20)
        assertEquals(topAlpha, bottomAlpha)
        assertEquals(topAlpha, leftAlpha)
        assertEquals(topAlpha, rightAlpha)

        // All columns in the center strip must be identical so horizontal stretching has no seams
        for (y in 0 until s) {
            val expected = pixels[y * atlasSize + cornerSize]
            for (x in cornerSize until cornerSize + strip) {
                assertEquals("Top strip column mismatch at ($x,$y)", expected, pixels[y * atlasSize + x])
            }
        }

        // Far corner of the atlas must be transparent (outside spread radius)
        assertEquals(0, alphaAt(0, 0))
        assertEquals(0, alphaAt(atlasSize - 1, atlasSize - 1))
    }

    @Test
    fun buildFloatingShadowAtlasPixels_sharpCorner_usesLightThemeRgbAndTransparentInterior() {
        val s = 10
        val strip = 4
        val atlasSize = s * 2 + strip
        val pixels = buildFloatingShadowAtlasPixels(
            outerRadiusPx = 0,
            spreadPx = s,
            isDarkTheme = false,
            centerStripPx = strip,
        )
        // Interior must be completely transparent
        for (y in s until s + strip) {
            for (x in s until s + strip) {
                assertEquals(0, pixels[y * atlasSize + x])
            }
        }
        // Outside edge must use light-theme slate tint (0x0F172A)
        val sample = pixels[(s - 1) * atlasSize + s + 1]
        val alpha = (sample ushr 24) and 0xFF
        val rgb = sample and 0xFFFFFF
        assertTrue(alpha > 0)
        assertEquals(0x0F172A, rgb)
    }

    @Test
    fun resolveFloatingOverlayButtonColor_matchesClassicAndModernAdasButtons() {
        val baseColor = Color(0x80232D3B)

        assertEquals(
            null,
            resolveFloatingOverlayButtonColor(
                floatingUiEnabled = false,
                panelTransparencyPercent = 20,
                baseColor = baseColor,
            ),
        )

        val modernColor = requireNotNull(
            resolveFloatingOverlayButtonColor(
                floatingUiEnabled = true,
                panelTransparencyPercent = 20,
                baseColor = baseColor,
            ),
        )
        assertEquals(baseColor.red, modernColor.red, 1e-4f)
        assertEquals(baseColor.green, modernColor.green, 1e-4f)
        assertEquals(baseColor.blue, modernColor.blue, 1e-4f)
        assertEquals(0.92f, modernColor.alpha, 0.002f)
    }

    @Test
    fun resolveFloatingOverlayTransparencyTokens_disabledReturnsFullOpacity() {
        val tokens = resolveFloatingOverlayTransparencyTokens(
            floatingUiEnabled = false,
            panelTransparencyPercent = 50,
        )
        assertEquals(false, tokens.floatingUiEnabled)
        assertEquals(1f, tokens.menuBackdropAlpha, 1e-4f)
        assertEquals(1f, tokens.iconBackdropAlpha, 1e-4f)
        assertEquals(1f, tokens.buttonAlpha, 1e-4f)
    }

    @Test
    fun resolveFloatingOverlayTransparencyTokens_usesFullTransparencyForBackdropAndIconsAndFortyPercentForButtons() {
        val tokens20 = resolveFloatingOverlayTransparencyTokens(
            floatingUiEnabled = true,
            panelTransparencyPercent = 20,
        )
        assertEquals(true, tokens20.floatingUiEnabled)
        assertEquals(0.80f, tokens20.menuBackdropAlpha, 1e-4f)
        assertEquals(0.80f, tokens20.iconBackdropAlpha, 1e-4f)
        assertEquals(0.92f, tokens20.buttonAlpha, 1e-4f)

        val tokens50 = resolveFloatingOverlayTransparencyTokens(
            floatingUiEnabled = true,
            panelTransparencyPercent = 50,
        )
        assertEquals(0.50f, tokens50.menuBackdropAlpha, 1e-4f)
        assertEquals(0.50f, tokens50.iconBackdropAlpha, 1e-4f)
        assertEquals(0.80f, tokens50.buttonAlpha, 1e-4f)

        val tokens80 = resolveFloatingOverlayTransparencyTokens(
            floatingUiEnabled = true,
            panelTransparencyPercent = 80,
        )
        assertEquals(0.20f, tokens80.menuBackdropAlpha, 1e-4f)
        assertEquals(0.20f, tokens80.iconBackdropAlpha, 1e-4f)
        assertEquals(0.68f, tokens80.buttonAlpha, 1e-4f)
    }

    @Test
    fun resolveProgramWindowPlaceholderTitleAlpha_usesFortyPercentOfPanelTransparencyInFloatingUi() {
        assertEquals(1f, resolveProgramWindowPlaceholderTitleAlpha(false, 0.50f), 1e-4f)
        assertEquals(0.96f, resolveProgramWindowPlaceholderTitleAlpha(true, 0.90f), 1e-4f)
        assertEquals(0.80f, resolveProgramWindowPlaceholderTitleAlpha(true, 0.50f), 1e-4f)
        assertEquals(0.64f, resolveProgramWindowPlaceholderTitleAlpha(true, 0.10f), 1e-4f)
        assertEquals(0.96f, resolveProgramWindowPlaceholderTitleAlpha(true, 1.50f), 1e-4f)
        assertEquals(0.60f, resolveProgramWindowPlaceholderTitleAlpha(true, -0.20f), 1e-4f)
    }

    @Test
    fun resolveFloatingInnerCornerRadiusOffsetDp_scalesHalfUpAndOneToOneDownOnlyInModernUi() {
        assertEquals(0f, resolveFloatingInnerCornerRadiusOffsetDp(floatingUiEnabled = false, windowCornerRadiusDp = 30), 1e-4f)
        assertEquals(0f, resolveFloatingInnerCornerRadiusOffsetDp(floatingUiEnabled = false, windowCornerRadiusDp = 4), 1e-4f)

        assertEquals(0f, resolveFloatingInnerCornerRadiusOffsetDp(floatingUiEnabled = true, windowCornerRadiusDp = 16), 1e-4f)
        assertEquals(1f, resolveFloatingInnerCornerRadiusOffsetDp(floatingUiEnabled = true, windowCornerRadiusDp = 18), 1e-4f)
        assertEquals(2f, resolveFloatingInnerCornerRadiusOffsetDp(floatingUiEnabled = true, windowCornerRadiusDp = 20), 1e-4f)
        assertEquals(7f, resolveFloatingInnerCornerRadiusOffsetDp(floatingUiEnabled = true, windowCornerRadiusDp = 30), 1e-4f)
        assertEquals(-2f, resolveFloatingInnerCornerRadiusOffsetDp(floatingUiEnabled = true, windowCornerRadiusDp = 14), 1e-4f)
        assertEquals(-12f, resolveFloatingInnerCornerRadiusOffsetDp(floatingUiEnabled = true, windowCornerRadiusDp = 4), 1e-4f)

        // Clamps to supported window corner range 4..30 dp
        assertEquals(7f, resolveFloatingInnerCornerRadiusOffsetDp(floatingUiEnabled = true, windowCornerRadiusDp = 60), 1e-4f)
        assertEquals(-12f, resolveFloatingInnerCornerRadiusOffsetDp(floatingUiEnabled = true, windowCornerRadiusDp = 0), 1e-4f)
    }

    @Test
    fun applyFloatingInnerCornerRadiusOffset_addsOffsetAndClampsAtZero() {
        assertEquals(14.dp, applyFloatingInnerCornerRadiusOffset(14.dp, 0f))
        assertEquals(15.dp, applyFloatingInnerCornerRadiusOffset(14.dp, 1f))
        assertEquals(21.dp, applyFloatingInnerCornerRadiusOffset(14.dp, 7f))
        assertEquals(2.dp, applyFloatingInnerCornerRadiusOffset(14.dp, -12f))
        assertEquals(17.dp, applyFloatingInnerCornerRadiusOffset(16.dp, 1f))
        assertEquals(4.dp, applyFloatingInnerCornerRadiusOffset(16.dp, -12f))
        assertEquals(0.dp, applyFloatingInnerCornerRadiusOffset(11.dp, -12f))
    }

    @Test
    fun computePreTintedFrostedPixels_blendsSrcOverAndProducesOpaqueOutput() {
        val src = intArrayOf(
            0xFF000000.toInt(),
            0xFFFFFFFF.toInt(),
            0xFF6496C8.toInt(),
        )

        // Transparent tint keeps original RGB with forced opaque alpha
        val transparentTint = computePreTintedFrostedPixels(src, 0x00FF0000)
        assertEquals(0xFF000000.toInt(), transparentTint[0])
        assertEquals(0xFFFFFFFF.toInt(), transparentTint[1])
        assertEquals(0xFF6496C8.toInt(), transparentTint[2])

        // Fully opaque tint replaces all pixels with opaque tint RGB
        val opaqueTint = computePreTintedFrostedPixels(src, 0xFF123456.toInt())
        opaqueTint.forEach { px ->
            assertEquals(0xFF123456.toInt(), px)
        }

        // 50% white tint over black/white/mid-blue
        val halfWhiteTint = computePreTintedFrostedPixels(src, 0x80FFFFFF.toInt())
        halfWhiteTint.forEach { px ->
            assertEquals(0xFF, (px ushr 24) and 0xFF)
        }
        // Black + 128/255 white -> ~128
        assertEquals(128, (halfWhiteTint[0] ushr 16) and 0xFF)
        assertEquals(128, (halfWhiteTint[0] ushr 8) and 0xFF)
        assertEquals(128, halfWhiteTint[0] and 0xFF)
        // White + 128/255 white -> 255
        assertEquals(0xFFFFFFFF.toInt(), halfWhiteTint[1])
        // Mid-blue (100, 150, 200) + 128/255 white -> (178, 203, 228)
        assertEquals(178, (halfWhiteTint[2] ushr 16) and 0xFF)
        assertEquals(203, (halfWhiteTint[2] ushr 8) and 0xFF)
        assertEquals(228, halfWhiteTint[2] and 0xFF)
    }

    @Test
    fun computePreTintedFrostedPixelsInto_matchesAllocatingVariantAndReusesOutput() {
        val src = intArrayOf(
            0xFF000000.toInt(),
            0xFFFFFFFF.toInt(),
            0xFF6496C8.toInt(),
        )
        val tint = 0x80FFFFFF.toInt()
        val expected = computePreTintedFrostedPixels(src, tint)

        val out = IntArray(4) { 0x7F7F7F7F }
        computePreTintedFrostedPixelsInto(
            srcPixels = src,
            pixelCount = 3,
            tintOverlayArgb = tint,
            outPixels = out,
        )
        assertArrayEquals(expected, out.copyOfRange(0, 3))
        assertEquals("Pixels past pixelCount must not be touched", 0x7F7F7F7F, out[3])
    }
}
