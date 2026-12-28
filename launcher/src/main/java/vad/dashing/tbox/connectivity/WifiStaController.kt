package vad.dashing.tbox.connectivity

import android.Manifest
import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.wifi.SupplicantState
import android.net.wifi.WifiConfiguration
import android.net.wifi.WifiManager
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import androidx.core.content.ContextCompat
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import vad.dashing.tbox.R

/**
 * Client-mode (STA) Wi-Fi controller ported from volgunov-ad/TBox.
 *
 * Handles SoftAP blocking [WifiManager.setWifiEnabled] on API 28 by stopping SoftAP and retrying,
 * and falls back to writing [Settings.Global.WIFI_ON] when [Manifest.permission.WRITE_SECURE_SETTINGS]
 * is granted. Never treats an immediate boolean return as success without waiting for actual radio state.
 */
object WifiStaController {
    private const val TAG = "WifiSta"
    private const val RADIO_WAIT_MS = 12_000L
    private const val ASSOCIATE_WAIT_MS = 15_000L
    private const val POLL_MS = 200L
    private const val SOFT_AP_SETTLE_MS = 700L
    private const val SIGNAL_LEVELS = 5

    private val started = AtomicBoolean(false)
    private val commandMutex = Mutex()
    private val _snapshot = MutableStateFlow(radioOffSnapshot())
    val snapshotsFlow: StateFlow<WifiStaSnapshot> = _snapshot.asStateFlow()

    private val _toggling = MutableStateFlow(false)
    val toggling: StateFlow<Boolean> = _toggling.asStateFlow()

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    @Volatile
    private var wifiRef: WifiManager? = null

    fun start(context: Context) {
        val app = context.applicationContext
        val wifi = wifiManager(app)
        wifiRef = wifi
        if (wifi == null) {
            _snapshot.value = radioOffSnapshot()
            return
        }
        if (!started.compareAndSet(false, true)) {
            _snapshot.value = readSnapshot(wifi)
            return
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                wifiRef?.let { _snapshot.value = readSnapshot(it) }
            }
        }
        val filter = IntentFilter().apply {
            addAction(WifiManager.WIFI_STATE_CHANGED_ACTION)
            addAction(WifiManager.NETWORK_STATE_CHANGED_ACTION)
            addAction(WifiManager.SUPPLICANT_STATE_CHANGED_ACTION)
            addAction(WifiManager.RSSI_CHANGED_ACTION)
        }
        runCatching {
            ContextCompat.registerReceiver(app, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
        }.onFailure { e ->
            started.set(false)
            Log.w(TAG, "registerReceiver failed", e)
        }
        _snapshot.value = readSnapshot(wifi)
    }

    fun snapshots(context: Context): Flow<WifiStaSnapshot> {
        start(context)
        if (wifiManager(context) == null) return flowOf(radioOffSnapshot())
        return snapshotsFlow
    }

    fun snapshot(context: Context): WifiStaSnapshot {
        start(context)
        val wifi = wifiManager(context) ?: return radioOffSnapshot()
        return readSnapshot(wifi).also { _snapshot.value = it }
    }

    fun refresh(context: Context) {
        val wifi = wifiManager(context)
        wifiRef = wifi
        _snapshot.value = if (wifi != null) readSnapshot(wifi) else radioOffSnapshot()
    }

    fun savedSsids(context: Context): List<String> =
        WifiStaSsid.uniqueSsids(configuredNetworks(context).map { it.second })

    suspend fun setRadioEnabled(context: Context, enabled: Boolean): ConnectivityActionResult {
        val app = context.applicationContext
        start(app)
        return commandMutex.withLock {
            _toggling.value = true
            _busy.value = true
            try {
                setRadioEnabledLocked(app, enabled)
            } finally {
                _toggling.value = false
                _busy.value = false
                wifiRef?.let { _snapshot.value = readSnapshot(it) }
            }
        }
    }

