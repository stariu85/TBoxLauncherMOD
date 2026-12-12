package vad.dashing.tbox.ui.launcher

import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings

/**
 * Observes system day/night theme settings changes via ContentObserver and updates
 * [LauncherThemeState] when followSystem (autoThemeSystemEnabled) is true.
 */
object ThemeObserver {
    private var registered = false
    private var appContext: Context? = null

    private val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {
            val context = appContext ?: return
            if (LauncherThemeState.autoThemeSystemEnabled) {
                val isDark = HeadUnitDayNightRepository.isSystemDark(context)
                if (isDark != null) {
                    LauncherThemeState.setDarkThemeFromSystem(context, isDark)
                }
            }
        }
    }

    fun start(context: Context) {
        if (registered) return
        val app = context.applicationContext
        appContext = app
        val resolver = app.contentResolver

        val uris = listOf(
            Settings.System.getUriFor(HeadUnitDayNightMapping.DAY_NIGHT_STATUS_KEY),
            Settings.Global.getUriFor(HeadUnitDayNightMapping.MB_NIGHT_MODE_AUTO_KEY),
            Settings.Global.getUriFor(HeadUnitDayNightMapping.ADAYO_AUTO_SKIN_KEY),
            Settings.Global.getUriFor(HeadUnitDayNightMapping.ADAYO_SKIN_KEY),
        )
        var registeredCount = 0
        uris.forEach { uri ->
            runCatching {
                resolver.registerContentObserver(uri, false, observer)
            }.onSuccess { registeredCount++ }
        }
        registered = registeredCount > 0
        if (!registered) {
            appContext = null
        }

        if (LauncherThemeState.autoThemeSystemEnabled) {
            syncFromSystem(app)
        }
    }

    fun stop() {
        if (!registered) return
        val app = appContext ?: return
        runCatching {
            app.contentResolver.unregisterContentObserver(observer)
        }
        registered = false
        appContext = null
    }

    fun syncFromSystem(context: Context) {
        val isDark = HeadUnitDayNightRepository.isSystemDark(context)
        if (isDark != null) {
            LauncherThemeState.setDarkThemeFromSystem(context, isDark)
        }
    }
}
