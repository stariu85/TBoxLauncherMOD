package vad.dashing.tbox.phone

import android.Manifest
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import vad.dashing.tbox.R

/**
 * Runtime phone permission request bridge for quick-dial taps originating from
 * `ComposeView(service)` windows (desktop/shade/widgets) that lack an `ActivityResultRegistry`.
 */
class PhoneDialCallActivity : ComponentActivity() {
    private var number = ""
    private var permissionOnly = false

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        if (permissionOnly) {
            finishPermissionOnly()
            return@registerForActivityResult
        }
        if (hasCallPhonePermission(this)) {
            placeCallAndFinish()
        } else {
            finishWithToast(getString(R.string.widget_phone_dial_no_permission))
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        permissionOnly = intent.getBooleanExtra(EXTRA_PERMISSION_ONLY, false)
        if (permissionOnly) {
            if (hasCallPhonePermission(this) && hasAnswerPhoneCallsPermission(this)) {
                finishWithToast(getString(R.string.permissions_call_phone_granted_toast))
                return
            }
            permissionLauncher.launch(PHONE_CALL_PERMISSIONS)
            return
        }
        number = normalizeDialPhoneNumber(intent.getStringExtra(EXTRA_NUMBER).orEmpty())
        if (number.isEmpty()) {
            finishWithToast(getString(R.string.widget_phone_dial_empty_number))
            return
        }
        if (savedInstanceState != null) {
            return
        }
        if (hasCallPhonePermission(this)) {
            placeCallAndFinish()
        } else {
            permissionLauncher.launch(PHONE_CALL_PERMISSIONS)
        }
    }

    private fun placeCallAndFinish() {
        when (val result = placeOutgoingCall(this, number)) {
            PlaceCallResult.Success -> finish()
            is PlaceCallResult.Failure -> finishWithToast(phoneDialFailureMessage(this, result))
        }
    }

    private fun finishPermissionOnly() {
        if (hasCallPhonePermission(this)) {
            finishWithToast(getString(R.string.permissions_call_phone_granted_toast))
        } else {
            finishWithToast(getString(R.string.widget_phone_dial_no_permission))
        }
    }

    private fun finishWithToast(message: String) {
        Toast.makeText(applicationContext, message, Toast.LENGTH_LONG).show()
        finish()
    }

    companion object {
        private const val EXTRA_NUMBER = "vad.dashing.tbox.phone.extra.NUMBER"
        private const val EXTRA_PERMISSION_ONLY = "vad.dashing.tbox.phone.extra.PERMISSION_ONLY"

        private val PHONE_CALL_PERMISSIONS = arrayOf(
            Manifest.permission.CALL_PHONE,
            Manifest.permission.ANSWER_PHONE_CALLS,
        )

        fun start(context: Context, number: String): Boolean =
            runCatching {
                context.startActivity(
                    Intent(context, PhoneDialCallActivity::class.java)
                        .putExtra(EXTRA_NUMBER, number)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
                true
            }.getOrDefault(false)

        fun startPermissionRequest(context: Context): Boolean =
            runCatching {
                context.startActivity(
                    Intent(context, PhoneDialCallActivity::class.java)
                        .putExtra(EXTRA_PERMISSION_ONLY, true)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
                true
            }.getOrDefault(false)
    }
}
