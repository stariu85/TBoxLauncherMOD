package vad.dashing.tbox.phone

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.SystemClock
import android.telecom.TelecomManager
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Observes HFP Client call state and connected HFP devices via reflection on
 * `BluetoothHeadsetClient` / `BluetoothHeadsetClientCall` (system APIs).
 */
object PhoneCallStateRepository {
    private const val TAG = "PhoneCallState"

    private val started = AtomicBoolean(false)
    private val _snapshot = MutableStateFlow(PhoneCallSnapshot())
    val snapshot: StateFlow<PhoneCallSnapshot> = _snapshot.asStateFlow()

    val hfpConnected = snapshot.map { it.hfpConnected }.distinctUntilChanged()
    val callState = snapshot.map { it.callState }.distinctUntilChanged()
    val callDirection = snapshot.map { it.direction }.distinctUntilChanged()
    val callNumber = snapshot.map { it.number }.distinctUntilChanged()

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var headsetClientProxy: Any? = null

    @Volatile
    private var answerViaHeadsetClient: Boolean = false

    @Volatile
    private var hangupViaHeadsetClient: Boolean = false

    @Volatile
    private var activeCallDevice: BluetoothDevice? = null

    @Volatile
    private var activeCallObject: Any? = null

    /**
     * Last seen HEADSET_CLIENT profile connection from
     * `BluetoothHeadsetClient.ACTION_CONNECTION_STATE_CHANGED` (`EXTRA_STATE`).
     */
    @Volatile
    private var lastHeadsetClientBroadcastConnected: Boolean? = null

    private var callChangedReceiver: BroadcastReceiver? = null
    private var connectionReceiver: BroadcastReceiver? = null

    private val profileListener = object : BluetoothProfile.ServiceListener {
        override fun onServiceConnected(profile: Int, proxy: BluetoothProfile?) {
            if (profile != BLUETOOTH_PROFILE_HEADSET_CLIENT || proxy == null) return
            headsetClientProxy = proxy
            probeCapabilities()
            refreshFromProxy()
        }

        override fun onServiceDisconnected(profile: Int) {
            if (profile != BLUETOOTH_PROFILE_HEADSET_CLIENT) return
            headsetClientProxy = null
            activeCallDevice = null
            activeCallObject = null
            lastHeadsetClientBroadcastConnected = false
            publish {
                it.copy(
                    hfpConnected = computeHfpConnected(connectedDevices = 0),
                    callState = if (it.observerActive) PhoneCallState.IDLE else PhoneCallState.UNKNOWN,
                    direction = PhoneCallDirection.NONE,
                    answerSupported = answerViaHeadsetClient,
                    hangupSupported = hangupViaHeadsetClient,
                    callStartedAtElapsedMs = 0L,
                )
            }
        }
    }

    /** Devices currently reported by the bound `BluetoothHeadsetClient` proxy (0 if unbound). */
    fun connectedHeadsetClientDeviceCount(): Int =
        runCatching {
            (headsetClientProxy as? BluetoothProfile)?.connectedDevices?.size ?: 0
        }.getOrDefault(0)

    /** Name of the first device reported by the bound `BluetoothHeadsetClient` proxy, if available. */
    @SuppressLint("MissingPermission")
    fun connectedHeadsetClientDeviceName(): String? =
        runCatching {
            val device = (headsetClientProxy as? BluetoothProfile)?.connectedDevices?.firstOrNull()
                ?: activeCallDevice
                ?: return@runCatching null
            device.name?.trim()?.takeIf { it.isNotEmpty() }
        }.getOrNull()

    /** Last HEADSET_CLIENT connection broadcast: `true` / `false` / `null` if never seen. */
    fun lastHeadsetClientConnectionBroadcast(): Boolean? = lastHeadsetClientBroadcastConnected

    fun start(context: Context) {
        if (!started.compareAndSet(false, true)) return
        appContext = context.applicationContext
        probeCapabilities()
        publish {
            it.copy(
                hfpConnected = computeHfpConnected(),
                callState = PhoneCallState.UNKNOWN,
                answerSupported = answerViaHeadsetClient,
                hangupSupported = hangupViaHeadsetClient,
                observerActive = false,
            )
        }
        bindHeadsetClient()
        registerReceivers()
        refreshFromProxy()
    }

