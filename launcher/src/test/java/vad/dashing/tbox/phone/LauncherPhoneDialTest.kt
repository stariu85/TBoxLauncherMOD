package vad.dashing.tbox.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LauncherPhoneDialTest {

    @Test
    fun normalizeDialPhoneNumberCleansFormattingAndRejectsInvalidInput() {
        assertEquals("+79991234567", normalizeDialPhoneNumber(" +7 (999) 123-45-67 "))
        assertEquals("89991234567", normalizeDialPhoneNumber("8-999-123.45.67"))
        assertEquals("*100#", normalizeDialPhoneNumber(" * 100 # "))
        assertEquals("", normalizeDialPhoneNumber(""))
        assertEquals("", normalizeDialPhoneNumber("   "))
        assertEquals("", normalizeDialPhoneNumber("+---"))
        assertEquals("", normalizeDialPhoneNumber("+7999abc4567"))
        assertEquals("", normalizeDialPhoneNumber("8+79991234567"))
    }

    @Test
    fun resolveHfpClientConnectedCombinesAdapterProxyAndBroadcastSignals() {
        assertFalse(
            resolveHfpClientConnected(
                adapterProfileConnected = false,
                headsetClientConnectedDevices = 0,
                connectionBroadcastConnected = null,
            ),
        )
        assertFalse(
            resolveHfpClientConnected(
                adapterProfileConnected = false,
                headsetClientConnectedDevices = 0,
                connectionBroadcastConnected = false,
            ),
        )
        assertTrue(
            resolveHfpClientConnected(
                adapterProfileConnected = true,
                headsetClientConnectedDevices = 0,
                connectionBroadcastConnected = false,
            ),
        )
        assertTrue(
            resolveHfpClientConnected(
                adapterProfileConnected = false,
                headsetClientConnectedDevices = 1,
                connectionBroadcastConnected = false,
            ),
        )
        assertTrue(
            resolveHfpClientConnected(
                adapterProfileConnected = false,
                headsetClientConnectedDevices = 0,
                connectionBroadcastConnected = true,
            ),
        )
    }
}
