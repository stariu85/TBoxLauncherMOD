package vad.dashing.tbox.ui.launcher

import android.app.ActivityManager
import android.app.UiModeManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import vad.dashing.tbox.SettingsManager
import vad.dashing.tbox.TboxRepository

private val YANDEX_NAVIGATION_PACKAGES = setOf(
    "ru.yandex.yandexnavi",
    "ru.yandex.yandexmaps",
    "ru.yandex.mobile.navigator",
    "ru.yandex.yandexnavi.sandbox"
)

private fun isYandexPackage(pkg: String): Boolean {
    return pkg in YANDEX_NAVIGATION_PACKAGES ||
            pkg.startsWith("ru.yandex.yandexnavi") ||
            pkg.startsWith("ru.yandex.yandexmaps")
}

internal fun refocusYandexAppIfActive(context: Context) {
    val appCtx = context.applicationContext
    Handler(Looper.getMainLooper()).postDelayed({
        runCatching {
            // Only refocus if a Yandex navigation app is ACTUALLY currently active on screen
            val activePkg = LauncherActiveAppTracker.activeAppPackage()
            if (activePkg.isNullOrBlank() || !isYandexPackage(activePkg)) {
                return@runCatching
            }

            val am = appCtx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val taskId = LauncherActiveAppTracker.activeTaskId()?.takeIf { it > 0 }
                ?: findTaskIdForPackage(am, activePkg)

            if (taskId != null && taskId > 0) {
                Log.w("LauncherThemeState", "Refocusing active Yandex task=$taskId pkg=$activePkg on theme change")
                moveTaskToFrontId(appCtx, taskId)
                LauncherAmStackShell.focusTask(taskId)
            }
        }.onFailure {
            Log.w("LauncherThemeState", "Failed to refocus Yandex on theme change", it)
        }
    }, 400L)
}

internal fun shouldSynchronizeSolarSystemTheme(
    systemDark: Boolean?,
    targetDark: Boolean,
    forceSystemWrite: Boolean,
): Boolean {
    return forceSystemWrite || systemDark != targetDark
}

/**
 * Runtime light/dark theme for the launcher UI. Persisted in prefs;
 * Compose recomposition is driven by the observable [darkTheme] flag read via
 * [LauncherColors] getters.
 */
object LauncherThemeState {
    private const val PREFS = "tbox_launcher_theme"
    private const val KEY_DARK = "dark_theme"
    private const val KEY_AUTO_SYSTEM = "auto_theme_system_enabled"
    private const val KEY_AUTO_SOLAR = "auto_theme_solar_enabled"
    private const val KEY_THEME_BUTTON_VISIBLE = "theme_button_visible"
    private const val KEY_WINTER_THEME = "winter_theme_enabled"
    private const val KEY_WINTER_TEMP_ZERO = "winter_theme_temp_zero_enabled"
    private const val KEY_RAIN_THEME = "rain_theme_enabled"
    private const val KEY_WEATHER_PARTICLE_COLOR = "weather_particle_color_position"
    private const val KEY_AUTO_WEATHER = "auto_weather_rain_snow_enabled"

    var darkTheme by mutableStateOf(true)
        private set

    var contentSaturationLight by mutableIntStateOf(CONTENT_SATURATION_DEFAULT)
        private set

    var contentSaturationDark by mutableIntStateOf(CONTENT_SATURATION_DEFAULT)
        private set

    val contentSaturationPercent: Int
        get() = if (darkTheme) contentSaturationDark else contentSaturationLight

    var autoThemeSystemEnabled by mutableStateOf(false)
        private set

    var autoThemeSolarEnabled by mutableStateOf(false)
        private set

    var themeButtonVisible by mutableStateOf(false)
        private set

    var winterThemeEnabled by mutableStateOf(false)
        private set

    var winterThemeTempBelowZeroEnabled by mutableStateOf(true)
        private set

    var rainThemeEnabled by mutableStateOf(false)
        private set

    var weatherParticleColorPosition by mutableIntStateOf(WEATHER_PARTICLE_COLOR_DEFAULT)
        private set

    var autoWeatherEnabled by mutableStateOf(true)
        private set

    private var initialized = false
    private val persistenceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var themeRevision = 0L

    private fun themeValue(dark: Boolean): Int =
        if (dark) HeadUnitDayNightMapping.THEME_DARK else HeadUnitDayNightMapping.THEME_LIGHT

    private fun publishCurrentTheme(dark: Boolean) {
        TboxRepository.updateCurrentTheme(themeValue(dark))
    }

