package vad.dashing.tbox.connectivity

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import vad.dashing.tbox.R
import vad.dashing.tbox.phone.BLUETOOTH_PROFILE_HEADSET_CLIENT
import vad.dashing.tbox.phone.PhoneCallStateRepository

/**
 * Shared Bluetooth radio state and connect/disconnect controller ported from volgunov-ad/TBox.
 *
 * Connect uses hidden `BluetoothHeadsetClient` methods confirmed on A9 and A10 when the phone
 * was reachable/connected. A `true` return is never treated as success on its own: the controller
 * waits until the profile connection state actually changes. Disconnect also calls A2DP Sink
 * `disconnect` and waits until both profiles are down.
 */
object BluetoothController {
    private const val TAG = "BluetoothController"
    private const val RADIO_WAIT_MS = 12_000L
    const val LINK_WAIT_MS = 15_000L
    private const val POLL_MS = 200L
    private const val PROFILE_A2DP_SINK = 11

    private val started = AtomicBoolean(false)
    private val commandMutex = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val _snapshot = MutableStateFlow(BluetoothRadioSnapshot(enabled = false, connected = emptyList()))
    val snapshot: StateFlow<BluetoothRadioSnapshot> = _snapshot.asStateFlow()

    private val _toggling = MutableStateFlow(false)
    val toggling: StateFlow<Boolean> = _toggling.asStateFlow()

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var headsetClientProxy: Any? = null

    @Volatile
    private var a2dpSinkProxy: Any? = null

    private val aclConnected = LinkedHashMap<String, BluetoothBondedDevice>()

    fun start(context: Context) {
        val app = context.applicationContext
        appContext = app
        if (!started.compareAndSet(false, true)) {
            refresh()
            return
        }
        registerReceivers(app)
        bindProfiles(app)
        refresh()
        scope.launch {
            PhoneCallStateRepository.hfpConnected.collect { refresh() }
        }
    }

    fun canToggleBluetooth(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.BLUETOOTH_CONNECT,
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }

    @SuppressLint("MissingPermission")
    fun adapterName(): String? {
        val adapter = adapterOrNull() ?: return null
        if (adapter.isEnabled != true) return null
        return runCatching { adapter.name }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    fun bondedDevices(): List<BluetoothBondedDevice> {
        val adapter = adapterOrNull() ?: return emptyList()
        return bondedOf(adapter)
    }

    fun bondedLabel(address: String?): String {
        val wanted = BluetoothDeviceAddress.normalize(address) ?: return address.orEmpty()
        val bonded = bondedDevices().firstOrNull { BluetoothDeviceAddress.matches(it.address, wanted) }
        return bonded?.name?.ifBlank { wanted } ?: wanted
    }

    suspend fun setEnabled(context: Context, enabled: Boolean): ConnectivityActionResult {
        val app = context.applicationContext
        start(app)
        return commandMutex.withLock {
            _toggling.value = true
            _busy.value = true
            try {
                setEnabledLocked(app, enabled)
            } finally {
                _toggling.value = false
                _busy.value = false
                refresh()
            }
        }
    }

    suspend fun toggle(context: Context): ConnectivityActionResult {
        val enabled = snapshot.value.enabled
        return setEnabled(context, !enabled)
    }

    suspend fun connect(context: Context, address: String): ConnectivityActionResult {
        val app = context.applicationContext
        start(app)
        return commandMutex.withLock {
            _busy.value = true
            try {
                connectLocked(app, address)
            } finally {
                _busy.value = false
                refresh()
            }
        }
    }

    suspend fun disconnect(context: Context, address: String): ConnectivityActionResult {
        val app = context.applicationContext
        start(app)
        return commandMutex.withLock {
            _busy.value = true
            try {
                disconnectLocked(app, address)
            } finally {
                _busy.value = false
                refresh()
            }
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun setEnabledLocked(
        context: Context,
        enabled: Boolean,
    ): ConnectivityActionResult {
        val adapter = adapterOrNull()
            ?: return ConnectivityActionResult.failure(context.getString(R.string.connectivity_bt_unavailable))
        if (!canToggleBluetooth(context)) {
            return ConnectivityActionResult.failure(context.getString(R.string.connectivity_bt_permission_missing))
        }
        val targetState = if (enabled) BluetoothAdapter.STATE_ON else BluetoothAdapter.STATE_OFF
        if (adapter.state == targetState) {
            return ConnectivityActionResult.ok(
                context.getString(
                    if (enabled) R.string.connectivity_bt_already_on
                    else R.string.connectivity_bt_already_off,
                ),
            )
        }
        val accepted = withContext(Dispatchers.Main) {
            @Suppress("DEPRECATION")
            if (enabled) runCatching { adapter.enable() }.getOrDefault(false)
            else runCatching { adapter.disable() }.getOrDefault(false)
        }
        val ok = waitUntil(RADIO_WAIT_MS) { adapter.state == targetState }
        return if (ok) {
            ConnectivityActionResult.ok(
                context.getString(
                    if (enabled) R.string.connectivity_bt_turned_on
                    else R.string.connectivity_bt_turned_off,
                ),
            )
        } else {
            val timeout = context.getString(R.string.connectivity_bt_err_timeout)
            val suffix = if (!accepted) {
                context.getString(R.string.connectivity_bt_err_rejected_suffix)
            } else {
                ""
            }
            ConnectivityActionResult.failure(timeout + suffix)
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun connectLocked(
        context: Context,
        rawAddress: String,
    ): ConnectivityActionResult {
        val address = BluetoothDeviceAddress.normalize(rawAddress)
            ?: return ConnectivityActionResult.failure(context.getString(R.string.connectivity_bt_choose_device))
        val adapter = adapterOrNull()
            ?: return ConnectivityActionResult.failure(context.getString(R.string.connectivity_bt_unavailable))
        if (!canToggleBluetooth(context)) {
            return ConnectivityActionResult.failure(context.getString(R.string.connectivity_bt_permission_missing))
        }
        if (!adapter.isEnabled) {
            return ConnectivityActionResult.failure(context.getString(R.string.connectivity_bt_radio_off_hint))
        }
        val device = bondedDevice(adapter, address)
            ?: return ConnectivityActionResult.failure(context.getString(R.string.connectivity_bt_not_paired, address))
        refresh()
        val proxy = headsetClientProxy
            ?: return ConnectivityActionResult.failure(context.getString(R.string.connectivity_bt_hfp_unavailable))
        if (BluetoothProfileLink.headsetConnected(profileState(proxy, device))) {
            return ConnectivityActionResult.ok(context.getString(R.string.connectivity_bt_already_connected, labelOf(device)))
        }
        invokeDeviceMethod(proxy, "connect", device)
        val ok = waitUntil(LINK_WAIT_MS) {
            refresh()
            BluetoothProfileLink.headsetConnected(profileState(proxy, device))
        }
        return if (ok) {
            ConnectivityActionResult.ok(context.getString(R.string.connectivity_bt_connected_to, labelOf(device)))
        } else {
            ConnectivityActionResult.failure(context.getString(R.string.connectivity_bt_connect_timeout, labelOf(device)))
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun disconnectLocked(
        context: Context,
        rawAddress: String,
    ): ConnectivityActionResult {
        val address = BluetoothDeviceAddress.normalize(rawAddress)
            ?: return ConnectivityActionResult.failure(context.getString(R.string.connectivity_bt_choose_device))
        val adapter = adapterOrNull()
            ?: return ConnectivityActionResult.failure(context.getString(R.string.connectivity_bt_unavailable))
        if (!canToggleBluetooth(context)) {
            return ConnectivityActionResult.failure(context.getString(R.string.connectivity_bt_permission_missing))
        }
        val device = bondedDevice(adapter, address)
            ?: return ConnectivityActionResult.failure(context.getString(R.string.connectivity_bt_not_paired, address))
        refresh()
        if (phoneProfilesDown(device)) {
            return ConnectivityActionResult.ok(context.getString(R.string.connectivity_bt_already_disconnected, labelOf(device)))
        }
        headsetClientProxy?.let { invokeDeviceMethod(it, "disconnect", device) }
        a2dpSinkProxy?.let { invokeDeviceMethod(it, "disconnect", device) }
        val ok = waitUntil(LINK_WAIT_MS) {
            refresh()
            phoneProfilesDown(device)
        }
        return if (ok) {
            ConnectivityActionResult.ok(context.getString(R.string.connectivity_bt_disconnected_from, labelOf(device)))
        } else {
            ConnectivityActionResult.failure(context.getString(R.string.connectivity_bt_disconnect_timeout, labelOf(device)))
        }
    }

    @SuppressLint("MissingPermission")
    @Synchronized
    fun refresh() {
        val adapter = adapterOrNull()
        val enabled = runCatching { adapter?.isEnabled == true }.getOrDefault(false)
        if (!enabled || adapter == null) {
            aclConnected.clear()
            _snapshot.value = BluetoothRadioSnapshot(enabled = false, connected = emptyList())
            return
        }
        val bonded = bondedOf(adapter)
        val bondedConnected = bonded.filter { device ->
            val raw = runCatching { adapter.getRemoteDevice(device.address) }.getOrNull() ?: return@filter false
            isDeviceConnected(raw)
        }
        val hfp = PhoneCallStateRepository.snapshot.value.hfpConnected
        val hfpDevice = headsetConnectedDevices().firstOrNull()
            ?: bondedConnected.firstOrNull()
        val merged = BluetoothRadioLogic.mergeConnected(
            radioEnabled = true,
            bondedConnected = bondedConnected,
            aclConnected = aclConnected.values.toList(),
            hfpConnected = hfp,
            hfpDevice = hfpDevice,
        )
        _snapshot.value = BluetoothRadioSnapshot(enabled = true, connected = merged)
    }

    @SuppressLint("MissingPermission")
    private fun bondedOf(adapter: BluetoothAdapter): List<BluetoothBondedDevice> {
        val bonded = runCatching { adapter.bondedDevices }.getOrNull().orEmpty()
        return bonded.mapNotNull { device ->
            val address = BluetoothDeviceAddress.normalize(device.address) ?: return@mapNotNull null
            val name = runCatching { device.name }.getOrNull().orEmpty().ifBlank { address }
            BluetoothBondedDevice(address, name)
        }.sortedBy { it.name.lowercase() }
    }

    @SuppressLint("MissingPermission")
    private fun bondedDevice(adapter: BluetoothAdapter, address: String): BluetoothDevice? {
        val bonded = runCatching { adapter.bondedDevices }.getOrNull().orEmpty()
        return bonded.firstOrNull { BluetoothDeviceAddress.matches(it.address, address) }
    }

    private fun isDeviceConnected(device: BluetoothDevice): Boolean =
        runCatching {
            device.javaClass.getMethod("isConnected").invoke(device) as? Boolean ?: false
        }.getOrDefault(false)

    @SuppressLint("MissingPermission")
    private fun headsetConnectedDevices(): List<BluetoothBondedDevice> {
        val proxy = headsetClientProxy as? BluetoothProfile ?: return emptyList()
        return runCatching { proxy.connectedDevices }.getOrNull().orEmpty().mapNotNull { device ->
            val address = BluetoothDeviceAddress.normalize(device.address) ?: return@mapNotNull null
            val name = runCatching { device.name }.getOrNull().orEmpty().ifBlank { address }
            BluetoothBondedDevice(address, name)
        }
    }

    private fun invokeDeviceMethod(proxy: Any, name: String, device: BluetoothDevice): Boolean? =
        runCatching {
            val method = proxy.javaClass.getMethod(name, BluetoothDevice::class.java)
            val result = method.invoke(proxy, device)
            if (method.returnType == Void.TYPE) true else result == true
        }.onFailure { e -> Log.w(TAG, "$name failed", e) }
            .getOrNull()

    private fun bindProfiles(context: Context) {
        val adapter = adapterOrNull() ?: return
        val listener = object : BluetoothProfile.ServiceListener {
            override fun onServiceConnected(profile: Int, proxy: BluetoothProfile?) {
                when (profile) {
                    BLUETOOTH_PROFILE_HEADSET_CLIENT -> headsetClientProxy = proxy
                    PROFILE_A2DP_SINK -> a2dpSinkProxy = proxy
                }
                refresh()
            }

            override fun onServiceDisconnected(profile: Int) {
                when (profile) {
                    BLUETOOTH_PROFILE_HEADSET_CLIENT -> headsetClientProxy = null
                    PROFILE_A2DP_SINK -> a2dpSinkProxy = null
                }
                refresh()
            }
        }
        runCatching { adapter.getProfileProxy(context, listener, BLUETOOTH_PROFILE_HEADSET_CLIENT) }
        runCatching { adapter.getProfileProxy(context, listener, PROFILE_A2DP_SINK) }
    }

    private fun registerReceivers(context: Context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                val action = intent?.action ?: return
                val device = intent.bluetoothDeviceExtra()
                when (action) {
                    BluetoothDevice.ACTION_ACL_CONNECTED -> rememberAcl(device, connected = true)
                    BluetoothDevice.ACTION_ACL_DISCONNECTED -> rememberAcl(device, connected = false)
                }
                refresh()
            }
        }
        val filter = IntentFilter().apply {
            BluetoothReceiverPolicy.ACTIONS.forEach(::addAction)
        }
        runCatching {
            ContextCompat.registerReceiver(
                context,
                receiver,
                filter,
                // Bluetooth process sends these protected broadcasts; NOT_EXPORTED can drop them on API 28.
                BluetoothReceiverPolicy.REGISTER_FLAGS,
            )
        }.onFailure { e ->
            Log.w(TAG, "registerReceiver failed", e)
        }
    }

    @SuppressLint("MissingPermission")
    @Synchronized
    private fun rememberAcl(device: BluetoothDevice?, connected: Boolean) {
        val address = BluetoothDeviceAddress.normalize(device?.address) ?: return
        if (connected) {
            val name = runCatching { device?.name }.getOrNull().orEmpty().ifBlank { address }
            aclConnected[address] = BluetoothBondedDevice(address, name)
        } else {
            aclConnected.remove(address)
        }
    }

    private fun adapterOrNull(): BluetoothAdapter? {
        val mgr = appContext?.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        return mgr?.adapter ?: @Suppress("DEPRECATION") BluetoothAdapter.getDefaultAdapter()
    }

    @SuppressLint("MissingPermission")
    private fun labelOf(device: BluetoothDevice): String {
        val address = BluetoothDeviceAddress.normalize(device.address) ?: device.address
        return runCatching { device.name }.getOrNull().orEmpty().ifBlank { address }
    }

    private fun profileState(proxy: Any?, device: BluetoothDevice): Int {
        if (proxy == null) return BluetoothProfileLink.STATE_DISCONNECTED
        return runCatching {
            val method = proxy.javaClass.getMethod("getConnectionState", BluetoothDevice::class.java)
            (method.invoke(proxy, device) as? Int) ?: BluetoothProfileLink.STATE_DISCONNECTED
        }.getOrDefault(BluetoothProfileLink.STATE_DISCONNECTED)
    }

    private fun phoneProfilesDown(device: BluetoothDevice): Boolean =
        BluetoothProfileLink.profilesDown(
            headsetState = profileState(headsetClientProxy, device),
            a2dpState = profileState(a2dpSinkProxy, device),
        )

    private suspend fun waitUntil(timeoutMs: Long, predicate: () -> Boolean): Boolean =
        BluetoothWait.until(
            timeoutMs = timeoutMs,
            pollMs = POLL_MS,
            nowMs = { SystemClock.elapsedRealtime() },
            delayMs = { delay(it) },
            predicate = predicate,
        )

    @Suppress("DEPRECATION")
    private fun Intent.bluetoothDeviceExtra(): BluetoothDevice? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
        } else {
            getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
        }
}