    fun stop() {
        if (!started.get()) return
        val ctx = appContext
        callChangedReceiver?.let { receiver ->
            runCatching { ctx?.unregisterReceiver(receiver) }
        }
        connectionReceiver?.let { receiver ->
            runCatching { ctx?.unregisterReceiver(receiver) }
        }
        callChangedReceiver = null
        connectionReceiver = null
        @Suppress("DEPRECATION")
        val adapter = runCatching { BluetoothAdapter.getDefaultAdapter() }.getOrNull()
        val proxy = headsetClientProxy as? BluetoothProfile
        if (adapter != null && proxy != null) {
            runCatching { adapter.closeProfileProxy(BLUETOOTH_PROFILE_HEADSET_CLIENT, proxy) }
        }
        headsetClientProxy = null
        activeCallDevice = null
        activeCallObject = null
        lastHeadsetClientBroadcastConnected = null
        started.set(false)
        publish {
            PhoneCallSnapshot(
                answerSupported = answerViaHeadsetClient,
                hangupSupported = hangupViaHeadsetClient,
            )
        }
    }

    /**
     * Accepts the currently ringing incoming call via `BluetoothHeadsetClient`, falling back to
     * `wt.bluetooth` (`IBluetoothInterface.acceptCall`) and then `TelecomManager.acceptRingingCall`.
     */
    fun answerCall(context: Context): PhoneCallControlResult {
        val appCtx = context.applicationContext
        val proxy = headsetClientProxy
        val device = activeCallDevice ?: firstConnectedHeadsetDevice(proxy)
        if (proxy != null && device != null) {
            if (HeadsetClientCommands.accept(proxy, device)) {
                Log.i(TAG, "answerCall succeeded via HeadsetClient")
                return PhoneCallControlResult.Success
            }
        }
        if (WtBluetoothPhoneBookClient.acceptCall(appCtx, 0)) {
            Log.i(TAG, "answerCall succeeded via wt.bluetooth")
            return PhoneCallControlResult.Success
        }
        if (Build.VERSION.SDK_INT >= 26 && hasAnswerPhoneCallsPermission(appCtx)) {
            val ok = runCatching {
                val tm = appCtx.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager
                @Suppress("MissingPermission")
                tm?.acceptRingingCall()
                tm != null
            }.getOrDefault(false)
            if (ok) {
                Log.i(TAG, "answerCall succeeded via TelecomManager")
                return PhoneCallControlResult.Success
            }
        }
        return PhoneCallControlResult.Failure("Не удалось принять вызов")
    }

    /**
     * Rejects a ringing incoming call via `BluetoothHeadsetClient.rejectCall`, falling back to
     * `wt.bluetooth.rejectCall` and `TelecomManager.endCall` (API 28+).
     */
    fun rejectCall(context: Context): PhoneCallControlResult {
        val appCtx = context.applicationContext
        val proxy = headsetClientProxy
        val device = activeCallDevice ?: firstConnectedHeadsetDevice(proxy)
        if (proxy != null && device != null) {
            if (HeadsetClientCommands.hangup(proxy, device, activeCallObject, ringing = true)) {
                Log.i(TAG, "rejectCall succeeded via HeadsetClient")
                return PhoneCallControlResult.Success
            }
        }
        if (WtBluetoothPhoneBookClient.rejectCall(appCtx)) {
            Log.i(TAG, "rejectCall succeeded via wt.bluetooth")
            return PhoneCallControlResult.Success
        }
        if (tryTelecomEndCall(appCtx)) {
            Log.i(TAG, "rejectCall succeeded via TelecomManager")
            return PhoneCallControlResult.Success
        }
        return PhoneCallControlResult.Failure("Не удалось отклонить вызов")
    }

    /**
     * Ends an active/dialing/held call (or rejects if currently incoming).
     */
    fun hangupCall(context: Context): PhoneCallControlResult {
        val current = _snapshot.value
        if (current.callState == PhoneCallState.INCOMING) {
            return rejectCall(context)
        }
        val appCtx = context.applicationContext
        val proxy = headsetClientProxy
        val device = activeCallDevice ?: firstConnectedHeadsetDevice(proxy)
        if (proxy != null && device != null) {
            if (HeadsetClientCommands.hangup(proxy, device, activeCallObject, ringing = false)) {
                Log.i(TAG, "hangupCall succeeded via HeadsetClient")
                return PhoneCallControlResult.Success
            }
        }
        if (WtBluetoothPhoneBookClient.hangUpCall(appCtx, current.number)) {
            Log.i(TAG, "hangupCall succeeded via wt.bluetooth")
            return PhoneCallControlResult.Success
        }
        if (tryTelecomEndCall(appCtx)) {
            Log.i(TAG, "hangupCall succeeded via TelecomManager")
            return PhoneCallControlResult.Success
        }
        return PhoneCallControlResult.Failure("Не удалось завершить вызов")
    }