    private fun cacheDarkTheme(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_DARK, enabled).apply()
        publishCurrentTheme(enabled)
    }

    private fun persistDarkTheme(context: Context, enabled: Boolean) {
        themeRevision++
        val appContext = context.applicationContext
        cacheDarkTheme(appContext, enabled)
        persistenceScope.launch {
            runCatching {
                SettingsManager(appContext).saveCurrentTheme(themeValue(enabled))
            }.onFailure {
                Log.w("LauncherThemeState", "Failed to persist current theme", it)
            }
        }
    }

    private fun restorePersistedDarkTheme(context: Context, legacyDark: Boolean) {
        val appContext = context.applicationContext
        val requestRevision = themeRevision
        persistenceScope.launch {
            val storedTheme = runCatching {
                SettingsManager(appContext).readCurrentTheme()
            }.getOrElse {
                Log.w("LauncherThemeState", "Failed to read persisted current theme", it)
                return@launch
            }
            withContext(Dispatchers.Main) {
                if (requestRevision != themeRevision || autoThemeSystemEnabled || autoThemeSolarEnabled) {
                    return@withContext
                }
                val restoredDark = when (storedTheme) {
                    HeadUnitDayNightMapping.THEME_LIGHT -> false
                    HeadUnitDayNightMapping.THEME_DARK -> true
                    else -> legacyDark
                }
                val changed = darkTheme != restoredDark
                darkTheme = restoredDark
                if (storedTheme == null) {
                    persistDarkTheme(appContext, restoredDark)
                } else {
                    cacheDarkTheme(appContext, restoredDark)
                }
                if (changed) {
                    LauncherHomeSnapshotHolder.onThemeChanged(restoredDark)
                }
            }
        }
    }

    fun init(context: Context) {
        if (initialized) return
        initialized = true
        val appContext = context.applicationContext
        val prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        darkTheme = prefs.getBoolean(KEY_DARK, true)
        publishCurrentTheme(darkTheme)
        autoThemeSystemEnabled = prefs.getBoolean(KEY_AUTO_SYSTEM, false)
        autoThemeSolarEnabled = prefs.getBoolean(KEY_AUTO_SOLAR, false)
        themeButtonVisible = prefs.getBoolean(KEY_THEME_BUTTON_VISIBLE, false)
        winterThemeEnabled = prefs.getBoolean(KEY_WINTER_THEME, false)
        winterThemeTempBelowZeroEnabled = prefs.getBoolean(KEY_WINTER_TEMP_ZERO, true)
        rainThemeEnabled = prefs.getBoolean(KEY_RAIN_THEME, false)
        weatherParticleColorPosition = prefs.getInt(
            KEY_WEATHER_PARTICLE_COLOR,
            WEATHER_PARTICLE_COLOR_DEFAULT,
        ).coerceIn(WEATHER_PARTICLE_COLOR_MIN, WEATHER_PARTICLE_COLOR_MAX)
        autoWeatherEnabled = prefs.getBoolean(KEY_AUTO_WEATHER, true)
        refreshContentSaturation(appContext)

        LauncherAutoWeatherManager.start()

        if (autoThemeSystemEnabled && autoThemeSolarEnabled) {
            autoThemeSolarEnabled = false
        }

        ThemeObserver.start(appContext)

        if (autoThemeSystemEnabled) {
            val systemDark = HeadUnitDayNightRepository.isSystemDark(appContext)
            if (systemDark != null) {
                darkTheme = systemDark
                persistDarkTheme(appContext, systemDark)
                HeadUnitDayNightRepository.setAndroidNightMode(
                    appContext,
                    if (systemDark) UiModeManager.MODE_NIGHT_YES else UiModeManager.MODE_NIGHT_NO,
                )
            }
        } else if (autoThemeSolarEnabled) {
            val coords = resolveBestGpsCoordinates(appContext)
            if (coords != null) {
                val (lat, lon) = coords
                val isDaytime = SolarTwilightCalculator.isDaytime(latitude = lat, longitude = lon)
                val targetDark = !isDaytime
                darkTheme = targetDark
                persistDarkTheme(appContext, targetDark)
            }
        } else {
            restorePersistedDarkTheme(appContext, darkTheme)
        }
    }

    /**
     * Synchronizes current launcher theme state to the head unit system.
     * Called during Stage 2 Warmup and after CAN becomes available.
     * A forced solar synchronization rewrites every system theme setting even
     * when a stale or partial startup write makes the state look synchronized.
     */
    fun syncThemeToSystem(context: Context, forceSystemWrite: Boolean = false) {
        if (autoThemeSystemEnabled) {
            ThemeObserver.syncFromSystem(context)
        } else if (autoThemeSolarEnabled) {
            val coords = resolveBestGpsCoordinates(context)
            if (coords != null) {
                val (lat, lon) = coords
                val isDaytime = SolarTwilightCalculator.isDaytime(latitude = lat, longitude = lon)
                val targetDark = !isDaytime
                if (darkTheme != targetDark) {
                    darkTheme = targetDark
                    persistDarkTheme(context, targetDark)
                    LauncherHomeSnapshotHolder.onThemeChanged(targetDark)
                }
                val systemDark = HeadUnitDayNightRepository.isSystemDark(context)
                if (shouldSynchronizeSolarSystemTheme(systemDark, targetDark, forceSystemWrite)) {
                    HeadUnitDayNightRepository.setSystemDark(context, targetDark)
                }
            }
        } else {
            val systemDark = HeadUnitDayNightRepository.isSystemDark(context)
            if (systemDark != darkTheme) {
                HeadUnitDayNightRepository.setSystemDark(context, darkTheme)
            }
        }
    }

    /**
     * Updates darkTheme from launcher UI or manual user toggle.
     * Also updates head unit system theme.
     */
    fun refreshContentSaturation(context: Context) {
        contentSaturationLight = LauncherAppConfigStore.contentSaturationLight(context)
        contentSaturationDark = LauncherAppConfigStore.contentSaturationDark(context)
    }

    internal fun setContentSaturationLight(percent: Int) {
        contentSaturationLight = normalizeContentSaturation(percent)
    }

    internal fun setContentSaturationDark(percent: Int) {
        contentSaturationDark = normalizeContentSaturation(percent)
    }

    fun setDarkTheme(context: Context, enabled: Boolean) {
        if (darkTheme == enabled) return
        darkTheme = enabled
        persistDarkTheme(context, enabled)
        if (!HeadUnitDayNightRepository.setSystemDark(context, enabled)) {
            Log.w("LauncherThemeState", "Failed to apply dark=$enabled to the head unit")
        }
        LauncherHomeSnapshotHolder.onThemeChanged(enabled)
        refocusYandexAppIfActive(context)
    }

    /**
     * Internal update from [ThemeObserver] when system theme changes.
     * Updates [darkTheme] without re-writing back to system settings.
     */
    fun setDarkThemeFromSystem(context: Context, enabled: Boolean) {
        if (darkTheme == enabled) return
        darkTheme = enabled
        persistDarkTheme(context, enabled)
        HeadUnitDayNightRepository.setAndroidNightMode(
            context,
            if (enabled) UiModeManager.MODE_NIGHT_YES else UiModeManager.MODE_NIGHT_NO,
        )
        LauncherHomeSnapshotHolder.onThemeChanged(enabled)
        refocusYandexAppIfActive(context)
    }

    fun setThemeButtonVisible(context: Context, visible: Boolean) {
        if (themeButtonVisible == visible) return
        themeButtonVisible = visible
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_THEME_BUTTON_VISIBLE, visible).apply()
    }

    fun setAutoThemeSystemEnabled(context: Context, enabled: Boolean) {
        if (autoThemeSystemEnabled == enabled) return
        autoThemeSystemEnabled = enabled
        if (enabled && autoThemeSolarEnabled) {
            autoThemeSolarEnabled = false
        }
        if (enabled) {
            if (!HeadUnitDayNightRepository.setSystemAuto(context)) {
                Log.w("LauncherThemeState", "Failed to enable head unit auto theme")
            }
            ThemeObserver.syncFromSystem(context)
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_AUTO_SYSTEM, autoThemeSystemEnabled)
            .putBoolean(KEY_AUTO_SOLAR, autoThemeSolarEnabled)
            .apply()
    }

    fun setAutoThemeSolarEnabled(context: Context, enabled: Boolean) {
        if (autoThemeSolarEnabled == enabled) return
        autoThemeSolarEnabled = enabled
        if (enabled && autoThemeSystemEnabled) {
            autoThemeSystemEnabled = false
        }
        if (enabled) {
            val coords = resolveBestGpsCoordinates(context)
            if (coords != null) {
                val (lat, lon) = coords
                val isDaytime = SolarTwilightCalculator.isDaytime(latitude = lat, longitude = lon)
                setDarkTheme(context, !isDaytime)
            }
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_AUTO_SOLAR, autoThemeSolarEnabled)
            .putBoolean(KEY_AUTO_SYSTEM, autoThemeSystemEnabled)
            .apply()
    }

    fun setWinterThemeEnabled(context: Context, enabled: Boolean) {
        if (winterThemeEnabled == enabled) return
        winterThemeEnabled = enabled
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_WINTER_THEME, enabled).apply()
    }

    fun setWinterThemeTempBelowZeroEnabled(context: Context, enabled: Boolean) {
        if (winterThemeTempBelowZeroEnabled == enabled) return
        winterThemeTempBelowZeroEnabled = enabled
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_WINTER_TEMP_ZERO, enabled).apply()
    }

    fun setRainThemeEnabled(context: Context, enabled: Boolean) {
        if (rainThemeEnabled == enabled) return
        rainThemeEnabled = enabled
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_RAIN_THEME, enabled).apply()
    }

    fun setWeatherParticleColorPosition(context: Context, position: Int) {
        val normalized = position.coerceIn(WEATHER_PARTICLE_COLOR_MIN, WEATHER_PARTICLE_COLOR_MAX)
        if (weatherParticleColorPosition == normalized) return
        weatherParticleColorPosition = normalized
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putInt(KEY_WEATHER_PARTICLE_COLOR, normalized).apply()
    }

    fun setAutoWeatherEnabled(context: Context, enabled: Boolean) {
        if (autoWeatherEnabled == enabled) return
        autoWeatherEnabled = enabled
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_AUTO_WEATHER, enabled).apply()
    }

    internal fun refreshThemeFromProfileApply(context: Context) {
        val appContext = context.applicationContext
        val prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val previousDark = darkTheme
        var nextAutoSystem = prefs.getBoolean(KEY_AUTO_SYSTEM, false)
        var nextAutoSolar = prefs.getBoolean(KEY_AUTO_SOLAR, false)
        if (nextAutoSystem && nextAutoSolar) {
            nextAutoSolar = false
        }
        autoThemeSystemEnabled = nextAutoSystem
        autoThemeSolarEnabled = nextAutoSolar
        themeButtonVisible = prefs.getBoolean(KEY_THEME_BUTTON_VISIBLE, false)
        refreshContentSaturation(appContext)

        if (nextAutoSystem) {
            HeadUnitDayNightRepository.setSystemAuto(appContext)
            val systemDark = HeadUnitDayNightRepository.isSystemDark(appContext)
            if (systemDark != null) {
                darkTheme = systemDark
                persistDarkTheme(appContext, systemDark)
                HeadUnitDayNightRepository.setAndroidNightMode(
                    appContext,
                    if (systemDark) UiModeManager.MODE_NIGHT_YES else UiModeManager.MODE_NIGHT_NO,
                )
            }
        } else if (nextAutoSolar) {
            val coords = resolveBestGpsCoordinates(appContext)
            if (coords != null) {
                val (lat, lon) = coords
                val targetDark = !SolarTwilightCalculator.isDaytime(latitude = lat, longitude = lon)
                darkTheme = targetDark
                persistDarkTheme(appContext, targetDark)
                HeadUnitDayNightRepository.setSystemDark(appContext, targetDark)
            }
        } else {
            val storedDark = prefs.getBoolean(KEY_DARK, previousDark)
            themeRevision++
            darkTheme = storedDark
            publishCurrentTheme(storedDark)
            HeadUnitDayNightRepository.setSystemDark(appContext, storedDark)
        }

        if (darkTheme != previousDark) {
            LauncherHomeSnapshotHolder.onThemeChanged(darkTheme)
        }
    }

    internal fun refreshWeatherFromProfileApply(context: Context) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        winterThemeEnabled = prefs.getBoolean(KEY_WINTER_THEME, false)
        winterThemeTempBelowZeroEnabled = prefs.getBoolean(KEY_WINTER_TEMP_ZERO, true)
        rainThemeEnabled = prefs.getBoolean(KEY_RAIN_THEME, false)
        weatherParticleColorPosition = prefs.getInt(
            KEY_WEATHER_PARTICLE_COLOR,
            WEATHER_PARTICLE_COLOR_DEFAULT,
        ).coerceIn(WEATHER_PARTICLE_COLOR_MIN, WEATHER_PARTICLE_COLOR_MAX)
        autoWeatherEnabled = prefs.getBoolean(KEY_AUTO_WEATHER, true)
    }
}