    private suspend fun setRadioEnabledLocked(
        app: Context,
        enabled: Boolean,
    ): ConnectivityActionResult {
        val wifi = wifiManager(app)
            ?: return ConnectivityActionResult.failure(app.getString(R.string.connectivity_wifi_unavailable))
        if (isRadioEnabled(wifi) == enabled) {
            return ConnectivityActionResult.ok(
                app.getString(
                    if (enabled) R.string.connectivity_wifi_already_on
                    else R.string.connectivity_wifi_already_off,
                ),
            )
        }

        var softApStopped = false
        var accepted = setWifiEnabledCompat(wifi, enabled)
        if (!accepted && isWifiApEnabledCompat(wifi)) {
            Log.i(TAG, "setWifiEnabled($enabled) rejected; stopping SoftAP and retrying")
            softApStopped = stopSoftApCompat(app, wifi)
            if (softApStopped) {
                delay(SOFT_AP_SETTLE_MS)
                accepted = setWifiEnabledCompat(wifi, enabled)
            }
        }
        if (!accepted) {
            // Some HUs honour WIFI_ON when WRITE_SECURE_SETTINGS is granted.
            if (writeWifiOnSetting(app, enabled)) {
                Log.i(TAG, "wrote Settings.Global.WIFI_ON=${if (enabled) 1 else 0}; retry setWifiEnabled")
                setWifiEnabledCompat(wifi, enabled)
                accepted = true // Wait for actual radio state even if setWifiEnabled still returns false.
            }
        }

        if (!accepted) {
            return ConnectivityActionResult.failure(
                WifiStaToggleDiagnostics.failureMessage(
                    context = app,
                    airplane = isAirplaneModeOn(app),
                    softApEnabled = isWifiApEnabledCompat(wifi),
                    sdkInt = Build.VERSION.SDK_INT,
                ),
            )
        }

        val ok = waitUntil(RADIO_WAIT_MS) { isRadioEnabled(wifi) == enabled }
        wifiRef?.let { _snapshot.value = readSnapshot(it) }
        return if (ok) {
            val base = app.getString(
                if (enabled) R.string.connectivity_wifi_turned_on
                else R.string.connectivity_wifi_turned_off,
            )
            val suffix = if (softApStopped) {
                app.getString(R.string.connectivity_wifi_softap_stopped_suffix)
            } else {
                ""
            }
            ConnectivityActionResult.ok(base + suffix)
        } else {
            val timeout = app.getString(R.string.connectivity_wifi_err_timeout)
            val suffix = if (isAirplaneModeOn(app)) {
                app.getString(R.string.connectivity_wifi_err_airplane_suffix)
            } else {
                ""
            }
            ConnectivityActionResult.failure(timeout + suffix)
        }
    }

    suspend fun connectToSaved(context: Context, ssid: String): ConnectivityActionResult {
        val app = context.applicationContext
        start(app)
        return commandMutex.withLock {
            _busy.value = true
            try {
                connectToSavedLocked(app, ssid)
            } finally {
                _busy.value = false
                wifiRef?.let { _snapshot.value = readSnapshot(it) }
            }
        }
    }

