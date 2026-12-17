package vad.dashing.tbox.ui.launcher

import android.Manifest
import android.app.UiModeManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import vad.dashing.rootsvc.client.RootSvcClient
import vad.dashing.rootsvc.client.RootSvcProtocol
import vad.dashing.tbox.BuildConfig
import vad.dashing.tbox.HeadUnitCanMode
import vad.dashing.tbox.mbcan.UniversalCanRepository

object HeadUnitDayNightMapping {
    const val NIGHT_MODE_LIGHT_MANUAL = 0
    const val NIGHT_MODE_AUTO = 1
    const val NIGHT_MODE_DARK_MANUAL = 2

    const val DAY_NIGHT_STATUS_KEY = "DAY_NIGHT_STATUS"
    const val THEME_LIGHT = 1
    const val THEME_DARK = 2

    const val MB_NIGHT_MODE_AUTO_KEY = "com.mb.provider.night_mode_auto"
    const val ADAYO_AUTO_SKIN_KEY = "auto_skin"
    const val ADAYO_SKIN_KEY = "adayo_skin"
    const val ADAYO_SET_THEME_ACTION = "com.adayo.launcher.SET_THEME"
    const val ADAYO_AUTO_THEME_ACTION = "com.adayo.auto.theme"
    const val ADAYO_SKIN_EXTRA = "skin"
    const val ADAYO_SKIN_LIGHT = 0
    const val ADAYO_SKIN_DARK = 1
    const val ADAYO_AUTO_DISABLED = 0
    const val ADAYO_AUTO_ENABLED = 1

    fun usesAdayoKeys(canMode: HeadUnitCanMode = UniversalCanRepository.mode.value): Boolean {
        return canMode == HeadUnitCanMode.Android10Vhal || Build.VERSION.SDK_INT >= 29
    }

    fun adayoSkinToDark(skin: Int): Boolean? = when (skin) {
        ADAYO_SKIN_LIGHT -> false
        ADAYO_SKIN_DARK -> true
        else -> null
    }

    fun darkToAdayoSkin(dark: Boolean): Int =
        if (dark) ADAYO_SKIN_DARK else ADAYO_SKIN_LIGHT

    fun adayoModeFromSettings(autoSkin: Int, skin: Int): Int? {
        if (autoSkin == ADAYO_AUTO_ENABLED) return NIGHT_MODE_AUTO
        return when (adayoSkinToDark(skin)) {
            true -> NIGHT_MODE_DARK_MANUAL
            false -> NIGHT_MODE_LIGHT_MANUAL
            null -> null
        }
    }
}

/**
 * Repository for reading and writing head unit system day/night theme settings.
 * Android 9 uses Mengbo Settings keys; Android 10 uses Adayo skin keys and intents.
 */
object HeadUnitDayNightRepository {
    private const val TAG = "HeadUnitDayNightRepo"

    @Volatile
    private var directSystemWriteBlocked = false

    private val _nightModeAutoState = MutableStateFlow<Int?>(null)
    val nightModeAutoState: StateFlow<Int?> = _nightModeAutoState.asStateFlow()

    private var observer: ContentObserver? = null
    private var observeRefCount = 0

