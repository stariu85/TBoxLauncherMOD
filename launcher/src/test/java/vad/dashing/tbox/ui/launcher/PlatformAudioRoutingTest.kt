package vad.dashing.tbox.ui.launcher

import android.media.AudioManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regression guards for the stock head-unit mixer mapping shared with TBox:
 * A9 uses AudioManager streams (including the hidden vendor STREAM_NAVIGATION),
 * A10 uses SettingsSvc streams.
 */
class PlatformAudioRoutingTest {
    @Test
    fun channelMapping_matchesStockHeadUnit() {
        assertEquals(0, PlatformVolumeChannel.Media.minVal)
        assertEquals(31, PlatformVolumeChannel.Media.maxVal)
        assertEquals(1, PlatformVolumeChannel.Media.a9Usage)
        assertEquals(3, PlatformVolumeChannel.Media.a10StreamType)
        assertEquals(AudioManager.STREAM_MUSIC, PlatformVolumeChannel.Media.a9FallbackStream)

        assertEquals(1, PlatformVolumeChannel.Phone.minVal)
        assertEquals(31, PlatformVolumeChannel.Phone.maxVal)
        assertEquals(2, PlatformVolumeChannel.Phone.a9Usage)
        assertEquals(6, PlatformVolumeChannel.Phone.a10StreamType)
        assertEquals(AudioManager.STREAM_VOICE_CALL, PlatformVolumeChannel.Phone.a9FallbackStream)

        assertEquals(0, PlatformVolumeChannel.Navi.minVal)
        assertEquals(10, PlatformVolumeChannel.Navi.maxVal)
        assertEquals(12, PlatformVolumeChannel.Navi.a9Usage)
        assertEquals(7, PlatformVolumeChannel.Navi.a10StreamType)
        // Hidden vendor stream STREAM_NAVIGATION is 10 on Android 9 head units.
        // 7 is STREAM_SYSTEM_ENFORCED and never touches the navigator channel.
        assertEquals(10, PlatformVolumeChannel.Navi.a9FallbackStream)

        assertEquals(2, PlatformVolumeChannel.Voice.minVal)
        assertEquals(10, PlatformVolumeChannel.Voice.maxVal)
        assertEquals(16, PlatformVolumeChannel.Voice.a9Usage)
        assertEquals(9, PlatformVolumeChannel.Voice.a10StreamType)
        assertEquals(9, PlatformVolumeChannel.Voice.a9FallbackStream)
    }

    @Test
    fun invalidVolumeGroupId_isRejected() {
        assertFalse(isUsableVolumeGroupId(null))
        assertFalse(isUsableVolumeGroupId(-1))
        assertTrue(isUsableVolumeGroupId(0))
        assertTrue(isUsableVolumeGroupId(2))
    }

    @Test
    fun uiVolume_mapsToStreamWithoutDeadSteps() {
        val navi = PlatformVolumeChannel.Navi
        assertEquals(0, mapUiVolumeToStream(navi, 0, 7))
        assertEquals(1, mapUiVolumeToStream(navi, 1, 7))
        assertEquals(4, mapUiVolumeToStream(navi, 5, 7))
        assertEquals(7, mapUiVolumeToStream(navi, 10, 7))
        assertEquals(5, mapUiVolumeToStream(navi, 5, 10))

        val media = PlatformVolumeChannel.Media
        assertEquals(15, mapUiVolumeToStream(media, 31, 15))
        assertEquals(8, mapUiVolumeToStream(media, 16, 15))
    }

    @Test
    fun streamVolume_mapsBackToUiAndClampsToChannelRange() {
        val navi = PlatformVolumeChannel.Navi
        assertEquals(0, mapStreamVolumeToUi(navi, 0, 7))
        assertEquals(4, mapStreamVolumeToUi(navi, 3, 7))
        assertEquals(10, mapStreamVolumeToUi(navi, 7, 7))
        assertEquals(10, mapStreamVolumeToUi(navi, 12, 7))

        val voice = PlatformVolumeChannel.Voice
        assertEquals(2, mapStreamVolumeToUi(voice, 1, 10))
        assertEquals(10, mapStreamVolumeToUi(voice, 10, 10))
    }
}
