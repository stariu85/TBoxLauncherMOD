package vad.dashing.tbox.connectivity

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BluetoothRadioLogicTest {
    @Test
    fun macNormalizeAndMatches() {
        assertEquals("AA:BB:CC:DD:EE:FF", BluetoothDeviceAddress.normalize("aa-bb-cc-dd-ee-ff"))
        assertEquals("01:23:45:67:89:AB", BluetoothDeviceAddress.normalize(" 01:23:45:67:89:ab "))
        assertNull(BluetoothDeviceAddress.normalize(null))
        assertNull(BluetoothDeviceAddress.normalize("none"))
        assertNull(BluetoothDeviceAddress.normalize("AA:BB:CC"))
        assertTrue(BluetoothDeviceAddress.matches("aa:bb:cc:dd:ee:ff", "AA-BB-CC-DD-EE-FF"))
        assertFalse(BluetoothDeviceAddress.matches("aa:bb:cc:dd:ee:ff", "11:22:33:44:55:66"))
    }

    @Test
    fun deviceMatchParsesConnectedAddresses() {
        assertTrue(BluetoothDeviceMatch.stateMatches("none", "none"))
        assertTrue(BluetoothDeviceMatch.stateMatches("none", ""))
        assertFalse(BluetoothDeviceMatch.stateMatches("AA:BB:CC:DD:EE:FF", "none"))
        assertTrue(
            BluetoothDeviceMatch.stateMatches(
                "AA:BB:CC:DD:EE:FF,11:22:33:44:55:66",
                "11-22-33-44-55-66",
            ),
        )
        assertFalse(
            BluetoothDeviceMatch.stateMatches(
                "AA:BB:CC:DD:EE:FF",
                "11:22:33:44:55:66",
            ),
        )
    }

    @Test
    fun mergeConnectedReturnsEmptyWhenRadioOffAndDeduplicatesWhenOn() {
        val phone = BluetoothBondedDevice("AA:BB:CC:DD:EE:FF", "Phone")
        val phoneUnnamed = BluetoothBondedDevice("aa-bb-cc-dd-ee-ff", "")
        val car = BluetoothBondedDevice("11:22:33:44:55:66", "Headset")

        assertTrue(
            BluetoothRadioLogic.mergeConnected(
                radioEnabled = false,
                bondedConnected = listOf(phone),
                aclConnected = listOf(car),
                hfpConnected = true,
                hfpDevice = phone,
            ).isEmpty(),
        )

        val merged = BluetoothRadioLogic.mergeConnected(
            radioEnabled = true,
            bondedConnected = listOf(phone),
            aclConnected = listOf(phoneUnnamed, car),
            hfpConnected = true,
            hfpDevice = phone,
        )
        assertEquals(2, merged.size)
        assertEquals("AA:BB:CC:DD:EE:FF", merged[0].address)
        assertEquals("Phone", merged[0].name)
        assertEquals("11:22:33:44:55:66", merged[1].address)
    }

    @Test
    fun profileLinkHelpers() {
        assertTrue(BluetoothProfileLink.headsetConnected(BluetoothProfileLink.STATE_CONNECTED))
        assertFalse(BluetoothProfileLink.headsetConnected(BluetoothProfileLink.STATE_CONNECTING))
        assertTrue(
            BluetoothProfileLink.profilesDown(
                headsetState = BluetoothProfileLink.STATE_DISCONNECTED,
                a2dpState = BluetoothProfileLink.STATE_DISCONNECTED,
            ),
        )
        assertFalse(
            BluetoothProfileLink.profilesDown(
                headsetState = BluetoothProfileLink.STATE_DISCONNECTED,
                a2dpState = BluetoothProfileLink.STATE_CONNECTING,
            ),
        )
        assertFalse(
            BluetoothProfileLink.profilesDown(
                headsetState = BluetoothProfileLink.STATE_DISCONNECTING,
                a2dpState = BluetoothProfileLink.STATE_DISCONNECTED,
            ),
        )
    }

    @Test
    fun tileVisualStates() {
        assertEquals(
            BluetoothTileVisual.OFF,
            BluetoothRadioLogic.tileVisual(BluetoothRadioSnapshot(enabled = false, connected = emptyList())),
        )
        assertEquals(
            BluetoothTileVisual.ON,
            BluetoothRadioLogic.tileVisual(BluetoothRadioSnapshot(enabled = true, connected = emptyList())),
        )
        assertEquals(
            BluetoothTileVisual.CONNECTED,
            BluetoothRadioLogic.tileVisual(
                BluetoothRadioSnapshot(
                    enabled = true,
                    connected = listOf(BluetoothBondedDevice("AA:BB:CC:DD:EE:FF", "Phone")),
                ),
            ),
        )
        assertEquals(WifiTileVisual.OFF, WifiRadioLogic.tileVisual(radioEnabled = false, associated = false))
        assertEquals(WifiTileVisual.ON, WifiRadioLogic.tileVisual(radioEnabled = true, associated = false))
        assertEquals(WifiTileVisual.CONNECTED, WifiRadioLogic.tileVisual(radioEnabled = true, associated = true))
    }

    @Test
    fun bluetoothWaitSucceedsAndTimesOut() = runBlocking {
        var now = 0L
        var checks = 0
        val ok = BluetoothWait.until(
            timeoutMs = 1000L,
            pollMs = 200L,
            nowMs = { now },
            delayMs = { now += it },
            predicate = {
                checks++
                checks >= 3
            },
        )
        assertTrue(ok)
        assertEquals(3, checks)

        now = 0L
        val timedOut = BluetoothWait.until(
            timeoutMs = 500L,
            pollMs = 200L,
            nowMs = { now },
            delayMs = { now += it },
            predicate = { false },
        )
        assertFalse(timedOut)
    }
}
