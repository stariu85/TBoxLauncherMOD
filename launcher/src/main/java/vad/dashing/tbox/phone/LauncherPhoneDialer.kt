package vad.dashing.tbox.phone

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.core.content.ContextCompat
import vad.dashing.tbox.R

/** BluetoothProfile.HEADSET_CLIENT — system API constant (not in public SDK stubs). */
internal const val BLUETOOTH_PROFILE_HEADSET_CLIENT = 16

/**
 * Minimal cleanup for a dial string: trim; drop spaces / dashes / dots / parentheses;
 * keep ASCII digits, a leading `+`, and `*` / `#`. Empty, no digits, or any other character
 * (letters, a `+` in the middle) -> invalid, so a typo never dials a different number.
 */
fun normalizeDialPhoneNumber(raw: String): String {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return ""
    val out = StringBuilder(trimmed.length)
    var sawDigit = false
    for (c in trimmed) {
        when {
            c in '0'..'9' -> {
                out.append(c)
                sawDigit = true
            }
            c == '+' && out.isEmpty() -> out.append(c)
            c == '*' || c == '#' -> out.append(c)
            c == ' ' || c == '-' || c == '.' || c == '(' || c == ')' || c == '\u00A0' -> Unit
            else -> return ""
        }
    }
    return if (sawDigit) out.toString() else ""
}

fun hasCallPhonePermission(context: Context): Boolean =
    ContextCompat.checkSelfPermission(context, Manifest.permission.CALL_PHONE) ==
        PackageManager.PERMISSION_GRANTED

fun hasAnswerPhoneCallsPermission(context: Context): Boolean =
    ContextCompat.checkSelfPermission(context, Manifest.permission.ANSWER_PHONE_CALLS) ==
        PackageManager.PERMISSION_GRANTED

/** True when we should request runtime BT connect permission before probing HFP (API 31+). */
fun needsBluetoothConnectPermission(): Boolean = Build.VERSION.SDK_INT >= 31

fun hasBluetoothConnectPermission(context: Context): Boolean {
    if (!needsBluetoothConnectPermission()) return true
    return ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) ==
        PackageManager.PERMISSION_GRANTED
}

/**
 * Whether HFP Client (car role, profile [BLUETOOTH_PROFILE_HEADSET_CLIENT]) looks connected
 * enough for `ACTION_CALL` -> Telecom -> `HfpClientConnectionService`.
 */
fun isHfpClientConnected(): Boolean =
    resolveHfpClientConnected(
        adapterProfileConnected = readAdapterHfpProfileConnected(),
        headsetClientConnectedDevices = PhoneCallStateRepository.connectedHeadsetClientDeviceCount(),
        connectionBroadcastConnected = PhoneCallStateRepository.lastHeadsetClientConnectionBroadcast(),
    )

internal fun resolveHfpClientConnected(
    adapterProfileConnected: Boolean,
    headsetClientConnectedDevices: Int,
    connectionBroadcastConnected: Boolean?,
): Boolean {
    if (adapterProfileConnected) return true
    if (headsetClientConnectedDevices > 0) return true
    if (connectionBroadcastConnected == true) return true
    return false
}

/** Adapter-only HEADSET_CLIENT profile state (may be stale on OEM Bluetooth). */
internal fun readAdapterHfpProfileConnected(): Boolean {
    @Suppress("DEPRECATION")
    val adapter = runCatching { BluetoothAdapter.getDefaultAdapter() }.getOrNull() ?: return false
    return try {
        adapter.isEnabled &&
            adapter.getProfileConnectionState(BLUETOOTH_PROFILE_HEADSET_CLIENT) ==
            BluetoothAdapter.STATE_CONNECTED
    } catch (_: SecurityException) {
        false
    } catch (_: RuntimeException) {
        false
    }
}

sealed class PlaceCallResult {
    data object Success : PlaceCallResult()
    data class Failure(val reason: PlaceCallFailureReason, val detail: String? = null) : PlaceCallResult()
}

