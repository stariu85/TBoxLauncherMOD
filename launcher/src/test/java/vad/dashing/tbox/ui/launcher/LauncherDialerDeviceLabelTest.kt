package vad.dashing.tbox.ui.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import vad.dashing.tbox.connectivity.BluetoothBondedDevice

class LauncherDialerDeviceLabelTest {

    @Test
    fun prefersLiveBluetoothDeviceNameOverMacAndCache() {
        val label = resolveConnectedBluetoothDeviceLabel(
            connectedDevices = listOf(
                BluetoothBondedDevice("AA:BB:CC:DD:EE:01", "AA:BB:CC:DD:EE:01"),
                BluetoothBondedDevice("AA:BB:CC:DD:EE:02", "iPhone Artem"),
            ),
            headsetClientDeviceName = "Proxy Phone",
            cachedPhoneBookDeviceName = "Cached Phone",
        )

        assertEquals("iPhone Artem", label)
    }

    @Test
    fun fallsBackToHeadsetClientNameWhenControllerHasOnlyMac() {
        val label = resolveConnectedBluetoothDeviceLabel(
            connectedDevices = listOf(
                BluetoothBondedDevice("AA:BB:CC:DD:EE:01", "AA:BB:CC:DD:EE:01"),
            ),
            headsetClientDeviceName = "Pixel 9",
            cachedPhoneBookDeviceName = "Cached Phone",
        )

        assertEquals("Pixel 9", label)
    }

    @Test
    fun fallsBackToCachedNameThenMacAddress() {
        assertEquals(
            "Cached Phone",
            resolveConnectedBluetoothDeviceLabel(
                connectedDevices = listOf(
                    BluetoothBondedDevice("AA:BB:CC:DD:EE:01", "AA:BB:CC:DD:EE:01"),
                ),
                headsetClientDeviceName = null,
                cachedPhoneBookDeviceName = "Cached Phone",
            ),
        )
        assertEquals(
            "AA:BB:CC:DD:EE:01",
            resolveConnectedBluetoothDeviceLabel(
                connectedDevices = listOf(
                    BluetoothBondedDevice("AA:BB:CC:DD:EE:01", "AA:BB:CC:DD:EE:01"),
                ),
                headsetClientDeviceName = null,
                cachedPhoneBookDeviceName = null,
            ),
        )
        assertNull(
            resolveConnectedBluetoothDeviceLabel(
                connectedDevices = emptyList(),
                headsetClientDeviceName = " ",
                cachedPhoneBookDeviceName = "",
            ),
        )
    }
}