    fun sendDtmf(context: Context, digit: String): Boolean {
        val clean = digit.trim().take(1)
        if (clean.isEmpty()) return false
        val ch = clean[0]
        if (ch !in '0'..'9' && ch != '*' && ch != '#') return false
        val appCtx = context.applicationContext
        val proxy = headsetClientProxy
        val device = activeCallDevice ?: firstConnectedHeadsetDevice(proxy)
        if (proxy != null && device != null) {
            val ok = invokeStackCommand(
                proxy,
                "sendDTMF",
                arrayOf(BluetoothDevice::class.java, Byte::class.javaPrimitiveType!!),
                device,
                ch.code.toByte(),
            )
            if (ok == true) return true
        }
        return WtBluetoothPhoneBookClient.sendDtmf(appCtx, clean)
    }

    fun toggleMicMute(context: Context): Boolean? {
        val appCtx = context.applicationContext
        val current = WtBluetoothPhoneBookClient.isMicMuted(appCtx) ?: _snapshot.value.micMuted
        val next = !current
        if (!WtBluetoothPhoneBookClient.setMicMute(appCtx, next)) return null
        publish { it.copy(micMuted = next) }
        return next
    }

    fun toggleAudioRoute(context: Context): Boolean? {
        val appCtx = context.applicationContext
        val current = WtBluetoothPhoneBookClient.isAudioInHost(appCtx) ?: _snapshot.value.audioInHost
        val next = !current
        if (!WtBluetoothPhoneBookClient.setAudioInHost(appCtx, next)) return null
        publish { it.copy(audioInHost = next) }
        return next
    }

    fun refreshAudioFlags(context: Context) {
        val appCtx = context.applicationContext
        val muted = WtBluetoothPhoneBookClient.isMicMuted(appCtx)
        val inHost = WtBluetoothPhoneBookClient.isAudioInHost(appCtx)
        if (muted != null || inHost != null) {
            publish {
                it.copy(
                    micMuted = muted ?: it.micMuted,
                    audioInHost = inHost ?: it.audioInHost,
                )
            }
        }
    }

    /**
     * Best-effort explicit HFP audio link activation for the experimental call-audio toggle:
     * invokes `BluetoothHeadsetClient.connectAudio` and ensures `wt.bluetooth.setAudioInHost(true)`.
     */
    fun connectCallAudio(context: Context): Boolean {
        val appCtx = context.applicationContext
        var ok = false
        val proxy = headsetClientProxy
        val device = activeCallDevice ?: firstConnectedHeadsetDevice(proxy)
        if (proxy != null) {
            val withDevice = if (device != null) {
                invokeStackCommand(proxy, "connectAudio", arrayOf(BluetoothDevice::class.java), device)
            } else {
                null
            }
            val noArg = if (withDevice == null) {
                invokeStackCommand(proxy, "connectAudio", emptyArray())
            } else {
                null
            }
            if (withDevice == true || noArg == true) {
                Log.i(TAG, "connectCallAudio succeeded via HeadsetClient")
                ok = true
            }
        }
        val inHost = WtBluetoothPhoneBookClient.isAudioInHost(appCtx)
        if (inHost != true) {
            if (WtBluetoothPhoneBookClient.setAudioInHost(appCtx, true)) {
                Log.i(TAG, "connectCallAudio setAudioInHost(true) succeeded via wt.bluetooth")
                publish { it.copy(audioInHost = true) }
                ok = true
            }
        }
        return ok
    }

    /** Releases the HFP audio link opened by [connectCallAudio]. */
    fun disconnectCallAudio(): Boolean {
        val proxy = headsetClientProxy ?: return false
        val device = activeCallDevice ?: firstConnectedHeadsetDevice(proxy)
        val withDevice = if (device != null) {
            invokeStackCommand(proxy, "disconnectAudio", arrayOf(BluetoothDevice::class.java), device)
        } else {
            null
        }
        val noArg = if (withDevice == null) {
            invokeStackCommand(proxy, "disconnectAudio", emptyArray())
        } else {
            null
        }
        return withDevice == true || noArg == true
    }

