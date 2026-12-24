package vad.dashing.tbox.assistant

import android.Manifest
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import vad.dashing.tbox.R

/**
 * Runtime RECORD_AUDIO permission request bridge for assistant taps originating from
 * system overlay windows (`ComposeView(service)` / settings overlay) that lack an
 * `ActivityResultRegistry`.
 */
class AssistantPermissionActivity : ComponentActivity() {
    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        val messageRes = if (granted) {
            R.string.assistant_permission_mic_granted_toast
        } else {
            R.string.assistant_permission_mic_denied_toast
        }
        Toast.makeText(applicationContext, getString(messageRes), Toast.LENGTH_LONG).show()
        finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) return
        if (AssistantOrchestrator.hasRecordAudioPermission(this)) {
            Toast.makeText(
                applicationContext,
                getString(R.string.assistant_permission_mic_granted_toast),
                Toast.LENGTH_SHORT,
            ).show()
            finish()
            return
        }
        permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
    }

    companion object {
        fun start(context: Context): Boolean =
            runCatching {
                context.startActivity(
                    Intent(context, AssistantPermissionActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
                true
            }.getOrDefault(false)
    }
}
