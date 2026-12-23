package vad.dashing.tbox.ui.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer

class LauncherProgramWindowSnapshotStoreTest {

    @Test
    fun snapshotDimensions_preserveAspectRatioWithinMaxDim() {
        assertEquals(480 to 384, computeProgramWindowSnapshotDimensions(575, 460, maxDim = 480))
        assertEquals(320 to 240, computeProgramWindowSnapshotDimensions(320, 240, maxDim = 480))
        assertEquals(240 to 480, computeProgramWindowSnapshotDimensions(600, 1200, maxDim = 480))
        assertEquals(0 to 0, computeProgramWindowSnapshotDimensions(0, 460, maxDim = 480))
    }

    @Test
    fun rgbaBufferNonBlack_rejectsAllBlackAndSingleNoisePixel() {
        val black = ByteBuffer.allocate(16 * 4)
        assertFalse(isRgbaBufferNonBlack(black, pixelCount = 16))

        // Only 1 bright pixel is below minNonBlackPixels = 2.
        black.put(0, 0xFF.toByte())
        black.put(1, 0xFF.toByte())
        black.put(2, 0xFF.toByte())
        black.put(3, 0xFF.toByte())
        assertFalse(isRgbaBufferNonBlack(black, pixelCount = 16, minNonBlackPixels = 2))

        // Second dark-theme UI pixel (#181818 = 24 > threshold 10) qualifies as real frame.
        black.put(4, 24)
        black.put(5, 24)
        black.put(6, 24)
        black.put(7, 0xFF.toByte())
        assertTrue(isRgbaBufferNonBlack(black, pixelCount = 16, minNonBlackPixels = 2))
    }

    @Test
    fun rgbaBufferNonBlack_respectsSampleStep() {
        val buf = ByteBuffer.allocate(32 * 4)
        // Put non-black pixels at indices 0 and 16 so step=16 hits both.
        buf.put(0, 80)
        buf.put(16 * 4 + 2, 80)
        assertTrue(isRgbaBufferNonBlack(buf, pixelCount = 32, sampleStep = 16))

        // Put non-black pixels only at indices 1 and 2, skipped by step=16.
        val skipped = ByteBuffer.allocate(32 * 4)
        skipped.put(4, 80)
        skipped.put(8, 80)
        assertFalse(isRgbaBufferNonBlack(skipped, pixelCount = 32, sampleStep = 16))
        assertTrue(isRgbaBufferNonBlack(skipped, pixelCount = 32, sampleStep = 1))
    }

    @Test
    fun shouldRenderProgramWindowBackdropAndSnapshot_hidesOverdrawOnlyWhenLiveFrameVisible() {
        assertTrue(shouldRenderProgramWindowBackdropAndSnapshot(liveSessionPresent = false, hasLiveFirstFrame = false))
        assertTrue(shouldRenderProgramWindowBackdropAndSnapshot(liveSessionPresent = false, hasLiveFirstFrame = true))
        assertTrue(shouldRenderProgramWindowBackdropAndSnapshot(liveSessionPresent = true, hasLiveFirstFrame = false))
        assertFalse(shouldRenderProgramWindowBackdropAndSnapshot(liveSessionPresent = true, hasLiveFirstFrame = true))
    }
}