    private fun tryTelecomEndCall(appCtx: Context): Boolean {
        if (Build.VERSION.SDK_INT < 28 || !hasAnswerPhoneCallsPermission(appCtx)) return false
        return runCatching {
            val tm = appCtx.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager ?: return false
            @Suppress("DEPRECATION", "MissingPermission")
            tm.endCall()
        }.getOrDefault(false)
    }

    private fun firstConnectedHeadsetDevice(proxy: Any?): BluetoothDevice? =
        runCatching {
            (proxy as? BluetoothProfile)?.connectedDevices?.firstOrNull()
        }.getOrNull()

    private fun probeCapabilities() {
        val clientClass = runCatching {
            Class.forName("android.bluetooth.BluetoothHeadsetClient")
        }.getOrNull()
        if (clientClass != null) {
            answerViaHeadsetClient = runCatching {
                clientClass.getMethod(
                    "acceptCall",
                    BluetoothDevice::class.java,
                    Int::class.javaPrimitiveType,
                )
                true
            }.getOrDefault(false) || runCatching {
                clientClass.getMethod("acceptCall", BluetoothDevice::class.java)
                true
            }.getOrDefault(false)

            hangupViaHeadsetClient = runCatching {
                clientClass.getMethod("terminateCall", BluetoothDevice::class.java, Int::class.javaPrimitiveType)
                true
            }.getOrDefault(false) || runCatching {
                clientClass.getMethod(
                    "terminateCall",
                    BluetoothDevice::class.java,
                    Class.forName(HeadsetClientCommands.HEADSET_CLIENT_CALL_CLASS),
                )
                true
            }.getOrDefault(false) || runCatching {
                clientClass.getMethod("rejectCall", BluetoothDevice::class.java)
                true
            }.getOrDefault(false)
        }
    }

    private fun bindHeadsetClient() {
        val ctx = appContext ?: return
        if (!hasBluetoothConnectPermission(ctx)) {
            Log.i(TAG, "BLUETOOTH_CONNECT missing; HFP observer deferred")
            return
        }
        @Suppress("DEPRECATION")
        val adapter = runCatching { BluetoothAdapter.getDefaultAdapter() }.getOrNull() ?: return
        runCatching {
            adapter.getProfileProxy(ctx, profileListener, BLUETOOTH_PROFILE_HEADSET_CLIENT)
        }.onFailure { error ->
            Log.w(TAG, "getProfileProxy(HEADSET_CLIENT) failed: ${error.message}")
        }
    }

