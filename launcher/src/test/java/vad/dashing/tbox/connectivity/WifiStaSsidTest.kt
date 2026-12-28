package vad.dashing.tbox.connectivity

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WifiStaSsidTest {
    @Test
    fun normalizeStripsQuotesAndRejectsPlaceholders() {
        assertEquals("HomeNet", WifiStaSsid.normalize("\"HomeNet\""))
        assertEquals("My Wifi", WifiStaSsid.normalize("  \" My Wifi \"  "))
        assertNull(WifiStaSsid.normalize(null))
        assertNull(WifiStaSsid.normalize(""))
        assertNull(WifiStaSsid.normalize("   "))
        assertNull(WifiStaSsid.normalize("\"<unknown ssid>\""))
        assertNull(WifiStaSsid.normalize("<UNKNOWN SSID>"))
        assertNull(WifiStaSsid.normalize("none"))
        assertNull(WifiStaSsid.normalize("NONE"))
    }

    @Test
    fun matchesIsCaseAndQuoteInsensitive() {
        assertTrue(WifiStaSsid.matches("\"HomeNet\"", "homenet"))
        assertFalse(WifiStaSsid.matches("\"HomeNet\"", "Office"))
        assertFalse(WifiStaSsid.matches("<unknown ssid>", "homenet"))
    }

    @Test
    fun findSavedNetworkIdIgnoresNegativeIds() {
        val networks = listOf(
            -1 to "\"HomeNet\"",
            3 to "\"Office\"",
            7 to "\"HomeNet\"",
        )
        assertEquals(7, WifiStaSsid.findSavedNetworkId(networks, "homenet"))
        assertEquals(3, WifiStaSsid.findSavedNetworkId(networks, "\"Office\""))
        assertNull(WifiStaSsid.findSavedNetworkId(networks, "Missing"))
        assertNull(WifiStaSsid.findSavedNetworkId(networks, "none"))
    }

    @Test
    fun uniqueSsidsNormalizesAndDeduplicatesCaseInsensitively() {
        val result = WifiStaSsid.uniqueSsids(
            listOf("\"Alpha\"", "alpha", "<unknown ssid>", null, "Beta", "\"beta\""),
        )
        assertEquals(listOf("Alpha", "Beta"), result)
    }

    @Test
    fun isAssociatedRequiresBothRadioAndSupplicantCompleted() {
        assertTrue(WifiStaSsid.isAssociated(radioEnabled = true, supplicantCompleted = true))
        assertFalse(WifiStaSsid.isAssociated(radioEnabled = true, supplicantCompleted = false))
        assertFalse(WifiStaSsid.isAssociated(radioEnabled = false, supplicantCompleted = true))
    }

    @Test
    fun clampSignalLevelAndTileIconLevel() {
        assertEquals(0, WifiStaSsid.clampSignalLevel(-2))
        assertEquals(3, WifiStaSsid.clampSignalLevel(3))
        assertEquals(4, WifiStaSsid.clampSignalLevel(9))

        assertNull(WifiStaSnapshot(radioEnabled = false, associated = true, ssid = "A", signalLevel = 3).tileIconLevel())
        assertNull(WifiStaSnapshot(radioEnabled = true, associated = false, ssid = null, signalLevel = 3).tileIconLevel())
        assertEquals(4, WifiStaSnapshot(radioEnabled = true, associated = true, ssid = "A", signalLevel = 7).tileIconLevel())
    }
}
