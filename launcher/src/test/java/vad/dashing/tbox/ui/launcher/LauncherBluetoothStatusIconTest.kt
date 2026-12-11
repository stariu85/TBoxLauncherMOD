package vad.dashing.tbox.ui.launcher

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import vad.dashing.tbox.mbcan.WirelessChargingCanSnapshot
import vad.dashing.tbox.mbcan.isWirelessChargingActive

class LauncherBluetoothStatusIconTest {

    @Test
    fun resolveBluetoothStatusState_mapsAdapterAndConnectionStates() {
        assertEquals(
            BluetoothStatusBarState.Disabled,
            resolveBluetoothStatusState(
                adapterEnabled = false,
                hasConnectedProfile = true,
                adapterConnectionStateConnected = true,
            ),
        )
        assertEquals(
            BluetoothStatusBarState.EnabledDisconnected,
            resolveBluetoothStatusState(
                adapterEnabled = true,
                hasConnectedProfile = false,
                adapterConnectionStateConnected = false,
            ),
        )
        assertEquals(
            BluetoothStatusBarState.Connected,
            resolveBluetoothStatusState(
                adapterEnabled = true,
                hasConnectedProfile = true,
                adapterConnectionStateConnected = false,
            ),
        )
        assertEquals(
            BluetoothStatusBarState.Connected,
            resolveBluetoothStatusState(
                adapterEnabled = true,
                hasConnectedProfile = false,
                adapterConnectionStateConnected = true,
            ),
        )
    }

    @Test
    fun resolveBluetoothStatusIconTint_hidesWhenDisabledAndMatchesThemeOtherwise() {
        assertNull(resolveBluetoothStatusIconTint(BluetoothStatusBarState.Disabled, darkTheme = false))
        assertNull(resolveBluetoothStatusIconTint(BluetoothStatusBarState.Disabled, darkTheme = true))

        assertEquals(
            Color(0xFF9CA3AF).toArgb(),
            resolveBluetoothStatusIconTint(BluetoothStatusBarState.EnabledDisconnected, darkTheme = false)?.toArgb(),
        )
        assertEquals(
            Color(0xFF6B7280).toArgb(),
            resolveBluetoothStatusIconTint(BluetoothStatusBarState.EnabledDisconnected, darkTheme = true)?.toArgb(),
        )

        assertEquals(
            LauncherColors.AccentBlue.toArgb(),
            resolveBluetoothStatusIconTint(BluetoothStatusBarState.Connected, darkTheme = false)?.toArgb(),
        )
        assertEquals(
            LauncherColors.AccentBlue.toArgb(),
            resolveBluetoothStatusIconTint(BluetoothStatusBarState.Connected, darkTheme = true)?.toArgb(),
        )
    }

    @Test
    fun isWirelessChargingActive_handlesIdleChargingCompleteAndForeignBody() {
        assertFalse(isWirelessChargingActive(null))
        assertFalse(isWirelessChargingActive(WirelessChargingCanSnapshot()))
        assertFalse(isWirelessChargingActive(WirelessChargingCanSnapshot(chargStatus = 2, electricity = 0f)))
        assertFalse(isWirelessChargingActive(WirelessChargingCanSnapshot(chargStatus = 1, foreignBodyWarning = 1)))

        assertTrue(isWirelessChargingActive(WirelessChargingCanSnapshot(chargStatus = 1)))
        assertTrue(isWirelessChargingActive(WirelessChargingCanSnapshot(chargStatus = 0, electricity = 1.2f)))
        assertTrue(isWirelessChargingActive(WirelessChargingCanSnapshot(chargStatus = 2, superFastCharge = 1)))
    }
}