    private fun registerReceivers() {
        val ctx = appContext ?: return
        val callAction = headsetClientAction("ACTION_CALL_CHANGED")
            ?: "android.bluetooth.headsetclient.profile.action.AG_CALL_CHANGED"
        val connAction = headsetClientAction("ACTION_CONNECTION_STATE_CHANGED")
            ?: "android.bluetooth.headsetclient.profile.action.CONNECTION_STATE_CHANGED"

        callChangedReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                refreshFromProxy(intent)
            }
        }
        connectionReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                applyConnectionBroadcast(intent)
                if (headsetClientProxy == null) {
                    bindHeadsetClient()
                }
                publish {
                    it.copy(
                        hfpConnected = computeHfpConnected(),
                        answerSupported = answerViaHeadsetClient,
                        hangupSupported = hangupViaHeadsetClient,
                    )
                }
                refreshFromProxy()
            }
        }
        val callFilter = IntentFilter(callAction)
        val connFilter = IntentFilter(connAction)
        connFilter.addAction(BluetoothAdapter.ACTION_CONNECTION_STATE_CHANGED)
        runCatching {
            if (Build.VERSION.SDK_INT >= 33) {
                ctx.registerReceiver(callChangedReceiver, callFilter, Context.RECEIVER_EXPORTED)
                ctx.registerReceiver(connectionReceiver, connFilter, Context.RECEIVER_EXPORTED)
            } else {
                @Suppress("DEPRECATION")
                ctx.registerReceiver(callChangedReceiver, callFilter)
                @Suppress("DEPRECATION")
                ctx.registerReceiver(connectionReceiver, connFilter)
            }
        }.onFailure { error ->
            Log.w(TAG, "registerReceiver failed: ${error.message}")
        }
    }

    private fun headsetClientAction(fieldName: String): String? =
        runCatching {
            Class.forName("android.bluetooth.BluetoothHeadsetClient")
                .getField(fieldName)
                .get(null) as? String
        }.getOrNull()

    private fun refreshFromProxy(intent: Intent? = null) {
        val proxy = headsetClientProxy
        val deviceCount = connectedHeadsetClientDeviceCount()
        if (deviceCount > 0) {
            lastHeadsetClientBroadcastConnected = true
        }
        val hfp = computeHfpConnected(connectedDevices = deviceCount)
        val calls = proxy?.let(::readCurrentCalls)
        if (calls == null) {
            val proxyLost = proxy == null
            publish {
                it.copy(
                    hfpConnected = hfp,
                    callState = if (proxyLost && it.observerActive) PhoneCallState.IDLE else PhoneCallState.UNKNOWN,
                    direction = if (proxyLost && it.observerActive) PhoneCallDirection.NONE else it.direction,
                    answerSupported = answerViaHeadsetClient,
                    hangupSupported = hangupViaHeadsetClient,
                    observerActive = false,
                )
            }
            intent?.let { applyCallExtra(it, hfpConnected = hfp, observerActive = false) }
            return
        }

        if (calls.isEmpty()) {
            val fromIntent = intent?.let { parseCallExtra(it) }
            if (fromIntent != null) {
                applyParsedCall(fromIntent, hfpConnected = hfp, observerActive = true)
            } else {
                activeCallDevice = null
                activeCallObject = null
                publish {
                    it.copy(
                        hfpConnected = hfp,
                        callState = PhoneCallState.IDLE,
                        direction = PhoneCallDirection.NONE,
                        number = it.number,
                        answerSupported = answerViaHeadsetClient,
                        hangupSupported = hangupViaHeadsetClient,
                        observerActive = true,
                        micMuted = false,
                        callStartedAtElapsedMs = 0L,
                    )
                }
            }
            return
        }

        val preferred = pickPreferredCall(calls) ?: return
        applyParsedCall(preferred, hfpConnected = hfp, observerActive = true)
    }

    private fun applyConnectionBroadcast(intent: Intent?) {
        if (intent == null) return
        val action = intent.action.orEmpty()
        val headsetClientAction = headsetClientAction("ACTION_CONNECTION_STATE_CHANGED")
            ?: "android.bluetooth.headsetclient.profile.action.CONNECTION_STATE_CHANGED"
        if (action != headsetClientAction) return
        val state = intent.getIntExtra(BluetoothProfile.EXTRA_STATE, Int.MIN_VALUE)
        if (state == Int.MIN_VALUE) return
        lastHeadsetClientBroadcastConnected = state == BluetoothProfile.STATE_CONNECTED
    }

    private fun computeHfpConnected(
        connectedDevices: Int = connectedHeadsetClientDeviceCount(),
    ): Boolean =
        resolveHfpClientConnected(
            adapterProfileConnected = readAdapterHfpProfileConnected(),
            headsetClientConnectedDevices = connectedDevices,
            connectionBroadcastConnected = lastHeadsetClientBroadcastConnected,
        )

    internal fun replaceSnapshotForTest(snapshot: PhoneCallSnapshot) {
        _snapshot.value = snapshot
    }

    internal fun setHeadsetClientBroadcastConnectedForTest(connected: Boolean?) {
        lastHeadsetClientBroadcastConnected = connected
    }

    private fun applyCallExtra(intent: Intent, hfpConnected: Boolean, observerActive: Boolean) {
        val parsed = parseCallExtra(intent) ?: return
        applyParsedCall(parsed, hfpConnected = hfpConnected, observerActive = observerActive)
    }

    private fun applyParsedCall(
        parsed: ParsedCall,
        hfpConnected: Boolean,
        observerActive: Boolean,
    ) {
        if (parsed.state == PhoneCallState.IDLE) {
            activeCallDevice = null
            activeCallObject = null
        } else {
            if (parsed.device != null) activeCallDevice = parsed.device
            if (parsed.rawCall != null) activeCallObject = parsed.rawCall
        }
        val number = normalizeDialPhoneNumber(parsed.number).ifBlank { parsed.number.trim() }
        val nowElapsed = SystemClock.elapsedRealtime()
        publish {
            val nextStartedAt = when (parsed.state) {
                PhoneCallState.ACTIVE -> if (it.callStartedAtElapsedMs > 0L) it.callStartedAtElapsedMs else nowElapsed
                PhoneCallState.HELD -> it.callStartedAtElapsedMs
                else -> 0L
            }
            it.copy(
                hfpConnected = hfpConnected,
                callState = parsed.state,
                direction = parsed.direction,
                number = nextObservedCallNumber(it.callState, it.number, parsed.state, number),
                answerSupported = answerViaHeadsetClient,
                hangupSupported = hangupViaHeadsetClient,
                observerActive = observerActive,
                micMuted = if (parsed.state == PhoneCallState.IDLE) false else it.micMuted,
                callStartedAtElapsedMs = nextStartedAt,
            )
        }
    }

    private data class ParsedCall(
        val state: PhoneCallState,
        val direction: PhoneCallDirection,
        val number: String,
        val device: BluetoothDevice? = null,
        val rawCall: Any? = null,
    )

    private fun pickPreferredCall(calls: List<ParsedCall>): ParsedCall? {
        fun rank(state: PhoneCallState): Int = when (state) {
            PhoneCallState.INCOMING -> 5
            PhoneCallState.ACTIVE -> 4
            PhoneCallState.DIALING -> 3
            PhoneCallState.HELD -> 2
            PhoneCallState.IDLE -> 1
            PhoneCallState.UNKNOWN -> 0
        }
        return calls.maxByOrNull { rank(it.state) }
    }

    private fun readCurrentCalls(proxy: Any): List<ParsedCall>? {
        val devices = runCatching {
            @Suppress("UNCHECKED_CAST")
            (proxy as BluetoothProfile).connectedDevices as? List<BluetoothDevice>
        }.getOrNull() ?: return null
        if (devices.isEmpty()) return emptyList()
        val getCurrentCalls = runCatching {
            proxy.javaClass.getMethod("getCurrentCalls", BluetoothDevice::class.java)
        }.getOrNull() ?: return null

        var readable = false
        val results = ArrayList<ParsedCall>()
        for (device in devices) {
            val rawCalls = runCatching {
                getCurrentCalls.invoke(proxy, device) as? List<*>
            }.getOrNull() ?: continue
            readable = true
            for (raw in rawCalls) {
                if (raw == null) continue
                results += parseCallObject(raw, device = device)
            }
        }
        return if (readable) results else null
    }

    private fun parseCallExtra(intent: Intent): ParsedCall? {
        @Suppress("DEPRECATION")
        val device = intent.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE)
        val extraKeys = listOf(
            "android.bluetooth.headsetclient.extra.CALL",
            runCatching {
                Class.forName("android.bluetooth.BluetoothHeadsetClient")
                    .getField("EXTRA_CALL").get(null) as? String
            }.getOrNull(),
        ).filterNotNull().distinct()
        for (key in extraKeys) {
            @Suppress("DEPRECATION")
            val raw = intent.extras?.get(key) ?: continue
            return parseCallObject(raw, device = device)
        }
        return null
    }

    private fun parseCallObject(raw: Any, device: BluetoothDevice? = null): ParsedCall {
        val stateInt = runCatching {
            raw.javaClass.getMethod("getState").invoke(raw) as? Int
        }.getOrNull()
        val number = runCatching {
            raw.javaClass.getMethod("getNumber").invoke(raw) as? String
        }.getOrNull().orEmpty()
        val outgoing = runCatching {
            raw.javaClass.getMethod("isOutgoing").invoke(raw) as? Boolean
        }.getOrNull()

        val state = when (stateInt) {
            0 -> PhoneCallState.ACTIVE
            1, 6 -> PhoneCallState.HELD
            2, 3 -> PhoneCallState.DIALING
            4, 5 -> PhoneCallState.INCOMING
            7 -> PhoneCallState.IDLE
            else -> PhoneCallState.UNKNOWN
        }
        val direction = when {
            state == PhoneCallState.IDLE -> PhoneCallDirection.NONE
            outgoing == true -> PhoneCallDirection.OUTGOING
            outgoing == false || state == PhoneCallState.INCOMING -> PhoneCallDirection.INCOMING
            else -> PhoneCallDirection.NONE
        }
        return ParsedCall(
            state = state,
            direction = direction,
            number = number,
            device = device,
            rawCall = raw,
        )
    }

    private fun publish(transform: (PhoneCallSnapshot) -> PhoneCallSnapshot) {
        _snapshot.update(transform)
    }
}
