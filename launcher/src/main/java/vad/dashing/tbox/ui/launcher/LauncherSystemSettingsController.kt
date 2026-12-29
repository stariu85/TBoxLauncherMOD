package vad.dashing.tbox.ui.launcher

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.provider.Settings
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import vad.dashing.tbox.connectivity.BluetoothBondedDevice
import vad.dashing.tbox.connectivity.BluetoothController
import vad.dashing.tbox.connectivity.WifiStaController

/**
 * Live Android system settings for the launcher overlay and settings screen
 * (Wi‑Fi / BT / volume / brightness).
 *
 * Wi‑Fi and Bluetooth state/actions are delegated to [WifiStaController] and [BluetoothController]
 * (ported from volgunov-ad/TBox) so toggling waits for actual radio transitions, handles SoftAP
 * blocking Wi‑Fi on API 28, and reflects real HFP/A2DP/ACL link state.
 */
class LauncherSystemSettingsController(private val appContext: Context) {
    private val audioManager =
        appContext.applicationContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    var wifiEnabled by mutableStateOf(false)
        private set
    var wifiAssociated by mutableStateOf(false)
        private set
    var wifiSsid by mutableStateOf<String?>(null)
        private set
    var wifiSignalLevel by mutableIntStateOf(0)
        private set
    var wifiToggling by mutableStateOf(false)
        private set
    var wifiBusy by mutableStateOf(false)
        private set

    var bluetoothEnabled by mutableStateOf(false)
        private set
    var bluetoothName by mutableStateOf<String?>(null)
        private set
    var bluetoothConnectedDevices by mutableStateOf<List<BluetoothBondedDevice>>(emptyList())
        private set
    var bluetoothToggling by mutableStateOf(false)
        private set
    var bluetoothBusy by mutableStateOf(false)
        private set
    var bluetoothCanToggle by mutableStateOf(true)
        private set

    var mediaVolume by mutableIntStateOf(0)
        private set
    var mediaVolumeMax by mutableIntStateOf(15)
        private set
    var brightnessNorm by mutableFloatStateOf(0.5f)
        private set
    var brightnessWritable by mutableStateOf(false)
        private set