    private suspend fun connectToSavedLocked(
        app: Context,
        ssid: String,
    ): ConnectivityActionResult {
        val wanted = WifiStaSsid.normalize(ssid)
            ?: return ConnectivityActionResult.failure(app.getString(R.string.connectivity_wifi_choose_saved))
        val wifi = wifiManager(app)
            ?: return ConnectivityActionResult.failure(app.getString(R.string.connectivity_wifi_unavailable))
        if (!isRadioEnabled(wifi)) {
            _toggling.value = true
            val enabled = try {
                setRadioEnabledLocked(app, true)
            } finally {
                _toggling.value = false
            }
            if (!enabled.success) return enabled
        }
        val already = readSnapshot(wifi)
        if (already.associated && WifiStaSsid.matches(already.ssid, wanted)) {
            return ConnectivityActionResult.ok(app.getString(R.string.connectivity_wifi_already_connected, wanted))
        }
        val netId = WifiStaSsid.findSavedNetworkId(configuredNetworks(app), wanted)
            ?: return ConnectivityActionResult.failure(app.getString(R.string.connectivity_wifi_not_saved, wanted))
        if (!enableNetworkCompat(wifi, netId) || !reconnectCompat(wifi)) {
            return ConnectivityActionResult.failure(app.getString(R.string.connectivity_wifi_connect_failed, wanted))
        }
        val ok = waitUntil(ASSOCIATE_WAIT_MS) {
            val snap = readSnapshot(wifi)
            _snapshot.value = snap
            snap.associated && WifiStaSsid.matches(snap.ssid, wanted)
        }
        return if (ok) {
            ConnectivityActionResult.ok(app.getString(R.string.connectivity_wifi_connected_to, wanted))
        } else {
            ConnectivityActionResult.failure(app.getString(R.string.connectivity_wifi_connect_timeout, wanted))
        }
    }

    suspend fun disconnectCurrent(context: Context): ConnectivityActionResult {
        val app = context.applicationContext
        start(app)
        return commandMutex.withLock {
            _busy.value = true
            try {
                disconnectCurrentLocked(app)
            } finally {
                _busy.value = false
                wifiRef?.let { _snapshot.value = readSnapshot(it) }
            }
        }
    }

    private fun disconnectCurrentLocked(app: Context): ConnectivityActionResult {
        val wifi = wifiManager(app)
            ?: return ConnectivityActionResult.failure(app.getString(R.string.connectivity_wifi_unavailable))
        if (!isRadioEnabled(wifi)) {
            return ConnectivityActionResult.ok(app.getString(R.string.connectivity_wifi_turned_off))
        }
        val snap = readSnapshot(wifi)
        if (!snap.associated) {
            return ConnectivityActionResult.ok(app.getString(R.string.connectivity_wifi_already_disconnected))
        }
        val netId = currentNetworkId(wifi)
        // disconnect() alone lets the stack immediately rejoin the same saved network.
        if (netId >= 0) {
            disableNetworkCompat(wifi, netId)
        }
        disconnectCompat(wifi)
        _snapshot.value = readSnapshot(wifi)
        return ConnectivityActionResult.ok(app.getString(R.string.connectivity_wifi_disconnected))
    }