    @Synchronized
    fun startObserving(context: Context) {
        observeRefCount++
        val appContext = context.applicationContext
        if (observer != null) {
            publishMode(appContext)
            return
        }
        val contentObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean, uri: Uri?) = publishMode(appContext)
        }
        val uris = listOf(
            Settings.Global.getUriFor(HeadUnitDayNightMapping.MB_NIGHT_MODE_AUTO_KEY),
            Settings.Global.getUriFor(HeadUnitDayNightMapping.ADAYO_AUTO_SKIN_KEY),
            Settings.Global.getUriFor(HeadUnitDayNightMapping.ADAYO_SKIN_KEY),
            Settings.System.getUriFor(HeadUnitDayNightMapping.DAY_NIGHT_STATUS_KEY),
        )
        var registered = false
        uris.forEach { uri ->
            runCatching {
                appContext.contentResolver.registerContentObserver(uri, false, contentObserver)
            }.onSuccess {
                registered = true
            }.onFailure {
                Log.w(TAG, "Failed to observe $uri", it)
            }
        }
        observer = contentObserver.takeIf { registered }
        publishMode(appContext)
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
        _nightModeAutoState.value = null
    }

    private fun publishMode(context: Context) {
        _nightModeAutoState.value = getSystemNightModeAuto(context)
            ?: when (isSystemDark(context)) {
                true -> HeadUnitDayNightMapping.NIGHT_MODE_DARK_MANUAL
                false -> HeadUnitDayNightMapping.NIGHT_MODE_LIGHT_MANUAL
                null -> null
            }
    }

    fun getCurrentCanMode(): HeadUnitCanMode {
        return UniversalCanRepository.mode.value
    }

    fun getSystemNightModeAuto(context: Context): Int? {
        val resolver = context.contentResolver
        if (HeadUnitDayNightMapping.usesAdayoKeys(getCurrentCanMode())) {
            val autoSkin = runCatching {
                Settings.Global.getInt(resolver, HeadUnitDayNightMapping.ADAYO_AUTO_SKIN_KEY)
            }.getOrNull() ?: return null
            val skin = getAdayoSkin(context) ?: return null
            return HeadUnitDayNightMapping.adayoModeFromSettings(autoSkin, skin)
        }
        return runCatching {
            Settings.Global.getInt(resolver, HeadUnitDayNightMapping.MB_NIGHT_MODE_AUTO_KEY)
        }.getOrNull()
    }

    fun getAdayoSkin(context: Context): Int? {
        return runCatching {
            Settings.Global.getInt(context.contentResolver, HeadUnitDayNightMapping.ADAYO_SKIN_KEY)
        }.getOrNull()
    }

    fun setSystemNightModeAuto(context: Context, modeValue: Int): Boolean {
        if (HeadUnitDayNightMapping.usesAdayoKeys(getCurrentCanMode())) {
            return when (modeValue) {
                HeadUnitDayNightMapping.NIGHT_MODE_LIGHT_MANUAL -> setAdayoDark(context, false)
                HeadUnitDayNightMapping.NIGHT_MODE_DARK_MANUAL -> setAdayoDark(context, true)
                HeadUnitDayNightMapping.NIGHT_MODE_AUTO -> setAdayoAuto(context)
                else -> false
            }
        }
        return runCatching {
            Settings.Global.putInt(
                context.contentResolver,
                HeadUnitDayNightMapping.MB_NIGHT_MODE_AUTO_KEY,
                modeValue,
            )
        }.onFailure {
            Log.w(
                TAG,
                "Failed to write ${HeadUnitDayNightMapping.MB_NIGHT_MODE_AUTO_KEY}=$modeValue " +
                    "to Settings.Global",
                it,
            )
        }.getOrDefault(false)
    }

    private fun setAdayoDark(context: Context, dark: Boolean): Boolean {
        val autoDisabled = writeAdayoAutoSkin(context, HeadUnitDayNightMapping.ADAYO_AUTO_DISABLED)
        val skin = HeadUnitDayNightMapping.darkToAdayoSkin(dark)
        val serviceStarted = runCatching {
            context.startService(
                Intent(HeadUnitDayNightMapping.ADAYO_SET_THEME_ACTION)
                    .putExtra(HeadUnitDayNightMapping.ADAYO_SKIN_EXTRA, skin),
            ) != null
        }.onFailure {
            Log.w(TAG, "Failed to start Adayo theme service with skin=$skin", it)
        }.getOrDefault(false)
        if (!serviceStarted) {
            Log.w(TAG, "Adayo theme service did not accept skin=$skin")
        }
        return autoDisabled && serviceStarted
    }

    private fun setAdayoAuto(context: Context): Boolean {
        val autoEnabled = writeAdayoAutoSkin(context, HeadUnitDayNightMapping.ADAYO_AUTO_ENABLED)
        val broadcastSent = runCatching {
            context.sendBroadcast(
                Intent(HeadUnitDayNightMapping.ADAYO_AUTO_THEME_ACTION).apply {
                    addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
                },
            )
            true
        }.onFailure {
            Log.w(TAG, "Failed to send Adayo auto theme broadcast", it)
        }.getOrDefault(false)
        return autoEnabled && broadcastSent
    }

    private fun writeAdayoAutoSkin(context: Context, value: Int): Boolean {
        return runCatching {
            Settings.Global.putInt(
                context.contentResolver,
                HeadUnitDayNightMapping.ADAYO_AUTO_SKIN_KEY,
                value,
            )
        }.onFailure {
            Log.w(TAG, "Failed to write ${HeadUnitDayNightMapping.ADAYO_AUTO_SKIN_KEY}=$value", it)
        }.getOrDefault(false)
    }

    fun getSystemDayNightStatus(context: Context): Int? {
        val resolver = context.contentResolver
        return runCatching {
            Settings.System.getInt(resolver, HeadUnitDayNightMapping.DAY_NIGHT_STATUS_KEY)
        }.getOrNull()
    }

    fun setSystemDayNightStatus(context: Context, status: Int): Boolean {
        if (writeDayNightViaRootSvc(context, status)) return true
        if (directSystemWriteBlocked) return false
        // If rootsvc is installed but its handshake has not completed yet, wait for it
        // instead of falling into the SettingsProvider targetSdk restriction and logging
        // a misleading failure. Stage 2 / solar sync will retry through rootsvc.
        if (RootSvcDclwmBridge.isPackageInstalled(context)) return false
        val resolver = context.contentResolver
        return runCatching {
            Settings.System.putInt(resolver, HeadUnitDayNightMapping.DAY_NIGHT_STATUS_KEY, status)
        }.onFailure { error ->
            if (error is IllegalArgumentException || error is SecurityException) {
                directSystemWriteBlocked = true
            }
            Log.w(
                TAG,
                "Failed to write DAY_NIGHT_STATUS=$status to Settings.System " +
                    "(${error.javaClass.simpleName}: ${error.message})",
            )
        }.getOrDefault(false)
    }

    /**
     * Mengbo A9 stores DAY_NIGHT_STATUS in Settings.System. A non-privileged targetSdk 36
     * app cannot mutate arbitrary System settings (SettingsProvider throws
     * "You cannot keep your settings in the secure settings"), so route the write through
     * rootsvc when it is available and keep the direct call only as a best-effort fallback.
     */
    private fun writeDayNightViaRootSvc(context: Context, status: Int): Boolean {
        if (!RootSvcDclwmBridge.isCompatibleCached()) return false
        if (!RootSvcDclwmBridge.cachedCaps().contains(RootSvcProtocol.CMD_SCRIPT_RUN)) return false
        return runCatching {
            val body = "settings put system ${HeadUnitDayNightMapping.DAY_NIGHT_STATUS_KEY} $status\n"
            val args = JSONObject().put("body", body).put("timeoutMs", 5_000L)
            val result = RootSvcClient.call(
                RootSvcProtocol.CMD_SCRIPT_RUN,
                args,
                5_000L,
                context.packageName,
                BuildConfig.VERSION_NAME,
            )
            if (!result.isOk) {
                Log.w(
                    TAG,
                    "rootsvc settings.put system failed (kind=${result.kind} err=${result.err} msg=${result.msg})",
                )
            }
            result.isOk
        }.getOrDefault(false)
    }

    /**
     * Updates Android system-wide night mode using [UiModeManager] and Settings.Secure "ui_night_mode".
     * [mode] is [UiModeManager.MODE_NIGHT_YES], [UiModeManager.MODE_NIGHT_NO], or [UiModeManager.MODE_NIGHT_AUTO].
     */
    fun setAndroidNightMode(context: Context, mode: Int): Boolean {
        var success = false
        runCatching {
            val uiModeManager = context.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
            if (uiModeManager != null) {
                uiModeManager.setNightMode(mode)
                success = true
            }
        }.onFailure {
            Log.w(TAG, "Failed to set UiModeManager nightMode=$mode", it)
        }

        runCatching {
            if (Settings.Secure.putInt(context.contentResolver, "ui_night_mode", mode)) {
                success = true
            }
        }.onFailure {
            Log.w(TAG, "Failed to write ui_night_mode to Settings.Secure", it)
        }

        return success
    }

    fun isSystemDark(context: Context): Boolean? {
        if (HeadUnitDayNightMapping.usesAdayoKeys(getCurrentCanMode())) {
            getAdayoSkin(context)?.let { skin ->
                HeadUnitDayNightMapping.adayoSkinToDark(skin)?.let { return it }
            }
        } else {
            when (getSystemDayNightStatus(context)) {
                HeadUnitDayNightMapping.THEME_DARK -> return true
                HeadUnitDayNightMapping.THEME_LIGHT -> return false
            }
            when (getSystemNightModeAuto(context)) {
                HeadUnitDayNightMapping.NIGHT_MODE_DARK_MANUAL -> return true
                HeadUnitDayNightMapping.NIGHT_MODE_LIGHT_MANUAL -> return false
            }
        }
        val uiModeManager = context.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
        return when (uiModeManager?.nightMode) {
            UiModeManager.MODE_NIGHT_YES -> true
            UiModeManager.MODE_NIGHT_NO -> false
            else -> null
        }
    }

    fun canWrite(context: Context): Boolean {
        if (RootSvcDclwmBridge.isCompatibleCached() &&
            RootSvcDclwmBridge.cachedCaps().contains(RootSvcProtocol.CMD_SCRIPT_RUN)
        ) {
            return true
        }
        val canWriteSecure = context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) ==
            PackageManager.PERMISSION_GRANTED
        if (!canWriteSecure) return false
        return HeadUnitDayNightMapping.usesAdayoKeys(getCurrentCanMode()) ||
            Settings.System.canWrite(context)
    }

    fun setSystemDark(context: Context, dark: Boolean): Boolean {
        val usesAdayo = HeadUnitDayNightMapping.usesAdayoKeys(getCurrentCanMode())
        val status = if (dark) {
            HeadUnitDayNightMapping.THEME_DARK
        } else {
            HeadUnitDayNightMapping.THEME_LIGHT
        }
        val statusResult = if (usesAdayo) true else setSystemDayNightStatus(context, status)

        val mode = if (dark) {
            HeadUnitDayNightMapping.NIGHT_MODE_DARK_MANUAL
        } else {
            HeadUnitDayNightMapping.NIGHT_MODE_LIGHT_MANUAL
        }
        val modeResult = setSystemNightModeAuto(context, mode)

        val androidNightMode = if (dark) {
            UiModeManager.MODE_NIGHT_YES
        } else {
            UiModeManager.MODE_NIGHT_NO
        }
        setAndroidNightMode(context, androidNightMode)
        publishMode(context)

        return statusResult && modeResult
    }

    fun setSystemAuto(context: Context): Boolean {
        val autoResult = setSystemNightModeAuto(context, HeadUnitDayNightMapping.NIGHT_MODE_AUTO)
        setAndroidNightMode(context, UiModeManager.MODE_NIGHT_AUTO)
        publishMode(context)
        return autoResult
    }
}
