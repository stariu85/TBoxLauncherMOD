package vad.dashing.tbox.ui.launcher

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import vad.dashing.tbox.AdayoSettingsService

/** Framework-independent conversion between stock HU backlight and UI levels (1..10). */
object HeadUnitBrightnessDomain {
    const val UI_MIN = 1
    const val UI_MAX = 10
    const val MIN_RAW = 10
    const val MAX_RAW = 100
    const val DEFAULT_RAW = 80

    fun decodeUiLevel(raw: Int?): Int? = raw
        ?.coerceIn(MIN_RAW, MAX_RAW)
        ?.let { ((it + 5) / 10).coerceIn(UI_MIN, UI_MAX) }

    fun encodeRawLevel(level: Int): Int = level.coerceIn(UI_MIN, UI_MAX) * 10
}

/**
 * Central head-unit screen backlight, separate from HUD and ICM brightness.
 *
 * Android 9 stores values in Settings; Android 10 accesses Adayo's settings Binder via [AdayoSettingsService].
 */
object HeadUnitBrightnessRepository {
    const val SCREEN_BRIGHTNESS_KEY = "screen_brightness"
    const val AUTO_BRIGHTNESS_KEY = "auto_bright"

    private val _brightnessUiLevel = MutableStateFlow<Int?>(null)
    val brightnessUiLevel: StateFlow<Int?> = _brightnessUiLevel.asStateFlow()
    private val _autoBrightness = MutableStateFlow<Boolean?>(null)
    val autoBrightness: StateFlow<Boolean?> = _autoBrightness.asStateFlow()

    private var observer: ContentObserver? = null
    private var observeRefCount = 0

    fun readBrightnessUiLevel(context: Context): Int? =
        if (HeadUnitDayNightMapping.usesAdayoKeys()) {
            AdayoSettingsService.getInt("getSysBacklight")?.let(HeadUnitBrightnessDomain::decodeUiLevel)
                ?: readA9Brightness(context)
        } else {
            readA9Brightness(context)
        }

    fun readAutoBrightness(context: Context): Boolean? =
        if (HeadUnitDayNightMapping.usesAdayoKeys()) {
            AdayoSettingsService.getInt("getDayNightMode")?.let { it == 1 }
        } else {
            runCatching {
                Settings.Global.getInt(context.contentResolver, AUTO_BRIGHTNESS_KEY, 1) == 2
            }.getOrNull()
        }

    fun writeBrightnessUiLevel(context: Context, level: Int, recordInProfile: Boolean = true): Boolean {
        val raw = HeadUnitBrightnessDomain.encodeRawLevel(level)
        val success = if (HeadUnitDayNightMapping.usesAdayoKeys()) {
            AdayoSettingsService.setInt("setSysBacklight", raw)
        } else {
            runCatching {
                Settings.System.putInt(context.contentResolver, SCREEN_BRIGHTNESS_KEY, raw)
            }.getOrDefault(false)
        }
        if (success) {
            if (recordInProfile) {
                LauncherVehicleProfileController.recordHuBrightness(context, level)
            }
            publish(context)
        }
        return success
    }

    fun writeAutoBrightness(context: Context, enabled: Boolean, recordInProfile: Boolean = true): Boolean {
        val success = if (HeadUnitDayNightMapping.usesAdayoKeys()) {
            // Adayo brightness auto modes: 1 automatic, 4 manual.
            AdayoSettingsService.setInt("setDayNightMode", if (enabled) 1 else 4)
        } else {
            runCatching {
                Settings.Global.putInt(context.contentResolver, AUTO_BRIGHTNESS_KEY, if (enabled) 2 else 1)
            }.getOrDefault(false)
        }
        if (success) {
            if (recordInProfile) {
                LauncherVehicleProfileController.recordHuAutoBrightness(context, enabled)
            }
            publish(context)
        }
        return success
    }

    fun isAvailable(): Boolean =
        !HeadUnitDayNightMapping.usesAdayoKeys() || AdayoSettingsService.isAvailable()

    /**
     * A10 needs Adayo settings service;
     * A9 needs [Settings.System.canWrite] plus [Manifest.permission.WRITE_SECURE_SETTINGS].
     */
    fun canWrite(context: Context): Boolean {
        if (!isAvailable()) return false
        if (HeadUnitDayNightMapping.usesAdayoKeys()) return true
        val canWriteSecure =
            context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) ==
                PackageManager.PERMISSION_GRANTED
        return Settings.System.canWrite(context) && canWriteSecure
    }

    @Synchronized
    fun startObserving(context: Context) {
        observeRefCount++
        val appContext = context.applicationContext
        if (observer != null) {
            publish(appContext)
            return
        }
        val contentObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean, uri: Uri?) = publish(appContext)
        }
        observer = contentObserver
        observedSettingUris().forEach { uri ->
            runCatching {
                appContext.contentResolver.registerContentObserver(uri, false, contentObserver)
            }
        }
        publish(appContext)
    }

    @Synchronized
    fun stopObserving(context: Context) {
        if (observeRefCount <= 0) return
        observeRefCount--
        if (observeRefCount > 0) return
        observer?.let {
            runCatching { context.applicationContext.contentResolver.unregisterContentObserver(it) }
        }
        observer = null
        _brightnessUiLevel.value = null
        _autoBrightness.value = null
    }

    private fun observedSettingUris(): Set<Uri> = setOf(
        Settings.System.getUriFor(SCREEN_BRIGHTNESS_KEY),
        Settings.Global.getUriFor(AUTO_BRIGHTNESS_KEY),
    )

    private fun readA9Brightness(context: Context): Int? = runCatching {
        Settings.System.getInt(
            context.contentResolver,
            SCREEN_BRIGHTNESS_KEY,
            HeadUnitBrightnessDomain.DEFAULT_RAW,
        )
    }.getOrNull()?.let(HeadUnitBrightnessDomain::decodeUiLevel)

    private fun publish(context: Context) {
        _brightnessUiLevel.value = readBrightnessUiLevel(context)
        _autoBrightness.value = readAutoBrightness(context)
    }
}
