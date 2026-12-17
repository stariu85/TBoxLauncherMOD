package vad.dashing.tbox.update

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import vad.dashing.tbox.LauncherHomeActivity

class PackageReplacedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return

        val launchIntent = Intent(context, LauncherHomeActivity::class.java).apply {
            addFlags(packageReplacedLaunchFlags())
        }
        context.startActivity(launchIntent)
    }
}

/**
 * Do not use FLAG_ACTIVITY_CLEAR_TASK here: during package replacement the system may already
 * be starting HOME, and clearing the task creates a second HomeActivity instance while the old
 * one is still finishing. The old instance then clears shared holder flags in onStop/onDestroy.
 */
internal fun packageReplacedLaunchFlags(): Int =
    Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