enum class PlaceCallFailureReason {
    EMPTY_NUMBER,
    NO_CALL_PHONE_PERMISSION,
    NO_HFP,
    ACTIVITY_NOT_FOUND,
    START_FAILED,
}

/**
 * Fire-and-forget outgoing call: `ACTION_CALL` + `tel:` via Telecom -> HfpClientConnectionService.
 * Does not wait for ACTIVE. Caller must hold [Manifest.permission.CALL_PHONE].
 */
fun placeOutgoingCall(context: Context, rawNumber: String): PlaceCallResult {
    val number = normalizeDialPhoneNumber(rawNumber)
    if (number.isEmpty()) {
        return PlaceCallResult.Failure(PlaceCallFailureReason.EMPTY_NUMBER)
    }
    if (!hasCallPhonePermission(context)) {
        return PlaceCallResult.Failure(PlaceCallFailureReason.NO_CALL_PHONE_PERMISSION)
    }
    if (!isHfpClientConnected()) {
        return PlaceCallResult.Failure(PlaceCallFailureReason.NO_HFP)
    }
    val uri = Uri.fromParts("tel", number, null)
    val intent = Intent(Intent.ACTION_CALL, uri).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    val resolve = context.packageManager.resolveActivity(intent, 0)
    if (resolve == null) {
        return if (WtBluetoothPhoneBookClient.dialCall(context, number)) {
            PlaceCallResult.Success
        } else {
            PlaceCallResult.Failure(PlaceCallFailureReason.ACTIVITY_NOT_FOUND)
        }
    }
    return runCatching {
        context.startActivity(intent)
        PlaceCallResult.Success
    }.getOrElse { error ->
        if (WtBluetoothPhoneBookClient.dialCall(context, number)) {
            PlaceCallResult.Success
        } else {
            PlaceCallResult.Failure(
                PlaceCallFailureReason.START_FAILED,
                error.message?.takeIf { it.isNotBlank() },
            )
        }
    }
}

fun phoneDialFailureMessage(context: Context, failure: PlaceCallResult.Failure): String =
    when (failure.reason) {
        PlaceCallFailureReason.EMPTY_NUMBER ->
            context.getString(R.string.widget_phone_dial_empty_number)
        PlaceCallFailureReason.NO_CALL_PHONE_PERMISSION ->
            context.getString(R.string.widget_phone_dial_no_permission)
        PlaceCallFailureReason.NO_HFP ->
            context.getString(R.string.widget_phone_dial_no_hfp)
        PlaceCallFailureReason.ACTIVITY_NOT_FOUND ->
            context.getString(R.string.widget_phone_dial_no_handler)
        PlaceCallFailureReason.START_FAILED ->
            failure.detail?.takeIf { it.isNotBlank() }
                ?: context.getString(R.string.widget_phone_dial_start_failed)
    }

/**
 * Places an immediate HFP outgoing call, or launches [PhoneDialCallActivity] when runtime
 * `CALL_PHONE` permission must be requested first.
 */
fun dialPhoneNumberOrRequestPermission(context: Context, rawNumber: String) {
    val number = normalizeDialPhoneNumber(rawNumber)
    if (number.isEmpty()) {
        Toast.makeText(
            context.applicationContext,
            context.getString(R.string.widget_phone_dial_empty_number),
            Toast.LENGTH_LONG,
        ).show()
        return
    }
    if (!hasCallPhonePermission(context)) {
        if (!PhoneDialCallActivity.start(context, number)) {
            Toast.makeText(
                context.applicationContext,
                context.getString(R.string.widget_phone_dial_no_permission),
                Toast.LENGTH_LONG,
            ).show()
        }
        return
    }
    when (val result = placeOutgoingCall(context, number)) {
        PlaceCallResult.Success -> Unit
        is PlaceCallResult.Failure -> {
            Toast.makeText(
                context.applicationContext,
                phoneDialFailureMessage(context, result),
                Toast.LENGTH_LONG,
            ).show()
        }
    }
}