    private fun radioOffSnapshot(): WifiStaSnapshot =
        WifiStaSnapshot(radioEnabled = false, associated = false, ssid = null)

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private fun readSnapshot(wifi: WifiManager): WifiStaSnapshot {
        val enabled = isRadioEnabled(wifi)
        if (!enabled) return radioOffSnapshot()
        val info = runCatching { wifi.connectionInfo }.getOrNull()
        val ssid = WifiStaSsid.normalize(info?.ssid)
        val completed = info?.supplicantState == SupplicantState.COMPLETED
        val associated = WifiStaSsid.isAssociated(
            radioEnabled = true,
            supplicantCompleted = completed,
        )
        val rssi = info?.rssi ?: -127
        val level = runCatching {
            WifiManager.calculateSignalLevel(rssi, SIGNAL_LEVELS)
        }.getOrDefault(0)
        return WifiStaSnapshot(
            radioEnabled = true,
            associated = associated,
            ssid = ssid.takeIf { associated },
            signalLevel = if (associated) WifiStaSsid.clampSignalLevel(level) else 0,
        )
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private fun configuredNetworks(context: Context): List<Pair<Int, String?>> {
        val wifi = wifiManager(context) ?: return emptyList()
        val configs = runCatching { wifi.configuredNetworks }.getOrNull().orEmpty()
        return configs.map { config -> config.networkId to config.SSID }
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private fun currentNetworkId(wifi: WifiManager): Int =
        runCatching { wifi.connectionInfo?.networkId ?: -1 }.getOrDefault(-1)

    private fun wifiManager(context: Context): WifiManager? =
        context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager

    @Suppress("DEPRECATION")
    private fun isRadioEnabled(wifi: WifiManager): Boolean =
        runCatching { wifi.isWifiEnabled }.getOrDefault(false)

    private fun isAirplaneModeOn(context: Context): Boolean =
        runCatching {
            Settings.Global.getInt(
                context.contentResolver,
                Settings.Global.AIRPLANE_MODE_ON,
                0,
            ) != 0
        }.getOrDefault(false)

    private fun hasWriteSecureSettings(context: Context): Boolean =
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.WRITE_SECURE_SETTINGS,
        ) == PackageManager.PERMISSION_GRANTED

    private fun writeWifiOnSetting(context: Context, enabled: Boolean): Boolean {
        if (!hasWriteSecureSettings(context)) return false
        return runCatching {
            Settings.Global.putInt(
                context.contentResolver,
                Settings.Global.WIFI_ON,
                if (enabled) 1 else 0,
            )
            true
        }.getOrDefault(false)
    }

    @Suppress("DEPRECATION")
    private fun setWifiEnabledCompat(wifi: WifiManager, enabled: Boolean): Boolean =
        runCatching { wifi.setWifiEnabled(enabled) }
            .onFailure { e -> Log.w(TAG, "setWifiEnabled($enabled) threw", e) }
            .getOrDefault(false)
            .also { ok ->
                if (!ok) Log.w(TAG, "setWifiEnabled($enabled) returned false")
            }

    private fun isWifiApEnabledCompat(wifi: WifiManager): Boolean =
        runCatching {
            val method = wifi.javaClass.getMethod("isWifiApEnabled")
            method.invoke(wifi) as? Boolean ?: false
        }.getOrDefault(false)

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private fun stopSoftApCompat(context: Context, wifi: WifiManager): Boolean {
        val viaWifiManager = runCatching {
            val method = wifi.javaClass.getMethod(
                "setWifiApEnabled",
                WifiConfiguration::class.java,
                Boolean::class.javaPrimitiveType,
            )
            method.invoke(wifi, null, false) as? Boolean ?: false
        }.onFailure { e -> Log.w(TAG, "setWifiApEnabled(false) failed", e) }
            .getOrDefault(false)
        if (viaWifiManager) return true

        // ConnectivityManager.stopTethering is @SystemApi on recent SDKs — call via reflection.
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        return runCatching {
            val tetherWifi = ConnectivityManager::class.java.getField("TETHERING_WIFI").getInt(null)
            val stop = ConnectivityManager::class.java.getMethod("stopTethering", Int::class.javaPrimitiveType)
            stop.invoke(cm, tetherWifi)
            true
        }.onFailure { e -> Log.w(TAG, "stopTethering(WIFI) failed", e) }
            .getOrDefault(false)
    }

    @Suppress("DEPRECATION")
    private fun enableNetworkCompat(wifi: WifiManager, netId: Int): Boolean =
        runCatching { wifi.enableNetwork(netId, true) }.getOrDefault(false)

    @Suppress("DEPRECATION")
    private fun disableNetworkCompat(wifi: WifiManager, netId: Int): Boolean =
        runCatching { wifi.disableNetwork(netId) }.getOrDefault(false)

    @Suppress("DEPRECATION")
    private fun reconnectCompat(wifi: WifiManager): Boolean =
        runCatching { wifi.reconnect() }.getOrDefault(false)

    @Suppress("DEPRECATION")
    private fun disconnectCompat(wifi: WifiManager): Boolean =
        runCatching { wifi.disconnect() }.getOrDefault(false)

    private suspend fun waitUntil(timeoutMs: Long, predicate: () -> Boolean): Boolean =
        BluetoothWait.until(
            timeoutMs = timeoutMs,
            pollMs = POLL_MS,
            nowMs = { SystemClock.elapsedRealtime() },
            delayMs = { delay(it) },
            predicate = predicate,
        )
}
