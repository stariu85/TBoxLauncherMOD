package vad.dashing.tbox.connectivity

import android.content.Context
import vad.dashing.tbox.R

internal enum class WifiToggleFailureKind {
    AIRPLANE_MODE,
    SOFT_AP_ENABLED,
    API_29_FORBIDDEN,
    GENERIC,
}

/**
 * Pure diagnostics for Wi-Fi toggle failures (ported from volgunov-ad/TBox).
 */
internal object WifiStaToggleDiagnostics {
    fun classify(
        airplane: Boolean,
        softApEnabled: Boolean,
        sdkInt: Int,
        api29: Int = 29,
    ): WifiToggleFailureKind = when {
        airplane -> WifiToggleFailureKind.AIRPLANE_MODE
        softApEnabled -> WifiToggleFailureKind.SOFT_AP_ENABLED
        sdkInt >= api29 -> WifiToggleFailureKind.API_29_FORBIDDEN
        else -> WifiToggleFailureKind.GENERIC
    }

    fun failureMessage(
        context: Context,
        airplane: Boolean,
        softApEnabled: Boolean,
        sdkInt: Int,
        api29: Int = 29,
    ): String = when (classify(airplane, softApEnabled, sdkInt, api29)) {
        WifiToggleFailureKind.AIRPLANE_MODE ->
            context.getString(R.string.connectivity_wifi_err_airplane)
        WifiToggleFailureKind.SOFT_AP_ENABLED ->
            context.getString(R.string.connectivity_wifi_err_softap)
        WifiToggleFailureKind.API_29_FORBIDDEN ->
            context.getString(R.string.connectivity_wifi_err_api29, sdkInt)
        WifiToggleFailureKind.GENERIC ->
            context.getString(R.string.connectivity_wifi_err_toggle_failed)
    }
}
