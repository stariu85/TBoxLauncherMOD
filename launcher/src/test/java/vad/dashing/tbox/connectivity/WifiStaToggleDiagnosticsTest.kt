package vad.dashing.tbox.connectivity

import org.junit.Assert.assertEquals
import org.junit.Test

class WifiStaToggleDiagnosticsTest {
    @Test
    fun classifyPrioritizesAirplaneThenSoftApThenApi29ThenGeneric() {
        assertEquals(
            WifiToggleFailureKind.AIRPLANE_MODE,
            WifiStaToggleDiagnostics.classify(airplane = true, softApEnabled = true, sdkInt = 31),
        )
        assertEquals(
            WifiToggleFailureKind.SOFT_AP_ENABLED,
            WifiStaToggleDiagnostics.classify(airplane = false, softApEnabled = true, sdkInt = 31),
        )
        assertEquals(
            WifiToggleFailureKind.API_29_FORBIDDEN,
            WifiStaToggleDiagnostics.classify(airplane = false, softApEnabled = false, sdkInt = 29),
        )
        assertEquals(
            WifiToggleFailureKind.GENERIC,
            WifiStaToggleDiagnostics.classify(airplane = false, softApEnabled = false, sdkInt = 28),
        )
    }
}
