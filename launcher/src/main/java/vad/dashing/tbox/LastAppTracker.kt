package vad.dashing.tbox

import android.app.Activity
import android.app.Application
import vad.dashing.tbox.ui.launcher.LaunchedTarget
import vad.dashing.tbox.ui.launcher.LauncherHistoryTracker

/**
 * Records the last third-party app launched from TBox launcher surfaces.
 */
object LastAppTracker {
    private const val LAUNCH_COUNT_PREFS = "tbox_launcher_app_launch_counts"
    private const val LAUNCH_COUNT_PREFIX = "count_"

    private val ignoredPackages = setOf(
        "vad.dashing.tbox",
        "com.wt.launcher3",
        "com.android.launcher3",
        "com.android.launcherWT",
        "ca.dstudio.atvlauncher",
        "com.android.systemui",
    )

    fun register(application: Application) {
        application.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityCreated(activity: Activity, savedInstanceState: android.os.Bundle?) {}
            override fun onActivitySaveInstanceState(activity: Activity, outState: android.os.Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {}
            override fun onActivityStarted(activity: Activity) {}
            override fun onActivityStopped(activity: Activity) {}
            override fun onActivityPaused(activity: Activity) {}
            override fun onActivityResumed(activity: Activity) {
                val pkg = activity.packageName
                if (pkg in ignoredPackages) return
                val label = runCatching {
                    activity.packageManager.getApplicationLabel(
                        activity.applicationInfo
                    ).toString()
                }.getOrElse { pkg }
                LauncherStateStore.saveLastLaunchedApp(activity, pkg, label)
                LauncherHistoryTracker.recordLaunch(
                    activity,
                    LaunchedTarget.SingleApp(pkg)
                )
            }
        })
    }

    fun recordLaunch(context: android.content.Context, packageName: String) {
        if (packageName.isBlank() || packageName in ignoredPackages) return
        recordLaunchCount(context, packageName)
        val label = runCatching {
            val pm = context.packageManager
            val info = pm.getApplicationInfo(packageName, 0)
            pm.getApplicationLabel(info).toString()
        }.getOrElse { packageName }
        LauncherStateStore.saveLastLaunchedApp(context, packageName, label)
        LauncherHistoryTracker.recordLaunch(
            context,
            LaunchedTarget.SingleApp(packageName)
        )
    }

    fun launchCounts(context: android.content.Context): Map<String, Int> {
        return context.getSharedPreferences(LAUNCH_COUNT_PREFS, android.content.Context.MODE_PRIVATE)
            .all
            .mapNotNull { (key, value) ->
                if (key.startsWith(LAUNCH_COUNT_PREFIX) && value is Int) {
                    key.removePrefix(LAUNCH_COUNT_PREFIX) to value
                } else {
                    null
                }
            }
            .toMap()
    }

    private fun recordLaunchCount(context: android.content.Context, packageName: String) {
        synchronized(this) {
            val prefs = context.getSharedPreferences(
                LAUNCH_COUNT_PREFS,
                android.content.Context.MODE_PRIVATE,
            )
            val key = LAUNCH_COUNT_PREFIX + packageName
            val current = prefs.getInt(key, 0)
            val next = if (current == Int.MAX_VALUE) Int.MAX_VALUE else current + 1
            prefs.edit().putInt(key, next).apply()
        }
    }
}