    private var registered = false
    private var scope: CoroutineScope? = null

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            refreshLocalSettings()
        }
    }

    fun start() {
        if (registered) return
        val filter = IntentFilter("android.media.VOLUME_CHANGED_ACTION")
        runCatching {
            ContextCompat.registerReceiver(appContext, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
            registered = true
        }
        WifiStaController.start(appContext)
        BluetoothController.start(appContext)
        scope?.cancel()
        val newScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        scope = newScope
        newScope.launch {
            WifiStaController.snapshotsFlow.collect { snap ->
                wifiEnabled = snap.radioEnabled
                wifiAssociated = snap.associated
                wifiSsid = snap.ssid
                wifiSignalLevel = snap.signalLevel
            }
        }
        newScope.launch {
            WifiStaController.toggling.collect { wifiToggling = it }
        }
        newScope.launch {
            WifiStaController.busy.collect { wifiBusy = it }
        }
        newScope.launch {
            BluetoothController.snapshot.collect { snap ->
                bluetoothEnabled = snap.enabled
                bluetoothConnectedDevices = snap.connected
                bluetoothName = if (snap.enabled) BluetoothController.adapterName() else null
                bluetoothCanToggle = BluetoothController.canToggleBluetooth(appContext)
            }
        }
        newScope.launch {
            BluetoothController.toggling.collect { bluetoothToggling = it }
        }
        newScope.launch {
            BluetoothController.busy.collect { bluetoothBusy = it }
        }
        refresh()
    }

    fun stop() {
        scope?.cancel()
        scope = null
        if (!registered) return
        runCatching { appContext.unregisterReceiver(receiver) }
        registered = false
    }

    fun refresh() {
        WifiStaController.refresh(appContext)
        BluetoothController.refresh()
        val wifiSnap = WifiStaController.snapshotsFlow.value
        wifiEnabled = wifiSnap.radioEnabled
        wifiAssociated = wifiSnap.associated
        wifiSsid = wifiSnap.ssid
        wifiSignalLevel = wifiSnap.signalLevel

        val btSnap = BluetoothController.snapshot.value
        bluetoothEnabled = btSnap.enabled
        bluetoothConnectedDevices = btSnap.connected
        bluetoothName = if (btSnap.enabled) BluetoothController.adapterName() else null
        bluetoothCanToggle = BluetoothController.canToggleBluetooth(appContext)

        refreshLocalSettings()
    }

    private fun refreshLocalSettings() {
        mediaVolumeMax = runCatching {
            audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        }.getOrDefault(15)
        mediaVolume = runCatching {
            audioManager.getStreamVolume(AudioManager.STREAM_MUSIC).coerceIn(0, mediaVolumeMax)
        }.getOrDefault(0)

        brightnessWritable = runCatching {
            Settings.System.canWrite(appContext)
        }.getOrDefault(false)
        brightnessNorm = runCatching {
            Settings.System.getInt(appContext.contentResolver, Settings.System.SCREEN_BRIGHTNESS)
                .coerceIn(0, 255) / 255f
        }.getOrDefault(0.5f)
    }

    fun applyWifiEnabled(enabled: Boolean) {
        if (wifiToggling || wifiBusy) return
        if (vad.dashing.tbox.assistant.AssistantTrainingRecorder.isRecording) {
            vad.dashing.tbox.assistant.AssistantTrainingRecorder.record(
                vad.dashing.tbox.assistant.LearnedAction.WifiEnabled(enabled),
            )
        }
        val targetScope = scope ?: CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).also {
            scope = it
        }
        targetScope.launch {
            val result = withContext(Dispatchers.IO) {
                WifiStaController.setRadioEnabled(appContext, enabled)
            }
            if (!result.success) {
                Toast.makeText(appContext, result.message, Toast.LENGTH_LONG).show()
            } else if (result.message.contains("SoftAP", ignoreCase = true) ||
                result.message.contains("точка доступа", ignoreCase = true) ||
                result.message.contains("hotspot", ignoreCase = true)
            ) {
                Toast.makeText(appContext, result.message, Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun applyBluetoothEnabled(enabled: Boolean) {
        if (bluetoothToggling || bluetoothBusy) return
        if (vad.dashing.tbox.assistant.AssistantTrainingRecorder.isRecording) {
            vad.dashing.tbox.assistant.AssistantTrainingRecorder.record(
                vad.dashing.tbox.assistant.LearnedAction.BluetoothEnabled(enabled),
            )
        }
        val targetScope = scope ?: CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).also {
            scope = it
        }
        targetScope.launch {
            val result = withContext(Dispatchers.IO) {
                BluetoothController.setEnabled(appContext, enabled)
            }
            if (!result.success) {
                Toast.makeText(appContext, result.message, Toast.LENGTH_LONG).show()
            }
        }
    }

    fun adjustMediaVolume(delta: Int) {
        runCatching {
            val direction = if (delta > 0) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER
            repeat(kotlin.math.abs(delta)) {
                audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, 0)
            }
            if (vad.dashing.tbox.assistant.AssistantTrainingRecorder.isRecording) {
                val target = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                vad.dashing.tbox.assistant.AssistantTrainingRecorder.record(
                    vad.dashing.tbox.assistant.LearnedAction.MediaVolume(target),
                )
            }
        }
        refreshLocalSettings()
    }

    fun applyBrightnessNorm(value: Float) {
        if (!brightnessWritable) return
        val level = (value.coerceIn(0f, 1f) * 255f).toInt().coerceIn(1, 255)
        runCatching {
            Settings.System.putInt(
                appContext.contentResolver,
                Settings.System.SCREEN_BRIGHTNESS,
                level,
            )
        }
        brightnessNorm = level / 255f
    }
}

@Suppress("unused")
val LocalLauncherSystemSettings = staticCompositionLocalOf<LauncherSystemSettingsController?> { null }
